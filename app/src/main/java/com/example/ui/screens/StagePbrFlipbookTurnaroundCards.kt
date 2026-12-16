package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.model.FlipbookLoopMode
import com.example.engine.model.MaterialData
import com.example.engine.model.TurnaroundPlaneConfig
import com.example.engine.model.TurnaroundPlaneSlot
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

data class StagePbrKitActions(
    val onExportUvPaintKit: (resolution: Int) -> Unit,
    val onImportPaintedUvSheet: () -> Unit,
    val onGeneratePbrFromAlbedo: (bumpStrength: Float, roughnessBias: Float) -> Unit,
    val onPickEmissiveMask: () -> Unit,
    val onClearEmissiveMask: () -> Unit,
    val onLoadTurnaroundPlane: (TurnaroundPlaneSlot) -> Unit,
    val onUpdateTurnaroundPlane: (TurnaroundPlaneSlot, (TurnaroundPlaneConfig) -> TurnaroundPlaneConfig) -> Unit,
    val onClearTurnaroundPlane: (TurnaroundPlaneSlot) -> Unit
)

@Composable
fun UvPaintKitBridgeSection(
    hasMeshTarget: Boolean,
    actions: StagePbrKitActions
) {
    var selectedRes by remember { mutableIntStateOf(1024) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GridView, contentDescription = "UV Paint Kit", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "UV-Guided Paint Kit Bridge",
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Export Color + White Edge Guide PNGs for 2D painting, then re-import in 1 tap.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(512, 1024, 2048).forEach { res ->
                    val active = selectedRes == res
                    OutlinedButton(
                        onClick = { selectedRes = res },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("uv_kit_res_${res}_btn"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (active) StudioCyan.copy(alpha = 0.16f) else Color.Transparent,
                            contentColor = if (active) StudioCyan else TextMuted
                        )
                    ) {
                        Text("${res}px", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }

            Button(
                onClick = { actions.onExportUvPaintKit(selectedRes) },
                enabled = hasMeshTarget,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("export_uv_paint_kit_btn"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White)
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = "Export UV Paint Kit", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Export UV Paint Kit (2 PNGs)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = actions.onImportPaintedUvSheet,
                enabled = hasMeshTarget,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("import_painted_uv_sheet_btn"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "Import Painted UV Sheet", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import Painted UV Sheet", color = StudioCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun AutoPbrFlipbookCutoutCard(
    material: MaterialData,
    onUpdateMaterial: (MaterialData) -> Unit,
    actions: StagePbrKitActions
) {
    var bumpStrength by remember(material.normalStrength) {
        mutableFloatStateOf(material.normalStrength.coerceIn(0.1f, 3.0f))
    }
    var roughnessBias by remember(material.roughness) {
        mutableFloatStateOf(material.roughness.coerceIn(0.0f, 1.0f))
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Section A: 1-Tap C++17 + ARM NEON Color-to-PBR Generator
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = "Auto PBR Generator", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "1-Tap Color-to-PBR Generator",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Auto-derives Height, Scharr Normal & Cavity Roughness from Albedo",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            StudioProSlider(
                label = "Bump Strength",
                value = bumpStrength,
                onValueChange = { bumpStrength = it },
                valueRange = 0.1f..3.0f,
                defaultValue = 1.2f,
                valueText = String.format(java.util.Locale.US, "%.2fx", bumpStrength),
                modifier = Modifier.testTag("pbr_bump_strength_slider")
            )

            StudioProSlider(
                label = "Roughness Bias",
                value = roughnessBias,
                onValueChange = { roughnessBias = it },
                valueRange = 0.0f..1.0f,
                defaultValue = 0.5f,
                valueText = "${(roughnessBias * 100f).toInt()}%",
                modifier = Modifier.testTag("pbr_roughness_bias_slider")
            )

            Button(
                onClick = { actions.onGeneratePbrFromAlbedo(bumpStrength, roughnessBias) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("auto_generate_pbr_btn"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = "Auto-Generate PBR", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Auto-Generate PBR (Height + Normal + Roughness)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            // Section B: Emissive Glow-Mask Skins
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Flare, contentDescription = "Emissive Glow Mask", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Emissive Glow Mask & Flipbook Sheet",
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = actions.onPickEmissiveMask,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("pick_emissive_mask_btn"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = "Pick Emissive Mask", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (material.emissiveMaskPath.isNullOrBlank()) "Pick Glow Mask" else "Change Glow Mask",
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!material.emissiveMaskPath.isNullOrBlank()) {
                    IconButton(
                        onClick = actions.onClearEmissiveMask,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clear_emissive_mask_btn")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear Glow Mask", tint = TextMuted)
                    }
                }
            }

            StudioProSlider(
                label = "Glow Intensity",
                value = material.emissiveIntensity.coerceIn(0f, 5f),
                onValueChange = { onUpdateMaterial(material.copy(emissiveIntensity = it)) },
                valueRange = 0f..5f,
                defaultValue = 0f,
                valueText = String.format(java.util.Locale.US, "%.2f", material.emissiveIntensity.coerceIn(0f, 5f)),
                modifier = Modifier.testTag("emissive_glow_intensity_slider")
            )

            // Flipbook Grid Presets (1x1 Off, 1x4 Face Blink, 2x2 Comic, 4x4 Lava/Electric)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(
                    Triple("Off", 1, 1),
                    Triple("1x4", 1, 4),
                    Triple("2x2", 2, 2),
                    Triple("4x4", 4, 4)
                ).forEach { (label, r, c) ->
                    val active = material.flipbookRows == r && material.flipbookCols == c
                    OutlinedButton(
                        onClick = { onUpdateMaterial(material.copy(flipbookRows = r, flipbookCols = c)) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("flipbook_grid_${r}x${c}_btn"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (active) StudioCyan.copy(alpha = 0.16f) else Color.Transparent,
                            contentColor = if (active) StudioCyan else TextMuted
                        )
                    ) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }

            if (material.hasFlipbookAnimation) {
                StudioProSlider(
                    label = "Flipbook FPS",
                    value = material.flipbookFps.coerceIn(1f, 60f),
                    onValueChange = { onUpdateMaterial(material.copy(flipbookFps = it)) },
                    valueRange = 1f..60f,
                    defaultValue = 12f,
                    valueText = "${material.flipbookFps.coerceIn(1f, 60f).toInt()} fps",
                    modifier = Modifier.testTag("flipbook_fps_slider")
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FlipbookLoopMode.entries.forEach { mode ->
                        val active = material.flipbookLoopMode == mode
                        OutlinedButton(
                            onClick = { onUpdateMaterial(material.copy(flipbookLoopMode = mode)) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("flipbook_mode_${mode.name.lowercase()}_btn"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (active) ElectricIndigo else HairlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (active) ElectricIndigo.copy(alpha = 0.18f) else Color.Transparent,
                                contentColor = if (active) Color.White else TextMuted
                            )
                        ) {
                            Text(mode.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Section C: Hard Alpha-Cutout Foliage/Cloud Cards & Double-Sided Toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Alpha Cutout (Foliage / Clouds)", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("Hard shader discard for crisp leaves & billboards", color = TextMuted, fontSize = 10.sp)
                }
                Switch(
                    checked = material.alphaCutoutEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateMaterial(
                            material.copy(
                                alphaCutoutEnabled = enabled,
                                doubleSided = if (enabled) true else material.doubleSided
                            )
                        )
                    },
                    modifier = Modifier.testTag("alpha_cutout_switch")
                )
            }

            if (material.alphaCutoutEnabled) {
                StudioProSlider(
                    label = "Alpha Cutoff",
                    value = material.alphaCutoff.coerceIn(0.05f, 0.95f),
                    onValueChange = { onUpdateMaterial(material.copy(alphaCutoff = it)) },
                    valueRange = 0.05f..0.95f,
                    defaultValue = 0.5f,
                    valueText = String.format(java.util.Locale.US, "%.2f", material.alphaCutoff.coerceIn(0.05f, 0.95f)),
                    modifier = Modifier.testTag("alpha_cutoff_slider")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Double-Sided Mesh", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("Disable backface culling for thin cloth & cards", color = TextMuted, fontSize = 10.sp)
                }
                Switch(
                    checked = material.doubleSided,
                    onCheckedChange = { onUpdateMaterial(material.copy(doubleSided = it)) },
                    modifier = Modifier.testTag("double_sided_switch")
                )
            }
        }
    }
}

@Composable
fun TurnaroundReferencePlanesSection(
    planes: List<TurnaroundPlaneConfig>,
    actions: StagePbrKitActions
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Layers, contentDescription = "Turnaround Planes", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Orthographic Turnaround Planes",
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Front / Side / Back / Top model sheets (auto-hidden in MP4 & PNG exports)",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            TurnaroundPlaneSlot.entries.forEach { slot ->
                val cfg = planes.firstOrNull { it.slot == slot }
                val hasImage = !cfg?.imagePath.isNullOrBlank()
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, if (hasImage) StudioCyan.copy(alpha = 0.4f) else HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                slot.label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(48.dp)
                            )
                            OutlinedButton(
                                onClick = { actions.onLoadTurnaroundPlane(slot) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("turnaround_pick_${slot.name.lowercase()}_btn"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = "Load ${slot.label} sheet", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (hasImage) "Replace Sheet" else "Load Sheet", fontSize = 11.sp)
                            }
                            if (cfg != null && hasImage) {
                                IconButton(
                                    onClick = {
                                        actions.onUpdateTurnaroundPlane(slot) { it.copy(visible = !it.visible) }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("turnaround_vis_${slot.name.lowercase()}_btn")
                                ) {
                                    Icon(
                                        if (cfg.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                        contentDescription = "Toggle ${slot.label} visibility",
                                        tint = if (cfg.visible) StudioCyan else TextMuted
                                    )
                                }
                                IconButton(
                                    onClick = { actions.onClearTurnaroundPlane(slot) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("turnaround_clear_${slot.name.lowercase()}_btn")
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear ${slot.label} sheet", tint = TextMuted)
                                }
                            }
                        }

                        if (cfg != null && hasImage) {
                            StudioProSlider(
                                label = "Opacity",
                                value = cfg.opacity.coerceIn(0.1f, 1.0f),
                                onValueChange = { v -> actions.onUpdateTurnaroundPlane(slot) { it.copy(opacity = v) } },
                                valueRange = 0.1f..1.0f,
                                defaultValue = 0.55f,
                                valueText = "${(cfg.opacity.coerceIn(0.1f, 1.0f) * 100f).toInt()}%",
                                modifier = Modifier.testTag("turnaround_opacity_${slot.name.lowercase()}_slider")
                            )
                            StudioProSlider(
                                label = "Scale",
                                value = cfg.scale.coerceIn(0.5f, 8.0f),
                                onValueChange = { v -> actions.onUpdateTurnaroundPlane(slot) { it.copy(scale = v) } },
                                valueRange = 0.5f..8.0f,
                                defaultValue = 2.4f,
                                valueText = String.format(java.util.Locale.US, "%.1fm", cfg.scale.coerceIn(0.5f, 8.0f)),
                                modifier = Modifier.testTag("turnaround_scale_${slot.name.lowercase()}_slider")
                            )
                        }
                    }
                }
            }
        }
    }
}
