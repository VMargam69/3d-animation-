package com.example.engine.model

import androidx.compose.runtime.Immutable
import com.example.engine.audio.LipSyncFrame
import com.example.engine.physics.ClothSimConfig
import java.util.UUID

enum class EditorMode(val label: String) {
    OBJECT("Object"),
    EDIT("Edit"),
    POSE("Rig / IK")
}

enum class ShadingMode(val label: String) {
    SOLID("Solid"),
    MATERIAL("Material"),
    TOON("Toon"),
    WIREFRAME("Wire")
}

enum class TransformTool(val label: String) {
    SELECT("Select"),
    MOVE("Move"),
    ROTATE("Rotate"),
    SCALE("Scale")
}

enum class TransformAxis(val label: String) {
    ALL("Free"),
    X("X"),
    Y("Y"),
    Z("Z")
}

enum class EditSubMode(val label: String) {
    VERTEX("Vertex"),
    EDGE("Edge"),
    FACE("Face")
}

enum class CameraPreset(val label: String) {
    FREE("3D"),
    FRONT("Front"),
    BACK("Back"),
    LEFT("Left"),
    RIGHT("Right"),
    TOP("Top"),
    BOTTOM("Bottom"),
    CAMERA_VIEW("Cam")
}

enum class NodeType {
    MESH,
    CHARACTER,
    LIGHT,
    CAMERA,
    TEXT_3D,
    MEDIA_PLANE,
    GROUP
}

enum class CullMode(val label: String) {
    AUTO("Auto"),
    FRONT("Front"),
    BACK("Back"),
    NONE("Double-Sided")
}

enum class PivotMode(val label: String) {
    CENTER("Center"),
    BOTTOM("Bottom"),
    CUSTOM("Custom")
}

enum class ChromaKeyMode(val label: String) {
    NONE("Opaque"),
    BLACK("Black Key"),
    GREEN("Green Screen")
}

object LightMasks {
    const val SCENE = 0x1
    const val SKY_BACKDROP = 0x2
    const val ALL = 0x3

    fun labelFor(mask: Int): String = when (mask and ALL) {
        SCENE -> "Scene"
        SKY_BACKDROP -> "Sky/Backdrop"
        else -> "All"
    }

    fun fromModeString(mode: String): Int = when (mode.trim().uppercase()) {
        "SCENE", "CHARACTERS", "WORLD" -> SCENE
        "SKY", "BACKDROP", "SKY_BACKDROP", "BACKGROUND" -> SKY_BACKDROP
        else -> ALL
    }
}

enum class AspectRatioPreset(
    val label: String,
    val shortLabel: String,
    val ratio: Float
) {
    RATIO_16_9("16:9 YouTube", "16:9", 16f / 9f),
    RATIO_9_16("9:16 Reels / Shorts", "9:16", 9f / 16f),
    RATIO_1_1("1:1 Square", "1:1", 1f),
    RATIO_4_5("4:5 Portrait", "4:5", 4f / 5f),
    RATIO_21_9("21:9 Cinema", "21:9", 21f / 9f);

    fun resolveAlignedDimensions(baseResolution: ExportResolution): Pair<Int, Int> {
        val shortEdgeBase = minOf(baseResolution.width, baseResolution.height).coerceAtLeast(360)
        val rawW: Int
        val rawH: Int
        when (this) {
            RATIO_16_9 -> {
                rawH = shortEdgeBase
                rawW = kotlin.math.round(shortEdgeBase * (16f / 9f)).toInt()
            }
            RATIO_9_16 -> {
                rawW = shortEdgeBase
                rawH = kotlin.math.round(shortEdgeBase * (16f / 9f)).toInt()
            }
            RATIO_1_1 -> {
                rawW = shortEdgeBase
                rawH = shortEdgeBase
            }
            RATIO_4_5 -> {
                rawW = shortEdgeBase
                rawH = kotlin.math.round(shortEdgeBase * (5f / 4f)).toInt()
            }
            RATIO_21_9 -> {
                rawH = shortEdgeBase
                rawW = kotlin.math.round(shortEdgeBase * (21f / 9f)).toInt()
            }
        }
        val alignedW = (((rawW + 8) / 16) * 16).coerceAtLeast(16)
        val alignedH = (((rawH + 8) / 16) * 16).coerceAtLeast(16)
        return alignedW to alignedH
    }

    companion object {
        fun fromString(raw: String): AspectRatioPreset = when (raw.trim().uppercase().replace(" ", "").replace("-", "_")) {
            "9:16", "RATIO_9_16", "9:16_REELS", "REELS", "SHORTS", "VERTICAL", "PORTRAIT_9_16" -> RATIO_9_16
            "1:1", "RATIO_1_1", "1:1_SQUARE", "SQUARE" -> RATIO_1_1
            "4:5", "RATIO_4_5", "4:5_PORTRAIT", "PORTRAIT", "IG_PORTRAIT" -> RATIO_4_5
            "21:9", "RATIO_21_9", "21:9_CINEMA", "CINEMA", "ULTRAWIDE", "SCOPE" -> RATIO_21_9
            else -> RATIO_16_9
        }
    }
}

enum class CameraPipCorner(val label: String) {
    TOP_RIGHT("Top Right"),
    TOP_LEFT("Top Left"),
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left");

    fun next(): CameraPipCorner = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromString(raw: String): CameraPipCorner = when (raw.trim().uppercase().replace(" ", "_").replace("-", "_")) {
            "TOP_LEFT", "TL", "UPPER_LEFT" -> TOP_LEFT
            "BOTTOM_RIGHT", "BR", "LOWER_RIGHT" -> BOTTOM_RIGHT
            "BOTTOM_LEFT", "BL", "LOWER_LEFT" -> BOTTOM_LEFT
            else -> TOP_RIGHT
        }
    }
}

@Immutable
data class RealismPassConfig(
    val ssaoEnabled: Boolean = false,
    val ssaoStrength: Float = 0.45f,
    val ssaoRadius: Float = 0.6f,
    val softShadows: Boolean = true,
    val shadowSoftness: Float = 1.2f,
    val glassRefractionEnabled: Boolean = true
) {
    fun clamped(): RealismPassConfig = copy(
        ssaoStrength = ssaoStrength.coerceIn(0f, 1f),
        ssaoRadius = ssaoRadius.coerceIn(0.1f, 2.0f),
        shadowSoftness = shadowSoftness.coerceIn(0.2f, 3.0f)
    )
}

enum class PhysicsBodyType(val label: String) {
    STATIC("Static Floor"),
    DYNAMIC("Dynamic Body")
}

enum class SkyEnvironmentPreset(
    val label: String,
    val backdrop: BackdropPreset,
    val sunElevationDeg: Float,
    val sunAzimuthDeg: Float,
    val sunIntensity: Float,
    val iblIntensity: Float,
    val fogDistance: Float,
    val fogOpacity: Float,
    val fogColorHex: Long,
    val showHorizonHills: Boolean = false,
    val showStudioGrid: Boolean = true
) {
    STUDIO_DARK_GRID(
        label = "Studio Dark Grid",
        backdrop = BackdropPreset.STUDIO_DARK,
        sunElevationDeg = 48f,
        sunAzimuthDeg = 35f,
        sunIntensity = 88_000f,
        iblIntensity = 24_000f,
        fogDistance = 42f,
        fogOpacity = 0.0f,
        fogColorHex = 0xFF232B3D,
        showHorizonHills = false,
        showStudioGrid = true
    ),
    VILLAGE_SUNSET(
        label = "Village Sunset",
        backdrop = BackdropPreset.VILLAGE_SUNSET,
        sunElevationDeg = 26f,
        sunAzimuthDeg = -35f,
        sunIntensity = 96_000f,
        iblIntensity = 26_000f,
        fogDistance = 42f,
        fogOpacity = 0.16f,
        fogColorHex = 0xFFEBC39C,
        showHorizonHills = true,
        showStudioGrid = false
    ),
    BRIGHT_DAYLIGHT(
        label = "Bright Daylight",
        backdrop = BackdropPreset.FOREST_MEADOW,
        sunElevationDeg = 54f,
        sunAzimuthDeg = 32f,
        sunIntensity = 105_000f,
        iblIntensity = 28_000f,
        fogDistance = 42f,
        fogOpacity = 0.25f,
        fogColorHex = 0xFFB8E1FF,
        showHorizonHills = true,
        showStudioGrid = false
    ),
    NIGHT_MOON(
        label = "Night Moon",
        backdrop = BackdropPreset.SPACE_ARENA,
        sunElevationDeg = 42f,
        sunAzimuthDeg = -45f,
        sunIntensity = 52_000f,
        iblIntensity = 18_000f,
        fogDistance = 32f,
        fogOpacity = 0.32f,
        fogColorHex = 0xFF1D2D52,
        showHorizonHills = true,
        showStudioGrid = false
    ),
    OCEAN_HORIZON(
        label = "Ocean Horizon",
        backdrop = BackdropPreset.TWILIGHT_CITY,
        sunElevationDeg = 36f,
        sunAzimuthDeg = 42f,
        sunIntensity = 94_000f,
        iblIntensity = 26_000f,
        fogDistance = 34f,
        fogOpacity = 0.28f,
        fogColorHex = 0xFF7DD3FC,
        showHorizonHills = false,
        showStudioGrid = false
    )
}

enum class ColorGradingPreset(
    val label: String,
    val exposure: Float,
    val contrast: Float,
    val saturation: Float,
    val temperature: Float
) {
    NEUTRAL("Neutral", 0.0f, 1.0f, 1.0f, 0.0f),
    ANIME_VIBRANT("Anime Vibrant", 0.14f, 1.14f, 1.32f, 0.08f),
    SUNSET_NEON("Sunset Neon", 0.08f, 1.22f, 1.38f, 0.34f),
    WARM_CINEMA("Warm Cinema", -0.05f, 1.18f, 0.96f, 0.24f),
    NOIR("Noir", -0.08f, 1.38f, 0.06f, -0.14f);

    companion object {
        fun fromString(raw: String): ColorGradingPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "ANIME", "ANIME_VIBRANT", "VIBRANT" -> ANIME_VIBRANT
            "SUNSET", "SUNSET_NEON", "NEON" -> SUNSET_NEON
            "WARM", "WARM_CINEMA", "CINEMA" -> WARM_CINEMA
            "NOIR", "BW", "MONOCHROME" -> NOIR
            else -> NEUTRAL
        }
    }
}

