package com.example.engine.filament

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedScene
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.Vec3
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Scene
import com.google.android.filament.View
import com.google.android.filament.Viewport
import kotlin.math.roundToInt

/**
 * Pixel-space rectangle inside the Filament viewport for the Live Cinema Camera PiP inset.
 * Origin `(x, y)` uses bottom-left coordinates matching Filament's [Viewport].
 */
data class PipViewportRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * Single-SurfaceView Multi-View Camera PiP controller for Google Filament 1.82.0.
 *
 * Uses a lightweight secondary Filament [View] + [Camera] sharing the exact same [Engine],
 * [Scene], and [com.google.android.filament.SwapChain] (zero extra SurfaceViews, zero extra
 * textures, post-processing & shadows disabled for blazing 60 FPS director previews).
 * Hides `LAYER_OVERLAY` so the Camera PiP shows a clean, clutter-free camera output.
 */
class FilamentCameraPipController {

    companion object {
        fun shouldRenderPip(
            cameraPipEnabled: Boolean,
            isExporting: Boolean,
            viewportWidth: Int,
            viewportHeight: Int
        ): Boolean = cameraPipEnabled && !isExporting && viewportWidth >= 180 && viewportHeight >= 180

        fun shouldShowPip(
            cameraPipEnabled: Boolean,
            isExporting: Boolean,
            viewportWidth: Int,
            viewportHeight: Int
        ): Boolean = shouldRenderPip(
            cameraPipEnabled = cameraPipEnabled,
            isExporting = isExporting,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight
        )

        /**
         * Pure math helper computing an aspect-matched corner PiP rect in bottom-left viewport coords,
         * guaranteed to stay strictly clamped inside `[0..viewportW] x [0..viewportH]`.
         */
        fun computePipRect(
            viewportW: Int,
            viewportH: Int,
            aspectPreset: AspectRatioPreset,
            corner: CameraPipCorner,
            marginPx: Int = 18,
            maxFraction: Float = 0.28f
        ): PipViewportRect {
            val safeW = viewportW.coerceAtLeast(1)
            val safeH = viewportH.coerceAtLeast(1)
            val targetRatio = aspectPreset.ratio.coerceIn(0.4f, 3.0f)
            val clampedMargin = marginPx.coerceIn(4, minOf(safeW, safeH) / 8)
            val maxW = (safeW * maxFraction.coerceIn(0.15f, 0.45f)).roundToInt()
                .coerceAtMost((safeW - clampedMargin * 2).coerceAtLeast(1))
            val maxH = (safeH * maxFraction.coerceIn(0.15f, 0.45f)).roundToInt()
                .coerceAtMost((safeH - clampedMargin * 2).coerceAtLeast(1))

            var w = maxW
            var h = (w / targetRatio).roundToInt().coerceAtLeast(1)
            if (h > maxH) {
                h = maxH
                w = (h * targetRatio).roundToInt().coerceAtLeast(1)
            }
            w = w.coerceIn(1, safeW)
            h = h.coerceIn(1, safeH)

            val x = when (corner) {
                CameraPipCorner.TOP_RIGHT, CameraPipCorner.BOTTOM_RIGHT ->
                    (safeW - w - clampedMargin).coerceIn(0, safeW - w)
                CameraPipCorner.TOP_LEFT, CameraPipCorner.BOTTOM_LEFT ->
                    clampedMargin.coerceIn(0, safeW - w)
            }
            val y = when (corner) {
                CameraPipCorner.TOP_RIGHT, CameraPipCorner.TOP_LEFT ->
                    (safeH - h - clampedMargin - (safeH * 0.08f).roundToInt()).coerceIn(0, safeH - h)
                CameraPipCorner.BOTTOM_RIGHT, CameraPipCorner.BOTTOM_LEFT ->
                    (clampedMargin + (safeH * 0.08f).roundToInt()).coerceIn(0, safeH - h)
            }
            return PipViewportRect(x = x, y = y, width = w, height = h)
        }

        fun computeRect(
            viewportW: Int,
            viewportH: Int,
            aspectPreset: AspectRatioPreset,
            corner: CameraPipCorner
        ): PipViewportRect = computePipRect(
            viewportW = viewportW,
            viewportH = viewportH,
            aspectPreset = aspectPreset,
            corner = corner
        )

        /**
         * Returns `(selectMask, valuesMask)` restricting the Camera PiP view strictly to
         * scene geometry (`LAYER_SCENE`) and hiding editor overlays (`LAYER_OVERLAY`).
         */
        fun computePipLayerMask(): Pair<Int, Int> = 0xFF to FilamentEngineController.LAYER_SCENE
    }

