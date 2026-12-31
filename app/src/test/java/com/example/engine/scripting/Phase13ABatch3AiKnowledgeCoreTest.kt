package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.SceneDocument
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase13ABatch3AiKnowledgeCoreTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    @Test
    fun ellipsoidalFaceMathAndLegacyFaceAnchorBothPresent() {
        val compact = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        val full = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)

        for ((label, text) in listOf("compact" to compact, "full" to full)) {
            assertTrue("$label must preserve face_z center-apex baseline", text.contains("face_z = head_z + head_size_z * 0.5"))
            assertTrue("$label must preserve embedded eye math", text.contains("face_z - eye_size_z * 0.35"))
            assertTrue("$label must document surf_z ellipsoidal projection", text.contains("surf_z(dx, dy)"))
            assertTrue("$label must contain 1.0 - (dx / rx)**2", text.contains("1.0 - (dx / rx)**2"))
        }
    }

    @Test
    fun sixPassSeniorArtistWorkflowAndPbrContrastRulesPresent() {
        val workflow = DraftRigAiKnowledgeCore.buildTwoModeWorkflowAndContractsBlock()
        assertTrue(workflow.contains("6-Pass Senior-Artist Production Pipeline"))
        for (pass in 1..6) {
            assertTrue("Workflow missing Pass $pass", workflow.contains("Pass $pass"))
        }

        val anatomy = DraftRigAiKnowledgeCore.buildCharacterAnatomyAndLayeringBlock()
        assertTrue(anatomy.contains("4.0–4.5"))
        assertTrue(anatomy.contains("5.5–6.5"))
        assertTrue(anatomy.contains("7.0–7.5"))
        assertTrue(anatomy.contains("create_hair_strand"))
        assertTrue(anatomy.contains("2-segment"))
        assertTrue(anatomy.contains("surface='skin'"))
        assertTrue(anatomy.contains("surface='fabric'"))
        assertTrue(anatomy.contains("surface='leather'"))
        assertTrue(anatomy.contains("bake_crevice_ao=True"))
    }

    @Test
    fun productionCharacterBlueprintUsesOnlyValidDpyApisAndValidSyntax() {
        val bp = DraftRigAiKnowledgeCore.BLUEPRINT_PRODUCTION_CHARACTER_PY
        assertTrue("Blueprint should define surf_z helper", bp.contains("def surf_z("))
        assertTrue("Blueprint must include organic loft limbs", bp.contains("dpy.add_loft_limb("))
        assertTrue("Blueprint must include layered hair strands", bp.contains("dpy.create_hair_strand("))

        val callRegex = Regex("""dpy\.([a-zA-Z_][a-zA-Z0-9_]*)\(""")
        val calls = callRegex.findAll(bp).map { it.groupValues[1] }.toList()
        assertTrue("Expected at least 10 dpy calls in blueprint, got ${calls.size}", calls.size >= 10)
        for (op in calls) {
            assertTrue("Blueprint calls unknown/unregistered op 'dpy.$op'", op in DpyApiRegistry.allOps)
        }

        // Verify zero implicit adjacent string literal concatenation like 'foo' 'bar'
        val implicitConcat = Regex("""['"]\s+['"]""")
        assertFalse("Blueprint must not use implicit adjacent string literal concatenation", implicitConcat.containsMatchIn(bp))

        val full = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue("Full knowledge core must embed BLUEPRINT_PRODUCTION_CHARACTER_PY", full.contains("Gold-Standard Blueprint 5"))
        assertTrue(full.contains("def surf_z(dx, dy, head_z, rx, ry, rz):"))
    }

    @Test
    fun batch13A2LinterCodesAndPocketPyRuleDocumented() {
        val mistakes = DraftRigAiKnowledgeCore.buildCommonMistakesBlock()
        val checklist = DraftRigAiKnowledgeCore.buildPreDeliveryChecklistBlock()
        val combined = mistakes + "\n" + checklist

        for (code in listOf("BAD_NORMALS", "DETACHED_ASSEMBLY_PART", "UNIFORM_PLASTIC_ROUGHNESS", "PRIMITIVE_ONLY_ASSEMBLY", "SYMMETRY_DRIFT")) {
            assertTrue("Mistakes table missing $code", mistakes.contains(code))
            assertTrue("Checklist missing $code", checklist.contains(code))
        }
        assertTrue("PocketPy explicit + concatenation rule must be documented", combined.contains("explicit `+`"))
    }

    @Test
    fun allThreeQuickCopyPromptsStayUntruncatedWithinClipboardCap() {
        val sampleScene = SceneDocument(projectName = "Batch13A3_Test")
        val prompts = mapOf(
            "NEW_PROJECT" to ProjectTelemetryBuilder.buildNewProjectPrompt(),
            "EXISTING_PROJECT" to ProjectTelemetryBuilder.buildExistingProjectEditPrompt(sampleScene),
            "CHARACTER_BUILDER" to ProjectTelemetryBuilder.buildCharacterBuilderPrompt(sampleScene)
        )
        for ((mode, text) in prompts) {
            assertTrue("$mode prompt must be non-blank", text.isNotBlank())
            assertFalse("$mode prompt must not be truncated", text.contains("[Truncated safely"))
            val bytes = text.toByteArray(Charsets.UTF_8).size
            assertTrue(
                "$mode prompt ($bytes bytes) exceeds MAX_CLIPBOARD_BYTES (${ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES})",
                bytes <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES
            )
        }
        val compact = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertFalse("Compact knowledge core must not be truncated", compact.contains("[Truncated safely"))
    }

    @Test
    fun zeroBannedBrandNamesAcrossKnowledgeCoreAndBlueprint() {
        val bannedBrands = listOf(
            "Auto-Rig Pro", "Rigify", "CGDive", "Blender", "Mixamo", "Maya",
            "ZBrush", "Substance", "Overwatch", "Pixar", "Unreal", "Unity",
            "NeDO", "NVIDIA", "Poly Haven", "CapCut", "KineMaster",
            "Gemini", "ChatGPT", "Claude"
        )
        val fullCore = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        val srcText = File(projectRoot(), "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()

        for (brand in bannedBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("Knowledge core output must not contain banned brand '$brand'", rx.containsMatchIn(fullCore))
            assertFalse("DraftRigAiKnowledgeCore.kt must not contain banned brand '$brand'", rx.containsMatchIn(srcText))
        }
    }

    @Test
    fun knowledgeCoreFileSizeAndPublicSignaturesPreserved() {
        val file = File(projectRoot(), "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("DraftRigAiKnowledgeCore.kt must stay >= 61_000 bytes (actual=${file.length()})", file.length() >= 61_000L)

        val defaultBp = DraftRigAiKnowledgeCore.buildGoldStandardBlueprintsBlock()
        val fullBp = DraftRigAiKnowledgeCore.buildGoldStandardBlueprintsBlock(compactForClipboard = false)
        val compactBp = DraftRigAiKnowledgeCore.buildGoldStandardBlueprintsBlock(compactForClipboard = true)

        assertEquals(fullBp, defaultBp)
        assertTrue(fullBp.contains("def surf_z(dx, dy, head_z, rx, ry, rz):"))
        assertTrue(compactBp.contains("Blueprint 5 — Stylized Character Summary"))
        assertTrue("Compact blueprints block should be smaller than full block", compactBp.length < fullBp.length)
    }

    @Test
    fun staticGuardrailsUnchanged() {
        assertEquals(281, DpyApiRegistry.allCommands.size)
        assertEquals(281, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(11, ModularSubSkillsBuilder.buildAll().size)
    }
}
