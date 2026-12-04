package com.example.engine.physics

import com.example.engine.animation.UniversalBoneMapper
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

data class PhysicsSimBody(
    val nodeId: String,
    val isDynamic: Boolean,
    val mass: Float,
    val bounciness: Float,
    val friction: Float,
    val gravityScale: Float,
    val radius: Float,
    val halfHeight: Float,
    var position: Vec3,
    var velocity: Vec3
)

data class PhysicsBakeResult(
    val simulatedNodeIds: Set<String>,
    val bakedKeyframes: List<Keyframe>,
    val usedNativeJolt: Boolean = false
)

/**
 * 100% offline 3D Rigid-Body & Articulated Ragdoll Physics Engine for DraftRig 3D.
 * Uses Jolt Physics v5.2.0 (MIT) via [NativePhysicsBridge] on Android devices and falls back
 * seamlessly to a deterministic pure-Kotlin solver on JVM unit test environments.
 */
object RigidBodyPhysicsEngine {

    private const val GRAVITY_Y = -9.81f
    private const val FLOOR_Y = 0.0f
    private const val DEFAULT_SUBSTEPS = 3

    private data class PackedBodyMeta(
        val nodeId: String,
        val isDynamic: Boolean,
        val shapeType: Int,
        val halfExtents: Vec3,
        val localCenterOffset: Vec3,
        val minYFloorClearance: Float
    )

