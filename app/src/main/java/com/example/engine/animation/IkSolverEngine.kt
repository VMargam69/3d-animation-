package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Supported IK chain targets for both 2-Bone Analytical IK (arms/legs) and
 * Multi-Bone FABRIK Chain IK (tails, spines, necks, wings, tentacles).
 */
enum class IkChainKind(val label: String, val shortLabel: String) {
    L_ARM("Left Arm", "L Arm"),
    R_ARM("Right Arm", "R Arm"),
    L_LEG("Left Leg", "L Leg"),
    R_LEG("Right Leg", "R Leg"),
    TAIL("Tail Chain", "Tail"),
    SPINE("Spine Chain", "Spine"),
    NECK("Neck Chain", "Neck"),
    L_WING("Left Wing", "L Wing"),
    R_WING("Right Wing", "R Wing"),
    TENTACLE("Tentacle Chain", "Tentacle"),
    CUSTOM("Custom Chain", "Custom");

    companion object {
        fun fromString(raw: String): IkChainKind {
            val clean = raw.trim().uppercase().replace(" ", "_").replace("-", "_")
            return when (clean) {
                "L_ARM", "LEFT_ARM", "L_HAND", "LEFT_HAND", "ARM_L", "HAND_L" -> L_ARM
                "R_ARM", "RIGHT_ARM", "R_HAND", "RIGHT_HAND", "ARM_R", "HAND_R" -> R_ARM
                "L_LEG", "LEFT_LEG", "L_FOOT", "LEFT_FOOT", "LEG_L", "FOOT_L" -> L_LEG
                "R_LEG", "RIGHT_LEG", "R_FOOT", "RIGHT_FOOT", "LEG_R", "FOOT_R" -> R_LEG
                "TAIL", "TAIL_CHAIN" -> TAIL
                "SPINE", "SPINE_CHAIN", "TORSO" -> SPINE
                "NECK", "NECK_CHAIN", "HEAD" -> NECK
                "L_WING", "LEFT_WING", "WING_L" -> L_WING
                "R_WING", "RIGHT_WING", "WING_R" -> R_WING
                "TENTACLE", "TENTACLE_1", "ARM_1" -> TENTACLE
                else -> entries.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: CUSTOM
            }
        }
    }
}

/**
 * Result of solving a 2-Bone Analytical IK or Multi-Bone FABRIK Chain IK query.
 */
data class ChainIkSolveResult(
    val chainName: String,
    val solverType: String, // "2-Bone Analytical" or "FABRIK"
    val boneRotations: Map<String, Vec3>,
    val requestedTargetWorld: Vec3,
    val achievedTipWorld: Vec3,
    val errorMeters: Float,
    val reachClamped: Boolean,
    val hingeAngleDeg: Float = 0f
)

/**
 * Clean-room mathematical Inverse Kinematics & Quaternion engine supporting:
 * 1. Exact 2-Bone Analytical IK (Law of Cosines + Pole Vector + 99.5% reach clamping + 0..145 deg anatomical hinge limit).
 * 2. Multi-Bone FABRIK Chain IK (maxIterations = 12, tolerance = 0.002m, per-joint cone limit).
 * 3. Shortest-path Quaternion SLERP and exact Math3D `Ry * Rx * Rz` Euler decomposition.
 */
object IkSolverEngine {

    private const val RAD_TO_DEG = (180.0 / PI).toFloat()
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    const val REACH_CLAMP_RATIO = 0.995f
    const val MAX_HINGE_DEG = 145.0f
    const val FABRIK_MAX_ITERATIONS = 12
    const val FABRIK_TOLERANCE_METERS = 0.002f
    const val FABRIK_CONE_LIMIT_DEG = 58.0f

