package com.example.engine.physics

import androidx.annotation.Keep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * JNI bridge to native C++17 `cloth_vbd_dat.cpp` & `physics_chain.cpp` (`libdraftrig_native.so`),
 * with exact deterministic pure-Kotlin mirrors for host JVM Robolectric unit tests.
 */
object CharacterClothNativeBridge {

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

    val isNativeAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeStepVbdDatCloth(
        vertexCount: Int,
        positions: FloatArray,
        prevPositions: FloatArray,
        restTargets: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        edgeCount: Int,
        edgeIndices: IntArray,
        edgeRestLengths: FloatArray,
        edgeActive: ByteArray,
        bendCount: Int,
        bendIndices: IntArray,
        bendRestLengths: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        innerLayerVertCount: Int,
        innerLayerPos: FloatArray,
        innerLayerNorm: FloatArray,
        dt: Float,
        subSteps: Int,
        vbdIterations: Int,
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
        layerSeparation: Float
    ): Int

    @JvmStatic
    private external fun nativeStepPhysicsChain(
        boneCount: Int,
        parentWorldMat16: FloatArray,
        rootWorldPos3: FloatArray,
        boneLengths: FloatArray,
        restLocalDirs: FloatArray,
        tipPositions: FloatArray,
        prevTipPositions: FloatArray,
        outEulerDeg: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        dt: Float,
        swingLimitDeg: Float,
        twistLimitDeg: Float,
        rootMass: Float,
        tipMass: Float,
        damping: Float,
        returnStrength: Float,
        gravityY: Float,
        windX: Float,
        windY: Float,
        windZ: Float,
        groundY: Float
    ): Boolean

    @Keep
    @JvmStatic
    private external fun nativeStepClothV2(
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
        plasticity: Float,
        outStats4: IntArray
    ): Int

    /**
     * Steps VBD + Chebyshev + DAT penetration-free cloth simulation.
     * Returns the count of newly torn edges during this step (`>= 0`).
     */
    fun stepVbdDatCloth(
        vertexCount: Int,
        positions: FloatArray,
        prevPositions: FloatArray,
        restTargets: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        edgeCount: Int,
        edgeIndices: IntArray,
        edgeRestLengths: FloatArray,
        edgeActive: ByteArray,
        bendCount: Int,
        bendIndices: IntArray,
        bendRestLengths: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        innerLayerVertCount: Int,
        innerLayerPos: FloatArray,
        innerLayerNorm: FloatArray,
        dt: Float,
        subSteps: Int,
        vbdIterations: Int,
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
        layerSeparation: Float
    ): Int {
        if (vertexCount <= 0) return 0
        if (isNativeAvailable) {
            val res = runCatching {
                nativeStepVbdDatCloth(
                    vertexCount, positions, prevPositions, restTargets, maxDistances, invMass,
                    edgeCount, edgeIndices, edgeRestLengths, edgeActive,
                    bendCount, bendIndices, bendRestLengths,
                    capsuleCount, capsuleData,
                    innerLayerVertCount, innerLayerPos, innerLayerNorm,
                    dt, subSteps, vbdIterations, stretchStiffness, bendStiffness, damping,
                    gravityY, windX, windY, windZ, collisionThickness, groundY,
                    selfCollisionEnabled, tearThreshold, layerSeparation
                )
            }.getOrDefault(-1)
            if (res >= 0) return res
        }
        return stepVbdDatClothKotlin(
            vertexCount, positions, prevPositions, restTargets, maxDistances, invMass,
            edgeCount, edgeIndices, edgeRestLengths, edgeActive,
            bendCount, bendIndices, bendRestLengths,
            capsuleCount, capsuleData,
            innerLayerVertCount, innerLayerPos, innerLayerNorm,
            dt, subSteps, vbdIterations, stretchStiffness, bendStiffness, damping,
            gravityY, windX, windY, windZ, collisionThickness, groundY,
            selfCollisionEnabled, tearThreshold, layerSeparation
        )
    }

    /**
     * Computes motion-aware adaptive iteration count in `[minIters, maxIters]` (`5..20`).
     */
    fun computeAdaptiveIterations(
        adaptiveEnabled: Boolean,
        minIters: Int,
        maxIters: Int,
        linearSpeed: Float,
        angularSpeed: Float
    ): Int = ClothV2KotlinFallback.computeAdaptiveIterations(
        adaptiveEnabled, minIters, maxIters, linearSpeed, angularSpeed
    )

