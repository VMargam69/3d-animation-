package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.SceneNode
import com.example.engine.model.SurfaceFoliageEngine
import com.example.engine.model.SurfaceScatterMode
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.ReferencePinMode
import java.util.Locale

/**
 * Phase 4B Universal Studio Cards:
 * 1. Real-World Scale Matcher (`1.75m`, `3m`, `6m`, `12m` presets + Height slider + Match Height).
 * 2. Surface Foliage & Hanging Vines on ANY 3D Mesh (`Top Moss`, `Side Vines`, `All`).
 * 3. Animated Water Lake Controls (`Wave Speed` & `Wave Height` sliders when `isWaterSurface`).
 * 4. Viewport Reference Image Pin (`Corner PiP` / `Full Ghost Overlay`, Opacity, Show/Hide, Clear).
 *
 * Uses strictly [StudioControlCard] and [StudioProSlider] for 60 FPS zero-blur UI.
 */
@Composable
fun Phase4BRealWorldScaleCard(
    node: SceneNode,
    onMatchRealHeight: (Float) -> Unit
) {
    val currentHeight = remember(node.id, node.transform.scale, node.mesh?.version) {
        SurfaceFoliageEngine.measureWorldHeightMeters(node)
    }
    var targetMeters by remember(node.id) {
        mutableFloatStateOf(currentHeight.takeIf { it > 0.05f }?.coerceIn(0.2f, 25f) ?: 1.75f)
    }
    val presets = listOf(1.75f to "1.75m", 3.0f to "3m", 6.0f to "6m", 12.0f to "12m")

    StudioControlCard(
        title = "Real-World Scale",
        accentColor = StudioSliderAccents.TransformCamera,
        modifier = Modifier.testTag("phase4b_real_scale_card")
    ) {
        Text(
            text = String.format(Locale.US, "Current height: %.2f m", currentHeight),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(presets, key = { it.second }) { (meters, label) ->
                StudioFilterChip(
                    label = label,
                    selected = kotlin.math.abs(targetMeters - meters) < 0.06f,
                    onClick = {
                        targetMeters = meters
                        onMatchRealHeight(meters)
                    },
                    accentColor = StudioSliderAccents.TransformCamera,
                    modifier = Modifier.testTag("phase4b_height_preset_${label.replace(".", "_")}")
                )
            }
        }
        StudioProSlider(
            label = "Target Height",
            value = targetMeters,
            valueRange = 0.2f..25f,
            onValueChange = { targetMeters = it },
            defaultValue = 1.75f,
            valueText = String.format(Locale.US, "%.2f m", targetMeters),
            accentColor = StudioSliderAccents.TransformCamera,
            modifier = Modifier.testTag("phase4b_target_height_slider")
        )
        Button(
            onClick = { onMatchRealHeight(targetMeters) },
            enabled = currentHeight > 1e-4f,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .testTag("phase4b_match_height_button"),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Icon(Icons.Rounded.Height, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Match Height", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun Phase4BSurfaceFoliageCard(
    node: SceneNode,
    allNodes: List<SceneNode>,
    onScatterOnMesh: (sourceNodeId: String, count: Int, mode: SurfaceScatterMode) -> Unit,
    onAddHangingVines: (count: Int) -> Unit
) {
    val propCandidates = remember(node.id, allNodes) {
        allNodes.filter {
            it.id != node.id &&
                it.mesh != null &&
                it.mesh.vertexCount > 0 &&
                !it.isWaterSurface &&
                it.landscapeConfig == null &&
                it.ambientParticles == null &&
                it.lightBeam == null
        }
    }
    var selectedMode by remember(node.id) { mutableStateOf(SurfaceScatterMode.TOP_MOSS) }
    var selectedSourceId by remember(node.id, propCandidates) {
        mutableStateOf(propCandidates.firstOrNull()?.id ?: "")
    }
    var count by remember(node.id) { mutableIntStateOf(36) }

    StudioControlCard(
        title = "Surface Foliage & Vines",
        accentColor = StudioSliderAccents.WorldLandscape,
        modifier = Modifier.testTag("phase4b_surface_foliage_card")
    ) {
        Text(
            text = "Grow linked moss/props on any 3D mesh or drape organic hanging vines.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SurfaceScatterMode.entries.forEach { mode ->
                StudioFilterChip(
                    label = mode.label,
                    selected = selectedMode == mode,
                    onClick = { selectedMode = mode },
                    accentColor = StudioSliderAccents.WorldLandscape,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phase4b_scatter_mode_${mode.name.lowercase()}")
                )
            }
        }
        if (propCandidates.isNotEmpty()) {
            Text("Source Prop", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(propCandidates, key = { it.id }) { prop ->
                    StudioFilterChip(
                        label = prop.name,
                        selected = selectedSourceId == prop.id,
                        onClick = { selectedSourceId = prop.id },
                        accentColor = StudioCyan,
                        modifier = Modifier.testTag("phase4b_source_prop_${prop.id}")
                    )
                }
            }
        } else {
            Text(
                text = "Add another 3D prop/bush/rock to the scene to scatter on this mesh.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        StudioProSlider(
            label = "Count",
            value = count.toFloat(),
            valueRange = 4f..250f,
            onValueChange = { count = it.toInt().coerceIn(4, SurfaceFoliageEngine.MAX_SURFACE_SCATTER) },
            defaultValue = 36f,
            valueText = "$count",
            accentColor = StudioSliderAccents.WorldLandscape,
            modifier = Modifier.testTag("phase4b_foliage_count_slider")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    val srcId = selectedSourceId.ifBlank { propCandidates.firstOrNull()?.id.orEmpty() }
                    if (srcId.isNotBlank()) {
                        onScatterOnMesh(srcId, count, selectedMode)
                    }
                },
                enabled = propCandidates.isNotEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("phase4b_scatter_on_mesh_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.Grass, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Scatter on Mesh", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            OutlinedButton(
                onClick = { onAddHangingVines(count.coerceAtMost(SurfaceFoliageEngine.MAX_HANGING_VINES)) },
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("phase4b_add_hanging_vines_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, StudioSliderAccents.WorldLandscape)
            ) {
                Icon(Icons.Rounded.Park, contentDescription = null, tint = StudioSliderAccents.WorldLandscape, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Hanging Vines", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
            }
        }
    }
}

@Composable
fun Phase4BWaterControlsCard(
    node: SceneNode,
    onUpdateWater: (waveSpeed: Float, waveHeight: Float) -> Unit
) {
    StudioControlCard(
        title = "Animated Water Lake",
        accentColor = StudioCyan,
        modifier = Modifier.testTag("phase4b_water_controls_card")
    ) {
        Text(
            text = "60 FPS dual-octave Gerstner ripples with Fresnel sky reflection & sun sparkle.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        StudioProSlider(
            label = "Wave Speed",
            value = node.waterWaveSpeed,
            valueRange = 0f..4.0f,
            onValueChange = { onUpdateWater(it, node.waterWaveHeight) },
            defaultValue = 1.0f,
            valueText = String.format(Locale.US, "%.2fx", node.waterWaveSpeed),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase4b_water_speed_slider")
        )
        StudioProSlider(
            label = "Wave Height",
            value = node.waterWaveHeight,
            valueRange = 0f..0.40f,
            onValueChange = { onUpdateWater(node.waterWaveSpeed, it) },
            defaultValue = 0.08f,
            valueText = String.format(Locale.US, "%.2fm", node.waterWaveHeight),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase4b_water_height_slider")
        )
    }
}

@Composable
fun Phase4BReferencePinCard(
    referenceImagePath: String?,
    referenceImageVisible: Boolean,
    referenceImageMode: ReferencePinMode,
    referenceImageOpacity: Float,
    onLoadReferenceImage: () -> Unit,
    onSetReferenceMode: (ReferencePinMode) -> Unit,
    onSetReferenceOpacity: (Float) -> Unit,
    onToggleReferenceVisible: () -> Unit,
    onClearReferenceImage: () -> Unit,
    turnaroundPlanes: List<com.example.engine.model.TurnaroundPlaneConfig> = emptyList(),
    stagePbrKitActions: StagePbrKitActions? = null
) {
    StudioControlCard(
        title = "Viewport Reference Image Pin",
        accentColor = KeyframeAmber,
        modifier = Modifier.testTag("phase4b_reference_pin_card")
    ) {
        Text(
            text = "Pin a concept art or pose guide inside the viewport only (never baked into MP4 export).",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Button(
            onClick = onLoadReferenceImage,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .testTag("phase4b_load_reference_button"),
            contentPadding = PaddingValues(horizontal = 10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Icon(Icons.Rounded.Image, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (referenceImagePath == null) "Load Reference Image" else "Change Reference Image",
                style = MaterialTheme.typography.labelMedium
            )
        }
        if (referenceImagePath != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReferencePinMode.entries.forEach { mode ->
                    StudioFilterChip(
                        label = mode.label,
                        selected = referenceImageMode == mode,
                        onClick = { onSetReferenceMode(mode) },
                        accentColor = KeyframeAmber,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("phase4b_ref_mode_${mode.name.lowercase()}")
                    )
                }
            }
            StudioProSlider(
                label = "Opacity",
                value = referenceImageOpacity,
                valueRange = 0f..1f,
                onValueChange = onSetReferenceOpacity,
                defaultValue = 0.55f,
                valueText = "${(referenceImageOpacity * 100f).toInt()}%",
                accentColor = KeyframeAmber,
                modifier = Modifier.testTag("phase4b_ref_opacity_slider")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleReferenceVisible,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("phase4b_ref_toggle_visible_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, StudioCyan)
                ) {
                    Icon(
                        imageVector = if (referenceImageVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = StudioCyan,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (referenceImageVisible) "Hide" else "Show",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary
                    )
                }
                OutlinedButton(
                    onClick = onClearReferenceImage,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("phase4b_ref_clear_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = null, tint = DangerRed, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                }
            }
        }
        if (stagePbrKitActions != null) {
            Spacer(Modifier.height(8.dp))
            TurnaroundReferencePlanesSection(
                planes = turnaroundPlanes,
                actions = stagePbrKitActions
            )
        }
    }
}
