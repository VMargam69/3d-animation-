package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PanelStyle
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.io.VideoExporter
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.VideoCodec
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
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
import kotlin.math.roundToInt

/**
 * Lag-free Full-Page Render Setup & 3D Export screen (60 FPS, zero AlertDialog pop-up,
 * zero blur, 100% StudioProSlider). Supports Portrait & Landscape with pinned header,
 * smooth LazyColumn sections, and a pinned bottom action bar.
 */
@Composable
fun ExportStudioDialog(
    state: ExportUiState,
    totalFrames: Int,
    onUpdateConfig: (ExportFormat, ExportResolution, Int, Int, Int, RenderQuality, ImageSequenceCodec) -> Unit,
    onUpdateProSettings: (VideoCodec, RenderAlgorithmMode, Float, Float, Boolean) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    aspectRatioPreset: AspectRatioPreset = AspectRatioPreset.RATIO_16_9,
    onSelectAspectRatio: (AspectRatioPreset) -> Unit = {},
    onSetTimelineDurationSeconds: ((Float) -> Unit)? = null,
    hideStatusBar: Boolean = false
) {
    BackHandler {
        if (!state.isExporting) onDismiss()
    }

    val context = LocalContext.current
    val isRenderFormat = state.format == ExportFormat.MP4 || state.format == ExportFormat.IMAGE_SEQUENCE
    val clampedEnd = state.endFrame.coerceIn((state.startFrame + 1).coerceAtMost(totalFrames.coerceAtLeast(1)), totalFrames.coerceAtLeast(1))
    val frameCount = (clampedEnd - state.startFrame + 1).coerceAtLeast(1)

    // Keep parameter referenced cleanly without dead-parameter warning while using solid 60 FPS surfaces
    val cardBorderColor = if (panelStyle == PanelStyle.GLASS) StudioCyan.copy(alpha = 0.28f) else HairlineBorder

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

    fun updatePro(
        videoCodec: VideoCodec = state.videoCodec,
        algorithmMode: RenderAlgorithmMode = state.algorithmMode,
        sharpness: Float = state.sharpness,
        detailClarity: Float = state.detailClarity,
        cinemaTone: Boolean = state.cinemaTone
    ) {
        if (!state.isExporting) {
            onUpdateProSettings(videoCodec, algorithmMode, sharpness, detailClarity, cinemaTone)
        }
    }

    val topInsetMod = if (hideStatusBar) {
        Modifier.displayCutoutPadding()
    } else {
        Modifier.statusBarsPadding()
    }

    val subtitleSummary = if (isRenderFormat) {
        val (tw, th) = aspectRatioPreset.resolveAlignedDimensions(state.resolution)
        "${state.format.label} • ${tw}×${th} • ${state.fps} FPS"
    } else {
        "3D Scene Interchange • .${state.format.extension.uppercase(Locale.US)}"
    }

    Surface(
        color = CharcoalCanvas,
        modifier = Modifier
            .fillMaxSize()
            .testTag("render_export_full_page")
    ) {
        Scaffold(
            containerColor = CharcoalCanvas,
            topBar = {
                Surface(
                    color = PanelNearBlack,
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(topInsetMod)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { if (!state.isExporting) onDismiss() },
                            enabled = !state.isExporting,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("render_export_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Viewport",
                                tint = if (state.isExporting) TextMuted else TextPrimary
                            )
                        }
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MovieCreation,
                                    contentDescription = null,
                                    tint = StudioCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Render Setup & 3D Export",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitleSummary,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = StudioCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = PanelNearBlack,
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.isExporting) {
                                OutlinedButton(
                                    onClick = onCancelExport,
                                    border = BorderStroke(1.dp, DangerRed),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("cancel_export_button")
                                ) {
                                    Text("Cancel Render", color = DangerRed, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onDismiss,
                                    border = BorderStroke(1.dp, HairlineBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("close_export_button")
                                ) {
                                    Text("Close", color = TextSecondary)
                                }
                                Button(
                                    onClick = onStartExport,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("start_export_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                                ) {
                                    Text(
                                        text = when (state.format) {
                                            ExportFormat.MP4 -> "Render MP4"
                                            ExportFormat.IMAGE_SEQUENCE -> "Render ZIP"
                                            else -> "Export .${state.format.extension.uppercase(Locale.US)}"
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CharcoalCanvas)
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .testTag("render_export_scroll_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Output Format Card
                    item(key = "section_formats") {
                        ExportSectionCard(borderColor = cardBorderColor) {
                            Text("Animation Render Output", style = MaterialTheme.typography.labelLarge, color = StudioCyan)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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

                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.65f))

                            Text("3D Scene Formats (Studio / Game Engine / CAD)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            val meshFormats = ExportFormat.entries.filter { it != ExportFormat.MP4 && it != ExportFormat.IMAGE_SEQUENCE }
                            meshFormats.chunked(3).forEach { rowFmts ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    rowFmts.forEach { fmt ->
                                        StudioFilterChip(
                                            label = ".${fmt.extension.uppercase(Locale.US)}",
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
                        }
                    }

                    if (isRenderFormat) {
                        // 2. Canvas, Resolution, FPS & Quality Card
                        item(key = "section_video_spec") {
                            ExportSectionCard(borderColor = cardBorderColor) {
                                Text("Frame Aspect Ratio", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    AspectRatioPreset.entries.forEach { ratio ->
                                        StudioFilterChip(
                                            label = ratio.label,
                                            selected = aspectRatioPreset == ratio,
                                            onClick = { if (!state.isExporting) onSelectAspectRatio(ratio) },
                                            accentColor = if (ratio == AspectRatioPreset.RATIO_9_16) KeyframeAmber else ElectricIndigo,
                                            modifier = Modifier.weight(1f).testTag("export_aspect_${ratio.name}")
                                        )
                                    }
                                }

                                Text("Base Resolution Tier", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                val primaryResRow = listOf(
                                    ExportResolution.HD_720,
                                    ExportResolution.FHD_1080,
                                    ExportResolution.QHD_1440,
                                    ExportResolution.UHD_4K
                                )
                                val secondaryResRow = listOf(
                                    ExportResolution.SD_480,
                                    ExportResolution.REEL_1080,
                                    ExportResolution.SQUARE_1080
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    primaryResRow.forEach { res ->
                                        StudioFilterChip(
                                            label = res.label.substringBefore(' '),
                                            selected = state.resolution == res,
                                            onClick = { update(resolution = res) },
                                            accentColor = if (res == ExportResolution.UHD_4K) KeyframeAmber else StudioCyan,
                                            modifier = Modifier.weight(1f).testTag("export_res_${res.name}")
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    secondaryResRow.forEach { res ->
                                        StudioFilterChip(
                                            label = res.label.substringBefore(' '),
                                            selected = state.resolution == res,
                                            onClick = { update(resolution = res) },
                                            accentColor = StudioCyan,
                                            modifier = Modifier.weight(1f).testTag("export_res_${res.name}")
                                        )
                                    }
                                }

                                Text("Frame Rate", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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

                                Text(
                                    if (state.format == ExportFormat.MP4) "Bitrate & Quality Tier" else "Image Compression Quality",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                                RenderQuality.entries.chunked(2).forEach { qRow ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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

                                if (state.format == ExportFormat.IMAGE_SEQUENCE) {
                                    Text("Image Sequence Format", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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
                            }
                        }

                        // 3. Pro Render Algorithm & Fine-Tuning Card
                        item(key = "section_pro_algo") {
                            Surface(
                                color = PanelNearBlack,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = StudioCyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            "Pro Render Algorithm & Fine-Tuning",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = StudioCyan
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        RenderAlgorithmMode.entries.forEach { mode ->
                                            StudioFilterChip(
                                                label = mode.shortLabel,
                                                selected = state.algorithmMode == mode,
                                                onClick = {
                                                    updatePro(
                                                        algorithmMode = mode,
                                                        sharpness = mode.defaultSharpness,
                                                        detailClarity = mode.defaultDetailClarity,
                                                        cinemaTone = mode.cinemaToneDefault
                                                    )
                                                },
                                                accentColor = if (mode == RenderAlgorithmMode.ULTRA_MASTER) KeyframeAmber else ElectricIndigo,
                                                modifier = Modifier.weight(1f).testTag("export_algo_${mode.name}")
                                            )
                                        }
                                    }

                                    if (state.format == ExportFormat.MP4) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            VideoCodec.entries.forEach { vc ->
                                                StudioFilterChip(
                                                    label = vc.shortLabel,
                                                    selected = state.videoCodec == vc,
                                                    onClick = { updatePro(videoCodec = vc) },
                                                    accentColor = StudioCyan,
                                                    modifier = Modifier.weight(1f).testTag("export_vcodec_${vc.name}")
                                                )
                                            }
                                        }
                                    }

                                    StudioProSlider(
                                        label = "CAS Sharp",
                                        value = state.sharpness,
                                        valueRange = 0f..1f,
                                        onValueChange = { updatePro(sharpness = it) },
                                        accentColor = StudioSliderAccents.TransformCamera,
                                        valueText = "${(state.sharpness * 100).roundToInt()}%",
                                        defaultValue = 0.35f,
                                        enabled = !state.isExporting,
                                        labelWidth = 76.dp,
                                        modifier = Modifier.testTag("export_sharpness_slider")
                                    )

                                    StudioProSlider(
                                        label = "Clarity",
                                        value = state.detailClarity,
                                        valueRange = 0f..1f,
                                        onValueChange = { updatePro(detailClarity = it) },
                                        accentColor = StudioSliderAccents.MaterialVfx,
                                        valueText = "${(state.detailClarity * 100).roundToInt()}%",
                                        defaultValue = 0.25f,
                                        enabled = !state.isExporting,
                                        labelWidth = 76.dp,
                                        modifier = Modifier.testTag("export_clarity_slider")
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Cinema Tone, Highlight Glow & Vibrance",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        StudioFilterChip(
                                            label = if (state.cinemaTone) "ON" else "OFF",
                                            selected = state.cinemaTone,
                                            onClick = { updatePro(cinemaTone = !state.cinemaTone) },
                                            accentColor = KeyframeAmber,
                                            modifier = Modifier.testTag("export_cinema_tone_toggle")
                                        )
                                    }
                                }
                            }
                        }

                        // 4. Frame Range & Pipeline Summary Card
                        item(key = "section_frame_range") {
                            ExportSectionCard(borderColor = cardBorderColor) {
                                if (onSetTimelineDurationSeconds != null) {
                                    val currentSec = (totalFrames.toFloat() / state.fps.coerceAtLeast(1).toFloat())
                                        .coerceIn(1f, VideoExporter.MAX_TIMELINE_SECONDS.toFloat())
                                    Text(
                                        text = "Video Duration (Up to 5 Min Streaming MP4)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StudioCyan
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        VideoExporter.DURATION_PRESET_SECONDS.forEach { presetSec ->
                                            val isSelected = kotlin.math.abs(currentSec - presetSec.toFloat()) < 0.75f
                                            StudioFilterChip(
                                                label = VideoExporter.formatDurationPresetLabel(presetSec),
                                                selected = isSelected,
                                                onClick = {
                                                    if (!state.isExporting) {
                                                        onSetTimelineDurationSeconds(presetSec.toFloat())
                                                    }
                                                },
                                                accentColor = if (presetSec >= 180) KeyframeAmber else ElectricIndigo,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("export_duration_${presetSec}s")
                                            )
                                        }
                                    }
                                    StudioProSlider(
                                        label = "Length",
                                        value = currentSec,
                                        valueRange = 1f..VideoExporter.MAX_TIMELINE_SECONDS.toFloat(),
                                        onValueChange = { secVal ->
                                            if (!state.isExporting) {
                                                onSetTimelineDurationSeconds(secVal.roundToInt().toFloat())
                                            }
                                        },
                                        accentColor = StudioSliderAccents.LightingRig,
                                        valueText = "${VideoExporter.formatEtaClock(currentSec.roundToInt())} (${totalFrames}f)",
                                        defaultValue = 30f,
                                        enabled = !state.isExporting,
                                        labelWidth = 64.dp,
                                        modifier = Modifier.testTag("export_duration_slider")
                                    )
                                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Range: F${state.startFrame} → F$clampedEnd ($frameCount frames)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = TextPrimary
                                    )
                                    Text(
                                        VideoExporter.formatEtaClock((frameCount / state.fps.coerceAtLeast(1).toFloat()).roundToInt()),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                        color = StudioCyan
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val stepSize = if (totalFrames >= 1800) 60 else 10
                                    val stepLbl = if (stepSize >= 60) "60" else "10"
                                    Text("In", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.width(20.dp))
                                    SmallStepButton("-$stepLbl") {
                                        update(startFrame = (state.startFrame - stepSize).coerceAtLeast(0))
                                    }
                                    SmallStepButton("+$stepLbl") {
                                        update(startFrame = (state.startFrame + stepSize).coerceAtMost((clampedEnd - 1).coerceAtLeast(0)))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("Out", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.width(24.dp))
                                    SmallStepButton("-$stepLbl") {
                                        update(endFrame = (clampedEnd - stepSize).coerceAtLeast(state.startFrame + 1))
                                    }
                                    SmallStepButton("+$stepLbl") {
                                        update(endFrame = (clampedEnd + stepSize).coerceAtMost(totalFrames.coerceAtLeast(state.startFrame + 1)))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    SmallStepButton("Full") {
                                        update(startFrame = 0, endFrame = totalFrames.coerceAtLeast(1))
                                    }
                                }

                                Surface(
                                    color = CharcoalCanvas,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(0.5.dp, HairlineBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val (targetW, targetH) = aspectRatioPreset.resolveAlignedDimensions(state.resolution)
                                    val ssScale = VideoExporter.resolveExportSupersampleScale(state.quality, state.algorithmMode)
                                    val (intW, intH) = GlSceneRenderer.computeExportInternalResolution(
                                        targetW,
                                        targetH,
                                        ssScale
                                    )
                                    val isHevcTarget = state.videoCodec == VideoCodec.HEVC_H265 ||
                                        (state.videoCodec == VideoCodec.AUTO && (targetW >= 2560 || targetH >= 2560))
                                    val estMbps = (VideoExporter.computeTargetExportBitrate(
                                        width = targetW,
                                        height = targetH,
                                        fps = state.fps,
                                        quality = state.quality,
                                        isHevc = isHevcTarget
                                    ) / 1_000_000.0).roundToInt()
                                    val internalTag = if (intW > targetW) {
                                        "← ${intW}×${intH} SSAA"
                                    } else {
                                        "Native ${intW}×${intH}"
                                    }
                                    val shadowTag = if (state.algorithmMode.shadowMapTarget >= 4096) "4K 16-Tap Shadows" else "2K 16-Tap Shadows"
                                    val codecTag = if (isHevcTarget) "H.265 HEVC VBR" else "H.264 High VBR"
                                    val specLine = if (state.format == ExportFormat.MP4) {
                                        "${targetW}×${targetH} (${aspectRatioPreset.shortLabel} $internalTag) • $codecTag ${estMbps}Mbps • 4× MSAA + Lanczos-2 + CAS • $shadowTag"
                                    } else {
                                        "${targetW}×${targetH} (${aspectRatioPreset.shortLabel} $internalTag) • ${state.imageCodec.label} ZIP • 4× MSAA + Lanczos-2 + CAS • $shadowTag"
                                    }
                                    Text(
                                        text = specLine,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "section_mesh_format_info") {
                            val formatDesc = when (state.format) {
                                ExportFormat.GLB -> "glTF 2.0 Binary (.glb) — Industry-standard 3D studio & game-engine interchange with posed meshes, normals, UVs & PBR materials."
                                ExportFormat.OBJ -> "Wavefront OBJ (.obj + companion .mtl) — Universal desktop 3D & sculpting mesh format with posed geometry & material library."
                                ExportFormat.FBX -> "FBX 7.4 ASCII (.fbx) — Universal desktop 3D & real-time engine import preserving posed meshes, normals, UVs & material colors."
                                ExportFormat.STL -> "Binary STL (.stl) — Solid watertight triangle mesh ideal for 3D printing slicers and CAD workflows."
                                ExportFormat.PLY -> "Stanford PLY (.ply) — High-precision vertex-colored 3D mesh with full per-vertex RGB skin & costume colors."
                                ExportFormat.DAE -> "Collada XML (.dae) — Open-standard 3D studio & game-engine interchange with geometry, normals & UVs."
                                ExportFormat.MP4, ExportFormat.IMAGE_SEQUENCE -> ""
                            }
                            ExportSectionCard(borderColor = cardBorderColor) {
                                Text(
                                    text = formatDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    if (state.isExporting) {
                        item(key = "section_progress") {
                            ExportSectionCard(borderColor = StudioCyan.copy(alpha = 0.55f)) {
                                val displayTotal = state.totalExportFrames.coerceAtLeast(frameCount)
                                val progressLine = VideoExporter.formatExportProgressLine(
                                    currentFrame = state.currentExportFrame,
                                    totalFrames = displayTotal,
                                    fraction = state.progress,
                                    etaSeconds = state.etaSeconds
                                )
                                LinearProgressIndicator(
                                    progress = { state.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .testTag("export_streaming_progress_bar"),
                                    color = StudioCyan,
                                    trackColor = HairlineBorder
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = progressLine,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = StudioCyan,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("export_streaming_progress_text")
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    OutlinedButton(
                                        onClick = onCancelExport,
                                        border = BorderStroke(1.dp, DangerRed),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .heightIn(min = 36.dp)
                                            .testTag("export_inline_cancel_button")
                                    ) {
                                        Text("Cancel", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                                    }
                                }
                            }
                        }
                    }

                    state.errorMessage?.let { err ->
                        item(key = "section_error") {
                            Surface(
                                color = DangerRed.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DangerRed,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    if (state.completedUri != null && state.completedFileName != null) {
                        item(key = "section_completed") {
                            Surface(
                                color = SuccessGreen.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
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
                                            runCatching {
                                                context.startActivity(Intent.createChooser(share, "Share 3D Export"))
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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

                    item(key = "bottom_spacer") {
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportSectionCard(
    borderColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit
) {
    Surface(
        color = PanelNearBlack,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SmallStepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.heightIn(min = 36.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextPrimary)
    }
}
