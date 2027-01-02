package com.example.engine.animation

import com.example.engine.model.CameraData
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class ResolvedCameraPose(
    val cameraNodeId: String,
    val eye: Vec3,
    val target: Vec3,
    val up: Vec3,
    val fovDeg: Float,
    val nearClip: Float,
    val farClip: Float
)

/**
 * 100% Offline, Pure-Kotlin Deterministic Cinematic Camera Director Engine.
 *
 * Resolves multi-camera timeline cuts with optional smoothstep blends, Look-At target tracking
 * with Follow-Target relative framing offset, deterministic multi-preset camera shake, and
 * Rodrigues Dutch Roll so live CAMERA_VIEW preview and exported MP4 frames match identically.
 */
object CinematicCameraEngine {

    private const val TWO_PI = (2.0 * PI).toFloat()

    fun resolveDirectorCamera(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        frame: Float,
        fps: Int = scene.timeline.fps
    ): ResolvedCameraPose? {
        val cameraNodes = scene.nodes.filter { it.nodeType == NodeType.CAMERA }
        if (cameraNodes.isEmpty()) return null

        val cameraById = HashMap<String, SceneNode>(cameraNodes.size * 2)
        for (cam in cameraNodes) {
            cameraById[cam.id] = cam
        }

        val validCuts = scene.timeline.cameraCuts
            .filter { cameraById.containsKey(it.cameraNodeId) }
            .sortedBy { it.frame }

        if (validCuts.isNotEmpty()) {
            var activeIdx = -1
            for (i in validCuts.indices) {
                if (validCuts[i].frame.toFloat() <= frame) {
                    activeIdx = i
                } else {
                    break
                }
            }
            if (activeIdx < 0) activeIdx = 0

            val activeCut = validCuts[activeIdx]
            val activeCamNode = cameraById[activeCut.cameraNodeId] ?: return null
            val activePose = resolveSingleCamera(activeCamNode, scene, evaluated, frame, fps)

            if (activeCut.blendFrames > 0 && activeIdx > 0) {
                val blendStart = activeCut.frame.toFloat()
                val blendEnd = blendStart + activeCut.blendFrames.toFloat()
                if (frame >= blendStart && frame < blendEnd) {
                    val prevCut = validCuts[activeIdx - 1]
                    val prevCamNode = cameraById[prevCut.cameraNodeId]
                    if (prevCamNode != null && prevCamNode.id != activeCamNode.id) {
                        val prevPose = resolveSingleCamera(prevCamNode, scene, evaluated, frame, fps)
                        val rawT = ((frame - blendStart) / activeCut.blendFrames.toFloat()).coerceIn(0f, 1f)
                        val t = smoothstep(rawT)
                        val blendedEye = lerpVec3(prevPose.eye, activePose.eye, t)
                        val blendedTarget = lerpVec3(prevPose.target, activePose.target, t)
                        val blendedUpRaw = lerpVec3(prevPose.up, activePose.up, t)
                        val blendedUp = safeNormalized(blendedUpRaw, Vec3(0f, 1f, 0f))
                        val blendedFov = lerpFloat(prevPose.fovDeg, activePose.fovDeg, t)
                        val blendedNear = lerpFloat(prevPose.nearClip, activePose.nearClip, t)
                        val blendedFar = lerpFloat(prevPose.farClip, activePose.farClip, t)
                        return ResolvedCameraPose(
                            cameraNodeId = activeCamNode.id,
                            eye = blendedEye,
                            target = blendedTarget,
                            up = orthogonalizeUp(blendedTarget - blendedEye, blendedUp),
                            fovDeg = blendedFov,
                            nearClip = blendedNear,
                            farClip = blendedFar
                        )
                    }
                }
            }

            return activePose
        }

        val fallbackCam = cameraNodes.firstOrNull { it.camera?.isActive == true } ?: cameraNodes.first()
        return resolveSingleCamera(fallbackCam, scene, evaluated, frame, fps)
    }

