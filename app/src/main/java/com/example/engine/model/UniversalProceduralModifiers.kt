package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Result of a universal procedural array or Poisson-disk surface scatter build.
 */
data class ArrayBuildResult(
    val mergedMesh: MeshData?,
    val instances: List<Transform3D>,
    val instanceCount: Int,
    val triangleCount: Int
)

/**
 * Offline universal procedural arrays, Poisson-disk surface scattering, and
 * 1-line simple deform shortcuts delegating directly to [MeshModifiersEngine].
 */
object UniversalProceduralModifiers {

    const val MAX_ARRAY_INSTANCES: Int = 200
    const val MAX_SCATTER_INSTANCES: Int = 250
    const val MAX_MERGED_TRIS: Int = 150_000

    private const val RAD_TO_DEG: Float = (180.0 / PI).toFloat()
    private const val DEG_TO_RAD: Float = (PI / 180.0).toFloat()

    /**
     * Transforms [baseMesh] across each [Transform3D] (scale -> Ry*Rx*Rz Euler -> translation)
     * and merges all copies into one indexed [MeshData], stopping gracefully before [maxTris].
     */
    internal fun transformAndMerge(
        baseMesh: MeshData,
        transforms: List<Transform3D>,
        maxTris: Int = MAX_MERGED_TRIS
    ): MeshData {
        val baseV = baseMesh.vertexCount
        val baseT = baseMesh.triangleCount
        if (baseV == 0 || baseT == 0 || transforms.isEmpty()) return baseMesh

        val cap = maxTris.coerceAtLeast(baseT)
        val acceptedCount = (cap / baseT).coerceIn(1, transforms.size)
        val outV = baseV * acceptedCount
        val outI = baseT * 3 * acceptedCount

        val outVerts = FloatArray(outV * 3)
        val outNrms = FloatArray(outV * 3)
        val outUvs = FloatArray(outV * 2)
        val outCols = FloatArray(outV * 3) { 1f }
        val outIdx = IntArray(outI)

        val hasUvs = baseMesh.uvs.size >= baseV * 2
        val hasNrms = baseMesh.normals.size >= baseV * 3
        val hasCols = baseMesh.colors.size >= baseV * 3

        for (ci in 0 until acceptedCount) {
            val tr = transforms[ci]
            val m = Math3D.createTrsMatrix(tr.position, tr.rotation, tr.scale)
            // Inverse-transpose upper 3x3 for accurate normals under non-uniform scale
            val sx = if (abs(tr.scale.x) > 1e-6f) 1f / tr.scale.x else 1f
            val sy = if (abs(tr.scale.y) > 1e-6f) 1f / tr.scale.y else 1f
            val sz = if (abs(tr.scale.z) > 1e-6f) 1f / tr.scale.z else 1f
            val nm = Math3D.createTrsMatrix(Vec3.ZERO, tr.rotation, Vec3(sx, sy, sz))
            val detSign = if (tr.scale.x * tr.scale.y * tr.scale.z < 0f) -1f else 1f

            val vOff = ci * baseV
            val iOff = ci * baseT * 3

            for (vi in 0 until baseV) {
                val b3 = vi * 3
                val o3 = (vOff + vi) * 3
                val px = baseMesh.vertices[b3]
                val py = baseMesh.vertices[b3 + 1]
                val pz = baseMesh.vertices[b3 + 2]

                outVerts[o3] = m[0] * px + m[4] * py + m[8] * pz + m[12]
                outVerts[o3 + 1] = m[1] * px + m[5] * py + m[9] * pz + m[13]
                outVerts[o3 + 2] = m[2] * px + m[6] * py + m[10] * pz + m[14]

                val nx = if (hasNrms) baseMesh.normals[b3] else 0f
                val ny = if (hasNrms) baseMesh.normals[b3 + 1] else 1f
                val nz = if (hasNrms) baseMesh.normals[b3 + 2] else 0f
                val tx = nm[0] * nx + nm[4] * ny + nm[8] * nz
                val ty = nm[1] * nx + nm[5] * ny + nm[9] * nz
                val tz = nm[2] * nx + nm[6] * ny + nm[10] * nz
                val len = sqrt(tx * tx + ty * ty + tz * tz)
                if (len > 1e-6f && len.isFinite()) {
                    val inv = 1f / len
                    outNrms[o3] = tx * inv
                    outNrms[o3 + 1] = ty * inv
                    outNrms[o3 + 2] = tz * inv
                } else {
                    outNrms[o3] = 0f
                    outNrms[o3 + 1] = 1f
                    outNrms[o3 + 2] = 0f
                }

                val o2 = (vOff + vi) * 2
                if (hasUvs) {
                    val b2 = vi * 2
                    outUvs[o2] = baseMesh.uvs[b2]
                    outUvs[o2 + 1] = baseMesh.uvs[b2 + 1]
                }
                if (hasCols) {
                    outCols[o3] = baseMesh.colors[b3]
                    outCols[o3 + 1] = baseMesh.colors[b3 + 1]
                    outCols[o3 + 2] = baseMesh.colors[b3 + 2]
                }
            }

            if (detSign >= 0f) {
                for (ti in 0 until baseT * 3) {
                    outIdx[iOff + ti] = baseMesh.indices[ti] + vOff
                }
            } else {
                for (t in 0 until baseT) {
                    val b = t * 3
                    outIdx[iOff + b] = baseMesh.indices[b] + vOff
                    outIdx[iOff + b + 1] = baseMesh.indices[b + 2] + vOff
                    outIdx[iOff + b + 2] = baseMesh.indices[b + 1] + vOff
                }
            }
        }

        return MeshData(
            vertices = outVerts,
            normals = outNrms,
            uvs = outUvs,
            indices = outIdx,
            colors = outCols,
            useVertexColors = baseMesh.useVertexColors
        )
    }

