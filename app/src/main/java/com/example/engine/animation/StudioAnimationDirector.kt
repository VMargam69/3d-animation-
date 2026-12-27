package com.example.engine.animation

import com.example.engine.model.CameraData
import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.StudioLookdevDirector
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Universal, zero-hardcoding 1-line studio animation director:
 * - Looping 360° turntable rotation baking
 * - Bounds-aware cinematic orbital camera rigs with unwrapped look-at yaw & dolly zoom
 * - Semi-implicit 2nd-order spring-damper secondary follow-through motion
 */
object StudioAnimationDirector {

    data class AnimBakeResult(
        val ok: Boolean,
        val targetNodeId: String,
        val keyframesAdded: Int,
        val startFrame: Int,
        val endFrame: Int,
        val summary: String
    )

    private const val MIN_SECONDS = 0.5f
    private const val MAX_SECONDS = 30.0f
    private const val MIN_FPS = 12
    private const val MAX_FPS = 60
    private const val MIN_FRAMES = 6
    private const val MAX_FRAMES = 360
    private const val SPRING_SUBSTEPS = 4
    private const val MAX_SPRING_SPEED = 10_000f

    fun bakeTurntable(
        node: SceneNode,
        keyframes: MutableList<Keyframe>,
        seconds: Float = 4.0f,
        turns: Float = 1.0f,
        axis: String = "y",
        ease: String = "linear",
        fps: Int = 30,
        startFrame: Int = 0
    ): AnimBakeResult {
        val clampedSec = sanitizeFloat(seconds, 4.0f, MIN_SECONDS, MAX_SECONDS)
        val clampedTurns = sanitizeFloat(turns, 1.0f, -10.0f, 10.0f)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).toInt().coerceIn(MIN_FRAMES, MAX_FRAMES)
        val endFrame = safeStart + totalFrames

        val normAxis = when (axis.trim().lowercase()) {
            "x" -> "x"
            "z" -> "z"
            else -> "y"
        }
        val isSmooth = ease.trim().lowercase().let { it == "ease_in_out" || it == "smooth" }
        val interp = if (isSmooth) InterpolationType.EASE_IN_OUT else InterpolationType.LINEAR
        val easing = if (isSmooth) EasingCurve.EASE_IN_OUT else EasingCurve.LINEAR
        val easeLabel = if (isSmooth) "ease_in_out" else "linear"

        keyframes.removeAll {
            it.targetNodeId == node.id &&
                it.property == KeyframeProperty.ROTATION &&
                it.frame in safeStart..endFrame
        }

