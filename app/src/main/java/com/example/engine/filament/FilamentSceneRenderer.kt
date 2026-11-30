package com.example.engine.filament

import android.view.Surface
import android.view.SurfaceView
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.FacialAnimationState
import com.example.engine.animation.IkSolver
import com.example.engine.gl.RenderConfig
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.LightType
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private class FilamentMeshRenderable(
    val entity: Int,
    var vertexBuffer: VertexBuffer,
    var indexBuffer: IndexBuffer,
    var material: Material,
    var materialInstance: MaterialInstance,
    var meshVersion: Long,
    var vertexCount: Int,
    var indexCount: Int,
    var isDynamicSkinned: Boolean,
    var posTangentBuffer: ByteBuffer?,
    var lastFrameUsed: Long,
    var inScene: Boolean = false,
    var hasUploadedSkin: Boolean = false,
    var lastSkinHash: Int = 0,
    var hasAppliedMaterial: Boolean = false,
    var lastMatHash: Int = 0
)

/**
 * Cinema-grade Google Filament 3D PBR Scene Renderer for DraftRig 3D.
 *
 * Features:
 * - Headless-safe native Filament detection (never crashes JVM/Robolectric tests)
 * - Clean SurfaceView + UiHelper SwapChain lifecycle with zero leaks on rotation/lock/resume
 * - Procedural IBL sky reflections (3-band SH), soft directional Sun shadows, ACES tone mapping,
 *   subtle Sun Bloom, FXAA anti-aliasing, and atmospheric horizon distance fog
 * - Smooth 4-bone skinned mesh updates every frame + visible 3D procedural facial animation
 * - Infinite dark studio floor grid with X/Y/Z origin axes, orange selection highlight,
 *   and interactive 3D Move/Rotate/Scale/Rigging/Eye-LookAt viewport gizmos
 * - Direct offscreen SwapChain rendering onto MediaCodec's Surface for MP4 video export
 */
class FilamentSceneRenderer : RendererBackend {

    companion object {
        @Volatile
        private var nativeChecked = false
        @Volatile
        private var nativeSupported = false

        fun isNativeFilamentAvailable(): Boolean {
            if (nativeChecked) return nativeSupported
            nativeSupported = runCatching {
                Filament.init()
                true
            }.getOrDefault(false)
            nativeChecked = true
            return nativeSupported
        }
    }

    override val backendName: String = "Google Filament PBR"

    @Volatile
    override var config: RenderConfig = RenderConfig()

    private val picker = SceneViewportPicker()

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var uiHelper: UiHelper? = null
    private var materialLib: FilamentMaterialLibrary? = null

    private var colorGrading: ColorGrading? = null
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private var sunLightEntity: Int = 0
    private var rimLightEntity: Int = 0
    private var dynamicLightEntities = mutableListOf<Int>()

    private var lastAppliedSkyConfig: SkyEnvironmentConfig? = null
    private var horizonHillsEntity: Int = 0
    private var horizonHillsVb: VertexBuffer? = null
    private var horizonHillsIb: IndexBuffer? = null
    private var horizonHillsMatInst: MaterialInstance? = null

    private var gridEntity: Int = 0
    private var gridVb: VertexBuffer? = null
    private var gridIb: IndexBuffer? = null
    private var gridMatInst: MaterialInstance? = null
    private var gridInScene: Boolean = false

    private var overlayLineEntity: Int = 0
    private var overlayLineVb: VertexBuffer? = null
    private var overlayLineIb: IndexBuffer? = null
    private var overlayLineMatInst: MaterialInstance? = null
    private var overlayInScene: Boolean = false
    private val maxOverlayLineVerts = 4096
    private val overlayVertsScratch = FloatArray(maxOverlayLineVerts * 7)
    private val overlayByteBuf: ByteBuffer = ByteBuffer.allocateDirect(maxOverlayLineVerts * 28).order(ByteOrder.nativeOrder())

    private val camModelMatD = DoubleArray(16)
    private val camProjMatD = DoubleArray(16)
    private val scratchQuat = FloatArray(4)

    private var hasSyncedLights: Boolean = false
    private var lastLightsHash: Int = 0
    private var hasSyncedOverlay: Boolean = false
    private var lastOverlayHash: Int = 0
    private var lastEvalSceneRef: com.example.engine.model.SceneDocument? = null
    private var lastEvalFrame: Float = Float.NaN
    private var lastEvaluatedScene: EvaluatedScene? = null

    private val nodeRenderables = HashMap<String, FilamentMeshRenderable>()
    private val facialRenderables = HashMap<String, FilamentMeshRenderable>()
    private val faceCubeMesh: MeshData by lazy { PrimitiveMeshFactory.createCube(1f) }
    private var frameCounter = 0L

    private var fpsWindowStartNs = 0L
    private var fpsFrameAcc = 0

    override val isReady: Boolean
        get() = engine != null && renderer != null && view != null && swapChain != null

    fun initEngine(): Boolean {
        if (engine != null) return true
        if (!isNativeFilamentAvailable()) return false
        return runCatching {
            val eng = Engine.create()
            engine = eng
            val ren = eng.createRenderer()
            renderer = ren
            val sc = eng.createScene()
            scene = sc
            val camEnt = EntityManager.get().create()
            cameraEntity = camEnt
            val cam = eng.createCamera(camEnt)
            camera = cam
            val vw = eng.createView()
            vw.scene = sc
            vw.camera = cam
            vw.antiAliasing = View.AntiAliasing.FXAA
            vw.isPostProcessingEnabled = true
            vw.setShadowingEnabled(true)
            view = vw

            val lib = FilamentMaterialLibrary(eng)
            if (!lib.compileAll()) {
                release()
                return false
            }
            materialLib = lib

            // Setup ColorGrading with ACES Filmic Tone Mapping
            val cg = ColorGrading.Builder()
                .toneMapper(com.google.android.filament.ToneMapper.ACES())
                .build(eng)
            colorGrading = cg
            vw.colorGrading = cg

            // Balanced physical camera exposure so studio & outdoor PBR lighting look bright and vibrant
            cam.setExposure(11.0f, 1.0f / 100.0f, 100.0f)

            // Create primary directional Sun light with fast single-cascade shadows + bright sky fill
            sunLightEntity = EntityManager.get().create()
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(1.0f, 0.98f, 0.94f)
                .intensity(92_000f)
                .direction(-0.38f, -0.74f, -0.55f)
                .castShadows(true)
                .shadowOptions(LightManager.ShadowOptions().apply {
                    mapSize = 1024
                    shadowCascades = 1
                    constantBias = 0.0012f
                    normalBias = 0.45f
                })
                .build(eng, sunLightEntity)
            sc.addEntity(sunLightEntity)

            rimLightEntity = EntityManager.get().create()
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(0.86f, 0.92f, 1.0f)
                .intensity(28_000f)
                .direction(0.55f, -0.45f, -0.70f)
                .castShadows(false)
                .build(eng, rimLightEntity)
            sc.addEntity(rimLightEntity)

            buildStudioFloorGrid(eng, sc, lib)
            buildOverlayLineRenderable(eng, sc, lib)
            applySkyEnvironment(SkyEnvironmentConfig())
            true
        }.getOrElse {
            release()
            false
        }
    }

