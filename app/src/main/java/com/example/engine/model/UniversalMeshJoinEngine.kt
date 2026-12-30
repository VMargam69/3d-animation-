package com.example.engine.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Universal, style-agnostic multi-part mesh join engine.
 * Flattens hierarchical transforms into world space, preserves per-vertex RGB colors,
 * flips winding on negative-determinant mirrored transforms, optionally grounds the pivot
 * at Y=0 centered in X/Z, and supports seam-preserving spatial vertex welding.
 */
object UniversalMeshJoinEngine {

    private const val MAX_COMBINED_VERTICES = 400_000
    private const val MAX_PARENT_DEPTH = 32
    private const val COLOR_WELD_EPS = 0.02f
    private const val NORMAL_WELD_MIN_DOT = 0.5f

    data class JoinPartsResult(
        val ok: Boolean,
        val joinedNode: SceneNode?,
        val sourceNodeIds: List<String>,
        val partCount: Int,
        val vertexCount: Int,
        val triangleCount: Int,
        val summary: String
    )

    fun resolveAssemblyNodes(
        allNodes: List<SceneNode>,
        parts: List<String> = emptyList(),
        prefix: String? = null,
        exclude: List<String> = emptyList()
    ): List<SceneNode> {
        val wantedParts = parts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val wantedPrefix = prefix?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val excludedTokens = exclude.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (wantedParts.isEmpty() && wantedPrefix == null) return emptyList()

        val seenIds = HashSet<String>()
        val result = ArrayList<SceneNode>()
        for (node in allNodes) {
            if (node.nodeType != NodeType.MESH) continue
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount <= 0 || mesh.triangleCount <= 0) continue
            val lowName = node.name.lowercase()
            val matchesPart = lowName in wantedParts
            val matchesPrefix = wantedPrefix != null && lowName.startsWith(wantedPrefix)
            if (!matchesPart && !matchesPrefix) continue
            if (excludedTokens.any { token -> lowName == token || lowName.startsWith(token) || lowName.contains(token) }) continue
            if (seenIds.add(node.id)) {
                result.add(node)
            }
        }
        return result
    }

    fun computeWorldMatrix(node: SceneNode, nodeById: Map<String, SceneNode>): FloatArray {
        val chain = ArrayList<SceneNode>(4)
        val visited = HashSet<String>()
        var cur: SceneNode? = node
        var depth = 0
        while (cur != null && depth < MAX_PARENT_DEPTH && visited.add(cur.id)) {
            chain.add(cur)
            val pid = cur.parentId
            cur = if (pid != null) nodeById[pid] else null
            depth++
        }
        var world = Math3D.identity()
        for (i in chain.lastIndex downTo 0) {
            val t = chain[i].transform
            val local = Math3D.createTrsMatrix(t.position, t.rotation, t.scale)
            world = Math3D.multiply(world, local)
        }
        return world
    }

    fun joinNodes(
        sourceNodes: List<SceneNode>,
        allNodes: List<SceneNode>,
        targetName: String,
        weldTol: Float = 0f,
        centerPivotGround: Boolean = true,
        bakeCreviceAo: Boolean = true
    ): JoinPartsResult {
        val valid = sourceNodes.filter {
            it.nodeType == NodeType.MESH &&
                it.mesh != null &&
                it.mesh.vertexCount > 0 &&
                it.mesh.triangleCount > 0
        }
        if (valid.isEmpty()) {
            return JoinPartsResult(
                ok = false,
                joinedNode = null,
                sourceNodeIds = emptyList(),
                partCount = 0,
                vertexCount = 0,
                triangleCount = 0,
                summary = "JOIN_PARTS[FAIL][$targetName]: no valid mesh nodes matched"
            )
        }

        val totalVertsEst = valid.sumOf { it.mesh!!.vertexCount.toLong() }
        if (totalVertsEst <= 0L || totalVertsEst > MAX_COMBINED_VERTICES.toLong()) {
            return JoinPartsResult(
                ok = false,
                joinedNode = null,
                sourceNodeIds = emptyList(),
                partCount = 0,
                vertexCount = 0,
                triangleCount = 0,
                summary = "JOIN_PARTS[FAIL][$targetName]: vertex count $totalVertsEst exceeds safety cap ($MAX_COMBINED_VERTICES)"
            )
        }
        val totalTrisEst = valid.sumOf { it.mesh!!.triangleCount }
        val totalVerts = totalVertsEst.toInt()

        val nodeById = allNodes.associateBy { it.id }
        val outVerts = FloatArray(totalVerts * 3)
        val outNorms = FloatArray(totalVerts * 3)
        val outUvs = FloatArray(totalVerts * 2)
        val outCols = FloatArray(totalVerts * 3)
        val outIdx = IntArray(totalTrisEst * 3)
        val rawPartIds = IntArray(totalVerts)
        val rawSkipAo = BooleanArray(totalVerts)

        var vOffset = 0
        var iOffset = 0
        var weightSum = 0.0
        var roughSum = 0.0
        var metalSum = 0.0
        var sssSum = 0.0
        var aoSum = 0.0
        var partIndex = 0

        for (node in valid) {
            val mesh = node.mesh ?: continue
            val isProtectedPart = VertexAoBaker.isAoProtectedPartName(node.name) ||
                node.material.emissionStrength > 0.05f
            val vc = mesh.vertexCount
            val tc = mesh.triangleCount
            val m = computeWorldMatrix(node, nodeById)

            val m00 = m[0]; val m10 = m[1]; val m20 = m[2]
            val m01 = m[4]; val m11 = m[5]; val m21 = m[6]
            val m02 = m[8]; val m12 = m[9]; val m22 = m[10]
            val tx = m[12]; val ty = m[13]; val tz = m[14]

            val det = m00 * (m11 * m22 - m12 * m21) -
                m01 * (m10 * m22 - m12 * m20) +
                m02 * (m10 * m21 - m11 * m20)
            val flipWinding = det < 0f
            val nMat = computeNormalMatrix3x3(m00, m01, m02, m10, m11, m12, m20, m21, m22, det)

            val mat = node.material
            val mr = ((mat.baseColor shr 16) and 0xFFL).toFloat() / 255f
            val mg = ((mat.baseColor shr 8) and 0xFFL).toFloat() / 255f
            val mb = (mat.baseColor and 0xFFL).toFloat() / 255f
            val useSrcCols = mesh.useVertexColors && mesh.colors.size >= vc * 3

            for (i in 0 until vc) {
                val sx = finiteOr(mesh.vertices[i * 3], 0f)
                val sy = finiteOr(mesh.vertices[i * 3 + 1], 0f)
                val sz = finiteOr(mesh.vertices[i * 3 + 2], 0f)
                val dstV = (vOffset + i) * 3
                outVerts[dstV] = finiteOr(m00 * sx + m01 * sy + m02 * sz + tx, 0f)
                outVerts[dstV + 1] = finiteOr(m10 * sx + m11 * sy + m12 * sz + ty, 0f)
                outVerts[dstV + 2] = finiteOr(m20 * sx + m21 * sy + m22 * sz + tz, 0f)

                val snx = if (mesh.normals.size > i * 3 + 2) finiteOr(mesh.normals[i * 3], 0f) else 0f
                val sny = if (mesh.normals.size > i * 3 + 2) finiteOr(mesh.normals[i * 3 + 1], 1f) else 1f
                val snz = if (mesh.normals.size > i * 3 + 2) finiteOr(mesh.normals[i * 3 + 2], 0f) else 0f
                var wx = nMat[0] * snx + nMat[1] * sny + nMat[2] * snz
                var wy = nMat[3] * snx + nMat[4] * sny + nMat[5] * snz
                var wz = nMat[6] * snx + nMat[7] * sny + nMat[8] * snz
                val nLen = sqrt(wx * wx + wy * wy + wz * wz)
                if (nLen > 1e-6f && nLen.isFinite()) {
                    wx /= nLen; wy /= nLen; wz /= nLen
                } else {
                    wx = 0f; wy = 1f; wz = 0f
                }
                outNorms[dstV] = wx
                outNorms[dstV + 1] = wy
                outNorms[dstV + 2] = wz

                val dstUv = (vOffset + i) * 2
                if (mesh.uvs.size > i * 2 + 1) {
                    outUvs[dstUv] = finiteOr(mesh.uvs[i * 2], 0f)
                    outUvs[dstUv + 1] = finiteOr(mesh.uvs[i * 2 + 1], 0f)
                }

                if (useSrcCols) {
                    outCols[dstV] = (finiteOr(mesh.colors[i * 3], 1f) * mr).coerceIn(0f, 1f)
                    outCols[dstV + 1] = (finiteOr(mesh.colors[i * 3 + 1], 1f) * mg).coerceIn(0f, 1f)
                    outCols[dstV + 2] = (finiteOr(mesh.colors[i * 3 + 2], 1f) * mb).coerceIn(0f, 1f)
                } else {
                    outCols[dstV] = mr
                    outCols[dstV + 1] = mg
                    outCols[dstV + 2] = mb
                }
                rawPartIds[vOffset + i] = partIndex
                rawSkipAo[vOffset + i] = isProtectedPart
            }

            for (t in 0 until tc) {
                val base = t * 3
                if (base + 2 >= mesh.indices.size) break
                val a = mesh.indices[base].coerceIn(0, vc - 1) + vOffset
                val b = mesh.indices[base + 1].coerceIn(0, vc - 1) + vOffset
                val c = mesh.indices[base + 2].coerceIn(0, vc - 1) + vOffset
                outIdx[iOffset] = a
                if (flipWinding) {
                    outIdx[iOffset + 1] = c
                    outIdx[iOffset + 2] = b
                } else {
                    outIdx[iOffset + 1] = b
                    outIdx[iOffset + 2] = c
                }
                iOffset += 3
            }

            val w = vc.toDouble()
            weightSum += w
            roughSum += mat.roughness.toDouble() * w
            metalSum += mat.metallic.toDouble() * w
            sssSum += mat.subsurface.toDouble() * w
            aoSum += mat.aoStrength.toDouble() * w
            vOffset += vc
            partIndex++
        }

        val trimmedIdx = if (iOffset == outIdx.size) outIdx else outIdx.copyOf(iOffset)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vOffset) {
            val x = outVerts[i * 3]
            val y = outVerts[i * 3 + 1]
            val z = outVerts[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }

        val joinedTransform = if (centerPivotGround && minX.isFinite() && minY.isFinite() && minZ.isFinite()) {
            val pivot = Vec3((minX + maxX) * 0.5f, minY, (minZ + maxZ) * 0.5f)
            for (i in 0 until vOffset) {
                outVerts[i * 3] -= pivot.x
                outVerts[i * 3 + 1] -= pivot.y
                outVerts[i * 3 + 2] -= pivot.z
            }
            Transform3D(position = pivot, rotation = Vec3.ZERO, scale = Vec3.ONE)
        } else {
            Transform3D()
        }

        val rawMesh = MeshData(
            vertices = outVerts,
            normals = outNorms,
            uvs = outUvs,
            indices = trimmedIdx,
            colors = outCols,
            useVertexColors = true
        )

        val safeWeld = if (weldTol.isFinite() && weldTol > 1e-6f) weldTol.coerceIn(1e-5f, 0.05f) else 0f
        val welded = if (safeWeld > 0f) {
            weldBySpatialHash(rawMesh, safeWeld, rawPartIds, rawSkipAo)
        } else {
            WeldedMeshResult(rawMesh, rawPartIds, rawSkipAo)
        }
        val finalMesh = if (bakeCreviceAo && welded.mesh.vertexCount > 0) {
            VertexAoBaker.bakeMultiPartCreviceAndCavityAo(
                mesh = welded.mesh,
                partIds = welded.partIds,
                strength = 0.28f,
                cavityStrength = 0.24f,
                contactStrength = 0.36f,
                skipMask = welded.skipAo
            )
        } else {
            welded.mesh
        }

        val invW = if (weightSum > 0.0) 1.0 / weightSum else 0.0
        val avgRough = (roughSum * invW).toFloat().let { if (it.isFinite()) it else 0.45f }.coerceIn(0.05f, 0.98f)
        val avgMetal = (metalSum * invW).toFloat().let { if (it.isFinite()) it else 0.0f }.coerceIn(0.0f, 1.0f)
        val avgSss = (sssSum * invW).toFloat().let { if (it.isFinite()) it else 0.0f }.coerceIn(0.0f, 1.0f)
        val avgAo = (aoSum * invW).toFloat().let { if (it.isFinite()) it else 0.35f }.coerceIn(0.0f, 1.0f)

        val cleanName = targetName.trim().ifEmpty { "Joined_Mesh" }
        val joinedNode = SceneNode(
            name = cleanName,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = joinedTransform,
            mesh = finalMesh,
            material = MaterialData(
                name = "${cleanName}_Mat",
                baseColor = 0xFFFFFFFFL,
                roughness = avgRough,
                metallic = avgMetal,
                subsurface = avgSss,
                aoStrength = avgAo
            )
        )
        val summary = "JOIN_PARTS[OK][$cleanName]: parts=${valid.size} verts=${finalMesh.vertexCount} tris=${finalMesh.triangleCount} weld=$safeWeld"
        return JoinPartsResult(
            ok = true,
            joinedNode = joinedNode,
            sourceNodeIds = valid.map { it.id },
            partCount = valid.size,
            vertexCount = finalMesh.vertexCount,
            triangleCount = finalMesh.triangleCount,
            summary = summary
        )
    }

    private class WeldedMeshResult(
        val mesh: MeshData,
        val partIds: IntArray,
        val skipAo: BooleanArray
    )

    private fun weldBySpatialHash(
        mesh: MeshData,
        tol: Float,
        partIds: IntArray,
        skipAo: BooleanArray
    ): WeldedMeshResult {
        val vc = mesh.vertexCount
        val invTol = 1.0f / tol
        val tolSq = tol * tol
        val buckets = HashMap<Long, MutableList<Int>>(vc)
        val remap = IntArray(vc)

        val newVerts = ArrayList<Float>(vc * 3)
        val newNorms = ArrayList<Float>(vc * 3)
        val newUvs = ArrayList<Float>(vc * 2)
        val newCols = ArrayList<Float>(vc * 3)
        val newPartIds = ArrayList<Int>(vc)
        val newSkipAo = ArrayList<Boolean>(vc)
        var newCount = 0

        for (i in 0 until vc) {
            val x = mesh.vertices[i * 3]
            val y = mesh.vertices[i * 3 + 1]
            val z = mesh.vertices[i * 3 + 2]
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]
            val r = mesh.colors[i * 3]
            val g = mesh.colors[i * 3 + 1]
            val b = mesh.colors[i * 3 + 2]

            val gx = floor(x * invTol).toInt()
            val gy = floor(y * invTol).toInt()
            val gz = floor(z * invTol).toInt()

            var found = -1
            outer@ for (dx in -1..1) {
                for (dy in -1..1) {
                    for (dz in -1..1) {
                        val list = buckets[cellKey(gx + dx, gy + dy, gz + dz)] ?: continue
                        for (cand in list) {
                            val cdx = newVerts[cand * 3] - x
                            val cdy = newVerts[cand * 3 + 1] - y
                            val cdz = newVerts[cand * 3 + 2] - z
                            if (cdx * cdx + cdy * cdy + cdz * cdz > tolSq) continue
                            if (abs(newCols[cand * 3] - r) > COLOR_WELD_EPS ||
                                abs(newCols[cand * 3 + 1] - g) > COLOR_WELD_EPS ||
                                abs(newCols[cand * 3 + 2] - b) > COLOR_WELD_EPS
                            ) continue
                            val ndot = newNorms[cand * 3] * nx + newNorms[cand * 3 + 1] * ny + newNorms[cand * 3 + 2] * nz
                            if (ndot < NORMAL_WELD_MIN_DOT) continue
                            found = cand
                            break@outer
                        }
                    }
                }
            }

            if (found >= 0) {
                remap[i] = found
                if (i < skipAo.size && skipAo[i]) {
                    newSkipAo[found] = true
                }
            } else {
                remap[i] = newCount
                newVerts.add(x); newVerts.add(y); newVerts.add(z)
                newNorms.add(nx); newNorms.add(ny); newNorms.add(nz)
                newUvs.add(mesh.uvs[i * 2]); newUvs.add(mesh.uvs[i * 2 + 1])
                newCols.add(r); newCols.add(g); newCols.add(b)
                newPartIds.add(if (i < partIds.size) partIds[i] else 0)
                newSkipAo.add(i < skipAo.size && skipAo[i])
                val key = cellKey(gx, gy, gz)
                buckets.getOrPut(key) { ArrayList(2) }.add(newCount)
                newCount++
            }
        }

        val outIndices = ArrayList<Int>(mesh.indices.size)
        for (t in 0 until mesh.triangleCount) {
            val a = remap[mesh.indices[t * 3]]
            val b = remap[mesh.indices[t * 3 + 1]]
            val c = remap[mesh.indices[t * 3 + 2]]
            if (a == b || b == c || c == a) continue
            outIndices.add(a); outIndices.add(b); outIndices.add(c)
        }

        return WeldedMeshResult(
            mesh = MeshData(
                vertices = newVerts.toFloatArray(),
                normals = newNorms.toFloatArray(),
                uvs = newUvs.toFloatArray(),
                indices = outIndices.toIntArray(),
                colors = newCols.toFloatArray(),
                useVertexColors = true
            ),
            partIds = newPartIds.toIntArray(),
            skipAo = newSkipAo.toBooleanArray()
        )
    }

    private fun cellKey(gx: Int, gy: Int, gz: Int): Long {
        val kx = (gx.toLong() + 1_048_576L) and 0x1FFFFFL
        val ky = (gy.toLong() + 1_048_576L) and 0x1FFFFFL
        val kz = (gz.toLong() + 1_048_576L) and 0x1FFFFFL
        return (kx shl 42) or (ky shl 21) or kz
    }

    private fun computeNormalMatrix3x3(
        m00: Float, m01: Float, m02: Float,
        m10: Float, m11: Float, m12: Float,
        m20: Float, m21: Float, m22: Float,
        det: Float
    ): FloatArray {
        if (!det.isFinite() || abs(det) < 1e-8f) {
            return floatArrayOf(m00, m01, m02, m10, m11, m12, m20, m21, m22)
        }
        val invDet = 1f / det
        // Cofactor matrix divided by det IS the inverse-transpose of the upper 3x3 matrix.
        return floatArrayOf(
            (m11 * m22 - m12 * m21) * invDet,
            -(m10 * m22 - m12 * m20) * invDet,
            (m10 * m21 - m11 * m20) * invDet,
            -(m01 * m22 - m02 * m21) * invDet,
            (m00 * m22 - m02 * m20) * invDet,
            -(m00 * m21 - m01 * m20) * invDet,
            (m01 * m12 - m02 * m11) * invDet,
            -(m00 * m12 - m02 * m10) * invDet,
            (m00 * m11 - m01 * m10) * invDet
        )
    }

    private fun finiteOr(v: Float, fallback: Float): Float = if (v.isFinite()) max(-1e6f, minOf(1e6f, v)) else fallback
}
