package com.example.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.Keep
import com.example.engine.model.FlipbookLoopMode
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NativeUvBakerBridge
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class UvPaintKitFilesResult(
    val targetColorFile: File,
    val edgeGuideFile: File,
    val resolution: Int,
    val triangleCount: Int,
    val usedNative: Boolean,
    val elapsedMs: Float
)

data class GeneratedPbrFilesResult(
    val heightMapPath: String,
    val normalMapPath: String,
    val roughnessMapPath: String,
    val width: Int,
    val height: Int,
    val usedNative: Boolean,
    val elapsedMs: Float
)

data class FlipbookUvRect(
    val uOffset: Float = 0f,
    val vOffset: Float = 0f,
    val uScale: Float = 1f,
    val vScale: Float = 1f,
    val frameIndex: Int = 0
)

@Keep
object NativePbrUvKitBridge {

    private var libraryLoaded = false

    init {
        try {
            System.loadLibrary("draftrig_native")
            libraryLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            libraryLoaded = false
        } catch (_: Throwable) {
            libraryLoaded = false
        }
    }

    val isNativeAvailable: Boolean
        get() = libraryLoaded

    @Keep
    @JvmStatic
    external fun nativeGeneratePbrMapsBitmaps(
        albedoBitmap: Bitmap,
        bumpStrength: Float,
        roughnessBias: Float,
        outHeightBitmap: Bitmap,
        outNormalBitmap: Bitmap,
        outRoughnessBitmap: Bitmap
    ): Boolean

    @Keep
    @JvmStatic
    external fun nativeGeneratePbrMapsArgb(
        width: Int,
        height: Int,
        albedoArgb: IntArray,
        bumpStrength: Float,
        roughnessBias: Float,
        outHeightArgb: IntArray,
        outNormalArgb: IntArray,
        outRoughnessArgb: IntArray
    ): Boolean

    @Keep
    @JvmStatic
    external fun nativeRasterizeUvPaintKitBitmaps(
        resolution: Int,
        positions: FloatArray?,
        normals: FloatArray?,
        uvs: FloatArray,
        vertexColors: FloatArray?,
        useVertexColors: Boolean,
        indices: IntArray,
        baseColorArgb: Int,
        gutterPx: Int,
        flipV: Boolean,
        outTargetColorBitmap: Bitmap,
        outEdgeGuideBitmap: Bitmap
    ): Int

    fun computeFlipbookUvRect(
        rows: Int,
        cols: Int,
        fps: Float,
        loopMode: FlipbookLoopMode,
        timeSec: Float
    ): FlipbookUvRect {
        val safeRows = rows.coerceIn(1, 16)
        val safeCols = cols.coerceIn(1, 16)
        val totalCells = safeRows * safeCols
        if (totalCells <= 1) {
            return FlipbookUvRect(0f, 0f, 1f, 1f, 0)
        }
        val safeFps = fps.coerceIn(0.25f, 60f)
        val rawIdx = floor(max(0f, timeSec) * safeFps).toInt()
        val cellIdx = when (loopMode) {
            FlipbookLoopMode.LOOP -> ((rawIdx % totalCells) + totalCells) % totalCells
            FlipbookLoopMode.ONCE -> rawIdx.coerceIn(0, totalCells - 1)
            FlipbookLoopMode.PING_PONG -> {
                if (totalCells <= 2) {
                    rawIdx and 1
                } else {
                    val period = (totalCells - 1) * 2
                    val m = ((rawIdx % period) + period) % period
                    if (m < totalCells) m else (period - m)
                }
            }
        }
        val col = cellIdx % safeCols
        val row = cellIdx / safeCols
        val uScale = 1f / safeCols.toFloat()
        val vScale = 1f / safeRows.toFloat()
        return FlipbookUvRect(
            uOffset = col * uScale,
            vOffset = row * vScale,
            uScale = uScale,
            vScale = vScale,
            frameIndex = cellIdx
        )
    }

