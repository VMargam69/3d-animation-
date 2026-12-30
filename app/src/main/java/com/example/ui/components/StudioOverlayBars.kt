package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PanelStyle
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoScreenLabels
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

private val AxisRed = Color(0xFFFF4D57)
private val AxisGreen = Color(0xFF2EE87A)
private val AxisBlue = Color(0xFF4D94FF)

/**
 * Crisp floating 3D-projected X / Y / Z glassmorphic axis badges anchored directly at the
 * live tips of the active 3D Move / Rotate / Scale gizmo. Never intercepts viewport touches.
 */
@Composable
fun FloatingGizmoAxisLabelsOverlay(
    labelsProvider: () -> GizmoScreenLabels,
    activeAxis: GizmoAxisHit,
    tool: TransformTool,
    modifier: Modifier = Modifier
) {
    if (tool != TransformTool.MOVE && tool != TransformTool.ROTATE && tool != TransformTool.SCALE) return
    val density = LocalDensity.current
    val badgeSizeDp = 16.dp
    val badgeHalfPx = with(density) { (badgeSizeDp / 2f).toPx() }
    val marginPx = with(density) { 12.dp.toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val labels = labelsProvider()
        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val scaleX = boxW / labels.viewportW.coerceAtLeast(1).toFloat()
        val scaleY = boxH / labels.viewportH.coerceAtLeast(1).toFloat()

        @Composable
        fun AxisBadge(
            letter: String,
            axis: GizmoAxisHit,
            rawPos: Pair<Float, Float>?,
            accent: Color,
            tag: String
        ) {
            if (rawPos == null) return
            val px = rawPos.first * scaleX
            val py = rawPos.second * scaleY
            // Hide cleanly when the axis tip projects outside the viewport frustum
            if (!px.isFinite() || !py.isFinite() ||
                px < -badgeHalfPx || px > boxW + badgeHalfPx ||
                py < -badgeHalfPx || py > boxH + badgeHalfPx
            ) return

            val clampedX = px.coerceIn(marginPx, (boxW - marginPx).coerceAtLeast(marginPx))
            val clampedY = py.coerceIn(marginPx, (boxH - marginPx).coerceAtLeast(marginPx))

            val hasActive = activeAxis == GizmoAxisHit.X ||
                activeAxis == GizmoAxisHit.Y ||
                activeAxis == GizmoAxisHit.Z
            val isThisActive = activeAxis == axis

            val targetScale = when {
                isThisActive -> 1.18f
                hasActive -> 0.86f
                else -> 1.0f
            }
            val targetAlpha = when {
                isThisActive -> 1.0f
                hasActive -> 0.34f
                else -> 0.92f
            }
            val animScale by animateFloatAsState(
                targetValue = targetScale,
                animationSpec = tween(durationMillis = 120),
                label = "gizmo_badge_scale_$letter"
            )
            val animAlpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = tween(durationMillis = 120),
                label = "gizmo_badge_alpha_$letter"
            )

            // Plain Box (never Material3 Surface) so touches pass straight through to the 3D gizmo underneath
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (clampedX - badgeHalfPx).roundToInt(),
                            (clampedY - badgeHalfPx).roundToInt()
                        )
                    }
                    .size(badgeSizeDp)
                    .graphicsLayer {
                        this.scaleX = animScale
                        this.scaleY = animScale
                        this.alpha = animAlpha
                    }
                    .background(
                        color = if (isThisActive) accent else Color(0xD6141720),
                        shape = CircleShape
                    )
                    .border(
                        width = if (isThisActive) 1.35.dp else 1.0.dp,
                        color = if (isThisActive) Color.White.copy(alpha = 0.92f) else accent.copy(alpha = 0.92f),
                        shape = CircleShape
                    )
                    .testTag(tag)
            ) {
                Text(
                    text = letter,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.sp,
                        lineHeight = 9.sp,
                        letterSpacing = 0.sp
                    ),
                    color = if (isThisActive) Color(0xFF0A0C12) else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AxisBadge("X", GizmoAxisHit.X, labels.xPos, AxisRed, "gizmo_label_x")
        AxisBadge("Y", GizmoAxisHit.Y, labels.yPos, AxisGreen, "gizmo_label_y")
        AxisBadge("Z", GizmoAxisHit.Z, labels.zPos, AxisBlue, "gizmo_label_z")
    }
}

