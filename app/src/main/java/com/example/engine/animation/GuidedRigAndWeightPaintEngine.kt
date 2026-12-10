package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.CalibratePreviewMotion
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.MeshData
import com.example.engine.model.NativeTurboBatchBridge
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import com.example.engine.model.WeightPaintBrush
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Guided Body + 5-Finger Hand Rigging, Joint Snap/Mirror, Calibrate Pose Offset,
 * and Live 3D Weight Paint Engine (Phase D1).
 *
 * 100% offline-first, deterministic, and strictly respects [SkeletonData.MAX_BONES] (64),
 * Top-4 normalized skin weights (sum == 1.0), and `#00FF00` / MP4 export purity.
 */
object GuidedRigAndWeightPaintEngine {

    private val FINGER_ORDER = listOf("thumb", "index", "middle", "ring", "pinky")
    private val FINGER_LABELS = mapOf(
        "thumb" to "Thumb",
        "index" to "Index",
        "middle" to "Middle",
        "ring" to "Ring",
        "pinky" to "Pinky"
    )
    private val FINGER_ID_REGEX = Regex("^(l|r)_(thumb|index|middle|ring|pinky)_[123]$")

    data class JointGuideInfo(
        val id: String,
        val title: String,
        val helperTip: String,
        val side: JointSide,
        val diagramNormX: Float, // 0..1 on front silhouette guide
        val diagramNormY: Float  // 0..1 top-to-bottom on front silhouette guide
    )

    enum class JointSide { CENTER, RIGHT, LEFT }

    data class MeshQuickStats(
        val triangleCount: Int,
        val vertexCount: Int,
        val heightMeters: Float,
        val heightCm: Float,
        val heightInches: Float,
        val boneCount: Int
    )

    data class HandRigResult(
        val node: SceneNode,
        val addedFingerBones: Int,
        val totalBones: Int,
        val fingerCountPerHand: Int,
        val mirrored: Boolean
    )

    data class WeightPaintResult(
        val mesh: MeshData,
        val affectedVertices: Int,
        val mirroredVertices: Int,
        val boneIndex: Int,
        val mirrorBoneIndex: Int
    )

    fun computeMeshQuickStats(node: SceneNode): MeshQuickStats {
        val mesh = node.mesh
        val tris = mesh?.triangleCount ?: 0
        val verts = mesh?.vertexCount ?: 0
        val bounds = mesh?.computeLocalBounds()
        val heightM = if (bounds != null) {
            ((bounds.max.y - bounds.min.y) * abs(node.transform.scale.y)).coerceAtLeast(0f)
        } else {
            0f
        }
        val heightCm = heightM * 100f
        val heightIn = heightCm / 2.54f
        val bones = node.skeleton?.bones?.size ?: 0
        return MeshQuickStats(
            triangleCount = tris,
            vertexCount = verts,
            heightMeters = heightM,
            heightCm = heightCm,
            heightInches = heightIn,
            boneCount = bones
        )
    }

    /**
     * Classifies a bone as Centerline (Amber/Gold), Right (Green), or Left (Cyan) for color-coded
     * 3D joint pin rendering and Visual Joint Guide highlighting.
     */
    fun classifyJointSide(boneId: String, boneName: String = boneId): JointSide {
        val idLow = boneId.lowercase()
        val nameLow = boneName.lowercase()
        if (idLow.startsWith("l_") || idLow.endsWith("_l") || idLow.startsWith("fl_") || idLow.startsWith("bl_") ||
            nameLow.startsWith("l_") || nameLow.endsWith("_l") || nameLow.contains("left")
        ) {
            return JointSide.LEFT
        }
        if (idLow.startsWith("r_") || idLow.endsWith("_r") || idLow.startsWith("fr_") || idLow.startsWith("br_") ||
            nameLow.startsWith("r_") || nameLow.endsWith("_r") || nameLow.contains("right")
        ) {
            return JointSide.RIGHT
        }
        return JointSide.CENTER
    }

    /**
     * Returns anatomical helper guidance for the Visual Joint Placement Guide Card.
     */
    fun guideInfoForBone(boneIdOrName: String?): JointGuideInfo {
        val raw = boneIdOrName?.trim().orEmpty()
        val norm = raw.lowercase()
        return when {
            norm.contains("head") -> JointGuideInfo(
                id = "head",
                title = "Head Pivot",
                helperTip = "Place at the base of the skull behind the jaw for clean nods and turns.",
                side = JointSide.CENTER,
                diagramNormX = 0.50f,
                diagramNormY = 0.12f
            )
            norm.contains("neck") -> JointGuideInfo(
                id = "neck",
                title = "Neck Base",
                helperTip = "Center on the collarbone line so the chin rotates without collapsing.",
                side = JointSide.CENTER,
                diagramNormX = 0.50f,
                diagramNormY = 0.20f
            )
            norm.contains("chest") || norm.contains("spine") -> JointGuideInfo(
                id = "chest",
                title = "Chest & Spine",
                helperTip = "Keep aligned on centerline (X = 0) at the lower ribcage midpoint.",
                side = JointSide.CENTER,
                diagramNormX = 0.50f,
                diagramNormY = 0.34f
            )
            norm.contains("pelvis") || norm.contains("hip") || norm == "root" -> JointGuideInfo(
                id = "pelvis",
                title = "Pelvis / Root",
                helperTip = "Place at the center of the hips (X = 0) to balance walk and jump cycles.",
                side = JointSide.CENTER,
                diagramNormX = 0.50f,
                diagramNormY = 0.50f
            )
            norm.contains("shoulder") -> {
                val side = classifyJointSide(norm)
                JointGuideInfo(
                    id = norm,
                    title = if (side == JointSide.LEFT) "Left Shoulder" else "Right Shoulder",
                    helperTip = "Place inside the outer deltoid socket so arms lift without pinching.",
                    side = side,
                    diagramNormX = if (side == JointSide.LEFT) 0.33f else 0.67f,
                    diagramNormY = 0.25f
                )
            }
            norm.contains("upper_arm") || norm.contains("forearm") || norm.contains("elbow") -> {
                val side = classifyJointSide(norm)
                JointGuideInfo(
                    id = norm,
                    title = if (side == JointSide.LEFT) "Left Arm / Elbow" else "Right Arm / Elbow",
                    helperTip = "Align slightly behind the elbow crease for natural inward arm bends.",
                    side = side,
                    diagramNormX = if (side == JointSide.LEFT) 0.22f else 0.78f,
                    diagramNormY = 0.38f
                )
            }
            norm.contains("hand") || norm.contains("wrist") || FINGER_ID_REGEX.matches(norm) -> {
                val side = classifyJointSide(norm)
                JointGuideInfo(
                    id = norm,
                    title = if (side == JointSide.LEFT) "Left Wrist / Hand" else "Right Wrist / Hand",
                    helperTip = "Center at the wrist bone crease before running 5-Finger Hand Rig.",
                    side = side,
                    diagramNormX = if (side == JointSide.LEFT) 0.14f else 0.86f,
                    diagramNormY = 0.52f
                )
            }
            norm.contains("thigh") || norm.contains("shin") || norm.contains("knee") -> {
                val side = classifyJointSide(norm)
                JointGuideInfo(
                    id = norm,
                    title = if (side == JointSide.LEFT) "Left Leg / Knee" else "Right Leg / Knee",
                    helperTip = "Keep knees slightly forward of the shin axis to guide IK bend direction.",
                    side = side,
                    diagramNormX = if (side == JointSide.LEFT) 0.41f else 0.59f,
                    diagramNormY = 0.71f
                )
            }
            norm.contains("foot") || norm.contains("ankle") -> {
                val side = classifyJointSide(norm)
                JointGuideInfo(
                    id = norm,
                    title = if (side == JointSide.LEFT) "Left Ankle / Foot" else "Right Ankle / Foot",
                    helperTip = "Sit just above the heel bone so feet plant flat on the ground plane.",
                    side = side,
                    diagramNormX = if (side == JointSide.LEFT) 0.40f else 0.60f,
                    diagramNormY = 0.90f
                )
            }
            else -> JointGuideInfo(
                id = "pelvis",
                title = "Body Joint Placement",
                helperTip = "Gold = Centerline, Green = Right, Cyan = Left. Tap any bone to snap or mirror.",
                side = JointSide.CENTER,
                diagramNormX = 0.50f,
                diagramNormY = 0.50f
            )
        }
    }

