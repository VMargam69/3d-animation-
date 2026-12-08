package com.example.engine.animation

import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.SceneNode
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 100% offline 1-Click Outfit Fit & Skin Weight Transfer Engine.
 *
 * 1. Applies anti-poke-through outward vertex normal offset (and optional solidified cloth thickness).
 * 2. Transfers bone indices & normalized Top-4 skin weights (sum == 1.0) from a rigged body mesh
 *    to every vertex of the outfit via spatial-hashed nearest-surface-vertex lookup + 2-pass
 *    topology adjacency smoothing so clothing bends cleanly with Dual Quaternion Skinning.
 */
object OutfitWeightTransferEngine {

    private const val MAX_SOLIDIFY_BASE_TRIS = 18_000

    fun fitAndTransferWeights(
        outfit: SceneNode,
        body: SceneNode,
        offset: Float = 0.012f,
        thickness: Float = 0.008f
    ): SceneNode {
        val outfitMesh = outfit.mesh ?: return outfit
        val bodyMesh = body.mesh ?: return outfit
        val bodySkeleton = body.skeleton?.takeIf { it.bones.isNotEmpty() } ?: return outfit

        val safeOffset = offset.coerceIn(0f, 0.15f)
        val safeThickness = thickness.coerceIn(0f, 0.08f)

        // Step 1: Anti-poke-through normal offset + optional shell thickness
        val fittedMesh = applyOffsetAndThickness(outfitMesh, safeOffset, safeThickness)

        // Step 2: Transform outfit & body vertex positions into common world space for accurate matching
        val bodyMat = body.transform.toMatrix()
        val outfitMat = outfit.transform.toMatrix()
        val bodyWorldPos = transformPositions(bodyMesh.vertices, bodyMat)
        val outfitWorldPos = transformPositions(fittedMesh.vertices, outfitMat)

        val boneCount = bodySkeleton.bones.size.coerceAtMost(com.example.engine.model.SkeletonData.MAX_BONES)
        val outVertCount = fittedMesh.vertexCount
        val bodyVertCount = bodyMesh.vertexCount
        if (outVertCount == 0 || bodyVertCount == 0) {
            return outfit.copy(mesh = fittedMesh, skeleton = bodySkeleton, useDualQuaternionSkinning = true)
        }

        // Build spatial grid over body vertices for O(1) amortized nearest-surface lookup
        val cellSize = computeSpatialCellSize(bodyWorldPos, bodyVertCount)
        val invCell = 1f / cellSize
        val grid = HashMap<Long, ArrayList<Int>>(bodyVertCount.coerceAtLeast(16))
        for (bi in 0 until bodyVertCount) {
            val bx = bodyWorldPos[bi * 3]
            val by = bodyWorldPos[bi * 3 + 1]
            val bz = bodyWorldPos[bi * 3 + 2]
            val key = packCell(floor(bx * invCell).toInt(), floor(by * invCell).toInt(), floor(bz * invCell).toInt())
            grid.getOrPut(key) { ArrayList(4) }.add(bi)
        }

        // Dense per-vertex bone weight table for clean k-NN + 2-pass smoothing
        val denseWeights = FloatArray(outVertCount * boneCount)
        val bodyJoints = bodyMesh.jointIndices
        val bodyWeights = bodyMesh.jointWeights

        for (vi in 0 until outVertCount) {
            val ox = outfitWorldPos[vi * 3]
            val oy = outfitWorldPos[vi * 3 + 1]
            val oz = outfitWorldPos[vi * 3 + 2]
            val cx = floor(ox * invCell).toInt()
            val cy = floor(oy * invCell).toInt()
            val cz = floor(oz * invCell).toInt()

            var bestIdx0 = -1; var bestDist0 = Float.POSITIVE_INFINITY
            var bestIdx1 = -1; var bestDist1 = Float.POSITIVE_INFINITY
            var bestIdx2 = -1; var bestDist2 = Float.POSITIVE_INFINITY

            // Expanding ring search in spatial hash; falls back to full scan only if very far
            var foundAny = false
            for (ring in 0..2) {
                for (dx in -ring..ring) {
                    for (dy in -ring..ring) {
                        for (dz in -ring..ring) {
                            if (ring > 0 && kotlin.math.abs(dx) < ring && kotlin.math.abs(dy) < ring && kotlin.math.abs(dz) < ring) {
                                continue
                            }
                            val bucket = grid[packCell(cx + dx, cy + dy, cz + dz)] ?: continue
                            for (bIdx in 0 until bucket.size) {
                                val bi = bucket[bIdx]
                                val ddx = bodyWorldPos[bi * 3] - ox
                                val ddy = bodyWorldPos[bi * 3 + 1] - oy
                                val ddz = bodyWorldPos[bi * 3 + 2] - oz
                                val d2 = ddx * ddx + ddy * ddy + ddz * ddz
                                foundAny = true
                                if (d2 < bestDist0) {
                                    bestIdx2 = bestIdx1; bestDist2 = bestDist1
                                    bestIdx1 = bestIdx0; bestDist1 = bestDist0
                                    bestIdx0 = bi; bestDist0 = d2
                                } else if (d2 < bestDist1) {
                                    bestIdx2 = bestIdx1; bestDist2 = bestDist1
                                    bestIdx1 = bi; bestDist1 = d2
                                } else if (d2 < bestDist2) {
                                    bestIdx2 = bi; bestDist2 = d2
                                }
                            }
                        }
                    }
                }
                if (foundAny && bestIdx0 >= 0) break
            }

            if (bestIdx0 < 0) {
                for (bi in 0 until bodyVertCount) {
                    val ddx = bodyWorldPos[bi * 3] - ox
                    val ddy = bodyWorldPos[bi * 3 + 1] - oy
                    val ddz = bodyWorldPos[bi * 3 + 2] - oz
                    val d2 = ddx * ddx + ddy * ddy + ddz * ddz
                    if (d2 < bestDist0) {
                        bestIdx2 = bestIdx1; bestDist2 = bestDist1
                        bestIdx1 = bestIdx0; bestDist1 = bestDist0
                        bestIdx0 = bi; bestDist0 = d2
                    } else if (d2 < bestDist1) {
                        bestIdx2 = bestIdx1; bestDist2 = bestDist1
                        bestIdx1 = bi; bestDist1 = d2
                    } else if (d2 < bestDist2) {
                        bestIdx2 = bi; bestDist2 = d2
                    }
                }
            }

            val rowOffset = vi * boneCount
            val eps = 1e-5f
            val w0 = if (bestIdx0 >= 0) 1f / (sqrt(bestDist0) + eps) else 0f
            val w1 = if (bestIdx1 >= 0 && bestDist1 < bestDist0 * 4.0f + 0.02f) 1f / (sqrt(bestDist1) + eps) else 0f
            val w2 = if (bestIdx2 >= 0 && bestDist2 < bestDist0 * 4.0f + 0.02f) 1f / (sqrt(bestDist2) + eps) else 0f

            accumulateBodyVertexWeights(bestIdx0, w0, bodyJoints, bodyWeights, boneCount, denseWeights, rowOffset)
            accumulateBodyVertexWeights(bestIdx1, w1, bodyJoints, bodyWeights, boneCount, denseWeights, rowOffset)
            accumulateBodyVertexWeights(bestIdx2, w2, bodyJoints, bodyWeights, boneCount, denseWeights, rowOffset)
        }

        // Step 3: 2-pass topology adjacency weight smoothing for crease-free cloth deformation
        val adjacency = buildVertexAdjacency(outVertCount, fittedMesh.indices)
        var currentWeights = denseWeights
        var nextWeights = FloatArray(outVertCount * boneCount)
        repeat(2) {
            for (vi in 0 until outVertCount) {
                val nbrs = adjacency[vi]
                val rowOff = vi * boneCount
                if (nbrs.isEmpty()) {
                    System.arraycopy(currentWeights, rowOff, nextWeights, rowOff, boneCount)
                } else {
                    val invNbr = 0.35f / nbrs.size.toFloat()
                    for (b in 0 until boneCount) {
                        var v = currentWeights[rowOff + b] * 0.65f
                        for (nIdx in 0 until nbrs.size) {
                            v += currentWeights[nbrs[nIdx] * boneCount + b] * invNbr
                        }
                        nextWeights[rowOff + b] = v
                    }
                }
            }
            val tmp = currentWeights
            currentWeights = nextWeights
            nextWeights = tmp
        }

        // Step 4: Pack normalized Top-4 bone influences (strictly sum == 1.0f per vertex)
        val outJoints = IntArray(outVertCount * 4)
        val outWeights = FloatArray(outVertCount * 4)
        val topIdx = IntArray(4)
        val topVal = FloatArray(4)

        for (vi in 0 until outVertCount) {
            for (k in 0..3) {
                topIdx[k] = 0
                topVal[k] = 0f
            }
            val rowOff = vi * boneCount
            for (b in 0 until boneCount) {
                val w = currentWeights[rowOff + b]
                if (w <= 0f || !w.isFinite()) continue
                // Insert into sorted top-4
                if (w > topVal[3]) {
                    var pos = 3
                    while (pos > 0 && w > topVal[pos - 1]) {
                        topVal[pos] = topVal[pos - 1]
                        topIdx[pos] = topIdx[pos - 1]
                        pos--
                    }
                    topVal[pos] = w
                    topIdx[pos] = b
                }
            }
            val sum = topVal[0] + topVal[1] + topVal[2] + topVal[3]
            val dstOff = vi * 4
            if (sum > 1e-6f) {
                val invSum = 1f / sum
                for (k in 0..3) {
                    outJoints[dstOff + k] = topIdx[k].coerceIn(0, boneCount - 1)
                    outWeights[dstOff + k] = (topVal[k] * invSum).coerceIn(0f, 1f)
                }
                // Fix floating-point rounding drift so sum is strictly 1.0f
                val drift = 1f - (outWeights[dstOff] + outWeights[dstOff + 1] + outWeights[dstOff + 2] + outWeights[dstOff + 3])
                outWeights[dstOff] = (outWeights[dstOff] + drift).coerceIn(0f, 1f)
            } else {
                outJoints[dstOff] = 0
                outWeights[dstOff] = 1f
            }
        }

        val skinnedMesh = fittedMesh.copy(
            jointIndices = outJoints,
            jointWeights = outWeights
        ).bumpVersion()

        return outfit.copy(
            mesh = skinnedMesh,
            skeleton = bodySkeleton,
            useDualQuaternionSkinning = true
        )
    }

