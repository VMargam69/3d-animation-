package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val fps: Int,
    val totalFrames: Int,
    val objectCount: Int,
    val keyframeCount: Int,
    val sceneFilePath: String,
    val hasRecoverySnapshot: Boolean = false,
    val accentHex: Long = 0xFF6366F1
)

@Immutable
@Entity(tableName = "library_assets")
data class LibraryAssetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val assetCategory: String,     // AssetCategory.name
    val characterCategory: String, // CharacterCategory.name
    val orientationTag: String,    // OrientationFilter.name
    val archetype: String,         // CharacterArchetype.name or PRIMITIVE / IMPORTED
    val costumePreset: String,     // CostumePreset.name
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val meshCount: Int,
    val vertexCount: Int,
    val boneCount: Int,
    val animationCount: Int,
    val isPinned: Boolean = false,
    val isBuiltIn: Boolean = true,
    val sourceFormat: String = "3D Rig",
    val serializedNodePath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "saved_poses")
data class SavedPoseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,          // Core, Action, Social, Dance, Combat, Custom
    val poseJson: String,          // JSON map of boneId -> [rx, ry, rz]
    val boneCount: Int,
    val isBuiltIn: Boolean = false,
    val accentHex: Long = 0xFF22D3EE,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "saved_materials")
data class SavedMaterialEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,          // Skin, Metals, Fabrics, Organic, Sci-Fi, Glass & FX, Custom
    val shaderStyle: String = "PBR", // PBR, TOON, SKIN_SSS, EMISSIVE
    val baseColorHex: Long = 0xFF6366F1,
    val roughness: Float = 0.45f,
    val metallic: Float = 0.10f,
    val opacity: Float = 1.0f,
    val subsurface: Float = 0.0f,
    val emissionColorHex: Long = 0xFF000000,
    val emissionStrength: Float = 0.0f,
    val uvScale: Float = 1.0f,
    val normalStrength: Float = 1.0f,
    val skinPreset: String? = null,
    val albedoMapPath: String? = null,
    val metallicMapPath: String? = null,
    val roughnessMapPath: String? = null,
    val normalMapPath: String? = null,
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toMaterialData(): com.example.engine.model.MaterialData =
        com.example.engine.model.MaterialData(
            name = name,
            baseColor = baseColorHex,
            roughness = roughness,
            metallic = metallic,
            opacity = opacity,
            emissionColor = emissionColorHex,
            emissionStrength = emissionStrength,
            texturePath = albedoMapPath,
            metallicMapPath = metallicMapPath,
            roughnessMapPath = roughnessMapPath,
            normalMapPath = normalMapPath,
            normalStrength = normalStrength,
            uvScale = uvScale,
            subsurface = subsurface,
            skinPreset = skinPreset,
            shaderStyle = shaderStyle
        )
}
