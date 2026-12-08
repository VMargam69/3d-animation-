package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.model.CameraPreset
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.ProjectTelemetryBuilder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class MultiAngleShotSpec(
    val fileName: String,
    val badgeLabel: String,
    val camera: ViewportCameraState,
    val useActiveDirectorCamera: Boolean = false,
    val focusNodeId: String? = null,
    val showHeightRuler: Boolean = false,
    val heightRulerMeters: Float = 1.75f
)

data class CapturedShotSummary(
    val fileName: String,
    val badgeLabel: String,
    val byteSize: Int,
    val usedHardwareGl: Boolean
)

/**
 * Low-RAM (< 15 MB peak) sequential multi-angle 3D screenshot capture pipeline.
 *
 * Uses ONE reused 1280x720 offscreen OpenGL ES 3.0 Pbuffer + ONE reused Bitmap,
 * draws crisp annotated HUD overlays (angle badge, metric scale bar, 3D axis compass,
 * hero callout labels, and vertical height ruler for character turnarounds),
 * compresses immediately to JPEG (quality = 82), streams into ZipOutputStream,
 * and recycles the temporary Bitmap in `finally`.
 */
object MultiAngleSnapshotRenderer {

    const val CAPTURE_WIDTH: Int = 1280
    const val CAPTURE_HEIGHT: Int = 720
    const val JPEG_QUALITY: Int = 82
    const val MAX_TOTAL_SHOTS: Int = 10
    const val MIN_HERO_HEIGHT_FRACTION: Float = 0.06f

    /**
     * Deterministically plans 6 wide views + up to 4 smart extra close-ups (strictly <= 10 total).
     * Pure Kotlin math — 100% testable on JVM without EGL.
     */
    fun planShotList(
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null
    ): List<MultiAngleShotSpec> {
        if (mode == AiPromptMode.CHARACTER_BUILDER) {
            return planCharacterTurnaroundShots(scene, selectedNodeId)
        }

        val bounds = ProjectTelemetryBuilder.computeSceneMapBounds(scene)
        val span = max(max(bounds.width, bounds.depth), bounds.height).coerceIn(2.0f, 160.0f)
        val wideDist = (span * 1.18f).coerceIn(4.5f, 180.0f)
        val topDist = (max(bounds.width, bounds.depth) * 0.85f).coerceIn(5.0f, 180.0f)
        val target = bounds.center

        val wideShots = mutableListOf(
            MultiAngleShotSpec(
                fileName = "01_persp_hero.jpg",
                badgeLabel = "PERSP HERO (3/4 FRONT)",
                camera = ViewportCameraState(target = target, yawDeg = 34f, pitchDeg = 22f, distance = wideDist, preset = CameraPreset.FREE)
            ),
            MultiAngleShotSpec(
                fileName = "02_persp_back.jpg",
                badgeLabel = "PERSP BACK (3/4 REAR)",
                camera = ViewportCameraState(target = target, yawDeg = -146f, pitchDeg = 24f, distance = wideDist, preset = CameraPreset.FREE)
            ),
            MultiAngleShotSpec(
                fileName = "03_front.jpg",
                badgeLabel = "FRONT VIEW",
                camera = ViewportCameraState(target = target, yawDeg = 0f, pitchDeg = 8f, distance = wideDist, preset = CameraPreset.FREE)
            ),
            MultiAngleShotSpec(
                fileName = "04_side.jpg",
                badgeLabel = "SIDE VIEW (+X)",
                camera = ViewportCameraState(target = target, yawDeg = 90f, pitchDeg = 10f, distance = wideDist, preset = CameraPreset.FREE)
            ),
            MultiAngleShotSpec(
                fileName = "05_top_map.jpg",
                badgeLabel = "TOP MAP",
                camera = ViewportCameraState(target = target, yawDeg = 0f, pitchDeg = 86f, distance = topDist, orthographic = true, preset = CameraPreset.FREE)
            ),
            MultiAngleShotSpec(
                fileName = "06_active_cam.jpg",
                badgeLabel = "ACTIVE CAMERA",
                camera = scene.viewportCamera.copy(
                    preset = if (scene.nodes.any { it.nodeType == NodeType.CAMERA }) CameraPreset.CAMERA_VIEW else CameraPreset.FREE
                ),
                useActiveDirectorCamera = scene.nodes.any { it.nodeType == NodeType.CAMERA }
            )
        )

        // Smart Extra Coverage Check: find characters / hero objects occluded or < 6% frame height
        val heroCandidates = selectHeroFocusCandidates(scene, selectedNodeId)
        val extraShots = ArrayList<MultiAngleShotSpec>()
        val aspect = CAPTURE_WIDTH.toFloat() / CAPTURE_HEIGHT.toFloat()

        for (hero in heroCandidates) {
            if (wideShots.size + extraShots.size >= MAX_TOTAL_SHOTS) break
            val needsCloseup = needsExtraFocusShot(hero, scene, wideShots, aspect)
            if (needsCloseup) {
                val b = ProjectTelemetryBuilder.computeNodeWorldBounds(hero)
                val h = (b.max.y - b.min.y).coerceAtLeast(0.5f)
                val w = (b.max.x - b.min.x).coerceAtLeast(0.5f)
                val d = (b.max.z - b.min.z).coerceAtLeast(0.5f)
                val focusCenter = Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
                val focusDist = (max(h, max(w, d)) * 1.65f).coerceIn(1.6f, 24.0f)
                val safeSlug = hero.name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(18).ifBlank { "hero" }
                val idx = wideShots.size + extraShots.size + 1
                extraShots.add(
                    MultiAngleShotSpec(
                        fileName = String.format(Locale.US, "%02d_focus_%s.jpg", idx, safeSlug),
                        badgeLabel = "FOCUS: ${hero.name.take(20).uppercase(Locale.US)}",
                        camera = ViewportCameraState(
                            target = focusCenter,
                            yawDeg = 28f,
                            pitchDeg = 14f,
                            distance = focusDist,
                            preset = CameraPreset.FREE
                        ),
                        focusNodeId = hero.id
                    )
                )
            }
        }

        return (wideShots + extraShots).take(MAX_TOTAL_SHOTS)
    }

