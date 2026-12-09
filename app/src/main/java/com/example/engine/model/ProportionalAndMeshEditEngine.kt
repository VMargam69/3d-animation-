package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unified Phase D2 engine for:
 * 1. Proportional Editing (SMOOTH / SPHERE / SHARP / LINEAR + Connected-Only BFS + X-Mirror)
 * 2. Precision Transform Adjuster (GLOBAL / LOCAL / VIEW orientation Move & Axis Rotate)
 * 3. 5 Mesh Edit Modeling Tools (EXTRUDE, INSET, BEVEL, LOOP_CUT, SMOOTH) with clean normals & topology
 */
object ProportionalAndMeshEditEngine {

    /**
     * Evaluates normalized proportional falloff weight in [0, 1] for a vertex at distance `dist`
     * within `radius`.
     */
    fun evaluateFalloff(dist: Float, radius: Float, curve: ProportionalFalloff): Float {
        if (radius <= 1e-6f) return if (dist <= 1e-6f) 1f else 0f
        if (dist >= radius) return 0f
        if (dist <= 0f) return 1f
        val t = (1f - dist / radius).coerceIn(0f, 1f) // 1 at center, 0 at radius edge
        return when (curve) {
            ProportionalFalloff.LINEAR -> t
            ProportionalFalloff.SMOOTH -> t * t * (3f - 2f * t)
            ProportionalFalloff.SPHERE -> sqrt((1f - (1f - t) * (1f - t)).coerceIn(0f, 1f))
            ProportionalFalloff.SHARP -> t * t
        }
    }

    /**
     * Translates seed vertices and surrounding vertices smoothly inside `config.radius`.
     * When `config.connectedOnly == true`, uses BFS over mesh topology (welded by spatial position
     * so split-normal faces still stay connected within an island) so disconnected islands never move.
     * When `config.mirrorX == true`, applies X-mirrored displacement around X=0 as well.
     */
    fun translateWithProportionalEdit(
        mesh: MeshData,
        seedVertexIndices: Set<Int>,
        delta: Vec3,
        config: ProportionalEditConfig
    ): MeshData {
        val vCount = mesh.vertexCount
        if (vCount == 0 || seedVertexIndices.isEmpty()) return mesh
        val validSeeds = seedVertexIndices.filter { it in 0 until vCount }.toSet()
        if (validSeeds.isEmpty()) return mesh

        // Compute average pivot of seed vertices
        var cx = 0f; var cy = 0f; var cz = 0f
        for (vi in validSeeds) {
            cx += mesh.vertices[vi * 3]
            cy += mesh.vertices[vi * 3 + 1]
            cz += mesh.vertices[vi * 3 + 2]
        }
        val pivot = Vec3(cx / validSeeds.size, cy / validSeeds.size, cz / validSeeds.size)
        val mirrorPivot = Vec3(-pivot.x, pivot.y, pivot.z)
        val mirrorDelta = Vec3(-delta.x, delta.y, delta.z)

        // Connected-component mask when connectedOnly == true
        val allowedMask: BooleanArray? = if (config.enabled && config.connectedOnly) {
            buildConnectedComponentMask(mesh, validSeeds)
        } else {
            null
        }
        val mirrorAllowedMask: BooleanArray? = if (config.enabled && config.connectedOnly && config.mirrorX) {
            val mirrorSeeds = findMirrorSeeds(mesh, validSeeds)
            if (mirrorSeeds.isNotEmpty()) buildConnectedComponentMask(mesh, mirrorSeeds) else null
        } else {
            null
        }

        val outVerts = mesh.vertices.copyOf()
        val radius = config.radius.coerceAtLeast(1e-4f)

        for (i in 0 until vCount) {
            val px = mesh.vertices[i * 3]
            val py = mesh.vertices[i * 3 + 1]
            val pz = mesh.vertices[i * 3 + 2]
            val p = Vec3(px, py, pz)

            var dx = 0f; var dy = 0f; var dz = 0f
            var primaryW = 0f

            if (i in validSeeds) {
                primaryW = 1f
            } else if (config.enabled && (allowedMask == null || allowedMask[i])) {
                val dist = (p - pivot).length()
                primaryW = evaluateFalloff(dist, radius, config.falloff)
            }

            if (primaryW > 0f) {
                dx += delta.x * primaryW
                dy += delta.y * primaryW
                dz += delta.z * primaryW
            }

            if (config.mirrorX) {
                val mirrorAllowed = mirrorAllowedMask == null || mirrorAllowedMask[i]
                if (mirrorAllowed) {
                    val mDist = (p - mirrorPivot).length()
                    val mw = if (config.enabled) {
                        evaluateFalloff(mDist, radius, config.falloff)
                    } else if (mDist < 0.02f) {
                        1f
                    } else {
                        0f
                    }
                    // Avoid double-moving center-seam vertices on X=0
                    val effectiveMw = if (abs(px) < 1e-3f) 0f else mw * (1f - primaryW)
                    if (effectiveMw > 0f) {
                        dx += mirrorDelta.x * effectiveMw
                        dy += mirrorDelta.y * effectiveMw
                        dz += mirrorDelta.z * effectiveMw
                    }
                }
            }

            outVerts[i * 3] = px + dx
            outVerts[i * 3 + 1] = py + dy
            outVerts[i * 3 + 2] = pz + dz
        }

        return MeshEditingOps.recomputeNormals(
            mesh.copy(
                vertices = outVerts,
                version = System.nanoTime()
            )
        )
    }

