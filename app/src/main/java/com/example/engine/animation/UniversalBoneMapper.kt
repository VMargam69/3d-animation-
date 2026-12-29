package com.example.engine.animation

import com.example.engine.model.BoneNode
import com.example.engine.model.Math3D
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sin

/**
 * Universal Skeleton Bone Mapper & Unrigged Fallback Motion Resolver.
 *
 * Maps canonical DraftRig modular bone IDs:
 *   hips, spine, head,
 *   l_upper_arm, l_forearm, r_upper_arm, r_forearm,
 *   l_thigh, l_shin, r_thigh, r_shin
 *
 * onto ANY rigged character:
 * - DraftRig built-in archetypes (HUMANOID, BIRD, QUADRUPED, VEHICLE, FLOATING_SPIRIT, PROP_SHRINE)
 * - Mixamo rigs (mixamorig:Hips, mixamorig:LeftArm, mixamorig:RightForeArm, ...)
 * - Blender rigs (.L / .R, DEF-upper_arm.L, forearm.R, thigh.L, shin.R, ...)
 * - Unity Humanoid & Ready Player Me rigs (LeftUpperArm, RightLowerLeg, Spine1, ...)
 * - VRM rigs (J_Bip_C_Hips, J_Bip_L_UpperArm, J_Bip_R_LowerLeg, ...)
 * - Generic/unnamed imported rigs via automatic parent-child spatial hierarchy fallback
 *
 * All resolutions are cached per skeleton signature for zero per-frame regex/string overhead at 60 FPS.
 */
object UniversalBoneMapper {

    enum class RigArchetypeKind {
        HUMANOID,
        BIRD,
        QUADRUPED,
        VEHICLE,
        GENERIC_PROP
    }

    data class ResolvedBoneMap(
        val archetype: RigArchetypeKind,
        /** Maps canonical DraftRig bone ID -> actual target BoneNode.id in the character's SkeletonData. */
        val canonicalToTarget: Map<String, String>
    ) {
        fun resolveTarget(canonicalId: String): String? = canonicalToTarget[canonicalId]
    }

    data class UnriggedFallbackMotion(
        val positionDelta: Vec3,
        val rotationDeltaDeg: Vec3
    )

    private val cache = ConcurrentHashMap<String, ResolvedBoneMap>()

    fun clearCache() {
        cache.clear()
    }

    fun resolve(skeleton: SkeletonData): ResolvedBoneMap {
        val signature = buildSignature(skeleton)
        cache[signature]?.let { return it }

        val resolved = computeResolution(skeleton)
        if (cache.size > 128) cache.clear()
        cache[signature] = resolved
        return resolved
    }

