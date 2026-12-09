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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.animation.AutoRigEngine
import com.example.engine.animation.IkChainKind
import com.example.engine.animation.InbetweenStyle
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private val QUICK_IK_CHAINS = listOf(
    IkChainKind.L_ARM,
    IkChainKind.R_ARM,
    IkChainKind.L_LEG,
    IkChainKind.R_LEG,
    IkChainKind.TAIL,
    IkChainKind.SPINE
)

/**
 * Compact Rig Tab card for Scriptable 2-Bone & FABRIK IK Target Solving, Limb Pinning / Foot-Lock,
 * Smart Motion In-Betweening, and Auto-Rig Quality Gate Verification.
 *
 * Uses strictly [StudioControlCard] and [StudioProSlider] with zero blur and zero overlap.
 */
@Composable
fun Phase5IkAndPinCard(
    node: SceneNode,
    onSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit,
    onLiveSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit = onSolveIkTarget,
    onPinLimb: (chain: IkChainKind, pinWorld: Vec3) -> Unit,
    onClearLimbPin: (chain: IkChainKind) -> Unit = {},
    onResetPose: () -> Unit = {},
    onGenerateInbetween: (style: InbetweenStyle, arcHeight: Float) -> Unit,
    onVerifyRig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boneCount = node.skeleton?.bones?.size ?: 0
    if (boneCount == 0) return

    var selectedChain by remember(node.id) { mutableStateOf(IkChainKind.R_ARM) }
    var targetX by remember(node.id) { mutableFloatStateOf(node.transform.position.x + 0.35f) }
    var targetY by remember(node.id) { mutableFloatStateOf(node.transform.position.y + 1.15f) }
    var targetZ by remember(node.id) { mutableFloatStateOf(node.transform.position.z + 0.45f) }
    var selectedStyle by remember(node.id) { mutableStateOf(InbetweenStyle.ANTICIPATION) }
    var arcHeight by remember(node.id) { mutableFloatStateOf(0.15f) }
    var lastAuditText by remember(node.id, boneCount) { mutableStateOf<String?>(null) }

    StudioControlCard(
        title = "IK Target & Limb Pin (${node.name})",
        accentColor = StudioCyan,
        modifier = modifier.testTag("phase5_ik_pin_card")
    ) {
        Text(
            text = "2-Bone Analytical + FABRIK Chain IK • Live 3D Skinning",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        Text("IK Chain", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(QUICK_IK_CHAINS) { chain ->
                StudioFilterChip(
                    label = chain.shortLabel,
                    selected = selectedChain == chain,
                    onClick = {
                        selectedChain = chain
                        // Pre-fill ergonomic target defaults per limb type
                        when (chain) {
                            IkChainKind.L_ARM -> {
                                targetX = node.transform.position.x - 0.35f
                                targetY = node.transform.position.y + 1.15f
                                targetZ = node.transform.position.z + 0.45f
                            }
                            IkChainKind.R_ARM -> {
                                targetX = node.transform.position.x + 0.35f
                                targetY = node.transform.position.y + 1.15f
                                targetZ = node.transform.position.z + 0.45f
                            }
                            IkChainKind.L_LEG -> {
                                targetX = node.transform.position.x - 0.16f
                                targetY = node.transform.position.y
                                targetZ = node.transform.position.z
                            }
                            IkChainKind.R_LEG -> {
                                targetX = node.transform.position.x + 0.16f
                                targetY = node.transform.position.y
                                targetZ = node.transform.position.z
                            }
                            else -> {
                                targetX = node.transform.position.x
                                targetY = node.transform.position.y + 0.90f
                                targetZ = node.transform.position.z - 0.60f
                            }
                        }
                    },
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("phase5_ik_chain_${chain.name}")
                )
            }
        }

        StudioProSlider(
            label = "Target X",
            value = targetX,
            valueRange = -3.0f..3.0f,
            defaultValue = 0.0f,
            unit = "m",
            accentColor = DangerRed,
            onValueChange = {
                targetX = it
                onLiveSolveIkTarget(selectedChain, Vec3(targetX, targetY, targetZ))
            }
        )
        StudioProSlider(
            label = "Target Y",
            value = targetY,
            valueRange = 0.0f..3.0f,
            defaultValue = 1.15f,
            unit = "m",
            accentColor = KeyframeAmber,
            onValueChange = {
                targetY = it
                onLiveSolveIkTarget(selectedChain, Vec3(targetX, targetY, targetZ))
            }
        )
        StudioProSlider(
            label = "Target Z",
            value = targetZ,
            valueRange = -3.0f..3.0f,
            defaultValue = 0.45f,
            unit = "m",
            accentColor = StudioCyan,
            onValueChange = {
                targetZ = it
                onLiveSolveIkTarget(selectedChain, Vec3(targetX, targetY, targetZ))
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { onSolveIkTarget(selectedChain, Vec3(targetX, targetY, targetZ)) },
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("phase5_solve_ik_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.GpsFixed, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Solve IK", style = MaterialTheme.typography.labelSmall)
            }

            OutlinedButton(
                onClick = { onPinLimb(selectedChain, Vec3(targetX, targetY, targetZ)) },
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("phase5_pin_limb_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, StudioCyan)
            ) {
                Icon(Icons.Rounded.PushPin, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Pin Foot/Hand", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { onClearLimbPin(selectedChain) },
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .testTag("phase5_clear_pin_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Text("Clear Pin", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }

            OutlinedButton(
                onClick = onResetPose,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .testTag("phase5_reset_pose_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.65f))
            ) {
                Text("Reset Pose", style = MaterialTheme.typography.labelSmall, color = DangerRed)
            }
        }

        HorizontalDivider(color = HairlineBorder)

        Text("Smart Motion In-Between", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(InbetweenStyle.entries) { style ->
                StudioFilterChip(
                    label = style.label,
                    selected = selectedStyle == style,
                    onClick = { selectedStyle = style },
                    accentColor = KeyframeAmber,
                    modifier = Modifier.testTag("phase5_inbetween_${style.name}")
                )
            }
        }

        StudioProSlider(
            label = "Arc",
            value = arcHeight,
            valueRange = 0.0f..0.8f,
            defaultValue = 0.15f,
            unit = "m",
            accentColor = KeyframeAmber,
            onValueChange = { arcHeight = it }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { onGenerateInbetween(selectedStyle, arcHeight) },
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("phase5_inbetween_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("In-Between", style = MaterialTheme.typography.labelSmall)
            }

            OutlinedButton(
                onClick = {
                    val report = AutoRigEngine.verifyRig(node)
                    lastAuditText = String.format(
                        Locale.US,
                        "%s • %db • OOB:%d • Sym:%.1fmm • Foot:%.1fmm",
                        if (report.isClean) "PASS" else "CHECK",
                        report.boneCount,
                        report.outOfBoundsJointCount,
                        report.symmetryDeltaMm,
                        report.groundFootDeltaMm
                    )
                    onVerifyRig()
                },
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("phase5_verify_rig_button"),
                contentPadding = PaddingValues(horizontal = 8.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Verify Rig", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
        }

        if (lastAuditText != null) {
            Text(
                text = lastAuditText.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = StudioCyan,
                modifier = Modifier.testTag("phase5_verify_rig_result")
            )
        }
    }
}
