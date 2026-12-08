package com.example.engine.animation

import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MeshModifiersAdvanced
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Evaluated procedural locomotion pose at a specific frame/time.
 * [boneRotations] uses canonical DraftRig bone IDs remapped via [UniversalBoneMapper].
 */
data class LocomotionPose(
    val rootPosDelta: Vec3,
    val rootRotDeltaDeg: Vec3,
    val boneRotations: Map<String, Vec3>
)

data class WalkToTargetResult(
    val keyframes: List<Keyframe>,
    val arrivedX: Float,
    val arrivedY: Float,
    val arrivedZ: Float,
    val targetYawDeg: Float
)

/**
 * Phase 4C: 10-Style Procedural Locomotion Director & Terrain-Aware Walk-to-Target Engine.
 *
 * - 100% offline, deterministic, NaN-free 60 FPS skeletal kinematics.
 * - Supports 10 distinct styles (`NORMAL`, `SLOW`, `STEALTH`, `INJURED_LIMP`, `ZOMBIE`,
 *   `BOXING`, `HAPPY_DANCE`, `ELBOW_CRAWL`, `HAND_CRAWL`, `SPRINT`).
 * - Smooth cubic-Hermite crossfade (`blendFrames` in `0..30`) across style changes.
 * - Works on ANY rigged character (built-in, Auto-Rigged, imported GLB) via [UniversalBoneMapper],
 *   with graceful root-motion bounce/tilt fallback for unrigged static meshes.
 */
object ActionLocomotionEngine {

    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 2.5f
    const val MIN_BLEND_FRAMES = 0
    const val MAX_BLEND_FRAMES = 30

    private const val TWO_PI = (2.0 * PI).toFloat()

    /**
     * Evaluates a single [LocomotionStyle] at [timeSec] and [speed].
     * Every component is finite and clamped within safe anatomical limits.
     */
    fun evaluateStyle(
        style: LocomotionStyle,
        timeSec: Float,
        speed: Float = 1.0f
    ): LocomotionPose {
        val safeTime = if (timeSec.isFinite()) timeSec else 0f
        val spd = (if (speed.isFinite()) speed else 1f).coerceIn(MIN_SPEED, MAX_SPEED)

        return when (style) {
            LocomotionStyle.NORMAL -> evalNormalWalk(safeTime, spd)
            LocomotionStyle.SLOW -> evalSlowWalk(safeTime, spd)
            LocomotionStyle.STEALTH -> evalStealthWalk(safeTime, spd)
            LocomotionStyle.INJURED_LIMP -> evalInjuredLimp(safeTime, spd)
            LocomotionStyle.ZOMBIE -> evalZombieShamble(safeTime, spd)
            LocomotionStyle.BOXING -> evalBoxingStance(safeTime, spd)
            LocomotionStyle.HAPPY_DANCE -> evalHappyDance(safeTime, spd)
            LocomotionStyle.ELBOW_CRAWL -> evalElbowCrawl(safeTime, spd)
            LocomotionStyle.HAND_CRAWL -> evalHandCrawl(safeTime, spd)
            LocomotionStyle.SPRINT -> evalSprintRun(safeTime, spd)
        }
    }

    /**
     * Evaluates [config] at [frame] with smooth cubic crossfade from `config.previousStyle`
     * over `config.blendFrames` frames so style transitions never pop or snap.
     */
    fun evaluateBlended(
        config: LocomotionConfig,
        frame: Float,
        fps: Int = 24
    ): LocomotionPose {
        val safeFps = fps.coerceAtLeast(1).toFloat()
        val timeSec = (if (frame.isFinite()) frame else 0f) / safeFps
        val spd = config.speed.coerceIn(MIN_SPEED, MAX_SPEED)
        val curr = evaluateStyle(config.style, timeSec, spd)

        val prevStyle = config.previousStyle
        val blendLen = config.blendFrames.coerceIn(MIN_BLEND_FRAMES, MAX_BLEND_FRAMES)
        if (prevStyle == null || prevStyle == config.style || blendLen <= 0) {
            return curr
        }

        val elapsed = frame - config.startFrame.toFloat()
        if (elapsed >= blendLen.toFloat()) return curr
        val prev = evaluateStyle(prevStyle, timeSec, spd)
        if (elapsed <= 0f) return prev

        val rawT = (elapsed / blendLen.toFloat()).coerceIn(0f, 1f)
        val w = rawT * rawT * (3f - 2f * rawT)
        return blendPoses(prev, curr, w)
    }

