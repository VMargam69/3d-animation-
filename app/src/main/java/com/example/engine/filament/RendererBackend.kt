package com.example.engine.filament

import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.IkSolver
import com.example.engine.gl.RenderConfig
import com.example.engine.model.Aabb3D
import com.example.engine.model.CameraPreset
import com.example.engine.model.CullMode
import com.example.engine.model.EditorMode
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.IkLimb
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class GizmoAxisHit {
    NONE,
    X,
    Y,
    Z,
    EYE_LOOK_AT,
    ROOT_RING
}

/**
 * Headless-safe, platform-independent descriptor of how a DraftRig [MaterialData] maps to
 * Google Filament PBR material parameters, culling, blending, and texture filtering.
 */
data class FilamentMaterialProfile(
    val baseR: Float,
    val baseG: Float,
    val baseB: Float,
    val opacity: Float,
    val metallic: Float,
    val roughness: Float,
    val emissiveR: Float,
    val emissiveG: Float,
    val emissiveB: Float,
    val emissiveStrength: Float,
    val isTransparent: Boolean,
    val isUnlit: Boolean,
    val doubleSided: Boolean,
    val cullMode: CullMode,
    val pixelBlendLinear: Boolean,
    val hasAlbedoTexture: Boolean,
    val hasNormalTexture: Boolean,
    val hasReflectionTexture: Boolean,
    val uvScale: Float
) {
    companion object {
        fun fromMaterialData(mat: MaterialData, hasChromaKey: Boolean = false): FilamentMaterialProfile {
            val r = (((mat.baseColor shr 16) and 0xFF) / 255f).coerceIn(0f, 1f)
            val g = (((mat.baseColor shr 8) and 0xFF) / 255f).coerceIn(0f, 1f)
            val b = ((mat.baseColor and 0xFF) / 255f).coerceIn(0f, 1f)
            val er = (((mat.emissionColor shr 16) and 0xFF) / 255f).coerceIn(0f, 1f)
            val eg = (((mat.emissionColor shr 8) and 0xFF) / 255f).coerceIn(0f, 1f)
            val eb = ((mat.emissionColor and 0xFF) / 255f).coerceIn(0f, 1f)
            val opacity = mat.opacity.coerceIn(0f, 1f)
            val isTransparent = opacity < 0.99f || hasChromaKey
            val doubleSided = mat.cullMode == CullMode.NONE || mat.cullMode == CullMode.AUTO || hasChromaKey
            return FilamentMaterialProfile(
                baseR = r,
                baseG = g,
                baseB = b,
                opacity = opacity,
                metallic = mat.metallic.coerceIn(0f, 1f),
                roughness = mat.roughness.coerceIn(0.04f, 1f),
                emissiveR = er,
                emissiveG = eg,
                emissiveB = eb,
                emissiveStrength = mat.emissionStrength.coerceAtLeast(0f),
                isTransparent = isTransparent,
                isUnlit = mat.unlit || mat.shaderStyle.equals("UNLIT", ignoreCase = true),
                doubleSided = doubleSided,
                cullMode = mat.cullMode,
                pixelBlendLinear = mat.pixelBlend,
                hasAlbedoTexture = !mat.texturePath.isNullOrBlank() || !mat.skinPreset.isNullOrBlank(),
                hasNormalTexture = !mat.normalMapPath.isNullOrBlank(),
                hasReflectionTexture = !mat.reflectionMapPath.isNullOrBlank(),
                uvScale = mat.uvScale.coerceIn(0.1f, 16f)
            )
        }
    }
}

/**
 * Clean, headless-safe rendering backend interface implemented by [FilamentSceneRenderer]
 * and mockable/fallback-safe on JVM/Robolectric unit tests where native Filament `.so` libraries
 * are not loaded.
 */
interface RendererBackend {
    val backendName: String
    var config: RenderConfig
    val isReady: Boolean

    fun pickGizmoAxisAtScreenPoint(touchX: Float, touchY: Float): GizmoAxisHit
    fun pickIkHandleAtScreenPoint(touchX: Float, touchY: Float): Pair<String, IkLimb>?
    fun getIkHandleWorldPos(nodeId: String, limb: IkLimb): Vec3?
    fun pickAtScreenPoint(touchX: Float, touchY: Float): Pair<String?, String?>
    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3
    fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3
    fun release()
}

/**
 * Shared pure-Kotlin 3D camera matrix & viewport ray-picking math used by Filament, GL fallback,
 * and JVM/Robolectric unit tests (zero GL/JNI calls).
 */
