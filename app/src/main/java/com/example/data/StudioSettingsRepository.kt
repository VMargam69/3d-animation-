package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable

enum class UiScalePreset(
    val label: String,
    val detail: String,
    val scale: Float
) {
    COMPACT("Compact 86%", "86% • Max Viewport", 0.86f),
    NORMAL("Normal 100%", "100% • Balanced", 1.0f),
    LARGE("Large 112%", "112% • Easy Touch", 1.12f)
}

enum class OrientationPreference(
    val label: String,
    val detail: String
) {
    AUTO("Auto", "Follow device rotation"),
    LANDSCAPE("Landscape (Studio Pro)", "Wide side-by-side split"),
    PORTRAIT("Portrait", "1-hand vertical split")
}

enum class RailStyle(
    val label: String,
    val detail: String
) {
    BLENDER_SLIM("Slim Icons", "48dp crisp icons only"),
    ICONS_AND_LABELS("Icons + Labels", "Labeled studio rail")
}

enum class PanelStyle(
    val label: String,
    val detail: String
) {
    SOLID("Solid Dark", "High-contrast opaque"),
    GLASS("Frosted Glass", "Zero-lag 60 FPS translucent")
}

@Immutable
data class StudioSettingsState(
    val uiScale: UiScalePreset = UiScalePreset.NORMAL,
    val orientation: OrientationPreference = OrientationPreference.AUTO,
    val railStyle: RailStyle = RailStyle.ICONS_AND_LABELS,
    val panelStyle: PanelStyle = PanelStyle.SOLID,
    val hideStatusBar: Boolean = true
)

class StudioSettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun load(): StudioSettingsState {
        val scale = parseEnum(
            prefs.getString(KEY_UI_SCALE, null),
            UiScalePreset.NORMAL
        )
        val orientation = parseEnum(
            prefs.getString(KEY_ORIENTATION, null),
            OrientationPreference.AUTO
        )
        val railStyle = parseEnum(
            prefs.getString(KEY_RAIL_STYLE, null),
            RailStyle.ICONS_AND_LABELS
        )
        val panelStyle = parseEnum(
            prefs.getString(KEY_PANEL_STYLE, null),
            PanelStyle.SOLID
        )
        val hideStatusBar = prefs.getBoolean(KEY_HIDE_STATUS_BAR, true)
        return StudioSettingsState(
            uiScale = scale,
            orientation = orientation,
            railStyle = railStyle,
            panelStyle = panelStyle,
            hideStatusBar = hideStatusBar
        )
    }

    fun save(settings: StudioSettingsState) {
        prefs.edit()
            .putString(KEY_UI_SCALE, settings.uiScale.name)
            .putString(KEY_ORIENTATION, settings.orientation.name)
            .putString(KEY_RAIL_STYLE, settings.railStyle.name)
            .putString(KEY_PANEL_STYLE, settings.panelStyle.name)
            .putBoolean(KEY_HIDE_STATUS_BAR, settings.hideStatusBar)
            .apply()
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        const val PREFS_NAME = "draftrig_studio_settings"
        private const val KEY_UI_SCALE = "ui_scale"
        private const val KEY_ORIENTATION = "orientation"
        private const val KEY_RAIL_STYLE = "rail_style"
        private const val KEY_PANEL_STYLE = "panel_style"
        private const val KEY_HIDE_STATUS_BAR = "hide_status_bar"
    }
}
