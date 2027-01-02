package com.example.engine.filament

import android.util.Log
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.CameraPreset
import com.example.engine.model.LightType
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.SkinningBuffer
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

enum class FilamentBufferAction {
    SKIP_UNCHANGED,
    REUSE_IN_PLACE,
    REBUILD_BUFFERS
}

/**
 * Dirty-hash incremental scene synchronizer from DraftRig's [SceneDocument] to Google Filament 1.82.0.
 *
 * Key guarantees:
 * - Zero redundant uploads: transform-only dirty fast-path updates only `TransformManager`.
 * - In-place `VertexBuffer.setBufferAt(...)` updates when vertex & index counts match.
 * - Strict triangle index bounds sanitization (`#10521`) BEFORE `IndexBuffer` or `SurfaceOrientation`.
 * - GPU `SkinningBuffer` support (up to 255 bones) + `MorphTargetBuffer` eligibility helpers with safe CPU fallback.
 * - Exact camera & light synchronization aligned 1:1 with [SceneViewportPicker].
 */
class FilamentSceneSync {

    companion object {
        private const val TAG = "FilamentSceneSync"
        const val MAX_GPU_BONES = 255
        const val MAX_GPU_MORPH_TARGETS = 4

        /**
         * Pure, unit-testable triangle index bounds & degenerate sanitizer (`#10521`).
         * Drops any triangle referencing a negative index, out-of-range index (`>= vertexCount`),
         * or degenerate duplicate vertex (`a == b || b == c || a == c`).
         */
        fun sanitizeTriangles(vertexCount: Int, rawIndices: IntArray): IntArray {
            if (vertexCount <= 2 || rawIndices.size < 3) return IntArray(0)
            val triCount = rawIndices.size / 3
            val temp = IntArray(triCount * 3)
            var outIdx = 0
            for (t in 0 until triCount) {
                val base = t * 3
                val a = rawIndices[base]
                val b = rawIndices[base + 1]
                val c = rawIndices[base + 2]
                if (a < 0 || b < 0 || c < 0) continue
                if (a >= vertexCount || b >= vertexCount || c >= vertexCount) continue
                if (a == b || b == c || a == c) continue
                temp[outIdx++] = a
                temp[outIdx++] = b
                temp[outIdx++] = c
            }
            return if (outIdx == temp.size) temp else temp.copyOf(outIdx)
        }

        /**
         * Pure, unit-testable buffer update classifier for incremental scene syncing.
         */
        fun classifyBufferUpdate(
            prevVersion: Long,
            prevVertexCount: Int,
            prevIndexCount: Int,
            newVersion: Long,
            newVertexCount: Int,
            newIndexCount: Int
        ): FilamentBufferAction {
            if (prevVersion == newVersion && prevVertexCount == newVertexCount && prevIndexCount == newIndexCount) {
                return FilamentBufferAction.SKIP_UNCHANGED
            }
            if (prevVertexCount == newVertexCount && prevIndexCount == newIndexCount && newVertexCount > 0 && newIndexCount > 0) {
                return FilamentBufferAction.REUSE_IN_PLACE
            }
            return FilamentBufferAction.REBUILD_BUFFERS
        }

        /**
         * Pure, unit-testable GPU skinning eligibility check (Filament supports up to 255 bones per buffer).
         */
        fun isGpuSkinningEligible(
            boneCount: Int,
            jointIndicesSize: Int,
            jointWeightsSize: Int,
            vertexCount: Int
        ): Boolean {
            if (vertexCount <= 0 || boneCount !in 1..MAX_GPU_BONES) return false
            val required = vertexCount * 4
            return jointIndicesSize >= required && jointWeightsSize >= required
        }

        /**
         * Pure, unit-testable GPU morph target eligibility check.
         */
        fun isGpuMorphEligible(targetCount: Int, vertexCount: Int): Boolean {
            return targetCount in 1..MAX_GPU_MORPH_TARGETS && vertexCount > 0
        }

        /**
         * Pure, unit-testable helper that converts per-vertex sRGB float triplets into
         * linear-space normalized `UBYTE4` bytes so Filament PBR shaders and Ubershader
         * render accurate, un-washed-out colors with zero per-fragment ALU overhead.
         */
        fun packLinearUbyte4ColorBuffer(colors: FloatArray, vCount: Int): ByteBuffer {
            val safeCount = vCount.coerceAtLeast(0)
            val byteLen = safeCount * 4
            val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
            for (i in 0 until safeCount) {
                val base = i * 3
                val r = if (base < colors.size) {
                    (FilamentMaterialLibrary.srgbChannelToLinear(colors[base]) * 255f).toInt().coerceIn(0, 255).toByte()
                } else {
                    0xFF.toByte()
                }
                val g = if (base + 1 < colors.size) {
                    (FilamentMaterialLibrary.srgbChannelToLinear(colors[base + 1]) * 255f).toInt().coerceIn(0, 255).toByte()
                } else {
                    0xFF.toByte()
                }
                val b = if (base + 2 < colors.size) {
                    (FilamentMaterialLibrary.srgbChannelToLinear(colors[base + 2]) * 255f).toInt().coerceIn(0, 255).toByte()
                } else {
                    0xFF.toByte()
                }
                buf.put(r).put(g).put(b).put(0xFF.toByte())
            }
            buf.position(0)
            buf.limit(byteLen)
            return buf
        }

        /**
         * Pure, unit-testable orthographic half-extents `(halfW, halfH)` matching
         * [SceneViewportPicker] 1:1 so raycasting, gizmos, and Filament rendering align identically.
         */
        fun computeOrthoHalfExtents(distance: Float, aspect: Float): Pair<Double, Double> {
            val dist = distance.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
            val safeAspect = aspect.coerceIn(0.25f, 4.0f)
            val halfH = (dist * SceneViewportPicker.ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.06f)
            val halfW = halfH * safeAspect
            return halfW.toDouble() to halfH.toDouble()
        }

        /**
         * Quality-tier shadow configuration for user-authored `LightType.DIRECTIONAL` lights.
         */
        data class DirectionalShadowConfig(
            val mapSize: Int,
            val shadowCascades: Int,
            val screenSpaceContactShadows: Boolean
        )

        fun computeDirectionalShadowConfig(preset: FilamentQualityPreset): DirectionalShadowConfig =
            when (preset) {
                FilamentQualityPreset.PERFORMANCE -> DirectionalShadowConfig(
                    mapSize = 1024,
                    shadowCascades = 1,
                    screenSpaceContactShadows = false
                )
                FilamentQualityPreset.BALANCED -> DirectionalShadowConfig(
                    mapSize = 1024,
                    shadowCascades = 2,
                    screenSpaceContactShadows = false
                )
                FilamentQualityPreset.CINEMA -> DirectionalShadowConfig(
                    mapSize = 2048,
                    shadowCascades = 2,
                    screenSpaceContactShadows = true
                )
            }

        fun computeTransformHash(matrix: FloatArray): Int {
            var h = 17
            for (v in matrix) {
                h = 31 * h + java.lang.Float.floatToIntBits(v)
            }
            return h
        }

        /**
         * Computes a camera-facing column-major 4x4 billboard matrix for a `MEDIA_PLANE` node
         * preserving exact world position `(px, py, pz)` and column scales `(sx, sy, sz)`.
         * Guards overhead collinearity (`|dot(worldUp, forward)| > 0.995`) with zero `NaN`.
         */
        fun computeBillboardWorldMatrix(
            baseWorldMatrix: FloatArray,
            cameraPos: Vec3
        ): FloatArray {
            val px = if (baseWorldMatrix[12].isFinite()) baseWorldMatrix[12] else 0f
            val py = if (baseWorldMatrix[13].isFinite()) baseWorldMatrix[13] else 0f
            val pz = if (baseWorldMatrix[14].isFinite()) baseWorldMatrix[14] else 0f

            val sx = kotlin.math.sqrt(
                baseWorldMatrix[0] * baseWorldMatrix[0] +
                    baseWorldMatrix[1] * baseWorldMatrix[1] +
                    baseWorldMatrix[2] * baseWorldMatrix[2]
            ).let { if (it.isFinite() && it > 1e-4f) it else 1f }
            val sy = kotlin.math.sqrt(
                baseWorldMatrix[4] * baseWorldMatrix[4] +
                    baseWorldMatrix[5] * baseWorldMatrix[5] +
                    baseWorldMatrix[6] * baseWorldMatrix[6]
            ).let { if (it.isFinite() && it > 1e-4f) it else 1f }
            val sz = kotlin.math.sqrt(
                baseWorldMatrix[8] * baseWorldMatrix[8] +
                    baseWorldMatrix[9] * baseWorldMatrix[9] +
                    baseWorldMatrix[10] * baseWorldMatrix[10]
            ).let { if (it.isFinite() && it > 1e-4f) it else 1f }

            val dfx = cameraPos.x - px
            val dfy = cameraPos.y - py
            val dfz = cameraPos.z - pz
            val fLen = kotlin.math.sqrt(dfx * dfx + dfy * dfy + dfz * dfz)
            val fx: Float; val fy: Float; val fz: Float
            if (fLen.isFinite() && fLen > 1e-4f) {
                fx = dfx / fLen; fy = dfy / fLen; fz = dfz / fLen
            } else {
                fx = 0f; fy = 0f; fz = 1f
            }

            // World up fallback when camera looks straight down/up
            val wux: Float; val wuy: Float; val wuz: Float
            if (kotlin.math.abs(fy) > 0.995f) {
                wux = 0f; wuy = 0f; wuz = -1f
            } else {
                wux = 0f; wuy = 1f; wuz = 0f
            }
            // right = normalize(cross(worldUp, forward))
            var rx = wuy * fz - wuz * fy
            var ry = wuz * fx - wux * fz
            var rz = wux * fy - wuy * fx
            val rLen = kotlin.math.sqrt(rx * rx + ry * ry + rz * rz)
            if (rLen.isFinite() && rLen > 1e-4f) {
                rx /= rLen; ry /= rLen; rz /= rLen
            } else {
                rx = 1f; ry = 0f; rz = 0f
            }
            // up = cross(forward, right)
            val ux = fy * rz - fz * ry
            val uy = fz * rx - fx * rz
            val uz = fx * ry - fy * rx

            return floatArrayOf(
                rx * sx, ry * sx, rz * sx, 0f,
                ux * sy, uy * sy, uz * sy, 0f,
                fx * sz, fy * sz, fz * sz, 0f,
                px, py, pz, 1f
            )
        }

        fun computeMaterialHash(node: SceneNode, shadingMode: ShadingMode, matGen: Int): Int {
            val m = node.material
            var h = shadingMode.ordinal
            h = 31 * h + matGen
            h = 31 * h + m.baseColor.hashCode()
            h = 31 * h + m.roughness.toBits()
            h = 31 * h + m.metallic.toBits()
            h = 31 * h + m.opacity.toBits()
            h = 31 * h + m.emissionColor.hashCode()
            h = 31 * h + m.emissionStrength.toBits()
            h = 31 * h + m.subsurface.toBits()
            h = 31 * h + m.clearcoat.toBits()
            h = 31 * h + m.shaderStyle.hashCode()
            h = 31 * h + (node.bakedAlbedoMapPath ?: m.texturePath).hashCode()
            h = 31 * h + (node.bakedNormalMapPath ?: m.normalMapPath).hashCode()
            h = 31 * h + (m.roughnessMapPath).hashCode()
            h = 31 * h + (m.metallicMapPath).hashCode()
            h = 31 * h + m.uvScale.toBits()
            node.mediaPlane?.let { mp ->
                h = 31 * h + mp.chromaKeyMode.ordinal
                h = 31 * h + (mp.chromaThreshold * 100f).toInt()
                h = 31 * h + mp.emissiveBoost.toBits()
                h = 31 * h + (if (mp.isVideo) 1 else 0)
                h = 31 * h + (mp.localCachePath ?: "").hashCode()
                h = 31 * h + (mp.mediaUri ?: "").hashCode()
            }
            return h
        }

        /**
         * Allocates and validates a direct float4 tangent-quaternion [ByteBuffer] (`vCount * 16` bytes).
         * Filament's JNI `SurfaceOrientation.getQuatsAsFloat(qBuf)` writes directly to native memory
         * WITHOUT advancing Java's `position()`, so calling `flip()` yields a 0-byte buffer and crashes
         * on Frame 1. This helper explicitly enforces `position(0)` and `limit(expectedBytes)` and falls
         * back to normal-derived tangent quaternions if native filling fails or produces an unexpected size.
         */
        internal fun prepareDirectTangentQuatBuffer(
            vCount: Int,
            fallbackNormals: FloatArray,
            fillNative: ((ByteBuffer) -> Unit)? = null
        ): ByteBuffer {
            val expectedBytes = (vCount.coerceAtLeast(0)) * 4 * 4
            if (expectedBytes == 0) {
                return ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
            }
            if (fillNative != null) {
                try {
                    val qBuf = ByteBuffer.allocateDirect(expectedBytes).order(ByteOrder.nativeOrder())
                    fillNative(qBuf)
                    qBuf.position(0)
                    qBuf.limit(expectedBytes)
                    if (qBuf.remaining() == expectedBytes) {
                        return qBuf
                    }
                } catch (_: Throwable) {
                    // Fall through to deterministic normal-derived fallback quaternions
                }
            }
            val fallback = buildFallbackTangentQuaternions(fallbackNormals, vCount)
            val fBuf = ByteBuffer.allocateDirect(expectedBytes).order(ByteOrder.nativeOrder())
            val copyCount = minOf(fallback.size, vCount * 4)
            val fb = fBuf.asFloatBuffer()
            if (copyCount > 0) fb.put(fallback, 0, copyCount)
            for (i in copyCount until vCount * 4) fb.put(0f)
            fBuf.position(0)
            fBuf.limit(expectedBytes)
            return fBuf
        }

        /**
         * Builds packed float4 tangent quaternions directly from vertex normals when
         * `SurfaceOrientation` is unavailable or fails on degenerate meshes.
         */
        fun buildFallbackTangentQuaternions(normals: FloatArray, vertexCount: Int): FloatArray {
            val out = FloatArray(vertexCount * 4)
            for (i in 0 until vertexCount) {
                val base = i * 3
                val nx = if (base + 2 < normals.size) normals[base] else 0f
                val ny = if (base + 2 < normals.size) normals[base + 1] else 1f
                val nz = if (base + 2 < normals.size) normals[base + 2] else 0f
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                val ux = nx / len; val uy = ny / len; val uz = nz / len

                // Construct an orthonormal frame (T, B, N)
                val ax = if (kotlin.math.abs(uy) < 0.9f) 0f else 1f
                val ay = if (kotlin.math.abs(uy) < 0.9f) 1f else 0f
                val az = 0f
                var tx = ay * uz - az * uy
                var ty = az * ux - ax * uz
                var tz = ax * uy - ay * ux
                val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                tx /= tLen; ty /= tLen; tz /= tLen

                val bx = uy * tz - uz * ty
                val by = uz * tx - ux * tz
                val bz = ux * ty - uy * tx

                // Convert 3x3 rotation matrix [T B N] to unit quaternion (x, y, z, w)
                val trace = tx + by + uz
                if (trace > 0f) {
                    val s = sqrt(trace + 1f) * 2f
                    out[i * 4] = (bz - uy) / s
                    out[i * 4 + 1] = (ux - tz) / s
                    out[i * 4 + 2] = (ty - bx) / s
                    out[i * 4 + 3] = 0.25f * s
                } else if (tx > by && tx > uz) {
                    val s = sqrt(1f + tx - by - uz) * 2f
                    out[i * 4] = 0.25f * s
                    out[i * 4 + 1] = (bx + ty) / s
                    out[i * 4 + 2] = (ux + tz) / s
                    out[i * 4 + 3] = (bz - uy) / s
                } else if (by > uz) {
                    val s = sqrt(1f + by - tx - uz) * 2f
                    out[i * 4] = (bx + ty) / s
                    out[i * 4 + 1] = 0.25f * s
                    out[i * 4 + 2] = (uy + bz) / s
                    out[i * 4 + 3] = (ux - tz) / s
                } else {
                    val s = sqrt(1f + uz - tx - by) * 2f
                    out[i * 4] = (ux + tz) / s
                    out[i * 4 + 1] = (uy + bz) / s
                    out[i * 4 + 2] = 0.25f * s
                    out[i * 4 + 3] = (ty - bx) / s
                }
            }
            return out
        }
    }

