package com.example.engine.filament

import android.util.Log
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.animation.IkSolver
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoBasis
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.LightType
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reusable zero-allocation vertex batch buffer for native Filament line & triangle overlays.
 * Updated strictly in-place via `reset()` and uploaded to pre-allocated GPU VertexBuffers.
 */
class OverlayVertexBatch(
    initialMaxVertices: Int = 8192
) {
    var maxVertices: Int = initialMaxVertices.coerceAtLeast(64)
        private set
    var positions: FloatArray = FloatArray(maxVertices * 3)
        private set
    var colorsRgba: ByteArray = ByteArray(maxVertices * 4)
        private set
    var vertexCount: Int = 0
        private set

    fun reset() {
        vertexCount = 0
    }

    private fun ensureCapacity(additionalVertices: Int) {
        val needed = vertexCount + additionalVertices
        if (needed <= maxVertices) return
        var nextCap = maxVertices
        while (nextCap < needed) nextCap *= 2
        positions = positions.copyOf(nextCap * 3)
        colorsRgba = colorsRgba.copyOf(nextCap * 4)
        maxVertices = nextCap
    }

    fun addVertex(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float = 1f) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        ensureCapacity(1)
        val vi = vertexCount
        val pi = vi * 3
        positions[pi] = x
        positions[pi + 1] = y
        positions[pi + 2] = z
        val ci = vi * 4
        colorsRgba[ci] = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
        colorsRgba[ci + 1] = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
        colorsRgba[ci + 2] = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
        colorsRgba[ci + 3] = (a.coerceIn(0f, 1f) * 255f).toInt().toByte()
        vertexCount++
    }

    fun addSegment(a: Vec3, b: Vec3, r: Float, g: Float, bl: Float, al: Float = 1f) {
        ensureCapacity(2)
        addVertex(a.x, a.y, a.z, r, g, bl, al)
        addVertex(b.x, b.y, b.z, r, g, bl, al)
    }

    fun addTriangle(a: Vec3, b: Vec3, c: Vec3, r: Float, g: Float, bl: Float, al: Float = 1f) {
        ensureCapacity(3)
        addVertex(a.x, a.y, a.z, r, g, bl, al)
        addVertex(b.x, b.y, b.z, r, g, bl, al)
        addVertex(c.x, c.y, c.z, r, g, bl, al)
    }
}

/**
 * 100% Native Google Filament 1.82.0 Editor Overlay Renderer.
 *
 * Renders all editor visuals on `LAYER_OVERLAY` (hidden automatically inside Camera PiP):
 * - Anti-aliased Infinite Floor Grid (`fwidth()` derivative shader snapped to camera XZ)
 * - 3D Transform Gizmos (Translate arrows/cones, Rotate camera-facing arcs, Scale cubes)
 * - X-Ray Skeleton Bone Octahedra, IK Handles, Light/Camera Helpers, Motion Trajectory Paths
 * - Body Colliders & Proportional Falloff Circle
 * - Edit Mode Wireframe & Depth-tested edges
 * - Inverted-hull Selection Outline (`CullingMode.FRONT` normal-extruded vertex shader)
 * - Animation Onion-Skin Ghost Frames (cool cyan prev / warm amber next)
 * - 3D Sculpt Brush Ring oriented to hit normal
 */
class FilamentOverlayRenderer {

