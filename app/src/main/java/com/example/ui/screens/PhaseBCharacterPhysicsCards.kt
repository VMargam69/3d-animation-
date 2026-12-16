package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.SceneNode
import com.example.engine.physics.CharacterBodyColliderBuilder
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.ClothV2ModePreset
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Clean, mobile-first Character Physics & Cloth (VBD + DAT) + Helper Bone Chain Studio Cards.
 * Uses 100% [StudioProSlider] and Material 3 theme tokens with zero clutter and 1-Tap Undo wiring.
 */
@Composable
fun CharacterClothAndChainsSection(
    selectedNode: SceneNode?,
    activeRiggedCharacter: SceneNode?,
    showBodyColliders: Boolean,
    onToggleShowBodyColliders: () -> Unit,
    onBuildBodyColliders: (Float) -> Unit,
    onUpdateColliderPadding: (Float) -> Unit,
    onAttachCharacterCloth: (ClothMaterialPreset, Float, Int) -> Unit,
    onUpdateCharacterCloth: (Boolean, (ClothSimConfig) -> ClothSimConfig) -> Unit,
    onExtrudePhysicsChain: (String, String, Int, Boolean, Boolean) -> Unit,
    onTunePhysicsChain: (String, Float, Float, Float, Float, Float, Float) -> Unit,
    onBakeCharacterPhysics: () -> Unit
) {
    val charNode = activeRiggedCharacter
    val hasChar = charNode != null
    val clothCfg = selectedNode?.cloth
    val isAttachedGarment = clothCfg?.isCharacterGarment == true

    var chosenPreset by remember(clothCfg?.materialPreset) {
        mutableStateOf(clothCfg?.materialPreset ?: ClothMaterialPreset.COTTON)
    }
    var chosenLayer by remember(clothCfg?.layerIndex) {
        mutableIntStateOf(clothCfg?.layerIndex ?: 0)
    }
    var chosenPinRatio by remember(clothCfg?.pinTopRatio) {
        mutableStateOf(clothCfg?.pinTopRatio ?: 0.25f)
    }

    val parentBones = remember(charNode?.skeleton?.bones) {
        val bones = charNode?.skeleton?.bones.orEmpty()
        val chainIds = charNode?.physicsChains?.flatMap { it.boneIds }?.toSet().orEmpty()
        bones.filter { it.id !in chainIds }.take(8)
    }
    var selectedParentBoneId by remember(charNode?.id, parentBones.size) {
        mutableStateOf(
            parentBones.firstOrNull { it.name.equals("Head", ignoreCase = true) }?.id
                ?: parentBones.firstOrNull()?.id
                ?: "head"
        )
    }
    var extrudeBoneCount by remember { mutableIntStateOf(3) }
    var extrudeMirror by remember { mutableStateOf(true) }
    var extrudeStripParent by remember { mutableStateOf(true) }

    val existingChains = charNode?.physicsChains.orEmpty()
    var selectedChainName by remember(charNode?.id, existingChains.size) {
        mutableStateOf(existingChains.firstOrNull()?.chainName.orEmpty())
    }
    val activeChain = existingChains.firstOrNull { it.chainName == selectedChainName } ?: existingChains.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("character_cloth_vbd_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --- 1. Skeleton Body Colliders Card ---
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (charNode != null) "Body Colliders (${charNode.name})" else "Body Colliders (Add Character)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onBuildBodyColliders(charNode?.bodyColliderPadding ?: 0.015f) },
                        enabled = hasChar,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("build_body_colliders_button")
                    ) {
                        Text(
                            text = if (charNode?.bodyColliders?.isNotEmpty() == true) {
                                "Rebuild (${charNode.bodyColliders.size})"
                            } else {
                                "Auto-Build"
                            },
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onToggleShowBodyColliders,
                        enabled = hasChar,
                        border = BorderStroke(1.dp, if (showBodyColliders) StudioCyan else HairlineBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_show_body_colliders_button")
                    ) {
                        Icon(
                            Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = if (showBodyColliders) StudioCyan else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (showBodyColliders) "Wireframe ON" else "Show Colliders",
                            color = if (showBodyColliders) StudioCyan else TextPrimary,
                            maxLines = 1
                        )
                    }
                }

                if (charNode != null) {
                    StudioProSlider(
                        label = "Collider Padding",
                        value = charNode.bodyColliderPadding,
                        valueRange = CharacterBodyColliderBuilder.MIN_PADDING..CharacterBodyColliderBuilder.MAX_PADDING,
                        onValueChange = onUpdateColliderPadding,
                        accentColor = StudioSliderAccents.LightingRig,
                        valueText = "${(charNode.bodyColliderPadding * 1000f).toInt()} mm",
                        defaultValue = 0.015f,
                        modifier = Modifier.testTag("body_collider_padding_slider")
                    )
                }
            }
        }

        // --- 2. Character Garment Cloth (VBD + DAT) Card ---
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Checkroom, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
                    Text("Cloth & Soft-Body V2 (Zero-Clip)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                }

                // 4 Cloth Material Presets
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    ClothMaterialPreset.entries.forEach { preset ->
                        val isSel = chosenPreset == preset
                        Surface(
                            onClick = {
                                chosenPreset = preset
                                if (isAttachedGarment) {
                                    onUpdateCharacterCloth(true) { it.copy(materialPreset = preset) }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) ElectricIndigo.copy(alpha = 0.4f) else SurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) StudioCyan else Color(preset.defaultColorHex).copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cloth_mat_preset_${preset.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(preset.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                            }
                        }
                    }
                }

                // Multi-Layer Index (0=Inner, 1=Outer, 2=Top)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Layer", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    listOf(0 to "0 Inner", 1 to "1 Outer", 2 to "2 Top").forEach { (idx, label) ->
                        val isSel = chosenLayer == idx
                        Surface(
                            onClick = {
                                chosenLayer = idx
                                if (isAttachedGarment) {
                                    onUpdateCharacterCloth(true) { it.copy(layerIndex = idx) }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) ElectricIndigo else SurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) StudioCyan else HairlineBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cloth_layer_$idx")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                            }
                        }
                    }
                }

                Button(
                    onClick = { onAttachCharacterCloth(chosenPreset, chosenPinRatio, chosenLayer) },
                    enabled = hasChar,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("attach_character_cloth_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (selectedNode != null && selectedNode.id != charNode?.id && selectedNode.mesh != null) {
                            "Attach '${selectedNode.name}' to Character"
                        } else {
                            "Spawn & Attach ${chosenPreset.label} Cape"
                        },
                        maxLines = 1
                    )
                }

                val activeCloth = clothCfg
                if (activeCloth != null && activeCloth.isCharacterGarment) {
                    StudioProSlider(
                        label = "Pinned Top Ratio",
                        value = activeCloth.pinTopRatio,
                        valueRange = 0.05f..0.80f,
                        onValueChange = { v ->
                            chosenPinRatio = v
                            onUpdateCharacterCloth(false) { it.copy(pinTopRatio = v) }
                        },
                        accentColor = StudioSliderAccents.WorldLandscape,
                        valueText = "${(activeCloth.pinTopRatio * 100f).toInt()}%",
                        defaultValue = 0.25f,
                        modifier = Modifier.testTag("cloth_pin_ratio_slider")
                    )
                    StudioProSlider(
                        label = "Collision Thickness",
                        value = activeCloth.collisionThickness,
                        valueRange = 0.005f..0.045f,
                        onValueChange = { v -> onUpdateCharacterCloth(false) { it.copy(collisionThickness = v) } },
                        accentColor = StudioSliderAccents.WorldLandscape,
                        valueText = "${(activeCloth.collisionThickness * 1000f).toInt()} mm",
                        defaultValue = 0.012f,
                        modifier = Modifier.testTag("cloth_thickness_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Soft Self-Collision", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = activeCloth.selfCollision,
                            onCheckedChange = { enabled ->
                                onUpdateCharacterCloth(true) { it.copy(selfCollision = enabled) }
                            },
                            modifier = Modifier.testTag("cloth_self_collision_switch")
                        )
                    }

                    val tearingOn = activeCloth.tearThreshold > 0.01f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Tension Cloth Tearing", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = tearingOn,
                            onCheckedChange = { enabled ->
                                onUpdateCharacterCloth(true) { it.copy(tearThreshold = if (enabled) 2.2f else 0f) }
                            },
                            modifier = Modifier.testTag("cloth_tearing_switch")
                        )
                    }
                    if (tearingOn) {
                        StudioProSlider(
                            label = "Tear Stretch Limit",
                            value = activeCloth.tearThreshold.coerceIn(1.25f, 4.0f),
                            valueRange = 1.25f..4.0f,
                            onValueChange = { v -> onUpdateCharacterCloth(false) { it.copy(tearThreshold = v) } },
                            accentColor = StudioSliderAccents.TransformCamera,
                            unit = "x",
                            defaultValue = 2.2f,
                            modifier = Modifier.testTag("cloth_tear_threshold_slider")
                        )
                    }

                    HorizontalDivider(color = HairlineBorder)

                    // Cloth & Soft-Body V2 Mode Presets
                    Text("V2 Mode Preset", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ClothV2ModePreset.entries.forEach { mode ->
                            val isModeSel = activeCloth.v2ModePreset == mode
                            Surface(
                                onClick = {
                                    onUpdateCharacterCloth(true) { cfg ->
                                        when (mode) {
                                            ClothV2ModePreset.CLOTH -> cfg.copy(
                                                v2ModePreset = mode,
                                                softBodyStiffness = 0f,
                                                plasticity = 0f
                                            )
                                            ClothV2ModePreset.TWO_LAYER_COAT -> cfg.copy(
                                                v2ModePreset = mode,
                                                layerIndex = cfg.layerIndex.coerceAtLeast(1),
                                                ccdFilterEnabled = true
                                            )
                                            ClothV2ModePreset.SEAM_STITCH -> cfg.copy(
                                                v2ModePreset = mode,
                                                ccdFilterEnabled = true
                                            )
                                            ClothV2ModePreset.SOFT_BODY -> cfg.copy(
                                                v2ModePreset = mode,
                                                softBodyStiffness = cfg.softBodyStiffness.coerceAtLeast(0.8f),
                                                plasticity = 0f
                                            )
                                            ClothV2ModePreset.PLASTIC_BEND -> cfg.copy(
                                                v2ModePreset = mode,
                                                softBodyStiffness = cfg.softBodyStiffness.coerceAtLeast(0.75f),
                                                plasticity = cfg.plasticity.coerceAtLeast(0.45f)
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isModeSel) ElectricIndigo else SurfaceElevated,
                                border = BorderStroke(1.dp, if (isModeSel) StudioCyan else HairlineBorder),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("cloth_v2_mode_${mode.name.lowercase()}")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text(mode.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Zero-Clip CCD Filter", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = activeCloth.ccdFilterEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateCharacterCloth(true) { it.copy(ccdFilterEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("cloth_v2_ccd_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Anderson Acceleration", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = activeCloth.andersonAccelEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateCharacterCloth(true) { it.copy(andersonAccelEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("cloth_v2_anderson_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Adaptive Iterations (5–20)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = activeCloth.adaptiveItersEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateCharacterCloth(true) { it.copy(adaptiveItersEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("cloth_v2_adaptive_switch")
                        )
                    }

                    if (activeCloth.adaptiveItersEnabled) {
                        StudioProSlider(
                            label = "Min Iterations",
                            value = activeCloth.minVbdIterations.toFloat().coerceIn(3f, 10f),
                            valueRange = 3f..10f,
                            onValueChange = { v ->
                                val lo = v.toInt().coerceIn(3, 10)
                                onUpdateCharacterCloth(false) { it.copy(minVbdIterations = lo, maxVbdIterations = it.maxVbdIterations.coerceAtLeast(lo)) }
                            },
                            accentColor = StudioSliderAccents.WorldLandscape,
                            valueText = "${activeCloth.minVbdIterations}",
                            defaultValue = 5f,
                            modifier = Modifier.testTag("cloth_v2_min_iters_slider")
                        )
                        StudioProSlider(
                            label = "Max Iterations",
                            value = activeCloth.maxVbdIterations.toFloat().coerceIn(10f, 20f),
                            valueRange = 10f..20f,
                            onValueChange = { v ->
                                val hi = v.toInt().coerceIn(10, 20)
                                onUpdateCharacterCloth(false) { it.copy(maxVbdIterations = hi.coerceAtLeast(it.minVbdIterations)) }
                            },
                            accentColor = StudioSliderAccents.WorldLandscape,
                            valueText = "${activeCloth.maxVbdIterations}",
                            defaultValue = 20f,
                            modifier = Modifier.testTag("cloth_v2_max_iters_slider")
                        )
                    }

                    val showSoftBodyControls = activeCloth.v2ModePreset == ClothV2ModePreset.SOFT_BODY ||
                        activeCloth.v2ModePreset == ClothV2ModePreset.PLASTIC_BEND ||
                        activeCloth.softBodyStiffness > 0.01f ||
                        activeCloth.plasticity > 0.01f
                    if (showSoftBodyControls) {
                        StudioProSlider(
                            label = "Soft-Body Stiffness",
                            value = activeCloth.softBodyStiffness.coerceIn(0f, 1f),
                            valueRange = 0f..1f,
                            onValueChange = { v -> onUpdateCharacterCloth(false) { it.copy(softBodyStiffness = v) } },
                            accentColor = StudioSliderAccents.WorldLandscape,
                            valueText = "${(activeCloth.softBodyStiffness * 100f).toInt()}%",
                            defaultValue = 0.8f,
                            modifier = Modifier.testTag("cloth_v2_softbody_stiffness_slider")
                        )
                        StudioProSlider(
                            label = "Plasticity Yield",
                            value = activeCloth.plasticity.coerceIn(0f, 1f),
                            valueRange = 0f..1f,
                            onValueChange = { v -> onUpdateCharacterCloth(false) { it.copy(plasticity = v) } },
                            accentColor = StudioSliderAccents.TransformCamera,
                            valueText = "${(activeCloth.plasticity * 100f).toInt()}%",
                            defaultValue = 0.0f,
                            modifier = Modifier.testTag("cloth_v2_plasticity_slider")
                        )
                    }
                }
            }
        }

        // --- 3. Helper Bone Chain Extruder & Per-Bone Physics Controls ---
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(18.dp))
                    Text("Helper Bone Chain Extruder", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                }

                if (parentBones.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        parentBones.forEach { bone ->
                            val isSel = bone.id == selectedParentBoneId
                            Surface(
                                onClick = { selectedParentBoneId = bone.id },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) ElectricIndigo else SurfaceElevated,
                                border = BorderStroke(1.dp, if (isSel) StudioCyan else HairlineBorder),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text(bone.name, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // Chain bone count chips (2..6)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Bones", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    (2..6).forEach { cnt ->
                        val isSel = extrudeBoneCount == cnt
                        Surface(
                            onClick = { extrudeBoneCount = cnt },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) ElectricIndigo else SurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) StudioCyan else HairlineBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("chain_bone_count_$cnt")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("$cnt", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("X-Mirror (_L / _R)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Switch(
                        checked = extrudeMirror,
                        onCheckedChange = { extrudeMirror = it },
                        modifier = Modifier.testTag("chain_mirror_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Strip Rigid Parent Weights", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Switch(
                        checked = extrudeStripParent,
                        onCheckedChange = { extrudeStripParent = it },
                        modifier = Modifier.testTag("chain_strip_weights_switch")
                    )
                }

                Button(
                    onClick = {
                        onExtrudePhysicsChain(
                            selectedParentBoneId,
                            "Chain_${selectedParentBoneId.take(6)}",
                            extrudeBoneCount,
                            extrudeMirror,
                            extrudeStripParent
                        )
                    },
                    enabled = hasChar,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("extrude_physics_chain_button")
                ) {
                    Text("Extrude Physics Chain (${if (extrudeMirror) "${extrudeBoneCount * 2} L/R" else "$extrudeBoneCount"} Bones)")
                }

                if (activeChain != null) {
                    HorizontalDivider(color = HairlineBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        existingChains.forEach { ch ->
                            val isSel = ch.chainName == activeChain.chainName
                            Surface(
                                onClick = { selectedChainName = ch.chainName },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) ElectricIndigo else SurfaceElevated,
                                border = BorderStroke(1.dp, if (isSel) StudioCyan else HairlineBorder),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text(ch.chainName, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                        }
                    }

                    StudioProSlider(
                        label = "Swing Cone Limit",
                        value = activeChain.swingLimitDeg,
                        valueRange = 5f..120f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, v, activeChain.twistLimitDeg,
                                activeChain.rootMass, activeChain.tipMass, activeChain.damping, activeChain.returnStrength
                            )
                        },
                        accentColor = StudioSliderAccents.LightingRig,
                        unit = "°",
                        defaultValue = 45f,
                        modifier = Modifier.testTag("chain_swing_limit_slider")
                    )
                    StudioProSlider(
                        label = "Twist Limit",
                        value = activeChain.twistLimitDeg,
                        valueRange = 0f..90f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, activeChain.swingLimitDeg, v,
                                activeChain.rootMass, activeChain.tipMass, activeChain.damping, activeChain.returnStrength
                            )
                        },
                        accentColor = StudioSliderAccents.LightingRig,
                        unit = "°",
                        defaultValue = 25f,
                        modifier = Modifier.testTag("chain_twist_limit_slider")
                    )
                    StudioProSlider(
                        label = "Root Mass",
                        value = activeChain.rootMass,
                        valueRange = 0.5f..10f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, activeChain.swingLimitDeg, activeChain.twistLimitDeg,
                                v, activeChain.tipMass, activeChain.damping, activeChain.returnStrength
                            )
                        },
                        accentColor = StudioSliderAccents.WorldLandscape,
                        unit = "kg",
                        defaultValue = 3.0f,
                        modifier = Modifier.testTag("chain_root_mass_slider")
                    )
                    StudioProSlider(
                        label = "Tip Mass",
                        value = activeChain.tipMass,
                        valueRange = 0.2f..8f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, activeChain.swingLimitDeg, activeChain.twistLimitDeg,
                                activeChain.rootMass, v, activeChain.damping, activeChain.returnStrength
                            )
                        },
                        accentColor = StudioSliderAccents.WorldLandscape,
                        unit = "kg",
                        defaultValue = 1.0f,
                        modifier = Modifier.testTag("chain_tip_mass_slider")
                    )
                    StudioProSlider(
                        label = "Chain Damping",
                        value = activeChain.damping,
                        valueRange = 0.05f..0.95f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, activeChain.swingLimitDeg, activeChain.twistLimitDeg,
                                activeChain.rootMass, activeChain.tipMass, v, activeChain.returnStrength
                            )
                        },
                        accentColor = StudioSliderAccents.LightingRig,
                        valueText = "${(activeChain.damping * 100f).toInt()}%",
                        defaultValue = 0.35f,
                        modifier = Modifier.testTag("chain_damping_slider")
                    )
                    StudioProSlider(
                        label = "Return Strength",
                        value = activeChain.returnStrength,
                        valueRange = 0.0f..1.0f,
                        onValueChange = { v ->
                            onTunePhysicsChain(
                                activeChain.chainName, activeChain.swingLimitDeg, activeChain.twistLimitDeg,
                                activeChain.rootMass, activeChain.tipMass, activeChain.damping, v
                            )
                        },
                        accentColor = StudioSliderAccents.LightingRig,
                        valueText = "${(activeChain.returnStrength * 100f).toInt()}%",
                        defaultValue = 0.45f,
                        modifier = Modifier.testTag("chain_return_strength_slider")
                    )
                }
            }
        }

        // --- 4. Unified Bake to Timeline CTA ---
        OutlinedButton(
            onClick = onBakeCharacterPhysics,
            enabled = hasChar,
            border = BorderStroke(1.dp, if (hasChar) StudioCyan else HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("bake_character_physics_button")
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = if (hasChar) StudioCyan else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (hasChar) "Bake Character Cloth & Chains to Timeline" else "Select Character to Bake Cloth & Chains",
                color = if (hasChar) StudioCyan else TextMuted,
                maxLines = 1
            )
        }
    }
}
