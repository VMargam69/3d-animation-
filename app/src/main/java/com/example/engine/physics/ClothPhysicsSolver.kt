package com.example.engine.physics

import androidx.compose.runtime.Immutable
import com.example.engine.model.MeshData
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class ClothPreset(
    val label: String,
    val defaultColorHex: Long,
    val defaultWidth: Float,
    val defaultHeight: Float,
    val defaultWind: Float
) {
    FLAG("Flag", 0xFFEA580C, 1.6f, 1.05f, 5.2f),
    CURTAIN("Curtain", 0xFF7C3AED, 1.5f, 1.95f, 2.0f),
    CAPE("Cape", 0xFFDC2626, 1.15f, 1.45f, 3.8f),
    DUPATTA("Dupatta", 0xFFEC4899, 1.75f, 0.85f, 3.4f)
}

enum class ClothMaterialPreset(
    val label: String,
    val massPerVertex: Float,
    val stretchStiffness: Float,
    val bendStiffness: Float,
    val dampingRatio: Float,
    val windResponse: Float,
    val defaultColorHex: Long
) {
    SILK("Silk", 0.12f, 2400f, 16f, 0.08f, 1.85f, 0xFFE11D48),
    COTTON("Cotton", 0.30f, 3800f, 65f, 0.18f, 1.0f, 0xFF2563EB),
    HEAVY_LEATHER("Heavy Leather", 0.85f, 9500f, 340f, 0.35f, 0.32f, 0xFF78350F),
    RUBBER("Rubber", 0.60f, 950f, 120f, 0.42f, 0.45f, 0xFF334155);

    companion object {
        fun fromString(raw: String): ClothMaterialPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "SILK", "SATIN", "CHIFFON" -> SILK
            "HEAVY_LEATHER", "LEATHER", "ARMOR", "DENIM" -> HEAVY_LEATHER
            "RUBBER", "LATEX", "ELASTIC" -> RUBBER
            else -> COTTON
        }
    }
}

enum class ClothV2ModePreset(val label: String) {
    CLOTH("Cloth"),
    TWO_LAYER_COAT("2-Layer Coat"),
    SEAM_STITCH("Seam Stitch"),
    SOFT_BODY("Soft-Body"),
    PLASTIC_BEND("Plastic Bend");

    companion object {
        fun fromString(raw: String): ClothV2ModePreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "TWO_LAYER_COAT", "2_LAYER_COAT", "COAT", "LAYERED" -> TWO_LAYER_COAT
            "SEAM_STITCH", "SEAM", "STITCH" -> SEAM_STITCH
            "SOFT_BODY", "SOFTBODY", "SOFT" -> SOFT_BODY
            "PLASTIC_BEND", "PLASTIC", "PLASTICITY" -> PLASTIC_BEND
            else -> CLOTH
        }
    }
}

@Immutable
data class ClothSimConfig(
    val preset: ClothPreset = ClothPreset.FLAG,
    val windDirection: Vec3 = Vec3(1f, 0.1f, 0.25f),
    val windStrength: Float = 3.5f,
    val gustFrequency: Float = 2.2f,
    val gravityY: Float = -9.81f,
    val damping: Float = 0.985f,
    val iterations: Int = 4,
    val cols: Int = 12,
    val rows: Int = 10,
    // Phase B: VBD + DAT Character Garment Cloth Engine fields
    val attachedCharacterNodeId: String? = null,
    val materialPreset: ClothMaterialPreset = ClothMaterialPreset.COTTON,
    val pinTopRatio: Float = 0.25f,
    val collisionThickness: Float = 0.012f,
    val layerIndex: Int = 0,
    val selfCollision: Boolean = true,
    val tearThreshold: Float = 0.0f,
    val subSteps: Int = 3,
    val vbdIterations: Int = 4,
    val bakedStartFrame: Int = -1,
    val bakedEndFrame: Int = -1,
    // Cloth & Soft-Body Engine V2 (Zero-Clip CCD + Safeguarded Anderson-VBD + Adaptive 5-20)
    val ccdFilterEnabled: Boolean = true,
    val andersonAccelEnabled: Boolean = true,
    val adaptiveItersEnabled: Boolean = true,
    val minVbdIterations: Int = 5,
    val maxVbdIterations: Int = 20,
    val v2ModePreset: ClothV2ModePreset = ClothV2ModePreset.CLOTH,
    val softBodyStiffness: Float = 0.0f,
    val plasticity: Float = 0.0f,
    val seamPairs: List<Int> = emptyList(),
    val seamWarmupFrames: Int = 18
) {
    val isCharacterGarment: Boolean get() = !attachedCharacterNodeId.isNullOrBlank()
}

