package com.example.engine.model

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Phase 14C — World & Nature Pro JNI bridge + 100%-parity pure-Kotlin JVM fallback.
 *
 * Mirrors `app/src/main/cpp/world_nature_pro.cpp`:
 *  - Hydraulic droplet + thermal talus-slip terrain erosion (`erodeTerrain`)
 *  - Space Colonization + Leonardo Pipe-Model (r^2.5) branching trees (`growTreePro`)
 *  - Terrain-conforming curved wind-grass ribbons (`buildWindGrass`)
 */
object NativeWorldNatureBridge {

    const val DNAT_MAGIC = 0x444E4154
    const val MIN_GRID = 16
    const val MAX_GRID = 192
    const val MAX_DROPLETS = 100_000
    const val MAX_THERMAL_STEPS = 40
    const val MIN_ATTRACTORS = 40
    const val MAX_ATTRACTORS = 600
    const val MIN_GRASS_BLADES = 50
    const val MAX_GRASS_BLADES = 12_000

    private const val PI_F = 3.141592653589793f
    private const val TWO_PI_F = 6.283185307179586f
    private const val DEG_TO_RAD_F = PI_F / 180.0f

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

    enum class TreeSpecies(val id: Int, val slug: String) {
        OAK(0, "oak"),
        PINE(1, "pine"),
        BANYAN(2, "banyan"),
        WILLOW(3, "willow"),
        PALM(4, "palm");

        companion object {
            fun fromString(raw: String): TreeSpecies = when (raw.trim().lowercase()) {
                "pine", "conifer", "spruce", "fir" -> PINE
                "banyan", "fig", "umbrella", "ficus" -> BANYAN
                "willow", "weeping_willow", "weeping" -> WILLOW
                "palm", "coconut", "tropical" -> PALM
                else -> OAK
            }
        }
    }

    data class NatureMeshResult(
        val mesh: MeshData,
        val heightfield: FloatArray,
        val heightGridSize: Int,
        val usedNative: Boolean
    )

    @JvmStatic
    private external fun nativeErodeTerrain(
        gridSize: Int,
        worldSize: Float,
        heightScale: Float,
        droplets: Int,
        thermalSteps: Int,
        talusAngleDeg: Float,
        seed: Int,
        optionalInputHeights: FloatArray?
    ): ByteArray?

    @JvmStatic
    private external fun nativeGrowTreePro(
        speciesId: Int,
        height: Float,
        crownRadius: Float,
        trunkRadius: Float,
        attractors: Int,
        leafDensity: Float,
        seed: Int
    ): ByteArray?

    @JvmStatic
    private external fun nativeBuildWindGrass(
        width: Float,
        depth: Float,
        bladeCount: Int,
        bladeHeight: Float,
        bladeWidth: Float,
        windLean: Float,
        seed: Int,
        terrainHeights: FloatArray?,
        terrainGridSize: Int,
        terrainWorldSize: Float,
        terrainOriginX: Float,
        terrainOriginY: Float,
        terrainOriginZ: Float
    ): ByteArray?

    fun erodeTerrain(
        gridSize: Int = 64,
        worldSize: Float = 24f,
        heightScale: Float = 5.5f,
        droplets: Int = 25_000,
        thermalSteps: Int = 8,
        talusAngleDeg: Float = 42f,
        seed: Int = 42,
        inputHeights: FloatArray? = null
    ): NatureMeshResult {
        val g = gridSize.coerceIn(MIN_GRID, MAX_GRID)
        val ws = worldSize.coerceIn(2f, 200f)
        val hs = heightScale.coerceIn(0.2f, 50f)
        val drops = droplets.coerceIn(0, MAX_DROPLETS)
        val therm = thermalSteps.coerceIn(0, MAX_THERMAL_STEPS)
        val talus = talusAngleDeg.coerceIn(20f, 70f)

        if (hasNativeAccel) {
            try {
                val bytes = nativeErodeTerrain(g, ws, hs, drops, therm, talus, seed, inputHeights)
                val decoded = decodeDnatBytes(bytes, usedNative = true)
                if (decoded != null) return decoded
            } catch (_: UnsatisfiedLinkError) {
                // Fall through to pure-Kotlin fallback
            }
        }
        return erodeTerrainKotlinFallback(g, ws, hs, drops, therm, talus, seed, inputHeights)
    }

    fun growTreePro(
        species: TreeSpecies = TreeSpecies.OAK,
        height: Float = 5.5f,
        crownRadius: Float = 2.4f,
        trunkRadius: Float = 0.28f,
        attractors: Int = 220,
        leafDensity: Float = 0.85f,
        seed: Int = 42
    ): NatureMeshResult {
        val h = height.coerceIn(1.5f, 25f)
        val cr = crownRadius.coerceIn(0.8f, 12f)
        val tr = trunkRadius.coerceIn(0.08f, 2f)
        val attr = attractors.coerceIn(MIN_ATTRACTORS, MAX_ATTRACTORS)
        val ld = leafDensity.coerceIn(0f, 1f)

        if (hasNativeAccel) {
            try {
                val bytes = nativeGrowTreePro(species.id, h, cr, tr, attr, ld, seed)
                val decoded = decodeDnatBytes(bytes, usedNative = true)
                if (decoded != null) return decoded
            } catch (_: UnsatisfiedLinkError) {
                // Fall through to pure-Kotlin fallback
            }
        }
        return growTreeProKotlinFallback(species.id, h, cr, tr, attr, ld, seed)
    }