    private var pipView: View? = null
    private var pipCamera: Camera? = null
    private var pipCameraEntity: Int = 0

    fun preparePipView(
        engine: Engine,
        scene: Scene,
        config: RenderConfig,
        frame: Float,
        viewportW: Int,
        viewportH: Int,
        isExporting: Boolean = false,
        preEvaluated: EvaluatedScene? = null
    ): View? {
        if (!shouldShowPip(config.cameraPipEnabled, isExporting, viewportW, viewportH)) {
            return null
        }
        val activeCam = config.scene.nodes.firstOrNull {
            it.nodeType == NodeType.CAMERA && (it.camera?.isActive == true)
        } ?: return null

        val v = ensurePipView(engine, scene) ?: return null
        val cam = pipCamera ?: return null

        val rect = computeRect(
            viewportW = viewportW,
            viewportH = viewportH,
            aspectPreset = config.scene.aspectRatioPreset,
            corner = config.cameraPipCorner
        )
        v.viewport = Viewport(rect.x, rect.y, rect.width, rect.height)

        val evaluated = preEvaluated ?: AnimationEvaluator.evaluate(config.scene, frame)
        val camState = evaluated.nodeStates[activeCam.id]
        val worldMat = camState?.worldMatrix ?: activeCam.transform.toMatrix()
        val pos = Vec3(worldMat[12], worldMat[13], worldMat[14])
        val fwd = Vec3(-worldMat[8], -worldMat[9], -worldMat[10]).normalized()
        val up = Vec3(worldMat[4], worldMat[5], worldMat[6]).normalized()
        val viewMat = FloatArray(16)
        SceneViewportPicker.setLookAt(viewMat, pos, pos + fwd, up)
        cam.setModelMatrix(Math3D.invert(viewMat))

        val fov = (camState?.cameraFov ?: activeCam.camera?.fov ?: SceneViewportPicker.CAMERA_FOV_DEG).coerceIn(18f, 105f)
        val near = (activeCam.camera?.nearClip ?: SceneViewportPicker.CAMERA_NEAR).coerceIn(0.02f, 5f)
        val far = (activeCam.camera?.farClip ?: SceneViewportPicker.CAMERA_FAR).coerceIn(20f, 500f)
        val aspect = rect.width.toFloat() / rect.height.coerceAtLeast(1).toFloat()
        cam.setProjection(fov.toDouble(), aspect.toDouble(), near.toDouble(), far.toDouble(), Camera.Fov.VERTICAL)
        return v
    }

    private fun ensurePipView(engine: Engine, scene: Scene): View? {
        pipView?.let { return it }
        return try {
            val v = engine.createView()
            val ent = EntityManager.get().create()
            val cam = engine.createCamera(ent)
            val (sel, vals) = computePipLayerMask()
            v.scene = scene
            v.camera = cam
            v.isPostProcessingEnabled = false
            v.isShadowingEnabled = false
            v.setVisibleLayers(sel, vals)
            pipView = v
            pipCamera = cam
            pipCameraEntity = ent
            v
        } catch (_: Throwable) {
            null
        }
    }

    fun destroy(engine: Engine) {
        pipView?.let {
            try { engine.destroyView(it) } catch (_: Throwable) {}
            pipView = null
        }
        if (pipCameraEntity != 0) {
            try {
                engine.destroyCameraComponent(pipCameraEntity)
                EntityManager.get().destroy(pipCameraEntity)
            } catch (_: Throwable) {}
            pipCameraEntity = 0
            pipCamera = null
        }
    }
}
