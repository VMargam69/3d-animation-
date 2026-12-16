package com.example.engine.physics

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Result metrics returned by Zero-Clip Cloth & Soft-Body Engine V2.
 */
data class ClothV2StepStats(
    val newlyTornEdges: Int = 0,
    val usedIterations: Int = 5,
    val andersonAccepted: Int = 0,
    val andersonRejected: Int = 0,
    val ccdTruncations: Int = 0,
    val initialEnergy: Float = 0f,
    val finalEnergy: Float = 0f,
    val stepTimeMs: Double = 0.0
)

/**
 * Exact deterministic pure-Kotlin JVM mirror of C++17 `cloth_v2_solver.cpp`
 * (used on host Robolectric JVM tests and as graceful fallback if native library is unavailable).
 */
internal object ClothV2KotlinFallback {

    private const val HASH_BUCKETS = 2048

    private fun hashCell(cx: Int, cy: Int, cz: Int): Int =
        ((cx * 73856093) xor (cy * 19349663) xor (cz * 83492791)) and (HASH_BUCKETS - 1)

    private fun buildSpatialHash(pts: FloatArray, count: Int, invCell: Float, head: IntArray, next: IntArray) {
        head.fill(-1)
        for (i in 0 until count) {
            val o = i * 3
            val cx = floor(pts[o] * invCell).toInt()
            val cy = floor(pts[o + 1] * invCell).toInt()
            val cz = floor(pts[o + 2] * invCell).toInt()
            val b = hashCell(cx, cy, cz)
            next[i] = head[b]
            head[b] = i
        }
    }

    fun computeAdaptiveIterations(
        adaptiveEnabled: Boolean,
        minIters: Int,
        maxIters: Int,
        linearSpeed: Float,
        angularSpeed: Float
    ): Int {
        val lo = minIters.coerceIn(2, 20)
        val hi = maxIters.coerceIn(lo, 24)
        if (!adaptiveEnabled) return lo
        val safeLin = if (linearSpeed.isFinite()) max(0f, linearSpeed) else 0f
        val safeAng = if (angularSpeed.isFinite()) max(0f, angularSpeed) else 0f
        val motionMetric = safeLin + 0.45f * safeAng
        val t = ((motionMetric - 1.2f) / (6.5f - 1.2f)).coerceIn(0f, 1f)
        return (lo + t * (hi - lo)).roundToInt().coerceIn(lo, hi)
    }

    private fun closestOnSeg(
        px: Float, py: Float, pz: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        out3: FloatArray
    ) {
        val abx = bx - ax; val aby = by - ay; val abz = bz - az
        val lenSq = abx * abx + aby * aby + abz * abz
        if (lenSq < 1e-10f) {
            out3[0] = ax; out3[1] = ay; out3[2] = az
            return
        }
        val t = (((px - ax) * abx + (py - ay) * aby + (pz - az) * abz) / lenSq).coerceIn(0f, 1f)
        out3[0] = ax + abx * t
        out3[1] = ay + aby * t
        out3[2] = az + abz * t
    }

    private fun computeSweptCapsuleToi(
        sx: Float, sy: Float, sz: Float,
        cx: Float, cy: Float, cz: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        minDistSq: Float,
        tmpClosest: FloatArray
    ): Float {
        val dx = cx - sx; val dy = cy - sy; val dz = cz - sz
        var firstHitHi = -1f
        var prevSafeLo = 0f
        for (s in 1..4) {
            val ts = s * 0.25f
            val px = sx + dx * ts; val py = sy + dy * ts; val pz = sz + dz * ts
            closestOnSeg(px, py, pz, ax, ay, az, bx, by, bz, tmpClosest)
            val rx = px - tmpClosest[0]; val ry = py - tmpClosest[1]; val rz = pz - tmpClosest[2]
            if (rx * rx + ry * ry + rz * rz < minDistSq) {
                firstHitHi = ts
                break
            }
            prevSafeLo = ts
        }
        if (firstHitHi < 0f) return -1f
        var lo = prevSafeLo
        var hi = firstHitHi
        for (iter in 0 until 6) {
            val mid = 0.5f * (lo + hi)
            val px = sx + dx * mid; val py = sy + dy * mid; val pz = sz + dz * mid
            closestOnSeg(px, py, pz, ax, ay, az, bx, by, bz, tmpClosest)
            val rx = px - tmpClosest[0]; val ry = py - tmpClosest[1]; val rz = pz - tmpClosest[2]
            if (rx * rx + ry * ry + rz * rz < minDistSq) hi = mid else lo = mid
        }
        return lo
    }

