package com.example.engine.filament

import android.os.Build
import android.util.Log
import com.google.android.filament.AgxToneMapper
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.ToneMapper
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

enum class FilamentBackendChoice(val label: String) {
    VULKAN("Vulkan"),
    OPENGL("OpenGL ES 3")
}

enum class FilamentQualityPreset(val label: String, val shortLabel: String) {
    PERFORMANCE("Performance", "Perf"),
    BALANCED("Balanced", "Bal"),
    CINEMA("Cinema", "Cine")
}

data class FilamentQualityConfig(
    val preset: FilamentQualityPreset,
    val useAgxToneMapper: Boolean,
    val agxPunchyLook: Boolean,
    val exposureEv: Float,
    val dynamicResEnabled: Boolean,
    val dynamicResMinScale: Float,
    val dynamicResMaxScale: Float,
    val dynamicResSharpness: Float,
    val dynamicResQuality: View.QualityLevel,
    val shadowType: View.ShadowType,
    val ssaoEnabled: Boolean,
    val ssaoQuality: View.QualityLevel,
    val ssaoIntensity: Float,
    val ssaoRadius: Float,
    val contactShadowsEnabled: Boolean,
    val bloomEnabled: Boolean,
    val bloomStrength: Float,
    val fogEnabled: Boolean,
    val ssrEnabled: Boolean,
    val dofEnabled: Boolean,
    val taaEnabled: Boolean,
    val antiAliasing: View.AntiAliasing,
    val dithering: View.Dithering,
    val softShadowPenumbraScale: Float
)

/**
 * Shared live viewport rendering preferences for the Filament 1.82.0 Pro Engine.
 * Decoupled from StudioViewModel so quality & HDRI toggles switch instantaneously.
 */
object FilamentViewportPreferences {
    private val _qualityPreset = MutableStateFlow(FilamentQualityPreset.PERFORMANCE)
    val qualityPreset: StateFlow<FilamentQualityPreset> = _qualityPreset.asStateFlow()

    private val _hdriPreset = MutableStateFlow(FilamentHdriPreset.STUDIO_SOFTBOX)
    val hdriPreset: StateFlow<FilamentHdriPreset> = _hdriPreset.asStateFlow()

    private val _bokehDofEnabled = MutableStateFlow(false)
    val bokehDofEnabled: StateFlow<Boolean> = _bokehDofEnabled.asStateFlow()

    private val _activeBackendLabel = MutableStateFlow("Auto")
    val activeBackendLabel: StateFlow<String> = _activeBackendLabel.asStateFlow()

    fun setQualityPreset(preset: FilamentQualityPreset) {
        _qualityPreset.value = preset
    }

    fun setHdriPreset(preset: FilamentHdriPreset) {
        _hdriPreset.value = preset
    }

    fun setBokehDofEnabled(enabled: Boolean) {
        _bokehDofEnabled.value = enabled
    }

    internal fun setActiveBackendLabel(label: String) {
        _activeBackendLabel.value = label
    }
}

/**
 * Core Google Filament 1.82.0 Engine lifecycle controller.
 *
 * Handles:
 * - Safe native library availability detection (`hasFilamentNative`) for JVM/Robolectric tests
 * - GPU-aware automatic backend selection (`VULKAN` on Adreno API 29+, `OPENGL` on Mali/PowerVR/unknown)
 *   with automatic OpenGL fallback if Vulkan initialization fails
 * - 3-tier quality presets (Performance / Balanced / Cinema) with AgX, FSR 1.0 Dynamic Resolution,
 *   Contact Shadows (SSCT), PCF/PCSS Shadows, Atmospheric Fog, SSR, and Bokeh DoF
 * - Strict, crash-proof native resource teardown order
 */
class FilamentEngineController {

