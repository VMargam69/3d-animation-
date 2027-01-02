package com.example.engine.filament

import android.util.Log
import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.Texture
import com.google.android.filament.utils.HDRLoader
import com.google.android.filament.utils.IBLPrefilterContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class FilamentHdriPreset(
    val label: String,
    val shortLabel: String,
    val iblIntensity: Float,
    val sunColorRgb: Triple<Float, Float, Float>,
    val sunDirection: Triple<Float, Float, Float>,
    val sunLux: Float
) {
    STUDIO_SOFTBOX(
        label = "Studio Softbox",
        shortLabel = "Studio",
        iblIntensity = 28_000f,
        sunColorRgb = Triple(1.0f, 0.98f, 0.95f),
        sunDirection = Triple(-0.42f, -0.78f, -0.46f),
        sunLux = 62_000f
    ),
    GOLDEN_SUNSET(
        label = "Golden Sunset",
        shortLabel = "Sunset",
        iblIntensity = 24_000f,
        sunColorRgb = Triple(1.0f, 0.66f, 0.38f),
        sunDirection = Triple(0.72f, -0.34f, -0.60f),
        sunLux = 88_000f
    ),
    OUTDOOR_DAYLIGHT(
        label = "Outdoor Daylight",
        shortLabel = "Day",
        iblIntensity = 34_000f,
        sunColorRgb = Triple(1.0f, 0.96f, 0.90f),
        sunDirection = Triple(-0.36f, -0.82f, -0.44f),
        sunLux = 105_000f
    ),
    NEON_NIGHT(
        label = "Neon Night",
        shortLabel = "Neon",
        iblIntensity = 19_000f,
        sunColorRgb = Triple(0.45f, 0.65f, 1.0f),
        sunDirection = Triple(0.35f, -0.70f, -0.62f),
        sunLux = 28_000f
    )
}

/**
 * 100% offline GPU HDRI IBL Environment Manager for Filament 1.82.0.
 *
 * Generates procedural equirectangular HDR studio environments in pure Kotlin float math
 * (or loads user `.hdr` files via `HDRLoader`), runs GPU `IBLPrefilterContext`
 * (`EquirectangularToCubemap` + `SpecularFilter`) and computes exact 3-band spherical
 * harmonic irradiance coefficients directly from the equirectangular HDR buffer.
 *
 * Falls back cleanly to SH-only `IndirectLight` if cubemap prefiltering fails on older drivers.
 */
class FilamentEnvironmentManager {

