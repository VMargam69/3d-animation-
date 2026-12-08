package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairPreset
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import com.example.engine.model.SculptBrush
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SymmetrySculptEngine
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase 4D Material Tab Card: Anime / Toon Cel Shader controls with 2-4 cel bands,
 * crisp Fresnel ink outline, stepped rim glow, and Auto Smooth Face Normals.
 */
@Composable
fun Phase4DToonShaderCard(
    material: MaterialData,
    onUpdateToonShader: (
        enabled: Boolean,
        steps: Int,
        outlineWidth: Float,
        rimStrength: Float,
        smoothFaceNormals: Boolean,
        recordUndo: Boolean
    ) -> Unit
) {
    val isToon = material.shaderStyle.equals("TOON", ignoreCase = true)

    StudioControlCard(
        title = "Anime / Toon Cel Shader",
        accentColor = KeyframeAmber,
        modifier = Modifier.testTag("phase4d_toon_shader_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isToon) "Cel Shading Active (${material.toonSteps} Bands)" else "Enable Cel Shading",
                style = MaterialTheme.typography.labelMedium,
                color = if (isToon) KeyframeAmber else TextSecondary
            )
            Switch(
                checked = isToon,
                onCheckedChange = { on ->
                    onUpdateToonShader(
                        on,
                        material.toonSteps,
                        material.toonOutlineWidth,
                        material.toonRimStrength,
                        material.smoothFaceNormals,
                        true
                    )
                },
                modifier = Modifier.testTag("phase4d_toon_enable_switch")
            )
        }

        if (isToon) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(2, 3, 4).forEach { bandCount ->
                    StudioFilterChip(
                        label = "$bandCount Bands",
                        selected = material.toonSteps == bandCount,
                        onClick = {
                            onUpdateToonShader(
                                true,
                                bandCount,
                                material.toonOutlineWidth,
                                material.toonRimStrength,
                                material.smoothFaceNormals,
                                true
                            )
                        },
                        accentColor = KeyframeAmber,
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .testTag("phase4d_toon_steps_$bandCount")
                    )
                }
            }

            StudioProSlider(
                label = "Ink Outline",
                value = material.toonOutlineWidth,
                valueRange = 0f..0.06f,
                onValueChange = { w ->
                    onUpdateToonShader(true, material.toonSteps, w, material.toonRimStrength, material.smoothFaceNormals, false)
                },
                onValueChangeFinished = {
                    onUpdateToonShader(true, material.toonSteps, material.toonOutlineWidth, material.toonRimStrength, material.smoothFaceNormals, true)
                },
                defaultValue = 0.015f,
                valueText = String.format(Locale.US, "%.3f", material.toonOutlineWidth),
                accentColor = KeyframeAmber,
                modifier = Modifier.testTag("phase4d_toon_outline_slider")
            )

            StudioProSlider(
                label = "Rim Light",
                value = material.toonRimStrength,
                valueRange = 0f..1.2f,
                onValueChange = { r ->
                    onUpdateToonShader(true, material.toonSteps, material.toonOutlineWidth, r, material.smoothFaceNormals, false)
                },
                onValueChangeFinished = {
                    onUpdateToonShader(true, material.toonSteps, material.toonOutlineWidth, material.toonRimStrength, material.smoothFaceNormals, true)
                },
                defaultValue = 0.4f,
                valueText = "${(material.toonRimStrength * 100f).roundToInt()}%",
                accentColor = StudioCyan,
                modifier = Modifier.testTag("phase4d_toon_rim_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto Smooth Face Normals", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text("Soft ellipsoid face light + subtle blush & eye sparkle", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = material.smoothFaceNormals,
                    onCheckedChange = { smooth ->
                        onUpdateToonShader(true, material.toonSteps, material.toonOutlineWidth, material.toonRimStrength, smooth, true)
                    },
                    modifier = Modifier.testTag("phase4d_toon_smooth_face_switch")
                )
            }
        }
    }
}

private enum class StylizedRigSubTab(val label: String) {
    HAIR("Hair"),
    OUTFIT("Outfit Fit"),
    SPRING("Spring"),
    FACE("Face")
}

/**
 * Phase 4D Rig Tab Card: Compact tabbed Stylized Character Pro toolkit covering
 * Curve Hair Builder, 1-Click Outfit Fit & Weight Transfer, Spring/Jiggle Bones,
 * and Facial Expressions + Auto Natural Eye Blink.
 */