    /**
     * Generates articulated 2..5 finger hand rigs (3 phalanx bones per finger + oriented thumb =
     * up to 15 bones per hand, 30 total when mirrored) parented to `l_hand` and `r_hand`,
     * and binds hand/finger vertices with strictly normalized Top-4 skin weights.
     *
     * Idempotent: strips any previous generated finger bones before appending new ones so
     * re-running never duplicates bones or exceeds [SkeletonData.MAX_BONES] (64).
     */
    fun rigHandFingers(
        node: SceneNode,
        fingerCount: Int = 5,
        mirror: Boolean = true,
        thumbAngleDeg: Float = 35f
    ): HandRigResult {
        val clampedCount = fingerCount.coerceIn(2, 5)
        val clampedThumbAngle = thumbAngleDeg.coerceIn(-75f, 75f)
        val ensuredNode = if (node.skeleton == null || node.skeleton.bones.isEmpty()) {
            if (node.mesh != null) AutoRigEngine.autoRigNode(node, AutoRigTemplate.HUMAN) else node
        } else {
            node
        }
        val baseSkel = ensuredNode.skeleton ?: return HandRigResult(ensuredNode, 0, 0, clampedCount, mirror)

        // Strip previously generated finger bones so operation is cleanly idempotent
        val strippedBones = baseSkel.bones.filterNot { FINGER_ID_REGEX.matches(it.id.lowercase()) }.toMutableList()
        val skelNoFingers = SkeletonData(strippedBones)

        val lHand = skelNoFingers.findBone("l_hand")
            ?: skelNoFingers.findBone("LeftHand")
            ?: skelNoFingers.findBone("l_forearm")
        val rHand = skelNoFingers.findBone("r_hand")
            ?: skelNoFingers.findBone("RightHand")
            ?: skelNoFingers.findBone("r_forearm")

        if (lHand == null && rHand == null) {
            return HandRigResult(ensuredNode, 0, strippedBones.size, clampedCount, mirror)
        }

        // Compute rest world hand positions and canonical palm scale
        val restPos = skelNoFingers.computeWorldJointPositions(strippedBones.associate { it.id to Vec3.ZERO })
        val bounds = ensuredNode.mesh?.computeLocalBounds()
        val charHeight = if (bounds != null) (bounds.max.y - bounds.min.y).coerceAtLeast(0.4f) else 1.75f
        val palmLen = (rHand?.length ?: lHand?.length ?: (charHeight * 0.06f)).coerceIn(charHeight * 0.035f, charHeight * 0.11f)
        val palmWidth = palmLen * 0.72f

        // Choose which sides to generate (both L & R when mirrored, or single right/available side when !mirror)
        val sidesToBuild = buildList {
            if (mirror) {
                if (rHand != null) add(Pair("r", rHand))
                if (lHand != null) add(Pair("l", lHand))
            } else {
                if (rHand != null) add(Pair("r", rHand))
                else if (lHand != null) add(Pair("l", lHand))
            }
        }

        // Canonical right-hand outward axis (normalized) so L and R are exact X-mirrors (<= 0.001 m)
        val rDirWorld: Vec3 = run {
            val pair = rHand?.let { restPos[it.id] }
            if (pair != null) {
                val delta = pair.second - pair.first
                if (delta.length() > 1e-4f) delta.normalized() else Vec3(1f, -0.25f, 0f).normalized()
            } else {
                val lPair = lHand?.let { restPos[it.id] }
                if (lPair != null) {
                    val d = lPair.second - lPair.first
                    if (d.length() > 1e-4f) Vec3(-d.x, d.y, d.z).normalized() else Vec3(1f, -0.25f, 0f).normalized()
                } else {
                    Vec3(1f, -0.25f, 0f).normalized()
                }
            }
        }

        // Guarantee exact X-mirroring of hand bone rest positions if mirror == true and both hands exist
        if (mirror && lHand != null && rHand != null) {
            val rPair = restPos[rHand.id]
            val lPair = restPos[lHand.id]
            if (rPair != null && lPair != null) {
                val avgAbsX = (abs(rPair.first.x) + abs(lPair.first.x)) * 0.5f
                val avgY = (rPair.first.y + lPair.first.y) * 0.5f
                val avgZ = (rPair.first.z + lPair.first.z) * 0.5f
                val rSign = if (rPair.first.x >= 0f) 1f else -1f
                val rTargetHead = Vec3(rSign * avgAbsX, avgY, avgZ)
                val lTargetHead = Vec3(-rSign * avgAbsX, avgY, avgZ)
                val rParentHead = rHand.parentId?.let { restPos[it]?.first } ?: Vec3.ZERO
                val lParentHead = lHand.parentId?.let { restPos[it]?.first } ?: Vec3.ZERO
                val rIdx = strippedBones.indexOfFirst { it.id == rHand.id }
                val lIdx = strippedBones.indexOfFirst { it.id == lHand.id }
                if (rIdx >= 0) {
                    strippedBones[rIdx] = strippedBones[rIdx].copy(localOffset = rTargetHead - rParentHead)
                }
                if (lIdx >= 0) {
                    strippedBones[lIdx] = strippedBones[lIdx].copy(localOffset = lTargetHead - lParentHead)
                }
            }
        }

        val activeFingers = FINGER_ORDER.take(clampedCount)
        val thumbAngleRad = clampedThumbAngle * (PI.toFloat() / 180f)
        val addedBones = ArrayList<BoneNode>(sidesToBuild.size * clampedCount * 3)

        for ((sidePrefix, handBone) in sidesToBuild) {
            val isRight = (sidePrefix == "r")
            // Outward axis along the hand (exact X-mirror between R and L)
            val fwd = if (isRight) rDirWorld else Vec3(-rDirWorld.x, rDirWorld.y, rDirWorld.z)
            // Palm front/forward (+Z) and dorsal/back axis
            val zAxis = Vec3(0f, 0f, 1f)
            val upAxis = fwd.cross(zAxis).let { c ->
                if (c.length() > 1e-4f) c.normalized() else Vec3(0f, 1f, 0f)
            }
            val spreadAxis = upAxis.cross(fwd).let { c ->
                if (c.length() > 1e-4f) c.normalized() else Vec3(0f, 0f, 1f)
            }
            // Ensure spreadAxis points toward +Z (thumb side) identically on both hands so X-mirror is exact
            val spreadZ = if (spreadAxis.z >= 0f) spreadAxis else spreadAxis * -1f

            val nonThumbCount = (clampedCount - 1).coerceAtLeast(1)
            for ((fIdx, fingerKey) in activeFingers.withIndex()) {
                val label = FINGER_LABELS[fingerKey] ?: fingerKey
                val sideLabel = if (isRight) "R" else "L"

                val isThumb = (fingerKey == "thumb")
                val baseOffset: Vec3
                val segDir: Vec3
                val totalFingerLen: Float

                if (isThumb) {
                    // Thumb branches off near the wrist-palm base toward +Z rotated by thumbAngleDeg
                    baseOffset = fwd * (palmLen * 0.34f) + spreadZ * (palmWidth * 0.44f)
                    val dirRaw = fwd * cos(thumbAngleRad) + spreadZ * sin(thumbAngleRad)
                    segDir = dirRaw.normalized()
                    totalFingerLen = palmLen * 0.78f
                } else {
                    val slot = fIdx - 1 // 0..(nonThumbCount-1)
                    val tSpread = if (nonThumbCount == 1) 0f else (0.5f - slot.toFloat() / (nonThumbCount - 1).toFloat())
                    val lengthRatio = when (fingerKey) {
                        "index" -> 0.94f
                        "middle" -> 1.04f
                        "ring" -> 0.96f
                        "pinky" -> 0.76f
                        else -> 0.90f
                    }
                    baseOffset = fwd * (palmLen * 0.96f) + spreadZ * (tSpread * palmWidth * 0.84f)
                    // Subtle fan splay for natural finger silhouette
                    val splay = tSpread * 0.14f
                    segDir = (fwd + spreadZ * splay).normalized()
                    totalFingerLen = palmLen * lengthRatio
                }

                // 3 phalanges per finger: proximal (46%), intermediate (32%), distal (22%)
                val segLens = floatArrayOf(totalFingerLen * 0.46f, totalFingerLen * 0.32f, totalFingerLen * 0.22f)
                var parentId = handBone.id
                for (p in 0 until 3) {
                    if (strippedBones.size + addedBones.size >= SkeletonData.MAX_BONES) break
                    val segLen = segLens[p].coerceAtLeast(0.008f)
                    val localOff = if (p == 0) baseOffset else segDir * segLens[p - 1]
                    val tailOff = segDir * segLen
                    val boneId = "${sidePrefix}_${fingerKey}_${p + 1}"
                    val boneName = "${sideLabel}_${label}_${p + 1}"
                    addedBones.add(
                        BoneNode(
                            id = boneId,
                            name = boneName,
                            parentId = parentId,
                            localOffset = localOff,
                            length = segLen,
                            poseRotation = Vec3.ZERO,
                            tailOffset = tailOff
                        )
                    )
                    parentId = boneId
                }
            }
        }

        val finalBones = (strippedBones + addedBones).take(SkeletonData.MAX_BONES)
        val newSkeleton = SkeletonData(finalBones)

        // Automatically bind hand/finger zone vertices smoothly to new finger bones while preserving body weights
        val updatedMesh = ensuredNode.mesh?.let { mesh ->
            bindHandZoneWeights(mesh, newSkeleton, addedBones.map { it.id }.toSet(), palmLen)
        }

        val updatedNode = ensuredNode.copy(
            skeleton = newSkeleton,
            mesh = updatedMesh ?: ensuredNode.mesh,
            handFingerCount = clampedCount,
            thumbAngleDeg = clampedThumbAngle,
            useDualQuaternionSkinning = true
        )

        return HandRigResult(
            node = updatedNode,
            addedFingerBones = addedBones.size,
            totalBones = finalBones.size,
            fingerCountPerHand = clampedCount,
            mirrored = mirror
        )
    }

