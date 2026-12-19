package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.GpsFixed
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.animation.ModularRigPreset
import com.example.engine.model.IkLimb
import com.example.engine.model.ModularLimbType
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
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
import kotlin.math.sqrt

/**
 * Interactive 2D Silhouette Touch Bone Picker node descriptor (normalized 0..1 Canvas coordinates).
 */
@Immutable
data class TouchPickerNode(
    val id: String,
    val label: String,
    val boneId: String,
    val ikLimb: IkLimb? = null,
    val nx: Float,
    val ny: Float,
    val colorHex: Long,
    val category: String
)

/**
 * Pure, testable node generator & tap hit-tester for the Interactive 2D Silhouette Touch Bone Picker.
 * Dynamically adapts to standard humanoids, 3-bone quadrupeds, wings, tails, extra heads, and facial rigs.
 */
object TouchBonePickerModel {

    private const val COLOR_CORE = 0xFF6366F1L
    private const val COLOR_HAND = 0xFF22D3EEL
    private const val COLOR_FOOT = 0xFFF59E0BL
    private const val COLOR_EXTRA = 0xFF10B981L
    private const val COLOR_FACE = 0xFFEC4899L

    fun buildPickerNodes(skeleton: SkeletonData): List<TouchPickerNode> {
        if (skeleton.bones.isEmpty()) return emptyList()
        val nodes = ArrayList<TouchPickerNode>(20)
        val addedBoneIds = HashSet<String>()

        fun addIfFound(
            id: String,
            label: String,
            candidates: List<String>,
            ikLimb: IkLimb?,
            nx: Float,
            ny: Float,
            colorHex: Long,
            category: String
        ) {
            for (cand in candidates) {
                val b = skeleton.findBone(cand)
                if (b != null && addedBoneIds.add(b.id)) {
                    nodes.add(TouchPickerNode(id, label, b.id, ikLimb, nx, ny, colorHex, category))
                    return
                }
            }
        }

        // Core body silhouette nodes
        addIfFound("head", "Head", listOf("head", "Head"), null, 0.50f, 0.14f, COLOR_CORE, "core")
        addIfFound("chest", "Chest", listOf("chest", "spine_2", "spine", "Spine"), null, 0.50f, 0.34f, COLOR_CORE, "core")
        addIfFound("pelvis", "Pelvis", listOf("pelvis", "hips", "Pelvis", "mantle"), null, 0.50f, 0.54f, COLOR_CORE, "core")

        // Shoulders & Hand IK controllers
        addIfFound("l_shoulder", "L Shldr", listOf("l_shoulder", "l_upper_arm", "mod_l_arm_clavicle"), null, 0.33f, 0.31f, COLOR_HAND, "arm")
        addIfFound("r_shoulder", "R Shldr", listOf("r_shoulder", "r_upper_arm", "mod_r_arm_clavicle"), null, 0.67f, 0.31f, COLOR_HAND, "arm")
        addIfFound("l_hand_ik", "L Hand IK", listOf("l_hand", "l_forearm", "mod_l_arm_hand"), IkLimb.LEFT_HAND, 0.18f, 0.52f, COLOR_HAND, "ik_hand")
        addIfFound("r_hand_ik", "R Hand IK", listOf("r_hand", "r_forearm", "mod_r_arm_hand"), IkLimb.RIGHT_HAND, 0.82f, 0.52f, COLOR_HAND, "ik_hand")

        // Feet / 3-Bone Animal Legs IK controllers
        addIfFound("l_foot_ik", "L Foot IK", listOf("l_foot", "l_shin", "bl_foot", "mod_l_leg3_lower", "mod_l_leg2_foot"), IkLimb.LEFT_FOOT, 0.37f, 0.88f, COLOR_FOOT, "ik_foot")
        addIfFound("r_foot_ik", "R Foot IK", listOf("r_foot", "r_shin", "br_foot", "mod_r_leg3_lower", "mod_r_leg2_foot"), IkLimb.RIGHT_FOOT, 0.63f, 0.88f, COLOR_FOOT, "ik_foot")

        // Quadruped Front 3-Bone Legs (if distinct from arms)
        addIfFound("fl_leg", "FL Leg", listOf("fl_foot", "fl_lower", "fl_upper"), null, 0.27f, 0.72f, COLOR_FOOT, "animal_leg")
        addIfFound("fr_leg", "FR Leg", listOf("fr_foot", "fr_lower", "fr_upper"), null, 0.73f, 0.72f, COLOR_FOOT, "animal_leg")

        // Dynamically added Wings
        val lWing = skeleton.bones.lastOrNull { it.id.contains("l_wing", ignoreCase = true) || it.name.startsWith("L_Wing", ignoreCase = true) }
        if (lWing != null && addedBoneIds.add(lWing.id)) {
            nodes.add(TouchPickerNode("l_wing", "L Wing", lWing.id, null, 0.14f, 0.25f, COLOR_EXTRA, "wing"))
        }
        val rWing = skeleton.bones.lastOrNull { it.id.contains("r_wing", ignoreCase = true) || it.name.startsWith("R_Wing", ignoreCase = true) }
        if (rWing != null && addedBoneIds.add(rWing.id)) {
            nodes.add(TouchPickerNode("r_wing", "R Wing", rWing.id, null, 0.86f, 0.25f, COLOR_EXTRA, "wing"))
        }

        // Dynamically added Tail
        val tailTip = skeleton.bones.lastOrNull { it.id.contains("tail", ignoreCase = true) || it.name.contains("Tail", ignoreCase = true) }
        if (tailTip != null && addedBoneIds.add(tailTip.id)) {
            nodes.add(TouchPickerNode("tail", "Tail", tailTip.id, null, 0.50f, 0.74f, COLOR_EXTRA, "tail"))
        }

        // Dynamically added Extra Head(s)
        val extraHead = skeleton.bones.firstOrNull {
            (it.id.contains("mod_head", ignoreCase = true) || it.name.contains("ExtraHead", ignoreCase = true)) && it.id !in addedBoneIds
        }
        if (extraHead != null && addedBoneIds.add(extraHead.id)) {
            nodes.add(TouchPickerNode("extra_head", "Head 2", extraHead.id, null, 0.68f, 0.14f, COLOR_EXTRA, "head"))
        }

        // Dynamically added Facial Sub-Rig nodes
        addIfFound("face_jaw", "Jaw", listOf("jaw", "Jaw"), null, 0.50f, 0.22f, COLOR_FACE, "face")
        addIfFound("face_eye_l", "Eye L", listOf("eye_l", "Eye_L"), null, 0.42f, 0.11f, COLOR_FACE, "face")
        addIfFound("face_eye_r", "Eye R", listOf("eye_r", "Eye_R"), null, 0.58f, 0.11f, COLOR_FACE, "face")

        // Fallback for custom single-bone / empty rigs
        if (nodes.isEmpty()) {
            val root = skeleton.bones.first()
            nodes.add(TouchPickerNode("root", root.name, root.id, null, 0.50f, 0.50f, COLOR_CORE, "core"))
        }
        return nodes
    }

