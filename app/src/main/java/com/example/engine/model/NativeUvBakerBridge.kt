package com.example.engine.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class UvPackResult(
    val mesh: MeshData,
    val coveragePercent: Float,
    val chartCount: Int,
    val resolution: Int,
    val paddingPx: Int,
    val preRotateDeg: Int,
    val elapsedMs: Float,
    val usedNativeCpp: Boolean
)

data class HighToLowBakeResult(
    val normalPixels: IntArray?,
    val aoPixels: IntArray?,
    val albedoPixels: IntArray?,
    val resolution: Int,
    val elapsedMs: Float,
    val usedNativeCpp: Boolean
)

/**
 * JNI bridge + deterministic JVM/Robolectric mirror for:
 * 1. 1-Click Smart Auto-UV Unwrap & Skyline Bin Packer (`uv_baker.cpp`)
 * 2. Mobile High-to-Low Normal, AO & Albedo Baker (`uv_baker.cpp`, <= 150K source tris)
 */
object NativeUvBakerBridge {

    const val MAX_HIGH_POLY_BAKE_TRIS = 150_000

    private val nativeLoaded: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    private external fun nativeAutoUvUnwrapAndPack(
        vertices: FloatArray,
        normals: FloatArray,
        indices: IntArray,
        resolution: Int,
        paddingPx: Int,
        preRotateDeg: Int,
        outCornerUvs: FloatArray,
        outStats: FloatArray
    ): Boolean

    @JvmStatic
    private external fun nativeBakeHighToLowMaps(
        lowVerts: FloatArray,
        lowNorms: FloatArray,
        lowUvs: FloatArray,
        lowIndices: IntArray,
        highVerts: FloatArray,
        highNorms: FloatArray,
        highColors: FloatArray,
        highIndices: IntArray,
        highBaseColorArgb: Int,
        resolution: Int,
        bakeNormal: Boolean,
        bakeAo: Boolean,
        bakeAlbedo: Boolean,
        outNormalPixels: IntArray?,
        outAoPixels: IntArray?,
        outAlbedoPixels: IntArray?
    ): Float

    fun autoUvUnwrapAndPack(
        mesh: MeshData,
        resolution: Int = 1024,
        paddingPx: Int = 8,
        preRotateDeg: Int = 90
    ): UvPackResult {
        val safeRes = resolution.coerceIn(256, 2048)
        val safePad = paddingPx.coerceIn(0, 32)
        val safePreRot = when (preRotateDeg) {
            0, 45, 90 -> preRotateDeg
            else -> 90
        }
        val triCount = mesh.triangleCount
        if (triCount <= 0 || mesh.vertexCount < 3) {
            return UvPackResult(
                mesh = mesh,
                coveragePercent = 0f,
                chartCount = 0,
                resolution = safeRes,
                paddingPx = safePad,
                preRotateDeg = safePreRot,
                elapsedMs = 0f,
                usedNativeCpp = false
            )
        }

        val cornerUvs = FloatArray(triCount * 6)
        val stats = FloatArray(3)
        var usedNative = false

        if (nativeLoaded) {
            try {
                usedNative = nativeAutoUvUnwrapAndPack(
                    mesh.vertices,
                    mesh.normals,
                    mesh.indices,
                    safeRes,
                    safePad,
                    safePreRot,
                    cornerUvs,
                    stats
                )
            } catch (_: UnsatisfiedLinkError) {
                usedNative = false
            }
        }

        if (!usedNative) {
            kotlinAutoUvUnwrapAndPack(
                mesh = mesh,
                resolution = safeRes,
                paddingPx = safePad,
                preRotateDeg = safePreRot,
                outCornerUvs = cornerUvs,
                outStats = stats
            )
        }

        val rebuilt = rebuildMeshWithCornerUvs(mesh, cornerUvs)
        return UvPackResult(
            mesh = rebuilt,
            coveragePercent = stats[0].coerceIn(0f, 100f),
            chartCount = stats[1].roundToInt().coerceAtLeast(1),
            resolution = safeRes,
            paddingPx = safePad,
            preRotateDeg = safePreRot,
            elapsedMs = stats[2].coerceAtLeast(0.01f),
            usedNativeCpp = usedNative
        )
    }

