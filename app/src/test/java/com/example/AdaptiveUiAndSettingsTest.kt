package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.OrientationPreference
import com.example.data.PanelStyle
import com.example.data.RailStyle
import com.example.data.StudioSettingsRepository
import com.example.data.StudioSettingsState
import com.example.data.UiScalePreset
import com.example.ui.components.AdaptiveViewportLayoutSpec
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveUiAndSettingsTest {

    @Test
    fun studioSettingsDefaultStateMatchesProStudioPerformanceAndImmersiveDefaults() {
        val defaults = StudioSettingsState()
        assertEquals(UiScalePreset.NORMAL, defaults.uiScale)
        assertEquals(0.86f, UiScalePreset.COMPACT.scale, 0.0001f)
        assertEquals(OrientationPreference.AUTO, defaults.orientation)
        assertEquals(RailStyle.ICONS_AND_LABELS, defaults.railStyle)
        assertEquals(PanelStyle.SOLID, defaults.panelStyle)
        assertTrue("Immersive fullscreen status bar hiding must default to true", defaults.hideStatusBar)
    }

    @Test
    fun studioSettingsRepositoryPersistsAndReloadsAllPreferences() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = StudioSettingsRepository(app)

        val custom = StudioSettingsState(
            uiScale = UiScalePreset.COMPACT,
            orientation = OrientationPreference.LANDSCAPE,
            railStyle = RailStyle.BLENDER_SLIM,
            panelStyle = PanelStyle.SOLID,
            hideStatusBar = false
        )
        repo.save(custom)

        val reloaded = StudioSettingsRepository(app).load()
        assertEquals(UiScalePreset.COMPACT, reloaded.uiScale)
        assertEquals(0.86f, reloaded.uiScale.scale, 0.0001f)
        assertEquals(OrientationPreference.LANDSCAPE, reloaded.orientation)
        assertEquals(RailStyle.BLENDER_SLIM, reloaded.railStyle)
        assertEquals(PanelStyle.SOLID, reloaded.panelStyle)
        assertFalse(reloaded.hideStatusBar)

        // Verify ViewModel loads persisted settings immediately on initialization and persists updates
        val vm = StudioAppViewModel(app)
        assertEquals(custom, vm.uiState.value.studioSettings)

        vm.updateStudioSettings {
            it.copy(
                uiScale = UiScalePreset.LARGE,
                orientation = OrientationPreference.PORTRAIT,
                railStyle = RailStyle.ICONS_AND_LABELS,
                panelStyle = PanelStyle.GLASS,
                hideStatusBar = true
            )
        }
        val reloadedAfterVm = StudioSettingsRepository(app).load()
        assertEquals(UiScalePreset.LARGE, reloadedAfterVm.uiScale)
        assertEquals(1.12f, reloadedAfterVm.uiScale.scale, 0.0001f)
        assertEquals(OrientationPreference.PORTRAIT, reloadedAfterVm.orientation)
        assertEquals(RailStyle.ICONS_AND_LABELS, reloadedAfterVm.railStyle)
        assertEquals(PanelStyle.GLASS, reloadedAfterVm.panelStyle)
        assertTrue(reloadedAfterVm.hideStatusBar)
    }

    @Test
    fun userFacingSettingsLabelsContainZeroThirdPartyBrandNames() {
        val forbiddenBrands = listOf("blender", "prisma3d", "pixar")
        val allLabels = buildList {
            UiScalePreset.entries.forEach { add(it.label); add(it.detail) }
            OrientationPreference.entries.forEach { add(it.label); add(it.detail) }
            RailStyle.entries.forEach { add(it.label); add(it.detail) }
            PanelStyle.entries.forEach { add(it.label); add(it.detail) }
        }
        for (text in allLabels) {
            val lower = text.lowercase()
            for (brand in forbiddenBrands) {
                assertFalse(
                    "User-facing setting label '$text' must not contain third-party brand '$brand'",
                    lower.contains(brand)
                )
            }
        }

        val sheetCandidates = listOf(
            File("src/main/java/com/example/ui/screens/StudioSettingsSheet.kt"),
            File("app/src/main/java/com/example/ui/screens/StudioSettingsSheet.kt")
        )
        val sheetFile = sheetCandidates.firstOrNull { it.exists() }
        assertTrue("StudioSettingsSheet.kt must exist for trademark hygiene check", sheetFile != null)
        val sheetLower = sheetFile!!.readText().lowercase()
        for (brand in forbiddenBrands) {
            // Allow only internal enum constant name RailStyle.BLENDER_SLIM; forbid any brand mention in UI text
            val scrubbed = sheetLower.replace("railstyle.blender_slim", "")
            assertFalse(
                "StudioSettingsSheet.kt must not contain user-facing brand '$brand'",
                scrubbed.contains(brand)
            )
        }
    }

    @Test
    fun adaptiveViewportLayoutSpecGuaranteesUnobstructedLiveViewportAcrossModes() {
        // Portrait split (Half height)
        val portraitHalf = AdaptiveViewportLayoutSpec.compute(
            widthDp = 412f,
            heightDp = 915f,
            panelOpen = true,
            compactPortraitPanel = false,
            zenMode = false,
            railStyle = RailStyle.ICONS_AND_LABELS
        )
        assertFalse(portraitHalf.isLandscape)
        assertTrue("Portrait live viewport must remain >= 52%", portraitHalf.viewportFraction >= 0.52f)
        assertEquals(1.0f, portraitHalf.viewportFraction + portraitHalf.panelFraction, 0.001f)
        assertTrue(portraitHalf.showRailLabels)

        // Portrait split (Compact height)
        val portraitCompact = AdaptiveViewportLayoutSpec.compute(
            widthDp = 412f,
            heightDp = 915f,
            panelOpen = true,
            compactPortraitPanel = true,
            zenMode = false,
            railStyle = RailStyle.BLENDER_SLIM
        )
        assertTrue(portraitCompact.viewportFraction > portraitHalf.viewportFraction)
        assertTrue(portraitCompact.viewportFraction >= 0.64f)
        assertEquals(48, portraitCompact.railWidthDp)
        assertFalse(portraitCompact.showRailLabels)

        // Landscape Studio Pro horizontal split
        val landscapeSplit = AdaptiveViewportLayoutSpec.compute(
            widthDp = 915f,
            heightDp = 412f,
            panelOpen = true,
            compactPortraitPanel = false,
            zenMode = false,
            railStyle = RailStyle.ICONS_AND_LABELS
        )
        assertTrue(landscapeSplit.isLandscape)
        assertTrue("Landscape live viewport must remain >= 64%", landscapeSplit.viewportFraction >= 0.64f)
        assertEquals(64, landscapeSplit.railWidthDp)
        assertEquals(1.0f, landscapeSplit.viewportFraction + landscapeSplit.panelFraction, 0.001f)

        // Panel closed -> 100% live viewport
        val closed = AdaptiveViewportLayoutSpec.compute(
            widthDp = 412f,
            heightDp = 915f,
            panelOpen = false,
            compactPortraitPanel = false,
            zenMode = false,
            railStyle = RailStyle.BLENDER_SLIM
        )
        assertEquals(1.0f, closed.viewportFraction, 0.001f)
        assertEquals(0.0f, closed.panelFraction, 0.001f)

        // 1-tap Zen Fullscreen Mode -> 100% unobstructed viewport, zero chrome
        val zen = AdaptiveViewportLayoutSpec.compute(
            widthDp = 915f,
            heightDp = 412f,
            panelOpen = true,
            compactPortraitPanel = false,
            zenMode = true,
            railStyle = RailStyle.ICONS_AND_LABELS
        )
        assertTrue(zen.isZenMode)
        assertFalse(zen.showChrome)
        assertEquals(1.0f, zen.viewportFraction, 0.001f)
        assertEquals(0.0f, zen.panelFraction, 0.001f)
        assertEquals(0, zen.railWidthDp)
    }

    @Test
    fun studioGlassStyleUsesZeroExpensiveBlurModifiers() {
        val candidates = listOf(
            File("src/main/java/com/example/ui/components/StudioGlassStyle.kt"),
            File("app/src/main/java/com/example/ui/components/StudioGlassStyle.kt")
        )
        val glassFile = candidates.firstOrNull { it.exists() }
        assertTrue("StudioGlassStyle.kt must exist for static zero-blur verification", glassFile != null)
        val source = glassFile!!.readText()
        assertFalse(
            "StudioGlassStyle.kt must NEVER call Modifier.blur() to maintain 60 FPS on low-RAM phones",
            source.contains(".blur(")
        )
        assertFalse(
            "StudioGlassStyle.kt must NEVER import androidx.compose.ui.draw.blur",
            source.contains("androidx.compose.ui.draw.blur")
        )
    }
}
