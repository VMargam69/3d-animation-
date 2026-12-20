package com.example

import com.example.engine.gl.ShaderLibrary
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentPreset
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

        assertTrue("Expected 8-light FloatArray(24) backing storage", src.contains("FloatArray(24)"))
        assertTrue("Expected 8-light loop limit", src.contains("if (lightCount >= 8) break"))
        assertFalse("Artificial 2.4f light clamp must be removed", src.contains("val softBudget = 2.4f"))
        assertTrue("Forced per-sky rim light must be disabled", src.contains("val rimStrength = 0.0f"))
        assertTrue("Export post-pass must force uPostCinemaTone = 0 for 1:1 WYSIWYG parity", src.contains("GLES30.glUniform1i(uPostCinemaTone, 0)"))
        assertTrue("Horizon hills must build at radius = 80f", src.contains("radius = 80f"))
        assertTrue("Horizon hills must scale dynamically beyond active scene radius", src.contains("val hillScale = maxOf(1.0f, (activeSceneRadius * 1.8f) / 80f)"))

        assertTrue("Missing isNightSky floor guard", src.contains("val isNightSky = !evalHdri.enabled && effectiveSky.preset == SkyEnvironmentPreset.NIGHT_MOON"))
        assertTrue("Missing night zenith R floor 0.025f", src.contains("isNightSky -> 0.025f"))
        assertTrue("Missing night horizon floor 0.020f", src.contains("if (isNightSky) 0.020f else 0.06f"))
        assertTrue("Missing night ground floor 0.012f", src.contains("if (isNightSky) 0.012f else 0.04f"))
        val oldAmbientCount = Regex("if \\(isNeutralStudio\\) 0\\.17f else 0\\.14f").findAll(src).count()
        assertEquals("Both main and ambient particle IBL blocks must use night-aware floors", 0, oldAmbientCount)
    }

    @Test
    fun agxToneMapAndSkyAgxApplyLinearEotfWithoutDoubleGamma() {
        val skyFs = ShaderLibrary.SKY_FRAGMENT_SHADER
        val meshFs = ShaderLibrary.MESH_FRAGMENT_SHADER

        val skyAgxStart = skyFs.indexOf("vec3 skyAgxToneMap(")
        assertTrue("SKY_FRAGMENT_SHADER must contain skyAgxToneMap", skyAgxStart >= 0)
        val skyAgxEnd = skyFs.indexOf("vec3 skyApplyToneMap(", startIndex = skyAgxStart)
        assertTrue("SKY_FRAGMENT_SHADER must contain skyApplyToneMap", skyAgxEnd > skyAgxStart)
        val skyAgxBody = skyFs.substring(skyAgxStart, skyAgxEnd)
        assertTrue(
            "skyAgxToneMap must convert AgX polynomial output back to linear via pow(..., vec3(2.2))",
            skyAgxBody.contains("pow(clamp(agxOutset * c, 0.0, 1.0), vec3(2.2))")
        )

        val meshAgxStart = meshFs.indexOf("vec3 agxToneMap(")
        assertTrue("MESH_FRAGMENT_SHADER must contain agxToneMap", meshAgxStart >= 0)
        val meshAgxEnd = meshFs.indexOf("vec3 applyFilmicToneMap(", startIndex = meshAgxStart)
        assertTrue("MESH_FRAGMENT_SHADER must contain applyFilmicToneMap", meshAgxEnd > meshAgxStart)
        val meshAgxBody = meshFs.substring(meshAgxStart, meshAgxEnd)
        assertTrue(
            "agxToneMap must convert AgX polynomial output back to linear via pow(..., vec3(2.2))",
            meshAgxBody.contains("pow(clamp(agxOutset * c, 0.0, 1.0), vec3(2.2))")
        )

        assertFalse(
            "MESH_FRAGMENT_SHADER must no longer force a 0.30 linear IBL zenith floor",
            meshFs.contains("vec3(0.30, 0.30, 0.31)")
        )
        assertTrue(
            "MESH_FRAGMENT_SHADER must use night-preserving 0.015 zenith IBL floor",
            meshFs.contains("vec3(0.015, 0.018, 0.024)")
        )
    }

    @Test
    fun deleteCubeWithoutClearSceneRemovesStarterStudioLightsWhenDirectionalLightAdded() {
        val starterScene = SceneDocument(
            nodes = listOf(
                SceneNode(
                    name = "Cube",
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUBE
                ),
                SceneNode(
                    name = "Key Light",
                    nodeType = NodeType.LIGHT,
                    light = LightData(LightType.POINT, 0xFFFFFFFF, 1.52f, range = 24f, castShadows = true)
                ),
                SceneNode(
                    name = "Fill Light",
                    nodeType = NodeType.LIGHT,
                    light = LightData(LightType.POINT, 0xFFF2F2F4, 0.36f, range = 20f, castShadows = false)
                )
            )
        )

        val result = DraftRigScriptEngine.applyCommands(
            starterScene,
            listOf(
                cmd("delete") { put("name", "Cube") },
                cmd("add_light") {
                    put("kind", "DIRECTIONAL")
                    put("name", "Dusk_Moon_Key")
                    put("intensity", 1.15)
                },
                cmd("add_light") {
                    put("kind", "POINT")
                    put("name", "Bridge_Warm_Glow")
                    put("intensity", 1.25)
                }
            )
        )

        assertTrue("Expected script success, got error: ${result.error}", result.ok)
        val lights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("Starter studio lights must be removed when DIRECTIONAL light is added", 2, lights.size)
        assertEquals(listOf("Dusk_Moon_Key", "Bridge_Warm_Glow"), lights.map { it.name })
    }

    @Test
    fun addPointLightWithoutClearSceneKeepsStarterStudioLights() {
        val starterScene = SceneDocument(
            nodes = listOf(
                SceneNode(
                    name = "Key Light",
                    nodeType = NodeType.LIGHT,
                    light = LightData(LightType.POINT, 0xFFFFFFFF, 1.52f, range = 24f, castShadows = true)
                ),
                SceneNode(
                    name = "Fill Light",
                    nodeType = NodeType.LIGHT,
                    light = LightData(LightType.POINT, 0xFFF2F2F4, 0.36f, range = 20f, castShadows = false)
                )
            )
        )

        val result = DraftRigScriptEngine.applyCommands(
            starterScene,
            listOf(
                cmd("add_light") {
                    put("kind", "POINT")
                    put("name", "Accent_Lamp")
                    put("intensity", 0.9)
                }
            )
        )

        assertTrue("Expected script success, got error: ${result.error}", result.ok)
        val lights = result.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("Adding only a POINT light must preserve starter studio lights", 3, lights.size)
        assertEquals(listOf("Key Light", "Fill Light", "Accent_Lamp"), lights.map { it.name })
    }

    @Test
    fun meshFragmentShaderImplementsEightLightsSkyTintedSoftboxShadowDepthAndNeutralAo() {
        val meshFs = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Shader must declare uLightPos[8]", meshFs.contains("uniform vec3 uLightPos[8];"))
        assertFalse("Shader must not declare old uLightPos[4]", meshFs.contains("uniform vec3 uLightPos[4];"))
        val clamp8Count = Regex("int count = clamp\\(uLightCount, 0, 8\\);").findAll(meshFs).count()
        assertEquals("Both Toon and PBR loops must iterate up to 8 lights", 2, clamp8Count)
        assertFalse("Hidden 1.48x PBR light boost must be removed", meshFs.contains("* 1.48)"))
        assertTrue("Shadow cap must be 0.94", meshFs.contains("return 1.0 - shadow * fade * 0.94;"))
        assertFalse("Hardcoded white studio softbox must be removed", meshFs.contains("vec3(0.56, 0.56, 0.58)"))
        assertTrue("Fallback softbox must be sky-tinted by horizonLin * 0.45", meshFs.contains("horizonLin * 0.45 * softbox"))
        assertTrue("Ground contact AO must be neutral when aoStrength <= 0.005", meshFs.contains("aoStrength > 0.005"))
        assertFalse("Forced 0.20 y=0 darkening must be removed", meshFs.contains("0.20 + 0.42 * aoStrength"))
    }

    @Test
    fun shadowFrustumAndSkyDefaultsAreUniversalAndZeroBloom() {
        val candidates = listOf(
            File("src/main/java/com/example/engine/gl/GlShadowPass.kt"),
            File("app/src/main/java/com/example/engine/gl/GlShadowPass.kt")
        )
        val shadowFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate GlShadowPass.kt from ${File(".").absolutePath}")
        val shadowSrc = shadowFile.readText()
        assertTrue("Shadow frustum must support 1.2m..45.0m range", shadowSrc.contains(".coerceIn(1.2f, 45.0f)"))

        val skyCandidates = listOf(
            File("src/main/java/com/example/engine/gl/SkyEnvironmentManager.kt"),
            File("app/src/main/java/com/example/engine/gl/SkyEnvironmentManager.kt")
        )
        val skyFile = skyCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate SkyEnvironmentManager.kt from ${File(".").absolutePath}")
        val skySrc = skyFile.readText()
        assertTrue("NIGHT_MOON ambientFloor must be 0.06f", skySrc.contains("SkyEnvironmentPreset.NIGHT_MOON -> 0.06f"))

        for (preset in SkyEnvironmentPreset.entries) {
            val cfg = SkyEnvironmentManager.presetConfig(preset)
            assertEquals("Preset $preset must default bloomStrength to 0.0f", 0.0f, cfg.bloomStrength, 0.0f)
        }
    }
}
