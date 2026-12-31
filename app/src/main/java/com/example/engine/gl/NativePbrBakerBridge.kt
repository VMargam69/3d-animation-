package com.example.engine.gl

import android.content.Context
import android.util.LruCache
import com.example.engine.model.MaterialData
import com.example.engine.model.ProceduralPatternFamily
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.StudioMaterialVaultCatalog
import com.example.engine.model.StudioVaultMaterial
import com.example.engine.model.VaultPbrParams
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Baked seamless tileable PBR texture set produced by the C++ NDK `pbr_baker.cpp` engine
 * (or exact deterministic Kotlin mirror when running under host JVM Robolectric tests).
 *
 * Shared 1:1 between:
 *  - Google Filament 1.82.0 Viewport (`FilamentMaterialLibrary` -> `512×512` mipmapped textures)
 *  - Studio Material Vault 3D Draped Cloth & 3D Lit Sphere Thumbnails (`MaterialThumbnailRenderer`)
 *  - Studio Material Vault 5-channel PBR inspector swatches (Albedo, Normal, Roughness, Height, AO)
 */
data class BakedPbrTextureSet(
    val size: Int,
    val albedoPixels: IntArray,
    val normalPixels: IntArray,
    val roughAoHeightPixels: IntArray, // R = Roughness, G = Cavity AO, B = Height
    val cacheKey: String,
    val bakeTimeMs: Long,
    val usedNativeCpp: Boolean
) {
    val byteSize: Int get() = (albedoPixels.size + normalPixels.size + roughAoHeightPixels.size) * 4

    /** Bilinear wrapped sample of Albedo RGB in [0, 1]. */
    fun sampleAlbedo(u: Float, v: Float, outRgb: FloatArray) {
        sampleBilinearWrapped(albedoPixels, size, u, v, outRgb)
    }

    /** Bilinear wrapped sample of Tangent-Space Normal in [-1, 1]. */
    fun sampleNormal(u: Float, v: Float, outN: FloatArray) {
        sampleBilinearWrapped(normalPixels, size, u, v, outN)
        outN[0] = outN[0] * 2f - 1f
        outN[1] = outN[1] * 2f - 1f
        outN[2] = outN[2] * 2f - 1f
        val len = sqrt(outN[0] * outN[0] + outN[1] * outN[1] + outN[2] * outN[2]).coerceAtLeast(1e-5f)
        outN[0] /= len
        outN[1] /= len
        outN[2] /= len
    }

    /** Bilinear wrapped sample of (Roughness, CavityAO, Height) in [0, 1]. */
    fun sampleRoughAoHeight(u: Float, v: Float, outRah: FloatArray) {
        sampleBilinearWrapped(roughAoHeightPixels, size, u, v, outRah)
    }

    companion object {
        private fun sampleBilinearWrapped(pixels: IntArray, dim: Int, u: Float, v: Float, out: FloatArray) {
            val fu = (u - floor(u)) * dim
            val fv = (v - floor(v)) * dim
            val x0 = floor(fu).toInt().mod(dim)
            val y0 = floor(fv).toInt().mod(dim)
            val x1 = (x0 + 1) % dim
            val y1 = (y0 + 1) % dim
            val tx = fu - floor(fu)
            val ty = fv - floor(fv)

            val p00 = pixels[y0 * dim + x0]
            val p10 = pixels[y0 * dim + x1]
            val p01 = pixels[y1 * dim + x0]
            val p11 = pixels[y1 * dim + x1]

            val inv255 = 1f / 255f
            val r00 = ((p00 ushr 16) and 0xFF) * inv255
            val r10 = ((p10 ushr 16) and 0xFF) * inv255
            val r01 = ((p01 ushr 16) and 0xFF) * inv255
            val r11 = ((p11 ushr 16) and 0xFF) * inv255

            val g00 = ((p00 ushr 8) and 0xFF) * inv255
            val g10 = ((p10 ushr 8) and 0xFF) * inv255
            val g01 = ((p01 ushr 8) and 0xFF) * inv255
            val g11 = ((p11 ushr 8) and 0xFF) * inv255

            val b00 = (p00 and 0xFF) * inv255
            val b10 = (p10 and 0xFF) * inv255
            val b01 = (p01 and 0xFF) * inv255
            val b11 = (p11 and 0xFF) * inv255

            val r0 = r00 + (r10 - r00) * tx
            val r1 = r01 + (r11 - r01) * tx
            val g0 = g00 + (g10 - g00) * tx
            val g1 = g01 + (g11 - g01) * tx
            val b0 = b00 + (b10 - b00) * tx
            val b1 = b01 + (b11 - b01) * tx

            out[0] = r0 + (r1 - r0) * ty
            out[1] = g0 + (g1 - g0) * ty
            out[2] = b0 + (b1 - b0) * ty
        }
    }
}

/**
 * JNI bridge to native C++ `pbr_baker.cpp` (`libdraftrig_native.so`) with a deterministic
 * mathematically periodic Kotlin mirror fallback for JVM/Robolectric unit tests.
 */
object NativePbrBakerBridge {

