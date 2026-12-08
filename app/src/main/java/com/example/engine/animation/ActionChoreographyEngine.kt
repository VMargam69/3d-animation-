package com.example.engine.animation

import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

enum class InteractionAction(val label: String) {
    WALK_SIT("Walk & Sit"),
    PICK_UP("Pick Up"),
    JUMP_OVER("Jump Over"),
    CROUCH("Crouch");

    companion object {
        fun fromString(raw: String?): InteractionAction {
            val norm = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return WALK_SIT
            return entries.firstOrNull { it.name == norm } ?: when {
                norm.contains("SIT") || norm.contains("CHAIR") -> WALK_SIT
                norm.contains("PICK") || norm.contains("GRAB") || norm.contains("HOLD") -> PICK_UP
                norm.contains("JUMP") || norm.contains("VAULT") || norm.contains("LEAP") -> JUMP_OVER
                norm.contains("CROUCH") || norm.contains("DUCK") || norm.contains("KNEEL") -> CROUCH
                else -> WALK_SIT
            }
        }
    }
}

enum class DuelStyle(val label: String) {
    SINGLE_SWORD("Single Sword"),
    DUAL_SWORD("Dual Sword"),
    PARRY("Parry");

    companion object {
        fun fromString(raw: String?): DuelStyle {
            val norm = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return SINGLE_SWORD
            return entries.firstOrNull { it.name == norm } ?: when {
                norm.contains("DUAL") || norm.contains("DOUBLE") || norm.contains("TWO") -> DUAL_SWORD
                norm.contains("PARRY") || norm.contains("BLOCK") || norm.contains("COUNTER") -> PARRY
                else -> SINGLE_SWORD
            }
        }
    }
}

data class ChoreographyResult(
    val updatedNodes: Map<String, SceneNode>,
    val keyframes: List<Keyframe>,
    val endFrame: Int,
    val clashFrame: Int = -1,
    val summary: String
)

/**
 * Phase 4C: Procedural Smart Object Interactions, Action Duel & Crowd Choreography Engine.
 *
 * - 100% offline, deterministic, NaN-free skeletal & root choreography.
 * - Integrates seamlessly with Phase 4A Bone Socket Attachment (`PICK_UP`) and
 *   Phase 3 Terrain Height Sampling (`WALK_SIT`, `JUMP_OVER`, `choreographDuel`, `choreographCrowdSurround`).
 */
object ActionChoreographyEngine {

    private data class WorldPropBounds(
        val center: Vec3,
        val minY: Float,
        val topY: Float,
        val height: Float,
        val radiusXZ: Float
    )

    // =========================================================================
    // 1. SMART OBJECT INTERACTIONS (WALK_SIT, PICK_UP, JUMP_OVER, CROUCH)
    // =========================================================================

    fun choreographInteraction(
        character: SceneNode,
        prop: SceneNode?,
        action: InteractionAction,
        startFrame: Int,
        scene: SceneDocument,
        fps: Int = 24
    ): ChoreographyResult {
        val f0 = startFrame.coerceAtLeast(0)
        return when (action) {
            InteractionAction.WALK_SIT -> buildWalkSit(character, prop, f0, scene, fps)
            InteractionAction.PICK_UP -> buildPickUp(character, prop, f0, scene, fps)
            InteractionAction.JUMP_OVER -> buildJumpOver(character, prop, f0, scene, fps)
            InteractionAction.CROUCH -> buildCrouch(character, f0, scene)
        }
    }

    private fun buildWalkSit(
        character: SceneNode,
        prop: SceneNode?,
        f0: Int,
        scene: SceneDocument,
        fps: Int
    ): ChoreographyResult {
        val kfs = mutableListOf<Keyframe>()
        val basePos = character.transform.position
        val baseRot = character.transform.rotation

        if (prop == null || prop.id == character.id) {
            // Sit in place at current location
            val seatY = basePos.y - 0.34f
            emitPoseSnapshot(kfs, character, f0, basePos, baseRot, emptyMap())
            emitPoseSnapshot(
                kfs, character, f0 + 14,
                Vec3(basePos.x, seatY, basePos.z), baseRot,
                seatedBonePose()
            )
            emitPoseSnapshot(
                kfs, character, f0 + 44,
                Vec3(basePos.x, seatY, basePos.z), baseRot,
                seatedBonePose()
            )
            return ChoreographyResult(
                updatedNodes = emptyMap(),
                keyframes = kfs,
                endFrame = f0 + 44,
                summary = "${character.name} sat down in place (f$f0..f${f0 + 44})"
            )
        }

        val bounds = computeWorldBounds(prop)
        val dxToChar = basePos.x - bounds.center.x
        val dzToChar = basePos.z - bounds.center.z
        val dist = hypot(dxToChar.toDouble(), dzToChar.toDouble()).toFloat()
        val (dirX, dirZ) = if (dist > 0.05f) {
            (dxToChar / dist) to (dzToChar / dist)
        } else {
            0f to 1f
        }

        val standOffset = bounds.radiusXZ + 0.42f
        val approachX = bounds.center.x + dirX * standOffset
        val approachZ = bounds.center.z + dirZ * standOffset

        val walkSpan = ((dist * 14f).toInt()).coerceIn(18, 54)
        val fWalkEnd = f0 + walkSpan
        val walkRes = ActionLocomotionEngine.generateWalkToTarget(
            node = character,
            targetX = approachX,
            targetZ = approachZ,
            style = LocomotionStyle.NORMAL,
            startFrame = f0,
            endFrame = fWalkEnd,
            scene = scene,
            fps = fps
        )
        kfs += walkRes.keyframes

        // Turn smoothly to face outward away from the seat
        val faceOutYaw = yawTowards(dirX, dirZ)
        val turnYaw = walkRes.targetYawDeg + shortestAngleDeltaDeg(walkRes.targetYawDeg, faceOutYaw)
        val fTurnEnd = fWalkEnd + 10
        val approachPos = Vec3(approachX, walkRes.arrivedY, approachZ)
        emitPoseSnapshot(kfs, character, fTurnEnd, approachPos, Vec3(baseRot.x, turnYaw, baseRot.z), emptyMap())

        // Lower pelvis cleanly to match prop seat height
        val groundY = walkRes.arrivedY
        val standingHipH = estimateStandingHipHeight(character)
        val propSeatAboveGround = (bounds.topY - bounds.minY).coerceIn(0.25f, 1.15f)
        val hipDrop = (standingHipH - propSeatAboveGround).coerceIn(0.12f, 0.58f)
        val seatedY = groundY - hipDrop

        val seatCenterX = bounds.center.x + dirX * (bounds.radiusXZ * 0.25f)
        val seatCenterZ = bounds.center.z + dirZ * (bounds.radiusXZ * 0.25f)
        val seatedPos = Vec3(seatCenterX, seatedY, seatCenterZ)
        val seatedRot = Vec3(baseRot.x, turnYaw, baseRot.z)

        val fSitLand = fTurnEnd + 12
        val fSitHold = fSitLand + 28
        emitPoseSnapshot(kfs, character, fSitLand, seatedPos, seatedRot, seatedBonePose())
        emitPoseSnapshot(kfs, character, fSitHold, seatedPos, seatedRot, seatedBonePose())

        return ChoreographyResult(
            updatedNodes = emptyMap(),
            keyframes = kfs,
            endFrame = fSitHold,
            summary = "${character.name} walked & sat on ${prop.name} (f$f0..f$fSitHold)"
        )
    }