    /**
     * Binds vertices in the hand/finger region smoothly to the newly generated finger bones
     * (and ensures every mesh vertex has valid, strictly normalized Top-4 skin weights).
     */
    private fun bindHandZoneWeights(
        mesh: MeshData,
        skeleton: SkeletonData,
        fingerBoneIds: Set<String>,
        palmLen: Float
    ): MeshData {
        val vCount = mesh.vertexCount
        if (vCount <= 0 || skeleton.bones.isEmpty()) return mesh
        val hasExistingWeights = mesh.jointIndices.size >= vCount * 4 && mesh.jointWeights.size >= vCount * 4

        val outIdx = if (hasExistingWeights) mesh.jointIndices.copyOf() else IntArray(vCount * 4)
        val outWgt = if (hasExistingWeights) mesh.jointWeights.copyOf() else FloatArray(vCount * 4)

        if (!hasExistingWeights) {
            return AutoRigEngine.bindSkinGvb(mesh, skeleton, voxelRes = 36)
        }

        val worldJoints = skeleton.computeWorldJointPositions(skeleton.bones.associate { it.id to Vec3.ZERO })
        val boneIndexById = skeleton.bones.withIndex().associate { it.value.id to it.index }
        val fingerIndices = fingerBoneIds.mapNotNull { boneIndexById[it] }
        if (fingerIndices.isEmpty()) return mesh

        val influenceRadius = (palmLen * 2.25f).coerceAtLeast(0.08f)
        val influenceRadiusSq = influenceRadius * influenceRadius
        val eps = (palmLen * 0.14f).coerceAtLeast(0.005f)
        val maxBoneIdx = skeleton.bones.size - 1
        val verts = mesh.vertices

        for (i in 0 until vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            val vz = verts[i * 3 + 2]
            val vp = Vec3(vx, vy, vz)

            // Check distance to nearest finger bone segment
            var nearestFingerDistSq = Float.POSITIVE_INFINITY
            for (bIdx in fingerIndices) {
                val bone = skeleton.bones[bIdx]
                val seg = worldJoints[bone.id] ?: continue
                val d2 = pointToSegmentDistSq(vp, seg.first, seg.second)
                if (d2 < nearestFingerDistSq) nearestFingerDistSq = d2
            }
            if (nearestFingerDistSq > influenceRadiusSq) continue

            // Blend existing hand bone influence with close finger bones via inverse-cubic distance
            val accum = LinkedHashMap<Int, Float>(8)
            val base = i * 4
            val blendOut = (1f - sqrt(nearestFingerDistSq) / influenceRadius).coerceIn(0f, 1f)
            val keepExisting = (1f - blendOut * 0.82f).coerceIn(0.18f, 1f)
            for (k in 0 until 4) {
                val w = outWgt[base + k]
                val b = outIdx[base + k]
                if (w > 1e-5f && b in 0..maxBoneIdx) {
                    accum[b] = (accum[b] ?: 0f) + w * keepExisting
                }
            }
            var fingerWeightSum = 0f
            val fingerTemp = ArrayList<Pair<Int, Float>>(4)
            for (bIdx in fingerIndices) {
                val bone = skeleton.bones[bIdx]
                val seg = worldJoints[bone.id] ?: continue
                val d2 = pointToSegmentDistSq(vp, seg.first, seg.second)
                if (d2 <= influenceRadiusSq) {
                    val d = sqrt(d2)
                    val w = 1f / ((d + eps) * (d + eps) * (d + eps) + 1e-6f)
                    fingerTemp.add(bIdx to w)
                    fingerWeightSum += w
                }
            }
            if (fingerWeightSum > 1e-6f) {
                val targetShare = blendOut * 0.82f
                for ((bIdx, rawW) in fingerTemp) {
                    val normW = (rawW / fingerWeightSum) * targetShare
                    accum[bIdx] = (accum[bIdx] ?: 0f) + normW
                }
            }
            writeNormalizedTop4(accum, outIdx, outWgt, base, maxBoneIdx)
        }

        return mesh.copy(jointIndices = outIdx, jointWeights = outWgt).bumpVersion()
    }

