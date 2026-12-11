package com.example.engine.gl

import kotlin.math.sqrt

/**
 * Zero-allocation Gribb-Hartmann 6-plane View-Projection frustum culler for OpenGL ES 3.0.
 * Extracts Left, Right, Bottom, Top, Near, Far clip planes into a pre-allocated [FloatArray]
 * of 24 floats (`nx, ny, nz, d` normalized per plane) so per-frame culling performs zero
 * heap allocations on the GL render thread.
 */
class FrustumCuller {

    // 6 planes x 4 floats (nx, ny, nz, d)
    private val planes = FloatArray(24)
    private var valid = false

    /**
     * Extracts and normalizes all 6 frustum planes from a 4x4 column-major OpenGL
     * View-Projection matrix (`proj * view`).
     */
    fun updateFromViewProj(viewProj: FloatArray) {
        if (viewProj.size < 16) {
            valid = false
            return
        }
        val m00 = viewProj[0]; val m01 = viewProj[4]; val m02 = viewProj[8]; val m03 = viewProj[12]
        val m10 = viewProj[1]; val m11 = viewProj[5]; val m12 = viewProj[9]; val m13 = viewProj[13]
        val m20 = viewProj[2]; val m21 = viewProj[6]; val m22 = viewProj[10]; val m23 = viewProj[14]
        val m30 = viewProj[3]; val m31 = viewProj[7]; val m32 = viewProj[11]; val m33 = viewProj[15]

        var allOk = true
        // Left: row3 + row0
        allOk = allOk and setNormalizedPlane(0, m30 + m00, m31 + m01, m32 + m02, m33 + m03)
        // Right: row3 - row0
        allOk = allOk and setNormalizedPlane(1, m30 - m00, m31 - m01, m32 - m02, m33 - m03)
        // Bottom: row3 + row1
        allOk = allOk and setNormalizedPlane(2, m30 + m10, m31 + m11, m32 + m12, m33 + m13)
        // Top: row3 - row1
        allOk = allOk and setNormalizedPlane(3, m30 - m10, m31 - m11, m32 - m12, m33 - m13)
        // Near: row3 + row2
        allOk = allOk and setNormalizedPlane(4, m30 + m20, m31 + m21, m32 + m22, m33 + m23)
        // Far: row3 - row2
        allOk = allOk and setNormalizedPlane(5, m30 - m20, m31 - m21, m32 - m22, m33 - m23)
        valid = allOk
    }

    /**
     * Returns `false` only when the bounding sphere `(cx, cy, cz, radius)` lies completely
     * outside at least one of the 6 frustum planes. Conservative: returns `true` for invalid
     * inputs or uninitialized frustum.
     */
    fun isSphereVisible(cx: Float, cy: Float, cz: Float, radius: Float): Boolean {
        if (!valid) return true
        if (!cx.isFinite() || !cy.isFinite() || !cz.isFinite() || !radius.isFinite()) return true
        val r = if (radius < 0f) 0f else radius
        for (i in 0 until 6) {
            val b = i * 4
            val dist = planes[b] * cx + planes[b + 1] * cy + planes[b + 2] * cz + planes[b + 3]
            if (dist < -r) return false
        }
        return true
    }

    /**
     * Zero-allocation 6-plane Axis-Aligned Bounding Box (AABB) frustum visibility test using
     * the positive-vertex (p-vertex) method. Returns `false` only when the AABB lies completely
     * outside at least one frustum plane. Conservative: returns `true` for invalid inputs or
     * uninitialized frustum.
     */
    fun isAabbVisible(
        minX: Float,
        minY: Float,
        minZ: Float,
        maxX: Float,
        maxY: Float,
        maxZ: Float
    ): Boolean {
        if (!valid) return true
        if (!minX.isFinite() || !minY.isFinite() || !minZ.isFinite() ||
            !maxX.isFinite() || !maxY.isFinite() || !maxZ.isFinite()
        ) return true
        for (i in 0 until 6) {
            val b = i * 4
            val nx = planes[b]
            val ny = planes[b + 1]
            val nz = planes[b + 2]
            val d = planes[b + 3]
            val px = if (nx >= 0f) maxX else minX
            val py = if (ny >= 0f) maxY else minY
            val pz = if (nz >= 0f) maxZ else minZ
            if (nx * px + ny * py + nz * pz + d < 0f) return false
        }
        return true
    }