    fun bakeHighToLow(
        lowMesh: MeshData,
        highMesh: MeshData,
        highBaseColorArgb: Int = 0xFFFFFFFF.toInt(),
        resolution: Int = 512,
        bakeNormal: Boolean = true,
        bakeAo: Boolean = true,
        bakeAlbedo: Boolean = true
    ): HighToLowBakeResult {
        val safeRes = resolution.coerceIn(64, 1024)
        val pixelCount = safeRes * safeRes
        val outNormal = if (bakeNormal) IntArray(pixelCount) { 0xFF8080FF.toInt() } else null
        val outAo = if (bakeAo) IntArray(pixelCount) { 0xFFFFFFFF.toInt() } else null
        val outAlbedo = if (bakeAlbedo) IntArray(pixelCount) { highBaseColorArgb } else null

        val preparedLow = if (hasValidUvs(lowMesh)) {
            lowMesh
        } else {
            autoUvUnwrapAndPack(lowMesh, resolution = safeRes, paddingPx = 4, preRotateDeg = 90).mesh
        }

        var usedNative = false
        var elapsedMs = -1f
        if (nativeLoaded) {
            try {
                elapsedMs = nativeBakeHighToLowMaps(
                    preparedLow.vertices,
                    preparedLow.normals,
                    preparedLow.uvs,
                    preparedLow.indices,
                    highMesh.vertices,
                    highMesh.normals,
                    highMesh.colors,
                    highMesh.indices,
                    highBaseColorArgb,
                    safeRes,
                    bakeNormal,
                    bakeAo,
                    bakeAlbedo,
                    outNormal,
                    outAo,
                    outAlbedo
                )
                usedNative = elapsedMs >= 0f
            } catch (_: UnsatisfiedLinkError) {
                usedNative = false
            }
        }

        if (!usedNative) {
            elapsedMs = kotlinBakeHighToLow(
                lowMesh = preparedLow,
                highMesh = highMesh,
                highBaseColorArgb = highBaseColorArgb,
                res = safeRes,
                bakeNormal = bakeNormal,
                bakeAo = bakeAo,
                bakeAlbedo = bakeAlbedo,
                outNormal = outNormal,
                outAo = outAo,
                outAlbedo = outAlbedo
            )
        }

        return HighToLowBakeResult(
            normalPixels = outNormal,
            aoPixels = outAo,
            albedoPixels = outAlbedo,
            resolution = safeRes,
            elapsedMs = elapsedMs.coerceAtLeast(0.01f),
            usedNativeCpp = usedNative
        )
    }