    /**
     * Snaps a skeleton joint cleanly using Midpoint (volume centroid) or Front Part (+Z front surface),
     * optionally locking centerline X = 0 (`snapToCenter = true`) and mirroring L <-> R (`mirror = true`).
     */
    fun snapRigJoint(
        node: SceneNode,
        jointName: String,
        placement: JointPlacementMode = JointPlacementMode.MIDPOINT,
        snapToCenter: Boolean = false,
        mirror: Boolean = true
    ): SceneNode {
        val skel = node.skeleton ?: return node
        val targetBone = skel.findBone(jointName) ?: return node
        val restPos = skel.computeWorldJointPositions(skel.bones.associate { it.id to Vec3.ZERO })
        val curHead = restPos[targetBone.id]?.first ?: return node

        val mesh = node.mesh
        var newWorldHead = curHead
        if (mesh != null && mesh.vertexCount >= 4) {
            val bounds = mesh.computeLocalBounds()
            val extent = maxOf(bounds.max.x - bounds.min.x, bounds.max.y - bounds.min.y, bounds.max.z - bounds.min.z).coerceAtLeast(0.1f)
            val slabR = extent * 0.14f
            val slabRSq = slabR * slabR
            val verts = mesh.vertices
            var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            var count = 0
            val stride = (mesh.vertexCount / 1600).coerceAtLeast(1)
            var idx = 0
            while (idx < mesh.vertexCount) {
                val vx = verts[idx * 3]
                val vy = verts[idx * 3 + 1]
                val vz = verts[idx * 3 + 2]
                val dx = vx - curHead.x
                val dy = vy - curHead.y
                val dz = vz - curHead.z
                if (dx * dx + dy * dy + dz * dz <= slabRSq) {
                    if (vx < minX) minX = vx; if (vx > maxX) maxX = vx
                    if (vy < minY) minY = vy; if (vy > maxY) maxY = vy
                    if (vz < minZ) minZ = vz; if (vz > maxZ) maxZ = vz
                    count++
                }
                idx += stride
            }
            if (count > 0) {
                val midX = (minX + maxX) * 0.5f
                val midY = (minY + maxY) * 0.5f
                val midZ = (minZ + maxZ) * 0.5f
                newWorldHead = when (placement) {
                    JointPlacementMode.MIDPOINT -> Vec3(
                        curHead.x * 0.35f + midX * 0.65f,
                        curHead.y * 0.35f + midY * 0.65f,
                        curHead.z * 0.20f + midZ * 0.80f
                    )
                    JointPlacementMode.FRONT_PART -> Vec3(
                        curHead.x * 0.45f + midX * 0.55f,
                        curHead.y * 0.45f + midY * 0.55f,
                        // Pull cleanly toward front surface (+Z) while staying inside mesh
                        midZ + (maxZ - midZ) * 0.62f
                    )
                }
            }
        }

        if (snapToCenter) {
            newWorldHead = Vec3(0f, newWorldHead.y, newWorldHead.z)
        }

        val updatedBones = skel.bones.toMutableList()
        fun applyWorldHead(boneId: String, desiredWorldHead: Vec3) {
            val bIdx = updatedBones.indexOfFirst { it.id == boneId }
            if (bIdx < 0) return
            val bone = updatedBones[bIdx]
            val parentWorldHead = bone.parentId?.let { restPos[it]?.first } ?: Vec3.ZERO
            updatedBones[bIdx] = bone.copy(localOffset = desiredWorldHead - parentWorldHead)
        }

        applyWorldHead(targetBone.id, newWorldHead)

        if (mirror && !snapToCenter) {
            val partnerId = findSymmetricPartnerId(skel, targetBone.id)
            if (partnerId != null && partnerId != targetBone.id) {
                applyWorldHead(partnerId, Vec3(-newWorldHead.x, newWorldHead.y, newWorldHead.z))
            }
        }

        return node.copy(skeleton = SkeletonData(updatedBones))
    }

