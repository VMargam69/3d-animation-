package com.example.engine.filament

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.engine.gl.SkinTextureGenerator
import com.example.engine.model.CullMode
import com.example.engine.model.MaterialData
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.SkinPreset
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.filamat.MaterialBuilder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runtime Google Filament PBR material compiler powered by `filamat-android` [MaterialBuilder].
 * Builds cached base materials once per Filament [Engine] (zero external desktop `matc` CLI needed)
 * and configures live [MaterialInstance] parameters for Base Color, Albedo Texture, Metallic/Reflection,
 * Roughness, Transparency (Fade), Normal Map, Reflection Map, Emissive/Unlit, Pixel Blend, and Culling.
 */
class FilamentMaterialLibrary(private val engine: Engine) {

    var litOpaqueDouble: Material? = null
        private set
    var litOpaqueBackCull: Material? = null
        private set
    var litOpaqueFrontCull: Material? = null
        private set
    var litFadeDouble: Material? = null
        private set
    var unlitColor: Material? = null
        private set
    var unlitTexturedFade: Material? = null
        private set

    private var defaultWhiteTex: Texture? = null
    private var defaultNormalTex: Texture? = null
    private val textureCache = LinkedHashMap<String, Texture>(24, 0.75f, true)

    fun compileAll(): Boolean {
        return runCatching {
            MaterialBuilder.init()
            try {
                litOpaqueDouble = buildLitMaterial("DraftRig_Lit_Double", transparent = false, culling = MaterialBuilder.CullingMode.NONE)
                litOpaqueBackCull = buildLitMaterial("DraftRig_Lit_Back", transparent = false, culling = MaterialBuilder.CullingMode.BACK)
                litOpaqueFrontCull = buildLitMaterial("DraftRig_Lit_Front", transparent = false, culling = MaterialBuilder.CullingMode.FRONT)
                litFadeDouble = buildLitMaterial("DraftRig_Lit_Fade", transparent = true, culling = MaterialBuilder.CullingMode.NONE)
                unlitColor = buildUnlitVertexColorMaterial("DraftRig_Unlit_VertexColor")
                unlitTexturedFade = buildUnlitTexturedMaterial("DraftRig_Unlit_Media")
            } finally {
                MaterialBuilder.shutdown()
            }
            defaultWhiteTex = createSolidTexture(255, 255, 255, 255, srgb = true)
            defaultNormalTex = createSolidTexture(128, 128, 255, 255, srgb = false)
            litOpaqueDouble != null && unlitColor != null
        }.getOrDefault(false)
    }

