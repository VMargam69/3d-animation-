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
 * Live 3D coordinate frame for the active transform gizmo:
 * - [origin] tracks the character's live animated body/hips center (or object pivot) in real time.
 * - [xAxis], [yAxis], [zAxis] rotate with the character/object in ROTATE mode so the gizmo
 *   spins smoothly with the character, while remaining clean orthogonal axes in MOVE/SCALE.
 */
data class GizmoBasis(
    val origin: Vec3,
    val xAxis: Vec3 = Vec3(1f, 0f, 0f),
    val yAxis: Vec3 = Vec3(0f, 1f, 0f),
    val zAxis: Vec3 = Vec3(0f, 0f, 1f)
)

/**
 * Projected 2D viewport screen coordinates (in pixels) for floating X / Y / Z gizmo axis badges.
 */
data class GizmoScreenLabels(
    val xPos: Pair<Float, Float>? = null,
    val yPos: Pair<Float, Float>? = null,
    val zPos: Pair<Float, Float>? = null,
    val viewportW: Int = 1,
    val viewportH: Int = 1
)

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
            val dynamicNear = (dist * 0.01f).coerceIn(0.015f, 0.5f)
            val dynamicFar = maxOf(CAMERA_FAR, dist * 8f).coerceIn(360f, 2400f)
            if (cam.orthographic) {
                val halfH = (dist * ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.06f)
                val halfW = halfH * safeAspect
                setOrtho(projOut, -halfW, halfW, -halfH, halfH, dynamicNear, dynamicFar)
            } else {
                setPerspective(projOut, CAMERA_FOV_DEG, safeAspect, dynamicNear, dynamicFar)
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
        val basis = computeGizmoBasis(node, state, cfg.transformTool)
        val gizmoOrigin = basis.origin
        val aspect = viewportW.toFloat() / viewportH.coerceAtLeast(1).toFloat()
        val gizmoScale = computeGizmoScale(
            gizmoOrigin = gizmoOrigin,
            cameraPos = camPos,
            orthographic = cfg.scene.viewportCamera.orthographic,
            orthoDistance = cfg.scene.viewportCamera.distance,
            viewportAspect = aspect
        )

        // 1. Transform Gizmo Axis Check (Move / Rotate / Scale) — highest priority when active
        if (cfg.transformTool != TransformTool.SELECT) {
            val axisLen = GIZMO_AXIS_LENGTH * gizmoScale
            val hitRadius = 0.23f * gizmoScale

            val candidates = if (cfg.transformTool == TransformTool.ROTATE) {
                val rad = axisLen * ROTATE_ARC_RADIUS_RATIO
                val (sx, sy, sz) = computeCameraOctantSigns(gizmoOrigin, camPos, basis)

                fun arcAndRingHit(u: Vec3, v: Vec3, signU: Float, signV: Float): Float {
                    val uFace = u * signU
                    val vFace = v * signV
                    var bestArc = Float.POSITIVE_INFINITY
                    val arcSamples = 12
                    val aStart = Math.toRadians(ROTATE_ARC_START_DEG.toDouble())
                    val aEnd = Math.toRadians(ROTATE_ARC_END_DEG.toDouble())
                    for (i in 0..arcSamples) {
                        val t = i.toDouble() / arcSamples.toDouble()
                        val ang = aStart + (aEnd - aStart) * t
                        val pt = gizmoOrigin + uFace * (cos(ang).toFloat() * rad) + vFace * (sin(ang).toFloat() * rad)
                        val d = Math3D.raySphereHitDistance(ray, pt, hitRadius * 1.08f)
                        if (d != null && d < bestArc) bestArc = d
                    }
                    // Direct hit check on the floating X/Y/Z arc badge anchor so tapping the badge works immediately
                    val badgeAnchor = gizmoOrigin + (uFace + vFace) * (rad * 1.11f * 0.70710677f)
                    Math3D.raySphereHitDistance(ray, badgeAnchor, hitRadius * 1.12f)?.let { d ->
                        if (d < bestArc) bestArc = d
                    }
                    if (bestArc.isFinite()) return bestArc

                    // Full-ring fallback so oblique touches around the rotation circle still pick accurately
                    var bestRing = Float.POSITIVE_INFINITY
                    val samples = 16
                    for (i in 0 until samples) {
                        val ang = (i.toDouble() / samples.toDouble()) * 2.0 * Math.PI
                        val pt = gizmoOrigin + u * (cos(ang).toFloat() * rad) + v * (sin(ang).toFloat() * rad)
                        val d = Math3D.raySphereHitDistance(ray, pt, hitRadius * 0.82f)
                        if (d != null && d < bestRing) bestRing = d
                    }
                    return if (bestRing.isFinite()) bestRing + 0.15f else Float.POSITIVE_INFINITY
                }

                listOf(
                    GizmoAxisHit.X to arcAndRingHit(basis.yAxis, basis.zAxis, sy, sz),
                    GizmoAxisHit.Y to arcAndRingHit(basis.xAxis, basis.zAxis, sx, sz),
                    GizmoAxisHit.Z to arcAndRingHit(basis.xAxis, basis.yAxis, sx, sy)
                )
            } else {
                fun axisHit(dir: Vec3): Float {
                    var best = Float.POSITIVE_INFINITY
                    // Includes 1.07f tip-badge position so tapping directly on the X/Y/Z badge grabs the gizmo
                    val fracs = floatArrayOf(0.36f, 0.56f, 0.76f, 0.94f, 1.07f)
                    for (f in fracs) {
                        val pt = gizmoOrigin + dir * (axisLen * f)
                        val r = if (f >= 0.72f) hitRadius * 1.06f else hitRadius * 0.82f
                        val d = Math3D.raySphereHitDistance(ray, pt, r)
                        if (d != null && d < best) best = d
                    }
                    return best
                }
                listOf(
                    GizmoAxisHit.X to axisHit(basis.xAxis),
                    GizmoAxisHit.Y to axisHit(basis.yAxis),
                    GizmoAxisHit.Z to axisHit(basis.zAxis)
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
                val maxStep = maxOf(6f, (anchorWorld - lastCameraPos).length() * 0.45f)
                val worldDist = ((deltaX * ax + deltaY * ay) / lenSq).coerceIn(-maxStep, maxStep)
                if (worldDist.isFinite()) return axisDir * worldDist
            }
        }
        // Fallback when looking nearly straight down the axis
        val freeDelta = projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY) - anchorWorld
        return axisDir * freeDelta.dot(axisDir).coerceIn(-4f, 4f)
    }

    /**
     * Computes exact 1:1 circular screen-space rotation delta (in degrees) around the selected
     * object's projected center, automatically sign-corrected for whether the camera is looking
     * down +axis or -axis so dragging any Rotate arc spins the object in lockstep with the finger.
     */
    fun computeRotateAxisAngleDeltaDeg(
        basis: GizmoBasis,
        axis: GizmoAxisHit,
        prevX: Float,
        prevY: Float,
        curX: Float,
        curY: Float
    ): Float {
        val axisDir = when (axis) {
            GizmoAxisHit.X -> basis.xAxis
            GizmoAxisHit.Y -> basis.yAxis
            GizmoAxisHit.Z -> basis.zAxis
            else -> return 0f
        }.normalized()
        val toCam = (lastCameraPos - basis.origin).normalized()
        val facingDot = axisDir.dot(toCam)
        val facingSign = if (facingDot >= 0f) 1f else -1f

        val center = projectWorldToScreen(basis.origin)
        if (center != null) {
            val vx0 = prevX - center.first
            val vy0 = prevY - center.second
            val vx1 = curX - center.first
            val vy1 = curY - center.second
            val r0 = kotlin.math.hypot(vx0, vy0)
            val r1 = kotlin.math.hypot(vx1, vy1)
            // When viewing the ring at a reasonable angle & away from pivot center, track true circular sweep
            if (r0 > 18f && r1 > 18f && abs(facingDot) > 0.14f) {
                val cross = vx0 * vy1 - vy0 * vx1
                val dot = vx0 * vx1 + vy0 * vy1
                val radDelta = kotlin.math.atan2(cross.toDouble(), dot.toDouble()).toFloat()
                // Screen Y points downward, so clockwise screen sweep is positive atan2 -> negative RH angle around +toCam
                val degDelta = (-radDelta * (180f / Math.PI.toFloat())) * facingSign
                if (degDelta.isFinite()) return degDelta.coerceIn(-45f, 45f)
            }
        }
        // Grazing-angle fallback (when looking almost edge-on at a rotation ring): project along screen tangent
        val p0 = projectWorldToScreen(basis.origin)
        val p1 = projectWorldToScreen(basis.origin + axisDir)
        if (p0 != null && p1 != null) {
            val ax = p1.first - p0.first
            val ay = p1.second - p0.second
            val aLen = kotlin.math.hypot(ax, ay)
            if (aLen > 4f) {
                // Perpendicular screen tangent direction
                val tx = -ay / aLen
                val ty = ax / aLen
                val dTan = (curX - prevX) * tx + (curY - prevY) * ty
                return (dTan * 0.48f).coerceIn(-45f, 45f)
            }
        }
        return ((curX - prevX) * 0.45f).coerceIn(-45f, 45f)
    }

    /**
     * Projects clean screen-space anchor positions for the floating X / Y / Z gizmo axis badges.
     */
    fun computeGizmoScreenLabels(
        basis: GizmoBasis,
        tool: TransformTool,
        gizmoScale: Float,
        viewMatrix: FloatArray = lastViewMatrix,
        projMatrix: FloatArray = lastProjMatrix
    ): GizmoScreenLabels {
        if (tool == TransformTool.SELECT) return GizmoScreenLabels(viewportW = viewportW, viewportH = viewportH)
        val len = GIZMO_AXIS_LENGTH * gizmoScale
        return if (tool == TransformTool.ROTATE) {
            val rad = len * ROTATE_ARC_RADIUS_RATIO * 1.11f
            val (sx, sy, sz) = computeCameraOctantSigns(basis.origin, lastCameraPos, basis)
            val mid = 0.70710677f
            val xPt = basis.origin + (basis.yAxis * sy + basis.zAxis * sz) * (rad * mid)
            val yPt = basis.origin + (basis.xAxis * sx + basis.zAxis * sz) * (rad * mid)
            val zPt = basis.origin + (basis.xAxis * sx + basis.yAxis * sy) * (rad * mid)
            GizmoScreenLabels(
                xPos = projectWorldToScreen(xPt, viewMatrix, projMatrix),
                yPos = projectWorldToScreen(yPt, viewMatrix, projMatrix),
                zPos = projectWorldToScreen(zPt, viewMatrix, projMatrix),
                viewportW = viewportW,
                viewportH = viewportH
            )
        } else {
            val tipReach = if (tool == TransformTool.SCALE) len * 1.03f else len * 1.07f
            GizmoScreenLabels(
                xPos = projectWorldToScreen(basis.origin + basis.xAxis * tipReach, viewMatrix, projMatrix),
                yPos = projectWorldToScreen(basis.origin + basis.yAxis * tipReach, viewMatrix, projMatrix),
                zPos = projectWorldToScreen(basis.origin + basis.zAxis * tipReach, viewMatrix, projMatrix),
                viewportW = viewportW,
                viewportH = viewportH
            )
        }
    }

    companion object {
        const val MIN_CAMERA_DISTANCE = 0.15f
        const val MAX_CAMERA_DISTANCE = 250f
        const val CAMERA_FOV_DEG = 45f
        const val CAMERA_NEAR = 0.02f
        const val CAMERA_FAR = 1200f
        const val ORTHO_HALF_HEIGHT_FACTOR = 0.42f

        const val MIN_NODE_SCALE = 0.01f
        const val MAX_NODE_SCALE = 100f

        const val GIZMO_AXIS_LENGTH = 0.94f
        const val ROTATE_ARC_RADIUS_RATIO = 0.72f
        const val ROTATE_ARC_START_DEG = 16f
        const val ROTATE_ARC_END_DEG = 74f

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
         * Builds the live gizmo coordinate frame:
         * - Tracks a rigged character's live animated pelvis/hips position so Move & Rotate gizmos
         *   always move smoothly WITH the character during drags AND animation playback.
         * - Rotates the X/Y/Z axes with the character/object's live world rotation matrix in ROTATE mode
         *   so the Rotate gizmo rotates right along with the character (while SCALE & MOVE stay clean).
         */
        fun computeGizmoBasis(
            node: com.example.engine.model.SceneNode,
            state: com.example.engine.animation.EvaluatedNodeState,
            tool: TransformTool
        ): GizmoBasis {
            val wm = state.worldMatrix
            val rawOrigin = Vec3(wm[12], wm[13], wm[14])
            val isRiggedChar = node.nodeType == NodeType.CHARACTER && node.skeleton != null
            val liveOrigin = if (isRiggedChar) {
                val skel = node.skeleton
                val hipsId = skel.bones.firstOrNull { it.id == "hips" || it.parentId == null }?.id
                val jointPos = if (hipsId != null) {
                    skel.computeWorldJointPositions(state.boneRotations)[hipsId]?.first
                } else null
                if (jointPos != null) {
                    val worldHips = Math3D.transformPoint(wm, jointPos)
                    if (worldHips.x.isFinite() && worldHips.y.isFinite() && worldHips.z.isFinite()) {
                        worldHips
                    } else computeGizmoOrigin(rawOrigin, true)
                } else {
                    computeGizmoOrigin(rawOrigin, true)
                }
            } else {
                rawOrigin
            }

            if (tool != TransformTool.ROTATE) {
                return GizmoBasis(origin = liveOrigin)
            }

            // Orthonormalize the 3x3 rotation columns of worldMatrix so Scale never skews the Rotate gizmo
            val c0 = Vec3(wm[0], wm[1], wm[2])
            val c1 = Vec3(wm[4], wm[5], wm[6])
            val c2 = Vec3(wm[8], wm[9], wm[10])
            val xAxis = if (c0.length() > 1e-4f) c0.normalized() else Vec3(1f, 0f, 0f)
            val yOrtho = c1 - xAxis * c1.dot(xAxis)
            val yAxis = if (yOrtho.length() > 1e-4f) yOrtho.normalized() else Vec3(0f, 1f, 0f)
            val zCross = xAxis.cross(yAxis)
            val zAxis = if (zCross.length() > 1e-4f) zCross.normalized() else (if (c2.length() > 1e-4f) c2.normalized() else Vec3(0f, 0f, 1f))
            return GizmoBasis(origin = liveOrigin, xAxis = xAxis, yAxis = yAxis, zAxis = zAxis)
        }

        /**
         * Determines the camera-facing octant signs (+1/-1 on X, Y, Z) in [basis] space so
         * compact Rotate arcs always hug the front-facing corner of the selected object cleanly.
         */
        fun computeCameraOctantSigns(
            gizmoOrigin: Vec3,
            cameraPos: Vec3,
            basis: GizmoBasis = GizmoBasis(gizmoOrigin)
        ): Triple<Float, Float, Float> {
            val toCam = cameraPos - gizmoOrigin
            val sx = if (toCam.dot(basis.xAxis) >= 0f) 1f else -1f
            val sy = if (toCam.dot(basis.yAxis) >= 0f) 1f else -1f
            val sz = if (toCam.dot(basis.zAxis) >= 0f) 1f else -1f
            return Triple(sx, sy, sz)
        }

        /**
         * Keeps Move/Rotate/Scale gizmos and interactive reticles a compact, touch-friendly
         * screen size across both portrait phones and landscape tablets regardless of zoom distance.
         */
        fun computeGizmoScale(
            gizmoOrigin: Vec3,
            cameraPos: Vec3,
            orthographic: Boolean = false,
            orthoDistance: Float = 5.4f,
            viewportAspect: Float = 1.0f
        ): Float {
            val refDist = if (orthographic) {
                orthoDistance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            } else {
                (gizmoOrigin - cameraPos).length().coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            }
            val aspectFactor = if (viewportAspect < 1.0f) {
                viewportAspect.coerceIn(0.62f, 1.0f)
            } else {
                1.0f
            }
            return (refDist * 0.19f * aspectFactor).coerceIn(0.06f, 45.0f)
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