    // Recipe IDs synchronized 1:1 with `enum BakerRecipe` in `app/src/main/cpp/pbr_baker.cpp`
    const val RECIPE_MOSSY_GRASS_TURF = 0
    const val RECIPE_FOREST_FLOOR_LOAM = 1
    const val RECIPE_RIVER_GRAVEL_PEBBLES = 2
    const val RECIPE_ROCKY_MOUNTAIN_GROUND = 3
    const val RECIPE_RIPPLED_DESERT_SAND = 4
    const val RECIPE_FRESH_POWDER_SNOW = 5
    const val RECIPE_WET_DARK_MUD = 6
    const val RECIPE_CRACKED_DRY_EARTH = 7
    const val RECIPE_FINE_WOVEN_CLOTH = 8
    const val RECIPE_DENIM_TWILL = 9
    const val RECIPE_SILK_SATIN = 10
    const val RECIPE_VELVET_SUEDE_WOOL = 11
    const val RECIPE_FINE_PEBBLE_LEATHER = 12
    const val RECIPE_PLAID_TARTAN = 13
    const val RECIPE_WAFFLE_KNIT = 14
    const val RECIPE_RAW_BURLAP = 15
    const val RECIPE_BRICK_BLOCK = 16
    const val RECIPE_HERRINGBONE_COBBLE = 17
    const val RECIPE_CONCRETE_PLASTER = 18
    const val RECIPE_ASPHALT_BITUMEN = 19
    const val RECIPE_MARBLE_VEIN = 20
    const val RECIPE_GRANITE_SLATE_STONE = 21
    const val RECIPE_WOOD_PLANK_PARQUET = 22
    const val RECIPE_TREE_BARK = 23
    const val RECIPE_CERAMIC_TERRACOTTA = 24
    const val RECIPE_BRUSHED_METAL = 25
    const val RECIPE_RUSTED_HAMMERED_METAL = 26
    const val RECIPE_SKIN_SCALE_FUR_TECH = 27

    private val nativeLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("draftrig_native")
            true
        }.getOrDefault(false)
    }

    val isNativeAvailable: Boolean get() = nativeLoaded

    private external fun nativeBakePbrMaps(
        size: Int,
        recipeId: Int,
        subVariant: Int,
        baseColorArgb: Int,
        secondaryColorArgb: Int,
        roughness: Float,
        metallic: Float,
        bumpScale: Float,
        wear: Float,
        aoStrength: Float,
        weaveFreq: Float,
        anisotropy: Float,
        seed: Int,
        outAlbedo: IntArray,
        outNormal: IntArray,
        outRoughAoHeight: IntArray
    ): Boolean

    fun bakeMaps(
        size: Int,
        recipeId: Int,
        subVariant: Int,
        baseColorArgb: Int,
        secondaryColorArgb: Int,
        roughness: Float,
        metallic: Float,
        bumpScale: Float,
        wear: Float,
        aoStrength: Float,
        weaveFreq: Float,
        anisotropy: Float,
        seed: Int,
        cacheKey: String
    ): BakedPbrTextureSet {
        val dim = size.coerceIn(32, 1024)
        val total = dim * dim
        val outAlbedo = IntArray(total)
        val outNormal = IntArray(total)
        val outRoughAoHeight = IntArray(total)

        val t0 = System.nanoTime()
        var usedCpp = false
        if (nativeLoaded) {
            usedCpp = runCatching {
                nativeBakePbrMaps(
                    dim, recipeId, subVariant, baseColorArgb, secondaryColorArgb,
                    roughness, metallic, bumpScale, wear, aoStrength, weaveFreq, anisotropy, seed,
                    outAlbedo, outNormal, outRoughAoHeight
                )
            }.getOrDefault(false)
        }
        if (!usedCpp) {
            KotlinPeriodicPbrFallback.bake(
                dim, recipeId, subVariant, baseColorArgb, secondaryColorArgb,
                roughness, metallic, bumpScale, wear, aoStrength, weaveFreq, anisotropy, seed,
                outAlbedo, outNormal, outRoughAoHeight
            )
        }
        val elapsedMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
        return BakedPbrTextureSet(
            size = dim,
            albedoPixels = outAlbedo,
            normalPixels = outNormal,
            roughAoHeightPixels = outRoughAoHeight,
            cacheKey = cacheKey,
            bakeTimeMs = elapsedMs,
            usedNativeCpp = usedCpp
        )
    }
}

/**
 * High-level LRU + disk-cached PBR texture baker shared 1:1 by the OpenGL ES 3.0 Viewport
 * (`FilamentMaterialLibrary`) and the Studio Material Vault thumbnails (`MaterialThumbnailRenderer`).
 */
object StudioPbrTextureBaker {

    // Bounded 16 MB in-memory LRU cache (~8 full 512x512 triplets or ~32 256x256 triplets)
    private const val MAX_MEMORY_BYTES = 16 * 1024 * 1024
    private const val DISK_CACHE_DIR = "pbr_baked_v2"
    private const val DISK_CACHE_MAGIC = 0x50425232 // "PBR2"