    /**
     * Smoothly blends two [LocomotionPose]s by weight [weight] in `[0..1]`.
     */
    fun blendPoses(a: LocomotionPose, b: LocomotionPose, weight: Float): LocomotionPose {
        val w = (if (weight.isFinite()) weight else 1f).coerceIn(0f, 1f)
        if (w <= 0f) return a
        if (w >= 1f) return b

        val keys = LinkedHashSet<String>(a.boneRotations.size + b.boneRotations.size)
        keys.addAll(a.boneRotations.keys)
        keys.addAll(b.boneRotations.keys)
        val outBones = LinkedHashMap<String, Vec3>(keys.size)
        for (k in keys) {
            val va = a.boneRotations[k] ?: Vec3.ZERO
            val vb = b.boneRotations[k] ?: Vec3.ZERO
            outBones[k] = lerpVec3(va, vb, w)
        }
        return LocomotionPose(
            rootPosDelta = lerpVec3(a.rootPosDelta, b.rootPosDelta, w),
            rootRotDeltaDeg = lerpVec3(a.rootRotDeltaDeg, b.rootRotDeltaDeg, w),
            boneRotations = outBones
        )
    }

    /**
     * Evaluates the ground Y height at `(worldX, worldZ)` across all landscape/terrain nodes
     * in [scene] via Phase 3's barycentric [MeshModifiersAdvanced.sampleTerrainHeightAt],
     * falling back to [fallbackY] when no terrain covers `(worldX, worldZ)`.
     */
    fun sampleSceneGroundY(
        scene: SceneDocument,
        worldX: Float,
        worldZ: Float,
        fallbackY: Float
    ): Float {
        var bestY: Float? = null
        for (n in scene.nodes) {
            if (n.landscapeConfig == null) continue
            val mesh = n.mesh ?: continue
            val hitY = MeshModifiersAdvanced.sampleTerrainHeightAt(mesh, n.transform, worldX, worldZ)
            if (hitY != null && hitY.isFinite()) {
                bestY = if (bestY == null) hitY else max(bestY, hitY)
            }
        }
        return bestY ?: fallbackY
    }

