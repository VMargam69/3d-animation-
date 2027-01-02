package com.example.engine.filament

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoBasis
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.IkLimb
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.google.android.filament.android.UiHelper
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure, unit-testable adaptive frame pacer for cool 60 FPS battery-friendly rendering on
 * 90Hz / 120Hz phones (`google/filament#7539`).
 *
 * - Active (playing, turntable, gestures, sculpting, or within [activeWindowMs] of interaction
 *   or scene change): caps cleanly to **60 FPS** (`16_000_000L` ns minimum interval).
 * - Idle (static viewport beyond [activeWindowMs]): throttles smoothly to **~15 FPS**
 *   (`66_000_000L` ns minimum interval) and wakes instantaneously on the next touch or update.
 */
class FilamentFramePacer(
    val activeWindowMs: Long = 600L,
    val activeMinIntervalNs: Long = 16_000_000L,
    val idleMinIntervalNs: Long = 66_000_000L
) {
    private val activeWindowNs: Long = activeWindowMs * 1_000_000L
    private val lastActiveNs = AtomicLong(0L)
    private val lastRenderedNs = AtomicLong(0L)

    fun markActive(nowNs: Long) {
        lastActiveNs.set(nowNs)
    }

    fun isInActiveWindow(nowNs: Long, forceActive: Boolean = false): Boolean {
        if (forceActive) return true
        val prev = lastActiveNs.get()
        if (prev == 0L) return true
        val elapsed = nowNs - prev
        return elapsed < 0L || elapsed <= activeWindowNs
    }

    fun shouldRenderFrame(nowNs: Long, forceActive: Boolean = false): Boolean {
        val prevRender = lastRenderedNs.get()
        if (prevRender == 0L) return true
        val minInterval = if (isInActiveWindow(nowNs, forceActive)) {
            activeMinIntervalNs
        } else {
            idleMinIntervalNs
        }
        val elapsed = nowNs - prevRender
        return elapsed < 0L || elapsed >= minInterval
    }

    fun recordFrameRendered(nowNs: Long) {
        lastRenderedNs.set(nowNs)
    }

    fun reset() {
        lastActiveNs.set(0L)
        lastRenderedNs.set(0L)
    }
}

/**
 * Pure Google Filament 1.82.0 Main Viewport backed by a single default Z-order [SurfaceView]
 * (never TextureView), [UiHelper], and [Choreographer.FrameCallback].
 *
 * Includes all 4 community production hardenings:
 * - Screen-switch SurfaceView detach race guard (`#4724`)
 * - Zero `DisplayHelper` background NPEs (`#9352`)
 * - Adaptive 60 FPS active / ~15 FPS idle pacing on 90Hz/120Hz phones (`#7539`)
 * - Headless Robolectric JVM Compose placeholder when native Filament libraries are absent
 */
/**
 * Attaches a waiting [Surface] only when the Filament [Engine] is already initialized and the
 * surface is valid. Shared between `onNativeWindowChanged` and `DisposableEffect` init so a
 * surface delivered before `controller.initialize()` completes never leaves `swapChain == null`.
 */
internal fun <T : Any> attachPendingSurfaceIfReady(
    pendingSurface: T?,
    isInitialized: Boolean,
    isValidSurface: (T) -> Boolean,
    attach: (T) -> Unit
): Boolean {
    if (!isInitialized || pendingSurface == null || !isValidSurface(pendingSurface)) {
        return false
    }
    attach(pendingSurface)
    return true
}

/**
 * Computes a world-space unit normal from the hit triangle of [mesh] transformed by [worldMatrix].
 * Falls back cleanly to `(0, 1, 0)` on invalid indices or degenerate triangles.
 */