    companion object {
        private const val TAG = "FilamentEnvMgr"
        const val DEFAULT_HDR_WIDTH = 256
        const val DEFAULT_HDR_HEIGHT = 128

        /**
         * Pure, unit-testable offline procedural equirectangular HDR generator.
         * Returns RGBA float32 array (`width * height * 4`) in linear HDR radiance.
         */
        fun generateProceduralEquirectHdr(
            preset: FilamentHdriPreset,
            width: Int = DEFAULT_HDR_WIDTH,
            height: Int = DEFAULT_HDR_HEIGHT
        ): FloatArray {
            val safeW = width.coerceIn(16, 1024)
            val safeH = height.coerceIn(8, 512)
            val out = FloatArray(safeW * safeH * 4)
            val twoPi = (2.0 * PI).toFloat()
            val pi = PI.toFloat()

            for (y in 0 until safeH) {
                val v = (y + 0.5f) / safeH
                val theta = v * pi // 0 = zenith, PI = nadir
                val sinTheta = sin(theta)
                val dy = cos(theta)
                for (x in 0 until safeW) {
                    val u = (x + 0.5f) / safeW
                    val phi = u * twoPi
                    val dx = sinTheta * cos(phi)
                    val dz = sinTheta * sin(phi)

                    val (r, g, b) = evaluatePresetRadiance(preset, dx, dy, dz)
                    val idx = (y * safeW + x) * 4
                    out[idx] = r.coerceIn(0f, 64f)
                    out[idx + 1] = g.coerceIn(0f, 64f)
                    out[idx + 2] = b.coerceIn(0f, 64f)
                    out[idx + 3] = 1.0f
                }
            }
            return out
        }

        private fun evaluatePresetRadiance(
            preset: FilamentHdriPreset,
            dx: Float,
            dy: Float,
            dz: Float
        ): Triple<Float, Float, Float> {
            val up = dy.coerceIn(-1f, 1f)
            return when (preset) {
                FilamentHdriPreset.STUDIO_SOFTBOX -> {
                    val horizon = exp(-abs(up) * 4.2f)
                    var r = 0.08f + 0.14f * max(0f, up) + 0.10f * horizon
                    var g = 0.09f + 0.15f * max(0f, up) + 0.11f * horizon
                    var b = 0.11f + 0.18f * max(0f, up) + 0.13f * horizon
                    // Overhead warm-white key softbox
                    val key = lobe(dx, dy, dz, 0.45f, 0.78f, 0.42f, 22f)
                    r += key * 4.2f; g += key * 4.0f; b += key * 3.7f
                    // Cool side fill panel
                    val fill = lobe(dx, dy, dz, -0.78f, 0.34f, 0.52f, 16f)
                    r += fill * 1.9f; g += fill * 2.2f; b += fill * 2.8f
                    // Crisp studio rim strip
                    val rim = lobe(dx, dy, dz, -0.15f, 0.48f, -0.86f, 28f)
                    r += rim * 3.2f; g += rim * 3.4f; b += rim * 3.8f
                    // Subtle dark studio floor bounce
                    if (up < 0f) {
                        val floorMix = (-up).coerceIn(0f, 1f)
                        r *= 1f - 0.55f * floorMix
                        g *= 1f - 0.55f * floorMix
                        b *= 1f - 0.52f * floorMix
                    }
                    Triple(r, g, b)
                }
                FilamentHdriPreset.GOLDEN_SUNSET -> {
                    val skyT = max(0f, up)
                    val horizon = exp(-abs(up) * 5.0f)
                    var r = lerp(0.85f, 0.12f, skyT.pow(0.55f)) + horizon * 0.65f
                    var g = lerp(0.42f, 0.22f, skyT.pow(0.55f)) + horizon * 0.28f
                    var b = lerp(0.24f, 0.52f, skyT.pow(0.45f)) + horizon * 0.08f
                    // Intense low golden sun disc + glow
                    val sunHalo = lobe(dx, dy, dz, -0.72f, 0.28f, 0.63f, 18f)
                    val sunCore = lobe(dx, dy, dz, -0.72f, 0.28f, 0.63f, 180f)
                    r += sunHalo * 2.2f + sunCore * 14.0f
                    g += sunHalo * 1.2f + sunCore * 8.2f
                    b += sunHalo * 0.5f + sunCore * 3.8f
                    if (up < 0f) {
                        val gnd = (-up).coerceIn(0f, 1f)
                        r = lerp(r * 0.45f, 0.12f, gnd)
                        g = lerp(g * 0.35f, 0.08f, gnd)
                        b = lerp(b * 0.30f, 0.07f, gnd)
                    }
                    Triple(r, g, b)
                }
                FilamentHdriPreset.OUTDOOR_DAYLIGHT -> {
                    val skyT = max(0f, up)
                    val horizon = exp(-abs(up) * 4.5f)
                    var r = lerp(0.52f, 0.16f, skyT.pow(0.6f)) + horizon * 0.22f
                    var g = lerp(0.72f, 0.38f, skyT.pow(0.6f)) + horizon * 0.26f
                    var b = lerp(0.95f, 0.92f, skyT.pow(0.5f)) + horizon * 0.22f
                    val sunHalo = lobe(dx, dy, dz, 0.36f, 0.82f, 0.44f, 24f)
                    val sunCore = lobe(dx, dy, dz, 0.36f, 0.82f, 0.44f, 220f)
                    r += sunHalo * 1.8f + sunCore * 16.0f
                    g += sunHalo * 1.7f + sunCore * 15.0f
                    b += sunHalo * 1.4f + sunCore * 13.0f
                    if (up < 0f) {
                        val gnd = (-up).coerceIn(0f, 1f)
                        r = lerp(0.24f, 0.15f, gnd)
                        g = lerp(0.27f, 0.18f, gnd)
                        b = lerp(0.22f, 0.14f, gnd)
                    }
                    Triple(r, g, b)
                }
                FilamentHdriPreset.NEON_NIGHT -> {
                    val horizon = exp(-abs(up) * 3.8f)
                    var r = 0.025f + 0.03f * horizon
                    var g = 0.030f + 0.04f * horizon
                    var b = 0.065f + 0.08f * horizon
                    // Cyan left neon billboard
                    val cyan = lobe(dx, dy, dz, -0.82f, 0.18f, 0.54f, 20f)
                    r += cyan * 0.25f; g += cyan * 3.8f; b += cyan * 4.8f
                    // Magenta right neon sign
                    val magenta = lobe(dx, dy, dz, 0.80f, 0.22f, -0.56f, 22f)
                    r += magenta * 4.4f; g += magenta * 0.45f; b += magenta * 3.6f
                    // Cool moonlight zenith key
                    val moon = lobe(dx, dy, dz, -0.35f, 0.78f, -0.52f, 90f)
                    r += moon * 2.2f; g += moon * 2.7f; b += moon * 4.0f
                    if (up < 0f) {
                        val floorMix = (-up).coerceIn(0f, 1f)
                        r *= 1f - 0.35f * floorMix
                        g *= 1f - 0.30f * floorMix
                        b *= 1f - 0.25f * floorMix
                    }
                    Triple(r, g, b)
                }
            }
        }

        private fun lobe(
            dx: Float, dy: Float, dz: Float,
            lx: Float, ly: Float, lz: Float,
            sharpness: Float
        ): Float {
            val invLen = 1f / sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-5f)
            val dot = (dx * lx + dy * ly + dz * lz) * invLen
            return max(0f, dot).pow(sharpness)
        }

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
        private fun abs(v: Float): Float = if (v < 0f) -v else v

