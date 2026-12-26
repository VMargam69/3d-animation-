package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9BFluentPipeDslTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    @Test
    fun chainedPipeBuildAppliesMaterialShiftTurnAndResize() {
        val script = """
            import dpy
            part = (
                dpy.box(2.0, 1.0, 0.4, name='Panel')
                | dpy.mat('#3B82F6', roughness=0.35, metallic=0.6)
                | dpy.shift(1.5, 0.5, -0.25)
                | dpy.turn(0.0, 30.0, 0.0)
                | dpy.resize(1.2, 2.0, 1.0)
            )
            print('part=' + str(part))
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Chained pipe build failed: ${res.error}", res.ok)
        val panel = res.scene.nodes.firstOrNull { it.name == "Panel" }
        assertNotNull("Panel must exist", panel)
        assertEquals(0.35f, panel!!.material.roughness, 0.01f)
        assertEquals(0.6f, panel.material.metallic, 0.01f)
        assertEquals(1.5f, panel.transform.position.x, 0.01f)
        assertEquals(0.5f, panel.transform.position.y, 0.01f)
        assertEquals(-0.25f, panel.transform.position.z, 0.01f)
        assertEquals(30.0f, panel.transform.rotation.y, 0.05f)
        assertEquals(1.2f, panel.transform.scale.x, 0.01f)
        assertEquals(2.0f, panel.transform.scale.y, 0.01f)
        assertEquals(1.0f, panel.transform.scale.z, 0.01f)
        assertTrue(res.logs.any { it == "part=Panel" })
    }

    @Test
    fun booleanPipeMultiOffsetBatchCutsAndRemovesTempTools() {
        val batchScript = """
            import dpy
            plate = (
                dpy.box(2.0, 1.0, 0.4, name='Plate')
                | dpy.cut(dpy.cyl(0.3, 1.0), at=[(-0.5, 0.0, 0.0), (0.5, 0.0, 0.0)])
            )
            print('plate=' + str(plate))
        """.trimIndent()

        val trace = NativePythonBridge.evaluateKotlinFallback(batchScript)
        assertTrue("Multi-offset boolean batch script failed: ${trace.error}", trace.ok)
        val boolCmds = trace.commands.filter { it.optString("op") == "boolean_manifold" }
        assertEquals("Expected 2 boolean_manifold commands for 2 offsets", 2, boolCmds.size)
        assertEquals("DIFFERENCE", boolCmds[0].optString("mode"))
        assertEquals("DIFFERENCE", boolCmds[1].optString("mode"))
        assertTrue(boolCmds.all { it.optBoolean("delete_cutter") })
        assertEquals("_pipe_tmp_1", boolCmds[0].optString("cutter_name"))
        assertEquals("_pipe_tmp_2", boolCmds[1].optString("cutter_name"))
        assertTrue(
            "Template cutter _pipe_1 must be deleted when keep_tool=False",
            trace.commands.any { it.optString("op") == "delete" && it.optString("name") == "_pipe_1" }
        )

        val singleScript = """
            import dpy
            plate = (
                dpy.box(2.0, 1.0, 0.4, name='Plate')
                | dpy.cut(dpy.cyl(0.3, 1.0), at=[(-0.5, 0.0, 0.0)])
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), singleScript)
        assertTrue("Single-offset boolean cut failed: ${res.error}", res.ok)
        assertNotNull("Plate must exist", res.scene.nodes.firstOrNull { it.name == "Plate" })
        assertTrue(
            "All temporary boolean cutter nodes must be deleted",
            res.scene.nodes.none { it.name.startsWith("_pipe_tmp_") }
        )
        assertNull("Template cutter _pipe_1 must be deleted when keep_tool=False", res.scene.nodes.firstOrNull { it.name == "_pipe_1" })
    }

    @Test
    fun functionalFallbackMatchesPipeModeResults() {
        val script = """
            import dpy
            base = dpy.box(2.0, 0.6, 1.0, name='FuncBase')
            hole = dpy.cyl(0.2, 1.0, name='FuncHole')
            dpy.cut(base, hole)
            dpy.mat(base, '#FF0000', roughness=0.25, metallic=0.8)
            dpy.shift(base, 0.5, 1.0, -0.5)
            dpy.mirror(base, 'x', weld=True)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Functional fallback failed: ${res.error}", res.ok)
        val base = res.scene.nodes.firstOrNull { it.name == "FuncBase" }
        assertNotNull("FuncBase must exist", base)
        assertNull("FuncHole must be deleted by dpy.cut(base, hole)", res.scene.nodes.firstOrNull { it.name == "FuncHole" })
        assertEquals(0.25f, base!!.material.roughness, 0.01f)
        assertEquals(0.8f, base.material.metallic, 0.01f)
        assertEquals(0.5f, base.transform.position.x, 0.01f)
        assertEquals(1.0f, base.transform.position.y, 0.01f)
        assertEquals(-0.5f, base.transform.position.z, 0.01f)
    }

    @Test
    fun relationalOnAndAlignPlaceObjectsWithZeroGap() {
        val script = """
            import dpy
            base = dpy.box(4.0, 1.0, 4.0, name='Pedestal') | dpy.align('y', dpy.MIN, 0.0)
            top = dpy.box(1.0, 0.6, 1.0, name='Block') | dpy.on(base, gap=0.0)
            side = dpy.box(0.8, 0.4, 0.8, name='SideBlock')
            dpy.align(side, 'y', dpy.MIN, 0.0)
            dpy.align(side, 'x', dpy.MAX, 2.0)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("on + align script failed: ${res.error}", res.ok)
        val pedestal = res.scene.nodes.first { it.name == "Pedestal" }
        val block = res.scene.nodes.first { it.name == "Block" }
        val side = res.scene.nodes.first { it.name == "SideBlock" }

        assertEquals(0.5f, pedestal.transform.position.y, 0.02f)
        assertEquals(1.3f, block.transform.position.y, 0.05f)
        assertEquals(0.2f, side.transform.position.y, 0.02f)
        assertEquals(1.6f, side.transform.position.x, 0.02f)
    }

    @Test
    fun bareSelectorConstantsResolveIdenticallyToLowercaseStrings() {
        val script = """
            import dpy
            print('top=' + dpy.TOP)
            print('bottom=' + dpy.BOTTOM)
            print('sides=' + dpy.SIDES)
            print('vertical=' + dpy.VERTICAL)
            print('rim=' + dpy.RIM)
            print('min=' + dpy.MIN)
            print('center=' + dpy.CENTER)
            print('max=' + dpy.MAX)
            print('eq=' + str(dpy.MIN == 'min' and dpy.CENTER == 'center' and dpy.MAX == 'max'))
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Bare constants script failed: ${res.error}", res.ok)
        assertTrue(res.logs.contains("top=top"))
        assertTrue(res.logs.contains("bottom=bottom"))
        assertTrue(res.logs.contains("sides=sides"))
        assertTrue(res.logs.contains("vertical=vertical"))
        assertTrue(res.logs.contains("rim=rim"))
        assertTrue(res.logs.contains("min=min"))
        assertTrue(res.logs.contains("center=center"))
        assertTrue(res.logs.contains("max=max"))
        assertTrue(res.logs.contains("eq=True"))
    }

    @Test
    fun autoSegmentClampAndSmoothLevelClampAndPipeCurveWork() {
        val script = """
            import dpy
            s_hi = dpy.sphere(0.5, segments=128)
            s_lo = dpy.cyl(0.4, 1.0, segments=2)
            t = dpy.torus(0.6, tube=0.15, segments=90)
            b = dpy.box(1.0, 1.0, 1.0, name='SmoothMe') | dpy.smooth(levels=9)
            curve = dpy.pipe('0,0,0;0,1,0;1,1,0', radius=0.05, segments=96, color='#F59E0B', roughness=0.4)
            print('s_hi=' + str(s_hi._segments))
            print('s_lo=' + str(s_lo._segments))
            print('t=' + str(t._segments))
            print('lvl=' + str(b._smooth_levels))
            print('cseg=' + str(curve._segments))
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Clamp test script failed: ${res.error}", res.ok)
        assertTrue(res.logs.contains("s_hi=48"))
        assertTrue(res.logs.contains("s_lo=6"))
        assertTrue(res.logs.contains("t=48"))
        assertTrue(res.logs.contains("lvl=3"))
        assertTrue(res.logs.contains("cseg=48"))
        assertNotNull("Auto-named _pipe_1 must exist", res.scene.nodes.firstOrNull { it.name == "_pipe_1" })
        assertNotNull("Auto-named _pipe_2 must exist", res.scene.nodes.firstOrNull { it.name == "_pipe_2" })
    }

    @Test
    fun standardPythonBitwiseOrAndStandaloneMirrorUnaffected() {
        val script = """
            import dpy
            x = 3 | 4
            print('bits=' + str(x))
            dpy.add_primitive(kind='cube', name='SymBox', x=0.0, y=1.0, z=0.0)
            dpy.mirror('SymBox', axis='x')
            dpy.cone(0.4, 0.9, name='MirrorCopySrc') | dpy.mirror(new_name='MirrorCopyDst', axis='X')
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Bitwise OR / mirror compat failed: ${res.error}", res.ok)
        assertTrue(res.logs.contains("bits=7"))
        val symBox = res.scene.nodes.firstOrNull { it.name == "SymBox" }
        assertNotNull(symBox)
        assertEquals(PrimitiveKind.CUSTOM, symBox!!.primitiveKind)
        assertNotNull("MirrorCopyDst must exist", res.scene.nodes.firstOrNull { it.name == "MirrorCopyDst" })
    }

    @Test
    fun guardrailsPocketPyHelpersKnowledgeCoreAndElevenSubSkills() {
        val cppFile = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp")
        val cppText = cppFile.readText()
        val start = cppText.indexOf("static const char* kDpyPythonHelpers = R\"PY(")
        val end = cppText.indexOf(")PY\";", start)
        assertTrue("kDpyPythonHelpers must exist", start >= 0 && end > start)
        val helpers = cppText.substring(start, end)

        val requiredTokens = listOf(
            "TOP = 'top'", "BOTTOM = 'bottom'", "SIDES = 'sides'",
            "VERTICAL = 'vertical'", "RIM = 'rim'",
            "MIN = 'min'", "CENTER = 'center'", "MAX = 'max'",
            "def _clamp_seg(", "def _clamp_smooth(", "def _next_pipe_name(",
            "class _DpyPipeOp:", "def __or__(",
            "def box(", "def sphere(", "def cyl(", "def cone(", "def torus(", "def pipe(",
            "def cut(", "def join(", "def intersect(", "def on(", "def align(",
            "def mat(", "def mirror(", "def smooth(", "def shift(", "def turn(", "def resize(",
            "apply_mirror_weld(", "add_curve_tube("
        )
        for (tok in requiredTokens) {
            assertTrue("kDpyPythonHelpers missing '$tok'", helpers.contains(tok))
        }
        assertFalse(
            "kDpyPythonHelpers must have zero mutable list/dict defaults",
            Regex("""def\s+\w+\([^)]*=\s*(\[\]|\{\})""").containsMatchIn(helpers)
        )

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue(
            "Knowledge core bytes (${core.toByteArray().size}) must be >= 58701",
            core.toByteArray().size >= 58_701
        )
        assertTrue(core.contains("<FLUENT_PIPE_DSL>"))
        assertTrue(core.contains("dpy.align"))
        assertTrue(core.contains("dpy.MIN"))

        val forbiddenBrands = listOf(
            "CapCut", "KineMaster", "Blender", "Prisma3D", "Pixar",
            "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy",
            "Gemini", "ChatGPT", "Claude"
        )
        for (brand in forbiddenBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("helpers must not contain '$brand'", rx.containsMatchIn(helpers))
            assertFalse("knowledge core must not contain '$brand'", rx.containsMatchIn(core))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals(11, subSkills.size)
        val modeling = subSkills.firstOrNull { it.zipPath.contains("draftrig-modeling-recipes") }
        val rigging = subSkills.firstOrNull { it.zipPath.contains("draftrig-character-rigging") }
        assertNotNull(modeling)
        assertNotNull(rigging)
        assertTrue(modeling!!.markdown.contains("dpy.align"))
        assertTrue(rigging!!.markdown.contains("dpy.mirror('x', weld=True)"))
    }
}
