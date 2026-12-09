package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Lag-free Full-Page Studio Workspace Settings view (60 FPS, zero ModalBottomSheet,
 * zero blur, zero nested heavy alpha shadows). Returns cleanly to the live 3D Viewport
 * via the TopAppBar Back button or system Back gesture without dropping scene state.
 */
@Composable
fun StudioSettingsSheet(
    settings: StudioSettingsState,
    onUpdateSettings: ((StudioSettingsState) -> StudioSettingsState) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val topInsetMod = if (settings.hideStatusBar) {
        Modifier.displayCutoutPadding()
    } else {
        Modifier.statusBarsPadding()
    }

    Surface(
        color = CharcoalCanvas,
        modifier = Modifier
            .fillMaxSize()
            .testTag("studio_settings_full_page")
    ) {
        Scaffold(
            containerColor = CharcoalCanvas,
            topBar = {
                Surface(
                    color = PanelNearBlack,
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(topInsetMod)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("studio_settings_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Studio",
                                tint = TextPrimary
                            )
                        }
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    tint = StudioCyan,
                                    modifier = Modifier.size(18.dp)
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
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("studio_settings_close_button")
                        ) {
                            Text(
                                text = "Done",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = StudioCyan
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CharcoalCanvas)
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .navigationBarsPadding()
                        .testTag("studio_settings_sheet"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Notification / Status Bar
                    item(key = "section_status_bar") {
                        SettingsSectionCard(
                            icon = Icons.Rounded.Fullscreen,
                            title = "Notification / Status Bar",
                            subtitle = "Hide top system bar for maximum 3D Viewport height"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SettingsOptionCard(
                                    title = "Hidden (Fullscreen)",
                                    subtitle = "Swipe down to peek",
                                    selected = settings.hideStatusBar,
                                    accentColor = StudioCyan,
                                    onClick = { onUpdateSettings { it.copy(hideStatusBar = true) } },
                                    testTag = "settings_status_bar_hidden",
                                    modifier = Modifier.weight(1f)
                                )
                                SettingsOptionCard(
                                    title = "Visible",
                                    subtitle = "Show clock & battery",
                                    selected = !settings.hideStatusBar,
                                    accentColor = ElectricIndigo,
                                    onClick = { onUpdateSettings { it.copy(hideStatusBar = false) } },
                                    testTag = "settings_status_bar_visible",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // 2. UI Size Preset
                    item(key = "section_ui_scale") {
                        SettingsSectionCard(
                            icon = Icons.Rounded.FormatSize,
                            title = "UI Size & Touch Density",
                            subtitle = "Scale controls to maximize your 3D viewport"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                UiScalePreset.entries.forEach { preset ->
                                    SettingsOptionCard(
                                        title = preset.label,
                                        subtitle = preset.detail,
                                        selected = settings.uiScale == preset,
                                        accentColor = StudioCyan,
                                        onClick = { onUpdateSettings { it.copy(uiScale = preset) } },
                                        testTag = "settings_ui_scale_${preset.name.lowercase()}",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // 3. Screen Orientation
                    item(key = "section_orientation") {
                        SettingsSectionCard(
                            icon = Icons.Rounded.ScreenRotation,
                            title = "Screen Orientation",
                            subtitle = "Switch between Studio Pro Landscape or 1-Hand Portrait"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OrientationPreference.entries.forEach { pref ->
                                    SettingsOptionCard(
                                        title = pref.label,
                                        subtitle = pref.detail,
                                        selected = settings.orientation == pref,
                                        accentColor = ElectricIndigo,
                                        onClick = { onUpdateSettings { it.copy(orientation = pref) } },
                                        testTag = "settings_orientation_${pref.name.lowercase()}",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // 4. Tool Rail Style
                    item(key = "section_rail_style") {
                        SettingsSectionCard(
                            icon = Icons.AutoMirrored.Rounded.ViewSidebar,
                            title = "Left Tool Rail Style",
                            subtitle = "Compact icon-only rail or labeled studio buttons"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RailStyle.entries.forEach { style ->
                                    SettingsOptionCard(
                                        title = style.label,
                                        subtitle = style.detail,
                                        selected = settings.railStyle == style,
                                        accentColor = StudioCyan,
                                        onClick = { onUpdateSettings { it.copy(railStyle = style) } },
                                        testTag = "settings_rail_${style.name.lowercase()}",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // 5. Panel Surface Style
                    item(key = "section_panel_style") {
                        SettingsSectionCard(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Panel Style",
                            subtitle = "High-contrast solid dark or 60 FPS translucent frosted glass"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PanelStyle.entries.forEach { style ->
                                    SettingsOptionCard(
                                        title = style.label,
                                        subtitle = style.detail,
                                        selected = settings.panelStyle == style,
                                        accentColor = ElectricIndigo,
                                        onClick = { onUpdateSettings { it.copy(panelStyle = style) } },
                                        testTag = "settings_panel_${style.name.lowercase()}",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    item(key = "footer_spacer") {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = PanelNearBlack,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
            content()
        }
    }
}

@Composable
private fun SettingsOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) accentColor.copy(alpha = 0.16f) else SurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else HairlineBorder
        ),
        modifier = modifier
            .heightIn(min = 66.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        modifier = Modifier.size(16.dp)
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
