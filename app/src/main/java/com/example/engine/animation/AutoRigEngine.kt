package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Automated rig health diagnostic produced by [AutoRigEngine.verifyRig].
 */
data class RigVerificationReport(
    val nodeName: String,
    val boneCount: Int,
    val outOfBoundsJointCount: Int,
    val symmetryDeltaMm: Float,
    val groundFootDeltaMm: Float,
    val hasFootBones: Boolean,
    val isClean: Boolean,
    val summary: String
)

/**
 * 6 Adaptive Multi-Species Auto-Rig Skeleton Templates.
 * Every template strictly stays within [SkeletonData.MAX_BONES] (32) for single-pass GPU skinning.
 */
enum class AutoRigTemplate(val label: String) {
    HUMAN("Human"),
    QUADRUPED("Quadruped"),
    BIRD("Bird"),
    SNAKE("Snake"),
    DRAGON("Dragon"),
    OCTOPUS("Octopus");

    companion object {
        fun fromString(raw: String): AutoRigTemplate {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "HUMAN", "HUMANOID", "BIPED", "CHARACTER", "PERSON" -> HUMAN
                "QUADRUPED", "ANIMAL", "DOG", "CAT", "COW", "HORSE", "WOLF", "LION", "TIGER", "ELEPHANT" -> QUADRUPED
                "BIRD", "EAGLE", "CROW", "OWL", "PARROT", "PIGEON", "AVIAN" -> BIRD
                "SNAKE", "SERPENT", "WORM", "EEL", "FISH", "TENTACLE" -> SNAKE
                "DRAGON", "WYVERN", "GRIFFIN", "MONSTER" -> DRAGON
                "OCTOPUS", "SQUID", "KRAKEN", "SPIDER" -> OCTOPUS
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: HUMAN
            }
        }
    }
}

/**
 * Offline Multi-Species Auto-Rigging Engine with Medial-Axis Joint Fitting and
 * C++ NDK Geodesic Voxel Binding (GVB) + 4-Pass Laplacian Weight Smoothing.
 */
object AutoRigEngine {

    private data class JointSpec(
        val id: String,
        val name: String,
        val parentId: String?,
        // Normalized coordinates inside mesh AABB: nx in [-1..1] around center X, ny in [0..1] from minY..maxY, nz in [-1..1] around center Z
        val nx: Float,
        val ny: Float,
        val nz: Float,
        val tailNx: Float,
        val tailNy: Float,
        val tailNz: Float,
        val medialBlend: Float = 0.35f
    )

