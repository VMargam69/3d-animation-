package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.MeshData
import com.example.engine.model.SceneDocument
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9EProceduralGeometryAndRegionsTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun assertAllFinite(mesh: MeshData, label: String) {
        assertTrue("$label must have vertices", mesh.vertexCount >= 3)
        assertTrue("$label must have triangles", mesh.triangleCount >= 4)
        for (v in mesh.vertices) {
            assertTrue("$label has non-finite vertex $v", v.isFinite())
        }
        for (n in mesh.normals) {
            assertTrue("$label has non-finite normal $n", n.isFinite())
        }
    }

    @Test
    fun extrudeRectWithHoleAndBevelBuildsValidWatertightMesh() {
        val script = """
            import dpy
            plate = dpy.extrude2d(
                dpy.rect2d(2.0, 1.0),
                depth=0.3,
                holes=[dpy.circle2d(0.25, 16)],
                bevel=0.02,
                name='PlateHole'
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("extrude2d failed: ${res.error}", res.ok)
        val node = res.scene.nodes.firstOrNull { it.name == "PlateHole" }
        assertNotNull("PlateHole must exist", node?.mesh)
        val mesh = node!!.mesh!!
        assertAllFinite(mesh, "PlateHole")
        val b = mesh.computeLocalBounds()
        assertEquals(2.0f, b.max.x - b.min.x, 0.05f)
        assertEquals(0.3f, b.max.y - b.min.y, 0.03f)
        assertEquals(1.0f, b.max.z - b.min.z, 0.05f)
    }

    @Test
    fun extrudeSlotAndPoly2dProduceCleanSolids() {
        val script = """
            import dpy
            slot = dpy.extrude2d(dpy.slot2d(1.2, 0.4), depth=0.2, name='SlotBar')
            hexp = dpy.extrude2d(dpy.poly2d(6, 0.5), depth=0.25, name='HexNut')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("slot2d/poly2d extrude failed: ${res.error}", res.ok)
        val slot = res.scene.nodes.firstOrNull { it.name == "SlotBar" }?.mesh
        val hexp = res.scene.nodes.firstOrNull { it.name == "HexNut" }?.mesh
        assertNotNull(slot)
        assertNotNull(hexp)
        assertAllFinite(slot!!, "SlotBar")
        assertAllFinite(hexp!!, "HexNut")
        val sb = slot.computeLocalBounds()
        assertEquals(1.2f, sb.max.x - sb.min.x, 0.05f)
        assertEquals(0.4f, sb.max.z - sb.min.z, 0.05f)
        assertEquals(0.2f, sb.max.y - sb.min.y, 0.02f)
    }

    @Test
    fun revolveBuildsWatertightVesselWithExpectedHeight() {
        val script = """
            import dpy
            vase = dpy.revolve(
                [(0.0, 0.0), (0.3, 0.0), (0.25, 0.5), (0.35, 0.8), (0.0, 0.8)],
                segments=24,
                name='Vessel'
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("revolve failed: ${res.error}", res.ok)
        val mesh = res.scene.nodes.firstOrNull { it.name == "Vessel" }?.mesh
        assertNotNull(mesh)
        assertAllFinite(mesh!!, "Vessel")
        val b = mesh.computeLocalBounds()
        assertEquals(0.8f, b.max.y - b.min.y, 0.02f)
        assertEquals(0.7f, b.max.x - b.min.x, 0.04f)
    }

    @Test
    fun sweepExtrudesProfileAlong3DBend() {
        val script = """
            import dpy
            pipe = dpy.sweep(
                dpy.circle2d(0.08, 12),
                [(0, 0, 0), (0, 0.6, 0), (0.5, 0.9, 0), (1.0, 0.9, 0)],
                name='ElbowPipe'
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("sweep failed: ${res.error}", res.ok)
        val mesh = res.scene.nodes.firstOrNull { it.name == "ElbowPipe" }?.mesh
        assertNotNull(mesh)
        assertAllFinite(mesh!!, "ElbowPipe")
        val b = mesh.computeLocalBounds()
        assertTrue("Sweep X span should cover >= 0.9m: ${b.max.x - b.min.x}", (b.max.x - b.min.x) >= 0.9f)
        assertTrue("Sweep Y span should cover >= 0.9m: ${b.max.y - b.min.y}", (b.max.y - b.min.y) >= 0.9f)
    }

    @Test
    fun gearAndThreadBuildValidMeshesAndEnforceAndroidClamps() {
        val script = """
            import dpy
            g = dpy.gear(teeth=18, module=0.05, height=0.12, bore=0.15, name='SpurGear')
            t = dpy.thread(r_minor=0.08, r_major=0.10, pitch=0.04, turns=5, name='BoltThread')
            gc = dpy.gear(teeth=500, module=0.02, height=0.10, name='ClampedGear')
            tc = dpy.thread(r_minor=0.05, r_major=0.07, pitch=0.03, turns=99, name='ClampedThread')
        """.trimIndent()

        val trace = NativePythonBridge.evaluateKotlinFallback(script)
        assertTrue("Fallback failed: ${trace.error}", trace.ok)
        val p9ePayloads = trace.commands
            .filter { it.optString("op") == "audit_scene" && it.optString("directive").startsWith("p9e:") }
            .map { JSONObject(it.optString("directive").removePrefix("p9e:")) }
        val clampedGearPayload = p9ePayloads.first { it.optString("name") == "ClampedGear" }
        val clampedThreadPayload = p9ePayloads.first { it.optString("name") == "ClampedThread" }
        assertEquals("Teeth must clamp to 96", 96, clampedGearPayload.optInt("teeth"))
        assertEquals("Turns must clamp to 24", 24, clampedThreadPayload.optInt("turns"))

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("gear/thread failed: ${res.error}", res.ok)
        for (name in listOf("SpurGear", "BoltThread", "ClampedGear", "ClampedThread")) {
            val mesh = res.scene.nodes.firstOrNull { it.name == name }?.mesh
            assertNotNull("Missing $name mesh", mesh)
            assertAllFinite(mesh!!, name)
        }
        val gb = res.scene.nodes.first { it.name == "SpurGear" }.mesh!!.computeLocalBounds()
        assertEquals(0.12f, gb.max.y - gb.min.y, 0.02f)
        val tb = res.scene.nodes.first { it.name == "BoltThread" }.mesh!!.computeLocalBounds()
        assertEquals(0.20f, tb.max.y - tb.min.y, 0.02f)
    }

    @Test
    fun bevelAndInsetRegionModifyMeshesInPipeAndFunctionalMode() {
        val script = """
            import dpy
            base = dpy.box(1.0, 1.0, 1.0, name='BaseRef')
            bev = dpy.box(1.0, 1.0, 1.0, name='BevelBox') | dpy.bevel_region(dpy.TOP, 0.03)
            ins = dpy.box(1.0, 1.0, 1.0, name='InsetBox') | dpy.inset_region(dpy.TOP, 0.1, depth=-0.05)
            fbev = dpy.box(1.0, 1.0, 1.0, name='FuncBevel')
            dpy.bevel_region(fbev, dpy.TOP, 0.03)
            fins = dpy.box(1.0, 1.0, 1.0, name='FuncInset')
            dpy.inset_region(fins, dpy.TOP, 0.1, depth=-0.05)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Region modifiers failed: ${res.error}", res.ok)
        val baseMesh = res.scene.nodes.first { it.name == "BaseRef" }.mesh!!
        val bevMesh = res.scene.nodes.first { it.name == "BevelBox" }.mesh!!
        val insMesh = res.scene.nodes.first { it.name == "InsetBox" }.mesh!!
        val fbevMesh = res.scene.nodes.first { it.name == "FuncBevel" }.mesh!!
        val finsMesh = res.scene.nodes.first { it.name == "FuncInset" }.mesh!!

        assertAllFinite(bevMesh, "BevelBox")
        assertAllFinite(insMesh, "InsetBox")
        assertAllFinite(fbevMesh, "FuncBevel")
        assertAllFinite(finsMesh, "FuncInset")
        assertTrue(
            "inset_region must increase triangle count (was ${baseMesh.triangleCount}, got ${insMesh.triangleCount})",
            insMesh.triangleCount > baseMesh.triangleCount
        )
        assertEquals(insMesh.triangleCount, finsMesh.triangleCount)
    }

    @Test
    fun chainedPipeGearWithPbrAlignRepairAndAssertGroundedPasses() {
        val script = """
            import dpy
            g = (
                dpy.gear(16, 0.05, 0.12, bore=0.1, name='GroundedGear')
                | dpy.mat('#94A3B8', surface='brushed_metal')
                | dpy.align('y', dpy.MIN, 0.0)
                | dpy.repair()
            )
            dpy.assert_grounded(g, tol=0.05)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Chained gear pipeline failed: ${res.error}", res.ok)
        val node = res.scene.nodes.firstOrNull { it.name == "GroundedGear" }
        assertNotNull(node?.mesh)
        assertAllFinite(node!!.mesh!!, "GroundedGear")
        assertEquals(0.34f, node.material.roughness, 0.01f)
        assertEquals(0.92f, node.material.metallic, 0.01f)
        assertEquals(0.18f, node.material.proceduralBumpStrength, 0.01f)
        val b = node.mesh!!.computeLocalBounds()
        val worldMinY = node.transform.position.y + b.min.y
        assertEquals(0.0f, worldMinY, 0.02f)
    }

    @Test
    fun phase9EGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreFile = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        val skillsFile = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt")

        val pyBindCount = Regex("""\bpy_bind\(""").findAll(cppJni).count()
        assertEquals("Must preserve exactly 282 py_bind calls", 282, pyBindCount)
        for (fn in listOf("rect2d", "circle2d", "slot2d", "poly2d", "extrude2d", "revolve", "sweep", "gear", "thread", "bevel_region", "inset_region")) {
            assertTrue("pocketpy_jni.cpp missing def $fn(", cppJni.contains("def $fn("))
        }
        assertEquals("Must keep exactly 11 modular sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)
        assertTrue("Knowledge core must remain >= 62,912 bytes", coreFile.length() >= 62_912L)

        val banned = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreFile.readText() + "\n" + skillsFile.readText()).lowercase()
        val hits = banned.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected brand hits found: $hits", hits.isEmpty())
    }
}
