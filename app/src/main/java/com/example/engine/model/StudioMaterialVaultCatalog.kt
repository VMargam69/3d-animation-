package com.example.engine.model

import androidx.compose.runtime.Immutable

/**
 * Thumbnail presentation style for the Offline Studio Material Vault.
 * All Textiles & Leather entries render as 3D draped cloth swatches; all rigid/terrain/organic
 * materials render as 3D studio-lit spheres.
 */
enum class ThumbnailStyle(val displayName: String) {
    DRAPED_CLOTH("3D Draped Cloth"),
    LIT_SPHERE("3D Lit Sphere")
}

/**
 * 13 universal studio material categories (100% trademark-free).
 */
enum class StudioMaterialCategory(
    val displayName: String,
    val shortName: String,
    val defaultThumbnailStyle: ThumbnailStyle
) {
    TEXTILES_LEATHER("Textiles & Leather", "Textiles", ThumbnailStyle.DRAPED_CLOTH),
    GROUND_TERRAIN("Ground & Terrain", "Ground", ThumbnailStyle.LIT_SPHERE),
    BRICK_BLOCK("Brick & Block", "Brick", ThumbnailStyle.LIT_SPHERE),
    CONCRETE("Concrete", "Concrete", ThumbnailStyle.LIT_SPHERE),
    ASPHALT_BITUMEN("Asphalt & Bitumen", "Asphalt", ThumbnailStyle.LIT_SPHERE),
    STONE("Stone", "Stone", ThumbnailStyle.LIT_SPHERE),
    WOOD("Wood", "Wood", ThumbnailStyle.LIT_SPHERE),
    CERAMIC("Ceramic", "Ceramic", ThumbnailStyle.LIT_SPHERE),
    METAL("Metal", "Metal", ThumbnailStyle.LIT_SPHERE),
    ORGANIC_SKIN("Organic & Skin", "Organic", ThumbnailStyle.LIT_SPHERE),
    PLASTIC_RUBBER("Plastic & Rubber", "Plastic", ThumbnailStyle.LIT_SPHERE),
    PAPER_CARD("Paper & Card", "Paper", ThumbnailStyle.LIT_SPHERE),
    TECHNICAL_SPECIAL("Technical & Special", "Technical", ThumbnailStyle.LIT_SPHERE);

    companion object {
        fun fromStringOrNull(raw: String): StudioMaterialCategory? {
            val clean = raw.trim().uppercase().replace('&', ' ').replace('-', '_').replace(Regex("\\s+"), "_")
            if (clean.isEmpty() || clean == "ALL") return null
            return entries.firstOrNull {
                it.name == clean ||
                    it.shortName.equals(raw.trim(), ignoreCase = true) ||
                    it.displayName.equals(raw.trim(), ignoreCase = true)
            } ?: when {
                clean.contains("TEXTILE") || clean.contains("FABRIC") || clean.contains("CLOTH") || clean.contains("LEATHER") -> TEXTILES_LEATHER
                clean.contains("GROUND") || clean.contains("TERRAIN") || clean.contains("DIRT") || clean.contains("SAND") || clean.contains("GRASS") -> GROUND_TERRAIN
                clean.contains("BRICK") || clean.contains("BLOCK") || clean.contains("PAVER") -> BRICK_BLOCK
                clean.contains("CONCRETE") || clean.contains("PLASTER") || clean.contains("STUCCO") -> CONCRETE
                clean.contains("ASPHALT") || clean.contains("BITUMEN") || clean.contains("ROAD") -> ASPHALT_BITUMEN
                clean.contains("STONE") || clean.contains("MARBLE") || clean.contains("GRANITE") || clean.contains("SLATE") -> STONE
                clean.contains("WOOD") || clean.contains("BARK") || clean.contains("TIMBER") -> WOOD
                clean.contains("CERAMIC") || clean.contains("TILE") || clean.contains("PORCELAIN") || clean.contains("TERRACOTTA") -> CERAMIC
                clean.contains("METAL") || clean.contains("STEEL") || clean.contains("IRON") || clean.contains("GOLD") || clean.contains("COPPER") -> METAL
                clean.contains("ORGANIC") || clean.contains("SKIN") || clean.contains("FUR") || clean.contains("SCALE") -> ORGANIC_SKIN
                clean.contains("PLASTIC") || clean.contains("RUBBER") || clean.contains("POLYMER") -> PLASTIC_RUBBER
                clean.contains("PAPER") || clean.contains("CARD") -> PAPER_CARD
                clean.contains("TECH") || clean.contains("CARBON") || clean.contains("SPECIAL") -> TECHNICAL_SPECIAL
                else -> null
            }
        }
    }
}

enum class MaterialUsage(val displayName: String) {
    FLOOR("Floor"),
    WALL("Wall"),
    OBJECT("Object"),
    CHARACTER("Character");

