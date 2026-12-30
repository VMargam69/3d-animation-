package com.example.engine.io

import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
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
class Phase13ABatch4ModularSubSkillsTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun skillMd(slug: String): String =
        ModularSubSkillsBuilder.buildAll().first { it.zipPath.contains(slug) }.markdown

    @Test
    fun subSkillAndReferenceCountsStrictlyPreserved() {
        assertEquals("ModularSubSkillsBuilder must return exactly 11 sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)
        assertEquals("ModularSubSkillsBuilder must return exactly 3 Tier-3 references", 3, ModularSubSkillsBuilder.buildAllReferences().size)
    }

    @Test
    fun characterRiggingSkillHasEllipsoidalMathProportionsAndLegacyContracts() {
        val rigging = skillMd("draftrig-character-rigging")
        val required = listOf(
            "face_z = head_z + head_size_z * 0.5",
            "face_z - eye_size_z * 0.35",
            "0.02m–0.04m",
            "skin_from_bones",
            "x,y,z,r",
            "never use vertical `kind='capsule'`",
            "upper eyelid arc",
            "4 separated fingers",
            "smooth shoulder blend",
            "join_parts",
            "auto_rig_assembly",
            "surf_z(dx, dy)",
            "4.0–4.5",
            "5.5–6.5",
            "7.0–7.5",
            "2-segment",
            "bake_crevice_ao=True"
        )
        for (token in required) {
            assertTrue("draftrig-character-rigging missing '$token'", rigging.contains(token))
        }
    }

    @Test
    fun materialsUvSkillDocumentsPbrRoughnessContrastAndMultiBounceAo() {
        val matSkill = skillMd("draftrig-materials-uv")
        val required = listOf(
            "UNIFORM_PLASTIC_ROUGHNESS",
            "0.42–0.55",
            "0.78–0.92",
            "0.35–0.48",
            "0.06–0.15",
            "bake_crevice_ao=True"
        )
        for (token in required) {
            assertTrue("draftrig-materials-uv missing '$token'", matSkill.contains(token))
        }
    }

    @Test
    fun optimizationQaSkillDocumentsAllFiveBatch13A2LinterCodesAndDefectLedger() {
        val qa = skillMd("draftrig-optimization-qa")
        val required = listOf(
            "assembly-aware and support-aware",
            "verify_assembly",
            "BAD_NORMALS",
            "DETACHED_ASSEMBLY_PART",
            "UNIFORM_PLASTIC_ROUGHNESS",
            "PRIMITIVE_ONLY_ASSEMBLY",
            "SYMMETRY_DRIFT",
            "lint_scene",
            "explicit `+`"
        )
        for (token in required) {
            assertTrue("draftrig-optimization-qa missing '$token'", qa.contains(token))
        }
    }

    @Test
    fun modelingAndStageLightingSkillsDocumentGeometryTiersAndThreePointRim() {
        val mod = skillMd("draftrig-modeling-recipes")
        for (token in listOf("Multi-Part Assembly & Layering Checklist", "1.75m", "0.75m", "2.10m", "subdiv_crease", "scatter_surface", "PRIMITIVE_ONLY_ASSEMBLY", "explicit `+`")) {
            assertTrue("draftrig-modeling-recipes missing '$token'", mod.contains(token))
        }

        val stage = skillMd("draftrig-stage-lighting")
        for (token in listOf("Key Light", "Fill Light", "Rim Light", "bloom=0.0", "lookdev_audit")) {
            assertTrue("draftrig-stage-lighting missing '$token'", stage.contains(token))
        }

        val anim = skillMd("draftrig-animation-camera")
        for (token in listOf("camera_orbit", "spring_follow", "shot_list", "living_idle")) {
            assertTrue("draftrig-animation-camera missing '$token'", anim.contains(token))
        }
    }

    @Test
    fun everyListedOpAcrossAllElevenSkillsExistsInDpyApiRegistry() {
        val sigRegex = Regex("""^- `dpy\.([a-zA-Z_][a-zA-Z0-9_]*)\(""")
        var checkedCount = 0
        for (entry in ModularSubSkillsBuilder.buildAll()) {
            val idx = entry.markdown.indexOf("## Key `dpy` Commands")
            assertTrue("${entry.zipPath} missing Key dpy Commands section", idx >= 0)
            val tail = entry.markdown.substring(idx)
            val endIdx = tail.indexOf("\n## ", startIndex = 4)
            val section = if (endIdx > 0) tail.substring(0, endIdx) else tail
            for (line in section.lines()) {
                val match = sigRegex.find(line.trim()) ?: continue
                val op = match.groupValues[1]
                assertTrue("${entry.zipPath} lists unknown op 'dpy.$op'", op in DpyApiRegistry.allOps)
                checkedCount++
            }
        }
        assertTrue("Expected at least 100 listed ops across 11 sub-skills (got $checkedCount)", checkedCount >= 100)
    }

    @Test
    fun zeroBannedBrandNamesAcrossAllModularSubSkillsAndSource() {
        val bannedBrands = listOf(
            "Auto-Rig Pro", "Rigify", "CGDive", "Blender", "Mixamo", "Maya",
            "ZBrush", "Substance", "Overwatch", "Pixar", "Unreal", "Unity",
            "NeDO", "NVIDIA", "Poly Haven", "CapCut", "KineMaster",
            "Gemini", "ChatGPT", "Claude"
        )
        val src = File(projectRoot(), "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        val allText = buildString {
            appendLine(src)
            ModularSubSkillsBuilder.buildAll().forEach { appendLine(it.markdown) }
            ModularSubSkillsBuilder.buildAllReferences().forEach { appendLine(it.markdown) }
        }
        for (brand in bannedBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("ModularSubSkillsBuilder or outputs must not contain banned brand '$brand'", rx.containsMatchIn(allText))
        }
    }

    @Test
    fun staticGuardrailsUnchanged() {
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        val manifest = File(projectRoot(), "app/src/main/AndroidManifest.xml").readText()
        for (perm in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO")) {
            assertFalse("Forbidden storage permission found: $perm", manifest.contains(perm))
        }
    }
}
