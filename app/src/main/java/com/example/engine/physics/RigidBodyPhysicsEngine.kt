package com.example.engine.physics

import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.PhysicsBodyType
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
    val bakedKeyframes: List<Keyframe>
)

/**
 * Lightweight 100% offline Rigid-Body Physics Engine for DraftRig 3D.
 * Simulates gravity, floor collision bounce, friction damping, and pairwise sphere/AABB collision
 * impulse between Dynamic and Static bodies, and bakes smooth trajectories onto timeline keyframes.
 */
object RigidBodyPhysicsEngine {

    private const val GRAVITY_Y = -9.81f
    private const val FLOOR_Y = 0.0f

    fun simulateAndBake(
        scene: SceneDocument,
        startFrame: Int = 0,
        endFrame: Int = scene.timeline.totalFrames,
        keyframeStep: Int = 2
    ): PhysicsBakeResult {
        val fps = scene.timeline.fps.coerceIn(15, 60)
        val dtFrame = 1f / fps.toFloat()
        val subSteps = 3
        val dt = dtFrame / subSteps.toFloat()

        val bodies = scene.nodes.mapNotNull { node ->
            val ph = node.physics ?: return@mapNotNull null
            if (!ph.enabled) return@mapNotNull null
            buildSimBody(node)
        }

        val dynamicIds = bodies.filter { it.isDynamic }.map { it.nodeId }.toSet()
        if (dynamicIds.isEmpty()) {
            return PhysicsBakeResult(emptySet(), emptyList())
        }

        val keyframes = mutableListOf<Keyframe>()
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val step = keyframeStep.coerceIn(1, 5)

        fun recordFrame(frame: Int) {
            for (body in bodies) {
                if (!body.isDynamic) continue
                keyframes += Keyframe(
                    targetNodeId = body.nodeId,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = body.position,
                    interpolation = InterpolationType.LINEAR
                )
            }
        }

        recordFrame(safeStart)

        for (frame in (safeStart + 1)..safeEnd) {
            repeat(subSteps) {
                stepBodies(bodies, dt)
            }
            if ((frame - safeStart) % step == 0 || frame == safeEnd) {
                recordFrame(frame)
            }
        }

        return PhysicsBakeResult(dynamicIds, keyframes)
    }

    private fun buildSimBody(node: SceneNode): PhysicsSimBody {
        val ph = node.physics!!
        val bounds = node.mesh?.computeLocalBounds()
        val halfX = bounds?.let { ((it.max.x - it.min.x) * 0.5f * abs(node.transform.scale.x)) } ?: 0.5f
        val halfY = bounds?.let { ((it.max.y - it.min.y) * 0.5f * abs(node.transform.scale.y)) } ?: 0.5f
        val halfZ = bounds?.let { ((it.max.z - it.min.z) * 0.5f * abs(node.transform.scale.z)) } ?: 0.5f
        val radius = maxOf(halfX, halfZ, 0.25f)
        val bottomClearance = if (bounds != null && bounds.min.y >= -0.05f) 0f else halfY.coerceAtLeast(0.15f)
        return PhysicsSimBody(
            nodeId = node.id,
            isDynamic = ph.bodyType == PhysicsBodyType.DYNAMIC,
            mass = ph.mass.coerceIn(0.1f, 500f),
            bounciness = ph.bounciness.coerceIn(0f, 0.96f),
            friction = ph.friction.coerceIn(0f, 0.98f),
            gravityScale = ph.gravityScale.coerceIn(-2f, 4f),
            radius = radius,
            halfHeight = bottomClearance,
            position = node.transform.position,
            velocity = ph.initialVelocity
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
