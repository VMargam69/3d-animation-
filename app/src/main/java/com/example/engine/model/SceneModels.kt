package com.example.engine.model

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
        fogDistance = 30f,
        fogOpacity = 0.35f,
        fogColorHex = 0xFFE69B5C,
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
    val greenScreenEnabled: Boolean = false
)

data class Text3DData(
    val text: String = "YOUR TEXT",
    val depth: Float = 0.24f,
    val fontSize: Float = 0.65f,
    val bevel: Float = 0.03f,
    val bold: Boolean = true
)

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

data class PhysicsBodyData(
    val enabled: Boolean = false,
    val bodyType: PhysicsBodyType = PhysicsBodyType.DYNAMIC,
    val mass: Float = 1.0f,
    val bounciness: Float = 0.45f,
    val friction: Float = 0.35f,
    val gravityScale: Float = 1.0f,
    val initialVelocity: Vec3 = Vec3.ZERO
)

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

data class Transform3D(
    val position: Vec3 = Vec3.ZERO,
    val rotation: Vec3 = Vec3.ZERO, // Euler XYZ in degrees
    val scale: Vec3 = Vec3.ONE
) {
    fun toMatrix(): FloatArray = Math3D.createTrsMatrix(position, rotation, scale)
}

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
    val normalStrength: Float = 1.0f,
    val uvScale: Float = 1.0f,
    val subsurface: Float = 0.0f,
    val skinPreset: String? = null,
    val shaderStyle: String = "PBR",
    val pixelBlend: Boolean = true,
    val cullMode: CullMode = CullMode.AUTO,
    val unlit: Boolean = false,
    val smoothnessAngle: Float = 30f
)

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

data class BoneNode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentId: String? = null,
    val localOffset: Vec3 = Vec3.ZERO, // Offset from parent head (or root origin)
    val length: Float = 0.45f,
    val poseRotation: Vec3 = Vec3.ZERO // Local Euler XYZ rotation in degrees
)

data class SkeletonData(
    val bones: List<BoneNode> = emptyList()
) {
    companion object {
        const val MAX_BONES = 32
        private val DOWNWARD_BONES = setOf(
            "l_upper_arm", "l_forearm", "r_upper_arm", "r_forearm",
            "l_thigh", "l_shin", "r_thigh", "r_shin"
        )
    }

    fun boneTailLocalOffset(bone: BoneNode): Vec3 =
        if (bone.id in DOWNWARD_BONES) Vec3(0f, -bone.length, 0f) else Vec3(0f, bone.length, 0f)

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

    fun computeSkinningPalette(poseOverrides: Map<String, Vec3> = emptyMap()): FloatArray {
        val palette = FloatArray(MAX_BONES * 16)
        for (i in 0 until MAX_BONES) {
            val base = i * 16
            palette[base] = 1f
            palette[base + 5] = 1f
            palette[base + 10] = 1f
            palette[base + 15] = 1f
        }
        if (bones.isEmpty()) return palette

        val restWorlds = computeBoneWorldMatrices(bones.associate { it.id to Vec3.ZERO })
        val poseWorlds = computeBoneWorldMatrices(poseOverrides)

        bones.take(MAX_BONES).forEachIndexed { idx, bone ->
            val invBind = Math3D.invert(restWorlds[bone.id] ?: Math3D.identity())
            val poseWorld = poseWorlds[bone.id] ?: Math3D.identity()
            val skinMat = Math3D.multiply(poseWorld, invBind)
            System.arraycopy(skinMat, 0, palette, idx * 16, 16)
        }
        return palette
    }
}

data class LightData(
    val lightType: LightType = LightType.POINT,
    val color: Long = 0xFFFFFFFF,
    val intensity: Float = 1.4f,
    val range: Float = 16f,
    val castShadows: Boolean = true,
    val spotInnerDeg: Float = 22f,
    val spotOuterDeg: Float = 38f
)

enum class CameraShakePreset(val label: String) {
    NONE("Off"),
    HANDHELD("Handheld"),
    IMPACT("Impact"),
    EARTHQUAKE("Earthquake")
}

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
    val sourceFormat: String? = null
)

data class Keyframe(
    val id: String = UUID.randomUUID().toString(),
    val targetNodeId: String,
    val targetBoneId: String? = null,
    val frame: Int,
    val property: KeyframeProperty,
    val vec3Value: Vec3 = Vec3.ZERO,
    val floatValue: Float = 45f,
    val boolValue: Boolean = true,
    val interpolation: InterpolationType = InterpolationType.EASE_IN_OUT
)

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

data class CameraCutMarker(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val cameraNodeId: String,
    val blendFrames: Int = 0,
    val label: String = ""
)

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

data class ViewportCameraState(
    val target: Vec3 = Vec3(0f, 1.0f, 0f),
    val yawDeg: Float = 32f,
    val pitchDeg: Float = 20f,
    val distance: Float = 6.2f,
    val orthographic: Boolean = false,
    val preset: CameraPreset = CameraPreset.FREE
)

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
    val updatedAt: Long = System.currentTimeMillis()
)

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