    fun buildWindGrass(
        width: Float = 14f,
        depth: Float = 14f,
        bladeCount: Int = 2000,
        bladeHeight: Float = 0.35f,
        bladeWidth: Float = 0.045f,
        windLean: Float = 0.35f,
        seed: Int = 42,
        terrainHeights: FloatArray? = null,
        terrainGridSize: Int = 0,
        terrainWorldSize: Float = 24f,
        terrainOriginX: Float = 0f,
        terrainOriginY: Float = 0f,
        terrainOriginZ: Float = 0f
    ): NatureMeshResult {
        val w = width.coerceIn(0.5f, 200f)
        val d = depth.coerceIn(0.5f, 200f)
        val blades = bladeCount.coerceIn(MIN_GRASS_BLADES, MAX_GRASS_BLADES)
        val bh = bladeHeight.coerceIn(0.08f, 1.5f)
        val bw = bladeWidth.coerceIn(0.01f, 0.12f)
        val lean = windLean.coerceIn(0f, 1f)

        if (hasNativeAccel) {
            try {
                val bytes = nativeBuildWindGrass(
                    w, d, blades, bh, bw, lean, seed,
                    terrainHeights, terrainGridSize, terrainWorldSize,
                    terrainOriginX, terrainOriginY, terrainOriginZ
                )
                val decoded = decodeDnatBytes(bytes, usedNative = true)
                if (decoded != null) return decoded
            } catch (_: UnsatisfiedLinkError) {
                // Fall through to pure-Kotlin fallback
            }
        }
        return buildWindGrassKotlinFallback(
            w, d, blades, bh, bw, lean, seed,
            terrainHeights, terrainGridSize, terrainWorldSize,
            terrainOriginX, terrainOriginY, terrainOriginZ
        )
    }

    internal fun decodeDnatBytes(bytes: ByteArray?, usedNative: Boolean): NatureMeshResult? {
        if (bytes == null || bytes.size < 16) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        if (magic != DNAT_MAGIC) return null
        val vc = bb.int
        val tc = bb.int
        val hg = bb.int
        if (vc < 0 || tc < 0 || hg < 0) return null
        val expectedBytes = 16L +
            vc.toLong() * (3L + 3L + 2L + 3L) * 4L +
            tc.toLong() * 3L * 4L +
            hg.toLong() * hg.toLong() * 4L
        if (expectedBytes > bytes.size.toLong()) return null

        val verts = FloatArray(vc * 3) { bb.float }
        val norms = FloatArray(vc * 3) { bb.float }
        val uvs = FloatArray(vc * 2) { bb.float }
        val colors = FloatArray(vc * 3) { bb.float }
        val indices = IntArray(tc * 3) { bb.int }
        val heights = if (hg > 0) FloatArray(hg * hg) { bb.float } else FloatArray(0)

        return NatureMeshResult(
            mesh = MeshData(
                vertices = verts,
                normals = norms,
                uvs = uvs,
                indices = indices,
                colors = colors,
                useVertexColors = colors.isNotEmpty()
            ),
            heightfield = heights,
            heightGridSize = hg,
            usedNative = usedNative
        )
    }

    // ---------- Pure-Kotlin 1:1 Parity Helpers ----------

    private class XorShift32(seed: Int) {
        private var state: UInt = run {
            val s = seed.toUInt()
            val v = if (s == 0u) 0x9E3779B9u else (s * 747796405u + 2891336453u)
            if (v == 0u) 0x6C078965u else v
        }

        fun nextU32(): UInt {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x shr 17)
            x = x xor (x shl 5)
            state = x
            return x
        }

