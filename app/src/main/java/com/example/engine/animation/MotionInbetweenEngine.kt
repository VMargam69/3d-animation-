package com.example.engine.animation

import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.SceneDocument
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Procedural animation breakdown & in-betweening styles between two blocking keyframes.
 */
enum class InbetweenStyle(val label: String) {
    SMOOTH("Smooth"),
    ANTICIPATION("Anticipation"),
    SQUAT_RISE("Squat Rise"),
    REACH_STRIKE("Reach Strike"),
    MOVING_HOLD("Moving Hold");

    companion object {
        fun fromString(raw: String): InbetweenStyle {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "SMOOTH", "CLEAN", "LINEAR", "EASE" -> SMOOTH
                "ANTICIPATION", "ANTIC", "PULLBACK", "WINDUP" -> ANTICIPATION
                "SQUAT_RISE", "SQUAT", "CROUCH_RISE", "JUMP_PREP" -> SQUAT_RISE
                "REACH_STRIKE", "STRIKE", "PUNCH", "SNAP", "ACTION" -> REACH_STRIKE
                "MOVING_HOLD", "HOLD", "BREATH", "BREATHE", "IDLE_HOLD" -> MOVING_HOLD
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: SMOOTH
            }
        }
    }
}

/**
 * Result of generating procedural in-between keyframes between `startFrame` and `endFrame`.
 */
data class MotionInbetweenResult(
    val style: InbetweenStyle,
    val startFrame: Int,
    val endFrame: Int,
    val generatedFrames: List<Int>,
    val keyframesWritten: Int
)

/**
 * Clean-room Smart Motion In-Betweening Engine.
 *
 * Bridges blocking poses (`startFrame -> endFrame`) with shortest-path Quaternion SLERP,
 * parabolic motion arcs, anticipation pullbacks, squat-and-rise weight shifts, snappy
 * strike breakdowns, and living moving-hold breath micro-motion.
 */
object MotionInbetweenEngine {

