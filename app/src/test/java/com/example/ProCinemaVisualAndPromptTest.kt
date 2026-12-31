package com.example

import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DraftRigScriptTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProCinemaVisualAndPromptTest {

    @Test
    fun filamentInfiniteGridShaderAndQualityPresetsConfigured() {
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.INFINITE_GRID))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.PBR_LIT_PRO))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.SUBSURFACE_SKIN))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.CLOTH_SHEEN))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.GLASS_REFRACTIVE))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.TOON_CEL))
        assertTrue(FilamentEngineController.buildQualityConfig(FilamentQualityPreset.BALANCED).ssaoEnabled)
        assertTrue(FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA).agxPunchyLook)
    }

    @Test
    fun filamentAgxToneMappingAndGreenScreenBypass() {
        val cinema = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA)
        assertTrue(cinema.useAgxToneMapper)
        assertTrue(cinema.agxPunchyLook)

        // Verify SkyEnvironmentManager green-screen evaluation disables fog, horizon hills & studio grid
        val greenLit = SkyEnvironmentManager.evaluateLighting(
            SkyEnvironmentConfig(
                preset = SkyEnvironmentPreset.VILLAGE_SUNSET,
                fogEnabled = true,
                fogOpacity = 0.45f,
                greenScreenEnabled = true
            )
        )
        assertFalse("Green screen must disable atmospheric fog", greenLit.fogEnabled)
        assertFalse("Green screen must disable horizon hills", greenLit.showHorizonHills)
        assertFalse("Green screen must disable studio grid", greenLit.showStudioGrid)
        assertEquals(0.0f, greenLit.skyClearColorLinear[0], 1e-5f)
        assertEquals(1.0f, greenLit.skyClearColorLinear[1], 1e-5f)
        assertEquals(0.0f, greenLit.skyClearColorLinear[2], 1e-5f)

        // Verify Blender-grade VILLAGE_SUNSET IBL chroma neutralizer keeps white albedo neutral
        val sunsetLit = SkyEnvironmentManager.evaluateLighting(
            SkyEnvironmentManager.presetConfig(SkyEnvironmentPreset.VILLAGE_SUNSET)
        )
        val shRatioBR = sunsetLit.shIrradianceBands3[2] / sunsetLit.shIrradianceBands3[0]
        assertTrue(
            "VILLAGE_SUNSET SH band-0 blue-to-red ratio must be >= 0.35 (was $shRatioBR)",
            shRatioBR >= 0.35f
        )
        assertTrue(
            "VILLAGE_SUNSET sunColorLinear blue must be >= red * 0.42",
            sunsetLit.sunColorLinear[2] >= sunsetLit.sunColorLinear[0] * 0.42f - 1e-5f
        )
        assertEquals(42f, sunsetLit.fogDistance, 1e-4f)
        assertEquals(0.16f, sunsetLit.fogOpacity, 1e-4f)
    }

    @Test
    fun acesFilmicCurveIsMonotonicAndBoundedForHdrInputs() {
        fun aces(x: Float): Float {
            val num = x * (2.51f * x + 0.03f)
            val den = x * (2.43f * x + 0.59f) + 0.14f
            return (num / den).coerceIn(0f, 1f)
        }
        val samples = floatArrayOf(0.0f, 0.05f, 0.18f, 0.5f, 1.0f, 2.5f, 6.0f, 20.0f)
        var prev = -1f
        for (x in samples) {
            val y = aces(x)
            assertTrue("ACES($x) must be finite and in [0,1]", y.isFinite() && y in 0f..1f)
            assertTrue("ACES must be non-decreasing at $x", y >= prev)
            prev = y
        }
        assertEquals(0.0f, aces(0.0f), 1e-5f)
        assertTrue("ACES(1.0) should smoothly compress highlights below 0.9", aces(1.0f) in 0.75f..0.88f)
    }

    @Test
    fun dynamicAiStoryPromptIncludesKeywordSpatialAndBlueprintRulesWith108Sync() {
        assertEquals("Must preserve all 285 dpy commands", 285, DpyApiRegistry.allOps.size)
        assertEquals("4-way sync with DraftRigScriptEngine must remain exact", DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        assertEquals(prompt, DraftRigScriptTemplates.AI_PROMPT_HELPER)

        // Rule 5: Explicit keyword arguments mandatory
        assertTrue(prompt.contains("5. ALWAYS pass explicit keyword arguments for positions and sizes"))
        assertTrue(prompt.contains("dpy.add_house(name='Hut', x=-5.0, z=-4.0)"))
        assertTrue(prompt.contains("NEVER rely on positional numbers for x/y/z"))

        // 3D Spatial & No-Overlap Director Rules
        assertTrue(prompt.contains("3D SPATIAL & NO-OVERLAP DIRECTOR RULES:"))
        assertTrue(prompt.contains("Y = 0 is ground"))
        assertTrue(prompt.contains("3.0m horizontal spacing"))
        assertTrue(prompt.contains("Clear camera sightlines"))
        assertTrue(prompt.contains("camera_look_at"))
        assertTrue(prompt.contains("add_road"))
        assertTrue(prompt.contains("add_grass_patch"))
        assertTrue(prompt.contains("add_light"))

        // 5-Step Agent Pipeline
        assertTrue(prompt.contains("5-STEP AGENT PIPELINE"))
        assertTrue(prompt.contains("1. Stage -> 2. Block -> 3. Detail -> 4. Animate -> 5. Audit"))
        assertTrue(prompt.contains("setup_stage"))
        assertTrue(prompt.contains("prepare_game_ready"))
        assertTrue(prompt.contains("animate_prop_loop"))
        assertTrue(prompt.contains("audit_scene(ground_tol=0.05, max_lights=8)"))
    }
}