    /**
     * Mirrors all Left -> Right or Right -> Left joint positions across X = 0.
     */
    fun mirrorBodyJoints(node: SceneNode, leftToRight: Boolean): SceneNode {
        val skel = node.skeleton ?: return node
        val restPos = skel.computeWorldJointPositions(skel.bones.associate { it.id to Vec3.ZERO })
        val updatedBones = skel.bones.toMutableList()

        for (bone in skel.bones) {
            val side = classifyJointSide(bone.id, bone.name)
            val isSource = if (leftToRight) side == JointSide.LEFT else side == JointSide.RIGHT
            if (!isSource) continue
            val partnerId = findSymmetricPartnerId(skel, bone.id) ?: continue
            val srcHead = restPos[bone.id]?.first ?: continue
            val mirroredHead = Vec3(-srcHead.x, srcHead.y, srcHead.z)
            val pIdx = updatedBones.indexOfFirst { it.id == partnerId }
            if (pIdx >= 0) {
                val pBone = updatedBones[pIdx]
                val pParentHead = pBone.parentId?.let { restPos[it]?.first } ?: Vec3.ZERO
                updatedBones[pIdx] = pBone.copy(localOffset = mirroredHead - pParentHead)
            }
        }
        return node.copy(skeleton = SkeletonData(updatedBones))
    }

    /**
     * Applies additive Calibrate Pose Offsets (degrees) to a body part (Shoulders, UpperArms,
     * Forearms, Hands, Hips, Legs, Feet), automatically mirroring Y/Z sign across L/R when `mirror = true`.
     */
    fun calibratePoseOffset(
        node: SceneNode,
        bodyPart: PoseOffsetBodyPart,
        offsetX: Float,
        offsetY: Float,
        offsetZ: Float,
        mirror: Boolean = true
    ): SceneNode {
        val skel = node.skeleton ?: return node
        val cx = offsetX.coerceIn(-90f, 90f)
        val cy = offsetY.coerceIn(-90f, 90f)
        val cz = offsetZ.coerceIn(-90f, 90f)
        val nextOffsets = node.poseOffsets.toMutableMap()

        if (bodyPart.centerBoneIds.isNotEmpty()) {
            for (cid in bodyPart.centerBoneIds) {
                skel.findBone(cid)?.let { b ->
                    nextOffsets[b.id] = Vec3(cx, cy, cz)
                }
            }
        } else {
            for (rid in bodyPart.rightBoneIds) {
                skel.findBone(rid)?.let { b ->
                    nextOffsets[b.id] = Vec3(cx, cy, cz)
                }
            }
            if (mirror) {
                for (lid in bodyPart.leftBoneIds) {
                    skel.findBone(lid)?.let { b ->
                        // Mirror pitch stays same X, yaw/roll invert cleanly across YZ symmetry plane
                        nextOffsets[b.id] = Vec3(cx, -cy, -cz)
                    }
                }
            }
        }

        return node.copy(poseOffsets = nextOffsets)
    }

    fun resetPoseOffset(node: SceneNode, bodyPart: PoseOffsetBodyPart, mirror: Boolean = true): SceneNode {
        val skel = node.skeleton ?: return node
        val nextOffsets = node.poseOffsets.toMutableMap()
        val ids = buildList {
            addAll(bodyPart.centerBoneIds)
            addAll(bodyPart.rightBoneIds)
            if (mirror) addAll(bodyPart.leftBoneIds)
        }
        for (id in ids) {
            skel.findBone(id)?.let { nextOffsets.remove(it.id) }
            nextOffsets.remove(id)
        }
        return node.copy(poseOffsets = nextOffsets)
    }

    fun resetAllPoseOffsets(node: SceneNode): SceneNode =
        node.copy(poseOffsets = emptyMap())

    /**
     * Generates a clean calibration preview pose (A-Pose, T-Pose, Idle, Walk, Action) on the skeleton's
     * rest pose rotations so users can inspect deformation live in Step 4 (Calibrate).
     */
    fun applyPreviewPoseToSkeleton(node: SceneNode, motion: CalibratePreviewMotion): SceneNode {
        val skel = node.skeleton ?: return node
        val poseMap: Map<String, Vec3> = when (motion) {
            CalibratePreviewMotion.T_POSE -> mapOf(
                "l_upper_arm" to Vec3(0f, 0f, -35f),
                "r_upper_arm" to Vec3(0f, 0f, 35f),
                "l_forearm" to Vec3(0f, 0f, 0f),
                "r_forearm" to Vec3(0f, 0f, 0f)
            )
            CalibratePreviewMotion.A_POSE -> mapOf(
                "l_upper_arm" to Vec3(0f, 0f, 10f),
                "r_upper_arm" to Vec3(0f, 0f, -10f),
                "l_forearm" to Vec3(0f, 0f, 4f),
                "r_forearm" to Vec3(0f, 0f, -4f)
            )
            CalibratePreviewMotion.IDLE -> mapOf(
                "spine" to Vec3(3f, 0f, 0f),
                "chest" to Vec3(-2f, 2f, 0f),
                "head" to Vec3(2f, -4f, 0f),
                "l_upper_arm" to Vec3(6f, 0f, 14f),
                "r_upper_arm" to Vec3(4f, 0f, -14f),
                "l_forearm" to Vec3(-18f, 0f, 0f),
                "r_forearm" to Vec3(-16f, 0f, 0f)
            )
            CalibratePreviewMotion.WALK -> mapOf(
                "pelvis" to Vec3(0f, 8f, 0f),
                "chest" to Vec3(4f, -10f, 0f),
                "l_thigh" to Vec3(-26f, 0f, 0f),
                "l_shin" to Vec3(14f, 0f, 0f),
                "r_thigh" to Vec3(24f, 0f, 0f),
                "r_shin" to Vec3(34f, 0f, 0f),
                "l_upper_arm" to Vec3(22f, 0f, 10f),
                "r_upper_arm" to Vec3(-24f, 0f, -10f),
                "l_forearm" to Vec3(-20f, 0f, 0f),
                "r_forearm" to Vec3(-28f, 0f, 0f)
            )
            CalibratePreviewMotion.ACTION -> mapOf(
                "pelvis" to Vec3(8f, -18f, 0f),
                "chest" to Vec3(10f, 22f, 0f),
                "head" to Vec3(-6f, -12f, 0f),
                "l_upper_arm" to Vec3(-42f, 18f, -16f),
                "l_forearm" to Vec3(-52f, 0f, 0f),
                "r_upper_arm" to Vec3(-18f, -20f, 32f),
                "r_forearm" to Vec3(-64f, 0f, 0f),
                "l_thigh" to Vec3(-34f, 0f, -8f),
                "l_shin" to Vec3(40f, 0f, 0f),
                "r_thigh" to Vec3(22f, 0f, 8f),
                "r_shin" to Vec3(26f, 0f, 0f)
            )
        }
        val updatedBones = skel.bones.map { b ->
            val rot = poseMap[b.id] ?: Vec3.ZERO
            b.copy(poseRotation = rot)
        }
        return node.copy(skeleton = SkeletonData(updatedBones))
    }

