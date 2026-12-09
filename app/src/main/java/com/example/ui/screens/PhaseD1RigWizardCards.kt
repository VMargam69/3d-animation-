package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.model.CalibratePreviewMotion
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.RigWizardStep
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import com.example.engine.model.WeightPaintBrush
import com.example.engine.model.WeightPaintConfig
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val PinCenterGold = Color(0xFFFAC224)
private val PinRightGreen = Color(0xFF33E073)
private val PinLeftCyan = Color(0xFF22D3EE)

/**
 * Phase D1 — Guided 6-Step Character & 5-Finger Hand Rig Wizard + Visual Joint Guide +
 * Calibrate Pose Offset + Live 3D Weight Paint Studio Card.
 */
@Composable
fun PhaseD1GuidedRigWizardCard(
    node: SceneNode,
    selectedBoneId: String?,
    currentStep: RigWizardStep,
    jointPlacementMode: JointPlacementMode,
    symmetryEnabled: Boolean,
    poseOffsetBodyPart: PoseOffsetBodyPart,
    poseOffsetMirror: Boolean,
    weightPaintConfig: WeightPaintConfig,
    onSelectStep: (RigWizardStep) -> Unit,
    onAttachHumanoidRig: () -> Unit,
    onSelectBone: (String) -> Unit,
    onSetJointPlacementMode: (JointPlacementMode) -> Unit,
    onSetSymmetry: (Boolean) -> Unit,
    onSnapJoint: (jointName: String?, placement: JointPlacementMode, snapToCenter: Boolean, mirror: Boolean) -> Unit,
    onMirrorBodyJoints: (leftToRight: Boolean) -> Unit,
    onRigHandFingers: (fingerCount: Int, mirror: Boolean, thumbAngleDeg: Float) -> Unit,
    onApplyPreviewMotion: (CalibratePreviewMotion) -> Unit,
    onSetPoseOffsetBodyPart: (PoseOffsetBodyPart) -> Unit,
    onSetPoseOffsetMirror: (Boolean) -> Unit,
    onCalibratePoseOffset: (bodyPart: PoseOffsetBodyPart, x: Float, y: Float, z: Float, mirror: Boolean, recordUndo: Boolean) -> Unit,
    onResetPoseOffset: (bodyPart: PoseOffsetBodyPart, mirror: Boolean) -> Unit,
    onResetAllPoseOffsets: () -> Unit,
    onUpdateWeightPaintConfig: ((WeightPaintConfig) -> WeightPaintConfig) -> Unit,
    onSetWeightHeatmapEnabled: (Boolean, String?) -> Unit,
    onApplyBrushAtActiveJoint: () -> Unit,
    onOpenPoseLibrary: () -> Unit
) {
    val quickStats = remember(node.id, node.mesh?.version, node.skeleton?.bones?.size, node.transform.scale) {
        GuidedRigAndWeightPaintEngine.computeMeshQuickStats(node)
    }

    StudioControlCard(
        title = "Guided Rig & Weight Paint",
        accentColor = StudioSliderAccents.LightingRig
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoFixHigh,
                contentDescription = null,
                tint = StudioSliderAccents.LightingRig,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Step ${currentStep.stepNumber}/6 • ${currentStep.label} • ${quickStats.boneCount}/${SkeletonData.MAX_BONES} bones",
                style = MaterialTheme.typography.labelSmall,
                color = StudioSliderAccents.LabelText
            )
        }
        // Compact 6-Step Guided Wizard Rail
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rig_wizard_step_rail"),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(RigWizardStep.entries) { step ->
                StudioFilterChip(
                    selected = currentStep == step,
                    onClick = { onSelectStep(step) },
                    label = step.shortLabel,
                    modifier = Modifier.testTag("rig_wizard_step_${step.name.lowercase()}")
                )
            }
        }

        HorizontalDivider(color = HairlineBorder)

        when (currentStep) {
            RigWizardStep.SELECT -> WizardStepSelectContent(
                node = node,
                stats = quickStats,
                onAttachHumanoidRig = onAttachHumanoidRig,
                onNextStep = { onSelectStep(RigWizardStep.RIG_BODY) }
            )

            RigWizardStep.RIG_BODY -> WizardStepRigBodyContent(
                node = node,
                selectedBoneId = selectedBoneId,
                jointPlacementMode = jointPlacementMode,
                symmetryEnabled = symmetryEnabled,
                onSelectBone = onSelectBone,
                onSetJointPlacementMode = onSetJointPlacementMode,
                onSetSymmetry = onSetSymmetry,
                onSnapJoint = onSnapJoint,
                onMirrorBodyJoints = onMirrorBodyJoints,
                onNextStep = { onSelectStep(RigWizardStep.RIG_HAND) }
            )

            RigWizardStep.RIG_HAND -> WizardStepRigHandContent(
                node = node,
                symmetryEnabled = symmetryEnabled,
                onSetSymmetry = onSetSymmetry,
                onRigHandFingers = onRigHandFingers,
                onNextStep = { onSelectStep(RigWizardStep.CALIBRATE) }
            )

            RigWizardStep.CALIBRATE -> WizardStepCalibrateContent(
                node = node,
                bodyPart = poseOffsetBodyPart,
                mirror = poseOffsetMirror,
                onApplyPreviewMotion = onApplyPreviewMotion,
                onSetBodyPart = onSetPoseOffsetBodyPart,
                onSetMirror = onSetPoseOffsetMirror,
                onCalibratePoseOffset = onCalibratePoseOffset,
                onResetPoseOffset = onResetPoseOffset,
                onResetAllPoseOffsets = onResetAllPoseOffsets,
                onNextStep = { onSelectStep(RigWizardStep.WEIGHT_PAINT) }
            )

            RigWizardStep.WEIGHT_PAINT -> WizardStepWeightPaintContent(
                node = node,
                selectedBoneId = selectedBoneId,
                config = weightPaintConfig,
                onSelectBone = onSelectBone,
                onUpdateConfig = onUpdateWeightPaintConfig,
                onSetHeatmapEnabled = onSetWeightHeatmapEnabled,
                onApplyBrushAtActiveJoint = onApplyBrushAtActiveJoint,
                onNextStep = { onSelectStep(RigWizardStep.ANIMATE) }
            )

            RigWizardStep.ANIMATE -> WizardStepAnimateContent(
                node = node,
                stats = quickStats,
                onOpenPoseLibrary = onOpenPoseLibrary,
                onBackToWeightPaint = { onSelectStep(RigWizardStep.WEIGHT_PAINT) },
                onBackToCalibrate = { onSelectStep(RigWizardStep.CALIBRATE) }
            )
        }
    }
}

