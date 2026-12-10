package com.example.engine.model

import kotlin.math.abs
import kotlin.math.sqrt

enum class SculptBrush(val label: String) {
    GRAB("Grab"),
    SMOOTH("Smooth"),
    INFLATE("Inflate"),
    PINCH("Pinch");

    companion object {
        fun fromString(raw: String): SculptBrush = entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true)
        } ?: GRAB
    }
}

data class SculptResult(
    val ok: Boolean,
    val mesh: MeshData,
    val affectedVertices: Int,
    val message: String
)

/**
 * Lightweight mobile-safe X-Mirror Symmetry Sculpt Engine.
 * Supports GRAB, SMOOTH, INFLATE, and PINCH brushes with exact X-axis mirror symmetry
 * and a hard vertex cap of [MAX_SCULPT_VERTICES] (60,000) to protect mobile RAM & 60 FPS UX.
 */
object SymmetrySculptEngine {

    const val MAX_SCULPT_VERTICES = 60_000

    fun applyBrush(
        mesh: MeshData,
        brush: SculptBrush,
        centerLocal: Vec3,
        deltaLocal: Vec3 = Vec3(0f, 0.04f, 0f),
        radius: Float = 0.35f,
        strength: Float = 0.45f,
        mirrorX: Boolean = true
    ): SculptResult {
        val vc = mesh.vertexCount
        if (vc == 0) {
            return SculptResult(false, mesh, 0, "Selected mesh has no vertices.")
        }
        if (vc > MAX_SCULPT_VERTICES) {
            return SculptResult(
                ok = false,
                mesh = mesh,
                affectedVertices = 0,
                message = "Sculpt limit is $MAX_SCULPT_VERTICES vertices (mesh has $vc). Decimate first."
            )
        }

        val safeRadius = radius.coerceIn(0.04f, 3.0f)
        val safeRadiusSq = safeRadius * safeRadius
        val safeStrength = strength.coerceIn(0.02f, 1.0f)

        val origVerts = mesh.vertices
        val outVerts = origVerts.copyOf()
        val origNorms = mesh.normals
        val adjacency = if (brush == SculptBrush.SMOOTH) buildAdjacency(vc, mesh.indices) else null

        val mirroredCenter = Vec3(-centerLocal.x, centerLocal.y, centerLocal.z)
        val mirroredDelta = Vec3(-deltaLocal.x, deltaLocal.y, deltaLocal.z)
        val shouldMirror = mirrorX && abs(centerLocal.x) > 1e-4f

        var affected = 0
        for (vi in 0 until vc) {
            val i3 = vi * 3
            val vx = origVerts[i3]
            val vy = origVerts[i3 + 1]
            val vz = origVerts[i3 + 2]

            var dxSum = 0f
            var dySum = 0f
            var dzSum = 0f
            var touched = false

            // Primary stroke contribution
            val pDx = vx - centerLocal.x
            val pDy = vy - centerLocal.y
            val pDz = vz - centerLocal.z
            val pDistSq = pDx * pDx + pDy * pDy + pDz * pDz
            if (pDistSq < safeRadiusSq) {
                val u = 1f - (pDistSq / safeRadiusSq)
                val falloff = u * u * safeStrength
                val disp = computeBrushDisp(
                    brush = brush,
                    vi = vi,
                    vx = vx, vy = vy, vz = vz,
                    center = centerLocal,
                    delta = deltaLocal,
                    falloff = falloff,
                    origVerts = origVerts,
                    origNorms = origNorms,
                    adjacency = adjacency
                )
                dxSum += disp.x
                dySum += disp.y
                dzSum += disp.z
                touched = true
            }

            // Symmetric X-mirror stroke contribution
            if (shouldMirror) {
                val mDx = vx - mirroredCenter.x
                val mDy = vy - mirroredCenter.y
                val mDz = vz - mirroredCenter.z
                val mDistSq = mDx * mDx + mDy * mDy + mDz * mDz
                if (mDistSq < safeRadiusSq) {
                    val u = 1f - (mDistSq / safeRadiusSq)
                    // Avoid double-pushing exact centerline vertices (|x| < 1e-4)
                    val centerScale = if (abs(vx) < 1e-4f && pDistSq < safeRadiusSq) 0.5f else 1f
                    val falloff = u * u * safeStrength * centerScale
                    val disp = computeBrushDisp(
                        brush = brush,
                        vi = vi,
                        vx = vx, vy = vy, vz = vz,
                        center = mirroredCenter,
                        delta = mirroredDelta,
                        falloff = falloff,
                        origVerts = origVerts,
                        origNorms = origNorms,
                        adjacency = adjacency
                    )
                    dxSum += disp.x
                    dySum += disp.y
                    dzSum += disp.z
                    touched = true
                }
            }

            if (touched) {
                val nx = vx + dxSum
                val ny = vy + dySum
                val nz = vz + dzSum
                if (nx.isFinite() && ny.isFinite() && nz.isFinite()) {
                    outVerts[i3] = nx
                    outVerts[i3 + 1] = ny
                    outVerts[i3 + 2] = nz
                    affected++
                }
            }
        }

        if (affected == 0) {
            return SculptResult(true, mesh, 0, "No vertices inside brush radius.")
        }

        val recomputedNorms = recomputeSmoothNormals(outVerts, mesh.indices, vc)
        val sculpted = mesh.copy(
            vertices = outVerts,
            normals = recomputedNorms
        ).bumpVersion()

        return SculptResult(
            ok = true,
            mesh = sculpted,
            affectedVertices = affected,
            message = "${brush.label} sculpt updated $affected vertices"
        )
    }