class SceneViewportPicker {
    @Volatile
    var viewportW: Int = 1
    @Volatile
    var viewportH: Int = 1

    val lastViewMatrix: FloatArray = Math3D.identity()
    val lastProjMatrix: FloatArray = Math3D.identity()
    @Volatile
    var lastCameraPos: Vec3 = Vec3(0f, 2f, 6f)

    fun computeCameraMatrices(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewOut: FloatArray = lastViewMatrix,
        projOut: FloatArray = lastProjMatrix
    ): Vec3 {
        val safeAspect = aspect.coerceIn(0.25f, 4f)
        val cam = scene.viewportCamera
        val activeSceneCam = scene.nodes.firstOrNull { it.nodeType == NodeType.CAMERA && (it.camera?.isActive == true) }
        if ((cam.preset == CameraPreset.CAMERA_VIEW || forExport) && activeSceneCam != null) {
            val camState = evaluated.nodeStates[activeSceneCam.id]
            val worldMat = camState?.worldMatrix ?: activeSceneCam.transform.toMatrix()
            val pos = Vec3(worldMat[12], worldMat[13], worldMat[14])
            val forward = Vec3(-worldMat[8], -worldMat[9], -worldMat[10]).normalized()
            val up = Vec3(worldMat[4], worldMat[5], worldMat[6]).normalized()
            val lookAtTarget = pos + forward
            val fov = (camState?.cameraFov ?: activeSceneCam.camera?.fov ?: 45f).coerceIn(18f, 105f)
            val near = (activeSceneCam.camera?.nearClip ?: 0.1f).coerceIn(0.02f, 5f)
            val far = (activeSceneCam.camera?.farClip ?: 150f).coerceIn(20f, 500f)
            setLookAt(viewOut, pos, lookAtTarget, up)
            setPerspective(projOut, fov, safeAspect, near, far)
            lastCameraPos = pos
            return pos
        }

        val (yaw, pitch) = when (cam.preset) {
            CameraPreset.FRONT -> 0f to 0f
            CameraPreset.BACK -> 180f to 0f
            CameraPreset.LEFT -> -90f to 0f
            CameraPreset.RIGHT -> 90f to 0f
            CameraPreset.TOP -> cam.yawDeg to 88f
            CameraPreset.BOTTOM -> cam.yawDeg to -88f
            CameraPreset.FREE, CameraPreset.CAMERA_VIEW -> cam.yawDeg to cam.pitchDeg
        }
        val yawRad = Math.toRadians(yaw.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitch.coerceIn(-89f, 89f).toDouble()).toFloat()
        val dist = cam.distance.coerceIn(1.2f, 65f)
        val eye = Vec3(
            cam.target.x + dist * cos(pitchRad) * sin(yawRad),
            cam.target.y + dist * sin(pitchRad),
            cam.target.z + dist * cos(pitchRad) * cos(yawRad)
        )
        setLookAt(viewOut, eye, cam.target, Vec3(0f, 1f, 0f))
        if (cam.orthographic) {
            val halfH = (dist * 0.42f).coerceAtLeast(0.5f)
            val halfW = halfH * safeAspect
            setOrtho(projOut, -halfW, halfW, -halfH, halfH, 0.05f, 200f)
        } else {
            setPerspective(projOut, 45f, safeAspect, 0.08f, 220f)
        }
        lastCameraPos = eye
        return eye
    }

    fun pickGizmoAxisAtScreenPoint(cfg: RenderConfig, touchX: Float, touchY: Float): GizmoAxisHit {
        if (!cfg.showGizmo) return GizmoAxisHit.NONE
        val selId = cfg.selectedNodeId ?: return GizmoAxisHit.NONE
        val node = cfg.scene.nodes.firstOrNull { it.id == selId } ?: return GizmoAxisHit.NONE
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[selId] ?: return GizmoAxisHit.NONE
        val origin = Vec3(state.worldMatrix[12], state.worldMatrix[13], state.worldMatrix[14])
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)

        // Check character Eye Look-At target & Ground Root Ring when character is selected
        if (node.nodeType == NodeType.CHARACTER && node.skeleton != null) {
            val eyeTarget = origin + Vec3(0f, 1.62f, 0.95f)
            if (Math3D.raySphereHitDistance(ray, eyeTarget, 0.24f) != null) {
                return GizmoAxisHit.EYE_LOOK_AT
            }
            val rootRingPoint = Vec3(origin.x, origin.y + 0.03f, origin.z)
            if (cfg.editorMode == EditorMode.POSE && Math3D.raySphereHitDistance(ray, rootRingPoint, 0.36f) != null) {
                return GizmoAxisHit.ROOT_RING
            }
        }