@Composable
private fun WizardStepSelectContent(
    node: SceneNode,
    stats: GuidedRigAndWeightPaintEngine.MeshQuickStats,
    onAttachHumanoidRig: () -> Unit,
    onNextStep: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Character Target: ${node.name}",
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WizardMetricTile(
                label = "Total Tris",
                value = String.format(Locale.US, "%,d", stats.triangleCount),
                modifier = Modifier.weight(1f).testTag("rig_wizard_metric_tris")
            )
            WizardMetricTile(
                label = "Height",
                value = String.format(Locale.US, "%.0fcm / %.1f\"", stats.heightCm, stats.heightInches),
                modifier = Modifier.weight(1.25f).testTag("rig_wizard_metric_height")
            )
            WizardMetricTile(
                label = "Bones",
                value = "${stats.boneCount}/${SkeletonData.MAX_BONES}",
                modifier = Modifier.weight(0.85f).testTag("rig_wizard_metric_bones")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (stats.boneCount == 0) {
                Button(
                    onClick = onAttachHumanoidRig,
                    modifier = Modifier.weight(1f).testTag("rig_wizard_autofit_body_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) {
                    Text("Auto-Fit Body Rig")
                }
            }
            OutlinedButton(
                onClick = onNextStep,
                modifier = Modifier.weight(1f).testTag("rig_wizard_next_to_body_btn")
            ) {
                Text("Next: Rig Body →")
            }
        }
    }
}