    /**
     * Generates smooth `POSITION`, `ROTATION`, and `BONE_ROTATION` keyframes that:
     * 1. Auto-turn [node] smoothly toward `(targetX, targetZ)` using shortest-angle yaw delta.
     * 2. Advance along the ground at matching [style] cadence with clean arrival deceleration.
     * 3. Sample Phase 3 terrain height at every step so feet stay grounded over hills & valleys.
     * 4. Gracefully fall back to root bounce/tilt if [node] is unrigged.
     */
    fun generateWalkToTarget(
        node: SceneNode,
        scene: SceneDocument,
        targetX: Float,
        targetZ: Float,
        style: LocomotionStyle = LocomotionStyle.NORMAL,
        startFrame: Int = 0,
        endFrame: Int = 90,
        fps: Int = 24,
        speedMultiplier: Float = 1.0f,
        startPosOverride: Vec3? = null,
        startRotOverride: Vec3? = null
    ): WalkToTargetResult {
        val fStart = startFrame.coerceAtLeast(0)
        val fEnd = max(fStart + 2, endFrame)
        val safeFps = fps.coerceAtLeast(1).toFloat()
        val safeTx = if (targetX.isFinite()) targetX else node.transform.position.x
        val safeTz = if (targetZ.isFinite()) targetZ else node.transform.position.z
        val startPos = startPosOverride ?: node.transform.position
        val startRot = startRotOverride ?: node.transform.rotation

        val dx = safeTx - startPos.x
        val dz = safeTz - startPos.z
        val dist = hypot(dx.toDouble(), dz.toDouble()).toFloat()

        // Compute character bottom offset so feet rest right on terrain surface
        val nodeMinLocalY = node.mesh?.computeLocalBounds()?.min?.y ?: 0f
        val bottomOffset = if (nodeMinLocalY < -0.01f) -nodeMinLocalY * node.transform.scale.y else 0f
        val hasTerrain = scene.nodes.any { it.landscapeConfig != null && it.mesh != null }

        fun groundYAt(wx: Float, wz: Float): Float = if (hasTerrain) {
            sampleSceneGroundY(scene, wx, wz, startPos.y) + bottomOffset
        } else {
            startPos.y
        }

        val targetYawDeg = if (dist > 1e-4f) {
            Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
        } else {
            startRot.y
        }
        val yawDelta = shortestAngleDeltaDeg(startRot.y, targetYawDeg)

        val totalSpan = (fEnd - fStart).coerceAtLeast(2)
        val step = when {
            totalSpan <= 48 -> 3
            totalSpan <= 120 -> 4
            else -> 6
        }
        val sampleFrames = buildList {
            var f = fStart
            while (f < fEnd) {
                add(f)
                f += step
            }
            add(fEnd)
        }

        val durationSec = totalSpan / safeFps
        // Scale gait cadence smoothly to cover path distance naturally
        val basePace = styleBaseSpeedMetersPerSec(style)
        val cadenceScale = if (dist > 0.05f && durationSec > 0.1f) {
            ((dist / durationSec) / basePace).coerceIn(0.45f, 2.2f) * speedMultiplier.coerceIn(MIN_SPEED, MAX_SPEED)
        } else {
            speedMultiplier.coerceIn(MIN_SPEED, MAX_SPEED)
        }.coerceIn(MIN_SPEED, MAX_SPEED)

        val skel = node.skeleton
        val keyframes = ArrayList<Keyframe>(sampleFrames.size * (if (skel != null) 14 else 2))

        for (frame in sampleFrames) {
            val u = ((frame - fStart).toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
            // Smooth acceleration at launch & deceleration at arrival
            val smoothU = u * u * (3f - 2f * u)
            val travelU = 0.65f * u + 0.35f * smoothU

            val curX = startPos.x + dx * travelU
            val curZ = startPos.z + dz * travelU
            val baseY = groundYAt(curX, curZ)

            // Smooth auto-turn completes within the first 22% of travel
            val turnU = (u / 0.22f).coerceIn(0f, 1f)
            val turnSmooth = turnU * turnU * (3f - 2f * turnU)
            val curYaw = startRot.y + yawDelta * turnSmooth

            // Fade gait energy smoothly at start (0..8%) and settle cleanly on arrival (88..100%)
            val rampIn = (u / 0.08f).coerceIn(0f, 1f)
            val rampOut = ((1f - u) / 0.12f).coerceIn(0f, 1f)
            val moveEnvelope = if (dist <= 1e-4f) 0f else minOf(rampIn, rampOut)

            val tSec = (frame - fStart).toFloat() / safeFps
            val rawPose = evaluateStyle(style, tSec, cadenceScale)

            val finalPos = Vec3(
                curX + rawPose.rootPosDelta.x * moveEnvelope,
                baseY + rawPose.rootPosDelta.y * moveEnvelope,
                curZ + rawPose.rootPosDelta.z * moveEnvelope
            )
            val finalRot = Vec3(
                startRot.x + rawPose.rootRotDeltaDeg.x * moveEnvelope,
                curYaw + rawPose.rootRotDeltaDeg.y * moveEnvelope,
                startRot.z + rawPose.rootRotDeltaDeg.z * moveEnvelope
            )

            keyframes += Keyframe(
                targetNodeId = node.id,
                targetBoneId = null,
                frame = frame,
                property = KeyframeProperty.POSITION,
                vec3Value = finalPos,
                interpolation = InterpolationType.EASE_IN_OUT
            )
            keyframes += Keyframe(
                targetNodeId = node.id,
                targetBoneId = null,
                frame = frame,
                property = KeyframeProperty.ROTATION,
                vec3Value = finalRot,
                interpolation = InterpolationType.EASE_IN_OUT
            )

            if (skel != null && skel.bones.isNotEmpty()) {
                val scaledCanon = LinkedHashMap<String, Vec3>(rawPose.boneRotations.size)
                rawPose.boneRotations.forEach { (k, v) ->
                    scaledCanon[k] = v * moveEnvelope
                }
                val remapped = UniversalBoneMapper.remapBoneRotations(skel, scaledCanon)
                remapped.forEach { (boneId, boneRot) ->
                    val rest = skel.bones.firstOrNull { it.id == boneId }?.poseRotation ?: Vec3.ZERO
                    keyframes += Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = boneId,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = rest + boneRot,
                        interpolation = InterpolationType.EASE_IN_OUT
                    )
                }
            }
        }

        val endY = groundYAt(safeTx, safeTz)
        return WalkToTargetResult(
            keyframes = keyframes,
            arrivedX = safeTx,
            arrivedY = endY,
            arrivedZ = safeTz,
            targetYawDeg = targetYawDeg
        )
    }

