package com.example.engine.mesh

import com.example.engine.model.BooleanRemeshMode
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NativeModelingBridge
import com.example.engine.model.NativeUvBakerBridge
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

enum class ManifoldBoolMode(val opCode: Int) {
    UNION(0),
    DIFFERENCE(1),
    INTERSECTION(2);

    fun toRemeshMode(): BooleanRemeshMode = when (this) {
        UNION -> BooleanRemeshMode.UNION
        DIFFERENCE -> BooleanRemeshMode.DIFFERENCE
        INTERSECTION -> BooleanRemeshMode.INTERSECT
    }

    companion object {
        fun fromString(raw: String): ManifoldBoolMode = when (raw.trim().uppercase()) {
            "UNION", "ADD", "JOIN", "MERGE" -> UNION
            "INTERSECTION", "INTERSECT", "COMMON" -> INTERSECTION
            else -> DIFFERENCE
        }
    }
}

data class OptimizeMeshProResult(
    val ok: Boolean,
    val mesh: MeshData,
    val inputVertices: Int,
    val inputTriangles: Int,
    val outputVertices: Int,
    val outputTriangles: Int,
    val resultError: Float,
    val usedNative: Boolean,
    val message: String
)

data class UnwrapUvXatlasResult(
    val ok: Boolean,
    val mesh: MeshData,
    val chartCount: Int,
    val atlasWidth: Int,
    val atlasHeight: Int,
    val utilizationPercent: Float,
    val usedNative: Boolean,
    val elapsedMs: Float,
    val message: String
)

data class BooleanManifoldResult(
    val ok: Boolean,
    val mesh: MeshData,
    val inputTargetTriangles: Int,
    val inputCutterTriangles: Int,
    val outputTriangles: Int,
    val mode: ManifoldBoolMode,
    val usedNative: Boolean,
    val message: String
)

/**
 * JNI bridge + deterministic pure-Kotlin JVM/Robolectric fallback for Phase 6B Pro C++17
 * geometry libraries compiled into `libdraftrig_native.so`:
 * - `meshoptimizer` v0.22 (MIT): attribute-aware simplification + cache/overdraw/fetch optimization
 * - `xatlas` (MIT): distortion-free UV chart parameterization & atlas packing
 * - `manifold` v3.0.1 (Apache-2.0): exact watertight 2-manifold CSG booleans
 *
 * 100% offline-first, zero GPL/LGPL/AGPL, zero custom C++ class lookups (returns plain `Object[6]`).
 */
object NativeMeshUvProBridge {

    const val MAX_PRO_VERTICES = 500_000
    const val MAX_PRO_TRIANGLES = 500_000

    val hasNativeAccel: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    private external fun nativeOptimizeMeshPro(
        positions: FloatArray,
        normals: FloatArray?,
        uvs: FloatArray?,
        indices: IntArray,
        targetTris: Int,
        targetError: Float,
        cacheOptimize: Boolean,
        overdrawOptimize: Boolean,
        weldEps: Float
    ): Array<Any?>?

    @JvmStatic
    private external fun nativeUnwrapUvXatlas(
        positions: FloatArray,
        normals: FloatArray?,
        uvs: FloatArray?,
        indices: IntArray,
        resolution: Int,
        padding: Int,
        maxChartArea: Float,
        normalSeamWeight: Float
    ): Array<Any?>?

    @JvmStatic
    private external fun nativeBooleanManifold(
        targetPositions: FloatArray,
        targetIndices: IntArray,
        cutterPositions: FloatArray,
        cutterIndices: IntArray,
        opCode: Int
    ): Array<Any?>?

