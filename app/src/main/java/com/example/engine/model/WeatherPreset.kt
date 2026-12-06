package com.example.engine.model

import java.util.UUID
import kotlin.math.roundToInt

/**
 * 1-Click Dynamic Weather presets that atomically synchronize sky sun angles,
 * cloud cover, exponential height fog, terrain/ground wetness, and matching
 * ambient weather particle emitters in a dedicated `"Weather"` layer.
 */
enum class WeatherPreset(
    val label: String,
    val skyPreset: SkyEnvironmentPreset,
    val sunAzimuthDeg: Float,
    val sunElevationDeg: Float,
    val baseCloudDensity: Float,
    val baseHeightFogDensity: Float,
    val heightFogHeight: Float,
    val heightFogColor: Long,
    val baseFogOpacity: Float,
    val baseBloomIntensity: Float,
    val baseGroundWetness: Float,
    val particlePreset: AmbientParticlePreset?,
    val baseParticleCount: Int,
    val particleArea: Float,
    val particleSpeed: Float
) {
    CLEAR_SUNNY(
        label = "Sunny",
        skyPreset = SkyEnvironmentPreset.BRIGHT_DAYLIGHT,
        sunAzimuthDeg = 35f,
        sunElevationDeg = 56f,
        baseCloudDensity = 0.22f,
        baseHeightFogDensity = 0.04f,
        heightFogHeight = 4.0f,
        heightFogColor = 0xFFBFE3FF,
        baseFogOpacity = 0.14f,
        baseBloomIntensity = 0.12f,
        baseGroundWetness = 0.0f,
        particlePreset = null,
        baseParticleCount = 0,
        particleArea = 18f,
        particleSpeed = 1.0f
    ),
    SNOWY_ALPS(
        label = "Snowy",
        skyPreset = SkyEnvironmentPreset.BRIGHT_DAYLIGHT,
        sunAzimuthDeg = -28f,
        sunElevationDeg = 36f,
        baseCloudDensity = 0.68f,
        baseHeightFogDensity = 0.38f,
        heightFogHeight = 7.5f,
        heightFogColor = 0xFFDCE8F8,
        baseFogOpacity = 0.34f,
        baseBloomIntensity = 0.18f,
        baseGroundWetness = 0.16f,
        particlePreset = AmbientParticlePreset.SNOW,
        baseParticleCount = 150,
        particleArea = 22f,
        particleSpeed = 0.95f
    ),
    MONSOON_STORM(
        label = "Storm",
        skyPreset = SkyEnvironmentPreset.OCEAN_HORIZON,
        sunAzimuthDeg = -55f,
        sunElevationDeg = 22f,
        baseCloudDensity = 0.92f,
        baseHeightFogDensity = 0.54f,
        heightFogHeight = 9.5f,
        heightFogColor = 0xFF6B7B94,
        baseFogOpacity = 0.46f,
        baseBloomIntensity = 0.08f,
        baseGroundWetness = 0.85f,
        particlePreset = AmbientParticlePreset.RAIN,
        baseParticleCount = 195,
        particleArea = 20f,
        particleSpeed = 1.55f
    ),
    MISTY_DAWN(
        label = "Misty",
        skyPreset = SkyEnvironmentPreset.OCEAN_HORIZON,
        sunAzimuthDeg = 68f,
        sunElevationDeg = 14f,
        baseCloudDensity = 0.50f,
        baseHeightFogDensity = 0.68f,
        heightFogHeight = 6.5f,
        heightFogColor = 0xFFCBD8EC,
        baseFogOpacity = 0.44f,
        baseBloomIntensity = 0.24f,
        baseGroundWetness = 0.35f,
        particlePreset = AmbientParticlePreset.DUST,
        baseParticleCount = 90,
        particleArea = 18f,
        particleSpeed = 0.45f
    ),
    GOLDEN_SUNSET(
        label = "Sunset",
        skyPreset = SkyEnvironmentPreset.VILLAGE_SUNSET,
        sunAzimuthDeg = -42f,
        sunElevationDeg = 16f,
        baseCloudDensity = 0.42f,
        baseHeightFogDensity = 0.32f,
        heightFogHeight = 5.5f,
        heightFogColor = 0xFFE8A468,
        baseFogOpacity = 0.34f,
        baseBloomIntensity = 0.30f,
        baseGroundWetness = 0.08f,
        particlePreset = AmbientParticlePreset.DUST,
        baseParticleCount = 85,
        particleArea = 18f,
        particleSpeed = 0.55f
    ),
    NIGHT_MOON(
        label = "Night",
        skyPreset = SkyEnvironmentPreset.NIGHT_MOON,
        sunAzimuthDeg = -48f,
        sunElevationDeg = 44f,
        baseCloudDensity = 0.30f,
        baseHeightFogDensity = 0.36f,
        heightFogHeight = 6.0f,
        heightFogColor = 0xFF1D2D52,
        baseFogOpacity = 0.34f,
        baseBloomIntensity = 0.22f,
        baseGroundWetness = 0.12f,
        particlePreset = AmbientParticlePreset.FIREFLIES,
        baseParticleCount = 95,
        particleArea = 16f,
        particleSpeed = 0.90f
    );

    companion object {
        const val WEATHER_LAYER_NAME = "Weather"
        const val WEATHER_EMITTER_PREFIX = "Weather_"

        fun fromString(raw: String): WeatherPreset {
            val clean = raw.trim().uppercase().replace("-", "_").replace(" ", "_")
            return when (clean) {
                "SUNNY", "CLEAR", "CLEAR_SUNNY", "DAY", "DAYLIGHT" -> CLEAR_SUNNY
                "SNOW", "SNOWY", "SNOWY_ALPS", "WINTER", "ALPS" -> SNOWY_ALPS
                "STORM", "RAIN", "MONSOON", "MONSOON_STORM", "RAINY" -> MONSOON_STORM
                "MIST", "MISTY", "DAWN", "MISTY_DAWN", "FOG", "FOGGY" -> MISTY_DAWN
                "SUNSET", "GOLDEN", "GOLDEN_SUNSET", "DUSK" -> GOLDEN_SUNSET
                "NIGHT", "MOON", "NIGHT_MOON", "MOONLIGHT" -> NIGHT_MOON
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: CLEAR_SUNNY
            }
        }
    }
}

