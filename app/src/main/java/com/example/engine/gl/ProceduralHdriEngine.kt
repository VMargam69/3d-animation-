package com.example.engine.gl

import com.example.engine.model.BackdropPreset
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.ToneMapMode
import com.example.engine.model.Vec3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Evaluated physical HDRI environment radiance & IBL parameters for GLSL ES 3.00 shaders.
 * Strictly clean-room Preetham-inspired Rayleigh + Mie + Ozone atmospheric math.
 */
data class EvaluatedProceduralHdri(
    val enabled: Boolean,
    val preset: ProceduralHdriPreset,
    val sunElevationDeg: Float,
    val turbidity: Float,
    val ozone: Float,
    val exposure: Float,
    val toneMapMode: ToneMapMode,
    val toSunDir: Vec3,
    val zenithLinear: FloatArray,
    val horizonLinear: FloatArray,
    val groundLinear: FloatArray,
    val sunColorLinear: FloatArray
)

object ProceduralHdriEngine {

    /**
     * Evaluates physical sky radiance & IBL hemisphere colors from [SkyEnvironmentConfig].
     * Guarantees strict #00FF00 Green Screen bypass (HDRI disabled, Neutral tone map, exposure 1.0).
     */
    fun evaluate(skyConfig: SkyEnvironmentConfig): EvaluatedProceduralHdri {
        val eff = skyConfig.effectiveProceduralHdri()
        val elevDeg = if (eff.enabled) eff.sunElevationDeg else skyConfig.sunElevationDeg.coerceIn(2f, 88f)
        val elevRad = Math.toRadians(elevDeg.toDouble()).toFloat()
        val azimRad = Math.toRadians(skyConfig.sunAzimuthDeg.toDouble()).toFloat()
        val toSun = Vec3(
            cos(elevRad) * sin(azimRad),
            sin(elevRad),
            cos(elevRad) * cos(azimRad)
        ).normalized()

        if (!eff.enabled) {
            val z = SkyEnvironmentManager.hexToLinearRgb(skyConfig.preset.backdrop.zenithHex)
            val h = SkyEnvironmentManager.hexToLinearRgb(skyConfig.preset.backdrop.horizonHex)
            val g = SkyEnvironmentManager.hexToLinearRgb(skyConfig.preset.backdrop.groundHex)
            val s = SkyEnvironmentManager.hexToLinearRgb(skyConfig.preset.backdrop.sunColorHex)
            return EvaluatedProceduralHdri(
                enabled = false,
                preset = eff.preset,
                sunElevationDeg = elevDeg,
                turbidity = eff.turbidity,
                ozone = eff.ozone,
                exposure = if (skyConfig.greenScreenEnabled) 1.0f else skyConfig.exposure.coerceIn(0.25f, 3.0f),
                toneMapMode = skyConfig.effectiveToneMapMode(),
                toSunDir = toSun,
                zenithLinear = z,
                horizonLinear = h,
                groundLinear = g,
                sunColorLinear = s
            )
        }

        val t = eff.turbidity.coerceIn(1f, 10f)
        val o = eff.ozone.coerceIn(0f, 3f)
        val sunHeight = sin(elevRad).coerceIn(0.02f, 1.0f)
        val airMass = (1.0f / (sunHeight + 0.15f * (elevDeg + 3.885f).toDouble().pow(-1.253).toFloat())).coerceIn(1.0f, 14.0f)

        // Rayleigh + Mie + Ozone transmittance for realistic physical solar tint
        val rayR = exp(-0.0087f * airMass * (1f + 0.12f * t))
        val rayG = exp(-0.0290f * airMass * (1f + 0.15f * t))
        val rayB = exp(-0.0850f * airMass * (1f + 0.18f * t))
        val ozoneShift = exp(-0.045f * o * airMass)

        val sunLin = floatArrayOf(
            (rayR * 1.15f).coerceIn(0.18f, 1.45f),
            (rayG * ozoneShift * 1.02f).coerceIn(0.12f, 1.25f),
            (rayB * 0.96f).coerceIn(0.06f, 1.15f)
        )

        val (zenithLin, horizonLin, groundLin) = when (eff.preset) {
            ProceduralHdriPreset.STUDIO_SOFTBOX -> Triple(
                floatArrayOf(0.26f, 0.27f, 0.30f),
                floatArrayOf(0.20f, 0.21f, 0.24f),
                floatArrayOf(0.09f, 0.09f, 0.10f)
            )
            ProceduralHdriPreset.GOLDEN_HOUR -> {
                val haze = ((t - 1f) / 9f).coerceIn(0f, 1f)
                Triple(
                    floatArrayOf(0.16f + haze * 0.12f, 0.24f + haze * 0.10f, 0.56f - haze * 0.16f),
                    floatArrayOf(0.95f, 0.44f + sunHeight * 0.25f, 0.16f + haze * 0.08f),
                    floatArrayOf(0.14f, 0.09f, 0.06f)
                )
            }
            ProceduralHdriPreset.BLUE_HOUR -> Triple(
                floatArrayOf(0.035f, 0.085f + 0.02f * o, 0.28f + 0.09f * o),
                floatArrayOf(0.14f, 0.22f + 0.04f * o, 0.48f + 0.06f * o),
                floatArrayOf(0.03f, 0.045f, 0.09f)
            )
            ProceduralHdriPreset.MIDDAY_CLEAR -> {
                val haze = ((t - 1f) / 9f).coerceIn(0f, 1f)
                Triple(
                    floatArrayOf(0.12f + haze * 0.20f, 0.34f + haze * 0.18f, 0.86f - haze * 0.14f),
                    floatArrayOf(0.54f + haze * 0.16f, 0.72f + haze * 0.10f, 0.96f),
                    floatArrayOf(0.16f, 0.15f, 0.12f)
                )
            }
            ProceduralHdriPreset.OVERCAST_DIFFUSE -> Triple(
                floatArrayOf(0.46f, 0.49f, 0.54f),
                floatArrayOf(0.56f, 0.58f, 0.62f),
                floatArrayOf(0.15f, 0.15f, 0.16f)
            )
            ProceduralHdriPreset.CYBER_NEON_NIGHT -> Triple(
                floatArrayOf(0.04f, 0.03f, 0.14f + 0.03f * o),
                floatArrayOf(0.18f, 0.08f, 0.34f),
                floatArrayOf(0.04f, 0.05f, 0.09f)
            )
        }

        return EvaluatedProceduralHdri(
            enabled = true,
            preset = eff.preset,
            sunElevationDeg = elevDeg,
            turbidity = t,
            ozone = o,
            exposure = eff.exposure,
            toneMapMode = eff.tonemap,
            toSunDir = toSun,
            zenithLinear = zenithLin,
            horizonLinear = horizonLin,
            groundLinear = groundLin,
            sunColorLinear = sunLin
        )
    }

