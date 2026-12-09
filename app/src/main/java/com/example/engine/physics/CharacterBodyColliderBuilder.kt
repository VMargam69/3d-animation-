package com.example.engine.physics

import com.example.engine.model.BodyColliderCapsule
import com.example.engine.model.BoneNode
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.sqrt

/**
 * Live world-space capsule collider evaluated from an animated character's skeleton bone matrices.
 */
data class WorldBodyCapsule(
    val boneId: String,
    val p0: Vec3,
    val p1: Vec3,
    val radius: Float
)

/**
 * Auto-fits analytical Skeleton Capsule Body Colliders to a character rig & mesh cross-section
 * and evaluates live world-space capsule transforms every frame for zero poke-through cloth
 * and helper bone chain collisions.
 */
object CharacterBodyColliderBuilder {

    const val MIN_PADDING = 0.005f
    const val MAX_PADDING = 0.050f

    /**
     * Builds tightly fitted [BodyColliderCapsule] entries for every primary anatomical bone in
     * [characterNode]'s skeleton, measuring actual local mesh cross-section radius around each
     * bone segment when mesh geometry is available.
     */
    fun buildBodyColliders(
        characterNode: SceneNode,
        padding: Float = 0.015f
    ): List<BodyColliderCapsule> {
        val skel = characterNode.skeleton ?: return emptyList()
        if (skel.bones.isEmpty()) return emptyList()
        val safePadding = padding.coerceIn(MIN_PADDING, MAX_PADDING)

        val physicsHelperBoneIds = characterNode.physicsChains.flatMap { it.boneIds }.toSet()
        val restMatrices = skel.computeBoneWorldMatrices(skel.bones.associate { it.id to Vec3.ZERO })
        val mesh = characterNode.mesh

        val result = ArrayList<BodyColliderCapsule>(skel.bones.size)
        for (bone in skel.bones) {
            if (bone.id in physicsHelperBoneIds) continue // helper ribbon/hair bones are simulated, not body blockers
            val tailLocal = skel.boneTailLocalOffset(bone)
            val len = tailLocal.length().coerceAtLeast(0.08f)

            // Fit radius from local mesh vertices near this bone segment if mesh exists
            val boneMat = restMatrices[bone.id] ?: Math3D.identity()
            val measuredRadius = if (mesh != null && mesh.vertexCount >= 12) {
                measureBoneCrossSectionRadius(mesh, boneMat, Vec3.ZERO, tailLocal, defaultRadiusForBone(bone, len))
            } else {
                defaultRadiusForBone(bone, len)
            }

            // Slight inset at endpoints so neighboring joint capsules join smoothly without bulging
            val inset = (len * 0.08f).coerceAtMost(0.03f)
            val dir = tailLocal.normalized()
            val localStart = dir * inset
            val localEnd = tailLocal - dir * inset

            result += BodyColliderCapsule(
                boneId = bone.id,
                localStart = localStart,
                localEnd = localEnd,
                radius = measuredRadius.coerceIn(0.03f, 0.45f),
                padding = safePadding
            )
        }
        return result
    }

    /**
     * Evaluates live world-space capsules directly from the animated character's world transform
     * and evaluated bone pose rotations.
     */
    fun evaluateWorldCapsules(
        characterNode: SceneNode,
        characterWorldMatrix: FloatArray,
        bonePose: Map<String, Vec3>
    ): List<WorldBodyCapsule> {
        val skel = characterNode.skeleton ?: return emptyList()
        val capsules = if (characterNode.bodyColliders.isNotEmpty()) {
            characterNode.bodyColliders
        } else {
            buildBodyColliders(characterNode, characterNode.bodyColliderPadding)
        }
        if (capsules.isEmpty()) return emptyList()

        val boneMatrices = skel.computeBoneWorldMatrices(bonePose)
        // Estimate average uniform scale from worldMatrix basis columns
        val sx = sqrt(
            characterWorldMatrix[0] * characterWorldMatrix[0] +
                characterWorldMatrix[1] * characterWorldMatrix[1] +
                characterWorldMatrix[2] * characterWorldMatrix[2]
        )
        val sy = sqrt(
            characterWorldMatrix[4] * characterWorldMatrix[4] +
                characterWorldMatrix[5] * characterWorldMatrix[5] +
                characterWorldMatrix[6] * characterWorldMatrix[6]
        )
        val sz = sqrt(
            characterWorldMatrix[8] * characterWorldMatrix[8] +
                characterWorldMatrix[9] * characterWorldMatrix[9] +
                characterWorldMatrix[10] * characterWorldMatrix[10]
        )
        val uniformScale = ((sx + sy + sz) / 3f).coerceIn(0.1f, 10f)

        val worldCapsules = ArrayList<WorldBodyCapsule>(capsules.size)
        for (cap in capsules) {
            val boneMat = boneMatrices[cap.boneId] ?: continue
            val worldBoneMat = Math3D.multiply(characterWorldMatrix, boneMat)
            val p0 = Math3D.transformPoint(worldBoneMat, cap.localStart)
            val p1 = Math3D.transformPoint(worldBoneMat, cap.localEnd)
            val effectiveRadius = (cap.radius * uniformScale) + cap.padding
            worldCapsules += WorldBodyCapsule(
                boneId = cap.boneId,
                p0 = p0,
                p1 = p1,
                radius = effectiveRadius.coerceAtLeast(0.02f)
            )
        }
        return worldCapsules
    }

