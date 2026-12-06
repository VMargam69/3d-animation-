package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OrientationPreference
import com.example.data.PanelStyle
import com.example.data.RailStyle
import com.example.data.StudioSettingsState
import com.example.data.UiScalePreset
import com.example.ui.components.GlassFillColor
import com.example.ui.components.SolidDarkFillColor
import com.example.ui.components.StudioGlassSurface
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSettingsSheet(
    settings: StudioSettingsState,
    onUpdateSettings: ((StudioSettingsState) -> StudioSettingsState) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetContainerColor = if (settings.panelStyle == PanelStyle.GLASS) {
        GlassFillColor
    } else {
        SolidDarkFillColor
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = sheetContainerColor,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("studio_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioGlassSurface(
                    panelStyle = settings.panelStyle,
                    shape = RoundedCornerShape(10.dp),
                    accentBorderColor = StudioCyan,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = StudioCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Studio Workspace Settings",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Adaptive Pro Studio layout • Saved automatically offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("studio_settings_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Studio Settings",
                        tint = TextSecondary
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.65f))

            // 1. Notification / Status Bar
            SettingsSectionHeader(
                icon = Icons.Rounded.Fullscreen,
                title = "Notification / Status Bar",
                subtitle = "Hide top system bar for maximum 3D Viewport height"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsOptionCard(
                    title = "Hidden (Fullscreen)",
                    subtitle = "Swipe down to peek",
                    selected = settings.hideStatusBar,
                    panelStyle = settings.panelStyle,
                    accentColor = StudioCyan,
                    onClick = { onUpdateSettings { it.copy(hideStatusBar = true) } },
                    testTag = "settings_status_bar_hidden",
                    modifier = Modifier.weight(1f)
                )
                SettingsOptionCard(
                    title = "Visible",
                    subtitle = "Show clock & battery",
                    selected = !settings.hideStatusBar,
                    panelStyle = settings.panelStyle,
                    accentColor = ElectricIndigo,
                    onClick = { onUpdateSettings { it.copy(hideStatusBar = false) } },
                    testTag = "settings_status_bar_visible",
                    modifier = Modifier.weight(1f)
                )
            }

            // 2. UI Size Preset
            SettingsSectionHeader(
                icon = Icons.Rounded.FormatSize,
                title = "UI Size & Touch Density",
                subtitle = "Scale controls to maximize your 3D viewport"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UiScalePreset.entries.forEach { preset ->
                    SettingsOptionCard(
                        title = preset.label,
                        subtitle = preset.detail,
                        selected = settings.uiScale == preset,
                        panelStyle = settings.panelStyle,
                        accentColor = StudioCyan,
                        onClick = { onUpdateSettings { it.copy(uiScale = preset) } },
                        testTag = "settings_ui_scale_${preset.name.lowercase()}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. Screen Orientation
            SettingsSectionHeader(
                icon = Icons.Rounded.ScreenRotation,
                title = "Screen Orientation",
                subtitle = "Switch between Studio Pro Landscape or 1-Hand Portrait"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrientationPreference.entries.forEach { pref ->
                    SettingsOptionCard(
                        title = pref.label,
                        subtitle = pref.detail,
                        selected = settings.orientation == pref,
                        panelStyle = settings.panelStyle,
                        accentColor = ElectricIndigo,
                        onClick = { onUpdateSettings { it.copy(orientation = pref) } },
                        testTag = "settings_orientation_${pref.name.lowercase()}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 4. Tool Rail Style
            SettingsSectionHeader(
                icon = Icons.AutoMirrored.Rounded.ViewSidebar,
                title = "Left Tool Rail Style",
                subtitle = "Compact icon-only rail or labeled studio buttons"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RailStyle.entries.forEach { style ->
                    SettingsOptionCard(
                        title = style.label,
                        subtitle = style.detail,
                        selected = settings.railStyle == style,
                        panelStyle = settings.panelStyle,
                        accentColor = StudioCyan,
                        onClick = { onUpdateSettings { it.copy(railStyle = style) } },
                        testTag = "settings_rail_${style.name.lowercase()}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 5. Panel Surface Style
            SettingsSectionHeader(
                icon = Icons.Rounded.AutoAwesome,
                title = "Panel Style",
                subtitle = "High-contrast solid dark or 60 FPS translucent frosted glass"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PanelStyle.entries.forEach { style ->
                    SettingsOptionCard(
                        title = style.label,
                        subtitle = style.detail,
                        selected = settings.panelStyle == style,
                        panelStyle = settings.panelStyle,
                        accentColor = ElectricIndigo,
                        onClick = { onUpdateSettings { it.copy(panelStyle = style) } },
                        testTag = "settings_panel_${style.name.lowercase()}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = StudioCyan,
            modifier = Modifier.size(18.dp)
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun SettingsOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    panelStyle: PanelStyle,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(12.dp),
        accentBorderColor = if (selected) accentColor else null,
        borderWidth = if (selected) 1.5.dp else 1.dp,
        fillOverride = if (selected) accentColor.copy(alpha = 0.20f) else null,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 60.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
