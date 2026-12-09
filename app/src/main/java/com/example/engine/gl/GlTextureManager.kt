package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.engine.model.MaterialData
import com.example.engine.model.SkinPreset
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Manages 2D GPU texture lifecycle for [GlSceneRenderer]:
 * - Bounded LRU texture cache (capacity 24) to prevent VRAM spikes
 * - Procedural skin albedo & normal map generation + upload with mipmaps & anisotropy
 * - File-backed PBR & Media Plane texture decoding with quality-aware downsampling
 * - 1x1 white fallback texture bound across PBR/shadow sampler units (0..5)
 * - Clean GL context-loss reset ([resetOnContextLost]) and explicit teardown ([release])
 */
internal class GlTextureManager {

    companion object {
        private const val MAX_CACHED_TEXTURES = 36
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF
    }

    data class BakedGpuTextureTriplet(
        val albedoTex: Int,
        val normalTex: Int,
        val roughAoHeightTex: Int
    )

    private val textureCache = LinkedHashMap<String, Int>(MAX_CACHED_TEXTURES, 0.75f, true)

    var defaultWhiteTex: Int = 0
        private set

    var maxAnisotropy: Float = 1f
        private set

    /**
     * Queries hardware anisotropic filtering support (up to 16x) and initializes the 1x1 white
     * fallback texture bound to texture units 0..5.
     */
    fun initGl() {
        // Detect hardware anisotropic filtering capability (up to 16x) for razor-sharp oblique surface textures
        maxAnisotropy = 1f
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        if (extensions.contains("GL_EXT_texture_filter_anisotropic")) {
            val aniso = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, aniso, 0)
            if (aniso[0] >= 2f) {
                maxAnisotropy = aniso[0].coerceAtMost(16f)
            }
        }
        initDefaultWhiteTexture()
    }

    private fun initDefaultWhiteTexture() {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        defaultWhiteTex = ids[0]
        if (defaultWhiteTex == 0) return
        val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
            put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte()); put(0xFF.toByte())
            position(0)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixel
        )
        for (unit in 0..5) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultWhiteTex)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun getOrLoadMaterialTexture(material: MaterialData, exportHighQuality: Boolean): Int {
        material.texturePath?.takeIf { it.isNotBlank() }?.let { path ->
            val id = getOrLoadTextureFile(path, exportHighQuality)
            if (id != 0) return id
        }
        val presetName = material.skinPreset ?: return 0
        val preset = runCatching { SkinPreset.valueOf(presetName) }.getOrNull() ?: return 0
        if (preset == SkinPreset.NONE) return 0
        val cacheKey = "skin_preset:${preset.name}"
        textureCache[cacheKey]?.let { return it }
        val bmp = SkinTextureGenerator.generateBitmap(preset) ?: return 0
        return uploadBitmapTexture(cacheKey, bmp)
    }

    fun getOrLoadMaterialNormalTexture(material: MaterialData, exportHighQuality: Boolean): Int {
        material.normalMapPath?.takeIf { it.isNotBlank() }?.let { path ->
            val id = getOrLoadTextureFile(path, exportHighQuality)
            if (id != 0) return id
        }
        val presetName = material.skinPreset ?: return 0
        val preset = runCatching { SkinPreset.valueOf(presetName) }.getOrNull() ?: return 0
        if (preset == SkinPreset.NONE || preset == SkinPreset.UV_CHECKER) return 0
        val cacheKey = "skin_normal:${preset.name}"
        textureCache[cacheKey]?.let { return it }
        val bmp = SkinTextureGenerator.generateNormalBitmap(preset) ?: return 0
        return uploadBitmapTexture(cacheKey, bmp)
    }

    /**
     * Bakes (via C++ NDK `pbr_baker.cpp`) and uploads 512x512 seamless tileable Albedo,
     * Tangent-Space Normal, and packed Roughness/AO/Height maps for Studio Material Vault
     * and procedural PBR materials so the OpenGL ES 3.0 viewport matches thumbnails 1:1.
     */
    fun getOrUploadBakedVaultMaps(material: MaterialData): BakedGpuTextureTriplet? {
        if (!material.usesBakedPbrMaps) return null
        val baked = StudioPbrTextureBaker.bakeForMaterialData(material, size = 512)
        val albedoKey = "${baked.cacheKey}:albedo"
        val normalKey = "${baked.cacheKey}:normal"
        val roughKey = "${baked.cacheKey}:rah"

        val albedoTex = textureCache[albedoKey] ?: run {
            val bmp = Bitmap.createBitmap(baked.albedoPixels, baked.size, baked.size, Bitmap.Config.ARGB_8888)
            uploadBitmapTexture(albedoKey, bmp)
        }
        val normalTex = textureCache[normalKey] ?: run {
            val bmp = Bitmap.createBitmap(baked.normalPixels, baked.size, baked.size, Bitmap.Config.ARGB_8888)
            uploadBitmapTexture(normalKey, bmp)
        }
        val roughTex = textureCache[roughKey] ?: run {
            val bmp = Bitmap.createBitmap(baked.roughAoHeightPixels, baked.size, baked.size, Bitmap.Config.ARGB_8888)
            uploadBitmapTexture(roughKey, bmp)
        }
        if (albedoTex == 0 || normalTex == 0 || roughTex == 0) return null
        return BakedGpuTextureTriplet(albedoTex, normalTex, roughTex)
    }

    fun getOrLoadTextureFile(path: String, exportHighQuality: Boolean): Int {
        textureCache[path]?.let { return it }
        val file = File(path)
        if (!file.exists()) return 0
        val bmp = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            val maxAllowedDim = if (exportHighQuality) 4096 else 1024
            var sampleSize = 1
            while (maxDim > 0 && (maxDim / sampleSize) > maxAllowedDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        } ?: return 0
        return uploadBitmapTexture(path, bmp)
    }

    /**
     * Loads a 360° equirectangular sky panorama texture with strict OOM-safe clamping
     * to max `2048x1024` (using `inSampleSize` + downscale and immediate Bitmap recycling).
     * Uses horizontal `GL_REPEAT` wrap and vertical `GL_CLAMP_TO_EDGE` wrap to prevent
     * seam artifacts at the poles and azimuth wrap boundary.
     */
    fun getOrLoadSkyPanoramaTexture(path: String): Int {
        val cacheKey = "sky_pano:$path"
        textureCache[cacheKey]?.let { return it }
        val file = File(path)
        if (!file.exists()) return 0
        val bmp = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return 0
            var sampleSize = 1
            while ((srcW / sampleSize) > 2048 || (srcH / sampleSize) > 1024) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return 0
            if (raw.width > 2048 || raw.height > 1024) {
                val scale = minOf(2048f / raw.width.toFloat(), 1024f / raw.height.toFloat())
                val tw = (raw.width * scale).toInt().coerceAtLeast(16)
                val th = (raw.height * scale).toInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(raw, tw, th, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else {
                raw
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        } ?: return 0

        while (textureCache.size >= MAX_CACHED_TEXTURES) {
            val eldest = textureCache.entries.firstOrNull() ?: break
            GLES30.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            textureCache.remove(eldest.key)
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            textureCache[cacheKey] = texId
        }
        bmp.recycle()
        return texId
    }

    private fun uploadBitmapTexture(cacheKey: String, bmp: Bitmap): Int {
        // Evict least-recently-used GPU textures if cache exceeds 24 entries to prevent VRAM spikes
        while (textureCache.size >= MAX_CACHED_TEXTURES) {
            val eldest = textureCache.entries.firstOrNull() ?: break
            GLES30.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            textureCache.remove(eldest.key)
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            if (maxAnisotropy >= 2f) {
                GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy)
            }
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            textureCache[cacheKey] = texId
        }
        bmp.recycle()
        return texId
    }

    /**
     * Resets CPU-side cache and texture IDs without calling GL delete functions
     * (used on `onSurfaceCreated` when the previous EGL context was already destroyed).
     */
    fun resetOnContextLost() {
        textureCache.clear()
        defaultWhiteTex = 0
        maxAnisotropy = 1f
    }

    /**
     * Releases all GPU textures (default white fallback + LRU cached textures) and clears the cache.
     */
    fun release() {
        if (defaultWhiteTex != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(defaultWhiteTex), 0)
            defaultWhiteTex = 0
        }
        if (textureCache.isNotEmpty()) {
            val ids = textureCache.values.toIntArray()
            GLES30.glDeleteTextures(ids.size, ids, 0)
            textureCache.clear()
        }
        maxAnisotropy = 1f
    }
}
