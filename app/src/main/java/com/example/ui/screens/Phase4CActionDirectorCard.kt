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
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.SportsMartialArts
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

private enum class ActionDirectorTab(val label: String) {
    LOCOMOTION("Walk / Path"),
    INTERACT("Smart Interact"),
    DUEL_CROWD("Duel / Crowd")
}

/**
 * Phase 4C: Compact Action & Locomotion Director Card inside InspectorTab.RIG.
 * - 10-Style Procedural Locomotion chips + Speed & Crossfade Blend StudioProSliders
 * - 1-Tap Walk-to-Target, Smart Object Interactions, Action Duel (+ Slow-Mo Impact), and Crowd Surround
 * - 60 FPS zero-blur surface styling, universal StudioProSlider controls, and Portrait-safe layout.
 */
@Composable
fun Phase4CActionDirectorCard(
    node: SceneNode,
    allNodes: List<SceneNode>,
    onSetLocomotionStyle: (style: LocomotionStyle, speed: Float, blendFrames: Int, enabled: Boolean, recordUndo: Boolean) -> Unit,
    onWalkToTarget: (targetX: Float, targetZ: Float, style: LocomotionStyle, durationFrames: Int) -> Unit,
    onInteractWithObject: (propNodeId: String?, action: InteractionAction) -> Unit,
    onChoreographDuel: (opponentNodeId: String, style: DuelStyle, slowmoImpact: Boolean) -> Unit,
    onChoreographCrowdSurround: (attackerIds: List<String>, radius: Float) -> Unit
) {
    val activeCfg = node.locomotionConfig
    val activeStyle = activeCfg?.style ?: LocomotionStyle.NORMAL
    val activeEnabled = activeCfg?.enabled == true
    val activeSpeed = activeCfg?.speed ?: 1.0f
    val activeBlend = activeCfg?.blendFrames ?: 10

    var subTab by remember { mutableStateOf(ActionDirectorTab.LOCOMOTION) }
    var targetX by remember(node.id) { mutableFloatStateOf(node.transform.position.x + 3.0f) }
    var targetZ by remember(node.id) { mutableFloatStateOf(node.transform.position.z + 3.0f) }
    var walkDuration by remember { mutableIntStateOf(72) }

    val candidateProps = remember(allNodes, node.id) {
        allNodes.filter {
            it.id != node.id &&
                it.nodeType != NodeType.CAMERA &&
                it.nodeType != NodeType.LIGHT &&
                it.landscapeConfig == null
        }
    }
    var selectedPropId by remember(node.id, candidateProps.size) {
        mutableStateOf(candidateProps.firstOrNull()?.id)
    }

    var selectedDuelStyle by remember { mutableStateOf(DuelStyle.SINGLE_SWORD) }
    var slowmoImpact by remember { mutableStateOf(true) }
    var crowdRadius by remember { mutableFloatStateOf(3.0f) }

    StudioControlCard(
        title = "Action & Locomotion Director",
        accentColor = ElectricIndigo,
        modifier = Modifier.testTag("phase4c_action_director_card")
    ) {
        // Live Locomotion Enable Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (activeEnabled) "Live Gait: ${activeStyle.label}" else "Live Gait: Off",
                style = MaterialTheme.typography.labelMedium,
                color = if (activeEnabled) StudioCyan else TextSecondary
            )
            Switch(
                checked = activeEnabled,
                onCheckedChange = { checked ->
                    onSetLocomotionStyle(activeStyle, activeSpeed, activeBlend, checked, true)
                },
                modifier = Modifier.testTag("locomotion_enable_switch")
            )
        }

        // 10-Style Horizontal Scrollable Locomotion Chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(LocomotionStyle.entries) { style ->
                StudioFilterChip(
                    label = style.label,
                    selected = activeEnabled && activeStyle == style,
                    onClick = {
                        onSetLocomotionStyle(style, activeSpeed, activeBlend, true, true)
                    },
                    accentColor = ElectricIndigo,
                    modifier = Modifier.testTag("locomotion_style_chip_${style.name}")
                )
            }
        }

        // Speed (0.25x..2.5x) & Crossfade Blend (0..30f) StudioProSliders
        StudioProSlider(
            label = "Speed",
            value = activeSpeed,
            valueRange = 0.25f..2.5f,
            defaultValue = 1.0f,
            unit = "x",
            valueText = String.format(Locale.US, "%.2fx", activeSpeed),
            accentColor = ElectricIndigo,
            onValueChange = { spd ->
                onSetLocomotionStyle(activeStyle, spd, activeBlend, true, false)
            },
            modifier = Modifier.testTag("locomotion_speed_slider")
        )

        StudioProSlider(
            label = "Blend",
            value = activeBlend.toFloat(),
            valueRange = 0f..30f,
            defaultValue = 10f,
            unit = "f",
            valueText = "${activeBlend}f",
            accentColor = StudioCyan,
            onValueChange = { bf ->
                onSetLocomotionStyle(activeStyle, activeSpeed, bf.roundToInt(), activeEnabled, false)
            },
            modifier = Modifier.testTag("locomotion_blend_slider")
        )

        // Compact Sub-Mode Tabs so Portrait height stays uncluttered
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ActionDirectorTab.entries) { tab ->
                StudioFilterChip(
                    label = tab.label,
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    accentColor = StudioSliderAccents.WorldLandscape,
                    modifier = Modifier.testTag("action_director_tab_${tab.name}")
                )
            }
        }

        when (subTab) {
            ActionDirectorTab.LOCOMOTION -> {
                Text(
                    text = "Walk-to-Target (auto-turns & follows terrain height)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                StudioProSlider(
                    label = "Target X",
                    value = targetX,
                    valueRange = -20f..20f,
                    defaultValue = node.transform.position.x + 3.0f,
                    unit = "m",
                    accentColor = StudioCyan,
                    onValueChange = { targetX = it },
                    modifier = Modifier.testTag("walk_target_x_slider")
                )
                StudioProSlider(
                    label = "Target Z",
                    value = targetZ,
                    valueRange = -20f..20f,
                    defaultValue = node.transform.position.z + 3.0f,
                    unit = "m",
                    accentColor = StudioCyan,
                    onValueChange = { targetZ = it },
                    modifier = Modifier.testTag("walk_target_z_slider")
                )
                StudioProSlider(
                    label = "Frames",
                    value = walkDuration.toFloat(),
                    valueRange = 24f..180f,
                    defaultValue = 72f,
                    unit = "f",
                    valueText = "${walkDuration}f",
                    accentColor = ElectricIndigo,
                    onValueChange = { walkDuration = it.roundToInt() },
                    modifier = Modifier.testTag("walk_duration_slider")
                )
                Button(
                    onClick = { onWalkToTarget(targetX, targetZ, activeStyle, walkDuration) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .testTag("walk_to_target_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Walk to Target (${activeStyle.label})", style = MaterialTheme.typography.labelSmall)
                }
            }

            ActionDirectorTab.INTERACT -> {
                if (candidateProps.isEmpty()) {
                    Text(
                        text = "Add a Chair, Prop, or Obstacle for Sit / Pick Up / Jump Over (Crouch works anytime).",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                } else {
                    Text("Target Prop / Obstacle", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(candidateProps.take(12)) { prop ->
                            StudioFilterChip(
                                label = prop.name,
                                selected = selectedPropId == prop.id,
                                onClick = { selectedPropId = prop.id },
                                accentColor = StudioCyan
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onInteractWithObject(selectedPropId, InteractionAction.WALK_SIT) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, StudioCyan),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("smart_interact_WALK_SIT_button")
                    ) {
                        Text("Sit", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
                    }
                    OutlinedButton(
                        onClick = { onInteractWithObject(selectedPropId, InteractionAction.PICK_UP) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, KeyframeAmber),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("smart_interact_PICK_UP_button")
                    ) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Pick Up", style = MaterialTheme.typography.labelSmall, color = KeyframeAmber)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onInteractWithObject(selectedPropId, InteractionAction.JUMP_OVER) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, ElectricIndigo),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("smart_interact_JUMP_OVER_button")
                    ) {
                        Text("Jump Over", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = { onInteractWithObject(null, InteractionAction.CROUCH) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, StudioSliderAccents.WorldLandscape),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("smart_interact_CROUCH_button")
                    ) {
                        Text("Crouch", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                }
            }

            ActionDirectorTab.DUEL_CROWD -> {
                if (candidateProps.isEmpty()) {
                    Text(
                        text = "Add 1+ other characters/objects to choreograph a Duel or Crowd Surround.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                } else {
                    Text("Opponent / Duel Target", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(candidateProps.take(12)) { opp ->
                            StudioFilterChip(
                                label = opp.name,
                                selected = selectedPropId == opp.id,
                                onClick = { selectedPropId = opp.id },
                                accentColor = KeyframeAmber
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DuelStyle.entries) { dStyle ->
                            StudioFilterChip(
                                label = dStyle.label,
                                selected = selectedDuelStyle == dStyle,
                                onClick = { selectedDuelStyle = dStyle },
                                accentColor = ElectricIndigo,
                                modifier = Modifier.testTag("duel_style_chip_${dStyle.name}")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Slow-Mo Impact Clash", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        Switch(
                            checked = slowmoImpact,
                            onCheckedChange = { slowmoImpact = it },
                            modifier = Modifier.testTag("duel_slowmo_switch")
                        )
                    }
                    Button(
                        onClick = {
                            val oppId = selectedPropId ?: candidateProps.first().id
                            onChoreographDuel(oppId, selectedDuelStyle, slowmoImpact)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("duel_choreograph_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                    ) {
                        Icon(Icons.Rounded.SportsMartialArts, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choreograph ${selectedDuelStyle.label}", style = MaterialTheme.typography.labelSmall)
                    }

                    Spacer(Modifier.height(2.dp))
                    StudioProSlider(
                        label = "Ring Rad",
                        value = crowdRadius,
                        valueRange = 1.8f..10f,
                        defaultValue = 3.0f,
                        unit = "m",
                        accentColor = StudioCyan,
                        onValueChange = { crowdRadius = it },
                        modifier = Modifier.testTag("crowd_radius_slider")
                    )
                    OutlinedButton(
                        onClick = {
                            val attackerIds = candidateProps.take(8).map { it.id }
                            onChoreographCrowdSurround(attackerIds, crowdRadius)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("crowd_surround_button"),
                        border = BorderStroke(1.dp, StudioCyan)
                    ) {
                        Icon(Icons.Rounded.Groups, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Crowd Surround (${candidateProps.size.coerceAtMost(8)} nearby)",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioCyan
                        )
                    }
                }
            }
        }
    }
}
