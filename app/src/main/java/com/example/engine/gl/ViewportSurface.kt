package com.example.engine.gl

import android.opengl.GLSurfaceView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.Vec3
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs

/**
 * Custom EGLConfigChooser requesting 24-bit depth + 4x MSAA for anti-aliased live 3D rendering,
 * gracefully falling back to 2x MSAA / 24-bit depth / 16-bit depth across all Android GPUs.
 */
private class StudioEglConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val attempts = listOf(
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 2, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 4, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, 4, EGL10.EGL_NONE
            ),
            intArrayOf(
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, 4, EGL10.EGL_NONE
            ),
            intArrayOf(EGL10.EGL_NONE)
        )
        val numConfig = IntArray(1)
        val configs = arrayOfNulls<EGLConfig>(1)
        for (spec in attempts) {
            if (egl.eglChooseConfig(display, spec, configs, 1, numConfig) && numConfig[0] > 0 && configs[0] != null) {
                return configs[0]!!
            }
        }
        error("No compatible OpenGL ES 3.0 EGLConfig found for 3D viewport")
    }
}

/**
 * Fluid gesture-based 3D Viewport Navigation Surface:
 * - 1-Finger Drag: Direct 3D IK diamond handle manipulation (when touching handle) or smooth camera orbit
 * - 1-Finger Tap / Double-Tap: Raycast object/bone selection or auto-focus selected object
 * - 2-Finger Pinch: Smooth pinch-to-zoom camera dolly
 * - 2-Finger Rotate: Two-finger twist and arc-rotate camera around subject
 * - 3-Finger Pan: Smooth three-finger screen-plane camera pan
 */
