package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BlurOn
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val AxisRed = Color(0xFFEF4444)
private val AxisGreen = Color(0xFF22C55E)
private val AxisBlue = Color(0xFF3B82F6)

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
    modifier: Modifier = Modifier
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
        TransformTool.MOVE -> "m"
        TransformTool.ROTATE -> "°"
        TransformTool.SCALE -> "×"
        TransformTool.SELECT -> ""
    }
    val toolPrefix = when (tool) {
        TransformTool.MOVE -> "Move"
        TransformTool.ROTATE -> "Rot"
        TransformTool.SCALE -> "Scale"
        TransformTool.SELECT -> ""
    }
    val toolIcon = when (tool) {
        TransformTool.MOVE -> Icons.Rounded.OpenWith
        TransformTool.ROTATE -> Icons.AutoMirrored.Rounded.RotateRight
        TransformTool.SCALE -> Icons.Rounded.AspectRatio
        TransformTool.SELECT -> Icons.Rounded.OpenWith
    }
    val toolTint = when (tool) {
        TransformTool.MOVE -> StudioCyan
        TransformTool.ROTATE -> KeyframeAmber
        TransformTool.SCALE -> ElectricIndigo
        TransformTool.SELECT -> TextMuted
    }

    fun formatVal(v: Float): String = when (tool) {
        TransformTool.ROTATE -> String.format(Locale.US, "%.1f°", v)
        TransformTool.SCALE -> String.format(Locale.US, "%.2f×", v)
        else -> String.format(Locale.US, "%.2fm", v)
    }

    Surface(
        color = PanelNearBlack.copy(alpha = 0.88f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f)),
        shadowElevation = 4.dp,
        modifier = modifier.testTag("floating_xyz_coordinate_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(start = 3.dp, end = 2.dp)
            ) {
                Icon(
                    imageVector = toolIcon,
                    contentDescription = toolPrefix,
                    tint = toolTint,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = toolPrefix,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    ),
                    color = TextSecondary
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(HairlineBorder)
            )
            AxisValueChip(
                axis = "X",
                valueText = formatVal(activeVec.x),
                accent = AxisRed,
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
        AlertDialog(
            onDismissRequest = { editingAxis = null },
            containerColor = SurfaceElevated,
            title = { Text(labelTitle, color = TextPrimary, style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = draftValue,
                    onValueChange = { draftValue = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Value$unitSuffix") },
                    modifier = Modifier.fillMaxWidth().testTag("xyz_numeric_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = draftValue.trim().toFloatOrNull()
                        if (parsed != null) {
                            val clamped = if (tool == TransformTool.SCALE) parsed.coerceIn(0.05f, 20f) else parsed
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
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.48f)),
        modifier = Modifier.height(30.dp).testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = axis,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = TextPrimary,
                maxLines = 1,
                softWrap = false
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
    modifier: Modifier = Modifier
) {
    Surface(
        color = PanelNearBlack.copy(alpha = 0.94f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder),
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("0°", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                Slider(
                    value = smoothnessAngle.coerceIn(0f, 100f),
                    onValueChange = onChangeSmoothness,
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f).testTag("inline_smoothness_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = StudioCyan,
                        activeTrackColor = ElectricIndigo,
                        inactiveTrackColor = SurfaceElevated
                    )
                )
                Text("100°", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
            }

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
                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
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
    modifier: Modifier = Modifier
) {
    var activeSubControl by remember { mutableStateOf("TIME") } // TIME, ANGLE, PRESET
    val currentHour = remember(config.sunElevationDeg, config.preset) {
        SkyEnvironmentManager.estimateTimeOfDayHour(config)
    }

    Surface(
        color = PanelNearBlack.copy(alpha = 0.94f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder),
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
                            Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                        }
                    }
                }
            }

            when (activeSubControl) {
                "TIME" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("0h", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                        Slider(
                            value = currentHour.coerceIn(0f, 24f),
                            onValueChange = onUpdateTimeOfDay,
                            valueRange = 0f..24f,
                            modifier = Modifier.weight(1f).testTag("inline_sky_time_slider"),
                            colors = SliderDefaults.colors(thumbColor = KeyframeAmber, activeTrackColor = KeyframeAmber)
                        )
                        Text("24h", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                    }
                }
                "ANGLE" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("0°", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                        Slider(
                            value = ((config.sunAzimuthDeg % 360f) + 360f) % 360f,
                            onValueChange = { onUpdateConfig(config.copy(sunAzimuthDeg = it)) },
                            valueRange = 0f..360f,
                            modifier = Modifier.weight(1f).testTag("inline_sky_angle_slider"),
                            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = ElectricIndigo)
                        )
                        Text("360°", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                    }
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
    onOpenMaterial: (() -> Unit)? = null,
    onCopyNode: (() -> Unit)? = null,
    onToggleVisibility: (() -> Unit)? = null,
    onDeleteNode: (() -> Unit)? = null,
    onOpenGroup: (() -> Unit)? = null,
    onOpenRigging: (() -> Unit)? = null,
    onOpenExport: (() -> Unit)? = null,
    onExitEditMode: () -> Unit,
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
            Surface(
                onClick = {
                    renameDraft = nodeName
                    renameOpen = true
                },
                color = PanelNearBlack.copy(alpha = 0.88f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, HairlineBorder),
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

        Surface(
            color = PanelNearBlack.copy(alpha = 0.96f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, KeyframeAmber.copy(alpha = 0.55f)),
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
                ModelingStripButton(
                    icon = Icons.Rounded.BlurOn,
                    label = "Smooth",
                    selected = false,
                    accent = StudioCyan,
                    onClick = onOpenSmoothness,
                    testTag = "model_strip_smooth"
                )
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
                ModelingStripButton(
                    icon = Icons.Rounded.RoundedCorner,
                    label = "Bevel",
                    selected = false,
                    onClick = onBevel,
                    testTag = "model_strip_bevel"
                )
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
                softWrap = false
            )
        }
    }
}