    private fun planCharacterTurnaroundShots(
        scene: SceneDocument,
        selectedNodeId: String?
    ): List<MultiAngleShotSpec> {
        val targetNode = scene.nodes.firstOrNull { it.id == selectedNodeId && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT }
            ?: scene.nodes.firstOrNull { it.skeleton != null && it.skeleton.bones.isNotEmpty() }
            ?: scene.nodes.firstOrNull { it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT }

        val center: Vec3
        val heightM: Float
        val dist: Float
        val faceCenter: Vec3
        if (targetNode != null) {
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(targetNode)
            heightM = (b.max.y - b.min.y).coerceIn(0.4f, 12.0f)
            val span = max(heightM, max(b.max.x - b.min.x, b.max.z - b.min.z))
            center = Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
            dist = (span * 1.55f).coerceIn(1.8f, 18.0f)
            faceCenter = Vec3(center.x, b.min.y + heightM * 0.84f, center.z)
        } else {
            heightM = 1.75f
            center = Vec3(0f, 0.88f, 0f)
            dist = 2.9f
            faceCenter = Vec3(0f, 1.52f, 0f)
        }

        return listOf(
            MultiAngleShotSpec(
                fileName = "01_front.jpg",
                badgeLabel = "TURNAROUND: FRONT",
                camera = ViewportCameraState(target = center, yawDeg = 0f, pitchDeg = 4f, distance = dist, preset = CameraPreset.FREE),
                focusNodeId = targetNode?.id,
                showHeightRuler = true,
                heightRulerMeters = heightM
            ),
            MultiAngleShotSpec(
                fileName = "02_side.jpg",
                badgeLabel = "TURNAROUND: SIDE (+X)",
                camera = ViewportCameraState(target = center, yawDeg = 90f, pitchDeg = 4f, distance = dist, preset = CameraPreset.FREE),
                focusNodeId = targetNode?.id,
                showHeightRuler = true,
                heightRulerMeters = heightM
            ),
            MultiAngleShotSpec(
                fileName = "03_back.jpg",
                badgeLabel = "TURNAROUND: BACK",
                camera = ViewportCameraState(target = center, yawDeg = 180f, pitchDeg = 4f, distance = dist, preset = CameraPreset.FREE),
                focusNodeId = targetNode?.id,
                showHeightRuler = true,
                heightRulerMeters = heightM
            ),
            MultiAngleShotSpec(
                fileName = "04_hero_3quarter.jpg",
                badgeLabel = "TURNAROUND: 3/4 HERO",
                camera = ViewportCameraState(target = center, yawDeg = 32f, pitchDeg = 12f, distance = dist, preset = CameraPreset.FREE),
                focusNodeId = targetNode?.id,
                showHeightRuler = true,
                heightRulerMeters = heightM
            ),
            MultiAngleShotSpec(
                fileName = "05_face_closeup.jpg",
                badgeLabel = "FACE / HEAD CLOSE-UP",
                camera = ViewportCameraState(target = faceCenter, yawDeg = 14f, pitchDeg = 6f, distance = (heightM * 0.58f).coerceIn(0.65f, 4.0f), preset = CameraPreset.FREE),
                focusNodeId = targetNode?.id,
                showHeightRuler = false,
                heightRulerMeters = heightM
            ),
            MultiAngleShotSpec(
                fileName = "06_active_cam.jpg",
                badgeLabel = "ACTIVE VIEWPORT",
                camera = scene.viewportCamera,
                useActiveDirectorCamera = false,
                focusNodeId = targetNode?.id
            )
        )
    }

