package com.example.engine.physics

import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * JNI bridge to Jolt Physics v5.2.0 (`libdraftrig_native.so`) with deterministic pure-Kotlin
 * fallbacks for JVM unit tests and non-native environments.
 */
object NativePhysicsBridge {

    const val SHAPE_BOX = 0
    const val SHAPE_SPHERE = 1
    const val SHAPE_CAPSULE = 2

    const val BODY_INPUT_STRIDE = 18
    const val RIGID_OUTPUT_STRIDE = 6
    const val RAGDOLL_BONE_COUNT = 11
    const val RAGDOLL_OUTPUT_STRIDE = 3 + RAGDOLL_BONE_COUNT * 3 // 36 floats per sampled frame

    /** Canonical 11 humanoid ragdoll bones matching CharacterMeshBuilder.createDefaultHumanoidSkeleton. */
    val RAGDOLL_BONE_IDS: List<String> = listOf(
        "hips",
        "spine",
        "head",
        "l_upper_arm",
        "l_forearm",
        "r_upper_arm",
        "r_forearm",
        "l_thigh",
        "l_shin",
        "r_thigh",
        "r_shin"
    )

    val isJoltAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeSimulateRigidBodies(
        bodyCount: Int,
        bodyParams: FloatArray,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean

    @JvmStatic
    private external fun nativeSimulateRagdoll(
        rootParams: FloatArray,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean

    fun computeSampleFrames(startFrame: Int, endFrame: Int, keyframeStep: Int): IntArray {
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val safeStep = keyframeStep.coerceIn(1, 10)
        val frames = ArrayList<Int>()
        frames.add(safeStart)
        for (f in (safeStart + 1)..safeEnd) {
            if ((f - safeStart) % safeStep == 0 || f == safeEnd) {
                frames.add(f)
            }
        }
        return frames.toIntArray()
    }

    /**
     * Simulates all packed rigid bodies using Jolt Physics when available, falling back cleanly
     * to a deterministic pure-Kotlin 3D rigid-body (position + rotation) solver otherwise.
     *
     * Output layout: `sampleCount * dynamicCount * 6` floats (`posX, posY, posZ, rotDegX, rotDegY, rotDegZ`).
     */
    fun simulateRigidBodies(
        bodyCount: Int,
        bodyParams: FloatArray,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean {
        if (bodyCount <= 0 || bodyParams.size < bodyCount * BODY_INPUT_STRIDE) return false
        if (isJoltAvailable) {
            val ok = try {
                nativeSimulateRigidBodies(
                    bodyCount = bodyCount,
                    bodyParams = bodyParams,
                    startFrame = startFrame,
                    endFrame = endFrame,
                    keyframeStep = keyframeStep,
                    fps = fps,
                    subSteps = subSteps,
                    outSamples = outSamples
                )
            } catch (_: Throwable) {
                false
            }
            if (ok) return true
        }
        return simulateRigidBodiesKotlin(
            bodyCount = bodyCount,
            bodyParams = bodyParams,
            startFrame = startFrame,
            endFrame = endFrame,
            keyframeStep = keyframeStep,
            fps = fps,
            subSteps = subSteps,
            outSamples = outSamples
        )
    }

    /**
     * Simulates an articulated 11-bone humanoid ragdoll above `y = 0` using Jolt Physics when
     * available, falling back cleanly to a deterministic pure-Kotlin ragdoll solver on JVM.
     *
     * Output layout: `sampleCount * 36` floats (`rootPos(3) + 11 * boneEulerDeg(3)`).
     */
    fun simulateRagdoll(
        rootPos: Vec3,
        rootRotDeg: Vec3,
        impulse: Vec3,
        heightScale: Float,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean {
        val sampleFrames = computeSampleFrames(startFrame, endFrame, keyframeStep)
        if (outSamples.size < sampleFrames.size * RAGDOLL_OUTPUT_STRIDE) return false

        val rootParams = floatArrayOf(
            rootPos.x, rootPos.y, rootPos.z,
            rootRotDeg.x, rootRotDeg.y, rootRotDeg.z,
            impulse.x, impulse.y, impulse.z,
            heightScale.coerceIn(0.35f, 3.0f)
        )

        if (isJoltAvailable) {
            val ok = try {
                nativeSimulateRagdoll(
                    rootParams = rootParams,
                    startFrame = startFrame,
                    endFrame = endFrame,
                    keyframeStep = keyframeStep,
                    fps = fps,
                    subSteps = subSteps,
                    outSamples = outSamples
                )
            } catch (_: Throwable) {
                false
            }
            if (ok) return true
        }
        return simulateRagdollKotlin(
            rootPos = rootPos,
            impulse = impulse,
            heightScale = heightScale.coerceIn(0.35f, 3.0f),
            startFrame = startFrame,
            endFrame = endFrame,
            keyframeStep = keyframeStep,
            fps = fps,
            subSteps = subSteps,
            outSamples = outSamples
        )
    }

    private class KotlinRigidState(
        val isDynamic: Boolean,
        val mass: Float,
        val restitution: Float,
        val friction: Float,
        val gravityScale: Float,
        val halfX: Float,
        val halfY: Float,
        val halfZ: Float,
        val radius: Float,
        var px: Float,
        var py: Float,
        var pz: Float,
        var rx: Float,
        var ry: Float,
        var rz: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        var wx: Float,
        var wy: Float,
        var wz: Float
    )

    internal fun simulateRigidBodiesKotlin(
        bodyCount: Int,
        bodyParams: FloatArray,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean {
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val safeStep = keyframeStep.coerceIn(1, 10)
        val safeFps = fps.coerceIn(15, 60)
        val safeSubSteps = subSteps.coerceIn(1, 8)
        val dt = 1f / (safeFps * safeSubSteps).toFloat()

        val states = ArrayList<KotlinRigidState>(bodyCount)
        val dynamicIndices = ArrayList<Int>()
        for (i in 0 until bodyCount) {
            val base = i * BODY_INPUT_STRIDE
            val isDynamic = bodyParams[base + 1] > 0.5f
            val hx = bodyParams[base + 6].coerceAtLeast(0.05f)
            val hy = bodyParams[base + 7].coerceAtLeast(0.05f)
            val hz = bodyParams[base + 8].coerceAtLeast(0.05f)
            val radius = maxOf(hx, hz, 0.2f)
            val vx = bodyParams[base + 15]
            val vy = bodyParams[base + 16]
            val vz = bodyParams[base + 17]
            val st = KotlinRigidState(
                isDynamic = isDynamic,
                mass = bodyParams[base + 2].coerceIn(0.1f, 500f),
                restitution = bodyParams[base + 3].coerceIn(0f, 0.96f),
                friction = bodyParams[base + 4].coerceIn(0f, 0.98f),
                gravityScale = bodyParams[base + 5].coerceIn(-2f, 4f),
                halfX = hx,
                halfY = hy,
                halfZ = hz,
                radius = radius,
                px = bodyParams[base + 9],
                py = bodyParams[base + 10],
                pz = bodyParams[base + 11],
                rx = bodyParams[base + 12],
                ry = bodyParams[base + 13],
                rz = bodyParams[base + 14],
                vx = vx,
                vy = vy,
                vz = vz,
                wx = vz * 14f,
                wy = 0f,
                wz = -vx * 14f
            )
            states.add(st)
            if (isDynamic) dynamicIndices.add(i)
        }

        val dynCount = dynamicIndices.size
        if (dynCount == 0) return false
        val sampleCount = computeSampleFrames(safeStart, safeEnd, safeStep).size
        if (outSamples.size < sampleCount * dynCount * RIGID_OUTPUT_STRIDE) return false

        var sampleIdx = 0
        fun recordSample() {
            if (sampleIdx >= sampleCount) return
            for (d in 0 until dynCount) {
                val st = states[dynamicIndices[d]]
                val outBase = (sampleIdx * dynCount + d) * RIGID_OUTPUT_STRIDE
                outSamples[outBase + 0] = sanitize(st.px)
                outSamples[outBase + 1] = sanitize(st.py)
                outSamples[outBase + 2] = sanitize(st.pz)
                outSamples[outBase + 3] = wrapDeg(st.rx)
                outSamples[outBase + 4] = wrapDeg(st.ry)
                outSamples[outBase + 5] = wrapDeg(st.rz)
            }
            sampleIdx++
        }

        recordSample()

        for (frame in (safeStart + 1)..safeEnd) {
            repeat(safeSubSteps) {
                // 1. Gravity, linear/angular integration, floor contact with tumble torque
                for (b in states) {
                    if (!b.isDynamic) continue
                    b.vy += -9.81f * b.gravityScale * dt
                    b.px += b.vx * dt
                    b.py += b.vy * dt
                    b.pz += b.vz * dt

                    b.rx = wrapDeg(b.rx + b.wx * dt)
                    b.ry = wrapDeg(b.ry + b.wy * dt)
                    b.rz = wrapDeg(b.rz + b.wz * dt)

                    // Effective vertical support half-height accounts for box tilt
                    val radX = b.rx * (PI.toFloat() / 180f)
                    val radZ = b.rz * (PI.toFloat() / 180f)
                    val effHalfY = maxOf(
                        b.halfY * abs(cos(radX) * cos(radZ)) +
                            b.halfX * abs(sin(radZ)) +
                            b.halfZ * abs(sin(radX)),
                        minOf(b.halfX, b.halfY, b.halfZ)
                    )

                    if (b.py < effHalfY) {
                        val impactSpeed = -b.vy
                        b.py = effHalfY
                        val nextVy = if (b.vy < -0.35f) -b.vy * b.restitution else 0f
                        val damp = (1f - b.friction * 0.28f).coerceIn(0.2f, 1f)
                        b.vx *= damp
                        b.vy = nextVy
                        b.vz *= damp

                        // Tangential rolling/tumble torque from horizontal slip & tilted edge bounce
                        b.wx = b.wx * 0.88f + (b.vz / b.radius.coerceAtLeast(0.15f)) * 22f * b.friction
                        b.wz = b.wz * 0.88f - (b.vx / b.radius.coerceAtLeast(0.15f)) * 22f * b.friction
                        b.wy *= 0.86f
                        if (impactSpeed > 0.5f && (abs(b.rx) > 1f || abs(b.rz) > 1f)) {
                            b.wx += -sin(radX) * impactSpeed * 18f
                            b.wz += -sin(radZ) * impactSpeed * 18f
                        }
                    } else {
                        b.wx *= 0.996f
                        b.wy *= 0.996f
                        b.wz *= 0.996f
                    }
                }

                // 2. Pairwise sphere/OBB separation + linear & angular collision impulse
                for (i in states.indices) {
                    for (j in (i + 1) until states.size) {
                        val a = states[i]
                        val b = states[j]
                        if (!a.isDynamic && !b.isDynamic) continue
                        val dx = b.px - a.px
                        val dy = b.py - a.py
                        val dz = b.pz - a.pz
                        val distSq = dx * dx + dy * dy + dz * dz
                        val minDist = (a.radius + b.radius) * 0.92f
                        if (distSq < minDist * minDist && distSq > 1e-6f) {
                            val dist = sqrt(distSq)
                            val nx = dx / dist
                            val ny = dy / dist
                            val nz = dz / dist
                            val pen = minDist - dist

                            val invA = if (a.isDynamic) 1f / a.mass else 0f
                            val invB = if (b.isDynamic) 1f / b.mass else 0f
                            val invSum = (invA + invB).coerceAtLeast(1e-5f)

                            if (a.isDynamic) {
                                val s = pen * (invA / invSum)
                                a.px -= nx * s; a.py -= ny * s; a.pz -= nz * s
                            }
                            if (b.isDynamic) {
                                val s = pen * (invB / invSum)
                                b.px += nx * s; b.py += ny * s; b.pz += nz * s
                            }

                            val rvx = b.vx - a.vx
                            val rvy = b.vy - a.vy
                            val rvz = b.vz - a.vz
                            val vn = rvx * nx + rvy * ny + rvz * nz
                            if (vn < 0f) {
                                val e = maxOf(a.restitution, b.restitution)
                                val jImp = -(1f + e) * vn / invSum
                                if (a.isDynamic) {
                                    a.vx -= nx * jImp * invA
                                    a.vy -= ny * jImp * invA
                                    a.vz -= nz * jImp * invA
                                    a.wx += (nz * jImp * invA) * 35f
                                    a.wy += (nx * jImp * invA) * 20f
                                    a.wz -= (nx * jImp * invA) * 35f
                                }
                                if (b.isDynamic) {
                                    b.vx += nx * jImp * invB
                                    b.vy += ny * jImp * invB
                                    b.vz += nz * jImp * invB
                                    b.wx -= (nz * jImp * invB) * 35f
                                    b.wy -= (nx * jImp * invB) * 20f
                                    b.wz += (nx * jImp * invB) * 35f
                                }
                            }
                        }
                    }
                }

                // 3. Re-enforce floor contact after pairwise separation
                for (b in states) {
                    if (!b.isDynamic) continue
                    val floorClamp = minOf(b.halfX, b.halfY, b.halfZ)
                    if (b.py < floorClamp) {
                        b.py = floorClamp
                        if (b.vy < 0f) b.vy = 0f
                    }
                }
            }
            if ((frame - safeStart) % safeStep == 0 || frame == safeEnd) {
                recordSample()
            }
        }
        return true
    }

    internal fun simulateRagdollKotlin(
        rootPos: Vec3,
        impulse: Vec3,
        heightScale: Float,
        startFrame: Int,
        endFrame: Int,
        keyframeStep: Int,
        fps: Int,
        subSteps: Int,
        outSamples: FloatArray
    ): Boolean {
        val safeStart = startFrame.coerceAtLeast(0)
        val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
        val safeStep = keyframeStep.coerceIn(1, 10)
        val safeFps = fps.coerceIn(15, 60)
        val safeSubSteps = subSteps.coerceIn(1, 8)
        val dt = 1f / (safeFps * safeSubSteps).toFloat()

        val sampleCount = computeSampleFrames(safeStart, safeEnd, safeStep).size
        if (outSamples.size < sampleCount * RAGDOLL_OUTPUT_STRIDE) return false

        val h = heightScale.coerceIn(0.35f, 3.0f)
        val pelvisRestY = 0.92f * h
        val pelvisFloorY = 0.14f * h

        // Determine fall direction from knockback impulse
        val impMag = sqrt(impulse.x * impulse.x + impulse.z * impulse.z)
        val fallDirX = if (impMag > 1e-3f) impulse.x / impMag else 0f
        val fallDirZ = if (impMag > 1e-3f) impulse.z / impMag else -1f
        val fallYawRad = atan2(fallDirX, fallDirZ)
        val fallForwardSign = if (fallDirZ <= 0f) -1f else 1f

        var px = rootPos.x
        var py = rootPos.y + pelvisRestY
        var pz = rootPos.z
        var vx = impulse.x * 0.48f
        var vy = impulse.y * 0.35f
        var vz = impulse.z * 0.48f

        var hipsPitch = 0f
        var hipsRoll = 0f
        var hipsPitchVel = fallForwardSign * (75f + impMag * 18f)
        var hipsRollVel = fallDirX * 45f

        var sampleIdx = 0
        var elapsedSec = 0f

        fun recordSample() {
            if (sampleIdx >= sampleCount) return
            val base = sampleIdx * RAGDOLL_OUTPUT_STRIDE
            outSamples[base + 0] = sanitize(px)
            outSamples[base + 1] = sanitize(py - pelvisRestY)
            outSamples[base + 2] = sanitize(pz)

            // Normalized fall progress (0 = standing, 1 = on ground)
            val fallProgress = ((pelvisRestY + rootPos.y - py) / (pelvisRestY - pelvisFloorY).coerceAtLeast(0.1f))
                .coerceIn(0f, 1.15f)
            val settleOsc = sin(elapsedSec * 7.5f) * (1f / (1f + elapsedSec * 2.2f))

            // 11 bone local rotations (Euler XYZ degrees, within realistic anatomical limits)
            val boneRots = arrayOf(
                // 0: hips
                floatArrayOf(hipsPitch.coerceIn(-92f, 92f), (fallYawRad * 12f).coerceIn(-45f, 45f), hipsRoll.coerceIn(-75f, 75f)),
                // 1: spine
                floatArrayOf((fallForwardSign * 18f * fallProgress + settleOsc * 8f).coerceIn(-35f, 35f), (settleOsc * 6f).coerceIn(-30f, 30f), (hipsRoll * 0.25f).coerceIn(-30f, 30f)),
                // 2: head
                floatArrayOf((fallForwardSign * 24f * fallProgress - settleOsc * 12f).coerceIn(-40f, 40f), (settleOsc * 10f).coerceIn(-40f, 40f), (hipsRoll * 0.2f).coerceIn(-35f, 35f)),
                // 3: l_upper_arm
                floatArrayOf((-28f * fallProgress + settleOsc * 18f).coerceIn(-75f, 75f), 0f, (-48f * fallProgress - 8f).coerceIn(-75f, 15f)),
                // 4: l_forearm
                floatArrayOf((-36f * fallProgress - abs(settleOsc) * 14f).coerceIn(-65f, 10f), 0f, (8f * fallProgress).coerceIn(-25f, 25f)),
                // 5: r_upper_arm
                floatArrayOf((-22f * fallProgress - settleOsc * 16f).coerceIn(-75f, 75f), 0f, (52f * fallProgress + 8f).coerceIn(-15f, 75f)),
                // 6: r_forearm
                floatArrayOf((-30f * fallProgress - abs(settleOsc) * 12f).coerceIn(-65f, 10f), 0f, (-10f * fallProgress).coerceIn(-25f, 25f)),
                // 7: l_thigh
                floatArrayOf((24f * fallProgress + settleOsc * 10f).coerceIn(-65f, 65f), 0f, (-12f * fallProgress).coerceIn(-45f, 45f)),
                // 8: l_shin
                floatArrayOf((38f * fallProgress + abs(settleOsc) * 10f).coerceIn(-10f, 65f), 0f, 0f),
                // 9: r_thigh
                floatArrayOf((18f * fallProgress - settleOsc * 10f).coerceIn(-65f, 65f), 0f, (14f * fallProgress).coerceIn(-45f, 45f)),
                // 10: r_shin
                floatArrayOf((28f * fallProgress + abs(settleOsc) * 8f).coerceIn(-10f, 65f), 0f, 0f)
            )

            for (b in 0 until RAGDOLL_BONE_COUNT) {
                val off = base + 3 + b * 3
                outSamples[off + 0] = sanitize(boneRots[b][0])
                outSamples[off + 1] = sanitize(boneRots[b][1])
                outSamples[off + 2] = sanitize(boneRots[b][2])
            }
            sampleIdx++
        }

        recordSample()

        for (frame in (safeStart + 1)..safeEnd) {
            repeat(safeSubSteps) {
                elapsedSec += dt
                vy += -9.81f * dt
                px += vx * dt
                py += vy * dt
                pz += vz * dt

                hipsPitch = (hipsPitch + hipsPitchVel * dt).coerceIn(-88f, 88f)
                hipsRoll = (hipsRoll + hipsRollVel * dt).coerceIn(-65f, 65f)

                if (py < pelvisFloorY) {
                    py = pelvisFloorY
                    vy = if (vy < -0.5f) -vy * 0.16f else 0f
                    vx *= 0.82f
                    vz *= 0.82f
                    hipsPitchVel *= 0.78f
                    hipsRollVel *= 0.78f
                } else {
                    hipsPitchVel *= 0.992f
                    hipsRollVel *= 0.992f
                }
            }
            if ((frame - safeStart) % safeStep == 0 || frame == safeEnd) {
                recordSample()
            }
        }
        return true
    }

    private fun sanitize(v: Float): Float = if (v.isFinite()) v else 0f

    private fun wrapDeg(deg: Float): Float {
        if (!deg.isFinite()) return 0f
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
