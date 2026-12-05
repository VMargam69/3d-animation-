package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class ExplodedShard(
    val mesh: MeshData,
    val offset: Vec3
)

/**
 * 18 Pro 3D Mesh Modifiers for DraftRig 3D.
 * Every modifier strictly enforces [MeshModifiersEngine.MAX_MODIFIER_TRIANGLES] (60,000 tris)
 * and produces valid indexed [MeshData] with finite unit-length normals and valid UVs.
 */
object MeshModifiersAdvanced {

    private const val MAX_TRIS = MeshModifiersEngine.MAX_MODIFIER_TRIANGLES

    /**
     * 1. Wireframe Modifier: converts unique mesh edges into 4-sided 3D tubular struts.
     */
    fun applyWireframe(mesh: MeshData, thickness: Float = 0.04f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val radius = (thickness.coerceIn(0.005f, 0.5f)) * 0.5f

        val uniqueEdges = LinkedHashMap<Long, Long>(mesh.triangleCount * 2)
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val a = mesh.indices[t].coerceIn(0, vc - 1)
            val b = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val c = mesh.indices[t + 2].coerceIn(0, vc - 1)
            addEdgeKey(uniqueEdges, a, b)
            addEdgeKey(uniqueEdges, b, c)
            addEdgeKey(uniqueEdges, c, a)
            t += 3
        }
        if (uniqueEdges.isEmpty()) return mesh

        // 4-sided prism per edge = 8 triangles; cap edges so total tris <= MAX_TRIS
        val maxEdges = (MAX_TRIS / 8).coerceAtLeast(1)
        val stride = if (uniqueEdges.size > maxEdges) ceil(uniqueEdges.size.toFloat() / maxEdges.toFloat()).toInt().coerceAtLeast(1) else 1
        val selectedEdges = ArrayList<Long>(min(uniqueEdges.size, maxEdges))
        var edgeIdx = 0
        for (edge in uniqueEdges.keys) {
            if (edgeIdx % stride == 0 && selectedEdges.size < maxEdges) {
                selectedEdges.add(edge)
            }
            edgeIdx++
        }

        val edgeCount = selectedEdges.size
        val outVerts = FloatArray(edgeCount * 8 * 3)
        val outUvs = FloatArray(edgeCount * 8 * 2)
        val outCols = FloatArray(edgeCount * 8 * 3) { 1f }
        val outIdx = IntArray(edgeCount * 8 * 3)

        var vCursor = 0
        var iCursor = 0
        for (edge in selectedEdges) {
            val a = (edge ushr 32).toInt()
            val b = (edge and 0xFFFFFFFFL).toInt()
            val ax = safeF(mesh.vertices[a * 3])
            val ay = safeF(mesh.vertices[a * 3 + 1])
            val az = safeF(mesh.vertices[a * 3 + 2])
            val bx = safeF(mesh.vertices[b * 3])
            val by = safeF(mesh.vertices[b * 3 + 1])
            val bz = safeF(mesh.vertices[b * 3 + 2])

            val dx = bx - ax
            val dy = by - ay
            val dz = bz - az
            val len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-5f) continue

            val dirX = dx / len
            val dirY = dy / len
            val dirZ = dz / len

