package com.example.engine.model

import com.example.engine.scripting.DpyApiRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase13ABatch1CreviceAndCavityAoTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun boxNode(
        name: String,
        pos: Vec3,
        size: Float = 1.0f,
        scale: Vec3 = Vec3.ONE,
        argb: Long = 0xFFFFFFFFL,
        emission: Float = 0f
    ): SceneNode = SceneNode(
        name = name,
        nodeType = NodeType.MESH,
        transform = Transform3D(position = pos, rotation = Vec3.ZERO, scale = scale),
        mesh = PrimitiveMeshFactory.createCube(size),
        material = MaterialData(
            baseColor = argb,
            roughness = 0.55f,
            metallic = 0.0f,
            emissionStrength = emission
        )
    )

    private fun buildFoldMesh(): MeshData {
        // 3x2 grid folded into a V-shaped concave groove (y=0 at center crease, y=0.5 on outer wings)
        // with normals pointing upward-inward toward the groove center.
        val verts = floatArrayOf(
            // Bottom row (z = -0.5)
            -0.5f, 0.5f, -0.5f,
            0.0f, 0.0f, -0.5f,
            0.5f, 0.5f, -0.5f,
            // Top row (z = +0.5)
            -0.5f, 0.5f, 0.5f,
            0.0f, 0.0f, 0.5f,
            0.5f, 0.5f, 0.5f
        )
        val normals = floatArrayOf(
            0.707f, 0.707f, 0f,
            0.0f, 1.0f, 0f,
            -0.707f, 0.707f, 0f,
            0.707f, 0.707f, 0f,
            0.0f, 1.0f, 0f,
            -0.707f, 0.707f, 0f
        )
        val uvs = FloatArray(12)
        val cols = FloatArray(18) { 0.85f }
        val indices = intArrayOf(
            0, 3, 1, 1, 3, 4,
            1, 4, 2, 2, 4, 5
        )
        return MeshData(
            vertices = verts,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = cols,
            useVertexColors = true
        )
    }

    @Test
    fun testSrgbLinearRoundTripAndBoundaries() {
        val samples = floatArrayOf(0f, 0.02f, 0.04045f, 0.18f, 0.5f, 0.8f, 1f)
        for (s in samples) {
            val lin = VertexAoBaker.srgbToLinear(s)
            val back = VertexAoBaker.linearToSrgb(lin)
            assertEquals("Round-trip failed for sRGB=$s", s, back, 1e-4f)
        }
        assertEquals(0f, VertexAoBaker.srgbToLinear(-0.5f), 1e-6f)
        assertEquals(1f, VertexAoBaker.srgbToLinear(1.5f), 1e-6f)
        assertEquals(0f, VertexAoBaker.linearToSrgb(Float.NaN), 1e-6f)
    }

    @Test
    fun testMultiBouncePolynomialPreservesWarmthAndMonotonicity() {
        val vis = 0.65f
        val lowAlbedo = VertexAoBaker.evaluateMultiBounceAoChannel(vis, 0.05f)
        val highAlbedo = VertexAoBaker.evaluateMultiBounceAoChannel(vis, 0.85f)
        assertTrue(
            "Brighter linear albedo should bounce more light (low=$lowAlbedo, high=$highAlbedo)",
            highAlbedo > lowAlbedo + 0.05f
        )
        assertTrue("Multi-bounce output must stay >= raw visibility", highAlbedo >= vis)
        assertEquals(1f, VertexAoBaker.evaluateMultiBounceAoChannel(1f, 0.5f), 1e-4f)
        assertEquals(0f, VertexAoBaker.evaluateMultiBounceAoChannel(0f, 0.8f), 1e-4f)

        val vLow = VertexAoBaker.evaluateMultiBounceAoChannel(0.55f, 0.6f)
        val vHigh = VertexAoBaker.evaluateMultiBounceAoChannel(0.85f, 0.6f)
        assertTrue("Multi-bounce AO must be monotonic with visibility", vHigh > vLow)
    }

    @Test
    fun testProtectedPartNameTokens() {
        assertTrue(VertexAoBaker.isAoProtectedPartName("Hero_Eye_L"))
        assertTrue(VertexAoBaker.isAoProtectedPartName("sclera_mesh"))
        assertTrue(VertexAoBaker.isAoProtectedPartName("Catchlight_R"))
        assertTrue(VertexAoBaker.isAoProtectedPartName("Upper_Teeth"))
        assertTrue(VertexAoBaker.isAoProtectedPartName("Lantern_Glow"))
        assertTrue(VertexAoBaker.isAoProtectedPartName("Neon_Strip"))

        assertFalse(VertexAoBaker.isAoProtectedPartName("Worker_Torso"))
        assertFalse(VertexAoBaker.isAoProtectedPartName("Helmet_Brim"))
        assertFalse(VertexAoBaker.isAoProtectedPartName("Belt_Pocket_L"))
        assertFalse(VertexAoBaker.isAoProtectedPartName("Boot_Sole_R"))
    }

    @Test
    fun testConcaveGrooveDarkensRelativeToOuterWings() {
        val fold = buildFoldMesh()
        val baked = VertexAoBaker.bakeMultiPartCreviceAndCavityAo(
            mesh = fold,
            partIds = null,
            strength = 0.0f,
            cavityStrength = 0.35f,
            contactStrength = 0.0f
        )
        val centerLuma = baked.colors[1 * 3]
        val outerLuma = baked.colors[0 * 3]
        assertTrue(
            "Concave groove center ($centerLuma) must be darker than outer wing ($outerLuma)",
            centerLuma < outerLuma - 0.015f
        )
        assertTrue("Groove must not drop below MIN_AO * base", centerLuma >= 0.85f * VertexAoBaker.MIN_AO - 0.08f)
    }

    @Test
    fun testInterPartContactProximityAoDarkensSeamVertices() {
        val body = boxNode("Body", pos = Vec3(0f, 0.5f, 0f), size = 1.0f, argb = 0xFFD8D8D8L)
        val helmet = boxNode("Helmet", pos = Vec3(0f, 1.22f, 0f), size = 1.0f, scale = Vec3(1f, 0.4f, 1f), argb = 0xFFD8D8D8L)
        val allNodes = listOf(body, helmet)

        val joined = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = allNodes,
            allNodes = allNodes,
            targetName = "Seam_Test",
            weldTol = 0f,
            centerPivotGround = true,
            bakeCreviceAo = true
        )
        assertTrue(joined.summary, joined.ok)
        val mesh = joined.joinedNode!!.mesh!!

        var seamSum = 0f
        var seamCount = 0
        var farTopSum = 0f
        var farTopCount = 0
        for (v in 0 until mesh.vertexCount) {
            val y = mesh.vertices[v * 3 + 1]
            val r = mesh.colors[v * 3]
            if (y in 0.98f..1.05f && abs(mesh.normals[v * 3 + 1]) > 0.8f) {
                seamSum += r
                seamCount++
            } else if (y > 1.38f && mesh.normals[v * 3 + 1] > 0.8f) {
                farTopSum += r
                farTopCount++
            }
        }
        assertTrue("Expected seam and top vertices", seamCount > 0 && farTopCount > 0)
        val seamAvg = seamSum / seamCount
        val topAvg = farTopSum / farTopCount
        assertTrue(
            "Inter-part seam average ($seamAvg) should be darker than open top ($topAvg)",
            seamAvg < topAvg - 0.03f
        )
    }

    @Test
    fun testJoinNodesRespectsBakeFlagAndProtectsEyesAndEmissives() {
        val eye = boxNode("Hero_Eye_L", pos = Vec3(0f, 0.5f, 0f), size = 0.4f, argb = 0xFFF5F5F5L)
        val lamp = boxNode("Chest_Core", pos = Vec3(0f, 0.1f, 0f), size = 0.4f, argb = 0xFF88CCFFL, emission = 1.5f)
        val body = boxNode("Hero_Torso", pos = Vec3(0f, 0.3f, 0f), size = 0.6f, argb = 0xFFAA4433L)
        val allNodes = listOf(eye, lamp, body)

        val baked = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = allNodes,
            allNodes = allNodes,
            targetName = "Protected_Baked",
            bakeCreviceAo = true
        ).joinedNode!!.mesh!!

        val raw = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = allNodes,
            allNodes = allNodes,
            targetName = "Protected_Raw",
            bakeCreviceAo = false
        ).joinedNode!!.mesh!!

        val eyeVerts = eye.mesh!!.vertexCount
        val lampVerts = lamp.mesh!!.vertexCount
        for (i in 0 until (eyeVerts + lampVerts) * 3) {
            assertEquals("Protected eye/emissive color must match raw at idx=$i", raw.colors[i], baked.colors[i], 1e-5f)
        }

        // Torso vertices should differ when AO is baked.
        var changedCount = 0
        val bodyStart = (eyeVerts + lampVerts) * 3
        for (i in bodyStart until raw.colors.size) {
            if (abs(raw.colors[i] - baked.colors[i]) > 1e-3f) changedCount++
        }
        assertTrue("Expected AO to shade torso vertices (changed=$changedCount)", changedCount > 0)
    }

    @Test
    fun testSpatialWeldPreservesPartIdsAndMergesSkipMask() {
        val eye = boxNode("Eye_Patch", pos = Vec3(0f, 0.5f, 0f), size = 0.5f, argb = 0xFFEEEEEEL)
        val armor = boxNode("Armor_Plate", pos = Vec3(0f, 0.5f, 0f), size = 0.5f, argb = 0xFFEEEEEEL)
        val res = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = listOf(armor, eye),
            allNodes = listOf(armor, eye),
            targetName = "Welded_Protected",
            weldTol = 0.01f,
            bakeCreviceAo = true
        )
        assertTrue(res.summary, res.ok)
        val mesh = res.joinedNode!!.mesh!!
        assertEquals("Coincident identical vertices should weld down to 1 cube", armor.mesh!!.vertexCount, mesh.vertexCount)
        val expected = (0xEE / 255f)
        for (i in 0 until mesh.colors.size) {
            assertEquals("OR-merged skipAo must keep welded vertex color untouched at $i", expected, mesh.colors[i], 1e-4f)
        }
    }

    @Test
    fun testStaticGuardrailsBatch13A1() {
        assertEquals(281, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val bannedPerms = listOf(
            "READ_EXTERNAL_STORAGE",
            "WRITE_EXTERNAL_STORAGE",
            "READ_MEDIA_IMAGES",
            "READ_MEDIA_VIDEO"
        )
        for (perm in bannedPerms) {
            assertFalse("Forbidden storage permission found: $perm", manifest.contains(perm))
        }

        val brandRegex = Regex("\\b(blender|cycles|prisma3d|cinema4d|maya)\\b", RegexOption.IGNORE_CASE)
        val files = listOf(
            File(root, "app/src/main/java/com/example/engine/model/VertexAoBaker.kt"),
            File(root, "app/src/main/java/com/example/engine/model/UniversalMeshJoinEngine.kt")
        )
        for (f in files) {
            val hit = brandRegex.find(f.readText())
            assertTrue("Unexpected brand token '${hit?.value}' in ${f.name}", hit == null)
        }
    }
}
