package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class ModifierAxis(val label: String) {
    X("X"),
    Y("Y"),
    Z("Z")
}

enum class DeformMode(val label: String) {
    TWIST("Twist"),
    BEND("Bend"),
    TAPER("Taper"),
    WAVE("Wave")
}

enum class UvProjectionMode(val label: String) {
    BOX("Box UV"),
    CYLINDRICAL("Cylindrical UV")
}

/**
 * Pure, deterministic Blender-style 3D mesh modifiers for DraftRig 3D.
 * Every modifier enforces [MAX_MODIFIER_TRIANGLES] (60,000 triangles) and returns
 * valid indexed [MeshData] with finite unit-length normals and valid UVs.
 */
object MeshModifiersEngine {

    const val MAX_MODIFIER_TRIANGLES: Int = 60_000

    /**
     * 1. Mirror Modifier: duplicates geometry mirrored across [axis] (X, Y, or Z),
     * reverses triangle winding on the mirrored half so normals face outward, and merges both halves.
     */
    fun applyMirror(mesh: MeshData, axis: ModifierAxis): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        if (mesh.triangleCount * 2 > MAX_MODIFIER_TRIANGLES) return mesh

        val vc = mesh.vertexCount
        val ic = mesh.indices.size
        val outVerts = FloatArray(vc * 2 * 3)
        val outUvs = FloatArray(vc * 2 * 2)
        val outCols = FloatArray(vc * 2 * 3) { 1f }
        val outIdx = IntArray(ic * 2)

        for (i in 0 until vc) {
            val b3 = i * 3
            val m3 = (vc + i) * 3
            val x = safeF(mesh.vertices[b3])
            val y = safeF(mesh.vertices[b3 + 1])
            val z = safeF(mesh.vertices[b3 + 2])

            outVerts[b3] = x
            outVerts[b3 + 1] = y
            outVerts[b3 + 2] = z

            outVerts[m3] = if (axis == ModifierAxis.X) -x else x
            outVerts[m3 + 1] = if (axis == ModifierAxis.Y) -y else y
            outVerts[m3 + 2] = if (axis == ModifierAxis.Z) -z else z

            val b2 = i * 2
            val m2 = (vc + i) * 2
            val u = safeUv(mesh.uvs, b2)
            val v = safeUv(mesh.uvs, b2 + 1)
            outUvs[b2] = u; outUvs[b2 + 1] = v
            outUvs[m2] = u; outUvs[m2 + 1] = v

            val r = safeCol(mesh.colors, b3)
            val g = safeCol(mesh.colors, b3 + 1)
            val b = safeCol(mesh.colors, b3 + 2)
            outCols[b3] = r; outCols[b3 + 1] = g; outCols[b3 + 2] = b
            outCols[m3] = r; outCols[m3 + 1] = g; outCols[m3 + 2] = b
        }

        // Original triangles
        System.arraycopy(mesh.indices, 0, outIdx, 0, ic)
        // Mirrored triangles with flipped winding (i0, i2, i1)
        var t = 0
        while (t + 2 < ic) {
            val a = mesh.indices[t].coerceIn(0, vc - 1)
            val b = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val c = mesh.indices[t + 2].coerceIn(0, vc - 1)
            outIdx[ic + t] = vc + a
            outIdx[ic + t + 1] = vc + c
            outIdx[ic + t + 2] = vc + b
            t += 3
        }

        val outNormals = computeSmoothNormals(outVerts, outIdx)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 2. Subdivide Smooth Modifier: 1->4 midpoint triangle subdivision followed by
     * position-welded Laplacian neighbor smoothing. Strictly capped at [MAX_MODIFIER_TRIANGLES].
     */
    fun applySubdivideSmooth(
        mesh: MeshData,
        iterations: Int = 1,
        smoothFactor: Float = 0.45f
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val safeIter = iterations.coerceIn(1, 3)
        val safeSmooth = smoothFactor.coerceIn(0f, 0.9f)
        var current = mesh

        repeat(safeIter) {
            if (current.triangleCount * 4 > MAX_MODIFIER_TRIANGLES) return@repeat
            current = subdivideOnce(current, safeSmooth)
        }
        return current
    }

