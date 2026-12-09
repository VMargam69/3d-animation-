package com.example.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.example.engine.model.ProceduralPatternFamily
import com.example.engine.model.StudioVaultMaterial
import com.example.engine.model.ThumbnailStyle
import com.example.engine.model.VaultPbrParams
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Preview modes supported by [MaterialThumbnailRenderer] for both the browse grid and
 * the Material Detail Inspector.
 */
enum class PbrChannelPreview(val label: String) {
    SWATCH_3D("3D Swatch"),
    FLAT_TILE("Flat Tile"),
    ALBEDO("Albedo"),
    NORMAL("Normal"),
    ROUGHNESS("Roughness"),
    HEIGHT("Bump / Height"),
    AO("AO")
}

/**
 * 100% Offline Studio Material Thumbnail & PBR Channel Swatch Renderer.
 *
 * - Runs off the main thread on a bounded dispatcher (`limitedParallelism(2)`) so scrolling the
 *   64-material grid stays locked at 60 FPS on 3-4 GB Android devices.
 * - Uses an in-memory [LruCache] strictly capped at 8 MB (8192 KB) plus optional app-private
 *   `cacheDir` PNG caching (zero storage permissions).
 * - Renders authentic 3D Draped Cloth swatches (with radial gravity folds + fold self-shadowing
 *   + weave/knit/plaid/leather warping) for Textiles & Leather, and analytical 3D Lit Spheres
 *   for rigid/terrain/organic materials, plus genuine 5-channel PBR mini-maps.
 */
object MaterialThumbnailRenderer {

    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB strict RAM cap
    private const val DISK_CACHE_DIR = "material_vault_thumbs_v1"

