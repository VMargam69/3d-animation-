// DraftRig 3D — Native C++17 Per-Bone Physics Chain Engine (Swing/Twist Cone Limits + Mass Taper + Body Capsule Colliders)
// 100% Original, Offline-First, MIT-Clean Implementation for Android NDK (16 KB ELF aligned)

#include <jni.h>
#include <cmath>
#include <algorithm>
#include <vector>

namespace draftrig_chain {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kDegToRad = kPi / 180.0f;
constexpr float kRadToDeg = 180.0f / kPi;

struct Vec3 {
    float x, y, z;
    inline Vec3 operator+(const Vec3& o) const { return {x + o.x, y + o.y, z + o.z}; }
    inline Vec3 operator-(const Vec3& o) const { return {x - o.x, y - o.y, z - o.z}; }
    inline Vec3 operator*(float s) const { return {x * s, y * s, z * s}; }
};

inline float dot3(const Vec3& a, const Vec3& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

inline Vec3 cross3(const Vec3& a, const Vec3& b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}

inline float lenSq3(const Vec3& v) { return dot3(v, v); }
inline float len3(const Vec3& v) { return std::sqrt(std::max(0.0f, lenSq3(v))); }

inline Vec3 normalize3(const Vec3& v, const Vec3& fallback = {0.0f, 1.0f, 0.0f}) {
    float l = len3(v);
    if (!std::isfinite(l) || l < 1e-6f) return fallback;
    return v * (1.0f / l);
}

struct Quat {
    float x, y, z, w;
};

inline Quat quatNormalize(const Quat& q) {
    float l = std::sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w);
    if (!std::isfinite(l) || l < 1e-6f) return {0.0f, 0.0f, 0.0f, 1.0f};
    float inv = 1.0f / l;
    return {q.x * inv, q.y * inv, q.z * inv, q.w * inv};
}

inline Quat quatMul(const Quat& a, const Quat& b) {
    return {
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z
    };
}

inline Quat quatFromAxisAngle(const Vec3& axis, float rad) {
    Vec3 n = normalize3(axis);
    float half = rad * 0.5f;
    float s = std::sin(half);
    return quatNormalize({n.x * s, n.y * s, n.z * s, std::cos(half)});
}

inline Quat quatFromTo(const Vec3& fromIn, const Vec3& toIn) {
    Vec3 u = normalize3(fromIn);
    Vec3 v = normalize3(toIn);
    float d = std::clamp(dot3(u, v), -1.0f, 1.0f);
    if (d > 0.99999f) return {0.0f, 0.0f, 0.0f, 1.0f};
    if (d < -0.99999f) {
        Vec3 ortho = cross3({1.0f, 0.0f, 0.0f}, u);
        if (len3(ortho) < 1e-4f) ortho = cross3({0.0f, 0.0f, 1.0f}, u);
        return quatFromAxisAngle(ortho, kPi);
    }
    Vec3 c = cross3(u, v);
    return quatNormalize({c.x, c.y, c.z, 1.0f + d});
}

// Match Math3D.createTrsMatrix rotation order Ry * Rx * Rz
inline Quat quatFromEulerDeg(const Vec3& deg) {
    float hx = deg.x * kDegToRad * 0.5f;
    float hy = deg.y * kDegToRad * 0.5f;
    float hz = deg.z * kDegToRad * 0.5f;
    Quat qx{std::sin(hx), 0.0f, 0.0f, std::cos(hx)};
    Quat qy{0.0f, std::sin(hy), 0.0f, std::cos(hy)};
    Quat qz{0.0f, 0.0f, std::sin(hz), std::cos(hz)};
    return quatNormalize(quatMul(quatMul(qy, qx), qz));
}

inline Vec3 quatToEulerDeg(const Quat& qIn) {
    Quat q = quatNormalize(qIn);
    // Rotation matrix elements for R = Ry * Rx * Rz
    float m00 = 1.0f - 2.0f * (q.y * q.y + q.z * q.z);
    float m01 = 2.0f * (q.x * q.y - q.z * q.w);
    float m02 = 2.0f * (q.x * q.z + q.y * q.w);
    float m10 = 2.0f * (q.x * q.y + q.z * q.w);
    float m11 = 1.0f - 2.0f * (q.x * q.x + q.z * q.z);
    float m12 = 2.0f * (q.y * q.z - q.x * q.w);
    float m20 = 2.0f * (q.x * q.z - q.y * q.w);
    float m22 = 1.0f - 2.0f * (q.x * q.x + q.y * q.y);

    float sinX = std::clamp(-m12, -1.0f, 1.0f);
    float rx = std::asin(sinX);
    float ry = 0.0f;
    float rz = 0.0f;
    if (std::fabs(std::cos(rx)) > 1e-4f) {
        ry = std::atan2(m02, m22);
        rz = std::atan2(m10, m11);
    } else {
        ry = std::atan2(-m20, m00);
        rz = 0.0f;
    }
    return {rx * kRadToDeg, ry * kRadToDeg, rz * kRadToDeg};
}

// Swing-Twist decomposition around local bone axis + strict analytical cone clamp
inline Quat clampSwingTwist(const Quat& qIn, const Vec3& twistAxisIn, float swingLimitDeg, float twistLimitDeg) {
    Quat q = quatNormalize(qIn);
    if (q.w < 0.0f) {
        q = {-q.x, -q.y, -q.z, -q.w};
    }
    Vec3 axis = normalize3(twistAxisIn, {0.0f, -1.0f, 0.0f});

    // Twist component: projection of vector part onto bone axis
    Vec3 r{q.x, q.y, q.z};
    float proj = dot3(r, axis);
    Quat qTwist = quatNormalize({axis.x * proj, axis.y * proj, axis.z * proj, q.w});
    Quat qTwistConj{-qTwist.x, -qTwist.y, -qTwist.z, qTwist.w};
    Quat qSwing = quatNormalize(quatMul(q, qTwistConj));

    // Clamp Twist angle
    float twistLimitRad = std::clamp(twistLimitDeg, 0.0f, 120.0f) * kDegToRad;
    float twistHalf = std::atan2(len3({qTwist.x, qTwist.y, qTwist.z}), std::max(std::fabs(qTwist.w), 1e-6f));
    float twistAngle = 2.0f * twistHalf;
    if (twistAngle > twistLimitRad) {
        float sign = (dot3({qTwist.x, qTwist.y, qTwist.z}, axis) >= 0.0f) ? 1.0f : -1.0f;
        qTwist = quatFromAxisAngle(axis, sign * twistLimitRad);
    }

    // Clamp Swing cone angle
    float swingLimitRad = std::clamp(swingLimitDeg, 1.0f, 150.0f) * kDegToRad;
    Vec3 swingVec{qSwing.x, qSwing.y, qSwing.z};
    float swingVecLen = len3(swingVec);
    float swingAngle = 2.0f * std::atan2(swingVecLen, std::max(std::fabs(qSwing.w), 1e-6f));
    if (swingAngle > swingLimitRad && swingVecLen > 1e-6f) {
        qSwing = quatFromAxisAngle(swingVec * (1.0f / swingVecLen), swingLimitRad);
    }

    return quatNormalize(quatMul(qSwing, qTwist));
}

inline Vec3 closestPointOnSegment(const Vec3& p, const Vec3& a, const Vec3& b) {
    Vec3 ab = b - a;
    float abLenSq = lenSq3(ab);
    if (abLenSq < 1e-10f) return a;
    float t = std::clamp(dot3(p - a, ab) / abLenSq, 0.0f, 1.0f);
    return a + ab * t;
}

inline Vec3 mat3MulDir(const float* m, const Vec3& d) {
    return {
        m[0] * d.x + m[4] * d.y + m[8] * d.z,
        m[1] * d.x + m[5] * d.y + m[9] * d.z,
        m[2] * d.x + m[6] * d.y + m[10] * d.z
    };
}

inline Vec3 mat3TransposeMulDir(const float* m, const Vec3& d) {
    return {
        m[0] * d.x + m[1] * d.y + m[2] * d.z,
        m[4] * d.x + m[5] * d.y + m[6] * d.z,
        m[8] * d.x + m[9] * d.y + m[10] * d.z
    };
}

} // namespace draftrig_chain

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_physics_CharacterClothNativeBridge_nativeStepPhysicsChain(
    JNIEnv* env,
    jobject /*thiz*/,
    jint boneCount,
    jfloatArray jParentWorldMat16,
    jfloatArray jRootWorldPos3,
    jfloatArray jBoneLengths,
    jfloatArray jRestLocalDirs,
    jfloatArray jTipPositions,
    jfloatArray jPrevTipPositions,
    jfloatArray jOutEulerDeg,
    jint capsuleCount,
    jfloatArray jCapsuleData,
    jfloat dt,
    jfloat swingLimitDeg,
    jfloat twistLimitDeg,
    jfloat rootMass,
    jfloat tipMass,
    jfloat damping,
    jfloat returnStrength,
    jfloat gravityY,
    jfloat windX,
    jfloat windY,
    jfloat windZ,
    jfloat groundY
) {
    using namespace draftrig_chain;

    if (boneCount <= 0 || boneCount > 16) return JNI_FALSE;
    if (!jParentWorldMat16 || !jRootWorldPos3 || !jBoneLengths || !jRestLocalDirs ||
        !jTipPositions || !jPrevTipPositions || !jOutEulerDeg) {
        return JNI_FALSE;
    }

    float parentMat[16];
    float rootPosRaw[3];
    env->GetFloatArrayRegion(jParentWorldMat16, 0, 16, parentMat);
    env->GetFloatArrayRegion(jRootWorldPos3, 0, 3, rootPosRaw);

    std::vector<float> lengths(static_cast<size_t>(boneCount));
    std::vector<float> restDirRaw(static_cast<size_t>(boneCount) * 3);
    std::vector<float> tipRaw(static_cast<size_t>(boneCount) * 3);
    std::vector<float> prevTipRaw(static_cast<size_t>(boneCount) * 3);
    std::vector<float> outEulerRaw(static_cast<size_t>(boneCount) * 3, 0.0f);

    env->GetFloatArrayRegion(jBoneLengths, 0, boneCount, lengths.data());
    env->GetFloatArrayRegion(jRestLocalDirs, 0, boneCount * 3, restDirRaw.data());
    env->GetFloatArrayRegion(jTipPositions, 0, boneCount * 3, tipRaw.data());
    env->GetFloatArrayRegion(jPrevTipPositions, 0, boneCount * 3, prevTipRaw.data());

    struct Cap { Vec3 a, b; float r; };
    std::vector<Cap> capsules;
    if (capsuleCount > 0 && jCapsuleData && env->GetArrayLength(jCapsuleData) >= capsuleCount * 7) {
        std::vector<float> raw(static_cast<size_t>(capsuleCount) * 7);
        env->GetFloatArrayRegion(jCapsuleData, 0, capsuleCount * 7, raw.data());
        capsules.reserve(static_cast<size_t>(capsuleCount));
        for (int c = 0; c < capsuleCount; ++c) {
            size_t base = static_cast<size_t>(c) * 7;
            capsules.push_back({
                {raw[base], raw[base + 1], raw[base + 2]},
                {raw[base + 3], raw[base + 4], raw[base + 5]},
                std::max(raw[base + 6], 0.01f)
            });
        }
    }

    const float safeDt = std::clamp(dt, 1.0f / 240.0f, 1.0f / 15.0f);
    const float h2 = safeDt * safeDt;
    const float safeDamp = std::clamp(damping, 0.01f, 0.95f);
    const float velDecay = std::clamp(1.0f - safeDamp * safeDt * 7.5f, 0.65f, 0.992f);
    const float safeReturn = std::clamp(returnStrength, 0.0f, 1.0f);
    const float safeRootMass = std::clamp(rootMass, 0.1f, 25.0f);
    const float safeTipMass = std::clamp(tipMass, 0.1f, 25.0f);

    Vec3 currentHead{rootPosRaw[0], rootPosRaw[1], rootPosRaw[2]};

    // Track accumulated world orientation along the chain starting from kinematic parent basis
    float basisMat[16];
    for (int i = 0; i < 16; ++i) basisMat[i] = parentMat[i];

    // Normalize columns of parent rotation basis to strip non-uniform scale
    for (int col = 0; col < 3; ++col) {
        Vec3 c = normalize3({basisMat[col * 4], basisMat[col * 4 + 1], basisMat[col * 4 + 2]});
        basisMat[col * 4] = c.x;
        basisMat[col * 4 + 1] = c.y;
        basisMat[col * 4 + 2] = c.z;
    }

    for (int b = 0; b < boneCount; ++b) {
        size_t s = static_cast<size_t>(b);
        float frac = (boneCount > 1) ? (static_cast<float>(b) / static_cast<float>(boneCount - 1)) : 0.0f;
        // Root-to-tip linear mass taper (heavier at root, lighter at tip)
        float mass = safeRootMass + (safeTipMass - safeRootMass) * frac;
        float invMass = 1.0f / std::max(mass, 0.1f);
        // Stronger return spring at root, looser flow toward tip
        float localReturn = std::clamp(safeReturn * (1.25f - 0.55f * frac), 0.02f, 0.95f);

        float boneLen = std::max(lengths[s], 0.04f);
        Vec3 restLocal = normalize3({restDirRaw[s * 3], restDirRaw[s * 3 + 1], restDirRaw[s * 3 + 2]}, {0.0f, -1.0f, 0.0f});
        Vec3 restWorldDir = normalize3(mat3MulDir(basisMat, restLocal));
        Vec3 restTip = currentHead + restWorldDir * boneLen;

        Vec3 tip{tipRaw[s * 3], tipRaw[s * 3 + 1], tipRaw[s * 3 + 2]};
        Vec3 prevTip{prevTipRaw[s * 3], prevTipRaw[s * 3 + 1], prevTipRaw[s * 3 + 2]};

        // Initialize tip cleanly if uninitialized / far from head
        if (len3(tip - currentHead) < 1e-4f || len3(tip - currentHead) > boneLen * 6.0f) {
            tip = restTip;
            prevTip = restTip;
        }

        // 1. Verlet velocity + external gravity/wind scaled by root-to-tip mass taper
        Vec3 vel = (tip - prevTip) * velDecay;
        Vec3 accel{
            windX * invMass * 0.55f,
            gravityY + windY * invMass * 0.55f,
            windZ * invMass * 0.55f
        };

        prevTip = tip;
        tip = tip + vel + accel * h2;

        // 2. Angular return spring toward rest pose
        tip = tip + (restTip - tip) * (localReturn * std::min(1.0f, safeDt * 18.0f));

        // 3. Enforce bone length constraint from currentHead
        Vec3 dirWorld = normalize3(tip - currentHead, restWorldDir);
        tip = currentHead + dirWorld * boneLen;

        // 4. Collide bone tip & midpoint against Skeleton Capsule Body Colliders + Ground Plane
        const float boneRadius = 0.014f;
        for (const auto& cap : capsules) {
            float minR = cap.r + boneRadius;
            // Midpoint check
            Vec3 mid = (currentHead + tip) * 0.5f;
            Vec3 midClosest = closestPointOnSegment(mid, cap.a, cap.b);
            Vec3 midDiff = mid - midClosest;
            float midDSq = lenSq3(midDiff);
            if (midDSq < minR * minR) {
                float d = std::sqrt(std::max(0.0f, midDSq));
                Vec3 n = (d > 1e-6f) ? (midDiff * (1.0f / d)) : Vec3{0.0f, 1.0f, 0.0f};
                tip = tip + n * ((minR - d) * 1.4f);
            }
            // Tip check
            Vec3 tipClosest = closestPointOnSegment(tip, cap.a, cap.b);
            Vec3 tipDiff = tip - tipClosest;
            float tipDSq = lenSq3(tipDiff);
            if (tipDSq < minR * minR) {
                float d = std::sqrt(std::max(0.0f, tipDSq));
                Vec3 n = (d > 1e-6f) ? (tipDiff * (1.0f / d)) : Vec3{0.0f, 1.0f, 0.0f};
                tip = tipClosest + n * (minR + 1e-4f);
            }
        }
        if (tip.y < groundY + boneRadius) {
            tip.y = groundY + boneRadius;
        }

        // Re-project onto bone length sphere after collision
        dirWorld = normalize3(tip - currentHead, restWorldDir);
        tip = currentHead + dirWorld * boneLen;

        // 5. Express achieved world direction in parent local frame & strictly clamp Swing/Twist Cone Limits
        Vec3 achievedLocal = normalize3(mat3TransposeMulDir(basisMat, dirWorld), restLocal);
        Quat qLocal = quatFromTo(restLocal, achievedLocal);
        Quat qClamped = clampSwingTwist(qLocal, restLocal, swingLimitDeg, twistLimitDeg);
        Vec3 eulerDeg = quatToEulerDeg(qClamped);

        outEulerRaw[s * 3]     = std::isfinite(eulerDeg.x) ? eulerDeg.x : 0.0f;
        outEulerRaw[s * 3 + 1] = std::isfinite(eulerDeg.y) ? eulerDeg.y : 0.0f;
        outEulerRaw[s * 3 + 2] = std::isfinite(eulerDeg.z) ? eulerDeg.z : 0.0f;

        // Recompute clamped tip & advance world rotation basis to child joint
        Quat qRebuild = quatFromEulerDeg({outEulerRaw[s * 3], outEulerRaw[s * 3 + 1], outEulerRaw[s * 3 + 2]});
        float qx = qRebuild.x, qy = qRebuild.y, qz = qRebuild.z, qw = qRebuild.w;
        float r00 = 1.0f - 2.0f * (qy * qy + qz * qz);
        float r01 = 2.0f * (qx * qy - qz * qw);
        float r02 = 2.0f * (qx * qz + qy * qw);
        float r10 = 2.0f * (qx * qy + qz * qw);
        float r11 = 1.0f - 2.0f * (qx * qx + qz * qz);
        float r12 = 2.0f * (qy * qz - qx * qw);
        float r20 = 2.0f * (qx * qz - qy * qw);
        float r21 = 2.0f * (qy * qz + qx * qw);
        float r22 = 1.0f - 2.0f * (qx * qx + qy * qy);

        // nextBasis = basisMat * R_local (column-major)
        float nextBasis[16] = {0};
        nextBasis[15] = 1.0f;
        float rCols[3][3] = {
            {r00, r10, r20},
            {r01, r11, r21},
            {r02, r12, r22}
        };
        for (int col = 0; col < 3; ++col) {
            Vec3 c = mat3MulDir(basisMat, {rCols[col][0], rCols[col][1], rCols[col][2]});
            c = normalize3(c);
            nextBasis[col * 4] = c.x;
            nextBasis[col * 4 + 1] = c.y;
            nextBasis[col * 4 + 2] = c.z;
        }
        for (int i = 0; i < 16; ++i) basisMat[i] = nextBasis[i];

        Vec3 clampedWorldDir = normalize3(mat3MulDir(basisMat, restLocal));
        tip = currentHead + clampedWorldDir * boneLen;

        tipRaw[s * 3] = tip.x;
        tipRaw[s * 3 + 1] = tip.y;
        tipRaw[s * 3 + 2] = tip.z;
        prevTipRaw[s * 3] = prevTip.x;
        prevTipRaw[s * 3 + 1] = prevTip.y;
        prevTipRaw[s * 3 + 2] = prevTip.z;

        currentHead = tip;
    }

    env->SetFloatArrayRegion(jTipPositions, 0, boneCount * 3, tipRaw.data());
    env->SetFloatArrayRegion(jPrevTipPositions, 0, boneCount * 3, prevTipRaw.data());
    env->SetFloatArrayRegion(jOutEulerDeg, 0, boneCount * 3, outEulerRaw.data());
    return JNI_TRUE;
}