@Immutable
data class ColorGradingConfig(
    val preset: ColorGradingPreset = ColorGradingPreset.NEUTRAL,
    val exposure: Float = 0.0f,      // -2.0..2.0 EV stops
    val contrast: Float = 1.0f,      // 0.5..1.8
    val saturation: Float = 1.0f,    // 0.0..2.0
    val temperature: Float = 0.0f    // -1.0 (cool) .. 1.0 (warm)
) {
    fun clamped(): ColorGradingConfig = copy(
        exposure = exposure.coerceIn(-2.0f, 2.0f),
        contrast = contrast.coerceIn(0.5f, 1.8f),
        saturation = saturation.coerceIn(0.0f, 2.0f),
        temperature = temperature.coerceIn(-1.0f, 1.0f)
    )

    fun isNeutral(): Boolean =
        kotlin.math.abs(exposure) < 0.005f &&
            kotlin.math.abs(contrast - 1.0f) < 0.005f &&
            kotlin.math.abs(saturation - 1.0f) < 0.005f &&
            kotlin.math.abs(temperature) < 0.005f

    /** Strictly returns neutral identity values whenever Green Screen is active to protect #00FF00 purity. */
    fun effective(greenScreenEnabled: Boolean): ColorGradingConfig =
        if (greenScreenEnabled) ColorGradingConfig() else clamped()

    companion object {
        fun fromPreset(preset: ColorGradingPreset): ColorGradingConfig = ColorGradingConfig(
            preset = preset,
            exposure = preset.exposure,
            contrast = preset.contrast,
            saturation = preset.saturation,
            temperature = preset.temperature
        )
    }
}

enum class ProceduralHdriPreset(
    val label: String,
    val shaderId: Int,
    val defaultElevationDeg: Float,
    val defaultAzimuthDeg: Float,
    val defaultTurbidity: Float,
    val defaultOzone: Float,
    val defaultExposure: Float,
    val defaultToneMap: ToneMapMode,
    val defaultBloom: Float
) {
    STUDIO_SOFTBOX("Studio Softbox", 0, 44f, 35f, 1.8f, 0.8f, 1.05f, ToneMapMode.AGX, 0.08f),
    GOLDEN_HOUR("Golden Hour", 1, 14f, -38f, 3.2f, 0.7f, 1.05f, ToneMapMode.AGX, 0.22f),
    BLUE_HOUR("Blue Hour", 2, 6f, -52f, 2.4f, 2.2f, 0.98f, ToneMapMode.AGX, 0.16f),
    MIDDAY_CLEAR("Midday Clear", 3, 62f, 28f, 1.8f, 1.0f, 1.0f, ToneMapMode.AGX, 0.10f),
    OVERCAST_DIFFUSE("Overcast Diffuse", 4, 48f, 20f, 5.5f, 1.0f, 1.0f, ToneMapMode.NEUTRAL, 0.04f),
    CYBER_NEON_NIGHT("Cyber Neon Night", 5, 12f, -140f, 2.8f, 2.4f, 1.06f, ToneMapMode.ACES, 0.34f);

    val displayName: String get() = label

    companion object {
        fun fromString(raw: String): ProceduralHdriPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "STUDIO", "SOFTBOX", "STUDIO_SOFTBOX", "LOOKDEV" -> STUDIO_SOFTBOX
            "GOLDEN", "GOLDEN_HOUR", "SUNSET", "WARM_SUN" -> GOLDEN_HOUR
            "BLUE", "BLUE_HOUR", "TWILIGHT", "DUSK" -> BLUE_HOUR
            "MIDDAY", "MIDDAY_CLEAR", "CLEAR", "DAYLIGHT", "NOON" -> MIDDAY_CLEAR
            "OVERCAST", "OVERCAST_DIFFUSE", "CLOUDY", "DIFFUSE" -> OVERCAST_DIFFUSE
            "CYBER", "NEON", "CYBER_NEON", "CYBER_NEON_NIGHT", "NIGHT" -> CYBER_NEON_NIGHT
            else -> entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: GOLDEN_HOUR
        }

        fun fromName(raw: String): ProceduralHdriPreset = fromString(raw)
    }
}

enum class ToneMapMode(val label: String, val shaderId: Int) {
    AGX("AgX", 0),
    ACES("ACES", 1),
    NEUTRAL("Neutral", 2);

    val displayName: String get() = label

    companion object {
        fun fromString(raw: String): ToneMapMode = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "ACES", "ACES_FILMIC", "FILMIC" -> ACES
            "NEUTRAL", "LINEAR", "STANDARD", "NONE" -> NEUTRAL
            else -> AGX
        }

        fun fromName(raw: String): ToneMapMode = fromString(raw)
    }
}

@Immutable
data class ProceduralHdriConfig(
    val enabled: Boolean = false,
    val preset: ProceduralHdriPreset = ProceduralHdriPreset.GOLDEN_HOUR,
    val sunElevationDeg: Float = 18.0f,
    val turbidity: Float = 2.5f,
    val ozone: Float = 1.0f,
    val exposure: Float = 1.0f,
    val tonemap: ToneMapMode = ToneMapMode.AGX
) {
    fun clamped(): ProceduralHdriConfig = copy(
        sunElevationDeg = sunElevationDeg.coerceIn(2f, 88f),
        turbidity = turbidity.coerceIn(1.0f, 10.0f),
        ozone = ozone.coerceIn(0.0f, 3.0f),
        exposure = exposure.coerceIn(0.25f, 3.0f)
    )

    /** Strictly disables HDRI backdrop and resets tone mapping when #00FF00 Green Screen is active. */
    fun effective(greenScreenEnabled: Boolean): ProceduralHdriConfig =
        if (greenScreenEnabled) {
            copy(enabled = false, exposure = 1.0f, tonemap = ToneMapMode.NEUTRAL)
        } else {
            clamped()
        }

    companion object {
        fun fromPreset(
            preset: ProceduralHdriPreset,
            tonemap: ToneMapMode = preset.defaultToneMap
        ): ProceduralHdriConfig = ProceduralHdriConfig(
            enabled = true,
            preset = preset,
            sunElevationDeg = preset.defaultElevationDeg,
            turbidity = preset.defaultTurbidity,
            ozone = preset.defaultOzone,
            exposure = preset.defaultExposure,
            tonemap = tonemap
        )
    }
}

enum class ProceduralPbrType(
    val label: String,
    val shaderId: Int,
    val defaultScale: Float = 2.0f,
    val defaultBump: Float = 0.45f
) {
    NONE("None", 0, 1.0f, 0.0f),
    WOOD_PLANK("Wood Plank", 1, 2.2f, 0.45f),
    BRICK_WALL("Brick Wall", 2, 1.8f, 0.65f),
    STONE_COBBLE("Stone Cobble", 3, 2.0f, 0.70f),
    CONCRETE_WORN("Worn Concrete", 4, 1.6f, 0.40f),
    BRUSHED_METAL("Brushed Metal", 5, 3.0f, 0.28f),
    RUSTED_IRON("Rusted Iron", 6, 2.2f, 0.55f),
    MARBLE_VEIN("Marble Vein", 7, 1.5f, 0.22f),
    FABRIC_WEAVE("Fabric Weave", 8, 5.5f, 0.32f),
    TERRACOTTA_ROOF("Terracotta Roof", 9, 2.4f, 0.62f),
    ASPHALT_ROAD("Asphalt Road", 10, 2.8f, 0.50f),
    BARK_TREE("Tree Bark", 11, 2.6f, 0.72f),
    SAND_RIPPLE("Sand Ripple", 12, 2.0f, 0.35f),
    SKIN_MICRO_PORES("Skin Pores", 13, 6.5f, 0.18f);

    val displayName: String get() = label

    companion object {
        fun fromString(raw: String): ProceduralPbrType {
            val clean = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return when (clean) {
                "NONE", "OFF", "SOLID" -> NONE
                "WOOD", "WOOD_PLANK", "PLANK", "TIMBER" -> WOOD_PLANK
                "BRICK", "BRICK_WALL", "MASONRY" -> BRICK_WALL
                "STONE", "STONE_COBBLE", "COBBLE", "COBBLESTONE" -> STONE_COBBLE
                "CONCRETE", "CONCRETE_WORN", "CEMENT" -> CONCRETE_WORN
                "METAL", "BRUSHED_METAL", "STEEL", "ALUMINUM" -> BRUSHED_METAL
                "RUST", "RUSTED_IRON", "IRON", "CORRODED" -> RUSTED_IRON
                "MARBLE", "MARBLE_VEIN", "GRANITE" -> MARBLE_VEIN
                "FABRIC", "FABRIC_WEAVE", "CLOTH", "TEXTILE" -> FABRIC_WEAVE
                "TERRACOTTA", "TERRACOTTA_ROOF", "ROOF_TILE", "CLAY_TILE" -> TERRACOTTA_ROOF
                "ASPHALT", "ASPHALT_ROAD", "ROAD", "TARMAC" -> ASPHALT_ROAD
                "BARK", "BARK_TREE", "TREE_BARK" -> BARK_TREE
                "SAND", "SAND_RIPPLE", "DESERT_SAND", "DUNES" -> SAND_RIPPLE
                "SKIN", "SKIN_PORES", "SKIN_MICRO_PORES", "PORES" -> SKIN_MICRO_PORES
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: NONE
            }
        }

        fun fromName(raw: String): ProceduralPbrType = fromString(raw)
    }
}

