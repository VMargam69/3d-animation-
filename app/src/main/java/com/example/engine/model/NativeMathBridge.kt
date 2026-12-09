package com.example.engine.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Native C++17 NDK math accelerator (`libdraftrig_native.so`) with automatic,
 * zero-allocation pure-Kotlin fallback for JVM unit tests and non-native environments.
 *
 * Includes:
 * - Linear Blend Skinning (LBS) & Dual Quaternion Skinning (DQS)
 * - Geodesic Voxel Binding (GVB) + 4-pass Laplacian weight smoothing
 * - Batch 4x4 matrix multiplication
 */
object NativeMathBridge {

    val isNativeLoaded: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeSkinAndTransformVertices(
        vertices: FloatArray,
        jointIndices: IntArray?,
        jointWeights: FloatArray?,
        skinPalette: FloatArray?,
        modelMatrix: FloatArray,
        vertexCount: Int,
        maxBones: Int,
        outWorldVerts: FloatArray
    )

    @JvmStatic
    private external fun nativeSkinAndTransformVerticesDqs(
        vertices: FloatArray,
        jointIndices: IntArray?,
        jointWeights: FloatArray?,
        skinPalette: FloatArray?,
        modelMatrix: FloatArray,
        vertexCount: Int,
        maxBones: Int,
        outWorldVerts: FloatArray
    )

    @JvmStatic
    private external fun nativeBatchMultiplyMat4(
        lhsBatch: FloatArray,
        rhsBatch: FloatArray,
        count: Int,
        outBatch: FloatArray
    )

    @JvmStatic
    private external fun nativeComputeGeodesicVoxelWeights(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int,
        outJointIndices: IntArray,
        outJointWeights: FloatArray
    )

    @JvmStatic
    private external fun nativeApplyRigQualityGate(
        meshBounds: FloatArray,
        jointHeads: FloatArray,
        jointTails: FloatArray,
        symmetryPairs: IntArray,
        footIndices: IntArray
    )

    @JvmStatic
    private external fun nativeComputeSmartSkinWeights(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int,
        splitParts: Boolean,
        eyeBoneIndices: IntArray,
        smoothPasses: Int,
        outJointIndices: IntArray,
        outJointWeights: FloatArray
    )

    @JvmStatic
    private external fun nativeSmoothSkinWeights(
        indices: IntArray,
        vertexCount: Int,
        boneCount: Int,
        smoothPasses: Int,
        lockedEyeBones: IntArray,
        inOutJointIndices: IntArray,
        inOutJointWeights: FloatArray
    )

    /**
     * Converts a column-major 4x4 bone skinning matrix [m] (starting at [mOffset]) into a
     * unit Dual Quaternion `(qReal, qDual)` written into `outQr[qOffset..qOffset+3]` and
     * `outQd[qOffset..qOffset+3]` in `(x, y, z, w)` order.
     */
    fun mat4ToDualQuat(
        m: FloatArray,
        mOffset: Int,
        outQr: FloatArray,
        outQd: FloatArray,
        qOffset: Int
    ) {
        var c0x = m[mOffset];     var c0y = m[mOffset + 1]; var c0z = m[mOffset + 2]
        var c1x = m[mOffset + 4]; var c1y = m[mOffset + 5]; var c1z = m[mOffset + 6]
        var c2x = m[mOffset + 8]; var c2y = m[mOffset + 9]; var c2z = m[mOffset + 10]

        val l0 = sqrt(c0x * c0x + c0y * c0y + c0z * c0z)
        val l1 = sqrt(c1x * c1x + c1y * c1y + c1z * c1z)
        val l2 = sqrt(c2x * c2x + c2y * c2y + c2z * c2z)
        if (l0 > 1e-6f) { val inv = 1f / l0; c0x *= inv; c0y *= inv; c0z *= inv }
        if (l1 > 1e-6f) { val inv = 1f / l1; c1x *= inv; c1y *= inv; c1z *= inv }
        if (l2 > 1e-6f) { val inv = 1f / l2; c2x *= inv; c2y *= inv; c2z *= inv }

        var rx: Float
        var ry: Float
        var rz: Float
        var rw: Float
        val trace = c0x + c1y + c2z
        if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            rw = 0.25f * s
            rx = (c1z - c2y) / s
            ry = (c2x - c0z) / s
            rz = (c0y - c1x) / s
        } else if (c0x > c1y && c0x > c2z) {
            val s = sqrt(1f + c0x - c1y - c2z) * 2f
            rw = (c1z - c2y) / s
            rx = 0.25f * s
            ry = (c1x + c0y) / s
            rz = (c2x + c0z) / s
        } else if (c1y > c2z) {
            val s = sqrt(1f + c1y - c0x - c2z) * 2f
            rw = (c2x - c0z) / s
            rx = (c1x + c0y) / s
            ry = 0.25f * s
            rz = (c2y + c1z) / s
        } else {
            val s = sqrt(1f + c2z - c0x - c1y) * 2f
            rw = (c0y - c1x) / s
            rx = (c2x + c0z) / s
            ry = (c2y + c1z) / s
            rz = 0.25f * s
        }

        val qLen = sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
        if (qLen > 1e-6f && qLen.isFinite()) {
            val inv = 1f / qLen
            rx *= inv; ry *= inv; rz *= inv; rw *= inv
        } else {
            rx = 0f; ry = 0f; rz = 0f; rw = 1f
        }

        val tx = m[mOffset + 12]
        val ty = m[mOffset + 13]
        val tz = m[mOffset + 14]
        val dx = 0.5f * ( tx * rw + ty * rz - tz * ry)
        val dy = 0.5f * (-tx * rz + ty * rw + tz * rx)
        val dz = 0.5f * ( tx * ry - ty * rx + tz * rw)
        val dw = 0.5f * (-tx * rx - ty * ry - tz * rz)

