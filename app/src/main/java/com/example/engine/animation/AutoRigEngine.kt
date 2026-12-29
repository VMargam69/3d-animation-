package com.example.engine.animation

import com.example.engine.model.Aabb3D
import com.example.engine.model.BoneNode
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NodeType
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

    internal data class DetectedHumanoidLandmarks(
        val pelvisY: Float,
        val spineY: Float,
        val chestY: Float,
        val shoulderY: Float,
        val neckY: Float,
        val headTopY: Float,
        val torsoHalfX: Float,
        val shoulderHalfX: Float,
        val elbowX: Float,
        val elbowY: Float,
        val wristX: Float,
        val wristY: Float,
        val handTipX: Float,
        val handTipY: Float,
        val legX: Float,
        val kneeY: Float,
        val ankleY: Float,
        val detected: Boolean
    )

    internal fun detectHumanoidLandmarks(mesh: MeshData, bounds: Aabb3D): DetectedHumanoidLandmarks {
        val cx = (bounds.min.x + bounds.max.x) * 0.5f
        val minY = bounds.min.y
        val maxY = bounds.max.y
        val halfX = ((bounds.max.x - bounds.min.x) * 0.5f).coerceAtLeast(0.05f)
        val sizeY = (maxY - minY).coerceAtLeast(0.05f)

        val fallback = DetectedHumanoidLandmarks(
            pelvisY = minY + 0.50f * sizeY,
            spineY = minY + 0.58f * sizeY,
            chestY = minY + 0.69f * sizeY,
            shoulderY = minY + 0.77f * sizeY,
            neckY = minY + 0.80f * sizeY,
            headTopY = minY + 0.96f * sizeY,
            torsoHalfX = 0.22f * halfX,
            shoulderHalfX = 0.30f * halfX,
            elbowX = 0.58f * halfX,
            elbowY = minY + 0.64f * sizeY,
            wristX = 0.82f * halfX,
            wristY = minY + 0.54f * sizeY,
            handTipX = 0.92f * halfX,
            handTipY = minY + 0.50f * sizeY,
            legX = 0.20f * halfX,
            kneeY = minY + 0.27f * sizeY,
            ankleY = minY + 0.08f * sizeY,
            detected = false
        )

        val vCount = mesh.vertexCount
        if (vCount < 24 || sizeY < 0.2f || halfX < 0.08f) return fallback

        val binCount = 48
        val minXBin = FloatArray(binCount) { Float.POSITIVE_INFINITY }
        val maxXBin = FloatArray(binCount) { Float.NEGATIVE_INFINITY }
        val totalBin = IntArray(binCount)
        val leftBin = IntArray(binCount)
        val rightBin = IntArray(binCount)
        val centerBin = IntArray(binCount)

        val gap = kotlin.math.min(halfX * 0.04f, sizeY * 0.02f).coerceAtLeast(0.01f)
        val coreHalf = kotlin.math.min(halfX * 0.45f, sizeY * 0.22f).coerceAtLeast(gap * 4f)
        val verts = mesh.vertices
        val stride = (vCount / 6000).coerceAtLeast(1)
        var i = 0
        while (i < vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            if (vx.isFinite() && vy.isFinite()) {
                val b = (((vy - minY) / sizeY) * binCount).toInt().coerceIn(0, binCount - 1)
                if (vx < minXBin[b]) minXBin[b] = vx
                if (vx > maxXBin[b]) maxXBin[b] = vx
                totalBin[b]++
                val dx = vx - cx
                val adx = abs(dx)
                when {
                    adx <= gap -> centerBin[b]++
                    dx < 0f && adx <= coreHalf -> leftBin[b]++
                    dx > 0f && adx <= coreHalf -> rightBin[b]++
                }
            }
            i += stride
        }

        val spanX = FloatArray(binCount) { b ->
            if (totalBin[b] > 0 && maxXBin[b] >= minXBin[b]) maxXBin[b] - minXBin[b] else Float.NaN
        }

        // 1. Crotch / Pelvis Split: scan upward inside inner leg/torso core (ignoring distant arms)
        //    using width-normalized midline density, stopping at the first sustained torso closure.
        val centerWidth = 2f * gap
        val sideWidth = (2f * (coreHalf - gap)).coerceAtLeast(centerWidth)
        var highestSplitSlice = -1
        var splitCount = 0
        var solidStreak = 0
        for (b in 6..30) {
            val innerSides = leftBin[b] + rightBin[b]
            val centerDensity = centerBin[b].toFloat() / centerWidth
            val sideDensity = innerSides.toFloat() / sideWidth
            val isSplit = leftBin[b] >= 2 && rightBin[b] >= 2 &&
                (centerBin[b] == 0 || (innerSides >= 12 && centerDensity < sideDensity * 0.15f))
            if (isSplit) {
                highestSplitSlice = b
                splitCount++
                solidStreak = 0
            } else if (splitCount >= 2 && centerBin[b] >= 2) {
                solidStreak++
                if (solidStreak >= 2) break
            } else {
                solidStreak = 0
            }
        }
        val splitFound = highestSplitSlice >= 0
        val crotchYNorm = if (splitFound) (highestSplitSlice + 1).toFloat() / binCount else 0.455f
        val pelvisYNorm = if (splitFound) (crotchYNorm + 0.045f).coerceIn(0.35f, 0.58f) else 0.50f
        val pelvisSlice = (pelvisYNorm * binCount).toInt().coerceIn(10, 32)
        val pelvisY = minY + pelvisYNorm * sizeY
        val crotchY = minY + crotchYNorm * sizeY

        // 2. Neck Pinch Minimum: local width minimum with wider head above and wider shoulders/torso below
        val neckStart = max(pelvisSlice + 8, 28).coerceAtMost(42)
        var bestNeckSlice = -1
        var bestNeckSpan = Float.POSITIVE_INFINITY
        for (b in neckStart..43) {
            val s = spanX[b]
            if (!s.isFinite() || s <= 1e-4f) continue
            var maxAbove = 0f
            for (u in (b + 1)..46) {
                val su = spanX[u]
                if (su.isFinite() && su > maxAbove) maxAbove = su
            }
            var maxBelow = 0f
            for (l in (pelvisSlice + 2) until b) {
                val sl = spanX[l]
                if (sl.isFinite() && sl > maxBelow) maxBelow = sl
            }
            if (maxAbove > s * 1.15f && maxBelow > s * 1.25f && s < bestNeckSpan) {
                bestNeckSpan = s
                bestNeckSlice = b
            }
        }
        val neckFound = bestNeckSlice >= 0
        val neckYNorm = if (neckFound) (bestNeckSlice.toFloat() / binCount).coerceIn(0.64f, 0.88f) else 0.80f
        val neckY = minY + neckYNorm * sizeY

        if (!splitFound && !neckFound) return fallback

        // 3. Torso Width & Shoulder Emergence
        val waistStartB = ((pelvisYNorm + 0.03f) * binCount).toInt().coerceIn(0, binCount - 1)
        val waistEndB = ((pelvisYNorm + 0.14f) * binCount).toInt().coerceIn(waistStartB, binCount - 1)
        val waistHalfWidths = ArrayList<Float>(waistEndB - waistStartB + 1)
        for (b in waistStartB..waistEndB) {
            val s = spanX[b]
            if (s.isFinite() && s > 1e-4f) waistHalfWidths.add(s * 0.5f)
        }
        waistHalfWidths.sort()
        val rawTorsoHalfX = if (waistHalfWidths.isNotEmpty()) {
            waistHalfWidths[waistHalfWidths.size / 2]
        } else {
            0.22f * halfX
        }
        // Guard against A-pose hands/arms dipping into the waist slice band
        val torsoHalfX = if (rawTorsoHalfX > halfX * 0.72f) {
            (halfX * 0.40f).coerceAtLeast(0.05f)
        } else {
            rawTorsoHalfX.coerceIn(0.10f * halfX, 0.55f * halfX)
        }

        val shScanStartB = ((neckYNorm - 0.02f) * binCount).toInt().coerceIn(1, binCount - 1)
        val shScanEndB = ((pelvisYNorm + 0.14f) * binCount).toInt().coerceIn(0, shScanStartB)
        var detectedShoulderYNorm = -1f
        for (b in shScanStartB downTo shScanEndB) {
            val s = spanX[b]
            if (s.isFinite() && s * 0.5f >= torsoHalfX * 1.22f) {
                detectedShoulderYNorm = (b + 0.5f) / binCount
                break
            }
        }
        val shoulderYNorm = (
            if (detectedShoulderYNorm > 0f) detectedShoulderYNorm else neckYNorm - 0.05f
            ).coerceIn(pelvisYNorm + 0.16f, (neckYNorm - 0.02f).coerceAtLeast(pelvisYNorm + 0.16f))
        val shoulderY = minY + shoulderYNorm * sizeY
        val shoulderHalfX = torsoHalfX.coerceIn(0.12f * halfX, 0.45f * halfX)

        // 4. Arm Centerline Trace across 3 radial lateral bands (elbow, wrist, hand tip)
        val armMinR = torsoHalfX * 1.05f
        val armMinY = pelvisY - 0.10f * sizeY
        var maxArmR = armMinR
        val armSamplesR = ArrayList<Float>()
        val armSamplesY = ArrayList<Float>()
        i = 0
        while (i < vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            val r = abs(vx - cx)
            if (r.isFinite() && vy.isFinite() && r > armMinR && vy in armMinY..neckY) {
                armSamplesR.add(r)
                armSamplesY.add(vy)
                if (r > maxArmR) maxArmR = r
            }
            i += stride
        }

        val bandSumR = FloatArray(3)
        val bandSumY = FloatArray(3)
        val bandCnt = IntArray(3)
        val armSpanR = (maxArmR - armMinR).coerceAtLeast(1e-4f)
        if (armSamplesR.size >= 6 && maxArmR > armMinR + 0.05f * halfX) {
            for (k in armSamplesR.indices) {
                val frac = ((armSamplesR[k] - armMinR) / armSpanR).coerceIn(0f, 0.9999f)
                val band = (frac * 3f).toInt().coerceIn(0, 2)
                bandSumR[band] += armSamplesR[k]
                bandSumY[band] += armSamplesY[k]
                bandCnt[band]++
            }
        }
        val armFallbackBaseY = shoulderY
        val elbowX = if (bandCnt[0] > 0) bandSumR[0] / bandCnt[0] else (shoulderHalfX + (maxArmR - shoulderHalfX) * 0.35f).coerceAtLeast(0.45f * halfX)
        val elbowY = if (bandCnt[0] > 0) bandSumY[0] / bandCnt[0] else armFallbackBaseY - 0.06f * sizeY
        val wristX = if (bandCnt[1] > 0) bandSumR[1] / bandCnt[1] else (shoulderHalfX + (maxArmR - shoulderHalfX) * 0.72f).coerceAtLeast(elbowX + 0.05f * halfX)
        val wristY = if (bandCnt[1] > 0) bandSumY[1] / bandCnt[1] else elbowY - 0.04f * sizeY
        val handTipX = if (bandCnt[2] > 0) bandSumR[2] / bandCnt[2] else maxArmR.coerceAtLeast(wristX + 0.03f * halfX)
        val handTipY = if (bandCnt[2] > 0) bandSumY[2] / bandCnt[2] else wristY - 0.02f * sizeY

        // 5. Leg Lateral Center below crotchY
        var legSumX = 0f
        var legCnt = 0
        i = 0
        while (i < vCount) {
            val vx = verts[i * 3]
            val vy = verts[i * 3 + 1]
            val r = abs(vx - cx)
            if (r.isFinite() && vy.isFinite() && vy < crotchY && r > gap) {
                legSumX += r
                legCnt++
            }
            i += stride
        }
        val legX = if (legCnt > 0) {
            (legSumX / legCnt).coerceIn(0.06f * halfX, 0.45f * halfX)
        } else {
            0.20f * halfX
        }
        val kneeY = minY + (pelvisY - minY) * 0.52f
        val ankleY = minY + 0.07f * sizeY

        val spineY = pelvisY + (shoulderY - pelvisY) * 0.34f
        val chestY = pelvisY + (shoulderY - pelvisY) * 0.72f
        val headTopY = (maxY - 0.04f * sizeY).coerceAtLeast(neckY + 0.08f * sizeY)

        return DetectedHumanoidLandmarks(
            pelvisY = pelvisY,
            spineY = spineY,
            chestY = chestY,
            shoulderY = shoulderY,
            neckY = neckY,
            headTopY = headTopY,
            torsoHalfX = torsoHalfX,
            shoulderHalfX = shoulderHalfX,
            elbowX = elbowX,
            elbowY = elbowY,
            wristX = wristX,
            wristY = wristY,
            handTipX = handTipX,
            handTipY = handTipY,
            legX = legX,
            kneeY = kneeY,
            ankleY = ankleY,
            detected = true
        )
    }

    /**
     * Fits a species-appropriate skeleton inside [mesh]'s local bounding box and medial core so
     * joints sit naturally inside the body rather than floating outside.
     */
    fun fitSkeletonToMesh(mesh: MeshData, template: AutoRigTemplate): SkeletonData {
        val bounds = mesh.computeLocalBounds()
        val cx = (bounds.min.x + bounds.max.x) * 0.5f
        val cz = (bounds.min.z + bounds.max.z) * 0.5f
        val halfX = ((bounds.max.x - bounds.min.x) * 0.5f).coerceAtLeast(0.05f)
        val sizeY = (bounds.max.y - bounds.min.y).coerceAtLeast(0.05f)
        val halfZ = ((bounds.max.z - bounds.min.z) * 0.5f).coerceAtLeast(0.05f)

        val detectedLandmarks = if (template == AutoRigTemplate.HUMAN) {
            detectHumanoidLandmarks(mesh, bounds).takeIf { it.detected }
        } else {
            null
        }
        val specs = if (detectedLandmarks != null) {
            buildHumanSpecsFromLandmarks(detectedLandmarks, bounds, halfX, sizeY)
        } else {
            templateSpecs(template)
        }
        val rawHeads = LinkedHashMap<String, Vec3>(specs.size)
        val rawTails = LinkedHashMap<String, Vec3>(specs.size)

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
            nodeType = NodeType.CHARACTER,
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

    private fun buildHumanSpecsFromLandmarks(
        lm: DetectedHumanoidLandmarks,
        bounds: Aabb3D,
        halfX: Float,
        sizeY: Float
    ): List<JointSpec> {
        fun ny(worldY: Float): Float = ((worldY - bounds.min.y) / sizeY).coerceIn(0.02f, 0.98f)
        fun nx(absX: Float): Float = (absX / halfX).coerceIn(0.0f, 0.96f)

        val pelvisN = ny(lm.pelvisY)
        val spineN = ny(lm.spineY)
        val chestN = ny(lm.chestY)
        val neckN = ny(lm.neckY)
        val headTopN = ny(lm.headTopY)
        val shN = ny(lm.shoulderY)

        val shInnerX = (nx(lm.shoulderHalfX) * 0.48f).coerceIn(0.06f, 0.25f)
        val shOuterX = nx(lm.shoulderHalfX)
        val elbowX = nx(lm.elbowX).coerceAtLeast(shOuterX + 0.06f)
        val elbowN = ny(lm.elbowY)
        val wristX = nx(lm.wristX).coerceAtLeast(elbowX + 0.05f)
        val wristN = ny(lm.wristY)
        val handTipX = nx(lm.handTipX).coerceAtLeast(wristX + 0.03f)
        val handTipN = ny(lm.handTipY)

        val legX = nx(lm.legX)
        val thighTopN = (pelvisN - 0.02f).coerceAtLeast(0.18f)
        val kneeN = ny(lm.kneeY)
        val ankleN = ny(lm.ankleY)
        val footTipN = 0.03f

        return listOf(
            JointSpec("pelvis", "Pelvis", null, 0f, pelvisN, 0f, 0f, spineN, 0f, 0.25f),
            JointSpec("spine", "Spine", "pelvis", 0f, spineN, 0f, 0f, chestN, 0f, 0.25f),
            JointSpec("chest", "Chest", "spine", 0f, chestN, 0f, 0f, neckN, 0f, 0.20f),
            JointSpec("neck", "Neck", "chest", 0f, neckN, 0f, 0f, (neckN + 0.05f).coerceAtMost(headTopN), 0f, 0.15f),
            JointSpec("head", "Head", "neck", 0f, (neckN + 0.05f).coerceAtMost(headTopN), 0f, 0f, headTopN, 0f, 0.20f),

            JointSpec("l_shoulder", "L_Shoulder", "chest", -shInnerX, shN, 0f, -shOuterX, shN, 0f, 0.15f),
            JointSpec("l_upper_arm", "L_UpperArm", "l_shoulder", -shOuterX, shN, 0f, -elbowX, elbowN, 0f, 0.35f),
            JointSpec("l_forearm", "L_ForeArm", "l_upper_arm", -elbowX, elbowN, 0f, -wristX, wristN, 0f, 0.40f),
            JointSpec("l_hand", "LeftHand", "l_forearm", -wristX, wristN, 0f, -handTipX, handTipN, 0f, 0.40f),

            JointSpec("r_shoulder", "R_Shoulder", "chest", shInnerX, shN, 0f, shOuterX, shN, 0f, 0.15f),
            JointSpec("r_upper_arm", "R_UpperArm", "r_shoulder", shOuterX, shN, 0f, elbowX, elbowN, 0f, 0.35f),
            JointSpec("r_forearm", "R_ForeArm", "r_upper_arm", elbowX, elbowN, 0f, wristX, wristN, 0f, 0.40f),
            JointSpec("r_hand", "RightHand", "r_forearm", wristX, wristN, 0f, handTipX, handTipN, 0f, 0.40f),

            JointSpec("l_thigh", "L_Thigh", "pelvis", -legX, thighTopN, 0f, -legX, kneeN, 0f, 0.30f),
            JointSpec("l_shin", "L_Shin", "l_thigh", -legX, kneeN, 0f, -legX, ankleN, 0f, 0.35f),
            JointSpec("l_foot", "L_Foot", "l_shin", -legX, ankleN, 0f, -legX, footTipN, 0.18f, 0.30f),

            JointSpec("r_thigh", "R_Thigh", "pelvis", legX, thighTopN, 0f, legX, kneeN, 0f, 0.30f),
            JointSpec("r_shin", "R_Shin", "r_thigh", legX, kneeN, 0f, legX, ankleN, 0f, 0.35f),
            JointSpec("r_foot", "R_Foot", "r_shin", legX, ankleN, 0f, legX, footTipN, 0.18f, 0.30f)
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
