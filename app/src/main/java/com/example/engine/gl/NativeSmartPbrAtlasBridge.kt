package com.example.engine.gl

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Phase 14B — 2K Smart PBR Atlas Baker Pro bridge (`dpy.bake_pbr_atlas`).
 *
 * Mirrors `app/src/main/cpp/smart_pbr_atlas_baker.cpp` 1:1 with a deterministic pure-Kotlin JVM
 * fallback so unit tests and devices without native acceleration produce identical maps.
 */
object NativeSmartPbrAtlasBridge {

    const val MIN_RESOLUTION = 64
    const val MAX_RESOLUTION = 2048
    const val MAX_GUTTER_PX = 16

    @Volatile
    var hasNativeAccel: Boolean = false
        private set

    init {
        hasNativeAccel = try {
            System.loadLibrary("draftrig_native")
            true
        } catch (_: Throwable) {
            false
        }
    }

    enum class SmartPbrPreset(
        val id: Int,
        val slug: String,
        val defaultBaseColorRgb: Int,
        val defaultSecondaryColorRgb: Int
    ) {
        SKIN_PRO(0, "skin_pro", 0xEAB89B, 0xE86A58),
        DENIM_STITCH(1, "denim_stitch", 0x2E4A7D, 0x7C96BE),
        HAIR_STRANDS(2, "hair_strands", 0x3B2618, 0x6E4A32),
        LEATHER_WEAR(3, "leather_wear", 0x5B3A29, 0x8C6244),
        WOOD_BARK(4, "wood_bark", 0x5C4033, 0x7A5B47),
        BRICK_MORTAR(5, "brick_mortar", 0x9C4A3A, 0xBDB7AD),
        ROCK_MOSS(6, "rock_moss", 0x6B7280, 0x9CA3AF),
        TERRAIN_BIOME(7, "terrain_biome", 0x64686B, 0x94A3B8),
        BRUSHED_METAL(8, "brushed_metal", 0x94A3B8, 0xE2E8F0);

        companion object {
            fun fromString(raw: String): SmartPbrPreset {
                val key = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
                return when (key) {
                    "skin_pro", "skin", "face", "human_skin" -> SKIN_PRO
                    "denim_stitch", "denim", "fabric", "cloth", "jeans" -> DENIM_STITCH
                    "hair_strands", "hair", "fur", "strands" -> HAIR_STRANDS
                    "leather_wear", "leather", "boots", "belt", "bag" -> LEATHER_WEAR
                    "wood_bark", "wood", "bark", "tree", "timber" -> WOOD_BARK
                    "brick_mortar", "brick", "masonry", "wall", "tile" -> BRICK_MORTAR
                    "rock_moss", "rock", "stone", "cliff", "boulder" -> ROCK_MOSS
                    "terrain_biome", "terrain", "landscape", "biome", "ground" -> TERRAIN_BIOME
                    "brushed_metal", "metal", "steel", "armor", "chrome" -> BRUSHED_METAL
                    else -> SKIN_PRO
                }
            }
        }
    }

    data class SmartPbrAtlasResult(
        val resolution: Int,
        val preset: SmartPbrPreset,
        val albedoArgb: IntArray,
        val normalArgb: IntArray,
        val roughnessArgb: IntArray,
        val metallicArgb: IntArray,
        val heightArgb: IntArray,
        val filledTexels: Int,
        val dilatedTexels: Int,
        val usedNative: Boolean
    )

    @JvmStatic
    private external fun nativeBakeSmartPbrAtlas(
        verticesArr: FloatArray,
        normalsArr: FloatArray,
        uvsArr: FloatArray,
        vertexCount: Int,
        indicesArr: IntArray,
        indexCount: Int,
        hpVerticesArr: FloatArray?,
        hpNormalsArr: FloatArray?,
        hpVertexCount: Int,
        hpIndicesArr: IntArray?,
        hpIndexCount: Int,
        resolution: Int,
        presetId: Int,
        baseColorRgb: Int,
        secondaryColorRgb: Int,
        wearStrength: Float,
        aoStrength: Float,
        detailScale: Float,
        stitchStrength: Float,
        gutterPx: Int,
        outAlbedoArr: IntArray,
        outNormalArr: IntArray,
        outRoughnessArr: IntArray,
        outMetallicArr: IntArray,
        outHeightArr: IntArray
    ): IntArray?

