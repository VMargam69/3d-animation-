package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.audio.LipSyncFrame
import com.example.engine.audio.LipSyncViseme
import com.example.engine.audio.ProLipSyncAnalyzer
import com.example.engine.audio.TimelineAudioManager
import com.example.engine.model.AudioTrackData
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.SceneDocument
import com.example.engine.model.TimelineState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProLipSyncTest {

    private fun synthSinePcm16(
        freqHz: Double,
        durationSec: Double,
        sampleRateHz: Int = 16_000,
        amplitude: Double = 22_000.0
    ): ShortArray {
        val count = (durationSec * sampleRateHz).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / sampleRateHz.toDouble()
            (amplitude * sin(2.0 * PI * freqHz * t)).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    @Test
    fun silenceAndLowNoiseStayClosedBelowNoiseGate() {
        val sampleRate = 16_000
        val pureSilence = ShortArray(sampleRate) { 0 }
        val silentFrames = ProLipSyncAnalyzer.analyzePcm16(pureSilence, sampleRate, targetFps = 30)
        assertTrue("Expected 30 frames for 1s silence", silentFrames.size == 30)
        assertTrue(
            "Pure silence should classify every frame as SILENCE_MBP",
            silentFrames.all { it.viseme == LipSyncViseme.SILENCE_MBP && it.mouthOpen == 0f }
        )

        // Very quiet background hum (amplitude 80 -> RMS ~0.0017, well below noise floor)
        val quietHum = synthSinePcm16(freqHz = 240.0, durationSec = 1.0, sampleRateHz = sampleRate, amplitude = 80.0)
        val humFrames = ProLipSyncAnalyzer.analyzePcm16(quietHum, sampleRate, targetFps = 30)
        assertTrue(
            "Quiet hum below noise floor should remain SILENCE_MBP with mouthOpen == 0f",
            humFrames.all { it.viseme == LipSyncViseme.SILENCE_MBP && it.mouthOpen == 0f }
        )

        // Also test live AnimationEvaluator noise gate suppression
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "QuietHero", styleId = "char_desi_hero"))
        val audio = AudioTrackData(
            uri = "content://test/hum.wav",
            displayName = "hum.wav",
            durationMs = 1000L,
            volume = 1.0f,
            muted = false,
            driveAutoLipSync = true,
            lipSyncFrames = humFrames,
            lipSyncSampleRateHz = 30,
            lipSyncNoiseGate = 0.08f
        )
        val scene = SceneDocument(
            nodes = listOf(hero),
            timeline = TimelineState(fps = 30, totalFrames = 30),
            audioTrack = audio
        )
        val eval = AnimationEvaluator.evaluate(scene, frame = 15f).nodeStates[hero.id]!!
        assertEquals("Mouth must stay closed on gated silence", 0f, eval.facialState.mouthOpen, 1e-4f)
    }

    @Test
    fun acousticFormantsDistinguishRoundedSpreadOpenAndSibilantVisemes() {
        val sr = 16_000
        val frames300 = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(300.0, 0.5, sr), sr, 30)
        val frames1000 = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(1000.0, 0.5, sr), sr, 30)
        val frames1600 = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(1600.0, 0.5, sr), sr, 30)
        val frames4800 = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(4800.0, 0.5, sr), sr, 30)

        // Inspect steady-state frame near the middle (index 10 of 15)
        val steadyOo = frames300[10]
        val steadyAa = frames1000[10]
        val steadyEe = frames1600[10]
        val steadySs = frames4800[10]

        assertEquals("300 Hz tone should classify as OO_UU", LipSyncViseme.OO_UU, steadyOo.viseme)
        assertEquals("1000 Hz tone should classify as AA", LipSyncViseme.AA, steadyAa.viseme)
        assertEquals("1600 Hz tone should classify as EE_II", LipSyncViseme.EE_II, steadyEe.viseme)
        assertEquals("4800 Hz tone should classify as FF_SS", LipSyncViseme.FF_SS, steadySs.viseme)

        assertTrue(
            "OO_UU should have significantly narrower mouthWidth (${steadyOo.mouthWidth}) than EE_II (${steadyEe.mouthWidth})",
            steadyOo.mouthWidth < steadyEe.mouthWidth - 0.45f
        )
        assertTrue(
            "AA should open wider (${steadyAa.mouthOpen}) than FF_SS (${steadySs.mouthOpen})",
            steadyAa.mouthOpen > steadySs.mouthOpen + 0.40f
        )
    }

    @Test
    fun asymmetricAttackReleaseSmoothingIsSmoothAndFinite() {
        val sr = 16_000
        val totalSamples = sr // 1.0 second = 30 frames
        val pcm = ShortArray(totalSamples) { i ->
            val t = i.toDouble() / sr.toDouble()
            if (t in 0.25..0.60) {
                (24_000.0 * sin(2.0 * PI * 980.0 * t)).toInt().toShort()
            } else {
                0
            }
        }
        val frames = ProLipSyncAnalyzer.analyzePcm16(pcm, sr, targetFps = 30)
        assertEquals(30, frames.size)

        // Finite & bounded invariants across every frame
        for (f in frames) {
            assertTrue(f.energy.isFinite() && f.energy in 0f..1f)
            assertTrue(f.mouthOpen.isFinite() && f.mouthOpen in 0f..1f)
            assertTrue(f.mouthWidth.isFinite() && f.mouthWidth in 0.45f..1.45f)
            assertTrue(f.mouthSmile.isFinite() && f.mouthSmile in -1f..1f)
            assertTrue(f.emphasis.isFinite() && f.emphasis in 0f..1f)
        }

        // Fast attack: frame 8 (first full voiced frame after 0.25s = frame 7.5) rises sharply
        val preVoice = frames[5].mouthOpen
        val attack1 = frames[8].mouthOpen
        val attackDelta = attack1 - preVoice
        assertTrue("Attack should open mouth rapidly (delta=$attackDelta)", attackDelta > 0.40f)

        // Smooth release: after 0.60s (frame 18), mouth decays gradually across multiple frames instead of snapping to 0
        val peakOpen = frames[15].mouthOpen
        val rel1 = frames[19].mouthOpen
        val rel2 = frames[20].mouthOpen
        val relEnd = frames[29].mouthOpen
        assertTrue("First release frame should still be partially open ($rel1)", rel1 > 0.15f && rel1 < peakOpen)
        assertTrue("Release should monotonically decay ($rel2 < $rel1)", rel2 < rel1)
        assertTrue("Attack step ($attackDelta) should be faster than single-frame release drop (${peakOpen - rel1})", attackDelta > (peakOpen - rel1) * 0.8f)
        assertTrue("End of silence tail should settle near zero ($relEnd)", relEnd < 0.05f)
    }

    @Test
    fun speakerTargetingAnimatesOnlyTargetedCharacter() {
        val speakerA = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Speaker A", styleId = "char_desi_hero"))
        val speakerB = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Speaker B", styleId = "char_desi_girl"))
        val speechFrames = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(980.0, 1.0, 16_000), 16_000, 30)

        val targetedAudio = AudioTrackData(
            uri = "content://test/dialogue.wav",
            displayName = "dialogue.wav",
            durationMs = 1000L,
            volume = 1.0f,
            muted = false,
            driveAutoLipSync = true,
            lipSyncFrames = speechFrames,
            lipSyncSampleRateHz = 30,
            lipSyncTargetNodeId = speakerA.id
        )
        val targetedScene = SceneDocument(
            nodes = listOf(speakerA, speakerB),
            timeline = TimelineState(fps = 30, totalFrames = 30),
            audioTrack = targetedAudio
        )
        val evaluated = AnimationEvaluator.evaluate(targetedScene, frame = 15f)
        val stateA = evaluated.nodeStates[speakerA.id]!!
        val stateB = evaluated.nodeStates[speakerB.id]!!

        assertTrue("Targeted speaker A must animate mouth (${stateA.facialState.mouthOpen})", stateA.facialState.mouthOpen > 0.50f)
        assertEquals("Untargeted speaker B must keep mouth closed", 0f, stateB.facialState.mouthOpen, 1e-4f)

        // Clearing target (null = All Characters) drives both characters
        val allScene = targetedScene.copy(audioTrack = targetedAudio.copy(lipSyncTargetNodeId = null))
        val evalAll = AnimationEvaluator.evaluate(allScene, frame = 15f)
        assertTrue(evalAll.nodeStates[speakerA.id]!!.facialState.mouthOpen > 0.50f)
        assertTrue(evalAll.nodeStates[speakerB.id]!!.facialState.mouthOpen > 0.50f)
    }

    @Test
    fun speechHeadMotionToggleAddsSubtleHeadAndBrowMotion() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Narrator", styleId = "char_desi_hero"))
        val speechFrames = ProLipSyncAnalyzer.analyzePcm16(synthSinePcm16(950.0, 1.0, 16_000), 16_000, 30)

        val baseAudio = AudioTrackData(
            uri = "content://test/narrator.wav",
            displayName = "narrator.wav",
            durationMs = 1000L,
            volume = 1.0f,
            muted = false,
            driveAutoLipSync = true,
            lipSyncFrames = speechFrames,
            lipSyncSampleRateHz = 30,
            lipSyncSpeechHeadMotion = false
        )
        val sceneOff = SceneDocument(
            nodes = listOf(hero),
            timeline = TimelineState(fps = 30, totalFrames = 30),
            audioTrack = baseAudio
        )
        val sceneOn = sceneOff.copy(audioTrack = baseAudio.copy(lipSyncSpeechHeadMotion = true))

        val evalOff = AnimationEvaluator.evaluate(sceneOff, frame = 15f).nodeStates[hero.id]!!
        val evalOn = AnimationEvaluator.evaluate(sceneOn, frame = 15f).nodeStates[hero.id]!!

        assertTrue(
            "Speech head motion should raise brows subtly (${evalOn.facialState.browRaise} > ${evalOff.facialState.browRaise})",
            evalOn.facialState.browRaise > evalOff.facialState.browRaise + 0.05f
        )

        val headOff = evalOff.boneRotations["head"] ?: com.example.engine.model.Vec3.ZERO
        val headOn = evalOn.boneRotations["head"] ?: com.example.engine.model.Vec3.ZERO
        val headDelta = abs(headOn.x - headOff.x) + abs(headOn.y - headOff.y)
        assertTrue(
            "Speech head motion should apply subtle non-zero head bone micro-nod (delta=$headDelta deg)",
            headDelta > 0.25f && headDelta < 10.0f
        )
    }

    @Test
    fun serializerRoundTripsProLipSyncFieldsAndPreservesLegacyCompatibility() {
        val sampleFrames = listOf(
            LipSyncFrame(LipSyncViseme.SILENCE_MBP, 0.02f, 0.0f, 0.96f, 0.0f, 0.0f),
            LipSyncFrame(LipSyncViseme.AA, 0.88f, 0.91f, 1.05f, 0.05f, 0.80f),
            LipSyncFrame(LipSyncViseme.OO_UU, 0.72f, 0.68f, 0.58f, -0.05f, 0.62f),
            LipSyncFrame(LipSyncViseme.EE_II, 0.65f, 0.44f, 1.32f, 0.22f, 0.54f),
            LipSyncFrame(LipSyncViseme.FF_SS, 0.40f, 0.21f, 1.14f, 0.05f, 0.25f)
        )
        val originalAudio = AudioTrackData(
            uri = "content://test/pro.m4a",
            localCachePath = "/tmp/pro.m4a",
            displayName = "pro.m4a",
            durationMs = 2400L,
            volume = 0.85f,
            muted = false,
            driveAutoLipSync = true,
            waveformPeaks = listOf(0.1f, 0.8f, 0.5f, 0.9f),
            lipSyncFrames = sampleFrames,
            lipSyncSampleRateHz = 30,
            lipSyncSensitivity = 1.35f,
            lipSyncNoiseGate = 0.14f,
            lipSyncTargetNodeId = "hero_node_42",
            lipSyncSpeechHeadMotion = false
        )
        val doc = SceneDocument(projectName = "LipSync RoundTrip", audioTrack = originalAudio)
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredAudio = restored.audioTrack

        assertNotNull(restoredAudio)
        assertEquals(originalAudio.displayName, restoredAudio!!.displayName)
        assertEquals(originalAudio.lipSyncSampleRateHz, restoredAudio.lipSyncSampleRateHz)
        assertEquals(originalAudio.lipSyncSensitivity, restoredAudio.lipSyncSensitivity, 1e-4f)
        assertEquals(originalAudio.lipSyncNoiseGate, restoredAudio.lipSyncNoiseGate, 1e-4f)
        assertEquals(originalAudio.lipSyncTargetNodeId, restoredAudio.lipSyncTargetNodeId)
        assertFalse(restoredAudio.lipSyncSpeechHeadMotion)
        assertEquals(sampleFrames.size, restoredAudio.lipSyncFrames.size)

        for (i in sampleFrames.indices) {
            val exp = sampleFrames[i]
            val act = restoredAudio.lipSyncFrames[i]
            assertEquals("Frame $i viseme mismatch", exp.viseme, act.viseme)
            assertEquals("Frame $i energy mismatch", exp.energy, act.energy, 1e-4f)
            assertEquals("Frame $i mouthOpen mismatch", exp.mouthOpen, act.mouthOpen, 1e-4f)
            assertEquals("Frame $i mouthWidth mismatch", exp.mouthWidth, act.mouthWidth, 1e-4f)
            assertEquals("Frame $i mouthSmile mismatch", exp.mouthSmile, act.mouthSmile, 1e-4f)
            assertEquals("Frame $i emphasis mismatch", exp.emphasis, act.emphasis, 1e-4f)
        }

        // Legacy JSON without Pro Lip-Sync fields must load safely with defaults
        val legacyJson = """
            {
              "projectId": "legacy_doc",
              "projectName": "Legacy Audio Scene",
              "audioTrack": {
                "uri": "content://legacy/old.mp3",
                "displayName": "old.mp3",
                "durationMs": 3000,
                "volume": 0.9,
                "muted": false,
                "driveAutoLipSync": true,
                "waveformPeaks": [0.2, 0.7, 0.4]
              },
              "nodes": [],
              "layers": [],
              "timeline": { "fps": 30, "totalFrames": 90, "keyframes": [], "clips": [] }
            }
        """.trimIndent()
        val legacyDoc = SceneSerializer.deserializeScene(legacyJson)
        val legacyAudio = legacyDoc.audioTrack!!
        assertTrue(legacyAudio.lipSyncFrames.isEmpty())
        assertEquals(30, legacyAudio.lipSyncSampleRateHz)
        assertEquals(1.0f, legacyAudio.lipSyncSensitivity, 1e-4f)
        assertEquals(0.08f, legacyAudio.lipSyncNoiseGate, 1e-4f)
        assertNull(legacyAudio.lipSyncTargetNodeId)
        assertTrue(legacyAudio.lipSyncSpeechHeadMotion)
        assertEquals(3, legacyAudio.waveformPeaks.size)
    }

    @Test
    fun offlineWavDecoderHandlesMetadataChunksAndFeedsProLipSyncAnalyzer() {
        val sr = 16_000
        val monoPcm = synthSinePcm16(300.0, durationSec = 0.5, sampleRateHz = sr)
        // Build a valid stereo 16-bit PCM WAV with a leading JUNK chunk before fmt & data
        val wavFile = File.createTempFile("draftrig_lipsync_", ".wav")
        try {
            val dataBytes = monoPcm.size * 4 // 2 channels * 2 bytes
            val junkPayload = ByteArray(12) { 0x42 }
            val baos = ByteArrayOutputStream()
            fun writeAscii(s: String) = baos.write(s.toByteArray(Charsets.US_ASCII))
            fun writeLeInt(v: Int) {
                val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v)
                baos.write(bb.array())
            }
            fun writeLeShort(v: Int) {
                val bb = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort())
                baos.write(bb.array())
            }

            val riffSize = 4 + (8 + junkPayload.size) + (8 + 16) + (8 + dataBytes)
            writeAscii("RIFF")
            writeLeInt(riffSize)
            writeAscii("WAVE")
            writeAscii("JUNK")
            writeLeInt(junkPayload.size)
            baos.write(junkPayload)
            writeAscii("fmt ")
            writeLeInt(16)
            writeLeShort(1) // PCM
            writeLeShort(2) // Stereo
            writeLeInt(sr)
            writeLeInt(sr * 4) // Byte rate
            writeLeShort(4) // Block align
            writeLeShort(16) // Bits per sample
            writeAscii("data")
            writeLeInt(dataBytes)
            val dataBuf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (s in monoPcm) {
                dataBuf.putShort(s)
                dataBuf.putShort(s)
            }
            baos.write(dataBuf.array())
            wavFile.writeBytes(baos.toByteArray())

            val decoded = TimelineAudioManager.decodePcm16Mono(wavFile)
            assertNotNull("WAV decoder must decode stereo PCM-16 WAV with JUNK chunk", decoded)
            assertEquals(sr, decoded!!.sampleRateHz)
            assertEquals(monoPcm.size, decoded.samples.size)

            val frames = ProLipSyncAnalyzer.analyzePcm16(decoded.samples, decoded.sampleRateHz, 30)
            assertTrue("Decoded WAV should yield viseme frames", frames.size >= 14)
            assertEquals("Decoded 300 Hz WAV should classify as OO_UU", LipSyncViseme.OO_UU, frames[10].viseme)
        } finally {
            wavFile.delete()
        }
    }
}
