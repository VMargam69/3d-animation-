package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.content.Context
import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentOffscreenSession
import com.example.engine.filament.FilamentQualityPreset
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
import kotlin.math.abs
import kotlin.math.atan2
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

enum class CalloutMarginSide {
    LEFT,
    RIGHT,
    TOP_SKY
}

data class CalloutAnchorInput(
    val id: String,
    val label: String,
    val anchorX: Float,
    val anchorY: Float,
    val textWidth: Float,
    val isSelected: Boolean = false
)

data class CalloutPlacement(
    val id: String,
    val label: String,
    val anchorX: Float,
    val anchorY: Float,
    val elbowX: Float,
    val elbowY: Float,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    val side: CalloutMarginSide,
    val isSelected: Boolean = false
)

/**
 * Low-RAM (< 15 MB peak) sequential multi-angle 3D screenshot capture pipeline.
 *
 * Uses ONE reused 1280x720 offscreen OpenGL ES 3.0 Pbuffer + ONE reused Bitmap,
 * draws crisp architectural callout leader lines routed to outer screen margins
 * (zero overlap over 3D hero models, clamped >= 16px from frame edges),
 * compresses immediately to JPEG (quality = 82), streams into ZipOutputStream,
 * and recycles the temporary Bitmap in `finally`.
 */
object MultiAngleSnapshotRenderer {

    const val CAPTURE_WIDTH: Int = 1280
    const val CAPTURE_HEIGHT: Int = 720
    const val JPEG_QUALITY: Int = 82
    const val MAX_TOTAL_SHOTS: Int = 10
    const val MIN_HERO_HEIGHT_FRACTION: Float = 0.06f
    const val EDGE_PADDING_PX: Float = 16f
    const val CALLOUT_BOX_HEIGHT_PX: Float = 28f
    const val CALLOUT_VERTICAL_GAP_PX: Float = 8f
    const val QUAD_CONTACT_SHEET_FILE: String = "00_quad_contact_sheet.jpg"
    const val QUAD_JPEG_QUALITY: Int = 85

    /**
     * Composites up to 4 angle tiles into a crisp 2x2 AI Vision contact sheet
     * (`FRONT | SIDE | BACK | 3/4 HERO`) with a `#334155` center crosshair and corner pill badges.
     */
    fun composeQuadContactSheet(
        tiles: List<Pair<String, Bitmap>>,
        width: Int = CAPTURE_WIDTH,
        height: Int = CAPTURE_HEIGHT
    ): Bitmap {
        val safeW = width.coerceAtLeast(64)
        val safeH = height.coerceAtLeast(64)
        val sheet = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF0F172A.toInt())

