package com.example.engine.model

import kotlin.math.pow
import kotlin.math.sqrt

object MeshEditingOps {

    fun recomputeNormals(mesh: MeshData): MeshData {
        val vc = mesh.vertexCount
        val acc = FloatArray(vc * 3)
        val tris = mesh.triangleCount
        for (t in 0 until tris) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue
            val v0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
            val v1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
            val v2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
            val fn = (v1 - v0).cross(v2 - v0)
            for (idx in intArrayOf(i0, i1, i2)) {
                acc[idx * 3] += fn.x
                acc[idx * 3 + 1] += fn.y
                acc[idx * 3 + 2] += fn.z
            }
        }
        for (i in 0 until vc) {
            val nx = acc[i * 3]; val ny = acc[i * 3 + 1]; val nz = acc[i * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                acc[i * 3] = nx / len
                acc[i * 3 + 1] = ny / len
                acc[i * 3 + 2] = nz / len
            } else {
                acc[i * 3] = 0f; acc[i * 3 + 1] = 1f; acc[i * 3 + 2] = 0f
            }
        }
        return mesh.copy(normals = acc).bumpVersion()
    }

    /**
     * Shifts all local mesh vertex positions by `-localOffset`, moving the mesh's
     * local origin (0,0,0) to `localOffset`. Normals, UVs, indices, vertex colors,
     * and skinning weights remain preserved.
     */
    fun shiftMeshOrigin(mesh: MeshData, localOffset: Vec3): MeshData {
        if (mesh.vertexCount == 0) return mesh
        if (kotlin.math.abs(localOffset.x) < 1e-6f &&
            kotlin.math.abs(localOffset.y) < 1e-6f &&
            kotlin.math.abs(localOffset.z) < 1e-6f
        ) {
            return mesh
        }
        val shifted = FloatArray(mesh.vertices.size)
        val vc = mesh.vertexCount
        for (i in 0 until vc) {
            val base = i * 3
            shifted[base] = mesh.vertices[base] - localOffset.x
            shifted[base + 1] = mesh.vertices[base + 1] - localOffset.y
            shifted[base + 2] = mesh.vertices[base + 2] - localOffset.z
        }
        return mesh.copy(vertices = shifted).bumpVersion()
    }

    /**
     * Translates a single vertex, edge pair, or triangle face along delta (Edit Mode).
     */
    fun translateSubElement(
        mesh: MeshData,
        subMode: EditSubMode,
        elementIndex: Int,
        delta: Vec3
    ): MeshData {
        if (mesh.vertexCount == 0) return mesh
        val verts = mesh.vertices.copyOf()
        val affected = when (subMode) {
            EditSubMode.VERTEX -> setOf(elementIndex.coerceIn(0, mesh.vertexCount - 1))
            EditSubMode.EDGE -> {
                val tri = (elementIndex / 3).coerceIn(0, (mesh.triangleCount - 1).coerceAtLeast(0))
                val e = elementIndex % 3
                if (mesh.triangleCount == 0) emptySet()
                else setOf(mesh.indices[tri * 3 + e], mesh.indices[tri * 3 + ((e + 1) % 3)])
            }
            EditSubMode.FACE -> {
                val tri = elementIndex.coerceIn(0, (mesh.triangleCount - 1).coerceAtLeast(0))
                if (mesh.triangleCount == 0) emptySet()
                else setOf(mesh.indices[tri * 3], mesh.indices[tri * 3 + 1], mesh.indices[tri * 3 + 2])
            }
        }
        val vc = mesh.vertexCount
        for (idx in affected) {
            if (idx !in 0 until vc) continue
            verts[idx * 3] += delta.x
            verts[idx * 3 + 1] += delta.y
            verts[idx * 3 + 2] += delta.z
        }
        return recomputeNormals(mesh.copy(vertices = verts))
    }

    /**
     * Real 3D Extrude operation on a triangle face: clones face vertices along the face normal
     * and stitches 3 side quads (6 triangles) around the extruded rim.
     */
    fun extrudeFace(mesh: MeshData, faceIndex: Int, distance: Float = 0.28f): MeshData {
        if (mesh.triangleCount == 0) return mesh
        val f = faceIndex.coerceIn(0, mesh.triangleCount - 1)
        val i0 = mesh.indices[f * 3]
        val i1 = mesh.indices[f * 3 + 1]
        val i2 = mesh.indices[f * 3 + 2]

        val oldVc = mesh.vertexCount
        if (i0 !in 0 until oldVc || i1 !in 0 until oldVc || i2 !in 0 until oldVc) return mesh
        val v0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
        val v1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
        val v2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
        val normal = (v1 - v0).cross(v2 - v0).normalized()

        val newVerts = mesh.vertices.toMutableList()
        val newUvs = MutableList(oldVc * 2) { idx -> mesh.uvs.getOrElse(idx) { 0f } }
        val newJIdx = MutableList(oldVc * 4) { idx -> mesh.jointIndices.getOrElse(idx) { 0 } }
        val newJWgt = MutableList(oldVc * 4) { idx -> mesh.jointWeights.getOrElse(idx) { if (idx % 4 == 0) 1f else 0f } }
        val newCols = MutableList(oldVc * 3) { idx -> mesh.colors.getOrElse(idx) { 1f } }
        val newIndices = mesh.indices.toMutableList()

        val srcIds = intArrayOf(i0, i1, i2)
        val srcPts = arrayOf(v0, v1, v2)
        val n0 = oldVc; val n1 = oldVc + 1; val n2 = oldVc + 2

        for (k in 0..2) {
            val extruded = srcPts[k] + normal * distance
            newVerts.add(extruded.x); newVerts.add(extruded.y); newVerts.add(extruded.z)
            newUvs.add(mesh.uvs.getOrElse(srcIds[k] * 2) { 0f })
            newUvs.add(mesh.uvs.getOrElse(srcIds[k] * 2 + 1) { 0f })
            for (c in 0..2) newCols.add(mesh.colors.getOrElse(srcIds[k] * 3 + c) { 1f })
            for (b in 0..3) {
                newJIdx.add(mesh.jointIndices.getOrElse(srcIds[k] * 4 + b) { 0 })
                newJWgt.add(mesh.jointWeights.getOrElse(srcIds[k] * 4 + b) { if (b == 0) 1f else 0f })
            }
        }

        // Replace original face with extruded cap
        newIndices[f * 3] = n0
        newIndices[f * 3 + 1] = n1
        newIndices[f * 3 + 2] = n2

        // Add 3 side quads (6 triangles)
        fun addQuad(a: Int, b: Int, c: Int, d: Int) {
            newIndices.add(a); newIndices.add(b); newIndices.add(c)
            newIndices.add(a); newIndices.add(c); newIndices.add(d)
        }
        addQuad(i0, i1, n1, n0)
        addQuad(i1, i2, n2, n1)
        addQuad(i2, i0, n0, n2)

        val rebuilt = MeshData(
            vertices = newVerts.toFloatArray(),
            normals = FloatArray(newVerts.size),
            uvs = newUvs.toFloatArray(),
            indices = newIndices.toIntArray(),
            jointIndices = newJIdx.toIntArray(),
            jointWeights = newJWgt.toFloatArray(),
            colors = newCols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
        return recomputeNormals(rebuilt)
    }

    /**
     * Real 3D Inset operation: pulls a new inner triangle toward the face centroid and bridges the frame.
     */
    fun insetFace(mesh: MeshData, faceIndex: Int, factor: Float = 0.28f): MeshData {
        if (mesh.triangleCount == 0) return mesh
        val f = faceIndex.coerceIn(0, mesh.triangleCount - 1)
        val i0 = mesh.indices[f * 3]
        val i1 = mesh.indices[f * 3 + 1]
        val i2 = mesh.indices[f * 3 + 2]

        val oldVc = mesh.vertexCount
        if (i0 !in 0 until oldVc || i1 !in 0 until oldVc || i2 !in 0 until oldVc) return mesh
        val v0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
        val v1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
        val v2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
        val center = (v0 + v1 + v2) / 3f

        val newVerts = mesh.vertices.toMutableList()
        val newUvs = MutableList(oldVc * 2) { idx -> mesh.uvs.getOrElse(idx) { 0f } }
        val newJIdx = MutableList(oldVc * 4) { idx -> mesh.jointIndices.getOrElse(idx) { 0 } }
        val newJWgt = MutableList(oldVc * 4) { idx -> mesh.jointWeights.getOrElse(idx) { if (idx % 4 == 0) 1f else 0f } }
        val newCols = MutableList(oldVc * 3) { idx -> mesh.colors.getOrElse(idx) { 1f } }
        val newIndices = mesh.indices.toMutableList()

        val srcIds = intArrayOf(i0, i1, i2)
        val srcPts = arrayOf(v0, v1, v2)
        for (k in 0..2) {
            val insetPt = Vec3.lerp(srcPts[k], center, factor.coerceIn(0.1f, 0.7f))
            newVerts.add(insetPt.x); newVerts.add(insetPt.y); newVerts.add(insetPt.z)
            newUvs.add(mesh.uvs.getOrElse(srcIds[k] * 2) { 0f })
            newUvs.add(mesh.uvs.getOrElse(srcIds[k] * 2 + 1) { 0f })
            for (c in 0..2) newCols.add(mesh.colors.getOrElse(srcIds[k] * 3 + c) { 1f })
            for (b in 0..3) {
                newJIdx.add(mesh.jointIndices.getOrElse(srcIds[k] * 4 + b) { 0 })
                newJWgt.add(mesh.jointWeights.getOrElse(srcIds[k] * 4 + b) { if (b == 0) 1f else 0f })
            }
        }
        val n0 = oldVc; val n1 = oldVc + 1; val n2 = oldVc + 2
        newIndices[f * 3] = n0; newIndices[f * 3 + 1] = n1; newIndices[f * 3 + 2] = n2
        fun addQuad(a: Int, b: Int, c: Int, d: Int) {
            newIndices.add(a); newIndices.add(b); newIndices.add(c)
            newIndices.add(a); newIndices.add(c); newIndices.add(d)
        }
        addQuad(i0, i1, n1, n0)
        addQuad(i1, i2, n2, n1)
        addQuad(i2, i0, n0, n2)

        val rebuilt = MeshData(
            vertices = newVerts.toFloatArray(),
            normals = FloatArray(newVerts.size),
            uvs = newUvs.toFloatArray(),
            indices = newIndices.toIntArray(),
            jointIndices = newJIdx.toIntArray(),
            jointWeights = newJWgt.toFloatArray(),
            colors = newCols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
        return recomputeNormals(rebuilt)
    }

    /**
     * Real 1-to-4 midpoint Triangle Subdivision (capped for mobile responsiveness).
     */
    fun subdivideMesh(mesh: MeshData): MeshData {
        if (mesh.triangleCount == 0 || mesh.triangleCount > 6000) return mesh
        val oldVc = mesh.vertexCount
        val verts = mesh.vertices.toMutableList()
        val uvs = MutableList(oldVc * 2) { idx -> mesh.uvs.getOrElse(idx) { 0f } }
        val jIdx = MutableList(oldVc * 4) { idx -> mesh.jointIndices.getOrElse(idx) { 0 } }
        val jWgt = MutableList(oldVc * 4) { idx -> mesh.jointWeights.getOrElse(idx) { if (idx % 4 == 0) 1f else 0f } }
        val cols = MutableList(oldVc * 3) { idx -> mesh.colors.getOrElse(idx) { 1f } }
        val newIndices = ArrayList<Int>(mesh.indices.size * 4)
        val midpointCache = HashMap<Long, Int>()

        fun getMidpoint(a: Int, b: Int): Int {
            val lo = minOf(a, b).toLong()
            val hi = maxOf(a, b).toLong()
            val key = (lo shl 32) or hi
            midpointCache[key]?.let { return it }

            val idx = verts.size / 3
            verts.add((mesh.vertices[a * 3] + mesh.vertices[b * 3]) * 0.5f)
            verts.add((mesh.vertices[a * 3 + 1] + mesh.vertices[b * 3 + 1]) * 0.5f)
            verts.add((mesh.vertices[a * 3 + 2] + mesh.vertices[b * 3 + 2]) * 0.5f)
            uvs.add((mesh.uvs.getOrElse(a * 2) { 0f } + mesh.uvs.getOrElse(b * 2) { 0f }) * 0.5f)
            uvs.add((mesh.uvs.getOrElse(a * 2 + 1) { 0f } + mesh.uvs.getOrElse(b * 2 + 1) { 0f }) * 0.5f)
            for (c in 0..2) {
                cols.add((mesh.colors.getOrElse(a * 3 + c) { 1f } + mesh.colors.getOrElse(b * 3 + c) { 1f }) * 0.5f)
            }
            for (k in 0..3) {
                jIdx.add(mesh.jointIndices.getOrElse(a * 4 + k) { 0 })
                jWgt.add(mesh.jointWeights.getOrElse(a * 4 + k) { if (k == 0) 1f else 0f })
            }
            midpointCache[key] = idx
            return idx
        }

        for (t in 0 until mesh.triangleCount) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until oldVc || i1 !in 0 until oldVc || i2 !in 0 until oldVc) continue
            val m01 = getMidpoint(i0, i1)
            val m12 = getMidpoint(i1, i2)
            val m20 = getMidpoint(i2, i0)
            newIndices.add(i0); newIndices.add(m01); newIndices.add(m20)
            newIndices.add(m01); newIndices.add(i1); newIndices.add(m12)
            newIndices.add(m20); newIndices.add(m12); newIndices.add(i2)
            newIndices.add(m01); newIndices.add(m12); newIndices.add(m20)
        }

        val rebuilt = MeshData(
            vertices = verts.toFloatArray(),
            normals = FloatArray(verts.size),
            uvs = uvs.toFloatArray(),
            indices = newIndices.toIntArray(),
            jointIndices = jIdx.toIntArray(),
            jointWeights = jWgt.toFloatArray(),
            colors = cols.toFloatArray(),
            useVertexColors = mesh.useVertexColors
        )
        return recomputeNormals(rebuilt)
    }

    /**
     * Smooth Bevel / Chamfer: subdivides once and applies gentle Laplacian corner softening.
     */
    fun bevelMesh(mesh: MeshData, strength: Float = 0.18f): MeshData {
        val sub = if (mesh.triangleCount < 1500) subdivideMesh(mesh) else mesh
        val vc = sub.vertexCount
        val adj = Array(vc) { HashSet<Int>() }
        for (t in 0 until sub.triangleCount) {
            val a = sub.indices[t * 3]; val b = sub.indices[t * 3 + 1]; val c = sub.indices[t * 3 + 2]
            if (a !in 0 until vc || b !in 0 until vc || c !in 0 until vc) continue
            adj[a].add(b); adj[a].add(c)
            adj[b].add(a); adj[b].add(c)
            adj[c].add(a); adj[c].add(b)
        }
        val outVerts = sub.vertices.copyOf()
        val s = strength.coerceIn(0.05f, 0.45f)
        for (i in 0 until vc) {
            val nbrs = adj[i]
            if (nbrs.isEmpty()) continue
            var ax = 0f; var ay = 0f; var az = 0f
            for (n in nbrs) {
                ax += sub.vertices[n * 3]
                ay += sub.vertices[n * 3 + 1]
                az += sub.vertices[n * 3 + 2]
            }
            val inv = 1f / nbrs.size
            outVerts[i * 3] = sub.vertices[i * 3] * (1f - s) + (ax * inv) * s
            outVerts[i * 3 + 1] = sub.vertices[i * 3 + 1] * (1f - s) + (ay * inv) * s
            outVerts[i * 3 + 2] = sub.vertices[i * 3 + 2] * (1f - s) + (az * inv) * s
        }
        return recomputeNormals(sub.copy(vertices = outVerts))
    }

    /**
     * Proximity-based Automatic Skinning: assigns each vertex up to 4 closest bones with normalized smooth weights.
     */
    fun autoBindMeshToSkeleton(mesh: MeshData, skeleton: SkeletonData): MeshData {
        if (skeleton.bones.isEmpty() || mesh.vertexCount == 0) return mesh
        val restPos = skeleton.computeWorldJointPositions(skeleton.bones.associate { it.id to Vec3.ZERO })
        val boneMidpoints = skeleton.bones.take(SkeletonData.MAX_BONES).mapIndexed { idx, b ->
            val (head, tail) = restPos[b.id] ?: (Vec3.ZERO to Vec3(0f, 0.3f, 0f))
            idx to ((head + tail) * 0.5f)
        }
        val vc = mesh.vertexCount
        val jIdx = IntArray(vc * 4)
        val jWgt = FloatArray(vc * 4)

        for (v in 0 until vc) {
            val p = Vec3(mesh.vertices[v * 3], mesh.vertices[v * 3 + 1], mesh.vertices[v * 3 + 2])
            val ranked = boneMidpoints.map { (idx, mid) ->
                val d = (p - mid).length().coerceAtLeast(0.02f)
                idx to (1f / d.pow(2.5f))
            }.sortedByDescending { it.second }.take(4)

            val sum = ranked.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1e-5f)
            ranked.forEachIndexed { slot, (bIdx, w) ->
                jIdx[v * 4 + slot] = bIdx
                jWgt[v * 4 + slot] = w / sum
            }
        }
        return mesh.copy(jointIndices = jIdx, jointWeights = jWgt).bumpVersion()
    }

    /**
     * Adjusts mesh normal smoothness by crease angle (0° = crisp flat-faceted, 100° = fully welded smooth shading).
     * Matches spatial vertices sharing the same position within epsilon so Cube/Cylinder/Pyramid meshes
     * smoothly transition from crisp facets to silky rounded shading in real time.
     */
    fun applySmoothnessAngle(mesh: MeshData, angleDeg: Float): MeshData {
        val vc = mesh.vertexCount
        val tris = mesh.triangleCount
        if (vc == 0 || tris == 0) return mesh
        val clampedDeg = angleDeg.coerceIn(0f, 100f)
        val cosThreshold = kotlin.math.cos(Math.toRadians(clampedDeg.toDouble())).toFloat()

        // 1. Compute per-triangle face normals
        val triNormals = Array(tris) { Vec3(0f, 1f, 0f) }
        val vertTriRefs = Array(vc) { ArrayList<Int>(4) }
        val posKeyMap = HashMap<Long, ArrayList<Int>>(vc)
        fun quantKey(x: Float, y: Float, z: Float): Long {
            val qx = kotlin.math.round(x * 1000f).toLong() + 500_000L
            val qy = kotlin.math.round(y * 1000f).toLong() + 500_000L
            val qz = kotlin.math.round(z * 1000f).toLong() + 500_000L
            return (qx shl 40) xor (qy shl 20) xor qz
        }

        for (i in 0 until vc) {
            val k = quantKey(mesh.vertices[i * 3], mesh.vertices[i * 3 + 1], mesh.vertices[i * 3 + 2])
            posKeyMap.getOrPut(k) { ArrayList(4) }.add(i)
        }

        for (t in 0 until tris) {
            val i0 = mesh.indices[t * 3]; val i1 = mesh.indices[t * 3 + 1]; val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue
            val v0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
            val v1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
            val v2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
            val fn = (v1 - v0).cross(v2 - v0)
            val len = fn.length()
            triNormals[t] = if (len > 1e-6f) fn / len else Vec3(0f, 1f, 0f)
            vertTriRefs[i0].add(t); vertTriRefs[i1].add(t); vertTriRefs[i2].add(t)
        }

        // 2. For each vertex, average unique coincident face normals within the crease angle threshold
        val outNorms = FloatArray(vc * 3)
        val smoothBlend = (clampedDeg / 100f).coerceIn(0f, 1f)
        val seenDirections = ArrayList<Vec3>(8)
        for (i in 0 until vc) {
            val ownTris = vertTriRefs[i]
            if (ownTris.isEmpty()) {
                outNorms[i * 3] = 0f; outNorms[i * 3 + 1] = 1f; outNorms[i * 3 + 2] = 0f
                continue
            }
            var refX = 0f; var refY = 0f; var refZ = 0f
            for (t in ownTris) {
                refX += triNormals[t].x; refY += triNormals[t].y; refZ += triNormals[t].z
            }
            val refLen = sqrt(refX * refX + refY * refY + refZ * refZ).coerceAtLeast(1e-6f)
            val refN = Vec3(refX / refLen, refY / refLen, refZ / refLen)

            var accX = refN.x; var accY = refN.y; var accZ = refN.z
            if (clampedDeg > 1f) {
                seenDirections.clear()
                seenDirections.add(refN)
                val k = quantKey(mesh.vertices[i * 3], mesh.vertices[i * 3 + 1], mesh.vertices[i * 3 + 2])
                val siblings = posKeyMap[k].orEmpty()
                for (sib in siblings) {
                    for (t in vertTriRefs[sib]) {
                        val tn = triNormals[t]
                        // Skip duplicate coplanar triangles (e.g., two halves of a quad face)
                        var alreadySeen = false
                        for (sIdx in 0 until seenDirections.size) {
                            val prev = seenDirections[sIdx]
                            if (prev.x * tn.x + prev.y * tn.y + prev.z * tn.z > 0.998f) {
                                alreadySeen = true
                                break
                            }
                        }
                        if (alreadySeen) continue
                        val dot = refN.x * tn.x + refN.y * tn.y + refN.z * tn.z
                        if (dot >= cosThreshold || clampedDeg >= 92f) {
                            seenDirections.add(tn)
                            val w = if (dot >= cosThreshold) 1f else smoothBlend
                            accX += tn.x * w; accY += tn.y * w; accZ += tn.z * w
                        }
                    }
                }
            }
            val len = sqrt(accX * accX + accY * accY + accZ * accZ).coerceAtLeast(1e-6f)
            outNorms[i * 3] = accX / len
            outNorms[i * 3 + 1] = accY / len
            outNorms[i * 3 + 2] = accZ / len
        }
        return mesh.copy(normals = outNorms).bumpVersion()
    }

    /**
     * Symmetrical X-Mirror Modeling operation: duplicates the mesh mirrored across X = 0
     * with inverted triangle winding so normals face outward cleanly.
     */
    fun mirrorMeshX(mesh: MeshData): MeshData {
        val vc = mesh.vertexCount
        if (vc == 0 || mesh.triangleCount == 0) return mesh
        val newVerts = FloatArray(vc * 6)
        val newNorms = FloatArray(vc * 6)
        val newUvs = FloatArray(vc * 4)
        val newCols = FloatArray(vc * 6)
        val newJIdx = IntArray(vc * 8)
        val newJWgt = FloatArray(vc * 8)

        System.arraycopy(mesh.vertices, 0, newVerts, 0, vc * 3)
        if (mesh.normals.size >= vc * 3) {
            System.arraycopy(mesh.normals, 0, newNorms, 0, vc * 3)
        } else {
            for (i in 0 until vc) { newNorms[i * 3 + 1] = 1f }
        }
        if (mesh.uvs.size >= vc * 2) {
            System.arraycopy(mesh.uvs, 0, newUvs, 0, vc * 2)
        }
        if (mesh.colors.size >= vc * 3) System.arraycopy(mesh.colors, 0, newCols, 0, vc * 3) else newCols.fill(1f, 0, vc * 3)
        if (mesh.jointIndices.size >= vc * 4) System.arraycopy(mesh.jointIndices, 0, newJIdx, 0, vc * 4)
        if (mesh.jointWeights.size >= vc * 4) {
            System.arraycopy(mesh.jointWeights, 0, newJWgt, 0, vc * 4)
        } else {
            for (i in 0 until vc) { newJWgt[i * 4] = 1f }
        }

        // Offset slight margin if centered at origin so mirrored half is immediately visible
        for (i in 0 until vc) {
            val dst = vc + i
            newVerts[dst * 3] = -mesh.vertices[i * 3]
            newVerts[dst * 3 + 1] = mesh.vertices[i * 3 + 1]
            newVerts[dst * 3 + 2] = mesh.vertices[i * 3 + 2]
            newNorms[dst * 3] = -newNorms[i * 3]
            newNorms[dst * 3 + 1] = newNorms[i * 3 + 1]
            newNorms[dst * 3 + 2] = newNorms[i * 3 + 2]
            newUvs[dst * 2] = 1f - newUvs[i * 2]
            newUvs[dst * 2 + 1] = newUvs[i * 2 + 1]
            for (c in 0..2) newCols[dst * 3 + c] = mesh.colors.getOrElse(i * 3 + c) { 1f }
            for (b in 0..3) {
                newJIdx[dst * 4 + b] = mesh.jointIndices.getOrElse(i * 4 + b) { 0 }
                newJWgt[dst * 4 + b] = mesh.jointWeights.getOrElse(i * 4 + b) { if (b == 0) 1f else 0f }
            }
        }

        val ic = mesh.indices.size
        val newIndices = IntArray(ic * 2)
        System.arraycopy(mesh.indices, 0, newIndices, 0, ic)
        for (t in 0 until mesh.triangleCount) {
            val base = ic + t * 3
            newIndices[base] = mesh.indices[t * 3] + vc
            newIndices[base + 1] = mesh.indices[t * 3 + 2] + vc
            newIndices[base + 2] = mesh.indices[t * 3 + 1] + vc
        }

        return recomputeNormals(
            MeshData(
                vertices = newVerts,
                normals = newNorms,
                uvs = newUvs,
                indices = newIndices,
                jointIndices = newJIdx,
                jointWeights = newJWgt,
                colors = newCols,
                useVertexColors = mesh.useVertexColors
            )
        )
    }
}
