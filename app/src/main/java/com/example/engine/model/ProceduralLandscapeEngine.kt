package com.example.engine.model

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin deterministic 3D Parametric Landscape, Auto-Biome Painter, 3D Cloud Cluster,
 * and Volumetric God-Ray Light Beam mesh generator.
 * Zero extra dependencies, zero texture RAM, strictly capped mesh density for 60 FPS on 3-4 GB phones.
 */
object ProceduralLandscapeEngine {

    const val MIN_GRID_SIZE = 16
    const val MAX_GRID_SIZE = 64

    private fun hash2D(ix: Int, iz: Int, seed: Int): Float {
        var n = ix * 374761393 + iz * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun valueNoise2D(x: Float, z: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fz = z - iz
        val ux = fx * fx * (3f - 2f * fx)
        val uz = fz * fz * (3f - 2f * fz)

        val a = hash2D(ix, iz, seed)
        val b = hash2D(ix + 1, iz, seed)
        val c = hash2D(ix, iz + 1, seed)
        val d = hash2D(ix + 1, iz + 1, seed)
        val nx0 = a + (b - a) * ux
        val nx1 = c + (d - c) * ux
        return nx0 + (nx1 - nx0) * uz
    }

    private fun sampleNoiseOctave(x: Float, z: Float, seed: Int, type: LandscapeNoiseType): Float {
        val v = valueNoise2D(x, z, seed)
        return when (type) {
            LandscapeNoiseType.RIDGED -> {
                val r = 1f - abs(v * 2f - 1f)
                r * r
            }
            LandscapeNoiseType.ROCK -> {
                // Sharp faceted craggy rock ridges
                val s = v * 2f - 1f
                0.5f + 0.5f * (if (s >= 0f) sqrt(s) else -sqrt(-s))
            }
            LandscapeNoiseType.BILLOW -> {
                val b = abs(v * 2f - 1f)
                b * b * 0.85f + v * 0.15f
            }
        }
    }

    private fun fbm2D(x: Float, z: Float, seed: Int, type: LandscapeNoiseType, octaves: Int = 4): Float {
        var total = 0f
        var amp = 0.52f
        var freq = 1f
        var norm = 0f
        for (o in 0 until octaves) {
            total += sampleNoiseOctave(x * freq + o * 19.7f, z * freq + o * 11.3f, seed + o * 97, type) * amp
            norm += amp
            freq *= 2.08f
            amp *= 0.48f
        }
        return if (norm > 1e-5f) (total / norm).coerceIn(0f, 1f) else 0f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(1e-5f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Generates a deterministic heightfield landscape mesh with smooth vertex normals and
     * auto-painted biome vertex colors (Snow, Cliff Rock, Valley Grass, Coastal Sand).
     */
    fun generateLandscapeMesh(config: LandscapeConfig): MeshData {
        val grid = config.gridSize.coerceIn(MIN_GRID_SIZE, MAX_GRID_SIZE)
        val size = config.size.coerceIn(6f, 80f)
        val heightScale = config.heightScale.coerceIn(0.5f, 30f)
        val edgeFalloff = config.edgeFalloff.coerceIn(0f, 1f)
        val erosion = config.erosion.coerceIn(0f, 1f)
        val seaLevel = config.seaLevel

        val stride = grid + 1
        val vertCount = stride * stride
        val heights = FloatArray(vertCount)
        val half = size * 0.5f

        for (iz in 0..grid) {
            val vz = iz.toFloat() / grid.toFloat()
            val nz = vz * 2f - 1f // -1..1
            for (ix in 0..grid) {
                val vx = ix.toFloat() / grid.toFloat()
                val nx = vx * 2f - 1f // -1..1
                val dist = sqrt(nx * nx + nz * nz)

                val baseNoise = fbm2D(nx * 2.1f + 3.1f, nz * 2.1f - 2.7f, config.seed, config.noiseType, 4)
                val detailNoise = fbm2D(nx * 5.2f - 1.4f, nz * 5.2f + 4.3f, config.seed + 313, config.noiseType, 3)

                val rawNormH: Float = when (config.preset) {
                    LandscapePreset.ALPINE -> {
                        val peakMask = (1f - smoothstep(0.15f, 1.05f, dist) * 0.65f)
                        (baseNoise * 0.78f + detailNoise * 0.22f).pow(1.25f) * peakMask * 1.15f
                    }
                    LandscapePreset.VOLCANO -> {
                        val cone = (1f - smoothstep(0.08f, 0.92f, dist)).pow(1.1f)
                        val crater = smoothstep(0.24f, 0.04f, dist) * 0.42f
                        ((cone * 1.05f - crater) + (baseNoise - 0.35f) * 0.34f + detailNoise * 0.12f).coerceAtLeast(0f)
                    }
                    LandscapePreset.CANYON -> {
                        val riverCenter = sin(nz * 2.6f + config.seed * 0.17f) * 0.28f
                        val riverDist = abs(nx - riverCenter)
                        val gorge = smoothstep(0.12f, 0.44f, riverDist)
                        val terraced = floor((baseNoise * 0.75f + 0.25f) * 5.5f) / 5.5f
                        val mesa = terraced * 0.68f + baseNoise * 0.32f
                        (mesa * gorge + detailNoise * 0.08f).coerceAtLeast(0f)
                    }
                    LandscapePreset.DUNES -> {
                        val warp = (baseNoise - 0.5f) * 1.4f
                        val wave = sin((nx * 5.2f + nz * 2.4f + warp) * PI.toFloat()) * 0.5f + 0.5f
                        val ridge = 1f - abs(wave * 2f - 1f)
                        (ridge * 0.62f + baseNoise * 0.28f + detailNoise * 0.10f) * 0.55f
                    }
                    LandscapePreset.ISLAND -> {
                        val radial = (1f - smoothstep(0.22f, 0.88f, dist)).pow(1.35f)
                        (baseNoise * 0.80f + detailNoise * 0.20f) * radial * 1.20f
                    }
                }

                // Edge falloff smoothly blends terrain borders to seaLevel / floor
                val edgeFactor = if (edgeFalloff > 0.001f) {
                    val edgeStart = (1f - edgeFalloff * 0.65f).coerceIn(0.2f, 0.96f)
                    1f - smoothstep(edgeStart, 1.02f, max(abs(nx), abs(nz)))
                } else {
                    1f
                }

                val h = max(rawNormH * heightScale * edgeFactor, seaLevel)
                heights[iz * stride + ix] = h
            }
        }

        // Fast deterministic thermal/hydraulic slope erosion smoothing passes
        if (erosion > 0.01f) {
            val passes = (1 + (erosion * 4f).toInt()).coerceIn(1, 5)
            val blend = (erosion * 0.45f).coerceIn(0.05f, 0.45f)
            val tmp = FloatArray(vertCount)
            for (p in 0 until passes) {
                System.arraycopy(heights, 0, tmp, 0, vertCount)
                for (iz in 1 until grid) {
                    for (ix in 1 until grid) {
                        val idx = iz * stride + ix
                        val c = heights[idx]
                        val avg = (heights[idx - 1] + heights[idx + 1] + heights[idx - stride] + heights[idx + stride]) * 0.25f
                        // Carve steep slopes more strongly than flat basins
                        val slope = abs(c - avg)
                        val k = (blend * (0.45f + (slope * 1.6f).coerceAtMost(1f))).coerceIn(0f, 0.65f)
                        tmp[idx] = max(c + (avg - c) * k, seaLevel)
                    }
                }
                System.arraycopy(tmp, 0, heights, 0, vertCount)
            }
        }

        val vertices = FloatArray(vertCount * 3)
        val normals = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val colors = FloatArray(vertCount * 3) { 1f }
        val cellStep = size / grid.toFloat()

        for (iz in 0..grid) {
            val vz = iz.toFloat() / grid.toFloat()
            val wz = vz * size - half
            for (ix in 0..grid) {
                val vx = ix.toFloat() / grid.toFloat()
                val wx = vx * size - half
                val idx = iz * stride + ix
                val wy = heights[idx]

                vertices[idx * 3] = wx
                vertices[idx * 3 + 1] = wy
                vertices[idx * 3 + 2] = wz

                uvs[idx * 2] = vx * 4f
                uvs[idx * 2 + 1] = vz * 4f

                // Finite-difference smooth surface normal
                val hL = heights[iz * stride + max(ix - 1, 0)]
                val hR = heights[iz * stride + min(ix + 1, grid)]
                val hD = heights[max(iz - 1, 0) * stride + ix]
                val hU = heights[min(iz + 1, grid) * stride + ix]
                var nx = hL - hR
                var ny = 2f * cellStep
                var nz = hD - hU
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= len; ny /= len; nz /= len
                normals[idx * 3] = nx
                normals[idx * 3 + 1] = ny
                normals[idx * 3 + 2] = nz
            }
        }

        val indices = IntArray(grid * grid * 6)
        var ptr = 0
        for (iz in 0 until grid) {
            for (ix in 0 until grid) {
                val tl = iz * stride + ix
                val tr = tl + 1
                val bl = (iz + 1) * stride + ix
                val br = bl + 1
                indices[ptr++] = tl
                indices[ptr++] = bl
                indices[ptr++] = tr
                indices[ptr++] = tr
                indices[ptr++] = bl
                indices[ptr++] = br
            }
        }

        val rawMesh = MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )
        return paintTerrainBiomes(
            mesh = rawMesh,
            snowLine = config.snowLine,
            cliffSlope = config.cliffSlope,
            seaLevel = config.seaLevel,
            preset = config.preset
        )
    }

    /**
     * Auto-paints slope + altitude biome vertex colors onto any terrain mesh:
     * - Snow/Ice peaks above [snowLine] (normalized 0..1 altitude)
     * - Exposed Cliff/Rock where surface normal.y < [cliffSlope]
     * - Valley Grass/Meadow on gentle mid-low slopes
     * - Coastal Sand / Shore near [seaLevel]
     */
    fun paintTerrainBiomes(
        mesh: MeshData,
        snowLine: Float = 0.72f,
        cliffSlope: Float = 0.68f,
        seaLevel: Float = 0.05f,
        preset: LandscapePreset = LandscapePreset.ALPINE
    ): MeshData {
        val vCount = mesh.vertexCount
        if (vCount <= 0) return mesh

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val y = mesh.vertices[i * 3 + 1]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val spanY = (maxY - minY).coerceAtLeast(0.05f)
        val clampedSnow = snowLine.coerceIn(0.20f, 0.98f)
        val clampedCliff = cliffSlope.coerceIn(0.25f, 0.96f)

        // Preset-calibrated natural sRGB biome palettes
        val sandR: Float; val sandG: Float; val sandB: Float
        val grassR: Float; val grassG: Float; val grassB: Float
        val rockR: Float; val rockG: Float; val rockB: Float
        val snowR: Float; val snowG: Float; val snowB: Float

        when (preset) {
            LandscapePreset.DUNES -> {
                sandR = 0.86f; sandG = 0.71f; sandB = 0.45f
                grassR = 0.82f; grassG = 0.64f; grassB = 0.37f
                rockR = 0.68f; rockG = 0.47f; rockB = 0.28f
                snowR = 0.94f; snowG = 0.84f; snowB = 0.62f
            }
            LandscapePreset.CANYON -> {
                sandR = 0.76f; sandG = 0.48f; sandB = 0.31f
                grassR = 0.66f; grassG = 0.38f; grassB = 0.25f
                rockR = 0.54f; rockG = 0.27f; rockB = 0.19f
                snowR = 0.84f; snowG = 0.62f; snowB = 0.44f
            }
            LandscapePreset.VOLCANO -> {
                sandR = 0.26f; sandG = 0.24f; sandB = 0.23f
                grassR = 0.24f; grassG = 0.31f; grassB = 0.19f
                rockR = 0.22f; rockG = 0.20f; rockB = 0.21f
                snowR = 0.82f; snowG = 0.34f; snowB = 0.14f // glowing volcanic rim/ash cap
            }
            else -> {
                sandR = 0.78f; sandG = 0.71f; sandB = 0.52f
                grassR = 0.29f; grassG = 0.49f; grassB = 0.23f
                rockR = 0.43f; rockG = 0.41f; rockB = 0.39f
                snowR = 0.94f; snowG = 0.96f; snowB = 0.99f
            }
        }

        val outColors = FloatArray(vCount * 3)
        for (i in 0 until vCount) {
            val wx = mesh.vertices[i * 3]
            val wy = mesh.vertices[i * 3 + 1]
            val wz = mesh.vertices[i * 3 + 2]
            val ny = mesh.normals[i * 3 + 1].coerceIn(0f, 1f)

            val normH = ((wy - minY) / spanY).coerceIn(0f, 1f)
            // Subtle deterministic organic variation to break bands
            val jitter = (valueNoise2D(wx * 0.45f, wz * 0.45f, 991) - 0.5f) * 0.08f

            // Start from coastal sand near seaLevel blending into meadow grass
            val shoreT = smoothstep(seaLevel + 0.02f, seaLevel + spanY * 0.14f + 0.18f, wy)
            var r = sandR + (grassR - sandR) * shoreT
            var g = sandG + (grassG - sandG) * shoreT
            var b = sandB + (grassB - sandB) * shoreT

            // Steep slopes expose cliff rock
            val cliffT = 1f - smoothstep(clampedCliff - 0.14f, clampedCliff + 0.06f, ny + jitter * 0.5f)
            r += (rockR - r) * cliffT
            g += (rockG - g) * cliffT
            b += (rockB - b) * cliffT

            // High altitudes accumulate snow (less snow on vertical cliffs)
            val snowAlt = smoothstep(clampedSnow - 0.10f, clampedSnow + 0.10f, normH + jitter)
            val snowSlope = smoothstep(clampedCliff - 0.22f, clampedCliff + 0.05f, ny)
            val snowT = (snowAlt * (0.35f + 0.65f * snowSlope)).coerceIn(0f, 1f)
            r += (snowR - r) * snowT
            g += (snowG - g) * snowT
            b += (snowB - b) * snowT

            outColors[i * 3] = r.coerceIn(0.02f, 1f)
            outColors[i * 3 + 1] = g.coerceIn(0.02f, 1f)
            outColors[i * 3 + 2] = b.coerceIn(0.02f, 1f)
        }

        return mesh.copy(
            colors = outColors,
            useVertexColors = true,
            version = System.nanoTime()
        )
    }

    /**
     * Generates a lightweight, sculpted 3D Cloud Cluster mesh made from 5..18 noise-displaced
     * organic puffs with two-tone sunlit crest & cool storm-grey underside vertex shading.
     */
    fun generateCloudClusterMesh(config: CloudClusterConfig): MeshData {
        val puffs = config.puffs.coerceIn(5, 18)
        val scale = config.scale.coerceIn(1f, 20f)
        val roughness = config.roughness.coerceIn(0f, 1f)
        val storminess = config.storminess.coerceIn(0f, 1f)

        val latSegs = 8
        val lonSegs = 12
        val vertsPerPuff = (latSegs + 1) * (lonSegs + 1)
        val trisPerPuff = latSegs * lonSegs * 2

        val vertices = FloatArray(puffs * vertsPerPuff * 3)
        val normals = FloatArray(puffs * vertsPerPuff * 3)
        val uvs = FloatArray(puffs * vertsPerPuff * 2)
        val colors = FloatArray(puffs * vertsPerPuff * 3)
        val indices = IntArray(puffs * trisPerPuff * 3)

        var vCursor = 0
        var iCursor = 0

        // Sunlit top vs storm-tinted underbelly sRGB colors
        val topR = 0.99f - storminess * 0.14f
        val topG = 0.99f - storminess * 0.12f
        val topB = 1.00f - storminess * 0.08f
        val botR = 0.78f - storminess * 0.42f
        val botG = 0.82f - storminess * 0.40f
        val botB = 0.90f - storminess * 0.34f

        for (p in 0 until puffs) {
            val baseVertexIndex = vCursor
            val angle = hash2D(p, 1, config.seed) * (2f * PI.toFloat())
            val ringFrac = if (p == 0) 0f else (0.18f + 0.72f * (p.toFloat() / puffs.toFloat()))
            val cx = cos(angle) * ringFrac * scale * 0.58f
            val cz = sin(angle) * ringFrac * scale * 0.34f
            val cy = (1f - ringFrac * 0.78f) * scale * 0.24f + (hash2D(p, 2, config.seed) - 0.5f) * scale * 0.12f

            val radBase = scale * (0.28f + (1f - ringFrac * 0.55f) * 0.20f) * (0.82f + hash2D(p, 3, config.seed) * 0.36f)
            val rx = radBase * (1.05f + hash2D(p, 4, config.seed) * 0.25f)
            val ry = radBase * (0.68f + hash2D(p, 5, config.seed) * 0.24f)
            val rz = radBase * (0.90f + hash2D(p, 6, config.seed) * 0.25f)

            for (lat in 0..latSegs) {
                val v = lat.toFloat() / latSegs.toFloat()
                val phi = v * PI.toFloat()
                val sinPhi = sin(phi)
                val cosPhi = cos(phi)
                for (lon in 0..lonSegs) {
                    val u = lon.toFloat() / lonSegs.toFloat()
                    val theta = u * 2f * PI.toFloat()
                    val dx = sinPhi * cos(theta)
                    var dy = cosPhi
                    val dz = sinPhi * sin(theta)

                    // Gently flatten cloud base like real cumulus clouds
                    if (dy < 0f) dy *= 0.62f

                    val disp = 1f + (valueNoise2D(dx * 2.4f + p * 3.7f, dz * 2.4f + dy * 1.9f, config.seed + 19) - 0.5f) *
                        (0.45f * roughness)

                    val px = cx + dx * rx * disp
                    val py = cy + dy * ry * disp
                    val pz = cz + dz * rz * disp

                    val nLen = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
                    val nx = dx / nLen
                    val ny = dy / nLen
                    val nz = dz / nLen

                    vertices[vCursor * 3] = px
                    vertices[vCursor * 3 + 1] = py
                    vertices[vCursor * 3 + 2] = pz
                    normals[vCursor * 3] = nx
                    normals[vCursor * 3 + 1] = ny
                    normals[vCursor * 3 + 2] = nz
                    uvs[vCursor * 2] = u
                    uvs[vCursor * 2 + 1] = v

                    val shadeT = ((ny * 0.5f + 0.5f) * 0.72f + ((py / (scale * 0.45f)) * 0.5f + 0.5f) * 0.28f).coerceIn(0f, 1f)
                    colors[vCursor * 3] = botR + (topR - botR) * shadeT
                    colors[vCursor * 3 + 1] = botG + (topG - botG) * shadeT
                    colors[vCursor * 3 + 2] = botB + (topB - botB) * shadeT
                    vCursor++
                }
            }

            val rowStride = lonSegs + 1
            for (lat in 0 until latSegs) {
                for (lon in 0 until lonSegs) {
                    val a = baseVertexIndex + lat * rowStride + lon
                    val b = a + rowStride
                    val c = a + 1
                    val d = b + 1
                    indices[iCursor++] = a
                    indices[iCursor++] = b
                    indices[iCursor++] = c
                    indices[iCursor++] = c
                    indices[iCursor++] = b
                    indices[iCursor++] = d
                }
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )
    }

    /**
     * Generates a smooth open-ended volumetric god-ray light cone extending downward along -Y:
     * Narrow radiant source at y = 0 (UV.y = 0) expanding cleanly to y = -length (UV.y = 1).
     */
    fun generateLightBeamMesh(data: LightBeamData): MeshData {
        val length = data.length.coerceIn(1f, 60f)
        val baseRadius = data.radius.coerceIn(0.3f, 20f)
        val topRadius = (baseRadius * 0.14f).coerceAtLeast(0.08f)
        val radialSegs = 24
        val heightSegs = 4

        val rows = heightSegs + 1
        val cols = radialSegs + 1
        val vCount = rows * cols
        val vertices = FloatArray(vCount * 3)
        val normals = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)
        val colors = FloatArray(vCount * 3) { 1f }
        val indices = IntArray(heightSegs * radialSegs * 6)

        val slopeR = (baseRadius - topRadius) / length
        var vIdx = 0
        for (h in 0..heightSegs) {
            val v = h.toFloat() / heightSegs.toFloat() // 0 at tip, 1 at wide base
            val y = -v * length
            val r = topRadius + (baseRadius - topRadius) * v
            for (s in 0..radialSegs) {
                val u = s.toFloat() / radialSegs.toFloat()
                val theta = u * 2f * PI.toFloat()
                val ca = cos(theta)
                val sa = sin(theta)

                vertices[vIdx * 3] = ca * r
                vertices[vIdx * 3 + 1] = y
                vertices[vIdx * 3 + 2] = sa * r

                var nx = ca
                var ny = slopeR
                var nz = sa
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= len; ny /= len; nz /= len
                normals[vIdx * 3] = nx
                normals[vIdx * 3 + 1] = ny
                normals[vIdx * 3 + 2] = nz

                uvs[vIdx * 2] = u
                uvs[vIdx * 2 + 1] = v
                vIdx++
            }
        }

        var iIdx = 0
        for (h in 0 until heightSegs) {
            for (s in 0 until radialSegs) {
                val a = h * cols + s
                val b = a + cols
                val c = a + 1
                val d = b + 1
                indices[iIdx++] = a
                indices[iIdx++] = b
                indices[iIdx++] = c
                indices[iIdx++] = c
                indices[iIdx++] = b
                indices[iIdx++] = d
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = false
        )
    }

    /**
     * World-space surface hit returned by [sampleTerrainSurface].
     */
    data class TerrainSurfaceSample(
        val heightY: Float,
        val normalX: Float,
        val normalY: Float,
        val normalZ: Float,
        val slopeDeg: Float,
        val inBounds: Boolean
    )

    /**
     * Generates a 3D terrain mesh from a normalized grayscale heightmap grid (`0f..1f` values, row-major).
     * Grid density is strictly clamped to `[MIN_GRID_SIZE, MAX_GRID_SIZE]` (`16..64`) for 60 FPS on 3-4 GB RAM phones.
     */
    fun generateFromHeightmap(
        grayscaleGrid: FloatArray,
        sourceWidth: Int,
        sourceHeight: Int,
        size: Float = 30f,
        heightScale: Float = 8f,
        gridSize: Int = 48,
        seaLevel: Float = 0f,
        snowLine: Float = 0.72f,
        cliffSlope: Float = 0.68f,
        preset: LandscapePreset = LandscapePreset.ALPINE
    ): MeshData {
        val grid = gridSize.coerceIn(MIN_GRID_SIZE, MAX_GRID_SIZE)
        val clampedSize = size.coerceIn(6f, 80f)
        val clampedHeight = heightScale.coerceIn(0.5f, 30f)
        val srcW = sourceWidth.coerceAtLeast(1)
        val srcH = sourceHeight.coerceAtLeast(1)
        val stride = grid + 1
        val vertCount = stride * stride
        val heights = FloatArray(vertCount)

        if (grayscaleGrid.isNotEmpty()) {
            for (iz in 0..grid) {
                val fy = (iz.toFloat() / grid.toFloat()) * (srcH - 1)
                val y0 = floor(fy).toInt().coerceIn(0, srcH - 1)
                val y1 = min(y0 + 1, srcH - 1)
                val ty = fy - y0
                for (ix in 0..grid) {
                    val fx = (ix.toFloat() / grid.toFloat()) * (srcW - 1)
                    val x0 = floor(fx).toInt().coerceIn(0, srcW - 1)
                    val x1 = min(x0 + 1, srcW - 1)
                    val tx = fx - x0

                    val h00 = grayscaleGrid[(y0 * srcW + x0).coerceIn(0, grayscaleGrid.lastIndex)].coerceIn(0f, 1f)
                    val h10 = grayscaleGrid[(y0 * srcW + x1).coerceIn(0, grayscaleGrid.lastIndex)].coerceIn(0f, 1f)
                    val h01 = grayscaleGrid[(y1 * srcW + x0).coerceIn(0, grayscaleGrid.lastIndex)].coerceIn(0f, 1f)
                    val h11 = grayscaleGrid[(y1 * srcW + x1).coerceIn(0, grayscaleGrid.lastIndex)].coerceIn(0f, 1f)

                    val hTop = h00 + (h10 - h00) * tx
                    val hBot = h01 + (h11 - h01) * tx
                    val hNorm = hTop + (hBot - hTop) * ty
                    heights[iz * stride + ix] = max(hNorm * clampedHeight, seaLevel)
                }
            }
        } else {
            heights.fill(seaLevel)
        }

        val rawMesh = buildGridMeshFromHeights(
            heights = heights,
            grid = grid,
            size = clampedSize
        )
        return paintTerrainBiomes(
            mesh = rawMesh,
            snowLine = snowLine,
            cliffSlope = cliffSlope,
            seaLevel = seaLevel,
            preset = preset
        )
    }

    /**
     * Converts an Android [Bitmap] into a clamped 3D terrain mesh by sampling sRGB luminance.
     * Caller owns [bitmap] lifecycle; no reference to [bitmap] is retained.
     */
    fun generateFromHeightmapBitmap(
        bitmap: Bitmap,
        size: Float = 30f,
        heightScale: Float = 8f,
        gridSize: Int = 48,
        seaLevel: Float = 0f,
        snowLine: Float = 0.72f,
        cliffSlope: Float = 0.68f,
        preset: LandscapePreset = LandscapePreset.ALPINE
    ): MeshData {
        val grid = gridSize.coerceIn(MIN_GRID_SIZE, MAX_GRID_SIZE)
        val stride = grid + 1
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val samples = FloatArray(stride * stride)
        for (iz in 0..grid) {
            val py = ((iz.toFloat() / grid.toFloat()) * (h - 1)).roundToInt().coerceIn(0, h - 1)
            for (ix in 0..grid) {
                val px = ((ix.toFloat() / grid.toFloat()) * (w - 1)).roundToInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(px, py)
                val r = AndroidColor.red(pixel) / 255f
                val g = AndroidColor.green(pixel) / 255f
                val b = AndroidColor.blue(pixel) / 255f
                samples[iz * stride + ix] = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            }
        }
        return generateFromHeightmap(
            grayscaleGrid = samples,
            sourceWidth = stride,
            sourceHeight = stride,
            size = size,
            heightScale = heightScale,
            gridSize = grid,
            seaLevel = seaLevel,
            snowLine = snowLine,
            cliffSlope = cliffSlope,
            preset = preset
        )
    }

    /**
     * Memory-safely decodes a local `.png`/`.jpg` heightmap image (downsampled to `<= 256px`),
     * converts it into a clamped 3D terrain mesh, and recycles the temporary [Bitmap] immediately.
     */
    fun generateFromHeightmapFile(
        imagePath: String,
        size: Float = 30f,
        heightScale: Float = 8f,
        gridSize: Int = 48,
        seaLevel: Float = 0f,
        snowLine: Float = 0.72f,
        cliffSlope: Float = 0.68f,
        preset: LandscapePreset = LandscapePreset.ALPINE
    ): MeshData? {
        val file = File(imagePath)
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        while (maxDim / (sampleSize * 2) >= 256) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        return try {
            generateFromHeightmapBitmap(
                bitmap = bmp,
                size = size,
                heightScale = heightScale,
                gridSize = gridSize,
                seaLevel = seaLevel,
                snowLine = snowLine,
                cliffSlope = cliffSlope,
                preset = preset
            )
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Smoothly flattens low-elevation valleys ([valleySmooth]) while keeping mountain peaks rugged,
     * and carves a meandering sinusoidal river/road channel ([width], [depth], [seed]) across the terrain.
     * Recomputes smooth vertex normals and refreshes biome vertex colors (with sandy riverbed tint).
     */
    fun carveTerrainPath(
        mesh: MeshData,
        width: Float = 3.0f,
        depth: Float = 1.2f,
        valleySmooth: Float = 0.45f,
        seed: Int = 7,
        snowLine: Float = 0.72f,
        cliffSlope: Float = 0.68f,
        seaLevel: Float = 0f,
        preset: LandscapePreset = LandscapePreset.ALPINE
    ): MeshData {
        val vCount = mesh.vertexCount
        if (vCount < 9) return mesh

        val clampedSmooth = valleySmooth.coerceIn(0f, 1f)
        val clampedWidth = width.coerceIn(0.4f, 20f)
        val clampedDepth = depth.coerceIn(0f, 12f)
        val outVerts = mesh.vertices.copyOf()

        // Measure X/Y/Z bounds
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val x = outVerts[i * 3]
            val y = outVerts[i * 3 + 1]
            val z = outVerts[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        val spanX = (maxX - minX).coerceAtLeast(1f)
        val spanY = (maxY - minY).coerceAtLeast(0.05f)
        val spanZ = (maxZ - minZ).coerceAtLeast(1f)
        val centerX = (minX + maxX) * 0.5f

        val stride = sqrt(vCount.toDouble()).roundToInt()
        val isRegularGrid = stride >= 3 && stride * stride == vCount

        // 1. Valley floor smoothing: selectively flattens low-elevation basins while preserving peaks
        if (clampedSmooth > 0.005f) {
            if (isRegularGrid) {
                val grid = stride - 1
                val passes = (1 + (clampedSmooth * 4f).toInt()).coerceIn(1, 5)
                val heights = FloatArray(vCount) { outVerts[it * 3 + 1] }
                val tmp = FloatArray(vCount)
                val targetFloor = minY + spanY * 0.14f
                for (p in 0 until passes) {
                    System.arraycopy(heights, 0, tmp, 0, vCount)
                    for (iz in 1 until grid) {
                        for (ix in 1 until grid) {
                            val idx = iz * stride + ix
                            val c = heights[idx]
                            val normH = ((c - minY) / spanY).coerceIn(0f, 1f)
                            val valleyWeight = (1f - smoothstep(0.12f, 0.48f, normH)) * clampedSmooth
                            if (valleyWeight > 0.001f) {
                                val avg = (heights[idx - 1] + heights[idx + 1] + heights[idx - stride] + heights[idx + stride]) * 0.25f
                                val blended = c + (avg - c) * (0.65f * valleyWeight)
                                tmp[idx] = blended + (targetFloor - blended) * (0.28f * valleyWeight)
                            }
                        }
                    }
                    System.arraycopy(tmp, 0, heights, 0, vCount)
                }
                for (i in 0 until vCount) {
                    outVerts[i * 3 + 1] = heights[i]
                }
            } else {
                val targetFloor = minY + spanY * 0.14f
                for (i in 0 until vCount) {
                    val y = outVerts[i * 3 + 1]
                    val normH = ((y - minY) / spanY).coerceIn(0f, 1f)
                    val valleyWeight = (1f - smoothstep(0.12f, 0.48f, normH)) * clampedSmooth
                    outVerts[i * 3 + 1] = y + (targetFloor - y) * (0.55f * valleyWeight)
                }
            }
        }

        // 2. Meandering river / road channel carving along Z
        val channelMask = FloatArray(vCount)
        if (clampedDepth > 0.005f) {
            val phase1 = (hash2D(seed, 11, seed) * 2f * PI.toFloat())
            val phase2 = (hash2D(seed, 29, seed) * 2f * PI.toFloat())
            val amp1 = spanX * (0.14f + hash2D(seed, 3, seed) * 0.12f)
            val amp2 = spanX * 0.06f
            val halfWidth = clampedWidth * 0.5f

            for (i in 0 until vCount) {
                val x = outVerts[i * 3]
                val z = outVerts[i * 3 + 2]
                val nz = ((z - minZ) / spanZ) * 2f - 1f
                val pathCenterX = centerX +
                    sin(nz * 2.4f + phase1) * amp1 +
                    sin(nz * 5.1f + phase2) * amp2
                val dist = abs(x - pathCenterX)
                if (dist < halfWidth * 1.45f) {
                    val carveProfile = 1f - smoothstep(halfWidth * 0.20f, halfWidth * 1.25f, dist)
                    outVerts[i * 3 + 1] -= clampedDepth * carveProfile
                    channelMask[i] = carveProfile
                }
            }
        }

        // 3. Recompute smooth vertex normals
        val outNormals = if (isRegularGrid) {
            recomputeGridNormals(outVerts, stride, spanX / (stride - 1).toFloat(), spanZ / (stride - 1).toFloat())
        } else {
            recomputeTriangleNormals(outVerts, mesh.indices)
        }

        val updatedMesh = mesh.copy(
            vertices = outVerts,
            normals = outNormals,
            version = System.nanoTime()
        )
        val painted = paintTerrainBiomes(
            mesh = updatedMesh,
            snowLine = snowLine,
            cliffSlope = cliffSlope,
            seaLevel = seaLevel,
            preset = preset
        )

        // Tint carved riverbed / road floor with natural damp gravel/sand tone
        if (clampedDepth > 0.005f) {
            val cols = painted.colors.copyOf()
            val bedR = 0.44f; val bedG = 0.40f; val bedB = 0.34f
            for (i in 0 until vCount) {
                val m = (channelMask[i] * 0.78f).coerceIn(0f, 0.85f)
                if (m > 0.01f) {
                    cols[i * 3] = cols[i * 3] + (bedR - cols[i * 3]) * m
                    cols[i * 3 + 1] = cols[i * 3 + 1] + (bedG - cols[i * 3 + 1]) * m
                    cols[i * 3 + 2] = cols[i * 3 + 2] + (bedB - cols[i * 3 + 2]) * m
                }
            }
            return painted.copy(colors = cols, useVertexColors = true, version = System.nanoTime())
        }
        return painted
    }

    /**
     * Fast exact world-space terrain surface sampler accounting for the terrain node's transform
     * (position, rotation, scale). Performs O(1) barycentric triangle interpolation on regular
     * landscape grids and falls back to vertical triangle intersection for arbitrary meshes.
     */
    fun sampleTerrainSurface(
        terrainNode: SceneNode,
        worldX: Float,
        worldZ: Float
    ): TerrainSurfaceSample {
        val mesh = terrainNode.mesh
            ?: return TerrainSurfaceSample(terrainNode.transform.position.y, 0f, 1f, 0f, 0f, false)
        val vCount = mesh.vertexCount
        if (vCount < 3) {
            return TerrainSurfaceSample(terrainNode.transform.position.y, 0f, 1f, 0f, 0f, false)
        }

        val worldMat = terrainNode.transform.toMatrix()
        val invMat = Math3D.invert(worldMat)
        // Transform query XZ point into terrain local space (vertical ray down local space)
        val localQuery = Math3D.transformPoint(invMat, Vec3(worldX, terrainNode.transform.position.y, worldZ))
        val lx = localQuery.x
        val lz = localQuery.z

        val stride = sqrt(vCount.toDouble()).roundToInt()
        val isRegularGrid = stride >= 2 && stride * stride == vCount

        var hitLocalY = 0f
        var lnx = 0f; var lny = 1f; var lnz = 0f
        var inBounds = false

        if (isRegularGrid) {
            val grid = stride - 1
            val minX = mesh.vertices[0]
            val minZ = mesh.vertices[2]
            val maxX = mesh.vertices[(stride - 1) * 3]
            val maxZ = mesh.vertices[((stride - 1) * stride) * 3 + 2]
            val spanX = maxX - minX
            val spanZ = maxZ - minZ

            if (abs(spanX) > 1e-4f && abs(spanZ) > 1e-4f) {
                val uRaw = (lx - minX) / spanX
                val vRaw = (lz - minZ) / spanZ
                inBounds = uRaw in -1e-4f..1.0001f && vRaw in -1e-4f..1.0001f
                val u = uRaw.coerceIn(0f, 1f)
                val v = vRaw.coerceIn(0f, 1f)

                val gx = u * grid
                val gz = v * grid
                val ix = floor(gx).toInt().coerceIn(0, grid - 1)
                val iz = floor(gz).toInt().coerceIn(0, grid - 1)
                val fx = (gx - ix).coerceIn(0f, 1f)
                val fz = (gz - iz).coerceIn(0f, 1f)

                val tl = iz * stride + ix
                val tr = tl + 1
                val bl = (iz + 1) * stride + ix
                val br = bl + 1

                val yTL = mesh.vertices[tl * 3 + 1]
                val yTR = mesh.vertices[tr * 3 + 1]
                val yBL = mesh.vertices[bl * 3 + 1]
                val yBR = mesh.vertices[br * 3 + 1]

                // Exact triangulation match: (tl, bl, tr) when fx + fz <= 1, else (tr, bl, br)
                val wTL: Float; val wTR: Float; val wBL: Float; val wBR: Float
                if (fx + fz <= 1f) {
                    wTL = 1f - fx - fz
                    wTR = fx
                    wBL = fz
                    wBR = 0f
                } else {
                    wTL = 0f
                    wTR = 1f - fz
                    wBL = 1f - fx
                    wBR = fx + fz - 1f
                }
                hitLocalY = yTL * wTL + yTR * wTR + yBL * wBL + yBR * wBR
                lnx = mesh.normals[tl * 3] * wTL + mesh.normals[tr * 3] * wTR +
                    mesh.normals[bl * 3] * wBL + mesh.normals[br * 3] * wBR
                lny = mesh.normals[tl * 3 + 1] * wTL + mesh.normals[tr * 3 + 1] * wTR +
                    mesh.normals[bl * 3 + 1] * wBL + mesh.normals[br * 3 + 1] * wBR
                lnz = mesh.normals[tl * 3 + 2] * wTL + mesh.normals[tr * 3 + 2] * wTR +
                    mesh.normals[bl * 3 + 2] * wBL + mesh.normals[br * 3 + 2] * wBR
            }
        } else {
            // Fallback: scan triangles for vertical ray intersection at (lx, lz)
            val verts = mesh.vertices
            val idx = mesh.indices
            var bestY = Float.NEGATIVE_INFINITY
            var t = 0
            while (t + 2 < idx.size) {
                val i0 = idx[t] * 3
                val i1 = idx[t + 1] * 3
                val i2 = idx[t + 2] * 3
                val ax = verts[i0]; val ay = verts[i0 + 1]; val az = verts[i0 + 2]
                val bx = verts[i1]; val by = verts[i1 + 1]; val bz = verts[i1 + 2]
                val cx = verts[i2]; val cy = verts[i2 + 1]; val cz = verts[i2 + 2]
                val denom = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz)
                if (abs(denom) > 1e-6f) {
                    val w0 = ((bz - cz) * (lx - cx) + (cx - bx) * (lz - cz)) / denom
                    val w1 = ((cz - az) * (lx - cx) + (ax - cx) * (lz - cz)) / denom
                    val w2 = 1f - w0 - w1
                    if (w0 >= -1e-4f && w1 >= -1e-4f && w2 >= -1e-4f) {
                        val y = w0 * ay + w1 * by + w2 * cy
                        if (y > bestY) {
                            bestY = y
                            hitLocalY = y
                            lnx = w0 * mesh.normals[i0] + w1 * mesh.normals[i1] + w2 * mesh.normals[i2]
                            lny = w0 * mesh.normals[i0 + 1] + w1 * mesh.normals[i1 + 1] + w2 * mesh.normals[i2 + 1]
                            lnz = w0 * mesh.normals[i0 + 2] + w1 * mesh.normals[i1 + 2] + w2 * mesh.normals[i2 + 2]
                            inBounds = true
                        }
                    }
                }
                t += 3
            }
        }

        val worldHit = Math3D.transformPoint(worldMat, Vec3(lx, hitLocalY, lz))
        // Transform normal via inverse-transpose upper-left 3x3 of worldMat (= transpose of invMat)
        var wnx = invMat[0] * lnx + invMat[1] * lny + invMat[2] * lnz
        var wny = invMat[4] * lnx + invMat[5] * lny + invMat[6] * lnz
        var wnz = invMat[8] * lnx + invMat[9] * lny + invMat[10] * lnz
        val nLen = sqrt(wnx * wnx + wny * wny + wnz * wnz).coerceAtLeast(1e-5f)
        wnx /= nLen; wny /= nLen; wnz /= nLen
        if (wny < 0f) {
            wnx = -wnx; wny = -wny; wnz = -wnz
        }
        val slopeDeg = (acos(wny.coerceIn(-1f, 1f)) * (180.0 / PI)).toFloat()
        return TerrainSurfaceSample(
            heightY = worldHit.y,
            normalX = wnx,
            normalY = wny,
            normalZ = wnz,
            slopeDeg = slopeDeg,
            inBounds = inBounds
        )
    }

    private fun buildGridMeshFromHeights(heights: FloatArray, grid: Int, size: Float): MeshData {
        val stride = grid + 1
        val vertCount = stride * stride
        val half = size * 0.5f
        val cellStep = size / grid.toFloat()

        val vertices = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val colors = FloatArray(vertCount * 3) { 1f }

        for (iz in 0..grid) {
            val vz = iz.toFloat() / grid.toFloat()
            val wz = vz * size - half
            for (ix in 0..grid) {
                val vx = ix.toFloat() / grid.toFloat()
                val wx = vx * size - half
                val idx = iz * stride + ix
                vertices[idx * 3] = wx
                vertices[idx * 3 + 1] = heights[idx]
                vertices[idx * 3 + 2] = wz
                uvs[idx * 2] = vx * 4f
                uvs[idx * 2 + 1] = vz * 4f
            }
        }
        val normals = recomputeGridNormals(vertices, stride, cellStep, cellStep)

        val indices = IntArray(grid * grid * 6)
        var ptr = 0
        for (iz in 0 until grid) {
            for (ix in 0 until grid) {
                val tl = iz * stride + ix
                val tr = tl + 1
                val bl = (iz + 1) * stride + ix
                val br = bl + 1
                indices[ptr++] = tl
                indices[ptr++] = bl
                indices[ptr++] = tr
                indices[ptr++] = tr
                indices[ptr++] = bl
                indices[ptr++] = br
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )
    }

    private fun recomputeGridNormals(
        vertices: FloatArray,
        stride: Int,
        stepX: Float,
        stepZ: Float
    ): FloatArray {
        val grid = stride - 1
        val normals = FloatArray(vertices.size)
        val sx = stepX.coerceAtLeast(1e-4f)
        val sz = stepZ.coerceAtLeast(1e-4f)
        for (iz in 0..grid) {
            for (ix in 0..grid) {
                val idx = iz * stride + ix
                val hL = vertices[(iz * stride + max(ix - 1, 0)) * 3 + 1]
                val hR = vertices[(iz * stride + min(ix + 1, grid)) * 3 + 1]
                val hD = vertices[(max(iz - 1, 0) * stride + ix) * 3 + 1]
                val hU = vertices[(min(iz + 1, grid) * stride + ix) * 3 + 1]
                var nx = (hL - hR) / (2f * sx)
                var ny = 1f
                var nz = (hD - hU) / (2f * sz)
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= len; ny /= len; nz /= len
                normals[idx * 3] = nx
                normals[idx * 3 + 1] = ny
                normals[idx * 3 + 2] = nz
            }
        }
        return normals
    }

    private fun recomputeTriangleNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        val normals = FloatArray(vertices.size)
        var t = 0
        while (t + 2 < indices.size) {
            val i0 = indices[t] * 3
            val i1 = indices[t + 1] * 3
            val i2 = indices[t + 2] * 3
            val ux = vertices[i1] - vertices[i0]
            val uy = vertices[i1 + 1] - vertices[i0 + 1]
            val uz = vertices[i1 + 2] - vertices[i0 + 2]
            val vx = vertices[i2] - vertices[i0]
            val vy = vertices[i2 + 1] - vertices[i0 + 1]
            val vz = vertices[i2 + 2] - vertices[i0 + 2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            normals[i0] += nx; normals[i0 + 1] += ny; normals[i0 + 2] += nz
            normals[i1] += nx; normals[i1 + 1] += ny; normals[i1 + 2] += nz
            normals[i2] += nx; normals[i2 + 1] += ny; normals[i2 + 2] += nz
            t += 3
        }
        var i = 0
        while (i + 2 < normals.size) {
            val len = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
            if (len > 1e-5f) {
                normals[i] /= len; normals[i + 1] /= len; normals[i + 2] /= len
            } else {
                normals[i] = 0f; normals[i + 1] = 1f; normals[i + 2] = 0f
            }
            i += 3
        }
        return normals
    }
}