    /**
     * 1. Linear / Spiral Array with progressive per-step offset, Euler rotation, and scale multiplier.
     */
    fun buildLinearArray(
        mesh: MeshData,
        count: Int,
        offset: Vec3,
        rotStepDeg: Vec3 = Vec3.ZERO,
        scaleStep: Vec3 = Vec3(1f, 1f, 1f),
        merge: Boolean = true
    ): ArrayBuildResult {
        val safeCount = count.coerceIn(1, MAX_ARRAY_INSTANCES)
        val maxByTris = if (mesh.triangleCount > 0) (MAX_MERGED_TRIS / mesh.triangleCount).coerceAtLeast(1) else safeCount
        val effectiveCount = if (merge) safeCount.coerceAtMost(maxByTris) else safeCount

        val instances = ArrayList<Transform3D>(effectiveCount)
        for (i in 0 until effectiveCount) {
            val fi = i.toFloat()
            val pos = offset * fi
            val rot = rotStepDeg * fi
            val scl = Vec3(
                scaleStep.x.toDouble().pow(i.toDouble()).toFloat().coerceIn(0.05f, 20f),
                scaleStep.y.toDouble().pow(i.toDouble()).toFloat().coerceIn(0.05f, 20f),
                scaleStep.z.toDouble().pow(i.toDouble()).toFloat().coerceIn(0.05f, 20f)
            )
            instances.add(Transform3D(position = pos, rotation = rot, scale = scl))
        }

        val merged = if (merge) transformAndMerge(mesh, instances) else null
        return ArrayBuildResult(
            mergedMesh = merged,
            instances = instances,
            instanceCount = instances.size,
            triangleCount = merged?.triangleCount ?: (mesh.triangleCount * instances.size)
        )
    }

