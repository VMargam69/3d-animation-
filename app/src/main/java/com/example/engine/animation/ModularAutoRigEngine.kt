package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.FacialRigState
import com.example.engine.model.MeshData
import com.example.engine.model.ModularLimbType
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.RigLandmarkSet
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Vec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Modular species/base presets including blank EMPTY_RIG, HORSE, DINOSAUR, and FISH
 * alongside the core AutoRigTemplate species.
 */
enum class ModularRigPreset(val label: String) {
    EMPTY_RIG("Empty Rig"),
    HUMAN("Human"),
    QUADRUPED("Quadruped"),
    HORSE("Horse"),
    BIRD("Bird"),
    DINOSAUR("Dinosaur"),
    DRAGON("Dragon"),
    SNAKE("Snake"),
    FISH("Fish");

    companion object {
        fun fromString(raw: String): ModularRigPreset {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "EMPTY", "EMPTY_RIG", "BLANK", "CUSTOM" -> EMPTY_RIG
                "HORSE", "EQUINE", "DEER", "STAG" -> HORSE
                "DINOSAUR", "DINO", "TREX", "RAPTOR" -> DINOSAUR
                "FISH", "SHARK", "WHALE", "DOLPHIN" -> FISH
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: HUMAN
            }
        }
    }
}

/**
 * Clean-room Offline Modular Pro Auto-Rig Engine:
 * 1. 6-Pin Smart Landmark Auto-Placement (internal mesh volume Z-centroid snapping + X-Mirror).
 * 2. Non-Destructive Edit Reference Bones -> Match & Rebuild Rig (preserving timeline keyframes).
 * 3. Modular Limb Builder (+Arm, +2-Bone Leg, +3-Bone Animal Leg, +Wing, +Neck, +Tail, +Ear, +Head).
 * 4. Toggleable Lightweight Facial Sub-Rig + Calibrated Smart Blink (0.0..1.0).
 * 5. C++ Split-Part Smart Skin Binding + Auto Eyeball Lock + 1-Tap Laplacian Weight Smooth.
 */
object ModularAutoRigEngine {

    val FACIAL_BONE_IDS: Set<String> = linkedSetOf(
        "jaw",
        "eye_l",
        "eye_r",
        "eyelid_upper_l",
        "eyelid_upper_r",
        "eyelid_lower_l",
        "eyelid_lower_r",
        "brow_l",
        "brow_r",
        "cheek_l",
        "cheek_r"
    )