    internal fun selectHeroFocusCandidates(scene: SceneDocument, selectedNodeId: String?): List<SceneNode> {
        val (individual, _) = ProjectTelemetryBuilder.partitionWithSmartFolding(scene.nodes, selectedNodeId)
        val riggedChars = scene.nodes.filter {
            it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT &&
                it.skeleton != null && it.skeleton.bones.isNotEmpty()
        }
        val combined = LinkedHashMap<String, SceneNode>()
        riggedChars.forEach { combined[it.id] = it }
        individual
            .filter { it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT && !it.isWaterSurface && it.landscapeConfig == null }
            .forEach { combined.putIfAbsent(it.id, it) }

        return combined.values
            .sortedWith(
                compareByDescending<SceneNode> { it.id == selectedNodeId }
                    .thenByDescending { it.skeleton != null && it.skeleton.bones.isNotEmpty() }
                    .thenByDescending { it.facialExpression != null || it.locomotionConfig != null }
            )
            .take(8)
    }

    internal fun needsExtraFocusShot(
        hero: SceneNode,
        scene: SceneDocument,
        wideShots: List<MultiAngleShotSpec>,
        aspect: Float
    ): Boolean {
        val heroBounds = ProjectTelemetryBuilder.computeNodeWorldBounds(hero)
        val heroH = (heroBounds.max.y - heroBounds.min.y).coerceAtLeast(0.05f)
        val heroCenter = Vec3(
            (heroBounds.min.x + heroBounds.max.x) * 0.5f,
            (heroBounds.min.y + heroBounds.max.y) * 0.5f,
            (heroBounds.min.z + heroBounds.max.z) * 0.5f
        )

        val fovRad = Math.toRadians(SceneViewportPicker.CAMERA_FOV_DEG.toDouble()).toFloat()
        val tanHalfFovY = tan(fovRad * 0.5f).coerceAtLeast(0.05f)
        val tanHalfFovX = tanHalfFovY * aspect.coerceAtLeast(0.5f)

        var maxUnoccludedHeightFrac = 0f
        for (shot in wideShots) {
            if (shot.camera.orthographic) continue
            val eye = Math3D.orbitCameraPosition(shot.camera.target, shot.camera.yawDeg, shot.camera.pitchDeg, shot.camera.distance)
            val fwd = (shot.camera.target - eye).normalized()
            val worldUp = Vec3(0f, 1f, 0f)
            val right = (fwd.cross(worldUp)).let { if (it.length() > 1e-4f) it.normalized() else Vec3(1f, 0f, 0f) }
            val up = right.cross(fwd).normalized()

            val toHero = heroCenter - eye
            val depthAlongFwd = toHero.dot(fwd)
            if (depthAlongFwd <= 0.1f) continue // Behind camera

            val horizOffset = abs(toHero.dot(right))
            val vertOffset = abs(toHero.dot(up))
            if (horizOffset > depthAlongFwd * tanHalfFovX * 0.98f || vertOffset > depthAlongFwd * tanHalfFovY * 0.98f) {
                continue // Outside this wide shot's frustum
            }

            val visibleWorldHeight = 2f * depthAlongFwd * tanHalfFovY
            val heightFrac = (heroH / visibleWorldHeight.coerceAtLeast(0.01f)).coerceIn(0f, 1f)

            val occluded = isOccludedFromCamera(hero, heroCenter, eye, scene)
            if (!occluded && heightFrac > maxUnoccludedHeightFrac) {
                maxUnoccludedHeightFrac = heightFrac
            }
        }
        return maxUnoccludedHeightFrac < MIN_HERO_HEIGHT_FRACTION
    }