    /**
     * Steps Zero-Clip Cloth & Soft-Body Engine V2 (Per-Iteration CCD + Safeguarded Anderson-VBD +
     * Motion-Aware Adaptive Iterations + 2-Layer Barrier + Seam Stitching + Soft-Body Plasticity).
     */
    fun stepClothV2(
        vertexCount: Int,
        positions: FloatArray,
        prevPositions: FloatArray,
        restTargets: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        edgeCount: Int,
        edgeIndices: IntArray,
        edgeRestLengths: FloatArray,
        edgeOrigRestLengths: FloatArray = edgeRestLengths,
        edgeActive: ByteArray,
        bendCount: Int,
        bendIndices: IntArray,
        bendRestLengths: FloatArray,
        seamCount: Int = 0,
        seamIndices: IntArray = IntArray(0),
        seamInitRestLengths: FloatArray = FloatArray(0),
        softBraceCount: Int = 0,
        softBraceIndices: IntArray = IntArray(0),
        softBraceRestLengths: FloatArray = FloatArray(0),
        softBraceOrigRestLengths: FloatArray = softBraceRestLengths,
        capsuleCount: Int = 0,
        capsuleData: FloatArray = FloatArray(0),
        innerLayerVertCount: Int = 0,
        innerLayerPos: FloatArray = FloatArray(0),
        innerLayerNorm: FloatArray = FloatArray(0),
        dt: Float = 1f / 60f,
        subSteps: Int = 2,
        ccdFilterEnabled: Boolean = true,
        andersonAccelEnabled: Boolean = true,
        adaptiveItersEnabled: Boolean = true,
        minIters: Int = 5,
        maxIters: Int = 20,
        motionLinearSpeed: Float = 0f,
        motionAngularSpeed: Float = 0f,
        frameBudgetMs: Float = 0f,
        stretchStiffness: Float = 3800f,
        bendStiffness: Float = 65f,
        damping: Float = 0.18f,
        gravityY: Float = -9.81f,
        windX: Float = 0f,
        windY: Float = 0f,
        windZ: Float = 0f,
        collisionThickness: Float = 0.012f,
        groundY: Float = 0f,
        selfCollisionEnabled: Boolean = true,
        tearThreshold: Float = 0f,
        garmentLayer: Int = 0,
        layerSeparation: Float = 0.015f,
        seamProgress: Float = 0f,
        softBodyStiffness: Float = 0f,
        plasticity: Float = 0f
    ): ClothV2StepStats {
        if (vertexCount <= 0) return ClothV2StepStats()
        if (isNativeAvailable) {
            val stats4 = IntArray(4)
            val torn = runCatching {
                nativeStepClothV2(
                    vertexCount, positions, prevPositions, restTargets, maxDistances, invMass,
                    edgeCount, edgeIndices, edgeRestLengths, edgeOrigRestLengths, edgeActive,
                    bendCount, bendIndices, bendRestLengths,
                    seamCount, seamIndices, seamInitRestLengths,
                    softBraceCount, softBraceIndices, softBraceRestLengths, softBraceOrigRestLengths,
                    capsuleCount, capsuleData,
                    innerLayerVertCount, innerLayerPos, innerLayerNorm,
                    dt, subSteps, ccdFilterEnabled, andersonAccelEnabled, adaptiveItersEnabled,
                    minIters, maxIters, motionLinearSpeed, motionAngularSpeed, frameBudgetMs,
                    stretchStiffness, bendStiffness, damping, gravityY,
                    windX, windY, windZ, collisionThickness, groundY,
                    selfCollisionEnabled, tearThreshold, garmentLayer, layerSeparation,
                    seamProgress, softBodyStiffness, plasticity, stats4
                )
            }.getOrDefault(-1)
            if (torn >= 0) {
                return ClothV2StepStats(
                    newlyTornEdges = torn,
                    usedIterations = stats4[0],
                    andersonAccepted = stats4[1],
                    ccdTruncations = stats4[2],
                    stepTimeMs = stats4[3] / 1000.0
                )
            }
        }
        return ClothV2KotlinFallback.stepClothV2Kotlin(
            vertexCount, positions, prevPositions, restTargets, maxDistances, invMass,
            edgeCount, edgeIndices, edgeRestLengths, edgeOrigRestLengths, edgeActive,
            bendCount, bendIndices, bendRestLengths,
            seamCount, seamIndices, seamInitRestLengths,
            softBraceCount, softBraceIndices, softBraceRestLengths, softBraceOrigRestLengths,
            capsuleCount, capsuleData,
            innerLayerVertCount, innerLayerPos, innerLayerNorm,
            dt, subSteps, ccdFilterEnabled, andersonAccelEnabled, adaptiveItersEnabled,
            minIters, maxIters, motionLinearSpeed, motionAngularSpeed, frameBudgetMs,
            stretchStiffness, bendStiffness, damping, gravityY,
            windX, windY, windZ, collisionThickness, groundY,
            selfCollisionEnabled, tearThreshold, garmentLayer, layerSeparation,
            seamProgress, softBodyStiffness, plasticity
        )
    }

    fun countCapsulePenetrations(
        vertexCount: Int,
        positions: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        collisionThickness: Float,
        tolerance: Float = 1e-4f
    ): Int = ClothV2KotlinFallback.countCapsulePenetrations(
        vertexCount, positions, capsuleCount, capsuleData, collisionThickness, tolerance
    )

    fun countInterLayerPenetrations(
        outerVertCount: Int,
        outerPositions: FloatArray,
        innerVertCount: Int,
        innerPositions: FloatArray,
        innerNormals: FloatArray,
        layerSeparation: Float,
        tolerance: Float = 1e-4f
    ): Int = ClothV2KotlinFallback.countInterLayerPenetrations(
        outerVertCount, outerPositions, innerVertCount, innerPositions, innerNormals, layerSeparation, tolerance
    )

    /**
     * Steps a dynamic helper bone chain with Swing/Twist cone limits, root-to-tip mass taper,
     * damping, return strength, and Skeleton Capsule Body Colliders.
     */
    fun stepPhysicsChain(
        boneCount: Int,
        parentWorldMat16: FloatArray,
        rootWorldPos3: FloatArray,
        boneLengths: FloatArray,
        restLocalDirs: FloatArray,
        tipPositions: FloatArray,
        prevTipPositions: FloatArray,
        outEulerDeg: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        dt: Float,
        swingLimitDeg: Float,
        twistLimitDeg: Float,
        rootMass: Float,
        tipMass: Float,
        damping: Float,
        returnStrength: Float,
        gravityY: Float,
        windX: Float,
        windY: Float,
        windZ: Float,
        groundY: Float
    ): Boolean {
        if (boneCount <= 0) return false
        if (isNativeAvailable) {
            val ok = runCatching {
                nativeStepPhysicsChain(
                    boneCount, parentWorldMat16, rootWorldPos3, boneLengths, restLocalDirs,
                    tipPositions, prevTipPositions, outEulerDeg,
                    capsuleCount, capsuleData, dt, swingLimitDeg, twistLimitDeg,
                    rootMass, tipMass, damping, returnStrength, gravityY,
                    windX, windY, windZ, groundY
                )
            }.getOrDefault(false)
            if (ok) return true
        }
        return stepPhysicsChainKotlin(
            boneCount, parentWorldMat16, rootWorldPos3, boneLengths, restLocalDirs,
            tipPositions, prevTipPositions, outEulerDeg,
            capsuleCount, capsuleData, dt, swingLimitDeg, twistLimitDeg,
            rootMass, tipMass, damping, returnStrength, gravityY,
            windX, windY, windZ, groundY
        )
    }