    fun optimizeMeshPro(
        mesh: MeshData,
        targetTris: Int = 0,
        targetError: Float = 0.01f,
        cacheOptimize: Boolean = true,
        overdrawOptimize: Boolean = true,
        weldEps: Float = 0.0001f
    ): OptimizeMeshProResult {
        val inVerts = mesh.vertexCount
        val inTris = mesh.triangleCount
        if (inVerts < 3 || inTris < 1) {
            return OptimizeMeshProResult(
                ok = false, mesh = mesh,
                inputVertices = inVerts, inputTriangles = inTris,
                outputVertices = inVerts, outputTriangles = inTris,
                resultError = 0f, usedNative = false,
                message = "Mesh has insufficient geometry."
            )
        }
        if (inVerts > MAX_PRO_VERTICES || inTris > MAX_PRO_TRIANGLES) {
            return OptimizeMeshProResult(
                ok = false, mesh = mesh,
                inputVertices = inVerts, inputTriangles = inTris,
                outputVertices = inVerts, outputTriangles = inTris,
                resultError = 0f, usedNative = false,
                message = "Mesh exceeds pro limit ($MAX_PRO_VERTICES verts / $MAX_PRO_TRIANGLES tris)."
            )
        }

        val safeTargetTris = if (targetTris <= 0) 0 else targetTris.coerceIn(4, inTris)
        val safeErr = targetError.let { if (it.isFinite()) it else 0.01f }.coerceIn(0.0001f, 0.5f)
        val safeWeld = weldEps.let { if (it.isFinite()) it else 0.0001f }.coerceIn(0f, 0.05f)

        if (hasNativeAccel) {
            val packed = runCatching {
                nativeOptimizeMeshPro(
                    positions = mesh.vertices,
                    normals = mesh.normals.takeIf { it.size >= inVerts * 3 },
                    uvs = mesh.uvs.takeIf { it.size >= inVerts * 2 },
                    indices = mesh.indices,
                    targetTris = safeTargetTris,
                    targetError = safeErr,
                    cacheOptimize = cacheOptimize,
                    overdrawOptimize = overdrawOptimize,
                    weldEps = safeWeld
                )
            }.getOrNull()

            if (packed != null) {
                val decoded = unpackMeshResult(packed)
                if (decoded != null) {
                    val (outMesh, stats, fstats) = decoded
                    val outV = stats.getOrElse(2) { outMesh.vertexCount }
                    val outT = stats.getOrElse(3) { outMesh.triangleCount }
                    val err = fstats.getOrElse(0) { 0f }
                    return OptimizeMeshProResult(
                        ok = true, mesh = outMesh,
                        inputVertices = inVerts, inputTriangles = inTris,
                        outputVertices = outV, outputTriangles = outT,
                        resultError = err, usedNative = true,
                        message = "meshoptimizer: $inTris -> $outT tris ($inVerts -> $outV verts, err=${"%.4f".format(err)})"
                    )
                }
            }
        }

        // Pure-Kotlin JVM/Robolectric fallback
        val fallbackMesh = if (safeTargetTris in 4 until inTris) {
            NativeModelingBridge.optimizeMeshLod(mesh, safeTargetTris)
        } else {
            mesh.copy(
                vertices = sanitizeFloats(mesh.vertices, 0f),
                normals = sanitizeNormals(mesh.normals, inVerts),
                uvs = sanitizeUvs(mesh.uvs, inVerts)
            ).bumpVersion()
        }
        return OptimizeMeshProResult(
            ok = fallbackMesh.triangleCount >= 1 && fallbackMesh.vertexCount >= 3,
            mesh = fallbackMesh,
            inputVertices = inVerts, inputTriangles = inTris,
            outputVertices = fallbackMesh.vertexCount, outputTriangles = fallbackMesh.triangleCount,
            resultError = 0f, usedNative = false,
            message = "optimize_mesh_pro (JVM fallback): $inTris -> ${fallbackMesh.triangleCount} tris"
        )
    }

