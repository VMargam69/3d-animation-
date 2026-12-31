package com.example

import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentFramePacer
import com.example.engine.filament.FilamentQualityPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies Google Filament 1.82.0 AgX tone mapping configuration across all 3 quality presets
 * and verifies `FilamentFramePacer` idle-gap throttling + wake-on-interaction pacing.
 */
class AgxColorBalanceTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun verifyAgxToneMapperEnabledAcrossAllQualityPresets() {
        val perf = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.PERFORMANCE)
        val bal = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.BALANCED)
        val cinema = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA)

        assertTrue("PERFORMANCE must use AgX tone mapper", perf.useAgxToneMapper)
        assertTrue("BALANCED must use AgX tone mapper", bal.useAgxToneMapper)
        assertTrue("CINEMA must use AgX tone mapper", cinema.useAgxToneMapper)

        assertFalse("PERFORMANCE keeps neutral AgX look", perf.agxPunchyLook)
        assertFalse("BALANCED keeps neutral AgX look", bal.agxPunchyLook)
        assertTrue("CINEMA enables Punchy AgX look", cinema.agxPunchyLook)

        val controllerSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentEngineController.kt").readText()
        assertTrue("FilamentEngineController must configure AgxToneMapper", controllerSrc.contains("AgxToneMapper"))
        assertTrue("CINEMA must select AgxToneMapper.AgxLook.PUNCHY", controllerSrc.contains("AgxToneMapper.AgxLook.PUNCHY"))
    }

    @Test
    fun verifySampleFpsResetsOnIdleGapAndFramePacerThrottles() {
        val viewportSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentViewportSurface.kt").readText()
        assertTrue("FilamentViewportSurface must use FilamentFramePacer", viewportSrc.contains("FilamentFramePacer"))
        assertTrue("FilamentViewportSurface must gate frame pacing inside Choreographer loop", viewportSrc.contains("framePacer.shouldRenderFrame"))

        val pacer = FilamentFramePacer(
            activeWindowMs = 600L,
            activeMinIntervalNs = 16_000_000L,
            idleMinIntervalNs = 66_000_000L
        )
        val t0 = 1_000_000_000L
        pacer.markActive(t0)
        assertTrue("First active frame must render", pacer.shouldRenderFrame(t0))
        pacer.recordFrameRendered(t0)
        assertFalse("8ms later must be capped during active 60 FPS window", pacer.shouldRenderFrame(t0 + 8_000_000L))
        assertTrue("17ms later must render during active 60 FPS window", pacer.shouldRenderFrame(t0 + 17_000_000L))

        val idleTime = t0 + 900_000_000L
        assertFalse("After active window expires, pacer enters idle state", pacer.isInActiveWindow(idleTime))
        pacer.recordFrameRendered(idleTime)
        assertFalse("Idle frame 30ms later must be skipped (~15 FPS thermal guard)", pacer.shouldRenderFrame(idleTime + 30_000_000L))
        assertTrue("Idle frame 70ms later must render", pacer.shouldRenderFrame(idleTime + 70_000_000L))

        val wakeTime = idleTime + 20_000_000L
        pacer.markActive(wakeTime)
        assertEquals(true, pacer.isInActiveWindow(wakeTime))
        assertTrue("User interaction wakes pacer immediately", pacer.shouldRenderFrame(wakeTime))
    }
}
