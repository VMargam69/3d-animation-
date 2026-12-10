package com.example.engine.model

import androidx.annotation.Keep
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-GC C++17 Batch Turbo Engine JNI Bridge (`libdraftrig_native.so` / `turbo_batch_engine.cpp`)
 * with exact numerical-parity pure-Kotlin fallbacks for desktop JVM / Robolectric tests.
 *
 * Accelerates the 4 heaviest per-frame / high-poly math hotspots:
 *  1. Batch Skeleton FK + IK (`2-Bone`, `3-Bone Animal`, `FABRIK`, `Foot-Pin`) + `128`-Bone GPU UBO Pack
 *  2. Flat-Array AABB BVH Raycaster (`O(log N)` picking) & Batch Brush Kernels (Weight Paint, Texture Paint, Proportional Edit)
 *  3. Batch Scene Transform Hierarchy & 6-Plane AABB Frustum Culling (`500+` objects in 1 JNI call)
 *  4. Native `160x160` 3D Draped-Cloth & Lit-Sphere Material Thumbnail Rasterizer
 */
@Keep
object NativeTurboBatchBridge {

    const val IK_OP_TWO_BONE = 0
    const val IK_OP_THREE_BONE_ANIMAL = 1
    const val IK_OP_FABRIK = 2
    const val IK_OP_FOOT_PIN = 3

    const val WEIGHT_BRUSH_DRAW = 0
    const val WEIGHT_BRUSH_SUBTRACT = 1
    const val WEIGHT_BRUSH_BLUR = 2
    const val WEIGHT_BRUSH_SMEAR = 3
    const val WEIGHT_BRUSH_GRADIENT = 4

    const val TEX_BRUSH_DRAW = 0
    const val TEX_BRUSH_BLUR = 1
    const val TEX_BRUSH_SMEAR = 2
    const val TEX_BRUSH_CLONE = 3
    const val TEX_BRUSH_MASK = 4

    const val THUMB_MODE_DRAPED_CLOTH = 0
    const val THUMB_MODE_LIT_SPHERE = 1

    val isNativeLoaded: Boolean get() = NativeMathBridge.isNativeLoaded

    // =========================================================================
    // REUSABLE ZERO-GC SCRATCH POOLS (NO PER-FRAME HEAP ALLOCATIONS)
    // =========================================================================

    class SkeletonScratchBuffer {
        val parentIndices = IntArray(SkeletonData.MAX_BONES) { -1 }
        val localOffsets = FloatArray(SkeletonData.MAX_BONES * 3)
        val restRotDeg = FloatArray(SkeletonData.MAX_BONES * 3)
        val poseRotDeg = FloatArray(SkeletonData.MAX_BONES * 3)
        val boneLengths = FloatArray(SkeletonData.MAX_BONES)
        val skinPalette = FloatArray(SkeletonData.MAX_BONES * 16)
    }

    class SceneCullScratchBuffer(initialCapacity: Int = 64) {
        var capacity = initialCapacity.coerceAtLeast(16)
            private set
        var parentIndices = IntArray(capacity) { -1 }
        var positions = FloatArray(capacity * 3)
        var rotationsDeg = FloatArray(capacity * 3)
        var scales = FloatArray(capacity * 3)
        var localBoundsMinMax = FloatArray(capacity * 6)
        var frustumPlanes24 = FloatArray(24)
        var outWorldMatrices = FloatArray(capacity * 16)
        var outVisible = ByteArray(capacity)

        fun ensureCapacity(needed: Int) {
            if (needed <= capacity) return
            var next = capacity
            while (next < needed) next *= 2
            capacity = next
            parentIndices = IntArray(next) { -1 }
            positions = FloatArray(next * 3)
            rotationsDeg = FloatArray(next * 3)
            scales = FloatArray(next * 3)
            localBoundsMinMax = FloatArray(next * 6)
            outWorldMatrices = FloatArray(next * 16)
            outVisible = ByteArray(next)
        }
    }

    private val threadSkeletonScratch = ThreadLocal.withInitial { SkeletonScratchBuffer() }

    // =========================================================================
    // NATIVE JNI DECLARATIONS (@Keep)
    // =========================================================================

    @Keep
    @JvmStatic
    private external fun nativeEvaluateSkeletonBatch(
        boneCount: Int,
        parentIndices: IntArray,
        localOffsets: FloatArray,
        restRotDeg: FloatArray,
        poseRotDeg: FloatArray,
        boneLengths: FloatArray,
        ikOpCount: Int,
        ikOpTypes: IntArray?,
        ikChainOffsets: IntArray?,
        ikChainLengths: IntArray?,
        ikChainIndices: IntArray?,
        ikTargetsWorld: FloatArray?,
        ikPolesAndParams: FloatArray?,
        packDualQuat: Boolean,
        outSkinPalette: FloatArray
    ): Int

    @Keep
    @JvmStatic
    private external fun nativeBuildMeshBvh(
        vertices: FloatArray,
        indices: IntArray
    ): Long

    @Keep
    @JvmStatic
    private external fun nativeRaycastMeshBvh(
        handle: Long,
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        outHit5: FloatArray
    ): Boolean

    @Keep
    @JvmStatic
    private external fun nativeReleaseMeshBvh(handle: Long)

    @Keep
    @JvmStatic
    private external fun nativeApplyWeightPaintBatch(
        verts: FloatArray,
        vCount: Int,
        jointIndices: IntArray,
        jointWeights: FloatArray,
        boneIndex: Int,
        brushType: Int,
        cx: Float, cy: Float, cz: Float,
        radius: Float, strength: Float, targetWeight: Float,
        autoNormalize: Boolean,
        dirX: Float, dirY: Float, dirZ: Float,
        startX: Float, startY: Float, startZ: Float
    ): Int

    @Keep
    @JvmStatic
    private external fun nativeApplyTexturePaintBatch(
        pixels: IntArray,
        mask: ByteArray,
        size: Int,
        centerU: Float, centerV: Float,
        radiusPx: Float, strength: Float, hardness: Float,
        brushType: Int,
        targetRgb: Int,
        smearDx: Float, smearDy: Float,
        cloneOffX: Int, cloneOffY: Int,
        outDirtyRect4: IntArray
    ): Int

    @Keep
    @JvmStatic
    private external fun nativeApplyProportionalEditBatch(
        verts: FloatArray,
        vCount: Int,
        seedMask: ByteArray,
        allowedMask: ByteArray?,
        mirrorAllowedMask: ByteArray?,
        pivotX: Float, pivotY: Float, pivotZ: Float,
        deltaX: Float, deltaY: Float, deltaZ: Float,
        radius: Float,
        falloffType: Int,
        enabled: Boolean,
        mirrorX: Boolean,
        outVerts: FloatArray
    ): Int

    @Keep
    @JvmStatic
    private external fun nativeBatchTransformAndCull(
        count: Int,
        parentIndices: IntArray?,
        positions: FloatArray,
        rotationsDeg: FloatArray,
        scales: FloatArray,
        localBoundsMinMax: FloatArray,
        frustumPlanes24: FloatArray,
        outWorldMatrices: FloatArray,
        outVisible: ByteArray
    ): Int

    @Keep
    @JvmStatic
    private external fun nativeRasterizeMaterialThumbnail(
        mode: Int,
        outSize: Int,
        texSize: Int,
        albedo: IntArray,
        normal: IntArray,
        rah: IntArray,
        pbrParams10: FloatArray,
        posX: FloatArray?, posY: FloatArray?, posZ: FloatArray?,
        normX: FloatArray?, normY: FloatArray?, normZ: FloatArray?,
        tanX: FloatArray?, tanY: FloatArray?, tanZ: FloatArray?,
        u: FloatArray?, v: FloatArray?, foldAo: FloatArray?,
        indices: IntArray?,
        outArgb: IntArray
    ): Boolean

    // =========================================================================
    // 1. BATCH SKELETON FK + IK + 128-BONE GPU UBO PACK
    // =========================================================================

    data class BatchIkOp(
        val type: Int,
        val chainBoneIndices: IntArray,
        val targetLocal: Vec3,
        val poleDir: Vec3 = Vec3(0f, 0f, 1f),
        val influence: Float = 1f
    )

