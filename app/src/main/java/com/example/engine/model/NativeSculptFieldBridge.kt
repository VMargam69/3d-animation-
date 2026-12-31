package com.example.engine.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * JNI bridge + 100%-parity pure-Kotlin JVM fallback for SculptField™ Pro:
 * Hybrid Surface Nets + Selective QEF Dual Contouring + 2-Tier Adaptive ROI SDF extraction.
 */
object NativeSculptFieldBridge {

    const val MIN_RESOLUTION = 16
    const val MAX_RESOLUTION = 144
    const val MAX_OUTPUT_VERTICES = 120_000
    const val MAX_OUTPUT_TRIANGLES = 240_000

    const val KIND_SPHERE = 0
    const val KIND_ELLIPSOID = 1
    const val KIND_CAPSULE = 2
    const val KIND_ROUND_CONE = 3
    const val KIND_ROUND_BOX = 4
    const val KIND_TORUS = 5
    const val KIND_CONE = 6

    const val COMBINE_SMOOTH_UNION = 0
    const val COMBINE_SMOOTH_SUBTRACT = 1
    const val COMBINE_SMOOTH_INTERSECT = 2
    const val COMBINE_HARD_UNION = 3

    private const val OP_STRIDE = 12

    val hasNativeAccel: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    data class SdfPrimitiveOp(
        val kind: Int,
        val combine: Int = COMBINE_SMOOTH_UNION,
        val mirrorX: Boolean = false,
        val k: Float = -1f,
        val px: Float = 0f,
        val py: Float = 0f,
        val pz: Float = 0f,
        val a: Float = 0.5f,
        val b: Float = 0.5f,
        val c: Float = 0.5f,
        val d: Float = 0.1f,
        val e: Float = 0.1f
    )

    data class SdfRoi(
        val minX: Float,
        val minY: Float,
        val minZ: Float,
        val maxX: Float,
        val maxY: Float,
        val maxZ: Float
    ) {
        val isValid: Boolean
            get() = minX.isFinite() && minY.isFinite() && minZ.isFinite() &&
                maxX.isFinite() && maxY.isFinite() && maxZ.isFinite() &&
                maxX > minX && maxY > minY && maxZ > minZ
    }

    data class SdfExtractResult(
        val vertices: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray
    ) {
        val vertexCount: Int get() = vertices.size / 3
        val triangleCount: Int get() = indices.size / 3
    }

    @JvmStatic
    private external fun nativeExtractSdfMesh(
        opsPacked: FloatArray,
        opCount: Int,
        resolution: Int,
        defaultSmoothK: Float,
        noiseAmp: Float,
        noiseFreq: Float,
        hasRoi: Boolean,
        roiMinX: Float, roiMinY: Float, roiMinZ: Float,
        roiMaxX: Float, roiMaxY: Float, roiMaxZ: Float
    ): FloatArray?

    /**
     * Parses semicolon-separated rows:
     * `kind,op,k,mirrorX,px,py,pz,a[,b,c,d,e]`
     */
    fun parseOpsCsv(opsCsv: String, defaultK: Float = 0.05f): List<SdfPrimitiveOp> {
        if (opsCsv.isBlank()) return emptyList()
        val out = ArrayList<SdfPrimitiveOp>()
        for (rawRow in opsCsv.split(';')) {
            val row = rawRow.trim()
            if (row.isEmpty()) continue
            val cols = row.split(',').map { it.trim() }
            if (cols.size < 8) continue
            val kind = when (cols[0].lowercase()) {
                "sphere", "sph", "0" -> KIND_SPHERE
                "ellipsoid", "ellipse", "ell", "1" -> KIND_ELLIPSOID
                "capsule", "cap", "2" -> KIND_CAPSULE
                "round_cone", "roundcone", "rcone", "limb", "3" -> KIND_ROUND_CONE
                "round_box", "roundbox", "rbox", "box", "4" -> KIND_ROUND_BOX
                "torus", "ring", "5" -> KIND_TORUS
                "cone", "taper_cone", "6" -> KIND_CONE
                else -> continue
            }
            val combine = when (cols[1].lowercase()) {
                "union", "smin", "add", "0" -> COMBINE_SMOOTH_UNION
                "sub", "subtract", "cut", "smax_sub", "1" -> COMBINE_SMOOTH_SUBTRACT
                "inter", "intersect", "intersection", "2" -> COMBINE_SMOOTH_INTERSECT
                "hard", "hard_union", "min", "3" -> COMBINE_HARD_UNION
                else -> COMBINE_SMOOTH_UNION
            }
            val kVal = cols[2].toFloatOrNull()?.takeIf { it.isFinite() } ?: defaultK
            val mirrorX = when (cols[3].lowercase()) {
                "1", "true", "yes", "x" -> true
                else -> false
            }
            fun f(idx: Int, fallback: Float): Float =
                cols.getOrNull(idx)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback

            out.add(
                SdfPrimitiveOp(
                    kind = kind,
                    combine = combine,
                    mirrorX = mirrorX,
                    k = if (kVal >= 0f) kVal else defaultK,
                    px = f(4, 0f),
                    py = f(5, 0f),
                    pz = f(6, 0f),
                    a = f(7, 0.25f),
                    b = f(8, 0.25f),
                    c = f(9, 0.25f),
                    d = f(10, 0.08f),
                    e = f(11, 0.06f)
                )
            )
            if (out.size >= 128) break
        }
        return out
    }