    /**
     * Fits a species-appropriate skeleton inside [mesh]'s local bounding box and medial core so
     * joints sit naturally inside the body rather than floating outside.
     */
    fun fitSkeletonToMesh(mesh: MeshData, template: AutoRigTemplate): SkeletonData {
        val bounds = mesh.computeLocalBounds()
        val specs = templateSpecs(template)
        val rawHeads = LinkedHashMap<String, Vec3>(specs.size)
        val rawTails = LinkedHashMap<String, Vec3>(specs.size)

        val cx = (bounds.min.x + bounds.max.x) * 0.5f
        val cz = (bounds.min.z + bounds.max.z) * 0.5f
        val halfX = ((bounds.max.x - bounds.min.x) * 0.5f).coerceAtLeast(0.05f)
        val sizeY = (bounds.max.y - bounds.min.y).coerceAtLeast(0.05f)
        val halfZ = ((bounds.max.z - bounds.min.z) * 0.5f).coerceAtLeast(0.05f)

        // Small inward margin so joints remain strictly inside the mesh bounding box
        val padX = (bounds.max.x - bounds.min.x) * 0.03f
        val padY = (bounds.max.y - bounds.min.y) * 0.03f
        val padZ = (bounds.max.z - bounds.min.z) * 0.03f
        val minIn = Vec3(bounds.min.x + padX, bounds.min.y + padY, bounds.min.z + padZ)
        val maxIn = Vec3(bounds.max.x - padX, bounds.max.y - padY, bounds.max.z - padZ)

        fun mapNorm(nx: Float, ny: Float, nz: Float): Vec3 = Vec3(
            (cx + nx * halfX).coerceIn(minIn.x, maxIn.x),
            (bounds.min.y + ny * sizeY).coerceIn(minIn.y, maxIn.y),
            (cz + nz * halfZ).coerceIn(minIn.z, maxIn.z)
        )

        // Snap each joint toward local vertex medial centroid within a small neighborhood slab
        val searchRadius = maxOf(halfX, sizeY * 0.5f, halfZ) * 0.28f
        val searchRadiusSq = searchRadius * searchRadius

        for (spec in specs) {
            val baseHead = mapNorm(spec.nx, spec.ny, spec.nz)
            val baseTail = mapNorm(spec.tailNx, spec.tailNy, spec.tailNz)
            val isLeft = spec.id.startsWith("l_") || spec.id.startsWith("fl_") || spec.id.startsWith("bl_")
            val isRight = spec.id.startsWith("r_") || spec.id.startsWith("fr_") || spec.id.startsWith("br_")
            val sideSign = when {
                isLeft -> -1f
                isRight -> 1f
                else -> 0f
            }
            val isArmBone = spec.id.contains("upper_arm") || spec.id.contains("forearm") || spec.id.contains("hand")
            val isLegBone = spec.id.contains("thigh") || spec.id.contains("shin") || spec.id.contains("foot")

            val snappedHead = if (spec.medialBlend > 0.01f && mesh.vertexCount >= 8) {
                snapTowardMedialCore(
                    mesh = mesh,
                    target = baseHead,
                    radiusSq = searchRadiusSq,
                    blend = spec.medialBlend,
                    minIn = minIn,
                    maxIn = maxIn,
                    centerX = cx,
                    halfX = halfX,
                    sizeY = sizeY,
                    sideSign = sideSign,
                    isArmBone = isArmBone,
                    isLegBone = isLegBone
                )
            } else {
                baseHead
            }
            val snappedTail = if (spec.medialBlend > 0.01f && mesh.vertexCount >= 8) {
                snapTowardMedialCore(
                    mesh = mesh,
                    target = baseTail,
                    radiusSq = searchRadiusSq,
                    blend = spec.medialBlend * 0.85f,
                    minIn = minIn,
                    maxIn = maxIn,
                    centerX = cx,
                    halfX = halfX,
                    sizeY = sizeY,
                    sideSign = sideSign,
                    isArmBone = isArmBone,
                    isLegBone = isLegBone
                )
            } else {
                baseTail
            }
            rawHeads[spec.id] = snappedHead
            rawTails[spec.id] = snappedTail
        }

        // Apply C++17 Auto-Rig Quality Gate:
        // 1. Mesh-Bounds Containment Clamp
        // 2. Left/Right Symmetry Balancer
        // 3. Ground-Foot Contact Alignment
        val activeSpecs = specs.take(SkeletonData.MAX_BONES)
        val bCount = activeSpecs.size
        val jointHeads = FloatArray(bCount * 3)
        val jointTails = FloatArray(bCount * 3)
        val indexById = HashMap<String, Int>(bCount)
        activeSpecs.forEachIndexed { idx, spec ->
            indexById[spec.id] = idx
            val h = rawHeads[spec.id] ?: Vec3.ZERO
            val t = rawTails[spec.id] ?: (h + Vec3(0f, 0.2f, 0f))
            jointHeads[idx * 3] = h.x; jointHeads[idx * 3 + 1] = h.y; jointHeads[idx * 3 + 2] = h.z
            jointTails[idx * 3] = t.x; jointTails[idx * 3 + 1] = t.y; jointTails[idx * 3 + 2] = t.z
        }

        val symPairsList = ArrayList<Int>()
        val footIdxList = ArrayList<Int>()
        activeSpecs.forEachIndexed { idx, spec ->
            val partnerId = symmetricRightPartnerId(spec.id)
            if (partnerId != null) {
                val rIdx = indexById[partnerId]
                if (rIdx != null && rIdx != idx) {
                    symPairsList.add(idx)
                    symPairsList.add(rIdx)
                }
            }
            if (isFootBoneName(spec.id, spec.name)) {
                footIdxList.add(idx)
            }
        }

        val meshBoundsArr = floatArrayOf(
            bounds.min.x, bounds.min.y, bounds.min.z,
            bounds.max.x, bounds.max.y, bounds.max.z
        )
        NativeMathBridge.applyRigQualityGate(
            meshBounds = meshBoundsArr,
            jointHeads = jointHeads,
            jointTails = jointTails,
            symmetryPairs = symPairsList.toIntArray(),
            footIndices = footIdxList.toIntArray()
        )

        activeSpecs.forEachIndexed { idx, spec ->
            rawHeads[spec.id] = Vec3(jointHeads[idx * 3], jointHeads[idx * 3 + 1], jointHeads[idx * 3 + 2])
            rawTails[spec.id] = Vec3(jointTails[idx * 3], jointTails[idx * 3 + 1], jointTails[idx * 3 + 2])
        }

        // Convert world-local joint positions into hierarchical parent-relative localOffsets + tailOffsets
        val bones = activeSpecs.map { spec ->
            val head = rawHeads[spec.id] ?: Vec3.ZERO
            val parentHead = spec.parentId?.let { rawHeads[it] } ?: Vec3.ZERO
            val localOffset = head - parentHead
            val tail = rawTails[spec.id] ?: (head + Vec3(0f, 0.2f, 0f))
            var tailVec = tail - head
            var len = tailVec.length()
            if (!len.isFinite() || len < 0.02f) {
                len = (maxOf(halfX, sizeY * 0.5f, halfZ) * 0.14f).coerceAtLeast(0.05f)
                tailVec = Vec3(0f, len, 0f)
            }
            BoneNode(
                id = spec.id,
                name = spec.name,
                parentId = spec.parentId,
                localOffset = localOffset,
                length = len,
                poseRotation = Vec3.ZERO,
                tailOffset = tailVec
            )
        }
        return SkeletonData(bones = bones)
    }

