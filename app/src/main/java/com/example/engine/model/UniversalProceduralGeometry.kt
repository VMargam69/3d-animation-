package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% clean-room, universal procedural geometry builders and semantic region modifiers:
 * - 2D sketch to watertight 3D extrusion with hole bridging, ear-clipping, and optional chamfer bevel
 * - Surface of revolution with automatic end-capping and outward winding
 * - Twist-free parallel-transport (rotation-minimizing frame) 3D sweep
 * - Parametric spur gear (with optional bore hole)
 * - Watertight helical V-thread ridge on solid core
 * - Normal/height-based semantic region bevel and inset modifiers
 */
object UniversalProceduralGeometry {

    const val MAX_POLY_VERTS = 256
    private const val MAX_INTERNAL_EXTRUDE_VERTS = 512
    const val MIN_SEGMENTS = 8
    const val MAX_SEGMENTS = 48
    const val MIN_TEETH = 6
    const val MAX_TEETH = 96
    const val MIN_TURNS = 1
    const val MAX_TURNS = 24
    private const val EPS = 1e-6f

    private class MeshBuilder {
        private val verts = ArrayList<Float>()
        private val norms = ArrayList<Float>()
        private val uvs = ArrayList<Float>()
        private val indices = ArrayList<Int>()

        fun addVert(p: Vec3, n: Vec3, u: Float, v: Float): Int {
            val idx = verts.size / 3
            verts.add(if (p.x.isFinite()) p.x else 0f)
            verts.add(if (p.y.isFinite()) p.y else 0f)
            verts.add(if (p.z.isFinite()) p.z else 0f)
            norms.add(if (n.x.isFinite()) n.x else 0f)
            norms.add(if (n.y.isFinite()) n.y else 1f)
            norms.add(if (n.z.isFinite()) n.z else 0f)
            uvs.add(if (u.isFinite()) u else 0f)
            uvs.add(if (v.isFinite()) v else 0f)
            return idx
        }

        fun addTri(a: Int, b: Int, c: Int) {
            if (a == b || b == c || c == a) return
            indices.add(a)
            indices.add(b)
            indices.add(c)
        }

        fun addQuad(a: Int, b: Int, c: Int, d: Int) {
            addTri(a, b, c)
            addTri(a, c, d)
        }

        fun addFlatTri(a: Vec3, b: Vec3, c: Vec3, uvA: Pair<Float, Float>, uvB: Pair<Float, Float>, uvC: Pair<Float, Float>) {
            val n = normalizeSafe(cross(sub(b, a), sub(c, a)), Vec3(0f, 1f, 0f))
            val ia = addVert(a, n, uvA.first, uvA.second)
            val ib = addVert(b, n, uvB.first, uvB.second)
            val ic = addVert(c, n, uvC.first, uvC.second)
            addTri(ia, ib, ic)
        }

        fun addFlatQuad(
            a: Vec3, b: Vec3, c: Vec3, d: Vec3,
            uvA: Pair<Float, Float>, uvB: Pair<Float, Float>, uvC: Pair<Float, Float>, uvD: Pair<Float, Float>
        ) {
            val n = normalizeSafe(cross(sub(b, a), sub(c, a)), Vec3(0f, 1f, 0f))
            val ia = addVert(a, n, uvA.first, uvA.second)
            val ib = addVert(b, n, uvB.first, uvB.second)
            val ic = addVert(c, n, uvC.first, uvC.second)
            val id = addVert(d, n, uvD.first, uvD.second)
            addQuad(ia, ib, ic, id)
        }

        fun build(recomputeSmooth: Boolean = false): MeshData {
            val vArr = verts.toFloatArray()
            val nArr = norms.toFloatArray()
            val uArr = uvs.toFloatArray()
            val iArr = indices.toIntArray()
            if (recomputeSmooth && vArr.isNotEmpty() && iArr.isNotEmpty()) {
                val mesh = MeshData(vArr, nArr, uArr, iArr)
                return recomputeSmoothNormals(mesh)
            }
            return MeshData(vArr, nArr, uArr, iArr)
        }

        fun triCount(): Int = indices.size / 3
    }

    // -------------------------------------------------------------------------
    // 1. 2D Sketch -> Watertight 3D Extrude (holes + ear-clipping + bevel)
    // -------------------------------------------------------------------------

    fun extrudePolygon2D(
        outer: List<Pair<Float, Float>>,
        depth: Float,
        holes: List<List<Pair<Float, Float>>> = emptyList(),
        bevel: Float = 0f
    ): MeshData = extrudePolygon2DInternal(outer, depth, holes, bevel, MAX_POLY_VERTS)

