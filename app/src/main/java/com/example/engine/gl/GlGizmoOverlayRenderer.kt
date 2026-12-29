package com.example.engine.gl

import android.opengl.GLES30
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.animation.IkSolver
import com.example.engine.model.IkLimb
import com.example.engine.model.LightType
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkeletonData
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.physics.WorldBodyCapsule
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zero-allocation bridge allowing [GlGizmoOverlayRenderer] to reuse [GlSceneRenderer]'s
 * pre-allocated dynamic line/triangle direct [FloatBuffer] and streaming VBO.
 */
internal interface DynamicOverlayLineSink {
    fun ensureDynamicBuffer(floatCapacity: Int): FloatBuffer
    fun drawDynamicLines(
        interleavedBuffer: FloatBuffer,
        vertexCount: Int,
        viewProj: FloatArray,
        mode: Int,
        widthOrPointSize: Float
    )
}

/**
 * Renders all interactive 3D viewport overlays and studio gizmos using [GlSceneRenderer]'s
 * shared dynamic line/triangle streaming buffer with zero per-frame heap buffer allocations:
 * - Move / Rotate / Scale 3D Transform Gizmos
 * - Octahedral 3D IK Handles
 * - Light & Camera Viewport Frustum/Aim Helpers
 * - Character Studio Root Ring, Eye Look-At Reticle & Joint Dots
 * - 3D Catmull-Rom Motion Trajectory Spline & Waypoints
 * - Skeleton Armature Bone Overlay
 */