    companion object {
        fun fromStringOrNull(raw: String): MaterialUsage? {
            val clean = raw.trim().uppercase()
            if (clean.isEmpty() || clean == "ALL") return null
            return entries.firstOrNull { it.name == clean || it.displayName.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

enum class MaterialOrigin(val displayName: String) {
    NATURAL("Natural"),
    MAN_MADE("Man-Made")
}

enum class MaterialCondition(val displayName: String) {
    CLEAN("Clean"),
    WEATHERED("Weathered"),
    WORN("Worn"),
    MOSSY("Mossy"),
    CRACKED("Cracked");

    companion object {
        fun fromStringOrNull(raw: String): MaterialCondition? {
            val clean = raw.trim().uppercase()
            if (clean.isEmpty() || clean == "ALL") return null
            return entries.firstOrNull { it.name == clean || it.displayName.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

/**
 * Parameterized procedural pattern synthesis families shared by the OpenGL ES 3.0 fragment shader
 * and the offline CPU 3D thumbnail / PBR channel swatch renderer.
 * IDs 1..13 map 1:1 with legacy ProceduralPbrType; IDs 14..21 add specialized Vault synthesis families.
 */
enum class ProceduralPatternFamily(
    val shaderPatternId: Int,
    val legacyFallbackType: ProceduralPbrType
) {
    WOOD_PLANK(1, ProceduralPbrType.WOOD_PLANK),
    BRICK_WALL(2, ProceduralPbrType.BRICK_WALL),
    STONE_COBBLE(3, ProceduralPbrType.STONE_COBBLE),
    CONCRETE_WORN(4, ProceduralPbrType.CONCRETE_WORN),
    BRUSHED_METAL(5, ProceduralPbrType.BRUSHED_METAL),
    RUSTED_IRON(6, ProceduralPbrType.RUSTED_IRON),
    MARBLE_VEIN(7, ProceduralPbrType.MARBLE_VEIN),
    FABRIC_WEAVE(8, ProceduralPbrType.FABRIC_WEAVE),
    TERRACOTTA_ROOF(9, ProceduralPbrType.TERRACOTTA_ROOF),
    ASPHALT_ROAD(10, ProceduralPbrType.ASPHALT_ROAD),
    BARK_TREE(11, ProceduralPbrType.BARK_TREE),
    SAND_RIPPLE(12, ProceduralPbrType.SAND_RIPPLE),
    SKIN_MICRO_PORES(13, ProceduralPbrType.SKIN_MICRO_PORES),
    PLAID_TARTAN(14, ProceduralPbrType.FABRIC_WEAVE),
    WAFFLE_KNIT(15, ProceduralPbrType.FABRIC_WEAVE),
    LEATHER_PEBBLE(16, ProceduralPbrType.FABRIC_WEAVE),
    VORONOI_CRACK_EARTH(17, ProceduralPbrType.STONE_COBBLE),
    ORGANIC_LOAM_MOSS(18, ProceduralPbrType.CONCRETE_WORN),
    TILE_MOSAIC(19, ProceduralPbrType.BRICK_WALL),
    REPTILE_SCALE_FUR(20, ProceduralPbrType.SKIN_MICRO_PORES),
    CARBON_TWILL(21, ProceduralPbrType.BRUSHED_METAL);

    companion object {
        fun fromId(id: Int): ProceduralPatternFamily =
            entries.firstOrNull { it.shaderPatternId == id } ?: CONCRETE_WORN
    }
}

/**
 * Full procedural PBR parameterization for each Studio Material Vault entry.
 */
@Immutable
data class VaultPbrParams(
    val baseColor: Long,
    val secondaryColor: Long,
    val roughness: Float,
    val metallic: Float,
    val bumpScale: Float,
    val triplanarScale: Float,
    val wearAmount: Float,
    val aoStrength: Float,
    val clearcoat: Float = 0.0f,
    val clearcoatRoughness: Float = 0.12f,
    val sssStrength: Float = 0.0f,
    val sssColor: Long = 0xFFFF6B4A,
    val patternType: ProceduralPatternFamily,
    val weaveFrequency: Float = 1.0f,
    val foldAnisotropy: Float = 0.0f
)

/**
 * A curated procedural PBR material in the Offline Studio Material Vault.
 */
@Immutable
data class StudioVaultMaterial(
    val id: String,
    val displayName: String,
    val category: StudioMaterialCategory,
    val subCategory: String,
    val thumbnailStyle: ThumbnailStyle,
    val usedFor: Set<MaterialUsage>,
    val origin: MaterialOrigin,
    val condition: MaterialCondition,
    val pbrParams: VaultPbrParams,
    val similarIds: List<String>
) {
    /**
     * Converts this Vault material into an OpenGL-ready [MaterialData], preserving unrelated
     * node settings (like opacity/cullMode/toon settings) while applying full procedural PBR params.
     */
    fun toMaterialData(
        existing: MaterialData = MaterialData(),
        scaleMultiplier: Float = 1.0f,
        wearOverride: Float? = null,
        tintColorOverride: Long? = null,
        roughnessOverride: Float? = null,
        metallicOverride: Float? = null,
        bumpOverride: Float? = null,
        clearcoatOverride: Float? = null,
        sssOverride: Float? = null
    ): MaterialData {
        val effScale = (pbrParams.triplanarScale * scaleMultiplier.coerceIn(0.15f, 8.0f)).coerceIn(0.15f, 20.0f)
        val effWear = (wearOverride ?: pbrParams.wearAmount).coerceIn(0.0f, 1.0f)
        val effTint = tintColorOverride ?: pbrParams.baseColor
        val effRough = (roughnessOverride ?: pbrParams.roughness).coerceIn(0.04f, 1.0f)
        val effMetal = (metallicOverride ?: pbrParams.metallic).coerceIn(0.0f, 1.0f)
        val effBump = (bumpOverride ?: pbrParams.bumpScale).coerceIn(0.0f, 1.5f)
        val effCoat = (clearcoatOverride ?: pbrParams.clearcoat).coerceIn(0.0f, 1.0f)
        val effSss = (sssOverride ?: pbrParams.sssStrength).coerceIn(0.0f, 1.0f)
        return existing.copy(
            name = displayName,
            baseColor = effTint,
            roughness = effRough,
            metallic = effMetal,
            subsurface = effSss,
            sssColor = pbrParams.sssColor,
            clearcoat = effCoat,
            clearcoatRoughness = pbrParams.clearcoatRoughness,
            aoStrength = pbrParams.aoStrength,
            shaderStyle = if (effSss > 0.25f) "SKIN_SSS" else "PBR",
            // Clear bitmap slots when switching to a procedural Vault preset so the procedural PBR shows cleanly
            texturePath = null,
            metallicMapPath = null,
            roughnessMapPath = null,
            normalMapPath = null,
            proceduralPbrType = pbrParams.patternType.legacyFallbackType,
            proceduralPbrScale = effScale,
            proceduralBumpStrength = effBump,
            proceduralWear = effWear,
            proceduralTintColor = effTint,
            vaultMaterialId = id,
            proceduralSecondaryColor = pbrParams.secondaryColor,
            proceduralPatternId = pbrParams.patternType.shaderPatternId,
            proceduralWeaveFreq = pbrParams.weaveFrequency,
            proceduralAnisotropy = pbrParams.foldAnisotropy
        )
    }
}

/**
 * Offline Studio Material Vault Catalog: 64 curated seamless procedural PBR materials across
 * 13 universal studio categories. Zero bundled bitmap bloat, 100% trademark-free, 100% offline.
 */
object StudioMaterialVaultCatalog {

    val materials: List<StudioVaultMaterial> = listOf(
        // =========================================================================
        // 1. TEXTILES & LEATHER (14 materials — 3D Draped Cloth Swatch Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "crimson_woven_cotton",
            displayName = "Crimson Woven Cotton",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Cotton",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFB83238, secondaryColor = 0xFF7D1D24,
                roughness = 0.84f, metallic = 0.0f, bumpScale = 0.42f, triplanarScale = 5.2f,
                wearAmount = 0.08f, aoStrength = 0.42f, sssStrength = 0.18f, sssColor = 0xFFE86A60,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 2.4f, foldAnisotropy = 0.15f
            ),
            similarIds = listOf("windowpane_linen", "heritage_plaid_tartan", "deep_teal_velvet")
        ),
        StudioVaultMaterial(
            id = "raw_burlap_sackcloth",
            displayName = "Raw Burlap Sackcloth",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Jute",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.CHARACTER),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9C7E58, secondaryColor = 0xFF5E472D,
                roughness = 0.94f, metallic = 0.0f, bumpScale = 0.78f, triplanarScale = 4.2f,
                wearAmount = 0.34f, aoStrength = 0.56f, sssStrength = 0.08f,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 1.45f, foldAnisotropy = 0.05f
            ),
            similarIds = listOf("warm_waffle_knit", "windowpane_linen", "boucle_fleece")
        ),
        StudioVaultMaterial(
            id = "denim_indigo",
            displayName = "Denim Indigo",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Denim",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF28426B, secondaryColor = 0xFF8EA4C2,
                roughness = 0.80f, metallic = 0.0f, bumpScale = 0.48f, triplanarScale = 5.6f,
                wearAmount = 0.14f, aoStrength = 0.44f, sssStrength = 0.06f,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 2.8f, foldAnisotropy = 0.30f
            ),
            similarIds = listOf("faded_vintage_denim", "soft_charcoal_wool", "crimson_woven_cotton")
        ),
        StudioVaultMaterial(
            id = "faded_vintage_denim",
            displayName = "Faded Vintage Denim",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Denim",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF5F7EA3, secondaryColor = 0xFFC7D3E0,
                roughness = 0.86f, metallic = 0.0f, bumpScale = 0.52f, triplanarScale = 5.4f,
                wearAmount = 0.48f, aoStrength = 0.46f, sssStrength = 0.05f,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 2.6f, foldAnisotropy = 0.28f
            ),
            similarIds = listOf("denim_indigo", "raw_burlap_sackcloth", "windowpane_linen")
        ),
        StudioVaultMaterial(
            id = "warm_waffle_knit",
            displayName = "Warm Waffle Knit",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Knitwear",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFD2B48C, secondaryColor = 0xFF8B6F4E,
                roughness = 0.90f, metallic = 0.0f, bumpScale = 0.72f, triplanarScale = 4.6f,
                wearAmount = 0.12f, aoStrength = 0.58f, sssStrength = 0.14f,
                patternType = ProceduralPatternFamily.WAFFLE_KNIT, weaveFrequency = 2.0f, foldAnisotropy = 0.10f
            ),
            similarIds = listOf("boucle_fleece", "soft_charcoal_wool", "raw_burlap_sackcloth")
        ),
        StudioVaultMaterial(
            id = "soft_charcoal_wool",
            displayName = "Soft Charcoal Wool",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Wool",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3E424B, secondaryColor = 0xFF23262C,
                roughness = 0.91f, metallic = 0.0f, bumpScale = 0.54f, triplanarScale = 5.0f,
                wearAmount = 0.15f, aoStrength = 0.52f, sssStrength = 0.12f,
                patternType = ProceduralPatternFamily.WAFFLE_KNIT, weaveFrequency = 2.6f, foldAnisotropy = 0.08f
            ),
            similarIds = listOf("warm_waffle_knit", "boucle_fleece", "denim_indigo")
        ),
        StudioVaultMaterial(
            id = "golden_silk_satin",
            displayName = "Golden Silk Satin",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Silk",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFD9A441, secondaryColor = 0xFFF7D98B,
                roughness = 0.24f, metallic = 0.18f, bumpScale = 0.18f, triplanarScale = 6.2f,
                wearAmount = 0.03f, aoStrength = 0.26f, clearcoat = 0.45f, clearcoatRoughness = 0.18f,
                sssStrength = 0.22f, sssColor = 0xFFFFCA68,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 3.6f, foldAnisotropy = 0.85f
            ),
            similarIds = listOf("deep_teal_velvet", "crimson_woven_cotton", "polished_24k_gold")
        ),
        StudioVaultMaterial(
            id = "boucle_fleece",
            displayName = "Boucle Fleece",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Fleece",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFE5DED2, secondaryColor = 0xFFB0A695,
                roughness = 0.95f, metallic = 0.0f, bumpScale = 0.82f, triplanarScale = 4.8f,
                wearAmount = 0.10f, aoStrength = 0.62f, sssStrength = 0.20f, sssColor = 0xFFF2E8D8,
                patternType = ProceduralPatternFamily.WAFFLE_KNIT, weaveFrequency = 3.0f, foldAnisotropy = 0.05f
            ),
            similarIds = listOf("warm_waffle_knit", "soft_charcoal_wool", "soft_wool_fur")
        ),
        StudioVaultMaterial(
            id = "heritage_plaid_tartan",
            displayName = "Heritage Plaid Tartan",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Plaid",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9E2A2B, secondaryColor = 0xFF1F4E3D,
                roughness = 0.83f, metallic = 0.0f, bumpScale = 0.40f, triplanarScale = 3.2f,
                wearAmount = 0.10f, aoStrength = 0.42f, sssStrength = 0.10f,
                patternType = ProceduralPatternFamily.PLAID_TARTAN, weaveFrequency = 1.6f, foldAnisotropy = 0.14f
            ),
            similarIds = listOf("windowpane_linen", "crimson_woven_cotton", "soft_charcoal_wool")
        ),
        StudioVaultMaterial(
            id = "windowpane_linen",
            displayName = "Windowpane Linen",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Linen",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFD9D2C5, secondaryColor = 0xFF525A66,
                roughness = 0.86f, metallic = 0.0f, bumpScale = 0.46f, triplanarScale = 3.6f,
                wearAmount = 0.12f, aoStrength = 0.40f, sssStrength = 0.12f,
                patternType = ProceduralPatternFamily.PLAID_TARTAN, weaveFrequency = 1.25f, foldAnisotropy = 0.12f
            ),
            similarIds = listOf("heritage_plaid_tartan", "raw_burlap_sackcloth", "crimson_woven_cotton")
        ),
        StudioVaultMaterial(
            id = "deep_teal_velvet",
            displayName = "Deep Teal Velvet",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Velvet",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF13525B, secondaryColor = 0xFF45A8B3,
                roughness = 0.68f, metallic = 0.0f, bumpScale = 0.28f, triplanarScale = 6.0f,
                wearAmount = 0.06f, aoStrength = 0.50f, sssStrength = 0.34f, sssColor = 0xFF39A8B8,
                patternType = ProceduralPatternFamily.FABRIC_WEAVE, weaveFrequency = 3.8f, foldAnisotropy = 0.72f
            ),
            similarIds = listOf("golden_silk_satin", "rust_suede", "crimson_woven_cotton")
        ),
        StudioVaultMaterial(
            id = "rust_suede",
            displayName = "Rust Suede",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Suede",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9A4C2E, secondaryColor = 0xFF6B2F1A,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.36f, triplanarScale = 6.5f,
                wearAmount = 0.26f, aoStrength = 0.46f, sssStrength = 0.16f, sssColor = 0xFFC76B45,
                patternType = ProceduralPatternFamily.LEATHER_PEBBLE, weaveFrequency = 2.8f, foldAnisotropy = 0.42f
            ),
            similarIds = listOf("smooth_saddle_leather", "worn_espresso_leather", "deep_teal_velvet")
        ),
        StudioVaultMaterial(
            id = "smooth_saddle_leather",
            displayName = "Smooth Saddle Leather",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Leather",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7B4424, secondaryColor = 0xFF4F2812,
                roughness = 0.40f, metallic = 0.0f, bumpScale = 0.44f, triplanarScale = 4.4f,
                wearAmount = 0.14f, aoStrength = 0.42f, clearcoat = 0.42f, clearcoatRoughness = 0.22f,
                sssStrength = 0.10f,
                patternType = ProceduralPatternFamily.LEATHER_PEBBLE, weaveFrequency = 2.2f, foldAnisotropy = 0.30f
            ),
            similarIds = listOf("worn_espresso_leather", "rust_suede", "dark_walnut_grain")
        ),
        StudioVaultMaterial(
            id = "worn_espresso_leather",
            displayName = "Worn Espresso Leather",
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            subCategory = "Leather",
            thumbnailStyle = ThumbnailStyle.DRAPED_CLOTH,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3E261A, secondaryColor = 0xFF754E34,
                roughness = 0.54f, metallic = 0.0f, bumpScale = 0.58f, triplanarScale = 4.2f,
                wearAmount = 0.52f, aoStrength = 0.54f, clearcoat = 0.24f, clearcoatRoughness = 0.30f,
                patternType = ProceduralPatternFamily.LEATHER_PEBBLE, weaveFrequency = 2.0f, foldAnisotropy = 0.24f
            ),
            similarIds = listOf("smooth_saddle_leather", "rust_suede", "charred_cedar")
        ),

        // =========================================================================
        // 2. GROUND & TERRAIN (8 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "forest_floor_loam",
            displayName = "Forest Floor Loam",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Soil",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF4A3B2A, secondaryColor = 0xFF3C4D2A,
                roughness = 0.90f, metallic = 0.0f, bumpScale = 0.78f, triplanarScale = 1.8f,
                wearAmount = 0.35f, aoStrength = 0.62f,
                patternType = ProceduralPatternFamily.ORGANIC_LOAM_MOSS, weaveFrequency = 1.6f
            ),
            similarIds = listOf("mossy_grass_turf", "wet_dark_mud", "rocky_mountain_ground")
        ),
        StudioVaultMaterial(
            id = "mossy_grass_turf",
            displayName = "Mossy Grass Turf",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Grass",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.MOSSY,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3E6B31, secondaryColor = 0xFF6B8E3D,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.72f, triplanarScale = 2.2f,
                wearAmount = 0.24f, aoStrength = 0.58f, sssStrength = 0.16f, sssColor = 0xFF7BB844,
                patternType = ProceduralPatternFamily.ORGANIC_LOAM_MOSS, weaveFrequency = 2.4f
            ),
            similarIds = listOf("forest_floor_loam", "mossy_ruin_stone", "river_gravel_pebbles")
        ),
        StudioVaultMaterial(
            id = "river_gravel_pebbles",
            displayName = "River Gravel & Pebbles",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Gravel",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7B776F, secondaryColor = 0xFF4E4C46,
                roughness = 0.74f, metallic = 0.0f, bumpScale = 0.86f, triplanarScale = 2.6f,
                wearAmount = 0.28f, aoStrength = 0.64f, clearcoat = 0.14f,
                patternType = ProceduralPatternFamily.STONE_COBBLE, weaveFrequency = 2.2f
            ),
            similarIds = listOf("cobblestone_street", "rocky_mountain_ground", "exposed_aggregate_concrete")
        ),
        StudioVaultMaterial(
            id = "rocky_mountain_ground",
            displayName = "Rocky Mountain Ground",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Rock",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CRACKED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF675D53, secondaryColor = 0xFF3D3731,
                roughness = 0.86f, metallic = 0.0f, bumpScale = 0.92f, triplanarScale = 1.6f,
                wearAmount = 0.45f, aoStrength = 0.66f,
                patternType = ProceduralPatternFamily.VORONOI_CRACK_EARTH, weaveFrequency = 1.4f
            ),
            similarIds = listOf("cracked_dry_earth", "rough_limestone", "layered_dark_slate")
        ),
        StudioVaultMaterial(
            id = "rippled_desert_sand",
            displayName = "Rippled Desert Sand",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Sand",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFD9B37C, secondaryColor = 0xFFB0844E,
                roughness = 0.84f, metallic = 0.0f, bumpScale = 0.56f, triplanarScale = 2.0f,
                wearAmount = 0.12f, aoStrength = 0.36f,
                patternType = ProceduralPatternFamily.SAND_RIPPLE, weaveFrequency = 1.5f
            ),
            similarIds = listOf("cracked_dry_earth", "rough_limestone", "fresh_powder_snow")
        ),
        StudioVaultMaterial(
            id = "fresh_powder_snow",
            displayName = "Fresh Powder Snow",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Snow",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFEBF2FA, secondaryColor = 0xFFC5D8EC,
                roughness = 0.58f, metallic = 0.0f, bumpScale = 0.38f, triplanarScale = 2.4f,
                wearAmount = 0.05f, aoStrength = 0.30f, clearcoat = 0.22f, clearcoatRoughness = 0.26f,
                sssStrength = 0.38f, sssColor = 0xFF9AC8FF,
                patternType = ProceduralPatternFamily.ORGANIC_LOAM_MOSS, weaveFrequency = 1.8f
            ),
            similarIds = listOf("rippled_desert_sand", "polished_white_marble", "troweled_plaster_stucco")
        ),
        StudioVaultMaterial(
            id = "wet_dark_mud",
            displayName = "Wet Dark Mud",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Mud",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3A2C21, secondaryColor = 0xFF211811,
                roughness = 0.24f, metallic = 0.0f, bumpScale = 0.68f, triplanarScale = 2.0f,
                wearAmount = 0.38f, aoStrength = 0.54f, clearcoat = 0.72f, clearcoatRoughness = 0.08f,
                patternType = ProceduralPatternFamily.ORGANIC_LOAM_MOSS, weaveFrequency = 1.5f
            ),
            similarIds = listOf("forest_floor_loam", "cracked_dry_earth", "fresh_dark_asphalt")
        ),
        StudioVaultMaterial(
            id = "cracked_dry_earth",
            displayName = "Cracked Dry Earth",
            category = StudioMaterialCategory.GROUND_TERRAIN,
            subCategory = "Clay Earth",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CRACKED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9E7B56, secondaryColor = 0xFF47331E,
                roughness = 0.92f, metallic = 0.0f, bumpScale = 0.94f, triplanarScale = 1.8f,
                wearAmount = 0.55f, aoStrength = 0.72f,
                patternType = ProceduralPatternFamily.VORONOI_CRACK_EARTH, weaveFrequency = 1.8f
            ),
            similarIds = listOf("rocky_mountain_ground", "rippled_desert_sand", "cracked_sidewalk_concrete")
        ),

        // =========================================================================
        // 3. BRICK & BLOCK (5 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "classic_red_brick",
            displayName = "Classic Red Brick",
            category = StudioMaterialCategory.BRICK_BLOCK,
            subCategory = "Clay Brick",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9E4231, secondaryColor = 0xFFC8C0B4,
                roughness = 0.80f, metallic = 0.0f, bumpScale = 0.74f, triplanarScale = 1.9f,
                wearAmount = 0.16f, aoStrength = 0.56f,
                patternType = ProceduralPatternFamily.BRICK_WALL, weaveFrequency = 1.0f
            ),
            similarIds = listOf("weathered_old_brick", "herringbone_paver", "terracotta_roof_tile")
        ),
        StudioVaultMaterial(
            id = "weathered_old_brick",
            displayName = "Weathered Old Brick",
            category = StudioMaterialCategory.BRICK_BLOCK,
            subCategory = "Aged Brick",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7D483A, secondaryColor = 0xFF6B695F,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.88f, triplanarScale = 1.8f,
                wearAmount = 0.64f, aoStrength = 0.68f,
                patternType = ProceduralPatternFamily.BRICK_WALL, weaveFrequency = 1.05f
            ),
            similarIds = listOf("classic_red_brick", "mossy_ruin_stone", "cinder_concrete_block")
        ),
        StudioVaultMaterial(
            id = "cinder_concrete_block",
            displayName = "Cinder Concrete Block",
            category = StudioMaterialCategory.BRICK_BLOCK,
            subCategory = "CMU Block",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF8C8F91, secondaryColor = 0xFF5D6063,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.68f, triplanarScale = 1.5f,
                wearAmount = 0.22f, aoStrength = 0.54f,
                patternType = ProceduralPatternFamily.BRICK_WALL, weaveFrequency = 0.85f
            ),
            similarIds = listOf("weathered_brutalist_concrete", "classic_red_brick", "smooth_architectural_concrete")
        ),
        StudioVaultMaterial(
            id = "herringbone_paver",
            displayName = "Herringbone Paver",
            category = StudioMaterialCategory.BRICK_BLOCK,
            subCategory = "Pavers",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF9C6952, secondaryColor = 0xFF5C5852,
                roughness = 0.82f, metallic = 0.0f, bumpScale = 0.72f, triplanarScale = 2.4f,
                wearAmount = 0.34f, aoStrength = 0.60f,
                patternType = ProceduralPatternFamily.TILE_MOSAIC, weaveFrequency = 1.8f
            ),
            similarIds = listOf("cobblestone_street", "classic_red_brick", "polished_parquet_wood")
        ),
        StudioVaultMaterial(
            id = "cobblestone_street",
            displayName = "Cobblestone Street",
            category = StudioMaterialCategory.BRICK_BLOCK,
            subCategory = "Cobble",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7A7A76, secondaryColor = 0xFF3E403C,
                roughness = 0.76f, metallic = 0.0f, bumpScale = 0.90f, triplanarScale = 2.2f,
                wearAmount = 0.42f, aoStrength = 0.68f,
                patternType = ProceduralPatternFamily.STONE_COBBLE, weaveFrequency = 1.4f
            ),
            similarIds = listOf("river_gravel_pebbles", "herringbone_paver", "mossy_ruin_stone")
        ),

        // =========================================================================
        // 4. CONCRETE (5 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "smooth_architectural_concrete",
            displayName = "Smooth Architectural Concrete",
            category = StudioMaterialCategory.CONCRETE,
            subCategory = "Architectural",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFA5A8AB, secondaryColor = 0xFF83878C,
                roughness = 0.68f, metallic = 0.0f, bumpScale = 0.28f, triplanarScale = 1.6f,
                wearAmount = 0.12f, aoStrength = 0.38f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 1.0f
            ),
            similarIds = listOf("weathered_brutalist_concrete", "troweled_plaster_stucco", "cinder_concrete_block")
        ),
        StudioVaultMaterial(
            id = "weathered_brutalist_concrete",
            displayName = "Weathered Brutalist Concrete",
            category = StudioMaterialCategory.CONCRETE,
            subCategory = "Brutalist",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7D8082, secondaryColor = 0xFF4F5356,
                roughness = 0.84f, metallic = 0.0f, bumpScale = 0.64f, triplanarScale = 1.5f,
                wearAmount = 0.56f, aoStrength = 0.58f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 1.4f
            ),
            similarIds = listOf("smooth_architectural_concrete", "cracked_sidewalk_concrete", "cinder_concrete_block")
        ),
        StudioVaultMaterial(
            id = "cracked_sidewalk_concrete",
            displayName = "Cracked Sidewalk Concrete",
            category = StudioMaterialCategory.CONCRETE,
            subCategory = "Sidewalk",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CRACKED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF939490, secondaryColor = 0xFF4C4D49,
                roughness = 0.85f, metallic = 0.0f, bumpScale = 0.78f, triplanarScale = 1.7f,
                wearAmount = 0.50f, aoStrength = 0.62f,
                patternType = ProceduralPatternFamily.VORONOI_CRACK_EARTH, weaveFrequency = 1.2f
            ),
            similarIds = listOf("weathered_brutalist_concrete", "cracked_tar_bitumen", "cracked_dry_earth")
        ),
        StudioVaultMaterial(
            id = "troweled_plaster_stucco",
            displayName = "Troweled Plaster Stucco",
            category = StudioMaterialCategory.CONCRETE,
            subCategory = "Plaster",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFDAD1C2, secondaryColor = 0xFFB8AD9C,
                roughness = 0.82f, metallic = 0.0f, bumpScale = 0.44f, triplanarScale = 2.0f,
                wearAmount = 0.18f, aoStrength = 0.42f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 1.6f
            ),
            similarIds = listOf("smooth_architectural_concrete", "matte_clay_ceramic", "rough_limestone")
        ),
        StudioVaultMaterial(
            id = "exposed_aggregate_concrete",
            displayName = "Exposed Aggregate Concrete",
            category = StudioMaterialCategory.CONCRETE,
            subCategory = "Aggregate",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF8F8B84, secondaryColor = 0xFF56534D,
                roughness = 0.86f, metallic = 0.0f, bumpScale = 0.82f, triplanarScale = 3.2f,
                wearAmount = 0.36f, aoStrength = 0.60f,
                patternType = ProceduralPatternFamily.ASPHALT_ROAD, weaveFrequency = 2.2f
            ),
            similarIds = listOf("river_gravel_pebbles", "speckled_grey_granite", "worn_road_asphalt")
        ),

        // =========================================================================
        // 5. ASPHALT & BITUMEN (3 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "fresh_dark_asphalt",
            displayName = "Fresh Dark Asphalt",
            category = StudioMaterialCategory.ASPHALT_BITUMEN,
            subCategory = "Road",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF2B2D30, secondaryColor = 0xFF45484D,
                roughness = 0.72f, metallic = 0.0f, bumpScale = 0.62f, triplanarScale = 3.0f,
                wearAmount = 0.14f, aoStrength = 0.50f,
                patternType = ProceduralPatternFamily.ASPHALT_ROAD, weaveFrequency = 2.4f
            ),
            similarIds = listOf("worn_road_asphalt", "cracked_tar_bitumen", "treaded_tire_rubber")
        ),
        StudioVaultMaterial(
            id = "worn_road_asphalt",
            displayName = "Worn Road Asphalt",
            category = StudioMaterialCategory.ASPHALT_BITUMEN,
            subCategory = "Road",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF4C4F54, secondaryColor = 0xFF707378,
                roughness = 0.84f, metallic = 0.0f, bumpScale = 0.72f, triplanarScale = 2.8f,
                wearAmount = 0.48f, aoStrength = 0.56f,
                patternType = ProceduralPatternFamily.ASPHALT_ROAD, weaveFrequency = 2.2f
            ),
            similarIds = listOf("fresh_dark_asphalt", "cracked_tar_bitumen", "exposed_aggregate_concrete")
        ),
        StudioVaultMaterial(
            id = "cracked_tar_bitumen",
            displayName = "Cracked Tar Bitumen",
            category = StudioMaterialCategory.ASPHALT_BITUMEN,
            subCategory = "Bitumen",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CRACKED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF333438, secondaryColor = 0xFF151618,
                roughness = 0.78f, metallic = 0.0f, bumpScale = 0.84f, triplanarScale = 2.2f,
                wearAmount = 0.62f, aoStrength = 0.66f,
                patternType = ProceduralPatternFamily.VORONOI_CRACK_EARTH, weaveFrequency = 1.6f
            ),
            similarIds = listOf("worn_road_asphalt", "cracked_sidewalk_concrete", "fresh_dark_asphalt")
        ),

        // =========================================================================
        // 6. STONE (6 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "polished_white_marble",
            displayName = "Polished White Marble",
            category = StudioMaterialCategory.STONE,
            subCategory = "Marble",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFE8E6E1, secondaryColor = 0xFF7E848C,
                roughness = 0.14f, metallic = 0.0f, bumpScale = 0.14f, triplanarScale = 1.5f,
                wearAmount = 0.04f, aoStrength = 0.24f, clearcoat = 0.78f, clearcoatRoughness = 0.06f,
                patternType = ProceduralPatternFamily.MARBLE_VEIN, weaveFrequency = 1.2f
            ),
            similarIds = listOf("dark_nero_marble", "speckled_grey_granite", "porcelain_mosaic_tile")
        ),
        StudioVaultMaterial(
            id = "dark_nero_marble",
            displayName = "Dark Nero Marble",
            category = StudioMaterialCategory.STONE,
            subCategory = "Marble",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF202226, secondaryColor = 0xFFD9B878,
                roughness = 0.12f, metallic = 0.0f, bumpScale = 0.14f, triplanarScale = 1.6f,
                wearAmount = 0.05f, aoStrength = 0.26f, clearcoat = 0.84f, clearcoatRoughness = 0.05f,
                patternType = ProceduralPatternFamily.MARBLE_VEIN, weaveFrequency = 1.4f
            ),
            similarIds = listOf("polished_white_marble", "layered_dark_slate", "anodized_gunmetal")
        ),
        StudioVaultMaterial(
            id = "speckled_grey_granite",
            displayName = "Speckled Grey Granite",
            category = StudioMaterialCategory.STONE,
            subCategory = "Granite",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF83868A, secondaryColor = 0xFF3A3D42,
                roughness = 0.42f, metallic = 0.04f, bumpScale = 0.42f, triplanarScale = 3.2f,
                wearAmount = 0.12f, aoStrength = 0.42f, clearcoat = 0.28f, clearcoatRoughness = 0.16f,
                patternType = ProceduralPatternFamily.ASPHALT_ROAD, weaveFrequency = 3.0f
            ),
            similarIds = listOf("polished_white_marble", "exposed_aggregate_concrete", "rough_limestone")
        ),
        StudioVaultMaterial(
            id = "layered_dark_slate",
            displayName = "Layered Dark Slate",
            category = StudioMaterialCategory.STONE,
            subCategory = "Slate",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF424852, secondaryColor = 0xFF282D34,
                roughness = 0.72f, metallic = 0.0f, bumpScale = 0.76f, triplanarScale = 2.0f,
                wearAmount = 0.34f, aoStrength = 0.58f,
                patternType = ProceduralPatternFamily.BARK_TREE, weaveFrequency = 1.6f
            ),
            similarIds = listOf("dark_nero_marble", "rocky_mountain_ground", "mossy_ruin_stone")
        ),
        StudioVaultMaterial(
            id = "mossy_ruin_stone",
            displayName = "Mossy Ruin Stone",
            category = StudioMaterialCategory.STONE,
            subCategory = "Ancient Stone",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.MOSSY,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF72736B, secondaryColor = 0xFF466B36,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.86f, triplanarScale = 1.8f,
                wearAmount = 0.62f, aoStrength = 0.68f,
                patternType = ProceduralPatternFamily.STONE_COBBLE, weaveFrequency = 1.2f
            ),
            similarIds = listOf("mossy_grass_turf", "cobblestone_street", "weathered_old_brick")
        ),
        StudioVaultMaterial(
            id = "rough_limestone",
            displayName = "Rough Limestone",
            category = StudioMaterialCategory.STONE,
            subCategory = "Limestone",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFC7BDA9, secondaryColor = 0xFF938772,
                roughness = 0.84f, metallic = 0.0f, bumpScale = 0.70f, triplanarScale = 1.9f,
                wearAmount = 0.32f, aoStrength = 0.54f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 1.8f
            ),
            similarIds = listOf("troweled_plaster_stucco", "rocky_mountain_ground", "rippled_desert_sand")
        ),

        // =========================================================================
        // 7. WOOD (6 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "warm_oak_planks",
            displayName = "Warm Oak Planks",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Planks",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFA67244, secondaryColor = 0xFF6B4221,
                roughness = 0.56f, metallic = 0.0f, bumpScale = 0.48f, triplanarScale = 2.2f,
                wearAmount = 0.14f, aoStrength = 0.44f, clearcoat = 0.18f, clearcoatRoughness = 0.24f,
                patternType = ProceduralPatternFamily.WOOD_PLANK, weaveFrequency = 1.0f
            ),
            similarIds = listOf("dark_walnut_grain", "polished_parquet_wood", "weathered_barn_wood")
        ),
        StudioVaultMaterial(
            id = "dark_walnut_grain",
            displayName = "Dark Walnut Grain",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Hardwood",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.FLOOR),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF5A3722, secondaryColor = 0xFF2E1A0E,
                roughness = 0.36f, metallic = 0.0f, bumpScale = 0.34f, triplanarScale = 2.4f,
                wearAmount = 0.10f, aoStrength = 0.40f, clearcoat = 0.44f, clearcoatRoughness = 0.16f,
                patternType = ProceduralPatternFamily.WOOD_PLANK, weaveFrequency = 1.25f
            ),
            similarIds = listOf("warm_oak_planks", "polished_parquet_wood", "smooth_saddle_leather")
        ),
        StudioVaultMaterial(
            id = "weathered_barn_wood",
            displayName = "Weathered Barn Wood",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Reclaimed",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF7B6E60, secondaryColor = 0xFF473E34,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.76f, triplanarScale = 2.0f,
                wearAmount = 0.64f, aoStrength = 0.62f,
                patternType = ProceduralPatternFamily.WOOD_PLANK, weaveFrequency = 1.15f
            ),
            similarIds = listOf("rough_pine_bark", "warm_oak_planks", "charred_cedar")
        ),
        StudioVaultMaterial(
            id = "rough_pine_bark",
            displayName = "Rough Pine Bark",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Bark",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF5B4330, secondaryColor = 0xFF2D1F15,
                roughness = 0.92f, metallic = 0.0f, bumpScale = 0.94f, triplanarScale = 2.6f,
                wearAmount = 0.46f, aoStrength = 0.70f,
                patternType = ProceduralPatternFamily.BARK_TREE, weaveFrequency = 1.4f
            ),
            similarIds = listOf("weathered_barn_wood", "charred_cedar", "forest_floor_loam")
        ),
        StudioVaultMaterial(
            id = "polished_parquet_wood",
            displayName = "Polished Parquet Wood",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Parquet",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFB8834B, secondaryColor = 0xFF7C5127,
                roughness = 0.24f, metallic = 0.0f, bumpScale = 0.30f, triplanarScale = 2.8f,
                wearAmount = 0.08f, aoStrength = 0.36f, clearcoat = 0.68f, clearcoatRoughness = 0.10f,
                patternType = ProceduralPatternFamily.TILE_MOSAIC, weaveFrequency = 1.6f
            ),
            similarIds = listOf("warm_oak_planks", "dark_walnut_grain", "herringbone_paver")
        ),
        StudioVaultMaterial(
            id = "charred_cedar",
            displayName = "Charred Cedar",
            category = StudioMaterialCategory.WOOD,
            subCategory = "Charred",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CRACKED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF262321, secondaryColor = 0xFF473A30,
                roughness = 0.86f, metallic = 0.0f, bumpScale = 0.82f, triplanarScale = 2.4f,
                wearAmount = 0.52f, aoStrength = 0.66f,
                patternType = ProceduralPatternFamily.BARK_TREE, weaveFrequency = 1.8f
            ),
            similarIds = listOf("rough_pine_bark", "weathered_barn_wood", "worn_espresso_leather")
        ),

        // =========================================================================
        // 8. CERAMIC (4 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "terracotta_roof_tile",
            displayName = "Terracotta Roof Tile",
            category = StudioMaterialCategory.CERAMIC,
            subCategory = "Roof Tile",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL, MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFB85937, secondaryColor = 0xFF7D341C,
                roughness = 0.72f, metallic = 0.0f, bumpScale = 0.76f, triplanarScale = 2.4f,
                wearAmount = 0.28f, aoStrength = 0.56f,
                patternType = ProceduralPatternFamily.TERRACOTTA_ROOF, weaveFrequency = 1.2f
            ),
            similarIds = listOf("matte_clay_ceramic", "classic_red_brick", "weathered_old_brick")
        ),
        StudioVaultMaterial(
            id = "glazed_subway_ceramic",
            displayName = "Glazed Subway Ceramic",
            category = StudioMaterialCategory.CERAMIC,
            subCategory = "Subway Tile",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFEAF0F2, secondaryColor = 0xFF9EA6AB,
                roughness = 0.14f, metallic = 0.0f, bumpScale = 0.42f, triplanarScale = 2.4f,
                wearAmount = 0.04f, aoStrength = 0.34f, clearcoat = 0.88f, clearcoatRoughness = 0.05f,
                patternType = ProceduralPatternFamily.BRICK_WALL, weaveFrequency = 1.3f
            ),
            similarIds = listOf("porcelain_mosaic_tile", "polished_white_marble", "matte_clay_ceramic")
        ),
        StudioVaultMaterial(
            id = "porcelain_mosaic_tile",
            displayName = "Porcelain Mosaic Tile",
            category = StudioMaterialCategory.CERAMIC,
            subCategory = "Mosaic",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.FLOOR, MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF4F8796, secondaryColor = 0xFFD9E6EA,
                roughness = 0.18f, metallic = 0.0f, bumpScale = 0.48f, triplanarScale = 3.2f,
                wearAmount = 0.06f, aoStrength = 0.40f, clearcoat = 0.80f, clearcoatRoughness = 0.07f,
                patternType = ProceduralPatternFamily.TILE_MOSAIC, weaveFrequency = 2.4f
            ),
            similarIds = listOf("glazed_subway_ceramic", "polished_white_marble", "herringbone_paver")
        ),
        StudioVaultMaterial(
            id = "matte_clay_ceramic",
            displayName = "Matte Clay Ceramic",
            category = StudioMaterialCategory.CERAMIC,
            subCategory = "Pottery",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFC89B7B, secondaryColor = 0xFF9E7052,
                roughness = 0.78f, metallic = 0.0f, bumpScale = 0.32f, triplanarScale = 2.6f,
                wearAmount = 0.14f, aoStrength = 0.40f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 1.5f
            ),
            similarIds = listOf("terracotta_roof_tile", "troweled_plaster_stucco", "glazed_subway_ceramic")
        ),

        // =========================================================================
        // 9. METAL (5 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "brushed_stainless_steel",
            displayName = "Brushed Stainless Steel",
            category = StudioMaterialCategory.METAL,
            subCategory = "Steel",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFC5CCD4, secondaryColor = 0xFF8C949E,
                roughness = 0.28f, metallic = 0.94f, bumpScale = 0.24f, triplanarScale = 3.2f,
                wearAmount = 0.12f, aoStrength = 0.32f,
                patternType = ProceduralPatternFamily.BRUSHED_METAL, weaveFrequency = 2.6f, foldAnisotropy = 0.78f
            ),
            similarIds = listOf("anodized_gunmetal", "hammered_copper", "polished_24k_gold")
        ),
        StudioVaultMaterial(
            id = "corroded_rusty_iron",
            displayName = "Corroded Rusty Iron",
            category = StudioMaterialCategory.METAL,
            subCategory = "Iron",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WEATHERED,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF8C4627, secondaryColor = 0xFF4F5359,
                roughness = 0.76f, metallic = 0.58f, bumpScale = 0.74f, triplanarScale = 2.2f,
                wearAmount = 0.72f, aoStrength = 0.62f,
                patternType = ProceduralPatternFamily.RUSTED_IRON, weaveFrequency = 1.8f
            ),
            similarIds = listOf("hammered_copper", "anodized_gunmetal", "brushed_stainless_steel")
        ),
        StudioVaultMaterial(
            id = "hammered_copper",
            displayName = "Hammered Copper",
            category = StudioMaterialCategory.METAL,
            subCategory = "Copper",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFC9754D, secondaryColor = 0xFF7D452B,
                roughness = 0.30f, metallic = 0.92f, bumpScale = 0.48f, triplanarScale = 3.4f,
                wearAmount = 0.24f, aoStrength = 0.38f,
                patternType = ProceduralPatternFamily.LEATHER_PEBBLE, weaveFrequency = 2.0f
            ),
            similarIds = listOf("polished_24k_gold", "corroded_rusty_iron", "brushed_stainless_steel")
        ),
        StudioVaultMaterial(
            id = "polished_24k_gold",
            displayName = "Polished 24K Gold",
            category = StudioMaterialCategory.METAL,
            subCategory = "Gold",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.CHARACTER),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFF2C957, secondaryColor = 0xFFC29327,
                roughness = 0.14f, metallic = 0.98f, bumpScale = 0.12f, triplanarScale = 3.0f,
                wearAmount = 0.04f, aoStrength = 0.24f,
                patternType = ProceduralPatternFamily.BRUSHED_METAL, weaveFrequency = 2.2f, foldAnisotropy = 0.45f
            ),
            similarIds = listOf("hammered_copper", "brushed_stainless_steel", "golden_silk_satin")
        ),
        StudioVaultMaterial(
            id = "anodized_gunmetal",
            displayName = "Anodized Gunmetal",
            category = StudioMaterialCategory.METAL,
            subCategory = "Alloy",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.CHARACTER),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3E454F, secondaryColor = 0xFF23282E,
                roughness = 0.34f, metallic = 0.88f, bumpScale = 0.22f, triplanarScale = 3.6f,
                wearAmount = 0.18f, aoStrength = 0.38f, clearcoat = 0.22f,
                patternType = ProceduralPatternFamily.BRUSHED_METAL, weaveFrequency = 3.0f, foldAnisotropy = 0.65f
            ),
            similarIds = listOf("brushed_stainless_steel", "woven_carbon_fiber", "corroded_rusty_iron")
        ),

        // =========================================================================
        // 10. ORGANIC & SKIN (3 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "human_skin_micro_pores",
            displayName = "Human Skin Micro-Pores",
            category = StudioMaterialCategory.ORGANIC_SKIN,
            subCategory = "Skin",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.CHARACTER),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFE3B192, secondaryColor = 0xFFC48668,
                roughness = 0.44f, metallic = 0.0f, bumpScale = 0.22f, triplanarScale = 6.4f,
                wearAmount = 0.05f, aoStrength = 0.32f, clearcoat = 0.16f, clearcoatRoughness = 0.32f,
                sssStrength = 0.58f, sssColor = 0xFFFF5E42,
                patternType = ProceduralPatternFamily.SKIN_MICRO_PORES, weaveFrequency = 3.2f
            ),
            similarIds = listOf("reptile_armor_scales", "soft_wool_fur", "matte_clay_ceramic")
        ),
        StudioVaultMaterial(
            id = "reptile_armor_scales",
            displayName = "Reptile Armor Scales",
            category = StudioMaterialCategory.ORGANIC_SKIN,
            subCategory = "Scales",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3E6340, secondaryColor = 0xFF1F3822,
                roughness = 0.38f, metallic = 0.06f, bumpScale = 0.84f, triplanarScale = 4.0f,
                wearAmount = 0.20f, aoStrength = 0.64f, clearcoat = 0.48f, clearcoatRoughness = 0.18f,
                sssStrength = 0.14f, sssColor = 0xFF6BA858,
                patternType = ProceduralPatternFamily.REPTILE_SCALE_FUR, weaveFrequency = 2.4f
            ),
            similarIds = listOf("human_skin_micro_pores", "soft_wool_fur", "woven_carbon_fiber")
        ),
        StudioVaultMaterial(
            id = "soft_wool_fur",
            displayName = "Soft Wool Fur",
            category = StudioMaterialCategory.ORGANIC_SKIN,
            subCategory = "Fur",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.CHARACTER, MaterialUsage.OBJECT),
            origin = MaterialOrigin.NATURAL,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFC7B299, secondaryColor = 0xFF8C735B,
                roughness = 0.92f, metallic = 0.0f, bumpScale = 0.72f, triplanarScale = 4.6f,
                wearAmount = 0.12f, aoStrength = 0.56f, sssStrength = 0.24f, sssColor = 0xFFE3C8A8,
                patternType = ProceduralPatternFamily.REPTILE_SCALE_FUR, weaveFrequency = 3.6f, foldAnisotropy = 0.55f
            ),
            similarIds = listOf("boucle_fleece", "human_skin_micro_pores", "warm_waffle_knit")
        ),

        // =========================================================================
        // 11. PLASTIC & RUBBER (2 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "matte_polymer_plastic",
            displayName = "Matte Polymer Plastic",
            category = StudioMaterialCategory.PLASTIC_RUBBER,
            subCategory = "Polymer",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.CHARACTER),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF3B82F6, secondaryColor = 0xFF2563EB,
                roughness = 0.46f, metallic = 0.0f, bumpScale = 0.14f, triplanarScale = 4.5f,
                wearAmount = 0.06f, aoStrength = 0.28f, clearcoat = 0.34f, clearcoatRoughness = 0.20f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 3.2f
            ),
            similarIds = listOf("treaded_tire_rubber", "woven_carbon_fiber", "anodized_gunmetal")
        ),
        StudioVaultMaterial(
            id = "treaded_tire_rubber",
            displayName = "Treaded Tire Rubber",
            category = StudioMaterialCategory.PLASTIC_RUBBER,
            subCategory = "Rubber",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.FLOOR),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF25272B, secondaryColor = 0xFF141517,
                roughness = 0.78f, metallic = 0.0f, bumpScale = 0.78f, triplanarScale = 3.4f,
                wearAmount = 0.30f, aoStrength = 0.60f,
                patternType = ProceduralPatternFamily.CARBON_TWILL, weaveFrequency = 2.0f
            ),
            similarIds = listOf("matte_polymer_plastic", "fresh_dark_asphalt", "woven_carbon_fiber")
        ),

        // =========================================================================
        // 12. PAPER & CARD (2 materials — 3D Lit Sphere Thumbnails)
        // =========================================================================
        StudioVaultMaterial(
            id = "corrugated_cardboard",
            displayName = "Corrugated Cardboard",
            category = StudioMaterialCategory.PAPER_CARD,
            subCategory = "Cardboard",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.WORN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFAD875B, secondaryColor = 0xFF825F3A,
                roughness = 0.90f, metallic = 0.0f, bumpScale = 0.62f, triplanarScale = 3.2f,
                wearAmount = 0.26f, aoStrength = 0.50f,
                patternType = ProceduralPatternFamily.WOOD_PLANK, weaveFrequency = 2.8f
            ),
            similarIds = listOf("textured_craft_paper", "raw_burlap_sackcloth", "warm_oak_planks")
        ),
        StudioVaultMaterial(
            id = "textured_craft_paper",
            displayName = "Textured Craft Paper",
            category = StudioMaterialCategory.PAPER_CARD,
            subCategory = "Paper",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.WALL),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFFDECBB1, secondaryColor = 0xFFBFA88B,
                roughness = 0.88f, metallic = 0.0f, bumpScale = 0.34f, triplanarScale = 4.2f,
                wearAmount = 0.12f, aoStrength = 0.36f,
                patternType = ProceduralPatternFamily.CONCRETE_WORN, weaveFrequency = 2.6f
            ),
            similarIds = listOf("corrugated_cardboard", "windowpane_linen", "troweled_plaster_stucco")
        ),

        // =========================================================================
        // 13. TECHNICAL & SPECIAL (1 material — 3D Lit Sphere Thumbnail)
        // =========================================================================
        StudioVaultMaterial(
            id = "woven_carbon_fiber",
            displayName = "Woven Carbon Fiber",
            category = StudioMaterialCategory.TECHNICAL_SPECIAL,
            subCategory = "Composite",
            thumbnailStyle = ThumbnailStyle.LIT_SPHERE,
            usedFor = setOf(MaterialUsage.OBJECT, MaterialUsage.CHARACTER),
            origin = MaterialOrigin.MAN_MADE,
            condition = MaterialCondition.CLEAN,
            pbrParams = VaultPbrParams(
                baseColor = 0xFF282C33, secondaryColor = 0xFF14171C,
                roughness = 0.24f, metallic = 0.35f, bumpScale = 0.44f, triplanarScale = 5.4f,
                wearAmount = 0.05f, aoStrength = 0.44f, clearcoat = 0.86f, clearcoatRoughness = 0.06f,
                patternType = ProceduralPatternFamily.CARBON_TWILL, weaveFrequency = 3.2f, foldAnisotropy = 0.82f
            ),
            similarIds = listOf("anodized_gunmetal", "treaded_tire_rubber", "matte_polymer_plastic")
        )
    )

    private val byIdMap: Map<String, StudioVaultMaterial> = materials.associateBy { it.id }

    fun findById(raw: String): StudioVaultMaterial? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        byIdMap[trimmed.lowercase()]?.let { return it }
        val normalized = trimmed.lowercase().replace('-', '_').replace(' ', '_')
        byIdMap[normalized]?.let { return it }
        return materials.firstOrNull {
            it.displayName.equals(trimmed, ignoreCase = true) ||
                it.id.contains(normalized, ignoreCase = true)
        }
    }

    fun countByCategory(category: StudioMaterialCategory?): Int =
        if (category == null) materials.size else materials.count { it.category == category }

    fun filter(
        category: StudioMaterialCategory? = null,
        condition: MaterialCondition? = null,
        usedFor: MaterialUsage? = null,
        search: String = ""
    ): List<StudioVaultMaterial> {
        val q = search.trim().lowercase()
        return materials.filter { item ->
            val catOk = category == null || item.category == category
            val condOk = condition == null || item.condition == condition
            val useOk = usedFor == null || usedFor in item.usedFor
            val qOk = q.isEmpty() ||
                item.id.contains(q) ||
                item.displayName.lowercase().contains(q) ||
                item.subCategory.lowercase().contains(q) ||
                item.category.displayName.lowercase().contains(q) ||
                item.condition.displayName.lowercase().contains(q)
            catOk && condOk && useOk && qOk
        }
    }

    fun similarMaterialsFor(material: StudioVaultMaterial): List<StudioVaultMaterial> =
        material.similarIds.mapNotNull { byIdMap[it] }
}
