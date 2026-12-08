package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class SurfaceScatterMode(val label: String) {
    TOP_MOSS("Top Moss"),
    SIDE_VINES("Side Vines"),
    ALL("All");

    companion object {
        fun fromString(raw: String): SurfaceScatterMode = when (raw.trim().uppercase().replace("-", "_").replace(" ", "_")) {
            "TOP_MOSS", "TOP", "MOSS", "GRASS" -> TOP_MOSS
            "SIDE_VINES", "SIDE", "VINES", "WALL", "CLIFF" -> SIDE_VINES
            else -> ALL
        }
    }
}

/**
 * Phase 4B Pure-Kotlin 60 FPS Surface Foliage, Hanging Vines, Animated Water Lake & Real-World Scale Engine.
 *
 * - Animated Water Lake: 24x24 subdivided plane mesh driven by dual-octave Gerstner GLSL shaders.
 * - Surface Foliage Scatter: Area-weighted barycentric sampling on ANY 3D mesh (imported GLB, cliff,
 *   building, tree, rock) with linked instancing (`sharedMeshId`), capped <= 250 instances.
 * - Hanging Vines: Single batched organic draping vine-ribbon mesh with lush green vertex color
 *   gradient and subtle wind sway, capped <= 250 strands, `castShadow = false`.
 * - Match Real Height: Exact world-space AABB Y-height measurement and uniform scaling with
 *   flat/empty mesh protection against NaN/Inf.
 */
object SurfaceFoliageEngine {

    const val MAX_SURFACE_SCATTER = 250
    const val MAX_HANGING_VINES = 250
    const val MIN_REAL_HEIGHT_METERS = 0.05f
    const val MAX_REAL_HEIGHT_METERS = 200f
    const val DEFAULT_WATER_DEEP_COLOR: Int = 0xFF0E4D64.toInt()
    const val DEFAULT_WATER_SHALLOW_COLOR: Int = 0xFF2FA4B8.toInt()

    /**
     * Parses a `#RRGGBB` / `#AARRGGBB` / `0xRRGGBB` color string into an opaque ARGB [Int].
     */
    fun parseHexColorInt(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        val clean = hex.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
        val parsed = clean.toLongOrNull(16) ?: return fallback
        return if (clean.length <= 6) {
            (0xFF000000L or (parsed and 0xFFFFFFL)).toInt()
        } else {
            (parsed and 0xFFFFFFFFL).toInt()
        }
    }

    /**
     * Generates a 24x24 subdivided horizontal water surface mesh for smooth vertex Gerstner waves.
     */
    fun generateWaterLakeMesh(width: Float = 20f, length: Float = 20f, subdivisions: Int = 24): MeshData {
        val safeW = width.coerceIn(0.5f, 250f)
        val safeL = length.coerceIn(0.5f, 250f)
        val segs = subdivisions.coerceIn(4, 40)
        val stride = segs + 1
        val vertCount = stride * stride
        val vertices = FloatArray(vertCount * 3)
        val normals = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val indices = IntArray(segs * segs * 6)

        val halfW = safeW * 0.5f
        val halfL = safeL * 0.5f
        var vIdx = 0
        var uvIdx = 0
        for (z in 0..segs) {
            val tz = z.toFloat() / segs.toFloat()
            val pz = -halfL + tz * safeL
            for (x in 0..segs) {
                val tx = x.toFloat() / segs.toFloat()
                val px = -halfW + tx * safeW
                vertices[vIdx] = px
                vertices[vIdx + 1] = 0f
                vertices[vIdx + 2] = pz
                normals[vIdx] = 0f
                normals[vIdx + 1] = 1f
                normals[vIdx + 2] = 0f
                vIdx += 3
                uvs[uvIdx] = tx
                uvs[uvIdx + 1] = tz
                uvIdx += 2
            }
        }

        var idx = 0
        for (z in 0 until segs) {
            for (x in 0 until segs) {
                val i00 = z * stride + x
                val i10 = i00 + 1
                val i01 = i00 + stride
                val i11 = i01 + 1
                indices[idx++] = i00
                indices[idx++] = i01
                indices[idx++] = i10
                indices[idx++] = i10
                indices[idx++] = i01
                indices[idx++] = i11
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices
        )
    }

    /**
     * Creates a ready-to-render 60 FPS Animated Water Lake [SceneNode].
     */
    fun createWaterLakeNode(
        name: String = "Water Lake",
        width: Float = 20f,
        length: Float = 20f,
        y: Float = 0f,
        waveSpeed: Float = 1.0f,
        waveHeight: Float = 0.08f,
        deepColorHex: String = "#0E4D64",
        shallowColorHex: String = "#2FA4B8"
    ): SceneNode {
        val safeName = name.trim().ifEmpty { "Water Lake" }
        val deepColor = parseHexColorInt(deepColorHex, DEFAULT_WATER_DEEP_COLOR)
        val shallowColor = parseHexColorInt(shallowColorHex, DEFAULT_WATER_SHALLOW_COLOR)
        val mesh = generateWaterLakeMesh(width = width, length = length, subdivisions = 24)
        return SceneNode(
            name = safeName,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(0f, y, 0f)),
            mesh = mesh,
            material = MaterialData(
                name = "$safeName Surface",
                baseColor = 0xFF000000L or (deepColor.toLong() and 0xFFFFFFL),
                roughness = 0.12f,
                metallic = 0.06f,
                opacity = 0.90f,
                cullMode = CullMode.NONE
            ),
            layerName = "Environment",
            castShadow = false,
            isWaterSurface = true,
            waterWaveSpeed = waveSpeed.coerceIn(0f, 6f),
            waterWaveHeight = waveHeight.coerceIn(0f, 0.5f),
            waterDeepColor = deepColor,
            waterShallowColor = shallowColor
        )
    }