    fun hasValidUvs(mesh: MeshData): Boolean {
        if (mesh.uvs.size < mesh.vertexCount * 2 || mesh.vertexCount == 0) return false
        var minU = Float.POSITIVE_INFINITY
        var maxU = Float.NEGATIVE_INFINITY
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (i in 0 until mesh.vertexCount) {
            val u = mesh.uvs[i * 2]
            val v = mesh.uvs[i * 2 + 1]
            if (!u.isFinite() || !v.isFinite()) return false
            if (u < minU) minU = u
            if (u > maxU) maxU = u
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        return (maxU - minU) > 0.01f && (maxV - minV) > 0.01f
    }

    /**
     * Deduplicates vertices that share the exact same source index and packed UV, splitting ONLY UV seams
     * while preserving normals, vertex colors, and skinning joint weights.
     */
    private fun rebuildMeshWithCornerUvs(mesh: MeshData, cornerUvs: FloatArray): MeshData {
        val triCount = mesh.triangleCount
        val vCount = mesh.vertexCount
        val hasColors = mesh.colors.size >= vCount * 3
        val hasJoints = mesh.jointIndices.size >= vCount * 4 && mesh.jointWeights.size >= vCount * 4

        val newVerts = ArrayList<Float>(vCount * 3)
        val newNorms = ArrayList<Float>(vCount * 3)
        val newUvs = ArrayList<Float>(vCount * 2)
        val newColors = ArrayList<Float>(vCount * 3)
        val newJointIdx = ArrayList<Int>(vCount * 4)
        val newJointW = ArrayList<Float>(vCount * 4)
        val newIndices = IntArray(triCount * 3)

        val dedupMap = HashMap<Long, Int>(vCount * 2)

        for (t in 0 until triCount) {
            for (c in 0 until 3) {
                val srcIdx = mesh.indices[t * 3 + c].coerceIn(0, vCount - 1)
                val u = cornerUvs[t * 6 + c * 2].let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
                val v = cornerUvs[t * 6 + c * 2 + 1].let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
                val qu = (u * 4096f).roundToInt().toLong() and 0xFFFFL
                val qv = (v * 4096f).roundToInt().toLong() and 0xFFFFL
                val key = (srcIdx.toLong() shl 32) or (qu shl 16) or qv
                val existing = dedupMap[key]
                val dstIdx = if (existing != null) {
                    existing
                } else {
                    val created = newVerts.size / 3
                    newVerts.add(mesh.vertices[srcIdx * 3])
                    newVerts.add(mesh.vertices[srcIdx * 3 + 1])
                    newVerts.add(mesh.vertices[srcIdx * 3 + 2])
                    newNorms.add(mesh.normals[srcIdx * 3])
                    newNorms.add(mesh.normals[srcIdx * 3 + 1])
                    newNorms.add(mesh.normals[srcIdx * 3 + 2])
                    newUvs.add(u)
                    newUvs.add(v)
                    if (hasColors) {
                        newColors.add(mesh.colors[srcIdx * 3])
                        newColors.add(mesh.colors[srcIdx * 3 + 1])
                        newColors.add(mesh.colors[srcIdx * 3 + 2])
                    } else {
                        newColors.add(1f); newColors.add(1f); newColors.add(1f)
                    }
                    if (hasJoints) {
                        for (j in 0 until 4) {
                            newJointIdx.add(mesh.jointIndices[srcIdx * 4 + j])
                            newJointW.add(mesh.jointWeights[srcIdx * 4 + j])
                        }
                    } else {
                        newJointIdx.add(0); newJointIdx.add(0); newJointIdx.add(0); newJointIdx.add(0)
                        newJointW.add(1f); newJointW.add(0f); newJointW.add(0f); newJointW.add(0f)
                    }
                    dedupMap[key] = created
                    created
                }
                newIndices[t * 3 + c] = dstIdx
            }
        }

        return mesh.copy(
            vertices = newVerts.toFloatArray(),
            normals = newNorms.toFloatArray(),
            uvs = newUvs.toFloatArray(),
            indices = newIndices,
            jointIndices = newJointIdx.toIntArray(),
            jointWeights = newJointW.toFloatArray(),
            colors = newColors.toFloatArray(),
            version = System.nanoTime()
        )
    }

    // ---- Pure Kotlin Fallback Mirror (exact parity for Robolectric / JVM tests) ----

    private data class KChart(
        val tris: MutableList<Int> = mutableListOf(),
        var localU: FloatArray = FloatArray(0),
        var localV: FloatArray = FloatArray(0),
        var width: Float = 0f,
        var height: Float = 0f
    )

    private data class KSkyline(var x: Float, var y: Float, var w: Float)

    private fun dominantCluster(nx: Float, ny: Float, nz: Float): Int {
        val ax = abs(nx); val ay = abs(ny); val az = abs(nz)
        return when {
            ax >= ay && ax >= az -> if (nx >= 0f) 0 else 1
            ay >= ax && ay >= az -> if (ny >= 0f) 2 else 3
            else -> if (nz >= 0f) 4 else 5
        }
    }

    private fun orthoBasis(n: Vec3): Pair<Vec3, Vec3> {
        val up = if (abs(n.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val t = up.cross(n).normalized()
        val b = n.cross(t).normalized()
        return t to b
    }

    private fun kotlinAutoUvUnwrapAndPack(
        mesh: MeshData,
        resolution: Int,
        paddingPx: Int,
        preRotateDeg: Int,
        outCornerUvs: FloatArray,
        outStats: FloatArray
    ) {
        val startNs = System.nanoTime()
        val vCount = mesh.vertexCount
        val triCount = mesh.triangleCount
        val normPad = paddingPx.toFloat() / resolution.toFloat()

        // Spatial quantization for clean seam clustering
        val spatialId = LongArray(vCount)
        val quantMap = HashMap<Long, Long>(vCount)
        var nextId = 1L
        for (i in 0 until vCount) {
            val qx = (mesh.vertices[i * 3] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val qy = (mesh.vertices[i * 3 + 1] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val qz = (mesh.vertices[i * 3 + 2] * 2000f).roundToInt().toLong() and 0x1FFFFFL
            val key = (qx shl 42) or (qy shl 21) or qz
            val id = quantMap.getOrPut(key) { nextId++ }
            spatialId[i] = id
        }

        val faceNormals = Array(triCount) { Vec3(0f, 1f, 0f) }
        val faceCluster = IntArray(triCount)
        val edgeToTris = HashMap<Long, MutableList<Int>>(triCount * 2)

        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3].coerceIn(0, vCount - 1)
            val i1 = mesh.indices[t * 3 + 1].coerceIn(0, vCount - 1)
            val i2 = mesh.indices[t * 3 + 2].coerceIn(0, vCount - 1)
            val p0 = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
            val p1 = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
            val p2 = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
            val fn = (p1 - p0).cross(p2 - p0).normalized()
            faceNormals[t] = fn
            faceCluster[t] = dominantCluster(fn.x, fn.y, fn.z)

            val s = longArrayOf(spatialId[i0], spatialId[i1], spatialId[i2])
            for (e in 0 until 3) {
                val a = min(s[e], s[(e + 1) % 3])
                val b = max(s[e], s[(e + 1) % 3])
                if (a != b) {
                    val ek = (a shl 32) xor b
                    edgeToTris.getOrPut(ek) { mutableListOf() }.add(t)
                }
            }
        }

        val visited = BooleanArray(triCount)
        val charts = ArrayList<KChart>()
        val queue = ArrayList<Int>(128)
        for (t in 0 until triCount) {
            if (visited[t]) continue
            val cluster = faceCluster[t]
            val chart = KChart()
            queue.clear()
            queue.add(t)
            visited[t] = true
            var head = 0
            while (head < queue.size) {
                val cur = queue[head++]
                chart.tris.add(cur)
                val i0 = mesh.indices[cur * 3].coerceIn(0, vCount - 1)
                val i1 = mesh.indices[cur * 3 + 1].coerceIn(0, vCount - 1)
                val i2 = mesh.indices[cur * 3 + 2].coerceIn(0, vCount - 1)
                val s = longArrayOf(spatialId[i0], spatialId[i1], spatialId[i2])
                for (e in 0 until 3) {
                    val a = min(s[e], s[(e + 1) % 3])
                    val b = max(s[e], s[(e + 1) % 3])
                    if (a == b) continue
                    val nbs = edgeToTris[(a shl 32) xor b] ?: continue
                    for (nb in nbs) {
                        if (!visited[nb] && faceCluster[nb] == cluster) {
                            visited[nb] = true
                            queue.add(nb)
                        }
                    }
                }
            }
            charts.add(chart)
        }

        val testAngles = when (preRotateDeg) {
            45 -> floatArrayOf(0f, 0.7853982f, 1.5707964f, 2.3561945f)
            90 -> floatArrayOf(0f, 1.5707964f)
            else -> floatArrayOf(0f)
        }

        for (chart in charts) {
            var nx = 0f; var ny = 0f; var nz = 0f
            for (ti in chart.tris) {
                val fn = faceNormals[ti]
                nx += fn.x; ny += fn.y; nz += fn.z
            }
            val avgN = Vec3(nx, ny, nz).normalized()
            val (axisU, axisV) = orthoBasis(avgN)
            val nCorners = chart.tris.size * 3
            val rawU = FloatArray(nCorners)
            val rawV = FloatArray(nCorners)
            for (k in chart.tris.indices) {
                val ti = chart.tris[k]
                for (c in 0 until 3) {
                    val vi = mesh.indices[ti * 3 + c].coerceIn(0, vCount - 1)
                    val p = Vec3(mesh.vertices[vi * 3], mesh.vertices[vi * 3 + 1], mesh.vertices[vi * 3 + 2])
                    rawU[k * 3 + c] = p.dot(axisU)
                    rawV[k * 3 + c] = p.dot(axisV)
                }
            }

            var bestArea = Float.POSITIVE_INFINITY
            var bestW = 1e-4f
            var bestH = 1e-4f
            var bestMinU = 0f
            var bestMinV = 0f
            var bestCos = 1f
            var bestSin = 0f

            for (ang in testAngles) {
                val ca = cos(ang)
                val sa = sin(ang)
                var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
                var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
                for (i in 0 until nCorners) {
                    val ru = rawU[i] * ca - rawV[i] * sa
                    val rv = rawU[i] * sa + rawV[i] * ca
                    if (ru < minU) minU = ru; if (ru > maxU) maxU = ru
                    if (rv < minV) minV = rv; if (rv > maxV) maxV = rv
                }
                val w = max(1e-4f, maxU - minU)
                val h = max(1e-4f, maxV - minV)
                val area = w * h
                if (area < bestArea - 1e-6f || (abs(area - bestArea) <= 1e-6f && h < bestH)) {
                    bestArea = area; bestW = w; bestH = h
                    bestMinU = minU; bestMinV = minV; bestCos = ca; bestSin = sa
                }
            }

            chart.width = bestW
            chart.height = bestH
            chart.localU = FloatArray(nCorners) { i -> rawU[i] * bestCos - rawV[i] * bestSin - bestMinU }
            chart.localV = FloatArray(nCorners) { i -> rawU[i] * bestSin + rawV[i] * bestCos - bestMinV }
        }

        val order = charts.indices.sortedWith(compareByDescending<Int> { charts[it].height }.thenByDescending { charts[it].width })
        var totalArea = 0.0
        var maxSide = 1e-4f
        for (c in charts) {
            totalArea += c.width.toDouble() * c.height.toDouble()
            maxSide = max(maxSide, max(c.width, c.height))
        }

        val usable = max(0.1f, 1f - 2f * normPad)
        var hiScale = min(
            usable / maxSide,
            sqrt((usable * usable).toDouble() / max(1e-8, totalArea)).toFloat() * 1.15f
        )
        var loScale = hiScale * 0.05f
        var bestX = FloatArray(charts.size) { normPad }
        var bestY = FloatArray(charts.size) { normPad }

        var tries = 0
        while (!tryPackSkylineKotlin(charts, order, loScale, normPad, bestX, bestY) && tries < 12) {
            loScale *= 0.5f
            tries++
        }
        var bestScale = loScale
        val tmpX = FloatArray(charts.size)
        val tmpY = FloatArray(charts.size)
        for (iter in 0 until 14) {
            val mid = 0.5f * (loScale + hiScale)
            if (tryPackSkylineKotlin(charts, order, mid, normPad, tmpX, tmpY)) {
                bestScale = mid
                bestX = tmpX.copyOf()
                bestY = tmpY.copyOf()
                loScale = mid
            } else {
                hiScale = mid
            }
        }

        var uvAreaSum = 0.0
        for (ci in charts.indices) {
            val chart = charts[ci]
            val ox = bestX[ci]
            val oy = bestY[ci]
            for (k in chart.tris.indices) {
                val ti = chart.tris[k]
                val u0 = (ox + chart.localU[k * 3] * bestScale).coerceIn(0f, 1f)
                val v0 = (oy + chart.localV[k * 3] * bestScale).coerceIn(0f, 1f)
                val u1 = (ox + chart.localU[k * 3 + 1] * bestScale).coerceIn(0f, 1f)
                val v1 = (oy + chart.localV[k * 3 + 1] * bestScale).coerceIn(0f, 1f)
                val u2 = (ox + chart.localU[k * 3 + 2] * bestScale).coerceIn(0f, 1f)
                val v2 = (oy + chart.localV[k * 3 + 2] * bestScale).coerceIn(0f, 1f)
                outCornerUvs[ti * 6] = u0; outCornerUvs[ti * 6 + 1] = v0
                outCornerUvs[ti * 6 + 2] = u1; outCornerUvs[ti * 6 + 3] = v1
                outCornerUvs[ti * 6 + 4] = u2; outCornerUvs[ti * 6 + 5] = v2
                uvAreaSum += 0.5 * abs((u1 - u0).toDouble() * (v2 - v0).toDouble() - (u2 - u0).toDouble() * (v1 - v0).toDouble())
            }
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        outStats[0] = (uvAreaSum * 100.0).toFloat().coerceIn(0f, 100f)
        outStats[1] = charts.size.toFloat()
        outStats[2] = elapsedMs
    }

    private fun tryPackSkylineKotlin(
        charts: List<KChart>,
        order: List<Int>,
        scale: Float,
        pad: Float,
        outX: FloatArray,
        outY: FloatArray
    ): Boolean {
        val usable = 1f - 2f * pad
        if (usable <= 1e-4f) return false
        val skyline = ArrayList<KSkyline>(32)
        skyline.add(KSkyline(0f, 0f, usable))

        for (cid in order) {
            val c = charts[cid]
            val rw = c.width * scale + pad
            val rh = c.height * scale + pad
            if (rw > usable + 1e-5f || rh > usable + 1e-5f) return false

            var bestIdx = -1
            var bestY = Float.POSITIVE_INFINITY
            var bestX = Float.POSITIVE_INFINITY

            for (i in skyline.indices) {
                val x = skyline[i].x
                if (x + rw > usable + 1e-5f) continue
                var wLeft = rw
                var maxY = skyline[i].y
                var j = i
                var fits = true
                while (wLeft > 1e-6f) {
                    if (j >= skyline.size) { fits = false; break }
                    if (skyline[j].y > maxY) maxY = skyline[j].y
                    if (maxY + rh > usable + 1e-5f) { fits = false; break }
                    wLeft -= skyline[j].w
                    j++
                }
                if (fits && (maxY < bestY - 1e-6f || (abs(maxY - bestY) <= 1e-6f && x < bestX))) {
                    bestY = maxY; bestX = x; bestIdx = i
                }
            }
            if (bestIdx < 0) return false

            outX[cid] = pad + bestX
            outY[cid] = pad + bestY
            skyline.add(bestIdx, KSkyline(bestX, bestY + rh, rw))

            var i = bestIdx + 1
            while (i < skyline.size) {
                val prevRight = skyline[i - 1].x + skyline[i - 1].w
                if (skyline[i].x < prevRight - 1e-6f) {
                    val shrink = prevRight - skyline[i].x
                    skyline[i].x += shrink
                    skyline[i].w -= shrink
                    if (skyline[i].w <= 1e-6f) {
                        skyline.removeAt(i)
                        continue
                    }
                }
                i++
            }
            var m = 0
            while (m + 1 < skyline.size) {
                if (abs(skyline[m].y - skyline[m + 1].y) <= 1e-6f) {
                    skyline[m].w += skyline[m + 1].w
                    skyline.removeAt(m + 1)
                } else {
                    m++
                }
            }
        }
        return true
    }

    private fun packArgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun kotlinBakeHighToLow(
        lowMesh: MeshData,
        highMesh: MeshData,
        highBaseColorArgb: Int,
        res: Int,
        bakeNormal: Boolean,
        bakeAo: Boolean,
        bakeAlbedo: Boolean,
        outNormal: IntArray?,
        outAo: IntArray?,
        outAlbedo: IntArray?
    ): Float {
        val startNs = System.nanoTime()
        val lowVCount = lowMesh.vertexCount
        val lowTriCount = lowMesh.triangleCount
        val highVCount = highMesh.vertexCount
        val highTriCount = highMesh.triangleCount
        if (lowVCount < 3 || lowTriCount < 1 || highVCount < 3 || highTriCount < 1) return 0f

        val baseR = ((highBaseColorArgb ushr 16) and 0xFF) / 255f
        val baseG = ((highBaseColorArgb ushr 8) and 0xFF) / 255f
        val baseB = (highBaseColorArgb and 0xFF) / 255f
        val hasHighColors = highMesh.colors.size >= highVCount * 3

        val lowBounds = lowMesh.computeLocalBounds()
        val lowDiag = max(0.1f, (lowBounds.max - lowBounds.min).length())
        val cageDist = lowDiag * 0.14f

        // Build lightweight spatial grid over high triangles
        val highBounds = highMesh.computeLocalBounds()
        val gMin = highBounds.min - Vec3(0.01f, 0.01f, 0.01f)
        val gMax = highBounds.max + Vec3(0.01f, 0.01f, 0.01f)
        val ext = gMax - gMin
        val gridRes = 12
        val invX = if (ext.x > 1e-5f) gridRes / ext.x else 1f
        val invY = if (ext.y > 1e-5f) gridRes / ext.y else 1f
        val invZ = if (ext.z > 1e-5f) gridRes / ext.z else 1f
        val cells = Array(gridRes * gridRes * gridRes) { ArrayList<Int>(4) }

        val stride = if (highTriCount > MAX_HIGH_POLY_BAKE_TRIS) (highTriCount + MAX_HIGH_POLY_BAKE_TRIS - 1) / MAX_HIGH_POLY_BAKE_TRIS else 1
        for (t in 0 until highTriCount step stride) {
            val i0 = highMesh.indices[t * 3].coerceIn(0, highVCount - 1)
            val i1 = highMesh.indices[t * 3 + 1].coerceIn(0, highVCount - 1)
            val i2 = highMesh.indices[t * 3 + 2].coerceIn(0, highVCount - 1)
            val x0 = ((min(highMesh.vertices[i0 * 3], min(highMesh.vertices[i1 * 3], highMesh.vertices[i2 * 3])) - gMin.x) * invX).toInt().coerceIn(0, gridRes - 1)
            val y0 = ((min(highMesh.vertices[i0 * 3 + 1], min(highMesh.vertices[i1 * 3 + 1], highMesh.vertices[i2 * 3 + 1])) - gMin.y) * invY).toInt().coerceIn(0, gridRes - 1)
            val z0 = ((min(highMesh.vertices[i0 * 3 + 2], min(highMesh.vertices[i1 * 3 + 2], highMesh.vertices[i2 * 3 + 2])) - gMin.z) * invZ).toInt().coerceIn(0, gridRes - 1)
            val x1 = ((max(highMesh.vertices[i0 * 3], max(highMesh.vertices[i1 * 3], highMesh.vertices[i2 * 3])) - gMin.x) * invX).toInt().coerceIn(0, gridRes - 1)
            val y1 = ((max(highMesh.vertices[i0 * 3 + 1], max(highMesh.vertices[i1 * 3 + 1], highMesh.vertices[i2 * 3 + 1])) - gMin.y) * invY).toInt().coerceIn(0, gridRes - 1)
            val z1 = ((max(highMesh.vertices[i0 * 3 + 2], max(highMesh.vertices[i1 * 3 + 2], highMesh.vertices[i2 * 3 + 2])) - gMin.z) * invZ).toInt().coerceIn(0, gridRes - 1)
            for (z in z0..z1) for (y in y0..y1) for (x in x0..x1) {
                cells[(z * gridRes + y) * gridRes + x].add(t)
            }
        }

        val written = BooleanArray(res * res)
        val aoDirs = arrayOf(
            Vec3(0.55f, 0f, 0.835f), Vec3(-0.55f, 0f, 0.835f),
            Vec3(0f, 0.55f, 0.835f), Vec3(0f, -0.55f, 0.835f),
            Vec3(0.62f, 0.62f, 0.48f), Vec3(-0.62f, -0.62f, 0.48f)
        )
        val aoRadius = lowDiag * 0.22f

        fun raycastHigh(orig: Vec3, dir: Vec3, maxDist: Float, targetT: Float, anyHit: Boolean): Triple<Int, Float, Float>? {
            val end = orig + dir * maxDist
            val x0 = ((min(orig.x, end.x) - gMin.x) * invX).toInt().coerceIn(0, gridRes - 1)
            val y0 = ((min(orig.y, end.y) - gMin.y) * invY).toInt().coerceIn(0, gridRes - 1)
            val z0 = ((min(orig.z, end.z) - gMin.z) * invZ).toInt().coerceIn(0, gridRes - 1)
            val x1 = ((max(orig.x, end.x) - gMin.x) * invX).toInt().coerceIn(0, gridRes - 1)
            val y1 = ((max(orig.y, end.y) - gMin.y) * invY).toInt().coerceIn(0, gridRes - 1)
            val z1 = ((max(orig.z, end.z) - gMin.z) * invZ).toInt().coerceIn(0, gridRes - 1)
            var bestScore = Float.POSITIVE_INFINITY
            var bestTri = -1
            var bestU = 0f
            var bestV = 0f
            for (z in z0..z1) for (y in y0..y1) for (x in x0..x1) {
                val list = cells[(z * gridRes + y) * gridRes + x]
                for (k in list.indices) {
                    val ti = list[k]
                    val i0 = highMesh.indices[ti * 3].coerceIn(0, highVCount - 1)
                    val i1 = highMesh.indices[ti * 3 + 1].coerceIn(0, highVCount - 1)
                    val i2 = highMesh.indices[ti * 3 + 2].coerceIn(0, highVCount - 1)
                    val p0 = Vec3(highMesh.vertices[i0 * 3], highMesh.vertices[i0 * 3 + 1], highMesh.vertices[i0 * 3 + 2])
                    val p1 = Vec3(highMesh.vertices[i1 * 3], highMesh.vertices[i1 * 3 + 1], highMesh.vertices[i1 * 3 + 2])
                    val p2 = Vec3(highMesh.vertices[i2 * 3], highMesh.vertices[i2 * 3 + 1], highMesh.vertices[i2 * 3 + 2])
                    val e1 = p1 - p0
                    val e2 = p2 - p0
                    val pvec = dir.cross(e2)
                    val det = e1.dot(pvec)
                    if (abs(det) < 1e-7f) continue
                    val invDet = 1f / det
                    val tvec = orig - p0
                    val u = tvec.dot(pvec) * invDet
                    if (u < -1e-4f || u > 1.0001f) continue
                    val qvec = tvec.cross(e1)
                    val v = dir.dot(qvec) * invDet
                    if (v < -1e-4f || u + v > 1.0001f) continue
                    val t = e2.dot(qvec) * invDet
                    if (t < 0f || t > maxDist) continue
                    if (anyHit) return Triple(ti, u.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
                    val score = abs(t - targetT)
                    if (score < bestScore) {
                        bestScore = score
                        bestTri = ti
                        bestU = u.coerceIn(0f, 1f)
                        bestV = v.coerceIn(0f, 1f - bestU)
                    }
                }
            }
            return if (bestTri >= 0) Triple(bestTri, bestU, bestV) else null
        }

        for (t in 0 until lowTriCount) {
            val i0 = lowMesh.indices[t * 3].coerceIn(0, lowVCount - 1)
            val i1 = lowMesh.indices[t * 3 + 1].coerceIn(0, lowVCount - 1)
            val i2 = lowMesh.indices[t * 3 + 2].coerceIn(0, lowVCount - 1)
            val u0 = lowMesh.uvs[i0 * 2] * res; val v0 = lowMesh.uvs[i0 * 2 + 1] * res
            val u1 = lowMesh.uvs[i1 * 2] * res; val v1 = lowMesh.uvs[i1 * 2 + 1] * res
            val u2 = lowMesh.uvs[i2 * 2] * res; val v2 = lowMesh.uvs[i2 * 2 + 1] * res
            val denom = (v1 - v2) * (u0 - u2) + (u2 - u1) * (v0 - v2)
            if (abs(denom) < 1e-5f) continue
            val invDenom = 1f / denom

            val p0 = Vec3(lowMesh.vertices[i0 * 3], lowMesh.vertices[i0 * 3 + 1], lowMesh.vertices[i0 * 3 + 2])
            val p1 = Vec3(lowMesh.vertices[i1 * 3], lowMesh.vertices[i1 * 3 + 1], lowMesh.vertices[i1 * 3 + 2])
            val p2 = Vec3(lowMesh.vertices[i2 * 3], lowMesh.vertices[i2 * 3 + 1], lowMesh.vertices[i2 * 3 + 2])
            val n0 = Vec3(lowMesh.normals[i0 * 3], lowMesh.normals[i0 * 3 + 1], lowMesh.normals[i0 * 3 + 2]).normalized()
            val n1 = Vec3(lowMesh.normals[i1 * 3], lowMesh.normals[i1 * 3 + 1], lowMesh.normals[i1 * 3 + 2]).normalized()
            val n2 = Vec3(lowMesh.normals[i2 * 3], lowMesh.normals[i2 * 3 + 1], lowMesh.normals[i2 * 3 + 2]).normalized()

            val minX = floor(min(u0, min(u1, u2))).toInt().coerceIn(0, res - 1)
            val maxX = ceil(max(u0, max(u1, u2))).toInt().coerceIn(0, res - 1)
            val minY = floor(min(v0, min(v1, v2))).toInt().coerceIn(0, res - 1)
            val maxY = ceil(max(v0, max(v1, v2))).toInt().coerceIn(0, res - 1)

            for (py in minY..maxY) {
                val cy = py + 0.5f
                for (px in minX..maxX) {
                    val cx = px + 0.5f
                    val w0 = ((v1 - v2) * (cx - u2) + (u2 - u1) * (cy - v2)) * invDenom
                    val w1 = ((v2 - v0) * (cx - u2) + (u0 - u2) * (cy - v2)) * invDenom
                    val w2 = 1f - w0 - w1
                    if (w0 < -0.01f || w1 < -0.01f || w2 < -0.01f) continue

                    val pos = p0 * w0 + p1 * w1 + p2 * w2
                    val nLow = (n0 * w0 + n1 * w1 + n2 * w2).normalized()
                    val (T, B) = orthoBasis(nLow)

                    val rayOrig = pos + nLow * cageDist
                    val rayDir = nLow * -1f
                    val hit = raycastHigh(rayOrig, rayDir, cageDist * 2f, cageDist, anyHit = false)
                    val idx = py * res + px
                    written[idx] = true

                    var sampleN = nLow
                    var samplePos = pos
                    var sr = baseR; var sg = baseG; var sb = baseB
                    if (hit != null) {
                        val (ht, hu, hv) = hit
                        val hw0 = 1f - hu - hv
                        val hi0 = highMesh.indices[ht * 3].coerceIn(0, highVCount - 1)
                        val hi1 = highMesh.indices[ht * 3 + 1].coerceIn(0, highVCount - 1)
                        val hi2 = highMesh.indices[ht * 3 + 2].coerceIn(0, highVCount - 1)
                        val hp0 = Vec3(highMesh.vertices[hi0 * 3], highMesh.vertices[hi0 * 3 + 1], highMesh.vertices[hi0 * 3 + 2])
                        val hp1 = Vec3(highMesh.vertices[hi1 * 3], highMesh.vertices[hi1 * 3 + 1], highMesh.vertices[hi1 * 3 + 2])
                        val hp2 = Vec3(highMesh.vertices[hi2 * 3], highMesh.vertices[hi2 * 3 + 1], highMesh.vertices[hi2 * 3 + 2])
                        samplePos = hp0 * hw0 + hp1 * hu + hp2 * hv
                        val hn0 = Vec3(highMesh.normals[hi0 * 3], highMesh.normals[hi0 * 3 + 1], highMesh.normals[hi0 * 3 + 2])
                        val hn1 = Vec3(highMesh.normals[hi1 * 3], highMesh.normals[hi1 * 3 + 1], highMesh.normals[hi1 * 3 + 2])
                        val hn2 = Vec3(highMesh.normals[hi2 * 3], highMesh.normals[hi2 * 3 + 1], highMesh.normals[hi2 * 3 + 2])
                        sampleN = (hn0 * hw0 + hn1 * hu + hn2 * hv).normalized()
                        if (hasHighColors) {
                            sr = (highMesh.colors[hi0 * 3] * hw0 + highMesh.colors[hi1 * 3] * hu + highMesh.colors[hi2 * 3] * hv) * baseR
                            sg = (highMesh.colors[hi0 * 3 + 1] * hw0 + highMesh.colors[hi1 * 3 + 1] * hu + highMesh.colors[hi2 * 3 + 1] * hv) * baseG
                            sb = (highMesh.colors[hi0 * 3 + 2] * hw0 + highMesh.colors[hi1 * 3 + 2] * hu + highMesh.colors[hi2 * 3 + 2] * hv) * baseB
                        }
                    }

                    if (bakeNormal && outNormal != null) {
                        val nx = sampleN.dot(T).coerceIn(-1f, 1f)
                        val ny = sampleN.dot(B).coerceIn(-1f, 1f)
                        val nz = sampleN.dot(nLow).coerceIn(0.05f, 1f)
                        outNormal[idx] = packArgb(
                            ((nx * 0.5f + 0.5f) * 255f).roundToInt(),
                            ((ny * 0.5f + 0.5f) * 255f).roundToInt(),
                            ((nz * 0.5f + 0.5f) * 255f).roundToInt()
                        )
                    }

                    if (bakeAo && outAo != null) {
                        val (aoT, aoB) = orthoBasis(sampleN)
                        val aoOrig = samplePos + sampleN * (lowDiag * 0.0025f)
                        var occ = 0
                        for (hd in aoDirs) {
                            val wDir = (aoT * hd.x + aoB * hd.y + sampleN * hd.z).normalized()
                            if (raycastHigh(aoOrig, wDir, aoRadius, 0f, anyHit = true) != null) occ++
                        }
                        val nAlign = sampleN.dot(nLow).coerceIn(0f, 1f)
                        val aoVal = ((1f - (occ.toFloat() / aoDirs.size) * 0.72f) * (0.82f + 0.18f * nAlign)).coerceIn(0.12f, 1f)
                        val g = (aoVal * 255f).roundToInt()
                        outAo[idx] = packArgb(g, g, g)
                    }

                    if (bakeAlbedo && outAlbedo != null) {
                        outAlbedo[idx] = packArgb(
                            (sr.coerceIn(0f, 1f) * 255f).roundToInt(),
                            (sg.coerceIn(0f, 1f) * 255f).roundToInt(),
                            (sb.coerceIn(0f, 1f) * 255f).roundToInt()
                        )
                    }
                }
            }
        }

        return (System.nanoTime() - startNs) / 1_000_000f
    }
}