    private class NodeSyncRecord(
        val nodeId: String,
        val entity: Int,
        var vertexBuffer: VertexBuffer,
        var indexBuffer: IndexBuffer,
        var skinningBuffer: SkinningBuffer?,
        var vertexCount: Int,
        var indexCount: Int,
        var meshVersion: Long,
        var transformHash: Int,
        var materialHash: Int,
        var materialInstance: MaterialInstance?,
        var materialShaderKind: FilamentShaderKind?,
        var materialShaderGen: Int,
        var materialIsCustom: Boolean,
        var boneCount: Int,
        var skinPaletteHash: Int,
        var castShadow: Boolean,
        var safeIndexCount: Int,
        val boundsCenter: Vec3,
        val boundsHalf: Vec3
    )

    private val nodeRecords = HashMap<String, NodeSyncRecord>()
    private val entityToNodeIdMap = HashMap<Int, String>()
    private val lightEntities = HashMap<String, Int>()
    private var defaultKeyLightEntity: Int = 0
    private var lastKeyLightPreset: FilamentHdriPreset? = null
    private var lastKeyLightSig: Int = 0
    private var lastLightHash: Int = 0

    val entityToNodeId: Map<Int, String>
        get() = entityToNodeIdMap

    data class NodeRenderableBuffers(
        val vertexBuffer: VertexBuffer,
        val indexBuffer: IndexBuffer,
        val indexCount: Int,
        val worldMatrix: FloatArray,
        val skinningBuffer: SkinningBuffer?,
        val boneCount: Int,
        val localBoundsCenter: Vec3,
        val localBoundsHalf: Vec3
    )

