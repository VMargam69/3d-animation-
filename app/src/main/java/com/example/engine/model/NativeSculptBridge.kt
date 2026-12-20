package com.example.engine.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * JNI bridge + 100%-parity pure-Kotlin JVM fallback for the C++17 Real-Time Sculpt Engine.
 * Supports 8 brushes (DRAW, CLAY, GRAB, INFLATE, SMOOTH, PINCH, CREASE, FLATTEN),
 * Add/Subtract polarity, X/Y/Z 8-octant symmetry, multi-step path interpolation,
 * and fast local-only smooth vertex normal recalculation.
 */
object NativeSculptBridge {

    const val MAX_SCULPT_VERTICES = 250_000

    val hasNativeAccel: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    private external fun nativeApplySculptStroke(
        positions: FloatArray,
        normals: FloatArray,
        indices: IntArray,
        brushId: Int,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        radius: Float,
        strength: Float,
        subtract: Boolean,
        mirrorX: Boolean,
        mirrorY: Boolean,
        mirrorZ: Boolean
    ): Int

    @JvmStatic
    private external fun nativeApplySculptPath(
        positions: FloatArray,
        normals: FloatArray,
        indices: IntArray,
        brushId: Int,
        pointsXyz: FloatArray,
        pointCount: Int,
        radius: Float,
        strength: Float,
        subtract: Boolean,
        mirrorX: Boolean,
        mirrorY: Boolean,
        mirrorZ: Boolean,
        steps: Int
    ): Int

    fun applyStroke(
        mesh: MeshData,
        brush: SculptBrush,
        centerLocal: Vec3,
        deltaLocal: Vec3 = Vec3.ZERO,
        radius: Float = 0.35f,
        strength: Float = 0.40f,
        subtract: Boolean = false,
        mirrorX: Boolean = true,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): SculptResult {
        val vc = mesh.vertexCount
        if (vc <= 0) return SculptResult(false, mesh, 0, "Selected mesh has no vertices.")
        if (vc > MAX_SCULPT_VERTICES) {
            return SculptResult(
                ok = false,
                mesh = mesh,
                affectedVertices = 0,
                message = "Sculpt limit is $MAX_SCULPT_VERTICES vertices (mesh has $vc). Decimate first."
            )
        }
        val pos = mesh.vertices.copyOf()
        val norm = if (mesh.normals.size >= vc * 3) {
            mesh.normals.copyOf()
        } else {
            FloatArray(vc * 3).also { out ->
                for (i in 0 until vc) out[i * 3 + 1] = 1f
            }
        }
        val indices = mesh.indices
        val affected = if (hasNativeAccel) {
            nativeApplySculptStroke(
                positions = pos,
                normals = norm,
                indices = indices,
                brushId = brush.id,
                cx = centerLocal.x, cy = centerLocal.y, cz = centerLocal.z,
                dx = deltaLocal.x, dy = deltaLocal.y, dz = deltaLocal.z,
                radius = radius,
                strength = strength,
                subtract = subtract,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                mirrorZ = mirrorZ
            )
        } else {
            fallbackApplyStroke(
                positions = pos,
                normals = norm,
                indices = indices,
                brush = brush,
                cx = centerLocal.x, cy = centerLocal.y, cz = centerLocal.z,
                dx = deltaLocal.x, dy = deltaLocal.y, dz = deltaLocal.z,
                radius = radius,
                strength = strength,
                subtract = subtract,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                mirrorZ = mirrorZ
            )
        }
        if (affected <= 0) {
            return SculptResult(true, mesh, 0, "No vertices inside brush radius.")
        }
        val updated = mesh.copy(vertices = pos, normals = norm).bumpVersion()
        return SculptResult(
            ok = true,
            mesh = updated,
            affectedVertices = affected,
            message = "${brush.label} sculpt updated $affected vertices"
        )
    }