    companion object {
        private const val TAG = "FilamentEngineCtrl"
        const val LAYER_SCENE = 0x1
        const val LAYER_OVERLAY = 0x2
        private val nativeInitAttempted = AtomicBoolean(false)
        private val materialBuilderInitAttempted = AtomicBoolean(false)
        @Volatile
        private var materialBuilderLoaded: Boolean = false
        @Volatile
        private var nativeLoaded: Boolean = false

        val hasFilamentNative: Boolean
            get() {
                if (!nativeInitAttempted.get()) {
                    synchronized(this) {
                        if (!nativeInitAttempted.getAndSet(true)) {
                            nativeLoaded = try {
                                Filament.init()
                                Gltfio.init()
                                Utils.init()
                                ensureMaterialBuilderInitialized()
                                true
                            } catch (t: Throwable) {
                                Log.w(TAG, "Filament native libraries unavailable (JVM/fallback mode): ${t.message}")
                                false
                            }
                        }
                    }
                }
                return nativeLoaded
            }

        /**
         * Centralized, synchronized one-time native initializer for `filamat` [MaterialBuilder].
         * Eliminates duplicate JNI initialization races between main and background threads.
         */
        fun ensureMaterialBuilderInitialized(): Boolean {
            if (!materialBuilderInitAttempted.get()) {
                synchronized(this) {
                    if (!materialBuilderInitAttempted.getAndSet(true)) {
                        materialBuilderLoaded = try {
                            MaterialBuilder.init()
                            true
                        } catch (t: Throwable) {
                            Log.w(TAG, "MaterialBuilder.init() unavailable (Ubershader fallback active): ${t.message}")
                            false
                        }
                    }
                }
            }
            return materialBuilderLoaded
        }

        /**
         * Safe startup backend order used by [initialize] to avoid vendor Vulkan swapchain/driver
         * native SIGABRTs on mobile phones. Starts on OpenGL ES 3.0 and falls back to Vulkan only
         * if OpenGL context creation fails.
         */
        fun selectSafeStartupBackend(): FilamentBackendChoice = FilamentBackendChoice.OPENGL

        /**
         * Pure, unit-testable GPU-aware backend selector.
         * Prefers Vulkan on Qualcomm Adreno (API 29+) where Filament's Vulkan backend is fastest
         * and rock-solid; selects OpenGL ES 3.0 on ARM Mali, Imagination PowerVR, emulators,
         * and unknown GPUs to avoid vendor driver stalls and swapchain bugs.
         */
        fun selectBackend(
            rendererString: String?,
            hardware: String? = null,
            socModel: String? = null,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): FilamentBackendChoice {
            if (sdkInt < 29) return FilamentBackendChoice.OPENGL
            val combined = buildString {
                if (!rendererString.isNullOrBlank()) append(rendererString).append(' ')
                if (!hardware.isNullOrBlank()) append(hardware).append(' ')
                if (!socModel.isNullOrBlank()) append(socModel)
            }.lowercase()

            if (combined.contains("swiftshader") || combined.contains("emulator") || combined.contains("goldfish")) {
                return FilamentBackendChoice.OPENGL
            }
            if (combined.contains("mali") || combined.contains("powervr") || combined.contains("img")) {
                return FilamentBackendChoice.OPENGL
            }
            if (combined.contains("adreno") || combined.contains("qcom") || combined.contains("snapdragon") || combined.contains("sm8") || combined.contains("sm7")) {
                return FilamentBackendChoice.VULKAN
            }
            return FilamentBackendChoice.OPENGL
        }

        /**
         * Pure, unit-testable 3-tier quality configuration builder.
         */
        fun buildQualityConfig(
            preset: FilamentQualityPreset,
            bokehDofOverride: Boolean = false
        ): FilamentQualityConfig = when (preset) {
            FilamentQualityPreset.PERFORMANCE -> FilamentQualityConfig(
                preset = preset,
                useAgxToneMapper = true,
                agxPunchyLook = false,
                exposureEv = 0.0f,
                dynamicResEnabled = true,
                dynamicResMinScale = 0.65f,
                dynamicResMaxScale = 1.0f,
                dynamicResSharpness = 0.25f,
                dynamicResQuality = View.QualityLevel.MEDIUM,
                shadowType = View.ShadowType.PCF,
                ssaoEnabled = false,
                ssaoQuality = View.QualityLevel.LOW,
                ssaoIntensity = 0.0f,
                ssaoRadius = 0.25f,
                contactShadowsEnabled = false,
                bloomEnabled = false,
                bloomStrength = 0.0f,
                fogEnabled = false,
                ssrEnabled = false,
                dofEnabled = false,
                taaEnabled = false,
                antiAliasing = View.AntiAliasing.FXAA,
                dithering = View.Dithering.TEMPORAL,
                softShadowPenumbraScale = 1.0f
            )
            FilamentQualityPreset.BALANCED -> FilamentQualityConfig(
                preset = preset,
                useAgxToneMapper = true,
                agxPunchyLook = false,
                exposureEv = 0.0f,
                dynamicResEnabled = true,
                dynamicResMinScale = 0.75f,
                dynamicResMaxScale = 1.0f,
                dynamicResSharpness = 0.28f,
                dynamicResQuality = View.QualityLevel.HIGH,
                shadowType = View.ShadowType.PCF,
                ssaoEnabled = true,
                ssaoQuality = View.QualityLevel.MEDIUM,
                ssaoIntensity = 1.15f,
                ssaoRadius = 0.32f,
                contactShadowsEnabled = true,
                bloomEnabled = true,
                bloomStrength = 0.08f,
                fogEnabled = true,
                ssrEnabled = false,
                dofEnabled = bokehDofOverride,
                taaEnabled = false,
                antiAliasing = View.AntiAliasing.FXAA,
                dithering = View.Dithering.TEMPORAL,
                softShadowPenumbraScale = 1.25f
            )
            FilamentQualityPreset.CINEMA -> FilamentQualityConfig(
                preset = preset,
                useAgxToneMapper = true,
                agxPunchyLook = true,
                exposureEv = 0.05f,
                dynamicResEnabled = true,
                dynamicResMinScale = 0.90f,
                dynamicResMaxScale = 1.0f,
                dynamicResSharpness = 0.32f,
                dynamicResQuality = View.QualityLevel.ULTRA,
                shadowType = View.ShadowType.PCSS,
                ssaoEnabled = true,
                ssaoQuality = View.QualityLevel.HIGH,
                ssaoIntensity = 1.35f,
                ssaoRadius = 0.38f,
                contactShadowsEnabled = true,
                bloomEnabled = true,
                bloomStrength = 0.12f,
                fogEnabled = true,
                ssrEnabled = true,
                dofEnabled = bokehDofOverride,
                taaEnabled = true,
                antiAliasing = View.AntiAliasing.FXAA,
                dithering = View.Dithering.TEMPORAL,
                softShadowPenumbraScale = 1.55f
            )
        }

        data class ResolvedFogParams(
            val enabled: Boolean,
            val distance: Float,
            val cutOffDistance: Float,
            val maximumOpacity: Float,
            val density: Float,
            val height: Float,
            val heightFalloff: Float,
            val colorLinearRgb: FloatArray,
            val fogColorFromIbl: Boolean,
            val signature: Int
        )

        /**
         * Pure linear height-fog & distance-fog resolver shared by live viewport and offscreen export.
         * Strictly disables fog whenever `skyConfig.greenScreenEnabled == true`.
         */
        fun resolveHeightFogParams(
            skyConfig: com.example.engine.model.SkyEnvironmentConfig,
            qualityPreset: FilamentQualityPreset,
            forExport: Boolean = false
        ): ResolvedFogParams {
            if (skyConfig.greenScreenEnabled) {
                return ResolvedFogParams(
                    enabled = false,
                    distance = 200f,
                    cutOffDistance = 240f,
                    maximumOpacity = 0f,
                    density = 0f,
                    height = 0f,
                    heightFalloff = 0.25f,
                    colorLinearRgb = floatArrayOf(0f, 0f, 0f),
                    fogColorFromIbl = false,
                    signature = -1
                )
            }
            val heightFogActive = skyConfig.heightFogDensity.isFinite() && skyConfig.heightFogDensity > 0.01f
            val distFogActive = skyConfig.fogEnabled && skyConfig.fogOpacity.isFinite() && skyConfig.fogOpacity > 0.01f
            val allowQuality = forExport || qualityPreset != FilamentQualityPreset.PERFORMANCE || heightFogActive
            val enabled = allowQuality && (heightFogActive || distFogActive)

            val colorHex = if (heightFogActive) skyConfig.heightFogColor else skyConfig.preset.fogColorHex
            val sr = (((colorHex shr 16) and 0xFFL).toFloat() / 255f).coerceIn(0f, 1f)
            val sg = (((colorHex shr 8) and 0xFFL).toFloat() / 255f).coerceIn(0f, 1f)
            val sb = ((colorHex and 0xFFL).toFloat() / 255f).coerceIn(0f, 1f)
            val linRgb = floatArrayOf(sr * sr, sg * sg, sb * sb)

            val hDensity = if (heightFogActive) skyConfig.heightFogDensity.coerceIn(0f, 1f) else 0f
            val distance = if (distFogActive) skyConfig.fogDistance.coerceIn(4f, 220f) else 10f
            val maxOpacity = if (heightFogActive && !distFogActive) {
                (hDensity * 0.85f).coerceIn(0f, 0.85f)
            } else {
                maxOf(
                    if (distFogActive) skyConfig.fogOpacity.coerceIn(0f, 0.85f) else 0f,
                    hDensity * 0.85f
                ).coerceIn(0f, 0.85f)
            }
            val density = if (heightFogActive) (0.04f + hDensity * 0.28f).coerceIn(0.02f, 0.36f) else 0.08f
            val height = if (heightFogActive) skyConfig.heightFogHeight.coerceIn(0.25f, 25f) else 0f
            val heightFalloff = if (heightFogActive) (1.6f / height.coerceAtLeast(1f)).coerceIn(0.08f, 0.9f) else 0.25f
            val sig = java.util.Objects.hash(
                enabled,
                (distance * 10f).toInt(),
                (maxOpacity * 100f).toInt(),
                (density * 1000f).toInt(),
                (height * 10f).toInt(),
                colorHex
            )
            return ResolvedFogParams(
                enabled = enabled,
                distance = distance,
                cutOffDistance = maxOf(240f, distance * 3f),
                maximumOpacity = maxOpacity,
                density = density,
                height = height,
                heightFalloff = heightFalloff,
                colorLinearRgb = linRgb,
                fogColorFromIbl = !heightFogActive,
                signature = sig
            )
        }

        data class ResolvedColorGradingParams(
            val isNeutralGreenScreen: Boolean,
            val usePunchyLook: Boolean,
            val exposureEv: Float,
            val contrast: Float,
            val saturation: Float,
            val vibrance: Float,
            val temperature: Float,
            val bloomEnabled: Boolean,
            val bloomStrength: Float,
            val vignetteEnabled: Boolean,
            val vignetteMidPoint: Float,
            val vignetteFeather: Float,
            val gradingSignature: Int,
            val postFxSignature: Int
        )

        /**
         * Pure color-grading, bloom, and vignette parameter resolver shared by live viewport and
         * offscreen MP4 export. Strictly neutralizes grading and disables bloom/vignette on `#00FF00`
         * Green Screen mode.
         */
        fun computeColorGradingParams(
            skyConfig: com.example.engine.model.SkyEnvironmentConfig,
            qualityPreset: FilamentQualityPreset
        ): ResolvedColorGradingParams {
            val baseQuality = buildQualityConfig(qualityPreset)
            if (skyConfig.greenScreenEnabled) {
                val cgSig = java.util.Objects.hash(true, 0, 100, 100, 100, 0)
                val fxSig = java.util.Objects.hash(true, false, 0, false, 0)
                return ResolvedColorGradingParams(
                    isNeutralGreenScreen = true,
                    usePunchyLook = false,
                    exposureEv = 0f,
                    contrast = 1.0f,
                    saturation = 1.0f,
                    vibrance = 1.0f,
                    temperature = 0f,
                    bloomEnabled = false,
                    bloomStrength = 0f,
                    vignetteEnabled = false,
                    vignetteMidPoint = 0.5f,
                    vignetteFeather = 0.5f,
                    gradingSignature = cgSig,
                    postFxSignature = fxSig
                )
            }
            val effectiveCg = skyConfig.effectiveColorGrading()
            val exposureEv = (baseQuality.exposureEv + effectiveCg.exposure).coerceIn(-2.5f, 2.5f)
            val contrast = effectiveCg.contrast.coerceIn(0.5f, 1.8f)
            val saturation = effectiveCg.saturation.coerceIn(0.0f, 2.0f)
            val vibrance = if (effectiveCg.isNeutral()) 1.04f else (1.0f + (saturation - 1.0f) * 0.25f).coerceIn(0.6f, 1.35f)
            val temperature = effectiveCg.temperature.coerceIn(-1.0f, 1.0f)

            val explicitBloom = skyConfig.effectiveBloomIntensity()
            val bloomStrength = maxOf(
                if (baseQuality.bloomEnabled) baseQuality.bloomStrength else 0f,
                explicitBloom * 0.32f
            ).coerceIn(0f, 0.45f)
            val bloomEnabled = bloomStrength > 0.01f

            val vigStrength = skyConfig.effectiveVignetteStrength()
            val vignetteEnabled = vigStrength > 0.01f
            val vigMidPoint = (0.78f - vigStrength * 0.42f).coerceIn(0.32f, 0.85f)
            val vigFeather = (0.45f + vigStrength * 0.35f).coerceIn(0.35f, 0.90f)

            val cgSig = java.util.Objects.hash(
                false,
                baseQuality.agxPunchyLook,
                (exposureEv * 100f).toInt(),
                (contrast * 100f).toInt(),
                (saturation * 100f).toInt(),
                (vibrance * 100f).toInt(),
                (temperature * 100f).toInt()
            )
            val fxSig = java.util.Objects.hash(
                false,
                bloomEnabled,
                (bloomStrength * 100f).toInt(),
                vignetteEnabled,
                (vigMidPoint * 100f).toInt(),
                (vigFeather * 100f).toInt()
            )
            return ResolvedColorGradingParams(
                isNeutralGreenScreen = false,
                usePunchyLook = baseQuality.agxPunchyLook,
                exposureEv = exposureEv,
                contrast = contrast,
                saturation = saturation,
                vibrance = vibrance,
                temperature = temperature,
                bloomEnabled = bloomEnabled,
                bloomStrength = bloomStrength,
                vignetteEnabled = vignetteEnabled,
                vignetteMidPoint = vigMidPoint,
                vignetteFeather = vigFeather,
                gradingSignature = cgSig,
                postFxSignature = fxSig
            )
        }
    }

