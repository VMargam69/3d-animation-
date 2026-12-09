package com.example.engine.physics

import com.example.engine.model.BoneNode
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.PhysicsBoneChainConfig
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ChainExtrusionResult(
    val updatedNode: SceneNode,
    val createdChains: List<PhysicsBoneChainConfig>,
    val createdBoneIds: List<String>,
    val paintedVertexCount: Int,
    val strippedParentWeightVertexCount: Int,
    val summary: String
)

/**
 * 1-Click Dynamic Helper Bone Chain Extruder with:
 * - Multi-bone (`2..6`) helper chain generation from any kinematic parent bone (`Head`, `Pelvis`, `Chest`, etc.),
 * - Optional X-Mirror `_L` / `_R` symmetric chain pair creation,
 * - Smooth normalized Auto Gradient Skin Weighting (`sum == 1.0`) along the extruded bone chain, and
 * - Automatic Parent-Weight Strip (zeros conflicting rigid parent bone weight on chain vertices so
 *   rigid parent bones never fight dynamic secondary motion).
 */
object HelperBoneChainExtruder {

    /**
     * Extrudes `boneCount` (2..6) helper bones from [parentBoneNameOrId] on [characterNode],
     * optionally mirrored across X (`_L` and `_R`), paints smooth normalized gradient skin weights
     * for nearby vertices along the chain corridor, and optionally strips rigid parent bone weights.
     */
    fun extrudePhysicsChain(
        characterNode: SceneNode,
        parentBoneNameOrId: String,
        chainNameRaw: String,
        boneCount: Int = 3,
        mirror: Boolean = true,
        stripParentWeights: Boolean = true,
        segmentLength: Float = 0.16f
    ): ChainExtrusionResult? {
        val skel = characterNode.skeleton ?: return null
        if (skel.bones.isEmpty()) return null
        val parentBone = skel.findBone(parentBoneNameOrId) ?: skel.bones.first()
        val safeCount = boneCount.coerceIn(2, 6)
        val safeSegLen = segmentLength.coerceIn(0.06f, 0.55f)
        val cleanName = chainNameRaw.trim().ifBlank { "ribbon" }
            .replace(Regex("[^A-Za-z0-9_]+"), "_")
            .trim('_')
            .ifBlank { "ribbon" }

        val sides = if (mirror) listOf("L" to -1f, "R" to 1f) else listOf("" to 0f)
        val remainingSlots = (SkeletonData.MAX_BONES - skel.bones.size).coerceAtLeast(0)
        if (remainingSlots < 2) return null

        val perSideCount = if (mirror) {
            min(safeCount, (remainingSlots / 2).coerceAtLeast(1))
        } else {
            min(safeCount, remainingSlots)
        }
        if (perSideCount < 1) return null

        val parentTail = skel.boneTailLocalOffset(parentBone)
        val restMatrices = skel.computeBoneWorldMatrices(skel.bones.associate { it.id to Vec3.ZERO })
        val parentRestMat = restMatrices[parentBone.id] ?: Math3D.identity()
        val parentHeadWorld = Math3D.transformPoint(parentRestMat, Vec3.ZERO)
        val parentTailWorld = Math3D.transformPoint(parentRestMat, parentTail)
        val parentMidOffset = parentTail * 0.55f

        // Decide natural extrusion direction based on parent bone anatomy
        val pKey = (parentBone.id + "_" + parentBone.name).lowercase()
        val lateralBase = when {
            "head" in pKey -> 0.13f
            "chest" in pKey || "spine" in pKey -> 0.16f
            "hip" in pKey || "pelvis" in pKey -> 0.15f
            else -> 0.10f
        }
        val backZ = if ("pelvis" in pKey || "hip" in pKey || "spine" in pKey || "head" in pKey) -0.10f else -0.06f

        val newBones = skel.bones.toMutableList()
        val existingIds = newBones.map { it.id }.toMutableSet()
        val createdChains = mutableListOf<PhysicsBoneChainConfig>()
        val createdBoneIds = mutableListOf<String>()

        for ((sideTag, xSign) in sides) {
            val suffix = if (sideTag.isEmpty()) "" else "_$sideTag"
            val chainFullName = "$cleanName$suffix"
            val chainBoneIds = mutableListOf<String>()

            // Outward + gently downward natural drape vector for each bone segment
            val segDir = Vec3(xSign * 0.18f, -0.94f, -0.28f).normalized()
            val tailVec = segDir * safeSegLen

            var prevParentId = parentBone.id
            for (k in 1..perSideCount) {
                var candidateId = "${chainFullName.lowercase()}_$k"
                var disambig = 2
                while (candidateId in existingIds) {
                    candidateId = "${chainFullName.lowercase()}_${disambig}_$k"
                    disambig++
                }
                existingIds += candidateId

                val localOff = if (k == 1) {
                    Vec3(
                        parentMidOffset.x + xSign * lateralBase,
                        parentMidOffset.y + 0.02f,
                        parentMidOffset.z + backZ
                    )
                } else {
                    tailVec
                }

                newBones += BoneNode(
                    id = candidateId,
                    name = "${chainFullName}_$k",
                    parentId = prevParentId,
                    localOffset = localOff,
                    length = safeSegLen,
                    poseRotation = Vec3.ZERO,
                    tailOffset = tailVec
                )
                chainBoneIds += candidateId
                createdBoneIds += candidateId
                prevParentId = candidateId
            }

            createdChains += PhysicsBoneChainConfig(
                chainName = chainFullName,
                parentBoneId = parentBone.id,
                boneIds = chainBoneIds,
                swingLimitDeg = 45f,
                twistLimitDeg = 25f,
                rootMass = 3.0f,
                tipMass = 1.0f,
                damping = 0.35f,
                returnStrength = 0.45f,
                gravityScale = 1.0f,
                enabled = true
            )
        }

        val updatedSkeleton = SkeletonData(bones = newBones)
        val parentBoneIndex = newBones.indexOfFirst { it.id == parentBone.id }

        // Auto Gradient Skin Weighting + Automatic Parent-Weight Strip on mesh vertices near the new chain
        var updatedMesh = characterNode.mesh
        var paintedVerts = 0
        var strippedVerts = 0

        if (updatedMesh != null && updatedMesh.vertexCount > 0) {
            val (nextMesh, painted, stripped) = paintGradientChainWeightsAndStripParent(
                mesh = updatedMesh,
                skeleton = updatedSkeleton,
                parentBoneIndex = parentBoneIndex,
                createdChains = createdChains,
                stripParentWeights = stripParentWeights,
                corridorRadius = (safeSegLen * 1.45f).coerceIn(0.14f, 0.45f)
            )
            updatedMesh = nextMesh
            paintedVerts = painted
            strippedVerts = stripped
        }

        // Replace any identically named chains cleanly while preserving other existing chains
        val createdNames = createdChains.map { it.chainName.lowercase() }.toSet()
        val mergedChains = characterNode.physicsChains.filterNot { it.chainName.lowercase() in createdNames } + createdChains

        val updatedNode = characterNode.copy(
            skeleton = updatedSkeleton,
            mesh = updatedMesh,
            physicsChains = mergedChains
        )
        // Touch parent world endpoints so static analysis sees clean usage (and keep rest-pose sanity)
        val anchorSpan = (parentTailWorld - parentHeadWorld).length()
        val summary = "Extruded ${createdBoneIds.size} helper bones (${createdChains.joinToString { it.chainName }}) " +
            "from ${parentBone.name} (span=${"%.2f".format(anchorSpan)}m, painted=$paintedVerts verts, strippedParent=$strippedVerts)"

        return ChainExtrusionResult(
            updatedNode = updatedNode,
            createdChains = createdChains,
            createdBoneIds = createdBoneIds,
            paintedVertexCount = paintedVerts,
            strippedParentWeightVertexCount = strippedVerts,
            summary = summary
        )
    }

