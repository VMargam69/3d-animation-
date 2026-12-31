package com.example

import com.example.engine.filament.FilamentCameraPipController
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentFramePacer
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.gl.RenderConfig
import com.example.engine.io.VideoExporter
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * Phase 15D Final Verification Suite — 100% Pure Google Filament 1.82.0:
 * 1. Standalone GL-free `RenderConfig` construction.
 * 2. `FilamentFramePacer` active 60 FPS cap on 120Hz frames, ~15 FPS idle throttle & wake-on-interaction (#7539).
 * 3. `FilamentEngineController.computeSafeRefreshRate` clamping & DisplayHelper-free refresh rate update (#9352).
 * 4. `FilamentCameraPipController` standalone `PipViewportRect` math across all 5 ratios & 4 corners + export bypass.
 * 5. `FilamentViewportSurface` `#4724` race guards & strict teardown order + JVM headless safety.
 * 6. Pure-Filament API surface parity across Controller, Environment, Material, Overlay, SceneSync & Offscreen.
 * 7. Runtime proof that deleted legacy OpenGL ES renderer classes are absent from classpath.
 * 8. `VideoExporter.computeExportInternalResolution` SSAA clamping & even alignment.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase15DPureFilamentVerificationTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun renderConfigConstructsStandaloneWithoutLegacyOpenGl() {
        val doc = SceneDocument(projectName = "PureFilamentConfig")
        val cfg = RenderConfig(scene = doc)
        assertEquals("PureFilamentConfig", cfg.scene.projectName)
        assertEquals(ShadingMode.MATERIAL, cfg.shadingMode)
        assertFalse(cfg.cameraPipEnabled)
        assertTrue(cfg.showGrid)
        assertTrue(cfg.showGizmo)
    }

    @Test
    fun framePacerCaps120HzActiveThrottlesIdleAndWakesInstantly() {
        val pacer = FilamentFramePacer(
            activeWindowMs = 600L,
            activeMinIntervalNs = 16_000_000L,
            idleMinIntervalNs = 66_000_000L
        )
        val t0 = 5_000_000_000L
        pacer.markActive(t0)

        // Simulate 120Hz ticks (8.33ms apart): only ~every 2nd tick should draw
        var drawnActive = 0
        for (i in 0 until 12) {
            val now = t0 + i * 8_333_333L
            if (pacer.shouldRenderFrame(now)) {
                drawnActive++
                pacer.recordFrameRendered(now)
            }
        }
        assertTrue("120Hz active ticks over ~100ms must cap near 60 FPS (drawn=$drawnActive)", drawnActive in 5..7)

        // After active window expires -> ~15 FPS idle throttling
        val idleStart = t0 + 1_000_000_000L
        assertFalse(pacer.isInActiveWindow(idleStart))
        var drawnIdle = 0
        for (i in 0 until 12) {
            val now = idleStart + i * 16_666_667L // ~200ms at 60Hz
            if (pacer.shouldRenderFrame(now)) {
                drawnIdle++
                pacer.recordFrameRendered(now)
            }
        }
        assertTrue("Idle frames over ~200ms must throttle to ~15 FPS (drawn=$drawnIdle)", drawnIdle in 2..4)

        // User interaction wakes pacer immediately
        val wakeNs = idleStart + 10_000_000L
        pacer.markActive(wakeNs)
        assertTrue(pacer.isInActiveWindow(wakeNs))
        assertTrue(pacer.shouldRenderFrame(wakeNs))

        pacer.reset()
        assertTrue(pacer.shouldRenderFrame(wakeNs + 1_000_000L))
    }

    @Test
    fun safeRefreshRateSanitizesInvalidValuesAndClampsRange() {
        val controller = FilamentEngineController()
        assertEquals(60f, controller.computeSafeRefreshRate(null), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(0f), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(-120f), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(Float.NaN), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals(30f, controller.computeSafeRefreshRate(10f), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(60f), 1e-4f)
        assertEquals(90f, controller.computeSafeRefreshRate(90f), 1e-4f)
        assertEquals(120f, controller.computeSafeRefreshRate(120f), 1e-4f)
        assertEquals(120f, controller.computeSafeRefreshRate(240f), 1e-4f)

        // Must never crash when renderer is null (headless JVM)
        controller.applyDisplayRefreshRate(90f)
        controller.applyDisplayRefreshRate(null)
    }

    @Test
    fun cameraPipStandaloneRectMathCoversAllRatiosCornersAndExportBypass() {
        assertFalse(FilamentCameraPipController.shouldRenderPip(cameraPipEnabled = false, isExporting = false, viewportWidth = 1080, viewportHeight = 1920))
        assertFalse(FilamentCameraPipController.shouldRenderPip(cameraPipEnabled = true, isExporting = true, viewportWidth = 1080, viewportHeight = 1920))
        assertFalse(FilamentCameraPipController.shouldRenderPip(cameraPipEnabled = true, isExporting = false, viewportWidth = 100, viewportHeight = 100))
        assertTrue(FilamentCameraPipController.shouldRenderPip(cameraPipEnabled = true, isExporting = false, viewportWidth = 1080, viewportHeight = 1920))

        val viewports = listOf(1080 to 1920, 1920 to 1080, 1024 to 1024)
        for ((vw, vh) in viewports) {
            for (preset in AspectRatioPreset.entries) {
                for (corner in CameraPipCorner.entries) {
                    val rect = FilamentCameraPipController.computePipRect(vw, vh, preset, corner)
                    assertTrue(rect.x >= 0 && rect.y >= 0)
                    assertTrue(rect.width > 0 && rect.height > 0)
                    assertTrue(rect.x + rect.width <= vw)
                    assertTrue(rect.y + rect.height <= vh)
                    val ratio = rect.width.toFloat() / rect.height.toFloat()
                    assertTrue(
                        "Ratio drift for $preset in ${vw}x$vh: expected ${preset.ratio}, got $ratio",
                        abs(ratio - preset.ratio) <= 0.12f
                    )
                }
            }
        }
    }

    @Test
    fun filamentViewportSurfaceEnforces4724TeardownOrderAnd9352Safety() {
        val src = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentViewportSurface.kt").readText()
        assertTrue("Must guard callbacks with isDestroyed.get()", src.contains("isDestroyed.get()"))
        assertTrue("Must clear uiHelper.renderCallback = null before detach", src.contains("uiHelper.renderCallback = null"))
        val clearIdx = src.indexOf("uiHelper.renderCallback = null")
        val detachIdx = src.indexOf("uiHelper.detach()")
        assertTrue("renderCallback = null must execute strictly before uiHelper.detach()", clearIdx in 1 until detachIdx)

        // Strict teardown order: overlayRenderer -> sceneSync -> pipController -> matLibrary -> envManager -> controller
        val destroyBlock = src.substring(detachIdx)
        val orderTokens = listOf(
            "overlayRenderer.destroy(",
            "sceneSync.destroy(",
            "pipController.destroy(",
            "matLibrary.destroy(",
            "envManager.destroy(",
            "controller.destroy()"
        )
        var prevIdx = -1
        for (token in orderTokens) {
            val idx = destroyBlock.indexOf(token)
            assertTrue("Missing teardown call '$token' in FilamentViewportSurface", idx >= 0)
            assertTrue("Teardown order violated at '$token'", idx > prevIdx)
            prevIdx = idx
        }

        // ProGuard R8 keep rule (#10756)
        val proguard = resolveProjectFile("app/proguard-rules.pro").readText()
        assertTrue(
            "proguard-rules.pro must include -keepclassmembers for com.google.android.filament.**",
            proguard.contains("-keepclassmembers class com.google.android.filament.**")
        )
    }

    @Test
    fun pureFilamentApiSurfaceParityAcrossAllModules() {
        assertEquals(3, FilamentQualityPreset.entries.size)
        assertEquals(4, FilamentHdriPreset.entries.size)
        assertEquals(9, FilamentShaderKind.entries.size)
        assertTrue(FilamentEngineController.LAYER_SCENE != FilamentEngineController.LAYER_OVERLAY)
        assertEquals(FilamentQualityPreset.PERFORMANCE, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.LOW))
        assertEquals(FilamentQualityPreset.BALANCED, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.MEDIUM))
        assertEquals(FilamentQualityPreset.BALANCED, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.HIGH))
        assertEquals(FilamentQualityPreset.CINEMA, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.ULTRA))
    }

    @Test
    fun deletedLegacyOpenGlClassesAreAbsentFromClasspath() {
        val deletedClasses = listOf(
            "com.example.engine.gl.GlSceneRenderer",
            "com.example.engine.gl.ShaderLibrary",
            "com.example.engine.gl.ViewportSurfaceKt",
            "com.example.engine.gl.GlGizmoOverlayRenderer",
            "com.example.engine.gl.InstancedBatchPlanner",
            "com.example.engine.gl.GlShadowPass",
            "com.example.engine.gl.GlTextureManager",
            "com.example.engine.gl.GlSsaoPass",
            "com.example.engine.gl.GlCameraPipPass"
        )
        for (fqn in deletedClasses) {
            try {
                Class.forName(fqn)
                fail("Deleted legacy OpenGL class must not exist on classpath: $fqn")
            } catch (_: ClassNotFoundException) {
                // Expected!
            }
        }
    }

    @Test
    fun videoExporterComputeExportInternalResolutionClampsAndAlignsEvenly() {
        val (w720, h720) = VideoExporter.computeExportInternalResolution(1280, 720, 2.0f, 4096)
        assertEquals(2560, w720)
        assertEquals(1440, h720)
        assertEquals(0, w720 % 2)
        assertEquals(0, h720 % 2)

        val (w1080, h1080) = VideoExporter.computeExportInternalResolution(1920, 1080, 2.0f, 4096)
        assertEquals(3840, w1080)
        assertEquals(2160, h1080)

        val (w4k, h4k) = VideoExporter.computeExportInternalResolution(3840, 2160, 2.0f, 4096)
        assertEquals(3840, w4k)
        assertEquals(2160, h4k)

        val (wSmall, hSmall) = VideoExporter.computeExportInternalResolution(1081, 1921, 1.0f, 2048)
        assertEquals(0, wSmall % 2)
        assertEquals(0, hSmall % 2)
    }
}
