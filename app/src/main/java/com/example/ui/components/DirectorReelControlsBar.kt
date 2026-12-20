package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PanelStyle
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.RealismPassConfig
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Zero-blur Material 3 Social Reel Director & Pro Realism controls bar.
 * - 1-Tap Social Reel aspect presets (`9:16 Reels`, `16:9 YouTube`, `1:1 Square`, `4:5 Portrait`, `21:9 Cinema`)
 * - Live Camera PiP toggle + corner cycle
 * - Pro Realism toggles (`SSAO` + `StudioProSlider` strength, `Soft PCF`, `Glass/Water Fresnel`)
 * - Timeline Visual Camera Cut Track visibility toggle
 *
 * Uses solid opaque surfaces, StudioProSlider controls, and 48.dp+ touch targets on every interactive control.
 */
@Composable
fun DirectorReelControlsBar(
    aspectRatioPreset: AspectRatioPreset,
    realismPass: RealismPassConfig,
    cameraPipEnabled: Boolean,
    cameraPipCorner: CameraPipCorner,
    showCameraCutTrack: Boolean,
    panelStyle: PanelStyle,
    onSelectAspectPreset: (AspectRatioPreset) -> Unit,
    onToggleCameraPip: () -> Unit,
    onCyclePipCorner: () -> Unit,
    onToggleCameraCutTrack: () -> Unit,
    onToggleSsao: () -> Unit,
    onSsaoStrengthChange: (Float) -> Unit,
    onToggleSoftShadows: () -> Unit,
    onToggleGlassRefraction: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(14.dp),
        accentBorderColor = StudioCyan.copy(alpha = 0.45f),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .testTag("director_reel_controls_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieFilter,
                        contentDescription = "Social Reel Director",
                        tint = StudioCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Director • Social Reels & Realism",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("director_bar_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Director Controls",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 1-Tap Social Reel Aspect Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val presets = remember {
                    listOf(
                        AspectRatioPreset.RATIO_9_16 to "9:16 Reels",
                        AspectRatioPreset.RATIO_16_9 to "16:9 YouTube",
                        AspectRatioPreset.RATIO_1_1 to "1:1 Square",
                        AspectRatioPreset.RATIO_4_5 to "4:5 Portrait",
                        AspectRatioPreset.RATIO_21_9 to "21:9 Cinema"
                    )
                }
                presets.forEach { (preset, chipLabel) ->
                    val selected = aspectRatioPreset == preset
                    DirectorToggleChip(
                        label = chipLabel,
                        icon = Icons.Rounded.Crop,
                        active = selected,
                        accent = if (preset == AspectRatioPreset.RATIO_9_16) KeyframeAmber else StudioCyan,
                        onClick = { onSelectAspectPreset(preset) },
                        testTag = "director_aspect_${preset.name.lowercase()}"
                    )
                }
            }

            // Live Camera PiP & Timeline Cut Track row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DirectorToggleChip(
                    label = if (cameraPipEnabled) "PiP On" else "Camera PiP",
                    icon = Icons.Rounded.PictureInPictureAlt,
                    active = cameraPipEnabled,
                    accent = ElectricIndigo,
                    onClick = onToggleCameraPip,
                    testTag = "director_pip_toggle"
                )
                if (cameraPipEnabled) {
                    DirectorToggleChip(
                        label = cameraPipCorner.label,
                        icon = Icons.Rounded.SwapHoriz,
                        active = true,
                        accent = StudioCyan,
                        onClick = onCyclePipCorner,
                        testTag = "director_pip_corner_button"
                    )
                }
                DirectorToggleChip(
                    label = "Cut Track",
                    icon = Icons.Rounded.Videocam,
                    active = showCameraCutTrack,
                    accent = KeyframeAmber,
                    onClick = onToggleCameraCutTrack,
                    testTag = "director_cut_track_toggle"
                )
            }

            // Pro Realism toggles (SSAO, Soft PCF, Glass/Water Fresnel)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DirectorToggleChip(
                    label = "SSAO",
                    icon = Icons.Rounded.AutoAwesome,
                    active = realismPass.ssaoEnabled,
                    accent = StudioSliderAccents.WorldLandscape,
                    onClick = onToggleSsao,
                    testTag = "director_ssao_toggle"
                )
                DirectorToggleChip(
                    label = "Soft PCF",
                    icon = Icons.Rounded.WbSunny,
                    active = realismPass.softShadows,
                    accent = StudioSliderAccents.LightingRig,
                    onClick = onToggleSoftShadows,
                    testTag = "director_soft_shadows_toggle"
                )
                DirectorToggleChip(
                    label = "Glass/Water",
                    icon = Icons.Rounded.WaterDrop,
                    active = realismPass.glassRefractionEnabled,
                    accent = StudioSliderAccents.MaterialVfx,
                    onClick = onToggleGlassRefraction,
                    testTag = "director_glass_refraction_toggle"
                )
            }

            if (realismPass.ssaoEnabled) {
                StudioProSlider(
                    label = "SSAO",
                    value = realismPass.ssaoStrength,
                    valueRange = 0f..1f,
                    defaultValue = 0.45f,
                    accentColor = StudioSliderAccents.WorldLandscape,
                    onValueChange = onSsaoStrengthChange,
                    modifier = Modifier.testTag("director_ssao_strength_slider")
                )
            }
        }
    }
}