    fun unwrapUvXatlas(
        mesh: MeshData,
        resolution: Int = 1024,
        padding: Int = 4,
        maxChartArea: Float = 0f,
        normalSeamWeight: Float = 4.0f
    ): UnwrapUvXatlasResult {
        val t0 = System.nanoTime()
        val inVerts = mesh.vertexCount
        val inTris = mesh.triangleCount
        if (inVerts < 3 || inTris < 1) {
            return UnwrapUvXatlasResult(
                ok = false, mesh = mesh,
                chartCount = 0, atlasWidth = 0, atlasHeight = 0, utilizationPercent = 0f,
                usedNative = false, elapsedMs = 0f,
                message = "Mesh has insufficient geometry for UV unwrapping."
            )
        }
        if (inVerts > MAX_PRO_VERTICES || inTris > MAX_PRO_TRIANGLES) {
            return UnwrapUvXatlasResult(
                ok = false, mesh = mesh,
                chartCount = 0, atlasWidth = 0, atlasHeight = 0, utilizationPercent = 0f,
                usedNative = false, elapsedMs = 0f,
                message = "Mesh exceeds pro UV limit ($MAX_PRO_VERTICES verts / $MAX_PRO_TRIANGLES tris)."
            )
        }

        val safeRes = resolution.coerceIn(256, 4096)
        val safePad = padding.coerceIn(0, 32)
        val safeMaxArea = max(0f, if (maxChartArea.isFinite()) maxChartArea else 0f)
        val safeNormalWt = (if (normalSeamWeight.isFinite()) normalSeamWeight else 4.0f).coerceIn(0f, 1000f)

        if (hasNativeAccel) {
            val packed = runCatching {
                nativeUnwrapUvXatlas(
                    positions = mesh.vertices,
                    normals = mesh.normals.takeIf { it.size >= inVerts * 3 },
                    uvs = mesh.uvs.takeIf { it.size >= inVerts * 2 },
                    indices = mesh.indices,
                    resolution = safeRes,
                    padding = safePad,
                    maxChartArea = safeMaxArea,
                    normalSeamWeight = safeNormalWt
                )
            }.getOrNull()

            if (packed != null) {
                val decoded = unpackMeshResult(packed)
                if (decoded != null) {
                    val (outMesh, stats, fstats) = decoded
                    val charts = stats.getOrElse(0) { 1 }
                    val aw = stats.getOrElse(1) { safeRes }
                    val ah = stats.getOrElse(2) { safeRes }
                    val util = fstats.getOrElse(0) { 0f }.let { if (it.isFinite()) it.coerceIn(0f, 100f) else 0f }
                    val elapsed = (System.nanoTime() - t0) / 1_000_000f
                    return UnwrapUvXatlasResult(
                        ok = true, mesh = outMesh,
                        chartCount = charts, atlasWidth = aw, atlasHeight = ah,
                        utilizationPercent = util, usedNative = true, elapsedMs = elapsed,
                        message = "xatlas: charts=$charts atlas=${aw}x$ah util=${"%.1f".format(util)}% (${"%.1f".format(elapsed)}ms)"
                    )
                }
            }
        }

        // Pure-Kotlin JVM/Robolectric fallback via existing deterministic auto-UV packer
        val bakerRes = safeRes.coerceIn(256, 2048)
        val uvOut = NativeUvBakerBridge.autoUvUnwrapAndPack(
            mesh = mesh,
            resolution = bakerRes,
            paddingPx = safePad,
            preRotateDeg = 90
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000f
        return UnwrapUvXatlasResult(
            ok = uvOut.mesh.triangleCount >= 1,
            mesh = uvOut.mesh,
            chartCount = uvOut.chartCount,
            atlasWidth = bakerRes,
            atlasHeight = bakerRes,
            utilizationPercent = uvOut.coveragePercent.let { if (it.isFinite()) it.coerceIn(0f, 100f) else 0f },
            usedNative = false,
            elapsedMs = elapsed,
            message = "unwrap_uv_xatlas (JVM fallback): charts=${uvOut.chartCount} util=${"%.1f".format(uvOut.coveragePercent)}%"
        )
    }

    fun booleanManifold(
        targetNode: SceneNode,
        cutterNode: SceneNode,
        mode: ManifoldBoolMode = ManifoldBoolMode.DIFFERENCE
    ): BooleanManifoldResult {
        val targetMesh = targetNode.mesh
        val cutterMesh = cutterNode.mesh
        if (targetMesh == null || cutterMesh == null ||
            targetMesh.triangleCount < 1 || cutterMesh.triangleCount < 1
        ) {
            return BooleanManifoldResult(
                ok = false,
                mesh = targetMesh ?: MeshData(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0)),
                inputTargetTriangles = targetMesh?.triangleCount ?: 0,
                inputCutterTriangles = cutterMesh?.triangleCount ?: 0,
                outputTriangles = targetMesh?.triangleCount ?: 0,
                mode = mode,
                usedNative = false,
                message = "Target or cutter has no mesh geometry."
            )
        }
        val tTris = targetMesh.triangleCount
        val cTris = cutterMesh.triangleCount
        if (targetMesh.vertexCount > MAX_PRO_VERTICES || cutterMesh.vertexCount > MAX_PRO_VERTICES ||
            tTris > MAX_PRO_TRIANGLES || cTris > MAX_PRO_TRIANGLES
        ) {
            return BooleanManifoldResult(
                ok = false, mesh = targetMesh,
                inputTargetTriangles = tTris, inputCutterTriangles = cTris,
                outputTriangles = tTris, mode = mode, usedNative = false,
                message = "Mesh exceeds manifold limit ($MAX_PRO_VERTICES verts / $MAX_PRO_TRIANGLES tris)."
            )
        }

        if (hasNativeAccel) {
            val targetMat = Math3D.createTrsMatrix(
                targetNode.transform.position, targetNode.transform.rotation, targetNode.transform.scale
            )
            val cutterMat = Math3D.createTrsMatrix(
                cutterNode.transform.position, cutterNode.transform.rotation, cutterNode.transform.scale
            )
            val targetWorldPos = transformPositions(targetMesh.vertices, targetMat)
            val cutterWorldPos = transformPositions(cutterMesh.vertices, cutterMat)

            val packed = runCatching {
                nativeBooleanManifold(
                    targetPositions = targetWorldPos,
                    targetIndices = targetMesh.indices,
                    cutterPositions = cutterWorldPos,
                    cutterIndices = cutterMesh.indices,
                    opCode = mode.opCode
                )
            }.getOrNull()

            if (packed != null) {
                val decoded = unpackMeshResult(packed)
                if (decoded != null) {
                    val (worldMesh, stats, _) = decoded
                    val invTarget = Math3D.invert(targetMat)
                    val localPos = transformPositions(worldMesh.vertices, invTarget)
                    val localNormals = recomputeAreaWeightedNormals(localPos, worldMesh.indices)
                    val localMesh = worldMesh.copy(
                        vertices = localPos,
                        normals = localNormals
                    ).bumpVersion()
                    val outTris = stats.getOrElse(2) { localMesh.triangleCount }
                    return BooleanManifoldResult(
                        ok = true,
                        mesh = localMesh,
                        inputTargetTriangles = tTris,
                        inputCutterTriangles = cTris,
                        outputTriangles = outTris,
                        mode = mode,
                        usedNative = true,
                        message = "manifold ${mode.name}: $tTris op $cTris -> $outTris tris"
                    )
                }
            }
        }

        // Pure-Kotlin JVM/Robolectric fallback (or non-manifold mesh fallback)
        val fallbackMesh = runCatching {
            NativeModelingBridge.booleanRemeshNodes(
                targetNode = targetNode,
                cutterNode = cutterNode,
                mode = mode.toRemeshMode(),
                smoothK = 0.0f,
                resolution = 32
            )
        }.getOrElse { targetMesh }

        val vc = fallbackMesh.vertexCount
        val safeMesh = fallbackMesh.copy(
            vertices = sanitizeFloats(fallbackMesh.vertices, 0f),
            normals = sanitizeNormals(fallbackMesh.normals, vc),
            uvs = sanitizeUvs(fallbackMesh.uvs, vc)
        ).bumpVersion()
        return BooleanManifoldResult(
            ok = safeMesh.triangleCount >= 1 && safeMesh.vertexCount >= 3,
            mesh = safeMesh,
            inputTargetTriangles = tTris,
            inputCutterTriangles = cTris,
            outputTriangles = safeMesh.triangleCount,
            mode = mode,
            usedNative = false,
            message = "boolean_manifold (fallback) ${mode.name}: $tTris op $cTris -> ${safeMesh.triangleCount} tris"
        )
    }