    /**
     * 2. Radial / Polar Array around X, Y, or Z axis with optional outward radial orientation.
     */
    fun buildRadialArray(
        mesh: MeshData,
        count: Int,
        radius: Float,
        axis: String = "y",
        sweepDeg: Float = 360f,
        alignRadial: Boolean = true,
        merge: Boolean = true
    ): ArrayBuildResult {
        val safeCount = count.coerceIn(1, MAX_ARRAY_INSTANCES)
        val safeRadius = radius.coerceIn(0f, 100f)
        val safeSweep = sweepDeg.coerceIn(1f, 360f)
        val ax = axis.trim().lowercase().ifEmpty { "y" }

        val maxByTris = if (mesh.triangleCount > 0) (MAX_MERGED_TRIS / mesh.triangleCount).coerceAtLeast(1) else safeCount
        val effectiveCount = if (merge) safeCount.coerceAtMost(maxByTris) else safeCount

        val stepDeg = when {
            safeSweep >= 359.5f -> 360f / effectiveCount.toFloat()
            effectiveCount > 1 -> safeSweep / (effectiveCount - 1).toFloat()
            else -> 0f
        }

        val instances = ArrayList<Transform3D>(effectiveCount)
        for (i in 0 until effectiveCount) {
            val deg = stepDeg * i.toFloat()
            val rad = deg * DEG_TO_RAD
            val c = cos(rad)
            val s = sin(rad)
            val (pos, rot) = when (ax) {
                "x" -> Vec3(0f, c * safeRadius, s * safeRadius) to
                    if (alignRadial) Vec3(deg, 0f, 0f) else Vec3.ZERO
                "z" -> Vec3(c * safeRadius, s * safeRadius, 0f) to
                    if (alignRadial) Vec3(0f, 0f, deg) else Vec3.ZERO
                else -> Vec3(c * safeRadius, 0f, s * safeRadius) to
                    if (alignRadial) Vec3(0f, -deg, 0f) else Vec3.ZERO
            }
            instances.add(Transform3D(position = pos, rotation = rot, scale = Vec3.ONE))
        }

        val merged = if (merge) transformAndMerge(mesh, instances) else null
        return ArrayBuildResult(
            mergedMesh = merged,
            instances = instances,
            instanceCount = instances.size,
            triangleCount = merged?.triangleCount ?: (mesh.triangleCount * instances.size)
        )
    }

    /**
     * 3. 3D Grid Lattice Array anchored at center or origin.
     */
    fun buildGridArray(
        mesh: MeshData,
        nx: Int,
        ny: Int,
        nz: Int,
        spacing: Vec3,
        centered: Boolean = true,
        merge: Boolean = true
    ): ArrayBuildResult {
        val sx = nx.coerceIn(1, 20)
        val sy = ny.coerceIn(1, 20)
        val sz = nz.coerceIn(1, 20)

        val ox = if (centered) (sx - 1) * 0.5f else 0f
        val oy = if (centered) (sy - 1) * 0.5f else 0f
        val oz = if (centered) (sz - 1) * 0.5f else 0f

        val maxByTris = if (mesh.triangleCount > 0) (MAX_MERGED_TRIS / mesh.triangleCount).coerceAtLeast(1) else MAX_ARRAY_INSTANCES
        val limit = if (merge) minOf(MAX_ARRAY_INSTANCES, maxByTris) else MAX_ARRAY_INSTANCES

        val instances = ArrayList<Transform3D>(minOf(sx * sy * sz, limit))
        outer@ for (ix in 0 until sx) {
            for (iy in 0 until sy) {
                for (iz in 0 until sz) {
                    if (instances.size >= limit) break@outer
                    val pos = Vec3(
                        (ix - ox) * spacing.x,
                        (iy - oy) * spacing.y,
                        (iz - oz) * spacing.z
                    )
                    instances.add(Transform3D(position = pos, rotation = Vec3.ZERO, scale = Vec3.ONE))
                }
            }
        }

        val merged = if (merge) transformAndMerge(mesh, instances) else null
        return ArrayBuildResult(
            mergedMesh = merged,
            instances = instances,
            instanceCount = instances.size,
            triangleCount = merged?.triangleCount ?: (mesh.triangleCount * instances.size)
        )
    }

