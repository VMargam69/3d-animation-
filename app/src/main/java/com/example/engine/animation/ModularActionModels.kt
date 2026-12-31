package com.example.engine.animation

import androidx.compose.runtime.Immutable
import com.example.engine.model.Vec3

enum class SpeakingMode(val label: String) {
    AUTO_LIP_SYNC("Auto Lip Sync"),
    YES("Yes"),
    NO("No")
}

enum class EyeblinkMode(val label: String) {
    ENABLE("Enable"),
    DISABLE("Disable"),
    EYE_CLOSED("Eye Closed")
}

enum class ModularChannel(val label: String, val cardSuffix: String) {
    EXPRESSION("Expressions", "Expression"),
    HAND_PART("Hand Parts", "Hand Part"),
    LEG_PART("Leg Parts", "Leg Part")
}

enum class ModularPresetCategory(val label: String) {
    ALL("All"),
    CORE("Core"),
    VILLAGE_DESI("Village & Desi"),
    EVERYDAY("Everyday"),
    ACTION_WORK("Action & Work"),
    STORY_DRAMA("Story & Drama")
}

/**
 * Data-driven periodic/eased motion curve for a single 3D bone (Euler XYZ degrees).
 * Supports seamless looping at normalized phase t in [0, 1).
 */
@Immutable
data class BoneMotionCurve(
    val base: Vec3 = Vec3.ZERO,
    val amp: Vec3 = Vec3.ZERO,
    val freq: Float = 1f,
    val phaseDeg: Float = 0f,
    val amp2: Vec3 = Vec3.ZERO,
    val freq2: Float = 2f,
    val phase2Deg: Float = 0f,
    val clampPositiveX: Boolean = false
)

/**
 * Facial & head motion signature for an Expression preset.
 * Drives both the 3D humanoid face (eyelids, brows, wide eyes, mouth, head/chest reaction)
 * and the live white silhouette card preview.
 */
@Immutable
data class FacialExpressionProfile(
    val browTilt: Float = 0f,        // -1 = angry V, +1 = sad/worried /\
    val browRaise: Float = 0f,       // -1 = furrowed low, +1 = raised surprised
    val eyeSquint: Float = 0f,       // 0 = normal, 1 = squinted/happy/strain
    val eyeWide: Float = 0f,         // 0 = normal, 1 = wide open fear/shock
    val eyeLookX: Float = 0f,        // -1 = left, +1 = right
    val eyeLookY: Float = 0f,        // -1 = down, +1 = up
    val mouthSmile: Float = 0.1f,    // -1 = deep frown, +1 = big smile
    val mouthOpenBase: Float = 0f,   // 0 = closed, 1 = wide open
    val mouthWidth: Float = 1f,      // 0.5 = narrow O, 1.35 = wide grin
    val headPitchX: Float = 0f,      // Static pitch degrees (+down, -up)
    val headYawY: Float = 0f,        // Static yaw degrees (+right, -left)
    val headTiltZ: Float = 0f,       // Static roll/tilt degrees
    val headNodAmp: Float = 3f,      // Cyclic pitch oscillation degrees
    val headShakeAmp: Float = 0f,    // Cyclic yaw oscillation degrees
    val headRollAmp: Float = 1.5f,   // Cyclic roll oscillation degrees
    val chestReactPitch: Float = 0f, // Subtle additive chest pitch reaction
    val chestReactAmp: Float = 1.5f, // Subtle additive chest breath/reaction
    val cycleFreq: Float = 1f,
    val talkingPulse: Float = 0f     // Optional expression-driven mouth flutter (laugh, cough, eat, lipsing)
)

/**
 * A single modular preset belonging strictly to one of the 3 channels:
 * Expressions, Hand Parts, or Leg Parts.
 */
@Immutable
data class ModularPreset(
    val id: String,
    val name: String,
    val channel: ModularChannel,
    val tags: String = "",
    val defaultDurationFrames: Int = 90,
    val facial: FacialExpressionProfile? = null,
    val boneCurves: Map<String, BoneMotionCurve> = emptyMap(),
    val hipOffsetY: Float = 0f,
    val hipBobAmp: Float = 0f,
    val hipBobFreq: Float = 2f,
    val hipSwayX: Float = 0f,
    val hipPitchX: Float = 0f,
    val hipTiltZ: Float = 0f,
    val hipYawY: Float = 0f
)