    /**
     * Generates procedural intermediate breakdown/in-between keyframes strictly inside
     * `(startFrame, endFrame)` for [nodeId] without overwriting the artist's anchor frames.
     */
    fun generateInbetween(
        scene: SceneDocument,
        nodeId: String,
        startFrame: Int,
        endFrame: Int,
        style: InbetweenStyle = InbetweenStyle.SMOOTH,
        arcHeight: Float = 0.15f
    ): Pair<SceneDocument, MotionInbetweenResult?> {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return scene to null
        val sFrame = startFrame.coerceIn(0, 18_000)
        val eFrame = endFrame.coerceIn(sFrame + 2, 18_000)
        val safeArc = arcHeight.coerceIn(-2.0f, 3.0f)

        val evalStart = AnimationEvaluator.evaluate(scene, sFrame.toFloat()).nodeStates[nodeId]
        val evalEnd = AnimationEvaluator.evaluate(scene, eFrame.toFloat()).nodeStates[nodeId]
        val startPos = evalStart?.transform?.position ?: node.transform.position
        val endPos = evalEnd?.transform?.position ?: node.transform.position
        val startRot = evalStart?.transform?.rotation ?: node.transform.rotation
        val endRot = evalEnd?.transform?.rotation ?: node.transform.rotation

        val skel = node.skeleton
        val startBones: Map<String, Vec3> = skel?.bones?.associate { b ->
            b.id to (evalStart?.boneRotations?.get(b.id) ?: b.poseRotation)
        } ?: emptyMap()
        val endBones: Map<String, Vec3> = skel?.bones?.associate { b ->
            b.id to (evalEnd?.boneRotations?.get(b.id) ?: b.poseRotation)
        } ?: emptyMap()

        // Capture foot ground anchors for SQUAT_RISE IK foot-locking when legs exist
        val footAnchors: Map<IkChainKind, Vec3> = if (style == InbetweenStyle.SQUAT_RISE && skel != null) {
            buildMap {
                for (leg in listOf(IkChainKind.L_LEG, IkChainKind.R_LEG)) {
                    IkSolverEngine.getChainEffectorWorldPosition(scene, node, leg.name, sFrame.toFloat())
                        ?.let { put(leg, it) }
                }
            }
        } else {
            emptyMap()
        }

        // Breakdown sample fractions strictly inside (0, 1)
        val fractions: List<Float> = when (style) {
            InbetweenStyle.SMOOTH -> listOf(0.25f, 0.50f, 0.75f)
            InbetweenStyle.ANTICIPATION -> listOf(0.20f, 0.52f, 0.82f)
            InbetweenStyle.SQUAT_RISE -> listOf(0.28f, 0.58f, 0.84f)
            InbetweenStyle.REACH_STRIKE -> listOf(0.20f, 0.50f, 0.78f)
            InbetweenStyle.MOVING_HOLD -> listOf(0.25f, 0.50f, 0.75f)
        }

        val span = (eFrame - sFrame).toFloat()
        val samplePairs = fractions.mapNotNull { frac ->
            val fInt = (sFrame + (span * frac).roundToInt()).coerceIn(sFrame + 1, eFrame - 1)
            if (fInt > sFrame && fInt < eFrame) fInt to frac else null
        }.distinctBy { it.first }.sortedBy { it.first }

        if (samplePairs.isEmpty()) {
            return scene to MotionInbetweenResult(style, sFrame, eFrame, emptyList(), 0)
        }

        val updatedKeyframes = scene.timeline.keyframes.toMutableList()
        var keysWritten = 0
        val writtenFrames = ArrayList<Int>(samplePairs.size)

        val moveDelta = endPos - startPos
        val hasRootTranslation = moveDelta.length() > 1e-4f || safeArc != 0f
        val hasRootRotation = (endRot - startRot).length() > 1e-3f

        for ((frameInt, t) in samplePairs) {
            writtenFrames.add(frameInt)

            // Style-specific progress curve u(t) and vertical/positional offset
            val (u, posOffset, extraBoneDeltas) = computeStyleBreakdown(
                style = style,
                t = t,
                moveDelta = moveDelta,
                arcHeight = safeArc
            )

            // 1. Root Position & Rotation (with shortest-path quaternion SLERP!)
            val blendedPos = Vec3.lerp(startPos, endPos, u) + posOffset
            val blendedRot = IkSolverEngine.slerpEulerDeg(startRot, endRot, u)

            if (hasRootTranslation || style == InbetweenStyle.SQUAT_RISE || style == InbetweenStyle.MOVING_HOLD) {
                upsertNodeKeyframe(updatedKeyframes, nodeId, frameInt, KeyframeProperty.POSITION, blendedPos)
                keysWritten++
            }
            if (hasRootRotation) {
                upsertNodeKeyframe(updatedKeyframes, nodeId, frameInt, KeyframeProperty.ROTATION, blendedRot)
                keysWritten++
            }

            // 2. Bone Rotations via shortest-path Quaternion SLERP + style overlays
            if (skel != null) {
                val frameBonePose = LinkedHashMap<String, Vec3>(skel.bones.size)
                for (bone in skel.bones) {
                    val bStart = startBones[bone.id] ?: Vec3.ZERO
                    val bEnd = endBones[bone.id] ?: Vec3.ZERO
                    val baseSlerp = IkSolverEngine.slerpEulerDeg(bStart, bEnd, u)
                    val overlay = resolveBoneOverlay(bone.id, bone.name, extraBoneDeltas)
                    val finalRot = baseSlerp + overlay
                    frameBonePose[bone.id] = finalRot
                }

                // For SQUAT_RISE, re-solve leg IK to keep feet planted at ground anchors during pelvis dip
                if (style == InbetweenStyle.SQUAT_RISE && footAnchors.isNotEmpty()) {
                    val frameWorldMat = Math3D.createTrsMatrix(blendedPos, blendedRot, node.transform.scale)
                    for ((legKind, anchorWorld) in footAnchors) {
                        val solvedLeg = IkSolverEngine.solveChainIk(
                            skeleton = skel,
                            nodeWorldMatrix = frameWorldMat,
                            currentPose = frameBonePose,
                            chainRaw = legKind.name,
                            targetWorld = anchorWorld
                        )
                        if (solvedLeg != null) {
                            frameBonePose.putAll(solvedLeg.boneRotations)
                        }
                    }
                }

                for (bone in skel.bones) {
                    val bStart = startBones[bone.id] ?: Vec3.ZERO
                    val bEnd = endBones[bone.id] ?: Vec3.ZERO
                    val rot = frameBonePose[bone.id] ?: continue
                    val changed = (bEnd - bStart).length() > 1e-3f ||
                        (rot - bStart).length() > 1e-3f
                    if (changed) {
                        IkSolverEngine.upsertBoneKeyframe(updatedKeyframes, nodeId, bone.id, frameInt, rot)
                        keysWritten++
                    }
                }
            }
        }

        val updatedScene = scene.copy(
            timeline = scene.timeline.copy(
                totalFrames = max(scene.timeline.totalFrames, eFrame),
                keyframes = updatedKeyframes
            ),
            updatedAt = System.currentTimeMillis()
        )
        return updatedScene to MotionInbetweenResult(
            style = style,
            startFrame = sFrame,
            endFrame = eFrame,
            generatedFrames = writtenFrames,
            keyframesWritten = keysWritten
        )
    }