        val halfW = safeW / 2
        val halfH = safeH / 2
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val dstRect = Rect()
        tiles.take(4).forEachIndexed { slot, (label, tile) ->
            if (!tile.isRecycled) {
                setQuadDstRect(slot, safeW, safeH, halfW, halfH, dstRect)
                canvas.drawBitmap(tile, null, dstRect, bitmapPaint)
                drawQuadCornerBadge(canvas, label, dstRect)
            }
        }
        drawQuadCrosshair(canvas, safeW.toFloat(), safeH.toFloat(), halfW.toFloat(), halfH.toFloat())
        return sheet
    }

    private fun setQuadDstRect(slot: Int, w: Int, h: Int, halfW: Int, halfH: Int, out: Rect) {
        when (slot) {
            0 -> out.set(0, 0, halfW, halfH)
            1 -> out.set(halfW, 0, w, halfH)
            2 -> out.set(0, halfH, halfW, h)
            else -> out.set(halfW, halfH, w, h)
        }
    }

    private fun drawQuadCrosshair(canvas: Canvas, w: Float, h: Float, halfW: Float, halfH: Float) {
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF334155.toInt()
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        canvas.drawLine(halfW, 0f, halfW, h, divider)
        canvas.drawLine(0f, halfH, w, halfH, divider)
    }

    private fun drawQuadCornerBadge(canvas: Canvas, label: String, dst: Rect) {
        val text = label.trim().ifBlank { "VIEW" }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            isFakeBoldText = true
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC0F172A.toInt()
            style = Paint.Style.FILL
        }
        val padX = 10f
        val pillH = 28f
        val textW = textPaint.measureText(text)
        val left = dst.left + 10f
        val top = dst.top + 10f
        val rect = RectF(left, top, (left + textW + padX * 2f).coerceAtMost(dst.right - 8f), top + pillH)
        canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
        canvas.drawText(text, rect.left + padX, rect.top + 20f, textPaint)
    }

    private fun classifyQuadSlot(shot: MultiAngleShotSpec): Pair<Int, String>? {
        val f = shot.fileName.lowercase(Locale.US)
        val b = shot.badgeLabel.lowercase(Locale.US)
        return when {
            f.contains("persp_hero") || f.contains("3quarter") || (b.contains("3/4") && b.contains("hero")) -> 3 to "3/4 HERO"
            f.contains("back") || b.contains("back") || b.contains("rear") -> 2 to "BACK"
            f.contains("side") || b.contains("side") || b.contains("right") -> 1 to "SIDE"
            f.contains("front") || b.contains("front") -> 0 to "FRONT"
            else -> null
        }
    }

    private fun defaultQuadLabel(slot: Int, fallback: String): String = when (slot) {
        0 -> "FRONT"
        1 -> "SIDE"
        2 -> "BACK"
        3 -> "3/4 HERO"
        else -> fallback.take(12).uppercase(Locale.US)
    }

    /**
     * Pure deterministic architectural callout layout solver (100% JVM-testable).
     *
     * Routes callout labels to Left / Right outer margins (or Top Sky margin when
     * side columns are full / height ruler occupies right edge) with strict
     * non-overlapping vertical collision avoidance and >= 16px screen edge clamping.
     */
    fun computeCalloutLayout(
        anchors: List<CalloutAnchorInput>,
        width: Float = CAPTURE_WIDTH.toFloat(),
        height: Float = CAPTURE_HEIGHT.toFloat(),
        hasHeightRuler: Boolean = false
    ): List<CalloutPlacement> {
        if (anchors.isEmpty()) return emptyList()

        val pad = EDGE_PADDING_PX
        val boxH = CALLOUT_BOX_HEIGHT_PX
        val vGap = CALLOUT_VERTICAL_GAP_PX
        val maxColBoxW = (width * 0.31f).coerceIn(180f, 390f)
        val leftMinY = 76f
        val leftMaxY = height - 84f
        val rightMinY = 76f
        val rightMaxY = height - 124f

        val leftInputs = ArrayList<CalloutAnchorInput>()
        val rightInputs = ArrayList<CalloutAnchorInput>()
        val topSkyInputs = ArrayList<CalloutAnchorInput>()

        val capped = anchors.take(8)
        for (a in capped) {
            when {
                hasHeightRuler -> {
                    if (leftInputs.size < 4) leftInputs.add(a) else topSkyInputs.add(a)
                }
                a.anchorX < width * 0.5f -> {
                    if (leftInputs.size < 4) leftInputs.add(a)
                    else if (rightInputs.size < 4) rightInputs.add(a)
                    else topSkyInputs.add(a)
                }
                else -> {
                    if (rightInputs.size < 4) rightInputs.add(a)
                    else if (leftInputs.size < 4) leftInputs.add(a)
                    else topSkyInputs.add(a)
                }
            }
        }

        val placements = ArrayList<CalloutPlacement>(capped.size)

        // Layout Left margin column
        placements.addAll(
            layoutMarginColumn(
                items = leftInputs,
                side = CalloutMarginSide.LEFT,
                canvasWidth = width,
                minY = leftMinY,
                maxY = leftMaxY,
                maxBoxW = maxColBoxW,
                boxH = boxH,
                vGap = vGap,
                pad = pad
            )
        )

        // Layout Right margin column
        placements.addAll(
            layoutMarginColumn(
                items = rightInputs,
                side = CalloutMarginSide.RIGHT,
                canvasWidth = width,
                minY = rightMinY,
                maxY = rightMaxY,
                maxBoxW = maxColBoxW,
                boxH = boxH,
                vGap = vGap,
                pad = pad
            )
        )

        // Layout optional Top Sky margin (horizontal non-overlapping shelf)
        if (topSkyInputs.isNotEmpty()) {
            val skyTop = pad + 4f
            val skyBot = skyTop + boxH
            var cursorX = (width * 0.34f).coerceAtLeast(pad)
            val rightLimit = (if (hasHeightRuler) width - 148f else width - pad)
            for (item in topSkyInputs.sortedBy { it.anchorX }) {
                val boxW = (item.textWidth + 18f).coerceIn(110f, 240f)
                if (cursorX + boxW > rightLimit) break
                val bLeft = cursorX.coerceIn(pad, width - pad - boxW)
                val bRight = (bLeft + boxW).coerceAtMost(width - pad)
                val midX = (bLeft + bRight) * 0.5f
                placements.add(
                    CalloutPlacement(
                        id = item.id,
                        label = item.label,
                        anchorX = item.anchorX.coerceIn(pad, width - pad),
                        anchorY = item.anchorY.coerceIn(pad, height - pad),
                        elbowX = midX,
                        elbowY = skyBot + 12f,
                        boxLeft = bLeft,
                        boxTop = skyTop,
                        boxRight = bRight,
                        boxBottom = skyBot,
                        side = CalloutMarginSide.TOP_SKY,
                        isSelected = item.isSelected
                    )
                )
                cursorX = bRight + 10f
            }
        }

        return placements
    }

    private fun layoutMarginColumn(
        items: List<CalloutAnchorInput>,
        side: CalloutMarginSide,
        canvasWidth: Float,
        minY: Float,
        maxY: Float,
        maxBoxW: Float,
        boxH: Float,
        vGap: Float,
        pad: Float
    ): List<CalloutPlacement> {
        if (items.isEmpty()) return emptyList()
        val sorted = items.sortedBy { it.anchorY }
        val tops = FloatArray(sorted.size) { idx ->
            (sorted[idx].anchorY - boxH * 0.5f).coerceIn(minY, (maxY - boxH).coerceAtLeast(minY))
        }

        // Forward pass: push overlapping boxes downward
        for (i in 1 until tops.size) {
            val minAllowed = tops[i - 1] + boxH + vGap
            if (tops[i] < minAllowed) {
                tops[i] = minAllowed
            }
        }

        // Backward pass: clamp last box inside maxY and push upward without overlapping
        val lastMaxTop = (maxY - boxH).coerceAtLeast(minY)
        if (tops.last() > lastMaxTop) {
            tops[tops.lastIndex] = lastMaxTop
            for (i in tops.lastIndex - 1 downTo 0) {
                val maxAllowed = tops[i + 1] - boxH - vGap
                if (tops[i] > maxAllowed) {
                    tops[i] = maxAllowed
                }
            }
        }

        // Final top clamp guard
        if (tops.first() < minY) {
            tops[0] = minY
            for (i in 1 until tops.size) {
                val minAllowed = tops[i - 1] + boxH + vGap
                if (tops[i] < minAllowed) {
                    tops[i] = minAllowed
                }
            }
        }

        val out = ArrayList<CalloutPlacement>(sorted.size)
        for (i in sorted.indices) {
            val item = sorted[i]
            val bTop = tops[i]
            val bBottom = bTop + boxH
            if (bBottom > maxY + 1f) continue
            val desiredW = (item.textWidth + 18f).coerceIn(112f, maxBoxW)
            val bLeft: Float
            val bRight: Float
            val elbowX: Float
            val boxCenterY = (bTop + bBottom) * 0.5f
            if (side == CalloutMarginSide.LEFT) {
                bLeft = pad
                bRight = (pad + desiredW).coerceAtMost(canvasWidth - pad)
                elbowX = (bRight + 22f).coerceAtMost(max(bRight + 10f, item.anchorX - 10f))
            } else {
                bRight = canvasWidth - pad
                bLeft = (bRight - desiredW).coerceAtLeast(pad)
                elbowX = (bLeft - 22f).coerceAtLeast(min(bLeft - 10f, item.anchorX + 10f))
            }
            out.add(
                CalloutPlacement(
                    id = item.id,
                    label = item.label,
                    anchorX = item.anchorX.coerceIn(pad, canvasWidth - pad),
                    anchorY = item.anchorY.coerceIn(pad, maxY),
                    elbowX = elbowX,
                    elbowY = boxCenterY,
                    boxLeft = bLeft,
                    boxTop = bTop,
                    boxRight = bRight,
                    boxBottom = bBottom,
                    side = side,
                    isSelected = item.isSelected
                )
            )
        }
        return out
    }

    /**
     * Deterministically plans 6 wide views + up to 4 smart extra close-ups (strictly <= 10 total).
     * Wide views always frame the full scene including Ground, Road, Bank, River, and Terrain.
     * Focus views prioritize Characters -> Selected Object -> Hero Vehicles/Buildings/Bridges,
     * and frame any environment corridor (Road/River/Bank/Terrain) from an elevated 45° overview.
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

        // Smart Extra Coverage Check: prioritize Characters -> Selected -> Hero Structures/Vehicles
        val heroCandidates = selectHeroFocusCandidates(scene, selectedNodeId)
        val extraShots = ArrayList<MultiAngleShotSpec>()
        val aspect = CAPTURE_WIDTH.toFloat() / CAPTURE_HEIGHT.toFloat()

        for (hero in heroCandidates) {
            if (wideShots.size + extraShots.size >= MAX_TOTAL_SHOTS) break
            val needsCloseup = needsExtraFocusShot(hero, scene, wideShots, aspect)
            if (needsCloseup) {
                val idx = wideShots.size + extraShots.size + 1
                extraShots.add(buildFocusShotSpec(hero, idx))
            }
        }

        return (wideShots + extraShots).take(MAX_TOTAL_SHOTS)
    }

    internal fun buildFocusShotSpec(hero: SceneNode, index: Int): MultiAngleShotSpec {
        val b = ProjectTelemetryBuilder.computeNodeWorldBounds(hero)
        val h = (b.max.y - b.min.y).coerceAtLeast(0.5f)
        val w = (b.max.x - b.min.x).coerceAtLeast(0.5f)
        val d = (b.max.z - b.min.z).coerceAtLeast(0.5f)
        val focusCenter = Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
        val safeSlug = hero.name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(18).ifBlank { "hero" }

        val isCorridor = ProjectTelemetryBuilder.isCoreEnvironmentNode(hero)
        val yaw: Float
        val pitch: Float
        val focusDist: Float
        val badge: String
        if (isCorridor) {
            // Elevated 45-deg Corridor Overview so roads/rivers/banks/terrains never look like blank zoomed slabs
            yaw = 35f
            pitch = 45f
            focusDist = (max(w, d) * 0.92f).coerceIn(6.0f, 75.0f)
            badge = "CORRIDOR 45°: ${hero.name.take(18).uppercase(Locale.US)}"
        } else {
            yaw = 28f
            pitch = 14f
            focusDist = (max(h, max(w, d)) * 1.65f).coerceIn(1.6f, 24.0f)
            badge = "FOCUS: ${hero.name.take(20).uppercase(Locale.US)}"
        }

        return MultiAngleShotSpec(
            fileName = String.format(Locale.US, "%02d_focus_%s.jpg", index, safeSlug),
            badgeLabel = badge,
            camera = ViewportCameraState(
                target = focusCenter,
                yawDeg = yaw,
                pitchDeg = pitch,
                distance = focusDist,
                preset = CameraPreset.FREE
            ),
            focusNodeId = hero.id
        )
    }

    private fun planCharacterTurnaroundShots(
        scene: SceneDocument,
        selectedNodeId: String?
    ): List<MultiAngleShotSpec> {
        val selectedSpatial = scene.nodes.firstOrNull {
            it.id == selectedNodeId && it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT
        }
        val riggedChar = selectedSpatial?.takeIf { it.skeleton != null && it.skeleton.bones.isNotEmpty() }
            ?: scene.nodes.firstOrNull {
                it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT &&
                    it.skeleton != null && it.skeleton.bones.isNotEmpty()
            }
        val heroAssemblyFallback = selectedSpatial
            ?: scene.nodes
                .filter {
                    it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT &&
                        !ProjectTelemetryBuilder.isCoreEnvironmentNode(it)
                }
                .maxByOrNull { ProjectTelemetryBuilder.computeNodeHeightMeters(it) }
            ?: scene.nodes.firstOrNull { it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT }

        val targetNode = riggedChar ?: heroAssemblyFallback
        val hasRiggedFace = riggedChar != null

        val center: Vec3
        val heightM: Float
        val dist: Float
        val closeupTarget: Vec3
        val closeupDist: Float
        val closeupBadge: String

        if (targetNode != null) {
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(targetNode)
            heightM = (b.max.y - b.min.y).coerceIn(0.4f, 12.0f)
            val span = max(heightM, max(b.max.x - b.min.x, b.max.z - b.min.z))
            center = Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
            dist = (span * 1.55f).coerceIn(1.8f, 18.0f)
            if (hasRiggedFace) {
                closeupTarget = Vec3(center.x, b.min.y + heightM * 0.84f, center.z)
                closeupDist = (heightM * 0.58f).coerceIn(0.65f, 4.0f)
                closeupBadge = "FACE / HEAD CLOSE-UP"
            } else {
                // Non-rigged selected or hero assembly fallback: frame the hero cleanly instead of empty sky
                closeupTarget = center
                closeupDist = (span * 1.05f).coerceIn(1.2f, 14.0f)
                closeupBadge = "HERO DETAIL: ${targetNode.name.take(16).uppercase(Locale.US)}"
            }
        } else {
            heightM = 1.75f
            center = Vec3(0f, 0.88f, 0f)
            dist = 2.9f
            closeupTarget = Vec3(0f, 1.52f, 0f)
            closeupDist = 1.02f
            closeupBadge = "FACE / HEAD CLOSE-UP"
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
                badgeLabel = closeupBadge,
                camera = ViewportCameraState(target = closeupTarget, yawDeg = 18f, pitchDeg = 10f, distance = closeupDist, preset = CameraPreset.FREE),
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

    private fun heroPriorityTier(node: SceneNode, selectedNodeId: String?): Int {
        val isRigged = node.skeleton != null && node.skeleton.bones.isNotEmpty()
        val isSelected = node.id == selectedNodeId
        val isEnv = ProjectTelemetryBuilder.isCoreEnvironmentNode(node)
        val lower = node.name.lowercase(Locale.US)
        val isHeroStructure = listOf("suv", "car", "jeep", "truck", "bus", "auto", "tractor", "bridge", "house", "temple", "mandir", "gas", "station", "boat", "throne", "hero", "bot", "mech")
            .any { lower.contains(it) }
        return when {
            isRigged && isSelected -> 0
            isRigged -> 1
            isSelected && !isEnv -> 2
            isHeroStructure && !isEnv -> 3
            !isEnv -> 4
            isSelected -> 5
            else -> 6
        }
    }

    internal fun selectHeroFocusCandidates(scene: SceneDocument, selectedNodeId: String?): List<SceneNode> {
        val (individual, _) = ProjectTelemetryBuilder.partitionWithSmartFolding(scene.nodes, selectedNodeId)
        val riggedChars = scene.nodes.filter {
            it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT &&
                it.skeleton != null && it.skeleton.bones.isNotEmpty()
        }
        val combined = LinkedHashMap<String, SceneNode>()
        riggedChars.forEach { combined[it.id] = it }

        // Prioritize non-environment hero nodes first
        individual
            .filter {
                it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT &&
                    !ProjectTelemetryBuilder.isCoreEnvironmentNode(it)
            }
            .forEach { combined.putIfAbsent(it.id, it) }

        // Include selected environment corridor only if user explicitly selected it
        scene.nodes.firstOrNull {
            it.id == selectedNodeId && it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT
        }?.let { combined.putIfAbsent(it.id, it) }

        return combined.values
            .sortedWith(
                compareBy<SceneNode> { heroPriorityTier(it, selectedNodeId) }
                    .thenByDescending { it.facialExpression != null || it.locomotionConfig != null }
                    .thenByDescending { ProjectTelemetryBuilder.computeNodeHeightMeters(it) }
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
            if (depthAlongFwd <= 0.1f) continue

            val horizOffset = abs(toHero.dot(right))
            val vertOffset = abs(toHero.dot(up))
            if (horizOffset > depthAlongFwd * tanHalfFovX * 0.98f || vertOffset > depthAlongFwd * tanHalfFovY * 0.98f) {
                continue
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
     * applies crisp architectural leader-line HUD annotations, encodes JPEG (q=82), streams
     * via [onShotEncoded], and recycles cleanly.
     */
    fun captureSequentialShots(
        scene: SceneDocument,
        mode: AiPromptMode,
        selectedNodeId: String? = null,
        onProgress: (captured: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
        onShotEncoded: (fileName: String, jpegBytes: ByteArray) -> Unit,
        context: Context? = null
    ): List<CapturedShotSummary> {
        val shots = planShotList(scene, mode, selectedNodeId)
        val results = ArrayList<CapturedShotSummary>(shots.size)
        val evaluated = AnimationEvaluator.evaluate(scene, scene.timeline.currentFrame)

        val width = CAPTURE_WIDTH
        val height = CAPTURE_HEIGHT
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val jpgStream = ByteArrayOutputStream(width * height / 4)

        var quadBitmap: Bitmap? = null
        var quadCanvas: Canvas? = null
        val quadSlotUsed = BooleanArray(4)
        var quadSlotCount = 0
        val quadDstRect = Rect()
        val quadDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        var eglDisplay: EGLDisplay? = null
        var eglContext: EGLContext? = null
        var eglSurface: EGLSurface? = null
        var renderer: GlSceneRenderer? = null
        var filamentSession: FilamentOffscreenSession? = null
        var useFilament = false
        var glReady = false

        var pixelBuf: ByteBuffer? = null
        var rawRowBytes: ByteArray? = null
        var flippedPixels: IntArray? = null

        try {
            // 1. Primary path: single reused headless Filament 1.82.0 offscreen session (AgX + Softbox HDRI + Soft Shadows)
            if (FilamentEngineController.hasFilamentNative) {
                try {
                    val candidate = FilamentOffscreenSession(
                        context = context,
                        requestedWidth = width,
                        requestedHeight = height,
                        qualityPreset = FilamentQualityPreset.BALANCED,
                        hdriPreset = FilamentHdriPreset.STUDIO_SOFTBOX
                    )
                    if (candidate.initialize()) {
                        filamentSession = candidate
                        useFilament = true
                    } else {
                        candidate.close()
                    }
                } catch (_: Throwable) {
                    useFilament = false
                }
            }

            // 2. Legacy OpenGL ES 3.0 Pbuffer fallback when Filament native is unavailable (removed in Phase 15D)
            if (!useFilament) {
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
            }

            for ((idx, shot) in shots.withIndex()) {
                onProgress(idx + 1, shots.size, shot.badgeLabel)
                val activeFilament = filamentSession
                if (useFilament && activeFilament != null) {
                    val shotScene = scene.copy(viewportCamera = shot.camera)
                    val cfg = RenderConfig(
                        scene = shotScene,
                        selectedNodeId = null,
                        shadingMode = ShadingMode.MATERIAL,
                        showGrid = false,
                        showSkeleton = false,
                        showGizmo = false
                    )
                    val rendered = activeFilament.renderFrameToBitmap(
                        config = cfg,
                        frame = scene.timeline.currentFrame,
                        cameraOverride = shot.camera,
                        outBitmap = bitmap
                    )
                    if (rendered == null) {
                        renderSoftwareWireframeFallback(bitmap, scene, shot)
                    }
                } else if (glReady && renderer != null && pixelBuf != null && rawRowBytes != null && flippedPixels != null) {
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

                // Draw crisp architectural callout HUD overlay directly on reused bitmap
                drawAnnotatedHudOverlay(bitmap, scene, shot, selectedNodeId)

                // Lazily composite up to 4 distinct angle slots into the single 2x2 quad contact sheet
                if (quadSlotCount < 4) {
                    val preferred = classifyQuadSlot(shot)
                    val targetSlot: Int? = when {
                        preferred != null && !quadSlotUsed[preferred.first] -> preferred.first
                        else -> (0..3).firstOrNull { !quadSlotUsed[it] }
                    }
                    if (targetSlot != null) {
                        val qBmp = quadBitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(0xFF0F172A.toInt())
                            quadBitmap = it
                            quadCanvas = Canvas(it)
                        }
                        val qCvs = quadCanvas ?: Canvas(qBmp).also { quadCanvas = it }
                        val label = preferred?.takeIf { it.first == targetSlot }?.second
                            ?: defaultQuadLabel(targetSlot, shot.badgeLabel)
                        setQuadDstRect(targetSlot, width, height, width / 2, height / 2, quadDstRect)
                        qCvs.drawBitmap(bitmap, null, quadDstRect, quadDrawPaint)
                        drawQuadCornerBadge(qCvs, label, quadDstRect)
                        quadSlotUsed[targetSlot] = true
                        quadSlotCount++
                    }
                }

                jpgStream.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpgStream)
                val bytes = jpgStream.toByteArray()
                onShotEncoded(shot.fileName, bytes)
                results.add(
                    CapturedShotSummary(
                        fileName = shot.fileName,
                        badgeLabel = shot.badgeLabel,
                        byteSize = bytes.size,
                        usedHardwareGl = useFilament || glReady
                    )
                )
            }

            val finalQuad = quadBitmap
            val finalQuadCanvas = quadCanvas
            if (quadSlotCount >= 2 && finalQuad != null && finalQuadCanvas != null) {
                drawQuadCrosshair(
                    finalQuadCanvas,
                    width.toFloat(),
                    height.toFloat(),
                    (width / 2).toFloat(),
                    (height / 2).toFloat()
                )
                jpgStream.reset()
                finalQuad.compress(Bitmap.CompressFormat.JPEG, QUAD_JPEG_QUALITY, jpgStream)
                val quadBytes = jpgStream.toByteArray()
                onShotEncoded(QUAD_CONTACT_SHEET_FILE, quadBytes)
                results.add(
                    CapturedShotSummary(
                        fileName = QUAD_CONTACT_SHEET_FILE,
                        badgeLabel = "2x2 Quad Contact Sheet",
                        byteSize = quadBytes.size,
                        usedHardwareGl = useFilament || glReady
                    )
                )
            }
        } finally {
            quadBitmap?.recycle()
            bitmap.recycle()
            runCatching { filamentSession?.close() }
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

        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD90F141D.toInt() }
        val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xBB38BDF8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
        }
        val selectedBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF59E0B.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 23f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE2E8F0.toInt()
            textSize = 17f
        }

        // 1. Top-left Angle Badge
        val badgeText = shot.badgeLabel
        val badgeW = titlePaint.measureText(badgeText) + 32f
        val badgeRect = RectF(EDGE_PADDING_PX, EDGE_PADDING_PX, EDGE_PADDING_PX + badgeW, EDGE_PADDING_PX + 44f)
        canvas.drawRoundRect(badgeRect, 10f, 10f, pillBg)
        canvas.drawRoundRect(badgeRect, 10f, 10f, pillBorder)
        canvas.drawText(badgeText, badgeRect.left + 16f, badgeRect.top + 30f, titlePaint)

        // 2. Bottom-left Metric Scale Bar (adaptive 1m..20m)
        val scaleMeters = when {
            shot.camera.distance < 3.5f -> 1
            shot.camera.distance < 8f -> 2
            shot.camera.distance < 18f -> 5
            shot.camera.distance < 45f -> 10
            else -> 20
        }
        val barWidthPx = 150f
        val barRect = RectF(EDGE_PADDING_PX, h - 68f, EDGE_PADDING_PX + barWidthPx + 36f, h - EDGE_PADDING_PX)
        canvas.drawRoundRect(barRect, 8f, 8f, pillBg)
        val barLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 4f }
        canvas.drawLine(32f, h - 32f, 32f + barWidthPx, h - 32f, barLine)
        canvas.drawLine(32f, h - 40f, 32f, h - 26f, barLine)
        canvas.drawLine(32f + barWidthPx, h - 40f, 32f + barWidthPx, h - 26f, barLine)
        canvas.drawText("${scaleMeters}m SCALE", 32f, h - 44f, subPaint)

        // 3. Bottom-right 3D Axis Compass (X=Red, Y=Green, Z=Blue)
        val cx = w - 66f
        val cy = h - 66f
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
            val botY = h * 0.80f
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

        // 5. Architectural Callout Leader Lines + Outer Margin Text Boxes (Zero Overlap over 3D Models)
        val viewProj = computeShotViewProj(shot.camera, w / h)
        val heroes = selectHeroFocusCandidates(scene, selectedNodeId).take(6)
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f
        }
        val anchorInputs = ArrayList<CalloutAnchorInput>(heroes.size)
        for (node in heroes) {
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
            val anchor3d = Vec3(
                (b.min.x + b.max.x) * 0.5f,
                b.min.y + (b.max.y - b.min.y) * 0.72f,
                (b.min.z + b.max.z) * 0.5f
            )
            val projected = projectPoint(anchor3d, viewProj, w, h) ?: continue
            val p = node.transform.position
            val s = node.transform.scale.y
            val nh = (b.max.y - b.min.y).coerceAtLeast(0f)
            val prefix = if (node.id == selectedNodeId) "★ " else ""
            val label = "$prefix${node.name.take(14)} • (${ProjectTelemetryBuilder.fmt(p.x)},${ProjectTelemetryBuilder.fmt(p.y)},${ProjectTelemetryBuilder.fmt(p.z)}) • S:${ProjectTelemetryBuilder.fmt(s)} • H:${ProjectTelemetryBuilder.fmt(nh)}m"
            anchorInputs.add(
                CalloutAnchorInput(
                    id = node.id,
                    label = label,
                    anchorX = projected.first,
                    anchorY = projected.second,
                    textWidth = tagPaint.measureText(label),
                    isSelected = node.id == selectedNodeId
                )
            )
        }

        val placements = computeCalloutLayout(
            anchors = anchorInputs,
            width = w,
            height = h,
            hasHeightRuler = shot.showHeightRuler
        )

        val shadowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA020617.toInt()
            strokeWidth = 4.2f
            style = Paint.Style.STROKE
        }
        val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.0f
            style = Paint.Style.STROKE
        }
        val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 2.0f
            style = Paint.Style.STROKE
        }

        for (c in placements) {
            val accentColor = if (c.isSelected) 0xFFF59E0B.toInt() else 0xFF38BDF8.toInt()
            leaderPaint.color = accentColor
            dotFillPaint.color = accentColor

            val boxEdgeX = when (c.side) {
                CalloutMarginSide.LEFT -> c.boxRight
                CalloutMarginSide.RIGHT -> c.boxLeft
                CalloutMarginSide.TOP_SKY -> (c.boxLeft + c.boxRight) * 0.5f
            }
            val boxEdgeY = when (c.side) {
                CalloutMarginSide.TOP_SKY -> c.boxBottom
                else -> (c.boxTop + c.boxBottom) * 0.5f
            }

            // 2-segment bent Leader Line (dark contrast underlay + crisp accent stroke)
            val path = Path().apply {
                moveTo(c.anchorX, c.anchorY)
                lineTo(c.elbowX, c.elbowY)
                lineTo(boxEdgeX, boxEdgeY)
            }
            canvas.drawPath(path, shadowLinePaint)
            canvas.drawPath(path, leaderPaint)

            // Crisp Target Dot + Directional Arrowhead at object anchor
            drawAnchorArrowhead(canvas, c.anchorX, c.anchorY, c.elbowX, c.elbowY, dotFillPaint)
            canvas.drawCircle(c.anchorX, c.anchorY, 4.5f, dotFillPaint)
            canvas.drawCircle(c.anchorX, c.anchorY, 6.0f, dotRingPaint)

            // Dark-glass Outer Margin Text Box
            val rect = RectF(c.boxLeft, c.boxTop, c.boxRight, c.boxBottom)
            canvas.drawRoundRect(rect, 7f, 7f, pillBg)
            canvas.drawRoundRect(rect, 7f, 7f, if (c.isSelected) selectedBorder else pillBorder)

            val availW = (rect.width() - 16f).coerceAtLeast(40f)
            val drawnText = ellipsizeForWidth(c.label, tagPaint, availW)
            canvas.drawText(drawnText, rect.left + 8f, rect.top + 19f, tagPaint)
        }
    }

    private fun drawAnchorArrowhead(
        canvas: Canvas,
        anchorX: Float,
        anchorY: Float,
        fromX: Float,
        fromY: Float,
        fillPaint: Paint
    ) {
        val dx = anchorX - fromX
        val dy = anchorY - fromY
        val dist = sqrt(dx * dx + dy * dy)
        if (dist < 14f) return
        val angle = atan2(dy.toDouble(), dx.toDouble())
        val tipBack = 7.5f
        val arrowLen = 9.5f
        val spread = 0.42
        val tipX = anchorX - (cos(angle) * tipBack).toFloat()
        val tipY = anchorY - (sin(angle) * tipBack).toFloat()
        val leftX = tipX - (cos(angle - spread) * arrowLen).toFloat()
        val leftY = tipY - (sin(angle - spread) * arrowLen).toFloat()
        val rightX = tipX - (cos(angle + spread) * arrowLen).toFloat()
        val rightY = tipY - (sin(angle + spread) * arrowLen).toFloat()
        val arrow = Path().apply {
            moveTo(tipX, tipY)
            lineTo(leftX, leftY)
            lineTo(rightX, rightY)
            close()
        }
        canvas.drawPath(arrow, fillPaint)
    }

    private fun ellipsizeForWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 4 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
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
