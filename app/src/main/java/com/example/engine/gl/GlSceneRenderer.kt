package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.FacialAnimationState
import com.example.engine.animation.IkSolver
import com.example.engine.model.Aabb3D
import com.example.engine.model.BackdropPreset
import com.example.engine.model.CameraPreset
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.CullMode
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkinPreset
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.TimelineState
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class RenderConfig(
    val scene: SceneDocument = SceneDocument(),
    val selectedNodeId: String? = null,
    val selectedBoneId: String? = null,
    val editorMode: EditorMode = EditorMode.OBJECT,
    val editSubMode: EditSubMode = EditSubMode.FACE,
    val selectedElementIndex: Int = 0,
    val shadingMode: ShadingMode = ShadingMode.MATERIAL,
    val transformTool: TransformTool = TransformTool.MOVE,
    val transformAxis: TransformAxis = TransformAxis.ALL,
    val showGrid: Boolean = true,
    val showSkeleton: Boolean = true,
    val showGizmo: Boolean = true,
    val ikEnabled: Boolean = true,
    val selectedIkLimb: IkLimb? = null,
    val showOnionSkin: Boolean = false,
    val onFpsSample: ((Int) -> Unit)? = null,
    val onGizmoLabelsUpdated: ((GizmoScreenLabels) -> Unit)? = null
)

