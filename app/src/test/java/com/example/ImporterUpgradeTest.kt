package com.example

import com.example.engine.io.ModelImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImporterUpgradeTest {

    @Test
    fun `zip bundle with glTF, multi-buffer external bin, byteStride, and translated child node imports accurately`() {
        // Buffer 0: 3 interleaved vertices, stride = 20 bytes (12 bytes VEC3 POS + 8 bytes VEC2 UV)
        val stride = 20
        val bin0 = ByteBuffer.allocate(3 * stride).order(ByteOrder.LITTLE_ENDIAN).apply {
            // v0: pos(0, 0, 0), uv(0.1, 0.2)
            putFloat(0f); putFloat(0f); putFloat(0f)
            putFloat(0.1f); putFloat(0.2f)
            // v1: pos(1, 0, 0), uv(0.9, 0.2)
            putFloat(1f); putFloat(0f); putFloat(0f)
            putFloat(0.9f); putFloat(0.2f)
            // v2: pos(0, 1, 0), uv(0.5, 0.8)
            putFloat(0f); putFloat(1f); putFloat(0f)
            putFloat(0.5f); putFloat(0.8f)
        }.array()

        // Buffer 1: separate external indices buffer (UNSIGNED_SHORT: 0, 1, 2)
        val bin1 = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0); putShort(1); putShort(2)
        }.array()

        // Two nodes in hierarchy:
        // - Node 0 (root): mesh 0 at origin (X in [0..1]), children: [1]
        // - Node 1 (child): mesh 0 translated by [2.0, 0.0, 0.0] (X in [2..3])
        // Combined X span = 3.0 (<= 3.5 -> normalizeAndGroundVertices keeps scale = 1.0 and centers at cx = 1.5),
        // so base triangle X is [-1.5..-0.5] and child triangle X is [+0.5..+1.5], exact +2.0f offset!
        val gltfJson = """
            |{
            |  "asset": { "version": "2.0" },
            |  "scene": 0,
            |  "scenes": [{ "nodes": [0] }],
            |  "nodes": [
            |    { "name": "RootMesh", "mesh": 0, "children": [1] },
            |    { "name": "OffsetChild", "mesh": 0, "translation": [2.0, 0.0, 0.0] }
            |  ],
            |  "buffers": [
            |    { "uri": "scene.bin", "byteLength": ${bin0.size} },
            |    { "uri": "indices.bin", "byteLength": ${bin1.size} }
            |  ],
            |  "bufferViews": [
            |    { "buffer": 0, "byteOffset": 0, "byteLength": ${bin0.size}, "byteStride": $stride },
            |    { "buffer": 1, "byteOffset": 0, "byteLength": ${bin1.size} }
            |  ],
            |  "accessors": [
            |    { "bufferView": 0, "byteOffset": 0, "componentType": 5126, "count": 3, "type": "VEC3" },
            |    { "bufferView": 0, "byteOffset": 12, "componentType": 5126, "count": 3, "type": "VEC2" },
            |    { "bufferView": 1, "byteOffset": 0, "componentType": 5123, "count": 3, "type": "SCALAR" }
            |  ],
            |  "meshes": [
            |    {
            |      "primitives": [
            |        { "attributes": { "POSITION": 0, "TEXCOORD_0": 1 }, "indices": 2 }
            |      ]
            |    }
            |  ]
            |}
        """.trimMargin()

        val zipBytes = buildZipBytes(
            "sketchfab_pack/scene.gltf" to gltfJson.toByteArray(Charsets.UTF_8),
            "sketchfab_pack/scene.bin" to bin0,
            "sketchfab_pack/indices.bin" to bin1
        )

        val report = ModelImporter.importFromBytes(null, "sketchfab_bundle.zip", zipBytes)
        assertTrue("Expected Sketchfab-style glTF ZIP to import: ${report.notes}", report.supported)
        assertEquals(2, report.triangleCount)
        val mesh = report.importedNode?.mesh
        assertNotNull(mesh)
        assertEquals(6, mesh!!.vertexCount)

        // Verify interleaved UVs decoded via byteStride
        assertEquals(0.1f, mesh.uvs[0], 1e-4f)
        assertEquals(0.2f, mesh.uvs[1], 1e-4f)
        assertEquals(0.9f, mesh.uvs[2], 1e-4f)
        assertEquals(0.2f, mesh.uvs[3], 1e-4f)
        assertEquals(0.5f, mesh.uvs[4], 1e-4f)
        assertEquals(0.8f, mesh.uvs[5], 1e-4f)

        // Verify child node world translation (+2.0f on X relative to root node)
        val rootV0X = mesh.vertices[0]
        val childV0X = mesh.vertices[3 * 3]
        assertEquals(2.0f, childV0X - rootV0X, 1e-4f)
        assertEquals(-1.5f, rootV0X, 1e-4f)
        assertEquals(0.5f, childV0X, 1e-4f)
    }

    @Test
    fun `vrm binary file imports with VRM format both by extension and via extensionless GLB sniffing`() {
        val posBytes = ByteBuffer.allocate(3 * 3 * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0f); putFloat(0f); putFloat(0f)
            putFloat(1f); putFloat(0f); putFloat(0f)
            putFloat(0f); putFloat(1f); putFloat(0f)
        }.array()
        val json = """
            |{
            |  "asset": { "version": "2.0" },
            |  "extensions": { "VRM": { "specVersion": "0.0" } },
            |  "buffers": [{ "byteLength": ${posBytes.size} }],
            |  "bufferViews": [{ "buffer": 0, "byteOffset": 0, "byteLength": ${posBytes.size} }],
            |  "accessors": [{ "bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3" }],
            |  "meshes": [{ "primitives": [{ "attributes": { "POSITION": 0 } }] }]
            |}
        """.trimMargin()
        val glbBytes = buildGlbBytes(json, posBytes)

        val vrmReport = ModelImporter.importFromBytes(null, "anime_avatar.vrm", glbBytes)
        assertTrue("Expected .vrm to import: ${vrmReport.notes}", vrmReport.supported)
        assertEquals("VRM", vrmReport.format)
        assertEquals(1, vrmReport.triangleCount)
        assertTrue(vrmReport.notes.any { it.contains("VRM", ignoreCase = true) })

        // Even when Android SAF strips the .vrm extension, GLB sniffing + VRM extension tag detects VRM
        val sniffedReport = ModelImporter.importFromBytes(null, "document_9001", glbBytes)
        assertTrue("Expected extensionless VRM to import: ${sniffedReport.notes}", sniffedReport.supported)
        assertEquals("VRM", sniffedReport.format)
        assertEquals(1, sniffedReport.triangleCount)
    }

    @Test
    fun `3mf archive parses 3D model XML with multiple meshes both by extension and via extensionless ZIP sniffing`() {
        val modelXml = """
            |<?xml version="1.0" encoding="UTF-8"?>
            |<model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">
            |  <resources>
            |    <object id="1" type="model">
            |      <mesh>
            |        <vertices>
            |          <vertex x="0" y="0" z="0" />
            |          <vertex x="1" y="0" z="0" />
            |          <vertex x="0" y="1" z="0" />
            |        </vertices>
            |        <triangles>
            |          <triangle v1="0" v2="1" v3="2" />
            |        </triangles>
            |      </mesh>
            |    </object>
            |    <object id="2" type="model">
            |      <mesh>
            |        <vertices>
            |          <vertex x="0" y="0" z="1" />
            |          <vertex x="1" y="0" z="1" />
            |          <vertex x="1" y="1" z="1" />
            |          <vertex x="0" y="1" z="1" />
            |        </vertices>
            |        <triangles>
            |          <triangle v1="0" v2="1" v3="2" />
            |          <triangle v1="0" v2="2" v3="3" />
            |        </triangles>
            |      </mesh>
            |    </object>
            |  </resources>
            |</model>
        """.trimMargin()
        val threeMfBytes = buildZipBytes(
            "[Content_Types].xml" to "<Types/>".toByteArray(Charsets.UTF_8),
            "3D/3dmodel.model" to modelXml.toByteArray(Charsets.UTF_8)
        )

        val report = ModelImporter.importFromBytes(null, "bracket_part.3mf", threeMfBytes)
        assertTrue("Expected .3mf to import: ${report.notes}", report.supported)
        assertEquals("3MF", report.format)
        assertEquals(2, report.meshCount)
        assertEquals(7, report.vertexCount)
        assertEquals(3, report.triangleCount)
        assertNotNull(report.importedNode?.mesh)

        // Extensionless SAF URI sniffed via PK ZIP magic should also route into 3MF XML parser
        val sniffedReport = ModelImporter.importFromBytes(null, "opaque_3mf_file", threeMfBytes)
        assertTrue("Expected extensionless 3MF to import: ${sniffedReport.notes}", sniffedReport.supported)
        assertEquals("3MF", sniffedReport.format)
        assertEquals(3, sniffedReport.triangleCount)
    }

    @Test
    fun `off ASCII cube parses and fan-triangulates quads both by extension and via extensionless content sniffing`() {
        val offText = """
            |${'\uFEFF'}# Unit cube in Object File Format
            |OFF
            |8 6 0
            |0.0 0.0 0.0
            |1.0 0.0 0.0
            |1.0 1.0 0.0
            |0.0 1.0 0.0
            |0.0 0.0 1.0
            |1.0 0.0 1.0
            |1.0 1.0 1.0
            |0.0 1.0 1.0
            |4 0 1 2 3 255 0 0
            |4 4 5 6 7
            |4 0 1 5 4
            |4 2 3 7 6
            |4 0 3 7 4
            |4 1 2 6 5
        """.trimMargin()
        val offBytes = offText.toByteArray(Charsets.UTF_8)

        val report = ModelImporter.importFromBytes(null, "unit_cube.off", offBytes)
        assertTrue("Expected .off cube to import: ${report.notes}", report.supported)
        assertEquals("OFF", report.format)
        assertEquals(8, report.vertexCount)
        assertEquals(12, report.triangleCount) // 6 quads -> 12 triangles
        assertNotNull(report.importedNode?.mesh)

        val sniffedReport = ModelImporter.importFromBytes(null, "opaque_off_item", offBytes)
        assertTrue("Expected extensionless OFF to be sniffed and parsed: ${sniffedReport.notes}", sniffedReport.supported)
        assertEquals("OFF", sniffedReport.format)
        assertEquals(12, sniffedReport.triangleCount)
    }

    @Test
    fun `draco-only glTF returns unsupported with clear Draco explanation and no crash`() {
        val dracoGltf = """
            |{
            |  "asset": { "version": "2.0" },
            |  "extensionsUsed": ["KHR_draco_mesh_compression"],
            |  "extensionsRequired": ["KHR_draco_mesh_compression"],
            |  "meshes": [
            |    {
            |      "primitives": [
            |        {
            |          "attributes": { "POSITION": 0 },
            |          "extensions": {
            |            "KHR_draco_mesh_compression": { "bufferView": 0, "attributes": { "POSITION": 0 } }
            |          }
            |        }
            |      ]
            |    }
            |  ]
            |}
        """.trimMargin()

        val report = ModelImporter.importFromBytes(null, "compressed_hero.gltf", dracoGltf.toByteArray(Charsets.UTF_8))
        assertFalse(report.supported)
        assertNull(report.importedNode)
        assertTrue(
            "Expected clear Draco message, got: ${report.notes}",
            report.notes.any { it.contains("Draco", ignoreCase = true) && it.contains("Blender", ignoreCase = true) }
        )
    }

    @Test
    fun `adaptive import limit returns 150 MB on largeHeap and 96 MB on low-RAM devices`() {
        val largeHeapBytes = 512L * 1024 * 1024
        val lowRamHeapBytes = 256L * 1024 * 1024

        assertEquals(150 * 1024 * 1024, ModelImporter.computeSafeImportLimitBytes(largeHeapBytes))
        assertEquals(96 * 1024 * 1024, ModelImporter.computeSafeImportLimitBytes(lowRamHeapBytes))
    }

    @Test
    fun `native blend inspector reports honest block counts without faking a dummy mannequin`() {
        val blendBytes = buildSyntheticBlendFile(
            version = "306",
            blockCodes = listOf("ME", "ME", "OB", "AR", "MA", "MA", "IM", "ENDB")
        )

        val report = ModelImporter.importFromBytes(null, "custom_dragon.blend", blendBytes)
        assertFalse("Native .blend should honestly report supported=false", report.supported)
        assertNull("Native .blend must not substitute a fake dummy mannequin", report.importedNode)
        assertEquals("BLEND v3.06", report.format)
        assertEquals(2, report.meshCount)
        assertEquals(2, report.materialCount)
        assertEquals(1, report.textureCount)
        assertEquals(1, report.boneCount)
        assertTrue(
            "Expected .glb/.obj export guidance in notes: ${report.notes}",
            report.notes.any { it.contains(".glb", ignoreCase = true) && it.contains(".obj", ignoreCase = true) }
        )
    }

    private fun buildZipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun buildGlbBytes(jsonString: String, binPayload: ByteArray): ByteArray {
        val rawJson = jsonString.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - (rawJson.size % 4)) % 4
        val jsonChunkLen = rawJson.size + jsonPad
        val binPad = (4 - (binPayload.size % 4)) % 4
        val binChunkLen = binPayload.size + binPad
        val totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen

        return ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN).apply {
            // GLB header
            put('g'.code.toByte()); put('l'.code.toByte()); put('T'.code.toByte()); put('F'.code.toByte())
            putInt(2)
            putInt(totalLen)
            // JSON chunk
            putInt(jsonChunkLen)
            putInt(0x4E4F534A)
            put(rawJson)
            repeat(jsonPad) { put(0x20.toByte()) }
            // BIN chunk
            putInt(binChunkLen)
            putInt(0x004E4942)
            put(binPayload)
            repeat(binPad) { put(0x00.toByte()) }
        }.array()
    }

    private fun buildSyntheticBlendFile(version: String, blockCodes: List<String>): ByteArray {
        val bheadSize = 24 // 64-bit little-endian ('-' and 'v')
        val out = ByteArrayOutputStream()
        out.write("BLENDER-v$version".toByteArray(Charsets.US_ASCII))
        for (code in blockCodes) {
            val bhead = ByteBuffer.allocate(bheadSize).order(ByteOrder.LITTLE_ENDIAN)
            val codeBytes = code.toByteArray(Charsets.US_ASCII)
            for (i in 0 until 4) {
                bhead.put(i, if (i < codeBytes.size) codeBytes[i] else 0)
            }
            bhead.putInt(4, 0) // blockLen = 0
            out.write(bhead.array())
        }
        return out.toByteArray()
    }
}
