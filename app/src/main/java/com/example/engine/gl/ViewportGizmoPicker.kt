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
import com.example.engine.model.NativeTurboBatchBridge
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkeletonData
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
 * Shared pure-Kotlin 3D camera matrix & viewport ray-picking math used by [com.example.engine.filament.FilamentSceneSync]
 * and JVM/Robolectric unit tests (zero GL/JNI calls).
 */
class SceneViewportPicker {
    @Volatile
    var viewportW: Int = 1
    @Volatile
    var viewportH: Int = 1

    private val snapshotViewA = Math3D.identity()
    private val snapshotViewB = Math3D.identity()
    private val snapshotProjA = Math3D.identity()
    private val snapshotProjB = Math3D.identity()
    private var snapshotToggle = false

    @Volatile
    var lastViewMatrix: FloatArray = snapshotViewA
        private set
    @Volatile
    var lastProjMatrix: FloatArray = snapshotProjA
        private set
    @Volatile
    var lastCameraPos: Vec3 = Vec3(0f, 2f, 6f)

    private val bvhHitScratch = FloatArray(5)

    /**
     * Atomically swaps pre-allocated double-buffered camera snapshots from the GL thread
     * (zero heap allocations per frame) so UI-thread touch picking never observes torn matrices.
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
        val nextView = if (snapshotToggle) snapshotViewA else snapshotViewB
        val nextProj = if (snapshotToggle) snapshotProjA else snapshotProjB
        snapshotToggle = !snapshotToggle
        System.arraycopy(viewMatrix, 0, nextView, 0, 16)
        System.arraycopy(projMatrix, 0, nextProj, 0, 16)
        lastViewMatrix = nextView
        lastProjMatrix = nextProj
        lastCameraPos = cameraPos
    }

    fun computeCameraMatrices(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewOut: FloatArray = FloatArray(16),
        projOut: FloatArray = FloatArray(16),
        commitSnapshot: Boolean = true,
        frame: Float = scene.timeline.currentFrame
    ): Vec3 {
        val safeAspect = aspect.coerceIn(0.25f, 4f)
        val cam = scene.viewportCamera
        val directorPose = com.example.engine.animation.CinematicCameraEngine.resolveEffectiveCameraPose(
            scene = scene,
            evaluated = evaluated,
            frame = frame,
            forExport = forExport,
            fps = scene.timeline.fps
        )
        val camPos: Vec3 = if (directorPose != null) {
            setLookAt(viewOut, directorPose.eye, directorPose.target, directorPose.up)
            setPerspective(projOut, directorPose.fovDeg, safeAspect, directorPose.nearClip, directorPose.farClip)
            directorPose.eye
        } else {
            val (yaw, pitch) = resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
            val dist = cam.distance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)
            val eye = Math3D.orbitCameraPosition(cam.target, yaw, pitch, dist)
            setLookAt(viewOut, eye, cam.target, Vec3(0f, 1f, 0f))
            val dynamicNear = (dist * 0.008f).coerceIn(0.015f, 0.5f)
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
        val cz = vp[2] * worldPt.x + vp[6] * worldPt.y + vp[10] * worldPt.z + vp[14]
        val w = vp[3] * worldPt.x + vp[7] * worldPt.y + vp[11] * worldPt.z + vp[15]
        if (w <= 1e-4f || !w.isFinite()) return null
        val ndcZ = cz / w
        if (!ndcZ.isFinite() || ndcZ < -1.0f || ndcZ > 1.0f) return null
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
        if (!state.visible) return GizmoAxisHit.NONE
        val origin = Vec3(state.worldMatrix[12], state.worldMatrix[13], state.worldMatrix[14])
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val camPos = lastCameraPos
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, viewMat, projMat)

        val isRiggedChar = node.skeleton != null && node.skeleton.bones.isNotEmpty()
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

        fun pointToSegmentDist2D(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val abx = bx - ax
            val aby = by - ay
            val abLenSq = abx * abx + aby * aby
            val t = if (abLenSq > 1e-4f) {
                (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0f, 1f)
            } else 0f
            val cx = ax + abx * t
            val cy = ay + aby * t
            return kotlin.math.hypot(px - cx, py - cy)
        }

        // 1. Transform Gizmo Axis Check (Move / Rotate / Scale) using continuous 2D screen-space
        // segment/polyline distance so neighboring axis spheres never steal a direct tap.
        if (cfg.transformTool != TransformTool.SELECT) {
            val axisLen = GIZMO_AXIS_LENGTH * gizmoScale
            val minDim = minOf(viewportW, viewportH).coerceAtLeast(320).toFloat()
            val touchRadiusPx = (minDim * 0.0506f).coerceIn(32f, 78f)

            data class AxisCandidate(val axis: GizmoAxisHit, val screenDistPx: Float, val depth: Float)

            val candidates = if (cfg.transformTool == TransformTool.ROTATE) {
                val rad = axisLen * ROTATE_ARC_RADIUS_RATIO
                val (sx, sy, sz) = computeCameraOctantSigns(gizmoOrigin, camPos, basis)

                fun arcAndRingCandidate(axis: GizmoAxisHit, u: Vec3, v: Vec3, signU: Float, signV: Float): AxisCandidate {
                    val uFace = u * signU
                    val vFace = v * signV
                    var bestPx = Float.POSITIVE_INFINITY
                    var bestDepth = Float.POSITIVE_INFINITY
                    val arcSamples = 14
                    val aStart = Math.toRadians(ROTATE_ARC_START_DEG.toDouble())
                    val aEnd = Math.toRadians(ROTATE_ARC_END_DEG.toDouble())
                    var prevScreen: Pair<Float, Float>? = null
                    var prevWorld: Vec3? = null
                    for (i in 0..arcSamples) {
                        val t = i.toDouble() / arcSamples.toDouble()
                        val ang = aStart + (aEnd - aStart) * t
                        val pt = gizmoOrigin + uFace * (cos(ang).toFloat() * rad) + vFace * (sin(ang).toFloat() * rad)
                        val sp = projectWorldToScreen(pt, viewMat, projMat)
                        if (sp != null && prevScreen != null && prevWorld != null) {
                            val dPx = pointToSegmentDist2D(touchX, touchY, prevScreen.first, prevScreen.second, sp.first, sp.second)
                            val midDepth = (((prevWorld + pt) * 0.5f) - camPos).length()
                            if (dPx < bestPx) {
                                bestPx = dPx
                                bestDepth = midDepth
                            }
                        }
                        prevScreen = sp
                        prevWorld = pt
                    }
                    // Direct hit check on the floating X/Y/Z arc badge anchor
                    val badgeAnchor = gizmoOrigin + (uFace + vFace) * (rad * 1.11f * 0.70710677f)
                    projectWorldToScreen(badgeAnchor, viewMat, projMat)?.let { bsp ->
                        val dPx = kotlin.math.hypot(touchX - bsp.first, touchY - bsp.second) * 0.85f
                        if (dPx < bestPx) {
                            bestPx = dPx
                            bestDepth = (badgeAnchor - camPos).length()
                        }
                    }
                    if (bestPx <= touchRadiusPx * 1.12f) {
                        return AxisCandidate(axis, bestPx, bestDepth)
                    }

                    // Full-ring fallback with slight priority penalty so front arcs always win over back ring
                    var ringPx = Float.POSITIVE_INFINITY
                    var ringDepth = Float.POSITIVE_INFINITY
                    val samples = 24
                    var prevRingSp: Pair<Float, Float>? = null
                    var prevRingW: Vec3? = null
                    for (i in 0..samples) {
                        val ang = (i.toDouble() / samples.toDouble()) * 2.0 * Math.PI
                        val pt = gizmoOrigin + u * (cos(ang).toFloat() * rad) + v * (sin(ang).toFloat() * rad)
                        val sp = projectWorldToScreen(pt, viewMat, projMat)
                        if (sp != null && prevRingSp != null && prevRingW != null) {
                            val dPx = pointToSegmentDist2D(touchX, touchY, prevRingSp.first, prevRingSp.second, sp.first, sp.second)
                            val midDepth = (((prevRingW + pt) * 0.5f) - camPos).length()
                            if (dPx < ringPx) {
                                ringPx = dPx
                                ringDepth = midDepth
                            }
                        }
                        prevRingSp = sp
                        prevRingW = pt
                    }
                    val penalized = if (ringPx <= touchRadiusPx * 0.90f) ringPx + 10f else Float.POSITIVE_INFINITY
                    return AxisCandidate(axis, penalized, ringDepth)
                }

                listOf(
                    arcAndRingCandidate(GizmoAxisHit.X, basis.yAxis, basis.zAxis, sy, sz),
                    arcAndRingCandidate(GizmoAxisHit.Y, basis.xAxis, basis.zAxis, sx, sz),
                    arcAndRingCandidate(GizmoAxisHit.Z, basis.xAxis, basis.yAxis, sx, sy)
                )
            } else {
                val tipReach = if (cfg.transformTool == TransformTool.SCALE) axisLen * 1.03f else axisLen * 1.07f
                fun axisCandidate(axis: GizmoAxisHit, dir: Vec3): AxisCandidate {
                    val startWorld = gizmoOrigin + dir * (axisLen * 0.24f)
                    val endWorld = gizmoOrigin + dir * tipReach
                    val s0 = projectWorldToScreen(startWorld, viewMat, projMat)
                    val s1 = projectWorldToScreen(endWorld, viewMat, projMat)
                    var bestPx = Float.POSITIVE_INFINITY
                    var bestDepth = ((startWorld + endWorld) * 0.5f - camPos).length()
                    if (s0 != null && s1 != null) {
                        bestPx = pointToSegmentDist2D(touchX, touchY, s0.first, s0.second, s1.first, s1.second)
                        // Project touch fraction along segment to estimate accurate depth at closest point
                        val abx = s1.first - s0.first
                        val aby = s1.second - s0.second
                        val abLenSq = abx * abx + aby * aby
                        val t = if (abLenSq > 1e-4f) {
                            (((touchX - s0.first) * abx + (touchY - s0.second) * aby) / abLenSq).coerceIn(0f, 1f)
                        } else 0.5f
                        val closestWorld = Vec3.lerp(startWorld, endWorld, t)
                        bestDepth = (closestWorld - camPos).length()
                        // Slight bonus when tapping directly on the tip arrowhead/cube/badge
                        val badgeDist = kotlin.math.hypot(touchX - s1.first, touchY - s1.second)
                        if (badgeDist < bestPx) {
                            bestPx = badgeDist * 0.88f
                            bestDepth = (endWorld - camPos).length()
                        }
                    }
                    return AxisCandidate(axis, if (bestPx <= touchRadiusPx) bestPx else Float.POSITIVE_INFINITY, bestDepth)
                }
                listOf(
                    axisCandidate(GizmoAxisHit.X, basis.xAxis),
                    axisCandidate(GizmoAxisHit.Y, basis.yAxis),
                    axisCandidate(GizmoAxisHit.Z, basis.zAxis)
                )
            }

            val hits = candidates.filter { it.screenDistPx.isFinite() }
            if (hits.isNotEmpty()) {
                val minScreenDist = hits.minOf { it.screenDistPx }
                // Break near-ties (within 7px, e.g., crossing axes) in favor of the axis closest to the camera
                val winner = hits
                    .filter { it.screenDistPx <= minScreenDist + 7f }
                    .minByOrNull { it.depth }
                    ?: hits.minByOrNull { it.screenDistPx }
                if (winner != null) return winner.axis
            }
        }

        // 2. Character Eye Look-At reticle & Ground Root Ring perimeter (when not in Modeling Edit mode)
        if (isRiggedChar && cfg.editorMode != EditorMode.EDIT) {
            val skel = node.skeleton
            val headRot = state.boneRotations["head"]
                ?: skel.bones.firstOrNull { it.id.contains("head", ignoreCase = true) }?.poseRotation
                ?: Vec3.ZERO
            val eyeTarget = computeCharacterEyeTarget(
                worldOrigin = origin,
                worldMatrix = state.worldMatrix,
                headRotDeg = headRot,
                skeleton = skel,
                bonePose = state.boneRotations
            )
            val eyeScale = computeGizmoScale(
                gizmoOrigin = eyeTarget,
                cameraPos = camPos,
                orthographic = cfg.scene.viewportCamera.orthographic,
                orthoDistance = cfg.scene.viewportCamera.distance,
                viewportAspect = aspect
            )
            if (Math3D.raySphereHitDistance(ray, eyeTarget, 0.24f * eyeScale) != null) {
                return GizmoAxisHit.EYE_LOOK_AT
            }

            // Ground Root Ring perimeter intersection scaled with character horizontal size
            if (abs(ray.direction.y) > 1e-4f) {
                val ringRadius = computeCharacterRootRingRadius(state.worldMatrix)
                val ringTolerance = maxOf(0.14f, ringRadius * 0.28f).coerceAtMost(2.5f)
                val planeY = origin.y + 0.025f
                val t = (planeY - ray.origin.y) / ray.direction.y
                if (t > 0.05f) {
                    val hitPt = ray.origin + ray.direction * t
                    val distXZ = kotlin.math.hypot(hitPt.x - origin.x, hitPt.z - origin.z)
                    if (abs(distXZ - ringRadius) <= ringTolerance) {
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

        var bestGeoNodeId: String? = null
        var bestGeoDist = Float.POSITIVE_INFINITY
        var bestHelperNodeId: String? = null
        var bestHelperDist = Float.POSITIVE_INFINITY
        val helperLocalBounds = Aabb3D(Vec3(-0.18f, -0.18f, -0.18f), Vec3(0.18f, 0.18f, 0.18f))
        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            if (node.categoryTag == Environment3DFactory.ENV_NODE_TAG) continue
            val isGeometry = node.mesh != null ||
                node.nodeType == NodeType.CHARACTER ||
                node.nodeType == NodeType.MESH ||
                node.nodeType == NodeType.TEXT_3D ||
                node.nodeType == NodeType.MEDIA_PLANE
            if (isGeometry) {
                val localBounds = node.mesh?.computeLocalBounds() ?: Aabb3D(Vec3(-0.35f, -0.35f, -0.35f), Vec3(0.35f, 0.35f, 0.35f))
                val aabb = computeWorldAabbFrom8Corners(localBounds, state.worldMatrix, pad = 0.12f)
                val hit = Math3D.rayAabbHitDistance(ray, aabb)
                if (hit != null && hit < bestGeoDist) {
                    bestGeoDist = hit
                    bestGeoNodeId = node.id
                }
            } else {
                val aabb = computeWorldAabbFrom8Corners(helperLocalBounds, state.worldMatrix, pad = 0.04f)
                val hit = Math3D.rayAabbHitDistance(ray, aabb)
                if (hit != null && hit < bestHelperDist) {
                    bestHelperDist = hit
                    bestHelperNodeId = node.id
                }
            }
        }
        return (bestGeoNodeId ?: bestHelperNodeId) to null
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

        // Exact 1:1 screen-space projection along the 3D axis vector using a distance-scaled probe
        // so Move & Scale stay silky and accurate across 0.15m macro zoom up to 250m far zoom.
        val viewMat = lastViewMatrix
        val projMat = lastProjMatrix
        val camDist = (anchorWorld - lastCameraPos).length().coerceAtLeast(MIN_CAMERA_DISTANCE)
        val probeLen = maxOf(0.5f, camDist * 0.15f)
        val maxStep = maxOf(6f, camDist * 0.45f)
        val p0 = projectWorldToScreen(anchorWorld, viewMat, projMat)
        val p1 = projectWorldToScreen(anchorWorld + axisDir * probeLen, viewMat, projMat)
        if (p0 != null && p1 != null) {
            val ax = p1.first - p0.first
            val ay = p1.second - p0.second
            val lenSq = ax * ax + ay * ay
            if (lenSq > 25f) {
                val worldDist = (((deltaX * ax + deltaY * ay) / lenSq) * probeLen).coerceIn(-maxStep, maxStep)
                if (worldDist.isFinite()) return axisDir * worldDist
            }
        }
        // Fallback when looking nearly straight down the axis
        val freeDelta = projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY) - anchorWorld
        return axisDir * freeDelta.dot(axisDir).coerceIn(-maxStep, maxStep)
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
        // Grazing-angle fallback (when looking almost edge-on at a rotation ring): viewport-normalized tangent sweep
        val minDim = minOf(viewportW, viewportH).coerceAtLeast(320).toFloat()
        val degPerPx = 280f / minDim
        val camDist = (basis.origin - lastCameraPos).length().coerceAtLeast(MIN_CAMERA_DISTANCE)
        val probeLen = maxOf(0.5f, camDist * 0.15f)
        val p0 = projectWorldToScreen(basis.origin)
        val p1 = projectWorldToScreen(basis.origin + axisDir * probeLen)
        if (p0 != null && p1 != null) {
            val ax = p1.first - p0.first
            val ay = p1.second - p0.second
            val aLen = kotlin.math.hypot(ax, ay)
            if (aLen > 4f) {
                // Perpendicular screen tangent direction
                val tx = -ay / aLen
                val ty = ax / aLen
                val dTan = (curX - prevX) * tx + (curY - prevY) * ty
                return (dTan * degPerPx).coerceIn(-45f, 45f)
            }
        }
        return ((curX - prevX) * degPerPx).coerceIn(-45f, 45f)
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

    /**
     * Raycasts a 2D viewport touch against a node's triangle mesh in local space using
     * Möller-Trumbore intersection so Weight Paint strokes paint exact 3D mesh surfaces.
     */
    fun raycastMeshLocalHit(
        cfg: RenderConfig,
        touchX: Float,
        touchY: Float,
        nodeId: String
    ): Vec3? {
        val node = cfg.scene.nodes.firstOrNull { it.id == nodeId } ?: return null
        val mesh = node.mesh ?: return null
        if (mesh.vertexCount <= 0 || mesh.indices.size < 3) return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[nodeId] ?: return null
        if (!state.visible) return null

        val worldRay = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)
        val invWorld = Math3D.invert(state.worldMatrix)
        val localOrigin = Math3D.transformPoint(invWorld, worldRay.origin)
        val localEnd = Math3D.transformPoint(invWorld, worldRay.origin + worldRay.direction)
        val localDir = (localEnd - localOrigin).normalized()