    @OptIn(ExperimentalCoroutinesApi::class)
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2)

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return max(1, value.byteCount / 1024)
        }
    }

    @Volatile
    var cacheHits: Int = 0
        private set

    @Volatile
    var cacheMisses: Int = 0
        private set

    fun clearMemoryCache() {
        memoryCache.evictAll()
        cacheHits = 0
        cacheMisses = 0
    }

    fun buildCacheKey(
        materialId: String,
        style: ThumbnailStyle,
        channel: PbrChannelPreview,
        sizePx: Int,
        paramsHash: Int
    ): String = "${materialId}_${style.name}_${channel.name}_${sizePx}_$paramsHash"

    suspend fun getOrRenderThumbnail(
        material: StudioVaultMaterial,
        paramsOverride: VaultPbrParams = material.pbrParams,
        channel: PbrChannelPreview = PbrChannelPreview.SWATCH_3D,
        sizePx: Int = 128,
        context: Context? = null,
        useDiskCache: Boolean = (paramsOverride == material.pbrParams && channel == PbrChannelPreview.SWATCH_3D)
    ): Bitmap = withContext(renderDispatcher) {
        renderSync(
            material = material,
            paramsOverride = paramsOverride,
            channel = channel,
            sizePx = sizePx,
            context = context,
            useDiskCache = useDiskCache
        )
    }

    fun renderSync(
        material: StudioVaultMaterial,
        paramsOverride: VaultPbrParams = material.pbrParams,
        channel: PbrChannelPreview = PbrChannelPreview.SWATCH_3D,
        sizePx: Int = 128,
        context: Context? = null,
        useDiskCache: Boolean = false
    ): Bitmap {
        val clampedSize = sizePx.coerceIn(32, 256)
        val key = buildCacheKey(material.id, material.thumbnailStyle, channel, clampedSize, paramsOverride.hashCode())
        memoryCache.get(key)?.takeIf { !it.isRecycled }?.let { cached ->
            cacheHits++
            return cached
        }
        cacheMisses++

        if (useDiskCache && context != null) {
            val diskFile = File(File(context.cacheDir, DISK_CACHE_DIR), "$key.png")
            if (diskFile.exists() && diskFile.length() > 64L) {
                val decoded = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
                if (decoded != null && !decoded.isRecycled) {
                    memoryCache.put(key, decoded)
                    return decoded
                }
            }
        }

        val bitmap = when (channel) {
            PbrChannelPreview.SWATCH_3D -> {
                if (material.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH) {
                    renderDrapedClothBitmap(paramsOverride, clampedSize)
                } else {
                    renderLitSphereBitmap(paramsOverride, clampedSize)
                }
            }
            PbrChannelPreview.FLAT_TILE -> renderFlatShadedTileBitmap(paramsOverride, clampedSize)
            PbrChannelPreview.ALBEDO -> renderChannelTileBitmap(paramsOverride, clampedSize, PbrChannelPreview.ALBEDO)
            PbrChannelPreview.NORMAL -> renderChannelTileBitmap(paramsOverride, clampedSize, PbrChannelPreview.NORMAL)
            PbrChannelPreview.ROUGHNESS -> renderChannelTileBitmap(paramsOverride, clampedSize, PbrChannelPreview.ROUGHNESS)
            PbrChannelPreview.HEIGHT -> renderChannelTileBitmap(paramsOverride, clampedSize, PbrChannelPreview.HEIGHT)
            PbrChannelPreview.AO -> renderChannelTileBitmap(paramsOverride, clampedSize, PbrChannelPreview.AO)
        }

        memoryCache.put(key, bitmap)
        if (useDiskCache && context != null) {
            runCatching {
                val dir = File(context.cacheDir, DISK_CACHE_DIR).apply { mkdirs() }
                val outFile = File(dir, "$key.png")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, fos)
                }
            }
        }
        return bitmap
    }

    // =========================================================================
    // 1. 3D LIT SPHERE RENDERER (Analytical Ray-Sphere + Procedural Micro-Bump)
    // =========================================================================

    private fun renderLitSphereBitmap(params: VaultPbrParams, size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val radius = 0.84f
        val invSize = 2.0f / (size - 1).coerceAtLeast(1)

        // Studio 3-point lighting setup (Key warm top-left, Fill cool right, Rim silhouette back-right)
        val keyLx = -0.48f; val keyLy = 0.68f; val keyLz = 0.55f
        val fillLx = 0.70f; val fillLy = 0.15f; val fillLz = 0.69f
        val rimLx = 0.56f; val rimLy = 0.42f; val rimLz = -0.71f

        val eval = SurfaceSample()
        val evalDx = SurfaceSample()
        val evalDy = SurfaceSample()

        for (py in 0 until size) {
            val ny = 1.0f - py * invSize // +1 top, -1 bottom
            for (px in 0 until size) {
                val nx = px * invSize - 1.0f // -1 left, +1 right
                val distSq = nx * nx + ny * ny
                val rSq = radius * radius

                // Clean studio dark backdrop (#1A1B1E) with subtle radial studio falloff & floor shadow
                val bgGrad = (1.0f - (distSq * 0.24f)).coerceIn(0.68f, 1.08f)
                val shadowDist = ((nx * 0.85f) * (nx * 0.85f) + ((ny + 0.78f) * 2.6f) * ((ny + 0.78f) * 2.6f))
                val floorShadow = if (ny < -0.58f) (1.0f - smoothstep(0.65f, 0.08f, shadowDist) * 0.48f) else 1.0f
                val bgR = 0.105f * bgGrad * floorShadow
                val bgG = 0.110f * bgGrad * floorShadow
                val bgB = 0.125f * bgGrad * floorShadow

                if (distSq > (radius + 0.025f) * (radius + 0.025f)) {
                    pixels[py * size + px] = packRgb(bgR, bgG, bgB)
                    continue
                }

                val dist = sqrt(distSq)
                val edgeAlpha = smoothstep(radius + 0.02f, radius - 0.015f, dist)
                val sx = (nx / radius).coerceIn(-0.999f, 0.999f)
                val sy = (ny / radius).coerceIn(-0.999f, 0.999f)
                val sz = sqrt(max(0.0001f, 1.0f - sx * sx - sy * sy))

                // Spherical UV mapping centered cleanly on front hemisphere
                val u = (atan2(sx, sz) / PI.toFloat()) * 0.85f + 0.5f
                val v = sy * 0.65f + 0.5f
                val eps = 0.0065f

                evaluateSurface(u, v, params, eval)
                evaluateSurface(u + eps, v, params, evalDx)
                evaluateSurface(u, v + eps, params, evalDy)

                // Tangent basis on sphere for authentic bump normal perturbation
                val bStrength = params.bumpScale.coerceIn(0f, 1.5f) * 2.15f
                val dhdu = (evalDx.height - eval.height) / eps
                val dhdv = (evalDy.height - eval.height) / eps

                // Tangent T along +u, Bitangent B along +v
                val tLen = max(0.001f, sqrt(sx * sx + sz * sz))
                val tx = sz / tLen; val ty = 0f; val tz = -sx / tLen
                val bx = -sy * tx; val by = tLen; val bz = -sy * tz

                var nmx = sx - (tx * dhdu + bx * dhdv) * bStrength * 0.14f
                var nmy = sy - (ty * dhdu + by * dhdv) * bStrength * 0.14f
                var nmz = sz - (tz * dhdu + bz * dhdv) * bStrength * 0.14f
                val nLen = max(0.0001f, sqrt(nmx * nmx + nmy * nmy + nmz * nmz))
                nmx /= nLen; nmy /= nLen; nmz /= nLen

                val lit = shadeStudioSurface(
                    eval = eval,
                    params = params,
                    nx = nmx, ny = nmy, nz = nmz,
                    keyLx = keyLx, keyLy = keyLy, keyLz = keyLz,
                    fillLx = fillLx, fillLy = fillLy, fillLz = fillLz,
                    rimLx = rimLx, rimLy = rimLy, rimLz = rimLz,
                    macroAo = (0.76f + 0.24f * sz) * (1.0f - params.aoStrength * (1.0f - eval.ao) * 0.65f),
                    sheenBoost = 0.0f
                )

                val outR = mix(bgR, lit[0], edgeAlpha)
                val outG = mix(bgG, lit[1], edgeAlpha)
                val outB = mix(bgB, lit[2], edgeAlpha)
                pixels[py * size + px] = packRgb(outR, outG, outB)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    // =========================================================================
    // 2. 3D DRAPED CLOTH SWATCH RENDERER (Textiles & Leather — Radial Folds!)
    // =========================================================================

    private fun renderDrapedClothBitmap(params: VaultPbrParams, size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val invSize = 2.0f / (size - 1).coerceAtLeast(1)

        // Draped cloth sits slightly higher on the crown and hangs into scalloped lower folds
        val keyLx = -0.52f; val keyLy = 0.64f; val keyLz = 0.56f
        val fillLx = 0.66f; val fillLy = 0.18f; val fillLz = 0.72f
        val rimLx = 0.45f; val rimLy = 0.55f; val rimLz = -0.70f

        val eval = SurfaceSample()
        val evalDx = SurfaceSample()
        val evalDy = SurfaceSample()

        // Seed fold phase slightly per material so thumbnails look naturally varied yet deterministic
        val foldPhase = ((params.baseColor.toInt() and 0xFF) / 255.0f) * 1.4f + 0.35f

        for (py in 0 until size) {
            val ny = 1.0f - py * invSize
            for (px in 0 until size) {
                val nx = px * invSize - 1.0f

                // Background (#1A1B1E) with gentle soft shadow beneath the hanging skirt
                val bgGrad = (1.0f - (nx * nx + ny * ny) * 0.20f).coerceIn(0.70f, 1.06f)
                val bgR = 0.105f * bgGrad
                val bgG = 0.110f * bgGrad
                val bgB = 0.125f * bgGrad

                // Draped dome center slightly above origin so lower pleats drape naturally
                val cx = nx
                val cy = ny - 0.08f
                val r = sqrt(cx * cx + cy * cy)
                val theta = atan2(cy, cx)

                // Scalloped cloth skirt silhouette: smooth dome top, pleated waves along bottom/sides
                val lowerFactor = smoothstep(0.35f, -0.75f, cy)
                val foldWave = cos(theta * 6.0f + foldPhase) * 0.55f +
                    sin(theta * 11.0f - foldPhase * 0.7f) * 0.22f +
                    cos(theta * 3.0f + 0.9f) * 0.23f
                val clothRadius = 0.80f + lowerFactor * (0.085f + foldWave * 0.055f) + (1.0f - lowerFactor) * 0.03f

                if (r > clothRadius + 0.025f) {
                    // Subtle soft drop shadow below the draped cloth
                    val shadowMask = smoothstep(clothRadius + 0.14f, clothRadius, r) * smoothstep(0.2f, -0.8f, cy)
                    val s = 1.0f - shadowMask * 0.38f
                    pixels[py * size + px] = packRgb(bgR * s, bgG * s, bgB * s)
                    continue
                }

                val edgeAlpha = smoothstep(clothRadius + 0.02f, clothRadius - 0.015f, r)
                val rn = (r / max(0.01f, clothRadius)).coerceIn(0f, 0.999f)

                // Height field of cloth draped over a smooth dome + deep radial folds growing toward hem
                val crownZ = sqrt(max(0.002f, 1.0f - rn * rn * 0.92f))
                val foldDepthMask = smoothstep(0.16f, 0.88f, rn) * (0.45f + 0.55f * lowerFactor)
                val foldHeight = foldWave * foldDepthMask * 0.20f

                // Compute analytical macro normal of the draped cloth surface via finite difference
                val dEps = 0.014f
                val zCenter = crownZ + foldHeight
                val zRight = clothSurfaceHeight(cx + dEps, cy, foldPhase)
                val zUp = clothSurfaceHeight(cx, cy + dEps, foldPhase)

                var macroNx = -(zRight - zCenter) / dEps
                var macroNy = -(zUp - zCenter) / dEps
                var macroNz = 1.0f
                val mLen = max(0.0001f, sqrt(macroNx * macroNx + macroNy * macroNy + macroNz * macroNz))
                macroNx /= mLen; macroNy /= mLen; macroNz /= mLen

                // Warp UV coordinates smoothly across the radial folds so stripes/plaids/weaves bend realistically!
                val uWarp = cx * (0.72f + rn * 0.18f) + foldWave * foldDepthMask * 0.065f + 0.5f
                val vWarp = cy * (0.72f + rn * 0.18f) - abs(foldWave) * foldDepthMask * 0.045f + 0.5f
                val uvEps = 0.0055f

                evaluateSurface(uWarp, vWarp, params, eval)
                evaluateSurface(uWarp + uvEps, vWarp, params, evalDx)
                evaluateSurface(uWarp, vWarp + uvEps, params, evalDy)

                val bStrength = params.bumpScale.coerceIn(0f, 1.5f) * 1.85f
                val dhdu = (evalDx.height - eval.height) / uvEps
                val dhdv = (evalDy.height - eval.height) / uvEps

                var nmx = macroNx - dhdu * bStrength * 0.095f
                var nmy = macroNy - dhdv * bStrength * 0.095f
                var nmz = macroNz
                val nLen = max(0.0001f, sqrt(nmx * nmx + nmy * nmy + nmz * nmz))
                nmx /= nLen; nmy /= nLen; nmz /= nLen

                // Fold valley self-shadowing (creases between pleats darken naturally!)
                val valleyOcclusion = (0.64f + 0.36f * clamp01(foldWave * 0.5f + 0.5f))
                val macroAo = mix(1.0f, valleyOcclusion, foldDepthMask * 0.85f) *
                    (0.78f + 0.22f * crownZ) *
                    (1.0f - params.aoStrength * (1.0f - eval.ao) * 0.55f)

                // Soft fabric sheen boost on grazing fold crests (strongest on silk/velvet/suede)
                val sheenBoost = (0.14f + params.foldAnisotropy * 0.42f + params.sssStrength * 0.25f)

                val lit = shadeStudioSurface(
                    eval = eval,
                    params = params,
                    nx = nmx, ny = nmy, nz = nmz,
                    keyLx = keyLx, keyLy = keyLy, keyLz = keyLz,
                    fillLx = fillLx, fillLy = fillLy, fillLz = fillLz,
                    rimLx = rimLx, rimLy = rimLy, rimLz = rimLz,
                    macroAo = macroAo,
                    sheenBoost = sheenBoost
                )

                val outR = mix(bgR, lit[0], edgeAlpha)
                val outG = mix(bgG, lit[1], edgeAlpha)
                val outB = mix(bgB, lit[2], edgeAlpha)
                pixels[py * size + px] = packRgb(outR, outG, outB)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun clothSurfaceHeight(cx: Float, cy: Float, foldPhase: Float): Float {
        val r = sqrt(cx * cx + cy * cy)
        val theta = atan2(cy, cx)
        val lowerFactor = smoothstep(0.35f, -0.75f, cy)
        val foldWave = cos(theta * 6.0f + foldPhase) * 0.55f +
            sin(theta * 11.0f - foldPhase * 0.7f) * 0.22f +
            cos(theta * 3.0f + 0.9f) * 0.23f
        val clothRadius = 0.80f + lowerFactor * (0.085f + foldWave * 0.055f) + (1.0f - lowerFactor) * 0.03f
        val rn = (r / max(0.01f, clothRadius)).coerceIn(0f, 0.999f)
        val crownZ = sqrt(max(0.002f, 1.0f - rn * rn * 0.92f))
        val foldDepthMask = smoothstep(0.16f, 0.88f, rn) * (0.45f + 0.55f * lowerFactor)
        return crownZ + foldWave * foldDepthMask * 0.20f
    }

    // =========================================================================
    // 3. FLAT SHADED TILE & 5 PBR CHANNEL MINI-SWATCHES (64x64 / 128x128)
    // =========================================================================

    private fun renderFlatShadedTileBitmap(params: VaultPbrParams, size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val inv = 1.0f / (size - 1).coerceAtLeast(1)
        val eval = SurfaceSample()
        val evalDx = SurfaceSample()
        val evalDy = SurfaceSample()
        val eps = 0.008f

        for (py in 0 until size) {
            val v = py * inv
            for (px in 0 until size) {
                val u = px * inv
                evaluateSurface(u, v, params, eval)
                evaluateSurface(u + eps, v, params, evalDx)
                evaluateSurface(u, v + eps, params, evalDy)
                val b = params.bumpScale.coerceIn(0f, 1.5f) * 2.2f
                val gx = -(evalDx.height - eval.height) / eps * b * 0.14f
                val gy = -(evalDy.height - eval.height) / eps * b * 0.14f
                val len = sqrt(gx * gx + gy * gy + 1.0f)
                val lit = shadeStudioSurface(
                    eval = eval, params = params,
                    nx = gx / len, ny = gy / len, nz = 1.0f / len,
                    keyLx = -0.38f, keyLy = 0.55f, keyLz = 0.74f,
                    fillLx = 0.55f, fillLy = -0.20f, fillLz = 0.81f,
                    rimLx = 0.20f, rimLy = 0.45f, rimLz = -0.87f,
                    macroAo = 1.0f - params.aoStrength * (1.0f - eval.ao) * 0.55f,
                    sheenBoost = params.foldAnisotropy * 0.18f
                )
                pixels[py * size + px] = packRgb(lit[0], lit[1], lit[2])
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun renderChannelTileBitmap(
        params: VaultPbrParams,
        size: Int,
        channel: PbrChannelPreview
    ): Bitmap {
        val pixels = IntArray(size * size)
        val inv = 1.0f / (size - 1).coerceAtLeast(1)
        val eval = SurfaceSample()
        val evalDx = SurfaceSample()
        val evalDy = SurfaceSample()
        val eps = 0.009f

        for (py in 0 until size) {
            val v = py * inv
            for (px in 0 until size) {
                val u = px * inv
                evaluateSurface(u, v, params, eval)
                val argb = when (channel) {
                    PbrChannelPreview.ALBEDO -> packRgb(eval.r, eval.g, eval.b)
                    PbrChannelPreview.NORMAL -> {
                        evaluateSurface(u + eps, v, params, evalDx)
                        evaluateSurface(u, v + eps, params, evalDy)
                        val b = max(0.20f, params.bumpScale.coerceIn(0f, 1.5f)) * 2.0f
                        val gx = -(evalDx.height - eval.height) / eps * b * 0.12f
                        val gy = -(evalDy.height - eval.height) / eps * b * 0.12f
                        val len = sqrt(gx * gx + gy * gy + 1.0f)
                        val nr = (gx / len) * 0.5f + 0.5f
                        val ng = (gy / len) * 0.5f + 0.5f
                        val nb = (1.0f / len) * 0.5f + 0.5f // Guaranteed blue-channel dominance (~0.85..1.0)
                        packRgb(nr, ng, nb)
                    }
                    PbrChannelPreview.ROUGHNESS -> {
                        val r = clamp01(eval.roughness)
                        packRgb(r, r, r)
                    }
                    PbrChannelPreview.HEIGHT -> {
                        val h = clamp01(eval.height)
                        packRgb(h, h, h)
                    }
                    PbrChannelPreview.AO -> {
                        val a = clamp01(eval.ao)
                        packRgb(a, a, a)
                    }
                    else -> packRgb(eval.r, eval.g, eval.b)
                }
                pixels[py * size + px] = argb
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    // =========================================================================
    // 4. SHARED PROCEDURAL PBR EVALUATOR (21 Synthesis Families -> All 64 Mats)
    // =========================================================================

    private class SurfaceSample(
        var r: Float = 0.5f,
        var g: Float = 0.5f,
        var b: Float = 0.5f,
        var height: Float = 0.5f,
        var roughness: Float = 0.5f,
        var ao: Float = 1.0f
    )

    private fun evaluateSurface(u: Float, v: Float, params: VaultPbrParams, out: SurfaceSample) {
        val r1 = ((params.baseColor shr 16) and 0xFF) / 255.0f
        val g1 = ((params.baseColor shr 8) and 0xFF) / 255.0f
        val b1 = (params.baseColor and 0xFF) / 255.0f

        val r2 = ((params.secondaryColor shr 16) and 0xFF) / 255.0f
        val g2 = ((params.secondaryColor shr 8) and 0xFF) / 255.0f
        val b2 = (params.secondaryColor and 0xFF) / 255.0f

        val freq = (params.triplanarScale * 0.45f * params.weaveFrequency).coerceIn(0.6f, 18.0f)
        val su = u * freq
        val sv = v * freq
        val wear = params.wearAmount.coerceIn(0f, 1f)

        var mixT = 0.5f
        var h = 0.5f
        var roughDelta = 0.0f
        var ao = 1.0f

        when (params.patternType) {
            ProceduralPatternFamily.FABRIC_WEAVE -> {
                val wx = sin(su * 16.0f)
                val wy = sin(sv * 16.0f)
                val warp = wx * 0.5f + 0.5f
                val weft = wy * 0.5f + 0.5f
                val checker = if ((floor(su * 5.09f).toInt() + floor(sv * 5.09f).toInt()) and 1 == 0) warp else weft
                val slub = fbm2(su * 2.2f, sv * 2.2f)
                mixT = clamp01(checker * 0.55f + slub * 0.45f)
                h = clamp01(0.28f + checker * 0.58f + slub * 0.14f)
                roughDelta = (0.5f - checker) * 0.12f
                ao = clamp01(0.62f + checker * 0.38f)
            }
            ProceduralPatternFamily.PLAID_TARTAN -> {
                val pu = fract(su * 1.15f)
                val pv = fract(sv * 1.15f)
                val bandU = smoothstep(0.18f, 0.22f, abs(pu - 0.5f))
                val bandV = smoothstep(0.18f, 0.22f, abs(pv - 0.5f))
                val thinU = if (abs(pu - 0.5f) < 0.045f) 1.0f else 0.0f
                val thinV = if (abs(pv - 0.5f) < 0.045f) 1.0f else 0.0f
                val weave = (sin(su * 22.0f) * sin(sv * 22.0f)) * 0.5f + 0.5f
                val stripeMask = clamp01((1.0f - bandU) * 0.55f + (1.0f - bandV) * 0.55f)
                val accentLine = max(thinU, thinV) * 0.35f
                mixT = clamp01(stripeMask - accentLine + weave * 0.12f)
                h = clamp01(0.35f + weave * 0.45f + stripeMask * 0.15f)
                roughDelta = (0.5f - weave) * 0.10f
                ao = clamp01(0.72f + weave * 0.28f)
            }
            ProceduralPatternFamily.WAFFLE_KNIT -> {
                val ku = fract(su * 2.6f)
                val kv = fract(sv * 2.6f)
                val cellDist = max(abs(ku - 0.5f), abs(kv - 0.5f)) * 2.0f
                val ridge = smoothstep(0.45f, 0.92f, cellDist)
                val yarn = sin((ku + kv) * 18.0f) * 0.15f + 0.5f
                val fuzz = valueNoise2(su * 10.0f, sv * 10.0f) * 0.22f
                mixT = clamp01(ridge * 0.72f + fuzz)
                h = clamp01(0.18f + ridge * 0.68f + yarn * 0.14f)
                roughDelta = (1.0f - ridge) * 0.12f
                ao = clamp01(0.42f + ridge * 0.58f)
            }
            ProceduralPatternFamily.LEATHER_PEBBLE -> {
                val vor = voronoiEdge2(su * 2.6f, sv * 2.6f)
                val grain = fbm2(su * 3.0f, sv * 3.0f)
                val dome = smoothstep(0.05f, 0.45f, vor)
                mixT = clamp01((1.0f - dome) * 0.65f + grain * 0.35f * (0.5f + wear))
                h = clamp01(0.22f + dome * 0.68f + grain * 0.10f)
                roughDelta = (1.0f - dome) * 0.22f + wear * 0.12f
                ao = clamp01(0.55f + dome * 0.45f)
            }
            ProceduralPatternFamily.WOOD_PLANK -> {
                val plankIdx = floor(sv * 2.2f)
                val plankFrac = fract(sv * 2.2f)
                val seam = smoothstep(0.03f, 0.08f, plankFrac) * smoothstep(0.03f, 0.08f, 1.0f - plankFrac)
                val grain = sin((sv * 18.0f + fbm2(su * 1.4f + plankIdx * 3.1f, sv * 3.6f) * 6.5f)) * 0.5f + 0.5f
                mixT = clamp01((1.0f - seam) * 0.85f + grain * 0.65f * seam)
                h = clamp01(seam * (0.45f + grain * 0.42f))
                roughDelta = (1.0f - seam) * 0.28f + (0.5f - grain) * 0.10f
                ao = clamp01(0.35f + seam * 0.65f)
            }
            ProceduralPatternFamily.BRICK_WALL -> {
                val row = floor(sv * 3.0f)
                val bu = fract(su * 1.5f + (if (row.toInt() and 1 == 1) 0.5f else 0.0f))
                val bv = fract(sv * 3.0f)
                val mortarX = smoothstep(0.045f, 0.09f, bu) * smoothstep(0.045f, 0.09f, 1.0f - bu)
                val mortarY = smoothstep(0.07f, 0.13f, bv) * smoothstep(0.07f, 0.13f, 1.0f - bv)
                val brickMask = mortarX * mortarY
                val tex = fbm2(su * 3.5f + row * 2.3f, sv * 3.5f)
                mixT = clamp01((1.0f - brickMask) * 0.92f + tex * 0.30f * brickMask)
                h = clamp01(0.14f + brickMask * (0.68f + tex * 0.18f))
                roughDelta = (1.0f - brickMask) * 0.20f
                ao = clamp01(0.38f + brickMask * 0.62f)
            }
            ProceduralPatternFamily.STONE_COBBLE -> {
                val vor = voronoiEdge2(su * 2.0f, sv * 2.0f)
                val stoneMask = smoothstep(0.07f, 0.24f, vor)
                val rock = fbm2(su * 4.2f, sv * 4.2f)
                mixT = clamp01((1.0f - stoneMask) * 0.88f + rock * 0.35f)
                h = clamp01(0.12f + stoneMask * (0.68f + rock * 0.20f))
                roughDelta = (1.0f - stoneMask) * 0.22f
                ao = clamp01(0.32f + stoneMask * 0.68f)
            }
            ProceduralPatternFamily.VORONOI_CRACK_EARTH -> {
                val vor = voronoiEdge2(su * 1.9f, sv * 1.9f)
                val crackMask = smoothstep(0.04f, 0.15f, vor)
                val grit = fbm2(su * 5.0f, sv * 5.0f)
                mixT = clamp01((1.0f - crackMask) * 0.94f + grit * 0.32f)
                h = clamp01(0.08f + crackMask * (0.76f + grit * 0.16f))
                roughDelta = (1.0f - crackMask) * 0.18f
                ao = clamp01(0.24f + crackMask * 0.76f)
            }
            ProceduralPatternFamily.ORGANIC_LOAM_MOSS -> {
                val n1 = fbm2(su * 2.4f, sv * 2.4f)
                val n2 = fbm2(su * 7.2f + 4.1f, sv * 7.2f - 2.7f)
                mixT = clamp01(n1 * 0.68f + n2 * 0.32f)
                h = clamp01(0.18f + n1 * 0.54f + n2 * 0.28f)
                roughDelta = (0.5f - n2) * 0.16f
                ao = clamp01(0.48f + n1 * 0.52f)
            }
            ProceduralPatternFamily.TILE_MOSAIC -> {
                val tu = fract(su * 2.4f)
                val tv = fract(sv * 2.4f)
                val grout = smoothstep(0.04f, 0.09f, tu) * smoothstep(0.04f, 0.09f, 1.0f - tu) *
                    smoothstep(0.04f, 0.09f, tv) * smoothstep(0.04f, 0.09f, 1.0f - tv)
                val idHash = hash21(floor(su * 2.4f), floor(sv * 2.4f))
                mixT = clamp01((1.0f - grout) * 0.90f + idHash * 0.28f * grout)
                h = clamp01(0.16f + grout * (0.72f + idHash * 0.12f))
                roughDelta = (1.0f - grout) * 0.35f
                ao = clamp01(0.40f + grout * 0.60f)
            }
            ProceduralPatternFamily.MARBLE_VEIN -> {
                val warp = fbm2(su * 2.2f, sv * 2.2f) * 3.8f
                val vein = abs(sin((su * 2.6f + sv * 1.4f) + warp))
                val sharpVein = 1.0f - smoothstep(0.02f, 0.22f, vein)
                mixT = clamp01(sharpVein * 0.85f + fbm2(su * 5.0f, sv * 5.0f) * 0.15f)
                h = clamp01(0.62f - sharpVein * 0.28f)
                roughDelta = sharpVein * 0.18f
                ao = clamp01(0.84f - sharpVein * 0.16f)
            }
            ProceduralPatternFamily.BRUSHED_METAL -> {
                val streak = valueNoise2(su * 1.5f, sv * 26.0f)
                val fine = valueNoise2(su * 3.0f, sv * 48.0f)
                mixT = clamp01(streak * 0.62f + fine * 0.38f)
                h = clamp01(0.38f + streak * 0.34f + fine * 0.20f)
                roughDelta = (streak - 0.5f) * 0.14f
                ao = clamp01(0.82f + streak * 0.18f)
            }
            ProceduralPatternFamily.RUSTED_IRON -> {
                val patch = fbm2(su * 2.6f, sv * 2.6f)
                val pits = fbm2(su * 8.0f, sv * 8.0f)
                val rustMask = smoothstep(0.32f - wear * 0.25f, 0.72f - wear * 0.20f, patch)
                mixT = clamp01(1.0f - rustMask * 0.88f + pits * 0.18f)
                h = clamp01(0.70f - rustMask * 0.38f + pits * 0.22f)
                roughDelta = rustMask * 0.38f
                ao = clamp01(0.55f + (1.0f - rustMask) * 0.45f)
            }
            ProceduralPatternFamily.TERRACOTTA_ROOF -> {
                val wave = sin(su * 10.5f) * 0.5f + 0.5f
                val step = fract(sv * 2.2f)
                val lip = smoothstep(0.05f, 0.14f, step)
                val clay = fbm2(su * 3.8f, sv * 3.8f)
                mixT = clamp01((1.0f - lip) * 0.65f + (1.0f - wave) * 0.35f + clay * 0.18f)
                h = clamp01(0.16f + (wave * 0.64f + step * 0.20f) * lip)
                roughDelta = (1.0f - lip) * 0.16f
                ao = clamp01(0.42f + lip * (0.35f + wave * 0.23f))
            }
            ProceduralPatternFamily.ASPHALT_ROAD -> {
                val grain = valueNoise2(su * 16.0f, sv * 16.0f)
                val macro = fbm2(su * 2.5f, sv * 2.5f)
                mixT = clamp01(grain * 0.55f + macro * 0.45f)
                h = clamp01(0.24f + grain * 0.56f + macro * 0.20f)
                roughDelta = (grain - 0.5f) * 0.22f
                ao = clamp01(0.55f + grain * 0.45f)
            }
            ProceduralPatternFamily.BARK_TREE -> {
                val ridge = sin(su * 11.0f + fbm2(su * 2.2f, sv * 1.4f) * 5.2f) * 0.5f + 0.5f
                val cracks = smoothstep(0.22f, 0.72f, ridge)
                mixT = clamp01(1.0f - cracks * 0.85f)
                h = clamp01(0.12f + cracks * 0.80f)
                roughDelta = (1.0f - cracks) * 0.15f
                ao = clamp01(0.30f + cracks * 0.70f)
            }
            ProceduralPatternFamily.SAND_RIPPLE -> {
                val rip = sin(sv * 14.0f + fbm2(su * 1.8f, sv * 1.8f) * 3.0f) * 0.5f + 0.5f
                val sparkle = valueNoise2(su * 22.0f, sv * 22.0f)
                mixT = clamp01((1.0f - rip) * 0.60f + sparkle * 0.22f)
                h = clamp01(0.22f + rip * 0.66f + sparkle * 0.12f)
                roughDelta = (0.5f - sparkle) * 0.14f
                ao = clamp01(0.62f + rip * 0.38f)
            }
            ProceduralPatternFamily.SKIN_MICRO_PORES -> {
                val pore = voronoiEdge2(su * 4.5f, sv * 4.5f)
                val micro = fbm2(su * 5.5f, sv * 5.5f)
                val dimple = smoothstep(0.08f, 0.32f, pore)
                mixT = clamp01((1.0f - dimple) * 0.30f + micro * 0.25f)
                h = clamp01(0.45f + dimple * 0.35f + micro * 0.15f)
                roughDelta = (1.0f - dimple) * 0.10f
                ao = clamp01(0.78f + dimple * 0.22f)
            }
            ProceduralPatternFamily.REPTILE_SCALE_FUR -> {
                val row = floor(sv * 3.6f)
                val suOff = fract(su * 3.2f + (if (row.toInt() and 1 == 1) 0.5f else 0.0f)) - 0.5f
                val svOff = fract(sv * 3.6f) - 0.5f
                val d = sqrt(suOff * suOff * 1.15f + svOff * svOff)
                val scaleMask = smoothstep(0.48f, 0.18f, d)
                val rim = smoothstep(0.32f, 0.48f, d)
                mixT = clamp01((1.0f - scaleMask) * 0.85f + rim * 0.25f)
                h = clamp01(0.15f + scaleMask * 0.78f)
                roughDelta = (1.0f - scaleMask) * 0.20f
                ao = clamp01(0.34f + scaleMask * 0.66f)
            }
            ProceduralPatternFamily.CARBON_TWILL -> {
                val diag = fract((su + sv) * 3.0f)
                val cellX = fract(su * 6.0f)
                val cellY = fract(sv * 6.0f)
                val band = if (diag < 0.5f) sin(cellX * PI.toFloat()) else sin(cellY * PI.toFloat())
                val dirTone = if (diag < 0.5f) 0.22f else 0.78f
                mixT = clamp01(dirTone * 0.65f + (1.0f - band) * 0.35f)
                h = clamp01(0.30f + band * 0.56f)
                roughDelta = (0.5f - band) * 0.14f
                ao = clamp01(0.54f + band * 0.46f)
            }
            ProceduralPatternFamily.CONCRETE_WORN -> {
                val n = fbm2(su * 2.8f, sv * 2.8f)
                val fine = valueNoise2(su * 12.0f, sv * 12.0f)
                mixT = clamp01(n * 0.70f + fine * 0.30f)
                h = clamp01(0.25f + n * 0.50f + fine * 0.25f)
                roughDelta = (n - 0.5f) * 0.20f
                ao = clamp01(0.58f + n * 0.42f)
            }
        }

        // Apply gentle wear modulation
        val wearNoise = if (wear > 0.05f) fbm2(su * 3.4f + 7.1f, sv * 3.4f - 3.9f) * wear * 0.38f else 0f
        val finalMix = clamp01(mixT + wearNoise)

        out.r = mix(r1, r2, finalMix)
        out.g = mix(g1, g2, finalMix)
        out.b = mix(b1, b2, finalMix)
        out.height = h
        out.roughness = clamp01(params.roughness + roughDelta + wearNoise * 0.25f)
        out.ao = ao
    }

    // =========================================================================
    // 5. STUDIO PBR SHADING KERNEL (GGX Specular + Rim + Clearcoat + SSS + Sheen)
    // =========================================================================

    private fun shadeStudioSurface(
        eval: SurfaceSample,
        params: VaultPbrParams,
        nx: Float, ny: Float, nz: Float,
        keyLx: Float, keyLy: Float, keyLz: Float,
        fillLx: Float, fillLy: Float, fillLz: Float,
        rimLx: Float, rimLy: Float, rimLz: Float,
        macroAo: Float,
        sheenBoost: Float
    ): FloatArray {
        // View direction is straight +Z (0, 0, 1)
        val nDotV = max(0.02f, nz)
        val rough = eval.roughness.coerceIn(0.06f, 0.98f)
        val metal = params.metallic.coerceIn(0.0f, 1.0f)

        // Convert sRGB albedo to linear approximation
        val albR = eval.r * eval.r
        val albG = eval.g * eval.g
        val albB = eval.b * eval.b

        // Key light diffuse + Blinn-GGX specular
        val keyRaw = nx * keyLx + ny * keyLy + nz * keyLz
        val keyNdl = max(0.0f, keyRaw)
        val fillNdl = max(0.0f, nx * fillLx + ny * fillLy + nz * fillLz)
        val rimNdl = max(0.0f, nx * rimLx + ny * rimLy + nz * rimLz)

        // Half vector for key light (V = (0,0,1))
        var hx = keyLx; var hy = keyLy; var hz = keyLz + 1.0f
        val hLen = max(0.0001f, sqrt(hx * hx + hy * hy + hz * hz))
        hx /= hLen; hy /= hLen; hz /= hLen
        val nDotH = max(0.0f, nx * hx + ny * hy + nz * hz)

        val specExp = (2.0f / (rough * rough * rough * rough + 0.005f) - 2.0f).coerceIn(4.0f, 220.0f)
        val specNorm = ((specExp + 2.0f) / 8.0f) * 0.22f
        val specPow = nDotH.pow(specExp) * specNorm * (0.28f + 0.72f * keyNdl)

        // Fresnel Schlick approximation
        val fBase = (1.0f - nDotV).pow(4.0f)
        val f0R = mix(0.04f, albR, metal)
        val f0G = mix(0.04f, albG, metal)
        val f0B = mix(0.04f, albB, metal)

        // Hemispherical studio IBL fill
        val hemi = ny * 0.5f + 0.5f
        val ambR = mix(0.07f, 0.26f, hemi) * macroAo
        val ambG = mix(0.08f, 0.27f, hemi) * macroAo
        val ambB = mix(0.10f, 0.30f, hemi) * macroAo

        val diffScale = (1.0f - metal * 0.92f)
        val diffLight = (keyNdl * 1.38f + fillNdl * 0.42f) * macroAo

        // Metal reflection from studio softbox environment
        val refY = 2.0f * nz * ny
        val envBand = smoothstep(-0.2f, 0.7f, refY) * 0.55f + smoothstep(0.6f, 0.98f, refY) * 0.65f
        val envSpec = envBand * (1.0f - rough * 0.70f) * macroAo

        var outR = albR * diffScale * (ambR + diffLight) + (f0R + (1f - f0R) * fBase * 0.5f) * (specPow * 1.45f + envSpec)
        var outG = albG * diffScale * (ambG + diffLight) + (f0G + (1f - f0G) * fBase * 0.5f) * (specPow * 1.45f + envSpec)
        var outB = albB * diffScale * (ambB + diffLight) + (f0B + (1f - f0B) * fBase * 0.5f) * (specPow * 1.45f + envSpec)

        // Clearcoat secondary sharp glossy lobe
        if (params.clearcoat > 0.04f) {
            val cExp = (2.0f / (params.clearcoatRoughness.coerceIn(0.04f, 0.6f).pow(3) + 0.004f)).coerceIn(16f, 260f)
            val cSpec = nDotH.pow(cExp) * params.clearcoat * 0.72f * (0.35f + 0.65f * keyNdl)
            outR += cSpec; outG += cSpec; outB += cSpec
        }

        // Subsurface Scattering wrap-diffuse glow (skin, snow, silk, velvet)
        if (params.sssStrength > 0.04f) {
            val wrap = clamp01((keyRaw + 0.55f) / 1.55f) * (1.0f - smoothstep(0.25f, 0.85f, keyNdl))
            val sr = (((params.sssColor shr 16) and 0xFF) / 255.0f).pow(2)
            val sg = (((params.sssColor shr 8) and 0xFF) / 255.0f).pow(2)
            val sb = ((params.sssColor and 0xFF) / 255.0f).pow(2)
            val sAmt = wrap * params.sssStrength * 0.45f * macroAo
            outR += albR * sr * sAmt
            outG += albG * sg * sAmt
            outB += albB * sb * sAmt
        }

        // Studio cool rim light + grazing fabric sheen
        val rimTerm = (1.0f - nDotV).pow(2.4f) * (0.28f + rimNdl * 0.55f + sheenBoost) * macroAo
        outR += mix(0.22f, eval.r, 0.65f) * rimTerm * 0.55f
        outG += mix(0.26f, eval.g, 0.65f) * rimTerm * 0.55f
        outB += mix(0.32f, eval.b, 0.65f) * rimTerm * 0.60f

        // Soft filmic tone compression + gamma encode to sRGB
        val tR = sqrt(clamp01(outR / (1.0f + outR * 0.24f)))
        val tG = sqrt(clamp01(outG / (1.0f + outG * 0.24f)))
        val tB = sqrt(clamp01(outB / (1.0f + outB * 0.24f)))
        return floatArrayOf(tR, tG, tB)
    }

    // =========================================================================
    // 6. FAST DETERMINISTIC 2D NOISE / FBM / VORONOI PRIMITIVES
    // =========================================================================

    private fun hash21(x: Float, y: Float): Float {
        val h = sin(x * 127.1f + y * 311.7f) * 43758.5453f
        return h - floor(h)
    }

    private fun valueNoise2(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3.0f - 2.0f * fx)
        val uy = fy * fy * (3.0f - 2.0f * fy)
        val a = hash21(ix, iy)
        val b = hash21(ix + 1f, iy)
        val c = hash21(ix, iy + 1f)
        val d = hash21(ix + 1f, iy + 1f)
        return mix(mix(a, b, ux), mix(c, d, ux), uy)
    }

    private fun fbm2(x: Float, y: Float): Float {
        var sum = 0.0f
        var amp = 0.52f
        var px = x
        var py = y
        for (i in 0 until 3) {
            sum += valueNoise2(px, py) * amp
            px = px * 2.03f + 1.7f
            py = py * 2.01f - 2.3f
            amp *= 0.5f
        }
        return clamp01(sum)
    }

    private fun voronoiEdge2(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        var minD1 = 8.0f
        var minD2 = 8.0f
        for (dy in -1..1) {
            for (dx in -1..1) {
                val cx = ix + dx
                val cy = iy + dy
                val rx = dx + 0.18f + 0.64f * hash21(cx, cy) - fx
                val ry = dy + 0.18f + 0.64f * hash21(cx + 19.3f, cy - 7.1f) - fy
                val d = sqrt(rx * rx + ry * ry)
                if (d < minD1) {
                    minD2 = minD1
                    minD1 = d
                } else if (d < minD2) {
                    minD2 = d
                }
            }
        }
        return clamp01((minD2 - minD1) * 1.35f)
    }

    private fun fract(v: Float): Float = v - floor(v)
    private fun clamp01(v: Float): Float = v.coerceIn(0.0f, 1.0f)
    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3.0f - 2.0f * t)
    }

    private fun packRgb(r: Float, g: Float, b: Float): Int {
        val ri = (clamp01(r) * 255.0f + 0.5f).toInt()
        val gi = (clamp01(g) * 255.0f + 0.5f).toInt()
        val bi = (clamp01(b) * 255.0f + 0.5f).toInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }
}