/**
 * Lightweight 100% offline pure-Kotlin Verlet Cloth & Wind Solver for DraftRig 3D.
 * Supports Flag, Curtain, Cape, and Dupatta presets with pinned edges, directional wind +
 * sinusoidal gusts, structural & shear distance constraints, floor collision (`y >= 0.02f`),
 * and smooth per-vertex normal recomputation using reusable scratch buffers (zero per-frame heap churn).
 */
object ClothPhysicsSolver {

    const val FLOOR_CLAMP_Y = 0.02f
    private const val FIXED_DT = 1f / 60f
    private const val MAX_WARMUP_STEPS = 90
    private const val TWO_PI = (PI * 2.0).toFloat()

    private class ClothScratch {
        var cur = FloatArray(0)
        var prev = FloatArray(0)
        var pinned = BooleanArray(0)

        fun ensureCapacity(vertexCount: Int) {
            val needed = vertexCount * 3
            if (cur.size < needed) {
                cur = FloatArray(needed)
                prev = FloatArray(needed)
            }
            if (pinned.size < vertexCount) {
                pinned = BooleanArray(vertexCount)
            }
        }
    }

    private val scratchLocal = ThreadLocal.withInitial { ClothScratch() }

    /**
     * Returns the pinned (locked) vertex indices for a `(cols + 1) x (rows + 1)` cloth grid:
     * - [ClothPreset.FLAG]: left pole column (`col == 0`)
     * - [ClothPreset.CURTAIN]: top rod row (`row == 0`)
     * - [ClothPreset.CAPE]: top-center shoulder vertices
     * - [ClothPreset.DUPATTA]: top-left & top-right shoulder anchor vertices
     */
    fun getPinnedVertexIndices(
        preset: ClothPreset,
        cols: Int = 12,
        rows: Int = 10
    ): Set<Int> {
        val safeCols = cols.coerceAtLeast(2)
        val safeRows = rows.coerceAtLeast(2)
        val stride = safeCols + 1
        val pinned = LinkedHashSet<Int>()
        when (preset) {
            ClothPreset.FLAG -> {
                for (r in 0..safeRows) {
                    pinned.add(r * stride) // col == 0
                }
            }
            ClothPreset.CURTAIN -> {
                for (c in 0..safeCols) {
                    pinned.add(c) // row == 0
                }
            }
            ClothPreset.CAPE -> {
                val startCol = (safeCols / 4).coerceAtLeast(1)
                val endCol = (safeCols - safeCols / 4).coerceAtMost(safeCols - 1)
                for (c in startCol..endCol) {
                    pinned.add(c) // row == 0, shoulder center span
                }
            }
            ClothPreset.DUPATTA -> {
                // Left and right top shoulder anchor clusters
                pinned.add(0)
                if (safeCols >= 3) pinned.add(1)
                pinned.add(safeCols)
                if (safeCols >= 3) pinned.add(safeCols - 1)
            }
        }
        return pinned
    }