@Composable
fun Phase4DStylizedCharacterCard(
    node: SceneNode,
    allNodes: List<SceneNode>,
    onCreateHairStrand: (style: HairPreset, count: Int, length: Float, taper: Float, colorHex: Long) -> Unit,
    onFitAndTransferOutfit: (bodyNodeId: String, offset: Float, thickness: Float) -> Unit,
    onAddSpringBone: (boneName: String, stiffness: Float, damping: Float, gravity: Float) -> Unit,
    onRemoveSpringBone: (boneName: String) -> Unit,
    onSetFacialExpression: (preset: FacialExpressionPreset, weight: Float, autoBlink: Boolean, recordUndo: Boolean) -> Unit
) {
    var subTab by remember { mutableStateOf(StylizedRigSubTab.HAIR) }

    // Hair state
    var hairStyle by remember { mutableStateOf(HairPreset.PONYTAIL) }
    var hairCount by remember { mutableIntStateOf(8) }
    var hairLength by remember { mutableFloatStateOf(0.45f) }
    var hairTaper by remember { mutableFloatStateOf(0.15f) }
    var hairColor by remember { mutableStateOf(0xFF2B1D14L) }

    // Outfit transfer state
    val riggedBodies = remember(allNodes, node.id) {
        allNodes.filter { it.id != node.id && it.skeleton != null && it.skeleton.bones.isNotEmpty() && it.mesh != null }
    }
    var selectedBodyId by remember(node.id, riggedBodies.size) {
        mutableStateOf(riggedBodies.firstOrNull()?.id)
    }
    var fitOffset by remember { mutableFloatStateOf(0.012f) }
    var fitThickness by remember { mutableFloatStateOf(0.008f) }

    // Spring bone state
    val candidateBones = remember(node.skeleton) {
        node.skeleton?.bones?.map { it.name } ?: listOf("Hair_Root", "Head", "Spine")
    }
    var selectedSpringBone by remember(node.id, candidateBones.size) {
        mutableStateOf(candidateBones.firstOrNull() ?: "Hair_Root")
    }
    var springStiff by remember { mutableFloatStateOf(0.45f) }
    var springDamp by remember { mutableFloatStateOf(0.25f) }
    var springGrav by remember { mutableFloatStateOf(0.30f) }

    // Facial expression state
    val currentFace = node.facialExpression ?: FacialExpressionConfig()

    StudioControlCard(
        title = "Stylized Character Pro",
        accentColor = StudioCyan,
        modifier = Modifier.testTag("phase4d_stylized_character_card")
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StylizedRigSubTab.entries.forEach { tab ->
                StudioFilterChip(
                    label = tab.label,
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    accentColor = StudioCyan,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .testTag("phase4d_char_tab_${tab.name.lowercase()}")
                )
            }
        }

        when (subTab) {
            StylizedRigSubTab.HAIR -> {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(HairPreset.entries) { preset ->
                        StudioFilterChip(
                            label = preset.label,
                            selected = hairStyle == preset,
                            onClick = { hairStyle = preset },
                            accentColor = KeyframeAmber,
                            modifier = Modifier
                                .height(28.dp)
                                .testTag("phase4d_hair_preset_${preset.name.lowercase()}")
                        )
                    }
                }
                StudioProSlider(
                    label = "Strands",
                    value = hairCount.toFloat(),
                    valueRange = 4f..20f,
                    onValueChange = { hairCount = it.roundToInt().coerceIn(4, 20) },
                    defaultValue = 8f,
                    valueText = "$hairCount",
                    accentColor = KeyframeAmber,
                    modifier = Modifier.testTag("phase4d_hair_count_slider")
                )
                StudioProSlider(
                    label = "Length",
                    value = hairLength,
                    valueRange = 0.18f..1.10f,
                    onValueChange = { hairLength = it },
                    defaultValue = 0.45f,
                    valueText = String.format(Locale.US, "%.2fm", hairLength),
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("phase4d_hair_length_slider")
                )
                StudioProSlider(
                    label = "Tip Taper",
                    value = hairTaper,
                    valueRange = 0.04f..0.60f,
                    onValueChange = { hairTaper = it },
                    defaultValue = 0.15f,
                    valueText = "${(hairTaper * 100f).roundToInt()}%",
                    accentColor = ElectricIndigo,
                    modifier = Modifier.testTag("phase4d_hair_taper_slider")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(
                        "Espresso" to 0xFF2B1D14L,
                        "Midnight" to 0xFF1A1F36L,
                        "Gold" to 0xFFD4A345L,
                        "Crimson" to 0xFFB91C1CL,
                        "Silver" to 0xFFDCE4F2L
                    ).forEach { (label, hex) ->
                        StudioFilterChip(
                            label = label,
                            selected = hairColor == hex,
                            onClick = { hairColor = hex },
                            accentColor = KeyframeAmber,
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                        )
                    }
                }
                Button(
                    onClick = { onCreateHairStrand(hairStyle, hairCount, hairLength, hairTaper, hairColor) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .testTag("phase4d_spawn_hair_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Build ${hairStyle.label} on ${node.name.take(12)}", style = MaterialTheme.typography.labelMedium)
                }
            }

            StylizedRigSubTab.OUTFIT -> {
                if (riggedBodies.isEmpty()) {
                    Text(
                        text = "Select an outfit mesh while a rigged body exists in the scene to transfer skin weights.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    Text("Source Rigged Body", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(riggedBodies) { body ->
                            StudioFilterChip(
                                label = body.name.take(16),
                                selected = selectedBodyId == body.id,
                                onClick = { selectedBodyId = body.id },
                                accentColor = StudioCyan,
                                modifier = Modifier.height(28.dp)
                            )
                        }
                    }
                    StudioProSlider(
                        label = "Fit Offset",
                        value = fitOffset,
                        valueRange = 0f..0.06f,
                        onValueChange = { fitOffset = it },
                        defaultValue = 0.012f,
                        valueText = String.format(Locale.US, "%.3fm", fitOffset),
                        accentColor = StudioCyan,
                        modifier = Modifier.testTag("phase4d_outfit_offset_slider")
                    )
                    StudioProSlider(
                        label = "Cloth Thickness",
                        value = fitThickness,
                        valueRange = 0f..0.03f,
                        onValueChange = { fitThickness = it },
                        defaultValue = 0.008f,
                        valueText = String.format(Locale.US, "%.3fm", fitThickness),
                        accentColor = ElectricIndigo,
                        modifier = Modifier.testTag("phase4d_outfit_thickness_slider")
                    )
                    Button(
                        onClick = {
                            selectedBodyId?.let { bodyId ->
                                onFitAndTransferOutfit(bodyId, fitOffset, fitThickness)
                            }
                        },
                        enabled = selectedBodyId != null && node.mesh != null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .testTag("phase4d_outfit_transfer_button")
                    ) {
                        Icon(Icons.Rounded.Checkroom, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("1-Click Fit & Transfer Weights", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            StylizedRigSubTab.SPRING -> {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(candidateBones.take(14)) { bName ->
                        StudioFilterChip(
                            label = bName,
                            selected = selectedSpringBone == bName,
                            onClick = { selectedSpringBone = bName },
                            accentColor = StudioCyan,
                            modifier = Modifier.height(26.dp)
                        )
                    }
                }
                StudioProSlider(
                    label = "Stiffness",
                    value = springStiff,
                    valueRange = 0.08f..1.0f,
                    onValueChange = { springStiff = it },
                    defaultValue = 0.45f,
                    valueText = "${(springStiff * 100f).roundToInt()}%",
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("phase4d_spring_stiff_slider")
                )
                StudioProSlider(
                    label = "Damping",
                    value = springDamp,
                    valueRange = 0.08f..1.0f,
                    onValueChange = { springDamp = it },
                    defaultValue = 0.25f,
                    valueText = "${(springDamp * 100f).roundToInt()}%",
                    accentColor = ElectricIndigo,
                    modifier = Modifier.testTag("phase4d_spring_damp_slider")
                )
                StudioProSlider(
                    label = "Gravity",
                    value = springGrav,
                    valueRange = 0f..1.2f,
                    onValueChange = { springGrav = it },
                    defaultValue = 0.30f,
                    valueText = String.format(Locale.US, "%.2f", springGrav),
                    accentColor = KeyframeAmber,
                    modifier = Modifier.testTag("phase4d_spring_grav_slider")
                )
                Button(
                    onClick = { onAddSpringBone(selectedSpringBone, springStiff, springDamp, springGrav) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .testTag("phase4d_add_spring_bone_button")
                ) {
                    Icon(Icons.Rounded.Waves, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Attach Spring to $selectedSpringBone", style = MaterialTheme.typography.labelMedium)
                }
                if (node.springBones.isNotEmpty()) {
                    node.springBones.forEach { sb ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${sb.boneName} (S:${(sb.stiffness * 100).roundToInt()}% D:${(sb.damping * 100).roundToInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                            IconButton(
                                onClick = { onRemoveSpringBone(sb.boneName) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove Spring Bone", tint = DangerRed, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }

            StylizedRigSubTab.FACE -> {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(FacialExpressionPreset.entries) { preset ->
                        StudioFilterChip(
                            label = preset.label,
                            selected = currentFace.preset == preset && node.facialExpression != null,
                            onClick = {
                                onSetFacialExpression(preset, currentFace.weight, currentFace.autoBlink, true)
                            },
                            accentColor = KeyframeAmber,
                            modifier = Modifier
                                .height(28.dp)
                                .testTag("phase4d_face_preset_${preset.name.lowercase()}")
                        )
                    }
                }
                StudioProSlider(
                    label = "Expression Weight",
                    value = currentFace.weight,
                    valueRange = 0f..1f,
                    onValueChange = { w ->
                        onSetFacialExpression(currentFace.preset, w, currentFace.autoBlink, false)
                    },
                    onValueChangeFinished = {
                        onSetFacialExpression(currentFace.preset, currentFace.weight, currentFace.autoBlink, true)
                    },
                    defaultValue = 1.0f,
                    valueText = "${(currentFace.weight * 100f).roundToInt()}%",
                    accentColor = KeyframeAmber,
                    modifier = Modifier.testTag("phase4d_face_weight_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Face, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text("Auto Natural Eye Blink", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            Text("2.5-4.5s blinks, preserves Lip-Sync mouth", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                    Switch(
                        checked = currentFace.autoBlink,
                        onCheckedChange = { blink ->
                            onSetFacialExpression(currentFace.preset, currentFace.weight, blink, true)
                        },
                        modifier = Modifier.testTag("phase4d_face_autoblink_switch")
                    )
                }
            }
        }
    }
}

/**
 * Phase 4D Model Tab Card: Lightweight X-Mirror Symmetry Sculpt brushes
 * (GRAB, SMOOTH, INFLATE, PINCH) with hard 25,000-vertex mobile safety guard.
 */
@Composable
fun Phase4DSymmetrySculptCard(
    node: SceneNode,
    onApplySculptStroke: (brush: SculptBrush, radius: Float, strength: Float, mirrorX: Boolean) -> Unit
) {
    val vertCount = node.mesh?.vertexCount ?: 0
    val overLimit = vertCount > SymmetrySculptEngine.MAX_SCULPT_VERTICES
    var activeBrush by remember { mutableStateOf(SculptBrush.INFLATE) }
    var brushRadius by remember { mutableFloatStateOf(0.40f) }
    var brushStrength by remember { mutableFloatStateOf(0.45f) }
    var mirrorX by remember { mutableStateOf(true) }

    StudioControlCard(
        title = "X-Mirror Symmetry Sculpt",
        accentColor = ElectricIndigo,
        modifier = Modifier.testTag("phase4d_symmetry_sculpt_card")
    ) {
        if (overLimit) {
            Text(
                text = "Mesh has $vertCount vertices (limit ${SymmetrySculptEngine.MAX_SCULPT_VERTICES}). Use Decimate first for 60 FPS sculpting.",
                style = MaterialTheme.typography.bodySmall,
                color = DangerRed
            )
            return@StudioControlCard
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SculptBrush.entries.forEach { brush ->
                StudioFilterChip(
                    label = brush.label,
                    selected = activeBrush == brush,
                    onClick = { activeBrush = brush },
                    accentColor = ElectricIndigo,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .testTag("phase4d_sculpt_brush_${brush.name.lowercase()}")
                )
            }
        }

        StudioProSlider(
            label = "Brush Radius",
            value = brushRadius,
            valueRange = 0.08f..1.50f,
            onValueChange = { brushRadius = it },
            defaultValue = 0.40f,
            valueText = String.format(Locale.US, "%.2fm", brushRadius),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase4d_sculpt_radius_slider")
        )

        StudioProSlider(
            label = "Strength",
            value = brushStrength,
            valueRange = 0.05f..1.0f,
            onValueChange = { brushStrength = it },
            defaultValue = 0.45f,
            valueText = "${(brushStrength * 100f).roundToInt()}%",
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase4d_sculpt_strength_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Mirror X-Axis Symmetry", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            Switch(
                checked = mirrorX,
                onCheckedChange = { mirrorX = it },
                modifier = Modifier.testTag("phase4d_sculpt_mirror_switch")
            )
        }

        OutlinedButton(
            onClick = { onApplySculptStroke(activeBrush, brushRadius, brushStrength, mirrorX) },
            enabled = node.mesh != null && !overLimit,
            border = BorderStroke(1.dp, StudioCyan),
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .testTag("phase4d_apply_sculpt_button")
        ) {
            Icon(Icons.Rounded.Brush, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Apply ${activeBrush.label} Brush ($vertCount verts)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        }
    }
}

/**
 * Phase 4D World 3D Tab Card: Built-in Pro Color Grading (5 presets + Exposure, Contrast,
 * Saturation, Temperature). Automatically bypassed when #00FF00 Green Screen mode is active.
 */
@Composable
fun Phase4DColorGradingCard(
    skyConfig: SkyEnvironmentConfig,
    onUpdateColorGrading: (ColorGradingConfig) -> Unit
) {
    val grade = skyConfig.colorGrading
    val greenBypass = skyConfig.greenScreenEnabled

    StudioControlCard(
        title = "Pro Color Grading",
        accentColor = StudioSliderAccents.WorldLandscape,
        modifier = Modifier.testTag("phase4d_color_grading_card")
    ) {
        if (greenBypass) {
            Text(
                text = "Auto-bypassed while Green Screen (#00FF00) is active to preserve pure chroma-key.",
                style = MaterialTheme.typography.labelSmall,
                color = KeyframeAmber
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(ColorGradingPreset.entries) { preset ->
                StudioFilterChip(
                    label = preset.label,
                    selected = grade.preset == preset,
                    onClick = { onUpdateColorGrading(ColorGradingConfig.fromPreset(preset)) },
                    accentColor = StudioSliderAccents.WorldLandscape,
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("phase4d_grade_preset_${preset.name.lowercase()}")
                )
            }
        }

        StudioProSlider(
            label = "Exposure",
            value = grade.exposure,
            valueRange = -2.0f..2.0f,
            onValueChange = { v -> onUpdateColorGrading(grade.copy(exposure = v).clamped()) },
            defaultValue = 0f,
            valueText = String.format(Locale.US, "%+.2f EV", grade.exposure),
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase4d_grade_exposure_slider")
        )

        StudioProSlider(
            label = "Contrast",
            value = grade.contrast,
            valueRange = 0.5f..1.8f,
            onValueChange = { v -> onUpdateColorGrading(grade.copy(contrast = v).clamped()) },
            defaultValue = 1.0f,
            valueText = String.format(Locale.US, "%.2fx", grade.contrast),
            accentColor = StudioCyan,
            modifier = Modifier.testTag("phase4d_grade_contrast_slider")
        )

        StudioProSlider(
            label = "Saturation",
            value = grade.saturation,
            valueRange = 0.0f..2.0f,
            onValueChange = { v -> onUpdateColorGrading(grade.copy(saturation = v).clamped()) },
            defaultValue = 1.0f,
            valueText = "${(grade.saturation * 100f).roundToInt()}%",
            accentColor = ElectricIndigo,
            modifier = Modifier.testTag("phase4d_grade_saturation_slider")
        )

        StudioProSlider(
            label = "Temperature",
            value = grade.temperature,
            valueRange = -1.0f..1.0f,
            onValueChange = { v -> onUpdateColorGrading(grade.copy(temperature = v).clamped()) },
            defaultValue = 0f,
            valueText = when {
                grade.temperature > 0.04f -> "Warm +${(grade.temperature * 100f).roundToInt()}"
                grade.temperature < -0.04f -> "Cool ${(grade.temperature * 100f).roundToInt()}"
                else -> "Neutral"
            },
            accentColor = KeyframeAmber,
            modifier = Modifier.testTag("phase4d_grade_temperature_slider")
        )

        if (!grade.isNeutral()) {
            OutlinedButton(
                onClick = { onUpdateColorGrading(ColorGradingConfig.fromPreset(ColorGradingPreset.NEUTRAL)) },
                border = BorderStroke(1.dp, StudioCyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .testTag("phase4d_grade_reset_button")
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Neutral Grade", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
        }
    }
}