    fun simulateAndBake(
        scene: SceneDocument,
        startFrame: Int = 0,
        endFrame: Int = scene.timeline.totalFrames,
        keyframeStep: Int = 2
    ): PhysicsBakeResult {
        val fps = scene.timeline.fps.coerceIn(15, 60)
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val step = keyframeStep.coerceIn(1, 5)

        val enabledNodes = scene.nodes.filter { it.physics?.enabled == true }
        val dynamicNodes = enabledNodes.filter { it.physics?.bodyType == PhysicsBodyType.DYNAMIC }
        if (dynamicNodes.isEmpty()) {
            return PhysicsBakeResult(emptySet(), emptyList(), usedNativeJolt = false)
        }

        val metas = ArrayList<PackedBodyMeta>(enabledNodes.size)
        val dynamicMetas = ArrayList<PackedBodyMeta>(dynamicNodes.size)
        val bodyParams = FloatArray(enabledNodes.size * NativePhysicsBridge.BODY_INPUT_STRIDE)

        enabledNodes.forEachIndexed { idx, node ->
            val ph = node.physics!!
            val bounds = node.mesh?.computeLocalBounds()
            val sx = abs(node.transform.scale.x).coerceAtLeast(0.05f)
            val sy = abs(node.transform.scale.y).coerceAtLeast(0.05f)
            val sz = abs(node.transform.scale.z).coerceAtLeast(0.05f)
            val halfX = (bounds?.let { (it.max.x - it.min.x) * 0.5f * sx } ?: (0.5f * sx)).coerceAtLeast(0.05f)
            val halfY = (bounds?.let { (it.max.y - it.min.y) * 0.5f * sy } ?: (0.5f * sy)).coerceAtLeast(0.05f)
            val halfZ = (bounds?.let { (it.max.z - it.min.z) * 0.5f * sz } ?: (0.5f * sz)).coerceAtLeast(0.05f)
            val localCenter = if (bounds != null) {
                Vec3(
                    (bounds.min.x + bounds.max.x) * 0.5f * sx,
                    (bounds.min.y + bounds.max.y) * 0.5f * sy,
                    (bounds.min.z + bounds.max.z) * 0.5f * sz
                )
            } else {
                Vec3.ZERO
            }
            val bottomClearance = if (bounds != null && bounds.min.y >= -0.05f) 0f else halfY.coerceAtLeast(0.15f)
            val shapeType = when (node.primitiveKind) {
                PrimitiveKind.SPHERE, PrimitiveKind.UV_SPHERE -> NativePhysicsBridge.SHAPE_SPHERE
                PrimitiveKind.CAPSULE, PrimitiveKind.CYLINDER -> NativePhysicsBridge.SHAPE_CAPSULE
                else -> NativePhysicsBridge.SHAPE_BOX
            }
            val isDynamic = ph.bodyType == PhysicsBodyType.DYNAMIC
            val meta = PackedBodyMeta(
                nodeId = node.id,
                isDynamic = isDynamic,
                shapeType = shapeType,
                halfExtents = Vec3(halfX, halfY, halfZ),
                localCenterOffset = localCenter,
                minYFloorClearance = bottomClearance
            )
            metas.add(meta)
            if (isDynamic) dynamicMetas.add(meta)

            val initMat = Math3D.createTrsMatrix(Vec3.ZERO, node.transform.rotation, Vec3.ONE)
            val worldCenterOffset = Math3D.transformPoint(initMat, localCenter)
            val worldCenterPos = node.transform.position + worldCenterOffset

            val base = idx * NativePhysicsBridge.BODY_INPUT_STRIDE
            bodyParams[base + 0] = shapeType.toFloat()
            bodyParams[base + 1] = if (isDynamic) 1f else 0f
            bodyParams[base + 2] = ph.mass.coerceIn(0.1f, 500f)
            bodyParams[base + 3] = ph.bounciness.coerceIn(0f, 0.96f)
            bodyParams[base + 4] = ph.friction.coerceIn(0f, 0.98f)
            bodyParams[base + 5] = ph.gravityScale.coerceIn(-2f, 4f)
            bodyParams[base + 6] = halfX
            bodyParams[base + 7] = halfY
            bodyParams[base + 8] = halfZ
            bodyParams[base + 9] = worldCenterPos.x
            bodyParams[base + 10] = worldCenterPos.y
            bodyParams[base + 11] = worldCenterPos.z
            bodyParams[base + 12] = node.transform.rotation.x
            bodyParams[base + 13] = node.transform.rotation.y
            bodyParams[base + 14] = node.transform.rotation.z
            bodyParams[base + 15] = ph.initialVelocity.x
            bodyParams[base + 16] = ph.initialVelocity.y
            bodyParams[base + 17] = ph.initialVelocity.z
        }

        val sampleFrames = NativePhysicsBridge.computeSampleFrames(safeStart, safeEnd, step)
        val dynCount = dynamicMetas.size
        val outSamples = FloatArray(sampleFrames.size * dynCount * NativePhysicsBridge.RIGID_OUTPUT_STRIDE)

        val simOk = NativePhysicsBridge.simulateRigidBodies(
            bodyCount = enabledNodes.size,
            bodyParams = bodyParams,
            startFrame = safeStart,
            endFrame = safeEnd,
            keyframeStep = step,
            fps = fps,
            subSteps = DEFAULT_SUBSTEPS,
            outSamples = outSamples
        )
        if (!simOk) {
            return PhysicsBakeResult(emptySet(), emptyList(), usedNativeJolt = false)
        }

        val keyframes = ArrayList<Keyframe>(sampleFrames.size * dynCount * 2)
        for (sIdx in sampleFrames.indices) {
            val frame = sampleFrames[sIdx]
            for (d in 0 until dynCount) {
                val meta = dynamicMetas[d]
                val base = (sIdx * dynCount + d) * NativePhysicsBridge.RIGID_OUTPUT_STRIDE
                val cx = outSamples[base + 0]
                val cy = outSamples[base + 1]
                val cz = outSamples[base + 2]
                val rot = Vec3(
                    outSamples[base + 3],
                    outSamples[base + 4],
                    outSamples[base + 5]
                )

                val nodePos = if (meta.localCenterOffset.dot(meta.localCenterOffset) > 1e-6f) {
                    val rotMat = Math3D.createTrsMatrix(Vec3.ZERO, rot, Vec3.ONE)
                    val rotatedOffset = Math3D.transformPoint(rotMat, meta.localCenterOffset)
                    Vec3(
                        cx - rotatedOffset.x,
                        (cy - rotatedOffset.y).coerceAtLeast(FLOOR_Y + meta.minYFloorClearance),
                        cz - rotatedOffset.z
                    )
                } else {
                    Vec3(cx, cy.coerceAtLeast(FLOOR_Y + meta.minYFloorClearance), cz)
                }

                keyframes.add(
                    Keyframe(
                        targetNodeId = meta.nodeId,
                        frame = frame,
                        property = KeyframeProperty.POSITION,
                        vec3Value = nodePos,
                        interpolation = InterpolationType.LINEAR
                    )
                )
                keyframes.add(
                    Keyframe(
                        targetNodeId = meta.nodeId,
                        frame = frame,
                        property = KeyframeProperty.ROTATION,
                        vec3Value = rot,
                        interpolation = InterpolationType.LINEAR
                    )
                )
            }
        }

        return PhysicsBakeResult(
            simulatedNodeIds = dynamicMetas.map { it.nodeId }.toSet(),
            bakedKeyframes = keyframes,
            usedNativeJolt = NativePhysicsBridge.isJoltAvailable
        )
    }