    /**
     * Evaluates Skeleton FK + optional IK ops (`2-Bone`, `3-Bone Animal`, `FABRIK`, `Foot-Pin`)
     * and packs the final `128 x 16` (`2,048` floats = `8,192` bytes) GPU UBO skinning palette
     * directly into [outSkinPalette] (zero per-frame heap allocation when caller passes a pooled array).
     */
    fun evaluateSkeletonBatch(
        skeleton: SkeletonData,
        poseOverrides: Map<String, Vec3> = emptyMap(),
        ikOps: List<BatchIkOp> = emptyList(),
        packDualQuat: Boolean = false,
        outSkinPalette: FloatArray = FloatArray(SkeletonData.MAX_BONES * 16),
        scratch: SkeletonScratchBuffer = threadSkeletonScratch.get()!!
    ): FloatArray {
        val bones = skeleton.bones
        val n = min(bones.size, SkeletonData.MAX_BONES)
        if (n <= 0) {
            fillIdentityPalette(outSkinPalette, packDualQuat)
            return outSkinPalette
        }

        // Map bone id -> flat index
        val idToIdx = HashMap<String, Int>(n * 2)
        for (i in 0 until n) idToIdx[bones[i].id] = i

        for (i in 0 until n) {
            val b = bones[i]
            val pIdx = b.parentId?.let { idToIdx[it] } ?: -1
            scratch.parentIndices[i] = if (pIdx == i) -1 else pIdx
            scratch.localOffsets[i * 3] = b.localOffset.x
            scratch.localOffsets[i * 3 + 1] = b.localOffset.y
            scratch.localOffsets[i * 3 + 2] = b.localOffset.z
            scratch.restRotDeg[i * 3] = 0f
            scratch.restRotDeg[i * 3 + 1] = 0f
            scratch.restRotDeg[i * 3 + 2] = 0f
            val rot = poseOverrides[b.id] ?: b.poseRotation
            scratch.poseRotDeg[i * 3] = rot.x
            scratch.poseRotDeg[i * 3 + 1] = rot.y
            scratch.poseRotDeg[i * 3 + 2] = rot.z
            scratch.boneLengths[i] = b.length
        }

        val opCount = ikOps.size
        var opTypes: IntArray? = null
        var chOffsets: IntArray? = null
        var chLengths: IntArray? = null
        var chFlat: IntArray? = null
        var targets: FloatArray? = null
        var poles: FloatArray? = null

        if (opCount > 0) {
            opTypes = IntArray(opCount)
            chOffsets = IntArray(opCount)
            chLengths = IntArray(opCount)
            targets = FloatArray(opCount * 3)
            poles = FloatArray(opCount * 4)
            var totalChain = 0
            for (k in 0 until opCount) totalChain += ikOps[k].chainBoneIndices.size
            chFlat = IntArray(totalChain)
            var cursor = 0
            for (k in 0 until opCount) {
                val op = ikOps[k]
                opTypes[k] = op.type
                chOffsets[k] = cursor
                chLengths[k] = op.chainBoneIndices.size
                System.arraycopy(op.chainBoneIndices, 0, chFlat, cursor, op.chainBoneIndices.size)
                cursor += op.chainBoneIndices.size
                targets[k * 3] = op.targetLocal.x
                targets[k * 3 + 1] = op.targetLocal.y
                targets[k * 3 + 2] = op.targetLocal.z
                poles[k * 4] = op.poleDir.x
                poles[k * 4 + 1] = op.poleDir.y
                poles[k * 4 + 2] = op.poleDir.z
                poles[k * 4 + 3] = op.influence.coerceIn(0f, 1f)
            }
        }

        evaluateSkeletonBatchRaw(
            boneCount = n,
            parentIndices = scratch.parentIndices,
            localOffsets = scratch.localOffsets,
            restRotDeg = scratch.restRotDeg,
            poseRotDeg = scratch.poseRotDeg,
            boneLengths = scratch.boneLengths,
            ikOpCount = opCount,
            ikOpTypes = opTypes,
            ikChainOffsets = chOffsets,
            ikChainLengths = chLengths,
            ikChainIndices = chFlat,
            ikTargetsWorld = targets,
            ikPolesAndParams = poles,
            packDualQuat = packDualQuat,
            outSkinPalette = outSkinPalette
        )
        return outSkinPalette
    }

