package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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

/**
 * Pure, unit-testable layout specification guaranteeing an unobstructed live 3D viewport
 * across Portrait vertical split, Landscape Blender Pro horizontal split, and 1-tap Zen mode.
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
 * Zero-overhead 60 FPS frosted glass container for DraftRig 3D studio panels.
 * Achieves translucent glass depth via dark tinted fill, top 35% specular highlight sheen,
 * and crisp diagonal rim border without any expensive offscreen render passes.
 */
@Composable
fun StudioGlassSurface(
    panelStyle: PanelStyle = PanelStyle.GLASS,
    shape: Shape = RoundedCornerShape(14.dp),
    accentBorderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    fillOverride: Color? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isGlass = panelStyle == PanelStyle.GLASS
    val baseFill = fillOverride ?: if (isGlass) GlassFillColor else SolidDarkFillColor
    val borderBrush = when {
        accentBorderColor != null -> Brush.linearGradient(
            listOf(
                accentBorderColor.copy(alpha = 0.90f),
                accentBorderColor.copy(alpha = 0.42f)
            )
        )
        isGlass -> Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.05f)
            )
        )
        else -> Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.06f)
            )
        )
    }

    val glassContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier.drawBehind {
                drawRect(color = baseFill)
                if (isGlass && size.height > 1f) {
                    val sheenHeight = size.height * 0.35f
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.09f),
                                Color.Transparent
                            ),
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
            border = BorderStroke(borderWidth, borderBrush),
            modifier = modifier,
            content = glassContent
        )
    } else {
        Surface(
            shape = shape,
            color = Color.Transparent,
            border = BorderStroke(borderWidth, borderBrush),
            modifier = modifier,
            content = glassContent
        )
    }
}
