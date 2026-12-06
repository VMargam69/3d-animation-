package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.PanelStyle
import com.example.data.RailStyle

val GlassFillColor = Color(0xD60B101B)
val SolidDarkFillColor = Color(0xFA0E1320)

fun studioSurfaceFillColor(panelStyle: PanelStyle): Color =
    if (panelStyle == PanelStyle.GLASS) GlassFillColor else SolidDarkFillColor

// Hoisted static brushes & borders so recompositions incur zero per-frame Brush/BorderStroke allocations
private val GlassDefaultBorderBrush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = 0.22f),
        Color.White.copy(alpha = 0.05f)
    )
)
private val SolidDefaultBorderBrush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = 0.14f),
        Color.White.copy(alpha = 0.06f)
    )
)
private val GlassDefaultBorder1dp = BorderStroke(1.dp, GlassDefaultBorderBrush)
private val SolidDefaultBorder1dp = BorderStroke(1.dp, SolidDefaultBorderBrush)
private val GlassSheenColors = listOf(
    Color.White.copy(alpha = 0.09f),
    Color.Transparent
)
private val SheetTopShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/**
 * Pure, unit-testable layout specification guaranteeing an unobstructed live 3D viewport
 * across Portrait vertical split, Landscape Studio Pro horizontal split, and 1-tap Zen mode.
 */
data class AdaptiveViewportLayoutSpec(
    val isLandscape: Boolean,
    val isZenMode: Boolean,
    val isPanelOpen: Boolean,
    val viewportFraction: Float,
    val panelFraction: Float,
    val railWidthDp: Int,
    val showRailLabels: Boolean,
    val showChrome: Boolean
) {
    companion object {
        fun compute(
            widthDp: Float,
            heightDp: Float,
            panelOpen: Boolean,
            compactPortraitPanel: Boolean = false,
            zenMode: Boolean = false,
            railStyle: RailStyle = RailStyle.ICONS_AND_LABELS
        ): AdaptiveViewportLayoutSpec {
            val isLandscape = widthDp >= heightDp
            val railWidthDp = when (railStyle) {
                RailStyle.BLENDER_SLIM -> 48
                RailStyle.ICONS_AND_LABELS -> if (isLandscape) 64 else 56
            }
            val showRailLabels = railStyle == RailStyle.ICONS_AND_LABELS

            if (zenMode) {
                return AdaptiveViewportLayoutSpec(
                    isLandscape = isLandscape,
                    isZenMode = true,
                    isPanelOpen = false,
                    viewportFraction = 1.0f,
                    panelFraction = 0.0f,
                    railWidthDp = 0,
                    showRailLabels = false,
                    showChrome = false
                )
            }

            if (!panelOpen) {
                return AdaptiveViewportLayoutSpec(
                    isLandscape = isLandscape,
                    isZenMode = false,
                    isPanelOpen = false,
                    viewportFraction = 1.0f,
                    panelFraction = 0.0f,
                    railWidthDp = railWidthDp,
                    showRailLabels = showRailLabels,
                    showChrome = true
                )
            }

            return if (isLandscape) {
                AdaptiveViewportLayoutSpec(
                    isLandscape = true,
                    isZenMode = false,
                    isPanelOpen = true,
                    viewportFraction = 0.68f,
                    panelFraction = 0.32f,
                    railWidthDp = railWidthDp,
                    showRailLabels = showRailLabels,
                    showChrome = true
                )
            } else {
                val viewportFrac = if (compactPortraitPanel) 0.64f else 0.56f
                AdaptiveViewportLayoutSpec(
                    isLandscape = false,
                    isZenMode = false,
                    isPanelOpen = true,
                    viewportFraction = viewportFrac,
                    panelFraction = 1.0f - viewportFrac,
                    railWidthDp = railWidthDp,
                    showRailLabels = showRailLabels,
                    showChrome = true
                )
            }
        }
    }
}

/**
 * Zero-overhead 60 FPS studio panel surface supporting Solid Dark and Frosted Glass themes.
 * Uses cached BorderStroke / Brush instances, clips before drawing to prevent corner seams,
 * and draws the top 35% specular sheen directly in the draw phase without offscreen render passes.
 */
@Composable
fun StudioGlassSurface(
    panelStyle: PanelStyle = PanelStyle.SOLID,
    shape: Shape = RoundedCornerShape(14.dp),
    accentBorderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    showBorder: Boolean = true,
    fillOverride: Color? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isGlass = panelStyle == PanelStyle.GLASS
    val baseFill = fillOverride ?: if (isGlass) GlassFillColor else SolidDarkFillColor
    val borderStroke = remember(isGlass, accentBorderColor, borderWidth, showBorder) {
        if (!showBorder || borderWidth <= 0.dp) {
            null
        } else {
            when {
                accentBorderColor != null -> BorderStroke(
                    borderWidth,
                    Brush.linearGradient(
                        listOf(
                            accentBorderColor.copy(alpha = 0.90f),
                            accentBorderColor.copy(alpha = 0.42f)
                        )
                    )
                )
                borderWidth == 1.dp -> if (isGlass) GlassDefaultBorder1dp else SolidDefaultBorder1dp
                else -> BorderStroke(
                    borderWidth,
                    if (isGlass) GlassDefaultBorderBrush else SolidDefaultBorderBrush
                )
            }
        }
    }

    val glassContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .clip(shape)
                .drawBehind {
                    drawRect(color = baseFill)
                    if (isGlass && size.height > 1f) {
                        val sheenHeight = size.height * 0.35f
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = GlassSheenColors,
                                startY = 0f,
                                endY = sheenHeight
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenHeight)
                        )
                    }
                },
            content = content
        )
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = Color.Transparent,
            border = borderStroke,
            modifier = modifier,
            content = glassContent
        )
    } else {
        Surface(
            shape = shape,
            color = Color.Transparent,
            border = borderStroke,
            modifier = modifier,
            content = glassContent
        )
    }
}

/**
 * Cohesive modal sheet container that applies Solid Dark or Zero-Blur Frosted Glass
 * with optional top drag pill cleanly across every studio tool sheet.
 */
@Composable
fun StudioGlassSheetContainer(
    panelStyle: PanelStyle,
    showDragHandle: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = SheetTopShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showDragHandle) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                }
            }
            Box(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}