    private fun buildPickUp(
        character: SceneNode,
        prop: SceneNode?,
        f0: Int,
        scene: SceneDocument,
        fps: Int
    ): ChoreographyResult {
        val kfs = mutableListOf<Keyframe>()
        val basePos = character.transform.position
        val baseRot = character.transform.rotation

        if (prop == null || prop.id == character.id) {
            emitPoseSnapshot(kfs, character, f0, basePos, baseRot, emptyMap())
            emitPoseSnapshot(kfs, character, f0 + 12, Vec3(basePos.x, basePos.y - 0.30f, basePos.z), baseRot, reachDownPose())
            emitPoseSnapshot(kfs, character, f0 + 26, basePos, baseRot, holdCarryPose())
            return ChoreographyResult(
                updatedNodes = emptyMap(),
                keyframes = kfs,
                endFrame = f0 + 26,
                summary = "${character.name} performed pickup motion (f$f0..f${f0 + 26})"
            )
        }

        val bounds = computeWorldBounds(prop)
        val dxToChar = basePos.x - bounds.center.x
        val dzToChar = basePos.z - bounds.center.z
        val dist = hypot(dxToChar.toDouble(), dzToChar.toDouble()).toFloat()
        val (dirX, dirZ) = if (dist > 0.05f) (dxToChar / dist) to (dzToChar / dist) else 0f to 1f

        val standOffset = bounds.radiusXZ + 0.48f
        val approachX = bounds.center.x + dirX * standOffset
        val approachZ = bounds.center.z + dirZ * standOffset

        val walkSpan = if (dist > standOffset + 0.15f) ((dist * 14f).toInt()).coerceIn(14, 48) else 8
        val fWalkEnd = f0 + walkSpan
        val walkRes = ActionLocomotionEngine.generateWalkToTarget(
            node = character,
            targetX = approachX,
            targetZ = approachZ,
            style = LocomotionStyle.NORMAL,
            startFrame = f0,
            endFrame = fWalkEnd,
            scene = scene,
            fps = fps
        )
        kfs += walkRes.keyframes

        val facePropYaw = yawTowards(bounds.center.x - approachX, bounds.center.z - approachZ)
        val alignedYaw = walkRes.targetYawDeg + shortestAngleDeltaDeg(walkRes.targetYawDeg, facePropYaw)
        val standPos = Vec3(approachX, walkRes.arrivedY, approachZ)
        val standRot = Vec3(baseRot.x, alignedYaw, baseRot.z)

        // Crouch & reach right hand down to grab prop
        val fReach = fWalkEnd + 12
        val crouchDrop = if (bounds.topY < walkRes.arrivedY + 0.7f) 0.32f else 0.14f
        emitPoseSnapshot(
            kfs, character, fReach,
            Vec3(standPos.x, standPos.y - crouchDrop, standPos.z),
            standRot,
            reachDownPose()
        )

        // Stand back up holding prop via Phase 4A Bone Socket Attachment
        val fStand = fReach + 14
        val fHold = fStand + 16
        emitPoseSnapshot(kfs, character, fStand, standPos, standRot, holdCarryPose())
        emitPoseSnapshot(kfs, character, fHold, standPos, standRot, holdCarryPose())

        val rightHandBone = resolveRightHandBoneName(character.skeleton)
        val attachedProp = prop.copy(
            attachedToNodeId = character.id,
            attachedBoneName = rightHandBone,
            socketOffsetPos = Vec3(0f, 0.08f, 0.14f),
            socketOffsetRot = Vec3.ZERO
        )

        return ChoreographyResult(
            updatedNodes = mapOf(attachedProp.id to attachedProp),
            keyframes = kfs,
            endFrame = fHold,
            summary = "${character.name} picked up ${prop.name} -> socket $rightHandBone (f$f0..f$fHold)"
        )
    }

    private fun buildJumpOver(
        character: SceneNode,
        prop: SceneNode?,
        f0: Int,
        scene: SceneDocument,
        fps: Int
    ): ChoreographyResult {
        val kfs = mutableListOf<Keyframe>()
        val basePos = character.transform.position
        val baseRot = character.transform.rotation

        val hasProp = prop != null && prop.id != character.id
        val bounds = if (hasProp) computeWorldBounds(prop) else null
        val (dirX, dirZ, launchX, launchZ, landX, landZ, obstacleTopY) = if (bounds != null) {
            val dx = bounds.center.x - basePos.x
            val dz = bounds.center.z - basePos.z
            val d = hypot(dx.toDouble(), dz.toDouble()).toFloat()
            val (ux, uz) = if (d > 0.05f) (dx / d) to (dz / d) else 0f to 1f
            val clearanceXZ = bounds.radiusXZ + 0.75f
            val lx = bounds.center.x - ux * clearanceXZ
            val lz = bounds.center.z - uz * clearanceXZ
            val rx = bounds.center.x + ux * clearanceXZ
            val rz = bounds.center.z + uz * clearanceXZ
            JumpGeometry(ux, uz, lx, lz, rx, rz, bounds.topY)
        } else {
            val yawRad = Math.toRadians(baseRot.y.toDouble())
            val ux = sin(yawRad).toFloat()
            val uz = cos(yawRad).toFloat()
            JumpGeometry(ux, uz, basePos.x, basePos.z, basePos.x + ux * 2.4f, basePos.z + uz * 2.4f, basePos.y + 0.6f)
        }

        val distToLaunch = hypot((launchX - basePos.x).toDouble(), (launchZ - basePos.z).toDouble()).toFloat()
        val fLaunchStart = if (distToLaunch > 0.25f) {
            val walkSpan = ((distToLaunch * 12f).toInt()).coerceIn(10, 36)
            val wEnd = f0 + walkSpan
            val walkRes = ActionLocomotionEngine.generateWalkToTarget(
                node = character,
                targetX = launchX,
                targetZ = launchZ,
                style = LocomotionStyle.SPRINT,
                startFrame = f0,
                endFrame = wEnd,
                scene = scene,
                fps = fps
            )
            kfs += walkRes.keyframes
            wEnd
        } else {
            f0
        }

        val jumpYaw = yawTowards(dirX, dirZ)
        val launchY = sampleGroundOrFallback(scene, character, launchX, launchZ, basePos.y)
        val landY = sampleGroundOrFallback(scene, character, landX, landZ, basePos.y)
        val jumpRot = Vec3(baseRot.x, jumpYaw, baseRot.z)

        // Anticipation crouch before takeoff
        val fTakeoff = fLaunchStart + 6
        emitPoseSnapshot(
            kfs, character, fTakeoff,
            Vec3(launchX, launchY - 0.18f, launchZ),
            jumpRot,
            crouchPose(deep = false)
        )

        // Parabolic airborne trajectory clearing obstacleTopY with generous headroom
        val peakY = max(obstacleTopY + 0.60f, max(launchY, landY) + 1.15f)
        val airSpan = 18
        val airSamples = 6
        for (i in 1 until airSamples) {
            val u = i.toFloat() / airSamples.toFloat()
            val fAir = fTakeoff + (u * airSpan).toInt()
            val x = launchX + (landX - launchX) * u
            val z = launchZ + (landZ - launchZ) * u
            val baseLineY = launchY + (landY - launchY) * u
            val arcLift = 4f * u * (1f - u) * (peakY - baseLineY)
            val y = baseLineY + arcLift
            val pitchTilt = (0.5f - u) * -22f
            emitPoseSnapshot(
                kfs, character, fAir,
                Vec3(x, y, z),
                Vec3(baseRot.x + pitchTilt, jumpYaw, baseRot.z),
                airborneTuckPose(u)
            )
        }

        // Cushion landing & upright recovery
        val fLand = fTakeoff + airSpan
        val fRecover = fLand + 10
        emitPoseSnapshot(
            kfs, character, fLand,
            Vec3(landX, landY - 0.16f, landZ),
            jumpRot,
            crouchPose(deep = false)
        )
        emitPoseSnapshot(
            kfs, character, fRecover,
            Vec3(landX, landY, landZ),
            jumpRot,
            emptyMap()
        )

        val propLabel = prop?.name ?: "gap"
        return ChoreographyResult(
            updatedNodes = emptyMap(),
            keyframes = kfs,
            endFrame = fRecover,
            summary = "${character.name} jumped cleanly over $propLabel (apex=${"%.2f".format(peakY)}m, f$f0..f$fRecover)"
        )
    }