    private val memoryCache = object : LruCache<String, BakedPbrTextureSet>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: BakedPbrTextureSet): Int = value.byteSize
    }

    /** Maps every one of the 64 Studio Material Vault IDs (and legacy pattern families) to `(recipeId, subVariant)`. */
    fun resolveRecipe(
        vaultMaterialId: String?,
        patternFamily: ProceduralPatternFamily,
        materialNameHint: String = ""
    ): Pair<Int, Int> {
        val id = vaultMaterialId?.trim()?.lowercase().orEmpty()
        if (id.isNotEmpty()) {
            when (id) {
                // Ground & Terrain (8)
                "mossy_grass_turf" -> return NativePbrBakerBridge.RECIPE_MOSSY_GRASS_TURF to 0
                "forest_floor_loam" -> return NativePbrBakerBridge.RECIPE_FOREST_FLOOR_LOAM to 0
                "river_gravel_pebbles" -> return NativePbrBakerBridge.RECIPE_RIVER_GRAVEL_PEBBLES to 0
                "rocky_mountain_ground" -> return NativePbrBakerBridge.RECIPE_ROCKY_MOUNTAIN_GROUND to 0
                "rippled_desert_sand" -> return NativePbrBakerBridge.RECIPE_RIPPLED_DESERT_SAND to 0
                "fresh_powder_snow" -> return NativePbrBakerBridge.RECIPE_FRESH_POWDER_SNOW to 0
                "wet_dark_mud" -> return NativePbrBakerBridge.RECIPE_WET_DARK_MUD to 0
                "cracked_dry_earth" -> return NativePbrBakerBridge.RECIPE_CRACKED_DRY_EARTH to 0

                // Textiles & Leather (14)
                "crimson_woven_cotton" -> return NativePbrBakerBridge.RECIPE_FINE_WOVEN_CLOTH to 0
                "windowpane_linen" -> return NativePbrBakerBridge.RECIPE_FINE_WOVEN_CLOTH to 1
                "denim_indigo" -> return NativePbrBakerBridge.RECIPE_DENIM_TWILL to 0
                "faded_vintage_denim" -> return NativePbrBakerBridge.RECIPE_DENIM_TWILL to 1
                "golden_silk_satin" -> return NativePbrBakerBridge.RECIPE_SILK_SATIN to 0
                "deep_teal_velvet" -> return NativePbrBakerBridge.RECIPE_VELVET_SUEDE_WOOL to 0
                "rust_suede" -> return NativePbrBakerBridge.RECIPE_VELVET_SUEDE_WOOL to 0
                "soft_charcoal_wool" -> return NativePbrBakerBridge.RECIPE_VELVET_SUEDE_WOOL to 1
                "boucle_fleece" -> return NativePbrBakerBridge.RECIPE_VELVET_SUEDE_WOOL to 1
                "smooth_saddle_leather" -> return NativePbrBakerBridge.RECIPE_FINE_PEBBLE_LEATHER to 0
                "worn_espresso_leather" -> return NativePbrBakerBridge.RECIPE_FINE_PEBBLE_LEATHER to 1
                "heritage_plaid_tartan" -> return NativePbrBakerBridge.RECIPE_PLAID_TARTAN to 0
                "warm_waffle_knit" -> return NativePbrBakerBridge.RECIPE_WAFFLE_KNIT to 0
                "raw_burlap_sackcloth" -> return NativePbrBakerBridge.RECIPE_RAW_BURLAP to 0

                // Brick & Block (5)
                "classic_red_brick", "weathered_old_brick" -> return NativePbrBakerBridge.RECIPE_BRICK_BLOCK to 0
                "cinder_concrete_block" -> return NativePbrBakerBridge.RECIPE_BRICK_BLOCK to 1
                "herringbone_paver" -> return NativePbrBakerBridge.RECIPE_HERRINGBONE_COBBLE to 0
                "cobblestone_street" -> return NativePbrBakerBridge.RECIPE_HERRINGBONE_COBBLE to 1

                // Concrete (5)
                "cracked_sidewalk_concrete" -> return NativePbrBakerBridge.RECIPE_CONCRETE_PLASTER to 1
                "smooth_architectural_concrete",
                "weathered_brutalist_concrete",
                "troweled_plaster_stucco",
                "exposed_aggregate_concrete" -> return NativePbrBakerBridge.RECIPE_CONCRETE_PLASTER to 0

                // Asphalt & Bitumen (3)
                "cracked_tar_bitumen" -> return NativePbrBakerBridge.RECIPE_ASPHALT_BITUMEN to 1
                "fresh_dark_asphalt", "worn_road_asphalt" -> return NativePbrBakerBridge.RECIPE_ASPHALT_BITUMEN to 0

                // Stone (6)
                "polished_white_marble", "dark_nero_marble" -> return NativePbrBakerBridge.RECIPE_MARBLE_VEIN to 0
                "layered_dark_slate" -> return NativePbrBakerBridge.RECIPE_GRANITE_SLATE_STONE to 1
                "mossy_ruin_stone" -> return NativePbrBakerBridge.RECIPE_GRANITE_SLATE_STONE to 2
                "speckled_grey_granite", "rough_limestone" -> return NativePbrBakerBridge.RECIPE_GRANITE_SLATE_STONE to 0

                // Wood (6)
                "polished_parquet_wood" -> return NativePbrBakerBridge.RECIPE_WOOD_PLANK_PARQUET to 1
                "rough_pine_bark", "charred_cedar" -> return NativePbrBakerBridge.RECIPE_TREE_BARK to 0
                "warm_oak_planks", "dark_walnut_grain", "weathered_barn_wood" -> return NativePbrBakerBridge.RECIPE_WOOD_PLANK_PARQUET to 0

                // Ceramic (4)
                "terracotta_roof_tile" -> return NativePbrBakerBridge.RECIPE_CERAMIC_TERRACOTTA to 1
                "porcelain_mosaic_tile" -> return NativePbrBakerBridge.RECIPE_CERAMIC_TERRACOTTA to 2
                "glazed_subway_ceramic", "matte_clay_ceramic" -> return NativePbrBakerBridge.RECIPE_CERAMIC_TERRACOTTA to 0

                // Metal (5)
                "brushed_stainless_steel", "polished_24k_gold", "anodized_gunmetal" -> return NativePbrBakerBridge.RECIPE_BRUSHED_METAL to 0
                "corroded_rusty_iron" -> return NativePbrBakerBridge.RECIPE_RUSTED_HAMMERED_METAL to 0
                "hammered_copper" -> return NativePbrBakerBridge.RECIPE_RUSTED_HAMMERED_METAL to 1

                // Organic & Skin, Plastic & Rubber, Paper & Card, Technical (8)
                "human_skin_micro_pores" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 0
                "reptile_armor_scales" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 1
                "soft_wool_fur" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 2
                "woven_carbon_fiber" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 3
                "corrugated_cardboard", "textured_craft_paper" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 4
                "treaded_tire_rubber" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 5
                "matte_polymer_plastic" -> return NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 6
            }
        }

        // Fallback via ProceduralPatternFamily (also handles legacy 13 ProceduralPbrType)
        val hint = materialNameHint.lowercase()
        return when (patternFamily) {
            ProceduralPatternFamily.WOOD_PLANK -> NativePbrBakerBridge.RECIPE_WOOD_PLANK_PARQUET to 0
            ProceduralPatternFamily.BRICK_WALL -> NativePbrBakerBridge.RECIPE_BRICK_BLOCK to 0
            ProceduralPatternFamily.STONE_COBBLE -> NativePbrBakerBridge.RECIPE_HERRINGBONE_COBBLE to 1
            ProceduralPatternFamily.CONCRETE_WORN -> NativePbrBakerBridge.RECIPE_CONCRETE_PLASTER to 0
            ProceduralPatternFamily.BRUSHED_METAL -> NativePbrBakerBridge.RECIPE_BRUSHED_METAL to 0
            ProceduralPatternFamily.RUSTED_IRON -> NativePbrBakerBridge.RECIPE_RUSTED_HAMMERED_METAL to 0
            ProceduralPatternFamily.MARBLE_VEIN -> NativePbrBakerBridge.RECIPE_MARBLE_VEIN to 0
            ProceduralPatternFamily.FABRIC_WEAVE -> NativePbrBakerBridge.RECIPE_FINE_WOVEN_CLOTH to 0
            ProceduralPatternFamily.TERRACOTTA_ROOF -> NativePbrBakerBridge.RECIPE_CERAMIC_TERRACOTTA to 1
            ProceduralPatternFamily.ASPHALT_ROAD -> NativePbrBakerBridge.RECIPE_ASPHALT_BITUMEN to 0
            ProceduralPatternFamily.BARK_TREE -> NativePbrBakerBridge.RECIPE_TREE_BARK to 0
            ProceduralPatternFamily.SAND_RIPPLE -> NativePbrBakerBridge.RECIPE_RIPPLED_DESERT_SAND to 0
            ProceduralPatternFamily.SKIN_MICRO_PORES -> NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 0
            ProceduralPatternFamily.PLAID_TARTAN -> NativePbrBakerBridge.RECIPE_PLAID_TARTAN to 0
            ProceduralPatternFamily.WAFFLE_KNIT -> NativePbrBakerBridge.RECIPE_WAFFLE_KNIT to 0
            ProceduralPatternFamily.LEATHER_PEBBLE -> NativePbrBakerBridge.RECIPE_FINE_PEBBLE_LEATHER to 0
            ProceduralPatternFamily.VORONOI_CRACK_EARTH -> NativePbrBakerBridge.RECIPE_CRACKED_DRY_EARTH to 0
            ProceduralPatternFamily.ORGANIC_LOAM_MOSS -> when {
                hint.contains("grass") || hint.contains("turf") -> NativePbrBakerBridge.RECIPE_MOSSY_GRASS_TURF to 0
                hint.contains("snow") -> NativePbrBakerBridge.RECIPE_FRESH_POWDER_SNOW to 0
                hint.contains("mud") -> NativePbrBakerBridge.RECIPE_WET_DARK_MUD to 0
                else -> NativePbrBakerBridge.RECIPE_FOREST_FLOOR_LOAM to 0
            }
            ProceduralPatternFamily.TILE_MOSAIC -> NativePbrBakerBridge.RECIPE_CERAMIC_TERRACOTTA to 2
            ProceduralPatternFamily.REPTILE_SCALE_FUR -> NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 1
            ProceduralPatternFamily.CARBON_TWILL -> NativePbrBakerBridge.RECIPE_SKIN_SCALE_FUR_TECH to 3
        }
    }

    fun bakeForVaultMaterial(
        material: StudioVaultMaterial,
        paramsOverride: VaultPbrParams? = null,
        size: Int = 256,
        context: Context? = null
    ): BakedPbrTextureSet {
        val p = paramsOverride ?: material.pbrParams
        val (recipeId, subVariant) = resolveRecipe(material.id, p.patternType, material.displayName)
        val seed = (material.id.hashCode() and 0x7FFFFFFF) + 17
        return getOrBake(
            size = size,
            recipeId = recipeId,
            subVariant = subVariant,
            baseColor = p.baseColor,
            secondaryColor = p.secondaryColor,
            roughness = p.roughness,
            metallic = p.metallic,
            bumpScale = p.bumpScale,
            wear = p.wearAmount,
            aoStrength = p.aoStrength,
            weaveFreq = p.weaveFrequency,
            anisotropy = p.foldAnisotropy,
            seed = seed,
            context = context
        )
    }

    fun bakeForMaterialData(
        material: MaterialData,
        size: Int = 512,
        context: Context? = null
    ): BakedPbrTextureSet {
        val vaultItem = material.vaultMaterialId?.let { StudioMaterialVaultCatalog.findById(it) }
        val patternFamily = when {
            material.proceduralPatternId > 0 -> ProceduralPatternFamily.fromId(material.proceduralPatternId)
            material.proceduralPbrType != ProceduralPbrType.NONE ->
                ProceduralPatternFamily.fromId(material.proceduralPbrType.shaderId)
            vaultItem != null -> vaultItem.pbrParams.patternType
            else -> ProceduralPatternFamily.CONCRETE_WORN
        }
        val (recipeId, subVariant) = resolveRecipe(
            vaultMaterialId = material.vaultMaterialId,
            patternFamily = patternFamily,
            materialNameHint = material.name
        )
        val baseCol = if (material.proceduralTintColor != 0xFFFFFFFFL && material.proceduralTintColor != 0L) {
            material.proceduralTintColor
        } else {
            material.baseColor
        }
        val secCol = if (material.proceduralSecondaryColor != 0xFF888888L) {
            material.proceduralSecondaryColor
        } else {
            vaultItem?.pbrParams?.secondaryColor ?: deriveSecondaryColor(baseCol)
        }
        val seedSource = material.vaultMaterialId ?: "${patternFamily.name}_${material.name}"
        val seed = (seedSource.hashCode() and 0x7FFFFFFF) + 17
        return getOrBake(
            size = size,
            recipeId = recipeId,
            subVariant = subVariant,
            baseColor = baseCol,
            secondaryColor = secCol,
            roughness = material.roughness,
            metallic = material.metallic,
            bumpScale = material.proceduralBumpStrength.coerceAtLeast(0.15f),
            wear = material.proceduralWear,
            aoStrength = material.aoStrength,
            weaveFreq = material.proceduralWeaveFreq,
            anisotropy = material.proceduralAnisotropy,
            seed = seed,
            context = context
        )
    }

    private fun getOrBake(
        size: Int,
        recipeId: Int,
        subVariant: Int,
        baseColor: Long,
        secondaryColor: Long,
        roughness: Float,
        metallic: Float,
        bumpScale: Float,
        wear: Float,
        aoStrength: Float,
        weaveFreq: Float,
        anisotropy: Float,
        seed: Int,
        context: Context?
    ): BakedPbrTextureSet {
        val dim = size.coerceIn(32, 1024)
        val key = buildCacheKey(
            dim, recipeId, subVariant, baseColor, secondaryColor,
            roughness, metallic, bumpScale, wear, aoStrength, weaveFreq, anisotropy, seed
        )
        memoryCache.get(key)?.let { return it }

        if (context != null) {
            readDiskCache(context, key, dim)?.let { cached ->
                memoryCache.put(key, cached)
                return cached
            }
        }

        val baked = NativePbrBakerBridge.bakeMaps(
            size = dim,
            recipeId = recipeId,
            subVariant = subVariant,
            baseColorArgb = baseColor.toInt(),
            secondaryColorArgb = secondaryColor.toInt(),
            roughness = roughness,
            metallic = metallic,
            bumpScale = bumpScale,
            wear = wear,
            aoStrength = aoStrength,
            weaveFreq = weaveFreq,
            anisotropy = anisotropy,
            seed = seed,
            cacheKey = key
        )
        memoryCache.put(key, baked)
        if (context != null) {
            writeDiskCache(context, key, baked)
        }
        return baked
    }

    private fun buildCacheKey(
        dim: Int,
        recipeId: Int,
        subVariant: Int,
        baseColor: Long,
        secondaryColor: Long,
        roughness: Float,
        metallic: Float,
        bumpScale: Float,
        wear: Float,
        aoStrength: Float,
        weaveFreq: Float,
        anisotropy: Float,
        seed: Int
    ): String {
        val rQ = (roughness * 100f).toInt()
        val mQ = (metallic * 100f).toInt()
        val bQ = (bumpScale * 100f).toInt()
        val wQ = (wear * 100f).toInt()
        val aQ = (aoStrength * 100f).toInt()
        val fQ = (weaveFreq * 100f).toInt()
        val anQ = (anisotropy * 100f).toInt()
        return "pbr_${dim}_${recipeId}_${subVariant}_${(baseColor and 0xFFFFFF).toString(16)}_${(secondaryColor and 0xFFFFFF).toString(16)}_${rQ}_${mQ}_${bQ}_${wQ}_${aQ}_${fQ}_${anQ}_${seed}"
    }

    private fun deriveSecondaryColor(baseColor: Long): Long {
        val r = (((baseColor shr 16) and 0xFF) * 0.62f).toInt().coerceIn(0, 255)
        val g = (((baseColor shr 8) and 0xFF) * 0.62f).toInt().coerceIn(0, 255)
        val b = ((baseColor and 0xFF) * 0.62f).toInt().coerceIn(0, 255)
        return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    private fun readDiskCache(context: Context, key: String, expectedDim: Int): BakedPbrTextureSet? {
        return runCatching {
            val dir = File(context.cacheDir, DISK_CACHE_DIR)
            val file = File(dir, "${key.hashCode().toUInt().toString(16)}_$expectedDim.bin")
            if (!file.exists()) return null
            DataInputStream(file.inputStream().buffered()).use { dis ->
                if (dis.readInt() != DISK_CACHE_MAGIC) return null
                val dim = dis.readInt()
                if (dim != expectedDim) return null
                val total = dim * dim
                val a = IntArray(total) { dis.readInt() }
                val n = IntArray(total) { dis.readInt() }
                val rah = IntArray(total) { dis.readInt() }
                BakedPbrTextureSet(dim, a, n, rah, key, 0L, usedNativeCpp = true)
            }
        }.getOrNull()
    }

    private fun writeDiskCache(context: Context, key: String, set: BakedPbrTextureSet) {
        runCatching {
            val dir = File(context.cacheDir, DISK_CACHE_DIR)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "${key.hashCode().toUInt().toString(16)}_${set.size}.bin")
            DataOutputStream(file.outputStream().buffered()).use { dos ->
                dos.writeInt(DISK_CACHE_MAGIC)
                dos.writeInt(set.size)
                for (p in set.albedoPixels) dos.writeInt(p)
                for (p in set.normalPixels) dos.writeInt(p)
                for (p in set.roughAoHeightPixels) dos.writeInt(p)
            }
        }
    }

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }
}