    private fun applyOffsetAndThickness(mesh: MeshData, offset: Float, thickness: Float): MeshData {
        val vc = mesh.vertexCount
        if (vc == 0) return mesh

        val outVerts = mesh.vertices.copyOf()
        val normals = mesh.normals
        if (offset > 1e-5f && normals.size >= vc * 3) {
            for (i in 0 until vc) {
                val i3 = i * 3
                val nx = normals[i3]
                val ny = normals[i3 + 1]
                val nz = normals[i3 + 2]
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 1e-5f) {
                    val scale = offset / len
                    outVerts[i3] += nx * scale
                    outVerts[i3 + 1] += ny * scale
                    outVerts[i3 + 2] += nz * scale
                }
            }
        }

        // Optional shell solidification (inner layer with flipped winding + flipped normals)
        if (thickness <= 0.0005f || mesh.triangleCount > MAX_SOLIDIFY_BASE_TRIS || normals.size < vc * 3) {
            return mesh.copy(vertices = outVerts).bumpVersion()
        }

        val totalVerts = vc * 2
        val solidVerts = FloatArray(totalVerts * 3)
        val solidNorms = FloatArray(totalVerts * 3)
        val solidUvs = FloatArray(totalVerts * 2)
        val solidColors = FloatArray(totalVerts * 3) { 1f }

