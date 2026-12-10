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
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Polyline
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.ScatterPlot
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.model.BooleanRemeshMode
import com.example.engine.model.CurveTubeProfile
import com.example.engine.model.ModelingDeformType
import com.example.engine.model.ModelingSubOp
import com.example.engine.model.SceneNode
import com.example.data.PanelStyle
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioGlassSurface
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.ViewportSelectionMode
import kotlin.math.roundToInt

data class PhaseD2WorkshopActions(
    val onToggleTexturePaint: (Boolean) -> Unit = {},
    val onUpdateTexturePaintConfig: ((com.example.engine.model.TexturePaintConfig) -> com.example.engine.model.TexturePaintConfig) -> Unit = {},
    val onUndoTexturePaintStroke: () -> Unit = {},
    val onClearTexturePaintMask: () -> Unit = {},
    val onUpdateProportionalEdit: ((com.example.engine.model.ProportionalEditConfig) -> com.example.engine.model.ProportionalEditConfig) -> Unit = {},
    val onSetPrecisionOrientation: (com.example.engine.model.TransformOrientation) -> Unit = {},
    val onSetPrecisionRotateAxis: (com.example.engine.model.TransformAxis) -> Unit = {},
    val onApplyPrecisionTransform: (com.example.engine.model.Vec3, com.example.engine.model.TransformAxis, Float, com.example.engine.model.TransformOrientation) -> Unit = { _, _, _, _ -> },
    val onAutoUvPack: (Int, Int, Int) -> Unit = { _, _, _ -> },
    val onApplyMeshEditOp: (com.example.engine.model.MeshEditOpKind, Float) -> Unit = { _, _ -> },
    val onBakeHighToLow: (String, String, Int, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _, _, _ -> }
)

data class PhaseEModelingActions(
    val onSubdivideSmooth: (Int) -> Unit = {},
    val onSolidify: (Float, Float) -> Unit = { _, _ -> },
    val onMirrorWeld: (String, Float) -> Unit = { _, _ -> },
    val onSkinFromBones: (String, Float, Int, Boolean) -> Unit = { _, _, _, _ -> },
    val onShrinkwrap: (String, Float) -> Unit = { _, _ -> },
    val onAddCurveTube: (String, String, Int, Int, Boolean, CurveTubeProfile) -> Unit = { _, _, _, _, _, _ -> },
    val onBooleanRemesh: (String?, BooleanRemeshMode, Float, Int) -> Unit = { _, _, _, _ -> },
    val onDeformAndClean: (ModelingDeformType, Float, String, Float, ModelingSubOp) -> Unit = { _, _, _, _, _ -> }
)

/**
 * Clean 4-Icon Vertical Left Viewport Selection Mode Rail:
 * Object | Face | Edge | Vertex
 * Crisp opaque glass surface (zero blur modifiers), 48dp minimum touch targets, vibrant amber/orange active state matching selection outline.
 */
@Composable
fun ViewportLeftSelectionModeRail(
    activeMode: ViewportSelectionMode,
    onSelectMode: (ViewportSelectionMode) -> Unit,
    panelStyle: PanelStyle,
    modifier: Modifier = Modifier
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(14.dp),
        accentBorderColor = if (activeMode != ViewportSelectionMode.OBJECT) KeyframeAmber else HairlineBorder,
        modifier = modifier.testTag("viewport_selection_mode_rail")
    ) {
        Column(
            modifier = Modifier.padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SelectionModeRailButton(
                icon = Icons.Rounded.ViewInAr,
                label = "Obj",
                selected = activeMode == ViewportSelectionMode.OBJECT,
                onClick = { onSelectMode(ViewportSelectionMode.OBJECT) },
                testTag = "mode_rail_object"
            )
            SelectionModeRailButton(
                icon = Icons.Rounded.CropSquare,
                label = "Face",
                selected = activeMode == ViewportSelectionMode.FACE,
                onClick = { onSelectMode(ViewportSelectionMode.FACE) },
                testTag = "mode_rail_face"
            )
            SelectionModeRailButton(
                icon = Icons.Rounded.Timeline,
                label = "Edge",
                selected = activeMode == ViewportSelectionMode.EDGE,
                onClick = { onSelectMode(ViewportSelectionMode.EDGE) },
                testTag = "mode_rail_edge"
            )
            SelectionModeRailButton(
                icon = Icons.Rounded.ScatterPlot,
                label = "Vert",
                selected = activeMode == ViewportSelectionMode.VERTEX,
                onClick = { onSelectMode(ViewportSelectionMode.VERTEX) },
                testTag = "mode_rail_vertex"
            )
        }
    }
}

