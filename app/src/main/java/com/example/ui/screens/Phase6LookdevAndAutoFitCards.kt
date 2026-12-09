package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.MaterialData
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.ToneMapMode
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

/**
 * World 3D Tab card: Procedural Physical HDRI Sky Dome + Real-Time IBL Reflections
 * + AgX / ACES / Neutral Filmic Tone Mapping + 1-Click Studio Lookdev Setup.
 */
@Composable
fun Phase6ProceduralHdriCard(
    skyConfig: SkyEnvironmentConfig,
    onUpdateProceduralHdri: (ProceduralHdriConfig) -> Unit,
    onApplyStudioLookdev: (ProceduralHdriPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val hdri = skyConfig.proceduralHdri
    val gsActive = skyConfig.greenScreenEnabled

    StudioControlCard(
        title = "Physical HDRI & Filmic ToneMap",
        accentColor = StudioCyan,
        modifier = modifier.testTag("phase6_hdri_card")
    ) {
        if (gsActive) {
            Text(
                text = "Bypassed automatically while #00FF00 Green Screen is active.",
                style = MaterialTheme.typography.labelSmall,
                color = SuccessGreen
            )
        } else {
            Text(
                text = "Rayleigh + Mie + Ozone sky dome & glossy IBL reflections",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            StudioFilterChip(
                label = if (hdri.enabled) "HDRI: ON" else "HDRI: OFF",
                selected = hdri.enabled && !gsActive,
                onClick = { onUpdateProceduralHdri(hdri.copy(enabled = !hdri.enabled)) },
                accentColor = StudioCyan,
                modifier = Modifier.weight(1f).height(30.dp).testTag("phase6_hdri_toggle_chip")
            )
            ToneMapMode.entries.forEach { mode ->
                StudioFilterChip(
                    label = mode.displayName,
                    selected = hdri.tonemap == mode,
                    onClick = { onUpdateProceduralHdri(hdri.copy(tonemap = mode)) },
                    accentColor = KeyframeAmber,
                    modifier = Modifier.weight(1f).height(30.dp).testTag("phase6_tonemap_${mode.name.lowercase()}_chip")
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ProceduralHdriPreset.entries) { preset ->
                StudioFilterChip(
                    label = preset.displayName,
                    selected = hdri.enabled && hdri.preset == preset,
                    onClick = {
                        onUpdateProceduralHdri(
                            ProceduralHdriConfig.fromPreset(preset, tonemap = hdri.tonemap)
                        )
                    },
                    accentColor = StudioCyan,
                    modifier = Modifier.height(30.dp).testTag("phase6_hdri_preset_${preset.name.lowercase()}")
                )
            }
        }

        StudioProSlider(
            label = "HDRI Sun Elev",
            value = hdri.sunElevationDeg,
            valueRange = 2f..88f,
            onValueChange = { onUpdateProceduralHdri(hdri.copy(enabled = true, sunElevationDeg = it)) },
            defaultValue = hdri.preset.defaultElevationDeg,
            valueText = "${hdri.sunElevationDeg.toInt()} deg",
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase6_hdri_elevation_slider")
        )
        StudioProSlider(
            label = "Turbidity (Haze)",
            value = hdri.turbidity,
            valueRange = 1f..10f,
            onValueChange = { onUpdateProceduralHdri(hdri.copy(enabled = true, turbidity = it)) },
            defaultValue = hdri.preset.defaultTurbidity,
            valueText = String.format(Locale.US, "%.1f", hdri.turbidity),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase6_hdri_turbidity_slider")
        )
        StudioProSlider(
            label = "Ozone Tint",
            value = hdri.ozone,
            valueRange = 0f..3f,
            onValueChange = { onUpdateProceduralHdri(hdri.copy(enabled = true, ozone = it)) },
            defaultValue = hdri.preset.defaultOzone,
            valueText = String.format(Locale.US, "%.2f", hdri.ozone),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase6_hdri_ozone_slider")
        )
        StudioProSlider(
            label = "HDRI Exposure",
            value = hdri.exposure,
            valueRange = 0.25f..3.0f,
            onValueChange = { onUpdateProceduralHdri(hdri.copy(enabled = true, exposure = it)) },
            defaultValue = 1.0f,
            valueText = String.format(Locale.US, "%.2f EV", hdri.exposure),
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase6_hdri_exposure_slider")
        )

        Button(
            onClick = { onApplyStudioLookdev(hdri.preset) },
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth().height(38.dp).testTag("phase6_apply_lookdev_button")
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Apply 1-Click Studio Lookdev", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        }
    }
}

/**
 * Material Tab card: 13 Seamless World-Space Triplanar Procedural PBR Textures (zero UV seams).
 */
@Composable
fun Phase6ProceduralPbrCard(
    material: MaterialData,
    onUpdateMaterial: (MaterialData) -> Unit,
    onOpenMaterialVault: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    StudioControlCard(
        title = "Procedural PBR Textures (64+ Vault)",
        accentColor = StudioCyan,
        modifier = modifier.testTag("phase6_procedural_pbr_card")
    ) {
        Text(
            text = material.vaultMaterialId?.let { "Active Vault Preset: $it • Seamless triplanar PBR" }
                ?: "Seamless world-space triplanar albedo, roughness, metallic & bump",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        if (onOpenMaterialVault != null) {
            Button(
                onClick = onOpenMaterialVault,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .testTag("phase6_open_material_vault_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Browse 64+ Studio Material Vault", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ProceduralPbrType.entries) { pbr ->
                StudioFilterChip(
                    label = pbr.displayName,
                    selected = material.proceduralPbrType == pbr,
                    onClick = {
                        onUpdateMaterial(
                            material.copy(
                                proceduralPbrType = pbr,
                                proceduralPbrScale = if (pbr == ProceduralPbrType.NONE) material.proceduralPbrScale else pbr.defaultScale,
                                proceduralBumpStrength = if (pbr == ProceduralPbrType.NONE) material.proceduralBumpStrength else pbr.defaultBump
                            )
                        )
                    },
                    accentColor = StudioCyan,
                    modifier = Modifier.height(30.dp).testTag("phase6_pbr_${pbr.name.lowercase()}")
                )
            }
        }
        if (material.proceduralPbrType != ProceduralPbrType.NONE) {
            StudioProSlider(
                label = "Pattern Scale",
                value = material.proceduralPbrScale,
                valueRange = 0.2f..10f,
                onValueChange = { onUpdateMaterial(material.copy(proceduralPbrScale = it)) },
                defaultValue = material.proceduralPbrType.defaultScale,
                valueText = String.format(Locale.US, "%.2fx", material.proceduralPbrScale),
                accentColor = StudioCyan,
                modifier = Modifier.testTag("phase6_pbr_scale_slider")
            )
            StudioProSlider(
                label = "Surface Bump",
                value = material.proceduralBumpStrength,
                valueRange = 0f..1.5f,
                onValueChange = { onUpdateMaterial(material.copy(proceduralBumpStrength = it)) },
                defaultValue = material.proceduralPbrType.defaultBump,
                valueText = "${(material.proceduralBumpStrength * 100f).toInt()}%",
                accentColor = KeyframeAmber,
                modifier = Modifier.testTag("phase6_pbr_bump_slider")
            )
            StudioProSlider(
                label = "Edge Wear / Dirt",
                value = material.proceduralWear,
                valueRange = 0f..1f,
                onValueChange = { onUpdateMaterial(material.copy(proceduralWear = it)) },
                defaultValue = 0.15f,
                valueText = "${(material.proceduralWear * 100f).toInt()}%",
                accentColor = KeyframeAmber,
                modifier = Modifier.testTag("phase6_pbr_wear_slider")
            )
        }
    }
}

/**
 * Material Tab card: Advanced Skin SSS (Wrap Diffuse + Translucency), Dual-Lobe Clearcoat & Cavity AO.
 */
@Composable
fun Phase6AdvancedSkinCoatCard(
    material: MaterialData,
    onUpdateMaterial: (MaterialData) -> Unit,
    modifier: Modifier = Modifier
) {
    StudioControlCard(
        title = "Advanced Skin SSS & Clearcoat",
        accentColor = KeyframeAmber,
        modifier = modifier.testTag("phase6_skin_coat_card")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            StudioFilterChip(
                label = "Human Skin",
                selected = material.subsurface >= 0.35f && material.clearcoat <= 0.15f,
                onClick = {
                    onUpdateMaterial(
                        material.copy(
                            subsurface = 0.48f,
                            sssColor = 0xFFFF6B4AL,
                            clearcoat = 0.08f,
                            clearcoatRoughness = 0.28f,
                            aoStrength = 0.40f,
                            proceduralPbrType = ProceduralPbrType.SKIN_MICRO_PORES,
                            proceduralPbrScale = 2.6f,
                            proceduralBumpStrength = 0.22f
                        )
                    )
                },
                accentColor = KeyframeAmber,
                modifier = Modifier.weight(1f).height(28.dp).testTag("phase6_preset_human_skin")
            )
            StudioFilterChip(
                label = "Gloss Paint",
                selected = material.clearcoat >= 0.75f && material.metallic <= 0.5f,
                onClick = {
                    onUpdateMaterial(
                        material.copy(
                            subsurface = 0f,
                            metallic = 0.25f,
                            roughness = 0.28f,
                            clearcoat = 0.92f,
                            clearcoatRoughness = 0.06f,
                            aoStrength = 0.35f
                        )
                    )
                },
                accentColor = StudioCyan,
                modifier = Modifier.weight(1f).height(28.dp).testTag("phase6_preset_gloss_paint")
            )
            StudioFilterChip(
                label = "Wet Metal",
                selected = material.clearcoat >= 0.65f && material.metallic >= 0.7f,
                onClick = {
                    onUpdateMaterial(
                        material.copy(
                            subsurface = 0f,
                            metallic = 0.90f,
                            roughness = 0.24f,
                            clearcoat = 0.80f,
                            clearcoatRoughness = 0.05f,
                            aoStrength = 0.45f
                        )
                    )
                },
                accentColor = StudioCyan,
                modifier = Modifier.weight(1f).height(28.dp).testTag("phase6_preset_wet_metal")
            )
        }
        StudioProSlider(
            label = "SSS Translucency",
            value = material.subsurface,
            valueRange = 0f..1f,
            onValueChange = { onUpdateMaterial(material.copy(subsurface = it)) },
            defaultValue = 0f,
            valueText = "${(material.subsurface * 100f).toInt()}%",
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase6_sss_slider")
        )
        StudioProSlider(
            label = "Clearcoat Gloss",
            value = material.clearcoat,
            valueRange = 0f..1f,
            onValueChange = { onUpdateMaterial(material.copy(clearcoat = it)) },
            defaultValue = 0f,
            valueText = "${(material.clearcoat * 100f).toInt()}%",
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase6_clearcoat_slider")
        )
        StudioProSlider(
            label = "Coat Roughness",
            value = material.clearcoatRoughness,
            valueRange = 0.03f..0.85f,
            onValueChange = { onUpdateMaterial(material.copy(clearcoatRoughness = it)) },
            defaultValue = 0.10f,
            valueText = String.format(Locale.US, "%.2f", material.clearcoatRoughness),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase6_coat_roughness_slider")
        )
        StudioProSlider(
            label = "Cavity / Contact AO",
            value = material.aoStrength,
            valueRange = 0f..1f,
            onValueChange = { onUpdateMaterial(material.copy(aoStrength = it)) },
            defaultValue = 0.35f,
            valueText = "${(material.aoStrength * 100f).toInt()}%",
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase6_ao_slider")
        )
    }
}

/**
 * Model Tab card: 1-Click Smart 4-Step Auto-Fit (Real-World Scale + Ground/Terrain Snap
 * + Non-Overlap Spiral Clearance >=0.5m + Triplanar PBR Texel Calibration).
 */
@Composable
fun Phase6SmartAutoFitCard(
    node: SceneNode?,
    onAutoFitNode: (category: AutoFitCategory, avoidOverlap: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (node == null) return
    var selectedCategory by remember(node.id) { mutableStateOf(AutoFitCategory.AUTO) }
    var avoidOverlap by remember(node.id) { mutableStateOf(true) }

    StudioControlCard(
        title = "1-Click Smart Auto-Fit",
        accentColor = SuccessGreen,
        modifier = modifier.testTag("phase6_autofit_card")
    ) {
        Text(
            text = "Real-world scale, flush ground snap, >=0.5m clearance & PBR texel fit",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AutoFitCategory.entries) { cat ->
                StudioFilterChip(
                    label = cat.displayName,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    accentColor = SuccessGreen,
                    modifier = Modifier.height(30.dp).testTag("phase6_autofit_cat_${cat.name.lowercase()}")
                )
            }
        }
        HorizontalDivider(color = HairlineBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            StudioFilterChip(
                label = if (avoidOverlap) "No Overlap: ON" else "No Overlap: OFF",
                selected = avoidOverlap,
                onClick = { avoidOverlap = !avoidOverlap },
                accentColor = StudioCyan,
                modifier = Modifier.weight(0.9f).height(36.dp).testTag("phase6_autofit_overlap_toggle")
            )
            Button(
                onClick = { onAutoFitNode(selectedCategory, avoidOverlap) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.weight(1.3f).height(36.dp).testTag("phase6_autofit_apply_button")
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Auto-Fit Asset", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }
    }
}