@Immutable
data class SkyEnvironmentConfig(
    val preset: SkyEnvironmentPreset = SkyEnvironmentPreset.STUDIO_DARK_GRID,
    val sunElevationDeg: Float = preset.sunElevationDeg,
    val sunAzimuthDeg: Float = preset.sunAzimuthDeg,
    val sunIntensity: Float = preset.sunIntensity,
    val iblIntensity: Float = preset.iblIntensity,
    val fogEnabled: Boolean = preset != SkyEnvironmentPreset.STUDIO_DARK_GRID,
    val fogDistance: Float = preset.fogDistance,
    val fogOpacity: Float = preset.fogOpacity,
    val bloomStrength: Float = if (preset == SkyEnvironmentPreset.STUDIO_DARK_GRID) 0.0f else 0.12f,
    val exposure: Float = 1.0f,
    val greenScreenEnabled: Boolean = false,
    val skyPanoramaPath: String? = null,
    val skyPanoramaRotationDeg: Float = 0f,
    val skyPanoramaExposure: Float = 1.0f,
    val heightFogDensity: Float = 0f,
    val heightFogHeight: Float = 4.0f,
    val heightFogColor: Long = 0xFFB8C9DC,
    val cloudDensity: Float = 0.35f,
    val bloomIntensity: Float = 0f,
    val activeWeatherPreset: String? = null,
    val weatherIntensity: Float = 0.75f,
    val vignetteStrength: Float = 0f,
    val colorGrading: ColorGradingConfig = ColorGradingConfig(),
    val proceduralHdri: ProceduralHdriConfig = ProceduralHdriConfig()
) {
    /** Strictly returns 0f whenever #00FF00 Green Screen mode is enabled to preserve chroma-key purity. */
    fun effectiveVignetteStrength(): Float =
        if (greenScreenEnabled) 0f else vignetteStrength.coerceIn(0f, 1f)

    /** Strictly returns 0f whenever #00FF00 Green Screen mode is enabled to preserve chroma-key purity. */
    fun effectiveBloomIntensity(): Float =
        if (greenScreenEnabled) 0f else bloomIntensity.coerceIn(0f, 1f)

    /** Strictly returns neutral color grading whenever #00FF00 Green Screen mode is enabled. */
    fun effectiveColorGrading(): ColorGradingConfig = colorGrading.effective(greenScreenEnabled)

    /** Strictly disables Procedural HDRI backdrop and resets tone mapping on #00FF00 Green Screen. */
    fun effectiveProceduralHdri(): ProceduralHdriConfig = proceduralHdri.effective(greenScreenEnabled)

    /** Strictly returns NEUTRAL when #00FF00 Green Screen is enabled. */
    fun effectiveToneMapMode(): ToneMapMode =
        if (greenScreenEnabled) ToneMapMode.NEUTRAL else proceduralHdri.tonemap
}

@Immutable
data class Text3DData(
    val text: String = "YOUR TEXT",
    val depth: Float = 0.24f,
    val fontSize: Float = 0.65f,
    val bevel: Float = 0.03f,
    val bold: Boolean = true
)

@Immutable
data class MediaPlaneData(
    val mediaUri: String? = null,
    val localCachePath: String? = null,
    val isVideo: Boolean = false,
    val chromaKeyMode: ChromaKeyMode = ChromaKeyMode.NONE,
    val chromaThreshold: Float = 0.18f,
    val billboard: Boolean = false,
    val emissiveBoost: Float = 1.0f,
    val aspectRatio: Float = 16f / 9f
)

@Immutable
data class PhysicsBodyData(
    val enabled: Boolean = false,
    val bodyType: PhysicsBodyType = PhysicsBodyType.DYNAMIC,
    val mass: Float = 1.0f,
    val bounciness: Float = 0.45f,
    val friction: Float = 0.35f,
    val gravityScale: Float = 1.0f,
    val initialVelocity: Vec3 = Vec3.ZERO
)

@Immutable
data class AudioTrackData(
    val uri: String? = null,
    val localCachePath: String? = null,
    val displayName: String = "Audio Track",
    val durationMs: Long = 0L,
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val driveAutoLipSync: Boolean = true,
    val waveformPeaks: List<Float> = emptyList(),
    val lipSyncFrames: List<LipSyncFrame> = emptyList(),
    val lipSyncSampleRateHz: Int = 30,
    val lipSyncSensitivity: Float = 1.0f,
    val lipSyncNoiseGate: Float = 0.08f,
    val lipSyncTargetNodeId: String? = null,
    val lipSyncSpeechHeadMotion: Boolean = true
)

enum class PrimitiveKind(val label: String) {
    CUBE("Cube"),
    SPHERE("Sphere"),
    UV_SPHERE("UV Sphere"),
    CYLINDER("Cylinder"),
    CONE("Cone"),
    PYRAMID("Pyramid"),
    PLANE("Plane"),
    TORUS("Torus"),
    CAPSULE("Capsule"),
    CIRCLE("Circle"),
    CUSTOM("Custom Mesh")
}

enum class LightType(val label: String) {
    POINT("Point"),
    DIRECTIONAL("Directional"),
    SPOT("Spot")
}

enum class InterpolationType(val label: String) {
    LINEAR("Linear"),
    EASE_IN_OUT("Smooth"),
    EASE_IN("Ease In"),
    EASE_OUT("Ease Out"),
    BOUNCE("Bounce"),
    ELASTIC("Spring"),
    STEP("Step")
}

enum class EasingCurve(val label: String) {
    LINEAR("Linear"),
    EASE_IN_OUT("Ease"),
    BOUNCE("Bounce"),
    ELASTIC("Elastic"),
    OVERSHOOT("Overshoot");

    fun evaluate(rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        return when (this) {
            LINEAR -> t
            EASE_IN_OUT -> t * t * (3f - 2f * t)
            BOUNCE -> {
                val n1 = 7.5625f
                val d1 = 2.75f
                when {
                    t < 1f / d1 -> n1 * t * t
                    t < 2f / d1 -> {
                        val u = t - 1.5f / d1
                        n1 * u * u + 0.75f
                    }
                    t < 2.5f / d1 -> {
                        val u = t - 2.25f / d1
                        n1 * u * u + 0.9375f
                    }
                    else -> {
                        val u = t - 2.625f / d1
                        n1 * u * u + 0.984375f
                    }
                }
            }
            ELASTIC -> {
                val p = 0.35f
                (Math.pow(2.0, -10.0 * t).toFloat() *
                    kotlin.math.sin(((t - p / 4f) * (2.0 * Math.PI) / p)).toFloat() + 1f)
            }
            OVERSHOOT -> {
                // Smooth cubic back-out overshoot that lands cleanly at 1.0
                val c1 = 1.70158f
                val c3 = c1 + 1f
                val inv = t - 1f
                1f + c3 * inv * inv * inv + c1 * inv * inv
            }
        }
    }

    companion object {
        fun fromString(raw: String): EasingCurve = when (raw.trim().uppercase().replace("-", "_").replace(" ", "_")) {
            "EASE", "EASE_IN_OUT", "SMOOTH" -> EASE_IN_OUT
            "BOUNCE" -> BOUNCE
            "ELASTIC", "SPRING" -> ELASTIC
            "OVERSHOOT", "BACK" -> OVERSHOOT
            else -> LINEAR
        }
    }
}

enum class LandscapePreset(val label: String) {
    ALPINE("Alpine"),
    VOLCANO("Volcano"),
    CANYON("Canyon"),
    DUNES("Dunes"),
    ISLAND("Island");

    companion object {
        fun fromString(raw: String): LandscapePreset = entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true)
        } ?: ALPINE
    }
}

enum class LandscapeNoiseType(val label: String) {
    RIDGED("Ridged"),
    ROCK("Rock"),
    BILLOW("Billow");

    companion object {
        fun fromString(raw: String): LandscapeNoiseType = entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true)
        } ?: RIDGED
    }
}

@Immutable
data class LandscapeConfig(
    val preset: LandscapePreset = LandscapePreset.ALPINE,
    val noiseType: LandscapeNoiseType = LandscapeNoiseType.RIDGED,
    val gridSize: Int = 40,
    val size: Float = 24f,
    val heightScale: Float = 6f,
    val seed: Int = 42,
    val seaLevel: Float = 0f,
    val edgeFalloff: Float = 0.25f,
    val erosion: Float = 0.35f,
    val snowLine: Float = 0.72f,
    val cliffSlope: Float = 0.68f,
    val heightmapPath: String? = null,
    val valleySmooth: Float = 0f,
    val pathWidth: Float = 3.0f,
    val pathDepth: Float = 0f,
    val pathSeed: Int = 7
)

@Immutable
data class CloudClusterConfig(
    val puffs: Int = 10,
    val scale: Float = 4f,
    val roughness: Float = 0.45f,
    val storminess: Float = 0.4f,
    val seed: Int = 7
)

@Immutable
data class LightBeamData(
    val length: Float = 12f,
    val radius: Float = 2.5f,
    val color: Long = 0xFFFFE8B0,
    val intensity: Float = 0.55f,
    val softness: Float = 1.6f
)

enum class AmbientParticlePreset(val label: String, val defaultColorHex: Long) {
    DUST("Dust", 0xFFFFF8DC),
    RAIN("Rain", 0xFF93C5FD),
    SNOW("Snow", 0xFFF8FAFC),
    FIREFLIES("Fireflies", 0xFFFDE047),
    BIRDS("Birds", 0xFF334155);

    companion object {
        fun fromString(raw: String): AmbientParticlePreset = entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true)
        } ?: DUST
    }
}

@Immutable
data class AmbientParticleData(
    val preset: AmbientParticlePreset = AmbientParticlePreset.DUST,
    val count: Int = 80,
    val area: Float = 12f,
    val speed: Float = 1.0f,
    val seed: Int = 11,
    val color: Long = preset.defaultColorHex
)

@Immutable
data class ProceduralMotionConfig(
    val swayEnabled: Boolean = false,
    val swayAxis: String = "Z",
    val swayAmplitudeDeg: Float = 6f,
    val swaySpeed: Float = 1.5f,
    val swayPhase: Float = 0f,
    val spinEnabled: Boolean = false,
    val spinAxis: String = "Y",
    val spinDegPerSec: Float = 45f,
    val flickerEnabled: Boolean = false,
    val flickerMinIntensity: Float = 0.6f,
    val flickerMaxIntensity: Float = 1.2f,
    val flickerSpeed: Float = 6f,
    val flickerSeed: Int = 3
) {
    val isAnyEnabled: Boolean get() = swayEnabled || spinEnabled || flickerEnabled
}