    /**
     * Applies exact Precision Transform Move (m) + Axis Rotate (°) respecting GLOBAL, LOCAL, or VIEW orientation.
     */
    fun applyPrecisionTransform(
        node: SceneNode,
        moveDelta: Vec3,
        rotateAxis: TransformAxis,
        rotateAngleDeg: Float,
        orientation: TransformOrientation,
        cameraYawDeg: Float = 0f,
        cameraPitchDeg: Float = 0f
    ): Transform3D {
        val t = node.transform
        val worldDelta = when (orientation) {
            TransformOrientation.GLOBAL -> moveDelta
            TransformOrientation.LOCAL -> {
                val m = Math3D.createTrsMatrix(Vec3.ZERO, t.rotation, Vec3.ONE)
                Vec3(
                    m[0] * moveDelta.x + m[4] * moveDelta.y + m[8] * moveDelta.z,
                    m[1] * moveDelta.x + m[5] * moveDelta.y + m[9] * moveDelta.z,
                    m[2] * moveDelta.x + m[6] * moveDelta.y + m[10] * moveDelta.z
                )
            }
            TransformOrientation.VIEW -> {
                val yawRad = cameraYawDeg * (PI.toFloat() / 180f)
                val pitchRad = cameraPitchDeg * (PI.toFloat() / 180f)
                val right = Vec3(cos(yawRad), 0f, -sin(yawRad)).normalized()
                val forward = Vec3(
                    -sin(yawRad) * cos(pitchRad),
                    -sin(pitchRad),
                    -cos(yawRad) * cos(pitchRad)
                ).normalized()
                val up = right.cross(forward).normalized()
                right * moveDelta.x + up * moveDelta.y + forward * moveDelta.z
            }
        }

        val rotDelta = when (rotateAxis) {
            TransformAxis.X -> Vec3(rotateAngleDeg, 0f, 0f)
            TransformAxis.Y -> Vec3(0f, rotateAngleDeg, 0f)
            TransformAxis.Z -> Vec3(0f, 0f, rotateAngleDeg)
            TransformAxis.ALL -> Vec3(0f, rotateAngleDeg, 0f)
        }

        return t.copy(
            position = t.position + worldDelta,
            rotation = t.rotation + rotDelta
        )
    }