    private fun subdivideOnce(mesh: MeshData, smoothFactor: Float): MeshData {
        val vc = mesh.vertexCount
        val verts = ArrayList<Float>(vc * 6)
        val uvs = ArrayList<Float>(vc * 4)
        val cols = ArrayList<Float>(vc * 6)

        for (i in 0 until vc) {
            val b3 = i * 3
            verts.add(safeF(mesh.vertices[b3]))
            verts.add(safeF(mesh.vertices[b3 + 1]))
            verts.add(safeF(mesh.vertices[b3 + 2]))
            uvs.add(safeUv(mesh.uvs, i * 2))
            uvs.add(safeUv(mesh.uvs, i * 2 + 1))
            cols.add(safeCol(mesh.colors, b3))
            cols.add(safeCol(mesh.colors, b3 + 1))
            cols.add(safeCol(mesh.colors, b3 + 2))
        }

        val edgeCache = HashMap<Long, Int>(mesh.triangleCount * 2)
        fun getMidpoint(a: Int, b: Int): Int {
            val lo = min(a, b).toLong()
            val hi = max(a, b).toLong()
            val key = (lo shl 32) or (hi and 0xFFFFFFFFL)
            edgeCache[key]?.let { return it }

            val newIdx = verts.size / 3
            verts.add((verts[a * 3] + verts[b * 3]) * 0.5f)
            verts.add((verts[a * 3 + 1] + verts[b * 3 + 1]) * 0.5f)
            verts.add((verts[a * 3 + 2] + verts[b * 3 + 2]) * 0.5f)

            uvs.add((uvs[a * 2] + uvs[b * 2]) * 0.5f)
            uvs.add((uvs[a * 2 + 1] + uvs[b * 2 + 1]) * 0.5f)

            cols.add((cols[a * 3] + cols[b * 3]) * 0.5f)
            cols.add((cols[a * 3 + 1] + cols[b * 3 + 1]) * 0.5f)
            cols.add((cols[a * 3 + 2] + cols[b * 3 + 2]) * 0.5f)

            edgeCache[key] = newIdx
            return newIdx
        }

        val newIndices = IntArray(mesh.triangleCount * 4 * 3)
        var outPtr = 0
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val i0 = mesh.indices[t].coerceIn(0, vc - 1)
            val i1 = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val i2 = mesh.indices[t + 2].coerceIn(0, vc - 1)

            val m01 = getMidpoint(i0, i1)
            val m12 = getMidpoint(i1, i2)
            val m20 = getMidpoint(i2, i0)

            newIndices[outPtr++] = i0;  newIndices[outPtr++] = m01; newIndices[outPtr++] = m20
            newIndices[outPtr++] = i1;  newIndices[outPtr++] = m12; newIndices[outPtr++] = m01
            newIndices[outPtr++] = i2;  newIndices[outPtr++] = m20; newIndices[outPtr++] = m12
            newIndices[outPtr++] = m01; newIndices[outPtr++] = m12; newIndices[outPtr++] = m20
            t += 3
        }

        val outVerts = verts.toFloatArray()
        val newVc = outVerts.size / 3

        // Position-welded Laplacian smoothing so UV seams remain watertight
        if (smoothFactor > 1e-4f) {
            val weldId = IntArray(newVc)
            val posToWeld = HashMap<Long, Int>(newVc)
            val weldSumX = ArrayList<Float>()
            val weldSumY = ArrayList<Float>()
            val weldSumZ = ArrayList<Float>()
            val weldCount = ArrayList<Int>()

            for (i in 0 until newVc) {
                val x = outVerts[i * 3]
                val y = outVerts[i * 3 + 1]
                val z = outVerts[i * 3 + 2]
                val k = quantizePosKey(x, y, z)
                val w = posToWeld.getOrPut(k) {
                    val id = weldCount.size
                    weldSumX.add(0f); weldSumY.add(0f); weldSumZ.add(0f); weldCount.add(0)
                    id
                }
                weldId[i] = w
            }

            val weldCountTotal = weldCount.size
            val neighbors = Array(weldCountTotal) { HashSet<Int>(6) }
            var k = 0
            while (k + 2 < newIndices.size) {
                val wa = weldId[newIndices[k]]
                val wb = weldId[newIndices[k + 1]]
                val wc = weldId[newIndices[k + 2]]
                if (wa != wb) { neighbors[wa].add(wb); neighbors[wb].add(wa) }
                if (wb != wc) { neighbors[wb].add(wc); neighbors[wc].add(wb) }
                if (wc != wa) { neighbors[wc].add(wa); neighbors[wa].add(wc) }
                k += 3
            }

            val weldPosX = FloatArray(weldCountTotal)
            val weldPosY = FloatArray(weldCountTotal)
            val weldPosZ = FloatArray(weldCountTotal)
            val wSeen = IntArray(weldCountTotal)
            for (i in 0 until newVc) {
                val w = weldId[i]
                weldPosX[w] += outVerts[i * 3]
                weldPosY[w] += outVerts[i * 3 + 1]
                weldPosZ[w] += outVerts[i * 3 + 2]
                wSeen[w]++
            }
            for (w in 0 until weldCountTotal) {
                if (wSeen[w] > 0) {
                    val inv = 1f / wSeen[w].toFloat()
                    weldPosX[w] *= inv
                    weldPosY[w] *= inv
                    weldPosZ[w] *= inv
                }
            }

            val smoothX = FloatArray(weldCountTotal)
            val smoothY = FloatArray(weldCountTotal)
            val smoothZ = FloatArray(weldCountTotal)
            for (w in 0 until weldCountTotal) {
                val nb = neighbors[w]
                if (nb.isEmpty()) {
                    smoothX[w] = weldPosX[w]
                    smoothY[w] = weldPosY[w]
                    smoothZ[w] = weldPosZ[w]
                } else {
                    var ax = 0f; var ay = 0f; var az = 0f
                    for (nId in nb) {
                        ax += weldPosX[nId]
                        ay += weldPosY[nId]
                        az += weldPosZ[nId]
                    }
                    val invN = 1f / nb.size.toFloat()
                    smoothX[w] = weldPosX[w] + (ax * invN - weldPosX[w]) * smoothFactor
                    smoothY[w] = weldPosY[w] + (ay * invN - weldPosY[w]) * smoothFactor
                    smoothZ[w] = weldPosZ[w] + (az * invN - weldPosZ[w]) * smoothFactor
                }
            }

            for (i in 0 until newVc) {
                val w = weldId[i]
                outVerts[i * 3] = smoothX[w]
                outVerts[i * 3 + 1] = smoothY[w]
                outVerts[i * 3 + 2] = smoothZ[w]
            }
        }