    /**
     * 1-Click Studio Lookdev Setup (`dpy.apply_studio_lookdev` and World 3D tab button):
     * Harmonizes Procedural HDRI, Sun elevation/azimuth, IBL intensity, bloom, and filmic tone mapping.
     */
    fun applyStudioLookdev(
        scene: SceneDocument,
        preset: ProceduralHdriPreset
    ): SceneDocument {
        val hdriCfg = ProceduralHdriConfig.fromPreset(preset)
        val mappedSkyPreset = when (preset) {
            ProceduralHdriPreset.STUDIO_SOFTBOX -> SkyEnvironmentPreset.STUDIO_DARK_GRID
            ProceduralHdriPreset.GOLDEN_HOUR -> SkyEnvironmentPreset.VILLAGE_SUNSET
            ProceduralHdriPreset.BLUE_HOUR -> SkyEnvironmentPreset.OCEAN_HORIZON
            ProceduralHdriPreset.MIDDAY_CLEAR -> SkyEnvironmentPreset.BRIGHT_DAYLIGHT
            ProceduralHdriPreset.OVERCAST_DIFFUSE -> SkyEnvironmentPreset.BRIGHT_DAYLIGHT
            ProceduralHdriPreset.CYBER_NEON_NIGHT -> SkyEnvironmentPreset.NIGHT_MOON
        }
        val mappedBackdrop = when (preset) {
            ProceduralHdriPreset.STUDIO_SOFTBOX -> BackdropPreset.STUDIO_DARK
            ProceduralHdriPreset.GOLDEN_HOUR -> BackdropPreset.VILLAGE_SUNSET
            ProceduralHdriPreset.BLUE_HOUR -> BackdropPreset.TWILIGHT_CITY
            ProceduralHdriPreset.MIDDAY_CLEAR -> BackdropPreset.FOREST_MEADOW
            ProceduralHdriPreset.OVERCAST_DIFFUSE -> BackdropPreset.FOREST_MEADOW
            ProceduralHdriPreset.CYBER_NEON_NIGHT -> BackdropPreset.CYBER_NEON
        }
        val mappedGrade = when (preset) {
            ProceduralHdriPreset.GOLDEN_HOUR -> ColorGradingConfig.fromPreset(ColorGradingPreset.WARM_CINEMA)
            ProceduralHdriPreset.CYBER_NEON_NIGHT -> ColorGradingConfig.fromPreset(ColorGradingPreset.SUNSET_NEON)
            else -> ColorGradingConfig.fromPreset(ColorGradingPreset.NEUTRAL)
        }
        val updatedSky = scene.skyConfig.copy(
            preset = mappedSkyPreset,
            sunElevationDeg = preset.defaultElevationDeg,
            sunAzimuthDeg = preset.defaultAzimuthDeg,
            sunIntensity = when (preset) {
                ProceduralHdriPreset.CYBER_NEON_NIGHT, ProceduralHdriPreset.BLUE_HOUR -> 58_000f
                ProceduralHdriPreset.OVERCAST_DIFFUSE -> 68_000f
                else -> 102_000f
            },
            iblIntensity = when (preset) {
                ProceduralHdriPreset.OVERCAST_DIFFUSE -> 38_000f
                ProceduralHdriPreset.STUDIO_SOFTBOX -> 34_000f
                ProceduralHdriPreset.CYBER_NEON_NIGHT -> 24_000f
                else -> 30_000f
            },
            fogEnabled = preset != ProceduralHdriPreset.STUDIO_SOFTBOX,
            fogOpacity = when (preset) {
                ProceduralHdriPreset.STUDIO_SOFTBOX -> 0f
                ProceduralHdriPreset.OVERCAST_DIFFUSE -> 0.28f
                ProceduralHdriPreset.GOLDEN_HOUR -> 0.24f
                else -> 0.18f
            },
            exposure = preset.defaultExposure,
            bloomIntensity = preset.defaultBloom,
            colorGrading = mappedGrade,
            proceduralHdri = hdriCfg
        )
        return scene.copy(
            backdropPreset = mappedBackdrop,
            skyConfig = updatedSky
        )
    }
}
