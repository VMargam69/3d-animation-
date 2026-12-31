package com.example.engine.filament

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.google.android.filament.View

/**
 * Hardware GPU `View.pick()` picker backed by Filament 1.82.0's renderable ID pass,
 * with instant fallback to [SceneViewportPicker] on JVM/driver quirks or empty hits.
 */
class FilamentGpuPicker {

    companion object {
        private const val TAG = "FilamentGpuPicker"

        /**
         * Pure, unit-testable Android top-left Y -> Filament bottom-left Y coordinate converter.
         */
        fun convertTopLeftToFilamentY(screenY: Float, viewportH: Int): Int {
            val safeH = viewportH.coerceAtLeast(1)
            return (safeH - screenY.toInt()).coerceIn(0, safeH - 1)
        }

        /**
         * Pure, unit-testable entity-to-nodeId resolver returning null for miss (`renderable == 0`).
         */
        fun resolveEntityToNodeId(
            renderableEntity: Int,
            entityToNodeId: Map<Int, String>
        ): String? {
            if (renderableEntity == 0) return null
            return entityToNodeId[renderableEntity]
        }
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Issues a pixel-perfect async GPU pick against [view].
     * Always falls back to [fallbackPicker] if Filament native is unavailable, if the GPU
     * returns `renderable == 0`, or on any driver quirk.
     */
    fun pickNodeAtScreenPoint(
        view: View?,
        screenX: Float,
        screenY: Float,
        viewportW: Int,
        viewportH: Int,
        entityToNodeId: Map<Int, String>,
        config: RenderConfig,
        fallbackPicker: SceneViewportPicker,
        onResult: (String?, String?) -> Unit
    ) {
        if (!FilamentEngineController.hasFilamentNative || view == null || viewportW <= 0 || viewportH <= 0) {
            val (n, b) = fallbackPicker.pickAtScreenPoint(config, screenX, screenY)
            onResult(n, b)
            return
        }
        val pickX = screenX.toInt().coerceIn(0, viewportW - 1)
        val pickY = convertTopLeftToFilamentY(screenY, viewportH)
        val snapshot = entityToNodeId.toMap()
        try {
            view.pick(pickX, pickY, mainHandler) { result ->
                val nodeId = resolveEntityToNodeId(result.renderable, snapshot)
                if (nodeId != null) {
                    onResult(nodeId, null)
                } else {
                    val (n, b) = fallbackPicker.pickAtScreenPoint(config, screenX, screenY)
                    onResult(n, b)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "GPU View.pick fallback to CPU raycast: ${t.message}")
            val (n, b) = fallbackPicker.pickAtScreenPoint(config, screenX, screenY)
            onResult(n, b)
        }
    }
}
