package com.example.Phase7AaaVfxAndFusionTest

import com.example.data.SceneSerializer
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.ShaderLibrary
import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.ImpactFrameEvent
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.Vec3
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxErosionConfig
import com.example.engine.model.VfxParticlePreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.Phase7AaaVfxAndFusionRecipes
import com.example.engine.scripting.ScriptCommand
import com.example.engine.vfx.NativeVfxBridge
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 7A Test Suite — Compositional AAA Stylized VFX, 2-Effect Fusion Engine,
 * 4 Deterministic Particle Presets (6..9), Anime Impact Frames, 280/280 4-Way Sync,
 * 11 Modular Sub-Skills & 30 GLSL ES 3.00 Shaders.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase7AaaVfxAndFusionTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun verifyStrictFourWaySyncAt280() {
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val regex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = regex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 280 ops", 280, matches.size)

        val phase7Ops = setOf("add_aaa_vfx", "fuse_aaa_vfx", "set_vfx_erosion", "add_impact_frames")
        val boundOps = mutableSetOf<String>()
        var maxAllLen = 0
        var maxNewLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            val op = sig.substringBefore('(').trim()
            assertTrue("Duplicate C++ op '$op'", boundOps.add(op))
            assertFalse("Mutable default in '$sig'", Regex("""=\s*(\[|\{)""").containsMatchIn(sig))
            if (sig.length > maxAllLen) maxAllLen = sig.length
            if (op in phase7Ops && sig.length > maxNewLen) maxNewLen = sig.length
        }
        assertEquals(DpyApiRegistry.allOps, boundOps)
        assertTrue("Max new py_bind sig must be <= 220 chars (was $maxNewLen)", maxNewLen <= 220)
        assertTrue("Max all py_bind sig must be <= 244 chars (was $maxAllLen)", maxAllLen <= 244)

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase7Ops) {
            assertTrue("NativePythonBridge missing '$op'", bridgeText.contains("\"$op\" ->"))
            assertTrue("C++ kCommonOps missing '$op'", cppText.contains("\"$op\""))
        }
    }

    @Test
    fun verifyAll12ArchetypesZeroExtraLightsAndGrouped() {
        assertEquals(12, Phase7AaaVfxAndFusionRecipes.ALL_ARCHETYPE_KEYS.size)
        for (kind in Phase7AaaVfxAndFusionRecipes.ALL_ARCHETYPE_KEYS) {
            val base = SceneDocument(projectName = "Vfx_$kind")
            val res = DraftRigScriptEngine.applyCommands(
                base,
                listOf(
                    ScriptCommand(
                        "add_aaa_vfx",
                        JSONObject()
                            .put("prefix", "Fx_$kind")
                            .put("kind", kind)
                            .put("pos", JSONArray(listOf(0.0, 1.0, 0.0)))
                            .put("target", JSONArray(listOf(0.0, 1.0, -7.0)))
                            .put("scale", 1.0)
                            .put("start_frame", 0)
                            .put("end_frame", 60)
                            .put("erosion", 0.45)
                            .put("ground", true)
                            .put("impact_frames", true)
                    )
                )
            )
            assertTrue("Archetype '$kind' failed: ${res.logs}", res.ok)
            val root = res.scene.nodes.firstOrNull { it.nodeType == NodeType.GROUP && it.name == "Fx_$kind" }
            assertNotNull("Archetype '$kind' must create GROUP root", root)
            val children = res.scene.nodes.filter { it.parentId == root!!.id && it.mesh != null }
            assertTrue("Archetype '$kind' must spawn >= 2 child meshes (was ${children.size})", children.size >= 2)
            assertTrue("Archetype '$kind' meshes must enable vfxErosion", children.all { it.material.vfxErosion.enabled })
            assertEquals("Archetype '$kind' must add 0 extra hardware lights", 0, res.scene.nodes.count { it.nodeType == NodeType.LIGHT && it.light?.lightType == LightType.POINT })
            assertTrue("Archetype '$kind' must emit keyframes", res.scene.timeline.keyframes.isNotEmpty())
            assertTrue("Archetype '$kind' must add deterministic particle emitter", res.scene.vfxEmitters.isNotEmpty())
            assertEquals("Archetype '$kind' with impact_frames=true must add 1 event", 1, res.scene.impactFrames.size)
        }
    }

    @Test
    fun verifyAll4FusionModesSetErosionAndImpactFrames() {
        assertEquals(4, Phase7AaaVfxAndFusionRecipes.ALL_FUSION_MODES.size)
        for (mode in Phase7AaaVfxAndFusionRecipes.ALL_FUSION_MODES) {
            val base = SceneDocument(projectName = "Fuse_$mode")
            val res = DraftRigScriptEngine.applyCommands(
                base,
                listOf(
                    ScriptCommand(
                        "fuse_aaa_vfx",
                        JSONObject()
                            .put("prefix", "Fuse_$mode")
                            .put("kind_a", "energy_wave")
                            .put("kind_b", "violet_void")
                            .put("mode", mode)
                            .put("pos", JSONArray(listOf(-3.0, 1.2, 0.0)))
                            .put("target", JSONArray(listOf(3.0, 1.2, 0.0)))
                            .put("start_frame", 0)
                            .put("end_frame", 90)
                            .put("impact_frames", true)
                    ),
                    ScriptCommand(
                        "set_vfx_erosion",
                        JSONObject()
                            .put("name", "Fuse_$mode")
                            .put("enabled", true)
                            .put("bands", 4)
                            .put("erosion", 0.62)
                            .put("scroll_speed", 3.1)
                            .put("dissolve_start", 0.55)
                            .put("start_frame", 5)
                            .put("end_frame", 80)
                    ),
                    ScriptCommand(
                        "add_impact_frames",
                        JSONObject()
                            .put("frame", 50)
                            .put("dim_frames", 1)
                            .put("flash_frames", 2)
                            .put("hit_x", 0.4)
                            .put("hit_y", 0.6)
                            .put("radial_lines", true)
                            .put("safe_mode", true)
                            .put("shake_amp", 0.2)
                    )
                )
            )
            assertTrue("Fusion mode '$mode' failed: ${res.logs}", res.ok)
            val root = res.scene.nodes.firstOrNull { it.nodeType == NodeType.GROUP && it.name == "Fuse_$mode" }
            assertNotNull("Fusion mode '$mode' must create GROUP root", root)
            assertTrue("Fusion '$mode' must register 2 impact frame events", res.scene.impactFrames.size == 2)
            val erUpdated = res.scene.nodes.filter { it.mesh != null && it.material.vfxErosion.bands == 4 }
            assertTrue("set_vfx_erosion must update subtree bands=4 on '$mode'", erUpdated.isNotEmpty())
        }
    }

    @Test
    fun verifyImpactFrameEvaluationAndGreenScreenBypass() {
        val events = listOf(
            ImpactFrameEvent(triggerFrame = 30, dimFrames = 1, flashFrames = 2, hitScreenX = 0.35f, hitScreenY = 0.65f, radialLines = true, safeMode = false)
        )
        assertEquals(0, GlSceneRenderer.evaluateImpactFrameState(events, 28f, false).mode)
        assertEquals(1, GlSceneRenderer.evaluateImpactFrameState(events, 29f, false).mode)
        val flash = GlSceneRenderer.evaluateImpactFrameState(events, 30f, false)
        assertEquals(2, flash.mode)
        assertEquals(0.35f, flash.hitX, 1e-4f)
        assertEquals(0.65f, flash.hitY, 1e-4f)
        assertEquals(2, GlSceneRenderer.evaluateImpactFrameState(events, 31f, false).mode)
        assertEquals(0, GlSceneRenderer.evaluateImpactFrameState(events, 32f, false).mode)
        // Strict #00FF00 Green Screen purity bypass
        assertEquals(0, GlSceneRenderer.evaluateImpactFrameState(events, 29f, true).mode)
        assertEquals(0, GlSceneRenderer.evaluateImpactFrameState(events, 30f, true).mode)
    }

    @Test
    fun verifyNewParticlePresetsDeterministicAndCapped() {
        val presets = listOf(
            VfxParticlePreset.STREAKS to 6,
            VfxParticlePreset.SHOCKWAVE_RING to 7,
            VfxParticlePreset.DEBRIS_ROCKS to 8,
            VfxParticlePreset.LOOSE_WISPS to 9
        )
        for ((preset, expectedId) in presets) {
            assertEquals(expectedId, preset.presetId)
            assertEquals(expectedId, preset.ordinal)
            assertEquals(preset, VfxParticlePreset.fromString(preset.name))
        }

        val emitters = presets.mapIndexed { idx, (preset, _) ->
            VfxEmitterConfig(
                name = "Em_${preset.name}",
                preset = preset,
                position = Vec3(idx.toFloat(), 0.5f, 0f),
                radius = 1.2f,
                count = 600,
                scale = 1.1f,
                seed = 77 + idx
            )
        }
        val bufA = NativeVfxBridge.createInstanceDirectBuffer()
        val bufB = NativeVfxBridge.createInstanceDirectBuffer()
        val countA = NativeVfxBridge.simulateFallbackIntoBuffer(emitters, 0.75f, bufA)
        val countB = NativeVfxBridge.simulateFallbackIntoBuffer(emitters, 0.75f, bufB)
        assertEquals("Must hard-cap total particles at 2,000", VfxEmitterConfig.MAX_PARTICLES, countA)
        assertEquals("Simulation must be deterministic", countA, countB)

        val fbA = bufA.asFloatBuffer()
        val fbB = bufB.asFloatBuffer()
        for (i in 0 until countA * NativeVfxBridge.FLOATS_PER_PARTICLE) {
            val va = fbA.get(i)
            val vb = fbB.get(i)
            assertTrue("Non-finite particle float at $i", va.isFinite())
            assertEquals("Bit-identical mismatch at $i", va, vb, 0f)
        }
    }

    @Test
    fun verifySerializerRoundTripForVfxErosionAndImpactFrames() {
        val doc = SceneDocument(
            projectName = "Phase7ARoundTrip",
            vfxEmitters = listOf(VfxEmitterConfig(name = "Ring", preset = VfxParticlePreset.SHOCKWAVE_RING, count = 120)),
            impactFrames = listOf(ImpactFrameEvent(triggerFrame = 42, dimFrames = 2, flashFrames = 3, hitScreenX = 0.25f, hitScreenY = 0.75f, radialLines = false, safeMode = true))
        )
        val withErosion = DraftRigScriptEngine.applyCommands(
            doc,
            listOf(
                ScriptCommand("add_aaa_vfx", JSONObject().put("prefix", "RtBeam").put("kind", "energy_wave").put("impact_frames", false))
            )
        ).scene
        val json = SceneSerializer.serializeScene(withErosion)
        val restored = SceneSerializer.deserializeScene(json)
        assertEquals(1, restored.impactFrames.size)
        assertEquals(42, restored.impactFrames[0].triggerFrame)
        assertEquals(2, restored.impactFrames[0].dimFrames)
        assertEquals(3, restored.impactFrames[0].flashFrames)
        assertTrue(restored.impactFrames[0].safeMode)
        assertFalse(restored.impactFrames[0].radialLines)
        assertTrue(restored.vfxEmitters.any { it.preset == VfxParticlePreset.SHOCKWAVE_RING })
        val originalCore = withErosion.nodes.firstOrNull { it.mesh != null && it.material.vfxErosion.enabled }!!
        val erodedMesh = restored.nodes.firstOrNull { it.mesh != null && it.material.vfxErosion.enabled }
        assertNotNull("vfxErosion must round-trip through SceneSerializer", erodedMesh)
        assertEquals(3, erodedMesh!!.material.vfxErosion.bands)
        assertEquals(0.45f * 0.3f, erodedMesh.material.vfxErosion.erosion, 1e-3f)
        assertEquals(originalCore.material.vfxErosion.erosion, erodedMesh.material.vfxErosion.erosion, 1e-4f)
        assertEquals(VfxErosionConfig(), VfxErosionConfig().clamped())
    }

    @Test
    fun verifyKnowledgeCoreSubSkillsAndShaderInvariants() {
        val prompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList())
        assertTrue("Prompt must declare count=\"280\"", prompt.contains("count=\"280\""))
        assertTrue("Prompt must list 52 total, 280 APIs", prompt.contains("52 total, 280 APIs"))
        assertTrue("Prompt must include add_aaa_vfx", prompt.contains("add_aaa_vfx"))
        assertTrue("Prompt must include fuse_aaa_vfx", prompt.contains("fuse_aaa_vfx"))
        assertTrue("Prompt must include BLUEPRINT_AAA_VFX_CLASH_PY content", prompt.contains("ClashBeam"))

        val kcFile = resolveProjectFile("app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("KnowledgeCore must remain untruncated (> 52 KB)", kcFile.length() > 52_000L)

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals(11, skills.size)
        assertTrue("Must contain draftrig-aaa-vfx-director sub-skill", skills.any { it.zipPath.contains("draftrig-aaa-vfx-director") })

        assertTrue(ShaderLibrary.STYLIZED_VFX_VERTEX_SHADER.contains("#version 300 es"))
        assertTrue(ShaderLibrary.STYLIZED_VFX_FRAGMENT_SHADER.contains("uDissolveProgress"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uImpactMode"))
        assertFalse("Old corrupted agxOutset must never return", ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("1.35384649"))
    }
}
