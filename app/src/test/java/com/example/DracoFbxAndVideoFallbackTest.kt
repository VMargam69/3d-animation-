package com.example

import android.media.MediaFormat
import android.util.Base64
import com.example.engine.io.DecodedDracoMesh
import com.example.engine.io.ModelImporter
import com.example.engine.io.NativeDracoBridge
import com.example.engine.io.VideoExportRequest
import com.example.engine.io.VideoExporter
import com.example.engine.model.ExportResolution
import com.example.engine.model.VideoCodec
import org.junit.Assert.assertArrayEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DracoFbxAndVideoFallbackTest {

    @Test
    fun `nativeDracoBridge and modelImporter handle JVM unavailable and corrupt Draco payloads without crashing`() {
        // On JVM unit tests, native .so is unavailable and must degrade cleanly without UnsatisfiedLinkError
        assertFalse(NativeDracoBridge.isDracoAvailable)
        assertNull(NativeDracoBridge.decodeDracoMesh(ByteArray(0)))
        assertNull(NativeDracoBridge.decodeDracoMesh(byteArrayOf(0x44, 0x52, 0x41, 0x43, 0x4F, 0x00, 0x7F)))

        val corruptDracoBytes = byteArrayOf(0x44, 0x52, 0x41, 0x43, 0x4F, 0x02, 0x01, 0x00, 0x55, 0x22)
        val b64 = Base64.encodeToString(corruptDracoBytes, Base64.NO_WRAP)
        val dracoGltf = """
            |{
            |  "asset": { "version": "2.0" },
            |  "extensionsUsed": ["KHR_draco_mesh_compression"],
            |  "extensionsRequired": ["KHR_draco_mesh_compression"],
            |  "buffers": [{ "uri": "data:application/octet-stream;base64,$b64", "byteLength": ${corruptDracoBytes.size} }],
            |  "bufferViews": [{ "buffer": 0, "byteOffset": 0, "byteLength": ${corruptDracoBytes.size} }],
            |  "accessors": [{ "componentType": 5126, "count": 3, "type": "VEC3" }],
            |  "meshes": [{
            |    "primitives": [{
            |      "attributes": { "POSITION": 0 },
            |      "extensions": {
            |        "KHR_draco_mesh_compression": {
            |          "bufferView": 0,
            |          "attributes": { "POSITION": 0 }
            |        }
            |      }
            |    }]
            |  }]
            |}
        """.trimMargin()

        val report = ModelImporter.importFromBytes(null, "corrupt_draco.gltf", dracoGltf.toByteArray(Charsets.UTF_8))
        assertFalse(report.supported)
        assertNull(report.importedNode)
        assertTrue(
            "Expected clear Draco fallback explanation, got: ${report.notes}",
            report.notes.any { it.contains("Draco", ignoreCase = true) }
        )
    }

    @Test
    fun `modelImporter invokes NativeDracoBridge with exact bufferView slice, attribute IDs, and applies node world transform`() {
        val dracoPayload = byteArrayOf(0x44, 0x52, 0x41, 0x43, 0x4F, 0x10, 0x20, 0x30)
        // Prefix 4 padding bytes in buffer to verify byteOffset slicing
        val fullBuf = byteArrayOf(0x01, 0x02, 0x03, 0x04) + dracoPayload
        val b64 = Base64.encodeToString(fullBuf, Base64.NO_WRAP)

        // Two nodes: Root at origin + Child translated by +2.0 on X -> combined X span 3.0 (scale=1.0, offset=+2.0)
        val dracoGltf = """
            |{
            |  "asset": { "version": "2.0" },
            |  "extensionsUsed": ["KHR_draco_mesh_compression"],
            |  "scene": 0,
            |  "scenes": [{ "nodes": [0] }],
            |  "nodes": [
            |    { "name": "Root", "mesh": 0, "children": [1] },
            |    { "name": "ShiftedChild", "mesh": 0, "translation": [2.0, 0.0, 0.0] }
            |  ],
            |  "buffers": [{ "uri": "data:application/octet-stream;base64,$b64", "byteLength": ${fullBuf.size} }],
            |  "bufferViews": [{ "buffer": 0, "byteOffset": 4, "byteLength": ${dracoPayload.size} }],
            |  "accessors": [{ "componentType": 5126, "count": 3, "type": "VEC3" }],
            |  "meshes": [{
            |    "primitives": [{
            |      "attributes": { "POSITION": 0 },
            |      "extensions": {
            |        "KHR_draco_mesh_compression": {
            |          "bufferView": 0,
            |          "attributes": { "POSITION": 3, "NORMAL": 4, "TEXCOORD_0": 5 }
            |        }
            |      }
            |    }]
            |  }]
            |}
        """.trimMargin()

        var capturedBytes: ByteArray? = null
        var capturedPosId = -99
        var capturedNormId = -99
        var capturedUvId = -99
        var invokeCount = 0

        try {
            NativeDracoBridge.testDecoderOverride = { bytes, posId, normId, uvId, _, _ ->
                invokeCount++
                capturedBytes = bytes
                capturedPosId = posId
                capturedNormId = normId
                capturedUvId = uvId
                DecodedDracoMesh(
                    positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
                    normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
                    uvs = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f),
                    jointIndices = null,
                    jointWeights = null,
                    indices = intArrayOf(0, 1, 2)
                )
            }

            val report = ModelImporter.importFromBytes(null, "draco_scene.gltf", dracoGltf.toByteArray(Charsets.UTF_8))
            assertTrue("Expected Draco glTF to decode and import: ${report.notes}", report.supported)
            assertEquals(2, invokeCount)
            assertArrayEquals(dracoPayload, capturedBytes)
            assertEquals(3, capturedPosId)
            assertEquals(4, capturedNormId)
            assertEquals(5, capturedUvId)
            assertEquals(2, report.triangleCount)
            assertTrue(report.notes.any { it.contains("Draco", ignoreCase = true) })

            val mesh = report.importedNode?.mesh
            assertNotNull(mesh)
            val rootX = mesh!!.vertices[0]
            val childX = mesh.vertices[3 * 3]
            assertEquals(2.0f, childX - rootX, 1e-4f)
        } finally {
            NativeDracoBridge.testDecoderOverride = null
        }
    }

    @Test
    fun `hardened ASCII parseFbx handles multi-mesh, negative polygon-end indices, quad and ngon fan triangulation safely`() {
        val fbxAscii = """
            |; FBX 7.4.0 project file
            |Objects: {
            |    Geometry: 100, "Geometry::GuideCurve", "Shape" {
            |        Vertices: *6 {
            |            a: 0,0,0, 1,0,0
            |        }
            |    }
            |    Geometry: 200, "Geometry::QuadMesh", "Mesh" {
            |        Vertices: *12 {
            |            a: 0,0,0, 1,0,0, 1,1,0, 0,1,0
            |        }
            |        PolygonVertexIndex: *4 {
            |            a: 0,1,2,-4
            |        }
            |    }
            |    Geometry: 300, "Geometry::PentagonAndMalformed", "Mesh" {
            |        Vertices: *15 {
            |            a: 2,0,0, 3,0,0, 3.5,1,0, 2.5,1.5,0, 1.5,1,0
            |        }
            |        PolygonVertexIndex: *10 {
            |            a: 0,1,2,3,-5, 0,-2, 99,100,-2147483648
            |        }
            |    }
            |}
        """.trimMargin()

        val report = ModelImporter.importFromBytes(null, "multi_mesh_ngon.fbx", fbxAscii.toByteArray(Charsets.UTF_8))
        assertTrue("Expected hardened ASCII FBX to import: ${report.notes}", report.supported)
        assertEquals("FBX", report.format)
        assertEquals(2, report.meshCount)
        // Quad (2 tris) + Pentagon (3 tris) = 5 triangles; malformed 2-vert & OOB polygons skipped cleanly
        assertEquals(5, report.triangleCount)
        assertNotNull(report.importedNode?.mesh)
    }

    @Test
    fun `hardened Binary parseFbx handles multi-mesh geometry and fails gracefully on malformed compressed payloads`() {
        // 1. Valid multi-mesh Binary FBX 7400 (2 Geometry blocks: quad + triangle)
        val quadVerts = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 0.0)
        val quadPolys = intArrayOf(0, 1, 2, -4)
        val triVerts = doubleArrayOf(2.0, 0.0, 0.0, 3.0, 0.0, 0.0, 2.0, 1.0, 0.0)
        val triPolys = intArrayOf(0, 1, -3)

        val validBinary = buildBinaryFbx7400(
            listOf(
                buildFbxGeometryNode(quadVerts, quadPolys),
                buildFbxGeometryNode(triVerts, triPolys)
            )
        )
        val validReport = ModelImporter.importFromBytes(null, "two_meshes.fbx", validBinary)
        assertTrue("Expected multi-mesh Binary FBX to import: ${validReport.notes}", validReport.supported)
        assertEquals(2, validReport.meshCount)
        assertEquals(3, validReport.triangleCount)

        // 2. Corrupted zlib compression block inside Binary FBX -> graceful failure, no crash
        val corruptBinary = buildBinaryFbx7400WithCorruptCompression()
        val corruptReport = ModelImporter.importFromBytes(null, "corrupt_zlib.fbx", corruptBinary)
        assertFalse(corruptReport.supported)
        assertNull(corruptReport.importedNode)
        assertTrue(
            "Expected clear malformed/compressed FBX note, got: ${corruptReport.notes}",
            corruptReport.notes.any { it.contains("compressed", ignoreCase = true) || it.contains("malformed", ignoreCase = true) }
        )
    }

    @Test
    fun `videoExporter buildEncoderFallbackPlan produces exact 4-tier chain ending in 16-aligned 720p 30fps software codecs`() {
        val request4k60 = VideoExportRequest(
            resolution = ExportResolution.UHD_4K,
            fps = 60,
            videoCodec = VideoCodec.AUTO
        )
        val plan = VideoExporter.buildEncoderFallbackPlan(request4k60, 60)

        assertEquals(5, plan.size)
        // Tier 1: Default hardware encoder at requested resolution/codec
        assertEquals(1, plan[0].tier)
        assertNull(plan[0].explicitCodecName)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_HEVC, plan[0].mimeType)
        assertFalse(plan[0].require16Aligned)
        assertFalse(plan[0].conservativeFlagsOnly)

        // Tier 2: Default hardware H.264 with strict 16-alignment and conservative flags
        assertEquals(2, plan[1].tier)
        assertNull(plan[1].explicitCodecName)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, plan[1].mimeType)
        assertTrue(plan[1].require16Aligned)
        assertTrue(plan[1].conservativeFlagsOnly)
        assertEquals(0, plan[1].targetWidth % 16)
        assertEquals(0, plan[1].targetHeight % 16)

        // Tier 3: Explicit Android Software H.264 c2.android.avc.encoder
        assertEquals(3, plan[2].tier)
        assertEquals(VideoExporter.SOFTWARE_AVC_CODEC_C2, plan[2].explicitCodecName)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, plan[2].mimeType)
        assertTrue(plan[2].require16Aligned)
        assertTrue(plan[2].conservativeFlagsOnly)
        assertEquals(0, plan[2].targetWidth % 16)
        assertEquals(0, plan[2].targetHeight % 16)

        // Tier 4: Emergency 720p/30fps Software H.264 (c2.android.avc.encoder -> OMX.google.h264.encoder)
        val tier4 = plan.filter { it.tier == 4 }
        assertEquals(2, tier4.size)
        assertEquals(VideoExporter.SOFTWARE_AVC_CODEC_C2, tier4[0].explicitCodecName)
        assertEquals(VideoExporter.SOFTWARE_AVC_CODEC_OMX, tier4[1].explicitCodecName)
        for (emerg in tier4) {
            assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, emerg.mimeType)
            assertEquals(1280, emerg.targetWidth)
            assertEquals(720, emerg.targetHeight)
            assertEquals(0, emerg.targetWidth % 16)
            assertEquals(0, emerg.targetHeight % 16)
            assertEquals(30, emerg.fps)
            assertTrue(emerg.require16Aligned)
            assertTrue(emerg.conservativeFlagsOnly)
        }

        // Portrait 9:16 1080x1920 @ 60fps clamps emergency tier to portrait 720x1280 @ 30fps (16-aligned)
        val portraitPlan = VideoExporter.buildEncoderFallbackPlan(
            VideoExportRequest(resolution = ExportResolution.REEL_1080, fps = 60),
            60
        )
        val portraitEmerg = portraitPlan.last()
        assertEquals(4, portraitEmerg.tier)
        assertEquals(720, portraitEmerg.targetWidth)
        assertEquals(1280, portraitEmerg.targetHeight)
        assertEquals(30, portraitEmerg.fps)
        assertEquals(0, portraitEmerg.targetWidth % 16)
        assertEquals(0, portraitEmerg.targetHeight % 16)
    }

    @Test
    fun `videoExporter 16-aligned dimension helpers always produce multiples of 16 across all aspect ratios`() {
        val testPairs = listOf(
            854 to 480,
            1280 to 720,
            1920 to 1080,
            2560 to 1440,
            3840 to 2160,
            1080 to 1920,
            1080 to 1080,
            1366 to 768,
            777 to 555,
            333 to 601
        )
        for ((w, h) in testPairs) {
            val (aw, ah) = VideoExporter.computeAspectPreservingDimensions(w, h, 16, 16)
            assertEquals("Expected width % 16 == 0 for ${w}x${h}, got $aw", 0, aw % 16)
            assertEquals("Expected height % 16 == 0 for ${w}x${h}, got $ah", 0, ah % 16)
            assertTrue(aw >= 16 && ah >= 16)

            val (cw, ch) = VideoExporter.computeClampedAspectDimensions(w, h, 1280, 720, 16, 16)
            assertEquals("Expected clamped width % 16 == 0 for ${w}x${h}, got $cw", 0, cw % 16)
            assertEquals("Expected clamped height % 16 == 0 for ${w}x${h}, got $ch", 0, ch % 16)
            assertTrue("Clamped width $cw exceeded 1280", cw <= 1280)
            assertTrue("Clamped height $ch exceeded 720", ch <= 720)
        }
    }

    // --- Synthetic Binary FBX 7400 builders for deterministic unit tests ---

    private fun buildBinaryFbx7400(nodes: List<(Int) -> ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("Kaydara FBX Binary  \u0000\u001a\u0000".toByteArray(Charsets.ISO_8859_1))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(7400).array())
        for (builder in nodes) {
            val nodeBytes = builder(out.size())
            out.write(nodeBytes)
        }
        out.write(ByteArray(13)) // null sentinel
        return out.toByteArray()
    }

    private fun buildFbxGeometryNode(verts: DoubleArray, polys: IntArray): (Int) -> ByteArray = { startOffset ->
        val headerSize = 13
        val name = "Geometry".toByteArray(Charsets.UTF_8)
        val childStart = startOffset + headerSize + name.size

        val vPayload = ByteBuffer.allocate(1 + 12 + verts.size * 8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('d'.code.toByte())
            putInt(verts.size)
            putInt(0) // uncompressed
            putInt(verts.size * 8)
            verts.forEach { putDouble(it) }
        }.array()
        val vNode = buildSimpleFbxNode7400("Vertices", 1, vPayload, childStart)

        val pPayload = ByteBuffer.allocate(1 + 12 + polys.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('i'.code.toByte())
            putInt(polys.size)
            putInt(0) // uncompressed
            putInt(polys.size * 4)
            polys.forEach { putInt(it) }
        }.array()
        val pNode = buildSimpleFbxNode7400("PolygonVertexIndex", 1, pPayload, childStart + vNode.size)

        val children = vNode + pNode + ByteArray(13)
        val endOffset = childStart + children.size
        ByteBuffer.allocate(headerSize + name.size + children.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(endOffset)
            putInt(0)
            putInt(0)
            put(name.size.toByte())
            put(name)
            put(children)
        }.array()
    }

    private fun buildSimpleFbxNode7400(nameStr: String, numProps: Int, propBytes: ByteArray, startOffset: Int): ByteArray {
        val headerSize = 13
        val name = nameStr.toByteArray(Charsets.UTF_8)
        val endOffset = startOffset + headerSize + name.size + propBytes.size
        return ByteBuffer.allocate(headerSize + name.size + propBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(endOffset)
            putInt(numProps)
            putInt(propBytes.size)
            put(name.size.toByte())
            put(name)
            put(propBytes)
        }.array()
    }

    private fun buildBinaryFbx7400WithCorruptCompression(): ByteArray {
        val corruptPayload = ByteBuffer.allocate(1 + 12 + 8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('d'.code.toByte())
            putInt(9)
            putInt(1) // encoding = 1 (zlib), followed by invalid non-zlib garbage bytes
            putInt(8)
            putLong(0x1122334455667788L)
        }.array()

        return buildBinaryFbx7400(
            listOf { startOffset ->
                val headerSize = 13
                val name = "Geometry".toByteArray(Charsets.UTF_8)
                val childStart = startOffset + headerSize + name.size
                val vNode = buildSimpleFbxNode7400("Vertices", 1, corruptPayload, childStart)
                val children = vNode + ByteArray(13)
                val endOffset = childStart + children.size
                ByteBuffer.allocate(headerSize + name.size + children.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(endOffset)
                    putInt(0)
                    putInt(0)
                    put(name.size.toByte())
                    put(name)
                    put(children)
                }.array()
            }
        )
    }
}