    private fun applyPerIterationCcdFilter(
        sx: Float, sy: Float, sz: Float,
        cxIn: Float, cyIn: Float, czIn: Float,
        capsuleCount: Int,
        capsuleData: FloatArray,
        thickness: Float,
        groundY: Float,
        contactFriction: Float,
        ccdEnabled: Boolean,
        innerCount: Int,
        innerPos: FloatArray,
        innerNorm: FloatArray,
        innerHead: IntArray?,
        innerNext: IntArray?,
        invInnerCell: Float,
        layerSep: Float,
        tmpClosest: FloatArray,
        out3: FloatArray,
        ccdCounter: IntArray
    ) {
        var px = cxIn; var py = cyIn; var pz = czIn
        val tangKeep = (1f - contactFriction).coerceIn(0.1f, 1f)

        for (pass in 0 until 2) {
            for (c in 0 until capsuleCount) {
                val cb = c * 7
                val ax = capsuleData[cb]; val ay = capsuleData[cb + 1]; val az = capsuleData[cb + 2]
                val bx = capsuleData[cb + 3]; val by = capsuleData[cb + 4]; val bz = capsuleData[cb + 5]
                val minR = capsuleData[cb + 6].coerceAtLeast(0.01f) + thickness
                val minRSq = minR * minR

                if (ccdEnabled && pass == 0) {
                    closestOnSeg(sx, sy, sz, ax, ay, az, bx, by, bz, tmpClosest)
                    val sdx = sx - tmpClosest[0]; val sdy = sy - tmpClosest[1]; val sdz = sz - tmpClosest[2]
                    if (sdx * sdx + sdy * sdy + sdz * sdz >= minRSq) {
                        val toi = computeSweptCapsuleToi(sx, sy, sz, px, py, pz, ax, ay, az, bx, by, bz, minRSq, tmpClosest)
                        if (toi >= 0f) {
                            val tTrunc = 0.95f * toi
                            val cX = sx + (px - sx) * tTrunc
                            val cY = sy + (py - sy) * tTrunc
                            val cZ = sz + (pz - sz) * tTrunc
                            closestOnSeg(cX, cY, cZ, ax, ay, az, bx, by, bz, tmpClosest)
                            val nx = cX - tmpClosest[0]; val ny = cY - tmpClosest[1]; val nz = cZ - tmpClosest[2]
                            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                            if (nLen > 1e-6f) {
                                val unx = nx / nLen; val uny = ny / nLen; val unz = nz / nLen
                                val remX = px - cX; val remY = py - cY; val remZ = pz - cZ
                                val vn = min(0f, remX * unx + remY * uny + remZ * unz)
                                px = cX + (remX - unx * vn) * tangKeep
                                py = cY + (remY - uny * vn) * tangKeep
                                pz = cZ + (remZ - unz * vn) * tangKeep
                            } else {
                                px = cX; py = cY; pz = cZ
                            }
                            ccdCounter[0]++
                        }
                    }
                }

                closestOnSeg(px, py, pz, ax, ay, az, bx, by, bz, tmpClosest)
                val dx = px - tmpClosest[0]; val dy = py - tmpClosest[1]; val dz = pz - tmpClosest[2]
                val dSq = dx * dx + dy * dy + dz * dz
                if (dSq < minRSq) {
                    val d = sqrt(max(0f, dSq))
                    val nx = if (d > 1e-6f) dx / d else 0f
                    val ny = if (d > 1e-6f) dy / d else 1f
                    val nz = if (d > 1e-6f) dz / d else 0f
                    px = tmpClosest[0] + nx * (minR + 2e-4f)
                    py = tmpClosest[1] + ny * (minR + 2e-4f)
                    pz = tmpClosest[2] + nz * (minR + 2e-4f)
                }
            }
        }

        // 2-Layer Inner Garment Shell Directional CCD Barrier
        if (innerCount > 0 && innerHead != null && innerNext != null && layerSep > 1e-4f) {
            val cellX = floor(px * invInnerCell).toInt()
            val cellY = floor(py * invInnerCell).toInt()
            val cellZ = floor(pz * invInnerCell).toInt()
            val searchR = layerSep * 4.5f
            var bestDistSq = searchR * searchR
            var bestIdx = -1
            for (dz in -1..1) {
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        var idx = innerHead[hashCell(cellX + dx, cellY + dy, cellZ + dz)]
                        while (idx != -1) {
                            val io = idx * 3
                            val ddx = px - innerPos[io]; val ddy = py - innerPos[io + 1]; val ddz = pz - innerPos[io + 2]
                            val dSq = ddx * ddx + ddy * ddy + ddz * ddz
                            if (dSq < bestDistSq) {
                                bestDistSq = dSq
                                bestIdx = idx
                            }
                            idx = innerNext[idx]
                        }
                    }
                }
            }
            if (bestIdx >= 0) {
                val io = bestIdx * 3
                val inx = innerNorm[io]; val iny = innerNorm[io + 1]; val inz = innerNorm[io + 2]
                val nLen = sqrt(inx * inx + iny * iny + inz * inz)
                if (nLen > 1e-5f) {
                    val ux = inx / nLen; val uy = iny / nLen; val uz = inz / nLen
                    val signedP = (px - innerPos[io]) * ux + (py - innerPos[io + 1]) * uy + (pz - innerPos[io + 2]) * uz
                    val signedS = (sx - innerPos[io]) * ux + (sy - innerPos[io + 1]) * uy + (sz - innerPos[io + 2]) * uz
                    if (ccdEnabled && signedS >= layerSep && signedP < layerSep) {
                        val denom = signedS - signedP
                        val toi = if (denom > 1e-6f) ((signedS - layerSep) / denom).coerceIn(0f, 1f) else 0f
                        val cX = sx + (px - sx) * (0.95f * toi)
                        val cY = sy + (py - sy) * (0.95f * toi)
                        val cZ = sz + (pz - sz) * (0.95f * toi)
                        val remX = px - cX; val remY = py - cY; val remZ = pz - cZ
                        val vn = min(0f, remX * ux + remY * uy + remZ * uz)
                        px = cX + (remX - ux * vn) * tangKeep
                        py = cY + (remY - uy * vn) * tangKeep
                        pz = cZ + (remZ - uz * vn) * tangKeep
                        ccdCounter[0]++
                    }
                    val postSigned = (px - innerPos[io]) * ux + (py - innerPos[io + 1]) * uy + (pz - innerPos[io + 2]) * uz
                    if (postSigned < layerSep && postSigned > -layerSep * 4.0f) {
                        val push = (layerSep + 2e-4f) - postSigned
                        px += ux * push; py += uy * push; pz += uz * push
                    }
                }
            }
        }

        val minY = groundY + thickness
        if (ccdEnabled && sy >= minY && py < minY) {
            val denom = sy - py
            val toi = if (denom > 1e-6f) ((sy - minY) / denom).coerceIn(0f, 1f) else 0f
            val cX = sx + (px - sx) * (0.95f * toi)
            val cZ = sz + (pz - sz) * (0.95f * toi)
            px = cX + (px - cX) * tangKeep
            py = minY
            pz = cZ + (pz - cZ) * tangKeep
            ccdCounter[0]++
        } else if (py < minY) {
            py = minY
        }

        if (px.isFinite() && py.isFinite() && pz.isFinite()) {
            out3[0] = px; out3[1] = py; out3[2] = pz
        } else {
            out3[0] = sx; out3[1] = sy; out3[2] = sz
        }
    }

    private fun solveSmallSpd(m: Int, A: Array<FloatArray>, rhs: FloatArray, out: FloatArray): Boolean {
        if (m == 1) {
            val d = A[0][0]
            if (abs(d) < 1e-12f || !d.isFinite()) return false
            out[0] = rhs[0] / d
            return out[0].isFinite()
        }
        if (m == 2) {
            val det = A[0][0] * A[1][1] - A[0][1] * A[1][0]
            if (abs(det) < 1e-12f || !det.isFinite()) return false
            val inv = 1f / det
            out[0] = (A[1][1] * rhs[0] - A[0][1] * rhs[1]) * inv
            out[1] = (-A[1][0] * rhs[0] + A[0][0] * rhs[1]) * inv
            return out[0].isFinite() && out[1].isFinite()
        }
        val c00 = A[1][1] * A[2][2] - A[1][2] * A[2][1]
        val c01 = -(A[0][1] * A[2][2] - A[1][2] * A[0][2])
        val c02 = A[0][1] * A[2][1] - A[1][1] * A[0][2]
        val c11 = A[0][0] * A[2][2] - A[0][2] * A[2][0]
        val c12 = -(A[0][0] * A[1][2] - A[0][1] * A[0][2])
        val c22 = A[0][0] * A[1][1] - A[0][1] * A[1][0]
        val det = A[0][0] * c00 + A[0][1] * c01 + A[0][2] * c02
        if (abs(det) < 1e-12f || !det.isFinite()) return false
        val inv = 1f / det
        out[0] = (c00 * rhs[0] + c01 * rhs[1] + c02 * rhs[2]) * inv
        out[1] = (c01 * rhs[0] + c11 * rhs[1] + c12 * rhs[2]) * inv
        out[2] = (c02 * rhs[0] + c12 * rhs[1] + c22 * rhs[2]) * inv
        return out[0].isFinite() && out[1].isFinite() && out[2].isFinite()
    }

    private fun computeEnergy(
        N: Int,
        x: FloatArray,
        yInertial: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        invH2: Float,
        edgeCount: Int, edgeIdx: IntArray, edgeRest: FloatArray, edgeActive: ByteArray, kStretch: Float,
        bendCount: Int, bendIdx: IntArray, bendRest: FloatArray, kBend: Float,
        seamCount: Int, seamIdx: IntArray, seamTargetRest: FloatArray, kSeam: Float,
        braceCount: Int, braceIdx: IntArray, braceRest: FloatArray, kBrace: Float
    ): Float {
        var e = 0f
        for (i in 0 until N) {
            if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
            val o = i * 3
            val dx = x[o] - yInertial[o]; val dy = x[o + 1] - yInertial[o + 1]; val dz = x[o + 2] - yInertial[o + 2]
            val mass = 1f / max(invMass[i], 1e-4f)
            e += 0.5f * mass * invH2 * (dx * dx + dy * dy + dz * dz)
        }
        fun addSprings(cnt: Int, idx: IntArray, rest: FloatArray, act: ByteArray?, k: Float) {
            if (cnt <= 0 || k <= 0f) return
            val hk = 0.5f * k
            for (s in 0 until cnt) {
                if (act != null && act[s].toInt() == 0) continue
                val a = idx[s * 2]; val b = idx[s * 2 + 1]
                if (a !in 0 until N || b !in 0 until N) continue
                val oa = a * 3; val ob = b * 3
                val dx = x[oa] - x[ob]; val dy = x[oa + 1] - x[ob + 1]; val dz = x[oa + 2] - x[ob + 2]
                val diff = sqrt(dx * dx + dy * dy + dz * dz) - rest[s]
                e += hk * diff * diff
            }
        }
        addSprings(edgeCount, edgeIdx, edgeRest, edgeActive, kStretch)
        addSprings(bendCount, bendIdx, bendRest, null, kBend)
        addSprings(seamCount, seamIdx, seamTargetRest, null, kSeam)
        addSprings(braceCount, braceIdx, braceRest, null, kBrace)
        return e
    }

    fun stepClothV2Kotlin(
        vertexCount: Int,
        positions: FloatArray,
        prevPositions: FloatArray,
        restTargets: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        edgeCount: Int,
        edgeIndices: IntArray,
        edgeRestLengths: FloatArray,
        edgeOrigRestLengths: FloatArray,
        edgeActive: ByteArray,
        bendCount: Int,
        bendIndices: IntArray,
        bendRestLengths: FloatArray,
        seamCount: Int,
        seamIndices: IntArray,
        seamInitRestLengths: FloatArray,
        softBraceCount: Int,
        softBraceIndices: IntArray,
        softBraceRestLengths: FloatArray,
        softBraceOrigRestLengths: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        innerLayerVertCount: Int,
        innerLayerPos: FloatArray,
        innerLayerNorm: FloatArray,
        dt: Float,
        subSteps: Int,
        ccdFilterEnabled: Boolean,
        andersonAccelEnabled: Boolean,
        adaptiveItersEnabled: Boolean,
        minIters: Int,
        maxIters: Int,
        motionLinearSpeed: Float,
        motionAngularSpeed: Float,
        frameBudgetMs: Float,
        stretchStiffness: Float,
        bendStiffness: Float,
        damping: Float,
        gravityY: Float,
        windX: Float,
        windY: Float,
        windZ: Float,
        collisionThickness: Float,
        groundY: Float,
        selfCollisionEnabled: Boolean,
        tearThreshold: Float,
        garmentLayer: Int,
        layerSeparation: Float,
        seamProgress: Float,
        softBodyStiffness: Float,
        plasticity: Float
    ): ClothV2StepStats {
        val t0 = System.nanoTime()
        if (vertexCount <= 0) return ClothV2StepStats()
        val N = vertexCount
        val N3 = N * 3
        val safeSubSteps = subSteps.coerceIn(1, 6)
        val safeDt = dt.coerceIn(1f / 240f, 1f / 15f)
        val h = safeDt / safeSubSteps.toFloat()
        val h2 = h * h
        val invH2 = 1f / max(h2, 1e-8f)
        val safeDamp = damping.coerceIn(0.01f, 0.95f)
        val velDecay = (1f - safeDamp * h * 6f).coerceIn(0.72f, 0.996f)
        val safeThick = collisionThickness.coerceIn(0.004f, 0.06f)
        val safeLayerSep = (layerSeparation + garmentLayer.coerceIn(0, 2) * 0.001f).coerceIn(0.004f, 0.08f)
        val kStretch = stretchStiffness.coerceIn(10f, 50000f)
        val kBend = bendStiffness.coerceIn(0.5f, 5000f)
        val kSeam = kStretch * 1.6f
        val kBrace = if (softBodyStiffness > 1e-4f) softBodyStiffness.coerceIn(0f, 1f) * kStretch * 0.95f else 0f
        val seamScale = (1f - seamProgress).coerceIn(0f, 1f)

        var measuredAnchorSpeed = 0f
        for (i in 0 until N) {
            if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) {
                val o = i * 3
                val dx = restTargets[o] - positions[o]
                val dy = restTargets[o + 1] - positions[o + 1]
                val dz = restTargets[o + 2] - positions[o + 2]
                measuredAnchorSpeed = max(measuredAnchorSpeed, sqrt(dx * dx + dy * dy + dz * dz) / safeDt)
            }
        }
        val targetIters = computeAdaptiveIterations(
            adaptiveItersEnabled, minIters, maxIters, max(motionLinearSpeed, measuredAnchorSpeed), motionAngularSpeed
        )

        val seamTargetRest = FloatArray(seamCount) { s -> max(0f, seamInitRestLengths[s] * seamScale) }

        // Build CSR adjacency
        val adjCount = IntArray(N)
        fun countPairs(cnt: Int, idx: IntArray, act: ByteArray?) {
            for (e in 0 until cnt) {
                if (act != null && act[e].toInt() == 0) continue
                val a = idx[e * 2]; val b = idx[e * 2 + 1]
                if (a in 0 until N && b in 0 until N && a != b) { adjCount[a]++; adjCount[b]++ }
            }
        }
        countPairs(edgeCount, edgeIndices, edgeActive)
        countPairs(bendCount, bendIndices, null)
        countPairs(seamCount, seamIndices, null)
        if (kBrace > 0f) countPairs(softBraceCount, softBraceIndices, null)

        val adjOff = IntArray(N + 1)
        for (i in 0 until N) adjOff[i + 1] = adjOff[i] + adjCount[i]
        val totalAdj = adjOff[N]
        val adjOther = IntArray(totalAdj)
        val adjRest = FloatArray(totalAdj)
        val adjStiff = FloatArray(totalAdj)
        val adjEdgeId = IntArray(totalAdj)
        val cursor = adjOff.copyOf()

        fun addPairs(cnt: Int, idx: IntArray, rest: FloatArray, act: ByteArray?, k: Float, tearable: Boolean, minR: Float) {
            if (cnt <= 0 || k <= 0f) return
            for (e in 0 until cnt) {
                if (act != null && act[e].toInt() == 0) continue
                val a = idx[e * 2]; val b = idx[e * 2 + 1]
                if (a in 0 until N && b in 0 until N && a != b) {
                    val rl = max(rest[e], minR)
                    val eid = if (tearable) e else -1
                    val pa = cursor[a]++; adjOther[pa] = b; adjRest[pa] = rl; adjStiff[pa] = k; adjEdgeId[pa] = eid
                    val pb = cursor[b]++; adjOther[pb] = a; adjRest[pb] = rl; adjStiff[pb] = k; adjEdgeId[pb] = eid
                }
            }
        }
        addPairs(edgeCount, edgeIndices, edgeRestLengths, edgeActive, kStretch, true, 1e-4f)
        addPairs(bendCount, bendIndices, bendRestLengths, null, kBend, false, 1e-4f)
        addPairs(seamCount, seamIndices, seamTargetRest, null, kSeam, false, 0f)
        if (kBrace > 0f) addPairs(softBraceCount, softBraceIndices, softBraceRestLengths, null, kBrace, false, 1e-4f)

        val invInnerCell = 1f / max(safeLayerSep * 3.5f, 0.025f)
        var innerHead: IntArray? = null
        var innerNext: IntArray? = null
        if (innerLayerVertCount > 0 && innerLayerPos.size >= innerLayerVertCount * 3) {
            innerHead = IntArray(HASH_BUCKETS)
            innerNext = IntArray(innerLayerVertCount)
            buildSpatialHash(innerLayerPos, innerLayerVertCount, invInnerCell, innerHead, innerNext)
        }

        val yInertial = FloatArray(N3)
        val xSubStart = FloatArray(N3)
        val xVbdOut = FloatArray(N3)
        val xAccCand = FloatArray(N3)
        val andersonM = 3
        val histX = Array(andersonM + 1) { FloatArray(N3) }
        val histG = Array(andersonM + 1) { FloatArray(N3) }
        val dXBuf = Array(andersonM) { FloatArray(N3) }
        val dGBuf = Array(andersonM) { FloatArray(N3) }
        val selfHead = IntArray(HASH_BUCKETS)
        val selfNext = IntArray(N)
        val tmpClosest = FloatArray(3)
        val tmpOut = FloatArray(3)
        val ccdCounter = IntArray(1)
        var newlyTorn = 0
        var usedIters = 0
        var andersonAccepted = 0
        var andersonRejected = 0
        var initialEnergy = 0f

        for (sub in 0 until safeSubSteps) {
            for (i in 0 until N) {
                val o = i * 3
                val px = positions[o]; val py = positions[o + 1]; val pz = positions[o + 2]
                xSubStart[o] = px; xSubStart[o + 1] = py; xSubStart[o + 2] = pz
                if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) {
                    val tx = restTargets[o]; val ty = restTargets[o + 1]; val tz = restTargets[o + 2]
                    positions[o] = tx; positions[o + 1] = ty; positions[o + 2] = tz
                    prevPositions[o] = tx; prevPositions[o + 1] = ty; prevPositions[o + 2] = tz
                    yInertial[o] = tx; yInertial[o + 1] = ty; yInertial[o + 2] = tz
                    continue
                }
                var vx = (px - prevPositions[o]) * (velDecay / h)
                var vy = (py - prevPositions[o + 1]) * (velDecay / h)
                var vz = (pz - prevPositions[o + 2]) * (velDecay / h)
                val vLen = sqrt(vx * vx + vy * vy + vz * vz)
                if (vLen > 24f) { val s = 24f / vLen; vx *= s; vy *= s; vz *= s }
                val flutter = 1f + 0.2f * sin(px * 4.5f + py * 3.2f + sub * 1.1f)
                val ax = windX * flutter * invMass[i] * 0.35f
                val ay = gravityY + windY * flutter * invMass[i] * 0.35f
                val az = windZ * flutter * invMass[i] * 0.35f
                val predX = px + vx * h + ax * h2
                val predY = py + vy * h + ay * h2
                val predZ = pz + vz * h + az * h2
                yInertial[o] = predX; yInertial[o + 1] = predY; yInertial[o + 2] = predZ

                applyPerIterationCcdFilter(
                    px, py, pz, predX, predY, predZ,
                    capsuleCount, capsuleData, safeThick, groundY, 0.35f, ccdFilterEnabled,
                    innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                    tmpClosest, tmpOut, ccdCounter
                )
                prevPositions[o] = px; prevPositions[o + 1] = py; prevPositions[o + 2] = pz
                positions[o] = tmpOut[0]; positions[o + 1] = tmpOut[1]; positions[o + 2] = tmpOut[2]
            }

            if (sub == 0) {
                initialEnergy = computeEnergy(
                    N, positions, yInertial, maxDistances, invMass, invH2,
                    edgeCount, edgeIndices, edgeRestLengths, edgeActive, kStretch,
                    bendCount, bendIndices, bendRestLengths, kBend,
                    seamCount, seamIndices, seamTargetRest, kSeam,
                    softBraceCount, softBraceIndices, softBraceRestLengths, kBrace
                )
            }

            var histCount = 0
            var itersThisSub = 0
            for (iter in 0 until targetIters) {
                if (frameBudgetMs > 0f && iter >= max(1, minIters)) {
                    val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                    if (elapsedMs >= frameBudgetMs * 0.9) break
                }

                val curSlot = histCount % (andersonM + 1)
                System.arraycopy(positions, 0, histX[curSlot], 0, N3)
                System.arraycopy(positions, 0, xVbdOut, 0, N3)

                for (i in 0 until N) {
                    if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                    val o = i * 3
                    val xi = xVbdOut[o]; val yi = xVbdOut[o + 1]; val zi = xVbdOut[o + 2]
                    val mass = 1f / max(invMass[i], 1e-4f)
                    val iw = mass * invH2

                    var h00 = iw + 1e-4f; var h01 = 0f; var h02 = 0f
                    var h11 = iw + 1e-4f; var h12 = 0f; var h22 = iw + 1e-4f
                    var gx = (xi - yInertial[o]) * iw
                    var gy = (yi - yInertial[o + 1]) * iw
                    var gz = (zi - yInertial[o + 2]) * iw

                    for (aIdx in adjOff[i] until adjOff[i + 1]) {
                        val eid = adjEdgeId[aIdx]
                        if (eid >= 0 && edgeActive[eid].toInt() == 0) continue
                        val oj = adjOther[aIdx] * 3
                        val dx = xi - xVbdOut[oj]; val dy = yi - xVbdOut[oj + 1]; val dz = zi - xVbdOut[oj + 2]
                        val dSq = dx * dx + dy * dy + dz * dz
                        if (dSq < 1e-10f) continue
                        val dist = sqrt(dSq)
                        val invD = 1f / dist
                        val k = adjStiff[aIdx]
                        val rl = adjRest[aIdx]
                        val gScale = k * (dist - rl) * invD
                        gx += dx * gScale; gy += dy * gScale; gz += dz * gScale
                        val nx = dx * invD; val ny = dy * invD; val nz = dz * invD
                        val perp = max(0f, 1f - rl * invD)
                        val kDiag = k * perp
                        val kOuter = k * (1f - perp)
                        h00 += kDiag + kOuter * nx * nx
                        h01 += kOuter * nx * ny
                        h02 += kOuter * nx * nz
                        h11 += kDiag + kOuter * ny * ny
                        h12 += kOuter * ny * nz
                        h22 += kDiag + kOuter * nz * nz
                    }

                    val c00 = h11 * h22 - h12 * h12
                    val c01 = -(h01 * h22 - h12 * h02)
                    val c02 = h01 * h12 - h11 * h02
                    val c11 = h00 * h22 - h02 * h02
                    val c12 = -(h00 * h12 - h01 * h02)
                    val c22 = h00 * h11 - h01 * h01
                    val det = h00 * c00 + h01 * c01 + h02 * c02
                    var dpx: Float; var dpy: Float; var dpz: Float
                    if (!det.isFinite() || abs(det) < 1e-10f) {
                        dpx = -gx / max(h00, 1e-6f); dpy = -gy / max(h11, 1e-6f); dpz = -gz / max(h22, 1e-6f)
                    } else {
                        val invDet = -1f / det
                        dpx = (c00 * gx + c01 * gy + c02 * gz) * invDet
                        dpy = (c01 * gx + c11 * gy + c12 * gz) * invDet
                        dpz = (c02 * gx + c12 * gy + c22 * gz) * invDet
                    }
                    val dpLen = sqrt(dpx * dpx + dpy * dpy + dpz * dpz)
                    if (dpLen > 0.14f) { val s = 0.14f / dpLen; dpx *= s; dpy *= s; dpz *= s }

                    var candX = xi + dpx; var candY = yi + dpy; var candZ = zi + dpz
                    val md = maxDistances[i]
                    if (md > 1e-5f && md < 100f) {
                        val fx = candX - restTargets[o]; val fy = candY - restTargets[o + 1]; val fz = candZ - restTargets[o + 2]
                        val fLen = sqrt(fx * fx + fy * fy + fz * fz)
                        if (fLen > md) {
                            val s = md / fLen
                            candX = restTargets[o] + fx * s; candY = restTargets[o + 1] + fy * s; candZ = restTargets[o + 2] + fz * s
                        }
                    }

                    applyPerIterationCcdFilter(
                        xi, yi, zi, candX, candY, candZ,
                        capsuleCount, capsuleData, safeThick, groundY, 0.35f, ccdFilterEnabled,
                        innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                        tmpClosest, tmpOut, ccdCounter
                    )
                    xVbdOut[o] = tmpOut[0]; xVbdOut[o + 1] = tmpOut[1]; xVbdOut[o + 2] = tmpOut[2]
                }

                // Residual G_k = F(X_k) - X_k
                val gk = histG[curSlot]
                val xk = histX[curSlot]
                for (k in 0 until N3) gk[k] = xVbdOut[k] - xk[k]

                var accepted = false
                if (andersonAccelEnabled && histCount >= 1) {
                    val mk = min(histCount, andersonM)
                    for (j in 0 until mk) {
                        val prevSlot = (histCount - 1 - j) % (andersonM + 1)
                        val px = histX[prevSlot]; val pg = histG[prevSlot]
                        val dxArr = dXBuf[j]; val dgArr = dGBuf[j]
                        for (k in 0 until N3) {
                            dxArr[k] = xk[k] - px[k]
                            dgArr[k] = gk[k] - pg[k]
                        }
                    }
                    val A = Array(3) { FloatArray(3) }
                    val rhs = FloatArray(3)
                    for (a in 0 until mk) {
                        var dotR = 0f
                        val dga = dGBuf[a]
                        for (k in 0 until N3) dotR += dga[k] * gk[k]
                        rhs[a] = dotR
                        for (b in a until mk) {
                            var dotAB = 0f
                            val dgb = dGBuf[b]
                            for (k in 0 until N3) dotAB += dga[k] * dgb[k]
                            A[a][b] = dotAB
                            A[b][a] = dotAB
                        }
                        A[a][a] += 1e-7f * (1f + abs(A[a][a]))
                    }
                    val gamma = FloatArray(3)
                    if (solveSmallSpd(mk, A, rhs, gamma)) {
                        System.arraycopy(xVbdOut, 0, xAccCand, 0, N3)
                        var safe = true
                        for (j in 0 until mk) {
                            if (!gamma[j].isFinite() || abs(gamma[j]) > 8f) { safe = false; break }
                            val w = -0.90f * gamma[j]
                            val dxArr = dXBuf[j]; val dgArr = dGBuf[j]
                            for (k in 0 until N3) xAccCand[k] += w * (dxArr[k] + dgArr[k])
                        }
                        if (safe) {
                            for (i in 0 until N) {
                                val o = i * 3
                                if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) {
                                    xAccCand[o] = restTargets[o]; xAccCand[o + 1] = restTargets[o + 1]; xAccCand[o + 2] = restTargets[o + 2]
                                    continue
                                }
                                var cX = xAccCand[o]; var cY = xAccCand[o + 1]; var cZ = xAccCand[o + 2]
                                val md = maxDistances[i]
                                if (md > 1e-5f && md < 100f) {
                                    val fx = cX - restTargets[o]; val fy = cY - restTargets[o + 1]; val fz = cZ - restTargets[o + 2]
                                    val fLen = sqrt(fx * fx + fy * fy + fz * fz)
                                    if (fLen > md) {
                                        val s = md / fLen
                                        cX = restTargets[o] + fx * s; cY = restTargets[o + 1] + fy * s; cZ = restTargets[o + 2] + fz * s
                                    }
                                }
                                applyPerIterationCcdFilter(
                                    xVbdOut[o], xVbdOut[o + 1], xVbdOut[o + 2], cX, cY, cZ,
                                    capsuleCount, capsuleData, safeThick, groundY, 0.35f, ccdFilterEnabled,
                                    innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                                    tmpClosest, tmpOut, IntArray(1)
                                )
                                xAccCand[o] = tmpOut[0]; xAccCand[o + 1] = tmpOut[1]; xAccCand[o + 2] = tmpOut[2]
                            }
                            val eVbd = computeEnergy(
                                N, xVbdOut, yInertial, maxDistances, invMass, invH2,
                                edgeCount, edgeIndices, edgeRestLengths, edgeActive, kStretch,
                                bendCount, bendIndices, bendRestLengths, kBend,
                                seamCount, seamIndices, seamTargetRest, kSeam,
                                softBraceCount, softBraceIndices, softBraceRestLengths, kBrace
                            )
                            val eAcc = computeEnergy(
                                N, xAccCand, yInertial, maxDistances, invMass, invH2,
                                edgeCount, edgeIndices, edgeRestLengths, edgeActive, kStretch,
                                bendCount, bendIndices, bendRestLengths, kBend,
                                seamCount, seamIndices, seamTargetRest, kSeam,
                                softBraceCount, softBraceIndices, softBraceRestLengths, kBrace
                            )
                            if (eAcc.isFinite() && eAcc <= eVbd) {
                                System.arraycopy(xAccCand, 0, positions, 0, N3)
                                accepted = true
                                andersonAccepted++
                            } else {
                                andersonRejected++
                            }
                        }
                    }
                }
                if (!accepted) {
                    System.arraycopy(xVbdOut, 0, positions, 0, N3)
                }

                // Spatial-Hash Self-Collision
                val runSelfCol = selfCollisionEnabled && N >= 2 &&
                    (iter == targetIters - 1 || (targetIters >= 10 && iter == targetIters / 2))
                if (runSelfCol) {
                    val minSelf = safeThick * 2f
                    val minSelfSq = minSelf * minSelf
                    val invSelfCell = 1f / max(minSelf, 0.014f)
                    buildSpatialHash(positions, N, invSelfCell, selfHead, selfNext)
                    for (i in 0 until N) {
                        if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                        val io = i * 3
                        val cx = floor(positions[io] * invSelfCell).toInt()
                        val cy = floor(positions[io + 1] * invSelfCell).toInt()
                        val cz = floor(positions[io + 2] * invSelfCell).toInt()
                        for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                            var j = selfHead[hashCell(cx + dx, cy + dy, cz + dz)]
                            while (j != -1) {
                                if (j > i) {
                                    val jo = j * 3
                                    val ddx = positions[io] - positions[jo]
                                    val ddy = positions[io + 1] - positions[jo + 1]
                                    val ddz = positions[io + 2] - positions[jo + 2]
                                    val dSq = ddx * ddx + ddy * ddy + ddz * ddz
                                    if (dSq < minSelfSq && dSq > 1e-10f) {
                                        var connected = false
                                        for (aIdx in adjOff[i] until adjOff[i + 1]) {
                                            if (adjOther[aIdx] == j) { connected = true; break }
                                        }
                                        if (!connected) {
                                            val d = sqrt(dSq)
                                            val sc = ((minSelf - d) * 0.45f) / d
                                            val jPin = maxDistances[j] <= 1e-5f || invMass[j] <= 1e-6f
                                            if (jPin) {
                                                positions[io] += ddx * sc * 2f
                                                positions[io + 1] += ddy * sc * 2f
                                                positions[io + 2] += ddz * sc * 2f
                                            } else {
                                                positions[io] += ddx * sc; positions[io + 1] += ddy * sc; positions[io + 2] += ddz * sc
                                                positions[jo] -= ddx * sc; positions[jo + 1] -= ddy * sc; positions[jo + 2] -= ddz * sc
                                            }
                                        }
                                    }
                                }
                                j = selfNext[j]
                            }
                        }
                    }
                    for (i in 0 until N) {
                        if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                        val o = i * 3
                        applyPerIterationCcdFilter(
                            xSubStart[o], xSubStart[o + 1], xSubStart[o + 2],
                            positions[o], positions[o + 1], positions[o + 2],
                            capsuleCount, capsuleData, safeThick, groundY, 0.35f, ccdFilterEnabled,
                            innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                            tmpClosest, tmpOut, IntArray(1)
                        )
                        positions[o] = tmpOut[0]; positions[o + 1] = tmpOut[1]; positions[o + 2] = tmpOut[2]
                    }
                }

                histCount++
                itersThisSub++
            }
            usedIters = max(usedIters, itersThisSub)

            // Plasticity yield permanent rest-length adaptation
            if (plasticity > 1e-4f) {
                val pVal = plasticity.coerceIn(0f, 1f)
                val yieldThresh = (0.32f * (1f - pVal) + 0.015f).coerceIn(0.015f, 0.32f)
                val adaptRate = (pVal * 0.65f).coerceIn(0.05f, 0.85f)
                fun yieldSprings(cnt: Int, idx: IntArray, rest: FloatArray, orig: FloatArray, act: ByteArray?) {
                    for (e in 0 until cnt) {
                        if (act != null && act[e].toInt() == 0) continue
                        val a = idx[e * 2]; val b = idx[e * 2 + 1]
                        if (a !in 0 until N || b !in 0 until N) continue
                        val oa = a * 3; val ob = b * 3
                        val dx = positions[oa] - positions[ob]
                        val dy = positions[oa + 1] - positions[ob + 1]
                        val dz = positions[oa + 2] - positions[ob + 2]
                        val dist = sqrt(dx * dx + dy * dy + dz * dz)
                        val curRest = max(rest[e], 1e-4f)
                        val strain = (dist - curRest) / curRest
                        if (abs(strain) > yieldThresh) {
                            val excess = if (strain > 0f) strain - yieldThresh else strain + yieldThresh
                            val origL = if (e < orig.size && orig[e] > 1e-4f) orig[e] else curRest
                            rest[e] = (curRest + excess * curRest * adaptRate).coerceIn(origL * 0.45f, origL * 1.65f)
                        }
                    }
                }
                yieldSprings(edgeCount, edgeIndices, edgeRestLengths, edgeOrigRestLengths, edgeActive)
                yieldSprings(softBraceCount, softBraceIndices, softBraceRestLengths, softBraceOrigRestLengths, null)
            }

            if (tearThreshold >= 1.02f && edgeCount > 0) {
                for (e in 0 until edgeCount) {
                    if (edgeActive[e].toInt() == 0) continue
                    val oa = edgeIndices[e * 2] * 3; val ob = edgeIndices[e * 2 + 1] * 3
                    val dx = positions[oa] - positions[ob]
                    val dy = positions[oa + 1] - positions[ob + 1]
                    val dz = positions[oa + 2] - positions[ob + 2]
                    if (sqrt(dx * dx + dy * dy + dz * dz) > max(edgeRestLengths[e], 1e-4f) * tearThreshold) {
                        edgeActive[e] = 0
                        newlyTorn++
                    }
                }
            }
        }

        val finalEnergy = computeEnergy(
            N, positions, yInertial, maxDistances, invMass, invH2,
            edgeCount, edgeIndices, edgeRestLengths, edgeActive, kStretch,
            bendCount, bendIndices, bendRestLengths, kBend,
            seamCount, seamIndices, seamTargetRest, kSeam,
            softBraceCount, softBraceIndices, softBraceRestLengths, kBrace
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        return ClothV2StepStats(
            newlyTornEdges = newlyTorn,
            usedIterations = usedIters,
            andersonAccepted = andersonAccepted,
            andersonRejected = andersonRejected,
            ccdTruncations = ccdCounter[0],
            initialEnergy = initialEnergy,
            finalEnergy = finalEnergy,
            stepTimeMs = elapsedMs
        )
    }

    fun countCapsulePenetrations(
        vertexCount: Int,
        positions: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        collisionThickness: Float,
        tolerance: Float = 1e-4f
    ): Int {
        if (vertexCount <= 0 || capsuleCount <= 0) return 0
        val tmp = FloatArray(3)
        var pen = 0
        for (i in 0 until vertexCount) {
            val o = i * 3
            val px = positions[o]; val py = positions[o + 1]; val pz = positions[o + 2]
            for (c in 0 until capsuleCount) {
                val cb = c * 7
                val minD = capsuleData[cb + 6].coerceAtLeast(0.01f) + collisionThickness - tolerance
                closestOnSeg(px, py, pz, capsuleData[cb], capsuleData[cb + 1], capsuleData[cb + 2], capsuleData[cb + 3], capsuleData[cb + 4], capsuleData[cb + 5], tmp)
                val dx = px - tmp[0]; val dy = py - tmp[1]; val dz = pz - tmp[2]
                if (dx * dx + dy * dy + dz * dz < minD * minD) {
                    pen++
                    break
                }
            }
        }
        return pen
    }

    fun countInterLayerPenetrations(
        outerVertCount: Int,
        outerPositions: FloatArray,
        innerVertCount: Int,
        innerPositions: FloatArray,
        innerNormals: FloatArray,
        layerSeparation: Float,
        tolerance: Float = 1e-4f
    ): Int {
        if (outerVertCount <= 0 || innerVertCount <= 0) return 0
        val searchR = layerSeparation * 4.0f
        val searchRSq = searchR * searchR
        var pen = 0
        for (i in 0 until outerVertCount) {
            val o = i * 3
            val px = outerPositions[o]; val py = outerPositions[o + 1]; val pz = outerPositions[o + 2]
            var bestIdx = -1
            var bestSq = searchRSq
            for (j in 0 until innerVertCount) {
                val jo = j * 3
                val dx = px - innerPositions[jo]; val dy = py - innerPositions[jo + 1]; val dz = pz - innerPositions[jo + 2]
                val dSq = dx * dx + dy * dy + dz * dz
                if (dSq < bestSq) { bestSq = dSq; bestIdx = j }
            }
            if (bestIdx >= 0) {
                val io = bestIdx * 3
                val inx = innerNormals[io]; val iny = innerNormals[io + 1]; val inz = innerNormals[io + 2]
                val nLen = sqrt(inx * inx + iny * iny + inz * inz)
                if (nLen > 1e-5f) {
                    val signedD = ((px - innerPositions[io]) * inx + (py - innerPositions[io + 1]) * iny + (pz - innerPositions[io + 2]) * inz) / nLen
                    if (signedD < layerSeparation - tolerance) pen++
                }
            }
        }
        return pen
    }
}