    fun evaluateSkeletonBatchRaw(
        boneCount: Int,
        parentIndices: IntArray,
        localOffsets: FloatArray,
        restRotDeg: FloatArray,
        poseRotDeg: FloatArray,
        boneLengths: FloatArray,
        ikOpCount: Int = 0,
        ikOpTypes: IntArray? = null,
        ikChainOffsets: IntArray? = null,
        ikChainLengths: IntArray? = null,
        ikChainIndices: IntArray? = null,
        ikTargetsWorld: FloatArray? = null,
        ikPolesAndParams: FloatArray? = null,
        packDualQuat: Boolean = false,
        outSkinPalette: FloatArray
    ): Int {
        if (isNativeLoaded) {
            try {
                return nativeEvaluateSkeletonBatch(
                    boneCount, parentIndices, localOffsets, restRotDeg, poseRotDeg, boneLengths,
                    ikOpCount, ikOpTypes, ikChainOffsets, ikChainLengths, ikChainIndices,
                    ikTargetsWorld, ikPolesAndParams, packDualQuat, outSkinPalette
                )
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return evaluateSkeletonBatchKotlin(
            boneCount, parentIndices, localOffsets, restRotDeg, poseRotDeg, boneLengths,
            ikOpCount, ikOpTypes, ikChainOffsets, ikChainLengths, ikChainIndices,
            ikTargetsWorld, ikPolesAndParams, packDualQuat, outSkinPalette
        )
    }

    // =========================================================================
    // 2A. FLAT-ARRAY AABB BVH RAYCASTER (O(log N) HIGH-POLY PICKING)
    // =========================================================================

    private class KotlinBvhNode(
        var minX: Float = 0f, var minY: Float = 0f, var minZ: Float = 0f,
        var maxX: Float = 0f, var maxY: Float = 0f, var maxZ: Float = 0f,
        var leftFirst: Int = 0,
        var count: Int = 0
    )

    private class CachedMeshBvh(
        val meshVersion: Long,
        val nativeHandle: Long,
        val kotlinNodes: ArrayList<KotlinBvhNode>?,
        val kotlinTriOrder: IntArray?,
        val vertices: FloatArray,
        val indices: IntArray
    )

    private val bvhCache = ConcurrentHashMap<Long, CachedMeshBvh>()
    private const val MAX_KOTLIN_BVH_CACHE = 24

    fun clearBvhCache() {
        for (entry in bvhCache.values) {
            if (entry.nativeHandle != 0L && isNativeLoaded) {
                runCatching { nativeReleaseMeshBvh(entry.nativeHandle) }
            }
        }
        bvhCache.clear()
    }

    /**
     * Raycasts a local-space ray against [mesh] using a cached flat-array AABB BVH.
     * Writes `[hitT, triIndex, baryU, baryV, hitFlag(1/0)]` into [outHit5] and returns `true` on hit.
     */
    fun raycastMeshBvh(
        mesh: MeshData,
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        outHit5: FloatArray
    ): Boolean {
        val vCount = mesh.vertexCount
        val tCount = mesh.indices.size / 3
        if (vCount <= 0 || tCount <= 0 || outHit5.size < 5) return false

        val cached = getOrBuildCachedBvh(mesh)
        if (cached.nativeHandle != 0L && isNativeLoaded) {
            try {
                return nativeRaycastMeshBvh(cached.nativeHandle, ox, oy, oz, dx, dy, dz, outHit5)
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return raycastKotlinBvh(cached, ox, oy, oz, dx, dy, dz, outHit5)
    }

    private fun getOrBuildCachedBvh(mesh: MeshData): CachedMeshBvh {
        bvhCache[mesh.version]?.let { return it }
        if (bvhCache.size >= MAX_KOTLIN_BVH_CACHE) {
            val oldestKey = bvhCache.keys.firstOrNull()
            if (oldestKey != null) {
                bvhCache.remove(oldestKey)?.let { evicted ->
                    if (evicted.nativeHandle != 0L && isNativeLoaded) {
                        runCatching { nativeReleaseMeshBvh(evicted.nativeHandle) }
                    }
                }
            }
        }

        val nativeHandle = if (isNativeLoaded) {
            try {
                nativeBuildMeshBvh(mesh.vertices, mesh.indices)
            } catch (_: UnsatisfiedLinkError) {
                0L
            }
        } else {
            0L
        }

        val entry = if (nativeHandle != 0L) {
            CachedMeshBvh(mesh.version, nativeHandle, null, null, mesh.vertices, mesh.indices)
        } else {
            val (nodes, triOrder) = buildKotlinBvh(mesh.vertices, mesh.indices)
            CachedMeshBvh(mesh.version, 0L, nodes, triOrder, mesh.vertices, mesh.indices)
        }
        bvhCache[mesh.version] = entry
        return entry
    }

    // =========================================================================
    // 2B. BATCH BRUSH KERNELS (WEIGHT PAINT, TEXTURE PAINT, PROPORTIONAL EDIT)
    // =========================================================================

    fun applyWeightPaintBatch(
        verts: FloatArray,
        vCount: Int,
        jointIndices: IntArray,
        jointWeights: FloatArray,
        boneIndex: Int,
        brushType: Int,
        center: Vec3,
        radius: Float,
        strength: Float,
        targetWeight: Float,
        autoNormalize: Boolean,
        dragDir: Vec3 = Vec3(0f, 1f, 0f),
        strokeStart: Vec3 = center - Vec3(0f, radius, 0f)
    ): Int {
        if (vCount <= 0) return 0
        if (isNativeLoaded) {
            try {
                return nativeApplyWeightPaintBatch(
                    verts, vCount, jointIndices, jointWeights, boneIndex, brushType,
                    center.x, center.y, center.z, radius, strength, targetWeight, autoNormalize,
                    dragDir.x, dragDir.y, dragDir.z, strokeStart.x, strokeStart.y, strokeStart.z
                )
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return applyWeightPaintBatchKotlin(
            verts, vCount, jointIndices, jointWeights, boneIndex, brushType,
            center, radius, strength, targetWeight, autoNormalize, dragDir, strokeStart
        )
    }

    fun applyTexturePaintBatch(
        pixels: IntArray,
        mask: ByteArray,
        size: Int,
        centerU: Float,
        centerV: Float,
        radiusPx: Float,
        strength: Float,
        hardness: Float,
        brushType: Int,
        targetRgb: Int,
        smearDx: Float = 0f,
        smearDy: Float = 0f,
        cloneOffX: Int = 0,
        cloneOffY: Int = 0,
        outDirtyRect4: IntArray = IntArray(4)
    ): Int {
        if (size <= 0 || pixels.size < size * size || mask.size < size * size) return 0
        if (isNativeLoaded) {
            try {
                return nativeApplyTexturePaintBatch(
                    pixels, mask, size, centerU, centerV, radiusPx, strength, hardness,
                    brushType, targetRgb, smearDx, smearDy, cloneOffX, cloneOffY, outDirtyRect4
                )
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return applyTexturePaintBatchKotlin(
            pixels, mask, size, centerU, centerV, radiusPx, strength, hardness,
            brushType, targetRgb, smearDx, smearDy, cloneOffX, cloneOffY, outDirtyRect4
        )
    }

    fun applyProportionalEditBatch(
        verts: FloatArray,
        vCount: Int,
        seedMask: ByteArray,
        allowedMask: ByteArray?,
        mirrorAllowedMask: ByteArray?,
        pivot: Vec3,
        delta: Vec3,
        radius: Float,
        falloff: ProportionalFalloff,
        enabled: Boolean,
        mirrorX: Boolean,
        outVerts: FloatArray
    ): Int {
        if (vCount <= 0) return 0
        val falloffType = when (falloff) {
            ProportionalFalloff.SMOOTH -> 0
            ProportionalFalloff.SPHERE -> 1
            ProportionalFalloff.SHARP -> 2
            ProportionalFalloff.LINEAR -> 3
        }
        if (isNativeLoaded) {
            try {
                return nativeApplyProportionalEditBatch(
                    verts, vCount, seedMask, allowedMask, mirrorAllowedMask,
                    pivot.x, pivot.y, pivot.z, delta.x, delta.y, delta.z,
                    radius, falloffType, enabled, mirrorX, outVerts
                )
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return applyProportionalEditBatchKotlin(
            verts, vCount, seedMask, allowedMask, mirrorAllowedMask,
            pivot, delta, radius, falloff, enabled, mirrorX, outVerts
        )
    }

    // =========================================================================
    // 3. BATCH SCENE TRANSFORM HIERARCHY & 6-PLANE AABB FRUSTUM CULLING
    // =========================================================================

    fun batchTransformAndCull(
        count: Int,
        parentIndices: IntArray?,
        positions: FloatArray,
        rotationsDeg: FloatArray,
        scales: FloatArray,
        localBoundsMinMax: FloatArray,
        frustumPlanes24: FloatArray,
        outWorldMatrices: FloatArray,
        outVisible: ByteArray
    ): Int {
        if (count <= 0) return 0
        if (isNativeLoaded) {
            try {
                return nativeBatchTransformAndCull(
                    count, parentIndices, positions, rotationsDeg, scales,
                    localBoundsMinMax, frustumPlanes24, outWorldMatrices, outVisible
                )
            } catch (_: UnsatisfiedLinkError) {
                // Fallback below
            }
        }
        return batchTransformAndCullKotlin(
            count, parentIndices, positions, rotationsDeg, scales,
            localBoundsMinMax, frustumPlanes24, outWorldMatrices, outVisible
        )
    }

    // =========================================================================
    // 4. NATIVE 160x160 3D MATERIAL THUMBNAIL RASTERIZER
    // =========================================================================

    fun tryRasterizeMaterialThumbnailNative(
        mode: Int,
        outSize: Int,
        texSize: Int,
        albedo: IntArray,
        normal: IntArray,
        rah: IntArray,
        pbrParams10: FloatArray,
        posX: FloatArray? = null, posY: FloatArray? = null, posZ: FloatArray? = null,
        normX: FloatArray? = null, normY: FloatArray? = null, normZ: FloatArray? = null,
        tanX: FloatArray? = null, tanY: FloatArray? = null, tanZ: FloatArray? = null,
        u: FloatArray? = null, v: FloatArray? = null, foldAo: FloatArray? = null,
        indices: IntArray? = null,
        outArgb: IntArray
    ): Boolean {
        if (!isNativeLoaded) return false
        return try {
            nativeRasterizeMaterialThumbnail(
                mode, outSize, texSize, albedo, normal, rah, pbrParams10,
                posX, posY, posZ, normX, normY, normZ, tanX, tanY, tanZ,
                u, v, foldAo, indices, outArgb
            )
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    // =========================================================================
    // PURE-KOTLIN PARITY FALLBACK IMPLEMENTATIONS (FOR JVM / ROBOLECTRIC TESTS)
    // =========================================================================

    private fun setIdentity(m: FloatArray, offset: Int) {
        for (i in 0 until 16) m[offset + i] = 0f
        m[offset] = 1f; m[offset + 5] = 1f; m[offset + 10] = 1f; m[offset + 15] = 1f
    }

    private fun fillIdentityPalette(palette: FloatArray, packDualQuat: Boolean) {
        for (i in 0 until SkeletonData.MAX_BONES) setIdentity(palette, i * 16)
        if (packDualQuat) {
            val packed = NativeMathBridge.packDualQuatPalette(palette, SkeletonData.MAX_BONES)
            System.arraycopy(packed, 0, palette, 0, min(palette.size, packed.size))
        }
    }

    private fun createTrsInto(
        px: Float, py: Float, pz: Float,
        rxDeg: Float, ryDeg: Float, rzDeg: Float,
        sx: Float, sy: Float, sz: Float,
        out: FloatArray, off: Int
    ) {
        val degToRad = (PI / 180.0).toFloat()
        val rx = rxDeg * degToRad; val ry = ryDeg * degToRad; val rz = rzDeg * degToRad
        val cx = cos(rx); val sX = sin(rx)
        val cy = cos(ry); val sY = sin(ry)
        val cz = cos(rz); val sZ = sin(rz)
        out[off + 0] = (cy * cz + sY * sX * sZ) * sx
        out[off + 1] = (cx * sZ) * sx
        out[off + 2] = (-sY * cz + cy * sX * sZ) * sx
        out[off + 3] = 0f
        out[off + 4] = (-cy * sZ + sY * sX * cz) * sy
        out[off + 5] = (cx * cz) * sy
        out[off + 6] = (sY * sZ + cy * sX * cz) * sy
        out[off + 7] = 0f
        out[off + 8] = (sY * cx) * sz
        out[off + 9] = (-sX) * sz
        out[off + 10] = (cy * cx) * sz
        out[off + 11] = 0f
        out[off + 12] = px; out[off + 13] = py; out[off + 14] = pz; out[off + 15] = 1f
    }

    private fun mulMat4Into(a: FloatArray, aOff: Int, b: FloatArray, bOff: Int, out: FloatArray, outOff: Int, tmp: FloatArray) {
        for (col in 0 until 4) {
            val b0 = b[bOff + col * 4]
            val b1 = b[bOff + col * 4 + 1]
            val b2 = b[bOff + col * 4 + 2]
            val b3 = b[bOff + col * 4 + 3]
            tmp[col * 4 + 0] = a[aOff + 0] * b0 + a[aOff + 4] * b1 + a[aOff + 8] * b2 + a[aOff + 12] * b3
            tmp[col * 4 + 1] = a[aOff + 1] * b0 + a[aOff + 5] * b1 + a[aOff + 9] * b2 + a[aOff + 13] * b3
            tmp[col * 4 + 2] = a[aOff + 2] * b0 + a[aOff + 6] * b1 + a[aOff + 10] * b2 + a[aOff + 14] * b3
            tmp[col * 4 + 3] = a[aOff + 3] * b0 + a[aOff + 7] * b1 + a[aOff + 11] * b2 + a[aOff + 15] * b3
        }
        System.arraycopy(tmp, 0, out, outOff, 16)
    }

    private fun evaluateFkKotlin(
        n: Int,
        parentIndices: IntArray,
        localOffsets: FloatArray,
        rotDeg: FloatArray,
        outWorld: FloatArray
    ) {
        val state = ByteArray(n)
        val local = FloatArray(16)
        val tmp = FloatArray(16)
        fun eval(i: Int) {
            if (i < 0 || i >= n || state[i] == 2.toByte()) return
            if (state[i] == 1.toByte()) {
                setIdentity(outWorld, i * 16)
                return
            }
            state[i] = 1
            val p = parentIndices[i]
            if (p in 0 until n && p != i) {
                eval(p)
                createTrsInto(
                    localOffsets[i * 3], localOffsets[i * 3 + 1], localOffsets[i * 3 + 2],
                    rotDeg[i * 3], rotDeg[i * 3 + 1], rotDeg[i * 3 + 2],
                    1f, 1f, 1f, local, 0
                )
                mulMat4Into(outWorld, p * 16, local, 0, outWorld, i * 16, tmp)
            } else {
                createTrsInto(
                    localOffsets[i * 3], localOffsets[i * 3 + 1], localOffsets[i * 3 + 2],
                    rotDeg[i * 3], rotDeg[i * 3 + 1], rotDeg[i * 3 + 2],
                    1f, 1f, 1f, outWorld, i * 16
                )
            }
            state[i] = 2
        }
        for (i in 0 until n) eval(i)
    }

    private fun mat4ToEulerDegYXZ(m: FloatArray): Vec3 {
        val radToDeg = (180.0 / PI).toFloat()
        val sinX = (-m[9]).coerceIn(-1f, 1f)
        val rx = asin(sinX)
        val cx = cos(rx)
        val ry: Float
        val rz: Float
        if (abs(cx) > 1e-4f) {
            ry = atan2(m[8], m[10])
            rz = atan2(m[1], m[5])
        } else {
            ry = atan2(-m[2], m[0])
            rz = 0f
        }
        return Vec3(rx * radToDeg, ry * radToDeg, rz * radToDeg)
    }

    private fun rotationAlignMat4(uRaw: Vec3, vRaw: Vec3): FloatArray {
        val out = Math3D.identity()
        val u = uRaw.normalized()
        val v = vRaw.normalized()
        val c = u.dot(v).coerceIn(-1f, 1f)
        if (c > 0.99999f) return out
        val axis: Vec3
        val angle: Float
        if (c < -0.99999f) {
            val ortho = if (abs(u.x) < 0.8f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
            axis = u.cross(ortho).normalized()
            angle = PI.toFloat()
        } else {
            axis = u.cross(v).normalized()
            angle = acos(c)
        }
        val s = sin(angle); val co = cos(angle); val t = 1f - co
        val x = axis.x; val y = axis.y; val z = axis.z
        out[0] = t * x * x + co;    out[4] = t * x * y - s * z; out[8] = t * x * z + s * y
        out[1] = t * x * y + s * z; out[5] = t * y * y + co;    out[9] = t * y * z - s * x
        out[2] = t * x * z - s * y; out[6] = t * y * z + s * x; out[10] = t * z * z + co
        return out
    }

    private fun extractWorldPoint(world: FloatArray, boneIdx: Int, localY: Float = 0f): Vec3 {
        val o = boneIdx * 16
        return Vec3(
            world[o + 4] * localY + world[o + 12],
            world[o + 5] * localY + world[o + 13],
            world[o + 6] * localY + world[o + 14]
        )
    }

    private fun applyBoneAlignKotlin(
        boneCount: Int,
        parentIndices: IntArray,
        localOffsets: FloatArray,
        poseRotDeg: FloatArray,
        poseWorld: FloatArray,
        boneIdx: Int,
        curDir: Vec3,
        desDir: Vec3
    ) {
        if (curDir.length() < 1e-5f || desDir.length() < 1e-5f) return
        val deltaW = rotationAlignMat4(curDir, desDir)
        val boneW = poseWorld.copyOfRange(boneIdx * 16, boneIdx * 16 + 16)
        val newW = Math3D.multiply(deltaW, boneW)
        val p = parentIndices[boneIdx]
        val localMat = if (p in 0 until boneCount && p != boneIdx) {
            val invP = Math3D.invert(poseWorld.copyOfRange(p * 16, p * 16 + 16))
            Math3D.multiply(invP, newW)
        } else {
            newW
        }
        val euler = mat4ToEulerDegYXZ(localMat)
        poseRotDeg[boneIdx * 3] = euler.x.coerceIn(-175f, 175f)
        poseRotDeg[boneIdx * 3 + 1] = euler.y.coerceIn(-175f, 175f)
        poseRotDeg[boneIdx * 3 + 2] = euler.z.coerceIn(-175f, 175f)
        evaluateFkKotlin(boneCount, parentIndices, localOffsets, poseRotDeg, poseWorld)
    }

    private fun evaluateSkeletonBatchKotlin(
        boneCount: Int,
        parentIndices: IntArray,
        localOffsets: FloatArray,
        restRotDeg: FloatArray,
        poseRotDeg: FloatArray,
        boneLengths: FloatArray,
        ikOpCount: Int,
        ikOpTypes: IntArray?,
        ikChainOffsets: IntArray?,
        ikChainLengths: IntArray?,
        ikChainIndices: IntArray?,
        ikTargetsWorld: FloatArray?,
        ikPolesAndParams: FloatArray?,
        packDualQuat: Boolean,
        outSkinPalette: FloatArray
    ): Int {
        val n = min(boneCount, SkeletonData.MAX_BONES)
        for (i in 0 until SkeletonData.MAX_BONES) setIdentity(outSkinPalette, i * 16)
        if (n <= 0) {
            if (packDualQuat) fillIdentityPalette(outSkinPalette, true)
            return 0
        }

        val restWorld = FloatArray(n * 16)
        val poseWorld = FloatArray(n * 16)
        evaluateFkKotlin(n, parentIndices, localOffsets, restRotDeg, restWorld)
        evaluateFkKotlin(n, parentIndices, localOffsets, poseRotDeg, poseWorld)

        if (ikOpCount > 0 && ikOpTypes != null && ikChainOffsets != null && ikChainLengths != null &&
            ikChainIndices != null && ikTargetsWorld != null && ikPolesAndParams != null
        ) {
            for (op in 0 until min(ikOpCount, 32)) {
                val off = ikChainOffsets[op]
                val len = ikChainLengths[op]
                if (off < 0 || len < 2 || off + len > ikChainIndices.size) continue
                val tgt = Vec3(ikTargetsWorld[op * 3], ikTargetsWorld[op * 3 + 1], ikTargetsWorld[op * 3 + 2])
                val pole = Vec3(ikPolesAndParams[op * 4], ikPolesAndParams[op * 4 + 1], ikPolesAndParams[op * 4 + 2])
                val inf = ikPolesAndParams[op * 4 + 3].coerceIn(0f, 1f)
                val type = ikOpTypes[op]
                if (type == IK_OP_TWO_BONE || type == IK_OP_FOOT_PIN) {
                    val b0 = ikChainIndices[off]
                    val b1 = ikChainIndices[off + 1]
                    if (b0 !in 0 until n || b1 !in 0 until n) continue
                    val p0 = extractWorldPoint(poseWorld, b0)
                    val p1 = extractWorldPoint(poseWorld, b1)
                    val p2 = if (len >= 3 && ikChainIndices[off + 2] in 0 until n) {
                        extractWorldPoint(poseWorld, ikChainIndices[off + 2])
                    } else {
                        extractWorldPoint(poseWorld, b1, max(0.12f, boneLengths[b1]))
                    }
                    val l1 = max(1e-4f, (p1 - p0).length())
                    val l2 = max(1e-4f, (p2 - p1).length())
                    val effTgt = p2 + (tgt - p2) * inf
                    val toT = effTgt - p0
                    val maxReach = (l1 + l2) * 0.999f
                    val minReach = max(0.01f, abs(l1 - l2) + 0.01f)
                    val d = toT.length().coerceIn(minReach, maxReach)
                    val dirT = toT.normalized()
                    val poleN = if (pole.length() > 1e-4f) pole.normalized() else Vec3(0f, 0f, 1f)
                    var bendAxis = poleN - dirT * poleN.dot(dirT)
                    if (bendAxis.length() < 1e-4f) {
                        val alt = if (abs(dirT.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
                        bendAxis = alt - dirT * alt.dot(dirT)
                    }
                    bendAxis = bendAxis.normalized()
                    val cosA = ((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-1f, 1f)
                    val sinA = sqrt(max(0f, 1f - cosA * cosA))
                    val desP1 = p0 + dirT * (l1 * cosA) + bendAxis * (l1 * sinA)
                    val desP2 = p0 + dirT * d

                    val cHead0 = extractWorldPoint(poseWorld, b0)
                    val cTail0 = extractWorldPoint(poseWorld, b1)
                    applyBoneAlignKotlin(n, parentIndices, localOffsets, poseRotDeg, poseWorld, b0, cTail0 - cHead0, desP1 - cHead0)

                    val cHead1 = extractWorldPoint(poseWorld, b1)
                    val cTail1 = if (len >= 3 && ikChainIndices[off + 2] in 0 until n) {
                        extractWorldPoint(poseWorld, ikChainIndices[off + 2])
                    } else {
                        extractWorldPoint(poseWorld, b1, l2)
                    }
                    applyBoneAlignKotlin(n, parentIndices, localOffsets, poseRotDeg, poseWorld, b1, cTail1 - cHead1, desP2 - cHead1)
                } else {
                    // 3-Bone Animal & FABRIK iterative reaching
                    val chainLen = min(len, 16)
                    val pts = Array(chainLen + 1) { Vec3.ZERO }
                    val segLen = FloatArray(chainLen)
                    var totalReach = 0f
                    var valid = true
                    for (k in 0 until chainLen) {
                        val b = ikChainIndices[off + k]
                        if (b !in 0 until n) { valid = false; break }
                        pts[k] = extractWorldPoint(poseWorld, b)
                    }
                    if (!valid) continue
                    val lastB = ikChainIndices[off + chainLen - 1]
                    val tipL = if (boneLengths[lastB] > 1e-4f) boneLengths[lastB] else 0.15f
                    pts[chainLen] = extractWorldPoint(poseWorld, lastB, tipL)
                    for (k in 0 until chainLen) {
                        segLen[k] = max(1e-4f, (pts[k + 1] - pts[k]).length())
                        totalReach += segLen[k]
                    }
                    val rootPos = pts[0]
                    val blendTarget = pts[chainLen] + (tgt - pts[chainLen]) * inf
                    if ((blendTarget - rootPos).length() >= totalReach * 0.999f) {
                        val dir = (blendTarget - rootPos).normalized()
                        for (k in 0 until chainLen) pts[k + 1] = pts[k] + dir * segLen[k]
                    } else {
                        for (iter in 0 until 10) {
                            if ((pts[chainLen] - blendTarget).length() < 1e-4f) break
                            pts[chainLen] = blendTarget
                            for (k in chainLen - 1 downTo 0) {
                                pts[k] = pts[k + 1] + (pts[k] - pts[k + 1]).normalized() * segLen[k]
                            }
                            pts[0] = rootPos
                            for (k in 0 until chainLen) {
                                pts[k + 1] = pts[k] + (pts[k + 1] - pts[k]).normalized() * segLen[k]
                            }
                        }
                    }
                    for (k in 0 until chainLen) {
                        val b = ikChainIndices[off + k]
                        val curHead = extractWorldPoint(poseWorld, b)
                        val curTail = if (k + 1 < chainLen) {
                            extractWorldPoint(poseWorld, ikChainIndices[off + k + 1])
                        } else {
                            extractWorldPoint(poseWorld, b, tipL)
                        }
                        applyBoneAlignKotlin(n, parentIndices, localOffsets, poseRotDeg, poseWorld, b, curTail - curHead, pts[k + 1] - pts[k])
                    }
                }
            }
        }

        val tmp = FloatArray(16)
        for (i in 0 until n) {
            val invBind = Math3D.invert(restWorld.copyOfRange(i * 16, i * 16 + 16))
            mulMat4Into(poseWorld, i * 16, invBind, 0, outSkinPalette, i * 16, tmp)
            var finite = true
            for (k in 0 until 16) {
                if (!outSkinPalette[i * 16 + k].isFinite()) { finite = false; break }
            }
            if (!finite) setIdentity(outSkinPalette, i * 16)
        }
        if (packDualQuat) {
            val packed = NativeMathBridge.packDualQuatPalette(outSkinPalette, SkeletonData.MAX_BONES)
            System.arraycopy(packed, 0, outSkinPalette, 0, min(outSkinPalette.size, packed.size))
        }
        return n
    }

    private fun buildKotlinBvh(vertices: FloatArray, indices: IntArray): Pair<ArrayList<KotlinBvhNode>, IntArray> {
        val vCount = vertices.size / 3
        val tCount = indices.size / 3
        val triOrder = IntArray(tCount) { it }
        val centroids = FloatArray(tCount * 3)
        for (t in 0 until tCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 in 0 until vCount && i1 in 0 until vCount && i2 in 0 until vCount) {
                centroids[t * 3] = (vertices[i0 * 3] + vertices[i1 * 3] + vertices[i2 * 3]) / 3f
                centroids[t * 3 + 1] = (vertices[i0 * 3 + 1] + vertices[i1 * 3 + 1] + vertices[i2 * 3 + 1]) / 3f
                centroids[t * 3 + 2] = (vertices[i0 * 3 + 2] + vertices[i1 * 3 + 2] + vertices[i2 * 3 + 2]) / 3f
            }
        }
        val nodes = ArrayList<KotlinBvhNode>(tCount * 2)
        nodes.add(KotlinBvhNode(leftFirst = 0, count = tCount))

        fun updateBounds(nodeIdx: Int) {
            val node = nodes[nodeIdx]
            var mnX = Float.POSITIVE_INFINITY; var mnY = mnX; var mnZ = mnX
            var mxX = Float.NEGATIVE_INFINITY; var mxY = mxX; var mxZ = mxX
            for (k in 0 until node.count) {
                val t = triOrder[node.leftFirst + k]
                for (c in 0 until 3) {
                    val vi = indices[t * 3 + c]
                    if (vi !in 0 until vCount) continue
                    val x = vertices[vi * 3]; val y = vertices[vi * 3 + 1]; val z = vertices[vi * 3 + 2]
                    if (x < mnX) mnX = x; if (x > mxX) mxX = x
                    if (y < mnY) mnY = y; if (y > mxY) mxY = y
                    if (z < mnZ) mnZ = z; if (z > mxZ) mxZ = z
                }
            }
            node.minX = mnX; node.minY = mnY; node.minZ = mnZ
            node.maxX = mxX; node.maxY = mxY; node.maxZ = mxZ
        }

        fun subdivide(nodeIdx: Int) {
            val cur = nodes[nodeIdx]
            if (cur.count <= 4) return
            val ex = cur.maxX - cur.minX; val ey = cur.maxY - cur.minY; val ez = cur.maxZ - cur.minZ
            val axis = when {
                ez > ex && ez > ey -> 2
                ey > ex -> 1
                else -> 0
            }
            val splitPos = when (axis) {
                0 -> cur.minX + ex * 0.5f
                1 -> cur.minY + ey * 0.5f
                else -> cur.minZ + ez * 0.5f
            }
            var i = cur.leftFirst
            var j = cur.leftFirst + cur.count - 1
            while (i <= j) {
                if (centroids[triOrder[i] * 3 + axis] < splitPos) {
                    i++
                } else {
                    val tmp = triOrder[i]; triOrder[i] = triOrder[j]; triOrder[j] = tmp
                    j--
                }
            }
            var leftCount = i - cur.leftFirst
            if (leftCount == 0 || leftCount == cur.count) {
                leftCount = cur.count / 2
                if (leftCount == 0) return
            }
            val leftChild = nodes.size
            nodes.add(KotlinBvhNode(leftFirst = cur.leftFirst, count = leftCount))
            nodes.add(KotlinBvhNode(leftFirst = cur.leftFirst + leftCount, count = cur.count - leftCount))
            cur.leftFirst = leftChild
            cur.count = 0
            updateBounds(leftChild)
            updateBounds(leftChild + 1)
            subdivide(leftChild)
            subdivide(leftChild + 1)
        }

        updateBounds(0)
        subdivide(0)
        return nodes to triOrder
    }

    private fun raycastKotlinBvh(
        cached: CachedMeshBvh,
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        outHit5: FloatArray
    ): Boolean {
        val nodes = cached.kotlinNodes ?: return false
        val triOrder = cached.kotlinTriOrder ?: return false
        val verts = cached.vertices
        val idx = cached.indices
        val vCount = verts.size / 3
        if (nodes.isEmpty()) return false

        val invDx = if (abs(dx) > 1e-8f) 1f / dx else 1e30f
        val invDy = if (abs(dy) > 1e-8f) 1f / dy else 1e30f
        val invDz = if (abs(dz) > 1e-8f) 1f / dz else 1e30f

        fun hitAabb(n: KotlinBvhNode, bestT: Float): Float {
            val tx1 = (n.minX - ox) * invDx; val tx2 = (n.maxX - ox) * invDx
            var tmin = min(tx1, tx2); var tmax = max(tx1, tx2)
            val ty1 = (n.minY - oy) * invDy; val ty2 = (n.maxY - oy) * invDy
            tmin = max(tmin, min(ty1, ty2)); tmax = min(tmax, max(ty1, ty2))
            val tz1 = (n.minZ - oz) * invDz; val tz2 = (n.maxZ - oz) * invDz
            tmin = max(tmin, min(tz1, tz2)); tmax = min(tmax, max(tz1, tz2))
            return if (tmax >= max(0f, tmin) && tmin < bestT) tmin else Float.POSITIVE_INFINITY
        }

        var bestT = Float.POSITIVE_INFINITY
        var bestTri = -1
        var bestU = 0f
        var bestV = 0f
        val stack = IntArray(64)
        var sp = 0
        if (hitAabb(nodes[0], bestT).isFinite()) stack[sp++] = 0

        while (sp > 0) {
            val node = nodes[stack[--sp]]
            if (node.count > 0) {
                for (k in 0 until node.count) {
                    val tIdx = triOrder[node.leftFirst + k]
                    val i0 = idx[tIdx * 3]; val i1 = idx[tIdx * 3 + 1]; val i2 = idx[tIdx * 3 + 2]
                    if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
                    val v0x = verts[i0 * 3]; val v0y = verts[i0 * 3 + 1]; val v0z = verts[i0 * 3 + 2]
                    val e1x = verts[i1 * 3] - v0x; val e1y = verts[i1 * 3 + 1] - v0y; val e1z = verts[i1 * 3 + 2] - v0z
                    val e2x = verts[i2 * 3] - v0x; val e2y = verts[i2 * 3 + 1] - v0y; val e2z = verts[i2 * 3 + 2] - v0z
                    val px = dy * e2z - dz * e2y; val py = dz * e2x - dx * e2z; val pz = dx * e2y - dy * e2x
                    val det = e1x * px + e1y * py + e1z * pz
                    if (abs(det) < 1e-6f) continue
                    val invDet = 1f / det
                    val tx = ox - v0x; val ty = oy - v0y; val tz = oz - v0z
                    val bu = (tx * px + ty * py + tz * pz) * invDet
                    if (bu < 0f || bu > 1f) continue
                    val qx = ty * e1z - tz * e1y; val qy = tz * e1x - tx * e1z; val qz = tx * e1y - ty * e1x
                    val bv = (dx * qx + dy * qy + dz * qz) * invDet
                    if (bv < 0f || bu + bv > 1f) continue
                    val tHit = (e2x * qx + e2y * qy + e2z * qz) * invDet
                    if (tHit > 1e-4f && tHit < bestT) {
                        bestT = tHit; bestTri = tIdx; bestU = bu; bestV = bv
                    }
                }
            } else {
                var left = node.leftFirst
                var right = left + 1
                var dL = hitAabb(nodes[left], bestT)
                var dR = hitAabb(nodes[right], bestT)
                if (dL > dR) {
                    val tI = left; left = right; right = tI
                    val tD = dL; dL = dR; dR = tD
                }
                if (dR.isFinite() && sp < 63) stack[sp++] = right
                if (dL.isFinite() && sp < 63) stack[sp++] = left
            }
        }

        if (bestTri >= 0 && bestT.isFinite()) {
            outHit5[0] = bestT; outHit5[1] = bestTri.toFloat(); outHit5[2] = bestU; outHit5[3] = bestV; outHit5[4] = 1f
            return true
        }
        outHit5[0] = 0f; outHit5[1] = -1f; outHit5[2] = 0f; outHit5[3] = 0f; outHit5[4] = 0f
        return false
    }

    private fun applyWeightPaintBatchKotlin(
        verts: FloatArray,
        vCount: Int,
        jointIndices: IntArray,
        jointWeights: FloatArray,
        boneIndex: Int,
        brushType: Int,
        center: Vec3,
        radius: Float,
        strength: Float,
        targetWeight: Float,
        autoNormalize: Boolean,
        dragDir: Vec3,
        strokeStart: Vec3
    ): Int {
        val r = max(0.01f, radius)
        val rSq = r * r
        val str = strength.coerceIn(0.01f, 1f)
        val tgt = targetWeight.coerceIn(0f, 1f)
        val gx = center.x - strokeStart.x; val gy = center.y - strokeStart.y; val gz = center.z - strokeStart.z
        val gLenSq = max(gx * gx + gy * gy + gz * gz, 1e-5f)
        val nDir = if (dragDir.length() > 1e-4f) dragDir.normalized() else Vec3(0f, 1f, 0f)

        val origW = if (brushType == WEIGHT_BRUSH_BLUR || brushType == WEIGHT_BRUSH_SMEAR) {
            FloatArray(vCount) { vi ->
                var s = 0f
                for (k in 0 until 4) if (jointIndices[vi * 4 + k] == boneIndex) s += jointWeights[vi * 4 + k]
                s
            }
        } else null

        var affected = 0
        for (i in 0 until vCount) {
            val vx = verts[i * 3]; val vy = verts[i * 3 + 1]; val vz = verts[i * 3 + 2]
            val dx = vx - center.x; val dy = vy - center.y; val dz = vz - center.z
            val d2 = dx * dx + dy * dy + dz * dz
            if (d2 > rSq) continue
            val u = 1f - sqrt(d2) / r
            val alpha = (u * u * (3f - 2f * u) * str).coerceIn(0f, 1f)
            if (alpha <= 1e-4f) continue

            val base = i * 4
            var curW = 0f; var slot = -1; var minSlot = 0; var minSlotW = jointWeights[base]
            for (s in 0 until 4) {
                if (jointIndices[base + s] == boneIndex) {
                    curW += jointWeights[base + s]
                    if (slot < 0) slot = s
                }
                if (jointWeights[base + s] < minSlotW) {
                    minSlotW = jointWeights[base + s]; minSlot = s
                }
            }
            var desired = when (brushType) {
                WEIGHT_BRUSH_DRAW -> curW + (tgt - curW) * alpha
                WEIGHT_BRUSH_SUBTRACT -> curW * (1f - alpha)
                WEIGHT_BRUSH_BLUR -> {
                    var sumW = origW!![i]; var cnt = 1f
                    val nRadSq = (r * 0.45f) * (r * 0.45f)
                    for (k in max(0, i - 64)..min(vCount - 1, i + 64)) {
                        if (k == i) continue
                        val ex = verts[k * 3] - vx; val ey = verts[k * 3 + 1] - vy; val ez = verts[k * 3 + 2] - vz
                        if (ex * ex + ey * ey + ez * ez <= nRadSq) { sumW += origW[k]; cnt += 1f }
                    }
                    curW + (sumW / cnt - curW) * alpha
                }
                WEIGHT_BRUSH_SMEAR -> {
                    val px = vx - nDir.x * (r * 0.25f); val py = vy - nDir.y * (r * 0.25f); val pz = vz - nDir.z * (r * 0.25f)
                    var bestD2 = Float.POSITIVE_INFINITY; var srcW = origW!![i]
                    for (k in max(0, i - 96)..min(vCount - 1, i + 96)) {
                        val ex = verts[k * 3] - px; val ey = verts[k * 3 + 1] - py; val ez = verts[k * 3 + 2] - pz
                        val ed2 = ex * ex + ey * ey + ez * ez
                        if (ed2 < bestD2) { bestD2 = ed2; srcW = origW[k] }
                    }
                    curW + (srcW - curW) * alpha
                }
                else -> {
                    val proj = ((vx - strokeStart.x) * gx + (vy - strokeStart.y) * gy + (vz - strokeStart.z) * gz) / gLenSq
                    val gTarget = proj.coerceIn(0f, 1f) * tgt
                    curW + (gTarget - curW) * alpha
                }
            }.coerceIn(0f, 1f)

            val useSlot = if (slot >= 0) slot else minSlot
            jointIndices[base + useSlot] = boneIndex
            jointWeights[base + useSlot] = desired
            if (autoNormalize) {
                var otherSum = 0f
                for (s in 0 until 4) if (s != useSlot) otherSum += max(0f, jointWeights[base + s])
                val rem = max(0f, 1f - desired)
                if (otherSum > 1e-5f) {
                    val scale = rem / otherSum
                    for (s in 0 until 4) if (s != useSlot) jointWeights[base + s] = max(0f, jointWeights[base + s] * scale)
                } else if (rem > 1e-5f) {
                    val fallback = if (useSlot == 0) 1 else 0
                    jointWeights[base + fallback] = rem
                }
                val total = jointWeights[base] + jointWeights[base + 1] + jointWeights[base + 2] + jointWeights[base + 3]
                if (total > 1e-5f) {
                    val inv = 1f / total
                    for (s in 0 until 4) jointWeights[base + s] *= inv
                } else {
                    jointIndices[base] = boneIndex; jointWeights[base] = 1f
                    jointWeights[base + 1] = 0f; jointWeights[base + 2] = 0f; jointWeights[base + 3] = 0f
                }
            }
            affected++
        }
        return affected
    }

    private fun applyTexturePaintBatchKotlin(
        pixels: IntArray,
        mask: ByteArray,
        size: Int,
        centerU: Float, centerV: Float,
        radiusPx: Float, strength: Float, hardness: Float,
        brushType: Int, targetRgb: Int,
        smearDx: Float, smearDy: Float,
        cloneOffX: Int, cloneOffY: Int,
        outDirtyRect4: IntArray
    ): Int {
        val cx = centerU.coerceIn(0f, 1f) * (size - 1)
        val cy = centerV.coerceIn(0f, 1f) * (size - 1)
        val str = strength.coerceIn(0.05f, 1f)
        val hard = hardness.coerceIn(0.05f, 1f)
        val r = max(1f, radiusPx)
        val rInt = ceil(r).toInt().coerceAtLeast(1)
        val minX = (floor(cx).toInt() - rInt).coerceIn(0, size - 1)
        val maxX = (ceil(cx).toInt() + rInt).coerceIn(0, size - 1)
        val minY = (floor(cy).toInt() - rInt).coerceIn(0, size - 1)
        val maxY = (ceil(cy).toInt() + rInt).coerceIn(0, size - 1)
        val tr = (targetRgb ushr 16) and 0xFF
        val tg = (targetRgb ushr 8) and 0xFF
        val tb = targetRgb and 0xFF
        val src = if (brushType == TEX_BRUSH_BLUR || brushType == TEX_BRUSH_SMEAR || brushType == TEX_BRUSH_CLONE) {
            pixels.copyOf()
        } else pixels

        var modified = 0
        for (py in minY..maxY) {
            val dy = py - cy
            val row = py * size
            for (px in minX..maxX) {
                val dx = px - cx
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > r) continue
                val normD = dist / r
                val falloff = if (normD <= hard) 1f else {
                    val t = ((normD - hard) / max(1e-4f, 1f - hard)).coerceIn(0f, 1f)
                    1f - t * t * (3f - 2f * t)
                }
                val alpha = (falloff * str).coerceIn(0f, 1f)
                if (alpha <= 0.002f) continue
                val idx = row + px
                if (brushType == TEX_BRUSH_MASK) {
                    val curM = mask[idx].toInt() and 0xFF
                    mask[idx] = (curM + (alpha * 255f).roundToInt()).coerceIn(0, 255).toByte()
                    val orig = pixels[idx]
                    val or_ = (orig ushr 16) and 0xFF; val og = (orig ushr 8) and 0xFF; val ob = orig and 0xFF
                    val tintA = alpha * 0.28f
                    val nr = (or_ * (1f - tintA) + 45f * tintA).roundToInt().coerceIn(0, 255)
                    val ng = (og * (1f - tintA) + 40f * tintA).roundToInt().coerceIn(0, 255)
                    val nb = (ob * (1f - tintA) + 75f * tintA).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    modified++
                    continue
                }
                val maskVal = (mask[idx].toInt() and 0xFF) / 255f
                val effAlpha = alpha * (1f - maskVal)
                if (effAlpha <= 0.002f) continue
                val dst = pixels[idx]
                val dr = (dst ushr 16) and 0xFF; val dg = (dst ushr 8) and 0xFF; val db = dst and 0xFF
                var sr = tr; var sg = tg; var sb = tb
                when (brushType) {
                    TEX_BRUSH_BLUR -> {
                        var sumR = 0; var sumG = 0; var sumB = 0
                        for (oy in -1..1) for (ox in -1..1) {
                            val sp = src[(py + oy).coerceIn(0, size - 1) * size + (px + ox).coerceIn(0, size - 1)]
                            sumR += (sp ushr 16) and 0xFF; sumG += (sp ushr 8) and 0xFF; sumB += sp and 0xFF
                        }
                        sr = sumR / 9; sg = sumG / 9; sb = sumB / 9
                    }
                    TEX_BRUSH_SMEAR -> {
                        val stepX = if (abs(smearDx) > 0.1f) smearDx.coerceIn(-r * 0.5f, r * 0.5f) else 2f
                        val stepY = if (abs(smearDy) > 0.1f) smearDy.coerceIn(-r * 0.5f, r * 0.5f) else 0f
                        val sp = src[(py - stepY).roundToInt().coerceIn(0, size - 1) * size + (px - stepX).roundToInt().coerceIn(0, size - 1)]
                        sr = (sp ushr 16) and 0xFF; sg = (sp ushr 8) and 0xFF; sb = sp and 0xFF
                    }
                    TEX_BRUSH_CLONE -> {
                        val sp = src[(py + cloneOffY).coerceIn(0, size - 1) * size + (px + cloneOffX).coerceIn(0, size - 1)]
                        sr = (sp ushr 16) and 0xFF; sg = (sp ushr 8) and 0xFF; sb = sp and 0xFF
                    }
                }
                val nr = (dr * (1f - effAlpha) + sr * effAlpha).roundToInt().coerceIn(0, 255)
                val ng = (dg * (1f - effAlpha) + sg * effAlpha).roundToInt().coerceIn(0, 255)
                val nb = (db * (1f - effAlpha) + sb * effAlpha).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                modified++
            }
        }
        if (outDirtyRect4.size >= 4) {
            outDirtyRect4[0] = minX; outDirtyRect4[1] = minY; outDirtyRect4[2] = maxX; outDirtyRect4[3] = maxY
        }
        return modified
    }

    private fun applyProportionalEditBatchKotlin(
        verts: FloatArray,
        vCount: Int,
        seedMask: ByteArray,
        allowedMask: ByteArray?,
        mirrorAllowedMask: ByteArray?,
        pivot: Vec3,
        delta: Vec3,
        radius: Float,
        falloff: ProportionalFalloff,
        enabled: Boolean,
        mirrorX: Boolean,
        outVerts: FloatArray
    ): Int {
        val rad = max(1e-4f, radius)
        val mPivX = -pivot.x
        var moved = 0
        for (i in 0 until vCount) {
            val px = verts[i * 3]; val py = verts[i * 3 + 1]; val pz = verts[i * 3 + 2]
            var dx = 0f; var dy = 0f; var dz = 0f
            var primaryW = 0f
            if (seedMask[i].toInt() != 0) {
                primaryW = 1f
            } else if (enabled && (allowedMask == null || allowedMask[i].toInt() != 0)) {
                val ex = px - pivot.x; val ey = py - pivot.y; val ez = pz - pivot.z
                primaryW = ProportionalAndMeshEditEngine.evaluateFalloff(sqrt(ex * ex + ey * ey + ez * ez), rad, falloff)
            }
            if (primaryW > 0f) { dx += delta.x * primaryW; dy += delta.y * primaryW; dz += delta.z * primaryW }
            if (mirrorX && (mirrorAllowedMask == null || mirrorAllowedMask[i].toInt() != 0)) {
                val ex = px - mPivX; val ey = py - pivot.y; val ez = pz - pivot.z
                val mDist = sqrt(ex * ex + ey * ey + ez * ez)
                val mw = if (enabled) ProportionalAndMeshEditEngine.evaluateFalloff(mDist, rad, falloff) else if (mDist < 0.02f) 1f else 0f
                val effMw = if (abs(px) < 1e-3f) 0f else mw * (1f - primaryW)
                if (effMw > 0f) { dx += (-delta.x) * effMw; dy += delta.y * effMw; dz += delta.z * effMw }
            }
            outVerts[i * 3] = px + dx; outVerts[i * 3 + 1] = py + dy; outVerts[i * 3 + 2] = pz + dz
            if (dx != 0f || dy != 0f || dz != 0f) moved++
        }
        return moved
    }

    private fun batchTransformAndCullKotlin(
        count: Int,
        parentIndices: IntArray?,
        positions: FloatArray,
        rotationsDeg: FloatArray,
        scales: FloatArray,
        localBoundsMinMax: FloatArray,
        frustumPlanes24: FloatArray,
        outWorldMatrices: FloatArray,
        outVisible: ByteArray
    ): Int {
        val state = ByteArray(count)
        val local = FloatArray(16)
        val tmp = FloatArray(16)
        fun evalNode(i: Int) {
            if (state[i] == 2.toByte()) return
            if (state[i] == 1.toByte()) { setIdentity(outWorldMatrices, i * 16); return }
            state[i] = 1
            val p = if (parentIndices != null) parentIndices[i] else -1
            if (p in 0 until count && p != i) {
                evalNode(p)
                createTrsInto(
                    positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2],
                    rotationsDeg[i * 3], rotationsDeg[i * 3 + 1], rotationsDeg[i * 3 + 2],
                    scales[i * 3], scales[i * 3 + 1], scales[i * 3 + 2], local, 0
                )
                mulMat4Into(outWorldMatrices, p * 16, local, 0, outWorldMatrices, i * 16, tmp)
            } else {
                createTrsInto(
                    positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2],
                    rotationsDeg[i * 3], rotationsDeg[i * 3 + 1], rotationsDeg[i * 3 + 2],
                    scales[i * 3], scales[i * 3 + 1], scales[i * 3 + 2], outWorldMatrices, i * 16
                )
            }
            state[i] = 2
        }

        var visibleCount = 0
        for (i in 0 until count) {
            evalNode(i)
            val o = i * 16
            val bOff = i * 6
            val minX = localBoundsMinMax[bOff]; val minY = localBoundsMinMax[bOff + 1]; val minZ = localBoundsMinMax[bOff + 2]
            val maxX = localBoundsMinMax[bOff + 3]; val maxY = localBoundsMinMax[bOff + 4]; val maxZ = localBoundsMinMax[bOff + 5]
            val lcx = (minX + maxX) * 0.5f; val lcy = (minY + maxY) * 0.5f; val lcz = (minZ + maxZ) * 0.5f
            val hx = (maxX - minX) * 0.5f; val hy = (maxY - minY) * 0.5f; val hz = (maxZ - minZ) * 0.5f

            val wcx = outWorldMatrices[o] * lcx + outWorldMatrices[o + 4] * lcy + outWorldMatrices[o + 8] * lcz + outWorldMatrices[o + 12]
            val wcy = outWorldMatrices[o + 1] * lcx + outWorldMatrices[o + 5] * lcy + outWorldMatrices[o + 9] * lcz + outWorldMatrices[o + 13]
            val wcz = outWorldMatrices[o + 2] * lcx + outWorldMatrices[o + 6] * lcy + outWorldMatrices[o + 10] * lcz + outWorldMatrices[o + 14]
            val ex = abs(outWorldMatrices[o]) * hx + abs(outWorldMatrices[o + 4]) * hy + abs(outWorldMatrices[o + 8]) * hz + 0.05f
            val ey = abs(outWorldMatrices[o + 1]) * hx + abs(outWorldMatrices[o + 5]) * hy + abs(outWorldMatrices[o + 9]) * hz + 0.05f
            val ez = abs(outWorldMatrices[o + 2]) * hx + abs(outWorldMatrices[o + 6]) * hy + abs(outWorldMatrices[o + 10]) * hz + 0.05f

            val aMinX = wcx - ex; val aMaxX = wcx + ex
            val aMinY = wcy - ey; val aMaxY = wcy + ey
            val aMinZ = wcz - ez; val aMaxZ = wcz + ez
            var vis = true
            for (p in 0 until 6) {
                val nx = frustumPlanes24[p * 4]; val ny = frustumPlanes24[p * 4 + 1]
                val nz = frustumPlanes24[p * 4 + 2]; val d = frustumPlanes24[p * 4 + 3]
                val pvx = if (nx >= 0f) aMaxX else aMinX
                val pvy = if (ny >= 0f) aMaxY else aMinY
                val pvz = if (nz >= 0f) aMaxZ else aMinZ
                if (nx * pvx + ny * pvy + nz * pvz + d < 0f) {
                    vis = false; break
                }
            }
            outVisible[i] = if (vis) 1 else 0
            if (vis) visibleCount++
        }
        return visibleCount
    }
}