    /**
     * 4. Deterministic Poisson-disk surface scattering using area-weighted CDF triangle sampling,
     * slope filtering from +Y up, normal alignment, random yaw, and uniform scale jitter.
     */
    fun buildSurfaceScatter(
        hostMesh: MeshData,
        hostTransform: Transform3D,
        instanceMesh: MeshData,
        count: Int,
        minDist: Float = 0.0f,
        maxSlopeDeg: Float = 90f,
        alignNormal: Boolean = true,
        scaleMin: Float = 1.0f,
        scaleMax: Float = 1.0f,
        seed: Int = 42,
        merge: Boolean = true
    ): ArrayBuildResult {
        val safeCount = count.coerceIn(1, MAX_SCATTER_INSTANCES)
        val safeMinDist = minDist.coerceIn(0f, 100f)
        val minDistSq = safeMinDist * safeMinDist
        val safeMaxSlopeRad = maxSlopeDeg.coerceIn(0f, 180f) * DEG_TO_RAD
        val sMin = minOf(scaleMin, scaleMax).coerceIn(0.05f, 20f)
        val sMax = maxOf(scaleMin, scaleMax).coerceIn(0.05f, 20f)

        val hostV = hostMesh.vertexCount
        val hostT = hostMesh.triangleCount
        if (hostV < 3 || hostT < 1 || instanceMesh.vertexCount == 0 || instanceMesh.triangleCount == 0) {
            return ArrayBuildResult(mergedMesh = null, instances = emptyList(), instanceCount = 0, triangleCount = 0)
        }

        val hostMat = Math3D.createTrsMatrix(hostTransform.position, hostTransform.rotation, hostTransform.scale)

        class WorldTri(val a: Vec3, val b: Vec3, val c: Vec3, val normal: Vec3)

        val validTris = ArrayList<WorldTri>(hostT)
        val cdf = ArrayList<Double>(hostT)
        var totalArea = 0.0

        for (ti in 0 until hostT) {
            val i0 = hostMesh.indices[ti * 3]
            val i1 = hostMesh.indices[ti * 3 + 1]
            val i2 = hostMesh.indices[ti * 3 + 2]
            if (i0 !in 0 until hostV || i1 !in 0 until hostV || i2 !in 0 until hostV) continue
            val a = Math3D.transformPoint(hostMat, Vec3(hostMesh.vertices[i0 * 3], hostMesh.vertices[i0 * 3 + 1], hostMesh.vertices[i0 * 3 + 2]))
            val b = Math3D.transformPoint(hostMat, Vec3(hostMesh.vertices[i1 * 3], hostMesh.vertices[i1 * 3 + 1], hostMesh.vertices[i1 * 3 + 2]))
            val c = Math3D.transformPoint(hostMat, Vec3(hostMesh.vertices[i2 * 3], hostMesh.vertices[i2 * 3 + 1], hostMesh.vertices[i2 * 3 + 2]))
            val cr = (b - a).cross(c - a)
            val area2 = cr.length()
            if (area2 < 1e-8f || !area2.isFinite()) continue
            val n = Vec3(cr.x / area2, cr.y / area2, cr.z / area2)
            val slopeRad = acos(n.y.coerceIn(-1f, 1f))
            if (slopeRad > safeMaxSlopeRad) continue

            totalArea += area2 * 0.5
            validTris.add(WorldTri(a, b, c, n))
            cdf.add(totalArea)
        }

        if (validTris.isEmpty() || totalArea <= 1e-12) {
            return ArrayBuildResult(mergedMesh = null, instances = emptyList(), instanceCount = 0, triangleCount = 0)
        }

        val maxByTris = (MAX_MERGED_TRIS / instanceMesh.triangleCount).coerceAtLeast(1)
        val targetCount = if (merge) safeCount.coerceAtMost(maxByTris) else safeCount

        val rng = Random(seed)
        val acceptedPos = ArrayList<Vec3>(targetCount)
        val instances = ArrayList<Transform3D>(targetCount)
        val maxAttempts = targetCount * 12

        var attempt = 0
        while (instances.size < targetCount && attempt < maxAttempts) {
            attempt++
            val pick = rng.nextDouble() * totalArea
            val triIdx = binarySearchCdf(cdf, pick)
            val tri = validTris[triIdx]

            var u = rng.nextFloat()
            var v = rng.nextFloat()
            if (u + v > 1f) {
                u = 1f - u
                v = 1f - v
            }
            val w = 1f - u - v
            val pos = Vec3(
                tri.a.x * w + tri.b.x * u + tri.c.x * v,
                tri.a.y * w + tri.b.y * u + tri.c.y * v,
                tri.a.z * w + tri.b.z * u + tri.c.z * v
            )

            if (minDistSq > 0f) {
                var tooClose = false
                for (prev in acceptedPos) {
                    val dx = pos.x - prev.x
                    val dy = pos.y - prev.y
                    val dz = pos.z - prev.z
                    if (dx * dx + dy * dy + dz * dz < minDistSq) {
                        tooClose = true
                        break
                    }
                }
                if (tooClose) continue
            }

            val yawDeg = rng.nextFloat() * 360f
            val rotDeg = if (alignNormal) alignUpWithYawEuler(tri.normal, yawDeg) else Vec3(0f, yawDeg, 0f)
            val s = if (sMax > sMin) sMin + rng.nextFloat() * (sMax - sMin) else sMin

            acceptedPos.add(pos)
            instances.add(Transform3D(position = pos, rotation = rotDeg, scale = Vec3(s, s, s)))
        }

        val merged = if (merge && instances.isNotEmpty()) transformAndMerge(instanceMesh, instances) else null
        return ArrayBuildResult(
            mergedMesh = merged,
            instances = instances,
            instanceCount = instances.size,
            triangleCount = merged?.triangleCount ?: (instanceMesh.triangleCount * instances.size)
        )
    }

