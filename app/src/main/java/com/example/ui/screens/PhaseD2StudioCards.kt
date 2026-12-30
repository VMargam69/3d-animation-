package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.model.MeshData
import com.example.engine.model.MeshEditOpKind
import com.example.engine.model.ProportionalEditConfig
import com.example.engine.model.ProportionalFalloff
import com.example.engine.model.SceneNode
import com.example.engine.model.TexturePaintBrush
import com.example.engine.model.TexturePaintConfig
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformOrientation
import com.example.engine.model.UvPackStats
import com.example.engine.model.Vec3
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private val PaintColorSwatches = listOf(
    0xFFFFFFFFL to "White",
    0xFFEF4444L to "Crimson",
    0xFFF59E0BL to "Amber",
    0xFF10B981L to "Emerald",
    0xFF38BDF8L to "Sky",
    0xFF6366F1L to "Indigo",
    0xFFD89F7EL to "Skin",
    0xFF1E293BL to "Charcoal"
)

@Composable
fun PhaseD2TexturePaintCard(
    node: SceneNode?,
    config: TexturePaintConfig,
    onTogglePaint: (Boolean) -> Unit,
    onUpdateConfig: ((TexturePaintConfig) -> TexturePaintConfig) -> Unit,
    onUndoStroke: () -> Unit,
    onClearMask: () -> Unit
) {
    StudioControlCard(
        title = "Direct 3D Texture Paint",
        accentColor = StudioSliderAccents.MaterialVfx,
        modifier = Modifier.testTag("phase_d2_texture_paint_card")
    ) {
        if (node?.mesh == null) {
            Text(
                "Select a 3D mesh object to paint colors directly onto its surface.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            return@StudioControlCard
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (config.enabled) "Viewport 3D Paint Active" else "Enable 3D Paint Mode",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (config.enabled) StudioCyan else TextPrimary
                )
                Text(
                    "1-finger paints mesh · 2-finger or empty space orbits",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            Switch(
                checked = config.enabled,
                onCheckedChange = onTogglePaint,
                modifier = Modifier.testTag("texture_paint_toggle"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CharcoalCanvas,
                    checkedTrackColor = StudioCyan
                )
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TexturePaintBrush.entries.take(3).forEach { brush ->
                StudioFilterChip(
                    label = brush.label,
                    selected = config.brush == brush,
                    onClick = { onUpdateConfig { it.copy(brush = brush, hasCloneAnchor = if (brush == TexturePaintBrush.CLONE) false else it.hasCloneAnchor) } },
                    modifier = Modifier.weight(1f).testTag("paint_brush_${brush.name.lowercase()}"),
                    accentColor = StudioSliderAccents.MaterialVfx
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            TexturePaintBrush.entries.drop(3).forEach { brush ->
                StudioFilterChip(
                    label = brush.label,
                    selected = config.brush == brush,
                    onClick = { onUpdateConfig { it.copy(brush = brush, hasCloneAnchor = if (brush == TexturePaintBrush.CLONE) false else it.hasCloneAnchor) } },
                    modifier = Modifier.weight(1f).testTag("paint_brush_${brush.name.lowercase()}"),
                    accentColor = StudioSliderAccents.MaterialVfx
                )
            }
        }

        if (config.brush == TexturePaintBrush.CLONE) {
            Text(
                if (config.hasCloneAnchor) "Clone source locked — drag to stamp texture"
                else "Tap mesh once to set Clone source anchor",
                style = MaterialTheme.typography.labelSmall,
                color = KeyframeAmber
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PaintColorSwatches.forEach { (argb, label) ->
                val selected = (config.colorHex and 0xFFFFFFL) == (argb and 0xFFFFFFL)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) StudioCyan else HairlineBorder,
                            shape = CircleShape
                        )
                        .clickable { onUpdateConfig { it.copy(colorHex = argb) } }
                        .testTag("paint_swatch_${label.lowercase()}")
                )
            }
        }

        StudioProSlider(
            label = "Brush Size",
            value = config.radius,
            onValueChange = { v -> onUpdateConfig { it.copy(radius = v.coerceIn(0.02f, 1.0f)) } },
            valueRange = 0.02f..1.0f,
            defaultValue = 0.16f,
            accentColor = StudioSliderAccents.MaterialVfx,
            valueText = String.format(Locale.US, "%.2fm", config.radius),
            modifier = Modifier.testTag("paint_brush_radius_slider")
        )

        StudioProSlider(
            label = "Brush Strength",
            value = config.strength,
            onValueChange = { v -> onUpdateConfig { it.copy(strength = v.coerceIn(0.05f, 1.0f)) } },
            valueRange = 0.05f..1.0f,
            defaultValue = 0.85f,
            accentColor = StudioSliderAccents.MaterialVfx,
            valueText = "${(config.strength * 100f).toInt()}%",
            modifier = Modifier.testTag("paint_brush_strength_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("X-Symmetry Mirror", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            Switch(
                checked = config.mirrorX,
                onCheckedChange = { m -> onUpdateConfig { it.copy(mirrorX = m) } },
                modifier = Modifier.testTag("paint_mirror_x_toggle"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CharcoalCanvas,
                    checkedTrackColor = StudioCyan
                )
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onUndoStroke,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("paint_undo_stroke_button"),
                border = BorderStroke(1.dp, StudioCyan),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo stroke", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Undo", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
            OutlinedButton(
                onClick = onClearMask,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("paint_clear_mask_button"),
                border = BorderStroke(1.dp, KeyframeAmber),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Icon(Icons.Rounded.Clear, contentDescription = "Clear paint mask", tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Clear Mask", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
        }
    }
}

@Composable
fun PhaseD2ProportionalAndPrecisionCard(
    node: SceneNode?,
    proportionalConfig: ProportionalEditConfig,
    orientation: TransformOrientation,
    rotateAxis: TransformAxis,
    onUpdateProportional: ((ProportionalEditConfig) -> ProportionalEditConfig) -> Unit,
    onSetOrientation: (TransformOrientation) -> Unit,
    onSetRotateAxis: (TransformAxis) -> Unit,
    onApplyPrecisionTransform: (moveDelta: Vec3, rotateAxis: TransformAxis, rotateAngleDeg: Float, orientation: TransformOrientation) -> Unit
) {
    var moveXText by remember(node?.id) { mutableStateOf("0.00") }
    var moveYText by remember(node?.id) { mutableStateOf("0.00") }
    var moveZText by remember(node?.id) { mutableStateOf("0.00") }
    var rotDegText by remember(node?.id) { mutableStateOf("0.0") }

    StudioControlCard(
        title = "Proportional Edit & Precision",
        accentColor = StudioSliderAccents.TransformCamera,
        modifier = Modifier.testTag("phase_d2_proportional_precision_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Proportional Falloff", style = MaterialTheme.typography.labelMedium, color = if (proportionalConfig.enabled) StudioCyan else TextPrimary)
                Text("Smooth vertex soft-selection radius circle", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            Switch(
                checked = proportionalConfig.enabled,
                onCheckedChange = { en -> onUpdateProportional { it.copy(enabled = en) } },
                modifier = Modifier.testTag("proportional_edit_toggle"),
                colors = SwitchDefaults.colors(checkedThumbColor = CharcoalCanvas, checkedTrackColor = StudioCyan)
            )
        }

        if (proportionalConfig.enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                ProportionalFalloff.entries.forEach { curve ->
                    StudioFilterChip(
                        label = curve.label,
                        selected = proportionalConfig.falloff == curve,
                        onClick = { onUpdateProportional { it.copy(falloff = curve) } },
                        modifier = Modifier.weight(1f).testTag("proportional_falloff_${curve.name.lowercase()}"),
                        accentColor = StudioSliderAccents.TransformCamera
                    )
                }
            }
            StudioProSlider(
                label = "Falloff Radius",
                value = proportionalConfig.radius,
                onValueChange = { r -> onUpdateProportional { it.copy(radius = r.coerceIn(0.05f, 3.0f)) } },
                valueRange = 0.05f..3.0f,
                defaultValue = 0.35f,
                accentColor = StudioSliderAccents.TransformCamera,
                valueText = String.format(Locale.US, "%.2fm", proportionalConfig.radius),
                modifier = Modifier.testTag("proportional_radius_slider")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                StudioFilterChip(
                    label = if (proportionalConfig.connectedOnly) "Connected: ON" else "Connected: OFF",
                    selected = proportionalConfig.connectedOnly,
                    onClick = { onUpdateProportional { it.copy(connectedOnly = !it.connectedOnly) } },
                    modifier = Modifier.weight(1f).testTag("proportional_connected_toggle"),
                    accentColor = StudioCyan
                )
                StudioFilterChip(
                    label = if (proportionalConfig.mirrorX) "Mirror X: ON" else "Mirror X: OFF",
                    selected = proportionalConfig.mirrorX,
                    onClick = { onUpdateProportional { it.copy(mirrorX = !it.mirrorX) } },
                    modifier = Modifier.weight(1f).testTag("proportional_mirror_toggle"),
                    accentColor = StudioCyan
                )
            }
        }

        HorizontalDivider(color = HairlineBorder)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
            Text("Precision Transform Adjuster", style = MaterialTheme.typography.labelMedium, color = KeyframeAmber)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            TransformOrientation.entries.forEach { ori ->
                StudioFilterChip(
                    label = ori.label,
                    selected = orientation == ori,
                    onClick = { onSetOrientation(ori) },
                    modifier = Modifier.weight(1f).testTag("precision_orientation_${ori.name.lowercase()}"),
                    accentColor = KeyframeAmber
                )
            }
        }

        val tfColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = StudioCyan,
            unfocusedBorderColor = HairlineBorder,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedContainerColor = SurfaceElevated,
            unfocusedContainerColor = SurfaceElevated
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = moveXText,
                onValueChange = { moveXText = it },
                label = { Text("dX (m)", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = tfColors,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.weight(1f).testTag("precision_move_x_input")
            )
            OutlinedTextField(
                value = moveYText,
                onValueChange = { moveYText = it },
                label = { Text("dY (m)", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = tfColors,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.weight(1f).testTag("precision_move_y_input")
            )
            OutlinedTextField(
                value = moveZText,
                onValueChange = { moveZText = it },
                label = { Text("dZ (m)", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = tfColors,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.weight(1f).testTag("precision_move_z_input")
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = rotDegText,
                onValueChange = { rotDegText = it },
                label = { Text("Rotate (°)", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = tfColors,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.weight(1f).testTag("precision_rotate_deg_input")
            )
            listOf(TransformAxis.X, TransformAxis.Y, TransformAxis.Z).forEach { ax ->
                StudioFilterChip(
                    label = ax.name,
                    selected = rotateAxis == ax,
                    onClick = { onSetRotateAxis(ax) },
                    modifier = Modifier.width(44.dp).testTag("precision_axis_${ax.name.lowercase()}"),
                    accentColor = StudioCyan
                )
            }
        }

        Button(
            onClick = {
                val dx = moveXText.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
                val dy = moveYText.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
                val dz = moveZText.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
                val deg = rotDegText.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
                onApplyPrecisionTransform(Vec3(dx, dy, dz), rotateAxis, deg, orientation)
                moveXText = "0.00"
                moveYText = "0.00"
                moveZText = "0.00"
                rotDegText = "0.0"
            },
            enabled = node != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("precision_apply_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Text("Apply Exact Delta", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

@Composable
fun PhaseD2AutoUvAndMeshEditCard(
    node: SceneNode?,
    allNodes: List<SceneNode>,
    lastUvStats: UvPackStats?,
    bakeInProgress: Boolean,
    lastBakeSummary: String?,
    onAutoUvPack: (resolution: Int, paddingPx: Int, preRotateDeg: Int) -> Unit,
    onApplyMeshEditOp: (op: MeshEditOpKind, amount: Float) -> Unit,
    onBakeHighToLow: (highNodeId: String, lowNodeId: String, resolution: Int, bakeNormal: Boolean, bakeAo: Boolean, bakeAlbedo: Boolean) -> Unit,
    stagePbrKitActions: StagePbrKitActions? = null
) {
    var uvRes by remember { mutableIntStateOf(1024) }
    var uvPadding by remember { mutableFloatStateOf(8f) }
    var preRotateDeg by remember { mutableIntStateOf(90) }
    var editOpAmount by remember { mutableFloatStateOf(0.14f) }

    val meshNodes = remember(allNodes) { allNodes.filter { it.mesh != null } }
    var highNodeId by remember(meshNodes, node?.id) {
        mutableStateOf(
            meshNodes.firstOrNull { it.id != node?.id }?.id ?: node?.id ?: ""
        )
    }
    var bakeRes by remember { mutableIntStateOf(512) }
    var bakeNormal by remember { mutableStateOf(true) }
    var bakeAo by remember { mutableStateOf(true) }
    var bakeAlbedo by remember { mutableStateOf(true) }

    StudioControlCard(
        title = "Auto-UV Packer, Edit & Map Baker",
        accentColor = StudioSliderAccents.WorldLandscape,
        modifier = Modifier.testTag("phase_d2_uv_edit_bake_card")
    ) {
        if (node?.mesh == null) {
            Text(
                "Select a 3D mesh to unwrap UVs, run modeling ops, or bake Normal/AO maps.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            return@StudioControlCard
        }

        // --- 1. 1-Click Auto-UV & Pack + 2D UV Preview ---
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.GridOn, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
            Text("1-Click Smart Auto-UV Packer", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(512 to "512", 1024 to "1K", 2048 to "2K").forEach { (r, label) ->
                StudioFilterChip(
                    label = label,
                    selected = uvRes == r,
                    onClick = { uvRes = r },
                    modifier = Modifier.weight(1f).testTag("uv_res_$r"),
                    accentColor = StudioCyan
                )
            }
            listOf(0, 90, 45).forEach { deg ->
                StudioFilterChip(
                    label = "${deg}°",
                    selected = preRotateDeg == deg,
                    onClick = { preRotateDeg = deg },
                    modifier = Modifier.weight(1f).testTag("uv_rot_$deg"),
                    accentColor = ElectricIndigo
                )
            }
        }

        StudioProSlider(
            label = "Island Padding",
            value = uvPadding,
            onValueChange = { uvPadding = it },
            valueRange = 2f..16f,
            defaultValue = 8f,
            accentColor = StudioCyan,
            valueText = "${uvPadding.toInt()} px",
            modifier = Modifier.testTag("uv_padding_slider")
        )

        Button(
            onClick = { onAutoUvPack(uvRes, uvPadding.toInt(), preRotateDeg) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("auto_uv_pack_button"),
            colors = ButtonDefaults.buttonColors(containerColor = StudioCyan)
        ) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = CharcoalCanvas, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("1-Click Auto-UV & Pack", style = MaterialTheme.typography.labelMedium, color = CharcoalCanvas, fontWeight = FontWeight.Bold)
        }

        val displayStats = node.uvPackStats ?: lastUvStats
        if (displayStats != null) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceElevated, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    "Coverage ${String.format(Locale.US, "%.1f%%", displayStats.coveragePercent)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = SuccessGreen
                )
                Text(
                    "${displayStats.chartCount} Charts",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = StudioCyan
                )
                Text(
                    "${displayStats.elapsedMs.toInt()}ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = KeyframeAmber
                )
            }
        }

        // 2D UV Layout Preview Canvas
        UvMapPreviewCanvas(
            mesh = node.mesh,
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .testTag("uv_2d_preview_canvas")
        )

        HorizontalDivider(color = HairlineBorder)

        // --- 2. 5 Mesh Edit Modeling Tools ---
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Brush, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
            Text("Quick Mesh Edit Tools", style = MaterialTheme.typography.labelMedium, color = KeyframeAmber)
        }

        StudioProSlider(
            label = "Edit Amount",
            value = editOpAmount,
            onValueChange = { editOpAmount = it },
            valueRange = 0.04f..0.45f,
            defaultValue = 0.14f,
            accentColor = KeyframeAmber,
            valueText = String.format(Locale.US, "%.2f", editOpAmount),
            modifier = Modifier.testTag("mesh_edit_amount_slider")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(MeshEditOpKind.EXTRUDE, MeshEditOpKind.INSET, MeshEditOpKind.BEVEL).forEach { op ->
                OutlinedButton(
                    onClick = { onApplyMeshEditOp(op, editOpAmount) },
                    modifier = Modifier.weight(1f).heightIn(min = 42.dp).testTag("mesh_op_${op.name.lowercase()}"),
                    border = BorderStroke(1.dp, StudioCyan),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text(op.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(MeshEditOpKind.LOOP_CUT, MeshEditOpKind.SMOOTH).forEach { op ->
                OutlinedButton(
                    onClick = { onApplyMeshEditOp(op, editOpAmount) },
                    modifier = Modifier.weight(1f).heightIn(min = 42.dp).testTag("mesh_op_${op.name.lowercase()}"),
                    border = BorderStroke(1.dp, ElectricIndigo),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text(op.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                }
            }
        }

        HorizontalDivider(color = HairlineBorder)

        // --- 3. Mobile High-to-Low Normal / AO / Albedo Baker ---
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Layers, contentDescription = null, tint = StudioSliderAccents.WorldLandscape, modifier = Modifier.size(16.dp))
            Text("High-to-Low Map Baker (≤ 50K tris)", style = MaterialTheme.typography.labelMedium, color = StudioSliderAccents.WorldLandscape)
        }

        val highNode = meshNodes.firstOrNull { it.id == highNodeId } ?: node
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated, RoundedCornerShape(8.dp))
                .clickable {
                    if (meshNodes.size > 1) {
                        val idx = meshNodes.indexOfFirst { it.id == highNode.id }.coerceAtLeast(0)
                        highNodeId = meshNodes[(idx + 1) % meshNodes.size].id
                    }
                }
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("bake_high_source_picker"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("High-Poly Source", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(
                "${highNode.name} (${highNode.mesh?.triangleCount ?: 0} tris) ↻",
                style = MaterialTheme.typography.labelSmall,
                color = StudioCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            StudioFilterChip("512", bakeRes == 512, { bakeRes = 512 }, modifier = Modifier.weight(1f).testTag("bake_res_512"), accentColor = StudioCyan)
            StudioFilterChip("1K", bakeRes == 1024, { bakeRes = 1024 }, modifier = Modifier.weight(1f).testTag("bake_res_1024"), accentColor = StudioCyan)
            StudioFilterChip("Normal", bakeNormal, { bakeNormal = !bakeNormal }, modifier = Modifier.weight(1f).testTag("bake_chan_normal"), accentColor = ElectricIndigo)
            StudioFilterChip("AO", bakeAo, { bakeAo = !bakeAo }, modifier = Modifier.weight(1f).testTag("bake_chan_ao"), accentColor = ElectricIndigo)
            StudioFilterChip("Albedo", bakeAlbedo, { bakeAlbedo = !bakeAlbedo }, modifier = Modifier.weight(1f).testTag("bake_chan_albedo"), accentColor = ElectricIndigo)
        }

        Button(
            onClick = {
                onBakeHighToLow(highNode.id, node.id, bakeRes, bakeNormal, bakeAo, bakeAlbedo)
            },
            enabled = !bakeInProgress && (bakeNormal || bakeAo || bakeAlbedo),
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("bake_high_to_low_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            if (bakeInProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(8.dp))
                Text("Baking Maps…", style = MaterialTheme.typography.labelMedium, color = Color.White)
            } else {
                Text("Bake to Selected Low-Poly", style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }

        if (!lastBakeSummary.isNullOrBlank()) {
            Text(
                lastBakeSummary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = SuccessGreen
            )
        }

        if (stagePbrKitActions != null) {
            Spacer(Modifier.height(6.dp))
            UvPaintKitBridgeSection(
                hasMeshTarget = true,
                actions = stagePbrKitActions
            )
        }
    }
}

@Composable
private fun UvMapPreviewCanvas(
    mesh: MeshData,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CharcoalCanvas,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(140.dp).padding(6.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            // 4x4 UV grid lines
            val gridColor = Color(0xFF1E293B)
            for (g in 0..4) {
                val t = g / 4f
                drawLine(gridColor, Offset(t * w, 0f), Offset(t * w, h), strokeWidth = 1f)
                drawLine(gridColor, Offset(0f, t * h), Offset(w, t * h), strokeWidth = 1f)
            }

            val uvs = mesh.uvs
            val indices = mesh.indices
            val triCount = indices.size / 3
            val maxDrawTris = minOf(triCount, 1800)
            val step = if (triCount > maxDrawTris) (triCount / maxDrawTris).coerceAtLeast(1) else 1
            val wireColor = Color(0xCC38BDF8)

            var t = 0
            while (t < triCount) {
                val i0 = indices[t * 3]
                val i1 = indices[t * 3 + 1]
                val i2 = indices[t * 3 + 2]
                if (i0 * 2 + 1 < uvs.size && i1 * 2 + 1 < uvs.size && i2 * 2 + 1 < uvs.size) {
                    val p0 = Offset(uvs[i0 * 2].coerceIn(0f, 1f) * w, (1f - uvs[i0 * 2 + 1].coerceIn(0f, 1f)) * h)
                    val p1 = Offset(uvs[i1 * 2].coerceIn(0f, 1f) * w, (1f - uvs[i1 * 2 + 1].coerceIn(0f, 1f)) * h)
                    val p2 = Offset(uvs[i2 * 2].coerceIn(0f, 1f) * w, (1f - uvs[i2 * 2 + 1].coerceIn(0f, 1f)) * h)
                    drawLine(wireColor, p0, p1, strokeWidth = 1f)
                    drawLine(wireColor, p1, p2, strokeWidth = 1f)
                    drawLine(wireColor, p2, p0, strokeWidth = 1f)
                }
                t += step
            }
        }
    }
}