/**
 * Phase 4C: 10 distinct procedural humanoid locomotion styles evaluated at 60 FPS
 * with optional smooth crossfade blending across style transitions.
 */
enum class LocomotionStyle(val label: String) {
    NORMAL("Normal"),
    SLOW("Slow"),
    STEALTH("Stealth"),
    INJURED_LIMP("Injured Limp"),
    ZOMBIE("Zombie"),
    BOXING("Boxing"),
    HAPPY_DANCE("Happy Dance"),
    ELBOW_CRAWL("Elbow Crawl"),
    HAND_CRAWL("Hand Crawl"),
    SPRINT("Sprint");

    companion object {
        fun fromString(raw: String): LocomotionStyle {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "NORMAL", "WALK", "DEFAULT" -> NORMAL
                "SLOW", "STROLL", "TIRED" -> SLOW
                "STEALTH", "SNEAK", "CROUCH_WALK" -> STEALTH
                "INJURED_LIMP", "INJURED", "LIMP", "WOUNDED" -> INJURED_LIMP
                "ZOMBIE", "SHAMBLE", "UNDEAD" -> ZOMBIE
                "BOXING", "BOX", "FIGHT", "GUARD" -> BOXING
                "HAPPY_DANCE", "DANCE", "HAPPY", "CELEBRATE" -> HAPPY_DANCE
                "ELBOW_CRAWL", "ARMY_CRAWL", "PRONE_CRAWL" -> ELBOW_CRAWL
                "HAND_CRAWL", "CRAWL", "QUADRUPED_CRAWL" -> HAND_CRAWL
                "SPRINT", "RUN", "DASH", "FAST" -> SPRINT
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: NORMAL
            }
        }
    }
}

@Immutable
data class LocomotionConfig(
    val style: LocomotionStyle = LocomotionStyle.NORMAL,
    val speed: Float = 1.0f,
    val blendFrames: Int = 10,
    val startFrame: Int = 0,
    val previousStyle: LocomotionStyle? = null,
    val enabled: Boolean = true
)

enum class KeyframeProperty(val label: String) {
    POSITION("Position"),
    ROTATION("Rotation"),
    SCALE("Scale"),
    VISIBILITY("Visibility"),
    CAMERA_FOV("Camera FOV"),
    BONE_ROTATION("Bone Rotation")
}

enum class CharacterCategory(val label: String) {
    ALL("All"),
    PINNED("Pinned"),
    LATEST("Latest"),
    DESI("Desi"),
    WESTERN("Western"),
    INDONESIAN("Indonesian"),
    VILLAGE("Village"),
    BIRDS("Birds"),
    ANIMALS("Animals"),
    VEHICLES("Vehicles"),
    RELIGIOUS("Religious"),
    HORROR("Horror"),
    CUSTOM("Custom"),
    BLENDER("Blender")
}

enum class OrientationFilter(val label: String) {
    ALL("All Angles"),
    FRONT("Front"),
    THREE_QUARTER("3/4 View"),
    SIDE("Side"),
    RIG_360("360° Rig")
}

enum class AssetCategory(val label: String) {
    ALL("All"),
    CHARACTERS("3D Characters"),
    MODELS("3D Models"),
    PROPS("Props"),
    ENVIRONMENTS("Environments"),
    VEHICLES("Vehicles"),
    COSTUMES("Clothing"),
    MATERIALS("Materials"),
    ANIMATIONS("Animations"),
    SKELETONS("Skeletons"),
    CAMERAS("Cameras"),
    LIGHTS("Lights")
}

enum class CostumePreset(
    val label: String,
    val primaryColor: Long,
    val secondaryColor: Long,
    val accentColor: Long,
    val accessory: AccessoryKind
) {
    FORMAL("Formal Suit", 0xFF1F2937, 0xFFF8FAFC, 0xFF6366F1, AccessoryKind.NONE),
    INDIAN_TRADITIONAL("Indian Traditional", 0xFFDC2626, 0xFFF59E0B, 0xFFFEF3C7, AccessoryKind.TURBAN),
    VILLAGE("Village Wear", 0xFFD97706, 0xFFFDE68A, 0xFF78350F, AccessoryKind.STAFF),
    SCHOOL_UNIFORM("School Uniform", 0xFF1E3A8A, 0xFFF1F5F9, 0xFFEF4444, AccessoryKind.BACKPACK),
    POLICE("Police Uniform", 0xFF926E3C, 0xFF451A03, 0xFFFACC15, AccessoryKind.CAP),
    DOCTOR("Doctor Coat", 0xFFF1F5F9, 0xFF0EA5E9, 0xFF22D3EE, AccessoryKind.GLASSES),
    HISTORICAL("Historical Armor", 0xFF64748B, 0xFF991B1B, 0xFFF59E0B, AccessoryKind.CAPE),
    MYTHOLOGICAL("Mythological", 0xFFF59E0B, 0xFFEA580C, 0xFF38BDF8, AccessoryKind.CROWN),
    FANTASY("Fantasy Mage", 0xFF4C1D95, 0xFF22D3EE, 0xFFA855F7, AccessoryKind.STAFF),
    ORIGINAL_HERO("Original Hero", 0xFF4338CA, 0xFF22D3EE, 0xFFEC4899, AccessoryKind.CAPE)
}

enum class AccessoryKind(val label: String) {
    NONE("None"),
    TURBAN("Turban"),
    CAP("Cap / Helmet"),
    CROWN("Crown"),
    CAPE("Cape"),
    BACKPACK("Backpack"),
    STAFF("Staff"),
    GLASSES("Visor / Glasses")
}

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    MP4("MP4 Video", "mp4", "video/mp4"),
    IMAGE_SEQUENCE("Image Sequence (ZIP)", "zip", "application/zip"),
    GLB("GLB (glTF 2.0)", "glb", "model/gltf-binary"),
    OBJ("OBJ + MTL", "obj", "text/plain"),
    FBX("FBX (Blender)", "fbx", "application/octet-stream"),
    STL("STL (3D Print)", "stl", "model/stl"),
    PLY("PLY Mesh", "ply", "application/octet-stream"),
    DAE("DAE (Collada)", "dae", "model/vnd.collada+xml")
}

enum class ImageSequenceCodec(val label: String, val extension: String) {
    JPEG("JPEG", "jpg"),
    WEBP("WebP", "webp"),
    PNG("PNG", "png")
}

enum class PbrChannelSlot(val label: String) {
    ALBEDO("Albedo"),
    METALLIC("Metallic"),
    ROUGHNESS("Roughness"),
    NORMAL("Normal"),
    REFLECTION("Reflection")
}

enum class BackdropPreset(
    val label: String,
    val zenithHex: Long,
    val horizonHex: Long,
    val groundHex: Long,
    val sunColorHex: Long
) {
    STUDIO_DARK("Studio Dark", 0xFF28282B, 0xFF323235, 0xFF262629, 0xFFFFFBF2),
    VILLAGE_SUNSET("Village Sunset", 0xFF432357, 0xFFF59E0B, 0xFF5C3A21, 0xFFFDE68A),
    TWILIGHT_CITY("Twilight City", 0xFF182952, 0xFF3B66A8, 0xFF1B2A44, 0xFFE0F2FE),
    FOREST_MEADOW("Forest Meadow", 0xFF2563EB, 0xFF93C5FD, 0xFF2D5A36, 0xFFFFFBE0),
    CYBER_NEON("Cyber Runway", 0xFF110A2E, 0xFF4C1D95, 0xFF14182E, 0xFFCFFAFE),
    ROYAL_COURTYARD("Royal Castle", 0xFF26235C, 0xFF9A3E1D, 0xFF36363D, 0xFFFED7AA),
    DESERT_DUNES("Desert Dunes", 0xFF1D4ED8, 0xFFFDBA74, 0xFFB45309, 0xFFFEF3C7),
    SPACE_ARENA("Starlight Space", 0xFF0E1733, 0xFF243B6B, 0xFF131D38, 0xFFE0F2FE)
}

enum class SkinPreset(
    val label: String,
    val defaultRoughness: Float,
    val defaultMetallic: Float,
    val defaultSubsurface: Float
) {
    NONE("None (Solid)", 0.45f, 0.12f, 0.0f),
    NATURAL_SKIN("Warm Skin", 0.52f, 0.02f, 0.55f),
    STYLIZED_PORCELAIN("Stylized Skin", 0.40f, 0.04f, 0.48f),
    DENIM_STREETWEAR("Street Denim", 0.78f, 0.02f, 0.05f),
    TITANIUM_ARMOR("Brushed Armor", 0.24f, 0.85f, 0.0f),
    CARBON_FIBER("Carbon Fiber", 0.34f, 0.45f, 0.0f),
    CYBER_CIRCUIT("Cyber Grid", 0.28f, 0.60f, 0.0f),
    ROYAL_BROCADE("Gold Brocade", 0.42f, 0.38f, 0.08f),
    WARM_WOOD("Carved Wood", 0.70f, 0.02f, 0.05f),
    UV_CHECKER("UV Checker", 0.50f, 0.05f, 0.0f)
}

enum class IkLimb(
    val label: String,
    val shortLabel: String,
    val upperBoneId: String,
    val lowerBoneId: String,
    val poleHint: Vec3,
    val handleColorHex: Long
) {
    LEFT_HAND("Left Hand IK", "L Hand", "l_upper_arm", "l_forearm", Vec3(-0.35f, 0f, -1f), 0xFF22D3EE),
    RIGHT_HAND("Right Hand IK", "R Hand", "r_upper_arm", "r_forearm", Vec3(0.35f, 0f, -1f), 0xFF22D3EE),
    LEFT_FOOT("Left Foot IK", "L Foot", "l_thigh", "l_shin", Vec3(-0.15f, 0f, 1f), 0xFFF59E0B),
    RIGHT_FOOT("Right Foot IK", "R Foot", "r_thigh", "r_shin", Vec3(0.15f, 0f, 1f), 0xFFF59E0B)
}

enum class VideoCodec(val label: String, val shortLabel: String) {
    AUTO("Auto Pro (H.265 / H.264)", "Auto Pro"),
    H264_HIGH("H.264 High Pro", "H.264 High"),
    HEVC_H265("H.265 HEVC (4K Ultra)", "H.265 4K")
}

