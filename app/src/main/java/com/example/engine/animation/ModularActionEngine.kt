package com.example.engine.animation

import com.example.engine.model.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Layered 5-channel Bone-Mask Animation Blender for DraftRig 3D.
 * Evaluates Speaking, Eyeblink, Expression/Head, Hand/Upper-Body, and Leg/Lower-Body
 * simultaneously with strict bone-mask separation, seamless integer-harmonic looping,
 * continuous cumulative eyeblink scheduling, eyeWide propagation, and anatomical joint clamping.
 */
object ModularActionEngine {

    const val MODULAR_CLIP_PREFIX = "modular:"

    val EXPRESSION_MASK: Set<String> = setOf("head")
    val HAND_MASK: Set<String> = setOf("spine", "l_upper_arm", "l_forearm", "r_upper_arm", "r_forearm")
    val LEG_MASK: Set<String> = setOf("hips", "l_thigh", "l_shin", "r_thigh", "r_shin")

    // Deterministic cumulative blink schedule (intervals in [2.7s, 4.2s], sum = 20.2s).
    // Guarantees C^0 continuity with zero phase jumps, zero cut-offs, and zero double-blinks across 0s..+inf.
    private val BLINK_STARTS = floatArrayOf(0.0f, 3.1f, 7.3f, 10.0f, 13.7f, 16.6f)
    private const val BLINK_MACRO_PERIOD = 20.2f
    private const val BLINK_DURATION = 0.17f

    fun isModularClipPresetId(presetId: String): Boolean = presetId.startsWith(MODULAR_CLIP_PREFIX)

    fun encodeSelection(selection: ModularControlSelection): String {
        val tokens = mutableListOf<String>()
        tokens += "spk=${selection.speakingMode.name}"
        tokens += "blk=${selection.eyeblinkMode.name}"
        selection.expressionId?.takeIf { it.isNotBlank() }?.let { tokens += "exp=$it" }
        selection.handPartId?.takeIf { it.isNotBlank() }?.let { tokens += "hand=$it" }
        selection.legPartId?.takeIf { it.isNotBlank() }?.let { tokens += "leg=$it" }
        val spd = selection.speed.coerceIn(0.5f, 2.0f)
        val inten = selection.intensity.coerceIn(0.5f, 1.5f)
        val xfd = selection.crossFadeSec.coerceIn(0.0f, 0.5f)
        if (abs(spd - 1.0f) > 0.005f) tokens += String.format(Locale.US, "spd=%.2f", spd)
        if (abs(inten - 1.0f) > 0.005f) tokens += String.format(Locale.US, "int=%.2f", inten)
        if (abs(xfd - 0.2f) > 0.005f) tokens += String.format(Locale.US, "xfd=%.2f", xfd)
        return MODULAR_CLIP_PREFIX + tokens.joinToString("|")
    }

    fun decodeSelection(presetId: String, durationFrames: Int = 90): ModularControlSelection? {
        if (!isModularClipPresetId(presetId)) return null
        val payload = presetId.removePrefix(MODULAR_CLIP_PREFIX)
        var spk = SpeakingMode.NO
        var blk = EyeblinkMode.ENABLE
        var exp: String? = null
        var hand: String? = null
        var leg: String? = null
        var spd = 1.0f
        var inten = 1.0f
        var xfd = 0.2f
        payload.split("|").forEach { entry ->
            val idx = entry.indexOf('=')
            if (idx <= 0) return@forEach
            val key = entry.substring(0, idx)
            val value = entry.substring(idx + 1)
            when (key) {
                "spk" -> spk = runCatching { SpeakingMode.valueOf(value) }.getOrDefault(SpeakingMode.NO)
                "blk" -> blk = runCatching { EyeblinkMode.valueOf(value) }.getOrDefault(EyeblinkMode.ENABLE)
                "exp" -> exp = value.takeIf { it.isNotBlank() }
                "hand" -> hand = value.takeIf { it.isNotBlank() }
                "leg" -> leg = value.takeIf { it.isNotBlank() }
                "spd" -> spd = (value.toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 2.0f)
                "int" -> inten = (value.toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 1.5f)
                "xfd" -> xfd = (value.toFloatOrNull() ?: 0.2f).coerceIn(0.0f, 0.5f)
            }
        }
        return ModularControlSelection(
            speakingMode = spk,
            eyeblinkMode = blk,
            expressionId = exp,
            handPartId = hand,
            legPartId = leg,
            durationFrames = durationFrames,
            speed = spd,
            intensity = inten,
            crossFadeSec = xfd
        )
    }

