package com.example.engine.gl

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.IkSolver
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
 * OpenGL ES 3.0 PBR material parameters, face culling, alpha blending, and texture filtering.
 */
data class PbrMaterialProfile(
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
        fun fromMaterialData(mat: MaterialData, hasChromaKey: Boolean = false): PbrMaterialProfile {
            val r = (((mat.baseColor shr 16) and 0xFF) / 255f).coerceIn(0f, 1f)
            val g = (((mat.baseColor shr 8) and 0xFF) / 255f).coerceIn(0f, 1f)
            val b = ((mat.baseColor and 0xFF) / 255f).coerceIn(0f, 1f)
            val er = (((mat.emissionColor shr 16) and 0xFF) / 255f).coerceIn(0f, 1f)
            val eg = (((mat.emissionColor shr 8) and 0xFF) / 255f).coerceIn(0f, 1f)
            val eb = ((mat.emissionColor and 0xFF) / 255f).coerceIn(0f, 1f)
            val opacity = mat.opacity.coerceIn(0f, 1f)
            val isTransparent = opacity < 0.99f || hasChromaKey
            val doubleSided = mat.cullMode == CullMode.NONE || mat.cullMode == CullMode.AUTO || hasChromaKey
            return PbrMaterialProfile(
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
 * Shared pure-Kotlin 3D camera matrix & viewport ray-picking math used by [GlSceneRenderer]
 * and JVM/Robolectric unit tests (zero GL/JNI calls).
 */
class SceneViewportPicker {
    @Volatile
    var viewportW: Int = 1
    @Volatile
    var viewportH: Int = 1

    @Volatile
    var lastViewMatrix: FloatArray = Math3D.identity()
        private set
    @Volatile
    var lastProjMatrix: FloatArray = Math3D.identity()
        private set
    @Volatile
    var lastCameraPos: Vec3 = Vec3(0f, 2f, 6f)

    /**
     * Atomically swaps camera snapshots from the GL thread so UI-thread touch picking
     * never observes half-copied matrices.
     */
    fun updateCameraSnapshot(
        viewMatrix: FloatArray,
        projMatrix: FloatArray,
        cameraPos: Vec3,
        width: Int,
        height: Int
    ) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        lastViewMatrix = viewMatrix.copyOf()
        lastProjMatrix = projMatrix.copyOf()
        lastCameraPos = cameraPos
    }

    fun computeCameraMatrices(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewOut: FloatArray = FloatArray(16),
        projOut: FloatArray = FloatArray(16),
        commitSnapshot: Boolean = true
    ): Vec3 {
        val safeAspect = aspect.coerceIn(0.25f, 4f)
        val cam = scene.viewportCamera
        val activeSceneCam = scene.nodes.firstOrNull { it.nodeType == NodeType.CAMERA && (it.camera?.isActive == true) }
        val camPos: Vec3 = if ((cam.preset == CameraPreset.CAMERA_VIEW || forExport) && activeSceneCam != null) {
            val camState = evaluated.nodeStates[activeSceneCam.id]
            val worldMat = camState?.worldMatrix ?: activeSceneCam.transform.toMatrix()
            val pos = Vec3(worldMat[12], worldMat[13], worldMat[14])
            val forward = Vec3(-worldMat[8], -worldMat[9], -worldMat[10]).normalized()
            val up = Vec3(worldMat[4], worldMat[5], worldMat[6]).normalized()
            val lookAtTarget = pos + forward
            val fov = (camState?.cameraFov ?: activeSceneCam.camera?.fov ?: CAMERA_FOV_DEG).coerceIn(18f, 105f)
            val near = (activeSceneCam.camera?.nearClip ?: CAMERA_NEAR).coerceIn(0.02f, 5f)
            val far = (activeSceneCam.camera?.farClip ?: CAMERA_FAR).coerceIn(20f, 500f)
            setLookAt(viewOut, pos, lookAtTarget, up)
            setPerspective(projOut, fov, safeAspect, near, far)
            pos
        } else {
            val (yaw, pitch) = resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
            val dist = cam.distance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            val eye = Math3D.orbitCameraPosition(cam.target, yaw, pitch, dist)
            setLookAt(viewOut, eye, cam.target, Vec3(0f, 1f, 0f))
            if (cam.orthographic) {
                val halfH = (dist * ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.25f)
                val halfW = halfH * safeAspect
                setOrtho(projOut, -halfW, halfW, -halfH, halfH, CAMERA_NEAR, CAMERA_FAR)
            } else {
                setPerspective(projOut, CAMERA_FOV_DEG, safeAspect, CAMERA_NEAR, CAMERA_FAR)
            }
            eye
        }
        if (commitSnapshot) {
            lastViewMatrix = viewOut.copyOf()
            lastProjMatrix = projOut.copyOf()
            lastCameraPos = camPos
        }
        return camPos
    }

    fun projectWorldToScreen(
        worldPt: Vec3,
        viewMatrix: FloatArray = lastViewMatrix,
        projMatrix: FloatArray = lastProjMatrix
    ): Pair<Float, Float>? {
        if (viewportW <= 0 || viewportH <= 0) return null
        val vp = Math3D.multiply(projMatrix, viewMatrix)
        val cx = vp[0] * worldPt.x + vp[4] * worldPt.y + vp[8] * worldPt.z + vp[12]
        val cy = vp[1] * worldPt.x + vp[5] * worldPt.y + vp[9] * worldPt.z + vp[13]
        val w = vp[3] * worldPt.x + vp[7] * worldPt.y + vp[11] * worldPt.z + vp[15]
        if (w <= 1e-4f || !w.isFinite()) return null
        val ndcX = cx / w
        val ndcY = cy / w
        val sx = (ndcX + 1f) * 0.5f * viewportW
        val sy = (1f - ndcY) * 0.5f * viewportH
        return sx to sy
    }

    fun pickGizmoAxisAtScreenPoint(cfg: RenderConfig, touchX: Float, touchY: Float): GizmoAxisHit {
        if (!cfg.showGizmo) return GizmoAxisHit.NONE
        val selId = cfg.selectedNodeId ?: return GizmoAxisHit.NONE
        val node = cfg.scene.nodes.firstOrNull { it.id == selId } ?: return GizmoAxisHit.NONE
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[selId] ?: return GizmoAxisHit.NONE
        val origin = Vec3(state.worldMatrix[12], state.worldMatrix[13], state.worldMatrix[14])
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val camPos = lastCameraPos
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, viewMat, projMat)

        val isRiggedChar = node.nodeType == NodeType.CHARACTER && node.skeleton != null
        val gizmoOrigin = computeGizmoOrigin(origin, isRiggedChar)
        val gizmoScale = computeGizmoScale(gizmoOrigin, camPos, cfg.scene.viewportCamera.orthographic, cfg.scene.viewportCamera.distance)

        // 1. Transform Gizmo Axis Check (Move / Rotate / Scale) — highest priority when active
        if (cfg.transformTool != TransformTool.SELECT) {
            val axisLen = 1.02f * gizmoScale
            val hitRadius = 0.24f * gizmoScale

            val candidates = if (cfg.transformTool == TransformTool.ROTATE) {
                val rad = axisLen * 0.88f
                val samples = 16
                fun ringHit(u: Vec3, v: Vec3): Float {
                    var best = Float.POSITIVE_INFINITY
                    for (i in 0 until samples) {
                        val ang = (i.toDouble() / samples.toDouble()) * 2.0 * Math.PI
                        val pt = gizmoOrigin + u * (cos(ang).toFloat() * rad) + v * (sin(ang).toFloat() * rad)
                        val d = Math3D.raySphereHitDistance(ray, pt, hitRadius * 0.85f)
                        if (d != null && d < best) best = d
                    }
                    return best
                }
                listOf(
                    GizmoAxisHit.X to ringHit(Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f)),
                    GizmoAxisHit.Y to ringHit(Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f)),
                    GizmoAxisHit.Z to ringHit(Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f))
                )
            } else {
                fun axisHit(dir: Vec3): Float {
                    var best = Float.POSITIVE_INFINITY
                    val fracs = floatArrayOf(0.42f, 0.64f, 0.86f, 1.06f)
                    for (f in fracs) {
                        val pt = gizmoOrigin + dir * (axisLen * f)
                        val r = if (f >= 0.8f) hitRadius else hitRadius * 0.84f
                        val d = Math3D.raySphereHitDistance(ray, pt, r)
                        if (d != null && d < best) best = d
                    }
                    return best
                }
                listOf(
                    GizmoAxisHit.X to axisHit(Vec3(1f, 0f, 0f)),
                    GizmoAxisHit.Y to axisHit(Vec3(0f, 1f, 0f)),
                    GizmoAxisHit.Z to axisHit(Vec3(0f, 0f, 1f))
                )
            }
            val best = candidates.minByOrNull { it.second }
            if (best != null && best.second.isFinite()) return best.first
        }

        // 2. Character Eye Look-At reticle & Ground Root Ring perimeter (when not in Modeling Edit mode)
        if (isRiggedChar && cfg.editorMode != EditorMode.EDIT) {
            val skel = node.skeleton
            val headRot = state.boneRotations["head"]
                ?: skel.bones.firstOrNull { it.id.contains("head", ignoreCase = true) }?.poseRotation
                ?: Vec3.ZERO
            val eyeTarget = computeCharacterEyeTarget(origin, state.worldMatrix, headRot)
            val eyeScale = computeGizmoScale(eyeTarget, camPos, cfg.scene.viewportCamera.orthographic, cfg.scene.viewportCamera.distance)
            if (Math3D.raySphereHitDistance(ray, eyeTarget, 0.24f * eyeScale) != null) {
                return GizmoAxisHit.EYE_LOOK_AT
            }

            // Ground Root Ring perimeter intersection (y = origin.y + 0.025f, ring radius = 0.44f)
            if (abs(ray.direction.y) > 1e-4f) {
                val planeY = origin.y + 0.025f
                val t = (planeY - ray.origin.y) / ray.direction.y
                if (t > 0.05f) {
                    val hitPt = ray.origin + ray.direction * t
                    val distXZ = kotlin.math.hypot(hitPt.x - origin.x, hitPt.z - origin.z)
                    if (abs(distXZ - 0.44f) <= 0.14f) {
                        return GizmoAxisHit.ROOT_RING
                    }
                }
            }
        }

        return GizmoAxisHit.NONE
    }

    fun pickIkHandleAtScreenPoint(cfg: RenderConfig, touchX: Float, touchY: Float): Pair<String, IkLimb>? {
        // IK handles are only drawn & interactive in POSE mode (prevents invisible handles stealing Object-mode drags)
        if (!cfg.ikEnabled || cfg.editorMode != EditorMode.POSE) return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val camPos = lastCameraPos
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, viewMat, projMat)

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
                val handleScale = computeGizmoScale(worldPos, camPos, cfg.scene.viewportCamera.orthographic, cfg.scene.viewportCamera.distance)
                val hit = Math3D.raySphereHitDistance(ray, worldPos, 0.25f * handleScale)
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
            val aabb = computeWorldAabbFrom8Corners(localBounds, state.worldMatrix, pad = 0.12f)
            val hit = Math3D.rayAabbHitDistance(ray, aabb)
            if (hit != null && hit < bestDist) {
                bestDist = hit
                bestNodeId = node.id
            }
        }
        return bestNodeId to null
    }

    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 {
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val camPos = lastCameraPos
        val right = Vec3(viewMat[0], viewMat[4], viewMat[8]).normalized()
        val up = Vec3(viewMat[1], viewMat[5], viewMat[9]).normalized()
        val projY = abs(projMat[5]).coerceAtLeast(0.05f)
        val isPerspective = projMat[11] < -0.5f
        val worldSpanH = if (isPerspective) {
            val forward = Vec3(-viewMat[2], -viewMat[6], -viewMat[10]).normalized()
            val depth = (anchorWorld - camPos).dot(forward).coerceIn(0.4f, MAX_CAMERA_DISTANCE * 1.5f)
            (2f * depth) / projY
        } else {
            2f / projY
        }
        val scale = worldSpanH / viewportH.coerceAtLeast(1).toFloat()
        return anchorWorld + right * (deltaX * scale) + up * (-deltaY * scale)
    }

    fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3 {
        val axisDir = when (axis) {
            GizmoAxisHit.X -> Vec3(1f, 0f, 0f)
            GizmoAxisHit.Y -> Vec3(0f, 1f, 0f)
            GizmoAxisHit.Z -> Vec3(0f, 0f, 1f)
            GizmoAxisHit.ROOT_RING -> {
                val worldNext = projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY)
                val free = worldNext - anchorWorld
                return Vec3(free.x, 0f, free.z)
            }
            GizmoAxisHit.EYE_LOOK_AT -> {
                return projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY) - anchorWorld
            }
            GizmoAxisHit.NONE -> return Vec3.ZERO
        }

        // Exact 1:1 screen-space projection along the 3D axis vector (works at all camera angles & zoom levels)
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val p0 = projectWorldToScreen(anchorWorld, viewMat, projMat)
        val p1 = projectWorldToScreen(anchorWorld + axisDir, viewMat, projMat)
        if (p0 != null && p1 != null) {
            val ax = p1.first - p0.first
            val ay = p1.second - p0.second
            val lenSq = ax * ax + ay * ay
            if (lenSq > 25f) {
                val worldDist = ((deltaX * ax + deltaY * ay) / lenSq).coerceIn(-6f, 6f)
                if (worldDist.isFinite()) return axisDir * worldDist
            }
        }
        // Fallback when looking nearly straight down the axis
        val freeDelta = projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY) - anchorWorld
        return axisDir * freeDelta.dot(axisDir).coerceIn(-4f, 4f)
    }

    companion object {
        const val MIN_CAMERA_DISTANCE = 0.65f
        const val MAX_CAMERA_DISTANCE = 60f
        const val CAMERA_FOV_DEG = 45f
        const val CAMERA_NEAR = 0.05f
        const val CAMERA_FAR = 220f
        const val ORTHO_HALF_HEIGHT_FACTOR = 0.42f

        fun resolveOrbitAngles(preset: CameraPreset, yawDeg: Float, pitchDeg: Float): Pair<Float, Float> = when (preset) {
            CameraPreset.FRONT -> 0f to 0f
            CameraPreset.BACK -> 180f to 0f
            CameraPreset.LEFT -> -90f to 0f
            CameraPreset.RIGHT -> 90f to 0f
            CameraPreset.TOP -> yawDeg to 86f
            CameraPreset.BOTTOM -> yawDeg to -86f
            CameraPreset.FREE, CameraPreset.CAMERA_VIEW -> yawDeg to pitchDeg.coerceIn(-88f, 88f)
        }

        fun computeGizmoOrigin(worldOrigin: Vec3, isRiggedCharacter: Boolean): Vec3 =
            if (isRiggedCharacter) worldOrigin + Vec3(0f, 0.92f, 0f) else worldOrigin

        /**
         * Keeps Move/Rotate/Scale gizmos and interactive reticles a comfortable, touch-friendly
         * screen size regardless of whether the camera is zoomed tightly in or pulled far back.
         */
        fun computeGizmoScale(
            gizmoOrigin: Vec3,
            cameraPos: Vec3,
            orthographic: Boolean = false,
            orthoDistance: Float = 5.4f
        ): Float {
            val refDist = if (orthographic) {
                orthoDistance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            } else {
                (gizmoOrigin - cameraPos).length().coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            }
            return (refDist * 0.19f).coerceIn(0.42f, 3.4f)
        }

        /**
         * Transforms all 8 corners of [localBounds] through [worldMatrix] so rotated meshes
         * always produce an exact enclosing world AABB for tap-picking and camera focus.
         */
        fun computeWorldAabbFrom8Corners(localBounds: Aabb3D, worldMatrix: FloatArray, pad: Float = 0f): Aabb3D {
            val xs = floatArrayOf(localBounds.min.x, localBounds.max.x)
            val ys = floatArrayOf(localBounds.min.y, localBounds.max.y)
            val zs = floatArrayOf(localBounds.min.z, localBounds.max.z)
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (x in xs) {
                for (y in ys) {
                    for (z in zs) {
                        val p = Math3D.transformPoint(worldMatrix, Vec3(x, y, z))
                        if (p.x < minX) minX = p.x
                        if (p.y < minY) minY = p.y
                        if (p.z < minZ) minZ = p.z
                        if (p.x > maxX) maxX = p.x
                        if (p.y > maxY) maxY = p.y
                        if (p.z > maxZ) maxZ = p.z
                    }
                }
            }
            return Aabb3D(
                Vec3(minX - pad, minY - pad, minZ - pad),
                Vec3(maxX + pad, maxY + pad, maxZ + pad)
            )
        }

        /**
         * Places the interactive Eye Look-At reticle in front of the character's face and moves it
         * smoothly along an orbital arc as the user drags it to steer the character's head gaze.
         */
        fun computeCharacterEyeTarget(worldOrigin: Vec3, worldMatrix: FloatArray, headRotDeg: Vec3): Vec3 {
            val yawRad = Math.toRadians(headRotDeg.y.coerceIn(-65f, 65f).toDouble())
            val pitchRad = Math.toRadians((-headRotDeg.x).coerceIn(-35f, 35f).toDouble())
            val dist = 0.92f
            val localPos = Vec3(
                (sin(yawRad) * cos(pitchRad) * dist).toFloat(),
                1.58f + (sin(pitchRad) * dist * 0.72f).toFloat(),
                (cos(yawRad) * cos(pitchRad) * dist).toFloat()
            )
            val transformed = Math3D.transformPoint(worldMatrix, localPos)
            return if (transformed.x.isFinite() && transformed.y.isFinite() && transformed.z.isFinite()) {
                transformed
            } else {
                worldOrigin + localPos
            }
        }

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