/**
 * Exact mathematically periodic Kotlin mirror of `pbr_baker.cpp` used ONLY when the Android
 * native `.so` is unavailable (such as host JVM Robolectric unit tests). On Android devices,
 * `NativePbrBakerBridge` always runs the optimized C++17 NDK implementation in `pbr_baker.cpp`.
 */
private object KotlinPeriodicPbrFallback {
    private const val TWO_PI = 6.2831855f

    private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v
    private fun lerpf(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun fractf(x: Float): Float = x - floor(x)
    private fun smoothstepf(e0: Float, e1: Float, x: Float): Float {
        val d = e1 - e0
        if (abs(d) < 1e-6f) return if (x >= e1) 1f else 0f
        val t = clamp01((x - e0) / d)
        return t * t * (3f - 2f * t)
    }
    private fun wrapInt(v: Int, period: Int): Int {
        val r = v % period
        return if (r < 0) r + period else r
    }
    private fun wangHash(v: Int): Int {
        var x = v
        x = (x xor 61) xor (x ushr 16)
        x *= 9
        x = x xor (x ushr 4)
        x *= 0x27d4eb2d
        x = x xor (x ushr 15)
        return x
    }
    private fun tileHashU32(ix: Int, iy: Int, px: Int, py: Int, seed: Int): Int {
        val wx = wrapInt(ix, px)
        val wy = wrapInt(iy, py)
        return wangHash(wx * 374761393 + wy * 668265263 + seed * -2048144777)
    }
    private fun tileHash(ix: Int, iy: Int, px: Int, py: Int, seed: Int): Float =
        (tileHashU32(ix, iy, px, py, seed) and 0x00FFFFFF) * (1f / 16777216f)

    private fun tileValueNoise(u: Float, v: Float, px: Int, py: Int, seed: Int): Float {
        val fx = u * px
        val fy = v * py
        val ix = floor(fx).toInt()
        val iy = floor(fy).toInt()
        val tx = fx - ix
        val ty = fy - iy
        val ux = tx * tx * (3f - 2f * tx)
        val uy = ty * ty * (3f - 2f * ty)
        val n00 = tileHash(ix, iy, px, py, seed)
        val n10 = tileHash(ix + 1, iy, px, py, seed)
        val n01 = tileHash(ix, iy + 1, px, py, seed)
        val n11 = tileHash(ix + 1, iy + 1, px, py, seed)
        return lerpf(lerpf(n00, n10, ux), lerpf(n01, n11, ux), uy)
    }

    private fun tileFbm(u: Float, v: Float, basePx: Int, basePy: Int, octaves: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var px = basePx
        var py = basePy
        for (i in 0 until octaves) {
            sum += tileValueNoise(u, v, px, py, seed + i * 1013) * amp
            norm += amp
            amp *= 0.5f
            px = px shl 1
            py = py shl 1
        }
        return sum / max(norm, 1e-5f)
    }

    private fun tileVoronoiF1F2Rand(u: Float, v: Float, cx: Int, cy: Int, jitter: Float, seed: Int, out: FloatArray) {
        val fx = u * cx
        val fy = v * cy
        val ix = floor(fx).toInt()
        val iy = floor(fy).toInt()
        val lx = fx - ix
        val ly = fy - iy
        var best1 = 99f
        var best2 = 99f
        var bestHash = 0
        for (oy in -1..1) {
            for (ox in -1..1) {
                val h = tileHashU32(ix + ox, iy + oy, cx, cy, seed)
                val rx = (h and 0xFFF) * (1f / 4096f)
                val ry = ((h ushr 12) and 0xFFF) * (1f / 4096f)
                val px = ox + 0.5f + (rx - 0.5f) * jitter
                val py = oy + 0.5f + (ry - 0.5f) * jitter
                val dx = px - lx
                val dy = py - ly
                val d2 = dx * dx + dy * dy
                if (d2 < best1) {
                    best2 = best1
                    best1 = d2
                    bestHash = h
                } else if (d2 < best2) {
                    best2 = d2
                }
            }
        }
        out[0] = sqrt(best1)
        out[1] = sqrt(best2)
        out[2] = (bestHash and 0xFFFF) * (1f / 65536f)
    }

    private fun packArgb(r: Float, g: Float, b: Float): Int {
        val ir = (clamp01(r) * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ig = (clamp01(g) * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ib = (clamp01(b) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
    }

    fun bake(
        dim: Int,
        recipeId: Int,
        subVariant: Int,
        baseColorArgb: Int,
        secondaryColorArgb: Int,
        roughness: Float,
        metallic: Float,
        bumpScale: Float,
        wear: Float,
        aoStrength: Float,
        weaveFreq: Float,
        anisotropy: Float,
        seed: Int,
        outAlbedo: IntArray,
        outNormal: IntArray,
        outRoughAoHeight: IntArray
    ) {
        val bR = ((baseColorArgb ushr 16) and 0xFF) / 255f
        val bG = ((baseColorArgb ushr 8) and 0xFF) / 255f
        val bB = (baseColorArgb and 0xFF) / 255f
        val sR = ((secondaryColorArgb ushr 16) and 0xFF) / 255f
        val sG = ((secondaryColorArgb ushr 8) and 0xFF) / 255f
        val sB = (secondaryColorArgb and 0xFF) / 255f
        val w = clamp01(wear)
        val wf = max(weaveFreq, 0.5f)
        val total = dim * dim
        val heightBuf = FloatArray(total)
        val roughBuf = FloatArray(total)
        val aoBuf = FloatArray(total)
        val vor = FloatArray(3)
        val invDim = 1f / dim

        for (y in 0 until dim) {
            val v = y * invDim
            val rowOff = y * dim
            for (x in 0 until dim) {
                val u = x * invDim
                var r = bR
                var g = bG
                var b = bB
                var h = 0.5f
                var ro = clamp01(roughness)
                var ao = 1f

                when (recipeId) {
                    NativePbrBakerBridge.RECIPE_MOSSY_GRASS_TURF -> {
                        val macro = tileFbm(u, v, 6, 6, 3, seed + 11)
                        val b1 = tileValueNoise(fractf(u + v * 0.25f), v, 96, 24, seed + 23)
                        val b2 = tileValueNoise(u, fractf(v + u * 0.5f), 28, 96, seed + 47)
                        val fine = tileValueNoise(u, v, 128, 128, seed + 97)
                        val bladeRaw = max(b1, b2) * 0.78f + fine * 0.22f
                        val blades = smoothstepf(0.30f, 0.78f, bladeRaw)
                        val sunlitTip = smoothstepf(0.55f, 0.94f, max(b1, b2) * 0.72f + fine * 0.28f)
                        val dryHue = tileFbm(u, v, 10, 10, 2, seed + 131)
                        val cover = clamp01(blades * (0.34f + 0.66f * smoothstepf(0.28f, 0.62f, macro)) * (1f - w * 0.35f))
                        val gR = clamp01(lerpf(bR * 0.56f, bR * 1.44f + 0.10f * dryHue + 0.08f * sunlitTip, blades))
                        val gG = clamp01(lerpf(bG * 0.60f, bG * 1.48f + 0.11f * sunlitTip, blades))
                        val gB = clamp01(lerpf(bB * 0.50f, bB * 1.18f + 0.03f * sunlitTip, blades))
                        r = lerpf(sR * 0.44f, gR, cover)
                        g = lerpf(sG * 0.44f, gG, cover)
                        b = lerpf(sB * 0.40f, gB, cover)
                        h = clamp01(0.12f + cover * 0.64f + max(b1, b2) * 0.24f)
                        ro = clamp01(lerpf(0.94f, 0.72f, blades))
                        ao = clamp01(0.48f + 0.52f * h)
                    }
                    NativePbrBakerBridge.RECIPE_FOREST_FLOOR_LOAM -> {
                        val soil = tileFbm(u, v, 8, 8, 4, seed + 13)
                        val grit = tileFbm(u, v, 48, 48, 2, seed + 37)
                        val twigA = smoothstepf(0.72f, 0.88f, tileValueNoise(fractf(u + v * 0.5f), v, 96, 18, seed + 89))
                        val twigB = smoothstepf(0.74f, 0.90f, tileValueNoise(u, fractf(v - u * 0.5f), 20, 92, seed + 113))
                        val litter = clamp01((twigA + twigB) * 0.78f)
                        val humus = clamp01(soil * 0.60f + grit * 0.40f)
                        r = clamp01(lerpf(lerpf(sR * 0.46f, bR * 1.28f, humus), bR * 1.56f + 0.14f, litter * 0.65f))
                        g = clamp01(lerpf(lerpf(sG * 0.45f, bG * 1.24f, humus), bG * 1.32f + 0.08f, litter * 0.65f))
                        b = clamp01(lerpf(lerpf(sB * 0.42f, bB * 1.18f, humus), bB * 0.94f + 0.02f, litter * 0.65f))
                        h = clamp01(0.16f + humus * 0.54f + litter * 0.18f)
                        ro = clamp01(roughness + (0.5f - grit) * 0.16f - litter * 0.08f)
                        ao = clamp01(0.50f + 0.50f * h)
                    }
                    NativePbrBakerBridge.RECIPE_RIVER_GRAVEL_PEBBLES -> {
                        tileVoronoiF1F2Rand(u, v, 14, 14, 0.90f, seed + 17, vor)
                        val pebble = smoothstepf(0.04f, 0.20f, vor[1] - vor[0])
                        val shade = 0.76f + 0.48f * vor[2]
                        r = lerpf(sR * 0.62f, bR * shade, pebble)
                        g = lerpf(sG * 0.62f, bG * shade, pebble)
                        b = lerpf(sB * 0.62f, bB * shade, pebble)
                        h = clamp01(0.10f + pebble * 0.75f)
                        ro = clamp01(lerpf(0.90f, roughness, pebble))
                        ao = clamp01(0.45f + 0.55f * pebble)
                    }
                    NativePbrBakerBridge.RECIPE_ROCKY_MOUNTAIN_GROUND,
                    NativePbrBakerBridge.RECIPE_CRACKED_DRY_EARTH -> {
                        tileVoronoiF1F2Rand(u, v, 8, 8, 0.86f, seed + 29, vor)
                        val crack = 1f - smoothstepf(0.02f, 0.085f + w * 0.04f, vor[1] - vor[0])
                        val strata = tileFbm(u, v, 10, 10, 4, seed + 53)
                        r = lerpf(lerpf(sR, bR, strata), sR * 0.42f, crack)
                        g = lerpf(lerpf(sG, bG, strata), sG * 0.40f, crack)
                        b = lerpf(lerpf(sB, bB, strata), sB * 0.38f, crack)
                        h = clamp01((0.40f + 0.50f * strata) * (1f - crack * 0.82f))
                        ao = clamp01(1f - crack * 0.70f)
                    }
                    NativePbrBakerBridge.RECIPE_RIPPLED_DESERT_SAND -> {
                        val warp = tileFbm(u, v, 4, 4, 2, seed + 19) * 0.08f
                        val rip = 0.5f + 0.5f * sin((v * 10f + warp) * TWO_PI)
                        val grain = tileValueNoise(u, v, 128, 128, seed + 79)
                        r = lerpf(sR, bR, rip * 0.75f + grain * 0.25f)
                        g = lerpf(sG, bG, rip * 0.75f + grain * 0.25f)
                        b = lerpf(sB, bB, rip * 0.75f + grain * 0.25f)
                        h = clamp01(0.25f + rip * 0.62f + grain * 0.13f)
                    }
                    NativePbrBakerBridge.RECIPE_FRESH_POWDER_SNOW -> {
                        val drift = tileFbm(u, v, 6, 6, 3, seed + 41)
                        val sparkle = smoothstepf(0.92f, 0.99f, tileValueNoise(u, v, 128, 128, seed + 83))
                        r = clamp01(lerpf(sR, bR, drift) + sparkle * 0.18f)
                        g = clamp01(lerpf(sG, bG, drift) + sparkle * 0.18f)
                        b = clamp01(lerpf(sB, bB, drift) + sparkle * 0.20f)
                        h = clamp01(0.35f + drift * 0.55f)
                        ro = clamp01(lerpf(roughness, 0.12f, sparkle))
                    }
                    NativePbrBakerBridge.RECIPE_WET_DARK_MUD -> {
                        val clump = tileFbm(u, v, 10, 10, 4, seed + 31)
                        val puddle = smoothstepf(0.46f, 0.30f, clump)
                        r = lerpf(bR * (0.78f + 0.40f * clump), sR * 0.74f, puddle)
                        g = lerpf(bG * (0.78f + 0.40f * clump), sG * 0.74f, puddle)
                        b = lerpf(bB * (0.78f + 0.40f * clump), sB * 0.78f, puddle)
                        h = clamp01(lerpf(0.28f + clump * 0.62f, 0.12f, puddle))
                        ro = clamp01(lerpf(roughness + 0.16f, 0.08f, puddle))
                    }
                    NativePbrBakerBridge.RECIPE_FINE_WOVEN_CLOTH,
                    NativePbrBakerBridge.RECIPE_DENIM_TWILL,
                    NativePbrBakerBridge.RECIPE_SILK_SATIN,
                    NativePbrBakerBridge.RECIPE_VELVET_SUEDE_WOOL,
                    NativePbrBakerBridge.RECIPE_PLAID_TARTAN,
                    NativePbrBakerBridge.RECIPE_WAFFLE_KNIT,
                    NativePbrBakerBridge.RECIPE_RAW_BURLAP -> {
                        val freq = (32f * wf).toInt().coerceIn(24, 144)
                        val warp = 0.5f + 0.5f * cos(u * freq * TWO_PI)
                        val weft = 0.5f + 0.5f * cos(v * freq * TWO_PI)
                        val twill = 0.5f + 0.5f * sin((u * freq + v * freq) * TWO_PI)
                        val weave = if (recipeId == NativePbrBakerBridge.RECIPE_DENIM_TWILL) twill else max(warp, weft)
                        val fiber = tileValueNoise(u, v, 96, 96, seed + 59)
                        val mixT = clamp01(weave * 0.72f + fiber * 0.28f)
                        r = lerpf(sR, bR, mixT)
                        g = lerpf(sG, bG, mixT)
                        b = lerpf(sB, bB, mixT)
                        h = clamp01(0.25f + weave * 0.58f + fiber * 0.17f)
                        ro = clamp01(roughness + (0.5f - weave) * 0.14f + (fiber - 0.5f) * 0.08f)
                        ao = clamp01(0.66f + 0.34f * weave)
                    }
                    NativePbrBakerBridge.RECIPE_FINE_PEBBLE_LEATHER -> {
                        // Ultra-fine organic leather pebble grain (52x52 cells, never giant cobbles!)
                        val cells = (44f + 12f * wf).toInt().coerceIn(40, 72)
                        tileVoronoiF1F2Rand(u, v, cells, cells, 0.84f, seed + 67, vor)
                        val crease = 1f - smoothstepf(0.03f, 0.16f, vor[1] - vor[0])
                        val micro = tileValueNoise(u, v, 96, 96, seed + 101)
                        val sheen = 0.90f + 0.18f * vor[2]
                        r = lerpf(bR * sheen, sR * 0.72f, crease * 0.55f) * (0.94f + 0.12f * micro)
                        g = lerpf(bG * sheen, sG * 0.72f, crease * 0.55f) * (0.94f + 0.12f * micro)
                        b = lerpf(bB * sheen, sB * 0.72f, crease * 0.55f) * (0.94f + 0.12f * micro)
                        h = clamp01(0.72f - crease * 0.44f + micro * 0.12f)
                        ro = clamp01(roughness + crease * 0.18f)
                        ao = clamp01(1f - crease * 0.42f)
                    }
                    else -> {
                        val f1 = tileFbm(u, v, 8, 8, 4, seed + recipeId * 37 + subVariant * 13)
                        val f2 = tileValueNoise(u, v, 64, 64, seed + recipeId * 71)
                        val t = clamp01(f1 * 0.72f + f2 * 0.28f)
                        r = lerpf(sR, bR, t)
                        g = lerpf(sG, bG, t)
                        b = lerpf(sB, bB, t)
                        h = clamp01(0.20f + t * 0.68f)
                        ro = clamp01(roughness + (0.5f - t) * 0.16f)
                        ao = clamp01(0.60f + 0.40f * h)
                    }
                }

                val idx = rowOff + x
                outAlbedo[idx] = packArgb(r, g, b)
                heightBuf[idx] = h
                roughBuf[idx] = ro
                aoBuf[idx] = ao
            }
        }

        // Wrapped Sobel tangent-space normal + cavity AO
        val normalStrength = max(0.35f, bumpScale * 2.8f)
        val aoAmt = clamp01(aoStrength)
        for (y in 0 until dim) {
            val ym1 = if (y == 0) dim - 1 else y - 1
            val yp1 = if (y == dim - 1) 0 else y + 1
            val r0 = ym1 * dim
            val r1 = y * dim
            val r2 = yp1 * dim
            for (x in 0 until dim) {
                val xm1 = if (x == 0) dim - 1 else x - 1
                val xp1 = if (x == dim - 1) 0 else x + 1
                val h00 = heightBuf[r0 + xm1]; val h10 = heightBuf[r0 + x]; val h20 = heightBuf[r0 + xp1]
                val h01 = heightBuf[r1 + xm1]; val h11 = heightBuf[r1 + x]; val h21 = heightBuf[r1 + xp1]
                val h02 = heightBuf[r2 + xm1]; val h12 = heightBuf[r2 + x]; val h22 = heightBuf[r2 + xp1]
                val gx = (h20 + 2f * h21 + h22) - (h00 + 2f * h01 + h02)
                val gy = (h02 + 2f * h12 + h22) - (h00 + 2f * h10 + h20)
                var nx = -gx * normalStrength
                var ny = -gy * normalStrength
                var nz = 1f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx = nx * invLen * 0.5f + 0.5f
                ny = ny * invLen * 0.5f + 0.5f
                nz = nz * invLen * 0.5f + 0.5f
                val idx = r1 + x
                outNormal[idx] = packArgb(nx, ny, nz)
                val avgNeigh = (h00 + h10 + h20 + h01 + h21 + h02 + h12 + h22) * 0.125f
                val cavity = clamp01(1f - max(0f, avgNeigh - h11) * 3.8f)
                val combinedAo = lerpf(1f, aoBuf[idx] * cavity, aoAmt)
                outRoughAoHeight[idx] = packArgb(roughBuf[idx], combinedAo, h11)
            }
        }
    }
}