    fun generatePbrMapsArgb(
        width: Int,
        height: Int,
        albedoArgb: IntArray,
        bumpStrength: Float = 1.2f,
        roughnessBias: Float = 0.5f,
        outHeightArgb: IntArray,
        outNormalArgb: IntArray,
        outRoughnessArgb: IntArray
    ): Boolean {
        val count = width * height
        if (width < 2 || height < 2 || albedoArgb.size < count ||
            outHeightArgb.size < count || outNormalArgb.size < count || outRoughnessArgb.size < count
        ) {
            return false
        }
        val clampedBump = bumpStrength.coerceIn(0.1f, 3.0f)
        val clampedBias = roughnessBias.coerceIn(0.0f, 1.0f)
        if (libraryLoaded) {
            val ok = runCatching {
                nativeGeneratePbrMapsArgb(
                    width, height, albedoArgb, clampedBump, clampedBias,
                    outHeightArgb, outNormalArgb, outRoughnessArgb
                )
            }.getOrDefault(false)
            if (ok) return true
        }
        return generatePbrMapsArgbFallback(
            width, height, albedoArgb, clampedBump, clampedBias,
            outHeightArgb, outNormalArgb, outRoughnessArgb
        )
    }

    fun generatePbrMapsToFiles(
        context: Context,
        albedoBitmap: Bitmap,
        fileStem: String,
        bumpStrength: Float = 1.2f,
        roughnessBias: Float = 0.5f
    ): GeneratedPbrFilesResult? {
        val t0 = System.nanoTime()
        val maxDim = 1024
        val workBitmap = if (albedoBitmap.width > maxDim || albedoBitmap.height > maxDim || albedoBitmap.config != Bitmap.Config.ARGB_8888) {
            val scale = min(1f, min(maxDim.toFloat() / albedoBitmap.width.coerceAtLeast(1), maxDim.toFloat() / albedoBitmap.height.coerceAtLeast(1)))
            val w = (albedoBitmap.width * scale).roundToInt().coerceAtLeast(2)
            val h = (albedoBitmap.height * scale).roundToInt().coerceAtLeast(2)
            val scaled = Bitmap.createScaledBitmap(albedoBitmap, w, h, true)
            if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false).also {
                if (scaled !== albedoBitmap) scaled.recycle()
            }
        } else {
            albedoBitmap
        }

        val w = workBitmap.width
        val h = workBitmap.height
        val hBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val nBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        val clampedBump = bumpStrength.coerceIn(0.1f, 3.0f)
        val clampedBias = roughnessBias.coerceIn(0.0f, 1.0f)
        var usedNative = false

        if (libraryLoaded) {
            usedNative = runCatching {
                nativeGeneratePbrMapsBitmaps(workBitmap, clampedBump, clampedBias, hBmp, nBmp, rBmp)
            }.getOrDefault(false)
        }
        if (!usedNative) {
            val pixels = IntArray(w * h)
            val outH = IntArray(w * h)
            val outN = IntArray(w * h)
            val outR = IntArray(w * h)
            workBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            if (!generatePbrMapsArgbFallback(w, h, pixels, clampedBump, clampedBias, outH, outN, outR)) {
                hBmp.recycle(); nBmp.recycle(); rBmp.recycle()
                if (workBitmap !== albedoBitmap) workBitmap.recycle()
                return null
            }
            hBmp.setPixels(outH, 0, w, 0, 0, w, h)
            nBmp.setPixels(outN, 0, w, 0, 0, w, h)
            rBmp.setPixels(outR, 0, w, 0, 0, w, h)
        }

        if (workBitmap !== albedoBitmap) workBitmap.recycle()

        val texDir = File(context.filesDir, "textures").apply { mkdirs() }
        val safeStem = sanitizeStem(fileStem)
        val stamp = System.currentTimeMillis()
        val heightFile = File(texDir, "${safeStem}_height_${stamp}.png")
        val normalFile = File(texDir, "${safeStem}_normal_${stamp}.png")
        val roughFile = File(texDir, "${safeStem}_roughness_${stamp}.png")

        savePng(hBmp, heightFile)
        savePng(nBmp, normalFile)
        savePng(rBmp, roughFile)
        hBmp.recycle(); nBmp.recycle(); rBmp.recycle()

