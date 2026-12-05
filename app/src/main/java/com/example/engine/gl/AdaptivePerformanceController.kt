package com.example.engine.gl

/**
 * Zero-allocation EMA frame-time monitor & adaptive viewport quality scaler for 60 FPS
 * interactive rendering on budget/mid-range Android GPUs.
 *
 * Critical Guardrail: When [forExport] is `true`, [effectiveRenderScale] ALWAYS returns `1.0f`
 * so MP4 & Image Sequence exports render at full crisp quality regardless of live viewport load.
 */
class AdaptivePerformanceController {

    companion object {
        const val SCALE_FULL = 1.0f
        const val SCALE_MEDIUM = 0.85f
        const val SCALE_LOW = 0.75f

        const val THRESHOLD_RECOVER_MS = 16.0f
        const val THRESHOLD_SMOOTH_MS = 18.0f
        const val THRESHOLD_STEP_DOWN_1_MS = 24.0f
        const val THRESHOLD_STEP_DOWN_2_MS = 34.0f

        const val LOW_RAM_HEAP_THRESHOLD_BYTES = 384L * 1024L * 1024L
        const val SHADOW_RES_LOW_RAM = 1024
        const val SHADOW_RES_STANDARD = 2048

        private const val EMA_ALPHA = 0.20f
        private const val RECOVERY_STREAK_REQUIRED = 8

        /**
         * Selects the GPU shadow map resolution based on device memory tier:
         * - `1024` on low-RAM phones (`isLowRamDevice` or JVM heap < 384 MB) — saves 75% shadow VRAM.
         * - `2048` on standard & flagship devices (`>= 384 MB` heap).
         */
        fun selectShadowMapResolution(maxHeapBytes: Long, isLowRamDevice: Boolean): Int {
            return if (isLowRamDevice || maxHeapBytes < LOW_RAM_HEAP_THRESHOLD_BYTES) {
                SHADOW_RES_LOW_RAM
            } else {
                SHADOW_RES_STANDARD
            }
        }
    }

    var smoothedFrameMs: Float = 16.6f
        private set

    var renderScale: Float = SCALE_FULL
        private set

    private var fastFrameStreak: Int = 0

    /**
     * Records a frame duration in milliseconds and returns the updated interactive render scale.
     * Export frames (`forExport = true`) always return `1.0f` without mutating interactive state.
     */
    fun recordFrameTimeMs(frameTimeMs: Float, forExport: Boolean = false): Float {
        if (forExport) return SCALE_FULL
        if (!frameTimeMs.isFinite() || frameTimeMs <= 0f) return renderScale

        val clamped = frameTimeMs.coerceIn(1.0f, 250.0f)
        smoothedFrameMs = smoothedFrameMs * (1f - EMA_ALPHA) + clamped * EMA_ALPHA

        when {
            smoothedFrameMs > THRESHOLD_STEP_DOWN_2_MS -> {
                renderScale = SCALE_LOW
                fastFrameStreak = 0
            }
            smoothedFrameMs > THRESHOLD_STEP_DOWN_1_MS -> {
                if (renderScale > SCALE_MEDIUM) renderScale = SCALE_MEDIUM
                fastFrameStreak = 0
            }
            smoothedFrameMs <= THRESHOLD_RECOVER_MS -> {
                fastFrameStreak++
                if (fastFrameStreak >= RECOVERY_STREAK_REQUIRED) {
                    renderScale = when {
                        renderScale < SCALE_MEDIUM -> SCALE_MEDIUM
                        renderScale < SCALE_FULL -> SCALE_FULL
                        else -> SCALE_FULL
                    }
                    fastFrameStreak = 0
                }
            }
            smoothedFrameMs <= THRESHOLD_SMOOTH_MS -> {
                // Comfortable 55-60 FPS zone: hold steady without thrashing
                fastFrameStreak = 0
            }
            else -> {
                fastFrameStreak = 0
            }
        }
        return renderScale
    }

    /**
     * Always returns `1.0f` during export; returns adaptive scale (`0.75f..1.0f`) during live preview.
     */
    fun effectiveRenderScale(forExport: Boolean): Float =
        if (forExport) SCALE_FULL else renderScale

    fun reset() {
        smoothedFrameMs = 16.6f
        renderScale = SCALE_FULL
        fastFrameStreak = 0
    }
}
