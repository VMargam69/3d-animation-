package com.example.engine.audio

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class LipSyncViseme {
    SILENCE_MBP,
    AA,
    OO_UU,
    EE_II,
    FF_SS
}

@Immutable
data class LipSyncFrame(
    val viseme: LipSyncViseme = LipSyncViseme.SILENCE_MBP,
    val energy: Float = 0f,
    val mouthOpen: Float = 0f,
    val mouthWidth: Float = 0.96f,
    val mouthSmile: Float = 0f,
    val emphasis: Float = 0f
)

/**
 * 100% Offline Pure-Kotlin Acoustic Formant & Viseme Lip-Sync DSP Analyzer.
 *
 * Extracts frame-accurate (30 Hz default) RMS energy, Zero-Crossing Rate (ZCR), and multi-band
 * spectral formant energies via constant-peak 2nd-order Biquad bandpass filters, classifies each
 * window into 5 cartoon visemes ([LipSyncViseme]), and applies asymmetric attack/release
 * co-articulation smoothing for natural mouth animation with zero external dependencies.
 */
object ProLipSyncAnalyzer {

    const val DEFAULT_FPS = 30
    const val MAX_FRAMES = 9_000 // ~5 minutes at 30 Hz
    private const val MIN_SPEECH_REF_RMS = 0.04f
    private const val SILENCE_ENERGY_FLOOR = 0.08f
    private const val ATTACK_ALPHA = 0.65f
    private const val RELEASE_ALPHA = 0.32f
    private const val SHAPE_ALPHA = 0.50f
    private const val EMPHASIS_ATTACK = 0.42f
    private const val EMPHASIS_RELEASE = 0.22f

