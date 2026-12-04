package com.example.data

import com.example.engine.model.SceneDocument
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 100% Offline Proprietary `.draftrig` Project Packager.
 *
 * File binary layout:
 *  - Bytes 0..7 : Proprietary ASCII magic header "DR3D0001" (prevents generic ZIP apps from treating it as a plain ZIP)
 *  - Bytes 8..N : Standard compressed archive stream containing:
 *      * manifest.json (format, formatVersion, projectName, createdAt, counts, sceneSha256)
 *      * scene.json    (portable SceneDocument with relative textures/ and audio/ paths)
 *      * textures/     (bundled PBR textures & media plane local files)
 *      * audio/        (bundled offline timeline audio track)
 */
object DraftRigProjectPackager {

    const val FILE_EXTENSION: String = "draftrig"
    val MAGIC_HEADER: ByteArray = "DR3D0001".toByteArray(Charsets.US_ASCII)
    const val FORMAT_VERSION: Int = 1
    const val MAX_UNCOMPRESSED_BYTES: Long = 200L * 1024L * 1024L

    private const val FORMAT_ID = "DRAFTRIG_PROJECT"
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val SCENE_ENTRY = "scene.json"
    private const val MAX_ENTRY_COUNT = 4096
    private const val IO_BUFFER_SIZE = 16 * 1024

    fun isDraftRigHeader(headerBytes: ByteArray): Boolean {
        if (headerBytes.size < MAGIC_HEADER.size) return false
        for (i in MAGIC_HEADER.indices) {
            if (headerBytes[i] != MAGIC_HEADER[i]) return false
        }
        return true
    }

