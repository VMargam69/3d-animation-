package com.example.engine.io

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.engine.model.BoneNode
import com.example.engine.model.CharacterArchetype
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterCategory
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.CostumePreset
import com.example.engine.model.ImportInspectionReport
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Universal Offline 3D Model Asset Importer.
 * Supports: .glb, .vrm, .gltf, .obj (+ .mtl), .fbx (ASCII & Binary 7100-7700), .3mf (ZIP XML),
 * .stl (ASCII & Binary), .ply (ASCII & Binary LE), .dae (Collada XML), .off (Object File Format),
 * .blend (header/DNA inspector), and .zip / .fbm.zip bundles
 * (auto-extracts mesh + .bin + .mtl + diffuse/albedo skin textures).
 * Full 32-bit unsigned-int index pipeline up to 500,000+ vertices with streaming 150 MB I/O
 * and automatic mobile texture downscaling.
 */
object ModelImporter {

    const val MAX_IMPORT_VERTICES = 500_000
    const val MAX_IMPORT_TRIANGLES = 500_000
    const val HIGH_POLY_ADVISORY_TRIANGLES = 80_000
    const val RECOMMENDED_MOBILE_LOD_TRIANGLES = 60_000
    const val TEXTURE_MAX_DIM_STANDARD = 1024
    const val TEXTURE_MAX_DIM_HIGH_RAM = 2048
    const val HIGH_RAM_DEVICE_BYTES = 6L * 1024L * 1024L * 1024L

    internal const val LARGE_HEAP_THRESHOLD_BYTES = 384L * 1024 * 1024
    internal const val LARGE_HEAP_IMPORT_LIMIT_BYTES = 150 * 1024 * 1024 // 150 MB on largeHeap devices
    internal const val LOW_RAM_IMPORT_LIMIT_BYTES = 96 * 1024 * 1024     // 96 MB on low-RAM devices
    private const val SNIFF_HEAD_BYTES = 8192
    private const val SNIFF_TAIL_BYTES = 4096
    private val WHITESPACE_REGEX = Regex("\\s+")

    /** Primitive growable Float buffer — avoids boxing millions of Float objects on 60-150 MB meshes. */
    private class FloatGrowBuf(initialCapacity: Int = 4096) {
        var data = FloatArray(max(64, initialCapacity))
        var size = 0
        fun add(v: Float) {
            if (size == data.size) {
                data = data.copyOf(data.size + (data.size ushr 1).coerceAtLeast(1024))
            }
            data[size++] = v
        }
        fun addAll(src: FloatArray) {
            if (src.isEmpty()) return
            ensure(size + src.size)
            System.arraycopy(src, 0, data, size, src.size)
            size += src.size
        }
        private fun ensure(needed: Int) {
            if (needed <= data.size) return
            var cap = data.size
            while (cap < needed) cap = cap + (cap ushr 1).coerceAtLeast(1024)
            data = data.copyOf(cap)
        }
        fun isEmpty(): Boolean = size == 0
        fun toFloatArray(): FloatArray = if (size == data.size) data else data.copyOf(size)
    }

    /** Primitive growable Int buffer — full 32-bit indices up to 500K+ vertices with zero boxing. */
    private class IntGrowBuf(initialCapacity: Int = 4096) {
        var data = IntArray(max(64, initialCapacity))
        var size = 0
        fun add(v: Int) {
            if (size == data.size) {
                data = data.copyOf(data.size + (data.size ushr 1).coerceAtLeast(1024))
            }
            data[size++] = v
        }
        fun isEmpty(): Boolean = size == 0
        fun toIntArray(): IntArray = if (size == data.size) data else data.copyOf(size)
    }

    /**
     * Computes an adaptive offline model import byte budget based on JVM max heap:
     * - >= 384 MB heap (standard `largeHeap` devices): 150 MB
     * - Constrained low-RAM devices: 96 MB
     */
    fun computeSafeImportLimitBytes(maxHeapBytes: Long = Runtime.getRuntime().maxMemory()): Int =
        if (maxHeapBytes >= LARGE_HEAP_THRESHOLD_BYTES) LARGE_HEAP_IMPORT_LIMIT_BYTES else LOW_RAM_IMPORT_LIMIT_BYTES

    /**
     * Computes mobile-safe max texture dimension based on total system RAM:
     * - >= 6 GB RAM: 2048x2048
     * - < 6 GB RAM (3-4 GB phones): 1024x1024
     */
    fun computeSafeTextureMaxDim(totalRamBytes: Long): Int =
        if (totalRamBytes >= HIGH_RAM_DEVICE_BYTES) TEXTURE_MAX_DIM_HIGH_RAM else TEXTURE_MAX_DIM_STANDARD

