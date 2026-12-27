package com.example.engine.io

import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * JNI bridge + desktop JVM ASCII fallback for importing Binary & ASCII `.fbx` scenes
 * via `ufbx v0.25.0` (MIT License).
 */
object NativeFbxImportBridge {

    val isNativeAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeLoadFbxBytes(fbxBytes: ByteArray, scale: Float): ByteArray?

    private const val MAGIC_DFBX = 0x44464258 // 'DFBX'
    private const val MAX_TOTAL_TRIS = 250_000

    data class FbxImportResult(
        val ok: Boolean,
        val nodes: List<SceneNode>,
        val meshCount: Int,
        val triangleCount: Int,
        val usedNative: Boolean,
        val error: String? = null
    )

    fun importFbxFile(
        file: File,
        scale: Float = 1.0f,
        namePrefix: String = ""
    ): FbxImportResult {
        if (!file.exists() || !file.isFile) {
            return FbxImportResult(
                ok = false,
                nodes = emptyList(),
                meshCount = 0,
                triangleCount = 0,
                usedNative = false,
                error = "FBX file not found: ${file.path}"
            )
        }
        return try {
            importFbxBytes(file.readBytes(), scale = scale, namePrefix = namePrefix)
        } catch (t: Throwable) {
            FbxImportResult(
                ok = false,
                nodes = emptyList(),
                meshCount = 0,
                triangleCount = 0,
                usedNative = false,
                error = t.message ?: "Failed reading FBX file"
            )
        }
    }

    fun importFbxBytes(
        bytes: ByteArray,
        scale: Float = 1.0f,
        namePrefix: String = ""
    ): FbxImportResult {
        if (bytes.isEmpty()) {
            return FbxImportResult(false, emptyList(), 0, 0, false, "Empty FBX payload")
        }
        val safeScale = if (scale.isFinite() && scale > 0f) scale.coerceIn(1e-4f, 1000f) else 1.0f

        if (isNativeAvailable) {
            val dfbx = try {
                nativeLoadFbxBytes(bytes, safeScale)
            } catch (_: UnsatisfiedLinkError) {
                null
            }
            if (dfbx != null && dfbx.size >= 8) {
                val parsed = parseDfbxBuffer(dfbx, namePrefix)
                if (parsed.ok) return parsed
            }
            return FbxImportResult(
                ok = false,
                nodes = emptyList(),
                meshCount = 0,
                triangleCount = 0,
                usedNative = true,
                error = "Native FBX loader rejected payload"
            )
        }

        // Pure-Kotlin ASCII FBX fallback for desktop JVM unit tests
        return parseAsciiFbxFallback(bytes, safeScale, namePrefix)
    }