        outQr[qOffset] = rx; outQr[qOffset + 1] = ry; outQr[qOffset + 2] = rz; outQr[qOffset + 3] = rw
        outQd[qOffset] = dx; outQd[qOffset + 1] = dy; outQd[qOffset + 2] = dz; outQd[qOffset + 3] = dw
    }

    /**
     * Packs a 32-bone 4x4 matrix skinning palette into a GPU Dual Quaternion palette of identical
     * `MAX_BONES * 16` layout: column 0 (`[0..3]`) stores `qReal (x,y,z,w)` and column 1 (`[4..7]`)
     * stores `qDual (x,y,z,w)`. Consumed directly by `uBoneMatrices[32]` when `uUseSkinning == 2`
     * with ZERO extra uniform vectors.
     */
    fun packDualQuatPalette(
        skinMatrixPalette: FloatArray,
        maxBones: Int = SkeletonData.MAX_BONES
    ): FloatArray {
        val count = min(maxBones, skinMatrixPalette.size / 16).coerceAtLeast(0)
        val out = FloatArray(maxBones * 16)
        val tmpR = FloatArray(4)
        val tmpD = FloatArray(4)
        for (b in 0 until maxBones) {
            val off = b * 16
            if (b < count) {
                mat4ToDualQuat(skinMatrixPalette, off, tmpR, tmpD, 0)
                out[off] = tmpR[0]; out[off + 1] = tmpR[1]; out[off + 2] = tmpR[2]; out[off + 3] = tmpR[3]
                out[off + 4] = tmpD[0]; out[off + 5] = tmpD[1]; out[off + 6] = tmpD[2]; out[off + 7] = tmpD[3]
            } else {
                // Identity dual quaternion: qReal = (0,0,0,1), qDual = (0,0,0,0)
                out[off + 3] = 1f
            }
        }
        return out
    }

    /**
     * Computes 4-bone skinning (Dual Quaternion Skinning when [useDualQuaternion] is `true`,
     * or Linear Blend Skinning when `false`) and transforms each vertex by [modelMatrix]
     * directly into [outWorldVerts] (`vertexCount * 3` floats).
     */
    fun skinAndTransformVertices(
        vertices: FloatArray,
        jointIndices: IntArray?,
        jointWeights: FloatArray?,
        skinPalette: FloatArray?,
        modelMatrix: FloatArray,
        vertexCount: Int,
        maxBones: Int = SkeletonData.MAX_BONES,
        outWorldVerts: FloatArray,
        useDualQuaternion: Boolean = false
    ) {
        if (vertexCount <= 0 || modelMatrix.size < 16) return
        val safeCount = minOf(vertexCount, vertices.size / 3, outWorldVerts.size / 3)
        if (safeCount <= 0) return

        if (isNativeLoaded) {
            if (useDualQuaternion) {
                nativeSkinAndTransformVerticesDqs(
                    vertices = vertices,
                    jointIndices = jointIndices,
                    jointWeights = jointWeights,
                    skinPalette = skinPalette,
                    modelMatrix = modelMatrix,
                    vertexCount = safeCount,
                    maxBones = maxBones,
                    outWorldVerts = outWorldVerts
                )
            } else {
                nativeSkinAndTransformVertices(
                    vertices = vertices,
                    jointIndices = jointIndices,
                    jointWeights = jointWeights,
                    skinPalette = skinPalette,
                    modelMatrix = modelMatrix,
                    vertexCount = safeCount,
                    maxBones = maxBones,
                    outWorldVerts = outWorldVerts
                )
            }
            return
        }

        if (useDualQuaternion) {
            skinAndTransformVerticesDqsKotlin(
                vertices = vertices,
                jointIndices = jointIndices,
                jointWeights = jointWeights,
                skinPalette = skinPalette,
                modelMatrix = modelMatrix,
                vertexCount = safeCount,
                maxBones = maxBones,
                outWorldVerts = outWorldVerts
            )
        } else {
            skinAndTransformVerticesKotlin(
                vertices = vertices,
                jointIndices = jointIndices,
                jointWeights = jointWeights,
                skinPalette = skinPalette,
                modelMatrix = modelMatrix,
                vertexCount = safeCount,
                maxBones = maxBones,
                outWorldVerts = outWorldVerts
            )
        }
    }

    internal fun skinAndTransformVerticesDqsKotlin(
        vertices: FloatArray,
        jointIndices: IntArray?,
        jointWeights: FloatArray?,
        skinPalette: FloatArray?,
        modelMatrix: FloatArray,
        vertexCount: Int,
        maxBones: Int = SkeletonData.MAX_BONES,
        outWorldVerts: FloatArray
    ) {
        if (vertexCount <= 0 || modelMatrix.size < 16) return
        val safeCount = minOf(vertexCount, vertices.size / 3, outWorldVerts.size / 3)
        if (safeCount <= 0) return

        val paletteBones = if (skinPalette != null) skinPalette.size / 16 else 0
        val boneLimit = minOf(maxBones, SkeletonData.MAX_BONES, paletteBones)
        val m0 = modelMatrix[0]; val m1 = modelMatrix[1]; val m2 = modelMatrix[2]; val m3 = modelMatrix[3]
        val m4 = modelMatrix[4]; val m5 = modelMatrix[5]; val m6 = modelMatrix[6]; val m7 = modelMatrix[7]
        val m8 = modelMatrix[8]; val m9 = modelMatrix[9]; val m10 = modelMatrix[10]; val m11 = modelMatrix[11]
        val m12 = modelMatrix[12]; val m13 = modelMatrix[13]; val m14 = modelMatrix[14]; val m15 = modelMatrix[15]

        if (skinPalette == null || jointIndices == null || jointWeights == null ||
            boneLimit <= 0 || jointIndices.size < safeCount * 4 || jointWeights.size < safeCount * 4
        ) {
            skinAndTransformVerticesKotlin(
                vertices, null, null, null, modelMatrix, safeCount, maxBones, outWorldVerts
            )
            return
        }

        val dqR = FloatArray(boneLimit * 4)
        val dqD = FloatArray(boneLimit * 4)
        for (b in 0 until boneLimit) {
            mat4ToDualQuat(skinPalette, b * 16, dqR, dqD, b * 4)
        }

        val maxBoneIdx = boneLimit - 1
        val jIdx = jointIndices
        val jWgt = jointWeights

        for (i in 0 until safeCount) {
            val v3 = i * 3
            val vx = vertices[v3]
            val vy = vertices[v3 + 1]
            val vz = vertices[v3 + 2]

            val jBase = i * 4
            var brx = 0f; var bry = 0f; var brz = 0f; var brw = 0f
            var bdx = 0f; var bdy = 0f; var bdz = 0f; var bdw = 0f
            var refX = 0f; var refY = 0f; var refZ = 0f; var refW = 1f
            var hasRef = false

            for (k in 0 until 4) {
                val w = jWgt[jBase + k]
                if (w > 0.0001f) {
                    var bIdx = jIdx[jBase + k]
                    if (bIdx < 0) bIdx = 0 else if (bIdx > maxBoneIdx) bIdx = maxBoneIdx
                    val q4 = bIdx * 4
                    var qrx = dqR[q4]; var qry = dqR[q4 + 1]; var qrz = dqR[q4 + 2]; var qrw = dqR[q4 + 3]
                    var qdx = dqD[q4]; var qdy = dqD[q4 + 1]; var qdz = dqD[q4 + 2]; var qdw = dqD[q4 + 3]

                    if (!hasRef) {
                        refX = qrx; refY = qry; refZ = qrz; refW = qrw
                        hasRef = true
                    } else {
                        val dot = refX * qrx + refY * qry + refZ * qrz + refW * qrw
                        if (dot < 0f) {
                            qrx = -qrx; qry = -qry; qrz = -qrz; qrw = -qrw
                            qdx = -qdx; qdy = -qdy; qdz = -qdz; qdw = -qdw
                        }
                    }
                    brx += qrx * w; bry += qry * w; brz += qrz * w; brw += qrw * w
                    bdx += qdx * w; bdy += qdy * w; bdz += qdz * w; bdw += qdw * w
                }
            }

            var lx = vx; var ly = vy; var lz = vz
            val rLen = sqrt(brx * brx + bry * bry + brz * brz + brw * brw)
            if (hasRef && rLen > 1e-6f && rLen.isFinite()) {
                val invLen = 1f / rLen
                val rx = brx * invLen; val ry = bry * invLen; val rz = brz * invLen; val rw = brw * invLen
                val dx = bdx * invLen; val dy = bdy * invLen; val dz = bdz * invLen; val dw = bdw * invLen

                val tx = ry * vz - rz * vy + rw * vx
                val ty = rz * vx - rx * vz + rw * vy
                val tz = rx * vy - ry * vx + rw * vz
                val rotX = vx + 2f * (ry * tz - rz * ty)
                val rotY = vy + 2f * (rz * tx - rx * tz)
                val rotZ = vz + 2f * (rx * ty - ry * tx)

                val trX = 2f * (rw * dx - dw * rx + (ry * dz - rz * dy))
                val trY = 2f * (rw * dy - dw * ry + (rz * dx - rx * dz))
                val trZ = 2f * (rw * dz - dw * rz + (rx * dy - ry * dx))

                lx = rotX + trX
                ly = rotY + trY
                lz = rotZ + trZ
            }

            val wx = m0 * lx + m4 * ly + m8 * lz + m12
            val wy = m1 * lx + m5 * ly + m9 * lz + m13
            val wz = m2 * lx + m6 * ly + m10 * lz + m14
            val ww = m3 * lx + m7 * ly + m11 * lz + m15
            if (abs(ww) > 1e-6f && ww != 1f) {
                val invWw = 1f / ww
                outWorldVerts[v3] = wx * invWw
                outWorldVerts[v3 + 1] = wy * invWw
                outWorldVerts[v3 + 2] = wz * invWw
            } else {
                outWorldVerts[v3] = wx
                outWorldVerts[v3 + 1] = wy
                outWorldVerts[v3 + 2] = wz
            }
        }
    }

    internal fun skinAndTransformVerticesKotlin(
        vertices: FloatArray,
        jointIndices: IntArray?,
        jointWeights: FloatArray?,
        skinPalette: FloatArray?,
        modelMatrix: FloatArray,
        vertexCount: Int,
        maxBones: Int = SkeletonData.MAX_BONES,
        outWorldVerts: FloatArray
    ) {
        if (vertexCount <= 0 || modelMatrix.size < 16) return
        val safeCount = minOf(vertexCount, vertices.size / 3, outWorldVerts.size / 3)
        if (safeCount <= 0) return

        val paletteBones = if (skinPalette != null) skinPalette.size / 16 else 0
        val boneLimit = minOf(maxBones, paletteBones)
        val useSkinning = skinPalette != null &&
            jointIndices != null &&
            jointWeights != null &&
            boneLimit > 0 &&
            jointIndices.size >= safeCount * 4 &&
            jointWeights.size >= safeCount * 4

        val m0 = modelMatrix[0]; val m1 = modelMatrix[1]; val m2 = modelMatrix[2]; val m3 = modelMatrix[3]
        val m4 = modelMatrix[4]; val m5 = modelMatrix[5]; val m6 = modelMatrix[6]; val m7 = modelMatrix[7]
        val m8 = modelMatrix[8]; val m9 = modelMatrix[9]; val m10 = modelMatrix[10]; val m11 = modelMatrix[11]
        val m12 = modelMatrix[12]; val m13 = modelMatrix[13]; val m14 = modelMatrix[14]; val m15 = modelMatrix[15]

        if (useSkinning) {
            val maxBoneIdx = boneLimit - 1
            val jIdx = jointIndices
            val jWgt = jointWeights
            val pal = skinPalette

            for (i in 0 until safeCount) {
                val v3 = i * 3
                val rx = vertices[v3]
                val ry = vertices[v3 + 1]
                val rz = vertices[v3 + 2]

                val jBase = i * 4
                var sx = 0f
                var sy = 0f
                var sz = 0f
                var wSum = 0f

                for (k in 0 until 4) {
                    val w = jWgt[jBase + k]
                    if (w > 0.0001f) {
                        var bIdx = jIdx[jBase + k]
                        if (bIdx < 0) bIdx = 0 else if (bIdx > maxBoneIdx) bIdx = maxBoneIdx
                        val bOff = bIdx * 16

                        val bx = pal[bOff] * rx + pal[bOff + 4] * ry + pal[bOff + 8] * rz + pal[bOff + 12]
                        val by = pal[bOff + 1] * rx + pal[bOff + 5] * ry + pal[bOff + 9] * rz + pal[bOff + 13]
                        val bz = pal[bOff + 2] * rx + pal[bOff + 6] * ry + pal[bOff + 10] * rz + pal[bOff + 14]
                        val bw = pal[bOff + 3] * rx + pal[bOff + 7] * ry + pal[bOff + 11] * rz + pal[bOff + 15]
                        if (abs(bw) > 1e-6f && bw != 1f) {
                            val invBw = 1f / bw
                            sx += bx * invBw * w
                            sy += by * invBw * w
                            sz += bz * invBw * w
                        } else {
                            sx += bx * w
                            sy += by * w
                            sz += bz * w
                        }
                        wSum += w
                    }
                }

                val lx: Float
                val ly: Float
                val lz: Float
                if (wSum > 0.0001f) {
                    val invW = 1f / wSum
                    lx = sx * invW
                    ly = sy * invW
                    lz = sz * invW
                } else {
                    lx = rx
                    ly = ry
                    lz = rz
                }

                val wx = m0 * lx + m4 * ly + m8 * lz + m12
                val wy = m1 * lx + m5 * ly + m9 * lz + m13
                val wz = m2 * lx + m6 * ly + m10 * lz + m14
                val ww = m3 * lx + m7 * ly + m11 * lz + m15
                if (abs(ww) > 1e-6f && ww != 1f) {
                    val invWw = 1f / ww
                    outWorldVerts[v3] = wx * invWw
                    outWorldVerts[v3 + 1] = wy * invWw
                    outWorldVerts[v3 + 2] = wz * invWw
                } else {
                    outWorldVerts[v3] = wx
                    outWorldVerts[v3 + 1] = wy
                    outWorldVerts[v3 + 2] = wz
                }
            }
        } else {
            for (i in 0 until safeCount) {
                val v3 = i * 3
                val rx = vertices[v3]
                val ry = vertices[v3 + 1]
                val rz = vertices[v3 + 2]
                val wx = m0 * rx + m4 * ry + m8 * rz + m12
                val wy = m1 * rx + m5 * ry + m9 * rz + m13
                val wz = m2 * rx + m6 * ry + m10 * rz + m14
                val ww = m3 * rx + m7 * ry + m11 * rz + m15
                if (abs(ww) > 1e-6f && ww != 1f) {
                    val invWw = 1f / ww
                    outWorldVerts[v3] = wx * invWw
                    outWorldVerts[v3 + 1] = wy * invWw
                    outWorldVerts[v3 + 2] = wz * invWw
                } else {
                    outWorldVerts[v3] = wx
                    outWorldVerts[v3 + 1] = wy
                    outWorldVerts[v3 + 2] = wz
                }
            }
        }
    }

    /**
     * Computes Geodesic Voxel Binding (GVB) + 4-pass mesh-topology Laplacian smoothed Top-4 bone
     * weights (using native C++17 NDK on Android and an identical pure-Kotlin fallback on JVM).
     */
    fun computeGeodesicVoxelWeights(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int = 48
    ): Pair<IntArray, FloatArray> {
        val vCount = vertices.size / 3
        val bCount = min(min(boneHeads.size / 3, boneTails.size / 3), SkeletonData.MAX_BONES)
        val outIdx = IntArray(vCount * 4)
        val outWgt = FloatArray(vCount * 4) { idx -> if (idx % 4 == 0) 1f else 0f }
        if (vCount <= 0 || bCount <= 0) return outIdx to outWgt

        val clampedRes = voxelRes.coerceIn(16, 64)
        if (isNativeLoaded) {
            nativeComputeGeodesicVoxelWeights(
                vertices = vertices,
                indices = indices,
                boneHeads = boneHeads,
                boneTails = boneTails,
                voxelRes = clampedRes,
                outJointIndices = outIdx,
                outJointWeights = outWgt
            )
            return outIdx to outWgt
        }

        computeGeodesicVoxelWeightsKotlin(
            vertices = vertices,
            indices = indices,
            boneHeads = boneHeads,
            boneTails = boneTails,
            voxelRes = clampedRes,
            outJointIndices = outIdx,
            outJointWeights = outWgt
        )
        return outIdx to outWgt
    }

    internal fun computeGeodesicVoxelWeightsKotlin(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int = 48,
        outJointIndices: IntArray,
        outJointWeights: FloatArray
    ) {
        val vCount = minOf(vertices.size / 3, outJointIndices.size / 4, outJointWeights.size / 4)
        val bCount = minOf(boneHeads.size / 3, boneTails.size / 3, SkeletonData.MAX_BONES)
        if (vCount <= 0 || bCount <= 0) return

        val res = voxelRes.coerceIn(16, 64)
        val res2 = res * res
        val totalVoxels = res * res * res

        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val x = vertices[i * 3]; val y = vertices[i * 3 + 1]; val z = vertices[i * 3 + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        if (minX > maxX) { minX = -0.5f; minY = -0.5f; minZ = -0.5f; maxX = 0.5f; maxY = 0.5f; maxZ = 0.5f }

        val maxExtent = maxOf(maxX - minX, maxY - minY, maxZ - minZ, 0.05f)
        val voxelSize = maxExtent / (res - 4).toFloat()
        val invVoxel = 1f / voxelSize
        val cx0 = (minX + maxX) * 0.5f - res * 0.5f * voxelSize
        val cy0 = (minY + maxY) * 0.5f - res * 0.5f * voxelSize
        val cz0 = (minZ + maxZ) * 0.5f - res * 0.5f * voxelSize

        fun toGrid(v: Float, o: Float): Int = floor((v - o) * invVoxel).toInt().coerceIn(1, res - 2)
        fun vIdx(x: Int, y: Int, z: Int): Int = z * res2 + y * res + x

        val surface = BooleanArray(totalVoxels)
        for (i in 0 until vCount) {
            val x = vertices[i * 3]; val y = vertices[i * 3 + 1]; val z = vertices[i * 3 + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            surface[vIdx(toGrid(x, cx0), toGrid(y, cy0), toGrid(z, cz0))] = true
        }

        val triCount = indices.size / 3
        val hitDistSq = (0.866f * voxelSize) * (0.866f * voxelSize)
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
            val ax = vertices[i0 * 3]; val ay = vertices[i0 * 3 + 1]; val az = vertices[i0 * 3 + 2]
            val bx = vertices[i1 * 3]; val by = vertices[i1 * 3 + 1]; val bz = vertices[i1 * 3 + 2]
            val cx = vertices[i2 * 3]; val cy = vertices[i2 * 3 + 1]; val cz = vertices[i2 * 3 + 2]

            val gx0 = toGrid(minOf(ax, bx, cx), cx0); val gx1 = toGrid(maxOf(ax, bx, cx), cx0)
            val gy0 = toGrid(minOf(ay, by, cy), cy0); val gy1 = toGrid(maxOf(ay, by, cy), cy0)
            val gz0 = toGrid(minOf(az, bz, cz), cz0); val gz1 = toGrid(maxOf(az, bz, cz), cz0)

            for (gz in gz0..gz1) {
                val pz = cz0 + (gz + 0.5f) * voxelSize
                for (gy in gy0..gy1) {
                    val py = cy0 + (gy + 0.5f) * voxelSize
                    for (gx in gx0..gx1) {
                        val id = vIdx(gx, gy, gz)
                        if (surface[id]) continue
                        val px = cx0 + (gx + 0.5f) * voxelSize
                        if (pointToTriangleDistSq(px, py, pz, ax, ay, az, bx, by, bz, cx, cy, cz) <= hitDistSq) {
                            surface[id] = true
                        }
                    }
                }
            }
        }

        // Exterior flood-fill from grid borders
        val exterior = BooleanArray(totalVoxels)
        val queue = IntArray(totalVoxels)
        var qHead = 0
        var qTail = 0
        fun seedBorder(x: Int, y: Int, z: Int) {
            val id = vIdx(x, y, z)
            if (!surface[id] && !exterior[id]) {
                exterior[id] = true
                queue[qTail++] = id
            }
        }
        for (a in 0 until res) {
            for (b in 0 until res) {
                seedBorder(0, a, b); seedBorder(res - 1, a, b)
                seedBorder(a, 0, b); seedBorder(a, res - 1, b)
                seedBorder(a, b, 0); seedBorder(a, b, res - 1)
            }
        }
        val d6x = intArrayOf(1, -1, 0, 0, 0, 0)
        val d6y = intArrayOf(0, 0, 1, -1, 0, 0)
        val d6z = intArrayOf(0, 0, 0, 0, 1, -1)
        while (qHead < qTail) {
            val cur = queue[qHead++]
            val gz = cur / res2
            val rem = cur - gz * res2
            val gy = rem / res
            val gx = rem - gy * res
            for (d in 0 until 6) {
                val nx = gx + d6x[d]; val ny = gy + d6y[d]; val nz = gz + d6z[d]
                if (nx !in 0 until res || ny !in 0 until res || nz !in 0 until res) continue
                val nid = vIdx(nx, ny, nz)
                if (!surface[nid] && !exterior[nid]) {
                    exterior[nid] = true
                    queue[qTail++] = nid
                }
            }
        }

        val occupied = BooleanArray(totalVoxels) { i -> !exterior[i] || surface[i] }

        val vertVoxel = IntArray(vCount) { -1 }
        for (i in 0 until vCount) {
            val x = vertices[i * 3]; val y = vertices[i * 3 + 1]; val z = vertices[i * 3 + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            val gx = toGrid(x, cx0); val gy = toGrid(y, cy0); val gz = toGrid(z, cz0)
            val id = vIdx(gx, gy, gz)
            if (occupied[id]) {
                vertVoxel[i] = id
            } else {
                var best = -1; var bestD = 999
                for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                    val nx = gx + dx; val ny = gy + dy; val nz = gz + dz
                    if (nx in 0 until res && ny in 0 until res && nz in 0 until res) {
                        val nid = vIdx(nx, ny, nz)
                        if (occupied[nid]) {
                            val d2 = dx * dx + dy * dy + dz * dz
                            if (d2 < bestD) { bestD = d2; best = nid }
                        }
                    }
                }
                vertVoxel[i] = best
            }
        }

        // 26-neighbor offsets & fixed-point costs (10/14/17)
        val nDx = IntArray(26); val nDy = IntArray(26); val nDz = IntArray(26); val nCost = IntArray(26)
        run {
            var n = 0
            for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0 && dz == 0) continue
                nDx[n] = dx; nDy[n] = dy; nDz[n] = dz
                val s = abs(dx) + abs(dy) + abs(dz)
                nCost[n] = if (s == 1) 10 else if (s == 2) 14 else 17
                n++
            }
        }

        val infDist = 0x3FFFFFFF
        val distGrid = IntArray(totalVoxels)
        val topIdx = IntArray(vCount * 4)
        val topWgt = FloatArray(vCount * 4)

        fun insertTop4(v: Int, boneIdx: Int, w: Float) {
            if (!w.isFinite() || w <= 0f) return
            val base = v * 4
            for (k in 0 until 4) {
                if (topWgt[base + k] > 0f && topIdx[base + k] == boneIdx) {
                    topWgt[base + k] += w
                    return
                }
            }
            var minSlot = 0
            var minVal = topWgt[base]
            for (k in 1 until 4) {
                if (topWgt[base + k] < minVal) {
                    minVal = topWgt[base + k]
                    minSlot = k
                }
            }
            if (w > minVal) {
                topIdx[base + minSlot] = boneIdx
                topWgt[base + minSlot] = w
            }
        }

        // Compact binary min-heap for Dijkstra
        val heapKeys = IntArray(totalVoxels * 2)
        val heapVals = IntArray(totalVoxels * 2)
        var heapSize = 0
        fun heapPush(dist: Int, vox: Int) {
            if (heapSize >= heapKeys.size) return
            var pos = heapSize++
            heapKeys[pos] = dist
            heapVals[pos] = vox
            while (pos > 0) {
                val p = (pos - 1) ushr 1
                if (heapKeys[p] <= heapKeys[pos]) break
                val tk = heapKeys[p]; heapKeys[p] = heapKeys[pos]; heapKeys[pos] = tk
                val tv = heapVals[p]; heapVals[p] = heapVals[pos]; heapVals[pos] = tv
                pos = p
            }
        }
        fun heapPop(): Long {
            val k = heapKeys[0]
            val v = heapVals[0]
            heapSize--
            if (heapSize > 0) {
                heapKeys[0] = heapKeys[heapSize]
                heapVals[0] = heapVals[heapSize]
                var pos = 0
                while (true) {
                    val l = (pos shl 1) + 1
                    val r = l + 1
                    var sm = pos
                    if (l < heapSize && heapKeys[l] < heapKeys[sm]) sm = l
                    if (r < heapSize && heapKeys[r] < heapKeys[sm]) sm = r
                    if (sm == pos) break
                    val tk = heapKeys[pos]; heapKeys[pos] = heapKeys[sm]; heapKeys[sm] = tk
                    val tv = heapVals[pos]; heapVals[pos] = heapVals[sm]; heapVals[sm] = tv
                    pos = sm
                }
            }
            return (k.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)
        }

        val epsWorld = voxelSize * 0.65f
        val falloffPower = 3.2f

        for (b in 0 until bCount) {
            distGrid.fill(infDist)
            heapSize = 0

            val hx = boneHeads[b * 3]; val hy = boneHeads[b * 3 + 1]; val hz = boneHeads[b * 3 + 2]
            val tx = boneTails[b * 3]; val ty = boneTails[b * 3 + 1]; val tz = boneTails[b * 3 + 2]
            val segLen = sqrt((tx - hx) * (tx - hx) + (ty - hy) * (ty - hy) + (tz - hz) * (tz - hz))
            val steps = ceil(segLen * invVoxel * 2f).toInt().coerceIn(2, 48)
            var seeded = 0

            for (s in 0..steps) {
                val f = s.toFloat() / steps.toFloat()
                val px = hx + (tx - hx) * f
                val py = hy + (ty - hy) * f
                val pz = hz + (tz - hz) * f
                val gx = toGrid(px, cx0); val gy = toGrid(py, cy0); val gz = toGrid(pz, cz0)
                val vid = vIdx(gx, gy, gz)
                if (occupied[vid]) {
                    if (distGrid[vid] > 0) {
                        distGrid[vid] = 0
                        heapPush(0, vid)
                        seeded++
                    }
                } else {
                    var bestId = -1; var bestD = 999
                    for (dz in -2..2) for (dy in -2..2) for (dx in -2..2) {
                        val nx = gx + dx; val ny = gy + dy; val nz = gz + dz
                        if (nx in 0 until res && ny in 0 until res && nz in 0 until res) {
                            val nid = vIdx(nx, ny, nz)
                            if (occupied[nid]) {
                                val d2 = dx * dx + dy * dy + dz * dz
                                if (d2 < bestD) { bestD = d2; bestId = nid }
                            }
                        }
                    }
                    if (bestId >= 0 && distGrid[bestId] > 0) {
                        distGrid[bestId] = 0
                        heapPush(0, bestId)
                        seeded++
                    }
                }
            }

            if (seeded == 0) {
                var bestId = -1
                var bestDistSq = Float.POSITIVE_INFINITY
                for (z in 1 until res - 1) {
                    val pz = cz0 + (z + 0.5f) * voxelSize
                    for (y in 1 until res - 1) {
                        val py = cy0 + (y + 0.5f) * voxelSize
                        for (x in 1 until res - 1) {
                            val id = vIdx(x, y, z)
                            if (!occupied[id]) continue
                            val px = cx0 + (x + 0.5f) * voxelSize
                            val d2 = pointToSegDistSq(px, py, pz, hx, hy, hz, tx, ty, tz)
                            if (d2 < bestDistSq) { bestDistSq = d2; bestId = id }
                        }
                    }
                }
                if (bestId >= 0) {
                    distGrid[bestId] = 0
                    heapPush(0, bestId)
                }
            }

            while (heapSize > 0) {
                val packed = heapPop()
                val curD = (packed ushr 32).toInt()
                val cur = (packed and 0xFFFFFFFFL).toInt()
                if (curD > distGrid[cur]) continue
                val gz = cur / res2
                val rem = cur - gz * res2
                val gy = rem / res
                val gx = rem - gy * res
                for (d in 0 until 26) {
                    val nx = gx + nDx[d]; val ny = gy + nDy[d]; val nz = gz + nDz[d]
                    if (nx !in 0 until res || ny !in 0 until res || nz !in 0 until res) continue
                    val nid = vIdx(nx, ny, nz)
                    if (!occupied[nid]) continue
                    val nd = curD + nCost[d]
                    if (nd < distGrid[nid]) {
                        distGrid[nid] = nd
                        heapPush(nd, nid)
                    }
                }
            }

            for (i in 0 until vCount) {
                val vid = vertVoxel[i]
                if (vid >= 0 && distGrid[vid] < infDist) {
                    val geoWorld = (distGrid[vid] * 0.1f) * voxelSize
                    val eucl = sqrt(
                        pointToSegDistSq(
                            vertices[i * 3], vertices[i * 3 + 1], vertices[i * 3 + 2],
                            hx, hy, hz, tx, ty, tz
                        )
                    )
                    val dEff = if (geoWorld <= voxelSize * 0.5f) eucl else (geoWorld + 0.15f * eucl)
                    val denom = (dEff + epsWorld).toDouble().pow(falloffPower.toDouble()).toFloat() + 1e-6f
                    insertTop4(i, b, 1f / denom)
                }
            }
        }

        val maxBoneIdx = bCount - 1
        fun normalizeVertex(idxArr: IntArray, wgtArr: FloatArray, v: Int) {
            val base = v * 4
            var sum = 0f
            for (k in 0 until 4) {
                var w = wgtArr[base + k]
                if (!w.isFinite() || w < 0f) w = 0f
                wgtArr[base + k] = w
                idxArr[base + k] = idxArr[base + k].coerceIn(0, maxBoneIdx)
                sum += w
            }
            if (sum <= 1e-8f) {
                idxArr[base] = 0; wgtArr[base] = 1f
                idxArr[base + 1] = 0; wgtArr[base + 1] = 0f
                idxArr[base + 2] = 0; wgtArr[base + 2] = 0f
                idxArr[base + 3] = 0; wgtArr[base + 3] = 0f
                return
            }
            val inv = 1f / sum
            for (k in 0 until 4) wgtArr[base + k] *= inv
            for (a in 0 until 3) {
                for (b in a + 1 until 4) {
                    if (wgtArr[base + b] > wgtArr[base + a]) {
                        val tw = wgtArr[base + a]; wgtArr[base + a] = wgtArr[base + b]; wgtArr[base + b] = tw
                        val ti = idxArr[base + a]; idxArr[base + a] = idxArr[base + b]; idxArr[base + b] = ti
                    }
                }
            }
        }

        for (i in 0 until vCount) {
            val base = i * 4
            val wSum = topWgt[base] + topWgt[base + 1] + topWgt[base + 2] + topWgt[base + 3]
            if (wSum <= 1e-8f) {
                val vx = vertices[i * 3]; val vy = vertices[i * 3 + 1]; val vz = vertices[i * 3 + 2]
                for (b in 0 until bCount) {
                    val eucl = sqrt(
                        pointToSegDistSq(
                            vx, vy, vz,
                            boneHeads[b * 3], boneHeads[b * 3 + 1], boneHeads[b * 3 + 2],
                            boneTails[b * 3], boneTails[b * 3 + 1], boneTails[b * 3 + 2]
                        )
                    )
                    val denom = (eucl + epsWorld).toDouble().pow(3.0).toFloat() + 1e-6f
                    insertTop4(i, b, 1f / denom)
                }
            }
            normalizeVertex(topIdx, topWgt, i)
        }

        // 4-Pass Mesh-Topology Laplacian Weight Smoothing
        var curIdx = topIdx
        var curWgt = topWgt
        if (triCount > 0) {
            val adj = Array(vCount) { ArrayList<Int>(6) }
            for (t in 0 until triCount) {
                val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
                if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
                adj[i0].add(i1); adj[i0].add(i2)
                adj[i1].add(i0); adj[i1].add(i2)
                adj[i2].add(i0); adj[i2].add(i1)
            }
            val uniqueAdj = Array(vCount) { i -> adj[i].distinct().toIntArray() }
            var nxtIdx = IntArray(vCount * 4)
            var nxtWgt = FloatArray(vCount * 4)
            val accum = FloatArray(bCount)
            val alpha = 0.42f

            for (pass in 0 until 4) {
                for (i in 0 until vCount) {
                    val nb = uniqueAdj[i]
                    val base = i * 4
                    if (nb.isEmpty()) {
                        for (k in 0 until 4) { nxtIdx[base + k] = curIdx[base + k]; nxtWgt[base + k] = curWgt[base + k] }
                        continue
                    }
                    accum.fill(0f)
                    val selfW = 1f - alpha
                    for (k in 0 until 4) {
                        val w = curWgt[base + k]
                        if (w > 0f) accum[curIdx[base + k]] += w * selfW
                    }
                    val nbFactor = alpha / nb.size.toFloat()
                    for (n in nb) {
                        val nBase = n * 4
                        for (k in 0 until 4) {
                            val w = curWgt[nBase + k]
                            if (w > 0f) accum[curIdx[nBase + k]] += w * nbFactor
                        }
                    }
                    for (k in 0 until 4) { nxtIdx[base + k] = 0; nxtWgt[base + k] = 0f }
                    for (b in 0 until bCount) {
                        val bw = accum[b]
                        if (bw > 1e-6f) {
                            var minSlot = 0
                            var minVal = nxtWgt[base]
                            for (k in 1 until 4) {
                                if (nxtWgt[base + k] < minVal) { minVal = nxtWgt[base + k]; minSlot = k }
                            }
                            if (bw > minVal) {
                                nxtIdx[base + minSlot] = b
                                nxtWgt[base + minSlot] = bw
                            }
                        }
                    }
                    normalizeVertex(nxtIdx, nxtWgt, i)
                }
                val ti = curIdx; curIdx = nxtIdx; nxtIdx = ti
                val tw = curWgt; curWgt = nxtWgt; nxtWgt = tw
            }
        }

        System.arraycopy(curIdx, 0, outJointIndices, 0, vCount * 4)
        System.arraycopy(curWgt, 0, outJointWeights, 0, vCount * 4)
    }

    private fun pointToSegDistSq(
        px: Float, py: Float, pz: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float
    ): Float {
        val abx = bx - ax; val aby = by - ay; val abz = bz - az
        val lenSq = abx * abx + aby * aby + abz * abz
        if (lenSq <= 1e-10f) {
            val dx = px - ax; val dy = py - ay; val dz = pz - az
            return dx * dx + dy * dy + dz * dz
        }
        val t = (((px - ax) * abx + (py - ay) * aby + (pz - az) * abz) / lenSq).coerceIn(0f, 1f)
        val dx = px - (ax + abx * t)
        val dy = py - (ay + aby * t)
        val dz = pz - (az + abz * t)
        return dx * dx + dy * dy + dz * dz
    }

    private fun pointToTriangleDistSq(
        px: Float, py: Float, pz: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float
    ): Float {
        val abx = bx - ax; val aby = by - ay; val abz = bz - az
        val acx = cx - ax; val acy = cy - ay; val acz = cz - az
        val apx = px - ax; val apy = py - ay; val apz = pz - az
        val d1 = abx * apx + aby * apy + abz * apz
        val d2 = acx * apx + acy * apy + acz * apz
        if (d1 <= 0f && d2 <= 0f) return apx * apx + apy * apy + apz * apz

        val bpx = px - bx; val bpy = py - by; val bpz = pz - bz
        val d3 = abx * bpx + aby * bpy + abz * bpz
        val d4 = acx * bpx + acy * bpy + acz * bpz
        if (d3 >= 0f && d4 <= d3) return bpx * bpx + bpy * bpy + bpz * bpz

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val v = d1 / (d1 - d3)
            val dx = px - (ax + abx * v); val dy = py - (ay + aby * v); val dz = pz - (az + abz * v)
            return dx * dx + dy * dy + dz * dz
        }

        val cpx = px - cx; val cpy = py - cy; val cpz = pz - cz
        val d5 = abx * cpx + aby * cpy + abz * cpz
        val d6 = acx * cpx + acy * cpy + acz * cpz
        if (d6 >= 0f && d5 <= d6) return cpx * cpx + cpy * cpy + cpz * cpz

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val w = d2 / (d2 - d6)
            val dx = px - (ax + acx * w); val dy = py - (ay + acy * w); val dz = pz - (az + acz * w)
            return dx * dx + dy * dy + dz * dz
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            val dx = px - (bx + (cx - bx) * w); val dy = py - (by + (cy - by) * w); val dz = pz - (bz + (cz - bz) * w)
            return dx * dx + dy * dy + dz * dz
        }

        val denom = 1f / (va + vb + vc)
        val v = vb * denom
        val w = vc * denom
        val dx = px - (ax + abx * v + acx * w)
        val dy = py - (ay + aby * v + acy * w)
        val dz = pz - (az + abz * v + acz * w)
        return dx * dx + dy * dy + dz * dz
    }

    /**
     * Batch column-major 4x4 matrix multiplication: `outBatch[i] = lhsBatch[i] * rhsBatch[i]`
     * for `i in 0 until count`. Safe for in-place aliasing (`outBatch === lhsBatch` or `rhsBatch`).
     */
    fun batchMultiplyMat4(
        lhsBatch: FloatArray,
        rhsBatch: FloatArray,
        count: Int,
        outBatch: FloatArray
    ) {
        if (count <= 0) return
        val safeCount = minOf(count, lhsBatch.size / 16, rhsBatch.size / 16, outBatch.size / 16)
        if (safeCount <= 0) return

        if (isNativeLoaded) {
            nativeBatchMultiplyMat4(lhsBatch, rhsBatch, safeCount, outBatch)
            return
        }
        batchMultiplyMat4Kotlin(lhsBatch, rhsBatch, safeCount, outBatch)
    }

    internal fun batchMultiplyMat4Kotlin(
        lhsBatch: FloatArray,
        rhsBatch: FloatArray,
        count: Int,
        outBatch: FloatArray
    ) {
        if (count <= 0) return
        val safeCount = minOf(count, lhsBatch.size / 16, rhsBatch.size / 16, outBatch.size / 16)
        if (safeCount <= 0) return

        for (i in 0 until safeCount) {
            val off = i * 16
            val a0 = lhsBatch[off]; val a1 = lhsBatch[off + 1]; val a2 = lhsBatch[off + 2]; val a3 = lhsBatch[off + 3]
            val a4 = lhsBatch[off + 4]; val a5 = lhsBatch[off + 5]; val a6 = lhsBatch[off + 6]; val a7 = lhsBatch[off + 7]
            val a8 = lhsBatch[off + 8]; val a9 = lhsBatch[off + 9]; val a10 = lhsBatch[off + 10]; val a11 = lhsBatch[off + 11]
            val a12 = lhsBatch[off + 12]; val a13 = lhsBatch[off + 13]; val a14 = lhsBatch[off + 14]; val a15 = lhsBatch[off + 15]

            val r0 = rhsBatch[off]; val r1 = rhsBatch[off + 1]; val r2 = rhsBatch[off + 2]; val r3 = rhsBatch[off + 3]
            val r4 = rhsBatch[off + 4]; val r5 = rhsBatch[off + 5]; val r6 = rhsBatch[off + 6]; val r7 = rhsBatch[off + 7]
            val r8 = rhsBatch[off + 8]; val r9 = rhsBatch[off + 9]; val r10 = rhsBatch[off + 10]; val r11 = rhsBatch[off + 11]
            val r12 = rhsBatch[off + 12]; val r13 = rhsBatch[off + 13]; val r14 = rhsBatch[off + 14]; val r15 = rhsBatch[off + 15]

            outBatch[off]      = a0 * r0  + a4 * r1  + a8  * r2  + a12 * r3
            outBatch[off + 1]  = a1 * r0  + a5 * r1  + a9  * r2  + a13 * r3
            outBatch[off + 2]  = a2 * r0  + a6 * r1  + a10 * r2  + a14 * r3
            outBatch[off + 3]  = a3 * r0  + a7 * r1  + a11 * r2  + a15 * r3

            outBatch[off + 4]  = a0 * r4  + a4 * r5  + a8  * r6  + a12 * r7
            outBatch[off + 5]  = a1 * r4  + a5 * r5  + a9  * r6  + a13 * r7
            outBatch[off + 6]  = a2 * r4  + a6 * r5  + a10 * r6  + a14 * r7
            outBatch[off + 7]  = a3 * r4  + a7 * r5  + a11 * r6  + a15 * r7

            outBatch[off + 8]  = a0 * r8  + a4 * r9  + a8  * r10 + a12 * r11
            outBatch[off + 9]  = a1 * r8  + a5 * r9  + a9  * r10 + a13 * r11
            outBatch[off + 10] = a2 * r8  + a6 * r9  + a10 * r10 + a14 * r11
            outBatch[off + 11] = a3 * r8  + a7 * r9  + a11 * r10 + a15 * r11

            outBatch[off + 12] = a0 * r12 + a4 * r13 + a8  * r14 + a12 * r15
            outBatch[off + 13] = a1 * r12 + a5 * r13 + a9  * r14 + a13 * r15
            outBatch[off + 14] = a2 * r12 + a6 * r13 + a10 * r14 + a14 * r15
            outBatch[off + 15] = a3 * r12 + a7 * r13 + a11 * r14 + a15 * r15
        }
    }

    /**
     * Applies the C++17 Auto-Rig Quality Gate (or identical deterministic Kotlin fallback on JVM):
     * 1. Mesh-Bounds Containment Clamp
     * 2. Left/Right Symmetry Balancer
     * 3. Ground-Foot Contact Alignment
     */
    fun applyRigQualityGate(
        meshBounds: FloatArray,
        jointHeads: FloatArray,
        jointTails: FloatArray,
        symmetryPairs: IntArray,
        footIndices: IntArray
    ) {
        if (meshBounds.size < 6) return
        val boneCount = min(jointHeads.size / 3, jointTails.size / 3)
        if (boneCount <= 0) return

        if (isNativeLoaded) {
            nativeApplyRigQualityGate(
                meshBounds = meshBounds,
                jointHeads = jointHeads,
                jointTails = jointTails,
                symmetryPairs = symmetryPairs,
                footIndices = footIndices
            )
            return
        }
        applyRigQualityGateKotlin(meshBounds, jointHeads, jointTails, symmetryPairs, footIndices)
    }

    internal fun applyRigQualityGateKotlin(
        meshBounds: FloatArray,
        jointHeads: FloatArray,
        jointTails: FloatArray,
        symmetryPairs: IntArray,
        footIndices: IntArray
    ) {
        if (meshBounds.size < 6) return
        val boneCount = min(jointHeads.size / 3, jointTails.size / 3)
        if (boneCount <= 0) return

        val minX = meshBounds[0]; val minY = meshBounds[1]; val minZ = meshBounds[2]
        val maxX = meshBounds[3]; val maxY = meshBounds[4]; val maxZ = meshBounds[5]
        if (!minX.isFinite() || !maxX.isFinite() || maxX < minX || maxY < minY || maxZ < minZ) return

        val sizeX = max(0.02f, maxX - minX)
        val sizeY = max(0.02f, maxY - minY)
        val sizeZ = max(0.02f, maxZ - minZ)
        val loX = minX + sizeX * 0.01f
        val hiX = max(loX, maxX - sizeX * 0.01f)
        val loY = minY
        val hiY = max(loY, maxY - sizeY * 0.005f)
        val loZ = minZ + sizeZ * 0.01f
        val hiZ = max(loZ, maxZ - sizeZ * 0.01f)

        fun clampArr(arr: FloatArray, i: Int) {
            val b = i * 3
            val x = if (arr[b].isFinite()) arr[b] else (minX + maxX) * 0.5f
            val y = if (arr[b + 1].isFinite()) arr[b + 1] else (minY + maxY) * 0.5f
            val z = if (arr[b + 2].isFinite()) arr[b + 2] else (minZ + maxZ) * 0.5f
            arr[b] = x.coerceIn(loX, hiX)
            arr[b + 1] = y.coerceIn(loY, hiY)
            arr[b + 2] = z.coerceIn(loZ, hiZ)
        }

        // 1. Mesh-Bounds Containment Clamp
        for (i in 0 until boneCount) {
            clampArr(jointHeads, i)
            clampArr(jointTails, i)
        }

        // 2. Left/Right Symmetry Balancer
        val pairCount = symmetryPairs.size / 2
        val cx = (minX + maxX) * 0.5f
        val maxSymOffsetX = max(0f, (hiX - loX) * 0.5f)
        for (p in 0 until pairCount) {
            val lIdx = symmetryPairs[p * 2]
            val rIdx = symmetryPairs[p * 2 + 1]
            if (lIdx !in 0 until boneCount || rIdx !in 0 until boneCount || lIdx == rIdx) continue
            val lb = lIdx * 3
            val rb = rIdx * 3

            val hSignL = if (jointHeads[lb] <= jointHeads[rb]) -1f else 1f
            val hAvgAbsX = min(maxSymOffsetX, 0.5f * (abs(jointHeads[lb] - cx) + abs(jointHeads[rb] - cx)))
            val hAvgY = 0.5f * (jointHeads[lb + 1] + jointHeads[rb + 1])
            val hAvgZ = 0.5f * (jointHeads[lb + 2] + jointHeads[rb + 2])
            jointHeads[lb] = cx + hSignL * hAvgAbsX
            jointHeads[lb + 1] = hAvgY
            jointHeads[lb + 2] = hAvgZ
            jointHeads[rb] = cx - hSignL * hAvgAbsX
            jointHeads[rb + 1] = hAvgY
            jointHeads[rb + 2] = hAvgZ

            val tSignL = if (jointTails[lb] <= jointTails[rb]) -1f else 1f
            val tAvgAbsX = min(maxSymOffsetX, 0.5f * (abs(jointTails[lb] - cx) + abs(jointTails[rb] - cx)))
            val tAvgY = 0.5f * (jointTails[lb + 1] + jointTails[rb + 1])
            val tAvgZ = 0.5f * (jointTails[lb + 2] + jointTails[rb + 2])
            jointTails[lb] = cx + tSignL * tAvgAbsX
            jointTails[lb + 1] = tAvgY
            jointTails[lb + 2] = tAvgZ
            jointTails[rb] = cx - tSignL * tAvgAbsX
            jointTails[rb + 1] = tAvgY
            jointTails[rb + 2] = tAvgZ
        }

        // 3. Ground-Foot Contact Alignment
        val ankleMinY = min(hiY, minY + max(0.01f, sizeY * 0.02f))
        for (fIdx in footIndices) {
            if (fIdx !in 0 until boneCount) continue
            jointTails[fIdx * 3 + 1] = minY
            if (jointHeads[fIdx * 3 + 1] < ankleMinY) {
                jointHeads[fIdx * 3 + 1] = ankleMinY
            }
        }

        // Final safety containment clamp
        for (i in 0 until boneCount) {
            jointHeads[i * 3] = jointHeads[i * 3].coerceIn(minX, maxX)
            jointHeads[i * 3 + 1] = jointHeads[i * 3 + 1].coerceIn(minY, maxY)
            jointHeads[i * 3 + 2] = jointHeads[i * 3 + 2].coerceIn(minZ, maxZ)
            jointTails[i * 3] = jointTails[i * 3].coerceIn(minX, maxX)
            jointTails[i * 3 + 1] = jointTails[i * 3 + 1].coerceIn(minY, maxY)
            jointTails[i * 3 + 2] = jointTails[i * 3 + 2].coerceIn(minZ, maxZ)
        }
    }

    /**
     * Phase C: C++17 Split-Part Smart Skin Binding + Auto Eyeball Lock + Configurable Laplacian Smooth
     * (with exact deterministic pure-Kotlin parity for JVM unit tests).
     */
    fun computeSmartSkinWeights(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int = 44,
        splitParts: Boolean = true,
        eyeBoneIndices: IntArray = IntArray(0),
        smoothPasses: Int = 2
    ): Pair<IntArray, FloatArray> {
        val vCount = vertices.size / 3
        val bCount = min(min(boneHeads.size / 3, boneTails.size / 3), SkeletonData.MAX_BONES)
        val outIdx = IntArray(vCount * 4)
        val outWgt = FloatArray(vCount * 4) { idx -> if (idx % 4 == 0) 1f else 0f }
        if (vCount <= 0 || bCount <= 0) return outIdx to outWgt

        val clampedRes = voxelRes.coerceIn(16, 64)
        val clampedSmooth = smoothPasses.coerceIn(0, 4)
        if (isNativeLoaded) {
            nativeComputeSmartSkinWeights(
                vertices = vertices,
                indices = indices,
                boneHeads = boneHeads,
                boneTails = boneTails,
                voxelRes = clampedRes,
                splitParts = splitParts,
                eyeBoneIndices = eyeBoneIndices,
                smoothPasses = clampedSmooth,
                outJointIndices = outIdx,
                outJointWeights = outWgt
            )
            return outIdx to outWgt
        }

        computeSmartSkinWeightsKotlin(
            vertices = vertices,
            indices = indices,
            boneHeads = boneHeads,
            boneTails = boneTails,
            voxelRes = clampedRes,
            splitParts = splitParts,
            eyeBoneIndices = eyeBoneIndices,
            smoothPasses = clampedSmooth,
            outJointIndices = outIdx,
            outJointWeights = outWgt
        )
        return outIdx to outWgt
    }

    /**
     * 1-Tap Standalone Mesh-Topology Laplacian Weight Smoother (preserving locked eyeball weights).
     */
    fun smoothSkinWeights(
        indices: IntArray,
        vertexCount: Int,
        boneCount: Int,
        smoothPasses: Int = 2,
        lockedEyeBones: IntArray = IntArray(0),
        jointIndices: IntArray,
        jointWeights: FloatArray
    ): Pair<IntArray, FloatArray> {
        val outIdx = jointIndices.copyOf()
        val outWgt = jointWeights.copyOf()
        val safeV = minOf(vertexCount, outIdx.size / 4, outWgt.size / 4)
        val safeB = boneCount.coerceIn(1, SkeletonData.MAX_BONES)
        if (safeV <= 0 || indices.size < 3 || smoothPasses <= 0) return outIdx to outWgt

        if (isNativeLoaded) {
            nativeSmoothSkinWeights(
                indices = indices,
                vertexCount = safeV,
                boneCount = safeB,
                smoothPasses = smoothPasses.coerceIn(1, 6),
                lockedEyeBones = lockedEyeBones,
                inOutJointIndices = outIdx,
                inOutJointWeights = outWgt
            )
            return outIdx to outWgt
        }
        val lockedMask = BooleanArray(safeV)
        val eyeSet = lockedEyeBones.filter { it in 0 until safeB }.toSet()
        if (eyeSet.isNotEmpty()) {
            for (i in 0 until safeV) {
                if (outWgt[i * 4] >= 0.999f && outIdx[i * 4] in eyeSet) {
                    lockedMask[i] = true
                }
            }
        }
        smoothWeightsKotlinInPlace(indices, safeV, safeB, smoothPasses.coerceIn(1, 6), lockedMask, outIdx, outWgt)
        return outIdx to outWgt
    }

    internal fun computeSmartSkinWeightsKotlin(
        vertices: FloatArray,
        indices: IntArray,
        boneHeads: FloatArray,
        boneTails: FloatArray,
        voxelRes: Int,
        splitParts: Boolean,
        eyeBoneIndices: IntArray,
        smoothPasses: Int,
        outJointIndices: IntArray,
        outJointWeights: FloatArray
    ) {
        val vCount = minOf(vertices.size / 3, outJointIndices.size / 4, outJointWeights.size / 4)
        val bCount = minOf(boneHeads.size / 3, boneTails.size / 3, SkeletonData.MAX_BONES)
        if (vCount <= 0 || bCount <= 0) return

        // Base GVB weights
        computeGeodesicVoxelWeightsKotlin(
            vertices, indices, boneHeads, boneTails, voxelRes, outJointIndices, outJointWeights
        )

        var meshMinX = Float.POSITIVE_INFINITY; var meshMinY = Float.POSITIVE_INFINITY; var meshMinZ = Float.POSITIVE_INFINITY
        var meshMaxX = Float.NEGATIVE_INFINITY; var meshMaxY = Float.NEGATIVE_INFINITY; var meshMaxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val x = vertices[i * 3]; val y = vertices[i * 3 + 1]; val z = vertices[i * 3 + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            if (x < meshMinX) meshMinX = x; if (x > meshMaxX) meshMaxX = x
            if (y < meshMinY) meshMinY = y; if (y > meshMaxY) meshMaxY = y
            if (z < meshMinZ) meshMinZ = z; if (z > meshMaxZ) meshMaxZ = z
        }
        val meshExtent = maxOf(meshMaxX - meshMinX, meshMaxY - meshMinY, meshMaxZ - meshMinZ, 0.1f)

        // Union-Find connected-component island detection
        val parent = IntArray(vCount) { it }
        val rank = ByteArray(vCount)
        fun find(xIn: Int): Int {
            var x = xIn
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        fun unite(a: Int, b: Int) {
            var ra = find(a); var rb = find(b)
            if (ra == rb) return
            if (rank[ra] < rank[rb]) { val t = ra; ra = rb; rb = t }
            parent[rb] = ra
            if (rank[ra] == rank[rb]) rank[ra] = (rank[ra] + 1).toByte()
        }

        val triCount = indices.size / 3
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 in 0 until vCount && i1 in 0 until vCount && i2 in 0 until vCount) {
                unite(i0, i1)
                unite(i1, i2)
            }
        }

        val rootToIsland = IntArray(vCount) { -1 }
        val islCount = ArrayList<Int>()
        val islMinX = ArrayList<Float>(); val islMinY = ArrayList<Float>(); val islMinZ = ArrayList<Float>()
        val islMaxX = ArrayList<Float>(); val islMaxY = ArrayList<Float>(); val islMaxZ = ArrayList<Float>()
        val islSumX = ArrayList<Float>(); val islSumY = ArrayList<Float>(); val islSumZ = ArrayList<Float>()
        for (i in 0 until vCount) {
            val r = find(i)
            var isl = rootToIsland[r]
            if (isl < 0) {
                isl = islCount.size
                rootToIsland[r] = isl
                islCount.add(0)
                islMinX.add(Float.POSITIVE_INFINITY); islMinY.add(Float.POSITIVE_INFINITY); islMinZ.add(Float.POSITIVE_INFINITY)
                islMaxX.add(Float.NEGATIVE_INFINITY); islMaxY.add(Float.NEGATIVE_INFINITY); islMaxZ.add(Float.NEGATIVE_INFINITY)
                islSumX.add(0f); islSumY.add(0f); islSumZ.add(0f)
            }
            val x = vertices[i * 3]; val y = vertices[i * 3 + 1]; val z = vertices[i * 3 + 2]
            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                if (x < islMinX[isl]) islMinX[isl] = x; if (x > islMaxX[isl]) islMaxX[isl] = x
                if (y < islMinY[isl]) islMinY[isl] = y; if (y > islMaxY[isl]) islMaxY[isl] = y
                if (z < islMinZ[isl]) islMinZ[isl] = z; if (z > islMaxZ[isl]) islMaxZ[isl] = z
                islSumX[isl] += x; islSumY[isl] += y; islSumZ[isl] += z
            }
            islCount[isl] += 1
        }

        val numIslands = islCount.size
        var largestIsland = 0
        var largestVerts = 0
        for (idx in 0 until numIslands) {
            if (islCount[idx] > largestVerts) {
                largestVerts = islCount[idx]
                largestIsland = idx
            }
        }

        val validEyes = eyeBoneIndices.filter { it in 0 until bCount }
        val islEyeBone = IntArray(numIslands) { -1 }
        val islPrimaryBone = IntArray(numIslands) { -1 }
        val lockedMask = BooleanArray(vCount)

        if (validEyes.isNotEmpty() && numIslands > 1) {
            for (idx in 0 until numIslands) {
                if (idx == largestIsland) continue
                val vc = islCount[idx]
                if (vc < 4 || vc > (vCount * 0.35f).toInt()) continue
                val cx = islSumX[idx] / vc; val cy = islSumY[idx] / vc; val cz = islSumZ[idx] / vc
                val dx = max(1e-4f, islMaxX[idx] - islMinX[idx])
                val dy = max(1e-4f, islMaxY[idx] - islMinY[idx])
                val dz = max(1e-4f, islMaxZ[idx] - islMinZ[idx])
                val maxAxis = maxOf(dx, dy, dz)
                val minAxis = minOf(dx, dy, dz)
                if (minAxis / maxAxis < 0.42f || maxAxis > meshExtent * 0.28f) continue

                var bestEb = -1
                var bestD = Float.POSITIVE_INFINITY
                for (eb in validEyes) {
                    val d = sqrt(
                        pointToSegDistSq(
                            cx, cy, cz,
                            boneHeads[eb * 3], boneHeads[eb * 3 + 1], boneHeads[eb * 3 + 2],
                            boneTails[eb * 3], boneTails[eb * 3 + 1], boneTails[eb * 3 + 2]
                        )
                    )
                    if (d < bestD) { bestD = d; bestEb = eb }
                }
                val eyeThresh = max(maxAxis * 3.0f, meshExtent * 0.14f)
                if (bestEb >= 0 && bestD <= eyeThresh) {
                    islEyeBone[idx] = bestEb
                }
            }
        }

        val doSplit = splitParts && numIslands > 1
        if (doSplit) {
            for (idx in 0 until numIslands) {
                if (idx == largestIsland || islEyeBone[idx] >= 0 || islCount[idx] <= 0) continue
                val vc = islCount[idx]
                val cx = islSumX[idx] / vc; val cy = islSumY[idx] / vc; val cz = islSumZ[idx] / vc
                var bestB = 0
                var bestD2 = Float.POSITIVE_INFINITY
                for (b in 0 until bCount) {
                    val d2 = pointToSegDistSq(
                        cx, cy, cz,
                        boneHeads[b * 3], boneHeads[b * 3 + 1], boneHeads[b * 3 + 2],
                        boneTails[b * 3], boneTails[b * 3 + 1], boneTails[b * 3 + 2]
                    )
                    if (d2 < bestD2) { bestD2 = d2; bestB = b }
                }
                islPrimaryBone[idx] = bestB
            }
        }

        val islandEps = meshExtent * 0.02f
        val maxBoneIdx = bCount - 1
        for (i in 0 until vCount) {
            val isl = rootToIsland[find(i)]
            if (isl < 0) continue
            val base = i * 4
            if (islEyeBone[isl] >= 0) {
                outJointIndices[base] = islEyeBone[isl]; outJointWeights[base] = 1f
                outJointIndices[base + 1] = 0; outJointWeights[base + 1] = 0f
                outJointIndices[base + 2] = 0; outJointWeights[base + 2] = 0f
                outJointIndices[base + 3] = 0; outJointWeights[base + 3] = 0f
                lockedMask[i] = true
            } else if (doSplit && isl != largestIsland && islPrimaryBone[isl] >= 0) {
                val dx = islMaxX[isl] - islMinX[isl]
                val dy = islMaxY[isl] - islMinY[isl]
                val dz = islMaxZ[isl] - islMinZ[isl]
                val diag = sqrt(dx * dx + dy * dy + dz * dz)
                if (diag <= meshExtent * 0.22f) {
                    outJointIndices[base] = islPrimaryBone[isl]; outJointWeights[base] = 1f
                    outJointIndices[base + 1] = 0; outJointWeights[base + 1] = 0f
                    outJointIndices[base + 2] = 0; outJointWeights[base + 2] = 0f
                    outJointIndices[base + 3] = 0; outJointWeights[base + 3] = 0f
                    lockedMask[i] = true
                } else {
                    val pad = diag * 0.35f
                    val vx = vertices[i * 3]; val vy = vertices[i * 3 + 1]; val vz = vertices[i * 3 + 2]
                    for (k in 0 until 4) { outJointIndices[base + k] = 0; outJointWeights[base + k] = 0f }
                    for (b in 0 until bCount) {
                        val mx = 0.5f * (boneHeads[b * 3] + boneTails[b * 3])
                        val my = 0.5f * (boneHeads[b * 3 + 1] + boneTails[b * 3 + 1])
                        val mz = 0.5f * (boneHeads[b * 3 + 2] + boneTails[b * 3 + 2])
                        if (mx < islMinX[isl] - pad || mx > islMaxX[isl] + pad ||
                            my < islMinY[isl] - pad || my > islMaxY[isl] + pad ||
                            mz < islMinZ[isl] - pad || mz > islMaxZ[isl] + pad) continue
                        val d = sqrt(
                            pointToSegDistSq(
                                vx, vy, vz,
                                boneHeads[b * 3], boneHeads[b * 3 + 1], boneHeads[b * 3 + 2],
                                boneTails[b * 3], boneTails[b * 3 + 1], boneTails[b * 3 + 2]
                            )
                        )
                        val w = 1f / ((d + islandEps).toDouble().pow(3.0).toFloat() + 1e-6f)
                        var minSlot = 0
                        var minVal = outJointWeights[base]
                        for (k in 1 until 4) {
                            if (outJointWeights[base + k] < minVal) { minVal = outJointWeights[base + k]; minSlot = k }
                        }
                        if (w > minVal) { outJointIndices[base + minSlot] = b; outJointWeights[base + minSlot] = w }
                    }
                    val sum = outJointWeights[base] + outJointWeights[base + 1] + outJointWeights[base + 2] + outJointWeights[base + 3]
                    if (sum <= 1e-8f) {
                        outJointIndices[base] = islPrimaryBone[isl]; outJointWeights[base] = 1f
                    } else {
                        val inv = 1f / sum
                        for (k in 0 until 4) {
                            outJointIndices[base + k] = outJointIndices[base + k].coerceIn(0, maxBoneIdx)
                            outJointWeights[base + k] *= inv
                        }
                    }
                }
            }
        }

        if (smoothPasses > 0 && triCount > 0) {
            smoothWeightsKotlinInPlace(indices, vCount, bCount, smoothPasses.coerceIn(1, 4), lockedMask, outJointIndices, outJointWeights)
        }
    }

    private fun smoothWeightsKotlinInPlace(
        indices: IntArray,
        vCount: Int,
        bCount: Int,
        smoothPasses: Int,
        lockedMask: BooleanArray,
        jointIndices: IntArray,
        jointWeights: FloatArray
    ) {
        val triCount = indices.size / 3
        if (triCount <= 0 || smoothPasses <= 0) return
        val adj = Array(vCount) { ArrayList<Int>(6) }
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
            adj[i0].add(i1); adj[i0].add(i2)
            adj[i1].add(i0); adj[i1].add(i2)
            adj[i2].add(i0); adj[i2].add(i1)
        }
        val uniqueAdj = Array(vCount) { i -> adj[i].distinct().toIntArray() }
        var curIdx = jointIndices.copyOf()
        var curWgt = jointWeights.copyOf()
        var nxtIdx = IntArray(vCount * 4)
        var nxtWgt = FloatArray(vCount * 4)
        val accum = FloatArray(bCount)
        val alpha = 0.45f
        val maxBoneIdx = bCount - 1

        for (pass in 0 until smoothPasses) {
            for (i in 0 until vCount) {
                val base = i * 4
                val nb = uniqueAdj[i]
                if (lockedMask[i] || nb.isEmpty()) {
                    for (k in 0 until 4) { nxtIdx[base + k] = curIdx[base + k]; nxtWgt[base + k] = curWgt[base + k] }
                    continue
                }
                accum.fill(0f)
                val selfW = 1f - alpha
                for (k in 0 until 4) {
                    val w = curWgt[base + k]; val b = curIdx[base + k]
                    if (w > 0f && b in 0 until bCount) accum[b] += w * selfW
                }
                val nbFactor = alpha / nb.size.toFloat()
                for (n in nb) {
                    val nbBase = n * 4
                    for (k in 0 until 4) {
                        val w = curWgt[nbBase + k]; val b = curIdx[nbBase + k]
                        if (w > 0f && b in 0 until bCount) accum[b] += w * nbFactor
                    }
                }
                for (k in 0 until 4) { nxtIdx[base + k] = 0; nxtWgt[base + k] = 0f }
                for (b in 0 until bCount) {
                    val bw = accum[b]
                    if (bw > 1e-6f) {
                        var minSlot = 0; var minVal = nxtWgt[base]
                        for (k in 1 until 4) {
                            if (nxtWgt[base + k] < minVal) { minVal = nxtWgt[base + k]; minSlot = k }
                        }
                        if (bw > minVal) { nxtIdx[base + minSlot] = b; nxtWgt[base + minSlot] = bw }
                    }
                }
                var sum = 0f
                for (k in 0 until 4) {
                    if (!nxtWgt[base + k].isFinite() || nxtWgt[base + k] < 0f) nxtWgt[base + k] = 0f
                    nxtIdx[base + k] = nxtIdx[base + k].coerceIn(0, maxBoneIdx)
                    sum += nxtWgt[base + k]
                }
                if (sum <= 1e-8f) {
                    nxtIdx[base] = 0; nxtWgt[base] = 1f
                } else {
                    val inv = 1f / sum
                    for (k in 0 until 4) nxtWgt[base + k] *= inv
                    for (a in 0 until 3) {
                        for (b in a + 1 until 4) {
                            if (nxtWgt[base + b] > nxtWgt[base + a]) {
                                val tw = nxtWgt[base + a]; nxtWgt[base + a] = nxtWgt[base + b]; nxtWgt[base + b] = tw
                                val ti = nxtIdx[base + a]; nxtIdx[base + a] = nxtIdx[base + b]; nxtIdx[base + b] = ti
                            }
                        }
                    }
                }
            }
            val ti = curIdx; curIdx = nxtIdx; nxtIdx = ti
            val tw = curWgt; curWgt = nxtWgt; nxtWgt = tw
        }
        System.arraycopy(curIdx, 0, jointIndices, 0, vCount * 4)
        System.arraycopy(curWgt, 0, jointWeights, 0, vCount * 4)
    }
}