@Composable
fun ViewportSurface(
    renderConfig: RenderConfig,
    isPlaying: Boolean,
    onOrbit: (deltaYaw: Float, deltaPitch: Float) -> Unit,
    onPan: (deltaX: Float, deltaY: Float) -> Unit,
    onZoom: (zoomFactor: Float) -> Unit,
    onSelectNodeOrBone: (nodeId: String?, boneId: String?) -> Unit,
    onSelectIkLimb: ((nodeId: String, limb: IkLimb) -> Unit)? = null,
    onDragIkHandle: ((nodeId: String, limb: IkLimb, targetWorldPos: Vec3) -> Unit)? = null,
    onDoubleTapFocus: (() -> Unit)? = null,
    onGestureHintChanged: ((String?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val renderer = remember { GlSceneRenderer() }
    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestConfig by rememberUpdatedState(renderConfig)
    val latestOrbit by rememberUpdatedState(onOrbit)
    val latestPan by rememberUpdatedState(onPan)
    val latestZoom by rememberUpdatedState(onZoom)
    val latestSelect by rememberUpdatedState(onSelectNodeOrBone)
    val latestSelectIk by rememberUpdatedState(onSelectIkLimb)
    val latestDragIk by rememberUpdatedState(onDragIkHandle)
    val latestFocus by rememberUpdatedState(onDoubleTapFocus)
    val latestHint by rememberUpdatedState(onGestureHintChanged)

    LaunchedEffect(renderConfig, isPlaying) {
        renderer.config = renderConfig
        glViewRef?.let { view ->
            view.renderMode = if (isPlaying) {
                GLSurfaceView.RENDERMODE_CONTINUOUSLY
            } else {
                GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            view.requestRender()
        }
    }

    DisposableEffect(lifecycleOwner, glViewRef) {
        val view = glViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    view?.onResume()
                    view?.requestRender()
                }
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val view = glViewRef
            glViewRef = null
            if (view != null) {
                runCatching { view.queueEvent { renderer.releaseGl() } }
                runCatching { view.onPause() }
            }
        }
    }

    var lastTapMs by remember { mutableStateOf(0L) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("gl_3d_viewport")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val cfg = latestConfig

                    // Check if touch landed directly on a 3D IK diamond handle
                    val ikHit = if (cfg.ikEnabled && (cfg.editorMode == EditorMode.POSE || cfg.showSkeleton)) {
                        renderer.pickIkHandleAtScreenPoint(downPos.x, downPos.y)
                    } else null

                    var ikAnchorWorld: Vec3? = null
                    if (ikHit != null) {
                        latestSelectIk?.invoke(ikHit.first, ikHit.second)
                        ikAnchorWorld = renderer.getIkHandleWorldPos(ikHit.first, ikHit.second)
                    }

                    var totalMove = 0f
                    var prevSinglePos = downPos
                    var prevMultiCentroid: Offset? = null
                    var prevPointerCount = 1
                    var multiTouchUsed = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            val count = pressed.size
                            if (count != prevPointerCount) {
                                // Reset delta baseline smoothly on finger count transitions (no jump!)
                                prevPointerCount = count
                                prevMultiCentroid = if (count >= 2) event.calculateCentroid(useCurrent = true) else null
                                if (count == 1) prevSinglePos = pressed.first().position
                            }

                            when {
                                count >= 3 -> {
                                    // Dedicated 3-Finger Pan across the camera screen plane
                                    multiTouchUsed = true
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val prev = prevMultiCentroid
                                    prevMultiCentroid = centroid
                                    if (prev != null) {
                                        val delta = centroid - prev
                                        if (delta.getDistance() > 0.5f) {
                                            latestHint?.invoke("3-Finger Pan")
                                            latestPan(delta.x * 0.0065f, delta.y * 0.0065f)
                                        }
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }

                                count == 2 -> {
                                    // Simultaneous 2-Finger Pinch-to-Zoom + 2-Finger Rotate (twist & orbital arc)
                                    multiTouchUsed = true
                                    val zoom = event.calculateZoom()
                                    val twistDeg = event.calculateRotation()
                                    val move = event.calculatePan()
                                    prevMultiCentroid = event.calculateCentroid(useCurrent = true)

                                    val didZoom = abs(zoom - 1f) > 0.005f
                                    val didTwist = abs(twistDeg) > 0.28f
                                    val didArcRotate = move.getDistance() > 1.2f

                                    if (didZoom) {
                                        latestZoom(zoom)
                                    }
                                    if (didTwist || didArcRotate) {
                                        val yawDelta = (-twistDeg * 0.95f) + (-move.x * 0.26f)
                                        val pitchDelta = move.y * 0.24f
                                        latestOrbit(yawDelta, pitchDelta)
                                    }
                                    when {
                                        didZoom && (didTwist || didArcRotate) -> latestHint?.invoke("Pinch Zoom & Rotate")
                                        didZoom -> latestHint?.invoke("Pinch Zoom")
                                        didTwist || didArcRotate -> latestHint?.invoke("2-Finger Rotate")
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }

                                !multiTouchUsed -> {
                                    // 1-Finger: Direct 3D IK Handle Drag OR Smooth Single-Finger Orbit
                                    val change = pressed.first()
                                    val delta = change.position - prevSinglePos
                                    prevSinglePos = change.position
                                    totalMove += delta.getDistance()

                                    if (delta != Offset.Zero) {
                                        if (ikHit != null && ikAnchorWorld != null && latestDragIk != null) {
                                            latestHint?.invoke("IK Drag: ${ikHit.second.shortLabel}")
                                            val nextWorld = renderer.projectScreenDragToWorldPoint(ikAnchorWorld, delta.x, delta.y)
                                            ikAnchorWorld = nextWorld
                                            latestDragIk?.invoke(ikHit.first, ikHit.second, nextWorld)
                                            change.consume()
                                        } else if (totalMove > 6f) {
                                            latestHint?.invoke("Orbit")
                                            latestOrbit(-delta.x * 0.34f, delta.y * 0.34f)
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        latestHint?.invoke(null)
                    }

                    // Handle tap / double-tap if the user didn't drag or multi-touch
                    if (!multiTouchUsed && totalMove <= 10f && ikHit == null) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs < 290L) {
                            lastTapMs = 0L
                            latestFocus?.invoke()
                        } else {
                            lastTapMs = now
                            val (hitNode, hitBone) = renderer.pickAtScreenPoint(downPos.x, downPos.y)
                            latestSelect(hitNode, hitBone)
                        }
                    }
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(StudioEglConfigChooser())
                    preserveEGLContextOnPause = true
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    renderer.config = renderConfig
                    glViewRef = this
                }
            },
            update = { view ->
                renderer.config = renderConfig
                view.requestRender()
            }
        )
    }
}
