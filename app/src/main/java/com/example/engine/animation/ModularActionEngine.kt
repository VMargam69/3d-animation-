package com.example.engine.animation

import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Layered 5-channel Bone-Mask Animation Blender for DraftRig 3D.
 * Evaluates Speaking, Eyeblink, Expression/Head, Hand/Upper-Body, and Leg/Lower-Body
 * simultaneously with strict bone-mask separation so mixing presets never overwrites another channel.
 */
object ModularActionEngine {

    const val MODULAR_CLIP_PREFIX = "modular:"

    val EXPRESSION_MASK: Set<String> = setOf("head")
    val HAND_MASK: Set<String> = setOf("spine", "l_upper_arm", "l_forearm", "r_upper_arm", "r_forearm")
    val LEG_MASK: Set<String> = setOf("hips", "l_thigh", "l_shin", "r_thigh", "r_shin")

    fun isModularClipPresetId(presetId: String): Boolean = presetId.startsWith(MODULAR_CLIP_PREFIX)

    fun encodeSelection(selection: ModularControlSelection): String {
        val tokens = mutableListOf<String>()
        tokens += "spk=${selection.speakingMode.name}"
        tokens += "blk=${selection.eyeblinkMode.name}"
        selection.expressionId?.takeIf { it.isNotBlank() }?.let { tokens += "exp=$it" }
        selection.handPartId?.takeIf { it.isNotBlank() }?.let { tokens += "hand=$it" }
        selection.legPartId?.takeIf { it.isNotBlank() }?.let { tokens += "leg=$it" }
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
            }
        }
        return ModularControlSelection(
            speakingMode = spk,
            eyeblinkMode = blk,
            expressionId = exp,
            handPartId = hand,
            legPartId = leg,
            durationFrames = durationFrames
        )
    }

    /**
     * Evaluates a single bone curve smoothly at normalized loop phase [0, 1).
     */
    fun evaluateCurve(curve: BoneMotionCurve, phase: Float): Vec3 {
        val tau = (2.0 * PI).toFloat()
        val a1 = phase * tau * curve.freq + Math.toRadians(curve.phaseDeg.toDouble()).toFloat()
        val s1 = sin(a1)
        val a2 = phase * tau * curve.freq2 + Math.toRadians(curve.phase2Deg.toDouble()).toFloat()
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
     * Evaluates all 5 independent channels simultaneously with bone-mask isolation.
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
        val bones = LinkedHashMap<String, Vec3>()

        // 1. LEG / LOWER-BODY CHANNEL (strictly writes LEG_MASK + hip translation delta)
        var hipDelta = Vec3.ZERO
        val legPreset = selection.legPartId?.let { ModularPresetCatalog.byId(it) }
        if (legPreset != null && legPreset.channel == ModularChannel.LEG_PART) {
            val bobAngle = normPhase * tau * legPreset.hipBobFreq
            val bobY = legPreset.hipOffsetY + abs(sin(bobAngle * 0.5f)) * legPreset.hipBobAmp
            val swayX = sin(normPhase * tau) * legPreset.hipSwayX
            hipDelta = Vec3(swayX, bobY, 0f)

            val hipsBase = Vec3(
                legPreset.hipPitchX,
                legPreset.hipYawY * sin(normPhase * tau),
                legPreset.hipTiltZ * sin(normPhase * tau)
            )
            val hipsCurve = legPreset.boneCurves["hips"]
            bones["hips"] = if (hipsCurve != null) hipsBase + evaluateCurve(hipsCurve, normPhase) else hipsBase

            for (boneId in LEG_MASK) {
                if (boneId == "hips") continue
                legPreset.boneCurves[boneId]?.let { curve ->
                    bones[boneId] = evaluateCurve(curve, normPhase)
                }
            }
        }

        // 2. HAND / UPPER-BODY CHANNEL (strictly writes HAND_MASK; never touches legs or head)
        val handPreset = selection.handPartId?.let { ModularPresetCatalog.byId(it) }
        if (handPreset != null && handPreset.channel == ModularChannel.HAND_PART) {
            for (boneId in HAND_MASK) {
                handPreset.boneCurves[boneId]?.let { curve ->
                    bones[boneId] = evaluateCurve(curve, normPhase)
                }
            }
        }

        // 3. EXPRESSION / HEAD CHANNEL (writes EXPRESSION_MASK + subtle additive spine reaction + facial state)
        val exprPreset = selection.expressionId?.let { ModularPresetCatalog.byId(it) }
        val facialProfile = exprPreset?.takeIf { it.channel == ModularChannel.EXPRESSION }?.facial
        var facialState = FacialAnimationState(active = true)

        if (facialProfile != null) {
            val ePhase = normPhase * tau * facialProfile.cycleFreq
            val headCurve = exprPreset.boneCurves["head"]
            val headRot = if (headCurve != null) {
                evaluateCurve(headCurve, normPhase)
            } else {
                Vec3(
                    facialProfile.headPitchX + sin(ePhase) * facialProfile.headNodAmp,
                    facialProfile.headYawY + sin(ePhase * 0.5f) * facialProfile.headShakeAmp,
                    facialProfile.headTiltZ + cos(ePhase * 0.7f) * facialProfile.headRollAmp
                )
            }
            bones["head"] = headRot

            // Subtle upper-chest emotional reaction added softly without overriding Hand Part spine twist
            val chestPitch = facialProfile.chestReactPitch + sin(ePhase) * facialProfile.chestReactAmp
            if (abs(chestPitch) > 0.01f) {
                val existingSpine = bones["spine"] ?: Vec3.ZERO
                bones["spine"] = existingSpine + Vec3(chestPitch * 0.35f, 0f, 0f)
            }

            val exprPulse = if (facialProfile.talkingPulse > 0.01f) {
                (0.5f + 0.5f * sin(normPhase * tau * 3f)) * facialProfile.talkingPulse
            } else 0f

            val dynamicLookX = (facialProfile.eyeLookX + sin(ePhase * 0.5f) * (if (facialProfile.headShakeAmp > 8f) 0.35f else 0.05f))
                .coerceIn(-1f, 1f)

            facialState = FacialAnimationState(
                active = true,
                blinkAmount = 0f,
                mouthOpen = (facialProfile.mouthOpenBase + exprPulse).coerceIn(0f, 1f),
                mouthSmile = facialProfile.mouthSmile.coerceIn(-1f, 1f),
                mouthWidth = facialProfile.mouthWidth.coerceIn(0.45f, 1.45f),
                browTilt = facialProfile.browTilt.coerceIn(-1f, 1f),
                browRaise = facialProfile.browRaise.coerceIn(-1f, 1f),
                eyeLookX = dynamicLookX,
                eyeLookY = facialProfile.eyeLookY.coerceIn(-1f, 1f),
                eyeSquint = facialProfile.eyeSquint.coerceIn(0f, 1f)
            )
        }

        // 4. EYEBLINK CHANNEL (independent natural periodic blink / open / closed)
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
     * Natural periodic blinking every ~2.5 to 4.5 seconds with rapid close (60ms) and smooth open (110ms).
     */
    fun evaluateEyeblink(mode: EyeblinkMode, timeSec: Float): Float = when (mode) {
        EyeblinkMode.DISABLE -> 0f
        EyeblinkMode.EYE_CLOSED -> 1f
        EyeblinkMode.ENABLE -> {
            val t = timeSec.coerceAtLeast(0f)
            // Deterministic varied blink interval pattern between 2.6s and 4.3s
            val cycleIdx = (t / 3.4f).toInt()
            val period = when (cycleIdx % 4) {
                0 -> 3.1f
                1 -> 4.2f
                2 -> 2.7f
                else -> 3.7f
            }
            val localT = t % period
            val blinkDur = 0.17f
            if (localT < blinkDur) {
                val u = localT / blinkDur
                // Fast close (0..0.38), smooth open (0.38..1.0)
                if (u < 0.38f) {
                    val k = u / 0.38f
                    k * k
                } else {
                    val k = (1f - u) / 0.62f
                    k * k * (3f - 2f * k)
                }
            } else 0f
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
            // Natural phrased speaking with brief breath pauses synced to clip rhythm
            val phraseGate = (0.5f + 0.5f * sin(phase * (2.0 * PI).toFloat() * 1.5f + 0.4f))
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
            mergedBones[k] = Vec3.lerp(va, vb, t)
        }
        val facial = FacialAnimationState.lerp(a.facialState, b.facialState, t)
        return ModularEvaluationResult(hip, mergedBones, facial)
    }

    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
