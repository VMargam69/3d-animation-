package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LightBeamData
import com.example.engine.model.NodeType
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.SceneNode
import com.example.ui.components.ColorSwatchGrid
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * Contextual Phase 2 Studio Inspector cards built exclusively with zero-blur
 * [StudioControlCard] and [StudioProSlider] controls:
 * - Parametric Landscape & Auto-Biomes
 * - 3D Cloud Cluster
 * - Volumetric Light Beam (God Rays)
 * - GPU-Instanced Ambient Particles
 * - Deterministic Procedural Motion (Sway, Spin, Flicker)
 */
@Composable
fun Phase2NodeInspectorCards(
    node: SceneNode,
    allNodes: List<SceneNode> = emptyList(),
    onBeginUndo: () -> Unit,
    onUpdateLandscape: (LandscapeConfig) -> Unit,
    onPaintTerrainBiomes: (Float, Float, Float) -> Unit,
    onImportHeightmap: () -> Unit = {},
    onCarveTerrainPath: (width: Float, depth: Float, valleySmooth: Float, seed: Int) -> Unit = { _, _, _, _ -> },
    onScatterOnTerrain: (
        sourceNodeId: String,
        count: Int,
        minHeight: Float,
        maxHeight: Float,
        maxSlopeDeg: Float,
        alignToNormal: Boolean
    ) -> Unit = { _, _, _, _, _, _ -> },
    onUpdateCloudCluster: (CloudClusterConfig) -> Unit,
    onUpdateLightBeam: (LightBeamData) -> Unit,
    onUpdateAmbientParticles: (AmbientParticleData) -> Unit,
    onUpdateProceduralMotion: (ProceduralMotionConfig) -> Unit
) {
    node.landscapeConfig?.let { cfg ->
        LandscapeInspectorCard(
            nodeId = node.id,
            config = cfg,
            allNodes = allNodes,
            onUpdate = onUpdateLandscape,
            onPaintBiomes = onPaintTerrainBiomes,
            onImportHeightmap = onImportHeightmap,
            onCarveTerrainPath = onCarveTerrainPath,
            onScatterOnTerrain = onScatterOnTerrain
        )
    }

    node.cloudConfig?.let { cfg ->
        CloudClusterInspectorCard(
            config = cfg,
            onUpdate = onUpdateCloudCluster
        )
    }

    node.lightBeam?.let { beam ->
        LightBeamInspectorCard(
            beam = beam,
            onUpdate = onUpdateLightBeam
        )
    }

    node.ambientParticles?.let { particles ->
        AmbientParticlesInspectorCard(
            data = particles,
            onUpdate = onUpdateAmbientParticles
        )
    }

    ProceduralMotionInspectorCard(
        node = node,
        onBeginUndo = onBeginUndo,
        onUpdate = onUpdateProceduralMotion
    )
}