    /**
     * Guards against non-finite values or degenerate `eye == target` vectors before building view matrices.
     */
    fun sanitizeCameraPose(pose: ResolvedCameraPose): ResolvedCameraPose {
        val eye = if (pose.eye.x.isFinite() && pose.eye.y.isFinite() && pose.eye.z.isFinite()) {
            pose.eye
        } else {
            Vec3(0f, 2f, 6f)
        }
        val rawForward = pose.target - eye
        val forwardOk = rawForward.x.isFinite() && rawForward.y.isFinite() && rawForward.z.isFinite() &&
            (rawForward.x * rawForward.x + rawForward.y * rawForward.y + rawForward.z * rawForward.z) > 1e-6f
        val target = if (forwardOk) pose.target else eye + Vec3(0f, 0f, -1f)
        val forward = safeNormalized(target - eye, Vec3(0f, 0f, -1f))
        val upFinite = pose.up.x.isFinite() && pose.up.y.isFinite() && pose.up.z.isFinite()
        val rawUp = if (upFinite) pose.up else Vec3(0f, 1f, 0f)
        val safeUp = orthogonalizeUp(forward, rawUp)
        val safeFov = if (pose.fovDeg.isFinite()) pose.fovDeg.coerceIn(18f, 105f) else 45f
        val safeNear = if (pose.nearClip.isFinite()) pose.nearClip.coerceIn(0.02f, 5f) else 0.05f
        val safeFar = if (pose.farClip.isFinite()) pose.farClip.coerceIn(maxOf(20f, safeNear + 5f), 500f) else 240f
        return pose.copy(
            eye = eye,
            target = target,
            up = safeUp,
            fovDeg = safeFov,
            nearClip = safeNear,
            farClip = safeFar
        )
    }

    /**
     * Resolves the effective director camera pose when in `CAMERA_VIEW` or during offscreen export.
     * Returns null when the viewport should remain in free/orbit/ortho editor camera mode.
     */
    fun resolveEffectiveCameraPose(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        frame: Float,
        forExport: Boolean,
        fps: Int = scene.timeline.fps
    ): ResolvedCameraPose? {
        if (scene.viewportCamera.preset != com.example.engine.model.CameraPreset.CAMERA_VIEW && !forExport) {
            return null
        }
        val raw = resolveDirectorCamera(scene, evaluated, frame, fps) ?: return null
        return sanitizeCameraPose(raw)
    }

    fun resolveSingleCamera(
        camNode: SceneNode,
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        frame: Float,
        fps: Int = scene.timeline.fps
    ): ResolvedCameraPose {
        val cam = camNode.camera ?: CameraData()
        val camState = evaluated.nodeStates[camNode.id]
        val worldMat = camState?.worldMatrix ?: camNode.transform.toMatrix()

        var eye = Vec3(worldMat[12], worldMat[13], worldMat[14])
        val baseForward = extractForwardFromMatrix(worldMat)
        val baseUp = extractUpFromMatrix(worldMat)
        var target = eye + baseForward
        var up = baseUp

        // Look-At target tracking + optional Follow-Target relative framing offset
        val targetId = cam.lookAtTargetNodeId
        if (!targetId.isNullOrBlank() && targetId != camNode.id) {
            val targetNode = scene.nodes.firstOrNull { it.id == targetId }
            val targetState = evaluated.nodeStates[targetId]
            if (targetNode != null && targetState != null) {
                val tw = targetState.worldMatrix
                val targetWorldPos = Vec3(tw[12], tw[13], tw[14])
                if (cam.followTargetOffset) {
                    val displacement = targetWorldPos - targetNode.transform.position
                    eye += displacement
                }
                target = Vec3(
                    targetWorldPos.x,
                    targetWorldPos.y + cam.lookAtHeightOffset,
                    targetWorldPos.z
                )
                up = Vec3(0f, 1f, 0f)
            }
        }

        // Deterministic multi-frequency Camera Shake
        val intensity = cam.shakeIntensity.coerceIn(0f, 1f)
        if (cam.shakePreset != CameraShakePreset.NONE && intensity > 0.001f) {
            val timeSec = frame / fps.coerceAtLeast(1).toFloat()
            val freq = cam.shakeFrequency.coerceIn(1f, 20f)
            val (eyeOffset, targetOffset) = computeShakeOffsets(
                preset = cam.shakePreset,
                intensity = intensity,
                frequencyHz = freq,
                timeSec = timeSec
            )
            eye += eyeOffset
            target += targetOffset
        }

        // Dutch Roll around forward viewing axis via Rodrigues' rotation formula
        val forwardAxis = safeNormalized(target - eye, Vec3(0f, 0f, -1f))
        val rollDeg = cam.dutchRollDeg.coerceIn(-35f, 35f)
        up = if (abs(rollDeg) > 1e-4f) {
            val canonicalUp = if (abs(forwardAxis.y) > 0.995f) Vec3(0f, 0f, -1f) else Vec3(0f, 1f, 0f)
            val orthoUp = orthogonalizeUp(forwardAxis, canonicalUp)
            rotateAroundAxis(orthoUp, forwardAxis, Math.toRadians(rollDeg.toDouble()).toFloat())
        } else {
            orthogonalizeUp(forwardAxis, up)
        }

        val fov = (camState?.cameraFov ?: cam.fov).coerceIn(18f, 105f)
        val near = cam.nearClip.coerceIn(0.02f, 5f)
        val far = cam.farClip.coerceIn(20f, 500f)

        return ResolvedCameraPose(
            cameraNodeId = camNode.id,
            eye = eye,
            target = target,
            up = up,
            fovDeg = fov,
            nearClip = near,
            farClip = far
        )
    }