internal fun computeWorldHitNormal(
    mesh: com.example.engine.model.MeshData?,
    triIndex: Int,
    worldMatrix: FloatArray
): Vec3 {
    val fallback = Vec3(0f, 1f, 0f)
    if (mesh == null || triIndex < 0 || worldMatrix.size < 16) return fallback
    val base = triIndex * 3
    if (base + 2 >= mesh.indices.size) return fallback
    val i0 = mesh.indices[base]; val i1 = mesh.indices[base + 1]; val i2 = mesh.indices[base + 2]
    val vCount = mesh.vertexCount
    if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) return fallback
    val v = mesh.vertices
    val p0 = Vec3(v[i0 * 3], v[i0 * 3 + 1], v[i0 * 3 + 2])
    val p1 = Vec3(v[i1 * 3], v[i1 * 3 + 1], v[i1 * 3 + 2])
    val p2 = Vec3(v[i2 * 3], v[i2 * 3 + 1], v[i2 * 3 + 2])
    val localN = (p1 - p0).cross(p2 - p0)
    val lenSq = localN.x * localN.x + localN.y * localN.y + localN.z * localN.z
    if (!lenSq.isFinite() || lenSq < 1e-10f) return fallback
    val wx = worldMatrix[0] * localN.x + worldMatrix[4] * localN.y + worldMatrix[8] * localN.z
    val wy = worldMatrix[1] * localN.x + worldMatrix[5] * localN.y + worldMatrix[9] * localN.z
    val wz = worldMatrix[2] * localN.x + worldMatrix[6] * localN.y + worldMatrix[10] * localN.z
    val wLen = kotlin.math.sqrt(wx * wx + wy * wy + wz * wz)
    if (!wLen.isFinite() || wLen < 1e-6f) return fallback
    return Vec3(wx / wLen, wy / wLen, wz / wLen)
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun FilamentViewportSurface(
    renderConfig: RenderConfig,
    isPlaying: Boolean,
    onOrbit: (deltaYaw: Float, deltaPitch: Float) -> Unit,
    onPan: (normDeltaX: Float, normDeltaY: Float) -> Unit,
    onZoom: (factor: Float) -> Unit,
    onCommitCamera: ((ViewportCameraState) -> Unit)? = null,
    onSelectNodeOrBone: (nodeId: String?, boneId: String?) -> Unit,
    onSelectIkLimb: (nodeId: String, limb: IkLimb) -> Unit = { _, _ -> },
    onDragIkHandle: (nodeId: String, limb: IkLimb, worldTarget: Vec3) -> Unit = { _, _, _ -> },
    onDragGizmo: (axis: GizmoAxisHit, tool: TransformTool, worldDelta: Vec3, dpDx: Float, dpDy: Float, rotateAngleDeg: Float) -> Unit = { _, _, _, _, _, _ -> },
    onActiveDragAxisChanged: (GizmoAxisHit) -> Unit = {},
    onBeginGestureUndo: () -> Unit = {},
    onPaintWeightStroke: (localHit: Vec3, dragDir: Vec3, strokeStart: Vec3) -> Unit = { _, _, _ -> },
    onPaintTextureStroke: (localHit: Vec3, triIndex: Int, u: Float, v: Float, isStrokeStart: Boolean) -> Unit = { _, _, _, _, _ -> },
    onBeginSculptStroke: () -> Unit = {},
    onSculptDrag: (hitLocalPos: Vec3, deltaLocal: Vec3) -> Unit = { _, _ -> },
    onEndSculptStroke: () -> Unit = {},
    onSculptRingScreenPos: (screenX: Float, screenY: Float, visible: Boolean) -> Unit = { _, _, _ -> },
    onDoubleTapFocus: () -> Unit,
    onGestureHintChanged: (String?) -> Unit = {},
    playbackFrameFlow: StateFlow<Float>? = null,
    modifier: Modifier = Modifier
) {
    // Headless Robolectric JVM test placeholder when Filament native .so libraries are unavailable
    if (!FilamentEngineController.hasFilamentNative) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("viewport_3d_surface")
        )
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestOrbit by rememberUpdatedState(onOrbit)
    val latestPan by rememberUpdatedState(onPan)
    val latestZoom by rememberUpdatedState(onZoom)
    val latestCommitCamera by rememberUpdatedState(onCommitCamera)
    val latestSelect by rememberUpdatedState(onSelectNodeOrBone)
    val latestSelectIk by rememberUpdatedState(onSelectIkLimb)
    val latestDragIk by rememberUpdatedState(onDragIkHandle)
    val latestDragGizmo by rememberUpdatedState(onDragGizmo)
    val latestActiveAxis by rememberUpdatedState(onActiveDragAxisChanged)
    val latestBeginUndo by rememberUpdatedState(onBeginGestureUndo)
    val latestPaintWeight by rememberUpdatedState(onPaintWeightStroke)
    val latestPaintTexture by rememberUpdatedState(onPaintTextureStroke)
    val latestBeginSculpt by rememberUpdatedState(onBeginSculptStroke)
    val latestSculptDrag by rememberUpdatedState(onSculptDrag)
    val latestEndSculpt by rememberUpdatedState(onEndSculptStroke)
    val latestSculptRing by rememberUpdatedState(onSculptRingScreenPos)
    val latestDoubleTap by rememberUpdatedState(onDoubleTapFocus)
    val latestGestureHint by rememberUpdatedState(onGestureHintChanged)
    val latestConfig by rememberUpdatedState(renderConfig)
    val latestPlaying by rememberUpdatedState(isPlaying)

    val controller = remember { FilamentEngineController() }
    val envManager = remember { FilamentEnvironmentManager() }
    val matLibrary = remember { FilamentMaterialLibrary(context.applicationContext) }
    val sceneSync = remember { FilamentSceneSync() }
    val particleRenderer = remember { FilamentParticleRenderer() }
    val facialRenderer = remember { FilamentFacialOverlayRenderer() }
    val videoFrameProvider = remember { FilamentVideoFrameProvider(context.applicationContext) }
    val overlayRenderer = remember { FilamentOverlayRenderer() }
    val gpuPicker = remember { FilamentGpuPicker() }
    val pipController = remember { FilamentCameraPipController() }
    val picker = remember { SceneViewportPicker() }
    val framePacer = remember { FilamentFramePacer() }
    val uiHelper = remember { UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK) }

    val choreographer = remember { Choreographer.getInstance() }
    val isResumed = remember { AtomicBoolean(false) }
    val isDestroyed = remember { AtomicBoolean(false) }
    val isCameraGestureActive = remember { AtomicBoolean(false) }
    val liveCameraOverride = remember { AtomicReference<ViewportCameraState?>(null) }
    val lastAppliedConfigCamera = remember { AtomicReference<ViewportCameraState?>(null) }
    val activeDragAxisRef = remember { AtomicReference(GizmoAxisHit.NONE) }
    val pendingSurfaceRef = remember { AtomicReference<Surface?>(null) }
    val lastGizmoLabelsEmpty = remember { AtomicBoolean(true) }
    val viewportSize = remember { intArrayOf(1, 1) }

    val fpsState = remember { longArrayOf(0L, 0L) } // [frames, windowStartNs]
    val frame1Logged = remember { AtomicBoolean(false) }
    val deferredWarmUpTriggered = remember { AtomicBoolean(false) }
    val renderedFrameCount = remember { intArrayOf(0) }
    val appContext = remember { context.applicationContext }

    LaunchedEffect(renderConfig, isPlaying) {
        framePacer.markActive(System.nanoTime())
    }

    val frameCallback = remember {
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                try {
                    if (isDestroyed.get() || !isResumed.get()) return
                    choreographer.postFrameCallback(this)

                    if (!uiHelper.isReadyToRender || !controller.isInitialized) return

                    val forceActive = latestPlaying ||
                        isCameraGestureActive.get() ||
                        activeDragAxisRef.get() != GizmoAxisHit.NONE ||
                        latestConfig.sculptModeEnabled
                    if (!framePacer.shouldRenderFrame(frameTimeNanos, forceActive)) return

                    val eng = controller.engine ?: return
                    val scn = controller.scene ?: return
                    val cam = controller.camera ?: return

                    // Live Quality & Bokeh DoF preference sync
                    val qualityPreset = FilamentViewportPreferences.qualityPreset.value
                    val bokehEnabled = FilamentViewportPreferences.bokehDofEnabled.value
                    controller.applyQualityPreset(qualityPreset, bokehEnabled)

                    // Live HDRI & dynamic sky sync (defaults to SH + CPU studio cubemap; zero Frame-1 GPU prefilter)
                    val cfg = latestConfig
                    val hdriPreset = FilamentViewportPreferences.hdriPreset.value
                    envManager.ensureEnvironment(eng, scn, hdriPreset, skyConfig = cfg.scene.skyConfig)
                    val logFrame1 = !frame1Logged.get()
                    if (logFrame1) FilamentCrashDiagnostics.markStep(appContext, "FRAME1_ENV_OK")

                    // Linear height fog, dynamic AgX ColorGrading, bloom & vignette (Green Screen neutralized)
                    controller.applySceneAtmosphereAndGrading(cfg.scene.skyConfig)

                    // Promote any newly compiled offline .filamat shaders on render thread
                    matLibrary.flushCompiledMaterials(eng)
                    if (logFrame1) FilamentCrashDiagnostics.markStep(appContext, "FRAME1_MATLIB_OK")

                    // Incremental dirty-hash scene, lights, skinning & camera sync (single-pass AnimationEvaluator!)
                    val frameVal = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
                    val evaluated = AnimationEvaluator.evaluate(cfg.scene, frameVal)
                    sceneSync.bindEngineForSkinning(eng)
                    sceneSync.sync(
                        engine = eng,
                        scene = scn,
                        camera = cam,
                        materialLibrary = matLibrary,
                        config = cfg,
                        hdriPreset = hdriPreset,
                        frame = frameVal,
                        viewportW = viewportSize[0],
                        viewportH = viewportSize[1],
                        liveCameraOverride = liveCameraOverride.get(),
                        picker = picker,
                        preEvaluated = evaluated,
                        qualityPreset = qualityPreset,
                        forExport = false,
                        videoFrameProvider = videoFrameProvider
                    )
                    particleRenderer.syncAndRender(
                        engine = eng,
                        scene = scn,
                        materialLibrary = matLibrary,
                        doc = cfg.scene,
                        frame = frameVal,
                        cameraPos = picker.lastCameraPos
                    )
                    facialRenderer.syncAndRender(
                        engine = eng,
                        scene = scn,
                        materialLibrary = matLibrary,
                        doc = cfg.scene,
                        evaluated = evaluated
                    )
                    if (logFrame1) FilamentCrashDiagnostics.markStep(appContext, "FRAME1_SCENESYNC_OK")

                    // Update floating X/Y/Z axis label coordinates for Compose HUD overlay
                    val aspect = viewportSize[0].toFloat() / viewportSize[1].coerceAtLeast(1).toFloat()
                    val selNode = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
                    if (cfg.onGizmoLabelsUpdated != null) {
                        if (selNode != null && cfg.showGizmo && cfg.transformTool != TransformTool.SELECT) {
                            val nodeState = evaluated.nodeStates[selNode.id]
                            if (nodeState != null) {
                                val basis = SceneViewportPicker.computeGizmoBasis(selNode, nodeState, cfg.transformTool)
                                val gizmoScale = SceneViewportPicker.computeGizmoScale(
                                    gizmoOrigin = basis.origin,
                                    cameraPos = picker.lastCameraPos,
                                    orthographic = cfg.scene.viewportCamera.orthographic,
                                    orthoDistance = cfg.scene.viewportCamera.distance,
                                    viewportAspect = aspect
                                )
                                val labels = picker.computeGizmoScreenLabels(basis, cfg.transformTool, gizmoScale)
                                cfg.onGizmoLabelsUpdated.invoke(labels)
                                lastGizmoLabelsEmpty.set(false)
                            } else if (lastGizmoLabelsEmpty.compareAndSet(false, true)) {
                                cfg.onGizmoLabelsUpdated.invoke(
                                    com.example.engine.gl.GizmoScreenLabels(
                                        viewportW = viewportSize[0].coerceAtLeast(1),
                                        viewportH = viewportSize[1].coerceAtLeast(1)
                                    )
                                )
                            }
                        } else if (lastGizmoLabelsEmpty.compareAndSet(false, true)) {
                            cfg.onGizmoLabelsUpdated.invoke(
                                com.example.engine.gl.GizmoScreenLabels(
                                    viewportW = viewportSize[0].coerceAtLeast(1),
                                    viewportH = viewportSize[1].coerceAtLeast(1)
                                )
                            )
                        }
                    }

                    // Native Filament 1.82.0 editor overlays (Infinite Grid, Gizmos, X-Ray Bones, Outline, Onion-Skin, Wireframe)
                    overlayRenderer.syncAndRender(
                        engine = eng,
                        scene = scn,
                        materialLibrary = matLibrary,
                        sceneSync = sceneSync,
                        config = cfg,
                        frame = frameVal,
                        cameraPos = picker.lastCameraPos,
                        activeDragAxis = activeDragAxisRef.get(),
                        viewportAspect = aspect,
                        preEvaluated = evaluated
                    )
                    if (logFrame1) FilamentCrashDiagnostics.markStep(appContext, "FRAME1_OVERLAY_OK")

                    // Single-SurfaceView Multi-View Camera PiP (shares same Engine/Scene/SwapChain; hides LAYER_OVERLAY)
                    val pipView = pipController.preparePipView(
                        engine = eng,
                        scene = scn,
                        config = cfg,
                        frame = frameVal,
                        viewportW = viewportSize[0],
                        viewportH = viewportSize[1],
                        preEvaluated = evaluated
                    )

                    // Render main + optional Camera PiP Filament views in one beginFrame/endFrame pair
                    if (controller.renderFrame(frameTimeNanos, pipView)) {
                        renderedFrameCount[0]++
                        if (frame1Logged.compareAndSet(false, true)) {
                            FilamentCrashDiagnostics.markStep(appContext, "FRAME1_RENDER_OK")
                        }
                        // Defer background filamat shader compilation until >= 3 frames have visibly rendered
                        if (renderedFrameCount[0] >= 3 && deferredWarmUpTriggered.compareAndSet(false, true)) {
                            matLibrary.warmUpAsync(eng, controller.activeBackend)
                        }
                        framePacer.recordFrameRendered(frameTimeNanos)
                        fpsState[0]++
                        if (fpsState[1] == 0L) {
                            fpsState[1] = frameTimeNanos
                        } else {
                            val dtNs = frameTimeNanos - fpsState[1]
                            if (dtNs >= 500_000_000L) {
                                val fps = ((fpsState[0] * 1_000_000_000L) / dtNs).toInt().coerceIn(0, 120)
                                cfg.onFpsSample?.invoke(fps)
                                fpsState[0] = 0L
                                fpsState[1] = frameTimeNanos
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.e("FilamentViewport", "doFrame error", t)
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        FilamentCrashDiagnostics.installUncaughtExceptionHandler(appContext)
        FilamentCrashDiagnostics.beginViewportSession(appContext)
        FilamentCrashDiagnostics.markStep(appContext, "ENGINE_INIT_START")
        if (controller.initialize()) {
            FilamentCrashDiagnostics.markStep(appContext, "ENGINE_INIT_OK(backend=${controller.activeBackend.label})")
            // Read active display refresh rate safely via DisplayManager (zero DisplayHelper NPE #9352)
            val dm = context.getSystemService(DisplayManager::class.java)
            val displayHz = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
            controller.applyDisplayRefreshRate(displayHz)
            // Attach any Surface that arrived before controller.initialize() finished (SwapChain race fix)
            val attachedEarly = attachPendingSurfaceIfReady(
                pendingSurface = pendingSurfaceRef.get(),
                isInitialized = true,
                isValidSurface = { it.isValid },
                attach = { controller.attachSwapChain(it) }
            )
            if (attachedEarly) {
                FilamentCrashDiagnostics.markStep(appContext, "SWAPCHAIN_ATTACHED")
            }
            controller.setViewportSize(viewportSize[0], viewportSize[1])
            framePacer.markActive(System.nanoTime())
            // Instant cached shader load + Ubershader pool only on Frame 0 (background filamat deferred to frame >= 3)
            controller.engine?.let { eng ->
                matLibrary.warmUpCachedOnlySync(eng, controller.activeBackend)
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed.set(true)
                    framePacer.markActive(System.nanoTime())
                    choreographer.removeFrameCallback(frameCallback)
                    choreographer.postFrameCallback(frameCallback)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isResumed.set(false)
                    choreographer.removeFrameCallback(frameCallback)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            isResumed.set(true)
            choreographer.postFrameCallback(frameCallback)
        }

        onDispose {
            // Screen-switch SurfaceView detach race guard (#4724):
            // 1. Flip destroyed guard first so pending UiHelper callbacks become immediate no-ops
            isDestroyed.set(true)
            isResumed.set(false)
            pendingSurfaceRef.set(null)
            choreographer.removeFrameCallback(frameCallback)
            lifecycleOwner.lifecycle.removeObserver(observer)
            // 2. Clear callback BEFORE detach() so Surface teardown cannot re-enter controller
            uiHelper.renderCallback = null
            uiHelper.detach()
            // 3. Strict crash-proof Filament teardown order
            val eng = controller.engine
            val scn = controller.scene
            if (eng != null && scn != null) {
                facialRenderer.destroy(eng, scn, matLibrary)
                particleRenderer.destroy(eng, scn, matLibrary)
                videoFrameProvider.destroy(eng)
                overlayRenderer.destroy(eng, scn, matLibrary)
                sceneSync.destroy(eng, scn, matLibrary)
                pipController.destroy(eng)
                matLibrary.destroy(eng)
                envManager.destroy(eng)
            }
            controller.destroy()
            FilamentCrashDiagnostics.markCleanDispose(appContext)
        }
    }

    LaunchedEffect(playbackFrameFlow) {
        playbackFrameFlow?.collect {
            framePacer.markActive(System.nanoTime())
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag("viewport_3d_surface"),
        factory = { ctx ->
            lastAppliedConfigCamera.set(latestConfig.scene.viewportCamera)
            SurfaceView(ctx).apply {
                uiHelper.renderCallback = object : UiHelper.RendererCallback {
                    override fun onNativeWindowChanged(surface: Surface) {
                        if (isDestroyed.get()) return
                        pendingSurfaceRef.set(surface)
                        val attached = attachPendingSurfaceIfReady(
                            pendingSurface = surface,
                            isInitialized = controller.isInitialized,
                            isValidSurface = { it.isValid },
                            attach = { controller.attachSwapChain(it) }
                        )
                        if (attached) {
                            FilamentCrashDiagnostics.markStep(appContext, "SWAPCHAIN_ATTACHED")
                        }
                        framePacer.markActive(System.nanoTime())
                    }

                    override fun onDetachedFromSurface() {
                        if (isDestroyed.get()) return
                        pendingSurfaceRef.set(null)
                        controller.detachSwapChain()
                    }

                    override fun onResized(width: Int, height: Int) {
                        if (isDestroyed.get()) return
                        viewportSize[0] = width.coerceAtLeast(1)
                        viewportSize[1] = height.coerceAtLeast(1)
                        controller.setViewportSize(viewportSize[0], viewportSize[1])
                        framePacer.markActive(System.nanoTime())
                    }
                }
                uiHelper.isOpaque = true
                uiHelper.attachTo(this)

                fun computeSelectedBasis(): GizmoBasis? {
                    val cfg = latestConfig
                    val selNode = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId } ?: return null
                    val frameVal = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
                    val eval = AnimationEvaluator.evaluate(cfg.scene, frameVal)
                    val nodeState = eval.nodeStates[selNode.id] ?: return null
                    return SceneViewportPicker.computeGizmoBasis(selNode, nodeState, cfg.transformTool)
                }

                attachTouchController(
                    view = this,
                    getConfig = { latestConfig },
                    getLiveCamera = { liveCameraOverride.get() ?: latestConfig.scene.viewportCamera },
                    setLiveCamera = { cam -> liveCameraOverride.set(cam) },
                    setCameraGestureActive = { active ->
                        isCameraGestureActive.set(active)
                        if (active) framePacer.markActive(System.nanoTime())
                    },
                    hasDirectCameraCommit = { latestCommitCamera != null },
                    onCommitCamera = { cam -> latestCommitCamera?.invoke(cam) },
                    pickGizmoAxis = { x, y -> picker.pickGizmoAxisAtScreenPoint(latestConfig, x, y) },
                    getGizmoBasis = { computeSelectedBasis() },
                    pickIk = { x, y -> picker.pickIkHandleAtScreenPoint(latestConfig, x, y) },
                    getIkWorldPos = { nId, limb -> picker.getIkHandleWorldPos(latestConfig, nId, limb) },
                    pickObject = { x, y -> picker.pickAtScreenPoint(latestConfig, x, y) },
                    projectScreenDrag = { anchor, dx, dy -> picker.projectScreenDragToWorldPoint(anchor, dx, dy) },
                    projectAxisDrag = { anchor, axis, dx, dy -> picker.projectAxisDragDelta(anchor, axis, dx, dy) },
                    computeRotateAngle = { basis, axis, px, py, cx, cy ->
                        picker.computeRotateAxisAngleDeltaDeg(basis, axis, px, py, cx, cy)
                    },
                    onActiveAxisChanged = { axis ->
                        activeDragAxisRef.set(axis)
                        latestActiveAxis(axis)
                    },
                    onOrbit = { dy, dp -> latestOrbit(dy, dp) },
                    onPan = { nx, ny -> latestPan(nx, ny) },
                    onZoom = { z -> latestZoom(z) },
                    onSelect = { nId, bId -> latestSelect(nId, bId) },
                    onSelectIk = { nId, limb -> latestSelectIk(nId, limb) },
                    onDragIk = { nId, limb, target -> latestDragIk(nId, limb, target) },
                    onDragGizmo = { axis, tool, wDelta, dpDx, dpDy, rotDeg ->
                        latestDragGizmo(axis, tool, wDelta, dpDx, dpDy, rotDeg)
                    },
                    onBeginUndo = { latestBeginUndo() },
                    raycastSelectedMesh = { x, y ->
                        val cfg = latestConfig
                        val nodeId = cfg.selectedNodeId
                        if (nodeId != null) picker.raycastMeshLocalHit(cfg, x, y, nodeId) else null
                    },
                    raycastSelectedMeshSurface = { x, y ->
                        val cfg = latestConfig
                        val nodeId = cfg.selectedNodeId
                        if (nodeId != null) picker.raycastMeshSurfaceHit(cfg, x, y, nodeId) else null
                    },
                    onPaintWeight = { hit, dir, start -> latestPaintWeight(hit, dir, start) },
                    onPaintTexture = { hit, tri, u, v, isStart -> latestPaintTexture(hit, tri, u, v, isStart) },
                    onBeginSculpt = { latestBeginSculpt() },
                    onSculptDrag = { hit, delta -> latestSculptDrag(hit, delta) },
                    onEndSculpt = {
                        overlayRenderer.updateSculptRingWorld(null)
                        latestEndSculpt()
                    },
                    onSculptRing = { sx, sy, vis ->
                        if (vis) {
                            val cfg = latestConfig
                            val nodeId = cfg.selectedNodeId
                            val hit = if (nodeId != null) picker.raycastMeshSurfaceHit(cfg, sx, sy, nodeId) else null
                            val wm = nodeId?.let { sceneSync.getNodeWorldMatrix(it) }
                            if (hit != null && wm != null) {
                                val wp = com.example.engine.model.Math3D.transformPoint(wm, hit.localPos)
                                val mesh = cfg.scene.nodes.firstOrNull { it.id == nodeId }?.mesh
                                val worldNorm = computeWorldHitNormal(mesh, hit.triIndex, wm)
                                overlayRenderer.updateSculptRingWorld(
                                    hitWorld = wp,
                                    normalWorld = worldNorm,
                                    radius = cfg.sculptBrushRadius,
                                    subtract = cfg.sculptSubtract
                                )
                            }
                        } else {
                            overlayRenderer.updateSculptRingWorld(null)
                        }
                        latestSculptRing(sx, sy, vis)
                    },
                    onDoubleTap = { latestDoubleTap() },
                    onHint = { latestGestureHint(it) },
                    requestRender = { framePacer.markActive(System.nanoTime()) },
                    onTapPickOverride = { sx, sy ->
                        val cfg = latestConfig
                        val (_, boneHit) = picker.pickAtScreenPoint(cfg, sx, sy)
                        if (boneHit != null) {
                            latestSelect(cfg.selectedNodeId, boneHit)
                        } else {
                            gpuPicker.pickNodeAtScreenPoint(
                                view = controller.view,
                                screenX = sx,
                                screenY = sy,
                                viewportW = viewportSize[0],
                                viewportH = viewportSize[1],
                                entityToNodeId = sceneSync.entityToNodeId,
                                config = cfg,
                                fallbackPicker = picker,
                                onResult = { nId, bId -> latestSelect(nId, bId) }
                            )
                        }
                    },
                    onUserInteraction = { framePacer.markActive(System.nanoTime()) },
                    resolveActiveCameraPose = {
                        val cfg = latestConfig
                        val f = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
                        val eval = AnimationEvaluator.evaluate(cfg.scene, f)
                        com.example.engine.animation.CinematicCameraEngine.resolveDirectorCamera(
                            scene = cfg.scene,
                            evaluated = eval,
                            frame = f,
                            fps = cfg.scene.timeline.fps
                        )
                    }
                )
            }
        },
        update = { _ ->
            framePacer.markActive(System.nanoTime())
            val incomingCam = renderConfig.scene.viewportCamera
            if (incomingCam != lastAppliedConfigCamera.get()) {
                lastAppliedConfigCamera.set(incomingCam)
                if (!isCameraGestureActive.get()) {
                    liveCameraOverride.set(null)
                }
            }
        }
    )
}
