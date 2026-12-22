package com.example.engine.gl

import com.example.engine.model.BackdropPreset
import com.example.engine.model.MeshData
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

data class EvaluatedSkyLighting(
    val preset: SkyEnvironmentPreset,
    val sunDirection: Vec3,          // Direction light rays travel (pointing downward from sun)
    val sunColorLinear: FloatArray,  // RGB linear
    val sunIntensityLux: Float,
    val iblIntensity: Float,
    val shIrradianceBands3: FloatArray, // 27 floats (9 RGB 3rd-order Spherical Harmonics)
    val skyClearColorLinear: FloatArray, // RGBA
    val fogEnabled: Boolean,
    val fogDistance: Float,
    val fogOpacity: Float,
    val fogColorLinear: FloatArray,
    val bloomStrength: Float,
    val exposure: Float,
    val showHorizonHills: Boolean,
    val showStudioGrid: Boolean,
    val skyPanoramaPath: String? = null,
    val skyPanoramaRotationDeg: Float = 0f,
    val skyPanoramaExposure: Float = 1.0f,
    val heightFogDensity: Float = 0f,
    val heightFogHeight: Float = 4.0f,
    val heightFogColorLinear: FloatArray = floatArrayOf(0.48f, 0.58f, 0.72f),
    val cloudDensity: Float = 0.35f,
    val bloomIntensity: Float = 0f
)

/**
 * Offline procedural Sky, Sun, IBL, Horizon Fog, and Silhouetted Hills generator
 * wired into OpenGL ES 3.0 Sky Dome, Directional Sun Light, Rim Lighting, and Atmospheric Fog.
 */
object SkyEnvironmentManager {

    /**
     * Resolves the effective [SkyEnvironmentConfig] for a scene so existing templates and saved
     * projects that set [BackdropPreset] (such as Forest Meadow or Village Sunset) automatically
     * receive matching bright sky/sun lighting whenever the user has not explicitly overridden
     * [skyConfig] away from the default studio preset.
     */
    fun resolveEffectiveSkyConfig(
        skyConfig: SkyEnvironmentConfig,
        backdrop: BackdropPreset
    ): SkyEnvironmentConfig {
        val defaultStudio = SkyEnvironmentConfig()
        val isUntouchedStudioDefault = skyConfig.preset == SkyEnvironmentPreset.STUDIO_DARK_GRID &&
            !skyConfig.greenScreenEnabled &&
            skyConfig.sunElevationDeg == defaultStudio.sunElevationDeg &&
            skyConfig.sunAzimuthDeg == defaultStudio.sunAzimuthDeg &&
            skyConfig.sunIntensity == defaultStudio.sunIntensity &&
            skyConfig.iblIntensity == defaultStudio.iblIntensity &&
            skyConfig.skyPanoramaPath == null &&
            skyConfig.heightFogDensity == 0f &&
            skyConfig.bloomIntensity == 0f &&
            skyConfig.cloudDensity == defaultStudio.cloudDensity &&
            !skyConfig.proceduralHdri.enabled
        if (!isUntouchedStudioDefault || backdrop == BackdropPreset.STUDIO_DARK) {
            return skyConfig
        }
        val mappedPreset = when (backdrop) {
            BackdropPreset.FOREST_MEADOW -> SkyEnvironmentPreset.BRIGHT_DAYLIGHT
            BackdropPreset.VILLAGE_SUNSET,
            BackdropPreset.DESERT_DUNES,
            BackdropPreset.ROYAL_COURTYARD -> SkyEnvironmentPreset.VILLAGE_SUNSET
            BackdropPreset.TWILIGHT_CITY -> SkyEnvironmentPreset.OCEAN_HORIZON
            BackdropPreset.SPACE_ARENA,
            BackdropPreset.CYBER_NEON -> SkyEnvironmentPreset.NIGHT_MOON
            BackdropPreset.STUDIO_DARK -> SkyEnvironmentPreset.STUDIO_DARK_GRID
        }
        return presetConfig(mappedPreset)
    }