enum class RenderAlgorithmMode(
    val label: String,
    val shortLabel: String,
    val maxSupersample: Float,
    val defaultSharpness: Float,
    val defaultDetailClarity: Float,
    val shadowMapTarget: Int,
    val cinemaToneDefault: Boolean
) {
    BALANCED("Balanced HD", "Balanced", 1.5f, 0.42f, 0.30f, 2048, false),
    CINEMA_PRO("Pro Sharp (4K SSAA)", "Pro Sharp", 2.0f, 0.62f, 0.48f, 2048, true),
    ULTRA_MASTER("Master 4K Ultra", "4K Master", 2.0f, 0.74f, 0.62f, 4096, true)
}

enum class RenderQuality(
    val label: String,
    val bitrateMbps: Int,
    val jpegQuality: Int,
    val supersampleScale: Float = 1.25f,
    val sharpness: Float = 0.48f
) {
    LOW("HD Standard (14 Mbps)", 14, 88, 1.25f, 0.36f),
    MEDIUM("HD Fine (24 Mbps)", 24, 94, 1.5f, 0.48f),
    HIGH("Full HD Pro (40 Mbps)", 40, 98, 2.0f, 0.62f),
    ULTRA("4K Master (68 Mbps)", 68, 100, 2.0f, 0.74f)
}

enum class ExportResolution(val label: String, val width: Int, val height: Int) {
    SD_480("480p (854×480)", 854, 480),
    HD_720("720p (1280×720)", 1280, 720),
    FHD_1080("1080p (1920×1080)", 1920, 1080),
    QHD_1440("2K (2560×1440)", 2560, 1440),
    UHD_4K("4K (3840×2160)", 3840, 2160),
    REEL_1080("9:16 (1080×1920)", 1080, 1920),
    SQUARE_1080("1:1 (1080×1080)", 1080, 1080)
}

@Immutable
data class Transform3D(
    val position: Vec3 = Vec3.ZERO,
    val rotation: Vec3 = Vec3.ZERO, // Euler XYZ in degrees
    val scale: Vec3 = Vec3.ONE
) {
    fun toMatrix(): FloatArray = Math3D.createTrsMatrix(position, rotation, scale)
}

enum class FlipbookLoopMode(val label: String) {
    LOOP("Loop"),
    PING_PONG("Ping-Pong"),
    ONCE("Once");

    companion object {
        fun fromString(raw: String): FlipbookLoopMode = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "PING_PONG", "PINGPONG", "BOUNCE" -> PING_PONG
            "ONCE", "CLAMP", "PLAY_ONCE" -> ONCE
            else -> LOOP
        }
    }
}

enum class TurnaroundPlaneSlot(val label: String) {
    FRONT("Front"),
    SIDE("Side"),
    BACK("Back"),
    TOP("Top")
}

@Immutable
data class TurnaroundPlaneConfig(
    val slot: TurnaroundPlaneSlot,
    val imagePath: String? = null,
    val opacity: Float = 0.55f,
    val scale: Float = 2.4f,
    val visible: Boolean = true
)

@Immutable
data class MaterialData(
    val name: String = "Studio Material",
    val baseColor: Long = 0xFF6366F1,
    val roughness: Float = 0.45f,
    val metallic: Float = 0.15f,
    val opacity: Float = 1.0f,
    val emissionColor: Long = 0xFF000000,
    val emissionStrength: Float = 0.0f,
    val texturePath: String? = null,
    val metallicMapPath: String? = null,
    val roughnessMapPath: String? = null,
    val normalMapPath: String? = null,
    val reflectionMapPath: String? = null,
    val heightMapPath: String? = null,
    val emissiveMaskPath: String? = null,
    val emissiveIntensity: Float = 0.0f,
    val flipbookRows: Int = 1,
    val flipbookCols: Int = 1,
    val flipbookFps: Float = 12.0f,
    val flipbookLoopMode: FlipbookLoopMode = FlipbookLoopMode.LOOP,
    val alphaCutoutEnabled: Boolean = false,
    val alphaCutoff: Float = 0.5f,
    val doubleSided: Boolean = false,
    val normalStrength: Float = 1.0f,
    val uvScale: Float = 1.0f,
    val subsurface: Float = 0.0f,
    val skinPreset: String? = null,
    val shaderStyle: String = "PBR",
    val pixelBlend: Boolean = true,
    val cullMode: CullMode = CullMode.AUTO,
    val unlit: Boolean = false,
    val smoothnessAngle: Float = 30f,
    val wetness: Float = 0.0f,
    val toonSteps: Int = 3,
    val toonOutlineWidth: Float = 0.015f,
    val toonRimStrength: Float = 0.4f,
    val smoothFaceNormals: Boolean = false,
    val proceduralPbrType: ProceduralPbrType = ProceduralPbrType.NONE,
    val proceduralPbrScale: Float = 1.0f,
    val proceduralBumpStrength: Float = 0.0f,
    val proceduralWear: Float = 0.0f,
    val proceduralTintColor: Long = 0xFFFFFFFF,
    val sssColor: Long = 0xFFFF6B4A,
    val clearcoat: Float = 0.0f,
    val clearcoatRoughness: Float = 0.1f,
    val aoStrength: Float = 0.35f,
    val vaultMaterialId: String? = null,
    val proceduralSecondaryColor: Long = 0xFF888888,
    val proceduralPatternId: Int = 0,
    val proceduralWeaveFreq: Float = 1.0f,
    val proceduralAnisotropy: Float = 0.0f,
    val ior: Float = 1.45f,
    val reflectionStrength: Float = 0.0f,
    val refractionTintColor: Long = 0xFFBAE6FD,
    val rippleStrength: Float = 0.0f,
    val vfxErosion: VfxErosionConfig = VfxErosionConfig()
) {
    fun effectiveProceduralPatternId(): Int =
        if (proceduralPatternId > 0) proceduralPatternId else proceduralPbrType.shaderId

    val usesBakedPbrMaps: Boolean
        get() = !vaultMaterialId.isNullOrBlank() ||
            proceduralPatternId > 0 ||
            proceduralPbrType != ProceduralPbrType.NONE

    val hasFlipbookAnimation: Boolean
        get() = (flipbookRows.coerceIn(1, 16) * flipbookCols.coerceIn(1, 16)) > 1
}

@Immutable
data class SpringBoneConfig(
    val boneName: String,
    val stiffness: Float = 0.45f,
    val damping: Float = 0.25f,
    val gravity: Float = 0.3f
)

/**
 * Lightweight analytical capsule body collider tightly fitted to a character skeleton bone
 * for penetration-free VBD+DAT character cloth and dynamic helper bone chain collision.
 */
@Immutable
data class BodyColliderCapsule(
    val boneId: String,
    val localStart: Vec3 = Vec3.ZERO,
    val localEnd: Vec3 = Vec3(0f, 0.3f, 0f),
    val radius: Float = 0.08f,
    val padding: Float = 0.015f
)

/**
 * Per-bone dynamic helper chain configuration (e.g., hair ribbons, scarf tails, straps, bows)
 * with Swing/Twist cone limits, root-to-tip mass taper, damping, and return strength.
 * The parent attachment bone remains strictly Kinematic while child chain bones simulate.
 */
@Immutable
data class PhysicsBoneChainConfig(
    val chainName: String,
    val parentBoneId: String,
    val boneIds: List<String> = emptyList(),
    val swingLimitDeg: Float = 45.0f,
    val twistLimitDeg: Float = 25.0f,
    val rootMass: Float = 3.0f,
    val tipMass: Float = 1.0f,
    val damping: Float = 0.35f,
    val returnStrength: Float = 0.45f,
    val gravityScale: Float = 1.0f,
    val enabled: Boolean = true
)

/**
 * Modular limb assembly types supported by the offline Modular Rig Builder.
 */
enum class ModularLimbType(val label: String, val shortLabel: String) {
    ARM("Arm (4-Seg)", "+Arm"),
    LEG_2BONE("2-Bone Leg", "+2B Leg"),
    LEG_3BONE("3-Bone Animal Leg", "+3B Leg"),
    WING("Wing + Feathers", "+Wing"),
    NECK("Multi-Bone Neck", "+Neck"),
    TAIL("Tail Chain", "+Tail"),
    EAR_CHAIN("Ear / Ribbon Chain", "+Ear"),
    HEAD("Extra Head", "+Head");

    companion object {
        fun fromString(raw: String): ModularLimbType {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "ARM", "ARMS", "HAND" -> ARM
                "LEG_2BONE", "LEG2", "LEG", "BIPED_LEG", "HUMAN_LEG" -> LEG_2BONE
                "LEG_3BONE", "LEG3", "QUADRUPED_LEG", "ANIMAL_LEG", "HIND_LEG", "PAW_LEG" -> LEG_3BONE
                "WING", "WINGS", "FEATHER_WING" -> WING
                "NECK", "LONG_NECK", "SPINE_NECK" -> NECK
                "TAIL", "TAIL_CHAIN" -> TAIL
                "EAR_CHAIN", "EAR", "EARS", "HORN", "ANTENNA", "RIBBON" -> EAR_CHAIN
                "HEAD", "EXTRA_HEAD" -> HEAD
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: ARM
            }
        }
    }
}

/**
 * 6-Pin Smart Anatomical Landmark set stored in mesh-local coordinates for repeatable
 * mirrored skeleton fitting and non-destructive Reference Edit -> Match & Rebuild Rig.
 */
@Immutable
data class RigLandmarkSet(
    val chin: Vec3 = Vec3(0f, 1.50f, 0f),
    val neck: Vec3 = Vec3(0f, 1.42f, 0f),
    val shoulder: Vec3 = Vec3(-0.22f, 1.38f, 0f),
    val wrist: Vec3 = Vec3(-0.62f, 0.96f, 0f),
    val hip: Vec3 = Vec3(0f, 0.90f, 0f),
    val ankle: Vec3 = Vec3(-0.14f, 0.10f, 0f),
    val mirror: Boolean = true,
    val active: Boolean = false
)

/**
 * Toggleable lightweight facial sub-rig configuration with calibrated Smart Blink (0.0..1.0).
 */
