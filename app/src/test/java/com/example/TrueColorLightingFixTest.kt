package com.example

import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ScriptCommand
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrueColorLightingFixTest {

    private fun cmd(op: String, configure: JSONObject.() -> Unit = {}): ScriptCommand {
        val json = JSONObject().put("op", op)
        json.configure()
        return ScriptCommand(op, json)
    }

    @Test
    fun clearSceneAloneRetainsSingleFallbackKeyLight() {
        val result = DraftRigScriptEngine.applyCommands(
            SceneDocument(),
            listOf(cmd("clear_scene"))
        )
        assertTrue("Expected clear_scene success, got error: ${result.error}", result.ok)
        val lights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("clear_scene alone must keep 1 fallback Key Light", 1, lights.size)
        assertEquals("Key Light", lights.first().name)
        assertEquals(LightType.DIRECTIONAL, lights.first().light?.lightType)
        assertEquals(1.6f, lights.first().light?.intensity ?: 0f, 0.001f)
    }

    @Test
    fun clearSceneFollowedBySingleAddLightRemovesAutoKeyLight() {
        val result = DraftRigScriptEngine.applyCommands(
            SceneDocument(),
            listOf(
                cmd("clear_scene"),
                cmd("add_light") {
                    put("name", "NightMoon")
                    put("kind", "DIRECTIONAL")
                    put("intensity", 0.8)
                    put("color", "#A5C8FF")
                }
            )
        )
        assertTrue("Expected script success, got error: ${result.error}", result.ok)
        val lights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("Auto Key Light must be removed when script adds its own light", 1, lights.size)
        assertEquals("NightMoon", lights.first().name)
        assertEquals(LightType.DIRECTIONAL, lights.first().light?.lightType)
        assertEquals(0.8f, lights.first().light?.intensity ?: 0f, 0.001f)
    }

    @Test
    fun clearSceneFollowedByThreeAddLightsHasNoGhostKeyLight() {
        val result = DraftRigScriptEngine.applyCommands(
            SceneDocument(),
            listOf(
                cmd("clear_scene"),
                cmd("add_light") {
                    put("name", "Moon_Key")
                    put("kind", "DIRECTIONAL")
                    put("intensity", 0.7)
                },
                cmd("add_light") {
                    put("name", "Headlight_L")
                    put("kind", "SPOT")
                    put("intensity", 2.0)
                },
                cmd("add_light") {
                    put("name", "Headlight_R")
                    put("kind", "SPOT")
                    put("intensity", 2.0)
                }
            )
        )
        assertTrue("Expected script success, got error: ${result.error}", result.ok)
        val lights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("Expected exactly 3 explicit lights with no ghost Key Light", 3, lights.size)
        assertEquals(listOf("Moon_Key", "Headlight_L", "Headlight_R"), lights.map { it.name })
    }

    @Test
    fun addLightWithoutClearScenePreservesExistingLights() {
        val baseScene = SceneDocument()
        val initialLights = baseScene.nodes.count { it.nodeType == NodeType.LIGHT }
        val result = DraftRigScriptEngine.applyCommands(
            baseScene,
            listOf(
                cmd("add_light") {
                    put("name", "Fill_Rim")
                    put("kind", "POINT")
                    put("intensity", 1.1)
                }
            )
        )
        assertTrue("Expected add_light success, got error: ${result.error}", result.ok)
        val afterLights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals(initialLights + 1, afterLights.size)
        assertTrue(afterLights.any { it.name == "Fill_Rim" })
    }

    @Test
    fun postClarityShaderSkipsRedundantSecondToneMapPassAndPreservesGreenScreen() {
        val postFs = ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER
        val cinemaStart = postFs.indexOf("if (uCinemaTone == 1)")
        assertTrue("POST_CLARITY_FRAGMENT_SHADER must contain uCinemaTone block", cinemaStart >= 0)
        val cinemaEnd = postFs.indexOf("// Stage 4c:", startIndex = cinemaStart)
        assertTrue("POST_CLARITY_FRAGMENT_SHADER must contain Stage 4c marker", cinemaEnd > cinemaStart)
        val cinemaBlock = postFs.substring(cinemaStart, cinemaEnd)

        assertFalse("Redundant 1.24x ACES post pass must be removed", cinemaBlock.contains("acesFilmicPost(linCol * 1.24)"))
        assertFalse("Redundant 1.18x AgX post pass must be removed", cinemaBlock.contains("agxFilmicPost(linCol * 1.18)"))
        assertTrue("Highlight bloom threshold must be raised to 0.86", cinemaBlock.contains("vec3(0.86)"))
        assertTrue("Highlight bloom multiplier must be reduced to 0.022", cinemaBlock.contains("* (0.022)"))
        assertTrue("Subtle 12% cinema vignette must remain intact", cinemaBlock.contains("* 0.12;"))
        assertTrue("Pure green screen bypass must remain intact", postFs.contains("fragColor = vec4(0.0, 1.0, 0.0, outAlpha);"))
    }

    @Test
    fun glSceneRendererEnforcesSoftKneeClampAndNightAwareIblFloor() {
        val candidates = listOf(
            File("src/main/java/com/example/engine/gl/GlSceneRenderer.kt"),
            File("app/src/main/java/com/example/engine/gl/GlSceneRenderer.kt")
        )
        val rendererFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate GlSceneRenderer.kt from ${File(".").absolutePath}")
        val src = rendererFile.readText()

        assertTrue("Missing multi-light soft-knee guard", src.contains("if (lightCount >= 2)"))
        assertTrue("Missing softBudget = 2.4f constant", src.contains("val softBudget = 2.4f"))
        assertTrue("Missing ln soft-knee compression", src.contains("kotlin.math.ln(1f + (totalDirect - softBudget)) * 0.45f"))
        assertTrue("Missing clamp range 0.25f..1.0f", src.contains(".coerceIn(0.25f, 1.0f)"))

        assertTrue("Missing isNightSky floor guard", src.contains("val isNightSky = !evalHdri.enabled && effectiveSky.preset == SkyEnvironmentPreset.NIGHT_MOON"))
        assertTrue("Missing night zenith R floor 0.025f", src.contains("isNightSky -> 0.025f"))
        assertTrue("Missing night horizon floor 0.020f", src.contains("if (isNightSky) 0.020f else 0.06f"))
        assertTrue("Missing night ground floor 0.012f", src.contains("if (isNightSky) 0.012f else 0.04f"))
        val oldAmbientCount = Regex("if \\(isNeutralStudio\\) 0\\.17f else 0\\.14f").findAll(src).count()
        assertEquals("Both main and ambient particle IBL blocks must use night-aware floors", 0, oldAmbientCount)
    }
}
