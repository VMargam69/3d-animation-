package com.example.engine.filament

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.engine.model.MaterialData
import com.example.engine.model.ShadingMode
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.UbershaderProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

enum class FilamentShaderKind(val id: String) {
    PBR_LIT_PRO("pbr_lit_pro"),
    SUBSURFACE_SKIN("subsurface_skin"),
    CLOTH_SHEEN("cloth_sheen"),
    GLASS_REFRACTIVE("glass_refractive"),
    TOON_CEL("toon_cel")
}

/**
 * Offline disk-cached Filament 1.82.0 Material Library.
 *
 * Strategy:
 * 1. Instant frame-1 rendering via shared `UbershaderProvider` pool (`<= 12` variants max).
 * 2. Background `Dispatchers.Default` compilation of 5 custom `MaterialBuilder` shaders
 *    (`pbr_lit_pro`, `subsurface_skin`, `cloth_sheen`, `glass_refractive`, `toon_cel`) cached
 *    to `cacheDir/filament_mat_cache_v182/<shader>_<backend>.filamat` for zero-lag subsequent boots.
 * 3. Hot-swap onto the render thread via `flushCompiledMaterials(engine)`.
 * 4. Bounded LRU `Texture` cache (SRGB8_A8 for color/emissive, RGBA8 linear for PBR data maps).
 */