    private fun isOccludedFromCamera(
        hero: SceneNode,
        heroCenter: Vec3,
        eye: Vec3,
        scene: SceneDocument
    ): Boolean {
        val dir = heroCenter - eye
        val distToHero = dir.length()
        if (distToHero < 0.1f) return false
        val rayDir = dir * (1f / distToHero)

        for (other in scene.nodes) {
            if (other.id == hero.id || !other.visible || other.nodeType == NodeType.CAMERA || other.nodeType == NodeType.LIGHT) continue
            if (other.landscapeConfig != null || other.isWaterSurface) continue
            val ob = ProjectTelemetryBuilder.computeNodeWorldBounds(other)
            val tHit = rayIntersectsAabbDistance(eye, rayDir, ob.min, ob.max)
            if (tHit != null && tHit > 0.1f && tHit < distToHero - 0.25f) {
                return true
            }
        }
        return false
    }

    private fun rayIntersectsAabbDistance(origin: Vec3, dir: Vec3, bMin: Vec3, bMax: Vec3): Float? {
        var tMin = 0f
        var tMax = Float.POSITIVE_INFINITY
        val ox = floatArrayOf(origin.x, origin.y, origin.z)
        val dx = floatArrayOf(dir.x, dir.y, dir.z)
        val mn = floatArrayOf(bMin.x, bMin.y, bMin.z)
        val mx = floatArrayOf(bMax.x, bMax.y, bMax.z)
        for (axis in 0..2) {
            if (abs(dx[axis]) < 1e-6f) {
                if (ox[axis] < mn[axis] || ox[axis] > mx[axis]) return null
            } else {
                val invD = 1f / dx[axis]
                var t1 = (mn[axis] - ox[axis]) * invD
                var t2 = (mx[axis] - ox[axis]) * invD
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return null
            }
        }
        return if (tMin >= 0f) tMin else null
    }