        System.arraycopy(outVerts, 0, solidVerts, 0, vc * 3)
        System.arraycopy(normals, 0, solidNorms, 0, vc * 3)
        if (mesh.uvs.size >= vc * 2) {
            System.arraycopy(mesh.uvs, 0, solidUvs, 0, vc * 2)
            System.arraycopy(mesh.uvs, 0, solidUvs, vc * 2, vc * 2)
        }
        if (mesh.colors.size >= vc * 3) {
            System.arraycopy(mesh.colors, 0, solidColors, 0, vc * 3)
            System.arraycopy(mesh.colors, 0, solidColors, vc * 3, vc * 3)
        }

        for (i in 0 until vc) {
            val i3 = i * 3
            val dst3 = (vc + i) * 3
            val nx = normals[i3]
            val ny = normals[i3 + 1]
            val nz = normals[i3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            val ux = if (len > 1e-5f) nx / len else 0f
            val uy = if (len > 1e-5f) ny / len else 1f
            val uz = if (len > 1e-5f) nz / len else 0f
            solidVerts[dst3] = outVerts[i3] - ux * thickness
            solidVerts[dst3 + 1] = outVerts[i3 + 1] - uy * thickness
            solidVerts[dst3 + 2] = outVerts[i3 + 2] - uz * thickness
            solidNorms[dst3] = -ux
            solidNorms[dst3 + 1] = -uy
            solidNorms[dst3 + 2] = -uz
        }

        val origIdxCount = mesh.indices.size
        val solidIndices = IntArray(origIdxCount * 2)
        System.arraycopy(mesh.indices, 0, solidIndices, 0, origIdxCount)
        var t = 0
        while (t + 2 < origIdxCount) {
            val a = mesh.indices[t] + vc
            val b = mesh.indices[t + 1] + vc
            val c = mesh.indices[t + 2] + vc
            solidIndices[origIdxCount + t] = a
            solidIndices[origIdxCount + t + 1] = c
            solidIndices[origIdxCount + t + 2] = b
            t += 3
        }

        return MeshData(
            vertices = solidVerts,
            normals = solidNorms,
            uvs = solidUvs,
            indices = solidIndices,
            colors = solidColors,
            useVertexColors = mesh.useVertexColors
        )
    }