/**
 * Floating translucent X / Y / Z numeric coordinate pill displayed above the timeline
 * whenever Move, Rotate, or Scale is active on a selected object.
 * Tapping any axis opens a fast numeric keypad dialog to snap exact values.
 */
@Composable
fun FloatingTransformCoordinatePill(
    transform: Transform3D,
    tool: TransformTool,
    onUpdateTransform: (Transform3D) -> Unit,
    modifier: Modifier = Modifier,
    activeDragAxis: GizmoAxisHit = GizmoAxisHit.NONE,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    compact: Boolean = false,
    onBeginTransformUndo: () -> Unit = {}
) {
    if (tool != TransformTool.MOVE && tool != TransformTool.ROTATE && tool != TransformTool.SCALE) return

    var editingAxis by remember { mutableStateOf<String?>(null) }
    var draftValue by remember { mutableStateOf("") }

    val activeVec = when (tool) {
        TransformTool.MOVE, TransformTool.SELECT -> transform.position
        TransformTool.ROTATE -> transform.rotation
        TransformTool.SCALE -> transform.scale
    }
    val unitSuffix = when (tool) {
        TransformTool.ROTATE -> "°"
        TransformTool.SCALE -> "×"
        else -> ""
    }
    val toolPrefix = when (tool) {
        TransformTool.MOVE -> "MOV"
        TransformTool.ROTATE -> "ROT"
        TransformTool.SCALE -> "SCL"
        TransformTool.SELECT -> ""
    }
    val toolIcon = when (tool) {
        TransformTool.MOVE -> Icons.Rounded.OpenWith
        TransformTool.ROTATE -> Icons.AutoMirrored.Rounded.RotateRight
        TransformTool.SCALE -> Icons.Rounded.AspectRatio
        TransformTool.SELECT -> Icons.Rounded.OpenWith
    }

    fun formatVal(v: Float): String = when (tool) {
        TransformTool.ROTATE -> String.format(Locale.US, "%.1f°", v)
        TransformTool.SCALE -> String.format(Locale.US, "%.2f×", v)
        else -> String.format(Locale.US, "%.2f", v)
    }

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.testTag("floating_xyz_coordinate_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                    .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = toolIcon,
                    contentDescription = toolPrefix,
                    tint = ElectricIndigo,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = toolPrefix,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    ),
                    color = TextSecondary
                )
            }
            AxisValueChip(
                axis = "X",
                valueText = formatVal(activeVec.x),
                accent = AxisRed,
                isActive = activeDragAxis == GizmoAxisHit.X,
                onClick = {
                    editingAxis = "X"
                    draftValue = String.format(Locale.US, "%.3f", activeVec.x)
                },
                testTag = "xyz_chip_x"
            )
            AxisValueChip(
                axis = "Y",
                valueText = formatVal(activeVec.y),
                accent = AxisGreen,
                isActive = activeDragAxis == GizmoAxisHit.Y,
                onClick = {
                    editingAxis = "Y"
                    draftValue = String.format(Locale.US, "%.3f", activeVec.y)
                },
                testTag = "xyz_chip_y"
            )
            AxisValueChip(
                axis = "Z",
                valueText = formatVal(activeVec.z),
                accent = AxisBlue,
                isActive = activeDragAxis == GizmoAxisHit.Z,
                onClick = {
                    editingAxis = "Z"
                    draftValue = String.format(Locale.US, "%.3f", activeVec.z)
                },
                testTag = "xyz_chip_z"
            )
        }
    }

    editingAxis?.let { axis ->
        val labelTitle = when (tool) {
            TransformTool.MOVE -> "Position $axis"
            TransformTool.ROTATE -> "Rotation $axis (deg)"
            TransformTool.SCALE -> "Scale $axis"
            TransformTool.SELECT -> axis
        }
        val parsedValue = draftValue.trim().replace(',', '.').toFloatOrNull()
        val isValueValid = parsedValue != null && parsedValue.isFinite()
        AlertDialog(
            onDismissRequest = { editingAxis = null },
            containerColor = SurfaceElevated,
            title = { Text(labelTitle, color = TextPrimary, style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = draftValue,
                    onValueChange = { draftValue = it },
                    singleLine = true,
                    isError = draftValue.isNotBlank() && !isValueValid,
                    supportingText = if (draftValue.isNotBlank() && !isValueValid) {
                        { Text("Enter a valid finite number") }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Value$unitSuffix") },
                    modifier = Modifier.fillMaxWidth().testTag("xyz_numeric_input")
                )
            },
            confirmButton = {
                Button(
                    enabled = isValueValid,
                    onClick = {
                        val parsed = draftValue.trim().replace(',', '.').toFloatOrNull()
                        if (parsed != null && parsed.isFinite()) {
                            val clamped = if (tool == TransformTool.SCALE) parsed.coerceIn(0.01f, 100f) else parsed
                            val nextVec = when (axis) {
                                "X" -> Vec3(clamped, activeVec.y, activeVec.z)
                                "Y" -> Vec3(activeVec.x, clamped, activeVec.z)
                                else -> Vec3(activeVec.x, activeVec.y, clamped)
                            }
                            val nextTransform = when (tool) {
                                TransformTool.MOVE -> transform.copy(position = nextVec)
                                TransformTool.ROTATE -> transform.copy(rotation = nextVec)
                                TransformTool.SCALE -> transform.copy(scale = nextVec)
                                TransformTool.SELECT -> transform
                            }
                            onBeginTransformUndo()
                            onUpdateTransform(nextTransform)
                        }
                        editingAxis = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier.testTag("xyz_numeric_confirm")
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { editingAxis = null }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun AxisValueChip(
    axis: String,
    valueText: String,
    accent: Color,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (isActive) accent.copy(alpha = 0.22f) else SurfaceCard.copy(alpha = 0.85f),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) accent else accent.copy(alpha = 0.38f)
        ),
        modifier = Modifier.height(30.dp).testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(
                        color = if (isActive) accent else accent.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(5.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = axis,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 10.sp
                    ),
                    color = if (isActive) Color(0xFF0A0C12) else accent
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isActive) Color.White else TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Non-blocking bottom Smoothness Crease Angle (0..100°) slider bar.
 * Lets users preview faceted vs smooth normals live on the 3D viewport behind the strip.
 */
@Composable
fun InlineSmoothnessSliderBar(
    smoothnessAngle: Float,
    nodeName: String,
    onChangeSmoothness: (Float) -> Unit,
    onClose: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.GLASS,
    modifier: Modifier = Modifier
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("inline_smoothness_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.BlurOn, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
                Text(
                    text = "Smoothness • $nodeName",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = ElectricIndigo.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "${smoothnessAngle.roundToInt()}°",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                        color = StudioCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(32.dp).testTag("inline_smoothness_close")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done", tint = StudioCyan, modifier = Modifier.size(18.dp))
                }
            }

            StudioProSlider(
                label = "Angle",
                value = smoothnessAngle.coerceIn(0f, 100f),
                valueRange = 0f..100f,
                onValueChange = onChangeSmoothness,
                accentColor = StudioSliderAccents.MaterialVfx,
                unit = "°",
                defaultValue = 30f,
                labelWidth = 48.dp,
                modifier = Modifier.testTag("inline_smoothness_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0f to "Flat 0°", 30f to "Auto 30°", 65f to "Soft 65°", 100f to "Smooth 100°").forEach { (deg, lbl) ->
                    val sel = kotlin.math.abs(smoothnessAngle - deg) < 3f
                    Surface(
                        onClick = { onChangeSmoothness(deg) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (sel) ElectricIndigo else SurfaceCard,
                        border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                        modifier = Modifier.weight(1f).height(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Non-blocking bottom Sky Quick Bar with live Time-of-Day (0..24h), Sun Angle (0..360°),
 * Horizon Fog toggle, and quick atmosphere presets so users watch the 3D sky update live.
 */
@Composable
fun InlineSkyQuickBar(
    config: SkyEnvironmentConfig,
    onSelectPreset: (SkyEnvironmentPreset) -> Unit,
    onUpdateTimeOfDay: (Float) -> Unit,
    onUpdateConfig: (SkyEnvironmentConfig) -> Unit,
    onOpenFullSkySheet: () -> Unit,
    onClose: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.GLASS,
    modifier: Modifier = Modifier
) {
    var activeSubControl by remember { mutableStateOf("TIME") } // TIME, ANGLE, PRESET
    val currentHour = remember(config.sunElevationDeg, config.preset) {
        SkyEnvironmentManager.estimateTimeOfDayHour(config)
    }

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("inline_sky_quick_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(18.dp))
                Text(
                    text = "Sky • ${config.preset.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = { onUpdateConfig(config.copy(fogEnabled = !config.fogEnabled)) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (config.fogEnabled) StudioCyan.copy(alpha = 0.22f) else SurfaceCard,
                    border = BorderStroke(1.dp, if (config.fogEnabled) StudioCyan else HairlineBorder),
                    modifier = Modifier.height(28.dp)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        Text("Fog", style = MaterialTheme.typography.labelSmall, color = if (config.fogEnabled) StudioCyan else TextSecondary)
                    }
                }
                Surface(
                    onClick = onOpenFullSkySheet,
                    shape = RoundedCornerShape(8.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.height(28.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                        Text("More", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(30.dp).testTag("inline_sky_close")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Sky Bar", tint = TextSecondary, modifier = Modifier.size(17.dp))
                }
            }

            // Tab pills: Time of Day / Sun Angle / Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("TIME" to "Time ${String.format(Locale.US, "%02d:00", currentHour.roundToInt() % 24)}", "ANGLE" to "Angle ${config.sunAzimuthDeg.roundToInt()}°", "PRESET" to "Presets").forEach { (id, label) ->
                    val sel = activeSubControl == id
                    Surface(
                        onClick = { activeSubControl = id },
                        shape = RoundedCornerShape(8.dp),
                        color = if (sel) ElectricIndigo else SurfaceCard,
                        border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                        modifier = Modifier.weight(1f).height(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            when (activeSubControl) {
                "TIME" -> {
                    StudioProSlider(
                        label = "Time",
                        value = currentHour.coerceIn(0f, 24f),
                        valueRange = 0f..24f,
                        onValueChange = onUpdateTimeOfDay,
                        accentColor = StudioSliderAccents.LightingRig,
                        valueText = String.format(Locale.US, "%02d:00", currentHour.roundToInt() % 24),
                        defaultValue = 11f,
                        labelWidth = 46.dp,
                        modifier = Modifier.testTag("inline_sky_time_slider")
                    )
                }
                "ANGLE" -> {
                    StudioProSlider(
                        label = "Azimuth",
                        value = ((config.sunAzimuthDeg % 360f) + 360f) % 360f,
                        valueRange = 0f..360f,
                        onValueChange = { onUpdateConfig(config.copy(sunAzimuthDeg = it)) },
                        accentColor = StudioSliderAccents.WorldLandscape,
                        unit = "°",
                        defaultValue = 45f,
                        labelWidth = 54.dp,
                        modifier = Modifier.testTag("inline_sky_angle_slider")
                    )
                }
                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SkyEnvironmentPreset.entries.forEach { preset ->
                            val sel = config.preset == preset
                            Surface(
                                onClick = { onSelectPreset(preset) },
                                shape = RoundedCornerShape(9.dp),
                                color = if (sel) ElectricIndigo else SurfaceCard,
                                border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                    Text(preset.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean bottom Modeling Edit Mode action bar (matching Screenshot 5 studio dock):
 * Floating centered inline `✎ ObjectName` rename pill above a full-width dark scrollable action bar
 * (< Exit, Move, Rotate, Scale, Smooth, Extrude, Inset, Bevel, Mirror, Subdiv, Material, Copy, Hide, Delete, Group, Rig, Export).
 */
@Composable
fun ModelingBottomActionStrip(
    activeTool: TransformTool,
    selectionMode: com.example.viewmodel.ViewportSelectionMode = com.example.viewmodel.ViewportSelectionMode.FACE,
    nodeName: String? = null,
    nodeVisible: Boolean = true,
    onRenameNode: ((String) -> Unit)? = null,
    onSelectTool: (TransformTool) -> Unit,
    onOpenSmoothness: () -> Unit,
    onExtrude: () -> Unit,
    onInset: () -> Unit,
    onBevel: () -> Unit,
    onMirrorX: () -> Unit,
    onSubdivide: () -> Unit,
    onSolidify: (() -> Unit)? = null,
    onLoopCut: (() -> Unit)? = null,
    onDissolve: (() -> Unit)? = null,
    onLineCut: (() -> Unit)? = null,
    onOpenModifiers: (() -> Unit)? = null,
    onOpenMaterial: (() -> Unit)? = null,
    onCopyNode: (() -> Unit)? = null,
    onToggleVisibility: (() -> Unit)? = null,
    onDeleteNode: (() -> Unit)? = null,
    onOpenGroup: (() -> Unit)? = null,
    onOpenRigging: (() -> Unit)? = null,
    onOpenExport: (() -> Unit)? = null,
    onExitEditMode: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.GLASS,
    modifier: Modifier = Modifier
) {
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(nodeName.orEmpty()) }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!nodeName.isNullOrBlank() && onRenameNode != null) {
            StudioGlassSurface(
                panelStyle = panelStyle,
                shape = RoundedCornerShape(999.dp),
                onClick = {
                    renameDraft = nodeName
                    renameOpen = true
                },
                modifier = Modifier.testTag("modeling_inline_rename_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Rename object", tint = TextSecondary, modifier = Modifier.size(13.dp))
                    Text(
                        text = nodeName,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        StudioGlassSurface(
            panelStyle = panelStyle,
            shape = RoundedCornerShape(14.dp),
            accentBorderColor = KeyframeAmber,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("modeling_bottom_action_strip")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // < Exit Modeling Mode (placed on far left matching reference Screenshot 5)
                Surface(
                    onClick = onExitEditMode,
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.size(width = 44.dp, height = 48.dp).testTag("model_strip_done")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Exit Modeling Mode", tint = TextPrimary, modifier = Modifier.size(22.dp))
                    }
                }
                ModelingStripButton(
                    icon = Icons.Rounded.OpenWith,
                    label = "Move",
                    selected = activeTool == TransformTool.MOVE,
                    onClick = { onSelectTool(TransformTool.MOVE) },
                    testTag = "model_strip_move"
                )
                ModelingStripButton(
                    icon = Icons.AutoMirrored.Rounded.RotateRight,
                    label = "Rotate",
                    selected = activeTool == TransformTool.ROTATE,
                    onClick = { onSelectTool(TransformTool.ROTATE) },
                    testTag = "model_strip_rotate"
                )
                ModelingStripButton(
                    icon = Icons.Rounded.AspectRatio,
                    label = "Scale",
                    selected = activeTool == TransformTool.SCALE,
                    onClick = { onSelectTool(TransformTool.SCALE) },
                    testTag = "model_strip_scale"
                )
                when (selectionMode) {
                    com.example.viewmodel.ViewportSelectionMode.FACE -> {
                        ModelingStripButton(
                            icon = Icons.Rounded.UnfoldMore,
                            label = "Extrude",
                            selected = false,
                            accent = KeyframeAmber,
                            onClick = onExtrude,
                            testTag = "model_strip_extrude"
                        )
                        ModelingStripButton(
                            icon = Icons.Rounded.Layers,
                            label = "Inset",
                            selected = false,
                            onClick = onInset,
                            testTag = "model_strip_inset"
                        )
                        if (onSolidify != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.AutoAwesome,
                                label = "Solidify",
                                selected = false,
                                accent = StudioCyan,
                                onClick = onSolidify,
                                testTag = "model_strip_solidify"
                            )
                        }
                        ModelingStripButton(
                            icon = Icons.Rounded.Grid4x4,
                            label = "Subdiv",
                            selected = false,
                            onClick = onSubdivide,
                            testTag = "model_strip_subdivide"
                        )
                    }
                    com.example.viewmodel.ViewportSelectionMode.EDGE -> {
                        ModelingStripButton(
                            icon = Icons.Rounded.RoundedCorner,
                            label = "Bevel",
                            selected = false,
                            accent = KeyframeAmber,
                            onClick = onBevel,
                            testTag = "model_strip_bevel"
                        )
                        if (onLoopCut != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.Straighten,
                                label = "Loop Cut",
                                selected = false,
                                accent = StudioCyan,
                                onClick = onLoopCut,
                                testTag = "model_strip_loop_cut"
                            )
                        }
                        if (onDissolve != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.RemoveCircleOutline,
                                label = "Dissolve",
                                selected = false,
                                accent = DangerRed,
                                onClick = onDissolve,
                                testTag = "model_strip_dissolve"
                            )
                        }
                    }
                    com.example.viewmodel.ViewportSelectionMode.VERTEX -> {
                        ModelingStripButton(
                            icon = Icons.Rounded.BlurOn,
                            label = "Smooth°",
                            selected = false,
                            accent = StudioCyan,
                            onClick = onOpenSmoothness,
                            testTag = "model_strip_smooth"
                        )
                        if (onLineCut != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.ContentCut,
                                label = "Line Cut",
                                selected = false,
                                accent = KeyframeAmber,
                                onClick = onLineCut,
                                testTag = "model_strip_line_cut"
                            )
                        }
                        if (onDissolve != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.RemoveCircleOutline,
                                label = "Dissolve",
                                selected = false,
                                onClick = onDissolve,
                                testTag = "model_strip_dissolve"
                            )
                        }
                    }
                    com.example.viewmodel.ViewportSelectionMode.OBJECT -> {
                        ModelingStripButton(
                            icon = Icons.Rounded.Flip,
                            label = "Mirror",
                            selected = false,
                            accent = StudioCyan,
                            onClick = onMirrorX,
                            testTag = "model_strip_mirror"
                        )
                        ModelingStripButton(
                            icon = Icons.Rounded.Grid4x4,
                            label = "Subdiv",
                            selected = false,
                            onClick = onSubdivide,
                            testTag = "model_strip_subdivide"
                        )
                        if (onSolidify != null) {
                            ModelingStripButton(
                                icon = Icons.Rounded.Layers,
                                label = "Solidify",
                                selected = false,
                                onClick = onSolidify,
                                testTag = "model_strip_solidify"
                            )
                        }
                    }
                }
                if (onOpenModifiers != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "Modifiers",
                        selected = false,
                        accent = KeyframeAmber,
                        onClick = onOpenModifiers,
                        testTag = "model_strip_modifiers"
                    )
                }
                if (onOpenMaterial != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.Palette,
                        label = "Material",
                        selected = false,
                        accent = StudioCyan,
                        onClick = onOpenMaterial,
                        testTag = "model_strip_material"
                    )
                }
                if (onCopyNode != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.ContentCopy,
                        label = "Copy",
                        selected = false,
                        onClick = onCopyNode,
                        testTag = "model_strip_copy"
                    )
                }
                if (onToggleVisibility != null) {
                    ModelingStripButton(
                        icon = if (nodeVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        label = if (nodeVisible) "Hide" else "Show",
                        selected = !nodeVisible,
                        accent = KeyframeAmber,
                        onClick = onToggleVisibility,
                        testTag = "model_strip_hide"
                    )
                }
                if (onDeleteNode != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Delete",
                        selected = false,
                        accent = DangerRed,
                        onClick = onDeleteNode,
                        testTag = "model_strip_delete"
                    )
                }
                if (onOpenGroup != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.FolderOpen,
                        label = "Group",
                        selected = false,
                        onClick = onOpenGroup,
                        testTag = "model_strip_group"
                    )
                }
                if (onOpenRigging != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.AccessibilityNew,
                        label = "Rigging",
                        selected = false,
                        accent = KeyframeAmber,
                        onClick = onOpenRigging,
                        testTag = "model_strip_rigging"
                    )
                }
                if (onOpenExport != null) {
                    ModelingStripButton(
                        icon = Icons.Rounded.MovieCreation,
                        label = "Export",
                        selected = false,
                        onClick = onOpenExport,
                        testTag = "model_strip_export"
                    )
                }
            }
        }
    }

    if (renameOpen && onRenameNode != null) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            containerColor = SurfaceElevated,
            title = { Text("Rename Object", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Object name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = renameDraft.trim()
                        if (clean.isNotEmpty()) onRenameNode(clean)
                        renameOpen = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun ModelingStripButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color = ElectricIndigo,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent else SurfaceCard,
        border = BorderStroke(1.dp, if (selected) StudioCyan else HairlineBorder),
        modifier = Modifier
            .width(56.dp)
            .height(48.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) TextPrimary else accent.takeIf { accent != ElectricIndigo } ?: TextPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