    private val nodeWorldMatrices = HashMap<String, FloatArray>()

    fun getNodeWorldMatrix(nodeId: String): FloatArray? = nodeWorldMatrices[nodeId]

    fun getNodeBuffers(nodeId: String): NodeRenderableBuffers? {
        val r = nodeRecords[nodeId] ?: return null
        val wm = nodeWorldMatrices[nodeId] ?: return null
        return NodeRenderableBuffers(
            vertexBuffer = r.vertexBuffer,
            indexBuffer = r.indexBuffer,
            indexCount = r.indexCount,
            worldMatrix = wm,
            skinningBuffer = r.skinningBuffer,
            boneCount = r.boneCount,
            localBoundsCenter = r.boundsCenter,
            localBoundsHalf = r.boundsHalf
        )
    }

    fun getSafeIndexCount(nodeId: String): Int = nodeRecords[nodeId]?.safeIndexCount ?: 0

    fun sync(
        engine: Engine,
        scene: Scene,
        camera: Camera,
        materialLibrary: FilamentMaterialLibrary,
        config: RenderConfig,
        hdriPreset: FilamentHdriPreset,
        frame: Float,
        viewportW: Int,
        viewportH: Int,
        liveCameraOverride: ViewportCameraState?,
        picker: SceneViewportPicker,
        preEvaluated: EvaluatedScene? = null,
        qualityPreset: FilamentQualityPreset = FilamentQualityPreset.PERFORMANCE,
        forExport: Boolean = false,
        videoFrameProvider: FilamentVideoFrameProvider? = null
    ) {
        val doc = config.scene
        val evaluated = preEvaluated ?: AnimationEvaluator.evaluate(doc, frame)
        val camScene = if (liveCameraOverride != null) doc.copy(viewportCamera = liveCameraOverride) else doc

        // 1. Sync Camera identically to SceneViewportPicker & CinematicCameraEngine
        syncCamera(camera, camScene, evaluated, frame, viewportW, viewportH, picker, forExport)

        // 2. Sync Scene Lights + Fallback HDRI Key Sun Light driven by skyConfig sun angles
        syncLights(engine, scene, doc, evaluated, hdriPreset, qualityPreset)

        // 3. Sync visible Mesh / Character / Text3D / MediaPlane nodes incrementally
        val matGen = materialLibrary.customShaderGeneration
        val activeNodeIds = HashSet<String>(doc.nodes.size)
        val tm = engine.transformManager
        val rm = engine.renderableManager

        for (node in doc.nodes) {
            if (!node.visible || node.layerName in doc.hiddenLayers) continue
            if (node.nodeType == NodeType.LIGHT || node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.GROUP) {
                continue
            }
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount <= 2 || mesh.indices.size < 3) continue
            activeNodeIds.add(node.id)

            val evalState = evaluated.nodeStates[node.id]
            val rawWorldMatrix = evalState?.worldMatrix ?: node.transform.toMatrix()
            val mediaPlane = node.mediaPlane
            val worldMatrix = if (node.nodeType == NodeType.MEDIA_PLANE && mediaPlane?.billboard == true) {
                computeBillboardWorldMatrix(rawWorldMatrix, picker.lastCameraPos)
            } else {
                rawWorldMatrix
            }
            val transformHash = computeTransformHash(worldMatrix)
            val materialHash = computeMaterialHash(node, config.shadingMode, matGen)

            val boneList = node.skeleton?.bones
            val canGpuSkin = boneList != null && isGpuSkinningEligible(
                boneCount = boneList.size,
                jointIndicesSize = mesh.jointIndices.size,
                jointWeightsSize = mesh.jointWeights.size,
                vertexCount = mesh.vertexCount
            )
            val targetBoneCount = if (canGpuSkin) boneList.size else 0
            nodeWorldMatrices[node.id] = worldMatrix

            val videoTex = if (node.nodeType == NodeType.MEDIA_PLANE && mediaPlane?.isVideo == true && config.shadingMode != ShadingMode.WIREFRAME) {
                videoFrameProvider?.getVideoTexture(engine, node.id, mediaPlane, frame, doc.timeline.fps)
            } else {
                null
            }

            val existing = nodeRecords[node.id]
            val bufferAction = if (existing == null || existing.boneCount != targetBoneCount) {
                FilamentBufferAction.REBUILD_BUFFERS
            } else {
                classifyBufferUpdate(
                    prevVersion = existing.meshVersion,
                    prevVertexCount = existing.vertexCount,
                    prevIndexCount = existing.indexCount,
                    newVersion = mesh.version,
                    newVertexCount = mesh.vertexCount,
                    newIndexCount = mesh.indices.size
                )
            }

            if (existing == null || bufferAction == FilamentBufferAction.REBUILD_BUFFERS) {
                existing?.let {
                    entityToNodeIdMap.remove(it.entity)
                    destroyNodeRecord(engine, scene, it, materialLibrary)
                }
                val created = createNodeRecord(
                    engine = engine,
                    scene = scene,
                    materialLibrary = materialLibrary,
                    node = node,
                    mesh = mesh,
                    shadingMode = config.shadingMode,
                    worldMatrix = worldMatrix,
                    transformHash = transformHash,
                    materialHash = materialHash,
                    matGen = matGen,
                    boneCount = targetBoneCount,
                    mediaTextureOverride = videoTex
                )
                if (created != null) {
                    nodeRecords[node.id] = created
                    entityToNodeIdMap[created.entity] = node.id
                    if (canGpuSkin && created.skinningBuffer != null) {
                        updateSkinning(node, evalState?.boneRotations ?: emptyMap(), created)
                    }
                }
            } else {
                // Fast-path transform update
                if (existing.transformHash != transformHash) {
                    val tmInst = tm.getInstance(existing.entity)
                    if (tmInst != 0) tm.setTransform(tmInst, worldMatrix)
                    existing.transformHash = transformHash
                }
                // In-place geometry vertex/index buffer update (zero GPU realloc!)
                if (bufferAction == FilamentBufferAction.REUSE_IN_PLACE) {
                    updateBuffersInPlace(engine, existing, mesh)
                    existing.meshVersion = mesh.version
                }
                // Material in-place parameter update (zero MaterialInstance leak!) or hot-swap
                val isMediaPlane = node.nodeType == NodeType.MEDIA_PLANE && mediaPlane != null && config.shadingMode != ShadingMode.WIREFRAME
                if (existing.materialHash != materialHash) {
                    val targetKind = FilamentMaterialLibrary.resolveShaderKind(
                        node.material,
                        config.shadingMode,
                        useVertexColors = mesh.useVertexColors
                    )
                    val targetIsCustom = !isMediaPlane && materialLibrary.isCustomShaderReady(targetKind)
                    val existingInst = existing.materialInstance
                    if (!isMediaPlane &&
                        existingInst != null &&
                        existing.materialShaderKind == targetKind &&
                        existing.materialShaderGen == matGen &&
                        existing.materialIsCustom == targetIsCustom
                    ) {
                        materialLibrary.updateMaterialInstanceParams(
                            engine = engine,
                            inst = existingInst,
                            kind = targetKind,
                            material = node.material,
                            shadingMode = config.shadingMode,
                            useVertexColors = mesh.useVertexColors,
                            albedoPathOverride = node.bakedAlbedoMapPath ?: node.paintedTexturePath,
                            normalPathOverride = node.bakedNormalMapPath
                        )
                    } else {
                        val rmInst = rm.getInstance(existing.entity)
                        if (rmInst != 0) {
                            val newInst = if (isMediaPlane) {
                                materialLibrary.acquireMediaPlaneMaterialInstance(
                                    engine = engine,
                                    mediaPlane = mediaPlane,
                                    opacity = node.material.opacity,
                                    textureOverride = videoTex,
                                    staticPathFallback = node.bakedAlbedoMapPath ?: node.material.texturePath
                                )
                            } else {
                                materialLibrary.acquireMaterialInstance(
                                    engine = engine,
                                    material = node.material,
                                    shadingMode = config.shadingMode,
                                    useVertexColors = mesh.useVertexColors,
                                    albedoPathOverride = node.bakedAlbedoMapPath ?: node.paintedTexturePath,
                                    normalPathOverride = node.bakedNormalMapPath
                                )
                            }
                            if (newInst != null) {
                                rm.setMaterialInstanceAt(rmInst, 0, newInst)
                                if (existingInst !== newInst) {
                                    materialLibrary.releaseMaterialInstance(engine, existingInst)
                                }
                                existing.materialInstance = newInst
                                existing.materialShaderKind = targetKind
                                existing.materialShaderGen = matGen
                                existing.materialIsCustom = targetIsCustom
                            }
                        }
                    }
                    existing.materialHash = materialHash
                } else if (isMediaPlane && videoTex != null) {
                    existing.materialInstance?.let { mi ->
                        materialLibrary.bindMediaPlaneTexture(
                            inst = mi,
                            texture = videoTex,
                            emissiveBoost = mediaPlane.emissiveBoost,
                            opacity = node.material.opacity
                        )
                    }
                }
                // Shadow cast flag sync
                if (existing.castShadow != node.castShadow) {
                    val rmInst = rm.getInstance(existing.entity)
                    if (rmInst != 0) rm.setCastShadows(rmInst, node.castShadow)
                    existing.castShadow = node.castShadow
                }
                // GPU Skinning bone matrix upload
                if (canGpuSkin && existing.skinningBuffer != null) {
                    updateSkinning(node, evalState?.boneRotations ?: emptyMap(), existing)
                }
            }
        }

