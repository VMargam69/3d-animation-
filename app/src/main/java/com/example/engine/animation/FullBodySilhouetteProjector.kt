package com.example.engine.animation

import com.example.engine.model.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-Kotlin 3D Forward-Kinematics & 5-Angle Perspective Silhouette Projector.
 * Projects any evaluated Full-Body 3D skeleton pose at any viewing yaw angle (0°, 45°, 90°, 135°, 180°)
 * into normalized 2D card coordinates with zero per-frame allocations when reusing [SilhouetteBuffer].
 */
object FullBodySilhouetteProjector {

    // Joint indices inside SilhouetteBuffer
    const val J_PELVIS = 0
    const val J_SPINE = 1
    const val J_NECK = 2
    const val J_HEAD = 3
    const val J_L_SHOULDER = 4
    const val J_L_ELBOW = 5
    const val J_L_WRIST = 6
    const val J_R_SHOULDER = 7
    const val J_R_ELBOW = 8
    const val J_R_WRIST = 9
    const val J_L_HIP = 10
    const val J_L_KNEE = 11
    const val J_L_ANKLE = 12
    const val J_L_TOE = 13
    const val J_R_HIP = 14
    const val J_R_KNEE = 15
    const val J_R_ANKLE = 16
    const val J_R_TOE = 17
    const val JOINT_COUNT = 18

    // Drawable limb/body segment indices for painter's-algorithm depth sorting
    const val SEG_L_THIGH = 0
    const val SEG_L_SHIN = 1
    const val SEG_L_FOOT = 2
    const val SEG_R_THIGH = 3
    const val SEG_R_SHIN = 4
    const val SEG_R_FOOT = 5
    const val SEG_TORSO = 6
    const val SEG_HEAD = 7
    const val SEG_L_UPPER_ARM = 8
    const val SEG_L_FOREARM = 9
    const val SEG_R_UPPER_ARM = 10
    const val SEG_R_FOREARM = 11
    const val SEGMENT_COUNT = 12

    /**
     * Reusable pre-allocated scratch buffer so Compose Canvas draws at ~20fps with zero GC churn.
     */
    class SilhouetteBuffer {
        // 3D world-space joint positions
        val wx = FloatArray(JOINT_COUNT)
        val wy = FloatArray(JOINT_COUNT)
        val wz = FloatArray(JOINT_COUNT)

        // 2D projected normalized coordinates: x in [-1, 1], y in [-1, 1] (top = -1, bottom = +1)
        val sx = FloatArray(JOINT_COUNT)
        val sy = FloatArray(JOINT_COUNT)
        val sz = FloatArray(JOINT_COUNT)

        // Painter's order for the 12 silhouette segments (back-to-front)
        val segDepth = FloatArray(SEGMENT_COUNT)
        val segOrder = IntArray(SEGMENT_COUNT) { it }

        // Projected forward-facing score for head [+1 = facing camera (FRONT), -1 = facing away (BACK)]
        var headFacingZ: Float = 1f
        // Projected horizontal facing direction [-1 = looking left, +1 = looking right] for 3/4 & side profile
        var headRightX: Float = 0f
        // Screen-space roll angle of head's up vector (degrees) for lying/tilting poses
        var headTiltDeg: Float = 0f
        var headRadiusNorm: Float = 0.11f

        // Facial state cached for crisp subtle cutouts on front/3-4 front angles
        var blinkAmount: Float = 0f
        var mouthOpen: Float = 0f
        var mouthSmile: Float = 0f
        var browTilt: Float = 0f
        var browRaise: Float = 0f
        var eyeWide: Float = 0f
        var eyeSquint: Float = 0f

        // Reusable 3x3 rotation matrices for FK chain (row-major 9 floats each)
        internal val mRoot = FloatArray(9)
        internal val mHips = FloatArray(9)
        internal val mSpine = FloatArray(9)
        internal val mHead = FloatArray(9)
        internal val mLArm = FloatArray(9)
        internal val mLFore = FloatArray(9)
        internal val mRArm = FloatArray(9)
        internal val mRFore = FloatArray(9)
        internal val mLThigh = FloatArray(9)
        internal val mLShin = FloatArray(9)
        internal val mRThigh = FloatArray(9)
        internal val mRShin = FloatArray(9)
        internal val mTmp = FloatArray(9)
    }

    /**
     * Evaluates the 3D pose for [animId] at [phase] and projects all 18 joints into [out]
     * as viewed from [viewYawDeg] (0°=FRONT, 45°=3/4 FRONT, 90°=SIDE, 135°=3/4 BACK, 180°=BACK).
     */
    fun project(
        animId: String,
        phase: Float,
        timeSec: Float,
        viewYawDeg: Float,
        out: SilhouetteBuffer
    ) {
        val sample = FullBodyAnimationCatalog.evaluate(animId, phase, timeSec)
        projectEvaluation(sample, viewYawDeg, out)
    }

