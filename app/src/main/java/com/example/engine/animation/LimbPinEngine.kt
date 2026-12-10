package com.example.engine.animation

import com.example.engine.model.EasingCurve
import com.example.engine.model.Math3D
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.max

/**
 * Result of pinning a limb effector in world space across a frame range.
 */
data class LimbPinResult(
    val chainName: String,
    val startFrame: Int,
    val endFrame: Int,
    val sampledFrameCount: Int,
    val keyframesWritten: Int,
    val maxDriftMeters: Float,
    val reachClampedFrames: Int
)

/**
 * Clean-room Limb Pinning & Foot-Lock Engine.
 *
 * Locks any limb effector (`L_LEG`, `R_LEG`, `L_ARM`, `R_ARM`, or multi-bone chain) to a fixed
 * world-space anchor `(pinX, pinY, pinZ)` across `[startFrame..endFrame]`, eliminating foot
 * sliding during walks, crouches, lunges, and grounded hand/weapon contacts.
 */
object LimbPinEngine {

    /**
     * Pins [chainRaw] on [nodeId] to [pinWorld] across `[startFrame..endFrame]`.
     * Evaluates animated root/pelvis transforms at sampled frames (including every existing node
     * keyframe in the range) and solves IK at each frame to keep effector drift < 1 cm whenever reachable.
     */
    fun pinLimbAcrossRange(
        scene: SceneDocument,
        nodeId: String,
        chainRaw: String,
        pinWorld: Vec3,
        startFrame: Int,
        endFrame: Int,
        poleWorldDir: Vec3 = Vec3.ZERO
    ): Pair<SceneDocument, LimbPinResult?> {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return scene to null
        val skel = node.skeleton ?: return scene to null
        val chain = IkSolverEngine.resolveBoneChain(skel, chainRaw)
        if (chain.isEmpty()) return scene to null

        val sFrame = startFrame.coerceIn(0, 18_000)
        val eFrame = endFrame.coerceIn(sFrame, 18_000)
        val span = eFrame - sFrame
        val step = when {
            span <= 24 -> 1
            span <= 90 -> 2
            else -> 3
        }

        // Collect all sample frames: regular grid + exact start/end + any existing keyframes on this node
        val frameSet = sortedSetOf<Int>()
        var f = sFrame
        while (f <= eFrame) {
            frameSet.add(f)
            f += step
        }
        frameSet.add(sFrame)
        frameSet.add(eFrame)
        scene.timeline.keyframes
            .filter { it.targetNodeId == nodeId && it.frame in sFrame..eFrame }
            .forEach { frameSet.add(it.frame) }

        val updatedKeyframes = scene.timeline.keyframes.toMutableList()
        var maxDrift = 0f
        var clampedFrames = 0
        var writtenCount = 0
        var latestPoseMap: Map<String, Vec3> = emptyMap()

        // Use linear easing between densely sampled pin frames so foot stays locked flat on the floor
        val sampleEasing = if (span == 0) EasingCurve.EASE_IN_OUT else EasingCurve.LINEAR

        for (sampleFrame in frameSet) {
            val evaluated = AnimationEvaluator.evaluate(scene, sampleFrame.toFloat())
            val nodeState = evaluated.nodeStates[nodeId]
            val worldMat = nodeState?.worldMatrix ?: Math3D.createTrsMatrix(
                node.transform.position,
                node.transform.rotation,
                node.transform.scale
            )
            val currentPose = skel.bones.associate { b ->
                b.id to (nodeState?.boneRotations?.get(b.id) ?: b.poseRotation)
            }

            val solved = IkSolverEngine.solveChainIk(
                skeleton = skel,
                nodeWorldMatrix = worldMat,
                currentPose = currentPose,
                chainRaw = chainRaw,
                targetWorld = pinWorld,
                poleWorldDir = poleWorldDir
            ) ?: continue

            if (solved.errorMeters > maxDrift) maxDrift = solved.errorMeters
            if (solved.reachClamped) clampedFrames++
            if (sampleFrame == sFrame || latestPoseMap.isEmpty()) {
                latestPoseMap = solved.boneRotations
            }
            for ((boneId, rotDeg) in solved.boneRotations) {
                IkSolverEngine.upsertBoneKeyframe(
                    keyframes = updatedKeyframes,
                    nodeId = nodeId,
                    boneId = boneId,
                    frame = sampleFrame,
                    rotDeg = rotDeg,
                    easing = sampleEasing
                )
                writtenCount++
            }
        }

        val updatedNodes = if (latestPoseMap.isNotEmpty()) {
            scene.nodes.map { n ->
                if (n.id == nodeId && n.skeleton != null) {
                    val bones = n.skeleton.bones.map { b ->
                        latestPoseMap[b.id]?.let { b.copy(poseRotation = it) } ?: b
                    }
                    n.copy(skeleton = SkeletonData(bones))
                } else {
                    n
                }
            }
        } else {
            scene.nodes
        }

        val updatedScene = scene.copy(
            nodes = updatedNodes,
            timeline = scene.timeline.copy(
                totalFrames = max(scene.timeline.totalFrames, eFrame),
                keyframes = updatedKeyframes
            ),
            updatedAt = System.currentTimeMillis()
        )

        return updatedScene to LimbPinResult(
            chainName = chainRaw,
            startFrame = sFrame,
            endFrame = eFrame,
            sampledFrameCount = frameSet.size,
            keyframesWritten = writtenCount,
            maxDriftMeters = maxDrift,
            reachClampedFrames = clampedFrames
        )
    }
}