        if (cfg.transformTool == TransformTool.SELECT) return GizmoAxisHit.NONE

        val axisLen = 0.95f
        val xTip = origin + Vec3(axisLen, 0f, 0f)
        val yTip = origin + Vec3(0f, axisLen, 0f)
        val zTip = origin + Vec3(0f, 0f, axisLen)
        val hitRadius = 0.24f

        val candidates = listOf(
            GizmoAxisHit.X to minOf(
                Math3D.raySphereHitDistance(ray, xTip, hitRadius) ?: Float.POSITIVE_INFINITY,
                Math3D.raySphereHitDistance(ray, origin + Vec3(axisLen * 0.55f, 0f, 0f), hitRadius * 0.85f) ?: Float.POSITIVE_INFINITY
            ),
            GizmoAxisHit.Y to minOf(
                Math3D.raySphereHitDistance(ray, yTip, hitRadius) ?: Float.POSITIVE_INFINITY,
                Math3D.raySphereHitDistance(ray, origin + Vec3(0f, axisLen * 0.55f, 0f), hitRadius * 0.85f) ?: Float.POSITIVE_INFINITY
            ),
            GizmoAxisHit.Z to minOf(
                Math3D.raySphereHitDistance(ray, zTip, hitRadius) ?: Float.POSITIVE_INFINITY,
                Math3D.raySphereHitDistance(ray, origin + Vec3(0f, 0f, axisLen * 0.55f), hitRadius * 0.85f) ?: Float.POSITIVE_INFINITY
            )
        )
        val best = candidates.minByOrNull { it.second }
        return if (best != null && best.second.isFinite()) best.first else GizmoAxisHit.NONE
    }

    fun pickIkHandleAtScreenPoint(cfg: RenderConfig, touchX: Float, touchY: Float): Pair<String, IkLimb>? {
        if (!cfg.ikEnabled) return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)

        val candidates = cfg.scene.nodes.filter { it.skeleton != null }
        val ordered = if (cfg.selectedNodeId != null) {
            candidates.sortedByDescending { it.id == cfg.selectedNodeId }
        } else candidates

        var bestHit: Pair<String, IkLimb>? = null
        var bestDist = Float.POSITIVE_INFINITY
        for (node in ordered) {
            val skel = node.skeleton ?: continue
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            val handles = IkSolver.computeIkHandleWorldPositions(skel, state.worldMatrix, state.boneRotations)
            for ((limb, worldPos) in handles) {
                val hit = Math3D.raySphereHitDistance(ray, worldPos, 0.28f)
                if (hit != null && hit < bestDist) {
                    bestDist = hit
                    bestHit = node.id to limb
                }
            }
        }
        return bestHit
    }

    fun getIkHandleWorldPos(cfg: RenderConfig, nodeId: String, limb: IkLimb): Vec3? {
        val node = cfg.scene.nodes.firstOrNull { it.id == nodeId } ?: return null
        val skel = node.skeleton ?: return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[nodeId] ?: return null
        return IkSolver.computeIkHandleWorldPositions(skel, state.worldMatrix, state.boneRotations)[limb]
    }

    fun pickAtScreenPoint(cfg: RenderConfig, touchX: Float, touchY: Float): Pair<String?, String?> {
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)

        if (cfg.editorMode == EditorMode.POSE && cfg.selectedNodeId != null) {
            val node = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
            val skel = node?.skeleton
            val state = node?.let { evaluated.nodeStates[it.id] }
            if (skel != null && state != null) {
                val joints = skel.computeWorldJointPositions(state.boneRotations)
                var bestBone: String? = null
                var bestDist = Float.POSITIVE_INFINITY
                for (bone in skel.bones) {
                    val (lh, lt) = joints[bone.id] ?: continue
                    val wh = Math3D.transformPoint(state.worldMatrix, lh)
                    val wt = Math3D.transformPoint(state.worldMatrix, lt)
                    val mid = (wh + wt) * 0.5f
                    val hit = Math3D.raySphereHitDistance(ray, mid, (bone.length * 0.55f).coerceAtLeast(0.22f))
                    if (hit != null && hit < bestDist) {
                        bestDist = hit
                        bestBone = bone.id
                    }
                }
                if (bestBone != null) return node.id to bestBone
            }
        }

        var bestNodeId: String? = null
        var bestDist = Float.POSITIVE_INFINITY
        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            if (node.categoryTag == Environment3DFactory.ENV_NODE_TAG) continue
            val localBounds = node.mesh?.computeLocalBounds() ?: Aabb3D(Vec3(-0.35f, -0.35f, -0.35f), Vec3(0.35f, 0.35f, 0.35f))
            val worldMin = Math3D.transformPoint(state.worldMatrix, localBounds.min)
            val worldMax = Math3D.transformPoint(state.worldMatrix, localBounds.max)
            val aabb = Aabb3D(
                Vec3(minOf(worldMin.x, worldMax.x) - 0.12f, minOf(worldMin.y, worldMax.y) - 0.12f, minOf(worldMin.z, worldMax.z) - 0.12f),
                Vec3(maxOf(worldMin.x, worldMax.x) + 0.12f, maxOf(worldMin.y, worldMax.y) + 0.12f, maxOf(worldMin.z, worldMax.z) + 0.12f)
            )
            val hit = Math3D.rayAabbHitDistance(ray, aabb)
            if (hit != null && hit < bestDist) {
                bestDist = hit
                bestNodeId = node.id
            }
        }
        return bestNodeId to null
    }

    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 {
        val camPos = lastCameraPos
        val distToAnchor = (anchorWorld - camPos).length().coerceIn(0.8f, 30f)
        val right = Vec3(lastViewMatrix[0], lastViewMatrix[4], lastViewMatrix[8]).normalized()
        val up = Vec3(lastViewMatrix[1], lastViewMatrix[5], lastViewMatrix[9]).normalized()
        val scale = (distToAnchor * 0.85f) / viewportH.coerceAtLeast(1).toFloat()
        return anchorWorld + right * (deltaX * scale) + up * (-deltaY * scale)
    }

    fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3 {
        val worldNext = projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY)
        val freeDelta = worldNext - anchorWorld
        return when (axis) {
            GizmoAxisHit.X -> Vec3(freeDelta.x, 0f, 0f)
            GizmoAxisHit.Y -> Vec3(0f, freeDelta.y, 0f)
            GizmoAxisHit.Z -> Vec3(0f, 0f, freeDelta.z)
            GizmoAxisHit.ROOT_RING -> Vec3(freeDelta.x, 0f, freeDelta.z)
            GizmoAxisHit.EYE_LOOK_AT -> freeDelta
            GizmoAxisHit.NONE -> Vec3.ZERO
        }
    }

    companion object {
        fun axisHitToTransformAxis(hit: GizmoAxisHit): TransformAxis = when (hit) {
            GizmoAxisHit.X -> TransformAxis.X
            GizmoAxisHit.Y -> TransformAxis.Y
            GizmoAxisHit.Z -> TransformAxis.Z
            else -> TransformAxis.ALL
        }

        fun setLookAt(out: FloatArray, eye: Vec3, center: Vec3, up: Vec3) {
            val f = (center - eye).normalized()
            val s = f.cross(up).normalized()
            val u = s.cross(f)
            out[0] = s.x;  out[4] = s.y;  out[8] = s.z;  out[12] = -s.dot(eye)
            out[1] = u.x;  out[5] = u.y;  out[9] = u.z;  out[13] = -u.dot(eye)
            out[2] = -f.x; out[6] = -f.y; out[10] = -f.z; out[14] = f.dot(eye)
            out[3] = 0f;   out[7] = 0f;   out[11] = 0f;  out[15] = 1f
        }

        fun setPerspective(out: FloatArray, fovYDeg: Float, aspect: Float, near: Float, far: Float) {
            val f = 1f / kotlin.math.tan(Math.toRadians(fovYDeg.toDouble() * 0.5)).toFloat().coerceAtLeast(1e-4f)
            val rangeInv = 1f / (near - far)
            out.fill(0f)
            out[0] = f / aspect
            out[5] = f
            out[10] = (far + near) * rangeInv
            out[11] = -1f
            out[14] = 2f * far * near * rangeInv
        }

        fun setOrtho(out: FloatArray, left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float) {
            val rl = (right - left).takeIf { abs(it) > 1e-5f } ?: 1f
            val tb = (top - bottom).takeIf { abs(it) > 1e-5f } ?: 1f
            val fn = (far - near).takeIf { abs(it) > 1e-5f } ?: 1f
            out.fill(0f)
            out[0] = 2f / rl
            out[5] = 2f / tb
            out[10] = -2f / fn
            out[12] = -(right + left) / rl
            out[13] = -(top + bottom) / tb
            out[14] = -(far + near) / fn
            out[15] = 1f
        }
    }
}