    /**
     * Returns the closest picker node within [hitRadiusNorm] (normalized 0..1 Canvas units), or `null`.
     */
    fun hitTestPickerNode(
        nodes: List<TouchPickerNode>,
        tapNx: Float,
        tapNy: Float,
        hitRadiusNorm: Float = 0.095f
    ): TouchPickerNode? {
        var best: TouchPickerNode? = null
        var bestDist = hitRadiusNorm
        for (n in nodes) {
            val dx = n.nx - tapNx
            val dy = n.ny - tapNy
            val d = sqrt(dx * dx + dy * dy)
            if (d <= bestDist) {
                bestDist = d
                best = n
            }
        }
        return best
    }
}

/**
 * Interactive 2D Silhouette Touch Bone Picker Card inside the Rig / IK tab.
 */
@Composable
fun PhaseCTouchBonePickerCard(
    node: SceneNode,
    selectedBoneId: String?,
    onSelectBoneFromPicker: (boneId: String, ikLimb: IkLimb?) -> Unit,
    modifier: Modifier = Modifier
) {
    val skel = node.skeleton ?: return
    if (skel.bones.isEmpty()) return

    val pickerNodes = remember(skel.bones) { TouchBonePickerModel.buildPickerNodes(skel) }
    val activeNode = pickerNodes.firstOrNull { it.boneId == selectedBoneId }
    val activeLabel = activeNode?.label
        ?: skel.bones.firstOrNull { it.id == selectedBoneId }?.name
        ?: "Tap any node"

    StudioControlCard(
        title = "2D Touch Bone Picker (${skel.bones.size}b)",
        accentColor = StudioCyan,
        modifier = modifier.testTag("phasec_touch_bone_picker_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Tap any joint or IK handle to pose",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Surface(
                color = StudioCyan.copy(alpha = 0.16f),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f))
            ) {
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioCyan,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    maxLines = 1
                )
            }
        }

        Surface(
            color = Color(0xFF101521),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .testTag("phasec_bone_picker_canvas")
        ) {
            val byId = remember(pickerNodes) { pickerNodes.associateBy { it.id } }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(pickerNodes) {
                        detectTapGestures { offset ->
                            if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                            val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            val hit = TouchBonePickerModel.hitTestPickerNode(pickerNodes, nx, ny)
                            if (hit != null) {
                                onSelectBoneFromPicker(hit.boneId, hit.ikLimb)
                            }
                        }
                    }
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val backdropBrush = Brush.radialGradient(
                            colors = listOf(Color(0xFF1B2438), Color(0xFF0E131E)),
                            center = Offset(w * 0.5f, h * 0.45f),
                            radius = maxOf(w, h) * 0.65f
                        )
                        val selectedRingStroke = Stroke(width = 2.2.dp.toPx())
                        val faceRadius = 7.5.dp.toPx()
                        val bodyRadius = 10.5.dp.toPx()
                        val gridColor = Color(0x18FFFFFF)
                        val symmetryColor = StudioCyan.copy(alpha = 0.20f)
                        val boneLine = Color(0x5594A3B8)
                        val handLine = StudioCyan.copy(alpha = 0.45f)
                        val footLine = KeyframeAmber.copy(alpha = 0.45f)
                        val extraLine = Color(0x7710B981)

                        onDrawBehind {
                            // Subtle atmospheric vignette backdrop
                            drawRect(brush = backdropBrush)

                            // Subtle blueprint grid & center symmetry guide
                            for (g in 1..4) {
                                val gy = h * (g / 5f)
                                drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                            }
                            drawLine(
                                color = symmetryColor,
                                start = Offset(w * 0.5f, h * 0.05f),
                                end = Offset(w * 0.5f, h * 0.95f),
                                strokeWidth = 1.5f
                            )

                            // Silhouette connector lines
                            fun connect(a: String, b: String, col: Color) {
                                val na = byId[a] ?: return
                                val nb = byId[b] ?: return
                                drawLine(
                                    color = col,
                                    start = Offset(na.nx * w, na.ny * h),
                                    end = Offset(nb.nx * w, nb.ny * h),
                                    strokeWidth = 3.2f
                                )
                            }
                            connect("head", "chest", boneLine)
                            connect("chest", "pelvis", boneLine)
                            connect("chest", "l_shoulder", boneLine)
                            connect("chest", "r_shoulder", boneLine)
                            connect("l_shoulder", "l_hand_ik", handLine)
                            connect("r_shoulder", "r_hand_ik", handLine)
                            connect("pelvis", "l_foot_ik", footLine)
                            connect("pelvis", "r_foot_ik", footLine)
                            connect("chest", "fl_leg", footLine)
                            connect("chest", "fr_leg", footLine)
                            connect("chest", "l_wing", extraLine)
                            connect("chest", "r_wing", extraLine)
                            connect("pelvis", "tail", extraLine)
                            connect("chest", "extra_head", extraLine)

                            // Draw tappable joint / IK circles
                            for (pn in pickerNodes) {
                                val center = Offset(pn.nx * w, pn.ny * h)
                                val isSelected = pn.boneId == selectedBoneId
                                val baseColor = Color(pn.colorHex)
                                val radius = if (pn.category == "face") faceRadius else bodyRadius

                                if (isSelected) {
                                    drawCircle(
                                        color = baseColor.copy(alpha = 0.28f),
                                        radius = radius * 1.75f,
                                        center = center
                                    )
                                    drawCircle(
                                        color = Color.White,
                                        radius = radius * 1.25f,
                                        center = center,
                                        style = selectedRingStroke
                                    )
                                }
                                drawCircle(
                                    color = baseColor.copy(alpha = if (isSelected) 1f else 0.82f),
                                    radius = radius,
                                    center = center
                                )
                                drawCircle(
                                    color = Color(0xFF0E131E),
                                    radius = radius * 0.36f,
                                    center = center
                                )
                            }
                        }
                    }
            )
        }

        // Quick accessible node chips for 1-tap selection on small screens
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(pickerNodes, key = { it.id }) { pn ->
                StudioFilterChip(
                    label = pn.label,
                    selected = pn.boneId == selectedBoneId,
                    onClick = { onSelectBoneFromPicker(pn.boneId, pn.ikLimb) },
                    accentColor = Color(pn.colorHex),
                    modifier = Modifier.testTag("phasec_picker_chip_${pn.id}")
                )
            }
        }
    }
}