    private fun buildCrouch(
        character: SceneNode,
        f0: Int,
        scene: SceneDocument
    ): ChoreographyResult {
        val kfs = mutableListOf<Keyframe>()
        val basePos = character.transform.position
        val baseRot = character.transform.rotation
        val groundY = sampleGroundOrFallback(scene, character, basePos.x, basePos.z, basePos.y)
        val startPos = Vec3(basePos.x, groundY, basePos.z)
        val crouchedPos = Vec3(basePos.x, groundY - 0.36f, basePos.z)

        emitPoseSnapshot(kfs, character, f0, startPos, baseRot, emptyMap())
        emitPoseSnapshot(kfs, character, f0 + 12, crouchedPos, baseRot, crouchPose(deep = true))
        emitPoseSnapshot(kfs, character, f0 + 36, crouchedPos, baseRot, crouchPose(deep = true))

        return ChoreographyResult(
            updatedNodes = emptyMap(),
            keyframes = kfs,
            endFrame = f0 + 36,
            summary = "${character.name} crouched into low guard (f$f0..f${f0 + 36})"
        )
    }

    private data class JumpGeometry(
        val dirX: Float,
        val dirZ: Float,
        val launchX: Float,
        val launchZ: Float,
        val landX: Float,
        val landZ: Float,
        val obstacleTopY: Float
    )

    // =========================================================================
    // 2. ACTION DUEL & SLOW-MO IMPACT (SINGLE_SWORD, DUAL_SWORD, PARRY)
    // =========================================================================

    fun choreographDuel(
        fighterA: SceneNode,
        fighterB: SceneNode,
        style: DuelStyle,
        startFrame: Int,
        slowmoImpact: Boolean = true,
        scene: SceneDocument,
        fps: Int = 24
    ): ChoreographyResult {
        val f0 = startFrame.coerceAtLeast(0)
        val kfs = mutableListOf<Keyframe>()

        val posA = fighterA.transform.position
        val posB = fighterB.transform.position
        val midX = (posA.x + posB.x) * 0.5f
        val midZ = (posA.z + posB.z) * 0.5f

        val rawDx = posB.x - posA.x
        val rawDz = posB.z - posA.z
        val dist = hypot(rawDx.toDouble(), rawDz.toDouble()).toFloat()
        val (dirX, dirZ) = if (dist > 0.05f) (rawDx / dist) to (rawDz / dist) else 1f to 0f

        // Safe weapon-reach duel spacing (1.85m)
        val halfGap = 0.925f
        val baseAX = midX - dirX * halfGap
        val baseAZ = midZ - dirZ * halfGap
        val baseBX = midX + dirX * halfGap
        val baseBZ = midZ + dirZ * halfGap

        val baseAY = sampleGroundOrFallback(scene, fighterA, baseAX, baseAZ, posA.y)
        val baseBY = sampleGroundOrFallback(scene, fighterB, baseBX, baseBZ, posB.y)

        val yawA = yawTowards(dirX, dirZ)
        val yawB = yawTowards(-dirX, -dirZ)
        val rotA = Vec3(fighterA.transform.rotation.x, yawA, fighterA.transform.rotation.z)
        val rotB = Vec3(fighterB.transform.rotation.x, yawB, fighterB.transform.rotation.z)

        // Phase frames: when slowmoImpact = true, stretch the clash impact window 4x (0.25x speed)
        val fReady = f0
        val fWindUp = f0 + 12
        val fClashStart = fWindUp + 10
        val impactSpan = if (slowmoImpact) 24 else 6
        val fClashMid = fClashStart + impactSpan / 2
        val fClashEnd = fClashStart + impactSpan
        val fRecoil = fClashEnd + 12
        val fRecover = fRecoil + 14

        val lungeOffset = 0.34f
        val recoilOffset = 0.28f

        val readyPosA = Vec3(baseAX, baseAY, baseAZ)
        val readyPosB = Vec3(baseBX, baseBY, baseBZ)
        val lungePosA = Vec3(baseAX + dirX * lungeOffset, baseAY - 0.08f, baseAZ + dirZ * lungeOffset)
        val lungePosB = Vec3(baseBX - dirX * lungeOffset, baseBY - 0.08f, baseBZ - dirZ * lungeOffset)
        val recoilPosA = Vec3(baseAX - dirX * recoilOffset, baseAY, baseAZ - dirZ * recoilOffset)
        val recoilPosB = Vec3(baseBX + dirX * recoilOffset, baseBY, baseBZ + dirZ * recoilOffset)

        val poses = buildDuelPoses(style)

        // 1) Guard Ready
        emitPoseSnapshot(kfs, fighterA, fReady, readyPosA, rotA, poses.guardA)
        emitPoseSnapshot(kfs, fighterB, fReady, readyPosB, rotB, poses.guardB)

        // 2) Wind-up
        emitPoseSnapshot(kfs, fighterA, fWindUp, readyPosA, rotA, poses.windupA)
        emitPoseSnapshot(kfs, fighterB, fWindUp, readyPosB, rotB, poses.windupB)

        // 3) Clash / Slow-Mo Impact Window (0.25x dilated samples when slowmoImpact = true)
        if (slowmoImpact) {
            val steps = 6
            for (s in 0..steps) {
                val u = s.toFloat() / steps.toFloat()
                val fSample = fClashStart + (u * impactSpan).toInt()
                val microPush = sin(u * PI.toFloat()) * 0.05f
                val samplePosA = Vec3(lungePosA.x + dirX * microPush, lungePosA.y, lungePosA.z + dirZ * microPush)
                val samplePosB = Vec3(lungePosB.x - dirX * microPush, lungePosB.y, lungePosB.z - dirZ * microPush)
                val sampleBonesA = blendBoneMaps(poses.clashStartA, poses.clashEndA, u)
                val sampleBonesB = blendBoneMaps(poses.clashStartB, poses.clashEndB, u)
                emitPoseSnapshot(kfs, fighterA, fSample, samplePosA, rotA, sampleBonesA)
                emitPoseSnapshot(kfs, fighterB, fSample, samplePosB, rotB, sampleBonesB)
            }
        } else {
            emitPoseSnapshot(kfs, fighterA, fClashStart, lungePosA, rotA, poses.clashStartA)
            emitPoseSnapshot(kfs, fighterB, fClashStart, lungePosB, rotB, poses.clashStartB)
            emitPoseSnapshot(kfs, fighterA, fClashEnd, lungePosA, rotA, poses.clashEndA)
            emitPoseSnapshot(kfs, fighterB, fClashEnd, lungePosB, rotB, poses.clashEndB)
        }

        // 4) Recoil / Follow-through
        emitPoseSnapshot(kfs, fighterA, fRecoil, recoilPosA, rotA, poses.recoilA)
        emitPoseSnapshot(kfs, fighterB, fRecoil, recoilPosB, rotB, poses.recoilB)

        // 5) Reset to Combat Guard
        emitPoseSnapshot(kfs, fighterA, fRecover, readyPosA, rotA, poses.guardA)
        emitPoseSnapshot(kfs, fighterB, fRecover, readyPosB, rotB, poses.guardB)

        val slowTag = if (slowmoImpact) " + Slow-Mo Impact (f$fClashStart..f$fClashEnd)" else ""
        return ChoreographyResult(
            updatedNodes = emptyMap(),
            keyframes = kfs,
            endFrame = fRecover,
            clashFrame = fClashMid,
            summary = "${fighterA.name} vs ${fighterB.name} (${style.label}$slowTag, f$f0..f$fRecover)"
        )
    }

    private data class DuelPoseSet(
        val guardA: Map<String, Vec3>,
        val guardB: Map<String, Vec3>,
        val windupA: Map<String, Vec3>,
        val windupB: Map<String, Vec3>,
        val clashStartA: Map<String, Vec3>,
        val clashEndA: Map<String, Vec3>,
        val clashStartB: Map<String, Vec3>,
        val clashEndB: Map<String, Vec3>,
        val recoilA: Map<String, Vec3>,
        val recoilB: Map<String, Vec3>
    )