    /**
     * Sequentially captures every planned shot using ONE reused 1280x720 EGL Pbuffer + Bitmap,
     * applies crisp HUD annotations, encodes JPEG (q=82), streams via [onShotEncoded], and recycles cleanly.
     */
    fun captureSequentialShots(
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null,
        onProgress: (captured: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
        onShotEncoded: (fileName: String, jpegBytes: ByteArray) -> Unit
    ): List<CapturedShotSummary> {
        val shots = planShotList(scene, mode, selectedNodeId)
        val results = ArrayList<CapturedShotSummary>(shots.size)
        val evaluated = AnimationEvaluator.evaluate(scene, scene.timeline.currentFrame)

        val width = CAPTURE_WIDTH
        val height = CAPTURE_HEIGHT
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val jpgStream = ByteArrayOutputStream(width * height / 4)

        var eglDisplay: EGLDisplay? = null
        var eglContext: EGLContext? = null
        var eglSurface: EGLSurface? = null
        var renderer: GlSceneRenderer? = null
        var glReady = false

        var pixelBuf: ByteBuffer? = null
        var rawRowBytes: ByteArray? = null
        var flippedPixels: IntArray? = null

        try {
            // Try initializing ONE reused 1280x720 OpenGL ES 3.0 offscreen Pbuffer
            try {
                val noDisplay: EGLDisplay? = EGL14.EGL_NO_DISPLAY
                val noContext: EGLContext? = EGL14.EGL_NO_CONTEXT
                val noSurface: EGLSurface? = EGL14.EGL_NO_SURFACE
                val display: EGLDisplay? = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val ver = IntArray(2)
                if (display != null && display != noDisplay && EGL14.eglInitialize(display, ver, 0, ver, 1)) {
                    eglDisplay = display
                    val eglConfig = choosePbufferConfig(display)
                    if (eglConfig != null) {
                        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                        val ctx: EGLContext? = EGL14.eglCreateContext(display, eglConfig, noContext, ctxAttribs, 0)
                        val surfAttribs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
                        val surf: EGLSurface? = EGL14.eglCreatePbufferSurface(display, eglConfig, surfAttribs, 0)
                        if (ctx != null && ctx != noContext && surf != null && surf != noSurface &&
                            EGL14.eglMakeCurrent(display, surf, surf, ctx)
                        ) {
                            eglContext = ctx
                            eglSurface = surf
                            renderer = GlSceneRenderer().also { r ->
                                r.exportHighQuality = false
                                r.initGl()
                            }
                            pixelBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
                            rawRowBytes = ByteArray(width * 4)
                            flippedPixels = IntArray(width * height)
                            glReady = true
                        }
                    }
                }
            } catch (_: Throwable) {
                glReady = false
            }

            for ((idx, shot) in shots.withIndex()) {
                onProgress(idx + 1, shots.size, shot.badgeLabel)
                if (glReady && renderer != null && pixelBuf != null && rawRowBytes != null && flippedPixels != null) {
                    val shotScene = scene.copy(viewportCamera = shot.camera)
                    val cfg = RenderConfig(
                        scene = shotScene,
                        selectedNodeId = null,
                        shadingMode = ShadingMode.MATERIAL,
                        showGrid = true,
                        showSkeleton = false,
                        showGizmo = false
                    )
                    renderer.renderSceneFrame(
                        width = width,
                        height = height,
                        cfg = cfg,
                        evaluated = evaluated,
                        forExport = shot.useActiveDirectorCamera
                    )
                    GLES30.glFinish()
                    pixelBuf.rewind()
                    GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuf)
                    pixelBuf.rewind()
                    for (y in 0 until height) {
                        pixelBuf.get(rawRowBytes)
                        val dstRow = (height - 1 - y) * width
                        var p = 0
                        for (x in 0 until width) {
                            val r = rawRowBytes[p].toInt() and 0xFF
                            val g = rawRowBytes[p + 1].toInt() and 0xFF
                            val b = rawRowBytes[p + 2].toInt() and 0xFF
                            val a = rawRowBytes[p + 3].toInt() and 0xFF
                            flippedPixels[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                            p += 4
                        }
                    }
                    bitmap.setPixels(flippedPixels, 0, width, 0, 0, width, height)
                } else {
                    renderSoftwareWireframeFallback(bitmap, scene, shot)
                }

                // Draw crisp annotated HUD overlay directly on reused bitmap before JPEG encode
                drawAnnotatedHudOverlay(bitmap, scene, shot, selectedNodeId)

                jpgStream.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpgStream)
                val bytes = jpgStream.toByteArray()
                onShotEncoded(shot.fileName, bytes)
                results.add(
                    CapturedShotSummary(
                        fileName = shot.fileName,
                        badgeLabel = shot.badgeLabel,
                        byteSize = bytes.size,
                        usedHardwareGl = glReady
                    )
                )
            }
        } finally {
            bitmap.recycle()
            runCatching { renderer?.releaseGl() }
            val disp = eglDisplay
            if (disp != null && disp != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(disp, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    val surf = eglSurface
                    if (surf != null && surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(disp, surf)
                    val ctx = eglContext
                    if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(disp, ctx)
                    EGL14.eglTerminate(disp)
                }
            }
        }
        return results
    }

    private fun choosePbufferConfig(display: EGLDisplay): EGLConfig? {
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 24,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        return if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
            configs[0]
        } else null
    }