    private data class UnpackedResult(
        val mesh: MeshData,
        val stats: IntArray,
        val fstats: FloatArray
    )

    private fun unpackMeshResult(packed: Array<Any?>): UnpackedResult? {
        if (packed.size < 6) return null
        val pos = packed[0] as? FloatArray ?: return null
        val norm = packed[1] as? FloatArray ?: return null
        val uv = packed[2] as? FloatArray ?: return null
        val idx = packed[3] as? IntArray ?: return null
        val stats = packed[4] as? IntArray ?: IntArray(0)
        val fstats = packed[5] as? FloatArray ?: FloatArray(0)

        val vc = pos.size / 3
        if (vc < 3 || idx.size < 3 || (idx.size % 3) != 0) return null
        for (i in pos.indices) if (!pos[i].isFinite()) return null
        for (i in idx.indices) if (idx[i] !in 0 until vc) return null

        val safeNorm = sanitizeNormals(norm, vc)
        val safeUv = sanitizeUvs(uv, vc)
        val mesh = MeshData(
            vertices = pos,
            normals = safeNorm,
            uvs = safeUv,
            indices = idx
        ).bumpVersion()
        return UnpackedResult(mesh, stats, fstats)
    }

    private fun transformPositions(positions: FloatArray, mat: FloatArray): FloatArray {
        val vc = positions.size / 3
        val out = FloatArray(vc * 3)
        for (i in 0 until vc) {
            val i3 = i * 3
            val p = Math3D.transformPoint(mat, Vec3(positions[i3], positions[i3 + 1], positions[i3 + 2]))
            out[i3] = if (p.x.isFinite()) p.x else 0f
            out[i3 + 1] = if (p.y.isFinite()) p.y else 0f
            out[i3 + 2] = if (p.z.isFinite()) p.z else 0f
        }
        return out
    }

