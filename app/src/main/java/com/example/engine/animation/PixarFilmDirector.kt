package com.example.engine.animation

import com.example.engine.model.CameraCutMarker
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
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Universal, zero-hardcoding feature-film directing & 12-principles animation engine:
 * - Multi-shot lens-aware camera sequencer (`bakeShotList`)
 * - Volume-preserving squash & stretch with optional floor contact lock (`bakeSquashStretch`)
 * - Anticipation -> parabolic arc -> overshoot -> damped settle (`bakeAnimateArc`)
 * - Deterministic organic living-idle breathing & harmonic sway (`bakeLivingIdle`)
 */
object PixarFilmDirector {

    data class DirectorBakeResult(
        val ok: Boolean,
        val targetNodeId: String,
        val keyframesAdded: Int,
        val cutsAdded: Int,
        val startFrame: Int,
        val endFrame: Int,
        val summary: String
    )

    data class ShotSpec(
        val name: String,
        val frames: Int,
        val lensMm: Float = 50f,
        val rollDeg: Float = 0f,
        val camStart: Vec3? = null,
        val camEnd: Vec3? = null,
        val lookStart: Vec3? = null,
        val lookEnd: Vec3? = null,
        val targetName: String? = null,
        val angleDeg: Float = 32f,
        val elevationDeg: Float = 16f,
        val dolly: Float = 1.0f,
        val blendFrames: Int = 0,
        val ease: String = "ease_in_out"
    )

    private const val MAX_SHOTS = 24
    private const val MIN_FPS = 12
    private const val MAX_FPS = 60

    fun lensMmToVerticalFovDeg(lensMm: Float): Float {
        val clamped = sanitizeFloat(lensMm, 50f, 14f, 200f)
        val fovRad = 2.0 * atan(24.0 / (2.0 * clamped.toDouble()))
        return (fovRad * 180.0 / PI).toFloat().coerceIn(8f, 110f)
    }