    /**
     * Quantizes any non-zero loop frequency to a positive integer harmonic so
     * sin(phase * 2π * h) wraps seamlessly at phase = 0.0 and phase = 1.0 without pops.
     */
    internal fun harmonicFreq(raw: Float): Float {
        if (!raw.isFinite() || abs(raw) < 0.001f) return 0f
        return raw.roundToInt().coerceAtLeast(1).toFloat()
    }

    /**
     * Evaluates a single bone curve smoothly at normalized loop phase [0, 1).
     * Uses integer harmonics to guarantee exact loop wraparound |f(0.0) - f(1.0)| == 0.
     */
    fun evaluateCurve(curve: BoneMotionCurve, phase: Float): Vec3 {
        val normPhase = ((phase % 1f) + 1f) % 1f
        val tau = (2.0 * PI).toFloat()
        val h1 = harmonicFreq(curve.freq)
        val h2 = harmonicFreq(curve.freq2)

        val a1 = normPhase * tau * h1 + Math.toRadians(curve.phaseDeg.toDouble()).toFloat()
        val s1 = sin(a1)
        val a2 = normPhase * tau * h2 + Math.toRadians(curve.phase2Deg.toDouble()).toFloat()
        val s2 = sin(a2)

        var rx = curve.base.x + curve.amp.x * s1 + curve.amp2.x * s2
        val ry = curve.base.y + curve.amp.y * s1 + curve.amp2.y * s2
        val rz = curve.base.z + curve.amp.z * s1 + curve.amp2.z * s2
        if (curve.clampPositiveX) {
            rx = rx.coerceAtLeast(0f)
        }
        return Vec3(rx, ry, rz)
    }

    /**
     * Clamps a canonical bone's Euler XYZ degrees to safe human anatomical limits so no
     * combination of Expression + Hand + Leg (even at 150% intensity) can invert elbows, knees, or necks.
     */
    fun clampAnatomicalBoneRotation(canonicalBoneId: String, rot: Vec3): Vec3 {
        val fx = if (rot.x.isFinite()) rot.x else 0f
        val fy = if (rot.y.isFinite()) rot.y else 0f
        val fz = if (rot.z.isFinite()) rot.z else 0f
        return when (canonicalBoneId) {
            "head" -> Vec3(fx.coerceIn(-48f, 48f), fy.coerceIn(-70f, 70f), fz.coerceIn(-38f, 38f))
            "spine" -> Vec3(fx.coerceIn(-35f, 55f), fy.coerceIn(-50f, 50f), fz.coerceIn(-32f, 32f))
            "hips" -> Vec3(fx.coerceIn(-40f, 45f), fy.coerceIn(-55f, 55f), fz.coerceIn(-35f, 35f))
            "l_upper_arm", "r_upper_arm" -> Vec3(fx.coerceIn(-165f, 75f), fy.coerceIn(-75f, 75f), fz.coerceIn(-110f, 110f))
            // Forearm flexion is negative X; prevent hyper-extension past +8° or folding past -145°
            "l_forearm", "r_forearm" -> Vec3(fx.coerceIn(-145f, 8f), fy.coerceIn(-45f, 45f), fz.coerceIn(-75f, 75f))
            "l_thigh", "r_thigh" -> Vec3(fx.coerceIn(-125f, 65f), fy.coerceIn(-55f, 55f), fz.coerceIn(-65f, 65f))
            // Knee flexion is strictly positive X [0°, 145°]; never bends backward
            "l_shin", "r_shin" -> Vec3(fx.coerceIn(0f, 145f), fy.coerceIn(-35f, 35f), fz.coerceIn(-35f, 35f))
            else -> Vec3(fx.coerceIn(-170f, 170f), fy.coerceIn(-170f, 170f), fz.coerceIn(-170f, 170f))
        }
    }