    private fun parseDfbxBuffer(data: ByteArray, namePrefix: String): FbxImportResult {
        return try {
            val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.remaining() < 8) {
                return FbxImportResult(false, emptyList(), 0, 0, true, "DFBX header truncated")
            }
            val magic = bb.int
            if (magic != MAGIC_DFBX) {
                return FbxImportResult(false, emptyList(), 0, 0, true, "Invalid DFBX magic")
            }
            val meshCount = bb.int.coerceAtLeast(0)
            val nodes = ArrayList<SceneNode>(meshCount)
            var totalTris = 0

            for (mi in 0 until meshCount) {
                if (bb.remaining() < 4) break
                val nameLen = bb.int.coerceIn(0, bb.remaining())
                val nameBytes = ByteArray(nameLen)
                bb.get(nameBytes)
                val rawName = String(nameBytes, Charsets.UTF_8).ifBlank { "FbxMesh_$mi" }
                val nodeName = if (namePrefix.isNotBlank()) "${namePrefix}_$rawName" else rawName

                if (bb.remaining() < 24) break
                val r = (bb.float.coerceIn(0f, 1f) * 255f + 0.5f).toLong().coerceIn(0L, 255L)
                val g = (bb.float.coerceIn(0f, 1f) * 255f + 0.5f).toLong().coerceIn(0L, 255L)
                val b = (bb.float.coerceIn(0f, 1f) * 255f + 0.5f).toLong().coerceIn(0L, 255L)
                val rough = bb.float.coerceIn(0.04f, 1.0f)
                val metal = bb.float.coerceIn(0f, 1f)
                val colorHex = (0xFFL shl 24) or (r shl 16) or (g shl 8) or b

                val vertCount = bb.int.coerceAtLeast(0)
                val positions = FloatArray(vertCount * 3)
                for (i in positions.indices) positions[i] = bb.float
                val normals = FloatArray(vertCount * 3)
                for (i in normals.indices) normals[i] = bb.float
                val uvs = FloatArray(vertCount * 2)
                for (i in uvs.indices) uvs[i] = bb.float

                val triCount = bb.int.coerceAtLeast(0)
                val indices = IntArray(triCount * 3)
                for (i in indices.indices) indices[i] = bb.int

                if (vertCount >= 3 && triCount >= 1) {
                    totalTris += triCount
                    nodes.add(
                        SceneNode(
                            name = nodeName,
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUSTOM,
                            transform = Transform3D(),
                            mesh = MeshData(
                                vertices = positions,
                                normals = normals,
                                uvs = uvs,
                                indices = indices
                            ),
                            material = MaterialData(
                                name = "${nodeName}_Mat",
                                baseColor = colorHex,
                                roughness = rough,
                                metallic = metal
                            )
                        )
                    )
                }
            }
            FbxImportResult(
                ok = nodes.isNotEmpty(),
                nodes = nodes,
                meshCount = nodes.size,
                triangleCount = totalTris,
                usedNative = true,
                error = if (nodes.isEmpty()) "No valid meshes in FBX" else null
            )
        } catch (t: Throwable) {
            FbxImportResult(false, emptyList(), 0, 0, true, t.message ?: "Failed decoding DFBX buffer")
        }
    }

    private fun parseAsciiFbxFallback(
        bytes: ByteArray,
        scale: Float,
        namePrefix: String
    ): FbxImportResult {
        val text = String(bytes, Charsets.UTF_8)
        val vertRegex = Regex("""Vertices\s*:\s*\*\d+\s*\{\s*a\s*:\s*([^}]*)\}""", setOf(RegexOption.DOT_MATCHES_ALL))
        val idxRegex = Regex("""PolygonVertexIndex\s*:\s*\*\d+\s*\{\s*a\s*:\s*([^}]*)\}""", setOf(RegexOption.DOT_MATCHES_ALL))
        val geoNameRegex = Regex("""Geometry\s*:\s*\d+\s*,\s*"Geometry::([^"]*)"""")

        val vertMatches = vertRegex.findAll(text).toList()
        val idxMatches = idxRegex.findAll(text).toList()
        if (vertMatches.isEmpty() || idxMatches.isEmpty()) {
            return FbxImportResult(
                ok = false,
                nodes = emptyList(),
                meshCount = 0,
                triangleCount = 0,
                usedNative = false,
                error = "No ASCII FBX Geometry blocks found"
            )
        }

        val names = geoNameRegex.findAll(text).map { it.groupValues[1].ifBlank { "FbxMesh" } }.toList()
        val count = min(vertMatches.size, idxMatches.size)
        val nodes = ArrayList<SceneNode>(count)
        var totalTris = 0

        for (mi in 0 until count) {
            if (totalTris >= MAX_TOTAL_TRIS) break
            val rawVerts = parseFloatList(vertMatches[mi].groupValues[1])
            val rawIdx = parseIntList(idxMatches[mi].groupValues[1])
            val vCount = rawVerts.size / 3
            if (vCount < 3 || rawIdx.size < 3) continue

            val positions = FloatArray(vCount * 3)
            for (i in 0 until vCount * 3) {
                positions[i] = rawVerts[i] * scale
            }

            val triList = ArrayList<Int>(rawIdx.size * 2)
            val poly = ArrayList<Int>(8)
            for (raw in rawIdx) {
                val isEnd = raw < 0
                val idx = if (isEnd) -raw - 1 else raw
                if (idx in 0 until vCount) {
                    poly.add(idx)
                }
                if (isEnd) {
                    if (poly.size >= 3) {
                        val root = poly[0]
                        for (k in 1 until poly.size - 1) {
                            if (totalTris >= MAX_TOTAL_TRIS) break
                            triList.add(root)
                            triList.add(poly[k])
                            triList.add(poly[k + 1])
                            totalTris++
                        }
                    }
                    poly.clear()
                }
            }
            if (triList.size < 3) continue

            val indices = IntArray(triList.size) { triList[it] }
            val normals = computeSmoothNormals(positions, indices)
            val uvs = FloatArray(vCount * 2)
            val baseName = names.getOrNull(mi)?.takeIf { it.isNotBlank() } ?: "FbxMesh_$mi"
            val nodeName = if (namePrefix.isNotBlank()) "${namePrefix}_$baseName" else baseName

            nodes.add(
                SceneNode(
                    name = nodeName,
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(),
                    mesh = MeshData(
                        vertices = positions,
                        normals = normals,
                        uvs = uvs,
                        indices = indices
                    ),
                    material = MaterialData(
                        name = "${nodeName}_Mat",
                        baseColor = 0xFFCBD5E1,
                        roughness = 0.45f,
                        metallic = 0.0f
                    )
                )
            )
        }

        return FbxImportResult(
            ok = nodes.isNotEmpty(),
            nodes = nodes,
            meshCount = nodes.size,
            triangleCount = totalTris,
            usedNative = false,
            error = if (nodes.isEmpty()) "No valid triangles parsed from ASCII FBX" else null
        )
    }

    private fun parseFloatList(raw: String): FloatArray {
        val tokens = raw.split(',', ' ', '\n', '\r', '\t')
        val out = ArrayList<Float>(tokens.size)
        for (tok in tokens) {
            if (tok.isEmpty()) continue
            val v = tok.toFloatOrNull()
            if (v != null && v.isFinite()) out.add(v)
        }
        return FloatArray(out.size) { out[it] }
    }

    private fun parseIntList(raw: String): IntArray {
        val tokens = raw.split(',', ' ', '\n', '\r', '\t')
        val out = ArrayList<Int>(tokens.size)
        for (tok in tokens) {
            if (tok.isEmpty()) continue
            val v = tok.toIntOrNull()
            if (v != null) out.add(v)
        }
        return IntArray(out.size) { out[it] }
    }

    private fun computeSmoothNormals(positions: FloatArray, indices: IntArray): FloatArray {
        val normals = FloatArray(positions.size)
        val fCount = indices.size / 3
        for (f in 0 until fCount) {
            val i0 = indices[f * 3] * 3
            val i1 = indices[f * 3 + 1] * 3
            val i2 = indices[f * 3 + 2] * 3
            val e1x = positions[i1] - positions[i0]
            val e1y = positions[i1 + 1] - positions[i0 + 1]
            val e1z = positions[i1 + 2] - positions[i0 + 2]
            val e2x = positions[i2] - positions[i0]
            val e2y = positions[i2 + 1] - positions[i0 + 1]
            val e2z = positions[i2 + 2] - positions[i0 + 2]
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            normals[i0] += nx; normals[i0 + 1] += ny; normals[i0 + 2] += nz
            normals[i1] += nx; normals[i1 + 1] += ny; normals[i1 + 2] += nz
            normals[i2] += nx; normals[i2 + 1] += ny; normals[i2 + 2] += nz
        }
        val vCount = positions.size / 3
        for (v in 0 until vCount) {
            val b = v * 3
            val len = sqrt(normals[b] * normals[b] + normals[b + 1] * normals[b + 1] + normals[b + 2] * normals[b + 2])
            if (len > 1e-6f && len.isFinite()) {
                normals[b] /= len
                normals[b + 1] /= len
                normals[b + 2] /= len
            } else {
                normals[b] = 0f; normals[b + 1] = 1f; normals[b + 2] = 0f
            }
        }
        return normals
    }
}