    private fun binarySearchCdf(cdf: List<Double>, value: Double): Int {
        var lo = 0
        var hi = cdf.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cdf[mid] < value) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Builds an orthonormal frame aligning local +Y to [normal] with yaw around [normal],
     * decomposed into Euler degrees matching `Math3D.createTrsMatrix` (`Ry * Rx * Rz`).
     */
    private fun alignUpWithYawEuler(normal: Vec3, yawDeg: Float): Vec3 {
        val ny = normal.normalized()
        val ref = if (abs(ny.y) < 0.99f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val u = ref.cross(ny).normalized()
        val v = ny.cross(u).normalized()
        val rad = yawDeg * DEG_TO_RAD
        val cy = cos(rad)
        val sy = sin(rad)
        // Right (column 0) and Forward (column 2)
        val rx = Vec3(u.x * cy + v.x * sy, u.y * cy + v.y * sy, u.z * cy + v.z * sy)
        val rz = rx.cross(ny).normalized()
        // Re-orthogonalize rx = ny x rz so det == +1
        val r0 = ny.cross(rz).normalized()

        val sinX = (-rz.y).coerceIn(-1f, 1f)
        val rotX = asin(sinX)
        val cosX = cos(rotX)
        val rotY: Float
        val rotZ: Float
        if (abs(cosX) > 1e-4f) {
            rotY = atan2(rz.x, rz.z)
            rotZ = atan2(r0.y, ny.y)
        } else {
            rotY = atan2(-r0.z, r0.x)
            rotZ = 0f
        }
        return Vec3(rotX * RAD_TO_DEG, rotY * RAD_TO_DEG, rotZ * RAD_TO_DEG)
    }

    /**
     * 5. 1-line simple deform shortcut delegating directly to [MeshModifiersEngine.applySimpleDeform].
     * - `"bend"`: [amount] in degrees -> converted to radians.
     * - `"twist"`: [amount] in total degrees across mesh span -> converted to `amount / 180f` factor.
     * - `"taper"`: [amount] linear taper factor directly.
     */
    fun applyPipeDeform(
        mesh: MeshData,
        kind: String,
        amount: Float,
        axis: String = "y"
    ): MeshData {
        val modAxis = when (axis.trim().lowercase()) {
            "x" -> ModifierAxis.X
            "z" -> ModifierAxis.Z
            else -> ModifierAxis.Y
        }
        return when (kind.trim().lowercase()) {
            "bend" -> MeshModifiersEngine.applySimpleDeform(
                mesh = mesh,
                mode = DeformMode.BEND,
                factor = amount * DEG_TO_RAD,
                axis = modAxis
            )
            "twist" -> MeshModifiersEngine.applySimpleDeform(
                mesh = mesh,
                mode = DeformMode.TWIST,
                factor = amount / 180f,
                axis = modAxis
            )
            "taper" -> MeshModifiersEngine.applySimpleDeform(
                mesh = mesh,
                mode = DeformMode.TAPER,
                factor = amount,
                axis = modAxis
            )
            else -> mesh
        }
    }
}