    /**
     * Audits a rigged node's rest skeleton for mesh-bounds containment, left/right symmetry delta (mm),
     * and ground-foot contact alignment (mm).
     */
    fun verifyRig(node: SceneNode): RigVerificationReport {
        val skel = node.skeleton
        if (skel == null || skel.bones.isEmpty()) {
            return RigVerificationReport(
                nodeName = node.name,
                boneCount = 0,
                outOfBoundsJointCount = 0,
                symmetryDeltaMm = 0f,
                groundFootDeltaMm = 0f,
                hasFootBones = false,
                isClean = false,
                summary = "VERIFY_RIG[${node.name}]: NO_RIG (0 bones attached)"
            )
        }

        val restPose = skel.bones.associate { it.id to Vec3.ZERO }
        val joints = skel.computeWorldJointPositions(restPose)
        val mesh = node.mesh
        val bounds = mesh?.computeLocalBounds()
        val scaleX = abs(node.transform.scale.x).coerceAtLeast(0.01f)
        val scaleY = abs(node.transform.scale.y).coerceAtLeast(0.01f)
        val scaleZ = abs(node.transform.scale.z).coerceAtLeast(0.01f)

        var outOfBounds = 0
        if (bounds != null) {
            val eps = 0.002f
            for (bone in skel.bones) {
                val (head, tail) = joints[bone.id] ?: continue
                val headOut = head.x < bounds.min.x - eps || head.x > bounds.max.x + eps ||
                    head.y < bounds.min.y - eps || head.y > bounds.max.y + eps ||
                    head.z < bounds.min.z - eps || head.z > bounds.max.z + eps
                val tailOut = tail.x < bounds.min.x - eps || tail.x > bounds.max.x + eps ||
                    tail.y < bounds.min.y - eps || tail.y > bounds.max.y + eps ||
                    tail.z < bounds.min.z - eps || tail.z > bounds.max.z + eps
                if (headOut || tailOut) outOfBounds++
            }
        }

        // Left/Right symmetry delta (in mm) around mesh center X
        val cx = if (bounds != null) (bounds.min.x + bounds.max.x) * 0.5f else 0f
        val byId = skel.bones.associateBy { it.id }
        var maxSymDeltaMeters = 0f
        for (bone in skel.bones) {
            val partnerId = symmetricRightPartnerId(bone.id) ?: continue
            val partner = byId[partnerId] ?: continue
            val (lHead, lTail) = joints[bone.id] ?: continue
            val (rHead, rTail) = joints[partner.id] ?: continue

            val dhx = abs(abs(lHead.x - cx) - abs(rHead.x - cx)) * scaleX
            val dhy = abs(lHead.y - rHead.y) * scaleY
            val dhz = abs(lHead.z - rHead.z) * scaleZ
            val dHead = sqrt(dhx * dhx + dhy * dhy + dhz * dhz)

            val dtx = abs(abs(lTail.x - cx) - abs(rTail.x - cx)) * scaleX
            val dty = abs(lTail.y - rTail.y) * scaleY
            val dtz = abs(lTail.z - rTail.z) * scaleZ
            val dTail = sqrt(dtx * dtx + dty * dty + dtz * dtz)

            maxSymDeltaMeters = max(maxSymDeltaMeters, max(dHead, dTail))
        }

        // Ground-foot contact delta (in mm) relative to mesh minY
        val footBones = skel.bones.filter { isFootBoneName(it.id, it.name) }
        var maxFootDeltaMeters = 0f
        if (bounds != null && footBones.isNotEmpty()) {
            for (fb in footBones) {
                val (_, tail) = joints[fb.id] ?: continue
                val dy = abs(tail.y - bounds.min.y) * scaleY
                if (dy > maxFootDeltaMeters) maxFootDeltaMeters = dy
            }
        }

        val symMm = maxSymDeltaMeters * 1000f
        val footMm = maxFootDeltaMeters * 1000f
        val clean = outOfBounds == 0 && symMm <= 5.0f && footMm <= 12.0f
        val status = if (clean) "PASS" else "WARN"
        val summary = String.format(
            Locale.US,
            "VERIFY_RIG[%s]: %s | bones=%d | outOfBounds=%d | symDelta=%.1fmm | footDelta=%.1fmm",
            node.name, status, skel.bones.size, outOfBounds, symMm, footMm
        )
        return RigVerificationReport(
            nodeName = node.name,
            boneCount = skel.bones.size,
            outOfBoundsJointCount = outOfBounds,
            symmetryDeltaMm = symMm,
            groundFootDeltaMm = footMm,
            hasFootBones = footBones.isNotEmpty(),
            isClean = clean,
            summary = summary
        )
    }

    private fun symmetricRightPartnerId(id: String): String? {
        val lower = id.lowercase(Locale.US)
        return when {
            lower.startsWith("l_") -> "r_" + id.substring(2)
            lower.startsWith("fl_") -> "fr_" + id.substring(3)
            lower.startsWith("bl_") -> "br_" + id.substring(3)
            else -> null
        }
    }

    private fun isFootBoneName(id: String, name: String): Boolean {
        val il = id.lowercase(Locale.US)
        val nl = name.lowercase(Locale.US)
        return il.contains("foot") || nl.contains("foot") || il.contains("paw") || nl.contains("paw")
    }