@Composable
private fun LandscapeInspectorCard(
    nodeId: String,
    config: LandscapeConfig,
    allNodes: List<SceneNode>,
    onUpdate: (LandscapeConfig) -> Unit,
    onPaintBiomes: (Float, Float, Float) -> Unit,
    onImportHeightmap: () -> Unit,
    onCarveTerrainPath: (width: Float, depth: Float, valleySmooth: Float, seed: Int) -> Unit,
    onScatterOnTerrain: (
        sourceNodeId: String,
        count: Int,
        minHeight: Float,
        maxHeight: Float,
        maxSlopeDeg: Float,
        alignToNormal: Boolean
    ) -> Unit
) {
    val accent = StudioSliderAccents.WorldLandscape
    var valleySmooth by remember(nodeId) { mutableFloatStateOf(config.valleySmooth.coerceIn(0f, 1f).let { if (it <= 0.001f) 0.45f else it }) }
    var pathWidth by remember(nodeId) { mutableFloatStateOf(config.pathWidth.coerceIn(0.4f, 12f)) }
    var pathDepth by remember(nodeId) { mutableFloatStateOf(config.pathDepth.coerceIn(0f, 6f).let { if (it <= 0.001f) 1.2f else it }) }
    var pathSeed by remember(nodeId) { mutableIntStateOf(config.pathSeed) }

    val scatterCandidates = remember(allNodes, nodeId) {
        allNodes.filter {
            it.id != nodeId &&
                it.nodeType == NodeType.MESH &&
                it.mesh != null &&
                it.landscapeConfig == null &&
                it.lightBeam == null &&
                it.ambientParticles == null
        }
    }
    var selectedSourceId by remember(nodeId, scatterCandidates) {
        mutableStateOf(scatterCandidates.firstOrNull()?.id ?: "")
    }
    var scatterCount by remember(nodeId) { mutableIntStateOf(40) }
    var scatterMaxSlope by remember(nodeId) { mutableFloatStateOf(28f) }
    var scatterMinHeight by remember(nodeId) { mutableFloatStateOf(0.05f) }
    var scatterMaxHeight by remember(nodeId) { mutableFloatStateOf(0.65f) }
    var scatterAlignSlope by remember(nodeId) { mutableStateOf(false) }

    StudioControlCard(
        title = "Parametric Landscape (${config.gridSize}x${config.gridSize})",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_landscape_card")
    ) {
        Text("Terrain Preset", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LandscapePreset.entries.forEach { preset ->
                StudioFilterChip(
                    label = preset.label,
                    selected = config.preset == preset,
                    onClick = { onUpdate(config.copy(preset = preset)) },
                    accentColor = accent
                )
            }
        }

        Text("Noise Profile", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LandscapeNoiseType.entries.forEach { noise ->
                StudioFilterChip(
                    label = noise.label,
                    selected = config.noiseType == noise,
                    onClick = { onUpdate(config.copy(noiseType = noise)) },
                    accentColor = accent
                )
            }
        }

        StudioProSlider(
            label = "Height",
            value = config.heightScale,
            valueRange = 1f..20f,
            onValueChange = { onUpdate(config.copy(heightScale = it)) },
            defaultValue = 6f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_height_slider")
        )
        StudioProSlider(
            label = "World Size",
            value = config.size,
            valueRange = 10f..60f,
            onValueChange = { onUpdate(config.copy(size = it)) },
            defaultValue = 24f,
            valueText = "${config.size.roundToInt()}m",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_size_slider")
        )
        StudioProSlider(
            label = "Sea Level",
            value = config.seaLevel,
            valueRange = 0f..5f,
            onValueChange = { onUpdate(config.copy(seaLevel = it)) },
            defaultValue = 0f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_sealevel_slider")
        )
        StudioProSlider(
            label = "Erosion",
            value = config.erosion,
            valueRange = 0f..1f,
            onValueChange = { onUpdate(config.copy(erosion = it)) },
            defaultValue = 0.35f,
            accentColor = accent,
            modifier = Modifier.testTag("landscape_erosion_slider")
        )
        StudioProSlider(
            label = "Snow Line",
            value = config.snowLine,
            valueRange = 0.25f..0.95f,
            onValueChange = { onUpdate(config.copy(snowLine = it)) },
            defaultValue = 0.72f,
            accentColor = accent,
            modifier = Modifier.testTag("landscape_snowline_slider")
        )
        StudioProSlider(
            label = "Cliff Slope",
            value = config.cliffSlope,
            valueRange = 0.30f..0.92f,
            onValueChange = { onUpdate(config.copy(cliffSlope = it)) },
            defaultValue = 0.68f,
            accentColor = accent,
            modifier = Modifier.testTag("landscape_cliffslope_slider")
        )
        StudioProSlider(
            label = "Seed",
            value = config.seed.toFloat(),
            valueRange = 1f..200f,
            onValueChange = { onUpdate(config.copy(seed = it.roundToInt())) },
            defaultValue = 42f,
            valueText = "${config.seed}",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_seed_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onPaintBiomes(config.snowLine, config.cliffSlope, config.seaLevel) },
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("landscape_paint_biomes_button")
            ) {
                Text("Auto Biomes", color = Color(0xFF04130D), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onImportHeightmap,
                border = BorderStroke(1.dp, accent),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("landscape_import_heightmap_button")
            ) {
                Text("Import Heightmap", color = TextPrimary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    StudioControlCard(
        title = "Valley Floor & River / Road Carve",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_landscape_carve_card")
    ) {
        StudioProSlider(
            label = "Valley Smooth",
            value = valleySmooth,
            valueRange = 0f..1f,
            onValueChange = { valleySmooth = it },
            defaultValue = 0.45f,
            valueText = "${(valleySmooth * 100).roundToInt()}%",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_valley_smooth_slider")
        )
        StudioProSlider(
            label = "Path Width",
            value = pathWidth,
            valueRange = 0.5f..12f,
            onValueChange = { pathWidth = it },
            defaultValue = 3.0f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_path_width_slider")
        )
        StudioProSlider(
            label = "Path Depth",
            value = pathDepth,
            valueRange = 0f..6f,
            onValueChange = { pathDepth = it },
            defaultValue = 1.2f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_path_depth_slider")
        )
        StudioProSlider(
            label = "Path Seed",
            value = pathSeed.toFloat(),
            valueRange = 1f..100f,
            onValueChange = { pathSeed = it.roundToInt() },
            defaultValue = 7f,
            valueText = "$pathSeed",
            accentColor = accent,
            modifier = Modifier.testTag("landscape_path_seed_slider")
        )
        Button(
            onClick = { onCarveTerrainPath(pathWidth, pathDepth, valleySmooth, pathSeed) },
            colors = ButtonDefaults.buttonColors(containerColor = accent),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("landscape_carve_path_button")
        ) {
            Text("Carve Path & Smooth Valley", color = Color(0xFF04130D), style = MaterialTheme.typography.labelMedium)
        }
    }

    StudioControlCard(
        title = "Auto Biome Scatter (GPU Instanced)",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_scatter_card")
    ) {
        if (scatterCandidates.isEmpty()) {
            Text(
                "Add a Tree, Rock, Grass, or House mesh to scatter onto this terrain.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Text("Source Object", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                scatterCandidates.take(16).forEach { cand ->
                    StudioFilterChip(
                        label = cand.name,
                        selected = cand.id == selectedSourceId,
                        onClick = { selectedSourceId = cand.id },
                        accentColor = accent
                    )
                }
            }
            StudioProSlider(
                label = "Count",
                value = scatterCount.toFloat(),
                valueRange = 5f..300f,
                onValueChange = { scatterCount = it.roundToInt() },
                defaultValue = 40f,
                valueText = "$scatterCount",
                accentColor = accent,
                modifier = Modifier.testTag("scatter_count_slider")
            )
            StudioProSlider(
                label = "Max Slope",
                value = scatterMaxSlope,
                valueRange = 5f..75f,
                onValueChange = { scatterMaxSlope = it },
                defaultValue = 28f,
                valueText = "${scatterMaxSlope.roundToInt()}°",
                accentColor = accent,
                modifier = Modifier.testTag("scatter_slope_slider")
            )
            StudioProSlider(
                label = "Min Height",
                value = scatterMinHeight,
                valueRange = 0f..0.95f,
                onValueChange = {
                    scatterMinHeight = it
                    if (scatterMaxHeight < it + 0.05f) scatterMaxHeight = (it + 0.05f).coerceAtMost(1f)
                },
                defaultValue = 0.05f,
                valueText = "${(scatterMinHeight * 100).roundToInt()}%",
                accentColor = accent,
                modifier = Modifier.testTag("scatter_min_height_slider")
            )
            StudioProSlider(
                label = "Max Height",
                value = scatterMaxHeight,
                valueRange = 0.05f..1f,
                onValueChange = {
                    scatterMaxHeight = it
                    if (scatterMinHeight > it - 0.05f) scatterMinHeight = (it - 0.05f).coerceAtLeast(0f)
                },
                defaultValue = 0.65f,
                valueText = "${(scatterMaxHeight * 100).roundToInt()}%",
                accentColor = accent,
                modifier = Modifier.testTag("scatter_max_height_slider")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Align to Terrain Slope", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Switch(
                    checked = scatterAlignSlope,
                    onCheckedChange = { scatterAlignSlope = it },
                    modifier = Modifier.testTag("scatter_align_slope_switch")
                )
            }
            Button(
                onClick = {
                    if (selectedSourceId.isNotEmpty()) {
                        onScatterOnTerrain(
                            selectedSourceId,
                            scatterCount,
                            scatterMinHeight,
                            scatterMaxHeight,
                            scatterMaxSlope,
                            scatterAlignSlope
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag("landscape_scatter_button")
            ) {
                Text("Scatter on Terrain", color = Color(0xFF04130D), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun CloudClusterInspectorCard(
    config: CloudClusterConfig,
    onUpdate: (CloudClusterConfig) -> Unit
) {
    val accent = StudioSliderAccents.WorldLandscape
    StudioControlCard(
        title = "3D Cloud Cluster",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_cloud_card")
    ) {
        StudioProSlider(
            label = "Puffs",
            value = config.puffs.toFloat(),
            valueRange = 5f..18f,
            onValueChange = { onUpdate(config.copy(puffs = it.roundToInt())) },
            defaultValue = 10f,
            valueText = "${config.puffs}",
            accentColor = accent,
            modifier = Modifier.testTag("cloud_puffs_slider")
        )
        StudioProSlider(
            label = "Scale",
            value = config.scale,
            valueRange = 1.5f..16f,
            onValueChange = { onUpdate(config.copy(scale = it)) },
            defaultValue = 4f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("cloud_scale_slider")
        )
        StudioProSlider(
            label = "Roughness",
            value = config.roughness,
            valueRange = 0f..1f,
            onValueChange = { onUpdate(config.copy(roughness = it)) },
            defaultValue = 0.45f,
            accentColor = accent,
            modifier = Modifier.testTag("cloud_roughness_slider")
        )
        StudioProSlider(
            label = "Storminess",
            value = config.storminess,
            valueRange = 0f..1f,
            onValueChange = { onUpdate(config.copy(storminess = it)) },
            defaultValue = 0.40f,
            accentColor = accent,
            modifier = Modifier.testTag("cloud_storminess_slider")
        )
        StudioProSlider(
            label = "Seed",
            value = config.seed.toFloat(),
            valueRange = 1f..100f,
            onValueChange = { onUpdate(config.copy(seed = it.roundToInt())) },
            defaultValue = 7f,
            valueText = "${config.seed}",
            accentColor = accent,
            modifier = Modifier.testTag("cloud_seed_slider")
        )
    }
}

@Composable
private fun LightBeamInspectorCard(
    beam: LightBeamData,
    onUpdate: (LightBeamData) -> Unit
) {
    val accent = StudioSliderAccents.LightingRig
    StudioControlCard(
        title = "Volumetric Light Beam",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_lightbeam_card")
    ) {
        StudioProSlider(
            label = "Length",
            value = beam.length,
            valueRange = 2f..40f,
            onValueChange = { onUpdate(beam.copy(length = it)) },
            defaultValue = 12f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("lightbeam_length_slider")
        )
        StudioProSlider(
            label = "Radius",
            value = beam.radius,
            valueRange = 0.4f..12f,
            onValueChange = { onUpdate(beam.copy(radius = it)) },
            defaultValue = 2.5f,
            unit = "m",
            accentColor = accent,
            modifier = Modifier.testTag("lightbeam_radius_slider")
        )
        StudioProSlider(
            label = "Intensity",
            value = beam.intensity,
            valueRange = 0.05f..1.8f,
            onValueChange = { onUpdate(beam.copy(intensity = it)) },
            defaultValue = 0.55f,
            accentColor = accent,
            modifier = Modifier.testTag("lightbeam_intensity_slider")
        )
        StudioProSlider(
            label = "Softness",
            value = beam.softness,
            valueRange = 0.5f..3.5f,
            onValueChange = { onUpdate(beam.copy(softness = it)) },
            defaultValue = 1.6f,
            accentColor = accent,
            modifier = Modifier.testTag("lightbeam_softness_slider")
        )
        Text("Ray Tint", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        ColorSwatchGrid(
            selectedHex = beam.color,
            onSelect = { onUpdate(beam.copy(color = it)) }
        )
    }
}

@Composable
private fun AmbientParticlesInspectorCard(
    data: AmbientParticleData,
    onUpdate: (AmbientParticleData) -> Unit
) {
    val accent = StudioSliderAccents.MaterialVfx
    StudioControlCard(
        title = "Ambient Particles (${data.count}/250)",
        accentColor = accent,
        modifier = Modifier.testTag("inspector_particles_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AmbientParticlePreset.entries.forEach { preset ->
                StudioFilterChip(
                    label = preset.label,
                    selected = data.preset == preset,
                    onClick = { onUpdate(data.copy(preset = preset, color = preset.defaultColorHex)) },
                    accentColor = accent
                )
            }
        }
        StudioProSlider(
            label = "Count",
            value = data.count.toFloat(),
            valueRange = 10f..250f,
            onValueChange = { onUpdate(data.copy(count = it.roundToInt())) },
            defaultValue = 80f,
            valueText = "${data.count}",
            accentColor = accent,
            modifier = Modifier.testTag("particles_count_slider")
        )
        StudioProSlider(
            label = "Area",
            value = data.area,
            valueRange = 4f..40f,
            onValueChange = { onUpdate(data.copy(area = it)) },
            defaultValue = 12f,
            valueText = "${data.area.roundToInt()}m",
            accentColor = accent,
            modifier = Modifier.testTag("particles_area_slider")
        )
        StudioProSlider(
            label = "Speed",
            value = data.speed,
            valueRange = 0.2f..3.5f,
            onValueChange = { onUpdate(data.copy(speed = it)) },
            defaultValue = 1.0f,
            unit = "x",
            accentColor = accent,
            modifier = Modifier.testTag("particles_speed_slider")
        )
        StudioProSlider(
            label = "Seed",
            value = data.seed.toFloat(),
            valueRange = 1f..100f,
            onValueChange = { onUpdate(data.copy(seed = it.roundToInt())) },
            defaultValue = 11f,
            valueText = "${data.seed}",
            accentColor = accent,
            modifier = Modifier.testTag("particles_seed_slider")
        )
    }
}

@Composable
private fun ProceduralMotionInspectorCard(
    node: SceneNode,
    onBeginUndo: () -> Unit,
    onUpdate: (ProceduralMotionConfig) -> Unit
) {
    val motion = node.proceduralMotion
    val canFlicker = node.nodeType == NodeType.LIGHT || node.lightBeam != null
    StudioControlCard(
        title = "Procedural Motion",
        accentColor = StudioSliderAccents.TransformCamera,
        modifier = Modifier.testTag("inspector_procedural_motion_card")
    ) {
        // Sway
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Wind Sway", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            Switch(
                checked = motion.swayEnabled,
                onCheckedChange = {
                    onBeginUndo()
                    onUpdate(motion.copy(swayEnabled = it))
                },
                modifier = Modifier.testTag("motion_sway_switch")
            )
        }
        if (motion.swayEnabled) {
            AxisChoiceRow(
                selectedAxis = motion.swayAxis,
                accentColor = StudioSliderAccents.TransformCamera,
                onSelect = { onUpdate(motion.copy(swayAxis = it)) }
            )
            StudioProSlider(
                label = "Angle",
                value = motion.swayAmplitudeDeg,
                valueRange = 1f..45f,
                onValueChange = { onUpdate(motion.copy(swayAmplitudeDeg = it)) },
                defaultValue = 6f,
                unit = "°",
                accentColor = StudioSliderAccents.TransformCamera,
                modifier = Modifier.testTag("motion_sway_amp_slider")
            )
            StudioProSlider(
                label = "Speed",
                value = motion.swaySpeed,
                valueRange = 0.2f..8f,
                onValueChange = { onUpdate(motion.copy(swaySpeed = it)) },
                defaultValue = 1.5f,
                unit = "Hz",
                accentColor = StudioSliderAccents.TransformCamera,
                modifier = Modifier.testTag("motion_sway_speed_slider")
            )
        }

        Spacer(Modifier.height(2.dp))

        // Spin
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Continuous Spin", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            Switch(
                checked = motion.spinEnabled,
                onCheckedChange = {
                    onBeginUndo()
                    onUpdate(motion.copy(spinEnabled = it))
                },
                modifier = Modifier.testTag("motion_spin_switch")
            )
        }
        if (motion.spinEnabled) {
            AxisChoiceRow(
                selectedAxis = motion.spinAxis,
                accentColor = StudioSliderAccents.TransformCamera,
                onSelect = { onUpdate(motion.copy(spinAxis = it)) }
            )
            StudioProSlider(
                label = "Spin Rate",
                value = motion.spinDegPerSec,
                valueRange = -360f..360f,
                onValueChange = { onUpdate(motion.copy(spinDegPerSec = it)) },
                defaultValue = 45f,
                valueText = "${motion.spinDegPerSec.roundToInt()}°/s",
                accentColor = StudioSliderAccents.TransformCamera,
                modifier = Modifier.testTag("motion_spin_rate_slider")
            )
        }

        // Flicker (for Lights & Volumetric Beams)
        if (canFlicker) {
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Fire / Light Flicker", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Switch(
                    checked = motion.flickerEnabled,
                    onCheckedChange = {
                        onBeginUndo()
                        onUpdate(motion.copy(flickerEnabled = it))
                    },
                    modifier = Modifier.testTag("motion_flicker_switch")
                )
            }
            if (motion.flickerEnabled) {
                StudioProSlider(
                    label = "Min Glow",
                    value = motion.flickerMinIntensity,
                    valueRange = 0.1f..2.0f,
                    onValueChange = { onUpdate(motion.copy(flickerMinIntensity = it)) },
                    defaultValue = 0.6f,
                    unit = "x",
                    accentColor = StudioSliderAccents.LightingRig,
                    modifier = Modifier.testTag("motion_flicker_min_slider")
                )
                StudioProSlider(
                    label = "Max Glow",
                    value = motion.flickerMaxIntensity,
                    valueRange = 0.2f..2.5f,
                    onValueChange = { onUpdate(motion.copy(flickerMaxIntensity = it)) },
                    defaultValue = 1.2f,
                    unit = "x",
                    accentColor = StudioSliderAccents.LightingRig,
                    modifier = Modifier.testTag("motion_flicker_max_slider")
                )
                StudioProSlider(
                    label = "Speed",
                    value = motion.flickerSpeed,
                    valueRange = 1f..20f,
                    onValueChange = { onUpdate(motion.copy(flickerSpeed = it)) },
                    defaultValue = 6f,
                    valueText = "${motion.flickerSpeed.roundToInt()}Hz",
                    accentColor = StudioSliderAccents.LightingRig,
                    modifier = Modifier.testTag("motion_flicker_speed_slider")
                )
            }
        }
    }
}

@Composable
private fun AxisChoiceRow(
    selectedAxis: String,
    accentColor: Color,
    onSelect: (String) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Axis:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        listOf("X", "Y", "Z").forEach { axis ->
            val active = selectedAxis.equals(axis, ignoreCase = true)
            Surface(
                onClick = { onSelect(axis) },
                shape = RoundedCornerShape(7.dp),
                color = if (active) accentColor.copy(alpha = 0.22f) else SurfaceCard,
                border = BorderStroke(1.dp, if (active) accentColor else HairlineBorder)
            ) {
                Text(
                    text = axis,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) TextPrimary else TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}