    /**
     * Resolves total physical RAM via ActivityManager when a Context is available.
     */
    fun resolveDeviceTotalRamBytes(context: Context?): Long {
        if (context == null) return 4L * 1024L * 1024L * 1024L
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            if (mi.totalMem > 0L) mi.totalMem else 4L * 1024L * 1024L * 1024L
        }.getOrDefault(4L * 1024L * 1024L * 1024L)
    }

    /**
     * Computes the smallest power-of-two `BitmapFactory.Options.inSampleSize` so that
     * `max(srcWidth, srcHeight) / inSampleSize <= maxDim`.
     */
    fun computeTextureInSampleSize(srcWidth: Int, srcHeight: Int, maxDim: Int): Int {
        val safeMax = maxDim.coerceAtLeast(64)
        val largest = max(srcWidth, srcHeight)
        if (largest <= safeMax) return 1
        var sample = 1
        while ((largest / sample) > safeMax) {
            sample *= 2
        }
        return sample
    }

    /**
     * Persists an extracted texture to app storage, automatically downscaling oversized 4K/8K
     * images with `BitmapFactory.Options.inSampleSize` so GPU VRAM stays mobile-safe.
     */
    private fun saveDownscaledTexture(
        context: Context,
        texBytes: ByteArray,
        preferredExt: String
    ): Pair<String, Boolean>? = runCatching {
        val texDir = File(context.filesDir, "imported_textures").apply { mkdirs() }
        val maxDim = computeSafeTextureMaxDim(resolveDeviceTotalRamBytes(context))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(texBytes, 0, texBytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        val needsDownscale = srcW > maxDim || srcH > maxDim
        if (needsDownscale && srcW > 0 && srcH > 0) {
            val sample = computeTextureInSampleSize(srcW, srcH, maxDim)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(texBytes, 0, texBytes.size, opts)
            if (decoded != null) {
                val finalBmp = if (decoded.width > maxDim || decoded.height > maxDim) {
                    val scale = min(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
                    val tw = (decoded.width * scale).toInt().coerceAtLeast(16)
                    val th = (decoded.height * scale).toInt().coerceAtLeast(16)
                    Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }
                val isJpeg = preferredExt.equals("jpg", true) || preferredExt.equals("jpeg", true)
                val outExt = if (isJpeg) "jpg" else "png"
                val compressedOut = ByteArrayOutputStream()
                finalBmp.compress(
                    if (isJpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG,
                    90,
                    compressedOut
                )
                finalBmp.recycle()
                val dedup = CityStreamingEngine.deduplicateAndPersistTexture(
                    texDir = texDir,
                    texBytes = compressedOut.toByteArray(),
                    extension = outExt
                )
                return@runCatching dedup.filePath to true
            }
        }
        val safeExt = preferredExt.ifBlank { "png" }
        val dedup = CityStreamingEngine.deduplicateAndPersistTexture(
            texDir = texDir,
            texBytes = texBytes,
            extension = safeExt
        )
        dedup.filePath to false
    }.getOrNull()

    fun importFromUri(context: Context, uri: Uri): ImportInspectionReport {
        val fileName = resolveFileName(context, uri)
        val lower = fileName.lowercase()
        val ext = if (lower.endsWith(".fbm.zip")) "zip" else lower.substringAfterLast('.', "")
        val limitBytes = computeSafeImportLimitBytes()
        val limitMb = limitBytes / (1024 * 1024)

        val exactSize = resolveFileSize(context, uri)
        if (exactSize != null && exactSize > limitBytes.toLong()) {
            val fileMb = max(1L, exactSize / (1024 * 1024))
            return ImportInspectionReport(
                fileName = fileName,
                format = ext.uppercase().ifBlank { "FILE" },
                supported = false,
                notes = listOf("File ($fileMb MB) exceeds $limitMb MB mobile import limit. Reduce mesh size or export as compressed .glb.")
            )
        }

        // Streaming zero-duplication fast paths for large .glb / .vrm / .obj files (up to 150 MB)
        if (ext == "glb" || ext == "vrm") {
            val streamed = runCatching {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    parseGlbFromStream(context, fileName, BufferedInputStream(raw, 65_536), limitBytes, forceVrm = (ext == "vrm"))
                }
            }.getOrNull()
            if (streamed != null) return streamed
        }
        if (ext == "obj") {
            val streamed = runCatching {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    parseObjStream(fileName, BufferedInputStream(raw, 65_536))
                }
            }.getOrNull()
            if (streamed != null) return streamed
        }

        var tooLarge = false
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                if (exactSize != null && exactSize in 1L..limitBytes.toLong()) {
                    // Pre-allocate exact ByteArray to avoid ByteArrayOutputStream().toByteArray() 2x RAM spike
                    val expected = exactSize.toInt()
                    val direct = ByteArray(expected)
                    var offset = 0
                    while (offset < expected) {
                        val n = stream.read(direct, offset, expected - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    if (offset < expected) {
                        direct.copyOf(offset)
                    } else {
                        val extra = stream.read()
                        if (extra == -1) {
                            direct
                        } else {
                            // Provider reported undersized OpenableColumns.SIZE; spill cleanly with limit guard
                            val out = ByteArrayOutputStream(min(limitBytes, expected + 16_384))
                            out.write(direct)
                            out.write(extra)
                            val buf = ByteArray(16_384)
                            var total = expected + 1
                            while (true) {
                                val n = stream.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > limitBytes) {
                                    tooLarge = true
                                    return@use null
                                }
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        }
                    }
                } else {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > limitBytes) {
                            tooLarge = true
                            return@use null
                        }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }
        }.getOrNull()
        if (tooLarge) {
            return ImportInspectionReport(
                fileName = fileName,
                format = ext.uppercase().ifBlank { "FILE" },
                supported = false,
                notes = listOf("File exceeds $limitMb MB mobile import limit. Reduce mesh size or export as compressed .glb.")
            )
        }
        if (bytes == null || bytes.isEmpty()) {
            return ImportInspectionReport(
                fileName = fileName,
                format = ext.uppercase().ifBlank { "FILE" },
                supported = false,
                notes = listOf("Unable to read selected file from storage.")
            )
        }
        return importFromBytes(context, fileName, bytes)
    }

    fun importFromBytes(context: Context?, fileName: String, bytes: ByteArray): ImportInspectionReport {
        val lower = fileName.lowercase()
        val ext = when {
            lower.endsWith(".fbm.zip") || lower.endsWith(".zip") -> "zip"
            else -> lower.substringAfterLast('.', "")
        }

        // Magic header & content sniffing when SAF / File Managers strip extension
        val knownExts = setOf("glb", "vrm", "gltf", "obj", "fbx", "3mf", "stl", "ply", "dae", "off", "blend", "zip")
        val detectedExt = if (ext in knownExts) {
            ext
        } else {
            sniffFormatFromBytes(bytes) ?: ext
        }

        return when (detectedExt) {
            "glb" -> parseGlb(context, fileName, bytes)
            "vrm" -> parseGlb(context, fileName, bytes, forceVrm = true)
            "gltf" -> parseGltfJson(context, fileName, bytes)
            "obj" -> parseObj(fileName, bytes)
            "fbx" -> parseFbx(fileName, bytes)
            "3mf" -> parse3mf(fileName, bytes)
            "stl" -> parseStl(fileName, bytes)
            "ply" -> parsePly(fileName, bytes)
            "dae" -> parseDae(fileName, bytes)
            "off" -> parseOff(fileName, bytes)
            "blend" -> parseBlend(fileName, bytes)
            "zip" -> parseZipBundle(context, fileName, bytes)
            else -> ImportInspectionReport(
                fileName = fileName,
                format = detectedExt.uppercase().ifBlank { "UNKNOWN" },
                supported = false,
                notes = listOf(
                    "Unsupported file extension. Supported offline formats: .glb, .vrm, .gltf, .obj, .fbx, .3mf, .stl, .ply, .dae, .off, .blend, .fbm.zip, .zip."
                )
            )
        }
    }

    private fun sniffFormatFromBytes(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null

        // 1. Fast binary magic headers
        if (bytes.size >= 4 &&
            bytes[0] == 'g'.code.toByte() &&
            bytes[1] == 'l'.code.toByte() &&
            bytes[2] == 'T'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) return "glb"
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) return "zip"
        if (bytes.size >= 18 && String(bytes, 0, 18, Charsets.US_ASCII).startsWith("Kaydara FBX Binary")) return "fbx"
        if (bytes.size >= 7 && String(bytes, 0, 7, Charsets.US_ASCII) == "BLENDER") return "blend"
        if (bytes.size >= 3 && String(bytes, 0, 3, Charsets.US_ASCII) == "ply") return "ply"

        // 2. UTF-8 text sniffing on up to first 8 KB (stripping optional UTF-8 BOM)
        val headLen = min(bytes.size, SNIFF_HEAD_BYTES)
        val headText = String(bytes, 0, headLen, Charsets.UTF_8).removePrefix("\uFEFF")
        val trimmed = headText.trimStart()

        // 2a. glTF JSON
        if (trimmed.startsWith("{") &&
            trimmed.contains("\"asset\"") &&
            (trimmed.contains("\"meshes\"") || trimmed.contains("\"scenes\"") || trimmed.contains("\"nodes\""))
        ) {
            return "gltf"
        }

        // 2b. ASCII STL
        if (trimmed.startsWith("solid", ignoreCase = true) &&
            (trimmed.contains("facet normal", ignoreCase = true) ||
                trimmed.contains("vertex ", ignoreCase = true) ||
                trimmed.contains("vertex\t", ignoreCase = true))
        ) {
            return "stl"
        }

        // 2b-2. Object File Format (.off / COFF / NOFF / CNOFF)
        run {
            val firstNonComment = headText.lineSequence()
                .map { raw ->
                    val hash = raw.indexOf('#')
                    (if (hash >= 0) raw.substring(0, hash) else raw).trim()
                }
                .firstOrNull { it.isNotEmpty() }
            if (firstNonComment != null) {
                val firstTok = firstNonComment.split(WHITESPACE_REGEX).firstOrNull()?.uppercase()
                if (firstTok == "OFF" || firstTok == "COFF" || firstTok == "NOFF" || firstTok == "CNOFF") {
                    return "off"
                }
            }
        }

        // 2c. Wavefront OBJ (requires >= 1 valid 'v x y z' line AND >= 1 OBJ structural line)
        var hasObjVertex = false
        var hasObjStructure = false
        fun scanObjText(sample: String) {
            for (rawLine in sample.lineSequence()) {
                val commentIdx = rawLine.indexOf('#')
                val clean = (if (commentIdx >= 0) rawLine.substring(0, commentIdx) else rawLine).trim()
                if (clean.isEmpty()) continue
                val parts = clean.split(WHITESPACE_REGEX)
                if (parts.size < 2) continue
                when (parts[0]) {
                    "v" -> {
                        if (parts.size >= 4 &&
                            parts[1].toFloatOrNull() != null &&
                            parts[2].toFloatOrNull() != null &&
                            parts[3].toFloatOrNull() != null
                        ) {
                            hasObjVertex = true
                        }
                    }
                    "f" -> {
                        if (parts.size >= 4) hasObjStructure = true
                    }
                    "vn", "vt", "mtllib", "usemtl", "o", "g" -> {
                        hasObjStructure = true
                    }
                }
                if (hasObjVertex && hasObjStructure) return
            }
        }
        scanObjText(headText)
        // Large headerless OBJ files may list > 8 KB of vertices before the first face/normal/uv block
        if (hasObjVertex && !hasObjStructure && bytes.size > SNIFF_HEAD_BYTES) {
            val tailStart = max(SNIFF_HEAD_BYTES, bytes.size - SNIFF_TAIL_BYTES)
            val tailText = String(bytes, tailStart, bytes.size - tailStart, Charsets.UTF_8)
            scanObjText(tailText)
        }
        if (hasObjVertex && hasObjStructure) {
            return "obj"
        }

        // 3. Unambiguous Binary STL fallback (exact 84 + 50 * triangleCount byte length + finite first triangle)
        if (bytes.size >= 84) {
            val triCount = ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (triCount in 1L..500_000L && 84L + triCount * 50L == bytes.size.toLong()) {
                val bb = ByteBuffer.wrap(bytes, 84, 48).order(ByteOrder.LITTLE_ENDIAN)
                var allFinite = true
                for (i in 0 until 12) {
                    if (!bb.getFloat(i * 4).isFinite()) {
                        allFinite = false
                        break
                    }
                }
                if (allFinite) return "stl"
            }
        }

        return null
    }

    // -------------------------------------------------------------------------
    // ZIP / .fbm.zip Archive Bundle Importer (Mesh + .mtl + Skin Texture Maps)
    // -------------------------------------------------------------------------

    private data class ZipModelEntry(
        val fullPath: String,
        val baseName: String,
        val data: ByteArray
    )

    private fun parseZipBundle(context: Context?, fileName: String, bytes: ByteArray): ImportInspectionReport {
        val modelEntries = mutableListOf<ZipModelEntry>()
        val mtlEntries = mutableListOf<Pair<String, ByteArray>>()
        val imageEntries = mutableListOf<Pair<String, ByteArray>>()
        val externalFiles = HashMap<String, ByteArray>()
        var threeMfPrimaryXml: ByteArray? = null
        var threeMfFallbackXml: ByteArray? = null

        val priority = listOf("glb", "vrm", "gltf", "fbx", "obj", "3mf", "dae", "ply", "stl", "off", "blend")
        val imageExts = setOf("png", "jpg", "jpeg", "webp")
        val entryByteLimit = min(computeSafeImportLimitBytes(), 96 * 1024 * 1024)

        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && !entry.name.startsWith("__MACOSX")) {
                        val normalizedPath = entry.name.replace('\\', '/').trimStart('/')
                        val entryName = normalizedPath.substringAfterLast('/')
                        val eExt = entryName.substringAfterLast('.', "").lowercase()
                        val is3mfPrimary = normalizedPath.equals("3D/3dmodel.model", ignoreCase = true)
                        val is3mfFallback = eExt == "model"
                        if (is3mfPrimary || is3mfFallback || eExt in priority || eExt == "mtl" || eExt == "bin" || eExt in imageExts) {
                            val data = readBoundedBytes(zis, entryByteLimit)
                            when {
                                is3mfPrimary -> threeMfPrimaryXml = data
                                is3mfFallback && threeMfFallbackXml == null -> threeMfFallbackXml = data
                                eExt in priority -> modelEntries += ZipModelEntry(normalizedPath, entryName, data)
                                eExt == "mtl" -> mtlEntries += entryName to data
                                eExt in imageExts -> imageEntries += entryName to data
                            }
                            if (eExt == "bin" || eExt in imageExts || eExt == "mtl") {
                                externalFiles[normalizedPath] = data
                                externalFiles[normalizedPath.lowercase()] = data
                                externalFiles.putIfAbsent(entryName, data)
                                externalFiles.putIfAbsent(entryName.lowercase(), data)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        // If this ZIP is actually a 3MF package (including extensionless SAF URIs sniffed as ZIP), parse it directly as 3MF.
        val detected3mfXml = threeMfPrimaryXml ?: if (modelEntries.isEmpty()) threeMfFallbackXml else null
        if (detected3mfXml != null && modelEntries.isEmpty()) {
            return parse3mfModelXml(fileName, detected3mfXml)
        }

        // Extract best diffuse/albedo/skin texture image to local offline storage
        var savedTexPath: String? = null
        if (context != null && imageEntries.isNotEmpty()) {
            val bestImg = imageEntries.firstOrNull { (n, _) ->
                val l = n.lowercase()
                l.contains("albedo") || l.contains("diffuse") || l.contains("basecolor") || l.contains("base_color") || l.contains("skin") || l.contains("color")
            } ?: imageEntries.first()
            val texDir = File(context.filesDir, "imported_textures").apply { mkdirs() }
            val safeExt = bestImg.first.substringAfterLast('.', "png").lowercase()
            val outFile = File(texDir, "zip_skin_${System.currentTimeMillis()}.$safeExt")
            runCatching {
                outFile.writeBytes(bestImg.second)
                savedTexPath = outFile.absolutePath
            }
        }

        val mtlColor = mtlEntries.firstOrNull()?.second?.let { parseMtlBaseColor(it) }

        val bestModel = modelEntries.minByOrNull { entry ->
            val idx = priority.indexOf(entry.baseName.substringAfterLast('.', "").lowercase())
            if (idx >= 0) idx else 99
        }

        if (bestModel == null) {
            if (savedTexPath != null) {
                // Texture-only .fbm.zip archive: create a rigged Studio Mannequin wrapped in the extracted skin texture!
                val cleanName = fileName.substringBeforeLast('.').substringBeforeLast('.')
                    .ifBlank { "Imported Skin Pack" }
                val node = CharacterMeshBuilder.buildRiggedCharacterNode(
                    CharacterBuildSpec(
                        name = cleanName,
                        category = CharacterCategory.BLENDER,
                        costume = CostumePreset.ORIGINAL_HERO,
                        primaryColor = 0xFFFFFFFF,
                        secondaryColor = 0xFF22D3EE
                    )
                ).let { n ->
                    n.copy(
                        mesh = n.mesh?.copy(useVertexColors = false),
                        material = n.material.copy(baseColor = 0xFFFFFFFF, texturePath = savedTexPath),
                        sourceFormat = "FBM.ZIP"
                    )
                }
                return ImportInspectionReport(
                    fileName = fileName,
                    format = "FBM.ZIP",
                    supported = true,
                    meshCount = 1,
                    vertexCount = node.mesh?.vertexCount ?: 0,
                    triangleCount = node.mesh?.triangleCount ?: 0,
                    materialCount = 1,
                    textureCount = imageEntries.size,
                    boneCount = node.skeleton?.bones?.size ?: 0,
                    notes = listOf(
                        "Extracted ${imageEntries.size} texture map(s) from archive and applied the primary skin map to a rigged 3D character.",
                        "Tip: Import the matching .obj / .fbx / .glb mesh too, then pick this texture in the Material/Skin panel."
                    ),
                    importedNode = node
                )
            }
            return ImportInspectionReport(
                fileName = fileName,
                format = "ZIP",
                supported = false,
                notes = listOf("No supported 3D model (.glb, .vrm, .gltf, .obj, .fbx, .3mf, .stl, .ply, .dae, .off) or skin textures found inside archive.")
            )
        }

        // If the selected model resides in a subdirectory inside the ZIP (e.g. "model/scene.gltf"),
        // also register relative paths stripped of that prefix so URIs like "scene.bin" or "textures/albedo.png" resolve directly.
        val modelDir = bestModel.fullPath.substringBeforeLast('/', "")
        if (modelDir.isNotEmpty()) {
            val prefix = "$modelDir/"
            val snapshot = externalFiles.entries.toList()
            for ((k, v) in snapshot) {
                if (k.startsWith(prefix, ignoreCase = true)) {
                    val rel = k.substring(prefix.length)
                    if (rel.isNotEmpty()) {
                        externalFiles.putIfAbsent(rel, v)
                        externalFiles.putIfAbsent(rel.lowercase(), v)
                    }
                }
            }
        }

        val bestExt = bestModel.baseName.substringAfterLast('.', "").lowercase()
        val innerReport = if (bestExt == "gltf") {
            parseGltfJson(context, bestModel.baseName, bestModel.data, externalFiles)
        } else {
            importFromBytes(context, bestModel.baseName, bestModel.data)
        }
        if (!innerReport.supported || innerReport.importedNode == null) return innerReport

        val patchedNode = innerReport.importedNode.let { node ->
            val resolvedTex = node.material.texturePath ?: savedTexPath
            val nextMat = node.material.copy(
                baseColor = mtlColor ?: if (resolvedTex != null) 0xFFFFFFFF else node.material.baseColor,
                texturePath = resolvedTex
            )
            node.copy(material = nextMat, sourceFormat = "${innerReport.format}+ZIP")
        }
        val extraNotes = buildList {
            addAll(innerReport.notes)
            if (savedTexPath != null && innerReport.importedNode.material.texturePath == null) {
                add("Auto-bound skin/albedo texture from archive (${imageEntries.size} texture(s) detected).")
            }
            if (mtlColor != null) add("Applied diffuse material color from paired .mtl file.")
        }
        return innerReport.copy(
            fileName = fileName,
            format = "${innerReport.format} (ZIP)",
            textureCount = max(innerReport.textureCount, imageEntries.size),
            notes = extraNotes,
            importedNode = patchedNode
        )
    }

    // -------------------------------------------------------------------------
    // FBX Parser — Supports BOTH ASCII FBX & Binary FBX (v7100 - v7700)
    // -------------------------------------------------------------------------

    private fun parseFbx(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val isBinary = bytes.size >= 23 && String(bytes, 0, 18, Charsets.US_ASCII) == "Kaydara FBX Binary"
        val extracted = runCatching {
            if (isBinary) parseFbxBinary(bytes) else parseFbxAscii(bytes)
        }.getOrElse {
            RawGeometryPack(
                vertices = FloatArray(0),
                normals = FloatArray(0),
                uvs = FloatArray(0),
                indices = IntArray(0),
                meshCount = 0,
                boneCount = 0,
                hadCompressionError = true
            )
        }

        if (extracted.vertices.isEmpty() || extracted.indices.isEmpty()) {
            val failNotes = buildList {
                if (extracted.hadCompressionError) {
                    add("FBX contains malformed or unsupported compressed geometry blocks (${if (isBinary) "Binary" else "ASCII"}). Re-export from Blender as glTF 2.0 (.glb) or .obj.")
                } else {
                    add("Could not extract triangle geometry from this FBX variant (${if (isBinary) "Binary" else "ASCII"}).")
                    add("If this file uses compressed NURBS/SubDiv patches, export as glTF 2.0 (.glb) or .obj from Blender.")
                }
            }
            return ImportInspectionReport(
                fileName = fileName,
                format = "FBX",
                supported = false,
                notes = failNotes
            )
        }

        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            extracted.vertices, extracted.normals, extracted.uvs, extracted.indices
        )
        val normVerts = normalizeAndGroundVertices(vArr)
        var mesh = MeshData(normVerts, nArr, uvArr, iArr)
        if (nArr.all { it == 0f }) {
            mesh = MeshEditingOps.recomputeNormals(mesh)
        }

        val hasBonesHint = extracted.boneCount > 0 || isHumanoidAspect(mesh)
        val skeleton = if (hasBonesHint) CharacterMeshBuilder.createDefaultHumanoidSkeleton(1.0f) else null
        if (skeleton != null) {
            mesh = MeshEditingOps.autoBindMeshToSkeleton(mesh, skeleton)
        }

        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported FBX" }
        val node = SceneNode(
            name = cleanName,
            nodeType = if (skeleton != null) NodeType.CHARACTER else NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFFD6DBE8),
            skeleton = skeleton,
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "FBX"
        )
        val notes = mutableListOf<String>()
        notes += "Parsed ${if (isBinary) "Binary" else "ASCII"} FBX geometry (${max(1, extracted.meshCount)} mesh(es), ${mesh.vertexCount} verts, ${mesh.triangleCount} tris)."
        if (extracted.hadCompressionError) notes += "Skipped one or more malformed/unsupported compressed FBX blocks."
        if (skeleton != null) notes += "Auto-rigged with 11-bone IK humanoid armature (${extracted.boneCount} FBX deformer hints)."
        if (decimated) notes += "Applied smooth LOD optimization to keep viewport rendering lag-free at 60 FPS."

        return ImportInspectionReport(
            fileName = fileName,
            format = "FBX",
            supported = true,
            meshCount = max(1, extracted.meshCount),
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            boneCount = skeleton?.bones?.size ?: 0,
            notes = notes,
            importedNode = node
        )
    }

    private data class RawGeometryPack(
        val vertices: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray,
        val meshCount: Int = 1,
        val boneCount: Int = 0,
        val hadCompressionError: Boolean = false
    )

    private fun triangulateFbxPolygons(
        rawPolygonIndices: IntArray,
        vertexCount: Int,
        baseVertexOffset: Int,
        outIndices: MutableList<Int>
    ): Int {
        if (vertexCount < 3 || rawPolygonIndices.isEmpty()) return 0
        val poly = ArrayList<Int>(8)
        var addedTriangles = 0

        fun emitFan() {
            if (poly.size >= 3) {
                val v0 = poly[0]
                for (t in 1 until poly.size - 1) {
                    val v1 = poly[t]
                    val v2 = poly[t + 1]
                    if (v0 != v1 && v1 != v2 && v0 != v2) {
                        outIndices.add(v0)
                        outIndices.add(v1)
                        outIndices.add(v2)
                        addedTriangles++
                    }
                }
            }
            poly.clear()
        }

        for (rawIdx in rawPolygonIndices) {
            val isEnd = rawIdx < 0
            // FBX encodes the final vertex index of a polygon as bitwise NOT (~idx == -(idx) - 1)
            val idx = if (isEnd) {
                if (rawIdx == Int.MIN_VALUE) -1 else -(rawIdx) - 1
            } else {
                rawIdx
            }
            if (idx in 0 until vertexCount && poly.size < 4096) {
                poly.add(baseVertexOffset + idx)
            }
            if (isEnd) {
                emitFan()
            }
        }
        // Safely discard or flush any unterminated trailing polygon without throwing
        poly.clear()
        return addedTriangles
    }

    private fun parseFbxBinary(bytes: ByteArray): RawGeometryPack {
        if (bytes.size < 27) {
            return RawGeometryPack(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0), 0, 0, hadCompressionError = true)
        }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = bb.getInt(23)
        val is64 = version >= 7500
        val headerSize = if (is64) 25 else 13
        var pos = 27

        val allVerts = ArrayList<Float>()
        val allNorms = ArrayList<Float>()
        val allUvs = ArrayList<Float>()
        val allIndices = ArrayList<Int>()
        var meshCount = 0
        var boneCount = 0
        var hadCompressionError = false

        var currentVerts: DoubleArray? = null
        var currentPolyIdx: IntArray? = null
        var currentUvs: DoubleArray? = null

        fun flushGeometry() {
            val v = currentVerts
            val p = currentPolyIdx
            val uvs = currentUvs
            currentVerts = null
            currentPolyIdx = null
            currentUvs = null
            if (v == null || p == null || v.size < 9 || p.size < 3) return

            val baseV = allVerts.size / 3
            val vc = v.size / 3
            val trisBefore = allIndices.size
            val addedTris = triangulateFbxPolygons(p, vc, baseV, allIndices)
            if (addedTris <= 0) {
                while (allIndices.size > trisBefore) allIndices.removeAt(allIndices.lastIndex)
                return
            }

            for (i in 0 until vc) {
                val x = v[i * 3].toFloat().let { if (it.isFinite()) it else 0f }
                val y = v[i * 3 + 1].toFloat().let { if (it.isFinite()) it else 0f }
                val z = v[i * 3 + 2].toFloat().let { if (it.isFinite()) it else 0f }
                allVerts.add(x); allVerts.add(y); allVerts.add(z)
                allNorms.add(0f); allNorms.add(0f); allNorms.add(0f)
                val u = if (uvs != null && i * 2 + 1 < uvs.size) uvs[i * 2].toFloat().let { if (it.isFinite()) it else 0f } else 0f
                val w = if (uvs != null && i * 2 + 1 < uvs.size) uvs[i * 2 + 1].toFloat().let { if (it.isFinite()) it else 0f } else 0f
                allUvs.add(u); allUvs.add(w)
            }
            meshCount++
        }

        fun readFbxArrayBytes(start: Int): Triple<ByteArray, Int, Int>? {
            if (start < 0 || start > bytes.size - 12) return null
            val arrayLen = bb.getInt(start)
            val encoding = bb.getInt(start + 4)
            val compressedLen = bb.getInt(start + 8)
            val dataStart = start + 12
            if (arrayLen < 0 || arrayLen > 10_000_000 || compressedLen < 0 || compressedLen > bytes.size - dataStart) {
                hadCompressionError = true
                return null
            }
            val raw = when (encoding) {
                0 -> bytes.copyOfRange(dataStart, dataStart + compressedLen)
                1 -> {
                    val inflated = inflateZlib(bytes, dataStart, compressedLen)
                    if (inflated == null) {
                        hadCompressionError = true
                        return null
                    }
                    inflated
                }
                else -> {
                    hadCompressionError = true
                    return null
                }
            }
            return Triple(raw, arrayLen, dataStart + compressedLen)
        }

        fun skipProperty(start: Int): Int {
            if (start < 0 || start >= bytes.size) return bytes.size
            val type = bytes[start].toInt().toChar()
            val p = start + 1
            return when (type) {
                'Y' -> min(bytes.size, p + 2)
                'C' -> min(bytes.size, p + 1)
                'I', 'F' -> min(bytes.size, p + 4)
                'D', 'L' -> min(bytes.size, p + 8)
                'S', 'R' -> {
                    if (p > bytes.size - 4) bytes.size
                    else {
                        val len = bb.getInt(p).coerceAtLeast(0)
                        if (len > bytes.size - (p + 4)) bytes.size else p + 4 + len
                    }
                }
                'f', 'd', 'l', 'i', 'b' -> {
                    if (p > bytes.size - 12) bytes.size
                    else {
                        val len = bb.getInt(p + 8).coerceAtLeast(0)
                        if (len > bytes.size - (p + 12)) bytes.size else p + 12 + len
                    }
                }
                else -> bytes.size
            }
        }

        fun readNode(offset: Int, depth: Int): Int {
            if (offset < 0 || offset > bytes.size - headerSize || depth > 24) return bytes.size
            val endOffset: Long
            val numProps: Long
            val propListLen: Long
            val nameLen: Int
            if (is64) {
                endOffset = bb.getLong(offset)
                numProps = bb.getLong(offset + 8)
                propListLen = bb.getLong(offset + 16)
                nameLen = bytes[offset + 24].toInt() and 0xFF
            } else {
                endOffset = bb.getInt(offset).toLong() and 0xFFFFFFFFL
                numProps = bb.getInt(offset + 4).toLong() and 0xFFFFFFFFL
                propListLen = bb.getInt(offset + 8).toLong() and 0xFFFFFFFFL
                nameLen = bytes[offset + 12].toInt() and 0xFF
            }
            if (endOffset == 0L) return offset + headerSize
            val nameStart = offset + headerSize
            if (nameLen < 0 || nameLen > bytes.size - nameStart) return bytes.size
            val endLong = endOffset.coerceAtMost(bytes.size.toLong())
            if (endLong < (nameStart + nameLen).toLong()) return bytes.size
            val endInt = endLong.toInt()
            val nodeName = String(bytes, nameStart, nameLen, Charsets.UTF_8)
            val propPos = nameStart + nameLen

            if (nodeName == "Geometry") {
                flushGeometry()
            } else if (nodeName == "NodeAttribute" || nodeName == "Deformer") {
                boneCount++
            } else if (nodeName == "Vertices" && numProps >= 1 && propPos < endInt) {
                val pType = bytes[propPos].toInt().toChar()
                if (pType == 'd' || pType == 'f') {
                    readFbxArrayBytes(propPos + 1)?.let { (raw, len, _) ->
                        val rbb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                        currentVerts = if (pType == 'd') {
                            val safeLen = min(len.coerceAtLeast(0), raw.size / 8)
                            DoubleArray(safeLen) { rbb.double }
                        } else {
                            val safeLen = min(len.coerceAtLeast(0), raw.size / 4)
                            DoubleArray(safeLen) { rbb.float.toDouble() }
                        }
                    }
                }
            } else if (nodeName == "PolygonVertexIndex" && numProps >= 1 && propPos < endInt) {
                val pType = bytes[propPos].toInt().toChar()
                if (pType == 'i') {
                    readFbxArrayBytes(propPos + 1)?.let { (raw, len, _) ->
                        val rbb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                        val safeLen = min(len.coerceAtLeast(0), raw.size / 4)
                        currentPolyIdx = IntArray(safeLen) { rbb.int }
                    }
                }
            } else if (nodeName == "UV" && numProps >= 1 && propPos < endInt && currentUvs == null) {
                val pType = bytes[propPos].toInt().toChar()
                if (pType == 'd' || pType == 'f') {
                    readFbxArrayBytes(propPos + 1)?.let { (raw, len, _) ->
                        val rbb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                        currentUvs = if (pType == 'd') {
                            val safeLen = min(len.coerceAtLeast(0), raw.size / 8)
                            DoubleArray(safeLen) { rbb.double }
                        } else {
                            val safeLen = min(len.coerceAtLeast(0), raw.size / 4)
                            DoubleArray(safeLen) { rbb.float.toDouble() }
                        }
                    }
                }
            }

            // Advance past properties into nested child nodes
            val childPosLong = propPos.toLong() + propListLen
            var childPos = if (propListLen >= 0L && childPosLong >= propPos.toLong() && childPosLong <= endInt.toLong()) {
                childPosLong.toInt()
            } else {
                var p = propPos
                val cappedProps = numProps.coerceIn(0L, 64L).toInt()
                repeat(cappedProps) { p = skipProperty(p) }
                p.coerceAtMost(endInt)
            }

            while (childPos <= endInt - headerSize) {
                val next = readNode(childPos, depth + 1)
                if (next <= childPos) break
                childPos = next
            }
            if (nodeName == "Geometry") flushGeometry()
            return endInt
        }

        while (pos <= bytes.size - headerSize) {
            val next = readNode(pos, 0)
            if (next <= pos) break
            pos = next
        }
        flushGeometry()

        return RawGeometryPack(
            allVerts.toFloatArray(),
            allNorms.toFloatArray(),
            allUvs.toFloatArray(),
            allIndices.toIntArray(),
            meshCount = meshCount,
            boneCount = min(boneCount, 32),
            hadCompressionError = hadCompressionError
        )
    }

    private fun parseFbxAscii(bytes: ByteArray): RawGeometryPack {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val allVerts = ArrayList<Float>()
        val allNorms = ArrayList<Float>()
        val allUvs = ArrayList<Float>()
        val allIndices = ArrayList<Int>()
        var meshCount = 0

        val vertsRegex = Regex("""Vertices:\s*\*\d+\s*\{\s*a:\s*([^}]+)\}""", RegexOption.DOT_MATCHES_ALL)
        val polyRegex = Regex("""PolygonVertexIndex:\s*\*\d+\s*\{\s*a:\s*([^}]+)\}""", RegexOption.DOT_MATCHES_ALL)

        val vMatches = vertsRegex.findAll(text).toList()
        val pMatches = polyRegex.findAll(text).toList()

        // Pair each PolygonVertexIndex block with its nearest preceding Vertices block so multi-mesh FBX files
        // containing non-mesh Geometry (curves/shapes) never mismatch or drop secondary meshes.
        var lastUsedVertIdx = -1
        for (pMatch in pMatches) {
            val pStart = pMatch.range.first
            var chosenVertIdx = -1
            for (vi in (lastUsedVertIdx + 1) until vMatches.size) {
                if (vMatches[vi].range.last < pStart) {
                    chosenVertIdx = vi
                } else {
                    break
                }
            }
            if (chosenVertIdx < 0) continue
            lastUsedVertIdx = chosenVertIdx

            val nums = vMatches[chosenVertIdx].groupValues[1].split(',').mapNotNull { it.trim().toFloatOrNull() }
            val polys = pMatch.groupValues[1].split(',').mapNotNull { it.trim().toIntOrNull() }.toIntArray()
            val vc = nums.size / 3
            if (vc < 3 || polys.size < 3) continue

            val baseV = allVerts.size / 3
            val trisBefore = allIndices.size
            val addedTris = triangulateFbxPolygons(polys, vc, baseV, allIndices)
            if (addedTris <= 0) {
                while (allIndices.size > trisBefore) allIndices.removeAt(allIndices.lastIndex)
                continue
            }

            for (i in 0 until vc) {
                val x = nums[i * 3].let { if (it.isFinite()) it else 0f }
                val y = nums[i * 3 + 1].let { if (it.isFinite()) it else 0f }
                val z = nums[i * 3 + 2].let { if (it.isFinite()) it else 0f }
                allVerts.add(x); allVerts.add(y); allVerts.add(z)
                allNorms.add(0f); allNorms.add(0f); allNorms.add(0f)
                allUvs.add(0f); allUvs.add(0f)
            }
            meshCount++
        }
        val boneHits = Regex("LimbNode|Deformer").findAll(text).count()
        return RawGeometryPack(allVerts.toFloatArray(), allNorms.toFloatArray(), allUvs.toFloatArray(), allIndices.toIntArray(), meshCount, boneHits)
    }

    // -------------------------------------------------------------------------
    // Native .blend Reader (Header + GZIP unpack + BHead DNA block inspector)
    // -------------------------------------------------------------------------

    private fun parseBlend(fileName: String, rawBytes: ByteArray): ImportInspectionReport {
        // Blender compresses many .blend files with GZIP (0x1F 0x8B)
        val bytes = if (rawBytes.size >= 2 && rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte()) {
            runCatching {
                GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gzis ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val n = gzis.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > computeSafeImportLimitBytes()) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }.getOrElse { rawBytes }
        } else rawBytes

        if (bytes.size < 12 || String(bytes, 0, 7, Charsets.US_ASCII) != "BLENDER") {
            return ImportInspectionReport(
                fileName = fileName,
                format = "BLEND",
                supported = false,
                notes = listOf(
                    "Detected Zstandard-compressed or non-standard .blend file.",
                    "In Blender, save with 'Compress File' unchecked OR export as glTF 2.0 (.glb), .obj, or .fbx for full mesh & texture import."
                )
            )
        }

        val ptrSize = if (bytes[7].toInt().toChar() == '-') 8 else 4
        val littleEndian = bytes[8].toInt().toChar() == 'v'
        val blendVer = String(bytes, 9, 3, Charsets.US_ASCII)
        val verFormatted = "${blendVer.take(1)}.${blendVer.drop(1)}"
        val bb = ByteBuffer.wrap(bytes).order(if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        var pos = 12
        val bheadSize = if (ptrSize == 8) 24 else 20
        var meshBlocks = 0
        var objBlocks = 0
        var armBlocks = 0
        var matBlocks = 0
        var imgBlocks = 0

        while (pos + bheadSize <= bytes.size) {
            val code = String(bytes, pos, 4, Charsets.US_ASCII).trim('\u0000')
            val blockLen = bb.getInt(pos + 4)
            if (code == "ENDB" || blockLen < 0 || pos + bheadSize + blockLen > bytes.size) break
            when (code) {
                "ME" -> meshBlocks++
                "OB" -> objBlocks++
                "AR" -> armBlocks++
                "MA" -> matBlocks++
                "IM" -> imgBlocks++
            }
            pos += bheadSize + blockLen
        }

        val notes = listOf(
            "Inspected native Blender v$verFormatted file: $meshBlocks mesh(es), $objBlocks object(s), $armBlocks armature(s), $matBlocks material(s), $imgBlocks image(s).",
            "Native .blend files store Blender's internal C-struct memory dump and cannot be decoded losslessly outside Blender.",
            "In Blender, go to File -> Export -> glTF 2.0 (.glb) or Wavefront (.obj) to import your exact custom mesh, textures, and rig 1:1 into DraftRig 3D."
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "BLEND v$verFormatted",
            supported = false,
            meshCount = meshBlocks,
            vertexCount = 0,
            triangleCount = 0,
            materialCount = matBlocks,
            textureCount = imgBlocks,
            boneCount = armBlocks,
            notes = notes,
            importedNode = null
        )
    }

    // -------------------------------------------------------------------------
    // 3MF Parser (3D Manufacturing Format — ZIP container + 3D/3dmodel.model XML)
    // -------------------------------------------------------------------------

    private fun parse3mf(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val entryByteLimit = min(computeSafeImportLimitBytes(), 96 * 1024 * 1024)
        var primaryModelXml: ByteArray? = null
        var fallbackModelXml: ByteArray? = null

        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && !entry.name.startsWith("__MACOSX")) {
                        val normalizedPath = entry.name.replace('\\', '/').trimStart('/')
                        if (normalizedPath.equals("3D/3dmodel.model", ignoreCase = true)) {
                            primaryModelXml = readBoundedBytes(zis, entryByteLimit)
                            zis.closeEntry()
                            break
                        } else if (fallbackModelXml == null && normalizedPath.lowercase().endsWith(".model")) {
                            fallbackModelXml = readBoundedBytes(zis, entryByteLimit)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val xmlBytes = primaryModelXml ?: fallbackModelXml
            ?: return ImportInspectionReport(
                fileName = fileName,
                format = "3MF",
                supported = false,
                notes = listOf("3MF archive does not contain a valid 3D/3dmodel.model XML payload.")
            )
        return parse3mfModelXml(fileName, xmlBytes)
    }

    private fun parse3mfModelXml(fileName: String, xmlBytes: ByteArray): ImportInspectionReport {
        val outV = ArrayList<Float>(4096)
        val outN = ArrayList<Float>(4096)
        val outUv = ArrayList<Float>(2048)
        val outI = ArrayList<Int>(4096)
        var meshCount = 0
        var meshVertexBase = 0
        var meshVertexCount = 0
        var insideMesh = false

        val parsedOk = runCatching {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name.lowercase()) {
                            "mesh" -> {
                                insideMesh = true
                                meshVertexBase = outV.size / 3
                                meshVertexCount = 0
                                meshCount++
                            }
                            "vertex" -> if (insideMesh) {
                                val x = parser.getAttributeValue(null, "x")?.toFloatOrNull()
                                val y = parser.getAttributeValue(null, "y")?.toFloatOrNull()
                                val z = parser.getAttributeValue(null, "z")?.toFloatOrNull()
                                if (x != null && y != null && z != null) {
                                    outV.add(x); outV.add(y); outV.add(z)
                                    outN.add(0f); outN.add(1f); outN.add(0f)
                                    outUv.add(0f); outUv.add(0f)
                                    meshVertexCount++
                                }
                            }
                            "triangle" -> if (insideMesh) {
                                val v1 = parser.getAttributeValue(null, "v1")?.toIntOrNull()
                                val v2 = parser.getAttributeValue(null, "v2")?.toIntOrNull()
                                val v3 = parser.getAttributeValue(null, "v3")?.toIntOrNull()
                                if (v1 != null && v2 != null && v3 != null &&
                                    v1 in 0 until meshVertexCount &&
                                    v2 in 0 until meshVertexCount &&
                                    v3 in 0 until meshVertexCount
                                ) {
                                    outI.add(meshVertexBase + v1)
                                    outI.add(meshVertexBase + v2)
                                    outI.add(meshVertexBase + v3)
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("mesh", ignoreCase = true)) {
                            insideMesh = false
                        }
                    }
                }
                eventType = parser.next()
            }
            true
        }.getOrDefault(false)

        if (!parsedOk || outV.isEmpty() || outI.size < 3) {
            return ImportInspectionReport(
                fileName = fileName,
                format = "3MF",
                supported = false,
                notes = listOf("Unable to parse triangle geometry from 3MF XML model.")
            )
        }

        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        val mesh = MeshEditingOps.recomputeNormals(
            MeshData(normalizeAndGroundVertices(vArr), nArr, uvArr, iArr)
        )
        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported 3MF" }
        val node = SceneNode(
            name = cleanName,
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFF38BDF8),
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "3MF"
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "3MF",
            supported = true,
            meshCount = max(1, meshCount),
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            notes = buildList {
                add("Imported 3MF model (${max(1, meshCount)} mesh(es)) via offline XML parser.")
                if (decimated) add("Applied smooth LOD optimization for mobile GPU.")
            },
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // OFF Parser (Object File Format — OFF / COFF / NOFF / CNOFF)
    // -------------------------------------------------------------------------

    private fun parseOff(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val lines = ArrayList<String>(256)
        for (raw in text.lineSequence()) {
            val hash = raw.indexOf('#')
            val clean = (if (hash >= 0) raw.substring(0, hash) else raw).trim()
            if (clean.isNotEmpty()) lines.add(clean)
        }
        if (lines.isEmpty()) {
            return ImportInspectionReport(fileName, "OFF", false, notes = listOf("Empty OFF file."))
        }

        val firstParts = lines[0].split(WHITESPACE_REGEX)
        val header = firstParts[0].uppercase()
        if (header != "OFF" && header != "COFF" && header != "NOFF" && header != "CNOFF") {
            return ImportInspectionReport(
                fileName = fileName,
                format = "OFF",
                supported = false,
                notes = listOf("Invalid OFF header (expected OFF, COFF, NOFF, or CNOFF).")
            )
        }

        val countTokens: List<String>
        var lineIdx: Int
        if (firstParts.size >= 3) {
            countTokens = firstParts.drop(1)
            lineIdx = 1
        } else {
            if (lines.size < 2) {
                return ImportInspectionReport(fileName, "OFF", false, notes = listOf("Missing OFF vertex/face count line."))
            }
            countTokens = lines[1].split(WHITESPACE_REGEX)
            lineIdx = 2
        }

        val vertCount = countTokens.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 500_000) ?: 0
        val faceCount = countTokens.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0
        if (vertCount == 0) {
            return ImportInspectionReport(fileName, "OFF", false, notes = listOf("OFF file declares zero vertices."))
        }

        val outV = ArrayList<Float>(vertCount * 3)
        val outN = ArrayList<Float>(vertCount * 3)
        val outUv = ArrayList<Float>(vertCount * 2)
        val outI = ArrayList<Int>(max(faceCount * 3, 128))

        var readVerts = 0
        while (readVerts < vertCount && lineIdx < lines.size) {
            val parts = lines[lineIdx++].split(WHITESPACE_REGEX)
            if (parts.size < 3) continue
            val x = parts[0].toFloatOrNull() ?: 0f
            val y = parts[1].toFloatOrNull() ?: 0f
            val z = parts[2].toFloatOrNull() ?: 0f
            outV.add(x); outV.add(y); outV.add(z)
            outN.add(0f); outN.add(1f); outN.add(0f)
            outUv.add(0f); outUv.add(0f)
            readVerts++
        }

        val actualVerts = outV.size / 3
        var readFaces = 0
        while (readFaces < faceCount && lineIdx < lines.size) {
            val parts = lines[lineIdx++].split(WHITESPACE_REGEX)
            val polyN = parts.getOrNull(0)?.toIntOrNull() ?: 0
            if (polyN >= 3 && parts.size >= polyN + 1) {
                val v0 = parts[1].toIntOrNull() ?: -1
                if (v0 in 0 until actualVerts) {
                    for (k in 1 until polyN - 1) {
                        val v1 = parts[1 + k].toIntOrNull() ?: -1
                        val v2 = parts[2 + k].toIntOrNull() ?: -1
                        if (v1 in 0 until actualVerts && v2 in 0 until actualVerts) {
                            outI.add(v0); outI.add(v1); outI.add(v2)
                        }
                    }
                }
            }
            readFaces++
        }

        if (outV.isEmpty() || outI.size < 3) {
            return ImportInspectionReport(fileName, "OFF", false, notes = listOf("No valid faces found in OFF geometry."))
        }

        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        val mesh = MeshEditingOps.recomputeNormals(
            MeshData(normalizeAndGroundVertices(vArr), nArr, uvArr, iArr)
        )
        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported OFF" }
        val node = SceneNode(
            name = cleanName,
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFF818CF8),
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "OFF"
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "OFF",
            supported = true,
            meshCount = 1,
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            notes = buildList {
                add("Imported $header geometry with polygon fan-triangulation.")
                if (decimated) add("Applied smooth LOD optimization for mobile GPU.")
            },
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // PLY Parser (ASCII & Binary Little-Endian)
    // -------------------------------------------------------------------------

    private fun parsePly(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val headerProbe = String(bytes, 0, min(bytes.size, 4096), Charsets.US_ASCII)
        val endIdx = headerProbe.indexOf("end_header")
        if (endIdx < 0) {
            return ImportInspectionReport(fileName, "PLY", false, notes = listOf("Invalid PLY header."))
        }
        val headerEndPos = headerProbe.indexOf('\n', endIdx).let { if (it < 0) endIdx + 10 else it + 1 }
        val headerLines = headerProbe.substring(0, endIdx).lines()

        var isBinaryLe = false
        var vertCount = 0
        var faceCount = 0
        var inVertexElem = false
        var vertFloatProps = 0
        var hasColor = false

        for (raw in headerLines) {
            val l = raw.trim()
            if (l.startsWith("format binary_little_endian")) isBinaryLe = true
            else if (l.startsWith("element vertex")) {
                vertCount = l.split(Regex("\\s+")).getOrNull(2)?.toIntOrNull() ?: 0
                inVertexElem = true
            } else if (l.startsWith("element face")) {
                faceCount = l.split(Regex("\\s+")).getOrNull(2)?.toIntOrNull() ?: 0
                inVertexElem = false
            } else if (l.startsWith("element ")) {
                inVertexElem = false
            } else if (inVertexElem && l.startsWith("property")) {
                if (l.contains("red") || l.contains(" r")) hasColor = true
                vertFloatProps++
            }
        }

        vertCount = vertCount.coerceIn(0, 500_000)
        faceCount = faceCount.coerceIn(0, 1_000_000)
        if (vertCount == 0) {
            return ImportInspectionReport(fileName, "PLY", false, notes = listOf("No vertices declared in PLY header."))
        }

        val outV = ArrayList<Float>(vertCount * 3)
        val outN = ArrayList<Float>(vertCount * 3)
        val outUv = ArrayList<Float>(vertCount * 2)
        val outI = ArrayList<Int>(faceCount * 3)

        if (!isBinaryLe) {
            val reader = BufferedReader(InputStreamReader(ByteArrayInputStream(bytes, headerEndPos, bytes.size - headerEndPos)))
            for (i in 0 until vertCount) {
                val line = reader.readLine()?.trim() ?: break
                val p = line.split(Regex("\\s+"))
                outV.add(p.getOrNull(0)?.toFloatOrNull() ?: 0f)
                outV.add(p.getOrNull(1)?.toFloatOrNull() ?: 0f)
                outV.add(p.getOrNull(2)?.toFloatOrNull() ?: 0f)
                outN.add(0f); outN.add(0f); outN.add(0f)
                outUv.add(0f); outUv.add(0f)
            }
            val actualVc = outV.size / 3
            for (f in 0 until faceCount) {
                val line = reader.readLine()?.trim() ?: break
                val p = line.split(Regex("\\s+"))
                val n = p.getOrNull(0)?.toIntOrNull() ?: continue
                if (n >= 3 && p.size > n) {
                    val i0 = p[1].toIntOrNull() ?: continue
                    if (i0 !in 0 until actualVc) continue
                    for (k in 2 until n) {
                        val i1 = p[k].toIntOrNull() ?: continue
                        val i2 = p[k + 1].toIntOrNull() ?: continue
                        if (i1 in 0 until actualVc && i2 in 0 until actualVc) {
                            outI.add(i0); outI.add(i1); outI.add(i2)
                        }
                    }
                }
            }
        } else {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var pos = headerEndPos
            val stride = if (hasColor) 15 else max(12, vertFloatProps * 4)
            for (i in 0 until vertCount) {
                if (pos + 12 > bytes.size) break
                outV.add(bb.getFloat(pos)); outV.add(bb.getFloat(pos + 4)); outV.add(bb.getFloat(pos + 8))
                outN.add(0f); outN.add(0f); outN.add(0f)
                outUv.add(0f); outUv.add(0f)
                pos += stride
            }
            val actualVc = outV.size / 3
            for (f in 0 until faceCount) {
                if (pos >= bytes.size) break
                val n = bytes[pos++].toInt() and 0xFF
                if (n < 3 || pos + n * 4 > bytes.size) break
                val idxArr = IntArray(n) { bb.getInt(pos + it * 4) }
                pos += n * 4
                for (k in 1 until n - 1) {
                    val a = idxArr[0]; val b = idxArr[k]; val c = idxArr[k + 1]
                    if (a in 0 until actualVc && b in 0 until actualVc && c in 0 until actualVc) {
                        outI.add(a); outI.add(b); outI.add(c)
                    }
                }
            }
        }

        if (outV.isEmpty() || outI.isEmpty()) {
            return ImportInspectionReport(fileName, "PLY", false, notes = listOf("No triangle faces found in PLY file."))
        }
        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        val mesh = MeshEditingOps.recomputeNormals(MeshData(normalizeAndGroundVertices(vArr), nArr, uvArr, iArr))
        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported PLY" }
        val node = SceneNode(
            name = cleanName,
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFF94A3B8),
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "PLY"
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "PLY",
            supported = true,
            meshCount = 1,
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            notes = buildList {
                add("Stanford PLY geometry imported and grounded.")
                if (decimated) add("Applied LOD optimization for 60 FPS viewport smoothness.")
            },
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // Collada (.dae) XML Mesh & Skeleton Parser
    // -------------------------------------------------------------------------

    private fun parseDae(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val text = String(bytes, Charsets.UTF_8)
        val floatArrays = HashMap<String, FloatArray>()
        val faRegex = Regex("""<float_array[^>]*id="([^"]+)"[^>]*>([^<]+)</float_array>""", RegexOption.DOT_MATCHES_ALL)
        for (m in faRegex.findAll(text)) {
            val id = m.groupValues[1]
            val vals = m.groupValues[2].trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }.toFloatArray()
            floatArrays[id] = vals
        }

        // Pick position float arrays (usually containing "position")
        val posEntry = floatArrays.entries.firstOrNull { it.key.lowercase().contains("position") }
            ?: floatArrays.entries.maxByOrNull { it.value.size }
            ?: return ImportInspectionReport(fileName, "DAE", false, notes = listOf("No geometry float_array found in Collada .dae file."))

        val rawPos = posEntry.value
        val vc = rawPos.size / 3
        if (vc < 3) {
            return ImportInspectionReport(fileName, "DAE", false, notes = listOf("Collada .dae mesh contains fewer than 3 vertices."))
        }
        val outV = ArrayList<Float>(rawPos.size)
        val outN = ArrayList<Float>(rawPos.size)
        val outUv = ArrayList<Float>(vc * 2)
        for (i in 0 until vc) {
            outV.add(rawPos[i * 3]); outV.add(rawPos[i * 3 + 1]); outV.add(rawPos[i * 3 + 2])
            outN.add(0f); outN.add(0f); outN.add(0f)
            outUv.add(0f); outUv.add(0f)
        }

        val outI = ArrayList<Int>()
        val triBlock = Regex("""<(triangles|polylist)[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL).find(text)
        if (triBlock != null) {
            val inner = triBlock.groupValues[2]
            val inputCount = Regex("""<input\s+[^>]*offset="(\d+)"""").findAll(inner)
                .mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()?.plus(1) ?: 1
            val pMatch = Regex("""<p>([^<]+)</p>""", RegexOption.DOT_MATCHES_ALL).find(inner)
            val pInts = pMatch?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() }.orEmpty()
            val vcountMatch = Regex("""<vcount>([^<]+)</vcount>""", RegexOption.DOT_MATCHES_ALL).find(inner)
            if (vcountMatch != null) {
                val counts = vcountMatch.groupValues[1].trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
                var cursor = 0
                for (c in counts) {
                    if (cursor + c * inputCount > pInts.size) break
                    val poly = IntArray(c) { k -> pInts[cursor + k * inputCount].coerceIn(0, vc - 1) }
                    cursor += c * inputCount
                    for (t in 1 until c - 1) {
                        outI.add(poly[0]); outI.add(poly[t]); outI.add(poly[t + 1])
                    }
                }
            } else {
                var cursor = 0
                while (cursor + 3 * inputCount <= pInts.size) {
                    outI.add(pInts[cursor].coerceIn(0, vc - 1))
                    outI.add(pInts[cursor + inputCount].coerceIn(0, vc - 1))
                    outI.add(pInts[cursor + 2 * inputCount].coerceIn(0, vc - 1))
                    cursor += 3 * inputCount
                }
            }
        }
        if (outI.isEmpty() && vc >= 3) {
            for (i in 0 until (vc / 3) * 3) outI.add(i)
        }

        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        var mesh = MeshEditingOps.recomputeNormals(MeshData(normalizeAndGroundVertices(vArr), nArr, uvArr, iArr))
        val hasJoints = text.contains("type=\"JOINT\"", ignoreCase = true) || isHumanoidAspect(mesh)
        val skeleton = if (hasJoints) CharacterMeshBuilder.createDefaultHumanoidSkeleton(1.0f) else null
        if (skeleton != null) mesh = MeshEditingOps.autoBindMeshToSkeleton(mesh, skeleton)

        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported Collada" }
        val node = SceneNode(
            name = cleanName,
            nodeType = if (skeleton != null) NodeType.CHARACTER else NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFFCBD5E1),
            skeleton = skeleton,
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "DAE"
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "DAE",
            supported = true,
            meshCount = 1,
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            boneCount = skeleton?.bones?.size ?: 0,
            notes = buildList {
                add("Collada (.dae) geometry parsed offline.")
                if (skeleton != null) add("Auto-bound 11-bone IK humanoid rig.")
                if (decimated) add("Applied smooth mobile LOD cap for lag-free playback.")
            },
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // GLB / GLTF 2.0 Streaming Parser (Off-Heap Direct Buffer up to 150 MB)
    // -------------------------------------------------------------------------

    private fun readFully(stream: InputStream, dest: ByteArray, len: Int): Int {
        var off = 0
        while (off < len) {
            val n = stream.read(dest, off, len - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    private fun readIntoByteBuffer(stream: InputStream, chunkLen: Int): ByteBuffer? {
        val bb = try {
            ByteBuffer.allocateDirect(chunkLen).order(ByteOrder.LITTLE_ENDIAN)
        } catch (_: OutOfMemoryError) {
            try {
                ByteBuffer.allocate(chunkLen).order(ByteOrder.LITTLE_ENDIAN)
            } catch (_: OutOfMemoryError) {
                return null
            }
        }
        val scratch = ByteArray(65_536)
        var remaining = chunkLen
        while (remaining > 0) {
            val toRead = min(scratch.size, remaining)
            val n = stream.read(scratch, 0, toRead)
            if (n <= 0) break
            bb.put(scratch, 0, n)
            remaining -= n
        }
        bb.flip()
        return bb
    }

    /**
     * Streams a `.glb` / `.vrm` directly from [stream] without duplicating the entire file
     * into a JVM `ByteArray`. The BIN payload is streamed into an off-heap `DirectByteBuffer`
     * so 60–150 MB assets stay well under JVM heap limits on 3–4 GB RAM phones.
     */
    fun parseGlbFromStream(
        context: Context?,
        fileName: String,
        stream: InputStream,
        limitBytes: Int = computeSafeImportLimitBytes(),
        forceVrm: Boolean = false
    ): ImportInspectionReport {
        val defaultFmt = if (forceVrm) "VRM" else "GLB"
        val hdr = ByteArray(12)
        if (readFully(stream, hdr, 12) < 12) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt file is truncated or corrupt."))
        }
        val hbb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val magic = hbb.int
        if (magic != 0x46546C67) { // 'glTF'
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("Invalid GLB magic header."))
        }
        val version = hbb.int
        val totalLen = hbb.int
        if (version != 2) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("Only glTF 2.0 binary (.glb/.vrm) is supported (found v$version)."))
        }
        if (totalLen > limitBytes) {
            val limitMb = limitBytes / (1024 * 1024)
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("File exceeds $limitMb MB mobile import limit."))
        }

        var jsonText: String? = null
        var binBuffer: ByteBuffer? = null
        var bytesConsumed = 12L
        val chunkHdr = ByteArray(8)

        while (readFully(stream, chunkHdr, 8) == 8) {
            bytesConsumed += 8L
            val cbb = ByteBuffer.wrap(chunkHdr).order(ByteOrder.LITTLE_ENDIAN)
            val chunkLen = cbb.int
            val chunkType = cbb.int
            if (chunkLen < 0 || bytesConsumed + chunkLen > limitBytes.toLong()) break
            when (chunkType) {
                0x4E4F534A -> {
                    val jsonBytes = ByteArray(chunkLen)
                    val got = readFully(stream, jsonBytes, chunkLen)
                    bytesConsumed += got
                    jsonText = String(jsonBytes, 0, got, Charsets.UTF_8)
                }
                0x004E4942 -> {
                    val bb = readIntoByteBuffer(stream, chunkLen)
                    if (bb == null) {
                        return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("Insufficient memory to load binary mesh buffer."))
                    }
                    bytesConsumed += bb.limit()
                    binBuffer = bb
                }
                else -> {
                    var left = chunkLen.toLong()
                    while (left > 0) {
                        val skipped = stream.skip(left)
                        if (skipped <= 0) break
                        left -= skipped
                        bytesConsumed += skipped
                    }
                }
            }
        }
        if (jsonText == null) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt contains no JSON scene chunk."))
        }
        val root = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt JSON scene chunk is malformed."))
        val extObj = root.optJSONObject("extensions")
        val isVrm = forceVrm || (extObj != null && (extObj.has("VRM") || extObj.has("VRMC_vrm")))
        val resolvedFormat = if (isVrm) "VRM" else "GLB"
        val buffers = resolveGltfBuffers(root, glbBinBuffer = binBuffer, externalFiles = emptyMap())
        return buildFromGltf(context, fileName, resolvedFormat, root, buffers, emptyMap(), isVrm = isVrm)
    }

    private fun parseGlb(
        context: Context?,
        fileName: String,
        bytes: ByteArray,
        forceVrm: Boolean = false
    ): ImportInspectionReport {
        val defaultFmt = if (forceVrm) "VRM" else "GLB"
        if (bytes.size < 20) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt file is truncated or corrupt."))
        }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        if (magic != 0x46546C67) { // 'glTF'
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("Invalid GLB magic header."))
        }
        val version = bb.int
        bb.int // total length
        if (version != 2) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("Only glTF 2.0 binary (.glb/.vrm) is supported (found v$version)."))
        }

        var jsonText: String? = null
        var binSlice: ByteBuffer? = null

        while (bb.remaining() >= 8) {
            val chunkLen = bb.int
            val chunkType = bb.int
            if (chunkLen < 0 || chunkLen > bb.remaining()) break
            val chunkStart = bb.position()
            when (chunkType) {
                0x4E4F534A -> jsonText = String(bytes, chunkStart, chunkLen, Charsets.UTF_8)
                0x004E4942 -> {
                    // Zero-copy slice into existing bytes array (avoids 2x RAM duplication)
                    binSlice = ByteBuffer.wrap(bytes, chunkStart, chunkLen).slice().order(ByteOrder.LITTLE_ENDIAN)
                }
            }
            bb.position(chunkStart + chunkLen)
        }
        if (jsonText == null) {
            return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt contains no JSON scene chunk."))
        }
        val root = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: return ImportInspectionReport(fileName, defaultFmt, false, notes = listOf("$defaultFmt JSON scene chunk is malformed."))
        val extObj = root.optJSONObject("extensions")
        val isVrm = forceVrm || (extObj != null && (extObj.has("VRM") || extObj.has("VRMC_vrm")))
        val resolvedFormat = if (isVrm) "VRM" else "GLB"
        val buffers = resolveGltfBuffers(root, glbBinBuffer = binSlice, externalFiles = emptyMap())
        return buildFromGltf(context, fileName, resolvedFormat, root, buffers, emptyMap(), isVrm = isVrm)
    }

    private fun parseGltfJson(
        context: Context?,
        fileName: String,
        bytes: ByteArray,
        externalFiles: Map<String, ByteArray> = emptyMap()
    ): ImportInspectionReport {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return ImportInspectionReport(fileName, "GLTF", false, notes = listOf("Invalid glTF JSON file."))
        val extObj = root.optJSONObject("extensions")
        val isVrm = extObj != null && (extObj.has("VRM") || extObj.has("VRMC_vrm"))
        val buffers = resolveGltfBuffers(root, glbBinBuffer = null, externalFiles = externalFiles)
        return buildFromGltf(context, fileName, if (isVrm) "VRM" else "GLTF", root, buffers, externalFiles, isVrm = isVrm)
    }

    private fun resolveExternalFile(uri: String, externalFiles: Map<String, ByteArray>): ByteArray? {
        if (uri.isBlank() || externalFiles.isEmpty()) return null
        val decoded = runCatching { URLDecoder.decode(uri, "UTF-8") }.getOrElse { uri }
        val normalized = decoded.replace('\\', '/').trim().removePrefix("./").trimStart('/')
        externalFiles[normalized]?.let { return it }
        externalFiles[normalized.lowercase()]?.let { return it }
        val base = normalized.substringAfterLast('/')
        externalFiles[base]?.let { return it }
        return externalFiles[base.lowercase()]
    }

    private fun resolveGltfBuffers(
        root: JSONObject,
        glbBinBuffer: ByteBuffer?,
        externalFiles: Map<String, ByteArray>
    ): List<ByteBuffer> {
        val emptyBuf = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN)
        val buffersJson = root.optJSONArray("buffers")
        if (buffersJson == null || buffersJson.length() == 0) {
            return if (glbBinBuffer != null) listOf(glbBinBuffer) else emptyList()
        }
        val out = ArrayList<ByteBuffer>(buffersJson.length())
        for (i in 0 until buffersJson.length()) {
            val bufObj = buffersJson.optJSONObject(i)
            val uri = bufObj?.optString("uri", "")?.trim() ?: ""
            val resolved: ByteBuffer = when {
                uri.isEmpty() && i == 0 && glbBinBuffer != null -> glbBinBuffer
                uri.startsWith("data:", ignoreCase = true) && uri.contains(",") -> {
                    val b64 = uri.substringAfter(",")
                    val decoded = runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }
                        .getOrElse { ByteArray(0) }
                    ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN)
                }
                uri.isNotEmpty() -> {
                    val extBytes = resolveExternalFile(uri, externalFiles) ?: ByteArray(0)
                    ByteBuffer.wrap(extBytes).order(ByteOrder.LITTLE_ENDIAN)
                }
                else -> emptyBuf
            }
            out.add(resolved)
        }
        return out
    }

    private fun computeGltfNodeLocalMatrix(nodeObj: JSONObject): FloatArray {
        val matArr = nodeObj.optJSONArray("matrix")
        if (matArr != null && matArr.length() >= 16) {
            return FloatArray(16) { idx -> matArr.optDouble(idx, if (idx % 5 == 0) 1.0 else 0.0).toFloat() }
        }
        val tArr = nodeObj.optJSONArray("translation")
        val tx = if (tArr != null && tArr.length() >= 3) tArr.optDouble(0, 0.0).toFloat() else 0f
        val ty = if (tArr != null && tArr.length() >= 3) tArr.optDouble(1, 0.0).toFloat() else 0f
        val tz = if (tArr != null && tArr.length() >= 3) tArr.optDouble(2, 0.0).toFloat() else 0f

        val rArr = nodeObj.optJSONArray("rotation")
        var qx = if (rArr != null && rArr.length() >= 4) rArr.optDouble(0, 0.0).toFloat() else 0f
        var qy = if (rArr != null && rArr.length() >= 4) rArr.optDouble(1, 0.0).toFloat() else 0f
        var qz = if (rArr != null && rArr.length() >= 4) rArr.optDouble(2, 0.0).toFloat() else 0f
        var qw = if (rArr != null && rArr.length() >= 4) rArr.optDouble(3, 1.0).toFloat() else 1f
        val qLen = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (qLen > 1e-6f) {
            qx /= qLen; qy /= qLen; qz /= qLen; qw /= qLen
        } else {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
        }

        val sArr = nodeObj.optJSONArray("scale")
        val sx = if (sArr != null && sArr.length() >= 3) sArr.optDouble(0, 1.0).toFloat() else 1f
        val sy = if (sArr != null && sArr.length() >= 3) sArr.optDouble(1, 1.0).toFloat() else 1f
        val sz = if (sArr != null && sArr.length() >= 3) sArr.optDouble(2, 1.0).toFloat() else 1f

        val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
        val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
        val wx = qw * qx; val wy = qw * qy; val wz = qw * qz

        val r00 = 1f - 2f * (yy + zz)
        val r01 = 2f * (xy - wz)
        val r02 = 2f * (xz + wy)
        val r10 = 2f * (xy + wz)
        val r11 = 1f - 2f * (xx + zz)
        val r12 = 2f * (yz - wx)
        val r20 = 2f * (xz - wy)
        val r21 = 2f * (yz + wx)
        val r22 = 1f - 2f * (xx + yy)

        // Column-major 4x4: T * R * S
        return floatArrayOf(
            r00 * sx, r10 * sx, r20 * sx, 0f,
            r01 * sy, r11 * sy, r21 * sy, 0f,
            r02 * sz, r12 * sz, r22 * sz, 0f,
            tx, ty, tz, 1f
        )
    }

    private fun collectGltfMeshInstances(root: JSONObject, meshCount: Int): List<Pair<Int, FloatArray>> {
        val nodesJson = root.optJSONArray("nodes")
        if (nodesJson == null || nodesJson.length() == 0) {
            return List(meshCount) { it to Math3D.identity() }
        }
        val nodeCount = nodesJson.length()
        val localMats = Array(nodeCount) { idx ->
            nodesJson.optJSONObject(idx)?.let { computeGltfNodeLocalMatrix(it) } ?: Math3D.identity()
        }

        val roots = ArrayList<Int>()
        val scenesJson = root.optJSONArray("scenes")
        if (scenesJson != null && scenesJson.length() > 0) {
            val defaultScene = root.optInt("scene", 0).coerceIn(0, scenesJson.length() - 1)
            val sceneNodes = scenesJson.optJSONObject(defaultScene)?.optJSONArray("nodes")
            if (sceneNodes != null) {
                for (i in 0 until sceneNodes.length()) {
                    val idx = sceneNodes.optInt(i, -1)
                    if (idx in 0 until nodeCount) roots.add(idx)
                }
            }
        }
        if (roots.isEmpty()) {
            val childSet = HashSet<Int>()
            for (n in 0 until nodeCount) {
                val ch = nodesJson.optJSONObject(n)?.optJSONArray("children") ?: continue
                for (c in 0 until ch.length()) childSet.add(ch.optInt(c, -1))
            }
            for (n in 0 until nodeCount) {
                if (n !in childSet) roots.add(n)
            }
        }

        val instances = ArrayList<Pair<Int, FloatArray>>()
        val visiting = HashSet<Int>()

        fun visit(nodeIdx: Int, parentWorld: FloatArray) {
            if (nodeIdx !in 0 until nodeCount || !visiting.add(nodeIdx)) return
            val world = Math3D.multiply(parentWorld, localMats[nodeIdx])
            val nodeObj = nodesJson.optJSONObject(nodeIdx)
            val meshIdx = nodeObj?.optInt("mesh", -1) ?: -1
            if (meshIdx in 0 until meshCount) {
                instances.add(meshIdx to world)
            }
            val children = nodeObj?.optJSONArray("children")
            if (children != null) {
                for (c in 0 until children.length()) {
                    visit(children.optInt(c, -1), world)
                }
            }
            visiting.remove(nodeIdx)
        }

        val identity = Math3D.identity()
        for (r in roots) visit(r, identity)

        return if (instances.isNotEmpty()) instances else List(meshCount) { it to Math3D.identity() }
    }

    private fun buildFromGltf(
        context: Context?,
        fileName: String,
        format: String,
        root: JSONObject,
        buffers: List<ByteBuffer>,
        externalFiles: Map<String, ByteArray> = emptyMap(),
        isVrm: Boolean = false
    ): ImportInspectionReport {
        val notes = mutableListOf<String>()
        if (isVrm) {
            notes += "VRoid / VRM humanoid avatar detected and imported via glTF 2.0 pipeline."
        }
        val accessors = root.optJSONArray("accessors")
        val bufferViews = root.optJSONArray("bufferViews")
        val meshesJson = root.optJSONArray("meshes")
        val materialsJson = root.optJSONArray("materials")
        val texturesJson = root.optJSONArray("textures")
        val nodesJson = root.optJSONArray("nodes")
        val skinsJson = root.optJSONArray("skins")
        val imagesJson = root.optJSONArray("images")
        val animationsJson = root.optJSONArray("animations")

        fun jsonArrayContains(arr: org.json.JSONArray?, needle: String): Boolean {
            if (arr == null) return false
            for (i in 0 until arr.length()) {
                if (arr.optString(i) == needle) return true
            }
            return false
        }
        val dracoKey = "KHR_draco_mesh_compression"
        var hasDracoMarker = jsonArrayContains(root.optJSONArray("extensionsRequired"), dracoKey) ||
            jsonArrayContains(root.optJSONArray("extensionsUsed"), dracoKey)
        if (!hasDracoMarker && meshesJson != null) {
            outer@ for (m in 0 until meshesJson.length()) {
                val prims = meshesJson.optJSONObject(m)?.optJSONArray("primitives") ?: continue
                for (p in 0 until prims.length()) {
                    if (prims.optJSONObject(p)?.optJSONObject("extensions")?.has(dracoKey) == true) {
                        hasDracoMarker = true
                        break@outer
                    }
                }
            }
        }

        if (meshesJson == null || meshesJson.length() == 0 || accessors == null) {
            if (hasDracoMarker) {
                return ImportInspectionReport(
                    fileName = fileName,
                    format = format,
                    supported = false,
                    notes = listOf("This glTF/GLB uses Draco mesh compression. Re-export from Blender with Draco disabled (or convert to uncompressed .glb/.obj) to import offline.")
                )
            }
            return ImportInspectionReport(fileName, format, false, notes = listOf("No geometry meshes found inside $format file."))
        }
        if (bufferViews == null) {
            if (hasDracoMarker) {
                return ImportInspectionReport(
                    fileName = fileName,
                    format = format,
                    supported = false,
                    notes = listOf("This glTF/GLB uses Draco mesh compression. Re-export from Blender with Draco disabled (or convert to uncompressed .glb/.obj) to import offline.")
                )
            }
            return ImportInspectionReport(fileName, format, false, notes = listOf("No bufferViews found inside $format file."))
        }
        if (buffers.all { it.limit() == 0 }) {
            if (hasDracoMarker) {
                return ImportInspectionReport(
                    fileName = fileName,
                    format = format,
                    supported = false,
                    notes = listOf("This glTF/GLB uses Draco mesh compression. Re-export from Blender with Draco disabled (or convert to uncompressed .glb/.obj) to import offline.")
                )
            }
            return ImportInspectionReport(
                fileName,
                format,
                false,
                notes = listOf("External .bin buffer referenced by .gltf cannot be read via single-file pick. Export as self-contained .glb or zip the folder.")
            )
        }

        fun readAccessorFloats(accessorIndex: Int, components: Int): FloatArray? {
            if (accessorIndex < 0 || accessorIndex >= accessors.length()) return null
            val acc = accessors.optJSONObject(accessorIndex) ?: return null
            val bvIdx = acc.optInt("bufferView", -1)
            if (bvIdx < 0 || bvIdx >= bufferViews.length()) return null
            val bv = bufferViews.optJSONObject(bvIdx) ?: return null
            val bufIdx = bv.optInt("buffer", 0)
            val bb = buffers.getOrNull(bufIdx) ?: return null
            val bufLimit = bb.limit()
            if (bufLimit == 0) return null
            val offset = (bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)).coerceAtLeast(0)
            val count = acc.optInt("count", 0).coerceAtLeast(0)
            val compType = acc.optInt("componentType", 5126)
            val compBytes = when (compType) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
            val naturalStride = components * compBytes
            val rawStride = bv.optInt("byteStride", 0)
            val stride = if (rawStride >= naturalStride) rawStride else naturalStride
            val out = FloatArray(count * components)
            for (i in 0 until count) {
                val base = offset + i * stride
                for (c in 0 until components) {
                    val pos = base + c * compBytes
                    if (pos < 0 || pos >= bufLimit) continue
                    out[i * components + c] = when (compType) {
                        5126 -> if (pos + 4 <= bufLimit) bb.getFloat(pos) else 0f
                        5120 -> (bb.get(pos).toInt() / 127f).coerceIn(-1f, 1f)
                        5121 -> (bb.get(pos).toInt() and 0xFF) / 255f
                        5122 -> if (pos + 2 <= bufLimit) (bb.getShort(pos).toInt() / 32767f).coerceIn(-1f, 1f) else 0f
                        5123 -> if (pos + 2 <= bufLimit) (bb.getShort(pos).toInt() and 0xFFFF) / 65535f else 0f
                        else -> 0f
                    }
                }
            }
            return out
        }

        fun readAccessorInts(accessorIndex: Int, components: Int = 1): IntArray? {
            if (accessorIndex < 0 || accessorIndex >= accessors.length()) return null
            val acc = accessors.optJSONObject(accessorIndex) ?: return null
            val bvIdx = acc.optInt("bufferView", -1)
            if (bvIdx < 0 || bvIdx >= bufferViews.length()) return null
            val bv = bufferViews.optJSONObject(bvIdx) ?: return null
            val bufIdx = bv.optInt("buffer", 0)
            val bb = buffers.getOrNull(bufIdx) ?: return null
            val bufLimit = bb.limit()
            if (bufLimit == 0) return null
            val offset = (bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)).coerceAtLeast(0)
            val count = acc.optInt("count", 0).coerceAtLeast(0)
            val compType = acc.optInt("componentType", 5123)
            val compBytes = when (compType) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
            val naturalStride = components * compBytes
            val rawStride = bv.optInt("byteStride", 0)
            val stride = if (rawStride >= naturalStride) rawStride else naturalStride
            val out = IntArray(count * components)
            for (i in 0 until count) {
                val base = offset + i * stride
                for (c in 0 until components) {
                    val pos = base + c * compBytes
                    if (pos < 0 || pos + compBytes > bufLimit) continue
                    out[i * components + c] = when (compType) {
                        5121 -> bb.get(pos).toInt() and 0xFF
                        5123 -> bb.getShort(pos).toInt() and 0xFFFF
                        5125 -> bb.getInt(pos)
                        else -> 0
                    }
                }
            }
            return out
        }

        fun readBufferViewSlice(bufferViewIndex: Int): ByteArray? {
            if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.length()) return null
            val bv = bufferViews.optJSONObject(bufferViewIndex) ?: return null
            val bufIdx = bv.optInt("buffer", 0)
            val bb = buffers.getOrNull(bufIdx) ?: return null
            val byteOffset = bv.optInt("byteOffset", 0)
            val byteLength = bv.optInt("byteLength", 0)
            if (byteOffset < 0 || byteLength <= 0 || byteOffset + byteLength > bb.limit()) return null
            val dup = bb.duplicate()
            dup.position(byteOffset)
            val out = ByteArray(byteLength)
            dup.get(out)
            return out
        }

        val allVerts = FloatGrowBuf(16_384)
        val allNorms = FloatGrowBuf(16_384)
        val allUvs = FloatGrowBuf(8_192)
        val allIndices = IntGrowBuf(16_384)
        val allJIdx = IntGrowBuf(16_384)
        val allJWgt = FloatGrowBuf(16_384)
        var importedPrimitives = 0
        var dracoDecodedPrimitives = 0
        var dracoSkippedPrimitives = 0

        val meshInstances = collectGltfMeshInstances(root, meshesJson.length())
        for ((meshIdx, worldMat) in meshInstances) {
            val meshObj = meshesJson.optJSONObject(meshIdx) ?: continue
            val prims = meshObj.optJSONArray("primitives") ?: continue
            val isIdentity = worldMat[0] == 1f && worldMat[5] == 1f && worldMat[10] == 1f && worldMat[15] == 1f &&
                worldMat[1] == 0f && worldMat[2] == 0f && worldMat[3] == 0f &&
                worldMat[4] == 0f && worldMat[6] == 0f && worldMat[7] == 0f &&
                worldMat[8] == 0f && worldMat[9] == 0f && worldMat[11] == 0f &&
                worldMat[12] == 0f && worldMat[13] == 0f && worldMat[14] == 0f

            for (p in 0 until prims.length()) {
                val prim = prims.optJSONObject(p) ?: continue
                val dracoExt = prim.optJSONObject("extensions")?.optJSONObject(dracoKey)
                val primHasDraco = dracoExt != null
                val attrs = prim.optJSONObject("attributes")

                var positions: FloatArray? = null
                var normals: FloatArray? = null
                var uvs: FloatArray? = null
                var joints: IntArray? = null
                var weights: FloatArray? = null
                var rawIndices: IntArray? = null

                if (dracoExt != null) {
                    val dracoBvIdx = dracoExt.optInt("bufferView", -1)
                    val dracoSlice = readBufferViewSlice(dracoBvIdx)
                    val dracoAttrs = dracoExt.optJSONObject("attributes")
                    val decoded = if (dracoSlice != null) {
                        NativeDracoBridge.decodeDracoMesh(
                            dracoBytes = dracoSlice,
                            posUniqueId = dracoAttrs?.optInt("POSITION", -1) ?: -1,
                            normUniqueId = dracoAttrs?.optInt("NORMAL", -1) ?: -1,
                            uvUniqueId = dracoAttrs?.optInt("TEXCOORD_0", -1) ?: -1,
                            jointsUniqueId = dracoAttrs?.optInt("JOINTS_0", -1) ?: -1,
                            weightsUniqueId = dracoAttrs?.optInt("WEIGHTS_0", -1) ?: -1
                        )
                    } else {
                        null
                    }
                    if (decoded != null && decoded.positions.size >= 9 && decoded.indices.size >= 3) {
                        positions = decoded.positions
                        normals = decoded.normals
                        uvs = decoded.uvs
                        joints = decoded.jointIndices
                        weights = decoded.jointWeights
                        rawIndices = decoded.indices
                        dracoDecodedPrimitives++
                    }
                }

                if (positions == null && attrs != null) {
                    val posIdx = attrs.optInt("POSITION", -1)
                    positions = readAccessorFloats(posIdx, 3)
                    if (positions != null) {
                        normals = readAccessorFloats(attrs.optInt("NORMAL", -1), 3)
                        uvs = readAccessorFloats(attrs.optInt("TEXCOORD_0", -1), 2)
                        joints = readAccessorInts(attrs.optInt("JOINTS_0", -1), 4)
                        weights = readAccessorFloats(attrs.optInt("WEIGHTS_0", -1), 4)
                        rawIndices = readAccessorInts(prim.optInt("indices", -1), 1)
                    }
                }

                if (positions == null) {
                    if (primHasDraco) dracoSkippedPrimitives++
                    continue
                }
                val vc = positions.size / 3
                if (vc == 0) continue
                val resolvedNormals = normals ?: FloatArray(vc * 3)
                val resolvedUvs = uvs ?: FloatArray(vc * 2)
                val resolvedJoints = joints ?: IntArray(vc * 4)
                val resolvedWeights = weights ?: FloatArray(vc * 4) { idx -> if (idx % 4 == 0) 1f else 0f }
                val resolvedIndices = rawIndices ?: IntArray(vc) { it }

                val baseV = allVerts.size / 3
                if (isIdentity) {
                    allVerts.addAll(positions)
                    for (i in 0 until vc * 3) allNorms.add(resolvedNormals.getOrElse(i) { 0f })
                } else {
                    val m0 = worldMat[0]; val m1 = worldMat[1]; val m2 = worldMat[2]
                    val m4 = worldMat[4]; val m5 = worldMat[5]; val m6 = worldMat[6]
                    val m8 = worldMat[8]; val m9 = worldMat[9]; val m10 = worldMat[10]
                    val m12 = worldMat[12]; val m13 = worldMat[13]; val m14 = worldMat[14]
                    for (i in 0 until vc) {
                        val px = positions[i * 3]
                        val py = positions[i * 3 + 1]
                        val pz = positions[i * 3 + 2]
                        allVerts.add(m0 * px + m4 * py + m8 * pz + m12)
                        allVerts.add(m1 * px + m5 * py + m9 * pz + m13)
                        allVerts.add(m2 * px + m6 * py + m10 * pz + m14)

                        val nx = resolvedNormals.getOrElse(i * 3) { 0f }
                        val ny = resolvedNormals.getOrElse(i * 3 + 1) { 0f }
                        val nz = resolvedNormals.getOrElse(i * 3 + 2) { 0f }
                        if (nx != 0f || ny != 0f || nz != 0f) {
                            val tnx = m0 * nx + m4 * ny + m8 * nz
                            val tny = m1 * nx + m5 * ny + m9 * nz
                            val tnz = m2 * nx + m6 * ny + m10 * nz
                            val len = sqrt(tnx * tnx + tny * tny + tnz * tnz)
                            if (len > 1e-6f) {
                                allNorms.add(tnx / len); allNorms.add(tny / len); allNorms.add(tnz / len)
                            } else {
                                allNorms.add(0f); allNorms.add(0f); allNorms.add(0f)
                            }
                        } else {
                            allNorms.add(0f); allNorms.add(0f); allNorms.add(0f)
                        }
                    }
                }
                for (i in 0 until vc * 2) allUvs.add(resolvedUvs.getOrElse(i) { 0f })
                for (i in 0 until vc * 4) allJIdx.add(resolvedJoints.getOrElse(i) { 0 }.coerceIn(0, SkeletonData.MAX_BONES - 1))
                for (i in 0 until vc * 4) allJWgt.add(resolvedWeights.getOrElse(i) { if (i % 4 == 0) 1f else 0f })
                for (t in 0 until resolvedIndices.size / 3) {
                    val a = resolvedIndices[t * 3]
                    val b = resolvedIndices[t * 3 + 1]
                    val c = resolvedIndices[t * 3 + 2]
                    if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                        allIndices.add(a + baseV)
                        allIndices.add(b + baseV)
                        allIndices.add(c + baseV)
                    }
                }
                importedPrimitives++
            }
        }

        if (dracoDecodedPrimitives > 0) {
            notes += "Decoded $dracoDecodedPrimitives Draco-compressed primitive(s) offline via native Google Draco decoder."
        }

        if (allVerts.isEmpty()) {
            if (hasDracoMarker || dracoSkippedPrimitives > 0) {
                return ImportInspectionReport(
                    fileName = fileName,
                    format = format,
                    supported = false,
                    notes = listOf("This glTF/GLB uses Draco mesh compression. Re-export from Blender with Draco disabled (or convert to uncompressed .glb/.obj) to import offline.")
                )
            }
            return ImportInspectionReport(fileName, format, false, notes = listOf("No valid vertex positions found in $format."))
        }

        val vertsArr = allVerts.toFloatArray()
        val normsArr = allNorms.toFloatArray()
        val uvsArr = allUvs.toFloatArray()
        val idxArr = allIndices.toIntArray()
        val normVerts = normalizeAndGroundVertices(vertsArr)
        var finalMesh = MeshData(
            vertices = normVerts,
            normals = normsArr,
            uvs = uvsArr,
            indices = idxArr,
            jointIndices = allJIdx.toIntArray(),
            jointWeights = allJWgt.toFloatArray()
        )
        var allZeroNorms = true
        for (n in normsArr) {
            if (n != 0f) {
                allZeroNorms = false
                break
            }
        }
        if (allZeroNorms) finalMesh = MeshEditingOps.recomputeNormals(finalMesh)
        if (finalMesh.triangleCount > HIGH_POLY_ADVISORY_TRIANGLES) {
            notes += "High-poly $format mesh (${finalMesh.triangleCount} tris) imported solid at full 32-bit detail. Tap 'Optimize Mesh to 60K Tris (60 FPS)' anytime for faster mobile animation."
        }

        var baseColor = 0xFFD8DEE9L
        var roughness = 0.5f
        var metallic = 0.1f
        var preferredBaseColorImageIdx = -1
        if (materialsJson != null && materialsJson.length() > 0) {
            val mat0 = materialsJson.getJSONObject(0)
            val pbr = mat0.optJSONObject("pbrMetallicRoughness")
            if (pbr != null) {
                roughness = pbr.optDouble("roughnessFactor", 0.5).toFloat().coerceIn(0.05f, 1f)
                metallic = pbr.optDouble("metallicFactor", 0.1).toFloat().coerceIn(0f, 1f)
                val bcf = pbr.optJSONArray("baseColorFactor")
                if (bcf != null && bcf.length() >= 3) {
                    val r = (bcf.getDouble(0) * 255).toInt().coerceIn(0, 255)
                    val g = (bcf.getDouble(1) * 255).toInt().coerceIn(0, 255)
                    val b = (bcf.getDouble(2) * 255).toInt().coerceIn(0, 255)
                    baseColor = (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
                }
                val bct = pbr.optJSONObject("baseColorTexture")
                val texIdx = bct?.optInt("index", -1) ?: -1
                if (texIdx >= 0 && texturesJson != null && texIdx < texturesJson.length()) {
                    preferredBaseColorImageIdx = texturesJson.optJSONObject(texIdx)?.optInt("source", -1) ?: -1
                }
            }
        }

        var extractedTexturePath: String? = null
        var textureCount = 0
        if (imagesJson != null && imagesJson.length() > 0) {
            textureCount = imagesJson.length()
            if (context != null) {
                val imgIdx = if (preferredBaseColorImageIdx in 0 until imagesJson.length()) preferredBaseColorImageIdx else 0
                val img0 = imagesJson.getJSONObject(imgIdx)
                val bvIdx = img0.optInt("bufferView", -1)
                var texBytes: ByteArray? = null
                var texExt = if (img0.optString("mimeType", "").contains("jpeg", ignoreCase = true)) "jpg" else "png"
                if (bvIdx >= 0 && bvIdx < bufferViews.length()) {
                    texBytes = readBufferViewSlice(bvIdx)
                } else {
                    val uri = img0.optString("uri", "").trim()
                    if (uri.startsWith("data:", ignoreCase = true) && uri.contains(",")) {
                        if (uri.contains("jpeg", ignoreCase = true)) texExt = "jpg"
                        texBytes = runCatching {
                            android.util.Base64.decode(uri.substringAfter(","), android.util.Base64.DEFAULT)
                        }.getOrNull()
                    } else if (uri.isNotEmpty()) {
                        val extGuess = uri.substringAfterLast('.', "").lowercase()
                        if (extGuess in setOf("png", "jpg", "jpeg", "webp")) texExt = extGuess
                        texBytes = resolveExternalFile(uri, externalFiles)
                    }
                }
                if (texBytes != null && texBytes.isNotEmpty()) {
                    val saved = saveDownscaledTexture(context, texBytes, texExt)
                    if (saved != null) {
                        extractedTexturePath = saved.first
                        notes += if (saved.second) {
                            "Extracted and auto-downscaled embedded albedo texture for mobile GPU VRAM safety."
                        } else {
                            "Extracted embedded/paired skin/albedo texture to local offline storage."
                        }
                    }
                }
            }
        }

        val bones = mutableListOf<BoneNode>()
        if (skinsJson != null && skinsJson.length() > 0 && nodesJson != null) {
            val skin0 = skinsJson.getJSONObject(0)
            val jointsArr = skin0.optJSONArray("joints")
            if (jointsArr != null) {
                val jointNodeToParent = HashMap<Int, Int>()
                for (n in 0 until nodesJson.length()) {
                    val ch = nodesJson.getJSONObject(n).optJSONArray("children") ?: continue
                    for (c in 0 until ch.length()) jointNodeToParent[ch.getInt(c)] = n
                }
                val jointSet = HashSet<Int>()
                for (j in 0 until jointsArr.length()) jointSet.add(jointsArr.getInt(j))

                for (j in 0 until min(jointsArr.length(), SkeletonData.MAX_BONES)) {
                    val nodeIdx = jointsArr.getInt(j)
                    val nObj = nodesJson.optJSONObject(nodeIdx) ?: continue
                    val bName = nObj.optString("name", "Bone_$j")
                    val trans = nObj.optJSONArray("translation")
                    val offset = if (trans != null && trans.length() >= 3) {
                        Vec3(trans.getDouble(0).toFloat(), trans.getDouble(1).toFloat(), trans.getDouble(2).toFloat())
                    } else Vec3(0f, 0.25f, 0f)
                    val pNode = jointNodeToParent[nodeIdx]
                    val parentId = if (pNode != null && jointSet.contains(pNode)) "bone_$pNode" else null
                    bones += BoneNode(
                        id = "bone_$nodeIdx",
                        name = bName,
                        parentId = parentId,
                        localOffset = offset,
                        length = offset.length().coerceIn(0.18f, 0.55f)
                    )
                }
                if (bones.isNotEmpty()) notes += "Preserved ${bones.size} armature bones and skinning weights."
            }
        }

        val animCount = animationsJson?.length() ?: 0
        if (animCount > 0) {
            notes += "Detected $animCount glTF animation clip(s); rig bones are ready for IK, Pose Library & timeline keyframing."
        }

        val cleanName = fileName.substringBeforeLast('.').ifBlank { if (isVrm) "Imported VRM Avatar" else "Imported Blender Model" }
        val node = SceneNode(
            name = cleanName,
            nodeType = if (bones.isNotEmpty() || isVrm) NodeType.CHARACTER else NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            mesh = finalMesh,
            material = MaterialData(
                name = "$cleanName Mat",
                baseColor = if (extractedTexturePath != null) 0xFFFFFFFF else baseColor,
                roughness = roughness,
                metallic = metallic,
                texturePath = extractedTexturePath
            ),
            skeleton = if (bones.isNotEmpty()) SkeletonData(bones) else null,
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = format
        )

        return ImportInspectionReport(
            fileName = fileName,
            format = format,
            supported = true,
            meshCount = importedPrimitives,
            vertexCount = finalMesh.vertexCount,
            triangleCount = finalMesh.triangleCount,
            materialCount = materialsJson?.length() ?: 1,
            textureCount = textureCount,
            boneCount = bones.size,
            animationCount = animCount,
            notes = notes,
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // High-Speed Streaming OBJ Parser (Primitive Buffers + Vertex Dedup, 500K+)
    // -------------------------------------------------------------------------

    private fun parseObj(fileName: String, bytes: ByteArray): ImportInspectionReport =
        parseObjStream(fileName, ByteArrayInputStream(bytes))

    fun parseObjStream(fileName: String, stream: InputStream): ImportInspectionReport {
        val rawV = FloatGrowBuf(8_192)
        val rawVc = FloatGrowBuf(64)
        val rawVt = FloatGrowBuf(8_192)
        val rawVn = FloatGrowBuf(8_192)
        val outV = FloatGrowBuf(16_384)
        val outN = FloatGrowBuf(16_384)
        val outUv = FloatGrowBuf(8_192)
        val outC = FloatGrowBuf(64)
        val outI = IntGrowBuf(16_384)
        val vertDedup = HashMap<Long, Int>(8_192)
        var hasInlineColors = false
        var groupCount = 0

        BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 65_536).use { reader ->
            var isFirstLine = true
            var rawLine = reader.readLine()
            while (rawLine != null) {
                val withoutBom = if (isFirstLine) {
                    isFirstLine = false
                    rawLine.removePrefix("\uFEFF")
                } else {
                    rawLine
                }
                val commentIdx = withoutBom.indexOf('#')
                val uncommented = if (commentIdx >= 0) withoutBom.substring(0, commentIdx) else withoutBom
                val line = uncommented.trim()
                if (line.isNotEmpty()) {
                    val parts = line.split(WHITESPACE_REGEX)
                    when (parts[0]) {
                        "v" -> {
                            if (parts.size >= 4) {
                                val x = parts[1].toFloatOrNull()
                                val y = parts[2].toFloatOrNull()
                                val z = parts[3].toFloatOrNull()
                                if (x != null && y != null && z != null) {
                                    rawV.add(x)
                                    rawV.add(y)
                                    rawV.add(z)
                                    if (parts.size >= 7) {
                                        hasInlineColors = true
                                        rawVc.add(parts[4].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f)
                                        rawVc.add(parts[5].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f)
                                        rawVc.add(parts[6].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f)
                                    }
                                }
                            }
                        }
                        "vt" -> {
                            if (parts.size >= 3) {
                                val u = parts[1].toFloatOrNull()
                                val v = parts[2].toFloatOrNull()
                                if (u != null && v != null) {
                                    rawVt.add(u)
                                    rawVt.add(1f - v)
                                }
                            }
                        }
                        "vn" -> {
                            if (parts.size >= 4) {
                                val nx = parts[1].toFloatOrNull()
                                val ny = parts[2].toFloatOrNull()
                                val nz = parts[3].toFloatOrNull()
                                if (nx != null && ny != null && nz != null) {
                                    rawVn.add(nx)
                                    rawVn.add(ny)
                                    rawVn.add(nz)
                                }
                            }
                        }
                        "o", "g" -> groupCount++
                        "f" -> {
                            if (parts.size >= 4) {
                                val vCount = rawV.size / 3
                                val vtCount = rawVt.size / 2
                                val vnCount = rawVn.size / 3
                                val polyCount = parts.size - 1
                                val faceVerts = IntArray(polyCount)
                                var faceLen = 0
                                var faceValid = true
                                for (k in 1 until parts.size) {
                                    val tok = parts[k]
                                    if (tok.isEmpty()) continue
                                    val s1 = tok.indexOf('/')
                                    val s2 = if (s1 >= 0) tok.indexOf('/', s1 + 1) else -1
                                    val vRaw = (if (s1 >= 0) tok.substring(0, s1) else tok).toIntOrNull()
                                    val vtRaw = if (s1 >= 0) {
                                        (if (s2 >= 0) tok.substring(s1 + 1, s2) else tok.substring(s1 + 1)).toIntOrNull()
                                    } else null
                                    val vnRaw = if (s2 >= 0) tok.substring(s2 + 1).toIntOrNull() else null

                                    val vIdx = vRaw?.let { resolveObjIndex(it, vCount) } ?: -1
                                    if (vIdx !in 0 until vCount) {
                                        faceValid = false
                                        break
                                    }
                                    val vtIdx = vtRaw?.let { resolveObjIndex(it, vtCount) } ?: -1
                                    val vnIdx = vnRaw?.let { resolveObjIndex(it, vnCount) } ?: -1

                                    val canDedup = vIdx < 0x1FFFFF && vtIdx < 0x1FFFFE && vnIdx < 0x1FFFFE
                                    val key = if (canDedup) {
                                        (vIdx.toLong() shl 42) or ((vtIdx + 1).toLong() shl 21) or (vnIdx + 1).toLong()
                                    } else -1L
                                    val existing = if (canDedup) vertDedup[key] else null
                                    val idx = if (existing != null) {
                                        existing
                                    } else {
                                        val ni = outV.size / 3
                                        outV.add(rawV.data[vIdx * 3]); outV.add(rawV.data[vIdx * 3 + 1]); outV.add(rawV.data[vIdx * 3 + 2])
                                        if (vtIdx in 0 until vtCount) {
                                            outUv.add(rawVt.data[vtIdx * 2]); outUv.add(rawVt.data[vtIdx * 2 + 1])
                                        } else {
                                            outUv.add(0f); outUv.add(0f)
                                        }
                                        if (vnIdx in 0 until vnCount) {
                                            outN.add(rawVn.data[vnIdx * 3]); outN.add(rawVn.data[vnIdx * 3 + 1]); outN.add(rawVn.data[vnIdx * 3 + 2])
                                        } else {
                                            outN.add(0f); outN.add(0f); outN.add(0f)
                                        }
                                        if (hasInlineColors) {
                                            if (vIdx >= 0 && vIdx * 3 + 2 < rawVc.size) {
                                                outC.add(rawVc.data[vIdx * 3]); outC.add(rawVc.data[vIdx * 3 + 1]); outC.add(rawVc.data[vIdx * 3 + 2])
                                            } else {
                                                outC.add(1f); outC.add(1f); outC.add(1f)
                                            }
                                        }
                                        if (canDedup) vertDedup[key] = ni
                                        ni
                                    }
                                    faceVerts[faceLen++] = idx
                                }
                                if (faceValid && faceLen >= 3) {
                                    for (t in 1 until faceLen - 1) {
                                        outI.add(faceVerts[0]); outI.add(faceVerts[t]); outI.add(faceVerts[t + 1])
                                    }
                                }
                            }
                        }
                    }
                }
                rawLine = reader.readLine()
            }
        }

        if (outV.isEmpty() || outI.isEmpty()) {
            return ImportInspectionReport(fileName, "OBJ", false, notes = listOf("No triangle faces parsed from OBJ file."))
        }

        val (vArr, nArr, uvArr, iArr, highPolyAdvisory) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        val normalized = normalizeAndGroundVertices(vArr)
        var mesh = MeshData(
            vertices = normalized,
            normals = nArr,
            uvs = uvArr,
            indices = iArr,
            colors = if (hasInlineColors && outC.size == normalized.size) outC.toFloatArray() else FloatArray(normalized.size) { 1f },
            useVertexColors = hasInlineColors && outC.size == normalized.size
        )
        if (rawVn.isEmpty()) mesh = MeshEditingOps.recomputeNormals(mesh)

        val autoRig = isHumanoidAspect(mesh)
        val skeleton = if (autoRig) CharacterMeshBuilder.createDefaultHumanoidSkeleton(1.0f) else null
        if (skeleton != null) mesh = MeshEditingOps.autoBindMeshToSkeleton(mesh, skeleton)

        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported OBJ" }
        val node = SceneNode(
            name = cleanName,
            nodeType = if (skeleton != null) NodeType.CHARACTER else NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFFD6DBE8),
            skeleton = skeleton,
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "OBJ"
        )
        val notes = mutableListOf<String>()
        notes += "Wavefront OBJ imported cleanly (${max(1, groupCount)} object group(s))."
        if (skeleton != null) notes += "Detected humanoid silhouette and auto-bound 11-bone IK rig."
        else notes += "Use Rig / IK panel -> Attach Humanoid Rig to animate this mesh."
        if (highPolyAdvisory) {
            notes += "High-poly mesh (${mesh.triangleCount} tris) imported solid at full 32-bit detail. Tap 'Optimize Mesh to 60K Tris (60 FPS)' anytime for faster animation."
        }

        return ImportInspectionReport(
            fileName = fileName,
            format = "OBJ",
            supported = true,
            meshCount = max(1, groupCount),
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            boneCount = skeleton?.bones?.size ?: 0,
            notes = notes,
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // STL Parser (ASCII & Binary Little-Endian)
    // -------------------------------------------------------------------------

    private fun parseStl(fileName: String, bytes: ByteArray): ImportInspectionReport {
        val outV = ArrayList<Float>()
        val outN = ArrayList<Float>()
        val outUv = ArrayList<Float>()
        val outI = ArrayList<Int>()

        val stlHeader = String(bytes, 0, min(bytes.size, 512), Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        val isAscii = stlHeader.startsWith("solid", ignoreCase = true) &&
            (stlHeader.contains("facet", ignoreCase = true) ||
                stlHeader.contains("vertex ", ignoreCase = true) ||
                stlHeader.contains("vertex\t", ignoreCase = true))

        if (isAscii) {
            val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            val vertRegex = Regex("vertex\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)")
            for (m in vertRegex.findAll(text)) {
                val idx = outV.size / 3
                outV.add(m.groupValues[1].toFloatOrNull() ?: 0f)
                outV.add(m.groupValues[2].toFloatOrNull() ?: 0f)
                outV.add(m.groupValues[3].toFloatOrNull() ?: 0f)
                outN.add(0f); outN.add(1f); outN.add(0f)
                outUv.add(0f); outUv.add(0f)
                outI.add(idx)
            }
        } else if (bytes.size >= 84) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val triCount = bb.getInt(80).coerceIn(0, 200_000)
            var pos = 84
            for (t in 0 until triCount) {
                if (pos + 50 > bytes.size) break
                val nx = bb.getFloat(pos); val ny = bb.getFloat(pos + 4); val nz = bb.getFloat(pos + 8)
                pos += 12
                for (k in 0..2) {
                    val idx = outV.size / 3
                    outV.add(bb.getFloat(pos)); outV.add(bb.getFloat(pos + 4)); outV.add(bb.getFloat(pos + 8))
                    outN.add(nx); outN.add(ny); outN.add(nz)
                    outUv.add(0f); outUv.add(0f)
                    outI.add(idx)
                    pos += 12
                }
                pos += 2
            }
        }

        if (outV.isEmpty()) {
            return ImportInspectionReport(fileName, "STL", false, notes = listOf("Unable to parse triangles from STL file."))
        }
        val (vArr, nArr, uvArr, iArr, decimated) = enforceMobileTriangleBudget(
            outV.toFloatArray(), outN.toFloatArray(), outUv.toFloatArray(), outI.toIntArray()
        )
        val mesh = MeshEditingOps.recomputeNormals(
            MeshData(normalizeAndGroundVertices(vArr), nArr, uvArr, iArr)
        )
        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Imported STL" }
        val node = SceneNode(
            name = cleanName,
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(name = "$cleanName Mat", baseColor = 0xFF6366F1),
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "STL"
        )
        return ImportInspectionReport(
            fileName = fileName,
            format = "STL",
            supported = true,
            meshCount = 1,
            vertexCount = mesh.vertexCount,
            triangleCount = mesh.triangleCount,
            materialCount = 1,
            notes = buildList {
                add("STL geometry imported and centered on ground plane.")
                if (decimated) add("Applied smooth LOD optimization for mobile GPU.")
            },
            importedNode = node
        )
    }

    // -------------------------------------------------------------------------
    // 32-Bit Geometry Integrity & Non-Destructive High-Poly Guard (Up to 500K)
    // -------------------------------------------------------------------------

    private data class BudgetedGeometry(
        val vertices: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray,
        val wasDecimated: Boolean
    )

    /**
     * Validates full 32-bit unsigned-int triangle indices (supporting 500,000+ vertices without
     * 16-bit wraparound or destructive strided face dropping). Never deletes random triangles!
     * Returns `wasDecimated = true` as a high-poly advisory flag when `triCount > 80,000` so the
     * UI can offer optional 1-Tap C++ QEM LOD decimation while rendering the full solid mesh.
     */
    private fun enforceMobileTriangleBudget(
        verts: FloatArray,
        norms: FloatArray,
        uvs: FloatArray,
        indices: IntArray
    ): BudgetedGeometry {
        val vc = verts.size / 3
        val triCount = indices.size / 3
        if (vc <= 0 || triCount <= 0) {
            return BudgetedGeometry(verts, norms, uvs, indices, wasDecimated = false)
        }
        val cappedTris = min(triCount, MAX_IMPORT_TRIANGLES)
        var needsIndexFix = cappedTris < triCount
        if (!needsIndexFix) {
            for (idx in indices) {
                if (idx < 0 || idx >= vc) {
                    needsIndexFix = true
                    break
                }
            }
        }
        val safeIndices = if (!needsIndexFix) {
            indices
        } else {
            val out = IntGrowBuf(cappedTris * 3)
            for (t in 0 until cappedTris) {
                val a = indices[t * 3]
                val b = indices[t * 3 + 1]
                val c = indices[t * 3 + 2]
                if (a in 0 until vc && b in 0 until vc && c in 0 until vc && a != b && b != c && a != c) {
                    out.add(a); out.add(b); out.add(c)
                }
            }
            out.toIntArray()
        }
        return BudgetedGeometry(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = safeIndices,
            wasDecimated = (safeIndices.size / 3) > HIGH_POLY_ADVISORY_TRIANGLES
        )
    }

    private fun isHumanoidAspect(mesh: MeshData): Boolean {
        val b = mesh.computeLocalBounds()
        val dim = b.max - b.min
        val h = dim.y
        val w = dim.x.coerceAtLeast(0.01f)
        val d = dim.z.coerceAtLeast(0.01f)
        return h > 1.3f && h / d > 1.8f && w / d > 1.15f
    }

    private fun parseMtlBaseColor(mtlBytes: ByteArray): Long? {
        val text = String(mtlBytes, Charsets.UTF_8)
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("Kd ")) {
                val p = l.split(Regex("\\s+"))
                if (p.size >= 4) {
                    val r = ((p[1].toFloatOrNull() ?: 0.8f) * 255f).toInt().coerceIn(0, 255)
                    val g = ((p[2].toFloatOrNull() ?: 0.8f) * 255f).toInt().coerceIn(0, 255)
                    val b = ((p[3].toFloatOrNull() ?: 0.8f) * 255f).toInt().coerceIn(0, 255)
                    return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
                }
            }
        }
        return null
    }

    private fun inflateZlib(src: ByteArray, offset: Int, length: Int): ByteArray? = runCatching {
        val inflater = Inflater()
        try {
            inflater.setInput(src, offset, length)
            val out = ByteArrayOutputStream(min(length * 2, 1024 * 1024))
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    total += n
                    if (total > computeSafeImportLimitBytes()) return null
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun readBoundedBytes(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = zis.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
            if (total >= maxBytes) break
        }
        return out.toByteArray()
    }

    private fun resolveObjIndex(raw: Int, count: Int): Int = when {
        raw > 0 -> raw - 1
        raw < 0 -> count + raw
        else -> -1
    }

    private fun normalizeAndGroundVertices(verts: FloatArray): FloatArray {
        if (verts.isEmpty()) return verts
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until (verts.size - 2) step 3) {
            val vx = verts[i].takeIf { it.isFinite() } ?: 0f
            val vy = verts[i + 1].takeIf { it.isFinite() } ?: 0f
            val vz = verts[i + 2].takeIf { it.isFinite() } ?: 0f
            minX = min(minX, vx); maxX = max(maxX, vx)
            minY = min(minY, vy); maxY = max(maxY, vy)
            minZ = min(minZ, vz); maxZ = max(maxZ, vz)
        }
        if (!minX.isFinite() || !maxX.isFinite()) return FloatArray(verts.size)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val maxSpan = max(max(maxX - minX, maxY - minY), maxZ - minZ).coerceAtLeast(0.001f)
        val scale = if (maxSpan > 3.5f || maxSpan < 0.35f) 2.0f / maxSpan else 1.0f

        val out = FloatArray(verts.size)
        for (i in 0 until (verts.size - 2) step 3) {
            val vx = verts[i].takeIf { it.isFinite() } ?: cx
            val vy = verts[i + 1].takeIf { it.isFinite() } ?: minY
            val vz = verts[i + 2].takeIf { it.isFinite() } ?: cz
            out[i] = (vx - cx) * scale
            out[i + 1] = (vy - minY) * scale
            out[i + 2] = (vz - cz) * scale
        }
        return out
    }

    private fun resolveFileSize(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0L } else null
        }
    }.getOrNull()

    private fun resolveFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "model.glb"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "model.glb"
    }
}