        val outNormals = computeSmoothNormals(outVerts, newIndices)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = uvs.toFloatArray(),
            indices = newIndices,
            colors = cols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 3. Simple Deform Modifier: TWIST, BEND, TAPER, or WAVE along [axis].
     */
    fun applySimpleDeform(
        mesh: MeshData,
        mode: DeformMode,
        factor: Float,
        axis: ModifierAxis = ModifierAxis.Y
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val safeFactor = if (factor.isFinite()) factor.coerceIn(-12f, 12f) else 0f
        val vc = mesh.vertexCount
        val outVerts = mesh.vertices.copyOf()
        val bounds = mesh.computeLocalBounds()

        val (minA, maxA) = when (axis) {
            ModifierAxis.X -> bounds.min.x to bounds.max.x
            ModifierAxis.Y -> bounds.min.y to bounds.max.y
            ModifierAxis.Z -> bounds.min.z to bounds.max.z
        }
        val span = (maxA - minA).coerceAtLeast(1e-4f)
        val midA = (minA + maxA) * 0.5f

        for (i in 0 until vc) {
            val b3 = i * 3
            val vx = safeF(outVerts[b3])
            val vy = safeF(outVerts[b3 + 1])
            val vz = safeF(outVerts[b3 + 2])

            // Map primary axis to 'a', secondary orthogonal axes to 'p', 'q'
            var a: Float
            var p: Float
            var q: Float
            when (axis) {
                ModifierAxis.X -> { a = vx; p = vy; q = vz }
                ModifierAxis.Y -> { a = vy; p = vx; q = vz }
                ModifierAxis.Z -> { a = vz; p = vx; q = vy }
            }

            val t = ((a - minA) / span).coerceIn(0f, 1f)
            val u = (a - midA) / span // -0.5 .. +0.5

            when (mode) {
                DeformMode.TWIST -> {
                    val angle = u * safeFactor * PI.toFloat()
                    val c = cos(angle)
                    val s = sin(angle)
                    val np = p * c - q * s
                    val nq = p * s + q * c
                    p = np
                    q = nq
                }
                DeformMode.BEND -> {
                    val bendAngle = safeFactor.coerceIn(-6f, 6f)
                    if (abs(bendAngle) > 1e-4f) {
                        val theta = u * bendAngle
                        val bendRadius = span / bendAngle
                        val r = bendRadius - p
                        val newA = midA + sin(theta) * r
                        val newP = bendRadius - cos(theta) * r
                        a = newA
                        p = newP
                    }
                }
                DeformMode.TAPER -> {
                    val scale = (1f + u * safeFactor).coerceIn(0.1f, 5f)
                    p *= scale
                    q *= scale
                }
                DeformMode.WAVE -> {
                    val wave = sin(t * 2f * PI.toFloat() * 2f) * safeFactor * 0.22f
                    p += wave
                }
            }

            when (axis) {
                ModifierAxis.X -> { outVerts[b3] = a; outVerts[b3 + 1] = p; outVerts[b3 + 2] = q }
                ModifierAxis.Y -> { outVerts[b3] = p; outVerts[b3 + 1] = a; outVerts[b3 + 2] = q }
                ModifierAxis.Z -> { outVerts[b3] = p; outVerts[b3 + 1] = q; outVerts[b3 + 2] = a }
            }
        }

        val outNormals = computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = outNormals,
            version = System.nanoTime()
        )
    }

    /**
     * 4. Solidify Modifier: offsets an inner shell along `-normal * thickness` with reversed
     * winding and stitches open boundary edges into watertight rim quads.
     */
    fun applySolidify(mesh: MeshData, thickness: Float = 0.12f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val safeThick = if (thickness.isFinite()) thickness.coerceIn(0.005f, 5f) else 0.12f

        val vc = mesh.vertexCount
        val ic = mesh.indices.size
        val weldedNormals = computeWeldedSmoothNormals(mesh.vertices, mesh.indices)

        // Identify boundary directed edges (edges whose reverse doesn't exist in any face)
        val posKeys = LongArray(vc) { i ->
            quantizePosKey(mesh.vertices[i * 3], mesh.vertices[i * 3 + 1], mesh.vertices[i * 3 + 2])
        }
        val directedCounts = HashMap<Pair<Long, Long>, Int>(ic)
        var t = 0
        while (t + 2 < ic) {
            val a = mesh.indices[t].coerceIn(0, vc - 1)
            val b = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val c = mesh.indices[t + 2].coerceIn(0, vc - 1)
            val edges = arrayOf(a to b, b to c, c to a)
            for ((u, v) in edges) {
                val key = posKeys[u] to posKeys[v]
                directedCounts[key] = (directedCounts[key] ?: 0) + 1
            }
            t += 3
        }

        val boundaryEdges = ArrayList<Pair<Int, Int>>()
        t = 0
        while (t + 2 < ic) {
            val a = mesh.indices[t].coerceIn(0, vc - 1)
            val b = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val c = mesh.indices[t + 2].coerceIn(0, vc - 1)
            val edges = arrayOf(a to b, b to c, c to a)
            for ((u, v) in edges) {
                val revCount = directedCounts[posKeys[v] to posKeys[u]] ?: 0
                if (revCount == 0) {
                    boundaryEdges.add(u to v)
                }
            }
            t += 3
        }

        val totalTris = mesh.triangleCount * 2 + boundaryEdges.size * 2
        if (totalTris > MAX_MODIFIER_TRIANGLES) return mesh

        val outVerts = FloatArray(vc * 2 * 3)
        val outUvs = FloatArray(vc * 2 * 2)
        val outCols = FloatArray(vc * 2 * 3) { 1f }

        for (i in 0 until vc) {
            val b3 = i * 3
            val m3 = (vc + i) * 3
            val vx = safeF(mesh.vertices[b3])
            val vy = safeF(mesh.vertices[b3 + 1])
            val vz = safeF(mesh.vertices[b3 + 2])
            val nx = weldedNormals[b3]
            val ny = weldedNormals[b3 + 1]
            val nz = weldedNormals[b3 + 2]

            outVerts[b3] = vx; outVerts[b3 + 1] = vy; outVerts[b3 + 2] = vz
            outVerts[m3] = vx - nx * safeThick
            outVerts[m3 + 1] = vy - ny * safeThick
            outVerts[m3 + 2] = vz - nz * safeThick

            val b2 = i * 2
            val m2 = (vc + i) * 2
            val u = safeUv(mesh.uvs, b2)
            val v = safeUv(mesh.uvs, b2 + 1)
            outUvs[b2] = u; outUvs[b2 + 1] = v
            outUvs[m2] = u; outUvs[m2 + 1] = v

            val r = safeCol(mesh.colors, b3)
            val g = safeCol(mesh.colors, b3 + 1)
            val b = safeCol(mesh.colors, b3 + 2)
            outCols[b3] = r; outCols[b3 + 1] = g; outCols[b3 + 2] = b
            outCols[m3] = r; outCols[m3 + 1] = g; outCols[m3 + 2] = b
        }

        val outIdx = IntArray(totalTris * 3)
        System.arraycopy(mesh.indices, 0, outIdx, 0, ic)
        var ptr = ic
        t = 0
        while (t + 2 < ic) {
            val a = mesh.indices[t].coerceIn(0, vc - 1)
            val b = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val c = mesh.indices[t + 2].coerceIn(0, vc - 1)
            outIdx[ptr++] = vc + a
            outIdx[ptr++] = vc + c
            outIdx[ptr++] = vc + b
            t += 3
        }
        // Stitch rim quads along boundary edges
        for ((u, v) in boundaryEdges) {
            val bu = vc + u
            val bv = vc + v
            outIdx[ptr++] = u; outIdx[ptr++] = bu; outIdx[ptr++] = bv
            outIdx[ptr++] = u; outIdx[ptr++] = bv; outIdx[ptr++] = v
        }

        val outNormals = computeSmoothNormals(outVerts, outIdx)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 5. Decimate Modifier: deterministic spatial vertex-grid clustering decimation
     * removing degenerate and duplicate triangles cleanly.
     */
    fun applyDecimate(mesh: MeshData, targetRatio: Float = 0.5f): MeshData {
        if (mesh.vertexCount < 6 || mesh.triangleCount < 6) return mesh
        val ratio = targetRatio.coerceIn(0.1f, 0.95f)
        val bounds = mesh.computeLocalBounds()
        val extX = (bounds.max.x - bounds.min.x).coerceAtLeast(1e-4f)
        val extY = (bounds.max.y - bounds.min.y).coerceAtLeast(1e-4f)
        val extZ = (bounds.max.z - bounds.min.z).coerceAtLeast(1e-4f)
        val maxExt = max(extX, max(extY, extZ))

        val desiredVerts = max(4, (mesh.vertexCount * ratio).roundToInt())
        val gridDivs = cbrt(desiredVerts.toDouble()).toFloat().coerceIn(2f, 96f)
        val cellSize = (maxExt / gridDivs).coerceAtLeast(1e-4f)

        val vc = mesh.vertexCount
        val cellToNew = HashMap<Long, Int>(desiredVerts * 2)
        val sumX = ArrayList<Float>()
        val sumY = ArrayList<Float>()
        val sumZ = ArrayList<Float>()
        val sumU = ArrayList<Float>()
        val sumV = ArrayList<Float>()
        val sumR = ArrayList<Float>()
        val sumG = ArrayList<Float>()
        val sumB = ArrayList<Float>()
        val counts = ArrayList<Int>()
        val remap = IntArray(vc)

        for (i in 0 until vc) {
            val x = safeF(mesh.vertices[i * 3])
            val y = safeF(mesh.vertices[i * 3 + 1])
            val z = safeF(mesh.vertices[i * 3 + 2])
            val gx = floor((x - bounds.min.x) / cellSize).toLong()
            val gy = floor((y - bounds.min.y) / cellSize).toLong()
            val gz = floor((z - bounds.min.z) / cellSize).toLong()
            val key = ((gx and 0x1FFFFFL) shl 42) or ((gy and 0x1FFFFFL) shl 21) or (gz and 0x1FFFFFL)

            val cid = cellToNew.getOrPut(key) {
                val id = counts.size
                sumX.add(0f); sumY.add(0f); sumZ.add(0f)
                sumU.add(0f); sumV.add(0f)
                sumR.add(0f); sumG.add(0f); sumB.add(0f)
                counts.add(0)
                id
            }
            remap[i] = cid
            sumX[cid] += x; sumY[cid] += y; sumZ[cid] += z
            sumU[cid] += safeUv(mesh.uvs, i * 2)
            sumV[cid] += safeUv(mesh.uvs, i * 2 + 1)
            sumR[cid] += safeCol(mesh.colors, i * 3)
            sumG[cid] += safeCol(mesh.colors, i * 3 + 1)
            sumB[cid] += safeCol(mesh.colors, i * 3 + 2)
            counts[cid]++
        }

        val newVc = counts.size
        if (newVc < 3) return mesh

        val outVerts = FloatArray(newVc * 3)
        val outUvs = FloatArray(newVc * 2)
        val outCols = FloatArray(newVc * 3)
        for (i in 0 until newVc) {
            val inv = 1f / counts[i].toFloat()
            outVerts[i * 3] = sumX[i] * inv
            outVerts[i * 3 + 1] = sumY[i] * inv
            outVerts[i * 3 + 2] = sumZ[i] * inv
            outUvs[i * 2] = sumU[i] * inv
            outUvs[i * 2 + 1] = sumV[i] * inv
            outCols[i * 3] = sumR[i] * inv
            outCols[i * 3 + 1] = sumG[i] * inv
            outCols[i * 3 + 2] = sumB[i] * inv
        }

        val outIdxList = ArrayList<Int>(mesh.indices.size)
        val seenTris = HashSet<Long>(mesh.triangleCount)
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val a = remap[mesh.indices[t].coerceIn(0, vc - 1)]
            val b = remap[mesh.indices[t + 1].coerceIn(0, vc - 1)]
            val c = remap[mesh.indices[t + 2].coerceIn(0, vc - 1)]
            if (a != b && b != c && c != a) {
                val s0 = min(a, min(b, c)).toLong()
                val s2 = max(a, max(b, c)).toLong()
                val s1 = (a.toLong() + b.toLong() + c.toLong()) - s0 - s2
                val triKey = (s0 shl 42) or (s1 shl 21) or s2
                if (seenTris.add(triKey)) {
                    outIdxList.add(a)
                    outIdxList.add(b)
                    outIdxList.add(c)
                }
            }
            t += 3
        }

        if (outIdxList.size < 3) return mesh

        val outIdx = outIdxList.toIntArray()
        val outNormals = computeSmoothNormals(outVerts, outIdx)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 6. Join / Merge Meshes: bakes each static mesh node's transform into world space and merges
     * all triangles into a single optimized [MeshData] (capped at [MAX_MODIFIER_TRIANGLES]).
     */
    fun mergeMeshes(nodes: List<SceneNode>): MeshData? {
        val valid = nodes.filter {
            it.nodeType == NodeType.MESH && it.mesh != null && it.mesh.vertexCount > 0 && it.mesh.triangleCount > 0
        }
        if (valid.isEmpty()) return null

        val totalVerts = valid.sumOf { it.mesh!!.vertexCount }
        val totalTris = valid.sumOf { it.mesh!!.triangleCount }
        if (totalVerts == 0 || totalTris == 0 || totalTris > MAX_MODIFIER_TRIANGLES) return null

        val distinctColors = valid.map { it.material.baseColor }.distinct().size
        val bakeVertexColors = valid.any { it.mesh!!.useVertexColors } || distinctColors > 1

        val outVerts = FloatArray(totalVerts * 3)
        val outUvs = FloatArray(totalVerts * 2)
        val outCols = FloatArray(totalVerts * 3) { 1f }
        val outIdx = IntArray(totalTris * 3)

        var vOffset = 0
        var iOffset = 0
        for (node in valid) {
            val mesh = node.mesh!!
            val trs = Math3D.createTrsMatrix(
                node.transform.position,
                node.transform.rotation,
                node.transform.scale
            )
            val negDet = (node.transform.scale.x * node.transform.scale.y * node.transform.scale.z) < 0f
            val matR = ((node.material.baseColor shr 16) and 0xFF) / 255f
            val matG = ((node.material.baseColor shr 8) and 0xFF) / 255f
            val matB = (node.material.baseColor and 0xFF) / 255f

            val vc = mesh.vertexCount
            for (i in 0 until vc) {
                val p = Math3D.transformPoint(
                    trs,
                    Vec3(
                        safeF(mesh.vertices[i * 3]),
                        safeF(mesh.vertices[i * 3 + 1]),
                        safeF(mesh.vertices[i * 3 + 2])
                    )
                )
                val dst3 = (vOffset + i) * 3
                outVerts[dst3] = safeF(p.x)
                outVerts[dst3 + 1] = safeF(p.y)
                outVerts[dst3 + 2] = safeF(p.z)

                val dst2 = (vOffset + i) * 2
                outUvs[dst2] = safeUv(mesh.uvs, i * 2)
                outUvs[dst2 + 1] = safeUv(mesh.uvs, i * 2 + 1)

                if (mesh.useVertexColors) {
                    outCols[dst3] = safeCol(mesh.colors, i * 3)
                    outCols[dst3 + 1] = safeCol(mesh.colors, i * 3 + 1)
                    outCols[dst3 + 2] = safeCol(mesh.colors, i * 3 + 2)
                } else {
                    outCols[dst3] = matR
                    outCols[dst3 + 1] = matG
                    outCols[dst3 + 2] = matB
                }
            }

            var t = 0
            while (t + 2 < mesh.indices.size) {
                val a = mesh.indices[t].coerceIn(0, vc - 1) + vOffset
                val b = mesh.indices[t + 1].coerceIn(0, vc - 1) + vOffset
                val c = mesh.indices[t + 2].coerceIn(0, vc - 1) + vOffset
                if (negDet) {
                    outIdx[iOffset++] = a; outIdx[iOffset++] = c; outIdx[iOffset++] = b
                } else {
                    outIdx[iOffset++] = a; outIdx[iOffset++] = b; outIdx[iOffset++] = c
                }
                t += 3
            }
            vOffset += vc
        }

        val outNormals = computeSmoothNormals(outVerts, outIdx)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = bakeVertexColors
        )
    }

    /**
     * 7. Bevel Modifier: face-inset chamfer bevel emitting beveled perimeter strips along
     * every triangle edge for crisp specular highlights (strictly capped at [MAX_MODIFIER_TRIANGLES]).
     */
    fun applyBevel(mesh: MeshData, amount: Float = 0.08f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val tc = mesh.triangleCount
        if (tc * 7 > MAX_MODIFIER_TRIANGLES) return mesh

        val inset = if (amount.isFinite()) amount.coerceIn(0.02f, 0.42f) else 0.08f
        val vc = mesh.vertexCount
        val outVerts = FloatArray(tc * 6 * 3)
        val outUvs = FloatArray(tc * 6 * 2)
        val outCols = FloatArray(tc * 6 * 3) { 1f }
        val outIdx = IntArray(tc * 7 * 3)

        var vPtr = 0
        var iPtr = 0
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val i0 = mesh.indices[t].coerceIn(0, vc - 1)
            val i1 = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val i2 = mesh.indices[t + 2].coerceIn(0, vc - 1)

            val ax = safeF(mesh.vertices[i0 * 3]); val ay = safeF(mesh.vertices[i0 * 3 + 1]); val az = safeF(mesh.vertices[i0 * 3 + 2])
            val bx = safeF(mesh.vertices[i1 * 3]); val by = safeF(mesh.vertices[i1 * 3 + 1]); val bz = safeF(mesh.vertices[i1 * 3 + 2])
            val cx = safeF(mesh.vertices[i2 * 3]); val cy = safeF(mesh.vertices[i2 * 3 + 1]); val cz = safeF(mesh.vertices[i2 * 3 + 2])

            val centX = (ax + bx + cx) / 3f
            val centY = (ay + by + cy) / 3f
            val centZ = (az + bz + cz) / 3f

            // Compute face normal for subtle chamfer lift
            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            var fnx = aby * acz - abz * acy
            var fny = abz * acx - abx * acz
            var fnz = abx * acy - aby * acx
            val fnLen = sqrt(fnx * fnx + fny * fny + fnz * fnz)
            if (fnLen > 1e-6f && fnLen.isFinite()) {
                val inv = 1f / fnLen
                fnx *= inv; fny *= inv; fnz *= inv
            } else {
                fnx = 0f; fny = 1f; fnz = 0f
            }
            val avgEdge = (
                sqrt(abx * abx + aby * aby + abz * abz) +
                sqrt(acx * acx + acy * acy + acz * acz)
            ) * 0.5f
            val lift = avgEdge * inset * 0.14f

            fun writeVert(idx: Int, px: Float, py: Float, pz: Float, u: Float, v: Float, r: Float, g: Float, b: Float) {
                outVerts[idx * 3] = px; outVerts[idx * 3 + 1] = py; outVerts[idx * 3 + 2] = pz
                outUvs[idx * 2] = u; outUvs[idx * 2 + 1] = v
                outCols[idx * 3] = r; outCols[idx * 3 + 1] = g; outCols[idx * 3 + 2] = b
            }

            val ua = safeUv(mesh.uvs, i0 * 2); val va = safeUv(mesh.uvs, i0 * 2 + 1)
            val ub = safeUv(mesh.uvs, i1 * 2); val vb = safeUv(mesh.uvs, i1 * 2 + 1)
            val uc = safeUv(mesh.uvs, i2 * 2); val vcUv = safeUv(mesh.uvs, i2 * 2 + 1)
            val centU = (ua + ub + uc) / 3f
            val centV = (va + vb + vcUv) / 3f

            val ra = safeCol(mesh.colors, i0 * 3); val ga = safeCol(mesh.colors, i0 * 3 + 1); val ba = safeCol(mesh.colors, i0 * 3 + 2)
            val rb = safeCol(mesh.colors, i1 * 3); val gb = safeCol(mesh.colors, i1 * 3 + 1); val bb = safeCol(mesh.colors, i1 * 3 + 2)
            val rc = safeCol(mesh.colors, i2 * 3); val gc = safeCol(mesh.colors, i2 * 3 + 1); val bc = safeCol(mesh.colors, i2 * 3 + 2)

            val base = vPtr
            // Outer original ring: base+0, base+1, base+2
            writeVert(base, ax, ay, az, ua, va, ra, ga, ba)
            writeVert(base + 1, bx, by, bz, ub, vb, rb, gb, bb)
            writeVert(base + 2, cx, cy, cz, uc, vcUv, rc, gc, bc)

            // Inner chamfered inset ring: base+3, base+4, base+5
            writeVert(
                base + 3,
                ax + (centX - ax) * inset + fnx * lift,
                ay + (centY - ay) * inset + fny * lift,
                az + (centZ - az) * inset + fnz * lift,
                ua + (centU - ua) * inset, va + (centV - va) * inset,
                ra, ga, ba
            )
            writeVert(
                base + 4,
                bx + (centX - bx) * inset + fnx * lift,
                by + (centY - by) * inset + fny * lift,
                bz + (centZ - bz) * inset + fnz * lift,
                ub + (centU - ub) * inset, vb + (centV - vb) * inset,
                rb, gb, bb
            )
            writeVert(
                base + 5,
                cx + (centX - cx) * inset + fnx * lift,
                cy + (centY - cy) * inset + fny * lift,
                cz + (centZ - cz) * inset + fnz * lift,
                uc + (centU - uc) * inset, vcUv + (centV - vcUv) * inset,
                rc, gc, bc
            )
            vPtr += 6

            // Center inset triangle
            outIdx[iPtr++] = base + 3; outIdx[iPtr++] = base + 4; outIdx[iPtr++] = base + 5
            // 3 beveled perimeter chamfer quads (6 triangles)
            outIdx[iPtr++] = base;     outIdx[iPtr++] = base + 1; outIdx[iPtr++] = base + 4
            outIdx[iPtr++] = base;     outIdx[iPtr++] = base + 4; outIdx[iPtr++] = base + 3

            outIdx[iPtr++] = base + 1; outIdx[iPtr++] = base + 2; outIdx[iPtr++] = base + 5
            outIdx[iPtr++] = base + 1; outIdx[iPtr++] = base + 5; outIdx[iPtr++] = base + 4

            outIdx[iPtr++] = base + 2; outIdx[iPtr++] = base;     outIdx[iPtr++] = base + 3
            outIdx[iPtr++] = base + 2; outIdx[iPtr++] = base + 3; outIdx[iPtr++] = base + 5

            t += 3
        }

        val outNormals = computeSmoothNormals(outVerts, outIdx)
        return MeshData(
            vertices = outVerts,
            normals = outNormals,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 8. Noise Displace Modifier: deterministic 3D fBm value-noise displacement along
     * welded smooth vertex normals (keeps seams watertight).
     */
    fun applyNoiseDisplace(
        mesh: MeshData,
        strength: Float = 0.15f,
        frequency: Float = 2.5f,
        seed: Int = 42
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val safeStr = if (strength.isFinite()) strength.coerceIn(-4f, 4f) else 0.15f
        val safeFreq = if (frequency.isFinite()) frequency.coerceIn(0.1f, 32f) else 2.5f
        val vc = mesh.vertexCount
        val weldedNormals = computeWeldedSmoothNormals(mesh.vertices, mesh.indices)
        val outVerts = mesh.vertices.copyOf()

        for (i in 0 until vc) {
            val b3 = i * 3
            val vx = safeF(mesh.vertices[b3])
            val vy = safeF(mesh.vertices[b3 + 1])
            val vz = safeF(mesh.vertices[b3 + 2])
            val disp = sampleFbm3D(vx * safeFreq, vy * safeFreq, vz * safeFreq, seed) * safeStr
            outVerts[b3] = vx + weldedNormals[b3] * disp
            outVerts[b3 + 1] = vy + weldedNormals[b3 + 1] * disp
            outVerts[b3 + 2] = vz + weldedNormals[b3 + 2] * disp
        }

        val outNormals = computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = outNormals,
            version = System.nanoTime()
        )
    }

    /**
     * 9. Auto-UV Projection Modifier: distortion-free Triplanar Box or Cylindrical UV unwrap in [0, 1].
     */
    fun applyAutoUv(mesh: MeshData, mode: UvProjectionMode): MeshData {
        if (mesh.vertexCount == 0) return mesh
        val vc = mesh.vertexCount
        val bounds = mesh.computeLocalBounds()
        val spanX = (bounds.max.x - bounds.min.x).coerceAtLeast(1e-4f)
        val spanY = (bounds.max.y - bounds.min.y).coerceAtLeast(1e-4f)
        val spanZ = (bounds.max.z - bounds.min.z).coerceAtLeast(1e-4f)
        val cx = (bounds.min.x + bounds.max.x) * 0.5f
        val cz = (bounds.min.z + bounds.max.z) * 0.5f
        val normals = if (mesh.normals.size >= vc * 3) mesh.normals else computeSmoothNormals(mesh.vertices, mesh.indices)

        val outUvs = FloatArray(vc * 2)
        for (i in 0 until vc) {
            val b3 = i * 3
            val x = safeF(mesh.vertices[b3])
            val y = safeF(mesh.vertices[b3 + 1])
            val z = safeF(mesh.vertices[b3 + 2])
            val u: Float
            val v: Float
            when (mode) {
                UvProjectionMode.BOX -> {
                    val ax = abs(safeF(normals[b3]))
                    val ay = abs(safeF(normals[b3 + 1]))
                    val az = abs(safeF(normals[b3 + 2]))
                    if (ax >= ay && ax >= az) {
                        u = ((z - bounds.min.z) / spanZ).coerceIn(0f, 1f)
                        v = ((y - bounds.min.y) / spanY).coerceIn(0f, 1f)
                    } else if (ay >= ax && ay >= az) {
                        u = ((x - bounds.min.x) / spanX).coerceIn(0f, 1f)
                        v = ((z - bounds.min.z) / spanZ).coerceIn(0f, 1f)
                    } else {
                        u = ((x - bounds.min.x) / spanX).coerceIn(0f, 1f)
                        v = ((y - bounds.min.y) / spanY).coerceIn(0f, 1f)
                    }
                }
                UvProjectionMode.CYLINDRICAL -> {
                    val theta = atan2(z - cz, x - cx)
                    u = ((theta / (2f * PI.toFloat())) + 0.5f).coerceIn(0f, 1f)
                    v = ((y - bounds.min.y) / spanY).coerceIn(0f, 1f)
                }
            }
            outUvs[i * 2] = u
            outUvs[i * 2 + 1] = v
        }

        return mesh.copy(
            uvs = outUvs,
            version = System.nanoTime()
        )
    }

    // ---------- Shared Geometry & Noise Utilities ----------

    internal fun computeSmoothNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        val vc = vertices.size / 3
        val normals = FloatArray(vc * 3)
        var i = 0
        while (i + 2 < indices.size) {
            val ia = indices[i].coerceIn(0, vc - 1) * 3
            val ib = indices[i + 1].coerceIn(0, vc - 1) * 3
            val ic = indices[i + 2].coerceIn(0, vc - 1) * 3

            val abx = vertices[ib] - vertices[ia]
            val aby = vertices[ib + 1] - vertices[ia + 1]
            val abz = vertices[ib + 2] - vertices[ia + 2]
            val acx = vertices[ic] - vertices[ia]
            val acy = vertices[ic + 1] - vertices[ia + 1]
            val acz = vertices[ic + 2] - vertices[ia + 2]

            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx

            if (nx.isFinite() && ny.isFinite() && nz.isFinite()) {
                normals[ia] += nx; normals[ia + 1] += ny; normals[ia + 2] += nz
                normals[ib] += nx; normals[ib + 1] += ny; normals[ib + 2] += nz
                normals[ic] += nx; normals[ic + 1] += ny; normals[ic + 2] += nz
            }
            i += 3
        }

        for (v in 0 until vc) {
            val base = v * 3
            val nx = normals[base]
            val ny = normals[base + 1]
            val nz = normals[base + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                normals[base] = nx * inv
                normals[base + 1] = ny * inv
                normals[base + 2] = nz * inv
            } else {
                normals[base] = 0f
                normals[base + 1] = 1f
                normals[base + 2] = 0f
            }
        }
        return normals
    }

    private fun computeWeldedSmoothNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        val raw = computeSmoothNormals(vertices, indices)
        val vc = vertices.size / 3
        val sums = HashMap<Long, FloatArray>(vc)
        val keys = LongArray(vc)
        for (i in 0 until vc) {
            val k = quantizePosKey(vertices[i * 3], vertices[i * 3 + 1], vertices[i * 3 + 2])
            keys[i] = k
            val acc = sums.getOrPut(k) { FloatArray(3) }
            acc[0] += raw[i * 3]
            acc[1] += raw[i * 3 + 1]
            acc[2] += raw[i * 3 + 2]
        }
        val out = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val acc = sums[keys[i]]!!
            val len = sqrt(acc[0] * acc[0] + acc[1] * acc[1] + acc[2] * acc[2])
            if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                out[i * 3] = acc[0] * inv
                out[i * 3 + 1] = acc[1] * inv
                out[i * 3 + 2] = acc[2] * inv
            } else {
                out[i * 3] = 0f; out[i * 3 + 1] = 1f; out[i * 3 + 2] = 0f
            }
        }
        return out
    }

    internal fun sampleFbm3D(x: Float, y: Float, z: Float, seed: Int): Float {
        var freq = 1f
        var amp = 0.55f
        var sum = 0f
        var norm = 0f
        for (oct in 0 until 3) {
            sum += (valueNoise3D(x * freq, y * freq, z * freq, seed + oct * 1319) * 2f - 1f) * amp
            norm += amp
            freq *= 2.03f
            amp *= 0.48f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun valueNoise3D(x: Float, y: Float, z: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fy = y - iy
        val fz = z - iz
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val sz = fz * fz * (3f - 2f * fz)

        val c000 = hash3D(ix, iy, iz, seed)
        val c100 = hash3D(ix + 1, iy, iz, seed)
        val c010 = hash3D(ix, iy + 1, iz, seed)
        val c110 = hash3D(ix + 1, iy + 1, iz, seed)
        val c001 = hash3D(ix, iy, iz + 1, seed)
        val c101 = hash3D(ix + 1, iy, iz + 1, seed)
        val c011 = hash3D(ix, iy + 1, iz + 1, seed)
        val c111 = hash3D(ix + 1, iy + 1, iz + 1, seed)

        val x00 = c000 + (c100 - c000) * sx
        val x10 = c010 + (c110 - c010) * sx
        val x01 = c001 + (c101 - c001) * sx
        val x11 = c011 + (c111 - c011) * sx

        val y0 = x00 + (x10 - x00) * sy
        val y1 = x01 + (x11 - x01) * sy
        return y0 + (y1 - y0) * sz
    }

    private fun hash3D(x: Int, y: Int, z: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + z * 1274126177 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
    }

    private fun quantizePosKey(x: Float, y: Float, z: Float): Long {
        val qx = (safeF(x) * 1000f).roundToInt().toLong() + 0x100000L
        val qy = (safeF(y) * 1000f).roundToInt().toLong() + 0x100000L
        val qz = (safeF(z) * 1000f).roundToInt().toLong() + 0x100000L
        return ((qx and 0x1FFFFFL) shl 42) or ((qy and 0x1FFFFFL) shl 21) or (qz and 0x1FFFFFL)
    }

    private fun safeF(v: Float): Float = if (v.isFinite()) v else 0f

    private fun safeUv(arr: FloatArray, idx: Int): Float {
        if (idx !in arr.indices) return 0f
        val v = arr[idx]
        return if (v.isFinite()) v else 0f
    }

    private fun safeCol(arr: FloatArray, idx: Int): Float {
        if (idx !in arr.indices) return 1f
        val v = arr[idx]
        return if (v.isFinite()) v.coerceIn(0f, 1f) else 1f
    }
}