    fun evaluateLighting(config: SkyEnvironmentConfig): EvaluatedSkyLighting {
        val preset = config.preset
        val elevRad = Math.toRadians(config.sunElevationDeg.coerceIn(4f, 88f).toDouble()).toFloat()
        val azimRad = Math.toRadians(config.sunAzimuthDeg.toDouble()).toFloat()

        // Vector FROM origin TO sun, then negate to get incoming directional ray vector
        val toSun = Vec3(
            cos(elevRad) * sin(azimRad),
            sin(elevRad),
            cos(elevRad) * cos(azimRad)
        ).normalized()
        val sunRayDir = Vec3(-toSun.x, -toSun.y, -toSun.z)

        val zenithLin = hexToLinearRgb(preset.backdrop.zenithHex)
        val horizonLin = hexToLinearRgb(preset.backdrop.horizonHex)
        val groundLin = hexToLinearRgb(preset.backdrop.groundHex)
        val sunLin = hexToLinearRgb(preset.backdrop.sunColorHex)
        val fogLin = hexToLinearRgb(preset.fogColorHex)

        // Blender-style IBL Chroma Neutralizer: preserve the vivid sunset sky dome gradient
        // (skyClearColorLinear) while white-balancing diffuse SH irradiance so white, grey,
        // and green albedos never get crushed into orange-red shadows.
        val isNightPreset = preset == SkyEnvironmentPreset.NIGHT_MOON
        val isVillageSunset = preset == SkyEnvironmentPreset.VILLAGE_SUNSET
        val chromaKeep = if (isVillageSunset) 0.35f else 0.55f
        val neutralMix = 1f - chromaKeep
        val zenithIbl = if (!isNightPreset) {
            val luma = 0.2126f * zenithLin[0] + 0.7152f * zenithLin[1] + 0.0722f * zenithLin[2]
            floatArrayOf(
                zenithLin[0] * 0.50f + luma * 0.50f,
                zenithLin[1] * 0.50f + luma * 0.50f,
                zenithLin[2] * 0.50f + luma * 0.50f
            )
        } else {
            zenithLin
        }
        val horizonIbl = if (!isNightPreset) {
            val luma = 0.2126f * horizonLin[0] + 0.7152f * horizonLin[1] + 0.0722f * horizonLin[2]
            floatArrayOf(
                horizonLin[0] * chromaKeep + luma * neutralMix,
                horizonLin[1] * chromaKeep + luma * neutralMix,
                horizonLin[2] * chromaKeep + luma * neutralMix
            )
        } else {
            horizonLin
        }
        val groundIbl = if (!isNightPreset) {
            val luma = 0.2126f * groundLin[0] + 0.7152f * groundLin[1] + 0.0722f * groundLin[2]
            floatArrayOf(
                groundLin[0] * chromaKeep + luma * neutralMix,
                groundLin[1] * chromaKeep + luma * neutralMix,
                groundLin[2] * chromaKeep + luma * neutralMix
            )
        } else {
            groundLin
        }
        val balancedSunLin = if (preset == SkyEnvironmentPreset.VILLAGE_SUNSET) {
            floatArrayOf(sunLin[0], sunLin[1], maxOf(sunLin[2], sunLin[0] * 0.42f))
        } else {
            sunLin
        }

        // Ensure healthy ambient SH band-0 floor so shadowed sides of characters & environments
        // stay richly readable under ACES tone mapping instead of crushing to pitch black.
        val ambientFloor = when (preset) {
            SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 0.62f
            SkyEnvironmentPreset.OCEAN_HORIZON -> 0.58f
            SkyEnvironmentPreset.VILLAGE_SUNSET -> 0.56f
            SkyEnvironmentPreset.STUDIO_DARK_GRID -> 0.58f
            SkyEnvironmentPreset.NIGHT_MOON -> 0.06f
        }

        // Procedural 3-band Spherical Harmonics (27 floats = 9 RGB coefficients)
        val sh = FloatArray(27)
        for (c in 0 until 3) {
            val rawAvg = zenithIbl[c] * 0.35f + horizonIbl[c] * 0.45f + groundIbl[c] * 0.20f
            val l00 = (rawAvg * 0.65f + ambientFloor).coerceIn(ambientFloor, 1.35f)
            val l1m1 = ((zenithIbl[c] - groundIbl[c]) * 0.35f).coerceIn(-0.35f, 0.35f) // Y-up gradient
            val l10 = balancedSunLin[c] * toSun.z * 0.22f    // Z directional fill
            val l11 = balancedSunLin[c] * toSun.x * 0.22f    // X directional fill
            val l20 = ((horizonIbl[c] - zenithIbl[c]) * 0.14f).coerceIn(-0.20f, 0.20f)

            sh[0 * 3 + c] = l00
            sh[1 * 3 + c] = l1m1
            sh[2 * 3 + c] = l10
            sh[3 * 3 + c] = l11
            sh[4 * 3 + c] = 0f
            sh[5 * 3 + c] = 0f
            sh[6 * 3 + c] = l20
            sh[7 * 3 + c] = 0f
            sh[8 * 3 + c] = 0f
        }

        val clearRgba = when (preset) {
            SkyEnvironmentPreset.STUDIO_DARK_GRID -> floatArrayOf(0.078f, 0.078f, 0.082f, 1.0f)
            SkyEnvironmentPreset.NIGHT_MOON -> floatArrayOf(0.032f, 0.062f, 0.155f, 1.0f)
            else -> floatArrayOf(
                (horizonLin[0] * 0.62f + zenithLin[0] * 0.38f).coerceAtLeast(0.04f),
                (horizonLin[1] * 0.62f + zenithLin[1] * 0.38f).coerceAtLeast(0.05f),
                (horizonLin[2] * 0.62f + zenithLin[2] * 0.38f).coerceAtLeast(0.08f),
                1.0f
            )
        }

        val effectiveClearRgba = if (config.greenScreenEnabled) {
            floatArrayOf(0.0f, 1.0f, 0.0f, 1.0f)
        } else {
            clearRgba
        }
        val effectiveFogEnabled = !config.greenScreenEnabled && config.fogEnabled && config.fogOpacity > 0.01f
        val effectiveHeightFogDensity = if (config.greenScreenEnabled) 0f else config.heightFogDensity.coerceIn(0f, 1f)
        val effectiveBloomIntensity = if (config.greenScreenEnabled) 0f else config.bloomIntensity.coerceIn(0f, 1f)
        val effectiveBloomStrength = if (config.greenScreenEnabled) 0f else config.bloomStrength.coerceIn(0f, 0.45f)
        val effectivePanoramaPath = if (config.greenScreenEnabled) null else config.skyPanoramaPath?.takeIf { it.isNotBlank() }
        val heightFogLin = hexToLinearRgb(config.heightFogColor)

        return EvaluatedSkyLighting(
            preset = preset,
            sunDirection = sunRayDir,
            sunColorLinear = balancedSunLin,
            sunIntensityLux = config.sunIntensity.coerceIn(15_000f, 180_000f),
            iblIntensity = config.iblIntensity.coerceIn(8_000f, 80_000f),
            shIrradianceBands3 = sh,
            skyClearColorLinear = effectiveClearRgba,
            fogEnabled = effectiveFogEnabled,
            fogDistance = config.fogDistance.coerceIn(16f, 120f),
            fogOpacity = if (config.greenScreenEnabled) 0f else config.fogOpacity.coerceIn(0f, 0.65f),
            fogColorLinear = fogLin,
            bloomStrength = effectiveBloomStrength,
            exposure = config.exposure.coerceIn(0.4f, 2.5f),
            showHorizonHills = !config.greenScreenEnabled && preset.showHorizonHills,
            showStudioGrid = !config.greenScreenEnabled && preset.showStudioGrid,
            skyPanoramaPath = effectivePanoramaPath,
            skyPanoramaRotationDeg = config.skyPanoramaRotationDeg,
            skyPanoramaExposure = config.skyPanoramaExposure.coerceIn(0.1f, 4.0f),
            heightFogDensity = effectiveHeightFogDensity,
            heightFogHeight = config.heightFogHeight.coerceIn(0.5f, 30f),
            heightFogColorLinear = heightFogLin,
            cloudDensity = if (config.greenScreenEnabled) 0f else config.cloudDensity.coerceIn(0f, 1f),
            bloomIntensity = effectiveBloomIntensity
        )
    }

