package com.example.engine.gl

import android.opengl.GLES30
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPipCorner
import kotlin.math.roundToInt

/**
 * Pixel-space rectangle inside the GL viewport for the Live Cinema Camera PiP inset.
 * Origin `(x, y)` follows OpenGL bottom-left coordinates.
 */
data class PipViewportRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * Self-contained GLES 3.0 Live Cinema Camera Picture-in-Picture (PiP) helper.
 *
 * Computes exact corner rects matching the active social [AspectRatioPreset] clamped strictly
 * inside viewport bounds, and draws a crisp 2px subtle frame border around the inset.
 * Strictly bypassed during offline MP4/PNG export (`isExporting == true`) so exported videos
 * never contain the editor PiP window.
 */
internal class GlCameraPipPass {

    companion object {
        fun shouldRenderPip(
            cameraPipEnabled: Boolean,
            isExporting: Boolean,
            viewportWidth: Int,
            viewportHeight: Int
        ): Boolean = cameraPipEnabled && !isExporting && viewportWidth >= 180 && viewportHeight >= 180

        /**
         * Pure math helper computing an aspect-matched corner PiP rect in OpenGL bottom-left coords,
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
            val maxW = ((safeW * maxFraction.coerceIn(0.15f, 0.45f)).roundToInt())
                .coerceAtMost((safeW - clampedMargin * 2).coerceAtLeast(1))
            val maxH = ((safeH * maxFraction.coerceIn(0.15f, 0.45f)).roundToInt())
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
    }

    private var borderProgram: Int = 0
    private var uBorderRectPx: Int = -1
    private var uBorderColor: Int = -1
    private var uBorderThicknessPx: Int = -1

    fun initPrograms() {
        borderProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.SSAO_VERTEX_SHADER,
            ShaderLibrary.PIP_BORDER_FRAGMENT_SHADER
        )
        if (borderProgram != 0) {
            uBorderRectPx = GLES30.glGetUniformLocation(borderProgram, "uPipRectPx")
            uBorderColor = GLES30.glGetUniformLocation(borderProgram, "uBorderColor")
            uBorderThicknessPx = GLES30.glGetUniformLocation(borderProgram, "uThicknessPx")
        }
    }

    /**
     * Draws a crisp 2px subtle cyan-white border strictly around [rect] in full viewport space.
     */
    fun drawBorder(rect: PipViewportRect, fullscreenVao: Int, thicknessPx: Float = 2.0f) {
        if (borderProgram == 0 || fullscreenVao == 0) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(borderProgram)
        GLES30.glUniform4f(
            uBorderRectPx,
            rect.x.toFloat(),
            rect.y.toFloat(),
            (rect.x + rect.width).toFloat(),
            (rect.y + rect.height).toFloat()
        )
        GLES30.glUniform4f(uBorderColor, 0.22f, 0.74f, 0.97f, 0.88f)
        GLES30.glUniform1f(uBorderThicknessPx, thicknessPx.coerceIn(1f, 6f))
        GLES30.glBindVertexArray(fullscreenVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    fun resetOnContextLost() {
        borderProgram = 0
    }

    fun release() {
        if (borderProgram != 0) GLES30.glDeleteProgram(borderProgram)
        borderProgram = 0
    }
}
