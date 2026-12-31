package com.example.engine.filament

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GlCameraPipPass
import com.example.engine.gl.PipViewportRect
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Scene
import com.google.android.filament.View
import com.google.android.filament.Viewport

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
        fun shouldShowPip(
            cameraPipEnabled: Boolean,
            isExporting: Boolean,
            viewportWidth: Int,
            viewportHeight: Int
        ): Boolean = GlCameraPipPass.shouldRenderPip(
            cameraPipEnabled = cameraPipEnabled,
            isExporting = isExporting,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight
        )

        fun computeRect(
            viewportW: Int,
            viewportH: Int,
            aspectPreset: AspectRatioPreset,
            corner: CameraPipCorner
        ): PipViewportRect = GlCameraPipPass.computePipRect(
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

    /**
     * Updates and returns the secondary [View] to render inside the same `beginFrame()`/`endFrame()`
     * pair, or `null` when PiP is disabled, viewport is too small, or no active Scene Camera exists.
     */
    fun preparePipView(
        engine: Engine,
        scene: Scene,
        config: RenderConfig,
        frame: Float,
        viewportW: Int,
        viewportH: Int,
        isExporting: Boolean = false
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

        val evaluated = AnimationEvaluator.evaluate(config.scene, frame)
        val camState = evaluated.nodeStates[activeCam.id]
        val worldMat = camState?.worldMatrix ?: activeCam.transform.toMatrix()
        val pos = com.example.engine.model.Vec3(worldMat[12], worldMat[13], worldMat[14])
        val fwd = com.example.engine.model.Vec3(-worldMat[8], -worldMat[9], -worldMat[10]).normalized()
        val up = com.example.engine.model.Vec3(worldMat[4], worldMat[5], worldMat[6]).normalized()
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