        val elapsedMs = (System.nanoTime() - t0) / 1_000_000f
        return GeneratedPbrFilesResult(
            heightMapPath = heightFile.absolutePath,
            normalMapPath = normalFile.absolutePath,
            roughnessMapPath = roughFile.absolutePath,
            width = w,
            height = h,
            usedNative = usedNative,
            elapsedMs = elapsedMs
        )
    }

    fun generatePbrMapsForMaterial(
        context: Context,
        material: MaterialData,
        fileStem: String,
        bumpStrength: Float = 1.2f,
        roughnessBias: Float = 0.5f
    ): GeneratedPbrFilesResult? {
        val albedoPath = material.texturePath?.takeIf { it.isNotBlank() && File(it).exists() }
        val srcBitmap: Bitmap? = if (albedoPath != null) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(albedoPath, bounds)
                var sample = 1
                while ((bounds.outWidth / sample) > 1024 || (bounds.outHeight / sample) > 1024) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    albedoPath,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            }.getOrNull()
        } else {
            val dim = 256
            val pixels = IntArray(dim * dim)
            val baseR = ((material.baseColor ushr 16) and 0xFFL).toInt()
            val baseG = ((material.baseColor ushr 8) and 0xFFL).toInt()
            val baseB = (material.baseColor and 0xFFL).toInt()
            for (y in 0 until dim) {
                for (x in 0 until dim) {
                    val h = ((x * 374761393 + y * 668265263) xor 0x5bf03635) * 1274126177
                    val grain = (((h ushr 24) and 0xFF) - 128) / 8
                    val r = (baseR + grain).coerceIn(0, 255)
                    val g = (baseG + grain).coerceIn(0, 255)
                    val b = (baseB + grain).coerceIn(0, 255)
                    pixels[y * dim + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            Bitmap.createBitmap(pixels, dim, dim, Bitmap.Config.ARGB_8888)
        }
        if (srcBitmap == null) return null
        return try {
            generatePbrMapsToFiles(context, srcBitmap, fileStem, bumpStrength, roughnessBias)
        } finally {
            srcBitmap.recycle()
        }
    }

    fun exportUvPaintKitFiles(
        context: Context,
        mesh: MeshData,
        material: MaterialData,
        nodeName: String,
        resolution: Int = 1024,
        gutterPx: Int = 4
    ): UvPaintKitFilesResult? {
        val t0 = System.nanoTime()
        val res = resolution.coerceIn(256, 2048)
        val preparedMesh = if (NativeUvBakerBridge.hasValidUvs(mesh)) {
            mesh
        } else {
            NativeUvBakerBridge.autoUvUnwrapAndPack(mesh, res, paddingPx = max(gutterPx * 2, 6), preRotateDeg = 90).mesh
        }

        val targetBmp = Bitmap.createBitmap(res, res, Bitmap.Config.ARGB_8888)
        val edgeBmp = Bitmap.createBitmap(res, res, Bitmap.Config.ARGB_8888)
        val baseColorArgb = (0xFF000000L or (material.baseColor and 0x00FFFFFFL)).toInt()

        var usedNative = false
        var tris = -1
        if (libraryLoaded) {
            tris = runCatching {
                nativeRasterizeUvPaintKitBitmaps(
                    resolution = res,
                    positions = preparedMesh.vertices,
                    normals = preparedMesh.normals,
                    uvs = preparedMesh.uvs,
                    vertexColors = preparedMesh.colors,
                    useVertexColors = preparedMesh.useVertexColors,
                    indices = preparedMesh.indices,
                    baseColorArgb = baseColorArgb,
                    gutterPx = gutterPx,
                    flipV = false,
                    outTargetColorBitmap = targetBmp,
                    outEdgeGuideBitmap = edgeBmp
                )
            }.getOrDefault(-1)
            usedNative = tris >= 0
        }

        if (!usedNative) {
            val targetPixels = IntArray(res * res)
            val edgePixels = IntArray(res * res)
            tris = rasterizeUvPaintKitFallback(
                resolution = res,
                mesh = preparedMesh,
                baseColorArgb = baseColorArgb,
                gutterPx = gutterPx,
                outTargetArgb = targetPixels,
                outEdgeArgb = edgePixels
            )
            if (tris < 0) {
                targetBmp.recycle(); edgeBmp.recycle()
                return null
            }
            targetBmp.setPixels(targetPixels, 0, res, 0, 0, res, res)
            edgeBmp.setPixels(edgePixels, 0, res, 0, 0, res, res)
        }

        val outDir = File(context.cacheDir, "uv_kits").apply { mkdirs() }
        val safeStem = sanitizeStem(nodeName)
        val targetFile = File(outDir, "${safeStem}_uv_target_color_${res}px.png")
        val edgeFile = File(outDir, "${safeStem}_uv_edge_guide_${res}px.png")

        savePng(targetBmp, targetFile)
        savePng(edgeBmp, edgeFile)
        targetBmp.recycle(); edgeBmp.recycle()

        val elapsedMs = (System.nanoTime() - t0) / 1_000_000f
        return UvPaintKitFilesResult(
            targetColorFile = targetFile,
            edgeGuideFile = edgeFile,
            resolution = res,
            triangleCount = tris,
            usedNative = usedNative,
            elapsedMs = elapsedMs
        )
    }

    fun rasterizeUvPaintKitFallback(
        resolution: Int,
        mesh: MeshData,
        baseColorArgb: Int,
        gutterPx: Int = 4,
        outTargetArgb: IntArray,
        outEdgeArgb: IntArray
    ): Int {
        val total = resolution * resolution
        if (resolution < 64 || mesh.vertexCount < 3 || mesh.triangleCount <= 0 ||
            mesh.uvs.size < mesh.vertexCount * 2 || outTargetArgb.size < total || outEdgeArgb.size < total
        ) {
            return -1
        }
        val bgColor = (0xFF shl 24) or (22 shl 16) or (24 shl 8) or 28
        val pureBlack = (0xFF shl 24)
        outTargetArgb.fill(bgColor, 0, total)
        outEdgeArgb.fill(pureBlack, 0, total)

        val occupied = BooleanArray(total)
        val scale = (resolution - 1).toFloat()
        val baseR = (baseColorArgb ushr 16) and 0xFF
        val baseG = (baseColorArgb ushr 8) and 0xFF
        val baseB = baseColorArgb and 0xFF
        val triCount = mesh.triangleCount
        val vCount = mesh.vertexCount
        var rasterized = 0

        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) continue

            val x0 = mesh.uvs[i0 * 2].coerceIn(0f, 1f) * scale
            val y0 = mesh.uvs[i0 * 2 + 1].coerceIn(0f, 1f) * scale
            val x1 = mesh.uvs[i1 * 2].coerceIn(0f, 1f) * scale
            val y1 = mesh.uvs[i1 * 2 + 1].coerceIn(0f, 1f) * scale
            val x2 = mesh.uvs[i2 * 2].coerceIn(0f, 1f) * scale
            val y2 = mesh.uvs[i2 * 2 + 1].coerceIn(0f, 1f) * scale

            val denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
            if (abs(denom) >= 1e-4f) {
                val invDenom = 1f / denom
                val minX = floor(min(x0, min(x1, x2))).toInt().coerceAtLeast(0)
                val maxX = ceil(max(x0, max(x1, x2))).toInt().coerceAtMost(resolution - 1)
                val minY = floor(min(y0, min(y1, y2))).toInt().coerceAtLeast(0)
                val maxY = ceil(max(y0, max(y1, y2))).toInt().coerceAtMost(resolution - 1)

                val vc = mesh.colors
                val useVc = mesh.useVertexColors && vc.size >= vCount * 3
                for (py in minY..maxY) {
                    val fy = py + 0.5f
                    for (px in minX..maxX) {
                        val fx = px + 0.5f
                        val w0 = ((y1 - y2) * (fx - x2) + (x2 - x1) * (fy - y2)) * invDenom
                        val w1 = ((y2 - y0) * (fx - x2) + (x0 - x2) * (fy - y2)) * invDenom
                        val w2 = 1f - w0 - w1
                        if (w0 >= -1e-4f && w1 >= -1e-4f && w2 >= -1e-4f) {
                            var cr = baseR
                            var cg = baseG
                            var cb = baseB
                            if (useVc) {
                                cr = ((vc[i0 * 3] * w0 + vc[i1 * 3] * w1 + vc[i2 * 3] * w2).coerceIn(0f, 1f) * 255f).roundToInt()
                                cg = ((vc[i0 * 3 + 1] * w0 + vc[i1 * 3 + 1] * w1 + vc[i2 * 3 + 1] * w2).coerceIn(0f, 1f) * 255f).roundToInt()
                                cb = ((vc[i0 * 3 + 2] * w0 + vc[i1 * 3 + 2] * w1 + vc[i2 * 3 + 2] * w2).coerceIn(0f, 1f) * 255f).roundToInt()
                            }
                            val idx = py * resolution + px
                            outTargetArgb[idx] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
                            occupied[idx] = true
                        }
                    }
                }
                rasterized++
            }

            drawWuLineWhiteArgb(outEdgeArgb, resolution, x0, y0, x1, y1, 0.95f)
            drawWuLineWhiteArgb(outEdgeArgb, resolution, x1, y1, x2, y2, 0.95f)
            drawWuLineWhiteArgb(outEdgeArgb, resolution, x2, y2, x0, y0, 0.95f)
        }

        val passes = gutterPx.coerceIn(0, 12)
        if (passes > 0 && rasterized > 0) {
            val nextColor = outTargetArgb.copyOf()
            val nextOcc = occupied.copyOf()
            val dx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
            val dy = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)
            for (p in 0 until passes) {
                var expanded = false
                for (y in 0 until resolution) {
                    for (x in 0 until resolution) {
                        val idx = y * resolution + x
                        if (occupied[idx]) continue
                        var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                        for (n in 0 until 8) {
                            val nx = x + dx[n]
                            val ny = y + dy[n]
                            if (nx < 0 || ny < 0 || nx >= resolution || ny >= resolution) continue
                            val nIdx = ny * resolution + nx
                            if (occupied[nIdx]) {
                                val c = outTargetArgb[nIdx]
                                sr += (c ushr 16) and 0xFF
                                sg += (c ushr 8) and 0xFF
                                sb += c and 0xFF
                                cnt++
                            }
                        }
                        if (cnt > 0) {
                            nextColor[idx] = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                            nextOcc[idx] = true
                            expanded = true
                        }
                    }
                }
                if (!expanded) break
                nextColor.copyInto(outTargetArgb)
                nextOcc.copyInto(occupied)
            }
        }
        return rasterized
    }

    private fun generatePbrMapsArgbFallback(
        width: Int,
        height: Int,
        albedoArgb: IntArray,
        bumpStrength: Float,
        roughnessBias: Float,
        outHeightArgb: IntArray,
        outNormalArgb: IntArray,
        outRoughnessArgb: IntArray
    ): Boolean {
        val total = width * height
        val luma = FloatArray(total)
        var minL = 1f
        var maxL = 0f
        for (i in 0 until total) {
            val c = albedoArgb[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lv = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            luma[i] = lv
            if (lv < minL) minL = lv
            if (lv > maxL) maxL = lv
        }
        val span = maxL - minL
        if (span > 0.02f) {
            val invSpan = 1f / span
            for (i in 0 until total) {
                val raw = luma[i]
                luma[i] = raw * 0.45f + ((raw - minL) * invSpan) * 0.55f
            }
        }

        val gradScale = bumpStrength * 2.2f
        val inv16 = 1f / 16f
        val inv9 = 1f / 9f
        for (y in 0 until height) {
            val ym1 = max(0, y - 1)
            val yp1 = min(height - 1, y + 1)
            for (x in 0 until width) {
                val xm1 = max(0, x - 1)
                val xp1 = min(width - 1, x + 1)
                val tl = luma[ym1 * width + xm1]
                val tc = luma[ym1 * width + x]
                val tr = luma[ym1 * width + xp1]
                val ml = luma[y * width + xm1]
                val mc = luma[y * width + x]
                val mr = luma[y * width + xp1]
                val bl = luma[yp1 * width + xm1]
                val bc = luma[yp1 * width + x]
                val br = luma[yp1 * width + xp1]

                val outIdx = y * width + x
                val hb = (mc.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                outHeightArgb[outIdx] = (0xFF shl 24) or (hb shl 16) or (hb shl 8) or hb

                val gx = ((3f * tr + 10f * mr + 3f * br) - (3f * tl + 10f * ml + 3f * bl)) * inv16
                val gy = ((3f * bl + 10f * bc + 3f * br) - (3f * tl + 10f * tc + 3f * tr)) * inv16
                val nx = -gx * gradScale
                val ny = -gy * gradScale
                val nz = 1f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                val nr = ((nx * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val ng = ((ny * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val nb = ((nz * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                outNormalArgb[outIdx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb

                val mean = (tl + tc + tr + ml + mc + mr + bl + bc + br) * inv9
                val d0 = tl - mean; val d1 = tc - mean; val d2 = tr - mean
                val d3 = ml - mean; val d4 = mc - mean; val d5 = mr - mean
                val d6 = bl - mean; val d7 = bc - mean; val d8 = br - mean
                val variance = (d0 * d0 + d1 * d1 + d2 * d2 + d3 * d3 + d4 * d4 + d5 * d5 + d6 * d6 + d7 * d7 + d8 * d8) * inv9
                val stdDev = sqrt(max(0f, variance))
                val cavity = max(0f, mean - mc)
                val rough = (roughnessBias + stdDev * 1.45f + cavity * 0.65f - 0.08f).coerceIn(0.04f, 0.98f)
                val rb = (rough * 255f).roundToInt().coerceIn(0, 255)
                outRoughnessArgb[outIdx] = (0xFF shl 24) or (rb shl 16) or (rb shl 8) or rb
            }
        }
        return true
    }

    private fun blendWhitePixelArgb(buf: IntArray, res: Int, x: Int, y: Int, alpha: Float) {
        if (x < 0 || y < 0 || x >= res || y >= res || alpha <= 0f) return
        val idx = y * res + x
        val cur = buf[idx] and 0xFF
        val add = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val v = max(cur, add)
        buf[idx] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    private fun drawWuLineWhiteArgb(buf: IntArray, res: Int, x0In: Float, y0In: Float, x1In: Float, y1In: Float, intensity: Float) {
        var x0 = x0In; var y0 = y0In; var x1 = x1In; var y1 = y1In
        val steep = abs(y1 - y0) > abs(x1 - x0)
        if (steep) {
            val t0 = x0; x0 = y0; y0 = t0
            val t1 = x1; x1 = y1; y1 = t1
        }
        if (x0 > x1) {
            val tx = x0; x0 = x1; x1 = tx
            val ty = y0; y0 = y1; y1 = ty
        }
        val dx = x1 - x0
        val dy = y1 - y0
        val gradient = if (dx < 1e-5f) 0f else dy / dx
        fun plot(px: Int, py: Int, c: Float) {
            if (steep) blendWhitePixelArgb(buf, res, py, px, c * intensity)
            else blendWhitePixelArgb(buf, res, px, py, c * intensity)
        }
        fun fpart(v: Float) = v - floor(v)
        fun rfpart(v: Float) = 1f - fpart(v)

        val xend0 = kotlin.math.round(x0)
        val yend0 = y0 + gradient * (xend0 - x0)
        val xgap0 = rfpart(x0 + 0.5f)
        val xpxl1 = xend0.toInt()
        val ypxl1 = floor(yend0).toInt()
        plot(xpxl1, ypxl1, rfpart(yend0) * xgap0)
        plot(xpxl1, ypxl1 + 1, fpart(yend0) * xgap0)
        var intery = yend0 + gradient

        val xend1 = kotlin.math.round(x1)
        val yend1 = y1 + gradient * (xend1 - x1)
        val xgap1 = fpart(x1 + 0.5f)
        val xpxl2 = xend1.toInt()
        val ypxl2 = floor(yend1).toInt()
        plot(xpxl2, ypxl2, rfpart(yend1) * xgap1)
        plot(xpxl2, ypxl2 + 1, fpart(yend1) * xgap1)

        for (x in (xpxl1 + 1) until xpxl2) {
            val iy = floor(intery).toInt()
            plot(x, iy, rfpart(intery))
            plot(x, iy + 1, fpart(intery))
            intery += gradient
        }
    }

    private fun savePng(bitmap: Bitmap, dest: File) {
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun sanitizeStem(raw: String): String {
        val cleaned = raw.lowercase(Locale.US).replace(Regex("[^a-z0-9_]+"), "_").trim('_')
        return cleaned.ifBlank { "mesh" }.take(32)
    }
}