    private fun buildLitMaterial(
        name: String,
        transparent: Boolean,
        culling: MaterialBuilder.CullingMode
    ): Material? {
        val builder = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name(name)
            .shading(MaterialBuilder.Shading.LIT)
            .blending(if (transparent) MaterialBuilder.BlendingMode.FADE else MaterialBuilder.BlendingMode.OPAQUE)
            .culling(culling)
            .doubleSided(culling == MaterialBuilder.CullingMode.NONE)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "baseColorFactor")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "pbrParams") // x=metallic, y=roughness, z=uvScale, w=useVertexColor
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "emissiveFactor") // rgb=color, a=strength
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "texFlags") // x=hasAlbedo, y=hasNormal, z=hasRefl, w=selectedHighlight
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "albedoMap")
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "normalMap")
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "reflectionMap")
            .material(
                """
                void material(inout MaterialInputs material) {
                    vec2 uv = getUV0() * materialParams.pbrParams.z;
                    if (materialParams.texFlags.y > 0.5) {
                        vec3 nSample = texture(materialParams_normalMap, uv).xyz * 2.0 - 1.0;
                        material.normal = normalize(nSample);
                    }
                    prepareMaterial(material);
                    vec4 col = materialParams.baseColorFactor;
                    if (materialParams.pbrParams.w > 0.5) {
                        col.rgb = getColor().rgb;
                    }
                    if (materialParams.texFlags.x > 0.5) {
                        vec4 texel = texture(materialParams_albedoMap, uv);
                        col.rgb *= texel.rgb;
                        col.a *= texel.a;
                    }
                    float reflBoost = 0.0;
                    if (materialParams.texFlags.z > 0.5) {
                        reflBoost = texture(materialParams_reflectionMap, uv).r * 0.45;
                    }
                    material.baseColor = col;
                    material.ambientOcclusion = 1.0;
                    material.metallic = clamp(materialParams.pbrParams.x + reflBoost, 0.0, 1.0);
                    material.roughness = clamp(materialParams.pbrParams.y - reflBoost * 0.35, 0.04, 1.0);
                    vec3 em = materialParams.emissiveFactor.rgb * materialParams.emissiveFactor.a;
                    if (materialParams.texFlags.w > 0.5) {
                        em += vec3(0.95, 0.48, 0.10) * 0.16;
                    }
                    material.emissive = vec4(em, 0.0);
                }
                """.trimIndent()
            )
            .optimization(MaterialBuilder.Optimization.NONE)

        val pkg = builder.build()
        return if (pkg.isValid) {
            val buf = pkg.buffer
            Material.Builder().payload(buf, buf.remaining()).build(engine)
        } else null
    }

    private fun buildUnlitVertexColorMaterial(name: String): Material? {
        val pkg = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name(name)
            .shading(MaterialBuilder.Shading.UNLIT)
            .blending(MaterialBuilder.BlendingMode.OPAQUE)
            .culling(MaterialBuilder.CullingMode.NONE)
            .doubleSided(true)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "tintColor")
            .material(
                """
                void material(inout MaterialInputs material) {
                    prepareMaterial(material);
                    material.baseColor = vec4(getColor().rgb * materialParams.tintColor.rgb, materialParams.tintColor.a);
                }
                """.trimIndent()
            )
            .optimization(MaterialBuilder.Optimization.NONE)
            .build()
        return if (pkg.isValid) {
            val buf = pkg.buffer
            Material.Builder().payload(buf, buf.remaining()).build(engine)
        } else null
    }

    private fun buildUnlitTexturedMaterial(name: String): Material? {
        val pkg = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name(name)
            .shading(MaterialBuilder.Shading.UNLIT)
            .blending(MaterialBuilder.BlendingMode.FADE)
            .culling(MaterialBuilder.CullingMode.NONE)
            .doubleSided(true)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "tintColor")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT4, "chromaParams") // x=mode(0=none,1=black,2=green), y=threshold, z=emissiveBoost, w=hasTex
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "mediaMap")
            .material(
                """
                void material(inout MaterialInputs material) {
                    prepareMaterial(material);
                    vec4 col = materialParams.tintColor;
                    if (materialParams.chromaParams.w > 0.5) {
                        vec4 texel = texture(materialParams_mediaMap, getUV0());
                        col *= texel;
                    }
                    float mode = materialParams.chromaParams.x;
                    float thresh = materialParams.chromaParams.y;
                    if (mode > 0.5 && mode < 1.5) {
                        float luma = dot(col.rgb, vec3(0.299, 0.587, 0.114));
                        float alphaKey = smoothstep(thresh * 0.5, thresh * 1.4 + 0.02, luma);
                        col.a *= alphaKey;
                    } else if (mode >= 1.5) {
                        float greenDom = col.g - max(col.r, col.b);
                        float alphaKey = 1.0 - smoothstep(thresh * 0.4, thresh * 1.3 + 0.03, greenDom);
                        col.a *= alphaKey;
                    }
                    col.rgb *= materialParams.chromaParams.z;
                    material.baseColor = col;
                }
                """.trimIndent()
            )
            .optimization(MaterialBuilder.Optimization.NONE)
            .build()
        return if (pkg.isValid) {
            val buf = pkg.buffer
            Material.Builder().payload(buf, buf.remaining()).build(engine)
        } else null
    }

    fun pickLitBaseMaterial(profile: FilamentMaterialProfile): Material? {
        if (profile.isTransparent) return litFadeDouble ?: litOpaqueDouble
        return when (profile.cullMode) {
            CullMode.BACK -> litOpaqueBackCull ?: litOpaqueDouble
            CullMode.FRONT -> litOpaqueFrontCull ?: litOpaqueDouble
            CullMode.AUTO, CullMode.NONE -> litOpaqueDouble
        }
    }

    fun applyLitParameters(
        instance: MaterialInstance,
        mat: MaterialData,
        useVertexColors: Boolean,
        isSelected: Boolean
    ) {
        val profile = FilamentMaterialProfile.fromMaterialData(mat)
        val baseLin = SkyEnvironmentManager.hexToLinearRgb(mat.baseColor)
        val emLin = SkyEnvironmentManager.hexToLinearRgb(mat.emissionColor)

        instance.setParameter("baseColorFactor", baseLin[0], baseLin[1], baseLin[2], profile.opacity)
        instance.setParameter(
            "pbrParams",
            profile.metallic,
            profile.roughness,
            profile.uvScale,
            if (useVertexColors) 1f else 0f
        )
        instance.setParameter("emissiveFactor", emLin[0], emLin[1], emLin[2], profile.emissiveStrength)

        val sampler = buildSampler(profile.pixelBlendLinear)
        val albedoTex = resolveAlbedoTexture(mat)
        val normalTex = mat.normalMapPath?.let { loadTextureFromPath(it, srgb = false) }
        val reflTex = mat.reflectionMapPath?.let { loadTextureFromPath(it, srgb = false) }

        instance.setParameter(
            "texFlags",
            if (albedoTex != null) 1f else 0f,
            if (normalTex != null) 1f else 0f,
            if (reflTex != null) 1f else 0f,
            if (isSelected) 1f else 0f
        )
        instance.setParameter("albedoMap", albedoTex ?: defaultWhiteTex!!, sampler)
        instance.setParameter("normalMap", normalTex ?: defaultNormalTex!!, sampler)
        instance.setParameter("reflectionMap", reflTex ?: defaultWhiteTex!!, sampler)
    }

    fun applyMediaPlaneParameters(
        instance: MaterialInstance,
        mat: MaterialData,
        media: MediaPlaneData
    ) {
        val baseLin = SkyEnvironmentManager.hexToLinearRgb(mat.baseColor)
        instance.setParameter("tintColor", baseLin[0], baseLin[1], baseLin[2], mat.opacity.coerceIn(0f, 1f))
        val texPath = media.localCachePath ?: mat.texturePath
        val mediaTex = texPath?.let { loadTextureFromPath(it, srgb = true) }
        val modeFloat = when (media.chromaKeyMode) {
            com.example.engine.model.ChromaKeyMode.NONE -> 0f
            com.example.engine.model.ChromaKeyMode.BLACK -> 1f
            com.example.engine.model.ChromaKeyMode.GREEN -> 2f
        }
        instance.setParameter(
            "chromaParams",
            modeFloat,
            media.chromaThreshold.coerceIn(0.02f, 0.85f),
            media.emissiveBoost.coerceIn(0.4f, 3.0f),
            if (mediaTex != null) 1f else 0f
        )
        instance.setParameter("mediaMap", mediaTex ?: defaultWhiteTex!!, buildSampler(mat.pixelBlend))
    }

    private fun buildSampler(linear: Boolean): TextureSampler = TextureSampler(
        if (linear) TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR else TextureSampler.MinFilter.NEAREST,
        if (linear) TextureSampler.MagFilter.LINEAR else TextureSampler.MagFilter.NEAREST,
        TextureSampler.WrapMode.REPEAT
    )

    private fun resolveAlbedoTexture(mat: MaterialData): Texture? {
        if (!mat.texturePath.isNullOrBlank()) {
            loadTextureFromPath(mat.texturePath, srgb = true)?.let { return it }
        }
        val presetName = mat.skinPreset ?: return null
        val preset = runCatching { SkinPreset.valueOf(presetName) }.getOrNull() ?: return null
        if (preset == SkinPreset.NONE) return null
        val key = "skin_${preset.name}_${mat.baseColor}"
        textureCache[key]?.let { return it }
        val bmp = SkinTextureGenerator.generateBitmap(preset) ?: return null
        val tex = uploadBitmapToTexture(bmp, srgb = true)
        bmp.recycle()
        if (tex != null) cacheTexture(key, tex)
        return tex
    }

    private fun loadTextureFromPath(path: String, srgb: Boolean): Texture? {
        val key = "${if (srgb) "srgb" else "lin"}:$path"
        textureCache[key]?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        val bmp = runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull() ?: return null
        val tex = uploadBitmapToTexture(bmp, srgb)
        bmp.recycle()
        if (tex != null) cacheTexture(key, tex)
        return tex
    }

    private fun cacheTexture(key: String, texture: Texture) {
        if (textureCache.size >= 24) {
            val oldestKey = textureCache.entries.firstOrNull()?.key
            if (oldestKey != null) {
                textureCache.remove(oldestKey)?.let { runCatching { engine.destroyTexture(it) } }
            }
        }
        textureCache[key] = texture
    }

    private fun createSolidTexture(r: Int, g: Int, b: Int, a: Int, srgb: Boolean): Texture {
        val tex = Texture.Builder()
            .width(1)
            .height(1)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(if (srgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
            .build(engine)
        val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        buf.put(r.toByte()).put(g.toByte()).put(b.toByte()).put(a.toByte())
        buf.flip()
        tex.setImage(engine, 0, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE))
        return tex
    }

    private fun uploadBitmapToTexture(bitmap: Bitmap, srgb: Boolean): Texture? {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        return runCatching {
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            for (px in pixels) {
                buf.put(((px shr 16) and 0xFF).toByte())
                buf.put(((px shr 8) and 0xFF).toByte())
                buf.put((px and 0xFF).toByte())
                buf.put(((px shr 24) and 0xFF).toByte())
            }
            buf.flip()
            val tex = Texture.Builder()
                .width(w)
                .height(h)
                .levels(1)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(if (srgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
                .build(engine)
            tex.setImage(engine, 0, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE))
            tex
        }.getOrNull()
    }

    fun destroy() {
        textureCache.values.forEach { runCatching { engine.destroyTexture(it) } }
        textureCache.clear()
        defaultWhiteTex?.let { runCatching { engine.destroyTexture(it) } }
        defaultNormalTex?.let { runCatching { engine.destroyTexture(it) } }
        listOf(
            litOpaqueDouble,
            litOpaqueBackCull,
            litOpaqueFrontCull,
            litFadeDouble,
            unlitColor,
            unlitTexturedFade
        ).forEach { mat ->
            mat?.let { runCatching { engine.destroyMaterial(it) } }
        }
        litOpaqueDouble = null
        litOpaqueBackCull = null
        litOpaqueFrontCull = null
        litFadeDouble = null
        unlitColor = null
        unlitTexturedFade = null
    }
}
