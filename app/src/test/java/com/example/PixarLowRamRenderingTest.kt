package com.example

import com.example.engine.gl.AdaptivePerformanceController
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterCategory
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.CostumePreset
import com.example.engine.model.IndianStoryGenerators
import com.example.engine.model.LathePreset
import com.example.engine.model.MeshData
import com.example.engine.model.ProceduralGeometryNodes
import com.example.engine.model.TreeStyle
import com.example.engine.model.VertexAoBaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PixarLowRamRenderingTest {

    @Test
    fun meshFragmentShaderIncludesPixarSkinSssAndProceduralMicroBumpWithGreenScreenIntact() {
        val fs = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue(fs.trimStart().startsWith("#version 300 es"))
        assertTrue(fs.contains("precision highp float;"))

        // Warm Pixar Skin Subsurface Scattering (wrap-diffuse terminator band)
        assertTrue("Shader must guard SSS on uSubsurface > 0.05", fs.contains("if (uSubsurface > 0.05)"))
        assertTrue("Shader must compute wrapNdotL = clamp((rawDot + 0.45) / 1.45, 0.0, 1.0)", fs.contains("wrapNdotL"))
        assertTrue("Shader must include warm peach-coral SSS tint vec3(1.0, 0.42, 0.28)", fs.contains("vec3(1.0, 0.42, 0.28)"))
        assertTrue("Shader must scale SSS terminator scatter by 0.45", fs.contains("uSubsurface * 0.45"))

        // Phase A: Fast GPU Triplanar Baked PBR Normal Mapping (zero accidental micro-bump on untextured default cubes)
        assertTrue("Shader must define fast world-space triplanar normal sampling", fs.contains("vec3 sampleTriplanarNormal("))
        assertTrue("Shader must keep 1-tap flat Ground fast path", fs.contains("abs(N.y) > 0.92"))
        assertTrue("Shader must apply Whiteout tangent normal perturbation only when normal map is bound", fs.contains("if (uHasNormalMap == 1 && uProcPbrParams.z > 0.005)"))

        // Green Screen chroma-key purity must remain 100% intact
        val postFs = ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER
        assertTrue(postFs.contains("if (uGreenScreen == 1)"))
        assertTrue(postFs.contains("fragColor = vec4(0.0, 1.0, 0.0, outAlpha);"))
    }

    @Test
    fun vertexAoBakerIsBoundedPreservesHuesDarkensCrevicesAndSkipsEyesWithoutNans() {
        val mesh = MeshData(
            vertices = floatArrayOf(
                // v0: Sunlit outer top vertex
                1.0f, 2.0f, 0.0f,
                // v1: Ground-level downward-facing crevice vertex
                0.0f, 0.0f, 0.0f,
                // v2: Mid-height side vertex
                1.0f, 1.0f, 0.0f,
                // v3: Excluded eye/emissive vertex at bottom crevice
                0.0f, 0.0f, 0.0f
            ),
            normals = floatArrayOf(
                0f, 1f, 0f,
                0f, -1f, 0f,
                1f, 0f, 0f,
                0f, -1f, 0f
            ),
            uvs = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0.5f, 0f, 0f),
            indices = intArrayOf(0, 1, 2),
            colors = floatArrayOf(
                0.80f, 0.40f, 0.20f,
                0.80f, 0.40f, 0.20f,
                0.80f, 0.40f, 0.20f,
                1.00f, 1.00f, 1.00f
            ),
            useVertexColors = true
        )

        val skipMask = booleanArrayOf(false, false, false, true)
        val baked = VertexAoBaker.bakeCreviceAo(mesh, strength = 0.34f, skipMask = skipMask)

        assertTrue(baked.useVertexColors)
        assertEquals(mesh.colors.size, baked.colors.size)
        for (c in baked.colors) {
            assertTrue("Baked color must be finite in [0,1]", c.isFinite() && c in 0f..1f)
        }

        // Check AO bounds [0.64f, 1.0f] and exact hue preservation on vertices 0..2
        val topAo = baked.colors[0] / 0.80f
        val creviceAo = baked.colors[3] / 0.80f
        val sideAo = baked.colors[6] / 0.80f
        assertTrue("Top AO ($topAo) must be in [0.64, 1.0]", topAo in VertexAoBaker.MIN_AO..VertexAoBaker.MAX_AO)
        assertTrue("Crevice AO ($creviceAo) must be in [0.64, 1.0]", creviceAo in VertexAoBaker.MIN_AO..VertexAoBaker.MAX_AO)
        assertTrue("Side AO ($sideAo) must be in [0.64, 1.0]", sideAo in VertexAoBaker.MIN_AO..VertexAoBaker.MAX_AO)
        assertTrue("Crevice ($creviceAo) must be visibly darker than sunlit top ($topAo)", creviceAo < topAo - 0.15f)

        // Exact hue preservation (R:G = 2.0, G:B = 2.0)
        assertEquals(2.0f, baked.colors[3] / baked.colors[4], 1e-4f)
        assertEquals(2.0f, baked.colors[4] / baked.colors[5], 1e-4f)

        // Excluded eye/emissive vertex must stay untouched pure white (1, 1, 1)
        assertEquals(1.0f, baked.colors[9], 1e-5f)
        assertEquals(1.0f, baked.colors[10], 1e-5f)
        assertEquals(1.0f, baked.colors[11], 1e-5f)

        // Extreme strength=1.0f must still clamp strictly >= 0.64f so meshes never turn muddy black
        val clamped = VertexAoBaker.bakeCreviceAo(mesh, strength = 1.0f)
        val minBakedAo = clamped.colors[3] / 0.80f
        assertTrue("Extreme strength AO ($minBakedAo) must clamp >= 0.64f", minBakedAo >= VertexAoBaker.MIN_AO - 1e-5f)

        // O(N) linear scalability check on 20,000 vertices (must complete well under 300ms)
        val n = 20_000
        val bigVerts = FloatArray(n * 3) { i -> (i % 97) * 0.03f }
        val bigNorms = FloatArray(n * 3) { i -> if (i % 3 == 1) 1f else 0f }
        val bigMesh = MeshData(
            vertices = bigVerts,
            normals = bigNorms,
            uvs = FloatArray(n * 2),
            indices = intArrayOf(0, 1, 2)
        )
        val t0 = System.nanoTime()
        val bigBaked = VertexAoBaker.bakeCreviceAo(bigMesh, strength = 0.34f)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(n * 3, bigBaked.colors.size)
        assertTrue("O(N) 20k-vertex AO bake should be fast (< 300ms, took ${elapsedMs}ms)", elapsedMs < 300L)
    }

    @Test
    fun proceduralAssetsAndCharactersHaveBakedVertexAoAndPixarSkinSubsurface() {
        val props = listOf(
            "House" to IndianStoryGenerators.createHouse(),
            "TempleTower" to IndianStoryGenerators.createTempleTower(),
            "Cow" to IndianStoryGenerators.createCow(),
            "BullockCart" to IndianStoryGenerators.createBullockCart(),
            "MangoTree" to ProceduralGeometryNodes.createProceduralTree("Mango", TreeStyle.MANGO),
            "LatheKalash" to ProceduralGeometryNodes.createLathe("Kalash", LathePreset.KALASH.profile)
        )
        for ((label, node) in props) {
            val mesh = node.mesh
            assertNotNull("$label mesh missing", mesh)
            mesh!!
            assertTrue("$label must have baked vertex colors enabled", mesh.useVertexColors)
            assertEquals("$label vertex color count must match vertices", mesh.vertices.size, mesh.colors.size)
            for (c in mesh.colors) {
                assertTrue("$label color must be finite in [0,1]", c.isFinite() && c in 0f..1f)
            }
        }

        // Organic characters enable warm Pixar Skin SSS & preserve pure white un-darkened eye catchlights
        val maya = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "Maya",
                category = CharacterCategory.WESTERN,
                costume = CostumePreset.FORMAL,
                styleId = "char_streetwear_maya"
            )
        )
        assertTrue("Organic character must enable Pixar Skin SSS (> 0.05)", maya.material.subsurface > 0.05f)
        val mayaMesh = maya.mesh!!
        var pureWhiteCatchlightVerts = 0
        for (v in 0 until mayaMesh.vertexCount) {
            val r = mayaMesh.colors[v * 3]
            val g = mayaMesh.colors[v * 3 + 1]
            val b = mayaMesh.colors[v * 3 + 2]
            if (r > 0.99f && g > 0.99f && b > 0.99f) pureWhiteCatchlightVerts++
        }
        assertTrue("Character eye catchlights must be excluded from AO and stay pure white", pureWhiteCatchlightVerts > 0)

        // Metallic knight & cyber bot keep subsurface = 0.0f
        val knight = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Knight", category = CharacterCategory.LATEST, styleId = "char_royal_knight")
        )
        assertEquals("Metallic knight must not have skin SSS", 0.0f, knight.material.subsurface, 1e-5f)
    }

    @Test
    fun lowRamShadowTieringSelects1024OnLowRamAnd2048OnStandardDevices() {
        val mb = 1024L * 1024L
        assertEquals(
            "Low heap (< 384 MB) must select 1024px shadow map",
            1024,
            AdaptivePerformanceController.selectShadowMapResolution(256L * mb, isLowRamDevice = false)
        )
        assertEquals(
            "Flagged low-RAM device must select 1024px shadow map even with larger heap",
            1024,
            AdaptivePerformanceController.selectShadowMapResolution(512L * mb, isLowRamDevice = true)
        )
        assertEquals(
            "Standard 384 MB heap must select 2048px shadow map",
            2048,
            AdaptivePerformanceController.selectShadowMapResolution(384L * mb, isLowRamDevice = false)
        )
        assertEquals(
            "Flagship 1024 MB heap must select 2048px shadow map",
            2048,
            AdaptivePerformanceController.selectShadowMapResolution(1024L * mb, isLowRamDevice = false)
        )
    }
}
