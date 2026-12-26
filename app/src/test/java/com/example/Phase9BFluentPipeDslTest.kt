package com.example

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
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
    fun watertightCsgPipeChainDeletesCutterAppliesMaterialAndPlacesOnWorkbench() {
        val script = """
            import dpy
            dpy.box('Workbench', size=(4.0, 0.8, 3.0), pos=(0.0, 0.4, 0.0), color='#64748B', roughness=0.8)
            plate = (
                dpy.box('Plate', size=(2.0, 0.2, 1.5), pos=(0.0, 2.0, 0.0))
                | dpy.cut(dpy.cyl('Hole', size=(0.4, 0.5, 0.4), pos=(0.0, 2.0, 0.0)))
                | dpy.mat('#38BDF8', metallic=0.6, roughness=0.25)
                | dpy.on('Workbench')
            )
            print('plate=' + str(plate))
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("CSG pipe script failed: ${res.error}", res.ok)

        val workbench = res.scene.nodes.firstOrNull { it.name == "Workbench" }
        val plate = res.scene.nodes.firstOrNull { it.name == "Plate" }
        val hole = res.scene.nodes.firstOrNull { it.name == "Hole" }
        assertNotNull("Workbench must exist", workbench)
        assertNotNull("Plate must exist", plate)
        assertNull("Hole cutter must be deleted by dpy.cut(delete_cutter=True)", hole)

        val mat = plate!!.material
        assertEquals(0.6f, mat.metallic, 0.01f)
        assertEquals(0.25f, mat.roughness, 0.01f)
        assertEquals(0.9f, plate.transform.position.y, 0.12f)
        assertTrue("Expected str(plate) log", res.logs.any { it == "plate=Plate" })
    }

    @Test
    fun smoothOrganicBlendJoinAndMirrorPipeWork() {
        val script = """
            import dpy
            torso = (
                dpy.sphere('Torso', size=(0.8, 1.0, 0.6), pos=(0.2, 1.2, 0.0))
                | dpy.join(dpy.sphere('Shoulder', size=(0.5, 0.5, 0.5), pos=(0.55, 1.45, 0.0)), smooth_k=0.025)
                | dpy.mirror('Torso_Copy', axis='X')
            )
            print('torso=' + str(torso))
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Smooth join + mirror pipe failed: ${res.error}", res.ok)
        assertNotNull("Torso must exist", res.scene.nodes.firstOrNull { it.name == "Torso" })
        assertNotNull("Torso_Copy must exist", res.scene.nodes.firstOrNull { it.name == "Torso_Copy" })
        assertNull("Shoulder helper must be removed after smooth union", res.scene.nodes.firstOrNull { it.name == "Shoulder" })
    }

    @Test
    fun transformAndSmoothPipesUpdatePoseAndSubdivideMesh() {
        val script = """
            import dpy
            dpy.box('Crate', size=(1.0, 1.0, 1.0), pos=(0.0, 0.5, 0.0))
            dpy.pipe('Crate') | dpy.shift(1.0, 0.5, -0.5) | dpy.turn(0.0, 45.0, 0.0) | dpy.resize(2.0, 1.5, 2.0) | dpy.smooth(levels=1)
        """.trimIndent()

        val baseline = DraftRigScriptEngine.runScript(
            SceneDocument(),
            "import dpy\ndpy.box('Crate', size=(1.0, 1.0, 1.0), pos=(0.0, 0.5, 0.0))"
        )
        assertTrue(baseline.ok)
        val baseTris = baseline.scene.nodes.first { it.name == "Crate" }.mesh?.triangleCount ?: 0

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Transform + smooth pipe failed: ${res.error}", res.ok)
        val crate = res.scene.nodes.firstOrNull { it.name == "Crate" }
        assertNotNull(crate)
        assertEquals(1.0f, crate!!.transform.position.x, 0.01f)
        assertEquals(0.5f, crate.transform.position.y, 0.01f)
        assertEquals(-0.5f, crate.transform.position.z, 0.01f)
        assertEquals(45.0f, crate.transform.rotation.y, 0.05f)
        assertEquals(2.0f, crate.transform.scale.x, 0.01f)
        assertEquals(1.5f, crate.transform.scale.y, 0.01f)
        assertEquals(2.0f, crate.transform.scale.z, 0.01f)
        assertTrue(
            "Subdivided crate should have more triangles than base ($baseTris)",
            (crate.mesh?.triangleCount ?: 0) > baseTris
        )
    }

    @Test
    fun integerBitwiseOrAndStandaloneMirrorRemainUnbroken() {
        val script = """
            import dpy
            x = 3 | 4
            print('bits=' + str(x))
            dpy.add_primitive(kind='cube', name='SymBox', x=0.0, y=1.0, z=0.0)
            dpy.mirror('SymBox', axis='x')
            dpy.add_part(name='P_Cone', kind='cone', pos=(2.0, 0.5, 0.0), size=(0.5, 1.0, 0.5))
            dpy.cone('Cone2', size=(0.5, 1.0, 0.5), pos=(-2.0, 0.5, 0.0)) | dpy.mat('#F59E0B', emission=1.5)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Bitwise OR / standalone mirror script failed: ${res.error}", res.ok)
        assertTrue("Expected bitwise 3 | 4 == 7", res.logs.any { it == "bits=7" })
        val symBox = res.scene.nodes.firstOrNull { it.name == "SymBox" }
        assertNotNull("SymBox must exist", symBox)
        assertEquals(PrimitiveKind.CUSTOM, symBox!!.primitiveKind)
        val cone2 = res.scene.nodes.firstOrNull { it.name == "Cone2" }
        assertNotNull("Cone2 must exist", cone2)
        assertTrue("Expected emission > 0 on Cone2", cone2!!.material.emissionStrength > 0f)
    }

    @Test
    fun cppPocketPyAndAiSkillParityContract() {
        val cppFile = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val helperStart = cppText.indexOf("static const char* kDpyPythonHelpers = R\"PY(")
        val helperEnd = cppText.indexOf(")PY\";", helperStart)
        assertTrue("kDpyPythonHelpers block must exist", helperStart >= 0 && helperEnd > helperStart)
        val helpers = cppText.substring(helperStart, helperEnd)

        val requiredDefs = listOf(
            "class _DpyPipeOp:",
            "def __or__(self, other):",
            "def __str__(self):",
            "def pipe(",
            "def box(",
            "def sphere(",
            "def cyl(",
            "def cone(",
            "def torus(",
            "def cut(",
            "def join(",
            "def intersect(",
            "def on(",
            "def mat(",
            "def smooth(",
            "def shift(",
            "def turn(",
            "def resize(",
            "def mirror("
        )
        for (defToken in requiredDefs) {
            assertTrue("kDpyPythonHelpers missing '$defToken'", helpers.contains(defToken))
        }
        assertFalse(
            "kDpyPythonHelpers must not contain mutable list/dict defaults",
            Regex("""def\s+\w+\([^)]*=\s*(\[\]|\{\})""").containsMatchIn(helpers)
        )

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue(
            "Knowledge core bytes (${core.toByteArray().size}) must be >= 58701",
            core.toByteArray().size >= 58_701
        )
        assertTrue("Knowledge core must include <FLUENT_PIPE_DSL>", core.contains("<FLUENT_PIPE_DSL>"))

        val compact = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue("Compact prompt must include <FLUENT_PIPE_DSL>", compact.contains("<FLUENT_PIPE_DSL>"))
        assertTrue(
            "Compact prompt (${compact.toByteArray().size} B) must be smaller than full core (${core.toByteArray().size} B)",
            compact.toByteArray().size < core.toByteArray().size
        )

        val forbiddenBrands = listOf(
            "CapCut", "KineMaster", "Blender", "Prisma3D", "Pixar",
            "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy",
            "Gemini", "ChatGPT", "Claude"
        )
        for (brand in forbiddenBrands) {
            val regex = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("Knowledge core must not contain brand '$brand'", regex.containsMatchIn(core))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Must retain exact 11 sub-skills", 11, subSkills.size)
        val modelingSkill = subSkills.firstOrNull { it.zipPath.contains("draftrig-modeling-recipes") }
        assertNotNull("draftrig-modeling-recipes sub-skill must exist", modelingSkill)
        assertTrue("Modeling sub-skill must mention dpy.cut", modelingSkill!!.markdown.contains("dpy.cut"))
    }
}