    /**
     * Scatters linked instanced copies of [sourcePropNode] across the world-space triangles of
     * [targetNode] filtered by [mode] (`TOP_MOSS`, `SIDE_VINES`, or `ALL`).
     *
     * Guaranteed deterministic for identical [seed], capped at [MAX_SURFACE_SCATTER] (250),
     * linked via `sharedMeshId`, placed in `"Foliage_<targetName>"` layer.
     */
    fun scatterOnMesh(
        targetNode: SceneNode,
        sourcePropNode: SceneNode,
        count: Int = 40,
        mode: SurfaceScatterMode = SurfaceScatterMode.TOP_MOSS,
        minScale: Float = 0.6f,
        maxScale: Float = 1.2f,
        seed: Int = 42,
        worldMatrixOverride: FloatArray? = null
    ): List<SceneNode> {
        val targetMesh = targetNode.mesh ?: return emptyList()
        val sourceMesh = sourcePropNode.mesh ?: return emptyList()
        if (targetMesh.vertexCount < 3 || targetMesh.triangleCount <= 0) return emptyList()

        val clampedCount = count.coerceIn(1, MAX_SURFACE_SCATTER)
        val loScale = minOf(minScale, maxScale).coerceIn(0.05f, 10f)
        val hiScale = maxOf(minScale, maxScale).coerceIn(loScale, 10f)
        val worldMat = worldMatrixOverride ?: targetNode.transform.toMatrix()

        val qualifying = collectQualifyingTriangles(targetMesh, worldMat) { ny ->
            when (mode) {
                SurfaceScatterMode.TOP_MOSS -> ny > 0.45f
                SurfaceScatterMode.SIDE_VINES -> abs(ny) <= 0.45f
                SurfaceScatterMode.ALL -> true
            }
        }
        if (qualifying.isEmpty()) return emptyList()

        val cdf = buildAreaCdf(qualifying)
        val rng = DeterministicRng(seed.toLong() * -0x61c8864680b583ebL xor targetNode.name.hashCode().toLong())
        val sharedId = sourcePropNode.sharedMeshId ?: sourcePropNode.id
        val layerName = "Foliage_${targetNode.name}"
        val baseScale = sourcePropNode.transform.scale

        val results = ArrayList<SceneNode>(clampedCount)
        for (i in 0 until clampedCount) {
            val tri = sampleTriangle(qualifying, cdf, rng.nextFloat())
            val pos = sampleBarycentric(tri, rng.nextFloat(), rng.nextFloat())
            val offsetPos = Vec3(
                pos.x + tri.nx * 0.006f,
                pos.y + tri.ny * 0.006f,
                pos.z + tri.nz * 0.006f
            )
            val s = loScale + (hiScale - loScale) * rng.nextFloat()
            val yawDeg = rng.nextFloat() * 360f
            val tiltFactor = when (mode) {
                SurfaceScatterMode.TOP_MOSS -> 0.25f
                SurfaceScatterMode.SIDE_VINES -> 0.65f
                SurfaceScatterMode.ALL -> 0.45f
            }
            val pitchDeg = (tri.nz * 55f * tiltFactor).coerceIn(-65f, 65f)
            val rollDeg = (-tri.nx * 55f * tiltFactor).coerceIn(-65f, 65f)

            results.add(
                SceneNode(
                    name = "${sourcePropNode.name}_${i + 1}",
                    nodeType = sourcePropNode.nodeType,
                    primitiveKind = sourcePropNode.primitiveKind,
                    transform = Transform3D(
                        position = offsetPos,
                        rotation = Vec3(pitchDeg, yawDeg, rollDeg),
                        scale = Vec3(
                            (baseScale.x * s).coerceAtLeast(0.02f),
                            (baseScale.y * s).coerceAtLeast(0.02f),
                            (baseScale.z * s).coerceAtLeast(0.02f)
                        )
                    ),
                    mesh = sourceMesh,
                    material = sourcePropNode.material,
                    categoryTag = sourcePropNode.categoryTag,
                    layerName = layerName,
                    sharedMeshId = sharedId,
                    castShadow = false,
                    cullDistance = 65f
                )
            )
        }
        return results
    }

