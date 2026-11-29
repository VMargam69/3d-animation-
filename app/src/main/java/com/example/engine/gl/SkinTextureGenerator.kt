package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.Color
import com.example.engine.model.SkinPreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates high-resolution 512x512 procedural albedo and Sobel tangent-space normal maps
 * offline on-device with rich multi-octave surface micro-detail, tonal depth gradients,
 * and reusable pixel buffers to avoid allocation spikes on mobile GPUs.
 */
object SkinTextureGenerator {

    const val TEXTURE_SIZE = 512

    // Bounded packed-pixel cache (avoids recomputing 512x512 noise if a preset is re-uploaded across EGL contexts)
    private val albedoPixelCache = LinkedHashMap<SkinPreset, IntArray>(6, 0.75f, true)
    private val normalPixelCache = LinkedHashMap<SkinPreset, IntArray>(6, 0.75f, true)
    private const val MAX_CACHED_PRESETS = 6

    @Synchronized
    fun generateBitmap(preset: SkinPreset): Bitmap? {
        if (preset == SkinPreset.NONE) return null
        val pixels = albedoPixelCache[preset] ?: computeAlbedoPixels(preset).also {
            evictIfNeeded(albedoPixelCache)
            albedoPixelCache[preset] = it
        }
        val bmp = Bitmap.createBitmap(TEXTURE_SIZE, TEXTURE_SIZE, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, TEXTURE_SIZE, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE)
        return bmp
    }

    /**
     * Generates a 512x512 tangent-space normal map (RGB = 0.5 + 0.5 * N) using a 3x3 Sobel filter
     * over each preset's procedural height field for crisp micro-surface bump detail.
     */
    @Synchronized
    fun generateNormalBitmap(preset: SkinPreset): Bitmap? {
        if (preset == SkinPreset.NONE || preset == SkinPreset.UV_CHECKER) return null
        val pixels = normalPixelCache[preset] ?: computeNormalPixels(preset).also {
            evictIfNeeded(normalPixelCache)
            normalPixelCache[preset] = it
        }
        val bmp = Bitmap.createBitmap(TEXTURE_SIZE, TEXTURE_SIZE, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, TEXTURE_SIZE, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE)
        return bmp
    }

    @Synchronized
    fun clearCache() {
        albedoPixelCache.clear()
        normalPixelCache.clear()
    }

    private fun <K, V> evictIfNeeded(map: LinkedHashMap<K, V>) {
        while (map.size >= MAX_CACHED_PRESETS) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }

    private fun computeAlbedoPixels(preset: SkinPreset): IntArray {
        val pixels = IntArray(TEXTURE_SIZE * TEXTURE_SIZE)
        for (y in 0 until TEXTURE_SIZE) {
            val v = y.toFloat() / TEXTURE_SIZE
            for (x in 0 until TEXTURE_SIZE) {
                val u = x.toFloat() / TEXTURE_SIZE
                val idx = y * TEXTURE_SIZE + x
                pixels[idx] = when (preset) {
                    SkinPreset.NATURAL_SKIN -> sampleNaturalSkin(u, v, x, y)
                    SkinPreset.STYLIZED_PORCELAIN -> sampleStylizedPorcelain(u, v, x, y)
                    SkinPreset.DENIM_STREETWEAR -> sampleDenim(u, v, x, y)
                    SkinPreset.TITANIUM_ARMOR -> sampleBrushedTitanium(u, v, x, y)
                    SkinPreset.CARBON_FIBER -> sampleCarbonFiber(x, y)
                    SkinPreset.CYBER_CIRCUIT -> sampleCyberCircuit(u, v, x, y)
                    SkinPreset.ROYAL_BROCADE -> sampleRoyalBrocade(u, v, x, y)
                    SkinPreset.WARM_WOOD -> sampleWarmWood(u, v, x, y)
                    SkinPreset.UV_CHECKER -> sampleChecker(x, y)
                    SkinPreset.NONE -> Color.WHITE
                }
            }
        }
        return pixels
    }