    internal fun computeShakeOffsets(
        preset: CameraShakePreset,
        intensity: Float,
        frequencyHz: Float,
        timeSec: Float
    ): Pair<Vec3, Vec3> {
        val safeIntensity = intensity.coerceIn(0f, 1f)
        if (preset == CameraShakePreset.NONE || safeIntensity <= 0.001f) {
            return Vec3.ZERO to Vec3.ZERO
        }

        val (posAmp, tgtAmp, rateScale) = when (preset) {
            CameraShakePreset.NONE -> Triple(0f, 0f, 1f)
            CameraShakePreset.HANDHELD -> Triple(0.08f * safeIntensity, 0.06f * safeIntensity, 0.45f)
            CameraShakePreset.IMPACT -> Triple(0.20f * safeIntensity, 0.16f * safeIntensity, 1.15f)
            CameraShakePreset.EARTHQUAKE -> Triple(0.32f * safeIntensity, 0.24f * safeIntensity, 1.85f)
        }

        val w = TWO_PI * frequencyHz.coerceIn(1f, 20f) * rateScale * timeSec
        val px = (0.58f * sin(w * 1.00f + 0.35f) + 0.28f * cos(w * 2.13f + 1.10f) + 0.14f * sin(w * 3.71f + 2.40f)) * posAmp
        val py = (0.54f * cos(w * 1.17f + 0.90f) + 0.30f * sin(w * 2.47f + 0.45f) + 0.16f * cos(w * 4.03f + 1.80f)) * posAmp
        val pz = (0.50f * sin(w * 0.83f + 2.15f) + 0.32f * cos(w * 1.91f + 0.65f) + 0.18f * sin(w * 3.19f + 1.25f)) * (posAmp * 0.65f)

        val tx = (0.56f * cos(w * 1.09f + 1.40f) + 0.29f * sin(w * 2.31f + 0.20f) + 0.15f * cos(w * 3.53f + 2.05f)) * tgtAmp
        val ty = (0.55f * sin(w * 1.29f + 0.60f) + 0.30f * cos(w * 2.63f + 1.70f) + 0.15f * sin(w * 3.89f + 0.85f)) * tgtAmp
        val tz = (0.52f * cos(w * 0.97f + 2.75f) + 0.30f * sin(w * 2.07f + 1.35f) + 0.18f * cos(w * 3.37f + 0.15f)) * (tgtAmp * 0.55f)

        return Vec3(px, py, pz) to Vec3(tx, ty, tz)
    }

    private fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 = Vec3(
        a.x + (b.x - a.x) * t,
        a.y + (b.y - a.y) * t,
        a.z + (b.z - a.z) * t
    )

    private fun safeNormalized(v: Vec3, fallback: Vec3): Vec3 {
        val lenSq = v.x * v.x + v.y * v.y + v.z * v.z
        return if (lenSq > 1e-8f) v.normalized() else fallback
    }

    private fun orthogonalizeUp(forward: Vec3, desiredUp: Vec3): Vec3 {
        val f = safeNormalized(forward, Vec3(0f, 0f, -1f))
        var candidate = safeNormalized(desiredUp, Vec3(0f, 1f, 0f))
        if (abs(f.dot(candidate)) > 0.995f) {
            candidate = if (abs(f.y) > 0.995f) Vec3(0f, 0f, -1f) else Vec3(0f, 1f, 0f)
        }
        val proj = candidate - f * f.dot(candidate)
        return safeNormalized(proj, Vec3(0f, 1f, 0f))
    }

    private fun rotateAroundAxis(v: Vec3, unitAxis: Vec3, angleRad: Float): Vec3 {
        val c = cos(angleRad)
        val s = sin(angleRad)
        val kCrossV = unitAxis.cross(v)
        val kDotV = unitAxis.dot(v)
        val rotated = v * c + kCrossV * s + unitAxis * (kDotV * (1f - c))
        return safeNormalized(rotated, v)
    }

    private fun extractForwardFromMatrix(m: FloatArray): Vec3 {
        val fx = -m[8]
        val fy = -m[9]
        val fz = -m[10]
        return safeNormalized(Vec3(fx, fy, fz), Vec3(0f, 0f, -1f))
    }

    private fun extractUpFromMatrix(m: FloatArray): Vec3 {
        val ux = m[4]
        val uy = m[5]
        val uz = m[6]
        return safeNormalized(Vec3(ux, uy, uz), Vec3(0f, 1f, 0f))
    }
}
