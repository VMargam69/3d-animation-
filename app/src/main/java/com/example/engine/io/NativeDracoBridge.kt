package com.example.engine.io

import androidx.annotation.Keep

/**
 * Decoded geometry payload returned by the native Google Draco v1.5.7 C++ decoder.
 */
@Keep
class DecodedDracoMesh(
    val positions: FloatArray,
    val normals: FloatArray?,
    val uvs: FloatArray?,
    val jointIndices: IntArray?,
    val jointWeights: FloatArray?,
    val indices: IntArray
)

/**
 * Safe JNI bridge to the offline Google Draco v1.5.7 decoder compiled into `libdraftrig_native.so`.
 * Gracefully catches [UnsatisfiedLinkError] / [Throwable] so JVM Robolectric unit tests
 * and environments without native binaries never crash.
 */
object NativeDracoBridge {

    val isDracoAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    /** Optional hook used strictly in JVM unit tests to verify ModelImporter's Draco pipeline without `.so`. */
    internal var testDecoderOverride: ((
        dracoBytes: ByteArray,
        posUniqueId: Int,
        normUniqueId: Int,
        uvUniqueId: Int,
        jointsUniqueId: Int,
        weightsUniqueId: Int
    ) -> DecodedDracoMesh?)? = null

    @JvmStatic
    private external fun nativeDecodeDracoMesh(
        dracoBytes: ByteArray,
        posUniqueId: Int,
        normUniqueId: Int,
        uvUniqueId: Int,
        jointsUniqueId: Int,
        weightsUniqueId: Int
    ): DecodedDracoMesh?

    fun decodeDracoMesh(
        dracoBytes: ByteArray,
        posUniqueId: Int = -1,
        normUniqueId: Int = -1,
        uvUniqueId: Int = -1,
        jointsUniqueId: Int = -1,
        weightsUniqueId: Int = -1
    ): DecodedDracoMesh? {
        if (dracoBytes.isEmpty()) return null
        testDecoderOverride?.let { override ->
            return try {
                override(dracoBytes, posUniqueId, normUniqueId, uvUniqueId, jointsUniqueId, weightsUniqueId)
            } catch (_: Throwable) {
                null
            }
        }
        if (!isDracoAvailable) return null
        return try {
            nativeDecodeDracoMesh(
                dracoBytes = dracoBytes,
                posUniqueId = posUniqueId,
                normUniqueId = normUniqueId,
                uvUniqueId = uvUniqueId,
                jointsUniqueId = jointsUniqueId,
                weightsUniqueId = weightsUniqueId
            )
        } catch (_: Throwable) {
            null
        }
    }
}