    fun bakeSmartPbrAtlas(
        vertices: FloatArray,
        normals: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        resolution: Int = 1024,
        preset: SmartPbrPreset = SmartPbrPreset.SKIN_PRO,
        baseColorRgb: Int = preset.defaultBaseColorRgb,
        secondaryColorRgb: Int = preset.defaultSecondaryColorRgb,
        wearStrength: Float = 0.35f,
        aoStrength: Float = 0.50f,
        detailScale: Float = 4.0f,
        stitchStrength: Float = 0.40f,
        gutterPx: Int = 8,
        hpVertices: FloatArray? = null,
        hpNormals: FloatArray? = null,
        hpIndices: IntArray? = null
    ): SmartPbrAtlasResult {
        val res = resolution.coerceIn(MIN_RESOLUTION, MAX_RESOLUTION)
        val wear = wearStrength.coerceIn(0f, 1f)
        val ao = aoStrength.coerceIn(0f, 1f)
        val scale = detailScale.coerceIn(0.2f, 20f)
        val stitch = stitchStrength.coerceIn(0f, 1f)
        val gutter = gutterPx.coerceIn(0, MAX_GUTTER_PX)
        val vertexCount = minOf(vertices.size / 3, normals.size / 3, uvs.size / 2)
        val indexCount = (indices.size / 3) * 3
        val hpVertexCount = if (hpVertices != null && hpNormals != null) minOf(hpVertices.size / 3, hpNormals.size / 3) else 0
        val hpIndexCount = if (hpIndices != null && hpVertexCount > 0) (hpIndices.size / 3) * 3 else 0

        val texCount = res * res
        val outAlbedo = IntArray(texCount)
        val outNormal = IntArray(texCount)
        val outRoughness = IntArray(texCount)
        val outMetallic = IntArray(texCount)
        val outHeight = IntArray(texCount)

        if (vertexCount <= 0 || indexCount < 3) {
            val neutral = packArgb(0.5f, 0.5f, 1.0f, 1.0f)
            outNormal.fill(neutral)
            return SmartPbrAtlasResult(res, preset, outAlbedo, outNormal, outRoughness, outMetallic, outHeight, 0, 0, false)
        }

        if (hasNativeAccel) {
            try {
                val stats = nativeBakeSmartPbrAtlas(
                    verticesArr = vertices,
                    normalsArr = normals,
                    uvsArr = uvs,
                    vertexCount = vertexCount,
                    indicesArr = indices,
                    indexCount = indexCount,
                    hpVerticesArr = if (hpVertexCount > 0) hpVertices else null,
                    hpNormalsArr = if (hpVertexCount > 0) hpNormals else null,
                    hpVertexCount = hpVertexCount,
                    hpIndicesArr = if (hpIndexCount >= 3) hpIndices else null,
                    hpIndexCount = hpIndexCount,
                    resolution = res,
                    presetId = preset.id,
                    baseColorRgb = baseColorRgb and 0xFFFFFF,
                    secondaryColorRgb = secondaryColorRgb and 0xFFFFFF,
                    wearStrength = wear,
                    aoStrength = ao,
                    detailScale = scale,
                    stitchStrength = stitch,
                    gutterPx = gutter,
                    outAlbedoArr = outAlbedo,
                    outNormalArr = outNormal,
                    outRoughnessArr = outRoughness,
                    outMetallicArr = outMetallic,
                    outHeightArr = outHeight
                )
                if (stats != null && stats.size >= 2) {
                    return SmartPbrAtlasResult(
                        resolution = res,
                        preset = preset,
                        albedoArgb = outAlbedo,
                        normalArgb = outNormal,
                        roughnessArgb = outRoughness,
                        metallicArgb = outMetallic,
                        heightArgb = outHeight,
                        filledTexels = stats[0],
                        dilatedTexels = stats[1],
                        usedNative = true
                    )
                }
            } catch (_: UnsatisfiedLinkError) {
                hasNativeAccel = false
            }
        }

        val (filled, dilated) = bakeSmartPbrAtlasJvm(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            vertexCount = vertexCount,
            indices = indices,
            indexCount = indexCount,
            hpVertices = if (hpVertexCount > 0) hpVertices else null,
            hpNormals = if (hpVertexCount > 0) hpNormals else null,
            hpVertexCount = hpVertexCount,
            hpIndices = if (hpIndexCount >= 3) hpIndices else null,
            hpIndexCount = hpIndexCount,
            resolution = res,
            presetId = preset.id,
            baseColorRgb = baseColorRgb and 0xFFFFFF,
            secondaryColorRgb = secondaryColorRgb and 0xFFFFFF,
            wearStrength = wear,
            aoStrength = ao,
            detailScale = scale,
            stitchStrength = stitch,
            gutterPx = gutter,
            outAlbedoArgb = outAlbedo,
            outNormalArgb = outNormal,
            outRoughnessArgb = outRoughness,
            outMetallicArgb = outMetallic,
            outHeightArgb = outHeight
        )
        return SmartPbrAtlasResult(
            resolution = res,
            preset = preset,
            albedoArgb = outAlbedo,
            normalArgb = outNormal,
            roughnessArgb = outRoughness,
            metallicArgb = outMetallic,
            heightArgb = outHeight,
            filledTexels = filled,
            dilatedTexels = dilated,
            usedNative = false
        )
    }

    /**
     * Writes an RGBA8 PNG (color type 6, bit depth 8, scanline filter 0) with zero Android
     * `Bitmap` dependency so JVM unit tests and Android runtime produce byte-valid PNG files.
     */
    fun writeArgbPng(file: File, width: Int, height: Int, argb: IntArray) {
        require(width > 0 && height > 0) { "Invalid PNG dimensions: ${width}x$height" }
        require(argb.size >= width * height) { "ARGB buffer too small for ${width}x$height" }
        file.parentFile?.mkdirs()

        val rowBytes = width * 4
        val raw = ByteArray((rowBytes + 1) * height)
        var dst = 0
        var src = 0
        for (y in 0 until height) {
            raw[dst++] = 0 // filter type 0 (None)
            for (x in 0 until width) {
                val px = argb[src++]
                raw[dst++] = ((px ushr 16) and 0xFF).toByte() // R
                raw[dst++] = ((px ushr 8) and 0xFF).toByte()  // G
                raw[dst++] = (px and 0xFF).toByte()           // B
                raw[dst++] = ((px ushr 24) and 0xFF).toByte() // A
            }
        }

        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        val compressed = try {
            deflater.setInput(raw)
            deflater.finish()
            val baos = ByteArrayOutputStream(raw.size / 2 + 64)
            val chunk = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(chunk)
                if (n <= 0) break
                baos.write(chunk, 0, n)
            }
            baos.toByteArray()
        } finally {
            deflater.end()
        }

