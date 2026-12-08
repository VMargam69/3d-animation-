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
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.scripting.VaultAssetSummary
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
            // 1. SKILL.md (agentskills.io YAML frontmatter + mode rules)
            writeTextEntry(zos, "SKILL.md", buildSkillMarkdown(scene, mode, selectedNodeId, activeTool, vaultAssets))

            // 2. Live auto-synced full dpy API reference (170 commands + enums)
            writeTextEntry(zos, "references/dpy_api_full.md", buildFullApiReferenceMarkdown())

            // 3. Full A-to-Z scene_manifest.json
            val manifestJson = ProjectTelemetryBuilder.buildSceneManifestJson(
                scene = scene,
                selectedNodeId = selectedNodeId,
                activeTool = activeTool,
                vaultAssets = vaultAssets
            ).toString(2)
            writeTextEntry(zos, "references/scene_manifest.json", manifestJson)

            // 4. Mode-specific references & scripts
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
            writeTextEntry(zos, "scripts/pro_examples.py", buildProExamplesPy(mode))

            // 5. Sequential multi-angle annotated screenshots (<= 10 JPEG views, streamed directly into ZIP)
            if (includeScreenshots) {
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

        val sb = StringBuilder(4096)
        sb.appendLine("---")
        sb.appendLine("name: $skillName")
        sb.appendLine("description: $skillDesc")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# DraftRig 3D Agent Skill — ${mode.label}")
        sb.appendLine()
        sb.appendLine("## Runtime & Sandbox Rules")
        sb.appendLine("- Target runtime: DraftRig 3D Offline PocketPy v2.2.0 (`import dpy`, `import math` only).")
        sb.appendLine("- Command budget: Max 500 `dpy.*` operations per run; every script executes atomically under 1-Tap Undo.")
        sb.appendLine("- Never use `[]` or `{}` default arguments in Python function definitions; use `None` instead.")
        sb.appendLine("- Ergonomic handles supported: `obj = dpy.get('Hero')`, `obj = dpy.active()`, with `obj.location`, `obj.rotation`, `obj.scale`, and `obj.keyframe(frame)`.")
        sb.appendLine("- Prefer flat loop unpacking (`for idx, item in enumerate(items):`); nested tuple loop targets are automatically rewritten safely by the engine.")
        sb.appendLine()

        when (mode) {
            AiPromptMode.NEW_PROJECT -> {
                sb.appendLine("## Mode 1 — New Project Workflow")
                sb.appendLine("- You MAY start with `dpy.clear_scene()` to construct a clean 3D world.")
                sb.appendLine("- Check `references/dpy_api_full.md` for all ${DpyApiRegistry.allCommands.size} live `dpy` commands and enums.")
                sb.appendLine("- Check `references/scene_manifest.json` (`localAssetVault`) to spawn user assets with `dpy.spawn_vault_asset(...)`.")
                sb.appendLine("- Review `scripts/pro_examples.py` for clean modular patterns.")
            }
            AiPromptMode.EXISTING_PROJECT -> {
                sb.appendLine("## Mode 2 — Existing Project Edit Workflow")
                sb.appendLine("CRITICAL: This is an EXISTING 3D project. DO NOT call dpy.clear_scene(). Modify, animate, or improve using the EXACT object names below.")
                sb.appendLine("- Inspect `assets/views/` multi-angle annotated screenshots (`01_persp_hero.jpg`..`06_active_cam.jpg` + any close-up focus views) before moving objects.")
                sb.appendLine("- Read `references/scene_manifest.json` for exact coordinates, rig hierarchy, materials, timeline keyframes, lighting, and `★ SELECTED` object.")
                sb.appendLine()
                sb.appendLine(ProjectTelemetryBuilder.buildCompactTelemetryText(scene, selectedNodeId, activeTool, vaultAssets, maxChars = 12_000))
            }
            AiPromptMode.CHARACTER_BUILDER -> {
                sb.appendLine("## Mode 3 — Modular 3D Character & Prop Builder")
                sb.appendLine("- Read `references/anatomy_proportions.md` and `references/assembly_rules.md` before writing geometry.")
                sb.appendLine("- Inspect `assets/views/` turnaround shots (Front, Side, Back, 3/4 Hero, Face Close-up) with vertical Height Ruler.")
                sb.appendLine("- Build assembly-by-assembly using `dpy.add_loft_limb`, `dpy.add_limb_between`, `dpy.mirror_part`, and validate with `dpy.verify_assembly(prefix='...')`.")
            }
        }
        return sb.toString()
    }

    fun buildFullApiReferenceMarkdown(): String {
        val sb = StringBuilder(16384)
        sb.appendLine("# DraftRig 3D Complete `dpy` API Reference (${DpyApiRegistry.allCommands.size} Commands)")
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