    /**
     * Executes one of the 5 Phase D2 Mesh Edit Modeling Tools with clean normals and zero NaN/Inf.
     */
    fun applyMeshEditOp(
        mesh: MeshData,
        op: MeshEditOpKind,
        amount: Float = 0.12f,
        selectedFaceIndex: Int = 0,
        proportionalRadius: Float = 0f,
        falloff: ProportionalFalloff = ProportionalFalloff.SMOOTH,
        connectedOnly: Boolean = false,
        mirrorX: Boolean = false
    ): MeshData {
        if (mesh.vertexCount < 3 || mesh.triangleCount < 1) return mesh
        val safeFace = selectedFaceIndex.coerceIn(0, mesh.triangleCount - 1)
        val safeAmount = if (amount.isFinite()) amount else 0.1f

        val result = when (op) {
            MeshEditOpKind.EXTRUDE -> {
                val extruded = MeshEditingOps.extrudeFace(mesh, safeFace, safeAmount.coerceIn(-2f, 2f))
                if (proportionalRadius > 1e-4f || mirrorX) {
                    val i0 = mesh.indices[safeFace * 3]
                    val i1 = mesh.indices[safeFace * 3 + 1]
                    val i2 = mesh.indices[safeFace * 3 + 2]
                    val p0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
                    val p1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
                    val p2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
                    val fn = (p1 - p0).cross(p2 - p0).normalized()
                    val newSeedStart = mesh.vertexCount
                    val seeds = (newSeedStart until extruded.vertexCount).toSet().ifEmpty { setOf(i0, i1, i2) }
                    translateWithProportionalEdit(
                        mesh = extruded,
                        seedVertexIndices = seeds,
                        delta = fn * (safeAmount * 0.25f),
                        config = ProportionalEditConfig(
                            enabled = proportionalRadius > 1e-4f,
                            radius = max(0.05f, proportionalRadius),
                            falloff = falloff,
                            connectedOnly = connectedOnly,
                            mirrorX = mirrorX
                        )
                    )
                } else {
                    extruded
                }
            }
            MeshEditOpKind.INSET -> {
                val factor = safeAmount.coerceIn(0.05f, 0.85f)
                MeshEditingOps.insetFace(mesh, safeFace, factor)
            }
            MeshEditOpKind.BEVEL -> {
                val bevelAmt = safeAmount.coerceIn(0.02f, 0.45f)
                MeshEditingOps.bevelMesh(mesh, bevelAmt)
            }
            MeshEditOpKind.LOOP_CUT -> {
                loopCutBisectMesh(mesh, cutOffset = safeAmount.coerceIn(-0.45f, 0.45f))
            }
            MeshEditOpKind.SMOOTH -> {
                val strength = safeAmount.coerceIn(0.05f, 1.0f)
                taubinVolumePreservingSmooth(mesh, iterations = 3, lambda = 0.45f * strength, mu = -0.47f * strength)
            }
        }
        return sanitizeMesh(result)
    }