@Composable
private fun WizardStepRigBodyContent(
    node: SceneNode,
    selectedBoneId: String?,
    jointPlacementMode: JointPlacementMode,
    symmetryEnabled: Boolean,
    onSelectBone: (String) -> Unit,
    onSetJointPlacementMode: (JointPlacementMode) -> Unit,
    onSetSymmetry: (Boolean) -> Unit,
    onSnapJoint: (String?, JointPlacementMode, Boolean, Boolean) -> Unit,
    onMirrorBodyJoints: (Boolean) -> Unit,
    onNextStep: () -> Unit
) {
    val guideInfo = remember(selectedBoneId) {
        GuidedRigAndWeightPaintEngine.guideInfoForBone(selectedBoneId)
    }
    val bones = node.skeleton?.bones.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Color-Coded Joint Pin Legend (Amber/Gold = Center, Green = Right, Cyan = Left)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PinColorDotLegend("Center", PinCenterGold)
                PinColorDotLegend("Right", PinRightGreen)
                PinColorDotLegend("Left", PinLeftCyan)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Symmetry", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = symmetryEnabled,
                    onCheckedChange = onSetSymmetry,
                    modifier = Modifier.testTag("rig_wizard_body_symmetry_switch")
                )
            }
        }

        // Visual Joint Placement Guide Card (Canvas Anatomical Silhouette + 1-Line Helper Tip)
        VisualBodyJointGuideCard(guideInfo = guideInfo)

        if (bones.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(bones.take(20), key = { it.id }) { bone ->
                    StudioFilterChip(
                        selected = bone.id == selectedBoneId,
                        onClick = { onSelectBone(bone.id) },
                        label = bone.name,
                        modifier = Modifier.testTag("rig_wizard_body_bone_${bone.id}")
                    )
                }
            }
        }

        // Joint Placement Mode: Midpoint vs Front Part
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Placement", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            JointPlacementMode.entries.forEach { mode ->
                StudioFilterChip(
                    selected = jointPlacementMode == mode,
                    onClick = { onSetJointPlacementMode(mode) },
                    label = mode.label,
                    modifier = Modifier.testTag("rig_wizard_placement_${mode.name.lowercase()}")
                )
            }
        }

        // Snap & Mirror Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { onSnapJoint(selectedBoneId, jointPlacementMode, false, symmetryEnabled) },
                modifier = Modifier.weight(1f).testTag("rig_wizard_snap_joint_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Snap Joint", maxLines = 1)
            }
            OutlinedButton(
                onClick = { onSnapJoint(selectedBoneId, jointPlacementMode, true, false) },
                modifier = Modifier.weight(1f).testTag("rig_wizard_snap_center_btn")
            ) {
                Text("Center X=0", maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { onMirrorBodyJoints(true) },
                modifier = Modifier.weight(1f).testTag("rig_wizard_mirror_lr_btn")
            ) {
                Text("Mirror L→R", maxLines = 1)
            }
            OutlinedButton(
                onClick = { onMirrorBodyJoints(false) },
                modifier = Modifier.weight(1f).testTag("rig_wizard_mirror_rl_btn")
            ) {
                Text("Mirror R→L", maxLines = 1)
            }
            OutlinedButton(
                onClick = onNextStep,
                modifier = Modifier.weight(1f).testTag("rig_wizard_next_to_hand_btn")
            ) {
                Text("Hand →", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WizardStepRigHandContent(
    node: SceneNode,
    symmetryEnabled: Boolean,
    onSetSymmetry: (Boolean) -> Unit,
    onRigHandFingers: (Int, Boolean, Float) -> Unit,
    onNextStep: () -> Unit
) {
    var fingerCount by remember(node.id, node.handFingerCount) {
        mutableIntStateOf(if (node.handFingerCount in 2..5) node.handFingerCount else 5)
    }
    var thumbAngleDeg by remember(node.id, node.thumbAngleDeg) {
        mutableFloatStateOf(node.thumbAngleDeg.coerceIn(-75f, 75f))
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.PanTool, contentDescription = "Hand Rig", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Text("5-Finger Hand Rig", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mirror L/R", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = symmetryEnabled,
                    onCheckedChange = onSetSymmetry,
                    modifier = Modifier.testTag("rig_wizard_hand_symmetry_switch")
                )
            }
        }

        // Visual 5-Finger Hand Placement Diagram
        VisualHandJointGuideCard(fingerCount = fingerCount, thumbAngleDeg = thumbAngleDeg)

        // Finger Count Selector (2..5)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Fingers", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            (2..5).forEach { count ->
                StudioFilterChip(
                    selected = fingerCount == count,
                    onClick = { fingerCount = count },
                    label = "$count",
                    modifier = Modifier.testTag("rig_wizard_finger_count_$count")
                )
            }
            Spacer(Modifier.weight(1f))
            val plannedBones = fingerCount * 3 * (if (symmetryEnabled) 2 else 1)
            Text(
                text = "+$plannedBones bones",
                style = MaterialTheme.typography.labelSmall,
                color = StudioCyan
            )
        }

        StudioProSlider(
            label = "Thumb Angle",
            value = thumbAngleDeg,
            onValueChange = { thumbAngleDeg = it },
            valueRange = -75f..75f,
            valueText = String.format(Locale.US, "%+.0f°", thumbAngleDeg),
            accentColor = StudioSliderAccents.TransformCamera,
            modifier = Modifier.testTag("rig_wizard_thumb_angle_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onRigHandFingers(fingerCount, symmetryEnabled, thumbAngleDeg) },
                modifier = Modifier.weight(1.2f).testTag("rig_wizard_generate_hand_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Rig $fingerCount-Finger Hand")
            }
            OutlinedButton(
                onClick = onNextStep,
                modifier = Modifier.weight(0.8f).testTag("rig_wizard_next_to_calibrate_btn")
            ) {
                Text("Calibrate →")
            }
        }
    }
}