    /**
     * Generates ONE batched organic hanging-vine ribbon mesh anchored on side/overhang faces
     * (`abs(normal.y) < 0.55f`) in the upper 70% of [targetNode]'s world-space height.
     *
     * Capped at [MAX_HANGING_VINES] (250) strands, lush dark-to-bright green vertex colors,
     * `castShadow = false`, and gentle procedural wind sway.
     */
    fun addHangingVines(
        targetNode: SceneNode,
        count: Int = 24,
        minLength: Float = 0.8f,
        maxLength: Float = 2.4f,
        seed: Int = 17,
        worldMatrixOverride: FloatArray? = null
    ): SceneNode {
        val targetMesh = targetNode.mesh
        val clampedCount = count.coerceIn(1, MAX_HANGING_VINES)
        val loLen = minOf(minLength, maxLength).coerceIn(0.15f, 15f)
        val hiLen = maxOf(minLength, maxLength).coerceIn(loLen, 15f)
        val worldMat = worldMatrixOverride ?: targetNode.transform.toMatrix()

        val bounds = computeWorldBounds(targetMesh, worldMat)
        val minY = bounds.min.y
        val maxY = bounds.max.y
        val heightSpan = (maxY - minY).coerceAtLeast(0.01f)
        val upperCutoffY = minY + heightSpan * 0.30f

        var candidates = if (targetMesh != null && targetMesh.triangleCount > 0) {
            collectQualifyingTriangles(targetMesh, worldMat) { ny ->
                abs(ny) < 0.55f
            }.filter { tri ->
                val cy = (tri.y0 + tri.y1 + tri.y2) / 3f
                cy >= upperCutoffY
            }
        } else {
            emptyList()
        }

        if (candidates.isEmpty() && targetMesh != null && targetMesh.triangleCount > 0) {
            candidates = collectQualifyingTriangles(targetMesh, worldMat) { ny -> abs(ny) < 0.55f }
        }
        if (candidates.isEmpty() && targetMesh != null && targetMesh.triangleCount > 0) {
            candidates = collectQualifyingTriangles(targetMesh, worldMat) { true }
        }

        val rng = DeterministicRng(seed.toLong() * -0x40a7b892e31b1a47L xor targetNode.name.hashCode().toLong())
        val anchors = ArrayList<VineAnchor>(clampedCount)

        if (candidates.isNotEmpty()) {
            val cdf = buildAreaCdf(candidates)
            for (i in 0 until clampedCount) {
                val tri = sampleTriangle(candidates, cdf, rng.nextFloat())
                val p = sampleBarycentric(tri, rng.nextFloat(), rng.nextFloat())
                val len = loLen + (hiLen - loLen) * rng.nextFloat()
                val phase = rng.nextFloat() * (2.0 * PI).toFloat()
                val width = 0.045f + rng.nextFloat() * 0.035f
                anchors.add(VineAnchor(p.x, p.y, p.z, tri.nx, tri.nz, len, phase, width))
            }
        } else {
            // Fallback ring around node center if target had no mesh triangles
            val cx = worldMat[12]
            val cy = worldMat[13] + 1.0f
            val cz = worldMat[14]
            for (i in 0 until clampedCount) {
                val ang = (i.toFloat() / clampedCount.toFloat()) * (2.0 * PI).toFloat()
                val nx = cos(ang)
                val nz = sin(ang)
                val len = loLen + (hiLen - loLen) * rng.nextFloat()
                anchors.add(VineAnchor(cx + nx * 0.5f, cy, cz + nz * 0.5f, nx, nz, len, rng.nextFloat() * 6.28f, 0.055f))
            }
        }

        // Compute anchor centroid so the vine node's gizmo pivot sits naturally at the foliage cluster
        var sumX = 0f
        var sumY = 0f
        var sumZ = 0f
        for (a in anchors) {
            sumX += a.x
            sumY += a.y
            sumZ += a.z
        }
        val invN = 1f / anchors.size.coerceAtLeast(1)
        val pivot = Vec3(sumX * invN, sumY * invN, sumZ * invN)

        // Build ONE batched organic crossed-ribbon vine mesh (6 vertical segments x 2 crossed blades per vine)
        val segments = 6
        val vertsPerBlade = (segments + 1) * 2
        val trisPerBlade = segments * 2
        val totalVerts = anchors.size * vertsPerBlade * 2
        val totalIndices = anchors.size * trisPerBlade * 3 * 2

        val vertices = FloatArray(totalVerts * 3)
        val normals = FloatArray(totalVerts * 3)
        val uvs = FloatArray(totalVerts * 2)
        val colors = FloatArray(totalVerts * 3)
        val indices = IntArray(totalIndices)

        var vOffset = 0
        var iOffset = 0

        for (a in anchors) {
            val horizLen = sqrt(a.nx * a.nx + a.nz * a.nz)
            val outX = if (horizLen > 1e-4f) a.nx / horizLen else cos(a.phase)
            val outZ = if (horizLen > 1e-4f) a.nz / horizLen else sin(a.phase)
            // Two orthogonal horizontal ribbon axes so vines read lush from every angle
            val tangentAX = -outZ
            val tangentAZ = outX
            val tangentBX = outX
            val tangentBZ = outZ

            for (blade in 0..1) {
                val tx = if (blade == 0) tangentAX else tangentBX
                val tz = if (blade == 0) tangentAZ else tangentBZ
                val baseVertIndex = vOffset

                for (s in 0..segments) {
                    val t = s.toFloat() / segments.toFloat()
                    // Gentle organic drape outward near top then hanging down with sinusoidal wave
                    val outwardPush = 0.035f + sin(t * PI.toFloat()) * 0.055f
                    val swayWave = sin(t * 4.5f + a.phase) * 0.045f * t
                    val cx = (a.x - pivot.x) + outX * outwardPush + tangentAX * swayWave
                    val cy = (a.y - pivot.y) - t * a.length
                    val cz = (a.z - pivot.z) + outZ * outwardPush + tangentAZ * swayWave

                    // Leaf-like undulating width tapering to tip
                    val leafPulse = 0.72f + 0.45f * abs(sin(t * 9.5f + a.phase))
                    val halfW = a.width * (1.0f - t * 0.72f) * leafPulse

                    // Lush dark mossy emerald root -> bright sunlit chartreuse leaf tip
                    val r = 0.11f + t * 0.18f
                    val g = 0.30f + t * 0.34f
                    val b = 0.09f + t * 0.08f

                    // Left vertex
                    val lv = vOffset * 3
                    vertices[lv] = cx - tx * halfW
                    vertices[lv + 1] = cy
                    vertices[lv + 2] = cz - tz * halfW
                    normals[lv] = outX
                    normals[lv + 1] = 0.18f
                    normals[lv + 2] = outZ
                    colors[lv] = r
                    colors[lv + 1] = g
                    colors[lv + 2] = b
                    uvs[vOffset * 2] = 0f
                    uvs[vOffset * 2 + 1] = t
                    vOffset++

                    // Right vertex
                    val rv = vOffset * 3
                    vertices[rv] = cx + tx * halfW
                    vertices[rv + 1] = cy
                    vertices[rv + 2] = cz + tz * halfW
                    normals[rv] = outX
                    normals[rv + 1] = 0.18f
                    normals[rv + 2] = outZ
                    colors[rv] = (r * 1.08f).coerceAtMost(1f)
                    colors[rv + 1] = (g * 1.08f).coerceAtMost(1f)
                    colors[rv + 2] = (b * 1.05f).coerceAtMost(1f)
                    uvs[vOffset * 2] = 1f
                    uvs[vOffset * 2 + 1] = t
                    vOffset++
                }

                for (s in 0 until segments) {
                    val row0 = baseVertIndex + s * 2
                    val row1 = row0 + 2
                    indices[iOffset++] = row0
                    indices[iOffset++] = row1
                    indices[iOffset++] = row0 + 1
                    indices[iOffset++] = row0 + 1
                    indices[iOffset++] = row1
                    indices[iOffset++] = row1 + 1
                }
            }
        }

        val vineMesh = MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )

