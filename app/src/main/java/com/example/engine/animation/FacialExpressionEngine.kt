package com.example.engine.animation

import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.MeshData
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% offline Facial Expression & Auto Natural Eye Blink Engine, plus
 * Anime Auto Smooth Face Normals utility (ellipsoidal normal blending for clean cel-shading).
 *
 * Strictly preserves active offline 4-band Lip-Sync mouth jaw animation (`mouthOpen` / `mouthWidth`)
 * when blending expressions and automatic eye blinks.
 */
object FacialExpressionEngine {

    /**
     * Computes deterministic natural eye blink pulse in [0f, 1f].
     * Fires every 2.5s to 4.5s (deterministic per-cycle jitter from [nodeSeed]) with a natural
     * ~0.16s smooth blink close/open curve.
     */
    fun computeAutoBlinkAmount(timeSec: Float, nodeSeed: Int = 0): Float {
        if (!timeSec.isFinite() || timeSec < 0f) return 0f
        val cycleLen = 3.5f
        val cycleIdx = floor(timeSec / cycleLen).toInt()
        val localT = timeSec - cycleIdx * cycleLen

        // Deterministic pseudo-random offset inside [0.4s, 2.9s] so intervals vary naturally between 2.5s..4.5s
        val hash = sin((cycleIdx * 12.9898 + nodeSeed * 78.233)) * 43758.5453
        val frac = (hash - floor(hash)).toFloat()
        val blinkStart = 0.55f + frac * 1.95f
        val blinkDuration = 0.16f

        val dt = localT - blinkStart
        if (dt < 0f || dt > blinkDuration) return 0f
        val phase = (dt / blinkDuration).coerceIn(0f, 1f)
        // Smooth bell curve peaking at 1.0 in the middle of the blink
        val s = sin(phase * Math.PI.toFloat())
        return (s * s).coerceIn(0f, 1f)
    }

    /**
     * Evaluates a standalone [FacialExpressionPreset] scaled by [weight] in [0f, 1f].
     */
    fun evaluatePreset(preset: FacialExpressionPreset, weight: Float = 1.0f): FacialAnimationState {
        val w = weight.coerceIn(0f, 1f)
        return when (preset) {
            FacialExpressionPreset.NEUTRAL -> FacialAnimationState(active = true)
            FacialExpressionPreset.SMILE -> FacialAnimationState(
                active = true,
                mouthSmile = 0.88f * w,
                mouthWidth = 1.0f + 0.16f * w,
                eyeSquint = 0.28f * w,
                browRaise = 0.18f * w
            )
            FacialExpressionPreset.ANGRY -> FacialAnimationState(
                active = true,
                mouthSmile = -0.68f * w,
                mouthWidth = 1.0f - 0.12f * w,
                browTilt = -0.92f * w,
                browRaise = -0.58f * w,
                eyeSquint = 0.48f * w
            )
            FacialExpressionPreset.SURPRISED -> FacialAnimationState(
                active = true,
                mouthOpen = 0.58f * w,
                mouthWidth = 1.0f - 0.24f * w,
                browRaise = 0.90f * w,
                eyeWide = 0.92f * w
            )
            FacialExpressionPreset.BLINK -> FacialAnimationState(
                active = true,
                blinkAmount = 1.0f * w,
                eyeSquint = 0.25f * w
            )
            FacialExpressionPreset.WINK -> FacialAnimationState(
                active = true,
                blinkAmount = 0.52f * w,
                eyeSquint = 0.72f * w,
                mouthSmile = 0.62f * w,
                browRaise = 0.22f * w
            )
        }
    }