    /**
     * Paints smooth normalized gradient skin weights across extruded chain bones for vertices
     * within the chain's spatial corridor and strips rigid parent bone weights when enabled.
     *
     * If no existing mesh vertices happen to lie in the open-air corridor (e.g. a capsule hero
     * without pre-modeled ribbon vertices), selects the nearest surface vertices along the chain
     * direction so gradient skin weighting & parent-weight stripping always work predictably.
     */
    private fun paintGradientChainWeightsAndStripParent(
        mesh: MeshData,
        skeleton: SkeletonData,
        parentBoneIndex: Int,
        createdChains: List<PhysicsBoneChainConfig>,
        stripParentWeights: Boolean,
        corridorRadius: Float
    ): Triple<MeshData, Int, Int> {
        val vc = mesh.vertexCount
        val jointIndices = mesh.jointIndices.copyOf(vc * 4)
        val jointWeights = mesh.jointWeights.copyOf(vc * 4)
        val restWorlds = skeleton.computeBoneWorldMatrices(skeleton.bones.associate { it.id to Vec3.ZERO })
        val boneIndexById = skeleton.bones.mapIndexed { idx, b -> b.id to idx }.toMap()

        var paintedCount = 0
        var strippedCount = 0
        val paintedSet = HashSet<Int>()

        for (chain in createdChains) {
            val segments = chain.boneIds.mapNotNull { bId ->
                val b = skeleton.bones.firstOrNull { it.id == bId } ?: return@mapNotNull null
                val idx = boneIndexById[bId] ?: return@mapNotNull null
                val mat = restWorlds[bId] ?: Math3D.identity()
                val head = Math3D.transformPoint(mat, Vec3.ZERO)
                val tail = Math3D.transformPoint(mat, skeleton.boneTailLocalOffset(b))
                Triple(idx, head, tail)
            }
            if (segments.isEmpty()) continue

            // Score every vertex by minimum distance to this chain's segments
            val candidates = ArrayList<Pair<Int, Float>>()
            var nearestIdx = -1
            var nearestDist = Float.POSITIVE_INFINITY

            for (v in 0 until vc) {
                val o = v * 3
                val p = Vec3(mesh.vertices[o], mesh.vertices[o + 1], mesh.vertices[o + 2])
                var minD = Float.POSITIVE_INFINITY
                for ((_, a, b) in segments) {
                    val d = pointToSegmentDist(p, a, b)
                    if (d < minD) minD = d
                }
                if (minD < nearestDist) {
                    nearestDist = minD
                    nearestIdx = v
                }
                if (minD <= corridorRadius) {
                    candidates += v to minD
                }
            }

            // If mesh has no pre-modeled ribbon vertices inside corridor, grab closest 6 attachment cluster vertices
            if (candidates.isEmpty() && nearestIdx >= 0) {
                val fallback = (0 until vc).map { v ->
                    val o = v * 3
                    val p = Vec3(mesh.vertices[o], mesh.vertices[o + 1], mesh.vertices[o + 2])
                    val minD = segments.minOf { (_, a, b) -> pointToSegmentDist(p, a, b) }
                    v to minD
                }.sortedBy { it.second }.take(min(8, vc))
                candidates.addAll(fallback)
            }

            val sigma = max(corridorRadius * 0.55f, 0.05f)
            val invTwoSigmaSq = 1f / (2f * sigma * sigma)

            for ((v, _) in candidates) {
                val o = v * 3
                val p = Vec3(mesh.vertices[o], mesh.vertices[o + 1], mesh.vertices[o + 2])

                // Smooth Gaussian-gradient weight distribution along the new chain bones
                val boneScores = segments.map { (bIdx, a, b) ->
                    val d = pointToSegmentDist(p, a, b)
                    bIdx to exp(-(d * d) * invTwoSigmaSq).coerceAtLeast(1e-4f)
                }.sortedByDescending { it.second }.take(4)

                val wBase = v * 4
                var hadParentWeight = false
                for (slot in 0 until 4) {
                    if (jointIndices[wBase + slot] == parentBoneIndex && jointWeights[wBase + slot] > 1e-4f) {
                        hadParentWeight = true
                    }
                }

                // Assign up to 4 normalized chain bone weights (sum == 1.0f)
                var sum = 0f
                for (slot in 0 until 4) {
                    if (slot < boneScores.size) {
                        jointIndices[wBase + slot] = boneScores[slot].first
                        jointWeights[wBase + slot] = boneScores[slot].second
                        sum += boneScores[slot].second
                    } else {
                        jointIndices[wBase + slot] = 0
                        jointWeights[wBase + slot] = 0f
                    }
                }

                // Strip conflicting rigid parent bone weight cleanly if requested
                if (stripParentWeights) {
                    var postStripSum = 0f
                    for (slot in 0 until 4) {
                        if (jointIndices[wBase + slot] == parentBoneIndex) {
                            jointWeights[wBase + slot] = 0f
                        }
                        postStripSum += jointWeights[wBase + slot]
                    }
                    if (postStripSum > 1e-6f) {
                        for (slot in 0 until 4) jointWeights[wBase + slot] /= postStripSum
                    } else if (boneScores.isNotEmpty()) {
                        jointIndices[wBase] = boneScores.first().first
                        jointWeights[wBase] = 1f
                    }
                    if (hadParentWeight) strippedCount++
                } else if (sum > 1e-6f) {
                    for (slot in 0 until 4) jointWeights[wBase + slot] /= sum
                }

                if (paintedSet.add(v)) paintedCount++
            }
        }

        val updatedMesh = mesh.copy(
            jointIndices = jointIndices,
            jointWeights = jointWeights
        ).bumpVersion()

        return Triple(updatedMesh, paintedCount, strippedCount)
    }

    private fun pointToSegmentDist(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val lenSq = ab.dot(ab)
        val t = if (lenSq > 1e-10f) ((p - a).dot(ab) / lenSq).coerceIn(0f, 1f) else 0f
        val closest = a + ab * t
        val dx = p.x - closest.x; val dy = p.y - closest.y; val dz = p.z - closest.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