    private data class BreakdownSample(
        val progressU: Float,
        val posOffset: Vec3,
        val boneOverlays: Map<String, Vec3>
    )

    private fun computeStyleBreakdown(
        style: InbetweenStyle,
        t: Float,
        moveDelta: Vec3,
        arcHeight: Float
    ): BreakdownSample {
        val parabola = 4f * t * (1f - t)
        val smoothT = t * t * (3f - 2f * t)
        return when (style) {
            InbetweenStyle.SMOOTH -> BreakdownSample(
                progressU = smoothT,
                posOffset = Vec3(0f, arcHeight * parabola, 0f),
                boneOverlays = emptyMap()
            )

            InbetweenStyle.ANTICIPATION -> {
                if (t < 0.35f) {
                    // Anticipation pullback opposite to motion vector + slight crouch coil
                    val pull = -0.14f
                    BreakdownSample(
                        progressU = 0.0f,
                        posOffset = Vec3(
                            moveDelta.x * pull,
                            -max(0.06f, arcHeight * 0.45f),
                            moveDelta.z * pull
                        ),
                        boneOverlays = mapOf(
                            "spine" to Vec3(10f, -6f, 0f),
                            "chest" to Vec3(6f, -4f, 0f),
                            "head" to Vec3(-6f, 0f, 0f)
                        )
                    )
                } else if (t < 0.70f) {
                    // Fast burst through arc apex
                    BreakdownSample(
                        progressU = 0.64f,
                        posOffset = Vec3(0f, arcHeight * 1.15f, 0f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(-6f, 4f, 0f)
                        )
                    )
                } else {
                    // Subtle follow-through settle
                    BreakdownSample(
                        progressU = 0.96f,
                        posOffset = Vec3(moveDelta.x * 0.04f, arcHeight * 0.12f, moveDelta.z * 0.04f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(3f, 2f, 0f)
                        )
                    )
                }
            }

            InbetweenStyle.SQUAT_RISE -> {
                val squatDepth = max(0.14f, absOrDefault(arcHeight, 0.18f))
                if (t < 0.42f) {
                    // Pelvis drop + forward torso counterbalance
                    BreakdownSample(
                        progressU = 0.20f,
                        posOffset = Vec3(0f, -squatDepth, 0f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(14f, 0f, 0f),
                            "chest" to Vec3(8f, 0f, 0f),
                            "head" to Vec3(-12f, 0f, 0f)
                        )
                    )
                } else if (t < 0.72f) {
                    // Explosive rise past neutral
                    BreakdownSample(
                        progressU = 0.72f,
                        posOffset = Vec3(0f, squatDepth * 0.45f, 0f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(-6f, 0f, 0f)
                        )
                    )
                } else {
                    // Soft landing settle
                    BreakdownSample(
                        progressU = 0.94f,
                        posOffset = Vec3(0f, -squatDepth * 0.12f, 0f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(3f, 0f, 0f)
                        )
                    )
                }
            }

            InbetweenStyle.REACH_STRIKE -> {
                if (t < 0.34f) {
                    // Wind-up coil
                    BreakdownSample(
                        progressU = 0.08f,
                        posOffset = Vec3(moveDelta.x * -0.08f, -0.04f, moveDelta.z * -0.08f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(6f, -14f, 0f),
                            "chest" to Vec3(4f, -10f, 0f)
                        )
                    )
                } else if (t < 0.65f) {
                    // Snappy strike breakdown (fast ease-out)
                    val snappyU = 1f - (1f - t).toDouble().pow(2.4).toFloat()
                    BreakdownSample(
                        progressU = snappyU.coerceIn(0.75f, 0.92f),
                        posOffset = Vec3(0f, arcHeight * 0.9f, 0f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(-4f, 12f, 0f),
                            "chest" to Vec3(-2f, 8f, 0f)
                        )
                    )
                } else {
                    // Overshoot & settle
                    BreakdownSample(
                        progressU = 0.97f,
                        posOffset = Vec3(moveDelta.x * 0.05f, arcHeight * 0.15f, moveDelta.z * 0.05f),
                        boneOverlays = mapOf(
                            "spine" to Vec3(2f, 5f, 0f)
                        )
                    )
                }
            }

            InbetweenStyle.MOVING_HOLD -> {
                val breath = sin(t * PI.toFloat())
                val sway = sin(t * 2f * PI.toFloat())
                val microAmp = max(0.015f, arcHeight * 0.12f)
                BreakdownSample(
                    progressU = smoothT,
                    posOffset = Vec3(sway * 0.02f, breath * microAmp, 0f),
                    boneOverlays = mapOf(
                        "spine" to Vec3(breath * 2.5f, sway * 1.5f, 0f),
                        "chest" to Vec3(breath * 3.0f, 0f, 0f),
                        "head" to Vec3(-breath * 1.8f, sway * 2.8f, 0f)
                    )
                )
            }
        }
    }

