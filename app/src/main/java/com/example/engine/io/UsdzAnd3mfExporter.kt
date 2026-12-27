package com.example.engine.io

import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Industry-standard, zero-dependency exporters for:
 * 1) 64-byte aligned, uncompressed (STORED) OpenUSD `.usdz` AR archives (`scene.usda` + `UsdPreviewSurface`)
 * 2) ISO/IEC 25422 `.3mf` OPC ZIP 3D-printing packages with multi-object unit scaling & sRGB `<basematerials>`
 */
object UsdzAnd3mfExporter {

    data class FormatExportResult(
        val ok: Boolean,
        val format: String,
        val outputPath: String,
        val meshCount: Int,
        val triangleCount: Int,
        val byteSize: Long,
        val aligned64: Boolean = false,
        val unit: String = "meter",
        val error: String? = null
    )

    private data class WorldMeshData(
        val name: String,
        val positions: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray,
        val colorHex: Long,
        val roughness: Float,
        val metallic: Float,
        val clearcoat: Float,
        val opacity: Float
    )

    fun exportUsdz(nodes: List<SceneNode>, outputFile: File): FormatExportResult {
        val meshes = extractWorldMeshes(nodes)
        if (meshes.isEmpty()) {
            return FormatExportResult(
                ok = false,
                format = "usdz",
                outputPath = outputFile.absolutePath,
                meshCount = 0,
                triangleCount = 0,
                byteSize = 0L,
                aligned64 = false,
                error = "No visible meshes to export"
            )
        }

        val usda = buildUsdaText(meshes)
        val usdaBytes = usda.toByteArray(Charsets.UTF_8)
        val totalTris = meshes.sumOf { it.indices.size / 3 }

        return try {
            outputFile.parentFile?.mkdirs()
            val zipBytes = buildAlignedStoredZip(listOf("scene.usda" to usdaBytes))
            FileOutputStream(outputFile).use { fos ->
                fos.write(zipBytes)
            }
            val aligned = verifyUsdz64ByteAlignment(outputFile)
            FormatExportResult(
                ok = aligned,
                format = "usdz",
                outputPath = outputFile.absolutePath,
                meshCount = meshes.size,
                triangleCount = totalTris,
                byteSize = outputFile.length(),
                aligned64 = aligned,
                unit = "meter",
                error = if (aligned) null else "USDZ 64-byte alignment verification failed"
            )
        } catch (t: Throwable) {
            FormatExportResult(
                ok = false,
                format = "usdz",
                outputPath = outputFile.absolutePath,
                meshCount = 0,
                triangleCount = 0,
                byteSize = 0L,
                aligned64 = false,
                error = t.message ?: "Failed writing USDZ archive"
            )
        }
    }

    fun verifyUsdz64ByteAlignment(file: File): Boolean {
        if (!file.exists() || file.length() < 22L) return false
        val bytes = file.readBytes()
        var offset = 0
        var entriesSeen = 0
        while (offset + 30 <= bytes.size) {
            val sig = readU32LE(bytes, offset)
            if (sig == 0x02014B50L) break // Central directory reached
            if (sig != 0x04034B50L) return false // Local file header magic
            val flags = readU16LE(bytes, offset + 6)
            val method = readU16LE(bytes, offset + 8)
            if ((flags and 0x1) != 0) return false // Must be unencrypted
            if (method != 0) return false // Must be STORED (uncompressed)
            val compSize = readU32LE(bytes, offset + 18)
            val nameLen = readU16LE(bytes, offset + 26)
            val extraLen = readU16LE(bytes, offset + 28)
            val payloadOffset = offset + 30 + nameLen + extraLen
            if (payloadOffset % 64 != 0) return false
            if (payloadOffset + compSize > bytes.size) return false
            offset = (payloadOffset + compSize).toInt()
            entriesSeen++
        }
        return entriesSeen > 0
    }