    var engine: Engine? = null
        private set
    var renderer: Renderer? = null
        private set
    var scene: Scene? = null
        private set
    var view: View? = null
        private set
    var camera: Camera? = null
        private set
    private var cameraEntity: Int = 0
    var swapChain: SwapChain? = null
        private set
    private var colorGrading: ColorGrading? = null

    var activeBackend: FilamentBackendChoice = FilamentBackendChoice.OPENGL
        private set
    var isInitialized: Boolean = false
        private set
    private var currentQualityPreset: FilamentQualityPreset? = null
    private var currentBokehOverride: Boolean = false
    private var lastFogSignature: Int = 0
    private var lastColorGradingSignature: Int = 0
    private var lastPostFxSignature: Int = 0

    fun initialize(): Boolean {
        if (isInitialized) return true
        if (!hasFilamentNative) return false

        val preferred = selectSafeStartupBackend()
        val createdEngine = createEngineWithFallback(preferred) ?: return false
        engine = createdEngine

        return try {
            val r = createdEngine.createRenderer()
            r.frameRateOptions = Renderer.FrameRateOptions().apply {
                headRoomRatio = 0.05f
                scaleRate = 0.15f
                history = 12
                interval = 1
            }
            r.displayInfo = Renderer.DisplayInfo().apply {
                refreshRate = computeSafeRefreshRate(60f)
            }
            val s = createdEngine.createScene()
            val v = createdEngine.createView()
            val camEnt = EntityManager.get().create()
            val cam = createdEngine.createCamera(camEnt)
            try { cam.setExposure(16.0f, 1.0f / 125.0f, 100.0f) } catch (_: Throwable) {}

            v.scene = s
            v.camera = cam
            v.viewport = Viewport(0, 0, 1, 1)
            v.isShadowingEnabled = true
            v.isPostProcessingEnabled = true
            v.blendMode = View.BlendMode.OPAQUE
            v.setVisibleLayers(0xFF, LAYER_SCENE or LAYER_OVERLAY)

            renderer = r
            scene = s
            view = v
            cameraEntity = camEnt
            camera = cam
            isInitialized = true

            applyQualityPreset(
                preset = FilamentViewportPreferences.qualityPreset.value,
                bokehDofOverride = FilamentViewportPreferences.bokehDofEnabled.value
            )
            FilamentViewportPreferences.setActiveBackendLabel(activeBackend.label)
            Log.i(TAG, "Filament 1.82.0 initialized on backend=${activeBackend.label}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to finish Filament core setup", t)
            destroy()
            false
        }
    }