    /**
     * Builds a clean indexed rectangular cloth [MeshData] grid with UVs and normals.
     */
    fun createClothMesh(
        preset: ClothPreset,
        cols: Int = 12,
        rows: Int = 10,
        width: Float = 1.6f,
        height: Float = 1.1f
    ): MeshData {
        val safeCols = cols.coerceIn(2, 48)
        val safeRows = rows.coerceIn(2, 48)
        val safeW = width.coerceIn(0.2f, 12f)
        val safeH = height.coerceIn(0.2f, 12f)

        val vertCols = safeCols + 1
        val vertRows = safeRows + 1
        val vertCount = vertCols * vertRows

        val vertices = FloatArray(vertCount * 3)
        val normals = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)

        val xStart = if (preset == ClothPreset.FLAG) 0f else -safeW * 0.5f
        val baseY = when (preset) {
            ClothPreset.FLAG -> 1.15f
            ClothPreset.CURTAIN -> 0.28f
            ClothPreset.CAPE -> 0.35f
            ClothPreset.DUPATTA -> 0.55f
        }

        var vIdx = 0
        for (r in 0 until vertRows) {
            val v = r.toFloat() / safeRows.toFloat()
            val y = baseY + (1f - v) * safeH
            for (c in 0 until vertCols) {
                val u = c.toFloat() / safeCols.toFloat()
                val x = xStart + u * safeW
                val v3 = vIdx * 3
                val v2 = vIdx * 2

                vertices[v3] = x
                vertices[v3 + 1] = y
                vertices[v3 + 2] = 0f

                normals[v3] = 0f
                normals[v3 + 1] = 0f
                normals[v3 + 2] = 1f

                uvs[v2] = u
                uvs[v2 + 1] = v
                vIdx++
            }
        }

        val triCount = safeCols * safeRows * 2
        val indices = IntArray(triCount * 3)
        var iPtr = 0
        for (r in 0 until safeRows) {
            for (c in 0 until safeCols) {
                val tl = r * vertCols + c
                val tr = tl + 1
                val bl = (r + 1) * vertCols + c
                val br = bl + 1

                indices[iPtr++] = tl
                indices[iPtr++] = bl
                indices[iPtr++] = tr

                indices[iPtr++] = tr
                indices[iPtr++] = bl
                indices[iPtr++] = br
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices
        )
    }