    fun applyPath(
        mesh: MeshData,
        brush: SculptBrush,
        points: List<Vec3>,
        radius: Float = 0.30f,
        strength: Float = 0.40f,
        subtract: Boolean = false,
        mirrorX: Boolean = true,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false,
        steps: Int = 12
    ): SculptResult {
        val vc = mesh.vertexCount
        if (vc <= 0) return SculptResult(false, mesh, 0, "Selected mesh has no vertices.")
        if (vc > MAX_SCULPT_VERTICES) {
            return SculptResult(
                ok = false,
                mesh = mesh,
                affectedVertices = 0,
                message = "Sculpt limit is $MAX_SCULPT_VERTICES vertices (mesh has $vc). Decimate first."
            )
        }
        if (points.isEmpty()) {
            return SculptResult(false, mesh, 0, "Sculpt path has no waypoints.")
        }
        val clampedPts = points.take(64)
        val ptsFlat = FloatArray(clampedPts.size * 3)
        for (i in clampedPts.indices) {
            ptsFlat[i * 3] = clampedPts[i].x
            ptsFlat[i * 3 + 1] = clampedPts[i].y
            ptsFlat[i * 3 + 2] = clampedPts[i].z
        }
        val safeSteps = steps.coerceIn(1, 128)
        val pos = mesh.vertices.copyOf()
        val norm = if (mesh.normals.size >= vc * 3) {
            mesh.normals.copyOf()
        } else {
            FloatArray(vc * 3).also { out ->
                for (i in 0 until vc) out[i * 3 + 1] = 1f
            }
        }
        val indices = mesh.indices
        val affected = if (hasNativeAccel) {
            nativeApplySculptPath(
                positions = pos,
                normals = norm,
                indices = indices,
                brushId = brush.id,
                pointsXyz = ptsFlat,
                pointCount = clampedPts.size,
                radius = radius,
                strength = strength,
                subtract = subtract,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                mirrorZ = mirrorZ,
                steps = safeSteps
            )
        } else {
            fallbackApplyPath(
                positions = pos,
                normals = norm,
                indices = indices,
                brush = brush,
                pointsXyz = ptsFlat,
                pointCount = clampedPts.size,
                radius = radius,
                strength = strength,
                subtract = subtract,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                mirrorZ = mirrorZ,
                steps = safeSteps
            )
        }
        if (affected <= 0) {
            return SculptResult(true, mesh, 0, "No vertices inside sculpt path radius.")
        }
        val updated = mesh.copy(vertices = pos, normals = norm).bumpVersion()
        return SculptResult(
            ok = true,
            mesh = updated,
            affectedVertices = affected,
            message = "${brush.label} path sculpt updated $affected vertices"
        )
    }

