package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.StudioSettingsState
import com.example.engine.gl.CalloutAnchorInput
import com.example.engine.gl.CalloutMarginSide
import com.example.engine.gl.MultiAngleSnapshotRenderer
import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.scripting.VaultAssetSummary
import com.example.ui.screens.ExportStudioDialog
import com.example.ui.screens.StudioSettingsSheet
import com.example.viewmodel.ExportUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiKnowledgeCoreAndUiFullPageTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private val forbiddenBrands = listOf(
        "CapCut", "KineMaster", "Blender", "Prisma3D", "Pixar",
        "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy",
        "Gemini", "ChatGPT", "Claude"
    )

    private fun assertTrademarkFreeAndCurrentRuntime(label: String, text: String) {
        assertFalse("$label must not contain stale runtime 2.1.6", text.contains("2.1.6"))
        for (brand in forbiddenBrands) {
            val regex = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("$label must not contain third-party brand '$brand'", regex.containsMatchIn(text))
        }
    }

    @Test
    fun test1_unifiedKnowledgeCoreParityTrademarkFreeAndNoClipboardTruncation() {
        val vault = listOf(
            VaultAssetSummary(
                id = "v1",
                name = "Desi Hero Vault",
                sourceFormat = "DRAG",
                assetCategory = "CHARACTERS",
                vertexCount = 1100,
                boneCount = 18
            )
        )
        val scene = SceneDocument(
            projectName = "Parity Scene",
            nodes = listOf(
                CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Hero_Main")),
                SceneNode(
                    name = "Village_Road",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createPlane(12f, 12f),
                    transform = Transform3D(position = Vec3(0f, 0f, 0f))
                )
            )
        )

        // All 174 DpyApiRegistry command descriptions must be trademark-free
        for (spec in DpyApiRegistry.allCommands) {
            assertTrademarkFreeAndCurrentRuntime("DpyApiRegistry.${spec.op}", spec.description)
        }

        val quickNew = ProjectTelemetryBuilder.buildNewProjectPrompt(vault)
        val quickEdit = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, scene.nodes.first().id, TransformTool.MOVE, vault)
        val quickChar = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, scene.nodes.first().id, vault)

        val requiredXmlTags = listOf(
            "<HARD_RULES>",
            "</HARD_RULES>",
            "<FEW_SHOT_EXAMPLES>",
            "</FEW_SHOT_EXAMPLES>",
            "<A_TO_Z_WORKFLOW_RECIPES>",
            "</A_TO_Z_WORKFLOW_RECIPES>",
            "<PRE_DELIVERY_CHECKLIST>",
            "</PRE_DELIVERY_CHECKLIST>",
            "<LIVE_ENUMS>",
            "</LIVE_ENUMS>",
            "<COMPLETE_DPY_API",
            "</COMPLETE_DPY_API>"
        )

        listOf("QuickNew" to quickNew, "QuickEdit" to quickEdit, "QuickChar" to quickChar).forEach { (name, prompt) ->
            val byteSize = prompt.toByteArray(Charsets.UTF_8).size
            assertTrue("$name must be non-blank", prompt.isNotBlank())
            assertTrue("$name must not be truncated", !prompt.contains("[Truncated safely"))
            assertTrue("$name must reference PocketPy v2.2.0 (MIT)", prompt.contains(DraftRigAiKnowledgeCore.RUNTIME_VERSION_LABEL))
            assertTrademarkFreeAndCurrentRuntime(name, prompt)
            for (tag in requiredXmlTags) {
                assertTrue("$name missing $tag", prompt.contains(tag))
            }
            for (op in DpyApiRegistry.allOps) {
                assertTrue("$name missing dpy.$op(", prompt.contains("dpy.$op("))
            }
        }
    }

    @Test
    fun test2_newProjectSkillZipCleanAndSelfContainedNoOldSceneJunk() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val oldScene = SceneDocument(
            projectName = "Old Leftover Scene",
            nodes = listOf(
                SceneNode(
                    name = "Old_Castle_Wall",
                    nodeType = NodeType.MESH,
                    mesh = PrimitiveMeshFactory.createCube(4f)
                )
            )
        )
        val vault = listOf(
            VaultAssetSummary(
                id = "v_tree",
                name = "Banyan Vault",
                sourceFormat = "GLB",
                assetCategory = "PROPS",
                vertexCount = 500,
                boneCount = 0
            )
        )

        val res = SkillPackageExporter.exportSkillZip(
            context = context,
            scene = oldScene,
            mode = AiPromptMode.NEW_PROJECT,
            vaultAssets = vault
        )
        assertTrue("New Project Skill ZIP export must succeed: ${res.error}", res.ok)
        assertNotNull(res.zipFile)
        assertEquals("New Project Skill ZIP must capture 0 old-scene screenshots", 0, res.capturedViews.size)

        val entries = readZipEntries(res.zipFile!!)
        assertTrue("Must contain SKILL.md", entries.containsKey("SKILL.md"))
        assertTrue("Must contain PROMPT.txt", entries.containsKey("PROMPT.txt"))
        assertTrue("Must contain references/dpy_api_full.md", entries.containsKey("references/dpy_api_full.md"))
        assertTrue("Must contain references/local_asset_vault.json", entries.containsKey("references/local_asset_vault.json"))
        assertTrue("Must contain scripts/pro_examples.py", entries.containsKey("scripts/pro_examples.py"))

        // Critical bug-fix assertions: ZERO old-scene screenshots and ZERO old-scene scene_manifest.json
        assertFalse("NEW_PROJECT ZIP must NOT contain references/scene_manifest.json", entries.containsKey("references/scene_manifest.json"))
        val viewImages = entries.keys.filter { it.startsWith("assets/views/") }
        assertTrue("NEW_PROJECT ZIP must NOT contain old-scene assets/views/ images (found: $viewImages)", viewImages.isEmpty())

        val skillMd = String(entries["SKILL.md"]!!, Charsets.UTF_8)
        assertTrue("SKILL.md must have YAML frontmatter", skillMd.startsWith("---"))
        assertTrue("SKILL.md must embed <HARD_RULES>", skillMd.contains("<HARD_RULES>"))
        assertTrue("SKILL.md must embed <FEW_SHOT_EXAMPLES>", skillMd.contains("<FEW_SHOT_EXAMPLES>"))
        assertTrue("SKILL.md must embed <A_TO_Z_WORKFLOW_RECIPES>", skillMd.contains("<A_TO_Z_WORKFLOW_RECIPES>"))
        assertTrue("SKILL.md must embed <PRE_DELIVERY_CHECKLIST>", skillMd.contains("<PRE_DELIVERY_CHECKLIST>"))
        assertTrue("SKILL.md must embed <COMPLETE_DPY_API", skillMd.contains("<COMPLETE_DPY_API"))
        assertFalse("NEW_PROJECT SKILL.md must not leak old scene object names", skillMd.contains("Old_Castle_Wall"))
        assertTrademarkFreeAndCurrentRuntime("NEW_PROJECT SKILL.md", skillMd)
        for (op in DpyApiRegistry.allOps) {
            assertTrue("NEW_PROJECT SKILL.md missing dpy.$op(", skillMd.contains("dpy.$op("))
        }
    }

    @Test
    fun test3_smartAssemblyPrefixGroupingAndCoreEnvironmentPreservation() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Aarav_Hero"))

        // Large modular assemblies: SUV_* x22, Bridge_* x13, Gas_* x9
        val suvParts = (1..22).map { i ->
            SceneNode(
                name = "SUV_Part${('A' + (i % 26))}_$i",
                nodeType = NodeType.MESH,
                layerName = "Vehicles",
                mesh = PrimitiveMeshFactory.createCube(0.6f),
                transform = Transform3D(position = Vec3(-6f + i * 0.1f, 0.5f, 2f))
            )
        }
        val bridgeParts = listOf(
            "Bridge_Deck", "Bridge_Pillar_L", "Bridge_Pillar_R", "Bridge_Rail_N",
            "Bridge_Rail_S", "Bridge_Cable_A", "Bridge_Cable_B", "Bridge_Cable_C",
            "Bridge_Cable_D", "Bridge_Tower_N", "Bridge_Tower_S", "Bridge_Abutment_W", "Bridge_Abutment_E"
        ).mapIndexed { i, n ->
            SceneNode(
                name = n,
                nodeType = NodeType.MESH,
                layerName = "Architecture",
                mesh = PrimitiveMeshFactory.createCube(1.2f),
                transform = Transform3D(position = Vec3(i * 1.5f, 2.0f, -8f))
            )
        }
        val gasParts = listOf(
            "Gas_Canopy", "Gas_Pump_A", "Gas_Pump_B", "Gas_Sign", "Gas_Booth",
            "Gas_RoofTrim", "Gas_Pillar_NW", "Gas_Pillar_NE", "Gas_Counter"
        ).mapIndexed { i, n ->
            SceneNode(
                name = n,
                nodeType = NodeType.MESH,
                layerName = "Station",
                mesh = PrimitiveMeshFactory.createCube(1.0f),
                transform = Transform3D(position = Vec3(14f + i * 0.5f, 1.0f, -4f))
            )
        }

        // Core environment surfaces that MUST stay 100% visible individually
        val envNodes = listOf(
            SceneNode(name = "Main_Ground", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createPlane(60f, 60f)),
            SceneNode(name = "Highway_Road", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createPlane(40f, 8f)),
            SceneNode(name = "River_Bank_East", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createPlane(30f, 10f)),
            SceneNode(name = "River_Water", nodeType = NodeType.MESH, isWaterSurface = true, mesh = PrimitiveMeshFactory.createPlane(30f, 12f)),
            SceneNode(name = "Alpine_Terrain", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createPlane(50f, 50f))
        )

        val scene = SceneDocument(
            projectName = "Highway River Crossing",
            nodes = listOf(hero) + suvParts + bridgeParts + gasParts + envNodes
        )

        val (individual, folded) = ProjectTelemetryBuilder.partitionWithSmartFolding(scene.nodes, hero.id)
        val foldedByPrefix = folded.associateBy { it.prefix }
        assertEquals("SUV_* must fold 22 parts", 22, foldedByPrefix["SUV"]?.count)
        assertEquals("Bridge_* must fold 13 parts", 13, foldedByPrefix["Bridge"]?.count)
        assertEquals("Gas_* must fold 9 parts", 9, foldedByPrefix["Gas"]?.count)

        val individualNames = individual.map { it.name }.toSet()
        listOf("Aarav_Hero", "Main_Ground", "Highway_Road", "River_Bank_East", "River_Water", "Alpine_Terrain").forEach { expected ->
            assertTrue("$expected must stay individually visible (never folded)", expected in individualNames)
        }

        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, hero.id)
        assertTrue(editPrompt.contains("SUV_* x22"))
        assertTrue(editPrompt.contains("Bridge_* x13"))
        assertTrue(editPrompt.contains("Gas_* x9"))
        listOf("Main_Ground", "Highway_Road", "River_Bank_East", "River_Water", "Alpine_Terrain").forEach { expected ->
            assertTrue("Edit prompt telemetry must preserve $expected", editPrompt.contains(expected))
        }
    }

    @Test
    fun test4_calloutLeaderLineLayoutZeroOverlapEdgeClampedAndSmartFraming() {
        val clusteredAnchors = (1..8).map { i ->
            CalloutAnchorInput(
                id = "obj_$i",
                label = "HeroObject_$i • (1.20,0.00,-2.40) • S:1.00 • H:1.75m",
                anchorX = if (i % 2 == 0) 650f + i * 2f else 610f - i * 2f,
                anchorY = 320f + i * 3f,
                textWidth = 285f,
                isSelected = i == 1
            )
        }

        for (hasRuler in listOf(false, true)) {
            val placements = MultiAngleSnapshotRenderer.computeCalloutLayout(
                anchors = clusteredAnchors,
                width = 1280f,
                height = 720f,
                hasHeightRuler = hasRuler
            )
            assertTrue("Must place callout boxes (hasRuler=$hasRuler)", placements.size >= 4)

            for (p in placements) {
                assertTrue("Left clamped >= 16px (${p.boxLeft})", p.boxLeft >= MultiAngleSnapshotRenderer.EDGE_PADDING_PX - 0.1f)
                assertTrue("Top clamped >= 16px (${p.boxTop})", p.boxTop >= MultiAngleSnapshotRenderer.EDGE_PADDING_PX - 0.1f)
                assertTrue("Right clamped <= W-16px (${p.boxRight})", p.boxRight <= 1280f - MultiAngleSnapshotRenderer.EDGE_PADDING_PX + 0.1f)
                assertTrue("Bottom clamped <= H-16px (${p.boxBottom})", p.boxBottom <= 720f - MultiAngleSnapshotRenderer.EDGE_PADDING_PX + 0.1f)
                if (hasRuler) {
                    assertFalse("Height-ruler mode must not put boxes over right ruler", p.side == CalloutMarginSide.RIGHT)
                }
            }

            for (i in placements.indices) {
                for (j in i + 1 until placements.size) {
                    val a = placements[i]
                    val b = placements[j]
                    val overlapsX = a.boxLeft < b.boxRight && a.boxRight > b.boxLeft
                    val overlapsY = a.boxTop < b.boxBottom && a.boxBottom > b.boxTop
                    assertFalse(
                        "Callout boxes ${a.id} and ${b.id} must NOT overlap (hasRuler=$hasRuler)",
                        overlapsX && overlapsY
                    )
                }
            }
        }

        val roadNode = SceneNode(
            name = "Highway_Road",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPlane(30f, 8f),
            transform = Transform3D(position = Vec3(0f, 0f, 0f))
        )
        val roadShot = MultiAngleSnapshotRenderer.buildFocusShotSpec(roadNode, 7)
        assertEquals("Road corridor focus must use 45° elevated pitch", 45f, roadShot.camera.pitchDeg, 0.01f)
        assertTrue("Road corridor focus badge must indicate CORRIDOR 45°", roadShot.badgeLabel.contains("CORRIDOR 45"))

        val vehicleHero = SceneNode(
            name = "Armored_Mech",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(2.4f),
            transform = Transform3D(position = Vec3(4f, 1.2f, -2f))
        )
        val nonRiggedScene = SceneDocument(projectName = "Prop Turnaround", nodes = listOf(roadNode, vehicleHero))
        val charShots = MultiAngleSnapshotRenderer.planShotList(nonRiggedScene, AiPromptMode.CHARACTER_BUILDER, null)
        val closeup = charShots.first { it.fileName == "05_face_closeup.jpg" }
        assertEquals("Non-rigged Character Builder closeup must target Hero Assembly", vehicleHero.id, closeup.focusNodeId)
        assertTrue("Non-rigged closeup badge should reflect Hero Detail fallback", closeup.badgeLabel.contains("HERO DETAIL"))
    }

    @Test
    fun test5_fullPageStudioSettingsAndRenderExportViewsHaveNoPopupBlurOrRawSlider() {
        val root = projectRoot()
        val settingsFile = File(root, "app/src/main/java/com/example/ui/screens/StudioSettingsSheet.kt")
        val exportFile = File(root, "app/src/main/java/com/example/ui/screens/ExportDialog.kt")
        assertTrue(settingsFile.exists())
        assertTrue(exportFile.exists())

        val settingsSrc = settingsFile.readText()
        val exportSrc = exportFile.readText()

        assertFalse("StudioSettingsSheet must NOT use ModalBottomSheet pop-up", settingsSrc.contains("ModalBottomSheet("))
        assertTrue("StudioSettingsSheet must include BackHandler", settingsSrc.contains("BackHandler"))
        assertTrue("StudioSettingsSheet must use smooth LazyColumn", settingsSrc.contains("LazyColumn"))
        assertFalse("StudioSettingsSheet must NOT use .blur(", settingsSrc.contains(".blur("))

        assertFalse("ExportDialog must NOT use AlertDialog pop-up", exportSrc.contains("AlertDialog("))
        assertTrue("ExportDialog must include BackHandler", exportSrc.contains("BackHandler"))
        assertTrue("ExportDialog must use smooth LazyColumn", exportSrc.contains("LazyColumn"))
        assertFalse("ExportDialog must NOT use .blur(", exportSrc.contains(".blur("))
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        assertFalse("ExportDialog must NOT use raw Material Slider(", rawSliderRegex.containsMatchIn(exportSrc))

        var settingsDismissed = false
        composeTestRule.setContent {
            StudioSettingsSheet(
                settings = StudioSettingsState(),
                onUpdateSettings = {},
                onDismiss = { settingsDismissed = true }
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_settings_full_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_settings_back_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue("Tapping Back arrow on Full-Page Studio Settings must dismiss cleanly", settingsDismissed)
    }

    @Test
    fun test6_fullPageRenderExportViewRendersAndNavigatesBackCleanly() {
        var exportDismissed = false
        composeTestRule.setContent {
            ExportStudioDialog(
                state = ExportUiState(),
                totalFrames = 180,
                onUpdateConfig = { _, _, _, _, _, _, _ -> },
                onUpdateProSettings = { _, _, _, _, _ -> },
                onStartExport = {},
                onCancelExport = {},
                onDismiss = { exportDismissed = true }
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("render_export_full_page").assertIsDisplayed()
        composeTestRule.onNodeWithTag("start_export_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("render_export_back_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue("Tapping Back arrow on Full-Page Render Setup & 3D Export must dismiss cleanly", exportDismissed)
    }

    private fun readZipEntries(zipFile: File): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }
}
