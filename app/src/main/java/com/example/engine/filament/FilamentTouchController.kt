package com.example.engine.filament

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoBasis
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.gl.ViewportCameraMath
import com.example.engine.model.IkLimb
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Pure Android View multi-touch orbit, pan, pinch-zoom, gizmo-drag, IK-drag, sculpt,
 * weight-paint, texture-paint, and tap-pick gesture controller for Google Filament viewports.
 * Zero legacy view / OpenGL ES imports.
 */
@SuppressLint("ClickableViewAccessibility")
internal fun attachTouchController(
    view: View,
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
    onTapPickOverride: ((Float, Float) -> Unit)? = null,
    onUserInteraction: (() -> Unit)? = null,
    resolveActiveCameraPose: (() -> com.example.engine.animation.ResolvedCameraPose?)? = null
) {
    val density = view.resources.displayMetrics.density.coerceAtLeast(1f)
    val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat().coerceIn(8f * density, 24f * density)
    val doubleTapRadiusPx = 38f * density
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
        val rawInitial = getLiveCamera()
        val initial = if (rawInitial.preset == com.example.engine.model.CameraPreset.CAMERA_VIEW) {
            val pose = resolveActiveCameraPose?.invoke()
            if (pose != null) ViewportCameraMath.unlockCameraFromPose(rawInitial, pose) else rawInitial
        } else {
            rawInitial
        }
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
        onUserInteraction?.invoke()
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
                                val rawWorldDelta = projectAxisDrag(gAnchor, activeGizmoAxis, dx, dy)
                                val refDist = getLiveCamera().distance.coerceIn(
                                    SceneViewportPicker.MIN_CAMERA_DISTANCE,
                                    SceneViewportPicker.MAX_CAMERA_DISTANCE
                                )
                                val maxStep = (refDist * 0.35f).coerceIn(0.5f, 12.0f)
                                val deltaLen = rawWorldDelta.length()
                                val worldDelta = if (!deltaLen.isFinite()) {
                                    Vec3.ZERO
                                } else if (
                                    (cfg.transformTool == TransformTool.MOVE || activeGizmoAxis == GizmoAxisHit.ROOT_RING) &&
                                    deltaLen > maxStep && deltaLen > 1e-6f
                                ) {
                                    rawWorldDelta * (maxStep / deltaLen)
                                } else {
                                    rawWorldDelta
                                }
                                val dpDx = dx / density
                                val dpDy = dy / density
                                val liveBasis = activeGizmoBasis ?: GizmoBasis(gAnchor)
                                val rawRotDeg = if (cfg.transformTool == TransformTool.ROTATE) {
                                    computeRotateAngle(liveBasis, activeGizmoAxis, lastX, lastY, ev.x, ev.y)
                                } else 0f
                                val rotAngleDeg = if (rawRotDeg.isFinite()) rawRotDeg.coerceIn(-22f, 22f) else 0f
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
