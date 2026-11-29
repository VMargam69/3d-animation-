package com.example.engine.animation

import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified 100% offline 166+ Full-Body 3D Animation Catalog & Motion Realism Evaluator for DraftRig 3D.
 *
 * Implements:
 * - Natural 3D counter-rotation (torso twisting opposite to hips during locomotion & action)
 * - Subtle living breathing & pelvis weight shift micro-motion
 * - Anticipation / ease-in-out / follow-through motion shaping for punchy & one-shot actions
 * - Kinematic ground-plane contact clamping (feet/pelvis/body never sink below floor y = 0.0)
 * - Strict integer-harmonic seamless loops (|f(0.0) - f(1.0)| < 1e-3 for all looping animations)
 * - Anatomical joint-angle clamping on every bone
 */
object FullBodyAnimationCatalog {

    const val FULL_BODY_CLIP_PREFIX = "fullbody:"

    val allAnimations: List<FullBodyAnimationSpec> by lazy {
        FullBodyCatalogCore.coreAnimations +
            FullBodyCatalogDesi.desiAndActionAnimations +
            FullBodyCatalogExpansion.expansionAnimations
    }

    private val byIdMap: Map<String, FullBodyAnimationSpec> by lazy {
        allAnimations.associateBy { it.id }
    }

    fun byId(id: String): FullBodyAnimationSpec? = byIdMap[id]

    fun isFullBodyClipPresetId(presetId: String): Boolean =
        presetId.startsWith(FULL_BODY_CLIP_PREFIX)

    fun encodeClipId(animId: String): String = FULL_BODY_CLIP_PREFIX + animId

    fun decodeClipId(presetId: String): String? =
        if (isFullBodyClipPresetId(presetId)) {
            presetId.removePrefix(FULL_BODY_CLIP_PREFIX).takeIf { it.isNotBlank() }
        } else null

    /**
     * Converts a Full-Body animation into its linked ModularControlSelection so users can open
     * ActionControlSheet afterwards to fine-tune Speaking, Eyeblink, Expressions, Hands, or Legs.
     */
    fun toLinkedModularSelection(
        animId: String,
        durationFrames: Int? = null
    ): ModularControlSelection {
        val spec = byId(animId) ?: return ModularControlSelection()
        return ModularControlSelection(
            speakingMode = spec.speakingMode,
            eyeblinkMode = spec.eyeblinkMode,
            expressionId = spec.expressionId,
            handPartId = spec.handPartId,
            legPartId = spec.legPartId,
            durationFrames = durationFrames ?: spec.defaultDurationFrames,
            intensity = spec.intensity
        )
    }

    fun search(
        query: String,
        category: FullBodyCategory = FullBodyCategory.ALL
    ): List<FullBodyAnimationSpec> {
        val base = if (category == FullBodyCategory.ALL) {
            allAnimations
        } else {
            allAnimations.filter { it.category == category }
        }
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base
        val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return base.filter { spec ->
            val hay = "${spec.name} ${spec.tags} ${spec.category.label}".lowercase()
            terms.all { term -> hay.contains(term) }
        }
    }

    /**
     * Shapes normalized phase [0, 1] for punchy anticipation -> accelerated strike -> damped settle
     * while preserving exact loop continuity f(0.0) == 0.0 and f(1.0) == 1.0.
     */
    private fun shapePunchyLoopPhase(u: Float): Float {
        val t = u.coerceIn(0f, 1f)
        // Smooth monotonic phase warp with crisp acceleration through mid-action (0.25..0.55)
        // sin(2πt) == 0 at t=0 and t=1 -> exact seamless loop boundary!
        val warped = t - 0.075f * sin(2f * PI.toFloat() * t)
        return warped.coerceIn(0f, 1f)
    }

