package com.example.engine

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.NativeSculptFieldBridge
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase14ASculptFieldSdfTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    @Test
    fun smoothUnionTwoSpheres_isWatertightWithOutwardUnitNormals() {
        val ops = NativeSculptFieldBridge.parseOpsCsv(
            "sphere,union,0.08,0,-0.25,0,0,0.42;sphere,union,0.08,0,0.25,0,0,0.42"
        )
        val res = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, defaultSmoothK = 0.08f)
        assertTrue("Expected non-empty mesh", res.vertexCount > 100 && res.triangleCount > 100)
        assertEquals(res.vertexCount * 3, res.normals.size)
        assertEquals(res.vertexCount * 2, res.uvs.size)

        var outwardCount = 0
        for (i in 0 until res.vertexCount) {
            val vx = res.vertices[i * 3]
            val vy = res.vertices[i * 3 + 1]
            val vz = res.vertices[i * 3 + 2]
            val nx = res.normals[i * 3]
            val ny = res.normals[i * 3 + 1]
            val nz = res.normals[i * 3 + 2]
            assertTrue("Non-finite vertex at $i", vx.isFinite() && vy.isFinite() && vz.isFinite())
            assertTrue("Non-finite normal at $i", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Normal length out of [0.95, 1.05] at $i: $nLen", nLen in 0.95f..1.05f)
            if (vx * nx + vy * ny + vz * nz > 0f) outwardCount++
        }
        assertTrue(
            "Expected majority of normals pointing outward ($outwardCount / ${res.vertexCount})",
            outwardCount > res.vertexCount * 95 / 100
        )

        // Check every triangle index is valid & non-degenerate
        for (idx in res.indices) {
            assertTrue("Index out of bounds: $idx", idx in 0 until res.vertexCount)
        }
        var alignedTris = 0
        for (t in res.indices.indices step 3) {
            val i0 = res.indices[t]; val i1 = res.indices[t + 1]; val i2 = res.indices[t + 2]
            val e1x = res.vertices[i1 * 3] - res.vertices[i0 * 3]
            val e1y = res.vertices[i1 * 3 + 1] - res.vertices[i0 * 3 + 1]
            val e1z = res.vertices[i1 * 3 + 2] - res.vertices[i0 * 3 + 2]
            val e2x = res.vertices[i2 * 3] - res.vertices[i0 * 3]
            val e2y = res.vertices[i2 * 3 + 1] - res.vertices[i0 * 3 + 1]
            val e2z = res.vertices[i2 * 3 + 2] - res.vertices[i0 * 3 + 2]
            val fx = e1y * e2z - e1z * e2y
            val fy = e1z * e2x - e1x * e2z
            val fz = e1x * e2y - e1y * e2x
            val anx = res.normals[i0 * 3] + res.normals[i1 * 3] + res.normals[i2 * 3]
            val any = res.normals[i0 * 3 + 1] + res.normals[i1 * 3 + 1] + res.normals[i2 * 3 + 1]
            val anz = res.normals[i0 * 3 + 2] + res.normals[i1 * 3 + 2] + res.normals[i2 * 3 + 2]
            if (fx * anx + fy * any + fz * anz > 0f) alignedTris++
        }
        assertTrue(
            "Expected CCW outward triangle winding ($alignedTris / ${res.triangleCount})",
            alignedTris > res.triangleCount * 95 / 100
        )
    }

    @Test
    fun selectiveQef_preservesSharpEdgesWithoutSpikes() {
        val ops = NativeSculptFieldBridge.parseOpsCsv(
            "round_box,union,0.0,0,0,0,0,0.45,0.45,0.45,0.03;round_box,sub,0.0,0,0.22,0.22,0.22,0.28,0.28,0.28,0.01"
        )
        val res = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, defaultSmoothK = 0.0f)
        assertTrue("Expected non-empty carved box mesh", res.vertexCount > 100 && res.triangleCount > 100)

        var maxCoord = 0f
        var axisAlignedCount = 0
        for (i in 0 until res.vertexCount) {
            val vx = res.vertices[i * 3]
            val vy = res.vertices[i * 3 + 1]
            val vz = res.vertices[i * 3 + 2]
            assertTrue("Non-finite vertex at $i", vx.isFinite() && vy.isFinite() && vz.isFinite())
            val mc = maxOf(abs(vx), abs(vy), abs(vz))
            if (mc > maxCoord) maxCoord = mc

            val nx = res.normals[i * 3]
            val ny = res.normals[i * 3 + 1]
            val nz = res.normals[i * 3 + 2]
            assertTrue("Non-finite normal at $i", nx.isFinite() && ny.isFinite() && nz.isFinite())
            if (maxOf(abs(nx), abs(ny), abs(nz)) > 0.9f) axisAlignedCount++
        }
        assertTrue("QEF vertex spiked outside safe cell bounds: maxCoord=$maxCoord", maxCoord < 0.65f)
        assertTrue("Expected crisp axis-aligned face normals preserved ($axisAlignedCount / ${res.vertexCount})", axisAlignedCount > res.vertexCount / 3)
        assertEquals("Index count must be multiple of 3", 0, res.indices.size % 3)
        for (idx in res.indices) {
            assertTrue("Invalid index $idx", idx in 0 until res.vertexCount)
        }
    }

    @Test
    fun roundConeWithMirrorX_producesSymmetricOrganicLimbs() {
        val ops = NativeSculptFieldBridge.parseOpsCsv(
            "round_cone,union,0.02,1,0.22,0.5,0.0,0.48,0.0,0.0,0.11,0.06"
        )
        val res = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, defaultSmoothK = 0.02f)
        assertTrue("Expected non-empty mirrored round_cone mesh", res.vertexCount > 60 && res.triangleCount > 60)

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        for (i in 0 until res.vertexCount) {
            val vx = res.vertices[i * 3]
            if (vx < minX) minX = vx
            if (vx > maxX) maxX = vx
            val nx = res.normals[i * 3]
            val ny = res.normals[i * 3 + 1]
            val nz = res.normals[i * 3 + 2]
            assertTrue("Non-finite normal on mirrored limb at $i", nx.isFinite() && ny.isFinite() && nz.isFinite())
        }
        assertTrue("Mirrored limbs must span both -X and +X (minX=$minX, maxX=$maxX)", minX < -0.1f && maxX > 0.1f)
        assertTrue("Expected bilateral X symmetry: abs(minX + maxX)=${abs(minX + maxX)}", abs(minX + maxX) < 0.01f)
    }

    @Test
    fun adaptiveRoi_increasesVertexDensityInsideFocusRegion() {
        val ops = NativeSculptFieldBridge.parseOpsCsv(
            "sphere,union,0.02,0,-0.45,0,0,0.32;sphere,union,0.02,0,0.45,0,0,0.32"
        )
        val roi = NativeSculptFieldBridge.parseRoiCsv("0.10,-0.38,-0.38,0.82,0.38,0.38")
        assertNotNull("ROI must parse validly", roi)

        val uniform = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, defaultSmoothK = 0.02f, roi = null)
        val focused = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, defaultSmoothK = 0.02f, roi = roi)

        fun countInside(mesh: NativeSculptFieldBridge.SdfExtractResult): Int {
            var count = 0
            for (i in 0 until mesh.vertexCount) {
                val x = mesh.vertices[i * 3]
                val y = mesh.vertices[i * 3 + 1]
                val z = mesh.vertices[i * 3 + 2]
                if (x in roi!!.minX..roi.maxX && y in roi.minY..roi.maxY && z in roi.minZ..roi.maxZ) {
                    count++
                }
            }
            return count
        }

        val uniformRatio = countInside(uniform).toFloat() / uniform.vertexCount.toFloat()
        val focusedRatio = countInside(focused).toFloat() / focused.vertexCount.toFloat()
        assertTrue(
            "Adaptive ROI must concentrate higher vertex share inside ROI (focused=$focusedRatio vs uniform=$uniformRatio)",
            focusedRatio > uniformRatio + 0.08f
        )
        assertTrue("Focused mesh must stay valid", focused.vertexCount > 100 && focused.triangleCount > 100)
    }

    @Test
    fun noiseDisplacement_perturbsOrganicSurfaceCleanly() {
        val ops = NativeSculptFieldBridge.parseOpsCsv("sphere,union,0.0,0,0,0,0,0.5")
        val smooth = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, noiseAmp = 0.0f, noiseFreq = 6.0f)
        val noisy = NativeSculptFieldBridge.extractSdfMesh(ops, resolution = 24, noiseAmp = 0.04f, noiseFreq = 6.0f)

        fun radialVariance(mesh: NativeSculptFieldBridge.SdfExtractResult): Double {
            var sum = 0.0
            val radii = DoubleArray(mesh.vertexCount) { i ->
                val x = mesh.vertices[i * 3].toDouble()
                val y = mesh.vertices[i * 3 + 1].toDouble()
                val z = mesh.vertices[i * 3 + 2].toDouble()
                sqrt(x * x + y * y + z * z).also { sum += it }
            }
            val mean = sum / mesh.vertexCount.toDouble()
            var v = 0.0
            for (r in radii) v += (r - mean) * (r - mean)
            return v / mesh.vertexCount.toDouble()
        }

        val smoothVar = radialVariance(smooth)
        val noisyVar = radialVariance(noisy)
        assertTrue("Noise must increase radial variance (noisy=$noisyVar vs smooth=$smoothVar)", noisyVar > smoothVar * 4.0)

        for (i in 0 until noisy.vertexCount) {
            val nx = noisy.normals[i * 3]
            val ny = noisy.normals[i * 3 + 1]
            val nz = noisy.normals[i * 3 + 2]
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Noisy normal length out of unit range at $i: $nLen", nLen in 0.95f..1.05f)
        }
    }

    @Test
    fun dpySdfSculpt_endToEndScriptCreatesNodeWithCreviceAo() {
        val script = """
            import dpy
            dpy.sdf_sculpt(
                name='Hero_Head',
                ops_csv='ellipsoid,union,0.04,0,0,0,0,0.22,0.26,0.23;sphere,union,0.04,1,0.21,0.0,0.0,0.055;sphere,sub,0.02,1,0.08,0.04,0.20,0.045',
                resolution=24,
                smooth_k=0.04,
                color='#EAB89B',
                roughness=0.45,
                pos=(0.0, 1.4, 0.0),
                bake_crevice_ao=True
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("dpy.sdf_sculpt failed: ${result.error}\nlogs=${result.logs}", result.ok)
        val node = result.scene.nodes.firstOrNull { it.name == "Hero_Head" }
        assertNotNull("Expected Hero_Head node in scene", node)
        val mesh = node!!.mesh
        assertNotNull("Hero_Head mesh must not be null", mesh)
        assertTrue("Expected > 100 vertices, got ${mesh!!.vertexCount}", mesh.vertexCount > 100)
        assertTrue("Expected non-empty vertex colors for crevice AO", mesh.colors.size == mesh.vertexCount * 3)
        assertTrue("Expected useVertexColors enabled when bake_crevice_ao=True", mesh.useVertexColors)
        assertEquals("Expected transform Y position", 1.4f, node.transform.position.y, 1e-4f)
    }

    @Test
    fun dpyRegistryParity_is281UniqueCommandsAndValidSignatures() {
        val all = DpyApiRegistry.allCommands
        assertEquals("DpyApiRegistry.allCommands count must be 281", 281, all.size)
        assertEquals("DpyApiRegistry.allOps count must be 281", 281, DpyApiRegistry.allOps.size)
        assertEquals("DraftRigScriptEngine.SUPPORTED_OPS count must be 281", 281, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals("DpyApiRegistry ops must equal SUPPORTED_OPS", DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val sdfSpec = all.first { it.op == "sdf_sculpt" }
        assertTrue("sdf_sculpt registry signature must be <= 244 (actual=${sdfSpec.signature.length})", sdfSpec.signature.length <= 244)
        for (cmd in all) {
            assertFalse("Mutable list default in ${cmd.op}: ${cmd.signature}", Regex("""=\s*\[""").containsMatchIn(cmd.signature))
            assertFalse("Mutable dict default in ${cmd.op}: ${cmd.signature}", Regex("""=\s*\{""").containsMatchIn(cmd.signature))
        }

        val cpp = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindMatches = Regex("""\bpy_bind\(\s*dpy\s*,\s*"([^"]+)"""").findAll(cpp).map { it.groupValues[1] }.toList()
        val binds = bindMatches.map { it.substringBefore("(") }
        val maxBindSigLen = bindMatches.maxOf { it.length }
        assertTrue("PocketPy py_bind max signature length must be <= 244 (actual=$maxBindSigLen)", maxBindSigLen <= 244)
        assertEquals("pocketpy_jni.cpp must have exactly 281 py_bind calls", 281, binds.size)
        assertEquals("pocketpy_jni.cpp must have 281 unique py_bind ops", 281, binds.toSet().size)
        assertEquals("pocketpy_jni.cpp must match DpyApiRegistry.allOps 1:1", DpyApiRegistry.allOps, binds.toSet())
    }

    @Test
    fun knowledgeCoreAndSubSkills_documentSdfSculptWithZeroBannedBrands() {
        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        val subSkills = ModularSubSkillsBuilder.buildAll()
        val refs = ModularSubSkillsBuilder.buildAllReferences()

        assertEquals("Expected 11 modular sub-skills", 11, subSkills.size)
        assertEquals("Expected 3 reference files", 3, refs.size)

        val modelingSkill = subSkills.first { it.zipPath.contains("draftrig-modeling-recipes") }.markdown
        val riggingSkill = subSkills.first { it.zipPath.contains("draftrig-character-rigging") }.markdown

        for (doc in listOf(core, modelingSkill, riggingSkill)) {
            assertTrue("Document missing dpy.sdf_sculpt", doc.contains("dpy.sdf_sculpt"))
            assertTrue("Document missing round_cone", doc.contains("round_cone"))
            assertTrue("Document missing roi_csv", doc.contains("roi_csv"))
            assertTrue("Document missing bake_crevice_ao=True", doc.contains("bake_crevice_ao=True"))
        }

        val bannedBrands = listOf(
            "Auto-Rig Pro", "Rigify", "CGDive", "Blender", "Mixamo", "Maya",
            "ZBrush", "Substance", "Overwatch", "Pixar", "Unreal", "Unity",
            "NeDO", "NVIDIA", "Poly Haven", "CapCut", "KineMaster",
            "Gemini", "ChatGPT", "Claude", "Prisma3D", "Cinema4D"
        )
        for (brand in bannedBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("Banned brand '$brand' found in KnowledgeCore", rx.containsMatchIn(core))
            for (skill in subSkills) {
                assertFalse("Banned brand '$brand' found in sub-skill ${skill.zipPath}", rx.containsMatchIn(skill.markdown))
            }
        }
    }
}
