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
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkinPreset
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos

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
    val onFpsSample: ((Int) -> Unit)? = null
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
        private const val SHADOW_MAP_SIZE = 1024
    }

    @Volatile
    var config: RenderConfig = RenderConfig()

    private var skyProgram = 0
    private var shadowProgram = 0
    private var meshProgram = 0
    private var lineProgram = 0
    private var viewportW = 1
    private var viewportH = 1
    private var frameCounter = 0L

    // Shadow Map FBO
    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var shadowFboReady = false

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

    // Cached uniform locations for shadowProgram
    private var uShadowModel = -1
    private var uShadowLightSpace = -1
    private var uShadowUseSkinning = -1
    private var uShadowBoneMatrices = -1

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
    private var uHasShadowMap = -1
    private var uShadowMap = -1
    private var uShadowLightDir = -1
    private var uShadingMode = -1
    private var uIsSelected = -1
    private var uUseVertexColors = -1
    private var uGhostColor = -1
    private var uGhostAlpha = -1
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

    // Persistent GPU VAO/VBO & LRU texture caches (bounded for 512x512 procedural maps)
    private val gpuMeshCache = HashMap<String, GpuMeshHandle>()
    private val textureCache = LinkedHashMap<String, Int>(24, 0.75f, true)
    private var gridVao = 0
    private var gridVbo = 0
    private var gridVertexCount = 0

    // Reusable dynamic buffer & scratch arrays to prevent GC churn during 60fps playback
    private var dynamicLineVbo = 0
    private var dynamicLineBuffer: FloatBuffer = allocateDirectFloatBuffer(4096)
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
        shadowProgram = ShaderLibrary.compileProgram(ShaderLibrary.SHADOW_VERTEX_SHADER, ShaderLibrary.SHADOW_FRAGMENT_SHADER)
        meshProgram = ShaderLibrary.compileProgram(ShaderLibrary.MESH_VERTEX_SHADER, ShaderLibrary.MESH_FRAGMENT_SHADER)
        lineProgram = ShaderLibrary.compileProgram(ShaderLibrary.LINE_VERTEX_SHADER, ShaderLibrary.LINE_FRAGMENT_SHADER)

        // Cache sky uniforms
        uSkyZenith = GLES30.glGetUniformLocation(skyProgram, "uZenithColor")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProgram, "uHorizonColor")
        uSkyGround = GLES30.glGetUniformLocation(skyProgram, "uGroundColor")
        uSkySun = GLES30.glGetUniformLocation(skyProgram, "uSunColor")
        uSkyShift = GLES30.glGetUniformLocation(skyProgram, "uHorizonShift")

        // Cache shadow pass uniforms
        uShadowModel = GLES30.glGetUniformLocation(shadowProgram, "uModel")
        uShadowLightSpace = GLES30.glGetUniformLocation(shadowProgram, "uLightSpaceMatrix")
        uShadowUseSkinning = GLES30.glGetUniformLocation(shadowProgram, "uUseSkinning")
        uShadowBoneMatrices = GLES30.glGetUniformLocation(shadowProgram, "uBoneMatrices")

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
        uHasShadowMap = GLES30.glGetUniformLocation(meshProgram, "uHasShadowMap")
        uShadowMap = GLES30.glGetUniformLocation(meshProgram, "uShadowMap")
        uShadowLightDir = GLES30.glGetUniformLocation(meshProgram, "uShadowLightDir")
        uShadingMode = GLES30.glGetUniformLocation(meshProgram, "uShadingMode")
        uIsSelected = GLES30.glGetUniformLocation(meshProgram, "uIsSelected")
        uUseVertexColors = GLES30.glGetUniformLocation(meshProgram, "uUseVertexColors")
        uGhostColor = GLES30.glGetUniformLocation(meshProgram, "uGhostColor")
        uGhostAlpha = GLES30.glGetUniformLocation(meshProgram, "uGhostAlpha")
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

        initStaticGridVao()
        initShadowMapFbo()

        val dynBuf = IntArray(1)
        GLES30.glGenBuffers(1, dynBuf, 0)
        dynamicLineVbo = dynBuf[0]

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        initialized = true
    }

    private fun initShadowMapFbo() {
        shadowFboReady = false
        val fboArr = IntArray(1)
        val texArr = IntArray(1)
        GLES30.glGenFramebuffers(1, fboArr, 0)
        GLES30.glGenTextures(1, texArr, 0)
        shadowFbo = fboArr[0]
        shadowDepthTex = texArr[0]
        if (shadowFbo == 0 || shadowDepthTex == 0) return

        fun tryAttach(internalFormat: Int, type: Int): Boolean {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, internalFormat,
                SHADOW_MAP_SIZE, SHADOW_MAP_SIZE, 0,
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

        shadowFboReady = tryAttach(GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_UNSIGNED_INT) ||
            tryAttach(GLES30.GL_DEPTH_COMPONENT16, GLES30.GL_UNSIGNED_SHORT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (!shadowFboReady) {
            if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
            if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
            shadowFbo = 0
            shadowDepthTex = 0
        }
    }

    fun releaseGl() {
        if (!initialized) return
        gpuMeshCache.values.forEach { it.release() }
        gpuMeshCache.clear()
        if (gridVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(gridVbo), 0)
        if (gridVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(gridVao), 0)
        if (dynamicLineVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(dynamicLineVbo), 0)
        if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
        if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
        if (skyProgram != 0) GLES30.glDeleteProgram(skyProgram)
        if (shadowProgram != 0) GLES30.glDeleteProgram(shadowProgram)
        if (meshProgram != 0) GLES30.glDeleteProgram(meshProgram)
        if (lineProgram != 0) GLES30.glDeleteProgram(lineProgram)
        if (textureCache.isNotEmpty()) {
            val ids = textureCache.values.toIntArray()
            GLES30.glDeleteTextures(ids.size, ids, 0)
            textureCache.clear()
        }
        gridVao = 0
        gridVbo = 0
        dynamicLineVbo = 0
        shadowFbo = 0
        shadowDepthTex = 0
        shadowFboReady = false
        skyProgram = 0
        shadowProgram = 0
        meshProgram = 0
        lineProgram = 0
        initialized = false
    }

    override fun onSurfaceCreated(gl: GL10?, eglConfig: EGLConfig?) {
        gpuMeshCache.clear()
        textureCache.clear()
        gridVao = 0
        gridVbo = 0
        dynamicLineVbo = 0
        shadowFbo = 0
        shadowDepthTex = 0
        shadowFboReady = false
        skyProgram = 0
        shadowProgram = 0
        meshProgram = 0
        lineProgram = 0
        fpsWindowStartNs = 0L
        fpsFrameAcc = 0
        initialized = false
        initGl()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val cfg = config
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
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

        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val aspect = safeW.toFloat() / safeH.toFloat()
        val camPos = computeCameraMatricesInto(cfg.scene, evaluated, aspect, forExport, tempViewMat, tempProjMat)
        lastCameraPos = camPos
        System.arraycopy(tempViewMat, 0, lastViewMatrix, 0, 16)
        System.arraycopy(tempProjMat, 0, lastProjMatrix, 0, 16)
        Matrix.multiplyMM(tempViewProj, 0, tempProjMat, 0, tempViewMat, 0)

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

            // Compute actual light emission direction from transform.rotation (local forward -Z in world space)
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

        val effectiveShadowDir = (shadowDirToLight ?: Vec3(0.45f, 0.82f, 0.58f)).let { d ->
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
            if (node.material.opacity < 0.995f) {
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

        // Pass 0: Render Directional Shadow Map FBO for grounded soft shadows
        val useShadows = shadowFboReady && shadingInt != 2 && opaqueDraws.isNotEmpty()
        if (useShadows) {
            renderShadowPass(effectiveShadowDir)
        } else {
            Matrix.setIdentityM(shadowLightSpace, 0)
        }

        // Pass 1: Restore main framebuffer & viewport
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, safeW, safeH)
        GLES30.glClearColor(0.055f, 0.063f, 0.086f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 0. Live 3D Sky Dome Gradient Backdrop
        drawSkyBackdrop(cfg.scene.backdropPreset, cfg.scene.viewportCamera.pitchDeg)

        // 1. Floor Grid & World XYZ Axes (static GPU VAO, zero allocation)
        if (cfg.showGrid && !forExport && gridVao != 0) {
            GLES30.glUseProgram(lineProgram)
            GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, tempViewProj, 0)
            GLES30.glUniform1f(uLinePointSize, 1.5f)
            GLES30.glLineWidth(1.5f)
            GLES30.glBindVertexArray(gridVao)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, gridVertexCount)
            GLES30.glBindVertexArray(0)
        }

        // 2. Bind shared PBR lighting & shadow uniforms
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

        if (useShadows) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uHasShadowMap, 1)
        } else {
            GLES30.glUniform1i(uHasShadowMap, 0)
        }
        GLES30.glUniform1f(uGhostAlpha, 0f)

        // 3a. Draw Opaque Meshes first with depth writes enabled
        GLES30.glDepthMask(true)
        for (entry in opaqueDraws) {
            val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
            if (shadingInt != 2) {
                val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                GLES30.glUniform1i(uShadingMode, nodeShading)
                drawMeshSolidCached(
                    cacheKey = entry.node.id,
                    mesh = entry.mesh,
                    worldMatrix = entry.state.worldMatrix,
                    material = entry.node.material,
                    skeleton = entry.node.skeleton,
                    bonePose = entry.state.boneRotations,
                    isSelected = isSelected,
                    ghostAlpha = 0f,
                    ghostR = 0f,
                    ghostG = 0f,
                    ghostB = 0f
                )
            }
            if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                drawMeshWireframeOverlay(
                    mesh = entry.mesh,
                    worldMatrix = entry.state.worldMatrix,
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

        // 3b. Draw Transparent Meshes sorted back-to-front with depth writes disabled
        if (transparentDraws.isNotEmpty()) {
            GLES30.glDepthMask(false)
            for (entry in transparentDraws) {
                val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
                if (shadingInt != 2) {
                    val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                    GLES30.glUniform1i(uShadingMode, nodeShading)
                    drawMeshSolidCached(
                        cacheKey = entry.node.id,
                        mesh = entry.mesh,
                        worldMatrix = entry.state.worldMatrix,
                        material = entry.node.material,
                        skeleton = entry.node.skeleton,
                        bonePose = entry.state.boneRotations,
                        isSelected = isSelected,
                        ghostAlpha = 0f,
                        ghostR = 0f,
                        ghostG = 0f,
                        ghostB = 0f
                    )
                }
                if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                    drawMeshWireframeOverlay(
                        mesh = entry.mesh,
                        worldMatrix = entry.state.worldMatrix,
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

        // 3c. Pro Onion Skinning Ghost Pass (-6f Cyan, +6f Amber) for rigged characters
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

            // 5. Skeleton Armatures + 3D IK Handles
            if (cfg.showSkeleton || cfg.editorMode == EditorMode.POSE) {
                GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                for (node in cfg.scene.nodes) {
                    val skel = node.skeleton ?: continue
                    val state = evaluated.nodeStates[node.id] ?: continue
                    if (!state.visible) continue
                    val highlightAll = node.id == cfg.selectedNodeId
                    drawSkeletonOverlay(skel, state.worldMatrix, state.boneRotations, cfg.selectedBoneId, highlightAll, tempViewProj)
                    if (cfg.ikEnabled && (highlightAll || cfg.editorMode == EditorMode.POSE)) {
                        drawIkHandlesOverlay(
                            skeleton = skel,
                            worldMatrix = state.worldMatrix,
                            bonePose = state.boneRotations,
                            selectedLimb = if (highlightAll) cfg.selectedIkLimb else null,
                            viewProj = tempViewProj
                        )
                    }
                }
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            }

            // 6. 3D Transform Gizmo on selected object
            if (cfg.showGizmo && cfg.selectedNodeId != null && cfg.editorMode == EditorMode.OBJECT) {
                val selState = evaluated.nodeStates[cfg.selectedNodeId]
                if (selState != null && selState.visible) {
                    GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                    drawTransformGizmo(selState.transform.position, cfg.transformAxis, tempViewProj)
                    GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                }
            }
        }
    }

    private fun resolveNodeShadingMode(globalShading: Int, mat: MaterialData): Int {
        if (globalShading == 0 || globalShading == 2 || globalShading == 3) return globalShading
        return if (mat.shaderStyle.equals("TOON", ignoreCase = true)) 3 else 1
    }

    private fun renderShadowPass(dirToLight: Vec3) {
        val lightEye = dirToLight * 12f
        val up = if (abs(dirToLight.y) > 0.95f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        Matrix.setLookAtM(
            shadowLightView, 0,
            lightEye.x, lightEye.y, lightEye.z,
            0f, 0.7f, 0f,
            up.x, up.y, up.z
        )
        Matrix.orthoM(shadowLightProj, 0, -7.5f, 7.5f, -7.5f, 7.5f, 1.0f, 32f)
        Matrix.multiplyMM(shadowLightSpace, 0, shadowLightProj, 0, shadowLightView, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, SHADOW_MAP_SIZE, SHADOW_MAP_SIZE)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.8f, 3.0f)

        GLES30.glUseProgram(shadowProgram)
        GLES30.glUniformMatrix4fv(uShadowLightSpace, 1, false, shadowLightSpace, 0)

        for (entry in opaqueDraws) {
            if (entry.node.material.opacity < 0.35f) continue
            GLES30.glUniformMatrix4fv(uShadowModel, 1, false, entry.state.worldMatrix, 0)
            val skel = entry.node.skeleton
            val useSkinning = skel != null && skel.bones.isNotEmpty()
            GLES30.glUniform1i(uShadowUseSkinning, if (useSkinning) 1 else 0)
            if (useSkinning) {
                val palette = skel.computeSkinningPalette(entry.state.boneRotations)
                GLES30.glUniformMatrix4fv(uShadowBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
            }
            val gpuMesh = getOrUploadGpuMesh(entry.node.id, entry.mesh)
            GLES30.glBindVertexArray(gpuMesh.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)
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

    private fun drawSkyBackdrop(preset: BackdropPreset, cameraPitchDeg: Float) {
        if (skyProgram == 0) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProgram)
        setColorUniform(uSkyZenith, preset.zenithHex)
        setColorUniform(uSkyHorizon, preset.horizonHex)
        setColorUniform(uSkyGround, preset.groundHex)
        setColorUniform(uSkySun, preset.sunColorHex)
        val pitchShift = (cameraPitchDeg / 180f).coerceIn(-0.35f, 0.35f)
        GLES30.glUniform1f(uSkyShift, pitchShift)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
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
                    isSelected = false,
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
                isSelected = false,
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

    /**
     * Picks an interactive 3D IK handle (diamond) if touch lands within generous touch radius.
     */
    fun pickIkHandleAtScreenPoint(touchX: Float, touchY: Float): Pair<String, IkLimb>? {
        val cfg = config
        if (!cfg.ikEnabled) return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)

        val candidates = cfg.scene.nodes.filter { it.skeleton != null }
        val ordered = if (cfg.selectedNodeId != null) {
            candidates.sortedByDescending { it.id == cfg.selectedNodeId }
        } else candidates

        var bestHit: Pair<String, IkLimb>? = null
        var bestDist = Float.POSITIVE_INFINITY
        for (node in ordered) {
            val skel = node.skeleton ?: continue
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            val handles = IkSolver.computeIkHandleWorldPositions(skel, state.worldMatrix, state.boneRotations)
            for ((limb, worldPos) in handles) {
                val hit = Math3D.raySphereHitDistance(ray, worldPos, 0.26f)
                if (hit != null && hit < bestDist) {
                    bestDist = hit
                    bestHit = node.id to limb
                }
            }
        }
        return bestHit
    }

    fun getIkHandleWorldPos(nodeId: String, limb: IkLimb): Vec3? {
        val cfg = config
        val node = cfg.scene.nodes.firstOrNull { it.id == nodeId } ?: return null
        val skel = node.skeleton ?: return null
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val state = evaluated.nodeStates[nodeId] ?: return null
        return IkSolver.computeIkHandleWorldPositions(skel, state.worldMatrix, state.boneRotations)[limb]
    }

    /**
     * Maps a 2D screen drag offset onto the camera-facing 3D plane passing through [anchorWorld],
     * giving natural 1:1 finger-to-limb IK manipulation from any orbit angle.
     */
    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 {
        val camPos = lastCameraPos
        val distToAnchor = (anchorWorld - camPos).length().coerceIn(0.8f, 30f)
        val right = Vec3(lastViewMatrix[0], lastViewMatrix[4], lastViewMatrix[8]).normalized()
        val up = Vec3(lastViewMatrix[1], lastViewMatrix[5], lastViewMatrix[9]).normalized()
        val scale = (distToAnchor * 0.85f) / viewportH.coerceAtLeast(1).toFloat()
        return anchorWorld + right * (deltaX * scale) + up * (-deltaY * scale)
    }

    /**
     * Unprojects a screen touch (x, y) into a 3D world ray and picks the nearest visible object or bone.
     */
    fun pickAtScreenPoint(touchX: Float, touchY: Float): Pair<String?, String?> {
        val cfg = config
        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
        val ray = Math3D.unprojectRay(touchX, touchY, viewportW, viewportH, lastViewMatrix, lastProjMatrix)

        if (cfg.editorMode == EditorMode.POSE && cfg.selectedNodeId != null) {
            val node = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
            val skel = node?.skeleton
            val state = node?.let { evaluated.nodeStates[it.id] }
            if (skel != null && state != null) {
                val joints = skel.computeWorldJointPositions(state.boneRotations)
                var bestBone: String? = null
                var bestDist = Float.POSITIVE_INFINITY
                for (bone in skel.bones) {
                    val (lh, lt) = joints[bone.id] ?: continue
                    val wh = Math3D.transformPoint(state.worldMatrix, lh)
                    val wt = Math3D.transformPoint(state.worldMatrix, lt)
                    val mid = (wh + wt) * 0.5f
                    val hit = Math3D.raySphereHitDistance(ray, mid, (bone.length * 0.55f).coerceAtLeast(0.22f))
                    if (hit != null && hit < bestDist) {
                        bestDist = hit
                        bestBone = bone.id
                    }
                }
                if (bestBone != null) return node.id to bestBone
            }
        }

        var bestNodeId: String? = null
        var bestDist = Float.POSITIVE_INFINITY
        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            if (node.categoryTag == com.example.engine.model.Environment3DFactory.ENV_NODE_TAG) continue
            val localBounds = node.mesh?.computeLocalBounds() ?: Aabb3D(Vec3(-0.35f, -0.35f, -0.35f), Vec3(0.35f, 0.35f, 0.35f))
            val worldMin = Math3D.transformPoint(state.worldMatrix, localBounds.min)
            val worldMax = Math3D.transformPoint(state.worldMatrix, localBounds.max)
            val aabb = Aabb3D(
                Vec3(minOf(worldMin.x, worldMax.x) - 0.12f, minOf(worldMin.y, worldMax.y) - 0.12f, minOf(worldMin.z, worldMax.z) - 0.12f),
                Vec3(maxOf(worldMin.x, worldMax.x) + 0.12f, maxOf(worldMin.y, worldMax.y) + 0.12f, maxOf(worldMin.z, worldMax.z) + 0.12f)
            )
            val hit = Math3D.rayAabbHitDistance(ray, aabb)
            if (hit != null && hit < bestDist) {
                bestDist = hit
                bestNodeId = node.id
            }
        }
        return bestNodeId to null
    }

    /**
     * Computes view and projection matrices.
     * For an active Scene Camera (CAMERA_VIEW or export), uses the camera's own world position and
     * rotation (looking along local -Z with local +Y up) rather than forcing it to stare at orbit cam.target.
     */
    private fun computeCameraMatricesInto(
        scene: SceneDocument,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewMat: FloatArray,
        projMat: FloatArray
    ): Vec3 {
        val cam = scene.viewportCamera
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

        val (yaw, pitch) = when (cam.preset) {
            CameraPreset.FRONT -> 0f to 0f
            CameraPreset.BACK -> 180f to 0f
            CameraPreset.LEFT -> -90f to 0f
            CameraPreset.RIGHT -> 90f to 0f
            CameraPreset.TOP -> 0f to 85f
            CameraPreset.BOTTOM -> 0f to -85f
            CameraPreset.FREE, CameraPreset.CAMERA_VIEW -> cam.yawDeg to cam.pitchDeg
        }
        val eye = Math3D.orbitCameraPosition(cam.target, yaw, pitch, cam.distance.coerceIn(1.2f, 40f))
        Matrix.setLookAtM(viewMat, 0, eye.x, eye.y, eye.z, cam.target.x, cam.target.y, cam.target.z, 0f, 1f, 0f)

        if (cam.orthographic) {
            val halfH = cam.distance * 0.42f
            val halfW = halfH * aspect
            Matrix.orthoM(projMat, 0, -halfW, halfW, -halfH, halfH, 0.05f, 150f)
        } else {
            Matrix.perspectiveM(projMat, 0, 45f, aspect, 0.1f, 150f)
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
        val vbos = IntArray(7)
        GLES30.glGenBuffers(7, vbos, 0)

        GLES30.glBindVertexArray(vao)

        fun uploadFloatAttr(vbo: Int, loc: Int, comps: Int, data: FloatArray) {
            val buf = allocateDirectFloatBuffer(data.size).apply { put(data); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, comps, GLES30.GL_FLOAT, false, 0, 0)
        }

        uploadFloatAttr(vbos[0], 0, 3, mesh.vertices)
        uploadFloatAttr(vbos[1], 1, 3, mesh.normals)
        uploadFloatAttr(vbos[2], 2, 2, mesh.uvs)
        val jIdxFloats = FloatArray(mesh.jointIndices.size) { mesh.jointIndices[it].toFloat() }
        uploadFloatAttr(vbos[3], 3, 4, jIdxFloats)
        uploadFloatAttr(vbos[4], 4, 4, mesh.jointWeights)
        val cArr = if (mesh.colors.size == mesh.vertices.size) mesh.colors else FloatArray(mesh.vertices.size) { 1f }
        uploadFloatAttr(vbos[5], 5, 3, cArr)

        val iBuf = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(mesh.indices)
            position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbos[6])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, iBuf, GLES30.GL_STATIC_DRAW)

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
        isSelected: Boolean,
        ghostAlpha: Float,
        ghostR: Float,
        ghostG: Float,
        ghostB: Float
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
        GLES30.glUniform1f(uRoughness, material.roughness)
        GLES30.glUniform1f(uMetallic, material.metallic)
        GLES30.glUniform1f(uOpacity, material.opacity)
        GLES30.glUniform1f(uSubsurface, material.subsurface)
        GLES30.glUniform3f(
            uEmissionColor,
            ((emHex shr 16) and 0xFF) / 255f,
            ((emHex shr 8) and 0xFF) / 255f,
            (emHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(uEmissionStrength, material.emissionStrength)
        GLES30.glUniform1f(uUvScale, material.uvScale)
        GLES30.glUniform1f(uNormalStrength, material.normalStrength)
        GLES30.glUniform1i(uIsSelected, if (isSelected) 1 else 0)
        GLES30.glUniform1i(uUseVertexColors, if (mesh.useVertexColors) 1 else 0)
        GLES30.glUniform3f(uGhostColor, ghostR, ghostG, ghostB)
        GLES30.glUniform1f(uGhostAlpha, ghostAlpha)

        if (ghostAlpha <= 0.001f) {
            // Texture unit 0: Albedo / Skin Preset
            val texId = getOrLoadMaterialTexture(material)
            if (texId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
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
        } else {
            GLES30.glUniform1i(uHasTexture, 0)
            GLES30.glUniform1i(uHasMetallicMap, 0)
            GLES30.glUniform1i(uHasRoughnessMap, 0)
            GLES30.glUniform1i(uHasNormalMap, 0)
        }

        val useSkinning = skeleton != null && skeleton.bones.isNotEmpty()
        GLES30.glUniform1i(uUseSkinning, if (useSkinning) 1 else 0)
        if (useSkinning) {
            val palette = skeleton.computeSkinningPalette(bonePose)
            GLES30.glUniformMatrix4fv(uBoneMatrices, SkeletonData.MAX_BONES, false, palette, 0)
        }

        val gpuMesh = getOrUploadGpuMesh(cacheKey, mesh)
        GLES30.glBindVertexArray(gpuMesh.vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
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
        val skinPalette = if (skeleton != null && skeleton.bones.isNotEmpty()) {
            skeleton.computeSkinningPalette(bonePose)
        } else null

        val matSlice = FloatArray(16)
        val worldVerts = Array(mesh.vertexCount) { i ->
            val restPos = Vec3(mesh.vertices[i * 3], mesh.vertices[i * 3 + 1], mesh.vertices[i * 3 + 2])
            val p = if (skinPalette != null) {
                var sx = 0f; var sy = 0f; var sz = 0f; var wSum = 0f
                val jBase = i * 4
                for (k in 0 until 4) {
                    val w = mesh.jointWeights[jBase + k]
                    if (w > 0.0001f) {
                        val bIdx = mesh.jointIndices[jBase + k].coerceIn(0, SkeletonData.MAX_BONES - 1)
                        System.arraycopy(skinPalette, bIdx * 16, matSlice, 0, 16)
                        val tp = Math3D.transformPoint(matSlice, restPos)
                        sx += tp.x * w; sy += tp.y * w; sz += tp.z * w
                        wSum += w
                    }
                }
                if (wSum > 0.0001f) Vec3(sx / wSum, sy / wSum, sz / wSum) else restPos
            } else restPos
            Math3D.transformPoint(worldMatrix, p)
        }

        val maxTris = mesh.triangleCount.coerceAtMost(2400)
        val floatCount = maxTris * 6 * 7
        val buf = ensureDynamicBuffer(floatCount)
        for (t in 0 until maxTris) {
            val i0 = mesh.indices[t * 3]; val i1 = mesh.indices[t * 3 + 1]; val i2 = mesh.indices[t * 3 + 2]
            val highlightFace = isEditMode && editSubMode == EditSubMode.FACE && t == (selectedElementIndex % maxTris.coerceAtLeast(1))
            val r = if (highlightFace) 0.13f else 0.39f
            val g = if (highlightFace) 0.83f else 0.40f
            val b = if (highlightFace) 0.93f else 0.95f
            val a = if (highlightFace) 1.0f else 0.65f
            putSeg(buf, worldVerts[i0], worldVerts[i1], r, g, b, a)
            putSeg(buf, worldVerts[i1], worldVerts[i2], r, g, b, a)
            putSeg(buf, worldVerts[i2], worldVerts[i0], r, g, b, a)
        }
        buf.position(0)
        drawDynamicLines(buf, maxTris * 6, viewProj, GLES30.GL_LINES, 1.5f)

        if (isEditMode) {
            val vc = worldVerts.size.coerceAtMost(1500)
            val ptBuf = ensureDynamicBuffer(vc * 7)
            val selV = selectedElementIndex % vc.coerceAtLeast(1)
            for (i in 0 until vc) {
                val p = worldVerts[i]
                val isSel = editSubMode == EditSubMode.VERTEX && i == selV
                ptBuf.put(p.x).put(p.y).put(p.z)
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
                    val g = if (sel) 0.83f else 0.62f
                    val b = if (sel) 0.93f else 0.04f
                    val s = 0.24f
                    putSeg(buf, p + Vec3(-s, 0f, 0f), p + Vec3(s, 0f, 0f), r, g, b, 1f)
                    putSeg(buf, p + Vec3(0f, -s, 0f), p + Vec3(0f, s, 0f), r, g, b, 1f)
                    putSeg(buf, p + Vec3(0f, 0f, -s), p + Vec3(0f, 0f, s), r, g, b, 1f)
                    putSeg(buf, p, Vec3(p.x, 0f, p.z), r * 0.45f, g * 0.45f, b * 0.45f, 1f)
                    written += 8
                    // Show aim direction ray for Directional & Spot lights
                    if (node.light?.lightType == LightType.DIRECTIONAL || node.light?.lightType == LightType.SPOT) {
                        val aimDir = extractForwardFromMatrix(wm)
                        putSeg(buf, p, p + aimDir * 1.4f, r, g, b, 1f)
                        written += 2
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

    private fun drawTransformGizmo(origin: Vec3, activeAxis: TransformAxis, viewProj: FloatArray) {
        val len = 0.95f
        val buf = ensureDynamicBuffer(6 * 7)
        fun axis(dir: Vec3, r: Float, g: Float, b: Float, bright: Boolean) {
            val boost = if (bright) 1.0f else 0.45f
            putSeg(buf, origin, origin + dir * len, r * boost, g * boost, b * boost, 1f)
        }
        axis(Vec3(1f, 0f, 0f), 0.94f, 0.27f, 0.27f, activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.X)
        axis(Vec3(0f, 1f, 0f), 0.13f, 0.77f, 0.37f, activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Y)
        axis(Vec3(0f, 0f, 1f), 0.23f, 0.51f, 0.96f, activeAxis == TransformAxis.ALL || activeAxis == TransformAxis.Z)
        buf.position(0)
        drawDynamicLines(buf, 6, viewProj, GLES30.GL_LINES, 4.0f)
    }

    private fun drawDynamicLines(
        interleavedBuffer: FloatBuffer,
        vertexCount: Int,
        viewProj: FloatArray,
        mode: Int,
        widthOrPointSize: Float
    ) {
        if (vertexCount <= 0) return
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, viewProj, 0)
        GLES30.glUniform1f(uLinePointSize, widthOrPointSize)
        if (mode == GLES30.GL_LINES) GLES30.glLineWidth(widthOrPointSize)

        val stride = 7 * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynamicLineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexCount * stride, interleavedBuffer, GLES30.GL_STREAM_DRAW)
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
        val list = ArrayList<Float>()
        val half = 8
        fun addLine(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, r: Float, g: Float, b: Float, a: Float) {
            list.add(x1); list.add(y1); list.add(z1); list.add(r); list.add(g); list.add(b); list.add(a)
            list.add(x2); list.add(y2); list.add(z2); list.add(r); list.add(g); list.add(b); list.add(a)
        }
        for (i in -half..half) {
            if (i == 0) continue
            val alpha = if (abs(i) % 4 == 0) 0.42f else 0.18f
            addLine(i.toFloat(), 0f, -half.toFloat(), i.toFloat(), 0f, half.toFloat(), 0.25f, 0.30f, 0.42f, alpha)
            addLine(-half.toFloat(), 0f, i.toFloat(), half.toFloat(), 0f, i.toFloat(), 0.25f, 0.30f, 0.42f, alpha)
        }
        addLine(-half.toFloat(), 0.002f, 0f, half.toFloat(), 0.002f, 0f, 0.90f, 0.27f, 0.27f, 0.85f)
        addLine(0f, 0.002f, -half.toFloat(), 0f, 0.002f, half.toFloat(), 0.23f, 0.51f, 0.96f, 0.85f)
        addLine(0f, 0f, 0f, 0f, 1.5f, 0f, 0.13f, 0.77f, 0.37f, 0.55f)

        gridVertexCount = list.size / 7
        val arr = list.toFloatArray()
        val buf = allocateDirectFloatBuffer(arr.size).apply { put(arr); position(0) }

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        gridVao = vaoArr[0]
        gridVbo = vboArr[0]

        val stride = 7 * 4
        GLES30.glBindVertexArray(gridVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, arr.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 3 * 4)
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
            var sampleSize = 1
            while (maxDim > 0 && (maxDim / sampleSize) > 1024) {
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
