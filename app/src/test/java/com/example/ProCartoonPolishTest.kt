package com.example

import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterCategory
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.CostumePreset
import com.example.engine.model.CullMode
import com.example.engine.model.IndianStoryGenerators
import com.example.engine.model.MeshData
import com.example.engine.model.ProceduralGeometryNodes
import com.example.engine.model.TreeStyle
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ProCartoonPolishTest {

    private fun assertValidMesh(mesh: MeshData, label: String) {
        val vertCount = mesh.vertices.size / 3
        assertTrue("$label must have vertices", vertCount > 0)
        assertEquals("$label vertices must be xyz triples", 0, mesh.vertices.size % 3)
        assertEquals("$label normals must match vertex count", mesh.vertices.size, mesh.normals.size)
        assertEquals("$label UVs must match vertex count", vertCount * 2, mesh.uvs.size)
        assertTrue("$label must have triangle indices", mesh.indices.isNotEmpty() && mesh.indices.size % 3 == 0)
        assertTrue("$label must enable vertex colors", mesh.useVertexColors)
        assertEquals("$label vertex colors must match vertex count", mesh.vertices.size, mesh.colors.size)

        for (i in mesh.vertices.indices) {
            assertTrue("$label vertex[$i] must be finite", mesh.vertices[i].isFinite())
        }
        for (i in mesh.uvs.indices) {
            assertTrue("$label uv[$i] must be finite", mesh.uvs[i].isFinite())
        }
        for (i in mesh.colors.indices) {
            val c = mesh.colors[i]
            assertTrue("$label color[$i] must be finite in [0,1]", c.isFinite() && c in 0f..1f)
        }
        for (v in 0 until vertCount) {
            val nx = mesh.normals[v * 3]
            val ny = mesh.normals[v * 3 + 1]
            val nz = mesh.normals[v * 3 + 2]
            assertTrue("$label normal[$v] must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("$label normal[$v] must be non-degenerate unit vector (len=$len)", len in 0.85f..1.15f)
        }
        for (idx in mesh.indices) {
            assertTrue("$label index $idx out of bounds ($vertCount)", idx in 0 until vertCount)
        }
    }

    @Test
    fun skyAndShadowShadersContainProceduralSunCloudsAndUnmistakableShadows() {
        val skyFs = ShaderLibrary.SKY_FRAGMENT_SHADER
        assertTrue(skyFs.trimStart().startsWith("#version 300 es"))
        assertTrue(skyFs.contains("precision highp float;"))
        assertTrue("Sky shader must declare uSkyMode uniform", skyFs.contains("uniform int uSkyMode;"))
        assertTrue("Sky shader must implement 2-octave procedural fBm clouds", skyFs.contains("skyCloudFbm"))
        assertTrue("Sky shader must render sun/moon disc & halo for outdoor presets", skyFs.contains("uSkyMode != 0") || (skyFs.contains("uSkyMode == 0") && skyFs.contains("sampleSunlitClouds")))
        assertTrue("Sky shader must handle night moon stars", skyFs.contains("uSkyMode == 3"))

        val gridFs = ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER
        assertTrue("Ground shader must use slope-scaled shadow bias", gridFs.contains("0.0012") && gridFs.contains("0.0035"))
        assertTrue("Ground shader must apply cinematic shadow hue tinting", gridFs.contains("shadowHue"))
        assertTrue("Ground shader must darken ambient fill inside cast shadows", gridFs.contains("ambDarken"))

        val meshFs = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Mesh shader must use tightened slope-scaled shadow bias", meshFs.contains("0.0012") && meshFs.contains("0.0035"))
    }

    @Test
    fun grassPatchGeneratesGroundFlushCurvedTuftsWithoutRaisedDiscOrConeSpikes() {
        val node = IndianStoryGenerators.createGrassPatch(name = "Village_Grass", radius = 2.5f, blades = 24)
        val mesh = node.mesh
        assertNotNull(mesh)
        mesh!!
        assertValidMesh(mesh, "GrassPatch")

        assertEquals("Grass blades must be double-sided", CullMode.NONE, node.material.cullMode)
        assertTrue("Grass material must be matte", node.material.roughness >= 0.80f && node.material.metallic == 0.0f)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var raisedDiscRimVerts = 0
        val vertCount = mesh.vertices.size / 3
        for (v in 0 until vertCount) {
            val x = mesh.vertices[v * 3]
            val y = mesh.vertices[v * 3 + 1]
            val z = mesh.vertices[v * 3 + 2]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            val radial = sqrt(x * x + z * z)
            if (y in 0.055f..0.065f && radial > 2.25f) {
                raisedDiscRimVerts++
            }
        }
        assertTrue("Grass patch must sit flush at Y=0 (minY=$minY)", abs(minY) < 0.01f)
        assertTrue("Curved grass tufts should be natural 0.14m..0.42m height (maxY=$maxY)", maxY in 0.14f..0.45f)
        assertEquals("Must not contain thick raised octagonal base disc", 0, raisedDiscRimVerts)
    }

    @Test
    fun mangoTreeAndVillageHouseGenerateDetailedLowPolyValidGeometry() {
        val treeNode = ProceduralGeometryNodes.createProceduralTree(
            name = "Village_Mango",
            style = TreeStyle.MANGO,
            seed = 7,
            height = 3.6f
        )
        val treeMesh = treeNode.mesh
        assertNotNull(treeMesh)
        treeMesh!!
        assertValidMesh(treeMesh, "MangoTree")
        val treeTris = treeMesh.indices.size / 3
        assertTrue("Mango tree should have rich multi-cluster detail (< 1200 tris, got $treeTris)", treeTris in 350..1200)
        assertTrue("Tree material must be matte organic", treeNode.material.roughness >= 0.80f && treeNode.material.metallic == 0.0f)

        var treeMinY = Float.POSITIVE_INFINITY
        var treeMaxY = Float.NEGATIVE_INFINITY
        for (v in 0 until treeMesh.vertices.size / 3) {
            val y = treeMesh.vertices[v * 3 + 1]
            if (y < treeMinY) treeMinY = y
            if (y > treeMaxY) treeMaxY = y
        }
        assertTrue("Mango tree trunk/roots must anchor at Y=0 without floating (minY=$treeMinY)", treeMinY in -0.08f..0.02f)
        assertTrue("Mango tree canopy must reach full height (maxY=$treeMaxY)", treeMaxY >= 3.0f)

        val houseNode = IndianStoryGenerators.createHouse(
            name = "Village_Hut",
            width = 3.6f,
            depth = 3.2f,
            height = 2.4f
        )
        val houseMesh = houseNode.mesh
        assertNotNull(houseMesh)
        houseMesh!!
        assertValidMesh(houseMesh, "VillageHouse")
        val houseTris = houseMesh.indices.size / 3
        assertTrue("Village house must be richly detailed yet under 800 tris (got $houseTris)", houseTris in 350..800)
        assertTrue("House material must be matte plaster/terracotta", houseNode.material.roughness >= 0.80f && houseNode.material.metallic == 0.0f)

        var houseMinY = Float.POSITIVE_INFINITY
        var houseMaxZ = Float.NEGATIVE_INFINITY
        var flatCyanVerts = 0
        for (v in 0 until houseMesh.vertices.size / 3) {
            val y = houseMesh.vertices[v * 3 + 1]
            val z = houseMesh.vertices[v * 3 + 2]
            if (y < houseMinY) houseMinY = y
            if (z > houseMaxZ) houseMaxZ = z
            val r = houseMesh.colors[v * 3]
            val g = houseMesh.colors[v * 3 + 1]
            val b = houseMesh.colors[v * 3 + 2]
            if (r < 0.30f && g > 0.65f && b > 0.85f) flatCyanVerts++
        }
        assertTrue("House stone plinth must sit flush at Y=0 (minY=$houseMinY)", abs(houseMinY) < 0.02f)
        assertTrue("House must include protruding front veranda & steps (maxZ=$houseMaxZ)", houseMaxZ > 2.2f)
        assertEquals("House must replace flat bright cyan window rectangles with recessed 3D timber frames", 0, flatCyanVerts)
    }

    @Test
    fun characterClothingIsMatteFabricWhileKnightAndCyberBotStayMetallic() {
        val maya = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "Maya",
                category = CharacterCategory.WESTERN,
                costume = CostumePreset.FORMAL,
                primaryColor = 0xFF1E222A,
                secondaryColor = 0xFFE2E8F0,
                styleId = "char_streetwear_maya"
            )
        )
        assertTrue("Maya clothing must be matte cloth (roughness=${maya.material.roughness})", maya.material.roughness >= 0.80f)
        assertEquals("Maya clothing must be non-metallic", 0.0f, maya.material.metallic, 1e-5f)

        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "Hero",
                category = CharacterCategory.DESI,
                costume = CostumePreset.ORIGINAL_HERO,
                styleId = "char_desi_hero"
            )
        )
        assertTrue("Desi hero clothing must be matte cloth (roughness=${hero.material.roughness})", hero.material.roughness >= 0.80f)
        assertEquals("Desi hero clothing must be non-metallic", 0.0f, hero.material.metallic, 1e-5f)

        val farmer = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "Farmer",
                category = CharacterCategory.VILLAGE,
                styleId = "char_village_farmer"
            )
        )
        assertTrue("Village farmer clothing must be matte cloth (roughness=${farmer.material.roughness})", farmer.material.roughness >= 0.80f)
        assertEquals("Village farmer clothing must be non-metallic", 0.0f, farmer.material.metallic, 1e-5f)

        val knight = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "Knight",
                category = CharacterCategory.LATEST,
                costume = CostumePreset.FANTASY,
                styleId = "char_royal_knight"
            )
        )
        assertTrue("Royal knight armor must remain metallic", knight.material.metallic >= 0.70f && knight.material.roughness <= 0.30f)

        val bot = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(
                name = "CyberBot",
                category = CharacterCategory.LATEST,
                costume = CostumePreset.ORIGINAL_HERO,
                styleId = "char_cyber_bot"
            )
        )
        assertTrue("Cyber bot chassis must remain metallic", bot.material.metallic >= 0.40f && bot.material.roughness <= 0.25f)
    }

    @Test
    fun aiPromptIncludesWalkingLocomotionRuleAndPreserves108CommandSync() {
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        assertTrue(prompt.contains("Walking/running locomotion"))
        assertTrue(prompt.contains("fb_walk"))
        assertTrue(prompt.contains("fb_run"))
        assertTrue(prompt.contains("fb_jogging"))
        assertTrue(prompt.contains("dpy.keyframe(...)"))
        assertTrue(prompt.contains("dpy.animate_along_path(...)"))
        assertFalse(prompt.contains("TODO"))
    }
}
