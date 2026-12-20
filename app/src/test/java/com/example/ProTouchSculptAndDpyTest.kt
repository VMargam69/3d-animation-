package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.NativeModelingBridge
import com.example.engine.model.NativeSculptBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SculptBrush
import com.example.engine.model.SymmetrySculptEngine
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pro C++17 Real-Time Touch Sculpting + 2 New `dpy` Sculpt APIs (244 -> 246):
 * - 4-Way Sync (246 / 246, py_bind <= 244 chars, 0 mutable defaults, kCommonOps hints)
 * - All 8 Sculpt Brushes (DRAW, CLAY, GRAB, INFLATE, SMOOTH, PINCH, CREASE, FLATTEN) + Subtract polarity + X-Mirror
 * - dpy.sculpt_stroke & dpy.sculpt_path via DraftRigScriptEngine
 * - Atomic 1-step Undo across multi-dab touch sculpt strokes in StudioAppViewModel
 * - Knowledge Core & 8 Modular Sub-Skills `.zip` documentation & untruncated prompts
 */
@RunWith(RobolectricTestRunner::class)
class ProTouchSculptAndDpyTest {

    private val sculptOps = setOf("sculpt_stroke", "sculpt_path")

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath), File("../..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file: $relativePath from cwd=${File(".").absolutePath}")
    }

    private fun createSubdividedSphere(): com.example.engine.model.MeshData {
        val base = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        return NativeModelingBridge.subdivideSmooth(base, 1)
    }

    private fun maxVertexDisplacement(a: FloatArray, b: FloatArray): Float {
        var maxD = 0f
        var i = 0
        while (i + 2 < a.size && i + 2 < b.size) {
            val dx = a[i] - b[i]
            val dy = a[i + 1] - b[i + 1]
            val dz = a[i + 2] - b[i + 2]
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            if (d > maxD) maxD = d
            i += 3
        }
        return maxD
    }

    private fun assertAllNormalsValid(normals: FloatArray) {
        var i = 0
        while (i + 2 < normals.size) {
            val nx = normals[i]; val ny = normals[i + 1]; val nz = normals[i + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Normal must be finite and unit-length (got $len)", len.isFinite() && abs(len - 1f) < 0.02f)
            i += 3
        }
    }

    @Test
    fun test1_fourWaySync246AndPocketPyLimits() {
        assertEquals(246, DpyApiRegistry.allCommands.size)
        assertEquals(246, DpyApiRegistry.allOps.size)
        assertEquals(246, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue(DpyApiRegistry.allOps.containsAll(sculptOps))
        assertEquals(8, SculptBrush.entries.size)
        assertEquals(250_000, SymmetrySculptEngine.MAX_SCULPT_VERTICES)

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 246 ops", 246, matches.size)

        val boundOps = mutableSetOf<String>()
        var maxSigLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            if (sig.length > maxSigLen) maxSigLen = sig.length
            assertTrue("PocketPy sig <= 244 chars ($sig len=${sig.length})", sig.length <= 244)
            assertFalse("No mutable [] default in $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in $sig", sig.contains("={}"))
            val opName = sig.substringBefore("(").trim()
            assertTrue("Duplicate C++ py_bind op: $opName", boundOps.add(opName))
        }
        println("SCULPT_MAX_PY_BIND_SIG_LEN=$maxSigLen")
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in sculptOps) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }
        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in sculptOps) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_allEightBrushesPolarityAndMirrorSymmetry() {
        val sphere = createSubdividedSphere()
        val center = Vec3(0.28f, 0.2f, 0.35f)

        for (brush in SculptBrush.entries) {
            val res = NativeSculptBridge.applyStroke(
                mesh = sphere,
                brush = brush,
                centerLocal = center,
                deltaLocal = Vec3(0.08f, 0.06f, 0.10f),
                radius = 0.45f,
                strength = 0.6f,
                subtract = false,
                mirrorX = true
            )
            assertTrue("${brush.name} sculpt failed: ${res.message}", res.ok)
            assertTrue("${brush.name} must affect vertices", res.affectedVertices > 0)
            val disp = maxVertexDisplacement(sphere.vertices, res.mesh.vertices)
            assertTrue("${brush.name} must displace vertices (disp=$disp)", disp > 1e-4f)
            assertAllNormalsValid(res.mesh.normals)

            // Verify X-mirror deformed vertices on BOTH +X and -X sides
            var movedPosX = false
            var movedNegX = false
            for (v in 0 until sphere.vertexCount) {
                val i3 = v * 3
                val d = abs(sphere.vertices[i3] - res.mesh.vertices[i3]) +
                    abs(sphere.vertices[i3 + 1] - res.mesh.vertices[i3 + 1]) +
                    abs(sphere.vertices[i3 + 2] - res.mesh.vertices[i3 + 2])
                if (d > 1e-5f) {
                    if (sphere.vertices[i3] > 0.05f) movedPosX = true
                    if (sphere.vertices[i3] < -0.05f) movedNegX = true
                }
            }
            assertTrue("${brush.name} mirrorX=true must move +X side", movedPosX)
            assertTrue("${brush.name} mirrorX=true must move -X side", movedNegX)
        }

        // Verify subtract=true reverses displacement sign on DRAW and INFLATE
        for (brush in listOf(SculptBrush.DRAW, SculptBrush.INFLATE)) {
            val addRes = NativeSculptBridge.applyStroke(sphere, brush, center, Vec3.ZERO, radius = 0.4f, strength = 0.5f, subtract = false, mirrorX = false)
            val subRes = NativeSculptBridge.applyStroke(sphere, brush, center, Vec3.ZERO, radius = 0.4f, strength = 0.5f, subtract = true, mirrorX = false)
            var dotSum = 0f
            for (v in 0 until sphere.vertexCount) {
                val i3 = v * 3
                val ax = addRes.mesh.vertices[i3] - sphere.vertices[i3]
                val ay = addRes.mesh.vertices[i3 + 1] - sphere.vertices[i3 + 1]
                val az = addRes.mesh.vertices[i3 + 2] - sphere.vertices[i3 + 2]
                val sx = subRes.mesh.vertices[i3] - sphere.vertices[i3]
                val sy = subRes.mesh.vertices[i3 + 1] - sphere.vertices[i3 + 1]
                val sz = subRes.mesh.vertices[i3 + 2] - sphere.vertices[i3 + 2]
                dotSum += ax * sx + ay * sy + az * sz
            }
            assertTrue("${brush.name} subtract=true must oppose add displacement (dot=$dotSum)", dotSum < -1e-4f)
        }
    }

    @Test
    fun test3_dpySculptStrokeAndSculptPath() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Head', kind='sphere', pos=(0.0, 1.0, 0.0), size=(1.0, 1.0, 1.0), color='#E2E8F0')
            dpy.subdivide_smooth('Head', levels=1)
            dpy.sculpt_stroke(name='Head', brush='CLAY', pos=(0.2, 0.1, 0.4), delta=(0.0, 0.05, 0.05), radius=0.45, strength=0.5, subtract=False, mirror_x=True)
            dpy.sculpt_path(name='Head', brush='CREASE', points='-0.3,0.2,0.4;0.0,0.25,0.45;0.3,0.2,0.4', radius=0.25, strength=0.4, steps=10)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("dpy sculpt script failed: ${res.error}", res.ok)
        val head = res.scene.nodes.firstOrNull { it.name == "Head" }
        assertNotNull("Head node must exist", head)
        assertAllNormalsValid(head!!.mesh!!.normals)
        assertTrue("Expected SCULPT_STROKE log", res.logs.any { it.contains("SCULPT_STROKE[Head]") })
        assertTrue("Expected SCULPT_PATH log", res.logs.any { it.contains("SCULPT_PATH[Head]") })

        // Confirm mesh vertices actually changed relative to an unsculpted subdivided sphere
        val baseline = createSubdividedSphere()
        val disp = maxVertexDisplacement(baseline.vertices, head.mesh.vertices)
        assertTrue("dpy sculpt_stroke + sculpt_path must deform mesh (disp=$disp)", disp > 1e-3f)
    }

    @Test
    fun test4_atomicUndoForViewportSculptStroke() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)

        vm.addPrimitive(PrimitiveKind.SPHERE)
        val nodeId = vm.uiState.value.selectedNodeId!!
        vm.subdivideSelectedForSculpt()
        val originalVerts = vm.uiState.value.scene.nodes.first { it.id == nodeId }.mesh!!.vertices.copyOf()
        val undoBefore = vm.undoStackSize

        vm.toggleSculptMode(true)
        vm.setSculptBrush(SculptBrush.DRAW)
        vm.setSculptRadius(0.45f)
        vm.setSculptStrength(0.6f)
        assertTrue(vm.uiState.value.isSculptMode)

        // Simulate a 4-frame drag gesture
        vm.beginSculptStroke()
        vm.applyViewportSculptDrag(Vec3(0.25f, 0.2f, 0.35f), Vec3(0.02f, 0.01f, 0.0f))
        vm.applyViewportSculptDrag(Vec3(0.22f, 0.22f, 0.36f), Vec3(-0.03f, 0.02f, 0.01f))
        vm.applyViewportSculptDrag(Vec3(0.19f, 0.24f, 0.37f), Vec3(-0.03f, 0.02f, 0.01f))
        vm.applyViewportSculptDrag(Vec3(0.16f, 0.25f, 0.38f), Vec3(-0.03f, 0.01f, 0.01f))
        vm.endSculptStroke()

        val sculptedVerts = vm.uiState.value.scene.nodes.first { it.id == nodeId }.mesh!!.vertices
        assertTrue("Multi-dab sculpt stroke must displace mesh", maxVertexDisplacement(originalVerts, sculptedVerts) > 1e-3f)
        assertEquals("Multi-frame drag must push EXACTLY 1 atomic Undo step", undoBefore + 1, vm.undoStackSize)

        vm.undo()
        val restoredVerts = vm.uiState.value.scene.nodes.first { it.id == nodeId }.mesh!!.vertices
        assertEquals("Single Undo must restore original vertices", 0f, maxVertexDisplacement(originalVerts, restoredVerts), 1e-6f)
    }

    @Test
    fun test5_knowledgeCoreAndModularSubSkillsDocumentSculpt() {
        val scene = SceneDocument(
            projectName = "Sculpt Skill Check",
            nodes = listOf(SceneNode(id = "h1", name = "Head", nodeType = NodeType.MESH, mesh = createSubdividedSphere()))
        )
        val tmpZip = File.createTempFile("draftrig_sculpt_skill_test", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(outFile = tmpZip, scene = scene, mode = AiPromptMode.NEW_PROJECT, includeScreenshots = false)
            ZipFile(tmpZip).use { zf ->
                for (path in listOf("skills/draftrig-modeling-recipes/SKILL.md", "skills/draftrig-character-rigging/SKILL.md")) {
                    val entry = zf.getEntry(path)
                    assertNotNull("Missing $path", entry)
                    val content = zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                    assertTrue("$path must document sculpt_stroke", content.contains("sculpt_stroke"))
                    assertTrue("$path must document sculpt_path", content.contains("sculpt_path"))
                    assertFalse("$path must not claim sculpt is UI-only", content.contains("viewport-only UI tools"))
                }
            }
        } finally {
            tmpZip.delete()
        }

        val prompts = listOf(
            "NEW_PROJECT" to ProjectTelemetryBuilder.buildNewProjectPrompt(),
            "EXISTING_PROJECT" to ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, "h1"),
            "CHARACTER_BUILDER" to ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, "h1")
        )
        for ((mode, p) in prompts) {
            println("SCULPT_FULL_PROMPT_BYTES[$mode]=${p.toByteArray(Charsets.UTF_8).size}")
            assertFalse("$mode must NOT be truncated", p.contains("[Truncated safely"))
            assertTrue("$mode must document dpy.sculpt_stroke(", p.contains("dpy.sculpt_stroke("))
            assertTrue("$mode must document dpy.sculpt_path(", p.contains("dpy.sculpt_path("))
        }
    }
}
