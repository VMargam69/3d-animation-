package com.example

import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentQualityPreset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 8A Test Suite — Verifies Google Filament 1.82.0 GPU HDRI IBL environment presets,
 * atmospheric fog clearance, SSAO/contact shadow grounding, and skybox management.
 */
class Phase8ALivingEnvironmentShaderTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun testFilamentEnvironmentProvidesProceduralHdriIblAndSkybox() {
        val envSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentEnvironmentManager.kt").readText()
        assertTrue("FilamentEnvironmentManager must prefilter HDRI IBL cubemaps", envSrc.contains("IBLPrefilterContext") || envSrc.contains("IndirectLight"))
        assertTrue("FilamentEnvironmentManager must build Skybox", envSrc.contains("Skybox.Builder()"))
        assertTrue("All 4 HDRI presets must be present", FilamentHdriPreset.entries.size >= 4)
    }

    @Test
    fun testFilamentQualityPresetsConfigureContactShadowsAndSsaoGrounding() {
        val perf = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.PERFORMANCE)
        val bal = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.BALANCED)
        val cinema = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA)

        assertFalse(perf.ssaoEnabled)
        assertFalse(perf.contactShadowsEnabled)
        assertTrue(bal.ssaoEnabled && bal.contactShadowsEnabled)
        assertTrue(cinema.ssaoEnabled && cinema.contactShadowsEnabled)
        assertTrue(cinema.ssaoIntensity >= bal.ssaoIntensity)
    }

    @Test
    fun testFilamentAtmosphericFogClearsForegroundAndCapsOpacity() {
        val controllerSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentEngineController.kt").readText()
        assertTrue("Atmospheric fog must start >= 6m", controllerSrc.contains("distance.coerceIn(6f, 200f)"))
        assertTrue("Atmospheric fog must cap maximumOpacity", controllerSrc.contains("maximumOpacity.coerceIn(0f, 0.85f)"))
        assertTrue("Atmospheric fog must blend with IBL", controllerSrc.contains("fogColorFromIbl = true"))
    }
}