    fun export3mf(
        nodes: List<SceneNode>,
        outputFile: File,
        unit: String = "millimeter"
    ): FormatExportResult {
        val meshes = extractWorldMeshes(nodes)
        if (meshes.isEmpty()) {
            return FormatExportResult(
                ok = false,
                format = "3mf",
                outputPath = outputFile.absolutePath,
                meshCount = 0,
                triangleCount = 0,
                byteSize = 0L,
                unit = normalize3mfUnit(unit).first,
                error = "No visible meshes to export"
            )
        }

        val (normUnit, scaleFactor) = normalize3mfUnit(unit)
        val totalTris = meshes.sumOf { it.indices.size / 3 }
        val contentTypes = build3mfContentTypesXml()
        val relsXml = build3mfRelsXml()
        val modelXml = build3mfModelXml(meshes, normUnit, scaleFactor)

        return try {
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                ZipOutputStream(fos).use { zos ->
                    writeZipTextEntry(zos, "[Content_Types].xml", contentTypes)
                    writeZipTextEntry(zos, "_rels/.rels", relsXml)
                    writeZipTextEntry(zos, "3D/3dmodel.model", modelXml)
                }
            }
            FormatExportResult(
                ok = true,
                format = "3mf",
                outputPath = outputFile.absolutePath,
                meshCount = meshes.size,
                triangleCount = totalTris,
                byteSize = outputFile.length(),
                aligned64 = false,
                unit = normUnit
            )
        } catch (t: Throwable) {
            FormatExportResult(
                ok = false,
                format = "3mf",
                outputPath = outputFile.absolutePath,
                meshCount = 0,
                triangleCount = 0,
                byteSize = 0L,
                unit = normUnit,
                error = t.message ?: "Failed writing 3MF archive"
            )
        }
    }

    private fun normalize3mfUnit(raw: String): Pair<String, Double> = when (raw.trim().lowercase(Locale.US)) {
        "centimeter", "cm" -> "centimeter" to 100.0
        "meter", "m" -> "meter" to 1.0
        "inch", "in" -> "inch" to 39.37007874
        else -> "millimeter" to 1000.0
    }

    private fun writeZipTextEntry(zos: ZipOutputStream, name: String, text: String) {
        val entry = ZipEntry(name)
        zos.putNextEntry(entry)
        zos.write(text.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildUsdaText(meshes: List<WorldMeshData>): String {
        val sb = StringBuilder(meshes.size * 2048 + 512)
        sb.appendLine("#usda 1.0")
        sb.appendLine("(")
        sb.appendLine("    defaultPrim = \"SceneRoot\"")
        sb.appendLine("    metersPerUnit = 1.0")
        sb.appendLine("    upAxis = \"Y\"")
        sb.appendLine(")")
        sb.appendLine()
        sb.appendLine("def Xform \"SceneRoot\"")
        sb.appendLine("{")

        for (m in meshes) {
            val vCount = m.positions.size / 3
            val fCount = m.indices.size / 3
            sb.appendLine("    def Mesh \"${m.name}\" (")
            sb.appendLine("        prepend apiSchemas = [\"MaterialBindingAPI\"]")
            sb.appendLine("    )")
            sb.appendLine("    {")
            sb.appendLine("        rel material:binding = </SceneRoot/Materials/${m.name}_Mat>")
            sb.append("        int[] faceVertexCounts = [")
            for (i in 0 until fCount) {
                if (i > 0) sb.append(", ")
                sb.append('3')
            }
            sb.appendLine("]")

            sb.append("        int[] faceVertexIndices = [")
            for (i in m.indices.indices) {
                if (i > 0) sb.append(", ")
                sb.append(m.indices[i])
            }
            sb.appendLine("]")

            sb.append("        point3f[] points = [")
            for (i in 0 until vCount) {
                if (i > 0) sb.append(", ")
                val b = i * 3
                sb.append(String.format(Locale.US, "(%.5f, %.5f, %.5f)", m.positions[b], m.positions[b + 1], m.positions[b + 2]))
            }
            sb.appendLine("]")

            sb.append("        normal3f[] normals = [")
            for (i in 0 until vCount) {
                if (i > 0) sb.append(", ")
                val b = i * 3
                sb.append(String.format(Locale.US, "(%.5f, %.5f, %.5f)", m.normals[b], m.normals[b + 1], m.normals[b + 2]))
            }
            sb.appendLine("] (")
            sb.appendLine("            interpolation = \"vertex\"")
            sb.appendLine("        )")

            sb.append("        texCoord2f[] primvars:st = [")
            for (i in 0 until vCount) {
                if (i > 0) sb.append(", ")
                val b = i * 2
                sb.append(String.format(Locale.US, "(%.5f, %.5f)", m.uvs[b], m.uvs[b + 1]))
            }
            sb.appendLine("] (")
            sb.appendLine("            interpolation = \"vertex\"")
            sb.appendLine("        )")
            sb.appendLine("    }")
            sb.appendLine()
        }

        sb.appendLine("    def Scope \"Materials\"")
        sb.appendLine("    {")
        for (m in meshes) {
            val r = ((m.colorHex shr 16) and 0xFFL).toFloat() / 255f
            val g = ((m.colorHex shr 8) and 0xFFL).toFloat() / 255f
            val b = (m.colorHex and 0xFFL).toFloat() / 255f
            sb.appendLine("        def Material \"${m.name}_Mat\"")
            sb.appendLine("        {")
            sb.appendLine("            token outputs:surface.connect = </SceneRoot/Materials/${m.name}_Mat/PreviewSurface.outputs:surface>")
            sb.appendLine("            def Shader \"PreviewSurface\"")
            sb.appendLine("            {")
            sb.appendLine("                uniform token info:id = \"UsdPreviewSurface\"")
            sb.appendLine(String.format(Locale.US, "                color3f inputs:diffuseColor = (%.4f, %.4f, %.4f)", r, g, b))
            sb.appendLine(String.format(Locale.US, "                float inputs:roughness = %.4f", m.roughness))
            sb.appendLine(String.format(Locale.US, "                float inputs:metallic = %.4f", m.metallic))
            sb.appendLine(String.format(Locale.US, "                float inputs:clearcoat = %.4f", m.clearcoat))
            sb.appendLine(String.format(Locale.US, "                float inputs:opacity = %.4f", m.opacity))
            sb.appendLine("                token outputs:surface")
            sb.appendLine("            }")
            sb.appendLine("        }")
        }
        sb.appendLine("    }")
        sb.appendLine("}")
        return sb.toString()
    }

    private fun build3mfContentTypesXml(): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
        </Types>
    """.trimIndent()

    private fun build3mfRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
        </Relationships>
    """.trimIndent()

    private fun build3mfModelXml(
        meshes: List<WorldMeshData>,
        unit: String,
        scaleFactor: Double
    ): String {
        val sb = StringBuilder(meshes.size * 2048 + 512)
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<model unit=\"$unit\" xml:lang=\"en-US\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">")
        sb.appendLine("  <resources>")
        sb.appendLine("    <basematerials id=\"1\">")
        for (m in meshes) {
            val rgb = String.format(Locale.US, "#%06X", (m.colorHex and 0xFFFFFFL))
            sb.appendLine("      <base name=\"${escapeXml(m.name)}_Mat\" displaycolor=\"$rgb\"/>")
        }
        sb.appendLine("    </basematerials>")

        for ((idx, m) in meshes.withIndex()) {
            val objId = idx + 2
            sb.appendLine("    <object id=\"$objId\" name=\"${escapeXml(m.name)}\" type=\"model\" pid=\"1\" pindex=\"$idx\">")
            sb.appendLine("      <mesh>")
            sb.appendLine("        <vertices>")
            val vCount = m.positions.size / 3
            for (v in 0 until vCount) {
                val b = v * 3
                val x = m.positions[b].toDouble() * scaleFactor
                val y = m.positions[b + 1].toDouble() * scaleFactor
                val z = m.positions[b + 2].toDouble() * scaleFactor
                sb.appendLine(String.format(Locale.US, "          <vertex x=\"%.4f\" y=\"%.4f\" z=\"%.4f\"/>", x, y, z))
            }
            sb.appendLine("        </vertices>")
            sb.appendLine("        <triangles>")
            val fCount = m.indices.size / 3
            for (f in 0 until fCount) {
                val b = f * 3
                sb.appendLine("          <triangle v1=\"${m.indices[b]}\" v2=\"${m.indices[b + 1]}\" v3=\"${m.indices[b + 2]}\"/>")
            }
            sb.appendLine("        </triangles>")
            sb.appendLine("      </mesh>")
            sb.appendLine("    </object>")
        }
        sb.appendLine("  </resources>")
        sb.appendLine("  <build>")
        for (idx in meshes.indices) {
            sb.appendLine("    <item objectid=\"${idx + 2}\"/>")
        }
        sb.appendLine("  </build>")
        sb.appendLine("</model>")
        return sb.toString()
    }

    private fun extractWorldMeshes(nodes: List<SceneNode>): List<WorldMeshData> {
        val out = ArrayList<WorldMeshData>()
        val usedNames = HashSet<String>()
        for (node in nodes) {
            if (!node.visible || node.nodeType != NodeType.MESH) continue
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount < 3 || mesh.triangleCount < 1) continue

            val safeBase = sanitizeUsdPrimName(node.name)
            var uniqueName = safeBase
            var suffix = 1
            while (!usedNames.add(uniqueName)) {
                uniqueName = "${safeBase}_$suffix"
                suffix++
            }

            val t = node.transform
            val sx = t.scale.x; val sy = t.scale.y; val sz = t.scale.z
            val rx = Math.toRadians(t.rotation.x.toDouble())
            val ry = Math.toRadians(t.rotation.y.toDouble())
            val rz = Math.toRadians(t.rotation.z.toDouble())
            val cx = cos(rx).toFloat(); val sxr = sin(rx).toFloat()
            val cy = cos(ry).toFloat(); val syr = sin(ry).toFloat()
            val cz = cos(rz).toFloat(); val szr = sin(rz).toFloat()
            val px = t.position.x; val py = t.position.y; val pz = t.position.z
            val invSx = if (abs(sx) > 1e-6f) 1f / sx else 1f
            val invSy = if (abs(sy) > 1e-6f) 1f / sy else 1f
            val invSz = if (abs(sz) > 1e-6f) 1f / sz else 1f

            val vc = mesh.vertexCount
            val worldPos = FloatArray(vc * 3)
            val worldNrm = FloatArray(vc * 3)
            val uvs = FloatArray(vc * 2)
            val hasNorms = mesh.normals.size >= vc * 3
            val hasUvs = mesh.uvs.size >= vc * 2

            for (i in 0 until vc) {
                val b = i * 3
                var vx = mesh.vertices[b] * sx
                var vy = mesh.vertices[b + 1] * sy
                var vz = mesh.vertices[b + 2] * sz
                if (rx != 0.0) { val ny = vy * cx - vz * sxr; val nz = vy * sxr + vz * cx; vy = ny; vz = nz }
                if (ry != 0.0) { val nx = vx * cy + vz * syr; val nz = -vx * syr + vz * cy; vx = nx; vz = nz }
                if (rz != 0.0) { val nx = vx * cz - vy * szr; val ny = vx * szr + vy * cz; vx = nx; vy = ny }
                worldPos[b] = if (vx.isFinite()) vx + px else px
                worldPos[b + 1] = if (vy.isFinite()) vy + py else py
                worldPos[b + 2] = if (vz.isFinite()) vz + pz else pz

                if (hasNorms) {
                    var nx = mesh.normals[b] * invSx
                    var ny = mesh.normals[b + 1] * invSy
                    var nz = mesh.normals[b + 2] * invSz
                    if (rx != 0.0) { val rny = ny * cx - nz * sxr; val rnz = ny * sxr + nz * cx; ny = rny; nz = rnz }
                    if (ry != 0.0) { val rnx = nx * cy + nz * syr; val rnz = -nx * syr + nz * cy; nx = rnx; nz = rnz }
                    if (rz != 0.0) { val rnx = nx * cz - ny * szr; val rny = nx * szr + ny * cz; nx = rnx; ny = rny }
                    val nl = sqrt(nx * nx + ny * ny + nz * nz)
                    if (nl > 1e-6f && nl.isFinite()) {
                        worldNrm[b] = nx / nl; worldNrm[b + 1] = ny / nl; worldNrm[b + 2] = nz / nl
                    } else {
                        worldNrm[b + 1] = 1f
                    }
                } else {
                    worldNrm[b + 1] = 1f
                }

                if (hasUvs) {
                    val ub = i * 2
                    uvs[ub] = if (mesh.uvs[ub].isFinite()) mesh.uvs[ub] else 0f
                    uvs[ub + 1] = if (mesh.uvs[ub + 1].isFinite()) mesh.uvs[ub + 1] else 0f
                }
            }

            val mat = node.material
            out.add(
                WorldMeshData(
                    name = uniqueName,
                    positions = worldPos,
                    normals = worldNrm,
                    uvs = uvs,
                    indices = mesh.indices.copyOf(),
                    colorHex = mat.baseColor,
                    roughness = mat.roughness.coerceIn(0.04f, 1.0f),
                    metallic = mat.metallic.coerceIn(0f, 1f),
                    clearcoat = mat.clearcoat.coerceIn(0f, 1f),
                    opacity = mat.opacity.coerceIn(0f, 1f)
                )
            )
        }
        return out
    }

    private fun sanitizeUsdPrimName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_]"), "_")
        return when {
            cleaned.isEmpty() -> "Mesh"
            cleaned[0].isDigit() -> "M_$cleaned"
            else -> cleaned
        }
    }

    private fun escapeXml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private data class CentralRecord(
        val nameBytes: ByteArray,
        val crc: Long,
        val size: Int,
        val localHeaderOffset: Int
    )

    /**
     * Custom zero-compression (STORED), unencrypted ZIP writer guaranteeing every entry's
     * payload offset satisfies `payloadOffset % 64 == 0` via valid extra-field padding.
     */
    private fun buildAlignedStoredZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream(entries.sumOf { it.second.size + 192 })
        val records = ArrayList<CentralRecord>(entries.size)

        for ((name, data) in entries) {
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            val crcCalc = CRC32()
            crcCalc.update(data)
            val crc = crcCalc.value
            val localHeaderOffset = out.size()

            // Align payload start (localHeaderOffset + 30 + nameBytes.size + extra.size) to 64 bytes
            val baseEnd = localHeaderOffset + 30 + nameBytes.size
            var extraLen = (64 - (baseEnd % 64)) % 64
            if (extraLen in 1..3) {
                extraLen += 64
            }
            val extraBytes = ByteArray(extraLen)
            if (extraLen >= 4) {
                // Valid private alignment extra-field tag (0x1986) + payload size
                extraBytes[0] = 0x86.toByte()
                extraBytes[1] = 0x19.toByte()
                val bodyLen = extraLen - 4
                extraBytes[2] = (bodyLen and 0xFF).toByte()
                extraBytes[3] = ((bodyLen shr 8) and 0xFF).toByte()
            }

            val lfh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
            lfh.putInt(0x04034B50) // Local file header signature
            lfh.putShort(20)       // Version needed to extract
            lfh.putShort(0)        // Flags (unencrypted)
            lfh.putShort(0)        // Method = STORED
            lfh.putShort(0)        // Mod time
            lfh.putShort(0)        // Mod date
            lfh.putInt(crc.toInt())
            lfh.putInt(data.size)  // Compressed size
            lfh.putInt(data.size)  // Uncompressed size
            lfh.putShort(nameBytes.size.toShort())
            lfh.putShort(extraBytes.size.toShort())

            out.write(lfh.array())
            out.write(nameBytes)
            if (extraBytes.isNotEmpty()) out.write(extraBytes)
            out.write(data)

            records.add(CentralRecord(nameBytes, crc, data.size, localHeaderOffset))
        }

        val cdStart = out.size()
        for (rec in records) {
            val cdh = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN)
            cdh.putInt(0x02014B50) // Central directory header signature
            cdh.putShort(20)       // Version made by
            cdh.putShort(20)       // Version needed
            cdh.putShort(0)        // Flags
            cdh.putShort(0)        // Method = STORED
            cdh.putShort(0)        // Mod time
            cdh.putShort(0)        // Mod date
            cdh.putInt(rec.crc.toInt())
            cdh.putInt(rec.size)
            cdh.putInt(rec.size)
            cdh.putShort(rec.nameBytes.size.toShort())
            cdh.putShort(0)        // Extra length
            cdh.putShort(0)        // Comment length
            cdh.putShort(0)        // Disk number start
            cdh.putShort(0)        // Internal attrs
            cdh.putInt(0)          // External attrs
            cdh.putInt(rec.localHeaderOffset)
            out.write(cdh.array())
            out.write(rec.nameBytes)
        }
        val cdSize = out.size() - cdStart

        val eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        eocd.putInt(0x06054B50) // End of central directory signature
        eocd.putShort(0)        // Disk number
        eocd.putShort(0)        // CD start disk
        eocd.putShort(records.size.toShort())
        eocd.putShort(records.size.toShort())
        eocd.putInt(cdSize)
        eocd.putInt(cdStart)
        eocd.putShort(0)        // Comment length
        out.write(eocd.array())

        return out.toByteArray()
    }

    private fun readU16LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readU32LE(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL)) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)
}