    /**
     * Evaluates a Full-Body 3D animation at normalized phase and playback timeSec.
     * - Looping animations wrap cleanly with exact continuity |f(0.0) - f(1.0)| < 1e-3.
     * - One-shot/hold animations clamp phase to [0, 1] and hold the authored end pose cleanly.
     */
    fun evaluate(
        animId: String,
        phase: Float,
        timeSec: Float
    ): FullBodyEvaluationResult {
        val spec = byId(animId) ?: allAnimations.first()
        val safePhase = if (phase.isFinite()) phase else 0f
        val safeTime = if (timeSec.isFinite()) timeSec.coerceAtLeast(0f) else 0f
        val tau = (2.0 * PI).toFloat()

        // 1. Multi-stage One-Shot / Hold keyframe evaluation (Fainting, Getting Up, Turning 180, etc.)
        if (spec.motionShape == FullBodyMotionShape.ONE_SHOT_HOLD && spec.oneShotKeyframes.size >= 2) {
            return evaluateOneShotKeyframes(spec, safePhase.coerceIn(0f, 1f), safeTime)
        }

        val rawLoopPhase = if (spec.isLooping) {
            ((safePhase % 1f) + 1f) % 1f
        } else {
            safePhase.coerceIn(0f, 1f)
        }
        val evalPhase = when (spec.motionShape) {
            FullBodyMotionShape.PUNCHY_ACTION -> shapePunchyLoopPhase(rawLoopPhase)
            FullBodyMotionShape.SMOOTH_LOOP, FullBodyMotionShape.ONE_SHOT_HOLD -> rawLoopPhase
        }

        // 2. Evaluate linked modular channels as foundation
        val linkedSelection = toLinkedModularSelection(spec.id)
        val baseModular = ModularActionEngine.evaluate(linkedSelection, evalPhase, safeTime)

        val bones = LinkedHashMap<String, Vec3>(baseModular.boneRotations)
        var facial = baseModular.facialState

        // 3. Apply full-body bespoke bone overrides (integer-harmonic + anatomical clamp)
        val intensity = spec.intensity.coerceIn(0.5f, 1.5f)
        for ((boneId, curve) in spec.boneOverrides) {
            val evaluated = ModularActionEngine.evaluateCurve(curve, evalPhase) * intensity
            bones[boneId] = ModularActionEngine.clampAnatomicalBoneRotation(boneId, evaluated)
        }

        // 4. Apply optional bespoke facial override while preserving Eyeblink & Speaking channels
        spec.facialOverride?.let { profile ->
            val intFreq = ModularActionEngine.harmonicFreq(profile.cycleFreq)
            val ePhase = evalPhase * tau * intFreq
            val blink = ModularActionEngine.evaluateEyeblink(spec.eyeblinkMode, safeTime)
            val (speakOpen, speakWidth) = ModularActionEngine.evaluateSpeaking(spec.speakingMode, safeTime, evalPhase)
            val baseOpen = (profile.mouthOpenBase + if (profile.talkingPulse > 0.01f) {
                (0.5f + 0.5f * sin(ePhase)) * profile.talkingPulse
            } else 0f).coerceIn(0f, 1f)
            val finalOpen = when (spec.speakingMode) {
                SpeakingMode.NO -> baseOpen
                SpeakingMode.YES -> (baseOpen * 0.25f + speakOpen * 0.85f).coerceIn(0f, 1f)
                SpeakingMode.AUTO_LIP_SYNC -> (baseOpen * 0.3f + speakOpen * 0.78f).coerceIn(0f, 1f)
            }
            facial = FacialAnimationState(
                active = true,
                blinkAmount = blink,
                mouthOpen = finalOpen,
                mouthSmile = profile.mouthSmile.coerceIn(-1f, 1f),
                mouthWidth = (profile.mouthWidth * speakWidth).coerceIn(0.45f, 1.45f),
                browTilt = profile.browTilt.coerceIn(-1f, 1f),
                browRaise = profile.browRaise.coerceIn(-1f, 1f),
                eyeLookX = profile.eyeLookX.coerceIn(-1f, 1f),
                eyeLookY = profile.eyeLookY.coerceIn(-1f, 1f),
                eyeSquint = profile.eyeSquint.coerceIn(0f, 1f),
                eyeWide = profile.eyeWide.coerceIn(0f, 1f)
            )
            if (!spec.boneOverrides.containsKey("head")) {
                val headRot = Vec3(
                    profile.headPitchX + sin(ePhase) * profile.headNodAmp,
                    profile.headYawY + sin(ePhase) * profile.headShakeAmp,
                    profile.headTiltZ + cos(ePhase) * profile.headRollAmp
                )
                bones["head"] = ModularActionEngine.clampAnatomicalBoneRotation("head", headRot)
            }
        }

        // 5. Compute coordinated full-body root position & rotation deltas (exact loop wraparound)
        val bobHarmonic = ModularActionEngine.harmonicFreq(spec.rootBobFreq)
        val extraBobY = spec.rootOffsetY + abs(sin(evalPhase * PI.toFloat() * bobHarmonic)) * spec.rootBobAmp
        var extraSwayX = sin(evalPhase * tau) * spec.rootSwayX

        // 6. Natural 3D Motion Realism Pass: Counter-Rotation + Living Micro-Breath & Weight Shift
        val lThighX = bones["l_thigh"]?.x ?: 0f
        val rThighX = bones["r_thigh"]?.x ?: 0f
        val strideDiff = (lThighX - rThighX)
        if (spec.enableCounterRotation || abs(strideDiff) > 14f) {
            // Subtle pelvic lateral shift + natural opposite upper-torso counter-twist
            val hipsCur = bones["hips"] ?: Vec3.ZERO
            val spineCur = bones["spine"] ?: Vec3.ZERO
            val counterTwistY = (-strideDiff * 0.12f).coerceIn(-10f, 10f)
            val hipCounterY = (strideDiff * 0.08f).coerceIn(-7f, 7f)
            val hipWeightRollZ = (strideDiff * 0.045f).coerceIn(-4.5f, 4.5f)
            bones["hips"] = ModularActionEngine.clampAnatomicalBoneRotation(
                "hips",
                Vec3(hipsCur.x, hipsCur.y + hipCounterY, hipsCur.z + hipWeightRollZ)
            )
            bones["spine"] = ModularActionEngine.clampAnatomicalBoneRotation(
                "spine",
                Vec3(spineCur.x, spineCur.y + counterTwistY, spineCur.z - hipWeightRollZ * 0.55f)
            )
            if (abs(spec.rootSwayX) < 0.005f) {
                extraSwayX += (strideDiff * 0.00055f).coerceIn(-0.03f, 0.03f)
            }
        }

        if (spec.enableLivingBreath) {
            val breathSin = sin(evalPhase * tau)
            val spineCur = bones["spine"] ?: Vec3.ZERO
            bones["spine"] = ModularActionEngine.clampAnatomicalBoneRotation(
                "spine",
                Vec3(spineCur.x + breathSin * 1.4f, spineCur.y, spineCur.z + breathSin * 0.6f)
            )
            val lArmCur = bones["l_upper_arm"] ?: Vec3(0f, 0f, -6f)
            val rArmCur = bones["r_upper_arm"] ?: Vec3(0f, 0f, 6f)
            bones["l_upper_arm"] = ModularActionEngine.clampAnatomicalBoneRotation(
                "l_upper_arm",
                Vec3(lArmCur.x, lArmCur.y, lArmCur.z - breathSin * 0.9f)
            )
            bones["r_upper_arm"] = ModularActionEngine.clampAnatomicalBoneRotation(
                "r_upper_arm",
                Vec3(rArmCur.x, rArmCur.y, rArmCur.z + breathSin * 0.9f)
            )
        }

        val motionHarmonic = ModularActionEngine.harmonicFreq(spec.rootMotionFreq)
        val mAngle = evalPhase * tau * motionHarmonic
        val rootRot = Vec3(
            safeFinite(spec.rootPitchX + sin(mAngle) * spec.rootPitchAmp).coerceIn(-95f, 95f),
            safeFinite(spec.rootYawY + sin(mAngle) * spec.rootYawAmp).coerceIn(-180f, 180f),
            safeFinite(spec.rootRollZ + sin(mAngle) * spec.rootRollAmp).coerceIn(-95f, 95f)
        )

        var rootPos = Vec3(
            safeFinite(baseModular.hipDelta.x + extraSwayX),
            safeFinite(baseModular.hipDelta.y + extraBobY),
            safeFinite(baseModular.hipDelta.z)
        )

        // 7. Ground-Plane Contact Clamping (y >= 0.0 floor safety for feet, knees, pelvis & lying poses)
        if (spec.enforceFloorContact) {
            rootPos = clampRootToFloorPlane(rootPos, rootRot, bones)
        }

        return FullBodyEvaluationResult(
            rootPositionDelta = rootPos,
            rootRotationDelta = rootRot,
            boneRotations = bones,
            facialState = facial
        )
    }