    /**
     * Blends [config] (expression preset + optional automatic natural eye blink) onto [base]
     * WITHOUT overwriting active 4-band Lip-Sync mouth jaw animation (`mouthOpen` & `mouthWidth`).
     */
    fun blendExpression(
        base: FacialAnimationState,
        config: FacialExpressionConfig,
        timeSec: Float,
        nodeSeed: Int = 0,
        preserveLipSyncMouth: Boolean = false
    ): FacialAnimationState {
        val target = evaluatePreset(config.preset, config.weight)
        val autoBlink = if (config.autoBlink) computeAutoBlinkAmount(timeSec, nodeSeed) else 0f

        val finalBlink = max(max(base.blinkAmount, target.blinkAmount), autoBlink).coerceIn(0f, 1f)
        val finalMouthOpen = if (preserveLipSyncMouth) {
            // Strictly preserve offline Lip-Sync jaw open without overwriting it
            base.mouthOpen
        } else {
            max(base.mouthOpen, target.mouthOpen).coerceIn(0f, 1f)
        }
        val finalMouthWidth = if (preserveLipSyncMouth) {
            base.mouthWidth
        } else {
            if (config.preset == FacialExpressionPreset.NEUTRAL) base.mouthWidth else target.mouthWidth
        }
        val finalSmile = if (config.preset == FacialExpressionPreset.NEUTRAL) {
            base.mouthSmile
        } else {
            (base.mouthSmile * 0.25f + target.mouthSmile * 0.85f).coerceIn(-1f, 1f)
        }
        val finalBrowTilt = if (config.preset == FacialExpressionPreset.NEUTRAL) base.browTilt else target.browTilt
        val finalBrowRaise = if (config.preset == FacialExpressionPreset.NEUTRAL) {
            base.browRaise
        } else {
            (base.browRaise * 0.3f + target.browRaise * 0.85f).coerceIn(-1f, 1f)
        }
        val finalSquint = max(base.eyeSquint, target.eyeSquint).coerceIn(0f, 1f)
        val finalWide = if (finalBlink > 0.4f) 0f else max(base.eyeWide, target.eyeWide).coerceIn(0f, 1f)

        return base.copy(
            active = true,
            blinkAmount = finalBlink,
            mouthOpen = finalMouthOpen,
            mouthWidth = finalMouthWidth.coerceIn(0.45f, 1.45f),
            mouthSmile = finalSmile,
            browTilt = finalBrowTilt.coerceIn(-1f, 1f),
            browRaise = finalBrowRaise,
            eyeSquint = finalSquint,
            eyeWide = finalWide
        )
    }

    /**
     * Anime Auto Smooth Face Normals:
     * Blends vertex normals in the upper head/face region toward a soft ellipsoid center so
     * cel-shaded anime faces stay clean without harsh jagged nose/cheek shadow artifacts.
     * Returns a new [MeshData] with strictly finite unit-length normals.
     */
    fun applySmoothFaceNormals(mesh: MeshData, blendFactor: Float = 0.72f): MeshData {
        val vc = mesh.vertexCount
        if (vc == 0 || mesh.normals.size < vc * 3) return mesh

        val bounds = mesh.computeLocalBounds()
        val height = (bounds.max.y - bounds.min.y).coerceAtLeast(1e-4f)
        val centerX = (bounds.min.x + bounds.max.x) * 0.5f
        val centerZ = (bounds.min.z + bounds.max.z) * 0.5f
        // Upper head region starts around 72% height on full-body characters, or full volume on standalone heads
        val isFullBodyProportion = height > ((bounds.max.x - bounds.min.x).coerceAtLeast(0.01f) * 1.55f)
        val headMinY = if (isFullBodyProportion) bounds.min.y + height * 0.72f else bounds.min.y
        val headCenterY = (headMinY + bounds.max.y) * 0.5f
        val radiusY = ((bounds.max.y - headMinY) * 0.5f).coerceAtLeast(0.08f)
        val radiusX = ((bounds.max.x - bounds.min.x) * 0.35f).coerceAtLeast(0.08f)
        val radiusZ = ((bounds.max.z - bounds.min.z) * 0.42f).coerceAtLeast(0.08f)

        val alpha = blendFactor.coerceIn(0f, 1f)
        val outNormals = mesh.normals.copyOf()

        for (i in 0 until vc) {
            val i3 = i * 3
            val vx = mesh.vertices[i3]
            val vy = mesh.vertices[i3 + 1]
            val vz = mesh.vertices[i3 + 2]
            if (vy < headMinY) continue

            // Smooth vertical transition at neck boundary
            val neckFade = if (isFullBodyProportion) {
                ((vy - headMinY) / (height * 0.08f).coerceAtLeast(0.02f)).coerceIn(0f, 1f)
            } else {
                1f
            }

            // Ellipsoid outward normal at (vx, vy, vz)
            val ex = (vx - centerX) / (radiusX * radiusX)
            val ey = (vy - headCenterY) / (radiusY * radiusY)
            val ez = (vz - centerZ) / (radiusZ * radiusZ)
            val eLen = sqrt(ex * ex + ey * ey + ez * ez)
            if (eLen < 1e-6f || !eLen.isFinite()) continue

            val enx = ex / eLen
            val eny = ey / eLen
            val enz = ez / eLen

            val nx = outNormals[i3]
            val ny = outNormals[i3 + 1]
            val nz = outNormals[i3 + 2]
            val w = alpha * neckFade

            val bx = nx * (1f - w) + enx * w
            val by = ny * (1f - w) + eny * w
            val bz = nz * (1f - w) + enz * w
            val bLen = sqrt(bx * bx + by * by + bz * bz)
            if (bLen > 1e-6f && bLen.isFinite()) {
                outNormals[i3] = bx / bLen
                outNormals[i3 + 1] = by / bLen
                outNormals[i3 + 2] = bz / bLen
            } else {
                outNormals[i3] = enx
                outNormals[i3 + 1] = eny
                outNormals[i3 + 2] = enz
            }
        }

        return mesh.copy(normals = outNormals).bumpVersion()
    }
}
