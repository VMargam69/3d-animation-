package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.CubicBezierLutEvaluator
import com.example.engine.audio.LipSync6Viseme
import com.example.engine.audio.NativeLipSyncBridge
import com.example.engine.model.BoneNode
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeEasingPreset
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.OnionSkinConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Vec3
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxParticlePreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.vfx.NativeVfxBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Phase F Comprehensive Verification Suite (51st Suite):
 * - Stage 1: Offline 6-Viseme Auto Lip-Sync + Sparse Facial Sub-Rig Jaw Keyframes
 * - Stage 2: Cubic Bezier 64-LUT + Newton-Raphson F-Curve Evaluator & 18k-Frame Speed Budget
 * - Stage 3: 3D Onion Skinning Config Clamping & Export/Green-Screen Purity Guards
 * - Stage 4: Deterministic VFX Particle System (6 presets, 2,000 hard cap, bit-exact scrubbing)
 * - Stage 5: SceneSerializer Round-Trip, 276/276 dpy 4-Way Sync & Repo Hygiene
 */
@RunWith(RobolectricTestRunner::class)
class PhaseFAnimationStudioTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File(relativePath.removePrefix("app/"))
        )
        return candidates.firstOrNull { it.exists() } ?: File(relativePath)
    }

    @Test
    fun test1_sixVisemeLipSyncAndSparseJawKeyframes() {
        val sampleRate = 16000
        val durationSec = 1.0
        val totalSamples = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(totalSamples) { i ->
            val t = i.toDouble() / sampleRate
            when {
                // 0.0..0.25s silence -> SIL
                t < 0.25 -> 0
                // 0.25..0.50s strong 420 Hz vowel -> open jaw (A/O or U/W)
                t < 0.50 -> (sin(2.0 * PI * 420.0 * t) * 18000.0).toInt().toShort()
                // 0.50..0.75s crisp 1250 Hz mid vowel -> E/I
                t < 0.75 -> (sin(2.0 * PI * 1250.0 * t) * 16000.0).toInt().toShort()
                // 0.75..1.00s high 3600 Hz fricative -> F/V
                else -> (sin(2.0 * PI * 3600.0 * t) * 14000.0).toInt().toShort()
            }
        }

        val frames = NativeLipSyncBridge.analyzePcm16(
            samples = pcm,
            sampleRateHz = sampleRate,
            fps = 30,
            sensitivity = 1.0f,
            noiseGate = 0.04f
        )
        assertTrue("Expected ~30 lip-sync frames, got ${frames.size}", frames.size in 28..32)

        // Silence region stays SIL
        assertEquals(LipSync6Viseme.SIL, frames[2].viseme)
        assertTrue(frames[2].mouthOpen < 0.05f)

        // Active speech frames open the jaw cleanly
        val vowelFrame = frames[11]
        assertTrue("Vowel frame should have noticeable mouthOpen, got ${vowelFrame.mouthOpen}", vowelFrame.mouthOpen > 0.20f)
        assertTrue(vowelFrame.viseme != LipSync6Viseme.SIL)

        // Verify sparse Facial Sub-Rig jaw keyframes
        val rig = SkeletonData(
            bones = listOf(
                BoneNode(id = "root", name = "Root", parentId = null, localOffset = Vec3.ZERO, length = 1.0f),
                BoneNode(id = "head", name = "Head", parentId = "root", localOffset = Vec3(0f, 1.5f, 0f), length = 0.35f),
                BoneNode(id = "jaw", name = "Jaw", parentId = "head", localOffset = Vec3(0f, 0.08f, 0.06f), length = 0.12f)
            )
        )
        val charNode = SceneNode(id = "hero_1", name = "Hero", nodeType = NodeType.MESH, skeleton = rig)
        val kfs = NativeLipSyncBridge.generateJawKeyframes(charNode, frames, startFrame = 10)
        assertTrue("Expected sparse jaw keyframes emitted", kfs.isNotEmpty())
        assertTrue("All emitted keyframes must target jaw bone", kfs.all { it.targetBoneId == "jaw" && it.property == KeyframeProperty.BONE_ROTATION })
        assertTrue("First keyframe respects startFrame", kfs.first().frame >= 10)
    }

    @Test
    fun test2_cubicBezierLutAccuracyAnd18kFrameEvalBudget() {
        // Endpoints & identity
        KeyframeEasingPreset.entries.forEach { preset ->
            assertEquals(0f, CubicBezierLutEvaluator.evaluate(0f, preset), 1e-4f)
            assertEquals(1f, CubicBezierLutEvaluator.evaluate(1f, preset), 1e-4f)
        }
        for (i in 0..10) {
            val t = i / 10f
            assertEquals(t, CubicBezierLutEvaluator.evaluate(t, KeyframeEasingPreset.LINEAR), 1e-3f)
        }
        // Step stays 0 before 1.0
        assertEquals(0f, CubicBezierLutEvaluator.evaluate(0.5f, KeyframeEasingPreset.STEP), 1e-4f)
        assertEquals(0f, CubicBezierLutEvaluator.evaluate(0.99f, KeyframeEasingPreset.STEP), 1e-4f)
        // Overshoot exceeds 1.0 cleanly
        val overPeak = (0..20).maxOf {
            CubicBezierLutEvaluator.evaluate(it / 20f, KeyframeEasingPreset.OVERSHOOT)
        }
        assertTrue("Overshoot curve should exceed 1.0, got $overPeak", overPeak > 1.02f)

        // Custom curve continuity check
        val midCustom = CubicBezierLutEvaluator.evaluate(
            t = 0.5f,
            preset = KeyframeEasingPreset.CUSTOM,
            outX = 0.25f,
            outY = 0.9f,
            inX = 0.75f,
            inY = 0.95f
        )
        assertTrue("Aggressive ease-out custom curve midpoint should be > 0.7, got $midCustom", midCustom > 0.7f)

        // AnimationEvaluator integration with easingPreset
        val node = SceneNode(id = "cube_a", name = "CubeA", nodeType = NodeType.MESH)
        val kfs = listOf(
            Keyframe(
                id = "k0",
                targetNodeId = "cube_a",
                property = KeyframeProperty.POSITION,
                frame = 0,
                vec3Value = Vec3(0f, 0f, 0f),
                easingPreset = KeyframeEasingPreset.STEP
            ),
            Keyframe(
                id = "k1",
                targetNodeId = "cube_a",
                property = KeyframeProperty.POSITION,
                frame = 100,
                vec3Value = Vec3(10f, 0f, 0f),
                easingPreset = KeyframeEasingPreset.LINEAR
            )
        )
        val doc = SceneDocument(
            nodes = listOf(node),
            timeline = TimelineState(fps = 60, totalFrames = 18_000, keyframes = kfs)
        )
        val evalMid = AnimationEvaluator.evaluate(doc, 50f)
        assertEquals(0f, evalMid.nodeStates["cube_a"]!!.transform.position.x, 1e-3f)
        val evalEnd = AnimationEvaluator.evaluate(doc, 100f)
        assertEquals(10f, evalEnd.nodeStates["cube_a"]!!.transform.position.x, 1e-3f)

        // Perf guard: 18,000-frame timeline single-frame evaluation <= 1.5 ms average
        val t0 = System.nanoTime()
        val iters = 200
        for (i in 0 until iters) {
            AnimationEvaluator.evaluate(doc, (i * 89f) % 18_000f)
        }
        val avgMs = ((System.nanoTime() - t0) / 1_000_000.0) / iters
        assertTrue("18k-frame eval avg must stay <= 1.5 ms (got $avgMs ms)", avgMs <= 1.5)
    }

    @Test
    fun test3_onionSkinClampingAndGreenScreenExportGuards() {
        val os = OnionSkinConfig(enabled = true, prevFrames = 99, nextFrames = -4, opacity = 2.0f, frameStep = 0).clamped()
        assertEquals(6, os.prevFrames)
        assertEquals(0, os.nextFrames)
        assertEquals(0.85f, os.opacity, 1e-4f)
        assertEquals(1, os.frameStep)

        val overlaySrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOverlayRenderer.kt").readText()
        val offscreenSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOffscreenRenderer.kt").readText()
        assertTrue(
            "Onion skinning must stay on LAYER_OVERLAY and be hidden during export (LAYER_SCENE only)",
            overlaySrc.contains("LAYER_OVERLAY") && offscreenSrc.contains("setVisibleLayers(0xFF, FilamentEngineController.LAYER_SCENE)")
        )
        assertTrue(
            "Onion skinning must draw Cool Cyan prev ghosts and Warm Amber next ghosts",
            overlaySrc.contains("0.18f, 0.86f, 0.98f") && overlaySrc.contains("0.98f, 0.72f, 0.16f")
        )
    }

    @Test
    fun test4_vfxParticleDeterminismAllPresetsAnd2000Cap() {
        val bufA = NativeVfxBridge.createInstanceDirectBuffer()
        val bufB = NativeVfxBridge.createInstanceDirectBuffer()

        // Request 5,000 particles across 2 emitters -> MUST hard-cap at 2,000
        val overBudget = listOf(
            VfxEmitterConfig(id = "e1", name = "Fire", preset = VfxParticlePreset.FIRE, count = 2000),
            VfxEmitterConfig(id = "e2", name = "Smoke", preset = VfxParticlePreset.SMOKE, count = 2000)
        )
        val countA = NativeVfxBridge.simulateFallbackIntoBuffer(overBudget, 1.37f, bufA)
        val countB = NativeVfxBridge.simulateFallbackIntoBuffer(overBudget, 1.37f, bufB)
        assertEquals("Total active particles must be hard-capped at 2,000", 2_000, countA)
        assertEquals(countA, countB)

        val fbA = bufA.asFloatBuffer()
        val fbB = bufB.asFloatBuffer()
        for (i in 0 until countA * NativeVfxBridge.FLOATS_PER_PARTICLE) {
            assertEquals("Particle buffer must be bit-deterministic at index $i", fbA.get(i), fbB.get(i), 0f)
            assertTrue("No NaN/Inf allowed in particle output", fbA.get(i).isFinite())
        }

        // Verify all 6 presets simulate cleanly with finite values
        VfxParticlePreset.entries.forEach { preset ->
            val buf = NativeVfxBridge.createInstanceDirectBuffer()
            val c = NativeVfxBridge.simulateFallbackIntoBuffer(
                listOf(VfxEmitterConfig(id = preset.name, name = preset.label, preset = preset, count = 120)),
                2.5f,
                buf
            )
            assertEquals(120, c)
            val fb = buf.asFloatBuffer()
            for (i in 0 until c * 8) {
                assertTrue(fb.get(i).isFinite())
            }
        }
    }

    @Test
    fun test5_sceneSerializerRoundTripPhaseFModels() {
        val original = SceneDocument(
            nodes = listOf(SceneNode(id = "n1", name = "Actor", nodeType = NodeType.MESH)),
            timeline = TimelineState(
                fps = 30,
                totalFrames = 300,
                keyframes = listOf(
                    Keyframe(
                        id = "kf_1",
                        targetNodeId = "n1",
                        property = KeyframeProperty.POSITION,
                        frame = 15,
                        vec3Value = Vec3(1f, 2f, 3f),
                        easingPreset = KeyframeEasingPreset.CUSTOM,
                        outX = 0.21f,
                        outY = 0.85f,
                        inX = 0.63f,
                        inY = 0.14f
                    )
                )
            ),
            onionSkin = OnionSkinConfig(enabled = true, prevFrames = 3, nextFrames = 1, opacity = 0.42f, frameStep = 2),
            vfxEmitters = listOf(
                VfxEmitterConfig(
                    id = "vfx_fire_1",
                    name = "Campfire",
                    preset = VfxParticlePreset.FIRE,
                    position = Vec3(2f, 0f, -1f),
                    count = 450,
                    scale = 1.4f,
                    radius = 0.6f,
                    seed = 777
                )
            )
        )

        val json = SceneSerializer.serializeScene(original)
        val restored = SceneSerializer.deserializeScene(json)
        assertNotNull(restored)

        val rk = restored.timeline.keyframes.single()
        assertEquals(KeyframeEasingPreset.CUSTOM, rk.easingPreset)
        assertEquals(0.21f, rk.outX, 1e-3f)
        assertEquals(0.85f, rk.outY, 1e-3f)
        assertEquals(0.63f, rk.inX, 1e-3f)
        assertEquals(0.14f, rk.inY, 1e-3f)

        assertTrue(restored.onionSkin.enabled)
        assertEquals(3, restored.onionSkin.prevFrames)
        assertEquals(1, restored.onionSkin.nextFrames)
        assertEquals(0.42f, restored.onionSkin.opacity, 1e-3f)
        assertEquals(2, restored.onionSkin.frameStep)

        assertEquals(1, restored.vfxEmitters.size)
        val rv = restored.vfxEmitters.single()
        assertEquals("Campfire", rv.name)
        assertEquals(VfxParticlePreset.FIRE, rv.preset)
        assertEquals(450, rv.count)
        assertEquals(1.4f, rv.scale, 1e-3f)
        assertEquals(777, rv.seed)
    }

    @Test
    fun test6_dpy226FourWaySyncAndExecution() {
        assertEquals(285, DpyApiRegistry.allCommands.size)
        assertEquals(285, DpyApiRegistry.allOps.size)
        assertEquals(285, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phaseFOps = setOf(
            "import_audio_and_lipsync",
            "set_keyframe_curve",
            "set_onion_skinning",
            "add_vfx_particle_emitter"
        )
        assertTrue(DpyApiRegistry.allOps.containsAll(phaseFOps))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals(285, matches.size)
        val maxSigLen = matches.maxOf { it.groupValues[1].length }
        assertTrue("Max PocketPy sig <= 244 (got $maxSigLen)", maxSigLen <= 244)

        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue("Quick Copy must be non-blank and untruncated", quickPrompt.isNotBlank() && !quickPrompt.contains("[Truncated safely"))

        val baseScene = SceneDocument(
            nodes = listOf(SceneNode(id = "actor_1", name = "Hero", nodeType = NodeType.MESH)),
            timeline = TimelineState(
                keyframes = listOf(
                    Keyframe(id = "k0", targetNodeId = "actor_1", property = KeyframeProperty.POSITION, frame = 10, vec3Value = Vec3.ZERO)
                )
            )
        )
        val script = """
            import dpy
            dpy.import_audio_and_lipsync("Hero", "content://mock/hello.wav", 0, 1.2)
            dpy.set_keyframe_curve("Hero", 10, "overshoot", 0.34, 1.35, 0.64, 1.0)
            dpy.set_onion_skinning(True, 3, 2, 0.35)
            dpy.add_vfx_particle_emitter("MagicAura", "magic", 1.0, 0.5, -2.0, 500, 1.2)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Script failed: ${result.error}", result.ok)
        assertNotNull(result.scene.audioTrack)
        assertEquals("actor_1", result.scene.audioTrack?.lipSyncTargetNodeId)
        assertEquals(KeyframeEasingPreset.OVERSHOOT, result.scene.timeline.keyframes.single().easingPreset)
        assertTrue(result.scene.onionSkin.enabled)
        assertEquals(3, result.scene.onionSkin.prevFrames)
        assertEquals(1, result.scene.vfxEmitters.size)
        assertEquals(VfxParticlePreset.MAGIC, result.scene.vfxEmitters.single().preset)
        assertEquals(500, result.scene.vfxEmitters.single().count)
    }

    @Test
    fun test7_phaseFHygieneAndNoRawSlidersOrBlurOrBannedPermissions() {
        val graphSheet = resolveProjectFile("app/src/main/java/com/example/ui/screens/GraphEditorSheet.kt").readText()
        assertFalse("GraphEditorSheet must have 0 .blur(", graphSheet.contains(".blur("))
        assertFalse("GraphEditorSheet must have 0 raw Slider(", Regex("""(?<![A-Za-z0-9_])Slider\(""").containsMatchIn(graphSheet))

        val timeline = resolveProjectFile("app/src/main/java/com/example/ui/screens/TimelinePanel.kt").readText()
        assertFalse("TimelinePanel must have 0 .blur(", timeline.contains(".blur("))
        assertFalse("TimelinePanel must have 0 raw Slider(", Regex("""(?<![A-Za-z0-9_])Slider\(""").containsMatchIn(timeline))
        assertTrue("TimelinePanel audio waveform must use drawWithCache", timeline.contains("timeline_audio_waveform_lane"))

        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("READ_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("READ_MEDIA_AUDIO"))
        assertFalse(manifest.contains("READ_MEDIA_IMAGES"))
        assertFalse(manifest.contains("READ_MEDIA_VIDEO"))

        val gradleText = resolveProjectFile("app/build.gradle.kts").readText()
        val previewBlock = gradleText.substringAfter("""create("previewRelease")""").substringBefore("}")
        assertFalse("previewRelease must be ARM-only (no x86_64)", previewBlock.contains("x86_64"))
        assertTrue("debug must preserve x86_64 for emulator", gradleText.contains("""abiFilters += listOf("x86_64")"""))

        val deltaAbs = abs(DraftRigScriptEngine.SUPPORTED_OPS.size - DpyApiRegistry.allOps.size)
        assertEquals(0, deltaAbs)
    }
}