    /** Parses semicolon-separated CSV `'x1,y1,z1;x2,y2,z2;...'` up to 64 waypoints. */
    fun parsePathPointsCsv(raw: String): List<Vec3> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Vec3>()
        for (chunk in raw.split(';')) {
            val trimmed = chunk.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size >= 3) {
                val p = Vec3(parts[0], parts[1], parts[2])
                if (p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) {
                    out.add(p)
                    if (out.size >= 64) break
                }
            }
        }
        return out
    }

    private data class OctantDab(
        val cx: Float, val cy: Float, val cz: Float,
        val dx: Float, val dy: Float, val dz: Float
    )

    private fun buildSymmetryDabs(
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): List<OctantDab> {
        val sxList = if (mirrorX && abs(cx) > 1e-4f) floatArrayOf(1f, -1f) else floatArrayOf(1f)
        val syList = if (mirrorY && abs(cy) > 1e-4f) floatArrayOf(1f, -1f) else floatArrayOf(1f)
        val szList = if (mirrorZ && abs(cz) > 1e-4f) floatArrayOf(1f, -1f) else floatArrayOf(1f)
        val out = ArrayList<OctantDab>(sxList.size * syList.size * szList.size)
        for (sx in sxList) for (sy in syList) for (sz in szList) {
            out.add(OctantDab(cx * sx, cy * sy, cz * sz, dx * sx, dy * sy, dz * sz))
        }
        return out
    }

    private fun normalizeSafe(x: Float, y: Float, z: Float): Vec3 {
        val lenSq = x * x + y * y + z * z
        return if (lenSq > 1e-12f && lenSq.isFinite()) {
            val inv = 1f / sqrt(lenSq)
            Vec3(x * inv, y * inv, z * inv)
        } else {
            Vec3(0f, 1f, 0f)
        }
    }

    private fun smoothstepFalloff(distSq: Float, radiusSq: Float): Float {
        if (distSq >= radiusSq || radiusSq <= 1e-12f) return 0f
        val t = 1f - (distSq / radiusSq)
        return t * t * (3f - 2f * t)
    }

    private fun fallbackApplyStroke(
        positions: FloatArray,
        normals: FloatArray,
        indices: IntArray,
        brush: SculptBrush,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        radius: Float,
        strength: Float,
        subtract: Boolean,
        mirrorX: Boolean,
        mirrorY: Boolean,
        mirrorZ: Boolean
    ): Int {
        val vc = positions.size / 3
        val origPos = positions.copyOf()
        val origNorm = normals.copyOf()
        val touched = BooleanArray(vc)
        val affected = fallbackApplyDab(
            positions, origPos, origNorm, vc, indices, brush,
            cx, cy, cz, dx, dy, dz,
            radius, strength, subtract, mirrorX, mirrorY, mirrorZ,
            touched
        )
        if (affected > 0) {
            recomputeLocalNormals(positions, normals, vc, indices, touched)
        }
        return affected
    }

    private fun fallbackApplyPath(
        positions: FloatArray,
        normals: FloatArray,
        indices: IntArray,
        brush: SculptBrush,
        pointsXyz: FloatArray,
        pointCount: Int,
        radius: Float,
        strength: Float,
        subtract: Boolean,
        mirrorX: Boolean,
        mirrorY: Boolean,
        mirrorZ: Boolean,
        steps: Int
    ): Int {
        val vc = positions.size / 3
        val allTouched = BooleanArray(vc)
        val stepTouched = BooleanArray(vc)
        val cumLen = FloatArray(pointCount)
        for (i in 1 until pointCount) {
            val p0 = (i - 1) * 3
            val p1 = i * 3
            val ex = pointsXyz[p1] - pointsXyz[p0]
            val ey = pointsXyz[p1 + 1] - pointsXyz[p0 + 1]
            val ez = pointsXyz[p1 + 2] - pointsXyz[p0 + 2]
            cumLen[i] = cumLen[i - 1] + sqrt(ex * ex + ey * ey + ez * ez)
        }
        val totalLen = cumLen[pointCount - 1]
        val actualSteps = if (pointCount == 1 || totalLen <= 1e-6f) 1 else steps.coerceIn(1, 128)
        var prevX = pointsXyz[0]
        var prevY = pointsXyz[1]
        var prevZ = pointsXyz[2]

        for (s in 0 until actualSteps) {
            val tNorm = if (actualSteps <= 1) 0f else s.toFloat() / (actualSteps - 1).toFloat()
            val targetDist = tNorm * totalLen
            var cx = pointsXyz[0]
            var cy = pointsXyz[1]
            var cz = pointsXyz[2]
            if (pointCount > 1 && totalLen > 1e-6f) {
                var seg = 0
                while (seg + 1 < pointCount - 1 && cumLen[seg + 1] < targetDist) seg++
                val d0 = cumLen[seg]
                val d1 = cumLen[seg + 1]
                val u = ((targetDist - d0) / max(1e-6f, d1 - d0)).coerceIn(0f, 1f)
                val i0 = seg * 3
                val i1 = (seg + 1) * 3
                cx = pointsXyz[i0] + (pointsXyz[i1] - pointsXyz[i0]) * u
                cy = pointsXyz[i0 + 1] + (pointsXyz[i1 + 1] - pointsXyz[i0 + 1]) * u
                cz = pointsXyz[i0 + 2] + (pointsXyz[i1 + 2] - pointsXyz[i0 + 2]) * u
            }
            val dx = cx - prevX
            val dy = cy - prevY
            val dz = cz - prevZ
            prevX = cx; prevY = cy; prevZ = cz

            val origPos = positions.copyOf()
            val origNorm = normals.copyOf()
            stepTouched.fill(false)
            val stepAff = fallbackApplyDab(
                positions, origPos, origNorm, vc, indices, brush,
                cx, cy, cz, dx, dy, dz,
                radius, strength, subtract, mirrorX, mirrorY, mirrorZ,
                stepTouched
            )
            if (stepAff > 0) {
                for (v in 0 until vc) {
                    if (stepTouched[v]) allTouched[v] = true
                }
                recomputeLocalNormals(positions, normals, vc, indices, stepTouched)
            }
        }
        return allTouched.count { it }
    }

    private fun fallbackApplyDab(
        positions: FloatArray,
        origPos: FloatArray,
        origNorm: FloatArray,
        vc: Int,
        indices: IntArray,
        brush: SculptBrush,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        radius: Float,
        strength: Float,
        subtract: Boolean,
        mirrorX: Boolean,
        mirrorY: Boolean,
        mirrorZ: Boolean,
        touchedOut: BooleanArray
    ): Int {
        val safeRadius = radius.coerceIn(0.02f, 8.0f)
        val radiusSq = safeRadius * safeRadius
        val safeStrength = strength.coerceIn(0.01f, 1.0f)
        val sign = if (subtract) -1f else 1f
        val dabs = buildSymmetryDabs(cx, cy, cz, dx, dy, dz, mirrorX, mirrorY, mirrorZ)
        val dabCount = dabs.size

        val avgPos = Array(dabCount) { Vec3.ZERO }
        val avgNorm = Array(dabCount) { Vec3(0f, 1f, 0f) }
        val needsPlaneStats = brush == SculptBrush.DRAW || brush == SculptBrush.CLAY ||
            brush == SculptBrush.CREASE || brush == SculptBrush.FLATTEN

        if (needsPlaneStats) {
            val sumPx = FloatArray(dabCount)
            val sumPy = FloatArray(dabCount)
            val sumPz = FloatArray(dabCount)
            val sumNx = FloatArray(dabCount)
            val sumNy = FloatArray(dabCount)
            val sumNz = FloatArray(dabCount)
            val hitCounts = IntArray(dabCount)
            for (v in 0 until vc) {
                val v3 = v * 3
                val vx = origPos[v3]; val vy = origPos[v3 + 1]; val vz = origPos[v3 + 2]
                val nx = origNorm[v3]; val ny = origNorm[v3 + 1]; val nz = origNorm[v3 + 2]
                for (d in 0 until dabCount) {
                    val dab = dabs[d]
                    val ex = vx - dab.cx; val ey = vy - dab.cy; val ez = vz - dab.cz
                    if (ex * ex + ey * ey + ez * ez < radiusSq) {
                        sumPx[d] += vx; sumPy[d] += vy; sumPz[d] += vz
                        sumNx[d] += nx; sumNy[d] += ny; sumNz[d] += nz
                        hitCounts[d]++
                    }
                }
            }
            for (d in 0 until dabCount) {
                if (hitCounts[d] > 0) {
                    val inv = 1f / hitCounts[d].toFloat()
                    avgPos[d] = Vec3(sumPx[d] * inv, sumPy[d] * inv, sumPz[d] * inv)
                    avgNorm[d] = normalizeSafe(sumNx[d], sumNy[d], sumNz[d])
                } else {
                    val dab = dabs[d]
                    avgPos[d] = Vec3(dab.cx, dab.cy, dab.cz)
                    avgNorm[d] = normalizeSafe(dab.cx, dab.cy, dab.cz)
                }
            }
        }

        // Sparse Laplacian smooth neighbor accumulator
        var smoothSlot: IntArray? = null
        var smoothSx: FloatArray? = null
        var smoothSy: FloatArray? = null
        var smoothSz: FloatArray? = null
        var smoothDeg: IntArray? = null
        if (brush == SculptBrush.SMOOTH && indices.size >= 3) {
            val slots = IntArray(vc) { -1 }
            var slotCount = 0
            for (v in 0 until vc) {
                val v3 = v * 3
                val vx = origPos[v3]; val vy = origPos[v3 + 1]; val vz = origPos[v3 + 2]
                for (d in 0 until dabCount) {
                    val dab = dabs[d]
                    val ex = vx - dab.cx; val ey = vy - dab.cy; val ez = vz - dab.cz
                    if (ex * ex + ey * ey + ez * ez < radiusSq) {
                        slots[v] = slotCount++
                        break
                    }
                }
            }
            if (slotCount > 0) {
                val sx = FloatArray(slotCount)
                val sy = FloatArray(slotCount)
                val sz = FloatArray(slotCount)
                val deg = IntArray(slotCount)
                val nbrLists = Array(slotCount) { ArrayList<Int>(8) }
                fun addNbr(s: Int, nbr: Int) {
                    val list = nbrLists[s]
                    if (list.size < 16 && list.contains(nbr)) return
                    if (list.size < 16) list.add(nbr)
                    val n3 = nbr * 3
                    sx[s] += origPos[n3]
                    sy[s] += origPos[n3 + 1]
                    sz[s] += origPos[n3 + 2]
                    deg[s]++
                }
                var t = 0
                while (t + 2 < indices.size) {
                    val a = indices[t]; val b = indices[t + 1]; val c = indices[t + 2]
                    if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                        if (slots[a] >= 0) { addNbr(slots[a], b); addNbr(slots[a], c) }
                        if (slots[b] >= 0) { addNbr(slots[b], a); addNbr(slots[b], c) }
                        if (slots[c] >= 0) { addNbr(slots[c], a); addNbr(slots[c], b) }
                    }
                    t += 3
                }
                smoothSlot = slots
                smoothSx = sx; smoothSy = sy; smoothSz = sz; smoothDeg = deg
            }
        }

        val baseStep = 0.08f * safeRadius
        var affected = 0

        for (v in 0 until vc) {
            val v3 = v * 3
            val vx = origPos[v3]; val vy = origPos[v3 + 1]; val vz = origPos[v3 + 2]
            val vNorm = normalizeSafe(origNorm[v3], origNorm[v3 + 1], origNorm[v3 + 2])
            var accDx = 0f; var accDy = 0f; var accDz = 0f
            var hits = 0

            for (d in 0 until dabCount) {
                val dab = dabs[d]
                val ex = vx - dab.cx; val ey = vy - dab.cy; val ez = vz - dab.cz
                val distSq = ex * ex + ey * ey + ez * ez
                if (distSq >= radiusSq) continue
                val w = smoothstepFalloff(distSq, radiusSq) * safeStrength
                if (w <= 1e-6f) continue

                var ox = 0f; var oy = 0f; var oz = 0f
                when (brush) {
                    SculptBrush.DRAW -> {
                        val disp = baseStep * w * sign
                        ox = avgNorm[d].x * disp; oy = avgNorm[d].y * disp; oz = avgNorm[d].z * disp
                    }
                    SculptBrush.CLAY -> {
                        val planeOffset = baseStep * sign
                        val tx = avgPos[d].x + avgNorm[d].x * planeOffset
                        val ty = avgPos[d].y + avgNorm[d].y * planeOffset
                        val tz = avgPos[d].z + avgNorm[d].z * planeOffset
                        val distToPlane = (vx - tx) * avgNorm[d].x + (vy - ty) * avgNorm[d].y + (vz - tz) * avgNorm[d].z
                        val move = -distToPlane * (w * 0.85f).coerceIn(0f, 1f) + baseStep * 0.35f * w * sign
                        ox = avgNorm[d].x * move; oy = avgNorm[d].y * move; oz = avgNorm[d].z * move
                    }
                    SculptBrush.GRAB -> {
                        ox = dab.dx * w; oy = dab.dy * w; oz = dab.dz * w
                    }
                    SculptBrush.INFLATE -> {
                        val disp = baseStep * w * sign
                        ox = vNorm.x * disp; oy = vNorm.y * disp; oz = vNorm.z * disp
                    }
                    SculptBrush.SMOOTH -> {
                        val slot = smoothSlot?.get(v) ?: -1
                        if (slot >= 0 && smoothDeg!![slot] > 0) {
                            val inv = 1f / smoothDeg[slot].toFloat()
                            val smW = (w * 0.65f).coerceIn(0f, 0.9f)
                            ox = (smoothSx!![slot] * inv - vx) * smW
                            oy = (smoothSy!![slot] * inv - vy) * smW
                            oz = (smoothSz!![slot] * inv - vz) * smW
                        }
                    }
                    SculptBrush.PINCH -> {
                        val pull = (w * 0.40f).coerceIn(0f, 0.75f) * sign
                        ox = (dab.cx - vx) * pull; oy = (dab.cy - vy) * pull; oz = (dab.cz - vz) * pull
                    }
                    SculptBrush.CREASE -> {
                        val t = 1f - (distSq / radiusSq)
                        val sharpW = t * t * t * safeStrength
                        val pinchPull = (sharpW * 0.42f).coerceIn(0f, 0.72f)
                        val carve = -baseStep * 1.15f * sharpW * sign
                        ox = (dab.cx - vx) * pinchPull + avgNorm[d].x * carve
                        oy = (dab.cy - vy) * pinchPull + avgNorm[d].y * carve
                        oz = (dab.cz - vz) * pinchPull + avgNorm[d].z * carve
                    }
                    SculptBrush.FLATTEN -> {
                        val distToPlane = (vx - avgPos[d].x) * avgNorm[d].x +
                            (vy - avgPos[d].y) * avgNorm[d].y +
                            (vz - avgPos[d].z) * avgNorm[d].z
                        val proj = -distToPlane * (w * 0.85f).coerceIn(0f, 0.95f)
                        ox = avgNorm[d].x * proj; oy = avgNorm[d].y * proj; oz = avgNorm[d].z * proj
                    }
                }
                if (ox.isFinite() && oy.isFinite() && oz.isFinite()) {
                    accDx += ox; accDy += oy; accDz += oz
                    hits++
                }
            }
            if (hits > 0) {
                val scale = if (hits > 1) 1f / hits.toFloat() else 1f
                val nx = vx + accDx * scale
                val ny = vy + accDy * scale
                val nz = vz + accDz * scale
                if (nx.isFinite() && ny.isFinite() && nz.isFinite()) {
                    positions[v3] = nx; positions[v3 + 1] = ny; positions[v3 + 2] = nz
                    touchedOut[v] = true
                    affected++
                }
            }
        }
        return affected
    }

    private fun recomputeLocalNormals(
        positions: FloatArray,
        normals: FloatArray,
        vc: Int,
        indices: IntArray,
        touched: BooleanArray
    ) {
        if (indices.size < 3) return
        val dirty = BooleanArray(vc)
        var t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]; val b = indices[t + 1]; val c = indices[t + 2]
            if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                if (touched[a] || touched[b] || touched[c]) {
                    dirty[a] = true; dirty[b] = true; dirty[c] = true
                }
            }
            t += 3
        }
        for (v in 0 until vc) {
            if (dirty[v]) {
                val v3 = v * 3
                normals[v3] = 0f; normals[v3 + 1] = 0f; normals[v3 + 2] = 0f
            }
        }
        t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]; val b = indices[t + 1]; val c = indices[t + 2]
            if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                val da = dirty[a]; val db = dirty[b]; val dc = dirty[c]
                if (da || db || dc) {
                    val a3 = a * 3; val b3 = b * 3; val c3 = c * 3
                    val abx = positions[b3] - positions[a3]
                    val aby = positions[b3 + 1] - positions[a3 + 1]
                    val abz = positions[b3 + 2] - positions[a3 + 2]
                    val acx = positions[c3] - positions[a3]
                    val acy = positions[c3 + 1] - positions[a3 + 1]
                    val acz = positions[c3 + 2] - positions[a3 + 2]
                    val fnx = aby * acz - abz * acy
                    val fny = abz * acx - abx * acz
                    val fnz = abx * acy - aby * acx
                    if (fnx.isFinite() && fny.isFinite() && fnz.isFinite()) {
                        if (da) { normals[a3] += fnx; normals[a3 + 1] += fny; normals[a3 + 2] += fnz }
                        if (db) { normals[b3] += fnx; normals[b3 + 1] += fny; normals[b3 + 2] += fnz }
                        if (dc) { normals[c3] += fnx; normals[c3 + 1] += fny; normals[c3 + 2] += fnz }
                    }
                }
            }
            t += 3
        }
        for (v in 0 until vc) {
            if (!dirty[v]) continue
            val v3 = v * 3
            val n = normalizeSafe(normals[v3], normals[v3 + 1], normals[v3 + 2])
            normals[v3] = n.x; normals[v3 + 1] = n.y; normals[v3 + 2] = n.z
        }
    }
}