    /**
     * Interactive 3D Weight Paint Stroke with 5 brushes:
     * - [WeightPaintBrush.DRAW]: blends active bone weight toward `targetWeight`
     * - [WeightPaintBrush.SUBTRACT]: blends active bone weight toward `0.0`
     * - [WeightPaintBrush.BLUR]: smooths active bone weight across 1-ring mesh neighbors
     * - [WeightPaintBrush.SMEAR]: pulls weights along `dragDir` from behind the brush center
     * - [WeightPaintBrush.GRADIENT]: linear 0..targetWeight ramp from `strokeStartLocal` to `centerLocal`
     *
     * Strictly normalizes Top-4 weights to sum == 1.0 when `autoNormalize == true` (default),
     * mirrors onto the symmetric `_L` <-> `_R` bone when `mirror == true`, and calls `bumpVersion()`
     * so GPU VBO skin weights and DQS deform update immediately.
     */
    fun paintBoneWeight(
        mesh: MeshData,
        skeleton: SkeletonData,
        boneName: String,
        brush: WeightPaintBrush,
        centerLocal: Vec3,
        radius: Float = 0.16f,
        strength: Float = 0.55f,
        targetWeight: Float = 1.0f,
        autoNormalize: Boolean = true,
        mirror: Boolean = true,
        dragDir: Vec3 = Vec3(0f, 1f, 0f),
        strokeStartLocal: Vec3? = null
    ): WeightPaintResult {
        val vCount = mesh.vertexCount
        if (vCount <= 0 || skeleton.bones.isEmpty()) {
            return WeightPaintResult(mesh, 0, 0, -1, -1)
        }
        val bone = skeleton.findBone(boneName) ?: skeleton.bones.first()
        val boneIndex = skeleton.bones.indexOfFirst { it.id == bone.id }
        if (boneIndex < 0 || boneIndex >= SkeletonData.MAX_BONES) {
            return WeightPaintResult(mesh, 0, 0, -1, -1)
        }

        val ensuredMesh = if (mesh.jointIndices.size < vCount * 4 || mesh.jointWeights.size < vCount * 4) {
            AutoRigEngine.bindSkinGvb(mesh, skeleton, voxelRes = 32)
        } else {
            mesh
        }

        val outIdx = ensuredMesh.jointIndices.copyOf()
        val outWgt = ensuredMesh.jointWeights.copyOf()

        val safeRadius = radius.coerceIn(0.02f, 3.0f)
        val safeStrength = strength.coerceIn(0.01f, 1.0f)
        val safeTarget = targetWeight.coerceIn(0f, 1f)
        val maxBoneIdx = (skeleton.bones.size - 1).coerceAtMost(SkeletonData.MAX_BONES - 1)

        // Build adjacency once if BLUR or SMEAR brush is active
        val neighbors = if (brush == WeightPaintBrush.BLUR || brush == WeightPaintBrush.SMEAR) {
            buildVertexAdjacency(ensuredMesh.indices, vCount)
        } else {
            null
        }

        val affected = applySingleSidePaint(
            verts = ensuredMesh.vertices,
            vCount = vCount,
            outIdx = outIdx,
            outWgt = outWgt,
            boneIndex = boneIndex,
            maxBoneIdx = maxBoneIdx,
            brush = brush,
            center = centerLocal,
            radius = safeRadius,
            strength = safeStrength,
            targetWeight = safeTarget,
            autoNormalize = autoNormalize,
            dragDir = dragDir,
            strokeStart = strokeStartLocal,
            neighbors = neighbors
        )

        var mirrorBoneIdx = -1
        var mirroredCount = 0
        if (mirror) {
            val partnerId = findSymmetricPartnerId(skeleton, bone.id)
            if (partnerId != null && partnerId != bone.id) {
                mirrorBoneIdx = skeleton.bones.indexOfFirst { it.id == partnerId }
                if (mirrorBoneIdx in 0..maxBoneIdx) {
                    val mirroredCenter = Vec3(-centerLocal.x, centerLocal.y, centerLocal.z)
                    val mirroredDir = Vec3(-dragDir.x, dragDir.y, dragDir.z)
                    val mirroredStart = strokeStartLocal?.let { Vec3(-it.x, it.y, it.z) }
                    mirroredCount = applySingleSidePaint(
                        verts = ensuredMesh.vertices,
                        vCount = vCount,
                        outIdx = outIdx,
                        outWgt = outWgt,
                        boneIndex = mirrorBoneIdx,
                        maxBoneIdx = maxBoneIdx,
                        brush = brush,
                        center = mirroredCenter,
                        radius = safeRadius,
                        strength = safeStrength,
                        targetWeight = safeTarget,
                        autoNormalize = autoNormalize,
                        dragDir = mirroredDir,
                        strokeStart = mirroredStart,
                        neighbors = neighbors
                    )
                }
            }
        }

        val updatedMesh = ensuredMesh.copy(jointIndices = outIdx, jointWeights = outWgt).bumpVersion()
        return WeightPaintResult(
            mesh = updatedMesh,
            affectedVertices = affected,
            mirroredVertices = mirroredCount,
            boneIndex = boneIndex,
            mirrorBoneIndex = mirrorBoneIdx
        )
    }