@Composable
private fun SelectionModeRailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val accent = if (selected) KeyframeAmber else TextSecondary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) KeyframeAmber.copy(alpha = 0.22f) else SurfaceCard.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, if (selected) KeyframeAmber else HairlineBorder),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(width = 48.dp, height = 48.dp)
            .testTag(testTag)
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "$label Selection Mode",
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1
            )
        }
    }
}

/**
 * Phase E — Pro Character Modeling, Modifiers & Organic Generators Inspector Card.
 * 100% StudioProSlider, zero raw Material Sliders, zero blur modifiers, zero third-party brand names.
 */
@Composable
fun PhaseEProModifiersCard(
    node: SceneNode,
    allNodes: List<SceneNode>,
    onSubdivideSmooth: (levels: Int) -> Unit,
    onSolidify: (thickness: Float, offset: Float) -> Unit,
    onMirrorWeld: (axis: String, mergeThreshold: Float) -> Unit,
    onSkinFromBones: (pointsCsv: String, smoothness: Float, resolution: Int, useSelectedSkeleton: Boolean) -> Unit,
    onShrinkwrap: (targetNodeId: String, offset: Float) -> Unit,
    onAddCurveTube: (name: String, pointsCsv: String, segments: Int, radialSides: Int, taper: Boolean, profile: CurveTubeProfile) -> Unit,
    onBooleanRemesh: (cutterNodeId: String?, mode: BooleanRemeshMode, smoothK: Float, resolution: Int) -> Unit,
    onDeformAndClean: (deformType: ModelingDeformType, amount: Float, axis: String, smoothingAngleDeg: Float, op: ModelingSubOp) -> Unit
) {
    var subdivLevel by remember { mutableIntStateOf(1) }
    var solidifyThick by remember { mutableFloatStateOf(0.03f) }
    var solidifyOffset by remember { mutableFloatStateOf(0.0f) }
    var mirrorAxis by remember { mutableStateOf("X") }

    var skinSmooth by remember { mutableFloatStateOf(0.12f) }
    var skinRes by remember { mutableIntStateOf(32) }

    var curveProfile by remember { mutableStateOf(CurveTubeProfile.ROUND) }
    var curveTaper by remember { mutableStateOf(true) }

    val otherMeshNodes = remember(allNodes, node.id) {
        allNodes.filter { it.id != node.id && it.mesh != null }
    }
    var selectedTargetId by remember(otherMeshNodes) {
        mutableStateOf(otherMeshNodes.firstOrNull()?.id)
    }
    var shrinkOffset by remember { mutableFloatStateOf(0.008f) }

    var boolMode by remember { mutableStateOf(BooleanRemeshMode.UNION) }
    var boolSmoothK by remember { mutableFloatStateOf(0.05f) }
    var boolRes by remember { mutableIntStateOf(36) }

    var deformType by remember { mutableStateOf(ModelingDeformType.TAPER) }
    var deformAxis by remember { mutableStateOf("Y") }
    var deformAmount by remember { mutableFloatStateOf(0.35f) }
    var smoothAngle by remember(node.id) { mutableFloatStateOf(node.material.smoothnessAngle.coerceIn(0f, 180f)) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, KeyframeAmber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag("phase_e_pro_modifiers_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Text(
                    text = "Pro Modeling & Modifiers",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // 1. Smooth Subdivision + Solidify + Mirror Weld
            Text("Core Mesh Modifiers", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(1, 2, 3).forEach { lv ->
                    StudioFilterChip(
                        label = "L$lv",
                        selected = subdivLevel == lv,
                        onClick = { subdivLevel = lv },
                        modifier = Modifier.testTag("mod_subdiv_level_$lv")
                    )
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { onSubdivideSmooth(subdivLevel) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier.height(36.dp).testTag("mod_apply_subdivide_smooth")
                ) {
                    Icon(Icons.Rounded.Grid4x4, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Subdivide", fontSize = 12.sp)
                }
            }

            StudioProSlider(
                label = "Solidify Thickness",
                value = solidifyThick,
                onValueChange = { solidifyThick = it },
                valueRange = 0.005f..0.25f,
                valueText = "%.3fm".format(solidifyThick)
            )
            StudioProSlider(
                label = "Shell Offset",
                value = solidifyOffset,
                onValueChange = { solidifyOffset = it },
                valueRange = -1.0f..1.0f,
                valueText = "%.2f".format(solidifyOffset)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onSolidify(solidifyThick, solidifyOffset) },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_apply_solidify")
                ) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Solidify", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { onMirrorWeld(mirrorAxis, 0.002f) },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_apply_mirror_weld")
                ) {
                    Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mirror $mirrorAxis", fontSize = 11.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("X", "Y", "Z").forEach { ax ->
                    StudioFilterChip(
                        label = "Mirror $ax",
                        selected = mirrorAxis == ax,
                        onClick = { mirrorAxis = ax },
                        modifier = Modifier.testTag("mod_mirror_axis_$ax")
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 2. Organic Generators: Skin-From-Bones + Curve-Tube
            Text("Organic Character & Hair Generators", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            StudioProSlider(
                label = "Organic Blend Smoothness",
                value = skinSmooth,
                onValueChange = { skinSmooth = it },
                valueRange = 0.02f..0.35f,
                valueText = "%.2f".format(skinSmooth)
            )
            StudioProSlider(
                label = "Voxel Grid Resolution",
                value = skinRes.toFloat(),
                onValueChange = { skinRes = it.roundToInt() },
                valueRange = 24f..48f,
                valueText = "${skinRes}³"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        val defaultHumanoid = "0,0.95,0,0.18;0,1.25,0,0.22;0,1.62,0,0.15;-0.24,1.35,0,0.09;-0.54,1.28,0,0.07;0.24,1.35,0,0.09;0.54,1.28,0,0.07;-0.12,0.88,0,0.11;-0.13,0.45,0,0.08;-0.13,0.08,0,0.07;0.12,0.88,0,0.11;0.13,0.45,0,0.08;0.13,0.08,0,0.07"
                        onSkinFromBones(defaultHumanoid, skinSmooth, skinRes, node.skeleton != null)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                    modifier = Modifier.weight(1f).height(38.dp).testTag("mod_generate_skin_from_bones")
                ) {
                    Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.Black)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (node.skeleton != null) "Skin Active Rig" else "Organic Character",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CurveTubeProfile.entries.forEach { prof ->
                    StudioFilterChip(
                        label = prof.label,
                        selected = curveProfile == prof,
                        onClick = { curveProfile = prof },
                        modifier = Modifier.testTag("mod_curve_profile_${prof.name.lowercase()}")
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text("Taper", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Switch(
                    checked = curveTaper,
                    onCheckedChange = { curveTaper = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = StudioCyan),
                    modifier = Modifier.testTag("mod_curve_taper_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onAddCurveTube(
                            "HairLock",
                            "0,1.72,0.05,0.07;0.14,1.66,0.12,0.055;0.24,1.42,0.14,0.04;0.28,1.18,0.10,0.015",
                            18, 10, curveTaper, curveProfile
                        )
                    },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_add_curve_hair")
                ) {
                    Icon(Icons.Rounded.Gesture, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Hair Lock", fontSize = 11.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        onAddCurveTube(
                            "HornTail",
                            "0,0.0,0.0,0.10;0.14,0.22,-0.08,0.08;0.28,0.52,-0.16,0.05;0.20,0.82,-0.06,0.012",
                            18, 10, curveTaper, curveProfile
                        )
                    },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_add_curve_horn")
                ) {
                    Icon(Icons.Rounded.Polyline, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Horn / Tail", fontSize = 11.sp, maxLines = 1)
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 3. Shrinkwrap + SDF Boolean / Voxel Remesh
            Text("Shrinkwrap & SDF Boolean / Remesh", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            if (otherMeshNodes.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    otherMeshNodes.take(6).forEach { target ->
                        StudioFilterChip(
                            label = target.name,
                            selected = selectedTargetId == target.id,
                            onClick = { selectedTargetId = target.id },
                            modifier = Modifier.testTag("mod_target_${target.id}")
                        )
                    }
                }
            } else {
                Text(
                    text = "Add a second mesh to Shrinkwrap or run Boolean Union/Subtract.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StudioProSlider(
                label = "Shrinkwrap Surface Offset",
                value = shrinkOffset,
                onValueChange = { shrinkOffset = it },
                valueRange = 0.0f..0.06f,
                valueText = "%.3fm".format(shrinkOffset)
            )
            OutlinedButton(
                onClick = { selectedTargetId?.let { onShrinkwrap(it, shrinkOffset) } },
                enabled = selectedTargetId != null,
                modifier = Modifier.fillMaxWidth().height(36.dp).testTag("mod_apply_shrinkwrap")
            ) {
                Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Shrinkwrap Snap to Surface", fontSize = 12.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BooleanRemeshMode.entries.forEach { m ->
                    StudioFilterChip(
                        label = m.label,
                        selected = boolMode == m,
                        onClick = { boolMode = m },
                        modifier = Modifier.testTag("mod_bool_mode_${m.name.lowercase()}")
                    )
                }
            }
            StudioProSlider(
                label = "SDF Organic Blend",
                value = boolSmoothK,
                onValueChange = { boolSmoothK = it },
                valueRange = 0.0f..0.25f,
                valueText = "%.2f".format(boolSmoothK)
            )
            StudioProSlider(
                label = "SDF Resolution",
                value = boolRes.toFloat(),
                onValueChange = { boolRes = it.roundToInt() },
                valueRange = 24f..48f,
                valueText = "${boolRes}³"
            )
            Button(
                onClick = { onBooleanRemesh(selectedTargetId, boolMode, boolSmoothK, boolRes) },
                enabled = boolMode == BooleanRemeshMode.REMESH || selectedTargetId != null,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                modifier = Modifier.fillMaxWidth().height(38.dp).testTag("mod_apply_boolean_remesh")
            ) {
                Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Run SDF ${boolMode.label}", fontSize = 12.sp)
            }

            HorizontalDivider(color = HairlineBorder)

            // 4. Deform (Taper/Bend/Twist/Squash) + Dissolve + Line Cut + Smoothing Angle
            Text("Deform, Knife Cut & Smoothing Angle", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    ModelingDeformType.TAPER,
                    ModelingDeformType.BEND,
                    ModelingDeformType.TWIST,
                    ModelingDeformType.SQUASH
                ).forEach { dt ->
                    StudioFilterChip(
                        label = dt.label,
                        selected = deformType == dt,
                        onClick = { deformType = dt },
                        modifier = Modifier.testTag("mod_deform_${dt.name.lowercase()}")
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("X", "Y", "Z").forEach { ax ->
                    StudioFilterChip(
                        label = "Axis $ax",
                        selected = deformAxis == ax,
                        onClick = { deformAxis = ax },
                        modifier = Modifier.testTag("mod_deform_axis_$ax")
                    )
                }
            }
            StudioProSlider(
                label = "Deform Amount",
                value = deformAmount,
                onValueChange = { deformAmount = it },
                valueRange = -1.5f..1.5f,
                valueText = "%.2f".format(deformAmount)
            )
            OutlinedButton(
                onClick = { onDeformAndClean(deformType, deformAmount, deformAxis, smoothAngle, ModelingSubOp.NONE) },
                modifier = Modifier.fillMaxWidth().height(36.dp).testTag("mod_apply_deform")
            ) {
                Icon(Icons.Rounded.Transform, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Apply ${deformType.label} Deform", fontSize = 12.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onDeformAndClean(ModelingDeformType.NONE, 0f, deformAxis, smoothAngle, ModelingSubOp.DISSOLVE) },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_op_dissolve")
                ) {
                    Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Dissolve", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { onDeformAndClean(ModelingDeformType.NONE, 0f, deformAxis, smoothAngle, ModelingSubOp.LINE_CUT) },
                    modifier = Modifier.weight(1f).height(36.dp).testTag("mod_op_line_cut")
                ) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Line Cut", fontSize = 11.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(30f, 60f, 90f).forEach { deg ->
                    StudioFilterChip(
                        label = "${deg.toInt()}°",
                        selected = kotlin.math.abs(smoothAngle - deg) < 2f,
                        onClick = {
                            smoothAngle = deg
                            onDeformAndClean(ModelingDeformType.NONE, 0f, deformAxis, deg, ModelingSubOp.CLEAN_ONLY)
                        },
                        modifier = Modifier.testTag("mod_smooth_angle_${deg.toInt()}")
                    )
                }
            }
            StudioProSlider(
                label = "Smoothing Angle",
                value = smoothAngle,
                onValueChange = { smoothAngle = it },
                valueRange = 0f..180f,
                valueText = "${smoothAngle.roundToInt()}°"
            )
            OutlinedButton(
                onClick = { onDeformAndClean(ModelingDeformType.NONE, 0f, deformAxis, smoothAngle, ModelingSubOp.CLEAN_ONLY) },
                modifier = Modifier.fillMaxWidth().height(36.dp).testTag("mod_apply_smooth_clean")
            ) {
                Icon(Icons.Rounded.BlurOn, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Apply Smoothing & Clean Normals", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