internal class GlGizmoOverlayRenderer(
    private val lineSink: DynamicOverlayLineSink
) {

    fun drawSkeletonOverlay(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        selectedBoneId: String?,
        isNodeSelected: Boolean,
        viewProj: FloatArray,
        colorCodedPins: Boolean = false
    ) {
        if (skeleton.bones.isEmpty()) return
        val joints = skeleton.computeWorldJointPositions(bonePose)
        val boneCount = skeleton.bones.size
        val lineBuf = lineSink.ensureDynamicBuffer(boneCount * 10 * 7)
        var lineVerts = 0

        for (bone in skeleton.bones) {
            val (lh, lt) = joints[bone.id] ?: continue
            val h = Math3D.transformPoint(worldMatrix, lh)
            val t = Math3D.transformPoint(worldMatrix, lt)
            val isSel = bone.id == selectedBoneId
            val r: Float
            val g: Float
            val b: Float
            if (colorCodedPins) {
                when {
                    isSel -> { r = 1.0f; g = 1.0f; b = 1.0f }
                    else -> when (GuidedRigAndWeightPaintEngine.classifyJointSide(bone.id, bone.name)) {
                        GuidedRigAndWeightPaintEngine.JointSide.CENTER -> { r = 0.98f; g = 0.76f; b = 0.14f }
                        GuidedRigAndWeightPaintEngine.JointSide.RIGHT -> { r = 0.20f; g = 0.88f; b = 0.45f }
                        GuidedRigAndWeightPaintEngine.JointSide.LEFT -> { r = 0.13f; g = 0.83f; b = 0.96f }
                    }
                }
            } else {
                r = if (isSel) 0.13f else if (isNodeSelected) 0.96f else 0.60f
                g = if (isSel) 0.83f else if (isNodeSelected) 0.62f else 0.65f
                b = if (isSel) 0.93f else if (isNodeSelected) 0.04f else 0.80f
            }

            val len = (t - h).length().coerceAtLeast(0.03f)
            val side = Vec3(0.042f * (len / 0.4f).coerceIn(0.45f, 1.4f), 0f, 0f)
            val mid = Vec3.lerp(h, t, 0.25f)
            val p1 = mid + side
            val p2 = mid - side

            putSeg(lineBuf, h, p1, r, g, b, 1f)
            putSeg(lineBuf, p1, t, r, g, b, 1f)
            putSeg(lineBuf, h, p2, r, g, b, 1f)
            putSeg(lineBuf, p2, t, r, g, b, 1f)
            putSeg(lineBuf, p1, p2, r, g, b, 1f)
            lineVerts += 10
        }
        lineBuf.position(0)
        lineSink.drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.5f)

        val ptBuf = lineSink.ensureDynamicBuffer(boneCount * 7)
        var ptVerts = 0
        for (bone in skeleton.bones) {
            val (lh, _) = joints[bone.id] ?: continue
            val h = Math3D.transformPoint(worldMatrix, lh)
            val isSel = bone.id == selectedBoneId
            val r: Float
            val g: Float
            val b: Float
            if (colorCodedPins) {
                when {
                    isSel -> { r = 1.0f; g = 1.0f; b = 1.0f }
                    else -> when (GuidedRigAndWeightPaintEngine.classifyJointSide(bone.id, bone.name)) {
                        GuidedRigAndWeightPaintEngine.JointSide.CENTER -> { r = 0.98f; g = 0.76f; b = 0.14f }
                        GuidedRigAndWeightPaintEngine.JointSide.RIGHT -> { r = 0.20f; g = 0.88f; b = 0.45f }
                        GuidedRigAndWeightPaintEngine.JointSide.LEFT -> { r = 0.13f; g = 0.83f; b = 0.96f }
                    }
                }
            } else {
                r = if (isSel) 0.13f else if (isNodeSelected) 0.96f else 0.60f
                g = if (isSel) 0.83f else if (isNodeSelected) 0.62f else 0.65f
                b = if (isSel) 0.93f else if (isNodeSelected) 0.04f else 0.80f
            }
            ptBuf.put(h.x).put(h.y).put(h.z).put(r).put(g).put(b).put(1f)
            ptVerts++
        }
        ptBuf.position(0)
        lineSink.drawDynamicLines(ptBuf, ptVerts, viewProj, GLES30.GL_POINTS, if (colorCodedPins) 16f else 12f)
    }

    /**
     * Draws glowing 3D octahedral IK target diamonds for Left/Right Hands (Cyan) & Left/Right Feet (Gold).
     */
    fun drawIkHandlesOverlay(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        selectedLimb: IkLimb?,
        viewProj: FloatArray
    ) {
        val handles = IkSolver.computeIkHandleWorldPositions(skeleton, worldMatrix, bonePose)
        if (handles.isEmpty()) return

        val lineBuf = lineSink.ensureDynamicBuffer(handles.size * 48 * 7)
        var verts = 0

        fun drawOcta(c: Vec3, s: Float, r: Float, g: Float, b: Float, a: Float) {
            val top = c + Vec3(0f, s, 0f)
            val bot = c + Vec3(0f, -s, 0f)
            val px = c + Vec3(s, 0f, 0f)
            val nx = c + Vec3(-s, 0f, 0f)
            val pz = c + Vec3(0f, 0f, s)
            val nz = c + Vec3(0f, 0f, -s)
            putSeg(lineBuf, top, px, r, g, b, a); putSeg(lineBuf, top, nx, r, g, b, a)
            putSeg(lineBuf, top, pz, r, g, b, a); putSeg(lineBuf, top, nz, r, g, b, a)
            putSeg(lineBuf, bot, px, r, g, b, a); putSeg(lineBuf, bot, nx, r, g, b, a)
            putSeg(lineBuf, bot, pz, r, g, b, a); putSeg(lineBuf, bot, nz, r, g, b, a)
            putSeg(lineBuf, px, pz, r, g, b, a); putSeg(lineBuf, pz, nx, r, g, b, a)
            putSeg(lineBuf, nx, nz, r, g, b, a); putSeg(lineBuf, nz, px, r, g, b, a)
            verts += 24
        }

        for ((limb, center) in handles) {
            val isSel = limb == selectedLimb
            val hex = limb.handleColorHex
            val r = ((hex shr 16) and 0xFF) / 255f
            val g = ((hex shr 8) and 0xFF) / 255f
            val b = (hex and 0xFF) / 255f
            drawOcta(center, if (isSel) 0.13f else 0.095f, r, g, b, 1.0f)
            if (isSel) {
                drawOcta(center, 0.18f, 1.0f, 1.0f, 1.0f, 0.92f)
            }
        }
        lineBuf.position(0)
        lineSink.drawDynamicLines(lineBuf, verts, viewProj, GLES30.GL_LINES, 3.4f)

        val ptBuf = lineSink.ensureDynamicBuffer(handles.size * 7)
        var ptCount = 0
        for ((limb, center) in handles) {
            val isSel = limb == selectedLimb
            val hex = limb.handleColorHex
            val r = if (isSel) 1f else ((hex shr 16) and 0xFF) / 255f
            val g = if (isSel) 1f else ((hex shr 8) and 0xFF) / 255f
            val b = if (isSel) 1f else (hex and 0xFF) / 255f
            ptBuf.put(center.x).put(center.y).put(center.z).put(r).put(g).put(b).put(1f)
            ptCount++
        }
        ptBuf.position(0)
        lineSink.drawDynamicLines(ptBuf, ptCount, viewProj, GLES30.GL_POINTS, 18f)
    }

    fun drawHelpersForLightsAndCameras(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        selectedNodeId: String?,
        viewProj: FloatArray
    ) {
        var helperVerts = 0
        for (node in scene.nodes) {
            if (node.nodeType == NodeType.LIGHT) helperVerts += 10
            else if (node.nodeType == NodeType.CAMERA) helperVerts += 16
        }
        if (helperVerts == 0) return

        val buf = lineSink.ensureDynamicBuffer(helperVerts * 7)
        var written = 0
        for (node in scene.nodes) {
            val st = evaluated.nodeStates[node.id] ?: continue
            if (!st.visible) continue
            val wm = st.worldMatrix
            val p = Vec3(wm[12], wm[13], wm[14])
            val sel = node.id == selectedNodeId
            when (node.nodeType) {
                NodeType.LIGHT -> {
                    val r = if (sel) 0.13f else 0.96f
                    val g = if (sel) 0.83f else 0.72f
                    val b = if (sel) 0.93f else 0.22f
                    val s = 0.20f
                    putSeg(buf, p + Vec3(-s, 0f, 0f), p + Vec3(s, 0f, 0f), r, g, b, 0.85f)
                    putSeg(buf, p + Vec3(0f, -s, 0f), p + Vec3(0f, s, 0f), r, g, b, 0.85f)
                    putSeg(buf, p + Vec3(0f, 0f, -s), p + Vec3(0f, 0f, s), r, g, b, 0.85f)
                    written += 6
                    // Only show floor drop-line & aim ray when the light itself is selected (keeps viewport clean)
                    if (sel) {
                        putSeg(buf, p, Vec3(p.x, 0f, p.z), r * 0.55f, g * 0.55f, b * 0.55f, 0.65f)
                        written += 2
                        if (node.light?.lightType == LightType.DIRECTIONAL || node.light?.lightType == LightType.SPOT) {
                            val aimDir = extractForwardFromMatrix(wm)
                            putSeg(buf, p, p + aimDir * 1.4f, r, g, b, 1f)
                            written += 2
                        }
                    }
                }
                NodeType.CAMERA -> {
                    val r = if (sel) 0.13f else 0.65f
                    val g = if (sel) 0.83f else 0.72f
                    val b = if (sel) 0.93f else 0.90f
                    // Transform camera frustum corners by worldMatrix so gizmo matches actual rotation!
                    val c1 = Math3D.transformPoint(wm, Vec3(-0.22f, 0.14f, -0.45f))
                    val c2 = Math3D.transformPoint(wm, Vec3(0.22f, 0.14f, -0.45f))
                    val c3 = Math3D.transformPoint(wm, Vec3(0.22f, -0.14f, -0.45f))
                    val c4 = Math3D.transformPoint(wm, Vec3(-0.22f, -0.14f, -0.45f))
                    putSeg(buf, p, c1, r, g, b, 1f); putSeg(buf, p, c2, r, g, b, 1f)
                    putSeg(buf, p, c3, r, g, b, 1f); putSeg(buf, p, c4, r, g, b, 1f)
                    putSeg(buf, c1, c2, r, g, b, 1f); putSeg(buf, c2, c3, r, g, b, 1f)
                    putSeg(buf, c3, c4, r, g, b, 1f); putSeg(buf, c4, c1, r, g, b, 1f)
                    written += 16
                }
                else -> Unit
            }
        }
        if (written > 0) {
            buf.position(0)
            lineSink.drawDynamicLines(buf, written, viewProj, GLES30.GL_LINES, 2.2f)
        }
    }

    /**
     * Draws Pro Studio character rig helpers for the selected character:
     * - Crisp white Ground Root-Ring circle on floor
     * - Sculpted camera-facing Eye Look-At reticle that tracks dragged head gaze
     * - Anti-aliased circular white IK/joint dots across the character skeleton
     */
    fun drawCharacterStudioHandles(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        camPos: Vec3,
        orthographic: Boolean,
        orthoDistance: Float,
        viewportAspect: Float,
        viewProj: FloatArray
    ) {
        val origin = Vec3(worldMatrix[12], worldMatrix[13], worldMatrix[14])
        val ringSegs = 40
        val eyeSegs = 16
        val lineBuf = lineSink.ensureDynamicBuffer((ringSegs * 2 + eyeSegs * 6 + 16) * 7)
        var lineVerts = 0

        // 1. Crisp White Ground Root-Ring scaled consistently with character horizontal scale
        val ringRadius = SceneViewportPicker.computeCharacterRootRingRadius(worldMatrix)
        val ringY = origin.y + 0.025f
        for (i in 0 until ringSegs) {
            val a0 = (i.toDouble() / ringSegs.toDouble()) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / ringSegs.toDouble()) * 2.0 * PI
            val p0 = Vec3(origin.x + (cos(a0) * ringRadius).toFloat(), ringY, origin.z + (sin(a0) * ringRadius).toFloat())
            val p1 = Vec3(origin.x + (cos(a1) * ringRadius).toFloat(), ringY, origin.z + (sin(a1) * ringRadius).toFloat())
            putSeg(lineBuf, p0, p1, 0.96f, 0.97f, 1.0f, 0.94f)
            lineVerts += 2
        }

        // 2. Dynamic Eye Look-At Target Reticle (almond eye outline + iris circle + subtle sightline)
        val headRot = bonePose["head"]
            ?: skeleton.bones.firstOrNull { it.id.contains("head", ignoreCase = true) }?.poseRotation
            ?: Vec3.ZERO
        val eyeTarget = SceneViewportPicker.computeCharacterEyeTarget(
            worldOrigin = origin,
            worldMatrix = worldMatrix,
            headRotDeg = headRot,
            skeleton = skeleton,
            bonePose = bonePose
        )
        val joints = skeleton.computeWorldJointPositions(bonePose)
        val headAnchor = joints["head"]?.let { (lh, lt) ->
            Math3D.transformPoint(worldMatrix, Vec3.lerp(lh, lt, 0.58f))
        } ?: (origin + Vec3(0f, 1.58f, 0.12f))
        putSeg(lineBuf, headAnchor, eyeTarget, 0.85f, 0.94f, 1.0f, 0.36f)
        lineVerts += 2

        // Distance-invariant Eye Look-At reticle billboard matching picker hit sphere size across zoom levels
        val eyeScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = eyeTarget,
            cameraPos = camPos,
            orthographic = orthographic,
            orthoDistance = orthoDistance,
            viewportAspect = viewportAspect
        )
        val toCam = (camPos - eyeTarget).normalized()
        val worldUp = if (abs(toCam.y) > 0.95f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        val eyeRight = worldUp.cross(toCam).normalized()
        val eyeUp = toCam.cross(eyeRight).normalized()
        val eyeW = 0.145f * eyeScale
        val eyeH = 0.085f * eyeScale
        for (i in 0 until eyeSegs) {
            val t0 = i.toFloat() / eyeSegs.toFloat()
            val t1 = (i + 1).toFloat() / eyeSegs.toFloat()
            val x0 = -eyeW + 2f * eyeW * t0
            val x1 = -eyeW + 2f * eyeW * t1
            val arch0 = sin(t0 * PI).toFloat() * eyeH
            val arch1 = sin(t1 * PI).toFloat() * eyeH
            // Upper eyelid arc
            putSeg(lineBuf, eyeTarget + eyeRight * x0 + eyeUp * arch0, eyeTarget + eyeRight * x1 + eyeUp * arch1, 0.96f, 0.98f, 1.0f, 0.98f)
            // Lower eyelid arc
            putSeg(lineBuf, eyeTarget + eyeRight * x0 - eyeUp * arch0, eyeTarget + eyeRight * x1 - eyeUp * arch1, 0.96f, 0.98f, 1.0f, 0.98f)
            lineVerts += 4
        }
        val irisR = 0.044f * eyeScale
        for (i in 0 until eyeSegs) {
            val a0 = (i.toDouble() / eyeSegs.toDouble()) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / eyeSegs.toDouble()) * 2.0 * PI
            val p0 = eyeTarget + eyeRight * (cos(a0).toFloat() * irisR) + eyeUp * (sin(a0).toFloat() * irisR)
            val p1 = eyeTarget + eyeRight * (cos(a1).toFloat() * irisR) + eyeUp * (sin(a1).toFloat() * irisR)
            putSeg(lineBuf, p0, p1, 0.45f, 0.94f, 1.0f, 1.0f)
            lineVerts += 2
        }

        lineBuf.position(0)
        lineSink.drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.6f)

        // 3. Crisp Circular White Joint Dots across skeleton + Eye Pupil center dot
        val ptBuf = lineSink.ensureDynamicBuffer((skeleton.bones.size + 1) * 7)
        var ptCount = 0
        for (bone in skeleton.bones) {
            val (lh, _) = joints[bone.id] ?: continue
            val wh = Math3D.transformPoint(worldMatrix, lh)
            ptBuf.put(wh.x).put(wh.y).put(wh.z).put(0.98f).put(0.99f).put(1.0f).put(0.96f)
            ptCount++
        }
        ptBuf.put(eyeTarget.x).put(eyeTarget.y).put(eyeTarget.z).put(0.96f).put(0.98f).put(1.0f).put(1.0f)
        ptCount++
        ptBuf.position(0)
        lineSink.drawDynamicLines(ptBuf, ptCount, viewProj, GLES30.GL_POINTS, 15.0f)
    }

    /**
     * Draws a glowing white 3D Catmull-Rom motion trajectory spline curve connecting the selected
     * object's position keyframes, plus crisp cyan keyframe waypoint dots along the curve.
     */
    fun drawMotionTrajectoryPath(
        scene: SceneDocument,
        nodeId: String,
        viewProj: FloatArray
    ) {
        val (curvePts, keyPts) = AnimationEvaluator.samplePositionMotionPath(scene, nodeId, samplesPerSegment = 16)
        if (curvePts.size < 2) return

        val segCount = curvePts.size - 1
        val lineBuf = lineSink.ensureDynamicBuffer(segCount * 2 * 7)
        for (i in 0 until segCount) {
            putSeg(lineBuf, curvePts[i], curvePts[i + 1], 0.94f, 0.97f, 1.0f, 0.88f)
        }
        lineBuf.position(0)
        lineSink.drawDynamicLines(lineBuf, segCount * 2, viewProj, GLES30.GL_LINES, 2.8f)

        if (keyPts.isNotEmpty()) {
            val ptBuf = lineSink.ensureDynamicBuffer(keyPts.size * 7)
            for (pt in keyPts) {
                ptBuf.put(pt.x).put(pt.y).put(pt.z).put(0.22f).put(0.76f).put(0.98f).put(1.0f)
            }
            ptBuf.position(0)
            lineSink.drawDynamicLines(ptBuf, keyPts.size, viewProj, GLES30.GL_POINTS, 13.0f)
        }
    }

    /**
     * Draws refined, depth-tested studio-grade interactive 3D Viewport Gizmos:
     * - MOVE: Tapered precision stems + solid Z-buffered 16-sided shaded 3D cone arrowheads + center pivot ring
     * - ROTATE: 3 sleek camera-facing octant double-headed curved arcs + subtle axis ticks + center pivot ring
     * - SCALE: Tapered precision stems + solid Z-buffered shaded 3D mini-cubes + center pivot ring
     */
    fun drawTransformGizmo(
        basis: GizmoBasis,
        camPos: Vec3,
        tool: TransformTool,
        activeAxis: TransformAxis,
        gizmoScale: Float,
        viewProj: FloatArray
    ) {
        val origin = basis.origin
        val xDir = basis.xAxis
        val yDir = basis.yAxis
        val zDir = basis.zAxis

        val len = SceneViewportPicker.GIZMO_AXIS_LENGTH * gizmoScale
        val xBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.X
        val yBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Y
        val zBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Z

        // Vivid studio gizmo palette (standard RGB axis coding)
        val xR = 0.92f; val xG = 0.22f; val xB = 0.24f
        val yR = 0.14f; val yG = 0.86f; val yB = 0.34f
        val zR = 0.18f; val zG = 0.48f; val zB = 0.98f

        val keyLight = Vec3(0.42f, 0.78f, 0.46f).normalized()

        fun shadeTri(a: Vec3, b: Vec3, c: Vec3, cr: Float, cg: Float, cb: Float): Triple<Float, Float, Float> {
            val n = (b - a).cross(c - a).normalized()
            val ndl = (n.dot(keyLight) * 0.5f + 0.5f).coerceIn(0f, 1f)
            val shade = 0.64f + 0.40f * ndl
            return Triple(
                (cr * shade).coerceAtMost(1f),
                (cg * shade).coerceAtMost(1f),
                (cb * shade).coerceAtMost(1f)
            )
        }

        fun putTriFlat(buf: FloatBuffer, a: Vec3, b: Vec3, c: Vec3, r: Float, g: Float, bl: Float, alpha: Float) {
            buf.put(a.x).put(a.y).put(a.z).put(r).put(g).put(bl).put(alpha)
            buf.put(b.x).put(b.y).put(b.z).put(r).put(g).put(bl).put(alpha)
            buf.put(c.x).put(c.y).put(c.z).put(r).put(g).put(bl).put(alpha)
        }

        fun putTriLit(buf: FloatBuffer, a: Vec3, b: Vec3, c: Vec3, cr: Float, cg: Float, cb: Float, alpha: Float = 1f) {
            val (r, g, bl) = shadeTri(a, b, c, cr, cg, cb)
            putTriFlat(buf, a, b, c, r, g, bl, alpha)
        }

        // Layer 1 (Translucent overlay): Center horizontal pivot ring + thin inner stem / axis reference ticks
        run {
            val ringSegs = 32
            val ringRad = 0.28f * gizmoScale
            val lineBuf = lineSink.ensureDynamicBuffer((ringSegs * 2 + 12) * 7)
            var lineVerts = 0
            for (i in 0 until ringSegs) {
                val a0 = (i.toDouble() / ringSegs.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / ringSegs.toDouble()) * 2.0 * PI
                val p0 = origin + xDir * (cos(a0).toFloat() * ringRad) + zDir * (sin(a0).toFloat() * ringRad)
                val p1 = origin + xDir * (cos(a1).toFloat() * ringRad) + zDir * (sin(a1).toFloat() * ringRad)
                putSeg(lineBuf, p0, p1, 0.94f, 0.95f, 0.98f, 0.30f)
                lineVerts += 2
            }
            if (tool == TransformTool.ROTATE) {
                val tickLen = len * 0.72f
                val xb = if (xBright) 0.78f else 0.28f
                val yb = if (yBright) 0.82f else 0.28f
                val zb = if (zBright) 0.78f else 0.28f
                putSeg(lineBuf, origin + xDir * ringRad, origin + xDir * tickLen, xR, xG, xB, xb)
                putSeg(lineBuf, origin + yDir * (0.06f * gizmoScale), origin + yDir * tickLen, yR, yG, yB, yb)
                putSeg(lineBuf, origin + zDir * ringRad, origin + zDir * tickLen, zR, zG, zB, zb)
                lineVerts += 6
            } else {
                // Sleek tapered inner hairline stem from pivot ring edge out into solid cylinder shaft
                val innerEnd = len * 0.50f
                val xb = if (xBright) 0.94f else 0.32f
                val yb = if (yBright) 0.94f else 0.32f
                val zb = if (zBright) 0.94f else 0.32f
                putSeg(lineBuf, origin + xDir * ringRad, origin + xDir * innerEnd, xR, xG, xB, xb)
                putSeg(lineBuf, origin + yDir * (0.12f * gizmoScale), origin + yDir * innerEnd, yR, yG, yB, yb)
                putSeg(lineBuf, origin + zDir * ringRad, origin + zDir * innerEnd, zR, zG, zB, zb)
                lineVerts += 6
            }
            lineBuf.position(0)
            lineSink.drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.2f)
        }

        // Layer 2 (True hardware Z-buffered 3D Gizmo Pass):
        // Clearing ONLY the depth buffer keeps the gizmo always cleanly above the scene mesh while
        // giving every 3D cone, shaft, cube, and curved arc 100% solid self-occlusion (zero inside-out glitches!).
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        if (tool == TransformTool.ROTATE) {
            val segs = 20
            val rad = len * SceneViewportPicker.ROTATE_ARC_RADIUS_RATIO
            val ribbonHalfW = 0.015f * gizmoScale
            val (sx, sy, sz) = SceneViewportPicker.computeCameraOctantSigns(origin, camPos, basis)
            val triBuf = lineSink.ensureDynamicBuffer((segs * 3 * 6 + 36) * 7)
            var triVerts = 0

            val startRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_START_DEG.toDouble())
            val endRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_END_DEG.toDouble())

            fun addCameraFacingRotateArc(
                uBase: Vec3,
                vBase: Vec3,
                signU: Float,
                signV: Float,
                r: Float,
                g: Float,
                b: Float,
                bright: Boolean
            ) {
                val u = uBase * signU
                val v = vBase * signV
                val boost = if (bright) 1.0f else 0.34f
                val cr = r * boost; val cg = g * boost; val cb = b * boost
                val activeW = if (bright && activeAxis != TransformAxis.ALL) ribbonHalfW * 1.25f else ribbonHalfW
                val innerR = rad - activeW
                val outerR = rad + activeW

                // Taper the arc ends cleanly into the double arrowheads
                val bodyStart = startRad + 0.10
                val bodyEnd = endRad - 0.10
                for (i in 0 until segs) {
                    val a0 = bodyStart + (bodyEnd - bodyStart) * (i.toDouble() / segs.toDouble())
                    val a1 = bodyStart + (bodyEnd - bodyStart) * ((i + 1).toDouble() / segs.toDouble())
                    val d0 = u * cos(a0).toFloat() + v * sin(a0).toFloat()
                    val d1 = u * cos(a1).toFloat() + v * sin(a1).toFloat()
                    val p0In = origin + d0 * innerR
                    val p0Out = origin + d0 * outerR
                    val p1In = origin + d1 * innerR
                    val p1Out = origin + d1 * outerR
                    putTriFlat(triBuf, p0In, p0Out, p1Out, cr, cg, cb, 1f)
                    putTriFlat(triBuf, p0In, p1Out, p1In, cr, cg, cb, 1f)
                    triVerts += 6
                }

                // Crisp double arrowheads pointing tangentially outward at BOTH ends of the curved arc
                val tipLen = 0.105f * gizmoScale
                val wingW = 0.050f * gizmoScale
                fun addArcArrow(angRad: Double, tangentSign: Float) {
                    val c = cos(angRad).toFloat()
                    val s = sin(angRad).toFloat()
                    val radial = u * c + v * s
                    val tangent = (u * (-s) + v * c) * tangentSign
                    val base = origin + radial * rad
                    val tip = base + tangent * tipLen
                    val w1 = base + radial * wingW
                    val w2 = base - radial * wingW
                    putTriFlat(triBuf, tip, w1, w2, cr, cg, cb, 1f)
                    triVerts += 3
                }
                addArcArrow(bodyStart, -1f)
                addArcArrow(bodyEnd, 1f)
            }

            addCameraFacingRotateArc(yDir, zDir, sy, sz, xR, xG, xB, xBright) // X Red (rotates with character!)
            addCameraFacingRotateArc(xDir, zDir, sx, sz, yR, yG, yB, yBright) // Y Green (rotates with character!)
            addCameraFacingRotateArc(xDir, yDir, sx, sy, zR, zG, zB, zBright) // Z Blue (rotates with character!)

            triBuf.position(0)
            lineSink.drawDynamicLines(triBuf, triVerts, viewProj, GLES30.GL_TRIANGLES, 1.0f)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            return
        }

        // Solid Z-Buffered 3D Precision Shafts + Shaded 16-Sided Cone Arrowheads (MOVE) or Mini-Cubes (SCALE)
        val triBuf = lineSink.ensureDynamicBuffer(960 * 7)
        var triVerts = 0
        val shaftStart = len * 0.48f
        val shaftEnd = if (tool == TransformTool.SCALE) len * 0.80f else len * 0.72f
        val shaftRad = 0.015f * gizmoScale

        fun addSolidShaft(dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val pStart = origin + dir * shaftStart
            val pEnd = origin + dir * shaftEnd
            val sides = 10
            for (i in 0 until sides) {
                val a0 = (i.toDouble() / sides.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / sides.toDouble()) * 2.0 * PI
                val off0 = sideA * (cos(a0).toFloat() * shaftRad) + sideB * (sin(a0).toFloat() * shaftRad)
                val off1 = sideA * (cos(a1).toFloat() * shaftRad) + sideB * (sin(a1).toFloat() * shaftRad)
                putTriLit(triBuf, pStart + off0, pEnd + off1, pEnd + off0, cr, cg, cb)
                putTriLit(triBuf, pStart + off0, pStart + off1, pEnd + off1, cr, cg, cb)
                triVerts += 6
            }
        }

        fun addSolidCone(dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val tip = origin + dir * (len * 0.96f)
            val baseCenter = origin + dir * (len * 0.70f)
            val rad = 0.062f * gizmoScale
            val sides = 16
            for (i in 0 until sides) {
                val a0 = (i.toDouble() / sides.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / sides.toDouble()) * 2.0 * PI
                val p0 = baseCenter + sideA * (cos(a0).toFloat() * rad) + sideB * (sin(a0).toFloat() * rad)
                val p1 = baseCenter + sideA * (cos(a1).toFloat() * rad) + sideB * (sin(a1).toFloat() * rad)
                putTriLit(triBuf, tip, p0, p1, cr, cg, cb)
                putTriFlat(triBuf, baseCenter, p1, p0, cr * 0.64f, cg * 0.64f, cb * 0.64f, 1f)
                triVerts += 6
            }
        }

        fun addSolidCube(center: Vec3, dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val s = 0.050f * gizmoScale
            val f1 = center + dir * s + sideA * s + sideB * s
            val f2 = center + dir * s - sideA * s + sideB * s
            val f3 = center + dir * s - sideA * s - sideB * s
            val f4 = center + dir * s + sideA * s - sideB * s
            val b1 = center - dir * s + sideA * s + sideB * s
            val b2 = center - dir * s - sideA * s + sideB * s
            val b3 = center - dir * s - sideA * s - sideB * s
            val b4 = center - dir * s + sideA * s - sideB * s
            fun quad(p1: Vec3, p2: Vec3, p3: Vec3, p4: Vec3) {
                putTriLit(triBuf, p1, p2, p3, cr, cg, cb)
                putTriLit(triBuf, p1, p3, p4, cr, cg, cb)
                triVerts += 6
            }
            quad(f1, f2, f3, f4)
            quad(b2, b1, b4, b3)
            quad(f1, b1, b2, f2)
            quad(f3, b3, b4, f4)
            quad(f1, f4, b4, b1)
            quad(f2, b2, b3, f3)
        }

        // Right-handed axis triplets so outward normals match shading cleanly on all 3 axes
        addSolidShaft(xDir, yDir, zDir, xR, xG, xB, xBright)
        addSolidShaft(yDir, zDir, xDir, yR, yG, yB, yBright)
        addSolidShaft(zDir, xDir, yDir, zR, zG, zB, zBright)

        if (tool == TransformTool.SCALE) {
            val tipCenter = len * 0.84f
            addSolidCube(origin + xDir * tipCenter, xDir, yDir, zDir, xR, xG, xB, xBright)
            addSolidCube(origin + yDir * tipCenter, yDir, zDir, xDir, yR, yG, yB, yBright)
            addSolidCube(origin + zDir * tipCenter, zDir, xDir, yDir, zR, zG, zB, zBright)
        } else {
            addSolidCone(xDir, yDir, zDir, xR, xG, xB, xBright)
            addSolidCone(yDir, zDir, xDir, yR, yG, yB, yBright)
            addSolidCone(zDir, xDir, yDir, zR, zG, zB, zBright)
        }
        triBuf.position(0)
        lineSink.drawDynamicLines(triBuf, triVerts, viewProj, GLES30.GL_TRIANGLES, 1.0f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
    }

    /**
     * Draws lightweight cyan/teal wireframe Skeleton Capsule Body Colliders in the live viewport.
     * Strictly skipped during video export (`forExport == true`) by [GlSceneRenderer].
     */
    fun drawBodyCollidersOverlay(
        capsules: List<WorldBodyCapsule>,
        viewProj: FloatArray
    ) {
        if (capsules.isEmpty()) return
        val ringSegs = 12
        val arcSegs = 6
        // Per capsule: 2 end rings (2 * ringSegs segs) + 4 longitudinal ribs + 4 half-arcs (4 * arcSegs segs)
        val segsPerCapsule = ringSegs * 2 + 4 + arcSegs * 4
        val buf = lineSink.ensureDynamicBuffer(capsules.size * segsPerCapsule * 2 * 7)
        var verts = 0

        val r = 0.14f
        val g = 0.88f
        val b = 0.78f
        val a = 0.82f

        for (cap in capsules) {
            val axisRaw = cap.p1 - cap.p0
            val len = axisRaw.length()
            val axis = if (len > 1e-4f) axisRaw * (1f / len) else Vec3(0f, 1f, 0f)
            val ref = if (abs(axis.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
            val u = axis.cross(ref).normalized()
            val v = axis.cross(u).normalized()
            val rad = cap.radius.coerceAtLeast(0.015f)

            // End rings around p0 and p1
            for (s in 0 until ringSegs) {
                val a0 = (s.toFloat() / ringSegs) * (2f * PI.toFloat())
                val a1 = ((s + 1).toFloat() / ringSegs) * (2f * PI.toFloat())
                val d0 = u * (cos(a0) * rad) + v * (sin(a0) * rad)
                val d1 = u * (cos(a1) * rad) + v * (sin(a1) * rad)
                putSeg(buf, cap.p0 + d0, cap.p0 + d1, r, g, b, a)
                putSeg(buf, cap.p1 + d0, cap.p1 + d1, r, g, b, a)
                verts += 4
            }
            // 4 longitudinal ribs connecting p0 ring to p1 ring
            val dirs = arrayOf(u, u * -1f, v, v * -1f)
            for (d in dirs) {
                val off = d * rad
                putSeg(buf, cap.p0 + off, cap.p1 + off, r, g, b, a)
                verts += 2
            }
            // Hemispherical end-cap meridian arcs (2 orthogonal planes per end)
            val planes = arrayOf(u, v)
            for (plane in planes) {
                for (s in 0 until arcSegs) {
                    val t0 = (s.toFloat() / arcSegs) * PI.toFloat()
                    val t1 = ((s + 1).toFloat() / arcSegs) * PI.toFloat()
                    // Cap at p1 (+axis)
                    val q0 = cap.p1 + plane * (cos(t0) * rad) + axis * (sin(t0) * rad)
                    val q1 = cap.p1 + plane * (cos(t1) * rad) + axis * (sin(t1) * rad)
                    putSeg(buf, q0, q1, r, g, b, a * 0.85f)
                    // Cap at p0 (-axis)
                    val k0 = cap.p0 + plane * (cos(t0) * rad) - axis * (sin(t0) * rad)
                    val k1 = cap.p0 + plane * (cos(t1) * rad) - axis * (sin(t1) * rad)
                    putSeg(buf, k0, k1, r, g, b, a * 0.85f)
                    verts += 4
                }
            }
        }
        if (verts > 0) {
            buf.position(0)
            lineSink.drawDynamicLines(buf, verts, viewProj, GLES30.GL_LINES, 2.0f)
        }
    }

    /**
     * Draws a crisp translucent cyan Proportional Editing Falloff Radius Circle facing the camera
     * around the active Edit Mode pivot. Strictly skipped during video export (`forExport == true`).
     */
    fun drawProportionalFalloffCircle(
        centerWorld: Vec3,
        radius: Float,
        camPos: Vec3,
        viewProj: FloatArray
    ) {
        val safeR = radius.coerceIn(0.02f, 8.0f)
        val segs = 48
        val toCam = (camPos - centerWorld).normalized()
        val worldUp = if (abs(toCam.y) > 0.94f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        val right = worldUp.cross(toCam).normalized()
        val up = toCam.cross(right).normalized()

        val buf = lineSink.ensureDynamicBuffer((segs * 2 + 8) * 7)
        var verts = 0
        for (i in 0 until segs) {
            val a0 = (i.toDouble() / segs.toDouble()) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / segs.toDouble()) * 2.0 * PI
            val p0 = centerWorld + right * (cos(a0).toFloat() * safeR) + up * (sin(a0).toFloat() * safeR)
            val p1 = centerWorld + right * (cos(a1).toFloat() * safeR) + up * (sin(a1).toFloat() * safeR)
            putSeg(buf, p0, p1, 0.22f, 0.85f, 0.98f, 0.72f)
            verts += 2
        }
        // Subtle dashed inner half-radius reference cross
        val innerR = safeR * 0.5f
        putSeg(buf, centerWorld - right * innerR, centerWorld + right * innerR, 0.22f, 0.85f, 0.98f, 0.24f)
        putSeg(buf, centerWorld - up * innerR, centerWorld + up * innerR, 0.22f, 0.85f, 0.98f, 0.24f)
        verts += 4
        buf.position(0)
        lineSink.drawDynamicLines(buf, verts, viewProj, GLES30.GL_LINES, 2.2f)
    }

    private fun extractForwardFromMatrix(m: FloatArray): Vec3 {
        val fx = -m[8]
        val fy = -m[9]
        val fz = -m[10]
        val lenSq = fx * fx + fy * fy + fz * fz
        return if (lenSq > 1e-6f) Vec3(fx, fy, fz).normalized() else Vec3(0f, 0f, -1f)
    }

    private fun putSeg(buf: FloatBuffer, a: Vec3, b: Vec3, r: Float, g: Float, bl: Float, al: Float) {
        buf.put(a.x).put(a.y).put(a.z).put(r).put(g).put(bl).put(al)
        buf.put(b.x).put(b.y).put(b.z).put(r).put(g).put(bl).put(al)
    }
}