    private fun extrudePolygon2DInternal(
        outer: List<Pair<Float, Float>>,
        depth: Float,
        holes: List<List<Pair<Float, Float>>>,
        bevel: Float,
        maxRingVerts: Int
    ): MeshData {
        val cleanOuterRaw = sanitizeRing(outer, maxRingVerts)
        if (cleanOuterRaw.size < 3) {
            return PrimitiveMeshFactory.createCube(max(0.05f, depth))
        }
        val outerCCW = ensureWinding(cleanOuterRaw, wantCCW = true)
        val cleanHolesCW = holes.mapNotNull { h ->
            val sh = sanitizeRing(h, maxRingVerts)
            if (sh.size >= 3) ensureWinding(sh, wantCCW = false) else null
        }

        val d = max(0.004f, if (depth.isFinite()) depth else 0.2f)
        val minEdgeOuter = minEdgeLength(outerCCW)
        val minEdgeHole = cleanHolesCW.minOfOrNull { minEdgeLength(it) } ?: minEdgeOuter
        val maxSafeBevel = min(d * 0.25f, min(minEdgeOuter, minEdgeHole) * 0.28f)
        val b = if (bevel.isFinite() && bevel > 1e-4f) min(bevel, maxSafeBevel) else 0f

        val capOuter = if (b > 1e-4f) offsetRingXZ(outerCCW, -b) else outerCCW
        val capHoles = if (b > 1e-4f) cleanHolesCW.map { offsetRingXZ(it, -b) } else cleanHolesCW

        val mergedCapPoly = if (capHoles.isEmpty()) capOuter else bridgeHoles(capOuter, capHoles)
        val capTris = earClipTriangulate(mergedCapPoly)
        if (capTris.isEmpty()) {
            return PrimitiveMeshFactory.createCube(d)
        }

        val bounds = bounds2D(outerCCW)
        val spanX = max(1e-4f, bounds.maxX - bounds.minX)
        val spanZ = max(1e-4f, bounds.maxZ - bounds.minZ)
        fun uvXZ(p: Pair<Float, Float>): Pair<Float, Float> =
            ((p.first - bounds.minX) / spanX) to ((p.second - bounds.minZ) / spanZ)

        val mb = MeshBuilder()

        // Top cap (+Y at y = d)
        for (tri in capTris) {
            val a = mergedCapPoly[tri.first]
            val c = mergedCapPoly[tri.third]
            val bv = mergedCapPoly[tri.second]
            val va = Vec3(a.first, d, a.second)
            val vb = Vec3(bv.first, d, bv.second)
            val vc = Vec3(c.first, d, c.second)
            // Ensure +Y winding
            val crossY = crossY2D(a, bv, c)
            if (crossY >= 0f) {
                mb.addFlatTri(va, vb, vc, uvXZ(a), uvXZ(bv), uvXZ(c))
            } else {
                mb.addFlatTri(va, vc, vb, uvXZ(a), uvXZ(c), uvXZ(bv))
            }
        }

        // Bottom cap (-Y at y = 0)
        for (tri in capTris) {
            val a = mergedCapPoly[tri.first]
            val bv = mergedCapPoly[tri.second]
            val c = mergedCapPoly[tri.third]
            val va = Vec3(a.first, 0f, a.second)
            val vb = Vec3(bv.first, 0f, bv.second)
            val vc = Vec3(c.first, 0f, c.second)
            val crossY = crossY2D(a, bv, c)
            if (crossY >= 0f) {
                mb.addFlatTri(va, vc, vb, uvXZ(a), uvXZ(c), uvXZ(bv))
            } else {
                mb.addFlatTri(va, vb, vc, uvXZ(a), uvXZ(bv), uvXZ(c))
            }
        }

        fun emitWallStrip(ringBot: List<Pair<Float, Float>>, ringTop: List<Pair<Float, Float>>, yBot: Float, yTop: Float) {
            val n = min(ringBot.size, ringTop.size)
            var uAcc = 0f
            for (i in 0 until n) {
                val j = (i + 1) % n
                val a = ringBot[i]
                val bv = ringBot[j]
                val c = ringTop[j]
                val dv = ringTop[i]
                val segLen = hypot(bv.first - a.first, bv.second - a.second)
                val uNext = uAcc + segLen
                mb.addFlatQuad(
                    Vec3(a.first, yBot, a.second),
                    Vec3(bv.first, yBot, bv.second),
                    Vec3(c.first, yTop, c.second),
                    Vec3(dv.first, yTop, dv.second),
                    uAcc to (yBot / d),
                    uNext to (yBot / d),
                    uNext to (yTop / d),
                    uAcc to (yTop / d)
                )
                uAcc = uNext
            }
        }

        if (b > 1e-4f) {
            emitWallStrip(capOuter, outerCCW, 0f, b)
            emitWallStrip(outerCCW, outerCCW, b, d - b)
            emitWallStrip(outerCCW, capOuter, d - b, d)
            for (hIdx in cleanHolesCW.indices) {
                emitWallStrip(capHoles[hIdx], cleanHolesCW[hIdx], 0f, b)
                emitWallStrip(cleanHolesCW[hIdx], cleanHolesCW[hIdx], b, d - b)
                emitWallStrip(cleanHolesCW[hIdx], capHoles[hIdx], d - b, d)
            }
        } else {
            emitWallStrip(outerCCW, outerCCW, 0f, d)
            for (h in cleanHolesCW) {
                emitWallStrip(h, h, 0f, d)
            }
        }

        return ensureOutwardWinding(mb.build(recomputeSmooth = false))
    }

    // -------------------------------------------------------------------------
    // 2. Watertight Surface of Revolution
    // -------------------------------------------------------------------------

    fun buildRevolve(profileRY: List<Pair<Float, Float>>, segments: Int = 24): MeshData {
        val segs = segments.coerceIn(MIN_SEGMENTS, MAX_SEGMENTS)
        val clean = profileRY
            .take(MAX_POLY_VERTS)
            .filter { it.first.isFinite() && it.second.isFinite() }
            .map { max(0f, it.first) to it.second }
        if (clean.size < 2) {
            return PrimitiveMeshFactory.createCylinder(0.4f, 0.4f, 1.0f, segs)
        }

        val verts = ArrayList<Vec3>()
        val uvs = ArrayList<Pair<Float, Float>>()
        val tris = ArrayList<Triple<Int, Int, Int>>()

        val ringIndices = ArrayList<IntArray>(clean.size)
        val poleIndex = IntArray(clean.size) { -1 }

        for (i in clean.indices) {
            val (r, y) = clean[i]
            val v = i.toFloat() / max(1, clean.size - 1).toFloat()
            if (r <= 1e-4f) {
                val pIdx = verts.size
                verts.add(Vec3(0f, y, 0f))
                uvs.add(0.5f to v)
                poleIndex[i] = pIdx
                ringIndices.add(IntArray(0))
            } else {
                val ring = IntArray(segs)
                for (s in 0 until segs) {
                    val ang = (2.0 * PI * s.toDouble() / segs.toDouble()).toFloat()
                    val x = cos(ang) * r
                    val z = sin(ang) * r
                    ring[s] = verts.size
                    verts.add(Vec3(x, y, z))
                    uvs.add((s.toFloat() / segs.toFloat()) to v)
                }
                ringIndices.add(ring)
            }
        }

        // Auto-cap open ends when r > 1e-4f
        if (clean.first().first > 1e-4f) {
            val cIdx = verts.size
            val y0 = clean.first().second
            verts.add(Vec3(0f, y0, 0f))
            uvs.add(0.5f to 0f)
            val r0 = ringIndices.first()
            for (s in 0 until segs) {
                val sNext = (s + 1) % segs
                tris.add(Triple(cIdx, r0[s], r0[sNext]))
            }
        }

        for (i in 0 until clean.size - 1) {
            val pA = poleIndex[i]
            val pB = poleIndex[i + 1]
            val rA = ringIndices[i]
            val rB = ringIndices[i + 1]
            when {
                pA >= 0 && pB >= 0 -> continue
                pA >= 0 -> {
                    for (s in 0 until segs) {
                        val sNext = (s + 1) % segs
                        tris.add(Triple(pA, rB[sNext], rB[s]))
                    }
                }
                pB >= 0 -> {
                    for (s in 0 until segs) {
                        val sNext = (s + 1) % segs
                        tris.add(Triple(rA[s], rA[sNext], pB))
                    }
                }
                else -> {
                    for (s in 0 until segs) {
                        val sNext = (s + 1) % segs
                        tris.add(Triple(rA[s], rA[sNext], rB[sNext]))
                        tris.add(Triple(rA[s], rB[sNext], rB[s]))
                    }
                }
            }
        }

        if (clean.last().first > 1e-4f) {
            val cIdx = verts.size
            val y1 = clean.last().second
            verts.add(Vec3(0f, y1, 0f))
            uvs.add(0.5f to 1f)
            val rN = ringIndices.last()
            for (s in 0 until segs) {
                val sNext = (s + 1) % segs
                tris.add(Triple(cIdx, rN[sNext], rN[s]))
            }
        }

        val vArr = FloatArray(verts.size * 3)
        val uArr = FloatArray(verts.size * 2)
        for (i in verts.indices) {
            vArr[i * 3] = verts[i].x
            vArr[i * 3 + 1] = verts[i].y
            vArr[i * 3 + 2] = verts[i].z
            uArr[i * 2] = uvs[i].first
            uArr[i * 2 + 1] = uvs[i].second
        }
        val iArr = IntArray(tris.size * 3)
        for (t in tris.indices) {
            iArr[t * 3] = tris[t].first
            iArr[t * 3 + 1] = tris[t].second
            iArr[t * 3 + 2] = tris[t].third
        }
        val mesh = ensureOutwardWinding(MeshData(vArr, FloatArray(vArr.size), uArr, iArr))
        return recomputeSmoothNormals(mesh)
    }

