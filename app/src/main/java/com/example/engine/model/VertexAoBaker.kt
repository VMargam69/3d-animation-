package com.example.engine.model

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Zero-FPS-cost, 0-MB-texture-RAM pre-baked crevice Vertex Ambient Occlusion (AO) baker.
 *
 * Runs once at procedural mesh creation or multi-part join time (zero per-frame GPU/CPU overhead).
 * Provides:
 * - [bakeCreviceAo]: fast O(N) single-part heuristic bounded strictly in [MIN_AO]..[MAX_AO].
 * - [bakeMultiPartCreviceAndCavityAo]: studio-grade raytraced-inspired multi-bounce colored
 *   crevice, 1-ring mean-curvature cavity/ridge, and spatial-hash inter-part contact AO using the
 *   Jimenez SIGGRAPH 2016 / Google Filament cubic polynomial in linear RGB space.
 */
object VertexAoBaker {

    const val MIN_AO = 0.64f
    const val MAX_AO = 1.0f
    const val MAX_RIDGE_LIFT = 1.04f
    const val MAX_CONTACT_AO_VERTS = 60_000

    private const val MAX_NEIGHBORS_PER_CELL = 24
    private const val MAX_EDGE_DEGREE_FOR_SMOOTH = 64

    private val PROTECTED_PART_TOKENS = arrayOf(
        "eye", "sclera", "iris", "pupil", "cornea", "glint", "catchlight",
        "teeth", "tooth", "lamp", "glow", "bulb", "led", "neon"
    )

    /**
     * Returns `true` when [name] identifies an eye, teeth, or emissive/glowing sub-part whose
     * vertex colors must stay untouched by AO darkening or ridge lifting.
     */
    fun isAoProtectedPartName(name: String): Boolean {
        if (name.isEmpty()) return false
        val low = name.lowercase()
        for (token in PROTECTED_PART_TOKENS) {
            if (low.contains(token)) return true
        }
        return false
    }