    private fun evaluateOneShotKeyframes(
        spec: FullBodyAnimationSpec,
        clampedPhase: Float,
        safeTime: Float
    ): FullBodyEvaluationResult {
        val kfs = spec.oneShotKeyframes
        val t = clampedPhase.coerceIn(0f, 1f)
        var idx = 0
        while (idx < kfs.lastIndex - 1 && t > kfs[idx + 1].timeFrac) {
            idx++
        }
        val a = kfs[idx]
        val b = kfs[(idx + 1).coerceAtMost(kfs.lastIndex)]
        val span = (b.timeFrac - a.timeFrac).coerceAtLeast(1e-4f)
        val localU = ((t - a.timeFrac) / span).coerceIn(0f, 1f)
        // Quintic smootherstep for organic acceleration & soft settle
        val eased = localU * localU * localU * (localU * (localU * 6f - 15f) + 10f)

        var rootPos = Vec3.lerp(a.rootPos, b.rootPos, eased)
        val rootRot = Vec3.lerp(a.rootRot, b.rootRot, eased)

        val bones = LinkedHashMap<String, Vec3>()
        val allBoneKeys = a.bones.keys + b.bones.keys
        for (k in allBoneKeys) {
            val va = a.bones[k] ?: Vec3.ZERO
            val vb = b.bones[k] ?: Vec3.ZERO
            bones[k] = ModularActionEngine.clampAnatomicalBoneRotation(k, Vec3.lerp(va, vb, eased))
        }

        // Subtle alive breathing once settled or mid-motion
        if (spec.enableLivingBreath) {
            val breath = sin(safeTime * 2.2f) * 1.1f
            val spineCur = bones["spine"] ?: Vec3.ZERO
            bones["spine"] = ModularActionEngine.clampAnatomicalBoneRotation("spine", spineCur + Vec3(breath, 0f, 0f))
        }

        if (spec.enforceFloorContact) {
            rootPos = clampRootToFloorPlane(rootPos, rootRot, bones)
        }

        val linked = toLinkedModularSelection(spec.id)
        val facial = ModularActionEngine.evaluate(linked, t, safeTime).facialState
        return FullBodyEvaluationResult(
            rootPositionDelta = rootPos,
            rootRotationDelta = rootRot,
            boneRotations = bones,
            facialState = facial
        )
    }

