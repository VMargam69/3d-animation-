package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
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
class Phase9DProPbrAndMeshRepairTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun evalCommands(script: String): List<JSONObject> {
        val trace = NativePythonBridge.evaluateKotlinFallback(script)
        assertTrue("Fallback returned error: ${trace.error}", trace.ok)
        return trace.commands
    }

    @Test
    fun pipeMatSkinPresetAppliesFullOpenPbrChannels() {
        val script = """
            import dpy
            head = dpy.sphere(0.3, name='HeroPart') | dpy.mat('#F2B892', surface='skin')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Skin preset pipe failed: ${res.error}", res.ok)
        val node = res.scene.nodes.firstOrNull { it.name == "HeroPart" }
        assertNotNull("HeroPart must exist", node)
        assertEquals(0.48f, node!!.material.roughness, 0.01f)
        assertEquals(0.00f, node.material.metallic, 0.01f)
        assertEquals(0.45f, node.material.subsurface, 0.01f)
        assertEquals(0.08f, node.material.clearcoat, 0.01f)
        assertEquals(0.08f, node.material.proceduralBumpStrength, 0.01f)
    }

    @Test
    fun explicitKwargsOverrideSurfacePresetAndClampToUnit() {
        val script = """
            import dpy
            vase = dpy.cyl(0.25, 0.8, name='Vase') | dpy.mat('#E2E8F0', surface='ceramic', roughness=0.30, clearcoat=0.95, sss=2.5, bump=-0.3)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Override pipe failed: ${res.error}", res.ok)
        val node = res.scene.nodes.firstOrNull { it.name == "Vase" }
        assertNotNull("Vase must exist", node)
        assertEquals(0.30f, node!!.material.roughness, 0.01f)
        assertEquals(0.00f, node.material.metallic, 0.01f)
        assertEquals(0.95f, node.material.clearcoat, 0.01f)
        assertEquals(1.00f, node.material.subsurface, 0.01f)
        assertEquals(0.00f, node.material.proceduralBumpStrength, 0.01f)
    }

    @Test
    fun functionalMatFallbackMatchesPipeModeOneToOne() {
        val script = """
            import dpy
            a = dpy.box(1.0, 0.5, 0.5, name='PipeBar') | dpy.mat('#64748B', surface='brushed_metal')
            b = dpy.box(1.0, 0.5, 0.5, name='FuncBar')
            dpy.mat(b, '#64748B', surface='brushed_metal')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Functional vs pipe mat failed: ${res.error}", res.ok)
        val pipeBar = res.scene.nodes.firstOrNull { it.name == "PipeBar" }
        val funcBar = res.scene.nodes.firstOrNull { it.name == "FuncBar" }
        assertNotNull(pipeBar)
        assertNotNull(funcBar)
        assertEquals(pipeBar!!.material.roughness, funcBar!!.material.roughness, 0.001f)
        assertEquals(pipeBar.material.metallic, funcBar.material.metallic, 0.001f)
        assertEquals(pipeBar.material.proceduralBumpStrength, funcBar.material.proceduralBumpStrength, 0.001f)
        assertEquals(pipeBar.material.clearcoat, funcBar.material.clearcoat, 0.001f)
        assertEquals(pipeBar.material.subsurface, funcBar.material.subsurface, 0.001f)
        assertEquals(0.34f, funcBar.material.roughness, 0.01f)
        assertEquals(0.92f, funcBar.material.metallic, 0.01f)
        assertEquals(0.18f, funcBar.material.proceduralBumpStrength, 0.01f)
    }

    @Test
    fun allTwelveUniversalSurfacePresetsExecuteWithinUnitBounds() {
        val presets = listOf(
            "matte", "glossy", "skin", "fabric", "leather", "wood",
            "metal", "brushed_metal", "ceramic", "glass", "rubber", "stone"
        )
        val lines = buildString {
            appendLine("import dpy")
            presets.forEachIndexed { idx, preset ->
                appendLine("p_$idx = dpy.box(0.5, 0.5, 0.5, name='S_$preset', pos=(${idx * 1.2}, 0.25, 0.0)) | dpy.mat('#CBD5E1', surface='$preset')")
            }
        }
        val res = DraftRigScriptEngine.runScript(SceneDocument(), lines)
        assertTrue("All 12 presets failed: ${res.error}", res.ok)
        presets.forEach { preset ->
            val node = res.scene.nodes.firstOrNull { it.name == "S_$preset" }
            assertNotNull("Missing node for preset $preset", node)
            val m = node!!.material
            assertTrue("$preset roughness out of [0,1]: ${m.roughness}", m.roughness in 0f..1f)
            assertTrue("$preset metallic out of [0,1]: ${m.metallic}", m.metallic in 0f..1f)
            assertTrue("$preset bump out of [0,1]: ${m.proceduralBumpStrength}", m.proceduralBumpStrength in 0f..1f)
            assertTrue("$preset clearcoat out of [0,1]: ${m.clearcoat}", m.clearcoat in 0f..1f)
            assertTrue("$preset sss out of [0,1]: ${m.subsurface}", m.subsurface in 0f..1f)
        }
    }

    @Test
    fun repairWorksInPipeAndFunctionalModeViaDeformAndClean() {
        val script = """
            import dpy
            a = dpy.box(1.0, 1.0, 1.0, name='PipeMesh') | dpy.repair(smooth_angle=45.0)
            b = dpy.box(1.0, 1.0, 1.0, name='FuncMesh')
            dpy.repair(b, smooth_angle=65.0)
        """.trimIndent()
        val cmds = evalCommands(script)
        val repairs = cmds.filter { it.optString("op") == "deform_and_clean" }
        assertEquals("Expected 2 deform_and_clean commands from pipe+functional repair()", 2, repairs.size)
        assertEquals("PipeMesh", repairs[0].optString("object_name"))
        assertEquals("NONE", repairs[0].optString("deform_type"))
        assertEquals("NONE", repairs[0].optString("sub_op"))
        assertEquals(45.0, repairs[0].optDouble("smoothing_angle_deg"), 0.01)
        assertEquals("FuncMesh", repairs[1].optString("object_name"))
        assertEquals(65.0, repairs[1].optDouble("smoothing_angle_deg"), 0.01)

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Repair end-to-end failed: ${res.error}", res.ok)
        val pipeNode = res.scene.nodes.firstOrNull { it.name == "PipeMesh" }
        val funcNode = res.scene.nodes.firstOrNull { it.name == "FuncMesh" }
        assertNotNull(pipeNode?.mesh)
        assertNotNull(funcNode?.mesh)
        assertTrue("PipeMesh must keep valid triangles", (pipeNode!!.mesh!!.triangleCount) >= 12)
        assertTrue("FuncMesh must keep valid triangles", (funcNode!!.mesh!!.triangleCount) >= 12)
    }

    @Test
    fun smoothSdfBooleansClampResolutionAndSmoothK() {
        val script = """
            import dpy
            a = dpy.box(1.0, 1.0, 1.0, name='BaseA') | dpy.cut(dpy.cyl(0.2, 1.2, name='CutA'), smooth_k=0.03, resolution=256)
            b = dpy.box(1.0, 1.0, 1.0, name='BaseB') | dpy.join(dpy.sphere(0.4, name='JoinB'), smooth_k=0.05, resolution=4)
            c = dpy.box(1.0, 1.0, 1.0, name='BaseC') | dpy.intersect(dpy.sphere(0.6, name='IntC'), smooth_k=0.9, resolution=512)
        """.trimIndent()
        val cmds = evalCommands(script)
        val sdfOps = cmds.filter { it.optString("op") == "boolean_remesh" }
        assertEquals("Expected 3 clamped boolean_remesh commands", 3, sdfOps.size)
        assertEquals("DIFFERENCE", sdfOps[0].optString("mode"))
        assertEquals(80, sdfOps[0].optInt("resolution"))
        assertEquals(0.03, sdfOps[0].optDouble("smooth_k"), 0.001)
        assertEquals("UNION", sdfOps[1].optString("mode"))
        assertEquals(16, sdfOps[1].optInt("resolution"))
        assertEquals(0.05, sdfOps[1].optDouble("smooth_k"), 0.001)
        assertEquals("INTERSECTION", sdfOps[2].optString("mode"))
        assertEquals(80, sdfOps[2].optInt("resolution"))
        assertEquals(0.35, sdfOps[2].optDouble("smooth_k"), 0.001)
    }

    @Test
    fun cppWeldAndCleanHardeningPresentInSource() {
        val root = projectRoot()
        val cppFile = File(root, "app/src/main/cpp/modeling_modifiers.cpp")
        assertTrue("modeling_modifiers.cpp missing", cppFile.exists())
        val src = cppFile.readText()
        val start = src.indexOf("static MeshBuf weldAndClean(")
        assertTrue("weldAndClean function not found", start >= 0)
        val nextFn = src.indexOf("\nstatic ", start + 30).takeIf { it > start } ?: (start + 14000).coerceAtMost(src.length)
        val body = src.substring(start, nextFn)
        assertTrue("Must reject non-finite vertices with remap[i] = -1", body.contains("remap[i] = -1;"))
        assertTrue("Must deduplicate triangles via seenTris", body.contains("seenTris"))
        assertTrue("Must cap small closed boundary loops 3..16", body.contains("loopEdges.size() < 3 || loopEdges.size() > 16"))
        assertTrue("Must check signed volume only when remainingBoundaryEdges == 0", body.contains("if (remainingBoundaryEdges == 0)"))
        assertTrue("Must compute signedVol6 for closed-shell outward winding", body.contains("signedVol6 < -1e-6"))
    }

    @Test
    fun phase9DGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        val root = projectRoot()
        val dpyFile = File(root, "app/src/main/java/com/example/engine/scripting/DpyApiRegistry.kt")
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreFile = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        val skillsFile = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt")

        val pyBindCount = Regex("""\bpy_bind\(""").findAll(cppJni).count()
        assertEquals("Must preserve exactly 280 py_bind calls", 280, pyBindCount)
        assertTrue("DpyApiRegistry.kt must exist", dpyFile.exists())
        assertTrue("pocketpy_jni.cpp must define _DPY_SURFACE_PRESETS", cppJni.contains("_DPY_SURFACE_PRESETS"))
        assertTrue("pocketpy_jni.cpp must define repair()", cppJni.contains("def repair(target=None, smooth_angle=60.0):"))
        assertTrue("pocketpy_jni.cpp must define _clamp_sdf_res", cppJni.contains("def _clamp_sdf_res("))
        assertTrue("pocketpy_jni.cpp must define _clamp_smooth_k", cppJni.contains("def _clamp_smooth_k("))

        assertEquals("Must keep exactly 11 modular sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)
        assertTrue("Knowledge core must remain >= 62,222 bytes", coreFile.length() >= 62_222L)

        val banned = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val textToScan = (coreFile.readText() + "\n" + skillsFile.readText()).lowercase()
        val hits = banned.filter { Regex("""\b$it\b""").containsMatchIn(textToScan) }
        assertTrue("Unexpected brand hits found: $hits", hits.isEmpty())
    }
}
