package com.example

import com.example.engine.gl.ShaderLibrary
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
    fun infiniteGridShaderSupportsOutdoorGround3x3PcfShadowsAndHorizonFog() {
        val fs = ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER
        assertTrue(fs.trimStart().startsWith("#version 300 es"))
        assertTrue(fs.contains("precision highp float;"))

        // 3x3 PCF soft floor shadows
        assertTrue("Ground shader must use 3x3 PCF loop", fs.contains("for (int x = -1; x <= 1; x++)"))
        assertTrue("Ground shader must use 3x3 PCF nested loop", fs.contains("for (int y = -1; y <= 1; y++)"))
        assertTrue("Ground shader must normalize 9 PCF taps", fs.contains("shadow /= 9.0;"))
        assertTrue(fs.contains("uniform sampler2D uShadowMap;"))

        // Outdoor procedural earth/grass ground modes + horizon fog + ACES tone map
        assertTrue(fs.contains("uniform int uGroundMode;"))
        assertTrue(fs.contains("uniform int uShowGridLines;"))
        assertTrue(fs.contains("uniform int uFogEnabled;"))
        assertTrue(fs.contains("uniform vec3 uFogColor;"))
        assertTrue(fs.contains("uniform vec3 uSunColor;"))
        assertTrue(fs.contains("uniform vec3 uShadowLightDir;"))
        assertTrue("Outdoor ground must compute procedural multi-scale noise", fs.contains("valueNoise2D"))
        assertTrue("Outdoor ground must fade distant ground (>18m) into fog", fs.contains("smoothstep(18.0,"))
        assertTrue("Outdoor ground must apply ACES tone map", fs.contains("acesGroundToneMap"))
    }

    @Test
    fun meshFragmentShaderImplementsProCinemaShadingAndMatchesBothVertexShaders() {
        val fs = ShaderLibrary.MESH_FRAGMENT_SHADER
        val vsSingle = ShaderLibrary.MESH_VERTEX_SHADER
        val vsInstanced = ShaderLibrary.INSTANCED_MESH_VERTEX_SHADER

        assertTrue(fs.trimStart().startsWith("#version 300 es"))
        assertTrue(fs.contains("precision highp float;"))

        // 3x3 PCF soft shadows
        assertTrue(fs.contains("for (int x = -1; x <= 1; x++)"))
        assertTrue(fs.contains("for (int y = -1; y <= 1; y++)"))
        assertTrue(fs.contains("shadow /= 9.0;"))

        // Ground Contact AO near Y=0
        assertTrue("Mesh shader must apply ground contact AO near Y=0", fs.contains("smoothstep(0.0, 0.35, max(vWorldPos.y, 0.0))"))
        assertTrue(fs.contains("groundContactAo"))

        // Fast world-space triplanar baked PBR sampling (clean untextured primitives + 1:1 baked PBR realism)
        assertTrue(fs.contains("sampleTriplanarRgb"))
        assertTrue(fs.contains("valueNoise3D"))
        assertTrue(fs.contains("uHasTexture == 1"))

        // Hemisphere fill + Fresnel sunset/moonlight rim + exponential fog + ACES Filmic
        assertTrue(fs.contains("uSkyZenithLinear"))
        assertTrue(fs.contains("uSkyGroundLinear"))
        assertTrue(fs.contains("uRimWarmColor"))
        assertTrue(fs.contains("uRimWarmStrength"))
        assertTrue("Fresnel rim must use pow(1 - NdotV, 3.0)", fs.contains(", 3.0);"))
        assertTrue("Atmospheric fog must use exponential attenuation", fs.contains("1.0 - exp("))
        assertTrue("Mesh shader must implement ACES Filmic tone mapping", fs.contains("acesToneMap"))
        assertTrue(fs.contains("2.51"))
        assertTrue(fs.contains("2.43"))

        // 100% varying match with BOTH single-draw and GPU-instanced vertex shaders
        val requiredVaryings = listOf(
            "vWorldPos",
            "vWorldNormal",
            "vTexCoord",
            "vVertexColor",
            "vLocalHeight",
            "vLightSpacePos"
        )
        for (v in requiredVaryings) {
            assertTrue("MESH_VERTEX_SHADER missing out $v", vsSingle.contains("out ") && vsSingle.contains(v))
            assertTrue("INSTANCED_MESH_VERTEX_SHADER missing out $v", vsInstanced.contains("out ") && vsInstanced.contains(v))
            assertTrue("MESH_FRAGMENT_SHADER missing in $v", fs.contains("in ") && fs.contains(v))
        }
    }

    @Test
    fun postClarityShaderHasAcesFilmicVignetteAndStrictGreenScreenBypass() {
        val postFs = ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER
        assertTrue(postFs.trimStart().startsWith("#version 300 es"))
        assertTrue(postFs.contains("precision highp float;"))

        // Narkowicz ACES Filmic constants + subtle ~12% cinema vignette
        assertTrue(postFs.contains("acesFilmicPost"))
        assertTrue(postFs.contains("2.51 * x + 0.03"))
        assertTrue(postFs.contains("2.43 * x + 0.59"))
        assertTrue(postFs.contains("0.14"))
        assertTrue("Post shader must include subtle ~12% cinema vignette", postFs.contains("* 0.12;"))

        // Strict Green Screen bypass guard
        assertTrue(postFs.contains("uniform int uGreenScreen;"))
        assertTrue(postFs.contains("if (uGreenScreen == 1)"))
        assertTrue("Pure green background must stay untouched #00FF00", postFs.contains("fragColor = vec4(0.0, 1.0, 0.0, outAlpha);"))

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
        assertEquals("Must preserve all 280 dpy commands", 280, DpyApiRegistry.allOps.size)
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
