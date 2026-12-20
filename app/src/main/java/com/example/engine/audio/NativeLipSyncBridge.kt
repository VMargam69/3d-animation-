package com.example.engine.audio

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase F 6-viseme offline lip-sync taxonomy matching `lipsync_analyzer.h`:
 * `SIL`, `MBP`, `AO`, `EI`, `UW`, `FV`.
 */
enum class LipSync6Viseme(val label: String) {
    SIL("SIL"),
    MBP("M/B/P"),
    AO("A/O"),
    EI("E/I"),
    UW("U/W"),
    FV("F/V");

    /** Maps cleanly onto the existing 5-viseme rendering channel for full backward compatibility. */
    fun toLegacyViseme(): LipSyncViseme = when (this) {
        SIL, MBP -> LipSyncViseme.SILENCE_MBP
        AO -> LipSyncViseme.AA
        EI -> LipSyncViseme.EE_II
        UW -> LipSyncViseme.OO_UU
        FV -> LipSyncViseme.FF_SS
    }
}

@Immutable
data class LipSync6Frame(
    val viseme: LipSync6Viseme = LipSync6Viseme.SIL,
    val energy: Float = 0f,
    val mouthOpen: Float = 0f,
    val mouthWidth: Float = 0.96f,
    val mouthSmile: Float = 0f,
    val emphasis: Float = 0f
) {
    fun toLegacyFrame(): LipSyncFrame = LipSyncFrame(
        viseme = viseme.toLegacyViseme(),
        energy = energy,
        mouthOpen = mouthOpen,
        mouthWidth = mouthWidth,
        mouthSmile = mouthSmile,
        emphasis = emphasis
    )
}

/**
 * @Keep JNI bridge to C++17 `lipsync_analyzer.cpp` (`libdraftrig_native.so`).
 * Falls back to an exact pure-Kotlin mirror on JVM/Robolectric unit tests where native `.so` is absent.
 */
@Keep
object NativeLipSyncBridge {

    @Volatile
    private var nativeLoaded: Boolean? = null

    private fun ensureNativeLoaded(): Boolean {
        nativeLoaded?.let { return it }
        val ok = runCatching {
            System.loadLibrary("draftrig_native")
            true
        }.getOrDefault(false)
        nativeLoaded = ok
        return ok
    }

    @Keep
    @JvmStatic
    private external fun nativeAnalyzePcm16(
        pcmArray: ShortArray,
        sampleRateHz: Int,
        fps: Int,
        sensitivity: Float,
        noiseGate: Float
    ): FloatArray

    /**
     * Analyzes mono PCM-16 samples into 6-viseme frames (`SIL`, `M/B/P`, `A/O`, `E/I`, `U/W`, `F/V`)
     * at the requested timeline [fps] (24 / 30 / 60).
     */
    fun analyzePcm16(
        samples: ShortArray,
        sampleRateHz: Int,
        fps: Int = 30,
        sensitivity: Float = 1.0f,
        noiseGate: Float = 0.08f
    ): List<LipSync6Frame> {
        if (samples.isEmpty()) return emptyList()
        if (ensureNativeLoaded()) {
            val packed = runCatching {
                nativeAnalyzePcm16(samples, sampleRateHz, fps, sensitivity, noiseGate)
            }.getOrNull()
            if (packed != null && packed.size >= 6) {
                return unpackFrames(packed)
            }
        }
        return analyzePcm16KotlinFallback(samples, sampleRateHz, fps, sensitivity, noiseGate)
    }

    private fun unpackFrames(packed: FloatArray): List<LipSync6Frame> {
        val count = packed.size / 6
        val visemes = LipSync6Viseme.entries
        val out = ArrayList<LipSync6Frame>(count)
        for (i in 0 until count) {
            val b = i * 6
            val vOrd = packed[b].toInt().coerceIn(0, visemes.lastIndex)
            out.add(
                LipSync6Frame(
                    viseme = visemes[vOrd],
                    energy = packed[b + 1].coerceIn(0f, 1f),
                    mouthOpen = packed[b + 2].coerceIn(0f, 1f),
                    mouthWidth = packed[b + 3].coerceIn(0.45f, 1.45f),
                    mouthSmile = packed[b + 4].coerceIn(-1f, 1f),
                    emphasis = packed[b + 5].coerceIn(0f, 1f)
                )
            )
        }
        return out
    }