        return SceneNode(
            name = "${targetNode.name}_Vines",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = pivot),
            mesh = vineMesh,
            material = MaterialData(
                name = "${targetNode.name} Hanging Vines",
                baseColor = 0xFFFFFFFF,
                roughness = 0.72f,
                metallic = 0.0f,
                subsurface = 0.35f,
                cullMode = CullMode.NONE
            ),
            layerName = "Foliage_${targetNode.name}",
            castShadow = false,
            cullDistance = 75f,
            proceduralMotion = ProceduralMotionConfig(
                swayEnabled = true,
                swayAxis = "Z",
                swayAmplitudeDeg = 1.8f,
                swaySpeed = 1.1f
            )
        )
    }

    /**
     * Measures the exact world-space vertical height (`maxY - minY`, in meters) of [node]'s mesh.
     * Returns `0f` if the node has no mesh vertices.
     */
    fun measureWorldHeightMeters(node: SceneNode, worldMatrixOverride: FloatArray? = null): Float {
        val mesh = node.mesh ?: return 0f
        if (mesh.vertexCount <= 0) return 0f
        val bounds = computeWorldBounds(mesh, worldMatrixOverride ?: node.transform.toMatrix())
        val h = bounds.max.y - bounds.min.y
        return if (h.isFinite() && h > 0f) h else 0f
    }

    /**
     * Uniformly scales [node] so its exact world-space AABB height matches [targetHeightMeters]
     * (clamped to `[0.05m .. 200m]`). Safely guards against flat/empty meshes (`height <= 1e-4f`)
     * to prevent NaN/Inf explosions.
     */
    fun setRealHeight(
        node: SceneNode,
        targetHeightMeters: Float,
        worldMatrixOverride: FloatArray? = null
    ): SceneNode {
        if (!targetHeightMeters.isFinite()) return node
        val clampedTarget = targetHeightMeters.coerceIn(MIN_REAL_HEIGHT_METERS, MAX_REAL_HEIGHT_METERS)
        val currentHeight = measureWorldHeightMeters(node, worldMatrixOverride)
        if (!currentHeight.isFinite() || currentHeight <= 1e-4f) return node

        val factor = clampedTarget / currentHeight
        if (!factor.isFinite() || factor <= 0f) return node

        val s = node.transform.scale
        val nextScale = Vec3(
            (s.x * factor).coerceIn(0.001f, 10_000f),
            (s.y * factor).coerceIn(0.001f, 10_000f),
            (s.z * factor).coerceIn(0.001f, 10_000f)
        )
        return node.copy(transform = node.transform.copy(scale = nextScale))
    }

    // -------------------------------------------------------------------------
    // Internal World-Space Geometry & Deterministic Sampling Helpers
    // -------------------------------------------------------------------------

    private data class WorldTri(
        val x0: Float, val y0: Float, val z0: Float,
        val x1: Float, val y1: Float, val z1: Float,
        val x2: Float, val y2: Float, val z2: Float,
        val nx: Float, val ny: Float, val nz: Float,
        val area: Float
    )

    private data class VineAnchor(
        val x: Float, val y: Float, val z: Float,
        val nx: Float, val nz: Float,
        val length: Float, val phase: Float, val width: Float
    )

    private class DeterministicRng(initialSeed: Long) {
        private var state: Long = if (initialSeed == 0L) 0x5DEECE66DL else initialSeed

        fun nextLong(): Long {
            state += -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }

        fun nextFloat(): Float {
            val bits = (nextLong() ushr 40) and 0xFFFFFFL
            return bits.toFloat() / 16_777_216.0f
        }
    }

    private fun computeWorldBounds(mesh: MeshData?, m: FloatArray): Aabb3D {
        if (mesh == null || mesh.vertexCount <= 0) {
            return Aabb3D(Vec3(m[12], m[13], m[14]), Vec3(m[12], m[13], m[14]))
        }
        val verts = mesh.vertices
        val vc = mesh.vertexCount
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vc) {
            val b = i * 3
            val lx = verts[b]
            val ly = verts[b + 1]
            val lz = verts[b + 2]
            val wx = m[0] * lx + m[4] * ly + m[8] * lz + m[12]
            val wy = m[1] * lx + m[5] * ly + m[9] * lz + m[13]
            val wz = m[2] * lx + m[6] * ly + m[10] * lz + m[14]
            if (wx < minX) minX = wx; if (wx > maxX) maxX = wx
            if (wy < minY) minY = wy; if (wy > maxY) maxY = wy
            if (wz < minZ) minZ = wz; if (wz > maxZ) maxZ = wz
        }
        return Aabb3D(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
    }

    private fun collectQualifyingTriangles(
        mesh: MeshData,
        m: FloatArray,
        normalYPredicate: (Float) -> Boolean
    ): List<WorldTri> {
        val verts = mesh.vertices
        val idx = mesh.indices
        val vc = mesh.vertexCount
        val triCount = mesh.triangleCount
        val out = ArrayList<WorldTri>(triCount.coerceAtMost(2048))

        for (t in 0 until triCount) {
            val i0 = idx[t * 3]
            val i1 = idx[t * 3 + 1]
            val i2 = idx[t * 3 + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue

            val b0 = i0 * 3
            val b1 = i1 * 3
            val b2 = i2 * 3

            val x0 = m[0] * verts[b0] + m[4] * verts[b0 + 1] + m[8] * verts[b0 + 2] + m[12]
            val y0 = m[1] * verts[b0] + m[5] * verts[b0 + 1] + m[9] * verts[b0 + 2] + m[13]
            val z0 = m[2] * verts[b0] + m[6] * verts[b0 + 1] + m[10] * verts[b0 + 2] + m[14]

            val x1 = m[0] * verts[b1] + m[4] * verts[b1 + 1] + m[8] * verts[b1 + 2] + m[12]
            val y1 = m[1] * verts[b1] + m[5] * verts[b1 + 1] + m[9] * verts[b1 + 2] + m[13]
            val z1 = m[2] * verts[b1] + m[6] * verts[b1 + 1] + m[10] * verts[b1 + 2] + m[14]

            val x2 = m[0] * verts[b2] + m[4] * verts[b2 + 1] + m[8] * verts[b2 + 2] + m[12]
            val y2 = m[1] * verts[b2] + m[5] * verts[b2 + 1] + m[9] * verts[b2 + 2] + m[13]
            val z2 = m[2] * verts[b2] + m[6] * verts[b2 + 1] + m[10] * verts[b2 + 2] + m[14]

            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
            val cx = e1y * e2z - e1z * e2y
            val cy = e1z * e2x - e1x * e2z
            val cz = e1x * e2y - e1y * e2x
            val mag = sqrt(cx * cx + cy * cy + cz * cz)
            if (mag < 1e-6f || !mag.isFinite()) continue

            val nx = cx / mag
            val ny = cy / mag
            val nz = cz / mag
            if (!normalYPredicate(ny)) continue

            out.add(WorldTri(x0, y0, z0, x1, y1, z1, x2, y2, z2, nx, ny, nz, mag * 0.5f))
        }
        return out
    }

    private fun buildAreaCdf(tris: List<WorldTri>): FloatArray {
        val cdf = FloatArray(tris.size)
        var acc = 0f
        for (i in tris.indices) {
            acc += tris[i].area
            cdf[i] = acc
        }
        val invTotal = if (acc > 1e-7f) 1f / acc else 1f
        for (i in cdf.indices) {
            cdf[i] *= invTotal
        }
        if (cdf.isNotEmpty()) cdf[cdf.lastIndex] = 1f
        return cdf
    }

    private fun sampleTriangle(tris: List<WorldTri>, cdf: FloatArray, u: Float): WorldTri {
        var lo = 0
        var hi = cdf.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cdf[mid] < u) lo = mid + 1 else hi = mid
        }
        return tris[lo]
    }

    private fun sampleBarycentric(tri: WorldTri, u: Float, v: Float): Vec3 {
        val r1 = sqrt(u.coerceIn(0f, 1f))
        val a = 1f - r1
        val b = r1 * (1f - v.coerceIn(0f, 1f))
        val c = r1 * v.coerceIn(0f, 1f)
        return Vec3(
            tri.x0 * a + tri.x1 * b + tri.x2 * c,
            tri.y0 * a + tri.y1 * b + tri.y2 * c,
            tri.z0 * a + tri.z1 * b + tri.z2 * c
        )
    }
}