            // Orthonormal basis (ux, uy, uz) and (vx, vy, vz) perpendicular to edge
            val refX = if (abs(dirY) < 0.9f) 0f else 1f
            val refY = if (abs(dirY) < 0.9f) 1f else 0f
            val refZ = 0f
            var ux = dirY * refZ - dirZ * refY
            var uy = dirZ * refX - dirX * refZ
            var uz = dirX * refY - dirY * refX
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-6f)
            ux /= uLen; uy /= uLen; uz /= uLen

            val vx = dirY * uz - dirZ * uy
            val vy = dirZ * ux - dirX * uz
            val vz = dirX * uy - dirY * ux

            val cr = (safeCol(mesh.colors, a * 3) + safeCol(mesh.colors, b * 3)) * 0.5f
            val cg = (safeCol(mesh.colors, a * 3 + 1) + safeCol(mesh.colors, b * 3 + 1)) * 0.5f
            val cb = (safeCol(mesh.colors, a * 3 + 2) + safeCol(mesh.colors, b * 3 + 2)) * 0.5f

            val baseV = vCursor
            for (k in 0 until 4) {
                val angle = (k * PI * 0.5).toFloat()
                val c = cos(angle) * radius
                val s = sin(angle) * radius
                val ox = ux * c + vx * s
                val oy = uy * c + vy * s
                val oz = uz * c + vz * s

                val v0 = baseV + k
                outVerts[v0 * 3] = ax + ox
                outVerts[v0 * 3 + 1] = ay + oy
                outVerts[v0 * 3 + 2] = az + oz
                outUvs[v0 * 2] = k * 0.25f
                outUvs[v0 * 2 + 1] = 0f
                outCols[v0 * 3] = cr; outCols[v0 * 3 + 1] = cg; outCols[v0 * 3 + 2] = cb

                val v1 = baseV + 4 + k
                outVerts[v1 * 3] = bx + ox
                outVerts[v1 * 3 + 1] = by + oy
                outVerts[v1 * 3 + 2] = bz + oz
                outUvs[v1 * 2] = k * 0.25f
                outUvs[v1 * 2 + 1] = 1f
                outCols[v1 * 3] = cr; outCols[v1 * 3 + 1] = cg; outCols[v1 * 3 + 2] = cb
            }

            for (k in 0 until 4) {
                val kn = (k + 1) % 4
                val a0 = baseV + k
                val a1 = baseV + kn
                val b0 = baseV + 4 + k
                val b1 = baseV + 4 + kn
                outIdx[iCursor++] = a0; outIdx[iCursor++] = b0; outIdx[iCursor++] = b1
                outIdx[iCursor++] = a0; outIdx[iCursor++] = b1; outIdx[iCursor++] = a1
            }
            vCursor += 8
        }

        if (iCursor < 3) return mesh
        val finalVerts = outVerts.copyOf(vCursor * 3)
        val finalUvs = outUvs.copyOf(vCursor * 2)
        val finalCols = outCols.copyOf(vCursor * 3)
        val finalIdx = outIdx.copyOf(iCursor)
        val normals = MeshModifiersEngine.computeSmoothNormals(finalVerts, finalIdx)
        return MeshData(
            vertices = finalVerts,
            normals = normals,
            uvs = finalUvs,
            indices = finalIdx,
            colors = finalCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 2. Voxel Remesh Modifier: discretizes mesh surface into a clean voxel grid with exposed boundary quads.
     */
    fun applyVoxelRemesh(mesh: MeshData, voxelSize: Float = 0.22f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val bounds = mesh.computeBounds()
        val spanX = (bounds.max.x - bounds.min.x).coerceAtLeast(0.05f)
        val spanY = (bounds.max.y - bounds.min.y).coerceAtLeast(0.05f)
        val spanZ = (bounds.max.z - bounds.min.z).coerceAtLeast(0.05f)
        val maxSpan = maxOf(spanX, spanY, spanZ)

        // Ensure voxel grid resolution stays fast and strictly below 60K triangles
        val minAllowedStep = maxSpan / 28f
        val step = max(voxelSize.coerceIn(0.04f, 2.5f), minAllowedStep)
        val invStep = 1f / step

        val occupied = HashMap<Long, FloatArray>(512)
        val vc = mesh.vertexCount

        fun stamp(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float) {
            val gx = floor((x - bounds.min.x) * invStep).toInt()
            val gy = floor((y - bounds.min.y) * invStep).toInt()
            val gz = floor((z - bounds.min.z) * invStep).toInt()
            val key = packVoxelKey(gx, gy, gz)
            if (!occupied.containsKey(key) && occupied.size < 4500) {
                occupied[key] = floatArrayOf(r, g, b)
            }
        }

        // Rasterize every triangle surface onto the voxel grid
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val ia = mesh.indices[t].coerceIn(0, vc - 1)
            val ib = mesh.indices[t + 1].coerceIn(0, vc - 1)
            val ic = mesh.indices[t + 2].coerceIn(0, vc - 1)
            val ax = safeF(mesh.vertices[ia * 3]); val ay = safeF(mesh.vertices[ia * 3 + 1]); val az = safeF(mesh.vertices[ia * 3 + 2])
            val bx = safeF(mesh.vertices[ib * 3]); val by = safeF(mesh.vertices[ib * 3 + 1]); val bz = safeF(mesh.vertices[ib * 3 + 2])
            val cx = safeF(mesh.vertices[ic * 3]); val cy = safeF(mesh.vertices[ic * 3 + 1]); val cz = safeF(mesh.vertices[ic * 3 + 2])

            val cr = (safeCol(mesh.colors, ia * 3) + safeCol(mesh.colors, ib * 3) + safeCol(mesh.colors, ic * 3)) / 3f
            val cg = (safeCol(mesh.colors, ia * 3 + 1) + safeCol(mesh.colors, ib * 3 + 1) + safeCol(mesh.colors, ic * 3 + 1)) / 3f
            val cb = (safeCol(mesh.colors, ia * 3 + 2) + safeCol(mesh.colors, ib * 3 + 2) + safeCol(mesh.colors, ic * 3 + 2)) / 3f

            val abLen = dist3(ax, ay, az, bx, by, bz)
            val acLen = dist3(ax, ay, az, cx, cy, cz)
            val bcLen = dist3(bx, by, bz, cx, cy, cz)
            val maxEdge = maxOf(abLen, acLen, bcLen)
            val steps = ceil((maxEdge / (step * 0.65f)).toDouble()).toInt().coerceIn(1, 14)

            for (u in 0..steps) {
                val fu = u.toFloat() / steps.toFloat()
                for (v in 0..(steps - u)) {
                    val fv = v.toFloat() / steps.toFloat()
                    val fw = 1f - fu - fv
                    val px = ax * fw + bx * fu + cx * fv
                    val py = ay * fw + by * fu + cy * fv
                    val pz = az * fw + bz * fu + cz * fv
                    stamp(px, py, pz, cr, cg, cb)
                }
            }
            t += 3
        }

        if (occupied.isEmpty()) return mesh

        val verts = ArrayList<Float>(occupied.size * 24)
        val norms = ArrayList<Float>(occupied.size * 24)
        val uvs = ArrayList<Float>(occupied.size * 16)
        val cols = ArrayList<Float>(occupied.size * 24)
        val idx = ArrayList<Int>(occupied.size * 36)

        val dirs = arrayOf(
            intArrayOf(1, 0, 0),
            intArrayOf(-1, 0, 0),
            intArrayOf(0, 1, 0),
            intArrayOf(0, -1, 0),
            intArrayOf(0, 0, 1),
            intArrayOf(0, 0, -1)
        )

        var triCount = 0
        for ((key, rgb) in occupied) {
            if (triCount + 12 > MAX_TRIS) break
            val gx = unpackVoxelX(key)
            val gy = unpackVoxelY(key)
            val gz = unpackVoxelZ(key)
            val x0 = bounds.min.x + gx * step
            val y0 = bounds.min.y + gy * step
            val z0 = bounds.min.z + gz * step
            val x1 = x0 + step
            val y1 = y0 + step
            val z1 = z0 + step

            for (d in 0 until 6) {
                val dir = dirs[d]
                val nKey = packVoxelKey(gx + dir[0], gy + dir[1], gz + dir[2])
                if (occupied.containsKey(nKey)) continue
                if (triCount + 2 > MAX_TRIS) break

                val baseV = verts.size / 3
                val nx = dir[0].toFloat(); val ny = dir[1].toFloat(); val nz = dir[2].toFloat()
                val corners: FloatArray = when (d) {
                    0 -> floatArrayOf(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1) // +X
                    1 -> floatArrayOf(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0) // -X
                    2 -> floatArrayOf(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0) // +Y
                    3 -> floatArrayOf(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1) // -Y
                    4 -> floatArrayOf(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1) // +Z
                    else -> floatArrayOf(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0) // -Z
                }
                val uvCoords = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                for (c in 0 until 4) {
                    verts.add(corners[c * 3]); verts.add(corners[c * 3 + 1]); verts.add(corners[c * 3 + 2])
                    norms.add(nx); norms.add(ny); norms.add(nz)
                    uvs.add(uvCoords[c * 2]); uvs.add(uvCoords[c * 2 + 1])
                    cols.add(rgb[0]); cols.add(rgb[1]); cols.add(rgb[2])
                }
                idx.add(baseV); idx.add(baseV + 1); idx.add(baseV + 2)
                idx.add(baseV); idx.add(baseV + 2); idx.add(baseV + 3)
                triCount += 2
            }
        }

        if (idx.isEmpty()) return mesh
        return MeshData(
            vertices = verts.toFloatArray(),
            normals = norms.toFloatArray(),
            uvs = uvs.toFloatArray(),
            indices = idx.toIntArray(),
            colors = cols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 3. Low-Poly Facet Modifier: unwelds triangles into crisp flat-shaded facets with optional
     * watertight position-consistent organic jitter.
     */
    fun applyLowPolyFacet(mesh: MeshData, jitter: Float = 0f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        if (mesh.triangleCount > MAX_TRIS) return mesh
        val vc = mesh.vertexCount
        val safeJitter = jitter.coerceIn(0f, 0.5f)

        // Precompute watertight jitter per quantized position so seams never crack
        val jitteredVerts = mesh.vertices.copyOf()
        if (safeJitter > 1e-4f) {
            for (i in 0 until vc) {
                val x = safeF(mesh.vertices[i * 3])
                val y = safeF(mesh.vertices[i * 3 + 1])
                val z = safeF(mesh.vertices[i * 3 + 2])
                val qx = (x * 100f).roundToInt() * 0.01f
                val qy = (y * 100f).roundToInt() * 0.01f
                val qz = (z * 100f).roundToInt() * 0.01f
                jitteredVerts[i * 3] = x + MeshModifiersEngine.sampleFbm3D(qx * 3.1f, qy * 3.1f, qz * 3.1f, 101) * safeJitter
                jitteredVerts[i * 3 + 1] = y + MeshModifiersEngine.sampleFbm3D(qx * 3.1f, qy * 3.1f, qz * 3.1f, 211) * safeJitter
                jitteredVerts[i * 3 + 2] = z + MeshModifiersEngine.sampleFbm3D(qx * 3.1f, qy * 3.1f, qz * 3.1f, 307) * safeJitter
            }
        }

        val triCount = mesh.triangleCount
        val outVerts = FloatArray(triCount * 3 * 3)
        val outNorms = FloatArray(triCount * 3 * 3)
        val outUvs = FloatArray(triCount * 3 * 2)
        val outCols = FloatArray(triCount * 3 * 3) { 1f }
        val outIdx = IntArray(triCount * 3)

        var vOut = 0
        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3].coerceIn(0, vc - 1)
            val i1 = mesh.indices[t * 3 + 1].coerceIn(0, vc - 1)
            val i2 = mesh.indices[t * 3 + 2].coerceIn(0, vc - 1)

            val ax = jitteredVerts[i0 * 3]; val ay = jitteredVerts[i0 * 3 + 1]; val az = jitteredVerts[i0 * 3 + 2]
            val bx = jitteredVerts[i1 * 3]; val by = jitteredVerts[i1 * 3 + 1]; val bz = jitteredVerts[i1 * 3 + 2]
            val cx = jitteredVerts[i2 * 3]; val cy = jitteredVerts[i2 * 3 + 1]; val cz = jitteredVerts[i2 * 3 + 2]

            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            var nx = aby * acz - abz * acy
            var ny = abz * acx - abx * acz
            var nz = abx * acy - aby * acx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                nx /= len; ny /= len; nz /= len
            } else {
                nx = 0f; ny = 1f; nz = 0f
            }

            val ids = intArrayOf(i0, i1, i2)
            for (k in 0 until 3) {
                val src = ids[k]
                outVerts[vOut * 3] = jitteredVerts[src * 3]
                outVerts[vOut * 3 + 1] = jitteredVerts[src * 3 + 1]
                outVerts[vOut * 3 + 2] = jitteredVerts[src * 3 + 2]
                outNorms[vOut * 3] = nx; outNorms[vOut * 3 + 1] = ny; outNorms[vOut * 3 + 2] = nz
                outUvs[vOut * 2] = safeUv(mesh.uvs, src * 2)
                outUvs[vOut * 2 + 1] = safeUv(mesh.uvs, src * 2 + 1)
                outCols[vOut * 3] = safeCol(mesh.colors, src * 3)
                outCols[vOut * 3 + 1] = safeCol(mesh.colors, src * 3 + 1)
                outCols[vOut * 3 + 2] = safeCol(mesh.colors, src * 3 + 2)
                outIdx[vOut] = vOut
                vOut++
            }
        }

        return MeshData(
            vertices = outVerts,
            normals = outNorms,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 4. Cast to Sphere Modifier: spherifies a mesh around its centroid by [factor].
     */
    fun applyCastSphere(mesh: MeshData, factor: Float = 0.8f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val safeFactor = factor.coerceIn(0f, 1.5f)
        val bounds = mesh.computeBounds()
        val cx = bounds.center.x
        val cy = bounds.center.y
        val cz = bounds.center.z

        var avgRadius = 0f
        for (i in 0 until vc) {
            val dx = safeF(mesh.vertices[i * 3]) - cx
            val dy = safeF(mesh.vertices[i * 3 + 1]) - cy
            val dz = safeF(mesh.vertices[i * 3 + 2]) - cz
            avgRadius += sqrt(dx * dx + dy * dy + dz * dz)
        }
        avgRadius = (avgRadius / vc.toFloat()).coerceAtLeast(0.05f)

        val outVerts = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val x = safeF(mesh.vertices[i * 3])
            val y = safeF(mesh.vertices[i * 3 + 1])
            val z = safeF(mesh.vertices[i * 3 + 2])
            val dx = x - cx
            val dy = y - cy
            val dz = z - cz
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist > 1e-6f) {
                val tx = cx + (dx / dist) * avgRadius
                val ty = cy + (dy / dist) * avgRadius
                val tz = cz + (dz / dist) * avgRadius
                outVerts[i * 3] = x + (tx - x) * safeFactor
                outVerts[i * 3 + 1] = y + (ty - y) * safeFactor
                outVerts[i * 3 + 2] = z + (tz - z) * safeFactor
            } else {
                outVerts[i * 3] = x; outVerts[i * 3 + 1] = y; outVerts[i * 3 + 2] = z
            }
        }

        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    /**
     * 5. Inflate / Push Modifier: displaces vertices along position-welded smooth normals
     * so UV seams never crack open.
     */
    fun applyInflate(mesh: MeshData, amount: Float = 0.12f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val safeAmt = amount.coerceIn(-2.0f, 2.0f)
        val weldedNormals = computeWeldedNormals(mesh.vertices, mesh.indices)
        val outVerts = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val b3 = i * 3
            outVerts[b3] = safeF(mesh.vertices[b3]) + weldedNormals[b3] * safeAmt
            outVerts[b3 + 1] = safeF(mesh.vertices[b3 + 1]) + weldedNormals[b3 + 1] * safeAmt
            outVerts[b3 + 2] = safeF(mesh.vertices[b3 + 2]) + weldedNormals[b3 + 2] * safeAmt
        }
        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    /**
     * 6. Ground Snap Modifier: shifts local mesh vertices so minY rests exactly on Y = 0.
     */
    fun applyGroundSnap(mesh: MeshData): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        var minY = Float.POSITIVE_INFINITY
        for (i in 0 until vc) {
            val y = safeF(mesh.vertices[i * 3 + 1])
            if (y < minY) minY = y
        }
        if (!minY.isFinite()) return mesh
        val outVerts = mesh.vertices.copyOf()
        for (i in 0 until vc) {
            outVerts[i * 3 + 1] = safeF(outVerts[i * 3 + 1]) - minY
        }
        return mesh.copy(
            vertices = outVerts,
            version = System.nanoTime()
        )
    }

    /**
     * 7. Explode Pieces Modifier: partitions a mesh into [pieces] spatial shards pushed outward
     * by [spread] along radial directions. Automatically subdivides low-poly meshes once if needed
     * so even a simple cube splits cleanly into the requested shard count.
     */
    fun applyExplodePieces(
        mesh: MeshData,
        pieces: Int = 8,
        spread: Float = 1.2f
    ): List<ExplodedShard> {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return emptyList()
        val targetPieces = pieces.coerceIn(2, 32)
        val safeSpread = spread.coerceIn(0f, 15f)

        var working = mesh
        if (working.triangleCount < targetPieces * 2 && working.triangleCount * 4 <= MAX_TRIS) {
            working = MeshModifiersEngine.applySubdivideSmooth(working, iterations = 1, smoothFactor = 0f)
        }
        val vc = working.vertexCount
        val triCount = working.triangleCount
        val bounds = working.computeBounds()
        val cx = bounds.center.x
        val cy = bounds.center.y
        val cz = bounds.center.z

        // Deterministic Fibonacci sphere seed directions for spatial Voronoi clustering
        val seeds = Array(targetPieces) { k ->
            val t = (k + 0.5f) / targetPieces.toFloat()
            val phi = acos((1f - 2f * t).coerceIn(-1f, 1f))
            val theta = (PI * (1.0 + sqrt(5.0)) * k).toFloat()
            Vec3(
                sin(phi) * cos(theta),
                cos(phi),
                sin(phi) * sin(theta)
            )
        }

        val buckets = Array(targetPieces) { ArrayList<Int>() }
        for (t in 0 until triCount) {
            val i0 = working.indices[t * 3].coerceIn(0, vc - 1)
            val i1 = working.indices[t * 3 + 1].coerceIn(0, vc - 1)
            val i2 = working.indices[t * 3 + 2].coerceIn(0, vc - 1)
            val mx = (safeF(working.vertices[i0 * 3]) + safeF(working.vertices[i1 * 3]) + safeF(working.vertices[i2 * 3])) / 3f - cx
            val my = (safeF(working.vertices[i0 * 3 + 1]) + safeF(working.vertices[i1 * 3 + 1]) + safeF(working.vertices[i2 * 3 + 1])) / 3f - cy
            val mz = (safeF(working.vertices[i0 * 3 + 2]) + safeF(working.vertices[i1 * 3 + 2]) + safeF(working.vertices[i2 * 3 + 2])) / 3f - cz
            val len = sqrt(mx * mx + my * my + mz * mz).coerceAtLeast(1e-5f)
            val dx = mx / len; val dy = my / len; val dz = mz / len

            var best = 0
            var bestDot = Float.NEGATIVE_INFINITY
            for (k in 0 until targetPieces) {
                val s = seeds[k]
                val d = dx * s.x + dy * s.y + dz * s.z
                if (d > bestDot) {
                    bestDot = d
                    best = k
                }
            }
            buckets[best].add(t)
        }

        // If any bucket is empty while others have >= 2 triangles, redistribute so we match requested count cleanly
        for (k in 0 until targetPieces) {
            if (buckets[k].isEmpty()) {
                val donor = buckets.indices.maxByOrNull { buckets[it].size } ?: break
                if (buckets[donor].size >= 2) {
                    buckets[k].add(buckets[donor].removeAt(buckets[donor].lastIndex))
                }
            }
        }

        val shards = ArrayList<ExplodedShard>(targetPieces)
        for (k in 0 until targetPieces) {
            val tris = buckets[k]
            if (tris.isEmpty()) continue
            val remap = HashMap<Int, Int>(tris.size * 3)
            val sVerts = ArrayList<Float>(tris.size * 9)
            val sUvs = ArrayList<Float>(tris.size * 6)
            val sCols = ArrayList<Float>(tris.size * 9)
            val sIdx = IntArray(tris.size * 3)

            var sumX = 0f; var sumY = 0f; var sumZ = 0f
            var outPtr = 0
            for (t in tris) {
                for (c in 0 until 3) {
                    val src = working.indices[t * 3 + c].coerceIn(0, vc - 1)
                    val dst = remap.getOrPut(src) {
                        val id = sVerts.size / 3
                        val vx = safeF(working.vertices[src * 3])
                        val vy = safeF(working.vertices[src * 3 + 1])
                        val vz = safeF(working.vertices[src * 3 + 2])
                        sVerts.add(vx); sVerts.add(vy); sVerts.add(vz)
                        sumX += vx; sumY += vy; sumZ += vz
                        sUvs.add(safeUv(working.uvs, src * 2))
                        sUvs.add(safeUv(working.uvs, src * 2 + 1))
                        sCols.add(safeCol(working.colors, src * 3))
                        sCols.add(safeCol(working.colors, src * 3 + 1))
                        sCols.add(safeCol(working.colors, src * 3 + 2))
                        id
                    }
                    sIdx[outPtr++] = dst
                }
            }

            val sCount = (sVerts.size / 3).coerceAtLeast(1)
            val scx = sumX / sCount
            val scy = sumY / sCount
            val scz = sumZ / sCount

            // Recenter shard mesh around its own pivot and compute radial world offset
            val centeredVerts = FloatArray(sVerts.size)
            for (v in 0 until sCount) {
                centeredVerts[v * 3] = sVerts[v * 3] - scx
                centeredVerts[v * 3 + 1] = sVerts[v * 3 + 1] - scy
                centeredVerts[v * 3 + 2] = sVerts[v * 3 + 2] - scz
            }
            val sNorms = MeshModifiersEngine.computeSmoothNormals(centeredVerts, sIdx)

            val dirX = scx - cx
            val dirY = scy - cy
            val dirZ = scz - cz
            val dirLen = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ)
            val pushDir = if (dirLen > 1e-4f) {
                Vec3(dirX / dirLen, dirY / dirLen, dirZ / dirLen)
            } else {
                seeds[k]
            }
            val offset = Vec3(
                scx + pushDir.x * safeSpread,
                scy + pushDir.y * safeSpread,
                scz + pushDir.z * safeSpread
            )
            shards.add(
                ExplodedShard(
                    mesh = MeshData(
                        vertices = centeredVerts,
                        normals = sNorms,
                        uvs = sUvs.toFloatArray(),
                        indices = sIdx,
                        colors = sCols.toFloatArray(),
                        useVertexColors = working.useVertexColors
                    ),
                    offset = offset
                )
            )
        }
        return shards
    }

    /**
     * 8. Squash & Stretch Modifier: volume-preserving cartoon elastic deformation along [axis].
     */
    fun applySquashStretch(
        mesh: MeshData,
        amount: Float = 0.35f,
        axis: ModifierAxis = ModifierAxis.Y
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val bounds = mesh.computeBounds()
        val sPrimary = (1f + amount.coerceIn(-0.75f, 2.0f)).coerceIn(0.25f, 3.0f)
        val sPerp = 1f / sqrt(sPrimary)

        val anchorX = bounds.center.x
        val anchorY = if (axis == ModifierAxis.Y) bounds.min.y else bounds.center.y
        val anchorZ = bounds.center.z

        val outVerts = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val dx = safeF(mesh.vertices[i * 3]) - anchorX
            val dy = safeF(mesh.vertices[i * 3 + 1]) - anchorY
            val dz = safeF(mesh.vertices[i * 3 + 2]) - anchorZ
            when (axis) {
                ModifierAxis.X -> {
                    outVerts[i * 3] = anchorX + dx * sPrimary
                    outVerts[i * 3 + 1] = anchorY + dy * sPerp
                    outVerts[i * 3 + 2] = anchorZ + dz * sPerp
                }
                ModifierAxis.Y -> {
                    outVerts[i * 3] = anchorX + dx * sPerp
                    outVerts[i * 3 + 1] = anchorY + dy * sPrimary
                    outVerts[i * 3 + 2] = anchorZ + dz * sPerp
                }
                ModifierAxis.Z -> {
                    outVerts[i * 3] = anchorX + dx * sPerp
                    outVerts[i * 3 + 1] = anchorY + dy * sPerp
                    outVerts[i * 3 + 2] = anchorZ + dz * sPrimary
                }
            }
        }
        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    /**
     * 9. Snap to Terrain Modifier: places [node] flush on top of [terrainNode]'s surface height
     * at the node's current `(x, z)` world coordinates using exact triangle barycentric sampling.
     */
    fun snapNodeToTerrain(node: SceneNode, terrainNode: SceneNode): SceneNode {
        val terrainMesh = terrainNode.mesh ?: return node
        val targetX = node.transform.position.x
        val targetZ = node.transform.position.z
        val surfaceY = sampleTerrainHeightAt(terrainMesh, terrainNode.transform, targetX, targetZ)
            ?: terrainNode.transform.position.y

        val nodeMinLocalY = node.mesh?.computeBounds()?.min?.y ?: 0f
        val nodeBottomOffset = nodeMinLocalY * node.transform.scale.y
        val snappedY = surfaceY - nodeBottomOffset
        return node.copy(
            transform = node.transform.copy(
                position = Vec3(targetX, snappedY, targetZ)
            )
        )
    }

    /**
     * Evaluates world-space terrain surface height Y at `(worldX, worldZ)` via triangle XZ
     * barycentric interpolation (with nearest-vertex fallback if outside the terrain footprint).
     */
    fun sampleTerrainHeightAt(
        terrainMesh: MeshData,
        terrainTransform: Transform3D,
        worldX: Float,
        worldZ: Float
    ): Float? {
        if (terrainMesh.vertexCount == 0 || terrainMesh.triangleCount == 0) return null
        val tx = terrainTransform.position.x
        val ty = terrainTransform.position.y
        val tz = terrainTransform.position.z
        val sx = terrainTransform.scale.x.takeIf { abs(it) > 1e-5f } ?: 1f
        val sy = terrainTransform.scale.y.takeIf { abs(it) > 1e-5f } ?: 1f
        val sz = terrainTransform.scale.z.takeIf { abs(it) > 1e-5f } ?: 1f

        val lx = (worldX - tx) / sx
        val lz = (worldZ - tz) / sz

        val vc = terrainMesh.vertexCount
        var bestHitY = Float.NEGATIVE_INFINITY
        var foundHit = false

        var t = 0
        while (t + 2 < terrainMesh.indices.size) {
            val ia = terrainMesh.indices[t].coerceIn(0, vc - 1) * 3
            val ib = terrainMesh.indices[t + 1].coerceIn(0, vc - 1) * 3
            val ic = terrainMesh.indices[t + 2].coerceIn(0, vc - 1) * 3

            val ax = safeF(terrainMesh.vertices[ia]); val ay = safeF(terrainMesh.vertices[ia + 1]); val az = safeF(terrainMesh.vertices[ia + 2])
            val bx = safeF(terrainMesh.vertices[ib]); val by = safeF(terrainMesh.vertices[ib + 1]); val bz = safeF(terrainMesh.vertices[ib + 2])
            val cx = safeF(terrainMesh.vertices[ic]); val cy = safeF(terrainMesh.vertices[ic + 1]); val cz = safeF(terrainMesh.vertices[ic + 2])

            val minX = minOf(ax, bx, cx); val maxX = maxOf(ax, bx, cx)
            val minZ = minOf(az, bz, cz); val maxZ = maxOf(az, bz, cz)
            if (lx in minX..maxX && lz in minZ..maxZ) {
                val det = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz)
                if (abs(det) > 1e-7f) {
                    val l1 = ((bz - cz) * (lx - cx) + (cx - bx) * (lz - cz)) / det
                    val l2 = ((cz - az) * (lx - cx) + (ax - cx) * (lz - cz)) / det
                    val l3 = 1f - l1 - l2
                    if (l1 >= -1e-4f && l2 >= -1e-4f && l3 >= -1e-4f) {
                        val hitLocalY = l1 * ay + l2 * by + l3 * cy
                        val hitWorldY = ty + hitLocalY * sy
                        if (!foundHit || hitWorldY > bestHitY) {
                            bestHitY = hitWorldY
                            foundHit = true
                        }
                    }
                }
            }
            t += 3
        }
        if (foundHit) return bestHitY

        // Nearest-vertex XZ fallback when node is outside the terrain footprint
        var nearestDistSq = Float.POSITIVE_INFINITY
        var nearestLocalY = 0f
        for (i in 0 until vc) {
            val vx = safeF(terrainMesh.vertices[i * 3])
            val vy = safeF(terrainMesh.vertices[i * 3 + 1])
            val vz = safeF(terrainMesh.vertices[i * 3 + 2])
            val dSq = (vx - lx) * (vx - lx) + (vz - lz) * (vz - lz)
            if (dSq < nearestDistSq) {
                nearestDistSq = dSq
                nearestLocalY = vy
            }
        }
        return ty + nearestLocalY * sy
    }

    /**
     * 10. Auto-Smooth Normals Modifier: computes angle-threshold split normals (hard creases above [angleDeg],
     * silky smooth shading below [angleDeg]).
     */
    fun applyAutoSmooth(mesh: MeshData, angleDeg: Float = 35f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        if (mesh.triangleCount > MAX_TRIS) return mesh
        val vc = mesh.vertexCount
        val triCount = mesh.triangleCount
        val cosThreshold = cos((angleDeg.coerceIn(1f, 180f) * PI / 180.0)).toFloat()

        // Compute face normals and group triangle corners by quantized vertex position
        val faceNormals = FloatArray(triCount * 3)
        val posGroups = HashMap<Long, ArrayList<Int>>(vc)
        val vertPosKeys = LongArray(vc)
        for (i in 0 until vc) {
            vertPosKeys[i] = quantizePos(
                safeF(mesh.vertices[i * 3]),
                safeF(mesh.vertices[i * 3 + 1]),
                safeF(mesh.vertices[i * 3 + 2])
            )
        }

        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3].coerceIn(0, vc - 1)
            val i1 = mesh.indices[t * 3 + 1].coerceIn(0, vc - 1)
            val i2 = mesh.indices[t * 3 + 2].coerceIn(0, vc - 1)
            val ax = safeF(mesh.vertices[i0 * 3]); val ay = safeF(mesh.vertices[i0 * 3 + 1]); val az = safeF(mesh.vertices[i0 * 3 + 2])
            val bx = safeF(mesh.vertices[i1 * 3]); val by = safeF(mesh.vertices[i1 * 3 + 1]); val bz = safeF(mesh.vertices[i1 * 3 + 2])
            val cx = safeF(mesh.vertices[i2 * 3]); val cy = safeF(mesh.vertices[i2 * 3 + 1]); val cz = safeF(mesh.vertices[i2 * 3 + 2])
            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            var nx = aby * acz - abz * acy
            var ny = abz * acx - abx * acz
            var nz = abx * acy - aby * acx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                nx /= len; ny /= len; nz /= len
            } else {
                nx = 0f; ny = 1f; nz = 0f
            }
            faceNormals[t * 3] = nx; faceNormals[t * 3 + 1] = ny; faceNormals[t * 3 + 2] = nz
            posGroups.getOrPut(vertPosKeys[i0]) { ArrayList(6) }.add(t)
            posGroups.getOrPut(vertPosKeys[i1]) { ArrayList(6) }.add(t)
            posGroups.getOrPut(vertPosKeys[i2]) { ArrayList(6) }.add(t)
        }

        val outVerts = FloatArray(triCount * 3 * 3)
        val outNorms = FloatArray(triCount * 3 * 3)
        val outUvs = FloatArray(triCount * 3 * 2)
        val outCols = FloatArray(triCount * 3 * 3) { 1f }
        val outIdx = IntArray(triCount * 3)

        var vOut = 0
        for (t in 0 until triCount) {
            val fnx = faceNormals[t * 3]
            val fny = faceNormals[t * 3 + 1]
            val fnz = faceNormals[t * 3 + 2]
            for (c in 0 until 3) {
                val src = mesh.indices[t * 3 + c].coerceIn(0, vc - 1)
                val neighbors = posGroups[vertPosKeys[src]]
                var sx = fnx; var sy = fny; var sz = fnz
                if (neighbors != null) {
                    sx = 0f; sy = 0f; sz = 0f
                    for (nt in neighbors) {
                        val nnx = faceNormals[nt * 3]
                        val nny = faceNormals[nt * 3 + 1]
                        val nnz = faceNormals[nt * 3 + 2]
                        if (fnx * nnx + fny * nny + fnz * nnz >= cosThreshold) {
                            sx += nnx; sy += nny; sz += nnz
                        }
                    }
                }
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len > 1e-6f && len.isFinite()) {
                    sx /= len; sy /= len; sz /= len
                } else {
                    sx = fnx; sy = fny; sz = fnz
                }
                outVerts[vOut * 3] = safeF(mesh.vertices[src * 3])
                outVerts[vOut * 3 + 1] = safeF(mesh.vertices[src * 3 + 1])
                outVerts[vOut * 3 + 2] = safeF(mesh.vertices[src * 3 + 2])
                outNorms[vOut * 3] = sx; outNorms[vOut * 3 + 1] = sy; outNorms[vOut * 3 + 2] = sz
                outUvs[vOut * 2] = safeUv(mesh.uvs, src * 2)
                outUvs[vOut * 2 + 1] = safeUv(mesh.uvs, src * 2 + 1)
                outCols[vOut * 3] = safeCol(mesh.colors, src * 3)
                outCols[vOut * 3 + 1] = safeCol(mesh.colors, src * 3 + 1)
                outCols[vOut * 3 + 2] = safeCol(mesh.colors, src * 3 + 2)
                outIdx[vOut] = vOut
                vOut++
            }
        }

        return MeshData(
            vertices = outVerts,
            normals = outNorms,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 11. Clean Mesh Modifier: welds duplicate vertices within [mergeDist], strips degenerate triangles,
     * removes unreferenced vertices, and recomputes clean smooth normals.
     */
    fun applyCleanMesh(mesh: MeshData, mergeDist: Float = 0.001f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val eps = mergeDist.coerceIn(1e-5f, 0.5f)
        val invEps = 1f / eps

        val cellToCluster = HashMap<Long, Int>(vc)
        val oldToCluster = IntArray(vc)
        val sumPos = ArrayList<Float>(vc * 3)
        val sumUv = ArrayList<Float>(vc * 2)
        val sumCol = ArrayList<Float>(vc * 3)
        val counts = ArrayList<Int>(vc)

        for (i in 0 until vc) {
            val x = safeF(mesh.vertices[i * 3])
            val y = safeF(mesh.vertices[i * 3 + 1])
            val z = safeF(mesh.vertices[i * 3 + 2])
            val qx = (x * invEps).roundToInt().toLong() + 0x100000L
            val qy = (y * invEps).roundToInt().toLong() + 0x100000L
            val qz = (z * invEps).roundToInt().toLong() + 0x100000L
            val key = ((qx and 0x1FFFFFL) shl 42) or ((qy and 0x1FFFFFL) shl 21) or (qz and 0x1FFFFFL)

            val cid = cellToCluster[key]
            if (cid == null) {
                val newId = counts.size
                cellToCluster[key] = newId
                oldToCluster[i] = newId
                sumPos.add(x); sumPos.add(y); sumPos.add(z)
                sumUv.add(safeUv(mesh.uvs, i * 2)); sumUv.add(safeUv(mesh.uvs, i * 2 + 1))
                sumCol.add(safeCol(mesh.colors, i * 3))
                sumCol.add(safeCol(mesh.colors, i * 3 + 1))
                sumCol.add(safeCol(mesh.colors, i * 3 + 2))
                counts.add(1)
            } else {
                oldToCluster[i] = cid
                sumPos[cid * 3] += x; sumPos[cid * 3 + 1] += y; sumPos[cid * 3 + 2] += z
                sumUv[cid * 2] += safeUv(mesh.uvs, i * 2); sumUv[cid * 2 + 1] += safeUv(mesh.uvs, i * 2 + 1)
                sumCol[cid * 3] += safeCol(mesh.colors, i * 3)
                sumCol[cid * 3 + 1] += safeCol(mesh.colors, i * 3 + 1)
                sumCol[cid * 3 + 2] += safeCol(mesh.colors, i * 3 + 2)
                counts[cid] = counts[cid] + 1
            }
        }

        val clusterCount = counts.size
        val cVerts = FloatArray(clusterCount * 3)
        val cUvs = FloatArray(clusterCount * 2)
        val cCols = FloatArray(clusterCount * 3)
        for (c in 0 until clusterCount) {
            val inv = 1f / counts[c].toFloat()
            cVerts[c * 3] = sumPos[c * 3] * inv
            cVerts[c * 3 + 1] = sumPos[c * 3 + 1] * inv
            cVerts[c * 3 + 2] = sumPos[c * 3 + 2] * inv
            cUvs[c * 2] = sumUv[c * 2] * inv
            cUvs[c * 2 + 1] = sumUv[c * 2 + 1] * inv
            cCols[c * 3] = sumCol[c * 3] * inv
            cCols[c * 3 + 1] = sumCol[c * 3 + 1] * inv
            cCols[c * 3 + 2] = sumCol[c * 3 + 2] * inv
        }

        val cleanIdx = ArrayList<Int>(mesh.indices.size)
        var t = 0
        while (t + 2 < mesh.indices.size) {
            val a = oldToCluster[mesh.indices[t].coerceIn(0, vc - 1)]
            val b = oldToCluster[mesh.indices[t + 1].coerceIn(0, vc - 1)]
            val c = oldToCluster[mesh.indices[t + 2].coerceIn(0, vc - 1)]
            if (a != b && b != c && c != a) {
                val abx = cVerts[b * 3] - cVerts[a * 3]
                val aby = cVerts[b * 3 + 1] - cVerts[a * 3 + 1]
                val abz = cVerts[b * 3 + 2] - cVerts[a * 3 + 2]
                val acx = cVerts[c * 3] - cVerts[a * 3]
                val acy = cVerts[c * 3 + 1] - cVerts[a * 3 + 1]
                val acz = cVerts[c * 3 + 2] - cVerts[a * 3 + 2]
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                if (nx * nx + ny * ny + nz * nz > 1e-10f) {
                    cleanIdx.add(a); cleanIdx.add(b); cleanIdx.add(c)
                }
            }
            t += 3
        }
        if (cleanIdx.isEmpty()) return mesh

        // Compact unreferenced vertices
        val usedMap = IntArray(clusterCount) { -1 }
        val finalVerts = ArrayList<Float>(clusterCount * 3)
        val finalUvs = ArrayList<Float>(clusterCount * 2)
        val finalCols = ArrayList<Float>(clusterCount * 3)
        val finalIdx = IntArray(cleanIdx.size)
        for (i in cleanIdx.indices) {
            val c = cleanIdx[i]
            var mapped = usedMap[c]
            if (mapped < 0) {
                mapped = finalVerts.size / 3
                usedMap[c] = mapped
                finalVerts.add(cVerts[c * 3]); finalVerts.add(cVerts[c * 3 + 1]); finalVerts.add(cVerts[c * 3 + 2])
                finalUvs.add(cUvs[c * 2]); finalUvs.add(cUvs[c * 2 + 1])
                finalCols.add(cCols[c * 3]); finalCols.add(cCols[c * 3 + 1]); finalCols.add(cCols[c * 3 + 2])
            }
            finalIdx[i] = mapped
        }

        val vArr = finalVerts.toFloatArray()
        val nArr = MeshModifiersEngine.computeSmoothNormals(vArr, finalIdx)
        return MeshData(
            vertices = vArr,
            normals = nArr,
            uvs = finalUvs.toFloatArray(),
            indices = finalIdx,
            colors = finalCols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 12. Screw / Helix Modifier: sweeps the mesh cross-section along a helical spiral path
     * around the Y-axis with [turns] revolutions, [height] climb, and [steps] segments.
     */
    fun applyScrewHelix(
        mesh: MeshData,
        turns: Float = 2.0f,
        height: Float = 2.5f,
        steps: Int = 24
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val bounds = mesh.computeBounds()
        val profileRadius = ((bounds.max.x - bounds.min.x) * 0.5f).coerceIn(0.08f, 2.0f)
        val tubeRadius = (min(bounds.max.x - bounds.min.x, bounds.max.y - bounds.min.y) * 0.18f).coerceIn(0.04f, 0.5f)
        val majorRadius = (profileRadius * 0.85f).coerceAtLeast(tubeRadius * 1.4f)

        val safeTurns = turns.coerceIn(0.25f, 8.0f)
        val safeHeight = height.coerceIn(-12f, 12f)
        val ringSegs = 10
        val maxSteps = (MAX_TRIS / (ringSegs * 2)).coerceAtLeast(8)
        val safeSteps = steps.coerceIn(8, min(120, maxSteps))

        val ringCount = safeSteps + 1
        val vCount = ringCount * ringSegs
        val verts = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)
        val cols = FloatArray(vCount * 3) { 1f }
        val indices = IntArray(safeSteps * ringSegs * 6)

        val totalAngle = (safeTurns * 2.0 * PI).toFloat()
        val baseR = safeCol(mesh.colors, 0)
        val baseG = safeCol(mesh.colors, 1)
        val baseB = safeCol(mesh.colors, 2)

        for (s in 0..safeSteps) {
            val t = s.toFloat() / safeSteps.toFloat()
            val theta = t * totalAngle
            val cosT = cos(theta)
            val sinT = sin(theta)
            val cx = cosT * majorRadius
            val cy = bounds.min.y + t * safeHeight
            val cz = sinT * majorRadius

            // Tangent along helix
            val tx = -sinT * majorRadius * totalAngle
            val ty = safeHeight
            val tz = cosT * majorRadius * totalAngle
            val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
            val tangX = tx / tLen; val tangY = ty / tLen; val tangZ = tz / tLen

            // Outward radial normal
            val radX = cosT; val radY = 0f; val radZ = sinT
            // Binormal = tangent x radial
            var bx = tangY * radZ - tangZ * radY
            var by = tangZ * radX - tangX * radZ
            var bz = tangX * radY - tangY * radX
            val bLen = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-5f)
            bx /= bLen; by /= bLen; bz /= bLen

            for (r in 0 until ringSegs) {
                val phi = (r.toFloat() / ringSegs.toFloat()) * (2f * PI.toFloat())
                val cp = cos(phi) * tubeRadius
                val sp = sin(phi) * tubeRadius
                val idxV = s * ringSegs + r
                verts[idxV * 3] = cx + radX * cp + bx * sp
                verts[idxV * 3 + 1] = cy + radY * cp + by * sp
                verts[idxV * 3 + 2] = cz + radZ * cp + bz * sp
                uvs[idxV * 2] = r.toFloat() / ringSegs.toFloat()
                uvs[idxV * 2 + 1] = t * safeTurns
                cols[idxV * 3] = baseR; cols[idxV * 3 + 1] = baseG; cols[idxV * 3 + 2] = baseB
            }
        }

        var ptr = 0
        for (s in 0 until safeSteps) {
            val row0 = s * ringSegs
            val row1 = (s + 1) * ringSegs
            for (r in 0 until ringSegs) {
                val rn = (r + 1) % ringSegs
                val a = row0 + r
                val b = row0 + rn
                val c = row1 + r
                val d = row1 + rn
                indices[ptr++] = a; indices[ptr++] = c; indices[ptr++] = d
                indices[ptr++] = a; indices[ptr++] = d; indices[ptr++] = b
            }
        }

        val normals = MeshModifiersEngine.computeSmoothNormals(verts, indices)
        return MeshData(
            vertices = verts,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = cols,
            useVertexColors = mesh.useVertexColors
        )
    }

    /**
     * 13. Shear Modifier: slants geometry along [axis] proportionally to position along [along].
     */
    fun applyShear(
        mesh: MeshData,
        amount: Float = 0.4f,
        axis: ModifierAxis = ModifierAxis.X,
        along: ModifierAxis = ModifierAxis.Y
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val safeAmt = amount.coerceIn(-3.0f, 3.0f)
        val effAlong = if (along == axis) {
            when (axis) {
                ModifierAxis.X -> ModifierAxis.Y
                ModifierAxis.Y -> ModifierAxis.Z
                ModifierAxis.Z -> ModifierAxis.Y
            }
        } else {
            along
        }
        val bounds = mesh.computeBounds()
        val centerAlong = when (effAlong) {
            ModifierAxis.X -> bounds.center.x
            ModifierAxis.Y -> bounds.min.y
            ModifierAxis.Z -> bounds.center.z
        }

        val outVerts = mesh.vertices.copyOf()
        for (i in 0 until vc) {
            val b3 = i * 3
            val alongVal = when (effAlong) {
                ModifierAxis.X -> safeF(mesh.vertices[b3])
                ModifierAxis.Y -> safeF(mesh.vertices[b3 + 1])
                ModifierAxis.Z -> safeF(mesh.vertices[b3 + 2])
            }
            val shift = (alongVal - centerAlong) * safeAmt
            when (axis) {
                ModifierAxis.X -> outVerts[b3] = safeF(mesh.vertices[b3]) + shift
                ModifierAxis.Y -> outVerts[b3 + 1] = safeF(mesh.vertices[b3 + 1]) + shift
                ModifierAxis.Z -> outVerts[b3 + 2] = safeF(mesh.vertices[b3 + 2]) + shift
            }
        }
        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    /**
     * 14. Flip Normals Modifier: reverses every triangle's winding order and negates all vertex normals.
     */
    fun applyFlipNormals(mesh: MeshData): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val outIdx = mesh.indices.copyOf()
        var t = 0
        while (t + 2 < outIdx.size) {
            val tmp = outIdx[t + 1]
            outIdx[t + 1] = outIdx[t + 2]
            outIdx[t + 2] = tmp
            t += 3
        }
        val outNorms = FloatArray(mesh.normals.size)
        for (i in outNorms.indices) {
            val n = safeF(mesh.normals[i])
            outNorms[i] = -n
        }
        return mesh.copy(
            normals = outNorms,
            indices = outIdx,
            version = System.nanoTime()
        )
    }

    /**
     * 15. Bulge Modifier: smoothly expands or pinches the middle of a mesh along [axis] using sin(PI * t).
     */
    fun applyBulge(
        mesh: MeshData,
        strength: Float = 0.35f,
        axis: ModifierAxis = ModifierAxis.Y
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val safeStrength = strength.coerceIn(-0.85f, 2.5f)
        val bounds = mesh.computeBounds()
        val cx = bounds.center.x
        val cy = bounds.center.y
        val cz = bounds.center.z

        val minA = when (axis) {
            ModifierAxis.X -> bounds.min.x
            ModifierAxis.Y -> bounds.min.y
            ModifierAxis.Z -> bounds.min.z
        }
        val spanA = (when (axis) {
            ModifierAxis.X -> bounds.max.x - bounds.min.x
            ModifierAxis.Y -> bounds.max.y - bounds.min.y
            ModifierAxis.Z -> bounds.max.z - bounds.min.z
        }).coerceAtLeast(1e-4f)

        val outVerts = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val x = safeF(mesh.vertices[i * 3])
            val y = safeF(mesh.vertices[i * 3 + 1])
            val z = safeF(mesh.vertices[i * 3 + 2])
            val coordA = when (axis) {
                ModifierAxis.X -> x
                ModifierAxis.Y -> y
                ModifierAxis.Z -> z
            }
            val t = ((coordA - minA) / spanA).coerceIn(0f, 1f)
            val scale = (1f + safeStrength * sin(t * PI.toFloat())).coerceAtLeast(0.08f)
            when (axis) {
                ModifierAxis.X -> {
                    outVerts[i * 3] = x
                    outVerts[i * 3 + 1] = cy + (y - cy) * scale
                    outVerts[i * 3 + 2] = cz + (z - cz) * scale
                }
                ModifierAxis.Y -> {
                    outVerts[i * 3] = cx + (x - cx) * scale
                    outVerts[i * 3 + 1] = y
                    outVerts[i * 3 + 2] = cz + (z - cz) * scale
                }
                ModifierAxis.Z -> {
                    outVerts[i * 3] = cx + (x - cx) * scale
                    outVerts[i * 3 + 1] = cy + (y - cy) * scale
                    outVerts[i * 3 + 2] = z
                }
            }
        }
        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    /**
     * 16. Paint Gradient Modifier: paints smooth per-vertex RGB color gradient from [bottomColorHex]
     * to [topColorHex] along [axis] and enables vertex colors on the mesh.
     */
    fun applyPaintGradient(
        mesh: MeshData,
        bottomColorHex: Long = 0xFF1E3A8A,
        topColorHex: Long = 0xFFF59E0B,
        axis: ModifierAxis = ModifierAxis.Y
    ): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val bounds = mesh.computeBounds()
        val minA = when (axis) {
            ModifierAxis.X -> bounds.min.x
            ModifierAxis.Y -> bounds.min.y
            ModifierAxis.Z -> bounds.min.z
        }
        val spanA = (when (axis) {
            ModifierAxis.X -> bounds.max.x - bounds.min.x
            ModifierAxis.Y -> bounds.max.y - bounds.min.y
            ModifierAxis.Z -> bounds.max.z - bounds.min.z
        }).coerceAtLeast(1e-4f)

        val r0 = ((bottomColorHex shr 16) and 0xFF) / 255f
        val g0 = ((bottomColorHex shr 8) and 0xFF) / 255f
        val b0 = (bottomColorHex and 0xFF) / 255f
        val r1 = ((topColorHex shr 16) and 0xFF) / 255f
        val g1 = ((topColorHex shr 8) and 0xFF) / 255f
        val b1 = (topColorHex and 0xFF) / 255f

        val outCols = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val coordA = when (axis) {
                ModifierAxis.X -> safeF(mesh.vertices[i * 3])
                ModifierAxis.Y -> safeF(mesh.vertices[i * 3 + 1])
                ModifierAxis.Z -> safeF(mesh.vertices[i * 3 + 2])
            }
            val t = ((coordA - minA) / spanA).coerceIn(0f, 1f)
            outCols[i * 3] = (r0 + (r1 - r0) * t).coerceIn(0f, 1f)
            outCols[i * 3 + 1] = (g0 + (g1 - g0) * t).coerceIn(0f, 1f)
            outCols[i * 3 + 2] = (b0 + (b1 - b0) * t).coerceIn(0f, 1f)
        }
        return mesh.copy(
            colors = outCols,
            useVertexColors = true,
            version = System.nanoTime()
        )
    }

    /**
     * 17. UV Transform Modifier: tiles, offsets, and rotates UV coordinates around `(0.5, 0.5)`.
     */
    fun applyUvTransform(
        mesh: MeshData,
        scaleU: Float = 2.0f,
        scaleV: Float = 2.0f,
        offsetU: Float = 0.0f,
        offsetV: Float = 0.0f,
        rotateDeg: Float = 0.0f
    ): MeshData {
        if (mesh.vertexCount == 0) return mesh
        val vc = mesh.vertexCount
        val su = scaleU.takeIf { it.isFinite() }?.coerceIn(-64f, 64f) ?: 1f
        val sv = scaleV.takeIf { it.isFinite() }?.coerceIn(-64f, 64f) ?: 1f
        val ou = offsetU.takeIf { it.isFinite() }?.coerceIn(-64f, 64f) ?: 0f
        val ov = offsetV.takeIf { it.isFinite() }?.coerceIn(-64f, 64f) ?: 0f
        val rad = ((rotateDeg.takeIf { it.isFinite() } ?: 0f) * PI / 180.0).toFloat()
        val c = cos(rad)
        val s = sin(rad)

        val outUvs = FloatArray(vc * 2)
        for (i in 0 until vc) {
            val u = safeUv(mesh.uvs, i * 2) - 0.5f
            val v = safeUv(mesh.uvs, i * 2 + 1) - 0.5f
            val ru = u * c - v * s
            val rv = u * s + v * c
            outUvs[i * 2] = (ru + 0.5f) * su + ou
            outUvs[i * 2 + 1] = (rv + 0.5f) * sv + ov
        }
        return mesh.copy(
            uvs = outUvs,
            version = System.nanoTime()
        )
    }

    /**
     * 18. Normalize Scale Modifier: centers X/Z around 0, snaps bottom to Y = 0, and uniformly
     * scales the mesh so its largest bounding-box dimension equals [targetSize].
     */
    fun applyNormalizeScale(mesh: MeshData, targetSize: Float = 2.0f): MeshData {
        if (mesh.vertexCount == 0 || mesh.triangleCount == 0) return mesh
        val vc = mesh.vertexCount
        val bounds = mesh.computeBounds()
        val spanX = bounds.max.x - bounds.min.x
        val spanY = bounds.max.y - bounds.min.y
        val spanZ = bounds.max.z - bounds.min.z
        val maxDim = maxOf(spanX, spanY, spanZ).coerceAtLeast(1e-5f)
        val scale = targetSize.coerceIn(0.05f, 100f) / maxDim

        val cx = bounds.center.x
        val minY = bounds.min.y
        val cz = bounds.center.z

        val outVerts = FloatArray(vc * 3)
        for (i in 0 until vc) {
            outVerts[i * 3] = (safeF(mesh.vertices[i * 3]) - cx) * scale
            outVerts[i * 3 + 1] = (safeF(mesh.vertices[i * 3 + 1]) - minY) * scale
            outVerts[i * 3 + 2] = (safeF(mesh.vertices[i * 3 + 2]) - cz) * scale
        }
        val normals = MeshModifiersEngine.computeSmoothNormals(outVerts, mesh.indices)
        return mesh.copy(
            vertices = outVerts,
            normals = normals,
            version = System.nanoTime()
        )
    }

    // ---------- Internal Helpers ----------

    private fun addEdgeKey(map: LinkedHashMap<Long, Long>, a: Int, b: Int) {
        if (a == b) return
        val lo = min(a, b).toLong()
        val hi = max(a, b).toLong()
        val key = (lo shl 32) or (hi and 0xFFFFFFFFL)
        map[key] = key
    }

    private fun computeWeldedNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        val raw = MeshModifiersEngine.computeSmoothNormals(vertices, indices)
        val vc = vertices.size / 3
        val sums = HashMap<Long, FloatArray>(vc)
        val keys = LongArray(vc)
        for (i in 0 until vc) {
            val k = quantizePos(safeF(vertices[i * 3]), safeF(vertices[i * 3 + 1]), safeF(vertices[i * 3 + 2]))
            keys[i] = k
            val acc = sums.getOrPut(k) { FloatArray(3) }
            acc[0] += raw[i * 3]; acc[1] += raw[i * 3 + 1]; acc[2] += raw[i * 3 + 2]
        }
        val out = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val acc = sums[keys[i]]!!
            val len = sqrt(acc[0] * acc[0] + acc[1] * acc[1] + acc[2] * acc[2])
            if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                out[i * 3] = acc[0] * inv; out[i * 3 + 1] = acc[1] * inv; out[i * 3 + 2] = acc[2] * inv
            } else {
                out[i * 3] = 0f; out[i * 3 + 1] = 1f; out[i * 3 + 2] = 0f
            }
        }
        return out
    }

    private fun quantizePos(x: Float, y: Float, z: Float): Long {
        val qx = (x * 1000f).roundToInt().toLong() + 0x100000L
        val qy = (y * 1000f).roundToInt().toLong() + 0x100000L
        val qz = (z * 1000f).roundToInt().toLong() + 0x100000L
        return ((qx and 0x1FFFFFL) shl 42) or ((qy and 0x1FFFFFL) shl 21) or (qz and 0x1FFFFFL)
    }

    private fun packVoxelKey(gx: Int, gy: Int, gz: Int): Long {
        val ux = (gx + 0x100000).toLong() and 0x1FFFFFL
        val uy = (gy + 0x100000).toLong() and 0x1FFFFFL
        val uz = (gz + 0x100000).toLong() and 0x1FFFFFL
        return (ux shl 42) or (uy shl 21) or uz
    }

    private fun unpackVoxelX(key: Long): Int = ((key ushr 42) and 0x1FFFFFL).toInt() - 0x100000
    private fun unpackVoxelY(key: Long): Int = ((key ushr 21) and 0x1FFFFFL).toInt() - 0x100000
    private fun unpackVoxelZ(key: Long): Int = (key and 0x1FFFFFL).toInt() - 0x100000

    private fun dist3(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Float {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        return sqrt(dx * dx + dy * dy + dz * dz)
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

    private data class Bounds3D(
        val min: Vec3,
        val max: Vec3,
        val center: Vec3
    )

    private fun MeshData.computeBounds(): Bounds3D {
        val vc = vertexCount
        if (vc <= 0) return Bounds3D(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vc) {
            val x = safeF(vertices[i * 3])
            val y = safeF(vertices[i * 3 + 1])
            val z = safeF(vertices[i * 3 + 2])
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (z < minZ) minZ = z
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            if (z > maxZ) maxZ = z
        }
        return Bounds3D(
            min = Vec3(minX, minY, minZ),
            max = Vec3(maxX, maxY, maxZ),
            center = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
        )
    }
}