        // 4. Prune removed / hidden entities & inactive video decoders
        val toRemove = nodeRecords.keys.filter { it !in activeNodeIds }
        for (id in toRemove) {
            nodeWorldMatrices.remove(id)
            nodeRecords.remove(id)?.let {
                entityToNodeIdMap.remove(it.entity)
                destroyNodeRecord(engine, scene, it, materialLibrary)
            }
        }
        videoFrameProvider?.pruneInactive(engine, activeNodeIds)
    }

    private fun syncCamera(
        camera: Camera,
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        frame: Float,
        viewportW: Int,
        viewportH: Int,
        picker: SceneViewportPicker,
        forExport: Boolean
    ) {
        val safeW = viewportW.coerceAtLeast(1)
        val safeH = viewportH.coerceAtLeast(1)
        val aspect = safeW.toFloat() / safeH.toFloat()
        val viewMat = FloatArray(16)
        val projMat = FloatArray(16)
        picker.viewportW = safeW
        picker.viewportH = safeH
        val camPos = picker.computeCameraMatrices(
            scene = scene,
            evaluated = evaluated,
            aspect = aspect,
            forExport = forExport,
            viewOut = viewMat,
            projOut = projMat,
            commitSnapshot = true,
            frame = frame
        )
        picker.updateCameraSnapshot(viewMat, projMat, camPos, safeW, safeH)

        // Invert view matrix to set Filament camera model matrix (column-major 4x4)
        val camModel = Math3D.invert(viewMat)
        camera.setModelMatrix(camModel)
        val directorPose = com.example.engine.animation.CinematicCameraEngine.resolveEffectiveCameraPose(
            scene = scene,
            evaluated = evaluated,
            frame = frame,
            forExport = forExport,
            fps = scene.timeline.fps
        )
        if (directorPose != null) {
            camera.setProjection(
                directorPose.fovDeg.toDouble(),
                aspect.toDouble(),
                directorPose.nearClip.toDouble(),
                directorPose.farClip.toDouble(),
                Camera.Fov.VERTICAL
            )
            return
        }
        val dist = scene.viewportCamera.distance.coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
        val near = (dist * 0.008f).coerceIn(0.015f, 0.5f).toDouble()
        val far = maxOf(SceneViewportPicker.CAMERA_FAR, dist * 8f).coerceIn(360f, 2400f).toDouble()

        if (scene.viewportCamera.orthographic) {
            val (halfW, halfH) = computeOrthoHalfExtents(scene.viewportCamera.distance, aspect)
            camera.setProjection(Camera.Projection.ORTHO, -halfW, halfW, -halfH, halfH, near, far)
        } else {
            camera.setProjection(
                SceneViewportPicker.CAMERA_FOV_DEG.toDouble(),
                aspect.toDouble(),
                near,
                far,
                Camera.Fov.VERTICAL
            )
        }
    }

    private fun syncLights(
        engine: Engine,
        scene: Scene,
        doc: SceneDocument,
        evaluated: EvaluatedScene,
        hdriPreset: FilamentHdriPreset,
        qualityPreset: FilamentQualityPreset
    ) {
        val sceneLights = doc.nodes.filter {
            it.nodeType == NodeType.LIGHT && it.visible && it.light != null && it.layerName !in doc.hiddenLayers
        }

        val skyCfg = doc.skyConfig
        val keyLightSig = java.util.Objects.hash(
            hdriPreset.ordinal,
            (skyCfg.sunAzimuthDeg * 10f).toInt(),
            (skyCfg.sunElevationDeg * 10f).toInt(),
            (skyCfg.sunIntensity / 250f).toInt(),
            skyCfg.greenScreenEnabled
        )

        // Remove default HDRI key light if user explicitly added a directional sun light
        val hasUserSun = sceneLights.any { it.light?.lightType == LightType.DIRECTIONAL }
        if (hasUserSun) {
            if (defaultKeyLightEntity != 0) {
                scene.remove(defaultKeyLightEntity)
                engine.destroyEntity(defaultKeyLightEntity)
                EntityManager.get().destroy(defaultKeyLightEntity)
                defaultKeyLightEntity = 0
                lastKeyLightPreset = null
                lastKeyLightSig = 0
            }
        } else if (defaultKeyLightEntity == 0 || lastKeyLightPreset != hdriPreset || lastKeyLightSig != keyLightSig) {
            if (defaultKeyLightEntity != 0) {
                scene.remove(defaultKeyLightEntity)
                engine.destroyEntity(defaultKeyLightEntity)
                EntityManager.get().destroy(defaultKeyLightEntity)
            }
            val ent = EntityManager.get().create()
            val (cr, cg, cb) = hdriPreset.sunColorRgb
            val (dx, dy, dz) = if (skyCfg.greenScreenEnabled) {
                hdriPreset.sunDirection
            } else {
                FilamentEnvironmentManager.computeSunDirectionFromAngles(
                    azimuthDeg = skyCfg.sunAzimuthDeg,
                    elevationDeg = skyCfg.sunElevationDeg
                )
            }
            val sunLux = if (!skyCfg.greenScreenEnabled && skyCfg.sunIntensity.isFinite() && skyCfg.sunIntensity > 0f) {
                skyCfg.sunIntensity.coerceIn(5_000f, 180_000f)
            } else {
                hdriPreset.sunLux
            }
            val shadowCfg = computeDirectionalShadowConfig(qualityPreset)
            LightManager.Builder(LightManager.Type.SUN)
                .color(cr, cg, cb)
                .intensity(sunLux)
                .direction(dx, dy, dz)
                .castShadows(true)
                .shadowOptions(
                    LightManager.ShadowOptions().apply {
                        mapSize = shadowCfg.mapSize
                        shadowCascades = shadowCfg.shadowCascades
                        constantBias = 0.002f
                        normalBias = 0.8f
                        screenSpaceContactShadows = false
                    }
                )
                .build(engine, ent)
            scene.addEntity(ent)
            defaultKeyLightEntity = ent
            lastKeyLightPreset = hdriPreset
            lastKeyLightSig = keyLightSig
        }

        var lightHash = sceneLights.size * 31 + qualityPreset.ordinal
        for (ln in sceneLights) {
            val l = ln.light!!
            lightHash = 31 * lightHash + ln.id.hashCode()
            lightHash = 31 * lightHash + l.color.hashCode()
            lightHash = 31 * lightHash + l.intensity.toBits()
            lightHash = 31 * lightHash + l.range.toBits()
            lightHash = 31 * lightHash + (if (l.castShadows) 1 else 0)
            val wm = evaluated.nodeStates[ln.id]?.worldMatrix ?: ln.transform.toMatrix()
            lightHash = 31 * lightHash + computeTransformHash(wm)
        }
        if (lightHash == lastLightHash) return
        lastLightHash = lightHash

        val activeIds = sceneLights.map { it.id }.toSet()
        val staleIds = lightEntities.keys.filter { it !in activeIds }
        for (id in staleIds) {
            lightEntities.remove(id)?.let { ent ->
                scene.remove(ent)
                engine.destroyEntity(ent)
                EntityManager.get().destroy(ent)
            }
        }

        for (ln in sceneLights) {
            val l = ln.light!!
            val wm = evaluated.nodeStates[ln.id]?.worldMatrix ?: ln.transform.toMatrix()
            val px = wm[12]; val py = wm[13]; val pz = wm[14]
            val fx = -wm[8]; val fy = -wm[9]; val fz = -wm[10]
            val r = FilamentMaterialLibrary.srgbChannelToLinear(((l.color shr 16) and 0xFF) / 255f)
            val g = FilamentMaterialLibrary.srgbChannelToLinear(((l.color shr 8) and 0xFF) / 255f)
            val b = FilamentMaterialLibrary.srgbChannelToLinear((l.color and 0xFF) / 255f)

            val prev = lightEntities.remove(ln.id)
            if (prev != null) {
                scene.remove(prev)
                engine.destroyEntity(prev)
                EntityManager.get().destroy(prev)
            }

            val ent = EntityManager.get().create()
            val filamentType = when (l.lightType) {
                LightType.DIRECTIONAL -> LightManager.Type.DIRECTIONAL
                LightType.SPOT -> LightManager.Type.FOCUSED_SPOT
                LightType.POINT -> LightManager.Type.POINT
            }
            val builder = LightManager.Builder(filamentType)
                .color(r, g, b)
                .position(px, py, pz)
                .direction(fx, fy, fz)
                .castShadows(l.castShadows)

            when (l.lightType) {
                LightType.DIRECTIONAL -> {
                    builder.intensity((l.intensity * 45_000f).coerceIn(500f, 180_000f))
                    if (l.castShadows) {
                        val shadowCfg = computeDirectionalShadowConfig(qualityPreset)
                        builder.shadowOptions(
                            LightManager.ShadowOptions().apply {
                                mapSize = shadowCfg.mapSize
                                shadowCascades = shadowCfg.shadowCascades
                                screenSpaceContactShadows = shadowCfg.screenSpaceContactShadows
                            }
                        )
                    }
                }
                LightType.POINT -> {
                    builder.intensityCandela((l.intensity * 240f).coerceIn(10f, 50_000f))
                    builder.falloff(l.range.coerceIn(1f, 80f))
                }
                LightType.SPOT -> {
                    builder.intensityCandela((l.intensity * 420f).coerceIn(10f, 80_000f))
                    builder.falloff(l.range.coerceIn(1f, 80f))
                    val inner = Math.toRadians(l.spotInnerDeg.coerceIn(2f, 80f).toDouble()).toFloat()
                    val outer = Math.toRadians(l.spotOuterDeg.coerceIn(l.spotInnerDeg + 1f, 88f).toDouble()).toFloat()
                    builder.spotLightCone(inner, outer)
                }
            }
            builder.build(engine, ent)
            scene.addEntity(ent)
            lightEntities[ln.id] = ent
        }
    }

    private fun createNodeRecord(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        node: SceneNode,
        mesh: MeshData,
        shadingMode: ShadingMode,
        worldMatrix: FloatArray,
        transformHash: Int,
        materialHash: Int,
        matGen: Int,
        boneCount: Int,
        mediaTextureOverride: com.google.android.filament.Texture? = null
    ): NodeSyncRecord? {
        val vCount = mesh.vertexCount
        val safeIndices = sanitizeTriangles(vCount, mesh.indices)
        if (safeIndices.size < 3) return null

        val posBuf = toDirectFloatBuffer(mesh.vertices, vCount * 3)
        val uvBuf = toDirectFloatBuffer(mesh.uvs, vCount * 2)
        val colBuf = toDirectUbyte4ColorBuffer(mesh.colors, vCount)
        val tanBuf = buildTangentQuaternionBuffer(mesh, safeIndices, vCount)
        val idxBuf = toDirectIntBuffer(safeIndices)

        if (posBuf.remaining() <= 0 || tanBuf.remaining() != vCount * 4 * 4 ||
            uvBuf.remaining() <= 0 || colBuf.remaining() <= 0 || idxBuf.remaining() <= 0
        ) {
            Log.w(TAG, "Skipping node ${node.name}: invalid direct buffer sizes (vCount=$vCount, tanRem=${tanBuf.remaining()})")
            return null
        }

        val vbBuilder = VertexBuffer.Builder()
            .vertexCount(vCount)
            .bufferCount(if (boneCount > 0) 6 else 4)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 1, VertexBuffer.AttributeType.FLOAT4)
            .attribute(VertexBuffer.VertexAttribute.UV0, 2, VertexBuffer.AttributeType.FLOAT2)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 3, VertexBuffer.AttributeType.UBYTE4)
            .normalized(VertexBuffer.VertexAttribute.COLOR)

        if (boneCount > 0) {
            vbBuilder
                .attribute(VertexBuffer.VertexAttribute.BONE_INDICES, 4, VertexBuffer.AttributeType.UBYTE4)
                .attribute(VertexBuffer.VertexAttribute.BONE_WEIGHTS, 5, VertexBuffer.AttributeType.FLOAT4)
        }

        val vb = try {
            vbBuilder.build(engine)
        } catch (t: Throwable) {
            Log.w(TAG, "VertexBuffer build failed for ${node.name}: ${t.message}")
            return null
        }

        var skinBuf: SkinningBuffer? = null
        val ib: IndexBuffer
        try {
            vb.setBufferAt(engine, 0, posBuf)
            vb.setBufferAt(engine, 1, tanBuf)
            vb.setBufferAt(engine, 2, uvBuf)
            vb.setBufferAt(engine, 3, colBuf)

            if (boneCount > 0) {
                val biBuf = toDirectBoneIndicesBuffer(mesh.jointIndices, vCount, boneCount)
                val bwBuf = toDirectBoneWeightsBuffer(mesh.jointWeights, vCount)
                if (biBuf.remaining() > 0 && bwBuf.remaining() > 0) {
                    vb.setBufferAt(engine, 4, biBuf)
                    vb.setBufferAt(engine, 5, bwBuf)
                }
                skinBuf = try {
                    SkinningBuffer.Builder()
                        .boneCount(boneCount)
                        .initialize(true)
                        .build(engine)
                } catch (t: Throwable) {
                    Log.w(TAG, "SkinningBuffer fallback for ${node.name}: ${t.message}")
                    null
                }
            }

            ib = IndexBuffer.Builder()
                .indexCount(safeIndices.size)
                .bufferType(IndexBuffer.Builder.IndexType.UINT)
                .build(engine)
            ib.setBuffer(engine, idxBuf)
        } catch (t: Throwable) {
            Log.w(TAG, "Buffer upload failed for ${node.name}: ${t.message}")
            try { engine.destroyVertexBuffer(vb) } catch (_: Throwable) {}
            skinBuf?.let { try { engine.destroySkinningBuffer(it) } catch (_: Throwable) {} }
            return null
        }

        val bounds = mesh.computeLocalBounds()
        val half = Vec3(
            ((bounds.max.x - bounds.min.x) * 0.5f).coerceAtLeast(0.05f),
            ((bounds.max.y - bounds.min.y) * 0.5f).coerceAtLeast(0.05f),
            ((bounds.max.z - bounds.min.z) * 0.5f).coerceAtLeast(0.05f)
        )
        val center = (bounds.min + bounds.max) * 0.5f

        val entity = EntityManager.get().create()
        val targetKind = FilamentMaterialLibrary.resolveShaderKind(
            node.material,
            shadingMode,
            useVertexColors = mesh.useVertexColors
        )
        val useMediaPlaneMat = node.nodeType == NodeType.MEDIA_PLANE && node.mediaPlane != null && shadingMode != ShadingMode.WIREFRAME
        val targetIsCustom = !useMediaPlaneMat && materialLibrary.isCustomShaderReady(targetKind)
        val matInst = if (useMediaPlaneMat) {
            materialLibrary.acquireMediaPlaneMaterialInstance(
                engine = engine,
                mediaPlane = node.mediaPlane,
                opacity = node.material.opacity,
                textureOverride = mediaTextureOverride,
                staticPathFallback = node.bakedAlbedoMapPath ?: node.material.texturePath
            )
        } else {
            materialLibrary.acquireMaterialInstance(
                engine = engine,
                material = node.material,
                shadingMode = shadingMode,
                useVertexColors = mesh.useVertexColors,
                albedoPathOverride = node.bakedAlbedoMapPath ?: node.paintedTexturePath,
                normalPathOverride = node.bakedNormalMapPath
            )
        }

        val rmBuilder = RenderableManager.Builder(1)
            .boundingBox(Box(center.x, center.y, center.z, half.x, half.y, half.z))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, safeIndices.size)
            .castShadows(node.castShadow)
            .receiveShadows(true)
            .culling(false)
            .layerMask(0xFF, FilamentEngineController.LAYER_SCENE)

        if (matInst != null) {
            rmBuilder.material(0, matInst)
        }
        if (skinBuf != null) {
            rmBuilder.enableSkinningBuffers(true)
            rmBuilder.skinning(skinBuf, boneCount, 0)
        }
        try {
            rmBuilder.build(engine, entity)
        } catch (t: Throwable) {
            Log.w(TAG, "Renderable build failed for ${node.name}: ${t.message}")
            materialLibrary.releaseMaterialInstance(engine, matInst)
            try { engine.destroyEntity(entity) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(entity) } catch (_: Throwable) {}
            try { engine.destroyVertexBuffer(vb) } catch (_: Throwable) {}
            try { engine.destroyIndexBuffer(ib) } catch (_: Throwable) {}
            skinBuf?.let { try { engine.destroySkinningBuffer(it) } catch (_: Throwable) {} }
            return null
        }

        val tm = engine.transformManager
        tm.create(entity)
        val tmInst = tm.getInstance(entity)
        if (tmInst != 0) tm.setTransform(tmInst, worldMatrix)

        scene.addEntity(entity)

        return NodeSyncRecord(
            nodeId = node.id,
            entity = entity,
            vertexBuffer = vb,
            indexBuffer = ib,
            skinningBuffer = skinBuf,
            vertexCount = vCount,
            indexCount = mesh.indices.size,
            meshVersion = mesh.version,
            transformHash = transformHash,
            materialHash = materialHash,
            materialInstance = matInst,
            materialShaderKind = targetKind,
            materialShaderGen = matGen,
            materialIsCustom = targetIsCustom,
            boneCount = boneCount,
            skinPaletteHash = 0,
            castShadow = node.castShadow,
            safeIndexCount = safeIndices.size,
            boundsCenter = center,
            boundsHalf = half
        )
    }

    private fun updateBuffersInPlace(engine: Engine, record: NodeSyncRecord, mesh: MeshData) {
        val vCount = mesh.vertexCount
        val safeIndices = sanitizeTriangles(vCount, mesh.indices)
        if (vCount <= 0 || safeIndices.size < 3) return
        try {
            val posBuf = toDirectFloatBuffer(mesh.vertices, vCount * 3)
            val tanBuf = buildTangentQuaternionBuffer(mesh, safeIndices, vCount)
            val uvBuf = toDirectFloatBuffer(mesh.uvs, vCount * 2)
            val colBuf = toDirectUbyte4ColorBuffer(mesh.colors, vCount)
            val idxBuf = toDirectIntBuffer(safeIndices)
            if (posBuf.remaining() <= 0 || tanBuf.remaining() != vCount * 4 * 4 ||
                uvBuf.remaining() <= 0 || colBuf.remaining() <= 0 || idxBuf.remaining() <= 0
            ) {
                Log.w(TAG, "Skipping in-place update for ${record.nodeId}: invalid direct buffer sizes")
                return
            }
            record.safeIndexCount = safeIndices.size
            record.vertexBuffer.setBufferAt(engine, 0, posBuf)
            record.vertexBuffer.setBufferAt(engine, 1, tanBuf)
            record.vertexBuffer.setBufferAt(engine, 2, uvBuf)
            record.vertexBuffer.setBufferAt(engine, 3, colBuf)
            record.indexBuffer.setBuffer(engine, idxBuf)
        } catch (t: Throwable) {
            Log.w(TAG, "In-place buffer update failed for ${record.nodeId}: ${t.message}")
        }
    }

    private fun updateSkinning(
        node: SceneNode,
        poseOverrides: Map<String, Vec3>,
        record: NodeSyncRecord
    ) {
        val skel = node.skeleton ?: return
        val sb = record.skinningBuffer ?: return
        try {
            val palette = skel.computeSkinningPalette(poseOverrides)
            val hash = palette.contentHashCode()
            if (hash == record.skinPaletteHash) return
            record.skinPaletteHash = hash
            val bonesToUpload = minOf(record.boneCount, palette.size / 16)
            if (bonesToUpload > 0) {
                val buf = ByteBuffer.allocateDirect(bonesToUpload * 16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                buf.put(palette, 0, bonesToUpload * 16).flip()
                // SkinningBuffer uploads directly through setBonesAsMatrices
                sb.setBonesAsMatrices(engineRefForSkinning ?: return, buf, bonesToUpload, 0)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "GPU skinning update skipped for ${node.name}: ${t.message}")
        }
    }

    private var engineRefForSkinning: Engine? = null

    fun bindEngineForSkinning(engine: Engine?) {
        engineRefForSkinning = engine
    }

    private fun buildTangentQuaternionBuffer(
        mesh: MeshData,
        @Suppress("UNUSED_PARAMETER") safeIndices: IntArray,
        vCount: Int
    ): ByteBuffer {
        // Phase 15D.2: Use deterministic Kotlin normal-derived tangent quaternions directly so
        // native tangent-basis JNI precondition aborts can never crash Frame 1.
        return prepareDirectTangentQuatBuffer(
            vCount = vCount,
            fallbackNormals = mesh.normals,
            fillNative = null
        )
    }

    private fun toDirectFloatBuffer(data: FloatArray, expectedCount: Int): ByteBuffer {
        val byteLen = expectedCount * 4
        val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
        val fb = buf.asFloatBuffer()
        val copyCount = minOf(data.size, expectedCount)
        if (copyCount > 0) fb.put(data, 0, copyCount)
        for (i in copyCount until expectedCount) fb.put(0f)
        buf.position(0)
        buf.limit(byteLen)
        return buf
    }

    private fun toDirectIntBuffer(data: IntArray): ByteBuffer {
        val byteLen = data.size * 4
        val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
        if (data.isNotEmpty()) buf.asIntBuffer().put(data)
        buf.position(0)
        buf.limit(byteLen)
        return buf
    }

    private fun toDirectUbyte4ColorBuffer(colors: FloatArray, vCount: Int): ByteBuffer =
        packLinearUbyte4ColorBuffer(colors, vCount)

    private fun toDirectBoneIndicesBuffer(indices: IntArray, vCount: Int, boneCount: Int): ByteBuffer {
        val maxIdx = (boneCount - 1).coerceAtLeast(0)
        val byteLen = vCount * 4
        val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
        for (i in 0 until vCount * 4) {
            val idx = if (i < indices.size) indices[i].coerceIn(0, maxIdx) else 0
            buf.put(idx.toByte())
        }
        buf.position(0)
        buf.limit(byteLen)
        return buf
    }

    private fun toDirectBoneWeightsBuffer(weights: FloatArray, vCount: Int): ByteBuffer {
        val byteLen = vCount * 4 * 4
        val buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
        val fb = buf.asFloatBuffer()
        for (v in 0 until vCount) {
            val b = v * 4
            var w0 = if (b < weights.size) weights[b].coerceAtLeast(0f) else 1f
            var w1 = if (b + 1 < weights.size) weights[b + 1].coerceAtLeast(0f) else 0f
            var w2 = if (b + 2 < weights.size) weights[b + 2].coerceAtLeast(0f) else 0f
            var w3 = if (b + 3 < weights.size) weights[b + 3].coerceAtLeast(0f) else 0f
            val sum = w0 + w1 + w2 + w3
            if (sum > 1e-5f) {
                val inv = 1f / sum
                w0 *= inv; w1 *= inv; w2 *= inv; w3 *= inv
            } else {
                w0 = 1f; w1 = 0f; w2 = 0f; w3 = 0f
            }
            fb.put(w0).put(w1).put(w2).put(w3)
        }
        buf.position(0)
        buf.limit(byteLen)
        return buf
    }

    private fun destroyNodeRecord(
        engine: Engine,
        scene: Scene,
        record: NodeSyncRecord,
        materialLibrary: FilamentMaterialLibrary? = null
    ) {
        try { scene.remove(record.entity) } catch (_: Throwable) {}
        try { engine.destroyEntity(record.entity) } catch (_: Throwable) {}
        try { EntityManager.get().destroy(record.entity) } catch (_: Throwable) {}
        try { engine.destroyVertexBuffer(record.vertexBuffer) } catch (_: Throwable) {}
        try { engine.destroyIndexBuffer(record.indexBuffer) } catch (_: Throwable) {}
        record.skinningBuffer?.let {
            try { engine.destroySkinningBuffer(it) } catch (_: Throwable) {}
        }
        materialLibrary?.releaseMaterialInstance(engine, record.materialInstance)
        record.materialInstance = null
    }

    fun destroy(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary? = null
    ) {
        val records = nodeRecords.values.toList()
        nodeRecords.clear()
        entityToNodeIdMap.clear()
        nodeWorldMatrices.clear()
        for (r in records) {
            destroyNodeRecord(engine, scene, r, materialLibrary)
        }
        for (ent in lightEntities.values) {
            try { scene.remove(ent) } catch (_: Throwable) {}
            try { engine.destroyEntity(ent) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(ent) } catch (_: Throwable) {}
        }
        lightEntities.clear()
        if (defaultKeyLightEntity != 0) {
            try { scene.remove(defaultKeyLightEntity) } catch (_: Throwable) {}
            try { engine.destroyEntity(defaultKeyLightEntity) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(defaultKeyLightEntity) } catch (_: Throwable) {}
            defaultKeyLightEntity = 0
        }
        lastKeyLightPreset = null
        lastLightHash = 0
        engineRefForSkinning = null
    }
}