@Immutable
data class FacialRigState(
    val enabled: Boolean = false,
    val blinkValue: Float = 0.0f
)

enum class FacialExpressionPreset(val label: String) {
    NEUTRAL("Neutral"),
    SMILE("Smile"),
    ANGRY("Angry"),
    SURPRISED("Surprised"),
    BLINK("Blink"),
    WINK("Wink");

    companion object {
        fun fromString(raw: String): FacialExpressionPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "SMILE", "HAPPY", "JOY", "GRIN" -> SMILE
            "ANGRY", "MAD", "FURIOUS", "HEROIC" -> ANGRY
            "SURPRISED", "SHOCKED", "AMAZED", "EXCITED" -> SURPRISED
            "BLINK", "SLEEP", "CLOSED" -> BLINK
            "WINK" -> WINK
            else -> NEUTRAL
        }
    }
}

@Immutable
data class FacialExpressionConfig(
    val preset: FacialExpressionPreset = FacialExpressionPreset.NEUTRAL,
    val weight: Float = 1.0f,
    val autoBlink: Boolean = true
)

@Immutable
data class MeshData(
    val vertices: FloatArray, // x,y,z per vertex
    val normals: FloatArray,  // nx,ny,nz per vertex
    val uvs: FloatArray,      // u,v per vertex
    val indices: IntArray,    // triangles (3 ints per face)
    val jointIndices: IntArray = IntArray(vertices.size / 3 * 4) { 0 },
    val jointWeights: FloatArray = FloatArray(vertices.size / 3 * 4) { idx -> if (idx % 4 == 0) 1f else 0f },
    val colors: FloatArray = FloatArray(vertices.size) { 1f }, // r,g,b per vertex
    val useVertexColors: Boolean = false,
    val version: Long = System.nanoTime()
) {
    val vertexCount: Int get() = vertices.size / 3
    val triangleCount: Int get() = indices.size / 3

    fun computeLocalBounds(): Aabb3D {
        if (vertexCount == 0) return Aabb3D(Vec3(-0.5f, -0.5f, -0.5f), Vec3(0.5f, 0.5f, 0.5f))
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vertexCount) {
            val x = vertices[i * 3]
            val y = vertices[i * 3 + 1]
            val z = vertices[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        return Aabb3D(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
    }

    fun bumpVersion(): MeshData = copy(version = System.nanoTime())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeshData) return false
        return version == other.version && vertices.size == other.vertices.size && indices.size == other.indices.size
    }

    override fun hashCode(): Int = version.hashCode()
}

@Immutable
data class BoneNode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentId: String? = null,
    val localOffset: Vec3 = Vec3.ZERO, // Offset from parent head (or root origin)
    val length: Float = 0.45f,
    val poseRotation: Vec3 = Vec3.ZERO, // Local Euler XYZ rotation in degrees
    val tailOffset: Vec3? = null // Optional explicit 3D tail direction vector for multi-species rigs
)

@Immutable
data class SkeletonData(
    val bones: List<BoneNode> = emptyList()
) {
    companion object {
        const val MAX_BONES = 128
        private val DOWNWARD_BONES = setOf(
            "l_upper_arm", "l_forearm", "r_upper_arm", "r_forearm",
            "l_thigh", "l_shin", "r_thigh", "r_shin"
        )
    }

    fun boneTailLocalOffset(bone: BoneNode): Vec3 =
        bone.tailOffset ?: if (bone.id in DOWNWARD_BONES) Vec3(0f, -bone.length, 0f) else Vec3(0f, bone.length, 0f)

    /**
     * Resolves a bone by exact ID, case-insensitive ID, exact Name, or case-insensitive Name
     * (also tolerant of spaces/underscores so "RightHand", "right_hand", and "Right Hand" all match).
     */
    fun findBone(nameOrId: String): BoneNode? {
        val raw = nameOrId.trim()
        if (raw.isEmpty()) return null
        bones.firstOrNull { it.id == raw }?.let { return it }
        bones.firstOrNull { it.id.equals(raw, ignoreCase = true) }?.let { return it }
        bones.firstOrNull { it.name.equals(raw, ignoreCase = true) }?.let { return it }
        val norm = raw.lowercase().replace("_", "").replace(" ", "").replace("-", "")
        return bones.firstOrNull {
            it.id.lowercase().replace("_", "").replace(" ", "").replace("-", "") == norm ||
                it.name.lowercase().replace("_", "").replace(" ", "").replace("-", "") == norm
        }
    }

    fun computeWorldJointPositions(poseOverrides: Map<String, Vec3> = emptyMap()): Map<String, Pair<Vec3, Vec3>> {
        val worldMatrices = computeBoneWorldMatrices(poseOverrides)
        val result = mutableMapOf<String, Pair<Vec3, Vec3>>()
        for (bone in bones) {
            val mat = worldMatrices[bone.id] ?: Math3D.identity()
            val head = Math3D.transformPoint(mat, Vec3.ZERO)
            val tail = Math3D.transformPoint(mat, boneTailLocalOffset(bone))
            result[bone.id] = head to tail
        }
        return result
    }

    fun computeBoneWorldMatrices(poseOverrides: Map<String, Vec3> = emptyMap()): Map<String, FloatArray> {
        val cache = LinkedHashMap<String, FloatArray>()
        val byId = bones.associateBy { it.id }
        val visiting = HashSet<String>()

        fun eval(bone: BoneNode): FloatArray {
            cache[bone.id]?.let { return it }
            if (!visiting.add(bone.id)) return Math3D.identity()
            val rot = poseOverrides[bone.id] ?: bone.poseRotation
            val local = Math3D.createTrsMatrix(bone.localOffset, rot, Vec3.ONE)
            val parent = bone.parentId?.takeIf { it != bone.id }?.let { byId[it] }
            val world = if (parent != null) Math3D.multiply(eval(parent), local) else local
            visiting.remove(bone.id)
            cache[bone.id] = world
            return world
        }
        bones.forEach { eval(it) }
        return cache
    }

    fun computeSkinningPalette(poseOverrides: Map<String, Vec3> = emptyMap()): FloatArray =
        NativeTurboBatchBridge.evaluateSkeletonBatch(
            skeleton = this,
            poseOverrides = poseOverrides,
            packDualQuat = false
        )

    fun computeDualQuatPalette(poseOverrides: Map<String, Vec3> = emptyMap()): FloatArray =
        NativeTurboBatchBridge.evaluateSkeletonBatch(
            skeleton = this,
            poseOverrides = poseOverrides,
            packDualQuat = true
        )
}

enum class RigWizardStep(val stepNumber: Int, val label: String, val shortLabel: String) {
    SELECT(1, "Select", "1. Select"),
    RIG_BODY(2, "Rig Body", "2. Body"),
    RIG_HAND(3, "Rig Hand", "3. Hand"),
    CALIBRATE(4, "Calibrate", "4. Calibrate"),
    WEIGHT_PAINT(5, "Weight Paint", "5. Paint"),
    ANIMATE(6, "Animate", "6. Animate")
}

enum class JointPlacementMode(val label: String) {
    MIDPOINT("Midpoint"),
    FRONT_PART("Front Part");

    companion object {
        fun fromString(raw: String): JointPlacementMode {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "FRONT", "FRONT_PART", "SURFACE", "FRONT_SURFACE" -> FRONT_PART
                else -> MIDPOINT
            }
        }
    }
}

enum class PoseOffsetBodyPart(
    val label: String,
    val leftBoneIds: List<String>,
    val rightBoneIds: List<String>,
    val centerBoneIds: List<String>
) {
    SHOULDERS("Shoulders", listOf("l_shoulder"), listOf("r_shoulder"), emptyList()),
    UPPER_ARMS("UpperArms", listOf("l_upper_arm", "left_arm"), listOf("r_upper_arm", "right_arm"), emptyList()),
    FOREARMS("Forearms", listOf("l_forearm", "left_forearm"), listOf("r_forearm", "right_forearm"), emptyList()),
    HANDS("Hands", listOf("l_hand", "left_hand"), listOf("r_hand", "right_hand"), emptyList()),
    HIPS("Hips", emptyList(), emptyList(), listOf("pelvis", "hips", "root")),
    LEGS("Legs", listOf("l_thigh", "l_shin", "left_leg"), listOf("r_thigh", "r_shin", "right_leg"), emptyList()),
    FEET("Feet", listOf("l_foot", "left_foot"), listOf("r_foot", "right_foot"), emptyList());

    companion object {
        fun fromString(raw: String): PoseOffsetBodyPart {
            val clean = raw.trim().lowercase().replace("_", "").replace(" ", "").replace("-", "")
            return when (clean) {
                "shoulder", "shoulders", "clavicle", "clavicles" -> SHOULDERS
                "upperarm", "upperarms", "arm", "arms" -> UPPER_ARMS
                "forearm", "forearms", "lowerarm", "lowerarms", "elbow", "elbows" -> FOREARMS
                "hand", "hands", "wrist", "wrists" -> HANDS
                "hip", "hips", "pelvis", "root" -> HIPS
                "leg", "legs", "thigh", "thighs", "knee", "knees" -> LEGS
                "foot", "feet", "ankle", "ankles" -> FEET
                else -> UPPER_ARMS
            }
        }
    }
}

enum class CalibratePreviewMotion(val label: String, val presetId: String) {
    IDLE("Idle", "idle_breathe"),
    WALK("Walk", "walk_cycle"),
    A_POSE("A-Pose", "a_pose"),
    T_POSE("T-Pose", "t_pose"),
    ACTION("Action", "hero_action")
}

enum class WeightPaintBrush(val label: String) {
    DRAW("Draw"),
    SUBTRACT("Subtract"),
    BLUR("Blur"),
    SMEAR("Smear"),
    GRADIENT("Gradient");

    companion object {
        fun fromString(raw: String): WeightPaintBrush {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "DRAW", "ADD", "PAINT", "SET" -> DRAW
                "SUBTRACT", "ERASE", "REMOVE", "SUB" -> SUBTRACT
                "BLUR", "SMOOTH", "AVERAGE" -> BLUR
                "SMEAR", "SMUDGE", "DRAG" -> SMEAR
                "GRADIENT", "RAMP", "BLEND" -> GRADIENT
                else -> DRAW
            }
        }
    }
}

