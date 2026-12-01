package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderQuality
import com.example.ui.components.StudioFilterChip
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.ExportUiState
import java.util.Locale

@Composable
fun ExportStudioDialog(
    state: ExportUiState,
    totalFrames: Int,
    onUpdateConfig: (ExportFormat, ExportResolution, Int, Int, Int, RenderQuality, ImageSequenceCodec) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isRenderFormat = state.format == ExportFormat.MP4 || state.format == ExportFormat.IMAGE_SEQUENCE
    val clampedEnd = state.endFrame.coerceIn((state.startFrame + 1).coerceAtMost(totalFrames.coerceAtLeast(1)), totalFrames.coerceAtLeast(1))
    val frameCount = (clampedEnd - state.startFrame + 1).coerceAtLeast(1)

    fun update(
        format: ExportFormat = state.format,
        resolution: ExportResolution = state.resolution,
        fps: Int = state.fps,
        startFrame: Int = state.startFrame,
        endFrame: Int = state.endFrame,
        quality: RenderQuality = state.quality,
        codec: ImageSequenceCodec = state.imageCodec
    ) {
        if (!state.isExporting) {
            onUpdateConfig(format, resolution, fps, startFrame, endFrame, quality, codec)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!state.isExporting) onDismiss() },
        containerColor = PanelNearBlack,
        titleContentColor = TextPrimary,
        icon = { Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = StudioCyan) },
        title = { Text("Render Setup & 3D Export", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Animation Render Output (MP4 / Image Sequence)
                Text("Animation Render Output", style = MaterialTheme.typography.labelLarge, color = StudioCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(ExportFormat.MP4, ExportFormat.IMAGE_SEQUENCE).forEach { fmt ->
                        StudioFilterChip(
                            label = if (fmt == ExportFormat.MP4) "MP4 Video" else "Image Seq (ZIP)",
                            selected = state.format == fmt,
                            onClick = { update(format = fmt) },
                            accentColor = ElectricIndigo,
                            modifier = Modifier.weight(1f).testTag("export_format_${fmt.name}")
                        )
                    }
                }

                // 2. 3D Scene / Mesh Interchange Formats
                Text("3D Scene Formats (Blender / Unity / CAD)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                val meshFormats = ExportFormat.entries.filter { it != ExportFormat.MP4 && it != ExportFormat.IMAGE_SEQUENCE }
                meshFormats.chunked(3).forEach { rowFmts ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        rowFmts.forEach { fmt ->
                            StudioFilterChip(
                                label = ".${fmt.extension.uppercase()}",
                                selected = state.format == fmt,
                                onClick = { update(format = fmt) },
                                accentColor = StudioCyan,
                                modifier = Modifier.weight(1f).testTag("export_format_${fmt.name}")
                            )
                        }
                        repeat(3 - rowFmts.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                HorizontalDivider(color = HairlineBorder)

                if (isRenderFormat) {
                    // Resolution Presets (16:9, 9:16 Reel, 1:1 Square)
                    Text("Resolution & Aspect Ratio", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    ExportResolution.entries.chunked(3).forEach { resRow ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            resRow.forEach { res ->
                                StudioFilterChip(
                                    label = res.label.substringBefore(' '),
                                    selected = state.resolution == res,
                                    onClick = { update(resolution = res) },
                                    accentColor = StudioCyan,
                                    modifier = Modifier.weight(1f).testTag("export_res_${res.name}")
                                )
                            }
                            repeat(3 - resRow.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }

                    // Frame Rate
                    Text("Frame Rate", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(24, 30, 60).forEach { fps ->
                            StudioFilterChip(
                                label = "$fps FPS",
                                selected = state.fps == fps,
                                onClick = { update(fps = fps) },
                                accentColor = ElectricIndigo,
                                modifier = Modifier.weight(1f).testTag("export_fps_$fps")
                            )
                        }
                    }

                    // Compression Quality
                    Text(
                        if (state.format == ExportFormat.MP4) "Compression Quality (Bitrate)" else "Image Compression Quality",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    RenderQuality.entries.chunked(2).forEach { qRow ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            qRow.forEach { q ->
                                StudioFilterChip(
                                    label = if (state.format == ExportFormat.MP4) q.label
                                    else "${q.label.substringBefore(' ')} (${q.jpegQuality}%)",
                                    selected = state.quality == q,
                                    onClick = { update(quality = q) },
                                    accentColor = StudioCyan,
                                    modifier = Modifier.weight(1f).testTag("export_quality_${q.name}")
                                )
                            }
                        }
                    }

                    // Image Sequence Codec Selector
                    if (state.format == ExportFormat.IMAGE_SEQUENCE) {
                        Text("Image Sequence Format", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            ImageSequenceCodec.entries.forEach { codec ->
                                StudioFilterChip(
                                    label = codec.label,
                                    selected = state.imageCodec == codec,
                                    onClick = { update(codec = codec) },
                                    accentColor = KeyframeAmber,
                                    modifier = Modifier.weight(1f).testTag("export_codec_${codec.name}")
                                )
                            }
                        }
                    }

                    // Frame Range Controls
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Range: F${state.startFrame} → F$clampedEnd ($frameCount frames)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = TextPrimary
                                )
                                Text(
                                    String.format(Locale.US, "%.2fs", frameCount / state.fps.toFloat()),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = StudioCyan
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("In", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.width(22.dp))
                                SmallStepButton("-10") {
                                    update(startFrame = (state.startFrame - 10).coerceAtLeast(0))
                                }
                                SmallStepButton("+10") {
                                    update(startFrame = (state.startFrame + 10).coerceAtMost((clampedEnd - 1).coerceAtLeast(0)))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Out", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.width(24.dp))
                                SmallStepButton("-10") {
                                    update(endFrame = (clampedEnd - 10).coerceAtLeast(state.startFrame + 1))
                                }
                                SmallStepButton("+10") {
                                    update(endFrame = (clampedEnd + 10).coerceAtMost(totalFrames.coerceAtLeast(state.startFrame + 1)))
                                }
                                Spacer(Modifier.weight(1f))
                                SmallStepButton("Full") {
                                    update(startFrame = 0, endFrame = totalFrames.coerceAtLeast(1))
                                }
                            }

                            // Technical pipeline summary
                            Surface(
                                color = CharcoalCanvas,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(0.5.dp, HairlineBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val ssTag = if (state.quality.supersampleScale > 1.05f) {
                                    " + ${String.format(Locale.US, "%.2f", state.quality.supersampleScale).trimEnd('0').trimEnd('.')}× SSAA"
                                } else ""
                                val specLine = if (state.format == ExportFormat.MP4) {
                                    "${state.resolution.width}×${state.resolution.height} • H.264 High VBR • ${state.quality.bitrateMbps} Mbps • 4× MSAA$ssTag • CAS Sharp • 2K Shadows"
                                } else {
                                    "${state.resolution.width}×${state.resolution.height} • ${state.imageCodec.label} ZIP • 4× MSAA$ssTag • CAS Sharp • 2K Shadows"
                                }
                                Text(
                                    text = specLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                } else {
                    val formatDesc = when (state.format) {
                        ExportFormat.GLB -> "glTF 2.0 Binary (.glb) — Industry-standard Blender/Unity/Godot interchange with posed meshes, normals, UVs & PBR materials."
                        ExportFormat.OBJ -> "Wavefront OBJ (.obj + companion .mtl) — Universal Blender, Maya & ZBrush mesh format with posed geometry & material library."
                        ExportFormat.FBX -> "Autodesk FBX 7.4 ASCII (.fbx) — Direct Blender & Unreal Engine import preserving posed meshes, normals, UVs & material colors."
                        ExportFormat.STL -> "Binary STL (.stl) — Solid watertight triangle mesh ideal for 3D printing slicers and CAD workflows."
                        ExportFormat.PLY -> "Stanford PLY (.ply) — High-precision vertex-colored 3D mesh with full per-vertex RGB skin & costume colors."
                        ExportFormat.DAE -> "Collada XML (.dae) — Open-standard Blender & game-engine interchange with geometry, normals & UVs."
                        ExportFormat.MP4, ExportFormat.IMAGE_SEQUENCE -> ""
                    }
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Text(
                            text = formatDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (state.isExporting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = StudioCyan,
                            trackColor = HairlineBorder
                        )
                        Text(
                            text = "Rendering locally... ${(state.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = StudioCyan
                        )
                    }
                }

                state.errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                }

                if (state.completedUri != null && state.completedFileName != null) {
                    Surface(
                        color = SuccessGreen.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                Text("Saved: ${state.completedFileName}", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = state.format.mimeType
                                        putExtra(Intent.EXTRA_STREAM, state.completedUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share 3D Export"))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(1.dp, StudioCyan)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Export", color = TextPrimary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state.isExporting) {
                TextButton(onClick = onCancelExport) { Text("Cancel Render", color = DangerRed) }
            } else {
                Button(
                    onClick = onStartExport,
                    modifier = Modifier.testTag("start_export_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) {
                    Text(
                        when (state.format) {
                            ExportFormat.MP4 -> "Render MP4"
                            ExportFormat.IMAGE_SEQUENCE -> "Render ZIP"
                            else -> "Export .${state.format.extension.uppercase()}"
                        }
                    )
                }
            }
        },
        dismissButton = {
            if (!state.isExporting) {
                TextButton(onClick = onDismiss) { Text("Close", color = TextSecondary) }
            }
        }
    )
}

@Composable
private fun SmallStepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.height(28.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextPrimary)
    }
}