    /**
     * Simulates an articulated 11-bone humanoid ragdoll above `y = 0` with an optional directional
     * knockback [impulse] and bakes root [KeyframeProperty.POSITION] plus per-bone
     * [KeyframeProperty.BONE_ROTATION] keyframes onto the timeline.
     */
    fun simulateAndBakeRagdoll(
        scene: SceneDocument,
        targetNodeId: String,
        impulse: Vec3 = Vec3(0f, 1.5f, -3.5f),
        startFrame: Int = 0,
        endFrame: Int = scene.timeline.totalFrames,
        keyframeStep: Int = 2
    ): PhysicsBakeResult {
        val node = scene.nodes.firstOrNull { it.id == targetNodeId }
            ?: return PhysicsBakeResult(emptySet(), emptyList(), usedNativeJolt = false)
        val skeleton = node.skeleton
        if (skeleton == null || skeleton.bones.isEmpty()) {
            return PhysicsBakeResult(emptySet(), emptyList(), usedNativeJolt = false)
        }

        val fps = scene.timeline.fps.coerceIn(15, 60)
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val step = keyframeStep.coerceIn(1, 5)

        val sampleFrames = NativePhysicsBridge.computeSampleFrames(safeStart, safeEnd, step)
        val outSamples = FloatArray(sampleFrames.size * NativePhysicsBridge.RAGDOLL_OUTPUT_STRIDE)

        val bounds = node.mesh?.computeLocalBounds()
        val meshHeight = bounds?.let { (it.max.y - it.min.y) * abs(node.transform.scale.y) }
            ?.takeIf { it.isFinite() && it > 0.3f } ?: 1.8f
        val heightScale = (meshHeight / 1.8f).coerceIn(0.45f, 2.5f)

        val simOk = NativePhysicsBridge.simulateRagdoll(
            rootPos = node.transform.position,
            rootRotDeg = node.transform.rotation,
            impulse = impulse,
            heightScale = heightScale,
            startFrame = safeStart,
            endFrame = safeEnd,
            keyframeStep = step,
            fps = fps,
            subSteps = DEFAULT_SUBSTEPS,
            outSamples = outSamples
        )
        if (!simOk) {
            return PhysicsBakeResult(emptySet(), emptyList(), usedNativeJolt = false)
        }

        // Resolve canonical ragdoll bones to actual skeleton bone IDs (supports native + imported rigs)
        val boneIdsInSkeleton = skeleton.bones.map { it.id }.toSet()
        val mappedRig = UniversalBoneMapper.resolve(skeleton)
        val resolvedBoneIds = NativePhysicsBridge.RAGDOLL_BONE_IDS.map { canonicalId ->
            when {
                canonicalId in boneIdsInSkeleton -> canonicalId
                else -> mappedRig.resolveTarget(canonicalId)
            }
        }

        val keyframes = ArrayList<Keyframe>(sampleFrames.size * (1 + NativePhysicsBridge.RAGDOLL_BONE_COUNT))
        for (sIdx in sampleFrames.indices) {
            val frame = sampleFrames[sIdx]
            val base = sIdx * NativePhysicsBridge.RAGDOLL_OUTPUT_STRIDE

            val rootPos = Vec3(
                outSamples[base + 0],
                outSamples[base + 1],
                outSamples[base + 2]
            )
            keyframes.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = rootPos,
                    interpolation = InterpolationType.LINEAR
                )
            )

