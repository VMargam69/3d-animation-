package com.example.engine.gl

import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.filament.FilamentSceneRenderer
import com.example.engine.filament.GizmoAxisHit
import com.example.engine.model.IkLimb
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import kotlin.math.hypot

/**
 * High-performance Google Filament PBR 3D Viewport Surface (with automatic graceful OpenGL ES 3.0
 * fallback on headless/Robolectric or legacy devices lacking native Filament `.so` support).
 *
 * Touch gesture contract:
 * - 1-finger tap: Pick object / bone / IK handle
 * - 1-finger drag on 3D Move/Rotate/Scale Gizmo axis: Smooth axis-constrained transform
 * - 1-finger drag on IK Handle / Ground Root Ring / Eye Look-At: Live 3D pose manipulation
 * - 1-finger drag on empty space: Orbit camera
 * - 2-finger pinch + drag: Zoom & Pan simultaneously
 * - 3-finger drag: Pan camera
 * - Double-tap: Frame selected object
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun ViewportSurface(
    renderConfig: RenderConfig,
    isPlaying: Boolean,
    onOrbit: (deltaYaw: Float, deltaPitch: Float) -> Unit,
    onPan: (deltaX: Float, deltaY: Float) -> Unit,
    onZoom: (factor: Float) -> Unit,
    onSelectNodeOrBone: (nodeId: String?, boneId: String?) -> Unit,
    onSelectIkLimb: (nodeId: String, limb: IkLimb) -> Unit = { _, _ -> },
    onDragIkHandle: (nodeId: String, limb: IkLimb, worldTarget: Vec3) -> Unit = { _, _, _ -> },
    onDragGizmo: (axis: GizmoAxisHit, tool: TransformTool, worldDelta: Vec3, screenDx: Float, screenDy: Float) -> Unit = { _, _, _, _, _ -> },
    onDoubleTapFocus: () -> Unit,
    onGestureHintChanged: (String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val latestOrbit by rememberUpdatedState(onOrbit)
    val latestPan by rememberUpdatedState(onPan)
    val latestZoom by rememberUpdatedState(onZoom)
    val latestSelect by rememberUpdatedState(onSelectNodeOrBone)
    val latestSelectIk by rememberUpdatedState(onSelectIkLimb)
    val latestDragIk by rememberUpdatedState(onDragIkHandle)
    val latestDragGizmo by rememberUpdatedState(onDragGizmo)
    val latestDoubleTap by rememberUpdatedState(onDoubleTapFocus)
    val latestGestureHint by rememberUpdatedState(onGestureHintChanged)
    val latestConfig by rememberUpdatedState(renderConfig)
    val lifecycleOwner = LocalLifecycleOwner.current

    val useFilament = remember { FilamentSceneRenderer.isNativeFilamentAvailable() }

    if (useFilament) {
        val filamentRenderer = remember { FilamentSceneRenderer() }
        var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
        var isResumed by remember { mutableStateOf(true) }

        filamentRenderer.config = renderConfig

        DisposableEffect(lifecycleOwner, filamentRenderer) {
            val choreographer = Choreographer.getInstance()
            val frameCallback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (isResumed) {
                        filamentRenderer.renderLiveFrame(frameTimeNanos)
                        choreographer.postFrameCallback(this)
                    }
                }
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        isResumed = true
                        choreographer.removeFrameCallback(frameCallback)
                        choreographer.postFrameCallback(frameCallback)
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        isResumed = false
                        choreographer.removeFrameCallback(frameCallback)
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            choreographer.postFrameCallback(frameCallback)
            onDispose {
                isResumed = false
                choreographer.removeFrameCallback(frameCallback)
                lifecycleOwner.lifecycle.removeObserver(observer)
                filamentRenderer.release()
                surfaceViewRef = null
            }
        }

        AndroidView(
            modifier = modifier
                .fillMaxSize()
                .testTag("viewport_3d_surface"),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    filamentRenderer.attachToSurfaceView(this)
                    attachTouchController(
                        view = this,
                        getConfig = { latestConfig },
                        pickGizmoAxis = { x, y -> filamentRenderer.pickGizmoAxisAtScreenPoint(x, y) },
                        pickIk = { x, y -> filamentRenderer.pickIkHandleAtScreenPoint(x, y) },
                        getIkWorldPos = { nId, limb -> filamentRenderer.getIkHandleWorldPos(nId, limb) },
                        pickObject = { x, y -> filamentRenderer.pickAtScreenPoint(x, y) },
                        projectScreenDrag = { anchor, dx, dy -> filamentRenderer.projectScreenDragToWorldPoint(anchor, dx, dy) },
                        projectAxisDrag = { anchor, axis, dx, dy -> filamentRenderer.projectAxisDragDelta(anchor, axis, dx, dy) },
                        onOrbit = { dy, dp -> latestOrbit(dy, dp) },
                        onPan = { dx, dy -> latestPan(dx, dy) },
                        onZoom = { z -> latestZoom(z) },
                        onSelect = { nId, bId -> latestSelect(nId, bId) },
                        onSelectIk = { nId, limb -> latestSelectIk(nId, limb) },
                        onDragIk = { nId, limb, target -> latestDragIk(nId, limb, target) },
                        onDragGizmo = { axis, tool, wDelta, dx, dy -> latestDragGizmo(axis, tool, wDelta, dx, dy) },
                        onDoubleTap = { latestDoubleTap() },
                        onHint = { latestGestureHint(it) },
                        requestRender = {}
                    )
                    surfaceViewRef = this
                }
            },
            update = {
                filamentRenderer.config = renderConfig
            }
        )
    } else {
        // Headless / Robolectric / Legacy OpenGL ES 3.0 Fallback
        val glRenderer = remember { GlSceneRenderer() }
        var glSurfaceRef by remember { mutableStateOf<GLSurfaceView?>(null) }

        DisposableEffect(lifecycleOwner, glSurfaceRef) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> glSurfaceRef?.onResume()
                    Lifecycle.Event.ON_PAUSE -> glSurfaceRef?.onPause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                glSurfaceRef?.queueEvent { glRenderer.releaseGl() }
                glSurfaceRef?.onPause()
                glSurfaceRef = null
            }
        }

        AndroidView(
            modifier = modifier
                .fillMaxSize()
                .testTag("viewport_3d_surface"),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 24, 0)
                    preserveEGLContextOnPause = true
                    setRenderer(glRenderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    attachTouchController(
                        view = this,
                        getConfig = { latestConfig },
                        pickGizmoAxis = { _, _ -> GizmoAxisHit.NONE },
                        pickIk = { x, y -> glRenderer.pickIkHandleAtScreenPoint(x, y) },
                        getIkWorldPos = { nId, limb -> glRenderer.getIkHandleWorldPos(nId, limb) },
                        pickObject = { x, y -> glRenderer.pickAtScreenPoint(x, y) },
                        projectScreenDrag = { anchor, dx, dy -> glRenderer.projectScreenDragToWorldPoint(anchor, dx, dy) },
                        projectAxisDrag = { _, _, _, _ -> Vec3.ZERO },
                        onOrbit = { dy, dp -> latestOrbit(dy, dp) },
                        onPan = { dx, dy -> latestPan(dx, dy) },
                        onZoom = { z -> latestZoom(z) },
                        onSelect = { nId, bId -> latestSelect(nId, bId) },
                        onSelectIk = { nId, limb -> latestSelectIk(nId, limb) },
                        onDragIk = { nId, limb, target -> latestDragIk(nId, limb, target) },
                        onDragGizmo = { axis, tool, wDelta, dx, dy -> latestDragGizmo(axis, tool, wDelta, dx, dy) },
                        onDoubleTap = { latestDoubleTap() },
                        onHint = { latestGestureHint(it) },
                        requestRender = { requestRender() }
                    )
                    glSurfaceRef = this
                }
            },
            update = { view ->
                glRenderer.config = renderConfig
                view.renderMode = if (isPlaying) {
                    GLSurfaceView.RENDERMODE_CONTINUOUSLY
                } else {
                    GLSurfaceView.RENDERMODE_WHEN_DIRTY
                }
                view.requestRender()
            }
        )
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun attachTouchController(
    view: android.view.View,
    getConfig: () -> RenderConfig,
    pickGizmoAxis: (Float, Float) -> GizmoAxisHit,
    pickIk: (Float, Float) -> Pair<String, IkLimb>?,
    getIkWorldPos: (String, IkLimb) -> Vec3?,
    pickObject: (Float, Float) -> Pair<String?, String?>,
    projectScreenDrag: (Vec3, Float, Float) -> Vec3,
    projectAxisDrag: (Vec3, GizmoAxisHit, Float, Float) -> Vec3,
    onOrbit: (Float, Float) -> Unit,
    onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (String?, String?) -> Unit,
    onSelectIk: (String, IkLimb) -> Unit,
    onDragIk: (String, IkLimb, Vec3) -> Unit,
    onDragGizmo: (GizmoAxisHit, TransformTool, Vec3, Float, Float) -> Unit,
    onDoubleTap: () -> Unit,
    onHint: (String?) -> Unit,
    requestRender: () -> Unit
) {
    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var lastMultiX = 0f
    var lastMultiY = 0f
    var moved = false
    var maxPointersInGesture = 1
    var lastTapTime = 0L
    var lastTapX = 0f
    var lastTapY = 0f

    var activeIkDragNodeId: String? = null
    var activeIkDragLimb: IkLimb? = null
    var activeIkAnchorWorld: Vec3? = null

    var activeGizmoAxis: GizmoAxisHit = GizmoAxisHit.NONE
    var activeGizmoAnchorWorld: Vec3? = null

    val scaleDetector = ScaleGestureDetector(
        view.context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                if (factor.isFinite() && factor in 0.5f..2.0f) {
                    onZoom(factor)
                    onHint("Zoom • Pinch")
                    requestRender()
                }
                return true
            }
        }
    )

    view.setOnTouchListener { _, ev ->
        scaleDetector.onTouchEvent(ev)
        val pointerCount = ev.pointerCount

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = ev.x
                lastY = ev.y
                downX = ev.x
                downY = ev.y
                moved = false
                maxPointersInGesture = 1

                val ikHit = pickIk(ev.x, ev.y)
                if (ikHit != null) {
                    activeIkDragNodeId = ikHit.first
                    activeIkDragLimb = ikHit.second
                    activeIkAnchorWorld = getIkWorldPos(ikHit.first, ikHit.second)
                    activeGizmoAxis = GizmoAxisHit.NONE
                    onSelectIk(ikHit.first, ikHit.second)
                    onHint("Dragging ${ikHit.second.shortLabel} IK")
                    requestRender()
                } else {
                    activeIkDragNodeId = null
                    activeIkDragLimb = null
                    activeIkAnchorWorld = null
                    val gizmoHit = pickGizmoAxis(ev.x, ev.y)
                    if (gizmoHit != GizmoAxisHit.NONE) {
                        val cfg = getConfig()
                        val selId = cfg.selectedNodeId
                        val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
                        val st = selId?.let { evaluated.nodeStates[it] }
                        activeGizmoAxis = gizmoHit
                        activeGizmoAnchorWorld = st?.let { Vec3(it.worldMatrix[12], it.worldMatrix[13], it.worldMatrix[14]) }
                        onHint("${cfg.transformTool.label} • ${gizmoHit.name}")
                    } else {
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoAnchorWorld = null
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoAnchorWorld = null
                val (cx, cy) = pointerCentroid(ev)
                lastMultiX = cx
                lastMultiY = cy
                moved = true
                onHint(if (pointerCount >= 3) "Pan • 3-Finger Drag" else "Zoom / Pan • 2 Fingers")
            }

            MotionEvent.ACTION_MOVE -> {
                if (pointerCount >= 2) {
                    maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                    val (cx, cy) = pointerCentroid(ev)
                    val dx = cx - lastMultiX
                    val dy = cy - lastMultiY
                    if (hypot(dx, dy) > 1.5f) {
                        onPan(dx, dy)
                        requestRender()
                    }
                    lastMultiX = cx
                    lastMultiY = cy
                    moved = true
                } else if (pointerCount == 1 && !scaleDetector.isInProgress && maxPointersInGesture == 1) {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    val totalDist = hypot(ev.x - downX, ev.y - downY)
                    if (totalDist > 7f) moved = true

                    val ikNode = activeIkDragNodeId
                    val ikLimb = activeIkDragLimb
                    val ikAnchor = activeIkAnchorWorld
                    val gAnchor = activeGizmoAnchorWorld

                    when {
                        ikNode != null && ikLimb != null && ikAnchor != null -> {
                            if (moved) {
                                val targetWorld = projectScreenDrag(ikAnchor, ev.x - downX, ev.y - downY)
                                onDragIk(ikNode, ikLimb, targetWorld)
                                requestRender()
                            }
                        }
                        activeGizmoAxis != GizmoAxisHit.NONE && gAnchor != null -> {
                            if (moved) {
                                val worldDelta = projectAxisDrag(gAnchor, activeGizmoAxis, dx, dy)
                                onDragGizmo(activeGizmoAxis, getConfig().transformTool, worldDelta, dx, dy)
                                activeGizmoAnchorWorld = gAnchor + worldDelta
                                requestRender()
                            }
                        }
                        moved -> {
                            onOrbit(-dx * 0.34f, dy * 0.28f)
                            onHint("Orbit • 1-Finger Drag")
                            requestRender()
                        }
                    }
                    lastX = ev.x
                    lastY = ev.y
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (ev.pointerCount - 1 == 1) {
                    val remainingIdx = if (ev.actionIndex == 0) 1 else 0
                    lastX = ev.getX(remainingIdx)
                    lastY = ev.getY(remainingIdx)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasIk = activeIkDragNodeId != null
                val wasGizmo = activeGizmoAxis != GizmoAxisHit.NONE
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoAnchorWorld = null
                onHint(null)

                if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && maxPointersInGesture == 1 && !wasIk && !wasGizmo) {
                    val now = System.currentTimeMillis()
                    if (now - lastTapTime < 280L && hypot(ev.x - lastTapX, ev.y - lastTapY) < 60f) {
                        onDoubleTap()
                        lastTapTime = 0L
                    } else {
                        val (pickedNode, pickedBone) = pickObject(ev.x, ev.y)
                        onSelect(pickedNode, pickedBone)
                        lastTapTime = now
                        lastTapX = ev.x
                        lastTapY = ev.y
                    }
                    requestRender()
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