    fun bakeShotList(
        shots: List<ShotSpec>,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        cameraCuts: MutableList<CameraCutMarker>,
        fps: Int = 24,
        startFrame: Int = 0,
        clearExisting: Boolean = true
    ): DirectorBakeResult {
        if (shots.isEmpty()) {
            return DirectorBakeResult(false, "", 0, 0, startFrame.coerceAtLeast(0), startFrame.coerceAtLeast(0), "SHOT_LIST[FAIL]: empty shot list")
        }
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val boundedShots = shots.take(MAX_SHOTS)

        if (clearExisting) {
            cameraCuts.clear()
        }
        for (i in nodes.indices) {
            val n = nodes[i]
            val cam = n.camera
            if (n.nodeType == NodeType.CAMERA && cam != null && cam.isActive) {
                nodes[i] = n.copy(camera = cam.copy(isActive = false))
            }
        }

        var cursor = safeStart
        var totalKf = 0
        var cutsAdded = 0
        var firstCamId = ""

        for ((idx, rawShot) in boundedShots.withIndex()) {
            val shotFrames = rawShot.frames.coerceIn(4, 720)
            val shotStart = cursor
            val shotEnd = cursor + shotFrames - 1

            val safeLabel = rawShot.name.trim().ifEmpty { "Shot_${idx + 1}" }
            val sanitized = safeLabel.replace(Regex("[^A-Za-z0-9_]+"), "_").trim('_').ifEmpty { "Cut" }
            val camName = "Shot_${"%02d".format(idx + 1)}_$sanitized"

            val bounds = StudioLookdevDirector.computeWorldBounds(nodes, rawShot.targetName)
            val defaultLook = if (bounds.hasGeometry) bounds.center else Vec3(0f, 0.8f, 0f)
            val lookStart = finiteVec3(rawShot.lookStart ?: defaultLook)
            val lookEnd = finiteVec3(rawShot.lookEnd ?: lookStart)

            val fovDeg = lensMmToVerticalFovDeg(rawShot.lensMm)
            val sinHalf = max(0.05f, sin(Math.toRadians(fovDeg * 0.5)).toFloat())
            val baseRadius = if (bounds.hasGeometry) max(0.4f, bounds.radius) else 1.5f
            val baseDist = max(0.6f, (baseRadius / sinHalf) / 0.72f)
            val azRad = Math.toRadians(sanitizeFloat(rawShot.angleDeg, 32f, -360f, 360f).toDouble())
            val elRad = Math.toRadians(sanitizeFloat(rawShot.elevationDeg, 16f, -35f, 80f).toDouble())
            val dolly = sanitizeFloat(rawShot.dolly, 1.0f, 0.25f, 4.0f)
            val dir = Vec3(
                (cos(elRad) * sin(azRad)).toFloat(),
                sin(elRad).toFloat(),
                (cos(elRad) * cos(azRad)).toFloat()
            )
            val camStart = finiteVec3(rawShot.camStart ?: (lookStart + dir * baseDist))
            val camEnd = finiteVec3(
                rawShot.camEnd ?: if (rawShot.camStart != null) {
                    lookEnd + (camStart - lookStart) * dolly
                } else {
                    lookEnd + dir * (baseDist * dolly)
                }
            )
            val rollDeg = sanitizeFloat(rawShot.rollDeg, 0f, -85f, 85f)

            val camData = CameraData(
                fov = fovDeg,
                nearClip = 0.05f,
                farClip = max(250f, baseDist * 12f),
                isActive = (idx == 0),
                dutchRollDeg = rollDeg
            )
            val existingIdx = nodes.indexOfLast { it.nodeType == NodeType.CAMERA && it.name.equals(camName, ignoreCase = true) }
            val camIdx: Int
            val camId: String
            if (existingIdx >= 0) {
                val prev = nodes[existingIdx]
                nodes[existingIdx] = prev.copy(name = camName, camera = camData)
                camIdx = existingIdx
                camId = prev.id
            } else {
                val created = SceneNode(
                    name = camName,
                    nodeType = NodeType.CAMERA,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(),
                    camera = camData
                )
                nodes.add(created)
                camIdx = nodes.lastIndex
                camId = created.id
            }
            if (idx == 0) firstCamId = camId

            keyframes.removeAll {
                it.targetNodeId == camId &&
                    (it.property == KeyframeProperty.POSITION ||
                        it.property == KeyframeProperty.ROTATION ||
                        it.property == KeyframeProperty.CAMERA_FOV) &&
                    it.frame in shotStart..shotEnd
            }

            val isStatic = (camStart == camEnd && lookStart == lookEnd && abs(rollDeg) < 1e-3f)
            val samples = if (isStatic) 2 else 6
            val isLinear = rawShot.ease.trim().lowercase() == "linear"
            val interp = if (isLinear) InterpolationType.LINEAR else InterpolationType.EASE_IN_OUT
            val easing = if (isLinear) EasingCurve.LINEAR else EasingCurve.EASE_IN_OUT

            var prevYaw = 0f
            var hasPrevYaw = false
            var frame0Pos = camStart
            var frame0Rot = Vec3.ZERO
            val sampleFrames = (0 until samples)
                .map { s -> shotStart + ((shotEnd - shotStart) * (s.toFloat() / (samples - 1).toFloat())).roundToInt() }
                .distinct()

            for ((si, f) in sampleFrames.withIndex()) {
                val rawU = if (shotEnd > shotStart) (f - shotStart).toFloat() / (shotEnd - shotStart).toFloat() else 0f
                val u = if (isLinear) rawU else smoothstep(rawU)
                val pos = finiteVec3(camStart + (camEnd - camStart) * u)
                val look = finiteVec3(lookStart + (lookEnd - lookStart) * u)
                val dx = look.x - pos.x
                val dy = look.y - pos.y
                val dz = look.z - pos.z
                val horiz = hypot(dx.toDouble(), dz.toDouble())
                val rawYaw = (atan2(dx.toDouble(), -dz.toDouble()) * 180.0 / PI).toFloat()
                val pitch = (atan2(dy.toDouble(), horiz) * 180.0 / PI).toFloat()
                val yaw = if (!hasPrevYaw) {
                    hasPrevYaw = true
                    rawYaw
                } else {
                    unwrapAngleDeg(prevYaw, rawYaw)
                }
                prevYaw = yaw
                val rot = finiteVec3(Vec3(pitch, yaw, rollDeg))
                if (si == 0) {
                    frame0Pos = pos
                    frame0Rot = rot
                }
                keyframes.add(Keyframe(targetNodeId = camId, frame = f, property = KeyframeProperty.POSITION, vec3Value = pos, interpolation = interp, easing = easing))
                keyframes.add(Keyframe(targetNodeId = camId, frame = f, property = KeyframeProperty.ROTATION, vec3Value = rot, interpolation = interp, easing = easing))
                keyframes.add(Keyframe(targetNodeId = camId, frame = f, property = KeyframeProperty.CAMERA_FOV, floatValue = fovDeg, interpolation = interp, easing = easing))
                totalKf += 3
            }

            nodes[camIdx] = nodes[camIdx].copy(transform = Transform3D(position = frame0Pos, rotation = frame0Rot))
            cameraCuts.add(
                CameraCutMarker(
                    id = UUID.randomUUID().toString(),
                    frame = shotStart,
                    cameraNodeId = camId,
                    blendFrames = rawShot.blendFrames.coerceIn(0, 30),
                    label = safeLabel
                )
            )
            cutsAdded++
            cursor += shotFrames
        }

        cameraCuts.sortBy { it.frame }
        val endFrame = (cursor - 1).coerceAtLeast(safeStart)
        val summary = "SHOT_LIST[OK]: shots=$cutsAdded fps=$clampedFps frames=$safeStart..$endFrame keys=$totalKf"
        return DirectorBakeResult(true, firstCamId, totalKf, cutsAdded, safeStart, endFrame, summary)
    }

