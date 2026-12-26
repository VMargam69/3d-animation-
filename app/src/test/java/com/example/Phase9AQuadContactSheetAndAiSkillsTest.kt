package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.engine.gl.MultiAngleSnapshotRenderer
import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.ProjectTelemetryBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipFile

/**
 * Phase 9A contract tests:
 * 1. 2x2 Quad Contact Sheet composition (`1280x720`, quadrant colors, clean recycling).
 * 2. `SkillPackageExporter` bundles `assets/views/00_quad_contact_sheet.jpg` for EXISTING_PROJECT
 *    and omits all `assets/views/` entries for NEW_PROJECT.
 * 3. Compact Spatial & Grounding Audit (`GROUNDED`, exact mesh count, `z=[`, overlap alert).
 * 4. AI Knowledge Core Phase 9A contract (`>= 57,497` B, preserves Phase 8C/8E, adds Rules #7/#8 & `<REAL_WORLD_DIMENSIONS_REF>`).
 * 5. Modular Sub-Skills Phase 9A contract (`11` sub-skills, eyelid/fingers/shoulder polish, real-world dimensions).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9AQuadContactSheetAndAiSkillsTest {

    private fun resolveProjectFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("..", relPath))
        return candidates.firstOrNull { it.exists() } ?: File(relPath)
    }

    private fun makeSolidBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun quadContactSheetCompositesFourAnglesAt1280x720() {
        val front = makeSolidBitmap(Color.RED)
        val side = makeSolidBitmap(Color.GREEN)
        val back = makeSolidBitmap(Color.BLUE)
        val hero = makeSolidBitmap(Color.YELLOW)
        var sheet: Bitmap? = null
        try {
            sheet = MultiAngleSnapshotRenderer.composeQuadContactSheet(
                tiles = listOf(
                    "FRONT" to front,
                    "SIDE" to side,
                    "BACK" to back,
                    "3/4 HERO" to hero
                ),
                width = 1280,
                height = 720
            )
            assertEquals(1280, sheet.width)
            assertEquals(720, sheet.height)
            // Sample interior centers away from corner badges and crosshair divider
            assertEquals(Color.RED, sheet.getPixel(320, 180))
            assertEquals(Color.GREEN, sheet.getPixel(960, 180))
            assertEquals(Color.BLUE, sheet.getPixel(320, 540))
            assertEquals(Color.YELLOW, sheet.getPixel(960, 540))
        } finally {
            sheet?.recycle()
            front.recycle()
            side.recycle()
            back.recycle()
            hero.recycle()
        }
        assertTrue("Quad sheet bitmap should be recycled", sheet!!.isRecycled)
        assertTrue("Source tile bitmaps should be recycled", front.isRecycled && side.isRecycled && back.isRecycled && hero.isRecycled)
    }

    @Test
    fun skillPackageExporterBundlesQuadContactSheetForExistingAndOmitsForNew() {
        val scene = SceneDocument(
            projectName = "Phase9ASkillZip",
            nodes = listOf(
                SceneNode(
                    name = "Ground_Plane",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createPlane(20f, 20f),
                    transform = Transform3D(position = Vec3(0f, 0f, 0f))
                ),
                SceneNode(
                    name = "Hero_Body",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createCube(sx = 0.5f, sy = 1.3f, sz = 0.35f),
                    transform = Transform3D(position = Vec3(0f, 0.65f, 0f))
                )
            )
        )

        val existingZip = File.createTempFile("p9a_existing_", ".zip")
        val newZip = File.createTempFile("p9a_new_", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(
                outFile = existingZip,
                scene = scene,
                mode = AiPromptMode.EXISTING_PROJECT,
                includeScreenshots = true
            )
            ZipFile(existingZip).use { zf ->
                val entries = zf.entries().toList().map { it.name }
                assertTrue(
                    "EXISTING_PROJECT ZIP must bundle assets/views/00_quad_contact_sheet.jpg, got $entries",
                    "assets/views/00_quad_contact_sheet.jpg" in entries
                )
                val skillMd = zf.getInputStream(zf.getEntry("SKILL.md")).bufferedReader().readText()
                assertTrue(
                    "SKILL.md for EXISTING_PROJECT must reference 00_quad_contact_sheet.jpg",
                    skillMd.contains("00_quad_contact_sheet.jpg")
                )
                assertTrue(
                    "SKILL.md for EXISTING_PROJECT must include Compact Spatial Audit",
                    skillMd.contains("COMPACT SPATIAL & GROUNDING AUDIT")
                )
            }

            SkillPackageExporter.buildSkillZipToFile(
                outFile = newZip,
                scene = scene,
                mode = AiPromptMode.NEW_PROJECT,
                includeScreenshots = true
            )
            ZipFile(newZip).use { zf ->
                val entries = zf.entries().toList().map { it.name }
                assertFalse(
                    "NEW_PROJECT ZIP must omit all assets/views/ screenshots, got $entries",
                    entries.any { it.startsWith("assets/views/") }
                )
            }
        } finally {
            existingZip.delete()
            newZip.delete()
        }
    }

    @Test
    fun compactSpatialAuditReportsGroundingMeshCountZBoundsAndOverlap() {
        val scene = SceneDocument(
            projectName = "Phase9ASpatialAudit",
            nodes = listOf(
                // Ground plane skipped by audit filter (sy < 0.05 && sx >= 10)
                SceneNode(
                    name = "Ground_Floor",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createPlane(24f, 24f),
                    transform = Transform3D(position = Vec3(0f, 0f, 0f))
                ),
                SceneNode(
                    name = "Hero_Boots",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createCube(sx = 0.32f, sy = 0.24f, sz = 0.26f),
                    transform = Transform3D(position = Vec3(0f, 0.12f, 0f))
                ),
                SceneNode(
                    name = "Hero_Torso",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createCube(sx = 0.42f, sy = 0.56f, sz = 0.28f),
                    transform = Transform3D(position = Vec3(0f, 0.90f, 0f))
                ),
                SceneNode(
                    name = "Vest_Overlap",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createCube(sx = 0.36f, sy = 0.30f, sz = 0.24f),
                    transform = Transform3D(position = Vec3(0.02f, 0.90f, 0.10f))
                )
            )
        )

        val audit = ProjectTelemetryBuilder.buildCompactSpatialAudit(scene)
        assertTrue("Audit must report GROUNDED, got:\n$audit", audit.contains("GROUNDED"))
        assertTrue("Audit must count 3 non-ground meshes, got:\n$audit", audit.contains("Meshes: 3"))
        assertTrue("Audit must emit z=[ bounds, got:\n$audit", audit.contains("z=["))
        assertTrue(
            "Audit must detect Hero_Torso <-> Vest_Overlap clipping, got:\n$audit",
            audit.contains("Hero_Torso") && audit.contains("Vest_Overlap") && audit.contains("Overlap/Protrusion Alerts")
        )
    }

    @Test
    fun aiKnowledgeCoreContainsPhase9AContractAndPreservesPriorRules() {
        val kcFile = resolveProjectFile("app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("DraftRigAiKnowledgeCore.kt must exist", kcFile.exists())
        val kcBytes = kcFile.readBytes().size
        assertTrue("Knowledge core file bytes must stay >= 57497, got $kcBytes", kcBytes >= 57_497)

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = true)
        // Phase 8C & 8E preserved
        assertTrue(core.contains("<CHARACTER_ANATOMY_AND_LAYERING_RULES>"))
        assertTrue(core.contains("<GOLD_STANDARD_BLUEPRINTS>"))
        assertTrue(core.contains("face_z = head_z + head_size_z * 0.5"))
        assertTrue(core.contains("face_z - eye_size_z * 0.35"))
        assertTrue(core.contains("0.02m–0.04m"))
        assertTrue(core.contains("0.02m–0.03m"))
        assertTrue(core.contains("x,y,z,r"))
        assertTrue(core.contains("vertical along Y"))
        // Phase 9A additions
        assertTrue("Must contain <REAL_WORLD_DIMENSIONS_REF>", core.contains("<REAL_WORLD_DIMENSIONS_REF>"))
        assertTrue("Must contain upper eyelid arc guidance", core.contains("upper eyelid arc"))
        assertTrue("Must contain boolean_remesh shoulder blend guidance", core.contains("boolean_remesh"))
        assertTrue("Must contain 4 separated fingers guidance", core.contains("4 separated"))
        assertTrue("Must reference 00_quad_contact_sheet.jpg", core.contains("00_quad_contact_sheet.jpg"))
    }

    @Test
    fun modularSubSkillsContainPhase9AContractAndKeep11Count() {
        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals("ModularSubSkillsBuilder must return exactly 11 sub-skills", 11, skills.size)

        val rigging = skills.first { it.zipPath.contains("draftrig-character-rigging") }.markdown
        val modeling = skills.first { it.zipPath.contains("draftrig-modeling-recipes") }.markdown

        assertTrue("draftrig-character-rigging must include upper eyelid arc", rigging.contains("upper eyelid arc"))
        assertTrue("draftrig-character-rigging must include 4 separated fingers", rigging.contains("4 separated fingers"))
        assertTrue("draftrig-character-rigging must include smooth shoulder blend", rigging.contains("smooth shoulder blend"))
        assertTrue("draftrig-character-rigging must preserve face_z offset", rigging.contains("face_z = head_z + head_size_z * 0.5"))

        assertTrue("draftrig-modeling-recipes must include 1.75m human", modeling.contains("1.75m"))
        assertTrue("draftrig-modeling-recipes must include 0.75m table", modeling.contains("0.75m"))
        assertTrue("draftrig-modeling-recipes must include 2.10m door", modeling.contains("2.10m"))
    }
}