        /**
         * Computes 3-band spherical harmonic irradiance coefficients (9 RGB triplets = 27 floats)
         * from an equirectangular RGBA float32 HDR image.
         */
        fun computeShIrradiance3Band(
            rgbaHdr: FloatArray,
            width: Int,
            height: Int
        ): FloatArray {
            val sh = FloatArray(27)
            var totalWeight = 0.0
            val dPhi = 2.0 * PI / width
            val dTheta = PI / height

            // Basis constants for L0, L1, L2 real spherical harmonics
            val c0 = 0.282095f
            val c1 = 0.488603f
            val c2 = 1.092548f
            val c3 = 0.315392f
            val c4 = 0.546274f

            // Lambertian cosine lobe factors (pre-convolved for irradiance)
            val a0 = PI.toFloat()
            val a1 = (2.0 * PI / 3.0).toFloat()
            val a2 = (PI / 4.0).toFloat()

            for (y in 0 until height) {
                val theta = ((y + 0.5) / height) * PI
                val sinTheta = sin(theta).toFloat()
                val dy = cos(theta).toFloat()
                val solidAngle = sinTheta * dTheta * dPhi
                if (solidAngle < 1e-8) continue

                for (x in 0 until width) {
                    val phi = ((x + 0.5) / width) * 2.0 * PI
                    val dx = (sinTheta * cos(phi)).toFloat()
                    val dz = (sinTheta * sin(phi)).toFloat()
                    val idx = (y * width + x) * 4
                    val r = rgbaHdr[idx]
                    val g = rgbaHdr[idx + 1]
                    val b = rgbaHdr[idx + 2]
                    val w = solidAngle.toFloat()
                    totalWeight += solidAngle

                    val b0 = c0 * a0 * w
                    val b1 = (-c1 * dy) * a1 * w
                    val b2 = (c1 * dz) * a1 * w
                    val b3 = (-c1 * dx) * a1 * w
                    val b4 = (c2 * dx * dy) * a2 * w
                    val b5 = (-c2 * dy * dz) * a2 * w
                    val b6 = (c3 * (3f * dz * dz - 1f)) * a2 * w
                    val b7 = (-c2 * dx * dz) * a2 * w
                    val b8 = (c4 * (dx * dx - dy * dy)) * a2 * w

                    val basis = floatArrayOf(b0, b1, b2, b3, b4, b5, b6, b7, b8)
                    for (k in 0 until 9) {
                        val bk = basis[k]
                        sh[k * 3] += r * bk
                        sh[k * 3 + 1] += g * bk
                        sh[k * 3 + 2] += b * bk
                    }
                }
            }
            // Normalize against solid angle sum (4*PI sphere)
            val norm = if (totalWeight > 1e-5) (4.0 * PI / totalWeight).toFloat() / PI.toFloat() else 1f
            for (i in sh.indices) {
                sh[i] *= norm
            }
            return sh
        }