    private fun buildDuelPoses(style: DuelStyle): DuelPoseSet {
        val guardStance = mapOf(
            "hips" to Vec3(4f, -18f, 0f),
            "spine" to Vec3(8f, 14f, 0f),
            "head" to Vec3(-4f, 6f, 0f),
            "l_upper_arm" to Vec3(-44f, 16f, 14f),
            "l_forearm" to Vec3(-72f, 0f, 0f),
            "r_upper_arm" to Vec3(-56f, -18f, -12f),
            "r_forearm" to Vec3(-62f, 0f, 0f),
            "l_thigh" to Vec3(-22f, 0f, 6f),
            "l_shin" to Vec3(32f, 0f, 0f),
            "r_thigh" to Vec3(18f, 0f, -6f),
            "r_shin" to Vec3(24f, 0f, 0f)
        )
        return when (style) {
            DuelStyle.SINGLE_SWORD -> DuelPoseSet(
                guardA = guardStance,
                guardB = guardStance,
                windupA = mapOf(
                    "hips" to Vec3(6f, -34f, 0f),
                    "spine" to Vec3(-8f, -24f, -6f),
                    "head" to Vec3(4f, 22f, 0f),
                    "r_upper_arm" to Vec3(-148f, -24f, -22f),
                    "r_forearm" to Vec3(-42f, 0f, 0f),
                    "l_upper_arm" to Vec3(-32f, 12f, 18f),
                    "l_forearm" to Vec3(-65f, 0f, 0f),
                    "l_thigh" to Vec3(-28f, 0f, 8f),
                    "l_shin" to Vec3(40f, 0f, 0f),
                    "r_thigh" to Vec3(24f, 0f, -6f),
                    "r_shin" to Vec3(28f, 0f, 0f)
                ),
                windupB = mapOf(
                    "hips" to Vec3(6f, 22f, 0f),
                    "spine" to Vec3(8f, 14f, 6f),
                    "head" to Vec3(-6f, -10f, 0f),
                    "r_upper_arm" to Vec3(-98f, 20f, -16f),
                    "r_forearm" to Vec3(-84f, 0f, 0f),
                    "l_upper_arm" to Vec3(-64f, 26f, 14f),
                    "l_forearm" to Vec3(-82f, 0f, 0f),
                    "l_thigh" to Vec3(-24f, 0f, 8f),
                    "l_shin" to Vec3(36f, 0f, 0f),
                    "r_thigh" to Vec3(20f, 0f, -8f),
                    "r_shin" to Vec3(30f, 0f, 0f)
                ),
                clashStartA = mapOf(
                    "hips" to Vec3(10f, 26f, 0f),
                    "spine" to Vec3(18f, 28f, 8f),
                    "head" to Vec3(-12f, -18f, 0f),
                    "r_upper_arm" to Vec3(-82f, 14f, -8f),
                    "r_forearm" to Vec3(-26f, 0f, 0f),
                    "l_upper_arm" to Vec3(22f, -12f, 26f),
                    "l_forearm" to Vec3(-52f, 0f, 0f),
                    "l_thigh" to Vec3(-38f, 0f, 6f),
                    "l_shin" to Vec3(46f, 0f, 0f),
                    "r_thigh" to Vec3(32f, 0f, -6f),
                    "r_shin" to Vec3(24f, 0f, 0f)
                ),
                clashEndA = mapOf(
                    "hips" to Vec3(12f, 34f, 0f),
                    "spine" to Vec3(22f, 34f, 10f),
                    "head" to Vec3(-14f, -22f, 0f),
                    "r_upper_arm" to Vec3(-62f, 24f, -4f),
                    "r_forearm" to Vec3(-20f, 0f, 0f),
                    "l_upper_arm" to Vec3(28f, -16f, 30f),
                    "l_forearm" to Vec3(-48f, 0f, 0f),
                    "l_thigh" to Vec3(-42f, 0f, 6f),
                    "l_shin" to Vec3(50f, 0f, 0f),
                    "r_thigh" to Vec3(36f, 0f, -6f),
                    "r_shin" to Vec3(22f, 0f, 0f)
                ),
                clashStartB = mapOf(
                    "hips" to Vec3(8f, -16f, 0f),
                    "spine" to Vec3(-6f, -14f, -6f),
                    "head" to Vec3(6f, 12f, 0f),
                    "r_upper_arm" to Vec3(-118f, 28f, -18f),
                    "r_forearm" to Vec3(-68f, 0f, 0f),
                    "l_upper_arm" to Vec3(-88f, 24f, 18f),
                    "l_forearm" to Vec3(-78f, 0f, 0f),
                    "l_thigh" to Vec3(-32f, 0f, 8f),
                    "l_shin" to Vec3(48f, 0f, 0f),
                    "r_thigh" to Vec3(28f, 0f, -8f),
                    "r_shin" to Vec3(34f, 0f, 0f)
                ),
                clashEndB = mapOf(
                    "hips" to Vec3(10f, -24f, 0f),
                    "spine" to Vec3(-10f, -20f, -10f),
                    "head" to Vec3(8f, 16f, 0f),
                    "r_upper_arm" to Vec3(-126f, 34f, -14f),
                    "r_forearm" to Vec3(-62f, 0f, 0f),
                    "l_upper_arm" to Vec3(-94f, 28f, 14f),
                    "l_forearm" to Vec3(-74f, 0f, 0f),
                    "l_thigh" to Vec3(-36f, 0f, 8f),
                    "l_shin" to Vec3(54f, 0f, 0f),
                    "r_thigh" to Vec3(32f, 0f, -8f),
                    "r_shin" to Vec3(38f, 0f, 0f)
                ),
                recoilA = mapOf(
                    "hips" to Vec3(-4f, -12f, 0f),
                    "spine" to Vec3(-12f, -10f, 0f),
                    "head" to Vec3(8f, 8f, 0f),
                    "r_upper_arm" to Vec3(-36f, -28f, -28f),
                    "r_forearm" to Vec3(-54f, 0f, 0f),
                    "l_upper_arm" to Vec3(-40f, 14f, 16f),
                    "l_forearm" to Vec3(-70f, 0f, 0f),
                    "l_thigh" to Vec3(-18f, 0f, 6f),
                    "l_shin" to Vec3(26f, 0f, 0f),
                    "r_thigh" to Vec3(16f, 0f, -6f),
                    "r_shin" to Vec3(22f, 0f, 0f)
                ),
                recoilB = mapOf(
                    "hips" to Vec3(-6f, 14f, 0f),
                    "spine" to Vec3(-14f, 12f, 0f),
                    "head" to Vec3(10f, -8f, 0f),
                    "r_upper_arm" to Vec3(-46f, -24f, -22f),
                    "r_forearm" to Vec3(-64f, 0f, 0f),
                    "l_upper_arm" to Vec3(-52f, 20f, 22f),
                    "l_forearm" to Vec3(-74f, 0f, 0f),
                    "l_thigh" to Vec3(-20f, 0f, 6f),
                    "l_shin" to Vec3(28f, 0f, 0f),
                    "r_thigh" to Vec3(18f, 0f, -6f),
                    "r_shin" to Vec3(26f, 0f, 0f)
                )
            )

            DuelStyle.DUAL_SWORD -> DuelPoseSet(
                guardA = guardStance,
                guardB = guardStance,
                windupA = mapOf(
                    "hips" to Vec3(8f, 0f, 0f),
                    "spine" to Vec3(14f, 0f, 0f),
                    "head" to Vec3(-10f, 0f, 0f),
                    "l_upper_arm" to Vec3(-110f, -32f, 44f),
                    "l_forearm" to Vec3(-44f, 0f, 0f),
                    "r_upper_arm" to Vec3(-110f, 32f, -44f),
                    "r_forearm" to Vec3(-44f, 0f, 0f),
                    "l_thigh" to Vec3(-30f, 0f, 8f),
                    "l_shin" to Vec3(42f, 0f, 0f),
                    "r_thigh" to Vec3(26f, 0f, -8f),
                    "r_shin" to Vec3(32f, 0f, 0f)
                ),
                windupB = mapOf(
                    "hips" to Vec3(8f, 0f, 0f),
                    "spine" to Vec3(-6f, 0f, 0f),
                    "head" to Vec3(4f, 0f, 0f),
                    "l_upper_arm" to Vec3(-86f, 34f, 18f),
                    "l_forearm" to Vec3(-84f, 0f, 0f),
                    "r_upper_arm" to Vec3(-86f, -34f, -18f),
                    "r_forearm" to Vec3(-84f, 0f, 0f),
                    "l_thigh" to Vec3(-28f, 0f, 8f),
                    "l_shin" to Vec3(40f, 0f, 0f),
                    "r_thigh" to Vec3(24f, 0f, -8f),
                    "r_shin" to Vec3(34f, 0f, 0f)
                ),
                clashStartA = mapOf(
                    "hips" to Vec3(12f, 12f, 0f),
                    "spine" to Vec3(22f, 10f, 0f),
                    "head" to Vec3(-14f, -8f, 0f),
                    "l_upper_arm" to Vec3(-68f, 36f, 10f),
                    "l_forearm" to Vec3(-32f, 0f, 0f),
                    "r_upper_arm" to Vec3(-68f, -36f, -10f),
                    "r_forearm" to Vec3(-32f, 0f, 0f),
                    "l_thigh" to Vec3(-40f, 0f, 8f),
                    "l_shin" to Vec3(52f, 0f, 0f),
                    "r_thigh" to Vec3(34f, 0f, -8f),
                    "r_shin" to Vec3(28f, 0f, 0f)
                ),
                clashEndA = mapOf(
                    "hips" to Vec3(14f, 18f, 0f),
                    "spine" to Vec3(26f, 16f, 0f),
                    "head" to Vec3(-16f, -12f, 0f),
                    "l_upper_arm" to Vec3(-52f, 44f, 6f),
                    "l_forearm" to Vec3(-24f, 0f, 0f),
                    "r_upper_arm" to Vec3(-52f, -44f, -6f),
                    "r_forearm" to Vec3(-24f, 0f, 0f),
                    "l_thigh" to Vec3(-44f, 0f, 8f),
                    "l_shin" to Vec3(56f, 0f, 0f),
                    "r_thigh" to Vec3(38f, 0f, -8f),
                    "r_shin" to Vec3(26f, 0f, 0f)
                ),
                clashStartB = mapOf(
                    "hips" to Vec3(10f, -10f, 0f),
                    "spine" to Vec3(-10f, -8f, 0f),
                    "head" to Vec3(8f, 8f, 0f),
                    "l_upper_arm" to Vec3(-104f, 32f, 14f),
                    "l_forearm" to Vec3(-74f, 0f, 0f),
                    "r_upper_arm" to Vec3(-104f, -32f, -14f),
                    "r_forearm" to Vec3(-74f, 0f, 0f),
                    "l_thigh" to Vec3(-34f, 0f, 8f),
                    "l_shin" to Vec3(48f, 0f, 0f),
                    "r_thigh" to Vec3(30f, 0f, -8f),
                    "r_shin" to Vec3(36f, 0f, 0f)
                ),
                clashEndB = mapOf(
                    "hips" to Vec3(12f, -16f, 0f),
                    "spine" to Vec3(-14f, -12f, 0f),
                    "head" to Vec3(10f, 12f, 0f),
                    "l_upper_arm" to Vec3(-114f, 38f, 18f),
                    "l_forearm" to Vec3(-66f, 0f, 0f),
                    "r_upper_arm" to Vec3(-114f, -38f, -18f),
                    "r_forearm" to Vec3(-66f, 0f, 0f),
                    "l_thigh" to Vec3(-38f, 0f, 8f),
                    "l_shin" to Vec3(54f, 0f, 0f),
                    "r_thigh" to Vec3(34f, 0f, -8f),
                    "r_shin" to Vec3(40f, 0f, 0f)
                ),
                recoilA = mapOf(
                    "hips" to Vec3(-4f, -18f, 0f),
                    "spine" to Vec3(-10f, -14f, 0f),
                    "head" to Vec3(6f, 12f, 0f),
                    "l_upper_arm" to Vec3(-28f, -26f, 42f),
                    "l_forearm" to Vec3(-46f, 0f, 0f),
                    "r_upper_arm" to Vec3(-28f, 26f, -42f),
                    "r_forearm" to Vec3(-46f, 0f, 0f),
                    "l_thigh" to Vec3(-18f, 0f, 6f),
                    "l_shin" to Vec3(26f, 0f, 0f),
                    "r_thigh" to Vec3(18f, 0f, -6f),
                    "r_shin" to Vec3(24f, 0f, 0f)
                ),
                recoilB = mapOf(
                    "hips" to Vec3(-6f, 18f, 0f),
                    "spine" to Vec3(-12f, 16f, 0f),
                    "head" to Vec3(8f, -12f, 0f),
                    "l_upper_arm" to Vec3(-38f, -22f, 34f),
                    "l_forearm" to Vec3(-56f, 0f, 0f),
                    "r_upper_arm" to Vec3(-38f, 22f, -34f),
                    "r_forearm" to Vec3(-56f, 0f, 0f),
                    "l_thigh" to Vec3(-22f, 0f, 6f),
                    "l_shin" to Vec3(30f, 0f, 0f),
                    "r_thigh" to Vec3(20f, 0f, -6f),
                    "r_shin" to Vec3(28f, 0f, 0f)
                )
            )

            DuelStyle.PARRY -> DuelPoseSet(
                guardA = guardStance,
                guardB = guardStance,
                windupA = mapOf(
                    "hips" to Vec3(6f, -20f, 0f),
                    "spine" to Vec3(-12f, -16f, 0f),
                    "head" to Vec3(8f, 14f, 0f),
                    "r_upper_arm" to Vec3(-156f, 0f, -14f),
                    "r_forearm" to Vec3(-56f, 0f, 0f),
                    "l_upper_arm" to Vec3(-134f, 14f, 12f),
                    "l_forearm" to Vec3(-64f, 0f, 0f),
                    "l_thigh" to Vec3(-26f, 0f, 6f),
                    "l_shin" to Vec3(36f, 0f, 0f),
                    "r_thigh" to Vec3(22f, 0f, -6f),
                    "r_shin" to Vec3(28f, 0f, 0f)
                ),
                windupB = mapOf(
                    "hips" to Vec3(10f, 24f, 0f),
                    "spine" to Vec3(10f, 18f, 6f),
                    "head" to Vec3(-8f, -16f, 0f),
                    "r_upper_arm" to Vec3(-116f, 26f, -18f),
                    "r_forearm" to Vec3(-74f, 0f, 0f),
                    "l_upper_arm" to Vec3(-82f, 20f, 16f),
                    "l_forearm" to Vec3(-84f, 0f, 0f),
                    "l_thigh" to Vec3(-34f, 0f, 8f),
                    "l_shin" to Vec3(48f, 0f, 0f),
                    "r_thigh" to Vec3(28f, 0f, -8f),
                    "r_shin" to Vec3(36f, 0f, 0f)
                ),
                clashStartA = mapOf(
                    "hips" to Vec3(10f, 24f, 0f),
                    "spine" to Vec3(20f, 22f, 0f),
                    "head" to Vec3(-14f, -16f, 0f),
                    "r_upper_arm" to Vec3(-92f, 10f, -8f),
                    "r_forearm" to Vec3(-22f, 0f, 0f),
                    "l_upper_arm" to Vec3(-76f, 16f, 12f),
                    "l_forearm" to Vec3(-34f, 0f, 0f),
                    "l_thigh" to Vec3(-38f, 0f, 6f),
                    "l_shin" to Vec3(48f, 0f, 0f),
                    "r_thigh" to Vec3(32f, 0f, -6f),
                    "r_shin" to Vec3(26f, 0f, 0f)
                ),
                clashEndA = mapOf(
                    "hips" to Vec3(4f, 36f, 8f),
                    "spine" to Vec3(-8f, 32f, 12f),
                    "head" to Vec3(6f, -24f, 0f),
                    "r_upper_arm" to Vec3(-138f, -18f, -28f),
                    "r_forearm" to Vec3(-28f, 0f, 0f),
                    "l_upper_arm" to Vec3(-42f, -12f, 24f),
                    "l_forearm" to Vec3(-52f, 0f, 0f),
                    "l_thigh" to Vec3(-28f, 0f, 8f),
                    "l_shin" to Vec3(38f, 0f, 0f),
                    "r_thigh" to Vec3(24f, 0f, -8f),
                    "r_shin" to Vec3(30f, 0f, 0f)
                ),
                clashStartB = mapOf(
                    "hips" to Vec3(8f, -20f, 0f),
                    "spine" to Vec3(-6f, -18f, -6f),
                    "head" to Vec3(6f, 14f, 0f),
                    "r_upper_arm" to Vec3(-132f, 32f, -12f),
                    "r_forearm" to Vec3(-58f, 0f, 0f),
                    "l_upper_arm" to Vec3(-102f, 26f, 14f),
                    "l_forearm" to Vec3(-68f, 0f, 0f),
                    "l_thigh" to Vec3(-34f, 0f, 8f),
                    "l_shin" to Vec3(50f, 0f, 0f),
                    "r_thigh" to Vec3(30f, 0f, -8f),
                    "r_shin" to Vec3(38f, 0f, 0f)
                ),
                clashEndB = mapOf(
                    "hips" to Vec3(10f, 22f, 0f),
                    "spine" to Vec3(14f, 26f, 6f),
                    "head" to Vec3(-10f, -18f, 0f),
                    "r_upper_arm" to Vec3(-86f, -10f, -10f),
                    "r_forearm" to Vec3(-24f, 0f, 0f),
                    "l_upper_arm" to Vec3(-44f, 22f, 20f),
                    "l_forearm" to Vec3(-76f, 0f, 0f),
                    "l_thigh" to Vec3(-36f, 0f, 6f),
                    "l_shin" to Vec3(46f, 0f, 0f),
                    "r_thigh" to Vec3(32f, 0f, -6f),
                    "r_shin" to Vec3(28f, 0f, 0f)
                ),
                recoilA = mapOf(
                    "hips" to Vec3(-10f, -26f, 0f),
                    "spine" to Vec3(-18f, -20f, -8f),
                    "head" to Vec3(12f, 16f, 0f),
                    "r_upper_arm" to Vec3(-110f, -34f, -36f),
                    "r_forearm" to Vec3(-38f, 0f, 0f),
                    "l_upper_arm" to Vec3(-28f, 18f, 26f),
                    "l_forearm" to Vec3(-62f, 0f, 0f),
                    "l_thigh" to Vec3(-20f, 0f, 8f),
                    "l_shin" to Vec3(30f, 0f, 0f),
                    "r_thigh" to Vec3(22f, 0f, -8f),
                    "r_shin" to Vec3(32f, 0f, 0f)
                ),
                recoilB = guardStance
            )
        }
    }

