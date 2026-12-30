package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.model.SculptBrush
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val SculptCoral = Color(0xFFFB7185)

/**
 * Compact, zero-blur dark translucent Floating Sculpt Dock for direct touch 3D sculpting.
 * Uses the studio's custom [StudioProSlider] (0 raw Material3 Slider, 0 RenderEffect blur)
 * with all interactive controls enforcing >= 48.dp touch targets.
 */
@Composable
fun FloatingSculptDock(
    activeBrush: SculptBrush,
    radius: Float,
    strength: Float,
    subtract: Boolean,
    mirrorX: Boolean,
    mirrorY: Boolean,
    mirrorZ: Boolean,
    vertexCount: Int,
    onSelectBrush: (SculptBrush) -> Unit,
    onRadiusChange: (Float) -> Unit,
    onStrengthChange: (Float) -> Unit,
    onToggleSubtract: (Boolean) -> Unit,
    onToggleSymmetry: (x: Boolean, y: Boolean, z: Boolean) -> Unit,
    onSubdivide: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = if (subtract) SculptCoral else StudioCyan

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = PanelNearBlack.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .testTag("floating_sculpt_dock")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Header: Title + Vertex count + Add/Sub polarity + Subdivide + Done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = "Sculpt Mode active",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.padding(end = 2.dp)) {
                    Text(
                        text = "Sculpt • ${activeBrush.label}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${vertexCount}v • 1-finger sculpt, 2-finger orbit",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(4.dp))

                SculptPillButton(
                    label = if (subtract) "− Sub" else "+ Add",
                    active = true,
                    activeColor = accentColor,
                    onClick = { onToggleSubtract(!subtract) },
                    testTag = "sculpt_polarity_toggle"
                )
                SculptPillButton(
                    label = "X",
                    active = mirrorX,
                    activeColor = Color(0xFFFF6B76),
                    onClick = { onToggleSymmetry(!mirrorX, mirrorY, mirrorZ) },
                    testTag = "sculpt_sym_x"
                )
                SculptPillButton(
                    label = "Y",
                    active = mirrorY,
                    activeColor = Color(0xFF4ADE80),
                    onClick = { onToggleSymmetry(mirrorX, !mirrorY, mirrorZ) },
                    testTag = "sculpt_sym_y"
                )
                SculptPillButton(
                    label = "Z",
                    active = mirrorZ,
                    activeColor = Color(0xFF60A5FA),
                    onClick = { onToggleSymmetry(mirrorX, mirrorY, !mirrorZ) },
                    testTag = "sculpt_sym_z"
                )
                Surface(
                    onClick = onSubdivide,
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1A2233),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sculpt_subdivide_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GridOn,
                            contentDescription = "Subdivide mesh for sculpting",
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Subdiv",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    onClick = onClose,
                    shape = RoundedCornerShape(10.dp),
                    color = accentColor.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.72f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sculpt_done_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Exit Sculpt Mode",
                            tint = accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Done",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 8-Brush horizontal chip bar (>= 48.dp touch height)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SculptBrush.entries.forEach { brush ->
                    val selected = brush == activeBrush
                    Surface(
                        onClick = { onSelectBrush(brush) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) accentColor.copy(alpha = 0.24f) else Color(0xFF151C2B),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) accentColor else HairlineBorder
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 56.dp)
                            .testTag("sculpt_brush_${brush.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = brush.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) accentColor else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Radius & Strength zero-blur StudioProSliders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioProSlider(
                    label = "Radius",
                    value = radius,
                    valueRange = 0.05f..2.0f,
                    defaultValue = 0.35f,
                    accentColor = accentColor,
                    labelWidth = 48.dp,
                    badgeWidth = 44.dp,
                    onValueChange = onRadiusChange,
                    badgeTestTag = "sculpt_radius_badge",
                    modifier = Modifier.weight(1f)
                )
                StudioProSlider(
                    label = "Str",
                    value = strength,
                    valueRange = 0.05f..1.0f,
                    defaultValue = 0.40f,
                    accentColor = accentColor,
                    labelWidth = 28.dp,
                    badgeWidth = 44.dp,
                    onValueChange = onStrengthChange,
                    badgeTestTag = "sculpt_strength_badge",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SculptPillButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) activeColor.copy(alpha = 0.22f) else Color(0xFF151C2B),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) activeColor.copy(alpha = 0.85f) else HairlineBorder
        ),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (active) activeColor else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