        /**
         * Packs float32 RGBA HDR array into IEEE-754 half-float (RGBA16F) direct ByteBuffer.
         */
        fun packRgba16fBuffer(rgbaFloat: FloatArray): ByteBuffer {
            val buf = ByteBuffer.allocateDirect(rgbaFloat.size * 2).order(ByteOrder.nativeOrder())
            for (f in rgbaFloat) {
                buf.putShort(floatToHalf(f))
            }
            buf.flip()
            return buf
        }

        /**
         * Pure, unit-testable CPU studio reflection cubemap synthesizer (`6 * faceSize * faceSize * 4`
         * half-floats packed in a single direct [ByteBuffer] with per-face byte offsets).
         * Avoids GPU `IBLPrefilterContext` compute shaders on Frame 1 while giving PBR metals real
         * studio softbox/horizon reflections.
         */
        fun generateCpuCubemapRgba16fData(
            equirectData: FloatArray,
            width: Int,
            height: Int,
            faceSize: Int = 32
        ): Pair<ByteBuffer, IntArray> {
            val safeFace = faceSize.coerceIn(4, 128)
            val safeW = width.coerceAtLeast(1)
            val safeH = height.coerceAtLeast(1)
            val facePixelCount = safeFace * safeFace
            val faceByteSize = facePixelCount * 4 * 2 // RGBA16F = 8 bytes per texel
            val totalBytes = faceByteSize * 6
            val buf = ByteBuffer.allocateDirect(totalBytes).order(ByteOrder.nativeOrder())
            val faceOffsets = IntArray(6) { it * faceByteSize }
            val twoPi = (2.0 * PI).toFloat()
            val invPi = (1.0 / PI).toFloat()

            for (face in 0 until 6) {
                for (py in 0 until safeFace) {
                    val v = ((py + 0.5f) / safeFace) * 2f - 1f
                    for (px in 0 until safeFace) {
                        val u = ((px + 0.5f) / safeFace) * 2f - 1f
                        var dx: Float
                        var dy: Float
                        var dz: Float
                        when (face) {
                            0 -> { dx = 1f; dy = -v; dz = -u }  // +X
                            1 -> { dx = -1f; dy = -v; dz = u }  // -X
                            2 -> { dx = u; dy = 1f; dz = v }    // +Y
                            3 -> { dx = u; dy = -1f; dz = -v }  // -Y
                            4 -> { dx = u; dy = -v; dz = 1f }   // +Z
                            else -> { dx = -u; dy = -v; dz = -1f } // -Z
                        }
                        val invLen = 1f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
                        dx *= invLen; dy *= invLen; dz *= invLen

                        // Soft 4-tap neighborhood equirect sample for smooth studio reflections
                        var accR = 0f; var accG = 0f; var accB = 0f
                        val thetaBase = kotlin.math.acos(dy.coerceIn(-1f, 1f))
                        val phiBase = kotlin.math.atan2(dz, dx).let { if (it < 0f) it + twoPi else it }
                        val eqXCenter = (phiBase / twoPi) * safeW
                        val eqYCenter = (thetaBase * invPi) * safeH
                        val offsets = floatArrayOf(-0.5f, 0.5f)
                        for (oy in offsets) {
                            val sy = (eqYCenter + oy).toInt().coerceIn(0, safeH - 1)
                            for (ox in offsets) {
                                var sx = (eqXCenter + ox).toInt() % safeW
                                if (sx < 0) sx += safeW
                                val idx = (sy * safeW + sx) * 4
                                if (idx + 2 < equirectData.size) {
                                    accR += equirectData[idx]
                                    accG += equirectData[idx + 1]
                                    accB += equirectData[idx + 2]
                                }
                            }
                        }
                        val r = (accR * 0.25f).coerceIn(0f, 32f)
                        val g = (accG * 0.25f).coerceIn(0f, 32f)
                        val b = (accB * 0.25f).coerceIn(0f, 32f)
                        buf.putShort(floatToHalf(r))
                        buf.putShort(floatToHalf(g))
                        buf.putShort(floatToHalf(b))
                        buf.putShort(floatToHalf(1.0f))
                    }
                }
            }
            buf.position(0)
            buf.limit(totalBytes)
            return buf to faceOffsets
        }