    /**
     * Clean software projection fallback for headless JVM/Robolectric tests where EGL is absent.
     */
    private fun renderSoftwareWireframeFallback(
        bitmap: Bitmap,
        scene: SceneDocument,
        shot: MultiAngleShotSpec
    ) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF141821.toInt())
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33475569
            strokeWidth = 1.5f
        }
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        for (i in 1..7) {
            canvas.drawLine(0f, h * i / 8f, w, h * i / 8f, gridPaint)
            canvas.drawLine(w * i / 8f, 0f, w * i / 8f, h, gridPaint)
        }
        val viewProj = computeShotViewProj(shot.camera, w / h)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        for (node in scene.nodes) {
            if (!node.visible || node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.LIGHT) continue
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
            val c = Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
            val pt = projectPoint(c, viewProj, w, h) ?: continue
            boxPaint.color = (node.material.baseColor or 0xFF000000L).toInt()
            canvas.drawCircle(pt.first, pt.second, 18f, boxPaint)
        }
    }

    private fun drawAnnotatedHudOverlay(
        bitmap: Bitmap,
        scene: SceneDocument,
        shot: MultiAngleShotSpec,
        selectedNodeId: String?
    ) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()

        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0F141D.toInt() }
        val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA38BDF8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE2E8F0.toInt()
            textSize = 18f
        }

        // 1. Top-left Angle Badge
        val badgeText = shot.badgeLabel
        val badgeW = titlePaint.measureText(badgeText) + 32f
        val badgeRect = RectF(20f, 18f, 20f + badgeW, 62f)
        canvas.drawRoundRect(badgeRect, 10f, 10f, pillBg)
        canvas.drawRoundRect(badgeRect, 10f, 10f, pillBorder)
        canvas.drawText(badgeText, 36f, 48f, titlePaint)

        // 2. Bottom-left Metric Scale Bar (adaptive 1m..20m)
        val scaleMeters = when {
            shot.camera.distance < 3.5f -> 1
            shot.camera.distance < 8f -> 2
            shot.camera.distance < 18f -> 5
            shot.camera.distance < 45f -> 10
            else -> 20
        }
        val barWidthPx = 150f
        val barRect = RectF(20f, h - 68f, 20f + barWidthPx + 36f, h - 20f)
        canvas.drawRoundRect(barRect, 8f, 8f, pillBg)
        val barLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 4f }
        canvas.drawLine(36f, h - 34f, 36f + barWidthPx, h - 34f, barLine)
        canvas.drawLine(36f, h - 42f, 36f, h - 28f, barLine)
        canvas.drawLine(36f + barWidthPx, h - 42f, 36f + barWidthPx, h - 28f, barLine)
        canvas.drawText("${scaleMeters}m SCALE", 36f, h - 46f, subPaint)

        // 3. Bottom-right 3D Axis Compass (X=Red, Y=Green, Z=Blue)
        val cx = w - 68f
        val cy = h - 68f
        canvas.drawCircle(cx, cy, 44f, pillBg)
        canvas.drawCircle(cx, cy, 44f, pillBorder)
        val yawRad = Math.toRadians(shot.camera.yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(shot.camera.pitchDeg.toDouble()).toFloat()
        drawAxisRay(canvas, cx, cy, cos(yawRad), sin(yawRad) * sin(pitchRad), 0xFFEF4444.toInt(), "X")
        drawAxisRay(canvas, cx, cy, 0f, -cos(pitchRad), 0xFF22C55E.toInt(), "Y")
        drawAxisRay(canvas, cx, cy, -sin(yawRad), cos(yawRad) * sin(pitchRad), 0xFF3B82F6.toInt(), "Z")

        // 4. Vertical Height Ruler for Character Turnarounds (0.0m -> targetHeight)
        if (shot.showHeightRuler) {
            val rx = w - 120f
            val topY = h * 0.14f
            val botY = h * 0.84f
            val rulerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF38BDF8.toInt(); strokeWidth = 3f }
            canvas.drawLine(rx, topY, rx, botY, rulerPaint)
            val steps = 4
            for (s in 0..steps) {
                val frac = s.toFloat() / steps.toFloat()
                val y = botY - (botY - topY) * frac
                canvas.drawLine(rx - 10f, y, rx + 10f, y, rulerPaint)
                val meters = shot.heightRulerMeters * frac
                canvas.drawText(String.format(Locale.US, "%.2fm", meters), rx + 16f, y + 6f, subPaint)
            }
        }

        // 5. Concise Hero Callout Tags (max 6 tags, de-overlapped)
        val viewProj = computeShotViewProj(shot.camera, w / h)
        val heroes = selectHeroFocusCandidates(scene, selectedNodeId).take(6)
        val usedRects = ArrayList<RectF>()
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 15f }
        for (node in heroes) {
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
            val topCenter = Vec3((b.min.x + b.max.x) * 0.5f, b.max.y, (b.min.z + b.max.z) * 0.5f)
            val projected = projectPoint(topCenter, viewProj, w, h) ?: continue
            val p = node.transform.position
            val s = node.transform.scale.y
            val nh = (b.max.y - b.min.y).coerceAtLeast(0f)
            val label = "${node.name.take(14)} • (${ProjectTelemetryBuilder.fmt(p.x)},${ProjectTelemetryBuilder.fmt(p.y)},${ProjectTelemetryBuilder.fmt(p.z)}) • S:${ProjectTelemetryBuilder.fmt(s)} • H:${ProjectTelemetryBuilder.fmt(nh)}m"
            val tw = tagPaint.measureText(label) + 18f
            val tx = (projected.first - tw * 0.5f).coerceIn(16f, w - tw - 16f)
            var ty = (projected.second - 34f).coerceIn(74f, h - 98f)
            val rect = RectF(tx, ty, tx + tw, ty + 26f)
            if (usedRects.any { RectF.intersects(it, rect) }) {
                ty = (ty - 30f).coerceAtLeast(74f)
                rect.set(tx, ty, tx + tw, ty + 26f)
            }
            if (usedRects.none { RectF.intersects(it, rect) }) {
                usedRects.add(rect)
                canvas.drawRoundRect(rect, 6f, 6f, pillBg)
                canvas.drawText(label, tx + 9f, ty + 18f, tagPaint)
            }
        }
    }

    private fun drawAxisRay(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        dx: Float,
        dy: Float,
        color: Int,
        label: String
    ) {
        val len = 28f
        val ex = cx + dx * len
        val ey = cy + dy * len
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 3f
            textSize = 14f
            isFakeBoldText = true
        }
        canvas.drawLine(cx, cy, ex, ey, p)
        canvas.drawText(label, ex + dx * 6f - 4f, ey + dy * 6f + 5f, p)
    }

    private fun computeShotViewProj(cam: ViewportCameraState, aspect: Float): FloatArray {
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        val eye = Math3D.orbitCameraPosition(cam.target, cam.yawDeg, cam.pitchDeg, cam.distance)
        Matrix.setLookAtM(view, 0, eye.x, eye.y, eye.z, cam.target.x, cam.target.y, cam.target.z, 0f, 1f, 0f)
        val near = (cam.distance * 0.01f).coerceIn(0.05f, 0.5f)
        val far = max(360f, cam.distance * 8f)
        if (cam.orthographic) {
            val halfH = (cam.distance * 0.55f).coerceAtLeast(0.5f)
            val halfW = halfH * aspect
            Matrix.orthoM(proj, 0, -halfW, halfW, -halfH, halfH, near, far)
        } else {
            Matrix.perspectiveM(proj, 0, SceneViewportPicker.CAMERA_FOV_DEG, aspect, near, far)
        }
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        return vp
    }

    private fun projectPoint(pt: Vec3, vp: FloatArray, width: Float, height: Float): Pair<Float, Float>? {
        val clipX = vp[0] * pt.x + vp[4] * pt.y + vp[8] * pt.z + vp[12]
        val clipY = vp[1] * pt.x + vp[5] * pt.y + vp[9] * pt.z + vp[13]
        val clipW = vp[3] * pt.x + vp[7] * pt.y + vp[11] * pt.z + vp[15]
        if (!clipW.isFinite() || clipW <= 0.001f) return null
        val ndcX = clipX / clipW
        val ndcY = clipY / clipW
        if (ndcX < -1.05f || ndcX > 1.05f || ndcY < -1.05f || ndcY > 1.05f) return null
        val sx = (ndcX * 0.5f + 0.5f) * width
        val sy = (1f - (ndcY * 0.5f + 0.5f)) * height
        return sx to sy
    }
}