    // =========================================================================
    // 3. CROWD SURROUND & TURN-BASED ACTION CHOREOGRAPHY
    // =========================================================================

    fun choreographCrowdSurround(
        hero: SceneNode,
        attackers: List<SceneNode>,
        radius: Float = 3.0f,
        startFrame: Int = 0,
        scene: SceneDocument,
        fps: Int = 24
    ): ChoreographyResult {
        val f0 = startFrame.coerceAtLeast(0)
        val validAttackers = attackers
            .distinctBy { it.id }
            .filter { it.id != hero.id }

        if (validAttackers.isEmpty()) {
            return ChoreographyResult(
                updatedNodes = emptyMap(),
                keyframes = emptyList(),
                endFrame = f0,
                summary = "No attackers available to surround ${hero.name}"
            )
        }

        val heroPos = hero.transform.position
        val heroGroundY = sampleGroundOrFallback(scene, hero, heroPos.x, heroPos.z, heroPos.y)
        val heroCenter = Vec3(heroPos.x, heroGroundY, heroPos.z)

        // Guarantee non-overlapping spacing on the ring perimeter
        val requestedR = (if (radius.isFinite()) radius else 3.0f).coerceIn(1.5f, 20f)
        val safeRadius = max(requestedR, validAttackers.size * 0.45f)

        val kfs = mutableListOf<Keyframe>()
        val n = validAttackers.size
        val turnStride = 26
        val totalEndFrame = f0 + 12 + n * turnStride + 14

        val guardPose = mapOf(
            "hips" to Vec3(6f, -14f, 0f),
            "spine" to Vec3(10f, 12f, 0f),
            "head" to Vec3(-6f, 4f, 0f),
            "l_upper_arm" to Vec3(-52f, 18f, 14f),
            "l_forearm" to Vec3(-86f, 0f, 0f),
            "r_upper_arm" to Vec3(-60f, -18f, -14f),
            "r_forearm" to Vec3(-84f, 0f, 0f),
            "l_thigh" to Vec3(-22f, 0f, 6f),
            "l_shin" to Vec3(34f, 0f, 0f),
            "r_thigh" to Vec3(18f, 0f, -6f),
            "r_shin" to Vec3(26f, 0f, 0f)
        )
        val strikePose = mapOf(
            "hips" to Vec3(10f, 28f, 0f),
            "spine" to Vec3(20f, 30f, 6f),
            "head" to Vec3(-12f, -20f, 0f),
            "r_upper_arm" to Vec3(-88f, 12f, -6f),
            "r_forearm" to Vec3(-18f, 0f, 0f),
            "l_upper_arm" to Vec3(16f, -14f, 22f),
            "l_forearm" to Vec3(-60f, 0f, 0f),
            "l_thigh" to Vec3(-36f, 0f, 6f),
            "l_shin" to Vec3(46f, 0f, 0f),
            "r_thigh" to Vec3(30f, 0f, -6f),
            "r_shin" to Vec3(24f, 0f, 0f)
        )
        val heroBlockPose = mapOf(
            "hips" to Vec3(8f, -18f, 0f),
            "spine" to Vec3(-4f, -14f, -4f),
            "head" to Vec3(4f, 12f, 0f),
            "l_upper_arm" to Vec3(-98f, 26f, 14f),
            "l_forearm" to Vec3(-92f, 0f, 0f),
            "r_upper_arm" to Vec3(-74f, -12f, -12f),
            "r_forearm" to Vec3(-76f, 0f, 0f),
            "l_thigh" to Vec3(-30f, 0f, 8f),
            "l_shin" to Vec3(44f, 0f, 0f),
            "r_thigh" to Vec3(26f, 0f, -8f),
            "r_shin" to Vec3(34f, 0f, 0f)
        )
        val recoilPose = mapOf(
            "hips" to Vec3(-8f, -16f, 0f),
            "spine" to Vec3(-16f, -12f, 0f),
            "head" to Vec3(12f, 10f, 0f),
            "l_upper_arm" to Vec3(-30f, -18f, 28f),
            "l_forearm" to Vec3(-56f, 0f, 0f),
            "r_upper_arm" to Vec3(-36f, 18f, -28f),
            "r_forearm" to Vec3(-58f, 0f, 0f),
            "l_thigh" to Vec3(-18f, 0f, 6f),
            "l_shin" to Vec3(28f, 0f, 0f),
            "r_thigh" to Vec3(16f, 0f, -6f),
            "r_shin" to Vec3(24f, 0f, 0f)
        )

        var heroYaw = hero.transform.rotation.y
        emitPoseSnapshot(kfs, hero, f0, heroCenter, Vec3(hero.transform.rotation.x, heroYaw, hero.transform.rotation.z), guardPose)

        validAttackers.forEachIndexed { idx, attacker ->
            val angle = (2.0 * PI * idx.toDouble() / n.toDouble()).toFloat()
            val ringX = heroCenter.x + cos(angle) * safeRadius
            val ringZ = heroCenter.z + sin(angle) * safeRadius
            val ringY = sampleGroundOrFallback(scene, attacker, ringX, ringZ, heroCenter.y)
            val ringPos = Vec3(ringX, ringY, ringZ)

            val inwardDx = heroCenter.x - ringX
            val inwardDz = heroCenter.z - ringZ
            val inwardDist = hypot(inwardDx.toDouble(), inwardDz.toDouble()).toFloat().coerceAtLeast(0.01f)
            val ux = inwardDx / inwardDist
            val uz = inwardDz / inwardDist
            val attackerYaw = yawTowards(ux, uz)
            val attackerRot = Vec3(attacker.transform.rotation.x, attackerYaw, attacker.transform.rotation.z)

            // Lunge target stops at safe 1.15m striking reach from hero
            val lungeDist = (safeRadius - 1.15f).coerceAtLeast(0.35f)
            val strikeX = ringX + ux * lungeDist
            val strikeZ = ringZ + uz * lungeDist
            val strikeY = sampleGroundOrFallback(scene, attacker, strikeX, strikeZ, ringY)
            val strikePos = Vec3(strikeX, strikeY - 0.06f, strikeZ)

            val turnStart = f0 + 10 + idx * turnStride
            val fLunge = turnStart + 8
            val fClash = turnStart + 13
            val fBack = turnStart + 22

            // Attacker positioned on ring at start, holds until its turn, lunges & strikes, recoils to ring
            emitPoseSnapshot(kfs, attacker, f0, ringPos, attackerRot, guardPose)
            if (turnStart > f0 + 2) {
                emitPoseSnapshot(kfs, attacker, turnStart, ringPos, attackerRot, guardPose)
            }
            emitPoseSnapshot(kfs, attacker, fLunge, strikePos, attackerRot, strikePose)
            emitPoseSnapshot(kfs, attacker, fClash, strikePos, attackerRot, recoilPose)
            emitPoseSnapshot(kfs, attacker, fBack, ringPos, attackerRot, guardPose)
            if (totalEndFrame > fBack) {
                emitPoseSnapshot(kfs, attacker, totalEndFrame, ringPos, attackerRot, guardPose)
            }

            // Hero turns smoothly to face this attacker, blocks, and counters
            val desiredHeroYaw = yawTowards(-ux, -uz)
            heroYaw += shortestAngleDeltaDeg(heroYaw, desiredHeroYaw)
            val heroRot = Vec3(hero.transform.rotation.x, heroYaw, hero.transform.rotation.z)
            emitPoseSnapshot(kfs, hero, turnStart + 4, heroCenter, heroRot, guardPose)
            emitPoseSnapshot(kfs, hero, fLunge, heroCenter, heroRot, heroBlockPose)
            emitPoseSnapshot(kfs, hero, fClash, heroCenter, heroRot, strikePose)
            emitPoseSnapshot(kfs, hero, fBack, heroCenter, heroRot, guardPose)
        }

        emitPoseSnapshot(
            kfs, hero, totalEndFrame,
            heroCenter,
            Vec3(hero.transform.rotation.x, heroYaw, hero.transform.rotation.z),
            guardPose
        )

        return ChoreographyResult(
            updatedNodes = emptyMap(),
            keyframes = kfs,
            endFrame = totalEndFrame,
            summary = "$n attackers surrounded ${hero.name} (r=${"%.1f".format(safeRadius)}m, f$f0..f$totalEndFrame)"
        )
    }