    internal data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
        fun normalized(): Quat {
            val len = sqrt(x * x + y * y + z * z + w * w)
            return if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                Quat(x * inv, y * inv, z * inv, w * inv)
            } else {
                IDENTITY
            }
        }

        fun conjugate(): Quat = Quat(-x, -y, -z, w)

        operator fun times(o: Quat): Quat = Quat(
            w * o.x + x * o.w + y * o.z - z * o.y,
            w * o.y - x * o.z + y * o.w + z * o.x,
            w * o.z + x * o.y - y * o.x + z * o.w,
            w * o.w - x * o.x - y * o.y - z * o.z
        )

        fun rotateVec(v: Vec3): Vec3 {
            val tx = 2f * (y * v.z - z * v.y)
            val ty = 2f * (z * v.x - x * v.z)
            val tz = 2f * (x * v.y - y * v.x)
            return Vec3(
                v.x + w * tx + (y * tz - z * ty),
                v.y + w * ty + (z * tx - x * tz),
                v.z + w * tz + (x * ty - y * tx)
            )
        }

        companion object {
            val IDENTITY = Quat(0f, 0f, 0f, 1f)

            fun fromAxisAngle(axis: Vec3, angleRad: Float): Quat {
                val n = axis.normalized()
                val half = angleRad * 0.5f
                val s = sin(half)
                return Quat(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
            }

            /**
             * Shortest-arc quaternion mapping unit vector [from] onto unit vector [to].
             */
            fun fromTo(from: Vec3, to: Vec3): Quat {
                val u = from.normalized()
                val v = to.normalized()
                val dot = u.dot(v).coerceIn(-1f, 1f)
                if (dot > 0.99999f) return IDENTITY
                if (dot < -0.99999f) {
                    var ortho = Vec3(1f, 0f, 0f).cross(u)
                    if (ortho.length() < 1e-4f) ortho = Vec3(0f, 0f, 1f).cross(u)
                    return fromAxisAngle(ortho.normalized(), PI.toFloat())
                }
                val c = u.cross(v)
                return Quat(c.x, c.y, c.z, 1f + dot).normalized()
            }

            /**
             * Builds quaternion matching `Math3D.createTrsMatrix` rotation order `Ry * Rx * Rz`.
             */
            fun fromEulerDeg(deg: Vec3): Quat {
                val hx = deg.x * DEG_TO_RAD * 0.5f
                val hy = deg.y * DEG_TO_RAD * 0.5f
                val hz = deg.z * DEG_TO_RAD * 0.5f
                val qx = Quat(sin(hx), 0f, 0f, cos(hx))
                val qy = Quat(0f, sin(hy), 0f, cos(hy))
                val qz = Quat(0f, 0f, sin(hz), cos(hz))
                return (qy * qx * qz).normalized()
            }

            fun slerp(a: Quat, b: Quat, tRaw: Float): Quat {
                val t = tRaw.coerceIn(0f, 1f)
                val qa = a.normalized()
                var qb = b.normalized()
                var dot = qa.x * qb.x + qa.y * qb.y + qa.z * qb.z + qa.w * qb.w
                if (dot < 0f) {
                    qb = Quat(-qb.x, -qb.y, -qb.z, -qb.w)
                    dot = -dot
                }
                if (dot > 0.9995f) {
                    return Quat(
                        qa.x + (qb.x - qa.x) * t,
                        qa.y + (qb.y - qa.y) * t,
                        qa.z + (qb.z - qa.z) * t,
                        qa.w + (qb.w - qa.w) * t
                    ).normalized()
                }
                val theta0 = acos(dot.coerceIn(-1f, 1f))
                val sin0 = sin(theta0)
                val s0 = sin((1f - t) * theta0) / sin0
                val s1 = sin(t * theta0) / sin0
                return Quat(
                    qa.x * s0 + qb.x * s1,
                    qa.y * s0 + qb.y * s1,
                    qa.z * s0 + qb.z * s1,
                    qa.w * s0 + qb.w * s1
                ).normalized()
            }
        }
    }

    /**
     * Exact conversion from unit [Quat] to `Math3D`'s `Ry * Rx * Rz` Euler angles in degrees.
     */
    internal fun quatToEulerDeg(qIn: Quat): Vec3 {
        val q = qIn.normalized()
        val x = q.x; val y = q.y; val z = q.z; val w = q.w
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z

        // Column-major 3x3 entries matching Math3D.createTrsMatrix:
        // col0: m00, m10, m20 | col1: m01, m11, m21 | col2: m02, m12, m22
        val m00 = 1f - 2f * (yy + zz)
        val m10 = 2f * (xy + wz)
        val m20 = 2f * (xz - wy)
        val m11 = 1f - 2f * (xx + zz)
        val m02 = 2f * (xz + wy)
        val m12 = 2f * (yz - wx)
        val m22 = 1f - 2f * (xx + yy)

        val sinX = (-m12).coerceIn(-1f, 1f)
        val rx = asin(sinX)
        val cosX = cos(rx)
        val ry: Float
        val rz: Float
        if (abs(cosX) > 1e-4f) {
            ry = atan2(m02, m22)
            rz = atan2(m10, m11)
        } else {
            rz = 0f
            ry = atan2(-m20, m00)
        }
        return Vec3(
            cleanAngleDeg(rx * RAD_TO_DEG),
            cleanAngleDeg(ry * RAD_TO_DEG),
            cleanAngleDeg(rz * RAD_TO_DEG)
        )
    }

    /**
     * Shortest-path quaternion SLERP between two `Math3D` Euler XYZ degree poses.
     */
    fun slerpEulerDeg(aDeg: Vec3, bDeg: Vec3, t: Float): Vec3 {
        val qa = Quat.fromEulerDeg(aDeg)
        val qb = Quat.fromEulerDeg(bDeg)
        return quatToEulerDeg(Quat.slerp(qa, qb, t))
    }

    /**
     * Resolves an ordered parent->child bone list for [chainRaw] on [skeleton].
     */
    fun resolveBoneChain(skeleton: SkeletonData, chainRaw: String): List<BoneNode> {
        if (skeleton.bones.isEmpty()) return emptyList()
        val kind = IkChainKind.fromString(chainRaw)
        val byId = skeleton.bones.associateBy { it.id }

        fun pickPair(vararg candidates: Pair<String, String>): List<BoneNode> {
            for ((u, l) in candidates) {
                val ub = skeleton.findBone(u)
                val lb = skeleton.findBone(l)
                if (ub != null && lb != null && ub.id != lb.id) {
                    return listOf(ub, lb)
                }
            }
            return emptyList()
        }

        fun orderedChainByPrefix(vararg prefixes: String): List<BoneNode> {
            val matched = skeleton.bones.filter { b ->
                prefixes.any { p ->
                    b.id.startsWith(p, ignoreCase = true) ||
                        b.name.startsWith(p, ignoreCase = true) ||
                        b.id.contains(p, ignoreCase = true) ||
                        b.name.contains(p, ignoreCase = true)
                }
            }
            if (matched.isEmpty()) return emptyList()
            val matchedIds = matched.map { it.id }.toSet()
            // Build topological parent -> child linear chain from root-most matched bone
            val root = matched.firstOrNull { it.parentId == null || it.parentId !in matchedIds } ?: matched.first()
            val ordered = ArrayList<BoneNode>(matched.size)
            val visited = HashSet<String>()
            var cur: BoneNode? = root
            while (cur != null && visited.add(cur.id)) {
                ordered.add(cur)
                val currentId = cur.id
                cur = matched.firstOrNull { it.parentId == currentId && it.id !in visited }
            }
            return if (ordered.size >= 2) ordered else matched.sortedBy { depthOf(it, byId) }
        }

        return when (kind) {
            IkChainKind.L_ARM -> pickPair(
                "l_upper_arm" to "l_forearm",
                "L_UpperArm" to "L_ForeArm",
                "fl_upper" to "fl_lower"
            )
            IkChainKind.R_ARM -> pickPair(
                "r_upper_arm" to "r_forearm",
                "R_UpperArm" to "R_ForeArm",
                "fr_upper" to "fr_lower"
            )
            IkChainKind.L_LEG -> pickPair(
                "l_thigh" to "l_shin",
                "L_Thigh" to "L_Shin",
                "bl_upper" to "bl_lower",
                "l_leg" to "l_foot"
            )
            IkChainKind.R_LEG -> pickPair(
                "r_thigh" to "r_shin",
                "R_Thigh" to "R_Shin",
                "br_upper" to "br_lower",
                "r_leg" to "r_foot"
            )
            IkChainKind.TAIL -> orderedChainByPrefix("tail")
            IkChainKind.SPINE -> orderedChainByPrefix("spine", "chest")
            IkChainKind.NECK -> orderedChainByPrefix("neck", "head")
            IkChainKind.L_WING -> orderedChainByPrefix("l_wing")
            IkChainKind.R_WING -> orderedChainByPrefix("r_wing")
            IkChainKind.TENTACLE -> orderedChainByPrefix("arm_1", "tentacle", "arm_")
            IkChainKind.CUSTOM -> {
                val clean = chainRaw.trim()
                if (clean.isEmpty()) return emptyList()
                val byPrefix = orderedChainByPrefix(clean)
                if (byPrefix.isNotEmpty()) byPrefix
                else skeleton.findBone(clean)?.let { leaf ->
                    // Walk up 1 parent if available for a natural 2-bone chain
                    val p = leaf.parentId?.let { byId[it] }
                    if (p != null) listOf(p, leaf) else listOf(leaf)
                } ?: emptyList()
            }
        }
    }

    /**
     * Solves IK for [chainRaw] on [skeleton] to reach [targetWorld] in world space.
     * - 2-bone chains use exact 2-Bone Analytical IK (Law of Cosines + Pole Vector + 99.5% reach clamp + 0..145 deg hinge).
     * - 3+ bone chains use Multi-Bone FABRIK Chain IK (12 iterations, 0.002m tolerance, per-joint cone clamp).
     */
    fun solveChainIk(
        skeleton: SkeletonData,
        nodeWorldMatrix: FloatArray,
        currentPose: Map<String, Vec3>,
        chainRaw: String,
        targetWorld: Vec3,
        poleWorldDir: Vec3 = Vec3.ZERO
    ): ChainIkSolveResult? {
        val chain = resolveBoneChain(skeleton, chainRaw)
        if (chain.isEmpty()) return null
        val kind = IkChainKind.fromString(chainRaw)

        return when {
            chain.size == 2 -> solveTwoBoneAnalytical(
                skeleton = skeleton,
                nodeWorldMatrix = nodeWorldMatrix,
                currentPose = currentPose,
                chainName = chainRaw,
                chainKind = kind,
                upperBone = chain[0],
                lowerBone = chain[1],
                targetWorld = targetWorld,
                poleWorldDir = poleWorldDir
            )
            chain.size >= 3 -> solveFabrikChain(
                skeleton = skeleton,
                nodeWorldMatrix = nodeWorldMatrix,
                currentPose = currentPose,
                chainName = chainRaw,
                chain = chain,
                targetWorld = targetWorld
            )
            else -> solveSingleBoneAim(
                skeleton = skeleton,
                nodeWorldMatrix = nodeWorldMatrix,
                currentPose = currentPose,
                chainName = chainRaw,
                bone = chain[0],
                targetWorld = targetWorld
            )
        }
    }

    /**
     * Exact 2-Bone Analytical IK (Law of Cosines + Pole Vector + 99.5% Reach Clamping + 0..145 deg Hinge Limit).
     */
    fun solveTwoBoneAnalytical(
        skeleton: SkeletonData,
        nodeWorldMatrix: FloatArray,
        currentPose: Map<String, Vec3>,
        chainName: String,
        chainKind: IkChainKind,
        upperBone: BoneNode,
        lowerBone: BoneNode,
        targetWorld: Vec3,
        poleWorldDir: Vec3 = Vec3.ZERO
    ): ChainIkSolveResult {
        val invNodeMat = Math3D.invert(nodeWorldMatrix)
        val targetCharLocal = Math3D.transformPoint(invNodeMat, targetWorld)

        val boneWorlds = skeleton.computeBoneWorldMatrices(currentPose)
        val parentMat = upperBone.parentId?.let { boneWorlds[it] } ?: Math3D.identity()
        val invParentMat = Math3D.invert(parentMat)

        val targetInParent = Math3D.transformPoint(invParentMat, targetCharLocal)
        val rootToTarget = targetInParent - upperBone.localOffset

        // Exact bone vectors in local rest space
        val v1Rest = if (lowerBone.localOffset.length() > 1e-4f) {
            lowerBone.localOffset
        } else {
            skeleton.boneTailLocalOffset(upperBone)
        }
        val v2Rest = skeleton.boneTailLocalOffset(lowerBone)
        val l1 = v1Rest.length().coerceAtLeast(0.05f)
        val l2 = v2Rest.length().coerceAtLeast(0.05f)

        // Enforce 99.5% max reach clamp AND anatomical 0..145 deg hinge limit
        val maxReach = (l1 + l2) * REACH_CLAMP_RATIO
        val minInteriorRad = (180.0f - MAX_HINGE_DEG) * DEG_TO_RAD
        val minHingeDist = sqrt(
            max(1e-5f, l1 * l1 + l2 * l2 - 2f * l1 * l2 * cos(minInteriorRad))
        )
        val minReach = max(abs(l1 - l2) + 0.015f, minHingeDist).coerceAtMost(maxReach - 0.005f)

        val rawDist = rootToTarget.length()
        val reachClamped = rawDist > maxReach || rawDist < minReach
        val targetDir = if (rawDist > 1e-5f) rootToTarget / rawDist else v1Rest.normalized()
        val clampedDist = rawDist.coerceIn(minReach, maxReach)

        // Law of Cosines
        val cosAlpha = ((l1 * l1 + clampedDist * clampedDist - l2 * l2) / (2f * l1 * clampedDist)).coerceIn(-1f, 1f)
        val alpha = acos(cosAlpha)

        val cosInterior = ((l1 * l1 + l2 * l2 - clampedDist * clampedDist) / (2f * l1 * l2)).coerceIn(-1f, 1f)
        val hingeAngleDeg = ((PI.toFloat() - acos(cosInterior)) * RAD_TO_DEG).coerceIn(0f, MAX_HINGE_DEG)

        // Resolve Pole Vector in upperBone's parent space:
        // Default anatomical poles: -Z for elbows (arms), +Z for knees (legs)
        val poleInParent: Vec3 = if (poleWorldDir.length() > 1e-4f) {
            val poleCharLocal = transformDirection(invNodeMat, poleWorldDir).normalized()
            transformDirection(invParentMat, poleCharLocal).normalized()
        } else {
            val defaultCharPole = when (chainKind) {
                IkChainKind.L_LEG, IkChainKind.R_LEG -> Vec3(0f, 0f, 1f) // Knees forward (+Z)
                IkChainKind.L_ARM, IkChainKind.R_ARM -> Vec3(0f, 0f, -1f) // Elbows backward (-Z)
                else -> Vec3(0f, 0f, -1f)
            }
            transformDirection(invParentMat, defaultCharPole).normalized()
        }

        // Gram-Schmidt orthogonalize pole against targetDir
        var bendDir = poleInParent - targetDir * poleInParent.dot(targetDir)
        if (bendDir.length() < 1e-4f) {
            val fallback = if (abs(targetDir.z) < 0.9f) Vec3(0f, 0f, if (chainKind == IkChainKind.L_LEG || chainKind == IkChainKind.R_LEG) 1f else -1f)
            else Vec3(1f, 0f, 0f)
            bendDir = fallback - targetDir * fallback.dot(targetDir)
        }
        bendDir = bendDir.normalized()

        // Desired elbow/knee direction & position in upperBone's parent space
        val elbowDir = (targetDir * cos(alpha) + bendDir * sin(alpha)).normalized()
        val elbowPos = elbowDir * l1
        val lowerVecInParent = (targetDir * clampedDist) - elbowPos

        // Upper bone rotation mapping v1Rest -> elbowDir
        val qUpper = Quat.fromTo(v1Rest.normalized(), elbowDir)
        val upperRotDeg = quatToEulerDeg(qUpper)

        // Reconstruct exact rotation quaternion from decomposed Euler so lower bone compensates any rounding
        val qUpperExact = Quat.fromEulerDeg(upperRotDeg)
        val desiredLowerLocal = qUpperExact.conjugate().rotateVec(lowerVecInParent).normalized()
        val qLower = Quat.fromTo(v2Rest.normalized(), desiredLowerLocal)
        val lowerRotDeg = quatToEulerDeg(qLower)

        val solvedMap = linkedMapOf(
            upperBone.id to upperRotDeg,
            lowerBone.id to lowerRotDeg
        )
        val previewPose = currentPose.toMutableMap().apply { putAll(solvedMap) }
        val achievedLocal = skeleton.computeWorldJointPositions(previewPose)[lowerBone.id]?.second ?: targetCharLocal
        val achievedWorld = Math3D.transformPoint(nodeWorldMatrix, achievedLocal)
        val err = (achievedWorld - targetWorld).length()

        return ChainIkSolveResult(
            chainName = chainName,
            solverType = "2-Bone Analytical",
            boneRotations = solvedMap,
            requestedTargetWorld = targetWorld,
            achievedTipWorld = achievedWorld,
            errorMeters = err,
            reachClamped = reachClamped,
            hingeAngleDeg = hingeAngleDeg
        )
    }

    /**
     * Multi-Bone FABRIK Chain IK (`maxIterations = 12`, `tolerance = 0.002m`, per-joint cone limit).
     */
    fun solveFabrikChain(
        skeleton: SkeletonData,
        nodeWorldMatrix: FloatArray,
        currentPose: Map<String, Vec3>,
        chainName: String,
        chain: List<BoneNode>,
        targetWorld: Vec3
    ): ChainIkSolveResult {
        val invNodeMat = Math3D.invert(nodeWorldMatrix)
        val targetCharLocal = Math3D.transformPoint(invNodeMat, targetWorld)

        val boneWorlds = skeleton.computeBoneWorldMatrices(currentPose)
        val rootBone = chain.first()
        val parentMat = rootBone.parentId?.let { boneWorlds[it] } ?: Math3D.identity()
        val invParentMat = Math3D.invert(parentMat)
        val targetInParent = Math3D.transformPoint(invParentMat, targetCharLocal)

        val n = chain.size
        // Current joint positions p[0..n] in rootBone's parent space
        val joints = Array(n + 1) { Vec3.ZERO }
        val jointWorldMap = skeleton.computeWorldJointPositions(currentPose)
        for (i in 0 until n) {
            val headChar = jointWorldMap[chain[i].id]?.first ?: Vec3.ZERO
            joints[i] = Math3D.transformPoint(invParentMat, headChar)
        }
        val tipChar = jointWorldMap[chain.last().id]?.second ?: Vec3.ZERO
        joints[n] = Math3D.transformPoint(invParentMat, tipChar)

        // Exact rest segment lengths & rest directions
        val segLengths = FloatArray(n) { i ->
            val restVec = if (i + 1 < n) chain[i + 1].localOffset else skeleton.boneTailLocalOffset(chain[i])
            restVec.length().coerceAtLeast(0.03f)
        }
        val totalLen = segLengths.sum()
        val rootOrigin = rootBone.localOffset
        joints[0] = rootOrigin

        val rootToTarget = targetInParent - rootOrigin
        val distToTarget = rootToTarget.length()
        val maxReach = totalLen * REACH_CLAMP_RATIO
        val reachClamped = distToTarget > maxReach
        val clampedTarget = if (reachClamped && distToTarget > 1e-5f) {
            rootOrigin + (rootToTarget / distToTarget) * maxReach
        } else {
            targetInParent
        }

        val coneCosLimit = cos(FABRIK_CONE_LIMIT_DEG * DEG_TO_RAD)

        if (reachClamped && distToTarget > 1e-5f) {
            val dir = rootToTarget / distToTarget
            for (i in 0 until n) {
                joints[i + 1] = joints[i] + dir * segLengths[i]
            }
        } else {
            for (iter in 0 until FABRIK_MAX_ITERATIONS) {
                if ((joints[n] - clampedTarget).length() <= FABRIK_TOLERANCE_METERS) break

                // Backward pass: effector -> root
                joints[n] = clampedTarget
                for (i in n - 1 downTo 0) {
                    val v = joints[i] - joints[i + 1]
                    val d = v.length()
                    val dir = if (d > 1e-6f) v / d else Vec3(0f, 1f, 0f)
                    joints[i] = joints[i + 1] + dir * segLengths[i]
                }

                // Forward pass: root -> effector with per-joint cone angle clamping
                joints[0] = rootOrigin
                var prevDir: Vec3? = null
                for (i in 0 until n) {
                    val v = joints[i + 1] - joints[i]
                    val d = v.length()
                    var dir = if (d > 1e-6f) v / d else (prevDir ?: Vec3(0f, 1f, 0f))
                    if (prevDir != null) {
                        val dot = dir.dot(prevDir).coerceIn(-1f, 1f)
                        if (dot < coneCosLimit) {
                            // Clamp direction onto the cone boundary around prevDir
                            var perp = dir - prevDir * dot
                            if (perp.length() < 1e-5f) {
                                perp = Vec3(0f, 1f, 0f).cross(prevDir)
                                if (perp.length() < 1e-5f) perp = Vec3(1f, 0f, 0f).cross(prevDir)
                            }
                            perp = perp.normalized()
                            val sinCone = sqrt(max(0f, 1f - coneCosLimit * coneCosLimit))
                            dir = (prevDir * coneCosLimit + perp * sinCone).normalized()
                        }
                    }
                    joints[i + 1] = joints[i] + dir * segLengths[i]
                    prevDir = dir
                }
            }
        }

        // Convert solved joint positions back into sequential local Euler rotations
        val solvedMap = LinkedHashMap<String, Vec3>(n)
        var accQ = Quat.IDENTITY
        for (i in 0 until n) {
            val bone = chain[i]
            val restVec = if (i + 1 < n) chain[i + 1].localOffset else skeleton.boneTailLocalOffset(bone)
            val restDir = restVec.normalized()
            val desiredInParent = (joints[i + 1] - joints[i]).normalized()
            val desiredLocal = accQ.conjugate().rotateVec(desiredInParent).normalized()
            val qLocal = Quat.fromTo(restDir, desiredLocal)
            val rotDeg = quatToEulerDeg(qLocal)
            solvedMap[bone.id] = rotDeg
            accQ = (accQ * Quat.fromEulerDeg(rotDeg)).normalized()
        }

        val previewPose = currentPose.toMutableMap().apply { putAll(solvedMap) }
        val achievedLocal = skeleton.computeWorldJointPositions(previewPose)[chain.last().id]?.second ?: targetCharLocal
        val achievedWorld = Math3D.transformPoint(nodeWorldMatrix, achievedLocal)
        val err = (achievedWorld - targetWorld).length()

        return ChainIkSolveResult(
            chainName = chainName,
            solverType = "FABRIK",
            boneRotations = solvedMap,
            requestedTargetWorld = targetWorld,
            achievedTipWorld = achievedWorld,
            errorMeters = err,
            reachClamped = reachClamped
        )
    }

    private fun solveSingleBoneAim(
        skeleton: SkeletonData,
        nodeWorldMatrix: FloatArray,
        currentPose: Map<String, Vec3>,
        chainName: String,
        bone: BoneNode,
        targetWorld: Vec3
    ): ChainIkSolveResult {
        val invNodeMat = Math3D.invert(nodeWorldMatrix)
        val targetCharLocal = Math3D.transformPoint(invNodeMat, targetWorld)
        val boneWorlds = skeleton.computeBoneWorldMatrices(currentPose)
        val parentMat = bone.parentId?.let { boneWorlds[it] } ?: Math3D.identity()
        val invParentMat = Math3D.invert(parentMat)
        val targetInParent = Math3D.transformPoint(invParentMat, targetCharLocal)
        val desiredDir = (targetInParent - bone.localOffset).normalized()
        val restDir = skeleton.boneTailLocalOffset(bone).normalized()
        val rotDeg = quatToEulerDeg(Quat.fromTo(restDir, desiredDir))
        val solvedMap = linkedMapOf(bone.id to rotDeg)
        val previewPose = currentPose.toMutableMap().apply { putAll(solvedMap) }
        val achievedLocal = skeleton.computeWorldJointPositions(previewPose)[bone.id]?.second ?: targetCharLocal
        val achievedWorld = Math3D.transformPoint(nodeWorldMatrix, achievedLocal)
        return ChainIkSolveResult(
            chainName = chainName,
            solverType = "Single-Bone Aim",
            boneRotations = solvedMap,
            requestedTargetWorld = targetWorld,
            achievedTipWorld = achievedWorld,
            errorMeters = (achievedWorld - targetWorld).length(),
            reachClamped = false
        )
    }

    /**
     * Evaluates [node] at [frame], solves IK for [chainRaw], updates skeleton pose, and writes
     * clean `BONE_ROTATION` keyframes onto the scene timeline.
     */
    fun applySolveIkToScene(
        scene: SceneDocument,
        nodeId: String,
        chainRaw: String,
        targetWorld: Vec3,
        poleWorldDir: Vec3 = Vec3.ZERO,
        frame: Int = 0
    ): Pair<SceneDocument, ChainIkSolveResult?> {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return scene to null
        val skel = node.skeleton ?: return scene to null
        val safeFrame = frame.coerceIn(0, 18_000)

        val evaluated = AnimationEvaluator.evaluate(scene, safeFrame.toFloat())
        val nodeState = evaluated.nodeStates[node.id]
        val worldMat = nodeState?.worldMatrix ?: Math3D.createTrsMatrix(
            node.transform.position,
            node.transform.rotation,
            node.transform.scale
        )
        val currentPose = skel.bones.associate { b ->
            b.id to (nodeState?.boneRotations?.get(b.id) ?: b.poseRotation)
        }

        val result = solveChainIk(
            skeleton = skel,
            nodeWorldMatrix = worldMat,
            currentPose = currentPose,
            chainRaw = chainRaw,
            targetWorld = targetWorld,
            poleWorldDir = poleWorldDir
        ) ?: return scene to null

        val updatedNodes = scene.nodes.map { n ->
            if (n.id == node.id && n.skeleton != null) {
                val updatedBones = n.skeleton.bones.map { b ->
                    val newRot = result.boneRotations[b.id]
                    if (newRot != null) b.copy(poseRotation = newRot) else b
                }
                n.copy(skeleton = SkeletonData(updatedBones))
            } else {
                n
            }
        }

        val updatedKeyframes = scene.timeline.keyframes.toMutableList()
        for ((boneId, rotDeg) in result.boneRotations) {
            upsertBoneKeyframe(updatedKeyframes, node.id, boneId, safeFrame, rotDeg)
        }
        val newTotalFrames = max(scene.timeline.totalFrames, safeFrame)
        val updatedScene = scene.copy(
            nodes = updatedNodes,
            timeline = scene.timeline.copy(
                totalFrames = newTotalFrames,
                keyframes = updatedKeyframes
            ),
            updatedAt = System.currentTimeMillis()
        )
        return updatedScene to result
    }

    /**
     * Resolves a 3-bone quadruped / animal leg chain (`Bone0 -> Bone1 -> Bone2`) from [limbName].
     */
    fun resolveThreeBoneChain(skeleton: SkeletonData, limbName: String): List<BoneNode> {
        if (skeleton.bones.size < 3) return emptyList()
        val clean = limbName.trim().uppercase().replace(" ", "_").replace("-", "_")
        val byId = skeleton.bones.associateBy { it.id }

        fun pickTriple(vararg candidates: Triple<String, String, String>): List<BoneNode> {
            for ((a, b, c) in candidates) {
                val b0 = skeleton.findBone(a)
                val b1 = skeleton.findBone(b)
                val b2 = skeleton.findBone(c)
                if (b0 != null && b1 != null && b2 != null && b0.id != b1.id && b1.id != b2.id) {
                    return listOf(b0, b1, b2)
                }
            }
            return emptyList()
        }

        val named = when (clean) {
            "FL", "FL_LEG", "FRONT_LEFT", "FRONT_L", "L_FRONT" -> pickTriple(
                Triple("fl_upper", "fl_lower", "fl_foot"),
                Triple("mod_l_leg3_upper", "mod_l_leg3_mid", "mod_l_leg3_lower")
            )
            "FR", "FR_LEG", "FRONT_RIGHT", "FRONT_R", "R_FRONT" -> pickTriple(
                Triple("fr_upper", "fr_lower", "fr_foot"),
                Triple("mod_r_leg3_upper", "mod_r_leg3_mid", "mod_r_leg3_lower")
            )
            "BL", "BL_LEG", "BACK_LEFT", "HIND_LEFT", "L_HIND", "L_LEG", "L_LEG3", "LEFT_LEG" -> pickTriple(
                Triple("mod_l_leg3_upper", "mod_l_leg3_mid", "mod_l_leg3_lower"),
                Triple("bl_upper", "bl_lower", "bl_foot"),
                Triple("l_thigh", "l_shin", "l_foot")
            )
            "BR", "BR_LEG", "BACK_RIGHT", "HIND_RIGHT", "R_HIND", "R_LEG", "R_LEG3", "RIGHT_LEG" -> pickTriple(
                Triple("mod_r_leg3_upper", "mod_r_leg3_mid", "mod_r_leg3_lower"),
                Triple("br_upper", "br_lower", "br_foot"),
                Triple("r_thigh", "r_shin", "r_foot")
            )
            else -> emptyList()
        }
        if (named.size == 3) return named

        // Prefix or leaf-bone resolution for custom modular 3-bone legs (e.g., "mod_l_leg3", "L_Leg3B")
        val prefixMatched = skeleton.bones.filter { b ->
            b.id.contains(limbName.trim(), ignoreCase = true) || b.name.contains(limbName.trim(), ignoreCase = true)
        }
        if (prefixMatched.size >= 3) {
            val matchedIds = prefixMatched.map { it.id }.toSet()
            val root = prefixMatched.firstOrNull { it.parentId == null || it.parentId !in matchedIds } ?: prefixMatched.first()
            val ordered = ArrayList<BoneNode>(3)
            var cur: BoneNode? = root
            val seen = HashSet<String>()
            while (cur != null && ordered.size < 3 && seen.add(cur.id)) {
                ordered.add(cur)
                val cid = cur.id
                cur = prefixMatched.firstOrNull { it.parentId == cid && it.id !in seen }
            }
            if (ordered.size == 3) return ordered
        }

        // Leaf bone walk-up (2 ancestors)
        skeleton.findBone(limbName)?.let { leaf ->
            val mid = leaf.parentId?.let { byId[it] } ?: return@let
            val upper = mid.parentId?.let { byId[it] } ?: return@let
            return listOf(upper, mid, leaf)
        }

        // Fallback: first available 3-bone leg on the skeleton
        return pickTriple(
            Triple("mod_l_leg3_upper", "mod_l_leg3_mid", "mod_l_leg3_lower"),
            Triple("mod_r_leg3_upper", "mod_r_leg3_mid", "mod_r_leg3_lower"),
            Triple("bl_upper", "bl_lower", "bl_foot"),
            Triple("fl_upper", "fl_lower", "fl_foot"),
            Triple("l_thigh", "l_shin", "l_foot")
        )
    }

    /**
     * True Analytical 3-Bone Quadruped / Animal IK Solver (`Bone0 -> Bone1 -> Bone2 -> Tip`):
     * - Distributes compression cleanly between the upper (`Bone0`) and lower (`Bone1->Bone2`)
     *   hinge pair controlled by [influence] (`0.0..1.0`, default `0.75f`) so animal legs maintain
     *   natural thigh/hock parallelism during walk and run cycles.
     * - Enforces `0..150 deg` anatomical hinge limits, `99.5%` max reach clamp, `< 2 cm` end-effector
     *   precision for reachable targets, and strictly finite (zero NaN/Inf) Euler outputs.
     */
    fun solve3BoneIk(
        skeleton: SkeletonData,
        nodeWorldMatrix: FloatArray,
        currentPose: Map<String, Vec3>,
        limbName: String,
        targetWorld: Vec3,
        influence: Float = 0.75f,
        poleWorldDir: Vec3 = Vec3.ZERO
    ): ChainIkSolveResult? {
        val chain = resolveThreeBoneChain(skeleton, limbName)
        if (chain.size < 3) return null
        val b0 = chain[0]
        val b1 = chain[1]
        val b2 = chain[2]

        val inf = influence.coerceIn(0f, 1f)
        val maxAnimalHingeDeg = 150.0f
        val minInteriorRad = (180.0f - maxAnimalHingeDeg) * DEG_TO_RAD

        val invNodeMat = Math3D.invert(nodeWorldMatrix)
        val targetCharLocal = Math3D.transformPoint(invNodeMat, targetWorld)

        val boneWorlds = skeleton.computeBoneWorldMatrices(currentPose)
        val parentMat = b0.parentId?.let { boneWorlds[it] } ?: Math3D.identity()
        val invParentMat = Math3D.invert(parentMat)

        val targetInParent = Math3D.transformPoint(invParentMat, targetCharLocal)
        val rootPos = b0.localOffset
        val rootToTarget = targetInParent - rootPos

        val v0Rest = if (b1.localOffset.length() > 1e-4f) b1.localOffset else skeleton.boneTailLocalOffset(b0)
        val v1Rest = if (b2.localOffset.length() > 1e-4f) b2.localOffset else skeleton.boneTailLocalOffset(b1)
        val v2Rest = skeleton.boneTailLocalOffset(b2)

        val l0 = v0Rest.length().coerceAtLeast(0.05f)
        val l1 = v1Rest.length().coerceAtLeast(0.05f)
        val l2 = v2Rest.length().coerceAtLeast(0.05f)
        val totalLen = l0 + l1 + l2

        val maxReach = totalLen * REACH_CLAMP_RATIO
        val subMinHinge = sqrt(max(1e-5f, l1 * l1 + l2 * l2 - 2f * l1 * l2 * cos(minInteriorRad)))
        val subMinReach = max(abs(l1 - l2) + 0.01f, subMinHinge)
        val subMaxReach = (l1 + l2) * REACH_CLAMP_RATIO
        val minReach = max(0.04f, abs(l0 - subMaxReach) + 0.015f).coerceAtMost(maxReach - 0.01f)

        val rawDist = rootToTarget.length()
        val reachClamped = rawDist > maxReach || rawDist < minReach
        val targetDir = if (rawDist > 1e-5f) rootToTarget / rawDist else v0Rest.normalized()
        val clampedDist = rawDist.coerceIn(minReach, maxReach)
        val clampedTarget = rootPos + targetDir * clampedDist

        // Determine anatomical animal bend plane pole (front legs knee backward, hind legs stifle forward)
        val cleanLimb = limbName.uppercase()
        val isFrontLeg = cleanLimb.startsWith("FL") || cleanLimb.startsWith("FR") || cleanLimb.contains("FRONT")
        val poleInParent = if (poleWorldDir.length() > 1e-4f) {
            transformDirection(invParentMat, transformDirection(invNodeMat, poleWorldDir)).normalized()
        } else {
            val defaultCharPole = if (isFrontLeg) Vec3(0f, 0f, -1f) else Vec3(0f, 0f, 1f)
            transformDirection(invParentMat, defaultCharPole).normalized()
        }

        var bendDir = poleInParent - targetDir * poleInParent.dot(targetDir)
        if (bendDir.length() < 1e-4f) {
            val fb = if (abs(targetDir.z) < 0.9f) Vec3(0f, 0f, if (isFrontLeg) -1f else 1f) else Vec3(1f, 0f, 0f)
            bendDir = fb - targetDir * fb.dot(targetDir)
        }
        bendDir = bendDir.normalized()

        // Analytical 3-bone angle distribution:
        // Compression ratio controls how much Bone0 bends forward into the plane based on `influence`.
        val compression = (1f - clampedDist / maxReach).coerceIn(0f, 1f)
        val desiredTheta0 = (compression * (0.18f + 0.95f * inf) * (PI.toFloat() * 0.55f)).coerceIn(0f, 1.15f)

        // Exact triangle inequality bounds on theta0 so Joint1..clampedTarget lies strictly inside [subMinReach, subMaxReach]
        val cosMinTheta = ((l0 * l0 + clampedDist * clampedDist - subMaxReach * subMaxReach) / (2f * l0 * clampedDist)).coerceIn(-1f, 1f)
        val cosMaxTheta = ((l0 * l0 + clampedDist * clampedDist - subMinReach * subMinReach) / (2f * l0 * clampedDist)).coerceIn(-1f, 1f)
        // Note: smaller angle -> smaller d12; larger angle -> larger d12 (up to PI)
        val thetaLo = acos(cosMaxTheta)
        val thetaHi = acos(cosMinTheta)
        val minValidTheta = min(thetaLo, thetaHi)
        val maxValidTheta = max(thetaLo, thetaHi)
        val theta0 = desiredTheta0.coerceIn(minValidTheta, maxValidTheta)

        val dir0 = (targetDir * cos(theta0) + bendDir * sin(theta0)).normalized()
        val joint1 = rootPos + dir0 * l0

        // Solve exact analytical 2-bone triangle for (Bone1, Bone2) from joint1 -> clampedTarget
        // Opposite bend direction (-bendDir) creates the classic quadruped Z-fold (parallel thigh & lower leg)
        val j1ToTarget = clampedTarget - joint1
        val d12Raw = j1ToTarget.length()
        val d12 = d12Raw.coerceIn(subMinReach, subMaxReach)
        val subTargetDir = if (d12Raw > 1e-5f) j1ToTarget / d12Raw else targetDir
        val negBend = bendDir * -1f
        var subBendDir = negBend - subTargetDir * negBend.dot(subTargetDir)
        if (subBendDir.length() < 1e-4f) {
            subBendDir = bendDir - subTargetDir * bendDir.dot(subTargetDir)
        }
        subBendDir = subBendDir.normalized()

        val cosAlpha1 = ((l1 * l1 + d12 * d12 - l2 * l2) / (2f * l1 * d12)).coerceIn(-1f, 1f)
        val alpha1 = acos(cosAlpha1)
        val dir1 = (subTargetDir * cos(alpha1) + subBendDir * sin(alpha1)).normalized()
        val joint2 = joint1 + dir1 * l1
        val dir2 = (clampedTarget - joint2).normalized()

        // Measure hinge bend angles for reporting (strictly within 0..150 deg)
        val hinge1Deg = (acos(dir0.dot(dir1).coerceIn(-1f, 1f)) * RAD_TO_DEG).coerceIn(0f, maxAnimalHingeDeg)
        val hinge2Deg = (acos(dir1.dot(dir2).coerceIn(-1f, 1f)) * RAD_TO_DEG).coerceIn(0f, maxAnimalHingeDeg)
        val reportedHinge = max(hinge1Deg, hinge2Deg)

        // Sequential local Euler decomposition (compensating Euler quantization at each joint)
        val q0 = Quat.fromTo(v0Rest.normalized(), dir0)
        val rot0Deg = quatToEulerDeg(q0)
        val q0Exact = Quat.fromEulerDeg(rot0Deg)

        val dir1Local = q0Exact.conjugate().rotateVec(dir1).normalized()
        val q1 = Quat.fromTo(v1Rest.normalized(), dir1Local)
        val rot1Deg = quatToEulerDeg(q1)
        val q01Exact = (q0Exact * Quat.fromEulerDeg(rot1Deg)).normalized()

        val dir2Local = q01Exact.conjugate().rotateVec(dir2).normalized()
        val q2 = Quat.fromTo(v2Rest.normalized(), dir2Local)
        val rot2Deg = quatToEulerDeg(q2)

        val solvedMap = linkedMapOf(
            b0.id to rot0Deg,
            b1.id to rot1Deg,
            b2.id to rot2Deg
        )
        val previewPose = currentPose.toMutableMap().apply { putAll(solvedMap) }
        val achievedLocal = skeleton.computeWorldJointPositions(previewPose)[b2.id]?.second ?: targetCharLocal
        val achievedWorld = Math3D.transformPoint(nodeWorldMatrix, achievedLocal)
        val err = (achievedWorld - targetWorld).length()

        return ChainIkSolveResult(
            chainName = limbName,
            solverType = "3-Bone Quadruped Analytical",
            boneRotations = solvedMap,
            requestedTargetWorld = targetWorld,
            achievedTipWorld = achievedWorld,
            errorMeters = err,
            reachClamped = reachClamped,
            hingeAngleDeg = reportedHinge
        )
    }

    /**
     * Applies 3-Bone Quadruped/Animal IK to [nodeId] on [scene], bumps mesh version for immediate GPU DQS
     * redraw, and writes `BONE_ROTATION` keyframes when [frame] >= 0.
     */
    fun applySolve3BoneIkToScene(
        scene: SceneDocument,
        nodeId: String,
        limbName: String,
        targetWorld: Vec3,
        influence: Float = 0.75f,
        frame: Int = -1
    ): Pair<SceneDocument, ChainIkSolveResult?> {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return scene to null
        val skel = node.skeleton ?: return scene to null
        val evalFrame = if (frame >= 0) frame.coerceIn(0, 18_000).toFloat() else scene.timeline.currentFrame

        val evaluated = AnimationEvaluator.evaluate(scene, evalFrame)
        val nodeState = evaluated.nodeStates[node.id]
        val worldMat = nodeState?.worldMatrix ?: Math3D.createTrsMatrix(
            node.transform.position,
            node.transform.rotation,
            node.transform.scale
        )
        val currentPose = skel.bones.associate { b ->
            b.id to (nodeState?.boneRotations?.get(b.id) ?: b.poseRotation)
        }

        val result = solve3BoneIk(
            skeleton = skel,
            nodeWorldMatrix = worldMat,
            currentPose = currentPose,
            limbName = limbName,
            targetWorld = targetWorld,
            influence = influence
        ) ?: return scene to null

        val updatedNodes = scene.nodes.map { n ->
            if (n.id == node.id && n.skeleton != null) {
                val updatedBones = n.skeleton.bones.map { b ->
                    val newRot = result.boneRotations[b.id]
                    if (newRot != null) b.copy(poseRotation = newRot) else b
                }
                n.copy(
                    skeleton = SkeletonData(updatedBones),
                    threeBoneIkInfluence = influence.coerceIn(0f, 1f),
                    mesh = n.mesh?.bumpVersion()
                )
            } else n
        }

        val updatedKeyframes = scene.timeline.keyframes.toMutableList()
        var newTotalFrames = scene.timeline.totalFrames
        if (frame >= 0) {
            val safeFrame = frame.coerceIn(0, 18_000)
            for ((boneId, rotDeg) in result.boneRotations) {
                upsertBoneKeyframe(updatedKeyframes, node.id, boneId, safeFrame, rotDeg)
            }
            newTotalFrames = max(newTotalFrames, safeFrame)
        }

        val updatedScene = scene.copy(
            nodes = updatedNodes,
            timeline = scene.timeline.copy(
                totalFrames = newTotalFrames,
                keyframes = updatedKeyframes
            ),
            updatedAt = System.currentTimeMillis()
        )
        return updatedScene to result
    }

    /**
     * Computes the current world-space tip position of [chainRaw] on [node] at [frame].
     */
    fun getChainEffectorWorldPosition(
        scene: SceneDocument,
        node: SceneNode,
        chainRaw: String,
        frame: Float = scene.timeline.currentFrame
    ): Vec3? {
        val skel = node.skeleton ?: return null
        val chain = resolveBoneChain(skel, chainRaw)
        if (chain.isEmpty()) return null
        val evaluated = AnimationEvaluator.evaluate(scene, frame)
        val nodeState = evaluated.nodeStates[node.id]
        val worldMat = nodeState?.worldMatrix ?: Math3D.createTrsMatrix(
            node.transform.position,
            node.transform.rotation,
            node.transform.scale
        )
        val pose = skel.bones.associate { b ->
            b.id to (nodeState?.boneRotations?.get(b.id) ?: b.poseRotation)
        }
        val localTip = skel.computeWorldJointPositions(pose)[chain.last().id]?.second ?: return null
        return Math3D.transformPoint(worldMat, localTip)
    }

    internal fun upsertBoneKeyframe(
        keyframes: MutableList<Keyframe>,
        nodeId: String,
        boneId: String,
        frame: Int,
        rotDeg: Vec3,
        easing: EasingCurve = EasingCurve.EASE_IN_OUT
    ) {
        val idx = keyframes.indexOfFirst {
            it.targetNodeId == nodeId &&
                it.targetBoneId == boneId &&
                it.frame == frame &&
                it.property == KeyframeProperty.BONE_ROTATION
        }
        val kf = Keyframe(
            targetNodeId = nodeId,
            targetBoneId = boneId,
            frame = frame,
            property = KeyframeProperty.BONE_ROTATION,
            vec3Value = rotDeg,
            interpolation = InterpolationType.EASE_IN_OUT,
            easing = easing
        )
        if (idx >= 0) keyframes[idx] = kf else keyframes.add(kf)
    }

    private fun transformDirection(m: FloatArray, d: Vec3): Vec3 = Vec3(
        m[0] * d.x + m[4] * d.y + m[8] * d.z,
        m[1] * d.x + m[5] * d.y + m[9] * d.z,
        m[2] * d.x + m[6] * d.y + m[10] * d.z
    )

    private fun depthOf(bone: BoneNode, byId: Map<String, BoneNode>): Int {
        var depth = 0
        var cur: BoneNode? = bone
        val seen = HashSet<String>()
        while (cur?.parentId != null && seen.add(cur.id)) {
            depth++
            cur = byId[cur.parentId]
        }
        return depth
    }

    private fun cleanAngleDeg(deg: Float): Float {
        if (!deg.isFinite()) return 0f
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
