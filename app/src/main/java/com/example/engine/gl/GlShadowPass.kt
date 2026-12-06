package com.example.engine.gl

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Vec3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Reusable zero-allocation draw callbacks passed into [GlShadowPass] by [GlSceneRenderer].
 */
internal interface ShadowDrawCallbacks {
    fun getCachedMeshSignature(mesh: MeshData): String
    fun uploadInstanceMatrices(matrices: List<FloatArray>): Int
    fun getOrUploadGpuMesh(cacheKey: String, mesh: MeshData): GpuMeshHandle
    fun drawVaoInstanced(gpuMesh: GpuMeshHandle, instanceCount: Int)
    fun getOrComputeSkinningPalette(
        cacheKey: String,
        skeleton: SkeletonData,
        bonePose: Map<String, Vec3>,
        useDualQuaternion: Boolean = false
    ): FloatArray
}

/**
 * Manages the directional Shadow Map FBO, depth texture, pre-allocated light-space matrices,
 * smart frame/scene cache invalidation, and shadow depth pass (both GPU-instanced static batches
 * and single-draw skinned/dynamic meshes) with zero per-frame matrix allocations.
 */
internal class GlShadowPass {

    companion object {
        const val LIVE_SHADOW_MAP_SIZE = 1024
        const val EXPORT_SHADOW_MAP_SIZE = 2048
        const val ULTRA_SHADOW_MAP_SIZE = 4096
    }

    var shadowFbo: Int = 0
        private set

    var shadowDepthTex: Int = 0
        private set

    var shadowFboReady: Boolean = false
        private set

    var activeShadowMapSize: Int = LIVE_SHADOW_MAP_SIZE
        private set

    // Pre-allocated light-space matrices (zero per-frame heap allocations)
    private val shadowLightView = FloatArray(16)
    private val shadowLightProj = FloatArray(16)
    val shadowLightSpace: FloatArray = FloatArray(16)

    // Shadow cache invalidation state (skips shadow FBO redraw when only camera moves)
    private var cachedShadowNodesRef: List<SceneNode>? = null
    private var cachedShadowTimelineRef: TimelineState? = null
    private var cachedShadowFrameBits: Int = Int.MIN_VALUE
    private var cachedShadowSize: Int = 0
    private var cachedShadowDirX: Float = Float.NaN
    private var cachedShadowDirY: Float = Float.NaN
    private var cachedShadowDirZ: Float = Float.NaN
    private var shadowCacheValid: Boolean = false

    fun initShadowMapFbo(
        exportHighQuality: Boolean,
        exportShadowMapTarget: Int,
        isLowRamDevice: Boolean = false,
        maxHeapBytes: Long = Runtime.getRuntime().maxMemory()
    ) {
        shadowFboReady = false
        val maxTex = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTex, 0)
        val maxTexSize = maxTex[0].coerceAtLeast(LIVE_SHADOW_MAP_SIZE)
        val tieredRes = AdaptivePerformanceController.selectShadowMapResolution(maxHeapBytes, isLowRamDevice)
        val desiredSize = if (exportHighQuality) {
            if (tieredRes <= LIVE_SHADOW_MAP_SIZE) {
                LIVE_SHADOW_MAP_SIZE
            } else {
                when {
                    exportShadowMapTarget >= ULTRA_SHADOW_MAP_SIZE && maxTexSize >= ULTRA_SHADOW_MAP_SIZE -> ULTRA_SHADOW_MAP_SIZE
                    maxTexSize >= EXPORT_SHADOW_MAP_SIZE -> EXPORT_SHADOW_MAP_SIZE
                    else -> LIVE_SHADOW_MAP_SIZE
                }
            }
        } else {
            tieredRes.coerceAtMost(maxTexSize)
        }
        activeShadowMapSize = desiredSize

        val fboArr = IntArray(1)
        val texArr = IntArray(1)
        GLES30.glGenFramebuffers(1, fboArr, 0)
        GLES30.glGenTextures(1, texArr, 0)
        shadowFbo = fboArr[0]
        shadowDepthTex = texArr[0]
        if (shadowFbo == 0 || shadowDepthTex == 0) return