    fun exportProjectToFile(scene: SceneDocument, outputFile: File): Result<File> = runCatching {
        val bundledFiles = LinkedHashMap<String, File>()
        val canonicalToRelative = HashMap<String, String>()
        var textureIndex = 0
        var audioIndex = 0

        fun bundleLocalFile(rawPath: String?, folder: String): String? {
            if (rawPath.isNullOrBlank()) return rawPath
            val src = File(rawPath)
            if (!src.exists() || !src.isFile || !src.canRead()) return rawPath
            val canonical = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
            canonicalToRelative[canonical]?.let { return it }

            val safeName = sanitizeFileName(src.name)
            val relativePath = if (folder == "textures") {
                val rel = "textures/${textureIndex}_$safeName"
                textureIndex++
                rel
            } else {
                val rel = if (audioIndex == 0) "audio/$safeName" else "audio/${audioIndex}_$safeName"
                audioIndex++
                rel
            }
            canonicalToRelative[canonical] = relativePath
            bundledFiles[relativePath] = src
            return relativePath
        }

        val portableNodes = scene.nodes.map { node ->
            val m = node.material
            val remappedMat = m.copy(
                texturePath = bundleLocalFile(m.texturePath, "textures"),
                metallicMapPath = bundleLocalFile(m.metallicMapPath, "textures"),
                roughnessMapPath = bundleLocalFile(m.roughnessMapPath, "textures"),
                normalMapPath = bundleLocalFile(m.normalMapPath, "textures"),
                reflectionMapPath = bundleLocalFile(m.reflectionMapPath, "textures")
            )
            val remappedMedia = node.mediaPlane?.let { mp ->
                mp.copy(localCachePath = bundleLocalFile(mp.localCachePath, "textures"))
            }
            node.copy(material = remappedMat, mediaPlane = remappedMedia)
        }

        val portableAudio = scene.audioTrack?.let { audio ->
            audio.copy(localCachePath = bundleLocalFile(audio.localCachePath, "audio"))
        }

        val portableScene = scene.copy(
            nodes = portableNodes,
            audioTrack = portableAudio
        )

        val sceneBytes = SceneSerializer.serializeScene(portableScene).toByteArray(Charsets.UTF_8)
        val sceneSha256 = sha256Hex(sceneBytes)
        val textureCount = bundledFiles.keys.count { it.startsWith("textures/") }
        val hasAudio = portableAudio != null || bundledFiles.keys.any { it.startsWith("audio/") }

        val manifestJson = JSONObject().apply {
            put("format", FORMAT_ID)
            put("formatVersion", FORMAT_VERSION)
            put("projectName", scene.projectName)
            put("createdAt", System.currentTimeMillis())
            put("nodeCount", scene.nodes.size)
            put("textureCount", textureCount)
            put("hasAudio", hasAudio)
            put("sceneSha256", sceneSha256)
        }.toString().toByteArray(Charsets.UTF_8)

        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            val bos = BufferedOutputStream(fos, IO_BUFFER_SIZE)
            bos.write(MAGIC_HEADER)
            bos.flush()

            ZipOutputStream(bos).use { zos ->
                writeBytesEntry(zos, MANIFEST_ENTRY, manifestJson)
                writeBytesEntry(zos, SCENE_ENTRY, sceneBytes)

                val copyBuf = ByteArray(IO_BUFFER_SIZE)
                for ((entryPath, srcFile) in bundledFiles) {
                    zos.putNextEntry(ZipEntry(entryPath))
                    FileInputStream(srcFile).use { fis ->
                        while (true) {
                            val read = fis.read(copyBuf)
                            if (read <= 0) break
                            zos.write(copyBuf, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
                zos.finish()
                zos.flush()
            }
        }
        outputFile
    }

    fun importProjectFromStream(inputStream: InputStream, extractRootDir: File): Result<SceneDocument> {
        val newProjectId = UUID.randomUUID().toString()
        val projectExtractDir = File(extractRootDir, newProjectId)

        return runCatching {
            val bis = BufferedInputStream(inputStream, IO_BUFFER_SIZE)
            val header = ByteArray(MAGIC_HEADER.size)
            val headerRead = readFully(bis, header)
            if (headerRead < MAGIC_HEADER.size || !isDraftRigHeader(header)) {
                throw IllegalArgumentException("Not a valid .draftrig project file.")
            }

            var manifestBytes: ByteArray? = null
            var sceneBytes: ByteArray? = null
            val extractedPaths = HashMap<String, String>()
            var totalUncompressed = 0L
            var entryCount = 0
            val copyBuf = ByteArray(IO_BUFFER_SIZE)

            val rootCanonicalPrefix = run {
                projectExtractDir.mkdirs()
                projectExtractDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
            }

            ZipInputStream(bis).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRY_COUNT) {
                        throw IllegalArgumentException("Archive contains too many entries.")
                    }

                    val name = entry.name
                    if (!isSafeArchiveEntryName(name)) {
                        throw SecurityException("Blocked unsafe archive entry path: $name")
                    }

                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }

                    when {
                        name == MANIFEST_ENTRY -> {
                            val (bytes, newTotal) = readEntryBytesBounded(zis, copyBuf, totalUncompressed)
                            totalUncompressed = newTotal
                            manifestBytes = bytes
                        }
                        name == SCENE_ENTRY -> {
                            val (bytes, newTotal) = readEntryBytesBounded(zis, copyBuf, totalUncompressed)
                            totalUncompressed = newTotal
                            sceneBytes = bytes
                        }
                        name.startsWith("textures/") || name.startsWith("audio/") -> {
                            val targetFile = File(projectExtractDir, name)
                            val targetCanonical = targetFile.canonicalPath
                            if (!targetCanonical.startsWith(rootCanonicalPrefix)) {
                                throw SecurityException("Blocked Zip-Slip target path: $name")
                            }
                            targetFile.parentFile?.mkdirs()
                            FileOutputStream(targetFile).use { fos ->
                                while (true) {
                                    val read = zis.read(copyBuf)
                                    if (read <= 0) break
                                    totalUncompressed += read.toLong()
                                    if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                                        throw IllegalArgumentException("Project archive exceeds 200 MB uncompressed safety limit.")
                                    }
                                    fos.write(copyBuf, 0, read)
                                }
                            }
                            extractedPaths[name] = targetFile.absolutePath
                        }
                        else -> {
                            while (true) {
                                val read = zis.read(copyBuf)
                                if (read <= 0) break
                                totalUncompressed += read.toLong()
                                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                                    throw IllegalArgumentException("Project archive exceeds 200 MB uncompressed safety limit.")
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            val rawManifest = manifestBytes
                ?: throw IllegalArgumentException("Missing manifest.json in .draftrig project file.")
            val rawScene = sceneBytes
                ?: throw IllegalArgumentException("Missing scene.json in .draftrig project file.")

            val manifest = JSONObject(String(rawManifest, Charsets.UTF_8))
            val format = manifest.optString("format", "")
            val version = manifest.optInt("formatVersion", -1)
            if (format != FORMAT_ID) {
                throw IllegalArgumentException("Invalid .draftrig manifest format: $format")
            }
            if (version < 1 || version > FORMAT_VERSION) {
                throw IllegalArgumentException("Unsupported .draftrig format version: $version")
            }

            val expectedSha = manifest.optString("sceneSha256", "")
            val actualSha = sha256Hex(rawScene)
            if (expectedSha.isBlank() || !expectedSha.equals(actualSha, ignoreCase = true)) {
                throw IllegalArgumentException("Corrupted .draftrig file: SHA-256 integrity verification failed.")
            }

            val deserialized = SceneSerializer.deserializeScene(String(rawScene, Charsets.UTF_8))

            fun remapExtracted(relPath: String?): String? {
                if (relPath.isNullOrBlank()) return relPath
                return extractedPaths[relPath] ?: relPath
            }

            val restoredNodes = deserialized.nodes.map { node ->
                val m = node.material
                val remappedMat = m.copy(
                    texturePath = remapExtracted(m.texturePath),
                    metallicMapPath = remapExtracted(m.metallicMapPath),
                    roughnessMapPath = remapExtracted(m.roughnessMapPath),
                    normalMapPath = remapExtracted(m.normalMapPath),
                    reflectionMapPath = remapExtracted(m.reflectionMapPath)
                )
                val remappedMedia = node.mediaPlane?.let { mp ->
                    mp.copy(localCachePath = remapExtracted(mp.localCachePath))
                }
                node.copy(material = remappedMat, mediaPlane = remappedMedia)
            }

            val restoredAudio = deserialized.audioTrack?.let { audio ->
                audio.copy(localCachePath = remapExtracted(audio.localCachePath))
            }

            // Clean up empty extract directory if the project had no bundled external files
            if (extractedPaths.isEmpty()) {
                projectExtractDir.deleteRecursively()
            }

            deserialized.copy(
                projectId = newProjectId,
                nodes = restoredNodes,
                audioTrack = restoredAudio,
                updatedAt = System.currentTimeMillis()
            )
        }.onFailure {
            runCatching { projectExtractDir.deleteRecursively() }
        }
    }

    private fun writeBytesEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    private fun readEntryBytesBounded(
        zis: ZipInputStream,
        buf: ByteArray,
        startingTotal: Long
    ): Pair<ByteArray, Long> {
        var total = startingTotal
        val baos = ByteArrayOutputStream()
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read.toLong()
            if (total > MAX_UNCOMPRESSED_BYTES) {
                throw IllegalArgumentException("Project archive exceeds 200 MB uncompressed safety limit.")
            }
            baos.write(buf, 0, read)
        }
        return baos.toByteArray() to total
    }

    private fun readFully(input: InputStream, dst: ByteArray): Int {
        var offset = 0
        while (offset < dst.size) {
            val n = input.read(dst, offset, dst.size - offset)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    private fun isSafeArchiveEntryName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (name.contains("..") || name.contains(":") || name.indexOf('\u0000') >= 0) return false
        if (name.contains("\\")) return false
        return true
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return cleaned.take(80).ifBlank { "asset.bin" }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }
}