    /**
     * Evaluates all 5 independent channels simultaneously with bone-mask isolation,
     * fine-tune intensity scaling, seamless integer-harmonic looping, and anatomical joint clamping.
     *
     * @param selection Combined 5-channel modular control configuration
     * @param phase Normalized loop phase [0, 1) within the clip cycle
     * @param timeSec Elapsed playback time in seconds (drives natural blink timing & speaking cadence)
     */
    fun evaluate(
        selection: ModularControlSelection,
        phase: Float,
        timeSec: Float
    ): ModularEvaluationResult {
        val normPhase = ((phase % 1f) + 1f) % 1f
        val tau = (2.0 * PI).toFloat()
        val intensity = selection.intensity.coerceIn(0.5f, 1.5f)
        val bones = LinkedHashMap<String, Vec3>()

        // 1. LEG / LOWER-BODY CHANNEL (strictly writes LEG_MASK + hip translation delta)
        var hipDelta = Vec3.ZERO
        val legPreset = selection.legPartId?.let { ModularPresetCatalog.byId(it) }
        if (legPreset != null && legPreset.channel == ModularChannel.LEG_PART) {
            val bobHarmonic = harmonicFreq(legPreset.hipBobFreq)
            // abs(sin(normPhase * PI * integer)) is guaranteed 0 at both phase=0 and phase=1
            val bobY = (legPreset.hipOffsetY + abs(sin(normPhase * PI.toFloat() * bobHarmonic)) * legPreset.hipBobAmp) * intensity
            val swayX = sin(normPhase * tau) * legPreset.hipSwayX * intensity
            hipDelta = Vec3(swayX, bobY, 0f)

            val hipsBase = Vec3(
                legPreset.hipPitchX,
                legPreset.hipYawY * sin(normPhase * tau),
                legPreset.hipTiltZ * sin(normPhase * tau)
            )
            val hipsCurve = legPreset.boneCurves["hips"]
            val rawHips = (if (hipsCurve != null) hipsBase + evaluateCurve(hipsCurve, normPhase) else hipsBase) * intensity
            bones["hips"] = clampAnatomicalBoneRotation("hips", rawHips)

            for (boneId in LEG_MASK) {
                if (boneId == "hips") continue
                legPreset.boneCurves[boneId]?.let { curve ->
                    val scaled = evaluateCurve(curve, normPhase) * intensity
                    bones[boneId] = clampAnatomicalBoneRotation(boneId, scaled)
                }
            }
        }

        // 2. HAND / UPPER-BODY CHANNEL (strictly writes HAND_MASK; never touches legs or head)
        val handPreset = selection.handPartId?.let { ModularPresetCatalog.byId(it) }
        if (handPreset != null && handPreset.channel == ModularChannel.HAND_PART) {
            for (boneId in HAND_MASK) {
                handPreset.boneCurves[boneId]?.let { curve ->
                    val scaled = evaluateCurve(curve, normPhase) * intensity
                    bones[boneId] = clampAnatomicalBoneRotation(boneId, scaled)
                }
            }
        }

        // 3. EXPRESSION / HEAD CHANNEL (writes EXPRESSION_MASK + subtle additive spine reaction + facial state)
        val exprPreset = selection.expressionId?.let { ModularPresetCatalog.byId(it) }
        val facialProfile = exprPreset?.takeIf { it.channel == ModularChannel.EXPRESSION }?.facial
        var facialState = FacialAnimationState(active = true)

        if (facialProfile != null) {
            val intCycleFreq = harmonicFreq(facialProfile.cycleFreq)
            val ePhase = normPhase * tau * intCycleFreq
            val slowPhase = normPhase * tau * maxOf(1f, (intCycleFreq * 0.5f).roundToInt().toFloat())
            val headCurve = exprPreset.boneCurves["head"]
            val rawHeadRot = if (headCurve != null) {
                evaluateCurve(headCurve, normPhase) * intensity
            } else {
                Vec3(
                    facialProfile.headPitchX + sin(ePhase) * facialProfile.headNodAmp,
                    facialProfile.headYawY + sin(slowPhase) * facialProfile.headShakeAmp,
                    facialProfile.headTiltZ + cos(slowPhase) * facialProfile.headRollAmp
                ) * intensity
            }
            bones["head"] = clampAnatomicalBoneRotation("head", rawHeadRot)

            // Subtle upper-chest emotional reaction added softly without overriding Hand Part spine twist
            val chestPitch = (facialProfile.chestReactPitch + sin(ePhase) * facialProfile.chestReactAmp) * intensity
            if (abs(chestPitch) > 0.01f) {
                val existingSpine = bones["spine"] ?: Vec3.ZERO
                bones["spine"] = clampAnatomicalBoneRotation("spine", existingSpine + Vec3(chestPitch * 0.35f, 0f, 0f))
            }

            val exprPulse = if (facialProfile.talkingPulse > 0.01f) {
                (0.5f + 0.5f * sin(normPhase * tau * 3f)) * facialProfile.talkingPulse
            } else 0f

            val dynamicLookX = (facialProfile.eyeLookX + sin(slowPhase) * (if (facialProfile.headShakeAmp > 8f) 0.35f else 0.05f))
                .coerceIn(-1f, 1f)

            facialState = FacialAnimationState(
                active = true,
                blinkAmount = 0f,
                mouthOpen = ((facialProfile.mouthOpenBase + exprPulse) * intensity).coerceIn(0f, 1f),
                mouthSmile = (facialProfile.mouthSmile * intensity).coerceIn(-1f, 1f),
                mouthWidth = facialProfile.mouthWidth.coerceIn(0.45f, 1.45f),
                browTilt = (facialProfile.browTilt * intensity).coerceIn(-1f, 1f),
                browRaise = (facialProfile.browRaise * intensity).coerceIn(-1f, 1f),
                eyeLookX = dynamicLookX,
                eyeLookY = facialProfile.eyeLookY.coerceIn(-1f, 1f),
                eyeSquint = (facialProfile.eyeSquint * intensity).coerceIn(0f, 1f),
                eyeWide = (facialProfile.eyeWide * intensity).coerceIn(0f, 1f)
            )
        }

        // 4. EYEBLINK CHANNEL (independent continuous deterministic periodic blink / open / closed)
        val blink = evaluateEyeblink(selection.eyeblinkMode, timeSec)
        facialState = facialState.copy(
            active = true,
            blinkAmount = blink
        )

        // 5. SPEAKING CHANNEL (independent lip-sync / continuous talk / silent)
        val (speakOpen, speakWidthMod) = evaluateSpeaking(selection.speakingMode, timeSec, normPhase)
        val combinedMouthOpen = when (selection.speakingMode) {
            SpeakingMode.NO -> facialState.mouthOpen
            SpeakingMode.YES -> (facialState.mouthOpen * 0.25f + speakOpen * 0.85f).coerceIn(0f, 1f)
            SpeakingMode.AUTO_LIP_SYNC -> (facialState.mouthOpen * 0.3f + speakOpen * 0.78f).coerceIn(0f, 1f)
        }
        val combinedMouthWidth = (facialState.mouthWidth * speakWidthMod).coerceIn(0.45f, 1.45f)
        facialState = facialState.copy(
            mouthOpen = combinedMouthOpen,
            mouthWidth = combinedMouthWidth
        )

        return ModularEvaluationResult(
            hipDelta = hipDelta,
            boneRotations = bones,
            facialState = facialState
        )
    }

