package com.example

import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentQualityPreset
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
    fun filamentAgxToneMappingEnabledAndNeutralAcrossStandardPresets() {
        val perf = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.PERFORMANCE)
        val bal = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.BALANCED)
        val cinema = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA)
        assertTrue("PERFORMANCE uses AgX", perf.useAgxToneMapper)
        assertTrue("BALANCED uses AgX", bal.useAgxToneMapper)
        assertTrue("CINEMA uses AgX Punchy", cinema.useAgxToneMapper && cinema.agxPunchyLook)
    }

    @Test
    fun filamentEngineControllerConfiguresSafeRefreshRateAndDynamicResolution() {
        val controller = FilamentEngineController()
        assertEquals(60f, controller.computeSafeRefreshRate(null), 1e-4f)
        assertEquals(60f, controller.computeSafeRefreshRate(0f), 1e-4f)
        assertEquals(120f, controller.computeSafeRefreshRate(120f), 1e-4f)
        assertEquals(120f, controller.computeSafeRefreshRate(240f), 1e-4f)
        assertEquals(30f, controller.computeSafeRefreshRate(15f), 1e-4f)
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
    fun shadowCascadesAndSkyDefaultsAreUniversalAndZeroBloom() {
        val sceneSyncSrc = listOf(
            File("src/main/java/com/example/engine/filament/FilamentSceneSync.kt"),
            File("app/src/main/java/com/example/engine/filament/FilamentSceneSync.kt")
        ).firstOrNull { it.exists() }
            ?: error("Could not locate FilamentSceneSync.kt from ${File(".").absolutePath}")
        assertTrue("FilamentSceneSync must configure 2 shadow cascades", sceneSyncSrc.readText().contains("shadowCascades = 2"))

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
