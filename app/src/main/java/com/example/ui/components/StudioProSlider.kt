package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Domain-coded accent palette for universal [StudioProSlider] and [StudioControlCard] sections.
 */
object StudioSliderAccents {
    val TransformCamera = Color(0xFF38BDF8)   // Cyan
    val LightingRig = Color(0xFFF59E0B)       // Amber
    val MaterialVfx = Color(0xFFF472B6)       // Pink
    val WorldLandscape = Color(0xFF34D399)    // Emerald

    val LabelText = Color(0xFFCBD5E1)
    val TrackInactive = Color(0xFF252C3D)
    val ThumbInnerRing = Color(0xFF0F172A)
    val BadgeFill = Color(0xFF0B101B)
    val BadgeBorder = Color(0xFF2A3447)
    val CardFill = Color(0xFF121826)
    val CardBorder = Color(0xFF242D40)
    val CardHeaderText = Color(0xFF94A3B8)
}

/**
 * Pure math helpers for [StudioProSlider] (directly unit-testable).
 */
object StudioProSliderMath {
    fun normalizedFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
        val span = range.endInclusive - range.start
        if (span <= 1e-6f) return 0f
        return ((value - range.start) / span).coerceIn(0f, 1f)
    }

    fun isBipolarRange(range: ClosedFloatingPointRange<Float>): Boolean =
        range.start < 0f && range.endInclusive > 0f

    fun zeroFraction(range: ClosedFloatingPointRange<Float>): Float =
        normalizedFraction(0f, range)

    fun valueFromFraction(
        fraction: Float,
        range: ClosedFloatingPointRange<Float>,
        steps: Int = 0
    ): Float {
        val clamped = fraction.coerceIn(0f, 1f)
        val raw = range.start + clamped * (range.endInclusive - range.start)
        if (steps <= 0) return raw.coerceIn(range.start, range.endInclusive)
        val stepSize = (range.endInclusive - range.start) / (steps + 1).toFloat()
        val snapped = range.start + ((raw - range.start) / stepSize).roundToInt() * stepSize
        return snapped.coerceIn(range.start, range.endInclusive)
    }

    fun resolveResetValue(
        defaultValue: Float?,
        range: ClosedFloatingPointRange<Float>
    ): Float? = defaultValue?.coerceIn(range.start, range.endInclusive)

    fun formatValue(value: Float, unit: String): String = when (unit) {
        "°", "%", "px", "fps", "F" -> "${value.roundToInt()}$unit"
        else -> {
            val formatted = if (abs(value) >= 100f) {
                String.format(Locale.US, "%.0f", value)
            } else if (abs(value) >= 10f) {
                String.format(Locale.US, "%.1f", value)
            } else {
                String.format(Locale.US, "%.2f", value)
            }
            "$formatted$unit"
        }
    }
}

/**
 * Grouped dark studio control container with tracked uppercase header and colored accent dot.
 * Uses pure solid/translucent surfaces without RenderEffect blur for 60 FPS performance.
 */
@Composable
fun StudioControlCard(
    title: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = StudioSliderAccents.CardFill,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioSliderAccents.CardBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = StudioSliderAccents.CardHeaderText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            content()
        }
    }
}

/**
 * Universal 60 FPS Zero-Blur Premium Studio Slider:
 * - Left: Compact label (or optional custom leading slot)
 * - Center: Ultra-slim 4dp Canvas track supporting standard and center-origin bipolar fill,
 *   plus concentric 3-ring Canvas thumb halo (outer 24dp translucent halo, 16dp dark separator ring, 12dp solid core)
 * - Right: Recessed monospace Value Badge Pill; 1-tap resets to [defaultValue] with subtle haptics + undo commit.
 */
