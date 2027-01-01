package com.example

import com.example.engine.filament.FilamentBackendChoice
import com.example.engine.filament.FilamentCameraPipController
import com.example.engine.filament.FilamentCrashDiagnostics
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentFramePacer
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.filament.FilamentOverlayRenderer
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentSceneSync
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.filament.FilamentViewportPreferences
import com.example.engine.filament.attachPendingSurfaceIfReady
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
import org.robolectric.RuntimeEnvironment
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

    @Test
    fun phase15d1_tangentQuaternionDirectBufferNeverZeroBytes() {
        val vCount = 24 // standard Cube
        val normals = FloatArray(vCount * 3) { i -> if (i % 3 == 1) 1f else 0f }

        // Simulate Filament JNI SurfaceOrientation.getQuatsAsFloat writing raw native bytes
        // WITHOUT advancing Java ByteBuffer.position() (the exact Phase 15D Frame-1 crash).
        val nativeBuf = FilamentSceneSync.prepareDirectTangentQuatBuffer(
            vCount = vCount,
            fallbackNormals = normals,
            fillNative = { qBuf ->
                qBuf.putFloat(0, 0f)
                qBuf.putFloat(4, 0f)
                qBuf.putFloat(8, 0f)
                qBuf.putFloat(12, 1f)
                // Deliberately keep qBuf.position() == 0!
                assertEquals(0, qBuf.position())
            }
        )
        assertEquals(0, nativeBuf.position())
        assertEquals(vCount * 16, nativeBuf.remaining())
        assertTrue(nativeBuf.isDirect)
        assertEquals(1f, nativeBuf.getFloat(12), 1e-6f)

        // Simulate SurfaceOrientation failure -> clean fallback buffer of exact vCount * 16 bytes
        val fallbackBuf = FilamentSceneSync.prepareDirectTangentQuatBuffer(
            vCount = vCount,
            fallbackNormals = normals,
            fillNative = { throw IllegalStateException("Degenerate mesh") }
        )
        assertEquals(0, fallbackBuf.position())
        assertEquals(vCount * 16, fallbackBuf.remaining())
        assertTrue(fallbackBuf.isDirect)
    }

    @Test
    fun phase15d1_pendingSurfaceAttachesOnceEngineInitializes() {
        val attached = mutableListOf<String>()

        // 1. Surface arrives BEFORE controller.initialize() finishes -> must NOT attach yet
        val earlyResult = attachPendingSurfaceIfReady(
            pendingSurface = "surface_1",
            isInitialized = false,
            isValidSurface = { true },
            attach = { attached.add(it) }
        )
        assertFalse(earlyResult)
        assertTrue(attached.isEmpty())

        // 2. Invalid surface after init -> must NOT attach
        val invalidResult = attachPendingSurfaceIfReady(
            pendingSurface = "stale_surface",
            isInitialized = true,
            isValidSurface = { false },
            attach = { attached.add(it) }
        )
        assertFalse(invalidResult)
        assertTrue(attached.isEmpty())

        // 3. Immediately after controller.initialize() returns true -> waiting surface attaches
        val initResult = attachPendingSurfaceIfReady(
            pendingSurface = "surface_1",
            isInitialized = true,
            isValidSurface = { true },
            attach = { attached.add(it) }
        )
        assertTrue(initResult)
        assertEquals(listOf("surface_1"), attached)

        // Verify source keeps pendingSurfaceRef + doFrame try/catch + updated Home subtitle
        val vpSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentViewportSurface.kt").readText()
        assertTrue(vpSrc.contains("pendingSurfaceRef"))
        assertTrue(vpSrc.contains("Log.e(\"FilamentViewport\", \"doFrame error\", t)"))

        val hubSrc = resolveProjectFile("app/src/main/java/com/example/ui/screens/ProjectsHubScreen.kt").readText()
        assertFalse(hubSrc.contains("Offline OpenGL ES 3.0"))
        assertTrue(hubSrc.contains("Offline Google Filament PBR"))
    }

    @Test
    fun phase15d1_overlayImmutablePerFrameDirectBuffersHaveExactRemainingBytes() {
        val drawVerts = 12
        val positions = FloatArray(drawVerts * 3) { it.toFloat() }
        val colors = ByteArray(drawVerts * 4) { (it and 0xFF).toByte() }

        val posBuf1 = FilamentOverlayRenderer.createImmutablePositionBuffer(positions, drawVerts)
        val colBuf1 = FilamentOverlayRenderer.createImmutableColorBuffer(colors, drawVerts)

        assertTrue(posBuf1.isDirect)
        assertTrue(colBuf1.isDirect)
        assertEquals(0, posBuf1.position())
        assertEquals(0, colBuf1.position())
        assertEquals(drawVerts * 12, posBuf1.remaining())
        assertEquals(drawVerts * 4, colBuf1.remaining())

        // Next frame creates DISTINCT immutable snapshots so Filament's async backend thread is safe
        positions[0] = 999f
        colors[0] = 0x7F.toByte()
        val posBuf2 = FilamentOverlayRenderer.createImmutablePositionBuffer(positions, drawVerts)
        val colBuf2 = FilamentOverlayRenderer.createImmutableColorBuffer(colors, drawVerts)

        assertTrue(posBuf1 !== posBuf2)
        assertTrue(colBuf1 !== colBuf2)
        assertEquals(0f, posBuf1.getFloat(0), 1e-6f)
        assertEquals(999f, posBuf2.getFloat(0), 1e-6f)
        assertEquals(0.toByte(), colBuf1.get(0))
        assertEquals(0x7F.toByte(), colBuf2.get(0))
    }

    @Test
    fun phase15d2_safeStartupDefaultsToOpenGlAndPerformance() {
        assertEquals(FilamentBackendChoice.OPENGL, FilamentEngineController.selectSafeStartupBackend())
        assertEquals(FilamentQualityPreset.PERFORMANCE, FilamentViewportPreferences.qualityPreset.value)
        // Verify GPU-aware backend selector remains intact for existing tests
        assertEquals(
            FilamentBackendChoice.VULKAN,
            FilamentEngineController.selectBackend(rendererString = "Adreno (TM) 740", sdkInt = 34)
        )
    }

    @Test
    fun phase15d2_crashDiagnosticsBreadcrumbLifecycleAndShaderCircuitBreaker() {
        val ctx = RuntimeEnvironment.getApplication()
        FilamentCrashDiagnostics.clearCrashReport(ctx)
        FilamentCrashDiagnostics.safeShaderFlagFile(ctx).delete()
        assertEquals(null, FilamentCrashDiagnostics.readLastCrashReport(ctx))
        assertFalse(FilamentCrashDiagnostics.shouldUseSafeUbershaderOnly(ctx))

        // 1. Aborted session before FRAME1_RENDER_OK -> returns formatted diagnostic report
        FilamentCrashDiagnostics.beginViewportSession(ctx, "abi=arm64-v8a sdk=34 hw=test model=Pixel")
        FilamentCrashDiagnostics.markStep(ctx, "ENGINE_INIT_START")
        val crashReport = FilamentCrashDiagnostics.readLastCrashReport(ctx)
        assertTrue("Expected non-null crash report before FRAME1_RENDER_OK", crashReport != null)
        assertTrue(crashReport!!.contains("ENGINE_INIT_START"))
        assertFalse(FilamentCrashDiagnostics.recordShaderCompileCrashIfNeeded(ctx))

        // 2. Reaching FRAME1_RENDER_OK cleanly clears the crash condition
        FilamentCrashDiagnostics.markStep(ctx, "FRAME1_RENDER_OK")
        FilamentCrashDiagnostics.markCleanDispose(ctx)
        assertEquals(null, FilamentCrashDiagnostics.readLastCrashReport(ctx))

        // 3. Aborting inside SHADER_COMPILE_START(...) triggers safe Ubershader circuit breaker
        FilamentCrashDiagnostics.beginViewportSession(ctx, "abi=arm64-v8a sdk=34 hw=test model=Pixel")
        FilamentCrashDiagnostics.markStep(ctx, "FRAME1_RENDER_OK")
        FilamentCrashDiagnostics.markStep(ctx, "SHADER_COMPILE_START(pbr_lit_pro)")
        assertTrue(FilamentCrashDiagnostics.recordShaderCompileCrashIfNeeded(ctx))
        assertTrue(FilamentCrashDiagnostics.shouldUseSafeUbershaderOnly(ctx))
        val shaderReport = FilamentCrashDiagnostics.readLastCrashReport(ctx)
        assertTrue("Expected non-null report on interrupted shader compile", shaderReport != null)
        assertTrue(shaderReport!!.contains("Ubershader circuit breaker"))

        // Clean up temp test files
        FilamentCrashDiagnostics.clearCrashReport(ctx)
        FilamentCrashDiagnostics.safeShaderFlagFile(ctx).delete()
    }

    @Test
    fun phase15d2_environmentDefaultsToShOnlyWithoutGpuCubemapPrefilter() {
        val envSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentEnvironmentManager.kt").readText()
        assertTrue(
            "ensureEnvironment must default enableGpuCubemapPrefilter = false",
            envSrc.contains("enableGpuCubemapPrefilter: Boolean = false")
        )
        assertTrue(
            "IBLPrefilterContext cleanup must flushAndWait before destroying GPU resources",
            envSrc.contains("engine.flushAndWait()")
        )
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertTrue(
            "MaterialBuilder must disable spirv-opt Optimization.NONE on mobile",
            matSrc.contains("MaterialBuilder.Optimization.NONE")
        )
        assertTrue(
            "Ubershader unlit fallback must guard metallicFactor/roughnessFactor behind !key.unlit",
            matSrc.contains("if (!key.unlit)")
        )
        val syncCodeOnly = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentSceneSync.kt")
            .readLines()
            .filterNot { line ->
                val t = line.trim()
                t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
            }
            .joinToString("\n")
        assertFalse(
            "FilamentSceneSync must not call native SurfaceOrientation.Builder() on Frame 1",
            syncCodeOnly.contains("SurfaceOrientation.Builder()")
        )
    }
}