class FilamentMaterialLibrary(
    private val context: Context?
) {

    companion object {
        private const val TAG = "FilamentMatLib"
        const val CACHE_VERSION = "v182"
        const val CACHE_DIR_NAME = "filament_mat_cache_$CACHE_VERSION"
        const val MAX_UBERSHADER_VARIANTS = 12
        const val MAX_TEXTURE_CACHE_ENTRIES = 32
        private val matBuilderInitialized = AtomicBoolean(false)

        /**
         * Pure, unit-testable disk cache filename generator versioned by Filament release and backend.
         */
        fun buildCacheFileName(
            shaderKind: FilamentShaderKind,
            backendChoice: FilamentBackendChoice
        ): String {
            val apiTag = when (backendChoice) {
                FilamentBackendChoice.VULKAN -> "vulkan"
                FilamentBackendChoice.OPENGL -> "opengl"
            }
            return "${shaderKind.id}_${apiTag}_$CACHE_VERSION.filamat"
        }

        /**
         * Pure, unit-testable material-to-shader classifier.
         */
        fun resolveShaderKind(
            material: MaterialData,
            shadingMode: ShadingMode
        ): FilamentShaderKind {
            if (shadingMode == ShadingMode.TOON || material.shaderStyle.equals("TOON", ignoreCase = true)) {
                return FilamentShaderKind.TOON_CEL
            }
            val style = material.shaderStyle.uppercase()
            if (style.contains("GLASS") || style.contains("WATER") ||
                (material.opacity < 0.88f && material.ior >= 1.25f)
            ) {
                return FilamentShaderKind.GLASS_REFRACTIVE
            }
            if (style.contains("CLOTH") || style.contains("FABRIC") || style.contains("VELVET") ||
                material.proceduralWeaveFreq > 1.5f
            ) {
                return FilamentShaderKind.CLOTH_SHEEN
            }
            if (material.subsurface > 0.12f || !material.skinPreset.isNullOrBlank() || style.contains("SKIN")) {
                return FilamentShaderKind.SUBSURFACE_SKIN
            }
            return FilamentShaderKind.PBR_LIT_PRO
        }

        fun srgbChannelToLinear(c: Float): Float {
            val v = c.coerceIn(0f, 1f)
            return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }

        fun argbToLinearRgb(argb: Long): FloatArray {
            val r = srgbChannelToLinear(((argb shr 16) and 0xFF) / 255f)
            val g = srgbChannelToLinear(((argb shr 8) and 0xFF) / 255f)
            val b = srgbChannelToLinear((argb and 0xFF) / 255f)
            return floatArrayOf(r, g, b)
        }
    }

    private data class PendingMaterialPayload(
        val kind: FilamentShaderKind,
        val bytes: ByteArray
    )

    private var ubershaderProvider: UbershaderProvider? = null
    private val ubershaderPool = LinkedHashMap<Int, MaterialInstance>(MAX_UBERSHADER_VARIANTS, 0.75f, true)
    private val customMaterials = HashMap<FilamentShaderKind, Material>()
    private val customMaterialInstances = HashMap<FilamentShaderKind, MutableList<MaterialInstance>>()
    private val pendingPayloads = ConcurrentLinkedQueue<PendingMaterialPayload>()
    private val textureCache = LinkedHashMap<String, Texture>(MAX_TEXTURE_CACHE_ENTRIES, 0.75f, true)
    private val failedTexturePaths = HashSet<String>()
    private var defaultWhiteTexture: Texture? = null
    private var defaultNormalTexture: Texture? = null
    private var defaultSampler: TextureSampler? = null
    private var compileScope: CoroutineScope? = null
    private var generationVersion: Int = 0
    private val compileStarted = AtomicBoolean(false)

    val customShaderGeneration: Int
        get() = generationVersion

    fun isCustomShaderReady(kind: FilamentShaderKind): Boolean = customMaterials.containsKey(kind)

    fun warmUpAsync(engine: Engine, backendChoice: FilamentBackendChoice) {
        if (ubershaderProvider == null) {
            try {
                ubershaderProvider = UbershaderProvider(engine)
            } catch (t: Throwable) {
                Log.w(TAG, "UbershaderProvider init warning: ${t.message}")
            }
        }
        ensureFallbackTextures(engine)
        if (compileStarted.getAndSet(true)) return

        val cacheDir = context?.let { File(it.cacheDir, CACHE_DIR_NAME) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        compileScope = scope

        scope.launch {
            try {
                cacheDir?.mkdirs()
                for (kind in FilamentShaderKind.entries) {
                    val file = cacheDir?.let { File(it, buildCacheFileName(kind, backendChoice)) }
                    val cachedBytes = if (file != null && file.exists() && file.length() > 64L) {
                        try {
                            file.readBytes()
                        } catch (_: Throwable) {
                            null
                        }
                    } else null

                    val payloadBytes = cachedBytes ?: compileShaderOffline(kind, backendChoice)?.also { fresh ->
                        if (file != null) {
                            try {
                                val tmp = File(file.parentFile, "${file.name}.tmp")
                                tmp.writeBytes(fresh)
                                tmp.renameTo(file)
                            } catch (t: Throwable) {
                                Log.w(TAG, "Shader cache write skipped for ${kind.id}: ${t.message}")
                            }
                        }
                    }

                    if (payloadBytes != null && payloadBytes.isNotEmpty()) {
                        pendingPayloads.add(PendingMaterialPayload(kind, payloadBytes))
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Background shader warm-up interrupted: ${t.message}")
            }
        }
    }

    /**
     * Called on the render thread each frame before rendering.
     * Returns true if at least one newly compiled shader was promoted (triggers scene material hot-swap).
     */
    fun flushCompiledMaterials(engine: Engine): Boolean {
        var promotedAny = false
        while (true) {
            val next = pendingPayloads.poll() ?: break
            try {
                val direct = ByteBuffer.allocateDirect(next.bytes.size).order(ByteOrder.nativeOrder())
                direct.put(next.bytes).flip()
                val mat = Material.Builder()
                    .payload(direct, next.bytes.size)
                    .build(engine)
                val old = customMaterials.put(next.kind, mat)
                if (old != null) {
                    try { engine.destroyMaterial(old) } catch (_: Throwable) {}
                }
                promotedAny = true
                Log.i(TAG, "Hot-swapped Filament shader: ${next.kind.id} (${next.bytes.size} bytes)")
            } catch (t: Throwable) {
                Log.w(TAG, "Material payload build failed for ${next.kind.id}: ${t.message}")
            }
        }
        if (promotedAny) {
            generationVersion++
        }
        return promotedAny
    }

    private fun compileShaderOffline(
        kind: FilamentShaderKind,
        backendChoice: FilamentBackendChoice
    ): ByteArray? {
        return try {
            if (!matBuilderInitialized.getAndSet(true)) {
                MaterialBuilder.init()
            }
            val targetApi = when (backendChoice) {
                FilamentBackendChoice.VULKAN -> MaterialBuilder.TargetApi.VULKAN
                FilamentBackendChoice.OPENGL -> MaterialBuilder.TargetApi.OPENGL
            }
            val builder = MaterialBuilder()
                .name("draftrig_${kind.id}")
                .platform(MaterialBuilder.Platform.MOBILE)
                .targetApi(targetApi)
                .optimization(MaterialBuilder.Optimization.PERFORMANCE)
                .require(MaterialBuilder.VertexAttribute.UV0)
                .require(MaterialBuilder.VertexAttribute.COLOR)
                .doubleSided(true)

            when (kind) {
                FilamentShaderKind.PBR_LIT_PRO -> {
                    builder
                        .shading(MaterialBuilder.Shading.LIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("metallic", MaterialBuilder.UniformType.FLOAT)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("emissive", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("clearcoat", MaterialBuilder.UniformType.FLOAT)
                        .parameter("clearcoatRoughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("normalStrength", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasNormalMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasRoughnessMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasMetallicMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("normalMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("roughnessMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("metallicMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(PBR_LIT_GLSL)
                }
                FilamentShaderKind.SUBSURFACE_SKIN -> {
                    builder
                        .shading(MaterialBuilder.Shading.SUBSURFACE)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("subsurfacePower", MaterialBuilder.UniformType.FLOAT)
                        .parameter("subsurfaceColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("thickness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(SKIN_SSS_GLSL)
                }
                FilamentShaderKind.CLOTH_SHEEN -> {
                    builder
                        .shading(MaterialBuilder.Shading.CLOTH)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("sheenColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("subsurfaceColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(CLOTH_GLSL)
                }
                FilamentShaderKind.GLASS_REFRACTIVE -> {
                    builder
                        .shading(MaterialBuilder.Shading.LIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .refractionMode(MaterialBuilder.RefractionMode.SCREEN_SPACE)
                        .refractionType(MaterialBuilder.RefractionType.SOLID)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("transmission", MaterialBuilder.UniformType.FLOAT)
                        .parameter("ior", MaterialBuilder.UniformType.FLOAT)
                        .material(GLASS_GLSL)
                }
                FilamentShaderKind.TOON_CEL -> {
                    builder
                        .shading(MaterialBuilder.Shading.UNLIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(TOON_UNLIT_GLSL)
                }
            }

            val pkg = builder.build()
            if (!pkg.isValid) {
                Log.w(TAG, "filamat compile invalid for ${kind.id}")
                return null
            }
            val buf = pkg.buffer
            val out = ByteArray(buf.remaining())
            buf.get(out)
            out
        } catch (t: Throwable) {
            Log.w(TAG, "filamat compile failed for ${kind.id}: ${t.message}")
            null
        }
    }

    /**
     * Creates or configures a Filament `MaterialInstance` for a scene node.
     * Uses the custom disk-cached shader when ready, or a capped shared `UbershaderProvider` instance.
     */
    fun acquireMaterialInstance(
        engine: Engine,
        material: MaterialData,
        shadingMode: ShadingMode,
        useVertexColors: Boolean,
        albedoPathOverride: String? = null,
        normalPathOverride: String? = null
    ): MaterialInstance? {
        ensureFallbackTextures(engine)
        val kind = resolveShaderKind(material, shadingMode)
        val customMat = customMaterials[kind]
        val sampler = defaultSampler ?: return null
        val white = defaultWhiteTexture ?: return null
        val flatNorm = defaultNormalTexture ?: return null

        val baseLin = argbToLinearRgb(material.baseColor)
        val solidTint = if (shadingMode == ShadingMode.SOLID) {
            floatArrayOf(0.55f, 0.58f, 0.64f, 1.0f)
        } else {
            floatArrayOf(baseLin[0], baseLin[1], baseLin[2], material.opacity.coerceIn(0f, 1f))
        }

        val effAlbedoPath = (albedoPathOverride ?: material.texturePath)?.takeIf { it.isNotBlank() }
        val effNormalPath = (normalPathOverride ?: material.normalMapPath)?.takeIf { it.isNotBlank() }
        val effRoughPath = material.roughnessMapPath?.takeIf { it.isNotBlank() }
        val effMetalPath = material.metallicMapPath?.takeIf { it.isNotBlank() }

        if (customMat != null) {
            val inst = customMat.createInstance()
            customMaterialInstances.getOrPut(kind) { mutableListOf() }.add(inst)
            try {
                inst.setParameter("baseColor", solidTint[0], solidTint[1], solidTint[2], solidTint[3])
                when (kind) {
                    FilamentShaderKind.PBR_LIT_PRO -> {
                        val emLin = argbToLinearRgb(material.emissionColor)
                        val emStr = material.emissionStrength.coerceAtLeast(0f)
                        val texAlbedo = if (shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effAlbedoPath, isSrgb = true) else null
                        val texNormal = if (shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effNormalPath, isSrgb = false) else null
                        val texRough = if (shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effRoughPath, isSrgb = false) else null
                        val texMetal = if (shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effMetalPath, isSrgb = false) else null

                        inst.setParameter("metallic", if (shadingMode == ShadingMode.SOLID) 0.05f else material.metallic.coerceIn(0f, 1f))
                        inst.setParameter("roughness", if (shadingMode == ShadingMode.SOLID) 0.65f else material.roughness.coerceIn(0.04f, 1f))
                        inst.setParameter("emissive", emLin[0], emLin[1], emLin[2], emStr)
                        inst.setParameter("clearcoat", material.clearcoat.coerceIn(0f, 1f))
                        inst.setParameter("clearcoatRoughness", material.clearcoatRoughness.coerceIn(0.04f, 1f))
                        inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                        inst.setParameter("normalStrength", material.normalStrength.coerceIn(0f, 3f))
                        inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null && shadingMode != ShadingMode.SOLID)
                        inst.setParameter("hasBaseColorMap", texAlbedo != null)
                        inst.setParameter("hasNormalMap", texNormal != null)
                        inst.setParameter("hasRoughnessMap", texRough != null)
                        inst.setParameter("hasMetallicMap", texMetal != null)
                        inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                        inst.setParameter("normalMap", texNormal ?: flatNorm, sampler)
                        inst.setParameter("roughnessMap", texRough ?: white, sampler)
                        inst.setParameter("metallicMap", texMetal ?: white, sampler)
                    }
                    FilamentShaderKind.SUBSURFACE_SKIN -> {
                        val sssLin = argbToLinearRgb(material.sssColor)
                        val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                        inst.setParameter("roughness", material.roughness.coerceIn(0.18f, 0.9f))
                        inst.setParameter("subsurfacePower", 6.5f)
                        inst.setParameter("subsurfaceColor", sssLin[0], sssLin[1], sssLin[2])
                        inst.setParameter("thickness", material.subsurface.coerceIn(0.15f, 0.95f))
                        inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                        inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                        inst.setParameter("hasBaseColorMap", texAlbedo != null)
                        inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                    }
                    FilamentShaderKind.CLOTH_SHEEN -> {
                        val sssLin = argbToLinearRgb(material.sssColor)
                        val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                        inst.setParameter("roughness", material.roughness.coerceIn(0.35f, 1.0f))
                        inst.setParameter("sheenColor", 0.92f, 0.92f, 0.96f)
                        inst.setParameter("subsurfaceColor", sssLin[0] * 0.35f, sssLin[1] * 0.35f, sssLin[2] * 0.35f)
                        inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                        inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                        inst.setParameter("hasBaseColorMap", texAlbedo != null)
                        inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                    }
                    FilamentShaderKind.GLASS_REFRACTIVE -> {
                        val tintLin = argbToLinearRgb(material.refractionTintColor)
                        inst.setParameter("baseColor", tintLin[0], tintLin[1], tintLin[2], 1.0f)
                        inst.setParameter("roughness", material.roughness.coerceIn(0.04f, 0.55f))
                        inst.setParameter("transmission", (1.0f - material.opacity).coerceIn(0.25f, 0.96f))
                        inst.setParameter("ior", material.ior.coerceIn(1.05f, 2.2f))
                    }
                    FilamentShaderKind.TOON_CEL -> {
                        val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                        inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                        inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                        inst.setParameter("hasBaseColorMap", texAlbedo != null)
                        inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Custom material param warning (${kind.id}): ${t.message}")
            }
            return inst
        }

        // Instant fallback: shared UbershaderProvider capped at 12 pooled variants
        val provider = ubershaderProvider ?: return null
        val keyHash = buildUbershaderPoolKey(shadingMode, useVertexColors, material.opacity < 0.99f)
        val existing = ubershaderPool[keyHash]
        if (existing != null) {
            return existing
        }
        if (ubershaderPool.size >= MAX_UBERSHADER_VARIANTS) {
            return ubershaderPool.values.firstOrNull()
        }
        return try {
            val key = MaterialProvider.MaterialKey().apply {
                doubleSided = true
                unlit = shadingMode == ShadingMode.TOON || material.unlit
                hasVertexColors = useVertexColors
                alphaMode = if (material.opacity < 0.99f) 2 else 0
            }
            val uvmap = IntArray(8)
            val inst = provider.createMaterialInstance(key, uvmap, "draftrig_uber_$keyHash", null)
            inst?.let {
                try {
                    it.setParameter("baseColorFactor", solidTint[0], solidTint[1], solidTint[2], solidTint[3])
                    it.setParameter("metallicFactor", material.metallic.coerceIn(0f, 1f))
                    it.setParameter("roughnessFactor", material.roughness.coerceIn(0.04f, 1f))
                } catch (_: Throwable) {}
                ubershaderPool[keyHash] = it
            }
            inst
        } catch (t: Throwable) {
            Log.w(TAG, "Ubershader instance warning: ${t.message}")
            null
        }
    }

    private fun buildUbershaderPoolKey(
        shadingMode: ShadingMode,
        useVertexColors: Boolean,
        transparent: Boolean
    ): Int {
        var h = shadingMode.ordinal
        h = h * 2 + if (useVertexColors) 1 else 0
        h = h * 2 + if (transparent) 1 else 0
        return h
    }

    private fun getOrLoadTexture(engine: Engine, path: String?, isSrgb: Boolean): Texture? {
        if (path.isNullOrBlank()) return null
        val cacheKey = "${if (isSrgb) "s" else "l"}:$path"
        textureCache[cacheKey]?.let { return it }
        if (failedTexturePaths.contains(cacheKey)) return null

        val file = File(path)
        if (!file.exists() || !file.isFile) {
            failedTexturePaths.add(cacheKey)
            return null
        }
        return try {
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            if (bmp == null) {
                failedTexturePaths.add(cacheKey)
                return null
            }
            val rgbaBmp = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
            if (rgbaBmp !== bmp) bmp.recycle()
            val w = rgbaBmp.width
            val h = rgbaBmp.height
            val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            rgbaBmp.copyPixelsToBuffer(pixels)
            pixels.flip()
            rgbaBmp.recycle()

            val tex = Texture.Builder()
                .width(w)
                .height(h)
                .levels(0xff)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(if (isSrgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
                .build(engine)
            tex.setImage(
                engine,
                0,
                Texture.PixelBufferDescriptor(pixels, Texture.Format.RGBA, Texture.Type.UBYTE)
            )
            tex.generateMipmaps(engine)

            if (textureCache.size >= MAX_TEXTURE_CACHE_ENTRIES) {
                val eldestKey = textureCache.keys.firstOrNull()
                if (eldestKey != null) {
                    textureCache.remove(eldestKey)?.let { oldTex ->
                        try { engine.destroyTexture(oldTex) } catch (_: Throwable) {}
                    }
                }
            }
            textureCache[cacheKey] = tex
            tex
        } catch (t: Throwable) {
            failedTexturePaths.add(cacheKey)
            Log.w(TAG, "Texture load failed ($path): ${t.message}")
            null
        }
    }

    private fun ensureFallbackTextures(engine: Engine) {
        if (defaultSampler == null) {
            defaultSampler = TextureSampler(
                TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
                TextureSampler.MagFilter.LINEAR,
                TextureSampler.WrapMode.REPEAT
            )
        }
        if (defaultWhiteTexture == null) {
            val whiteBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            whiteBuf.put(0xFF.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).flip()
            defaultWhiteTexture = Texture.Builder()
                .width(1).height(1).levels(1)
                .format(Texture.InternalFormat.RGBA8)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .build(engine)
                .also {
                    it.setImage(engine, 0, Texture.PixelBufferDescriptor(whiteBuf, Texture.Format.RGBA, Texture.Type.UBYTE))
                }
        }
        if (defaultNormalTexture == null) {
            val normBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            normBuf.put(0x80.toByte()).put(0x80.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).flip()
            defaultNormalTexture = Texture.Builder()
                .width(1).height(1).levels(1)
                .format(Texture.InternalFormat.RGBA8)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .build(engine)
                .also {
                    it.setImage(engine, 0, Texture.PixelBufferDescriptor(normBuf, Texture.Format.RGBA, Texture.Type.UBYTE))
                }
        }
    }

    fun releaseCustomInstances(engine: Engine) {
        for (list in customMaterialInstances.values) {
            for (inst in list) {
                try { engine.destroyMaterialInstance(inst) } catch (_: Throwable) {}
            }
            list.clear()
        }
        customMaterialInstances.clear()
    }

    fun destroy(engine: Engine) {
        compileScope?.cancel()
        compileScope = null
        pendingPayloads.clear()
        releaseCustomInstances(engine)
        ubershaderPool.values.forEach {
            try { engine.destroyMaterialInstance(it) } catch (_: Throwable) {}
        }
        ubershaderPool.clear()
        customMaterials.values.forEach {
            try { engine.destroyMaterial(it) } catch (_: Throwable) {}
        }
        customMaterials.clear()
        try { ubershaderProvider?.destroyMaterials() } catch (_: Throwable) {}
        try { ubershaderProvider?.destroy() } catch (_: Throwable) {}
        ubershaderProvider = null
        textureCache.values.forEach {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
        }
        textureCache.clear()
        failedTexturePaths.clear()
        defaultWhiteTexture?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            defaultWhiteTexture = null
        }
        defaultNormalTexture?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            defaultNormalTexture = null
        }
        compileStarted.set(false)
    }
}

private const val PBR_LIT_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb *= getColor().rgb;
    }
    material.baseColor = col;
    float r = materialParams.roughness;
    if (materialParams.hasRoughnessMap) {
        r = texture(materialParams_roughnessMap, uv).g;
    }
    float m = materialParams.metallic;
    if (materialParams.hasMetallicMap) {
        m = texture(materialParams_metallicMap, uv).b;
    }
    material.roughness = clamp(r, 0.04, 1.0);
    material.metallic = clamp(m, 0.0, 1.0);
    if (materialParams.hasNormalMap) {
        vec3 n = texture(materialParams_normalMap, uv).xyz * 2.0 - 1.0;
        n.xy *= materialParams.normalStrength;
        material.normal = normalize(n);
    }
    material.clearCoat = materialParams.clearcoat;
    material.clearCoatRoughness = clamp(materialParams.clearcoatRoughness, 0.04, 1.0);
    material.emissive = vec4(materialParams.emissive.rgb * materialParams.emissive.a, 0.0);
}
"""

private const val SKIN_SSS_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb *= getColor().rgb;
    }
    material.baseColor = col;
    material.roughness = clamp(materialParams.roughness, 0.15, 0.95);
    material.subsurfacePower = materialParams.subsurfacePower;
    material.subsurfaceColor = materialParams.subsurfaceColor;
    material.thickness = clamp(materialParams.thickness, 0.05, 1.0);
}
"""

private const val CLOTH_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb *= getColor().rgb;
    }
    material.baseColor = col;
    material.roughness = clamp(materialParams.roughness, 0.30, 1.0);
    material.sheenColor = materialParams.sheenColor;
    material.subsurfaceColor = materialParams.subsurfaceColor;
}
"""

private const val GLASS_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    material.baseColor = materialParams.baseColor;
    material.roughness = clamp(materialParams.roughness, 0.04, 0.65);
    material.metallic = 0.0;
    material.transmission = clamp(materialParams.transmission, 0.15, 0.98);
    material.ior = clamp(materialParams.ior, 1.05, 2.2);
}
"""

private const val TOON_UNLIT_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb *= getColor().rgb;
    }
    material.baseColor = col;
}
"""