    /**
     * Generates a lightweight 360-degree distant silhouetted hills ring mesh (offline procedural)
     * for outdoor presets like Village Sunset, Bright Daylight, and Night Moon.
     */
    fun buildHorizonHillsMesh(
        radius: Float = 42f,
        segments: Int = 72,
        baseHeight: Float = -0.2f,
        maxPeakHeight: Float = 8.5f,
        colorHex: Long = 0xFF28192E
    ): MeshData {
        val seg = segments.coerceAtLeast(16)
        val vertCount = (seg + 1) * 2
        val verts = FloatArray(vertCount * 3)
        val norms = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val cols = FloatArray(vertCount * 3)
        val indices = IntArray(seg * 6)

        val r = ((colorHex shr 16) and 0xFF) / 255f
        val g = ((colorHex shr 8) and 0xFF) / 255f
        val b = (colorHex and 0xFF) / 255f

        for (i in 0..seg) {
            val u = i.toFloat() / seg.toFloat()
            val angle = u * (2.0 * PI)
            val cx = (cos(angle) * radius).toFloat()
            val cz = (sin(angle) * radius).toFloat()

            // Layered harmonic mountain ridge profile
            val h1 = (sin(angle * 3.0 + 0.4) * 0.5 + 0.5).toFloat()
            val h2 = (sin(angle * 7.0 - 1.1) * 0.5 + 0.5).toFloat() * 0.45f
            val h3 = (cos(angle * 13.0 + 2.2) * 0.5 + 0.5).toFloat() * 0.22f
            val peakY = baseHeight + (0.28f + h1 * 0.52f + h2 * 0.30f + h3 * 0.18f) * maxPeakHeight

            val inNx = -cos(angle).toFloat()
            val inNz = -sin(angle).toFloat()

            // Bottom ring vertex
            val bIdx = i * 2
            verts[bIdx * 3] = cx; verts[bIdx * 3 + 1] = baseHeight; verts[bIdx * 3 + 2] = cz
            norms[bIdx * 3] = inNx; norms[bIdx * 3 + 1] = 0.15f; norms[bIdx * 3 + 2] = inNz
            uvs[bIdx * 2] = u; uvs[bIdx * 2 + 1] = 0f
            cols[bIdx * 3] = r * 0.72f; cols[bIdx * 3 + 1] = g * 0.72f; cols[bIdx * 3 + 2] = b * 0.72f

            // Ridge peak vertex
            val tIdx = bIdx + 1
            verts[tIdx * 3] = cx; verts[tIdx * 3 + 1] = peakY; verts[tIdx * 3 + 2] = cz
            norms[tIdx * 3] = inNx; norms[tIdx * 3 + 1] = 0.28f; norms[tIdx * 3 + 2] = inNz
            uvs[tIdx * 2] = u; uvs[tIdx * 2 + 1] = 1f
            cols[tIdx * 3] = r; cols[tIdx * 3 + 1] = g; cols[tIdx * 3 + 2] = b
        }

        var ptr = 0
        for (i in 0 until seg) {
            val b0 = i * 2
            val t0 = b0 + 1
            val b1 = (i + 1) * 2
            val t1 = b1 + 1
            indices[ptr++] = b0; indices[ptr++] = t0; indices[ptr++] = t1
            indices[ptr++] = b0; indices[ptr++] = t1; indices[ptr++] = b1
        }

        return MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            colors = cols,
            useVertexColors = true
        )
    }

    fun presetConfig(preset: SkyEnvironmentPreset): SkyEnvironmentConfig = SkyEnvironmentConfig(
        preset = preset,
        sunElevationDeg = preset.sunElevationDeg,
        sunAzimuthDeg = preset.sunAzimuthDeg,
        sunIntensity = preset.sunIntensity,
        iblIntensity = preset.iblIntensity,
        fogEnabled = preset != SkyEnvironmentPreset.STUDIO_DARK_GRID,
        fogDistance = preset.fogDistance,
        fogOpacity = preset.fogOpacity,
        bloomStrength = 0.0f,
        exposure = when (preset) {
            SkyEnvironmentPreset.NIGHT_MOON -> 0.95f
            SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 1.05f
            else -> 1.0f
        }
    )

    /**
     * Maps a 24-hour clock value (0.0..24.0) continuously to SkyEnvironmentPreset, sun elevation,
     * sun intensity, IBL ambient, and horizon atmosphere so scrubbing Time transitions smoothly
     * from Night -> Dawn -> Daylight -> Golden Sunset -> Night.
     */
    fun applyTimeOfDay(config: SkyEnvironmentConfig, hour24: Float): SkyEnvironmentConfig {
        val h = ((hour24 % 24f) + 24f) % 24f
        // Sun arcs above horizon between 06:00 and 19:00, peaking at 12:30
        val sunArc = kotlin.math.sin(((h - 6.0) / 13.0) * PI).toFloat()
        val isNight = h < 5.5f || h > 19.5f
        val isGolden = (h in 5.5f..8.2f) || (h in 16.5f..19.5f)
        val targetPreset = when {
            isNight -> SkyEnvironmentPreset.NIGHT_MOON
            isGolden -> SkyEnvironmentPreset.VILLAGE_SUNSET
            else -> SkyEnvironmentPreset.BRIGHT_DAYLIGHT
        }
        val elevation = if (isNight) {
            18f + 16f * kotlin.math.abs(kotlin.math.cos((h / 24.0) * PI).toFloat())
        } else {
            (8f + sunArc.coerceIn(0f, 1f) * 68f).coerceIn(6f, 78f)
        }
        val sunIntensity = when {
            isNight -> 42_000f
            isGolden -> 92_000f
            else -> 112_000f
        }
        val iblIntensity = when {
            isNight -> 16_000f
            isGolden -> 28_000f
            else -> 36_000f
        }
        return config.copy(
            preset = targetPreset,
            sunElevationDeg = elevation,
            sunIntensity = sunIntensity,
            iblIntensity = iblIntensity,
            fogEnabled = true,
            fogDistance = targetPreset.fogDistance,
            fogOpacity = targetPreset.fogOpacity
        )
    }

    fun estimateTimeOfDayHour(config: SkyEnvironmentConfig): Float = when (config.preset) {
        SkyEnvironmentPreset.NIGHT_MOON -> 2.5f
        SkyEnvironmentPreset.VILLAGE_SUNSET -> 17.5f
        SkyEnvironmentPreset.OCEAN_HORIZON -> 15.0f
        SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> (9f + (config.sunElevationDeg / 78f) * 4f).coerceIn(8f, 15f)
        SkyEnvironmentPreset.STUDIO_DARK_GRID -> 13.0f
    }

    fun hexToLinearRgb(hex: Long): FloatArray {
        val sr = (((hex shr 16) and 0xFF) / 255f).coerceIn(0f, 1f)
        val sg = (((hex shr 8) and 0xFF) / 255f).coerceIn(0f, 1f)
        val sb = ((hex and 0xFF) / 255f).coerceIn(0f, 1f)
        return floatArrayOf(
            sr.toDouble().pow(2.2).toFloat(),
            sg.toDouble().pow(2.2).toFloat(),
            sb.toDouble().pow(2.2).toFloat()
        )
    }
}
