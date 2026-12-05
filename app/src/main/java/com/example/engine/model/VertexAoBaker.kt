package com.example.engine.model

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Zero-FPS-cost, O(N) pre-baked crevice Vertex Ambient Occlusion (AO) baker.
 *
 * Runs once at procedural mesh creation time (zero per-frame GPU or CPU overhead) and multiplies
 * bounded crevice darkening strictly in [MIN_AO]..[MAX_AO] (`0.64f..1.0f`) into vertex colors so
 * character joints, architectural eaves, windows, and foliage read with Blender-Cycles-like depth
 * without ever turning dark or muddy.
 */
object VertexAoBaker {

    const val MIN_AO = 0.64f
    const val MAX_AO = 1.0f

    /**
     * Bakes fast O(N) crevice AO into [mesh]'s vertex colors using:
     * 1. Ground proximity occlusion near `bounds.min.y` weighted by downward/sideways normals.
     * 2. Upward hemisphere sky accessibility (`0.5 + 0.5 * normal.y`).
     * 3. Local radial inward concavity relative to the mesh centroid.
     *
     * @param mesh Source procedural mesh.
     * @param strength Occlusion intensity (default `0.34f`).
     * @param skipMask Optional per-vertex mask (`true` skips AO, e.g. eyes/catchlights/emissive parts).
     * @param baseColorHex Fallback base color when [mesh] does not already carry vertex colors.
     */
    fun bakeCreviceAo(
        mesh: MeshData,
        strength: Float = 0.34f,
        skipMask: BooleanArray? = null,
        baseColorHex: Long = 0xFFFFFFFFL
    ): MeshData {
        val vertCount = mesh.vertices.size / 3
        if (vertCount <= 0) return mesh
        val safeStrength = if (strength.isFinite()) strength.coerceIn(0f, 1f) else 0.34f

        // Pass 1 (O(N)): compute bounding box & centroid
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var sumX = 0.0
        var sumY = 0.0
        var sumZ = 0.0
        var validCount = 0

        for (v in 0 until vertCount) {
            val idx = v * 3
            val vx = mesh.vertices[idx]
            val vy = mesh.vertices[idx + 1]
            val vz = mesh.vertices[idx + 2]
            if (!vx.isFinite() || !vy.isFinite() || !vz.isFinite()) continue
            if (vx < minX) minX = vx
            if (vy < minY) minY = vy
            if (vz < minZ) minZ = vz
            if (vx > maxX) maxX = vx
            if (vy > maxY) maxY = vy
            if (vz > maxZ) maxZ = vz
            sumX += vx
            sumY += vy
            sumZ += vz
            validCount++
        }
        if (validCount == 0) return mesh

        val cx = (sumX / validCount).toFloat()
        val cz = (sumZ / validCount).toFloat()
        val heightSpan = max(maxY - minY, 1e-4f)
        val halfSpanX = (maxX - minX) * 0.5f
        val halfSpanZ = (maxZ - minZ) * 0.5f
        val maxRadial = max(sqrt(halfSpanX * halfSpanX + halfSpanZ * halfSpanZ), 1e-4f)

        val hasExistingColors = mesh.useVertexColors && mesh.colors.size >= vertCount * 3
        val fallbackR = ((baseColorHex shr 16) and 0xFF) / 255f
        val fallbackG = ((baseColorHex shr 8) and 0xFF) / 255f
        val fallbackB = (baseColorHex and 0xFF) / 255f

        val outColors = FloatArray(vertCount * 3)
        val hasNormals = mesh.normals.size >= vertCount * 3

        // Pass 2 (O(N)): evaluate bounded crevice AO factor [0.64f, 1.0f] per vertex
        for (v in 0 until vertCount) {
            val idx = v * 3
            val baseR = if (hasExistingColors && mesh.colors[idx].isFinite()) mesh.colors[idx].coerceIn(0f, 1f) else fallbackR
            val baseG = if (hasExistingColors && mesh.colors[idx + 1].isFinite()) mesh.colors[idx + 1].coerceIn(0f, 1f) else fallbackG
            val baseB = if (hasExistingColors && mesh.colors[idx + 2].isFinite()) mesh.colors[idx + 2].coerceIn(0f, 1f) else fallbackB

            if (safeStrength <= 1e-4f || (skipMask != null && v < skipMask.size && skipMask[v])) {
                outColors[idx] = baseR
                outColors[idx + 1] = baseG
                outColors[idx + 2] = baseB
                continue
            }

            val vx = mesh.vertices[idx].let { if (it.isFinite()) it else cx }
            val vy = mesh.vertices[idx + 1].let { if (it.isFinite()) it else minY }
            val vz = mesh.vertices[idx + 2].let { if (it.isFinite()) it else cz }

            var nx = if (hasNormals && mesh.normals[idx].isFinite()) mesh.normals[idx] else 0f
            var ny = if (hasNormals && mesh.normals[idx + 1].isFinite()) mesh.normals[idx + 1] else 1f
            var nz = if (hasNormals && mesh.normals[idx + 2].isFinite()) mesh.normals[idx + 2] else 0f
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            if (nLen > 1e-5f) {
                nx /= nLen; ny /= nLen; nz /= nLen
            } else {
                nx = 0f; ny = 1f; nz = 0f
            }

            // 1. Ground proximity occlusion (strongest near mesh base when facing sideways/downward)
            val relY = ((vy - minY) / heightSpan).coerceIn(0f, 1f)
            val groundBand = (1f - (relY / 0.28f).coerceIn(0f, 1f))
            val downSideWeight = 0.35f + 0.65f * (1f - ny.coerceIn(0f, 1f))
            val groundOccl = groundBand * downSideWeight

            // 2. Upward hemisphere sky accessibility (0.5 + 0.5 * normal.y)
            val hemiAccess = (0.5f + 0.5f * ny).coerceIn(0f, 1f)
            val hemiOccl = 1f - hemiAccess

            // 3. Local radial inward concavity relative to horizontal mesh centroid
            val dx = vx - cx
            val dz = vz - cz
            val rad = sqrt(dx * dx + dz * dz)
            val radNorm = (rad / maxRadial).coerceIn(0f, 1f)
            val inwardDot = if (rad > 1e-4f) {
                (-(dx * nx + dz * nz) / rad).coerceIn(0f, 1f)
            } else {
                0f
            }
            val concavityOccl = ((1f - radNorm) * 0.65f + inwardDot * 0.35f).coerceIn(0f, 1f)

            val combinedOccl = (groundOccl * 0.38f + hemiOccl * 0.40f + concavityOccl * 0.22f).coerceIn(0f, 1f)
            val ao = (1f - combinedOccl * safeStrength).coerceIn(MIN_AO, MAX_AO)

            outColors[idx] = (baseR * ao).coerceIn(0f, 1f)
            outColors[idx + 1] = (baseG * ao).coerceIn(0f, 1f)
            outColors[idx + 2] = (baseB * ao).coerceIn(0f, 1f)
        }

        return mesh.copy(colors = outColors, useVertexColors = true)
    }
}