@Composable
fun StudioProSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = StudioSliderAccents.TransformCamera,
    unit: String = "",
    valueText: String? = null,
    defaultValue: Float? = null,
    steps: Int = 0,
    enabled: Boolean = true,
    labelWidth: Dp = 74.dp,
    badgeWidth: Dp = 54.dp,
    onValueChangeFinished: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    badgeTestTag: String? = null
) {
    val haptic = LocalHapticFeedback.current
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val fraction = StudioProSliderMath.normalizedFraction(clampedValue, valueRange)
    val isBipolar = StudioProSliderMath.isBipolarRange(valueRange)
    val zeroFrac = if (isBipolar) StudioProSliderMath.zeroFraction(valueRange) else 0f
    val resetTarget = StudioProSliderMath.resolveResetValue(defaultValue, valueRange)
    val isModified = resetTarget != null && abs(clampedValue - resetTarget) > 0.005f

    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)
    val latestEnabled by rememberUpdatedState(enabled)

    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val displayText = valueText ?: StudioProSliderMath.formatValue(clampedValue, unit)
    val effectiveAccent = if (enabled) accentColor else accentColor.copy(alpha = 0.4f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(Modifier.width(8.dp))
        } else if (label.isNotEmpty()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = if (enabled) StudioSliderAccents.LabelText else StudioSliderAccents.LabelText.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(labelWidth)
            )
            Spacer(Modifier.width(6.dp))
        }

        // Custom Canvas Track & Concentric Double-Ring Thumb (Zero-Blur)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
                .semantics { contentDescription = "$label slider: $displayText" }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (!latestEnabled) return@detectTapGestures
                        val pad = 12.dp.toPx()
                        val usable = (trackWidthPx - pad * 2f).coerceAtLeast(1f)
                        val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                        val next = StudioProSliderMath.valueFromFraction(frac, latestRange, latestSteps)
                        latestOnChange(next)
                        latestOnFinished?.invoke()
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (!latestEnabled) return@detectHorizontalDragGestures
                            val pad = 12.dp.toPx()
                            val usable = (trackWidthPx - pad * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                            latestOnChange(StudioProSliderMath.valueFromFraction(frac, latestRange, latestSteps))
                        },
                        onHorizontalDrag = { change, _ ->
                            if (!latestEnabled) return@detectHorizontalDragGestures
                            change.consume()
                            val pad = 12.dp.toPx()
                            val usable = (trackWidthPx - pad * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                            latestOnChange(StudioProSliderMath.valueFromFraction(frac, latestRange, latestSteps))
                        },
                        onDragEnd = {
                            if (latestEnabled) latestOnFinished?.invoke()
                        },
                        onDragCancel = {
                            if (latestEnabled) latestOnFinished?.invoke()
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            ) {
                val pad = 12.dp.toPx()
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
                val centerY = size.height * 0.5f
                val trackH = 4.dp.toPx()
                val trackRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f)

                // Inactive ultra-slim track bar
                drawRoundRect(
                    color = StudioSliderAccents.TrackInactive,
                    topLeft = Offset(pad, centerY - trackH * 0.5f),
                    size = Size(usableW, trackH),
                    cornerRadius = trackRadius
                )

                // Active accent fill (bipolar from 0 or standard from left)
                val thumbX = pad + usableW * fraction
                val fillStartX: Float
                val fillEndX: Float
                if (isBipolar) {
                    val zeroX = pad + usableW * zeroFrac
                    fillStartX = minOf(zeroX, thumbX)
                    fillEndX = maxOf(zeroX, thumbX)
                    // Subtle center-zero origin tick
                    drawCircle(
                        color = StudioSliderAccents.LabelText.copy(alpha = 0.35f),
                        radius = 2.dp.toPx(),
                        center = Offset(zeroX, centerY)
                    )
                } else {
                    fillStartX = pad
                    fillEndX = thumbX
                }
                val activeW = (fillEndX - fillStartX).coerceAtLeast(0f)
                if (activeW > 0.5f) {
                    // Subtle outer track glow (zero-blur translucent stroke)
                    drawRoundRect(
                        color = effectiveAccent.copy(alpha = 0.22f),
                        topLeft = Offset(fillStartX, centerY - trackH * 0.85f),
                        size = Size(activeW, trackH * 1.7f),
                        cornerRadius = CornerRadius(trackH, trackH)
                    )
                    drawRoundRect(
                        color = effectiveAccent,
                        topLeft = Offset(fillStartX, centerY - trackH * 0.5f),
                        size = Size(activeW, trackH),
                        cornerRadius = trackRadius
                    )
                }

                // Double-Ring Colored Thumb (Zero-Blur Concentric Canvas Circles)
                val thumbCenter = Offset(thumbX, centerY)
                // 1. Outer translucent halo (24dp diameter -> 12dp radius)
                drawCircle(
                    color = effectiveAccent.copy(alpha = 0.24f),
                    radius = 12.dp.toPx(),
                    center = thumbCenter
                )
                // 2. Dark inner separator ring (16dp diameter -> 8dp radius)
                drawCircle(
                    color = StudioSliderAccents.ThumbInnerRing,
                    radius = 8.dp.toPx(),
                    center = thumbCenter
                )
                // 3. Crisp solid accent core (12dp diameter -> 6dp radius)
                drawCircle(
                    color = effectiveAccent,
                    radius = 6.dp.toPx(),
                    center = thumbCenter
                )
            }
        }

        Spacer(Modifier.width(6.dp))

        // Right: Recessed Monospace Value Badge Pill (1-Tap Reset to defaultValue)
        val badgeModifier = Modifier
            .widthIn(min = badgeWidth)
            .height(26.dp)
            .let { m -> if (badgeTestTag != null) m.testTag(badgeTestTag) else m }
            .let { m ->
                if (resetTarget != null && enabled) {
                    m.clickable(
                        onClickLabel = "Reset $label to default"
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange(resetTarget)
                        onValueChangeFinished?.invoke()
                    }
                } else {
                    m
                }
            }

        Surface(
            color = StudioSliderAccents.BadgeFill,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(
                width = 1.dp,
                color = if (isModified) effectiveAccent.copy(alpha = 0.65f) else StudioSliderAccents.BadgeBorder
            ),
            modifier = badgeModifier
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = if (isModified) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isModified) effectiveAccent else StudioSliderAccents.LabelText,
                    textAlign = TextAlign.End,
                    maxLines = 1
                )
            }
        }
    }
}