    private fun createEngineWithFallback(preferred: FilamentBackendChoice): Engine? {
        val candidates = if (preferred == FilamentBackendChoice.VULKAN) {
            listOf(FilamentBackendChoice.VULKAN, FilamentBackendChoice.OPENGL)
        } else {
            listOf(FilamentBackendChoice.OPENGL, FilamentBackendChoice.VULKAN)
        }
        for (candidate in candidates) {
            val backendEnum = when (candidate) {
                FilamentBackendChoice.VULKAN -> Engine.Backend.VULKAN
                FilamentBackendChoice.OPENGL -> Engine.Backend.OPENGL
            }
            try {
                val created = Engine.Builder()
                    .backend(backendEnum)
                    .build()
                activeBackend = candidate
                return created
            } catch (t: Throwable) {
                Log.w(TAG, "Filament backend ${candidate.label} creation failed, trying fallback: ${t.message}")
            }
        }
        return null
    }

    fun attachSwapChain(nativeSurface: Any) {
        val eng = engine ?: return
        detachSwapChain()
        try {
            swapChain = eng.createSwapChain(nativeSurface)
        } catch (t: Throwable) {
            Log.e(TAG, "createSwapChain failed", t)
        }
    }

    fun detachSwapChain() {
        val eng = engine ?: return
        val sc = swapChain ?: return
        swapChain = null
        try {
            eng.destroySwapChain(sc)
        } catch (t: Throwable) {
            Log.w(TAG, "destroySwapChain warning: ${t.message}")
        }
    }