    /**
     * Computes exact lowest canonical skeleton joint Y using fast FK and lifts rootPositionDelta.y
     * if any foot, knee, pelvis, shoulder, or head would clip below the floor plane (y = 0.0).
     */
    internal fun computeLowestBodyPointY(
        rootPos: Vec3,
        rootRot: Vec3,
        bones: Map<String, Vec3>
    ): Float {
        val mRoot = eulerMat3(rootRot)
        val mHips = mulMat3(mRoot, eulerMat3(bones["hips"] ?: Vec3.ZERO))
        val mSpine = mulMat3(mHips, eulerMat3(bones["spine"] ?: Vec3.ZERO))
        val mHead = mulMat3(mSpine, eulerMat3(bones["head"] ?: Vec3.ZERO))
        val mLThigh = mulMat3(mHips, eulerMat3(bones["l_thigh"] ?: Vec3.ZERO))
        val mLShin = mulMat3(mLThigh, eulerMat3(bones["l_shin"] ?: Vec3.ZERO))
        val mRThigh = mulMat3(mHips, eulerMat3(bones["r_thigh"] ?: Vec3.ZERO))
        val mRShin = mulMat3(mRThigh, eulerMat3(bones["r_shin"] ?: Vec3.ZERO))

        val pelY = 0.96f + rootPos.y
        val spineY = pelY + matY(mHips, 0f, 0.24f, 0f)
        val neckY = spineY + matY(mSpine, 0f, 0.30f, 0f)
        val headY = neckY + matY(mHead, 0f, 0.16f, 0f)

        val lHipY = pelY + matY(mHips, -0.11f, -0.04f, 0f)
        val lKneeY = lHipY + matY(mLThigh, 0f, -0.44f, 0f)
        val lAnkleY = lKneeY + matY(mLShin, 0f, -0.43f, 0f)
        val lToeY = lAnkleY + matY(mLShin, 0f, -0.05f, 0.12f)

        val rHipY = pelY + matY(mHips, 0.11f, -0.04f, 0f)
        val rKneeY = rHipY + matY(mRThigh, 0f, -0.44f, 0f)
        val rAnkleY = rKneeY + matY(mRShin, 0f, -0.43f, 0f)
        val rToeY = rAnkleY + matY(mRShin, 0f, -0.05f, 0.12f)

        var minY = pelY - 0.11f
        minY = minOf(minY, spineY - 0.12f)
        minY = minOf(minY, headY - 0.12f)
        minY = minOf(minY, lKneeY - 0.06f, rKneeY - 0.06f)
        minY = minOf(minY, lAnkleY - 0.05f, rAnkleY - 0.05f)
        minY = minOf(minY, lToeY, rToeY)
        return minY
    }

