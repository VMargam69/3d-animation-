package com.example.engine.gl

import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs
import kotlin.math.hypot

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
    onSelectNodeOrBone: (nodeId: String?, boneId: String?) -> Unit,
    onSelectIkLimb: (nodeId: String, limb: IkLimb) -> Unit = { _, _ -> },
    onDragIkHandle: (nodeId: String, limb: IkLimb, worldTarget: Vec3) -> Unit = { _, _, _ -> },
    onDragGizmo: (
        axis: GizmoAxisHit,
        tool: TransformTool,
        worldDelta: Vec3,
        dpDx: Float,
        dpDy: Float,
        rotateDegDelta: Float?,
        signedAxisDelta: Float?
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onBeginGestureUndo: () -> Unit = {},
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
    val latestBeginUndo by rememberUpdatedState(onBeginGestureUndo)
    val latestDoubleTap by rememberUpdatedState(onDoubleTapFocus)
    val latestGestureHint by rememberUpdatedState(onGestureHintChanged)
    val latestConfig by rememberUpdatedState(renderConfig)
    val lifecycleOwner = LocalLifecycleOwner.current

    val glRenderer = remember { GlSceneRenderer() }
    val glSurfaceHolder = remember { AtomicReference<GLSurfaceView?>(null) }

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

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag("viewport_3d_surface"),
        factory = { ctx ->
            glRenderer.config = latestConfig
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
                    getSelectedGizmoBasis = { glRenderer.getSelectedGizmoBasis() },
                    setActiveDragAxis = { axis -> glRenderer.activeDragAxis = axis },
                    pickGizmoAxis = { x, y -> glRenderer.pickGizmoAxisAtScreenPoint(x, y) },
                    pickIk = { x, y -> glRenderer.pickIkHandleAtScreenPoint(x, y) },
                    getIkWorldPos = { nId, limb -> glRenderer.getIkHandleWorldPos(nId, limb) },
                    pickObject = { x, y -> glRenderer.pickAtScreenPoint(x, y) },
                    projectScreenDrag = { anchor, dx, dy -> glRenderer.projectScreenDragToWorldPoint(anchor, dx, dy) },
                    projectAxisDrag = { anchor, axis, dx, dy, dirOverride ->
                        glRenderer.projectAxisDragDelta(anchor, axis, dx, dy, dirOverride)
                    },
                    projectRotateDrag = { origin, axisDir, px, py, cx, cy, dens ->
                        glRenderer.projectRotateDragDegrees(origin, axisDir, px, py, cx, cy, dens)
                    },
                    onOrbit = { dy, dp -> latestOrbit(dy, dp) },
                    onPan = { nx, ny -> latestPan(nx, ny) },
                    onZoom = { z -> latestZoom(z) },
                    onSelect = { nId, bId -> latestSelect(nId, bId) },
                    onSelectIk = { nId, limb -> latestSelectIk(nId, limb) },
                    onDragIk = { nId, limb, target -> latestDragIk(nId, limb, target) },
                    onDragGizmo = { axis, tool, wDelta, dpDx, dpDy, rotDeg, axisDelta ->
                        latestDragGizmo(axis, tool, wDelta, dpDx, dpDy, rotDeg, axisDelta)
                    },
                    onBeginUndo = { latestBeginUndo() },
                    onDoubleTap = { latestDoubleTap() },
                    onHint = { latestGestureHint(it) },
                    requestRender = { requestRender() }
                )
                glSurfaceHolder.set(this)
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
private fun attachTouchController(
    view: android.view.View,
    getConfig: () -> RenderConfig,
    getSelectedGizmoBasis: () -> GizmoBasis?,
    setActiveDragAxis: (GizmoAxisHit) -> Unit,
    pickGizmoAxis: (Float, Float) -> GizmoAxisHit,
    pickIk: (Float, Float) -> Pair<String, IkLimb>?,
    getIkWorldPos: (String, IkLimb) -> Vec3?,
    pickObject: (Float, Float) -> Pair<String?, String?>,
    projectScreenDrag: (Vec3, Float, Float) -> Vec3,
    projectAxisDrag: (Vec3, GizmoAxisHit, Float, Float, Vec3?) -> Vec3,
    projectRotateDrag: (Vec3, Vec3, Float, Float, Float, Float, Float) -> Float,
    onOrbit: (Float, Float) -> Unit,
    onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onSelect: (String?, String?) -> Unit,
    onSelectIk: (String, IkLimb) -> Unit,
    onDragIk: (String, IkLimb, Vec3) -> Unit,
    onDragGizmo: (GizmoAxisHit, TransformTool, Vec3, Float, Float, Float?, Float?) -> Unit,
    onBeginUndo: () -> Unit,
    onDoubleTap: () -> Unit,
    onHint: (String?) -> Unit,
    requestRender: () -> Unit
) {
    val density = view.resources.displayMetrics.density.coerceAtLeast(1f)
    val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat().coerceIn(8f * density, 24f * density)
    val doubleTapRadiusPx = 38f * density

    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var lastMultiX = 0f
    var lastMultiY = 0f
    var lastPinchSpan = 0f
    var moved = false
    var maxPointersInGesture = 1
    var lastTapTime = 0L
    var lastTapX = 0f
    var lastTapY = 0f
    var gestureUndoPushed = false
    var ikSelectedInGesture = false
    var lastEmittedHint: String? = null

    fun emitHint(hint: String?) {
        if (lastEmittedHint != hint) {
            lastEmittedHint = hint
            onHint(hint)
        }
    }

    var activeIkDragNodeId: String? = null
    var activeIkDragLimb: IkLimb? = null
    var activeIkAnchorWorld: Vec3? = null

    var activeGizmoAxis: GizmoAxisHit = GizmoAxisHit.NONE
    var activeGizmoAnchorWorld: Vec3? = null
    var activeGizmoBasis: GizmoBasis? = null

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
                lastPinchSpan = 0f

                val ikHit = pickIk(ev.x, ev.y)
                if (ikHit != null) {
                    activeIkDragNodeId = ikHit.first
                    activeIkDragLimb = ikHit.second
                    activeIkAnchorWorld = getIkWorldPos(ikHit.first, ikHit.second)
                    activeGizmoAxis = GizmoAxisHit.NONE
                    activeGizmoAnchorWorld = null
                    activeGizmoBasis = null
                    setActiveDragAxis(GizmoAxisHit.NONE)
                } else {
                    activeIkDragNodeId = null
                    activeIkDragLimb = null
                    activeIkAnchorWorld = null
                    val gizmoHit = pickGizmoAxis(ev.x, ev.y)
                    if (gizmoHit != GizmoAxisHit.NONE) {
                        val cfg = getConfig()
                        val selId = cfg.selectedNodeId
                        val selNode = cfg.scene.nodes.firstOrNull { it.id == selId }
                        val isRiggedChar = selNode?.nodeType == NodeType.CHARACTER && selNode.skeleton != null
                        // O(1) lock-free read from the last rendered frame avoids UI-thread scene evaluation stalls
                        val resolvedBasis = getSelectedGizmoBasis() ?: run {
                            val evaluated = AnimationEvaluator.evaluate(cfg.scene, cfg.scene.timeline.currentFrame)
                            val st = selId?.let { evaluated.nodeStates[it] }
                            st?.let { SceneViewportPicker.extractOrthonormalGizmoBasis(it.worldMatrix, isRiggedChar) }
                        }
                        activeGizmoAxis = gizmoHit
                        activeGizmoBasis = resolvedBasis
                        activeGizmoAnchorWorld = resolvedBasis?.let { basis ->
                            if (gizmoHit == GizmoAxisHit.ROOT_RING && isRiggedChar) {
                                basis.origin - Vec3(0f, 0.92f, 0f)
                            } else {
                                basis.origin
                            }
                        }
                        setActiveDragAxis(gizmoHit)
                        requestRender()
                    } else {
                        activeGizmoAxis = GizmoAxisHit.NONE
                        activeGizmoAnchorWorld = null
                        activeGizmoBasis = null
                        setActiveDragAxis(GizmoAxisHit.NONE)
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                if (activeGizmoAxis != GizmoAxisHit.NONE) {
                    setActiveDragAxis(GizmoAxisHit.NONE)
                    requestRender()
                }
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoAnchorWorld = null
                activeGizmoBasis = null
                gestureUndoPushed = false
                ikSelectedInGesture = false
                val (cx, cy) = pointerCentroid(ev)
                lastMultiX = cx
                lastMultiY = cy
                lastPinchSpan = pointerSpan(ev)
                moved = true
                emitHint(if (pointerCount >= 3) "Pan • 3-Finger Drag" else "Pinch Zoom / Pan")
            }

            MotionEvent.ACTION_MOVE -> {
                if (pointerCount >= 2) {
                    maxPointersInGesture = maxOf(maxPointersInGesture, pointerCount)
                    val (cx, cy) = pointerCentroid(ev)
                    val curSpan = pointerSpan(ev)
                    val dx = cx - lastMultiX
                    val dy = cy - lastMultiY
                    val viewH = view.height.coerceAtLeast(1).toFloat()

                    var didZoom = false
                    var didPan = false

                    // 1. Direct zero-lag Pinch-to-Zoom (2 fingers)
                    if (pointerCount == 2 && lastPinchSpan >= 20f && curSpan >= 20f) {
                        val rawRatio = curSpan / lastPinchSpan
                        if (rawRatio.isFinite() && abs(rawRatio - 1f) > 0.0022f) {
                            val clampedFactor = rawRatio.coerceIn(0.72f, 1.38f)
                            onZoom(clampedFactor)
                            didZoom = true
                        }
                    }

                    // 2. 1:1 Screen-Plane Normalized Pan (2 or 3 fingers simultaneously with zoom)
                    val moveDist = hypot(dx, dy)
                    if (moveDist > 0.75f) {
                        val normDx = (dx / viewH).coerceIn(-0.45f, 0.45f)
                        val normDy = (dy / viewH).coerceIn(-0.45f, 0.45f)
                        onPan(normDx, normDy)
                        didPan = true
                    }

                    // Only advance anchors when a delta was applied (or initializing) so
                    // slow 60-120Hz micro-pinches and slow 2-finger pans accumulate cleanly.
                    if (didPan) {
                        lastMultiX = cx
                        lastMultiY = cy
                    }
                    if (didZoom || (lastPinchSpan < 20f && curSpan >= 20f)) {
                        lastPinchSpan = curSpan
                    }
                    moved = true

                    if (didZoom || didPan) {
                        emitHint(
                            when {
                                pointerCount >= 3 -> "Pan • 3-Finger Drag"
                                didZoom && didPan && moveDist > 4f -> "Zoom & Pan"
                                didZoom -> "Zoom • Pinch"
                                else -> "Pan • 2-Finger Drag"
                            }
                        )
                        requestRender()
                    }
                } else if (pointerCount == 1 && maxPointersInGesture == 1) {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    val totalDist = hypot(ev.x - downX, ev.y - downY)
                    if (!moved && totalDist > touchSlop) moved = true

                    val ikNode = activeIkDragNodeId
                    val ikLimb = activeIkDragLimb
                    val ikAnchor = activeIkAnchorWorld
                    val gAnchor = activeGizmoAnchorWorld

                    when {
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
                                emitHint("IK • ${ikLimb.shortLabel}")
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
                                val dpDx = dx / density
                                val dpDy = dy / density
                                // Refresh live local basis so Move & Rotate track the character continuously
                                val liveBasis = getSelectedGizmoBasis() ?: activeGizmoBasis
                                val isAxisHandle = activeGizmoAxis == GizmoAxisHit.X ||
                                    activeGizmoAxis == GizmoAxisHit.Y ||
                                    activeGizmoAxis == GizmoAxisHit.Z
                                val localAxisDir = if (isAxisHandle) liveBasis?.axisDirection(activeGizmoAxis) else null

                                if (cfg.transformTool == TransformTool.ROTATE && isAxisHandle) {
                                    val rotOrigin = liveBasis?.origin ?: gAnchor
                                    val rotAxis = localAxisDir ?: when (activeGizmoAxis) {
                                        GizmoAxisHit.X -> Vec3(1f, 0f, 0f)
                                        GizmoAxisHit.Y -> Vec3(0f, 1f, 0f)
                                        else -> Vec3(0f, 0f, 1f)
                                    }
                                    val rotDeg = projectRotateDrag(rotOrigin, rotAxis, lastX, lastY, ev.x, ev.y, density)
                                    onDragGizmo(activeGizmoAxis, cfg.transformTool, Vec3.ZERO, dpDx, dpDy, rotDeg, null)
                                } else {
                                    val worldDelta = projectAxisDrag(gAnchor, activeGizmoAxis, dx, dy, localAxisDir)
                                    val signedAxisDelta = localAxisDir?.let { worldDelta.dot(it) }
                                    onDragGizmo(activeGizmoAxis, cfg.transformTool, worldDelta, dpDx, dpDy, null, signedAxisDelta)
                                    if (cfg.transformTool == TransformTool.MOVE || activeGizmoAxis == GizmoAxisHit.ROOT_RING) {
                                        activeGizmoAnchorWorld = gAnchor + worldDelta
                                        activeGizmoBasis = liveBasis?.copy(origin = liveBasis.origin + worldDelta)
                                    }
                                }

                                emitHint(
                                    when (activeGizmoAxis) {
                                        GizmoAxisHit.ROOT_RING -> "Move • Ground"
                                        GizmoAxisHit.EYE_LOOK_AT -> "Look • Head"
                                        else -> "${cfg.transformTool.label} • ${activeGizmoAxis.name}"
                                    }
                                )
                                requestRender()
                            }
                        }
                        moved -> {
                            val dpDx = dx / density
                            val dpDy = dy / density
                            onOrbit(-dpDx * 0.52f, dpDy * 0.44f)
                            emitHint("Orbit • 1-Finger Drag")
                            requestRender()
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
                    lastPinchSpan = pointerSpanExcluding(ev, upIndex)
                } else if (remaining == 1) {
                    val remainingIdx = if (upIndex == 0) 1 else 0
                    lastX = ev.getX(remainingIdx)
                    lastY = ev.getY(remainingIdx)
                    lastPinchSpan = 0f
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.parent?.requestDisallowInterceptTouchEvent(false)
                val tappedIkNode = activeIkDragNodeId
                val tappedIkLimb = activeIkDragLimb
                val hadGizmoHighlight = activeGizmoAxis != GizmoAxisHit.NONE
                activeIkDragNodeId = null
                activeIkDragLimb = null
                activeIkAnchorWorld = null
                activeGizmoAxis = GizmoAxisHit.NONE
                activeGizmoAnchorWorld = null
                activeGizmoBasis = null
                setActiveDragAxis(GizmoAxisHit.NONE)
                gestureUndoPushed = false
                ikSelectedInGesture = false
                lastPinchSpan = 0f
                emitHint(null)
                if (hadGizmoHighlight) requestRender()

                if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && maxPointersInGesture == 1) {
                    if (tappedIkNode != null && tappedIkLimb != null) {
                        onSelectIk(tappedIkNode, tappedIkLimb)
                        requestRender()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 300L && hypot(ev.x - lastTapX, ev.y - lastTapY) < doubleTapRadiusPx) {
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

private fun pointerSpan(ev: MotionEvent): Float {
    if (ev.pointerCount < 2) return 0f
    return hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0))
}

private fun pointerSpanExcluding(ev: MotionEvent, excludeIndex: Int): Float {
    var firstIdx = -1
    var secondIdx = -1
    for (i in 0 until ev.pointerCount) {
        if (i == excludeIndex) continue
        if (firstIdx == -1) firstIdx = i else {
            secondIdx = i
            break
        }
    }
    if (firstIdx == -1 || secondIdx == -1) return 0f
    return hypot(ev.getX(secondIdx) - ev.getX(firstIdx), ev.getY(secondIdx) - ev.getY(firstIdx))
}
