package com.example.engine.model

import kotlin.math.abs

/**
 * Native C++17 NDK math accelerator (`libdraftrig_native.so`) with automatic,
 * zero-allocation pure-Kotlin fallback for JVM unit tests and non-native environments.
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
    private external fun nativeBatchMultiplyMat4(
        lhsBatch: FloatArray,
        rhsBatch: FloatArray,
        count: Int,
        outBatch: FloatArray
    )

    /**
     * Computes 4-bone linear-blend skinning (when [skinPalette] is non-null) and transforms
     * each vertex by [modelMatrix] directly into [outWorldVerts] (`vertexCount * 3` floats)
     * with zero per-vertex heap allocations.
     */
    fun skinAndTransformVertices(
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

        if (isNativeLoaded) {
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
            return
        }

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
}