    fun attachToSurfaceView(surfaceView: SurfaceView): Boolean {
        if (!initEngine()) return false
        val eng = engine ?: return false
        val vw = view ?: return false
        detachFromSurfaceView()
        uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
            renderCallback = object : UiHelper.RendererCallback {
                override fun onNativeWindowChanged(surface: Surface) {
                    swapChain?.let { runCatching { eng.destroySwapChain(it) } }
                    swapChain = runCatching { eng.createSwapChain(surface) }.getOrNull()
                }

                override fun onDetachedFromSurface() {
                    swapChain?.let {
                        runCatching { eng.destroySwapChain(it) }
                        swapChain = null
                    }
                    eng.flushAndWait()
                }

                override fun onResized(width: Int, height: Int) {
                    picker.viewportW = width.coerceAtLeast(1)
                    picker.viewportH = height.coerceAtLeast(1)
                    vw.viewport = Viewport(0, 0, picker.viewportW, picker.viewportH)
                }
            }
            attachTo(surfaceView)
        }
        return true
    }

    fun detachFromSurfaceView() {
        uiHelper?.detach()
        uiHelper = null
        val eng = engine
        if (eng != null) {
            swapChain?.let { runCatching { eng.destroySwapChain(it) } }
            swapChain = null
        }
    }

    /**
     * Renders one live viewport frame onto the attached [SurfaceView] SwapChain.
     */
    fun renderLiveFrame(frameTimeNanos: Long) {
        val eng = engine ?: return
        val ren = renderer ?: return
        val vw = view ?: return
        val scSwap = swapChain ?: return
        val helper = uiHelper
        if (helper != null && !helper.isReadyToRender) return

        val cfg = config
        val curFrame = cfg.scene.timeline.currentFrame
        val evaluated = if (lastEvalSceneRef === cfg.scene && lastEvalFrame == curFrame && lastEvaluatedScene != null) {
            lastEvaluatedScene!!
        } else {
            AnimationEvaluator.evaluate(cfg.scene, curFrame).also {
                lastEvalSceneRef = cfg.scene
                lastEvalFrame = curFrame
                lastEvaluatedScene = it
            }
        }
        syncSceneToFilament(eng, vw, cfg, evaluated, picker.viewportW, picker.viewportH, forExport = false)

        if (ren.beginFrame(scSwap, frameTimeNanos)) {
            ren.render(vw)
            ren.endFrame()
            sampleFps(cfg)
        }
    }

    /**
     * Renders a single offscreen frame directly onto an encoder [Surface] (MediaCodec) via a
     * dedicated Filament [SwapChain] for hardware-accelerated MP4 export with full PBR lighting & shadows.
     */
    fun createExportSwapChain(surface: Surface): SwapChain? {
        val eng = engine ?: return null
        return runCatching { eng.createSwapChain(surface) }.getOrNull()
    }

    fun destroyExportSwapChain(exportSwapChain: SwapChain?) {
        val eng = engine ?: return
        if (exportSwapChain != null) {
            runCatching { eng.destroySwapChain(exportSwapChain) }
            runCatching { eng.flushAndWait() }
        }
    }

    fun renderExportFrame(
        exportSwapChain: SwapChain,
        width: Int,
        height: Int,
        cfg: RenderConfig,
        evaluated: EvaluatedScene,
        timestampNanos: Long
    ): Boolean {
        val eng = engine ?: return false
        val ren = renderer ?: return false
        val vw = view ?: return false
        picker.viewportW = width.coerceAtLeast(1)
        picker.viewportH = height.coerceAtLeast(1)
        vw.viewport = Viewport(0, 0, picker.viewportW, picker.viewportH)
        syncSceneToFilament(eng, vw, cfg, evaluated, picker.viewportW, picker.viewportH, forExport = true)
        return if (ren.beginFrame(exportSwapChain, timestampNanos)) {
            ren.render(vw)
            ren.endFrame()
            eng.flushAndWait()
            true
        } else false
    }

    private fun sampleFps(cfg: RenderConfig) {
        val now = System.nanoTime()
        if (fpsWindowStartNs == 0L) fpsWindowStartNs = now
        fpsFrameAcc++
        val elapsedNs = now - fpsWindowStartNs
        if (elapsedNs >= 500_000_000L) {
            val fps = ((fpsFrameAcc * 1_000_000_000.0) / elapsedNs).toInt().coerceIn(1, 120)
            cfg.onFpsSample?.invoke(fps)
            fpsWindowStartNs = now
            fpsFrameAcc = 0
        }
    }

    private fun syncSceneToFilament(
        eng: Engine,
        vw: View,
        cfg: RenderConfig,
        evaluated: EvaluatedScene,
        width: Int,
        height: Int,
        forExport: Boolean
    ) {
        frameCounter++
        val sc = scene ?: return
        val lib = materialLib ?: return
        val cam = camera ?: return

        // 1. Sync Sky, Sun, IBL, Fog, Bloom & Horizon Hills (auto-aligned with scene backdropPreset)
        val effectiveSky = SkyEnvironmentManager.resolveEffectiveSkyConfig(cfg.scene.skyConfig, cfg.scene.backdropPreset)
        if (lastAppliedSkyConfig != effectiveSky) {
            applySkyEnvironment(effectiveSky)
        }
        val showGridNow = cfg.showGrid && !forExport && effectiveSky.preset.showStudioGrid
        if (gridEntity != 0 && showGridNow != gridInScene) {
            if (showGridNow) sc.addEntity(gridEntity) else sc.removeEntity(gridEntity)
            gridInScene = showGridNow
        }

        // 2. Sync Camera matrices into Filament Camera (zero per-frame heap allocations)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        picker.computeCameraMatrices(cfg.scene, evaluated, aspect, forExport)
        val viewInv = Math3D.invert(picker.lastViewMatrix)
        for (i in 0 until 16) {
            camModelMatD[i] = viewInv[i].toDouble()
            camProjMatD[i] = picker.lastProjMatrix[i].toDouble()
        }
        cam.setModelMatrix(camModelMatD)
        cam.setCustomProjection(camProjMatD, 0.08, 220.0)

        // 3. Sync Scene Dynamic Lights (Point & Spot — rebuilt only when changed)
        syncSceneLights(eng, sc, cfg, evaluated)

        // 4. Sync Renderable Meshes (with cached 4-bone CPU skinning + billboard + PBR materials + facial overlays)
        val activeIds = HashSet<String>(cfg.scene.nodes.size)
        val activeFacialIds = HashSet<String>()
        val tm = eng.transformManager

        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) {
                nodeRenderables[node.id]?.let {
                    if (it.inScene) {
                        sc.removeEntity(it.entity)
                        it.inScene = false
                    }
                }
                continue
            }
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount == 0 || mesh.indices.isEmpty()) continue
            activeIds.add(node.id)

            val isSelected = !forExport && node.id == cfg.selectedNodeId
            val isSkinned = node.skeleton != null && node.skeleton.bones.isNotEmpty()
            val worldMat = if (node.nodeType == NodeType.MEDIA_PLANE && node.mediaPlane?.billboard == true) {
                computeBillboardWorldMatrix(state.worldMatrix, picker.lastCameraPos)
            } else {
                state.worldMatrix
            }

            val handle = getOrUpdateMeshRenderable(
                eng = eng,
                sc = sc,
                lib = lib,
                node = node,
                mesh = mesh,
                state = state,
                isSelected = isSelected,
                isSkinned = isSkinned,
                shadingMode = cfg.shadingMode
            ) ?: continue

            if (!handle.inScene) {
                sc.addEntity(handle.entity)
                handle.inScene = true
            }
            val ti = tm.getInstance(handle.entity)
            if (ti != 0) tm.setTransform(ti, worldMat)

            // Visible 3D procedural facial animation (Eyeblink, Speaking mouth, eyeWide, brows)
            if (node.nodeType == NodeType.CHARACTER && node.skeleton != null) {
                syncProceduralFaceOverlays(eng, sc, lib, node, state, activeFacialIds)
            }
        }

        // Remove stale mesh renderables
        if (nodeRenderables.size > activeIds.size) {
            val staleKeys = nodeRenderables.keys.filter { it !in activeIds }
            for (k in staleKeys) {
                nodeRenderables.remove(k)?.let { destroyMeshRenderable(eng, sc, it) }
            }
        }
        if (facialRenderables.size > activeFacialIds.size) {
            val staleFace = facialRenderables.keys.filter { it !in activeFacialIds }
            for (k in staleFace) {
                facialRenderables.remove(k)?.let { destroyMeshRenderable(eng, sc, it) }
            }
        }

        // 5. Sync 3D Interactive Gizmos (cached — only uploads when gizmo/selection/pose changes)
        if (!forExport) {
            updateOverlayGizmoLines(eng, sc, cfg, evaluated)
        } else if (overlayLineEntity != 0 && overlayInScene) {
            sc.removeEntity(overlayLineEntity)
            overlayInScene = false
        }
    }

    private fun applySkyEnvironment(skyCfg: SkyEnvironmentConfig) {
        val eng = engine ?: return
        val sc = scene ?: return
        val vw = view ?: return
        val lib = materialLib ?: return
        lastAppliedSkyConfig = skyCfg

        val lit = SkyEnvironmentManager.evaluateLighting(skyCfg)

        // Apply exposure to physical Filament Camera
        camera?.setExposure(11.0f, 1.0f / 100.0f, 100.0f * lit.exposure)

        // Update Directional Sun Light + complementary front fill light
        val lm = eng.lightManager
        val sunInst = lm.getInstance(sunLightEntity)
        if (sunInst != 0) {
            lm.setDirection(sunInst, lit.sunDirection.x, lit.sunDirection.y, lit.sunDirection.z)
            lm.setColor(sunInst, lit.sunColorLinear[0], lit.sunColorLinear[1], lit.sunColorLinear[2])
            lm.setIntensity(sunInst, lit.sunIntensityLux)
        }
        val rimInst = lm.getInstance(rimLightEntity)
        if (rimInst != 0) {
            val fillIntensity = when (skyCfg.preset) {
                com.example.engine.model.SkyEnvironmentPreset.NIGHT_MOON -> 18_000f
                else -> 28_000f
            }
            lm.setDirection(rimInst, -lit.sunDirection.x * 0.7f + 0.25f, -0.45f, -0.65f)
            lm.setColor(rimInst, 0.86f, 0.92f, 1.0f)
            lm.setIntensity(rimInst, fillIntensity)
        }

        // Update Procedural IBL (3-band Spherical Harmonics)
        indirectLight?.let { runCatching { eng.destroyIndirectLight(it) } }
        val ibl = IndirectLight.Builder()
            .irradiance(3, lit.shIrradianceBands3)
            .intensity(lit.iblIntensity)
            .build(eng)
        indirectLight = ibl
        sc.indirectLight = ibl

        // Update Skybox clear color
        skybox?.let { runCatching { eng.destroySkybox(it) } }
        val sb = Skybox.Builder()
            .color(lit.skyClearColorLinear)
            .build(eng)
        skybox = sb
        sc.skybox = sb

        // Update Atmospheric Horizon Distance Fog (subtle outdoor haze only; off in Studio Dark Grid)
        vw.fogOptions = View.FogOptions().apply {
            enabled = lit.fogEnabled
            distance = lit.fogDistance
            maximumOpacity = lit.fogOpacity
            density = 0.022f
            color = lit.fogColorLinear
            skyColor = null
            inScatteringStart = lit.fogDistance * 0.72f
            inScatteringSize = 0.18f
        }

        // Lightweight Sun Bloom (disabled when near zero to preserve mobile GPU FPS)
        vw.bloomOptions = View.BloomOptions().apply {
            enabled = lit.bloomStrength > 0.02f
            strength = lit.bloomStrength
            resolution = 180
            levels = 3
            threshold = true
        }

        // Update Silhouetted Horizon Hills mesh for outdoor presets (Village Sunset, Daylight, Night Moon)
        if (horizonHillsEntity != 0) {
            sc.removeEntity(horizonHillsEntity)
            eng.destroyEntity(horizonHillsEntity)
            horizonHillsVb?.let { eng.destroyVertexBuffer(it) }
            horizonHillsIb?.let { eng.destroyIndexBuffer(it) }
            horizonHillsMatInst?.let { eng.destroyMaterialInstance(it) }
            horizonHillsEntity = 0
        }
        if (lit.showHorizonHills) {
            val hillsColor = when (skyCfg.preset) {
                com.example.engine.model.SkyEnvironmentPreset.VILLAGE_SUNSET -> 0xFF5A2E4A
                com.example.engine.model.SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 0xFF4A7A68
                com.example.engine.model.SkyEnvironmentPreset.NIGHT_MOON -> 0xFF1A2848
                else -> 0xFF2B3B54
            }
            val hillsMesh = SkyEnvironmentManager.buildHorizonHillsMesh(colorHex = hillsColor)
            val mat = lib.unlitColor
            if (mat != null) {
                val (vb, ib) = buildStaticUnlitBuffers(eng, hillsMesh)
                val mi = mat.createInstance()
                mi.setParameter("tintColor", 1f, 1f, 1f, 1f)
                val ent = EntityManager.get().create()
                RenderableManager.Builder(1)
                    .boundingBox(Box(0f, 3f, 0f, 45f, 12f, 45f))
                    .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib)
                    .material(0, mi)
                    .castShadows(false)
                    .receiveShadows(false)
                    .build(eng, ent)
                sc.addEntity(ent)
                horizonHillsEntity = ent
                horizonHillsVb = vb
                horizonHillsIb = ib
                horizonHillsMatInst = mi
            }
        }
    }

    private fun syncSceneLights(eng: Engine, sc: Scene, cfg: RenderConfig, evaluated: EvaluatedScene) {
        var lightsHash = 17
        var lightCount = 0
        for (node in cfg.scene.nodes) {
            if (lightCount >= 4) break
            val light = node.light ?: continue
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            lightsHash = 31 * lightsHash + node.id.hashCode()
            lightsHash = 31 * lightsHash + light.hashCode()
            lightsHash = 31 * lightsHash + (state.worldMatrix[12] * 100f).toInt()
            lightsHash = 31 * lightsHash + (state.worldMatrix[13] * 100f).toInt()
            lightsHash = 31 * lightsHash + (state.worldMatrix[14] * 100f).toInt()
            lightsHash = 31 * lightsHash + (state.worldMatrix[8] * 100f).toInt()
            lightsHash = 31 * lightsHash + (state.worldMatrix[9] * 100f).toInt()
            lightsHash = 31 * lightsHash + (state.worldMatrix[10] * 100f).toInt()
            lightCount++
        }
        lightsHash = 31 * lightsHash + lightCount
        if (hasSyncedLights && lightsHash == lastLightsHash) return
        hasSyncedLights = true
        lastLightsHash = lightsHash

        for (ent in dynamicLightEntities) {
            sc.removeEntity(ent)
            eng.destroyEntity(ent)
        }
        dynamicLightEntities.clear()

        var added = 0
        for (node in cfg.scene.nodes) {
            if (added >= 4) break
            val light = node.light ?: continue
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            val lin = SkyEnvironmentManager.hexToLinearRgb(light.color)
            val pos = Vec3(state.worldMatrix[12], state.worldMatrix[13], state.worldMatrix[14])
            val ent = EntityManager.get().create()
            when (light.lightType) {
                LightType.POINT -> {
                    LightManager.Builder(LightManager.Type.POINT)
                        .color(lin[0], lin[1], lin[2])
                        .intensity(light.intensity * 160_000f)
                        .position(pos.x, pos.y, pos.z)
                        .falloff(light.range.coerceAtLeast(3f))
                        .build(eng, ent)
                }
                LightType.SPOT -> {
                    val dir = Vec3(-state.worldMatrix[8], -state.worldMatrix[9], -state.worldMatrix[10]).normalized()
                    LightManager.Builder(LightManager.Type.SPOT)
                        .color(lin[0], lin[1], lin[2])
                        .intensity(light.intensity * 220_000f)
                        .position(pos.x, pos.y, pos.z)
                        .direction(dir.x, dir.y, dir.z)
                        .falloff(light.range.coerceAtLeast(3f))
                        .spotLightCone(
                            Math.toRadians(light.spotInnerDeg.toDouble()).toFloat(),
                            Math.toRadians(light.spotOuterDeg.toDouble()).toFloat()
                        )
                        .build(eng, ent)
                }
                LightType.DIRECTIONAL -> {
                    val dir = Vec3(-state.worldMatrix[8], -state.worldMatrix[9], -state.worldMatrix[10]).normalized()
                    LightManager.Builder(LightManager.Type.DIRECTIONAL)
                        .color(lin[0], lin[1], lin[2])
                        .intensity(light.intensity * 55_000f)
                        .direction(dir.x, dir.y, dir.z)
                        .castShadows(false)
                        .build(eng, ent)
                }
            }
            sc.addEntity(ent)
            dynamicLightEntities.add(ent)
            added++
        }
    }

    private fun getOrUpdateMeshRenderable(
        eng: Engine,
        sc: Scene,
        lib: FilamentMaterialLibrary,
        node: SceneNode,
        mesh: MeshData,
        state: EvaluatedNodeState,
        isSelected: Boolean,
        isSkinned: Boolean,
        shadingMode: ShadingMode
    ): FilamentMeshRenderable? {
        val media = if (node.nodeType == NodeType.MEDIA_PLANE) node.mediaPlane else null
        val profile = FilamentMaterialProfile.fromMaterialData(
            node.material,
            hasChromaKey = media != null && media.chromaKeyMode != com.example.engine.model.ChromaKeyMode.NONE
        )
        val targetMaterial = if (media != null) {
            lib.unlitTexturedFade ?: lib.litOpaqueDouble
        } else {
            lib.pickLitBaseMaterial(profile)
        } ?: return null

        var handle = nodeRenderables[node.id]
        val needsRebuild = handle == null ||
            handle.meshVersion != mesh.version ||
            handle.vertexCount != mesh.vertexCount ||
            handle.indexCount != mesh.indices.size ||
            handle.material !== targetMaterial ||
            handle.isDynamicSkinned != isSkinned

        if (needsRebuild) {
            if (handle != null) destroyMeshRenderable(eng, sc, handle)
            handle = createMeshRenderable(eng, mesh, targetMaterial, isSkinned, shadingMode == ShadingMode.WIREFRAME)
            nodeRenderables[node.id] = handle
        }

        // Apply live 4-bone smooth CPU Linear Blend Skinning only when bone pose actually changed
        if (isSkinned && node.skeleton != null) {
            var poseHash = 17
            for (bone in node.skeleton.bones) {
                val r = state.boneRotations[bone.id] ?: bone.poseRotation
                poseHash = 31 * poseHash + (r.x * 100f).toInt()
                poseHash = 31 * poseHash + (r.y * 100f).toInt()
                poseHash = 31 * poseHash + (r.z * 100f).toInt()
            }
            if (!handle.hasUploadedSkin || handle.lastSkinHash != poseHash) {
                val palette = node.skeleton.computeSkinningPalette(state.boneRotations)
                uploadSkinnedPositionsAndTangents(eng, handle, mesh, palette)
                handle.hasUploadedSkin = true
                handle.lastSkinHash = poseHash
            }
        }

        // Apply live MaterialInstance parameters only when material/selection/shading changed
        var matHash = node.material.hashCode()
        matHash = 31 * matHash + (if (mesh.useVertexColors) 1 else 0)
        matHash = 31 * matHash + (if (isSelected) 1 else 0)
        matHash = 31 * matHash + shadingMode.ordinal
        matHash = 31 * matHash + (media?.hashCode() ?: 0)
        if (!handle.hasAppliedMaterial || handle.lastMatHash != matHash) {
            if (media != null) {
                lib.applyMediaPlaneParameters(handle.materialInstance, node.material, media)
            } else {
                val effectiveMat = if (shadingMode == ShadingMode.SOLID) {
                    node.material.copy(texturePath = null, skinPreset = null, roughness = 0.62f, metallic = 0.05f)
                } else {
                    node.material
                }
                lib.applyLitParameters(
                    instance = handle.materialInstance,
                    mat = effectiveMat,
                    useVertexColors = mesh.useVertexColors,
                    isSelected = isSelected
                )
            }
            handle.hasAppliedMaterial = true
            handle.lastMatHash = matHash
        }

        handle.lastFrameUsed = frameCounter
        return handle
    }

    private fun createMeshRenderable(
        eng: Engine,
        mesh: MeshData,
        material: Material,
        isSkinned: Boolean,
        wireframe: Boolean
    ): FilamentMeshRenderable {
        val vc = mesh.vertexCount
        // Buffer 0: Pos (3 floats) + Tangents Quat (4 floats) = 28 bytes/vert (updated per frame if skinned)
        // Buffer 1: UV0 (2 floats) + Color (4 floats RGBA) = 24 bytes/vert (static)
        val vb = VertexBuffer.Builder()
            .bufferCount(2)
            .vertexCount(vc)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .attribute(VertexBuffer.VertexAttribute.UV0, 1, VertexBuffer.AttributeType.FLOAT2, 0, 24)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.FLOAT4, 8, 24)
            .build(eng)

        val buf0 = ByteBuffer.allocateDirect(vc * 28).order(ByteOrder.nativeOrder())
        val buf1 = ByteBuffer.allocateDirect(vc * 24).order(ByteOrder.nativeOrder())
        val quat = FloatArray(4)
        for (i in 0 until vc) {
            val v3 = i * 3
            val nx = mesh.normals.getOrElse(v3) { 0f }
            val ny = mesh.normals.getOrElse(v3 + 1) { 1f }
            val nz = mesh.normals.getOrElse(v3 + 2) { 0f }
            normalToTangentQuat(nx, ny, nz, quat)

            buf0.putFloat(mesh.vertices[v3])
            buf0.putFloat(mesh.vertices[v3 + 1])
            buf0.putFloat(mesh.vertices[v3 + 2])
            buf0.putFloat(quat[0])
            buf0.putFloat(quat[1])
            buf0.putFloat(quat[2])
            buf0.putFloat(quat[3])

            val u2 = i * 2
            buf1.putFloat(mesh.uvs.getOrElse(u2) { 0f })
            buf1.putFloat(mesh.uvs.getOrElse(u2 + 1) { 0f })
            if (mesh.useVertexColors && v3 + 2 < mesh.colors.size) {
                buf1.putFloat(srgbToLinear(mesh.colors[v3]))
                buf1.putFloat(srgbToLinear(mesh.colors[v3 + 1]))
                buf1.putFloat(srgbToLinear(mesh.colors[v3 + 2]))
            } else {
                buf1.putFloat(1f); buf1.putFloat(1f); buf1.putFloat(1f)
            }
            buf1.putFloat(1f)
        }
        buf0.flip()
        buf1.flip()
        vb.setBufferAt(eng, 0, buf0)
        vb.setBufferAt(eng, 1, buf1)

        val ib = IndexBuffer.Builder()
            .indexCount(mesh.indices.size)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(eng)
        val idxBuf = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder())
        for (idx in mesh.indices) idxBuf.putInt(idx)
        idxBuf.flip()
        ib.setBuffer(eng, idxBuf)

        val bounds = mesh.computeLocalBounds()
        val cx = (bounds.min.x + bounds.max.x) * 0.5f
        val cy = (bounds.min.y + bounds.max.y) * 0.5f
        val cz = (bounds.min.z + bounds.max.z) * 0.5f
        val hx = ((bounds.max.x - bounds.min.x) * 0.5f + if (isSkinned) 1.2f else 0.1f).coerceAtLeast(0.25f)
        val hy = ((bounds.max.y - bounds.min.y) * 0.5f + if (isSkinned) 1.2f else 0.1f).coerceAtLeast(0.25f)
        val hz = ((bounds.max.z - bounds.min.z) * 0.5f + if (isSkinned) 1.2f else 0.1f).coerceAtLeast(0.25f)

        val mi = material.createInstance()
        val ent = EntityManager.get().create()
        val primType = if (wireframe) RenderableManager.PrimitiveType.LINES else RenderableManager.PrimitiveType.TRIANGLES
        RenderableManager.Builder(1)
            .boundingBox(Box(cx, cy, cz, hx, hy, hz))
            .geometry(0, primType, vb, ib)
            .material(0, mi)
            .castShadows(true)
            .receiveShadows(true)
            .culling(!isSkinned)
            .build(eng, ent)

        return FilamentMeshRenderable(
            entity = ent,
            vertexBuffer = vb,
            indexBuffer = ib,
            material = material,
            materialInstance = mi,
            meshVersion = mesh.version,
            vertexCount = vc,
            indexCount = mesh.indices.size,
            isDynamicSkinned = isSkinned,
            posTangentBuffer = if (isSkinned) ByteBuffer.allocateDirect(vc * 28).order(ByteOrder.nativeOrder()) else null,
            lastFrameUsed = frameCounter
        )
    }

    private fun uploadSkinnedPositionsAndTangents(
        eng: Engine,
        handle: FilamentMeshRenderable,
        mesh: MeshData,
        palette: FloatArray
    ) {
        val buf = handle.posTangentBuffer ?: return
        buf.clear()
        val vc = mesh.vertexCount
        val verts = mesh.vertices
        val norms = mesh.normals
        val normsSize = norms.size
        val jIdx = mesh.jointIndices
        val jIdxSize = jIdx.size
        val jWgt = mesh.jointWeights
        val jWgtSize = jWgt.size
        val quat = scratchQuat

        for (i in 0 until vc) {
            val v3 = i * 3
            val px = verts[v3]; val py = verts[v3 + 1]; val pz = verts[v3 + 2]
            val nx = if (v3 + 2 < normsSize) norms[v3] else 0f
            val ny = if (v3 + 2 < normsSize) norms[v3 + 1] else 1f
            val nz = if (v3 + 2 < normsSize) norms[v3 + 2] else 0f

            var sx = 0f; var sy = 0f; var sz = 0f
            var snx = 0f; var sny = 0f; var snz = 0f
            val j4 = i * 4
            var wSum = 0f
            if (j4 + 3 < jWgtSize && j4 + 3 < jIdxSize) {
                for (k in 0 until 4) {
                    val w = jWgt[j4 + k]
                    if (w <= 0.0001f) continue
                    val b = jIdx[j4 + k].coerceIn(0, 31)
                    val m = b * 16
                    sx += w * (palette[m] * px + palette[m + 4] * py + palette[m + 8] * pz + palette[m + 12])
                    sy += w * (palette[m + 1] * px + palette[m + 5] * py + palette[m + 9] * pz + palette[m + 13])
                    sz += w * (palette[m + 2] * px + palette[m + 6] * py + palette[m + 10] * pz + palette[m + 14])

                    snx += w * (palette[m] * nx + palette[m + 4] * ny + palette[m + 8] * nz)
                    sny += w * (palette[m + 1] * nx + palette[m + 5] * ny + palette[m + 9] * nz)
                    snz += w * (palette[m + 2] * nx + palette[m + 6] * ny + palette[m + 10] * nz)
                    wSum += w
                }
            }
            if (wSum <= 0.0001f) {
                sx = px; sy = py; sz = pz; snx = nx; sny = ny; snz = nz
            }
            normalToTangentQuat(snx, sny, snz, quat)
            buf.putFloat(sx); buf.putFloat(sy); buf.putFloat(sz)
            buf.putFloat(quat[0]); buf.putFloat(quat[1]); buf.putFloat(quat[2]); buf.putFloat(quat[3])
        }
        buf.flip()
        handle.vertexBuffer.setBufferAt(eng, 0, buf)
    }

    private fun syncProceduralFaceOverlays(
        eng: Engine,
        sc: Scene,
        lib: FilamentMaterialLibrary,
        node: SceneNode,
        state: EvaluatedNodeState,
        activeKeys: MutableSet<String>
    ) {
        val face = state.facialState
        if (face == FacialAnimationState.NEUTRAL && face.blinkAmount < 0.05f && face.mouthOpen < 0.05f) return
        val skel = node.skeleton ?: return
        val headBone = skel.bones.firstOrNull { it.id.contains("head", ignoreCase = true) } ?: return
        val boneMats = skel.computeBoneWorldMatrices(state.boneRotations)
        val headLocal = boneMats[headBone.id] ?: return
        val headWorld = Math3D.multiply(state.worldMatrix, headLocal)
        val mat = lib.litOpaqueDouble ?: return
        val tm = eng.transformManager

        fun placePart(key: String, localOffset: Vec3, scale: Vec3, colorHex: Long) {
            val fullKey = "${node.id}_$key"
            activeKeys.add(fullKey)
            val handle = facialRenderables.getOrPut(fullKey) {
                createMeshRenderable(eng, faceCubeMesh, mat, isSkinned = false, wireframe = false)
            }
            val colorHash = colorHex.hashCode()
            if (!handle.hasAppliedMaterial || handle.lastMatHash != colorHash) {
                lib.applyLitParameters(
                    instance = handle.materialInstance,
                    mat = com.example.engine.model.MaterialData(
                        baseColor = colorHex,
                        roughness = 0.65f,
                        metallic = 0.02f
                    ),
                    useVertexColors = false,
                    isSelected = false
                )
                handle.hasAppliedMaterial = true
                handle.lastMatHash = colorHash
            }
            if (!handle.inScene) {
                sc.addEntity(handle.entity)
                handle.inScene = true
            }
            val partLocal = Math3D.createTrsMatrix(localOffset, Vec3.ZERO, scale)
            val partWorld = Math3D.multiply(headWorld, partLocal)
            val ti = tm.getInstance(handle.entity)
            if (ti != 0) tm.setTransform(ti, partWorld)
        }

        // Animated Eyeblink lids
        if (face.blinkAmount > 0.08f) {
            val lidH = 0.015f + face.blinkAmount * 0.042f
            placePart("lidL", Vec3(-0.048f, 0.145f, 0.125f), Vec3(0.055f, lidH, 0.025f), 0xFFD99F78)
            placePart("lidR", Vec3(0.048f, 0.145f, 0.125f), Vec3(0.055f, lidH, 0.025f), 0xFFD99F78)
        }
        // Animated Speaking / Expressive Mouth cavity
        if (face.mouthOpen > 0.05f) {
            val mw = 0.045f + face.mouthWidth * 0.045f
            val mh = 0.014f + face.mouthOpen * 0.052f
            placePart("mouth", Vec3(0f, 0.068f, 0.124f), Vec3(mw, mh, 0.022f), 0xFF280E14)
        }
        // Animated Eyebrows (raised/furrowed)
        val browY = 0.185f + face.browRaise * 0.022f
        placePart("browL", Vec3(-0.048f, browY, 0.126f), Vec3(0.054f, 0.014f, 0.018f), 0xFF1E1410)
        placePart("browR", Vec3(0.048f, browY, 0.126f), Vec3(0.054f, 0.014f, 0.018f), 0xFF1E1410)
    }

    private fun buildStudioFloorGrid(eng: Engine, sc: Scene, lib: FilamentMaterialLibrary) {
        val mat = lib.unlitColor ?: return
        val lines = ArrayList<Float>()
        fun addLine(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float) {
            lines.add(x0); lines.add(y0); lines.add(z0); lines.add(r); lines.add(g); lines.add(b)
            lines.add(x1); lines.add(y1); lines.add(z1); lines.add(r); lines.add(g); lines.add(b)
        }
        val half = 16
        for (i in -half..half) {
            val f = i.toFloat()
            val isMajor = i % 4 == 0
            val c = if (isMajor) 0.24f else 0.12f
            if (i != 0) {
                addLine(f, 0.002f, -half.toFloat(), f, 0.002f, half.toFloat(), c, c * 1.05f, c * 1.18f)
                addLine(-half.toFloat(), 0.002f, f, half.toFloat(), 0.002f, f, c, c * 1.05f, c * 1.18f)
            }
        }
        // Crisp X (red), Y (green), Z (blue) origin axes
        addLine(-half.toFloat(), 0.004f, 0f, half.toFloat(), 0.004f, 0f, 0.92f, 0.22f, 0.24f)
        addLine(0f, 0.004f, -half.toFloat(), 0f, 0.004f, half.toFloat(), 0.22f, 0.52f, 0.98f)
        addLine(0f, 0.004f, 0f, 0f, 3.0f, 0f, 0.22f, 0.88f, 0.42f)

        val vertCount = lines.size / 6
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(eng)
        val buf = ByteBuffer.allocateDirect(vertCount * 28).order(ByteOrder.nativeOrder())
        for (i in 0 until vertCount) {
            val base = i * 6
            buf.putFloat(lines[base]); buf.putFloat(lines[base + 1]); buf.putFloat(lines[base + 2])
            buf.putFloat(lines[base + 3]); buf.putFloat(lines[base + 4]); buf.putFloat(lines[base + 5]); buf.putFloat(1f)
        }
        buf.flip()
        vb.setBufferAt(eng, 0, buf)

        val ib = IndexBuffer.Builder()
            .indexCount(vertCount)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(eng)
        val idxBuf = ByteBuffer.allocateDirect(vertCount * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until vertCount) idxBuf.putInt(i)
        idxBuf.flip()
        ib.setBuffer(eng, idxBuf)

        val mi = mat.createInstance()
        mi.setParameter("tintColor", 1f, 1f, 1f, 1f)
        val ent = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 20f, 4f, 20f))
            .geometry(0, RenderableManager.PrimitiveType.LINES, vb, ib)
            .material(0, mi)
            .castShadows(false)
            .receiveShadows(false)
            .build(eng, ent)
        sc.addEntity(ent)
        gridEntity = ent
        gridVb = vb
        gridIb = ib
        gridMatInst = mi
        gridInScene = true
    }

    private fun buildOverlayLineRenderable(eng: Engine, sc: Scene, lib: FilamentMaterialLibrary) {
        val mat = lib.unlitColor ?: return
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(maxOverlayLineVerts)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(eng)
        val ib = IndexBuffer.Builder()
            .indexCount(maxOverlayLineVerts)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(eng)
        val idxBuf = ByteBuffer.allocateDirect(maxOverlayLineVerts * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until maxOverlayLineVerts) idxBuf.putInt(i)
        idxBuf.flip()
        ib.setBuffer(eng, idxBuf)

        val mi = mat.createInstance()
        mi.setParameter("tintColor", 1f, 1f, 1f, 1f)
        val ent = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, 60f, 60f, 60f))
            .geometry(0, RenderableManager.PrimitiveType.LINES, vb, ib)
            .material(0, mi)
            .castShadows(false)
            .receiveShadows(false)
            .culling(false)
            .build(eng, ent)
        overlayLineEntity = ent
        overlayLineVb = vb
        overlayLineIb = ib
        overlayLineMatInst = mi
    }

    private fun updateOverlayGizmoLines(eng: Engine, sc: Scene, cfg: RenderConfig, evaluated: EvaluatedScene) {
        val vb = overlayLineVb ?: return
        val ent = overlayLineEntity
        if (ent == 0) return

        val selNode = cfg.selectedNodeId?.let { id -> cfg.scene.nodes.firstOrNull { it.id == id } }
        val selState = selNode?.let { evaluated.nodeStates[it.id] }

        // Skip rebuilding & uploading 115 KB overlay buffer when gizmo state hasn't changed
        var ovHash = 17
        ovHash = 31 * ovHash + (if (cfg.showGizmo) 1 else 0)
        ovHash = 31 * ovHash + cfg.transformTool.ordinal
        ovHash = 31 * ovHash + cfg.editorMode.ordinal
        ovHash = 31 * ovHash + (if (cfg.showSkeleton) 1 else 0)
        ovHash = 31 * ovHash + (if (cfg.ikEnabled) 1 else 0)
        ovHash = 31 * ovHash + (cfg.selectedNodeId?.hashCode() ?: 0)
        ovHash = 31 * ovHash + (cfg.selectedBoneId?.hashCode() ?: 0)
        ovHash = 31 * ovHash + (cfg.selectedIkLimb?.ordinal ?: -1)
        if (selState != null) {
            ovHash = 31 * ovHash + (selState.worldMatrix[12] * 100f).toInt()
            ovHash = 31 * ovHash + (selState.worldMatrix[13] * 100f).toInt()
            ovHash = 31 * ovHash + (selState.worldMatrix[14] * 100f).toInt()
            if (selNode.skeleton != null && (cfg.editorMode == EditorMode.POSE || cfg.showSkeleton)) {
                for (b in selNode.skeleton.bones) {
                    val r = selState.boneRotations[b.id] ?: b.poseRotation
                    ovHash = 31 * ovHash + (r.x * 50f).toInt()
                    ovHash = 31 * ovHash + (r.y * 50f).toInt()
                    ovHash = 31 * ovHash + (r.z * 50f).toInt()
                }
            }
        }
        if (hasSyncedOverlay && ovHash == lastOverlayHash) {
            if (!overlayInScene && selNode != null && selState != null) {
                sc.addEntity(ent)
                overlayInScene = true
            }
            return
        }
        hasSyncedOverlay = true
        lastOverlayHash = ovHash

        val verts = overlayVertsScratch
        var vCount = 0
        fun addSeg(a: Vec3, b: Vec3, r: Float, g: Float, bl: Float) {
            if (vCount + 2 > maxOverlayLineVerts) return
            var o = vCount * 7
            verts[o++] = a.x; verts[o++] = a.y; verts[o++] = a.z
            verts[o++] = r; verts[o++] = g; verts[o++] = bl; verts[o++] = 1f
            verts[o++] = b.x; verts[o++] = b.y; verts[o++] = b.z
            verts[o++] = r; verts[o++] = g; verts[o++] = bl; verts[o] = 1f
            vCount += 2
        }

        fun addDiamond(center: Vec3, radius: Float, r: Float, g: Float, bl: Float) {
            val px = center + Vec3(radius, 0f, 0f); val nx = center - Vec3(radius, 0f, 0f)
            val py = center + Vec3(0f, radius, 0f); val ny = center - Vec3(0f, radius, 0f)
            val pz = center + Vec3(0f, 0f, radius); val nz = center - Vec3(0f, 0f, radius)
            addSeg(py, px, r, g, bl); addSeg(py, nx, r, g, bl); addSeg(py, pz, r, g, bl); addSeg(py, nz, r, g, bl)
            addSeg(ny, px, r, g, bl); addSeg(ny, nx, r, g, bl); addSeg(ny, pz, r, g, bl); addSeg(ny, nz, r, g, bl)
            addSeg(px, pz, r, g, bl); addSeg(pz, nx, r, g, bl); addSeg(nx, nz, r, g, bl); addSeg(nz, px, r, g, bl)
        }

        fun addArc(center: Vec3, radius: Float, axis: Int, r: Float, g: Float, bl: Float) {
            val steps = 20
            var prev: Vec3? = null
            for (i in 0..steps) {
                val t = (i.toFloat() / steps) * (PI.toFloat() * 1.35f)
                val c = cos(t) * radius
                val s = sin(t) * radius
                val pt = when (axis) {
                    0 -> center + Vec3(0f, c, s)
                    1 -> center + Vec3(c, 0f, s)
                    else -> center + Vec3(c, s, 0f)
                }
                if (prev != null) addSeg(prev, pt, r, g, bl)
                prev = pt
            }
        }

        // 1. Move / Rotate / Scale 3D Viewport Gizmos around selected node
        if (cfg.showGizmo && selNode != null && selState != null) {
            val origin = Vec3(selState.worldMatrix[12], selState.worldMatrix[13], selState.worldMatrix[14])
            val len = 0.95f
            when (cfg.transformTool) {
                TransformTool.MOVE -> {
                    val xEnd = origin + Vec3(len, 0f, 0f)
                    val yEnd = origin + Vec3(0f, len, 0f)
                    val zEnd = origin + Vec3(0f, 0f, len)
                    addSeg(origin, xEnd, 1f, 0.25f, 0.25f)
                    addSeg(xEnd, xEnd + Vec3(-0.14f, 0.06f, 0f), 1f, 0.25f, 0.25f)
                    addSeg(xEnd, xEnd + Vec3(-0.14f, -0.06f, 0f), 1f, 0.25f, 0.25f)
                    addSeg(origin, yEnd, 0.25f, 0.95f, 0.38f)
                    addSeg(yEnd, yEnd + Vec3(0.06f, -0.14f, 0f), 0.25f, 0.95f, 0.38f)
                    addSeg(yEnd, yEnd + Vec3(-0.06f, -0.14f, 0f), 0.25f, 0.95f, 0.38f)
                    addSeg(origin, zEnd, 0.28f, 0.62f, 1f)
                    addSeg(zEnd, zEnd + Vec3(0.06f, 0f, -0.14f), 0.28f, 0.62f, 1f)
                    addSeg(zEnd, zEnd + Vec3(-0.06f, 0f, -0.14f), 0.28f, 0.62f, 1f)
                }
                TransformTool.ROTATE -> {
                    addArc(origin, 0.85f, 0, 1f, 0.25f, 0.25f)
                    addArc(origin, 0.85f, 1, 0.25f, 0.95f, 0.38f)
                    addArc(origin, 0.85f, 2, 0.28f, 0.62f, 1f)
                }
                TransformTool.SCALE -> {
                    val xEnd = origin + Vec3(len, 0f, 0f)
                    val yEnd = origin + Vec3(0f, len, 0f)
                    val zEnd = origin + Vec3(0f, 0f, len)
                    addSeg(origin, xEnd, 1f, 0.25f, 0.25f); addDiamond(xEnd, 0.08f, 1f, 0.25f, 0.25f)
                    addSeg(origin, yEnd, 0.25f, 0.95f, 0.38f); addDiamond(yEnd, 0.08f, 0.25f, 0.95f, 0.38f)
                    addSeg(origin, zEnd, 0.28f, 0.62f, 1f); addDiamond(zEnd, 0.08f, 0.28f, 0.62f, 1f)
                }
                TransformTool.SELECT -> Unit
            }

            // 2. Rigging / Character Handles: white joint dots, white ground root-ring, Eye Look-At icon
            if (selNode.skeleton != null && (cfg.editorMode == EditorMode.POSE || cfg.showSkeleton)) {
                val joints = selNode.skeleton.computeWorldJointPositions(selState.boneRotations)
                for (bone in selNode.skeleton.bones) {
                    val (lh, lt) = joints[bone.id] ?: continue
                    val wh = Math3D.transformPoint(selState.worldMatrix, lh)
                    val wt = Math3D.transformPoint(selState.worldMatrix, lt)
                    val isSelBone = bone.id == cfg.selectedBoneId
                    val cr = if (isSelBone) 1f else 0.92f
                    val cg = if (isSelBone) 0.72f else 0.96f
                    val cb = if (isSelBone) 0.18f else 1f
                    addSeg(wh, wt, cr, cg, cb)
                    // Floating white joint control dot at head/shoulders/elbows/wrists/hips/knees/ankles
                    addDiamond(wh, if (isSelBone) 0.055f else 0.038f, 1f, 1f, 1f)
                }
                // Ground Root-Ring (clean white circle under feet)
                val ringSteps = 28
                val ringR = 0.48f
                var prevPt: Vec3? = null
                for (i in 0..ringSteps) {
                    val a = (i.toFloat() / ringSteps) * (2f * PI.toFloat())
                    val pt = Vec3(origin.x + cos(a) * ringR, origin.y + 0.02f, origin.z + sin(a) * ringR)
                    if (prevPt != null) addSeg(prevPt, pt, 1f, 1f, 1f)
                    prevPt = pt
                }
                // Floating Eye Look-At target diamond + sightline
                val eyeOrigin = origin + Vec3(0f, 1.62f, 0.15f)
                val eyeTarget = origin + Vec3(0f, 1.62f, 0.95f)
                addSeg(eyeOrigin, eyeTarget, 0.28f, 0.85f, 1f)
                addDiamond(eyeTarget, 0.085f, 0.28f, 0.85f, 1f)

                // IK Limbs active diamonds
                if (cfg.ikEnabled) {
                    val ikHandles = IkSolver.computeIkHandleWorldPositions(selNode.skeleton, selState.worldMatrix, selState.boneRotations)
                    for ((limb, pos) in ikHandles) {
                        val active = limb == cfg.selectedIkLimb
                        addDiamond(pos, if (active) 0.095f else 0.068f, if (active) 1f else 0.18f, if (active) 0.78f else 0.85f, if (active) 0.15f else 1f)
                    }
                }
            }
        }

        if (vCount == 0) {
            if (overlayInScene) {
                sc.removeEntity(ent)
                overlayInScene = false
            }
            return
        }
        val buf = overlayByteBuf
        buf.clear()
        for (i in 0 until vCount * 7) buf.putFloat(verts[i])
        // Zero-pad remaining line pairs at origin so unused segments are degenerate
        val rem = (maxOverlayLineVerts - vCount) * 7
        for (i in 0 until rem) buf.putFloat(0f)
        buf.flip()
        vb.setBufferAt(eng, 0, buf)
        if (!overlayInScene) {
            sc.addEntity(ent)
            overlayInScene = true
        }
    }

    private fun buildStaticUnlitBuffers(eng: Engine, mesh: MeshData): Pair<VertexBuffer, IndexBuffer> {
        val vc = mesh.vertexCount
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vc)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(eng)
        val buf = ByteBuffer.allocateDirect(vc * 28).order(ByteOrder.nativeOrder())
        for (i in 0 until vc) {
            val v3 = i * 3
            buf.putFloat(mesh.vertices[v3]); buf.putFloat(mesh.vertices[v3 + 1]); buf.putFloat(mesh.vertices[v3 + 2])
            buf.putFloat(srgbToLinear(mesh.colors.getOrElse(v3) { 1f }))
            buf.putFloat(srgbToLinear(mesh.colors.getOrElse(v3 + 1) { 1f }))
            buf.putFloat(srgbToLinear(mesh.colors.getOrElse(v3 + 2) { 1f }))
            buf.putFloat(1f)
        }
        buf.flip()
        vb.setBufferAt(eng, 0, buf)
        val ib = IndexBuffer.Builder().indexCount(mesh.indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(eng)
        val idxBuf = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder())
        for (idx in mesh.indices) idxBuf.putInt(idx)
        idxBuf.flip()
        ib.setBuffer(eng, idxBuf)
        return vb to ib
    }

    private fun computeBillboardWorldMatrix(worldMat: FloatArray, camPos: Vec3): FloatArray {
        val pos = Vec3(worldMat[12], worldMat[13], worldMat[14])
        val sx = Vec3(worldMat[0], worldMat[1], worldMat[2]).length().coerceAtLeast(0.01f)
        val sy = Vec3(worldMat[4], worldMat[5], worldMat[6]).length().coerceAtLeast(0.01f)
        val sz = Vec3(worldMat[8], worldMat[9], worldMat[10]).length().coerceAtLeast(0.01f)
        val forward = (camPos - pos).normalized()
        val right = Vec3(0f, 1f, 0f).cross(forward).normalized()
        val up = forward.cross(right).normalized()
        return floatArrayOf(
            right.x * sx, right.y * sx, right.z * sx, 0f,
            up.x * sy, up.y * sy, up.z * sy, 0f,
            forward.x * sz, forward.y * sz, forward.z * sz, 0f,
            pos.x, pos.y, pos.z, 1f
        )
    }

    private fun destroyMeshRenderable(eng: Engine, sc: Scene, handle: FilamentMeshRenderable) {
        sc.removeEntity(handle.entity)
        runCatching { eng.destroyEntity(handle.entity) }
        runCatching { eng.destroyVertexBuffer(handle.vertexBuffer) }
        runCatching { eng.destroyIndexBuffer(handle.indexBuffer) }
        runCatching { eng.destroyMaterialInstance(handle.materialInstance) }
    }

    private fun normalToTangentQuat(nxIn: Float, nyIn: Float, nzIn: Float, out: FloatArray) {
        val len = sqrt(nxIn * nxIn + nyIn * nyIn + nzIn * nzIn).coerceAtLeast(1e-5f)
        val nx = nxIn / len; val ny = nyIn / len; val nz = nzIn / len
        // Build orthonormal TBN frame (T, B, N) and convert to unit quaternion (x, y, z, w) for Filament TANGENTS
        val upX = if (kotlin.math.abs(ny) < 0.99f) 0f else 1f
        val upY = if (kotlin.math.abs(ny) < 0.99f) 1f else 0f
        val upZ = 0f
        var tx = upY * nz - upZ * ny
        var ty = upZ * nx - upX * nz
        var tz = upX * ny - upY * nx
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
        tx /= tLen; ty /= tLen; tz /= tLen
        val bx = ny * tz - nz * ty
        val by = nz * tx - nx * tz
        val bz = nx * ty - ny * tx

        // 3x3 rotation matrix columns = (T, B, N) -> quaternion
        val trace = tx + by + nz
        if (trace > 0f) {
            val s = 0.5f / sqrt(trace + 1f)
            out[3] = 0.25f / s
            out[0] = (bz - ny) * s
            out[1] = (nx - tz) * s
            out[2] = (ty - bx) * s
        } else if (tx > by && tx > nz) {
            val s = 2f * sqrt((1f + tx - by - nz).coerceAtLeast(1e-6f))
            out[3] = (bz - ny) / s
            out[0] = 0.25f * s
            out[1] = (bx + ty) / s
            out[2] = (nx + tz) / s
        } else if (by > nz) {
            val s = 2f * sqrt((1f + by - tx - nz).coerceAtLeast(1e-6f))
            out[3] = (nx - tz) / s
            out[0] = (bx + ty) / s
            out[1] = 0.25f * s
            out[2] = (ny + bz) / s
        } else {
            val s = 2f * sqrt((1f + nz - tx - by).coerceAtLeast(1e-6f))
            out[3] = (ty - bx) / s
            out[0] = (nx + tz) / s
            out[1] = (ny + bz) / s
            out[2] = 0.25f * s
        }
        val qLen = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2] + out[3] * out[3]).coerceAtLeast(1e-5f)
        out[0] /= qLen; out[1] /= qLen; out[2] /= qLen; out[3] /= qLen
        // Filament TANGENTS encodes bitangent handedness in sign(w): canonicalize w >= 0 for right-handed frames
        if (out[3] < 0f) {
            out[0] = -out[0]
            out[1] = -out[1]
            out[2] = -out[2]
            out[3] = -out[3]
        }
    }

    private fun srgbToLinear(c: Float): Float {
        val clamped = c.coerceIn(0f, 1f)
        return clamped * clamped // Fast accurate approximation for vertex colors
    }

    override fun pickGizmoAxisAtScreenPoint(touchX: Float, touchY: Float): GizmoAxisHit =
        picker.pickGizmoAxisAtScreenPoint(config, touchX, touchY)

    override fun pickIkHandleAtScreenPoint(touchX: Float, touchY: Float): Pair<String, IkLimb>? =
        picker.pickIkHandleAtScreenPoint(config, touchX, touchY)

    override fun getIkHandleWorldPos(nodeId: String, limb: IkLimb): Vec3? =
        picker.getIkHandleWorldPos(config, nodeId, limb)

    override fun pickAtScreenPoint(touchX: Float, touchY: Float): Pair<String?, String?> =
        picker.pickAtScreenPoint(config, touchX, touchY)

    override fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY)

    override fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectAxisDragDelta(anchorWorld, axis, deltaX, deltaY)

    override fun release() {
        detachFromSurfaceView()
        val eng = engine ?: return
        val sc = scene
        if (sc != null) {
            nodeRenderables.values.forEach { destroyMeshRenderable(eng, sc, it) }
            facialRenderables.values.forEach { destroyMeshRenderable(eng, sc, it) }
            dynamicLightEntities.forEach {
                sc.removeEntity(it)
                runCatching { eng.destroyEntity(it) }
            }
            if (sunLightEntity != 0) { sc.removeEntity(sunLightEntity); runCatching { eng.destroyEntity(sunLightEntity) } }
            if (rimLightEntity != 0) { sc.removeEntity(rimLightEntity); runCatching { eng.destroyEntity(rimLightEntity) } }
            if (gridEntity != 0) { sc.removeEntity(gridEntity); runCatching { eng.destroyEntity(gridEntity) } }
            if (overlayLineEntity != 0) { sc.removeEntity(overlayLineEntity); runCatching { eng.destroyEntity(overlayLineEntity) } }
            if (horizonHillsEntity != 0) { sc.removeEntity(horizonHillsEntity); runCatching { eng.destroyEntity(horizonHillsEntity) } }
        }
        nodeRenderables.clear()
        facialRenderables.clear()
        dynamicLightEntities.clear()

        gridVb?.let { runCatching { eng.destroyVertexBuffer(it) } }
        gridIb?.let { runCatching { eng.destroyIndexBuffer(it) } }
        gridMatInst?.let { runCatching { eng.destroyMaterialInstance(it) } }
        overlayLineVb?.let { runCatching { eng.destroyVertexBuffer(it) } }
        overlayLineIb?.let { runCatching { eng.destroyIndexBuffer(it) } }
        overlayLineMatInst?.let { runCatching { eng.destroyMaterialInstance(it) } }
        horizonHillsVb?.let { runCatching { eng.destroyVertexBuffer(it) } }
        horizonHillsIb?.let { runCatching { eng.destroyIndexBuffer(it) } }
        horizonHillsMatInst?.let { runCatching { eng.destroyMaterialInstance(it) } }

        indirectLight?.let { runCatching { eng.destroyIndirectLight(it) } }
        skybox?.let { runCatching { eng.destroySkybox(it) } }
        colorGrading?.let { runCatching { eng.destroyColorGrading(it) } }
        materialLib?.destroy()
        view?.let { runCatching { eng.destroyView(it) } }
        scene?.let { runCatching { eng.destroyScene(it) } }
        renderer?.let { runCatching { eng.destroyRenderer(it) } }
        if (cameraEntity != 0) runCatching { eng.destroyCameraComponent(cameraEntity); eng.destroyEntity(cameraEntity) }
        runCatching { eng.destroy() }

        engine = null
        renderer = null
        scene = null
        view = null
        camera = null
        cameraEntity = 0
        sunLightEntity = 0
        rimLightEntity = 0
        gridEntity = 0
        overlayLineEntity = 0
        horizonHillsEntity = 0
        materialLib = null
        indirectLight = null
        skybox = null
        colorGrading = null
        lastAppliedSkyConfig = null
        gridInScene = false
        overlayInScene = false
        hasSyncedLights = false
        lastLightsHash = 0
        hasSyncedOverlay = false
        lastOverlayHash = 0
        lastEvalSceneRef = null
        lastEvalFrame = Float.NaN
        lastEvaluatedScene = null
    }
}