    // =========================================================================
    // SHARED POSE & GEOMETRY HELPERS
    // =========================================================================

    private fun seatedBonePose(): Map<String, Vec3> = mapOf(
        "hips" to Vec3(-6f, 0f, 0f),
        "spine" to Vec3(6f, 0f, 0f),
        "head" to Vec3(-4f, 0f, 0f),
        "l_upper_arm" to Vec3(-22f, 6f, 8f),
        "l_forearm" to Vec3(-58f, 0f, 0f),
        "r_upper_arm" to Vec3(-22f, -6f, -8f),
        "r_forearm" to Vec3(-58f, 0f, 0f),
        "l_thigh" to Vec3(-86f, 0f, 4f),
        "l_shin" to Vec3(88f, 0f, 0f),
        "r_thigh" to Vec3(-86f, 0f, -4f),
        "r_shin" to Vec3(88f, 0f, 0f)
    )

    private fun reachDownPose(): Map<String, Vec3> = mapOf(
        "hips" to Vec3(18f, 8f, 0f),
        "spine" to Vec3(38f, 10f, 0f),
        "head" to Vec3(-18f, -6f, 0f),
        "l_upper_arm" to Vec3(-18f, 0f, 14f),
        "l_forearm" to Vec3(-36f, 0f, 0f),
        "r_upper_arm" to Vec3(-74f, 10f, -6f),
        "r_forearm" to Vec3(-18f, 0f, 0f),
        "l_thigh" to Vec3(-46f, 0f, 5f),
        "l_shin" to Vec3(76f, 0f, 0f),
        "r_thigh" to Vec3(-42f, 0f, -5f),
        "r_shin" to Vec3(72f, 0f, 0f)
    )