    fun setViewportSize(width: Int, height: Int) {
        val v = view ?: return
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        v.viewport = Viewport(0, 0, safeW, safeH)
    }

    fun applyQualityPreset(
        preset: FilamentQualityPreset,
        bokehDofOverride: Boolean = false
    ) {
        val eng = engine ?: return
        val v = view ?: return
        if (currentQualityPreset == preset && currentBokehOverride == bokehDofOverride && colorGrading != null) {
            return
        }
        currentQualityPreset = preset
        currentBokehOverride = bokehDofOverride
        val cfg = buildQualityConfig(preset, bokehDofOverride)

        // AgX Tone Mapping via ColorGrading
        try {
            val oldCg = colorGrading
            val toneMapper = if (cfg.agxPunchyLook) {
                ToneMapper.Agx(AgxToneMapper.AgxLook.PUNCHY)
            } else {
                ToneMapper.Agx()
            }
            val newCg = ColorGrading.Builder()
                .toneMapper(toneMapper)
                .exposure(cfg.exposureEv)
                .contrast(1.06f)
                .saturation(1.08f)
                .vibrance(1.05f)
                .luminanceScaling(true)
                .build(eng)
            v.colorGrading = newCg
            colorGrading = newCg
            if (oldCg != null) {
                eng.destroyColorGrading(oldCg)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ColorGrading AgX setup warning: ${t.message}")
        }

        // FSR 1.0 Edge-Adaptive Dynamic Resolution (Cinema tier only to avoid mobile compute aborts)
        try {
            v.dynamicResolutionOptions = View.DynamicResolutionOptions().apply {
                enabled = cfg.dynamicResEnabled && preset == FilamentQualityPreset.CINEMA
                minScale = cfg.dynamicResMinScale
                maxScale = cfg.dynamicResMaxScale
                sharpness = cfg.dynamicResSharpness
                homogeneousScaling = false
                quality = cfg.dynamicResQuality
            }
        } catch (_: Throwable) {}

        // Soft Shadows (PCF / PCSS)
        try {
            v.shadowType = cfg.shadowType
            v.softShadowOptions = View.SoftShadowOptions().apply {
                penumbraScale = cfg.softShadowPenumbraScale
                penumbraRatioScale = 1.0f
                maxPenumbraRatio = 4.0f
                maxSearchRadius = 0.03f
            }
        } catch (_: Throwable) {}

        // SSAO + Screen-Space Contact Shadows (SSCT) — disabled on PERFORMANCE (#5935)
        try {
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
        } catch (_: Throwable) {}

        // Subtle HDR Bloom
        try {
            v.bloomOptions = View.BloomOptions().apply {
                enabled = cfg.bloomEnabled
                strength = cfg.bloomStrength
                threshold = true
                highlight = 1.6f
                quality = if (preset == FilamentQualityPreset.CINEMA) View.QualityLevel.HIGH else View.QualityLevel.MEDIUM
            }
        } catch (_: Throwable) {}

        // Screen-Space Reflections (SSR) — Cinema tier
        try {
            v.screenSpaceReflectionsOptions = View.ScreenSpaceReflectionsOptions().apply {
                enabled = cfg.ssrEnabled
                thickness = 0.12f
                bias = 0.01f
                maxDistance = 4.5f
                stride = 2.0f
            }
        } catch (_: Throwable) {}

        // Bokeh Depth of Field (optional toggle)
        try {
            v.depthOfFieldOptions = View.DepthOfFieldOptions().apply {
                enabled = cfg.dofEnabled
                cocScale = 1.0f
                maxApertureDiameter = 0.012f
                filter = View.DepthOfFieldOptions.Filter.MEDIAN
                nativeResolution = preset == FilamentQualityPreset.CINEMA
            }
        } catch (_: Throwable) {}

        // Temporal Anti-Aliasing (Cinema) / FXAA + Temporal Dithering
        try {
            v.temporalAntiAliasingOptions = View.TemporalAntiAliasingOptions().apply {
                enabled = cfg.taaEnabled
                feedback = 0.12f
                sharpness = 0.15f
            }
            v.antiAliasing = cfg.antiAliasing
            v.dithering = cfg.dithering
        } catch (_: Throwable) {}

        // Clear atmosphere/grading signatures so next frame reapplies matching state
        lastFogSignature = 0
        lastColorGradingSignature = 0
        lastPostFxSignature = 0
    }

    /**
     * Applies per-scene height/distance fog, dirty-keyed AgX ColorGrading (with old native handle
     * destruction), HDR bloom, and cinematic vignette — all strictly neutralized on Green Screen.
     */
    fun applySceneAtmosphereAndGrading(skyConfig: com.example.engine.model.SkyEnvironmentConfig) {
        val eng = engine ?: return
        val v = view ?: return
        val preset = currentQualityPreset ?: FilamentQualityPreset.PERFORMANCE

        // 1. Distance + linear height fog
        val fog = resolveHeightFogParams(skyConfig, preset, forExport = false)
        if (fog.signature != lastFogSignature) {
            lastFogSignature = fog.signature
            try {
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
            } catch (t: Throwable) {
                Log.w(TAG, "applyHeightFog skipped: ${t.message}")
            }
        }

        // 2. Per-scene ColorGrading, Bloom & Vignette
        val grading = computeColorGradingParams(skyConfig, preset)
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
                Log.w(TAG, "Dynamic ColorGrading update warning: ${t.message}")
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
                    quality = if (preset == FilamentQualityPreset.CINEMA) View.QualityLevel.HIGH else View.QualityLevel.MEDIUM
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

    fun applyAtmosphericFog(
        enabledByScene: Boolean,
        distance: Float,
        maximumOpacity: Float,
        colorHex: Long
    ) {
        val v = view ?: return
        val preset = currentQualityPreset ?: FilamentQualityPreset.BALANCED
        val allowFog = preset != FilamentQualityPreset.PERFORMANCE && enabledByScene && maximumOpacity > 0.01f
        val sig = ((if (allowFog) 1 else 0) * 31 + distance.toInt()) * 31 +
            (maximumOpacity * 100f).toInt() * 31 + colorHex.hashCode()
        if (sig == lastFogSignature) return
        lastFogSignature = sig

        val r = ((colorHex shr 16) and 0xFF) / 255f
        val g = ((colorHex shr 8) and 0xFF) / 255f
        val b = (colorHex and 0xFF) / 255f
        v.fogOptions = View.FogOptions().apply {
            enabled = allowFog
            this.distance = distance.coerceIn(6f, 200f)
            cutOffDistance = 240f
            this.maximumOpacity = maximumOpacity.coerceIn(0f, 0.85f)
            density = 0.08f
            height = 0.0f
            heightFalloff = 0.25f
            color = floatArrayOf(r * r, g * g, b * b)
            fogColorFromIbl = true
        }
    }

    /**
     * Pure, unit-testable display refresh-rate sanitizer (#9352 — avoids Filament DisplayHelper NPE).
     * Defaults invalid/missing values to 60 Hz and clamps safely within `[30 Hz, 120 Hz]`.
     */
    fun computeSafeRefreshRate(rawHz: Float?): Float {
        if (rawHz == null || !rawHz.isFinite() || rawHz <= 0f) return 60f
        return rawHz.coerceIn(30f, 120f)
    }

    /**
     * Applies display refresh rate safely onto Filament's [Renderer.DisplayInfo] without using
     * `com.google.android.filament.android.DisplayHelper` (prevents background Activity NPEs #9352).
     */
    fun applyDisplayRefreshRate(refreshRateHz: Float?) {
        val r = renderer ?: return
        val safeHz = computeSafeRefreshRate(refreshRateHz)
        try {
            r.displayInfo = Renderer.DisplayInfo().apply {
                refreshRate = safeHz
            }
        } catch (t: Throwable) {
            Log.w(TAG, "applyDisplayRefreshRate skipped: ${t.message}")
        }
    }

    fun renderFrame(frameTimeNanos: Long, pipView: View? = null): Boolean {
        val r = renderer ?: return false
        val sc = swapChain ?: return false
        val v = view ?: return false
        if (!isInitialized) return false
        return try {
            if (r.beginFrame(sc, frameTimeNanos)) {
                r.render(v)
                if (pipView != null) {
                    r.render(pipView)
                }
                r.endFrame()
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "renderFrame skipped: ${t.message}")
            false
        }
    }

    /**
     * Strict crash-proof Filament teardown sequence.
     * Callers MUST destroy sceneSync, materialLibrary, and environmentManager BEFORE calling [destroy].
     */
    fun destroy() {
        val eng = engine ?: return
        isInitialized = false
        try {
            eng.flushAndWait()
        } catch (_: Throwable) {
        }
        colorGrading?.let { cg ->
            try { eng.destroyColorGrading(cg) } catch (_: Throwable) {}
            colorGrading = null
        }
        view?.let { v ->
            try { eng.destroyView(v) } catch (_: Throwable) {}
            view = null
        }
        scene?.let { s ->
            try { eng.destroyScene(s) } catch (_: Throwable) {}
            scene = null
        }
        swapChain?.let { sc ->
            try { eng.destroySwapChain(sc) } catch (_: Throwable) {}
            swapChain = null
        }
        renderer?.let { r ->
            try { eng.destroyRenderer(r) } catch (_: Throwable) {}
            renderer = null
        }
        if (cameraEntity != 0) {
            try {
                eng.destroyCameraComponent(cameraEntity)
                EntityManager.get().destroy(cameraEntity)
            } catch (_: Throwable) {}
            cameraEntity = 0
            camera = null
        }
        try {
            eng.flushAndWait()
            eng.destroy()
        } catch (t: Throwable) {
            Log.w(TAG, "Engine destroy warning: ${t.message}")
        }
        engine = null
        currentQualityPreset = null
    }
}