    private fun clampRootToFloorPlane(
        rootPos: Vec3,
        rootRot: Vec3,
        bones: Map<String, Vec3>
    ): Vec3 {
        val lowestY = computeLowestBodyPointY(rootPos, rootRot, bones)
        return if (lowestY < 0f) {
            rootPos.copy(y = rootPos.y - lowestY)
        } else {
            rootPos
        }
    }

    private fun matY(m: FloatArray, lx: Float, ly: Float, lz: Float): Float =
        m[3] * lx + m[4] * ly + m[5] * lz

    private fun eulerMat3(r: Vec3): FloatArray {
        val rx = Math.toRadians(r.x.toDouble()).toFloat()
        val ry = Math.toRadians(r.y.toDouble()).toFloat()
        val rz = Math.toRadians(r.z.toDouble()).toFloat()
        val cx = cos(rx); val sx = sin(rx)
        val cy = cos(ry); val sy = sin(ry)
        val cz = cos(rz); val sz = sin(rz)
        return floatArrayOf(
            cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx,
            sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx,
            -sy, cy * sx, cy * cx
        )
    }

    private fun mulMat3(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[0] * b[0] + a[1] * b[3] + a[2] * b[6], a[0] * b[1] + a[1] * b[4] + a[2] * b[7], a[0] * b[2] + a[1] * b[5] + a[2] * b[8],
        a[3] * b[0] + a[4] * b[3] + a[5] * b[6], a[3] * b[1] + a[4] * b[4] + a[5] * b[7], a[3] * b[2] + a[4] * b[5] + a[5] * b[8],
        a[6] * b[0] + a[7] * b[3] + a[8] * b[6], a[6] * b[1] + a[7] * b[4] + a[8] * b[7], a[6] * b[2] + a[7] * b[5] + a[8] * b[8]
    )

    fun blendResults(
        a: FullBodyEvaluationResult,
        b: FullBodyEvaluationResult,
        weightB: Float
    ): FullBodyEvaluationResult {
        val t = ModularActionEngine.smoothStep(weightB.coerceIn(0f, 1f))
        val pos = Vec3.lerp(a.rootPositionDelta, b.rootPositionDelta, t)
        val rot = Vec3.lerp(a.rootRotationDelta, b.rootRotationDelta, t)
        val mergedBones = LinkedHashMap<String, Vec3>()
        val keys = a.boneRotations.keys + b.boneRotations.keys
        for (k in keys) {
            val va = a.boneRotations[k] ?: Vec3.ZERO
            val vb = b.boneRotations[k] ?: Vec3.ZERO
            mergedBones[k] = ModularActionEngine.clampAnatomicalBoneRotation(k, Vec3.lerp(va, vb, t))
        }
        val facial = FacialAnimationState.lerp(a.facialState, b.facialState, t)
        return FullBodyEvaluationResult(pos, rot, mergedBones, facial)
    }

    private fun safeFinite(v: Float): Float = if (v.isFinite()) v else 0f
}