        private fun floatToHalf(value: Float): Short {
            val bits = java.lang.Float.floatToRawIntBits(value)
            val sign = (bits ushr 16) and 0x8000
            var valBits = bits and 0x7fffffff
            if (valBits >= 0x47800000) {
                // Overflow -> max finite half or inf
                return (sign or 0x7bff).toShort()
            }
            if (valBits < 0x38800000) {
                // Flush subnormals cleanly to 0 for HDR maps
                return sign.toShort()
            }
            valBits = (valBits - 0x38000000) + 0x1000
            return (sign or (valBits ushr 13)).toShort()
        }

        /**
         * Pure sky backdrop + HDRI mapping for all 5 real `SkyEnvironmentPreset` values
         * plus guaranteed exact chroma `#00FF00` when `greenScreenEnabled == true`.
         */
        data class ResolvedSkyEnvironment(
            val hdriPreset: FilamentHdriPreset,
            val skyboxRgbaLinear: FloatArray,
            val iblIntensity: Float,
            val isGreenScreen: Boolean
        )

        fun resolveSkyBackdropAndHdri(
            skyConfig: com.example.engine.model.SkyEnvironmentConfig
        ): ResolvedSkyEnvironment {
            if (skyConfig.greenScreenEnabled) {
                return ResolvedSkyEnvironment(
                    hdriPreset = FilamentHdriPreset.STUDIO_SOFTBOX,
                    skyboxRgbaLinear = floatArrayOf(0f, 1f, 0f, 1f),
                    iblIntensity = FilamentHdriPreset.STUDIO_SOFTBOX.iblIntensity,
                    isGreenScreen = true
                )
            }
            val (mappedHdri, bgLinear) = when (skyConfig.preset) {
                com.example.engine.model.SkyEnvironmentPreset.STUDIO_DARK_GRID ->
                    FilamentHdriPreset.STUDIO_SOFTBOX to floatArrayOf(0.055f, 0.065f, 0.088f, 1.0f)
                com.example.engine.model.SkyEnvironmentPreset.VILLAGE_SUNSET ->
                    FilamentHdriPreset.GOLDEN_SUNSET to floatArrayOf(0.32f, 0.16f, 0.095f, 1.0f)
                com.example.engine.model.SkyEnvironmentPreset.BRIGHT_DAYLIGHT ->
                    FilamentHdriPreset.OUTDOOR_DAYLIGHT to floatArrayOf(0.28f, 0.48f, 0.78f, 1.0f)
                com.example.engine.model.SkyEnvironmentPreset.NIGHT_MOON ->
                    FilamentHdriPreset.NEON_NIGHT to floatArrayOf(0.014f, 0.020f, 0.050f, 1.0f)
                com.example.engine.model.SkyEnvironmentPreset.OCEAN_HORIZON ->
                    FilamentHdriPreset.OUTDOOR_DAYLIGHT to floatArrayOf(0.14f, 0.34f, 0.54f, 1.0f)
            }
            val safeIbl = if (skyConfig.iblIntensity.isFinite() && skyConfig.iblIntensity > 0f) {
                skyConfig.iblIntensity.coerceIn(4_000f, 60_000f)
            } else {
                mappedHdri.iblIntensity
            }
            return ResolvedSkyEnvironment(
                hdriPreset = mappedHdri,
                skyboxRgbaLinear = bgLinear,
                iblIntensity = safeIbl,
                isGreenScreen = false
            )
        }