@Composable
private fun WizardStepCalibrateContent(
    node: SceneNode,
    bodyPart: PoseOffsetBodyPart,
    mirror: Boolean,
    onApplyPreviewMotion: (CalibratePreviewMotion) -> Unit,
    onSetBodyPart: (PoseOffsetBodyPart) -> Unit,
    onSetMirror: (Boolean) -> Unit,
    onCalibratePoseOffset: (PoseOffsetBodyPart, Float, Float, Float, Boolean, Boolean) -> Unit,
    onResetPoseOffset: (PoseOffsetBodyPart, Boolean) -> Unit,
    onResetAllPoseOffsets: () -> Unit,
    onNextStep: () -> Unit
) {
    val activeKey = bodyPart.centerBoneIds.firstOrNull()
        ?: bodyPart.rightBoneIds.firstOrNull()
        ?: "r_upper_arm"
    val existingOffset = node.poseOffsets[activeKey]
        ?: node.skeleton?.findBone(activeKey)?.let { node.poseOffsets[it.id] }
        ?: Vec3.ZERO

    var offX by remember(node.id, bodyPart, existingOffset.x) { mutableFloatStateOf(existingOffset.x) }
    var offY by remember(node.id, bodyPart, existingOffset.y) { mutableFloatStateOf(existingOffset.y) }
    var offZ by remember(node.id, bodyPart, existingOffset.z) { mutableFloatStateOf(existingOffset.z) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Preview Motion Test", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CalibratePreviewMotion.entries) { motion ->
                StudioFilterChip(
                    selected = false,
                    onClick = { onApplyPreviewMotion(motion) },
                    label = motion.label,
                    modifier = Modifier.testTag("rig_wizard_preview_${motion.name.lowercase()}")
                )
            }
        }

        HorizontalDivider(color = HairlineBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Tune, contentDescription = "Pose Offset", tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Text("Calibrate Pose Offset", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mirror", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = mirror,
                    onCheckedChange = onSetMirror,
                    modifier = Modifier.testTag("rig_wizard_pose_offset_mirror_switch")
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PoseOffsetBodyPart.entries) { part ->
                StudioFilterChip(
                    selected = bodyPart == part,
                    onClick = { onSetBodyPart(part) },
                    label = part.label,
                    modifier = Modifier.testTag("rig_wizard_offset_part_${part.name.lowercase()}")
                )
            }
        }

        StudioProSlider(
            label = "${bodyPart.label} Offset X",
            value = offX,
            onValueChange = { next ->
                offX = next
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, false)
            },
            onValueChangeFinished = {
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, true)
            },
            valueRange = -60f..60f,
            valueText = String.format(Locale.US, "%+.0f°", offX),
            accentColor = StudioSliderAccents.MaterialVfx,
            modifier = Modifier.testTag("rig_wizard_pose_offset_x_slider")
        )
        StudioProSlider(
            label = "${bodyPart.label} Offset Y",
            value = offY,
            onValueChange = { next ->
                offY = next
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, false)
            },
            onValueChangeFinished = {
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, true)
            },
            valueRange = -60f..60f,
            valueText = String.format(Locale.US, "%+.0f°", offY),
            accentColor = StudioSliderAccents.WorldLandscape,
            modifier = Modifier.testTag("rig_wizard_pose_offset_y_slider")
        )
        StudioProSlider(
            label = "${bodyPart.label} Offset Z",
            value = offZ,
            onValueChange = { next ->
                offZ = next
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, false)
            },
            onValueChangeFinished = {
                onCalibratePoseOffset(bodyPart, offX, offY, offZ, mirror, true)
            },
            valueRange = -60f..60f,
            valueText = String.format(Locale.US, "%+.0f°", offZ),
            accentColor = StudioSliderAccents.TransformCamera,
            modifier = Modifier.testTag("rig_wizard_pose_offset_z_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = {
                    offX = 0f; offY = 0f; offZ = 0f
                    onResetPoseOffset(bodyPart, mirror)
                },
                modifier = Modifier.weight(1f).testTag("rig_wizard_reset_offset_btn")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset Offset", modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    offX = 0f; offY = 0f; offZ = 0f
                    onResetAllPoseOffsets()
                },
                modifier = Modifier.weight(1f).testTag("rig_wizard_reset_all_offsets_btn")
            ) {
                Text("Reset All", maxLines = 1)
            }
            Button(
                onClick = onNextStep,
                modifier = Modifier.weight(1f).testTag("rig_wizard_next_to_paint_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Paint →", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WizardStepWeightPaintContent(
    node: SceneNode,
    selectedBoneId: String?,
    config: WeightPaintConfig,
    onSelectBone: (String) -> Unit,
    onUpdateConfig: ((WeightPaintConfig) -> WeightPaintConfig) -> Unit,
    onSetHeatmapEnabled: (Boolean, String?) -> Unit,
    onApplyBrushAtActiveJoint: () -> Unit,
    onNextStep: () -> Unit
) {
    val bones = node.skeleton?.bones.orEmpty()
    val activeBoneId = config.activeBoneId ?: selectedBoneId ?: bones.firstOrNull()?.id

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Heatmap Toggle Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Brush, contentDescription = "Weight Paint", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Text("3D Weight Heatmap", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            }
            Switch(
                checked = config.enabled || node.weightHeatmapEnabled,
                onCheckedChange = { onSetHeatmapEnabled(it, activeBoneId) },
                modifier = Modifier.testTag("rig_wizard_weight_heatmap_switch")
            )
        }

        // Exact 5-Stop Weight Heatmap Legend Bar (Blue 0.0 -> Cyan 0.25 -> Green 0.5 -> Yellow 0.75 -> Red 1.0)
        WeightHeatmapLegendBar()

        // Active Bone Selection Rail
        if (bones.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(bones, key = { it.id }) { bone ->
                    StudioFilterChip(
                        selected = bone.id == activeBoneId,
                        onClick = {
                            onSelectBone(bone.id)
                            onUpdateConfig { it.copy(activeBoneId = bone.id, enabled = true) }
                        },
                        label = bone.name,
                        modifier = Modifier.testTag("weight_paint_bone_${bone.id}")
                    )
                }
            }
        }

        // 5 Interactive Weight Brushes
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(WeightPaintBrush.entries) { brush ->
                StudioFilterChip(
                    selected = config.brush == brush,
                    onClick = { onUpdateConfig { it.copy(brush = brush) } },
                    label = brush.label,
                    modifier = Modifier.testTag("weight_paint_brush_${brush.name.lowercase()}")
                )
            }
        }

        // Brush Sliders (100% StudioProSlider)
        StudioProSlider(
            label = "Brush Size",
            value = config.radius,
            onValueChange = { r -> onUpdateConfig { it.copy(radius = r) } },
            valueRange = 0.04f..0.80f,
            valueText = String.format(Locale.US, "%.2fm", config.radius),
            accentColor = StudioSliderAccents.TransformCamera,
            modifier = Modifier.testTag("weight_paint_radius_slider")
        )
        StudioProSlider(
            label = "Strength",
            value = config.strength,
            onValueChange = { s -> onUpdateConfig { it.copy(strength = s) } },
            valueRange = 0.05f..1.0f,
            valueText = String.format(Locale.US, "%.0f%%", config.strength * 100f),
            accentColor = StudioSliderAccents.LightingRig,
            modifier = Modifier.testTag("weight_paint_strength_slider")
        )
        StudioProSlider(
            label = "Target Weight",
            value = config.targetWeight,
            onValueChange = { w -> onUpdateConfig { it.copy(targetWeight = w) } },
            valueRange = 0.0f..1.0f,
            valueText = String.format(Locale.US, "%.2f", config.targetWeight),
            accentColor = StudioSliderAccents.MaterialVfx,
            modifier = Modifier.testTag("weight_paint_target_slider")
        )

        // Auto-Normalize + X-Symmetry Toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-Normalize", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = config.autoNormalize,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(autoNormalize = v) } },
                    modifier = Modifier.testTag("weight_paint_autonorm_switch")
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("X-Symmetry", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = config.symmetry,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(symmetry = v) } },
                    modifier = Modifier.testTag("weight_paint_symmetry_switch")
                )
            }
        }

        Text(
            text = "Touch & drag directly on the 3D character mesh to paint live weights (2-finger pinch still zooms/pans).",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onApplyBrushAtActiveJoint,
                modifier = Modifier.weight(1.2f).testTag("weight_paint_apply_joint_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Paint at Joint")
            }
            OutlinedButton(
                onClick = onNextStep,
                modifier = Modifier.weight(0.8f).testTag("rig_wizard_next_to_animate_btn")
            ) {
                Text("Animate →")
            }
        }
    }
}