    /**
     * Projects an already-evaluated [FullBodyEvaluationResult] into [out] at [viewYawDeg].
     */
    fun projectEvaluation(
        sample: FullBodyEvaluationResult,
        viewYawDeg: Float,
        out: SilhouetteBuffer
    ) {
        val bones = sample.boneRotations
        val rPos = sample.rootPositionDelta
        val rRot = sample.rootRotationDelta

        // 1. Build 3x3 orientation matrices down the canonical humanoid FK chain
        setEulerXYZ(out.mRoot, rRot.x, rRot.y, rRot.z)

        val hipsRot = bones["hips"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, hipsRot.x, hipsRot.y, hipsRot.z)
        mulMat3(out.mRoot, out.mTmp, out.mHips)

        val spineRot = bones["spine"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, spineRot.x, spineRot.y, spineRot.z)
        mulMat3(out.mHips, out.mTmp, out.mSpine)

        val headRot = bones["head"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, headRot.x, headRot.y, headRot.z)
        mulMat3(out.mSpine, out.mTmp, out.mHead)

        val lArmRot = bones["l_upper_arm"] ?: Vec3(0f, 0f, -6f)
        setEulerXYZ(out.mTmp, lArmRot.x, lArmRot.y, lArmRot.z)
        mulMat3(out.mSpine, out.mTmp, out.mLArm)

        val lForeRot = bones["l_forearm"] ?: Vec3(-10f, 0f, 0f)
        setEulerXYZ(out.mTmp, lForeRot.x, lForeRot.y, lForeRot.z)
        mulMat3(out.mLArm, out.mTmp, out.mLFore)

        val rArmRot = bones["r_upper_arm"] ?: Vec3(0f, 0f, 6f)
        setEulerXYZ(out.mTmp, rArmRot.x, rArmRot.y, rArmRot.z)
        mulMat3(out.mSpine, out.mTmp, out.mRArm)

        val rForeRot = bones["r_forearm"] ?: Vec3(-10f, 0f, 0f)
        setEulerXYZ(out.mTmp, rForeRot.x, rForeRot.y, rForeRot.z)
        mulMat3(out.mRArm, out.mTmp, out.mRFore)

        val lThighRot = bones["l_thigh"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, lThighRot.x, lThighRot.y, lThighRot.z)
        mulMat3(out.mHips, out.mTmp, out.mLThigh)

        val lShinRot = bones["l_shin"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, lShinRot.x, lShinRot.y, lShinRot.z)
        mulMat3(out.mLThigh, out.mTmp, out.mLShin)

        val rThighRot = bones["r_thigh"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, rThighRot.x, rThighRot.y, rThighRot.z)
        mulMat3(out.mHips, out.mTmp, out.mRThigh)

        val rShinRot = bones["r_shin"] ?: Vec3.ZERO
        setEulerXYZ(out.mTmp, rShinRot.x, rShinRot.y, rShinRot.z)
        mulMat3(out.mRThigh, out.mTmp, out.mRShin)

        // 2. Compute stylized humanoid 3D joint positions (height ~1.82m, pelvis at y = 0.96m)
        val pelX = rPos.x
        val pelY = 0.96f + rPos.y
        val pelZ = rPos.z
        out.wx[J_PELVIS] = pelX
        out.wy[J_PELVIS] = pelY
        out.wz[J_PELVIS] = pelZ

        addTransformed(out, J_PELVIS, out.mHips, 0f, 0.24f, 0f, J_SPINE)
        addTransformed(out, J_SPINE, out.mSpine, 0f, 0.30f, 0f, J_NECK)
        addTransformed(out, J_NECK, out.mHead, 0f, 0.16f, 0f, J_HEAD)

        // Shoulders & Arms (slightly stylized heroic silhouette proportions)
        addTransformed(out, J_SPINE, out.mSpine, -0.21f, 0.24f, 0f, J_L_SHOULDER)
        addTransformed(out, J_L_SHOULDER, out.mLArm, 0f, -0.29f, 0f, J_L_ELBOW)
        addTransformed(out, J_L_ELBOW, out.mLFore, 0f, -0.27f, 0f, J_L_WRIST)

        addTransformed(out, J_SPINE, out.mSpine, 0.21f, 0.24f, 0f, J_R_SHOULDER)
        addTransformed(out, J_R_SHOULDER, out.mRArm, 0f, -0.29f, 0f, J_R_ELBOW)
        addTransformed(out, J_R_ELBOW, out.mRFore, 0f, -0.27f, 0f, J_R_WRIST)

        // Hips & Legs
        addTransformed(out, J_PELVIS, out.mHips, -0.11f, -0.04f, 0f, J_L_HIP)
        addTransformed(out, J_L_HIP, out.mLThigh, 0f, -0.44f, 0f, J_L_KNEE)
        addTransformed(out, J_L_KNEE, out.mLShin, 0f, -0.43f, 0f, J_L_ANKLE)
        addTransformed(out, J_L_ANKLE, out.mLShin, 0f, -0.04f, 0.12f, J_L_TOE)

        addTransformed(out, J_PELVIS, out.mHips, 0.11f, -0.04f, 0f, J_R_HIP)
        addTransformed(out, J_R_HIP, out.mRThigh, 0f, -0.44f, 0f, J_R_KNEE)
        addTransformed(out, J_R_KNEE, out.mRShin, 0f, -0.43f, 0f, J_R_ANKLE)
        addTransformed(out, J_R_ANKLE, out.mRShin, 0f, -0.04f, 0.12f, J_R_TOE)

        // 3. Auto-frame around character's vertical center so lying/sitting/jumping poses stay centered in card
        var minY = out.wy[0]
        var maxY = out.wy[0]
        var minX = out.wx[0]
        var maxX = out.wx[0]
        for (i in 1 until JOINT_COUNT) {
            if (out.wy[i] < minY) minY = out.wy[i]
            if (out.wy[i] > maxY) maxY = out.wy[i]
            if (out.wx[i] < minX) minX = out.wx[i]
            if (out.wx[i] > maxX) maxX = out.wx[i]
        }
        val centerY = (minY + maxY) * 0.5f
        val centerX = (minX + maxX) * 0.5f

        // Rotate world around Y by -viewYawDeg (so viewYawDeg=45° shows character rotated to 3/4 front)
        val yawRad = Math.toRadians((-viewYawDeg).toDouble()).toFloat()
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        // Mild camera pitch (~5 deg) for natural 3D depth separation
        val pitchRad = Math.toRadians(5.0).toFloat()
        val cp = cos(pitchRad)
        val sp = sin(pitchRad)

        val camDist = 3.4f
        val focal = 2.95f

        // Compute head forward (+Z) and up (+Y) vectors rotated into view space for FRONT/3-4/SIDE/BACK rendering
        val headFwdX = out.mHead[2]
        val headFwdY = out.mHead[5]
        val headFwdZ = out.mHead[8]
        val hfRotX = headFwdX * cy + headFwdZ * sy
        val hfRotZ = -headFwdX * sy + headFwdZ * cy
        out.headFacingZ = (headFwdY * sp + hfRotZ * cp).coerceIn(-1f, 1f)
        out.headRightX = hfRotX.coerceIn(-1f, 1f)

        val headUpX = out.mHead[1]
        val headUpY = out.mHead[4]
        val headUpZ = out.mHead[7]
        val huRotX = headUpX * cy + headUpZ * sy
        val huRotZ = -headUpX * sy + headUpZ * cy
        val huRotY = headUpY * cp - huRotZ * sp
        val tiltRad = kotlin.math.atan2(huRotX.toDouble(), huRotY.toDouble())
        val tiltDeg = Math.toDegrees(tiltRad).toFloat()
        out.headTiltDeg = if (tiltDeg.isFinite()) tiltDeg else 0f

        for (i in 0 until JOINT_COUNT) {
            val dx = out.wx[i] - centerX
            val dy = out.wy[i] - centerY
            val dz = out.wz[i]

            val rx = dx * cy + dz * sy
            val rz1 = -dx * sy + dz * cy

            val ry = dy * cp - rz1 * sp
            val rz = dy * sp + rz1 * cp

            val depth = (camDist - rz).coerceAtLeast(1.2f)
            val scale = focal / depth

            // Normalized card space: x in [-1, 1], y in [-1, 1] (+Y downward on screen)
            val nx = (rx * scale).coerceIn(-1.25f, 1.25f)
            val ny = (-ry * scale).coerceIn(-1.25f, 1.25f)
            out.sx[i] = if (nx.isFinite()) nx else 0f
            out.sy[i] = if (ny.isFinite()) ny else 0f
            out.sz[i] = if (rz.isFinite()) rz else 0f
        }

        // Dynamic head radius scaled smoothly with head depth (~1:6.5 human head-to-body ratio)
        val headDepth = (camDist - out.sz[J_HEAD]).coerceAtLeast(1.2f)
        out.headRadiusNorm = (0.122f * (focal / headDepth)).coerceIn(0.075f, 0.175f)

        // 4. Depth-sort segments back-to-front (smaller sz = further back, larger sz = closer to viewer)
        out.segDepth[SEG_L_THIGH] = (out.sz[J_L_HIP] + out.sz[J_L_KNEE]) * 0.5f
        out.segDepth[SEG_L_SHIN] = (out.sz[J_L_KNEE] + out.sz[J_L_ANKLE]) * 0.5f
        out.segDepth[SEG_L_FOOT] = (out.sz[J_L_ANKLE] + out.sz[J_L_TOE]) * 0.5f
        out.segDepth[SEG_R_THIGH] = (out.sz[J_R_HIP] + out.sz[J_R_KNEE]) * 0.5f
        out.segDepth[SEG_R_SHIN] = (out.sz[J_R_KNEE] + out.sz[J_R_ANKLE]) * 0.5f
        out.segDepth[SEG_R_FOOT] = (out.sz[J_R_ANKLE] + out.sz[J_R_TOE]) * 0.5f
        out.segDepth[SEG_TORSO] = (out.sz[J_PELVIS] + out.sz[J_SPINE] + out.sz[J_NECK]) / 3f
        out.segDepth[SEG_HEAD] = out.sz[J_HEAD] + 0.02f
        out.segDepth[SEG_L_UPPER_ARM] = (out.sz[J_L_SHOULDER] + out.sz[J_L_ELBOW]) * 0.5f
        out.segDepth[SEG_L_FOREARM] = (out.sz[J_L_ELBOW] + out.sz[J_L_WRIST]) * 0.5f
        out.segDepth[SEG_R_UPPER_ARM] = (out.sz[J_R_SHOULDER] + out.sz[J_R_ELBOW]) * 0.5f
        out.segDepth[SEG_R_FOREARM] = (out.sz[J_R_ELBOW] + out.sz[J_R_WRIST]) * 0.5f

        for (i in 0 until SEGMENT_COUNT) out.segOrder[i] = i
        // Insertion sort on 12 ints (zero allocation)
        for (i in 1 until SEGMENT_COUNT) {
            val key = out.segOrder[i]
            val keyD = out.segDepth[key]
            var j = i - 1
            while (j >= 0 && out.segDepth[out.segOrder[j]] > keyD) {
                out.segOrder[j + 1] = out.segOrder[j]
                j--
            }
            out.segOrder[j + 1] = key
        }

        // 5. Cache facial cues
        out.blinkAmount = sample.facialState.blinkAmount
        out.mouthOpen = sample.facialState.mouthOpen
        out.mouthSmile = sample.facialState.mouthSmile
        out.browTilt = sample.facialState.browTilt
        out.browRaise = sample.facialState.browRaise
        out.eyeWide = sample.facialState.eyeWide
        out.eyeSquint = sample.facialState.eyeSquint
    }