    /**
     * Remaps canonical modular bone rotations (and optional hip delta) to the target skeleton's actual bone IDs.
     * Handles non-humanoid built-in archetypes (BIRD wings, QUADRUPED 4 legs, VEHICLE chassis/wheels)
     * as well as Mixamo, Blender, Unity, Ready Player Me, and VRM external rigs.
     */
    fun remapBoneRotations(
        skeleton: SkeletonData,
        canonicalRotations: Map<String, Vec3>
    ): Map<String, Vec3> {
        if (canonicalRotations.isEmpty() || skeleton.bones.isEmpty()) return emptyMap()
        val mapping = resolve(skeleton)
        val out = LinkedHashMap<String, Vec3>(canonicalRotations.size)

        when (mapping.archetype) {
            RigArchetypeKind.BIRD -> {
                // Map arm swings into lively wing flaps (Z roll + X pitch) and head/body cleanly
                canonicalRotations["hips"]?.let { rot ->
                    mapping.resolveTarget("hips")?.let { out[it] = rot * 0.65f }
                }
                canonicalRotations["head"]?.let { rot ->
                    mapping.resolveTarget("head")?.let { out[it] = rot }
                }
                val lArm = canonicalRotations["l_upper_arm"]
                val rArm = canonicalRotations["r_upper_arm"]
                val wingEnergy = ((lArm?.x ?: 0f) + (rArm?.x ?: 0f)) * 0.25f
                if (lArm != null) {
                    mapping.resolveTarget("l_upper_arm")?.let {
                        out[it] = Vec3(lArm.x * 0.35f, lArm.y * 0.4f, (-lArm.z * 0.55f + wingEnergy).coerceIn(-65f, 65f))
                    }
                }
                if (rArm != null) {
                    mapping.resolveTarget("r_upper_arm")?.let {
                        out[it] = Vec3(rArm.x * 0.35f, rArm.y * 0.4f, (-rArm.z * 0.55f - wingEnergy).coerceIn(-65f, 65f))
                    }
                }
            }

            RigArchetypeKind.QUADRUPED -> {
                // Map torso/head + alternate front/back legs naturally for quadruped walk/jump/sit
                canonicalRotations["hips"]?.let { rot ->
                    mapping.resolveTarget("hips")?.let { out[it] = rot * 0.7f }
                }
                canonicalRotations["head"]?.let { rot ->
                    mapping.resolveTarget("head")?.let { out[it] = rot * 0.85f }
                }
                val lThigh = canonicalRotations["l_thigh"]
                val rThigh = canonicalRotations["r_thigh"]
                if (lThigh != null) {
                    val swingX = (lThigh.x * 0.75f).coerceIn(-68f, 68f)
                    val splayZ = (lThigh.z * 0.35f).coerceIn(-28f, 28f)
                    mapping.resolveTarget("l_thigh")?.let { out[it] = Vec3(swingX, 0f, splayZ) }
                    // Back-right leg moves in sync with front-left in natural quadruped gait
                    mapping.resolveTarget("r_shin")?.let { out[it] = Vec3(swingX, 0f, -splayZ) }
                }
                if (rThigh != null) {
                    val swingX = (rThigh.x * 0.75f).coerceIn(-68f, 68f)
                    val splayZ = (rThigh.z * 0.35f).coerceIn(-28f, 28f)
                    mapping.resolveTarget("r_thigh")?.let { out[it] = Vec3(swingX, 0f, splayZ) }
                    mapping.resolveTarget("l_shin")?.let { out[it] = Vec3(swingX, 0f, -splayZ) }
                }
            }

            RigArchetypeKind.VEHICLE -> {
                val hips = canonicalRotations["hips"] ?: Vec3.ZERO
                val spine = canonicalRotations["spine"] ?: Vec3.ZERO
                mapping.resolveTarget("hips")?.let {
                    out[it] = Vec3((hips.x + spine.x) * 0.25f, (hips.y + spine.y) * 0.25f, (hips.z + spine.z) * 0.35f)
                }
                val wheelSpin = ((canonicalRotations["l_thigh"]?.x ?: 0f) - (canonicalRotations["r_thigh"]?.x ?: 0f)) * 1.4f
                if (abs(wheelSpin) > 0.01f) {
                    mapping.resolveTarget("l_thigh")?.let { out[it] = Vec3(wheelSpin, 0f, 0f) }
                    mapping.resolveTarget("r_thigh")?.let { out[it] = Vec3(wheelSpin, 0f, 0f) }
                }
            }

            RigArchetypeKind.HUMANOID,
            RigArchetypeKind.GENERIC_PROP -> {
                val isHumanoid = mapping.archetype == RigArchetypeKind.HUMANOID
                val hasArmInputs = isHumanoid && (
                    canonicalRotations.containsKey("l_upper_arm") ||
                        canonicalRotations.containsKey("r_upper_arm")
                    )
                val restJoints = if (hasArmInputs) skeleton.computeWorldJointPositions(emptyMap()) else emptyMap()
                val bonesById = if (hasArmInputs) skeleton.bones.associateBy { it.id } else emptyMap()

                for ((canonicalId, rot) in canonicalRotations) {
                    val targetId = mapping.resolveTarget(canonicalId) ?: continue
                    val prev = out[targetId]
                    var combined = if (prev != null) prev + rot * 0.5f else rot

                    if (isHumanoid && (canonicalId == "l_upper_arm" || canonicalId == "r_upper_arm")) {
                        val bone = bonesById[targetId]
                        if (bone != null) {
                            val adductionZ = computeArmRestAdductionDeg(skeleton, bone, restJoints)
                            if (abs(adductionZ) > 0.01f) {
                                val intentScale = (1f - ((abs(rot.z) - 45f) / 45f).coerceIn(0f, 1f)) *
                                    (1f - ((-rot.x - 70f) / 50f).coerceIn(0f, 1f))
                                combined = combined.copy(z = combined.z + adductionZ * intentScale)
                            }
                        }
                    }

                    var clamped = ModularActionEngine.clampAnatomicalBoneRotation(canonicalId, combined)
                    if (isHumanoid && canonicalId == "hips" && abs(rot.z) < 18f) {
                        clamped = clamped.copy(z = clamped.z.coerceIn(-8f, 8f))
                    }
                    out[targetId] = clamped
                }
            }
        }
        // Final finite-value guard across all archetypes
        for ((k, v) in out) {
            if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite()) {
                out[k] = Vec3(
                    if (v.x.isFinite()) v.x else 0f,
                    if (v.y.isFinite()) v.y else 0f,
                    if (v.z.isFinite()) v.z else 0f
                )
            }
        }
        return out
    }

    /**
     * Computes a sign-verified Z-rotation adduction offset (in degrees) that lowers an A-pose or
     * T-pose upper arm down toward the torso (-Y) under the exact [Math3D.createTrsMatrix]
     * rotation convention used by skeletal skinning.
     */
    internal fun computeArmRestAdductionDeg(
        skeleton: SkeletonData,
        upperArmBone: BoneNode,
        restJoints: Map<String, Pair<Vec3, Vec3>> = skeleton.computeWorldJointPositions(emptyMap())
    ): Float {
        val head = restJoints[upperArmBone.id]?.first ?: return 0f
        val childBone = skeleton.bones.firstOrNull { it.parentId == upperArmBone.id }
        val d = if (childBone != null) {
            val childHead = restJoints[childBone.id]?.first
            if (childHead != null) childHead - head else skeleton.boneTailLocalOffset(upperArmBone)
        } else {
            skeleton.boneTailLocalOffset(upperArmBone)
        }
        if (d.length() < 1e-4f || !d.x.isFinite() || !d.y.isFinite() || !d.z.isFinite()) return 0f

        val horiz = abs(d.x)
        val down = -d.y
        val restAngleFromDownDeg = Math.toDegrees(atan2(horiz.toDouble(), max(1e-4, down.toDouble()))).toFloat()
        if (restAngleFromDownDeg <= 18f) return 0f

        val neededDropDeg = (restAngleFromDownDeg - 12f).coerceIn(0f, 75f)
        val mPos = Math3D.createTrsMatrix(Vec3.ZERO, Vec3(0f, 0f, neededDropDeg), Vec3.ONE)
        val mNeg = Math3D.createTrsMatrix(Vec3.ZERO, Vec3(0f, 0f, -neededDropDeg), Vec3.ONE)
        val yPos = Math3D.transformPoint(mPos, d).y
        val yNeg = Math3D.transformPoint(mNeg, d).y
        return if (yPos <= yNeg) neededDropDeg else -neededDropDeg
    }

    /**
     * Graceful procedural root-transform fallback motion for unrigged static imported meshes (OBJ/STL/PLY)
     * when a Modular Control clip is applied. Guarantees smooth, seamless loop motion without requiring bones.
     */
    fun evaluateUnriggedFallbackMotion(
        selection: ModularControlSelection,
        phase: Float,
        timeSec: Float
    ): UnriggedFallbackMotion {
        val normPhase = ((phase % 1f) + 1f) % 1f
        val eval = ModularActionEngine.evaluate(selection, normPhase, timeSec)
        val intensity = selection.intensity.coerceIn(0.5f, 1.5f)
        val tau = (2.0 * PI).toFloat()

        val headRot = eval.boneRotations["head"] ?: Vec3.ZERO
        val spineRot = eval.boneRotations["spine"] ?: Vec3.ZERO
        val hipsRot = eval.boneRotations["hips"] ?: Vec3.ZERO
        val lArmRot = eval.boneRotations["l_upper_arm"] ?: Vec3.ZERO
        val rArmRot = eval.boneRotations["r_upper_arm"] ?: Vec3.ZERO

        val idleBob = if (eval.hipDelta == Vec3.ZERO) sin(normPhase * tau) * 0.02f * intensity else 0f
        val posDelta = Vec3(
            x = eval.hipDelta.x,
            y = eval.hipDelta.y + idleBob,
            z = eval.hipDelta.z
        )
        val armTiltZ = ((lArmRot.x - rArmRot.x) * 0.08f).coerceIn(-10f, 10f)
        val rotDelta = Vec3(
            x = (hipsRot.x * 0.45f + spineRot.x * 0.35f + headRot.x * 0.28f).coerceIn(-25f, 25f),
            y = (hipsRot.y * 0.50f + spineRot.y * 0.40f + headRot.y * 0.32f).coerceIn(-35f, 35f),
            z = (hipsRot.z * 0.45f + spineRot.z * 0.30f + headRot.z * 0.25f + armTiltZ).coerceIn(-22f, 22f)
        )
        return UnriggedFallbackMotion(posDelta, rotDelta)
    }

    private fun buildSignature(skeleton: SkeletonData): String =
        skeleton.bones.joinToString("|") { "${it.id}:${it.name}:${it.parentId.orEmpty()}" }

    private fun computeResolution(skeleton: SkeletonData): ResolvedBoneMap {
        val bones = skeleton.bones
        if (bones.isEmpty()) return ResolvedBoneMap(RigArchetypeKind.GENERIC_PROP, emptyMap())

        val map = LinkedHashMap<String, String>()
        val byId = bones.associateBy { it.id }

        // 1. Detect DraftRig built-in archetypes directly by canonical bone names/IDs
        val lowerNames = bones.map { it.name.lowercase() }
        val archetype = when {
            lowerNames.any { it.contains("wing") } -> RigArchetypeKind.BIRD
            lowerNames.any { it.contains("chassis") || it.contains("wheel") } -> RigArchetypeKind.VEHICLE
            lowerNames.any { it.contains("front left leg") || it.contains("back left leg") } -> RigArchetypeKind.QUADRUPED
            bones.size >= 7 -> RigArchetypeKind.HUMANOID
            else -> RigArchetypeKind.GENERIC_PROP
        }

        // Exact canonical ID pass first (O(N), handles all DraftRig built-ins immediately)
        for (canonical in CANONICAL_BONES) {
            if (byId.containsKey(canonical)) {
                map[canonical] = canonical
            }
        }
        if (map.size >= 11 || archetype != RigArchetypeKind.HUMANOID) {
            // Ensure root fallback for single-bone props/spirits
            if (!map.containsKey("hips")) {
                val root = bones.firstOrNull { it.parentId == null } ?: bones.first()
                map["hips"] = root.id
            }
            return ResolvedBoneMap(archetype, map)
        }

        // 2. Fuzzy case-insensitive name matching for Mixamo, Blender (.L/.R), Unity, Ready Player Me, VRM
        val usedTargets = HashSet<String>(map.values)
        for (bone in bones) {
            if (bone.id in usedTargets) continue
            val token = normalizeBoneToken("${bone.name} ${bone.id}")
            val matched = matchCanonicalFromToken(token)
            if (matched != null && !map.containsKey(matched)) {
                map[matched] = bone.id
                usedTargets.add(bone.id)
            }
        }

        // 3. Structural parent-child & spatial offset fallback for unnamed / custom rigs (Bone_0, Joint_1...)
        if (!map.containsKey("hips")) {
            val root = bones.firstOrNull { it.parentId == null } ?: bones.first()
            map["hips"] = root.id
            usedTargets.add(root.id)
        }

        if (map.size < 6 && bones.size >= 4) {
            applyHierarchySpatialFallback(bones, map, usedTargets)
        }

        return ResolvedBoneMap(archetype, map)
    }

    private fun normalizeBoneToken(raw: String): String {
        val cleaned = raw
            .replace("mixamorig:", " ", ignoreCase = true)
            .replace("mixamorig", " ", ignoreCase = true)
            .replace("j_bip_", " ", ignoreCase = true)
            .replace("def-", " ", ignoreCase = true)
            .replace("def_", " ", ignoreCase = true)
            .replace("org-", " ", ignoreCase = true)
            .replace("mch-", " ", ignoreCase = true)
            .replace("bip01", " ", ignoreCase = true)
            .replace("bip001", " ", ignoreCase = true)
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .lowercase()
            .replace(Regex("[._:/\\-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return " $cleaned "
    }

    private fun detectSide(token: String): Char? {
        val hasLeft = token.contains(" left ") || token.contains(" l ") ||
            token.contains(" lft ") || token.startsWith(" l ")
        val hasRight = token.contains(" right ") || token.contains(" r ") ||
            token.contains(" rgt ") || token.startsWith(" r ")
        return when {
            hasLeft && !hasRight -> 'L'
            hasRight && !hasLeft -> 'R'
            else -> null
        }
    }

    private fun matchCanonicalFromToken(token: String): String? {
        val side = detectSide(token)

        // Exclude finger/toe/eye/jaw leaf bones so they never steal arm/leg/head slots
        if (token.contains(" finger ") || token.contains(" thumb ") || token.contains(" index ") ||
            token.contains(" middle ") || token.contains(" ring ") || token.contains(" pinky ") ||
            token.contains(" toe ") || token.contains(" eye ") || token.contains(" jaw ") ||
            token.contains(" hair ") || token.contains(" cloth ") || token.contains(" twist ") ||
            token.contains(" end ") || token.contains(" tip ") || token.contains(" top ")
        ) {
            return null
        }

        // Torso / Root / Head
        if (side == null) {
            if (token.contains(" hips ") || token.contains(" pelvis ") || token.contains(" root ")) return "hips"
            if (token.contains(" head ") || token.contains(" skull ") || token.contains(" cranium ")) return "head"
            if (token.contains(" chest ") || token.contains(" upper chest ") || token.contains(" upperchest ") ||
                token.contains(" spine 2 ") || token.contains(" spine2 ") || token.contains(" spine 1 ") ||
                token.contains(" spine1 ") || token.contains(" spine ") || token.contains(" torso ")
            ) return "spine"
        }

        // Upper limb (Forearm / Lower Arm before Upper Arm so "forearm" doesn't match "arm")
        if (side != null) {
            val prefix = if (side == 'L') "l_" else "r_"
            val isForearm = token.contains(" forearm ") || token.contains(" fore arm ") ||
                token.contains(" lower arm ") || token.contains(" lowerarm ") || token.contains(" elbow ")
            if (isForearm) return "${prefix}forearm"

            val isUpperArm = (token.contains(" upper arm ") || token.contains(" upperarm ") ||
                token.contains(" up arm ") || token.contains(" arm ") || token.contains(" humerus ")) &&
                !token.contains(" shoulder ") && !token.contains(" clavicle ") && !token.contains(" hand ") &&
                !token.contains(" wrist ")
            if (isUpperArm) return "${prefix}upper_arm"

            // Lower limb (Shin / Lower Leg before Thigh / Leg)
            val isShin = token.contains(" shin ") || token.contains(" lower leg ") || token.contains(" lowerleg ") ||
                token.contains(" calf ") || token.contains(" knee ") ||
                (token.contains(" leg ") && !token.contains(" up ") && !token.contains(" upper ") && !token.contains(" thigh "))
            if (isShin) return "${prefix}shin"

            val isThigh = token.contains(" thigh ") || token.contains(" up leg ") || token.contains(" upleg ") ||
                token.contains(" upper leg ") || token.contains(" upperleg ") || token.contains(" femur ")
            if (isThigh) return "${prefix}thigh"
        }
        return null
    }

    private fun applyHierarchySpatialFallback(
        bones: List<BoneNode>,
        map: MutableMap<String, String>,
        usedTargets: MutableSet<String>
    ) {
        val childrenOf = bones.groupBy { it.parentId }
        val worldPos = HashMap<String, Vec3>()
        val byId = bones.associateBy { it.id }

        fun posOf(b: BoneNode, depth: Int = 0): Vec3 {
            worldPos[b.id]?.let { return it }
            if (depth > 32) return b.localOffset
            val parent = b.parentId?.let { byId[it] }
            val p = if (parent != null && parent.id != b.id) posOf(parent, depth + 1) + b.localOffset else b.localOffset
            worldPos[b.id] = p
            return p
        }
        bones.forEach { posOf(it) }

        val hipsId = map["hips"] ?: return
        val hipsY = worldPos[hipsId]?.y ?: 0f

        val remaining = bones.filter { it.id !in usedTargets }
        if (!map.containsKey("head")) {
            val highest = remaining.maxByOrNull { worldPos[it.id]?.y ?: Float.NEGATIVE_INFINITY }
            if (highest != null && (worldPos[highest.id]?.y ?: 0f) > hipsY + 0.15f) {
                map["head"] = highest.id
                usedTargets.add(highest.id)
            }
        }
        if (!map.containsKey("spine")) {
            val mid = bones.firstOrNull { it.id !in usedTargets && it.parentId == hipsId && abs(it.localOffset.x) < 0.08f && it.localOffset.y > 0.05f }
            if (mid != null) {
                map["spine"] = mid.id
                usedTargets.add(mid.id)
            }
        }
        // Left & right arms (above hipsY, significant +/-X offset)
        val upperCandidates = bones.filter { it.id !in usedTargets && (worldPos[it.id]?.y ?: 0f) > hipsY + 0.05f }
        if (!map.containsKey("l_upper_arm")) {
            upperCandidates.filter { (worldPos[it.id]?.x ?: 0f) < -0.10f }.minByOrNull { worldPos[it.id]?.x ?: 0f }?.let { b ->
                map["l_upper_arm"] = b.id
                usedTargets.add(b.id)
                childrenOf[b.id]?.firstOrNull { it.id !in usedTargets }?.let { child ->
                    map["l_forearm"] = child.id
                    usedTargets.add(child.id)
                }
            }
        }
        if (!map.containsKey("r_upper_arm")) {
            upperCandidates.filter { (worldPos[it.id]?.x ?: 0f) > 0.10f }.maxByOrNull { worldPos[it.id]?.x ?: 0f }?.let { b ->
                map["r_upper_arm"] = b.id
                usedTargets.add(b.id)
                childrenOf[b.id]?.firstOrNull { it.id !in usedTargets }?.let { child ->
                    map["r_forearm"] = child.id
                    usedTargets.add(child.id)
                }
            }
        }
        // Left & right legs (at or below hipsY, +/-X offset)
        val lowerCandidates = bones.filter { it.id !in usedTargets && (worldPos[it.id]?.y ?: 0f) <= hipsY + 0.05f }
        if (!map.containsKey("l_thigh")) {
            lowerCandidates.filter { (worldPos[it.id]?.x ?: 0f) < -0.05f }.maxByOrNull { worldPos[it.id]?.y ?: Float.NEGATIVE_INFINITY }?.let { b ->
                map["l_thigh"] = b.id
                usedTargets.add(b.id)
                childrenOf[b.id]?.firstOrNull { it.id !in usedTargets }?.let { child ->
                    map["l_shin"] = child.id
                    usedTargets.add(child.id)
                }
            }
        }
        if (!map.containsKey("r_thigh")) {
            lowerCandidates.filter { (worldPos[it.id]?.x ?: 0f) > 0.05f }.maxByOrNull { worldPos[it.id]?.y ?: Float.NEGATIVE_INFINITY }?.let { b ->
                map["r_thigh"] = b.id
                usedTargets.add(b.id)
                childrenOf[b.id]?.firstOrNull { it.id !in usedTargets }?.let { child ->
                    map["r_shin"] = child.id
                    usedTargets.add(child.id)
                }
            }
        }
    }

    private val CANONICAL_BONES = listOf(
        "hips", "spine", "head",
        "l_upper_arm", "l_forearm", "r_upper_arm", "r_forearm",
        "l_thigh", "l_shin", "r_thigh", "r_shin"
    )
}