    fun bakeSquashStretch(
        node: SceneNode,
        keyframes: MutableList<Keyframe>,
        seconds: Float = 1.0f,
        squash: Float = 0.75f,
        stretch: Float = 1.28f,
        anticipation: Float = 0.18f,
        cycles: Int = 1,
        fps: Int = 24,
        startFrame: Int = 0,
        groundLock: Boolean = true
    ): DirectorBakeResult {
        val clampedSec = sanitizeFloat(seconds, 1.0f, 0.2f, 20f)
        val clampedSquash = sanitizeFloat(squash, 0.75f, 0.45f, 0.98f)
        val clampedStretch = sanitizeFloat(stretch, 1.28f, 1.02f, 1.85f)
        val clampedAnt = sanitizeFloat(anticipation, 0.18f, 0f, 0.35f)
        val clampedCycles = cycles.coerceIn(1, 10)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).roundToInt().coerceIn(6, 480)
        val endFrame = safeStart + totalFrames

        val baseScale = finiteVec3(node.transform.scale)
        val basePos = finiteVec3(node.transform.position)
        val halfH = computeNodeHalfHeight(node, baseScale)

        keyframes.removeAll {
            it.targetNodeId == node.id &&
                (it.property == KeyframeProperty.SCALE || (groundLock && it.property == KeyframeProperty.POSITION)) &&
                it.frame in safeStart..endFrame
        }

        val cycleSpan = totalFrames.toFloat() / clampedCycles.toFloat()
        val beats = ArrayList<Pair<Float, Float>>(6)
        beats.add(0.00f to 1.00f)
        if (clampedAnt > 0.02f) {
            beats.add(clampedAnt to (1.0f - (1.0f - clampedSquash) * 0.65f))
        }
        beats.add(max(clampedAnt + 0.06f, 0.42f).coerceAtMost(0.58f) to clampedStretch)
        beats.add(0.72f to clampedSquash)
        beats.add(0.88f to (1.0f + (clampedStretch - 1.0f) * 0.25f))
        beats.add(1.00f to 1.00f)