    /**
     * Emits smooth, noise-gated `BONE_ROTATION` keyframes onto the target character's Facial Sub-Rig
     * (`jaw` bone if present, otherwise `mouth` / `head` subtle speech nod).
     * Emits sparse transition keys rather than redundant flat frames to keep timelines lightweight.
     */
    fun generateJawKeyframes(
        targetNode: SceneNode,
        frames: List<LipSync6Frame>,
        startFrame: Int = 0,
        noiseGate: Float = 0.08f
    ): List<Keyframe> {
        if (frames.isEmpty()) return emptyList()
        val skel = targetNode.skeleton ?: return emptyList()
        val jawBone = skel.findBone("jaw") ?: skel.findBone("mouth") ?: skel.findBone("head") ?: return emptyList()
        val isHeadFallback = jawBone.id.equals("head", ignoreCase = true)
        val maxPitchDeg = if (isHeadFallback) 4.5f else 22.0f
        val safeStart = startFrame.coerceAtLeast(0)
        val out = ArrayList<Keyframe>(frames.size / 2 + 2)

        var lastEmittedPitch = -999f
        for (i in frames.indices) {
            val f = frames[i]
            val activeOpen = if (f.energy >= noiseGate * 0.8f) f.mouthOpen else 0f
            val pitch = (activeOpen * maxPitchDeg).coerceIn(0f, maxPitchDeg)
            val isEdge = i == 0 || i == frames.lastIndex
            if (isEdge || kotlin.math.abs(pitch - lastEmittedPitch) >= 1.25f) {
                lastEmittedPitch = pitch
                out.add(
                    Keyframe(
                        targetNodeId = targetNode.id,
                        targetBoneId = jawBone.id,
                        frame = safeStart + i,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(jawBone.poseRotation.x + pitch, jawBone.poseRotation.y, jawBone.poseRotation.z),
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                )
            }
        }
        return out
    }

    private class BiquadBandpass {
        private var b0 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun configure(centerHz: Float, q: Float, sampleRateHz: Float) {
            val safeSr = max(8000f, sampleRateHz)
            val fc = centerHz.coerceIn(40f, safeSr * 0.45f)
            val w0 = (2.0 * PI * (fc / safeSr)).toFloat()
            val alpha = sin(w0) / (2f * max(0.25f, q))
            val norm = 1f / (1f + alpha)
            b0 = alpha * norm
            b2 = -alpha * norm
            a1 = (-2f * cos(w0)) * norm
            a2 = (1f - alpha) * norm
            z1 = 0f
            z2 = 0f
        }

        fun step(x: Float): Float {
            val y = b0 * x + z1
            z1 = -a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    internal fun analyzePcm16KotlinFallback(
        samples: ShortArray,
        sampleRateHz: Int,
        fps: Int,
        sensitivity: Float,
        noiseGate: Float
    ): List<LipSync6Frame> {
        val safeSr = sampleRateHz.coerceIn(8000, 192000)
        val safeFps = fps.coerceIn(10, 60)
        val safeSens = sensitivity.coerceIn(0.2f, 2.5f)
        val safeGate = noiseGate.coerceIn(0f, 0.5f)
        val samplesPerFrame = safeSr.toDouble() / safeFps.toDouble()
        val frameCount = ceil(samples.size.toDouble() / samplesPerFrame).toInt().coerceIn(1, 18000)

        val bpLow = BiquadBandpass().apply { configure(380f, 1.15f, safeSr.toFloat()) }
        val bpMid = BiquadBandpass().apply { configure(1200f, 1.05f, safeSr.toFloat()) }
        val bpHigh = BiquadBandpass().apply { configure(3600f, 1.25f, safeSr.toFloat()) }

        val rawRms = FloatArray(frameCount)
        val lowE = FloatArray(frameCount)
        val midE = FloatArray(frameCount)
        val highE = FloatArray(frameCount)
        var maxRms = 1e-4f

        for (f in 0 until frameCount) {
            val start = (f * samplesPerFrame).toInt().coerceIn(0, samples.lastIndex)
            val end = ((f + 1) * samplesPerFrame).toInt().coerceIn(start + 1, samples.size)
            val invN = 1f / max(1, end - start)
            var sumAll = 0.0
            var sumLow = 0.0
            var sumMid = 0.0
            var sumHigh = 0.0
            for (i in start until end) {
                val x = samples[i] * (1f / 32768f)
                val l = bpLow.step(x)
                val m = bpMid.step(x)
                val h = bpHigh.step(x)
                sumAll += x * x
                sumLow += l * l
                sumMid += m * m
                sumHigh += h * h
            }
            val rms = sqrt((sumAll * invN).toFloat())
            rawRms[f] = rms
            lowE[f] = sqrt((sumLow * invN).toFloat())
            midE[f] = sqrt((sumMid * invN).toFloat())
            highE[f] = sqrt((sumHigh * invN).toFloat())
            if (rms > maxRms) maxRms = rms
        }

        val normScale = 1f / max(maxRms, 0.08f)
        val out = ArrayList<LipSync6Frame>(frameCount)
        var smoothEnergy = 0f
        var smoothOpen = 0f
        var smoothWidth = 0.96f
        var smoothSmile = 0f
        var prevEnergy = 0f

        for (f in 0 until frameCount) {
            val energy = (rawRms[f] * normScale * safeSens).coerceIn(0f, 1f)
            val l = lowE[f]
            val m = midE[f]
            val h = highE[f]
            val sumBands = l + m + h + 1e-6f
            val rLow = l / sumBands
            val rMid = m / sumBands
            val rHigh = h / sumBands

            val viseme: LipSync6Viseme
            var targetOpen = 0f
            var targetWidth = 0.96f
            var targetSmile = 0f

            when {
                energy < safeGate -> {
                    viseme = LipSync6Viseme.SIL
                }
                energy < safeGate + 0.08f && rLow > 0.56f && rHigh < 0.22f -> {
                    viseme = LipSync6Viseme.MBP
                    targetOpen = 0.06f * energy
                    targetWidth = 0.90f
                    targetSmile = -0.05f
                }
                rHigh > 0.42f -> {
                    viseme = LipSync6Viseme.FV
                    targetOpen = (0.18f + energy * 0.22f).coerceIn(0f, 0.45f)
                    targetWidth = 1.12f
                    targetSmile = 0.14f
                }
                rLow > 0.50f && rMid < 0.36f -> {
                    viseme = LipSync6Viseme.UW
                    targetOpen = (0.28f + energy * 0.34f).coerceIn(0f, 0.65f)
                    targetWidth = 0.62f
                    targetSmile = -0.10f
                }
                rMid > 0.36f && rLow >= 0.22f && rHigh < 0.35f -> {
                    viseme = LipSync6Viseme.AO
                    targetOpen = (0.45f + energy * 0.55f).coerceIn(0f, 1f)
                    targetWidth = 1.02f
                    targetSmile = 0.08f
                }
                else -> {
                    viseme = LipSync6Viseme.EI
                    targetOpen = (0.24f + energy * 0.42f).coerceIn(0f, 0.72f)
                    targetWidth = 1.32f
                    targetSmile = 0.34f
                }
            }

            val atkOpen = if (targetOpen > smoothOpen) 0.58f else 0.34f
            smoothOpen += (targetOpen - smoothOpen) * atkOpen
            smoothWidth += (targetWidth - smoothWidth) * 0.42f
            smoothSmile += (targetSmile - smoothSmile) * 0.36f
            smoothEnergy += (energy - smoothEnergy) * (if (energy > smoothEnergy) 0.65f else 0.35f)
            val rise = max(0f, energy - prevEnergy)
            val emphasis = (rise * 2.2f + energy * 0.35f).coerceIn(0f, 1f)
            prevEnergy = energy

            out.add(
                LipSync6Frame(
                    viseme = viseme,
                    energy = smoothEnergy,
                    mouthOpen = if (smoothEnergy < safeGate * 0.65f) 0f else smoothOpen.coerceIn(0f, 1f),
                    mouthWidth = smoothWidth.coerceIn(0.45f, 1.45f),
                    mouthSmile = smoothSmile.coerceIn(-1f, 1f),
                    emphasis = emphasis
                )
            )
        }
        return out
    }
}