    /**
     * Deterministically simulates Verlet cloth positions and recomputes smooth vertex normals
     * directly into [outPositions] and [outNormals] without per-frame heap allocations.
     */
    fun simulateClothVertexPositions(
        baseMesh: MeshData,
        config: ClothSimConfig,
        timeSec: Float,
        outPositions: FloatArray,
        outNormals: FloatArray
    ) {
        val vertexCount = baseMesh.vertexCount
        if (vertexCount <= 0) return
        val floatCount = vertexCount * 3
        if (outPositions.size < floatCount || outNormals.size < floatCount) return

        val (cols, rows) = resolveGridDimensions(vertexCount, config.cols, config.rows)
        val vertCols = cols + 1
        val vertRows = rows + 1

        val scratch = scratchLocal.get()!!
        scratch.ensureCapacity(vertexCount)
        val cur = scratch.cur
        val prev = scratch.prev
        val pinned = scratch.pinned

        // Initialize rest positions and pin mask
        System.arraycopy(baseMesh.vertices, 0, cur, 0, floatCount)
        System.arraycopy(baseMesh.vertices, 0, prev, 0, floatCount)
        for (i in 0 until vertexCount) {
            pinned[i] = false
        }
        markPinnedVertices(config.preset, cols, rows, pinned)

        val safeTime = if (timeSec.isFinite() && timeSec > 0f) timeSec else 0f
        if (safeTime <= 1e-5f) {
            System.arraycopy(cur, 0, outPositions, 0, floatCount)
            recomputeSmoothNormals(outPositions, baseMesh.indices, vertexCount, outNormals)
            return
        }

        // Normalize wind direction once
        val windDirLen = sqrt(
            config.windDirection.x * config.windDirection.x +
                config.windDirection.y * config.windDirection.y +
                config.windDirection.z * config.windDirection.z
        )
        val wdx = if (windDirLen > 1e-5f) config.windDirection.x / windDirLen else 1f
        val wdy = if (windDirLen > 1e-5f) config.windDirection.y / windDirLen else 0f
        val wdz = if (windDirLen > 1e-5f) config.windDirection.z / windDirLen else 0f

        // Perpendicular flutter axis (cross with up vector)
        var fx = -wdz
        var fz = wdx
        val fLen = sqrt(fx * fx + fz * fz)
        if (fLen > 1e-4f) {
            fx /= fLen
            fz /= fLen
        } else {
            fx = 0f
            fz = 1f
        }

        val windStrength = config.windStrength.coerceIn(0f, 30f)
        val gustFreq = config.gustFrequency.coerceIn(0.1f, 15f)
        val gravityY = config.gravityY.coerceIn(-40f, 10f)
        val damping = config.damping.coerceIn(0.80f, 0.999f)
        val iterations = config.iterations.coerceIn(1, 10)
        val dtSq = FIXED_DT * FIXED_DT

        // Rest segment lengths from grid layout
        val restDx = vertexDist(baseMesh.vertices, 0, 1).coerceAtLeast(1e-4f)
        val restDy = vertexDist(baseMesh.vertices, 0, vertCols).coerceAtLeast(1e-4f)
        val restDiag = sqrt(restDx * restDx + restDy * restDy)

        val totalSteps = (safeTime / FIXED_DT).toInt().coerceAtLeast(1)
        val stepsToRun = totalSteps.coerceAtMost(MAX_WARMUP_STEPS)
        val startTime = (safeTime - stepsToRun * FIXED_DT).coerceAtLeast(0f)

        for (step in 1..stepsToRun) {
            val simT = startTime + step * FIXED_DT

            // 1. Verlet integration (gravity + directional wind + sinusoidal gusts + flutter)
            for (r in 0 until vertRows) {
                for (c in 0 until vertCols) {
                    val idx = r * vertCols + c
                    if (pinned[idx]) continue
                    val v3 = idx * 3
                    val cx = cur[v3]
                    val cy = cur[v3 + 1]
                    val cz = cur[v3 + 2]

                    val vx = (cx - prev[v3]) * damping
                    val vy = (cy - prev[v3 + 1]) * damping
                    val vz = (cz - prev[v3 + 2]) * damping

                    prev[v3] = cx
                    prev[v3 + 1] = cy
                    prev[v3 + 2] = cz

                    val phase = simT * gustFreq * TWO_PI
                    val spatial = c * 0.42f - r * 0.28f
                    val gust = 1f +
                        0.45f * sin(phase + spatial) +
                        0.22f * cos(phase * 0.67f + cx * 1.9f + cy * 1.1f)
                    val flutter = 0.24f * windStrength * sin(simT * (3.6f + gustFreq) + c * 0.7f + r * 0.4f)

                    val ax = wdx * windStrength * gust + fx * flutter
                    val ay = gravityY + wdy * windStrength * gust
                    val az = wdz * windStrength * gust + fz * flutter

                    var nx = cx + vx + ax * dtSq
                    var ny = cy + vy + ay * dtSq
                    var nz = cz + vz + az * dtSq

                    if (ny < FLOOR_CLAMP_Y) {
                        ny = FLOOR_CLAMP_Y
                    }

                    cur[v3] = nx
                    cur[v3 + 1] = ny
                    cur[v3 + 2] = nz
                }
            }

            // 2. Distance constraint relaxation (structural + shear + floor clamp)
            repeat(iterations) {
                // Horizontal structural constraints
                for (r in 0 until vertRows) {
                    val rowOff = r * vertCols
                    for (c in 0 until cols) {
                        satisfyDistance(cur, pinned, rowOff + c, rowOff + c + 1, restDx)
                    }
                }
                // Vertical structural constraints
                for (r in 0 until rows) {
                    val rowOff = r * vertCols
                    val nextRowOff = (r + 1) * vertCols
                    for (c in 0 until vertCols) {
                        satisfyDistance(cur, pinned, rowOff + c, nextRowOff + c, restDy)
                    }
                }
                // Shear diagonal constraints (prevents cloth from collapsing diagonally)
                for (r in 0 until rows) {
                    val rowOff = r * vertCols
                    val nextRowOff = (r + 1) * vertCols
                    for (c in 0 until cols) {
                        satisfyDistance(cur, pinned, rowOff + c, nextRowOff + c + 1, restDiag)
                        satisfyDistance(cur, pinned, rowOff + c + 1, nextRowOff + c, restDiag)
                    }
                }
                // Floor collision clamp for non-pinned vertices
                for (i in 0 until vertexCount) {
                    if (!pinned[i]) {
                        val yIdx = i * 3 + 1
                        if (cur[yIdx] < FLOOR_CLAMP_Y) {
                            cur[yIdx] = FLOOR_CLAMP_Y
                        }
                    }
                }
            }
        }

        // Guarantee pinned vertices remain bit-for-bit identical to baseMesh and free vertices stay above floor
        for (i in 0 until vertexCount) {
            val v3 = i * 3
            if (pinned[i]) {
                outPositions[v3] = baseMesh.vertices[v3]
                outPositions[v3 + 1] = baseMesh.vertices[v3 + 1]
                outPositions[v3 + 2] = baseMesh.vertices[v3 + 2]
            } else {
                val x = cur[v3]
                val y = cur[v3 + 1]
                val z = cur[v3 + 2]
                outPositions[v3] = if (x.isFinite()) x else baseMesh.vertices[v3]
                outPositions[v3 + 1] = (if (y.isFinite()) y else baseMesh.vertices[v3 + 1]).coerceAtLeast(FLOOR_CLAMP_Y)
                outPositions[v3 + 2] = if (z.isFinite()) z else baseMesh.vertices[v3 + 2]
            }
        }

        recomputeSmoothNormals(outPositions, baseMesh.indices, vertexCount, outNormals)
    }