    private fun resolveBoneOverlay(
        boneId: String,
        boneName: String,
        overlays: Map<String, Vec3>
    ): Vec3 {
        if (overlays.isEmpty()) return Vec3.ZERO
        overlays[boneId]?.let { return it }
        val idLower = boneId.lowercase()
        val nameLower = boneName.lowercase()
        for ((key, delta) in overlays) {
            if (idLower == key || nameLower == key || idLower.startsWith(key)) {
                return delta
            }
        }
        return Vec3.ZERO
    }

    private fun absOrDefault(v: Float, fallback: Float): Float {
        val a = kotlin.math.abs(v)
        return if (a > 0.01f) a else fallback
    }

    private fun upsertNodeKeyframe(
        keyframes: MutableList<Keyframe>,
        nodeId: String,
        frame: Int,
        property: KeyframeProperty,
        value: Vec3
    ) {
        val idx = keyframes.indexOfFirst {
            it.targetNodeId == nodeId &&
                it.targetBoneId == null &&
                it.frame == frame &&
                it.property == property
        }
        val kf = Keyframe(
            targetNodeId = nodeId,
            targetBoneId = null,
            frame = frame,
            property = property,
            vec3Value = value,
            interpolation = InterpolationType.EASE_IN_OUT,
            easing = EasingCurve.EASE_IN_OUT
        )
        if (idx >= 0) keyframes[idx] = kf else keyframes.add(kf)
    }
}
