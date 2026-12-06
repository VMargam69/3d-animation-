package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Deterministic, zero-allocation Instanced Ambient Particle System.
 * Strictly capped at [MAX_AMBIENT_PARTICLES] (250) instances per emitter for locked 60 FPS on mobile GPUs.
 * Evaluates pure functions of `(seed, index, timeSeconds)` so scrubbing timeline frames and MP4 export
 * are 100% reproducible frame-for-frame.
 */
object AmbientParticleSystem {

    const val MAX_AMBIENT_PARTICLES = 250

    private fun hash01(index: Int, channel: Int, seed: Int): Float {
        var n = index * 374761393 + channel * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun wrapPos(v: Float, span: Float): Float {
        val m = v - floor(v / span) * span
        return m - span * 0.5f
    }

    private fun writeTrsInto(
        out: FloatArray,
        offset: Int,
        tx: Float,
        ty: Float,
        tz: Float,
        rotXRad: Float,
        rotYRad: Float,
        rotZRad: Float,
        sx: Float,
        sy: Float,
        sz: Float
    ) {
        val cx = cos(rotXRad); val sxr = sin(rotXRad)
        val cy = cos(rotYRad); val syr = sin(rotYRad)
        val cz = cos(rotZRad); val szr = sin(rotZRad)

        // Rz * Ry * Rx * Scale (column-major 4x4)
        val r00 = cy * cz
        val r01 = sxr * syr * cz - cx * szr
        val r02 = cx * syr * cz + sxr * szr

        val r10 = cy * szr
        val r11 = sxr * syr * szr + cx * cz
        val r12 = cx * syr * szr - sxr * cz

        val r20 = -syr
        val r21 = sxr * cy
        val r22 = cx * cy

        out[offset + 0] = r00 * sx
        out[offset + 1] = r10 * sx
        out[offset + 2] = r20 * sx
        out[offset + 3] = 0f

        out[offset + 4] = r01 * sy
        out[offset + 5] = r11 * sy
        out[offset + 6] = r21 * sy
        out[offset + 7] = 0f

        out[offset + 8] = r02 * sz
        out[offset + 9] = r12 * sz
        out[offset + 10] = r22 * sz
        out[offset + 11] = 0f

        out[offset + 12] = tx
        out[offset + 13] = ty
        out[offset + 14] = tz
        out[offset + 15] = 1f
    }

    /**
     * Writes up to [MAX_AMBIENT_PARTICLES] column-major 4x4 local-space instance matrices into [outMatrices]
     * (caller must allocate at least `count * 16` floats). Returns the exact number of matrices written.
     */
    fun evaluateParticles(
        data: AmbientParticleData,
        timeSeconds: Float,
        outMatrices: FloatArray
    ): Int {
        val maxFit = outMatrices.size / 16
        val count = data.count.coerceIn(1, MAX_AMBIENT_PARTICLES).coerceAtMost(maxFit)
        val area = data.area.coerceIn(2f, 60f)
        val heightSpan = (area * 0.65f).coerceIn(2.5f, 24f)
        val speed = data.speed.coerceIn(0.05f, 5f)
        val t = timeSeconds * speed
        val seed = data.seed

        for (i in 0 until count) {
            val h0 = hash01(i, 0, seed)
            val h1 = hash01(i, 1, seed)
            val h2 = hash01(i, 2, seed)
            val h3 = hash01(i, 3, seed)
            val h4 = hash01(i, 4, seed)
            val baseOffset = i * 16

            when (data.preset) {
                AmbientParticlePreset.DUST -> {
                    val phase = h3 * (2f * PI.toFloat())
                    val x = (h0 - 0.5f) * area + sin(t * (0.45f + h4 * 0.4f) + phase) * 0.55f
                    val y = h1 * heightSpan + cos(t * (0.35f + h3 * 0.35f) + phase) * 0.35f
                    val z = (h2 - 0.5f) * area + cos(t * (0.40f + h4 * 0.3f) + phase * 1.3f) * 0.55f
                    val s = 0.035f + h4 * 0.045f
                    writeTrsInto(outMatrices, baseOffset, x, y, z, t * 0.4f + h0, t * 0.6f + h1, 0f, s, s, s)
                }

                AmbientParticlePreset.RAIN -> {
                    val fallSpeed = 7.5f + h3 * 4.5f
                    val yRaw = h1 * heightSpan - t * fallSpeed
                    val y = (yRaw - floor(yRaw / heightSpan) * heightSpan)
                    val windDrift = -t * 1.15f
                    val x = wrapPos((h0 - 0.5f) * area + windDrift, area)
                    val z = (h2 - 0.5f) * area
                    val len = 0.24f + h4 * 0.16f
                    writeTrsInto(outMatrices, baseOffset, x, y, z, 0f, 0f, -0.14f, 0.014f, len, 0.014f)
                }

                AmbientParticlePreset.SNOW -> {
                    val fallSpeed = 1.15f + h3 * 0.85f
                    val yRaw = h1 * heightSpan - t * fallSpeed
                    val y = (yRaw - floor(yRaw / heightSpan) * heightSpan)
                    val phase = h4 * (2f * PI.toFloat())
                    val x = wrapPos((h0 - 0.5f) * area + sin(t * 1.2f + phase) * 0.65f, area)
                    val z = wrapPos((h2 - 0.5f) * area + cos(t * 1.0f + phase) * 0.65f, area)
                    val s = 0.045f + h3 * 0.055f
                    writeTrsInto(outMatrices, baseOffset, x, y, z, t * 1.3f + h0, t * 1.1f + h2, t * 0.9f, s, s, s)
                }

                AmbientParticlePreset.FIREFLIES -> {
                    val phase = h3 * (2f * PI.toFloat())
                    val orbitR = 0.45f + h4 * 1.2f
                    val x = (h0 - 0.5f) * area + sin(t * (0.7f + h3 * 0.6f) + phase) * orbitR
                    val y = 0.35f + h1 * (heightSpan * 0.45f) + sin(t * (1.1f + h4 * 0.7f) + phase * 1.7f) * 0.4f
                    val z = (h2 - 0.5f) * area + cos(t * (0.65f + h3 * 0.5f) + phase) * orbitR
                    val pulse = 0.55f + 0.45f * sin(t * (2.6f + h4 * 2.4f) + phase)
                    val s = (0.045f + h3 * 0.04f) * (0.7f + 0.6f * pulse)
                    writeTrsInto(outMatrices, baseOffset, x, y, z, 0f, t + phase, 0f, s, s, s)
                }

                AmbientParticlePreset.BIRDS -> {
                    val orbitRadius = (area * 0.22f) + h0 * (area * 0.30f)
                    val angSpeed = (0.35f + h3 * 0.28f) * (if (i % 2 == 0) 1f else 0.85f)
                    val angle = h2 * (2f * PI.toFloat()) + t * angSpeed
                    val x = cos(angle) * orbitRadius
                    val z = sin(angle) * orbitRadius * (0.72f + h4 * 0.28f)
                    val y = 2.2f + h1 * (heightSpan * 0.65f) + sin(t * 1.6f + h0 * 6.28f) * 0.42f
                    // Face tangent along flight ellipse + gentle bank + subtle wing-flap scale pulse
                    val yaw = -angle
                    val bank = sin(t * 3.8f + h3 * 6.28f) * 0.35f
                    val flapY = 0.7f + 0.55f * abs(sin(t * (6.5f + h4 * 2.5f) + h0 * 6.28f))
                    val s = 0.18f + h4 * 0.14f
                    writeTrsInto(outMatrices, baseOffset, x, y, z, 0.08f, yaw, bank, s, s * flapY, s)
                }
            }
        }
        return count
    }

    /**
     * Lightweight per-preset particle sprite mesh (<= 16 triangles) shared across all instances.
     */
    fun createParticleMesh(preset: AmbientParticlePreset): MeshData = when (preset) {
        AmbientParticlePreset.BIRDS -> {
            // Crisp V-wing stylized silhouette bird (4 triangles)
            val verts = floatArrayOf(
                0f, 0f, 0.55f,      // 0: beak
                0f, 0.08f, -0.45f,  // 1: tail
                -1.0f, 0.32f, 0.05f,// 2: left wingtip
                1.0f, 0.32f, 0.05f, // 3: right wingtip
                0f, -0.05f, 0.0f    // 4: chest keel
            )
            val norms = floatArrayOf(
                0f, 1f, 0f,
                0f, 1f, 0f,
                -0.25f, 0.96f, 0f,
                0.25f, 0.96f, 0f,
                0f, -1f, 0f
            )
            val uvs = floatArrayOf(0.5f, 1f, 0.5f, 0f, 0f, 0.5f, 1f, 0.5f, 0.5f, 0.5f)
            val idx = intArrayOf(
                0, 2, 1,
                0, 1, 3,
                0, 4, 2,
                0, 3, 4
            )
            MeshData(vertices = verts, normals = norms, uvs = uvs, indices = idx)
        }
        AmbientParticlePreset.RAIN -> {
            // Elongated streak diamond (8 triangles)
            createOctahedronMesh(1f, 1f, 1f)
        }
        else -> {
            // Clean 8-triangle octahedron flake / orb / firefly mote
            createOctahedronMesh(1f, 1f, 1f)
        }
    }

    private fun createOctahedronMesh(rx: Float, ry: Float, rz: Float): MeshData {
        val verts = floatArrayOf(
            0f, ry, 0f,    // 0 top
            rx, 0f, 0f,    // 1 +X
            0f, 0f, rz,    // 2 +Z
            -rx, 0f, 0f,   // 3 -X
            0f, 0f, -rz,   // 4 -Z
            0f, -ry, 0f    // 5 bottom
        )
        val norms = floatArrayOf(
            0f, 1f, 0f,
            1f, 0f, 0f,
            0f, 0f, 1f,
            -1f, 0f, 0f,
            0f, 0f, -1f,
            0f, -1f, 0f
        )
        val uvs = floatArrayOf(0.5f, 1f, 1f, 0.5f, 0.5f, 0.5f, 0f, 0.5f, 0.5f, 0.5f, 0.5f, 0f)
        val idx = intArrayOf(
            0, 2, 1, 0, 3, 2, 0, 4, 3, 0, 1, 4,
            5, 1, 2, 5, 2, 3, 5, 3, 4, 5, 4, 1
        )
        return MeshData(vertices = verts, normals = norms, uvs = uvs, indices = idx)
    }
}