    private fun resolveGridDimensions(vertexCount: Int, hintCols: Int, hintRows: Int): Pair<Int, Int> {
        if (hintCols >= 2 && hintRows >= 2 && (hintCols + 1) * (hintRows + 1) == vertexCount) {
            return hintCols to hintRows
        }
        // Fallback: factorize vertexCount into (vc * vr)
        val root = sqrt(vertexCount.toFloat()).toInt().coerceAtLeast(2)
        for (vr in root downTo 2) {
            if (vertexCount % vr == 0) {
                val vc = vertexCount / vr
                if (vc >= 2) return (vc - 1) to (vr - 1)
            }
        }
        return (vertexCount - 1).coerceAtLeast(1) to 1
    }

    private fun markPinnedVertices(
        preset: ClothPreset,
        cols: Int,
        rows: Int,
        pinned: BooleanArray
    ) {
        val stride = cols + 1
        when (preset) {
            ClothPreset.FLAG -> {
                for (r in 0..rows) {
                    val idx = r * stride
                    if (idx < pinned.size) pinned[idx] = true
                }
            }
            ClothPreset.CURTAIN -> {
                for (c in 0..cols) {
                    if (c < pinned.size) pinned[c] = true
                }
            }
            ClothPreset.CAPE -> {
                val startCol = (cols / 4).coerceAtLeast(1)
                val endCol = (cols - cols / 4).coerceAtMost(cols - 1)
                for (c in startCol..endCol) {
                    if (c < pinned.size) pinned[c] = true
                }
            }
            ClothPreset.DUPATTA -> {
                if (pinned.isNotEmpty()) pinned[0] = true
                if (cols >= 3 && 1 < pinned.size) pinned[1] = true
                if (cols < pinned.size) pinned[cols] = true
                if (cols >= 3 && (cols - 1) < pinned.size) pinned[cols - 1] = true
            }
        }
    }