    /**
     * Merges newly generated node + bone keyframes into an existing list without duplicating
     * `(targetNodeId, targetBoneId, frame, property)` tuples.
     */
    fun mergeKeyframes(existing: List<Keyframe>, additions: List<Keyframe>): List<Keyframe> {
        if (additions.isEmpty()) return existing
        val keySet = HashSet<String>(additions.size)
        for (kf in additions) {
            keySet.add("${kf.targetNodeId}|${kf.targetBoneId ?: ""}|${kf.frame}|${kf.property.name}")
        }
        val retained = existing.filterNot { kf ->
            "${kf.targetNodeId}|${kf.targetBoneId ?: ""}|${kf.frame}|${kf.property.name}" in keySet
        }
        return (retained + additions).sortedBy { it.frame }
    }

    fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
        var d = ((toDeg - fromDeg) % 360f + 540f) % 360f - 180f
        if (!d.isFinite()) d = 0f
        return d
    }

    private fun styleBaseSpeedMetersPerSec(style: LocomotionStyle): Float = when (style) {
        LocomotionStyle.NORMAL -> 1.45f
        LocomotionStyle.SLOW -> 0.85f
        LocomotionStyle.STEALTH -> 0.95f
        LocomotionStyle.INJURED_LIMP -> 0.78f
        LocomotionStyle.ZOMBIE -> 0.70f
        LocomotionStyle.BOXING -> 1.30f
        LocomotionStyle.HAPPY_DANCE -> 1.25f
        LocomotionStyle.ELBOW_CRAWL -> 0.55f
        LocomotionStyle.HAND_CRAWL -> 0.75f
        LocomotionStyle.SPRINT -> 3.40f
    }

    // -------------------------------------------------------------------------
    // 10 Distinct Procedural Locomotion Kinematics
    // -------------------------------------------------------------------------

    private fun evalNormalWalk(t: Float, spd: Float): LocomotionPose {
        val p = t * 1.65f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        val bob = abs(s) * 0.045f
        val lKnee = max(0f, -c) * 44f + 6f
        val rKnee = max(0f, c) * 44f + 6f
        return LocomotionPose(
            rootPosDelta = Vec3(0f, bob, 0f),
            rootRotDeltaDeg = Vec3(3f, s * 3.5f, -s * 2.2f),
            boneRotations = mapOf(
                "hips" to Vec3(0f, s * 5.5f, -s * 3.2f),
                "spine" to Vec3(4f, -s * 6.0f, s * 2.0f),
                "head" to Vec3(-2f, s * 2.5f, 0f),
                "l_upper_arm" to Vec3(-s * 24f, 0f, 5f),
                "l_forearm" to Vec3(-18f - max(0f, -s) * 18f, 0f, 0f),
                "r_upper_arm" to Vec3(s * 24f, 0f, -5f),
                "r_forearm" to Vec3(-18f - max(0f, s) * 18f, 0f, 0f),
                "l_thigh" to Vec3(s * 29f, 0f, 0f),
                "l_shin" to Vec3(lKnee, 0f, 0f),
                "r_thigh" to Vec3(-s * 29f, 0f, 0f),
                "r_shin" to Vec3(rKnee, 0f, 0f)
            )
        )
    }

    private fun evalSlowWalk(t: Float, spd: Float): LocomotionPose {
        val p = t * 0.95f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        val bob = abs(s) * 0.022f
        return LocomotionPose(
            rootPosDelta = Vec3(0f, bob, 0f),
            rootRotDeltaDeg = Vec3(1.5f, s * 2.0f, -s * 1.4f),
            boneRotations = mapOf(
                "hips" to Vec3(0f, s * 3.0f, -s * 1.8f),
                "spine" to Vec3(2.5f, -s * 3.2f, s * 1.2f),
                "head" to Vec3(-1f, sin(p * 0.5f) * 4f, 0f),
                "l_upper_arm" to Vec3(-s * 12f, 0f, 4f),
                "l_forearm" to Vec3(-10f - max(0f, -s) * 8f, 0f, 0f),
                "r_upper_arm" to Vec3(s * 12f, 0f, -4f),
                "r_forearm" to Vec3(-10f - max(0f, s) * 8f, 0f, 0f),
                "l_thigh" to Vec3(s * 16f, 0f, 0f),
                "l_shin" to Vec3(max(0f, -c) * 24f + 4f, 0f, 0f),
                "r_thigh" to Vec3(-s * 16f, 0f, 0f),
                "r_shin" to Vec3(max(0f, c) * 24f + 4f, 0f, 0f)
            )
        )
    }

    private fun evalStealthWalk(t: Float, spd: Float): LocomotionPose {
        val p = t * 1.15f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        return LocomotionPose(
            rootPosDelta = Vec3(0f, -0.24f + abs(s) * 0.015f, 0f),
            rootRotDeltaDeg = Vec3(6f, s * 4f, -s * 2.5f),
            boneRotations = mapOf(
                "hips" to Vec3(12f, s * 8f, -s * 3f),
                "spine" to Vec3(26f, -s * 7f, 0f),
                "head" to Vec3(-22f, sin(p * 0.5f) * 9f, 0f),
                "l_upper_arm" to Vec3(-22f - s * 14f, 0f, 16f),
                "l_forearm" to Vec3(-62f, 0f, 0f),
                "r_upper_arm" to Vec3(-22f + s * 14f, 0f, -16f),
                "r_forearm" to Vec3(-62f, 0f, 0f),
                "l_thigh" to Vec3(-26f + s * 22f, 0f, 0f),
                "l_shin" to Vec3(46f + max(0f, -c) * 26f, 0f, 0f),
                "r_thigh" to Vec3(-26f - s * 22f, 0f, 0f),
                "r_shin" to Vec3(46f + max(0f, c) * 26f, 0f, 0f)
            )
        )
    }

    private fun evalInjuredLimp(t: Float, spd: Float): LocomotionPose {
        val p = t * 1.05f * spd * TWO_PI
        // Asymmetric warped phase: quick relief off injured right leg, heavy drop onto healthy left
        val limpWave = sin(p) + 0.42f * sin(2f * p - 0.5f)
        val dip = -0.09f - max(0f, limpWave) * 0.085f
        val dragStep = max(0f, -sin(p))
        return LocomotionPose(
            rootPosDelta = Vec3(limpWave * 0.035f, dip, 0f),
            rootRotDeltaDeg = Vec3(8f, limpWave * 5f, 9f + max(0f, limpWave) * 7f),
            boneRotations = mapOf(
                "hips" to Vec3(8f, limpWave * 6f, 11f + max(0f, limpWave) * 6f),
                "spine" to Vec3(18f, -6f + limpWave * 4f, -8f),
                "head" to Vec3(-10f, 5f, -7f),
                // Left arm braced protectively across ribs
                "l_upper_arm" to Vec3(-34f, 18f, 14f),
                "l_forearm" to Vec3(-74f, 22f, 0f),
                // Right arm hangs out for counter-balance
                "r_upper_arm" to Vec3(14f + sin(p) * 18f, 0f, -22f),
                "r_forearm" to Vec3(-20f, 0f, 0f),
                // Healthy left leg carries full stride
                "l_thigh" to Vec3(sin(p) * 26f - 6f, 0f, 0f),
                "l_shin" to Vec3(max(0f, -cos(p)) * 42f + 12f, 0f, 0f),
                // Injured right leg short stiff drag
                "r_thigh" to Vec3(-6f - dragStep * 11f, 0f, -4f),
                "r_shin" to Vec3(18f + dragStep * 10f, 0f, 0f)
            )
        )
    }

    private fun evalZombieShamble(t: Float, spd: Float): LocomotionPose {
        val p = t * 0.85f * spd * TWO_PI
        val s = sin(p)
        val lurch = cos(p * 0.5f)
        return LocomotionPose(
            rootPosDelta = Vec3(lurch * 0.055f, -0.05f + abs(s) * 0.035f, 0f),
            rootRotDeltaDeg = Vec3(10f, lurch * 9f, lurch * 12f),
            boneRotations = mapOf(
                "hips" to Vec3(6f, s * 10f, lurch * 9f),
                "spine" to Vec3(22f, -lurch * 8f, lurch * 13f),
                "head" to Vec3(-14f + sin(p * 1.5f) * 6f, lurch * 11f, 21f),
                // Outstretched zombie arms reaching forward
                "l_upper_arm" to Vec3(-82f + s * 11f, 6f, 8f),
                "l_forearm" to Vec3(-22f + cos(p) * 8f, 0f, 0f),
                "r_upper_arm" to Vec3(-76f - s * 11f, -6f, -8f),
                "r_forearm" to Vec3(-28f - cos(p) * 8f, 0f, 0f),
                // Stiff shambling legs
                "l_thigh" to Vec3(s * 20f - 4f, 0f, 3f),
                "l_shin" to Vec3(14f + max(0f, -cos(p)) * 18f, 0f, 0f),
                "r_thigh" to Vec3(-s * 16f - 6f, 0f, -5f),
                "r_shin" to Vec3(22f + max(0f, cos(p)) * 14f, 0f, 0f)
            )
        )
    }

    private fun evalBoxingStance(t: Float, spd: Float): LocomotionPose {
        val p = t * 2.55f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        val jab = max(0f, sin(p * 0.5f))
        return LocomotionPose(
            rootPosDelta = Vec3(s * 0.03f, -0.10f + abs(c) * 0.055f, 0f),
            rootRotDeltaDeg = Vec3(5f, -18f + s * 8f, s * 4f),
            boneRotations = mapOf(
                "hips" to Vec3(8f, -20f + s * 10f, s * 3f),
                "spine" to Vec3(14f, 14f + jab * 14f, -s * 6f),
                "head" to Vec3(-10f, 8f, -5f),
                // Raised boxing guard + periodic lead jab
                "l_upper_arm" to Vec3(-62f - jab * 26f, 16f, 14f),
                "l_forearm" to Vec3(-112f + jab * 68f, 12f, 0f),
                "r_upper_arm" to Vec3(-56f + s * 6f, -18f, -16f),
                "r_forearm" to Vec3(-116f, -14f, 0f),
                // Athletic springy boxing footwork
                "l_thigh" to Vec3(-18f + s * 14f, 0f, 4f),
                "l_shin" to Vec3(28f + abs(s) * 14f, 0f, 0f),
                "r_thigh" to Vec3(14f - s * 14f, 0f, -4f),
                "r_shin" to Vec3(26f + abs(c) * 14f, 0f, 0f)
            )
        )
    }

    private fun evalHappyDance(t: Float, spd: Float): LocomotionPose {
        val p = t * 2.35f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        val beat = abs(sin(p))
        return LocomotionPose(
            rootPosDelta = Vec3(s * 0.06f, beat * 0.088f, 0f),
            rootRotDeltaDeg = Vec3(-3f, s * 12f, c * 7f),
            boneRotations = mapOf(
                "hips" to Vec3(-4f, s * 14f, c * 13f),
                "spine" to Vec3(-6f, -s * 12f, -c * 9f),
                "head" to Vec3(sin(p * 2f) * 8f, s * 10f, c * 11f),
                // Celebratory pumping arms overhead
                "l_upper_arm" to Vec3(-115f + s * 34f, 12f, 28f + c * 14f),
                "l_forearm" to Vec3(-58f + c * 28f, 0f, 0f),
                "r_upper_arm" to Vec3(-115f - s * 34f, -12f, -28f - c * 14f),
                "r_forearm" to Vec3(-58f - c * 28f, 0f, 0f),
                // Rhythmic joyful knee bounce & step
                "l_thigh" to Vec3(-10f + s * 22f, 0f, 6f),
                "l_shin" to Vec3(18f + beat * 28f, 0f, 0f),
                "r_thigh" to Vec3(-10f - s * 22f, 0f, -6f),
                "r_shin" to Vec3(18f + abs(c) * 28f, 0f, 0f)
            )
        )
    }

    private fun evalElbowCrawl(t: Float, spd: Float): LocomotionPose {
        val p = t * 1.10f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        return LocomotionPose(
            rootPosDelta = Vec3(s * 0.03f, -0.68f, 0f),
            rootRotDeltaDeg = Vec3(80f, s * 6f, c * 5f),
            boneRotations = mapOf(
                "hips" to Vec3(4f, -s * 12f, c * 8f),
                "spine" to Vec3(-12f, s * 14f, -c * 6f),
                "head" to Vec3(-58f, -s * 8f, 0f),
                // Alternating prone elbow pull strokes
                "l_upper_arm" to Vec3(-118f + s * 34f, 18f, 34f),
                "l_forearm" to Vec3(-94f + c * 18f, 0f, 0f),
                "r_upper_arm" to Vec3(-118f - s * 34f, -18f, -34f),
                "r_forearm" to Vec3(-94f - c * 18f, 0f, 0f),
                // Low frog-leg crawl pushes
                "l_thigh" to Vec3(-16f - s * 24f, 0f, 22f),
                "l_shin" to Vec3(36f + max(0f, -s) * 34f, 0f, 0f),
                "r_thigh" to Vec3(-16f + s * 24f, 0f, -22f),
                "r_shin" to Vec3(36f + max(0f, s) * 34f, 0f, 0f)
            )
        )
    }

    private fun evalHandCrawl(t: Float, spd: Float): LocomotionPose {
        val p = t * 1.35f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        return LocomotionPose(
            rootPosDelta = Vec3(0f, -0.52f + abs(s) * 0.025f, 0f),
            rootRotDeltaDeg = Vec3(66f, s * 4f, -s * 4f),
            boneRotations = mapOf(
                "hips" to Vec3(6f, -s * 8f, s * 5f),
                "spine" to Vec3(-8f, s * 8f, -s * 4f),
                "head" to Vec3(-46f, 0f, 0f),
                // Hands-and-knees alternating palm reaches
                "l_upper_arm" to Vec3(-88f + s * 26f, 0f, 8f),
                "l_forearm" to Vec3(-16f - max(0f, c) * 18f, 0f, 0f),
                "r_upper_arm" to Vec3(-88f - s * 26f, 0f, -8f),
                "r_forearm" to Vec3(-16f - max(0f, -c) * 18f, 0f, 0f),
                // Opposite-phase knee crawl drive
                "l_thigh" to Vec3(-56f - s * 24f, 0f, 4f),
                "l_shin" to Vec3(78f + max(0f, -c) * 20f, 0f, 0f),
                "r_thigh" to Vec3(-56f + s * 24f, 0f, -4f),
                "r_shin" to Vec3(78f + max(0f, c) * 20f, 0f, 0f)
            )
        )
    }

    private fun evalSprintRun(t: Float, spd: Float): LocomotionPose {
        val p = t * 3.05f * spd * TWO_PI
        val s = sin(p)
        val c = cos(p)
        val airBounce = abs(s) * 0.095f
        return LocomotionPose(
            rootPosDelta = Vec3(0f, airBounce, 0f),
            rootRotDeltaDeg = Vec3(14f, s * 6f, -s * 4f),
            boneRotations = mapOf(
                "hips" to Vec3(8f, s * 11f, -s * 5f),
                "spine" to Vec3(22f, -s * 14f, s * 3f),
                "head" to Vec3(-16f, s * 4f, 0f),
                // Vigorous 90-deg sprint arm drive
                "l_upper_arm" to Vec3(-s * 56f - 6f, 0f, 8f),
                "l_forearm" to Vec3(-94f - max(0f, -s) * 16f, 0f, 0f),
                "r_upper_arm" to Vec3(s * 56f - 6f, 0f, -8f),
                "r_forearm" to Vec3(-94f - max(0f, s) * 16f, 0f, 0f),
                // Explosive high-knee sprint stride
                "l_thigh" to Vec3(s * 54f - 6f, 0f, 0f),
                "l_shin" to Vec3(max(0f, -c) * 82f + 12f, 0f, 0f),
                "r_thigh" to Vec3(-s * 54f - 6f, 0f, 0f),
                "r_shin" to Vec3(max(0f, c) * 82f + 12f, 0f, 0f)
            )
        )
    }

    private fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 = Vec3(
        a.x + (b.x - a.x) * t,
        a.y + (b.y - a.y) * t,
        a.z + (b.z - a.z) * t
    )
}
