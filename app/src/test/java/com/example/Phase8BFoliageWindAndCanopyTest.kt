package com.example

import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.BackdropPreset
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.MaterialData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 8B contract tests:
 * 1. Travelling foliage wind sway in both MESH_VERTEX_SHADER & INSTANCED_MESH_VERTEX_SHADER.
 * 2. Ghibli softened canopy normals, root-to-tip gradient & backlit translucency in MESH_FRAGMENT_SHADER.
 * 3. GlSceneRenderer.detectFoliageWindMode classification (grass=1, canopy=2, trunk/rigid/metal/unlit/set=0).
 * 4. Upgraded organic multi-cluster trees & fanned grass tufts in Environment3DFactory.
 */
class Phase8BFoliageWindAndCanopyTest {

    @Test
    fun meshAndInstancedVertexShadersDeclareTravellingWindGust() {
        val shaders = listOf(
            "MESH_VERTEX_SHADER" to ShaderLibrary.MESH_VERTEX_SHADER,
            "INSTANCED_MESH_VERTEX_SHADER" to ShaderLibrary.INSTANCED_MESH_VERTEX_SHADER
        )
        for ((name, src) in shaders) {
            assertTrue("$name must declare uniform vec4 uFoliageWind", src.contains("uniform vec4 uFoliageWind;"))
            assertTrue("$name must guard wind sway by strength", src.contains("if (uFoliageWind.y > 0.001)"))
            assertTrue("$name must compute gust * uFoliageWind.y * hWeight", src.contains("gust * uFoliageWind.y * hWeight"))
            assertTrue("$name must displace worldPos.x", src.contains("worldPos.x += sway;"))
            assertTrue("$name must displace worldPos.z", src.contains("worldPos.z += sway * 0.45;"))
            assertTrue("$name must preserve grass root pinning", src.contains("clamp(localY * localY, 0.0, 2.2)"))
            assertTrue("$name must keep smoothstep canopy sway", src.contains("smoothstep(0.15, 1.45, localY + 0.35)"))
        }
    }

    @Test
    fun meshFragmentShaderImplementsGhibliCanopyNormalsGradientAndTranslucency() {
        val fs = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Must declare uniform float uFoliageTranslucency", fs.contains("uniform float uFoliageTranslucency;"))
        assertTrue("Must gate foliage shading by translucency & dielectric", fs.contains("if (uFoliageTranslucency > 0.01 && uMetallic < 0.25)"))
        assertTrue("Must soften canopy normals upward", fs.contains("vec3 canopyNormal = normalize(vec3(N.x, max(N.y, 0.35), N.z));"))
        assertTrue("Must compute root-to-tip foliageTip gradient", fs.contains("float foliageTip = smoothstep(0.05, 0.95, clamp(vLocalHeight, 0.0, 1.0));"))
        assertTrue("Must add warm sun-backlit translucency", fs.contains("float backLit = pow(clamp(dot(V, -normalize(sunDirNorm + N * 0.25)), 0.0, 1.0), 2.4);"))
        assertTrue("Must tint backlit translucency warm lime-gold", fs.contains("vec3(1.15, 1.22, 0.55) * backLit * uFoliageTranslucency * 0.34"))
    }

    @Test
    fun detectFoliageWindModeClassifiesGrassCanopyAndExclusionsCorrectly() {
        val matteLeaf = MaterialData(name = "Oak_LeafMat", metallic = 0f, roughness = 0.78f)
        val matteGeneric = MaterialData(name = "Mat", metallic = 0f, roughness = 0.8f)

        // Grass / ground foliage -> mode 1
        assertEquals(1, GlSceneRenderer.detectFoliageWindMode("Meadow_GrassBlade_0_1", matteGeneric))
        assertEquals(1, GlSceneRenderer.detectFoliageWindMode("Fern_Cluster", matteGeneric))
        assertEquals(1, GlSceneRenderer.detectFoliageWindMode("Wild_Flower_Patch", matteGeneric))
        assertEquals(1, GlSceneRenderer.detectFoliageWindMode("River_Reed", matteGeneric))

        // Tree canopy / leaves / bushes / boughs / fronds -> mode 2
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Oak_CanopyCore_0", matteLeaf))
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Garden_BushCrownA_0", matteGeneric))
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Pine_Bough0_0", matteLeaf))
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Palm_Frond_0_2", matteLeaf))
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Courtyard_Hedge", matteGeneric))

        // Exclusions -> mode 0
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Oak_Trunk_0", matteLeaf))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Oak_TrunkRoot_0", matteGeneric))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Village_House_Wall", matteGeneric))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Hero_Character", matteGeneric))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("3D Set: Forest Meadow", MaterialData(name = "Forest Meadow Environment")))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Grass_Ground", matteGeneric))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Golden_Leaf", MaterialData(name = "Gold", metallic = 0.85f)))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Neon_Leaf", MaterialData(name = "Emissive", unlit = true)))
        assertEquals(0, GlSceneRenderer.detectFoliageWindMode("Ghost_Canopy", MaterialData(name = "Glass", opacity = 0.4f, alphaCutoutEnabled = false)))
        // Alpha-cutout leaf card with opacity=1.0 stays eligible
        assertEquals(2, GlSceneRenderer.detectFoliageWindMode("Cutout_LeafCard", MaterialData(name = "Leaf", opacity = 1.0f, alphaCutoutEnabled = true)))
    }

    @Test
    fun environment3DFactoryBuildsRicherMultiClusterTreesAndGrassTufts() {
        val village = Environment3DFactory.buildEnvironmentSetNode(BackdropPreset.VILLAGE_SUNSET)
        val forest = Environment3DFactory.buildEnvironmentSetNode(BackdropPreset.FOREST_MEADOW)
        assertNotNull(village?.mesh)
        assertNotNull(forest?.mesh)

        val vMesh = village!!.mesh!!
        val fMesh = forest!!.mesh!!
        // Village: 3 trees x (root collar + tapered trunk + 2 branch stubs + 5x 16x12 spheres) + huts & walls
        assertTrue("Village mesh should have rich multi-cluster vertex count (> 2500), got ${vMesh.vertexCount}", vMesh.vertexCount > 2500)
        assertTrue("Village mesh indices should be valid triangle multiples", vMesh.indices.isNotEmpty() && vMesh.indices.size % 3 == 0)
        assertEquals(vMesh.vertexCount * 3, vMesh.vertices.size)
        assertEquals(vMesh.vertexCount * 3, vMesh.normals.size)

        // Forest: 6 conifers x (root collar + tapered trunk + 3x 14-seg boughs) + 8x 5-blade grass tufts + hills/flowers/rocks
        assertTrue("Forest mesh should have rich conifer + tuft vertex count (> 2500), got ${fMesh.vertexCount}", fMesh.vertexCount > 2500)
        assertTrue("Forest mesh indices should be valid triangle multiples", fMesh.indices.isNotEmpty() && fMesh.indices.size % 3 == 0)
        assertEquals(fMesh.vertexCount * 3, fMesh.vertices.size)
        assertEquals(fMesh.vertexCount * 3, fMesh.normals.size)

        // Vertex index bounds safety
        val vMax = vMesh.indices.maxOrNull() ?: 0
        val fMax = fMesh.indices.maxOrNull() ?: 0
        assertTrue("Village indices out of bounds: max=$vMax vc=${vMesh.vertexCount}", vMax < vMesh.vertexCount)
        assertTrue("Forest indices out of bounds: max=$fMax vc=${fMesh.vertexCount}", fMax < fMesh.vertexCount)
    }
}