    /**
     * Zero-allocation draw-distance culling check.
     * - Returns `true` whenever [cullDistance] `<= 0f` (distance culling disabled / always visible).
     * - Returns `false` when the bounding sphere's nearest point lies beyond [cullDistance] from
     *   camera position `(camX, camY, camZ)`.
     */
    fun isWithinDistance(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        camX: Float,
        camY: Float,
        camZ: Float,
        cullDistance: Float
    ): Boolean {
        if (cullDistance <= 0f || !cullDistance.isFinite()) return true
        if (!cx.isFinite() || !cy.isFinite() || !cz.isFinite()) return true
        val r = if (radius.isFinite() && radius > 0f) radius else 0f
        val dx = cx - camX
        val dy = cy - camY
        val dz = cz - camZ
        val maxDist = cullDistance + r
        return (dx * dx + dy * dy + dz * dz) <= (maxDist * maxDist)
    }

    /**
     * Zero-allocation Distance-LOD & Far-Culling classifier:
     * - `0` (`LOD_FULL`): within [lodDistance] (default 80m)
     * - `1` (`LOD_PROXY`): beyond [lodDistance] and within [farCullDistance] (default 400m)
     * - `2` (`LOD_CULLED`): beyond [farCullDistance]
     */
    fun classifyDistanceLod(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        camX: Float,
        camY: Float,
        camZ: Float,
        lodDistance: Float = 80f,
        farCullDistance: Float = 400f
    ): Byte {
        if (!cx.isFinite() || !cy.isFinite() || !cz.isFinite()) return 0
        val r = if (radius.isFinite() && radius > 0f) radius else 0f
        val dx = cx - camX
        val dy = cy - camY
        val dz = cz - camZ
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        val effDist = if (dist > r) dist - r else 0f
        if (farCullDistance > 0f && effDist > farCullDistance) return 2
        if (lodDistance > 0f && effDist > lodDistance) return 1
        return 0
    }

    /**
     * Copies normalized plane `planeIndex` (`0..5`) into `out4` without allocating.
     */
    fun copyPlane(planeIndex: Int, out4: FloatArray) {
        if (planeIndex !in 0..5 || out4.size < 4) return
        val b = planeIndex * 4
        out4[0] = planes[b]
        out4[1] = planes[b + 1]
        out4[2] = planes[b + 2]
        out4[3] = planes[b + 3]
    }

    /**
     * Copies all 6 normalized frustum planes (24 floats) into [out24] with zero heap allocations.
     */
    fun copyAllPlanes(out24: FloatArray) {
        if (out24.size < 24) return
        System.arraycopy(planes, 0, out24, 0, 24)
    }

    /**
     * Evaluates a full batch of scene object TRS matrices, parent-child hierarchies, and 6-plane
     * AABB frustum visibility tests in a single C++17 JNI call (with pure-Kotlin parity fallback).
     */
    fun batchTransformAndCull(
        count: Int,
        scratch: com.example.engine.model.NativeTurboBatchBridge.SceneCullScratchBuffer
    ): Int {
        if (count <= 0) return 0
        scratch.ensureCapacity(count)
        if (!valid) {
            for (i in 0 until 24) scratch.frustumPlanes24[i] = 0f
            // Neutral plane with positive d keeps all objects visible when frustum is uninitialized
            for (p in 0 until 6) scratch.frustumPlanes24[p * 4 + 3] = 1f
        } else {
            System.arraycopy(planes, 0, scratch.frustumPlanes24, 0, 24)
        }
        return com.example.engine.model.NativeTurboBatchBridge.batchTransformAndCull(
            count = count,
            parentIndices = scratch.parentIndices,
            positions = scratch.positions,
            rotationsDeg = scratch.rotationsDeg,
            scales = scratch.scales,
            localBoundsMinMax = scratch.localBoundsMinMax,
            frustumPlanes24 = scratch.frustumPlanes24,
            outWorldMatrices = scratch.outWorldMatrices,
            outVisible = scratch.outVisible
        )
    }

    fun isValid(): Boolean = valid

    private fun setNormalizedPlane(index: Int, a: Float, b: Float, c: Float, d: Float): Boolean {
        val base = index * 4
        if (!a.isFinite() || !b.isFinite() || !c.isFinite() || !d.isFinite()) {
            planes[base] = 0f; planes[base + 1] = 0f; planes[base + 2] = 0f; planes[base + 3] = 0f
            return false
        }
        val lenSq = a * a + b * b + c * c
        if (lenSq <= 1e-12f || !lenSq.isFinite()) {
            planes[base] = 0f; planes[base + 1] = 0f; planes[base + 2] = 0f; planes[base + 3] = 0f
            return false
        }
        val invLen = 1f / sqrt(lenSq)
        planes[base] = a * invLen
        planes[base + 1] = b * invLen
        planes[base + 2] = c * invLen
        planes[base + 3] = d * invLen
        return true
    }
}
