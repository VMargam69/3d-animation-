package com.example.engine.io

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.engine.animation.AutoRigEngine
import com.example.engine.gl.CapturedShotSummary
import com.example.engine.gl.MultiAngleSnapshotRenderer
import com.example.engine.model.SceneDocument
import com.example.engine.model.TransformTool
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.scripting.VaultAssetSummary
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SkillPackageExportResult(
    val ok: Boolean,
    val mode: AiPromptMode,
    val zipFile: File? = null,
    val shareUri: Uri? = null,
    val capturedViews: List<CapturedShotSummary> = emptyList(),
    val totalBytes: Long = 0L,
    val error: String? = null
)

/**
 * Automated Agent Skill (`.zip`) Packager following the open `agentskills.io` specification.
 *
 * Writes cleanly to app-private cache and exports via Zero-Permission Android Share/Save
 * (`FileProvider` / `ACTION_SEND`) with zero storage permissions and zero cloud calls.
 * Streams sequential 1280x720 JPEG screenshots directly into ZipOutputStream to keep RAM < 15 MB.
 *
 * Self-contained architecture:
 * - `SKILL.md` embeds the COMPLETE uncapped `DraftRigAiKnowledgeCore` (zero 48 KB cap).
 * - `PROMPT.txt` embeds the ready-to-paste mode prompt.
 * - `draftrig-new-project-skill.zip` is strictly clean & focused: ZERO old-scene screenshots
 *   and ZERO old-scene `scene_manifest.json` (only optional Local Asset Vault index if present).
 */
object SkillPackageExporter {

