package com.example.engine.gl

import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.model.IkLimb
import com.example.engine.model.NodeType
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Lightweight, native OpenGL ES 3.0 3D Viewport Surface backed by [GlSceneRenderer].
 * Handles EGL context preservation/recovery across lifecycle pauses & rotation and full
 * multi-touch viewport camera + 3D Gizmo + IK manipulation.
 *
 * Touch gesture contract:
 * - 1-finger tap: Pick object / bone / IK handle
 * - 1-finger drag on 3D Move/Rotate/Scale Gizmo axis: Exact 1:1 axis-constrained transform
 * - 1-finger drag on IK Handle (Pose mode) / Ground Root Ring / Eye Look-At: Live 3D pose manipulation
 * - 1-finger drag on empty space: Density-normalized Orbit camera
 * - 2-finger pinch + drag: Direct zero-lag Pinch-to-Zoom & 1:1 Screen-Plane Pan simultaneously
 * - 3-finger drag: 1:1 Screen-Plane Pan camera
 * - Double-tap: Frame selected object
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun ViewportSurface(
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
    val lifecycleOwner = LocalLifecycleOwner.current

    val glRenderer = remember { GlSceneRenderer() }
    val glSurfaceHolder = remember { AtomicReference<GLSurfaceView?>(null) }
    val isCameraGestureActive = remember { AtomicBoolean(false) }
    val lastAppliedConfigCamera = remember { AtomicReference<ViewportCameraState?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val surface = glSurfaceHolder.get() ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    surface.onResume()
                    surface.requestRender()
                }
                Lifecycle.Event.ON_PAUSE -> surface.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val surface = glSurfaceHolder.getAndSet(null)
            surface?.queueEvent { glRenderer.releaseGl() }
            surface?.onPause()
        }
    }

    LaunchedEffect(playbackFrameFlow) {
        playbackFrameFlow?.collect {
            if (!latestPlaying && !isCameraGestureActive.get()) {
                glSurfaceHolder.get()?.requestRender()
            }
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag("viewport_3d_surface"),
        factory = { ctx ->
            glRenderer.config = latestConfig
            lastAppliedConfigCamera.set(latestConfig.scene.viewportCamera)
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(3)
                setEGLConfigChooser(SafeEglConfigChooser())
                preserveEGLContextOnPause = true
                setRenderer(glRenderer)
                renderMode = if (isPlaying) {
                    GLSurfaceView.RENDERMODE_CONTINUOUSLY
                } else {
                    GLSurfaceView.RENDERMODE_WHEN_DIRTY
                }
                attachTouchController(
                    view = this,
                    getConfig = { latestConfig },
                    getLiveCamera = { glRenderer.liveCameraOverride ?: latestConfig.scene.viewportCamera },
                    setLiveCamera = { cam -> glRenderer.liveCameraOverride = cam },
                    setCameraGestureActive = { active ->
                        val prev = isCameraGestureActive.getAndSet(active)
                        if (prev != active) {
                            renderMode = if (active || latestPlaying) {
                                GLSurfaceView.RENDERMODE_CONTINUOUSLY
                            } else {
                                GLSurfaceView.RENDERMODE_WHEN_DIRTY
                            }
                            if (!active) requestRender()
                        }
                    },
                    hasDirectCameraCommit = { latestCommitCamera != null },
                    onCommitCamera = { cam -> latestCommitCamera?.invoke(cam) },
                    pickGizmoAxis = { x, y -> glRenderer.pickGizmoAxisAtScreenPoint(x, y) },
                    getGizmoBasis = { glRenderer.computeSelectedGizmoBasis() },
                    pickIk = { x, y -> glRenderer.pickIkHandleAtScreenPoint(x, y) },
                    getIkWorldPos = { nId, limb -> glRenderer.getIkHandleWorldPos(nId, limb) },
                    pickObject = { x, y -> glRenderer.pickAtScreenPoint(x, y) },
                    projectScreenDrag = { anchor, dx, dy -> glRenderer.projectScreenDragToWorldPoint(anchor, dx, dy) },
                    projectAxisDrag = { anchor, axis, dx, dy -> glRenderer.projectAxisDragDelta(anchor, axis, dx, dy) },
                    computeRotateAngle = { basis, axis, px, py, cx, cy ->
                        glRenderer.computeRotateAxisAngleDeltaDeg(basis, axis, px, py, cx, cy)
                    },
                    onActiveAxisChanged = { axis ->
                        glRenderer.activeDragAxisOverride = axis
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
                    raycastSelectedMesh = { x, y -> glRenderer.raycastSelectedMeshLocalPoint(x, y) },
                    raycastSelectedMeshSurface = { x, y -> glRenderer.raycastSelectedMeshSurfaceHit(x, y) },
                    onPaintWeight = { hit, dir, start -> latestPaintWeight(hit, dir, start) },
                    onPaintTexture = { hit, tri, u, v, isStart -> latestPaintTexture(hit, tri, u, v, isStart) },
                    onBeginSculpt = { latestBeginSculpt() },
                    onSculptDrag = { hit, delta -> latestSculptDrag(hit, delta) },
                    onEndSculpt = { latestEndSculpt() },
                    onSculptRing = { sx, sy, vis -> latestSculptRing(sx, sy, vis) },
                    onDoubleTap = { latestDoubleTap() },
                    onHint = { latestGestureHint(it) },
                    requestRender = { requestRender() }
                )
                glSurfaceHolder.set(this)
            }
        },
        update = { view ->
            glRenderer.config = renderConfig
            val incomingCam = renderConfig.scene.viewportCamera
            if (incomingCam != lastAppliedConfigCamera.get()) {
                lastAppliedConfigCamera.set(incomingCam)
                if (!isCameraGestureActive.get()) {
                    glRenderer.liveCameraOverride = null
                }
            }
            val shouldBeContinuous = isPlaying || isCameraGestureActive.get()
            view.renderMode = if (shouldBeContinuous) {
                GLSurfaceView.RENDERMODE_CONTINUOUSLY
            } else {
                GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            if (!shouldBeContinuous) {
                view.requestRender()
            }
        }
    )
}

/**
 * Resilient EGLConfigChooser for OpenGL ES 3.0 viewports that gracefully falls back across
 * 24-bit and 16-bit depth buffers and RGBA8888 / RGB888 / RGB565 surfaces so emulators and
 * budget Android GPUs never throw `IllegalArgumentException: No config chosen`.
 */
private class SafeEglConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val eglOpenglEs3Bit = 0x0040
        val eglOpenglEs2Bit = 0x0004
        val candidates = listOf(
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs3Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs3Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs3Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs3Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs2Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 5, EGL10.EGL_GREEN_SIZE, 6, EGL10.EGL_BLUE_SIZE, 5,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, eglOpenglEs2Bit, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_NONE
            ),
            intArrayOf(EGL10.EGL_NONE)
        )
        val numConfig = IntArray(1)
        val configs = arrayOfNulls<EGLConfig>(1)
        for (spec in candidates) {
            if (egl.eglChooseConfig(display, spec, configs, 1, numConfig) &&
                numConfig[0] > 0 && configs[0] != null
            ) {
                return configs[0]!!
            }
        }
        throw IllegalStateException("No compatible OpenGL ES EGLConfig available on this device")
    }
}

