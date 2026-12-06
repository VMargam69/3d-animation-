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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Phase 4A Universal Rigging Studio Cards:
 * 1. Offline Auto-Rig (6 Species) + Geodesic Voxel Binding (GVB) + Dual Quaternion Skin toggle.
 * 2. Bone Socket Attachment (Prop -> Character Bone with Offset Sliders).
 * 3. Procedural Creature Motion (Bone Wave, Wing Flap, Quadruped Walk).
 *
 * Uses strictly [StudioControlCard] and [StudioProSlider] for 60 FPS consistency.
 */
@Composable
fun Phase4AutoRigCard(
    node: SceneNode,
    onFitAutoRig: (AutoRigTemplate) -> Unit,
    onBindSkinGvb: () -> Unit,
    onToggleDualQuaternion: (Boolean) -> Unit
) {
    var selectedTemplate by remember(node.id) { mutableStateOf(AutoRigTemplate.HUMAN) }
    val hasMesh = node.mesh != null && node.mesh.vertices.isNotEmpty()
    val hasSkeleton = node.skeleton != null && node.skeleton.bones.isNotEmpty()

    StudioControlCard(
        title = "Offline Auto-Rig (6 Species)",
        accentColor = StudioCyan,
        modifier = Modifier.testTag("phase4_autorig_card")
    ) {
        Text(
            text = "Pick species, fit skeleton to mesh bounds, then bind with Geodesic Voxel weights.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AutoRigTemplate.entries, key = { it.name }) { tmpl ->
                StudioFilterChip(
                    label = tmpl.label,
                    selected = selectedTemplate == tmpl,
                    onClick = { selectedTemplate = tmpl },
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("autorig_species_${tmpl.name.lowercase()}")
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { onFitAutoRig(selectedTemplate) },
                enabled = hasMesh,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("autorig_fit_skeleton_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Fit Skeleton", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            OutlinedButton(
                onClick = onBindSkinGvb,
                enabled = hasMesh && hasSkeleton,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("autorig_bind_gvb_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, StudioCyan)
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Bind Skin (GVB)", style = MaterialTheme.typography.labelSmall, color = StudioCyan, maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Dual Quaternion Skin", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Text(
                    "Preserves shoulder & wrist volume during twist",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Switch(
                checked = node.useDualQuaternionSkinning,
                onCheckedChange = onToggleDualQuaternion,
                modifier = Modifier.testTag("autorig_dqs_switch")
            )
        }
    }
}

@Composable
fun Phase4BoneSocketCard(
    node: SceneNode,
    allNodes: List<SceneNode>,
    onAttachToBone: (targetCharNodeId: String, boneName: String, offsetPos: Vec3, offsetRot: Vec3, recordUndo: Boolean) -> Unit,
    onDetachFromBone: () -> Unit
) {
    val riggedTargets = remember(allNodes, node.id) {
        allNodes.filter { it.id != node.id && it.skeleton != null && it.skeleton.bones.isNotEmpty() }
    }
    val initialTargetId = node.attachedToNodeId?.takeIf { id -> riggedTargets.any { it.id == id } }
        ?: riggedTargets.firstOrNull()?.id
    var selectedTargetId by remember(node.id, riggedTargets.size) { mutableStateOf(initialTargetId) }
    val targetNode = riggedTargets.firstOrNull { it.id == selectedTargetId }
    val targetBones = targetNode?.skeleton?.bones.orEmpty()
    var selectedBoneName by remember(node.id, selectedTargetId, node.attachedBoneName) {
        mutableStateOf(
            node.attachedBoneName?.takeIf { bn -> targetBones.any { it.name.equals(bn, ignoreCase = true) || it.id.equals(bn, ignoreCase = true) } }
                ?: targetBones.firstOrNull { it.name.contains("RightHand", ignoreCase = true) || it.name.contains("Hand", ignoreCase = true) }?.name
                ?: targetBones.firstOrNull()?.name
                ?: "RightHand"
        )
    }

    var offX by remember(node.id, node.socketOffsetPos) { mutableFloatStateOf(node.socketOffsetPos.x) }
    var offY by remember(node.id, node.socketOffsetPos) { mutableFloatStateOf(node.socketOffsetPos.y) }
    var offZ by remember(node.id, node.socketOffsetPos) { mutableFloatStateOf(node.socketOffsetPos.z) }
    var rotX by remember(node.id, node.socketOffsetRot) { mutableFloatStateOf(node.socketOffsetRot.x) }
    var rotY by remember(node.id, node.socketOffsetRot) { mutableFloatStateOf(node.socketOffsetRot.y) }
    var rotZ by remember(node.id, node.socketOffsetRot) { mutableFloatStateOf(node.socketOffsetRot.z) }

    val isAttached = node.attachedToNodeId != null && !node.attachedBoneName.isNullOrBlank()

    StudioControlCard(
        title = "Bone Socket Attachment",
        accentColor = StudioSliderAccents.LightingRig,
        modifier = Modifier.testTag("phase4_socket_card")
    ) {
        if (riggedTargets.isEmpty()) {
            Text(
                text = "Add or Auto-Rig a character first to attach \"${node.name}\" to a moving bone.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            return@StudioControlCard
        }

        Text("Target Character", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(riggedTargets, key = { it.id }) { target ->
                StudioFilterChip(
                    label = target.name,
                    selected = target.id == selectedTargetId,
                    onClick = { selectedTargetId = target.id },
                    accentColor = StudioSliderAccents.LightingRig
                )
            }
        }

        if (targetBones.isNotEmpty()) {
            Text("Target Bone (${targetBones.size})", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(targetBones, key = { it.id }) { bone ->
                    StudioFilterChip(
                        label = bone.name,
                        selected = bone.name.equals(selectedBoneName, ignoreCase = true) || bone.id.equals(selectedBoneName, ignoreCase = true),
                        onClick = {
                            selectedBoneName = bone.name
                            if (isAttached && targetNode != null) {
                                onAttachToBone(targetNode.id, bone.name, Vec3(offX, offY, offZ), Vec3(rotX, rotY, rotZ), true)
                            }
                        },
                        accentColor = ElectricIndigo
                    )
                }
            }
        }

        StudioProSlider(
            label = "Offset X",
            value = offX,
            valueRange = -2f..2f,
            defaultValue = 0f,
            unit = "m",
            accentColor = StudioSliderAccents.TransformCamera,
            onValueChange = {
                offX = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(it, offY, offZ), Vec3(rotX, rotY, rotZ), false)
                }
            }
        )
        StudioProSlider(
            label = "Offset Y",
            value = offY,
            valueRange = -2f..2f,
            defaultValue = 0f,
            unit = "m",
            accentColor = StudioSliderAccents.TransformCamera,
            onValueChange = {
                offY = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(offX, it, offZ), Vec3(rotX, rotY, rotZ), false)
                }
            }
        )
        StudioProSlider(
            label = "Offset Z",
            value = offZ,
            valueRange = -2f..2f,
            defaultValue = 0f,
            unit = "m",
            accentColor = StudioSliderAccents.TransformCamera,
            onValueChange = {
                offZ = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(offX, offY, it), Vec3(rotX, rotY, rotZ), false)
                }
            }
        )
        StudioProSlider(
            label = "Rot X",
            value = rotX,
            valueRange = -180f..180f,
            defaultValue = 0f,
            unit = "°",
            accentColor = StudioSliderAccents.MaterialVfx,
            onValueChange = {
                rotX = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(offX, offY, offZ), Vec3(it, rotY, rotZ), false)
                }
            }
        )
        StudioProSlider(
            label = "Rot Y",
            value = rotY,
            valueRange = -180f..180f,
            defaultValue = 0f,
            unit = "°",
            accentColor = StudioSliderAccents.MaterialVfx,
            onValueChange = {
                rotY = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(offX, offY, offZ), Vec3(rotX, it, rotZ), false)
                }
            }
        )
        StudioProSlider(
            label = "Rot Z",
            value = rotZ,
            valueRange = -180f..180f,
            defaultValue = 0f,
            unit = "°",
            accentColor = StudioSliderAccents.MaterialVfx,
            onValueChange = {
                rotZ = it
                if (isAttached && targetNode != null) {
                    onAttachToBone(targetNode.id, selectedBoneName, Vec3(offX, offY, offZ), Vec3(rotX, rotY, it), false)
                }
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    targetNode?.let {
                        onAttachToBone(it.id, selectedBoneName, Vec3(offX, offY, offZ), Vec3(rotX, rotY, rotZ), true)
                    }
                },
                enabled = targetNode != null,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("socket_attach_button"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isAttached) "Update Socket" else "Attach", style = MaterialTheme.typography.labelSmall)
            }
            if (isAttached) {
                OutlinedButton(
                    onClick = onDetachFromBone,
                    modifier = Modifier
                        .height(42.dp)
                        .testTag("socket_detach_button"),
                    border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.7f))
                ) {
                    Icon(Icons.Rounded.LinkOff, contentDescription = "Detach", tint = DangerRed, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Detach", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                }
            }
        }
    }
}