    private fun computeBrushDisp(
        brush: SculptBrush,
        vi: Int,
        vx: Float,
        vy: Float,
        vz: Float,
        center: Vec3,
        delta: Vec3,
        falloff: Float,
        origVerts: FloatArray,
        origNorms: FloatArray,
        adjacency: Array<IntArray>?
    ): Vec3 {
        return when (brush) {
            SculptBrush.GRAB -> Vec3(delta.x * falloff, delta.y * falloff, delta.z * falloff)
            SculptBrush.INFLATE -> {
                val i3 = vi * 3
                val nx = if (i3 + 2 < origNorms.size) origNorms[i3] else 0f
                val ny = if (i3 + 2 < origNorms.size) origNorms[i3 + 1] else 1f
                val nz = if (i3 + 2 < origNorms.size) origNorms[i3 + 2] else 0f
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                val step = 0.06f * falloff
                Vec3((nx / nLen) * step, (ny / nLen) * step, (nz / nLen) * step)
            }
            SculptBrush.PINCH -> {
                val pull = (0.35f * falloff).coerceIn(0f, 0.75f)
                Vec3((center.x - vx) * pull, (center.y - vy) * pull, (center.z - vz) * pull)
            }
            SculptBrush.SMOOTH -> {
                val nbrs = adjacency?.getOrNull(vi)
                if (nbrs == null || nbrs.isEmpty()) return Vec3.ZERO
                var ax = 0f; var ay = 0f; var az = 0f
                for (n in nbrs) {
                    val n3 = n * 3
                    ax += origVerts[n3]
                    ay += origVerts[n3 + 1]
                    az += origVerts[n3 + 2]
                }
                val inv = 1f / nbrs.size.toFloat()
                val w = (0.55f * falloff).coerceIn(0f, 0.85f)
                Vec3((ax * inv - vx) * w, (ay * inv - vy) * w, (az * inv - vz) * w)
            }
        }
    }

    private fun buildAdjacency(vc: Int, indices: IntArray): Array<IntArray> {
        val lists = Array(vc) { ArrayList<Int>(6) }
        fun add(a: Int, b: Int) {
            if (a !in 0 until vc || b !in 0 until vc || a == b) return
            if (!lists[a].contains(b)) lists[a].add(b)
        }
        var t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]
            val b = indices[t + 1]
            val c = indices[t + 2]
            add(a, b); add(b, a)
            add(b, c); add(c, b)
            add(c, a); add(a, c)
            t += 3
        }
        return Array(vc) { i -> IntArray(lists[i].size) { lists[i][it] } }
    }

    private fun recomputeSmoothNormals(verts: FloatArray, indices: IntArray, vc: Int): FloatArray {
        val norms = FloatArray(vc * 3)
        var t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]
            val b = indices[t + 1]
            val c = indices[t + 2]
            if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                val a3 = a * 3; val b3 = b * 3; val c3 = c * 3
                val abx = verts[b3] - verts[a3]
                val aby = verts[b3 + 1] - verts[a3 + 1]
                val abz = verts[b3 + 2] - verts[a3 + 2]
                val acx = verts[c3] - verts[a3]
                val acy = verts[c3 + 1] - verts[a3 + 1]
                val acz = verts[c3 + 2] - verts[a3 + 2]
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                norms[a3] += nx; norms[a3 + 1] += ny; norms[a3 + 2] += nz
                norms[b3] += nx; norms[b3 + 1] += ny; norms[b3 + 2] += nz
                norms[c3] += nx; norms[c3 + 1] += ny; norms[c3 + 2] += nz
            }
            t += 3
        }
        for (i in 0 until vc) {
            val i3 = i * 3
            val nx = norms[i3]; val ny = norms[i3 + 1]; val nz = norms[i3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                norms[i3] = nx / len
                norms[i3 + 1] = ny / len
                norms[i3 + 2] = nz / len
            } else {
                norms[i3] = 0f; norms[i3 + 1] = 1f; norms[i3 + 2] = 0f
            }
        }
        return norms
    }
}