    private fun addTransformed(
        out: SilhouetteBuffer,
        parentIdx: Int,
        m: FloatArray,
        lx: Float,
        ly: Float,
        lz: Float,
        destIdx: Int
    ) {
        out.wx[destIdx] = out.wx[parentIdx] + m[0] * lx + m[1] * ly + m[2] * lz
        out.wy[destIdx] = out.wy[parentIdx] + m[3] * lx + m[4] * ly + m[5] * lz
        out.wz[destIdx] = out.wz[parentIdx] + m[6] * lx + m[7] * ly + m[8] * lz
    }

    /**
     * Euler XYZ rotation matching DraftRig 3D bone transform order (Rz * Ry * Rx).
     */
    private fun setEulerXYZ(out: FloatArray, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        val rx = Math.toRadians(rxDeg.toDouble()).toFloat()
        val ry = Math.toRadians(ryDeg.toDouble()).toFloat()
        val rz = Math.toRadians(rzDeg.toDouble()).toFloat()
        val cx = cos(rx); val sx = sin(rx)
        val cy = cos(ry); val sy = sin(ry)
        val cz = cos(rz); val sz = sin(rz)

        out[0] = cz * cy
        out[1] = cz * sy * sx - sz * cx
        out[2] = cz * sy * cx + sz * sx

        out[3] = sz * cy
        out[4] = sz * sy * sx + cz * cx
        out[5] = sz * sy * cx - cz * sx

        out[6] = -sy
        out[7] = cy * sx
        out[8] = cy * cx
    }

    private fun mulMat3(a: FloatArray, b: FloatArray, out: FloatArray) {
        out[0] = a[0] * b[0] + a[1] * b[3] + a[2] * b[6]
        out[1] = a[0] * b[1] + a[1] * b[4] + a[2] * b[7]
        out[2] = a[0] * b[2] + a[1] * b[5] + a[2] * b[8]

        out[3] = a[3] * b[0] + a[4] * b[3] + a[5] * b[6]
        out[4] = a[3] * b[1] + a[4] * b[4] + a[5] * b[7]
        out[5] = a[3] * b[2] + a[4] * b[5] + a[5] * b[8]

        out[6] = a[6] * b[0] + a[7] * b[3] + a[8] * b[6]
        out[7] = a[6] * b[1] + a[7] * b[4] + a[8] * b[7]
        out[8] = a[6] * b[2] + a[7] * b[5] + a[8] * b[8]
    }
}