    private fun holdCarryPose(): Map<String, Vec3> = mapOf(
        "hips" to Vec3(2f, 0f, 0f),
        "spine" to Vec3(-2f, 0f, 0f),
        "head" to Vec3(0f, 0f, 0f),
        "l_upper_arm" to Vec3(-14f, 0f, 8f),
        "l_forearm" to Vec3(-24f, 0f, 0f),
        "r_upper_arm" to Vec3(-46f, -8f, -8f),
        "r_forearm" to Vec3(-76f, 0f, 0f),
        "l_thigh" to Vec3(-4f, 0f, 0f),
        "l_shin" to Vec3(6f, 0f, 0f),
        "r_thigh" to Vec3(-4f, 0f, 0f),
        "r_shin" to Vec3(6f, 0f, 0f)
    )

    private fun crouchPose(deep: Boolean): Map<String, Vec3> = if (deep) {
        mapOf(
            "hips" to Vec3(14f, 0f, 0f),
            "spine" to Vec3(20f, 0f, 0f),
            "head" to Vec3(-18f, 0f, 0f),
            "l_upper_arm" to Vec3(-34f, 12f, 12f),
            "l_forearm" to Vec3(-74f, 0f, 0f),
            "r_upper_arm" to Vec3(-34f, -12f, -12f),
            "r_forearm" to Vec3(-74f, 0f, 0f),
            "l_thigh" to Vec3(-48f, 0f, 5f),
            "l_shin" to Vec3(84f, 0f, 0f),
            "r_thigh" to Vec3(-48f, 0f, -5f),
            "r_shin" to Vec3(84f, 0f, 0f)
        )
    } else {
        mapOf(
            "hips" to Vec3(10f, 0f, 0f),
            "spine" to Vec3(16f, 0f, 0f),
            "head" to Vec3(-12f, 0f, 0f),
            "l_upper_arm" to Vec3(28f, 0f, 10f),
            "l_forearm" to Vec3(-48f, 0f, 0f),
            "r_upper_arm" to Vec3(28f, 0f, -10f),
            "r_forearm" to Vec3(-48f, 0f, 0f),
            "l_thigh" to Vec3(-34f, 0f, 4f),
            "l_shin" to Vec3(60f, 0f, 0f),
            "r_thigh" to Vec3(-34f, 0f, -4f),
            "r_shin" to Vec3(60f, 0f, 0f)
        )
    }