    /**
     * Natural periodic blinking every 2.7s to 4.2s using a continuous cumulative timestamp schedule.
     * Rapid close (~65ms) and smooth open (~105ms), with zero phase jumps or double-blinks at any timestamp.
     */
    fun evaluateEyeblink(mode: EyeblinkMode, timeSec: Float): Float = when (mode) {
        EyeblinkMode.DISABLE -> 0f
        EyeblinkMode.EYE_CLOSED -> 1f
        EyeblinkMode.ENABLE -> {
            val safeT = if (timeSec.isFinite()) timeSec.coerceAtLeast(0f) else 0f
            val cycleT = safeT % BLINK_MACRO_PERIOD
            var blinkValue = 0f
            for (i in BLINK_STARTS.indices) {
                val localT = cycleT - BLINK_STARTS[i]
                if (localT >= 0f && localT < BLINK_DURATION) {
                    val u = localT / BLINK_DURATION
                    // Fast close (0..0.38), smooth open (0.38..1.0); exact 0 at u=0 and u=1
                    blinkValue = if (u < 0.38f) {
                        val k = u / 0.38f
                        k * k
                    } else {
                        val k = (1f - u) / 0.62f
                        k * k * (3f - 2f * k)
                    }
                    break
                }
            }
            blinkValue.coerceIn(0f, 1f)
        }
    }