    private fun applySingleSidePaint(
        verts: FloatArray,
        vCount: Int,
        outIdx: IntArray,
        outWgt: FloatArray,
        boneIndex: Int,
        maxBoneIdx: Int,
        brush: WeightPaintBrush,
        center: Vec3,
        radius: Float,
        strength: Float,
        targetWeight: Float,
        autoNormalize: Boolean,
        dragDir: Vec3,
        strokeStart: Vec3?,
        neighbors: Array<IntArray>?
    ): Int {
        val normDir = if (dragDir.length() > 1e-4f) dragDir.normalized() else Vec3(0f, 1f, 0f)
        val gradStart = strokeStart ?: (center - normDir * radius)

        // Dispatch to C++17 batch weight paint kernel (DRAW / SUBTRACT / GRADIENT always,
        // and BLUR / SMEAR on native Android or dense > 4,096-vertex meshes).
        val useBatchKernel = when (brush) {
            WeightPaintBrush.DRAW,
            WeightPaintBrush.SUBTRACT,
            WeightPaintBrush.GRADIENT -> true
            WeightPaintBrush.BLUR,
            WeightPaintBrush.SMEAR -> NativeTurboBatchBridge.isNativeLoaded || vCount > 4096 || neighbors == null
        }
        if (useBatchKernel) {
            val brushCode = when (brush) {
                WeightPaintBrush.DRAW -> NativeTurboBatchBridge.WEIGHT_BRUSH_DRAW
                WeightPaintBrush.SUBTRACT -> NativeTurboBatchBridge.WEIGHT_BRUSH_SUBTRACT
                WeightPaintBrush.BLUR -> NativeTurboBatchBridge.WEIGHT_BRUSH_BLUR
                WeightPaintBrush.SMEAR -> NativeTurboBatchBridge.WEIGHT_BRUSH_SMEAR
                WeightPaintBrush.GRADIENT -> NativeTurboBatchBridge.WEIGHT_BRUSH_GRADIENT
            }
            return NativeTurboBatchBridge.applyWeightPaintBatch(
                verts = verts,
                vCount = vCount,
                jointIndices = outIdx,
                jointWeights = outWgt,
                boneIndex = boneIndex,
                brushType = brushCode,
                center = center,
                radius = radius,
                strength = strength,
                targetWeight = targetWeight,
                autoNormalize = autoNormalize,
                dragDir = normDir,
                strokeStart = gradStart
            )
        }

        val rSq = radius * radius
        // Snapshot current weight for target bone so BLUR/SMEAR read consistently
        val origWeights = if (brush == WeightPaintBrush.BLUR || brush == WeightPaintBrush.SMEAR) {
            FloatArray(vCount) { vi -> getVertexBoneWeight(outIdx, outWgt, vi, boneIndex) }
        } else {
            null
        }

        val gradVec = center - gradStart
        val gradLenSq = max(gradVec.dot(gradVec), 1e-5f)

        var affected = 0
        for (i in 0 until vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            val vz = verts[i * 3 + 2]
            val dx = vx - center.x
            val dy = vy - center.y
            val dz = vz - center.z
            val d2 = dx * dx + dy * dy + dz * dz
            if (d2 > rSq) continue

            val dist = sqrt(d2)
            // Smooth cubic spherical brush falloff (1.0 at center -> 0.0 at edge)
            val u = (1f - dist / radius).coerceIn(0f, 1f)
            val falloff = u * u * (3f - 2f * u)
            val alpha = (falloff * strength).coerceIn(0f, 1f)
            if (alpha <= 1e-5f) continue

            val curW = getVertexBoneWeight(outIdx, outWgt, i, boneIndex)
            val nextW: Float = when (brush) {
                WeightPaintBrush.DRAW -> {
                    (curW + (targetWeight - curW) * alpha).coerceIn(0f, 1f)
                }
                WeightPaintBrush.SUBTRACT -> {
                    (curW * (1f - alpha)).coerceIn(0f, 1f)
                }
                WeightPaintBrush.BLUR -> {
                    val adj = neighbors?.get(i)
                    if (adj != null && adj.isNotEmpty() && origWeights != null) {
                        var sum = origWeights[i]
                        for (nb in adj) sum += origWeights[nb]
                        val avg = sum / (adj.size + 1).toFloat()
                        (curW + (avg - curW) * alpha).coerceIn(0f, 1f)
                    } else {
                        curW
                    }
                }
                WeightPaintBrush.SMEAR -> {
                    val adj = neighbors?.get(i)
                    if (adj != null && adj.isNotEmpty() && origWeights != null) {
                        var bestUpwindW = origWeights[i]
                        var bestScore = -1e9f
                        for (nb in adj) {
                            val nbx = verts[nb * 3] - vx
                            val nby = verts[nb * 3 + 1] - vy
                            val nbz = verts[nb * 3 + 2] - vz
                            // Sample neighbor behind drag direction so weight drags forward
                            val upwind = -(nbx * normDir.x + nby * normDir.y + nbz * normDir.z)
                            if (upwind > bestScore) {
                                bestScore = upwind
                                bestUpwindW = origWeights[nb]
                            }
                        }
                        (curW + (bestUpwindW - curW) * alpha).coerceIn(0f, 1f)
                    } else {
                        curW
                    }
                }
                WeightPaintBrush.GRADIENT -> {
                    val rel = Vec3(vx - gradStart.x, vy - gradStart.y, vz - gradStart.z)
                    val t = (rel.dot(gradVec) / gradLenSq).coerceIn(0f, 1f)
                    val desired = t * targetWeight
                    (curW + (desired - curW) * alpha).coerceIn(0f, 1f)
                }
            }

            setVertexBoneWeight(outIdx, outWgt, i, boneIndex, nextW, autoNormalize, maxBoneIdx)
            affected++
        }
        return affected
    }

    fun getVertexBoneWeight(jointIndices: IntArray, jointWeights: FloatArray, vertexIdx: Int, boneIndex: Int): Float {
        val base = vertexIdx * 4
        var sum = 0f
        for (k in 0 until 4) {
            if (jointIndices[base + k] == boneIndex) {
                sum += jointWeights[base + k]
            }
        }
        return sum.coerceIn(0f, 1f)
    }

    private fun setVertexBoneWeight(
        jointIndices: IntArray,
        jointWeights: FloatArray,
        vertexIdx: Int,
        targetBoneIndex: Int,
        newWeight: Float,
        autoNormalize: Boolean,
        maxBoneIdx: Int
    ) {
        val base = vertexIdx * 4
        val clamped = newWeight.coerceIn(0f, 1f)
        val others = LinkedHashMap<Int, Float>(4)
        var otherSum = 0f
        for (k in 0 until 4) {
            val b = jointIndices[base + k].coerceIn(0, maxBoneIdx)
            val w = jointWeights[base + k].coerceAtLeast(0f)
            if (b != targetBoneIndex && w > 1e-6f) {
                val merged = (others[b] ?: 0f) + w
                others[b] = merged
                otherSum += w
            }
        }

        if (!autoNormalize) {
            val all = LinkedHashMap<Int, Float>(5)
            all.putAll(others)
            if (clamped > 1e-6f) all[targetBoneIndex] = clamped
            val sorted = all.entries.sortedByDescending { it.value }.take(4)
            for (k in 0 until 4) {
                if (k < sorted.size) {
                    jointIndices[base + k] = sorted[k].key.coerceIn(0, maxBoneIdx)
                    jointWeights[base + k] = sorted[k].value.coerceIn(0f, 1f)
                } else {
                    jointIndices[base + k] = 0
                    jointWeights[base + k] = 0f
                }
            }
            return
        }

        // Strict auto-normalization: keep targetBoneIndex at `clamped` and rescale others to sum == (1 - clamped)
        val remaining = (1f - clamped).coerceIn(0f, 1f)
        val all = LinkedHashMap<Int, Float>(5)
        if (clamped > 1e-6f) {
            all[targetBoneIndex] = clamped
        }
        if (remaining > 1e-6f) {
            if (otherSum > 1e-6f) {
                val scale = remaining / otherSum
                for ((b, w) in others) {
                    all[b] = w * scale
                }
            } else {
                // Fallback to root (0) or fallback neighbor bone so total weight strictly sums to 1.0
                val fallbackBone = if (targetBoneIndex != 0) 0 else min(1, maxBoneIdx)
                all[fallbackBone] = remaining
            }
        }
        writeNormalizedTop4(all, jointIndices, jointWeights, base, maxBoneIdx)
    }