        val baseRot = node.transform.rotation
        val totalDeg = clampedTurns * 360.0f
        var added = 0
        var prevFrame = -1
        for (step in 0..4) {
            val frac = step / 4.0f
            val frame = safeStart + (totalFrames * frac).roundToInt()
            if (frame == prevFrame) continue
            prevFrame = frame
            val delta = totalDeg * frac
            val rot = when (normAxis) {
                "x" -> Vec3(baseRot.x + delta, baseRot.y, baseRot.z)
                "z" -> Vec3(baseRot.x, baseRot.y, baseRot.z + delta)
                else -> Vec3(baseRot.x, baseRot.y + delta, baseRot.z)
            }
            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = finiteVec3(rot),
                    interpolation = interp,
                    easing = easing
                )
            )
            added++
        }

        val summary = "TURNTABLE[OK][${node.name}]: turns=${"%.2f".format(clampedTurns)} axis=$normAxis ease=$easeLabel frames=$safeStart..$endFrame keys=$added"
        return AnimBakeResult(true, node.id, added, safeStart, endFrame, summary)
    }

    fun bakeCameraOrbit(
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        targetName: String? = null,
        seconds: Float = 5.0f,
        sweepDeg: Float = 360.0f,
        elevationDeg: Float = 22.0f,
        lensMm: Float = 50.0f,
        fillRatio: Float = 0.72f,
        dollyZoom: Float = 0.0f,
        fps: Int = 30,
        startFrame: Int = 0
    ): AnimBakeResult {
        val bounds = StudioLookdevDirector.computeWorldBounds(nodes, targetName)
        val clampedSec = sanitizeFloat(seconds, 5.0f, MIN_SECONDS, MAX_SECONDS)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val clampedSweep = sanitizeFloat(sweepDeg, 360.0f, -720.0f, 720.0f)
        val clampedElev = sanitizeFloat(elevationDeg, 22.0f, -15.0f, 80.0f)
        val clampedLens = sanitizeFloat(lensMm, 50.0f, 18.0f, 135.0f)
        val clampedFill = sanitizeFloat(fillRatio, 0.72f, 0.45f, 0.90f)
        val clampedDolly = sanitizeFloat(dollyZoom, 0.0f, -0.5f, 0.8f)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).toInt().coerceIn(MIN_FRAMES, MAX_FRAMES)
        val endFrame = safeStart + totalFrames

        val fovDeg = (2.0 * atan(12.0 / clampedLens.toDouble()) * 180.0 / PI).toFloat().coerceIn(15f, 95f)
        val sinHalf = max(0.05f, sin(Math.toRadians(fovDeg * 0.5)).toFloat())
        val baseDist = max(0.35f, (max(0.35f, bounds.radius) / sinHalf) / clampedFill)
        val nearClip = max(0.02f, baseDist * 0.01f)
        val farClip = max(120f, baseDist * 12f)

        var existingIdx = -1
        for (i in nodes.indices) {
            val n = nodes[i]
            if (n.nodeType == NodeType.CAMERA) {
                if (n.name.equals(StudioLookdevDirector.HERO_CAMERA_NAME, ignoreCase = true)) {
                    existingIdx = i
                }
                val cam = n.camera
                if (cam != null && cam.isActive) {
                    nodes[i] = n.copy(camera = cam.copy(isActive = false))
                }
            }
        }

        val camData = CameraData(
            fov = fovDeg,
            nearClip = nearClip,
            farClip = farClip,
            isActive = true
        )
        val camIdx: Int
        val camId: String
        if (existingIdx >= 0) {
            val prev = nodes[existingIdx]
            nodes[existingIdx] = prev.copy(
                name = StudioLookdevDirector.HERO_CAMERA_NAME,
                camera = camData
            )
            camIdx = existingIdx
            camId = prev.id
        } else {
            val newCam = SceneNode(
                name = StudioLookdevDirector.HERO_CAMERA_NAME,
                nodeType = NodeType.CAMERA,
                primitiveKind = PrimitiveKind.CUSTOM,
                transform = Transform3D(),
                camera = camData
            )
            nodes.add(newCam)
            camIdx = nodes.lastIndex
            camId = newCam.id
        }

        keyframes.removeAll {
            it.targetNodeId == camId &&
                (it.property == KeyframeProperty.POSITION || it.property == KeyframeProperty.ROTATION) &&
                it.frame in safeStart..endFrame
        }

        val startAzRad = Math.toRadians(35.0)
        val sweepRad = Math.toRadians(clampedSweep.toDouble())
        val elevRad = Math.toRadians(clampedElev.toDouble())
        val cosElev = cos(elevRad).toFloat()
        val sinElev = sin(elevRad).toFloat()
        val center = bounds.center
        val minCamY = bounds.minY + 0.05f

        val steps = (totalFrames / 3).coerceIn(12, 64)
        val sampleFrames = (0..steps)
            .map { s -> safeStart + (totalFrames * (s.toFloat() / steps.toFloat())).roundToInt() }
            .distinct()

        var prevYawDeg = 0f
        var hasPrevYaw = false
        var frame0Pos = Vec3.ZERO
        var frame0Rot = Vec3.ZERO
        var added = 0

        for ((idx, frame) in sampleFrames.withIndex()) {
            val u = if (totalFrames > 0) (frame - safeStart).toFloat() / totalFrames.toFloat() else 0f
            val az = startAzRad + sweepRad * u.toDouble()
            val dist = max(0.25f, baseDist * (1.0f + clampedDolly * u))
            val pos = finiteVec3(
                Vec3(
                    center.x + cosElev * sin(az).toFloat() * dist,
                    max(minCamY, center.y + sinElev * dist),
                    center.z + cosElev * cos(az).toFloat() * dist
                )
            )
            val dx = center.x - pos.x
            val dy = center.y - pos.y
            val dz = center.z - pos.z
            val horiz = hypot(dx.toDouble(), dz.toDouble())
            val rawYawDeg = (atan2(dx.toDouble(), -dz.toDouble()) * 180.0 / PI).toFloat()
            val pitchDeg = (atan2(dy.toDouble(), horiz) * 180.0 / PI).toFloat()
            val yawDeg = if (!hasPrevYaw) {
                hasPrevYaw = true
                rawYawDeg
            } else {
                unwrapAngleDeg(prevYawDeg, rawYawDeg)
            }
            prevYawDeg = yawDeg
            val rot = finiteVec3(Vec3(pitchDeg, yawDeg, 0f))
            if (idx == 0) {
                frame0Pos = pos
                frame0Rot = rot
            }
            keyframes.add(
                Keyframe(
                    targetNodeId = camId,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = pos,
                    interpolation = InterpolationType.LINEAR,
                    easing = EasingCurve.LINEAR
                )
            )
            keyframes.add(
                Keyframe(
                    targetNodeId = camId,
                    frame = frame,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = rot,
                    interpolation = InterpolationType.LINEAR,
                    easing = EasingCurve.LINEAR
                )
            )
            added += 2
        }

        nodes[camIdx] = nodes[camIdx].copy(
            transform = Transform3D(position = frame0Pos, rotation = frame0Rot)
        )

        val summary = "CAMERA_ORBIT[OK][${StudioLookdevDirector.HERO_CAMERA_NAME}]: sweep=${"%.0f".format(clampedSweep)} elev=${"%.0f".format(clampedElev)} lens=${"%.0f".format(clampedLens)}mm dolly=${"%.2f".format(clampedDolly)} frames=$safeStart..$endFrame keys=$added"
        return AnimBakeResult(true, camId, added, safeStart, endFrame, summary)
    }

    fun bakeSpringFollow(
        leader: SceneNode,
        follower: SceneNode,
        keyframes: MutableList<Keyframe>,
        stiffness: Float = 18.0f,
        damping: Float = 4.5f,
        seconds: Float = 4.0f,
        fps: Int = 24,
        startFrame: Int = 0
    ): AnimBakeResult {
        val clampedStiff = sanitizeFloat(stiffness, 18.0f, 1.0f, 200.0f)
        val clampedDamp = sanitizeFloat(damping, 4.5f, 0.2f, 50.0f)
        val clampedSec = sanitizeFloat(seconds, 4.0f, MIN_SECONDS, MAX_SECONDS)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).toInt().coerceIn(MIN_FRAMES, MAX_FRAMES)
        val endFrame = safeStart + totalFrames

        // Snapshot leader keys prior to modifying follower keyframes.
        val leaderKeys = keyframes
            .filter { it.targetNodeId == leader.id && it.property == KeyframeProperty.POSITION }
            .sortedBy { it.frame }

        val leaderStartPos = samplePosition(leader, leaderKeys, safeStart.toFloat())
        val restOffset = finiteVec3(follower.transform.position - leaderStartPos)
        var x = finiteVec3(leaderStartPos + restOffset)
        var v = Vec3.ZERO

        keyframes.removeAll {
            it.targetNodeId == follower.id &&
                it.property == KeyframeProperty.POSITION &&
                it.frame in safeStart..endFrame
        }

        val dt = (1.0f / clampedFps.toFloat()) / SPRING_SUBSTEPS.toFloat()
        val sampleStride = if (totalFrames > 180) 2 else 1
        var added = 0

        for (i in 0..totalFrames) {
            if (i > 0) {
                for (s in 1..SPRING_SUBSTEPS) {
                    val fSub = (safeStart + i - 1).toFloat() + (s.toFloat() / SPRING_SUBSTEPS.toFloat())
                    val target = samplePosition(leader, leaderKeys, fSub) + restOffset
                    val accel = (target - x) * clampedStiff - v * clampedDamp
                    v = clampSpeed(finiteVec3(v + accel * dt))
                    x = finiteVec3(x + v * dt)
                }
            }
            if (i == 0 || i == totalFrames || i % sampleStride == 0) {
                keyframes.add(
                    Keyframe(
                        targetNodeId = follower.id,
                        frame = safeStart + i,
                        property = KeyframeProperty.POSITION,
                        vec3Value = x,
                        interpolation = InterpolationType.LINEAR,
                        easing = EasingCurve.LINEAR
                    )
                )
                added++
            }
        }

        val summary = "SPRING_FOLLOW[OK][${leader.name}->${follower.name}]: k=${"%.1f".format(clampedStiff)} c=${"%.1f".format(clampedDamp)} frames=$safeStart..$endFrame keys=$added"
        return AnimBakeResult(true, follower.id, added, safeStart, endFrame, summary)
    }

    fun sampleNodePositionAtFrame(node: SceneNode, keyframes: List<Keyframe>, frame: Int): Vec3 {
        val sorted = keyframes
            .filter { it.targetNodeId == node.id && it.property == KeyframeProperty.POSITION }
            .sortedBy { it.frame }
        return samplePosition(node, sorted, frame.toFloat())
    }

    private fun samplePosition(node: SceneNode, sortedKeys: List<Keyframe>, frame: Float): Vec3 {
        if (sortedKeys.isEmpty()) return finiteVec3(node.transform.position)
        if (frame <= sortedKeys.first().frame.toFloat()) return finiteVec3(sortedKeys.first().vec3Value)
        if (frame >= sortedKeys.last().frame.toFloat()) return finiteVec3(sortedKeys.last().vec3Value)

        var lo = 0
        var hi = sortedKeys.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (sortedKeys[mid].frame.toFloat() <= frame) lo = mid else hi = mid
        }
        val k0 = sortedKeys[lo]
        val k1 = sortedKeys[hi]
        val span = (k1.frame - k0.frame).toFloat()
        if (span <= 1e-6f) return finiteVec3(k1.vec3Value)
        val t = ((frame - k0.frame.toFloat()) / span).coerceIn(0f, 1f)
        return finiteVec3(k0.vec3Value + (k1.vec3Value - k0.vec3Value) * t)
    }

    private fun unwrapAngleDeg(prevDeg: Float, rawDeg: Float): Float {
        var delta = rawDeg - prevDeg
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        return prevDeg + delta
    }

    private fun sanitizeFloat(value: Float, fallback: Float, minVal: Float, maxVal: Float): Float =
        (if (value.isFinite()) value else fallback).coerceIn(minVal, maxVal)

    private fun finiteVec3(v: Vec3): Vec3 = Vec3(
        if (v.x.isFinite()) v.x else 0f,
        if (v.y.isFinite()) v.y else 0f,
        if (v.z.isFinite()) v.z else 0f
    )

    private fun clampSpeed(v: Vec3): Vec3 {
        val lenSq = v.x * v.x + v.y * v.y + v.z * v.z
        if (!lenSq.isFinite() || lenSq <= MAX_SPRING_SPEED * MAX_SPRING_SPEED) return v
        val scale = MAX_SPRING_SPEED / kotlin.math.sqrt(lenSq)
        return Vec3(v.x * scale, v.y * scale, v.z * scale)
    }
}
