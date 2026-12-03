package com.example.engine.model

import kotlin.math.abs

/**
 * 100% Offline Procedural Extruded 3D Text Mesh Generator for DraftRig 3D.
 * Converts any ASCII/uppercase title string (e.g., "YOUR TEXT") into clean, solid extruded 3D
 * vector-stroke geometry with proper front, back, and beveled side normals + UVs compatible
 * with OpenGL ES 3.0 PBR materials, shadows, and timeline keyframe animation.
 */
object Text3DMeshFactory {

    // Normalized glyph stroke segments in [0..1] x [0..1] cell space: (x0, y0, x1, y1)
    private val GLYPHS: Map<Char, List<FloatArray>> = mapOf(
        'A' to listOf(floatArrayOf(0.05f, 0f, 0.5f, 1f), floatArrayOf(0.5f, 1f, 0.95f, 0f), floatArrayOf(0.22f, 0.36f, 0.78f, 0.36f)),
        'B' to listOf(floatArrayOf(0.1f, 0f, 0.1f, 1f), floatArrayOf(0.1f, 1f, 0.78f, 1f), floatArrayOf(0.78f, 1f, 0.88f, 0.75f), floatArrayOf(0.88f, 0.75f, 0.72f, 0.52f), floatArrayOf(0.1f, 0.52f, 0.78f, 0.52f), floatArrayOf(0.78f, 0.52f, 0.92f, 0.25f), floatArrayOf(0.92f, 0.25f, 0.78f, 0f), floatArrayOf(0.1f, 0f, 0.78f, 0f)),
        'C' to listOf(floatArrayOf(0.9f, 0.85f, 0.65f, 1f), floatArrayOf(0.65f, 1f, 0.25f, 1f), floatArrayOf(0.25f, 1f, 0.1f, 0.72f), floatArrayOf(0.1f, 0.72f, 0.1f, 0.28f), floatArrayOf(0.1f, 0.28f, 0.25f, 0f), floatArrayOf(0.25f, 0f, 0.65f, 0f), floatArrayOf(0.65f, 0f, 0.9f, 0.15f)),
        'D' to listOf(floatArrayOf(0.1f, 0f, 0.1f, 1f), floatArrayOf(0.1f, 1f, 0.65f, 1f), floatArrayOf(0.65f, 1f, 0.92f, 0.72f), floatArrayOf(0.92f, 0.72f, 0.92f, 0.28f), floatArrayOf(0.92f, 0.28f, 0.65f, 0f), floatArrayOf(0.1f, 0f, 0.65f, 0f)),
        'E' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.12f, 1f, 0.9f, 1f), floatArrayOf(0.12f, 0.52f, 0.76f, 0.52f), floatArrayOf(0.12f, 0f, 0.9f, 0f)),
        'F' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.12f, 1f, 0.9f, 1f), floatArrayOf(0.12f, 0.52f, 0.74f, 0.52f)),
        'G' to listOf(floatArrayOf(0.9f, 0.85f, 0.62f, 1f), floatArrayOf(0.62f, 1f, 0.24f, 1f), floatArrayOf(0.24f, 1f, 0.1f, 0.72f), floatArrayOf(0.1f, 0.72f, 0.1f, 0.28f), floatArrayOf(0.1f, 0.28f, 0.26f, 0f), floatArrayOf(0.26f, 0f, 0.88f, 0f), floatArrayOf(0.88f, 0f, 0.88f, 0.48f), floatArrayOf(0.52f, 0.48f, 0.88f, 0.48f)),
        'H' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.88f, 0f, 0.88f, 1f), floatArrayOf(0.12f, 0.5f, 0.88f, 0.5f)),
        'I' to listOf(floatArrayOf(0.2f, 1f, 0.8f, 1f), floatArrayOf(0.5f, 0f, 0.5f, 1f), floatArrayOf(0.2f, 0f, 0.8f, 0f)),
        'J' to listOf(floatArrayOf(0.25f, 1f, 0.85f, 1f), floatArrayOf(0.7f, 1f, 0.7f, 0.22f), floatArrayOf(0.7f, 0.22f, 0.48f, 0f), floatArrayOf(0.48f, 0f, 0.22f, 0f), floatArrayOf(0.22f, 0f, 0.1f, 0.2f)),
        'K' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.88f, 1f, 0.16f, 0.48f), floatArrayOf(0.32f, 0.58f, 0.9f, 0f)),
        'L' to listOf(floatArrayOf(0.14f, 0f, 0.14f, 1f), floatArrayOf(0.14f, 0f, 0.9f, 0f)),
        'M' to listOf(floatArrayOf(0.08f, 0f, 0.08f, 1f), floatArrayOf(0.08f, 1f, 0.5f, 0.32f), floatArrayOf(0.5f, 0.32f, 0.92f, 1f), floatArrayOf(0.92f, 1f, 0.92f, 0f)),
        'N' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.12f, 1f, 0.88f, 0f), floatArrayOf(0.88f, 0f, 0.88f, 1f)),
        'O' to listOf(floatArrayOf(0.25f, 1f, 0.75f, 1f), floatArrayOf(0.75f, 1f, 0.92f, 0.74f), floatArrayOf(0.92f, 0.74f, 0.92f, 0.26f), floatArrayOf(0.92f, 0.26f, 0.75f, 0f), floatArrayOf(0.75f, 0f, 0.25f, 0f), floatArrayOf(0.25f, 0f, 0.08f, 0.26f), floatArrayOf(0.08f, 0.26f, 0.08f, 0.74f), floatArrayOf(0.08f, 0.74f, 0.25f, 1f)),
        'P' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.12f, 1f, 0.76f, 1f), floatArrayOf(0.76f, 1f, 0.9f, 0.78f), floatArrayOf(0.9f, 0.78f, 0.76f, 0.52f), floatArrayOf(0.12f, 0.52f, 0.76f, 0.52f)),
        'Q' to listOf(floatArrayOf(0.25f, 1f, 0.75f, 1f), floatArrayOf(0.75f, 1f, 0.92f, 0.74f), floatArrayOf(0.92f, 0.74f, 0.92f, 0.26f), floatArrayOf(0.92f, 0.26f, 0.75f, 0f), floatArrayOf(0.75f, 0f, 0.25f, 0f), floatArrayOf(0.25f, 0f, 0.08f, 0.26f), floatArrayOf(0.08f, 0.26f, 0.08f, 0.74f), floatArrayOf(0.08f, 0.74f, 0.25f, 1f), floatArrayOf(0.58f, 0.28f, 0.95f, -0.05f)),
        'R' to listOf(floatArrayOf(0.12f, 0f, 0.12f, 1f), floatArrayOf(0.12f, 1f, 0.76f, 1f), floatArrayOf(0.76f, 1f, 0.9f, 0.78f), floatArrayOf(0.9f, 0.78f, 0.76f, 0.52f), floatArrayOf(0.12f, 0.52f, 0.76f, 0.52f), floatArrayOf(0.52f, 0.52f, 0.9f, 0f)),
        'S' to listOf(floatArrayOf(0.88f, 0.86f, 0.65f, 1f), floatArrayOf(0.65f, 1f, 0.24f, 1f), floatArrayOf(0.24f, 1f, 0.1f, 0.78f), floatArrayOf(0.1f, 0.78f, 0.24f, 0.54f), floatArrayOf(0.24f, 0.54f, 0.76f, 0.46f), floatArrayOf(0.76f, 0.46f, 0.9f, 0.22f), floatArrayOf(0.9f, 0.22f, 0.72f, 0f), floatArrayOf(0.72f, 0f, 0.25f, 0f), floatArrayOf(0.25f, 0f, 0.1f, 0.16f)),
        'T' to listOf(floatArrayOf(0.06f, 1f, 0.94f, 1f), floatArrayOf(0.5f, 0f, 0.5f, 1f)),
        'U' to listOf(floatArrayOf(0.12f, 1f, 0.12f, 0.24f), floatArrayOf(0.12f, 0.24f, 0.3f, 0f), floatArrayOf(0.3f, 0f, 0.7f, 0f), floatArrayOf(0.7f, 0f, 0.88f, 0.24f), floatArrayOf(0.88f, 0.24f, 0.88f, 1f)),
        'V' to listOf(floatArrayOf(0.08f, 1f, 0.5f, 0f), floatArrayOf(0.5f, 0f, 0.92f, 1f)),
        'W' to listOf(floatArrayOf(0.06f, 1f, 0.26f, 0f), floatArrayOf(0.26f, 0f, 0.5f, 0.58f), floatArrayOf(0.5f, 0.58f, 0.74f, 0f), floatArrayOf(0.74f, 0f, 0.94f, 1f)),
        'X' to listOf(floatArrayOf(0.1f, 1f, 0.9f, 0f), floatArrayOf(0.9f, 1f, 0.1f, 0f)),
        'Y' to listOf(floatArrayOf(0.08f, 1f, 0.5f, 0.48f), floatArrayOf(0.92f, 1f, 0.5f, 0.48f), floatArrayOf(0.5f, 0.48f, 0.5f, 0f)),
        'Z' to listOf(floatArrayOf(0.1f, 1f, 0.9f, 1f), floatArrayOf(0.9f, 1f, 0.1f, 0f), floatArrayOf(0.1f, 0f, 0.9f, 0f)),
        '0' to listOf(floatArrayOf(0.25f, 1f, 0.75f, 1f), floatArrayOf(0.75f, 1f, 0.88f, 0.75f), floatArrayOf(0.88f, 0.75f, 0.88f, 0.25f), floatArrayOf(0.88f, 0.25f, 0.75f, 0f), floatArrayOf(0.75f, 0f, 0.25f, 0f), floatArrayOf(0.25f, 0f, 0.12f, 0.25f), floatArrayOf(0.12f, 0.25f, 0.12f, 0.75f), floatArrayOf(0.12f, 0.75f, 0.25f, 1f), floatArrayOf(0.2f, 0.2f, 0.8f, 0.8f)),
        '1' to listOf(floatArrayOf(0.28f, 0.8f, 0.52f, 1f), floatArrayOf(0.52f, 1f, 0.52f, 0f), floatArrayOf(0.24f, 0f, 0.8f, 0f)),
        '2' to listOf(floatArrayOf(0.12f, 0.8f, 0.35f, 1f), floatArrayOf(0.35f, 1f, 0.75f, 1f), floatArrayOf(0.75f, 1f, 0.88f, 0.74f), floatArrayOf(0.88f, 0.74f, 0.12f, 0f), floatArrayOf(0.12f, 0f, 0.9f, 0f)),
        '3' to listOf(floatArrayOf(0.15f, 1f, 0.82f, 1f), floatArrayOf(0.82f, 1f, 0.88f, 0.75f), floatArrayOf(0.88f, 0.75f, 0.5f, 0.52f), floatArrayOf(0.5f, 0.52f, 0.88f, 0.28f), floatArrayOf(0.88f, 0.28f, 0.78f, 0f), floatArrayOf(0.78f, 0f, 0.15f, 0f)),
        '4' to listOf(floatArrayOf(0.72f, 0f, 0.72f, 1f), floatArrayOf(0.72f, 1f, 0.1f, 0.36f), floatArrayOf(0.1f, 0.36f, 0.92f, 0.36f)),
        '5' to listOf(floatArrayOf(0.88f, 1f, 0.16f, 1f), floatArrayOf(0.16f, 1f, 0.16f, 0.54f), floatArrayOf(0.16f, 0.54f, 0.75f, 0.54f), floatArrayOf(0.75f, 0.54f, 0.88f, 0.28f), floatArrayOf(0.88f, 0.28f, 0.72f, 0f), floatArrayOf(0.72f, 0f, 0.14f, 0f)),
        '6' to listOf(floatArrayOf(0.82f, 1f, 0.26f, 1f), floatArrayOf(0.26f, 1f, 0.12f, 0.65f), floatArrayOf(0.12f, 0.65f, 0.12f, 0.2f), floatArrayOf(0.12f, 0.2f, 0.3f, 0f), floatArrayOf(0.3f, 0f, 0.76f, 0f), floatArrayOf(0.76f, 0f, 0.88f, 0.26f), floatArrayOf(0.88f, 0.26f, 0.74f, 0.52f), floatArrayOf(0.74f, 0.52f, 0.12f, 0.52f)),
        '7' to listOf(floatArrayOf(0.1f, 1f, 0.9f, 1f), floatArrayOf(0.9f, 1f, 0.38f, 0f)),
        '8' to listOf(floatArrayOf(0.24f, 1f, 0.76f, 1f), floatArrayOf(0.76f, 1f, 0.86f, 0.76f), floatArrayOf(0.86f, 0.76f, 0.74f, 0.52f), floatArrayOf(0.74f, 0.52f, 0.26f, 0.52f), floatArrayOf(0.26f, 0.52f, 0.14f, 0.76f), floatArrayOf(0.14f, 0.76f, 0.24f, 1f), floatArrayOf(0.26f, 0.52f, 0.12f, 0.24f), floatArrayOf(0.12f, 0.24f, 0.26f, 0f), floatArrayOf(0.26f, 0f, 0.74f, 0f), floatArrayOf(0.74f, 0f, 0.88f, 0.24f), floatArrayOf(0.88f, 0.24f, 0.74f, 0.52f)),
        '9' to listOf(floatArrayOf(0.88f, 0.5f, 0.26f, 0.5f), floatArrayOf(0.26f, 0.5f, 0.12f, 0.74f), floatArrayOf(0.12f, 0.74f, 0.26f, 1f), floatArrayOf(0.26f, 1f, 0.76f, 1f), floatArrayOf(0.76f, 1f, 0.88f, 0.75f), floatArrayOf(0.88f, 0.75f, 0.88f, 0.2f), floatArrayOf(0.88f, 0.2f, 0.65f, 0f), floatArrayOf(0.65f, 0f, 0.18f, 0f)),
        '!' to listOf(floatArrayOf(0.5f, 1f, 0.5f, 0.3f), floatArrayOf(0.5f, 0.14f, 0.5f, 0f)),
        '-' to listOf(floatArrayOf(0.18f, 0.5f, 0.82f, 0.5f)),
        '+' to listOf(floatArrayOf(0.18f, 0.5f, 0.82f, 0.5f), floatArrayOf(0.5f, 0.2f, 0.5f, 0.8f)),
        '.' to listOf(floatArrayOf(0.45f, 0.1f, 0.55f, 0f)),
        ':' to listOf(floatArrayOf(0.45f, 0.75f, 0.55f, 0.65f), floatArrayOf(0.45f, 0.25f, 0.55f, 0.15f))
    )

    fun buildTextMesh(data: Text3DData): MeshData {
        val raw = data.text.trim().ifEmpty { "YOUR TEXT" }.uppercase().take(28)
        val charH = data.fontSize.coerceIn(0.2f, 2.5f)
        val charW = charH * 0.64f
        val spacing = charH * 0.18f
        val strokeHalfW = charH * (if (data.bold) 0.088f else 0.056f) + data.bevel.coerceIn(0f, 0.08f) * 0.35f
        val halfDepth = (data.depth.coerceIn(0.04f, 1.5f)) * 0.5f

        val totalWidth = raw.length * (charW + spacing) - spacing
        val startX = -totalWidth * 0.5f

        val verts = ArrayList<Float>(raw.length * 48 * 3)
        val norms = ArrayList<Float>(raw.length * 48 * 3)
        val uvs = ArrayList<Float>(raw.length * 48 * 2)
        val indices = ArrayList<Int>(raw.length * 72)

        fun emitBoxSegment(ax: Float, ay: Float, bx: Float, by: Float) {
            val dx = bx - ax
            val dy = by - ay
            val len = kotlin.math.sqrt(dx * dx + dy * dy)
            val ux: Float
            val uy: Float
            if (len < 1e-4f) {
                ux = 1f; uy = 0f
            } else {
                ux = dx / len; uy = dy / len
            }
            val px = -uy * strokeHalfW
            val py = ux * strokeHalfW
            // Slight end-cap extension so connected strokes join cleanly without corner notches
            val ex = ux * strokeHalfW * 0.75f
            val ey = uy * strokeHalfW * 0.75f

            val x0 = ax - ex; val y0 = ay - ey
            val x1 = bx + ex; val y1 = by + ey

            val f0 = Vec3(x0 - px, y0 - py, halfDepth)
            val f1 = Vec3(x1 - px, y1 - py, halfDepth)
            val f2 = Vec3(x1 + px, y1 + py, halfDepth)
            val f3 = Vec3(x0 + px, y0 + py, halfDepth)

            val b0 = Vec3(x0 - px, y0 - py, -halfDepth)
            val b1 = Vec3(x1 - px, y1 - py, -halfDepth)
            val b2 = Vec3(x1 + px, y1 + py, -halfDepth)
            val b3 = Vec3(x0 + px, y0 + py, -halfDepth)

            fun addQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, n: Vec3) {
                val base = verts.size / 3
                val pts = arrayOf(p0, p1, p2, p3)
                val qUvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                for (k in 0 until 4) {
                    verts.add(pts[k].x); verts.add(pts[k].y); verts.add(pts[k].z)
                    norms.add(n.x); norms.add(n.y); norms.add(n.z)
                    uvs.add(qUvs[k * 2]); uvs.add(qUvs[k * 2 + 1])
                }
                indices.add(base); indices.add(base + 1); indices.add(base + 2)
                indices.add(base); indices.add(base + 2); indices.add(base + 3)
            }

            // Front (+Z) & Back (-Z)
            addQuad(f0, f1, f2, f3, Vec3(0f, 0f, 1f))
            addQuad(b1, b0, b3, b2, Vec3(0f, 0f, -1f))
            // 4 Extruded Sides
            val nSideA = Vec3(-px, -py, 0f).normalized()
            val nSideB = Vec3(px, py, 0f).normalized()
            val nEnd0 = Vec3(-ux, -uy, 0f).normalized()
            val nEnd1 = Vec3(ux, uy, 0f).normalized()
            addQuad(b0, b1, f1, f0, nSideA)
            addQuad(f3, f2, b2, b3, nSideB)
            addQuad(b3, b0, f0, f3, nEnd0)
            addQuad(f1, b1, b2, f2, nEnd1)
        }

        raw.forEachIndexed { idx, ch ->
            val ox = startX + idx * (charW + spacing)
            val strokes = GLYPHS[ch]
            if (strokes != null) {
                for (s in strokes) {
                    emitBoxSegment(
                        ox + s[0] * charW,
                        s[1] * charH,
                        ox + s[2] * charW,
                        s[3] * charH
                    )
                }
            } else if (ch != ' ') {
                // Fallback clean block bar for unsupported characters
                emitBoxSegment(ox + 0.15f * charW, 0.2f * charH, ox + 0.85f * charW, 0.8f * charH)
            }
        }

        // Guard: if input was all spaces, emit a subtle placeholder bar
        if (verts.isEmpty()) {
            emitBoxSegment(-0.3f, 0.25f, 0.3f, 0.25f)
        }

        val vArr = verts.toFloatArray()
        val nArr = norms.toFloatArray()
        val uArr = uvs.toFloatArray()
        val iArr = indices.toIntArray()
        return MeshData(
            vertices = vArr,
            normals = nArr,
            uvs = uArr,
            indices = iArr,
            colors = FloatArray(vArr.size) { 1f },
            useVertexColors = false
        )
    }

    fun createText3DNode(
        text: String = "YOUR TEXT",
        colorHex: Long = 0xFFF8FAFC,
        depth: Float = 0.24f,
        fontSize: Float = 0.65f,
        position: Vec3 = Vec3(0f, 1.35f, 0f),
        bold: Boolean = true
    ): SceneNode {
        val data = Text3DData(text = text.ifBlank { "YOUR TEXT" }, depth = depth, fontSize = fontSize, bold = bold)
        val mesh = buildTextMesh(data)
        return SceneNode(
            name = "3D Text: ${data.text.take(14)}",
            nodeType = NodeType.TEXT_3D,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = position),
            mesh = mesh,
            material = MaterialData(
                name = "3D Title Material",
                baseColor = colorHex,
                roughness = 0.28f,
                metallic = 0.25f,
                emissionColor = colorHex,
                emissionStrength = 0.08f
            ),
            textData = data,
            categoryTag = "TEXT_3D"
        )
    }
}
