package com.example.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.model.MeshData
import com.example.engine.model.NativeTurboBatchBridge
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
 * Canonical 28x28 Verlet-draped 3D cloth mesh (784 vertices, 1,458 triangles) draped over
 * a studio sphere (r = 0.72) with natural vertical gravity pleats and 4 hanging pointed corners.
 * Computed once lazily (< 80 KB RAM) and reused for all 14 Textiles & Leather swatches.
 */
internal class DrapedClothMesh private constructor(
    val gridN: Int,
    val posX: FloatArray,
    val posY: FloatArray,
    val posZ: FloatArray,
    val normX: FloatArray,
    val normY: FloatArray,
    val normZ: FloatArray,
    val tanX: FloatArray,
    val tanY: FloatArray,
    val tanZ: FloatArray,
    val uCoord: FloatArray,
    val vCoord: FloatArray,
    val foldAo: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = posX.size
    val triangleCount: Int get() = indices.size / 3

    companion object {
        const val GRID_N = 28
        const val SPHERE_CENTER_Y = 0.24f
        const val SPHERE_RADIUS = 0.66f

        fun buildDeterministic(): DrapedClothMesh {
            val n = GRID_N
            val count = n * n
            val px = FloatArray(count)
            val py = FloatArray(count)
            val pz = FloatArray(count)
            val oldX = FloatArray(count)
            val oldY = FloatArray(count)
            val oldZ = FloatArray(count)
            val uArr = FloatArray(count)
            val vArr = FloatArray(count)

            // Square cloth sheet rotated 45 deg around Y so pointed corners drape clearly
            // into lower-left, lower-right, front, and back quadrants below the sphere equator.
            val halfSpan = 1.24f
            val cos45 = 0.70710677f
            val sin45 = 0.70710677f
            val restStep = (halfSpan * 2f) / (n - 1)
            val restDiag = restStep * 1.4142135f
            val restBend = restStep * 2f

            for (j in 0 until n) {
                val v = j.toFloat() / (n - 1)
                val lz = (v - 0.5f) * (halfSpan * 2f)
                for (i in 0 until n) {
                    val u = i.toFloat() / (n - 1)
                    val lx = (u - 0.5f) * (halfSpan * 2f)
                    val idx = j * n + i
                    val wx = lx * cos45 - lz * sin45
                    val wz = lx * sin45 + lz * cos45
                    val angle = atan2(wz, wx)
                    val radial = sqrt(wx * wx + wz * wz)
                    // Subtle deterministic 8-pleat radial ripple seed so crisp natural folds form
                    val pleatSeed = sin(angle * 8f + 0.35f) * 0.022f * smoothstep(0.32f, 1.05f, radial)
                    px[idx] = wx
                    py[idx] = SPHERE_CENTER_Y + SPHERE_RADIUS + 0.04f + pleatSeed
                    pz[idx] = wz
                    oldX[idx] = px[idx]
                    oldY[idx] = py[idx]
                    oldZ[idx] = pz[idx]
                    uArr[idx] = u
                    vArr[idx] = v
                }
            }

            // Pin only the very center apex vertex slightly above the sphere pole so cloth stays centered
            val c0 = (n / 2 - 1) * n + (n / 2 - 1)
            val c1 = (n / 2 - 1) * n + (n / 2)
            val c2 = (n / 2) * n + (n / 2 - 1)
            val c3 = (n / 2) * n + (n / 2)
            val pinned = BooleanArray(count)
            pinned[c0] = true; pinned[c1] = true; pinned[c2] = true; pinned[c3] = true

            val collideR = SPHERE_RADIUS + 0.018f
            val damping = 0.965f
            val gravity = -0.0048f

            // 60 deterministic Verlet steps with 4 constraint solver iterations per step
            for (step in 0 until 60) {
                // 1. Verlet integration + mild outward radial pleat wave in skirt zone
                for (k in 0 until count) {
                    if (pinned[k]) continue
                    val vx = (px[k] - oldX[k]) * damping
                    val vy = (py[k] - oldY[k]) * damping
                    val vz = (pz[k] - oldZ[k]) * damping
                    oldX[k] = px[k]
                    oldY[k] = py[k]
                    oldZ[k] = pz[k]
                    px[k] += vx
                    py[k] += vy + gravity
                    pz[k] += vz

                    // Gentle radial pleat shaping below sphere equator to produce crisp studio drapery folds
                    if (py[k] < SPHERE_CENTER_Y + 0.08f) {
                        val r = sqrt(px[k] * px[k] + pz[k] * pz[k]).coerceAtLeast(1e-4f)
                        val ang = atan2(pz[k], px[k])
                        val skirtT = ((SPHERE_CENTER_Y + 0.08f - py[k]) * 0.9f).coerceIn(0f, 1f)
                        val foldForce = sin(ang * 8f + 0.4f) * 0.00145f * skirtT
                        px[k] += (px[k] / r) * foldForce
                        pz[k] += (pz[k] / r) * foldForce
                    }
                }

                // 2. Structural, shear, and bend distance constraints + sphere collision
                for (iter in 0 until 4) {
                    // Horizontal structural
                    for (j in 0 until n) {
                        val row = j * n
                        for (i in 0 until n - 1) {
                            solveDist(px, py, pz, pinned, row + i, row + i + 1, restStep, 0.92f)
                        }
                    }
                    // Vertical structural
                    for (j in 0 until n - 1) {
                        val row = j * n
                        val nextRow = (j + 1) * n
                        for (i in 0 until n) {
                            solveDist(px, py, pz, pinned, row + i, nextRow + i, restStep, 0.92f)
                        }
                    }
                    // Shear diagonals
                    for (j in 0 until n - 1) {
                        val row = j * n
                        val nextRow = (j + 1) * n
                        for (i in 0 until n - 1) {
                            solveDist(px, py, pz, pinned, row + i, nextRow + i + 1, restDiag, 0.55f)
                            solveDist(px, py, pz, pinned, row + i + 1, nextRow + i, restDiag, 0.55f)
                        }
                    }
                    // Bend skip-2
                    for (j in 0 until n) {
                        val row = j * n
                        for (i in 0 until n - 2) {
                            solveDist(px, py, pz, pinned, row + i, row + i + 2, restBend, 0.25f)
                        }
                    }
                    for (j in 0 until n - 2) {
                        val row = j * n
                        val next2 = (j + 2) * n
                        for (i in 0 until n) {
                            solveDist(px, py, pz, pinned, row + i, next2 + i, restBend, 0.25f)
                        }
                    }

                    // Sphere collision with gentle cap friction
                    for (k in 0 until count) {
                        val dx = px[k]
                        val dy = py[k] - SPHERE_CENTER_Y
                        val dz = pz[k]
                        val distSq = dx * dx + dy * dy + dz * dz
                        if (distSq < collideR * collideR) {
                            val dist = sqrt(distSq).coerceAtLeast(1e-5f)
                            val scale = collideR / dist
                            px[k] = dx * scale
                            py[k] = SPHERE_CENTER_Y + dy * scale
                            pz[k] = dz * scale
                            if (dy > 0.15f) {
                                oldX[k] = mix(oldX[k], px[k], 0.35f)
                                oldY[k] = mix(oldY[k], py[k], 0.35f)
                                oldZ[k] = mix(oldZ[k], pz[k], 0.35f)
                            }
                        }
                        // Prevent hanging corners from clipping too far below studio floor plane
                        if (py[k] < -0.92f) {
                            py[k] = -0.92f
                        }
                    }
                }
            }

            // Build triangle index list (27 * 27 * 2 = 1,458 triangles)
            val triCount = (n - 1) * (n - 1) * 2
            val indices = IntArray(triCount * 3)
            var outIdx = 0
            for (j in 0 until n - 1) {
                for (i in 0 until n - 1) {
                    val v00 = j * n + i
                    val v10 = v00 + 1
                    val v01 = (j + 1) * n + i
                    val v11 = v01 + 1
                    indices[outIdx++] = v00; indices[outIdx++] = v01; indices[outIdx++] = v10
                    indices[outIdx++] = v10; indices[outIdx++] = v01; indices[outIdx++] = v11
                }
            }

            // Compute smooth area-weighted vertex normals & U-tangents
            val nx = FloatArray(count)
            val ny = FloatArray(count)
            val nz = FloatArray(count)
            for (t in 0 until triCount) {
                val i0 = indices[t * 3]
                val i1 = indices[t * 3 + 1]
                val i2 = indices[t * 3 + 2]
                val e1x = px[i1] - px[i0]; val e1y = py[i1] - py[i0]; val e1z = pz[i1] - pz[i0]
                val e2x = px[i2] - px[i0]; val e2y = py[i2] - py[i0]; val e2z = pz[i2] - pz[i0]
                val cnx = e1y * e2z - e1z * e2y
                val cny = e1z * e2x - e1x * e2z
                val cnz = e1x * e2y - e1y * e2x
                nx[i0] += cnx; ny[i0] += cny; nz[i0] += cnz
                nx[i1] += cnx; ny[i1] += cny; nz[i1] += cnz
                nx[i2] += cnx; ny[i2] += cny; nz[i2] += cnz
            }
            for (k in 0 until count) {
                val len = sqrt(nx[k] * nx[k] + ny[k] * ny[k] + nz[k] * nz[k]).coerceAtLeast(1e-5f)
                nx[k] /= len; ny[k] /= len; nz[k] /= len
            }

            val tx = FloatArray(count)
            val ty = FloatArray(count)
            val tz = FloatArray(count)
            val foldAo = FloatArray(count)
            for (j in 0 until n) {
                for (i in 0 until n) {
                    val idx = j * n + i
                    val iL = j * n + max(0, i - 1)
                    val iR = j * n + min(n - 1, i + 1)
                    var dtx = px[iR] - px[iL]
                    var dty = py[iR] - py[iL]
                    var dtz = pz[iR] - pz[iL]
                    // Gram-Schmidt orthogonalize T against N
                    val dotTN = dtx * nx[idx] + dty * ny[idx] + dtz * nz[idx]
                    dtx -= nx[idx] * dotTN; dty -= ny[idx] * dotTN; dtz -= nz[idx] * dotTN
                    val tLen = sqrt(dtx * dtx + dty * dty + dtz * dtz).coerceAtLeast(1e-5f)
                    tx[idx] = dtx / tLen; ty[idx] = dty / tLen; tz[idx] = dtz / tLen

                    // Fold cavity AO: deeper valleys have smaller radius than neighboring ridges
                    val rSelf = sqrt(px[idx] * px[idx] + pz[idx] * pz[idx])
                    val iU = max(0, j - 1) * n + i
                    val iD = min(n - 1, j + 1) * n + i
                    val rAvg = (
                        sqrt(px[iL] * px[iL] + pz[iL] * pz[iL]) +
                            sqrt(px[iR] * px[iR] + pz[iR] * pz[iR]) +
                            sqrt(px[iU] * px[iU] + pz[iU] * pz[iU]) +
                            sqrt(px[iD] * px[iD] + pz[iD] * pz[iD])
                        ) * 0.25f
                    val valley = max(0f, rAvg - rSelf)
                    val underShadow = smoothstep(-0.90f, 0.15f, py[idx])
                    foldAo[idx] = (1f - valley * 14f).coerceIn(0.42f, 1f) * (0.64f + 0.36f * underShadow)
                }
            }

            return DrapedClothMesh(
                gridN = n,
                posX = px, posY = py, posZ = pz,
                normX = nx, normY = ny, normZ = nz,
                tanX = tx, tanY = ty, tanZ = tz,
                uCoord = uArr, vCoord = vArr,
                foldAo = foldAo,
                indices = indices
            )
        }

        private fun solveDist(
            px: FloatArray, py: FloatArray, pz: FloatArray,
            pinned: BooleanArray, a: Int, b: Int, rest: Float, stiffness: Float
        ) {
            val dx = px[b] - px[a]
            val dy = py[b] - py[a]
            val dz = pz[b] - pz[a]
            val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
            val diff = (dist - rest) / dist * stiffness
            val pa = pinned[a]
            val pb = pinned[b]
            if (pa && pb) return
            if (pa) {
                px[b] -= dx * diff; py[b] -= dy * diff; pz[b] -= dz * diff
            } else if (pb) {
                px[a] += dx * diff; py[a] += dy * diff; pz[a] += dz * diff
            } else {
                val h = diff * 0.5f
                px[a] += dx * h; py[a] += dy * h; pz[a] += dz * h
                px[b] -= dx * h; py[b] -= dy * h; pz[b] -= dz * h
            }
        }

        private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val d = edge1 - edge0
            if (abs(d) < 1e-6f) return if (x >= edge1) 1f else 0f
            val t = ((x - edge0) / d).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

/**
 * 100% Offline Studio Material Thumbnail & PBR Channel Swatch Renderer.
 *
 * - Strictly lazy (zero work during 3D viewport startup); runs off main thread on
 *   `Dispatchers.Default.limitedParallelism(2)`.
 * - Shares the EXACT C++-baked `BakedPbrTextureSet` (`Albedo`, `Normal`, `Roughness/AO/Height`)
 *   from [StudioPbrTextureBaker] with the OpenGL ES 3.0 viewport for 1:1 visual parity.
 * - Renders true 3D Verlet-draped cloth swatches (`28×28` grid, 1,458 tris, 4 hanging pointed
 *   corners below sphere equator + deep gravity pleats + `2×2` AA Z-buffer) for all 14
 *   Textiles & Leather materials, and crisp `2×2` AA 3D Lit Spheres for all other 50 materials.
 */
object MaterialThumbnailRenderer {

    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB strict RAM cap
    private const val DISK_CACHE_DIR = "material_vault_thumbs_v2"

    @OptIn(ExperimentalCoroutinesApi::class)
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2)

    private val clothMesh: DrapedClothMesh by lazy { DrapedClothMesh.buildDeterministic() }
    private val previewSphereMeshData: MeshData by lazy { FilamentOffscreenRenderer.buildPreviewSphereMesh() }
    private val drapedClothMeshData: MeshData by lazy {
        val m = clothMesh
        val vc = m.vertexCount
        val verts = FloatArray(vc * 3)
        val norms = FloatArray(vc * 3)
        val uvs = FloatArray(vc * 2)
        for (i in 0 until vc) {
            verts[i * 3] = m.posX[i]
            verts[i * 3 + 1] = m.posY[i]
            verts[i * 3 + 2] = m.posZ[i]
            norms[i * 3] = m.normX[i]
            norms[i * 3 + 1] = m.normY[i]
            norms[i * 3 + 2] = m.normZ[i]
            uvs[i * 2] = m.uCoord[i]
            uvs[i * 2 + 1] = m.vCoord[i]
        }
        MeshData(vertices = verts, normals = norms, uvs = uvs, indices = m.indices)
    }

    internal fun getDrapedClothMeshForInspection(): DrapedClothMesh = clothMesh

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.byteCount / 1024)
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
    ): String = "v2_${materialId}_${style.name}_${channel.name}_${sizePx}_$paramsHash"

    suspend fun getOrRenderThumbnail(
        material: StudioVaultMaterial,
        paramsOverride: VaultPbrParams = material.pbrParams,
        channel: PbrChannelPreview = PbrChannelPreview.SWATCH_3D,
        sizePx: Int = 160,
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
        sizePx: Int = 160,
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

        // Bake 1:1 PBR maps via C++ NDK pbr_baker.cpp (256x256 for crisp AA thumbnails, cached in LRU)
        val bakeSize = if (clampedSize <= 96) 128 else 256
        val baked = StudioPbrTextureBaker.bakeForVaultMaterial(
            material = material,
            paramsOverride = paramsOverride,
            size = bakeSize,
            context = context
        )

        val bitmap = when (channel) {
            PbrChannelPreview.SWATCH_3D -> {
                val isCloth = material.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH
                val filamentBmp = if (FilamentEngineController.hasFilamentNative) {
                    FilamentOffscreenRenderer.tryRenderMaterialPreview(
                        context = context,
                        mesh = if (isCloth) drapedClothMeshData else previewSphereMeshData,
                        params = paramsOverride,
                        isCloth = isCloth,
                        sizePx = clampedSize
                    )
                } else null
                filamentBmp ?: if (isCloth) {
                    renderDrapedClothMeshBitmap(baked, paramsOverride, clampedSize)
                } else {
                    renderLitSphereBitmap(baked, paramsOverride, clampedSize)
                }
            }
            PbrChannelPreview.FLAT_TILE -> renderFlatShadedTileBitmap(baked, paramsOverride, clampedSize)
            PbrChannelPreview.ALBEDO -> renderChannelTileBitmap(baked, clampedSize, PbrChannelPreview.ALBEDO)
            PbrChannelPreview.NORMAL -> renderChannelTileBitmap(baked, clampedSize, PbrChannelPreview.NORMAL)
            PbrChannelPreview.ROUGHNESS -> renderChannelTileBitmap(baked, clampedSize, PbrChannelPreview.ROUGHNESS)
            PbrChannelPreview.HEIGHT -> renderChannelTileBitmap(baked, clampedSize, PbrChannelPreview.HEIGHT)
            PbrChannelPreview.AO -> renderChannelTileBitmap(baked, clampedSize, PbrChannelPreview.AO)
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
    // 1. TRUE 3D DRAPED CLOTH MESH RASTERIZER (28x28 Verlet + 2x2 AA Z-Buffer)
    // =========================================================================

    private fun packPbrParams10(params: VaultPbrParams): FloatArray = floatArrayOf(
        params.metallic,
        params.bumpScale,
        params.triplanarScale,
        params.roughness,
        params.clearcoat,
        params.clearcoatRoughness,
        params.sssStrength,
        ((params.sssColor ushr 16) and 0xFF) / 255f,
        ((params.sssColor ushr 8) and 0xFF) / 255f,
        (params.sssColor and 0xFF) / 255f
    )

    private fun renderDrapedClothMeshBitmap(
        baked: BakedPbrTextureSet,
        params: VaultPbrParams,
        outSize: Int
    ): Bitmap {
        val mesh = clothMesh
        if (NativeTurboBatchBridge.isNativeLoaded) {
            val nativePixels = IntArray(outSize * outSize)
            if (NativeTurboBatchBridge.tryRasterizeMaterialThumbnailNative(
                    mode = NativeTurboBatchBridge.THUMB_MODE_DRAPED_CLOTH,
                    outSize = outSize,
                    texSize = baked.size,
                    albedo = baked.albedoPixels,
                    normal = baked.normalPixels,
                    rah = baked.roughAoHeightPixels,
                    pbrParams10 = packPbrParams10(params),
                    posX = mesh.posX, posY = mesh.posY, posZ = mesh.posZ,
                    normX = mesh.normX, normY = mesh.normY, normZ = mesh.normZ,
                    tanX = mesh.tanX, tanY = mesh.tanY, tanZ = mesh.tanZ,
                    u = mesh.uCoord, v = mesh.vCoord, foldAo = mesh.foldAo,
                    indices = mesh.indices,
                    outArgb = nativePixels
                )
            ) {
                return Bitmap.createBitmap(nativePixels, outSize, outSize, Bitmap.Config.ARGB_8888)
            }
        }
        // 2x2 supersampling buffer for silky-smooth anti-aliased hanging folds & silhouette edges
        val ss = if (outSize <= 180) 2 else 1
        val w = outSize * ss
        val h = outSize * ss
        val total = w * h
        val colR = FloatArray(total)
        val colG = FloatArray(total)
        val colB = FloatArray(total)
        val zBuf = FloatArray(total) { Float.POSITIVE_INFINITY }

        // Clean dark studio backdrop + subtle floor shadow
        val invW = 2f / (w - 1).coerceAtLeast(1)
        val invH = 2f / (h - 1).coerceAtLeast(1)
        for (py in 0 until h) {
            val ndcY = 1f - py * invH
            val row = py * w
            for (px in 0 until w) {
                val ndcX = px * invW - 1f
                val dSq = ndcX * ndcX + ndcY * ndcY
                val bgGrad = (1f - dSq * 0.22f).coerceIn(0.68f, 1.06f)
                val shDist = (ndcX * 0.90f) * (ndcX * 0.90f) + ((ndcY + 0.80f) * 3.0f) * ((ndcY + 0.80f) * 3.0f)
                val floorShadow = if (ndcY < -0.58f) (1f - smoothstep(0.75f, 0.08f, shDist) * 0.50f) else 1f
                val idx = row + px
                colR[idx] = 0.098f * bgGrad * floorShadow
                colG[idx] = 0.104f * bgGrad * floorShadow
                colB[idx] = 0.118f * bgGrad * floorShadow
            }
        }

        // Perspective studio camera slightly elevated looking down at draped cloth
        val eyeX = 0f; val eyeY = 0.36f; val eyeZ = 3.10f
        val targetY = -0.08f
        var fx = -eyeX; var fy = targetY - eyeY; var fz = -eyeZ
        val fLen = sqrt(fx * fx + fy * fy + fz * fz)
        fx /= fLen; fy /= fLen; fz /= fLen
        // Right = cross(forward, worldUp(0,1,0)) = (-fz, 0, fx)
        var rx = -fz; var ry = 0f; var rz = fx
        val rLen = sqrt(rx * rx + rz * rz)
        rx /= rLen; rz /= rLen
        // Up = cross(right, forward)
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx
        val focal = 2.55f // ~42 deg vertical FOV framing sphere cap + hanging pointed corners cleanly

        // Project all 784 mesh vertices once
        val vCount = mesh.vertexCount
        val scrX = FloatArray(vCount)
        val scrY = FloatArray(vCount)
        val camZ = FloatArray(vCount)
        for (i in 0 until vCount) {
            val dx = mesh.posX[i] - eyeX
            val dy = mesh.posY[i] - eyeY
            val dz = mesh.posZ[i] - eyeZ
            val cx = dx * rx + dy * ry + dz * rz
            val cy = dx * ux + dy * uy + dz * uz
            val cz = dx * fx + dy * fy + dz * fz
            camZ[i] = cz.coerceAtLeast(0.1f)
            val invZ = focal / camZ[i]
            scrX[i] = (cx * invZ * 0.5f + 0.5f) * (w - 1)
            scrY[i] = (0.5f - cy * invZ * 0.5f) * (h - 1)
        }

        // Studio 3-point lighting
        val keyLx = -0.46f; val keyLy = 0.68f; val keyLz = 0.56f
        val fillLx = 0.68f; val fillLy = 0.16f; val fillLz = 0.71f
        val rimLx = 0.54f; val rimLy = 0.44f; val rimLz = -0.71f

        val albedoTmp = FloatArray(3)
        val normTmp = FloatArray(3)
        val rahTmp = FloatArray(3)
        val litTmp = FloatArray(3)
        val uvRepeat = (params.triplanarScale * 0.42f).coerceIn(1.2f, 3.2f)
        val bumpStrength = (params.bumpScale * 0.85f).coerceIn(0.15f, 1.15f)
        val sheenBoost = (0.20f + params.foldAnisotropy * 0.34f).coerceIn(0.18f, 0.62f)

        val indices = mesh.indices
        val triCount = mesh.triangleCount
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]
            val i1 = indices[t * 3 + 1]
            val i2 = indices[t * 3 + 2]

            val x0 = scrX[i0]; val y0 = scrY[i0]
            val x1 = scrX[i1]; val y1 = scrY[i1]
            val x2 = scrX[i2]; val y2 = scrY[i2]

            val area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)
            if (abs(area) < 1e-4f) continue
            val invArea = 1f / area
            val flipNormal = area > 0f // double-sided cloth rendering (inside fold shadows visible)

            val minX = max(0, floor(min(x0, min(x1, x2))).toInt())
            val maxX = min(w - 1, floor(max(x0, max(x1, x2))).toInt() + 1)
            val minY = max(0, floor(min(y0, min(y1, y2))).toInt())
            val maxY = min(h - 1, floor(max(y0, max(y1, y2))).toInt() + 1)

            val z0 = camZ[i0]; val z1 = camZ[i1]; val z2 = camZ[i2]
            val u0 = mesh.uCoord[i0]; val u1 = mesh.uCoord[i1]; val u2 = mesh.uCoord[i2]
            val v0 = mesh.vCoord[i0]; val v1 = mesh.vCoord[i1]; val v2 = mesh.vCoord[i2]

            for (py in minY..maxY) {
                val fyP = py + 0.5f
                val rowOff = py * w
                for (px in minX..maxX) {
                    val fxP = px + 0.5f
                    val w0 = ((x1 - fxP) * (y2 - fyP) - (y1 - fyP) * (x2 - fxP)) * invArea
                    val w1 = ((x2 - fxP) * (y0 - fyP) - (y2 - fyP) * (x0 - fxP)) * invArea
                    val w2 = 1f - w0 - w1
                    if (w0 < -1e-4f || w1 < -1e-4f || w2 < -1e-4f) continue

                    val depth = w0 * z0 + w1 * z1 + w2 * z2
                    val pixIdx = rowOff + px
                    if (depth >= zBuf[pixIdx]) continue
                    zBuf[pixIdx] = depth

                    // Interpolate surface normal, U-tangent, UV, and fold cavity AO
                    var nx = w0 * mesh.normX[i0] + w1 * mesh.normX[i1] + w2 * mesh.normX[i2]
                    var ny = w0 * mesh.normY[i0] + w1 * mesh.normY[i1] + w2 * mesh.normY[i2]
                    var nz = w0 * mesh.normZ[i0] + w1 * mesh.normZ[i1] + w2 * mesh.normZ[i2]
                    if (flipNormal) {
                        nx = -nx; ny = -ny; nz = -nz
                    }
                    val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    nx /= nLen; ny /= nLen; nz /= nLen

                    var tx = w0 * mesh.tanX[i0] + w1 * mesh.tanX[i1] + w2 * mesh.tanX[i2]
                    var ty = w0 * mesh.tanY[i0] + w1 * mesh.tanY[i1] + w2 * mesh.tanY[i2]
                    var tz = w0 * mesh.tanZ[i0] + w1 * mesh.tanZ[i1] + w2 * mesh.tanZ[i2]
                    val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                    tx /= tLen; ty /= tLen; tz /= tLen

                    // Bitangent = cross(N, T)
                    val bx = ny * tz - nz * ty
                    val by = nz * tx - nx * tz
                    val bz = nx * ty - ny * tx

                    val u = (w0 * u0 + w1 * u1 + w2 * u2) * uvRepeat
                    val v = (w0 * v0 + w1 * v1 + w2 * v2) * uvRepeat
                    val foldAoVal = (w0 * mesh.foldAo[i0] + w1 * mesh.foldAo[i1] + w2 * mesh.foldAo[i2]) *
                        (if (flipNormal) 0.58f else 1.0f)

                    baked.sampleAlbedo(u, v, albedoTmp)
                    baked.sampleNormal(u, v, normTmp)
                    baked.sampleRoughAoHeight(u, v, rahTmp)

                    val tnX = normTmp[0] * bumpStrength
                    val tnY = normTmp[1] * bumpStrength
                    val tnZ = normTmp[2]
                    var pnx = tx * tnX + bx * tnY + nx * tnZ
                    var pny = ty * tnX + by * tnY + ny * tnZ
                    var pnz = tz * tnX + bz * tnY + nz * tnZ
                    val pnLen = sqrt(pnx * pnx + pny * pny + pnz * pnz).coerceAtLeast(1e-5f)
                    pnx /= pnLen; pny /= pnLen; pnz /= pnLen

                    // View vector from surface toward camera (approx +Z with slight +Y)
                    val vx = 0f; val vy = 0.14f; val vz = 0.99f
                    shadeBakedStudioPixel(
                        albedoR = albedoTmp[0], albedoG = albedoTmp[1], albedoB = albedoTmp[2],
                        rough = rahTmp[0], bakedAo = rahTmp[1],
                        params = params,
                        nx = pnx, ny = pny, nz = pnz,
                        vx = vx, vy = vy, vz = vz,
                        keyLx = keyLx, keyLy = keyLy, keyLz = keyLz,
                        fillLx = fillLx, fillLy = fillLy, fillLz = fillLz,
                        rimLx = rimLx, rimLy = rimLy, rimLz = rimLz,
                        macroAo = foldAoVal,
                        sheenBoost = sheenBoost,
                        outRgb = litTmp
                    )
                    colR[pixIdx] = litTmp[0]
                    colG[pixIdx] = litTmp[1]
                    colB[pixIdx] = litTmp[2]
                }
            }
        }

        // Downsample 2x2 SSAA to crisp outSize x outSize ARGB Bitmap
        val outPixels = IntArray(outSize * outSize)
        if (ss == 2) {
            for (oy in 0 until outSize) {
                val y0 = (oy shl 1) * w
                val y1 = ((oy shl 1) + 1) * w
                val outRow = oy * outSize
                for (ox in 0 until outSize) {
                    val x0 = ox shl 1
                    val x1 = x0 + 1
                    val r = (colR[y0 + x0] + colR[y0 + x1] + colR[y1 + x0] + colR[y1 + x1]) * 0.25f
                    val g = (colG[y0 + x0] + colG[y0 + x1] + colG[y1 + x0] + colG[y1 + x1]) * 0.25f
                    val b = (colB[y0 + x0] + colB[y0 + x1] + colB[y1 + x0] + colB[y1 + x1]) * 0.25f
                    outPixels[outRow + ox] = packRgb(r, g, b)
                }
            }
        } else {
            for (i in 0 until total) {
                outPixels[i] = packRgb(colR[i], colG[i], colB[i])
            }
        }
        return Bitmap.createBitmap(outPixels, outSize, outSize, Bitmap.Config.ARGB_8888)
    }

    // =========================================================================
    // 2. 3D LIT SPHERE RENDERER (2x2 AA Analytical Sphere Sampling C++-Baked Maps)
    // =========================================================================

    private fun renderLitSphereBitmap(
        baked: BakedPbrTextureSet,
        params: VaultPbrParams,
        size: Int
    ): Bitmap {
        if (com.example.engine.model.NativeTurboV2Bridge.isNativeLoaded) {
            val directBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            if (com.example.engine.model.NativeTurboV2Bridge.tryRasterizeSwatchToBitmapNative(
                    bitmap = directBmp,
                    texSize = baked.size,
                    albedo = baked.albedoPixels,
                    normal = baked.normalPixels,
                    rah = baked.roughAoHeightPixels,
                    roughnessBase = params.roughness,
                    metallicBase = params.metallic
                )
            ) {
                return directBmp
            }
            directBmp.recycle()
        }
        val pixels = IntArray(size * size)
        if (NativeTurboBatchBridge.isNativeLoaded &&
            NativeTurboBatchBridge.tryRasterizeMaterialThumbnailNative(
                mode = NativeTurboBatchBridge.THUMB_MODE_LIT_SPHERE,
                outSize = size,
                texSize = baked.size,
                albedo = baked.albedoPixels,
                normal = baked.normalPixels,
                rah = baked.roughAoHeightPixels,
                pbrParams10 = packPbrParams10(params),
                outArgb = pixels
            )
        ) {
            return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }
        val radius = 0.84f
        val invSize = 2.0f / (size - 1).coerceAtLeast(1)
        val halfStep = invSize * 0.25f

        val keyLx = -0.48f; val keyLy = 0.68f; val keyLz = 0.55f
        val fillLx = 0.70f; val fillLy = 0.15f; val fillLz = 0.69f
        val rimLx = 0.56f; val rimLy = 0.42f; val rimLz = -0.71f

        val albedoTmp = FloatArray(3)
        val normTmp = FloatArray(3)
        val rahTmp = FloatArray(3)
        val litTmp = FloatArray(3)
        val uvTile = (params.triplanarScale * 0.42f).coerceIn(0.85f, 2.2f)
        val bumpStrength = (params.bumpScale * 0.95f).coerceIn(0.10f, 1.35f)

        for (py in 0 until size) {
            val cy = 1.0f - py * invSize
            val rowOff = py * size
            for (px in 0 until size) {
                val cx = px * invSize - 1.0f
                val distSqCenter = cx * cx + cy * cy

                // Clean studio dark backdrop (#1A1B1E) with radial studio vignette & contact shadow
                val bgGrad = (1.0f - distSqCenter * 0.24f).coerceIn(0.68f, 1.08f)
                val shadowDist = (cx * 0.85f) * (cx * 0.85f) + ((cy + 0.78f) * 2.6f) * ((cy + 0.78f) * 2.6f)
                val floorShadow = if (cy < -0.58f) (1.0f - smoothstep(0.65f, 0.08f, shadowDist) * 0.48f) else 1.0f
                val bgR = 0.105f * bgGrad * floorShadow
                val bgG = 0.110f * bgGrad * floorShadow
                val bgB = 0.125f * bgGrad * floorShadow

                if (distSqCenter > (radius + 0.045f) * (radius + 0.045f)) {
                    pixels[rowOff + px] = packRgb(bgR, bgG, bgB)
                    continue
                }

                // 2x2 subpixel AA on sphere silhouette & high-frequency ground/stone detail
                var accR = 0f; var accG = 0f; var accB = 0f
                for (syi in 0..1) {
                    val ny = cy + (if (syi == 0) halfStep else -halfStep)
                    for (sxi in 0..1) {
                        val nx = cx + (if (sxi == 0) -halfStep else halfStep)
                        val dSq = nx * nx + ny * ny
                        if (dSq >= radius * radius) {
                            accR += bgR; accG += bgG; accB += bgB
                            continue
                        }
                        val sx = (nx / radius).coerceIn(-0.999f, 0.999f)
                        val sy = (ny / radius).coerceIn(-0.999f, 0.999f)
                        val sz = sqrt(max(0.0001f, 1.0f - sx * sx - sy * sy))

                        // Seamless spherical UV projection with balanced aspect ratio
                        val u = (atan2(sx, sz) / PI.toFloat() * 0.90f + 0.5f) * uvTile
                        val v = (sy * 0.65f + 0.5f) * uvTile

                        baked.sampleAlbedo(u, v, albedoTmp)
                        baked.sampleNormal(u, v, normTmp)
                        baked.sampleRoughAoHeight(u, v, rahTmp)

                        val tLen = max(0.001f, sqrt(sx * sx + sz * sz))
                        val tx = sz / tLen; val ty = 0f; val tz = -sx / tLen
                        val bx = -sy * tx; val by = tLen; val bz = -sy * tz

                        val tnX = normTmp[0] * bumpStrength
                        val tnY = normTmp[1] * bumpStrength
                        val tnZ = normTmp[2]
                        var nmx = tx * tnX + bx * tnY + sx * tnZ
                        var nmy = ty * tnX + by * tnY + sy * tnZ
                        var nmz = tz * tnX + bz * tnY + sz * tnZ
                        val nLen = max(0.0001f, sqrt(nmx * nmx + nmy * nmy + nmz * nmz))
                        nmx /= nLen; nmy /= nLen; nmz /= nLen

                        shadeBakedStudioPixel(
                            albedoR = albedoTmp[0], albedoG = albedoTmp[1], albedoB = albedoTmp[2],
                            rough = rahTmp[0], bakedAo = rahTmp[1],
                            params = params,
                            nx = nmx, ny = nmy, nz = nmz,
                            vx = 0f, vy = 0f, vz = 1f,
                            keyLx = keyLx, keyLy = keyLy, keyLz = keyLz,
                            fillLx = fillLx, fillLy = fillLy, fillLz = fillLz,
                            rimLx = rimLx, rimLy = rimLy, rimLz = rimLz,
                            macroAo = 0.78f + 0.22f * sz,
                            sheenBoost = 0.0f,
                            outRgb = litTmp
                        )
                        accR += litTmp[0]; accG += litTmp[1]; accB += litTmp[2]
                    }
                }
                pixels[rowOff + px] = packRgb(accR * 0.25f, accG * 0.25f, accB * 0.25f)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    // =========================================================================
    // 3. FLAT SHADED TILE & 5-CHANNEL PBR INSPECTOR MINI-MAPS (1:1 C++-Baked)
    // =========================================================================

    private fun renderFlatShadedTileBitmap(
        baked: BakedPbrTextureSet,
        params: VaultPbrParams,
        size: Int
    ): Bitmap {
        val pixels = IntArray(size * size)
        val invSize = 1.0f / size.coerceAtLeast(1)
        val albedoTmp = FloatArray(3)
        val normTmp = FloatArray(3)
        val rahTmp = FloatArray(3)
        val litTmp = FloatArray(3)
        val bumpStrength = (params.bumpScale * 0.90f).coerceIn(0.10f, 1.35f)
        for (py in 0 until size) {
            val v = py * invSize
            val rowOff = py * size
            for (px in 0 until size) {
                val u = px * invSize
                baked.sampleAlbedo(u, v, albedoTmp)
                baked.sampleNormal(u, v, normTmp)
                baked.sampleRoughAoHeight(u, v, rahTmp)
                var nx = normTmp[0] * bumpStrength
                var ny = normTmp[1] * bumpStrength
                var nz = normTmp[2]
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= len; ny /= len; nz /= len
                shadeBakedStudioPixel(
                    albedoR = albedoTmp[0], albedoG = albedoTmp[1], albedoB = albedoTmp[2],
                    rough = rahTmp[0], bakedAo = rahTmp[1],
                    params = params,
                    nx = nx, ny = ny, nz = nz,
                    vx = 0f, vy = 0f, vz = 1f,
                    keyLx = -0.45f, keyLy = 0.55f, keyLz = 0.70f,
                    fillLx = 0.62f, fillLy = -0.20f, fillLz = 0.75f,
                    rimLx = 0.30f, rimLy = 0.45f, rimLz = -0.84f,
                    macroAo = 1.0f,
                    sheenBoost = 0.0f,
                    outRgb = litTmp
                )
                pixels[rowOff + px] = packRgb(litTmp[0], litTmp[1], litTmp[2])
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun renderChannelTileBitmap(
        baked: BakedPbrTextureSet,
        size: Int,
        channel: PbrChannelPreview
    ): Bitmap {
        val pixels = IntArray(size * size)
        val invSize = 1.0f / size.coerceAtLeast(1)
        val tmp = FloatArray(3)
        for (py in 0 until size) {
            val v = py * invSize
            val rowOff = py * size
            for (px in 0 until size) {
                val u = px * invSize
                when (channel) {
                    PbrChannelPreview.ALBEDO -> {
                        baked.sampleAlbedo(u, v, tmp)
                        pixels[rowOff + px] = packRgb(tmp[0], tmp[1], tmp[2])
                    }
                    PbrChannelPreview.NORMAL -> {
                        baked.sampleNormal(u, v, tmp)
                        pixels[rowOff + px] = packRgb(
                            tmp[0] * 0.5f + 0.5f,
                            tmp[1] * 0.5f + 0.5f,
                            tmp[2] * 0.5f + 0.5f
                        )
                    }
                    PbrChannelPreview.ROUGHNESS -> {
                        baked.sampleRoughAoHeight(u, v, tmp)
                        val r = tmp[0]
                        pixels[rowOff + px] = packRgb(r, r, r)
                    }
                    PbrChannelPreview.AO -> {
                        baked.sampleRoughAoHeight(u, v, tmp)
                        val ao = tmp[1]
                        pixels[rowOff + px] = packRgb(ao, ao, ao)
                    }
                    PbrChannelPreview.HEIGHT -> {
                        baked.sampleRoughAoHeight(u, v, tmp)
                        val h = tmp[2]
                        pixels[rowOff + px] = packRgb(h, h, h)
                    }
                    else -> {
                        baked.sampleAlbedo(u, v, tmp)
                        pixels[rowOff + px] = packRgb(tmp[0], tmp[1], tmp[2])
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    // =========================================================================
    // 4. STUDIO PBR LIGHTING MODEL (GGX + Softbox IBL + Clearcoat + Cloth Sheen)
    // =========================================================================

    private fun shadeBakedStudioPixel(
        albedoR: Float, albedoG: Float, albedoB: Float,
        rough: Float, bakedAo: Float,
        params: VaultPbrParams,
        nx: Float, ny: Float, nz: Float,
        vx: Float, vy: Float, vz: Float,
        keyLx: Float, keyLy: Float, keyLz: Float,
        fillLx: Float, fillLy: Float, fillLz: Float,
        rimLx: Float, rimLy: Float, rimLz: Float,
        macroAo: Float,
        sheenBoost: Float,
        outRgb: FloatArray
    ) {
        val effRough = rough.coerceIn(0.06f, 0.98f)
        val metal = params.metallic.coerceIn(0f, 1f)
        val ao = (macroAo * mix(1.0f, bakedAo, 0.85f)).coerceIn(0.18f, 1.0f)

        // Decode sRGB albedo to linear
        val linR = albedoR * albedoR
        val linG = albedoG * albedoG
        val linB = albedoB * albedoB

        val f0R = mix(0.04f, linR, metal)
        val f0G = mix(0.04f, linG, metal)
        val f0B = mix(0.04f, linB, metal)
        val diffScale = 1.0f - metal

        val ndotv = max(nx * vx + ny * vy + nz * vz, 0.02f)
        val ndotlKey = max(nx * keyLx + ny * keyLy + nz * keyLz, 0f)
        val ndotlFill = max(nx * fillLx + ny * fillLy + nz * fillLz, 0f)
        val rimWrap = max(0f, 1.0f - ndotv).pow(2.4f) * max(0.28f, nx * rimLx + ny * rimLy + nz * rimLz + 0.45f)

        // Key light Blinn-GGX half-vector specular
        var hx = keyLx + vx; var hy = keyLy + vy; var hz = keyLz + vz
        val hLen = max(0.0001f, sqrt(hx * hx + hy * hy + hz * hz))
        hx /= hLen; hy /= hLen; hz /= hLen
        val ndoth = max(nx * hx + ny * hy + nz * hz, 0f)
        val a = effRough * effRough
        val a2 = a * a
        val denom = (ndoth * ndoth * (a2 - 1f) + 1f)
        val ggx = a2 / max(PI.toFloat() * denom * denom, 0.002f)
        val fresnel = (1f - ndotv).pow(5f)
        val specScale = (ggx * ndotlKey * 0.44f).coerceIn(0f, 3.2f)

        // Studio hemisphere + overhead softbox IBL reflection
        val hemi = ny * 0.5f + 0.5f
        val skyAmb = mix(0.11f, 0.34f, hemi)
        val refY = 2f * ndotv * ny - vy
        val refX = 2f * ndotv * nx - vx
        val refZ = 2f * ndotv * nz - vz
        val softbox = smoothstep(0.60f, 0.94f, max(0f, refX * -0.45f + refY * 0.72f + refZ * 0.52f)) * (1f - effRough * 0.78f)
        val envRefl = (mix(0.07f, 0.34f, (refY * 0.5f + 0.5f).coerceIn(0f, 1f)) + softbox * 1.15f) * (1f - effRough * 0.65f)

        // Diffuse + Specular + Studio IBL
        var outR = linR * diffScale * (ndotlKey * 1.14f + ndotlFill * 0.34f + skyAmb) * ao +
            (f0R + (1f - f0R) * fresnel) * (specScale * 1.04f + envRefl * ao)
        var outG = linG * diffScale * (ndotlKey * 1.10f + ndotlFill * 0.36f + skyAmb * 1.02f) * ao +
            (f0G + (1f - f0G) * fresnel) * (specScale * 1.00f + envRefl * ao)
        var outB = linB * diffScale * (ndotlKey * 1.02f + ndotlFill * 0.42f + skyAmb * 1.08f) * ao +
            (f0B + (1f - f0B) * fresnel) * (specScale * 0.95f + envRefl * ao)

        // Clearcoat gloss lobe (leather / marble / glazed ceramic / wet mud / silk)
        if (params.clearcoat > 0.02f) {
            val coatPow = mix(96f, 16f, params.clearcoatRoughness.coerceIn(0.04f, 0.6f))
            val coatSpec = ndoth.pow(coatPow) * params.clearcoat * 0.78f + softbox * params.clearcoat * 0.34f
            outR += coatSpec; outG += coatSpec; outB += coatSpec
        }

        // Subsurface wrap (skin / snow / velvet / cotton)
        if (params.sssStrength > 0.02f) {
            val sssR = (((params.sssColor ushr 16) and 0xFF) / 255f).let { it * it }
            val sssG = (((params.sssColor ushr 8) and 0xFF) / 255f).let { it * it }
            val sssB = ((params.sssColor and 0xFF) / 255f).let { it * it }
            val wrap = max(0f, (nx * keyLx + ny * keyLy + nz * keyLz + 0.45f) / 1.45f) * (1f - ndotlKey)
            val sssAmt = params.sssStrength * wrap * 0.32f
            outR += sssR * sssAmt; outG += sssG * sssAmt; outB += sssB * sssAmt
        }

        // Grazing cloth sheen & subtle cool studio rim highlight
        val sheen = (sheenBoost * (1f - ndotv).pow(2.0f) * (0.35f + 0.65f * ndotlKey)) * ao
        outR += (linR * 0.65f + 0.14f) * sheen + 0.16f * rimWrap
        outG += (linG * 0.65f + 0.14f) * sheen + 0.19f * rimWrap
        outB += (linB * 0.65f + 0.16f) * sheen + 0.24f * rimWrap

        // Filmic Reinhard tone map + linear-to-sRGB
        val tmR = sqrt((outR / (1f + outR * 0.85f)).coerceIn(0f, 1f))
        val tmG = sqrt((outG / (1f + outG * 0.85f)).coerceIn(0f, 1f))
        val tmB = sqrt((outB / (1f + outB * 0.85f)).coerceIn(0f, 1f))
        outRgb[0] = tmR
        outRgb[1] = tmG
        outRgb[2] = tmB
    }

    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val d = edge1 - edge0
        if (abs(d) < 1e-6f) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / d).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun packRgb(r: Float, g: Float, b: Float): Int {
        val ir = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ig = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ib = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
    }
}
