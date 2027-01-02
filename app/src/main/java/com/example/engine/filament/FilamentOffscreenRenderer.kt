package com.example.engine.filament

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.CameraPreset
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Transform3D
import com.example.engine.model.VaultPbrParams
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.PixelBufferDescriptor
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.AgxToneMapper
import com.google.android.filament.ToneMapper
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Isolated headless Google Filament 1.82.0 offscreen rendering session.
 *
 * Crash-proof design per `google/filament#10698`:
 * - NEVER creates a Filament [SwapChain] directly on a `MediaCodec` encoder `Surface`.
 * - Uses a headless readable SwapChain (`SwapChainFlags.CONFIG_READABLE`) + a single reused
 *   direct [ByteBuffer] + `renderer.readPixels(...)` between `beginFrame()` and `endFrame()`,
 *   followed by `engine.flushAndWait()`.
 * - Produces right-side-up `ARGB_8888` [Bitmap] frames matching the live Filament viewport 1:1
 *   (AgX Tone Mapping, HDRI IBL, Soft PCF/PCSS Shadows, Contact Shadows, Atmospheric Fog,
 *   and PBR / Skin SSS / Cloth Sheen / Glass / Toon shaders).
 */
class FilamentOffscreenSession(
    private val context: Context?,
    requestedWidth: Int,
    requestedHeight: Int,
    private val qualityPreset: FilamentQualityPreset = FilamentQualityPreset.PERFORMANCE,
    private val hdriPreset: FilamentHdriPreset = FilamentHdriPreset.STUDIO_SOFTBOX,
    private val transparentBackground: Boolean = false
) : Closeable {

    val width: Int
    val height: Int

    init {
        val (safeW, safeH) = FilamentOffscreenRenderer.resolveOffscreenDimensions(
            requestedW = requestedWidth,
            requestedH = requestedHeight,
            maxDim = FilamentOffscreenRenderer.MAX_OFFSCREEN_DIM
        )
        width = safeW
        height = safeH
    }

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var colorGrading: ColorGrading? = null
    private var envManager: FilamentEnvironmentManager? = null
    private var materialLibrary: FilamentMaterialLibrary? = null
    private var sceneSync: FilamentSceneSync? = null
    private var particleRenderer: FilamentParticleRenderer? = null
    private var facialRenderer: FilamentFacialOverlayRenderer? = null
    private var videoFrameProvider: FilamentVideoFrameProvider? = null
    private val picker = SceneViewportPicker()

    private var pixelBuffer: ByteBuffer? = null
    private var rgbaBytes: ByteArray? = null
    private var argbPixels: IntArray? = null
    private var lastFogSignature: Int = 0
    private var lastColorGradingSignature: Int = 0
    private var lastPostFxSignature: Int = 0
    private var frameCounter: Long = 1L

    @Volatile
    var activeBackend: FilamentBackendChoice = FilamentBackendChoice.OPENGL
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set

    @Volatile
    private var isClosed: Boolean = false

    fun initialize(): Boolean {
        if (isInitialized) return true
        if (isClosed || !FilamentEngineController.hasFilamentNative) return false

        val preferred = FilamentEngineController.selectSafeStartupBackend()

        val createdEngine = createEngineWithFallback(preferred) ?: return false
        engine = createdEngine

        return try {
            val r = createdEngine.createRenderer()
            val s = createdEngine.createScene()
            val v = createdEngine.createView()
            val camEnt = EntityManager.get().create()
            val cam = createdEngine.createCamera(camEnt)
            try { cam.setExposure(16.0f, 1.0f / 125.0f, 100.0f) } catch (_: Throwable) {}

            var scFlags = SwapChainFlags.CONFIG_READABLE
            if (transparentBackground) {
                scFlags = scFlags or SwapChainFlags.CONFIG_TRANSPARENT
            }
            val sc = createdEngine.createSwapChain(width, height, scFlags)

            v.scene = s
            v.camera = cam
            v.viewport = Viewport(0, 0, width, height)
            v.isShadowingEnabled = true
            v.isPostProcessingEnabled = true
            v.blendMode = if (transparentBackground) View.BlendMode.TRANSLUCENT else View.BlendMode.OPAQUE
            v.setVisibleLayers(0xFF, FilamentEngineController.LAYER_SCENE)

            applyOffscreenQuality(createdEngine, v, qualityPreset)

            val env = FilamentEnvironmentManager()
            env.ensureEnvironment(createdEngine, s, hdriPreset)

            val matLib = FilamentMaterialLibrary(context?.applicationContext)
            matLib.warmUpCachedOnlySync(createdEngine, activeBackend)

            val sync = FilamentSceneSync()
            sync.bindEngineForSkinning(createdEngine)

            val byteCount = width * height * 4
            pixelBuffer = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
            rgbaBytes = ByteArray(byteCount)
            argbPixels = IntArray(width * height)

            renderer = r
            scene = s
            view = v
            camera = cam
            cameraEntity = camEnt
            swapChain = sc
            envManager = env
            materialLibrary = matLib
            sceneSync = sync
            particleRenderer = FilamentParticleRenderer()
            facialRenderer = FilamentFacialOverlayRenderer()
            videoFrameProvider = FilamentVideoFrameProvider(context?.applicationContext)
            isInitialized = true
            Log.i(TAG, "FilamentOffscreenSession ready ${width}x$height backend=${activeBackend.label} preset=${qualityPreset.name}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "FilamentOffscreenSession init failed: ${t.message}", t)
            close()
            false
        }
    }

    private fun createEngineWithFallback(preferred: FilamentBackendChoice): Engine? {
        val candidates = if (preferred == FilamentBackendChoice.VULKAN) {
            listOf(FilamentBackendChoice.VULKAN, FilamentBackendChoice.OPENGL)
        } else {
            listOf(FilamentBackendChoice.OPENGL)
        }
        for (candidate in candidates) {
            val enumBackend = when (candidate) {
                FilamentBackendChoice.VULKAN -> Engine.Backend.VULKAN
                FilamentBackendChoice.OPENGL -> Engine.Backend.OPENGL
            }
            try {
                val created = Engine.Builder().backend(enumBackend).build()
                activeBackend = candidate
                return created
            } catch (t: Throwable) {
                Log.w(TAG, "Offscreen backend ${candidate.label} unavailable: ${t.message}")
            }
        }
        return null
    }

    private fun applyOffscreenQuality(eng: Engine, v: View, preset: FilamentQualityPreset) {
        val cfg = FilamentEngineController.buildQualityConfig(preset, bokehDofOverride = false)
        try {
            val toneMapper = if (cfg.agxPunchyLook) {
                ToneMapper.Agx(AgxToneMapper.AgxLook.PUNCHY)
            } else {
                ToneMapper.Agx()
            }
            val cg = ColorGrading.Builder()
                .toneMapper(toneMapper)
                .exposure(cfg.exposureEv)
                .contrast(1.06f)
                .saturation(1.08f)
                .vibrance(1.05f)
                .luminanceScaling(true)
                .build(eng)
            v.colorGrading = cg
            colorGrading = cg
        } catch (t: Throwable) {
            Log.w(TAG, "Offscreen AgX ColorGrading warning: ${t.message}")
        }

        // Disable dynamic resolution for crisp exact-dimension offscreen exports & thumbnails
        v.dynamicResolutionOptions = View.DynamicResolutionOptions().apply {
            enabled = false
        }
        v.shadowType = cfg.shadowType
        v.softShadowOptions = View.SoftShadowOptions().apply {
            penumbraScale = cfg.softShadowPenumbraScale
            penumbraRatioScale = 1.0f
            maxPenumbraRatio = 4.0f
            maxSearchRadius = 0.03f
        }
        v.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply {
            enabled = cfg.ssaoEnabled
            quality = cfg.ssaoQuality
            intensity = cfg.ssaoIntensity
            radius = cfg.ssaoRadius
            bentNormals = preset == FilamentQualityPreset.CINEMA
            ssctEnabled = cfg.contactShadowsEnabled
            ssctIntensity = 1.0f
            ssctShadowDistance = 0.3f
            ssctContactDistanceMax = 1.0f
            ssctSampleCount = 4
            ssctRayCount = 1
        }
        v.bloomOptions = View.BloomOptions().apply {
            enabled = cfg.bloomEnabled
            strength = cfg.bloomStrength
            threshold = true
            highlight = 1.6f
            quality = if (preset == FilamentQualityPreset.CINEMA) View.QualityLevel.HIGH else View.QualityLevel.MEDIUM
        }
        v.screenSpaceReflectionsOptions = View.ScreenSpaceReflectionsOptions().apply {
            enabled = cfg.ssrEnabled
            thickness = 0.12f
            bias = 0.01f
            maxDistance = 4.5f
            stride = 2.0f
        }
        try {
            v.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
                enabled = preset == FilamentQualityPreset.BALANCED || preset == FilamentQualityPreset.CINEMA
                sampleCount = 4
            }
        } catch (_: Throwable) {}
        v.antiAliasing = cfg.antiAliasing
        v.dithering = cfg.dithering
        lastFogSignature = 0
        lastColorGradingSignature = 0
        lastPostFxSignature = 0
    }

    private fun applyFogAndGrading(skyConfig: SkyEnvironmentConfig) {
        val eng = engine ?: return
        val v = view ?: return

        val fog = FilamentEngineController.resolveHeightFogParams(skyConfig, qualityPreset, forExport = true)
        if (fog.signature != lastFogSignature) {
            lastFogSignature = fog.signature
            v.fogOptions = View.FogOptions().apply {
                enabled = fog.enabled
                distance = fog.distance
                cutOffDistance = fog.cutOffDistance
                maximumOpacity = fog.maximumOpacity
                density = fog.density
                height = fog.height
                heightFalloff = fog.heightFalloff
                color = fog.colorLinearRgb
                fogColorFromIbl = fog.fogColorFromIbl
            }
        }

        val grading = FilamentEngineController.computeColorGradingParams(skyConfig, qualityPreset)
        if (grading.gradingSignature != lastColorGradingSignature) {
            lastColorGradingSignature = grading.gradingSignature
            try {
                val oldCg = colorGrading
                val toneMapper = if (grading.usePunchyLook) {
                    ToneMapper.Agx(AgxToneMapper.AgxLook.PUNCHY)
                } else {
                    ToneMapper.Agx()
                }
                val newCg = ColorGrading.Builder()
                    .toneMapper(toneMapper)
                    .whiteBalance(grading.temperature, 0f)
                    .exposure(grading.exposureEv)
                    .contrast(grading.contrast)
                    .saturation(grading.saturation)
                    .vibrance(grading.vibrance)
                    .luminanceScaling(true)
                    .build(eng)
                v.colorGrading = newCg
                colorGrading = newCg
                if (oldCg != null) {
                    eng.destroyColorGrading(oldCg)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Offscreen dynamic ColorGrading warning: ${t.message}")
            }
        }
        if (grading.postFxSignature != lastPostFxSignature) {
            lastPostFxSignature = grading.postFxSignature
            try {
                v.bloomOptions = View.BloomOptions().apply {
                    enabled = grading.bloomEnabled
                    strength = grading.bloomStrength
                    threshold = true
                    highlight = 1.6f
                    quality = if (qualityPreset == FilamentQualityPreset.CINEMA) View.QualityLevel.HIGH else View.QualityLevel.MEDIUM
                }
            } catch (_: Throwable) {}
            try {
                v.vignetteOptions = View.VignetteOptions().apply {
                    enabled = grading.vignetteEnabled
                    midPoint = grading.vignetteMidPoint
                    roundness = 0.65f
                    feather = grading.vignetteFeather
                    color = floatArrayOf(0f, 0f, 0f, 1f)
                }
            } catch (_: Throwable) {}
        }
    }

    /**
     * Renders a single frame of [config] at timeline [frame] into a right-side-up `ARGB_8888` [Bitmap].
     * When [outBitmap] matches `(width, height, ARGB_8888)` and is mutable, it is reused in-place
     * (zero per-frame bitmap allocation during MP4 export!).
     */
    fun renderFrameToBitmap(
        config: RenderConfig,
        frame: Float,
        cameraOverride: ViewportCameraState? = null,
        outBitmap: Bitmap? = null
    ): Bitmap? {
        if (!isInitialized || isClosed) return null
        val eng = engine ?: return null
        val r = renderer ?: return null
        val scn = scene ?: return null
        val v = view ?: return null
        val cam = camera ?: return null
        val sc = swapChain ?: return null
        val matLib = materialLibrary ?: return null
        val sync = sceneSync ?: return null
        val pBuf = pixelBuffer ?: return null
        val raw = rgbaBytes ?: return null
        val argb = argbPixels ?: return null

        return try {
            envManager?.ensureEnvironment(eng, scn, hdriPreset, skyConfig = config.scene.skyConfig)
            applyFogAndGrading(config.scene.skyConfig)
            val evaluated = com.example.engine.animation.AnimationEvaluator.evaluate(config.scene, frame)
            sync.sync(
                engine = eng,
                scene = scn,
                camera = cam,
                materialLibrary = matLib,
                config = config,
                hdriPreset = hdriPreset,
                frame = frame,
                viewportW = width,
                viewportH = height,
                liveCameraOverride = cameraOverride,
                picker = picker,
                preEvaluated = evaluated,
                qualityPreset = qualityPreset,
                forExport = true,
                videoFrameProvider = videoFrameProvider
            )
            particleRenderer?.syncAndRender(
                engine = eng,
                scene = scn,
                materialLibrary = matLib,
                doc = config.scene,
                frame = frame,
                cameraPos = picker.lastCameraPos
            )
            facialRenderer?.syncAndRender(
                engine = eng,
                scene = scn,
                materialLibrary = matLib,
                doc = config.scene,
                evaluated = evaluated
            )

            val frameTimeNs = frameCounter++ * 16_666_667L
            if (!r.beginFrame(sc, frameTimeNs)) {
                return null
            }
            r.render(v)

            pBuf.clear()
            val descriptor = PixelBufferDescriptor(
                pBuf,
                Texture.Format.RGBA,
                Texture.Type.UBYTE
            )
            r.readPixels(0, 0, width, height, descriptor)
            r.endFrame()
            eng.flushAndWait()

            pBuf.rewind()
            pBuf.get(raw, 0, raw.size)

            val flipY = FilamentOffscreenRenderer.shouldFlipReadPixelsVertically(activeBackend)
            FilamentOffscreenRenderer.copyRgbaBufferToArgbBitmapPixels(
                rgbaBytes = raw,
                width = width,
                height = height,
                flipY = flipY,
                outArgb = argb
            )

            val targetBmp = if (
                outBitmap != null &&
                !outBitmap.isRecycled &&
                outBitmap.isMutable &&
                outBitmap.width == width &&
                outBitmap.height == height &&
                outBitmap.config == Bitmap.Config.ARGB_8888
            ) {
                outBitmap
            } else {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            targetBmp.setPixels(argb, 0, width, 0, 0, width, height)
            targetBmp
        } catch (t: Throwable) {
            Log.w(TAG, "Offscreen frame render warning: ${t.message}")
            null
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        isInitialized = false

        val eng = engine
        val scn = scene
        if (eng != null) {
            if (scn != null) {
                runCatching { facialRenderer?.destroy(eng, scn, materialLibrary) }
                runCatching { particleRenderer?.destroy(eng, scn, materialLibrary) }
                runCatching { videoFrameProvider?.destroy(eng) }
                runCatching { sceneSync?.destroy(eng, scn, materialLibrary) }
            }
            runCatching { materialLibrary?.destroy(eng) }
            runCatching { envManager?.destroy(eng) }
            runCatching { eng.flushAndWait() }

            colorGrading?.let { cg ->
                runCatching { eng.destroyColorGrading(cg) }
                colorGrading = null
            }
            view?.let { v ->
                runCatching { eng.destroyView(v) }
                view = null
            }
            scene?.let { s ->
                runCatching { eng.destroyScene(s) }
                scene = null
            }
            swapChain?.let { sc ->
                runCatching { eng.destroySwapChain(sc) }
                swapChain = null
            }
            renderer?.let { r ->
                runCatching { eng.destroyRenderer(r) }
                renderer = null
            }
            if (cameraEntity != 0) {
                runCatching {
                    eng.destroyCameraComponent(cameraEntity)
                    EntityManager.get().destroy(cameraEntity)
                }
                cameraEntity = 0
                camera = null
            }
            runCatching { eng.flushAndWait() }
            runCatching { eng.destroy() }
        }

        facialRenderer = null
        particleRenderer = null
        videoFrameProvider = null
        sceneSync = null
        materialLibrary = null
        envManager = null
        engine = null
        pixelBuffer = null
        rgbaBytes = null
        argbPixels = null
    }

    companion object {
        private const val TAG = "FilamentOffscreen"
    }
}

/**
 * Shared Filament 1.82.0 offscreen utilities, pure unit-testable pixel/dimension helpers,
 * and one-shot thumbnail scene builders.
 */
object FilamentOffscreenRenderer {

    const val MAX_OFFSCREEN_DIM: Int = 2048
    const val MIN_OFFSCREEN_DIM: Int = 16

    /**
     * Pure, unit-testable backend origin check for `Renderer.readPixels`:
     * - Verified on real Android devices with Filament 1.82.0 headless `CONFIG_READABLE`
     *   swapchains: both OpenGL ES and Vulkan return rows right-side-up (top-to-bottom).
     */
    fun shouldFlipReadPixelsVertically(backend: FilamentBackendChoice): Boolean = false

    /**
     * Pure, unit-testable RGBA8 -> Android `ARGB_8888` packed pixel copier with optional Y-flip.
     * Reuses [outArgb] with zero heap allocations per frame.
     */
    fun copyRgbaBufferToArgbBitmapPixels(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int,
        flipY: Boolean,
        outArgb: IntArray
    ) {
        if (width <= 0 || height <= 0) return
        val expectedPixels = width * height
        if (rgbaBytes.size < expectedPixels * 4 || outArgb.size < expectedPixels) return

        val rowStride = width * 4
        for (y in 0 until height) {
            val srcRowOffset = y * rowStride
            val dstRowOffset = (if (flipY) (height - 1 - y) else y) * width
            var p = srcRowOffset
            for (x in 0 until width) {
                val r = rgbaBytes[p].toInt() and 0xFF
                val g = rgbaBytes[p + 1].toInt() and 0xFF
                val b = rgbaBytes[p + 2].toInt() and 0xFF
                val a = rgbaBytes[p + 3].toInt() and 0xFF
                outArgb[dstRowOffset + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                p += 4
            }
        }
    }

    /**
     * Pure, unit-testable dimension resolver guaranteeing:
     * - Clamped within `[MIN_OFFSCREEN_DIM, maxDim]` while preserving aspect ratio.
     * - Strictly even width & height (`% 2 == 0`) for H.264 / HEVC `MediaCodec` compatibility.
     */
    fun resolveOffscreenDimensions(
        requestedW: Int,
        requestedH: Int,
        maxDim: Int = MAX_OFFSCREEN_DIM
    ): Pair<Int, Int> {
        val safeMax = maxDim.coerceAtLeast(MIN_OFFSCREEN_DIM).let { if (it % 2 == 0) it else it - 1 }
        var w = requestedW.coerceAtLeast(MIN_OFFSCREEN_DIM).toDouble()
        var h = requestedH.coerceAtLeast(MIN_OFFSCREEN_DIM).toDouble()
        val largest = max(w, h)
        if (largest > safeMax) {
            val scale = safeMax.toDouble() / largest
            w *= scale
            h *= scale
        }
        val evenW = (((w.roundToInt() + 1) / 2) * 2).coerceIn(MIN_OFFSCREEN_DIM, safeMax)
        val evenH = (((h.roundToInt() + 1) / 2) * 2).coerceIn(MIN_OFFSCREEN_DIM, safeMax)
        return evenW to evenH
    }

    /**
     * Maps app [RenderQuality] to the matching Filament offscreen preset.
     */
    fun mapExportQualityPreset(quality: RenderQuality): FilamentQualityPreset = when (quality) {
        RenderQuality.LOW -> FilamentQualityPreset.PERFORMANCE
        RenderQuality.MEDIUM -> FilamentQualityPreset.BALANCED
        RenderQuality.HIGH -> FilamentQualityPreset.BALANCED
        RenderQuality.ULTRA -> FilamentQualityPreset.CINEMA
    }

    /**
     * Converts [VaultPbrParams] into a Filament-ready [MaterialData] so Studio Material Library
     * thumbnails render authentic Skin SSS, Cloth Sheen, Refractive Glass, Metallic PBR, and Toon.
     */
    fun vaultParamsToMaterialData(
        params: VaultPbrParams,
        isCloth: Boolean
    ): MaterialData {
        val shaderStyle = when {
            isCloth -> "CLOTH"
            params.sssStrength >= 0.25f -> "SKIN"
            else -> "PBR"
        }
        return MaterialData(
            baseColor = params.baseColor,
            metallic = params.metallic.coerceIn(0f, 1f),
            roughness = params.roughness.coerceIn(0.04f, 1f),
            clearcoat = params.clearcoat.coerceIn(0f, 1f),
            clearcoatRoughness = params.clearcoatRoughness.coerceIn(0.04f, 1f),
            subsurface = params.sssStrength.coerceIn(0f, 1f),
            shaderStyle = shaderStyle,
            uvScale = (params.triplanarScale * 0.42f).coerceIn(0.5f, 4f)
        )
    }

    /**
     * Renders a Studio Material preview mesh (either draped cloth or studio sphere) using
     * Filament 1.82.0 AgX + Studio Softbox HDRI when native Filament is available.
     * Returns `null` on JVM or if native initialization fails so callers fall back seamlessly.
     */
    fun tryRenderMaterialPreview(
        context: Context?,
        mesh: MeshData,
        params: VaultPbrParams,
        isCloth: Boolean,
        sizePx: Int
    ): Bitmap? {
        if (!FilamentEngineController.hasFilamentNative) return null
        val material = vaultParamsToMaterialData(params, isCloth)
        val distance = if (isCloth) 3.15f else 2.65f
        val pitch = if (isCloth) 12f else 8f
        val targetY = if (isCloth) -0.04f else 0f
        return tryRenderMeshPreview(
            context = context,
            mesh = mesh,
            material = material,
            width = sizePx,
            height = sizePx,
            yawDeg = 18f,
            pitchDeg = pitch,
            cameraTarget = Vec3(0f, targetY, 0f),
            cameraDistance = distance
        )
    }

    /**
     * Renders an arbitrary 3D [mesh] + [material] thumbnail through headless Filament 1.82.0
     * with Studio Softbox HDRI + AgX. Returns `null` on JVM or any native error.
     */
    fun tryRenderMeshPreview(
        context: Context?,
        mesh: MeshData,
        material: MaterialData,
        width: Int,
        height: Int,
        yawDeg: Float = 24f,
        pitchDeg: Float = 10f,
        cameraTarget: Vec3? = null,
        cameraDistance: Float? = null
    ): Bitmap? {
        if (!FilamentEngineController.hasFilamentNative) return null
        if (mesh.vertexCount == 0 || mesh.indices.size < 3) return null

        val target: Vec3
        val dist: Float
        if (cameraTarget != null && cameraDistance != null) {
            target = cameraTarget
            dist = cameraDistance
        } else {
            var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            val verts = mesh.vertices
            for (i in 0 until mesh.vertexCount) {
                val x = verts[i * 3]; val y = verts[i * 3 + 1]; val z = verts[i * 3 + 2]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            }
            target = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
            val sx = max(0.2f, maxX - minX)
            val sy = max(0.2f, maxY - minY)
            val sz = max(0.2f, maxZ - minZ)
            val radius = sqrt(sx * sx + sy * sy + sz * sz) * 0.5f
            val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
            val halfFovRad = (SceneViewportPicker.CAMERA_FOV_DEG * 0.5f) * PI.toFloat() / 180f
            val distH = (sy * 0.66f) / tan(halfFovRad)
            val distW = (max(sx, sz) * 0.68f) / (tan(halfFovRad) * aspect.coerceAtLeast(0.5f))
            dist = max(max(distH, distW), radius * 2.0f)
        }

        val camState = ViewportCameraState(
            target = target,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            distance = dist,
            preset = CameraPreset.FREE
        )
        val node = SceneNode(
            id = "preview_mesh",
            name = "Preview",
            nodeType = NodeType.MESH,
            transform = Transform3D(),
            material = material,
            mesh = mesh,
            visible = true
        )
        val sceneDoc = SceneDocument(
            nodes = listOf(node),
            viewportCamera = camState,
            skyConfig = SkyEnvironmentConfig(preset = SkyEnvironmentPreset.STUDIO_DARK_GRID, fogEnabled = false)
        )
        val cfg = RenderConfig(
            scene = sceneDoc,
            shadingMode = ShadingMode.MATERIAL,
            showGrid = false,
            showSkeleton = false,
            showGizmo = false
        )

        return try {
            FilamentOffscreenSession(
                context = context,
                requestedWidth = width,
                requestedHeight = height,
                qualityPreset = FilamentQualityPreset.BALANCED,
                hdriPreset = FilamentHdriPreset.STUDIO_SOFTBOX
            ).use { session ->
                if (!session.initialize()) return null
                val raw = session.renderFrameToBitmap(cfg, 0f, camState) ?: return null
                if (raw.width == width && raw.height == height) {
                    raw
                } else {
                    Bitmap.createScaledBitmap(raw, width, height, true).also { raw.recycle() }
                }
            }
        } catch (t: Throwable) {
            Log.w("FilamentOffscreen", "Mesh preview render failed: ${t.message}")
            null
        }
    }

    /**
     * Generates a clean unit UV sphere mesh for Filament Studio Material swatches.
     */
    fun buildPreviewSphereMesh(radius: Float = 0.85f, stacks: Int = 24, slices: Int = 36): MeshData {
        val vertCount = (stacks + 1) * (slices + 1)
        val verts = FloatArray(vertCount * 3)
        val norms = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        var vi = 0
        var ui = 0
        for (st in 0..stacks) {
            val v = st.toFloat() / stacks
            val phi = v * PI.toFloat()
            val sinP = sin(phi)
            val cosP = cos(phi)
            for (sl in 0..slices) {
                val u = sl.toFloat() / slices
                val theta = u * (2f * PI.toFloat())
                val nx = sinP * cos(theta)
                val ny = cosP
                val nz = sinP * sin(theta)
                verts[vi] = nx * radius
                verts[vi + 1] = ny * radius
                verts[vi + 2] = nz * radius
                norms[vi] = nx
                norms[vi + 1] = ny
                norms[vi + 2] = nz
                uvs[ui] = u
                uvs[ui + 1] = v
                vi += 3
                ui += 2
            }
        }
        val indices = IntArray(stacks * slices * 6)
        var ii = 0
        val stride = slices + 1
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                val c = b + 1
                val d = a + 1
                indices[ii++] = a; indices[ii++] = b; indices[ii++] = d
                indices[ii++] = d; indices[ii++] = b; indices[ii++] = c
            }
        }
        return MeshData(vertices = verts, normals = norms, uvs = uvs, indices = indices)
    }
}