    /**
     * Runs Geodesic Voxel Binding (GVB) + 4-pass Laplacian weight smoothing on [mesh] using [skeleton]'s
     * rest-pose bone segments. Safe to invoke on background coroutine threads (`Dispatchers.Default`).
     */
    fun bindSkinGvb(
        mesh: MeshData,
        skeleton: SkeletonData,
        voxelRes: Int = 48
    ): MeshData {
        if (mesh.vertexCount <= 0 || skeleton.bones.isEmpty()) return mesh
        val bones = skeleton.bones.take(SkeletonData.MAX_BONES)
        val restPoses = bones.associate { it.id to Vec3.ZERO }
        val jointPositions = skeleton.computeWorldJointPositions(restPoses)

        val boneHeads = FloatArray(bones.size * 3)
        val boneTails = FloatArray(bones.size * 3)
        bones.forEachIndexed { idx, bone ->
            val (h, t) = jointPositions[bone.id] ?: (Vec3.ZERO to Vec3(0f, 0.2f, 0f))
            boneHeads[idx * 3] = h.x
            boneHeads[idx * 3 + 1] = h.y
            boneHeads[idx * 3 + 2] = h.z
            boneTails[idx * 3] = t.x
            boneTails[idx * 3 + 1] = t.y
            boneTails[idx * 3 + 2] = t.z
        }

        val (jIdx, jWgt) = NativeMathBridge.computeGeodesicVoxelWeights(
            vertices = mesh.vertices,
            indices = mesh.indices,
            boneHeads = boneHeads,
            boneTails = boneTails,
            voxelRes = voxelRes.coerceIn(16, 64)
        )
        return mesh.copy(
            jointIndices = jIdx,
            jointWeights = jWgt,
            version = System.nanoTime()
        )
    }

    /**
     * One-click Auto-Rig: fits the chosen species skeleton inside [node]'s mesh, binds skin via GVB,
     * and enables volume-preserving Dual Quaternion Skinning (`useDualQuaternionSkinning = true`).
     */
    fun autoRigNode(
        node: SceneNode,
        template: AutoRigTemplate,
        voxelRes: Int = 48
    ): SceneNode {
        val mesh = node.mesh ?: return node
        val skeleton = fitSkeletonToMesh(mesh, template)
        val boundMesh = bindSkinGvb(mesh, skeleton, voxelRes)
        val smoothMesh = ModularAutoRigEngine.smoothMeshWeights(boundMesh, skeleton, smoothPasses = 3)
        return node.copy(
            mesh = smoothMesh,
            skeleton = skeleton,
            useDualQuaternionSkinning = true
        )
    }

    /**
     * Builds a clean, copy-ready Bone Map & AI Animation Prompt snippet for the selected rigged node.
     */
    fun buildBoneMapForAi(node: SceneNode): String {
        val skel = node.skeleton
        if (skel == null || skel.bones.isEmpty()) {
            return "# Node '${node.name}' has no skeleton yet.\n# Run: dpy.auto_rig_mesh(mesh_name='${node.name}', template='HUMAN')"
        }
        val sb = StringBuilder()
        sb.appendLine("# DraftRig 3D Bone Map for '${node.name}' (${skel.bones.size} bones)")
        sb.appendLine("# Copy & paste into your AI assistant to animate exact bones using DraftRig Python (dpy).")
        sb.appendLine("NODE_NAME = '${node.name}'")
        sb.appendLine("BONES:")
        for (bone in skel.bones) {
            val parentLabel = bone.parentId ?: "ROOT"
            sb.appendLine("  - ${bone.name} (id='${bone.id}', parent='$parentLabel')")
        }
        sb.appendLine()
        sb.appendLine("# Example dpy commands:")
        sb.appendLine("import dpy")
        val sampleBone = skel.bones.firstOrNull { it.name.contains("Head", ignoreCase = true) }
            ?: skel.bones.last()
        sb.appendLine("dpy.pose_bone(name='${node.name}', bone='${sampleBone.name}', rx=12.0, ry=18.0, rz=0.0, frame=15)")
        sb.appendLine("dpy.reset_pose(node_name='${node.name}', frame=0)")
        if (skel.bones.any { it.name.contains("Wing", ignoreCase = true) }) {
            sb.appendLine("dpy.animate_wing_flap(node_name='${node.name}', left_prefix='L_Wing', right_prefix='R_Wing', amplitude_deg=35.0, speed=2.0, start_frame=0, end_frame=90)")
        }
        if (skel.bones.count { it.name.startsWith("Spine", ignoreCase = true) || it.name.startsWith("Tail", ignoreCase = true) } >= 3) {
            val prefix = if (skel.bones.count { it.name.startsWith("Tail", ignoreCase = true) } >= 3) "Tail" else "Spine"
            sb.appendLine("dpy.animate_bone_wave(node_name='${node.name}', bone_prefix='$prefix', axis='Y', amplitude_deg=18.0, speed=1.5, phase_lag=0.6, start_frame=0, end_frame=90)")
        }
        if (skel.bones.any { it.name.startsWith("FL_", ignoreCase = true) }) {
            sb.appendLine("dpy.animate_quadruped_walk(node_name='${node.name}', speed=1.0, stride_deg=24.0, body_weight=0.5, start_frame=0, end_frame=90)")
        }
        return sb.toString().trimEnd()
    }