@Immutable
data class WeightPaintConfig(
    val enabled: Boolean = false,
    val brush: WeightPaintBrush = WeightPaintBrush.DRAW,
    val radius: Float = 0.16f,
    val strength: Float = 0.55f,
    val targetWeight: Float = 1.0f,
    val autoNormalize: Boolean = true,
    val symmetry: Boolean = true,
    val activeBoneId: String? = null
)

enum class TexturePaintBrush(val label: String) {
    BRUSH("Brush"),
    BLUR("Blur"),
    SMEAR("Smear"),
    CLONE("Clone"),
    FILL("Fill"),
    MASK("Mask");

    companion object {
        fun fromString(raw: String): TexturePaintBrush = when (
            raw.trim().uppercase().replace(" ", "_").replace("-", "_")
        ) {
            "BLUR", "SOFTEN", "SMOOTH" -> BLUR
            "SMEAR", "SMUDGE", "DRAG" -> SMEAR
            "CLONE", "STAMP" -> CLONE
            "FILL", "BUCKET", "FLOOD" -> FILL
            "MASK", "PROTECT", "STENCIL" -> MASK
            else -> BRUSH
        }
    }
}

@Immutable
data class TexturePaintConfig(
    val enabled: Boolean = false,
    val brush: TexturePaintBrush = TexturePaintBrush.BRUSH,
    val colorHex: Long = 0xFF38BDF8,
    val radius: Float = 0.14f,
    val strength: Float = 0.85f,
    val hardness: Float = 0.65f,
    val mirrorX: Boolean = true,
    val resolution: Int = 512,
    val cloneAnchorU: Float = 0.5f,
    val cloneAnchorV: Float = 0.5f,
    val hasCloneAnchor: Boolean = false
)

enum class ProportionalFalloff(val label: String) {
    SMOOTH("Smooth"),
    SPHERE("Sphere"),
    SHARP("Sharp"),
    LINEAR("Linear");

    companion object {
        fun fromString(raw: String): ProportionalFalloff = when (
            raw.trim().uppercase().replace(" ", "_").replace("-", "_")
        ) {
            "SPHERE", "SPHERICAL", "DOME" -> SPHERE
            "SHARP", "SPIKE", "PINCH" -> SHARP
            "LINEAR", "CONE", "FLAT" -> LINEAR
            else -> SMOOTH
        }
    }
}

@Immutable
data class ProportionalEditConfig(
    val enabled: Boolean = false,
    val radius: Float = 0.35f,
    val falloff: ProportionalFalloff = ProportionalFalloff.SMOOTH,
    val connectedOnly: Boolean = false,
    val mirrorX: Boolean = false
)

enum class TransformOrientation(val label: String) {
    GLOBAL("Global"),
    LOCAL("Local"),
    VIEW("View");

    companion object {
        fun fromString(raw: String): TransformOrientation = when (
            raw.trim().uppercase().replace(" ", "_").replace("-", "_")
        ) {
            "LOCAL", "OBJECT" -> LOCAL
            "VIEW", "CAMERA", "SCREEN" -> VIEW
            else -> GLOBAL
        }
    }
}

enum class MeshEditOpKind(val label: String) {
    EXTRUDE("Extrude"),
    INSET("Inset"),
    BEVEL("Bevel"),
    LOOP_CUT("Loop Cut"),
    SMOOTH("Smooth");

    companion object {
        fun fromString(raw: String): MeshEditOpKind = when (
            raw.trim().uppercase().replace(" ", "_").replace("-", "_")
        ) {
            "INSET", "INSET_FACE" -> INSET
            "BEVEL", "CHAMFER" -> BEVEL
            "LOOP_CUT", "LOOPCUT", "CUT", "RING_CUT", "BISECT" -> LOOP_CUT
            "SMOOTH", "RELAX", "TAUBIN", "LAPLACIAN" -> SMOOTH
            else -> EXTRUDE
        }
    }
}

@Immutable
data class UvPackStats(
    val coveragePercent: Float = 0f,
    val chartCount: Int = 0,
    val resolution: Int = 1024,
    val paddingPx: Int = 8,
    val preRotateDeg: Int = 90,
    val elapsedMs: Float = 0f
)

@Immutable
data class LightData(
    val lightType: LightType = LightType.POINT,
    val color: Long = 0xFFFFFFFF,
    val intensity: Float = 1.4f,
    val range: Float = 16f,
    val castShadows: Boolean = true,
    val spotInnerDeg: Float = 22f,
    val spotOuterDeg: Float = 38f,
    val lightMask: Int = LightMasks.ALL
)

enum class CameraShakePreset(val label: String) {
    NONE("Off"),
    HANDHELD("Handheld"),
    IMPACT("Impact"),
    EARTHQUAKE("Earthquake")
}

@Immutable
data class CameraData(
    val fov: Float = 45f,
    val nearClip: Float = 0.1f,
    val farClip: Float = 120f,
    val isActive: Boolean = true,
    val lookAtTargetNodeId: String? = null,
    val lookAtHeightOffset: Float = 1.15f,
    val followTargetOffset: Boolean = false,
    val shakePreset: CameraShakePreset = CameraShakePreset.NONE,
    val shakeIntensity: Float = 0.0f,
    val shakeFrequency: Float = 6.0f,
    val dutchRollDeg: Float = 0.0f
)

@Immutable
data class SceneNode(
    val id: String = UUID.randomUUID().toString(),
    val parentId: String? = null,
    val parentBoneId: String? = null,
    val name: String,
    val nodeType: NodeType,
    val primitiveKind: PrimitiveKind = PrimitiveKind.CUSTOM,
    val transform: Transform3D = Transform3D(),
    val pivotOffset: Vec3 = Vec3.ZERO,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val mesh: MeshData? = null,
    val material: MaterialData = MaterialData(),
    val skeleton: SkeletonData? = null,
    val light: LightData? = null,
    val camera: CameraData? = null,
    val textData: Text3DData? = null,
    val mediaPlane: MediaPlaneData? = null,
    val physics: PhysicsBodyData? = null,
    val cloth: ClothSimConfig? = null,
    val categoryTag: String = CharacterCategory.CUSTOM.name,
    val sourceFormat: String? = null,
    val layerName: String = "Default",
    val sharedMeshId: String? = null,
    val castShadow: Boolean = true,
    val lightMask: Int = LightMasks.ALL,
    val landscapeConfig: LandscapeConfig? = null,
    val cloudConfig: CloudClusterConfig? = null,
    val lightBeam: LightBeamData? = null,
    val ambientParticles: AmbientParticleData? = null,
    val proceduralMotion: ProceduralMotionConfig = ProceduralMotionConfig(),
    val cullDistance: Float = 0f,
    val attachedToNodeId: String? = null,
    val attachedBoneName: String? = null,
    val socketOffsetPos: Vec3 = Vec3.ZERO,
    val socketOffsetRot: Vec3 = Vec3.ZERO,
    val useDualQuaternionSkinning: Boolean = true,
    val isWaterSurface: Boolean = false,
    val waterWaveSpeed: Float = 1.0f,
    val waterWaveHeight: Float = 0.08f,
    val waterDeepColor: Int = 0xFF0E4D64.toInt(),
    val waterShallowColor: Int = 0xFF2FA4B8.toInt(),
    val locomotionConfig: LocomotionConfig? = null,
    val springBones: List<SpringBoneConfig> = emptyList(),
    val facialExpression: FacialExpressionConfig? = null,
    val bodyColliders: List<BodyColliderCapsule> = emptyList(),
    val bodyColliderPadding: Float = 0.015f,
    val physicsChains: List<PhysicsBoneChainConfig> = emptyList(),
    val rigLandmarks: RigLandmarkSet? = null,
    val facialRig: FacialRigState = FacialRigState(),
    val referenceEditMode: Boolean = false,
    val threeBoneIkInfluence: Float = 0.75f,
    val handFingerCount: Int = 0,
    val thumbAngleDeg: Float = 35f,
    val poseOffsets: Map<String, Vec3> = emptyMap(),
    val weightHeatmapEnabled: Boolean = false,
    val weightHeatmapBoneId: String? = null,
    val renderEnabled: Boolean = true,
    val paintedTexturePath: String? = null,
    val bakedNormalMapPath: String? = null,
    val bakedAoMapPath: String? = null,
    val bakedAlbedoMapPath: String? = null,
    val uvPackStats: UvPackStats? = null,
    val lodDistance: Float = 0f,
    val proxyMesh: MeshData? = null
)

enum class KeyframeEasingPreset(
    val label: String,
    val outX: Float,
    val outY: Float,
    val inX: Float,
    val inY: Float
) {
    LINEAR("Linear", 0.0f, 0.0f, 1.0f, 1.0f),
    EASE_IN("Ease In", 0.42f, 0.0f, 1.0f, 1.0f),
    EASE_OUT("Ease Out", 0.0f, 0.0f, 0.58f, 1.0f),
    EASE_IN_OUT("Ease In/Out", 0.42f, 0.0f, 0.58f, 1.0f),
    OVERSHOOT("Overshoot", 0.34f, 1.56f, 0.64f, 1.0f),
    BOUNCE("Bounce", 0.25f, 0.0f, 0.75f, 1.0f),
    STEP("Step", 0.0f, 0.0f, 1.0f, 1.0f),
    CUSTOM("Custom", 0.42f, 0.0f, 0.58f, 1.0f);

    companion object {
        fun fromString(raw: String): KeyframeEasingPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_').replace('/', '_')
        ) {
            "LINEAR" -> LINEAR
            "EASE_IN", "EASEIN", "IN" -> EASE_IN
            "EASE_OUT", "EASEOUT", "OUT" -> EASE_OUT
            "EASE_IN_OUT", "EASEINOUT", "SMOOTH", "EASE" -> EASE_IN_OUT
            "OVERSHOOT", "BACK" -> OVERSHOOT
            "BOUNCE" -> BOUNCE
            "STEP", "CONSTANT", "HOLD" -> STEP
            "CUSTOM", "BEZIER" -> CUSTOM
            else -> EASE_IN_OUT
        }
    }
}