    /**
     * Procedural speech syllable envelope for AUTO_LIP_SYNC and YES modes.
     * Returns Pair(mouthOpen [0..1], mouthWidthMultiplier [0.8..1.18]).
     */
    fun evaluateSpeaking(mode: SpeakingMode, timeSec: Float, phase: Float): Pair<Float, Float> = when (mode) {
        SpeakingMode.NO -> 0f to 1f
        SpeakingMode.YES -> {
            // Continuous lively talking jaw cycle (~4.2 syllables/sec)
            val s1 = abs(sin(timeSec * 12.8f))
            val s2 = 0.5f + 0.5f * sin(timeSec * 5.7f + 0.6f)
            val open = (0.14f + s1 * 0.62f * (0.55f + 0.45f * s2)).coerceIn(0f, 1f)
            val width = 0.88f + 0.24f * (0.5f + 0.5f * cos(timeSec * 8.4f))
            open to width
        }
        SpeakingMode.AUTO_LIP_SYNC -> {
            // Natural phrased speaking with brief breath pauses synced seamlessly (integer harmonic = 2) to clip rhythm
            val normPhase = ((phase % 1f) + 1f) % 1f
            val phraseGate = (0.5f + 0.5f * sin(normPhase * (2.0 * PI).toFloat() * 2f + 0.4f))
            val activeSpeech = ((phraseGate - 0.22f) / 0.78f).coerceIn(0f, 1f)
            val syllable = abs(sin(timeSec * 14.5f)) * (0.6f + 0.4f * sin(timeSec * 6.3f))
            val open = (activeSpeech * (0.18f + 0.76f * syllable)).coerceIn(0f, 1f)
            val width = 0.85f + 0.28f * activeSpeech * (0.5f + 0.5f * cos(timeSec * 9.2f))
            open to width
        }
    }

    fun blendResults(a: ModularEvaluationResult, b: ModularEvaluationResult, weightB: Float): ModularEvaluationResult {
        val t = smoothStep(weightB.coerceIn(0f, 1f))
        val hip = Vec3.lerp(a.hipDelta, b.hipDelta, t)
        val mergedBones = LinkedHashMap<String, Vec3>()
        val keys = (a.boneRotations.keys + b.boneRotations.keys)
        for (k in keys) {
            val va = a.boneRotations[k] ?: Vec3.ZERO
            val vb = b.boneRotations[k] ?: Vec3.ZERO
            mergedBones[k] = clampAnatomicalBoneRotation(k, Vec3.lerp(va, vb, t))
        }
        val facial = FacialAnimationState.lerp(a.facialState, b.facialState, t)
        return ModularEvaluationResult(hip, mergedBones, facial)
    }

    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