        val bounds = mesh.computeLocalBounds()
        val pad = 0.08f
        val paddedBounds = Aabb3D(
            bounds.min - Vec3(pad, pad, pad),
            bounds.max + Vec3(pad, pad, pad)
        )
        if (Math3D.rayAabbHitDistance(com.example.engine.model.Ray3D(localOrigin, localDir), paddedBounds) == null) {
            return null
        }

        val hitT = synchronized(bvhHitScratch) {
            if (NativeTurboBatchBridge.raycastMeshBvh(
                    mesh = mesh,
                    ox = localOrigin.x, oy = localOrigin.y, oz = localOrigin.z,
                    dx = localDir.x, dy = localDir.y, dz = localDir.z,
                    outHit5 = bvhHitScratch
                )
            ) {
                bvhHitScratch[0]
            } else {
                Float.NaN
            }
        }
        return if (hitT.isFinite()) localOrigin + localDir * hitT else null
    }

    data class MeshSurfaceHit(
        val localPos: Vec3,
        val triIndex: Int,
        val u: Float,
        val v: Float
    )

    /**
     * Raycasts a 2D viewport touch against a node's triangle mesh and returns local position,
     * hit triangle index, and interpolated barycentric `(u, v)` for live 3D Texture Painting.
     */
    fun raycastMeshSurfaceHit(
        cfg: RenderConfig,
        touchX: Float,
        touchY: Float,
        nodeId: String
    ): MeshSurfaceHit? {
        val node = cfg.scene.nodes.firstOrNull { it.id == nodeId } ?: return null
        val mesh = node.mesh ?: return null
        if (mesh.vertexCount <= 0 || mesh.indices.size < 3) return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[nodeId] ?: return null
        if (!state.visible) return null

        val worldRay = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)
        val invWorld = Math3D.invert(state.worldMatrix)
        val localOrigin = Math3D.transformPoint(invWorld, worldRay.origin)
        val localEnd = Math3D.transformPoint(invWorld, worldRay.origin + worldRay.direction)
        val localDir = (localEnd - localOrigin).normalized()

        val bounds = mesh.computeLocalBounds()
        val pad = 0.08f
        val paddedBounds = Aabb3D(bounds.min - Vec3(pad, pad, pad), bounds.max + Vec3(pad, pad, pad))
        if (Math3D.rayAabbHitDistance(com.example.engine.model.Ray3D(localOrigin, localDir), paddedBounds) == null) {
            return null
        }

        val indices = mesh.indices
        val uvs = mesh.uvs
        val hasUvs = uvs.size >= mesh.vertexCount * 2
        var bestT = Float.NaN
        var bestTri = -1
        var bestBu = 0f
        var bestBv = 0f

        val hit = synchronized(bvhHitScratch) {
            val ok = NativeTurboBatchBridge.raycastMeshBvh(
                mesh = mesh,
                ox = localOrigin.x, oy = localOrigin.y, oz = localOrigin.z,
                dx = localDir.x, dy = localDir.y, dz = localDir.z,
                outHit5 = bvhHitScratch
            )
            if (ok) {
                bestT = bvhHitScratch[0]
                bestTri = bvhHitScratch[1].toInt()
                bestBu = bvhHitScratch[2]
                bestBv = bvhHitScratch[3]
            }
            ok
        }

        if (!hit || !bestT.isFinite() || bestTri < 0) return null
        val hitPos = localOrigin + localDir * bestT
        var outU = 0.5f
        var outV = 0.5f
        if (hasUvs) {
            val i0 = indices[bestTri * 3]
            val i1 = indices[bestTri * 3 + 1]
            val i2 = indices[bestTri * 3 + 2]
            val bw0 = (1f - bestBu - bestBv).coerceIn(0f, 1f)
            outU = (uvs[i0 * 2] * bw0 + uvs[i1 * 2] * bestBu + uvs[i2 * 2] * bestBv).coerceIn(0f, 1f)
            outV = (uvs[i0 * 2 + 1] * bw0 + uvs[i1 * 2 + 1] * bestBu + uvs[i2 * 2 + 1] * bestBv).coerceIn(0f, 1f)
        }
        return MeshSurfaceHit(hitPos, bestTri, outU, outV)
    }

    companion object {
        const val MIN_CAMERA_DISTANCE = 0.25f
        const val MAX_CAMERA_DISTANCE = 200f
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
            val isRiggedChar = node.skeleton != null && node.skeleton.bones.isNotEmpty()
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
            return (refDist * 0.115f * aspectFactor).coerceIn(0.06f, 24.0f)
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
        /**
         * Computes the Ground Root Ring radius scaled cleanly with the character's horizontal world scale.
         */
        fun computeCharacterRootRingRadius(worldMatrix: FloatArray): Float {
            val sx = kotlin.math.sqrt(worldMatrix[0] * worldMatrix[0] + worldMatrix[1] * worldMatrix[1] + worldMatrix[2] * worldMatrix[2])
            val sz = kotlin.math.sqrt(worldMatrix[8] * worldMatrix[8] + worldMatrix[9] * worldMatrix[9] + worldMatrix[10] * worldMatrix[10])
            val horizScale = maxOf(sx, sz).takeIf { it.isFinite() && it > 1e-4f } ?: 1f
            return (0.44f * horizScale).coerceIn(0.12f, 25f)
        }

        fun computeCharacterEyeTarget(
            worldOrigin: Vec3,
            worldMatrix: FloatArray,
            headRotDeg: Vec3,
            skeleton: SkeletonData? = null,
            bonePose: Map<String, Vec3> = emptyMap()
        ): Vec3 {
            val yawRad = Math.toRadians(headRotDeg.y.coerceIn(-65f, 65f).toDouble())
            val pitchRad = Math.toRadians((-headRotDeg.x).coerceIn(-35f, 35f).toDouble())

            var headLocalAnchor = Vec3(0f, 1.58f, 0f)
            var dist = 0.92f
            if (skeleton != null) {
                val headBone = skeleton.bones.firstOrNull { it.id == "head" }
                    ?: skeleton.bones.firstOrNull { it.id.contains("head", ignoreCase = true) }
                if (headBone != null) {
                    val joints = skeleton.computeWorldJointPositions(bonePose)
                    val pair = joints[headBone.id]
                    if (pair != null) {
                        val (lh, lt) = pair
                        val anchor = Vec3.lerp(lh, lt, 0.52f)
                        if (anchor.x.isFinite() && anchor.y.isFinite() && anchor.z.isFinite()) {
                            headLocalAnchor = anchor
                            val boneLen = (lt - lh).length()
                            if (boneLen.isFinite() && boneLen > 1e-4f) {
                                dist = (boneLen * 2.4f).coerceIn(0.45f, 1.20f)
                            }
                        }
                    }
                }
            }

            val localPos = Vec3(
                headLocalAnchor.x + (sin(yawRad) * cos(pitchRad) * dist).toFloat(),
                headLocalAnchor.y + (sin(pitchRad) * dist * 0.72f).toFloat(),
                headLocalAnchor.z + (cos(yawRad) * cos(pitchRad) * dist).toFloat()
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

/**
 * Pure-Kotlin, zero-allocation viewport camera navigation math shared between the real-time
 * Filament touch fast-path ([com.example.engine.filament.FilamentViewportSurface]) and [com.example.viewmodel.StudioAppViewModel].
 *
 * Uses standard 3D reversible orbit-target zoom + simultaneous 1:1 screen-plane pan so
 * pinching to max zoom-in or max zoom-out NEVER launches [target] into empty sky or underground.
 */
object ViewportCameraMath {
    private const val PERSPECTIVE_SPAN_PER_DIST = 0.8284271f // 2 * tan(45° / 2)
    private const val MAX_PAN_XZ = 350f
    private const val MIN_PAN_Y = -40f
    private const val MAX_PAN_Y = 120f
    const val PINCH_EXPONENT = 1.35f

    data class AnchoredPinchResult(
        val distance: Float,
        val hitClamp: Boolean
    )

    /**
     * Path-independent anchored pinch-to-zoom calculation.
     * Returns [hitClamp] = true whenever the raw desired distance hits [MIN_CAMERA_DISTANCE] or
     * [MAX_CAMERA_DISTANCE] so the touch controller can immediately re-anchor the pinch span —
     * guaranteeing instant zero-dead-zone zoom reversal after a max pinch.
     */
    fun computeAnchoredPinchDistance(
        anchorDistance: Float,
        anchorSpanPx: Float,
        currentSpanPx: Float,
        minSpanPx: Float
    ): AnchoredPinchResult {
        val safeAnchorDist = anchorDistance.coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
        val safeAnchorSpan = maxOf(anchorSpanPx, minSpanPx).coerceAtLeast(1f)
        val safeCurSpan = maxOf(currentSpanPx, minSpanPx).coerceAtLeast(1f)
        val ratio = (safeCurSpan / safeAnchorSpan)
        if (!ratio.isFinite() || ratio <= 0f) {
            return AnchoredPinchResult(safeAnchorDist, false)
        }
        val gain = Math.pow(ratio.toDouble(), PINCH_EXPONENT.toDouble()).toFloat()
        if (!gain.isFinite() || gain <= 1e-5f) {
            return AnchoredPinchResult(safeAnchorDist, false)
        }
        val rawDist = safeAnchorDist / gain
        val clamped = rawDist.coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
        val hitClamp = rawDist <= SceneViewportPicker.MIN_CAMERA_DISTANCE ||
            rawDist >= SceneViewportPicker.MAX_CAMERA_DISTANCE
        return AnchoredPinchResult(clamped, hitClamp)
    }

    fun applyOrbit(
        cam: com.example.engine.model.ViewportCameraState,
        deltaYaw: Float,
        deltaPitch: Float
    ): com.example.engine.model.ViewportCameraState {
        if (!deltaYaw.isFinite() || !deltaPitch.isFinite()) return cam
        val (baseYaw, basePitch) = SceneViewportPicker.resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
        val rawYaw = (baseYaw + deltaYaw) % 360f
        val wrappedYaw = when {
            rawYaw > 180f -> rawYaw - 360f
            rawYaw < -180f -> rawYaw + 360f
            else -> rawYaw
        }
        return cam.copy(
            yawDeg = wrappedYaw,
            pitchDeg = (basePitch + deltaPitch).coerceIn(-88f, 88f),
            preset = CameraPreset.FREE,
            orthographic = false
        )
    }

    /**
     * Converts an active director [com.example.engine.animation.ResolvedCameraPose] into an
     * exact equivalent free-orbit [com.example.engine.model.ViewportCameraState] so grabbing
     * the viewport from `CAMERA_VIEW` produces zero camera snap or jump.
     */
    fun unlockCameraFromPose(
        cam: com.example.engine.model.ViewportCameraState,
        pose: com.example.engine.animation.ResolvedCameraPose
    ): com.example.engine.model.ViewportCameraState {
        val safePose = com.example.engine.animation.CinematicCameraEngine.sanitizeCameraPose(pose)
        val offset = safePose.eye - safePose.target
        val rawDist = offset.length()
        val dist = if (rawDist.isFinite() && rawDist > 1e-4f) {
            rawDist.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
        } else {
            cam.distance.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
        }
        val dir = if (rawDist.isFinite() && rawDist > 1e-4f) offset * (1f / rawDist) else Vec3(0f, 0f, 1f)
        val pitchDeg = Math.toDegrees(kotlin.math.asin(dir.y.coerceIn(-1f, 1f).toDouble())).toFloat()
            .coerceIn(-86f, 86f)
        val yawDeg = Math.toDegrees(kotlin.math.atan2(dir.x.toDouble(), dir.z.toDouble())).toFloat()
        val safeTarget = Vec3(
            safePose.target.x.coerceIn(-MAX_PAN_XZ, MAX_PAN_XZ),
            safePose.target.y.coerceIn(MIN_PAN_Y, MAX_PAN_Y),
            safePose.target.z.coerceIn(-MAX_PAN_XZ, MAX_PAN_XZ)
        )
        return cam.copy(
            target = safeTarget,
            yawDeg = if (yawDeg.isFinite()) yawDeg else cam.yawDeg,
            pitchDeg = if (pitchDeg.isFinite()) pitchDeg else cam.pitchDeg,
            distance = dist,
            preset = CameraPreset.FREE,
            orthographic = false
        )
    }

    fun applyPan(
        cam: com.example.engine.model.ViewportCameraState,
        normDeltaX: Float,
        normDeltaY: Float
    ): com.example.engine.model.ViewportCameraState {
        if (!normDeltaX.isFinite() || !normDeltaY.isFinite()) return cam
        return applyDistanceAndPan(
            cam = cam,
            targetDistance = cam.distance,
            normPanX = normDeltaX,
            normPanY = normDeltaY
        )
    }

    fun applyZoom(
        cam: com.example.engine.model.ViewportCameraState,
        factor: Float
    ): com.example.engine.model.ViewportCameraState {
        if (!factor.isFinite() || factor <= 0.05f) return cam
        val safeZoom = factor.coerceIn(0.35f, 2.85f)
        val oldDist = cam.distance.coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
        val nextDist = (oldDist / safeZoom).coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
        return applyDistanceAndPan(
            cam = cam,
            targetDistance = nextDist,
            normPanX = 0f,
            normPanY = 0f
        )
    }

    /**
     * Atomically updates orbit distance (reversible around [cam.target] with zero sky/ground drift)
     * and applies simultaneous 1:1 screen-plane pan ([normPanX], [normPanY]).
     */
    fun applyDistanceAndPan(
        cam: com.example.engine.model.ViewportCameraState,
        targetDistance: Float,
        normPanX: Float,
        normPanY: Float
    ): com.example.engine.model.ViewportCameraState {
        val safePanX = if (normPanX.isFinite()) normPanX.coerceIn(-0.6f, 0.6f) else 0f
        val safePanY = if (normPanY.isFinite()) normPanY.coerceIn(-0.6f, 0.6f) else 0f
        val newDist = if (targetDistance.isFinite()) {
            targetDistance.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
        } else {
            cam.distance.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
        }

        val (effYaw, effPitch) = SceneViewportPicker.resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
        val nextTarget = if (abs(safePanX) > 1e-6f || abs(safePanY) > 1e-6f) {
            val yawRad = effYaw * Math3D.DEG_TO_RAD
            val pitchRad = effPitch * Math3D.DEG_TO_RAD
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)
            val cosP = cos(pitchRad)
            val sinP = sin(pitchRad)

            val right = Vec3(cosY, 0f, -sinY)
            val camUp = Vec3(-sinP * sinY, cosP, -sinP * cosY)

            val spanPerDist = if (cam.orthographic) {
                SceneViewportPicker.ORTHO_HALF_HEIGHT_FACTOR * 2f
            } else {
                PERSPECTIVE_SPAN_PER_DIST
            }
            val panSpanH = newDist * spanPerDist
            val raw = cam.target + right * (-safePanX * panSpanH) + camUp * (safePanY * panSpanH)
            Vec3(
                raw.x.coerceIn(-MAX_PAN_XZ, MAX_PAN_XZ),
                raw.y.coerceIn(MIN_PAN_Y, MAX_PAN_Y),
                raw.z.coerceIn(-MAX_PAN_XZ, MAX_PAN_XZ)
            )
        } else {
            cam.target
        }

        return cam.copy(
            target = nextTarget,
            distance = newDist,
            yawDeg = effYaw,
            pitchDeg = effPitch,
            preset = if (cam.preset == CameraPreset.CAMERA_VIEW) CameraPreset.FREE else cam.preset
        )
    }
}