    fun exportSkillZip(
        context: Context,
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList(),
        includeScreenshots: Boolean = true,
        onProgress: (String) -> Unit = {}
    ): SkillPackageExportResult {
        return try {
            val outDir = File(context.cacheDir, "skill_exports").apply { mkdirs() }
            val outFile = File(outDir, mode.zipFileName)
            val shots = buildSkillZipToFile(
                outFile = outFile,
                scene = scene,
                mode = mode,
                selectedNodeId = selectedNodeId,
                activeTool = activeTool,
                vaultAssets = vaultAssets,
                includeScreenshots = includeScreenshots,
                onProgress = onProgress
            )
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            }.getOrNull()
            SkillPackageExportResult(
                ok = true,
                mode = mode,
                zipFile = outFile,
                shareUri = uri,
                capturedViews = shots,
                totalBytes = outFile.length()
            )
        } catch (t: Throwable) {
            SkillPackageExportResult(
                ok = false,
                mode = mode,
                error = t.message ?: "Skill ZIP export failed"
            )
        }
    }

    /**
     * Pure file-based packager (usable directly in headless unit tests & production export).
     */
    fun buildSkillZipToFile(
        outFile: File,
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList(),
        includeScreenshots: Boolean = true,
        onProgress: (String) -> Unit = {}
    ): List<CapturedShotSummary> {
        outFile.parentFile?.mkdirs()
        val capturedShots = ArrayList<CapturedShotSummary>()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            // 1. Self-contained SKILL.md (agentskills.io YAML frontmatter + COMPLETE uncapped Knowledge Core)
            writeTextEntry(zos, "SKILL.md", buildSkillMarkdown(scene, mode, selectedNodeId, activeTool, vaultAssets))

            // 2. Ready-to-paste PROMPT.txt synchronized with Quick Copy mode
            writeTextEntry(zos, "PROMPT.txt", buildReadyPromptText(scene, mode, selectedNodeId, activeTool, vaultAssets))

            // 3. Live auto-synced full dpy API reference (170 commands)
            writeTextEntry(zos, "references/dpy_api_full.md", buildFullApiReferenceMarkdown())

            // 4. Mode-specific manifests, references & scripts
            if (mode == AiPromptMode.NEW_PROJECT) {
                // Clean New Project ZIP: NEVER include old-scene scene_manifest.json or old-scene screenshots.
                if (vaultAssets.isNotEmpty()) {
                    writeTextEntry(zos, "references/local_asset_vault.json", buildVaultOnlyJson(vaultAssets))
                }
            } else {
                val manifestJson = ProjectTelemetryBuilder.buildSceneManifestJson(
                    scene = scene,
                    selectedNodeId = selectedNodeId,
                    activeTool = activeTool,
                    vaultAssets = vaultAssets
                ).toString(2)
                writeTextEntry(zos, "references/scene_manifest.json", manifestJson)

                if (mode == AiPromptMode.CHARACTER_BUILDER) {
                    writeTextEntry(zos, "references/anatomy_proportions.md", ProjectTelemetryBuilder.ANATOMY_PROPORTIONS_MD)
                    writeTextEntry(zos, "references/assembly_rules.md", ProjectTelemetryBuilder.ASSEMBLY_RULES_MD)
                }
                if (mode == AiPromptMode.EXISTING_PROJECT) {
                    val selNode = scene.nodes.firstOrNull { it.id == selectedNodeId }
                    if (selNode != null && selNode.skeleton != null && selNode.skeleton.bones.isNotEmpty()) {
                        writeTextEntry(zos, "references/selected_bone_map.txt", AutoRigEngine.buildBoneMapForAi(selNode))
                    }
                }
            }

            writeTextEntry(zos, "scripts/pro_examples.py", buildProExamplesPy(mode))

            // 4b. 10 Modular Specialist Sub-Skills + 3 Tier-3 Reference Blueprints (3-Tier Progressive Disclosure)
            for (subSkill in ModularSubSkillsBuilder.buildAll()) {
                writeTextEntry(zos, subSkill.zipPath, subSkill.markdown)
            }
            for (refEntry in ModularSubSkillsBuilder.buildAllReferences()) {
                writeTextEntry(zos, refEntry.zipPath, refEntry.markdown)
            }

            // 5. Sequential multi-angle callout-annotated screenshots (ONLY for EXISTING_PROJECT & CHARACTER_BUILDER)
            if (includeScreenshots && mode != AiPromptMode.NEW_PROJECT) {
                val summary = MultiAngleSnapshotRenderer.captureSequentialShots(
                    scene = scene,
                    mode = mode,
                    selectedNodeId = selectedNodeId,
                    onProgress = { idx, total, label ->
                        onProgress("Capturing $idx/$total ($label) & packing Skill ZIP...")
                    },
                    onShotEncoded = { fileName, jpegBytes ->
                        zos.putNextEntry(ZipEntry("assets/views/$fileName"))
                        zos.write(jpegBytes)
                        zos.closeEntry()
                    }
                )
                capturedShots.addAll(summary)
            }
        }
        return capturedShots
    }

    fun buildSkillMarkdown(
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): String {
        val skillName = when (mode) {
            AiPromptMode.NEW_PROJECT -> "draftrig-new-project"
            AiPromptMode.EXISTING_PROJECT -> "draftrig-existing-project"
            AiPromptMode.CHARACTER_BUILDER -> "draftrig-character-builder"
        }
        val skillDesc = when (mode) {
            AiPromptMode.NEW_PROJECT -> "Build complete offline 3D animation scenes from scratch for DraftRig 3D using PocketPy dpy scripts."
            AiPromptMode.EXISTING_PROJECT -> "Edit, refine, light, and animate an existing DraftRig 3D scene using exact object names, telemetry, and multi-angle screenshots without clearing the scene."
            AiPromptMode.CHARACTER_BUILDER -> "Design and assemble anatomically proportioned modular 3D characters and props in DraftRig 3D using lofted limbs, 2-point connectors, symmetry mirroring, and assembly verification."
        }

        val sb = StringBuilder(48_000)
        sb.appendLine("---")
        sb.appendLine("name: $skillName")
        sb.appendLine("description: $skillDesc")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# DraftRig 3D Agent Skill — ${mode.label}")
        sb.appendLine()

        when (mode) {
            AiPromptMode.NEW_PROJECT -> {
                sb.appendLine("## Mode 1 — New Project Workflow")
                sb.appendLine("- You MAY start with `dpy.clear_scene()` to construct a clean 3D world from scratch.")
                sb.appendLine("- This clean New Project Skill ZIP intentionally omits any previous scene's telemetry or screenshots.")
                sb.appendLine("- Review `scripts/pro_examples.py` and `references/dpy_api_full.md` (all ${DpyApiRegistry.allCommands.size} live `dpy` commands).")
                if (vaultAssets.isNotEmpty()) {
                    sb.appendLine("- Check `references/local_asset_vault.json` or `<LOCAL_ASSET_VAULT>` below to spawn user vault assets via `dpy.spawn_vault_asset(...)`.")
                }
            }
            AiPromptMode.EXISTING_PROJECT -> {
                sb.appendLine("## Mode 2 — Existing Project Edit Workflow")
                sb.appendLine("CRITICAL: This is an EXISTING 3D project. DO NOT call dpy.clear_scene(). Modify, animate, or improve using the EXACT object names below.")
                sb.appendLine("- **Inspect `assets/views/00_quad_contact_sheet.jpg` FIRST** (2×2 Front / Side / Back / 3/4 Hero overview), then drill into individual callout-annotated screenshots (`01_persp_hero.jpg`..`06_active_cam.jpg` + focus views), and cross-check with the Compact Spatial & Grounding Audit below.")
                sb.appendLine("- Read `references/scene_manifest.json` for exact coordinates, rig hierarchy, materials, timeline keyframes, lighting, and `★ SELECTED` object.")
                sb.appendLine()
                sb.appendLine("<SCENE_TELEMETRY>")
                sb.appendLine(
                    ProjectTelemetryBuilder.buildCompactTelemetryText(
                        scene = scene,
                        selectedNodeId = selectedNodeId,
                        activeTool = activeTool,
                        vaultAssets = vaultAssets,
                        maxChars = 64_000
                    )
                )
                sb.appendLine("</SCENE_TELEMETRY>")
            }
            AiPromptMode.CHARACTER_BUILDER -> {
                sb.appendLine("## Mode 3 — Modular 3D Character & Prop Builder")
                sb.appendLine("- Follow the Anatomy Proportions & Assembly Rules below (also in `references/anatomy_proportions.md` and `references/assembly_rules.md`).")
                sb.appendLine("- **Inspect `assets/views/00_quad_contact_sheet.jpg` FIRST** (2×2 Front / Side / Back / 3/4 Hero turnaround overview), then drill into individual turnaround shots + Face Close-up with vertical Height Ruler, and cross-check with the Compact Spatial & Grounding Audit.")
                sb.appendLine("- Build assembly-by-assembly using `dpy.add_loft_limb`, `dpy.add_limb_between`, `dpy.mirror_part`, and validate with `dpy.verify_assembly(prefix='...')`.")
                sb.appendLine()
                sb.appendLine(ProjectTelemetryBuilder.ANATOMY_PROPORTIONS_MD)
                sb.appendLine()
                sb.appendLine(ProjectTelemetryBuilder.ASSEMBLY_RULES_MD)
                if (scene.nodes.isNotEmpty()) {
                    sb.appendLine()
                    sb.appendLine("<SCENE_TELEMETRY>")
                    sb.appendLine(
                        ProjectTelemetryBuilder.buildCompactTelemetryText(
                            scene = scene,
                            selectedNodeId = selectedNodeId,
                            activeTool = activeTool,
                            vaultAssets = vaultAssets,
                            maxChars = 32_000
                        )
                    )
                    sb.appendLine("</SCENE_TELEMETRY>")
                }
            }
        }

        sb.appendLine()
        // Embed COMPLETE uncapped DraftRigAiKnowledgeCore directly inside SKILL.md (zero 48 KB cap)
        sb.appendLine(
            DraftRigAiKnowledgeCore.buildKnowledgeCore(
                vaultAssets = if (mode == AiPromptMode.NEW_PROJECT) vaultAssets else emptyList(),
                compactForClipboard = false,
                includePromptFooter = false
            )
        )
        return sb.toString()
    }

    private fun buildReadyPromptText(
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String?,
        activeTool: TransformTool,
        vaultAssets: List<VaultAssetSummary>
    ): String = when (mode) {
        AiPromptMode.NEW_PROJECT -> ProjectTelemetryBuilder.buildNewProjectPrompt(vaultAssets)
        AiPromptMode.EXISTING_PROJECT -> ProjectTelemetryBuilder.buildExistingProjectEditPrompt(
            scene = scene,
            selectedNodeId = selectedNodeId,
            activeTool = activeTool,
            vaultAssets = vaultAssets
        )
        AiPromptMode.CHARACTER_BUILDER -> ProjectTelemetryBuilder.buildCharacterBuilderPrompt(
            scene = scene,
            selectedNodeId = selectedNodeId,
            vaultAssets = vaultAssets
        )
    }

    private fun buildVaultOnlyJson(vaultAssets: List<VaultAssetSummary>): String {
        val root = JSONObject()
        root.put("schema", "draftrig3d.local_asset_vault.v1")
        val arr = JSONArray()
        for (a in vaultAssets.take(100)) {
            arr.put(
                JSONObject()
                    .put("name", a.name)
                    .put("format", a.sourceFormat)
                    .put("category", a.assetCategory)
                    .put("vertices", a.vertexCount)
                    .put("bones", a.boneCount)
            )
        }
        root.put("localAssetVault", arr)
        return root.toString(2)
    }

    fun buildFullApiReferenceMarkdown(): String {
        val sb = StringBuilder(24_576)
        sb.appendLine("# DraftRig 3D Complete `dpy` API Reference (${DpyApiRegistry.allCommands.size} Commands)")
        sb.appendLine("Runtime: ${DraftRigAiKnowledgeCore.RUNTIME_VERSION_LABEL} + C++17 CPython Transpiler • Max ${DraftRigAiKnowledgeCore.MAX_OPERATIONS_PER_RUN} ops per run")
        sb.appendLine("Offline Stdlib Shims: `math` (`dist`, N-D `hypot`, `prod`, `comb`), `colorsys`, `itertools`, `statistics`, `random`, `json`, `functools`.")
        sb.appendLine("Auto-Transpiled CPython Features: keyword calls to required `def` params, non-literal defaults, generator expressions, `try/except/else/finally`, walrus `:=`, middle star & nested tuple unpacking, `match` var conflicts, `with` early-exit safety, debug f-strings, literal bool arithmetic & `bytes * n`.")
        sb.appendLine("Unsupported Sandbox Limits: multiple inheritance, `async`/`await`, `__slots__`, external C-extensions (`numpy`, `scipy`, `PIL`), file/network I/O.")
        sb.appendLine()
        val grouped = DpyApiRegistry.allCommands.groupBy { it.category }
        for ((cat, list) in grouped) {
            sb.appendLine("## $cat (${list.size})")
            for (cmd in list) {
                sb.appendLine("- `${cmd.signature}` — ${cmd.description}")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun buildProExamplesPy(mode: AiPromptMode): String = when (mode) {
        AiPromptMode.NEW_PROJECT -> """
            import dpy

            dpy.clear_scene()
            dpy.set_timeline(total_frames=180, fps=30)
            dpy.set_sky(preset='VILLAGE_SUNSET')
            dpy.add_terrain(name='Valley_Ground', size=24.0, height=1.6, seed=12, resolution=24)
            dpy.add_character(name='Hero', style='desi_hero', x=0.0, y=0.0, z=0.0)
            dpy.set_toon_shader(name='Hero', enabled=True, steps=3, outline_width=0.015, rim_strength=0.45)
            dpy.walk_to_target(name='Hero', target_x=0.0, target_z=3.5, style='NORMAL', start_frame=0, end_frame=120)
            dpy.set_keyframe_easing(name='Hero', frame=0, easing='EASE_IN_OUT')
            dpy.add_camera_shot(start_frame=0, end_frame=120, cam_x=3.2, cam_y=2.0, cam_z=6.2, target_x=0.0, target_y=1.1, target_z=1.5, fov=42.0)
            dpy.set_color_grading(preset='ANIME_VIBRANT')
        """.trimIndent()

        AiPromptMode.EXISTING_PROJECT -> """
            import dpy

            # Existing project edit example (NEVER calls clear_scene!)
            dpy.get_scene_summary()
            hero = dpy.active()
            if hero is not None:
                hero.rotation = (0.0, 25.0, 0.0)
                hero.keyframe(0)
                hero.rotation = (0.0, -25.0, 0.0)
                hero.keyframe(60)
        """.trimIndent()

        AiPromptMode.CHARACTER_BUILDER -> """
            import dpy

            # Modular 1.65m Stylized Character Assembly Blueprint
            dpy.add_loft_limb(name='Bot_Torso', rings_csv='0.82,0.13,0.09;1.05,0.17,0.11;1.28,0.19,0.12;1.34,0.08,0.07', segments=14, smooth=True, color='#3B82F6')
            dpy.add_limb_between(name='Bot_Arm_R', x1=0.19, y1=1.26, z1=0.0, x2=0.46, y2=0.96, z2=0.0, r1=0.06, r2=0.045, color='#E0AC69')
            dpy.mirror_part(source_name='Bot_Arm_R', new_name='Bot_Arm_L', axis='X')
            dpy.add_limb_between(name='Bot_Leg_R', x1=0.10, y1=0.84, z1=0.0, x2=0.12, y2=0.02, z2=0.0, r1=0.08, r2=0.055, color='#1E293B')
            dpy.mirror_part(source_name='Bot_Leg_R', new_name='Bot_Leg_L', axis='X')
            dpy.get_bounds(name='Bot_Torso')
            dpy.verify_assembly(prefix='Bot_')
            dpy.animate_assembly(prefix='Bot_', start_frame=0, end_frame=75, explode_dist=1.8)
        """.trimIndent()
    }

    private fun writeTextEntry(zos: ZipOutputStream, entryName: String, content: String) {
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }
}