        var added = 0
        var prevFrame = -1
        for (c in 0 until clampedCycles) {
            val cStart = safeStart + c * cycleSpan
            for ((t, syRaw) in beats) {
                val frame = (cStart + t * cycleSpan).roundToInt().coerceIn(safeStart, endFrame)
                if (frame == prevFrame) continue
                prevFrame = frame
                val sy = sanitizeFloat(syRaw, 1f, 0.3f, 2.5f)
                val sXZ = 1.0f / sqrt(sy.toDouble()).toFloat()
                val scaleVec = finiteVec3(Vec3(baseScale.x * sXZ, baseScale.y * sy, baseScale.z * sXZ))
                keyframes.add(
                    Keyframe(
                        targetNodeId = node.id,
                        frame = frame,
                        property = KeyframeProperty.SCALE,
                        vec3Value = scaleVec,
                        interpolation = InterpolationType.EASE_IN_OUT,
                        easing = EasingCurve.EASE_IN_OUT
                    )
                )
                added++
                if (groundLock) {
                    val deltaY = (sy - 1.0f) * halfH
                    keyframes.add(
                        Keyframe(
                            targetNodeId = node.id,
                            frame = frame,
                            property = KeyframeProperty.POSITION,
                            vec3Value = finiteVec3(Vec3(basePos.x, basePos.y + deltaY, basePos.z)),
                            interpolation = InterpolationType.EASE_IN_OUT,
                            easing = EasingCurve.EASE_IN_OUT
                        )
                    )
                    added++
                }
            }
        }