@Composable
fun Phase4CreatureMotionCard(
    onApplyBoneWave: (bonePrefix: String, axis: String, amplitudeDeg: Float, speed: Float, phaseLag: Float) -> Unit,
    onApplyWingFlap: (amplitudeDeg: Float, speed: Float) -> Unit,
    onApplyQuadrupedWalk: (speed: Float, strideDeg: Float, bodyWeight: Float) -> Unit
) {
    var wavePrefix by remember { mutableStateOf("Spine") }
    var waveAxis by remember { mutableStateOf("Y") }
    var waveAmp by remember { mutableFloatStateOf(18f) }
    var waveSpeed by remember { mutableFloatStateOf(1.5f) }

    var wingAmp by remember { mutableFloatStateOf(35f) }
    var wingSpeed by remember { mutableFloatStateOf(2.0f) }

    var walkSpeed by remember { mutableFloatStateOf(1.0f) }
    var walkStride by remember { mutableFloatStateOf(24f) }
    var walkWeight by remember { mutableFloatStateOf(0.5f) }

    StudioControlCard(
        title = "Creature Motion Generators",
        accentColor = StudioSliderAccents.MaterialVfx,
        modifier = Modifier.testTag("phase4_creature_motion_card")
    ) {
        Text("Bone Wave (Snake / Tail / Tentacle)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("Spine", "Tail", "Tentacle_1", "Neck")) { prefix ->
                StudioFilterChip(
                    label = prefix,
                    selected = wavePrefix == prefix,
                    onClick = { wavePrefix = prefix },
                    accentColor = StudioSliderAccents.MaterialVfx
                )
            }
            items(listOf("X", "Y", "Z")) { ax ->
                StudioFilterChip(
                    label = "Axis $ax",
                    selected = waveAxis == ax,
                    onClick = { waveAxis = ax },
                    accentColor = StudioCyan
                )
            }
        }
        StudioProSlider(
            label = "Wave Amp",
            value = waveAmp,
            valueRange = 4f..60f,
            defaultValue = 18f,
            unit = "°",
            accentColor = StudioSliderAccents.MaterialVfx,
            onValueChange = { waveAmp = it }
        )
        StudioProSlider(
            label = "Wave Spd",
            value = waveSpeed,
            valueRange = 0.2f..5f,
            defaultValue = 1.5f,
            unit = "x",
            accentColor = StudioSliderAccents.MaterialVfx,
            onValueChange = { waveSpeed = it }
        )
        Button(
            onClick = { onApplyBoneWave(wavePrefix, waveAxis, waveAmp, waveSpeed, 0.6f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("creature_apply_bone_wave_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Icon(Icons.Rounded.Waves, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text("Apply Bone Wave", style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(4.dp))
        Text("Wing Flap (Bird / Dragon)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        StudioProSlider(
            label = "Flap Amp",
            value = wingAmp,
            valueRange = 10f..75f,
            defaultValue = 35f,
            unit = "°",
            accentColor = StudioCyan,
            onValueChange = { wingAmp = it }
        )
        StudioProSlider(
            label = "Flap Spd",
            value = wingSpeed,
            valueRange = 0.4f..6f,
            defaultValue = 2.0f,
            unit = "x",
            accentColor = StudioCyan,
            onValueChange = { wingSpeed = it }
        )
        OutlinedButton(
            onClick = { onApplyWingFlap(wingAmp, wingSpeed) },
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("creature_apply_wing_flap_button"),
            border = BorderStroke(1.dp, StudioCyan)
        ) {
            Text("Apply Wing Flap", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
        }

        Spacer(Modifier.height(4.dp))
        Text("Quadruped Walk (4-Leg Gait)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        StudioProSlider(
            label = "Walk Spd",
            value = walkSpeed,
            valueRange = 0.3f..4f,
            defaultValue = 1.0f,
            unit = "x",
            accentColor = StudioSliderAccents.WorldLandscape,
            onValueChange = { walkSpeed = it }
        )
        StudioProSlider(
            label = "Stride",
            value = walkStride,
            valueRange = 8f..50f,
            defaultValue = 24f,
            unit = "°",
            accentColor = StudioSliderAccents.WorldLandscape,
            onValueChange = { walkStride = it }
        )
        StudioProSlider(
            label = "Weight",
            value = walkWeight,
            valueRange = 0f..1.2f,
            defaultValue = 0.5f,
            accentColor = StudioSliderAccents.WorldLandscape,
            onValueChange = { walkWeight = it }
        )
        OutlinedButton(
            onClick = { onApplyQuadrupedWalk(walkSpeed, walkStride, walkWeight) },
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("creature_apply_quadruped_walk_button"),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Text("Apply Quadruped Walk", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
        }
    }
}
