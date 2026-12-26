package com.example

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 8E contract tests:
 * 1. Tiny smile curve auto-scales thin (< 0.035m Y height) instead of legacy 12 cm beak.
 * 2. Explicit 4-value `x,y,z,r` (`r=0.004`) produces an even thinner tube (< 0.025m Y height)
 *    and honors optional color / roughness.
 * 3. Large curve (>= 0.80m arc length) preserves legacy `0.06f` default (~0.12m diameter).
 * 4. AI Knowledge Core (`>= 56,637` B) and Modular Sub-Skills (`11` skills) include
 *    embedded Pixar eye math, 4-value `x,y,z,r` curve-tube guidance, and vertical capsule warning.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase8ECurveTubeAndPixarFaceSkillTest {

    private fun resolveProjectFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("..", relPath))
        return candidates.firstOrNull { it.exists() } ?: File(relPath)
    }

    @Test
    fun tinySmileCurveAutoScalesThinInsteadOfGiantBeak() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_curve_tube(
                name='Worker_Mouth',
                points_csv='-0.040,0.956,0.130;-0.018,0.948,0.139;0.0,0.945,0.142;0.018,0.948,0.139;0.040,0.956,0.130',
                segments=12,
                radial_sides=8,
                taper=True,
                profile='ROUND'
            )
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase8ESmile"), script)
        assertTrue("Script failed: ${res.error}", res.ok)
        val mouth = res.scene.nodes.firstOrNull { it.name == "Worker_Mouth" }
        assertNotNull("Expected Worker_Mouth node", mouth)
        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(mouth!!)
        val heightY = bounds.max.y - bounds.min.y
        assertTrue(
            "Expected delicate thin smile (< 0.035m Y height), got $heightY",
            heightY < 0.035f && heightY > 0.005f
        )
    }

    @Test
    fun explicitFourValuePointRadiusIsHonored() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_curve_tube(
                name='Worker_Mouth_Thin',
                points_csv='-0.040,0.956,0.130,0.004;-0.018,0.948,0.139,0.004;0.0,0.945,0.142,0.004;0.018,0.948,0.139,0.004;0.040,0.956,0.130,0.004',
                segments=12,
                radial_sides=8,
                taper=True,
                profile='ROUND'
            )
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase8EExplicitR"), script)
        assertTrue("Script failed: ${res.error}", res.ok)
        val mouth = res.scene.nodes.firstOrNull { it.name == "Worker_Mouth_Thin" }
        assertNotNull("Expected Worker_Mouth_Thin node", mouth)
        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(mouth!!)
        val heightY = bounds.max.y - bounds.min.y
        assertTrue(
            "Expected explicit r=0.004 smile (< 0.025m Y height), got $heightY",
            heightY < 0.025f && heightY > 0.004f
        )
    }

    @Test
    fun largeCurvePreservesLegacyDefaultRadius() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_curve_tube(
                name='Large_Vine',
                points_csv='0,0,0;1,0,0;2,0,0',
                segments=12,
                radial_sides=8,
                taper=False,
                profile='ROUND'
            )
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase8ELargeVine"), script)
        assertTrue("Script failed: ${res.error}", res.ok)
        val vine = res.scene.nodes.firstOrNull { it.name == "Large_Vine" }
        assertNotNull("Expected Large_Vine node", vine)
        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(vine!!)
        val heightY = bounds.max.y - bounds.min.y
        assertTrue(
            "Expected legacy ~0.12m diameter for 2m curve (>= 0.08m), got $heightY",
            heightY >= 0.08f
        )
    }

    @Test
    fun aiKnowledgeCoreAndModularSubSkillsContainPhase8EContract() {
        val kcFile = resolveProjectFile("app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("DraftRigAiKnowledgeCore.kt must exist", kcFile.exists())
        val kcBytes = kcFile.readBytes().size
        assertTrue("Knowledge core file bytes must stay >= 56637, got $kcBytes", kcBytes >= 56_637)

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = true)
        assertTrue("Must preserve <CHARACTER_ANATOMY_AND_LAYERING_RULES>", core.contains("<CHARACTER_ANATOMY_AND_LAYERING_RULES>"))
        assertTrue("Must preserve <GOLD_STANDARD_BLUEPRINTS>", core.contains("<GOLD_STANDARD_BLUEPRINTS>"))
        assertTrue("Must preserve face_z math", core.contains("face_z = head_z + head_size_z * 0.5"))
        assertTrue("Must preserve garment clearance", core.contains("0.02m–0.04m"))
        assertTrue("Must preserve joint overlap", core.contains("0.02m–0.03m"))
        assertTrue("Must document embedded Pixar EyeWhite math", core.contains("face_z - eye_size_z * 0.35"))
        assertTrue("Must document 4-value x,y,z,r curve-tube syntax", core.contains("x,y,z,r"))
        assertTrue("Must warn against vertical capsule for brows/helmet ribs", core.contains("kind='capsule'") && core.contains("vertical along Y"))

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals("ModularSubSkillsBuilder must return exactly 11 sub-skills", 11, skills.size)

        val rigging = skills.first { it.zipPath.contains("draftrig-character-rigging") }.markdown
        assertTrue("draftrig-character-rigging must preserve face_z math", rigging.contains("face_z = head_z + head_size_z * 0.5"))
        assertTrue("draftrig-character-rigging must include Pixar embedded eye math", rigging.contains("face_z - eye_size_z * 0.35"))
        assertTrue("draftrig-character-rigging must include 4-value x,y,z,r curve-tube guidance", rigging.contains("x,y,z,r"))
        assertTrue("draftrig-character-rigging must warn against vertical capsule", rigging.contains("never use vertical `kind='capsule'`"))
    }
}