        /**
         * Converts sun azimuth (`-180..180 deg`) and elevation (`4..88 deg`) into a unit
         * Filament light-travel direction vector (pointing FROM sun TOWARD the scene origin).
         */
        fun computeSunDirectionFromAngles(
            azimuthDeg: Float,
            elevationDeg: Float
        ): Triple<Float, Float, Float> {
            val az = Math.toRadians((if (azimuthDeg.isFinite()) azimuthDeg else 35f).toDouble())
            val el = Math.toRadians((if (elevationDeg.isFinite()) elevationDeg else 45f).coerceIn(4f, 88f).toDouble())
            val cosEl = kotlin.math.cos(el)
            val sunPosX = cosEl * kotlin.math.sin(az)
            val sunPosY = kotlin.math.sin(el)
            val sunPosZ = cosEl * kotlin.math.cos(az)
            val dx = (-sunPosX).toFloat()
            val dy = (-sunPosY).toFloat()
            val dz = (-sunPosZ).toFloat()
            val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
            return Triple(dx / len, dy / len, dz / len)
        }
    }

    private var activePreset: FilamentHdriPreset? = null
    private var activeEnvKey: Int = 0
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private var reflectionsTex: Texture? = null
    private var skyboxTex: Texture? = null
    private var lastCustomHdrPath: String? = null

    fun ensureEnvironment(
        engine: Engine,
        scene: Scene,
        preset: FilamentHdriPreset,
        customHdrPath: String? = null,
        enableGpuCubemapPrefilter: Boolean = false,
        skyConfig: com.example.engine.model.SkyEnvironmentConfig? = null
    ) {
        val resolvedSky = skyConfig?.let { resolveSkyBackdropAndHdri(it) }
        val effectivePreset = resolvedSky?.hdriPreset ?: preset
        val effectiveIblIntensity = resolvedSky?.iblIntensity ?: effectivePreset.iblIntensity
        val effectiveBg = resolvedSky?.skyboxRgbaLinear ?: when (effectivePreset) {
            FilamentHdriPreset.STUDIO_SOFTBOX -> floatArrayOf(0.06f, 0.07f, 0.09f, 1.0f)
            FilamentHdriPreset.GOLDEN_SUNSET -> floatArrayOf(0.28f, 0.16f, 0.11f, 1.0f)
            FilamentHdriPreset.OUTDOOR_DAYLIGHT -> floatArrayOf(0.32f, 0.46f, 0.65f, 1.0f)
            FilamentHdriPreset.NEON_NIGHT -> floatArrayOf(0.02f, 0.025f, 0.055f, 1.0f)
        }
        val cleanCustom = if (resolvedSky?.isGreenScreen == true) {
            null
        } else {
            customHdrPath?.takeIf { it.isNotBlank() && File(it).exists() }
        }
        val envKey = java.util.Objects.hash(
            effectivePreset.ordinal,
            cleanCustom ?: "",
            resolvedSky?.isGreenScreen ?: false,
            skyConfig?.preset?.ordinal ?: -1,
            (effectiveIblIntensity / 250f).toInt(),
            (effectiveBg[0] * 100f).toInt(),
            (effectiveBg[1] * 100f).toInt(),
            (effectiveBg[2] * 100f).toInt()
        )
        if (activeEnvKey == envKey && activePreset == effectivePreset && lastCustomHdrPath == cleanCustom && indirectLight != null) {
            return
        }
        destroy(engine)
        activePreset = effectivePreset
        activeEnvKey = envKey
        lastCustomHdrPath = cleanCustom

        val equirectData = generateProceduralEquirectHdr(effectivePreset, DEFAULT_HDR_WIDTH, DEFAULT_HDR_HEIGHT)
        val shIrradiance = computeShIrradiance3Band(equirectData, DEFAULT_HDR_WIDTH, DEFAULT_HDR_HEIGHT)

        if (enableGpuCubemapPrefilter || cleanCustom != null) {
            var equirectTex: Texture? = null
            var prefilterCtx: IBLPrefilterContext? = null
            var equirectToCube: IBLPrefilterContext.EquirectangularToCubemap? = null
            var specFilter: IBLPrefilterContext.SpecularFilter? = null

            try {
                // Try custom user .hdr file first via Filament HDRLoader
                if (cleanCustom != null) {
                    val bytes = File(cleanCustom).readBytes()
                    if (bytes.isNotEmpty()) {
                        val hdrBuf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
                        hdrBuf.put(bytes).flip()
                        equirectTex = HDRLoader.createTexture(engine, hdrBuf, HDRLoader.Options())
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Custom HDR load failed, falling back to procedural preset: ${t.message}")
                equirectTex = null
            }

            if (equirectTex == null) {
                try {
                    val rgba16f = packRgba16fBuffer(equirectData)
                    equirectTex = Texture.Builder()
                        .width(DEFAULT_HDR_WIDTH)
                        .height(DEFAULT_HDR_HEIGHT)
                        .levels(1)
                        .format(Texture.InternalFormat.RGBA16F)
                        .sampler(Texture.Sampler.SAMPLER_2D)
                        .usage(Texture.Usage.DEFAULT or Texture.Usage.SAMPLEABLE)
                        .build(engine)
                    uploadRgba16fPixelBuffer(equirectTex, engine, rgba16f)
                } catch (t: Throwable) {
                    Log.w(TAG, "Procedural equirect texture upload failed: ${t.message}")
                }
            }

            try {
                if (equirectTex != null) {
                    prefilterCtx = IBLPrefilterContext(engine)
                    equirectToCube = IBLPrefilterContext.EquirectangularToCubemap(prefilterCtx)
                    specFilter = IBLPrefilterContext.SpecularFilter(prefilterCtx)

                    val envCubemap = equirectToCube.run(equirectTex)
                    val prefilteredSpec = specFilter.run(envCubemap)
                    skyboxTex = envCubemap
                    reflectionsTex = prefilteredSpec

                    indirectLight = IndirectLight.Builder()
                        .reflections(prefilteredSpec)
                        .irradiance(3, shIrradiance)
                        .intensity(effectiveIblIntensity)
                        .build(engine)

                    skybox = if (resolvedSky?.isGreenScreen == true) {
                        Skybox.Builder().color(effectiveBg).build(engine)
                    } else {
                        Skybox.Builder()
                            .environment(envCubemap)
                            .showSun(true)
                            .build(engine)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "GPU IBL prefilter failed; using 3-band SH IndirectLight fallback: ${t.message}")
            } finally {
                try { engine.flushAndWait() } catch (_: Throwable) {}
                try { specFilter?.destroy() } catch (_: Throwable) {}
                try { equirectToCube?.destroy() } catch (_: Throwable) {}
                try { prefilterCtx?.destroy() } catch (_: Throwable) {}
                if (equirectTex != null) {
                    try { engine.destroyTexture(equirectTex) } catch (_: Throwable) {}
                }
            }
        }

        // Crash-free CPU studio reflection cubemap + 3-band SH IndirectLight (zero Frame-1 GPU prefilter)
        if (indirectLight == null) {
            val cpuCubemap = buildCpuStudioReflectionCubemap(
                engine = engine,
                equirectData = equirectData,
                width = DEFAULT_HDR_WIDTH,
                height = DEFAULT_HDR_HEIGHT,
                faceSize = 32
            )
            if (cpuCubemap != null) {
                try {
                    indirectLight = IndirectLight.Builder()
                        .reflections(cpuCubemap)
                        .irradiance(3, shIrradiance)
                        .intensity(effectiveIblIntensity)
                        .build(engine)
                    reflectionsTex = cpuCubemap
                } catch (t: Throwable) {
                    Log.w(TAG, "CPU reflection cubemap IndirectLight failed, falling back to SH-only: ${t.message}")
                    try { engine.destroyTexture(cpuCubemap) } catch (_: Throwable) {}
                }
            }
        }
        if (indirectLight == null) {
            try {
                indirectLight = IndirectLight.Builder()
                    .irradiance(3, shIrradiance)
                    .intensity(effectiveIblIntensity)
                    .build(engine)
            } catch (t: Throwable) {
                Log.w(TAG, "SH IndirectLight fallback failed: ${t.message}")
            }
        }
        if (skybox == null) {
            try {
                skybox = Skybox.Builder().color(effectiveBg).build(engine)
            } catch (t: Throwable) {
                Log.w(TAG, "Solid Skybox fallback failed: ${t.message}")
            }
        }

        scene.indirectLight = indirectLight
        scene.skybox = skybox
    }

    fun destroy(engine: Engine) {
        indirectLight?.let {
            try { engine.destroyIndirectLight(it) } catch (_: Throwable) {}
            indirectLight = null
        }
        skybox?.let {
            try { engine.destroySkybox(it) } catch (_: Throwable) {}
            skybox = null
        }
        reflectionsTex?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            reflectionsTex = null
        }
        skyboxTex?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            skyboxTex = null
        }
        activePreset = null
        activeEnvKey = 0
        lastCustomHdrPath = null
    }

    @Suppress("DEPRECATION")
    fun buildCpuStudioReflectionCubemap(
        engine: Engine,
        equirectData: FloatArray,
        width: Int,
        height: Int,
        faceSize: Int = 32
    ): Texture? {
        var cubemap: Texture? = null
        return try {
            val safeFace = faceSize.coerceIn(4, 128)
            val faceByteSize = safeFace * safeFace * 4 * 2
            val (buf, faceOffsets) = generateCpuCubemapRgba16fData(equirectData, width, height, safeFace)
            cubemap = Texture.Builder()
                .width(safeFace)
                .height(safeFace)
                .levels(1)
                .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
                .format(Texture.InternalFormat.RGBA16F)
                .usage(Texture.Usage.DEFAULT or Texture.Usage.SAMPLEABLE)
                .build(engine)
            for (face in 0 until 6) {
                val start = faceOffsets[face]
                val faceBuf = ByteBuffer.allocateDirect(faceByteSize).order(ByteOrder.nativeOrder())
                val src = buf.duplicate().order(ByteOrder.nativeOrder())
                src.position(start)
                src.limit(start + faceByteSize)
                faceBuf.put(src)
                faceBuf.position(0)
                faceBuf.limit(faceByteSize)
                val descriptor = Texture.PixelBufferDescriptor(faceBuf, Texture.Format.RGBA, Texture.Type.HALF)
                cubemap.setImage(engine, 0, 0, 0, face, safeFace, safeFace, 1, descriptor)
            }
            cubemap
        } catch (t: Throwable) {
            Log.w(TAG, "CPU studio cubemap upload skipped: ${t.message}")
            cubemap?.let { try { engine.destroyTexture(it) } catch (_: Throwable) {} }
            null
        }
    }

    // Filament 1.82 Texture.setImage requires Texture.PixelBufferDescriptor even though the
    // nested class carries a @Deprecated marker during Filament's package migration.
    @Suppress("DEPRECATION")
    private fun uploadRgba16fPixelBuffer(texture: Texture, engine: Engine, buffer: java.nio.ByteBuffer) {
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.HALF)
        )
    }
}