    private fun computeNormalPixels(preset: SkinPreset): IntArray {
        val albedo = albedoPixelCache[preset] ?: computeAlbedoPixels(preset).also {
            evictIfNeeded(albedoPixelCache)
            albedoPixelCache[preset] = it
        }
        val n = TEXTURE_SIZE
        val height = FloatArray(n * n)
        for (i in 0 until n * n) {
            val c = albedo[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            height[i] = (r * 0.299f + g * 0.587f + b * 0.114f) / 255f
        }

        val strength = when (preset) {
            SkinPreset.NATURAL_SKIN -> 1.15f
            SkinPreset.STYLIZED_PORCELAIN -> 0.70f
            SkinPreset.DENIM_STREETWEAR -> 2.65f
            SkinPreset.TITANIUM_ARMOR -> 1.85f
            SkinPreset.CARBON_FIBER -> 3.10f
            SkinPreset.CYBER_CIRCUIT -> 2.30f
            SkinPreset.ROYAL_BROCADE -> 2.60f
            SkinPreset.WARM_WOOD -> 2.40f
            else -> 1.4f
        }

        val pixels = IntArray(n * n)
        for (y in 0 until n) {
            val ym = (y - 1 + n) % n
            val yp = (y + 1) % n
            val rowM = ym * n
            val row0 = y * n
            val rowP = yp * n
            for (x in 0 until n) {
                val xm = (x - 1 + n) % n
                val xp = (x + 1) % n
                // 3x3 Sobel gradients for clean anti-aliased tangent normals
                val tl = height[rowM + xm]; val tc = height[rowM + x]; val tr = height[rowM + xp]
                val ml = height[row0 + xm];                             val mr = height[row0 + xp]
                val bl = height[rowP + xm]; val bc = height[rowP + x]; val br = height[rowP + xp]

                val dx = ((tr + 2f * mr + br) - (tl + 2f * ml + bl)) * 0.25f * strength
                val dy = ((bl + 2f * bc + br) - (tl + 2f * tc + tr)) * 0.25f * strength

                var nx = -dx
                var ny = -dy
                var nz = 1f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= invLen; ny *= invLen; nz *= invLen
                pixels[row0 + x] = rgb(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, nz * 0.5f + 0.5f)
            }
        }
        return pixels
    }

    // --- Tileable Smooth Value Noise & Multi-Octave fBm ---

    private fun hash2(ix: Int, iy: Int, period: Int): Float {
        val x = ((ix % period) + period) % period
        val y = ((iy % period) + period) % period
        var n = x * 374761393 + y * 668265263 + period * 1442695041
        n = (n xor (n shr 13)) * 1274126177
        return ((n xor (n shr 16)) and 0xFFFF) / 65535f
    }

    private fun tileNoise(u: Float, v: Float, period: Int): Float {
        val fx = u * period
        val fy = v * period
        val ix = floor(fx).toInt()
        val iy = floor(fy).toInt()
        val tx = fx - ix
        val ty = fy - iy
        val sx = tx * tx * (3f - 2f * tx)
        val sy = ty * ty * (3f - 2f * ty)
        val a = hash2(ix, iy, period)
        val b = hash2(ix + 1, iy, period)
        val c = hash2(ix, iy + 1, period)
        val d = hash2(ix + 1, iy + 1, period)
        val ab = a + (b - a) * sx
        val cd = c + (d - c) * sx
        return ab + (cd - ab) * sy
    }

    private fun fbmTile(u: Float, v: Float, basePeriod: Int): Float {
        var total = 0f
        var amp = 0.55f
        var p = basePeriod
        var norm = 0f
        for (o in 0 until 4) {
            total += tileNoise(u, v, p) * amp
            norm += amp
            amp *= 0.5f
            p *= 2
        }
        return total / norm
    }

    // --- 512x512 High-Detail Material Samplers ---

    private fun sampleNaturalSkin(u: Float, v: Float, x: Int, y: Int): Int {
        // Multi-scale subcutaneous warmth mottling + delicate micro-pores + soft tonal depth
        val macroTone = (fbmTile(u, v, 6) - 0.5f) * 0.09f
        val blushZone = (tileNoise(u + 0.17f, v + 0.31f, 8) - 0.5f) * 0.055f
        val finePore = (tileNoise(u, v, 64) - 0.5f) * 0.042f
        val microCrease = sin((u * 48f + tileNoise(u, v, 16) * 2.4f) * PI.toFloat()) * 0.008f
        val grad = 0.96f + 0.05f * cos((v - 0.45f) * PI.toFloat())
        val r = (0.985f * grad) + macroTone + blushZone * 1.15f + finePore + microCrease
        val g = (0.915f * grad) + macroTone * 0.92f - blushZone * 0.25f + finePore * 0.85f + microCrease
        val b = (0.865f * grad) + macroTone * 0.80f - blushZone * 0.55f + finePore * 0.75f
        return rgb(r, g, b)
    }

    private fun sampleStylizedPorcelain(u: Float, v: Float, x: Int, y: Int): Int {
        // Velvety stylized animation skin with subtle peach-pearl gradient & soft micro-grain
        val softTone = (fbmTile(u, v, 4) - 0.5f) * 0.05f
        val warmBlush = (tileNoise(u + 0.25f, v + 0.1f, 6) - 0.5f) * 0.035f
        val satinGrain = (tileNoise(u, v, 96) - 0.5f) * 0.018f
        val verticalDepth = 0.97f + 0.035f * sin(v * PI.toFloat())
        val r = 0.995f * verticalDepth + softTone + warmBlush + satinGrain
        val g = 0.955f * verticalDepth + softTone * 0.9f + satinGrain
        val b = 0.935f * verticalDepth + softTone * 0.85f - warmBlush * 0.4f + satinGrain
        return rgb(r, g, b)
    }

    private fun sampleDenim(u: Float, v: Float, x: Int, y: Int): Int {
        // Authentic 3/1 diagonal twill denim weave with yarn slub, subtle wash fade & gold topstitching
        val twillPhase = (x + y * 2) % 8
        val twill = when {
            twillPhase < 3 -> 0.83f
            twillPhase < 6 -> 0.95f
            else -> 0.74f
        }
        val warpSlub = (tileNoise(u, v * 0.25f, 32) - 0.5f) * 0.11f
        val weftGrain = (tileNoise(u * 0.25f, v, 48) - 0.5f) * 0.07f
        val washFade = 0.90f + 0.14f * fbmTile(u, v, 4)
        // Double topstitch seam line with individual thread dashes
        val onSeamRow = (y % 128 in 4..6) || (y % 128 in 14..16)
        val stitchDash = onSeamRow && ((x % 14) in 2..9)
        if (stitchDash) {
            return rgb(0.96f, 0.78f, 0.40f)
        }
        val seamFold = if (y % 128 in 0..2) -0.14f else 0f
        val base = (twill * washFade + warpSlub + weftGrain + seamFold).coerceIn(0.35f, 1.0f)
        return rgb(base * 0.92f, base * 0.95f, (base * 1.05f).coerceAtMost(1f))
    }

    private fun sampleBrushedTitanium(u: Float, v: Float, x: Int, y: Int): Int {
        // Anisotropic horizontal brushed strokes + armor panel seams + bevel highlights + rivets
        val longStreak = (tileNoise(u * 0.12f, v, 96) - 0.5f) * 0.16f
        val fineStreak = (tileNoise(u * 0.30f, v, 256) - 0.5f) * 0.06f
        val tonalWear = (fbmTile(u, v, 6) - 0.5f) * 0.09f
        val px = x % 256
        val py = y % 256
        val inGroove = px < 3 || py < 3
        val edgeBevel = (px == 3 || px == 4 || py == 3 || py == 4)
        // Corner rivets near panel intersections
        val rx = (px - 18).toFloat()
        val ry = (py - 18).toFloat()
        val rx2 = (px - 238).toFloat()
        val ry2 = (py - 238).toFloat()
        val nearRivet = (rx * rx + ry * ry < 26f) || (rx2 * rx2 + ry * ry < 26f) ||
            (rx * rx + ry2 * ry2 < 26f) || (rx2 * rx2 + ry2 * ry2 < 26f)

        val panelMod = when {
            inGroove -> -0.26f
            edgeBevel -> 0.09f
            nearRivet -> 0.10f
            else -> 0f
        }
        val vLum = 0.87f + longStreak + fineStreak + tonalWear + panelMod
        return rgb(vLum * 0.96f, vLum * 0.99f, vLum * 1.04f)
    }

    private fun sampleCarbonFiber(x: Int, y: Int): Int {
        // Crisp 2x2 twill carbon fiber weave with curved cylindrical specular highlight per fiber tow
        val cell = 16
        val gx = (x / cell)
        val gy = (y / cell)
        val lx = (x % cell) / cell.toFloat()
        val ly = (y % cell) / cell.toFloat()
        val isHorizontalTow = ((gx + gy) % 2) == 0
        val along = if (isHorizontalTow) lx else ly
        val across = if (isHorizontalTow) ly else lx
        // Fiber bundle dome profile across width + subtle twist sheen along length
        val dome = sin(across * PI.toFloat())
        val twist = 0.82f + 0.18f * sin(along * PI.toFloat())
        val microStrand = 0.94f + 0.06f * sin(across * 6f * PI.toFloat())
        val sheen = (0.34f + 0.50f * dome * twist * microStrand)
        // Slight contrast difference between horizontal & vertical bundles for realistic anisotropy
        val dirTint = if (isHorizontalTow) 1.0f else 0.82f
        val v = (sheen * dirTint).coerceIn(0.18f, 0.95f)
        return rgb(v * 0.95f, v * 0.99f, v * 1.07f)
    }

    private fun sampleCyberCircuit(u: Float, v: Float, x: Int, y: Int): Int {
        // High-tech cyber panel with chamfered traces, glowing cyan via nodes, and subtle hex substrate
        val sub = 0.72f + 0.08f * fbmTile(u, v, 8)
        val tile = 64
        val lx = x % tile
        val ly = y % tile
        val bx = x / tile
        val by = y / tile
        val cellSeed = hash2(bx, by, 8)

        val isBusLine = (lx in 0..1) || (ly in 0..1)
        val isInnerTrace = (lx in 31..32 && ly in 10..54) ||
            (ly in 31..32 && lx in 10..54) ||
            (cellSeed > 0.45f && abs((lx - 16) - (ly - 16)) <= 1 && lx in 16..32)
        val dx = lx - 32
        val dy = ly - 32
        val d2 = dx * dx + dy * dy
        val isNodeCore = d2 <= 20
        val isNodeRing = d2 in 21..42
        val isMicroVia = ((lx - 14) * (lx - 14) + (ly - 14) * (ly - 14)) <= 9

        return when {
            isNodeCore || isMicroVia -> rgb(0.32f, 0.96f, 1.0f)
            isNodeRing -> rgb(0.24f, 0.56f, 0.88f)
            isInnerTrace -> rgb(0.42f, 0.82f, 0.98f)
            isBusLine -> rgb(0.50f, 0.58f, 0.72f)
            else -> rgb(sub * 0.92f, sub * 0.96f, sub * 1.05f)
        }
    }

    private fun sampleRoyalBrocade(u: Float, v: Float, x: Int, y: Int): Int {
        // Rich silk brocade with woven thread micro-grain + ornate lotus medallion & trellis gold work
        val silkWeave = ((x % 4 == 0) || (y % 4 == 0))
        val weaveBoost = if (silkWeave) 0.045f else -0.02f
        val cu = ((u * 6f) % 1f) - 0.5f
        val cv = ((v * 6f) % 1f) - 0.5f
        val r = sqrt(cu * cu + cv * cv)
        val angle = kotlin.math.atan2(cv, cu)
        val lotusPetal = 0.24f + 0.075f * cos(angle * 8f)
        val innerRing = abs(r - 0.11f) < 0.025f
        val petalEdge = abs(r - lotusPetal) < 0.032f
        val trellis = abs(abs(cu) + abs(cv) - 0.48f) < 0.030f
        val centerJewel = r < 0.055f

        val tonalDepth = 0.82f + 0.10f * fbmTile(u, v, 6) + weaveBoost
        return when {
            centerJewel || petalEdge || innerRing -> rgb(1.0f, 0.91f, 0.62f)
            trellis -> rgb(0.98f, 0.86f, 0.56f)
            r < lotusPetal -> rgb((tonalDepth + 0.09f), (tonalDepth + 0.05f) * 0.95f, tonalDepth * 0.86f)
            else -> rgb(tonalDepth, tonalDepth * 0.93f, tonalDepth * 0.84f)
        }
    }

    private fun sampleWarmWood(u: Float, v: Float, x: Int, y: Int): Int {
        // Natural cathedral wood grain rings + fine cellulose fiber streaks + subtle plank seams
        val warp = fbmTile(u, v, 5) * 1.65f
        val ringVal = sin(((u * 14f) + warp + sin(v * 2f * PI.toFloat()) * 0.45f) * PI.toFloat())
        val ringSharp = (ringVal * 0.5f + 0.5f)
        val ringCurve = ringSharp * ringSharp * (3f - 2f * ringSharp)
        val fineFiber = (tileNoise(u * 6f, v * 0.35f, 64) - 0.5f) * 0.09f
        val poreDash = if (tileNoise(u * 2f, v * 0.25f, 128) > 0.84f) -0.07f else 0f
        val plankSeam = if (x % 256 < 2) -0.22f else 0f
        val depth = (0.68f + 0.26f * ringCurve + fineFiber + poreDash + plankSeam).coerceIn(0.28f, 1.0f)
        return rgb(depth * 1.02f, depth * 0.84f, depth * 0.63f)
    }

    private fun sampleChecker(x: Int, y: Int): Int {
        val majorEven = ((x / 64) + (y / 64)) % 2 == 0
        val subLine = (x % 16 == 0) || (y % 16 == 0)
        return when {
            subLine -> rgb(0.56f, 0.64f, 0.78f)
            majorEven -> rgb(0.95f, 0.97f, 1.0f)
            else -> rgb(0.26f, 0.31f, 0.42f)
        }
    }

    private fun rgb(r: Float, g: Float, b: Float): Int = Color.rgb(
        (r.coerceIn(0f, 1f) * 255f).toInt(),
        (g.coerceIn(0f, 1f) * 255f).toInt(),
        (b.coerceIn(0f, 1f) * 255f).toInt()
    )
}
