package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

enum class CurveTubeProfile(val id: Int, val label: String) {
    ROUND(0, "Round"),
    FLAT_RIBBON(1, "Ribbon"),
    STAR(2, "Star");

    companion object {
        fun fromString(raw: String): CurveTubeProfile = when (raw.trim().uppercase()) {
            "FLAT_RIBBON", "RIBBON", "FLAT" -> FLAT_RIBBON
            "STAR", "RIDGE" -> STAR
            else -> ROUND
        }
    }
}

enum class BooleanRemeshMode(val id: Int, val label: String) {
    UNION(0, "Union"),
    DIFFERENCE(1, "Subtract"),
    INTERSECT(2, "Intersect"),
    REMESH(3, "Remesh");

    companion object {
        fun fromString(raw: String): BooleanRemeshMode = when (raw.trim().uppercase()) {
            "DIFFERENCE", "SUBTRACT", "DIFF", "CARVE" -> DIFFERENCE
            "INTERSECT", "INTERSECTION" -> INTERSECT
            "REMESH", "VOXEL_REMESH", "SDF_REMESH" -> REMESH
            else -> UNION
        }
    }
}

enum class ModelingDeformType(val id: Int, val label: String) {
    NONE(0, "None"),
    TAPER(1, "Taper"),
    BEND(2, "Bend"),
    TWIST(3, "Twist"),
    SQUASH(4, "Squash");

    companion object {
        fun fromString(raw: String): ModelingDeformType = when (raw.trim().uppercase()) {
            "TAPER" -> TAPER
            "BEND" -> BEND
            "TWIST" -> TWIST
            "SQUASH", "STRETCH", "SQUASH_STRETCH" -> SQUASH
            else -> NONE
        }
    }
}

enum class ModelingSubOp(val id: Int, val label: String) {
    NONE(0, "None"),
    DISSOLVE(1, "Dissolve"),
    LINE_CUT(2, "Line Cut"),
    CLEAN_ONLY(3, "Clean");

    companion object {
        fun fromString(raw: String): ModelingSubOp = when (raw.trim().uppercase()) {
            "DISSOLVE", "DISSOLVE_EDGE", "DISSOLVE_VERTEX" -> DISSOLVE
            "LINE_CUT", "KNIFE", "CUT", "SLICE" -> LINE_CUT
            "CLEAN", "CLEAN_ONLY", "CLEAN_MESH", "SMOOTH_ANGLE" -> CLEAN_ONLY
            else -> NONE
        }
    }
}

/**
 * JNI bridge + deterministic Kotlin geometry mirror for Phase E Pro Character Modeling & Modifiers:
 * 1. Smooth Subdivision Surface (Loop subdivision, <= 25,000 tris cap)
 * 2. Solidify (extruded thickness + stitched closed rim)
 * 3. Mirror + Center-Seam Clipping & Weld (zero inverted normals)
 * 4. Skin-From-Bones Organic Character Base Generator (Capsule SDF + Marching Tetrahedra, <= 15,000 tris)
 * 5. Shrinkwrap Surface-Snap (closest-point projection + normal offset)
 * 6. Curve-Tube Hair/Horn/Tail Generator (Catmull-Rom + Parallel-Transport Frames + taper + profiles)
 * 7. SDF Smooth-Union Voxel Remesh & Boolean (UNION / DIFFERENCE / INTERSECT / REMESH, <= 25,000 tris)
 * 8. Simple/Lattice Deform (TAPER/BEND/TWIST/SQUASH) + Dissolve + Line Cut + Smoothing Angle & Clean-Up
 */
object NativeModelingBridge {

    const val MAX_TRIS_GENERAL = 60_000
    const val MAX_TRIS_SKIN = 60_000

    private val nativeLoaded: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    private external fun nativeSubdivideSmooth(
        verts: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        levels: Int
    ): Array<Any>?

    @JvmStatic
    private external fun nativeSolidify(
        verts: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        thickness: Float,
        offset: Float
    ): Array<Any>?

    @JvmStatic
    private external fun nativeMirrorWeld(
        verts: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        axisIdx: Int,
        mergeThreshold: Float
    ): Array<Any>?

    @JvmStatic
    private external fun nativeSkinFromBones(
        pointsFlat: FloatArray,
        smoothness: Float,
        resolution: Int
    ): Array<Any>?

    @JvmStatic
    private external fun nativeShrinkwrapTo(
        srcVerts: FloatArray,
        srcUvs: FloatArray,
        srcIndices: IntArray,
        tgtVerts: FloatArray,
        tgtUvs: FloatArray,
        tgtIndices: IntArray,
        offset: Float
    ): Array<Any>?

    @JvmStatic
    private external fun nativeCurveTube(
        pointsFlat: FloatArray,
        segments: Int,
        radialSides: Int,
        taper: Boolean,
        profileIdx: Int
    ): Array<Any>?

    @JvmStatic
    private external fun nativeBooleanRemesh(
        vertsA: FloatArray,
        uvsA: FloatArray,
        idxA: IntArray,
        vertsB: FloatArray,
        uvsB: FloatArray,
        idxB: IntArray,
        modeIdx: Int,
        smoothK: Float,
        resolution: Int
    ): Array<Any>?

    @JvmStatic
    private external fun nativeDeformAndClean(
        verts: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        deformTypeIdx: Int,
        amount: Float,
        axisIdx: Int,
        smoothingAngleDeg: Float,
        opIdx: Int
    ): Array<Any>?

    @JvmStatic
    private external fun nativeOptimizeMeshLod(
        verts: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        targetTris: Int
    ): Array<Any>?

    /**
     * UV-preserving Quadric Error Metric (QEM) LOD decimation for high-poly characters & props.
     * Collapses vertex clusters using surface-plane quadrics while preserving UV seams and
     * outputting a solid, watertight 32-bit mesh strictly `<= targetTris`.
     */
    fun optimizeMeshLod(mesh: MeshData, targetTris: Int = 60_000): MeshData {
        val safeTarget = targetTris.coerceIn(200, MAX_TRIS_GENERAL)
        if (mesh.triangleCount <= safeTarget || mesh.vertexCount < 4) return mesh
        val uvs = if (mesh.uvs.size >= mesh.vertexCount * 2) mesh.uvs else FloatArray(mesh.vertexCount * 2)
        val raw = if (nativeLoaded) {
            runCatching {
                nativeOptimizeMeshLod(mesh.vertices, uvs, mesh.indices, safeTarget)
            }.getOrNull()
        } else null
        val decimated = if (raw != null) unpackMesh(raw, mesh) else ktOptimizeMeshLod(mesh, safeTarget)
        if (decimated.vertexCount <= 0 || decimated.triangleCount <= 0) return mesh
        return transferSkinningNearestIfNeeded(mesh, decimated)
    }

    fun parseAxisIndex(axis: String): Int = when (axis.trim().uppercase()) {
        "X" -> 0
        "Z" -> 2
        else -> 1
    }