        FileOutputStream(file).use { fos ->
            val dos = DataOutputStream(fos)
            // PNG signature
            dos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            // IHDR
            val ihdr = ByteArrayOutputStream(13)
            DataOutputStream(ihdr).use { h ->
                h.writeInt(width)
                h.writeInt(height)
                h.writeByte(8) // bit depth
                h.writeByte(6) // color type RGBA
                h.writeByte(0) // compression
                h.writeByte(0) // filter
                h.writeByte(0) // interlace
            }
            writePngChunk(dos, "IHDR", ihdr.toByteArray())
            // IDAT
            writePngChunk(dos, "IDAT", compressed)
            // IEND
            writePngChunk(dos, "IEND", ByteArray(0))
            dos.flush()
        }
    }

    private fun writePngChunk(dos: DataOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        dos.writeInt(data.size)
        dos.write(typeBytes)
        if (data.isNotEmpty()) {
            dos.write(data)
        }
        val crc = CRC32()
        crc.update(typeBytes)
        if (data.isNotEmpty()) {
            crc.update(data)
        }
        dos.writeInt(crc.value.toInt())
    }

    // ---------- 1:1 Pure-Kotlin JVM Fallback Mirroring smart_pbr_atlas_baker.cpp ----------

    private data class V3(val x: Float, val y: Float, val z: Float)

    private operator fun V3.plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    private operator fun V3.minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    private operator fun V3.times(s: Float) = V3(x * s, y * s, z * s)
    private fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    private fun len(a: V3) = sqrt(max(0f, dot(a, a)))
    private fun normalizeSafe(a: V3, fallback: V3 = V3(0f, 1f, 0f)): V3 {
        val l = len(a)
        if (!l.isFinite() || l < 1e-7f) return fallback
        val inv = 1f / l
        return V3(a.x * inv, a.y * inv, a.z * inv)
    }
    private fun clampf(v: Float, lo: Float, hi: Float) = max(lo, min(hi, v))
    private fun lerpf(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun lerpV3(a: V3, b: V3, t: Float) = V3(lerpf(a.x, b.x, t), lerpf(a.y, b.y, t), lerpf(a.z, b.z, t))
    private fun fracf(v: Float) = v - floor(v)
    private fun smoothstepf(e0: Float, e1: Float, x: Float): Float {
        val denom = e1 - e0
        if (abs(denom) < 1e-7f) return if (x >= e1) 1f else 0f
        val t = clampf((x - e0) / denom, 0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun packArgb(r: Float, g: Float, b: Float, a: Float = 1f): Int {
        val ri = (clampf(if (r.isFinite()) r else 0f, 0f, 1f) * 255f + 0.5f).toInt()
        val gi = (clampf(if (g.isFinite()) g else 0f, 0f, 1f) * 255f + 0.5f).toInt()
        val bi = (clampf(if (b.isFinite()) b else 0f, 0f, 1f) * 255f + 0.5f).toInt()
        val ai = (clampf(if (a.isFinite()) a else 1f, 0f, 1f) * 255f + 0.5f).toInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun unpackRgb(rgb: Int) = V3(
        ((rgb ushr 16) and 0xFF) / 255f,
        ((rgb ushr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f
    )

    private fun hash2(x: Int, y: Int): Float {
        var n = x.toUInt() * 374761393u + y.toUInt() * 668265263u
        n = (n xor (n shr 13)) * 1274126177u
        n = n xor (n shr 16)
        return (n and 0x00FFFFFFu).toFloat() / 16777215f
    }

    private fun noise2D(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val a = hash2(ix, iy)
        val b = hash2(ix + 1, iy)
        val c = hash2(ix, iy + 1)
        val d = hash2(ix + 1, iy + 1)
        return lerpf(lerpf(a, b, ux), lerpf(c, d, ux), uy)
    }

    private fun fbm2D(x: Float, y: Float, octaves: Int = 3): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var fx = x
        var fy = y
        for (o in 0 until octaves) {
            sum += noise2D(fx, fy) * amp
            norm += amp
            fx = fx * 2.07f + 13.1f
            fy = fy * 2.03f - 7.7f
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun cell2D(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        var minD = 9f
        for (oy in -1..1) {
            for (ox in -1..1) {
                val px = ox + hash2(ix + ox, iy + oy) * 0.8f + 0.1f
                val py = oy + hash2(ix + ox + 57, iy + oy + 113) * 0.8f + 0.1f
                val dx = px - fx
                val dy = py - fy
                val d = sqrt(dx * dx + dy * dy)
                if (d < minD) minD = d
            }
        }
        return clampf(minD, 0f, 1f)
    }

    private fun triplanarSample(p: V3, n: V3, freq: Float, octaves: Int = 3): Float {
        var wx = abs(n.x).pow(4f)
        var wy = abs(n.y).pow(4f)
        var wz = abs(n.z).pow(4f)
        val wSum = max(wx + wy + wz, 1e-6f)
        wx /= wSum; wy /= wSum; wz /= wSum
        return fbm2D(p.y * freq, p.z * freq, octaves) * wx +
            fbm2D(p.x * freq, p.z * freq, octaves) * wy +
            fbm2D(p.x * freq, p.y * freq, octaves) * wz
    }

    private fun triplanarCell(p: V3, n: V3, freq: Float): Float {
        var wx = abs(n.x).pow(4f)
        var wy = abs(n.y).pow(4f)
        var wz = abs(n.z).pow(4f)
        val wSum = max(wx + wy + wz, 1e-6f)
        wx /= wSum; wy /= wSum; wz /= wSum
        return cell2D(p.y * freq, p.z * freq) * wx +
            cell2D(p.x * freq, p.z * freq) * wy +
            cell2D(p.x * freq, p.y * freq) * wz
    }

    private class BvhNode(
        var minX: Float = 0f, var minY: Float = 0f, var minZ: Float = 0f,
        var maxX: Float = 0f, var maxY: Float = 0f, var maxZ: Float = 0f,
        var leftOrFirst: Int = 0,
        var count: Int = 0
    )

    private class MeshBvh(
        val nodes: List<BvhNode>,
        val triOrder: IntArray,
        val vertices: FloatArray,
        val normals: FloatArray?,
        val indices: IntArray
    ) {
        val isValid: Boolean get() = nodes.isNotEmpty() && triOrder.isNotEmpty()
    }

    private class TriInfo(
        val minX: Float, val minY: Float, val minZ: Float,
        val maxX: Float, val maxY: Float, val maxZ: Float,
        val cx: Float, val cy: Float, val cz: Float,
        val triIdx: Int
    )

    private fun loadV3(arr: FloatArray, idx: Int): V3 {
        val base = idx * 3
        return V3(arr[base], arr[base + 1], arr[base + 2])
    }

    private fun buildMeshBvh(
        vertices: FloatArray,
        normals: FloatArray?,
        vertexCount: Int,
        indices: IntArray,
        indexCount: Int
    ): MeshBvh? {
        val rawTris = indexCount / 3
        if (vertexCount <= 0 || rawTris <= 0) return null
        val infos = ArrayList<TriInfo>(rawTris)
        for (t in 0 until rawTris) {
            val i0 = indices[t * 3]
            val i1 = indices[t * 3 + 1]
            val i2 = indices[t * 3 + 2]
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue
            val v0 = loadV3(vertices, i0)
            val v1 = loadV3(vertices, i1)
            val v2 = loadV3(vertices, i2)
            infos.add(
                TriInfo(
                    minOf(v0.x, v1.x, v2.x), minOf(v0.y, v1.y, v2.y), minOf(v0.z, v1.z, v2.z),
                    maxOf(v0.x, v1.x, v2.x), maxOf(v0.y, v1.y, v2.y), maxOf(v0.z, v1.z, v2.z),
                    (v0.x + v1.x + v2.x) / 3f, (v0.y + v1.y + v2.y) / 3f, (v0.z + v1.z + v2.z) / 3f,
                    t
                )
            )
        }
        if (infos.isEmpty()) return null

        val arr = infos.toTypedArray()
        val nodes = ArrayList<BvhNode>(arr.size * 2)
        nodes.add(BvhNode())
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, 0, arr.size))

        while (stack.isNotEmpty()) {
            val task = stack.removeLast()
            val nodeIdx = task[0]
            val start = task[1]
            val end = task[2]
            var bminX = Float.POSITIVE_INFINITY; var bminY = Float.POSITIVE_INFINITY; var bminZ = Float.POSITIVE_INFINITY
            var bmaxX = Float.NEGATIVE_INFINITY; var bmaxY = Float.NEGATIVE_INFINITY; var bmaxZ = Float.NEGATIVE_INFINITY
            var cminX = Float.POSITIVE_INFINITY; var cminY = Float.POSITIVE_INFINITY; var cminZ = Float.POSITIVE_INFINITY
            var cmaxX = Float.NEGATIVE_INFINITY; var cmaxY = Float.NEGATIVE_INFINITY; var cmaxZ = Float.NEGATIVE_INFINITY
            for (i in start until end) {
                val ti = arr[i]
                if (ti.minX < bminX) bminX = ti.minX; if (ti.minY < bminY) bminY = ti.minY; if (ti.minZ < bminZ) bminZ = ti.minZ
                if (ti.maxX > bmaxX) bmaxX = ti.maxX; if (ti.maxY > bmaxY) bmaxY = ti.maxY; if (ti.maxZ > bmaxZ) bmaxZ = ti.maxZ
                if (ti.cx < cminX) cminX = ti.cx; if (ti.cy < cminY) cminY = ti.cy; if (ti.cz < cminZ) cminZ = ti.cz
                if (ti.cx > cmaxX) cmaxX = ti.cx; if (ti.cy > cmaxY) cmaxY = ti.cy; if (ti.cz > cmaxZ) cmaxZ = ti.cz
            }
            val count = end - start
            val ex = cmaxX - cminX
            val ey = cmaxY - cminY
            val ez = cmaxZ - cminZ
            val maxExt = maxOf(ex, ey, ez)
            if (count <= 4 || maxExt < 1e-6f) {
                nodes[nodeIdx] = BvhNode(bminX, bminY, bminZ, bmaxX, bmaxY, bmaxZ, start, count)
                continue
            }
            val axis = when {
                ey >= ex && ey >= ez -> 1
                ez >= ex && ez >= ey -> 2
                else -> 0
            }
            val midVal = when (axis) {
                1 -> 0.5f * (cminY + cmaxY)
                2 -> 0.5f * (cminZ + cmaxZ)
                else -> 0.5f * (cminX + cmaxX)
            }
            var lo = start
            var hi = end - 1
            while (lo <= hi) {
                val c = when (axis) {
                    1 -> arr[lo].cy
                    2 -> arr[lo].cz
                    else -> arr[lo].cx
                }
                if (c < midVal) {
                    lo++
                } else {
                    val tmp = arr[lo]
                    arr[lo] = arr[hi]
                    arr[hi] = tmp
                    hi--
                }
            }
            var split = lo
            if (split <= start || split >= end) split = start + count / 2
            val leftIdx = nodes.size
            nodes.add(BvhNode())
            nodes.add(BvhNode())
            nodes[nodeIdx] = BvhNode(bminX, bminY, bminZ, bmaxX, bmaxY, bmaxZ, leftIdx, 0)
            stack.addLast(intArrayOf(leftIdx + 1, split, end))
            stack.addLast(intArrayOf(leftIdx, start, split))
        }
        val order = IntArray(arr.size) { arr[it].triIdx }
        return MeshBvh(nodes, order, vertices, normals, indices)
    }

    private fun intersectRayAabb(orig: V3, invX: Float, invY: Float, invZ: Float, n: BvhNode, maxT: Float): Boolean {
        val tx1 = (n.minX - orig.x) * invX
        val tx2 = (n.maxX - orig.x) * invX
        var tmin = min(tx1, tx2)
        var tmax = max(tx1, tx2)

        val ty1 = (n.minY - orig.y) * invY
        val ty2 = (n.maxY - orig.y) * invY
        tmin = max(tmin, min(ty1, ty2))
        tmax = min(tmax, max(ty1, ty2))

        val tz1 = (n.minZ - orig.z) * invZ
        val tz2 = (n.maxZ - orig.z) * invZ
        tmin = max(tmin, min(tz1, tz2))
        tmax = min(tmax, max(tz1, tz2))

        return tmax >= max(0f, tmin) && tmin <= maxT
    }

    private class RayHit(var hit: Boolean = false, var t: Float = 0f, var normal: V3 = V3(0f, 1f, 0f))

    private fun raycastBvh(bvh: MeshBvh, orig: V3, dir: V3, minT: Float, maxT: Float): RayHit {
        val best = RayHit(false, maxT, V3(0f, 1f, 0f))
        if (!bvh.isValid) return best
        val invX = if (abs(dir.x) > 1e-8f) 1f / dir.x else 1e8f
        val invY = if (abs(dir.y) > 1e-8f) 1f / dir.y else 1e8f
        val invZ = if (abs(dir.z) > 1e-8f) 1f / dir.z else 1e8f
        val stack = IntArray(64)
        var sp = 0
        stack[sp++] = 0
        while (sp > 0) {
            val node = bvh.nodes[stack[--sp]]
            if (!intersectRayAabb(orig, invX, invY, invZ, node, best.t)) continue
            if (node.count > 0) {
                for (k in 0 until node.count) {
                    val tIdx = bvh.triOrder[node.leftOrFirst + k]
                    val i0 = bvh.indices[tIdx * 3]
                    val i1 = bvh.indices[tIdx * 3 + 1]
                    val i2 = bvh.indices[tIdx * 3 + 2]
                    val v0 = loadV3(bvh.vertices, i0)
                    val v1 = loadV3(bvh.vertices, i1)
                    val v2 = loadV3(bvh.vertices, i2)
                    val e1 = v1 - v0
                    val e2 = v2 - v0
                    val h = cross(dir, e2)
                    val det = dot(e1, h)
                    if (abs(det) < 1e-8f) continue
                    val invDet = 1f / det
                    val s = orig - v0
                    val u = dot(s, h) * invDet
                    if (u < -1e-4f || u > 1.0001f) continue
                    val q = cross(s, e1)
                    val v = dot(dir, q) * invDet
                    if (v < -1e-4f || u + v > 1.0001f) continue
                    val t = dot(e2, q) * invDet
                    if (t > minT && t < best.t) {
                        best.hit = true
                        best.t = t
                        val w = 1f - u - v
                        best.normal = if (bvh.normals != null) {
                            normalizeSafe(loadV3(bvh.normals, i0) * w + loadV3(bvh.normals, i1) * u + loadV3(bvh.normals, i2) * v)
                        } else {
                            normalizeSafe(cross(e1, e2))
                        }
                    }
                }
            } else if (sp + 2 <= 64) {
                stack[sp++] = node.leftOrFirst
                stack[sp++] = node.leftOrFirst + 1
            }
        }
        return best
    }

    private class MicroSample(
        val albedo: V3,
        val roughness: Float,
        val metallic: Float,
        val height: Float,
        val dHdx: Float,
        val dHdy: Float
    )

    private fun evalPresetHeight(presetId: Int, p: V3, n: V3, scale: Float): Float {
        return when (presetId) {
            0 -> triplanarSample(p, n, scale * 11f, 2) * 0.65f + triplanarCell(p, n, scale * 18f) * 0.35f
            1 -> {
                val wx = abs(n.x); val wy = abs(n.y); val wz = abs(n.z)
                val u = if (wx >= wy && wx >= wz) p.z else p.x
                val v = if (wy >= wx && wy >= wz) p.z else p.y
                val f = scale * 22f
                val diag = sin((u * f + v * f) * 6.28318f)
                val warp = sin((u * f - v * f * 0.5f) * 6.28318f) * 0.35f
                clampf(0.5f + 0.32f * diag + 0.14f * warp, 0f, 1f)
            }
            2 -> {
                val f = scale * 14f
                val s = sin((p.x * f + p.z * f * 0.6f + fbm2D(p.x * scale * 2f, p.y * scale * 2f, 2) * 1.4f) * 6.28318f)
                clampf(0.5f + 0.42f * s, 0f, 1f)
            }
            3 -> 1f - triplanarCell(p, n, scale * 12f) * 0.85f
            4 -> {
                val s = fbm2D((p.x + p.z) * scale * 4.5f, p.y * scale * 0.9f, 3)
                clampf(abs(s * 2f - 1f), 0f, 1f)
            }
            5 -> {
                val bx = (if (abs(n.x) > abs(n.z)) p.z else p.x) * scale * 1.8f
                val by = p.y * scale * 3.6f
                val row = floor(by).toInt()
                val ox = fracf(bx + (row and 1) * 0.5f)
                val oy = fracf(by)
                val mortarX = smoothstepf(0.03f, 0.08f, ox) * smoothstepf(0.03f, 0.08f, 1f - ox)
                val mortarY = smoothstepf(0.04f, 0.11f, oy) * smoothstepf(0.04f, 0.11f, 1f - oy)
                clampf(mortarX * mortarY * (0.75f + 0.25f * triplanarSample(p, n, scale * 4f, 2)), 0f, 1f)
            }
            6 -> clampf(triplanarSample(p, n, scale * 2.5f, 3) * 0.65f + triplanarCell(p, n, scale * 3.2f) * 0.35f, 0f, 1f)
            7 -> triplanarSample(p, n, scale * 2.2f, 3)
            8 -> {
                val f = scale * 18f
                clampf(fbm2D(p.x * f * 0.18f, (p.y + p.z) * f, 2), 0f, 1f)
            }
            else -> triplanarSample(p, n, scale * 4f, 2)
        }
    }

    private fun evalSmartMaterial(
        presetId: Int,
        p: V3,
        n: V3,
        curvature: Float,
        cavityAo: Float,
        thickness: Float,
        uvEdgeDist: Float,
        normHeight: Float,
        baseColor: V3,
        secondaryColor: V3,
        wearStrength: Float,
        aoStrength: Float,
        detailScale: Float,
        stitchStrength: Float
    ): MicroSample {
        val h = evalPresetHeight(presetId, p, n, detailScale)
        val eps = max(0.004f, 0.04f / max(detailScale, 0.5f))
        val hx = evalPresetHeight(presetId, V3(p.x + eps, p.y, p.z), n, detailScale) - h
        val hy = evalPresetHeight(presetId, V3(p.x, p.y + eps, p.z), n, detailScale) - h
        val hz = evalPresetHeight(presetId, V3(p.x, p.y, p.z + eps), n, detailScale) - h

        val convex = clampf((curvature - 0.5f) * 2f, 0f, 1f)
        val concave = clampf((0.5f - curvature) * 2f, 0f, 1f)
        val aoFactor = lerpf(1f, clampf(cavityAo, 0.15f, 1f), aoStrength)
        val wear = convex * wearStrength
        val dHdx = clampf(hx * 6f, -1f, 1f)
        val dHdy = clampf((hy + hz * 0.5f) * 6f, -1f, 1f)

        return when (presetId) {
            0 -> { // skin_pro
                val blush = V3(0.910f, 0.416f, 0.345f)
                val sssMask = clampf((1f - thickness) * 0.72f + convex * 0.25f, 0f, 0.65f)
                var col = lerpV3(baseColor, blush, sssMask * 0.42f)
                col *= lerpf(0.84f, 1.08f, convex * 0.6f + h * 0.4f)
                col *= aoFactor
                MicroSample(col, clampf(lerpf(0.40f, 0.52f, 1f - h * 0.65f - convex * 0.25f), 0.38f, 0.58f), 0f, h, dHdx, dHdy)
            }
            1 -> { // denim_stitch
                var col = lerpV3(baseColor, secondaryColor, clampf(wear * 0.75f + (h - 0.5f) * 0.28f, 0f, 1f))
                val stitchZone = clampf((1f - smoothstepf(0.015f, 0.065f, uvEdgeDist)) + smoothstepf(0.68f, 0.85f, curvature) * 0.55f, 0f, 1f)
                val dash = if (sin((p.x + p.y + p.z) * detailScale * 34f) > 0.15f) 1f else 0f
                val stitchMask = stitchZone * dash * stitchStrength
                col = lerpV3(col, V3(0.94f, 0.76f, 0.36f), stitchMask)
                col *= lerpf(0.76f, 1f, 1f - concave * 0.55f) * aoFactor
                MicroSample(col, clampf(lerpf(0.78f, 0.92f, 0.65f - h * 0.35f + concave * 0.3f), 0.72f, 0.95f), 0f, clampf(h + stitchMask * 0.35f, 0f, 1f), dHdx, dHdy)
            }
            2 -> { // hair_strands
                val col = lerpV3(baseColor * 0.72f, secondaryColor, clampf(normHeight * 0.6f + h * 0.4f, 0f, 1f)) * aoFactor
                MicroSample(col, clampf(lerpf(0.36f, 0.52f, 1f - h * 0.7f), 0.32f, 0.56f), 0.05f, h, dHdx, dHdy)
            }
            3 -> { // leather_wear
                var col = lerpV3(baseColor, secondaryColor, clampf(wear * 0.85f + (1f - h) * 0.18f, 0f, 1f))
                col *= lerpf(0.72f, 1f, h * 0.45f + 0.55f) * aoFactor
                MicroSample(col, clampf(lerpf(0.32f, 0.48f, (1f - h) * 0.65f + wear * 0.2f), 0.28f, 0.55f), 0f, h, dHdx, dHdy)
            }
            4 -> { // wood_bark
                val mossCol = V3(0.22f, 0.36f, 0.16f)
                val mossMask = clampf((n.y - 0.45f) * 2.4f, 0f, 1f) * clampf(concave * 1.15f + (1f - h) * 0.45f, 0f, 1f)
                val col = lerpV3(baseColor * (0.68f + h * 0.45f), mossCol, mossMask * 0.82f) * aoFactor
                MicroSample(col, clampf(lerpf(0.72f, 0.92f, 1f - h * 0.55f), 0.68f, 0.95f), 0f, h, dHdx, dHdy)
            }
            5 -> { // brick_mortar
                val isBrick = smoothstepf(0.18f, 0.48f, h)
                val brickCol = baseColor * (0.82f + triplanarSample(p, n, detailScale * 2.2f, 2) * 0.34f)
                val col = lerpV3(secondaryColor, brickCol, isBrick) * (aoFactor * lerpf(0.78f, 1f, isBrick))
                MicroSample(col, clampf(lerpf(0.92f, 0.68f, isBrick * 0.85f), 0.62f, 0.96f), 0f, h, dHdx, dHdy)
            }
            6 -> { // rock_moss
                val mossCol = V3(0.24f, 0.38f, 0.17f)
                val mossMask = clampf((n.y - 0.38f) * 2.1f, 0f, 1f) * clampf(concave * 1.2f + (1f - cavityAo) * 0.8f, 0f, 1f)
                var col = lerpV3(baseColor, secondaryColor, clampf(wear * 0.8f + h * 0.25f, 0f, 1f))
                col = lerpV3(col, mossCol, mossMask * 0.78f) * aoFactor
                MicroSample(col, clampf(lerpf(0.68f, 0.94f, 1f - wear * 0.5f), 0.62f, 0.96f), 0f, h, dHdx, dHdy)
            }
            7 -> { // terrain_biome
                val grassCol = V3(0.26f, 0.44f, 0.19f)
                val snowCol = V3(0.92f, 0.95f, 0.98f)
                val gullyCol = V3(0.20f, 0.18f, 0.14f)
                val flat = smoothstepf(0.45f, 0.82f, n.y)
                val snowMask = smoothstepf(0.66f, 0.88f, normHeight) * smoothstepf(0.35f, 0.72f, n.y)
                var col = lerpV3(baseColor, grassCol, flat)
                col = lerpV3(col, gullyCol, concave * 0.55f)
                col = lerpV3(col, snowCol, snowMask)
                col *= aoFactor * (0.85f + h * 0.25f)
                MicroSample(col, clampf(lerpf(0.92f, 0.48f, snowMask * 0.8f + concave * 0.25f), 0.42f, 0.95f), 0f, h, dHdx, dHdy)
            }
            8 -> { // brushed_metal
                val grime = clampf((1f - cavityAo) * aoStrength * 1.1f + concave * 0.35f, 0f, 0.85f)
                val grimeCol = V3(0.18f, 0.17f, 0.16f)
                var col = lerpV3(baseColor, secondaryColor, clampf(wear * 0.85f + (h - 0.5f) * 0.2f, 0f, 1f))
                col = lerpV3(col, grimeCol, grime * 0.65f)
                MicroSample(
                    col,
                    clampf(lerpf(0.18f, 0.45f, grime * 0.85f + (1f - h) * 0.25f), 0.14f, 0.72f),
                    clampf(lerpf(0.98f, 0.85f, grime), 0.72f, 1f),
                    h, dHdx, dHdy
                )
            }
            else -> MicroSample(baseColor * aoFactor, 0.55f, 0f, h, dHdx, dHdy)
        }
    }

    private fun edgeFunc(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Float =
        (px - ax) * (by - ay) - (py - ay) * (bx - ax)

    private fun bakeSmartPbrAtlasJvm(
        vertices: FloatArray,
        normals: FloatArray,
        uvs: FloatArray,
        vertexCount: Int,
        indices: IntArray,
        indexCount: Int,
        hpVertices: FloatArray?,
        hpNormals: FloatArray?,
        hpVertexCount: Int,
        hpIndices: IntArray?,
        hpIndexCount: Int,
        resolution: Int,
        presetId: Int,
        baseColorRgb: Int,
        secondaryColorRgb: Int,
        wearStrength: Float,
        aoStrength: Float,
        detailScale: Float,
        stitchStrength: Float,
        gutterPx: Int,
        outAlbedoArgb: IntArray,
        outNormalArgb: IntArray,
        outRoughnessArgb: IntArray,
        outMetallicArgb: IntArray,
        outHeightArgb: IntArray
    ): Pair<Int, Int> {
        val w = resolution
        val h = resolution
        val texCount = w * h
        val neutralNormal = packArgb(0.5f, 0.5f, 1f, 1f)
        outAlbedoArgb.fill(0)
        outNormalArgb.fill(neutralNormal)
        outRoughnessArgb.fill(0)
        outMetallicArgb.fill(0)
        outHeightArgb.fill(0)

        val baseColor = unpackRgb(baseColorRgb)
        val secondaryColor = unpackRgb(secondaryColorRgb)

        var bminX = Float.POSITIVE_INFINITY; var bminY = Float.POSITIVE_INFINITY; var bminZ = Float.POSITIVE_INFINITY
        var bmaxX = Float.NEGATIVE_INFINITY; var bmaxY = Float.NEGATIVE_INFINITY; var bmaxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vertexCount) {
            val p = loadV3(vertices, i)
            if (p.x < bminX) bminX = p.x; if (p.y < bminY) bminY = p.y; if (p.z < bminZ) bminZ = p.z
            if (p.x > bmaxX) bmaxX = p.x; if (p.y > bmaxY) bmaxY = p.y; if (p.z > bmaxZ) bmaxZ = p.z
        }
        val meshRadius = max(len(V3(bmaxX - bminX, bmaxY - bminY, bmaxZ - bminZ)) * 0.5f, 0.1f)
        val heightSpan = max(bmaxY - bminY, 1e-4f)

        val triCount = indexCount / 3
        val nbSum = Array(vertexCount) { floatArrayOf(0f, 0f, 0f) }
        val nbDeg = IntArray(vertexCount)
        val tanAcc = Array(vertexCount) { floatArrayOf(0f, 0f, 0f) }
        val bitAcc = Array(vertexCount) { floatArrayOf(0f, 0f, 0f) }
        var edgeSum = 0.0
        var edgeCount = 0L

        for (t in 0 until triCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue
            val p0 = loadV3(vertices, i0); val p1 = loadV3(vertices, i1); val p2 = loadV3(vertices, i2)
            nbSum[i0][0] += p1.x + p2.x; nbSum[i0][1] += p1.y + p2.y; nbSum[i0][2] += p1.z + p2.z; nbDeg[i0] += 2
            nbSum[i1][0] += p0.x + p2.x; nbSum[i1][1] += p0.y + p2.y; nbSum[i1][2] += p0.z + p2.z; nbDeg[i1] += 2
            nbSum[i2][0] += p0.x + p1.x; nbSum[i2][1] += p0.y + p1.y; nbSum[i2][2] += p0.z + p1.z; nbDeg[i2] += 2

            val e1 = p1 - p0; val e2 = p2 - p0
            edgeSum += (len(e1) + len(e2)).toDouble()
            edgeCount += 2L

            val du1 = uvs[i1 * 2] - uvs[i0 * 2]
            val dv1 = uvs[i1 * 2 + 1] - uvs[i0 * 2 + 1]
            val du2 = uvs[i2 * 2] - uvs[i0 * 2]
            val dv2 = uvs[i2 * 2 + 1] - uvs[i0 * 2 + 1]
            val det = du1 * dv2 - du2 * dv1
            if (abs(det) > 1e-8f) {
                val inv = 1f / det
                val tan = (e1 * dv2 - e2 * dv1) * inv
                val bit = (e2 * du1 - e1 * du2) * inv
                for (iv in intArrayOf(i0, i1, i2)) {
                    tanAcc[iv][0] += tan.x; tanAcc[iv][1] += tan.y; tanAcc[iv][2] += tan.z
                    bitAcc[iv][0] += bit.x; bitAcc[iv][1] += bit.y; bitAcc[iv][2] += bit.z
                }
            }
        }

        val avgEdge = if (edgeCount > 0L) (edgeSum / edgeCount.toDouble()).toFloat() else meshRadius * 0.1f
        val curvScale = max(avgEdge * 0.25f, meshRadius * 0.02f)

        val targetBvh = buildMeshBvh(vertices, normals, vertexCount, indices, indexCount)
        val hpBvh = if (hpVertices != null && hpNormals != null && hpIndices != null && hpVertexCount > 0 && hpIndexCount >= 3) {
            buildMeshBvh(hpVertices, hpNormals, hpVertexCount, hpIndices, hpIndexCount)
        } else null

        val curvature = FloatArray(vertexCount) { 0.5f }
        val cavityAo = FloatArray(vertexCount) { 1f }
        val thickness = FloatArray(vertexCount) { 0.7f }
        val tangents = Array(vertexCount) { V3(1f, 0f, 0f) }
        val bitangents = Array(vertexCount) { V3(0f, 1f, 0f) }

        val doFullAoRays = targetBvh != null && vertexCount <= 20000
        val rayBias = max(1e-4f, meshRadius * 0.002f)

        for (i in 0 until vertexCount) {
            val p = loadV3(vertices, i)
            val n = normalizeSafe(loadV3(normals, i))
            val ref = if (abs(n.y) < 0.92f) V3(0f, 1f, 0f) else V3(1f, 0f, 0f)
            val fallbackT = normalizeSafe(cross(ref, n), V3(1f, 0f, 0f))
            val rawT = V3(tanAcc[i][0], tanAcc[i][1], tanAcc[i][2])
            val rawB = V3(bitAcc[i][0], bitAcc[i][1], bitAcc[i][2])
            val tVec = normalizeSafe(rawT - n * dot(n, rawT), fallbackT)
            val handed = if (dot(cross(n, tVec), rawB) < 0f) -1f else 1f
            val bVec = cross(n, tVec) * handed
            tangents[i] = tVec
            bitangents[i] = bVec

            if (nbDeg[i] > 0) {
                val invD = 1f / nbDeg[i].toFloat()
                val avgNb = V3(nbSum[i][0] * invD, nbSum[i][1] * invD, nbSum[i][2] * invD)
                val convexSigned = -dot(avgNb - p, n) / curvScale
                curvature[i] = clampf(0.5f + 0.5f * tanh(convexSigned), 0f, 1f)
            }

            if (targetBvh != null && vertexCount <= 30000) {
                val hit = raycastBvh(targetBvh, p - n * (rayBias * 2f), n * -1f, rayBias, meshRadius * 2f)
                if (hit.hit) {
                    thickness[i] = clampf(hit.t / (meshRadius * 1.2f), 0f, 1f)
                }
            }

            val curvAo = clampf(0.55f + curvature[i] * 0.72f, 0.30f, 1f)
            if (doFullAoRays && targetBvh != null) {
                val dirs = arrayOf(
                    normalizeSafe(n + tVec * 0.7f),
                    normalizeSafe(n - tVec * 0.7f),
                    normalizeSafe(n + bVec * 0.7f),
                    normalizeSafe(n - bVec * 0.7f)
                )
                var occ = 0f
                val aoDist = meshRadius * 0.45f
                val orig = p + n * (rayBias * 2f)
                for (d in dirs) {
                    val hr = raycastBvh(targetBvh, orig, d, rayBias, aoDist)
                    if (hr.hit) occ += (1f - clampf(hr.t / aoDist, 0f, 1f))
                }
                val rayAo = clampf(1f - occ * 0.22f, 0.25f, 1f)
                cavityAo[i] = clampf(rayAo * curvAo, 0.15f, 1f)
            } else {
                cavityAo[i] = curvAo
            }
        }

        val filled = BooleanArray(texCount)
        var filledCount = 0
        val maxTransferDist = meshRadius * 0.25f
        val halfD = maxTransferDist * 0.5f

        for (t in 0 until triCount) {
            val i0 = indices[t * 3]; val i1 = indices[t * 3 + 1]; val i2 = indices[t * 3 + 2]
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue
            val u0 = uvs[i0 * 2] * (w - 1); val v0 = (1f - uvs[i0 * 2 + 1]) * (h - 1)
            val u1 = uvs[i1 * 2] * (w - 1); val v1 = (1f - uvs[i1 * 2 + 1]) * (h - 1)
            val u2 = uvs[i2 * 2] * (w - 1); val v2 = (1f - uvs[i2 * 2 + 1]) * (h - 1)
            val area = edgeFunc(u0, v0, u1, v1, u2, v2)
            if (abs(area) < 1e-5f) continue
            val invArea = 1f / area

            val minX = max(0, floor(minOf(u0, u1, u2)).toInt())
            val maxX = min(w - 1, ceil(maxOf(u0, u1, u2)).toInt())
            val minY = max(0, floor(minOf(v0, v1, v2)).toInt())
            val maxY = min(h - 1, ceil(maxOf(v0, v1, v2)).toInt())

            val p0 = loadV3(vertices, i0); val p1 = loadV3(vertices, i1); val p2 = loadV3(vertices, i2)
            val n0 = loadV3(normals, i0); val n1 = loadV3(normals, i1); val n2 = loadV3(normals, i2)
            val t0 = tangents[i0]; val t1 = tangents[i1]; val t2 = tangents[i2]
            val b0v = bitangents[i0]; val b1v = bitangents[i1]; val b2v = bitangents[i2]

            for (py in minY..maxY) {
                val fpy = py + 0.5f
                for (px in minX..maxX) {
                    val fpx = px + 0.5f
                    val w0 = edgeFunc(u1, v1, u2, v2, fpx, fpy) * invArea
                    val w1 = edgeFunc(u2, v2, u0, v0, fpx, fpy) * invArea
                    val w2 = edgeFunc(u0, v0, u1, v1, fpx, fpy) * invArea
                    if (w0 < -0.002f || w1 < -0.002f || w2 < -0.002f) continue

                    val pidx = py * w + px
                    val wp = p0 * w0 + p1 * w1 + p2 * w2
                    val wn = normalizeSafe(n0 * w0 + n1 * w1 + n2 * w2)
                    val wt = normalizeSafe(t0 * w0 + t1 * w1 + t2 * w2, V3(1f, 0f, 0f))
                    val wb = normalizeSafe(b0v * w0 + b1v * w1 + b2v * w2, V3(0f, 1f, 0f))

                    val curv = clampf(curvature[i0] * w0 + curvature[i1] * w1 + curvature[i2] * w2, 0f, 1f)
                    val ao = clampf(cavityAo[i0] * w0 + cavityAo[i1] * w1 + cavityAo[i2] * w2, 0f, 1f)
                    val thick = clampf(thickness[i0] * w0 + thickness[i1] * w1 + thickness[i2] * w2, 0f, 1f)
                    val uvEdge = max(0f, minOf(w0, w1, w2))
                    val normH = clampf((wp.y - bminY) / heightSpan, 0f, 1f)

                    val ms = evalSmartMaterial(
                        presetId, wp, wn, curv, ao, thick, uvEdge, normH,
                        baseColor, secondaryColor, wearStrength, aoStrength, detailScale, stitchStrength
                    )

                    var tn = normalizeSafe(V3(ms.dHdx * 0.42f, ms.dHdy * 0.42f, 1f), V3(0f, 0f, 1f))
                    if (hpBvh != null) {
                        val hOut = raycastBvh(hpBvh, wp - wn * halfD, wn, 0f, maxTransferDist)
                        val hIn = raycastBvh(hpBvh, wp + wn * halfD, wn * -1f, 0f, maxTransferDist)
                        val dOut = if (hOut.hit) abs(hOut.t - halfD) else 1e9f
                        val dIn = if (hIn.hit) abs(hIn.t - halfD) else 1e9f
                        val pick = when {
                            hOut.hit && dOut <= dIn && dot(hOut.normal, wn) > -0.2f -> hOut
                            hIn.hit && dot(hIn.normal, wn) > -0.2f -> hIn
                            else -> null
                        }
                        if (pick != null) {
                            val hpTs = normalizeSafe(
                                V3(dot(pick.normal, wt), dot(pick.normal, wb), max(0.05f, dot(pick.normal, wn))),
                                V3(0f, 0f, 1f)
                            )
                            tn = normalizeSafe(V3(hpTs.x + ms.dHdx * 0.25f, hpTs.y + ms.dHdy * 0.25f, hpTs.z), V3(0f, 0f, 1f))
                        }
                    }

                    if (!filled[pidx]) {
                        filled[pidx] = true
                        filledCount++
                    }
                    outAlbedoArgb[pidx] = packArgb(ms.albedo.x, ms.albedo.y, ms.albedo.z, 1f)
                    outNormalArgb[pidx] = packArgb(tn.x * 0.5f + 0.5f, tn.y * 0.5f + 0.5f, tn.z * 0.5f + 0.5f, 1f)
                    outRoughnessArgb[pidx] = packArgb(ms.roughness, ms.roughness, ms.roughness, 1f)
                    outMetallicArgb[pidx] = packArgb(ms.metallic, ms.metallic, ms.metallic, 1f)
                    val hOut = clampf(ms.height * 0.7f + ao * 0.3f, 0f, 1f)
                    outHeightArgb[pidx] = packArgb(hOut, hOut, hOut, 1f)
                }
            }
        }

        var dilatedCount = 0
        if (gutterPx > 0 && filledCount > 0) {
            val newlyFilled = IntArray(texCount)
            val nbs = IntArray(8)
            for (pass in 0 until gutterPx) {
                var newLen = 0
                for (y in 0 until h) {
                    val y0 = max(0, y - 1)
                    val y1 = min(h - 1, y + 1)
                    for (x in 0 until w) {
                        val idx = y * w + x
                        if (filled[idx]) continue
                        val x0 = max(0, x - 1)
                        val x1 = min(w - 1, x + 1)
                        var nCount = 0
                        for (ny in y0..y1) {
                            for (nx in x0..x1) {
                                val nIdx = ny * w + nx
                                if (filled[nIdx]) {
                                    nbs[nCount++] = nIdx
                                }
                            }
                        }
                        if (nCount > 0) {
                            outAlbedoArgb[idx] = avgChannel(outAlbedoArgb, nbs, nCount)
                            outNormalArgb[idx] = avgChannel(outNormalArgb, nbs, nCount)
                            outRoughnessArgb[idx] = avgChannel(outRoughnessArgb, nbs, nCount)
                            outMetallicArgb[idx] = avgChannel(outMetallicArgb, nbs, nCount)
                            outHeightArgb[idx] = avgChannel(outHeightArgb, nbs, nCount)
                            newlyFilled[newLen++] = idx
                        }
                    }
                }
                if (newLen == 0) break
                for (k in 0 until newLen) {
                    filled[newlyFilled[k]] = true
                    dilatedCount++
                }
            }
        }

        return filledCount to dilatedCount
    }

    private fun avgChannel(buf: IntArray, nbs: IntArray, nCount: Int): Int {
        var rs = 0; var gs = 0; var bs = 0
        for (k in 0 until nCount) {
            val px = buf[nbs[k]]
            rs += (px ushr 16) and 0xFF
            gs += (px ushr 8) and 0xFF
            bs += px and 0xFF
        }
        val r = rs / nCount
        val g = gs / nCount
        val b = bs / nCount
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