@Immutable
data class OnionSkinConfig(
    val enabled: Boolean = false,
    val prevFrames: Int = 2,
    val nextFrames: Int = 2,
    val opacity: Float = 0.30f,
    val frameStep: Int = 1
) {
    fun clamped(): OnionSkinConfig = copy(
        prevFrames = prevFrames.coerceIn(0, 6),
        nextFrames = nextFrames.coerceIn(0, 6),
        opacity = opacity.coerceIn(0.05f, 0.85f),
        frameStep = frameStep.coerceIn(1, 12)
    )
}

@Immutable
data class VfxErosionConfig(
    val enabled: Boolean = false,
    val bands: Int = 3,
    val erosion: Float = 0.45f,
    val scrollSpeed: Float = 1.8f,
    val edgeHardness: Float = 0.85f,
    val coreColorHex: Long = 0xFFFFFFFFL,
    val midColorHex: Long = 0xFF38BDF8L,
    val deepColorHex: Long = 0xFF0C4A6EL,
    val dissolveStart: Float = 0.65f,
    val phaseStartFrame: Int = 0,
    val phaseEndFrame: Int = 60
) {
    fun clamped(): VfxErosionConfig = copy(
        bands = bands.coerceIn(2, 4),
        erosion = erosion.coerceIn(0f, 1f),
        scrollSpeed = scrollSpeed.coerceIn(0f, 8f),
        edgeHardness = edgeHardness.coerceIn(0.1f, 1f),
        dissolveStart = dissolveStart.coerceIn(0.1f, 0.95f),
        phaseStartFrame = phaseStartFrame.coerceAtLeast(0),
        phaseEndFrame = maxOf(phaseStartFrame + 1, phaseEndFrame)
    )
}

@Immutable
data class ImpactFrameEvent(
    val triggerFrame: Int,
    val dimFrames: Int = 1,
    val flashFrames: Int = 2,
    val hitScreenX: Float = 0.5f,
    val hitScreenY: Float = 0.5f,
    val radialLines: Boolean = true,
    val safeMode: Boolean = false
) {
    fun clamped(): ImpactFrameEvent = copy(
        triggerFrame = triggerFrame.coerceAtLeast(0),
        dimFrames = dimFrames.coerceIn(0, 2),
        flashFrames = flashFrames.coerceIn(0, 4),
        hitScreenX = hitScreenX.coerceIn(0f, 1f),
        hitScreenY = hitScreenY.coerceIn(0f, 1f)
    )
}

enum class VfxParticlePreset(val label: String, val presetId: Int) {
    FIRE("Fire", 0),
    SMOKE("Smoke", 1),
    SPARKS("Sparks", 2),
    RAIN("Rain", 3),
    SNOW("Snow", 4),
    MAGIC("Magic", 5),
    STREAKS("Streaks", 6),
    SHOCKWAVE_RING("Shockwave Ring", 7),
    DEBRIS_ROCKS("Debris Rocks", 8),
    LOOSE_WISPS("Loose Wisps", 9);

    companion object {
        fun fromString(raw: String): VfxParticlePreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "SMOKE", "STEAM", "FOG" -> SMOKE
            "SPARKS", "SPARK", "EMBERS" -> SPARKS
            "RAIN", "STORM" -> RAIN
            "SNOW", "BLIZZARD" -> SNOW
            "MAGIC", "PORTAL", "AURA", "STARDUST" -> MAGIC
            "STREAKS", "STREAK", "SPEED_LINES", "RADIAL_STREAKS" -> STREAKS
            "SHOCKWAVE_RING", "SHOCKWAVE", "RING", "PULSE_RING" -> SHOCKWAVE_RING
            "DEBRIS_ROCKS", "DEBRIS", "ROCKS", "SHARDS" -> DEBRIS_ROCKS
            "LOOSE_WISPS", "WISPS", "WISP", "TRAILS" -> LOOSE_WISPS
            else -> FIRE
        }
    }
}

@Immutable
data class VfxEmitterConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "VFX Emitter",
    val preset: VfxParticlePreset = VfxParticlePreset.FIRE,
    val position: Vec3 = Vec3.ZERO,
    val radius: Float = 0.45f,
    val count: Int = 400,
    val scale: Float = 1.0f,
    val seed: Int = 42,
    val enabled: Boolean = true
) {
    fun clamped(): VfxEmitterConfig = copy(
        radius = radius.coerceIn(0.05f, 20f),
        count = count.coerceIn(1, MAX_PARTICLES),
        scale = scale.coerceIn(0.1f, 5f)
    )

    companion object {
        const val MAX_PARTICLES = 2_000
    }
}

@Immutable
data class Keyframe(
    val id: String = UUID.randomUUID().toString(),
    val targetNodeId: String,
    val targetBoneId: String? = null,
    val frame: Int,
    val property: KeyframeProperty,
    val vec3Value: Vec3 = Vec3.ZERO,
    val floatValue: Float = 45f,
    val boolValue: Boolean = true,
    val interpolation: InterpolationType = InterpolationType.EASE_IN_OUT,
    val easing: EasingCurve? = null,
    val easingPreset: KeyframeEasingPreset? = null,
    val outX: Float = 0.42f,
    val outY: Float = 0.0f,
    val inX: Float = 0.58f,
    val inY: Float = 1.0f
) {
    fun resolvedEasingCurve(): EasingCurve = easing ?: when (interpolation) {
        InterpolationType.LINEAR -> EasingCurve.LINEAR
        InterpolationType.BOUNCE -> EasingCurve.BOUNCE
        InterpolationType.ELASTIC -> EasingCurve.ELASTIC
        else -> EasingCurve.EASE_IN_OUT
    }

    fun resolvedEasingPreset(): KeyframeEasingPreset = easingPreset ?: when {
        easing == EasingCurve.LINEAR -> KeyframeEasingPreset.LINEAR
        easing == EasingCurve.BOUNCE -> KeyframeEasingPreset.BOUNCE
        easing == EasingCurve.OVERSHOOT -> KeyframeEasingPreset.OVERSHOOT
        easing == EasingCurve.EASE_IN_OUT -> KeyframeEasingPreset.EASE_IN_OUT
        interpolation == InterpolationType.LINEAR -> KeyframeEasingPreset.LINEAR
        interpolation == InterpolationType.EASE_IN -> KeyframeEasingPreset.EASE_IN
        interpolation == InterpolationType.EASE_OUT -> KeyframeEasingPreset.EASE_OUT
        interpolation == InterpolationType.BOUNCE -> KeyframeEasingPreset.BOUNCE
        interpolation == InterpolationType.STEP -> KeyframeEasingPreset.STEP
        else -> KeyframeEasingPreset.EASE_IN_OUT
    }
}

@Immutable
data class AnimationClipTrack(
    val id: String = UUID.randomUUID().toString(),
    val targetNodeId: String,
    val clipName: String,
    val presetId: String,
    val startFrame: Int = 0,
    val durationFrames: Int = 60,
    val speed: Float = 1.0f,
    val loop: Boolean = true,
    val enabled: Boolean = true,
    val colorHex: Long = 0xFF6366F1
)

@Immutable
data class CameraCutMarker(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val cameraNodeId: String,
    val blendFrames: Int = 0,
    val label: String = ""
)

@Immutable
data class TimelineState(
    val fps: Int = 30,
    val totalFrames: Int = 150,
    val currentFrame: Float = 0f,
    val isPlaying: Boolean = false,
    val isLooping: Boolean = true,
    val autoKey: Boolean = false,
    val zoom: Float = 1.0f,
    val keyframes: List<Keyframe> = emptyList(),
    val clips: List<AnimationClipTrack> = emptyList(),
    val hiddenTrackNodeIds: Set<String> = emptySet(),
    val lockedTrackNodeIds: Set<String> = emptySet(),
    val cameraCuts: List<CameraCutMarker> = emptyList()
)

@Immutable
data class ViewportCameraState(
    val target: Vec3 = Vec3(0f, 1.0f, 0f),
    val yawDeg: Float = 32f,
    val pitchDeg: Float = 20f,
    val distance: Float = 6.2f,
    val orthographic: Boolean = false,
    val preset: CameraPreset = CameraPreset.FREE
)

@Immutable
data class SceneDocument(
    val projectId: String = UUID.randomUUID().toString(),
    val projectName: String = "Untitled Scene",
    val nodes: List<SceneNode> = emptyList(),
    val timeline: TimelineState = TimelineState(),
    val viewportCamera: ViewportCameraState = ViewportCameraState(),
    val backdropPreset: BackdropPreset = BackdropPreset.STUDIO_DARK,
    val skyConfig: SkyEnvironmentConfig = SkyEnvironmentConfig(),
    val audioTrack: AudioTrackData? = null,
    val ambientColor: Long = 0xFF1A2035,
    val ambientIntensity: Float = 0.35f,
    val updatedAt: Long = System.currentTimeMillis(),
    val hiddenLayers: Set<String> = emptySet(),
    val aspectRatioPreset: AspectRatioPreset = AspectRatioPreset.RATIO_16_9,
    val renderDisabledLayers: Set<String> = emptySet(),
    val proportionalEdit: ProportionalEditConfig = ProportionalEditConfig(),
    val sceneLodDistance: Float = 80f,
    val sceneFarCullDistance: Float = 400f,
    val turnaroundPlanes: List<TurnaroundPlaneConfig> = emptyList(),
    val onionSkin: OnionSkinConfig = OnionSkinConfig(),
    val vfxEmitters: List<VfxEmitterConfig> = emptyList(),
    val realismPass: RealismPassConfig = RealismPassConfig(),
    val impactFrames: List<ImpactFrameEvent> = emptyList()
)

@Immutable
data class ImportInspectionReport(
    val fileName: String,
    val format: String,
    val supported: Boolean,
    val meshCount: Int = 0,
    val vertexCount: Int = 0,
    val triangleCount: Int = 0,
    val materialCount: Int = 0,
    val textureCount: Int = 0,
    val boneCount: Int = 0,
    val animationCount: Int = 0,
    val notes: List<String> = emptyList(),
    val importedNode: SceneNode? = null
)