    /**
     * Packs world capsules into the native JNI flat layout `[p0x,p0y,p0z, p1x,p1y,p1z, radius]` (7 floats each).
     */
    fun packCapsulesForNative(capsules: List<WorldBodyCapsule>): FloatArray {
        val out = FloatArray(capsules.size * 7)
        for (i in capsules.indices) {
            val c = capsules[i]
            val base = i * 7
            out[base] = c.p0.x
            out[base + 1] = c.p0.y
            out[base + 2] = c.p0.z
            out[base + 3] = c.p1.x
            out[base + 4] = c.p1.y
            out[base + 5] = c.p1.z
            out[base + 6] = c.radius
        }
        return out
    }

    private fun defaultRadiusForBone(bone: BoneNode, length: Float): Float {
        val key = (bone.id + "_" + bone.name).lowercase()
        return when {
            "head" in key -> (length * 0.50f).coerceIn(0.10f, 0.22f)
            "hip" in key || "pelvis" in key -> (length * 0.48f).coerceIn(0.11f, 0.24f)
            "chest" in key || "spine" in key || "torso" in key -> (length * 0.42f).coerceIn(0.11f, 0.23f)
            "thigh" in key -> (length * 0.24f).coerceIn(0.065f, 0.14f)
            "shin" in key || "calf" in key || "leg" in key -> (length * 0.19f).coerceIn(0.05f, 0.11f)
            "upper_arm" in key || "shoulder" in key -> (length * 0.22f).coerceIn(0.05f, 0.11f)
            "forearm" in key || "arm" in key || "hand" in key -> (length * 0.17f).coerceIn(0.04f, 0.09f)
            else -> (length * 0.25f).coerceIn(0.05f, 0.16f)
        }
    }

    private fun measureBoneCrossSectionRadius(
        mesh: MeshData,
        boneRestWorldMat: FloatArray,
        localStart: Vec3,
        localEnd: Vec3,
        fallbackRadius: Float
    ): Float {
        val a = Math3D.transformPoint(boneRestWorldMat, localStart)
        val b = Math3D.transformPoint(boneRestWorldMat, localEnd)
        val ab = b - a
        val abLenSq = ab.dot(ab)
        if (abLenSq < 1e-6f) return fallbackRadius

        val maxSearch = fallbackRadius * 2.2f
        val maxSearchSq = maxSearch * maxSearch
        val samples = ArrayList<Float>(64)

        val vc = mesh.vertexCount
        val step = (vc / 400).coerceAtLeast(1)
        var i = 0
        while (i < vc) {
            val o = i * 3
            val px = mesh.vertices[o]
            val py = mesh.vertices[o + 1]
            val pz = mesh.vertices[o + 2]
            val t = ((px - a.x) * ab.x + (py - a.y) * ab.y + (pz - a.z) * ab.z) / abLenSq
            if (t in 0.05f..0.95f) {
                val cx = a.x + ab.x * t
                val cy = a.y + ab.y * t
                val cz = a.z + ab.z * t
                val dx = px - cx; val dy = py - cy; val dz = pz - cz
                val dSq = dx * dx + dy * dy + dz * dz
                if (dSq in 1e-5f..maxSearchSq) {
                    samples += sqrt(dSq)
                }
            }
            i += step
        }

        if (samples.size < 4) return fallbackRadius
        samples.sort()
        // 75th percentile gives snug outer surface fit without stray hair/cloth outliers
        val p75 = samples[(samples.size * 3 / 4).coerceIn(0, samples.lastIndex)]
        return (p75 * 0.92f).coerceIn(fallbackRadius * 0.55f, fallbackRadius * 1.45f)
    }

    /** Utility to measure exact minimum signed clearance from a point to a capsule list (used by QA tests). */
    fun minSignedDistanceToCapsules(point: Vec3, capsules: List<WorldBodyCapsule>): Float {
        var best = Float.POSITIVE_INFINITY
        for (c in capsules) {
            val ab = c.p1 - c.p0
            val abLenSq = ab.dot(ab)
            val t = if (abLenSq > 1e-10f) ((point - c.p0).dot(ab) / abLenSq).coerceIn(0f, 1f) else 0f
            val closest = c.p0 + ab * t
            val signed = (point - closest).length() - c.radius
            if (signed < best) best = signed
        }
        return best
    }
}