    private class BiquadBandpass(centerHz: Float, q: Float, sampleRateHz: Int) {
        private val b0: Float
        private val b1: Float
        private val b2: Float
        private val a1: Float
        private val a2: Float
        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        init {
            val fs = sampleRateHz.coerceAtLeast(8_000).toDouble()
            val fc = centerHz.toDouble().coerceIn(60.0, fs * 0.44)
            val w0 = 2.0 * PI * fc / fs
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q.toDouble().coerceAtLeast(0.35))
            val a0 = 1.0 + alpha
            // RBJ constant 0 dB peak gain bandpass
            b0 = (alpha / a0).toFloat()
            b1 = 0f
            b2 = (-alpha / a0).toFloat()
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = if (y.isFinite()) y else 0f
            return y1
        }
    }

    /**
     * Analyzes mono PCM-16 audio samples at [sampleRateHz] into [targetFps] viseme frames.
     */
    fun analyzePcm16(
        samples: ShortArray,
        sampleRateHz: Int,
        targetFps: Int = DEFAULT_FPS
    ): List<LipSyncFrame> {
        if (samples.isEmpty()) return emptyList()
        val safeFs = sampleRateHz.coerceIn(8_000, 96_000)
        val safeFps = targetFps.coerceIn(10, 60)
        val frameCount = ((samples.size.toLong() * safeFps.toLong() + safeFs.toLong() - 1L) / safeFs.toLong())
            .toInt()
            .coerceIn(1, MAX_FRAMES)

        // 4 constant-peak acoustic formant bandpass filters:
        // Low (O/U fundamental+F1: ~200-600 Hz), MidLow (A/AA F1/F2: ~650-1350 Hz),
        // MidHigh (E/I F2: ~1300-2600 Hz), High (F/V/S/Sh sibilants: ~3000-6500 Hz)
        val bpLow = BiquadBandpass(centerHz = 340f, q = 0.85f, sampleRateHz = safeFs)
        val bpMidLow = BiquadBandpass(centerHz = 1000f, q = 1.10f, sampleRateHz = safeFs)
        val bpMidHigh = BiquadBandpass(centerHz = 1750f, q = 1.10f, sampleRateHz = safeFs)
        val bpHigh = BiquadBandpass(centerHz = 4400f, q = 1.05f, sampleRateHz = safeFs)

        val rmsArr = FloatArray(frameCount)
        val zcrArr = FloatArray(frameCount)
        val lowArr = FloatArray(frameCount)
        val midLowArr = FloatArray(frameCount)
        val midHighArr = FloatArray(frameCount)
        val highArr = FloatArray(frameCount)

        for (f in 0 until frameCount) {
            val start = ((f.toLong() * safeFs.toLong()) / safeFps.toLong()).toInt().coerceIn(0, samples.lastIndex)
            val end = (((f + 1).toLong() * safeFs.toLong()) / safeFps.toLong()).toInt().coerceIn(start + 1, samples.size)
            val count = (end - start).coerceAtLeast(1)

            var sumSq = 0.0
            var lowSq = 0.0
            var midLowSq = 0.0
            var midHighSq = 0.0
            var highSq = 0.0
            var zeroCrossings = 0
            var prevSample = 0f

            for (i in start until end) {
                val x = samples[i] / 32768.0f
                sumSq += (x * x).toDouble()
                if (i > start && ((x >= 0f && prevSample < 0f) || (x < 0f && prevSample >= 0f))) {
                    zeroCrossings++
                }
                prevSample = x

                val yLow = bpLow.process(x)
                val yMidLow = bpMidLow.process(x)
                val yMidHigh = bpMidHigh.process(x)
                val yHigh = bpHigh.process(x)

                lowSq += (yLow * yLow).toDouble()
                midLowSq += (yMidLow * yMidLow).toDouble()
                midHighSq += (yMidHigh * yMidHigh).toDouble()
                highSq += (yHigh * yHigh).toDouble()
            }

            val invN = 1.0 / count.toDouble()
            rmsArr[f] = sqrt(sumSq * invN).toFloat()
            zcrArr[f] = zeroCrossings.toFloat() / (count - 1).coerceAtLeast(1).toFloat()
            lowArr[f] = sqrt(lowSq * invN).toFloat()
            midLowArr[f] = sqrt(midLowSq * invN).toFloat()
            midHighArr[f] = sqrt(midHighSq * invN).toFloat()
            highArr[f] = sqrt(highSq * invN).toFloat()
        }

        // Normalize against 95th-percentile speech energy while preventing silence amplification
        val sortedRms = rmsArr.copyOf().apply { sort() }
        val p95Index = ((frameCount - 1) * 0.95f).toInt().coerceIn(0, frameCount - 1)
        val refRms = maxOf(sortedRms[p95Index], MIN_SPEECH_REF_RMS)

        val result = ArrayList<LipSyncFrame>(frameCount)
        var smoothOpen = 0f
        var smoothWidth = 0.96f
        var smoothSmile = 0f
        var smoothEmphasis = 0f

        for (f in 0 until frameCount) {
            val normEnergy = (rmsArr[f] / refRms).coerceIn(0f, 1f)
            val zcrFreqHz = zcrArr[f] * safeFs * 0.5f

            val eLow = lowArr[f]
            val eMidLow = midLowArr[f]
            val eMidHigh = midHighArr[f]
            val eHigh = highArr[f]
            val bandSum = (eLow + eMidLow + eMidHigh + eHigh).coerceAtLeast(1e-6f)

            val lowShare = eLow / bandSum
            val midHighShare = eMidHigh / bandSum
            val highShare = eHigh / bandSum

            val viseme: LipSyncViseme
            val targetOpen: Float
            val targetWidth: Float
            val targetSmile: Float

            if (normEnergy < SILENCE_ENERGY_FLOOR) {
                viseme = LipSyncViseme.SILENCE_MBP
                targetOpen = 0f
                targetWidth = 0.96f
                targetSmile = 0f
            } else {
                // High-frequency fricatives / sibilants ("F", "V", "S", "Sh", "Th")
                val isSibilant = highShare >= 0.42f || (zcrFreqHz >= 3100f && highShare >= 0.28f)
                // Low-formant rounded vowels ("O", "U", "OO")
                val isRounded = !isSibilant && lowShare >= 0.44f && eLow >= eMidLow * 1.12f && eLow >= eMidHigh * 1.15f && zcrFreqHz < 1200f
                // High-mid spread vowels ("E", "I", "EE")
                val isSpread = !isSibilant && !isRounded &&
                    (midHighShare >= 0.36f || (eMidHigh >= eMidLow * 1.15f && eMidHigh >= eLow * 1.10f))

                when {
                    isSibilant -> {
                        viseme = LipSyncViseme.FF_SS
                        targetOpen = (0.16f + 0.12f * normEnergy).coerceIn(0.16f, 0.28f)
                        targetWidth = 1.14f
                        targetSmile = 0.05f
                    }
                    isRounded -> {
                        viseme = LipSyncViseme.OO_UU
                        targetOpen = (0.50f + 0.25f * normEnergy).coerceIn(0.50f, 0.75f)
                        targetWidth = (0.66f - 0.12f * normEnergy).coerceIn(0.54f, 0.66f)
                        targetSmile = -0.05f
                    }
                    isSpread -> {
                        viseme = LipSyncViseme.EE_II
                        targetOpen = (0.32f + 0.20f * normEnergy).coerceIn(0.32f, 0.52f)
                        targetWidth = (1.24f + 0.14f * normEnergy).coerceIn(1.24f, 1.38f)
                        targetSmile = 0.22f
                    }
                    else -> {
                        viseme = LipSyncViseme.AA
                        targetOpen = (0.75f + 0.25f * normEnergy).coerceIn(0.75f, 1.0f)
                        targetWidth = 1.05f
                        targetSmile = 0.05f
                    }
                }
            }

            // Asymmetric attack/release co-articulation smoothing
            val openAlpha = if (targetOpen > smoothOpen) ATTACK_ALPHA else RELEASE_ALPHA
            smoothOpen = (smoothOpen + (targetOpen - smoothOpen) * openAlpha).coerceIn(0f, 1f)
            smoothWidth = (smoothWidth + (targetWidth - smoothWidth) * SHAPE_ALPHA).coerceIn(0.45f, 1.45f)
            smoothSmile = (smoothSmile + (targetSmile - smoothSmile) * SHAPE_ALPHA).coerceIn(-1f, 1f)

            val rawEmphasis = if (viseme == LipSyncViseme.SILENCE_MBP) {
                0f
            } else {
                ((normEnergy - 0.18f) / 0.82f).coerceIn(0f, 1f)
            }
            val empAlpha = if (rawEmphasis > smoothEmphasis) EMPHASIS_ATTACK else EMPHASIS_RELEASE
            smoothEmphasis = (smoothEmphasis + (rawEmphasis - smoothEmphasis) * empAlpha).coerceIn(0f, 1f)

            // Snap near-zero silence cleanly to 0f so silence gates produce exact 0f mouthOpen
            val finalOpen = if (viseme == LipSyncViseme.SILENCE_MBP && smoothOpen < 0.015f) 0f else smoothOpen

            result.add(
                LipSyncFrame(
                    viseme = viseme,
                    energy = normEnergy,
                    mouthOpen = finalOpen,
                    mouthWidth = smoothWidth,
                    mouthSmile = smoothSmile,
                    emphasis = smoothEmphasis
                )
            )
        }

        return result
    }
}