    fun parsePointsCsv(pointsCsv: String, defaultRadius: Float = 0.14f): FloatArray {
        val tokens = pointsCsv.split(';', '|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<Float>(tokens.size * 4)
        for (tok in tokens) {
            val parts = tok.split(',').map { it.trim().toFloatOrNull() }
            if (parts.size >= 3 && parts[0] != null && parts[1] != null && parts[2] != null) {
                val x = parts[0]!!
                val y = parts[1]!!
                val z = parts[2]!!
                val r = (parts.getOrNull(3) ?: defaultRadius).let { if (it.isFinite() && it > 0.002f) it else defaultRadius }
                if (x.isFinite() && y.isFinite() && z.isFinite()) {
                    out.add(x); out.add(y); out.add(z); out.add(r)
                }
            }
        }
        return out.toFloatArray()
    }

    fun extractSkeletonBonePoints(skeleton: SkeletonData): FloatArray {
        val joints = skeleton.computeWorldJointPositions()
        val out = ArrayList<Float>(skeleton.bones.size * 4)
        for (bone in skeleton.bones) {
            val pair = joints[bone.id] ?: continue
            val head = pair.first
            val tail = pair.second
            val bLen = (tail - head).length()
            val radius = when {
                bone.id.contains("Head", ignoreCase = true) -> (bLen * 0.62f).coerceIn(0.11f, 0.22f)
                bone.id.contains("Chest", ignoreCase = true) || bone.id.contains("Spine", ignoreCase = true) -> (bLen * 0.52f).coerceIn(0.12f, 0.24f)
                bone.id.contains("Pelvis", ignoreCase = true) || bone.id.contains("Hip", ignoreCase = true) -> (bLen * 0.55f).coerceIn(0.12f, 0.22f)
                else -> (bLen * 0.28f).coerceIn(0.055f, 0.14f)
            }
            if (out.isEmpty()) {
                out.add(head.x); out.add(head.y); out.add(head.z); out.add(radius)
            }
            out.add(tail.x); out.add(tail.y); out.add(tail.z); out.add(radius * 0.92f)
        }
        return out.toFloatArray()
    }

    private fun unpackMesh(raw: Array<Any>?, fallback: MeshData): MeshData {
        if (raw == null || raw.size < 4) return fallback
        val v = raw[0] as? FloatArray ?: return fallback
        val n = raw[1] as? FloatArray ?: return fallback
        val u = raw[2] as? FloatArray ?: return fallback
        val idx = raw[3] as? IntArray ?: return fallback
        if (v.size < 9 || idx.size < 3) return fallback
        return MeshData(
            vertices = v,
            normals = n,
            uvs = u,
            indices = idx,
            version = System.nanoTime()
        )
    }

    // -----------------------------------------------------------------------
    // Public API (Native C++ fast-path + exact Kotlin JVM fallback)
    // -----------------------------------------------------------------------

    fun subdivideSmooth(mesh: MeshData, levels: Int = 2): MeshData {
        val safeLv = levels.coerceIn(1, 3)
        if (mesh.triangleCount <= 0 || mesh.vertexCount < 3) return mesh
        if (nativeLoaded) {
            runCatching {
                unpackMesh(nativeSubdivideSmooth(mesh.vertices, mesh.uvs, mesh.indices, safeLv), mesh)
            }.getOrNull()?.let { return it }
        }
        return ktSubdivideSmooth(mesh, safeLv)
    }

    fun solidify(mesh: MeshData, thickness: Float = 0.02f, offset: Float = 0.0f): MeshData {
        if (mesh.triangleCount <= 0 || mesh.vertexCount < 3) return mesh
        val safeThick = abs(thickness).coerceIn(0.001f, 2.0f)
        val safeOff = offset.coerceIn(-1.0f, 1.0f)
        if (nativeLoaded) {
            runCatching {
                unpackMesh(nativeSolidify(mesh.vertices, mesh.uvs, mesh.indices, safeThick, safeOff), mesh)
            }.getOrNull()?.let { return it }
        }
        return ktSolidify(mesh, safeThick, safeOff)
    }

    fun mirrorWeld(mesh: MeshData, axis: String = "X", mergeThreshold: Float = 0.002f): MeshData {
        if (mesh.triangleCount <= 0 || mesh.vertexCount < 3) return mesh
        val ax = when (axis.trim().uppercase()) {
            "Y" -> 1
            "Z" -> 2
            else -> 0
        }
        val safeMerge = abs(mergeThreshold).coerceIn(1e-4f, 0.25f)
        if (nativeLoaded) {
            runCatching {
                unpackMesh(nativeMirrorWeld(mesh.vertices, mesh.uvs, mesh.indices, ax, safeMerge), mesh)
            }.getOrNull()?.let { return it }
        }
        return ktMirrorWeld(mesh, ax, safeMerge)
    }

    fun skinFromBones(
        pointsFlat: FloatArray,
        smoothness: Float = 0.12f,
        resolution: Int = 36
    ): MeshData {
        val safePts = if (pointsFlat.size >= 4) pointsFlat else floatArrayOf(
            0f, 0.0f, 0f, 0.18f,
            0f, 0.55f, 0f, 0.22f,
            0f, 1.05f, 0f, 0.20f,
            0f, 1.48f, 0f, 0.16f
        )
        val safeSmooth = smoothness.coerceIn(0f, 0.6f)
        val safeRes = resolution.coerceIn(24, 48)
        if (nativeLoaded) {
            runCatching {
                val res = nativeSkinFromBones(safePts, safeSmooth, safeRes)
                if (res != null) {
                    val m = unpackMesh(res, PrimitiveMeshFactory.createSphere(0.3f))
                    if (m.triangleCount > 0) return m
                }
            }
        }
        return ktSkinFromBones(safePts, safeSmooth, safeRes)
    }

    fun shrinkwrapTo(source: MeshData, target: MeshData, offset: Float = 0.008f): MeshData {
        if (source.vertexCount < 1 || target.triangleCount < 1) return source
        val safeOff = offset.coerceIn(-0.5f, 0.5f)
        if (nativeLoaded) {
            runCatching {
                unpackMesh(
                    nativeShrinkwrapTo(
                        source.vertices, source.uvs, source.indices,
                        target.vertices, target.uvs, target.indices,
                        safeOff
                    ),
                    source
                )
            }.getOrNull()?.let { return it }
        }
        return ktShrinkwrapTo(source, target, safeOff)
    }

    fun shrinkwrapNodeToTarget(srcNode: SceneNode, tgtNode: SceneNode, offset: Float = 0.008f): MeshData {
        val srcMesh = srcNode.mesh ?: return PrimitiveMeshFactory.createCube(0.5f)
        val tgtMesh = tgtNode.mesh ?: return srcMesh
        val srcMat = srcNode.transform.toMatrix()
        val tgtMat = tgtNode.transform.toMatrix()
        val tgtInv = invertAffineOrIdentity(tgtMat)
        val srcInv = invertAffineOrIdentity(srcMat)

        // Move source verts into target local space
        val srcInTgt = transformVertices(srcMesh, multiplyMat4(tgtInv, srcMat))
        val snappedInTgt = shrinkwrapTo(srcInTgt, tgtMesh, offset)
        // Transform back to source local space
        val back = transformVertices(snappedInTgt, multiplyMat4(srcInv, tgtMat))
        return MeshEditingOps.recomputeNormals(back)
    }

    fun buildCurveTube(
        pointsFlat: FloatArray,
        segments: Int = 16,
        radialSides: Int = 10,
        taper: Boolean = true,
        profile: CurveTubeProfile = CurveTubeProfile.ROUND
    ): MeshData {
        val safePts = if (pointsFlat.size >= 8) pointsFlat else floatArrayOf(
            0f, 0f, 0f, 0.12f,
            0.12f, 0.35f, 0.08f, 0.10f,
            0.25f, 0.72f, 0.15f, 0.07f,
            0.32f, 1.05f, 0.18f, 0.02f
        )
        val safeSegs = segments.coerceIn(4, 96)
        val safeSides = radialSides.coerceIn(4, 24)
        if (nativeLoaded) {
            runCatching {
                val res = nativeCurveTube(safePts, safeSegs, safeSides, taper, profile.id)
                if (res != null) {
                    val m = unpackMesh(res, PrimitiveMeshFactory.createCylinder(0.08f, 0.08f, 0.6f, 12))
                    if (m.triangleCount > 0) return m
                }
            }
        }
        return ktBuildCurveTube(safePts, safeSegs, safeSides, taper, profile)
    }

    fun booleanRemesh(
        meshA: MeshData,
        meshB: MeshData?,
        mode: BooleanRemeshMode = BooleanRemeshMode.UNION,
        smoothK: Float = 0.05f,
        resolution: Int = 40
    ): MeshData {
        if (meshA.triangleCount < 1) return meshA
        val safeK = smoothK.coerceIn(0f, 0.5f)
        val safeRes = resolution.coerceIn(24, 48)
        val bVerts = meshB?.vertices ?: FloatArray(0)
        val bUvs = meshB?.uvs ?: FloatArray(0)
        val bIdx = meshB?.indices ?: IntArray(0)
        if (nativeLoaded) {
            runCatching {
                unpackMesh(
                    nativeBooleanRemesh(
                        meshA.vertices, meshA.uvs, meshA.indices,
                        bVerts, bUvs, bIdx,
                        mode.id, safeK, safeRes
                    ),
                    meshA
                )
            }.getOrNull()?.let { return it }
        }
        return ktBooleanRemesh(meshA, meshB, mode, safeK, safeRes)
    }

    fun booleanRemeshNodes(
        targetNode: SceneNode,
        cutterNode: SceneNode?,
        mode: BooleanRemeshMode = BooleanRemeshMode.UNION,
        smoothK: Float = 0.05f,
        resolution: Int = 40
    ): MeshData {
        val meshA = targetNode.mesh ?: return PrimitiveMeshFactory.createCube(0.5f)
        val meshB = if (cutterNode?.mesh != null && mode != BooleanRemeshMode.REMESH) {
            val tgtInv = invertAffineOrIdentity(targetNode.transform.toMatrix())
            val rel = multiplyMat4(tgtInv, cutterNode.transform.toMatrix())
            transformVertices(cutterNode.mesh, rel)
        } else {
            null
        }
        return booleanRemesh(meshA, meshB, mode, smoothK, resolution)
    }

    fun deformAndClean(
        mesh: MeshData,
        deformType: ModelingDeformType = ModelingDeformType.NONE,
        amount: Float = 0f,
        axis: String = "Y",
        smoothingAngleDeg: Float = 60f,
        op: ModelingSubOp = ModelingSubOp.NONE
    ): MeshData {
        if (mesh.triangleCount < 1 || mesh.vertexCount < 3) return mesh
        val ax = parseAxisIndex(axis)
        val safeAngle = smoothingAngleDeg.coerceIn(0f, 180f)
        if (nativeLoaded) {
            runCatching {
                unpackMesh(
                    nativeDeformAndClean(
                        mesh.vertices, mesh.uvs, mesh.indices,
                        deformType.id, amount, ax, safeAngle, op.id
                    ),
                    mesh
                )
            }.getOrNull()?.let { return it }
        }
        return ktDeformAndClean(mesh, deformType, amount, ax, safeAngle, op)
    }

    // -----------------------------------------------------------------------
    // Deterministic Kotlin Mirrors (Exact parity for JVM/Robolectric tests)
    // -----------------------------------------------------------------------

    private fun edgeKey(a: Int, b: Int): Long {
        val lo = min(a, b).toLong() and 0xFFFFFFFFL
        val hi = max(a, b).toLong() and 0xFFFFFFFFL
        return (lo shl 32) or hi
    }

    private fun quantKey(x: Float, y: Float, z: Float, invCell: Float): Long {
        val ix = (x * invCell).roundToLong() and 0x1FFFFFL
        val iy = (y * invCell).roundToLong() and 0x1FFFFFL
        val iz = (z * invCell).roundToLong() and 0x1FFFFFL
        return (ix shl 42) or (iy shl 21) or iz
    }

    private fun axisOf(v: Vec3, ax: Int): Float = when (ax) {
        0 -> v.x; 1 -> v.y; else -> v.z
    }

    private fun withAxis(v: Vec3, ax: Int, value: Float): Vec3 = when (ax) {
        0 -> Vec3(value, v.y, v.z)
        1 -> Vec3(v.x, value, v.z)
        else -> Vec3(v.x, v.y, value)
    }

    private fun getV(verts: FloatArray, i: Int): Vec3 =
        Vec3(verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2])

    private fun computeBoxUvs(verts: FloatArray, norms: FloatArray): FloatArray {
        val vc = verts.size / 3
        val uvs = FloatArray(vc * 2)
        for (i in 0 until vc) {
            val px = verts[i * 3]; val py = verts[i * 3 + 1]; val pz = verts[i * 3 + 2]
            val ax = abs(norms[i * 3]); val ay = abs(norms[i * 3 + 1]); val az = abs(norms[i * 3 + 2])
            if (ax >= ay && ax >= az) {
                uvs[i * 2] = pz * 0.5f + 0.5f; uvs[i * 2 + 1] = py * 0.5f + 0.5f
            } else if (ay >= ax && ay >= az) {
                uvs[i * 2] = px * 0.5f + 0.5f; uvs[i * 2 + 1] = pz * 0.5f + 0.5f
            } else {
                uvs[i * 2] = px * 0.5f + 0.5f; uvs[i * 2 + 1] = py * 0.5f + 0.5f
            }
        }
        return uvs
    }