    private fun vertexDist(verts: FloatArray, a: Int, b: Int): Float {
        val a3 = a * 3
        val b3 = b * 3
        if (b3 + 2 >= verts.size) return 0.1f
        val dx = verts[b3] - verts[a3]
        val dy = verts[b3 + 1] - verts[a3 + 1]
        val dz = verts[b3 + 2] - verts[a3 + 2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun satisfyDistance(
        pos: FloatArray,
        pinned: BooleanArray,
        a: Int,
        b: Int,
        restLen: Float
    ) {
        val pinA = pinned[a]
        val pinB = pinned[b]
        if (pinA && pinB) return

        val a3 = a * 3
        val b3 = b * 3
        val dx = pos[b3] - pos[a3]
        val dy = pos[b3 + 1] - pos[a3 + 1]
        val dz = pos[b3 + 2] - pos[a3 + 2]
        val distSq = dx * dx + dy * dy + dz * dz
        if (distSq < 1e-10f) return
        val dist = sqrt(distSq)
        val diff = (dist - restLen) / dist

        if (pinA) {
            pos[b3] -= dx * diff
            pos[b3 + 1] -= dy * diff
            pos[b3 + 2] -= dz * diff
        } else if (pinB) {
            pos[a3] += dx * diff
            pos[a3 + 1] += dy * diff
            pos[a3 + 2] += dz * diff
        } else {
            val half = diff * 0.5f
            pos[a3] += dx * half
            pos[a3 + 1] += dy * half
            pos[a3 + 2] += dz * half
            pos[b3] -= dx * half
            pos[b3 + 1] -= dy * half
            pos[b3 + 2] -= dz * half
        }
    }

    private fun recomputeSmoothNormals(
        positions: FloatArray,
        indices: IntArray,
        vertexCount: Int,
        outNormals: FloatArray
    ) {
        val floatCount = vertexCount * 3
        for (i in 0 until floatCount) {
            outNormals[i] = 0f
        }

        val triCount = indices.size / 3
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]
            val i1 = indices[t * 3 + 1]
            val i2 = indices[t * 3 + 2]
            if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) continue

            val p0 = i0 * 3
            val p1 = i1 * 3
            val p2 = i2 * 3

            val e1x = positions[p1] - positions[p0]
            val e1y = positions[p1 + 1] - positions[p0 + 1]
            val e1z = positions[p1 + 2] - positions[p0 + 2]

            val e2x = positions[p2] - positions[p0]
            val e2y = positions[p2 + 1] - positions[p0 + 1]
            val e2z = positions[p2 + 2] - positions[p0 + 2]

            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x

            outNormals[p0] += nx; outNormals[p0 + 1] += ny; outNormals[p0 + 2] += nz
            outNormals[p1] += nx; outNormals[p1 + 1] += ny; outNormals[p1 + 2] += nz
            outNormals[p2] += nx; outNormals[p2 + 1] += ny; outNormals[p2 + 2] += nz
        }

        for (i in 0 until vertexCount) {
            val v3 = i * 3
            val nx = outNormals[v3]
            val ny = outNormals[v3 + 1]
            val nz = outNormals[v3 + 2]
            val lenSq = nx * nx + ny * ny + nz * nz
            if (lenSq > 1e-10f && lenSq.isFinite()) {
                val invLen = 1f / sqrt(lenSq)
                outNormals[v3] = nx * invLen
                outNormals[v3 + 1] = ny * invLen
                outNormals[v3 + 2] = nz * invLen
            } else {
                outNormals[v3] = 0f
                outNormals[v3 + 1] = 0f
                outNormals[v3 + 2] = 1f
            }
        }
    }
}