        fun tryAttach(size: Int, internalFormat: Int, type: Int): Boolean {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, internalFormat,
                size, size, 0,
                GLES30.GL_DEPTH_COMPONENT, type, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                GLES30.GL_TEXTURE_2D, shadowDepthTex, 0
            )
            GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
            GLES30.glReadBuffer(GLES30.GL_NONE)
            val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            return status == GLES30.GL_FRAMEBUFFER_COMPLETE
        }

        val candidateSizes = listOf(desiredSize, EXPORT_SHADOW_MAP_SIZE, LIVE_SHADOW_MAP_SIZE)
            .filter { it <= desiredSize }
            .distinct()
        for (sz in candidateSizes) {
            activeShadowMapSize = sz
            if (tryAttach(sz, GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_UNSIGNED_INT) ||
                tryAttach(sz, GLES30.GL_DEPTH_COMPONENT16, GLES30.GL_UNSIGNED_SHORT)
            ) {
                shadowFboReady = true
                break
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (!shadowFboReady) {
            if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
            if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
            shadowFbo = 0
            shadowDepthTex = 0
        }
    }

    /**
     * Executes the directional shadow map pass when needed (reusing the cached shadow map when only
     * the viewport camera moved) and returns `true` if a valid shadow map is ready for sampling.
     */
    fun executeIfNeeded(
        nodes: List<SceneNode>,
        timeline: TimelineState,
        shadingInt: Int,
        forExport: Boolean,
        effectiveShadowDir: Vec3,
        opaqueDraws: List<MeshDrawEntry>,
        shadowProgram: Int,
        uShadowModel: Int,
        uShadowLightSpace: Int,
        uShadowUseSkinning: Int,
        uShadowBoneMatrices: Int,
        instancedShadowProgram: Int,
        uInstShadowLightSpace: Int,
        instanceMatrixVbo: Int,
        callbacks: ShadowDrawCallbacks
    ): Boolean {
        val useShadows = shadowFboReady && shadowProgram != 0 && shadingInt != 2 && opaqueDraws.isNotEmpty()
        if (useShadows) {
            val frameBits = timeline.currentFrame.toRawBits()
            val dirChanged = abs(effectiveShadowDir.x - cachedShadowDirX) > 1e-3f ||
                abs(effectiveShadowDir.y - cachedShadowDirY) > 1e-3f ||
                abs(effectiveShadowDir.z - cachedShadowDirZ) > 1e-3f
            val needsShadowRedraw = forExport ||
                !shadowCacheValid ||
                cachedShadowNodesRef !== nodes ||
                cachedShadowTimelineRef !== timeline ||
                cachedShadowFrameBits != frameBits ||
                cachedShadowSize != activeShadowMapSize ||
                dirChanged
            if (needsShadowRedraw) {
                renderShadowPass(
                    dirToLight = effectiveShadowDir,
                    opaqueDraws = opaqueDraws,
                    shadowProgram = shadowProgram,
                    uShadowModel = uShadowModel,
                    uShadowLightSpace = uShadowLightSpace,
                    uShadowUseSkinning = uShadowUseSkinning,
                    uShadowBoneMatrices = uShadowBoneMatrices,
                    instancedShadowProgram = instancedShadowProgram,
                    uInstShadowLightSpace = uInstShadowLightSpace,
                    instanceMatrixVbo = instanceMatrixVbo,
                    callbacks = callbacks
                )
                if (!forExport) {
                    cachedShadowNodesRef = nodes
                    cachedShadowTimelineRef = timeline
                    cachedShadowFrameBits = frameBits
                    cachedShadowSize = activeShadowMapSize
                    cachedShadowDirX = effectiveShadowDir.x
                    cachedShadowDirY = effectiveShadowDir.y
                    cachedShadowDirZ = effectiveShadowDir.z
                    shadowCacheValid = true
                } else {
                    shadowCacheValid = false
                }
            }
        } else {
            Matrix.setIdentityM(shadowLightSpace, 0)
            shadowCacheValid = false
        }
        return useShadows
    }

    private fun renderShadowPass(
        dirToLight: Vec3,
        opaqueDraws: List<MeshDrawEntry>,
        shadowProgram: Int,
        uShadowModel: Int,
        uShadowLightSpace: Int,
        uShadowUseSkinning: Int,
        uShadowBoneMatrices: Int,
        instancedShadowProgram: Int,
        uInstShadowLightSpace: Int,
        instanceMatrixVbo: Int,
        callbacks: ShadowDrawCallbacks
    ) {
        // Compute a tight scene-adaptive bounding focus around active characters & props for 3x-5x sharper shadows
        var focusMinX = Float.POSITIVE_INFINITY
        var focusMinY = Float.POSITIVE_INFINITY
        var focusMinZ = Float.POSITIVE_INFINITY
        var focusMaxX = Float.NEGATIVE_INFINITY
        var focusMaxY = Float.NEGATIVE_INFINITY
        var focusMaxZ = Float.NEGATIVE_INFINITY
        var focusCount = 0

        for (entry in opaqueDraws) {
            if (!entry.node.castShadow || entry.node.material.opacity < 0.35f) continue
            val b = entry.mesh.computeLocalBounds()
            val span = maxOf(b.max.x - b.min.x, b.max.z - b.min.z)
            // Ignore huge distant environment floors (>12m) when tightening the shadow focus box
            if (span > 12f && entry.node.nodeType != NodeType.CHARACTER) continue
            val wm = entry.state.worldMatrix
            val sx = sqrt(wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2]).coerceAtLeast(0.05f)
            val sy = sqrt(wm[4] * wm[4] + wm[5] * wm[5] + wm[6] * wm[6]).coerceAtLeast(0.05f)
            val sz = sqrt(wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10]).coerceAtLeast(0.05f)
            val cx = wm[12] + (b.min.x + b.max.x) * 0.5f * sx
            val cy = wm[13] + (b.min.y + b.max.y) * 0.5f * sy
            val cz = wm[14] + (b.min.z + b.max.z) * 0.5f * sz
            val rx = (b.max.x - b.min.x) * 0.5f * sx + 0.65f
            val ry = (b.max.y - b.min.y) * 0.5f * sy + 0.55f
            val rz = (b.max.z - b.min.z) * 0.5f * sz + 0.65f
            if (cx - rx < focusMinX) focusMinX = cx - rx
            if (cy - ry < focusMinY) focusMinY = cy - ry
            if (cz - rz < focusMinZ) focusMinZ = cz - rz
            if (cx + rx > focusMaxX) focusMaxX = cx + rx
            if (cy + ry > focusMaxY) focusMaxY = cy + ry
            if (cz + rz > focusMaxZ) focusMaxZ = cz + rz
            focusCount++
        }

        val centerX: Float
        val centerY: Float
        val centerZ: Float
        val orthoHalf: Float
        if (focusCount > 0) {
            centerX = (focusMinX + focusMaxX) * 0.5f
            centerY = (focusMinY + focusMaxY) * 0.5f
            centerZ = (focusMinZ + focusMaxZ) * 0.5f
            val dx = (focusMaxX - focusMinX) * 0.5f
            val dy = (focusMaxY - focusMinY) * 0.5f
            val dz = (focusMaxZ - focusMinZ) * 0.5f
            val radius = sqrt(dx * dx + dy * dy + dz * dz)
            // Keep frustum tight (<= 15.5m half-extent) so 1024/2048px texels stay razor-sharp under characters, cows, houses & carts
            orthoHalf = (radius * 1.12f).coerceIn(2.8f, 15.5f)
        } else {
            centerX = 0f; centerY = 0.7f; centerZ = 0f
            orthoHalf = 6.5f
        }

        val lightDist = (orthoHalf * 2.2f).coerceAtLeast(10f)
        val lightEye = Vec3(centerX, centerY, centerZ) + dirToLight * lightDist
        val up = if (abs(dirToLight.y) > 0.95f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        Matrix.setLookAtM(
            shadowLightView, 0,
            lightEye.x, lightEye.y, lightEye.z,
            centerX, centerY, centerZ,
            up.x, up.y, up.z
        )

        // Texel-snap light-space projection origin to eliminate shadow edge crawling during animation
        val texelWorldSize = (2f * orthoHalf) / activeShadowMapSize.coerceAtLeast(256).toFloat()
        val snapX = (floor(shadowLightView[12] / texelWorldSize) * texelWorldSize) - shadowLightView[12]
        val snapY = (floor(shadowLightView[13] / texelWorldSize) * texelWorldSize) - shadowLightView[13]
        shadowLightView[12] += snapX
        shadowLightView[13] += snapY

        Matrix.orthoM(
            shadowLightProj, 0,
            -orthoHalf, orthoHalf,
            -orthoHalf, orthoHalf,
            0.5f, lightDist + orthoHalf * 2.4f
        )
        Matrix.multiplyMM(shadowLightSpace, 0, shadowLightProj, 0, shadowLightView, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, activeShadowMapSize, activeShadowMapSize)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.0f, 1.5f)

        val shadowSingles: List<MeshDrawEntry> = if (
            instancedShadowProgram != 0 &&
            instanceMatrixVbo != 0 &&
            opaqueDraws.size >= InstancedBatchPlanner.MIN_INSTANCED_BATCH_SIZE
        ) {
            val shadowCandidates = ArrayList<InstancedDrawCandidate<MeshDrawEntry>>(opaqueDraws.size)
            for (entry in opaqueDraws) {
                if (!entry.node.castShadow || entry.node.material.opacity < 0.35f) continue
                shadowCandidates.add(
                    InstancedDrawCandidate(
                        payload = entry,
                        meshCacheKey = callbacks.getCachedMeshSignature(entry.mesh),
                        materialSignature = MaterialRenderSignature.from(entry.node.material),
                        worldMatrix = entry.state.worldMatrix,
                        isStaticNonSkinned = entry.node.skeleton == null && entry.node.cloth == null,
                        isSelected = false,
                        isOpaque = true,
                        isMediaPlane = entry.node.mediaPlane != null,
                        hasActiveFacialOverlay = false
                    )
                )
            }
            val shadowPlan = InstancedBatchPlanner.planShadow(shadowCandidates)
            if (shadowPlan.batches.isNotEmpty()) {
                GLES30.glUseProgram(instancedShadowProgram)
                GLES30.glUniformMatrix4fv(uInstShadowLightSpace, 1, false, shadowLightSpace, 0)
                for (batch in shadowPlan.batches) {
                    val rep = batch.items[0]
                    val instanceCount = callbacks.uploadInstanceMatrices(batch.worldMatrices)
                    if (instanceCount > 0) {
                        val gpuMesh = callbacks.getOrUploadGpuMesh(rep.node.sharedMeshId ?: rep.node.id, rep.mesh)
                        callbacks.drawVaoInstanced(gpuMesh, instanceCount)
                    }
                }
            }
            shadowPlan.singles
        } else {
            opaqueDraws
        }

        if (shadowSingles.isNotEmpty()) {
            GLES30.glUseProgram(shadowProgram)
            GLES30.glUniformMatrix4fv(uShadowLightSpace, 1, false, shadowLightSpace, 0)

            for (entry in shadowSingles) {
                if (!entry.node.castShadow || entry.node.material.opacity < 0.35f) continue
                GLES30.glUniformMatrix4fv(uShadowModel, 1, false, entry.state.worldMatrix, 0)
                val skel = entry.node.skeleton
                val useSkinning = skel != null && skel.bones.isNotEmpty()
                val useDqs = useSkinning && entry.node.useDualQuaternionSkinning
                GLES30.glUniform1i(uShadowUseSkinning, if (!useSkinning) 0 else if (useDqs) 2 else 1)
                if (useSkinning) {
                    val palette = callbacks.getOrComputeSkinningPalette(entry.node.id, skel, entry.state.boneRotations, useDqs)
                    GLES30.glUniformMatrix4fv(uShadowBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
                }
                val gpuMesh = callbacks.getOrUploadGpuMesh(entry.node.sharedMeshId ?: entry.node.id, entry.mesh)
                GLES30.glBindVertexArray(gpuMesh.vaoId)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
            GLES30.glBindVertexArray(0)
        }
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
    }

    /**
     * Resets CPU-side handles and shadow cache state without issuing GL delete calls
     * (used on `onSurfaceCreated` after EGL context loss).
     */
    fun resetOnContextLost() {
        shadowFbo = 0
        shadowDepthTex = 0
        shadowFboReady = false
        shadowCacheValid = false
        cachedShadowNodesRef = null
        cachedShadowTimelineRef = null
        cachedShadowFrameBits = Int.MIN_VALUE
        cachedShadowSize = 0
    }

    /**
     * Deletes the shadow FBO and depth texture and clears shadow cache state.
     */
    fun release() {
        if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
        if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
        resetOnContextLost()
    }
}
