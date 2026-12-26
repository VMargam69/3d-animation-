package com.example

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 8C contract tests:
 * 1. Grounded Prefix Character Preserved (Hero_* assembly stays intact, auto_fixed == 0).
 * 2. Stacked Prop Preserved (Ceramic_Vase on Table_Base stays elevated, different prefix).
 * 3. Isolated Floating Prop Still Snapped (Crate_Loose snapped to Y=0, auto_fixed == 1).
 * 4. Anatomy Sub-Part Guard (elevated Hero_Head / Char_Eye_R never slammed to Y=0).
 * 5. AI Knowledge Core & Modular Sub-Skills contract (rules block, bytes >= 54,727, 11 sub-skills).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase8CAssemblyAuditAndAiSkillTest {

    private fun resolveProjectFile(relPath: String): File {
        val candidates = listOf(
            File(relPath),
            File("..", relPath)
        )
        return candidates.firstOrNull { it.exists() } ?: File(relPath)
    }

    @Test
    fun groundedPrefixCharacterAssemblyIsPreservedDuringAutoFix() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(30.0, 1.0, 30.0), color='#334155')
            dpy.add_part(name='Hero_ShoeSole_R', kind='cube', pos=(0.12, 0.04, 0.0), size=(0.12, 0.08, 0.24), color='#1E293B')
            dpy.add_part(name='Hero_Torso_Tunic', kind='cube', pos=(0.0, 1.15, 0.0), size=(0.36, 0.48, 0.22), color='#2563EB')
            dpy.add_part(name='Hero_Coat_Panel_R', kind='cube', pos=(0.20, 0.92, 0.0), size=(0.12, 0.46, 0.20), color='#1D4ED8')
            dpy.add_part(name='Hero_Head', kind='sphere', pos=(0.0, 1.61, 0.0), size=(0.22, 0.26, 0.22), color='#FDE68A')
            dpy.add_part(name='Hero_Hand_R', kind='sphere', pos=(0.34, 0.87, 0.0), size=(0.09, 0.11, 0.08), color='#FDE68A')
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${res.error}", res.ok)

        val head = res.scene.nodes.first { it.name == "Hero_Head" }
        val coat = res.scene.nodes.first { it.name == "Hero_Coat_Panel_R" }
        val hand = res.scene.nodes.first { it.name == "Hero_Hand_R" }
        assertEquals("Hero_Head Y must remain unchanged", 1.61f, head.transform.position.y, 0.005f)
        assertEquals("Hero_Coat_Panel_R Y must remain unchanged", 0.92f, coat.transform.position.y, 0.005f)
        assertEquals("Hero_Hand_R Y must remain unchanged", 0.87f, hand.transform.position.y, 0.005f)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected audit JSON log", jsonLog)
        val json = JSONObject(jsonLog!!)
        assertEquals("auto_fixed must equal 0 for grounded Hero_* assembly", 0, json.getInt("auto_fixed"))
        assertEquals("floating must be empty", 0, json.getJSONArray("floating").length())
    }

    @Test
    fun stackedPropOnDifferentPrefixTableIsPreserved() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(30.0, 1.0, 30.0), color='#334155')
            dpy.add_part(name='Table_Base', kind='cube', pos=(0.0, 0.40, 0.0), size=(1.6, 0.80, 1.0), color='#78350F')
            dpy.add_part(name='Ceramic_Vase', kind='cylinder', pos=(0.0, 0.98, 0.0), size=(0.24, 0.36, 0.24), color='#E2E8F0')
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${res.error}", res.ok)

        val vase = res.scene.nodes.first { it.name == "Ceramic_Vase" }
        assertEquals("Ceramic_Vase must stay on top of Table_Base", 0.98f, vase.transform.position.y, 0.005f)
        val vaseBounds = ProjectTelemetryBuilder.computeNodeWorldBounds(vase)
        assertTrue("Ceramic_Vase min.y must stay elevated (~0.80), got ${vaseBounds.min.y}", vaseBounds.min.y >= 0.72f)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected audit JSON log", jsonLog)
        val json = JSONObject(jsonLog!!)
        val elevated = (0 until json.getJSONArray("elevated").length()).map { json.getJSONArray("elevated").getString(it) }
        val floating = (0 until json.getJSONArray("floating").length()).map { json.getJSONArray("floating").getString(it) }
        assertTrue("Ceramic_Vase must be elevated ($elevated)", "Ceramic_Vase" in elevated)
        assertFalse("Ceramic_Vase must NOT be floating ($floating)", "Ceramic_Vase" in floating)
        assertEquals("auto_fixed must equal 0 for stacked prop", 0, json.getInt("auto_fixed"))
    }

    @Test
    fun isolatedFloatingPropIsStillSnappedToGround() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(30.0, 1.0, 30.0), color='#334155')
            dpy.add_part(name='Crate_Loose', kind='cube', pos=(4.0, 3.5, 0.0), size=(1.0, 1.0, 1.0), color='#D97706')
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${res.error}", res.ok)

        val crate = res.scene.nodes.first { it.name == "Crate_Loose" }
        val crateBounds = ProjectTelemetryBuilder.computeNodeWorldBounds(crate)
        assertTrue("Crate_Loose must snap to Y=0 (min.y=${crateBounds.min.y})", crateBounds.min.y <= 0.01f && crateBounds.min.y >= -0.01f)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected audit JSON log", jsonLog)
        val json = JSONObject(jsonLog!!)
        assertEquals("auto_fixed must equal 1", 1, json.getInt("auto_fixed"))
    }

    @Test
    fun anatomySubPartsAreProtectedEvenWithoutGroundedAssembly() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(30.0, 1.0, 30.0), color='#334155')
            dpy.add_part(name='Hero_Head', kind='sphere', pos=(0.0, 1.65, 0.0), size=(0.24, 0.28, 0.24), color='#FDE68A')
            dpy.add_part(name='Char_Eye_R', kind='sphere', pos=(0.05, 1.67, 0.12), size=(0.03, 0.03, 0.02), color='#0F172A')
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${res.error}", res.ok)

        val head = res.scene.nodes.first { it.name == "Hero_Head" }
        val eye = res.scene.nodes.first { it.name == "Char_Eye_R" }
        assertEquals("Hero_Head must stay elevated", 1.65f, head.transform.position.y, 0.005f)
        assertEquals("Char_Eye_R must stay elevated", 1.67f, eye.transform.position.y, 0.005f)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected audit JSON log", jsonLog)
        val json = JSONObject(jsonLog!!)
        assertEquals("auto_fixed must equal 0 for anatomy sub-parts", 0, json.getInt("auto_fixed"))
    }

    @Test
    fun aiKnowledgeCoreAndModularSubSkillsContainPhase8CGuidance() {
        val kcFile = resolveProjectFile("app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("DraftRigAiKnowledgeCore.kt must exist", kcFile.exists())
        val kcBytes = kcFile.readBytes().size
        assertTrue("Knowledge core file bytes must stay >= 54727, got $kcBytes", kcBytes >= 54_727)

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = true)
        assertTrue("Must contain <CHARACTER_ANATOMY_AND_LAYERING_RULES>", core.contains("<CHARACTER_ANATOMY_AND_LAYERING_RULES>"))
        assertTrue("Must include face_z surface-offset math", core.contains("face_z = head_z + head_size_z * 0.5"))
        assertTrue("Must include garment clearance rule", core.contains("0.02m–0.04m"))
        assertTrue("Must include joint overlap rule", core.contains("0.02m–0.03m"))
        assertTrue("Must preserve <GOLD_STANDARD_BLUEPRINTS>", core.contains("<GOLD_STANDARD_BLUEPRINTS>"))

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals("ModularSubSkillsBuilder must return exactly 11 sub-skills", 11, skills.size)

        val rigging = skills.first { it.zipPath.contains("draftrig-character-rigging") }.markdown
        val modeling = skills.first { it.zipPath.contains("draftrig-modeling-recipes") }.markdown
        val optQa = skills.first { it.zipPath.contains("draftrig-optimization-qa") }.markdown

        assertTrue("draftrig-character-rigging must include surface-offset math", rigging.contains("face_z = head_z + head_size_z * 0.5"))
        assertTrue("draftrig-character-rigging must include garment clearance", rigging.contains("0.02m–0.04m"))
        assertTrue("draftrig-character-rigging must include organic silhouette tools", rigging.contains("skin_from_bones"))
        assertTrue("draftrig-modeling-recipes must include layering checklist", modeling.contains("Multi-Part Assembly & Layering Checklist"))
        assertTrue("draftrig-optimization-qa must document assembly-safe audit_scene", optQa.contains("assembly-aware and support-aware"))
        assertTrue("draftrig-optimization-qa must recommend verify_assembly before audit_scene", optQa.contains("verify_assembly"))
    }
}
