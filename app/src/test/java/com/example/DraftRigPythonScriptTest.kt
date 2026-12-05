package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DraftRigScriptTemplates
import com.example.engine.scripting.NativePythonBridge
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DraftRigPythonScriptTest {

    @Test
    fun addTerrainGeneratesDeterministicNoiseMeshWithElevationVarianceAndFiniteNormals() {
        val script = """
            import dpy
            dpy.add_terrain("Alpine_Test", size=16.0, height=4.0, seed=42, resolution=16, color="#4D7C52")
        """.trimIndent()

        val r1 = DraftRigScriptEngine.runScript(SceneDocument(), script)
        val r2 = DraftRigScriptEngine.runScript(SceneDocument(), script)

        assertTrue("First terrain run must succeed: ${r1.error}", r1.ok)
        assertTrue("Second terrain run must succeed: ${r2.error}", r2.ok)

        val mesh1 = r1.scene.nodes.first { it.name == "Alpine_Test" }.mesh!!
        val mesh2 = r2.scene.nodes.first { it.name == "Alpine_Test" }.mesh!!

        // Exact deterministic vertex & triangle counts for 16x16 grid
        assertEquals(17 * 17, mesh1.vertexCount)
        assertEquals(16 * 16 * 2, mesh1.triangleCount)
        assertArrayEquals("Deterministic seed must produce identical terrain vertices", mesh1.vertices, mesh2.vertices, 1e-6f)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until mesh1.vertexCount) {
            val y = mesh1.vertices[i * 3 + 1]
            assertTrue("Terrain elevation must be finite", y.isFinite())
            if (y < minY) minY = y
            if (y > maxY) maxY = y

            val nx = mesh1.normals[i * 3]
            val ny = mesh1.normals[i * 3 + 1]
            val nz = mesh1.normals[i * 3 + 2]
            assertTrue("Normal components must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Terrain normal must be unit length", 1f, len, 1e-3f)
        }
        assertTrue("Terrain must exhibit non-zero elevation variance (span=${maxY - minY})", (maxY - minY) > 0.5f)
    }

    @Test
    fun createMeshBuildsCustomTriangleAndQuadGeometryCleanly() {
        val script = """
            import dpy
            verts = [
                [0.0, 2.0, 0.0],
                [-1.0, 0.0, -1.0],
                [1.0, 0.0, -1.0],
                [1.0, 0.0, 1.0],
                [-1.0, 0.0, 1.0]
            ]
            faces = [
                [0, 1, 2],
                [0, 2, 3],
                [0, 3, 4],
                [0, 4, 1],
                [1, 4, 3, 2]
            ]
            dpy.create_mesh("Custom_Pyramid", verts, faces, color="#F59E0B")
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("create_mesh should succeed: ${res.error}", res.ok)

        val node = res.scene.nodes.first { it.name == "Custom_Pyramid" }
        val mesh = node.mesh!!
        assertEquals(5, mesh.vertexCount)
        // 4 side triangles + 1 quad base fan-triangulated into 2 triangles = 6 triangles
        assertEquals(6, mesh.triangleCount)
        for (idx in mesh.indices) {
            assertTrue("Index out of bounds: $idx", idx in 0 until mesh.vertexCount)
        }
        for (i in 0 until mesh.vertexCount) {
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]
            assertTrue(nx.isFinite() && ny.isFinite() && nz.isFinite())
            assertEquals(1f, sqrt(nx * nx + ny * ny + nz * nz), 1e-3f)
        }
    }

    @Test
    fun arrayLinearArrayRadialAndScatterGenerateExactDeterministicTransforms() {
        val script = """
            import dpy
            dpy.array_linear("cube", "LinBox", count=5, startX=0.0, startY=1.0, startZ=0.0, stepX=2.0, stepY=0.0, stepZ=0.0, rotStepY=15.0, sx=1.0, sy=1.0, sz=1.0, color="#38BDF8")
            dpy.array_radial("cylinder", "RadCol", count=6, radius=4.0, centerX=0.0, centerY=0.5, centerZ=0.0, sx=0.5, sy=2.0, sz=0.5, color="#D4AF37")
            dpy.scatter("cone", "Tree", count=10, radius=8.0, seed=123, minScale=0.5, maxScale=1.5, color="#22C55E")
        """.trimIndent()

        val r1 = DraftRigScriptEngine.runScript(SceneDocument(), script)
        val r2 = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Procedural array/scatter run 1 failed: ${r1.error}", r1.ok)
        assertTrue("Procedural array/scatter run 2 failed: ${r2.error}", r2.ok)

        assertEquals(5 + 6 + 10, r1.createdNodes)

        // Verify linear array spacing & rotation
        val linNodes = r1.scene.nodes.filter { it.name.startsWith("LinBox_") }
        assertEquals(5, linNodes.size)
        for (i in 0 until 5) {
            assertEquals(i * 2.0f, linNodes[i].transform.position.x, 1e-4f)
            assertEquals(1.0f, linNodes[i].transform.position.y, 1e-4f)
            assertEquals(i * 15.0f, linNodes[i].transform.rotation.y, 1e-4f)
        }

        // Verify radial array sits on exact radius=4.0 circle
        val radNodes = r1.scene.nodes.filter { it.name.startsWith("RadCol_") }
        assertEquals(6, radNodes.size)
        for (n in radNodes) {
            val dist = sqrt(n.transform.position.x * n.transform.position.x + n.transform.position.z * n.transform.position.z)
            assertEquals(4.0f, dist, 1e-3f)
        }

        // Verify scatter count, radius bounds, scale bounds, GPU-instancing mesh sharing, and determinism
        val trees1 = r1.scene.nodes.filter { it.name.startsWith("Tree_") }
        val trees2 = r2.scene.nodes.filter { it.name.startsWith("Tree_") }
        assertEquals(10, trees1.size)
        val sharedVersion = trees1.first().mesh!!.version
        for (i in 0 until 10) {
            val t1 = trees1[i].transform
            val t2 = trees2[i].transform
            assertEquals("Seeded scatter X must be deterministic", t1.position.x, t2.position.x, 1e-5f)
            assertEquals("Seeded scatter Z must be deterministic", t1.position.z, t2.position.z, 1e-5f)
            assertEquals("Seeded scatter scale must be deterministic", t1.scale.x, t2.scale.x, 1e-5f)
            assertTrue("Scattered prop scale must respect [0.5, 1.5]", t1.scale.x in 0.5f..1.5f)
            val dist = sqrt(t1.position.x * t1.position.x + t1.position.z * t1.position.z)
            assertTrue("Scattered prop must stay within radius 8.0", dist <= 8.01f)
            assertEquals("Scattered props should share MeshData version for GPU instancing", sharedVersion, trees1[i].mesh!!.version)
        }
    }

    @Test
    fun animateOrbitGeneratesSmoothCircularPositionKeyframesAndCameraDirectorSettings() {
        val script = """
            import dpy
            dpy.add_primitive("sphere", "Target_Core", x=1.0, y=1.5, z=-1.0)
            dpy.add_camera("Orb_Cam", x=6.0, y=2.5, z=-1.0, fov=42.0)
            dpy.animate_orbit("Orb_Cam", centerX=1.0, centerY=2.5, centerZ=-1.0, radius=5.0, startFrame=0, endFrame=60, loops=1.0)
            dpy.camera_look_at("Orb_Cam", "Target_Core", follow=False)
            dpy.camera_shake("Orb_Cam", preset="handheld", intensity=0.35)
            dpy.camera_cut(frame=0, camName="Orb_Cam", blendFrames=6)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Orbit cinema script failed: ${res.error}", res.ok)

        val camNode = res.scene.nodes.first { it.name == "Orb_Cam" }
        val targetNode = res.scene.nodes.first { it.name == "Target_Core" }
        val camData = camNode.camera!!
        assertEquals(NodeType.CAMERA, camNode.nodeType)
        assertEquals(targetNode.id, camData.lookAtTargetNodeId)
        assertEquals(CameraShakePreset.HANDHELD, camData.shakePreset)
        assertEquals(0.35f, camData.shakeIntensity, 1e-4f)

        val camKeyframes = res.scene.timeline.keyframes
            .filter { it.targetNodeId == camNode.id && it.property == KeyframeProperty.POSITION }
            .sortedBy { it.frame }
        assertTrue("Orbit should emit >= 12 circular keyframes", camKeyframes.size >= 12)
        assertEquals(0, camKeyframes.first().frame)
        assertEquals(60, camKeyframes.last().frame)

        for (kf in camKeyframes) {
            val dx = kf.vec3Value.x - 1.0f
            val dz = kf.vec3Value.z - (-1.0f)
            val r = sqrt(dx * dx + dz * dz)
            assertEquals("Orbit keyframe at frame ${kf.frame} must stay on radius=5.0", 5.0f, r, 1e-3f)
            assertEquals("Orbit keyframe Y must match centerY=2.5", 2.5f, kf.vec3Value.y, 1e-3f)
        }

        // Start & end of 1 full loop return to the same point on the circle
        val startPos = camKeyframes.first().vec3Value
        val endPos = camKeyframes.last().vec3Value
        assertTrue("Full loop should close seamlessly", abs(startPos.x - endPos.x) < 1e-2f && abs(startPos.z - endPos.z) < 1e-2f)

        // Camera cut marker registered cleanly
        assertEquals(1, res.scene.timeline.cameraCuts.size)
        assertEquals(camNode.id, res.scene.timeline.cameraCuts.first().cameraNodeId)
        assertEquals(6, res.scene.timeline.cameraCuts.first().blendFrames)
    }

    @Test
    fun sandboxEnforcesCommandCapInfiniteLoopProtectionAndAtomicFailure() {
        val baseScene = SceneDocument(projectName = "Guard Baseline")

        // 1. 500-command cap enforcement
        val floodScript = """
            import dpy
            for i in range(600):
                dpy.add_primitive("cube", f"Flood_{i}", x=i * 0.5)
        """.trimIndent()
        val floodRes = DraftRigScriptEngine.runScript(baseScene, floodScript)
        assertFalse("Exceeding 500 ops must fail cleanly", floodRes.ok)
        assertTrue(
            "Error must mention command limit, got: ${floodRes.error}",
            floodRes.error.contains("Command limit", ignoreCase = true)
        )
        assertEquals("Failed script must not mutate scene", baseScene.nodes.size, floodRes.scene.nodes.size)

        // 2. Infinite loop watchdog protection
        val infiniteScript = """
            x = 0
            while True:
                x = x + 1
        """.trimIndent()
        val loopRes = DraftRigScriptEngine.runScript(baseScene, infiniteScript, timeoutMs = 250L)
        assertFalse("Infinite loop must terminate cleanly", loopRes.ok)
        assertTrue(
            "Error must indicate timeout protection, got: ${loopRes.error}",
            loopRes.error.contains("timed out", ignoreCase = true)
        )
        assertEquals(baseScene.nodes.size, loopRes.scene.nodes.size)

        // 3. Sandbox blocks OS imports
        val osScript = """
            import os
            print("should never execute")
        """.trimIndent()
        val osRes = DraftRigScriptEngine.runScript(baseScene, osScript)
        assertFalse("import os must be rejected in sandbox", osRes.ok)
        assertEquals(baseScene.nodes.size, osRes.scene.nodes.size)

        // 4. Mid-script invalid command aborts atomically with zero partial mutations
        val invalidScript = """
            import dpy
            dpy.add_primitive("cube", "ShouldNotPersist")
            dpy.non_existent_command(123)
        """.trimIndent()
        val invalidRes = DraftRigScriptEngine.runScript(baseScene, invalidScript)
        assertFalse("Unknown dpy command must fail cleanly", invalidRes.ok)
        assertEquals("Atomic abort must keep scene untouched", baseScene.nodes.size, invalidRes.scene.nodes.size)
    }

    @Test
    fun allSixProTemplatesExecuteCleanlyWithinSandboxLimits() {
        assertEquals(9, DraftRigScriptTemplates.ALL.size)
        for (tpl in DraftRigScriptTemplates.ALL) {
            val res = DraftRigScriptEngine.runScript(SceneDocument(), tpl.code)
            assertTrue("Template '${tpl.title}' failed: ${res.error}", res.ok)
            assertTrue("Template '${tpl.title}' should run within 1..500 ops", res.appliedOps in 1..NativePythonBridge.MAX_SCRIPT_COMMANDS)
            assertTrue("Template '${tpl.title}' should create at least 1 node", res.createdNodes > 0)
            assertTrue("Template '${tpl.title}' should emit console output", res.logs.isNotEmpty())
        }
    }

    @Test
    fun viewModelRunDraftRigScriptCreatesSingleAtomicUndoCheckpoint() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)

        val baselineScene = vm.uiState.value.scene
        val baselineNodeCount = baselineScene.nodes.size
        val baselineUndoCount = vm.undoStackSize

        val multiOpScript = """
            import dpy
            dpy.add_primitive("cube", "Undo_A", x=-2.0, y=1.0, z=0.0)
            dpy.add_primitive("sphere", "Undo_B", x=2.0, y=1.0, z=0.0)
            dpy.array_linear("cone", "Undo_Line", count=3, startX=0.0, startY=0.5, startZ=2.0, stepX=1.0)
            print("Undo batch ready")
        """.trimIndent()

        vm.runDraftRigScript(multiOpScript)

        // Wait cleanly for Dispatchers.Default coroutine to post back to main looper
        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.isScriptRunning && System.currentTimeMillis() < deadline) {
            Thread.sleep(15)
            shadowOf(Looper.getMainLooper()).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()

        val afterRun = vm.uiState.value
        assertFalse("Script should have finished running", afterRun.isScriptRunning)
        assertNull("Script error should be null, got: ${afterRun.lastScriptError}", afterRun.lastScriptError)
        assertEquals(baselineNodeCount + 5, afterRun.scene.nodes.size)
        assertEquals("Entire script must push exactly ONE Undo checkpoint", baselineUndoCount + 1, vm.undoStackSize)
        assertTrue(afterRun.canUndo)
        assertTrue(afterRun.lastScriptLogs.any { it.contains("Undo batch ready") })
        assertNotNull(afterRun.lastScriptStats)

        // Single 1-tap undo reverts ALL 5 nodes created by the script
        vm.undo()
        assertEquals(baselineNodeCount, vm.uiState.value.scene.nodes.size)
        assertFalse(vm.uiState.value.scene.nodes.any { it.name.startsWith("Undo_") })
    }

    @Test
    fun unicodeEmojiLogsKeywordDeleteAndConsecutiveRunsWorkCleanly() {
        val script1 = """
            import dpy
            dpy.add_primitive("cube", "Temp_Block", x=1.0, y=1.0, z=1.0)
            dpy.delete(name="Temp_Block")
            dpy.add_terrain("Odia_Peak", size=12.0, height=2.5, seed=7, resolution=10, color="#4D7C52")
            print("🏔️ ଓଡ଼ିଆ 3D Terrain OK!")
        """.trimIndent()

        val res1 = DraftRigScriptEngine.runScript(SceneDocument(), script1)
        assertTrue("Unicode & keyword delete script failed: ${res1.error}", res1.ok)
        assertFalse("Temp_Block must be deleted via keyword arg", res1.scene.nodes.any { it.name == "Temp_Block" })
        val terrain = res1.scene.nodes.first { it.name == "Odia_Peak" }.mesh!!
        assertEquals("Terrain colors array must match vertices length", terrain.vertices.size, terrain.colors.size)
        assertTrue(terrain.useVertexColors)
        assertTrue(res1.logs.any { it.contains("ଓଡ଼ିଆ") })

        // Verify consecutive run on already-populated scene
        val res2 = DraftRigScriptEngine.runScript(res1.scene, DraftRigScriptTemplates.ALL.first().code)
        assertTrue("Second consecutive script run failed: ${res2.error}", res2.ok)
        assertTrue(res2.scene.nodes.any { it.name == "Alpine_Ridge" })
        assertTrue(res2.scene.nodes.any { it.name == "Summit_Flag" })
    }
}

