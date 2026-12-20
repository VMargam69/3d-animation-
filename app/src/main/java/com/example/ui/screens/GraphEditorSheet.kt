package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.animation.CubicBezierLutEvaluator
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeEasingPreset
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Interactive Cubic Bezier Animation Graph / F-Curve Editor.
 *
 * - Uses zero software blur modifiers and StudioProSlider exclusively for all numeric controls.
 * - Curve grid, Bezier path, tangent handles, and gradient fill are cached in `Modifier.drawWithCache`.
 * - Draggable P1 (out) and P2 (in) handles with StudioProSlider precision controls.
 */
@Composable
fun GraphEditorSheet(
    keyframe: Keyframe,
    onDismiss: () -> Unit,
    onApplyCurve: (
        preset: KeyframeEasingPreset,
        outX: Float,
        outY: Float,
        inX: Float,
        inY: Float
    ) -> Unit
) {
    var activePreset by remember(keyframe.id) { mutableStateOf(keyframe.resolvedEasingPreset()) }
    var outX by remember(keyframe.id) { mutableFloatStateOf(keyframe.outX.coerceIn(0f, 1f)) }
    var outY by remember(keyframe.id) { mutableFloatStateOf(keyframe.outY.coerceIn(-0.4f, 1.4f)) }
    var inX by remember(keyframe.id) { mutableFloatStateOf(keyframe.inX.coerceIn(0f, 1f)) }
    var inY by remember(keyframe.id) { mutableFloatStateOf(keyframe.inY.coerceIn(-0.4f, 1.4f)) }
    var activeHandle by remember { mutableIntStateOf(0) } // 0=none, 1=P1(out), 2=P2(in)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .testTag("graph_editor_sheet"),
            shape = RoundedCornerShape(18.dp),
            color = SurfaceElevated,
            border = BorderStroke(1.dp, HairlineBorder),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ElectricIndigo.copy(alpha = 0.22f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoGraph,
                                contentDescription = "F-Curve Graph Editor",
                                tint = StudioCyan,
                                modifier = Modifier.padding(7.dp).size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "F-Curve Graph Editor",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Text(
                                text = "Frame ${keyframe.frame} • ${activePreset.label}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = TextMuted
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val def = KeyframeEasingPreset.EASE_IN_OUT
                                activePreset = def
                                outX = def.outX
                                outY = def.outY
                                inX = def.inX
                                inY = def.inY
                            },
                            modifier = Modifier.testTag("graph_editor_reset_button")
                        ) {
                            Icon(
                                Icons.Rounded.RestartAlt,
                                contentDescription = "Reset curve",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("graph_editor_close_button")
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Close graph editor",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Preset Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyframeEasingPreset.entries.forEach { preset ->
                        val selected = activePreset == preset
                        Surface(
                            onClick = {
                                activePreset = preset
                                if (preset != KeyframeEasingPreset.CUSTOM) {
                                    outX = preset.outX
                                    outY = preset.outY
                                    inX = preset.inX
                                    inY = preset.inY
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ElectricIndigo else SurfaceCard,
                            border = BorderStroke(1.dp, if (selected) StudioCyan else HairlineBorder),
                            modifier = Modifier.testTag("graph_preset_${preset.name.lowercase()}")
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (selected) TextPrimary else TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Interactive Bezier Curve Canvas (drawWithCache — zero per-frame allocations)
                val gridMinor = HairlineBorder.copy(alpha = 0.45f)
                val gridMajor = HairlineBorder.copy(alpha = 0.85f)
                val diagColor = TextMuted.copy(alpha = 0.35f)
                val curveStart = StudioCyan
                val curveEnd = ElectricIndigo
                val handleOutColor = StudioCyan
                val handleInColor = KeyframeAmber
                val handleBg = CharcoalCanvas
                val plotBg = CharcoalCanvas

                val showHandles = activePreset != KeyframeEasingPreset.STEP &&
                    activePreset != KeyframeEasingPreset.BOUNCE

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(plotBg)
                        .testTag("graph_editor_canvas")
                        .pointerInput(showHandles) {
                            if (!showHandles) return@pointerInput
                            detectDragGestures(
                                onDragStart = { startPos ->
                                    val padX = size.width * 0.12f
                                    val padY = size.height * 0.18f
                                    val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                                    val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                                    val p1 = Offset(padX + outX * plotW, padY + (1f - outY) * plotH)
                                    val p2 = Offset(padX + inX * plotW, padY + (1f - inY) * plotH)
                                    val d1 = hypot(startPos.x - p1.x, startPos.y - p1.y)
                                    val d2 = hypot(startPos.x - p2.x, startPos.y - p2.y)
                                    activeHandle = when {
                                        d1 <= d2 && d1 < 72f -> 1
                                        d2 < 72f -> 2
                                        else -> 0
                                    }
                                },
                                onDragEnd = { activeHandle = 0 },
                                onDragCancel = { activeHandle = 0 },
                                onDrag = { change, _ ->
                                    if (activeHandle == 0) return@detectDragGestures
                                    change.consume()
                                    val padX = size.width * 0.12f
                                    val padY = size.height * 0.18f
                                    val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                                    val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                                    val nx = ((change.position.x - padX) / plotW).coerceIn(0f, 1f)
                                    val ny = (1f - (change.position.y - padY) / plotH).coerceIn(-0.4f, 1.4f)
                                    activePreset = KeyframeEasingPreset.CUSTOM
                                    if (activeHandle == 1) {
                                        outX = nx
                                        outY = ny
                                    } else {
                                        inX = nx
                                        inY = ny
                                    }
                                }
                            )
                        }
                        .drawWithCache {
                            val padX = size.width * 0.12f
                            val padY = size.height * 0.18f
                            val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val plotH = (size.height - padY * 2f).coerceAtLeast(1f)

                            fun toScreen(nx: Float, ny: Float): Offset =
                                Offset(padX + nx * plotW, padY + (1f - ny) * plotH)

                            val p0 = toScreen(0f, 0f)
                            val p3 = toScreen(1f, 1f)
                            val p1 = toScreen(outX, outY)
                            val p2 = toScreen(inX, inY)

                            val curvePath = Path()
                            val fillPath = Path()
                            val steps = 64
                            for (i in 0..steps) {
                                val u = i.toFloat() / steps.toFloat()
                                val yVal = CubicBezierLutEvaluator.evaluate(u, activePreset, outX, outY, inX, inY)
                                val pt = toScreen(u, yVal)
                                if (i == 0) {
                                    curvePath.moveTo(pt.x, pt.y)
                                    fillPath.moveTo(pt.x, p0.y)
                                    fillPath.lineTo(pt.x, pt.y)
                                } else {
                                    curvePath.lineTo(pt.x, pt.y)
                                    fillPath.lineTo(pt.x, pt.y)
                                }
                            }
                            fillPath.lineTo(p3.x, p0.y)
                            fillPath.close()

                            val curveBrush = Brush.horizontalGradient(
                                colors = listOf(curveStart, curveEnd),
                                startX = p0.x,
                                endX = p3.x
                            )
                            val fillBrush = Brush.verticalGradient(
                                colors = listOf(curveStart.copy(alpha = 0.20f), Color.Transparent),
                                startY = padY,
                                endY = padY + plotH
                            )
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                            val tangentDash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))

                            onDrawBehind {
                                // Grid lines
                                for (g in 0..4) {
                                    val frac = g / 4f
                                    val isBorder = g == 0 || g == 4
                                    val c = if (isBorder) gridMajor else gridMinor
                                    val stroke = if (isBorder) 1.5f else 1f
                                    val gx = padX + frac * plotW
                                    val gy = padY + frac * plotH
                                    drawLine(c, Offset(gx, padY), Offset(gx, padY + plotH), strokeWidth = stroke)
                                    drawLine(c, Offset(padX, gy), Offset(padX + plotW, gy), strokeWidth = stroke)
                                }
                                // Linear diagonal reference
                                drawLine(diagColor, p0, p3, strokeWidth = 1.5f, pathEffect = dashEffect)
                                // Shaded area under curve
                                drawPath(fillPath, brush = fillBrush)
                                // Evaluated curve
                                drawPath(
                                    curvePath,
                                    brush = curveBrush,
                                    style = Stroke(width = 4f, cap = StrokeCap.Round)
                                )
                                // Tangent handles
                                if (showHandles) {
                                    drawLine(handleOutColor.copy(alpha = 0.7f), p0, p1, strokeWidth = 2f, pathEffect = tangentDash)
                                    drawLine(handleInColor.copy(alpha = 0.7f), p3, p2, strokeWidth = 2f, pathEffect = tangentDash)
                                    drawCircle(handleBg, radius = 11f, center = p1)
                                    drawCircle(handleOutColor, radius = 8f, center = p1)
                                    drawCircle(handleBg, radius = 11f, center = p2)
                                    drawCircle(handleInColor, radius = 8f, center = p2)
                                }
                                // Anchor endpoints
                                drawCircle(TextPrimary, radius = 5.5f, center = p0)
                                drawCircle(TextPrimary, radius = 5.5f, center = p3)
                            }
                        }
                )

                // Readout row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "P1 Out (${fmt2(outX)}, ${fmt2(outY)})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = StudioCyan
                    )
                    Text(
                        text = "P2 In (${fmt2(inX)}, ${fmt2(inY)})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = KeyframeAmber
                    )
                }

                // StudioProSlider Fine-Tune Controls
                if (showHandles) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                StudioProSlider(
                                    label = "Out X",
                                    value = outX,
                                    valueRange = 0f..1f,
                                    defaultValue = KeyframeEasingPreset.EASE_IN_OUT.outX,
                                    onValueChange = {
                                        activePreset = KeyframeEasingPreset.CUSTOM
                                        outX = it
                                    },
                                    valueText = fmt2(outX)
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                StudioProSlider(
                                    label = "Out Y",
                                    value = outY,
                                    valueRange = -0.4f..1.4f,
                                    defaultValue = KeyframeEasingPreset.EASE_IN_OUT.outY,
                                    onValueChange = {
                                        activePreset = KeyframeEasingPreset.CUSTOM
                                        outY = it
                                    },
                                    valueText = fmt2(outY)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                StudioProSlider(
                                    label = "In X",
                                    value = inX,
                                    valueRange = 0f..1f,
                                    defaultValue = KeyframeEasingPreset.EASE_IN_OUT.inX,
                                    onValueChange = {
                                        activePreset = KeyframeEasingPreset.CUSTOM
                                        inX = it
                                    },
                                    valueText = fmt2(inX)
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                StudioProSlider(
                                    label = "In Y",
                                    value = inY,
                                    valueRange = -0.4f..1.4f,
                                    defaultValue = KeyframeEasingPreset.EASE_IN_OUT.inY,
                                    onValueChange = {
                                        activePreset = KeyframeEasingPreset.CUSTOM
                                        inY = it
                                    },
                                    valueText = fmt2(inY)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = if (activePreset == KeyframeEasingPreset.STEP) {
                            "Step holds value flat until the next keyframe."
                        } else {
                            "Bounce uses a deterministic physical bounce curve."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                HorizontalDivider(color = HairlineBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                    Spacer(Modifier.size(8.dp))
                    Button(
                        onClick = {
                            onApplyCurve(activePreset, outX, outY, inX, inY)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("graph_editor_apply_button")
                    ) {
                        Text("Apply Curve", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }
    }
}

private fun fmt2(v: Float): String {
    val scaled = (v * 100f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = kotlin.math.abs(scaled)
    val whole = absVal / 100
    val frac = absVal % 100
    return if (frac < 10) "$sign$whole.0$frac" else "$sign$whole.$frac"
}