        val summary = "SQUASH_STRETCH[OK][${node.name}]: squash=${"%.2f".format(clampedSquash)} stretch=${"%.2f".format(clampedStretch)} cycles=$clampedCycles groundLock=$groundLock frames=$safeStart..$endFrame keys=$added"
        return DirectorBakeResult(true, node.id, added, 0, safeStart, endFrame, summary)
    }

    fun bakeAnimateArc(
        node: SceneNode,
        keyframes: MutableList<Keyframe>,
        to: Vec3? = null,
        delta: Vec3? = null,
        seconds: Float = 1.5f,
        arcHeight: Float = 1.2f,
        anticipation: Float = 0.15f,
        overshoot: Float = 0.12f,
        bankDeg: Float = 10f,
        autoSquash: Boolean = true,
        fps: Int = 24,
        startFrame: Int = 0
    ): DirectorBakeResult {
        val clampedSec = sanitizeFloat(seconds, 1.5f, 0.25f, 20f)
        val clampedArc = sanitizeFloat(arcHeight, 1.2f, -10f, 25f)
        val clampedAnt = sanitizeFloat(anticipation, 0.15f, 0f, 0.35f)
        val clampedOver = sanitizeFloat(overshoot, 0.12f, 0f, 0.30f)
        val clampedBank = sanitizeFloat(bankDeg, 10f, -45f, 45f)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).roundToInt().coerceIn(8, 480)
        val endFrame = safeStart + totalFrames

        val basePos = finiteVec3(node.transform.position)
        val baseRot = finiteVec3(node.transform.rotation)
        val baseScale = finiteVec3(node.transform.scale)
        val endPos = finiteVec3(to ?: (basePos + (delta ?: Vec3(2f, 0f, 0f))))
        val disp = finiteVec3(endPos - basePos)
        val horizLen = hypot(disp.x.toDouble(), disp.z.toDouble()).toFloat()
        val bankAxisX = if (horizLen > 1e-4f) disp.z / horizLen else 0f
        val bankAxisZ = if (horizLen > 1e-4f) -disp.x / horizLen else 1f

        val doBank = abs(clampedBank) > 0.01f
        keyframes.removeAll {
            it.targetNodeId == node.id &&
                (it.property == KeyframeProperty.POSITION ||
                    (doBank && it.property == KeyframeProperty.ROTATION) ||
                    (autoSquash && it.property == KeyframeProperty.SCALE)) &&
                it.frame in safeStart..endFrame
        }

        val settleSpan = if (clampedOver > 0.005f) 0.20f else 0.0f
        val flightEnd = (1.0f - settleSpan).coerceAtLeast(clampedAnt + 0.20f)
        val sampleCount = 13
        var added = 0
        var prevFrame = -1

        for (i in 0 until sampleCount) {
            val u = i.toFloat() / (sampleCount - 1).toFloat()
            val frame = safeStart + (totalFrames * u).roundToInt()
            if (frame == prevFrame) continue
            prevFrame = frame

            val pos: Vec3
            val bankFactor: Float
            val sy: Float
            when {
                i == 0 -> {
                    pos = basePos
                    bankFactor = 0f
                    sy = 1.0f
                }
                i == sampleCount - 1 -> {
                    pos = endPos
                    bankFactor = 0f
                    sy = 1.0f
                }
                clampedAnt > 0.001f && u <= clampedAnt -> {
                    val u1 = (u / clampedAnt).coerceIn(0f, 1f)
                    val pull = 0.12f * sin(PI * u1.toDouble()).toFloat()
                    pos = finiteVec3(basePos - disp * pull)
                    bankFactor = -0.35f * sin(PI * u1.toDouble()).toFloat()
                    sy = 0.84f
                }
                u <= flightEnd -> {
                    val s = ((u - clampedAnt) / max(1e-4f, flightEnd - clampedAnt)).coerceIn(0f, 1f)
                    val sm = smoothstep(s)
                    val arcY = 4.0f * s * (1.0f - s) * clampedArc
                    val overPush = clampedOver * s * s
                    pos = finiteVec3(basePos + disp * (sm + overPush) + Vec3(0f, arcY, 0f))
                    bankFactor = sin(PI * s.toDouble()).toFloat()
                    sy = if (s in 0.15f..0.85f) 1.18f else 0.90f
                }
                else -> {
                    val u3 = ((u - flightEnd) / max(1e-4f, 1.0f - flightEnd)).coerceIn(0f, 1f)
                    val settle = (1.0f - u3) * (1.0f - u3)
                    pos = finiteVec3(endPos + disp * (clampedOver * settle))
                    bankFactor = -0.25f * settle
                    sy = if (u3 < 0.5f) 0.80f else (1.0f - 0.10f * settle)
                }
            }

            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = pos,
                    interpolation = InterpolationType.LINEAR,
                    easing = EasingCurve.LINEAR
                )
            )
            added++

            if (doBank) {
                val rot = finiteVec3(
                    Vec3(
                        baseRot.x + clampedBank * bankAxisX * bankFactor,
                        baseRot.y,
                        baseRot.z + clampedBank * bankAxisZ * bankFactor
                    )
                )
                keyframes.add(
                    Keyframe(
                        targetNodeId = node.id,
                        frame = frame,
                        property = KeyframeProperty.ROTATION,
                        vec3Value = rot,
                        interpolation = InterpolationType.LINEAR,
                        easing = EasingCurve.LINEAR
                    )
                )
                added++
            }

            if (autoSquash) {
                val safeSy = sanitizeFloat(sy, 1f, 0.45f, 1.85f)
                val sXZ = 1.0f / sqrt(safeSy.toDouble()).toFloat()
                keyframes.add(
                    Keyframe(
                        targetNodeId = node.id,
                        frame = frame,
                        property = KeyframeProperty.SCALE,
                        vec3Value = finiteVec3(Vec3(baseScale.x * sXZ, baseScale.y * safeSy, baseScale.z * sXZ)),
                        interpolation = InterpolationType.EASE_IN_OUT,
                        easing = EasingCurve.EASE_IN_OUT
                    )
                )
                added++
            }
        }

        val summary = "ANIMATE_ARC[OK][${node.name}]: arc=${"%.2f".format(clampedArc)} over=${"%.2f".format(clampedOver)} bank=${"%.1f".format(clampedBank)} autoSquash=$autoSquash frames=$safeStart..$endFrame keys=$added"
        return DirectorBakeResult(true, node.id, added, 0, safeStart, endFrame, summary)
    }

    fun bakeLivingIdle(
        node: SceneNode,
        keyframes: MutableList<Keyframe>,
        seconds: Float = 4.0f,
        breathAmp: Float = 0.025f,
        swayDeg: Float = 2.5f,
        cycleSec: Float = 2.6f,
        seed: Int = 1,
        fps: Int = 24,
        startFrame: Int = 0
    ): DirectorBakeResult {
        val clampedSec = sanitizeFloat(seconds, 4.0f, 0.5f, 30f)
        val clampedBreath = sanitizeFloat(breathAmp, 0.025f, 0.002f, 0.15f)
        val clampedSway = sanitizeFloat(swayDeg, 2.5f, 0f, 20f)
        val clampedCycle = sanitizeFloat(cycleSec, 2.6f, 0.6f, 10f)
        val clampedFps = fps.coerceIn(MIN_FPS, MAX_FPS)
        val safeStart = startFrame.coerceAtLeast(0)
        val totalFrames = (clampedSec * clampedFps).roundToInt().coerceIn(6, 720)
        val endFrame = safeStart + totalFrames

        val basePos = finiteVec3(node.transform.position)
        val baseRot = finiteVec3(node.transform.rotation)
        val baseScale = finiteVec3(node.transform.scale)

        // Deterministic seeded phase offsets (no unseeded RNG).
        val phaseA = (seed * 1.6180339) % (2.0 * PI)
        val phaseB = (seed * 2.4142135 + 0.7) % (2.0 * PI)
        val phaseC = (seed * 3.1415926 + 1.3) % (2.0 * PI)

        keyframes.removeAll {
            it.targetNodeId == node.id &&
                (it.property == KeyframeProperty.POSITION ||
                    it.property == KeyframeProperty.ROTATION ||
                    it.property == KeyframeProperty.SCALE) &&
                it.frame in safeStart..endFrame
        }

        val stride = max(2, clampedFps / 6)
        val frames = LinkedHashSet<Int>()
        var f = safeStart
        while (f < endFrame) {
            frames.add(f)
            f += stride
        }
        frames.add(endFrame)

        var added = 0
        for (frame in frames) {
            val t = (frame - safeStart).toDouble() / clampedFps.toDouble()
            val breath = sin(2.0 * PI * t / clampedCycle.toDouble() + phaseA).toFloat()
            val sy = (1.0f + clampedBreath * breath).coerceAtLeast(0.5f)
            val sXZ = 1.0f / sqrt(sy.toDouble()).toFloat()
            val bobY = clampedBreath * 0.4f * breath
            val rx = clampedSway * 0.45f * sin(2.0 * PI * t / (clampedCycle * 1.3) + phaseB).toFloat()
            val ry = clampedSway * sin(2.0 * PI * t / (clampedCycle * 1.7) + phaseC).toFloat()
            val rz = clampedSway * 0.35f * cos(2.0 * PI * t / (clampedCycle * 1.1) + phaseA).toFloat()

            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.SCALE,
                    vec3Value = finiteVec3(Vec3(baseScale.x * sXZ, baseScale.y * sy, baseScale.z * sXZ)),
                    interpolation = InterpolationType.EASE_IN_OUT,
                    easing = EasingCurve.EASE_IN_OUT
                )
            )
            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = finiteVec3(Vec3(basePos.x, basePos.y + bobY, basePos.z)),
                    interpolation = InterpolationType.EASE_IN_OUT,
                    easing = EasingCurve.EASE_IN_OUT
                )
            )
            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = finiteVec3(Vec3(baseRot.x + rx, baseRot.y + ry, baseRot.z + rz)),
                    interpolation = InterpolationType.EASE_IN_OUT,
                    easing = EasingCurve.EASE_IN_OUT
                )
            )
            added += 3
        }

        val summary = "LIVING_IDLE[OK][${node.name}]: breath=${"%.3f".format(clampedBreath)} sway=${"%.1f".format(clampedSway)} seed=$seed frames=$safeStart..$endFrame keys=$added"
        return DirectorBakeResult(true, node.id, added, 0, safeStart, endFrame, summary)
    }

    private fun computeNodeHalfHeight(node: SceneNode, scale: Vec3): Float {
        val mesh = node.mesh
        if (mesh != null && mesh.vertexCount > 0) {
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (i in 0 until mesh.vertexCount) {
                val y = mesh.vertices[i * 3 + 1]
                if (!y.isFinite()) continue
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            if (minY.isFinite() && maxY.isFinite() && maxY >= minY) {
                return max(0.05f, (maxY - minY) * 0.5f * abs(scale.y))
            }
        }
        return max(0.05f, 0.5f * abs(scale.y))
    }

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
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
}