    private fun snapTowardMedialCore(
        mesh: MeshData,
        target: Vec3,
        radiusSq: Float,
        blend: Float,
        minIn: Vec3,
        maxIn: Vec3,
        centerX: Float = 0f,
        halfX: Float = 1f,
        sizeY: Float = 1f,
        sideSign: Float = 0f,
        isArmBone: Boolean = false,
        isLegBone: Boolean = false
    ): Vec3 {
        val verts = mesh.vertices
        val vCount = mesh.vertexCount
        // Subsample stride for ultra-fast fitting even on dense imported meshes
        val stride = (vCount / 1500).coerceAtLeast(1)

        fun accumulate(useTightSlab: Boolean): Vec3? {
            var sumX = 0f; var sumY = 0f; var sumZ = 0f; var wSum = 0f
            val armSlabHalfX = (halfX * 0.24f).coerceAtLeast(0.05f)
            val armSearchHalfY = (sizeY * 0.34f).coerceAtLeast(0.18f)
            val legSlabHalfY = (sizeY * 0.14f).coerceAtLeast(0.06f)
            val minArmOffsetFromCenter = halfX * 0.14f
            var i = 0
            while (i < vCount) {
                val vx = verts[i * 3]
                val vy = verts[i * 3 + 1]
                val vz = verts[i * 3 + 2]
                val lateralDist = (vx - centerX) * sideSign
                if (sideSign != 0f && lateralDist < 0f) {
                    i += stride
                    continue
                }
                if (useTightSlab && isArmBone) {
                    // Tight X-station slab with generous Y search so A-pose/T-pose arms at any angle
                    // pull forearm & hand bones straight into the true arm tube centroid.
                    if (lateralDist < minArmOffsetFromCenter || abs(vx - target.x) > armSlabHalfX || abs(vy - target.y) > armSearchHalfY) {
                        i += stride
                        continue
                    }
                    val dx = vx - target.x
                    val dz = vz - target.z
                    val w = 1f / (sqrt(dx * dx + dz * dz) + 0.04f)
                    sumX += vx * w; sumY += vy * w; sumZ += vz * w; wSum += w
                } else if (useTightSlab && isLegBone) {
                    if (abs(vy - target.y) > legSlabHalfY) {
                        i += stride
                        continue
                    }
                    val dx = vx - target.x
                    val dz = vz - target.z
                    val w = 1f / (sqrt(dx * dx + dz * dz) + 0.04f)
                    sumX += vx * w; sumY += vy * w; sumZ += vz * w; wSum += w
                } else {
                    val dx = vx - target.x
                    val dy = vy - target.y
                    val dz = vz - target.z
                    val d2 = dx * dx + dy * dy + dz * dz
                    if (d2 <= radiusSq && d2.isFinite()) {
                        val w = 1f / (sqrt(d2) + 0.05f)
                        sumX += vx * w; sumY += vy * w; sumZ += vz * w; wSum += w
                    }
                }
                i += stride
            }
            if (wSum <= 1e-5f) return null
            return Vec3(sumX / wSum, sumY / wSum, sumZ / wSum)
        }

        val centroid = (if (isArmBone || isLegBone) accumulate(useTightSlab = true) else null)
            ?: accumulate(useTightSlab = false)
            ?: return target

        val t = blend.coerceIn(0f, 0.78f)
        return Vec3(
            (target.x + (centroid.x - target.x) * t).coerceIn(minIn.x, maxIn.x),
            (target.y + (centroid.y - target.y) * t).coerceIn(minIn.y, maxIn.y),
            (target.z + (centroid.z - target.z) * t).coerceIn(minIn.z, maxIn.z)
        )
    }