    // -------------------------------------------------------------------------
    // 3. Twist-Free Parallel Transport 3D Sweep
    // -------------------------------------------------------------------------

    fun buildSweep(
        profile2D: List<Pair<Float, Float>>,
        path3D: List<Vec3>,
        closed: Boolean = false
    ): MeshData {
        val cleanProfRaw = sanitizeRing(profile2D, MAX_POLY_VERTS)
        val cleanPath = ArrayList<Vec3>()
        for (pt in path3D.take(MAX_POLY_VERTS)) {
            if (!pt.x.isFinite() || !pt.y.isFinite() || !pt.z.isFinite()) continue
            if (cleanPath.isEmpty() || dist(cleanPath.last(), pt) > 1e-4f) {
                cleanPath.add(pt)
            }
        }
        if (closed && cleanPath.size >= 3 && dist(cleanPath.first(), cleanPath.last()) < 1e-4f) {
            cleanPath.removeAt(cleanPath.lastIndex)
        }
        if (cleanProfRaw.size < 3 || cleanPath.size < 2) {
            return PrimitiveMeshFactory.createCylinder(0.1f, 0.1f, 1.0f, 16)
        }
        val prof = ensureWinding(cleanProfRaw, wantCCW = true)
        val m = prof.size
        val k = cleanPath.size

        // Tangents
        val tangents = Array(k) { i ->
            val raw = when {
                closed -> sub(cleanPath[(i + 1) % k], cleanPath[(i - 1 + k) % k])
                i == 0 -> sub(cleanPath[1], cleanPath[0])
                i == k - 1 -> sub(cleanPath[k - 1], cleanPath[k - 2])
                else -> add(
                    normalizeSafe(sub(cleanPath[i], cleanPath[i - 1]), Vec3(0f, 1f, 0f)),
                    normalizeSafe(sub(cleanPath[i + 1], cleanPath[i]), Vec3(0f, 1f, 0f))
                )
            }
            normalizeSafe(raw, Vec3(0f, 1f, 0f))
        }

        // Initial orthonormal frame
        val t0 = tangents[0]
        val upHint = if (abs(t0.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val normals = Array(k) { Vec3(1f, 0f, 0f) }
        val binormals = Array(k) { Vec3(0f, 0f, 1f) }
        normals[0] = normalizeSafe(cross(upHint, t0), Vec3(1f, 0f, 0f))
        binormals[0] = normalizeSafe(cross(t0, normals[0]), Vec3(0f, 0f, 1f))

        // Parallel transport (rotation-minimizing frames)
        for (i in 1 until k) {
            val prevT = tangents[i - 1]
            val curT = tangents[i]
            val nRot = rotateVectorMinAngle(normals[i - 1], prevT, curT)
            val nOrtho = sub(nRot, scale(curT, dot(nRot, curT)))
            normals[i] = normalizeSafe(nOrtho, normals[i - 1])
            binormals[i] = normalizeSafe(cross(curT, normals[i]), binormals[i - 1])
        }

        if (closed && k >= 3) {
            val nEnd = rotateVectorMinAngle(normals[k - 1], tangents[k - 1], tangents[0])
            val cosA = dot(nEnd, normals[0]).coerceIn(-1f, 1f)
            val sinA = dot(cross(nEnd, normals[0]), tangents[0])
            val twist = kotlin.math.atan2(sinA, cosA)
            if (abs(twist) > 1e-4f) {
                for (i in 1 until k) {
                    val theta = twist * (i.toFloat() / k.toFloat())
                    val c = cos(theta)
                    val s = sin(theta)
                    val nNew = add(scale(normals[i], c), scale(binormals[i], s))
                    normals[i] = normalizeSafe(nNew, normals[i])
                    binormals[i] = normalizeSafe(cross(tangents[i], normals[i]), binormals[i])
                }
            }
        }

        val ringVerts = Array(k) { i ->
            val p = cleanPath[i]
            val n = normals[i]
            val b = binormals[i]
            Array(m) { j ->
                val (px, pz) = prof[j]
                add(p, add(scale(n, px), scale(b, pz)))
            }
        }

        val mb = MeshBuilder()
        val ringCount = if (closed) k else k - 1
        for (i in 0 until ringCount) {
            val jRing = (i + 1) % k
            val v0 = i.toFloat() / max(1, ringCount).toFloat()
            val v1 = (i + 1).toFloat() / max(1, ringCount).toFloat()
            for (pIdx in 0 until m) {
                val pNext = (pIdx + 1) % m
                val u0 = pIdx.toFloat() / m.toFloat()
                val u1 = (pIdx + 1).toFloat() / m.toFloat()
                val a = ringVerts[i][pIdx]
                val bv = ringVerts[i][pNext]
                val c = ringVerts[jRing][pNext]
                val dv = ringVerts[jRing][pIdx]
                mb.addFlatQuad(a, bv, c, dv, u0 to v0, u1 to v0, u1 to v1, u0 to v1)
            }
        }

        if (!closed) {
            val capTris = earClipTriangulate(prof)
            val bounds = bounds2D(prof)
            val sx = max(1e-4f, bounds.maxX - bounds.minX)
            val sz = max(1e-4f, bounds.maxZ - bounds.minZ)
            fun uv(pt: Pair<Float, Float>) = ((pt.first - bounds.minX) / sx) to ((pt.second - bounds.minZ) / sz)
            // Start cap
            for (tri in capTris) {
                val a = ringVerts[0][tri.first]
                val bv = ringVerts[0][tri.second]
                val c = ringVerts[0][tri.third]
                mb.addFlatTri(a, c, bv, uv(prof[tri.first]), uv(prof[tri.third]), uv(prof[tri.second]))
            }
            // End cap
            val last = k - 1
            for (tri in capTris) {
                val a = ringVerts[last][tri.first]
                val bv = ringVerts[last][tri.second]
                val c = ringVerts[last][tri.third]
                mb.addFlatTri(a, bv, c, uv(prof[tri.first]), uv(prof[tri.second]), uv(prof[tri.third]))
            }
        }

        val mesh = ensureOutwardWinding(mb.build(recomputeSmooth = false))
        return recomputeSmoothNormals(mesh)
    }

    // -------------------------------------------------------------------------
    // 4. Parametric Spur Gear (with optional circular bore hole)
    // -------------------------------------------------------------------------

    fun buildSpurGear(
        teeth: Int = 16,
        module: Float = 0.05f,
        height: Float = 0.12f,
        bore: Float = 0.0f
    ): MeshData {
        val z = teeth.coerceIn(MIN_TEETH, MAX_TEETH)
        val m = max(0.002f, if (module.isFinite()) module else 0.05f)
        val h = max(0.005f, if (height.isFinite()) height else 0.12f)
        val pitchR = m * z.toFloat() * 0.5f
        val rAdd = pitchR + m
        val rDed = max(m * 0.5f, pitchR - 1.25f * m)

        val outer = ArrayList<Pair<Float, Float>>(z * 4)
        val step = (2.0 * PI / z.toDouble()).toFloat()
        for (i in 0 until z) {
            val baseAng = i * step
            val a0 = baseAng + step * 0.10f
            val a1 = baseAng + step * 0.24f
            val a2 = baseAng + step * 0.52f
            val a3 = baseAng + step * 0.66f
            outer.add((cos(a0) * rDed) to (sin(a0) * rDed))
            outer.add((cos(a1) * rAdd) to (sin(a1) * rAdd))
            outer.add((cos(a2) * rAdd) to (sin(a2) * rAdd))
            outer.add((cos(a3) * rDed) to (sin(a3) * rDed))
        }

        val holes = if (bore.isFinite() && bore > 0.001f && bore < rDed * 0.85f) {
            val bSegs = 24
            val hole = ArrayList<Pair<Float, Float>>(bSegs)
            for (s in 0 until bSegs) {
                val ang = (2.0 * PI * s.toDouble() / bSegs.toDouble()).toFloat()
                hole.add((cos(ang) * bore) to (sin(ang) * bore))
            }
            listOf(hole)
        } else {
            emptyList()
        }

        return extrudePolygon2DInternal(outer, h, holes, bevel = 0f, maxRingVerts = MAX_INTERNAL_EXTRUDE_VERTS)
    }

    // -------------------------------------------------------------------------
    // 5. Watertight Helical V-Thread Ridge on Solid Core
    // -------------------------------------------------------------------------

    fun buildHelicalThread(
        rMinor: Float = 0.08f,
        rMajor: Float = 0.10f,
        pitch: Float = 0.04f,
        turns: Int = 6,
        segments: Int = 24
    ): MeshData {
        val segs = segments.coerceIn(MIN_SEGMENTS, MAX_SEGMENTS)
        val nTurns = turns.coerceIn(MIN_TURNS, MAX_TURNS)
        val rMin = max(0.002f, if (rMinor.isFinite()) rMinor else 0.08f)
        val rMaj = max(rMin + 0.002f, if (rMajor.isFinite()) rMajor else rMin + 0.02f)
        val p = max(0.004f, if (pitch.isFinite()) pitch else 0.04f)
        val totalH = nTurns * p
        val subPerTurn = 4
        val rows = nTurns * subPerTurn
        val fadeH = p * 0.18f

        val verts = ArrayList<Vec3>((rows + 1) * segs + 2)
        val uvs = ArrayList<Pair<Float, Float>>((rows + 1) * segs + 2)
        val indices = ArrayList<Int>(rows * segs * 6 + segs * 6)

        val rings = Array(rows + 1) { IntArray(segs) }
        for (ry in 0..rows) {
            val v = ry.toFloat() / rows.toFloat()
            val y = v * totalH
            val endFade = when {
                y < fadeH -> (y / fadeH).coerceIn(0f, 1f)
                y > totalH - fadeH -> ((totalH - y) / fadeH).coerceIn(0f, 1f)
                else -> 1f
            }
            for (s in 0 until segs) {
                val u = s.toFloat() / segs.toFloat()
                val ang = (2.0 * PI * u.toDouble()).toFloat()
                val phase = ((y / p) - u) - kotlin.math.floor((y / p) - u)
                val triWave = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
                val r = rMin + (rMaj - rMin) * triWave * endFade
                rings[ry][s] = verts.size
                verts.add(Vec3(cos(ang) * r, y, sin(ang) * r))
                uvs.add(u to v)
            }
        }

        // Side wall quads
        for (ry in 0 until rows) {
            for (s in 0 until segs) {
                val sNext = (s + 1) % segs
                val a = rings[ry][s]
                val bv = rings[ry][sNext]
                val c = rings[ry + 1][sNext]
                val dv = rings[ry + 1][s]
                indices.add(a); indices.add(c); indices.add(bv)
                indices.add(a); indices.add(dv); indices.add(c)
            }
        }

        // Bottom cap (-Y)
        val botCenter = verts.size
        verts.add(Vec3(0f, 0f, 0f))
        uvs.add(0.5f to 0f)
        for (s in 0 until segs) {
            val sNext = (s + 1) % segs
            indices.add(botCenter); indices.add(rings[0][s]); indices.add(rings[0][sNext])
        }

        // Top cap (+Y)
        val topCenter = verts.size
        verts.add(Vec3(0f, totalH, 0f))
        uvs.add(0.5f to 1f)
        for (s in 0 until segs) {
            val sNext = (s + 1) % segs
            indices.add(topCenter); indices.add(rings[rows][sNext]); indices.add(rings[rows][s])
        }

        val vArr = FloatArray(verts.size * 3)
        val uArr = FloatArray(verts.size * 2)
        for (i in verts.indices) {
            vArr[i * 3] = verts[i].x
            vArr[i * 3 + 1] = verts[i].y
            vArr[i * 3 + 2] = verts[i].z
            uArr[i * 2] = uvs[i].first
            uArr[i * 2 + 1] = uvs[i].second
        }
        val mesh = ensureOutwardWinding(MeshData(vArr, FloatArray(vArr.size), uArr, indices.toIntArray()))
        return recomputeSmoothNormals(mesh)
    }

    // -------------------------------------------------------------------------
    // 6. Semantic Region Modifiers (bevel_region / inset_region)
    // -------------------------------------------------------------------------

    fun applySemanticRegionOp(
        mesh: MeshData,
        region: String,
        op: String,
        amount: Float,
        depth: Float = 0f
    ): MeshData {
        if (mesh.vertexCount < 3 || mesh.triangleCount < 1) return mesh
        val reg = region.trim().lowercase().ifBlank { "top" }
        val mode = op.trim().lowercase().ifBlank { "bevel" }
        val amt = (if (amount.isFinite()) amount else 0.03f).coerceIn(0.002f, 0.45f)
        val dep = (if (depth.isFinite()) depth else 0f).coerceIn(-0.5f, 0.5f)

        val bounds = mesh.computeLocalBounds()
        val spanY = max(1e-5f, bounds.max.y - bounds.min.y)
        val nTris = mesh.triangleCount

        fun vertPos(idx: Int): Vec3 =
            Vec3(mesh.vertices[idx * 3], mesh.vertices[idx * 3 + 1], mesh.vertices[idx * 3 + 2])

        val faceNorms = Array(nTris) { t ->
            val a = vertPos(mesh.indices[t * 3])
            val bv = vertPos(mesh.indices[t * 3 + 1])
            val c = vertPos(mesh.indices[t * 3 + 2])
            normalizeSafe(cross(sub(bv, a), sub(c, a)), Vec3(0f, 1f, 0f))
        }
        val faceNormY = FloatArray(nTris) { faceNorms[it].y }
        val faceT = FloatArray(nTris) { t ->
            val a = vertPos(mesh.indices[t * 3])
            val bv = vertPos(mesh.indices[t * 3 + 1])
            val c = vertPos(mesh.indices[t * 3 + 2])
            val cy = (a.y + bv.y + c.y) / 3f
            ((cy - bounds.min.y) / spanY).coerceIn(0f, 1f)
        }

        fun isTopFace(t: Int) = faceNormY[t] > 0.65f || faceT[t] >= 0.88f
        fun isBottomFace(t: Int) = faceNormY[t] < -0.65f || faceT[t] <= 0.12f
        fun isSideFace(t: Int) = abs(faceNormY[t]) < 0.45f

        val selectedFaces = BooleanArray(nTris) { t ->
            when (reg) {
                "bottom" -> isBottomFace(t)
                "sides", "vertical" -> isSideFace(t)
                "rim" -> isTopFace(t)
                else -> isTopFace(t)
            }
        }

        if (mode == "inset") {
            val mb = MeshBuilder()
            for (t in 0 until nTris) {
                val i0 = mesh.indices[t * 3]
                val i1 = mesh.indices[t * 3 + 1]
                val i2 = mesh.indices[t * 3 + 2]
                val a = vertPos(i0)
                val bv = vertPos(i1)
                val c = vertPos(i2)
                val uv0 = if (mesh.uvs.size >= (i0 + 1) * 2) mesh.uvs[i0 * 2] to mesh.uvs[i0 * 2 + 1] else 0f to 0f
                val uv1 = if (mesh.uvs.size >= (i1 + 1) * 2) mesh.uvs[i1 * 2] to mesh.uvs[i1 * 2 + 1] else 1f to 0f
                val uv2 = if (mesh.uvs.size >= (i2 + 1) * 2) mesh.uvs[i2 * 2] to mesh.uvs[i2 * 2 + 1] else 0.5f to 1f
                if (!selectedFaces[t]) {
                    mb.addFlatTri(a, bv, c, uv0, uv1, uv2)
                } else {
                    val center = Vec3((a.x + bv.x + c.x) / 3f, (a.y + bv.y + c.y) / 3f, (a.z + bv.z + c.z) / 3f)
                    val n = faceNorms[t]
                    val depOff = scale(n, dep)
                    val ai = add(lerp(a, center, amt), depOff)
                    val bi = add(lerp(bv, center, amt), depOff)
                    val ci = add(lerp(c, center, amt), depOff)
                    val uvC = ((uv0.first + uv1.first + uv2.first) / 3f) to ((uv0.second + uv1.second + uv2.second) / 3f)
                    val uvi0 = lerpUV(uv0, uvC, amt)
                    val uvi1 = lerpUV(uv1, uvC, amt)
                    val uvi2 = lerpUV(uv2, uvC, amt)
                    // Inner face
                    mb.addFlatTri(ai, bi, ci, uvi0, uvi1, uvi2)
                    // Connecting quads around perimeter
                    mb.addFlatQuad(a, bv, bi, ai, uv0, uv1, uvi1, uvi0)
                    mb.addFlatQuad(bv, c, ci, bi, uv1, uv2, uvi2, uvi1)
                    mb.addFlatQuad(c, a, ai, ci, uv2, uv0, uvi0, uvi2)
                }
            }
            return mb.build(recomputeSmooth = false).bumpVersion()
        }

        // Bevel region (weld by quantized position so sharp-normal cube/box corners move together)
        val topPosKeys = HashSet<Long>()
        val sidePosKeys = HashSet<Long>()
        fun posKey(p: Vec3): Long {
            val ix = kotlin.math.round(p.x * 1000f).toLong() and 0x1FFFFFL
            val iy = kotlin.math.round(p.y * 1000f).toLong() and 0x1FFFFFL
            val iz = kotlin.math.round(p.z * 1000f).toLong() and 0x1FFFFFL
            return (ix shl 42) or (iy shl 21) or iz
        }

        for (t in 0 until nTris) {
            val top = isTopFace(t)
            val side = isSideFace(t)
            for (k in 0..2) {
                val p = vertPos(mesh.indices[t * 3 + k])
                val pk = posKey(p)
                if (top) topPosKeys.add(pk)
                if (side) sidePosKeys.add(pk)
            }
        }

        val selectedPosKeys = HashSet<Long>()
        if (reg == "rim") {
            for (pk in topPosKeys) {
                if (pk in sidePosKeys) selectedPosKeys.add(pk)
            }
            if (selectedPosKeys.isEmpty()) {
                for (i in 0 until mesh.vertexCount) {
                    val p = vertPos(i)
                    if (((p.y - bounds.min.y) / spanY) >= 0.85f) selectedPosKeys.add(posKey(p))
                }
            }
        } else {
            for (t in 0 until nTris) {
                if (selectedFaces[t]) {
                    for (k in 0..2) selectedPosKeys.add(posKey(vertPos(mesh.indices[t * 3 + k])))
                }
            }
        }

        if (selectedPosKeys.isEmpty()) return mesh

        var cx = 0f; var cy = 0f; var cz = 0f; var cCount = 0
        var nx = 0f; var ny = 0f; var nz = 0f; var nCount = 0
        for (i in 0 until mesh.vertexCount) {
            val p = vertPos(i)
            if (posKey(p) in selectedPosKeys) {
                cx += p.x; cy += p.y; cz += p.z; cCount++
            }
        }
        for (t in 0 until nTris) {
            if (selectedFaces[t]) {
                nx += faceNorms[t].x; ny += faceNorms[t].y; nz += faceNorms[t].z; nCount++
            }
        }
        val centroid = if (cCount > 0) Vec3(cx / cCount, cy / cCount, cz / cCount) else Vec3(0f, 0f, 0f)
        val avgNormal = if (nCount > 0) normalizeSafe(Vec3(nx, ny, nz), Vec3(0f, 1f, 0f)) else Vec3(0f, 1f, 0f)

        val newVerts = mesh.vertices.copyOf()
        for (i in 0 until mesh.vertexCount) {
            val p = vertPos(i)
            if (posKey(p) in selectedPosKeys) {
                val toCenter = normalizeSafe(sub(centroid, p), Vec3(0f, 0f, 0f))
                val moved = add(p, sub(scale(toCenter, amt), scale(avgNormal, amt * 0.5f)))
                newVerts[i * 3] = if (moved.x.isFinite()) moved.x else p.x
                newVerts[i * 3 + 1] = if (moved.y.isFinite()) moved.y else p.y
                newVerts[i * 3 + 2] = if (moved.z.isFinite()) moved.z else p.z
            }
        }
        val updated = mesh.copy(
            vertices = newVerts,
            version = System.nanoTime()
        )
        return recomputeSmoothNormals(updated)
    }

    // -------------------------------------------------------------------------
    // Geometry & Triangulation Helpers
    // -------------------------------------------------------------------------

    private data class Bounds2D(val minX: Float, val maxX: Float, val minZ: Float, val maxZ: Float)

    private fun bounds2D(pts: List<Pair<Float, Float>>): Bounds2D {
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (p in pts) {
            if (p.first < minX) minX = p.first
            if (p.first > maxX) maxX = p.first
            if (p.second < minZ) minZ = p.second
            if (p.second > maxZ) maxZ = p.second
        }
        return Bounds2D(minX, maxX, minZ, maxZ)
    }

    private fun sanitizeRing(raw: List<Pair<Float, Float>>, maxVerts: Int): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(min(raw.size, maxVerts))
        for (p in raw) {
            if (!p.first.isFinite() || !p.second.isFinite()) continue
            if (out.isEmpty() || hypot(p.first - out.last().first, p.second - out.last().second) > EPS) {
                out.add(p)
            }
            if (out.size >= maxVerts) break
        }
        if (out.size >= 2 && hypot(out.first().first - out.last().first, out.first().second - out.last().second) <= EPS) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    private fun signedAreaXZ(pts: List<Pair<Float, Float>>): Float {
        var sum = 0.0
        val n = pts.size
        for (i in 0 until n) {
            val a = pts[i]
            val b = pts[(i + 1) % n]
            sum += a.second.toDouble() * b.first.toDouble() - a.first.toDouble() * b.second.toDouble()
        }
        return (sum * 0.5).toFloat()
    }

    private fun ensureWinding(pts: List<Pair<Float, Float>>, wantCCW: Boolean): List<Pair<Float, Float>> {
        val area = signedAreaXZ(pts)
        val isCCW = area > 0f
        return if (isCCW == wantCCW) pts else pts.reversed()
    }

    private fun minEdgeLength(pts: List<Pair<Float, Float>>): Float {
        var m = Float.POSITIVE_INFINITY
        val n = pts.size
        for (i in 0 until n) {
            val a = pts[i]
            val b = pts[(i + 1) % n]
            val l = hypot(b.first - a.first, b.second - a.second)
            if (l > EPS && l < m) m = l
        }
        return if (m.isFinite()) m else 0.1f
    }

    private fun offsetRingXZ(pts: List<Pair<Float, Float>>, offset: Float): List<Pair<Float, Float>> {
        val n = pts.size
        if (n < 3 || abs(offset) <= EPS) return pts
        val out = ArrayList<Pair<Float, Float>>(n)
        for (i in 0 until n) {
            val prev = pts[(i - 1 + n) % n]
            val cur = pts[i]
            val next = pts[(i + 1) % n]
            val e1x = cur.first - prev.first; val e1z = cur.second - prev.second
            val e2x = next.first - cur.first; val e2z = next.second - cur.second
            val l1 = max(EPS, hypot(e1x, e1z))
            val l2 = max(EPS, hypot(e2x, e2z))
            // Outward right-hand normal for CCW-from-+Y (signedAreaXZ > 0): (dz, -dx)
            val n1x = e1z / l1; val n1z = -e1x / l1
            val n2x = e2z / l2; val n2z = -e2x / l2
            var mx = n1x + n2x
            var mz = n1z + n2z
            val ml = hypot(mx, mz)
            if (ml < 1e-4f) {
                mx = n1x; mz = n1z
            } else {
                mx /= ml; mz /= ml
            }
            val denom = max(0.5f, mx * n1x + mz * n1z)
            val dist = (offset / denom).coerceIn(-abs(offset) * 2f, abs(offset) * 2f)
            out.add((cur.first + mx * dist) to (cur.second + mz * dist))
        }
        return out
    }

    private fun bridgeHoles(
        outer: List<Pair<Float, Float>>,
        holes: List<List<Pair<Float, Float>>>
    ): List<Pair<Float, Float>> {
        var poly = outer.toMutableList()
        val sortedHoles = holes.sortedByDescending { h -> h.maxOf { it.first } }
        for (hole in sortedHoles) {
            val mIdx = hole.indices.maxByOrNull { hole[it].first } ?: 0
            val mPt = hole[mIdx]

            var bestX = Float.POSITIVE_INFINITY
            var bestEdgeIdx = -1
            var bestI = mPt
            val pn = poly.size
            for (i in 0 until pn) {
                val a = poly[i]
                val b = poly[(i + 1) % pn]
                if ((a.second <= mPt.second && b.second > mPt.second) || (b.second <= mPt.second && a.second > mPt.second)) {
                    val t = (mPt.second - a.second) / (b.second - a.second)
                    val ix = a.first + t * (b.first - a.first)
                    if (ix >= mPt.first - EPS && ix < bestX) {
                        bestX = ix
                        bestEdgeIdx = i
                        bestI = ix to mPt.second
                    }
                }
            }

            var targetIdx = if (bestEdgeIdx >= 0) {
                val a = poly[bestEdgeIdx]
                val b = poly[(bestEdgeIdx + 1) % pn]
                if (a.first >= b.first) bestEdgeIdx else (bestEdgeIdx + 1) % pn
            } else {
                poly.indices.minByOrNull { hypot(poly[it].first - mPt.first, poly[it].second - mPt.second) } ?: 0
            }

            val pPt = poly[targetIdx]
            if (bestEdgeIdx >= 0 && hypot(bestI.first - pPt.first, bestI.second - pPt.second) > EPS) {
                var bestAngle = Float.POSITIVE_INFINITY
                for (i in 0 until pn) {
                    val v = poly[i]
                    if (i == targetIdx) continue
                    val prev = poly[(i - 1 + pn) % pn]
                    val next = poly[(i + 1) % pn]
                    if (crossY2D(prev, v, next) >= 0f) continue // skip convex vertices
                    if (pointInTriangleXZ(v, mPt, bestI, pPt)) {
                        val dx = v.first - mPt.first
                        val dz = abs(v.second - mPt.second)
                        val ang = if (dx > EPS) dz / dx else Float.POSITIVE_INFINITY
                        if (ang < bestAngle) {
                            bestAngle = ang
                            targetIdx = i
                        }
                    }
                }
            }

            val spliced = ArrayList<Pair<Float, Float>>(poly.size + hole.size + 2)
            for (i in 0..targetIdx) spliced.add(poly[i])
            for (k in 0 until hole.size) spliced.add(hole[(mIdx + k) % hole.size])
            spliced.add(hole[mIdx])
            spliced.add(poly[targetIdx])
            for (i in targetIdx + 1 until poly.size) spliced.add(poly[i])
            poly = spliced
        }
        return poly
    }

    private fun crossY2D(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>): Float {
        val abx = b.first - a.first; val abz = b.second - a.second
        val acx = c.first - a.first; val acz = c.second - a.second
        // (B-A) x (C-A) . +Y = abz*acx - abx*acz
        return abz * acx - abx * acz
    }

    private fun pointInTriangleXZ(
        p: Pair<Float, Float>,
        a: Pair<Float, Float>,
        b: Pair<Float, Float>,
        c: Pair<Float, Float>
    ): Boolean {
        val d1 = crossY2D(a, b, p)
        val d2 = crossY2D(b, c, p)
        val d3 = crossY2D(c, a, p)
        val hasNeg = d1 < -EPS || d2 < -EPS || d3 < -EPS
        val hasPos = d1 > EPS || d2 > EPS || d3 > EPS
        return !(hasNeg && hasPos)
    }

    private fun earClipTriangulate(pts: List<Pair<Float, Float>>): List<Triple<Int, Int, Int>> {
        val n = pts.size
        if (n < 3) return emptyList()
        if (n == 3) return listOf(Triple(0, 1, 2))
        val rem = ArrayList<Int>(n).apply { for (i in 0 until n) add(i) }
        val tris = ArrayList<Triple<Int, Int, Int>>(n - 2)
        var guard = n * n + 64
        var relaxed = false

        while (rem.size > 3 && guard-- > 0) {
            var clipped = false
            val m = rem.size
            val minCross = if (relaxed) -1e-7f else 1e-8f
            for (i in 0 until m) {
                val prev = rem[(i - 1 + m) % m]
                val cur = rem[i]
                val next = rem[(i + 1) % m]
                val a = pts[prev]; val b = pts[cur]; val c = pts[next]
                val cr = crossY2D(a, b, c)
                if (cr <= minCross) continue
                var containsOther = false
                if (!relaxed) {
                    for (j in 0 until m) {
                        val idx = rem[j]
                        if (idx == prev || idx == cur || idx == next) continue
                        val p = pts[idx]
                        if (hypot(p.first - a.first, p.second - a.second) < EPS ||
                            hypot(p.first - b.first, p.second - b.second) < EPS ||
                            hypot(p.first - c.first, p.second - c.second) < EPS
                        ) continue
                        if (pointInTriangleXZ(p, a, b, c)) {
                            containsOther = true
                            break
                        }
                    }
                }
                if (!containsOther) {
                    if (abs(cr) > 1e-9f) {
                        tris.add(Triple(prev, cur, next))
                    }
                    rem.removeAt(i)
                    clipped = true
                    break
                }
            }
            if (!clipped) {
                if (!relaxed) {
                    relaxed = true
                } else {
                    break
                }
            }
        }
        if (rem.size == 3) {
            tris.add(Triple(rem[0], rem[1], rem[2]))
        }
        return tris
    }

    private fun ensureOutwardWinding(mesh: MeshData): MeshData {
        var vol6 = 0.0
        val idx = mesh.indices
        val v = mesh.vertices
        for (t in 0 until idx.size / 3) {
            val i0 = idx[t * 3] * 3
            val i1 = idx[t * 3 + 1] * 3
            val i2 = idx[t * 3 + 2] * 3
            val ax = v[i0].toDouble(); val ay = v[i0 + 1].toDouble(); val az = v[i0 + 2].toDouble()
            val bx = v[i1].toDouble(); val by = v[i1 + 1].toDouble(); val bz = v[i1 + 2].toDouble()
            val cx = v[i2].toDouble(); val cy = v[i2 + 1].toDouble(); val cz = v[i2 + 2].toDouble()
            val crx = by * cz - bz * cy
            val cry = bz * cx - bx * cz
            val crz = bx * cy - by * cx
            vol6 += ax * crx + ay * cry + az * crz
        }
        if (vol6 < -1e-6) {
            val flipped = idx.copyOf()
            val newNorms = mesh.normals.copyOf()
            for (t in 0 until flipped.size / 3) {
                val tmp = flipped[t * 3 + 1]
                flipped[t * 3 + 1] = flipped[t * 3 + 2]
                flipped[t * 3 + 2] = tmp
            }
            for (i in newNorms.indices) newNorms[i] = -newNorms[i]
            return mesh.copy(indices = flipped, normals = newNorms, version = System.nanoTime())
        }
        return mesh
    }

    private fun recomputeSmoothNormals(mesh: MeshData): MeshData {
        val vc = mesh.vertexCount
        val acc = FloatArray(vc * 3)
        val v = mesh.vertices
        val idx = mesh.indices
        for (t in 0 until idx.size / 3) {
            val i0 = idx[t * 3]
            val i1 = idx[t * 3 + 1]
            val i2 = idx[t * 3 + 2]
            val ax = v[i0 * 3]; val ay = v[i0 * 3 + 1]; val az = v[i0 * 3 + 2]
            val e1x = v[i1 * 3] - ax; val e1y = v[i1 * 3 + 1] - ay; val e1z = v[i1 * 3 + 2] - az
            val e2x = v[i2 * 3] - ax; val e2y = v[i2 * 3 + 1] - ay; val e2z = v[i2 * 3 + 2] - az
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            acc[i0 * 3] += nx; acc[i0 * 3 + 1] += ny; acc[i0 * 3 + 2] += nz
            acc[i1 * 3] += nx; acc[i1 * 3 + 1] += ny; acc[i1 * 3 + 2] += nz
            acc[i2 * 3] += nx; acc[i2 * 3 + 1] += ny; acc[i2 * 3 + 2] += nz
        }
        for (i in 0 until vc) {
            val len = sqrt(acc[i * 3] * acc[i * 3] + acc[i * 3 + 1] * acc[i * 3 + 1] + acc[i * 3 + 2] * acc[i * 3 + 2])
            if (len > 1e-6f && len.isFinite()) {
                acc[i * 3] /= len; acc[i * 3 + 1] /= len; acc[i * 3 + 2] /= len
            } else {
                acc[i * 3] = 0f; acc[i * 3 + 1] = 1f; acc[i * 3 + 2] = 0f
            }
        }
        return mesh.copy(normals = acc, version = System.nanoTime())
    }

    /** Centers a mesh vertically around local Y = 0 so `align('y', MIN, 0.0)` grounds `minY == 0.0`. */
    fun centerVertically(mesh: MeshData): MeshData {
        if (mesh.vertexCount == 0) return mesh
        val b = mesh.computeLocalBounds()
        val cy = (b.min.y + b.max.y) * 0.5f
        if (abs(cy) < 1e-5f) return mesh
        val out = mesh.vertices.copyOf()
        for (i in 0 until mesh.vertexCount) {
            out[i * 3 + 1] -= cy
        }
        return mesh.copy(vertices = out, version = System.nanoTime())
    }

    private fun rotateVectorMinAngle(v: Vec3, from: Vec3, to: Vec3): Vec3 {
        val c = dot(from, to).coerceIn(-1f, 1f)
        if (c > 0.9999f) return v
        if (c < -0.9999f) return scale(v, -1f)
        val axis = normalizeSafe(cross(from, to), Vec3(0f, 1f, 0f))
        val s = sqrt(max(0f, 1f - c * c))
        // Rodrigues: v*c + (axis x v)*s + axis*(axis . v)*(1 - c)
        val term1 = scale(v, c)
        val term2 = scale(cross(axis, v), s)
        val term3 = scale(axis, dot(axis, v) * (1f - c))
        return add(add(term1, term2), term3)
    }

    private fun add(a: Vec3, b: Vec3) = Vec3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun sub(a: Vec3, b: Vec3) = Vec3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun scale(a: Vec3, s: Float) = Vec3(a.x * s, a.y * s, a.z * s)
    private fun dot(a: Vec3, b: Vec3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vec3, b: Vec3) = Vec3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )
    private fun dist(a: Vec3, b: Vec3) = sqrt(dot(sub(a, b), sub(a, b)))
    private fun normalizeSafe(v: Vec3, fallback: Vec3): Vec3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (len > 1e-6f && len.isFinite()) Vec3(v.x / len, v.y / len, v.z / len) else fallback
    }
    private fun lerp(a: Vec3, b: Vec3, t: Float) = Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
    private fun lerpUV(a: Pair<Float, Float>, b: Pair<Float, Float>, t: Float) =
        (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
}