    /**
     * Inserts a clean bisecting edge loop across the mesh's dominant extent axis (X, Y, or Z),
     * splitting every triangle that crosses the cut plane into 3 clean triangles with interpolated
     * positions, normals, UVs, vertex colors, and skinning weights.
     */
    fun loopCutBisectMesh(mesh: MeshData, cutOffset: Float = 0f): MeshData {
        val vCount = mesh.vertexCount
        val triCount = mesh.triangleCount
        if (vCount < 3 || triCount < 1) return mesh

        val bounds = mesh.computeLocalBounds()
        val ext = bounds.max - bounds.min
        // Pick longest axis for clean loop cut
        val axis = when {
            ext.y >= ext.x && ext.y >= ext.z -> 1
            ext.x >= ext.y && ext.x >= ext.z -> 0
            else -> 2
        }
        val mid = when (axis) {
            0 -> (bounds.min.x + bounds.max.x) * 0.5f + ext.x * cutOffset * 0.5f
            1 -> (bounds.min.y + bounds.max.y) * 0.5f + ext.y * cutOffset * 0.5f
            else -> (bounds.min.z + bounds.max.z) * 0.5f + ext.z * cutOffset * 0.5f
        }

        val verts = mesh.vertices.toMutableList()
        val norms = mesh.normals.toMutableList()
        val uvs = mesh.uvs.toMutableList()
        val colors = mesh.colors.toMutableList()
        val jIdx = mesh.jointIndices.toMutableList()
        val jW = mesh.jointWeights.toMutableList()
        val outIndices = ArrayList<Int>(mesh.indices.size + triCount * 3)

        val edgeCache = HashMap<Long, Int>()
        val hasColors = colors.size >= vCount * 3
        val hasJoints = jIdx.size >= vCount * 4 && jW.size >= vCount * 4

        fun coord(vi: Int): Float = verts[vi * 3 + axis]

        fun getCutVertex(a: Int, b: Int): Int {
            val lo = min(a, b).toLong()
            val hi = max(a, b).toLong()
            val key = (lo shl 32) or hi
            edgeCache[key]?.let { return it }
            val ca = coord(a)
            val cb = coord(b)
            val t = if (abs(cb - ca) < 1e-6f) 0.5f else ((mid - ca) / (cb - ca)).coerceIn(0.05f, 0.95f)
            val newIdx = verts.size / 3
            for (k in 0 until 3) {
                verts.add(verts[a * 3 + k] * (1f - t) + verts[b * 3 + k] * t)
                norms.add(norms[a * 3 + k] * (1f - t) + norms[b * 3 + k] * t)
            }
            uvs.add(uvs[a * 2] * (1f - t) + uvs[b * 2] * t)
            uvs.add(uvs[a * 2 + 1] * (1f - t) + uvs[b * 2 + 1] * t)
            if (hasColors) {
                for (k in 0 until 3) colors.add(colors[a * 3 + k] * (1f - t) + colors[b * 3 + k] * t)
            }
            if (hasJoints) {
                val src = if (t < 0.5f) a else b
                for (k in 0 until 4) {
                    jIdx.add(jIdx[src * 4 + k])
                    jW.add(jW[src * 4 + k])
                }
            }
            edgeCache[key] = newIdx
            return newIdx
        }

        var cutCount = 0
        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3].coerceIn(0, vCount - 1)
            val i1 = mesh.indices[t * 3 + 1].coerceIn(0, vCount - 1)
            val i2 = mesh.indices[t * 3 + 2].coerceIn(0, vCount - 1)
            val s0 = coord(i0) >= mid
            val s1 = coord(i1) >= mid
            val s2 = coord(i2) >= mid

