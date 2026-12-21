package com.example.engine.scripting

import com.example.data.SceneSerializer
import com.example.engine.gl.GlCameraPipPass
import com.example.engine.gl.GlSsaoPass
import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.RealismPassConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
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
import kotlin.math.abs

/**
 * Phase 6A Test Suite:
 * - Strict 4-Way Python `dpy` Sync (276 ops, new py_bind <= 180 chars, all <= 244, 0 mutable defaults, 0 dup ops)
 * - Execution of `set_realism_pass`, `set_glass_water_material` (5 presets & clamping), `set_director_reel_mode`
 * - `GlSsaoPass.shouldRunSsao` Green Screen `#00FF00` & strength bypass + half-res math
 * - `GlCameraPipPass.computePipRect` clamping across all 5 `AspectRatioPreset`s & 4 corners + `shouldRenderPip` export bypass
 * - `SceneSerializer` round-trip of `realismPass` and Glass/Water material fields
 * - Updated AI Prompts (untruncated) & 10 Modular Sub-Skills
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase6ARealismAndDirectorTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun verifyStrictFourWaySyncAt273() {
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val regex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = regex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 280 ops", 280, matches.size)

        val phase6Ops = setOf("set_realism_pass", "set_glass_water_material", "set_director_reel_mode")
        val boundOps = mutableSetOf<String>()
        var maxAllLen = 0
        var maxNewLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            val op = sig.substringBefore('(').trim()
            assertTrue("Duplicate C++ op '$op'", boundOps.add(op))
            assertFalse("Mutable list/dict default in '$sig'", Regex("""=\s*(\[|\{)""").containsMatchIn(sig))
            if (sig.length > maxAllLen) maxAllLen = sig.length
            if (op in phase6Ops && sig.length > maxNewLen) maxNewLen = sig.length
        }
        assertEquals(DpyApiRegistry.allOps, boundOps)
        assertTrue("Max new py_bind sig must be <= 180 chars (was $maxNewLen)", maxNewLen <= 180)
        assertTrue("Max all py_bind sig must be <= 244 chars (was $maxAllLen)", maxAllLen <= 244)

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase6Ops) {
            assertTrue("NativePythonBridge missing branch for '$op'", bridgeText.contains("\"$op\" ->"))
            assertTrue("C++ kCommonOps missing '$op'", cppText.contains("\"$op\""))
        }
    }

    @Test
    fun verifySsaoGreenScreenBypassAndHalfRes() {
        assertFalse(GlSsaoPass.shouldRunSsao(ssaoEnabled = false, greenScreenEnabled = false, ssaoStrength = 0.5f))
        assertFalse(GlSsaoPass.shouldRunSsao(ssaoEnabled = true, greenScreenEnabled = true, ssaoStrength = 0.6f))
        assertFalse(GlSsaoPass.shouldRunSsao(ssaoEnabled = true, greenScreenEnabled = false, ssaoStrength = 0.0f))
        assertFalse(GlSsaoPass.shouldRunSsao(ssaoEnabled = true, greenScreenEnabled = false, ssaoStrength = 0.009f))
        assertTrue(GlSsaoPass.shouldRunSsao(ssaoEnabled = true, greenScreenEnabled = false, ssaoStrength = 0.45f))

        val cfg = RealismPassConfig(ssaoEnabled = true, ssaoStrength = 0.5f)
        assertTrue(GlSsaoPass.shouldRunSsao(cfg, greenScreenEnabled = false))
        assertFalse(GlSsaoPass.shouldRunSsao(cfg, greenScreenEnabled = true))

        assertEquals(540 to 960, GlSsaoPass.halfResolutionDimensions(1080, 1920))
        assertEquals(1 to 1, GlSsaoPass.halfResolutionDimensions(1, 1))
    }

    @Test
    fun verifyCameraPipRectClampingAndExportBypass() {
        assertFalse(GlCameraPipPass.shouldRenderPip(cameraPipEnabled = false, isExporting = false, viewportWidth = 1080, viewportHeight = 1920))
        assertFalse(GlCameraPipPass.shouldRenderPip(cameraPipEnabled = true, isExporting = true, viewportWidth = 1080, viewportHeight = 1920))
        assertFalse(GlCameraPipPass.shouldRenderPip(cameraPipEnabled = true, isExporting = false, viewportWidth = 120, viewportHeight = 120))
        assertTrue(GlCameraPipPass.shouldRenderPip(cameraPipEnabled = true, isExporting = false, viewportWidth = 1080, viewportHeight = 1920))

        val viewports = listOf(1080 to 1920, 1920 to 1080, 720 to 720)
        for ((vw, vh) in viewports) {
            for (preset in AspectRatioPreset.entries) {
                for (corner in CameraPipCorner.entries) {
                    val r = GlCameraPipPass.computePipRect(vw, vh, preset, corner)
                    assertTrue("x=${r.x} >= 0", r.x >= 0)
                    assertTrue("y=${r.y} >= 0", r.y >= 0)
                    assertTrue("w=${r.width} > 0", r.width > 0)
                    assertTrue("h=${r.height} > 0", r.height > 0)
                    assertTrue("x+w=${r.x + r.width} <= $vw", r.x + r.width <= vw)
                    assertTrue("y+h=${r.y + r.height} <= $vh", r.y + r.height <= vh)
                    val actualRatio = r.width.toFloat() / r.height.toFloat()
                    assertTrue(
                        "Ratio drift for $preset in ${vw}x$vh: expected ${preset.ratio}, got $actualRatio",
                        abs(actualRatio - preset.ratio) <= 0.12f
                    )
                }
            }
        }
    }

    @Test
    fun verifyPhase6AScriptCommandsAndGlassPresets() {
        val baseScene = SceneDocument(
            projectName = "Phase6ATest",
            nodes = listOf(
                SceneNode(
                    name = "Vase",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3.ZERO, rotation = Vec3.ZERO, scale = Vec3.ONE),
                    mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE),
                    material = MaterialData(name = "VaseMat")
                )
            )
        )

        val cmds = listOf(
            ScriptCommand(
                "set_realism_pass",
                JSONObject()
                    .put("ssao", true)
                    .put("ssao_strength", 0.8)
                    .put("ssao_radius", 1.1)
                    .put("soft_shadows", true)
                    .put("shadow_softness", 2.0)
                    .put("glass_refraction", true)
            ),
            ScriptCommand(
                "set_glass_water_material",
                JSONObject()
                    .put("name", "Vase")
                    .put("kind", "ocean")
                    .put("ior", 3.5) // clamped to 2.5
                    .put("opacity", 0.01) // clamped to 0.05
                    .put("reflection", 1.4) // clamped to 1.0
                    .put("ripple", 0.65)
                    .put("tint", "#0284C7")
            ),
            ScriptCommand(
                "set_director_reel_mode",
                JSONObject()
                    .put("preset", "4:5")
                    .put("camera_pip", true)
                    .put("pip_corner", "BOTTOM_LEFT")
                    .put("show_safe_frame", true)
                    .put("show_cut_track", false)
            )
        )

        val res = DraftRigScriptEngine.applyCommands(baseScene, cmds)
        assertTrue("Script apply failed: ${res.error}", res.ok)
        assertEquals(3, res.appliedOps)

        assertTrue(res.scene.realismPass.ssaoEnabled)
        assertEquals(0.8f, res.scene.realismPass.ssaoStrength, 0.001f)
        assertEquals(1.1f, res.scene.realismPass.ssaoRadius, 0.001f)
        assertTrue(res.scene.realismPass.softShadows)
        assertEquals(2.0f, res.scene.realismPass.shadowSoftness, 0.001f)
        assertTrue(res.scene.realismPass.glassRefractionEnabled)

        val vaseMat = res.scene.nodes.first { it.name == "Vase" }.material
        assertEquals(2.5f, vaseMat.ior, 0.001f)
        assertEquals(0.05f, vaseMat.opacity, 0.001f)
        assertEquals(1.0f, vaseMat.reflectionStrength, 0.001f)
        assertEquals(0.65f, vaseMat.rippleStrength, 0.001f)

        assertEquals(AspectRatioPreset.RATIO_4_5, res.scene.aspectRatioPreset)
        assertEquals(true, res.directorCameraPip)
        assertEquals(CameraPipCorner.BOTTOM_LEFT, res.directorPipCorner)
        assertEquals(true, res.directorShowSafeFrame)
        assertEquals(false, res.directorShowCutTrack)

        // Verify all 5 presets execute cleanly
        for (kind in listOf("glass", "clear_water", "frosted_glass", "ocean", "crystal")) {
            val r = DraftRigScriptEngine.applyCommands(
                baseScene,
                listOf(ScriptCommand("set_glass_water_material", JSONObject().put("name", "Vase").put("kind", kind)))
            )
            assertTrue("Preset '$kind' failed: ${r.error}", r.ok)
            val m = r.scene.nodes.first().material
            assertTrue("Preset '$kind' ior=${m.ior}", m.ior in 1.0f..2.5f)
            assertTrue("Preset '$kind' opacity=${m.opacity}", m.opacity in 0.05f..1.0f)
        }
    }

    @Test
    fun verifySceneSerializerRoundTripForRealismAndGlass() {
        val original = SceneDocument(
            projectName = "RoundTrip6A",
            aspectRatioPreset = AspectRatioPreset.RATIO_21_9,
            realismPass = RealismPassConfig(
                ssaoEnabled = true,
                ssaoStrength = 0.62f,
                ssaoRadius = 0.95f,
                softShadows = false,
                shadowSoftness = 2.1f,
                glassRefractionEnabled = true
            ),
            nodes = listOf(
                SceneNode(
                    name = "CrystalOrb",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3.ZERO, rotation = Vec3.ZERO, scale = Vec3.ONE),
                    mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE),
                    material = MaterialData(
                        name = "CrystalMat",
                        opacity = 0.36f,
                        ior = 2.10f,
                        reflectionStrength = 0.95f,
                        refractionTintColor = 0xFFC4B5FDL,
                        rippleStrength = 0.12f
                    )
                )
            )
        )
        val json = SceneSerializer.serializeScene(original)
        val restored = SceneSerializer.deserializeScene(json)
        assertEquals(AspectRatioPreset.RATIO_21_9, restored.aspectRatioPreset)
        assertEquals(original.realismPass, restored.realismPass)
        val m = restored.nodes.first().material
        assertEquals(2.10f, m.ior, 0.001f)
        assertEquals(0.95f, m.reflectionStrength, 0.001f)
        assertEquals(0xFFC4B5FDL, m.refractionTintColor)
        assertEquals(0.12f, m.rippleStrength, 0.001f)
    }

    @Test
    fun verifyPromptsAndModularSkillsUpdated() {
        val prompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = true, includePromptFooter = true)
        assertTrue(prompt.contains("count=\"280\""))
        assertTrue(prompt.contains("set_realism_pass"))
        assertTrue(prompt.contains("set_glass_water_material"))
        assertTrue(prompt.contains("set_director_reel_mode"))

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals(11, skills.size)
        val stageSkill = skills.firstOrNull { it.zipPath.contains("draftrig-stage-lighting") }
        val matSkill = skills.firstOrNull { it.zipPath.contains("draftrig-materials-uv") }
        val camSkill = skills.firstOrNull { it.zipPath.contains("draftrig-animation-camera") }
        val mgSkill = skills.firstOrNull { it.zipPath.contains("draftrig-motion-graphics-vfx") }
        assertNotNull(stageSkill); assertNotNull(matSkill); assertNotNull(camSkill); assertNotNull(mgSkill)
        assertTrue(stageSkill!!.markdown.contains("set_realism_pass"))
        assertTrue(stageSkill.markdown.contains("set_director_reel_mode"))
        assertTrue(matSkill!!.markdown.contains("set_glass_water_material"))
        assertTrue(camSkill!!.markdown.contains("set_director_reel_mode"))
        assertTrue(mgSkill!!.markdown.contains("set_realism_pass"))
        assertTrue(mgSkill.markdown.contains("set_glass_water_material"))
    }
}