        fun next01(): Float = (nextU32() and 0x00FFFFFFu).toFloat() * (1f / 16777215f)
        fun range(lo: Float, hi: Float): Float = lo + (hi - lo) * next01()
    }

    private class MeshAcc(initialVerts: Int = 256, initialIndices: Int = 512) {
        var verts = FloatArray(initialVerts * 3)
        var norms = FloatArray(initialVerts * 3)
        var uvs = FloatArray(initialVerts * 2)
        var cols = FloatArray(initialVerts * 3)
        var inds = IntArray(initialIndices)
        var vc = 0
        var ic = 0

        private fun ensureVert() {
            if (vc * 3 + 3 > verts.size) {
                val cap = max(verts.size * 2, 3 * 64)
                verts = verts.copyOf(cap)
                norms = norms.copyOf(cap)
                cols = cols.copyOf(cap)
                uvs = uvs.copyOf((cap / 3) * 2)
            }
        }

        private fun ensureInd(extra: Int) {
            if (ic + extra > inds.size) {
                inds = inds.copyOf(max(inds.size * 2, ic + extra + 64))
            }
        }

        fun pushVert(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, r: Float, g: Float, b: Float) {
            ensureVert()
            val v3 = vc * 3
            val v2 = vc * 2
            verts[v3] = px; verts[v3 + 1] = py; verts[v3 + 2] = pz
            norms[v3] = nx; norms[v3 + 1] = ny; norms[v3 + 2] = nz
            uvs[v2] = u; uvs[v2 + 1] = v
            cols[v3] = r.coerceIn(0f, 1f); cols[v3 + 1] = g.coerceIn(0f, 1f); cols[v3 + 2] = b.coerceIn(0f, 1f)
            vc++
        }

        fun pushTri(a: Int, b: Int, c: Int) {
            ensureInd(3)
            inds[ic++] = a; inds[ic++] = b; inds[ic++] = c
        }

        fun toMeshData(): MeshData = MeshData(
            vertices = verts.copyOf(vc * 3),
            normals = norms.copyOf(vc * 3),
            uvs = uvs.copyOf(vc * 2),
            indices = inds.copyOf(ic),
            colors = cols.copyOf(vc * 3),
            useVertexColors = vc > 0
        )
    }

    private fun hash2(x: Int, y: Int, seed: UInt): Float {
        var n = x.toUInt() * 374761393u + y.toUInt() * 668265263u + seed * 1442695041u
        n = (n xor (n shr 13)) * 1274126177u
        n = n xor (n shr 16)
        return (n and 0x00FFFFFFu).toFloat() * (1f / 16777215f)
    }

    private fun noise2D(x: Float, y: Float, seed: UInt): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val a = hash2(ix, iy, seed)
        val b = hash2(ix + 1, iy, seed)
        val c = hash2(ix, iy + 1, seed)
        val d = hash2(ix + 1, iy + 1, seed)
        return lerp(lerp(a, b, ux), lerp(c, d, ux), uy)
    }

    private fun ridgedFbm2D(x: Float, y: Float, seed: UInt): Float {
        var sum = 0f
        var amp = 0.52f
        var freq = 1f
        var norm = 0f
        for (o in 0 until 5) {
            val n = noise2D(x * freq, y * freq, seed + (o * 19).toUInt())
            val r = 1f - abs(n * 2f - 1f)
            sum += r * r * amp
            norm += amp
            freq *= 2.05f
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val d = e1 - e0
        if (abs(d) < 1e-7f) return if (x >= e1) 1f else 0f
        val t = ((x - e0) / d).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun sampleBilinearHeight(
        h: FloatArray,
        g: Int,
        fx: Float,
        fz: Float,
        gradOut: FloatArray? = null
    ): Float {
        val maxC = (g - 1).toFloat() - 1e-4f
        val cx = fx.coerceIn(0f, maxC)
        val cz = fz.coerceIn(0f, maxC)
        val ix = cx.toInt().coerceIn(0, g - 2)
        val iz = cz.toInt().coerceIn(0, g - 2)
        val tx = cx - ix
        val tz = cz - iz
        val h00 = h[iz * g + ix]
        val h10 = h[iz * g + ix + 1]
        val h01 = h[(iz + 1) * g + ix]
        val h11 = h[(iz + 1) * g + ix + 1]
        if (gradOut != null) {
            gradOut[0] = (h10 - h00) * (1f - tz) + (h11 - h01) * tz
            gradOut[1] = (h01 - h00) * (1f - tx) + (h11 - h10) * tx
        }
        return lerp(lerp(h00, h10, tx), lerp(h01, h11, tx), tz)
    }

    private fun normVec(x: Float, y: Float, z: Float, fx: Float = 0f, fy: Float = 1f, fz: Float = 0f): Triple<Float, Float, Float> {
        val l = sqrt(max(0f, x * x + y * y + z * z))
        return if (!l.isFinite() || l < 1e-7f) Triple(fx, fy, fz) else Triple(x / l, y / l, z / l)
    }

    private fun crossVec(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Triple<Float, Float, Float> =
        Triple(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx)

    private fun erodeTerrainKotlinFallback(
        g: Int,
        worldSize: Float,
        heightScale: Float,
        droplets: Int,
        thermalSteps: Int,
        talusAngleDeg: Float,
        seed: Int,
        inputHeights: FloatArray?
    ): NatureMeshResult {
        val total = g * g
        val cellStep = worldSize / (g - 1).toFloat()
        val h = FloatArray(total)
        val seedU = (seed * 73856093 + 19349663).toUInt()

        if (inputHeights != null && inputHeights.size >= total) {
            for (i in 0 until total) {
                val v = inputHeights[i]
                h[i] = if (v.isFinite()) v else 0f
            }
        } else {
            for (z in 0 until g) {
                val nz = (z.toFloat() / (g - 1).toFloat()) * 2f - 1f
                for (x in 0 until g) {
                    val nx = (x.toFloat() / (g - 1).toFloat()) * 2f - 1f
                    val radial = sqrt(nx * nx + nz * nz)
                    val dome = (1f - radial * 0.68f).coerceIn(0.08f, 1f)
                    val ridge = ridgedFbm2D((nx + 1.3f) * 2.2f, (nz - 0.7f) * 2.2f, seedU)
                    h[z * g + x] = ridge * dome * heightScale
                }
            }
        }
        val initialH = h.copyOf()

        if (droplets > 0) {
            val brush = floatArrayOf(0.0625f, 0.125f, 0.0625f, 0.125f, 0.25f, 0.125f, 0.0625f, 0.125f, 0.0625f)
            val rng = XorShift32(seed xor 0x517CC1B7)
            val grad = FloatArray(2)
            for (d in 0 until droplets) {
                var px = rng.range(1f, (g - 2).toFloat())
                var pz = rng.range(1f, (g - 2).toFloat())
                var dx = 0f
                var dz = 0f
                var speed = 1f
                var water = 1f
                var sediment = 0f
                for (step in 0 until 48) {
                    val oldH = sampleBilinearHeight(h, g, px, pz, grad)
                    dx = dx * 0.08f - grad[0] * 0.92f
                    dz = dz * 0.08f - grad[1] * 0.92f
                    val dirLen = sqrt(dx * dx + dz * dz)
                    if (dirLen < 1e-5f) {
                        val a = rng.range(0f, TWO_PI_F)
                        dx = cos(a); dz = sin(a)
                    } else {
                        dx /= dirLen; dz /= dirLen
                    }
                    val nx = px + dx
                    val nz = pz + dz
                    if (nx < 1f || nx >= (g - 2).toFloat() || nz < 1f || nz >= (g - 2).toFloat()) break
                    val newH = sampleBilinearHeight(h, g, nx, nz)
                    val deltaH = newH - oldH
                    val cap = max(-deltaH, 0.01f) * speed * water * 4.0f
                    val cx = px.roundToInt().coerceIn(1, g - 2)
                    val cz = pz.roundToInt().coerceIn(1, g - 2)
                    if (sediment > cap || deltaH > 0f) {
                        val amount = if (deltaH > 0f) min(deltaH, sediment) else (sediment - cap) * 0.28f
                        sediment -= amount
                        for (oz in -1..1) {
                            for (ox in -1..1) {
                                h[(cz + oz) * g + (cx + ox)] += amount * brush[(oz + 1) * 3 + (ox + 1)]
                            }
                        }
                    } else {
                        val maxErode = max(0f, -deltaH)
                        val amount = min((cap - sediment) * 0.30f, maxErode * 0.99f + 0.002f * water)
                        for (oz in -1..1) {
                            for (ox in -1..1) {
                                val ci = (cz + oz) * g + (cx + ox)
                                val delta = min(h[ci], amount * brush[(oz + 1) * 3 + (ox + 1)])
                                h[ci] -= delta
                                sediment += delta
                            }
                        }
                    }
                    speed = sqrt(max(0f, speed * speed + max(0f, -deltaH) * 4.0f))
                    water *= 0.985f
                    if (water < 0.01f) break
                    px = nx; pz = nz
                }
            }
        }

        if (thermalSteps > 0) {
            val talusThreshold = tan(talusAngleDeg * DEG_TO_RAD_F) * cellStep
            val deltaBuf = FloatArray(total)
            val kNx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
            val kNz = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)
            val kDist = floatArrayOf(1.4142f, 1f, 1.4142f, 1f, 1f, 1.4142f, 1f, 1.4142f)
            val diffs = FloatArray(8)
            for (step in 0 until thermalSteps) {
                deltaBuf.fill(0f)
                for (z in 1 until g - 1) {
                    for (x in 1 until g - 1) {
                        val idx = z * g + x
                        val ch = h[idx]
                        var maxDiff = 0f
                        var totalExcess = 0f
                        for (n in 0 until 8) {
                            val nh = h[(z + kNz[n]) * g + (x + kNx[n])]
                            val d = (ch - nh) - talusThreshold * kDist[n]
                            if (d > 0f) {
                                diffs[n] = d
                                totalExcess += d
                                if (d > maxDiff) maxDiff = d
                            } else {
                                diffs[n] = 0f
                            }
                        }
                        if (totalExcess > 1e-6f && maxDiff > 0f) {
                            val move = 0.35f * maxDiff
                            deltaBuf[idx] -= move
                            for (n in 0 until 8) {
                                if (diffs[n] > 0f) {
                                    deltaBuf[(z + kNz[n]) * g + (x + kNx[n])] += move * (diffs[n] / totalExcess)
                                }
                            }
                        }
                    }
                }
                for (i in 0 until total) h[i] = max(0f, h[i] + deltaBuf[i])
            }
        }

        var minH = Float.POSITIVE_INFINITY
        var maxH = Float.NEGATIVE_INFINITY
        for (v in h) {
            if (v < minH) minH = v
            if (v > maxH) maxH = v
        }
        val spanH = max(maxH - minH, 1e-4f)
        val halfW = worldSize * 0.5f
        val acc = MeshAcc(total, (g - 1) * (g - 1) * 6)

        for (z in 0 until g) {
            val vz = z.toFloat() / (g - 1).toFloat()
            val wz = -halfW + vz * worldSize
            for (x in 0 until g) {
                val ux = x.toFloat() / (g - 1).toFloat()
                val wx = -halfW + ux * worldSize
                val idx = z * g + x
                val wy = h[idx]
                val hL = h[z * g + max(0, x - 1)]
                val hR = h[z * g + min(g - 1, x + 1)]
                val hD = h[max(0, z - 1) * g + x]
                val hU = h[min(g - 1, z + 1) * g + x]
                val (nx, ny, nz) = normVec(hL - hR, 2f * cellStep, hD - hU)

                val normH = ((wy - minH) / spanH).coerceIn(0f, 1f)
                val slope = 1f - ny.coerceIn(0f, 1f)
                val eroded = ((initialH[idx] - wy) / max(heightScale * 0.18f, 0.05f)).coerceIn(0f, 1f)

                val t1 = smoothstep(0.10f, 0.50f, normH)
                var r = lerp(0.24f, 0.31f, t1); var gg = lerp(0.42f, 0.49f, t1); var b = lerp(0.18f, 0.22f, t1)
                val t2 = smoothstep(0.22f, 0.52f, slope)
                r = lerp(r, 0.44f, t2); gg = lerp(gg, 0.42f, t2); b = lerp(b, 0.39f, t2)
                val t3 = eroded * 0.65f
                r = lerp(r, 0.30f, t3); gg = lerp(gg, 0.24f, t3); b = lerp(b, 0.18f, t3)
                val snow = smoothstep(0.68f, 0.88f, normH) * smoothstep(0.42f, 0.72f, ny)
                r = lerp(r, 0.92f, snow); gg = lerp(gg, 0.95f, snow); b = lerp(b, 0.98f, snow)

                acc.pushVert(wx, wy, wz, nx, ny, nz, ux, vz, r, gg, b)
            }
        }
        for (z in 0 until g - 1) {
            for (x in 0 until g - 1) {
                val i00 = z * g + x
                val i10 = i00 + 1
                val i01 = i00 + g
                val i11 = i01 + 1
                acc.pushTri(i00, i01, i10)
                acc.pushTri(i10, i01, i11)
            }
        }
        return NatureMeshResult(acc.toMeshData(), h, g, usedNative = false)
    }

    private fun addTaperedTube(
        acc: MeshAcc,
        p0x: Float, p0y: Float, p0z: Float,
        p1x: Float, p1y: Float, p1z: Float,
        r0: Float, r1: Float, sides: Int,
        v0: Float, v1: Float,
        c0: FloatArray, c1: FloatArray
    ) {
        val ax = p1x - p0x; val ay = p1y - p0y; val az = p1z - p0z
        val segLen = sqrt(ax * ax + ay * ay + az * az)
        if (segLen < 1e-5f) return
        val ux = ax / segLen; val uy = ay / segLen; val uz = az / segLen
        val refX = if (abs(uy) < 0.9f) 0f else 1f
        val refY = if (abs(uy) < 0.9f) 1f else 0f
        val (txRaw, tyRaw, tzRaw) = crossVec(refX, refY, 0f, ux, uy, uz)
        val (tx, ty, tz) = normVec(txRaw, tyRaw, tzRaw, 1f, 0f, 0f)
        val (bxRaw, byRaw, bzRaw) = crossVec(ux, uy, uz, tx, ty, tz)
        val (bx, by, bz) = normVec(bxRaw, byRaw, bzRaw, 0f, 0f, 1f)

        val base = acc.vc
        val ringVerts = sides + 1
        for (s in 0..sides) {
            val u = s.toFloat() / sides.toFloat()
            val ang = u * TWO_PI_F
            val ca = cos(ang); val sa = sin(ang)
            val (rx, ry, rz) = normVec(tx * ca + bx * sa, ty * ca + by * sa, tz * ca + bz * sa)
            acc.pushVert(p0x + rx * r0, p0y + ry * r0, p0z + rz * r0, rx, ry, rz, u, v0, c0[0], c0[1], c0[2])
        }
        for (s in 0..sides) {
            val u = s.toFloat() / sides.toFloat()
            val ang = u * TWO_PI_F
            val ca = cos(ang); val sa = sin(ang)
            val (rx, ry, rz) = normVec(tx * ca + bx * sa, ty * ca + by * sa, tz * ca + bz * sa)
            acc.pushVert(p1x + rx * r1, p1y + ry * r1, p1z + rz * r1, rx, ry, rz, u, v1, c1[0], c1[1], c1[2])
        }
        for (s in 0 until sides) {
            val a = base + s; val b = base + s + 1
            val c = base + ringVerts + s; val d = base + ringVerts + s + 1
            acc.pushTri(a, c, b)
            acc.pushTri(b, c, d)
        }
    }

    private fun addLeafCluster(
        acc: MeshAcc,
        cx: Float, cy: Float, cz: Float,
        bx: Float, by: Float, bz: Float,
        radius: Float,
        dark: FloatArray, light: FloatArray,
        rng: XorShift32
    ) {
        for (q in 0 until 2) {
            val yaw = rng.range(0f, TWO_PI_F)
            val tilt = rng.range(0.25f, 0.95f) * if (q == 0) 1f else -1f
            val (dx, dy, dz) = normVec(
                cos(yaw) * cos(tilt) + bx * 0.35f,
                sin(tilt) * 0.7f + by * 0.35f,
                sin(yaw) * cos(tilt) + bz * 0.35f
            )
            val refX = if (abs(dy) < 0.9f) 0f else 1f
            val refY = if (abs(dy) < 0.9f) 1f else 0f
            val (rxRaw, ryRaw, rzRaw) = crossVec(refX, refY, 0f, dx, dy, dz)
            val (rx, ry, rz) = normVec(rxRaw, ryRaw, rzRaw, 1f, 0f, 0f)
            val (fxRaw, fyRaw, fzRaw) = crossVec(dx, dy, dz, rx, ry, rz)
            val (fx, fy, fz) = normVec(fxRaw, fyRaw, fzRaw, 0f, 0f, 1f)
            val w = radius * rng.range(0.75f, 1.15f)
            val l = radius * rng.range(1.05f, 1.45f)
            val shade = (cy * 0.12f + rng.range(0.15f, 0.85f)).coerceIn(0f, 1f)
            val cr = lerp(dark[0], light[0], shade)
            val cg = lerp(dark[1], light[1], shade)
            val cb = lerp(dark[2], light[2], shade)
            val (nx, ny, nz) = normVec(dx, dy + 0.45f, dz)
            val b = acc.vc
            acc.pushVert(cx - fx * l * 0.55f, cy - fy * l * 0.55f, cz - fz * l * 0.55f, nx, ny, nz, 0.5f, 0f, cr * 0.78f, cg * 0.78f, cb * 0.78f)
            acc.pushVert(cx + rx * w * 0.55f, cy + ry * w * 0.55f, cz + rz * w * 0.55f, nx, ny, nz, 1f, 0.5f, cr, cg, cb)
            acc.pushVert(cx + fx * l * 0.75f, cy + fy * l * 0.75f, cz + fz * l * 0.75f, nx, ny, nz, 0.5f, 1f, cr * 1.08f, cg * 1.08f, cb * 1.08f)
            acc.pushVert(cx - rx * w * 0.55f, cy - ry * w * 0.55f, cz - rz * w * 0.55f, nx, ny, nz, 0f, 0.5f, cr, cg, cb)
            acc.pushTri(b, b + 1, b + 2)
            acc.pushTri(b, b + 2, b + 3)
        }
    }

    private fun growTreeProKotlinFallback(
        species: Int,
        height: Float,
        crownR: Float,
        trunkR: Float,
        attractorCount: Int,
        leafDensity: Float,
        seed: Int
    ): NatureMeshResult {
        val acc = MeshAcc(1024, 2048)
        val rng = XorShift32(seed xor (species * 2654435761L.toInt()))
        val (barkDark, barkLight, leafDark, leafLight) = when (species) {
            1 -> listOf(floatArrayOf(0.24f, 0.15f, 0.10f), floatArrayOf(0.38f, 0.26f, 0.18f), floatArrayOf(0.09f, 0.24f, 0.13f), floatArrayOf(0.18f, 0.39f, 0.20f))
            2 -> listOf(floatArrayOf(0.28f, 0.22f, 0.16f), floatArrayOf(0.46f, 0.38f, 0.29f), floatArrayOf(0.14f, 0.33f, 0.11f), floatArrayOf(0.29f, 0.52f, 0.18f))
            3 -> listOf(floatArrayOf(0.27f, 0.20f, 0.14f), floatArrayOf(0.42f, 0.34f, 0.24f), floatArrayOf(0.22f, 0.39f, 0.15f), floatArrayOf(0.44f, 0.62f, 0.24f))
            4 -> listOf(floatArrayOf(0.34f, 0.25f, 0.16f), floatArrayOf(0.50f, 0.38f, 0.25f), floatArrayOf(0.18f, 0.38f, 0.13f), floatArrayOf(0.36f, 0.60f, 0.22f))
            else -> listOf(floatArrayOf(0.26f, 0.17f, 0.11f), floatArrayOf(0.42f, 0.30f, 0.21f), floatArrayOf(0.16f, 0.34f, 0.12f), floatArrayOf(0.34f, 0.56f, 0.20f))
        }

        if (species == 4) {
            val segs = 12
            val leanX = rng.range(-0.18f, 0.18f) * height
            val leanZ = rng.range(-0.18f, 0.18f) * height
            var px = 0f; var py = 0f; var pz = 0f
            for (i in 1..segs) {
                val t0 = (i - 1).toFloat() / segs
                val t1 = i.toFloat() / segs
                val curve = t1 * t1
                val cx = leanX * curve; val cy = height * t1; val cz = leanZ * curve
                val r0 = trunkR * lerp(1.45f, 0.42f, t0) * (1f + 0.06f * sin(t0 * 24f))
                val r1 = trunkR * lerp(1.45f, 0.42f, t1) * (1f + 0.06f * sin(t1 * 24f))
                val c0 = floatArrayOf(lerp(barkDark[0], barkLight[0], t0), lerp(barkDark[1], barkLight[1], t0), lerp(barkDark[2], barkLight[2], t0))
                val c1 = floatArrayOf(lerp(barkDark[0], barkLight[0], t1), lerp(barkDark[1], barkLight[1], t1), lerp(barkDark[2], barkLight[2], t1))
                addTaperedTube(acc, px, py, pz, cx, cy, cz, r0, r1, 8, t0 * 3f, t1 * 3f, c0, c1)
                px = cx; py = cy; pz = cz
            }
            for (f in 0 until 9) {
                val yaw = (f / 9f) * TWO_PI_F + rng.range(-0.18f, 0.18f)
                val fLen = crownR * rng.range(0.85f, 1.15f)
                val lift = rng.range(0.25f, 0.65f)
                val dx = cos(yaw); val dz = sin(yaw)
                var fx = px; var fy = py; var fz = pz
                for (s in 1..4) {
                    val st = s / 4f
                    val dy = lift * st - st * st * 0.92f
                    val nx = px + dx * fLen * st; val ny = py + dy * fLen * 0.55f; val nz = pz + dz * fLen * st
                    addTaperedTube(acc, fx, fy, fz, nx, ny, nz, trunkR * 0.14f * (1f - st * 0.6f), trunkR * 0.06f, 5, st, st + 0.25f, barkLight, leafDark)
                    if (leafDensity > 0.05f) {
                        addLeafCluster(acc, nx, ny, nz, 0f, 0.2f, 0f, crownR * 0.28f * (0.6f + 0.5f * leafDensity), leafDark, leafLight, rng)
                    }
                    fx = nx; fy = ny; fz = nz
                }
            }
            return NatureMeshResult(acc.toMeshData(), FloatArray(0), 0, usedNative = false)
        }

        class SkelNode(var x: Float, var y: Float, var z: Float, val parent: Int, var radius: Float) {
            var isTip = true
            var gx = 0f; var gy = 0f; var gz = 0f
            var pullCount = 0
            val children = ArrayList<Int>()
        }

        val crownBaseY = height * when (species) { 1 -> 0.20f; 2 -> 0.34f; else -> 0.38f }
        val crownSpanY = max(0.8f, height - crownBaseY)
        val ax = FloatArray(attractorCount); val ay = FloatArray(attractorCount); val az = FloatArray(attractorCount)
        val active = BooleanArray(attractorCount) { true }

        for (i in 0 until attractorCount) {
            when (species) {
                1 -> {
                    val u = rng.next01()
                    val coneR = crownR * (1f - u * 0.88f) * sqrt(rng.next01())
                    val ang = rng.range(0f, TWO_PI_F)
                    ax[i] = cos(ang) * coneR; ay[i] = crownBaseY + u * crownSpanY; az[i] = sin(ang) * coneR
                }
                2 -> {
                    val ang = rng.range(0f, TWO_PI_F)
                    val r = crownR * 1.25f * rng.next01().pow(0.45f)
                    ax[i] = cos(ang) * r; ay[i] = crownBaseY + crownSpanY * rng.range(0.32f, 0.98f); az[i] = sin(ang) * r
                }
                else -> {
                    var rx = 0f; var ry = 0f; var rz = 0f
                    for (t in 0 until 8) {
                        rx = rng.range(-1f, 1f); ry = rng.range(-0.6f, 1f); rz = rng.range(-1f, 1f)
                        if (rx * rx + ry * ry + rz * rz <= 1f) break
                    }
                    ax[i] = rx * crownR; ay[i] = crownBaseY + ((ry + 0.6f) / 1.6f) * crownSpanY; az[i] = rz * crownR
                }
            }
        }

        val stepLen = (height * 0.068f).coerceIn(0.16f, 0.72f)
        val di = max(crownR * 1.25f, stepLen * 4.2f)
        val dk = max(stepLen * 1.15f, 0.18f)
        val nodes = ArrayList<SkelNode>(attractorCount * 2 + 32)
        nodes.add(SkelNode(0f, 0f, 0f, -1, trunkR))
        val trunkSteps = max(2, ceil(crownBaseY / stepLen).toInt())
        for (s in 0 until trunkSteps) {
            val pIdx = nodes.size - 1
            val p = nodes[pIdx]
            val nIdx = nodes.size
            nodes.add(SkelNode(p.x + rng.range(-0.04f, 0.04f) * stepLen, p.y + stepLen, p.z + rng.range(-0.04f, 0.04f) * stepLen, pIdx, trunkR * 0.8f))
            p.children.add(nIdx); p.isTip = false
        }

        val biasY = if (species == 3) -0.35f else 0.22f
        for (iter in 0 until 56) {
            if (nodes.size >= 650) break
            for (nd in nodes) { nd.gx = 0f; nd.gy = 0f; nd.gz = 0f; nd.pullCount = 0 }
            var anyActive = false
            for (i in 0 until attractorCount) {
                if (!active[i]) continue
                var bestD = di; var bestIdx = -1
                for (ni in nodes.indices) {
                    val nd = nodes[ni]
                    val dx = ax[i] - nd.x; val dy = ay[i] - nd.y; val dz = az[i] - nd.z
                    val d = sqrt(dx * dx + dy * dy + dz * dz)
                    if (d < dk) { active[i] = false; bestIdx = -1; break }
                    if (d < bestD) { bestD = d; bestIdx = ni }
                }
                if (bestIdx >= 0) {
                    anyActive = true
                    val t = nodes[bestIdx]
                    val (nx, ny, nz) = normVec(ax[i] - t.x, ay[i] - t.y, az[i] - t.z)
                    t.gx += nx; t.gy += ny; t.gz += nz; t.pullCount++
                }
            }
            if (!anyActive) break
            val prevCount = nodes.size
            var added = false
            for (ni in 0 until prevCount) {
                if (nodes.size >= 650) break
                val nd = nodes[ni]
                if (nd.pullCount <= 0) continue
                val inv = 1f / nd.pullCount.toFloat()
                val (dx, dy, dz) = normVec(nd.gx * inv, nd.gy * inv + biasY, nd.gz * inv)
                val nx = nd.x + dx * stepLen; val ny = nd.y + dy * stepLen; val nz = nd.z + dz * stepLen
                var tooClose = false
                for (ci in nd.children) {
                    val ch = nodes[ci]
                    val ddx = ch.x - nx; val ddy = ch.y - ny; val ddz = ch.z - nz
                    if (sqrt(ddx * ddx + ddy * ddy + ddz * ddz) < stepLen * 0.25f) { tooClose = true; break }
                }
                if (tooClose) continue
                val nIdx = nodes.size
                nodes.add(SkelNode(nx, ny, nz, ni, trunkR * 0.08f))
                nd.children.add(nIdx); nd.isTip = false; added = true
            }
            if (!added) break
        }

        val tipR = max(0.014f, trunkR * 0.08f)
        for (ni in nodes.size - 1 downTo 0) {
            val nd = nodes[ni]
            if (nd.children.isEmpty()) {
                nd.radius = tipR
            } else {
                var accum = 0.0
                for (ci in nd.children) accum += nodes[ci].radius.toDouble().pow(2.5)
                nd.radius = max(accum, 1e-12).pow(0.4).toFloat().coerceIn(tipR, trunkR * 1.15f)
            }
        }
        nodes[0].radius = max(nodes[0].radius, trunkR * 1.45f)

        for (ni in 1 until nodes.size) {
            val ch = nodes[ni]; val par = nodes[ch.parent]
            val sides = if (ch.radius > trunkR * 0.45f) 8 else 6
            val h0 = (par.y / height).coerceIn(0f, 1f); val h1 = (ch.y / height).coerceIn(0f, 1f)
            val c0 = floatArrayOf(lerp(barkDark[0], barkLight[0], h0), lerp(barkDark[1], barkLight[1], h0), lerp(barkDark[2], barkLight[2], h0))
            val c1 = floatArrayOf(lerp(barkDark[0], barkLight[0], h1), lerp(barkDark[1], barkLight[1], h1), lerp(barkDark[2], barkLight[2], h1))
            addTaperedTube(acc, par.x, par.y, par.z, ch.x, ch.y, ch.z, par.radius, ch.radius, sides, h0 * 3f, h1 * 3f, c0, c1)
        }

        if (species == 2) {
            var roots = 0
            for (ni in 3 until nodes.size) {
                if (roots >= 6) break
                val nd = nodes[ni]
                val rH = sqrt(nd.x * nd.x + nd.z * nd.z)
                if (nd.y > crownBaseY * 0.9f && nd.y < height * 0.72f && rH > crownR * 0.42f && rng.next01() < 0.25f) {
                    addTaperedTube(acc, nd.x, nd.y, nd.z, nd.x * 0.92f, 0f, nd.z * 0.92f, trunkR * 0.14f, trunkR * 0.19f, 5, 0f, 1f, barkDark, barkLight)
                    roots++
                }
            }
        }

        if (leafDensity > 0.02f) {
            val leafScale = (crownR * (if (species == 1) 0.22f else 0.30f) * (0.55f + 0.65f * leafDensity)).coerceIn(0.18f, 1.45f)
            for (nd in nodes) {
                if (nd.y < crownBaseY * 0.85f) continue
                val emit = nd.isTip || (nd.children.size == 1 && rng.next01() < leafDensity * 0.45f)
                if (!emit) continue
                addLeafCluster(acc, nd.x, nd.y, nd.z, 0f, biasY, 0f, leafScale, leafDark, leafLight, rng)
                if (species == 3 && nd.isTip && leafDensity > 0.4f) {
                    var dy = nd.y
                    for (k in 0 until 2) {
                        dy -= leafScale * 0.9f
                        addLeafCluster(acc, nd.x, dy, nd.z, 0f, -0.6f, 0f, leafScale * 0.78f, leafDark, leafLight, rng)
                    }
                }
            }
        }
        return NatureMeshResult(acc.toMeshData(), FloatArray(0), 0, usedNative = false)
    }

    private fun buildWindGrassKotlinFallback(
        width: Float,
        depth: Float,
        bladeCount: Int,
        baseH: Float,
        baseW: Float,
        windLean: Float,
        seed: Int,
        terrainHeights: FloatArray?,
        terrainGridSize: Int,
        terrainWorldSize: Float,
        terrainOriginX: Float,
        terrainOriginY: Float,
        terrainOriginZ: Float
    ): NatureMeshResult {
        val hasTerrain = terrainHeights != null && terrainGridSize >= MIN_GRID && terrainHeights.size >= terrainGridSize * terrainGridSize
        val tws = max(terrainWorldSize, 1e-4f)
        val acc = MeshAcc(bladeCount * 7, bladeCount * 15)
        val rng = XorShift32(seed xor 0x27D4EB2D)
        val halfW = width * 0.5f; val halfD = depth * 0.5f
        val grad = FloatArray(2)

        for (b in 0 until bladeCount) {
            val lx = rng.range(-halfW, halfW)
            val lz = rng.range(-halfD, halfD)
            var ly = 0f
            var snx = 0f; var sny = 1f; var snz = 0f
            if (hasTerrain) {
                val gx = ((lx - terrainOriginX) / tws + 0.5f) * (terrainGridSize - 1).toFloat()
                val gz = ((lz - terrainOriginZ) / tws + 0.5f) * (terrainGridSize - 1).toFloat()
                ly = terrainOriginY + sampleBilinearHeight(terrainHeights!!, terrainGridSize, gx, gz, grad)
                val cell = tws / (terrainGridSize - 1).toFloat()
                val n = normVec(-grad[0], cell, -grad[1])
                snx = n.first; sny = n.second; snz = n.third
            }
            val yaw = rng.range(0f, TWO_PI_F)
            val h = baseH * rng.range(0.65f, 1.38f)
            val w = baseW * rng.range(0.75f, 1.25f)
            val bend = h * (0.14f + windLean * 0.45f) * rng.range(0.75f, 1.25f)
            val sx = cos(yaw); val sz = sin(yaw)
            val (wdx, _, wdz) = normVec(0.85f + rng.range(-0.18f, 0.18f), 0f, 0.35f + rng.range(-0.18f, 0.18f))

            val gShift = rng.range(-0.06f, 0.08f)
            val tr = (0.24f + gShift * 0.4f).coerceIn(0f, 1f)
            val tg = (0.46f + gShift).coerceIn(0f, 1f)
            val tb = 0.16f
            val (nx, ny, nz) = normVec(snx + wdx * 0.25f, sny, snz + wdz * 0.25f)
            val vb = acc.vc

            val w0 = w * 0.5f; val w1 = w * 0.38f; val w2 = w * 0.20f
            val p1x = lx + wdx * bend * 0.16f; val p1y = ly + h * 0.33f; val p1z = lz + wdz * bend * 0.16f
            val p2x = lx + wdx * bend * 0.52f; val p2y = ly + h * 0.67f; val p2z = lz + wdz * bend * 0.52f
            val pTx = lx + wdx * bend; val pTy = ly + h; val pTz = lz + wdz * bend

            acc.pushVert(lx - sx * w0, ly, lz - sz * w0, nx, ny, nz, 0f, 0f, tr * 0.45f, tg * 0.45f, tb * 0.45f)
            acc.pushVert(lx + sx * w0, ly, lz + sz * w0, nx, ny, nz, 1f, 0f, tr * 0.45f, tg * 0.45f, tb * 0.45f)
            acc.pushVert(p1x - sx * w1, p1y, p1z - sz * w1, nx, ny, nz, 0.1f, 0.33f, tr * 0.72f, tg * 0.72f, tb * 0.72f)
            acc.pushVert(p1x + sx * w1, p1y, p1z + sz * w1, nx, ny, nz, 0.9f, 0.33f, tr * 0.72f, tg * 0.72f, tb * 0.72f)
            acc.pushVert(p2x - sx * w2, p2y, p2z - sz * w2, nx, ny, nz, 0.25f, 0.67f, tr * 0.96f, tg * 0.96f, tb * 0.96f)
            acc.pushVert(p2x + sx * w2, p2y, p2z + sz * w2, nx, ny, nz, 0.75f, 0.67f, tr * 0.96f, tg * 0.96f, tb * 0.96f)
            acc.pushVert(pTx, pTy, pTz, nx, ny, nz, 0.5f, 1f, (tr * 1.15f + 0.06f).coerceIn(0f, 1f), (tg * 1.15f + 0.04f).coerceIn(0f, 1f), (tb * 1.15f).coerceIn(0f, 1f))

            acc.pushTri(vb + 0, vb + 1, vb + 2)
            acc.pushTri(vb + 1, vb + 3, vb + 2)
            acc.pushTri(vb + 2, vb + 3, vb + 4)
            acc.pushTri(vb + 3, vb + 5, vb + 4)
            acc.pushTri(vb + 4, vb + 5, vb + 6)
        }
        return NatureMeshResult(acc.toMeshData(), FloatArray(0), 0, usedNative = false)
    }
}