/**
 * Combined 5-channel selection authored in the Control sheet and encoded into a timeline clip.
 */
@Immutable
data class ModularControlSelection(
    val speakingMode: SpeakingMode = SpeakingMode.NO,
    val eyeblinkMode: EyeblinkMode = EyeblinkMode.ENABLE,
    val expressionId: String? = null,
    val handPartId: String? = null,
    val legPartId: String? = null,
    val durationFrames: Int = 90,
    val speed: Float = 1.0f,
    val intensity: Float = 1.0f,
    val crossFadeSec: Float = 0.2f
) {
    fun hasAnySelection(): Boolean =
        expressionId != null || handPartId != null || legPartId != null ||
            speakingMode != SpeakingMode.NO || eyeblinkMode != EyeblinkMode.ENABLE

    fun buildDisplayName(): String {
        val parts = mutableListOf<String>()
        handPartId?.let { ModularPresetCatalog.byId(it)?.name }?.let { parts += it }
        legPartId?.let { ModularPresetCatalog.byId(it)?.name }?.let { if (!parts.contains(it)) parts += it }
        expressionId?.let { ModularPresetCatalog.byId(it)?.name }?.let { if (parts.size < 2) parts += it }
        if (parts.isEmpty()) {
            return when {
                speakingMode != SpeakingMode.NO -> "Speak (${speakingMode.label})"
                eyeblinkMode == EyeblinkMode.EYE_CLOSED -> "Eyes Closed"
                else -> "Control Layer"
            }
        }
        return parts.joinToString(" + ")
    }
}

/**
 * Evaluated facial state passed from AnimationEvaluator to FilamentSceneSync
 * to drive procedural 3D eyelid blink, wide eyes, brows, and speaking mouth on built-in humanoid characters.
 */
@Immutable
data class FacialAnimationState(
    val active: Boolean = false,
    val blinkAmount: Float = 0f,     // 0 = open, 1 = fully closed
    val mouthOpen: Float = 0f,       // 0 = closed, 1 = wide open
    val mouthSmile: Float = 0f,      // -1 = frown, +1 = smile
    val mouthWidth: Float = 1f,      // 0.5..1.4
    val browTilt: Float = 0f,        // -1 = angry, +1 = sad
    val browRaise: Float = 0f,       // -1 = low furrowed, +1 = high raised
    val eyeLookX: Float = 0f,        // -1..1
    val eyeLookY: Float = 0f,        // -1..1
    val eyeSquint: Float = 0f,       // 0..1
    val eyeWide: Float = 0f          // 0..1 (fear, idea, surprised)
) {
    companion object {
        val NEUTRAL = FacialAnimationState(active = false)

        fun lerp(a: FacialAnimationState, b: FacialAnimationState, t: Float): FacialAnimationState {
            val k = t.coerceIn(0f, 1f)
            fun f(x: Float, y: Float) = x + (y - x) * k
            return FacialAnimationState(
                active = a.active || b.active,
                blinkAmount = f(a.blinkAmount, b.blinkAmount),
                mouthOpen = f(a.mouthOpen, b.mouthOpen),
                mouthSmile = f(a.mouthSmile, b.mouthSmile),
                mouthWidth = f(a.mouthWidth, b.mouthWidth),
                browTilt = f(a.browTilt, b.browTilt),
                browRaise = f(a.browRaise, b.browRaise),
                eyeLookX = f(a.eyeLookX, b.eyeLookX),
                eyeLookY = f(a.eyeLookY, b.eyeLookY),
                eyeSquint = f(a.eyeSquint, b.eyeSquint),
                eyeWide = f(a.eyeWide, b.eyeWide)
            )
        }
    }
}

@Immutable
data class ModularEvaluationResult(
    val hipDelta: Vec3,
    val boneRotations: Map<String, Vec3>,
    val facialState: FacialAnimationState
)