    /**
     * Parses `minX,minY,minZ,maxX,maxY,maxZ` into an optional [SdfRoi].
     */
    fun parseRoiCsv(roiCsv: String): SdfRoi? {
        if (roiCsv.isBlank()) return null
        val cols = roiCsv.split(',').map { it.trim().toFloatOrNull() }
        if (cols.size < 6 || cols.any { it == null || !it.isFinite() }) return null
        val roi = SdfRoi(
            minX = cols[0]!!,
            minY = cols[1]!!,
            minZ = cols[2]!!,
            maxX = cols[3]!!,
            maxY = cols[4]!!,
            maxZ = cols[5]!!
        )
        return if (roi.isValid) roi else null
    }

    fun extractSdfMesh(
        ops: List<SdfPrimitiveOp>,
        resolution: Int = 48,
        defaultSmoothK: Float = 0.05f,
        noiseAmp: Float = 0f,
        noiseFreq: Float = 4f,
        roi: SdfRoi? = null
    ): SdfExtractResult {
        if (ops.isEmpty()) {
            return SdfExtractResult(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
        }
        val safeRes = resolution.coerceIn(MIN_RESOLUTION, MAX_RESOLUTION)
        val safeK = if (defaultSmoothK.isFinite()) max(0f, defaultSmoothK) else 0.05f
        val safeNoiseAmp = if (noiseAmp.isFinite()) noiseAmp.coerceIn(-0.5f, 0.5f) else 0f
        val safeNoiseFreq = if (noiseFreq.isFinite()) noiseFreq.coerceIn(0.1f, 64f) else 4f
        val validRoi = roi?.takeIf { it.isValid }

        if (hasNativeAccel) {
            val packedOps = FloatArray(ops.size * OP_STRIDE)
            for (i in ops.indices) {
                val o = ops[i]
                val base = i * OP_STRIDE
                packedOps[base + 0] = o.kind.toFloat()
                packedOps[base + 1] = o.combine.toFloat()
                packedOps[base + 2] = if (o.mirrorX) 1f else 0f
                packedOps[base + 3] = o.k
                packedOps[base + 4] = o.px
                packedOps[base + 5] = o.py
                packedOps[base + 6] = o.pz
                packedOps[base + 7] = o.a
                packedOps[base + 8] = o.b
                packedOps[base + 9] = o.c
                packedOps[base + 10] = o.d
                packedOps[base + 11] = o.e
            }
            val resArr = nativeExtractSdfMesh(
                packedOps,
                ops.size,
                safeRes,
                safeK,
                safeNoiseAmp,
                safeNoiseFreq,
                validRoi != null,
                validRoi?.minX ?: 0f,
                validRoi?.minY ?: 0f,
                validRoi?.minZ ?: 0f,
                validRoi?.maxX ?: 0f,
                validRoi?.maxY ?: 0f,
                validRoi?.maxZ ?: 0f
            )
            if (resArr != null && resArr.size >= 2) {
                val vc = resArr[0].toInt()
                val ic = resArr[1].toInt()
                val expected = 2 + vc * 8 + ic
                if (vc >= 0 && ic >= 0 && resArr.size >= expected) {
                    var offset = 2
                    val verts = resArr.copyOfRange(offset, offset + vc * 3)
                    offset += vc * 3
                    val norms = resArr.copyOfRange(offset, offset + vc * 3)
                    offset += vc * 3
                    val uvs = resArr.copyOfRange(offset, offset + vc * 2)
                    offset += vc * 2
                    val indices = IntArray(ic) { idx -> resArr[offset + idx].toInt() }
                    return SdfExtractResult(verts, norms, uvs, indices)
                }
            }
        }
        return extractSdfMeshKotlin(ops, safeRes, safeK, safeNoiseAmp, safeNoiseFreq, validRoi)
    }

    // ---------- 1:1 Pure-Kotlin JVM Fallback ----------

    private fun hash3(x: Int, y: Int, z: Int): Float {
        var n = (x.toUInt() * 374761393u) + (y.toUInt() * 668265263u) + (z.toUInt() * 2147483647u)
        n = (n xor (n shr 13)) * 1274126177u
        n = n xor (n shr 16)
        return (n and 0x00FFFFFFu).toFloat() * (1f / 16777215f)
    }

    private fun fade(t: Float): Float = t * t * (3f - 2f * t)

    private fun valueNoise3D(x: Float, y: Float, z: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val iz = floor(z).toInt()
        val fx = fade(x - ix)
        val fy = fade(y - iy)
        val fz = fade(z - iz)

        val c000 = hash3(ix, iy, iz)
        val c100 = hash3(ix + 1, iy, iz)
        val c010 = hash3(ix, iy + 1, iz)
        val c110 = hash3(ix + 1, iy + 1, iz)
        val c001 = hash3(ix, iy, iz + 1)
        val c101 = hash3(ix + 1, iy, iz + 1)
        val c011 = hash3(ix, iy + 1, iz + 1)
        val c111 = hash3(ix + 1, iy + 1, iz + 1)

        val x00 = c000 + (c100 - c000) * fx
        val x10 = c010 + (c110 - c010) * fx
        val x01 = c001 + (c101 - c001) * fx
        val x11 = c011 + (c111 - c011) * fx

        val y0 = x00 + (x10 - x00) * fy
        val y1 = x01 + (x11 - x01) * fy
        return (y0 + (y1 - y0) * fz) * 2f - 1f
    }

    private fun fbm3D(x: Float, y: Float, z: Float, freq: Float): Float {
        var amp = 0.5f
        var f = freq
        var sum = 0f
        var norm = 0f
        repeat(3) {
            sum += valueNoise3D(x * f, y * f, z * f) * amp
            norm += amp
            f *= 2.03f
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun sminPoly(d1: Float, d2: Float, k: Float): Float {
        if (k <= 1e-6f) return min(d1, d2)
        val h = max(k - abs(d1 - d2), 0f) / k
        return min(d1, d2) - h * h * k * 0.25f
    }

    private fun evalPrimitive(op: SdfPrimitiveOp, rxRaw: Float, ry: Float, rz: Float): Float {
        val px = if (op.mirrorX) abs(rxRaw) else rxRaw
        val py = ry
        val pz = rz
        return when (op.kind) {
            KIND_SPHERE -> {
                val r = max(op.a, 1e-4f)
                val dx = px - op.px; val dy = py - op.py; val dz = pz - op.pz
                sqrt(dx * dx + dy * dy + dz * dz) - r
            }
            KIND_ELLIPSOID -> {
                val qx = px - op.px; val qy = py - op.py; val qz = pz - op.pz
                val erx = max(op.a, 1e-4f); val ery = max(op.b, 1e-4f); val erz = max(op.c, 1e-4f)
                val k0 = sqrt((qx / erx) * (qx / erx) + (qy / ery) * (qy / ery) + (qz / erz) * (qz / erz))
                val k1 = sqrt(
                    (qx / (erx * erx)) * (qx / (erx * erx)) +
                        (qy / (ery * ery)) * (qy / (ery * ery)) +
                        (qz / (erz * erz)) * (qz / (erz * erz))
                )
                if (k1 < 1e-8f) -min(erx, min(ery, erz)) else k0 * (k0 - 1f) / k1
            }
            KIND_CAPSULE -> {
                val r = max(op.d, 1e-4f)
                val pax = px - op.px; val pay = py - op.py; val paz = pz - op.pz
                val bax = op.a - op.px; val bay = op.b - op.py; val baz = op.c - op.pz
                val denom = bax * bax + bay * bay + baz * baz
                if (denom < 1e-8f) {
                    sqrt(pax * pax + pay * pay + paz * paz) - r
                } else {
                    val h = ((pax * bax + pay * bay + paz * baz) / denom).coerceIn(0f, 1f)
                    val dx = pax - bax * h; val dy = pay - bay * h; val dz = paz - baz * h
                    sqrt(dx * dx + dy * dy + dz * dz) - r
                }
            }
            KIND_ROUND_CONE -> {
                val r1 = max(op.d, 1e-4f)
                val r2 = max(op.e, 1e-4f)
                val bax = op.a - op.px; val bay = op.b - op.py; val baz = op.c - op.pz
                val l2 = bax * bax + bay * bay + baz * baz
                val pax = px - op.px; val pay = py - op.py; val paz = pz - op.pz
                if (l2 < 1e-8f) {
                    sqrt(pax * pax + pay * pay + paz * paz) - max(r1, r2)
                } else {
                    val rr = r1 - r2
                    val a2 = l2 - rr * rr
                    if (a2 <= 1e-8f) {
                        val d0 = sqrt(pax * pax + pay * pay + paz * paz) - r1
                        val pbx = px - op.a; val pby = py - op.b; val pbz = pz - op.c
                        val d1 = sqrt(pbx * pbx + pby * pby + pbz * pbz) - r2
                        min(d0, d1)
                    } else {
                        val il2 = 1f / l2
                        val y = pax * bax + pay * bay + paz * baz
                        val z = y - l2
                        val xvx = pax * l2 - bax * y
                        val xvy = pay * l2 - bay * y
                        val xvz = paz * l2 - baz * y
                        val x2 = xvx * xvx + xvy * xvy + xvz * xvz
                        val y2 = y * y * l2
                        val z2 = z * z * l2
                        val srr = if (rr < 0f) -1f else 1f
                        val sz = if (z < 0f) -1f else 1f
                        val sy = if (y < 0f) -1f else 1f
                        val k = srr * rr * rr * x2
                        when {
                            sz * a2 * z2 > k -> sqrt(max(0f, x2 + z2)) * il2 - r2
                            sy * a2 * y2 < k -> sqrt(max(0f, x2 + y2)) * il2 - r1
                            else -> (sqrt(max(0f, x2 * a2 * il2)) + y * rr) * il2 - r1
                        }
                    }
                }
            }
            KIND_ROUND_BOX -> {
                val ha = max(op.a, 1e-4f); val hb = max(op.b, 1e-4f); val hc = max(op.c, 1e-4f)
                val r = op.d.coerceIn(0f, min(ha, min(hb, hc)) * 0.99f)
                val qx = abs(px - op.px) - (ha - r)
                val qy = abs(py - op.py) - (hb - r)
                val qz = abs(pz - op.pz) - (hc - r)
                val ox = max(qx, 0f); val oy = max(qy, 0f); val oz = max(qz, 0f)
                sqrt(ox * ox + oy * oy + oz * oz) + min(max(qx, max(qy, qz)), 0f) - r
            }
            KIND_TORUS -> {
                val qx = px - op.px; val qy = py - op.py; val qz = pz - op.pz
                val major = max(op.a, 1e-4f); val minor = max(op.b, 1e-4f)
                val rxz = sqrt(qx * qx + qz * qz) - major
                sqrt(rxz * rxz + qy * qy) - minor
            }
            KIND_CONE -> {
                val h = max(op.a, 1e-4f)
                val halfH = h * 0.5f
                val r1 = max(op.b, 1e-4f)
                val r2 = max(op.c, 0f)
                val lx = px - op.px
                val ly = py - (op.py + halfH)
                val lz = pz - op.pz
                val qx = sqrt(lx * lx + lz * lz)
                val qy = ly
                val k1x = r2; val k1y = halfH
                val k2x = r2 - r1; val k2y = 2f * halfH
                val cax = qx - min(qx, if (qy < 0f) r1 else r2)
                val cay = abs(qy) - halfH
                val k2Len2 = max(k2x * k2x + k2y * k2y, 1e-8f)
                val t = (((k1x - qx) * k2x + (k1y - qy) * k2y) / k2Len2).coerceIn(0f, 1f)
                val cbx = qx - k1x + k2x * t
                val cby = qy - k1y + k2y * t
                val s = if (cbx < 0f && cay < 0f) -1f else 1f
                s * sqrt(min(cax * cax + cay * cay, cbx * cbx + cby * cby))
            }
            else -> {
                val r = max(op.a, 1e-4f)
                val dx = px - op.px; val dy = py - op.py; val dz = pz - op.pz
                sqrt(dx * dx + dy * dy + dz * dz) - r
            }
        }
    }

    private fun evalField(
        ops: List<SdfPrimitiveOp>,
        x: Float, y: Float, z: Float,
        defaultK: Float,
        noiseAmp: Float,
        noiseFreq: Float
    ): Float {
        var acc = 1e6f
        for (i in ops.indices) {
            val op = ops[i]
            val d = evalPrimitive(op, x, y, z)
            val k = if (op.k >= 0f) op.k else defaultK
            if (i == 0) {
                acc = if (op.combine == COMBINE_SMOOTH_SUBTRACT) -d else d
                continue
            }
            acc = when (op.combine) {
                COMBINE_SMOOTH_UNION -> sminPoly(acc, d, k)
                COMBINE_SMOOTH_SUBTRACT -> -sminPoly(-acc, d, k)
                COMBINE_SMOOTH_INTERSECT -> -sminPoly(-acc, -d, k)
                COMBINE_HARD_UNION -> min(acc, d)
                else -> sminPoly(acc, d, k)
            }
        }
        if (abs(noiseAmp) > 1e-6f && noiseFreq > 1e-6f) {
            acc += fbm3D(x, y, z, noiseFreq) * noiseAmp
        }
        return if (acc.isFinite()) acc else 1e6f
    }

    private fun calcNormalTet(
        ops: List<SdfPrimitiveOp>,
        x: Float, y: Float, z: Float,
        eps: Float,
        defaultK: Float,
        noiseAmp: Float,
        noiseFreq: Float,
        out: FloatArray,
        outOffset: Int
    ) {
        val h = max(eps, 1e-4f)
        val d0 = evalField(ops, x + h, y - h, z - h, defaultK, noiseAmp, noiseFreq)
        val d1 = evalField(ops, x - h, y - h, z + h, defaultK, noiseAmp, noiseFreq)
        val d2 = evalField(ops, x - h, y + h, z - h, defaultK, noiseAmp, noiseFreq)
        val d3 = evalField(ops, x + h, y + h, z + h, defaultK, noiseAmp, noiseFreq)
        val nx = d0 - d1 - d2 + d3
        val ny = -d0 - d1 + d2 + d3
        val nz = -d0 + d1 - d2 + d3
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (!len.isFinite() || len < 1e-8f) {
            out[outOffset] = 0f; out[outOffset + 1] = 1f; out[outOffset + 2] = 0f
        } else {
            val inv = 1f / len
            out[outOffset] = nx * inv
            out[outOffset + 1] = ny * inv
            out[outOffset + 2] = nz * inv
        }
    }

    private fun buildAxisCoords(
        dMin: Float,
        dMax: Float,
        res: Int,
        useRoi: Boolean,
        rMin: Float,
        rMax: Float
    ): FloatArray {
        val coords = FloatArray(res + 1)
        val span = max(dMax - dMin, 1e-4f)
        if (!useRoi || rMax <= rMin) {
            for (i in 0..res) coords[i] = dMin + (i.toFloat() / res.toFloat()) * span
            return coords
        }
        val a = ((rMin - dMin) / span).coerceIn(0f, 1f)
        val b = ((rMax - dMin) / span).coerceIn(0f, 1f)
        val w = b - a
        if (w <= 0.02f || w >= 0.98f) {
            for (i in 0..res) coords[i] = dMin + (i.toFloat() / res.toFloat()) * span
            return coords
        }
        val kSamples = 128
        val s = max(0.02f, 0.08f * w)
        val cdf = FloatArray(kSamples + 1)
        fun rho(t: Float): Float =
            1f + 0.5f * (tanh(((t - a) / s).toDouble()) - tanh(((t - b) / s).toDouble())).toFloat()
        var prev = rho(0f)
        for (j in 1..kSamples) {
            val t = j.toFloat() / kSamples.toFloat()
            val cur = rho(t)
            cdf[j] = cdf[j - 1] + 0.5f * (prev + cur)
            prev = cur
        }
        val total = cdf[kSamples]
        if (total <= 1e-6f || !total.isFinite()) {
            for (i in 0..res) coords[i] = dMin + (i.toFloat() / res.toFloat()) * span
            return coords
        }
        for (j in 0..kSamples) cdf[j] /= total
        coords[0] = dMin
        coords[res] = dMax
        var cursor = 0
        for (i in 1 until res) {
            val u = i.toFloat() / res.toFloat()
            while (cursor < kSamples - 1 && cdf[cursor + 1] < u) cursor++
            val c0 = cdf[cursor]
            val c1 = cdf[cursor + 1]
            val frac = if (c1 > c0 + 1e-8f) ((u - c0) / (c1 - c0)).coerceIn(0f, 1f) else 0f
            val t = (cursor + frac) / kSamples.toFloat()
            coords[i] = dMin + t * span
        }
        return coords
    }

    private fun solveSymmetric3x3(m: FloatArray, rhs: FloatArray, outDx: FloatArray): Boolean {
        val a00 = m[0]; val a01 = m[1]; val a02 = m[2]
        val a11 = m[3]; val a12 = m[4]; val a22 = m[5]
        val c00 = a11 * a22 - a12 * a12
        val c01 = a02 * a12 - a01 * a22
        val c02 = a01 * a12 - a02 * a11
        val c11 = a00 * a22 - a02 * a02
        val c12 = a01 * a02 - a00 * a12
        val c22 = a00 * a11 - a01 * a01
        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (!det.isFinite() || abs(det) < 1e-8f) {
            outDx[0] = 0f; outDx[1] = 0f; outDx[2] = 0f
            return false
        }
        val inv = 1f / det
        val x = (c00 * rhs[0] + c01 * rhs[1] + c02 * rhs[2]) * inv
        val y = (c01 * rhs[0] + c11 * rhs[1] + c12 * rhs[2]) * inv
        val z = (c02 * rhs[0] + c12 * rhs[1] + c22 * rhs[2]) * inv
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
            outDx[0] = 0f; outDx[1] = 0f; outDx[2] = 0f
            return false
        }
        outDx[0] = x; outDx[1] = y; outDx[2] = z
        return true
    }

    private class FloatBuf(initial: Int = 1024) {
        var data = FloatArray(initial)
        var size = 0
        fun add(v: Float) {
            if (size >= data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
        fun toArray(): FloatArray = data.copyOf(size)
    }

    private class IntBuf(initial: Int = 2048) {
        var data = IntArray(initial)
        var size = 0
        fun add(v: Int) {
            if (size >= data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
        fun toArray(): IntArray = data.copyOf(size)
    }

    private fun emitQuad(q0: Int, q1: Int, q2: Int, q3: Int, verts: FloatBuf, indices: IntBuf) {
        if (q0 < 0 || q1 < 0 || q2 < 0 || q3 < 0) return
        if (indices.size / 3 + 2 > MAX_OUTPUT_TRIANGLES) return
        fun distSq(a: Int, b: Int): Float {
            val dx = verts.data[a * 3] - verts.data[b * 3]
            val dy = verts.data[a * 3 + 1] - verts.data[b * 3 + 1]
            val dz = verts.data[a * 3 + 2] - verts.data[b * 3 + 2]
            return dx * dx + dy * dy + dz * dz
        }
        if (distSq(q0, q2) <= distSq(q1, q3)) {
            indices.add(q0); indices.add(q1); indices.add(q2)
            indices.add(q0); indices.add(q2); indices.add(q3)
        } else {
            indices.add(q0); indices.add(q1); indices.add(q3)
            indices.add(q1); indices.add(q2); indices.add(q3)
        }
    }

    private fun extractSdfMeshKotlin(
        ops: List<SdfPrimitiveOp>,
        res: Int,
        defaultK: Float,
        noiseAmp: Float,
        noiseFreq: Float,
        roi: SdfRoi?
    ): SdfExtractResult {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        fun expand(x: Float, y: Float, z: Float) {
            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
        }
        fun expandOp(op: SdfPrimitiveOp, mirrorPass: Boolean) {
            val px = if (mirrorPass) -op.px else op.px
            when (op.kind) {
                KIND_SPHERE -> {
                    val r = max(op.a, 1e-4f)
                    expand(px - r, op.py - r, op.pz - r)
                    expand(px + r, op.py + r, op.pz + r)
                }
                KIND_ELLIPSOID -> {
                    val rx = max(op.a, 1e-4f); val ry = max(op.b, 1e-4f); val rz = max(op.c, 1e-4f)
                    expand(px - rx, op.py - ry, op.pz - rz)
                    expand(px + rx, op.py + ry, op.pz + rz)
                }
                KIND_CAPSULE -> {
                    val p1x = if (mirrorPass) -op.a else op.a
                    val r = max(op.d, 1e-4f)
                    expand(min(px, p1x) - r, min(op.py, op.b) - r, min(op.pz, op.c) - r)
                    expand(max(px, p1x) + r, max(op.py, op.b) + r, max(op.pz, op.c) + r)
                }
                KIND_ROUND_CONE -> {
                    val p1x = if (mirrorPass) -op.a else op.a
                    val r = max(max(op.d, op.e), 1e-4f)
                    expand(min(px, p1x) - r, min(op.py, op.b) - r, min(op.pz, op.c) - r)
                    expand(max(px, p1x) + r, max(op.py, op.b) + r, max(op.pz, op.c) + r)
                }
                KIND_ROUND_BOX -> {
                    val hx = max(op.a, 1e-4f); val hy = max(op.b, 1e-4f); val hz = max(op.c, 1e-4f)
                    expand(px - hx, op.py - hy, op.pz - hz)
                    expand(px + hx, op.py + hy, op.pz + hz)
                }
                KIND_TORUS -> {
                    val rr = max(op.a, 1e-4f) + max(op.b, 1e-4f)
                    val ry = max(op.b, 1e-4f)
                    expand(px - rr, op.py - ry, op.pz - rr)
                    expand(px + rr, op.py + ry, op.pz + rr)
                }
                KIND_CONE -> {
                    val h = max(op.a, 1e-4f)
                    val r = max(max(op.b, op.c), 1e-4f)
                    expand(px - r, op.py, op.pz - r)
                    expand(px + r, op.py + h, op.pz + r)
                }
                else -> {
                    val r = max(op.a, 1e-4f)
                    expand(px - r, op.py - r, op.pz - r)
                    expand(px + r, op.py + r, op.pz + r)
                }
            }
        }
        for (op in ops) {
            if (op.combine == COMBINE_SMOOTH_SUBTRACT) continue
            expandOp(op, false)
            if (op.mirrorX) expandOp(op, true)
        }
        if (!minX.isFinite()) {
            minX = -0.5f; minY = -0.5f; minZ = -0.5f
            maxX = 0.5f; maxY = 0.5f; maxZ = 0.5f
        }

        val maxDim = max(maxX - minX, max(maxY - minY, maxZ - minZ))
        val estVoxel = max(maxDim, 0.2f) / res.toFloat()
        val margin = max(0.08f, estVoxel * 2f + abs(noiseAmp) * 1.5f + defaultK * 0.5f)
        minX -= margin; minY -= margin; minZ -= margin
        maxX += margin; maxY += margin; maxZ += margin

        val useRoi = roi != null && roi.isValid
        val xs = buildAxisCoords(minX, maxX, res, useRoi, roi?.minX ?: 0f, roi?.maxX ?: 0f)
        val ys = buildAxisCoords(minY, maxY, res, useRoi, roi?.minY ?: 0f, roi?.maxY ?: 0f)
        val zs = buildAxisCoords(minZ, maxZ, res, useRoi, roi?.minZ ?: 0f, roi?.maxZ ?: 0f)

        val stride = res + 1
        val field = FloatArray(stride * stride * stride)
        fun fIdx(ix: Int, iy: Int, iz: Int): Int = (iz * stride + iy) * stride + ix
        fun cIdx(ix: Int, iy: Int, iz: Int): Int = (iz * res + iy) * res + ix

        for (iz in 0..res) {
            val z = zs[iz]
            for (iy in 0..res) {
                val y = ys[iy]
                val row = (iz * stride + iy) * stride
                for (ix in 0..res) {
                    field[row + ix] = evalField(ops, xs[ix], y, z, defaultK, noiseAmp, noiseFreq)
                }
            }
        }

        val edgeA = intArrayOf(0, 2, 4, 6, 0, 1, 4, 5, 0, 1, 2, 3)
        val edgeB = intArrayOf(1, 3, 5, 7, 2, 3, 6, 7, 4, 5, 6, 7)

        val cellVertIdx = IntArray(res * res * res) { -1 }
        val verts = FloatBuf(4096 * 3)
        val cd = FloatArray(8)
        val cpx = FloatArray(8)
        val cpy = FloatArray(8)
        val cpz = FloatArray(8)
        val crx = FloatArray(12)
        val cry = FloatArray(12)
        val crz = FloatArray(12)
        val crn = FloatArray(12 * 3)
        val tmpN = FloatArray(3)
        val ata = FloatArray(6)
        val atb = FloatArray(3)
        val dxOut = FloatArray(3)

        for (iz in 0 until res) {
            val z0 = zs[iz]; val z1 = zs[iz + 1]; val hz = max(z1 - z0, 1e-5f)
            for (iy in 0 until res) {
                val y0 = ys[iy]; val y1 = ys[iy + 1]; val hy = max(y1 - y0, 1e-5f)
                for (ix in 0 until res) {
                    val x0 = xs[ix]; val x1 = xs[ix + 1]; val hx = max(x1 - x0, 1e-5f)
                    var mask = 0
                    for (c in 0 until 8) {
                        val d = field[fIdx(ix + (c and 1), iy + ((c shr 1) and 1), iz + ((c shr 2) and 1))]
                        cd[c] = d
                        if (d < 0f) mask = mask or (1 shl c)
                    }
                    if (mask == 0 || mask == 255) continue
                    if (verts.size / 3 >= MAX_OUTPUT_VERTICES) break

                    for (c in 0 until 8) {
                        cpx[c] = if ((c and 1) != 0) x1 else x0
                        cpy[c] = if (((c shr 1) and 1) != 0) y1 else y0
                        cpz[c] = if (((c shr 2) and 1) != 0) z1 else z0
                    }

                    var crossCount = 0
                    var mpx = 0f; var mpy = 0f; var mpz = 0f
                    val minH = min(hx, min(hy, hz))
                    val nEps = max(1e-4f, minH * 0.25f)

                    for (e in 0 until 12) {
                        val c0 = edgeA[e]; val c1 = edgeB[e]
                        val d0 = cd[c0]; val d1 = cd[c1]
                        if ((d0 < 0f) == (d1 < 0f)) continue
                        val denom = d1 - d0
                        val t = if (abs(denom) > 1e-8f) (-d0 / denom).coerceIn(0f, 1f) else 0.5f
                        val px = cpx[c0] + (cpx[c1] - cpx[c0]) * t
                        val py = cpy[c0] + (cpy[c1] - cpy[c0]) * t
                        val pz = cpz[c0] + (cpz[c1] - cpz[c0]) * t
                        crx[crossCount] = px; cry[crossCount] = py; crz[crossCount] = pz
                        calcNormalTet(ops, px, py, pz, nEps, defaultK, noiseAmp, noiseFreq, crn, crossCount * 3)
                        mpx += px; mpy += py; mpz += pz
                        crossCount++
                    }
                    if (crossCount == 0) continue
                    val invCount = 1f / crossCount.toFloat()
                    mpx *= invCount; mpy *= invCount; mpz *= invCount

                    var anx = 0f; var any = 0f; var anz = 0f
                    for (m in 0 until crossCount) {
                        anx += crn[m * 3]; any += crn[m * 3 + 1]; anz += crn[m * 3 + 2]
                    }
                    val aLen = sqrt(anx * anx + any * any + anz * anz)
                    if (aLen.isFinite() && aLen >= 1e-8f) {
                        anx /= aLen; any /= aLen; anz /= aLen
                    } else {
                        anx = 0f; any = 1f; anz = 0f
                    }
                    var minDot = 1f
                    for (m in 0 until crossCount) {
                        val dot = crn[m * 3] * anx + crn[m * 3 + 1] * any + crn[m * 3 + 2] * anz
                        if (dot < minDot) minDot = dot
                    }

                    var vx = mpx; var vy = mpy; var vz = mpz
                    if (minDot < 0.86f && crossCount >= 3) {
                        ata[0] = 1e-3f; ata[1] = 0f; ata[2] = 0f
                        ata[3] = 1e-3f; ata[4] = 0f; ata[5] = 1e-3f
                        atb[0] = 0f; atb[1] = 0f; atb[2] = 0f
                        for (m in 0 until crossCount) {
                            val nx = crn[m * 3]; val ny = crn[m * 3 + 1]; val nz = crn[m * 3 + 2]
                            val bm = nx * (crx[m] - mpx) + ny * (cry[m] - mpy) + nz * (crz[m] - mpz)
                            ata[0] += nx * nx; ata[1] += nx * ny; ata[2] += nx * nz
                            ata[3] += ny * ny; ata[4] += ny * nz; ata[5] += nz * nz
                            atb[0] += nx * bm; atb[1] += ny * bm; atb[2] += nz * bm
                        }
                        if (solveSymmetric3x3(ata, atb, dxOut)) {
                            vx = (mpx + dxOut[0]).coerceIn(x0, x1)
                            vy = (mpy + dxOut[1]).coerceIn(y0, y1)
                            vz = (mpz + dxOut[2]).coerceIn(z0, z1)
                        }
                    } else {
                        repeat(2) {
                            val d = evalField(ops, vx, vy, vz, defaultK, noiseAmp, noiseFreq)
                            calcNormalTet(ops, vx, vy, vz, nEps, defaultK, noiseAmp, noiseFreq, tmpN, 0)
                            val delta = d.coerceIn(-0.35f * minH, 0.35f * minH)
                            vx = (vx - tmpN[0] * delta).coerceIn(x0, x1)
                            vy = (vy - tmpN[1] * delta).coerceIn(y0, y1)
                            vz = (vz - tmpN[2] * delta).coerceIn(z0, z1)
                        }
                    }

                    val vIndex = verts.size / 3
                    verts.add(if (vx.isFinite()) vx else mpx)
                    verts.add(if (vy.isFinite()) vy else mpy)
                    verts.add(if (vz.isFinite()) vz else mpz)
                    cellVertIdx[cIdx(ix, iy, iz)] = vIndex
                }
            }
        }

        val indices = IntBuf(4096 * 6)
        for (iz in 0 until res) {
            for (iy in 0 until res) {
                for (ix in 0 until res) {
                    val in0 = field[fIdx(ix, iy, iz)] < 0f
                    if (iy > 0 && iz > 0) {
                        val in1 = field[fIdx(ix + 1, iy, iz)] < 0f
                        if (in0 != in1) {
                            val c00 = cellVertIdx[cIdx(ix, iy - 1, iz - 1)]
                            val c10 = cellVertIdx[cIdx(ix, iy, iz - 1)]
                            val c11 = cellVertIdx[cIdx(ix, iy, iz)]
                            val c01 = cellVertIdx[cIdx(ix, iy - 1, iz)]
                            if (in0) emitQuad(c00, c10, c11, c01, verts, indices)
                            else emitQuad(c00, c01, c11, c10, verts, indices)
                        }
                    }
                    if (ix > 0 && iz > 0) {
                        val in1 = field[fIdx(ix, iy + 1, iz)] < 0f
                        if (in0 != in1) {
                            val c00 = cellVertIdx[cIdx(ix - 1, iy, iz - 1)]
                            val c01 = cellVertIdx[cIdx(ix - 1, iy, iz)]
                            val c11 = cellVertIdx[cIdx(ix, iy, iz)]
                            val c10 = cellVertIdx[cIdx(ix, iy, iz - 1)]
                            if (in0) emitQuad(c00, c01, c11, c10, verts, indices)
                            else emitQuad(c00, c10, c11, c01, verts, indices)
                        }
                    }
                    if (ix > 0 && iy > 0) {
                        val in1 = field[fIdx(ix, iy, iz + 1)] < 0f
                        if (in0 != in1) {
                            val c00 = cellVertIdx[cIdx(ix - 1, iy - 1, iz)]
                            val c10 = cellVertIdx[cIdx(ix, iy - 1, iz)]
                            val c11 = cellVertIdx[cIdx(ix, iy, iz)]
                            val c01 = cellVertIdx[cIdx(ix - 1, iy, iz)]
                            if (in0) emitQuad(c00, c10, c11, c01, verts, indices)
                            else emitQuad(c00, c01, c11, c10, verts, indices)
                        }
                    }
                }
            }
        }

        val vArr = verts.toArray()
        val iArr = indices.toArray()
        val vc = vArr.size / 3
        val nArr = FloatArray(vc * 3)
        val uvArr = FloatArray(vc * 2)
        val finalEps = max(1e-4f, estVoxel * 0.2f)
        val spanX = max(maxX - minX, 1e-4f)
        val spanY = max(maxY - minY, 1e-4f)
        val spanZ = max(maxZ - minZ, 1e-4f)
        for (i in 0 until vc) {
            val px = vArr[i * 3]; val py = vArr[i * 3 + 1]; val pz = vArr[i * 3 + 2]
            calcNormalTet(ops, px, py, pz, finalEps, defaultK, noiseAmp, noiseFreq, nArr, i * 3)
            val ax = abs(nArr[i * 3]); val ay = abs(nArr[i * 3 + 1]); val az = abs(nArr[i * 3 + 2])
            val u: Float
            val vCoord: Float
            when {
                ax >= ay && ax >= az -> {
                    u = (pz - minZ) / spanZ
                    vCoord = (py - minY) / spanY
                }
                ay >= ax && ay >= az -> {
                    u = (px - minX) / spanX
                    vCoord = (pz - minZ) / spanZ
                }
                else -> {
                    u = (px - minX) / spanX
                    vCoord = (py - minY) / spanY
                }
            }
            uvArr[i * 2] = u.coerceIn(0f, 1f)
            uvArr[i * 2 + 1] = vCoord.coerceIn(0f, 1f)
        }
        return SdfExtractResult(vArr, nArr, uvArr, iArr)
    }
}
