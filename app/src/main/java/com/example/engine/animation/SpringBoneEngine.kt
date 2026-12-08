package com.example.engine.animation

import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.Vec3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% offline, deterministic 60 FPS Spring / Jiggle Bone Physics Engine
 * for secondary animation chains (hair ponytails, capes, tails, ribbons, earrings).
 *
 * Features:
 * - Zero per-frame heap allocations in the real-time [SpringBoneChainSolver.step] hot loop.
 * - Deterministic analytic spring-damper evaluator [evaluateSpringRotationDeg] for exact
 *   timeline scrubbing and MP4 video export parity (no frame-order drift or NaN divergence).
 */
object SpringBoneEngine {

    private const val MAX_ANGLE_DEG = 38f

    /**
     * Zero-allocation stateful spring-damper solver for real-time 60 FPS secondary chains.
     * Pre-allocates primitive FloatArrays once at construction.
     */
    class SpringBoneChainSolver(val capacity: Int = 16) {
        val posX = FloatArray(capacity)
        val posY = FloatArray(capacity)
        val posZ = FloatArray(capacity)
        val velX = FloatArray(capacity)
        val velY = FloatArray(capacity)
        val velZ = FloatArray(capacity)
        private val initialized = BooleanArray(capacity)

        fun reset() {
            for (i in 0 until capacity) {
                posX[i] = 0f; posY[i] = 0f; posZ[i] = 0f
                velX[i] = 0f; velY[i] = 0f; velZ[i] = 0f
                initialized[i] = false
            }
        }

        /**
         * Advances spring bone [slot] toward target anchor ([targetX], [targetY], [targetZ])
         * with strictly zero heap allocations. Sub-steps safely if dt > 1/60s to guarantee stability.
         */
        fun step(
            slot: Int,
            targetX: Float,
            targetY: Float,
            targetZ: Float,
            config: SpringBoneConfig,
            dtSec: Float
        ) {
            if (slot !in 0 until capacity) return
            if (!initialized[slot]) {
                posX[slot] = targetX
                posY[slot] = targetY
                posZ[slot] = targetZ
                velX[slot] = 0f
                velY[slot] = 0f
                velZ[slot] = 0f
                initialized[slot] = true
                return
            }

            val clampedDt = dtSec.coerceIn(0.0005f, 0.05f)
            val subSteps = if (clampedDt > 0.02f) 2 else 1
            val h = clampedDt / subSteps.toFloat()

            // Stable spring constants mapped from user-friendly 0..1 UI sliders
            val kStiff = (18f + config.stiffness.coerceIn(0.02f, 1.0f) * 140f)
            val cDamp = (2.0f + config.damping.coerceIn(0.05f, 1.0f) * 18f)
            val gravAccel = -config.gravity.coerceIn(0f, 2.0f) * 9.81f

            var px = posX[slot]
            var py = posY[slot]
            var pz = posZ[slot]
            var vx = velX[slot]
            var vy = velY[slot]
            var vz = velZ[slot]

            for (s in 0 until subSteps) {
                val ax = (targetX - px) * kStiff - vx * cDamp
                val ay = (targetY - py) * kStiff - vy * cDamp + gravAccel
                val az = (targetZ - pz) * kStiff - vz * cDamp

                // Semi-implicit Euler integration (unconditionally stable for chosen k/c/h)
                vx = (vx + ax * h).coerceIn(-25f, 25f)
                vy = (vy + ay * h).coerceIn(-25f, 25f)
                vz = (vz + az * h).coerceIn(-25f, 25f)

                px += vx * h
                py += vy * h
                pz += vz * h
            }

            // Clamp maximum displacement stretch to prevent explosion on teleports
            val dx = px - targetX
            val dy = py - targetY
            val dz = pz - targetZ
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            val maxStretch = 0.65f
            if (dist > maxStretch && dist.isFinite()) {
                val inv = maxStretch / dist
                px = targetX + dx * inv
                py = targetY + dy * inv
                pz = targetZ + dz * inv
            }

            posX[slot] = if (px.isFinite()) px else targetX
            posY[slot] = if (py.isFinite()) py else targetY
            posZ[slot] = if (pz.isFinite()) pz else targetZ
            velX[slot] = if (vx.isFinite()) vx else 0f
            velY[slot] = if (vy.isFinite()) vy else 0f
            velZ[slot] = if (vz.isFinite()) vz else 0f
        }
    }

    /**
     * Deterministic scrub-safe spring-damper bone rotation evaluator for [AnimationEvaluator].
     * Combines gravity droop, parent locomotion/body inertia impulse, and damped harmonic bounce
     * so every timeline frame produces identical smooth motion during scrubbing and MP4 export.
     */
    fun evaluateSpringRotationDeg(
        config: SpringBoneConfig,
        timeSec: Float,
        parentMotionAmp: Float,
        phaseSeed: Float = 0f
    ): Vec3 {
        val stiff = config.stiffness.coerceIn(0.05f, 1.0f)
        val damp = config.damping.coerceIn(0.05f, 1.0f)
        val grav = config.gravity.coerceIn(0f, 1.5f)

        // Natural angular frequency omega (rad/s) & damping envelope
        val omega = 3.2f + stiff * 8.5f
        val dampFactor = 1f / (0.65f + damp * 1.85f)
        val safeTime = timeSec.coerceAtLeast(0f)

        // Subtle continuous ambient settle + locomotion-driven inertia bounce
        val impulse = (0.32f + parentMotionAmp.coerceIn(0f, 2.0f) * 1.15f) * dampFactor
        val ringDecay = 0.45f + 0.55f * exp(-damp * (safeTime % 1.25f) * 1.4f)

        val pitchGravitySag = grav * (14f * (1.15f - stiff * 0.65f))
        val pitchOsc = sin(safeTime * omega + phaseSeed) * 8.5f * impulse * ringDecay
        val rollOsc = cos(safeTime * (omega * 0.78f) + phaseSeed * 1.37f) * 6.8f * impulse * ringDecay
        val yawLag = sin(safeTime * (omega * 0.55f) + phaseSeed * 0.8f) * 4.2f * impulse

        val rx = (pitchGravitySag + pitchOsc).coerceIn(-MAX_ANGLE_DEG, MAX_ANGLE_DEG)
        val ry = yawLag.coerceIn(-MAX_ANGLE_DEG, MAX_ANGLE_DEG)
        val rz = rollOsc.coerceIn(-MAX_ANGLE_DEG, MAX_ANGLE_DEG)
        return Vec3(
            if (rx.isFinite()) rx else 0f,
            if (ry.isFinite()) ry else 0f,
            if (rz.isFinite()) rz else 0f
        )
    }
}