    private fun templateSpecs(template: AutoRigTemplate): List<JointSpec> = when (template) {
        AutoRigTemplate.HUMAN -> listOf(
            // 19-bone humanoid template (compatible with UniversalBoneMapper + hand sockets)
            JointSpec("pelvis", "Pelvis", null, 0f, 0.50f, 0f, 0f, 0.58f, 0f, 0.45f),
            JointSpec("spine", "Spine", "pelvis", 0f, 0.58f, 0f, 0f, 0.69f, 0f, 0.45f),
            JointSpec("chest", "Chest", "spine", 0f, 0.69f, 0f, 0f, 0.80f, 0f, 0.40f),
            JointSpec("neck", "Neck", "chest", 0f, 0.80f, 0f, 0f, 0.86f, 0f, 0.35f),
            JointSpec("head", "Head", "neck", 0f, 0.86f, 0f, 0f, 0.96f, 0f, 0.35f),

            JointSpec("l_shoulder", "L_Shoulder", "chest", -0.14f, 0.78f, 0f, -0.30f, 0.77f, 0f, 0.25f),
            JointSpec("l_upper_arm", "L_UpperArm", "l_shoulder", -0.30f, 0.77f, 0f, -0.58f, 0.64f, 0f, 0.68f),
            JointSpec("l_forearm", "L_ForeArm", "l_upper_arm", -0.58f, 0.64f, 0f, -0.82f, 0.54f, 0f, 0.75f),
            JointSpec("l_hand", "LeftHand", "l_forearm", -0.82f, 0.54f, 0f, -0.92f, 0.50f, 0f, 0.78f),

            JointSpec("r_shoulder", "R_Shoulder", "chest", 0.14f, 0.78f, 0f, 0.30f, 0.77f, 0f, 0.25f),
            JointSpec("r_upper_arm", "R_UpperArm", "r_shoulder", 0.30f, 0.77f, 0f, 0.58f, 0.64f, 0f, 0.68f),
            JointSpec("r_forearm", "R_ForeArm", "r_upper_arm", 0.58f, 0.64f, 0f, 0.82f, 0.54f, 0f, 0.75f),
            JointSpec("r_hand", "RightHand", "r_forearm", 0.82f, 0.54f, 0f, 0.92f, 0.50f, 0f, 0.78f),

            JointSpec("l_thigh", "L_Thigh", "pelvis", -0.18f, 0.48f, 0f, -0.20f, 0.27f, 0f, 0.68f),
            JointSpec("l_shin", "L_Shin", "l_thigh", -0.20f, 0.27f, 0f, -0.20f, 0.08f, 0f, 0.72f),
            JointSpec("l_foot", "L_Foot", "l_shin", -0.20f, 0.08f, 0f, -0.20f, 0.03f, 0.18f, 0.68f),

            JointSpec("r_thigh", "R_Thigh", "pelvis", 0.18f, 0.48f, 0f, 0.20f, 0.27f, 0f, 0.68f),
            JointSpec("r_shin", "R_Shin", "r_thigh", 0.20f, 0.27f, 0f, 0.20f, 0.08f, 0f, 0.72f),
            JointSpec("r_foot", "R_Foot", "r_shin", 0.20f, 0.08f, 0f, 0.20f, 0.03f, 0.18f, 0.68f)
        )

        AutoRigTemplate.QUADRUPED -> listOf(
            // 20-bone quadruped template (facing +Z, tail along -Z)
            JointSpec("pelvis", "Pelvis", null, 0f, 0.58f, -0.32f, 0f, 0.60f, -0.05f, 0.35f),
            JointSpec("spine_1", "Spine_1", "pelvis", 0f, 0.60f, -0.05f, 0f, 0.62f, 0.22f, 0.35f),
            JointSpec("spine_2", "Spine_2", "spine_1", 0f, 0.62f, 0.22f, 0f, 0.66f, 0.46f, 0.35f),
            JointSpec("neck", "Neck", "spine_2", 0f, 0.66f, 0.46f, 0f, 0.78f, 0.68f, 0.30f),
            JointSpec("head", "Head", "neck", 0f, 0.78f, 0.68f, 0f, 0.76f, 0.92f, 0.25f),

            JointSpec("tail_1", "Tail_1", "pelvis", 0f, 0.58f, -0.42f, 0f, 0.55f, -0.62f, 0.20f),
            JointSpec("tail_2", "Tail_2", "tail_1", 0f, 0.55f, -0.62f, 0f, 0.50f, -0.80f, 0.20f),
            JointSpec("tail_3", "Tail_3", "tail_2", 0f, 0.50f, -0.80f, 0f, 0.45f, -0.94f, 0.15f),

            JointSpec("fl_upper", "FL_Upper", "spine_2", -0.32f, 0.56f, 0.36f, -0.32f, 0.32f, 0.36f, 0.25f),
            JointSpec("fl_lower", "FL_Lower", "fl_upper", -0.32f, 0.32f, 0.36f, -0.32f, 0.10f, 0.38f, 0.25f),
            JointSpec("fl_foot", "FL_Foot", "fl_lower", -0.32f, 0.10f, 0.38f, -0.32f, 0.03f, 0.48f, 0.15f),

            JointSpec("fr_upper", "FR_Upper", "spine_2", 0.32f, 0.56f, 0.36f, 0.32f, 0.32f, 0.36f, 0.25f),
            JointSpec("fr_lower", "FR_Lower", "fr_upper", 0.32f, 0.32f, 0.36f, 0.32f, 0.10f, 0.38f, 0.25f),
            JointSpec("fr_foot", "FR_Foot", "fr_lower", 0.32f, 0.10f, 0.38f, 0.32f, 0.03f, 0.48f, 0.15f),

            JointSpec("bl_upper", "BL_Upper", "pelvis", -0.32f, 0.54f, -0.34f, -0.32f, 0.30f, -0.36f, 0.25f),
            JointSpec("bl_lower", "BL_Lower", "bl_upper", -0.32f, 0.30f, -0.36f, -0.32f, 0.10f, -0.34f, 0.25f),
            JointSpec("bl_foot", "BL_Foot", "bl_lower", -0.32f, 0.10f, -0.34f, -0.32f, 0.03f, -0.24f, 0.15f),

            JointSpec("br_upper", "BR_Upper", "pelvis", 0.32f, 0.54f, -0.34f, 0.32f, 0.30f, -0.36f, 0.25f),
            JointSpec("br_lower", "BR_Lower", "br_upper", 0.32f, 0.30f, -0.36f, 0.32f, 0.10f, -0.34f, 0.25f),
            JointSpec("br_foot", "BR_Foot", "br_lower", 0.32f, 0.10f, -0.34f, 0.32f, 0.03f, -0.24f, 0.15f)
        )

        AutoRigTemplate.BIRD -> listOf(
            // 16-bone bird template (wide wing span along X, body along Z)
            JointSpec("pelvis", "Pelvis", null, 0f, 0.46f, -0.10f, 0f, 0.56f, 0.12f, 0.35f),
            JointSpec("chest", "Chest", "pelvis", 0f, 0.56f, 0.12f, 0f, 0.66f, 0.34f, 0.35f),
            JointSpec("neck", "Neck", "chest", 0f, 0.66f, 0.34f, 0f, 0.78f, 0.52f, 0.30f),
            JointSpec("head", "Head", "neck", 0f, 0.78f, 0.52f, 0f, 0.80f, 0.84f, 0.25f),

            JointSpec("tail_1", "Tail_1", "pelvis", 0f, 0.44f, -0.24f, 0f, 0.40f, -0.58f, 0.20f),
            JointSpec("tail_2", "Tail_2", "tail_1", 0f, 0.40f, -0.58f, 0f, 0.36f, -0.90f, 0.15f),

            JointSpec("l_wing_inner", "L_Wing_Inner", "chest", -0.14f, 0.60f, 0.16f, -0.44f, 0.62f, 0.10f, 0.20f),
            JointSpec("l_wing_mid", "L_Wing_Mid", "l_wing_inner", -0.44f, 0.62f, 0.10f, -0.74f, 0.64f, 0.02f, 0.20f),
            JointSpec("l_wing_tip", "L_Wing_Tip", "l_wing_mid", -0.74f, 0.64f, 0.02f, -0.96f, 0.62f, -0.06f, 0.15f),

            JointSpec("r_wing_inner", "R_Wing_Inner", "chest", 0.14f, 0.60f, 0.16f, 0.44f, 0.62f, 0.10f, 0.20f),
            JointSpec("r_wing_mid", "R_Wing_Mid", "r_wing_inner", 0.44f, 0.62f, 0.10f, 0.74f, 0.64f, 0.02f, 0.20f),
            JointSpec("r_wing_tip", "R_Wing_Tip", "r_wing_mid", 0.74f, 0.64f, 0.02f, 0.96f, 0.62f, -0.06f, 0.15f),

            JointSpec("l_leg", "L_Leg", "pelvis", -0.14f, 0.40f, -0.04f, -0.14f, 0.12f, -0.04f, 0.20f),
            JointSpec("l_foot", "L_Foot", "l_leg", -0.14f, 0.12f, -0.04f, -0.14f, 0.04f, 0.14f, 0.15f),
            JointSpec("r_leg", "R_Leg", "pelvis", 0.14f, 0.40f, -0.04f, 0.14f, 0.12f, -0.04f, 0.20f),
            JointSpec("r_foot", "R_Foot", "r_leg", 0.14f, 0.12f, -0.04f, 0.14f, 0.04f, 0.14f, 0.15f)
        )

        AutoRigTemplate.SNAKE -> {
            // 11-bone chain: Head + Spine_01..Spine_10 running along Z (+Z head -> -Z tail)
            val list = ArrayList<JointSpec>(11)
            list.add(JointSpec("head", "Head", null, 0f, 0.50f, 0.88f, 0f, 0.50f, 0.72f, 0.35f))
            var prev = "head"
            for (s in 1..10) {
                val id = "spine_%02d".format(s)
                val name = "Spine_%02d".format(s)
                val zStart = 0.72f - (s - 1) * 0.165f
                val zEnd = (zStart - 0.165f).coerceAtLeast(-0.94f)
                list.add(JointSpec(id, name, prev, 0f, 0.48f, zStart, 0f, 0.48f, zEnd, 0.35f))
                prev = id
            }
            list
        }

        AutoRigTemplate.DRAGON -> listOf(
            // 28-bone dragon template: Pelvis, Spine_1..2, Neck_1..2, Head, Tail_1..4, L/R Wing_1..3, 4 Legs (12)
            JointSpec("pelvis", "Pelvis", null, 0f, 0.44f, -0.18f, 0f, 0.48f, 0.02f, 0.35f),
            JointSpec("spine_1", "Spine_1", "pelvis", 0f, 0.48f, 0.02f, 0f, 0.52f, 0.22f, 0.35f),
            JointSpec("spine_2", "Spine_2", "spine_1", 0f, 0.52f, 0.22f, 0f, 0.58f, 0.42f, 0.35f),
            JointSpec("neck_1", "Neck_1", "spine_2", 0f, 0.58f, 0.42f, 0f, 0.72f, 0.58f, 0.30f),
            JointSpec("neck_2", "Neck_2", "neck_1", 0f, 0.72f, 0.58f, 0f, 0.84f, 0.74f, 0.30f),
            JointSpec("head", "Head", "neck_2", 0f, 0.84f, 0.74f, 0f, 0.82f, 0.94f, 0.25f),

            JointSpec("tail_1", "Tail_1", "pelvis", 0f, 0.42f, -0.26f, 0f, 0.38f, -0.44f, 0.20f),
            JointSpec("tail_2", "Tail_2", "tail_1", 0f, 0.38f, -0.44f, 0f, 0.34f, -0.62f, 0.20f),
            JointSpec("tail_3", "Tail_3", "tail_2", 0f, 0.34f, -0.62f, 0f, 0.30f, -0.78f, 0.15f),
            JointSpec("tail_4", "Tail_4", "tail_3", 0f, 0.30f, -0.78f, 0f, 0.28f, -0.94f, 0.15f),

            JointSpec("l_wing_1", "L_Wing_1", "spine_2", -0.14f, 0.58f, 0.30f, -0.44f, 0.72f, 0.20f, 0.20f),
            JointSpec("l_wing_2", "L_Wing_2", "l_wing_1", -0.44f, 0.72f, 0.20f, -0.74f, 0.82f, 0.08f, 0.20f),
            JointSpec("l_wing_3", "L_Wing_3", "l_wing_2", -0.74f, 0.82f, 0.08f, -0.95f, 0.74f, -0.06f, 0.15f),

            JointSpec("r_wing_1", "R_Wing_1", "spine_2", 0.14f, 0.58f, 0.30f, 0.44f, 0.72f, 0.20f, 0.20f),
            JointSpec("r_wing_2", "R_Wing_2", "r_wing_1", 0.44f, 0.72f, 0.20f, 0.74f, 0.82f, 0.08f, 0.20f),
            JointSpec("r_wing_3", "R_Wing_3", "r_wing_2", 0.74f, 0.82f, 0.08f, 0.95f, 0.74f, -0.06f, 0.15f),

            JointSpec("fl_upper", "FL_Upper", "spine_2", -0.24f, 0.44f, 0.32f, -0.26f, 0.24f, 0.32f, 0.20f),
            JointSpec("fl_lower", "FL_Lower", "fl_upper", -0.26f, 0.24f, 0.32f, -0.26f, 0.08f, 0.36f, 0.20f),
            JointSpec("fl_foot", "FL_Foot", "fl_lower", -0.26f, 0.08f, 0.36f, -0.26f, 0.03f, 0.46f, 0.15f),

            JointSpec("fr_upper", "FR_Upper", "spine_2", 0.24f, 0.44f, 0.32f, 0.26f, 0.24f, 0.32f, 0.20f),
            JointSpec("fr_lower", "FR_Lower", "fr_upper", 0.26f, 0.24f, 0.32f, 0.26f, 0.08f, 0.36f, 0.20f),
            JointSpec("fr_foot", "FR_Foot", "fr_lower", 0.26f, 0.08f, 0.36f, 0.26f, 0.03f, 0.46f, 0.15f),

            JointSpec("bl_upper", "BL_Upper", "pelvis", -0.24f, 0.40f, -0.20f, -0.26f, 0.22f, -0.22f, 0.20f),
            JointSpec("bl_lower", "BL_Lower", "bl_upper", -0.26f, 0.22f, -0.22f, -0.26f, 0.08f, -0.18f, 0.20f),
            JointSpec("bl_foot", "BL_Foot", "bl_lower", -0.26f, 0.08f, -0.18f, -0.26f, 0.03f, -0.08f, 0.15f),

            JointSpec("br_upper", "BR_Upper", "pelvis", 0.24f, 0.40f, -0.20f, 0.26f, 0.22f, -0.22f, 0.20f),
            JointSpec("br_lower", "BR_Lower", "br_upper", 0.26f, 0.22f, -0.22f, 0.26f, 0.08f, -0.18f, 0.20f),
            JointSpec("br_foot", "BR_Foot", "br_lower", 0.26f, 0.08f, -0.18f, 0.26f, 0.03f, -0.08f, 0.15f)
        )

        AutoRigTemplate.OCTOPUS -> {
            // 25-bone octopus template: Mantle + 8 radial 3-segment tentacle chains (Arm_1_1..Arm_8_3)
            val list = ArrayList<JointSpec>(25)
            list.add(JointSpec("mantle", "Mantle", null, 0f, 0.55f, 0f, 0f, 0.90f, 0f, 0.40f))
            for (arm in 1..8) {
                val angle = ((arm - 1).toFloat() / 8f) * (2f * PI.toFloat())
                val dx = cos(angle)
                val dz = sin(angle)
                val id1 = "arm_${arm}_1"
                val id2 = "arm_${arm}_2"
                val id3 = "arm_${arm}_3"
                list.add(JointSpec(id1, "Arm_${arm}_1", "mantle", dx * 0.20f, 0.46f, dz * 0.20f, dx * 0.46f, 0.30f, dz * 0.46f, 0.20f))
                list.add(JointSpec(id2, "Arm_${arm}_2", id1, dx * 0.46f, 0.30f, dz * 0.46f, dx * 0.72f, 0.16f, dz * 0.72f, 0.20f))
                list.add(JointSpec(id3, "Arm_${arm}_3", id2, dx * 0.72f, 0.16f, dz * 0.72f, dx * 0.94f, 0.06f, dz * 0.94f, 0.15f))
            }
            list
        }
    }
}