@Composable
private fun DirectorToggleChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) accent.copy(alpha = 0.22f) else SurfaceElevated,
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.82f) else HairlineBorder),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) accent else TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Compact horizontal Timeline Visual Camera Cut Track.
 * Renders every [CameraCutMarker] as a color-coded tappable chip; tapping jumps the playhead directly to that cut frame.
 */
@Composable
fun VisualCameraCutTrack(
    cameraCuts: List<CameraCutMarker>,
    currentFrame: Float,
    fps: Int,
    onJumpToCut: (CameraCutMarker) -> Unit,
    modifier: Modifier = Modifier
) {
    if (cameraCuts.isEmpty()) return
    val sortedCuts = remember(cameraCuts) { cameraCuts.sortedBy { it.frame } }
    val palette = remember {
        listOf(
            Color(0xFF38BDF8),
            Color(0xFFF59E0B),
            Color(0xFFA78BFA),
            Color(0xFF34D399),
            Color(0xFFF472B6)
        )
    }
    val activeCutIndex = remember(sortedCuts, currentFrame) {
        var idx = 0
        for (i in sortedCuts.indices) {
            if (sortedCuts[i].frame <= currentFrame + 0.01f) idx = i
        }
        idx
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.28f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("timeline_camera_cut_track"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(end = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CameraAlt,
                contentDescription = "Camera Cuts Track",
                tint = KeyframeAmber,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "CUTS",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = KeyframeAmber
            )
        }
        sortedCuts.forEachIndexed { idx, cut ->
            val chipColor = palette[idx % palette.size]
            val isActive = idx == activeCutIndex
            val safeFps = fps.coerceAtLeast(1)
            val sec = cut.frame.toFloat() / safeFps.toFloat()
            val chipLabel = cut.label.ifBlank { "Cut ${idx + 1}" }
            val timeTag = "${"%.1f".format(sec)}s"
            Surface(
                onClick = { onJumpToCut(cut) },
                shape = RoundedCornerShape(8.dp),
                color = if (isActive) chipColor.copy(alpha = 0.28f) else chipColor.copy(alpha = 0.12f),
                border = BorderStroke(if (isActive) 1.5.dp else 1.dp, chipColor.copy(alpha = if (isActive) 0.95f else 0.55f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .testTag("camera_cut_chip_$idx")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$chipLabel • F${cut.frame} ($timeTag)",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isActive) TextPrimary else chipColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