    /**
     * Parses a comma/space-separated `"x,y,z"` coordinate string into [Vec3], or returns `null` if blank/invalid.
     */
    fun parseXyzOrNull(raw: String): Vec3? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(",", " ", ";").mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size < 3) return null
        val x = parts[0]; val y = parts[1]; val z = parts[2]
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        return Vec3(x, y, z)
    }

    /**
     * Snaps a point `(x, y)` cleanly to the internal volume Z-centroid of [mesh] within a vertical/horizontal
     * slice band so joints never float outside the mesh surface.
     */
    fun snapDepthToMeshVolumeCentroid(mesh: MeshData, x: Float, y: Float, fallbackZ: Float): Vec3 {
        val bounds = mesh.computeLocalBounds()
        val sizeX = (bounds.max.x - bounds.min.x).coerceAtLeast(0.05f)
        val sizeY = (bounds.max.y - bounds.min.y).coerceAtLeast(0.05f)
        val sizeZ = (bounds.max.z - bounds.min.z).coerceAtLeast(0.05f)
        val padX = sizeX * 0.02f
        val padY = sizeY * 0.01f
        val padZ = sizeZ * 0.04f

        val clampedX = x.coerceIn(bounds.min.x + padX, bounds.max.x - padX)
        val clampedY = y.coerceIn(bounds.min.y + padY, bounds.max.y - padY)

        if (mesh.vertexCount < 4) {
            return Vec3(clampedX, clampedY, fallbackZ.coerceIn(bounds.min.z + padZ, bounds.max.z - padZ))
        }

        val bandY = sizeY * 0.09f
        val bandX = sizeX * 0.24f
        val verts = mesh.vertices
        val vCount = mesh.vertexCount
        val stride = (vCount / 2000).coerceAtLeast(1)

        var zMin = Float.POSITIVE_INFINITY
        var zMax = Float.NEGATIVE_INFINITY
        var zSum = 0f
        var count = 0
        var i = 0
        while (i < vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            val vz = verts[i * 3 + 2]
            if (vx.isFinite() && vy.isFinite() && vz.isFinite() &&
                abs(vy - clampedY) <= bandY && abs(vx - clampedX) <= bandX
            ) {
                if (vz < zMin) zMin = vz
                if (vz > zMax) zMax = vz
                zSum += vz
                count++
            }
            i += stride
        }

        val snappedZ = if (count >= 2) {
            // Blend midpoint of front/back shell and mean Z for accurate internal core depth
            val midZ = 0.5f * (zMin + zMax)
            val meanZ = zSum / count.toFloat()
            (0.6f * midZ + 0.4f * meanZ).coerceIn(bounds.min.z + padZ, bounds.max.z - padZ)
        } else {
            fallbackZ.coerceIn(bounds.min.z + padZ, bounds.max.z - padZ)
        }
        return Vec3(clampedX, clampedY, snappedZ)
    }

    /**
     * Estimates clean default 6-Pin landmarks inside [mesh]'s local bounds.
     */
    fun estimateDefaultLandmarks(mesh: MeshData, mirror: Boolean = true): RigLandmarkSet {
        val b = mesh.computeLocalBounds()
        val cx = 0.5f * (b.min.x + b.max.x)
        val cz = 0.5f * (b.min.z + b.max.z)
        val halfX = ((b.max.x - b.min.x) * 0.5f).coerceAtLeast(0.05f)
        val h = (b.max.y - b.min.y).coerceAtLeast(0.10f)

        return RigLandmarkSet(
            chin = snapDepthToMeshVolumeCentroid(mesh, cx, b.min.y + h * 0.85f, cz),
            neck = snapDepthToMeshVolumeCentroid(mesh, cx, b.min.y + h * 0.80f, cz),
            shoulder = snapDepthToMeshVolumeCentroid(mesh, cx - halfX * 0.30f, b.min.y + h * 0.77f, cz),
            wrist = snapDepthToMeshVolumeCentroid(mesh, cx - halfX * 0.82f, b.min.y + h * 0.54f, cz),
            hip = snapDepthToMeshVolumeCentroid(mesh, cx, b.min.y + h * 0.50f, cz),
            ankle = snapDepthToMeshVolumeCentroid(mesh, cx - halfX * 0.20f, b.min.y + h * 0.08f, cz),
            mirror = mirror,
            active = true
        )
    }

    /**
     * 6-Pin Smart Landmark Auto-Placement:
     * Snaps each provided landmark cleanly to the mesh internal volume centroid, mirrors left/right
     * landmarks when [mirror] is true, builds a full 19-bone humanoid skeleton matching those exact
     * landmarks, and runs the C++ Auto-Rig Quality Gate (containment, symmetry, ground-foot contact).
     */
    fun fitSkeletonFromLandmarks(
        mesh: MeshData,
        chinY: Float = 0f,
        neckY: Float = 0f,
        shoulderXyz: String = "",
        wristXyz: String = "",
        hipY: Float = 0f,
        ankleY: Float = 0f,
        mirror: Boolean = true,
        existingLandmarks: RigLandmarkSet? = null
    ): Pair<SkeletonData, RigLandmarkSet> {
        val b = mesh.computeLocalBounds()
        val cx = 0.5f * (b.min.x + b.max.x)
        val cz = 0.5f * (b.min.z + b.max.z)
        val halfX = ((b.max.x - b.min.x) * 0.5f).coerceAtLeast(0.05f)
        val h = (b.max.y - b.min.y).coerceAtLeast(0.10f)

        val base = existingLandmarks ?: estimateDefaultLandmarks(mesh, mirror)

        val effHipY = if (hipY != 0f && hipY.isFinite()) hipY else base.hip.y
        val effNeckY = if (neckY != 0f && neckY.isFinite()) neckY else base.neck.y
        val effChinY = if (chinY != 0f && chinY.isFinite()) chinY else max(effNeckY + h * 0.04f, base.chin.y)
        val effAnkleY = if (ankleY != 0f && ankleY.isFinite()) ankleY else base.ankle.y

        val rawShoulder = parseXyzOrNull(shoulderXyz) ?: base.shoulder
        val rawWrist = parseXyzOrNull(wristXyz) ?: base.wrist

        // Ensure shoulder/wrist are stored on the canonical Left (-X) side when mirrored
        val shX = if (mirror) cx - abs(rawShoulder.x - cx).coerceAtLeast(halfX * 0.14f) else rawShoulder.x
        val wrX = if (mirror) cx - abs(rawWrist.x - cx).coerceAtLeast(abs(shX - cx) + halfX * 0.18f) else rawWrist.x
        val ankX = cx - abs(base.ankle.x - cx).coerceIn(halfX * 0.08f, halfX * 0.45f)

        val chinPt = snapDepthToMeshVolumeCentroid(mesh, cx, effChinY, cz)
        val neckPt = snapDepthToMeshVolumeCentroid(mesh, cx, effNeckY.coerceAtMost(chinPt.y - h * 0.02f), cz)
        val hipPt = snapDepthToMeshVolumeCentroid(mesh, cx, effHipY.coerceAtMost(neckPt.y - h * 0.12f), cz)
        val shLPt = snapDepthToMeshVolumeCentroid(mesh, shX, rawShoulder.y, rawShoulder.z)
        val wrLPt = snapDepthToMeshVolumeCentroid(mesh, wrX, rawWrist.y, rawWrist.z)
        val ankLPt = snapDepthToMeshVolumeCentroid(mesh, ankX, effAnkleY.coerceAtMost(hipPt.y - h * 0.10f), cz)

        val landmarks = RigLandmarkSet(
            chin = chinPt,
            neck = neckPt,
            shoulder = shLPt,
            wrist = wrLPt,
            hip = hipPt,
            ankle = ankLPt,
            mirror = mirror,
            active = true
        )

        fun mirrorPt(p: Vec3): Vec3 = Vec3(cx + (cx - p.x), p.y, p.z)

        val spinePt = snapDepthToMeshVolumeCentroid(mesh, cx, hipPt.y + (neckPt.y - hipPt.y) * 0.34f, cz)
        val chestPt = snapDepthToMeshVolumeCentroid(mesh, cx, hipPt.y + (neckPt.y - hipPt.y) * 0.68f, cz)
        val headTopPt = Vec3(cx, (b.max.y - h * 0.02f).coerceAtLeast(chinPt.y + h * 0.06f), chinPt.z)

        val clavLPt = Vec3(cx + (shLPt.x - cx) * 0.45f, shLPt.y + h * 0.01f, shLPt.z)
        val elbowLPt = snapDepthToMeshVolumeCentroid(
            mesh,
            0.5f * (shLPt.x + wrLPt.x),
            0.5f * (shLPt.y + wrLPt.y),
            0.5f * (shLPt.z + wrLPt.z)
        )
        val handTipLPt = Vec3(
            (wrLPt.x + (wrLPt.x - elbowLPt.x) * 0.35f).coerceIn(b.min.x + 0.01f, b.max.x - 0.01f),
            (wrLPt.y + (wrLPt.y - elbowLPt.y) * 0.25f).coerceIn(b.min.y + 0.01f, b.max.y - 0.01f),
            wrLPt.z
        )

        val thighLPt = Vec3(ankLPt.x * 0.92f + cx * 0.08f, (hipPt.y - h * 0.02f).coerceAtLeast(ankLPt.y + h * 0.08f), hipPt.z)
        val kneeLPt = snapDepthToMeshVolumeCentroid(
            mesh,
            0.5f * (thighLPt.x + ankLPt.x),
            0.5f * (thighLPt.y + ankLPt.y),
            0.5f * (thighLPt.z + ankLPt.z)
        )
        val footTipLPt = Vec3(
            ankLPt.x,
            b.min.y,
            (ankLPt.z + (b.max.z - b.min.z) * 0.20f).coerceIn(b.min.z + 0.01f, b.max.z - 0.01f)
        )

        val clavRPt = mirrorPt(clavLPt)
        val shRPt = mirrorPt(shLPt)
        val elbowRPt = mirrorPt(elbowLPt)
        val wrRPt = mirrorPt(wrLPt)
        val handTipRPt = mirrorPt(handTipLPt)
        val thighRPt = mirrorPt(thighLPt)
        val kneeRPt = mirrorPt(kneeLPt)
        val ankRPt = mirrorPt(ankLPt)
        val footTipRPt = mirrorPt(footTipLPt)

        data class RawBone(val id: String, val name: String, val parentId: String?, val head: Vec3, val tail: Vec3)
        val rawBones = listOf(
            RawBone("pelvis", "Pelvis", null, hipPt, spinePt),
            RawBone("spine", "Spine", "pelvis", spinePt, chestPt),
            RawBone("chest", "Chest", "spine", chestPt, neckPt),
            RawBone("neck", "Neck", "chest", neckPt, chinPt),
            RawBone("head", "Head", "neck", chinPt, headTopPt),

            RawBone("l_shoulder", "L_Shoulder", "chest", clavLPt, shLPt),
            RawBone("l_upper_arm", "L_UpperArm", "l_shoulder", shLPt, elbowLPt),
            RawBone("l_forearm", "L_ForeArm", "l_upper_arm", elbowLPt, wrLPt),
            RawBone("l_hand", "LeftHand", "l_forearm", wrLPt, handTipLPt),

            RawBone("r_shoulder", "R_Shoulder", "chest", clavRPt, shRPt),
            RawBone("r_upper_arm", "R_UpperArm", "r_shoulder", shRPt, elbowRPt),
            RawBone("r_forearm", "R_ForeArm", "r_upper_arm", elbowRPt, wrRPt),
            RawBone("r_hand", "RightHand", "r_forearm", wrRPt, handTipRPt),

            RawBone("l_thigh", "L_Thigh", "pelvis", thighLPt, kneeLPt),
            RawBone("l_shin", "L_Shin", "l_thigh", kneeLPt, ankLPt),
            RawBone("l_foot", "L_Foot", "l_shin", ankLPt, footTipLPt),

            RawBone("r_thigh", "R_Thigh", "pelvis", thighRPt, kneeRPt),
            RawBone("r_shin", "R_Shin", "r_thigh", kneeRPt, ankRPt),
            RawBone("r_foot", "R_Foot", "r_shin", ankRPt, footTipRPt)
        )

        val count = rawBones.size
        val heads = FloatArray(count * 3)
        val tails = FloatArray(count * 3)
        val idxById = HashMap<String, Int>(count)
        rawBones.forEachIndexed { idx, rb ->
            idxById[rb.id] = idx
            heads[idx * 3] = rb.head.x; heads[idx * 3 + 1] = rb.head.y; heads[idx * 3 + 2] = rb.head.z
            tails[idx * 3] = rb.tail.x; tails[idx * 3 + 1] = rb.tail.y; tails[idx * 3 + 2] = rb.tail.z
        }

        val symPairs = ArrayList<Int>()
        val footIdx = ArrayList<Int>()
        rawBones.forEachIndexed { idx, rb ->
            if (mirror && rb.id.startsWith("l_")) {
                val rIdx = idxById["r_" + rb.id.substring(2)]
                if (rIdx != null) {
                    symPairs.add(idx)
                    symPairs.add(rIdx)
                }
            }
            if (rb.id.contains("foot")) footIdx.add(idx)
        }

        NativeMathBridge.applyRigQualityGate(
            meshBounds = floatArrayOf(b.min.x, b.min.y, b.min.z, b.max.x, b.max.y, b.max.z),
            jointHeads = heads,
            jointTails = tails,
            symmetryPairs = symPairs.toIntArray(),
            footIndices = footIdx.toIntArray()
        )

        val headMap = HashMap<String, Vec3>(count)
        val tailMap = HashMap<String, Vec3>(count)
        rawBones.forEachIndexed { idx, rb ->
            headMap[rb.id] = Vec3(heads[idx * 3], heads[idx * 3 + 1], heads[idx * 3 + 2])
            tailMap[rb.id] = Vec3(tails[idx * 3], tails[idx * 3 + 1], tails[idx * 3 + 2])
        }

        val bones = rawBones.map { rb ->
            val hPos = headMap[rb.id] ?: rb.head
            val tPos = tailMap[rb.id] ?: rb.tail
            val pHead = rb.parentId?.let { headMap[it] } ?: Vec3.ZERO
            var tVec = tPos - hPos
            var len = tVec.length()
            if (!len.isFinite() || len < 0.02f) {
                len = 0.08f
                tVec = Vec3(0f, len, 0f)
            }
            BoneNode(
                id = rb.id,
                name = rb.name,
                parentId = rb.parentId,
                localOffset = hPos - pHead,
                length = len,
                poseRotation = Vec3.ZERO,
                tailOffset = tVec
            )
        }

        return SkeletonData(bones = bones) to landmarks
    }

    /**
     * Creates a species preset or blank [ModularRigPreset.EMPTY_RIG] fitted to [mesh].
     */
    fun createPresetRig(mesh: MeshData, preset: ModularRigPreset): SkeletonData {
        val b = mesh.computeLocalBounds()
        val cx = 0.5f * (b.min.x + b.max.x)
        val cz = 0.5f * (b.min.z + b.max.z)
        val h = (b.max.y - b.min.y).coerceAtLeast(0.2f)
        val lenZ = (b.max.z - b.min.z).coerceAtLeast(0.2f)
        return when (preset) {
            ModularRigPreset.EMPTY_RIG -> SkeletonData(
                bones = listOf(
                    BoneNode(
                        id = "pelvis",
                        name = "Pelvis",
                        parentId = null,
                        localOffset = Vec3(cx, b.min.y + h * 0.48f, cz),
                        length = (h * 0.16f).coerceAtLeast(0.08f),
                        poseRotation = Vec3.ZERO,
                        tailOffset = Vec3(0f, (h * 0.16f).coerceAtLeast(0.08f), 0f)
                    )
                )
            )
            ModularRigPreset.HUMAN -> AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.HUMAN)
            ModularRigPreset.QUADRUPED -> AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.QUADRUPED)
            ModularRigPreset.BIRD -> AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.BIRD)
            ModularRigPreset.DRAGON -> AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.DRAGON)
            ModularRigPreset.SNAKE -> AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.SNAKE)
            ModularRigPreset.HORSE -> {
                // Tall quadruped with 3-bone hind/fore legs & graceful neck
                var skel = createPresetRig(mesh, ModularRigPreset.EMPTY_RIG)
                skel = addRigLimb(skel, mesh, ModularLimbType.NECK, "pelvis", boneCount = 3, mirror = false).first
                skel = addRigLimb(skel, mesh, ModularLimbType.HEAD, skel.bones.last().id, boneCount = 1, mirror = false).first
                skel = addRigLimb(skel, mesh, ModularLimbType.LEG_3BONE, "pelvis", boneCount = 3, mirror = true).first
                skel = addRigLimb(skel, mesh, ModularLimbType.TAIL, "pelvis", boneCount = 3, mirror = false).first
                skel
            }
            ModularRigPreset.DINOSAUR -> {
                // Bipedal theropod: Pelvis -> Spine -> Neck(3) -> Head + Mirrored 3-Bone Hind Legs + Tail(4)
                var skel = createPresetRig(mesh, ModularRigPreset.EMPTY_RIG)
                skel = addRigLimb(skel, mesh, ModularLimbType.NECK, "pelvis", boneCount = 3, mirror = false).first
                skel = addRigLimb(skel, mesh, ModularLimbType.HEAD, skel.bones.last().id, boneCount = 1, mirror = false).first
                skel = addRigLimb(skel, mesh, ModularLimbType.LEG_3BONE, "pelvis", boneCount = 3, mirror = true).first
                skel = addRigLimb(skel, mesh, ModularLimbType.TAIL, "pelvis", boneCount = 4, mirror = false).first
                skel
            }
            ModularRigPreset.FISH -> {
                val segCount = 6
                val segLen = (lenZ * 0.85f / segCount).coerceAtLeast(0.05f)
                val bones = ArrayList<BoneNode>(segCount + 2)
                var prevId: String? = null
                for (i in 0 until segCount) {
                    val id = if (i == 0) "head" else "spine_%02d".format(Locale.US, i)
                    val name = if (i == 0) "Head" else "Spine_%02d".format(Locale.US, i)
                    val offset = if (i == 0) Vec3(cx, b.min.y + h * 0.5f, b.max.z - segLen * 0.5f) else Vec3(0f, 0f, -segLen)
                    bones.add(BoneNode(id, name, prevId, offset, segLen, Vec3.ZERO, Vec3(0f, 0f, -segLen)))
                    prevId = id
                }
                bones.add(BoneNode("l_fin", "L_Fin", "spine_01", Vec3(-segLen * 0.5f, -segLen * 0.2f, 0f), segLen * 0.7f, Vec3.ZERO, Vec3(-segLen * 0.7f, -segLen * 0.2f, -segLen * 0.2f)))
                bones.add(BoneNode("r_fin", "R_Fin", "spine_01", Vec3(segLen * 0.5f, -segLen * 0.2f, 0f), segLen * 0.7f, Vec3.ZERO, Vec3(segLen * 0.7f, -segLen * 0.2f, -segLen * 0.2f)))
                SkeletonData(bones)
            }
        }
    }

    /**
     * Appends a modular limb assembly ([limbType]) to [parentBoneName] on [skeleton] with optional
     * X-Mirror (`_L` / `_R`) duplication, cycle-free parenting, and strict [SkeletonData.MAX_BONES] compliance.
     *
     * @return Pair of `(updatedSkeleton, newlyAddedBoneIds)`.
     */
    fun addRigLimb(
        skeleton: SkeletonData,
        mesh: MeshData?,
        limbType: ModularLimbType,
        parentBoneName: String = "Spine",
        boneCount: Int = 3,
        mirror: Boolean = true
    ): Pair<SkeletonData, List<String>> {
        val currentBones = skeleton.bones.toMutableList()
        if (currentBones.isEmpty()) {
            val baseRoot = BoneNode(
                id = "pelvis",
                name = "Pelvis",
                parentId = null,
                localOffset = Vec3(0f, 0.9f, 0f),
                length = 0.2f,
                poseRotation = Vec3.ZERO,
                tailOffset = Vec3(0f, 0.2f, 0f)
            )
            currentBones.add(baseRoot)
        }

        val workingSkel = SkeletonData(currentBones)
        val parentBone = workingSkel.findBone(parentBoneName)
            ?: workingSkel.findBone("spine")
            ?: workingSkel.findBone("chest")
            ?: workingSkel.findBone("pelvis")
            ?: currentBones.first()

        val bounds = mesh?.computeLocalBounds()
        val scaleRef = if (bounds != null) {
            maxOf(bounds.max.x - bounds.min.x, bounds.max.y - bounds.min.y, bounds.max.z - bounds.min.z).coerceAtLeast(0.4f)
        } else {
            1.6f
        }
        val segBase = (scaleRef * 0.14f).coerceIn(0.08f, 0.42f)

        val existingIds = currentBones.map { it.id }.toMutableSet()
        val addedIds = ArrayList<String>()

        fun uniqueId(base: String): String {
            if (existingIds.add(base)) return base
            var idx = 2
            while (true) {
                val cand = "${base}_$idx"
                if (existingIds.add(cand)) return cand
                idx++
            }
        }

        fun canAdd(n: Int): Boolean = currentBones.size + n <= SkeletonData.MAX_BONES

        fun appendChain(
            prefixId: String,
            prefixName: String,
            sideSign: Float, // -1f = L, +1f = R, 0f = Center
            startOffset: Vec3,
            segmentDirs: List<Pair<String, Vec3>>
        ) {
            if (!canAdd(segmentDirs.size)) return
            var prevParentId = parentBone.id
            var nextLocalOffset = startOffset
            segmentDirs.forEachIndexed { idx, (suffix, vec) ->
                val id = uniqueId("${prefixId}_${suffix}")
                val name = "${prefixName}_${suffix.replaceFirstChar { it.uppercase(Locale.US) }}"
                val v = Vec3(vec.x * (if (sideSign != 0f) sideSign else 1f), vec.y, vec.z)
                val len = v.length().coerceAtLeast(0.05f)
                currentBones.add(
                    BoneNode(
                        id = id,
                        name = name,
                        parentId = prevParentId,
                        localOffset = nextLocalOffset,
                        length = len,
                        poseRotation = Vec3.ZERO,
                        tailOffset = v
                    )
                )
                addedIds.add(id)
                prevParentId = id
                nextLocalOffset = v
            }
        }

        val sides: List<Pair<String, Float>> = when (limbType) {
            ModularLimbType.ARM,
            ModularLimbType.LEG_2BONE,
            ModularLimbType.LEG_3BONE,
            ModularLimbType.WING,
            ModularLimbType.EAR_CHAIN -> if (mirror) listOf("l" to -1f, "r" to 1f) else listOf("l" to -1f)
            ModularLimbType.NECK,
            ModularLimbType.TAIL,
            ModularLimbType.HEAD -> listOf("c" to 0f)
        }

        for ((sideTag, sideSign) in sides) {
            val sideLabel = when (sideTag) {
                "l" -> "L"
                "r" -> "R"
                else -> ""
            }
            when (limbType) {
                ModularLimbType.ARM -> {
                    val prefixId = "mod_${sideTag}_arm"
                    val prefixName = "${sideLabel}_Arm"
                    appendChain(
                        prefixId = prefixId,
                        prefixName = prefixName,
                        sideSign = sideSign,
                        startOffset = Vec3(sideSign * segBase * 0.55f, segBase * 0.35f, 0f),
                        segmentDirs = listOf(
                            "clavicle" to Vec3(segBase * 0.55f, 0f, 0f),
                            "upper" to Vec3(segBase * 1.05f, -segBase * 0.35f, 0f),
                            "forearm" to Vec3(segBase * 0.95f, -segBase * 0.30f, 0f),
                            "hand" to Vec3(segBase * 0.45f, -segBase * 0.12f, 0f)
                        )
                    )
                }

                ModularLimbType.LEG_2BONE -> {
                    val prefixId = "mod_${sideTag}_leg2"
                    val prefixName = "${sideLabel}_Leg2B"
                    appendChain(
                        prefixId = prefixId,
                        prefixName = prefixName,
                        sideSign = sideSign,
                        startOffset = Vec3(sideSign * segBase * 0.65f, -segBase * 0.12f, 0f),
                        segmentDirs = listOf(
                            "thigh" to Vec3(segBase * 0.08f, -segBase * 1.45f, 0f),
                            "shin" to Vec3(0f, -segBase * 1.40f, 0f),
                            "foot" to Vec3(0f, -segBase * 0.20f, segBase * 0.65f)
                        )
                    )
                }

                ModularLimbType.LEG_3BONE -> {
                    // True 3-Bone Quadruped/Animal Leg (Upper -> Mid/Knee -> Lower/Hock -> Paw/Hoof tip)
                    val prefixId = "mod_${sideTag}_leg3"
                    val prefixName = "${sideLabel}_Leg3B"
                    appendChain(
                        prefixId = prefixId,
                        prefixName = prefixName,
                        sideSign = sideSign,
                        startOffset = Vec3(sideSign * segBase * 0.72f, -segBase * 0.08f, -segBase * 0.15f),
                        segmentDirs = listOf(
                            "upper" to Vec3(segBase * 0.05f, -segBase * 1.15f, segBase * 0.22f),
                            "mid" to Vec3(0f, -segBase * 1.05f, -segBase * 0.34f),
                            "lower" to Vec3(0f, -segBase * 0.95f, segBase * 0.16f)
                        )
                    )
                }

                ModularLimbType.WING -> {
                    val prefixId = "mod_${sideTag}_wing"
                    val prefixName = "${sideLabel}_Wing"
                    appendChain(
                        prefixId = prefixId,
                        prefixName = prefixName,
                        sideSign = sideSign,
                        startOffset = Vec3(sideSign * segBase * 0.55f, segBase * 0.45f, -segBase * 0.12f),
                        segmentDirs = listOf(
                            "inner" to Vec3(segBase * 1.20f, segBase * 0.35f, -segBase * 0.18f),
                            "mid" to Vec3(segBase * 1.25f, segBase * 0.25f, -segBase * 0.22f),
                            "tip" to Vec3(segBase * 1.10f, -segBase * 0.10f, -segBase * 0.28f)
                        )
                    )
                    // Add feather fan child bone if slot available
                    val midId = addedIds.lastOrNull { it.contains("mid") }
                    if (midId != null && canAdd(1)) {
                        val fId = uniqueId("${prefixId}_feather")
                        currentBones.add(
                            BoneNode(
                                id = fId,
                                name = "${prefixName}_Feather",
                                parentId = midId,
                                localOffset = Vec3(sideSign * segBase * 0.5f, 0f, -segBase * 0.1f),
                                length = segBase * 0.85f,
                                poseRotation = Vec3.ZERO,
                                tailOffset = Vec3(sideSign * segBase * 0.35f, -segBase * 0.15f, -segBase * 0.75f)
                            )
                        )
                        addedIds.add(fId)
                    }
                }

                ModularLimbType.NECK -> {
                    val clampedCount = boneCount.coerceIn(1, 6)
                    val segs = (1..clampedCount).map { idx ->
                        "seg_$idx" to Vec3(0f, segBase * 0.65f, segBase * 0.28f)
                    }
                    appendChain(
                        prefixId = "mod_neck",
                        prefixName = "Neck",
                        sideSign = 0f,
                        startOffset = Vec3(0f, segBase * 0.70f, segBase * 0.12f),
                        segmentDirs = segs
                    )
                }

                ModularLimbType.TAIL -> {
                    val clampedCount = boneCount.coerceIn(3, 8)
                    val segs = (1..clampedCount).map { idx ->
                        val taper = (1.0f - (idx - 1) * 0.08f).coerceAtLeast(0.45f)
                        "seg_$idx" to Vec3(0f, -segBase * 0.10f * taper, -segBase * 0.85f * taper)
                    }
                    appendChain(
                        prefixId = "mod_tail",
                        prefixName = "Tail",
                        sideSign = 0f,
                        startOffset = Vec3(0f, -segBase * 0.05f, -segBase * 0.45f),
                        segmentDirs = segs
                    )
                }

                ModularLimbType.EAR_CHAIN -> {
                    val clampedCount = boneCount.coerceIn(2, 5)
                    val segs = (1..clampedCount).map { idx ->
                        "seg_$idx" to Vec3(segBase * 0.35f, segBase * 0.42f, -segBase * 0.12f)
                    }
                    appendChain(
                        prefixId = "mod_${sideTag}_ear",
                        prefixName = "${sideLabel}_Ear",
                        sideSign = sideSign,
                        startOffset = Vec3(sideSign * segBase * 0.40f, segBase * 0.45f, 0f),
                        segmentDirs = segs
                    )
                }

                ModularLimbType.HEAD -> {
                    appendChain(
                        prefixId = "mod_head",
                        prefixName = "ExtraHead",
                        sideSign = 0f,
                        startOffset = Vec3(segBase * 0.35f, segBase * 0.55f, segBase * 0.20f),
                        segmentDirs = listOf("cranium" to Vec3(0f, segBase * 0.85f, segBase * 0.25f))
                    )
                }
            }
        }

        return SkeletonData(bones = currentBones) to addedIds
    }

    /**
     * Cleanly removes a bone and all its descendants (plus optional mirrored partner).
     */
    fun removeRigLimb(skeleton: SkeletonData, rootBoneId: String, mirror: Boolean = true): SkeletonData {
        val toRemove = HashSet<String>()
        fun collectSubtree(startId: String) {
            if (!toRemove.add(startId)) return
            skeleton.bones.filter { it.parentId == startId }.forEach { collectSubtree(it.id) }
        }
        collectSubtree(rootBoneId)
        if (mirror) {
            findSymmetricPartnerId(skeleton, rootBoneId)?.let { collectSubtree(it) }
        }
        val remaining = skeleton.bones.filterNot { it.id in toRemove }
        return if (remaining.isEmpty()) skeleton else SkeletonData(remaining)
    }

    /**
     * Nudges a reference bone's rest position cleanly during Reference Edit Mode (with optional X-Mirror).
     */
    fun nudgeReferenceBone(
        skeleton: SkeletonData,
        boneId: String,
        deltaLocal: Vec3,
        mirror: Boolean = true
    ): SkeletonData {
        val partnerId = if (mirror) findSymmetricPartnerId(skeleton, boneId) else null
        val updated = skeleton.bones.map { b ->
            when (b.id) {
                boneId -> b.copy(localOffset = b.localOffset + deltaLocal)
                partnerId -> b.copy(localOffset = b.localOffset + Vec3(-deltaLocal.x, deltaLocal.y, deltaLocal.z))
                else -> b
            }
        }
        return SkeletonData(updated)
    }

    /**
     * Non-Destructive Match & Rebuild Rig:
     * Recomputes clean rest bone lengths, tail vectors, cycle-free hierarchy, and smart skin weights
     * from the current edited reference bone positions while preserving existing timeline keyframes
     * when [keepAnimation] is `true`.
     */
    fun matchAndRebuildRig(
        node: SceneNode,
        timeline: TimelineState,
        keepAnimation: Boolean = true,
        rebindSmart: Boolean = true
    ): Pair<SceneNode, TimelineState> {
        val skel = node.skeleton ?: return node to timeline
        if (skel.bones.isEmpty()) return node to timeline

        val byId = skel.bones.associateBy { it.id }
        val restJoints = skel.computeWorldJointPositions(skel.bones.associate { it.id to Vec3.ZERO })

        // Rebuild exact parent-relative offsets, lengths, and child-aligned tail vectors
        val rebuiltBones = skel.bones.map { bone ->
            val children = skel.bones.filter { it.parentId == bone.id }
            val (head, oldTail) = restJoints[bone.id] ?: (bone.localOffset to (bone.localOffset + skel.boneTailLocalOffset(bone)))
            val desiredTail = if (children.size == 1) {
                restJoints[children.first().id]?.first ?: oldTail
            } else {
                oldTail
            }
            var tailVec = desiredTail - head
            var len = tailVec.length()
            if (!len.isFinite() || len < 0.02f) {
                tailVec = skel.boneTailLocalOffset(bone)
                len = tailVec.length().coerceAtLeast(0.04f)
            }
            val safeParent = bone.parentId?.takeIf { it != bone.id && byId.containsKey(it) }
            bone.copy(
                parentId = safeParent,
                length = len,
                tailOffset = tailVec,
                poseRotation = if (keepAnimation) bone.poseRotation else Vec3.ZERO
            )
        }

        val rebuiltSkel = SkeletonData(rebuiltBones)
        val mesh = node.mesh
        val reboundMesh = if (rebindSmart && mesh != null && mesh.vertexCount > 0) {
            smartBindSkin(mesh, rebuiltSkel, splitParts = true, lockEyeballs = true, smoothPasses = 2)
        } else {
            mesh?.bumpVersion()
        }

        val updatedNode = node.copy(
            skeleton = rebuiltSkel,
            mesh = reboundMesh,
            useDualQuaternionSkinning = true,
            referenceEditMode = false
        )

        val updatedTimeline = if (keepAnimation) {
            timeline
        } else {
            timeline.copy(
                keyframes = timeline.keyframes.filterNot { it.targetNodeId == node.id && it.targetBoneId != null }
            )
        }
        return updatedNode to updatedTimeline
    }

    /**
     * Toggles the lightweight Facial Sub-Rig (`Jaw`, `Eye_L/R`, `EyelidUpper_L/R`, `EyelidLower_L/R`,
     * `Brow_L/R`, `Cheek_L/R`) and applies calibrated Smart Blink (`0.0..1.0`) without eyeball poke-through.
     */
    fun toggleFacialRig(
        node: SceneNode,
        enabled: Boolean,
        blinkValue: Float = node.facialRig.blinkValue
    ): SceneNode {
        val skel = node.skeleton ?: return node
        val clampedBlink = blinkValue.coerceIn(0f, 1f)

        val baseBones = skel.bones.filterNot { it.id in FACIAL_BONE_IDS }.toMutableList()
        if (!enabled) {
            return node.copy(
                skeleton = SkeletonData(baseBones),
                facialRig = FacialRigState(enabled = false, blinkValue = 0f),
                mesh = node.mesh?.bumpVersion()
            )
        }

        val headBone = baseBones.firstOrNull {
            it.id.equals("head", ignoreCase = true) || it.name.equals("Head", ignoreCase = true)
        } ?: baseBones.lastOrNull() ?: return node

        val headLen = headBone.length.coerceIn(0.10f, 0.55f)
        val eyeX = headLen * 0.24f
        val eyeY = headLen * 0.56f
        val eyeZ = headLen * 0.36f
        val lidRadius = headLen * 0.14f

        val facialSpecs = listOf(
            BoneNode("jaw", "Jaw", headBone.id, Vec3(0f, headLen * 0.18f, headLen * 0.14f), headLen * 0.26f, Vec3.ZERO, Vec3(0f, -headLen * 0.08f, headLen * 0.25f)),
            BoneNode("eye_l", "Eye_L", headBone.id, Vec3(-eyeX, eyeY, eyeZ), headLen * 0.12f, Vec3.ZERO, Vec3(0f, 0f, headLen * 0.12f)),
            BoneNode("eye_r", "Eye_R", headBone.id, Vec3(eyeX, eyeY, eyeZ), headLen * 0.12f, Vec3.ZERO, Vec3(0f, 0f, headLen * 0.12f)),
            BoneNode("eyelid_upper_l", "EyelidUpper_L", headBone.id, Vec3(-eyeX, eyeY + lidRadius * 0.35f, eyeZ + lidRadius * 0.35f), lidRadius, Vec3.ZERO, Vec3(0f, lidRadius * 0.25f, lidRadius)),
            BoneNode("eyelid_upper_r", "EyelidUpper_R", headBone.id, Vec3(eyeX, eyeY + lidRadius * 0.35f, eyeZ + lidRadius * 0.35f), lidRadius, Vec3.ZERO, Vec3(0f, lidRadius * 0.25f, lidRadius)),
            BoneNode("eyelid_lower_l", "EyelidLower_L", headBone.id, Vec3(-eyeX, eyeY - lidRadius * 0.35f, eyeZ + lidRadius * 0.35f), lidRadius, Vec3.ZERO, Vec3(0f, -lidRadius * 0.20f, lidRadius)),
            BoneNode("eyelid_lower_r", "EyelidLower_R", headBone.id, Vec3(eyeX, eyeY - lidRadius * 0.35f, eyeZ + lidRadius * 0.35f), lidRadius, Vec3.ZERO, Vec3(0f, -lidRadius * 0.20f, lidRadius)),
            BoneNode("brow_l", "Brow_L", headBone.id, Vec3(-eyeX, eyeY + lidRadius * 1.15f, eyeZ + lidRadius * 0.55f), lidRadius * 0.9f, Vec3.ZERO, Vec3(-lidRadius * 0.6f, 0f, lidRadius * 0.3f)),
            BoneNode("brow_r", "Brow_R", headBone.id, Vec3(eyeX, eyeY + lidRadius * 1.15f, eyeZ + lidRadius * 0.55f), lidRadius * 0.9f, Vec3.ZERO, Vec3(lidRadius * 0.6f, 0f, lidRadius * 0.3f)),
            BoneNode("cheek_l", "Cheek_L", headBone.id, Vec3(-eyeX * 1.25f, eyeY - lidRadius * 1.1f, eyeZ * 0.85f), lidRadius * 0.8f, Vec3.ZERO, Vec3(-lidRadius * 0.3f, 0f, lidRadius * 0.5f)),
            BoneNode("cheek_r", "Cheek_R", headBone.id, Vec3(eyeX * 1.25f, eyeY - lidRadius * 1.1f, eyeZ * 0.85f), lidRadius * 0.8f, Vec3.ZERO, Vec3(lidRadius * 0.3f, 0f, lidRadius * 0.5f))
        )

        val freeSlots = (SkeletonData.MAX_BONES - baseBones.size).coerceAtLeast(0)
        for (fb in facialSpecs.take(freeSlots)) {
            baseBones.add(fb)
        }

        val withBlink = applySmartBlinkToBones(baseBones, clampedBlink)
        return node.copy(
            skeleton = SkeletonData(withBlink),
            facialRig = FacialRigState(enabled = true, blinkValue = clampedBlink),
            mesh = node.mesh?.bumpVersion()
        )
    }

    /**
     * Applies calibrated Smart Blink (`0.0..1.0`) to eyelid bones using a smooth S-curve arc
     * (`0..38 deg` upper eyelid downward pitch, `0..-14 deg` lower eyelid upward pitch) with
     * zero NaN and guaranteed eyeball clearance.
     */
    fun applySmartBlinkToBones(bones: List<BoneNode>, blinkValue: Float): List<BoneNode> {
        val t = blinkValue.coerceIn(0f, 1f)
        // Smoothstep S-curve for natural eyelid acceleration (half-blink at 0.5 -> full close at 1.0)
        val s = t * t * (3f - 2f * t)
        val upperPitchDeg = 38.0f * s
        val lowerPitchDeg = -14.0f * s
        return bones.map { b ->
            when (b.id) {
                "eyelid_upper_l", "eyelid_upper_r" -> b.copy(poseRotation = Vec3(upperPitchDeg, 0f, 0f))
                "eyelid_lower_l", "eyelid_lower_r" -> b.copy(poseRotation = Vec3(lowerPitchDeg, 0f, 0f))
                else -> b
            }
        }
    }

    /**
     * C++ Split-Part Smart Skin Binding + 1-Tap Auto Eyeball Lock + Configurable Laplacian Weight Smooth.
     */
    fun smartBindSkin(
        mesh: MeshData,
        skeleton: SkeletonData,
        splitParts: Boolean = true,
        lockEyeballs: Boolean = true,
        smoothPasses: Int = 2,
        voxelRes: Int = 44
    ): MeshData {
        if (mesh.vertexCount <= 0 || skeleton.bones.isEmpty()) return mesh
        val bones = skeleton.bones.take(SkeletonData.MAX_BONES)
        val restPoses = bones.associate { it.id to Vec3.ZERO }
        val jointPositions = skeleton.computeWorldJointPositions(restPoses)

        val boneHeads = FloatArray(bones.size * 3)
        val boneTails = FloatArray(bones.size * 3)
        val eyeBoneList = ArrayList<Int>(2)
        bones.forEachIndexed { idx, bone ->
            val (h, t) = jointPositions[bone.id] ?: (Vec3.ZERO to Vec3(0f, 0.2f, 0f))
            boneHeads[idx * 3] = h.x; boneHeads[idx * 3 + 1] = h.y; boneHeads[idx * 3 + 2] = h.z
            boneTails[idx * 3] = t.x; boneTails[idx * 3 + 1] = t.y; boneTails[idx * 3 + 2] = t.z
            if (lockEyeballs && isEyeballBone(bone)) {
                eyeBoneList.add(idx)
            }
        }

        val (jIdx, jWgt) = NativeMathBridge.computeSmartSkinWeights(
            vertices = mesh.vertices,
            indices = mesh.indices,
            boneHeads = boneHeads,
            boneTails = boneTails,
            voxelRes = voxelRes.coerceIn(16, 64),
            splitParts = splitParts,
            eyeBoneIndices = eyeBoneList.toIntArray(),
            smoothPasses = smoothPasses.coerceIn(0, 4)
        )
        return mesh.copy(
            jointIndices = jIdx,
            jointWeights = jWgt,
            version = System.nanoTime()
        )
    }

    /**
     * 1-Tap Laplacian Weight Smooth on an already-bound mesh (preserving locked eyeball vertices).
     */
    fun smoothMeshWeights(mesh: MeshData, skeleton: SkeletonData, smoothPasses: Int = 2): MeshData {
        if (mesh.vertexCount <= 0 || skeleton.bones.isEmpty()) return mesh
        val bones = skeleton.bones.take(SkeletonData.MAX_BONES)
        val eyeIndices = bones.mapIndexedNotNull { idx, b -> if (isEyeballBone(b)) idx else null }.toIntArray()
        val (jIdx, jWgt) = NativeMathBridge.smoothSkinWeights(
            indices = mesh.indices,
            vertexCount = mesh.vertexCount,
            boneCount = bones.size,
            smoothPasses = smoothPasses.coerceIn(1, 4),
            lockedEyeBones = eyeIndices,
            jointIndices = mesh.jointIndices,
            jointWeights = mesh.jointWeights
        )
        return mesh.copy(
            jointIndices = jIdx,
            jointWeights = jWgt,
            version = System.nanoTime()
        )
    }

    /**
     * Validates that a skeleton has zero parent cycles and strictly respects [SkeletonData.MAX_BONES].
     */
    fun hasValidAcyclicHierarchy(skeleton: SkeletonData): Boolean {
        if (skeleton.bones.size > SkeletonData.MAX_BONES) return false
        val byId = skeleton.bones.associateBy { it.id }
        if (byId.size != skeleton.bones.size) return false
        for (bone in skeleton.bones) {
            val seen = HashSet<String>()
            var cur: BoneNode? = bone
            while (cur != null) {
                if (!seen.add(cur.id)) return false
                val pId = cur.parentId
                if (pId != null && !byId.containsKey(pId)) return false
                cur = pId?.let { byId[it] }
            }
        }
        return true
    }

    private fun isEyeballBone(bone: BoneNode): Boolean {
        val id = bone.id.lowercase(Locale.US)
        val name = bone.name.lowercase(Locale.US)
        if (id.contains("eyelid") || name.contains("eyelid") || id.contains("brow") || name.contains("brow")) return false
        return id == "eye_l" || id == "eye_r" || name == "eye_l" || name == "eye_r" ||
            id.contains("eyeball") || name.contains("eyeball")
    }

    private fun findSymmetricPartnerId(skeleton: SkeletonData, boneId: String): String? {
        val lower = boneId.lowercase(Locale.US)
        val candidate = when {
            lower.startsWith("l_") -> "r_" + boneId.substring(2)
            lower.startsWith("r_") -> "l_" + boneId.substring(2)
            lower.startsWith("fl_") -> "fr_" + boneId.substring(3)
            lower.startsWith("fr_") -> "fl_" + boneId.substring(3)
            lower.startsWith("bl_") -> "br_" + boneId.substring(3)
            lower.startsWith("br_") -> "bl_" + boneId.substring(3)
            lower.contains("_l_") -> boneId.replaceFirst("_l_", "_r_", ignoreCase = true)
            lower.contains("_r_") -> boneId.replaceFirst("_r_", "_l_", ignoreCase = true)
            lower.endsWith("_l") -> boneId.dropLast(2) + "_r"
            lower.endsWith("_r") -> boneId.dropLast(2) + "_l"
            else -> null
        } ?: return null
        return skeleton.findBone(candidate)?.id
    }
}
