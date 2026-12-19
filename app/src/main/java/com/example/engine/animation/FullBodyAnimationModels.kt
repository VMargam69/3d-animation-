package com.example.engine.animation

import androidx.compose.runtime.Immutable
import com.example.engine.model.Vec3

/**
 * 5 viewing angle tabs for live 3D-to-2D silhouette preview and optional character Auto-Face alignment.
 */
enum class PreviewAngleTab(val label: String, val yawDeg: Float) {
    FRONT("FRONT", 0f),
    THREE_QUARTER_FRONT("3/4 FRONT", 45f),
    THREE_QUARTER_BACK("3/4 BACK", 135f),
    BACK("BACK", 180f),
    SIDE("SIDE", 90f)
}

/**
 * Quick filter categories for the 160+ Full-Body 3D Animation Library.
 */
enum class FullBodyCategory(val label: String) {
    ALL("All"),
    IDLE_WALK("Idle & Walk"),
    EMOTIONS_TALKING("Emotions & Talking"),
    VILLAGE_DESI("Village & Desi"),
    ACTION_COMBAT("Action & Combat"),
    SITTING_LYING("Sitting & Lying"),
    EVERYDAY("Everyday")
}

/**
 * Timing & easing profile for Full-Body 3D animation playback.
 */
enum class FullBodyMotionShape {
    /** Smooth periodic integer-harmonic loop (Idle, Walk, Talk, Sitting). */
    SMOOTH_LOOP,
    /** Snappy anticipation -> accelerated strike -> damped follow-through loop (Kick, Sword Slash, Punch, Jump). */
    PUNCHY_ACTION,
    /** Multi-stage narrative action that plays from start -> hold end pose (Fainting, Getting Up, Turning 180). */
    ONE_SHOT_HOLD
}

/**
 * Authored keyframe pose for multi-stage one-shot/transition animations (anticipation -> action -> settle/hold).
 */
@Immutable
data class OneShotPoseKeyframe(
    val timeFrac: Float,
    val rootPos: Vec3 = Vec3.ZERO,
    val rootRot: Vec3 = Vec3.ZERO,
    val bones: Map<String, Vec3> = emptyMap()
)

/**
 * Complete data-driven 3D Full-Body Animation specification.
 * Coordinates root pelvis position/orientation, spine counter-rotation, head/neck tilt + facial mood,
 * both arms, and both legs — while optionally linking to ModularPresetCatalog channels so users
 * can later fine-tune Speaking, Eyeblink, Expressions, Hands, or Legs seamlessly inside ActionControlSheet.
 */
@Immutable
data class FullBodyAnimationSpec(
    val id: String,
    val name: String,
    val category: FullBodyCategory,
    val tags: String,
    val defaultDurationFrames: Int = 60,
    val isLooping: Boolean = true,
    val motionShape: FullBodyMotionShape = FullBodyMotionShape.SMOOTH_LOOP,
    val enableCounterRotation: Boolean = false,
    val enableLivingBreath: Boolean = true,
    val enforceFloorContact: Boolean = true,
    val expressionId: String? = null,
    val handPartId: String? = null,
    val legPartId: String? = null,
    val speakingMode: SpeakingMode = SpeakingMode.NO,
    val eyeblinkMode: EyeblinkMode = EyeblinkMode.ENABLE,
    val rootOffsetY: Float = 0f,
    val rootBobAmp: Float = 0f,
    val rootBobFreq: Float = 1f,
    val rootSwayX: Float = 0f,
    val rootPitchX: Float = 0f,
    val rootYawY: Float = 0f,
    val rootRollZ: Float = 0f,
    val rootPitchAmp: Float = 0f,
    val rootYawAmp: Float = 0f,
    val rootRollAmp: Float = 0f,
    val rootMotionFreq: Float = 1f,
    val boneOverrides: Map<String, BoneMotionCurve> = emptyMap(),
    val oneShotKeyframes: List<OneShotPoseKeyframe> = emptyList(),
    val facialOverride: FacialExpressionProfile? = null,
    val intensity: Float = 1.0f
)

/**
 * Evaluated 3D Full-Body animation sample at a given clip phase and playback time.
 */
@Immutable
data class FullBodyEvaluationResult(
    val rootPositionDelta: Vec3,
    val rootRotationDelta: Vec3,
    val boneRotations: Map<String, Vec3>,
    val facialState: FacialAnimationState
)
