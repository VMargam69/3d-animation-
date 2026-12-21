package com.example.engine.vfx

import androidx.annotation.Keep
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxParticlePreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministic C++17 GPU VFX Particle Bridge (<= 2,000 active particles).
 *
 * - Writes packed instance attributes [px, py, pz, size, r, g, b, a] directly into a
 *   reusable zero-copy DirectByteBuffer for single-draw `glDrawArraysInstanced`.
 * - Falls back to an exact deterministic pure-Kotlin simulator on JVM/Robolectric tests.
 */
@Keep
object NativeVfxBridge {
    const val MAX_TOTAL_PARTICLES = VfxEmitterConfig.MAX_PARTICLES
    const val FLOATS_PER_PARTICLE = 8
    const val BYTES_PER_PARTICLE = FLOATS_PER_PARTICLE * 4
    private const val MAX_EMITTERS = 32

    private val nativeLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("draftrig_native")
            true
        }.getOrDefault(false)
    }

    // Reusable scratch arrays (zero per-frame heap allocation on GL thread)
    private val presetScratch = IntArray(MAX_EMITTERS)
    private val countScratch = IntArray(MAX_EMITTERS)
    private val seedScratch = IntArray(MAX_EMITTERS)
    private val paramScratch = FloatArray(MAX_EMITTERS * 7)

    fun createInstanceDirectBuffer(maxParticles: Int = MAX_TOTAL_PARTICLES): ByteBuffer =
        ByteBuffer.allocateDirect(maxParticles.coerceIn(1, MAX_TOTAL_PARTICLES) * BYTES_PER_PARTICLE)
            .order(ByteOrder.nativeOrder())

    /**
     * Simulates all enabled [emitters] at [timeSec] directly into [outDirectBuffer].
     * Returns the exact active particle count written (`0..MAX_TOTAL_PARTICLES`).
     */
    fun simulateIntoBuffer(
        emitters: List<VfxEmitterConfig>,
        timeSec: Float,
        outDirectBuffer: ByteBuffer
    ): Int {
        if (emitters.isEmpty()) return 0
        var n = 0
        for (i in emitters.indices) {
            val em = emitters[i]
            if (!em.enabled || em.count <= 0) continue
            if (n >= MAX_EMITTERS) break
            val c = em.clamped()
            presetScratch[n] = c.preset.ordinal
            countScratch[n] = c.count
            seedScratch[n] = c.seed
            val pBase = n * 7
            paramScratch[pBase + 0] = c.position.x
            paramScratch[pBase + 1] = c.position.y
            paramScratch[pBase + 2] = c.position.z
            paramScratch[pBase + 3] = c.scale
            paramScratch[pBase + 4] = c.radius
            paramScratch[pBase + 5] = 0f // use preset default lifetime
            paramScratch[pBase + 6] = 0f
            n++
        }
        if (n == 0) return 0

        outDirectBuffer.clear()
        val count = if (nativeLoaded) {
            runCatching {
                nativeSimulateIntoBuffer(
                    presetScratch.copyOf(n),
                    countScratch.copyOf(n),
                    seedScratch.copyOf(n),
                    paramScratch.copyOf(n * 7),
                    timeSec,
                    outDirectBuffer
                )
            }.getOrElse {
                simulateFallbackIntoBuffer(emitters, timeSec, outDirectBuffer)
            }
        } else {
            simulateFallbackIntoBuffer(emitters, timeSec, outDirectBuffer)
        }
        outDirectBuffer.position(0)
        outDirectBuffer.limit((count.coerceIn(0, MAX_TOTAL_PARTICLES)) * BYTES_PER_PARTICLE)
        return count.coerceIn(0, MAX_TOTAL_PARTICLES)
    }

    /** Exact Kotlin mirror of vfx_particles.cpp for JVM/Robolectric tests & safety fallback. */
    fun simulateFallbackIntoBuffer(
        emitters: List<VfxEmitterConfig>,
        timeSec: Float,
        outDirectBuffer: ByteBuffer
    ): Int {
        val fb: FloatBuffer = outDirectBuffer.asFloatBuffer()
        val capParticles = minOf(MAX_TOTAL_PARTICLES, fb.capacity() / FLOATS_PER_PARTICLE)
        val tSafe = if (timeSec.isFinite() && timeSec >= 0f) timeSec else 0f
        var written = 0
        val twoPi = (PI * 2.0).toFloat()

        for (eIdx in emitters.indices) {
            if (written >= capParticles) break
            val rawEm = emitters[eIdx]
            if (!rawEm.enabled) continue
            val em = rawEm.clamped()
            val budget = minOf(em.count, capParticles - written)
            if (budget <= 0) continue

            val scale = em.scale.coerceIn(0.1f, 8.0f)
            val radius = em.radius.coerceIn(0.05f, 12.0f) * scale
            val baseSeed = em.seed xor (eIdx * 747796405)
            val life = when (em.preset) {
                VfxParticlePreset.FIRE -> 1.15f
                VfxParticlePreset.SMOKE -> 3.20f
                VfxParticlePreset.SPARKS -> 1.05f
                VfxParticlePreset.RAIN -> 1.25f
                VfxParticlePreset.SNOW -> 4.60f
                VfxParticlePreset.MAGIC -> 2.40f
                VfxParticlePreset.STREAKS -> 0.65f
                VfxParticlePreset.SHOCKWAVE_RING -> 1.05f
                VfxParticlePreset.DEBRIS_ROCKS -> 1.85f
                VfxParticlePreset.LOOSE_WISPS -> 1.90f
            }

            for (i in 0 until budget) {
                val pSeed = baseSeed xor (i * -1640531527)
                val r0 = rand01(pSeed + 1)
                val r1 = rand01(pSeed + 2)
                val r2 = rand01(pSeed + 3)
                val r3 = rand01(pSeed + 4)
                val r4 = rand01(pSeed + 5)

                val ageFull = tSafe + r0 * life
                val cycleIdx = floor(ageFull / life)
                val localT = ageFull - cycleIdx * life
                val u = (localT / life).coerceIn(0f, 1f)

                val cSeed = pSeed xor (cycleIdx.toInt() * 1597334677)
                val jx = (rand01(cSeed + 11) - 0.5f) * 2f
                val jz = (rand01(cSeed + 13) - 0.5f) * 2f

                val angle = r1 * twoPi
                val radDist = sqrt(r2) * radius
                val ox = cos(angle) * radDist
                val oz = sin(angle) * radDist

                var px = em.position.x
                var py = em.position.y
                var pz = em.position.z
                var pSize = 0.2f * scale
                var cr = 1f
                var cg = 1f
                var cb = 1f
                var ca = 1f

                when (em.preset) {
                    VfxParticlePreset.FIRE -> {
                        val riseSpeed = (1.6f + r3 * 1.4f) * scale
                        val curl = sin(localT * 5.2f + r4 * twoPi) * 0.16f * scale * u
                        val cone = 1f - u * 0.55f
                        px += ox * cone * 0.55f + curl + jx * 0.08f * u * scale
                        py += u * riseSpeed * life * 0.72f
                        pz += oz * cone * 0.55f + cos(localT * 4.4f + r2 * twoPi) * 0.14f * scale * u + jz * 0.08f * u * scale
                        pSize = lerpf(0.36f, 0.08f, u) * scale * (0.75f + 0.5f * r4)
                        cr = 1f
                        cg = lerpf(0.95f, 0.16f, u)
                        cb = lerpf(0.45f, 0.02f, minOf(1f, u * 1.8f))
                        ca = sin(u * PI.toFloat()) * (1f - u * 0.45f) * 0.92f
                    }
                    VfxParticlePreset.SMOKE -> {
                        val riseSpeed = (0.75f + r3 * 0.55f) * scale
                        val drift = u * 0.85f * scale
                        px += ox * (0.4f + u * 1.1f) + drift * 0.7f + sin(localT * 1.9f + r4 * twoPi) * 0.18f * scale
                        py += u * riseSpeed * life * 0.65f
                        pz += oz * (0.4f + u * 1.1f) + cos(localT * 1.5f + r2 * twoPi) * 0.18f * scale
                        pSize = lerpf(0.28f, 1.05f, u) * scale * (0.8f + 0.4f * r4)
                        val shade = lerpf(0.26f, 0.56f, u)
                        cr = shade; cg = shade * 1.01f; cb = shade * 1.05f
                        ca = minOf(1f, u * 5f) * (1f - u) * (1f - u) * 0.55f
                    }
                    VfxParticlePreset.SPARKS -> {
                        val vx = (cos(angle) * (1.2f + r3 * 2.2f) + jx * 0.35f) * scale
                        val vy = (2.1f + r4 * 2.6f) * scale
                        val vz = (sin(angle) * (1.2f + r3 * 2.2f) + jz * 0.35f) * scale
                        val g = 5.4f * scale
                        val drag = 1f - 0.18f * u
                        px += vx * localT * drag
                        py += vy * localT - 0.5f * g * localT * localT
                        if (py < em.position.y) py = em.position.y + abs(py - em.position.y) * 0.35f
                        pz += vz * localT * drag
                        pSize = lerpf(0.11f, 0.03f, u) * scale
                        cr = 1f; cg = lerpf(0.92f, 0.35f, u); cb = lerpf(0.55f, 0.05f, u)
                        ca = (1f - u * u) * 0.98f
                    }
                    VfxParticlePreset.RAIN -> {
                        val area = 4.2f * scale
                        px += (r1 - 0.5f) * 2f * area + 0.45f * scale * u
                        py += 5.8f * scale * (1f - u)
                        pz += (r2 - 0.5f) * 2f * area
                        pSize = (0.09f + 0.04f * r3) * scale
                        cr = 0.68f; cg = 0.84f; cb = 1f
                        ca = (if (u < 0.08f) u / 0.08f else if (u > 0.92f) (1f - u) / 0.08f else 1f) * 0.62f
                    }
                    VfxParticlePreset.SNOW -> {
                        val area = 4.5f * scale
                        px += (r1 - 0.5f) * 2f * area + sin(tSafe * 1.4f + r3 * twoPi) * 0.38f * scale
                        py += 5.2f * scale * (1f - u)
                        pz += (r2 - 0.5f) * 2f * area + cos(tSafe * 1.1f + r4 * twoPi) * 0.32f * scale
                        pSize = (0.08f + 0.06f * r4) * scale
                        cr = 0.94f; cg = 0.97f; cb = 1f
                        ca = minOf(1f, u * 5f) * (1f - maxOf(0f, (u - 0.82f) / 0.18f)) * 0.82f
                    }
                    VfxParticlePreset.MAGIC -> {
                        val dir = if (r3 > 0.5f) 1f else -1f
                        val theta = angle + u * 4.2f + dir * localT * 1.6f
                        val swirlR = (0.35f + 0.95f * sin(u * PI.toFloat()) + 0.25f * r2) * scale
                        px += cos(theta) * swirlR
                        py += u * (2.6f + r4 * 0.8f) * scale
                        pz += sin(theta) * swirlR
                        pSize = lerpf(0.07f, 0.19f, sin(u * PI.toFloat())) * scale
                        cr = lerpf(0.20f, 0.82f, u)
                        cg = lerpf(0.88f, 0.38f, u)
                        cb = lerpf(1.0f, 0.98f, u * 0.5f)
                        ca = sin(u * PI.toFloat()) * 0.90f
                    }
                    VfxParticlePreset.STREAKS -> {
                        val elev = (r2 - 0.42f) * 0.85f
                        val speed = 3.2f + r3 * 3.8f
                        val travel = radius * (0.25f + u * speed * 1.4f)
                        px += cos(angle) * cos(elev) * travel
                        py += sin(elev) * travel
                        pz += sin(angle) * cos(elev) * travel
                        pSize = lerpf(0.22f, 0.05f, u) * scale * (0.75f + 0.5f * r4)
                        cr = 0.88f + 0.12f * r4; cg = 0.94f; cb = 1.0f
                        ca = (1f - u) * (1f - u) * 0.96f
                    }
                    VfxParticlePreset.SHOCKWAVE_RING -> {
                        val ringAng = angle + u * 0.35f
                        val ringRad = radius * (0.2f + u * (2.6f + r2 * 0.55f))
                        px += cos(ringAng) * ringRad
                        py += 0.05f + sin(u * PI.toFloat()) * (0.12f + r3 * 0.18f) * scale
                        pz += sin(ringAng) * ringRad
                        pSize = lerpf(0.26f, 0.10f, u) * scale * (0.8f + 0.4f * r4)
                        cr = 0.92f; cg = lerpf(0.96f, 0.71f, u); cb = 1.0f
                        ca = sin(u * PI.toFloat()) * (1f - u * 0.35f) * 0.90f
                    }
                    VfxParticlePreset.DEBRIS_ROCKS -> {
                        val hSpeed = (1.1f + r2 * 2.4f) * maxOf(radius, 0.3f)
                        val vSpeed = (2.6f + r3 * 3.4f) * scale
                        px += cos(angle) * hSpeed * localT
                        val y = em.position.y + vSpeed * localT - 4.9f * scale * localT * localT
                        py = maxOf(em.position.y - 0.12f * scale, y)
                        pz += sin(angle) * hSpeed * localT
                        pSize = lerpf(0.18f, 0.10f, u) * scale * (0.7f + 0.6f * r4)
                        val rockShade = 0.28f + 0.28f * r4
                        cr = rockShade * 1.08f; cg = rockShade * 0.98f; cb = rockShade * 0.90f
                        ca = (1f - ((u - 0.72f) / 0.28f).coerceIn(0f, 1f)) * 0.96f
                    }
                    VfxParticlePreset.LOOSE_WISPS -> {
                        val wispAng = angle + localT * (1.2f + r3 * 1.1f)
                        val wispRad = radius * (0.35f + 0.85f * r2 + u * 0.4f)
                        px += cos(wispAng) * wispRad + sin(localT * 2.7f + r4 * twoPi) * 0.18f * scale
                        py += localT * (0.85f + r4 * 1.1f) * scale
                        pz += sin(wispAng) * wispRad + cos(localT * 2.3f + r3 * twoPi) * 0.18f * scale
                        pSize = (0.12f + 0.14f * r3) * scale * sin(u * PI.toFloat())
                        cr = 0.55f + 0.40f * r4; cg = 0.80f + 0.18f * r3; cb = 1.0f
                        ca = sin(u * PI.toFloat()) * 0.78f
                    }
                }

                val base = written * FLOATS_PER_PARTICLE
                fb.put(base + 0, px)
                fb.put(base + 1, py)
                fb.put(base + 2, pz)
                fb.put(base + 3, pSize)
                fb.put(base + 4, cr.coerceIn(0f, 1f))
                fb.put(base + 5, cg.coerceIn(0f, 1f))
                fb.put(base + 6, cb.coerceIn(0f, 1f))
                fb.put(base + 7, ca.coerceIn(0f, 1f))
                written++
            }
        }
        return written
    }

    private fun hash32(x0: Int): Int {
        var x = x0 + -1640531527
        x = (x xor (x ushr 16)) * -2048144789
        x = (x xor (x ushr 13)) * -1028477387
        return x xor (x ushr 16)
    }

    private fun rand01(seed: Int): Float = (hash32(seed) and 0x00FFFFFF) * (1f / 16777216f)

    private fun lerpf(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    @JvmStatic
    private external fun nativeSimulateIntoBuffer(
        presets: IntArray,
        counts: IntArray,
        seeds: IntArray,
        params7: FloatArray,
        timeSec: Float,
        directOutBuffer: ByteBuffer
    ): Int
}
