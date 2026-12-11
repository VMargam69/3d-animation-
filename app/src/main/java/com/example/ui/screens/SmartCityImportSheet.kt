package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.io.LargeScenePreImportInfo
import com.example.engine.io.SmartCityImportPreset
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Smart City Mode Pre-Import Guard Sheet shown automatically when importing large 50–500 MB
 * `.glb` / `.obj` environments. Uses POSIX `mmap()` inspection telemetry, FNV-1a64 texture
 * deduplication toggle, and 80m Distance-LOD / 400m Far-Culling controls via [StudioProSlider].
 */
@Composable
fun SmartCityImportSheet(
    info: LargeScenePreImportInfo,
    onConfirm: (preset: SmartCityImportPreset, lodDistanceM: Float, farCullDistanceM: Float, dedupTextures: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember(info.uri) { mutableStateOf(info.recommendedPreset) }
    var lodDistanceM by remember(info.uri) { mutableFloatStateOf(info.recommendedPreset.defaultLodDistanceM) }
    var farCullDistanceM by remember(info.uri) { mutableFloatStateOf(info.recommendedPreset.defaultFarCullDistanceM) }
    var dedupTextures by remember(info.uri) { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = PanelNearBlack,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .testTag("smart_city_import_guard_sheet")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = "Smart City Mode streaming guard",
                        tint = StudioCyan,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smart City Mode • Large Scene Guard",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "${info.fileName} • ${String.format(Locale.US, "%.1f", info.fileSizeMb)} MB (${info.format})",
                            style = MaterialTheme.typography.bodySmall,
                            color = KeyframeAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Telemetry badge strip
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TelemetryStatCell("Nodes", "${info.estimatedNodes}")
                        TelemetryStatCell("Est. Tris", "${(info.estimatedTriangles / 1000).coerceAtLeast(1)}K")
                        TelemetryStatCell("Textures", "${info.estimatedTextures}")
                        TelemetryStatCell("Reader", "mmap()")
                    }
                }

                // 3 Smart City Presets
                Text(
                    text = "Streaming Memory Preset",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmartCityImportPreset.entries.forEach { preset ->
                        val isSelected = selectedPreset == preset
                        Surface(
                            color = if (isSelected) StudioCyan.copy(alpha = 0.14f) else SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) StudioCyan else HairlineBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    selectedPreset = preset
                                    lodDistanceM = preset.defaultLodDistanceM
                                    farCullDistanceM = preset.defaultFarCullDistanceM
                                }
                                .testTag("smart_city_preset_${preset.name.lowercase(Locale.US)}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Layers,
                                    contentDescription = preset.label,
                                    tint = if (isSelected) StudioCyan else TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                    }
                }

                // Distance-LOD & Far-Culling Sliders (StudioProSlider only)
                StudioProSlider(
                    label = "Proxy LOD",
                    value = lodDistanceM,
                    valueRange = 20f..200f,
                    defaultValue = 80f,
                    unit = "m",
                    valueText = "${lodDistanceM.roundToInt()}m",
                    accentColor = StudioSliderAccents.WorldLandscape,
                    onValueChange = {
                        lodDistanceM = it
                        if (farCullDistanceM < it + 40f) farCullDistanceM = (it + 40f).coerceAtMost(800f)
                    },
                    modifier = Modifier.testTag("smart_city_lod_slider")
                )

                StudioProSlider(
                    label = "Far Cull",
                    value = farCullDistanceM,
                    valueRange = 100f..800f,
                    defaultValue = 400f,
                    unit = "m",
                    valueText = "${farCullDistanceM.roundToInt()}m",
                    accentColor = StudioSliderAccents.TransformCamera,
                    onValueChange = { farCullDistanceM = it.coerceAtLeast(lodDistanceM + 20f) },
                    modifier = Modifier.testTag("smart_city_far_cull_slider")
                )

                // FNV-1a64 Texture Dedup Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "FNV-1a64 Texture Deduplication",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Shares identical building/road textures in 1 VRAM slot",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = dedupTextures,
                        onCheckedChange = { dedupTextures = it },
                        modifier = Modifier.testTag("smart_city_dedup_switch")
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("smart_city_cancel_button")
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            onConfirm(selectedPreset, lodDistanceM, farCullDistanceM, dedupTextures)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCyan),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("smart_city_confirm_import_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = "Stream import large scene",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Stream Import", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryStatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}
