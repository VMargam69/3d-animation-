package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Phase 4A: Universal Procedural Creature Motion Engine (100% Offline, Deterministic).
 *
 * Generates smooth [KeyframeProperty.BONE_ROTATION] tracks for any rigged creature:
 * - [animateBoneWave]: traveling sine wave for snakes, tails, dragon necks, and octopus tentacles.
 * - [animateWingFlap]: mirrored bird/dragon wing flapping with progressive outer-wing phase lag.
 * - [animateQuadrupedWalk]: 4-legged diagonal phase-offset walk gait with hip sway and head/tail balance.
 */
object CreatureMotionEngine {

    /**
     * Generates traveling sine-wave keyframes along a chain of bones matching [bonePrefix]
     * (e.g., `"Spine"`, `"Tail"`, `"Tentacle_1"`).
     */
    fun animateBoneWave(
        node: SceneNode,
        bonePrefix: String = "Spine",
        axis: String = "Y",
        amplitudeDeg: Float = 18f,
        speed: Float = 1.5f,
        phaseLag: Float = 0.6f,
        startFrame: Int = 0,
        endFrame: Int = 90,
        fps: Int = 24
    ): List<Keyframe> {
        val skeleton = node.skeleton ?: return emptyList()
        val chain = selectOrderedBoneChain(skeleton, bonePrefix)
        if (chain.isEmpty()) return emptyList()

        val fStart = startFrame.coerceAtLeast(0)
        val fEnd = max(fStart + 2, endFrame)
        val safeFps = fps.coerceAtLeast(1).toFloat()
        val amp = amplitudeDeg.coerceIn(-120f, 120f)
        val spd = speed.coerceIn(0.05f, 12f)
        val lag = phaseLag.coerceIn(-6f, 6f)
        val normAxis = axis.trim().uppercase().ifEmpty { "Y" }

        val frames = buildSampleFrames(fStart, fEnd)
        val keyframes = ArrayList<Keyframe>(frames.size * chain.size)

        for ((chainIdx, bone) in chain.withIndex()) {
            // Subtle progressive taper so base stays grounded and tip expresses fuller wave
            val taper = 0.72f + 0.28f * (chainIdx.toFloat() / max(1, chain.size - 1).toFloat())
            for (frame in frames) {
                val tSec = (frame - fStart).toFloat() / safeFps
                val angle = amp * taper * sin(tSec * spd * 2f * PI.toFloat() - chainIdx * lag)
                val rot = when (normAxis) {
                    "X" -> Vec3(bone.poseRotation.x + angle, bone.poseRotation.y, bone.poseRotation.z)
                    "Z" -> Vec3(bone.poseRotation.x, bone.poseRotation.y, bone.poseRotation.z + angle)
                    else -> Vec3(bone.poseRotation.x, bone.poseRotation.y + angle, bone.poseRotation.z)
                }
                keyframes += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = bone.id,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = rot,
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        }
        return keyframes
    }

    /**
     * Generates mirrored wing flapping keyframes for birds and dragons with progressive outer-wing phase lag.
     */
    fun animateWingFlap(
        node: SceneNode,
        leftPrefix: String = "L_Wing",
        rightPrefix: String = "R_Wing",
        amplitudeDeg: Float = 35f,
        speed: Float = 2.0f,
        startFrame: Int = 0,
        endFrame: Int = 90,
        fps: Int = 24
    ): List<Keyframe> {
        val skeleton = node.skeleton ?: return emptyList()
        val leftChain = selectOrderedBoneChain(skeleton, leftPrefix)
        val rightChain = selectOrderedBoneChain(skeleton, rightPrefix)
        if (leftChain.isEmpty() && rightChain.isEmpty()) return emptyList()

        val fStart = startFrame.coerceAtLeast(0)
        val fEnd = max(fStart + 2, endFrame)
        val safeFps = fps.coerceAtLeast(1).toFloat()
        val amp = amplitudeDeg.coerceIn(2f, 95f)
        val spd = speed.coerceIn(0.1f, 12f)
        val frames = buildSampleFrames(fStart, fEnd)

        val keyframes = ArrayList<Keyframe>(frames.size * (leftChain.size + rightChain.size))

        fun emitWingSide(chain: List<BoneNode>, mirrorSign: Float) {
            for ((idx, bone) in chain.withIndex()) {
                val outerLag = idx * 0.55f
                val segmentGain = when (idx) {
                    0 -> 1.00f
                    1 -> 0.85f
                    else -> 0.70f
                }
                for (frame in frames) {
                    val tSec = (frame - fStart).toFloat() / safeFps
                    val phase = tSec * spd * 2f * PI.toFloat() - outerLag
                    val rollDeg = mirrorSign * amp * segmentGain * sin(phase)
                    val featherPitchDeg = amp * 0.22f * segmentGain * cos(phase)
                    keyframes += Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = bone.id,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(
                            bone.poseRotation.x + featherPitchDeg,
                            bone.poseRotation.y,
                            bone.poseRotation.z + rollDeg
                        ),
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                }
            }
        }

        emitWingSide(leftChain, mirrorSign = 1f)
        emitWingSide(rightChain, mirrorSign = -1f)
        return keyframes
    }

    /**
     * Generates a 4-legged diagonal phase-offset walk cycle (`FL/BR` paired vs `FR/BL` paired)
     * plus body weight sway on pelvis/spine and subtle head & tail counter-balance.
     */
    fun animateQuadrupedWalk(
        node: SceneNode,
        speed: Float = 1.0f,
        strideDeg: Float = 24f,
        bodyWeight: Float = 0.5f,
        startFrame: Int = 0,
        endFrame: Int = 90,
        fps: Int = 24
    ): List<Keyframe> {
        val skeleton = node.skeleton ?: return emptyList()
        val fStart = startFrame.coerceAtLeast(0)
        val fEnd = max(fStart + 2, endFrame)
        val safeFps = fps.coerceAtLeast(1).toFloat()
        val spd = speed.coerceIn(0.1f, 8f)
        val stride = strideDeg.coerceIn(4f, 65f)
        val weight = bodyWeight.coerceIn(0f, 1.5f)
        val frames = buildSampleFrames(fStart, fEnd)

        val flUpper = skeleton.findBone("FL_Upper") ?: skeleton.findBone("fl_upper")
        val flLower = skeleton.findBone("FL_Lower") ?: skeleton.findBone("fl_lower")
        val flFoot = skeleton.findBone("FL_Foot") ?: skeleton.findBone("fl_foot")

        val frUpper = skeleton.findBone("FR_Upper") ?: skeleton.findBone("fr_upper")
        val frLower = skeleton.findBone("FR_Lower") ?: skeleton.findBone("fr_lower")
        val frFoot = skeleton.findBone("FR_Foot") ?: skeleton.findBone("fr_foot")

        val blUpper = skeleton.findBone("BL_Upper") ?: skeleton.findBone("bl_upper")
        val blLower = skeleton.findBone("BL_Lower") ?: skeleton.findBone("bl_lower")
        val blFoot = skeleton.findBone("BL_Foot") ?: skeleton.findBone("bl_foot")

        val brUpper = skeleton.findBone("BR_Upper") ?: skeleton.findBone("br_upper")
        val brLower = skeleton.findBone("BR_Lower") ?: skeleton.findBone("br_lower")
        val brFoot = skeleton.findBone("BR_Foot") ?: skeleton.findBone("br_foot")

        val pelvis = skeleton.findBone("Pelvis") ?: skeleton.findBone("Hips") ?: skeleton.bones.firstOrNull()
        val head = skeleton.findBone("Head")
        val tailBones = selectOrderedBoneChain(skeleton, "Tail")

        val keyframes = ArrayList<Keyframe>()

        fun emitLeg(upper: BoneNode?, lower: BoneNode?, foot: BoneNode?, phaseOffsetRad: Float) {
            for (frame in frames) {
                val tSec = (frame - fStart).toFloat() / safeFps
                val phase = tSec * spd * 2f * PI.toFloat() + phaseOffsetRad
                val swing = sin(phase)
                val lift = max(0f, cos(phase))

                if (upper != null) {
                    keyframes += Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = upper.id,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(
                            upper.poseRotation.x + stride * swing,
                            upper.poseRotation.y,
                            upper.poseRotation.z
                        ),
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                }
                if (lower != null) {
                    keyframes += Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = lower.id,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(
                            lower.poseRotation.x - stride * 0.85f * lift,
                            lower.poseRotation.y,
                            lower.poseRotation.z
                        ),
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                }
                if (foot != null) {
                    keyframes += Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = foot.id,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(
                            foot.poseRotation.x + stride * 0.35f * lift,
                            foot.poseRotation.y,
                            foot.poseRotation.z
                        ),
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                }
            }
        }

        // Diagonal quadruped trot/walk phase offsets: FL + BR vs FR + BL
        emitLeg(flUpper, flLower, flFoot, phaseOffsetRad = 0f)
        emitLeg(brUpper, brLower, brFoot, phaseOffsetRad = 0.15f * PI.toFloat())
        emitLeg(frUpper, frLower, frFoot, phaseOffsetRad = PI.toFloat())
        emitLeg(blUpper, blLower, blFoot, phaseOffsetRad = 1.15f * PI.toFloat())

        if (pelvis != null) {
            for (frame in frames) {
                val tSec = (frame - fStart).toFloat() / safeFps
                val phase = tSec * spd * 2f * PI.toFloat()
                val roll = 4.5f * weight * sin(phase)
                val pitch = 2.8f * weight * cos(phase * 2f)
                keyframes += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = pelvis.id,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = Vec3(
                        pelvis.poseRotation.x + pitch,
                        pelvis.poseRotation.y,
                        pelvis.poseRotation.z + roll
                    ),
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        }

        if (head != null) {
            for (frame in frames) {
                val tSec = (frame - fStart).toFloat() / safeFps
                val phase = tSec * spd * 2f * PI.toFloat()
                val headBob = -3.2f * weight * cos(phase * 2f)
                keyframes += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = head.id,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = Vec3(
                        head.poseRotation.x + headBob,
                        head.poseRotation.y,
                        head.poseRotation.z
                    ),
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        }

        for ((idx, tail) in tailBones.withIndex()) {
            for (frame in frames) {
                val tSec = (frame - fStart).toFloat() / safeFps
                val phase = tSec * spd * 2f * PI.toFloat() - idx * 0.5f
                val sway = 10f * weight * sin(phase)
                keyframes += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = tail.id,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = Vec3(
                        tail.poseRotation.x,
                        tail.poseRotation.y + sway,
                        tail.poseRotation.z
                    ),
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        }

        return keyframes
    }

    /**
     * Merges newly generated bone rotation keyframes into an existing scene keyframe list,
     * replacing any overlapping keyframes for the same `(targetNodeId, targetBoneId, frame, BONE_ROTATION)`.
     */
    fun mergeBoneKeyframes(existing: List<Keyframe>, incoming: List<Keyframe>): List<Keyframe> {
        if (incoming.isEmpty()) return existing
        val incomingKeys = HashSet<String>(incoming.size)
        for (kf in incoming) {
            incomingKeys += "${kf.targetNodeId}|${kf.targetBoneId}|${kf.frame}|${kf.property.name}"
        }
        val merged = ArrayList<Keyframe>(existing.size + incoming.size)
        for (kf in existing) {
            val key = "${kf.targetNodeId}|${kf.targetBoneId}|${kf.frame}|${kf.property.name}"
            if (key !in incomingKeys) merged += kf
        }
        merged.addAll(incoming)
        return merged.sortedWith(compareBy<Keyframe> { it.frame }.thenBy { it.targetNodeId }.thenBy { it.targetBoneId ?: "" })
    }

    internal fun selectOrderedBoneChain(skeleton: SkeletonData, rawPrefix: String): List<BoneNode> {
        val clean = rawPrefix.trim().lowercase().replace(" ", "_")
        if (clean.isEmpty()) return skeleton.bones

        val exactPrefix = skeleton.bones.filter { b ->
            val n = b.name.lowercase().replace(" ", "_")
            val id = b.id.lowercase().replace(" ", "_")
            n.startsWith(clean) || id.startsWith(clean)
        }
        val matched = if (exactPrefix.isNotEmpty()) {
            exactPrefix
        } else {
            skeleton.bones.filter { b ->
                val n = b.name.lowercase().replace(" ", "_")
                val id = b.id.lowercase().replace(" ", "_")
                n.contains(clean) || id.contains(clean)
            }
        }
        if (matched.isEmpty()) return emptyList()

        val depthMap = computeHierarchyDepths(skeleton)
        return matched.sortedWith(
            compareBy<BoneNode> { extractTrailingNumber(it.name) ?: extractTrailingNumber(it.id) ?: Int.MAX_VALUE }
                .thenBy { depthMap[it.id] ?: 0 }
                .thenBy { it.name }
        )
    }

    private fun extractTrailingNumber(text: String): Int? {
        var end = text.length
        while (end > 0 && !text[end - 1].isDigit()) end--
        if (end == 0) return null
        var start = end
        while (start > 0 && text[start - 1].isDigit()) start--
        return text.substring(start, end).toIntOrNull()
    }

    private fun computeHierarchyDepths(skeleton: SkeletonData): Map<String, Int> {
        val byId = skeleton.bones.associateBy { it.id }
        val depths = HashMap<String, Int>(skeleton.bones.size)
        fun depthOf(id: String, guard: Int = 0): Int {
            depths[id]?.let { return it }
            if (guard > 64) return guard
            val bone = byId[id] ?: return 0
            val d = if (bone.parentId == null) 0 else 1 + depthOf(bone.parentId, guard + 1)
            depths[id] = d
            return d
        }
        for (b in skeleton.bones) depthOf(b.id)
        return depths
    }

    private fun buildSampleFrames(startFrame: Int, endFrame: Int): List<Int> {
        val span = endFrame - startFrame
        val step = when {
            span <= 30 -> 2
            span <= 90 -> 3
            else -> max(3, span / 32)
        }
        val out = ArrayList<Int>(span / step + 2)
        var f = startFrame
        while (f < endFrame) {
            out += f
            f += step
        }
        if (out.isEmpty() || out.last() != endFrame) out += endFrame
        return out
    }
}