            for (b in 0 until NativePhysicsBridge.RAGDOLL_BONE_COUNT) {
                val targetBoneId = resolvedBoneIds[b] ?: continue
                val off = base + 3 + b * 3
                val boneRot = Vec3(
                    outSamples[off + 0].coerceIn(-180f, 180f),
                    outSamples[off + 1].coerceIn(-180f, 180f),
                    outSamples[off + 2].coerceIn(-180f, 180f)
                )
                keyframes.add(
                    Keyframe(
                        targetNodeId = node.id,
                        targetBoneId = targetBoneId,
                        frame = frame,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = boneRot,
                        interpolation = InterpolationType.LINEAR
                    )
                )
            }
        }

        return PhysicsBakeResult(
            simulatedNodeIds = setOf(node.id),
            bakedKeyframes = keyframes,
            usedNativeJolt = NativePhysicsBridge.isJoltAvailable
        )
    }

    internal fun stepBodies(bodies: List<PhysicsSimBody>, dt: Float) {
        // 1. Integrate gravity & velocity + Floor plane collision
        for (b in bodies) {
            if (!b.isDynamic) continue
            b.velocity = Vec3(
                b.velocity.x,
                b.velocity.y + GRAVITY_Y * b.gravityScale * dt,
                b.velocity.z
            )
            b.position = b.position + b.velocity * dt

            val minY = FLOOR_Y + b.halfHeight
            if (b.position.y < minY) {
                b.position = Vec3(b.position.x, minY, b.position.z)
                val vy = if (b.velocity.y < -0.35f) -b.velocity.y * b.bounciness else 0f
                val damp = (1f - b.friction * 0.28f).coerceIn(0.2f, 1f)
                b.velocity = Vec3(b.velocity.x * damp, vy, b.velocity.z * damp)
            }
        }

        // 2. Pairwise sphere/obstacle collision impulses (Dynamic vs Static & Dynamic vs Dynamic)
        for (i in bodies.indices) {
            for (j in (i + 1) until bodies.size) {
                val a = bodies[i]
                val b = bodies[j]
                if (!a.isDynamic && !b.isDynamic) continue

                val delta = b.position - a.position
                val distSq = delta.dot(delta)
                val minDist = (a.radius + b.radius) * 0.92f
                if (distSq < minDist * minDist && distSq > 1e-6f) {
                    val dist = sqrt(distSq)
                    val normal = delta * (1f / dist)
                    val penetration = minDist - dist

                    val invMassA = if (a.isDynamic) 1f / a.mass else 0f
                    val invMassB = if (b.isDynamic) 1f / b.mass else 0f
                    val invMassSum = (invMassA + invMassB).coerceAtLeast(1e-5f)

                    // Positional separation
                    if (a.isDynamic) a.position = a.position - normal * (penetration * (invMassA / invMassSum))
                    if (b.isDynamic) b.position = b.position + normal * (penetration * (invMassB / invMassSum))

                    // Impulse resolution
                    val relVel = b.velocity - a.velocity
                    val velAlongNormal = relVel.dot(normal)
                    if (velAlongNormal < 0f) {
                        val restitution = maxOf(a.bounciness, b.bounciness)
                        val jImpulse = -(1f + restitution) * velAlongNormal / invMassSum
                        val impulse = normal * jImpulse
                        if (a.isDynamic) a.velocity = a.velocity - impulse * invMassA
                        if (b.isDynamic) b.velocity = b.velocity + impulse * invMassB
                    }
                }
            }
        }

        // 3. Re-enforce floor contact after pairwise separation so stacked bodies never sink below Y = 0
        for (b in bodies) {
            if (!b.isDynamic) continue
            val minY = FLOOR_Y + b.halfHeight
            if (b.position.y < minY) {
                b.position = Vec3(b.position.x, minY, b.position.z)
                if (b.velocity.y < 0f) {
                    b.velocity = Vec3(b.velocity.x, 0f, b.velocity.z)
                }
            }
        }
    }
}
