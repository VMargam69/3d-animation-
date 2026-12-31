package com.example.engine.filament

import android.annotation.SuppressLint
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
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
import com.example.engine.gl.attachTouchController
import com.example.engine.model.IkLimb
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.google.android.filament.android.UiHelper
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure Google Filament 1.82.0 Main Viewport backed by a single default Z-order [SurfaceView]
 * (never TextureView), [UiHelper], and [Choreographer.FrameCallback].
 *
 * Preserves 100% of [com.example.engine.gl.ViewportSurface]'s callback & multi-touch contract
 * while running 100% native Filament 1.82.0 editor overlays ([FilamentOverlayRenderer]),
 * hardware GPU `View.pick()` ([FilamentGpuPicker]), and single-SurfaceView Multi-View Camera
 * PiP ([FilamentCameraPipController]).
 */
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
    val overlayRenderer = remember { FilamentOverlayRenderer() }
    val gpuPicker = remember { FilamentGpuPicker() }
    val pipController = remember { FilamentCameraPipController() }
    val picker = remember { SceneViewportPicker() }
    val uiHelper = remember { UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK) }

    val choreographer = remember { Choreographer.getInstance() }
    val isResumed = remember { AtomicBoolean(false) }
    val isDestroyed = remember { AtomicBoolean(false) }
    val isCameraGestureActive = remember { AtomicBoolean(false) }
    val liveCameraOverride = remember { AtomicReference<ViewportCameraState?>(null) }
    val lastAppliedConfigCamera = remember { AtomicReference<ViewportCameraState?>(null) }
    val activeDragAxisRef = remember { AtomicReference(GizmoAxisHit.NONE) }
    val viewportSize = remember { intArrayOf(1, 1) }

    val fpsState = remember { longArrayOf(0L, 0L) } // [frames, windowStartNs]

    val frameCallback = remember {
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (isDestroyed.get() || !isResumed.get()) return
                choreographer.postFrameCallback(this)

                if (!uiHelper.isReadyToRender || !controller.isInitialized) return
                val eng = controller.engine ?: return
                val scn = controller.scene ?: return
                val cam = controller.camera ?: return

                // Live Quality & Bokeh DoF preference sync
                val qualityPreset = FilamentViewportPreferences.qualityPreset.value
                val bokehEnabled = FilamentViewportPreferences.bokehDofEnabled.value
                controller.applyQualityPreset(qualityPreset, bokehEnabled)

                // Live HDRI Environment sync
                val hdriPreset = FilamentViewportPreferences.hdriPreset.value
                envManager.ensureEnvironment(eng, scn, hdriPreset)

                // Atmospheric fog synced from scene sky config
                val cfg = latestConfig
                controller.applyAtmosphericFog(
                    enabledByScene = cfg.scene.skyConfig.fogEnabled && cfg.scene.skyConfig.fogOpacity > 0.01f,
                    distance = cfg.scene.skyConfig.fogDistance,
                    maximumOpacity = cfg.scene.skyConfig.fogOpacity,
                    colorHex = cfg.scene.skyConfig.preset.fogColorHex
                )

                // Promote any newly compiled offline .filamat shaders on render thread
                matLibrary.flushCompiledMaterials(eng)

                // Incremental dirty-hash scene, lights, skinning & camera sync
                val frameVal = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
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
                    picker = picker
                )

                // Update floating X/Y/Z axis label coordinates for Compose HUD overlay
                val selNode = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
                if (selNode != null && cfg.onGizmoLabelsUpdated != null) {
                    val eval = AnimationEvaluator.evaluate(cfg.scene, frameVal)
                    val nodeState = eval.nodeStates[selNode.id]
                    if (nodeState != null) {
                        val basis = SceneViewportPicker.computeGizmoBasis(selNode, nodeState, cfg.transformTool)
                        val aspect = viewportSize[0].toFloat() / viewportSize[1].coerceAtLeast(1).toFloat()
                        val gizmoScale = SceneViewportPicker.computeGizmoScale(
                            gizmoOrigin = basis.origin,
                            cameraPos = picker.lastCameraPos,
                            orthographic = cfg.scene.viewportCamera.orthographic,
                            orthoDistance = cfg.scene.viewportCamera.distance,
                            viewportAspect = aspect
                        )
                        val labels = picker.computeGizmoScreenLabels(basis, cfg.transformTool, gizmoScale)
                        cfg.onGizmoLabelsUpdated.invoke(labels)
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
                    activeDragAxis = activeDragAxisRef.get()
                )

                // Single-SurfaceView Multi-View Camera PiP (shares same Engine/Scene/SwapChain; hides LAYER_OVERLAY)
                val pipView = pipController.preparePipView(
                    engine = eng,
                    scene = scn,
                    config = cfg,
                    frame = frameVal,
                    viewportW = viewportSize[0],
                    viewportH = viewportSize[1]
                )

                // Render main + optional Camera PiP Filament views in one beginFrame/endFrame pair
                if (controller.renderFrame(frameTimeNanos, pipView)) {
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
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        if (controller.initialize()) {
            controller.engine?.let { eng ->
                matLibrary.warmUpAsync(eng, controller.activeBackend)
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed.set(true)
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
            isDestroyed.set(true)
            isResumed.set(false)
            choreographer.removeFrameCallback(frameCallback)
            lifecycleOwner.lifecycle.removeObserver(observer)
            uiHelper.detach()
            // Strict crash-proof Filament teardown order
            val eng = controller.engine
            val scn = controller.scene
            if (eng != null && scn != null) {
                overlayRenderer.destroy(eng, scn)
                sceneSync.destroy(eng, scn)
                pipController.destroy(eng)
                matLibrary.destroy(eng)
                envManager.destroy(eng)
            }
            controller.destroy()
        }
    }

    LaunchedEffect(playbackFrameFlow) {
        playbackFrameFlow?.collect {
            // Choreographer already drives smooth frames while resumed; collecting keeps contract parity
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
                        controller.attachSwapChain(surface)
                    }

                    override fun onDetachedFromSurface() {
                        controller.detachSwapChain()
                    }

                    override fun onResized(width: Int, height: Int) {
                        viewportSize[0] = width.coerceAtLeast(1)
                        viewportSize[1] = height.coerceAtLeast(1)
                        controller.setViewportSize(viewportSize[0], viewportSize[1])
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
                    setCameraGestureActive = { active -> isCameraGestureActive.set(active) },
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
                                overlayRenderer.updateSculptRingWorld(
                                    hitWorld = wp,
                                    normalWorld = Vec3(0f, 1f, 0f),
                                    radius = 0.25f,
                                    subtract = false
                                )
                            }
                        } else {
                            overlayRenderer.updateSculptRingWorld(null)
                        }
                        latestSculptRing(sx, sy, vis)
                    },
                    onDoubleTap = { latestDoubleTap() },
                    onHint = { latestGestureHint(it) },
                    requestRender = { /* Choreographer loop drives continuous Filament frames */ },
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
                    }
                )
            }
        },
        update = { _ ->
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