/**
 * Modular Pro Auto-Rig Card:
 * 1. 6-Pin Smart Landmarks (X-Mirror) & Non-Destructive Edit Reference -> Match & Rebuild Rig.
 * 2. Modular Limb Builder (+Arm, +2B Leg, +3B Leg, +Wing, +Tail, +Neck, +Ear, +Head) + Species Presets.
 * 3. True Analytical 3-Bone Quadruped / Animal IK Influence Slider.
 * 4. C++ Split-Part Smart Bind + Auto Eyeball Lock + 1-Tap Weight Smooth.
 * 5. Toggleable Facial Sub-Rig & Smart Blink (0.0..1.0).
 */
@Composable
fun PhaseCModularProRigCard(
    node: SceneNode,
    onApplyModularPreset: (ModularRigPreset) -> Unit,
    onPlaceRigLandmarks: (chinY: Float, neckY: Float, hipY: Float, ankleY: Float, mirror: Boolean) -> Unit,
    onToggleReferenceEdit: (Boolean) -> Unit,
    onNudgeReferenceBone: (Vec3, Boolean) -> Unit,
    onMatchRebuildRig: (keepAnimation: Boolean) -> Unit,
    onAddModularLimb: (limbType: ModularLimbType, parentBone: String, boneCount: Int, mirror: Boolean) -> Unit,
    onSetThreeBoneIkInfluence: (Float) -> Unit,
    onSolveThreeBoneIk: (limbName: String, targetWorld: Vec3, influence: Float) -> Unit,
    onSmartBindRig: (splitParts: Boolean, lockEyeballs: Boolean, smoothPasses: Int) -> Unit,
    onSmoothWeights: (Int) -> Unit,
    onToggleFacialRig: (enabled: Boolean, blinkValue: Float, recordUndo: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasMesh = node.mesh != null && node.mesh.vertices.isNotEmpty()
    val bones = node.skeleton?.bones.orEmpty()
    val hasSkeleton = bones.isNotEmpty()

    var mirrorEnabled by remember(node.id) { mutableStateOf(node.rigLandmarks?.mirror ?: true) }
    var landmarkMode by remember(node.id) { mutableStateOf(node.rigLandmarks?.active ?: false) }
    val bounds = remember(node.id, node.mesh?.version) { node.mesh?.computeLocalBounds() }
    val minY = bounds?.min?.y ?: 0f
    val heightY = ((bounds?.max?.y ?: 1.8f) - minY).coerceAtLeast(0.2f)

    var chinNorm by remember(node.id) { mutableFloatStateOf(0.85f) }
    var neckNorm by remember(node.id) { mutableFloatStateOf(0.80f) }
    var hipNorm by remember(node.id) { mutableFloatStateOf(0.50f) }
    var ankleNorm by remember(node.id) { mutableFloatStateOf(0.08f) }

    var parentBoneName by remember(node.id, bones.size) {
        mutableStateOf(
            bones.firstOrNull { it.name.equals("Spine", ignoreCase = true) }?.name
                ?: bones.firstOrNull { it.name.equals("Pelvis", ignoreCase = true) }?.name
                ?: bones.firstOrNull()?.name
                ?: "Pelvis"
        )
    }

    var splitPartsEnabled by remember(node.id) { mutableStateOf(true) }
    var lockEyeballsEnabled by remember(node.id) { mutableStateOf(true) }
    var ikInfluence by remember(node.id, node.threeBoneIkInfluence) { mutableFloatStateOf(node.threeBoneIkInfluence) }
    var blinkSlider by remember(node.id, node.facialRig.blinkValue) { mutableFloatStateOf(node.facialRig.blinkValue) }

    StudioControlCard(
        title = "Modular Pro Auto-Rig & Landmarks",
        accentColor = ElectricIndigo,
        modifier = modifier.testTag("phasec_modular_rig_card")
    ) {
        // 1. 6-Pin Smart Landmarks & Non-Destructive Reference Edit Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioFilterChip(
                label = "6-Pin Landmarks",
                selected = landmarkMode,
                onClick = { landmarkMode = !landmarkMode },
                accentColor = StudioCyan,
                modifier = Modifier.testTag("phasec_6pin_toggle")
            )
            StudioFilterChip(
                label = if (mirrorEnabled) "X-Mirror ON" else "X-Mirror OFF",
                selected = mirrorEnabled,
                onClick = { mirrorEnabled = !mirrorEnabled },
                accentColor = ElectricIndigo,
                modifier = Modifier.testTag("phasec_xmirror_toggle")
            )
            StudioFilterChip(
                label = "Edit Ref",
                selected = node.referenceEditMode,
                onClick = { onToggleReferenceEdit(!node.referenceEditMode) },
                accentColor = KeyframeAmber,
                modifier = Modifier.testTag("phasec_edit_ref_toggle")
            )
        }

        if (landmarkMode) {
            Text(
                text = "6-Pin anatomical heights (depth auto-snaps inside mesh core):",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            StudioProSlider(
                label = "Chin Y",
                value = chinNorm,
                valueRange = 0.65f..0.96f,
                defaultValue = 0.85f,
                accentColor = StudioCyan,
                onValueChange = { chinNorm = it }
            )
            StudioProSlider(
                label = "Neck Y",
                value = neckNorm,
                valueRange = 0.60f..0.90f,
                defaultValue = 0.80f,
                accentColor = StudioCyan,
                onValueChange = { neckNorm = it }
            )
            StudioProSlider(
                label = "Hip Y",
                value = hipNorm,
                valueRange = 0.30f..0.70f,
                defaultValue = 0.50f,
                accentColor = StudioSliderAccents.LightingRig,
                onValueChange = { hipNorm = it }
            )
            StudioProSlider(
                label = "Ankle Y",
                value = ankleNorm,
                valueRange = 0.02f..0.24f,
                defaultValue = 0.08f,
                accentColor = StudioSliderAccents.LightingRig,
                onValueChange = { ankleNorm = it }
            )
            Button(
                onClick = {
                    onPlaceRigLandmarks(
                        minY + heightY * chinNorm,
                        minY + heightY * neckNorm,
                        minY + heightY * hipNorm,
                        minY + heightY * ankleNorm,
                        mirrorEnabled
                    )
                },
                enabled = hasMesh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("phasec_apply_6pin_button"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.GpsFixed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Fit Skeleton from 6-Pin Landmarks", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (node.referenceEditMode && hasSkeleton) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onNudgeReferenceBone(Vec3(-0.04f, 0f, 0f), mirrorEnabled) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("phasec_ref_nudge_x_minus"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) { Text("-X", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                OutlinedButton(
                    onClick = { onNudgeReferenceBone(Vec3(0.04f, 0f, 0f), mirrorEnabled) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("phasec_ref_nudge_x_plus"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) { Text("+X", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                OutlinedButton(
                    onClick = { onNudgeReferenceBone(Vec3(0f, 0.04f, 0f), mirrorEnabled) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("phasec_ref_nudge_y_plus"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) { Text("+Y", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                OutlinedButton(
                    onClick = { onNudgeReferenceBone(Vec3(0f, -0.04f, 0f), mirrorEnabled) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("phasec_ref_nudge_y_minus"),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) { Text("-Y", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
            }
        }

        if (hasSkeleton) {
            OutlinedButton(
                onClick = { onMatchRebuildRig(true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("phasec_match_rebuild_button"),
                border = BorderStroke(1.dp, KeyframeAmber)
            ) {
                Icon(Icons.Rounded.Build, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Match & Rebuild Rig (Keep Animation)", style = MaterialTheme.typography.labelMedium, color = KeyframeAmber)
            }
        }

        HorizontalDivider(color = HairlineBorder)

        // 2. Modular Presets & Limb Builder
        Text("Base Preset / Empty Rig", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(
                listOf(
                    ModularRigPreset.EMPTY_RIG,
                    ModularRigPreset.HORSE,
                    ModularRigPreset.DINOSAUR,
                    ModularRigPreset.FISH
                ),
                key = { it.name }
            ) { preset ->
                StudioFilterChip(
                    label = preset.label,
                    selected = false,
                    onClick = { onApplyModularPreset(preset) },
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("phasec_preset_${preset.name.lowercase(Locale.US)}")
                )
            }
        }

        if (hasSkeleton) {
            Text("Parent Bone for New Limb", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(bones.take(8), key = { it.id }) { b ->
                    StudioFilterChip(
                        label = b.name,
                        selected = b.name.equals(parentBoneName, ignoreCase = true),
                        onClick = { parentBoneName = b.name },
                        accentColor = ElectricIndigo
                    )
                }
            }
        }

        Text("Modular Limb Builder", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ModularLimbType.entries, key = { it.name }) { limb ->
                StudioFilterChip(
                    label = limb.shortLabel,
                    selected = false,
                    onClick = {
                        val defaultCount = when (limb) {
                            ModularLimbType.TAIL -> 4
                            ModularLimbType.NECK -> 3
                            ModularLimbType.EAR_CHAIN -> 3
                            else -> 3
                        }
                        onAddModularLimb(limb, parentBoneName, defaultCount, mirrorEnabled)
                    },
                    accentColor = StudioSliderAccents.WorldLandscape,
                    modifier = Modifier.testTag("phasec_add_limb_${limb.name.lowercase(Locale.US)}")
                )
            }
        }

        if (hasSkeleton) {
            HorizontalDivider(color = HairlineBorder)

            // 3. 3-Bone Quadruped / Animal IK Influence
            StudioProSlider(
                label = "3-Bone IK",
                value = ikInfluence,
                valueRange = 0f..1f,
                defaultValue = 0.75f,
                accentColor = KeyframeAmber,
                onValueChange = {
                    ikInfluence = it
                    onSetThreeBoneIkInfluence(it)
                }
            )
            OutlinedButton(
                onClick = {
                    val target = node.transform.position + Vec3(-0.20f, 0.05f, 0.20f)
                    onSolveThreeBoneIk("BL_LEG", target, ikInfluence)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("phasec_solve_3bone_ik_button"),
                border = BorderStroke(1.dp, StudioCyan)
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Solve 3-Bone Animal IK", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            }

            HorizontalDivider(color = HairlineBorder)

            // 4. C++ Split-Part Smart Bind + Auto Eyeball Lock + Weight Smooth
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioFilterChip(
                    label = "Split-Part Bind",
                    selected = splitPartsEnabled,
                    onClick = { splitPartsEnabled = !splitPartsEnabled },
                    accentColor = StudioCyan,
                    modifier = Modifier.testTag("phasec_split_parts_toggle")
                )
                StudioFilterChip(
                    label = "Auto Eyeball Lock",
                    selected = lockEyeballsEnabled,
                    onClick = { lockEyeballsEnabled = !lockEyeballsEnabled },
                    accentColor = StudioSliderAccents.MaterialVfx,
                    modifier = Modifier.testTag("phasec_eyeball_lock_toggle")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = { onSmartBindRig(splitPartsEnabled, lockEyeballsEnabled, 2) },
                    enabled = hasMesh && hasSkeleton,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("phasec_smart_bind_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Smart Bind", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onSmoothWeights(2) },
                    enabled = hasMesh && hasSkeleton,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("phasec_smooth_weights_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = BorderStroke(1.dp, StudioCyan)
                ) {
                    Text("Smooth Weights", style = MaterialTheme.typography.labelSmall, color = StudioCyan, maxLines = 1)
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 5. Toggleable Facial Sub-Rig & Calibrated Smart Blink
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Face, contentDescription = null, tint = StudioSliderAccents.MaterialVfx, modifier = Modifier.size(18.dp))
                    Column {
                        Text("Facial Sub-Rig", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text(
                            text = "Jaw, Eye L/R, Eyelids, Brows & Smart Blink",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                Switch(
                    checked = node.facialRig.enabled,
                    onCheckedChange = { enabled ->
                        onToggleFacialRig(enabled, if (enabled) blinkSlider else 0f, true)
                    },
                    modifier = Modifier.testTag("phasec_facial_rig_switch")
                )
            }

            if (node.facialRig.enabled) {
                StudioProSlider(
                    label = "Smart Blink",
                    value = blinkSlider,
                    valueRange = 0f..1f,
                    defaultValue = 0f,
                    accentColor = StudioSliderAccents.MaterialVfx,
                    onValueChange = {
                        blinkSlider = it
                        onToggleFacialRig(true, it, false)
                    }
                )
            }
        }
    }
}