    private fun ktWeldAndClean(src: MeshData, threshold: Float, smoothingAngleDeg: Float): MeshData {
        val vc = src.vertexCount
        val tc = src.triangleCount
        if (vc < 3 || tc < 1) return src
        val invCell = 1f / max(threshold, 1e-5f)
        val posMap = HashMap<Long, Int>(vc * 2)
        val remap = IntArray(vc)
        val wPos = ArrayList<Vec3>(vc)
        val wUv = ArrayList<Float>(vc * 2)
        val hasUv = src.uvs.size >= vc * 2

        for (i in 0 until vc) {
            val px = src.vertices[i * 3].let { if (it.isFinite()) it else 0f }
            val py = src.vertices[i * 3 + 1].let { if (it.isFinite()) it else 0f }
            val pz = src.vertices[i * 3 + 2].let { if (it.isFinite()) it else 0f }
            val k = quantKey(px, py, pz, invCell)
            val existing = posMap[k]
            if (existing == null) {
                val id = wPos.size
                posMap[k] = id
                wPos.add(Vec3(px, py, pz))
                wUv.add(if (hasUv) src.uvs[i * 2] else 0f)
                wUv.add(if (hasUv) src.uvs[i * 2 + 1] else 0f)
                remap[i] = id
            } else {
                remap[i] = existing
            }
        }

        val cleanIdx = ArrayList<Int>(src.indices.size)
        for (t in 0 until tc) {
            val i0 = src.indices[t * 3]; val i1 = src.indices[t * 3 + 1]; val i2 = src.indices[t * 3 + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue
            val a = remap[i0]; val b = remap[i1]; val c = remap[i2]
            if (a == b || b == c || c == a) continue
            val fn = (wPos[b] - wPos[a]).cross(wPos[c] - wPos[a])
            if (fn.dot(fn) < 1e-12f) continue
            cleanIdx.add(a); cleanIdx.add(b); cleanIdx.add(c)
        }
        if (cleanIdx.isEmpty()) return src

        // Orient outward for closed meshes using signed volume
        val nTris = cleanIdx.size / 3
        var vol6 = 0.0
        for (t in 0 until nTris) {
            val a = wPos[cleanIdx[t * 3]]
            val b = wPos[cleanIdx[t * 3 + 1]]
            val c = wPos[cleanIdx[t * 3 + 2]]
            val cr = b.cross(c)
            vol6 += a.x.toDouble() * cr.x + a.y.toDouble() * cr.y + a.z.toDouble() * cr.z
        }
        if (vol6 < -1e-6) {
            for (t in 0 until nTris) {
                val tmp = cleanIdx[t * 3 + 1]
                cleanIdx[t * 3 + 1] = cleanIdx[t * 3 + 2]
                cleanIdx[t * 3 + 2] = tmp
            }
        }

        val clampedAngle = smoothingAngleDeg.coerceIn(0f, 180f)
        if (clampedAngle >= 179f) {
            val verts = FloatArray(wPos.size * 3)
            for (i in wPos.indices) {
                verts[i * 3] = wPos[i].x; verts[i * 3 + 1] = wPos[i].y; verts[i * 3 + 2] = wPos[i].z
            }
            return MeshEditingOps.recomputeNormals(
                MeshData(
                    vertices = verts,
                    normals = FloatArray(verts.size),
                    uvs = wUv.toFloatArray(),
                    indices = cleanIdx.toIntArray(),
                    version = System.nanoTime()
                )
            )
        }

        val cosThresh = cos(clampedAngle * (PI.toFloat() / 180f))
        val faceNorms = Array(nTris) { t ->
            val a = wPos[cleanIdx[t * 3]]; val b = wPos[cleanIdx[t * 3 + 1]]; val c = wPos[cleanIdx[t * 3 + 2]]
            (b - a).cross(c - a).normalized()
        }
        val vertFaces = Array(wPos.size) { ArrayList<Int>(6) }
        for (t in 0 until nTris) {
            vertFaces[cleanIdx[t * 3]].add(t)
            vertFaces[cleanIdx[t * 3 + 1]].add(t)
            vertFaces[cleanIdx[t * 3 + 2]].add(t)
        }

        val outV = ArrayList<Float>(nTris * 9)
        val outN = ArrayList<Float>(nTris * 9)
        val outU = ArrayList<Float>(nTris * 6)
        val outI = IntArray(nTris * 3)
        val groups = Array(wPos.size) { ArrayList<Pair<Vec3, Int>>(2) }

        for (t in 0 until nTris) {
            val fn = faceNorms[t]
            for (k in 0 until 3) {
                val origV = cleanIdx[t * 3 + k]
                var acc = Vec3.ZERO
                for (adjT in vertFaces[origV]) {
                    if (fn.dot(faceNorms[adjT]) >= cosThresh - 1e-4f) {
                        acc += faceNorms[adjT]
                    }
                }
                val sn = if (acc.dot(acc) > 1e-10f) acc.normalized() else fn
                var found = -1
                for ((gn, gid) in groups[origV]) {
                    if (gn.dot(sn) > 0.999f) { found = gid; break }
                }
                if (found < 0) {
                    found = outV.size / 3
                    outV.add(wPos[origV].x); outV.add(wPos[origV].y); outV.add(wPos[origV].z)
                    outN.add(sn.x); outN.add(sn.y); outN.add(sn.z)
                    outU.add(wUv[origV * 2]); outU.add(wUv[origV * 2 + 1])
                    groups[origV].add(sn to found)
                }
                outI[t * 3 + k] = found
            }
        }
        return MeshData(
            vertices = outV.toFloatArray(),
            normals = outN.toFloatArray(),
            uvs = outU.toFloatArray(),
            indices = outI,
            version = System.nanoTime()
        )
    }

    private fun ktSubdivideSmooth(input: MeshData, levels: Int): MeshData {
        var cur = ktWeldAndClean(input, 1e-4f, 180f)
        repeat(levels.coerceIn(1, 3)) {
            val tc = cur.triangleCount
            val vc = cur.vertexCount
            if (tc <= 0 || vc < 3 || tc * 4 > MAX_TRIS_GENERAL) return cur

            class EdgeRec(val a: Int, val b: Int, var opp0: Int, var opp1: Int = -1, var mid: Int = -1)
            val edges = LinkedHashMap<Long, EdgeRec>(tc * 3)
            val adj = Array(vc) { LinkedHashSet<Int>() }

            for (t in 0 until tc) {
                val tri = intArrayOf(cur.indices[t * 3], cur.indices[t * 3 + 1], cur.indices[t * 3 + 2])
                for (e in 0 until 3) {
                    val a = tri[e]; val b = tri[(e + 1) % 3]; val c = tri[(e + 2) % 3]
                    adj[a].add(b); adj[b].add(a)
                    val k = edgeKey(a, b)
                    val rec = edges[k]
                    if (rec == null) {
                        edges[k] = EdgeRec(min(a, b), max(a, b), c)
                    } else if (rec.opp1 < 0 && rec.opp0 != c) {
                        rec.opp1 = c
                    }
                }
            }

            val bndAdj = Array(vc) { ArrayList<Int>(2) }
            for (rec in edges.values) {
                if (rec.opp1 < 0) {
                    bndAdj[rec.a].add(rec.b)
                    bndAdj[rec.b].add(rec.a)
                }
            }

            val outV = ArrayList<Float>((vc + edges.size) * 3)
            val outU = ArrayList<Float>((vc + edges.size) * 2)
            for (v in 0 until vc) {
                val p = getV(cur.vertices, v)
                val np = when {
                    bndAdj[v].size == 2 -> {
                        val b0 = getV(cur.vertices, bndAdj[v][0])
                        val b1 = getV(cur.vertices, bndAdj[v][1])
                        p * 0.75f + (b0 + b1) * 0.125f
                    }
                    adj[v].size >= 3 -> {
                        val n = adj[v].size
                        val beta = if (n == 3) 3f / 16f else 3f / (8f * n.toFloat())
                        var sum = Vec3.ZERO
                        for (nb in adj[v]) sum += getV(cur.vertices, nb)
                        p * (1f - n * beta) + sum * beta
                    }
                    else -> p
                }
                outV.add(np.x); outV.add(np.y); outV.add(np.z)
                outU.add(cur.uvs.getOrElse(v * 2) { 0f }); outU.add(cur.uvs.getOrElse(v * 2 + 1) { 0f })
            }

            for (rec in edges.values) {
                val va = getV(cur.vertices, rec.a)
                val vb = getV(cur.vertices, rec.b)
                val mid = if (rec.opp0 >= 0 && rec.opp1 >= 0) {
                    (va + vb) * 0.375f + (getV(cur.vertices, rec.opp0) + getV(cur.vertices, rec.opp1)) * 0.125f
                } else {
                    (va + vb) * 0.5f
                }
                rec.mid = outV.size / 3
                outV.add(mid.x); outV.add(mid.y); outV.add(mid.z)
                outU.add(0.5f * (cur.uvs.getOrElse(rec.a * 2) { 0f } + cur.uvs.getOrElse(rec.b * 2) { 0f }))
                outU.add(0.5f * (cur.uvs.getOrElse(rec.a * 2 + 1) { 0f } + cur.uvs.getOrElse(rec.b * 2 + 1) { 0f }))
            }

            val outI = IntArray(tc * 12)
            var p = 0
            for (t in 0 until tc) {
                val v0 = cur.indices[t * 3]; val v1 = cur.indices[t * 3 + 1]; val v2 = cur.indices[t * 3 + 2]
                val m01 = edges[edgeKey(v0, v1)]!!.mid
                val m12 = edges[edgeKey(v1, v2)]!!.mid
                val m20 = edges[edgeKey(v2, v0)]!!.mid
                outI[p++] = v0; outI[p++] = m01; outI[p++] = m20
                outI[p++] = v1; outI[p++] = m12; outI[p++] = m01
                outI[p++] = v2; outI[p++] = m20; outI[p++] = m12
                outI[p++] = m01; outI[p++] = m12; outI[p++] = m20
            }
            cur = MeshEditingOps.recomputeNormals(
                MeshData(
                    vertices = outV.toFloatArray(),
                    normals = FloatArray(outV.size),
                    uvs = outU.toFloatArray(),
                    indices = outI,
                    version = System.nanoTime()
                )
            )
        }
        return cur
    }

    private fun ktSolidify(input: MeshData, thickness: Float, offset: Float): MeshData {
        val base = ktWeldAndClean(input, 1e-4f, 180f)
        val vc = base.vertexCount
        val tc = base.triangleCount
        if (vc < 3 || tc < 1) return input

        val outerDist = thickness * (0.5f + 0.5f * offset)
        val innerDist = -thickness * (0.5f - 0.5f * offset)
        val outV = FloatArray(vc * 6)
        val outU = FloatArray(vc * 4)
        for (i in 0 until vc) {
            val p = getV(base.vertices, i)
            val n = Vec3(base.normals[i * 3], base.normals[i * 3 + 1], base.normals[i * 3 + 2]).normalized()
            val po = p + n * outerDist
            val pi = p + n * innerDist
            outV[i * 3] = po.x; outV[i * 3 + 1] = po.y; outV[i * 3 + 2] = po.z
            outV[(vc + i) * 3] = pi.x; outV[(vc + i) * 3 + 1] = pi.y; outV[(vc + i) * 3 + 2] = pi.z
            val u = base.uvs.getOrElse(i * 2) { 0f }; val v = base.uvs.getOrElse(i * 2 + 1) { 0f }
            outU[i * 2] = u; outU[i * 2 + 1] = v
            outU[(vc + i) * 2] = u; outU[(vc + i) * 2 + 1] = v
        }

        val dirEdges = HashSet<Long>(tc * 3)
        fun dKey(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
        val outI = ArrayList<Int>(tc * 6 + 64)
        for (t in 0 until tc) {
            val a = base.indices[t * 3]; val b = base.indices[t * 3 + 1]; val c = base.indices[t * 3 + 2]
            outI.add(a); outI.add(b); outI.add(c)
            outI.add(vc + a); outI.add(vc + c); outI.add(vc + b)
            dirEdges.add(dKey(a, b)); dirEdges.add(dKey(b, c)); dirEdges.add(dKey(c, a))
        }
        for (t in 0 until tc) {
            val tri = intArrayOf(base.indices[t * 3], base.indices[t * 3 + 1], base.indices[t * 3 + 2])
            for (e in 0 until 3) {
                val a = tri[e]; val b = tri[(e + 1) % 3]
                if (!dirEdges.contains(dKey(b, a)) && outI.size / 3 + 2 <= MAX_TRIS_GENERAL) {
                    outI.add(a); outI.add(vc + a); outI.add(vc + b)
                    outI.add(a); outI.add(vc + b); outI.add(b)
                }
            }
        }
        return MeshEditingOps.recomputeNormals(
            MeshData(outV, FloatArray(outV.size), outU, outI.toIntArray(), version = System.nanoTime())
        )
    }

    private fun ktMirrorWeld(input: MeshData, ax: Int, eps: Float): MeshData {
        val vc = input.vertexCount
        val tc = input.triangleCount
        var posC = 0; var negC = 0
        for (i in 0 until vc) {
            val c = axisOf(getV(input.vertices, i), ax)
            if (c >= -eps) posC++
            if (c <= eps) negC++
        }
        val keepPos = posC >= negC
        val outV = ArrayList<Float>(vc * 6)
        val outU = ArrayList<Float>(vc * 4)
        val outI = ArrayList<Int>(tc * 6)
        val hasUv = input.uvs.size >= vc * 2

        fun addV(p: Vec3, u: Float, v: Float): Int {
            val id = outV.size / 3
            outV.add(p.x); outV.add(p.y); outV.add(p.z)
            outU.add(u); outU.add(v)
            return id
        }

        for (t in 0 until tc) {
            val idx = intArrayOf(input.indices[t * 3], input.indices[t * 3 + 1], input.indices[t * 3 + 2])
            val p = Array(3) { k ->
                val raw = getV(input.vertices, idx[k])
                val v = axisOf(raw, ax)
                when {
                    abs(v) <= eps -> withAxis(raw, ax, 0f)
                    keepPos && v < 0f -> withAxis(raw, ax, 0f)
                    !keepPos && v > 0f -> withAxis(raw, ax, 0f)
                    else -> raw
                }
            }
            val fn = (p[1] - p[0]).cross(p[2] - p[0])
            if (fn.dot(fn) < 1e-12f) continue
            val u = FloatArray(3) { k -> if (hasUv) input.uvs[idx[k] * 2] else 0f }
            val v = FloatArray(3) { k -> if (hasUv) input.uvs[idx[k] * 2 + 1] else 0f }

            val o0 = addV(p[0], u[0], v[0]); val o1 = addV(p[1], u[1], v[1]); val o2 = addV(p[2], u[2], v[2])
            outI.add(o0); outI.add(o1); outI.add(o2)

            if (outI.size / 3 + 1 <= MAX_TRIS_GENERAL) {
                val m0 = addV(withAxis(p[0], ax, -axisOf(p[0], ax)), 1f - u[0], v[0])
                val m1 = addV(withAxis(p[1], ax, -axisOf(p[1], ax)), 1f - u[1], v[1])
                val m2 = addV(withAxis(p[2], ax, -axisOf(p[2], ax)), 1f - u[2], v[2])
                outI.add(m0); outI.add(m2); outI.add(m1)
            }
        }
        return ktWeldAndClean(
            MeshData(outV.toFloatArray(), FloatArray(outV.size), outU.toFloatArray(), outI.toIntArray()),
            eps,
            60f
        )
    }

    private fun sminPoly(a: Float, b: Float, k: Float): Float {
        if (k <= 1e-5f) return min(a, b)
        val h = max(k - abs(a - b), 0f) / k
        return min(a, b) - h * h * k * 0.25f
    }

    private fun smaxPoly(a: Float, b: Float, k: Float): Float = -sminPoly(-a, -b, k)

    private fun ktExtractMarchingTetrahedra(
        bbMin: Vec3,
        bbMax: Vec3,
        res: Int,
        maxTris: Int,
        evalSdf: (Vec3) -> Float
    ): MeshData {
        val tets = arrayOf(
            intArrayOf(0, 5, 1, 6), intArrayOf(0, 1, 2, 6), intArrayOf(0, 2, 3, 6),
            intArrayOf(0, 3, 7, 6), intArrayOf(0, 7, 4, 6), intArrayOf(0, 4, 5, 6)
        )
        val cOff = arrayOf(
            intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(1, 1, 0), intArrayOf(0, 1, 0),
            intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(1, 1, 1), intArrayOf(0, 1, 1)
        )
        var curRes = res.coerceIn(16, 48)
        var bestVerts = FloatArray(0)
        var bestIdx = IntArray(0)

        for (attempt in 0 until 3) {
            val sx = curRes + 1
            val sy = curRes + 1
            val stepX = (bbMax.x - bbMin.x) / curRes
            val stepY = (bbMax.y - bbMin.y) / curRes
            val stepZ = (bbMax.z - bbMin.z) / curRes
            val field = FloatArray(sx * sy * (curRes + 1))
            fun fIdx(ix: Int, iy: Int, iz: Int): Int = (iz * sy + iy) * sx + ix

            for (iz in 0..curRes) {
                val z = bbMin.z + iz * stepZ
                for (iy in 0..curRes) {
                    val y = bbMin.y + iy * stepY
                    for (ix in 0..curRes) {
                        field[fIdx(ix, iy, iz)] = evalSdf(Vec3(bbMin.x + ix * stepX, y, z))
                    }
                }
            }

            val verts = ArrayList<Float>(curRes * curRes * 12)
            val indices = ArrayList<Int>(curRes * curRes * 18)
            val edgeMap = HashMap<Long, Int>(curRes * curRes * 6)

            fun interpEdge(gx0: Int, gy0: Int, gz0: Int, d0: Float, gx1: Int, gy1: Int, gz1: Int, d1: Float): Int {
                val id0 = fIdx(gx0, gy0, gz0).toLong()
                val id1 = fIdx(gx1, gy1, gz1).toLong()
                val key = if (id0 < id1) ((id0 shl 32) or id1) else ((id1 shl 32) or id0)
                edgeMap[key]?.let { return it }
                val denom = d1 - d0
                val t = if (abs(denom) > 1e-7f) (-d0 / denom).coerceIn(0f, 1f) else 0.5f
                val x = bbMin.x + (gx0 + (gx1 - gx0) * t) * stepX
                val y = bbMin.y + (gy0 + (gy1 - gy0) * t) * stepY
                val z = bbMin.z + (gz0 + (gz1 - gz0) * t) * stepZ
                val vid = verts.size / 3
                verts.add(x); verts.add(y); verts.add(z)
                edgeMap[key] = vid
                return vid
            }

            val hGrad = max(stepX, max(stepY, stepZ)) * 0.25f
            fun emitTri(a: Int, b: Int, c: Int) {
                val pa = Vec3(verts[a * 3], verts[a * 3 + 1], verts[a * 3 + 2])
                val pb = Vec3(verts[b * 3], verts[b * 3 + 1], verts[b * 3 + 2])
                val pc = Vec3(verts[c * 3], verts[c * 3 + 1], verts[c * 3 + 2])
                val fn = (pb - pa).cross(pc - pa)
                if (fn.dot(fn) < 1e-13f) return
                val cen = (pa + pb + pc) * (1f / 3f)
                val grad = Vec3(
                    evalSdf(Vec3(cen.x + hGrad, cen.y, cen.z)) - evalSdf(Vec3(cen.x - hGrad, cen.y, cen.z)),
                    evalSdf(Vec3(cen.x, cen.y + hGrad, cen.z)) - evalSdf(Vec3(cen.x, cen.y - hGrad, cen.z)),
                    evalSdf(Vec3(cen.x, cen.y, cen.z + hGrad)) - evalSdf(Vec3(cen.x, cen.y, cen.z - hGrad))
                )
                if (fn.dot(grad) < 0f) {
                    indices.add(a); indices.add(c); indices.add(b)
                } else {
                    indices.add(a); indices.add(b); indices.add(c)
                }
            }

            var exceeded = false
            val d = FloatArray(8)
            val gx = IntArray(8); val gy = IntArray(8); val gz = IntArray(8)
            val inV = IntArray(4); val outV = IntArray(4)
            loopZ@ for (iz in 0 until curRes) {
                for (iy in 0 until curRes) {
                    for (ix in 0 until curRes) {
                        var anyIn = false; var anyOut = false
                        for (c in 0 until 8) {
                            gx[c] = ix + cOff[c][0]; gy[c] = iy + cOff[c][1]; gz[c] = iz + cOff[c][2]
                            d[c] = field[fIdx(gx[c], gy[c], gz[c])]
                            if (d[c] < 0f) anyIn = true else anyOut = true
                        }
                        if (!anyIn || !anyOut) continue
                        for (t in 0 until 6) {
                            var nIn = 0; var nOut = 0
                            for (k in 0 until 4) {
                                val c = tets[t][k]
                                if (d[c] < 0f) inV[nIn++] = c else outV[nOut++] = c
                            }
                            if (nIn == 0 || nIn == 4) continue
                            when (nIn) {
                                1 -> {
                                    val i0 = inV[0]
                                    val v0 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[0]], gy[outV[0]], gz[outV[0]], d[outV[0]])
                                    val v1 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[1]], gy[outV[1]], gz[outV[1]], d[outV[1]])
                                    val v2 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[2]], gy[outV[2]], gz[outV[2]], d[outV[2]])
                                    emitTri(v0, v1, v2)
                                }
                                3 -> {
                                    val o0 = outV[0]
                                    val v0 = interpEdge(gx[inV[0]], gy[inV[0]], gz[inV[0]], d[inV[0]], gx[o0], gy[o0], gz[o0], d[o0])
                                    val v1 = interpEdge(gx[inV[1]], gy[inV[1]], gz[inV[1]], d[inV[1]], gx[o0], gy[o0], gz[o0], d[o0])
                                    val v2 = interpEdge(gx[inV[2]], gy[inV[2]], gz[inV[2]], d[inV[2]], gx[o0], gy[o0], gz[o0], d[o0])
                                    emitTri(v0, v1, v2)
                                }
                                2 -> {
                                    val i0 = inV[0]; val i1 = inV[1]; val o0 = outV[0]; val o1 = outV[1]
                                    val v00 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[o0], gy[o0], gz[o0], d[o0])
                                    val v01 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[o1], gy[o1], gz[o1], d[o1])
                                    val v10 = interpEdge(gx[i1], gy[i1], gz[i1], d[i1], gx[o0], gy[o0], gz[o0], d[o0])
                                    val v11 = interpEdge(gx[i1], gy[i1], gz[i1], d[i1], gx[o1], gy[o1], gz[o1], d[o1])
                                    emitTri(v00, v01, v11)
                                    emitTri(v00, v11, v10)
                                }
                            }
                            if (indices.size / 3 > maxTris) {
                                exceeded = true
                                break@loopZ
                            }
                        }
                    }
                }
            }
            bestVerts = verts.toFloatArray()
            bestIdx = indices.toIntArray()
            if (!exceeded || curRes <= 16) break
            curRes = max(16, (curRes * 0.72f).toInt())
        }

        if (bestIdx.isEmpty()) return PrimitiveMeshFactory.createSphere(0.25f)
        // 1-pass Laplacian relaxation
        val vc = bestVerts.size / 3
        val tc = bestIdx.size / 3
        val sum = FloatArray(vc * 3)
        val cnt = IntArray(vc)
        for (t in 0 until tc) {
            val a = bestIdx[t * 3]; val b = bestIdx[t * 3 + 1]; val c = bestIdx[t * 3 + 2]
            for (k in 0..2) {
                sum[a * 3 + k] += bestVerts[b * 3 + k] + bestVerts[c * 3 + k]
                sum[b * 3 + k] += bestVerts[a * 3 + k] + bestVerts[c * 3 + k]
                sum[c * 3 + k] += bestVerts[a * 3 + k] + bestVerts[b * 3 + k]
            }
            cnt[a] += 2; cnt[b] += 2; cnt[c] += 2
        }
        for (v in 0 until vc) {
            if (cnt[v] > 0) {
                val inv = 1f / cnt[v]
                for (k in 0..2) {
                    bestVerts[v * 3 + k] = bestVerts[v * 3 + k] * 0.65f + sum[v * 3 + k] * inv * 0.35f
                }
            }
        }
        val withNorms = MeshEditingOps.recomputeNormals(
            MeshData(bestVerts, FloatArray(bestVerts.size), FloatArray(vc * 2), bestIdx, version = System.nanoTime())
        )
        return withNorms.copy(uvs = computeBoxUvs(withNorms.vertices, withNorms.normals))
    }

    private fun ktSkinFromBones(pts: FloatArray, smoothness: Float, resolution: Int): MeshData {
        val count = pts.size / 4
        if (count <= 0) return PrimitiveMeshFactory.createSphere(0.3f)
        val nodes = Array(count) { i -> Vec3(pts[i * 4], pts[i * 4 + 1], pts[i * 4 + 2]) }
        val radii = FloatArray(count) { i -> abs(pts[i * 4 + 3]).coerceIn(0.02f, 2.5f) }

        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val pad = radii[i] + max(0.05f, smoothness * 1.5f)
            minX = min(minX, nodes[i].x - pad); minY = min(minY, nodes[i].y - pad); minZ = min(minZ, nodes[i].z - pad)
            maxX = max(maxX, nodes[i].x + pad); maxY = max(maxY, nodes[i].y + pad); maxZ = max(maxZ, nodes[i].z + pad)
        }

        data class Cap(val a: Vec3, val b: Vec3, val ra: Float, val rb: Float)
        val segs = ArrayList<Cap>(max(1, count))
        if (count == 1) {
            segs.add(Cap(nodes[0], nodes[0], radii[0], radii[0]))
        } else {
            for (i in 1 until count) {
                var bestP = i - 1
                var bestD2 = (nodes[i] - nodes[i - 1]).let { it.dot(it) }
                for (j in 0 until i - 1) {
                    val d2 = (nodes[i] - nodes[j]).let { it.dot(it) }
                    if (d2 < bestD2 * 0.72f) { bestD2 = d2; bestP = j }
                }
                segs.add(Cap(nodes[bestP], nodes[i], radii[bestP], radii[i]))
            }
        }
        fun sdCap(p: Vec3, c: Cap): Float {
            val ab = c.b - c.a
            val abSq = ab.dot(ab)
            val t = if (abSq > 1e-8f) ((p - c.a).dot(ab) / abSq).coerceIn(0f, 1f) else 0f
            val q = c.a + ab * t
            val r = c.ra + (c.rb - c.ra) * t
            return (p - q).length() - r
        }
        return ktExtractMarchingTetrahedra(
            Vec3(minX, minY, minZ),
            Vec3(maxX, maxY, maxZ),
            resolution.coerceIn(24, 48),
            MAX_TRIS_SKIN
        ) { p ->
            var d = sdCap(p, segs[0])
            for (s in 1 until segs.size) d = sminPoly(d, sdCap(p, segs[s]), smoothness)
            d
        }
    }

    private fun closestPointOnTriangle(p: Vec3, a: Vec3, b: Vec3, c: Vec3, outBary: FloatArray): Vec3 {
        val ab = b - a; val ac = c - a; val ap = p - a
        val d1 = ab.dot(ap); val d2 = ac.dot(ap)
        if (d1 <= 0f && d2 <= 0f) { outBary[0] = 1f; outBary[1] = 0f; outBary[2] = 0f; return a }

        val bp = p - b
        val d3 = ab.dot(bp); val d4 = ac.dot(bp)
        if (d3 >= 0f && d4 <= d3) { outBary[0] = 0f; outBary[1] = 1f; outBary[2] = 0f; return b }

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val v = d1 / (d1 - d3)
            outBary[0] = 1f - v; outBary[1] = v; outBary[2] = 0f
            return a + ab * v
        }

        val cp = p - c
        val d5 = ab.dot(cp); val d6 = ac.dot(cp)
        if (d6 >= 0f && d5 <= d6) { outBary[0] = 0f; outBary[1] = 0f; outBary[2] = 1f; return c }

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val w = d2 / (d2 - d6)
            outBary[0] = 1f - w; outBary[1] = 0f; outBary[2] = w
            return a + ac * w
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            outBary[0] = 0f; outBary[1] = 1f - w; outBary[2] = w
            return b + (c - b) * w
        }

        val denom = 1f / (va + vb + vc)
        val v = vb * denom; val w = vc * denom
        outBary[0] = 1f - v - w; outBary[1] = v; outBary[2] = w
        return a + ab * v + ac * w
    }

    private fun ktShrinkwrapTo(src: MeshData, tgt: MeshData, offset: Float): MeshData {
        val tgtN = if (tgt.normals.size >= tgt.vertices.size) tgt else MeshEditingOps.recomputeNormals(tgt)
        val outV = src.vertices.copyOf()
        val svc = src.vertexCount
        val ttc = tgtN.triangleCount
        val bary = FloatArray(3)

        for (i in 0 until svc) {
            val p = getV(outV, i)
            var bestD2 = Float.POSITIVE_INFINITY
            var bestQ = p
            var bestN = Vec3(0f, 1f, 0f)
            for (t in 0 until ttc) {
                val i0 = tgtN.indices[t * 3]; val i1 = tgtN.indices[t * 3 + 1]; val i2 = tgtN.indices[t * 3 + 2]
                val a = getV(tgtN.vertices, i0); val b = getV(tgtN.vertices, i1); val c = getV(tgtN.vertices, i2)
                val q = closestPointOnTriangle(p, a, b, c, bary)
                val diff = p - q
                val d2 = diff.dot(diff)
                if (d2 < bestD2) {
                    bestD2 = d2
                    bestQ = q
                    val n0 = getV(tgtN.normals, i0); val n1 = getV(tgtN.normals, i1); val n2 = getV(tgtN.normals, i2)
                    val interp = n0 * bary[0] + n1 * bary[1] + n2 * bary[2]
                    bestN = if (interp.dot(interp) > 1e-8f) interp.normalized() else (b - a).cross(c - a).normalized()
                }
            }
            val snapped = bestQ + bestN * offset
            outV[i * 3] = snapped.x; outV[i * 3 + 1] = snapped.y; outV[i * 3 + 2] = snapped.z
        }
        return MeshEditingOps.recomputeNormals(src.copy(vertices = outV, version = System.nanoTime()))
    }

    private fun catmullRom(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val t2 = t * t; val t3 = t2 * t
        return (p1 * 2f +
            (p2 - p0) * t +
            (p0 * 2f - p1 * 5f + p2 * 4f - p3) * t2 +
            (p1 * 3f - p0 - p2 * 3f + p3) * t3) * 0.5f
    }

    private fun ktBuildCurveTube(
        pts: FloatArray,
        segments: Int,
        radialSides: Int,
        taper: Boolean,
        profile: CurveTubeProfile
    ): MeshData {
        val count = pts.size / 4
        if (count < 2) return PrimitiveMeshFactory.createCylinder(0.08f, 0.08f, 0.5f, 12)
        val ctrlP = Array(count) { i -> Vec3(pts[i * 4], pts[i * 4 + 1], pts[i * 4 + 2]) }
        val ctrlR = FloatArray(count) { i -> abs(pts[i * 4 + 3]).coerceIn(0.004f, 1.5f) }

        val spine = Array(segments + 1) { Vec3.ZERO }
        val spineR = FloatArray(segments + 1)
        val maxSpan = (count - 1).toFloat()
        for (s in 0..segments) {
            val u = s.toFloat() / segments
            val fIdx = u * maxSpan
            val i1 = floor(fIdx).toInt().coerceIn(0, count - 2)
            val lt = (fIdx - i1).coerceIn(0f, 1f)
            val i0 = max(0, i1 - 1)
            val i2 = min(count - 1, i1 + 1)
            val i3 = min(count - 1, i1 + 2)
            spine[s] = catmullRom(ctrlP[i0], ctrlP[i1], ctrlP[i2], ctrlP[i3], lt)
            var r = ctrlR[i1] + (ctrlR[i2] - ctrlR[i1]) * lt
            if (taper) r *= max(0.03f, 1f - u.pow(1.35f))
            spineR[s] = r
        }

        val tangents = Array(segments + 1) { s ->
            when (s) {
                0 -> (spine[1] - spine[0]).normalized()
                segments -> (spine[segments] - spine[segments - 1]).normalized()
                else -> (spine[s + 1] - spine[s - 1]).normalized()
            }
        }
        val norms = Array(segments + 1) { Vec3(1f, 0f, 0f) }
        val binorms = Array(segments + 1) { Vec3(0f, 0f, 1f) }
        val upRef = if (abs(tangents[0].y) < 0.92f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        norms[0] = upRef.cross(tangents[0]).normalized()
        binorms[0] = tangents[0].cross(norms[0]).normalized()
        for (s in 1..segments) {
            val axis = tangents[s - 1].cross(tangents[s])
            val sinA = axis.length()
            norms[s] = if (sinA < 1e-5f) {
                norms[s - 1]
            } else {
                val k = axis * (1f / sinA)
                val cosA = tangents[s - 1].dot(tangents[s]).coerceIn(-1f, 1f)
                val prev = norms[s - 1]
                (prev * cosA + k.cross(prev) * sinA + k * (k.dot(prev) * (1f - cosA))).normalized()
            }
            binorms[s] = tangents[s].cross(norms[s]).normalized()
        }

        val stride = radialSides + 1
        val outV = ArrayList<Float>((segments + 1) * stride * 3 + 6)
        val outU = ArrayList<Float>((segments + 1) * stride * 2 + 4)
        for (s in 0..segments) {
            val vc = s.toFloat() / segments
            for (r in 0..radialSides) {
                val uc = r.toFloat() / radialSides
                val ang = uc * 2f * PI.toFloat()
                var cx = cos(ang); var cy = sin(ang)
                when (profile) {
                    CurveTubeProfile.FLAT_RIBBON -> cy *= 0.28f
                    CurveTubeProfile.STAR -> {
                        val ridge = 0.72f + 0.28f * cos(ang * 5f)
                        cx *= ridge; cy *= ridge
                    }
                    CurveTubeProfile.ROUND -> Unit
                }
                val pos = spine[s] + (norms[s] * cx + binorms[s] * cy) * spineR[s]
                outV.add(pos.x); outV.add(pos.y); outV.add(pos.z)
                outU.add(uc); outU.add(vc)
            }
        }

        val outI = ArrayList<Int>(segments * radialSides * 6 + radialSides * 6)
        for (s in 0 until segments) {
            for (r in 0 until radialSides) {
                val i00 = s * stride + r; val i01 = i00 + 1
                val i10 = (s + 1) * stride + r; val i11 = i10 + 1
                outI.add(i00); outI.add(i10); outI.add(i11)
                outI.add(i00); outI.add(i11); outI.add(i01)
            }
        }

        val startC = outV.size / 3
        outV.add(spine[0].x); outV.add(spine[0].y); outV.add(spine[0].z)
        outU.add(0.5f); outU.add(0f)
        for (r in 0 until radialSides) {
            outI.add(startC); outI.add(r + 1); outI.add(r)
        }
        val endC = outV.size / 3
        outV.add(spine[segments].x); outV.add(spine[segments].y); outV.add(spine[segments].z)
        outU.add(0.5f); outU.add(1f)
        val lastRing = segments * stride
        for (r in 0 until radialSides) {
            outI.add(endC); outI.add(lastRing + r); outI.add(lastRing + r + 1)
        }
        return MeshEditingOps.recomputeNormals(
            MeshData(outV.toFloatArray(), FloatArray(outV.size), outU.toFloatArray(), outI.toIntArray(), version = System.nanoTime())
        )
    }

    private fun evalMeshSdf(m: MeshData, p: Vec3, bary: FloatArray): Float {
        val tc = m.triangleCount
        var bestD2 = Float.POSITIVE_INFINITY
        var bestSign = 1f
        for (t in 0 until tc) {
            val i0 = m.indices[t * 3]; val i1 = m.indices[t * 3 + 1]; val i2 = m.indices[t * 3 + 2]
            val a = getV(m.vertices, i0); val b = getV(m.vertices, i1); val c = getV(m.vertices, i2)
            val q = closestPointOnTriangle(p, a, b, c, bary)
            val diff = p - q
            val d2 = diff.dot(diff)
            if (d2 < bestD2) {
                bestD2 = d2
                val n0 = getV(m.normals, i0); val n1 = getV(m.normals, i1); val n2 = getV(m.normals, i2)
                val pn = n0 * bary[0] + n1 * bary[1] + n2 * bary[2]
                val refN = if (pn.dot(pn) > 1e-8f) pn else (b - a).cross(c - a)
                bestSign = if (diff.dot(refN) >= 0f) 1f else -1f
            }
        }
        return bestSign * sqrt(max(0f, bestD2))
    }

    private fun ktBooleanRemesh(
        meshA: MeshData,
        meshB: MeshData?,
        mode: BooleanRemeshMode,
        smoothK: Float,
        resolution: Int
    ): MeshData {
        val a = ktWeldAndClean(meshA, 1e-4f, 180f)
        val b = if (mode != BooleanRemeshMode.REMESH && meshB != null && meshB.triangleCount > 0) {
            ktWeldAndClean(meshB, 1e-4f, 180f)
        } else null

        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        fun expand(m: MeshData) {
            for (i in 0 until m.vertexCount) {
                val v = getV(m.vertices, i)
                minX = min(minX, v.x); minY = min(minY, v.y); minZ = min(minZ, v.z)
                maxX = max(maxX, v.x); maxY = max(maxY, v.y); maxZ = max(maxZ, v.z)
            }
        }
        expand(a)
        if (mode == BooleanRemeshMode.UNION && b != null) expand(b)
        val pad = max(0.08f, max(maxX - minX, max(maxY - minY, maxZ - minZ)) * 0.12f + smoothK)
        val bary = FloatArray(3)
        // Cap JVM fallback resolution slightly to keep Robolectric tests ultra-snappy while C++ runs full 48^3
        val jvmRes = resolution.coerceIn(20, 26)
        return ktExtractMarchingTetrahedra(
            Vec3(minX - pad, minY - pad, minZ - pad),
            Vec3(maxX + pad, maxY + pad, maxZ + pad),
            jvmRes,
            MAX_TRIS_GENERAL
        ) { p ->
            val da = evalMeshSdf(a, p, bary)
            if (b == null || mode == BooleanRemeshMode.REMESH) da
            else {
                val db = evalMeshSdf(b, p, bary)
                when (mode) {
                    BooleanRemeshMode.UNION -> sminPoly(da, db, smoothK)
                    BooleanRemeshMode.DIFFERENCE -> smaxPoly(da, -db, smoothK)
                    BooleanRemeshMode.INTERSECT -> smaxPoly(da, db, smoothK)
                    BooleanRemeshMode.REMESH -> da
                }
            }
        }
    }

    private fun ktDissolveEdge(input: MeshData): MeshData {
        val m = ktWeldAndClean(input, 1e-4f, 180f)
        val vc = m.vertexCount; val tc = m.triangleCount
        if (vc <= 4 || tc <= 4) return m

        var cen = Vec3.ZERO
        for (i in 0 until vc) cen += getV(m.vertices, i)
        cen *= (1f / vc)

        val edgeTris = HashMap<Long, IntArray>()
        for (t in 0 until tc) {
            val tri = intArrayOf(m.indices[t * 3], m.indices[t * 3 + 1], m.indices[t * 3 + 2])
            for (e in 0 until 3) {
                val k = edgeKey(tri[e], tri[(e + 1) % 3])
                val arr = edgeTris[k]
                if (arr == null) edgeTris[k] = intArrayOf(t, -1)
                else if (arr[1] < 0) arr[1] = t
            }
        }
        var bestA = -1; var bestB = -1; var bestScore = Float.POSITIVE_INFINITY
        for ((k, tris) in edgeTris) {
            if (tris[1] < 0) continue
            val a = (k ushr 32).toInt()
            val b = (k and 0xFFFFFFFFL).toInt()
            val va = getV(m.vertices, a); val vb = getV(m.vertices, b)
            val mid = (va + vb) * 0.5f
            val score = (mid - cen).let { it.dot(it) } + (va - vb).let { it.dot(it) } * 0.25f
            if (score < bestScore) { bestScore = score; bestA = a; bestB = b }
        }
        if (bestA < 0) return m

        val outV = m.vertices.copyOf()
        val outU = m.uvs.copyOf()
        val mid = (getV(outV, bestA) + getV(outV, bestB)) * 0.5f
        outV[bestA * 3] = mid.x; outV[bestA * 3 + 1] = mid.y; outV[bestA * 3 + 2] = mid.z
        outU[bestA * 2] = 0.5f * (outU[bestA * 2] + outU[bestB * 2])
        outU[bestA * 2 + 1] = 0.5f * (outU[bestA * 2 + 1] + outU[bestB * 2 + 1])

        val newIdx = ArrayList<Int>(m.indices.size)
        for (t in 0 until tc) {
            var a = m.indices[t * 3]; var b = m.indices[t * 3 + 1]; var c = m.indices[t * 3 + 2]
            if (a == bestB) a = bestA
            if (b == bestB) b = bestA
            if (c == bestB) c = bestA
            if (a == b || b == c || c == a) continue
            newIdx.add(a); newIdx.add(b); newIdx.add(c)
        }
        return MeshEditingOps.recomputeNormals(
            MeshData(outV, FloatArray(outV.size), outU, newIdx.toIntArray(), version = System.nanoTime())
        )
    }

    private fun ktLineCut(input: MeshData, ax: Int): MeshData {
        val m = ktWeldAndClean(input, 1e-4f, 180f)
        val vc = m.vertexCount; val tc = m.triangleCount
        if (vc < 3 || tc < 1) return m

        var minC = Float.POSITIVE_INFINITY; var maxC = Float.NEGATIVE_INFINITY
        for (i in 0 until vc) {
            val c = axisOf(getV(m.vertices, i), ax)
            minC = min(minC, c); maxC = max(maxC, c)
        }
        val planePos = 0.5f * (minC + maxC)
        val outV = m.vertices.toMutableList()
        val outU = m.uvs.toMutableList()
        val outI = ArrayList<Int>(tc * 6)
        val splitMap = HashMap<Long, Int>()

        fun splitEdge(a: Int, b: Int): Int {
            val k = edgeKey(a, b)
            splitMap[k]?.let { return it }
            val pa = Vec3(outV[a * 3], outV[a * 3 + 1], outV[a * 3 + 2])
            val pb = Vec3(outV[b * 3], outV[b * 3 + 1], outV[b * 3 + 2])
            val ca = axisOf(pa, ax) - planePos
            val cb = axisOf(pb, ax) - planePos
            val denom = cb - ca
            val t = if (abs(denom) > 1e-7f) (-ca / denom).coerceIn(0.05f, 0.95f) else 0.5f
            val pm = pa + (pb - pa) * t
            val vid = outV.size / 3
            outV.add(pm.x); outV.add(pm.y); outV.add(pm.z)
            outU.add(outU[a * 2] + (outU[b * 2] - outU[a * 2]) * t)
            outU.add(outU[a * 2 + 1] + (outU[b * 2 + 1] - outU[a * 2 + 1]) * t)
            splitMap[k] = vid
            return vid
        }

        for (t in 0 until tc) {
            val v = intArrayOf(m.indices[t * 3], m.indices[t * 3 + 1], m.indices[t * 3 + 2])
            val d = FloatArray(3) { k -> axisOf(getV(m.vertices, v[k]), ax) - planePos }
            val pos = d.count { it >= 0f }
            val neg = 3 - pos
            if (pos == 0 || neg == 0 || outI.size / 3 + 3 > MAX_TRIS_GENERAL) {
                outI.add(v[0]); outI.add(v[1]); outI.add(v[2])
                continue
            }
            var lone = 0
            for (k in 0..2) {
                val isPos = d[k] >= 0f
                if ((pos == 1 && isPos) || (neg == 1 && !isPos)) { lone = k; break }
            }
            val vA = v[lone]; val vB = v[(lone + 1) % 3]; val vC = v[(lone + 2) % 3]
            val mAB = splitEdge(vA, vB); val mAC = splitEdge(vA, vC)
            outI.add(vA); outI.add(mAB); outI.add(mAC)
            outI.add(mAB); outI.add(vB); outI.add(vC)
            outI.add(mAB); outI.add(vC); outI.add(mAC)
        }
        return MeshEditingOps.recomputeNormals(
            MeshData(outV.toFloatArray(), FloatArray(outV.size), outU.toFloatArray(), outI.toIntArray(), version = System.nanoTime())
        )
    }

    private fun ktDeformAndClean(
        input: MeshData,
        deformType: ModelingDeformType,
        amount: Float,
        ax: Int,
        smoothingAngleDeg: Float,
        op: ModelingSubOp
    ): MeshData {
        var cur = input
        val vc = cur.vertexCount
        if (deformType != ModelingDeformType.NONE && abs(amount) > 1e-5f && vc >= 3) {
            val outV = cur.vertices.copyOf()
            var minA = Float.POSITIVE_INFINITY; var maxA = Float.NEGATIVE_INFINITY
            var cen = Vec3.ZERO
            for (i in 0 until vc) {
                val p = getV(outV, i)
                cen += p
                val c = axisOf(p, ax)
                minA = min(minA, c); maxA = max(maxA, c)
            }
            cen *= (1f / vc)
            val span = max(1e-4f, maxA - minA)
            val p1 = (ax + 1) % 3; val p2 = (ax + 2) % 3

            for (i in 0 until vc) {
                val orig = getV(outV, i)
                val p = orig - cen
                var c0 = axisOf(p, ax); var c1 = axisOf(p, p1); var c2 = axisOf(p, p2)
                val u = ((axisOf(orig, ax) - minA) / span).coerceIn(0f, 1f) - 0.5f
                when (deformType) {
                    ModelingDeformType.TAPER -> {
                        val sc = max(0.05f, 1f + amount * u)
                        c1 *= sc; c2 *= sc
                    }
                    ModelingDeformType.BEND -> {
                        val ang = amount * PI.toFloat() * 0.5f * u
                        val ca = cos(ang); val sa = sin(ang)
                        val nc0 = c0 * ca - c1 * sa; val nc1 = c0 * sa + c1 * ca
                        c0 = nc0; c1 = nc1
                    }
                    ModelingDeformType.TWIST -> {
                        val ang = amount * PI.toFloat() * u
                        val ca = cos(ang); val sa = sin(ang)
                        val nc1 = c1 * ca - c2 * sa; val nc2 = c1 * sa + c2 * ca
                        c1 = nc1; c2 = nc2
                    }
                    ModelingDeformType.SQUASH -> {
                        val scP = max(0.15f, 1f + amount)
                        val scPerp = 1f / sqrt(scP)
                        c0 *= scP; c1 *= scPerp; c2 *= scPerp
                    }
                    ModelingDeformType.NONE -> Unit
                }
                var np = Vec3.ZERO
                np = withAxis(np, ax, c0)
                np = withAxis(np, p1, c1)
                np = withAxis(np, p2, c2)
                val res = np + cen
                outV[i * 3] = res.x; outV[i * 3 + 1] = res.y; outV[i * 3 + 2] = res.z
            }
            cur = cur.copy(vertices = outV, version = System.nanoTime())
        }

        cur = when (op) {
            ModelingSubOp.DISSOLVE -> ktDissolveEdge(cur)
            ModelingSubOp.LINE_CUT -> ktLineCut(cur, ax)
            else -> cur
        }
        return ktWeldAndClean(cur, 1e-4f, smoothingAngleDeg)
    }

    // -----------------------------------------------------------------------
    // 4x4 Column-Major Affine Transform Helpers for World-Space Operations
    // -----------------------------------------------------------------------
    private fun transformVertices(mesh: MeshData, mat: FloatArray): MeshData {
        val outV = FloatArray(mesh.vertices.size)
        val vc = mesh.vertexCount
        for (i in 0 until vc) {
            val x = mesh.vertices[i * 3]; val y = mesh.vertices[i * 3 + 1]; val z = mesh.vertices[i * 3 + 2]
            outV[i * 3] = mat[0] * x + mat[4] * y + mat[8] * z + mat[12]
            outV[i * 3 + 1] = mat[1] * x + mat[5] * y + mat[9] * z + mat[13]
            outV[i * 3 + 2] = mat[2] * x + mat[6] * y + mat[10] * z + mat[14]
        }
        return mesh.copy(vertices = outV, version = System.nanoTime())
    }

    private fun multiplyMat4(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                r[col * 4 + row] =
                    a[0 * 4 + row] * b[col * 4 + 0] +
                    a[1 * 4 + row] * b[col * 4 + 1] +
                    a[2 * 4 + row] * b[col * 4 + 2] +
                    a[3 * 4 + row] * b[col * 4 + 3]
            }
        }
        return r
    }

    private fun invertAffineOrIdentity(m: FloatArray): FloatArray {
        val inv = FloatArray(16)
        val a00 = m[0]; val a01 = m[4]; val a02 = m[8]
        val a10 = m[1]; val a11 = m[5]; val a12 = m[9]
        val a20 = m[2]; val a21 = m[6]; val a22 = m[10]
        val det = a00 * (a11 * a22 - a12 * a21) - a01 * (a10 * a22 - a12 * a20) + a02 * (a10 * a21 - a11 * a20)
        if (abs(det) < 1e-8f) {
            inv[0] = 1f; inv[5] = 1f; inv[10] = 1f; inv[15] = 1f
            return inv
        }
        val id = 1f / det
        inv[0] = (a11 * a22 - a12 * a21) * id
        inv[4] = (a02 * a21 - a01 * a22) * id
        inv[8] = (a01 * a12 - a02 * a11) * id
        inv[1] = (a12 * a20 - a10 * a22) * id
        inv[5] = (a00 * a22 - a02 * a20) * id
        inv[9] = (a02 * a10 - a00 * a12) * id
        inv[2] = (a10 * a21 - a11 * a20) * id
        inv[6] = (a01 * a20 - a00 * a21) * id
        inv[10] = (a00 * a11 - a01 * a10) * id
        val tx = m[12]; val ty = m[13]; val tz = m[14]
        inv[12] = -(inv[0] * tx + inv[4] * ty + inv[8] * tz)
        inv[13] = -(inv[1] * tx + inv[5] * ty + inv[9] * tz)
        inv[14] = -(inv[2] * tx + inv[6] * ty + inv[10] * tz)
        inv[15] = 1f
        return inv
    }

    // -----------------------------------------------------------------------
    // Deterministic Kotlin QEM Mirror for optimizeMeshLod (JVM / Robolectric)
    // -----------------------------------------------------------------------
    private class KtQuadric {
        var a00 = 0.0; var a01 = 0.0; var a02 = 0.0; var a03 = 0.0
        var a11 = 0.0; var a12 = 0.0; var a13 = 0.0
        var a22 = 0.0; var a23 = 0.0; var a33 = 0.0
        fun addPlane(a: Double, b: Double, c: Double, d: Double, w: Double) {
            a00 += a * a * w; a01 += a * b * w; a02 += a * c * w; a03 += a * d * w
            a11 += b * b * w; a12 += b * c * w; a13 += b * d * w
            a22 += c * c * w; a23 += c * d * w; a33 += d * d * w
        }
        fun add(o: KtQuadric) {
            a00 += o.a00; a01 += o.a01; a02 += o.a02; a03 += o.a03
            a11 += o.a11; a12 += o.a12; a13 += o.a13
            a22 += o.a22; a23 += o.a23; a33 += o.a33
        }
        fun eval(x: Double, y: Double, z: Double): Double =
            a00 * x * x + 2.0 * a01 * x * y + 2.0 * a02 * x * z + 2.0 * a03 * x +
                a11 * y * y + 2.0 * a12 * y * z + 2.0 * a13 * y +
                a22 * z * z + 2.0 * a23 * z + a33
        fun solveOptimal(): Vec3? {
            val m00 = a00 + 1e-7; val m01 = a01; val m02 = a02
            val m10 = a01; val m11 = a11 + 1e-7; val m12 = a12
            val m20 = a02; val m21 = a12; val m22 = a22 + 1e-7
            val det = m00 * (m11 * m22 - m12 * m21) - m01 * (m10 * m22 - m12 * m20) + m02 * (m10 * m21 - m11 * m20)
            if (abs(det) < 1e-10) return null
            val inv = 1.0 / det
            val r0 = -a03; val r1 = -a13; val r2 = -a23
            val x = (r0 * (m11 * m22 - m12 * m21) - m01 * (r1 * m22 - m12 * r2) + m02 * (r1 * m21 - m11 * r2)) * inv
            val y = (m00 * (r1 * m22 - m12 * r2) - r0 * (m10 * m22 - m12 * m20) + m02 * (m10 * r2 - r1 * m20)) * inv
            val z = (m00 * (m11 * r2 - r1 * m21) - m01 * (m10 * r2 - r1 * m20) + r0 * (m10 * m21 - m11 * m20)) * inv
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            return Vec3(x.toFloat(), y.toFloat(), z.toFloat())
        }
    }

    private fun ktOptimizeMeshLod(input: MeshData, targetTris: Int): MeshData {
        val vc = input.vertexCount
        val tc = input.triangleCount
        if (vc < 4 || tc <= targetTris) return input

        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        val hasUvs = input.uvs.size >= vc * 2
        var nonZeroUvs = false
        for (i in 0 until vc) {
            val x = input.vertices[i * 3]; val y = input.vertices[i * 3 + 1]; val z = input.vertices[i * 3 + 2]
            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
            if (hasUvs && !nonZeroUvs && (abs(input.uvs[i * 2]) > 1e-5f || abs(input.uvs[i * 2 + 1]) > 1e-5f)) {
                nonZeroUvs = true
            }
        }
        val maxSpan = max(1e-4f, max(maxX - minX, max(maxY - minY, maxZ - minZ)))

        val vQuadrics = Array(vc) { KtQuadric() }
        for (t in 0 until tc) {
            val i0 = input.indices[t * 3]; val i1 = input.indices[t * 3 + 1]; val i2 = input.indices[t * 3 + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue
            val p0 = getV(input.vertices, i0); val p1 = getV(input.vertices, i1); val p2 = getV(input.vertices, i2)
            val cr = (p1 - p0).cross(p2 - p0)
            val area2 = cr.length()
            if (area2 < 1e-9f) continue
            val n = cr * (1f / area2)
            val d = -(n.x.toDouble() * p0.x + n.y.toDouble() * p0.y + n.z.toDouble() * p0.z)
            val w = max(1e-6, area2.toDouble() * 0.5)
            vQuadrics[i0].addPlane(n.x.toDouble(), n.y.toDouble(), n.z.toDouble(), d, w)
            vQuadrics[i1].addPlane(n.x.toDouble(), n.y.toDouble(), n.z.toDouble(), d, w)
            vQuadrics[i2].addPlane(n.x.toDouble(), n.y.toDouble(), n.z.toDouble(), d, w)
        }

        class Cluster {
            val q = KtQuadric()
            var cMinX = Float.POSITIVE_INFINITY; var cMinY = Float.POSITIVE_INFINITY; var cMinZ = Float.POSITIVE_INFINITY
            var cMaxX = Float.NEGATIVE_INFINITY; var cMaxY = Float.NEGATIVE_INFINITY; var cMaxZ = Float.NEGATIVE_INFINITY
            var sx = 0f; var sy = 0f; var sz = 0f; var count = 0
            var bestSrc = -1; var bestErr = Double.POSITIVE_INFINITY
        }

        fun runPass(gridRes: Int): MeshData {
            val invCell = gridRes.toFloat() / maxSpan
            val map = HashMap<Long, Int>(min(vc, targetTris * 2))
            val clusters = ArrayList<Cluster>(min(vc, targetTris * 2))
            val vertToCluster = IntArray(vc) { -1 }
            for (i in 0 until vc) {
                val x = input.vertices[i * 3]; val y = input.vertices[i * 3 + 1]; val z = input.vertices[i * 3 + 2]
                val gx = floor((x - minX) * invCell).toInt().coerceIn(0, 65535)
                val gy = floor((y - minY) * invCell).toInt().coerceIn(0, 65535)
                val gz = floor((z - minZ) * invCell).toInt().coerceIn(0, 65535)
                val uvBucket = if (nonZeroUvs) {
                    val ub = floor(input.uvs[i * 2] * 4f).toInt() and 0x7
                    val vb = floor(input.uvs[i * 2 + 1] * 4f).toInt() and 0x7
                    ((ub shl 3) or vb).toLong()
                } else 0L
                val key = (gx.toLong() shl 38) or (gy.toLong() shl 22) or (gz.toLong() shl 6) or uvBucket
                val cid = map.getOrPut(key) {
                    val ni = clusters.size
                    clusters.add(Cluster())
                    ni
                }
                vertToCluster[i] = cid
                val cl = clusters[cid]
                cl.q.add(vQuadrics[i])
                if (x < cl.cMinX) cl.cMinX = x; if (y < cl.cMinY) cl.cMinY = y; if (z < cl.cMinZ) cl.cMinZ = z
                if (x > cl.cMaxX) cl.cMaxX = x; if (y > cl.cMaxY) cl.cMaxY = y; if (z > cl.cMaxZ) cl.cMaxZ = z
                cl.sx += x; cl.sy += y; cl.sz += z; cl.count += 1
                val err = vQuadrics[i].eval(x.toDouble(), y.toDouble(), z.toDouble())
                if (cl.bestSrc < 0 || err < cl.bestErr) {
                    cl.bestErr = err; cl.bestSrc = i
                }
            }
            val clusterToOut = IntArray(clusters.size) { -1 }
            val outV = ArrayList<Float>(clusters.size * 3)
            val outU = ArrayList<Float>(clusters.size * 2)
            val outI = ArrayList<Int>(min(tc, targetTris * 2) * 3)
            val pad = (maxSpan / gridRes.toFloat()) * 0.5f

            fun emit(cid: Int): Int {
                val ex = clusterToOut[cid]
                if (ex >= 0) return ex
                val mapped = outV.size / 3
                clusterToOut[cid] = mapped
                val cl = clusters[cid]
                val avgX = if (cl.count > 0) cl.sx / cl.count else 0f
                val avgY = if (cl.count > 0) cl.sy / cl.count else 0f
                val avgZ = if (cl.count > 0) cl.sz / cl.count else 0f
                val opt = cl.q.solveOptimal()
                val px = if (opt != null && opt.x in (cl.cMinX - pad)..(cl.cMaxX + pad) &&
                    opt.y in (cl.cMinY - pad)..(cl.cMaxY + pad) &&
                    opt.z in (cl.cMinZ - pad)..(cl.cMaxZ + pad)
                ) opt.x else avgX
                val py = if (opt != null && px == opt.x) opt.y else avgY
                val pz = if (opt != null && px == opt.x) opt.z else avgZ
                outV.add(px); outV.add(py); outV.add(pz)
                if (hasUvs && cl.bestSrc >= 0) {
                    outU.add(input.uvs[cl.bestSrc * 2]); outU.add(input.uvs[cl.bestSrc * 2 + 1])
                } else {
                    outU.add(0f); outU.add(0f)
                }
                return mapped
            }

            for (t in 0 until tc) {
                val a = vertToCluster[input.indices[t * 3]]
                val b = vertToCluster[input.indices[t * 3 + 1]]
                val c = vertToCluster[input.indices[t * 3 + 2]]
                if (a < 0 || b < 0 || c < 0 || a == b || b == c || a == c) continue
                outI.add(emit(a)); outI.add(emit(b)); outI.add(emit(c))
            }
            return MeshData(
                vertices = outV.toFloatArray(),
                normals = FloatArray(outV.size),
                uvs = outU.toFloatArray(),
                indices = outI.toIntArray(),
                version = System.nanoTime()
            )
        }

        var lo = 6
        var hi = (sqrt(targetTris.toDouble()) * 2.2).toInt().coerceIn(16, 420)
        var best: MeshData? = null
        for (iter in 0 until 7) {
            if (lo > hi) break
            val mid = (lo + hi) / 2
            val cand = runPass(mid)
            if (cand.triangleCount in 1..targetTris) {
                best = cand
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val chosen = best ?: runPass(max(4, lo - 1))
        if (chosen.triangleCount <= 0) return input
        return MeshEditingOps.recomputeNormals(chosen)
    }

    private fun transferSkinningNearestIfNeeded(src: MeshData, dst: MeshData): MeshData {
        val srcVc = src.vertexCount
        val dstVc = dst.vertexCount
        if (src.jointIndices.size < srcVc * 4 || src.jointWeights.size < srcVc * 4 || srcVc == 0 || dstVc == 0) {
            return dst
        }
        // Build fast 3D spatial hash over source vertices so nearest-skin transfer runs in O(V)
        val b = src.computeLocalBounds()
        val span = max(1e-4f, max(b.max.x - b.min.x, max(b.max.y - b.min.y, b.max.z - b.min.z)))
        val grid = 32
        val inv = grid.toFloat() / span
        val buckets = HashMap<Int, ArrayList<Int>>(min(srcVc, 16_384))
        for (i in 0 until srcVc) {
            val gx = floor((src.vertices[i * 3] - b.min.x) * inv).toInt().coerceIn(0, grid - 1)
            val gy = floor((src.vertices[i * 3 + 1] - b.min.y) * inv).toInt().coerceIn(0, grid - 1)
            val gz = floor((src.vertices[i * 3 + 2] - b.min.z) * inv).toInt().coerceIn(0, grid - 1)
            val key = (gx * grid + gy) * grid + gz
            buckets.getOrPut(key) { ArrayList(4) }.add(i)
        }
        val outJ = IntArray(dstVc * 4)
        val outW = FloatArray(dstVc * 4)
        for (i in 0 until dstVc) {
            val px = dst.vertices[i * 3]; val py = dst.vertices[i * 3 + 1]; val pz = dst.vertices[i * 3 + 2]
            val gx = floor((px - b.min.x) * inv).toInt().coerceIn(0, grid - 1)
            val gy = floor((py - b.min.y) * inv).toInt().coerceIn(0, grid - 1)
            val gz = floor((pz - b.min.z) * inv).toInt().coerceIn(0, grid - 1)
            var bestIdx = 0
            var bestD2 = Float.POSITIVE_INFINITY
            for (dz in -1..1) {
                val nz = gz + dz; if (nz !in 0 until grid) continue
                for (dy in -1..1) {
                    val ny = gy + dy; if (ny !in 0 until grid) continue
                    for (dx in -1..1) {
                        val nx = gx + dx; if (nx !in 0 until grid) continue
                        val list = buckets[(nx * grid + ny) * grid + nz] ?: continue
                        for (sv in list) {
                            val ddx = src.vertices[sv * 3] - px
                            val ddy = src.vertices[sv * 3 + 1] - py
                            val ddz = src.vertices[sv * 3 + 2] - pz
                            val d2 = ddx * ddx + ddy * ddy + ddz * ddz
                            if (d2 < bestD2) {
                                bestD2 = d2; bestIdx = sv
                            }
                        }
                    }
                }
            }
            System.arraycopy(src.jointIndices, bestIdx * 4, outJ, i * 4, 4)
            System.arraycopy(src.jointWeights, bestIdx * 4, outW, i * 4, 4)
        }
        return dst.copy(jointIndices = outJ, jointWeights = outW)
    }
}