@Composable
private fun WizardStepAnimateContent(
    node: SceneNode,
    stats: GuidedRigAndWeightPaintEngine.MeshQuickStats,
    onOpenPoseLibrary: () -> Unit,
    onBackToWeightPaint: () -> Unit,
    onBackToCalibrate: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "Ready to Animate", tint = PinRightGreen, modifier = Modifier.size(18.dp))
            Text(
                text = "Character Ready for Animation",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
        }
        Text(
            text = "${stats.boneCount} bones • ${if (node.handFingerCount > 0) "${node.handFingerCount}-finger hands" else "body rig"} • ${node.poseOffsets.size} calibrated offsets • DQS active.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onOpenPoseLibrary,
                modifier = Modifier.weight(1.2f).testTag("rig_wizard_open_poses_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Pose & Motion Library")
            }
            OutlinedButton(
                onClick = onBackToWeightPaint,
                modifier = Modifier.weight(0.9f).testTag("rig_wizard_back_paint_btn")
            ) {
                Text("Weights")
            }
            OutlinedButton(
                onClick = onBackToCalibrate,
                modifier = Modifier.weight(0.9f).testTag("rig_wizard_back_calibrate_btn")
            ) {
                Text("Calibrate")
            }
        }
    }
}

@Composable
private fun WizardMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun PinColorDotLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun VisualBodyJointGuideCard(guideInfo: GuidedRigAndWeightPaintEngine.JointGuideInfo) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rig_wizard_visual_joint_guide"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(
                modifier = Modifier
                    .size(width = 76.dp, height = 96.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0E131F))
            ) {
                val w = size.width
                val h = size.height
                val silColor = Color(0xFF334155)
                // Clean anatomical humanoid wireframe reference
                drawCircle(color = silColor, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.13f), style = Stroke(2f))
                drawLine(silColor, Offset(w * 0.50f, h * 0.21f), Offset(w * 0.50f, h * 0.50f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                drawLine(silColor, Offset(w * 0.32f, h * 0.26f), Offset(w * 0.68f, h * 0.26f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                drawLine(silColor, Offset(w * 0.32f, h * 0.26f), Offset(w * 0.15f, h * 0.52f), strokeWidth = 2.2f, cap = StrokeCap.Round)
                drawLine(silColor, Offset(w * 0.68f, h * 0.26f), Offset(w * 0.85f, h * 0.52f), strokeWidth = 2.2f, cap = StrokeCap.Round)
                drawLine(silColor, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.40f, h * 0.90f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                drawLine(silColor, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.60f, h * 0.90f), strokeWidth = 2.4f, cap = StrokeCap.Round)

                // Color-coded landmarks: Gold Center, Cyan Left, Green Right
                val centerPts = listOf(Offset(0.50f, 0.12f), Offset(0.50f, 0.20f), Offset(0.50f, 0.34f), Offset(0.50f, 0.50f))
                val leftPts = listOf(Offset(0.33f, 0.25f), Offset(0.22f, 0.38f), Offset(0.14f, 0.52f), Offset(0.41f, 0.71f), Offset(0.40f, 0.90f))
                val rightPts = listOf(Offset(0.67f, 0.25f), Offset(0.78f, 0.38f), Offset(0.86f, 0.52f), Offset(0.59f, 0.71f), Offset(0.60f, 0.90f))

                centerPts.forEach { p -> drawCircle(PinCenterGold, 3.2f, Offset(p.x * w, p.y * h)) }
                leftPts.forEach { p -> drawCircle(PinLeftCyan, 3.2f, Offset(p.x * w, p.y * h)) }
                rightPts.forEach { p -> drawCircle(PinRightGreen, 3.2f, Offset(p.x * w, p.y * h)) }

                // Highlighted active joint reticle
                val activeCenter = Offset(guideInfo.diagramNormX * w, guideInfo.diagramNormY * h)
                drawCircle(Color.White.copy(alpha = 0.28f), 9.5f, activeCenter)
                drawCircle(Color.White, 6.2f, activeCenter, style = Stroke(2f))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(guideInfo.title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Text(guideInfo.helperTip, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun VisualHandJointGuideCard(fingerCount: Int, thumbAngleDeg: Float) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rig_wizard_visual_hand_guide"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(
                modifier = Modifier
                    .size(width = 88.dp, height = 84.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0E131F))
            ) {
                val w = size.width
                val h = size.height
                val wrist = Offset(w * 0.52f, h * 0.86f)
                val palmTop = Offset(w * 0.52f, h * 0.52f)
                drawLine(PinCenterGold, wrist, palmTop, strokeWidth = 3f, cap = StrokeCap.Round)
                drawCircle(PinCenterGold, 4f, wrist)

                // Thumb branch rotated by thumbAngleDeg
                val tRad = (thumbAngleDeg.coerceIn(-75f, 75f) * PI / 180.0).toFloat()
                val thumbBase = Offset(w * 0.36f, h * 0.68f)
                drawLine(PinRightGreen, wrist, thumbBase, strokeWidth = 2f)
                var prev = thumbBase
                val tDir = Offset(-sin(tRad.coerceAtLeast(0.25f)) * 0.85f - 0.35f, -cos(tRad) * 0.75f)
                for (p in 1..3) {
                    val next = Offset(prev.x + tDir.x * w * 0.10f, prev.y + tDir.y * h * 0.11f)
                    drawLine(PinLeftCyan, prev, next, strokeWidth = 2.2f, cap = StrokeCap.Round)
                    drawCircle(Color.White, 2.8f, next)
                    prev = next
                }

                // Remaining non-thumb fingers (1..4)
                val nonThumb = (fingerCount - 1).coerceAtLeast(1)
                for (f in 0 until nonThumb) {
                    val frac = if (nonThumb == 1) 0.5f else f.toFloat() / (nonThumb - 1).toFloat()
                    val baseX = w * (0.36f + frac * 0.44f)
                    val baseY = h * 0.50f
                    var cur = Offset(baseX, baseY)
                    drawLine(PinRightGreen.copy(alpha = 0.7f), wrist, cur, strokeWidth = 1.6f)
                    drawCircle(PinRightGreen, 3f, cur)
                    val splayX = (frac - 0.5f) * w * 0.08f
                    val stepY = h * (0.11f - kotlin.math.abs(frac - 0.35f) * 0.025f)
                    for (p in 1..3) {
                        val next = Offset(cur.x + splayX * 0.35f, cur.y - stepY)
                        drawLine(PinLeftCyan, cur, next, strokeWidth = 2.2f, cap = StrokeCap.Round)
                        drawCircle(Color.White, 2.6f, next)
                        cur = next
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$fingerCount-Finger Articulated Rig", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Text(
                    "Builds 3 phalanx joints per finger + oriented thumb with automatic fingertip-to-palm skin weights.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun WeightHeatmapLegendBar() {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFF0026FF), // 0.00 Blue
                            Color(0xFF00E5FF), // 0.25 Cyan
                            Color(0xFF1AEB40), // 0.50 Green
                            Color(0xFFFFEB14), // 0.75 Yellow
                            Color(0xFFFF1F0F)  // 1.00 Red
                        )
                    )
                )
                .testTag("weight_paint_heatmap_legend")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0.00", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text("0.25", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text("0.50", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text("0.75", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text("1.00", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
    }
}