    private fun recomputeAreaWeightedNormals(positions: FloatArray, indices: IntArray): FloatArray {
        val vc = positions.size / 3
        val out = FloatArray(vc * 3)
        var t = 0
        while (t + 2 < indices.size) {
            val a = indices[t]
            val b = indices[t + 1]
            val c = indices[t + 2]
            if (a in 0 until vc && b in 0 until vc && c in 0 until vc) {
                val a3 = a * 3; val b3 = b * 3; val c3 = c * 3
                val abx = positions[b3] - positions[a3]
                val aby = positions[b3 + 1] - positions[a3 + 1]
                val abz = positions[b3 + 2] - positions[a3 + 2]
                val acx = positions[c3] - positions[a3]
                val acy = positions[c3 + 1] - positions[a3 + 1]
                val acz = positions[c3 + 2] - positions[a3 + 2]
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                if (nx.isFinite() && ny.isFinite() && nz.isFinite()) {
                    out[a3] += nx; out[a3 + 1] += ny; out[a3 + 2] += nz
                    out[b3] += nx; out[b3 + 1] += ny; out[b3 + 2] += nz
                    out[c3] += nx; out[c3 + 1] += ny; out[c3 + 2] += nz
                }
            }
            t += 3
        }
        for (v in 0 until vc) {
            val v3 = v * 3
            val x = out[v3]; val y = out[v3 + 1]; val z = out[v3 + 2]
            val lenSq = x * x + y * y + z * z
            if (lenSq > 1e-12f && lenSq.isFinite()) {
                val inv = 1f / sqrt(lenSq)
                out[v3] = x * inv; out[v3 + 1] = y * inv; out[v3 + 2] = z * inv
            } else {
                out[v3] = 0f; out[v3 + 1] = 1f; out[v3 + 2] = 0f
            }
        }
        return out
    }

    private fun sanitizeFloats(arr: FloatArray, fallback: Float): FloatArray {
        val out = arr.copyOf()
        for (i in out.indices) {
            if (!out[i].isFinite()) out[i] = fallback
        }
        return out
    }

    private fun sanitizeNormals(arr: FloatArray, vc: Int): FloatArray {
        val out = FloatArray(vc * 3)
        for (v in 0 until vc) {
            val v3 = v * 3
            val x = if (v3 + 2 < arr.size && arr[v3].isFinite()) arr[v3] else 0f
            val y = if (v3 + 2 < arr.size && arr[v3 + 1].isFinite()) arr[v3 + 1] else 1f
            val z = if (v3 + 2 < arr.size && arr[v3 + 2].isFinite()) arr[v3 + 2] else 0f
            val lenSq = x * x + y * y + z * z
            if (lenSq > 1e-12f && abs(lenSq).isFinite()) {
                val inv = 1f / sqrt(lenSq)
                out[v3] = x * inv; out[v3 + 1] = y * inv; out[v3 + 2] = z * inv
            } else {
                out[v3] = 0f; out[v3 + 1] = 1f; out[v3 + 2] = 0f
            }
        }
        return out
    }

    private fun sanitizeUvs(arr: FloatArray, vc: Int): FloatArray {
        val out = FloatArray(vc * 2)
        val n = minOf(out.size, arr.size)
        for (i in 0 until n) {
            out[i] = if (arr[i].isFinite()) arr[i] else 0f
        }
        return out
    }
}