    // -------------------------------------------------------------------------
    // Exact Pure-Kotlin VBD + Chebyshev + DAT Mirror (used on JVM/Robolectric)
    // -------------------------------------------------------------------------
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

    private fun applyDatFilterKotlin(
        sx: Float, sy: Float, sz: Float,
        cxIn: Float, cyIn: Float, czIn: Float,
        capsuleCount: Int,
        capsuleData: FloatArray,
        thickness: Float,
        groundY: Float,
        innerCount: Int,
        innerPos: FloatArray,
        innerNorm: FloatArray,
        innerHead: IntArray?,
        innerNext: IntArray?,
        invInnerCell: Float,
        layerSep: Float,
        tmpClosest: FloatArray,
        out3: FloatArray
    ) {
        var px = cxIn; var py = cyIn; var pz = czIn

        for (pass in 0 until 2) {
            for (c in 0 until capsuleCount) {
                val cb = c * 7
                val ax = capsuleData[cb]; val ay = capsuleData[cb + 1]; val az = capsuleData[cb + 2]
                val bx = capsuleData[cb + 3]; val by = capsuleData[cb + 4]; val bz = capsuleData[cb + 5]
                val minR = capsuleData[cb + 6].coerceAtLeast(0.01f) + thickness
                val minRSq = minR * minR

                closestOnSeg(px, py, pz, ax, ay, az, bx, by, bz, tmpClosest)
                var dx = px - tmpClosest[0]; var dy = py - tmpClosest[1]; var dz = pz - tmpClosest[2]
                var dSq = dx * dx + dy * dy + dz * dz
                if (dSq < minRSq) {
                    if (pass == 0) {
                        closestOnSeg(sx, sy, sz, ax, ay, az, bx, by, bz, tmpClosest)
                        val sdx = sx - tmpClosest[0]; val sdy = sy - tmpClosest[1]; val sdz = sz - tmpClosest[2]
                        if (sdx * sdx + sdy * sdy + sdz * sdz >= minRSq) {
                            var lo = 0f; var hi = 1f
                            for (bis in 0 until 4) {
                                val mid = 0.5f * (lo + hi)
                                val mx = sx + (px - sx) * mid
                                val my = sy + (py - sy) * mid
                                val mz = sz + (pz - sz) * mid
                                closestOnSeg(mx, my, mz, ax, ay, az, bx, by, bz, tmpClosest)
                                val pdx = mx - tmpClosest[0]; val pdy = my - tmpClosest[1]; val pdz = mz - tmpClosest[2]
                                if (pdx * pdx + pdy * pdy + pdz * pdz < minRSq) hi = mid else lo = mid
                            }
                            val contactX = sx + (px - sx) * lo
                            val contactY = sy + (py - sy) * lo
                            val contactZ = sz + (pz - sz) * lo
                            closestOnSeg(contactX, contactY, contactZ, ax, ay, az, bx, by, bz, tmpClosest)
                            val nx = contactX - tmpClosest[0]; val ny = contactY - tmpClosest[1]; val nz = contactZ - tmpClosest[2]
                            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                            if (nLen > 1e-6f) {
                                val unx = nx / nLen; val uny = ny / nLen; val unz = nz / nLen
                                val remX = px - contactX; val remY = py - contactY; val remZ = pz - contactZ
                                val vn = remX * unx + remY * uny + remZ * unz
                                px = contactX + (remX - unx * vn) * 0.65f
                                py = contactY + (remY - uny * vn) * 0.65f
                                pz = contactZ + (remZ - unz * vn) * 0.65f
                            } else {
                                px = contactX; py = contactY; pz = contactZ
                            }
                            closestOnSeg(px, py, pz, ax, ay, az, bx, by, bz, tmpClosest)
                            dx = px - tmpClosest[0]; dy = py - tmpClosest[1]; dz = pz - tmpClosest[2]
                            dSq = dx * dx + dy * dy + dz * dz
                        }
                    }
                    if (dSq < minRSq) {
                        val d = sqrt(max(0f, dSq))
                        val invD = if (d > 1e-6f) 1f / d else 0f
                        val nx = if (d > 1e-6f) dx * invD else 0f
                        val ny = if (d > 1e-6f) dy * invD else 1f
                        val nz = if (d > 1e-6f) dz * invD else 0f
                        px = tmpClosest[0] + nx * (minR + 1e-4f)
                        py = tmpClosest[1] + ny * (minR + 1e-4f)
                        pz = tmpClosest[2] + nz * (minR + 1e-4f)
                    }
                }
            }
        }

        // Multi-Layer Inner Garment Shell Anti-Penetration
        if (innerCount > 0 && innerHead != null && innerNext != null && layerSep > 1e-4f) {
            val cellX = floor(px * invInnerCell).toInt()
            val cellY = floor(py * invInnerCell).toInt()
            val cellZ = floor(pz * invInnerCell).toInt()
            val searchR = layerSep * 3.0f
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
                    val signedD = (px - innerPos[io]) * ux + (py - innerPos[io + 1]) * uy + (pz - innerPos[io + 2]) * uz
                    if (signedD < layerSep && signedD > -layerSep * 2.5f) {
                        val push = layerSep - signedD
                        px += ux * push; py += uy * push; pz += uz * push
                    }
                }
            }
        }

        val minY = groundY + thickness
        if (py < minY) py = minY

        if (px.isFinite() && py.isFinite() && pz.isFinite()) {
            out3[0] = px; out3[1] = py; out3[2] = pz
        } else {
            out3[0] = sx; out3[1] = sy; out3[2] = sz
        }
    }

    internal fun stepVbdDatClothKotlin(
        vertexCount: Int,
        positions: FloatArray,
        prevPositions: FloatArray,
        restTargets: FloatArray,
        maxDistances: FloatArray,
        invMass: FloatArray,
        edgeCount: Int,
        edgeIndices: IntArray,
        edgeRestLengths: FloatArray,
        edgeActive: ByteArray,
        bendCount: Int,
        bendIndices: IntArray,
        bendRestLengths: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        innerLayerVertCount: Int,
        innerLayerPos: FloatArray,
        innerLayerNorm: FloatArray,
        dt: Float,
        subSteps: Int,
        vbdIterations: Int,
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
        layerSeparation: Float
    ): Int {
        // Build CSR adjacency
        val adjCount = IntArray(vertexCount)
        for (e in 0 until edgeCount) {
            if (edgeActive[e].toInt() == 0) continue
            val a = edgeIndices[e * 2]; val b = edgeIndices[e * 2 + 1]
            if (a in 0 until vertexCount && b in 0 until vertexCount && a != b) {
                adjCount[a]++; adjCount[b]++
            }
        }
        for (bi in 0 until bendCount) {
            val a = bendIndices[bi * 2]; val b = bendIndices[bi * 2 + 1]
            if (a in 0 until vertexCount && b in 0 until vertexCount && a != b) {
                adjCount[a]++; adjCount[b]++
            }
        }
        val adjOff = IntArray(vertexCount + 1)
        for (i in 0 until vertexCount) adjOff[i + 1] = adjOff[i] + adjCount[i]
        val totalAdj = adjOff[vertexCount]
        val adjOther = IntArray(totalAdj)
        val adjRest = FloatArray(totalAdj)
        val adjStiff = FloatArray(totalAdj)
        val adjEdgeId = IntArray(totalAdj)
        val cursor = adjOff.copyOf()

        val kStretch = stretchStiffness.coerceIn(10f, 50000f)
        val kBend = bendStiffness.coerceIn(0.5f, 5000f)

        for (e in 0 until edgeCount) {
            if (edgeActive[e].toInt() == 0) continue
            val a = edgeIndices[e * 2]; val b = edgeIndices[e * 2 + 1]
            if (a in 0 until vertexCount && b in 0 until vertexCount && a != b) {
                val rl = edgeRestLengths[e].coerceAtLeast(1e-4f)
                val pa = cursor[a]++; adjOther[pa] = b; adjRest[pa] = rl; adjStiff[pa] = kStretch; adjEdgeId[pa] = e
                val pb = cursor[b]++; adjOther[pb] = a; adjRest[pb] = rl; adjStiff[pb] = kStretch; adjEdgeId[pb] = e
            }
        }
        for (bi in 0 until bendCount) {
            val a = bendIndices[bi * 2]; val b = bendIndices[bi * 2 + 1]
            if (a in 0 until vertexCount && b in 0 until vertexCount && a != b) {
                val rl = bendRestLengths[bi].coerceAtLeast(1e-4f)
                val pa = cursor[a]++; adjOther[pa] = b; adjRest[pa] = rl; adjStiff[pa] = kBend; adjEdgeId[pa] = -1
                val pb = cursor[b]++; adjOther[pb] = a; adjRest[pb] = rl; adjStiff[pb] = kBend; adjEdgeId[pb] = -1
            }
        }

        val safeSubSteps = subSteps.coerceIn(1, 6)
        val safeVbdIters = vbdIterations.coerceIn(1, 8)
        val safeDt = dt.coerceIn(1f / 240f, 1f / 15f)
        val h = safeDt / safeSubSteps.toFloat()
        val h2 = h * h
        val invH2 = 1f / max(h2, 1e-8f)
        val safeDamp = damping.coerceIn(0.01f, 0.95f)
        val velDecay = (1f - safeDamp * h * 6f).coerceIn(0.72f, 0.996f)
        val safeThick = collisionThickness.coerceIn(0.004f, 0.06f)
        val safeLayerSep = layerSeparation.coerceIn(0.004f, 0.06f)
        val invInnerCell = 1f / max(safeLayerSep * 3f, 0.02f)

        var innerHead: IntArray? = null
        var innerNext: IntArray? = null
        if (innerLayerVertCount > 0 && innerLayerPos.size >= innerLayerVertCount * 3) {
            innerHead = IntArray(HASH_BUCKETS)
            innerNext = IntArray(innerLayerVertCount)
            buildSpatialHash(innerLayerPos, innerLayerVertCount, invInnerCell, innerHead, innerNext)
        }

        val yInertial = FloatArray(vertexCount * 3)
        val xIterPrev = FloatArray(vertexCount * 3)
        val xSubStart = FloatArray(vertexCount * 3)
        val selfHead = IntArray(HASH_BUCKETS)
        val selfNext = IntArray(vertexCount)
        val tmpClosest = FloatArray(3)
        val tmpOut = FloatArray(3)
        var newlyTorn = 0

        for (sub in 0 until safeSubSteps) {
            for (i in 0 until vertexCount) {
                val o = i * 3
                val px = positions[o]; val py = positions[o + 1]; val pz = positions[o + 2]
                xSubStart[o] = px; xSubStart[o + 1] = py; xSubStart[o + 2] = pz
                if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) {
                    val tx = restTargets[o]; val ty = restTargets[o + 1]; val tz = restTargets[o + 2]
                    positions[o] = tx; positions[o + 1] = ty; positions[o + 2] = tz
                    prevPositions[o] = tx; prevPositions[o + 1] = ty; prevPositions[o + 2] = tz
                    yInertial[o] = tx; yInertial[o + 1] = ty; yInertial[o + 2] = tz
                    xIterPrev[o] = tx; xIterPrev[o + 1] = ty; xIterPrev[o + 2] = tz
                    continue
                }
                var vx = (px - prevPositions[o]) * (velDecay / h)
                var vy = (py - prevPositions[o + 1]) * (velDecay / h)
                var vz = (pz - prevPositions[o + 2]) * (velDecay / h)
                val vLen = sqrt(vx * vx + vy * vy + vz * vz)
                if (vLen > 16f) {
                    val s = 16f / vLen; vx *= s; vy *= s; vz *= s
                }
                val flutter = 1f + 0.25f * sin(px * 4.5f + py * 3.2f + sub * 1.1f)
                val ax = windX * flutter * invMass[i] * 0.35f
                val ay = gravityY + windY * flutter * invMass[i] * 0.35f
                val az = windZ * flutter * invMass[i] * 0.35f

                val predX = px + vx * h + ax * h2
                val predY = py + vy * h + ay * h2
                val predZ = pz + vz * h + az * h2
                yInertial[o] = predX; yInertial[o + 1] = predY; yInertial[o + 2] = predZ

                applyDatFilterKotlin(
                    px, py, pz, predX, predY, predZ,
                    capsuleCount, capsuleData, safeThick, groundY,
                    innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                    tmpClosest, tmpOut
                )
                prevPositions[o] = px; prevPositions[o + 1] = py; prevPositions[o + 2] = pz
                xIterPrev[o] = px; xIterPrev[o + 1] = py; xIterPrev[o + 2] = pz
                positions[o] = tmpOut[0]; positions[o + 1] = tmpOut[1]; positions[o + 2] = tmpOut[2]
            }

            var omega = 1f
            val rhoSq = 0.78f
            for (iter in 0 until safeVbdIters) {
                omega = when (iter) {
                    0 -> 1f
                    1 -> 2f / (2f - rhoSq)
                    else -> min(1.55f, 4f / (4f - rhoSq * omega))
                }
                for (i in 0 until vertexCount) {
                    if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                    val o = i * 3
                    val xi = positions[o]; val yi = positions[o + 1]; val zi = positions[o + 2]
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
                        val j3 = adjOther[aIdx] * 3
                        val dx = xi - positions[j3]; val dy = yi - positions[j3 + 1]; val dz = zi - positions[j3 + 2]
                        val dSq = dx * dx + dy * dy + dz * dz
                        if (dSq < 1e-10f) continue
                        val dist = sqrt(dSq)
                        val invD = 1f / dist
                        val k = adjStiff[aIdx]
                        val restL = adjRest[aIdx]
                        val gScale = k * (dist - restL) * invD
                        gx += dx * gScale; gy += dy * gScale; gz += dz * gScale

                        val nx = dx * invD; val ny = dy * invD; val nz = dz * invD
                        val perp = max(0f, 1f - restL * invD)
                        val kDiag = k * perp
                        val kOuter = k * (1f - perp)
                        h00 += kDiag + kOuter * nx * nx
                        h01 += kOuter * nx * ny
                        h02 += kOuter * nx * nz
                        h11 += kDiag + kOuter * ny * ny
                        h12 += kOuter * ny * nz
                        h22 += kDiag + kOuter * nz * nz
                    }

                    // Solve symmetric 3x3 H * dx = -g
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
                    if (dpLen > 0.12f) {
                        val sc = 0.12f / dpLen; dpx *= sc; dpy *= sc; dpz *= sc
                    }

                    var nx = xi + dpx; var ny = yi + dpy; var nz = zi + dpz
                    if (iter > 0) {
                        nx = xIterPrev[o] + (nx - xIterPrev[o]) * omega
                        ny = xIterPrev[o + 1] + (ny - xIterPrev[o + 1]) * omega
                        nz = xIterPrev[o + 2] + (nz - xIterPrev[o + 2]) * omega
                    }

                    val md = maxDistances[i]
                    if (md > 1e-5f && md < 100f) {
                        val fx = nx - restTargets[o]; val fy = ny - restTargets[o + 1]; val fz = nz - restTargets[o + 2]
                        val fLen = sqrt(fx * fx + fy * fy + fz * fz)
                        if (fLen > md) {
                            val sc = md / fLen
                            nx = restTargets[o] + fx * sc
                            ny = restTargets[o + 1] + fy * sc
                            nz = restTargets[o + 2] + fz * sc
                        }
                    }

                    applyDatFilterKotlin(
                        xi, yi, zi, nx, ny, nz,
                        capsuleCount, capsuleData, safeThick, groundY,
                        innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                        tmpClosest, tmpOut
                    )
                    xIterPrev[o] = xi; xIterPrev[o + 1] = yi; xIterPrev[o + 2] = zi
                    positions[o] = tmpOut[0]; positions[o + 1] = tmpOut[1]; positions[o + 2] = tmpOut[2]
                }
            }

            // O(N) Spatial-Hash Soft Self-Collision
            if (selfCollisionEnabled && vertexCount >= 2) {
                val minSelf = safeThick * 2f
                val minSelfSq = minSelf * minSelf
                val invSelfCell = 1f / max(minSelf, 0.012f)
                buildSpatialHash(positions, vertexCount, invSelfCell, selfHead, selfNext)

                for (i in 0 until vertexCount) {
                    if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                    val io = i * 3
                    val cellX = floor(positions[io] * invSelfCell).toInt()
                    val cellY = floor(positions[io + 1] * invSelfCell).toInt()
                    val cellZ = floor(positions[io + 2] * invSelfCell).toInt()

                    for (dz in -1..1) {
                        for (dy in -1..1) {
                            for (dx in -1..1) {
                                var j = selfHead[hashCell(cellX + dx, cellY + dy, cellZ + dz)]
                                while (j != -1) {
                                    if (j > i) {
                                        var connected = false
                                        for (aIdx in adjOff[i] until adjOff[i + 1]) {
                                            if (adjOther[aIdx] == j) { connected = true; break }
                                        }
                                        if (!connected) {
                                            val jo = j * 3
                                            val ddx = positions[io] - positions[jo]
                                            val ddy = positions[io + 1] - positions[jo + 1]
                                            val ddz = positions[io + 2] - positions[jo + 2]
                                            val dSq = ddx * ddx + ddy * ddy + ddz * ddz
                                            if (dSq < minSelfSq && dSq > 1e-10f) {
                                                val d = sqrt(dSq)
                                                val push = (minSelf - d) * 0.45f / d
                                                val jPinned = maxDistances[j] <= 1e-5f || invMass[j] <= 1e-6f
                                                if (jPinned) {
                                                    positions[io] += ddx * push * 2f
                                                    positions[io + 1] += ddy * push * 2f
                                                    positions[io + 2] += ddz * push * 2f
                                                } else {
                                                    positions[io] += ddx * push; positions[io + 1] += ddy * push; positions[io + 2] += ddz * push
                                                    positions[jo] -= ddx * push; positions[jo + 1] -= ddy * push; positions[jo + 2] -= ddz * push
                                                }
                                            }
                                        }
                                    }
                                    j = selfNext[j]
                                }
                            }
                        }
                    }
                }
                for (i in 0 until vertexCount) {
                    if (maxDistances[i] <= 1e-5f || invMass[i] <= 1e-6f) continue
                    val o = i * 3
                    applyDatFilterKotlin(
                        xSubStart[o], xSubStart[o + 1], xSubStart[o + 2],
                        positions[o], positions[o + 1], positions[o + 2],
                        capsuleCount, capsuleData, safeThick, groundY,
                        innerLayerVertCount, innerLayerPos, innerLayerNorm, innerHead, innerNext, invInnerCell, safeLayerSep,
                        tmpClosest, tmpOut
                    )
                    positions[o] = tmpOut[0]; positions[o + 1] = tmpOut[1]; positions[o + 2] = tmpOut[2]
                }
            }

            // Optional Tension-Based Cloth Tearing
            if (tearThreshold >= 1.02f && edgeCount > 0) {
                for (e in 0 until edgeCount) {
                    if (edgeActive[e].toInt() == 0) continue
                    val a3 = edgeIndices[e * 2] * 3
                    val b3 = edgeIndices[e * 2 + 1] * 3
                    val dx = positions[a3] - positions[b3]
                    val dy = positions[a3 + 1] - positions[b3 + 1]
                    val dz = positions[a3 + 2] - positions[b3 + 2]
                    val dist = sqrt(dx * dx + dy * dy + dz * dz)
                    if (dist > max(edgeRestLengths[e], 1e-4f) * tearThreshold) {
                        edgeActive[e] = 0
                        newlyTorn++
                    }
                }
            }
        }
        return newlyTorn
    }

    // -------------------------------------------------------------------------
    // Exact Pure-Kotlin Physics Chain Mirror (Swing/Twist Cone + Mass Taper)
    // -------------------------------------------------------------------------
    private data class Q4(val x: Float, val y: Float, val z: Float, val w: Float)

    private fun qNorm(q: Q4): Q4 {
        val l = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
        return if (l > 1e-6f && l.isFinite()) Q4(q.x / l, q.y / l, q.z / l, q.w / l) else Q4(0f, 0f, 0f, 1f)
    }

    private fun qMul(a: Q4, b: Q4): Q4 = Q4(
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z
    )

    private fun qAxisAngle(ax: Float, ay: Float, az: Float, rad: Float): Q4 {
        val l = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-6f)
        val half = rad * 0.5f; val s = sin(half)
        return qNorm(Q4((ax / l) * s, (ay / l) * s, (az / l) * s, cos(half)))
    }

    private fun qFromTo(fx: Float, fy: Float, fz: Float, tx: Float, ty: Float, tz: Float): Q4 {
        val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
        val tl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-6f)
        val ux = fx / fl; val uy = fy / fl; val uz = fz / fl
        val vx = tx / tl; val vy = ty / tl; val vz = tz / tl
        val d = (ux * vx + uy * vy + uz * vz).coerceIn(-1f, 1f)
        if (d > 0.99999f) return Q4(0f, 0f, 0f, 1f)
        if (d < -0.99999f) {
            var ox = 0f; var oy = -uz; var oz = uy // cross((1,0,0), u)
            if (sqrt(ox * ox + oy * oy + oz * oz) < 1e-4f) {
                ox = -uy; oy = ux; oz = 0f
            }
            return qAxisAngle(ox, oy, oz, PI.toFloat())
        }
        return qNorm(Q4(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx, 1f + d))
    }

    private fun qClampSwingTwist(qIn: Q4, ax: Float, ay: Float, az: Float, swingLimitDeg: Float, twistLimitDeg: Float): Q4 {
        var q = qNorm(qIn)
        if (q.w < 0f) q = Q4(-q.x, -q.y, -q.z, -q.w)
        val al = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-6f)
        val ux = ax / al; val uy = ay / al; val uz = az / al

        val proj = q.x * ux + q.y * uy + q.z * uz
        var qTwist = qNorm(Q4(ux * proj, uy * proj, uz * proj, q.w))
        var qSwing = qNorm(qMul(q, Q4(-qTwist.x, -qTwist.y, -qTwist.z, qTwist.w)))

        val twistLimRad = twistLimitDeg.coerceIn(0f, 120f) * DEG_TO_RAD
        val twistVLen = sqrt(qTwist.x * qTwist.x + qTwist.y * qTwist.y + qTwist.z * qTwist.z)
        val twistAng = 2f * atan2(twistVLen, abs(qTwist.w).coerceAtLeast(1e-6f))
        if (twistAng > twistLimRad) {
            val sgn = if (qTwist.x * ux + qTwist.y * uy + qTwist.z * uz >= 0f) 1f else -1f
            qTwist = qAxisAngle(ux, uy, uz, sgn * twistLimRad)
        }

        val swingLimRad = swingLimitDeg.coerceIn(1f, 150f) * DEG_TO_RAD
        val swingVLen = sqrt(qSwing.x * qSwing.x + qSwing.y * qSwing.y + qSwing.z * qSwing.z)
        val swingAng = 2f * atan2(swingVLen, abs(qSwing.w).coerceAtLeast(1e-6f))
        if (swingAng > swingLimRad && swingVLen > 1e-6f) {
            qSwing = qAxisAngle(qSwing.x / swingVLen, qSwing.y / swingVLen, qSwing.z / swingVLen, swingLimRad)
        }
        return qNorm(qMul(qSwing, qTwist))
    }

    private fun qToEulerDeg(qIn: Q4, out3: FloatArray) {
        val q = qNorm(qIn)
        val m00 = 1f - 2f * (q.y * q.y + q.z * q.z)
        val m02 = 2f * (q.x * q.z + q.y * q.w)
        val m10 = 2f * (q.x * q.y + q.z * q.w)
        val m11 = 1f - 2f * (q.x * q.x + q.z * q.z)
        val m12 = 2f * (q.y * q.z - q.x * q.w)
        val m20 = 2f * (q.x * q.z - q.y * q.w)
        val m22 = 1f - 2f * (q.x * q.x + q.y * q.y)

        val rx = asin((-m12).coerceIn(-1f, 1f))
        val ry: Float
        val rz: Float
        if (abs(cos(rx)) > 1e-4f) {
            ry = atan2(m02, m22)
            rz = atan2(m10, m11)
        } else {
            ry = atan2(-m20, m00)
            rz = 0f
        }
        out3[0] = rx * RAD_TO_DEG
        out3[1] = ry * RAD_TO_DEG
        out3[2] = rz * RAD_TO_DEG
    }

    internal fun stepPhysicsChainKotlin(
        boneCount: Int,
        parentWorldMat16: FloatArray,
        rootWorldPos3: FloatArray,
        boneLengths: FloatArray,
        restLocalDirs: FloatArray,
        tipPositions: FloatArray,
        prevTipPositions: FloatArray,
        outEulerDeg: FloatArray,
        capsuleCount: Int,
        capsuleData: FloatArray,
        dt: Float,
        swingLimitDeg: Float,
        twistLimitDeg: Float,
        rootMass: Float,
        tipMass: Float,
        damping: Float,
        returnStrength: Float,
        gravityY: Float,
        windX: Float,
        windY: Float,
        windZ: Float,
        groundY: Float
    ): Boolean {
        val safeDt = dt.coerceIn(1f / 240f, 1f / 15f)
        val h2 = safeDt * safeDt
        val velDecay = (1f - damping.coerceIn(0.01f, 0.95f) * safeDt * 7.5f).coerceIn(0.65f, 0.992f)
        val safeReturn = returnStrength.coerceIn(0f, 1f)
        val safeRootMass = rootMass.coerceIn(0.1f, 25f)
        val safeTipMass = tipMass.coerceIn(0.1f, 25f)

        var headX = rootWorldPos3[0]; var headY = rootWorldPos3[1]; var headZ = rootWorldPos3[2]
        val basis = parentWorldMat16.copyOf(16)
        for (col in 0..2) {
            val l = sqrt(basis[col * 4] * basis[col * 4] + basis[col * 4 + 1] * basis[col * 4 + 1] + basis[col * 4 + 2] * basis[col * 4 + 2]).coerceAtLeast(1e-6f)
            basis[col * 4] /= l; basis[col * 4 + 1] /= l; basis[col * 4 + 2] /= l
        }

        val tmpClosest = FloatArray(3)
        val tmpEuler = FloatArray(3)
        for (b in 0 until boneCount) {
            val o = b * 3
            val frac = if (boneCount > 1) b.toFloat() / (boneCount - 1).toFloat() else 0f
            val mass = safeRootMass + (safeTipMass - safeRootMass) * frac
            val invMass = 1f / max(mass, 0.1f)
            val localRet = (safeReturn * (1.25f - 0.55f * frac)).coerceIn(0.02f, 0.95f)
            val boneLen = boneLengths[b].coerceAtLeast(0.04f)

            val rlLen = sqrt(restLocalDirs[o] * restLocalDirs[o] + restLocalDirs[o + 1] * restLocalDirs[o + 1] + restLocalDirs[o + 2] * restLocalDirs[o + 2]).coerceAtLeast(1e-6f)
            val rlx = restLocalDirs[o] / rlLen; val rly = restLocalDirs[o + 1] / rlLen; val rlz = restLocalDirs[o + 2] / rlLen

            val rwx = basis[0] * rlx + basis[4] * rly + basis[8] * rlz
            val rwy = basis[1] * rlx + basis[5] * rly + basis[9] * rlz
            val rwz = basis[2] * rlx + basis[6] * rly + basis[10] * rlz
            val rwLen = sqrt(rwx * rwx + rwy * rwy + rwz * rwz).coerceAtLeast(1e-6f)
            val urwx = rwx / rwLen; val urwy = rwy / rwLen; val urwz = rwz / rwLen
            val restTipX = headX + urwx * boneLen
            val restTipY = headY + urwy * boneLen
            val restTipZ = headZ + urwz * boneLen

            var tx = tipPositions[o]; var ty = tipPositions[o + 1]; var tz = tipPositions[o + 2]
            var ptx = prevTipPositions[o]; var pty = prevTipPositions[o + 1]; var ptz = prevTipPositions[o + 2]
            val curDist = sqrt((tx - headX) * (tx - headX) + (ty - headY) * (ty - headY) + (tz - headZ) * (tz - headZ))
            if (curDist < 1e-4f || curDist > boneLen * 6f || !curDist.isFinite()) {
                tx = restTipX; ty = restTipY; tz = restTipZ
                ptx = restTipX; pty = restTipY; ptz = restTipZ
            }

            val vx = (tx - ptx) * velDecay; val vy = (ty - pty) * velDecay; val vz = (tz - ptz) * velDecay
            ptx = tx; pty = ty; ptz = tz
            tx += vx + windX * invMass * 0.55f * h2
            ty += vy + (gravityY + windY * invMass * 0.55f) * h2
            tz += vz + windZ * invMass * 0.55f * h2

            val retAlpha = localRet * min(1f, safeDt * 18f)
            tx += (restTipX - tx) * retAlpha
            ty += (restTipY - ty) * retAlpha
            tz += (restTipZ - tz) * retAlpha

            // Bone length & body capsule collision
            fun enforceLen() {
                val dx = tx - headX; val dy = ty - headY; val dz = tz - headZ
                val l = sqrt(dx * dx + dy * dy + dz * dz)
                if (l > 1e-6f) {
                    val s = boneLen / l; tx = headX + dx * s; ty = headY + dy * s; tz = headZ + dz * s
                } else {
                    tx = restTipX; ty = restTipY; tz = restTipZ
                }
            }
            enforceLen()

            val boneR = 0.014f
            for (c in 0 until capsuleCount) {
                val cb = c * 7
                val minR = capsuleData[cb + 6].coerceAtLeast(0.01f) + boneR
                closestOnSeg(tx, ty, tz, capsuleData[cb], capsuleData[cb + 1], capsuleData[cb + 2], capsuleData[cb + 3], capsuleData[cb + 4], capsuleData[cb + 5], tmpClosest)
                val dx = tx - tmpClosest[0]; val dy = ty - tmpClosest[1]; val dz = tz - tmpClosest[2]
                val dSq = dx * dx + dy * dy + dz * dz
                if (dSq < minR * minR) {
                    val d = sqrt(max(0f, dSq))
                    val nx = if (d > 1e-6f) dx / d else 0f
                    val ny = if (d > 1e-6f) dy / d else 1f
                    val nz = if (d > 1e-6f) dz / d else 0f
                    tx = tmpClosest[0] + nx * (minR + 1e-4f)
                    ty = tmpClosest[1] + ny * (minR + 1e-4f)
                    tz = tmpClosest[2] + nz * (minR + 1e-4f)
                }
            }
            if (ty < groundY + boneR) ty = groundY + boneR
            enforceLen()

            val dwx = (tx - headX) / boneLen; val dwy = (ty - headY) / boneLen; val dwz = (tz - headZ) / boneLen
            val alx = basis[0] * dwx + basis[1] * dwy + basis[2] * dwz
            val aly = basis[4] * dwx + basis[5] * dwy + basis[6] * dwz
            val alz = basis[8] * dwx + basis[9] * dwy + basis[10] * dwz

            val qClamped = qClampSwingTwist(qFromTo(rlx, rly, rlz, alx, aly, alz), rlx, rly, rlz, swingLimitDeg, twistLimitDeg)
            qToEulerDeg(qClamped, tmpEuler)
            outEulerDeg[o] = tmpEuler[0]
            outEulerDeg[o + 1] = tmpEuler[1]
            outEulerDeg[o + 2] = tmpEuler[2]

            // Advance world basis by clamped local quaternion
            val qx = qClamped.x; val qy = qClamped.y; val qz = qClamped.z; val qw = qClamped.w
            val r00 = 1f - 2f * (qy * qy + qz * qz); val r01 = 2f * (qx * qy - qz * qw); val r02 = 2f * (qx * qz + qy * qw)
            val r10 = 2f * (qx * qy + qz * qw); val r11 = 1f - 2f * (qx * qx + qz * qz); val r12 = 2f * (qy * qz - qx * qw)
            val r20 = 2f * (qx * qz - qy * qw); val r21 = 2f * (qy * qz + qx * qw); val r22 = 1f - 2f * (qx * qx + qy * qy)

            val nb = FloatArray(16)
            nb[15] = 1f
            val cols = arrayOf(floatArrayOf(r00, r10, r20), floatArrayOf(r01, r11, r21), floatArrayOf(r02, r12, r22))
            for (c in 0..2) {
                val cx = basis[0] * cols[c][0] + basis[4] * cols[c][1] + basis[8] * cols[c][2]
                val cy = basis[1] * cols[c][0] + basis[5] * cols[c][1] + basis[9] * cols[c][2]
                val cz = basis[2] * cols[c][0] + basis[6] * cols[c][1] + basis[10] * cols[c][2]
                val cl = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(1e-6f)
                nb[c * 4] = cx / cl; nb[c * 4 + 1] = cy / cl; nb[c * 4 + 2] = cz / cl
            }
            System.arraycopy(nb, 0, basis, 0, 16)

            val cwx = basis[0] * rlx + basis[4] * rly + basis[8] * rlz
            val cwy = basis[1] * rlx + basis[5] * rly + basis[9] * rlz
            val cwz = basis[2] * rlx + basis[6] * rly + basis[10] * rlz
            tx = headX + cwx * boneLen; ty = headY + cwy * boneLen; tz = headZ + cwz * boneLen

            tipPositions[o] = tx; tipPositions[o + 1] = ty; tipPositions[o + 2] = tz
            prevTipPositions[o] = ptx; prevTipPositions[o + 1] = pty; prevTipPositions[o + 2] = ptz
            headX = tx; headY = ty; headZ = tz
        }
        return true
    }
}