@SuppressLint("ClickableViewAccessibility")
internal fun attachTouchController(
    view: android.view.View,
    getConfig: () -> RenderConfig,
    getLiveCamera: () -> ViewportCameraState,
    setLiveCamera: (ViewportCameraState) -> Unit,
    setCameraGestureActive: (Boolean) -> Unit,
    hasDirectCameraCommit: () -> Boolean,
    onCommitCamera: (ViewportCameraState) -> Unit,
    pickGizmoAxis: (Float, Float) -> GizmoAxisHit,
    getGizmoBasis: () -> GizmoBasis?,
    pickIk: (Float, Float) -> Pair<String, IkLimb>?,
    getIkWorldPos: (String, IkLimb) -> Vec3?,
    pickObject: (Float, Float) -> Pair<String?, String?>,
    projectScreenDrag: (Vec3, Float, Float) -> Vec3,
    projectAxisDrag: (Vec3, GizmoAxisHit, Float, Float) -> Vec3,
    computeRotateAngle: (GizmoBasis, GizmoAxisHit, Float, Float, Float, Float) -> Float,
    onActiveAxisChanged: (GizmoAxisHit) -> Unit,
    onOrbit: (Float, Float) -> Unit,
    onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (String?, String?) -> Unit,
    onSelectIk: (String, IkLimb) -> Unit,
    onDragIk: (String, IkLimb, Vec3) -> Unit,
    onDragGizmo: (GizmoAxisHit, TransformTool, Vec3, Float, Float, Float) -> Unit,
    onBeginUndo: () -> Unit,
    raycastSelectedMesh: (Float, Float) -> Vec3?,
    raycastSelectedMeshSurface: (Float, Float) -> SceneViewportPicker.MeshSurfaceHit?,
    onPaintWeight: (Vec3, Vec3, Vec3) -> Unit,
    onPaintTexture: (Vec3, Int, Float, Float, Boolean) -> Unit,
    onBeginSculpt: () -> Unit,
    onSculptDrag: (Vec3, Vec3) -> Unit,
    onEndSculpt: () -> Unit,
    onSculptRing: (Float, Float, Boolean) -> Unit,
    onDoubleTap: () -> Unit,
    onHint: (String?) -> Unit,
    requestRender: () -> Unit,
    onTapPickOverride: ((Float, Float) -> Unit)? = null
) {
    val density = view.resources.displayMetrics.density.coerceAtLeast(1f)
    val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat().coerceIn(8f * density, 24f * density)
    val doubleTapRadiusPx = 38f * density
    // Small safe denominator floor so pinching fingers tightly together NEVER freezes or locks zoom
    val minPinchSpanPx = 4f * density

    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var lastMultiX = 0f
    var lastMultiY = 0f
    var pinchAnchorSpan = 0f
    var pinchAnchorDistance = 5.4f
    var lastFallbackSpan = 0f
    var pinchPointerId0 = -1
    var pinchPointerId1 = -1
    var moved = false
    var maxPointersInGesture = 1
    var lastTapTime = 0L
    var lastTapX = 0f
    var lastTapY = 0f
    var gestureUndoPushed = false
    var ikSelectedInGesture = false
    var lastEmittedHint: String? = null
    var liveGestureCam: ViewportCameraState? = null
    var liveCameraDirty = false

    fun emitHint(text: String?) {
        if (lastEmittedHint != text) {
            lastEmittedHint = text
            onHint(text)
        }
    }

    fun ensureLiveCamera(): ViewportCameraState {
        val existing = liveGestureCam
        if (existing != null) return existing
        val initial = getLiveCamera()
        liveGestureCam = initial
        setCameraGestureActive(true)
        return initial
    }

    fun commitLiveCameraIfNeeded() {
        val pending = liveGestureCam
        val dirty = liveCameraDirty
        liveGestureCam = null
        liveCameraDirty = false
        setCameraGestureActive(false)
        if (dirty && pending != null && hasDirectCameraCommit()) {
            onCommitCamera(pending)
        }
    }

    fun resetPinchPointers(ev: MotionEvent, excludeIndex: Int = -1) {
        var id0 = -1
        var id1 = -1
        var x0 = 0f; var y0 = 0f
        var x1 = 0f; var y1 = 0f
        for (i in 0 until ev.pointerCount) {
            if (i == excludeIndex) continue
            if (id0 == -1) {
                id0 = ev.getPointerId(i)
                x0 = ev.getX(i); y0 = ev.getY(i)
            } else if (id1 == -1) {
                id1 = ev.getPointerId(i)
                x1 = ev.getX(i); y1 = ev.getY(i)
                break
            }
        }
        pinchPointerId0 = id0
        pinchPointerId1 = id1
        val rawSpan = if (id0 != -1 && id1 != -1) hypot(x1 - x0, y1 - y0) else 0f
        val safeSpan = if (rawSpan > 0f) maxOf(rawSpan, minPinchSpanPx) else 0f
        pinchAnchorSpan = safeSpan
        lastFallbackSpan = safeSpan
        pinchAnchorDistance = (liveGestureCam ?: getLiveCamera()).distance.coerceIn(
            SceneViewportPicker.MIN_CAMERA_DISTANCE,
            SceneViewportPicker.MAX_CAMERA_DISTANCE
        )
    }

    fun currentTrackedPinchSpan(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        val idx0 = if (pinchPointerId0 != -1) ev.findPointerIndex(pinchPointerId0) else -1
        val idx1 = if (pinchPointerId1 != -1) ev.findPointerIndex(pinchPointerId1) else -1
        return if (idx0 >= 0 && idx1 >= 0) {
            hypot(ev.getX(idx1) - ev.getX(idx0), ev.getY(idx1) - ev.getY(idx0))
        } else {
            resetPinchPointers(ev)
            pinchAnchorSpan
        }
    }

    var activeIkDragNodeId: String? = null
    var activeIkDragLimb: IkLimb? = null
    var activeIkAnchorWorld: Vec3? = null

    var activeGizmoAxis: GizmoAxisHit = GizmoAxisHit.NONE
    var activeGizmoBasis: GizmoBasis? = null
    var activeGizmoAnchorWorld: Vec3? = null
    var activeWeightPaintStroke = false
    var activeTexturePaintStroke = false
    var activeSculptStroke = false
    var sculptLastLocal: Vec3? = null
    var weightPaintStartLocal: Vec3? = null
    var weightPaintLastLocal: Vec3? = null

    view.setOnTouchListener { _, ev ->
        val pointerCount = ev.pointerCount

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                lastX = ev.x
                lastY = ev.y
                downX = ev.x
                downY = ev.y
                moved = false
                maxPointersInGesture = 1
                gestureUndoPushed = false
                ikSelectedInGesture = false
                pinchAnchorSpan = 0f
                lastFallbackSpan = 0f
                pinchPointerId0 = ev.getPointerId(0)
                pinchPointerId1 = -1
                liveGestureCam = null
                liveCameraDirty = false
                setCameraGestureActive(false)
                activeWeightPaintStroke = false
                activeTexturePaintStroke = false
                activeSculptStroke = false
                sculptLastLocal = null
                weightPaintStartLocal = null
                weightPaintLastLocal = null

                val cfgNow = getConfig()
                if (cfgNow.sculptModeEnabled && cfgNow.selectedNodeId != null) {
                    val surfHit = raycastSelectedMeshSurface(ev.x, ev.y)
                    if (surfHit != null) {
                        activeSculptStroke = true
                        sculptLastLocal = surfHit.localPos
                        activeIkDragNodeId = null
                        activeIkDragLimb = null
                        activeIkAnchorWorld = null
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoBasis = null
                        activeGizmoAnchorWorld = null
                        onActiveAxisChanged(GizmoAxisHit.NONE)
                        onBeginSculpt()
                        onSculptRing(ev.x, ev.y, true)
                        onSculptDrag(surfHit.localPos, Vec3.ZERO)
                        emitHint("Sculpt Mode • 1-Finger Sculpt, 2-Finger Orbit")
                        requestRender()
                    }
                } else if (cfgNow.texturePaintEnabled && cfgNow.selectedNodeId != null) {
                    val surfHit = raycastSelectedMeshSurface(ev.x, ev.y)
                    if (surfHit != null) {
                        activeTexturePaintStroke = true
                        activeIkDragNodeId = null
                        activeIkDragLimb = null
                        activeIkAnchorWorld = null
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoBasis = null
                        activeGizmoAnchorWorld = null
                        onActiveAxisChanged(GizmoAxisHit.NONE)
                        onPaintTexture(surfHit.localPos, surfHit.triIndex, surfHit.u, surfHit.v, true)
                        emitHint("3D Texture Paint • Drag on Mesh")
                        requestRender()
                    }
                } else if (cfgNow.weightPaintEnabled && cfgNow.selectedNodeId != null) {
                    val localHit = raycastSelectedMesh(ev.x, ev.y)
                    if (localHit != null) {
                        activeWeightPaintStroke = true
                        weightPaintStartLocal = localHit
                        weightPaintLastLocal = localHit
                        activeIkDragNodeId = null
                        activeIkDragLimb = null
                        activeIkAnchorWorld = null
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoBasis = null
                        activeGizmoAnchorWorld = null
                        onActiveAxisChanged(GizmoAxisHit.NONE)
                        gestureUndoPushed = true
                        onBeginUndo()
                        onPaintWeight(localHit, Vec3(0f, 1f, 0f), localHit)
                        emitHint("Weight Paint • Drag on Mesh")
                        requestRender()
                    }
                }

                if (!activeSculptStroke && !activeWeightPaintStroke && !activeTexturePaintStroke) {
                    val ikHit = pickIk(ev.x, ev.y)
                    if (ikHit != null) {
                        activeIkDragNodeId = ikHit.first
                        activeIkDragLimb = ikHit.second
                        activeIkAnchorWorld = getIkWorldPos(ikHit.first, ikHit.second)
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoBasis = null
                        activeGizmoAnchorWorld = null
                        onActiveAxisChanged(GizmoAxisHit.NONE)
                    } else {
                        activeIkDragNodeId = null
                        activeIkDragLimb = null
                        activeIkAnchorWorld = null
                        val gizmoHit = pickGizmoAxis(ev.x, ev.y)
                        if (gizmoHit != GizmoAxisHit.NONE) {
                            val basis = getGizmoBasis()
                            activeGizmoAxis = gizmoHit
                            activeGizmoBasis = basis
                            activeGizmoAnchorWorld = if (gizmoHit == GizmoAxisHit.ROOT_RING) {
                                val cfg = getConfig()
                                val selId = cfg.selectedNodeId
                                val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
                                val st = selId?.let { evaluated.nodeStates[it] }
                                st?.let { Vec3(it.worldMatrix[12], it.worldMatrix[13], it.worldMatrix[14]) } ?: basis?.origin
                            } else {
                                basis?.origin
                            }
                            onActiveAxisChanged(gizmoHit)
                            requestRender()
                        } else {
                            activeGizmoAxis = GizmoAxisHit.NONE
                            activeGizmoBasis = null
                            activeGizmoAnchorWorld = null
                            onActiveAxisChanged(GizmoAxisHit.NONE)
                        }
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                if (activeSculptStroke) {
                    activeSculptStroke = false
                    sculptLastLocal = null
                    onSculptRing(0f, 0f, false)
                    onEndSculpt()
                }
                activeWeightPaintStroke = false
                activeTexturePaintStroke = false
                weightPaintStartLocal = null
                weightPaintLastLocal = null
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoBasis = null
                activeGizmoAnchorWorld = null
                onActiveAxisChanged(GizmoAxisHit.NONE)
                gestureUndoPushed = false
                ikSelectedInGesture = false
                val (cx, cy) = pointerCentroid(ev)
                lastMultiX = cx
                lastMultiY = cy
                moved = true
                if (hasDirectCameraCommit()) {
                    ensureLiveCamera()
                }
                resetPinchPointers(ev)
                emitHint(if (pointerCount >= 3) "Pan • 3-Finger Drag" else "Pinch Zoom / Pan")
            }

            MotionEvent.ACTION_MOVE -> {
                if (pointerCount >= 2) {
                    maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                    val (cx, cy) = pointerCentroid(ev)
                    val rawSpan = currentTrackedPinchSpan(ev)
                    val safeCurSpan = maxOf(rawSpan, minPinchSpanPx)

                    val dx = cx - lastMultiX
                    val dy = cy - lastMultiY
                    val viewH = view.height.coerceAtLeast(1).toFloat()

                    val moveDist = hypot(dx, dy)
                    val didPan = moveDist > 0.5f
                    val normPanX = if (didPan) (dx / viewH).coerceIn(-0.6f, 0.6f) else 0f
                    val normPanY = if (didPan) (dy / viewH).coerceIn(-0.6f, 0.6f) else 0f

                    if (hasDirectCameraCommit()) {
                        val curCam = ensureLiveCamera()
                        if (pinchAnchorSpan <= 0f) {
                            pinchAnchorSpan = safeCurSpan
                            pinchAnchorDistance = curCam.distance
                        }
                        var targetDist = curCam.distance
                        var didZoom = false
                        if (pointerCount == 2) {
                            val res = ViewportCameraMath.computeAnchoredPinchDistance(
                                anchorDistance = pinchAnchorDistance,
                                anchorSpanPx = pinchAnchorSpan,
                                currentSpanPx = safeCurSpan,
                                minSpanPx = minPinchSpanPx
                            )
                            targetDist = res.distance
                            didZoom = abs(targetDist - curCam.distance) > 1e-4f
                            // Auto re-anchor whenever clamped at MIN/MAX zoom OR fingers pinch tightly closed
                            // so reversing direction responds on the VERY FIRST millimeter with zero dead zone!
                            if (res.hitClamp || rawSpan < minPinchSpanPx) {
                                pinchAnchorSpan = safeCurSpan
                                pinchAnchorDistance = res.distance
                            }
                        }
                        if (didZoom || didPan) {
                            val updated = ViewportCameraMath.applyDistanceAndPan(
                                cam = curCam,
                                targetDistance = targetDist,
                                normPanX = normPanX,
                                normPanY = normPanY
                            )
                            liveGestureCam = updated
                            liveCameraDirty = true
                            // Atomic volatile write — GLSurfaceView runs VSync-locked RENDERMODE_CONTINUOUSLY
                            // during active camera gestures, so zero requestRender() lock contention!
                            setLiveCamera(updated)
                            if (didPan) {
                                lastMultiX = cx
                                lastMultiY = cy
                            }
                        }
                    } else {
                        var didZoom = false
                        if (pointerCount == 2 && lastFallbackSpan >= minPinchSpanPx) {
                            val rawRatio = safeCurSpan / lastFallbackSpan
                            if (rawRatio.isFinite() && abs(rawRatio - 1f) > 0.0015f) {
                                onZoom(rawRatio.pow(ViewportCameraMath.PINCH_EXPONENT).coerceIn(0.35f, 2.85f))
                                lastFallbackSpan = safeCurSpan
                                didZoom = true
                            }
                        } else if (pointerCount == 2) {
                            lastFallbackSpan = safeCurSpan
                        }
                        if (didPan) {
                            onPan(normPanX, normPanY)
                            lastMultiX = cx
                            lastMultiY = cy
                        }
                        if (didZoom || didPan) requestRender()
                    }
                    moved = true
                } else if (pointerCount == 1 && maxPointersInGesture == 1) {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    val totalDist = hypot(ev.x - downX, ev.y - downY)
                    val activeThreshold = if (activeGizmoAxis != GizmoAxisHit.NONE || activeIkDragNodeId != null) {
                        4f * density
                    } else {
                        touchSlop
                    }
                    if (!moved && totalDist > activeThreshold) moved = true

                    val ikNode = activeIkDragNodeId
                    val ikLimb = activeIkDragLimb
                    val ikAnchor = activeIkAnchorWorld
                    val gAnchor = activeGizmoAnchorWorld

                    when {
                        activeSculptStroke -> {
                            onSculptRing(ev.x, ev.y, true)
                            val surfHit = raycastSelectedMeshSurface(ev.x, ev.y)
                            if (surfHit != null) {
                                val prev = sculptLastLocal ?: surfHit.localPos
                                val deltaLocal = surfHit.localPos - prev
                                sculptLastLocal = surfHit.localPos
                                onSculptDrag(surfHit.localPos, deltaLocal)
                                emitHint("Sculpting • 2-Finger Orbit")
                                requestRender()
                            }
                            moved = true
                        }
                        activeTexturePaintStroke -> {
                            val surfHit = raycastSelectedMeshSurface(ev.x, ev.y)
                            if (surfHit != null) {
                                onPaintTexture(surfHit.localPos, surfHit.triIndex, surfHit.u, surfHit.v, false)
                                emitHint("3D Texture Paint • Painting")
                                requestRender()
                            }
                            moved = true
                        }
                        activeWeightPaintStroke -> {
                            val hitLocal = raycastSelectedMesh(ev.x, ev.y)
                            if (hitLocal != null) {
                                val start = weightPaintStartLocal ?: hitLocal
                                val prev = weightPaintLastLocal ?: hitLocal
                                val dir = (hitLocal - prev).let { d -> if (d.length() > 1e-4f) d.normalized() else Vec3(0f, 1f, 0f) }
                                weightPaintLastLocal = hitLocal
                                onPaintWeight(hitLocal, dir, start)
                                emitHint("Weight Paint • Painting")
                                requestRender()
                            }
                            moved = true
                        }
                        ikNode != null && ikLimb != null && ikAnchor != null -> {
                            if (moved) {
                                if (!gestureUndoPushed) {
                                    gestureUndoPushed = true
                                    onBeginUndo()
                                }
                                if (!ikSelectedInGesture) {
                                    ikSelectedInGesture = true
                                    onSelectIk(ikNode, ikLimb)
                                }
                                val targetWorld = projectScreenDrag(ikAnchor, ev.x - downX, ev.y - downY)
                                onDragIk(ikNode, ikLimb, targetWorld)
                                emitHint("Dragging ${ikLimb.shortLabel} IK")
                                requestRender()
                            }
                        }
                        activeGizmoAxis != GizmoAxisHit.NONE && gAnchor != null -> {
                            if (moved) {
                                if (!gestureUndoPushed) {
                                    gestureUndoPushed = true
                                    onBeginUndo()
                                }
                                val cfg = getConfig()
                                val worldDelta = projectAxisDrag(gAnchor, activeGizmoAxis, dx, dy)
                                val dpDx = dx / density
                                val dpDy = dy / density
                                val liveBasis = activeGizmoBasis ?: GizmoBasis(gAnchor)
                                val rotAngleDeg = if (cfg.transformTool == TransformTool.ROTATE) {
                                    computeRotateAngle(liveBasis, activeGizmoAxis, lastX, lastY, ev.x, ev.y)
                                } else 0f
                                onDragGizmo(activeGizmoAxis, cfg.transformTool, worldDelta, dpDx, dpDy, rotAngleDeg)
                                if (cfg.transformTool == TransformTool.MOVE || activeGizmoAxis == GizmoAxisHit.ROOT_RING) {
                                    val nextOrigin = gAnchor + worldDelta
                                    activeGizmoAnchorWorld = nextOrigin
                                    activeGizmoBasis = liveBasis.copy(origin = nextOrigin)
                                }
                                val axisLabel = when (activeGizmoAxis) {
                                    GizmoAxisHit.X -> "X"
                                    GizmoAxisHit.Y -> "Y"
                                    GizmoAxisHit.Z -> "Z"
                                    GizmoAxisHit.ROOT_RING -> "Ground"
                                    GizmoAxisHit.EYE_LOOK_AT -> "Gaze"
                                    GizmoAxisHit.NONE -> ""
                                }
                                emitHint("${cfg.transformTool.label} • $axisLabel")
                                requestRender()
                            }
                        }
                        moved -> {
                            val dpDx = dx / density
                            val dpDy = dy / density
                            if (hasDirectCameraCommit()) {
                                val updated = ViewportCameraMath.applyOrbit(
                                    cam = ensureLiveCamera(),
                                    deltaYaw = -dpDx * 0.52f,
                                    deltaPitch = dpDy * 0.44f
                                )
                                liveGestureCam = updated
                                liveCameraDirty = true
                                setLiveCamera(updated)
                            } else {
                                onOrbit(-dpDx * 0.52f, dpDy * 0.44f)
                                requestRender()
                            }
                            emitHint("Orbit • 1-Finger Drag")
                        }
                    }
                    lastX = ev.x
                    lastY = ev.y
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIndex = ev.actionIndex
                val remaining = ev.pointerCount - 1
                if (remaining >= 2) {
                    val (cx, cy) = pointerCentroidExcluding(ev, upIndex)
                    lastMultiX = cx
                    lastMultiY = cy
                    resetPinchPointers(ev, excludeIndex = upIndex)
                    emitHint(if (remaining >= 3) "Pan • 3-Finger Drag" else "Pinch Zoom / Pan")
                } else if (remaining == 1) {
                    val remainingIdx = if (upIndex == 0) 1 else 0
                    lastX = ev.getX(remainingIdx)
                    lastY = ev.getY(remainingIdx)
                    pinchAnchorSpan = 0f
                    lastFallbackSpan = 0f
                    pinchPointerId0 = ev.getPointerId(remainingIdx)
                    pinchPointerId1 = -1
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.parent?.requestDisallowInterceptTouchEvent(false)
                val wasSculpting = activeSculptStroke
                if (activeSculptStroke) {
                    activeSculptStroke = false
                    sculptLastLocal = null
                    onSculptRing(0f, 0f, false)
                    onEndSculpt()
                }
                val wasPainting = wasSculpting || activeWeightPaintStroke || activeTexturePaintStroke
                activeWeightPaintStroke = false
                activeTexturePaintStroke = false
                weightPaintStartLocal = null
                weightPaintLastLocal = null
                val tappedIkNode = activeIkDragNodeId
                val tappedIkLimb = activeIkDragLimb
                val hadAxis = activeGizmoAxis != GizmoAxisHit.NONE
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoBasis = null
                activeGizmoAnchorWorld = null
                onActiveAxisChanged(GizmoAxisHit.NONE)
                gestureUndoPushed = false
                ikSelectedInGesture = false
                pinchAnchorSpan = 0f
                lastFallbackSpan = 0f
                pinchPointerId0 = -1
                pinchPointerId1 = -1
                commitLiveCameraIfNeeded()
                emitHint(null)
                if (hadAxis || wasPainting) requestRender()

                if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && maxPointersInGesture == 1) {
                    if (tappedIkNode != null && tappedIkLimb != null) {
                        onSelectIk(tappedIkNode, tappedIkLimb)
                        requestRender()
                    } else if (hadAxis) {
                        // Tapping a gizmo arrow, rotate arc, or X/Y/Z badge keeps the current object selected
                        // instead of ray-picking empty space behind the handle and accidentally deselecting.
                        requestRender()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 300L && hypot(ev.x - lastTapX, ev.y - lastTapY) < doubleTapRadiusPx) {
                            onDoubleTap()
                            lastTapTime = 0L
                        } else {
                            if (onTapPickOverride != null) {
                                onTapPickOverride(ev.x, ev.y)
                            } else {
                                val (pickedNode, pickedBone) = pickObject(ev.x, ev.y)
                                onSelect(pickedNode, pickedBone)
                            }
                            lastTapTime = now
                            lastTapX = ev.x
                            lastTapY = ev.y
                        }
                        requestRender()
                    }
                }
            }
        }
        true
    }
}

private fun pointerCentroid(ev: MotionEvent): Pair<Float, Float> {
    var sx = 0f
    var sy = 0f
    val count = ev.pointerCount.coerceAtLeast(1)
    for (i in 0 until count) {
        sx += ev.getX(i)
        sy += ev.getY(i)
    }
    return (sx / count) to (sy / count)
}

private fun pointerCentroidExcluding(ev: MotionEvent, excludeIndex: Int): Pair<Float, Float> {
    var sx = 0f
    var sy = 0f
    var count = 0
    for (i in 0 until ev.pointerCount) {
        if (i == excludeIndex) continue
        sx += ev.getX(i)
        sy += ev.getY(i)
        count++
    }
    val safeCount = count.coerceAtLeast(1)
    return (sx / safeCount) to (sy / safeCount)
}