    /** IEC 61966-2-1 sRGB -> linear RGB transfer function for a single channel in `[0, 1]`. */
    internal fun srgbToLinear(c: Float): Float {
        val v = if (c.isFinite()) c.coerceIn(0f, 1f) else 0f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    /** IEC 61966-2-1 linear RGB -> sRGB transfer function for a single channel in `[0, 1]`. */
    internal fun linearToSrgb(c: Float): Float {
        val v = if (c.isFinite()) c.coerceIn(0f, 1f) else 0f
        return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }

    /**
     * Jimenez SIGGRAPH 2016 / Google Filament `gtaoMultiBounce` cubic polynomial evaluated per
     * linear RGB channel. Brighter/saturated albedo channels bounce more light inside crevices so
     * shadows stay richly tinted instead of turning muddy grey.
     */
    internal fun evaluateMultiBounceAoChannel(visibility: Float, linearAlbedo: Float): Float {
        val x = if (visibility.isFinite()) visibility.coerceIn(0f, 1f) else 1f
        val albedo = if (linearAlbedo.isFinite()) linearAlbedo.coerceIn(0f, 1f) else 0f
        val a = 2.0404f * albedo - 0.3324f
        val b = -4.7951f * albedo + 0.6417f
        val c = 2.7552f * albedo + 0.6903f
        val poly = max(x, ((x * a + b) * x + c) * x)
        return poly.coerceIn(0f, 1f)
    }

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

    /**
     * Physically-based multi-bounce colored crevice, 1-ring mean-curvature cavity/ridge, and
     * spatial-hash inter-part contact AO baker for single or joined multi-part assemblies.
     *
     * Pass 1: Deduplicated undirected edges + inverse-length-weighted 1-ring mean-curvature
     *         (positive dot -> concave crevice darkening, negative dot -> subtle convex ridge lift).
     * Pass 2: Spatial-hash inter-part contact proximity AO (skipped gracefully if vertex count
     *         exceeds [MAX_CONTACT_AO_VERTS] or only a single part is present).
     * Pass 3: Scalar visibility assembly + 1-pass same-part topology smoothing (`0.65 / 0.35`).
     * Pass 4: Linear-space multi-bounce colored AO (`evaluateMultiBounceAoChannel`) + subtle ridge
     *         lift (capped at [MAX_RIDGE_LIFT]). Vertices flagged in [skipMask] are preserved verbatim.
     */
    fun bakeMultiPartCreviceAndCavityAo(
        mesh: MeshData,
        partIds: IntArray? = null,
        strength: Float = 0.28f,
        cavityStrength: Float = 0.24f,
        contactStrength: Float = 0.36f,
        skipMask: BooleanArray? = null,
        baseColorHex: Long = 0xFFFFFFFFL
    ): MeshData {
        val vertCount = mesh.vertices.size / 3
        if (vertCount <= 0) return mesh

        val safeStrength = if (strength.isFinite()) strength.coerceIn(0f, 1f) else 0.28f
        val safeCavity = if (cavityStrength.isFinite()) cavityStrength.coerceIn(0f, 1f) else 0.24f
        val safeContact = if (contactStrength.isFinite()) contactStrength.coerceIn(0f, 1f) else 0.36f

        val hasExistingColors = mesh.useVertexColors && mesh.colors.size >= vertCount * 3
        val fallbackR = ((baseColorHex shr 16) and 0xFF) / 255f
        val fallbackG = ((baseColorHex shr 8) and 0xFF) / 255f
        val fallbackB = (baseColorHex and 0xFF) / 255f

        val outColors = FloatArray(vertCount * 3)
        if (safeStrength <= 1e-4f && safeCavity <= 1e-4f && safeContact <= 1e-4f) {
            for (v in 0 until vertCount) {
                val idx = v * 3
                outColors[idx] = if (hasExistingColors && mesh.colors[idx].isFinite()) mesh.colors[idx].coerceIn(0f, 1f) else fallbackR
                outColors[idx + 1] = if (hasExistingColors && mesh.colors[idx + 1].isFinite()) mesh.colors[idx + 1].coerceIn(0f, 1f) else fallbackG
                outColors[idx + 2] = if (hasExistingColors && mesh.colors[idx + 2].isFinite()) mesh.colors[idx + 2].coerceIn(0f, 1f) else fallbackB
            }
            return mesh.copy(colors = outColors, useVertexColors = true)
        }

        // Compute bounds and normalized vertex normals once.
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var validCount = 0

        val normX = FloatArray(vertCount)
        val normY = FloatArray(vertCount)
        val normZ = FloatArray(vertCount)
        val hasNormals = mesh.normals.size >= vertCount * 3

        for (v in 0 until vertCount) {
            val idx = v * 3
            val vx = mesh.vertices[idx]
            val vy = mesh.vertices[idx + 1]
            val vz = mesh.vertices[idx + 2]
            if (vx.isFinite() && vy.isFinite() && vz.isFinite()) {
                if (vx < minX) minX = vx; if (vx > maxX) maxX = vx
                if (vy < minY) minY = vy; if (vy > maxY) maxY = vy
                if (vz < minZ) minZ = vz; if (vz > maxZ) maxZ = vz
                validCount++
            }
            var nx = if (hasNormals && mesh.normals[idx].isFinite()) mesh.normals[idx] else 0f
            var ny = if (hasNormals && mesh.normals[idx + 1].isFinite()) mesh.normals[idx + 1] else 1f
            var nz = if (hasNormals && mesh.normals[idx + 2].isFinite()) mesh.normals[idx + 2] else 0f
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            if (nLen > 1e-5f) {
                nx /= nLen; ny /= nLen; nz /= nLen
            } else {
                nx = 0f; ny = 1f; nz = 0f
            }
            normX[v] = nx
            normY[v] = ny
            normZ[v] = nz
        }
        if (validCount == 0) return mesh

        val spanX = max(maxX - minX, 1e-4f)
        val spanY = max(maxY - minY, 1e-4f)
        val spanZ = max(maxZ - minZ, 1e-4f)
        val diag = max(sqrt(spanX * spanX + spanY * spanY + spanZ * spanZ), 1e-4f)

        val resolvedPartIds = partIds?.takeIf { it.size >= vertCount }
        val hasMultiParts = if (resolvedPartIds != null) {
            val firstId = resolvedPartIds[0]
            var foundDiff = false
            for (v in 1 until vertCount) {
                if (resolvedPartIds[v] != firstId) {
                    foundDiff = true
                    break
                }
            }
            foundDiff
        } else {
            false
        }

        // Pass 1: Deduplicated undirected edges + inverse-length-weighted 1-ring mean curvature.
        val curvSum = FloatArray(vertCount)
        val curvWeight = FloatArray(vertCount)
        val edgeCount = mesh.indices.size
        val seenEdges = HashSet<Long>(max(16, edgeCount))
        val smoothNeighborSum = FloatArray(vertCount)
        val smoothNeighborCount = IntArray(vertCount)
        val edgeA = ArrayList<Int>(max(16, edgeCount / 2))
        val edgeB = ArrayList<Int>(max(16, edgeCount / 2))

        fun addEdge(uRaw: Int, wRaw: Int) {
            if (uRaw == wRaw || uRaw !in 0 until vertCount || wRaw !in 0 until vertCount) return
            val u = min(uRaw, wRaw)
            val w = max(uRaw, wRaw)
            val key = (u.toLong() shl 32) or (w.toLong() and 0xFFFFFFFFL)
            if (!seenEdges.add(key)) return

            edgeA.add(u)
            edgeB.add(w)

            val ux = mesh.vertices[u * 3]; val uy = mesh.vertices[u * 3 + 1]; val uz = mesh.vertices[u * 3 + 2]
            val wx = mesh.vertices[w * 3]; val wy = mesh.vertices[w * 3 + 1]; val wz = mesh.vertices[w * 3 + 2]
            if (!ux.isFinite() || !uy.isFinite() || !uz.isFinite() ||
                !wx.isFinite() || !wy.isFinite() || !wz.isFinite()
            ) return

            val dx = wx - ux
            val dy = wy - uy
            val dz = wz - uz
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist < 1e-6f || !dist.isFinite()) return

            val invDist = 1f / dist
            val dirX = dx * invDist
            val dirY = dy * invDist
            val dirZ = dz * invDist

            // Positive signed projection means neighbor lies *in front* of the tangent plane (concave crease).
            val dotU = dirX * normX[u] + dirY * normY[u] + dirZ * normZ[u]
            val dotW = -(dirX * normX[w] + dirY * normY[w] + dirZ * normZ[w])

            curvSum[u] += dotU * invDist
            curvWeight[u] += invDist
            curvSum[w] += dotW * invDist
            curvWeight[w] += invDist
        }

        var ti = 0
        while (ti + 2 < edgeCount) {
            val a = mesh.indices[ti]
            val b = mesh.indices[ti + 1]
            val c = mesh.indices[ti + 2]
            addEdge(a, b)
            addEdge(b, c)
            addEdge(c, a)
            ti += 3
        }

        // Pass 2: Spatial-hash inter-part contact proximity AO.
        val contactOccl = FloatArray(vertCount)
        if (hasMultiParts && resolvedPartIds != null && safeContact > 1e-4f && vertCount <= MAX_CONTACT_AO_VERTS) {
            val contactRadius = (diag * 0.048f).coerceIn(0.025f, 0.12f)
            val contactRadiusSq = contactRadius * contactRadius
            val invCell = 1f / contactRadius
            val grid = HashMap<Long, MutableList<Int>>(min(vertCount, 32_768))

            for (v in 0 until vertCount) {
                val idx = v * 3
                val vx = mesh.vertices[idx]
                val vy = mesh.vertices[idx + 1]
                val vz = mesh.vertices[idx + 2]
                if (!vx.isFinite() || !vy.isFinite() || !vz.isFinite()) continue
                val key = cellKey(floor(vx * invCell).toInt(), floor(vy * invCell).toInt(), floor(vz * invCell).toInt())
                grid.getOrPut(key) { ArrayList(4) }.add(v)
            }

            for (v in 0 until vertCount) {
                if (skipMask != null && v < skipMask.size && skipMask[v]) continue
                val idx = v * 3
                val vx = mesh.vertices[idx]
                val vy = mesh.vertices[idx + 1]
                val vz = mesh.vertices[idx + 2]
                if (!vx.isFinite() || !vy.isFinite() || !vz.isFinite()) continue

                val myPart = resolvedPartIds[v]
                val nx = normX[v]
                val ny = normY[v]
                val nz = normZ[v]
                val gx = floor(vx * invCell).toInt()
                val gy = floor(vy * invCell).toInt()
                val gz = floor(vz * invCell).toInt()

                var maxOcc = 0f
                var sumOcc = 0f
                var hitCount = 0

                for (ox in -1..1) {
                    for (oy in -1..1) {
                        for (oz in -1..1) {
                            val list = grid[cellKey(gx + ox, gy + oy, gz + oz)] ?: continue
                            val limit = min(list.size, MAX_NEIGHBORS_PER_CELL)
                            for (ci in 0 until limit) {
                                val nb = list[ci]
                                if (nb == v || resolvedPartIds[nb] == myPart) continue
                                if (skipMask != null && nb < skipMask.size && skipMask[nb]) continue

                                val nIdx = nb * 3
                                val dx = mesh.vertices[nIdx] - vx
                                val dy = mesh.vertices[nIdx + 1] - vy
                                val dz = mesh.vertices[nIdx + 2] - vz
                                val dSq = dx * dx + dy * dy + dz * dz
                                if (dSq >= contactRadiusSq) continue

                                val dist = sqrt(max(dSq, 1e-10f))
                                val hemiDot = if (dSq <= 1e-6f) 1f else (dx * nx + dy * ny + dz * nz) / dist
                                if (hemiDot <= 0.12f) continue

                                val prox = (1f - dist / contactRadius).coerceIn(0f, 1f)
                                val falloff = prox * prox * ((hemiDot - 0.12f) / 0.88f).coerceIn(0f, 1f)
                                if (falloff > maxOcc) maxOcc = falloff
                                sumOcc += falloff
                                hitCount++
                            }
                        }
                    }
                }

                if (hitCount > 0) {
                    val avgOcc = sumOcc / hitCount
                    contactOccl[v] = (maxOcc * 0.7f + avgOcc * 0.3f).coerceIn(0f, 1f)
                }
            }
        }

        // Pass 3: Scalar visibility & ridge lift assembly + 1-pass same-part topology smoothing.
        val rawVis = FloatArray(vertCount)
        val ridgeLiftArr = FloatArray(vertCount)

        for (v in 0 until vertCount) {
            val idx = v * 3
            val vy = mesh.vertices[idx + 1].let { if (it.isFinite()) it else minY }
            val ny = normY[v]

            val relY = ((vy - minY) / spanY).coerceIn(0f, 1f)
            val groundBand = 1f - (relY / 0.28f).coerceIn(0f, 1f)
            val downSideWeight = 0.35f + 0.65f * (1f - ny.coerceIn(0f, 1f))
            val groundOccl = groundBand * downSideWeight

            val hemiOccl = 1f - (0.5f + 0.5f * ny).coerceIn(0f, 1f)
            val macroOccl = (groundOccl * 0.45f + hemiOccl * 0.55f).coerceIn(0f, 1f)

            val curvature = if (curvWeight[v] > 1e-6f) {
                (curvSum[v] / curvWeight[v]).coerceIn(-1f, 1f)
            } else {
                0f
            }
            val cavityOccl = if (curvature > 0.04f) {
                ((curvature - 0.04f) / 0.65f).coerceIn(0f, 1f)
            } else {
                0f
            }
            val ridge = if (curvature < -0.06f && safeCavity > 1e-4f) {
                ((-curvature - 0.06f) / 0.75f).coerceIn(0f, 1f) * safeCavity
            } else {
                0f
            }
            ridgeLiftArr[v] = (1f + ridge * (MAX_RIDGE_LIFT - 1f)).coerceIn(1f, MAX_RIDGE_LIFT)

            val totalOccl = (
                macroOccl * safeStrength +
                    cavityOccl * safeCavity +
                    contactOccl[v] * safeContact
                ).coerceIn(0f, 1f)
            rawVis[v] = (1f - totalOccl).coerceIn(MIN_AO, MAX_AO)
        }

        // Smooth visibility strictly across edges within the same partId so seams stay crisp.
        for (ei in 0 until edgeA.size) {
            val u = edgeA[ei]
            val w = edgeB[ei]
            if (resolvedPartIds != null && resolvedPartIds[u] != resolvedPartIds[w]) continue
            if (smoothNeighborCount[u] < MAX_EDGE_DEGREE_FOR_SMOOTH) {
                smoothNeighborSum[u] += rawVis[w]
                smoothNeighborCount[u]++
            }
            if (smoothNeighborCount[w] < MAX_EDGE_DEGREE_FOR_SMOOTH) {
                smoothNeighborSum[w] += rawVis[u]
                smoothNeighborCount[w]++
            }
        }

        // Pass 4: Linear-space Jimenez multi-bounce colored AO + subtle convex ridge lift.
        for (v in 0 until vertCount) {
            val idx = v * 3
            val baseR = if (hasExistingColors && mesh.colors[idx].isFinite()) mesh.colors[idx].coerceIn(0f, 1f) else fallbackR
            val baseG = if (hasExistingColors && mesh.colors[idx + 1].isFinite()) mesh.colors[idx + 1].coerceIn(0f, 1f) else fallbackG
            val baseB = if (hasExistingColors && mesh.colors[idx + 2].isFinite()) mesh.colors[idx + 2].coerceIn(0f, 1f) else fallbackB

            if (skipMask != null && v < skipMask.size && skipMask[v]) {
                outColors[idx] = baseR
                outColors[idx + 1] = baseG
                outColors[idx + 2] = baseB
                continue
            }

            val vis = if (smoothNeighborCount[v] > 0) {
                (rawVis[v] * 0.65f + (smoothNeighborSum[v] / smoothNeighborCount[v]) * 0.35f)
                    .coerceIn(MIN_AO, MAX_AO)
            } else {
                rawVis[v]
            }
            val lift = ridgeLiftArr[v]

            val linR = srgbToLinear(baseR)
            val linG = srgbToLinear(baseG)
            val linB = srgbToLinear(baseB)

            val outLinR = (linR * evaluateMultiBounceAoChannel(vis, linR) * lift).coerceIn(0f, 1f)
            val outLinG = (linG * evaluateMultiBounceAoChannel(vis, linG) * lift).coerceIn(0f, 1f)
            val outLinB = (linB * evaluateMultiBounceAoChannel(vis, linB) * lift).coerceIn(0f, 1f)

            outColors[idx] = linearToSrgb(outLinR).coerceIn(0f, 1f)
            outColors[idx + 1] = linearToSrgb(outLinG).coerceIn(0f, 1f)
            outColors[idx + 2] = linearToSrgb(outLinB).coerceIn(0f, 1f)
        }

        return mesh.copy(colors = outColors, useVertexColors = true)
    }

    private fun cellKey(gx: Int, gy: Int, gz: Int): Long {
        val kx = (gx.toLong() + 1_048_576L) and 0x1FFFFFL
        val ky = (gy.toLong() + 1_048_576L) and 0x1FFFFFL
        val kz = (gz.toLong() + 1_048_576L) and 0x1FFFFFL
        return (kx shl 42) or (ky shl 21) or kz
    }
}