/**
 * Applies a [WeatherPreset] atomically to a [SceneDocument] while strictly preserving
 * `#00FF00` Green Screen purity whenever `skyConfig.greenScreenEnabled == true`.
 */
object WeatherController {

    fun applyWeatherPreset(
        doc: SceneDocument,
        preset: WeatherPreset,
        intensity: Float = 0.75f
    ): SceneDocument {
        val t = intensity.coerceIn(0f, 1f)
        val greenScreen = doc.skyConfig.greenScreenEnabled

        // When Green Screen is enabled, NEVER inject atmospheric fog/clouds/tint over #00FF00
        val nextSky = if (greenScreen) {
            doc.skyConfig.copy(
                sunAzimuthDeg = preset.sunAzimuthDeg,
                sunElevationDeg = preset.sunElevationDeg,
                fogEnabled = false,
                fogOpacity = 0f,
                heightFogDensity = 0f,
                cloudDensity = 0f,
                bloomIntensity = 0f,
                greenScreenEnabled = true,
                activeWeatherPreset = preset.name,
                weatherIntensity = t
            )
        } else {
            val scale = 0.35f + 0.65f * t
            doc.skyConfig.copy(
                preset = preset.skyPreset,
                sunAzimuthDeg = preset.sunAzimuthDeg,
                sunElevationDeg = preset.sunElevationDeg,
                sunIntensity = preset.skyPreset.sunIntensity,
                iblIntensity = preset.skyPreset.iblIntensity,
                cloudDensity = (preset.baseCloudDensity * scale).coerceIn(0f, 1f),
                fogEnabled = preset.baseFogOpacity * scale > 0.02f,
                fogDistance = preset.skyPreset.fogDistance,
                fogOpacity = (preset.baseFogOpacity * scale).coerceIn(0f, 0.85f),
                heightFogDensity = (preset.baseHeightFogDensity * t).coerceIn(0f, 1f),
                heightFogHeight = preset.heightFogHeight,
                heightFogColor = preset.heightFogColor,
                bloomIntensity = (preset.baseBloomIntensity * scale).coerceIn(0f, 1f),
                activeWeatherPreset = preset.name,
                weatherIntensity = t
            )
        }

        // Remove previous auto-managed Weather emitter so presets never accumulate duplicates
        val targetWetness = (preset.baseGroundWetness * t).coerceIn(0f, 1f)
        val updatedNodes = doc.nodes
            .filterNot { node ->
                node.layerName.equals(WeatherPreset.WEATHER_LAYER_NAME, ignoreCase = true) &&
                    node.ambientParticles != null
            }
            .map { node ->
                val isGroundOrTerrain = node.landscapeConfig != null ||
                    node.name.contains("terrain", ignoreCase = true) ||
                    node.name.contains("landscape", ignoreCase = true) ||
                    node.name.contains("ground", ignoreCase = true) ||
                    node.name.contains("floor", ignoreCase = true)
                if (isGroundOrTerrain && node.nodeType == NodeType.MESH) {
                    node.copy(material = node.material.copy(wetness = targetWetness))
                } else {
                    node
                }
            }
            .toMutableList()

        // Spawn matching weather particle emitter in the "Weather" layer (if preset has particles & intensity > 0.05)
        val pPreset = preset.particlePreset
        if (pPreset != null && t > 0.05f && preset.baseParticleCount > 0) {
            val count = (preset.baseParticleCount * (0.25f + 0.75f * t))
                .roundToInt()
                .coerceIn(12, AmbientParticleSystem.MAX_AMBIENT_PARTICLES)
            val particleData = AmbientParticleData(
                preset = pPreset,
                count = count,
                area = preset.particleArea,
                speed = preset.particleSpeed * (0.7f + 0.4f * t),
                seed = 31 + preset.ordinal * 17,
                color = pPreset.defaultColorHex
            )
            updatedNodes.add(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = "${WeatherPreset.WEATHER_EMITTER_PREFIX}${pPreset.label}",
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = Vec3(0f, 0f, 0f)),
                    mesh = AmbientParticleSystem.createParticleMesh(pPreset),
                    material = MaterialData(
                        name = "${pPreset.label} Weather Mat",
                        baseColor = pPreset.defaultColorHex,
                        roughness = 0.6f,
                        metallic = 0f,
                        emissionColor = if (pPreset == AmbientParticlePreset.FIREFLIES) pPreset.defaultColorHex else 0xFF000000,
                        emissionStrength = if (pPreset == AmbientParticlePreset.FIREFLIES) 1.5f else 0.15f,
                        unlit = pPreset == AmbientParticlePreset.FIREFLIES
                    ),
                    layerName = WeatherPreset.WEATHER_LAYER_NAME,
                    castShadow = false,
                    ambientParticles = particleData
                )
            )
        }

        return doc.copy(
            nodes = updatedNodes,
            backdropPreset = if (greenScreen) doc.backdropPreset else preset.skyPreset.backdrop,
            skyConfig = nextSky,
            hiddenLayers = doc.hiddenLayers - WeatherPreset.WEATHER_LAYER_NAME,
            updatedAt = System.currentTimeMillis()
        )
    }
}