    private fun writeNormalizedTop4(
        weightsByBone: Map<Int, Float>,
        outIdx: IntArray,
        outWgt: FloatArray,
        base: Int,
        maxBoneIdx: Int
    ) {
        val top4 = weightsByBone.entries
            .filter { it.value > 1e-6f && it.key in 0..maxBoneIdx }
            .sortedByDescending { it.value }
            .take(4)
        var sum = 0f
        for (e in top4) sum += e.value
        if (top4.isEmpty() || sum <= 1e-6f) {
            outIdx[base] = 0; outWgt[base] = 1f
            outIdx[base + 1] = 0; outWgt[base + 1] = 0f
            outIdx[base + 2] = 0; outWgt[base + 2] = 0f
            outIdx[base + 3] = 0; outWgt[base + 3] = 0f
            return
        }
        val inv = 1f / sum
        for (k in 0 until 4) {
            if (k < top4.size) {
                outIdx[base + k] = top4[k].key.coerceIn(0, maxBoneIdx)
                outWgt[base + k] = top4[k].value * inv
            } else {
                outIdx[base + k] = 0
                outWgt[base + k] = 0f
            }
        }
    }

    /**
     * Exact 5-stop Weight Heatmap color ramp (matches GLSL `evaluateWeightHeatmap`):
     * - `0.00` = Blue   `(0.0, 0.15, 1.0)`
     * - `0.25` = Cyan   `(0.0, 0.90, 1.0)`
     * - `0.50` = Green  `(0.1, 0.92, 0.25)`
     * - `0.75` = Yellow `(1.0, 0.92, 0.08)`
     * - `1.00` = Red    `(1.0, 0.12, 0.06)`
     */
    fun sampleWeightHeatmapColorRgb(weight: Float): Vec3 {
        val w = weight.coerceIn(0f, 1f)
        val blue = Vec3(0.0f, 0.15f, 1.0f)
        val cyan = Vec3(0.0f, 0.90f, 1.0f)
        val green = Vec3(0.10f, 0.92f, 0.25f)
        val yellow = Vec3(1.0f, 0.92f, 0.08f)
        val red = Vec3(1.0f, 0.12f, 0.06f)
        return when {
            w <= 0.25f -> lerpVec3(blue, cyan, w / 0.25f)
            w <= 0.50f -> lerpVec3(cyan, green, (w - 0.25f) / 0.25f)
            w <= 0.75f -> lerpVec3(green, yellow, (w - 0.50f) / 0.25f)
            else -> lerpVec3(yellow, red, (w - 0.75f) / 0.25f)
        }
    }

    /**
     * Resolves the GPU heatmap bone uniform (`uWeightHeatmapBone`) for a node.
     * Strictly returns `-1` whenever [isExporting] is `true` so MP4/Video/Green-Screen exports
     * NEVER leak weight-paint colors!
     */
    fun resolveHeatmapBoneIndex(
        node: SceneNode,
        selectedBoneId: String?,
        globalWeightPaintEnabled: Boolean,
        isSelectedNode: Boolean,
        isExporting: Boolean
    ): Int {
        if (isExporting) return -1
        val skel = node.skeleton ?: return -1
        if (skel.bones.isEmpty()) return -1
        val enabled = node.weightHeatmapEnabled || (globalWeightPaintEnabled && isSelectedNode)
        if (!enabled) return -1
        val targetId = node.weightHeatmapBoneId ?: selectedBoneId ?: skel.bones.first().id
        val bone = skel.findBone(targetId) ?: skel.bones.first()
        val idx = skel.bones.indexOfFirst { it.id == bone.id }
        return if (idx in 0 until SkeletonData.MAX_BONES) idx else -1
    }

    fun findSymmetricPartnerId(skeleton: SkeletonData, boneId: String): String? {
        val candidates = ArrayList<String>(4)
        when {
            boneId.startsWith("l_") -> candidates.add("r_" + boneId.removePrefix("l_"))
            boneId.startsWith("r_") -> candidates.add("l_" + boneId.removePrefix("r_"))
            boneId.startsWith("L_") -> candidates.add("R_" + boneId.removePrefix("L_"))
            boneId.startsWith("R_") -> candidates.add("L_" + boneId.removePrefix("R_"))
            boneId.endsWith("_l") -> candidates.add(boneId.removeSuffix("_l") + "_r")
            boneId.endsWith("_r") -> candidates.add(boneId.removeSuffix("_r") + "_l")
            boneId.endsWith("_L") -> candidates.add(boneId.removeSuffix("_L") + "_R")
            boneId.endsWith("_R") -> candidates.add(boneId.removeSuffix("_R") + "_L")
            boneId.startsWith("fl_") -> candidates.add("fr_" + boneId.removePrefix("fl_"))
            boneId.startsWith("fr_") -> candidates.add("fl_" + boneId.removePrefix("fr_"))
            boneId.startsWith("bl_") -> candidates.add("br_" + boneId.removePrefix("bl_"))
            boneId.startsWith("br_") -> candidates.add("bl_" + boneId.removePrefix("br_"))
            boneId.contains("Left", ignoreCase = true) -> candidates.add(boneId.replace("Left", "Right", ignoreCase = true))
            boneId.contains("Right", ignoreCase = true) -> candidates.add(boneId.replace("Right", "Left", ignoreCase = true))
        }
        for (c in candidates) {
            skeleton.findBone(c)?.let { return it.id }
        }
        return null
    }

    private fun buildVertexAdjacency(indices: IntArray, vCount: Int): Array<IntArray> {
        val sets = Array(vCount) { LinkedHashSet<Int>(6) }
        val triCount = indices.size / 3
        for (t in 0 until triCount) {
            val i0 = indices[t * 3]
            val i1 = indices[t * 3 + 1]
            val i2 = indices[t * 3 + 2]
            if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
            sets[i0].add(i1); sets[i0].add(i2)
            sets[i1].add(i0); sets[i1].add(i2)
            sets[i2].add(i0); sets[i2].add(i1)
        }
        return Array(vCount) { sets[it].toIntArray() }
    }

    private fun pointToSegmentDistSq(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val lenSq = ab.dot(ab)
        if (lenSq <= 1e-8f) {
            val d = p - a
            return d.dot(d)
        }
        val t = ((p - a).dot(ab) / lenSq).coerceIn(0f, 1f)
        val proj = a + ab * t
        val d = p - proj
        return d.dot(d)
    }

    private fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 {
        val k = t.coerceIn(0f, 1f)
        return Vec3(
            a.x + (b.x - a.x) * k,
            a.y + (b.y - a.y) * k,
            a.z + (b.z - a.z) * k
        )
    }
}