    companion object {
        private const val TAG = "FilamentOverlay"
        private const val GRID_HALF_EXTENT = 72f
        private const val GRID_SNAP_STEP = 5f
        private const val INITIAL_LINE_POOL_VERTS = 16_384
        private const val INITIAL_TRI_POOL_VERTS = 4_096
        const val MAX_GLOBAL_WIREFRAME_VERTS = 120_000

        fun shouldRenderGlobalWireframe(shadingMode: com.example.engine.model.ShadingMode): Boolean =
            shadingMode == com.example.engine.model.ShadingMode.WIREFRAME

        fun resolveWireframeColor(isSelected: Boolean, isCharacter: Boolean = false): FloatArray =
            when {
                isSelected -> floatArrayOf(0.16f, 0.88f, 0.98f, 0.95f)
                isCharacter -> floatArrayOf(0.82f, 0.89f, 0.96f, 0.82f)
                else -> floatArrayOf(0.76f, 0.84f, 0.92f, 0.72f)
            }

        /**
         * Returns `true` when trajectory segment at normalized progress [segmentT] (`0..1`)
         * lies at or before [currentFrameNorm] (`0..1`) (cool cyan past vs warm amber future).
         */
        fun classifyMotionPathSegment(segmentT: Float, currentFrameNorm: Float): Boolean =
            segmentT <= currentFrameNorm.coerceIn(0f, 1f)

        /**
         * Pure, unit-testable grid snapping so the infinite floor quad glides under the camera
         * without floating-point precision jitter or texture crawl.
         */
        fun computeGridCenterXZ(cameraTarget: Vec3, snapStep: Float = GRID_SNAP_STEP): Vec3 {
            val step = snapStep.coerceAtLeast(1f)
            val sx = floor(cameraTarget.x / step) * step
            val sz = floor(cameraTarget.z / step) * step
            return Vec3(sx, 0f, sz)
        }

        /**
         * Creates an immutable, right-sized direct float3 position [ByteBuffer] snapshot for one
         * Filament overlay upload so Filament's async backend thread never reads a buffer being
         * overwritten by the next frame.
         */
        internal fun createImmutablePositionBuffer(positions: FloatArray, drawVerts: Int): ByteBuffer {
            val floatCount = drawVerts.coerceAtLeast(0) * 3
            val byteLen = floatCount * 4
            val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
            if (floatCount > 0) {
                val copyCount = minOf(positions.size, floatCount)
                val fb = buf.asFloatBuffer()
                if (copyCount > 0) fb.put(positions, 0, copyCount)
                for (i in copyCount until floatCount) fb.put(0f)
            }
            buf.position(0)
            buf.limit(byteLen)
            return buf
        }

        /**
         * Creates an immutable, right-sized direct RGBA byte4 color [ByteBuffer] snapshot for one
         * Filament overlay upload.
         */
        internal fun createImmutableColorBuffer(colorsRgba: ByteArray, drawVerts: Int): ByteBuffer {
            val byteLen = drawVerts.coerceAtLeast(0) * 4
            val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
            if (byteLen > 0) {
                val copyCount = minOf(colorsRgba.size, byteLen)
                if (copyCount > 0) buf.put(colorsRgba, 0, copyCount)
                for (i in copyCount until byteLen) buf.put(0xFF.toByte())
            }
            buf.position(0)
            buf.limit(byteLen)
            return buf
        }

        /**
         * Pure, unit-testable onion-skin frame offset calculator returning `(frame, isPrev)` pairs.
         */
        fun computeOnionSkinFrameOffsets(
            currentFrame: Float,
            totalFrames: Int,
            prevFrames: Int,
            nextFrames: Int,
            frameStep: Int
        ): List<Pair<Float, Boolean>> {
            val step = frameStep.coerceAtLeast(1).toFloat()
            val maxFrame = totalFrames.coerceAtLeast(1).toFloat()
            val out = ArrayList<Pair<Float, Boolean>>(prevFrames + nextFrames)
            for (i in prevFrames.coerceIn(0, 6) downTo 1) {
                val f = currentFrame - i * step
                if (f >= 0f) out.add(f to true)
            }
            for (i in 1..nextFrames.coerceIn(0, 6)) {
                val f = currentFrame + i * step
                if (f <= maxFrame) out.add(f to false)
            }
            return out
        }

        /**
         * Pure, unit-testable 3D Transform Gizmo geometry generator (Translate / Rotate / Scale)
         * with crisp studio colors, shapes, and active-axis highlighting.
         */
        fun appendTransformGizmo(
            triBatch: OverlayVertexBatch,
            lineBatch: OverlayVertexBatch,
            basis: GizmoBasis,
            tool: TransformTool,
            gizmoScale: Float,
            camPos: Vec3,
            activeDragAxis: GizmoAxisHit = GizmoAxisHit.NONE
        ) {
            if (tool == TransformTool.SELECT) return
            val origin = basis.origin
            val len = (SceneViewportPicker.GIZMO_AXIS_LENGTH * gizmoScale).coerceAtLeast(0.12f)
            val isDraggingAny = activeDragAxis == GizmoAxisHit.X ||
                activeDragAxis == GizmoAxisHit.Y ||
                activeDragAxis == GizmoAxisHit.Z
            val xActive = activeDragAxis == GizmoAxisHit.X
            val yActive = activeDragAxis == GizmoAxisHit.Y
            val zActive = activeDragAxis == GizmoAxisHit.Z

            fun axisColor(baseR: Float, baseG: Float, baseB: Float, active: Boolean): Triple<Float, Float, Float> =
                if (active) Triple(1.00f, 0.86f, 0.18f) else Triple(baseR, baseG, baseB)

            fun axisAlpha(active: Boolean): Float = when {
                active -> 1.0f
                isDraggingAny -> 0.42f
                else -> 0.96f
            }

            val (xr, xg, xb) = axisColor(0.98f, 0.22f, 0.28f, xActive)
            val (yr, yg, yb) = axisColor(0.18f, 0.90f, 0.42f, yActive)
            val (zr, zg, zb) = axisColor(0.20f, 0.54f, 1.00f, zActive)

            when (tool) {
                TransformTool.ROTATE -> {
                    val rad = len * SceneViewportPicker.ROTATE_ARC_RADIUS_RATIO
                    val (sx, sy, sz) = SceneViewportPicker.computeCameraOctantSigns(origin, camPos, basis)
                    val startRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_START_DEG.toDouble())
                    val endRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_END_DEG.toDouble())
                    val segs = 28
                    fun addArc(u: Vec3, v: Vec3, r: Float, g: Float, b: Float, active: Boolean) {
                        val a = axisAlpha(active)
                        val ribbonWidth = if (active) len * 0.028f else len * 0.018f
                        val arrowLen = len * 0.12f
                        val arrowRad = if (active) len * 0.042f * 1.18f else len * 0.042f
                        val normal = u.cross(v).normalized()
                        addTubeArc(
                            triBatch = triBatch,
                            lineBatch = lineBatch,
                            origin = origin,
                            u = u,
                            v = v,
                            arcNormal = normal,
                            radius = rad,
                            startRad = startRad,
                            endRad = endRad,
                            segments = segs,
                            width = ribbonWidth,
                            r = r, g = g, b = b, a = a
                        )
                        // Tangent 3D conical arrowheads at both arc ends
                        val pStart = origin + u * (cos(startRad).toFloat() * rad) + v * (sin(startRad).toFloat() * rad)
                        val tStart = (u * (-sin(startRad).toFloat()) + v * cos(startRad).toFloat()).normalized()
                        val nStart = (u * cos(startRad).toFloat() + v * sin(startRad).toFloat()).normalized()
                        addConeHead(triBatch, pStart, tStart * -1f, nStart, normal, arrowLen, arrowRad, r, g, b, a, segs = 10)

                        val pEnd = origin + u * (cos(endRad).toFloat() * rad) + v * (sin(endRad).toFloat() * rad)
                        val tEnd = (u * (-sin(endRad).toFloat()) + v * cos(endRad).toFloat()).normalized()
                        val nEnd = (u * cos(endRad).toFloat() + v * sin(endRad).toFloat()).normalized()
                        addConeHead(triBatch, pEnd, tEnd, nEnd, normal, arrowLen, arrowRad, r, g, b, a, segs = 10)
                    }
                    addArc(basis.yAxis * sy, basis.zAxis * sz, xr, xg, xb, xActive)
                    addArc(basis.zAxis * sz, basis.xAxis * sx, yr, yg, yb, yActive)
                    addArc(basis.xAxis * sx, basis.yAxis * sy, zr, zg, zb, zActive)
                }
                TransformTool.MOVE -> {
                    val shaftOffset = 0.0f
                    val coneLen = len * 0.24f
                    val coneRad = len * 0.056f
                    val shaftEnd = len - coneLen
                    val shaftLen = (shaftEnd - shaftOffset).coerceAtLeast(len * 0.1f)
                    fun addArrow(dir: Vec3, sA: Vec3, sB: Vec3, r: Float, g: Float, b: Float, active: Boolean) {
                        val a = axisAlpha(active)
                        val shaftRad = if (active) len * 0.022f else len * 0.015f
                        val tipRad = if (active) coneRad * 1.22f else coneRad
                        addCylinderShaft(triBatch, origin + dir * shaftOffset, dir, sA, sB, shaftLen, shaftRad, r, g, b, a, segs = 10)
                        addConeHead(triBatch, origin + dir * shaftEnd, dir, sA, sB, coneLen, tipRad, r, g, b, a, segs = 14)
                        lineBatch.addSegment(origin + dir * shaftOffset, origin + dir * len, r, g, b, a)
                    }
                    addArrow(basis.xAxis, basis.yAxis, basis.zAxis, xr, xg, xb, xActive)
                    addArrow(basis.yAxis, basis.zAxis, basis.xAxis, yr, yg, yb, yActive)
                    addArrow(basis.zAxis, basis.xAxis, basis.yAxis, zr, zg, zb, zActive)
                }
                TransformTool.SCALE -> {
                    val shaftOffset = 0.0f
                    val cubeHalf = len * 0.054f
                    fun addScaleHandle(dir: Vec3, sA: Vec3, sB: Vec3, r: Float, g: Float, b: Float, active: Boolean) {
                        val a = axisAlpha(active)
                        val shaftRad = if (active) len * 0.022f else len * 0.015f
                        val tipHalf = if (active) cubeHalf * 1.22f else cubeHalf
                        val shaftEnd = len - tipHalf * 0.85f
                        val shaftLen = (shaftEnd - shaftOffset).coerceAtLeast(len * 0.1f)
                        addCylinderShaft(triBatch, origin + dir * shaftOffset, dir, sA, sB, shaftLen, shaftRad, r, g, b, a, segs = 10)
                        addCube(triBatch, origin + dir * len, dir, sA, sB, tipHalf, r, g, b, a)
                        lineBatch.addSegment(origin + dir * shaftOffset, origin + dir * len, r, g, b, a)
                    }
                    addScaleHandle(basis.xAxis, basis.yAxis, basis.zAxis, xr, xg, xb, xActive)
                    addScaleHandle(basis.yAxis, basis.zAxis, basis.xAxis, yr, yg, yb, yActive)
                    addScaleHandle(basis.zAxis, basis.xAxis, basis.yAxis, zr, zg, zb, zActive)
                }
            }
        }

        private fun addCylinderShaft(
            triBatch: OverlayVertexBatch,
            start: Vec3,
            dir: Vec3,
            sA: Vec3,
            sB: Vec3,
            length: Float,
            radius: Float,
            r: Float, g: Float, b: Float, a: Float,
            segs: Int = 10
        ) {
            val end = start + dir * length
            for (i in 0 until segs) {
                val a0 = (2.0 * PI * i / segs).toFloat()
                val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
                val c0 = cos(a0); val sn0 = sin(a0)
                val c1 = cos(a1); val sn1 = sin(a1)
                val r0 = sA * (c0 * radius) + sB * (sn0 * radius)
                val r1 = sA * (c1 * radius) + sB * (sn1 * radius)
                val p0 = start + r0
                val p1 = start + r1
                val p2 = end + r1
                val p3 = end + r0
                val shade = 0.72f + 0.28f * maxOf(0f, c0 * 0.7f + sn0 * 0.7f)
                triBatch.addTriangle(p0, p1, p2, r * shade, g * shade, b * shade, a)
                triBatch.addTriangle(p0, p2, p3, r * shade, g * shade, b * shade, a)
            }
        }

        private fun addTubeArc(
            triBatch: OverlayVertexBatch,
            lineBatch: OverlayVertexBatch,
            origin: Vec3,
            u: Vec3,
            v: Vec3,
            arcNormal: Vec3,
            radius: Float,
            startRad: Double,
            endRad: Double,
            segments: Int,
            width: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val hw = width * 0.5f
            val nOff = arcNormal * hw
            var prevCenter = origin + u * (cos(startRad).toFloat() * radius) + v * (sin(startRad).toFloat() * radius)
            var prevRadial = (u * cos(startRad).toFloat() + v * sin(startRad).toFloat()).normalized() * hw
            for (i in 1..segments) {
                val t = startRad + (endRad - startRad) * (i.toDouble() / segments.toDouble())
                val ct = cos(t).toFloat()
                val st = sin(t).toFloat()
                val curCenter = origin + u * (ct * radius) + v * (st * radius)
                val curRadial = (u * ct + v * st).normalized() * hw

                // Radial ribbon fin (visible head-on from arc axis)
                val r0 = prevCenter - prevRadial
                val r1 = prevCenter + prevRadial
                val r2 = curCenter + curRadial
                val r3 = curCenter - curRadial
                triBatch.addTriangle(r0, r1, r2, r, g, b, a)
                triBatch.addTriangle(r0, r2, r3, r, g, b, a)

                // Normal ribbon fin (visible edge-on when orbiting plane)
                val n0 = prevCenter - nOff
                val n1 = prevCenter + nOff
                val n2 = curCenter + nOff
                val n3 = curCenter - nOff
                triBatch.addTriangle(n0, n1, n2, r * 0.88f, g * 0.88f, b * 0.88f, a)
                triBatch.addTriangle(n0, n2, n3, r * 0.88f, g * 0.88f, b * 0.88f, a)

                lineBatch.addSegment(prevCenter, curCenter, r, g, b, a)
                prevCenter = curCenter
                prevRadial = curRadial
            }
        }

        private fun addConeHead(
            triBatch: OverlayVertexBatch,
            base: Vec3,
            dir: Vec3,
            sA: Vec3,
            sB: Vec3,
            height: Float,
            radius: Float,
            r: Float, g: Float, b: Float, a: Float,
            segs: Int = 14
        ) {
            val tip = base + dir * height
            for (i in 0 until segs) {
                val a0 = (2.0 * PI * i / segs).toFloat()
                val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
                val p0 = base + sA * (cos(a0) * radius) + sB * (sin(a0) * radius)
                val p1 = base + sA * (cos(a1) * radius) + sB * (sin(a1) * radius)
                val shade = 0.68f + 0.32f * maxOf(0f, cos(a0) * 0.72f + sin(a0) * 0.69f)
                triBatch.addTriangle(p0, p1, tip, r * shade, g * shade, b * shade, a)
                triBatch.addTriangle(base, p1, p0, r * 0.56f, g * 0.56f, b * 0.56f, a)
            }
        }

        private fun addCube(
            triBatch: OverlayVertexBatch,
            center: Vec3,
            dir: Vec3,
            sA: Vec3,
            sB: Vec3,
            half: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val dx = dir * half; val dy = sA * half; val dz = sB * half
            val c000 = center - dx - dy - dz
            val c001 = center - dx - dy + dz
            val c010 = center - dx + dy - dz
            val c011 = center - dx + dy + dz
            val c100 = center + dx - dy - dz
            val c101 = center + dx - dy + dz
            val c110 = center + dx + dy - dz
            val c111 = center + dx + dy + dz
            fun quad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, shade: Float) {
                triBatch.addTriangle(p0, p1, p2, r * shade, g * shade, b * shade, a)
                triBatch.addTriangle(p0, p2, p3, r * shade, g * shade, b * shade, a)
            }
            quad(c100, c110, c111, c101, 1.0f)
            quad(c000, c001, c011, c010, 0.68f)
            quad(c010, c011, c111, c110, 0.92f)
            quad(c000, c100, c101, c001, 0.60f)
            quad(c001, c101, c111, c011, 0.85f)
            quad(c000, c010, c110, c100, 0.74f)
        }

        /**
         * Pure, unit-testable octahedral bone overlay builder (`LAYER_OVERLAY`, X-Ray).
         */
        fun appendSkeletonOctahedra(
            lineBatch: OverlayVertexBatch,
            skeleton: SkeletonData,
            worldMatrix: FloatArray,
            bonePose: Map<String, Vec3>,
            selectedBoneId: String?,
            isNodeSelected: Boolean,
            colorCodedPins: Boolean = false
        ) {
            if (skeleton.bones.isEmpty()) return
            val joints = skeleton.computeWorldJointPositions(bonePose)
            for (bone in skeleton.bones) {
                val (lh, lt) = joints[bone.id] ?: continue
                val h = Math3D.transformPoint(worldMatrix, lh)
                val t = Math3D.transformPoint(worldMatrix, lt)
                val isSel = bone.id == selectedBoneId
                val (r, g, b) = if (colorCodedPins) {
                    if (isSel) Triple(1.0f, 1.0f, 1.0f)
                    else when (GuidedRigAndWeightPaintEngine.classifyJointSide(bone.id, bone.name)) {
                        GuidedRigAndWeightPaintEngine.JointSide.CENTER -> Triple(0.98f, 0.76f, 0.14f)
                        GuidedRigAndWeightPaintEngine.JointSide.RIGHT -> Triple(0.20f, 0.88f, 0.45f)
                        GuidedRigAndWeightPaintEngine.JointSide.LEFT -> Triple(0.13f, 0.83f, 0.96f)
                    }
                } else {
                    if (isSel) Triple(0.13f, 0.83f, 0.93f)
                    else if (isNodeSelected) Triple(0.96f, 0.62f, 0.04f)
                    else Triple(0.60f, 0.65f, 0.80f)
                }

                val delta = t - h
                val len = delta.length().coerceAtLeast(0.03f)
                val dir = delta * (1f / len)
                val upRef = if (abs(dir.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
                val sideX = dir.cross(upRef).normalized() * (0.042f * (len / 0.4f).coerceIn(0.45f, 1.4f))
                val sideZ = dir.cross(sideX).normalized() * (0.042f * (len / 0.4f).coerceIn(0.45f, 1.4f))
                val mid = Vec3.lerp(h, t, 0.25f)
                val p0 = mid + sideX
                val p1 = mid + sideZ
                val p2 = mid - sideX
                val p3 = mid - sideZ

                lineBatch.addSegment(h, p0, r, g, b, 1f); lineBatch.addSegment(p0, t, r, g, b, 1f)
                lineBatch.addSegment(h, p1, r, g, b, 1f); lineBatch.addSegment(p1, t, r, g, b, 1f)
                lineBatch.addSegment(h, p2, r, g, b, 1f); lineBatch.addSegment(p2, t, r, g, b, 1f)
                lineBatch.addSegment(h, p3, r, g, b, 1f); lineBatch.addSegment(p3, t, r, g, b, 1f)
                lineBatch.addSegment(p0, p1, r, g, b, 1f); lineBatch.addSegment(p1, p2, r, g, b, 1f)
                lineBatch.addSegment(p2, p3, r, g, b, 1f); lineBatch.addSegment(p3, p0, r, g, b, 1f)
            }
        }

        fun appendIkHandles(
            lineBatch: OverlayVertexBatch,
            skeleton: SkeletonData,
            worldMatrix: FloatArray,
            bonePose: Map<String, Vec3>,
            selectedLimb: IkLimb?
        ) {
            val handles = IkSolver.computeIkHandleWorldPositions(skeleton, worldMatrix, bonePose)
            for ((limb, center) in handles) {
                val isSel = limb == selectedLimb
                val hex = limb.handleColorHex
                val r = ((hex shr 16) and 0xFF) / 255f
                val g = ((hex shr 8) and 0xFF) / 255f
                val b = (hex and 0xFF) / 255f
                addOctahedronWire(lineBatch, center, if (isSel) 0.13f else 0.095f, r, g, b, 1.0f)
                if (isSel) {
                    addOctahedronWire(lineBatch, center, 0.18f, 1.0f, 1.0f, 1.0f, 0.92f)
                }
            }
        }

        private fun addOctahedronWire(
            lineBatch: OverlayVertexBatch,
            c: Vec3,
            s: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val top = c + Vec3(0f, s, 0f); val bot = c + Vec3(0f, -s, 0f)
            val px = c + Vec3(s, 0f, 0f); val nx = c + Vec3(-s, 0f, 0f)
            val pz = c + Vec3(0f, 0f, s); val nz = c + Vec3(0f, 0f, -s)
            lineBatch.addSegment(top, px, r, g, b, a); lineBatch.addSegment(top, nx, r, g, b, a)
            lineBatch.addSegment(top, pz, r, g, b, a); lineBatch.addSegment(top, nz, r, g, b, a)
            lineBatch.addSegment(bot, px, r, g, b, a); lineBatch.addSegment(bot, nx, r, g, b, a)
            lineBatch.addSegment(bot, pz, r, g, b, a); lineBatch.addSegment(bot, nz, r, g, b, a)
            lineBatch.addSegment(px, pz, r, g, b, a); lineBatch.addSegment(pz, nx, r, g, b, a)
            lineBatch.addSegment(nx, nz, r, g, b, a); lineBatch.addSegment(nz, px, r, g, b, a)
        }

        fun appendLightAndCameraHelpers(
            lineBatch: OverlayVertexBatch,
            scene: SceneDocument,
            evaluated: EvaluatedScene,
            selectedNodeId: String?
        ) {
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
                        lineBatch.addSegment(p + Vec3(-s, 0f, 0f), p + Vec3(s, 0f, 0f), r, g, b, 0.9f)
                        lineBatch.addSegment(p + Vec3(0f, -s, 0f), p + Vec3(0f, s, 0f), r, g, b, 0.9f)
                        lineBatch.addSegment(p + Vec3(0f, 0f, -s), p + Vec3(0f, 0f, s), r, g, b, 0.9f)
                        if (sel) {
                            lineBatch.addSegment(p, Vec3(p.x, 0f, p.z), r * 0.55f, g * 0.55f, b * 0.55f, 0.7f)
                            if (node.light?.lightType == LightType.DIRECTIONAL || node.light?.lightType == LightType.SPOT) {
                                val fwd = Vec3(-wm[8], -wm[9], -wm[10]).normalized()
                                lineBatch.addSegment(p, p + fwd * 1.4f, r, g, b, 1f)
                            }
                        }
                    }
                    NodeType.CAMERA -> {
                        val r = if (sel) 0.13f else 0.65f
                        val g = if (sel) 0.83f else 0.72f
                        val b = if (sel) 0.93f else 0.90f
                        val c1 = Math3D.transformPoint(wm, Vec3(-0.22f, 0.14f, -0.45f))
                        val c2 = Math3D.transformPoint(wm, Vec3(0.22f, 0.14f, -0.45f))
                        val c3 = Math3D.transformPoint(wm, Vec3(0.22f, -0.14f, -0.45f))
                        val c4 = Math3D.transformPoint(wm, Vec3(-0.22f, -0.14f, -0.45f))
                        lineBatch.addSegment(p, c1, r, g, b, 1f); lineBatch.addSegment(p, c2, r, g, b, 1f)
                        lineBatch.addSegment(p, c3, r, g, b, 1f); lineBatch.addSegment(p, c4, r, g, b, 1f)
                        lineBatch.addSegment(c1, c2, r, g, b, 1f); lineBatch.addSegment(c2, c3, r, g, b, 1f)
                        lineBatch.addSegment(c3, c4, r, g, b, 1f); lineBatch.addSegment(c4, c1, r, g, b, 1f)
                    }
                    else -> Unit
                }
            }
        }

        fun appendMotionTrajectory(
            lineBatch: OverlayVertexBatch,
            scene: SceneDocument,
            selectedNodeId: String?,
            currentFrame: Float = scene.timeline.currentFrame
        ) {
            val targetId = selectedNodeId ?: return
            val posKfs = scene.timeline.keyframes
                .filter { it.targetNodeId == targetId && it.property == com.example.engine.model.KeyframeProperty.POSITION && it.targetBoneId == null }
                .sortedBy { it.frame }
            if (posKfs.size < 2) return

            val (curvePoints, keyPoints) = AnimationEvaluator.samplePositionMotionPath(scene, targetId, samplesPerSegment = 12)
            if (curvePoints.size < 2) return

            val startFrame = posKfs.first().frame.toFloat()
            val endFrame = posKfs.last().frame.toFloat()
            val span = (endFrame - startFrame).coerceAtLeast(1e-3f)
            val currentNorm = ((currentFrame - startFrame) / span).coerceIn(0f, 1f)

            val lastIdx = (curvePoints.size - 1).coerceAtLeast(1)
            for (i in 0 until lastIdx) {
                val segT = (i + 0.5f) / lastIdx.toFloat()
                val isPast = classifyMotionPathSegment(segT, currentNorm)
                if (isPast) {
                    lineBatch.addSegment(curvePoints[i], curvePoints[i + 1], 0.18f, 0.86f, 0.98f, 0.92f)
                } else {
                    lineBatch.addSegment(curvePoints[i], curvePoints[i + 1], 0.98f, 0.72f, 0.18f, 0.92f)
                }
            }

            // Keyframe spacing 3D diamond markers
            for (kIdx in keyPoints.indices) {
                val kp = keyPoints[kIdx]
                val kfNorm = ((posKfs[kIdx].frame.toFloat() - startFrame) / span).coerceIn(0f, 1f)
                val isPast = classifyMotionPathSegment(kfNorm, currentNorm)
                val r = if (isPast) 0.18f else 0.98f
                val g = if (isPast) 0.86f else 0.72f
                val b = if (isPast) 0.98f else 0.18f
                val d = 0.065f
                val xp = Vec3(kp.x + d, kp.y, kp.z)
                val xn = Vec3(kp.x - d, kp.y, kp.z)
                val yp = Vec3(kp.x, kp.y + d, kp.z)
                val yn = Vec3(kp.x, kp.y - d, kp.z)
                val zp = Vec3(kp.x, kp.y, kp.z + d)
                val zn = Vec3(kp.x, kp.y, kp.z - d)
                lineBatch.addSegment(yp, xp, r, g, b, 0.95f)
                lineBatch.addSegment(yp, xn, r, g, b, 0.95f)
                lineBatch.addSegment(yp, zp, r, g, b, 0.95f)
                lineBatch.addSegment(yp, zn, r, g, b, 0.95f)
                lineBatch.addSegment(yn, xp, r, g, b, 0.95f)
                lineBatch.addSegment(yn, xn, r, g, b, 0.95f)
                lineBatch.addSegment(yn, zp, r, g, b, 0.95f)
                lineBatch.addSegment(yn, zn, r, g, b, 0.95f)
            }

            // Bright white-gold current-frame evaluated position marker
            val curState = AnimationEvaluator.evaluate(scene, currentFrame).nodeStates[targetId]
            if (curState != null) {
                val cp = Vec3(curState.worldMatrix[12], curState.worldMatrix[13], curState.worldMatrix[14])
                val m = 0.095f
                lineBatch.addSegment(Vec3(cp.x - m, cp.y, cp.z), Vec3(cp.x + m, cp.y, cp.z), 1f, 0.96f, 0.78f, 1f)
                lineBatch.addSegment(Vec3(cp.x, cp.y - m, cp.z), Vec3(cp.x, cp.y + m, cp.z), 1f, 0.96f, 0.78f, 1f)
                lineBatch.addSegment(Vec3(cp.x, cp.y, cp.z - m), Vec3(cp.x, cp.y, cp.z + m), 1f, 0.96f, 0.78f, 1f)
            }
        }

        fun appendBodyColliders(
            lineBatch: OverlayVertexBatch,
            node: SceneNode,
            worldMatrix: FloatArray,
            bonePose: Map<String, Vec3>
        ) {
            val skel = node.skeleton ?: return
            if (node.bodyColliders.isEmpty()) return
            val boneMatrices = skel.computeBoneWorldMatrices(bonePose)
            for (cap in node.bodyColliders) {
                val bm = boneMatrices[cap.boneId] ?: continue
                val full = Math3D.multiply(worldMatrix, bm)
                val p0 = Math3D.transformPoint(full, cap.localStart)
                val p1 = Math3D.transformPoint(full, cap.localEnd)
                val r = (cap.radius + cap.padding).coerceAtLeast(0.02f)
                val axis = (p1 - p0).let { if (it.length() > 1e-4f) it.normalized() else Vec3(0f, 1f, 0f) }
                val ref = if (abs(axis.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
                val u = axis.cross(ref).normalized() * r
                val v = axis.cross(u).normalized() * r
                addCircle(lineBatch, p0, u, v, 12, 0.95f, 0.45f, 0.25f, 0.75f)
                addCircle(lineBatch, p1, u, v, 12, 0.95f, 0.45f, 0.25f, 0.75f)
                lineBatch.addSegment(p0 + u, p1 + u, 0.95f, 0.45f, 0.25f, 0.75f)
                lineBatch.addSegment(p0 - u, p1 - u, 0.95f, 0.45f, 0.25f, 0.75f)
                lineBatch.addSegment(p0 + v, p1 + v, 0.95f, 0.45f, 0.25f, 0.75f)
                lineBatch.addSegment(p0 - v, p1 - v, 0.95f, 0.45f, 0.25f, 0.75f)
            }
        }

        fun appendProportionalFalloffCircle(
            lineBatch: OverlayVertexBatch,
            centerWorld: Vec3,
            radius: Float
        ) {
            val r = radius.coerceIn(0.05f, 8f)
            addCircle(lineBatch, centerWorld, Vec3(r, 0f, 0f), Vec3(0f, 0f, r), 24, 0.22f, 0.88f, 0.98f, 0.65f)
        }

        fun appendSculptRing(
            lineBatch: OverlayVertexBatch,
            centerWorld: Vec3,
            normalWorld: Vec3,
            radius: Float,
            subtractMode: Boolean
        ) {
            val n = normalWorld.let { if (it.length() > 1e-4f) it.normalized() else Vec3(0f, 1f, 0f) }
            val ref = if (abs(n.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
            val u = n.cross(ref).normalized() * radius.coerceIn(0.03f, 2f)
            val v = n.cross(u).normalized() * radius.coerceIn(0.03f, 2f)
            val col = if (subtractMode) Triple(0.98f, 0.44f, 0.52f) else Triple(0.13f, 0.83f, 0.96f)
            addCircle(lineBatch, centerWorld + n * 0.008f, u, v, 24, col.first, col.second, col.third, 0.95f)
        }

        /**
         * Pure, unit-testable bounds-safe wireframe edge batch generator for Edit Mode & Onion Skin.
         * Guards against negative or out-of-range triangle indices and caps edge count for 60 FPS.
         */
        fun appendMeshWireframe(
            lineBatch: OverlayVertexBatch,
            mesh: MeshData,
            worldMatrix: FloatArray,
            r: Float, g: Float, b: Float, a: Float,
            maxTriangles: Int = 1800
        ) {
            val vCount = mesh.vertexCount
            if (vCount <= 2 || mesh.indices.size < 3) return
            val triCount = minOf(mesh.indices.size / 3, maxTriangles)
            for (t in 0 until triCount) {
                val base = t * 3
                val ia = mesh.indices[base]
                val ib = mesh.indices[base + 1]
                val ic = mesh.indices[base + 2]
                if (ia < 0 || ib < 0 || ic < 0 || ia >= vCount || ib >= vCount || ic >= vCount) continue
                if (ia == ib || ib == ic || ia == ic) continue
                val pa = Math3D.transformPoint(worldMatrix, Vec3(mesh.vertices[ia * 3], mesh.vertices[ia * 3 + 1], mesh.vertices[ia * 3 + 2]))
                val pb = Math3D.transformPoint(worldMatrix, Vec3(mesh.vertices[ib * 3], mesh.vertices[ib * 3 + 1], mesh.vertices[ib * 3 + 2]))
                val pc = Math3D.transformPoint(worldMatrix, Vec3(mesh.vertices[ic * 3], mesh.vertices[ic * 3 + 1], mesh.vertices[ic * 3 + 2]))
                lineBatch.addSegment(pa, pb, r, g, b, a)
                lineBatch.addSegment(pb, pc, r, g, b, a)
                lineBatch.addSegment(pc, pa, r, g, b, a)
            }
        }

        private fun addCircle(
            lineBatch: OverlayVertexBatch,
            center: Vec3,
            u: Vec3,
            v: Vec3,
            segments: Int,
            r: Float, g: Float, b: Float, a: Float
        ) {
            var prev = center + u
            for (i in 1..segments) {
                val ang = (2.0 * PI * i / segments).toFloat()
                val cur = center + u * cos(ang) + v * sin(ang)
                lineBatch.addSegment(prev, cur, r, g, b, a)
                prev = cur
            }
        }
    }

    private class DynamicBatchEntity(
        val primitiveType: RenderableManager.PrimitiveType,
        val entity: Int,
        var vertexBuffer: VertexBuffer,
        var indexBuffer: IndexBuffer,
        var capacityVerts: Int,
        var materialInstance: MaterialInstance,
        var usingFallbackMaterial: Boolean,
        var isVisibleInScene: Boolean
    )

    private val xrayLineBatch = OverlayVertexBatch(INITIAL_LINE_POOL_VERTS)
    private val xrayTriBatch = OverlayVertexBatch(INITIAL_TRI_POOL_VERTS)
    private val depthLineBatch = OverlayVertexBatch(INITIAL_LINE_POOL_VERTS)

    private var gridEntity: Int = 0
    private var gridVb: VertexBuffer? = null
    private var gridIb: IndexBuffer? = null
    private var gridMatInst: MaterialInstance? = null
    private var gridUsingFallback: Boolean = false

    private var xrayLines: DynamicBatchEntity? = null
    private var xrayTris: DynamicBatchEntity? = null
    private var depthLines: DynamicBatchEntity? = null

    private var outlineEntity: Int = 0
    private var outlineMatInst: MaterialInstance? = null
    private var outlineBoundNodeId: String? = null
    private var outlineBoundIndexCount: Int = 0

    private var lastSculptHitWorld: Vec3? = null
    private var lastSculptNormalWorld: Vec3 = Vec3(0f, 1f, 0f)
    private var lastSculptRadius: Float = 0.25f
    private var lastSculptSubtract: Boolean = false

    fun updateSculptRingWorld(hitWorld: Vec3?, normalWorld: Vec3 = Vec3(0f, 1f, 0f), radius: Float = 0.25f, subtract: Boolean = false) {
        lastSculptHitWorld = hitWorld
        lastSculptNormalWorld = normalWorld
        lastSculptRadius = radius
        lastSculptSubtract = subtract
    }

    fun syncAndRender(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        sceneSync: FilamentSceneSync,
        config: RenderConfig,
        frame: Float,
        cameraPos: Vec3,
        activeDragAxis: GizmoAxisHit,
        viewportAspect: Float = 1.0f,
        preEvaluated: EvaluatedScene? = null
    ) {
        // 1. Anti-Aliased Infinite Floor Grid
        syncGrid(engine, scene, materialLibrary, config)

        // 2. Build zero-allocation CPU overlay batches
        xrayLineBatch.reset()
        xrayTriBatch.reset()
        depthLineBatch.reset()

        val doc = config.scene
        val evaluated = preEvaluated ?: AnimationEvaluator.evaluate(doc, frame)
        val selNode = doc.nodes.firstOrNull { it.id == config.selectedNodeId }
        val selState = selNode?.let { evaluated.nodeStates[it.id] }

        // Skeleton & IK Handles (X-Ray)
        if (config.showSkeleton) {
            for (node in doc.nodes) {
                if (!node.visible || node.layerName in doc.hiddenLayers) continue
                val skel = node.skeleton ?: continue
                val st = evaluated.nodeStates[node.id] ?: continue
                val isSel = node.id == config.selectedNodeId
                appendSkeletonOctahedra(
                    lineBatch = xrayLineBatch,
                    skeleton = skel,
                    worldMatrix = st.worldMatrix,
                    bonePose = st.boneRotations,
                    selectedBoneId = if (isSel) config.selectedBoneId else null,
                    isNodeSelected = isSel,
                    colorCodedPins = config.colorCodedPins
                )
                if (config.ikEnabled && config.editorMode == EditorMode.POSE) {
                    appendIkHandles(
                        lineBatch = xrayLineBatch,
                        skeleton = skel,
                        worldMatrix = st.worldMatrix,
                        bonePose = st.boneRotations,
                        selectedLimb = if (isSel) config.selectedIkLimb else null
                    )
                }
            }
        }

        // Light & Camera Helpers (X-Ray)
        appendLightAndCameraHelpers(xrayLineBatch, doc, evaluated, config.selectedNodeId)

        // Motion Trajectory Path for selected animated node (past cyan / future amber + keyframe diamonds)
        appendMotionTrajectory(xrayLineBatch, doc, config.selectedNodeId, frame)

        // Body Colliders
        if (config.showBodyColliders) {
            for (node in doc.nodes) {
                if (!node.visible || node.bodyColliders.isEmpty()) continue
                val st = evaluated.nodeStates[node.id] ?: continue
                appendBodyColliders(depthLineBatch, node, st.worldMatrix, st.boneRotations)
            }
        }

        // 3D Transform Gizmo (Translate / Rotate / Scale)
        if (config.showGizmo && selNode != null && selState != null && config.transformTool != TransformTool.SELECT) {
            val basis = SceneViewportPicker.computeGizmoBasis(selNode, selState, config.transformTool)
            val gizmoScale = SceneViewportPicker.computeGizmoScale(
                gizmoOrigin = basis.origin,
                cameraPos = cameraPos,
                orthographic = doc.viewportCamera.orthographic,
                orthoDistance = doc.viewportCamera.distance,
                viewportAspect = viewportAspect
            )
            appendTransformGizmo(
                triBatch = xrayTriBatch,
                lineBatch = xrayLineBatch,
                basis = basis,
                tool = config.transformTool,
                gizmoScale = gizmoScale,
                camPos = cameraPos,
                activeDragAxis = activeDragAxis
            )
            if (config.proportionalEdit.enabled) {
                appendProportionalFalloffCircle(depthLineBatch, basis.origin, config.proportionalEdit.radius)
            }
        }

        // Edit Mode Wireframe (depth-tested)
        val editDrewSelectedWire = config.editorMode == EditorMode.EDIT && selNode != null && selState != null && selNode.mesh != null
        if (editDrewSelectedWire) {
            val col = resolveWireframeColor(isSelected = true, isCharacter = selNode.nodeType == NodeType.CHARACTER)
            appendMeshWireframe(depthLineBatch, selNode.mesh, selState.worldMatrix, col[0], col[1], col[2], 0.78f)
        }

        // Global Wireframe Shading Mode (all visible mesh/character/text nodes, capped for 60 FPS)
        if (shouldRenderGlobalWireframe(config.shadingMode)) {
            val startVerts = depthLineBatch.vertexCount
            for (node in doc.nodes) {
                if (!node.visible || node.layerName in doc.hiddenLayers) continue
                if (node.nodeType == NodeType.LIGHT || node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.GROUP) continue
                val mesh = node.mesh ?: continue
                if (editDrewSelectedWire && node.id == selNode.id) continue
                val remainingVerts = MAX_GLOBAL_WIREFRAME_VERTS - (depthLineBatch.vertexCount - startVerts)
                if (remainingVerts < 6) break
                val maxTris = (remainingVerts / 6).coerceAtMost(3600)
                val st = evaluated.nodeStates[node.id] ?: continue
                val isSel = node.id == config.selectedNodeId
                val col = resolveWireframeColor(isSelected = isSel, isCharacter = node.nodeType == NodeType.CHARACTER)
                appendMeshWireframe(depthLineBatch, mesh, st.worldMatrix, col[0], col[1], col[2], col[3], maxTriangles = maxTris)
            }
        }

        // Animation Onion-Skin Ghost Frames (cool cyan prev / warm amber next)
        if (config.showOnionSkin && doc.onionSkin.enabled && selNode != null && selNode.mesh != null) {
            val cfg = doc.onionSkin.clamped()
            val offsets = computeOnionSkinFrameOffsets(frame, doc.timeline.totalFrames, cfg.prevFrames, cfg.nextFrames, cfg.frameStep)
            for ((ghostFrame, isPrev) in offsets) {
                val ghostEval = AnimationEvaluator.evaluate(doc, ghostFrame)
                val ghostState = ghostEval.nodeStates[selNode.id] ?: continue
                if (isPrev) {
                    appendMeshWireframe(depthLineBatch, selNode.mesh, ghostState.worldMatrix, 0.18f, 0.86f, 0.98f, cfg.opacity)
                } else {
                    appendMeshWireframe(depthLineBatch, selNode.mesh, ghostState.worldMatrix, 0.98f, 0.72f, 0.16f, cfg.opacity)
                }
            }
        }

        // 3D Sculpt Brush Ring
        val sculptHit = lastSculptHitWorld
        if (config.sculptModeEnabled && sculptHit != null) {
            appendSculptRing(xrayLineBatch, sculptHit, lastSculptNormalWorld, lastSculptRadius, lastSculptSubtract)
        }

        // Clean 36-segment Selection Ground Ring for rigged/character nodes (avoids solid-cyan inverted hull on thin submeshes)
        if (config.editorMode == EditorMode.OBJECT && selNode != null) {
            val selBufs = sceneSync.getNodeBuffers(selNode.id)
            if (selBufs != null && (selNode.nodeType == NodeType.CHARACTER || selBufs.boneCount > 0)) {
                val wm = selBufs.worldMatrix
                val lx = selBufs.localBoundsCenter.x
                val ly = selBufs.localBoundsCenter.y - selBufs.localBoundsHalf.y
                val lz = selBufs.localBoundsCenter.z
                val wx = wm[0] * lx + wm[4] * ly + wm[8] * lz + wm[12]
                val wy = wm[1] * lx + wm[5] * ly + wm[9] * lz + wm[13] + 0.02f
                val wz = wm[2] * lx + wm[6] * ly + wm[10] * lz + wm[14]
                val scaleX = sqrt(wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2])
                val scaleZ = sqrt(wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10])
                val radius = (maxOf(selBufs.localBoundsHalf.x * scaleX, selBufs.localBoundsHalf.z * scaleZ) * 1.15f)
                    .coerceIn(0.35f, 3.0f)
                addCircle(
                    depthLineBatch,
                    Vec3(wx, wy, wz),
                    Vec3(radius, 0f, 0f),
                    Vec3(0f, 0f, radius),
                    segments = 36,
                    r = 0.28f, g = 0.88f, b = 0.96f, a = 0.92f
                )
            }
        }

        // 3. Upload dynamic pools in-place
        xrayLines = syncDynamicPool(
            engine, scene, materialLibrary, xrayLines,
            FilamentShaderKind.OVERLAY_UNLIT_XRAY,
            RenderableManager.PrimitiveType.LINES,
            xrayLineBatch, channel = 7, priority = 7
        )
        xrayTris = syncDynamicPool(
            engine, scene, materialLibrary, xrayTris,
            FilamentShaderKind.OVERLAY_UNLIT_XRAY,
            RenderableManager.PrimitiveType.TRIANGLES,
            xrayTriBatch, channel = 7, priority = 7
        )
        depthLines = syncDynamicPool(
            engine, scene, materialLibrary, depthLines,
            FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
            RenderableManager.PrimitiveType.LINES,
            depthLineBatch, channel = 7, priority = 6
        )

        // 4. Inverted-Hull Selection Outline (Object Mode only)
        syncSelectionOutline(engine, scene, materialLibrary, sceneSync, config, selNode)
    }

    private fun syncGrid(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        config: RenderConfig
    ) {
        val customReady = materialLibrary.isCustomShaderReady(FilamentShaderKind.INFINITE_GRID)
        if (!config.showGrid) {
            if (gridEntity != 0) {
                try { scene.remove(gridEntity) } catch (_: Throwable) {}
            }
            return
        }
        // Upgrade from Ubershader fallback once custom derivative Infinite Grid compiles
        if (gridEntity != 0 && gridUsingFallback && customReady) {
            val newInst = materialLibrary.createOverlayMaterialInstance(FilamentShaderKind.INFINITE_GRID)
            if (newInst != null && !materialLibrary.isUbershaderInstance(newInst)) {
                val rmInst = engine.renderableManager.getInstance(gridEntity)
                if (rmInst != 0) {
                    engine.renderableManager.setMaterialInstanceAt(rmInst, 0, newInst)
                }
                materialLibrary.releaseMaterialInstance(engine, gridMatInst)
                gridMatInst = newInst
                gridUsingFallback = false
            }
        }
        if (gridEntity == 0) {
            val half = GRID_HALF_EXTENT
            val verts = floatArrayOf(
                -half, 0f, -half,
                 half, 0f, -half,
                 half, 0f,  half,
                -half, 0f,  half
            )
            val indices = intArrayOf(0, 2, 1, 0, 3, 2)
            val vBuf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).apply {
                asFloatBuffer().put(verts); position(0)
            }
            val iBuf = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder()).apply {
                asIntBuffer().put(indices); position(0)
            }
            val inst = materialLibrary.createOverlayMaterialInstance(
                FilamentShaderKind.INFINITE_GRID,
                tintR = 0.20f, tintG = 0.24f, tintB = 0.30f, tintA = if (customReady) 1.0f else 0.16f
            ) ?: return
            val isFallback = materialLibrary.isUbershaderInstance(inst)
            val vb = VertexBuffer.Builder()
                .vertexCount(4)
                .bufferCount(1)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3)
                .build(engine)
            vb.setBufferAt(engine, 0, vBuf)
            val ib = IndexBuffer.Builder()
                .indexCount(6)
                .bufferType(IndexBuffer.Builder.IndexType.UINT)
                .build(engine)
            ib.setBuffer(engine, iBuf)
            val ent = EntityManager.get().create()
            RenderableManager.Builder(1)
                .boundingBox(Box(0f, 0f, 0f, half, 0.05f, half))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, 6)
                .material(0, inst)
                .castShadows(false)
                .receiveShadows(false)
                .culling(false)
                .layerMask(0xFF, FilamentEngineController.LAYER_OVERLAY)
                .channel(6)
                .priority(6)
                .build(engine, ent)
            engine.transformManager.create(ent)
            gridVb = vb; gridIb = ib; gridMatInst = inst; gridUsingFallback = isFallback; gridEntity = ent
        }

        val center = computeGridCenterXZ(config.scene.viewportCamera.target)
        val tmInst = engine.transformManager.getInstance(gridEntity)
        if (tmInst != 0) {
            val mat4 = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                center.x, 0f, center.z, 1f
            )
            engine.transformManager.setTransform(tmInst, mat4)
        }
        if (!gridUsingFallback) {
            gridMatInst?.setParameter("gridCenter", config.scene.viewportCamera.target.x, 0f, config.scene.viewportCamera.target.z)
            gridMatInst?.setParameter("fadeDistance", 32f)
        }
        if (!scene.hasEntity(gridEntity)) {
            scene.addEntity(gridEntity)
        }
    }

    private fun syncDynamicPool(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        existing: DynamicBatchEntity?,
        shaderKind: FilamentShaderKind,
        primitiveType: RenderableManager.PrimitiveType,
        batch: OverlayVertexBatch,
        channel: Int,
        priority: Int
    ): DynamicBatchEntity? {
        val drawVerts = when (primitiveType) {
            RenderableManager.PrimitiveType.LINES -> (batch.vertexCount / 2) * 2
            RenderableManager.PrimitiveType.TRIANGLES -> (batch.vertexCount / 3) * 3
            else -> batch.vertexCount
        }
        if (drawVerts == 0) {
            if (existing != null && existing.isVisibleInScene) {
                try { scene.remove(existing.entity) } catch (_: Throwable) {}
                existing.isVisibleInScene = false
            }
            return existing
        }

        var pool = existing
        // Auto-upgrade from Ubershader fallback once custom overlay shader finishes compiling
        if (pool != null && pool.usingFallbackMaterial && materialLibrary.isCustomShaderReady(shaderKind)) {
            val customInst = materialLibrary.createOverlayMaterialInstance(shaderKind)
            if (customInst != null && !materialLibrary.isUbershaderInstance(customInst)) {
                val rmInst = engine.renderableManager.getInstance(pool.entity)
                if (rmInst != 0) {
                    engine.renderableManager.setMaterialInstanceAt(rmInst, 0, customInst)
                }
                materialLibrary.releaseMaterialInstance(engine, pool.materialInstance)
                pool.materialInstance = customInst
                pool.usingFallbackMaterial = false
            }
        }
        if (pool == null || drawVerts > pool.capacityVerts) {
            val matInst = pool?.materialInstance
                ?: materialLibrary.createOverlayMaterialInstance(shaderKind)
                ?: return null
            val isFallback = materialLibrary.isUbershaderInstance(matInst)
            if (pool != null) {
                try { scene.remove(pool.entity) } catch (_: Throwable) {}
                try { engine.destroyEntity(pool.entity) } catch (_: Throwable) {}
                try { EntityManager.get().destroy(pool.entity) } catch (_: Throwable) {}
                try { engine.destroyVertexBuffer(pool.vertexBuffer) } catch (_: Throwable) {}
                try { engine.destroyIndexBuffer(pool.indexBuffer) } catch (_: Throwable) {}
            }
            var newCap = maxOf(drawVerts, pool?.capacityVerts ?: 2048)
            if (pool != null) newCap = maxOf(newCap, pool.capacityVerts * 2)
            val vb = VertexBuffer.Builder()
                .vertexCount(newCap)
                .bufferCount(2)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3)
                .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.UBYTE4)
                .normalized(VertexBuffer.VertexAttribute.COLOR)
                .build(engine)
            val ib = IndexBuffer.Builder()
                .indexCount(newCap)
                .bufferType(IndexBuffer.Builder.IndexType.UINT)
                .build(engine)
            val seqIdx = ByteBuffer.allocateDirect(newCap * 4).order(ByteOrder.nativeOrder())
            val iView = seqIdx.asIntBuffer()
            for (i in 0 until newCap) iView.put(i)
            seqIdx.position(0)
            ib.setBuffer(engine, seqIdx)

            val ent = EntityManager.get().create()
            RenderableManager.Builder(1)
                .boundingBox(Box(0f, 0f, 0f, 1000f, 1000f, 1000f))
                .geometry(0, primitiveType, vb, ib, 0, drawVerts)
                .material(0, matInst)
                .castShadows(false)
                .receiveShadows(false)
                .culling(false)
                .layerMask(0xFF, FilamentEngineController.LAYER_OVERLAY)
                .channel(channel)
                .priority(priority)
                .build(engine, ent)
            pool = DynamicBatchEntity(primitiveType, ent, vb, ib, newCap, matInst, isFallback, false)
        }

        try {
            val pBuf = createImmutablePositionBuffer(batch.positions, drawVerts)
            val cBuf = createImmutableColorBuffer(batch.colorsRgba, drawVerts)
            val expectedPosBytes = drawVerts * 3 * 4
            val expectedColBytes = drawVerts * 4
            if (pBuf.remaining() != expectedPosBytes || cBuf.remaining() != expectedColBytes) {
                Log.w(TAG, "Skipping overlay upload: unexpected buffer sizes (pos=${pBuf.remaining()}, col=${cBuf.remaining()})")
                return pool
            }
            pool.vertexBuffer.setBufferAt(engine, 0, pBuf, 0, expectedPosBytes)
            pool.vertexBuffer.setBufferAt(engine, 1, cBuf, 0, expectedColBytes)
            val rmInst = engine.renderableManager.getInstance(pool.entity)
            if (rmInst != 0) {
                engine.renderableManager.setGeometryAt(rmInst, 0, pool.primitiveType, pool.vertexBuffer, pool.indexBuffer, 0, drawVerts)
            }
            if (!pool.isVisibleInScene) {
                scene.addEntity(pool.entity)
                pool.isVisibleInScene = true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Overlay dynamic pool upload skipped: ${t.message}")
        }
        return pool
    }

    private fun syncSelectionOutline(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        sceneSync: FilamentSceneSync,
        config: RenderConfig,
        selNode: SceneNode?
    ) {
        val selected = if (
            config.editorMode == EditorMode.OBJECT &&
            selNode != null &&
            selNode.nodeType != NodeType.LIGHT &&
            selNode.nodeType != NodeType.CAMERA
        ) selNode else null
        val bufs = selected?.let { sceneSync.getNodeBuffers(it.id) }
        val isCharacterOrSkinned = selected != null && (selected.nodeType == NodeType.CHARACTER || (bufs?.boneCount ?: 0) > 0)
        val safeIdxCount = selected?.let { sceneSync.getSafeIndexCount(it.id) } ?: 0
        val outlineMat = materialLibrary.getCustomMaterial(FilamentShaderKind.SELECTION_OUTLINE)

        if (selected == null || isCharacterOrSkinned || bufs == null || safeIdxCount < 3 || outlineMat == null) {
            destroyOutlineEntity(engine, scene, materialLibrary)
            return
        }

        if (outlineEntity == 0 || outlineBoundNodeId != selected.id || outlineBoundIndexCount != safeIdxCount) {
            destroyOutlineEntity(engine, scene, materialLibrary)
            val matInst = materialLibrary.createOverlayMaterialInstance(
                FilamentShaderKind.SELECTION_OUTLINE,
                tintR = 0.08f, tintG = 0.80f, tintB = 0.96f, tintA = 1.0f
            ) ?: return
            matInst.setParameter("outlineWidth", 0.008f)
            val ent = EntityManager.get().create()
            val rmBuilder = RenderableManager.Builder(1)
                .boundingBox(Box(
                    bufs.localBoundsCenter.x, bufs.localBoundsCenter.y, bufs.localBoundsCenter.z,
                    bufs.localBoundsHalf.x + 0.05f, bufs.localBoundsHalf.y + 0.05f, bufs.localBoundsHalf.z + 0.05f
                ))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, bufs.vertexBuffer, bufs.indexBuffer, 0, safeIdxCount)
                .material(0, matInst)
                .castShadows(false)
                .receiveShadows(false)
                .culling(false)
                .layerMask(0xFF, FilamentEngineController.LAYER_OVERLAY)
            if (bufs.skinningBuffer != null && bufs.boneCount > 0) {
                rmBuilder.enableSkinningBuffers(true)
                rmBuilder.skinning(bufs.skinningBuffer, bufs.boneCount, 0)
            }
            rmBuilder.build(engine, ent)
            engine.transformManager.create(ent)
            scene.addEntity(ent)
            outlineEntity = ent
            outlineMatInst = matInst
            outlineBoundNodeId = selected.id
            outlineBoundIndexCount = safeIdxCount
        }

        val tmInst = engine.transformManager.getInstance(outlineEntity)
        if (tmInst != 0) {
            engine.transformManager.setTransform(tmInst, bufs.worldMatrix)
        }
    }

    private fun destroyOutlineEntity(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary? = null
    ) {
        if (outlineEntity != 0) {
            try { scene.remove(outlineEntity) } catch (_: Throwable) {}
            try { engine.destroyEntity(outlineEntity) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(outlineEntity) } catch (_: Throwable) {}
            outlineEntity = 0
        }
        materialLibrary?.releaseMaterialInstance(engine, outlineMatInst)
        outlineMatInst = null
        outlineBoundNodeId = null
        outlineBoundIndexCount = 0
    }

    fun destroy(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary? = null
    ) {
        destroyOutlineEntity(engine, scene, materialLibrary)
        listOf(xrayLines, xrayTris, depthLines).forEach { pool ->
            if (pool != null) {
                try { scene.remove(pool.entity) } catch (_: Throwable) {}
                try { engine.destroyEntity(pool.entity) } catch (_: Throwable) {}
                try { EntityManager.get().destroy(pool.entity) } catch (_: Throwable) {}
                try { engine.destroyVertexBuffer(pool.vertexBuffer) } catch (_: Throwable) {}
                try { engine.destroyIndexBuffer(pool.indexBuffer) } catch (_: Throwable) {}
                materialLibrary?.releaseMaterialInstance(engine, pool.materialInstance)
            }
        }
        xrayLines = null
        xrayTris = null
        depthLines = null
        if (gridEntity != 0) {
            try { scene.remove(gridEntity) } catch (_: Throwable) {}
            try { engine.destroyEntity(gridEntity) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(gridEntity) } catch (_: Throwable) {}
            gridEntity = 0
        }
        gridVb?.let { try { engine.destroyVertexBuffer(it) } catch (_: Throwable) {}; gridVb = null }
        gridIb?.let { try { engine.destroyIndexBuffer(it) } catch (_: Throwable) {}; gridIb = null }
        materialLibrary?.releaseMaterialInstance(engine, gridMatInst)
        gridMatInst = null
        gridUsingFallback = false
    }
}