private class GpuMeshHandle(
    val version: Long,
    val vertexCount: Int,
    val indexCount: Int,
    val vaoId: Int,
    val vboIds: IntArray, // 0=pos,1=norm,2=uv,3=jIdx,4=jWgt,5=col,6=ibo
    var lastUsedFrame: Long
) {
    fun release() {
        GLES30.glDeleteBuffers(vboIds.size, vboIds, 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
    }
}

private data class MeshDrawEntry(
    val node: SceneNode,
    val state: EvaluatedNodeState,
    val mesh: MeshData,
    val distSq: Float
)

/**
 * Cached uniform locations for the hardware-instanced PBR/Toon/Solid shader program
 * (INSTANCED_MESH_VERTEX_SHADER + MESH_FRAGMENT_SHADER).
 */
private class InstancedMeshUniforms(program: Int) {
    val uView = GLES30.glGetUniformLocation(program, "uView")
    val uProjection = GLES30.glGetUniformLocation(program, "uProjection")
    val uLightSpaceMatrix = GLES30.glGetUniformLocation(program, "uLightSpaceMatrix")
    val uCameraPos = GLES30.glGetUniformLocation(program, "uCameraPos")
    val uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
    val uRoughness = GLES30.glGetUniformLocation(program, "uRoughness")
    val uMetallic = GLES30.glGetUniformLocation(program, "uMetallic")
    val uOpacity = GLES30.glGetUniformLocation(program, "uOpacity")
    val uSubsurface = GLES30.glGetUniformLocation(program, "uSubsurface")
    val uEmissionColor = GLES30.glGetUniformLocation(program, "uEmissionColor")
    val uEmissionStrength = GLES30.glGetUniformLocation(program, "uEmissionStrength")
    val uUvScale = GLES30.glGetUniformLocation(program, "uUvScale")
    val uNormalStrength = GLES30.glGetUniformLocation(program, "uNormalStrength")
    val uHasTexture = GLES30.glGetUniformLocation(program, "uHasTexture")
    val uTexture = GLES30.glGetUniformLocation(program, "uTexture")
    val uHasMetallicMap = GLES30.glGetUniformLocation(program, "uHasMetallicMap")
    val uMetallicMap = GLES30.glGetUniformLocation(program, "uMetallicMap")
    val uHasRoughnessMap = GLES30.glGetUniformLocation(program, "uHasRoughnessMap")
    val uRoughnessMap = GLES30.glGetUniformLocation(program, "uRoughnessMap")
    val uHasNormalMap = GLES30.glGetUniformLocation(program, "uHasNormalMap")
    val uNormalMap = GLES30.glGetUniformLocation(program, "uNormalMap")
    val uHasReflectionMap = GLES30.glGetUniformLocation(program, "uHasReflectionMap")
    val uReflectionMap = GLES30.glGetUniformLocation(program, "uReflectionMap")
    val uHasShadowMap = GLES30.glGetUniformLocation(program, "uHasShadowMap")
    val uShadowMap = GLES30.glGetUniformLocation(program, "uShadowMap")
    val uShadowLightDir = GLES30.glGetUniformLocation(program, "uShadowLightDir")
    val uShadowTexelSize = GLES30.glGetUniformLocation(program, "uShadowTexelSize")
    val uHighQualityExport = GLES30.glGetUniformLocation(program, "uHighQualityExport")
    val uTextureLodBias = GLES30.glGetUniformLocation(program, "uTextureLodBias")
    val uShadingMode = GLES30.glGetUniformLocation(program, "uShadingMode")
    val uUnlit = GLES30.glGetUniformLocation(program, "uUnlit")
    val uIsSelected = GLES30.glGetUniformLocation(program, "uIsSelected")
    val uUseVertexColors = GLES30.glGetUniformLocation(program, "uUseVertexColors")
    val uGhostColor = GLES30.glGetUniformLocation(program, "uGhostColor")
    val uGhostAlpha = GLES30.glGetUniformLocation(program, "uGhostAlpha")
    val uChromaKeyMode = GLES30.glGetUniformLocation(program, "uChromaKeyMode")
    val uChromaThreshold = GLES30.glGetUniformLocation(program, "uChromaThreshold")
    val uEmissiveBoost = GLES30.glGetUniformLocation(program, "uEmissiveBoost")
    val uFogEnabled = GLES30.glGetUniformLocation(program, "uFogEnabled")
    val uFogDistance = GLES30.glGetUniformLocation(program, "uFogDistance")
    val uFogOpacity = GLES30.glGetUniformLocation(program, "uFogOpacity")
    val uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
    val uExposure = GLES30.glGetUniformLocation(program, "uExposure")
    val uSkyZenithLinear = GLES30.glGetUniformLocation(program, "uSkyZenithLinear")
    val uSkyGroundLinear = GLES30.glGetUniformLocation(program, "uSkyGroundLinear")
    val uRimWarmColor = GLES30.glGetUniformLocation(program, "uRimWarmColor")
    val uRimWarmStrength = GLES30.glGetUniformLocation(program, "uRimWarmStrength")
    val uLightCount = GLES30.glGetUniformLocation(program, "uLightCount")
    val uLightPos = GLES30.glGetUniformLocation(program, "uLightPos")
    val uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
    val uLightColor = GLES30.glGetUniformLocation(program, "uLightColor")
    val uLightIntensity = GLES30.glGetUniformLocation(program, "uLightIntensity")
    val uLightRange = GLES30.glGetUniformLocation(program, "uLightRange")
    val uLightSpotCos = GLES30.glGetUniformLocation(program, "uLightSpotCos")
    val uLightType = GLES30.glGetUniformLocation(program, "uLightType")
}

/**
 * High-performance OpenGL ES 3.0 Scene Renderer featuring:
 * - Linear PBR workflow with sRGB decoding, Cook-Torrance GGX specular, ACES tone mapping, and sRGB gamma encoding
 * - Real-time 1024x1024 Directional Shadow Map FBO with 3x3 PCF soft filtering + ground contact occlusion
 * - Inverse-transpose normal matrix for accurate non-uniform scale lighting
 * - Full PBR texture channel support (Albedo, Metallic, Roughness, Tangent-free Normal maps)
 * - Back-to-front alpha transparency sorting (opacity down to 0.0)
 * - Persistent VAO + VBO + IBO GPU mesh caching & live procedural 3D Sky Dome
 * - Real-time 3D IK diamond handles, onion skinning ghosts, and accurate Scene Camera orientation
 */
class GlSceneRenderer : GLSurfaceView.Renderer {

    companion object {
        private const val LIVE_SHADOW_MAP_SIZE = 1024
        private const val EXPORT_SHADOW_MAP_SIZE = 2048
        private const val ULTRA_SHADOW_MAP_SIZE = 4096
        private const val MAX_EXPORT_FBO_DIM = 4096
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF

        /**
         * Computes the internal supersampled offscreen render resolution (up to 4K 3840x2160 / 4096px)
         * preserving exact aspect ratio and even dimensions.
         * - 720p @ 2.0x -> 2560x1440 (2.5K internal)
         * - 1080p @ 2.0x -> 3840x2160 (4K internal)
         * - 2K @ 1.5x -> 3840x2160 (4K internal)
         * - 4K @ 1.0x..2.0x -> 3840x2160 (Native 4K)
         */
        internal fun computeExportInternalResolution(
            outWidth: Int,
            outHeight: Int,
            requestedScale: Float,
            maxGpuDim: Int = MAX_EXPORT_FBO_DIM
        ): Pair<Int, Int> {
            val safeOutW = outWidth.coerceAtLeast(64)
            val safeOutH = outHeight.coerceAtLeast(64)
            val hwCap = maxGpuDim.coerceIn(1024, MAX_EXPORT_FBO_DIM)
            val outMax = maxOf(safeOutW, safeOutH)
            // Keep native 4K (3840px+) pixel-aligned 1:1 with 4x MSAA + CAS instead of fractional 1.067x resampling
            val ssaaCap = if (outMax >= 3840) outMax.coerceAtMost(hwCap) else minOf(hwCap, 3840)
            val scale = requestedScale.coerceIn(1.0f, 2.0f)
            var targetW = ((safeOutW * scale) + 0.5f).toInt().coerceAtLeast(safeOutW)
            var targetH = ((safeOutH * scale) + 0.5f).toInt().coerceAtLeast(safeOutH)
            if (targetW > ssaaCap || targetH > ssaaCap) {
                val down = minOf(ssaaCap.toFloat() / targetW.toFloat(), ssaaCap.toFloat() / targetH.toFloat())
                targetW = ((targetW * down) + 0.5f).toInt().coerceAtLeast(safeOutW.coerceAtMost(hwCap))
                targetH = ((targetH * down) + 0.5f).toInt().coerceAtLeast(safeOutH.coerceAtMost(hwCap))
            }
            targetW = ((targetW / 2) * 2).coerceAtLeast(64)
            targetH = ((targetH / 2) * 2).coerceAtLeast(64)
            return targetW to targetH
        }

        /**
         * Computes watertight position-averaged smooth normals per vertex so back-face/clip-space
         * silhouette outlines wrap sharp-edged cubes, cylinders, 3D text, and characters seamlessly
         * with zero corner gaps.
         */
        internal fun computePositionAveragedSmoothNormals(
            vertices: FloatArray,
            normals: FloatArray,
            vertexCount: Int
        ): FloatArray {
            val vc = vertexCount.coerceAtLeast(0)
            val out = FloatArray(vc * 3)
            if (vc == 0) return out
            val accMap = HashMap<Long, FloatArray>(vc)
            val keys = LongArray(vc)
            for (i in 0 until vc) {
                val base = i * 3
                val px = if (base < vertices.size) vertices[base] else 0f
                val py = if (base + 1 < vertices.size) vertices[base + 1] else 0f
                val pz = if (base + 2 < vertices.size) vertices[base + 2] else 0f
                val kx = (kotlin.math.round(px * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val ky = (kotlin.math.round(py * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val kz = (kotlin.math.round(pz * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val key = (kx shl 40) or (ky shl 20) or kz
                keys[i] = key
                val nx = if (base < normals.size) normals[base] else 0f
                val ny = if (base + 1 < normals.size) normals[base + 1] else 1f
                val nz = if (base + 2 < normals.size) normals[base + 2] else 0f
                val acc = accMap.getOrPut(key) { FloatArray(3) }
                acc[0] += nx
                acc[1] += ny
                acc[2] += nz
            }
            for (i in 0 until vc) {
                val base = i * 3
                val acc = accMap[keys[i]]
                val sx = acc?.get(0) ?: 0f
                val sy = acc?.get(1) ?: 1f
                val sz = acc?.get(2) ?: 0f
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len > 1e-5f) {
                    out[base] = sx / len
                    out[base + 1] = sy / len
                    out[base + 2] = sz / len
                } else {
                    out[base] = if (base < normals.size) normals[base] else 0f
                    out[base + 1] = if (base + 1 < normals.size) normals[base + 1] else 1f
                    out[base + 2] = if (base + 2 < normals.size) normals[base + 2] else 0f
                }
            }
            return out
        }
    }

    @Volatile
    var config: RenderConfig = RenderConfig()

    /**
     * Zero-lag real-time camera override written directly from [ViewportSurface] during active
     * pinch-to-zoom, pan, and orbit gestures so the GL thread renders at full 60-120fps without
     * waiting for Compose recomposition or ViewModel StateFlow round-trips.
     */
    @Volatile
    var liveCameraOverride: ViewportCameraState? = null

    /**
     * Enable Pro 4K-Grade offline render pipeline (4x MSAA + up to 2.0x 4K Supersampled FBO +
     * 16-tap rotated Poisson 2K/4K shadows + 16x Anisotropic 4K textures + Lanczos-2 + FXAA-lite +
     * Dual-Frequency CAS + Micro-Detail Clarity + Cinema Polish + IGN dithering).
     */
    @Volatile
    var exportHighQuality: Boolean = false

    @Volatile
    var exportSupersampleScale: Float = 2.0f

    @Volatile
    var exportSharpness: Float = 0.62f

    @Volatile
    var exportDetailClarity: Float = 0.48f

    @Volatile
    var exportCinemaTone: Boolean = true

    @Volatile
    var exportShadowMapTarget: Int = EXPORT_SHADOW_MAP_SIZE

    private var skyProgram = 0
    private var infiniteGridProgram = 0
    private var outlineProgram = 0
    private var shadowProgram = 0
    private var instancedShadowProgram = 0
    private var meshProgram = 0
    private var instancedMeshProgram = 0
    private var lineProgram = 0
    private var postClarityProgram = 0
    private var viewportW = 1
    private var viewportH = 1
    private var frameCounter = 0L

    // Shadow Map FBO (1024px live viewport, 2048px high-clarity export)
    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var shadowFboReady = false
    private var activeShadowMapSize = LIVE_SHADOW_MAP_SIZE
    private var maxAnisotropy = 1f

    // Offscreen 4x MSAA + Supersampled Export FBO + Resolve Texture for CAS Clarity Pass
    private var exportMsaaFbo = 0
    private var exportMsaaColorRb = 0
    private var exportMsaaDepthRb = 0
    private var exportResolveFbo = 0
    private var exportResolveTex = 0
    private var exportResolveDepthRb = 0
    private var exportRenderW = 0
    private var exportRenderH = 0
    private var exportUseMsaa = false
    private var exportFboReady = false

    // FPS tracking (zero allocation)
    private var fpsWindowStartNs = 0L
    private var fpsFrameAcc = 0

    // Reusable unit cube mesh for lightweight 3D procedural facial animation parts
    private val faceUnitCubeMesh: MeshData by lazy { PrimitiveMeshFactory.createCube(1f) }
    private val faceEyelidMat = MaterialData(baseColor = 0xFFD99F78, roughness = 0.65f, metallic = 0.0f)
    private val faceBrowMat = MaterialData(baseColor = 0xFF1E1410, roughness = 0.72f, metallic = 0.0f)
    private val faceMouthCavityMat = MaterialData(baseColor = 0xFF280E14, roughness = 0.85f, metallic = 0.0f)
    private val faceTeethMat = MaterialData(baseColor = 0xFFF8FAFC, roughness = 0.35f, metallic = 0.0f)
    private val faceLipMat = MaterialData(baseColor = 0xFF8C4646, roughness = 0.60f, metallic = 0.0f)
    private val faceWideScleraMat = MaterialData(baseColor = 0xFFF8FAFC, roughness = 0.25f, metallic = 0.0f)
    private val faceWidePupilMat = MaterialData(baseColor = 0xFF11141C, roughness = 0.18f, metallic = 0.0f)

    // Cached uniform locations for skyProgram
    private var uSkyZenith = -1
    private var uSkyHorizon = -1
    private var uSkyGround = -1
    private var uSkySun = -1
    private var uSkyShift = -1
    private var uSkySunAzimuthShift = -1
    private var uSkySunElevShift = -1
    private var uSkySunStrength = -1
    private var uSkyAspect = -1

    // Cached uniform locations for infiniteGridProgram
    private var uGridSnapOriginXZ = -1
    private var uGridPlaneExtent = -1
    private var uGridViewProj = -1
    private var uGridLightSpace = -1
    private var uGridCameraPos = -1
    private var uGridScaleDist = -1
    private var uGridLodCells = -1
    private var uGridLodWeights = -1
    private var uGridBgColor = -1
    private var uGridHasShadowMap = -1
    private var uGridShadowMap = -1
    private var uGridShadowTexelSize = -1

    // Cached uniform locations for outlineProgram
    private var uOutlineModel = -1
    private var uOutlineNormalMat = -1
    private var uOutlineView = -1
    private var uOutlineProj = -1
    private var uOutlineUseSkinning = -1
    private var uOutlineBoneMatrices = -1
    private var uOutlineViewportSize = -1
    private var uOutlinePx = -1
    private var uOutlineColor = -1

    // Cached uniform locations for shadowProgram & instanced programs
    private var uShadowModel = -1
    private var uShadowLightSpace = -1
    private var uShadowUseSkinning = -1
    private var uShadowBoneMatrices = -1
    private var uInstShadowLightSpace = -1
    private var instMeshUniforms: InstancedMeshUniforms? = null

    // Cached uniform locations for meshProgram
    private var uModel = -1
    private var uNormalMatrix = -1
    private var uView = -1
    private var uProjection = -1
    private var uLightSpaceMatrix = -1
    private var uCameraPos = -1
    private var uBaseColor = -1
    private var uRoughness = -1
    private var uMetallic = -1
    private var uOpacity = -1
    private var uSubsurface = -1
    private var uEmissionColor = -1
    private var uEmissionStrength = -1
    private var uUvScale = -1
    private var uNormalStrength = -1
    private var uHasTexture = -1
    private var uTexture = -1
    private var uHasMetallicMap = -1
    private var uMetallicMap = -1
    private var uHasRoughnessMap = -1
    private var uRoughnessMap = -1
    private var uHasNormalMap = -1
    private var uNormalMap = -1
    private var uHasReflectionMap = -1
    private var uReflectionMap = -1
    private var uHasShadowMap = -1
    private var uShadowMap = -1
    private var uShadowLightDir = -1
    private var uShadowTexelSize = -1
    private var uHighQualityExport = -1
    private var uTextureLodBias = -1
    private var uShadingMode = -1
    private var uUnlit = -1
    private var uIsSelected = -1
    private var uUseVertexColors = -1
    private var uGhostColor = -1
    private var uGhostAlpha = -1
    private var uChromaKeyMode = -1
    private var uChromaThreshold = -1
    private var uEmissiveBoost = -1
    private var uFogEnabled = -1
    private var uFogDistance = -1
    private var uFogOpacity = -1
    private var uFogColor = -1
    private var uExposure = -1
    private var uSkyZenithLinear = -1
    private var uSkyGroundLinear = -1
    private var uRimWarmColor = -1
    private var uRimWarmStrength = -1
    private var uUseSkinning = -1
    private var uBoneMatrices = -1
    private var uLightCount = -1
    private var uLightPos = -1
    private var uLightDir = -1
    private var uLightColor = -1
    private var uLightIntensity = -1
    private var uLightRange = -1
    private var uLightSpotCos = -1
    private var uLightType = -1

    // Cached uniform locations for lineProgram
    private var uLineViewProj = -1
    private var uLinePointSize = -1
    private var uLineIsPoint = -1

    // Cached uniform locations for postClarityProgram (export Lanczos-2 + FXAA + CAS + Cinema + IGN dither)
    private var uPostSceneTex = -1
    private var uPostTexelSize = -1
    private var uPostOutTexelSize = -1
    private var uPostScaleRatio = -1
    private var uPostSharpness = -1
    private var uPostDetailClarity = -1
    private var uPostCinemaTone = -1

    // Shared pure-Kotlin 3D viewport picker (gizmo axes, IK handles, bones, objects)
    private val picker = SceneViewportPicker()
    private val horizonHillsCache = HashMap<SkyEnvironmentPreset, MeshData>()
    private val horizonHillsIdentity = Math3D.identity()
    private val horizonHillsMaterial = MaterialData(
        baseColor = 0xFFFFFFFF,
        roughness = 1.0f,
        metallic = 0.0f,
        unlit = true,
        cullMode = CullMode.NONE
    )
    private val tempBillboardMat = FloatArray(16)

    // Persistent GPU VAO/VBO & LRU texture caches (bounded for 512x512 procedural maps)
    private val gpuMeshCache = HashMap<String, GpuMeshHandle>()
    private val textureCache = LinkedHashMap<String, Int>(24, 0.75f, true)
    private var skyVao = 0
    private var skyVbo = 0
    private var defaultWhiteTex = 0
    private var gridVao = 0
    private var gridVbo = 0
    private var gridVertexCount = 0

    // Reusable dynamic buffers & scratch arrays to prevent GC churn during 60-120fps playback
    private var dynamicLineVbo = 0
    private var dynamicLineVboCapacityBytes = 0
    private var dynamicLineBuffer: FloatBuffer = allocateDirectFloatBuffer(4096)
    private var wireframeWorldVertsBuffer: FloatArray = FloatArray(1024 * 3)
    private var instanceMatrixVbo = 0
    private var instanceMatrixVboCapacityBytes = 0
    private var instanceMatrixFloatBuffer: FloatBuffer = allocateDirectFloatBuffer(64 * 16)
    private val meshSignatureCache = HashMap<Long, String>(64)

    private data class CachedEvalSnapshot(
        val nodes: List<SceneNode>,
        val timeline: TimelineState,
        val audioTrack: com.example.engine.model.AudioTrackData?,
        val frameBits: Int,
        val evaluated: EvaluatedScene
    )

    // Zero-lag frame caches (skip redundant AnimationEvaluator, Shadow FBO, and Skinning Palette recomputations)
    @Volatile
    private var cachedEvalSnapshot: CachedEvalSnapshot? = null

    private var cachedShadowNodesRef: List<SceneNode>? = null
    private var cachedShadowTimelineRef: TimelineState? = null
    private var cachedShadowFrameBits: Int = Int.MIN_VALUE
    private var cachedShadowSize: Int = 0
    private var cachedShadowDirX: Float = Float.NaN
    private var cachedShadowDirY: Float = Float.NaN
    private var cachedShadowDirZ: Float = Float.NaN
    private var shadowCacheValid: Boolean = false

    private val frameSkinPaletteCache = HashMap<String, FloatArray>(16)
    private var lastEmittedGizmoLabels: GizmoScreenLabels? = null

    @Volatile
    var activeDragAxisOverride: GizmoAxisHit = GizmoAxisHit.NONE

    private val lightPosArr = FloatArray(12)
    private val lightDirArr = FloatArray(12)
    private val lightColorArr = FloatArray(12)
    private val lightIntArr = FloatArray(4)
    private val lightRangeArr = FloatArray(4)
    private val lightSpotCosArr = FloatArray(8)
    private val lightTypeArr = IntArray(4)
    private val tempViewMat = FloatArray(16)
    private val tempProjMat = FloatArray(16)
    private val tempViewProj = FloatArray(16)
    private val tempNormalMat = FloatArray(9)
    private val shadowLightView = FloatArray(16)
    private val shadowLightProj = FloatArray(16)
    private val shadowLightSpace = FloatArray(16)
    private val opaqueDraws = ArrayList<MeshDrawEntry>(32)
    private val transparentDraws = ArrayList<MeshDrawEntry>(8)

    private val lastViewMatrix = Math3D.identity()
    private val lastProjMatrix = Math3D.identity()
    @Volatile
    private var lastCameraPos = Vec3(0f, 1.8f, 5.5f)

    private var initialized = false

    fun initGl() {
        if (initialized) return
        skyProgram = ShaderLibrary.compileProgram(ShaderLibrary.SKY_VERTEX_SHADER, ShaderLibrary.SKY_FRAGMENT_SHADER)
        infiniteGridProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INFINITE_GRID_VERTEX_SHADER,
            ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER
        )
        outlineProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.OUTLINE_VERTEX_SHADER,
            ShaderLibrary.OUTLINE_FRAGMENT_SHADER
        )
        shadowProgram = ShaderLibrary.compileProgram(ShaderLibrary.SHADOW_VERTEX_SHADER, ShaderLibrary.SHADOW_FRAGMENT_SHADER)
        instancedShadowProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INSTANCED_SHADOW_VERTEX_SHADER,
            ShaderLibrary.SHADOW_FRAGMENT_SHADER
        )
        meshProgram = ShaderLibrary.compileProgram(ShaderLibrary.MESH_VERTEX_SHADER, ShaderLibrary.MESH_FRAGMENT_SHADER)
        instancedMeshProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INSTANCED_MESH_VERTEX_SHADER,
            ShaderLibrary.MESH_FRAGMENT_SHADER
        )
        lineProgram = ShaderLibrary.compileProgram(ShaderLibrary.LINE_VERTEX_SHADER, ShaderLibrary.LINE_FRAGMENT_SHADER)
        if (exportHighQuality) {
            postClarityProgram = ShaderLibrary.compileProgram(
                ShaderLibrary.POST_CLARITY_VERTEX_SHADER,
                ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER
            )
        }

        // Cache sky uniforms
        uSkyZenith = GLES30.glGetUniformLocation(skyProgram, "uZenithColor")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProgram, "uHorizonColor")
        uSkyGround = GLES30.glGetUniformLocation(skyProgram, "uGroundColor")
        uSkySun = GLES30.glGetUniformLocation(skyProgram, "uSunColor")
        uSkyShift = GLES30.glGetUniformLocation(skyProgram, "uHorizonShift")
        uSkySunAzimuthShift = GLES30.glGetUniformLocation(skyProgram, "uSunAzimuthShift")
        uSkySunElevShift = GLES30.glGetUniformLocation(skyProgram, "uSunElevShift")
        uSkySunStrength = GLES30.glGetUniformLocation(skyProgram, "uSunStrength")
        uSkyAspect = GLES30.glGetUniformLocation(skyProgram, "uAspect")

        // Cache infinite studio floor grid uniforms
        uGridSnapOriginXZ = GLES30.glGetUniformLocation(infiniteGridProgram, "uSnapOriginXZ")
        uGridPlaneExtent = GLES30.glGetUniformLocation(infiniteGridProgram, "uPlaneExtent")
        uGridViewProj = GLES30.glGetUniformLocation(infiniteGridProgram, "uViewProj")
        uGridLightSpace = GLES30.glGetUniformLocation(infiniteGridProgram, "uLightSpaceMatrix")
        uGridCameraPos = GLES30.glGetUniformLocation(infiniteGridProgram, "uCameraPos")
        uGridScaleDist = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridScaleDist")
        uGridLodCells = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridLodCells")
        uGridLodWeights = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridLodWeights")
        uGridBgColor = GLES30.glGetUniformLocation(infiniteGridProgram, "uBgColor")
        uGridHasShadowMap = GLES30.glGetUniformLocation(infiniteGridProgram, "uHasShadowMap")
        uGridShadowMap = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowMap")
        uGridShadowTexelSize = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowTexelSize")

        // Cache silhouette selection outline uniforms
        uOutlineModel = GLES30.glGetUniformLocation(outlineProgram, "uModel")
        uOutlineNormalMat = GLES30.glGetUniformLocation(outlineProgram, "uNormalMatrix")
        uOutlineView = GLES30.glGetUniformLocation(outlineProgram, "uView")
        uOutlineProj = GLES30.glGetUniformLocation(outlineProgram, "uProjection")
        uOutlineUseSkinning = GLES30.glGetUniformLocation(outlineProgram, "uUseSkinning")
        uOutlineBoneMatrices = GLES30.glGetUniformLocation(outlineProgram, "uBoneMatrices")
        uOutlineViewportSize = GLES30.glGetUniformLocation(outlineProgram, "uViewportSize")
        uOutlinePx = GLES30.glGetUniformLocation(outlineProgram, "uOutlinePx")
        uOutlineColor = GLES30.glGetUniformLocation(outlineProgram, "uOutlineColor")

        // Cache shadow pass & instanced uniforms
        uShadowModel = GLES30.glGetUniformLocation(shadowProgram, "uModel")
        uShadowLightSpace = GLES30.glGetUniformLocation(shadowProgram, "uLightSpaceMatrix")
        uShadowUseSkinning = GLES30.glGetUniformLocation(shadowProgram, "uUseSkinning")
        uShadowBoneMatrices = GLES30.glGetUniformLocation(shadowProgram, "uBoneMatrices")
        uInstShadowLightSpace = if (instancedShadowProgram != 0) {
            GLES30.glGetUniformLocation(instancedShadowProgram, "uLightSpaceMatrix")
        } else {
            -1
        }
        instMeshUniforms = if (instancedMeshProgram != 0) InstancedMeshUniforms(instancedMeshProgram) else null

        // Cache mesh uniforms
        uModel = GLES30.glGetUniformLocation(meshProgram, "uModel")
        uNormalMatrix = GLES30.glGetUniformLocation(meshProgram, "uNormalMatrix")
        uView = GLES30.glGetUniformLocation(meshProgram, "uView")
        uProjection = GLES30.glGetUniformLocation(meshProgram, "uProjection")
        uLightSpaceMatrix = GLES30.glGetUniformLocation(meshProgram, "uLightSpaceMatrix")
        uCameraPos = GLES30.glGetUniformLocation(meshProgram, "uCameraPos")
        uBaseColor = GLES30.glGetUniformLocation(meshProgram, "uBaseColor")
        uRoughness = GLES30.glGetUniformLocation(meshProgram, "uRoughness")
        uMetallic = GLES30.glGetUniformLocation(meshProgram, "uMetallic")
        uOpacity = GLES30.glGetUniformLocation(meshProgram, "uOpacity")
        uSubsurface = GLES30.glGetUniformLocation(meshProgram, "uSubsurface")
        uEmissionColor = GLES30.glGetUniformLocation(meshProgram, "uEmissionColor")
        uEmissionStrength = GLES30.glGetUniformLocation(meshProgram, "uEmissionStrength")
        uUvScale = GLES30.glGetUniformLocation(meshProgram, "uUvScale")
        uNormalStrength = GLES30.glGetUniformLocation(meshProgram, "uNormalStrength")
        uHasTexture = GLES30.glGetUniformLocation(meshProgram, "uHasTexture")
        uTexture = GLES30.glGetUniformLocation(meshProgram, "uTexture")
        uHasMetallicMap = GLES30.glGetUniformLocation(meshProgram, "uHasMetallicMap")
        uMetallicMap = GLES30.glGetUniformLocation(meshProgram, "uMetallicMap")
        uHasRoughnessMap = GLES30.glGetUniformLocation(meshProgram, "uHasRoughnessMap")
        uRoughnessMap = GLES30.glGetUniformLocation(meshProgram, "uRoughnessMap")
        uHasNormalMap = GLES30.glGetUniformLocation(meshProgram, "uHasNormalMap")
        uNormalMap = GLES30.glGetUniformLocation(meshProgram, "uNormalMap")
        uHasReflectionMap = GLES30.glGetUniformLocation(meshProgram, "uHasReflectionMap")
        uReflectionMap = GLES30.glGetUniformLocation(meshProgram, "uReflectionMap")
        uHasShadowMap = GLES30.glGetUniformLocation(meshProgram, "uHasShadowMap")
        uShadowMap = GLES30.glGetUniformLocation(meshProgram, "uShadowMap")
        uShadowLightDir = GLES30.glGetUniformLocation(meshProgram, "uShadowLightDir")
        uShadowTexelSize = GLES30.glGetUniformLocation(meshProgram, "uShadowTexelSize")
        uHighQualityExport = GLES30.glGetUniformLocation(meshProgram, "uHighQualityExport")
        uTextureLodBias = GLES30.glGetUniformLocation(meshProgram, "uTextureLodBias")
        uShadingMode = GLES30.glGetUniformLocation(meshProgram, "uShadingMode")
        uUnlit = GLES30.glGetUniformLocation(meshProgram, "uUnlit")
        uIsSelected = GLES30.glGetUniformLocation(meshProgram, "uIsSelected")
        uUseVertexColors = GLES30.glGetUniformLocation(meshProgram, "uUseVertexColors")
        uGhostColor = GLES30.glGetUniformLocation(meshProgram, "uGhostColor")
        uGhostAlpha = GLES30.glGetUniformLocation(meshProgram, "uGhostAlpha")
        uChromaKeyMode = GLES30.glGetUniformLocation(meshProgram, "uChromaKeyMode")
        uChromaThreshold = GLES30.glGetUniformLocation(meshProgram, "uChromaThreshold")
        uEmissiveBoost = GLES30.glGetUniformLocation(meshProgram, "uEmissiveBoost")
        uFogEnabled = GLES30.glGetUniformLocation(meshProgram, "uFogEnabled")
        uFogDistance = GLES30.glGetUniformLocation(meshProgram, "uFogDistance")
        uFogOpacity = GLES30.glGetUniformLocation(meshProgram, "uFogOpacity")
        uFogColor = GLES30.glGetUniformLocation(meshProgram, "uFogColor")
        uExposure = GLES30.glGetUniformLocation(meshProgram, "uExposure")
        uSkyZenithLinear = GLES30.glGetUniformLocation(meshProgram, "uSkyZenithLinear")
        uSkyGroundLinear = GLES30.glGetUniformLocation(meshProgram, "uSkyGroundLinear")
        uRimWarmColor = GLES30.glGetUniformLocation(meshProgram, "uRimWarmColor")
        uRimWarmStrength = GLES30.glGetUniformLocation(meshProgram, "uRimWarmStrength")
        uUseSkinning = GLES30.glGetUniformLocation(meshProgram, "uUseSkinning")
        uBoneMatrices = GLES30.glGetUniformLocation(meshProgram, "uBoneMatrices")
        uLightCount = GLES30.glGetUniformLocation(meshProgram, "uLightCount")
        uLightPos = GLES30.glGetUniformLocation(meshProgram, "uLightPos")
        uLightDir = GLES30.glGetUniformLocation(meshProgram, "uLightDir")
        uLightColor = GLES30.glGetUniformLocation(meshProgram, "uLightColor")
        uLightIntensity = GLES30.glGetUniformLocation(meshProgram, "uLightIntensity")
        uLightRange = GLES30.glGetUniformLocation(meshProgram, "uLightRange")
        uLightSpotCos = GLES30.glGetUniformLocation(meshProgram, "uLightSpotCos")
        uLightType = GLES30.glGetUniformLocation(meshProgram, "uLightType")

        uLineViewProj = GLES30.glGetUniformLocation(lineProgram, "uViewProj")
        uLinePointSize = GLES30.glGetUniformLocation(lineProgram, "uPointSize")
        uLineIsPoint = GLES30.glGetUniformLocation(lineProgram, "uIsPoint")
        if (postClarityProgram != 0) {
            uPostSceneTex = GLES30.glGetUniformLocation(postClarityProgram, "uSceneTex")
            uPostTexelSize = GLES30.glGetUniformLocation(postClarityProgram, "uTexelSize")
            uPostOutTexelSize = GLES30.glGetUniformLocation(postClarityProgram, "uOutTexelSize")
            uPostScaleRatio = GLES30.glGetUniformLocation(postClarityProgram, "uScaleRatio")
            uPostSharpness = GLES30.glGetUniformLocation(postClarityProgram, "uSharpness")
            uPostDetailClarity = GLES30.glGetUniformLocation(postClarityProgram, "uDetailClarity")
            uPostCinemaTone = GLES30.glGetUniformLocation(postClarityProgram, "uCinemaTone")
        }

        // Detect hardware anisotropic filtering capability (up to 16x) for razor-sharp oblique surface textures
        maxAnisotropy = 1f
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        if (extensions.contains("GL_EXT_texture_filter_anisotropic")) {
            val aniso = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, aniso, 0)
            if (aniso[0] >= 2f) {
                maxAnisotropy = aniso[0].coerceAtMost(16f)
            }
        }

        // Bind every PBR & shadow sampler uniform upfront to its own dedicated texture unit (0..5)
        if (meshProgram != 0) {
            GLES30.glUseProgram(meshProgram)
            GLES30.glUniform1i(uTexture, 0)
            GLES30.glUniform1i(uMetallicMap, 1)
            GLES30.glUniform1i(uRoughnessMap, 2)
            GLES30.glUniform1i(uNormalMap, 3)
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uReflectionMap, 5)
            GLES30.glUseProgram(0)
        }
        val instU = instMeshUniforms
        if (instancedMeshProgram != 0 && instU != null) {
            GLES30.glUseProgram(instancedMeshProgram)
            GLES30.glUniform1i(instU.uTexture, 0)
            GLES30.glUniform1i(instU.uMetallicMap, 1)
            GLES30.glUniform1i(instU.uRoughnessMap, 2)
            GLES30.glUniform1i(instU.uNormalMap, 3)
            GLES30.glUniform1i(instU.uShadowMap, 4)
            GLES30.glUniform1i(instU.uReflectionMap, 5)
            GLES30.glUseProgram(0)
        }

        initDefaultWhiteTexture()
        initSkyVao()
        initStaticGridVao()
        initShadowMapFbo()

        val dynBuf = IntArray(2)
        GLES30.glGenBuffers(2, dynBuf, 0)
        dynamicLineVbo = dynBuf[0]
        instanceMatrixVbo = dynBuf[1]
        instanceMatrixVboCapacityBytes = 0

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        initialized = true
    }

    private fun initDefaultWhiteTexture() {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        defaultWhiteTex = ids[0]
        if (defaultWhiteTex == 0) return
        val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
            put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte())
            position(0)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixel
        )
        for (unit in 0..5) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun initSkyVao() {
        val skyTri = floatArrayOf(
            -1.0f, -1.0f,
             3.0f, -1.0f,
            -1.0f,  3.0f
        )
        val buf = allocateDirectFloatBuffer(skyTri.size).apply { put(skyTri); position(0) }
        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        skyVao = vaoArr[0]
        skyVbo = vboArr[0]
        GLES30.glBindVertexArray(skyVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, skyTri.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun initShadowMapFbo() {
        shadowFboReady = false
        val maxTex = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTex, 0)
        val maxTexSize = maxTex[0].coerceAtLeast(LIVE_SHADOW_MAP_SIZE)
        val desiredSize = if (exportHighQuality) {
            when {
                exportShadowMapTarget >= ULTRA_SHADOW_MAP_SIZE && maxTexSize >= ULTRA_SHADOW_MAP_SIZE -> ULTRA_SHADOW_MAP_SIZE
                maxTexSize >= EXPORT_SHADOW_MAP_SIZE -> EXPORT_SHADOW_MAP_SIZE
                else -> LIVE_SHADOW_MAP_SIZE
            }
        } else {
            LIVE_SHADOW_MAP_SIZE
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

    private fun releaseExportFbos() {
        if (exportMsaaFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(exportMsaaFbo), 0)
        if (exportMsaaColorRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportMsaaColorRb), 0)
        if (exportMsaaDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportMsaaDepthRb), 0)
        if (exportResolveFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(exportResolveFbo), 0)
        if (exportResolveTex != 0) GLES30.glDeleteTextures(1, intArrayOf(exportResolveTex), 0)
        if (exportResolveDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportResolveDepthRb), 0)
        exportMsaaFbo = 0
        exportMsaaColorRb = 0
        exportMsaaDepthRb = 0
        exportResolveFbo = 0
        exportResolveTex = 0
        exportResolveDepthRb = 0
        exportRenderW = 0
        exportRenderH = 0
        exportUseMsaa = false
        exportFboReady = false
    }

    /**
     * Allocates (or reuses) a 4K-capable offscreen 4x MSAA + up to 2.0x Supersampled FBO and resolve texture
     * for razor-sharp 720p (2.5K internal), 1080p (4K internal), 2K (4K internal), and native 4K UHD export.
     */
    private fun ensureExportFbos(outWidth: Int, outHeight: Int): Boolean {
        if (!exportHighQuality || postClarityProgram == 0 || skyVao == 0) return false
        val maxTexArr = IntArray(1)
        val maxRbArr = IntArray(1)
        val maxSamplesArr = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_RENDERBUFFER_SIZE, maxRbArr, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, maxSamplesArr, 0)

        val gpuCap = minOf(
            maxTexArr[0].coerceAtLeast(1024),
            maxRbArr[0].coerceAtLeast(1024),
            MAX_EXPORT_FBO_DIM
        )
        val (primaryW, primaryH) = computeExportInternalResolution(outWidth, outHeight, exportSupersampleScale, gpuCap)
        if (exportFboReady && exportRenderW == primaryW && exportRenderH == primaryH) {
            return true
        }

        val fallbackW = ((outWidth.coerceAtMost(gpuCap) / 2) * 2).coerceAtLeast(64)
        val fallbackH = ((outHeight.coerceAtMost(gpuCap) / 2) * 2).coerceAtLeast(64)
        val sizeCandidates = buildList {
            add(primaryW to primaryH)
            if (fallbackW != primaryW || fallbackH != primaryH) {
                add(fallbackW to fallbackH)
            }
        }

        for ((targetW, targetH) in sizeCandidates) {
            releaseExportFbos()

            // 1. Resolve texture FBO (receives MSAA blit or direct supersampled draw)
            val resolveFboArr = IntArray(1)
            val resolveTexArr = IntArray(1)
            GLES30.glGenFramebuffers(1, resolveFboArr, 0)
            GLES30.glGenTextures(1, resolveTexArr, 0)
            exportResolveFbo = resolveFboArr[0]
            exportResolveTex = resolveTexArr[0]
            if (exportResolveFbo == 0 || exportResolveTex == 0) {
                releaseExportFbos()
                continue
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, exportResolveTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                targetW, targetH, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportResolveFbo)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, exportResolveTex, 0
            )
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                releaseExportFbos()
                continue
            }

            // 2. Try 4x MSAA (with automatic 2x MSAA step-down for very large 4K tile memory budgets)
            val desiredSamples = minOf(4, maxSamplesArr[0].coerceAtLeast(0))
            if (desiredSamples >= 2) {
                val msaaFboArr = IntArray(1)
                val msaaRbs = IntArray(2)
                GLES30.glGenFramebuffers(1, msaaFboArr, 0)
                GLES30.glGenRenderbuffers(2, msaaRbs, 0)
                exportMsaaFbo = msaaFboArr[0]
                exportMsaaColorRb = msaaRbs[0]
                exportMsaaDepthRb = msaaRbs[1]

                fun tryMsaa(samples: Int, depthFormat: Int): Boolean {
                    // Drain any prior GL error before checking allocation status
                    while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {}
                    GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportMsaaColorRb)
                    GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, targetW, targetH)
                    if (GLES30.glGetError() != GLES30.GL_NO_ERROR) return false
                    GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportMsaaDepthRb)
                    GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, depthFormat, targetW, targetH)
                    if (GLES30.glGetError() != GLES30.GL_NO_ERROR) return false
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportMsaaFbo)
                    GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, exportMsaaColorRb)
                    GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, exportMsaaDepthRb)
                    return GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
                }

                exportUseMsaa = tryMsaa(desiredSamples, GLES30.GL_DEPTH_COMPONENT24) ||
                    tryMsaa(desiredSamples, GLES30.GL_DEPTH_COMPONENT16) ||
                    (desiredSamples > 2 && tryMsaa(2, GLES30.GL_DEPTH_COMPONENT24)) ||
                    (desiredSamples > 2 && tryMsaa(2, GLES30.GL_DEPTH_COMPONENT16))

                if (!exportUseMsaa) {
                    GLES30.glDeleteFramebuffers(1, intArrayOf(exportMsaaFbo), 0)
                    GLES30.glDeleteRenderbuffers(2, intArrayOf(exportMsaaColorRb, exportMsaaDepthRb), 0)
                    exportMsaaFbo = 0
                    exportMsaaColorRb = 0
                    exportMsaaDepthRb = 0
                }
            }

            // 3. Single-sample SSAA + FXAA-lite + Lanczos depth RBO fallback if GPU rejected MSAA
            if (!exportUseMsaa) {
                val depthRbArr = IntArray(1)
                GLES30.glGenRenderbuffers(1, depthRbArr, 0)
                exportResolveDepthRb = depthRbArr[0]
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportResolveFbo)
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportResolveDepthRb)
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, targetW, targetH)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, exportResolveDepthRb)
                if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                    GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, targetW, targetH)
                    if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                        releaseExportFbos()
                        continue
                    }
                }
            }

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            exportRenderW = targetW
            exportRenderH = targetH
            exportFboReady = true
            return true
        }
        return false
    }

    private fun resolveAndApplyClarityPostPass(outWidth: Int, outHeight: Int) {
        if (exportUseMsaa) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, exportMsaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, exportResolveFbo)
            GLES30.glBlitFramebuffer(
                0, 0, exportRenderW, exportRenderH,
                0, 0, exportRenderW, exportRenderH,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_LINEAR
            )
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, outWidth, outHeight)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)

        val scaleRatio = (exportRenderW.toFloat() / outWidth.coerceAtLeast(1).toFloat()).coerceIn(1.0f, 2.5f)
        GLES30.glUseProgram(postClarityProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, exportResolveTex)
        GLES30.glUniform1i(uPostSceneTex, 0)
        GLES30.glUniform2f(uPostTexelSize, 1f / exportRenderW.toFloat(), 1f / exportRenderH.toFloat())
        GLES30.glUniform2f(uPostOutTexelSize, 1f / outWidth.coerceAtLeast(1).toFloat(), 1f / outHeight.coerceAtLeast(1).toFloat())
        GLES30.glUniform1f(uPostScaleRatio, scaleRatio)
        GLES30.glUniform1f(uPostSharpness, exportSharpness.coerceIn(0f, 1.0f))
        GLES30.glUniform1f(uPostDetailClarity, exportDetailClarity.coerceIn(0f, 1.0f))
        GLES30.glUniform1i(uPostCinemaTone, if (exportCinemaTone) 1 else 0)

        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)

        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun releaseGl() {
        if (!initialized) return
        releaseExportFbos()
        gpuMeshCache.values.forEach { it.release() }
        gpuMeshCache.clear()
        if (skyVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(skyVbo), 0)
        if (skyVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(skyVao), 0)
        if (defaultWhiteTex != 0) GLES30.glDeleteTextures(1, intArrayOf(defaultWhiteTex), 0)
        if (gridVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(gridVbo), 0)
        if (gridVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(gridVao), 0)
        if (dynamicLineVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(dynamicLineVbo), 0)
        if (instanceMatrixVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(instanceMatrixVbo), 0)
        if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
        if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
        if (skyProgram != 0) GLES30.glDeleteProgram(skyProgram)
        if (infiniteGridProgram != 0) GLES30.glDeleteProgram(infiniteGridProgram)
        if (outlineProgram != 0) GLES30.glDeleteProgram(outlineProgram)
        if (shadowProgram != 0) GLES30.glDeleteProgram(shadowProgram)
        if (instancedShadowProgram != 0) GLES30.glDeleteProgram(instancedShadowProgram)
        if (meshProgram != 0) GLES30.glDeleteProgram(meshProgram)
        if (instancedMeshProgram != 0) GLES30.glDeleteProgram(instancedMeshProgram)
        if (lineProgram != 0) GLES30.glDeleteProgram(lineProgram)
        if (postClarityProgram != 0) GLES30.glDeleteProgram(postClarityProgram)
        if (textureCache.isNotEmpty()) {
            val ids = textureCache.values.toIntArray()
            GLES30.glDeleteTextures(ids.size, ids, 0)
            textureCache.clear()
        }
        skyVao = 0
        skyVbo = 0
        defaultWhiteTex = 0
        gridVao = 0
        gridVbo = 0
        dynamicLineVbo = 0
        dynamicLineVboCapacityBytes = 0
        instanceMatrixVbo = 0
        instanceMatrixVboCapacityBytes = 0
        meshSignatureCache.clear()
        shadowFbo = 0
        shadowDepthTex = 0
        shadowFboReady = false
        shadowCacheValid = false
        cachedEvalSnapshot = null
        frameSkinPaletteCache.clear()
        lastEmittedGizmoLabels = null
        skyProgram = 0
        infiniteGridProgram = 0
        outlineProgram = 0
        shadowProgram = 0
        instancedShadowProgram = 0
        meshProgram = 0
        instancedMeshProgram = 0
        uInstShadowLightSpace = -1
        instMeshUniforms = null
        lineProgram = 0
        postClarityProgram = 0
        initialized = false
    }

    override fun onSurfaceCreated(gl: GL10?, eglConfig: EGLConfig?) {
        gpuMeshCache.clear()
        textureCache.clear()
        exportMsaaFbo = 0
        exportMsaaColorRb = 0
        exportMsaaDepthRb = 0
        exportResolveFbo = 0
        exportResolveTex = 0
        exportResolveDepthRb = 0
        exportRenderW = 0
        exportRenderH = 0
        exportUseMsaa = false
        exportFboReady = false
        skyVao = 0
        skyVbo = 0
        defaultWhiteTex = 0
        gridVao = 0
        gridVbo = 0
        dynamicLineVbo = 0
        dynamicLineVboCapacityBytes = 0
        instanceMatrixVbo = 0
        instanceMatrixVboCapacityBytes = 0
        meshSignatureCache.clear()
        shadowFbo = 0
        shadowDepthTex = 0
        shadowFboReady = false
        shadowCacheValid = false
        cachedEvalSnapshot = null
        frameSkinPaletteCache.clear()
        lastEmittedGizmoLabels = null
        skyProgram = 0
        infiniteGridProgram = 0
        outlineProgram = 0
        shadowProgram = 0
        instancedShadowProgram = 0
        meshProgram = 0
        instancedMeshProgram = 0
        uInstShadowLightSpace = -1
        instMeshUniforms = null
        lineProgram = 0
        postClarityProgram = 0
        fpsWindowStartNs = 0L
        fpsFrameAcc = 0
        initialized = false
        initGl()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        picker.viewportW = viewportW
        picker.viewportH = viewportH
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val cfg = config
        val frameBits = cfg.scene.timeline.currentFrame.toRawBits()
        val snap = cachedEvalSnapshot
        val evaluated = if (snap != null &&
            snap.nodes === cfg.scene.nodes &&
            snap.timeline === cfg.scene.timeline &&
            snap.audioTrack === cfg.scene.audioTrack &&
            snap.frameBits == frameBits
        ) {
            snap.evaluated
        } else {
            val fresh = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
            cachedEvalSnapshot = CachedEvalSnapshot(
                nodes = cfg.scene.nodes,
                timeline = cfg.scene.timeline,
                audioTrack = cfg.scene.audioTrack,
                frameBits = frameBits,
                evaluated = fresh
            )
            fresh
        }
        renderSceneFrame(
            width = viewportW,
            height = viewportH,
            cfg = cfg,
            evaluated = evaluated,
            forExport = false
        )
        sampleFps(cfg)
    }

    private fun sampleFps(cfg: RenderConfig) {
        val cb = cfg.onFpsSample ?: return
        val now = System.nanoTime()
        if (fpsWindowStartNs == 0L) {
            fpsWindowStartNs = now
            fpsFrameAcc = 0
            return
        }
        fpsFrameAcc++
        val elapsedNs = now - fpsWindowStartNs
        if (elapsedNs >= 600_000_000L) {
            val fps = ((fpsFrameAcc * 1_000_000_000.0) / elapsedNs.toDouble()).toInt().coerceIn(1, 120)
            fpsWindowStartNs = now
            fpsFrameAcc = 0
            cb(fps)
        }
    }

    /**
     * Core frame draw routine shared by live GLSurfaceView, MP4 VideoExporter, and Image Sequence exporter.
     */
    fun renderSceneFrame(
        width: Int,
        height: Int,
        cfg: RenderConfig,
        evaluated: EvaluatedScene,
        forExport: Boolean
    ) {
        if (!initialized) initGl()
        frameCounter++
        frameSkinPaletteCache.clear()

        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val aspect = safeW.toFloat() / safeH.toFloat()
        val activeCam = if (!forExport) (liveCameraOverride ?: cfg.scene.viewportCamera) else cfg.scene.viewportCamera
        val camPos = computeCameraMatricesInto(cfg.scene, activeCam, evaluated, aspect, forExport, tempViewMat, tempProjMat)
        lastCameraPos = camPos
        System.arraycopy(tempViewMat, 0, lastViewMatrix, 0, 16)
        System.arraycopy(tempProjMat, 0, lastProjMatrix, 0, 16)
        if (!forExport) {
            picker.updateCameraSnapshot(tempViewMat, tempProjMat, camPos, safeW, safeH)
        }
        Matrix.multiplyMM(tempViewProj, 0, tempProjMat, 0, tempViewMat, 0)

        // Resolve procedural Sky Environment (sun direction, fog, exposure, horizon hills, warm rim)
        val effectiveSky = SkyEnvironmentManager.resolveEffectiveSkyConfig(cfg.scene.skyConfig, cfg.scene.backdropPreset)
        val litSky = SkyEnvironmentManager.evaluateLighting(effectiveSky)
        val skyToSunDir = Vec3(-litSky.sunDirection.x, -litSky.sunDirection.y, -litSky.sunDirection.z).normalized()

        // Collect visible lights (up to 4) with accurate world position, rotation-based direction, and spot cone angles
        var lightCount = 0
        var shadowDirToLight: Vec3? = null
        var anyShadowLight = false

        for (ln in cfg.scene.nodes) {
            if (lightCount >= 4) break
            if (ln.nodeType != NodeType.LIGHT) continue
            val st = evaluated.nodeStates[ln.id]
            if (st?.visible != true) continue
            val ld = ln.light ?: continue

            val wm = st.worldMatrix
            val wx = wm[12]
            val wy = wm[13]
            val wz = wm[14]
            lightPosArr[lightCount * 3] = wx
            lightPosArr[lightCount * 3 + 1] = wy
            lightPosArr[lightCount * 3 + 2] = wz

            val emissionDir = extractForwardFromMatrix(wm)
            lightDirArr[lightCount * 3] = emissionDir.x
            lightDirArr[lightCount * 3 + 1] = emissionDir.y
            lightDirArr[lightCount * 3 + 2] = emissionDir.z

            val colHex = ld.color
            lightColorArr[lightCount * 3] = ((colHex shr 16) and 0xFF) / 255f
            lightColorArr[lightCount * 3 + 1] = ((colHex shr 8) and 0xFF) / 255f
            lightColorArr[lightCount * 3 + 2] = (colHex and 0xFF) / 255f
            lightIntArr[lightCount] = ld.intensity
            lightRangeArr[lightCount] = ld.range.coerceAtLeast(1f)

            val innerDeg = ld.spotInnerDeg.coerceIn(2f, 80f)
            val outerDeg = ld.spotOuterDeg.coerceIn(innerDeg + 1f, 89f)
            lightSpotCosArr[lightCount * 2] = cos(innerDeg * Math3D.DEG_TO_RAD)
            lightSpotCosArr[lightCount * 2 + 1] = cos(outerDeg * Math3D.DEG_TO_RAD)

            lightTypeArr[lightCount] = when (ld.lightType) {
                LightType.POINT -> 0
                LightType.DIRECTIONAL -> 1
                LightType.SPOT -> 2
            }

            if (ld.castShadows && (!anyShadowLight || ld.lightType == LightType.DIRECTIONAL)) {
                anyShadowLight = true
                shadowDirToLight = when (ld.lightType) {
                    LightType.DIRECTIONAL -> Vec3(-emissionDir.x, -emissionDir.y, -emissionDir.z).normalized()
                    LightType.SPOT -> Vec3(-emissionDir.x, -emissionDir.y, -emissionDir.z).normalized()
                    LightType.POINT -> Vec3(wx, wy.coerceAtLeast(1.5f), wz).normalized()
                }
            }
            lightCount++
        }

        // Inject procedural Sky Sun directional light when no explicit scene lights are active
        if (lightCount == 0) {
            val sunHex = effectiveSky.preset.backdrop.sunColorHex
            lightPosArr[0] = skyToSunDir.x * 20f
            lightPosArr[1] = skyToSunDir.y * 20f
            lightPosArr[2] = skyToSunDir.z * 20f
            lightDirArr[0] = litSky.sunDirection.x
            lightDirArr[1] = litSky.sunDirection.y
            lightDirArr[2] = litSky.sunDirection.z
            lightColorArr[0] = ((sunHex shr 16) and 0xFF) / 255f
            lightColorArr[1] = ((sunHex shr 8) and 0xFF) / 255f
            lightColorArr[2] = (sunHex and 0xFF) / 255f
            lightIntArr[0] = (effectiveSky.sunIntensity / 62_000f).coerceIn(0.65f, 2.25f)
            lightRangeArr[0] = 200f
            lightSpotCosArr[0] = 0.8f
            lightSpotCosArr[1] = 0.7f
            lightTypeArr[0] = 1
            lightCount = 1
        }

        val effectiveShadowDir = (shadowDirToLight ?: skyToSunDir).let { d ->
            if (d.y < 0.22f) Vec3(d.x, 0.45f, d.z).normalized() else d.normalized()
        }

        // Partition visible meshes into opaque & back-to-front sorted transparent lists
        opaqueDraws.clear()
        transparentDraws.clear()
        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount == 0 || mesh.indices.isEmpty()) continue
            val wx = state.worldMatrix[12] - camPos.x
            val wy = state.worldMatrix[13] - camPos.y
            val wz = state.worldMatrix[14] - camPos.z
            val distSq = wx * wx + wy * wy + wz * wz
            val entry = MeshDrawEntry(node, state, mesh, distSq)
            val hasChroma = node.nodeType == NodeType.MEDIA_PLANE &&
                (node.mediaPlane?.chromaKeyMode ?: ChromaKeyMode.NONE) != ChromaKeyMode.NONE
            if (node.material.opacity < 0.995f || hasChroma) {
                transparentDraws.add(entry)
            } else {
                opaqueDraws.add(entry)
            }
        }
        if (transparentDraws.size > 1) {
            transparentDraws.sortByDescending { it.distSq }
        }

        val effectiveMode = if (forExport) {
            if (cfg.shadingMode == ShadingMode.TOON) ShadingMode.TOON else ShadingMode.MATERIAL
        } else {
            cfg.shadingMode
        }
        val shadingInt = when (effectiveMode) {
            ShadingMode.SOLID -> 0
            ShadingMode.MATERIAL -> 1
            ShadingMode.WIREFRAME -> 2
            ShadingMode.TOON -> 3
        }

        // Pass 0: Render Directional Shadow Map FBO for grounded soft shadows (skipped when only camera moved!)
        val useShadows = shadowFboReady && shadowProgram != 0 && shadingInt != 2 && opaqueDraws.isNotEmpty()
        if (useShadows) {
            val frameBits = cfg.scene.timeline.currentFrame.toRawBits()
            val dirChanged = abs(effectiveShadowDir.x - cachedShadowDirX) > 1e-3f ||
                abs(effectiveShadowDir.y - cachedShadowDirY) > 1e-3f ||
                abs(effectiveShadowDir.z - cachedShadowDirZ) > 1e-3f
            val needsShadowRedraw = forExport ||
                !shadowCacheValid ||
                cachedShadowNodesRef !== cfg.scene.nodes ||
                cachedShadowTimelineRef !== cfg.scene.timeline ||
                cachedShadowFrameBits != frameBits ||
                cachedShadowSize != activeShadowMapSize ||
                dirChanged
            if (needsShadowRedraw) {
                renderShadowPass(effectiveShadowDir)
                if (!forExport) {
                    cachedShadowNodesRef = cfg.scene.nodes
                    cachedShadowTimelineRef = cfg.scene.timeline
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

        // Pass 1: Bind Ultra-Clarity 4x MSAA + Supersampled FBO for export, or default FBO 0 for live viewport
        val useExportPostPipeline = forExport && ensureExportFbos(safeW, safeH)
        if (useExportPostPipeline) {
            GLES30.glBindFramebuffer(
                GLES30.GL_FRAMEBUFFER,
                if (exportUseMsaa) exportMsaaFbo else exportResolveFbo
            )
            GLES30.glViewport(0, 0, exportRenderW, exportRenderH)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, safeW, safeH)
        }
        GLES30.glClearColor(0.055f, 0.063f, 0.086f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 0. Live 3D Sky Dome / Neutral Matte Studio Canvas Backdrop
        drawSkyBackdrop(
            preset = effectiveSky.preset.backdrop,
            cameraPitchDeg = activeCam.pitchDeg,
            sunAzimuthDeg = effectiveSky.sunAzimuthDeg,
            sunElevationDeg = effectiveSky.sunElevationDeg,
            aspect = aspect
        )

        if (meshProgram == 0) return

        // 2. Bind shared PBR lighting, shadow, sky IBL, warm rim, and horizon fog uniforms
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uProjection, 1, false, tempProjMat, 0)
        GLES30.glUniformMatrix4fv(uLightSpaceMatrix, 1, false, shadowLightSpace, 0)
        GLES30.glUniform3f(uCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1i(uLightCount, lightCount)
        GLES30.glUniform3fv(uLightPos, 4, lightPosArr, 0)
        GLES30.glUniform3fv(uLightDir, 4, lightDirArr, 0)
        GLES30.glUniform3fv(uLightColor, 4, lightColorArr, 0)
        GLES30.glUniform1fv(uLightIntensity, 4, lightIntArr, 0)
        GLES30.glUniform1fv(uLightRange, 4, lightRangeArr, 0)
        GLES30.glUniform2fv(uLightSpotCos, 4, lightSpotCosArr, 0)
        GLES30.glUniform1iv(uLightType, 4, lightTypeArr, 0)
        GLES30.glUniform3f(uShadowLightDir, effectiveShadowDir.x, effectiveShadowDir.y, effectiveShadowDir.z)
        GLES30.glUniform1f(uShadowTexelSize, 1f / activeShadowMapSize.toFloat())
        val isProExportPass = forExport && exportHighQuality
        GLES30.glUniform1i(uHighQualityExport, if (isProExportPass) 1 else 0)
        GLES30.glUniform1f(uTextureLodBias, if (isProExportPass) -0.40f else 0.0f)

        // Sky Environment: Atmospheric Horizon Fog, Exposure, Procedural IBL & Warm Sunset Rim
        GLES30.glUniform1i(uFogEnabled, if (litSky.fogEnabled) 1 else 0)
        GLES30.glUniform1f(uFogDistance, litSky.fogDistance)
        GLES30.glUniform1f(uFogOpacity, litSky.fogOpacity)
        GLES30.glUniform3f(uFogColor, litSky.fogColorLinear[0], litSky.fogColorLinear[1], litSky.fogColorLinear[2])
        GLES30.glUniform1f(uExposure, litSky.exposure)
        val iblScale = (effectiveSky.iblIntensity / 26_000f).coerceIn(0.45f, 2.0f)
        val zenithLin = SkyEnvironmentManager.hexToLinearRgb(effectiveSky.preset.backdrop.zenithHex)
        val groundLin = SkyEnvironmentManager.hexToLinearRgb(effectiveSky.preset.backdrop.groundHex)
        val isNeutralStudio = effectiveSky.preset == SkyEnvironmentPreset.STUDIO_DARK_GRID
        GLES30.glUniform3f(
            uSkyZenithLinear,
            (zenithLin[0] * 0.48f + if (isNeutralStudio) 0.17f else 0.14f) * iblScale,
            (zenithLin[1] * 0.48f + if (isNeutralStudio) 0.17f else 0.16f) * iblScale,
            (zenithLin[2] * 0.48f + if (isNeutralStudio) 0.175f else 0.20f) * iblScale
        )
        GLES30.glUniform3f(
            uSkyGroundLinear,
            (groundLin[0] * 0.40f + if (isNeutralStudio) 0.068f else 0.06f) * iblScale,
            (groundLin[1] * 0.40f + if (isNeutralStudio) 0.068f else 0.06f) * iblScale,
            (groundLin[2] * 0.40f + if (isNeutralStudio) 0.070f else 0.08f) * iblScale
        )
        val rimStrength = when (effectiveSky.preset) {
            SkyEnvironmentPreset.VILLAGE_SUNSET -> 0.58f
            SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 0.30f
            SkyEnvironmentPreset.OCEAN_HORIZON -> 0.36f
            SkyEnvironmentPreset.NIGHT_MOON -> 0.34f
            SkyEnvironmentPreset.STUDIO_DARK_GRID -> 0.14f
        }
        GLES30.glUniform3f(
            uRimWarmColor,
            litSky.sunColorLinear[0],
            litSky.sunColorLinear[1],
            litSky.sunColorLinear[2]
        )
        GLES30.glUniform1f(uRimWarmStrength, rimStrength)

        if (useShadows) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uHasShadowMap, 1)
        } else {
            if (defaultWhiteTex != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
            }
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uHasShadowMap, 0)
        }
        GLES30.glUniform1f(uGhostAlpha, 0f)

        // 2b. Distant Silhouetted Horizon Hills Ring (outdoor Sky presets)
        if (litSky.showHorizonHills && shadingInt != 2) {
            val hillsMesh = getOrBuildHorizonHills(effectiveSky.preset)
            GLES30.glDepthMask(true)
            GLES30.glUniform1i(uShadingMode, 1)
            drawMeshSolidCached(
                cacheKey = "__horizon_hills_${effectiveSky.preset.name}",
                mesh = hillsMesh,
                worldMatrix = horizonHillsIdentity,
                material = horizonHillsMaterial,
                skeleton = null,
                bonePose = emptyMap(),
                selectionLevel = 0,
                ghostAlpha = 0f,
                ghostR = 0f,
                ghostG = 0f,
                ghostB = 0f,
                mediaPlane = null
            )
        }

        // 3a. Draw Opaque Meshes first with depth writes enabled
        // Static non-skinned unselected opaque props sharing geometry + material are batched via
        // OpenGL ES 3.0 hardware GPU instancing (glDrawElementsInstanced); skinned characters,
        // selected nodes, edit/wireframe mode, and singletons stay on the single-draw path.
        GLES30.glDepthMask(true)
        val isEditOrWireframe = shadingInt == 2 || (!forExport && cfg.editorMode == EditorMode.EDIT)
        val activeInstUniforms = instMeshUniforms
        val singleOpaqueEntries: List<MeshDrawEntry> = if (
            !isEditOrWireframe &&
            instancedMeshProgram != 0 &&
            activeInstUniforms != null &&
            instanceMatrixVbo != 0 &&
            opaqueDraws.size >= InstancedBatchPlanner.MIN_INSTANCED_BATCH_SIZE
        ) {
            val candidates = ArrayList<InstancedDrawCandidate<MeshDrawEntry>>(opaqueDraws.size)
            for (entry in opaqueDraws) {
                val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
                candidates.add(
                    InstancedDrawCandidate(
                        payload = entry,
                        meshCacheKey = getCachedMeshSignature(entry.mesh),
                        materialSignature = MaterialRenderSignature.from(entry.node.material),
                        worldMatrix = entry.state.worldMatrix,
                        isStaticNonSkinned = entry.node.skeleton == null,
                        isSelected = isSelected,
                        isOpaque = entry.node.material.opacity >= 0.995f,
                        isMediaPlane = entry.node.mediaPlane != null,
                        hasActiveFacialOverlay = entry.state.facialState.active
                    )
                )
            }
            val plan = InstancedBatchPlanner.planSolid(candidates, isEditOrWireframeMode = false)
            if (plan.batches.isNotEmpty()) {
                val skyZenithR = (zenithLin[0] * 0.48f + if (isNeutralStudio) 0.17f else 0.14f) * iblScale
                val skyZenithG = (zenithLin[1] * 0.48f + if (isNeutralStudio) 0.17f else 0.16f) * iblScale
                val skyZenithB = (zenithLin[2] * 0.48f + if (isNeutralStudio) 0.175f else 0.20f) * iblScale
                val skyGroundR = (groundLin[0] * 0.40f + if (isNeutralStudio) 0.068f else 0.06f) * iblScale
                val skyGroundG = (groundLin[1] * 0.40f + if (isNeutralStudio) 0.068f else 0.06f) * iblScale
                val skyGroundB = (groundLin[2] * 0.40f + if (isNeutralStudio) 0.070f else 0.08f) * iblScale
                uploadInstancedSceneUniforms(
                    u = activeInstUniforms,
                    camPos = camPos,
                    lightCount = lightCount,
                    effectiveShadowDir = effectiveShadowDir,
                    isProExportPass = isProExportPass,
                    litSky = litSky,
                    skyZenithR = skyZenithR,
                    skyZenithG = skyZenithG,
                    skyZenithB = skyZenithB,
                    skyGroundR = skyGroundR,
                    skyGroundG = skyGroundG,
                    skyGroundB = skyGroundB,
                    rimStrength = rimStrength,
                    useShadows = useShadows
                )
                for (batch in plan.batches) {
                    drawInstancedMeshBatch(activeInstUniforms, batch, shadingInt)
                }
                GLES30.glUseProgram(meshProgram)
            }
            plan.singles
        } else {
            opaqueDraws
        }

        for (entry in singleOpaqueEntries) {
            val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
            val selLevel = if (!isSelected) 0 else if (cfg.editorMode == EditorMode.EDIT) 2 else 1
            val drawWorld = resolveBillboardWorldMatrix(entry.node, entry.state.worldMatrix, camPos)
            if (shadingInt != 2) {
                val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                GLES30.glUniform1i(uShadingMode, nodeShading)
                drawMeshSolidCached(
                    cacheKey = entry.node.id,
                    mesh = entry.mesh,
                    worldMatrix = drawWorld,
                    material = entry.node.material,
                    skeleton = entry.node.skeleton,
                    bonePose = entry.state.boneRotations,
                    selectionLevel = selLevel,
                    ghostAlpha = 0f,
                    ghostR = 0f,
                    ghostG = 0f,
                    ghostB = 0f,
                    mediaPlane = entry.node.mediaPlane
                )
            }
            if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                drawMeshWireframeOverlay(
                    mesh = entry.mesh,
                    worldMatrix = drawWorld,
                    skeleton = entry.node.skeleton,
                    bonePose = entry.state.boneRotations,
                    viewProj = tempViewProj,
                    isEditMode = !forExport && isSelected && cfg.editorMode == EditorMode.EDIT,
                    editSubMode = cfg.editSubMode,
                    selectedElementIndex = cfg.selectedElementIndex
                )
                GLES30.glUseProgram(meshProgram)
            }
            if (shadingInt != 2 && entry.state.facialState.active) {
                drawProceduralFaceOverlay(entry.node, entry.state, resolveNodeShadingMode(shadingInt, entry.node.material))
            }
        }

        // 3a-outline. Crisp Glowing Orange Silhouette Outline for Selected Opaque Object
        // Drawn BEFORE the 3D floor grid so any part submerged below Y=0 is cleanly veiled under the floor!
        if (!forExport && shadingInt != 2 && cfg.selectedNodeId != null && outlineProgram != 0) {
            val selectedOpaque = opaqueDraws.firstOrNull { it.node.id == cfg.selectedNodeId }
            if (selectedOpaque != null) {
                val drawWorld = resolveBillboardWorldMatrix(selectedOpaque.node, selectedOpaque.state.worldMatrix, camPos)
                drawSelectionOutlinePass(
                    cacheKey = selectedOpaque.node.id,
                    mesh = selectedOpaque.mesh,
                    worldMatrix = drawWorld,
                    skeleton = selectedOpaque.node.skeleton,
                    bonePose = selectedOpaque.state.boneRotations,
                    viewportWidth = safeW,
                    viewportHeight = safeH,
                    isEditMode = cfg.editorMode == EditorMode.EDIT
                )
            }
        }

        // 3a-bis. Infinite Anti-Aliased 3D Studio Floor Grid + Grounded Shadow Receiver
        // Drawn AFTER opaque meshes & opaque outline with hardware GL_DEPTH_TEST so objects above Y=0 cleanly
        // occlude the grid while objects dragged below Y=0 physically sink THROUGH the 3D grid!
        if (cfg.showGrid && !forExport && litSky.showStudioGrid) {
            val effectiveGridCamDist = if (activeCam.preset == CameraPreset.CAMERA_VIEW) {
                maxOf(abs(camPos.y) * 1.8f, 3.5f)
            } else {
                activeCam.distance
            }
            drawInfiniteStudioGrid(
                camPos = camPos,
                camDistance = effectiveGridCamDist,
                bgHex = effectiveSky.preset.backdrop.groundHex,
                useShadows = useShadows
            )
            if (transparentDraws.isNotEmpty()) {
                GLES30.glUseProgram(meshProgram)
            }
        }

        // 3b. Draw Transparent & Chroma-Keyed VFX Meshes sorted back-to-front
        if (transparentDraws.isNotEmpty()) {
            GLES30.glUseProgram(meshProgram)
            GLES30.glDepthMask(false)
            for (entry in transparentDraws) {
                val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
                val selLevel = if (!isSelected) 0 else if (cfg.editorMode == EditorMode.EDIT) 2 else 1
                val drawWorld = resolveBillboardWorldMatrix(entry.node, entry.state.worldMatrix, camPos)
                if (shadingInt != 2) {
                    val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                    GLES30.glUniform1i(uShadingMode, nodeShading)
                    drawMeshSolidCached(
                        cacheKey = entry.node.id,
                        mesh = entry.mesh,
                        worldMatrix = drawWorld,
                        material = entry.node.material,
                        skeleton = entry.node.skeleton,
                        bonePose = entry.state.boneRotations,
                        selectionLevel = selLevel,
                        ghostAlpha = 0f,
                        ghostR = 0f,
                        ghostG = 0f,
                        ghostB = 0f,
                        mediaPlane = entry.node.mediaPlane
                    )
                }
                if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                    drawMeshWireframeOverlay(
                        mesh = entry.mesh,
                        worldMatrix = drawWorld,
                        skeleton = entry.node.skeleton,
                        bonePose = entry.state.boneRotations,
                        viewProj = tempViewProj,
                        isEditMode = !forExport && isSelected && cfg.editorMode == EditorMode.EDIT,
                        editSubMode = cfg.editSubMode,
                        selectedElementIndex = cfg.selectedElementIndex
                    )
                    GLES30.glUseProgram(meshProgram)
                }
            }
            GLES30.glDepthMask(true)
        }

        // 3c. Crisp Glowing Orange Silhouette Outline for Selected Transparent Object
        if (!forExport && shadingInt != 2 && cfg.selectedNodeId != null && outlineProgram != 0) {
            val selectedTransparent = transparentDraws.firstOrNull { it.node.id == cfg.selectedNodeId }
            if (selectedTransparent != null) {
                val drawWorld = resolveBillboardWorldMatrix(selectedTransparent.node, selectedTransparent.state.worldMatrix, camPos)
                drawSelectionOutlinePass(
                    cacheKey = selectedTransparent.node.id,
                    mesh = selectedTransparent.mesh,
                    worldMatrix = drawWorld,
                    skeleton = selectedTransparent.node.skeleton,
                    bonePose = selectedTransparent.state.boneRotations,
                    viewportWidth = safeW,
                    viewportHeight = safeH,
                    isEditMode = cfg.editorMode == EditorMode.EDIT
                )
            }
        }

        // 3d. Pro Onion Skinning Ghost Pass (-6f Cyan, +6f Amber) for rigged characters
        if (!forExport && cfg.showOnionSkin && shadingInt != 2) {
            drawOnionSkinGhosts(cfg)
        }

        // Periodically prune GPU VAOs for deleted nodes (every 120 frames)
        if (frameCounter % 120L == 0L && gpuMeshCache.size > 24) {
            val it = gpuMeshCache.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (frameCounter - entry.value.lastUsedFrame > 120L) {
                    entry.value.release()
                    it.remove()
                }
            }
        }

        if (!forExport) {
            // 4. Light & Camera Viewport Markers
            drawHelpersForLightsAndCameras(cfg.scene, evaluated, cfg.selectedNodeId, tempViewProj)

            // 5. Skeleton Armatures, White IK Joint Dots, Ground Root Ring, Eye Look-At Target & 3D IK Handles
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            for (node in cfg.scene.nodes) {
                val skel = node.skeleton ?: continue
                val state = evaluated.nodeStates[node.id] ?: continue
                if (!state.visible) continue
                val highlightAll = node.id == cfg.selectedNodeId
                if (highlightAll && node.nodeType == NodeType.CHARACTER && cfg.editorMode != EditorMode.EDIT) {
                    drawCharacterStudioHandles(
                        skeleton = skel,
                        worldMatrix = state.worldMatrix,
                        bonePose = state.boneRotations,
                        camPos = camPos,
                        orthographic = activeCam.orthographic,
                        orthoDistance = activeCam.distance,
                        viewportAspect = safeW.toFloat() / safeH.coerceAtLeast(1).toFloat(),
                        viewProj = tempViewProj
                    )
                }
                if (cfg.editorMode == EditorMode.POSE) {
                    drawSkeletonOverlay(skel, state.worldMatrix, state.boneRotations, cfg.selectedBoneId, highlightAll, tempViewProj)
                    if (cfg.ikEnabled && highlightAll) {
                        drawIkHandlesOverlay(
                            skeleton = skel,
                            worldMatrix = state.worldMatrix,
                            bonePose = state.boneRotations,
                            selectedLimb = cfg.selectedIkLimb,
                            viewProj = tempViewProj
                        )
                    }
                }
            }

            // 5b. 3D Motion Trajectory Spline Curve + Keyframe Waypoint Dots for selected animated object
            if (cfg.selectedNodeId != null && cfg.scene.timeline.keyframes.isNotEmpty()) {
                drawMotionTrajectoryPath(cfg.scene, cfg.selectedNodeId, tempViewProj)
            }

            // 6. Interactive 3D Transform Gizmo (Move cones / Rotate character-synced double-arcs / Scale solid cubes)
            var nextLabels = GizmoScreenLabels(viewportW = safeW, viewportH = safeH)
            if (cfg.showGizmo && cfg.selectedNodeId != null && cfg.transformTool != TransformTool.SELECT) {
                val selNode = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
                val selState = evaluated.nodeStates[cfg.selectedNodeId]
                if (selNode != null && selState != null && selState.visible) {
                    val basis = SceneViewportPicker.computeGizmoBasis(selNode, selState, cfg.transformTool)
                    val gizmoScale = SceneViewportPicker.computeGizmoScale(
                        gizmoOrigin = basis.origin,
                        cameraPos = camPos,
                        orthographic = activeCam.orthographic,
                        orthoDistance = activeCam.distance,
                        viewportAspect = safeW.toFloat() / safeH.coerceAtLeast(1).toFloat()
                    )
                    val effectiveAxis = when (activeDragAxisOverride) {
                        GizmoAxisHit.X -> TransformAxis.X
                        GizmoAxisHit.Y -> TransformAxis.Y
                        GizmoAxisHit.Z -> TransformAxis.Z
                        else -> cfg.transformAxis
                    }
                    drawTransformGizmo(basis, camPos, cfg.transformTool, effectiveAxis, gizmoScale, tempViewProj)
                    nextLabels = picker.computeGizmoScreenLabels(basis, cfg.transformTool, gizmoScale, tempViewMat, tempProjMat)
                }
            }
            emitGizmoLabelsIfChanged(cfg, nextLabels)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        } else if (useExportPostPipeline) {
            // Pass 2 (Export Only): Resolve 4x MSAA -> Supersample Texture -> CAS Clarity + Anti-Banding Post-Process
            resolveAndApplyClarityPostPass(safeW, safeH)
        }
    }

    private fun getOrBuildHorizonHills(preset: SkyEnvironmentPreset): MeshData {
        return horizonHillsCache.getOrPut(preset) {
            val hillColor = when (preset) {
                SkyEnvironmentPreset.VILLAGE_SUNSET -> 0xFF341E36
                SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 0xFF3E6359
                SkyEnvironmentPreset.NIGHT_MOON -> 0xFF101933
                else -> 0xFF28192E
            }
            SkyEnvironmentManager.buildHorizonHillsMesh(
                radius = 42f,
                segments = 72,
                baseHeight = -0.35f,
                maxPeakHeight = 8.5f,
                colorHex = hillColor
            )
        }
    }

    private fun resolveBillboardWorldMatrix(node: SceneNode, worldMatrix: FloatArray, camPos: Vec3): FloatArray {
        val mp = node.mediaPlane ?: return worldMatrix
        if (node.nodeType != NodeType.MEDIA_PLANE || !mp.billboard) return worldMatrix
        val px = worldMatrix[12]
        val py = worldMatrix[13]
        val pz = worldMatrix[14]
        val sx = sqrt(worldMatrix[0] * worldMatrix[0] + worldMatrix[1] * worldMatrix[1] + worldMatrix[2] * worldMatrix[2]).coerceAtLeast(0.01f)
        val sy = sqrt(worldMatrix[4] * worldMatrix[4] + worldMatrix[5] * worldMatrix[5] + worldMatrix[6] * worldMatrix[6]).coerceAtLeast(0.01f)
        val sz = sqrt(worldMatrix[8] * worldMatrix[8] + worldMatrix[9] * worldMatrix[9] + worldMatrix[10] * worldMatrix[10]).coerceAtLeast(0.01f)
        val forward = Vec3(camPos.x - px, camPos.y - py, camPos.z - pz).normalized()
        val worldUp = if (abs(forward.y) > 0.96f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        val right = worldUp.cross(forward).normalized()
        val up = forward.cross(right).normalized()
        tempBillboardMat[0] = right.x * sx;   tempBillboardMat[4] = up.x * sy;   tempBillboardMat[8] = forward.x * sz;   tempBillboardMat[12] = px
        tempBillboardMat[1] = right.y * sx;   tempBillboardMat[5] = up.y * sy;   tempBillboardMat[9] = forward.y * sz;   tempBillboardMat[13] = py
        tempBillboardMat[2] = right.z * sx;   tempBillboardMat[6] = up.z * sy;   tempBillboardMat[10] = forward.z * sz;  tempBillboardMat[14] = pz
        tempBillboardMat[3] = 0f;             tempBillboardMat[7] = 0f;          tempBillboardMat[11] = 0f;              tempBillboardMat[15] = 1f
        return tempBillboardMat
    }

    private fun resolveNodeShadingMode(globalShading: Int, mat: MaterialData): Int {
        if (globalShading == 0 || globalShading == 2 || globalShading == 3) return globalShading
        return if (mat.shaderStyle.equals("TOON", ignoreCase = true)) 3 else 1
    }

    private fun renderShadowPass(dirToLight: Vec3) {
        // Compute a tight scene-adaptive bounding focus around active characters & props for 3x-5x sharper shadows
        var focusMinX = Float.POSITIVE_INFINITY
        var focusMinY = Float.POSITIVE_INFINITY
        var focusMinZ = Float.POSITIVE_INFINITY
        var focusMaxX = Float.NEGATIVE_INFINITY
        var focusMaxY = Float.NEGATIVE_INFINITY
        var focusMaxZ = Float.NEGATIVE_INFINITY
        var focusCount = 0

        for (entry in opaqueDraws) {
            if (entry.node.material.opacity < 0.35f) continue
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
            orthoHalf = (radius * 1.18f).coerceIn(2.6f, 28.0f)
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
        val snapX = (kotlin.math.floor(shadowLightView[12] / texelWorldSize) * texelWorldSize) - shadowLightView[12]
        val snapY = (kotlin.math.floor(shadowLightView[13] / texelWorldSize) * texelWorldSize) - shadowLightView[13]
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
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.4f, 2.2f)

        val shadowSingles: List<MeshDrawEntry> = if (
            instancedShadowProgram != 0 &&
            instanceMatrixVbo != 0 &&
            opaqueDraws.size >= InstancedBatchPlanner.MIN_INSTANCED_BATCH_SIZE
        ) {
            val shadowCandidates = ArrayList<InstancedDrawCandidate<MeshDrawEntry>>(opaqueDraws.size)
            for (entry in opaqueDraws) {
                if (entry.node.material.opacity < 0.35f) continue
                shadowCandidates.add(
                    InstancedDrawCandidate(
                        payload = entry,
                        meshCacheKey = getCachedMeshSignature(entry.mesh),
                        materialSignature = MaterialRenderSignature.from(entry.node.material),
                        worldMatrix = entry.state.worldMatrix,
                        isStaticNonSkinned = entry.node.skeleton == null,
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
                    val instanceCount = uploadInstanceMatrices(batch.worldMatrices)
                    if (instanceCount > 0) {
                        val gpuMesh = getOrUploadGpuMesh(rep.node.id, rep.mesh)
                        drawVaoInstanced(gpuMesh, instanceCount)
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
                if (entry.node.material.opacity < 0.35f) continue
                GLES30.glUniformMatrix4fv(uShadowModel, 1, false, entry.state.worldMatrix, 0)
                val skel = entry.node.skeleton
                val useSkinning = skel != null && skel.bones.isNotEmpty()
                GLES30.glUniform1i(uShadowUseSkinning, if (useSkinning) 1 else 0)
                if (useSkinning) {
                    val palette = getOrComputeSkinningPalette(entry.node.id, skel, entry.state.boneRotations)
                    GLES30.glUniformMatrix4fv(uShadowBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
                }
                val gpuMesh = getOrUploadGpuMesh(entry.node.id, entry.mesh)
                GLES30.glBindVertexArray(gpuMesh.vaoId)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
            GLES30.glBindVertexArray(0)
        }
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
    }

    private fun extractForwardFromMatrix(m: FloatArray): Vec3 {
        val fx = -m[8]
        val fy = -m[9]
        val fz = -m[10]
        val lenSq = fx * fx + fy * fy + fz * fz
        return if (lenSq > 1e-6f) Vec3(fx, fy, fz).normalized() else Vec3(0f, 0f, -1f)
    }

    private fun extractUpFromMatrix(m: FloatArray): Vec3 {
        val ux = m[4]
        val uy = m[5]
        val uz = m[6]
        val lenSq = ux * ux + uy * uy + uz * uz
        return if (lenSq > 1e-6f) Vec3(ux, uy, uz).normalized() else Vec3(0f, 1f, 0f)
    }

    /**
     * Computes exact 3x3 inverse-transpose of the upper-left 3x3 of column-major 4x4 [m]
     * into [out3x3] so normals remain perpendicular to surfaces under non-uniform scaling.
     */
    private fun computeNormalMatrix3x3(m: FloatArray, out3x3: FloatArray) {
        val a00 = m[0]; val a01 = m[4]; val a02 = m[8]
        val a10 = m[1]; val a11 = m[5]; val a12 = m[9]
        val a20 = m[2]; val a21 = m[6]; val a22 = m[10]

        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20

        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)

        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10

        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-7f) {
            out3x3[0] = 1f; out3x3[1] = 0f; out3x3[2] = 0f
            out3x3[3] = 0f; out3x3[4] = 1f; out3x3[5] = 0f
            out3x3[6] = 0f; out3x3[7] = 0f; out3x3[8] = 1f
            return
        }
        val invDet = 1f / det
        // Inverse-transpose in column-major order = cofactor matrix / det
        out3x3[0] = c00 * invDet; out3x3[1] = c10 * invDet; out3x3[2] = c20 * invDet
        out3x3[3] = c01 * invDet; out3x3[4] = c11 * invDet; out3x3[5] = c21 * invDet
        out3x3[6] = c02 * invDet; out3x3[7] = c12 * invDet; out3x3[8] = c22 * invDet
    }

    private fun drawSkyBackdrop(
        preset: BackdropPreset,
        cameraPitchDeg: Float,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        aspect: Float
    ) {
        if (skyProgram == 0 || skyVao == 0) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProgram)
        setColorUniform(uSkyZenith, preset.zenithHex)
        setColorUniform(uSkyHorizon, preset.horizonHex)
        setColorUniform(uSkyGround, preset.groundHex)
        setColorUniform(uSkySun, preset.sunColorHex)
        val pitchShift = (cameraPitchDeg / 180f).coerceIn(-0.35f, 0.35f)
        val azimShift = (sin(Math.toRadians(sunAzimuthDeg.toDouble())).toFloat() * 0.38f).coerceIn(-0.42f, 0.42f)
        val elevShift = ((sunElevationDeg.coerceIn(4f, 88f) / 90f) * 0.44f).coerceIn(0.04f, 0.44f)
        val sunStrength = if (preset == BackdropPreset.STUDIO_DARK) 0.0f else 1.0f
        GLES30.glUniform1f(uSkyShift, pitchShift)
        GLES30.glUniform1f(uSkySunAzimuthShift, azimShift)
        GLES30.glUniform1f(uSkySunElevShift, elevShift)
        GLES30.glUniform1f(uSkySunStrength, sunStrength)
        GLES30.glUniform1f(uSkyAspect, aspect.coerceIn(0.45f, 3.2f))
        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawInfiniteStudioGrid(
        camPos: Vec3,
        camDistance: Float,
        bgHex: Long,
        useShadows: Boolean
    ) {
        if (infiniteGridProgram == 0 || gridVao == 0) return
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        // Slight positive depth offset prevents Z-fighting with object bottom faces resting flush on Y=0
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.0f, 1.0f)

        GLES30.glUseProgram(infiniteGridProgram)
        val lodScaleDist = maxOf(camDistance, abs(camPos.y) * 1.15f).coerceIn(0.20f, 260f)
        val planeExtent = (lodScaleDist * 6.8f).coerceIn(56f, 1850f)

        // Precompute Blender base-10 logarithmic decade LOD once on CPU (0.001m .. 1000m)
        val logScale = log10(maxOf(lodScaleDist * 0.175, 0.0005))
        val lodFloor = floor(logScale)
        val lodFrac = (logScale - lodFloor).toFloat().coerceIn(0f, 1f)
        val cellSub = 10.0.pow(lodFloor - 1.0)
        val cellMid = 10.0.pow(lodFloor)
        val cellMajor = 10.0.pow(lodFloor + 1.0)
        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        val wSub = 0.13f * (1f - smoothstep(0.0f, 0.90f, lodFrac))
        val wMid = 0.36f + (0.13f - 0.36f) * smoothstep(0.05f, 0.95f, lodFrac)
        val wMajor = 0.36f

        // Snap the quad origin to the current major grid step to eliminate far-zoom vertex jitter
        val snapStep = maxOf(1.0, cellMajor)
        val snapX = (floor(camPos.x.toDouble() / snapStep) * snapStep).toFloat()
        val snapZ = (floor(camPos.z.toDouble() / snapStep) * snapStep).toFloat()

        GLES30.glUniform2f(uGridSnapOriginXZ, snapX, snapZ)
        GLES30.glUniform1f(uGridPlaneExtent, planeExtent)
        GLES30.glUniformMatrix4fv(uGridViewProj, 1, false, tempViewProj, 0)
        GLES30.glUniformMatrix4fv(uGridLightSpace, 1, false, shadowLightSpace, 0)
        GLES30.glUniform3f(uGridCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1f(uGridScaleDist, lodScaleDist)
        GLES30.glUniform4f(
            uGridLodCells,
            (1.0 / cellSub).toFloat(),
            (1.0 / cellMid).toFloat(),
            (1.0 / cellMajor).toFloat(),
            lodFrac
        )
        GLES30.glUniform4f(uGridLodWeights, wSub, wMid, wMajor, 0f)
        setColorUniform(uGridBgColor, bgHex)
        GLES30.glUniform1f(uGridShadowTexelSize, 1f / activeShadowMapSize.toFloat())
        if (useShadows) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glUniform1i(uGridShadowMap, 4)
            GLES30.glUniform1i(uGridHasShadowMap, 1)
        } else {
            if (defaultWhiteTex != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
            }
            GLES30.glUniform1i(uGridShadowMap, 4)
            GLES30.glUniform1i(uGridHasShadowMap, 0)
        }

        GLES30.glBindVertexArray(gridVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, gridVertexCount)
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glDepthMask(true)
    }

    /**
     * Renders a crisp, watertight 2-pass glowing orange silhouette contour around the selected
     * 3D object (soft outer glow halo + sharp luminous core border) matching Prisma3D / Blender.
     */
    private fun drawSelectionOutlinePass(
        cacheKey: String,
        mesh: MeshData,
        worldMatrix: FloatArray,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        viewportWidth: Int,
        viewportHeight: Int,
        isEditMode: Boolean
    ) {
        if (outlineProgram == 0) return
        val gpuMesh = getOrUploadGpuMesh(cacheKey, mesh)
        GLES30.glUseProgram(outlineProgram)
        GLES30.glUniformMatrix4fv(uOutlineModel, 1, false, worldMatrix, 0)
        computeNormalMatrix3x3(worldMatrix, tempNormalMat)
        GLES30.glUniformMatrix3fv(uOutlineNormalMat, 1, false, tempNormalMat, 0)
        GLES30.glUniformMatrix4fv(uOutlineView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uOutlineProj, 1, false, tempProjMat, 0)
        GLES30.glUniform2f(uOutlineViewportSize, viewportWidth.toFloat(), viewportHeight.toFloat())

        val useSkinning = skeleton != null && skeleton.bones.isNotEmpty()
        GLES30.glUniform1i(uOutlineUseSkinning, if (useSkinning) 1 else 0)
        if (useSkinning) {
            val palette = getOrComputeSkinningPalette(cacheKey, skeleton, bonePose)
            GLES30.glUniformMatrix4fv(uOutlineBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
        }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_FRONT)

        GLES30.glBindVertexArray(gpuMesh.vaoId)
        val dpiScale = (minOf(viewportWidth, viewportHeight) / 420f).coerceIn(1.0f, 3.4f)
        val auraScale = (if (isEditMode) 1.15f else 1.0f) * dpiScale

        // 4-Pass Progressive Feathered Warm-Orange Glow Aura (buttery luminous halo at any screen DPI)
        GLES30.glUniform1f(uOutlinePx, 6.2f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.50f, 0.08f, 0.11f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glUniform1f(uOutlinePx, 4.1f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.54f, 0.10f, 0.22f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glUniform1f(uOutlinePx, 2.4f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.60f, 0.14f, 0.44f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glUniform1f(uOutlinePx, 1.25f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.68f, 0.22f, 0.94f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glBindVertexArray(0)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
    }

    private fun drawOnionSkinGhosts(cfg: RenderConfig) {
        val curFrame = cfg.scene.timeline.currentFrame
        val total = cfg.scene.timeline.totalFrames.toFloat().coerceAtLeast(1f)
        val prevFrame = (curFrame - 6f).coerceIn(0f, total)
        val nextFrame = (curFrame + 6f).coerceIn(0f, total)

        GLES30.glDepthMask(false)
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uProjection, 1, false, tempProjMat, 0)

        fun renderGhostAt(frame: Float, r: Float, g: Float, b: Float) {
            if (abs(frame - curFrame) < 0.4f) return
            val eval = AnimationEvaluator.evaluate(cfg.scene, frame)
            for (node in cfg.scene.nodes) {
                if (node.skeleton == null) continue
                val mesh = node.mesh ?: continue
                val st = eval.nodeStates[node.id] ?: continue
                if (!st.visible) continue
                drawMeshSolidCached(
                    cacheKey = node.id,
                    mesh = mesh,
                    worldMatrix = st.worldMatrix,
                    material = node.material,
                    skeleton = node.skeleton,
                    bonePose = st.boneRotations,
                    selectionLevel = 0,
                    ghostAlpha = 0.28f,
                    ghostR = r,
                    ghostG = g,
                    ghostB = b
                )
            }
        }
        renderGhostAt(prevFrame, 0.13f, 0.83f, 0.93f) // Previous frame = Cyan
        renderGhostAt(nextFrame, 0.96f, 0.62f, 0.04f) // Next frame = Amber
        GLES30.glUniform1f(uGhostAlpha, 0f)
        GLES30.glDepthMask(true)
    }

    /**
     * Lightweight procedural 3D facial animation overlay attached to a rigged humanoid's head bone.
     * Renders dynamic eyelid blinks, brow expressions, and speaking mouth shapes in both viewport and MP4 export.
     */
    private fun drawProceduralFaceOverlay(
        node: SceneNode,
        state: EvaluatedNodeState,
        nodeShading: Int
    ) {
        val facial = state.facialState
        if (!facial.active) return
        val skel = node.skeleton ?: return
        val headBone = skel.bones.firstOrNull { it.id == "head" } ?: return
        if (headBone.length < 0.16f) return

        // Skip non-humanoid rigs, visor mannequins, and helmeted knights
        val lowerName = node.name.lowercase()
        if (lowerName.contains("knight") || lowerName.contains("mannequin") ||
            lowerName.contains("peacock") || lowerName.contains("tiger") ||
            lowerName.contains("elephant") || lowerName.contains("dog") ||
            lowerName.contains("cub")
        ) return

        val restWorlds = skel.computeBoneWorldMatrices(skel.bones.associate { it.id to Vec3.ZERO })
        val restHead = restWorlds["head"] ?: return
        if (restHead[13] < 0.9f) return // Quadruped / non-standing rig guard
        val poseWorlds = skel.computeBoneWorldMatrices(state.boneRotations)
        val poseHead = poseWorlds["head"] ?: return

        val headSkinMat = Math3D.multiply(poseHead, Math3D.invert(restHead))
        val worldHeadSkin = Math3D.multiply(state.worldMatrix, headSkinMat)
        val h = (headBone.length / 0.34f).coerceIn(0.45f, 1.85f)

        GLES30.glUseProgram(meshProgram)
        GLES30.glUniform1i(uShadingMode, nodeShading)

        fun drawFaceBox(pos: Vec3, rotDeg: Vec3, scale: Vec3, mat: MaterialData) {
            val local = Math3D.createTrsMatrix(pos, rotDeg, scale)
            val world = Math3D.multiply(worldHeadSkin, local)
            drawMeshSolidCached(
                cacheKey = "__face_unit_cube__",
                mesh = faceUnitCubeMesh,
                worldMatrix = world,
                material = mat,
                skeleton = null,
                bonePose = emptyMap(),
                selectionLevel = 0,
                ghostAlpha = 0f,
                ghostR = 0f,
                ghostG = 0f,
                ghostB = 0f
            )
        }

        // 1. Dynamic 3D Eyelids (blinking, squint, and wide-eye fear/idea/surprised expansion)
        val lidCover = maxOf(facial.blinkAmount, facial.eyeSquint * 0.45f).coerceIn(0f, 1f)
        if (facial.eyeWide > 0.08f && lidCover < 0.45f) {
            val wideBoost = facial.eyeWide.coerceIn(0f, 1f) * (1f - lidCover)
            val eyeW = (0.064f + 0.024f * wideBoost) * h
            val eyeH = (0.048f + 0.028f * wideBoost) * h
            val eyeY = (1.825f + facial.eyeLookY * 0.008f) * h
            val glanceX = facial.eyeLookX * 0.012f * h
            val scleraScale = Vec3(eyeW, eyeH, 0.014f * h)
            val pupilScale = Vec3(eyeW * 0.44f, eyeH * 0.48f, 0.016f * h)
            drawFaceBox(Vec3(-0.062f * h, eyeY, 0.191f * h), Vec3.ZERO, scleraScale, faceWideScleraMat)
            drawFaceBox(Vec3(0.062f * h, eyeY, 0.191f * h), Vec3.ZERO, scleraScale, faceWideScleraMat)
            drawFaceBox(Vec3(-0.062f * h + glanceX, eyeY, 0.195f * h), Vec3.ZERO, pupilScale, faceWidePupilMat)
            drawFaceBox(Vec3(0.062f * h + glanceX, eyeY, 0.195f * h), Vec3.ZERO, pupilScale, faceWidePupilMat)
        }
        if (lidCover > 0.04f) {
            val lidH = (0.066f * h * lidCover).coerceAtLeast(0.004f * h)
            val lidY = 1.858f * h - lidH * 0.5f
            val lidScale = Vec3(0.072f * h, lidH, 0.018f * h)
            drawFaceBox(Vec3(-0.062f * h, lidY, 0.193f * h), Vec3.ZERO, lidScale, faceEyelidMat)
            drawFaceBox(Vec3(0.062f * h, lidY, 0.193f * h), Vec3.ZERO, lidScale, faceEyelidMat)
        }

        // 2. Dynamic 3D Eyebrows (angry V / sad / surprised raise + wide-eye lift)
        val effectiveBrowRaise = (facial.browRaise + facial.eyeWide * 0.35f).coerceIn(-1f, 1.25f)
        if (abs(facial.browTilt) > 0.05f || abs(effectiveBrowRaise) > 0.05f) {
            val browY = (1.876f + effectiveBrowRaise * 0.022f) * h
            val tiltDeg = facial.browTilt * 22f
            val browScale = Vec3(0.068f * h, 0.017f * h, 0.020f * h)
            // Negative browTilt = angry V (inner ends down), Positive = sad /\ (inner ends up)
            drawFaceBox(Vec3(-0.064f * h, browY, 0.194f * h), Vec3(0f, 0f, tiltDeg), browScale, faceBrowMat)
            drawFaceBox(Vec3(0.064f * h, browY, 0.194f * h), Vec3(0f, 0f, -tiltDeg), browScale, faceBrowMat)
        }

        // 3. Dynamic 3D Speaking Mouth & Smile/Frown Shape
        val mouthW = (0.070f * h * facial.mouthWidth).coerceIn(0.032f * h, 0.115f * h)
        if (facial.mouthOpen > 0.04f) {
            val mouthH = (0.010f + facial.mouthOpen * 0.046f) * h
            val mouthY = (1.716f - facial.mouthOpen * 0.008f) * h
            drawFaceBox(
                pos = Vec3(0f, mouthY, 0.188f * h),
                rotDeg = Vec3.ZERO,
                scale = Vec3(mouthW, mouthH, 0.020f * h),
                mat = faceMouthCavityMat
            )
            if (facial.mouthOpen > 0.22f && facial.mouthSmile > 0.12f) {
                drawFaceBox(
                    pos = Vec3(0f, mouthY + mouthH * 0.28f, 0.194f * h),
                    rotDeg = Vec3.ZERO,
                    scale = Vec3(mouthW * 0.78f, mouthH * 0.22f, 0.012f * h),
                    mat = faceTeethMat
                )
            }
        } else if (abs(facial.mouthSmile) > 0.15f) {
            val lipTilt = facial.mouthSmile * 14f
            val halfW = mouthW * 0.52f
            val lipScale = Vec3(halfW, 0.012f * h, 0.016f * h)
            val lipY = (1.718f + facial.mouthSmile * 0.004f) * h
            drawFaceBox(Vec3(-halfW * 0.45f, lipY, 0.187f * h), Vec3(0f, 0f, -lipTilt), lipScale, faceLipMat)
            drawFaceBox(Vec3(halfW * 0.45f, lipY, 0.187f * h), Vec3(0f, 0f, lipTilt), lipScale, faceLipMat)
        }
    }

    private fun setColorUniform(loc: Int, hex: Long) {
        GLES30.glUniform3f(
            loc,
            ((hex shr 16) and 0xFF) / 255f,
            ((hex shr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f
        )
    }

    private fun effectiveConfigForPicking(): RenderConfig {
        val cfg = config
        val override = liveCameraOverride ?: return cfg
        return cfg.copy(scene = cfg.scene.copy(viewportCamera = override))
    }

    /**
     * Picks a 3D Transform Gizmo axis, Eye Look-At target diamond, or Ground Root Ring.
     */
    fun pickGizmoAxisAtScreenPoint(touchX: Float, touchY: Float): GizmoAxisHit =
        picker.pickGizmoAxisAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    /**
     * Projects a 2D drag delta along the picked 3D Gizmo axis or ground plane.
     */
    fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectAxisDragDelta(anchorWorld, axis, deltaX, deltaY)

    /**
     * Computes exact 1:1 circular rotation angle delta in degrees around the active rotated gizmo axis.
     */
    fun computeRotateAxisAngleDeltaDeg(
        basis: GizmoBasis,
        axis: GizmoAxisHit,
        prevX: Float,
        prevY: Float,
        curX: Float,
        curY: Float
    ): Float = picker.computeRotateAxisAngleDeltaDeg(basis, axis, prevX, prevY, curX, curY)

    /**
     * Returns the live character/object-synced [GizmoBasis] for the currently selected node.
     */
    fun computeSelectedGizmoBasis(): GizmoBasis? {
        val cfg = config
        val selId = cfg.selectedNodeId ?: return null
        val node = cfg.scene.nodes.firstOrNull { it.id == selId } ?: return null
        val snap = cachedEvalSnapshot
        val evaluated = snap?.takeIf {
            it.nodes === cfg.scene.nodes &&
                it.timeline === cfg.scene.timeline &&
                it.audioTrack === cfg.scene.audioTrack &&
                it.frameBits == cfg.scene.timeline.currentFrame.toRawBits()
        }?.evaluated ?: AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[selId] ?: return null
        return SceneViewportPicker.computeGizmoBasis(node, state, cfg.transformTool)
    }

    private fun getOrComputeSkinningPalette(
        cacheKey: String,
        skeleton: SkeletonData,
        bonePose: Map<String, Vec3>
    ): FloatArray {
        val existing = frameSkinPaletteCache[cacheKey]
        if (existing != null) return existing
        val computed = skeleton.computeSkinningPalette(bonePose)
        frameSkinPaletteCache[cacheKey] = computed
        return computed
    }

    private fun emitGizmoLabelsIfChanged(cfg: RenderConfig, next: GizmoScreenLabels) {
        val cb = cfg.onGizmoLabelsUpdated ?: return
        val prev = lastEmittedGizmoLabels
        fun pairChanged(a: Pair<Float, Float>?, b: Pair<Float, Float>?): Boolean {
            if ((a == null) != (b == null)) return true
            if (a == null || b == null) return false
            return abs(a.first - b.first) >= 1.25f || abs(a.second - b.second) >= 1.25f
        }
        val changed = prev == null ||
            prev.viewportW != next.viewportW ||
            prev.viewportH != next.viewportH ||
            pairChanged(prev.xPos, next.xPos) ||
            pairChanged(prev.yPos, next.yPos) ||
            pairChanged(prev.zPos, next.zPos)
        if (changed) {
            lastEmittedGizmoLabels = next
            cb(next)
        }
    }

    /**
     * Picks an interactive 3D IK handle (diamond) if touch lands within generous touch radius.
     */
    fun pickIkHandleAtScreenPoint(touchX: Float, touchY: Float): Pair<String, IkLimb>? =
        picker.pickIkHandleAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    fun getIkHandleWorldPos(nodeId: String, limb: IkLimb): Vec3? =
        picker.getIkHandleWorldPos(config, nodeId, limb)

    /**
     * Maps a 2D screen drag offset onto the camera-facing 3D plane passing through [anchorWorld],
     * giving natural 1:1 finger-to-limb IK manipulation from any orbit angle.
     */
    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY)

    /**
     * Unprojects a screen touch (x, y) into a 3D world ray and picks the nearest visible object or bone.
     */
    fun pickAtScreenPoint(touchX: Float, touchY: Float): Pair<String?, String?> =
        picker.pickAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    /**
     * Computes view and projection matrices.
     * For an active Scene Camera (CAMERA_VIEW or export), uses the camera's own world position and
     * rotation (looking along local -Z with local +Y up) rather than forcing it to stare at orbit cam.target.
     */
    private fun computeCameraMatricesInto(
        scene: SceneDocument,
        cam: ViewportCameraState,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewMat: FloatArray,
        projMat: FloatArray
    ): Vec3 {
        val activeSceneCam = scene.nodes.firstOrNull { it.nodeType == NodeType.CAMERA && (it.camera?.isActive == true) }
        if ((cam.preset == CameraPreset.CAMERA_VIEW || forExport) && activeSceneCam != null) {
            val camState = evaluated.nodeStates[activeSceneCam.id]
            val worldMat = camState?.worldMatrix ?: activeSceneCam.transform.toMatrix()
            val pos = Vec3(worldMat[12], worldMat[13], worldMat[14])
            val forward = extractForwardFromMatrix(worldMat)
            val up = extractUpFromMatrix(worldMat)
            val lookAtTarget = pos + forward
            val fov = (camState?.cameraFov ?: activeSceneCam.camera?.fov ?: 45f).coerceIn(18f, 105f)
            val near = (activeSceneCam.camera?.nearClip ?: 0.1f).coerceIn(0.02f, 5f)
            val far = (activeSceneCam.camera?.farClip ?: 150f).coerceIn(20f, 500f)
            Matrix.setLookAtM(
                viewMat, 0,
                pos.x, pos.y, pos.z,
                lookAtTarget.x, lookAtTarget.y, lookAtTarget.z,
                up.x, up.y, up.z
            )
            Matrix.perspectiveM(projMat, 0, fov, aspect, near, far)
            return pos
        }

        val (yaw, pitch) = SceneViewportPicker.resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
        val dist = cam.distance.coerceIn(SceneViewportPicker.MIN_CAMERA_DISTANCE, SceneViewportPicker.MAX_CAMERA_DISTANCE)
        val eye = Math3D.orbitCameraPosition(cam.target, yaw, pitch, dist)
        Matrix.setLookAtM(viewMat, 0, eye.x, eye.y, eye.z, cam.target.x, cam.target.y, cam.target.z, 0f, 1f, 0f)

        val dynamicNear = (dist * 0.008f).coerceIn(0.015f, 0.5f)
        val dynamicFar = maxOf(SceneViewportPicker.CAMERA_FAR, dist * 8f).coerceIn(360f, 2400f)
        if (cam.orthographic) {
            val halfH = (dist * SceneViewportPicker.ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.06f)
            val halfW = halfH * aspect
            Matrix.orthoM(projMat, 0, -halfW, halfW, -halfH, halfH, dynamicNear, dynamicFar)
        } else {
            Matrix.perspectiveM(projMat, 0, SceneViewportPicker.CAMERA_FOV_DEG, aspect, dynamicNear, dynamicFar)
        }
        return eye
    }

    private fun getOrUploadGpuMesh(cacheKey: String, mesh: MeshData): GpuMeshHandle {
        val existing = gpuMeshCache[cacheKey]
        if (existing != null &&
            existing.version == mesh.version &&
            existing.vertexCount == mesh.vertexCount &&
            existing.indexCount == mesh.indices.size
        ) {
            existing.lastUsedFrame = frameCounter
            return existing
        }
        existing?.release()

        val vaoArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        val vao = vaoArr[0]
        val vbos = IntArray(8)
        GLES30.glGenBuffers(8, vbos, 0)

        GLES30.glBindVertexArray(vao)

        fun uploadFloatAttr(vbo: Int, loc: Int, comps: Int, data: FloatArray) {
            val buf = allocateDirectFloatBuffer(data.size).apply { put(data); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, comps, GLES30.GL_FLOAT, false, 0, 0)
        }

        val vc = mesh.vertexCount.coerceAtLeast(1)
        val posArr = if (mesh.vertices.size >= vc * 3) mesh.vertices else FloatArray(vc * 3)
        val normArr = if (mesh.normals.size >= vc * 3) {
            mesh.normals
        } else {
            FloatArray(vc * 3) { idx -> if (idx % 3 == 1) 1f else 0f }.also { out ->
                mesh.normals.copyInto(out, 0, 0, minOf(mesh.normals.size, out.size))
            }
        }
        val uvArr = if (mesh.uvs.size >= vc * 2) {
            mesh.uvs
        } else {
            FloatArray(vc * 2).also { out ->
                mesh.uvs.copyInto(out, 0, 0, minOf(mesh.uvs.size, out.size))
            }
        }
        val jIdxFloats = FloatArray(vc * 4) { idx ->
            if (idx < mesh.jointIndices.size) mesh.jointIndices[idx].toFloat() else 0f
        }
        val jWgtArr = if (mesh.jointWeights.size >= vc * 4) {
            mesh.jointWeights
        } else {
            FloatArray(vc * 4) { idx -> if (idx % 4 == 0) 1f else 0f }.also { out ->
                mesh.jointWeights.copyInto(out, 0, 0, minOf(mesh.jointWeights.size, out.size))
            }
        }
        val cArr = if (mesh.colors.size >= vc * 3) {
            mesh.colors
        } else {
            FloatArray(vc * 3) { 1f }.also { out ->
                mesh.colors.copyInto(out, 0, 0, minOf(mesh.colors.size, out.size))
            }
        }

        val smoothNormArr = computePositionAveragedSmoothNormals(posArr, normArr, vc)

        uploadFloatAttr(vbos[0], 0, 3, posArr)
        uploadFloatAttr(vbos[1], 1, 3, normArr)
        uploadFloatAttr(vbos[2], 2, 2, uvArr)
        uploadFloatAttr(vbos[3], 3, 4, jIdxFloats)
        uploadFloatAttr(vbos[4], 4, 4, jWgtArr)
        uploadFloatAttr(vbos[5], 5, 3, cArr)
        uploadFloatAttr(vbos[6], 6, 3, smoothNormArr)

        val safeIndices = IntArray(mesh.indices.size) { i ->
            mesh.indices[i].coerceIn(0, vc - 1)
        }
        val iBuf = ByteBuffer.allocateDirect(safeIndices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(safeIndices)
            position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbos[7])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, safeIndices.size * 4, iBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val handle = GpuMeshHandle(
            version = mesh.version,
            vertexCount = mesh.vertexCount,
            indexCount = mesh.indices.size,
            vaoId = vao,
            vboIds = vbos,
            lastUsedFrame = frameCounter
        )
        gpuMeshCache[cacheKey] = handle
        return handle
    }

    private fun drawMeshSolidCached(
        cacheKey: String,
        mesh: MeshData,
        worldMatrix: FloatArray,
        material: MaterialData,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        selectionLevel: Int,
        ghostAlpha: Float,
        ghostR: Float,
        ghostG: Float,
        ghostB: Float,
        mediaPlane: MediaPlaneData? = null
    ) {
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMatrix, 0)
        computeNormalMatrix3x3(worldMatrix, tempNormalMat)
        GLES30.glUniformMatrix3fv(uNormalMatrix, 1, false, tempNormalMat, 0)

        val baseHex = material.baseColor
        val emHex = material.emissionColor
        GLES30.glUniform3f(
            uBaseColor,
            ((baseHex shr 16) and 0xFF) / 255f,
            ((baseHex shr 8) and 0xFF) / 255f,
            (baseHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(uRoughness, material.roughness.coerceIn(0.04f, 1f))
        GLES30.glUniform1f(uMetallic, material.metallic.coerceIn(0f, 1f))
        GLES30.glUniform1f(uOpacity, material.opacity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uSubsurface, material.subsurface.coerceIn(0f, 1f))
        GLES30.glUniform3f(
            uEmissionColor,
            ((emHex shr 16) and 0xFF) / 255f,
            ((emHex shr 8) and 0xFF) / 255f,
            (emHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(uEmissionStrength, material.emissionStrength.coerceAtLeast(0f))
        GLES30.glUniform1f(uUvScale, material.uvScale.coerceIn(0.1f, 16f))
        GLES30.glUniform1f(uNormalStrength, material.normalStrength)
        val isUnlit = material.unlit || material.shaderStyle.equals("UNLIT", ignoreCase = true) || mediaPlane != null
        GLES30.glUniform1i(uUnlit, if (isUnlit) 1 else 0)
        GLES30.glUniform1i(uIsSelected, selectionLevel)
        GLES30.glUniform1i(uUseVertexColors, if (mesh.useVertexColors) 1 else 0)
        GLES30.glUniform3f(uGhostColor, ghostR, ghostG, ghostB)
        GLES30.glUniform1f(uGhostAlpha, ghostAlpha)

        // Media / 3D VFX Plane chroma-key & emissive boost uniforms
        val chromaInt = when (mediaPlane?.chromaKeyMode) {
            ChromaKeyMode.BLACK -> 1
            ChromaKeyMode.GREEN -> 2
            else -> 0
        }
        GLES30.glUniform1i(uChromaKeyMode, chromaInt)
        GLES30.glUniform1f(uChromaThreshold, (mediaPlane?.chromaThreshold ?: 0.18f).coerceIn(0.02f, 0.85f))
        GLES30.glUniform1f(uEmissiveBoost, (mediaPlane?.emissiveBoost ?: 1.0f).coerceIn(0.5f, 4.0f))

        // Face Culling (AUTO/NONE = double-sided, BACK = cull back faces, FRONT = cull front faces)
        val effectiveCull = if (mediaPlane != null) CullMode.NONE else material.cullMode
        when (effectiveCull) {
            CullMode.BACK -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
            }
            CullMode.FRONT -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_FRONT)
            }
            CullMode.AUTO, CullMode.NONE -> {
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            }
        }

        if (ghostAlpha <= 0.001f) {
            // Texture unit 0: Media Plane or Albedo / Skin Preset (with Linear vs Nearest Pixel-Blend filtering)
            val mediaTexId = mediaPlane?.localCachePath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
            val texId = if (mediaTexId != 0) mediaTexId else getOrLoadMaterialTexture(material)
            if (texId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                val minFilter = if (material.pixelBlend) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_NEAREST
                val magFilter = if (material.pixelBlend) GLES30.GL_LINEAR else GLES30.GL_NEAREST
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, minFilter)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, magFilter)
                GLES30.glUniform1i(uTexture, 0)
                GLES30.glUniform1i(uHasTexture, 1)
            } else {
                GLES30.glUniform1i(uHasTexture, 0)
            }

            // Texture unit 1: Metallic Map
            val metalTexId = material.metallicMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
            if (metalTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, metalTexId)
                GLES30.glUniform1i(uMetallicMap, 1)
                GLES30.glUniform1i(uHasMetallicMap, 1)
            } else {
                GLES30.glUniform1i(uHasMetallicMap, 0)
            }

            // Texture unit 2: Roughness Map
            val roughTexId = material.roughnessMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
            if (roughTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roughTexId)
                GLES30.glUniform1i(uRoughnessMap, 2)
                GLES30.glUniform1i(uHasRoughnessMap, 1)
            } else {
                GLES30.glUniform1i(uHasRoughnessMap, 0)
            }

            // Texture unit 3: Normal Map (custom file or auto-generated from SkinPreset)
            val normalTexId = getOrLoadMaterialNormalTexture(material)
            if (normalTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalTexId)
                GLES30.glUniform1i(uNormalMap, 3)
                GLES30.glUniform1i(uHasNormalMap, 1)
            } else {
                GLES30.glUniform1i(uHasNormalMap, 0)
            }

            // Texture unit 5: Reflection Map (equirectangular environment reflection)
            val reflTexId = material.reflectionMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
            if (reflTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, reflTexId)
                GLES30.glUniform1i(uReflectionMap, 5)
                GLES30.glUniform1i(uHasReflectionMap, 1)
            } else {
                GLES30.glUniform1i(uHasReflectionMap, 0)
            }
        } else {
            GLES30.glUniform1i(uHasTexture, 0)
            GLES30.glUniform1i(uHasMetallicMap, 0)
            GLES30.glUniform1i(uHasRoughnessMap, 0)
            GLES30.glUniform1i(uHasNormalMap, 0)
            GLES30.glUniform1i(uHasReflectionMap, 0)
        }

        val useSkinning = skeleton != null && skeleton.bones.isNotEmpty()
        GLES30.glUniform1i(uUseSkinning, if (useSkinning) 1 else 0)
        if (useSkinning) {
            val palette = getOrComputeSkinningPalette(cacheKey, skeleton, bonePose)
            GLES30.glUniformMatrix4fv(uBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
        }

        val gpuMesh = getOrUploadGpuMesh(cacheKey, mesh)
        GLES30.glBindVertexArray(gpuMesh.vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
        if (effectiveCull == CullMode.BACK || effectiveCull == CullMode.FRONT) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }
    }

    private fun getCachedMeshSignature(mesh: MeshData): String {
        val existing = meshSignatureCache[mesh.version]
        if (existing != null) return existing
        if (meshSignatureCache.size >= 512) {
            meshSignatureCache.clear()
        }
        val sig = InstancedBatchPlanner.computeMeshSignature(mesh)
        meshSignatureCache[mesh.version] = sig
        return sig
    }

    private fun uploadInstanceMatrices(matrices: List<FloatArray>): Int {
        val count = matrices.size
        if (count <= 0 || instanceMatrixVbo == 0) return 0
        val neededFloats = count * 16
        if (instanceMatrixFloatBuffer.capacity() < neededFloats) {
            val newCap = maxOf(neededFloats, instanceMatrixFloatBuffer.capacity() * 2)
            instanceMatrixFloatBuffer = allocateDirectFloatBuffer(newCap)
        }
        instanceMatrixFloatBuffer.clear()
        for (i in 0 until count) {
            instanceMatrixFloatBuffer.put(matrices[i], 0, 16)
        }
        instanceMatrixFloatBuffer.flip()

        val byteSize = neededFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceMatrixVbo)
        if (byteSize > instanceMatrixVboCapacityBytes) {
            val allocBytes = maxOf(byteSize, instanceMatrixVboCapacityBytes * 2, 64 * 64)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, allocBytes, null, GLES30.GL_DYNAMIC_DRAW)
            instanceMatrixVboCapacityBytes = allocBytes
        }
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteSize, instanceMatrixFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return count
    }

    /**
     * Binds per-instance mat4 columns to attribute locations 7..10 with divisor 1,
     * invokes `glDrawElementsInstanced`, and immediately restores divisor 0 & disables
     * attributes 7..10 so shared VAOs remain pristine for subsequent non-instanced draws.
     */
    private fun drawVaoInstanced(gpuMesh: GpuMeshHandle, instanceCount: Int) {
        GLES30.glBindVertexArray(gpuMesh.vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceMatrixVbo)
        for (col in 0..3) {
            val loc = 7 + col
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, 4, GLES30.GL_FLOAT, false, 64, col * 16)
            GLES30.glVertexAttribDivisor(loc, 1)
        }
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            gpuMesh.indexCount,
            GLES30.GL_UNSIGNED_INT,
            0,
            instanceCount
        )
        for (col in 0..3) {
            val loc = 7 + col
            GLES30.glVertexAttribDivisor(loc, 0)
            GLES30.glDisableVertexAttribArray(loc)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadInstancedSceneUniforms(
        u: InstancedMeshUniforms,
        camPos: Vec3,
        lightCount: Int,
        effectiveShadowDir: Vec3,
        isProExportPass: Boolean,
        litSky: EvaluatedSkyLighting,
        skyZenithR: Float,
        skyZenithG: Float,
        skyZenithB: Float,
        skyGroundR: Float,
        skyGroundG: Float,
        skyGroundB: Float,
        rimStrength: Float,
        useShadows: Boolean
    ) {
        GLES30.glUseProgram(instancedMeshProgram)
        GLES30.glUniformMatrix4fv(u.uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(u.uProjection, 1, false, tempProjMat, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, shadowLightSpace, 0)
        GLES30.glUniform3f(u.uCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1i(u.uLightCount, lightCount)
        GLES30.glUniform3fv(u.uLightPos, 4, lightPosArr, 0)
        GLES30.glUniform3fv(u.uLightDir, 4, lightDirArr, 0)
        GLES30.glUniform3fv(u.uLightColor, 4, lightColorArr, 0)
        GLES30.glUniform1fv(u.uLightIntensity, 4, lightIntArr, 0)
        GLES30.glUniform1fv(u.uLightRange, 4, lightRangeArr, 0)
        GLES30.glUniform2fv(u.uLightSpotCos, 4, lightSpotCosArr, 0)
        GLES30.glUniform1iv(u.uLightType, 4, lightTypeArr, 0)
        GLES30.glUniform3f(u.uShadowLightDir, effectiveShadowDir.x, effectiveShadowDir.y, effectiveShadowDir.z)
        GLES30.glUniform1f(u.uShadowTexelSize, 1f / activeShadowMapSize.toFloat())
        GLES30.glUniform1i(u.uHighQualityExport, if (isProExportPass) 1 else 0)
        GLES30.glUniform1f(u.uTextureLodBias, if (isProExportPass) -0.40f else 0.0f)

        GLES30.glUniform1i(u.uFogEnabled, if (litSky.fogEnabled) 1 else 0)
        GLES30.glUniform1f(u.uFogDistance, litSky.fogDistance)
        GLES30.glUniform1f(u.uFogOpacity, litSky.fogOpacity)
        GLES30.glUniform3f(u.uFogColor, litSky.fogColorLinear[0], litSky.fogColorLinear[1], litSky.fogColorLinear[2])
        GLES30.glUniform1f(u.uExposure, litSky.exposure)
        GLES30.glUniform3f(u.uSkyZenithLinear, skyZenithR, skyZenithG, skyZenithB)
        GLES30.glUniform3f(u.uSkyGroundLinear, skyGroundR, skyGroundG, skyGroundB)
        GLES30.glUniform3f(u.uRimWarmColor, litSky.sunColorLinear[0], litSky.sunColorLinear[1], litSky.sunColorLinear[2])
        GLES30.glUniform1f(u.uRimWarmStrength, rimStrength)

        GLES30.glUniform1i(u.uShadowMap, 4)
        GLES30.glUniform1i(u.uHasShadowMap, if (useShadows) 1 else 0)
        GLES30.glUniform1i(u.uIsSelected, 0)
        GLES30.glUniform3f(u.uGhostColor, 0f, 0f, 0f)
        GLES30.glUniform1f(u.uGhostAlpha, 0f)
        GLES30.glUniform1i(u.uChromaKeyMode, 0)
        GLES30.glUniform1f(u.uChromaThreshold, 0.18f)
        GLES30.glUniform1f(u.uEmissiveBoost, 1.0f)
    }

    private fun drawInstancedMeshBatch(
        u: InstancedMeshUniforms,
        batch: InstancedBatch<MeshDrawEntry>,
        globalShadingInt: Int
    ) {
        val rep = batch.items[0]
        val material = rep.node.material
        val mesh = rep.mesh
        val instanceCount = uploadInstanceMatrices(batch.worldMatrices)
        if (instanceCount <= 0) return

        val nodeShading = resolveNodeShadingMode(globalShadingInt, material)
        GLES30.glUniform1i(u.uShadingMode, nodeShading)

        val baseHex = material.baseColor
        val emHex = material.emissionColor
        GLES30.glUniform3f(
            u.uBaseColor,
            ((baseHex shr 16) and 0xFF) / 255f,
            ((baseHex shr 8) and 0xFF) / 255f,
            (baseHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(u.uRoughness, material.roughness.coerceIn(0.04f, 1f))
        GLES30.glUniform1f(u.uMetallic, material.metallic.coerceIn(0f, 1f))
        GLES30.glUniform1f(u.uOpacity, material.opacity.coerceIn(0f, 1f))
        GLES30.glUniform1f(u.uSubsurface, material.subsurface.coerceIn(0f, 1f))
        GLES30.glUniform3f(
            u.uEmissionColor,
            ((emHex shr 16) and 0xFF) / 255f,
            ((emHex shr 8) and 0xFF) / 255f,
            (emHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(u.uEmissionStrength, material.emissionStrength.coerceAtLeast(0f))
        GLES30.glUniform1f(u.uUvScale, material.uvScale.coerceIn(0.1f, 16f))
        GLES30.glUniform1f(u.uNormalStrength, material.normalStrength)
        val isUnlit = material.unlit || material.shaderStyle.equals("UNLIT", ignoreCase = true)
        GLES30.glUniform1i(u.uUnlit, if (isUnlit) 1 else 0)
        GLES30.glUniform1i(u.uUseVertexColors, if (mesh.useVertexColors) 1 else 0)

        when (material.cullMode) {
            CullMode.BACK -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
            }
            CullMode.FRONT -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_FRONT)
            }
            CullMode.AUTO, CullMode.NONE -> {
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            }
        }

        // Texture unit 0: Albedo / Skin Preset
        val texId = getOrLoadMaterialTexture(material)
        if (texId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            val minFilter = if (material.pixelBlend) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_NEAREST
            val magFilter = if (material.pixelBlend) GLES30.GL_LINEAR else GLES30.GL_NEAREST
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, minFilter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, magFilter)
            GLES30.glUniform1i(u.uTexture, 0)
            GLES30.glUniform1i(u.uHasTexture, 1)
        } else {
            GLES30.glUniform1i(u.uHasTexture, 0)
        }

        // Texture unit 1: Metallic Map
        val metalTexId = material.metallicMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
        if (metalTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, metalTexId)
            GLES30.glUniform1i(u.uMetallicMap, 1)
            GLES30.glUniform1i(u.uHasMetallicMap, 1)
        } else {
            GLES30.glUniform1i(u.uHasMetallicMap, 0)
        }

        // Texture unit 2: Roughness Map
        val roughTexId = material.roughnessMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
        if (roughTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roughTexId)
            GLES30.glUniform1i(u.uRoughnessMap, 2)
            GLES30.glUniform1i(u.uHasRoughnessMap, 1)
        } else {
            GLES30.glUniform1i(u.uHasRoughnessMap, 0)
        }

        // Texture unit 3: Normal Map
        val normalTexId = getOrLoadMaterialNormalTexture(material)
        if (normalTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalTexId)
            GLES30.glUniform1i(u.uNormalMap, 3)
            GLES30.glUniform1i(u.uHasNormalMap, 1)
        } else {
            GLES30.glUniform1i(u.uHasNormalMap, 0)
        }

        // Texture unit 5: Reflection Map
        val reflTexId = material.reflectionMapPath?.takeIf { it.isNotBlank() }?.let { getOrLoadTextureFile(it) } ?: 0
        if (reflTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, reflTexId)
            GLES30.glUniform1i(u.uReflectionMap, 5)
            GLES30.glUniform1i(u.uHasReflectionMap, 1)
        } else {
            GLES30.glUniform1i(u.uHasReflectionMap, 0)
        }

        val gpuMesh = getOrUploadGpuMesh(rep.node.id, mesh)
        drawVaoInstanced(gpuMesh, instanceCount)

        if (material.cullMode == CullMode.BACK || material.cullMode == CullMode.FRONT) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }
    }

    private fun drawMeshWireframeOverlay(
        mesh: MeshData,
        worldMatrix: FloatArray,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        viewProj: FloatArray,
        isEditMode: Boolean,
        editSubMode: EditSubMode,
        selectedElementIndex: Int
    ) {
        val vertexCount = mesh.vertexCount
        if (vertexCount <= 0) return

        val skinPalette = if (skeleton != null && skeleton.bones.isNotEmpty()) {
            skeleton.computeSkinningPalette(bonePose)
        } else null

        val requiredFloats = vertexCount * 3
        if (wireframeWorldVertsBuffer.size < requiredFloats) {
            wireframeWorldVertsBuffer = FloatArray(maxOf(requiredFloats, wireframeWorldVertsBuffer.size * 2))
        }
        val worldVerts = wireframeWorldVertsBuffer
        NativeMathBridge.skinAndTransformVertices(
            vertices = mesh.vertices,
            jointIndices = mesh.jointIndices,
            jointWeights = mesh.jointWeights,
            skinPalette = skinPalette,
            modelMatrix = worldMatrix,
            vertexCount = vertexCount,
            maxBones = SkeletonData.MAX_BONES,
            outWorldVerts = worldVerts
        )

        val maxTris = mesh.triangleCount.coerceAtMost(2400)
        val floatCount = maxTris * 6 * 7
        val buf = ensureDynamicBuffer(floatCount)
        var drawnVerts = 0
        for (t in 0 until maxTris) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) continue
            val highlightFace = isEditMode && editSubMode == EditSubMode.FACE && t == (selectedElementIndex % maxTris.coerceAtLeast(1))
            val r = if (highlightFace) 0.13f else 0.39f
            val g = if (highlightFace) 0.83f else 0.40f
            val b = if (highlightFace) 0.93f else 0.95f
            val a = if (highlightFace) 1.0f else 0.65f
            putSegFlat(buf, worldVerts, i0, i1, r, g, b, a)
            putSegFlat(buf, worldVerts, i1, i2, r, g, b, a)
            putSegFlat(buf, worldVerts, i2, i0, r, g, b, a)
            drawnVerts += 6
        }
        buf.position(0)
        if (drawnVerts > 0) {
            drawDynamicLines(buf, drawnVerts, viewProj, GLES30.GL_LINES, 1.5f)
        }

        if (isEditMode) {
            val vc = vertexCount.coerceAtMost(1500)
            val ptBuf = ensureDynamicBuffer(vc * 7)
            val selV = selectedElementIndex % vc.coerceAtLeast(1)
            for (i in 0 until vc) {
                val base = i * 3
                val isSel = editSubMode == EditSubMode.VERTEX && i == selV
                ptBuf.put(worldVerts[base]).put(worldVerts[base + 1]).put(worldVerts[base + 2])
                ptBuf.put(if (isSel) 0.13f else 0.96f)
                ptBuf.put(if (isSel) 0.83f else 0.62f)
                ptBuf.put(if (isSel) 0.93f else 0.04f)
                ptBuf.put(1.0f)
            }
            ptBuf.position(0)
            drawDynamicLines(ptBuf, vc, viewProj, GLES30.GL_POINTS, 9.0f)
        }
    }

    private fun drawSkeletonOverlay(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        selectedBoneId: String?,
        isNodeSelected: Boolean,
        viewProj: FloatArray
    ) {
        if (skeleton.bones.isEmpty()) return
        val joints = skeleton.computeWorldJointPositions(bonePose)
        val boneCount = skeleton.bones.size
        val lineBuf = ensureDynamicBuffer(boneCount * 10 * 7)
        var lineVerts = 0

        for (bone in skeleton.bones) {
            val (lh, lt) = joints[bone.id] ?: continue
            val h = Math3D.transformPoint(worldMatrix, lh)
            val t = Math3D.transformPoint(worldMatrix, lt)
            val isSel = bone.id == selectedBoneId
            val r = if (isSel) 0.13f else if (isNodeSelected) 0.96f else 0.60f
            val g = if (isSel) 0.83f else if (isNodeSelected) 0.62f else 0.65f
            val b = if (isSel) 0.93f else if (isNodeSelected) 0.04f else 0.80f

            val len = (t - h).length().coerceAtLeast(0.05f)
            val side = Vec3(0.042f * (len / 0.4f).coerceIn(0.6f, 1.4f), 0f, 0f)
            val mid = Vec3.lerp(h, t, 0.25f)
            val p1 = mid + side
            val p2 = mid - side

            putSeg(lineBuf, h, p1, r, g, b, 1f)
            putSeg(lineBuf, p1, t, r, g, b, 1f)
            putSeg(lineBuf, h, p2, r, g, b, 1f)
            putSeg(lineBuf, p2, t, r, g, b, 1f)
            putSeg(lineBuf, p1, p2, r, g, b, 1f)
            lineVerts += 10
        }
        lineBuf.position(0)
        drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.5f)

        val ptBuf = ensureDynamicBuffer(boneCount * 7)
        var ptVerts = 0
        for (bone in skeleton.bones) {
            val (lh, _) = joints[bone.id] ?: continue
            val h = Math3D.transformPoint(worldMatrix, lh)
            val isSel = bone.id == selectedBoneId
            val r = if (isSel) 0.13f else if (isNodeSelected) 0.96f else 0.60f
            val g = if (isSel) 0.83f else if (isNodeSelected) 0.62f else 0.65f
            val b = if (isSel) 0.93f else if (isNodeSelected) 0.04f else 0.80f
            ptBuf.put(h.x).put(h.y).put(h.z).put(r).put(g).put(b).put(1f)
            ptVerts++
        }
        ptBuf.position(0)
        drawDynamicLines(ptBuf, ptVerts, viewProj, GLES30.GL_POINTS, 12f)
    }

    /**
     * Draws glowing 3D octahedral IK target diamonds for Left/Right Hands (Cyan) & Left/Right Feet (Gold).
     */
    private fun drawIkHandlesOverlay(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        selectedLimb: IkLimb?,
        viewProj: FloatArray
    ) {
        val handles = IkSolver.computeIkHandleWorldPositions(skeleton, worldMatrix, bonePose)
        if (handles.isEmpty()) return

        val lineBuf = ensureDynamicBuffer(handles.size * 48 * 7)
        var verts = 0

        fun drawOcta(c: Vec3, s: Float, r: Float, g: Float, b: Float, a: Float) {
            val top = c + Vec3(0f, s, 0f)
            val bot = c + Vec3(0f, -s, 0f)
            val px = c + Vec3(s, 0f, 0f)
            val nx = c + Vec3(-s, 0f, 0f)
            val pz = c + Vec3(0f, 0f, s)
            val nz = c + Vec3(0f, 0f, -s)
            putSeg(lineBuf, top, px, r, g, b, a); putSeg(lineBuf, top, nx, r, g, b, a)
            putSeg(lineBuf, top, pz, r, g, b, a); putSeg(lineBuf, top, nz, r, g, b, a)
            putSeg(lineBuf, bot, px, r, g, b, a); putSeg(lineBuf, bot, nx, r, g, b, a)
            putSeg(lineBuf, bot, pz, r, g, b, a); putSeg(lineBuf, bot, nz, r, g, b, a)
            putSeg(lineBuf, px, pz, r, g, b, a); putSeg(lineBuf, pz, nx, r, g, b, a)
            putSeg(lineBuf, nx, nz, r, g, b, a); putSeg(lineBuf, nz, px, r, g, b, a)
            verts += 24
        }

        for ((limb, center) in handles) {
            val isSel = limb == selectedLimb
            val hex = limb.handleColorHex
            val r = ((hex shr 16) and 0xFF) / 255f
            val g = ((hex shr 8) and 0xFF) / 255f
            val b = (hex and 0xFF) / 255f
            drawOcta(center, if (isSel) 0.13f else 0.095f, r, g, b, 1.0f)
            if (isSel) {
                drawOcta(center, 0.18f, 1.0f, 1.0f, 1.0f, 0.92f)
            }
        }
        lineBuf.position(0)
        drawDynamicLines(lineBuf, verts, viewProj, GLES30.GL_LINES, 3.4f)

        val ptBuf = ensureDynamicBuffer(handles.size * 7)
        var ptCount = 0
        for ((limb, center) in handles) {
            val isSel = limb == selectedLimb
            val hex = limb.handleColorHex
            val r = if (isSel) 1f else ((hex shr 16) and 0xFF) / 255f
            val g = if (isSel) 1f else ((hex shr 8) and 0xFF) / 255f
            val b = if (isSel) 1f else (hex and 0xFF) / 255f
            ptBuf.put(center.x).put(center.y).put(center.z).put(r).put(g).put(b).put(1f)
            ptCount++
        }
        ptBuf.position(0)
        drawDynamicLines(ptBuf, ptCount, viewProj, GLES30.GL_POINTS, 18f)
    }

    private fun drawHelpersForLightsAndCameras(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        selectedNodeId: String?,
        viewProj: FloatArray
    ) {
        var helperVerts = 0
        for (node in scene.nodes) {
            if (node.nodeType == NodeType.LIGHT) helperVerts += 10
            else if (node.nodeType == NodeType.CAMERA) helperVerts += 16
        }
        if (helperVerts == 0) return

        val buf = ensureDynamicBuffer(helperVerts * 7)
        var written = 0
        for (node in scene.nodes) {
            val st = evaluated.nodeStates[node.id] ?: continue
            if (!st.visible) continue
            val wm = st.worldMatrix
            val p = Vec3(wm[12], wm[13], wm[14])
            val sel = node.id == selectedNodeId
            when (node.nodeType) {
                NodeType.LIGHT -> {
                    val r = if (sel) 0.13f else 0.96f
                    val g = if (sel) 0.83f else 0.72f
                    val b = if (sel) 0.93f else 0.22f
                    val s = 0.20f
                    putSeg(buf, p + Vec3(-s, 0f, 0f), p + Vec3(s, 0f, 0f), r, g, b, 0.85f)
                    putSeg(buf, p + Vec3(0f, -s, 0f), p + Vec3(0f, s, 0f), r, g, b, 0.85f)
                    putSeg(buf, p + Vec3(0f, 0f, -s), p + Vec3(0f, 0f, s), r, g, b, 0.85f)
                    written += 6
                    // Only show floor drop-line & aim ray when the light itself is selected (keeps viewport clean)
                    if (sel) {
                        putSeg(buf, p, Vec3(p.x, 0f, p.z), r * 0.55f, g * 0.55f, b * 0.55f, 0.65f)
                        written += 2
                        if (node.light?.lightType == LightType.DIRECTIONAL || node.light?.lightType == LightType.SPOT) {
                            val aimDir = extractForwardFromMatrix(wm)
                            putSeg(buf, p, p + aimDir * 1.4f, r, g, b, 1f)
                            written += 2
                        }
                    }
                }
                NodeType.CAMERA -> {
                    val r = if (sel) 0.13f else 0.65f
                    val g = if (sel) 0.83f else 0.72f
                    val b = if (sel) 0.93f else 0.90f
                    // Transform camera frustum corners by worldMatrix so gizmo matches actual rotation!
                    val c1 = Math3D.transformPoint(wm, Vec3(-0.22f, 0.14f, -0.45f))
                    val c2 = Math3D.transformPoint(wm, Vec3(0.22f, 0.14f, -0.45f))
                    val c3 = Math3D.transformPoint(wm, Vec3(0.22f, -0.14f, -0.45f))
                    val c4 = Math3D.transformPoint(wm, Vec3(-0.22f, -0.14f, -0.45f))
                    putSeg(buf, p, c1, r, g, b, 1f); putSeg(buf, p, c2, r, g, b, 1f)
                    putSeg(buf, p, c3, r, g, b, 1f); putSeg(buf, p, c4, r, g, b, 1f)
                    putSeg(buf, c1, c2, r, g, b, 1f); putSeg(buf, c2, c3, r, g, b, 1f)
                    putSeg(buf, c3, c4, r, g, b, 1f); putSeg(buf, c4, c1, r, g, b, 1f)
                    written += 16
                }
                else -> Unit
            }
        }
        if (written > 0) {
            buf.position(0)
            drawDynamicLines(buf, written, viewProj, GLES30.GL_LINES, 2.2f)
        }
    }

    /**
     * Draws Pro Studio character rig helpers for the selected character:
     * - Crisp white Ground Root-Ring circle on floor
     * - Sculpted camera-facing Eye Look-At reticle that tracks dragged head gaze
     * - Anti-aliased circular white IK/joint dots across the character skeleton
     */
    private fun drawCharacterStudioHandles(
        skeleton: SkeletonData,
        worldMatrix: FloatArray,
        bonePose: Map<String, Vec3>,
        camPos: Vec3,
        orthographic: Boolean,
        orthoDistance: Float,
        viewportAspect: Float,
        viewProj: FloatArray
    ) {
        val origin = Vec3(worldMatrix[12], worldMatrix[13], worldMatrix[14])
        val ringSegs = 40
        val eyeSegs = 16
        val lineBuf = ensureDynamicBuffer((ringSegs * 2 + eyeSegs * 6 + 16) * 7)
        var lineVerts = 0

        // 1. Crisp White Ground Root-Ring scaled consistently with character horizontal scale
        val ringRadius = SceneViewportPicker.computeCharacterRootRingRadius(worldMatrix)
        val ringY = origin.y + 0.025f
        for (i in 0 until ringSegs) {
            val a0 = (i.toDouble() / ringSegs.toDouble()) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / ringSegs.toDouble()) * 2.0 * PI
            val p0 = Vec3(origin.x + (cos(a0) * ringRadius).toFloat(), ringY, origin.z + (sin(a0) * ringRadius).toFloat())
            val p1 = Vec3(origin.x + (cos(a1) * ringRadius).toFloat(), ringY, origin.z + (sin(a1) * ringRadius).toFloat())
            putSeg(lineBuf, p0, p1, 0.96f, 0.97f, 1.0f, 0.94f)
            lineVerts += 2
        }

        // 2. Dynamic Eye Look-At Target Reticle (almond eye outline + iris circle + subtle sightline)
        val headRot = bonePose["head"]
            ?: skeleton.bones.firstOrNull { it.id.contains("head", ignoreCase = true) }?.poseRotation
            ?: Vec3.ZERO
        val eyeTarget = SceneViewportPicker.computeCharacterEyeTarget(origin, worldMatrix, headRot)
        val joints = skeleton.computeWorldJointPositions(bonePose)
        val headAnchor = joints["head"]?.let { (lh, lt) ->
            Math3D.transformPoint(worldMatrix, Vec3.lerp(lh, lt, 0.58f))
        } ?: (origin + Vec3(0f, 1.58f, 0.12f))
        putSeg(lineBuf, headAnchor, eyeTarget, 0.85f, 0.94f, 1.0f, 0.36f)
        lineVerts += 2

        // Distance-invariant Eye Look-At reticle billboard matching picker hit sphere size across zoom levels
        val eyeScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = eyeTarget,
            cameraPos = camPos,
            orthographic = orthographic,
            orthoDistance = orthoDistance,
            viewportAspect = viewportAspect
        )
        val toCam = (camPos - eyeTarget).normalized()
        val worldUp = if (abs(toCam.y) > 0.95f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        val eyeRight = worldUp.cross(toCam).normalized()
        val eyeUp = toCam.cross(eyeRight).normalized()
        val eyeW = 0.145f * eyeScale
        val eyeH = 0.085f * eyeScale
        for (i in 0 until eyeSegs) {
            val t0 = i.toFloat() / eyeSegs.toFloat()
            val t1 = (i + 1).toFloat() / eyeSegs.toFloat()
            val x0 = -eyeW + 2f * eyeW * t0
            val x1 = -eyeW + 2f * eyeW * t1
            val arch0 = sin(t0 * PI).toFloat() * eyeH
            val arch1 = sin(t1 * PI).toFloat() * eyeH
            // Upper eyelid arc
            putSeg(lineBuf, eyeTarget + eyeRight * x0 + eyeUp * arch0, eyeTarget + eyeRight * x1 + eyeUp * arch1, 0.96f, 0.98f, 1.0f, 0.98f)
            // Lower eyelid arc
            putSeg(lineBuf, eyeTarget + eyeRight * x0 - eyeUp * arch0, eyeTarget + eyeRight * x1 - eyeUp * arch1, 0.96f, 0.98f, 1.0f, 0.98f)
            lineVerts += 4
        }
        val irisR = 0.044f * eyeScale
        for (i in 0 until eyeSegs) {
            val a0 = (i.toDouble() / eyeSegs.toDouble()) * 2.0 * PI
            val a1 = ((i + 1).toDouble() / eyeSegs.toDouble()) * 2.0 * PI
            val p0 = eyeTarget + eyeRight * (cos(a0).toFloat() * irisR) + eyeUp * (sin(a0).toFloat() * irisR)
            val p1 = eyeTarget + eyeRight * (cos(a1).toFloat() * irisR) + eyeUp * (sin(a1).toFloat() * irisR)
            putSeg(lineBuf, p0, p1, 0.45f, 0.94f, 1.0f, 1.0f)
            lineVerts += 2
        }

        lineBuf.position(0)
        drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.6f)

        // 3. Crisp Circular White Joint Dots across skeleton + Eye Pupil center dot
        val ptBuf = ensureDynamicBuffer((skeleton.bones.size + 1) * 7)
        var ptCount = 0
        for (bone in skeleton.bones) {
            val (lh, _) = joints[bone.id] ?: continue
            val wh = Math3D.transformPoint(worldMatrix, lh)
            ptBuf.put(wh.x).put(wh.y).put(wh.z).put(0.98f).put(0.99f).put(1.0f).put(0.96f)
            ptCount++
        }
        ptBuf.put(eyeTarget.x).put(eyeTarget.y).put(eyeTarget.z).put(0.96f).put(0.98f).put(1.0f).put(1.0f)
        ptCount++
        ptBuf.position(0)
        drawDynamicLines(ptBuf, ptCount, viewProj, GLES30.GL_POINTS, 15.0f)
    }

    /**
     * Draws a glowing white 3D Catmull-Rom motion trajectory spline curve connecting the selected
     * object's position keyframes, plus crisp cyan keyframe waypoint dots along the curve.
     */
    private fun drawMotionTrajectoryPath(
        scene: SceneDocument,
        nodeId: String,
        viewProj: FloatArray
    ) {
        val (curvePts, keyPts) = AnimationEvaluator.samplePositionMotionPath(scene, nodeId, samplesPerSegment = 16)
        if (curvePts.size < 2) return

        val segCount = curvePts.size - 1
        val lineBuf = ensureDynamicBuffer(segCount * 2 * 7)
        for (i in 0 until segCount) {
            putSeg(lineBuf, curvePts[i], curvePts[i + 1], 0.94f, 0.97f, 1.0f, 0.88f)
        }
        lineBuf.position(0)
        drawDynamicLines(lineBuf, segCount * 2, viewProj, GLES30.GL_LINES, 2.8f)

        if (keyPts.isNotEmpty()) {
            val ptBuf = ensureDynamicBuffer(keyPts.size * 7)
            for (pt in keyPts) {
                ptBuf.put(pt.x).put(pt.y).put(pt.z).put(0.22f).put(0.76f).put(0.98f).put(1.0f)
            }
            ptBuf.position(0)
            drawDynamicLines(ptBuf, keyPts.size, viewProj, GLES30.GL_POINTS, 13.0f)
        }
    }

    /**
     * Draws refined, depth-tested Prisma3D / Blender-grade interactive 3D Viewport Gizmos:
     * - MOVE: Tapered precision stems + solid Z-buffered 16-sided shaded 3D cone arrowheads + center pivot ring
     * - ROTATE: 3 sleek camera-facing octant double-headed curved arcs + subtle axis ticks + center pivot ring
     * - SCALE: Tapered precision stems + solid Z-buffered shaded 3D mini-cubes + center pivot ring
     */
    private fun drawTransformGizmo(
        basis: GizmoBasis,
        camPos: Vec3,
        tool: TransformTool,
        activeAxis: TransformAxis,
        gizmoScale: Float,
        viewProj: FloatArray
    ) {
        val origin = basis.origin
        val xDir = basis.xAxis
        val yDir = basis.yAxis
        val zDir = basis.zAxis

        val len = SceneViewportPicker.GIZMO_AXIS_LENGTH * gizmoScale
        val xBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.X
        val yBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Y
        val zBright = activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Z

        // Vivid studio gizmo palette (matches Blender / Prisma3D)
        val xR = 0.92f; val xG = 0.22f; val xB = 0.24f
        val yR = 0.14f; val yG = 0.86f; val yB = 0.34f
        val zR = 0.18f; val zG = 0.48f; val zB = 0.98f

        val keyLight = Vec3(0.42f, 0.78f, 0.46f).normalized()

        fun shadeTri(a: Vec3, b: Vec3, c: Vec3, cr: Float, cg: Float, cb: Float): Triple<Float, Float, Float> {
            val n = (b - a).cross(c - a).normalized()
            val ndl = (n.dot(keyLight) * 0.5f + 0.5f).coerceIn(0f, 1f)
            val shade = 0.64f + 0.40f * ndl
            return Triple(
                (cr * shade).coerceAtMost(1f),
                (cg * shade).coerceAtMost(1f),
                (cb * shade).coerceAtMost(1f)
            )
        }

        fun putTriFlat(buf: FloatBuffer, a: Vec3, b: Vec3, c: Vec3, r: Float, g: Float, bl: Float, alpha: Float) {
            buf.put(a.x).put(a.y).put(a.z).put(r).put(g).put(bl).put(alpha)
            buf.put(b.x).put(b.y).put(b.z).put(r).put(g).put(bl).put(alpha)
            buf.put(c.x).put(c.y).put(c.z).put(r).put(g).put(bl).put(alpha)
        }

        fun putTriLit(buf: FloatBuffer, a: Vec3, b: Vec3, c: Vec3, cr: Float, cg: Float, cb: Float, alpha: Float = 1f) {
            val (r, g, bl) = shadeTri(a, b, c, cr, cg, cb)
            putTriFlat(buf, a, b, c, r, g, bl, alpha)
        }

        // Layer 1 (Translucent overlay): Center horizontal pivot ring + thin inner stem / axis reference ticks
        run {
            val ringSegs = 32
            val ringRad = 0.28f * gizmoScale
            val lineBuf = ensureDynamicBuffer((ringSegs * 2 + 12) * 7)
            var lineVerts = 0
            for (i in 0 until ringSegs) {
                val a0 = (i.toDouble() / ringSegs.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / ringSegs.toDouble()) * 2.0 * PI
                val p0 = origin + xDir * (cos(a0).toFloat() * ringRad) + zDir * (sin(a0).toFloat() * ringRad)
                val p1 = origin + xDir * (cos(a1).toFloat() * ringRad) + zDir * (sin(a1).toFloat() * ringRad)
                putSeg(lineBuf, p0, p1, 0.94f, 0.95f, 0.98f, 0.30f)
                lineVerts += 2
            }
            if (tool == TransformTool.ROTATE) {
                val tickLen = len * 0.72f
                val xb = if (xBright) 0.78f else 0.28f
                val yb = if (yBright) 0.82f else 0.28f
                val zb = if (zBright) 0.78f else 0.28f
                putSeg(lineBuf, origin + xDir * ringRad, origin + xDir * tickLen, xR, xG, xB, xb)
                putSeg(lineBuf, origin + yDir * (0.06f * gizmoScale), origin + yDir * tickLen, yR, yG, yB, yb)
                putSeg(lineBuf, origin + zDir * ringRad, origin + zDir * tickLen, zR, zG, zB, zb)
                lineVerts += 6
            } else {
                // Sleek tapered inner hairline stem from pivot ring edge out into solid cylinder shaft
                val innerEnd = len * 0.50f
                val xb = if (xBright) 0.94f else 0.32f
                val yb = if (yBright) 0.94f else 0.32f
                val zb = if (zBright) 0.94f else 0.32f
                putSeg(lineBuf, origin + xDir * ringRad, origin + xDir * innerEnd, xR, xG, xB, xb)
                putSeg(lineBuf, origin + yDir * (0.12f * gizmoScale), origin + yDir * innerEnd, yR, yG, yB, yb)
                putSeg(lineBuf, origin + zDir * ringRad, origin + zDir * innerEnd, zR, zG, zB, zb)
                lineVerts += 6
            }
            lineBuf.position(0)
            drawDynamicLines(lineBuf, lineVerts, viewProj, GLES30.GL_LINES, 2.2f)
        }

        // Layer 2 (True hardware Z-buffered 3D Gizmo Pass):
        // Clearing ONLY the depth buffer keeps the gizmo always cleanly above the scene mesh while
        // giving every 3D cone, shaft, cube, and curved arc 100% solid self-occlusion (zero inside-out glitches!).
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        if (tool == TransformTool.ROTATE) {
            val segs = 20
            val rad = len * SceneViewportPicker.ROTATE_ARC_RADIUS_RATIO
            val ribbonHalfW = 0.015f * gizmoScale
            val (sx, sy, sz) = SceneViewportPicker.computeCameraOctantSigns(origin, camPos, basis)
            val triBuf = ensureDynamicBuffer((segs * 3 * 6 + 36) * 7)
            var triVerts = 0

            val startRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_START_DEG.toDouble())
            val endRad = Math.toRadians(SceneViewportPicker.ROTATE_ARC_END_DEG.toDouble())

            fun addCameraFacingRotateArc(
                uBase: Vec3,
                vBase: Vec3,
                signU: Float,
                signV: Float,
                r: Float,
                g: Float,
                b: Float,
                bright: Boolean
            ) {
                val u = uBase * signU
                val v = vBase * signV
                val boost = if (bright) 1.0f else 0.34f
                val cr = r * boost; val cg = g * boost; val cb = b * boost
                val activeW = if (bright && activeAxis != TransformAxis.ALL) ribbonHalfW * 1.25f else ribbonHalfW
                val innerR = rad - activeW
                val outerR = rad + activeW

                // Taper the arc ends cleanly into the double arrowheads
                val bodyStart = startRad + 0.10
                val bodyEnd = endRad - 0.10
                for (i in 0 until segs) {
                    val a0 = bodyStart + (bodyEnd - bodyStart) * (i.toDouble() / segs.toDouble())
                    val a1 = bodyStart + (bodyEnd - bodyStart) * ((i + 1).toDouble() / segs.toDouble())
                    val d0 = u * cos(a0).toFloat() + v * sin(a0).toFloat()
                    val d1 = u * cos(a1).toFloat() + v * sin(a1).toFloat()
                    val p0In = origin + d0 * innerR
                    val p0Out = origin + d0 * outerR
                    val p1In = origin + d1 * innerR
                    val p1Out = origin + d1 * outerR
                    putTriFlat(triBuf, p0In, p0Out, p1Out, cr, cg, cb, 1f)
                    putTriFlat(triBuf, p0In, p1Out, p1In, cr, cg, cb, 1f)
                    triVerts += 6
                }

                // Crisp double arrowheads pointing tangentially outward at BOTH ends of the curved arc
                val tipLen = 0.105f * gizmoScale
                val wingW = 0.050f * gizmoScale
                fun addArcArrow(angRad: Double, tangentSign: Float) {
                    val c = cos(angRad).toFloat()
                    val s = sin(angRad).toFloat()
                    val radial = u * c + v * s
                    val tangent = (u * (-s) + v * c) * tangentSign
                    val base = origin + radial * rad
                    val tip = base + tangent * tipLen
                    val w1 = base + radial * wingW
                    val w2 = base - radial * wingW
                    putTriFlat(triBuf, tip, w1, w2, cr, cg, cb, 1f)
                    triVerts += 3
                }
                addArcArrow(bodyStart, -1f)
                addArcArrow(bodyEnd, 1f)
            }

            addCameraFacingRotateArc(yDir, zDir, sy, sz, xR, xG, xB, xBright) // X Red (rotates with character!)
            addCameraFacingRotateArc(xDir, zDir, sx, sz, yR, yG, yB, yBright) // Y Green (rotates with character!)
            addCameraFacingRotateArc(xDir, yDir, sx, sy, zR, zG, zB, zBright) // Z Blue (rotates with character!)

            triBuf.position(0)
            drawDynamicLines(triBuf, triVerts, viewProj, GLES30.GL_TRIANGLES, 1.0f)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            return
        }

        // Solid Z-Buffered 3D Precision Shafts + Shaded 16-Sided Cone Arrowheads (MOVE) or Mini-Cubes (SCALE)
        val triBuf = ensureDynamicBuffer(960 * 7)
        var triVerts = 0
        val shaftStart = len * 0.48f
        val shaftEnd = if (tool == TransformTool.SCALE) len * 0.80f else len * 0.72f
        val shaftRad = 0.015f * gizmoScale

        fun addSolidShaft(dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val pStart = origin + dir * shaftStart
            val pEnd = origin + dir * shaftEnd
            val sides = 10
            for (i in 0 until sides) {
                val a0 = (i.toDouble() / sides.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / sides.toDouble()) * 2.0 * PI
                val off0 = sideA * (cos(a0).toFloat() * shaftRad) + sideB * (sin(a0).toFloat() * shaftRad)
                val off1 = sideA * (cos(a1).toFloat() * shaftRad) + sideB * (sin(a1).toFloat() * shaftRad)
                putTriLit(triBuf, pStart + off0, pEnd + off1, pEnd + off0, cr, cg, cb)
                putTriLit(triBuf, pStart + off0, pStart + off1, pEnd + off1, cr, cg, cb)
                triVerts += 6
            }
        }

        fun addSolidCone(dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val tip = origin + dir * (len * 0.96f)
            val baseCenter = origin + dir * (len * 0.70f)
            val rad = 0.062f * gizmoScale
            val sides = 16
            for (i in 0 until sides) {
                val a0 = (i.toDouble() / sides.toDouble()) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / sides.toDouble()) * 2.0 * PI
                val p0 = baseCenter + sideA * (cos(a0).toFloat() * rad) + sideB * (sin(a0).toFloat() * rad)
                val p1 = baseCenter + sideA * (cos(a1).toFloat() * rad) + sideB * (sin(a1).toFloat() * rad)
                putTriLit(triBuf, tip, p0, p1, cr, cg, cb)
                putTriFlat(triBuf, baseCenter, p1, p0, cr * 0.64f, cg * 0.64f, cb * 0.64f, 1f)
                triVerts += 6
            }
        }

        fun addSolidCube(center: Vec3, dir: Vec3, sideA: Vec3, sideB: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.34f
            val cr = r * boost; val cg = g * boost; val cb = b * boost
            val s = 0.050f * gizmoScale
            val f1 = center + dir * s + sideA * s + sideB * s
            val f2 = center + dir * s - sideA * s + sideB * s
            val f3 = center + dir * s - sideA * s - sideB * s
            val f4 = center + dir * s + sideA * s - sideB * s
            val b1 = center - dir * s + sideA * s + sideB * s
            val b2 = center - dir * s - sideA * s + sideB * s
            val b3 = center - dir * s - sideA * s - sideB * s
            val b4 = center - dir * s + sideA * s - sideB * s
            fun quad(p1: Vec3, p2: Vec3, p3: Vec3, p4: Vec3) {
                putTriLit(triBuf, p1, p2, p3, cr, cg, cb)
                putTriLit(triBuf, p1, p3, p4, cr, cg, cb)
                triVerts += 6
            }
            quad(f1, f2, f3, f4)
            quad(b2, b1, b4, b3)
            quad(f1, b1, b2, f2)
            quad(f3, b3, b4, f4)
            quad(f1, f4, b4, b1)
            quad(f2, b2, b3, f3)
        }

        // Right-handed axis triplets so outward normals match shading cleanly on all 3 axes
        addSolidShaft(xDir, yDir, zDir, xR, xG, xB, xBright)
        addSolidShaft(yDir, zDir, xDir, yR, yG, yB, yBright)
        addSolidShaft(zDir, xDir, yDir, zR, zG, zB, zBright)

        if (tool == TransformTool.SCALE) {
            val tipCenter = len * 0.84f
            addSolidCube(origin + xDir * tipCenter, xDir, yDir, zDir, xR, xG, xB, xBright)
            addSolidCube(origin + yDir * tipCenter, yDir, zDir, xDir, yR, yG, yB, yBright)
            addSolidCube(origin + zDir * tipCenter, zDir, xDir, yDir, zR, zG, zB, zBright)
        } else {
            addSolidCone(xDir, yDir, zDir, xR, xG, xB, xBright)
            addSolidCone(yDir, zDir, xDir, yR, yG, yB, yBright)
            addSolidCone(zDir, xDir, yDir, zR, zG, zB, zBright)
        }
        triBuf.position(0)
        drawDynamicLines(triBuf, triVerts, viewProj, GLES30.GL_TRIANGLES, 1.0f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawDynamicLines(
        interleavedBuffer: FloatBuffer,
        vertexCount: Int,
        viewProj: FloatArray,
        mode: Int,
        widthOrPointSize: Float
    ) {
        if (vertexCount <= 0 || lineProgram == 0 || dynamicLineVbo == 0) return
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, viewProj, 0)
        GLES30.glUniform1f(uLinePointSize, widthOrPointSize)
        GLES30.glUniform1i(uLineIsPoint, if (mode == GLES30.GL_POINTS) 1 else 0)
        if (mode == GLES30.GL_LINES) GLES30.glLineWidth(widthOrPointSize)

        val stride = 7 * 4
        val byteSize = vertexCount * stride
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynamicLineVbo)
        if (byteSize > dynamicLineVboCapacityBytes) {
            val nextCap = maxOf(byteSize, (dynamicLineVboCapacityBytes * 2).coerceAtLeast(32_768))
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, nextCap, null, GLES30.GL_STREAM_DRAW)
            dynamicLineVboCapacityBytes = nextCap
        }
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteSize, interleavedBuffer)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 3 * 4)

        GLES30.glDrawArrays(mode, 0, vertexCount)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun initStaticGridVao() {
        // Unit XZ plane quad scaled dynamically in the vertex shader by uPlaneExtent for true infinite zoom range
        val quadXZ = floatArrayOf(
            -1f, -1f,
             1f, -1f,
             1f,  1f,
            -1f, -1f,
             1f,  1f,
            -1f,  1f
        )
        gridVertexCount = 6
        val buf = allocateDirectFloatBuffer(quadXZ.size).apply { put(quadXZ); position(0) }

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        gridVao = vaoArr[0]
        gridVbo = vboArr[0]

        GLES30.glBindVertexArray(gridVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadXZ.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun getOrLoadMaterialTexture(material: MaterialData): Int {
        material.texturePath?.takeIf { it.isNotBlank() }?.let { path ->
            val id = getOrLoadTextureFile(path)
            if (id != 0) return id
        }
        val presetName = material.skinPreset ?: return 0
        val preset = runCatching { SkinPreset.valueOf(presetName) }.getOrNull() ?: return 0
        if (preset == SkinPreset.NONE) return 0
        val cacheKey = "skin_preset:${preset.name}"
        textureCache[cacheKey]?.let { return it }
        val bmp = SkinTextureGenerator.generateBitmap(preset) ?: return 0
        return uploadBitmapTexture(cacheKey, bmp)
    }

    private fun getOrLoadMaterialNormalTexture(material: MaterialData): Int {
        material.normalMapPath?.takeIf { it.isNotBlank() }?.let { path ->
            val id = getOrLoadTextureFile(path)
            if (id != 0) return id
        }
        val presetName = material.skinPreset ?: return 0
        val preset = runCatching { SkinPreset.valueOf(presetName) }.getOrNull() ?: return 0
        if (preset == SkinPreset.NONE || preset == SkinPreset.UV_CHECKER) return 0
        val cacheKey = "skin_normal:${preset.name}"
        textureCache[cacheKey]?.let { return it }
        val bmp = SkinTextureGenerator.generateNormalBitmap(preset) ?: return 0
        return uploadBitmapTexture(cacheKey, bmp)
    }

    private fun getOrLoadTextureFile(path: String): Int {
        textureCache[path]?.let { return it }
        val file = File(path)
        if (!file.exists()) return 0
        val bmp = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            val maxAllowedDim = if (exportHighQuality) 4096 else 1024
            var sampleSize = 1
            while (maxDim > 0 && (maxDim / sampleSize) > maxAllowedDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        } ?: return 0
        return uploadBitmapTexture(path, bmp)
    }

    private fun uploadBitmapTexture(cacheKey: String, bmp: Bitmap): Int {
        // Evict least-recently-used GPU textures if cache exceeds 24 entries to prevent VRAM spikes
        while (textureCache.size >= 24) {
            val eldest = textureCache.entries.firstOrNull() ?: break
            GLES30.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            textureCache.remove(eldest.key)
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            if (maxAnisotropy >= 2f) {
                GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy)
            }
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            textureCache[cacheKey] = texId
        }
        bmp.recycle()
        return texId
    }

    private fun putSeg(buf: FloatBuffer, a: Vec3, b: Vec3, r: Float, g: Float, bl: Float, al: Float) {
        buf.put(a.x).put(a.y).put(a.z).put(r).put(g).put(bl).put(al)
        buf.put(b.x).put(b.y).put(b.z).put(r).put(g).put(bl).put(al)
    }

    private fun putSegFlat(
        buf: FloatBuffer,
        verts: FloatArray,
        i0: Int,
        i1: Int,
        r: Float,
        g: Float,
        bl: Float,
        al: Float
    ) {
        val a = i0 * 3
        val b = i1 * 3
        buf.put(verts[a]).put(verts[a + 1]).put(verts[a + 2]).put(r).put(g).put(bl).put(al)
        buf.put(verts[b]).put(verts[b + 1]).put(verts[b + 2]).put(r).put(g).put(bl).put(al)
    }

    private fun ensureDynamicBuffer(floatCapacity: Int): FloatBuffer {
        if (dynamicLineBuffer.capacity() < floatCapacity) {
            dynamicLineBuffer = allocateDirectFloatBuffer(maxOf(floatCapacity, dynamicLineBuffer.capacity() * 2))
        }
        dynamicLineBuffer.clear()
        return dynamicLineBuffer
    }

    private fun allocateDirectFloatBuffer(floatCount: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floatCount.coerceAtLeast(16) * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
}