    private fun transformPositions(verts: FloatArray, mat: FloatArray): FloatArray {
        val vc = verts.size / 3
        val out = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val i3 = i * 3
            val x = verts[i3]
            val y = verts[i3 + 1]
            val z = verts[i3 + 2]
            out[i3] = mat[0] * x + mat[4] * y + mat[8] * z + mat[12]
            out[i3 + 1] = mat[1] * x + mat[5] * y + mat[9] * z + mat[13]
            out[i3 + 2] = mat[2] * x + mat[6] * y + mat[10] * z + mat[14]
        }
        return out
    }

    private fun computeSpatialCellSize(worldPos: FloatArray, vc: Int): Float {
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vc) {
            val x = worldPos[i * 3]; val y = worldPos[i * 3 + 1]; val z = worldPos[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        val span = max(maxX - minX, max(maxY - minY, maxZ - minZ)).coerceAtLeast(0.25f)
        return (span / 12f).coerceIn(0.04f, 0.5f)
    }

    private fun packCell(cx: Int, cy: Int, cz: Int): Long {
        val x = (cx.toLong() and 0x1FFFFFL)
        val y = (cy.toLong() and 0x1FFFFFL) shl 21
        val z = (cz.toLong() and 0x1FFFFFL) shl 42
        return x or y or z
    }

    private fun accumulateBodyVertexWeights(
        bodyVertIdx: Int,
        spatialWeight: Float,
        bodyJoints: IntArray,
        bodyWeights: FloatArray,
        boneCount: Int,
        denseOut: FloatArray,
        rowOffset: Int
    ) {
        if (bodyVertIdx < 0 || spatialWeight <= 0f) return
        val base = bodyVertIdx * 4
        if (base + 3 >= bodyJoints.size || base + 3 >= bodyWeights.size) {
            denseOut[rowOffset] += spatialWeight
            return
        }
        var added = 0f
        for (k in 0..3) {
            val w = bodyWeights[base + k]
            val j = bodyJoints[base + k]
            if (w > 0f && w.isFinite() && j in 0 until boneCount) {
                denseOut[rowOffset + j] += w * spatialWeight
                added += w
            }
        }
        if (added <= 1e-6f) {
            denseOut[rowOffset] += spatialWeight
        }
    }

    private fun buildVertexAdjacency(vertexCount: Int, indices: IntArray): Array<IntArray> {
        val sets = Array(vertexCount) { ArrayList<Int>(6) }
        fun addEdge(a: Int, b: Int) {
            if (a !in 0 until vertexCount || b !in 0 until vertexCount || a == b) return
            val list = sets[a]
            if (!list.contains(b)) list.add(b)
        }
        var t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]
            val b = indices[t + 1]
            val c = indices[t + 2]
            addEdge(a, b); addEdge(b, a)
            addEdge(b, c); addEdge(c, b)
            addEdge(c, a); addEdge(a, c)
            t += 3
        }
        return Array(vertexCount) { i ->
            val src = sets[i]
            IntArray(src.size) { src[it] }
        }
    }
}