            if (s0 == s1 && s1 == s2) {
                outIndices.add(i0); outIndices.add(i1); outIndices.add(i2)
            } else {
                cutCount++
                // Find the lone vertex on one side of the plane; preserve winding order
                val (lone, b, c) = when {
                    s0 != s1 && s0 != s2 -> Triple(i0, i1, i2)
                    s1 != s0 && s1 != s2 -> Triple(i1, i2, i0)
                    else -> Triple(i2, i0, i1)
                }
                val m1 = getCutVertex(lone, b)
                val m2 = getCutVertex(lone, c)
                // Emit 3 clean triangles preserving original orientation
                outIndices.add(lone); outIndices.add(m1); outIndices.add(m2)
                outIndices.add(m1); outIndices.add(b); outIndices.add(c)
                outIndices.add(m1); outIndices.add(c); outIndices.add(m2)
            }
        }

        // If plane happened not to cross any triangle (e.g., flat plane on cut axis), fall back to clean subdivide
        if (cutCount == 0) {
            return MeshEditingOps.subdivideMesh(mesh)
        }

        val vArr = verts.toFloatArray()
        val iArr = outIndices.toIntArray()
        return MeshEditingOps.recomputeNormals(
            mesh.copy(
                vertices = vArr,
                normals = FloatArray(vArr.size),
                uvs = uvs.toFloatArray(),
                indices = iArr,
                jointIndices = jIdx.toIntArray(),
                jointWeights = jW.toFloatArray(),
                colors = colors.toFloatArray(),
                version = System.nanoTime()
            )
        )
    }

    /**
     * Volume-preserving Taubin (`+lambda` / `-mu`) Laplacian mesh smoothing over spatially welded vertex neighborhoods.
     */
    fun taubinVolumePreservingSmooth(
        mesh: MeshData,
        iterations: Int = 3,
        lambda: Float = 0.45f,
        mu: Float = -0.47f
    ): MeshData {
        val vCount = mesh.vertexCount
        val triCount = mesh.triangleCount
        if (vCount < 3 || triCount < 1) return mesh

        // Weld spatially coincident vertices so split-normal faces smooth without cracking open
        val spatialId = IntArray(vCount)
        val keyToSpatial = HashMap<Long, Int>(vCount)
        var sCount = 0
        for (i in 0 until vCount) {
            val qx = (mesh.vertices[i * 3] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val qy = (mesh.vertices[i * 3 + 1] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val qz = (mesh.vertices[i * 3 + 2] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val key = (qx shl 42) or (qy shl 21) or qz
            val sid = keyToSpatial.getOrPut(key) { sCount++ }
            spatialId[i] = sid
        }

        val posX = FloatArray(sCount)
        val posY = FloatArray(sCount)
        val posZ = FloatArray(sCount)
        val sCounts = IntArray(sCount)
        for (i in 0 until vCount) {
            val s = spatialId[i]
            posX[s] += mesh.vertices[i * 3]
            posY[s] += mesh.vertices[i * 3 + 1]
            posZ[s] += mesh.vertices[i * 3 + 2]
            sCounts[s]++
        }
        for (s in 0 until sCount) {
            val inv = 1f / max(1, sCounts[s])
            posX[s] *= inv; posY[s] *= inv; posZ[s] *= inv
        }

        val neighbors = Array(sCount) { HashSet<Int>(8) }
        for (t in 0 until triCount) {
            val a = spatialId[mesh.indices[t * 3].coerceIn(0, vCount - 1)]
            val b = spatialId[mesh.indices[t * 3 + 1].coerceIn(0, vCount - 1)]
            val c = spatialId[mesh.indices[t * 3 + 2].coerceIn(0, vCount - 1)]
            if (a != b) { neighbors[a].add(b); neighbors[b].add(a) }
            if (b != c) { neighbors[b].add(c); neighbors[c].add(b) }
            if (c != a) { neighbors[c].add(a); neighbors[a].add(c) }
        }

        val nextX = FloatArray(sCount)
        val nextY = FloatArray(sCount)
        val nextZ = FloatArray(sCount)

        fun relaxPass(factor: Float) {
            for (s in 0 until sCount) {
                val nbs = neighbors[s]
                if (nbs.isEmpty()) {
                    nextX[s] = posX[s]; nextY[s] = posY[s]; nextZ[s] = posZ[s]
                    continue
                }
                var ax = 0f; var ay = 0f; var az = 0f
                for (nb in nbs) {
                    ax += posX[nb]; ay += posY[nb]; az += posZ[nb]
                }
                val inv = 1f / nbs.size
                nextX[s] = posX[s] + (ax * inv - posX[s]) * factor
                nextY[s] = posY[s] + (ay * inv - posY[s]) * factor
                nextZ[s] = posZ[s] + (az * inv - posZ[s]) * factor
            }
            System.arraycopy(nextX, 0, posX, 0, sCount)
            System.arraycopy(nextY, 0, posY, 0, sCount)
            System.arraycopy(nextZ, 0, posZ, 0, sCount)
        }

        repeat(iterations.coerceIn(1, 10)) {
            relaxPass(lambda)
            relaxPass(mu)
        }

        val outVerts = FloatArray(mesh.vertices.size)
        for (i in 0 until vCount) {
            val s = spatialId[i]
            outVerts[i * 3] = posX[s]
            outVerts[i * 3 + 1] = posY[s]
            outVerts[i * 3 + 2] = posZ[s]
        }

        return MeshEditingOps.recomputeNormals(
            mesh.copy(
                vertices = outVerts,
                version = System.nanoTime()
            )
        )
    }

    private fun buildConnectedComponentMask(mesh: MeshData, seeds: Set<Int>): BooleanArray {
        val vCount = mesh.vertexCount
        val triCount = mesh.triangleCount
        val spatialId = IntArray(vCount)
        val keyToSpatial = HashMap<Long, Int>(vCount)
        var sCount = 0
        for (i in 0 until vCount) {
            val qx = (mesh.vertices[i * 3] * 1000f).roundToInt().toLong() and 0x1FFFFFL
            val qy = (mesh.vertices[i * 3 + 1] * 1000f).roundToInt().toLong() and 0x1FFFFFL
            val qz = (mesh.vertices[i * 3 + 2] * 1000f).roundToInt().toLong() and 0x1FFFFFL
            val key = (qx shl 42) or (qy shl 21) or qz
            spatialId[i] = keyToSpatial.getOrPut(key) { sCount++ }
        }

        val adj = Array(sCount) { ArrayList<Int>(6) }
        for (t in 0 until triCount) {
            val a = spatialId[mesh.indices[t * 3].coerceIn(0, vCount - 1)]
            val b = spatialId[mesh.indices[t * 3 + 1].coerceIn(0, vCount - 1)]
            val c = spatialId[mesh.indices[t * 3 + 2].coerceIn(0, vCount - 1)]
            adj[a].add(b); adj[b].add(a)
            adj[b].add(c); adj[c].add(b)
            adj[c].add(a); adj[a].add(c)
        }

        val visitedS = BooleanArray(sCount)
        val queue = ArrayDeque<Int>()
        for (vi in seeds) {
            val s = spatialId[vi]
            if (!visitedS[s]) {
                visitedS[s] = true
                queue.addLast(s)
            }
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (nb in adj[cur]) {
                if (!visitedS[nb]) {
                    visitedS[nb] = true
                    queue.addLast(nb)
                }
            }
        }
        return BooleanArray(vCount) { i -> visitedS[spatialId[i]] }
    }

    private fun findMirrorSeeds(mesh: MeshData, seeds: Set<Int>): Set<Int> {
        val vCount = mesh.vertexCount
        val out = HashSet<Int>()
        for (vi in seeds) {
            val target = Vec3(-mesh.vertices[vi * 3], mesh.vertices[vi * 3 + 1], mesh.vertices[vi * 3 + 2])
            var bestIdx = -1
            var bestD = Float.POSITIVE_INFINITY
            for (i in 0 until vCount) {
                val dx = mesh.vertices[i * 3] - target.x
                val dy = mesh.vertices[i * 3 + 1] - target.y
                val dz = mesh.vertices[i * 3 + 2] - target.z
                val d = dx * dx + dy * dy + dz * dz
                if (d < bestD) {
                    bestD = d
                    bestIdx = i
                }
            }
            if (bestIdx >= 0) out.add(bestIdx)
        }
        return out
    }

    private fun sanitizeMesh(mesh: MeshData): MeshData {
        val v = mesh.vertices.copyOf()
        val n = mesh.normals.copyOf()
        val u = mesh.uvs.copyOf()
        for (i in v.indices) if (!v[i].isFinite()) v[i] = 0f
        for (i in n.indices) if (!n[i].isFinite()) n[i] = if (i % 3 == 1) 1f else 0f
        for (i in u.indices) if (!u[i].isFinite()) u[i] = 0f
        return mesh.copy(vertices = v, normals = n, uvs = u, version = System.nanoTime())
    }
}