    private fun airborneTuckPose(u: Float): Map<String, Vec3> {
        val tuck = sin(u * PI.toFloat()).coerceIn(0f, 1f)
        return mapOf(
            "hips" to Vec3(-8f * tuck, 0f, 0f),
            "spine" to Vec3(16f * tuck, 0f, 0f),
            "head" to Vec3(-10f * tuck, 0f, 0f),
            "l_upper_arm" to Vec3(-95f * tuck - 15f, 0f, 22f * tuck),
            "l_forearm" to Vec3(-56f * tuck - 18f, 0f, 0f),
            "r_upper_arm" to Vec3(-95f * tuck - 15f, 0f, -22f * tuck),
            "r_forearm" to Vec3(-56f * tuck - 18f, 0f, 0f),
            "l_thigh" to Vec3(-72f * tuck - 8f, 0f, 6f),
            "l_shin" to Vec3(98f * tuck + 12f, 0f, 0f),
            "r_thigh" to Vec3(-62f * tuck - 8f, 0f, -6f),
            "r_shin" to Vec3(92f * tuck + 12f, 0f, 0f)
        )
    }

    private fun emitPoseSnapshot(
        out: MutableList<Keyframe>,
        node: SceneNode,
        frame: Int,
        pos: Vec3,
        rot: Vec3,
        canonicalBones: Map<String, Vec3>
    ) {
        out += Keyframe(
            targetNodeId = node.id,
            targetBoneId = null,
            frame = frame,
            property = KeyframeProperty.POSITION,
            vec3Value = pos,
            interpolation = InterpolationType.EASE_IN_OUT
        )
        out += Keyframe(
            targetNodeId = node.id,
            targetBoneId = null,
            frame = frame,
            property = KeyframeProperty.ROTATION,
            vec3Value = rot,
            interpolation = InterpolationType.EASE_IN_OUT
        )
        val skel = node.skeleton ?: return
        if (skel.bones.isEmpty()) return

        if (canonicalBones.isEmpty()) {
            // Reset primary canonical bones back to rest pose cleanly
            val zeroMap = mapOf(
                "hips" to Vec3.ZERO,
                "spine" to Vec3.ZERO,
                "head" to Vec3.ZERO,
                "l_upper_arm" to Vec3.ZERO,
                "l_forearm" to Vec3.ZERO,
                "r_upper_arm" to Vec3.ZERO,
                "r_forearm" to Vec3.ZERO,
                "l_thigh" to Vec3.ZERO,
                "l_shin" to Vec3.ZERO,
                "r_thigh" to Vec3.ZERO,
                "r_shin" to Vec3.ZERO
            )
            val remapped = UniversalBoneMapper.remapBoneRotations(skel, zeroMap)
            remapped.forEach { (boneId, _) ->
                val rest = skel.bones.firstOrNull { it.id == boneId }?.poseRotation ?: Vec3.ZERO
                out += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = boneId,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = rest,
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        } else {
            val remapped = UniversalBoneMapper.remapBoneRotations(skel, canonicalBones)
            remapped.forEach { (boneId, bRot) ->
                val rest = skel.bones.firstOrNull { it.id == boneId }?.poseRotation ?: Vec3.ZERO
                out += Keyframe(
                    targetNodeId = node.id,
                    targetBoneId = boneId,
                    frame = frame,
                    property = KeyframeProperty.BONE_ROTATION,
                    vec3Value = rest + bRot,
                    interpolation = InterpolationType.EASE_IN_OUT
                )
            }
        }
    }

    private fun blendBoneMaps(
        a: Map<String, Vec3>,
        b: Map<String, Vec3>,
        weight: Float
    ): Map<String, Vec3> {
        val w = weight.coerceIn(0f, 1f)
        val keys = LinkedHashSet<String>(a.size + b.size)
        keys.addAll(a.keys)
        keys.addAll(b.keys)
        val out = LinkedHashMap<String, Vec3>(keys.size)
        for (k in keys) {
            val va = a[k] ?: Vec3.ZERO
            val vb = b[k] ?: Vec3.ZERO
            out[k] = Vec3(
                va.x + (vb.x - va.x) * w,
                va.y + (vb.y - va.y) * w,
                va.z + (vb.z - va.z) * w
            )
        }
        return out
    }

    private fun computeWorldBounds(node: SceneNode): WorldPropBounds {
        val pos = node.transform.position
        val scale = node.transform.scale
        val local = node.mesh?.computeLocalBounds()
        if (local == null) {
            val sx = kotlin.math.abs(scale.x).coerceAtLeast(0.2f)
            val sy = kotlin.math.abs(scale.y).coerceAtLeast(0.2f)
            val sz = kotlin.math.abs(scale.z).coerceAtLeast(0.2f)
            return WorldPropBounds(
                center = pos,
                minY = pos.y - sy * 0.5f,
                topY = pos.y + sy * 0.5f,
                height = sy,
                radiusXZ = max(sx, sz) * 0.5f
            )
        }
        val minX = pos.x + local.min.x * scale.x
        val maxX = pos.x + local.max.x * scale.x
        val minY = pos.y + local.min.y * scale.y
        val maxY = pos.y + local.max.y * scale.y
        val minZ = pos.z + local.min.z * scale.z
        val maxZ = pos.z + local.max.z * scale.z

        val loY = minOf(minY, maxY)
        val hiY = maxOf(minY, maxY)
        val rx = kotlin.math.abs(maxX - minX) * 0.5f
        val rz = kotlin.math.abs(maxZ - minZ) * 0.5f
        return WorldPropBounds(
            center = Vec3((minX + maxX) * 0.5f, (loY + hiY) * 0.5f, (minZ + maxZ) * 0.5f),
            minY = loY,
            topY = hiY,
            height = (hiY - loY).coerceAtLeast(0.1f),
            radiusXZ = max(rx, rz).coerceAtLeast(0.2f)
        )
    }

    private fun estimateStandingHipHeight(character: SceneNode): Float {
        val local = character.mesh?.computeLocalBounds() ?: return 0.90f
        val fullH = kotlin.math.abs((local.max.y - local.min.y) * character.transform.scale.y)
        return (fullH * 0.52f).coerceIn(0.45f, 1.4f)
    }

    private fun resolveRightHandBoneName(skeleton: SkeletonData?): String {
        if (skeleton == null || skeleton.bones.isEmpty()) return "RightHand"
        val exact = skeleton.bones.firstOrNull {
            val n = it.name.lowercase()
            val id = it.id.lowercase()
            n == "righthand" || id == "righthand" || n == "hand_r" || n == "r_hand" ||
                (n.contains("right") && n.contains("hand")) ||
                (n.contains("hand") && (n.endsWith("_r") || n.endsWith(".r")))
        }
        if (exact != null) return exact.name
        val forearm = skeleton.bones.firstOrNull {
            val n = it.name.lowercase()
            val id = it.id.lowercase()
            id == "r_forearm" || n == "rightforearm" || (n.contains("right") && n.contains("arm"))
        }
        return forearm?.name ?: "RightHand"
    }

    private fun sampleGroundOrFallback(
        scene: SceneDocument,
        node: SceneNode,
        wx: Float,
        wz: Float,
        fallbackY: Float
    ): Float {
        val hasTerrain = scene.nodes.any { it.landscapeConfig != null && it.mesh != null }
        if (!hasTerrain) return fallbackY
        val minLocalY = node.mesh?.computeLocalBounds()?.min?.y ?: 0f
        val bottomOffset = if (minLocalY < -0.01f) -minLocalY * node.transform.scale.y else 0f
        return ActionLocomotionEngine.sampleSceneGroundY(scene, wx, wz, fallbackY) + bottomOffset
    }

    private fun yawTowards(dx: Float, dz: Float): Float =
        Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()

    private fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
        var delta = (toDeg - fromDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }
}
