#include <jni.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

namespace draftrig_turbo {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kDegToRad = kPi / 180.0f;
constexpr float kRadToDeg = 180.0f / kPi;
constexpr int kMaxBones = 128;
constexpr int kMaxCachedBvhs = 32;

struct Vec3 {
    float x, y, z;
};

static inline Vec3 vAdd(Vec3 a, Vec3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
static inline Vec3 vSub(Vec3 a, Vec3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
static inline Vec3 vMul(Vec3 a, float s) { return {a.x * s, a.y * s, a.z * s}; }
static inline float vDot(Vec3 a, Vec3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static inline Vec3 vCross(Vec3 a, Vec3 b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}
static inline float vLen(Vec3 a) { return std::sqrt(a.x * a.x + a.y * a.y + a.z * a.z); }
static inline Vec3 vNorm(Vec3 a) {
    float l = vLen(a);
    if (l > 1e-6f) {
        float inv = 1.0f / l;
        return {a.x * inv, a.y * inv, a.z * inv};
    }
    return {0.0f, 1.0f, 0.0f};
}
static inline float clampF(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}
static inline float mixF(float a, float b, float t) {
    return a + (b - a) * t;
}
static inline float smoothstepF(float e0, float e1, float x) {
    float d = e1 - e0;
    if (std::fabs(d) < 1e-6f) return x >= e1 ? 1.0f : 0.0f;
    float t = clampF((x - e0) / d, 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

static inline void setIdentityMat4(float* m) {
    std::memset(m, 0, 16 * sizeof(float));
    m[0] = 1.0f;
    m[5] = 1.0f;
    m[10] = 1.0f;
    m[15] = 1.0f;
}

// Exact match to Math3D.createTrsMatrix (column-major, Ry * Rx * Rz)
static inline void createTrsMat4(
    float px, float py, float pz,
    float rxDeg, float ryDeg, float rzDeg,
    float sx, float sy, float sz,
    float* out
) {
    const float rx = rxDeg * kDegToRad;
    const float ry = ryDeg * kDegToRad;
    const float rz = rzDeg * kDegToRad;
    const float cx = std::cos(rx), sX = std::sin(rx);
    const float cy = std::cos(ry), sY = std::sin(ry);
    const float cz = std::cos(rz), sZ = std::sin(rz);

    out[0] = (cy * cz + sY * sX * sZ) * sx;
    out[1] = (cx * sZ) * sx;
    out[2] = (-sY * cz + cy * sX * sZ) * sx;
    out[3] = 0.0f;

    out[4] = (-cy * sZ + sY * sX * cz) * sy;
    out[5] = (cx * cz) * sy;
    out[6] = (sY * sZ + cy * sX * cz) * sy;
    out[7] = 0.0f;

    out[8] = (sY * cx) * sz;
    out[9] = (-sX) * sz;
    out[10] = (cy * cx) * sz;
    out[11] = 0.0f;

    out[12] = px;
    out[13] = py;
    out[14] = pz;
    out[15] = 1.0f;
}

static inline void mulMat4(const float* a, const float* b, float* out) {
    float r[16];
    for (int col = 0; col < 4; ++col) {
        const float b0 = b[col * 4 + 0];
        const float b1 = b[col * 4 + 1];
        const float b2 = b[col * 4 + 2];
        const float b3 = b[col * 4 + 3];
        r[col * 4 + 0] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3;
        r[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3;
        r[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
        r[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
    }
    std::memcpy(out, r, 16 * sizeof(float));
}

static inline bool invertMat4(const float* m, float* invOut) {
    float inv[16];
    inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] +
             m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
    inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] -
             m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
    inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] +
             m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
    inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] -
              m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];

    inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] -
             m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
    inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] +
             m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
    inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] -
             m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
    inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] +
              m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];

    inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] +
             m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
    inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] -
             m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
    inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] +
              m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
    inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] -
              m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];

    inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] -
             m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
    inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] +
             m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
    inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] -
              m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
    inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] +
              m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];

    float det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
    if (!std::isfinite(det) || std::fabs(det) < 1e-8f) {
        setIdentityMat4(invOut);
        return false;
    }
    const float invDet = 1.0f / det;
    for (int i = 0; i < 16; ++i) invOut[i] = inv[i] * invDet;
    return true;
}

static inline Vec3 transformPointMat4(const float* m, Vec3 p) {
    return {
        m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12],
        m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13],
        m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
    };
}

// Decompose 3x3 rotation matrix (column-major inside 4x4) back to Euler Ry*Rx*Rz degrees
static inline Vec3 mat4ToEulerDegYXZ(const float* m) {
    const float sinX = clampF(-m[9], -1.0f, 1.0f);
    const float rx = std::asin(sinX);
    const float cx = std::cos(rx);
    float ry, rz;
    if (std::fabs(cx) > 1e-4f) {
        ry = std::atan2(m[8], m[10]);
        rz = std::atan2(m[1], m[5]);
    } else {
        ry = std::atan2(-m[2], m[0]);
        rz = 0.0f;
    }
    return {rx * kRadToDeg, ry * kRadToDeg, rz * kRadToDeg};
}

// Compute 3x3 rotation matrix aligning unit vector u -> unit vector v (stored in column-major 4x4)
static inline void rotationAlignMat4(Vec3 u, Vec3 v, float* out) {
    setIdentityMat4(out);
    u = vNorm(u);
    v = vNorm(v);
    float c = clampF(vDot(u, v), -1.0f, 1.0f);
    if (c > 0.99999f) return;
    Vec3 axis;
    float angle;
    if (c < -0.99999f) {
        Vec3 ortho = (std::fabs(u.x) < 0.8f) ? Vec3{1.0f, 0.0f, 0.0f} : Vec3{0.0f, 1.0f, 0.0f};
        axis = vNorm(vCross(u, ortho));
        angle = kPi;
    } else {
        axis = vNorm(vCross(u, v));
        angle = std::acos(c);
    }
    const float s = std::sin(angle);
    const float co = std::cos(angle);
    const float t = 1.0f - co;
    const float x = axis.x, y = axis.y, z = axis.z;
    out[0] = t * x * x + co;      out[4] = t * x * y - s * z; out[8] = t * x * z + s * y;
    out[1] = t * x * y + s * z;   out[5] = t * y * y + co;    out[9] = t * y * z - s * x;
    out[2] = t * x * z - s * y;   out[6] = t * y * z + s * x; out[10] = t * z * z + co;
}

static inline void packDualQuatInPlace(float* palette, int maxBones) {
    for (int i = 0; i < maxBones; ++i) {
        float* m = palette + i * 16;
        float c0x = m[0], c0y = m[1], c0z = m[2];
        float c1x = m[4], c1y = m[5], c1z = m[6];
        float c2x = m[8], c2y = m[9], c2z = m[10];
        float l0 = std::sqrt(c0x * c0x + c0y * c0y + c0z * c0z);
        float l1 = std::sqrt(c1x * c1x + c1y * c1y + c1z * c1z);
        float l2 = std::sqrt(c2x * c2x + c2y * c2y + c2z * c2z);
        if (l0 > 1e-6f) { float inv = 1.0f / l0; c0x *= inv; c0y *= inv; c0z *= inv; }
        if (l1 > 1e-6f) { float inv = 1.0f / l1; c1x *= inv; c1y *= inv; c1z *= inv; }
        if (l2 > 1e-6f) { float inv = 1.0f / l2; c2x *= inv; c2y *= inv; c2z *= inv; }

        float rx, ry, rz, rw;
        float trace = c0x + c1y + c2z;
        if (trace > 0.0f) {
            float s = std::sqrt(trace + 1.0f) * 2.0f;
            rw = 0.25f * s;
            rx = (c1z - c2y) / s;
            ry = (c2x - c0z) / s;
            rz = (c0y - c1x) / s;
        } else if (c0x > c1y && c0x > c2z) {
            float s = std::sqrt(1.0f + c0x - c1y - c2z) * 2.0f;
            rw = (c1z - c2y) / s;
            rx = 0.25f * s;
            ry = (c1x + c0y) / s;
            rz = (c2x + c0z) / s;
        } else if (c1y > c2z) {
            float s = std::sqrt(1.0f + c1y - c0x - c2z) * 2.0f;
            rw = (c2x - c0z) / s;
            rx = (c1x + c0y) / s;
            ry = 0.25f * s;
            rz = (c2y + c1z) / s;
        } else {
            float s = std::sqrt(1.0f + c2z - c0x - c1y) * 2.0f;
            rw = (c0y - c1x) / s;
            rx = (c2x + c0z) / s;
            ry = (c2y + c1z) / s;
            rz = 0.25f * s;
        }
        float qLen = std::sqrt(rx * rx + ry * ry + rz * rz + rw * rw);
        if (qLen > 1e-6f) {
            float inv = 1.0f / qLen;
            rx *= inv; ry *= inv; rz *= inv; rw *= inv;
        } else {
            rx = 0.0f; ry = 0.0f; rz = 0.0f; rw = 1.0f;
        }
        const float tx = m[12], ty = m[13], tz = m[14];
        const float dx = 0.5f * (tx * rw + ty * rz - tz * ry);
        const float dy = 0.5f * (-tx * rz + ty * rw + tz * rx);
        const float dz = 0.5f * (tx * ry - ty * rx + tz * rw);
        const float dw = -0.5f * (tx * rx + ty * ry + tz * rz);

        std::memset(m, 0, 16 * sizeof(float));
        m[0] = rx; m[1] = ry; m[2] = rz; m[3] = rw;
        m[4] = dx; m[5] = dy; m[6] = dz; m[7] = dw;
        m[10] = 1.0f;
        m[15] = 1.0f;
    }
}

static void evaluateFk(
    int boneCount,
    const int* parentIndices,
    const float* localOffsets,
    const float* rotDeg,
    float* outWorld
) {
    uint8_t state[kMaxBones];
    std::memset(state, 0, sizeof(state));

    auto evalOne = [&](auto&& self, int idx) -> void {
        if (idx < 0 || idx >= boneCount) return;
        if (state[idx] == 2) return;
        if (state[idx] == 1) {
            setIdentityMat4(outWorld + idx * 16);
            return;
        }
        state[idx] = 1;
        float local[16];
        createTrsMat4(
            localOffsets[idx * 3 + 0], localOffsets[idx * 3 + 1], localOffsets[idx * 3 + 2],
            rotDeg[idx * 3 + 0], rotDeg[idx * 3 + 1], rotDeg[idx * 3 + 2],
            1.0f, 1.0f, 1.0f,
            local
        );
        int p = parentIndices[idx];
        if (p >= 0 && p < boneCount && p != idx) {
            self(self, p);
            mulMat4(outWorld + p * 16, local, outWorld + idx * 16);
        } else {
            std::memcpy(outWorld + idx * 16, local, 16 * sizeof(float));
        }
        state[idx] = 2;
    };

    for (int i = 0; i < boneCount; ++i) {
        evalOne(evalOne, i);
    }
}

static void solveFabrikChain(
    int boneCount,
    const int* parentIndices,
    const float* localOffsets,
    const float* boneLengths,
    float* poseRotDeg,
    float* poseWorld,
    const int* chain,
    int chainLen,
    Vec3 target,
    float influence
) {
    if (chainLen < 2 || chainLen > 16) return;
    Vec3 pts[17];
    float segLen[16];
    float totalReach = 0.0f;

    for (int k = 0; k < chainLen; ++k) {
        int b = chain[k];
        if (b < 0 || b >= boneCount) return;
        pts[k] = transformPointMat4(poseWorld + b * 16, {0.0f, 0.0f, 0.0f});
    }
    // End effector tip
    int lastB = chain[chainLen - 1];
    float tipL = boneLengths[lastB] > 1e-4f ? boneLengths[lastB] : 0.15f;
    pts[chainLen] = transformPointMat4(poseWorld + lastB * 16, {0.0f, tipL, 0.0f});

    for (int k = 0; k < chainLen; ++k) {
        segLen[k] = std::max(1e-4f, vLen(vSub(pts[k + 1], pts[k])));
        totalReach += segLen[k];
    }

    Vec3 rootPos = pts[0];
    Vec3 blendTarget = vAdd(pts[chainLen], vMul(vSub(target, pts[chainLen]), clampF(influence, 0.0f, 1.0f)));
    float distToTarget = vLen(vSub(blendTarget, rootPos));
    if (distToTarget >= totalReach * 0.999f) {
        Vec3 dir = vNorm(vSub(blendTarget, rootPos));
        for (int k = 0; k < chainLen; ++k) {
            pts[k + 1] = vAdd(pts[k], vMul(dir, segLen[k]));
        }
    } else {
        for (int iter = 0; iter < 10; ++iter) {
            if (vLen(vSub(pts[chainLen], blendTarget)) < 1e-4f) break;
            // Backward
            pts[chainLen] = blendTarget;
            for (int k = chainLen - 1; k >= 0; --k) {
                Vec3 d = vNorm(vSub(pts[k], pts[k + 1]));
                pts[k] = vAdd(pts[k + 1], vMul(d, segLen[k]));
            }
            // Forward
            pts[0] = rootPos;
            for (int k = 0; k < chainLen; ++k) {
                Vec3 d = vNorm(vSub(pts[k + 1], pts[k]));
                pts[k + 1] = vAdd(pts[k], vMul(d, segLen[k]));
            }
        }
    }

    // Extract local bone rotations along the solved chain
    for (int k = 0; k < chainLen; ++k) {
        int b = chain[k];
        Vec3 curHead = transformPointMat4(poseWorld + b * 16, {0.0f, 0.0f, 0.0f});
        Vec3 curTail = (k + 1 < chainLen)
            ? transformPointMat4(poseWorld + chain[k + 1] * 16, {0.0f, 0.0f, 0.0f})
            : transformPointMat4(poseWorld + b * 16, {0.0f, tipL, 0.0f});
        Vec3 curDir = vSub(curTail, curHead);
        Vec3 desDir = vSub(pts[k + 1], pts[k]);
        if (vLen(curDir) < 1e-5f || vLen(desDir) < 1e-5f) continue;

        float deltaW[16];
        rotationAlignMat4(curDir, desDir, deltaW);
        float newWorld[16];
        mulMat4(deltaW, poseWorld + b * 16, newWorld);

        int p = parentIndices[b];
        float localMat[16];
        if (p >= 0 && p < boneCount && p != b) {
            float invP[16];
            invertMat4(poseWorld + p * 16, invP);
            mulMat4(invP, newWorld, localMat);
        } else {
            std::memcpy(localMat, newWorld, 16 * sizeof(float));
        }
        Vec3 euler = mat4ToEulerDegYXZ(localMat);
        poseRotDeg[b * 3 + 0] = clampF(euler.x, -175.0f, 175.0f);
        poseRotDeg[b * 3 + 1] = clampF(euler.y, -175.0f, 175.0f);
        poseRotDeg[b * 3 + 2] = clampF(euler.z, -175.0f, 175.0f);
        evaluateFk(boneCount, parentIndices, localOffsets, poseRotDeg, poseWorld);
    }
}

static void solveTwoBoneIk(
    int boneCount,
    const int* parentIndices,
    const float* localOffsets,
    const float* boneLengths,
    float* poseRotDeg,
    float* poseWorld,
    const int* chain,
    int chainLen,
    Vec3 target,
    Vec3 poleDir,
    float influence
) {
    if (chainLen < 2) return;
    int b0 = chain[0];
    int b1 = chain[1];
    if (b0 < 0 || b0 >= boneCount || b1 < 0 || b1 >= boneCount) return;

    Vec3 p0 = transformPointMat4(poseWorld + b0 * 16, {0.0f, 0.0f, 0.0f});
    Vec3 p1 = transformPointMat4(poseWorld + b1 * 16, {0.0f, 0.0f, 0.0f});
    Vec3 p2 = (chainLen >= 3 && chain[2] >= 0 && chain[2] < boneCount)
        ? transformPointMat4(poseWorld + chain[2] * 16, {0.0f, 0.0f, 0.0f})
        : transformPointMat4(poseWorld + b1 * 16, {0.0f, std::max(0.12f, boneLengths[b1]), 0.0f});

    float l1 = std::max(1e-4f, vLen(vSub(p1, p0)));
    float l2 = std::max(1e-4f, vLen(vSub(p2, p1)));
    float inf = clampF(influence, 0.0f, 1.0f);
    Vec3 effTarget = vAdd(p2, vMul(vSub(target, p2), inf));

    Vec3 toT = vSub(effTarget, p0);
    float maxReach = (l1 + l2) * 0.999f;
    float minReach = std::max(0.01f, std::fabs(l1 - l2) + 0.01f);
    float d = clampF(vLen(toT), minReach, maxReach);
    Vec3 dirT = vNorm(toT);

    // Pole plane normal
    Vec3 pole = vLen(poleDir) > 1e-4f ? vNorm(poleDir) : Vec3{0.0f, 0.0f, 1.0f};
    Vec3 bendAxis = vSub(pole, vMul(dirT, vDot(pole, dirT)));
    if (vLen(bendAxis) < 1e-4f) {
        Vec3 alt = (std::fabs(dirT.y) < 0.9f) ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
        bendAxis = vSub(alt, vMul(dirT, vDot(alt, dirT)));
    }
    bendAxis = vNorm(bendAxis);

    float cosA = clampF((l1 * l1 + d * d - l2 * l2) / (2.0f * l1 * d), -1.0f, 1.0f);
    float sinA = std::sqrt(std::max(0.0f, 1.0f - cosA * cosA));
    Vec3 desiredP1 = vAdd(p0, vAdd(vMul(dirT, l1 * cosA), vMul(bendAxis, l1 * sinA)));
    Vec3 desiredP2 = vAdd(p0, vMul(dirT, d));

    // Align b0 then b1
    int twoChain[2] = {b0, b1};
    Vec3 desiredNext[2] = {desiredP1, desiredP2};
    for (int k = 0; k < 2; ++k) {
        int b = twoChain[k];
        Vec3 curHead = transformPointMat4(poseWorld + b * 16, {0.0f, 0.0f, 0.0f});
        Vec3 curTail = (k == 0)
            ? transformPointMat4(poseWorld + b1 * 16, {0.0f, 0.0f, 0.0f})
            : ((chainLen >= 3 && chain[2] >= 0 && chain[2] < boneCount)
                ? transformPointMat4(poseWorld + chain[2] * 16, {0.0f, 0.0f, 0.0f})
                : transformPointMat4(poseWorld + b1 * 16, {0.0f, l2, 0.0f}));
        Vec3 curDir = vSub(curTail, curHead);
        Vec3 desDir = vSub(desiredNext[k], curHead);
        if (vLen(curDir) < 1e-5f || vLen(desDir) < 1e-5f) continue;

        float deltaW[16];
        rotationAlignMat4(curDir, desDir, deltaW);
        float newWorld[16];
        mulMat4(deltaW, poseWorld + b * 16, newWorld);

        int p = parentIndices[b];
        float localMat[16];
        if (p >= 0 && p < boneCount && p != b) {
            float invP[16];
            invertMat4(poseWorld + p * 16, invP);
            mulMat4(invP, newWorld, localMat);
        } else {
            std::memcpy(localMat, newWorld, 16 * sizeof(float));
        }
        Vec3 euler = mat4ToEulerDegYXZ(localMat);
        poseRotDeg[b * 3 + 0] = clampF(euler.x, -175.0f, 175.0f);
        poseRotDeg[b * 3 + 1] = clampF(euler.y, -175.0f, 175.0f);
        poseRotDeg[b * 3 + 2] = clampF(euler.z, -175.0f, 175.0f);
        evaluateFk(boneCount, parentIndices, localOffsets, poseRotDeg, poseWorld);
    }
}

// ============================================================================
// 2. FLAT-ARRAY AABB BVH RAYCASTER
// ============================================================================

struct BvhNode {
    float minX, minY, minZ;
    float maxX, maxY, maxZ;
    int32_t leftFirst; // if count > 0: first tri index in triIndices; else: left child node index (right = left + 1)
    int32_t count;     // 0 = interior node, >0 = leaf triangle count
};

struct MeshBvh {
    std::vector<float> vertices;
    std::vector<int32_t> indices;
    std::vector<int32_t> triOrder;
    std::vector<BvhNode> nodes;
    int32_t vertexCount = 0;
    int32_t triCount = 0;
};

static std::mutex gBvhMutex;
static std::unordered_map<int64_t, std::shared_ptr<MeshBvh>> gBvhStore;
static std::vector<int64_t> gBvhLru;
static int64_t gNextBvhId = 1;

static void updateNodeBounds(MeshBvh& bvh, int32_t nodeIdx) {
    BvhNode& node = bvh.nodes[nodeIdx];
    float mnX = std::numeric_limits<float>::infinity();
    float mnY = mnX, mnZ = mnX;
    float mxX = -mnX, mxY = -mnX, mxZ = -mnX;
    for (int32_t i = 0; i < node.count; ++i) {
        int32_t t = bvh.triOrder[node.leftFirst + i];
        for (int c = 0; c < 3; ++c) {
            int32_t vi = bvh.indices[t * 3 + c];
            if (vi < 0 || vi >= bvh.vertexCount) continue;
            float x = bvh.vertices[vi * 3 + 0];
            float y = bvh.vertices[vi * 3 + 1];
            float z = bvh.vertices[vi * 3 + 2];
            if (x < mnX) mnX = x; if (x > mxX) mxX = x;
            if (y < mnY) mnY = y; if (y > mxY) mxY = y;
            if (z < mnZ) mnZ = z; if (z > mxZ) mxZ = z;
        }
    }
    node.minX = mnX; node.minY = mnY; node.minZ = mnZ;
    node.maxX = mxX; node.maxY = mxY; node.maxZ = mxZ;
}

static void subdivideBvh(MeshBvh& bvh, const std::vector<float>& centroids, int32_t nodeIdx) {
    if (bvh.nodes[nodeIdx].count <= 4) return;
    const BvhNode cur = bvh.nodes[nodeIdx];
    float ex = cur.maxX - cur.minX;
    float ey = cur.maxY - cur.minY;
    float ez = cur.maxZ - cur.minZ;
    int axis = 0;
    if (ey > ex) axis = 1;
    if (ez > (axis == 0 ? ex : ey)) axis = 2;

    float splitPos = (axis == 0) ? (cur.minX + ex * 0.5f)
                   : (axis == 1) ? (cur.minY + ey * 0.5f)
                                 : (cur.minZ + ez * 0.5f);

    int32_t i = cur.leftFirst;
    int32_t j = cur.leftFirst + cur.count - 1;
    while (i <= j) {
        float c = centroids[bvh.triOrder[i] * 3 + axis];
        if (c < splitPos) {
            ++i;
        } else {
            std::swap(bvh.triOrder[i], bvh.triOrder[j]);
            --j;
        }
    }
    int32_t leftCount = i - cur.leftFirst;
    if (leftCount == 0 || leftCount == cur.count) {
        // Fallback median split so degenerate overlapping triangles never stall
        leftCount = cur.count / 2;
        if (leftCount == 0) return;
    }

    int32_t leftChild = static_cast<int32_t>(bvh.nodes.size());
    bvh.nodes.emplace_back();
    bvh.nodes.emplace_back();
    bvh.nodes[leftChild].leftFirst = cur.leftFirst;
    bvh.nodes[leftChild].count = leftCount;
    bvh.nodes[leftChild + 1].leftFirst = cur.leftFirst + leftCount;
    bvh.nodes[leftChild + 1].count = cur.count - leftCount;

    bvh.nodes[nodeIdx].leftFirst = leftChild;
    bvh.nodes[nodeIdx].count = 0;

    updateNodeBounds(bvh, leftChild);
    updateNodeBounds(bvh, leftChild + 1);
    subdivideBvh(bvh, centroids, leftChild);
    subdivideBvh(bvh, centroids, leftChild + 1);
}

static inline float intersectRayAabb(
    const BvhNode& n,
    float ox, float oy, float oz,
    float invDx, float invDy, float invDz,
    float bestT
) {
    float tx1 = (n.minX - ox) * invDx;
    float tx2 = (n.maxX - ox) * invDx;
    float tmin = std::min(tx1, tx2);
    float tmax = std::max(tx1, tx2);

    float ty1 = (n.minY - oy) * invDy;
    float ty2 = (n.maxY - oy) * invDy;
    tmin = std::max(tmin, std::min(ty1, ty2));
    tmax = std::min(tmax, std::max(ty1, ty2));

    float tz1 = (n.minZ - oz) * invDz;
    float tz2 = (n.maxZ - oz) * invDz;
    tmin = std::max(tmin, std::min(tz1, tz2));
    tmax = std::min(tmax, std::max(tz1, tz2));

    if (tmax >= std::max(0.0f, tmin) && tmin < bestT) {
        return tmin;
    }
    return std::numeric_limits<float>::infinity();
}

// ============================================================================
// 4. NATIVE 160x160 3D DRAPED-CLOTH & LIT-SPHERE THUMBNAIL RASTERIZER
// ============================================================================

static inline void sampleBilinearWrapped(
    const int32_t* pixels, int dim, float u, float v, float* out3
) {
    float fu = (u - std::floor(u)) * static_cast<float>(dim);
    float fv = (v - std::floor(v)) * static_cast<float>(dim);
    int x0 = static_cast<int>(std::floor(fu)) % dim;
    int y0 = static_cast<int>(std::floor(fv)) % dim;
    if (x0 < 0) x0 += dim;
    if (y0 < 0) y0 += dim;
    int x1 = (x0 + 1) % dim;
    int y1 = (y0 + 1) % dim;
    float tx = fu - std::floor(fu);
    float ty = fv - std::floor(fv);

    const int32_t p00 = pixels[y0 * dim + x0];
    const int32_t p10 = pixels[y0 * dim + x1];
    const int32_t p01 = pixels[y1 * dim + x0];
    const int32_t p11 = pixels[y1 * dim + x1];

    constexpr float inv255 = 1.0f / 255.0f;
    float r0 = mixF(((p00 >> 16) & 0xFF) * inv255, ((p10 >> 16) & 0xFF) * inv255, tx);
    float r1 = mixF(((p01 >> 16) & 0xFF) * inv255, ((p11 >> 16) & 0xFF) * inv255, tx);
    float g0 = mixF(((p00 >> 8) & 0xFF) * inv255, ((p10 >> 8) & 0xFF) * inv255, tx);
    float g1 = mixF(((p01 >> 8) & 0xFF) * inv255, ((p11 >> 8) & 0xFF) * inv255, tx);
    float b0 = mixF((p00 & 0xFF) * inv255, (p10 & 0xFF) * inv255, tx);
    float b1 = mixF((p01 & 0xFF) * inv255, (p11 & 0xFF) * inv255, tx);
    out3[0] = mixF(r0, r1, ty);
    out3[1] = mixF(g0, g1, ty);
    out3[2] = mixF(b0, b1, ty);
}

static inline int32_t packArgb(float r, float g, float b) {
    int ir = static_cast<int>(clampF(r, 0.0f, 1.0f) * 255.0f + 0.5f);
    int ig = static_cast<int>(clampF(g, 0.0f, 1.0f) * 255.0f + 0.5f);
    int ib = static_cast<int>(clampF(b, 0.0f, 1.0f) * 255.0f + 0.5f);
    if (ir < 0) ir = 0; else if (ir > 255) ir = 255;
    if (ig < 0) ig = 0; else if (ig > 255) ig = 255;
    if (ib < 0) ib = 0; else if (ib > 255) ib = 255;
    return static_cast<int32_t>((0xFFu << 24) | (static_cast<uint32_t>(ir) << 16) |
                                (static_cast<uint32_t>(ig) << 8) | static_cast<uint32_t>(ib));
}

static inline void shadeStudioPixel(
    float albedoR, float albedoG, float albedoB,
    float rough, float bakedAo,
    const float* pbrParams,
    float nx, float ny, float nz,
    float vx, float vy, float vz,
    float keyLx, float keyLy, float keyLz,
    float fillLx, float fillLy, float fillLz,
    float rimLx, float rimLy, float rimLz,
    float macroAo,
    float sheenBoost,
    float* outRgb
) {
    const float effRough = clampF(rough, 0.06f, 0.98f);
    const float metal = clampF(pbrParams[0], 0.0f, 1.0f);
    const float clearcoat = pbrParams[4];
    const float clearcoatRough = clampF(pbrParams[5], 0.04f, 0.6f);
    const float sssStrength = pbrParams[6];
    const float sssR = pbrParams[7] * pbrParams[7];
    const float sssG = pbrParams[8] * pbrParams[8];
    const float sssB = pbrParams[9] * pbrParams[9];

    const float ao = clampF(macroAo * mixF(1.0f, bakedAo, 0.85f), 0.18f, 1.0f);
    const float linR = albedoR * albedoR;
    const float linG = albedoG * albedoG;
    const float linB = albedoB * albedoB;

    const float f0R = mixF(0.04f, linR, metal);
    const float f0G = mixF(0.04f, linG, metal);
    const float f0B = mixF(0.04f, linB, metal);
    const float diffScale = 1.0f - metal;

    const float ndotv = std::max(nx * vx + ny * vy + nz * vz, 0.02f);
    const float ndotlKey = std::max(nx * keyLx + ny * keyLy + nz * keyLz, 0.0f);
    const float ndotlFill = std::max(nx * fillLx + ny * fillLy + nz * fillLz, 0.0f);
    const float oneMinusV = std::max(0.0f, 1.0f - ndotv);
    const float rimWrap = std::pow(oneMinusV, 2.4f) *
        std::max(0.28f, nx * rimLx + ny * rimLy + nz * rimLz + 0.45f);

    float hx = keyLx + vx, hy = keyLy + vy, hz = keyLz + vz;
    float hLen = std::max(0.0001f, std::sqrt(hx * hx + hy * hy + hz * hz));
    hx /= hLen; hy /= hLen; hz /= hLen;
    const float ndoth = std::max(nx * hx + ny * hy + nz * hz, 0.0f);
    const float a = effRough * effRough;
    const float a2 = a * a;
    const float denom = ndoth * ndoth * (a2 - 1.0f) + 1.0f;
    const float ggx = a2 / std::max(kPi * denom * denom, 0.002f);
    const float om2 = oneMinusV * oneMinusV;
    const float fresnel = om2 * om2 * oneMinusV;
    const float specScale = clampF(ggx * ndotlKey * 0.44f, 0.0f, 3.2f);

    const float hemi = ny * 0.5f + 0.5f;
    const float skyAmb = mixF(0.11f, 0.34f, hemi);
    const float refX = 2.0f * ndotv * nx - vx;
    const float refY = 2.0f * ndotv * ny - vy;
    const float refZ = 2.0f * ndotv * nz - vz;
    const float softbox = smoothstepF(0.60f, 0.94f, std::max(0.0f, refX * -0.45f + refY * 0.72f + refZ * 0.52f)) *
        (1.0f - effRough * 0.78f);
    const float envRefl = (mixF(0.07f, 0.34f, clampF(refY * 0.5f + 0.5f, 0.0f, 1.0f)) + softbox * 1.15f) *
        (1.0f - effRough * 0.65f);

    float outR = linR * diffScale * (ndotlKey * 1.14f + ndotlFill * 0.34f + skyAmb) * ao +
        (f0R + (1.0f - f0R) * fresnel) * (specScale * 1.04f + envRefl * ao);
    float outG = linG * diffScale * (ndotlKey * 1.10f + ndotlFill * 0.36f + skyAmb * 1.02f) * ao +
        (f0G + (1.0f - f0G) * fresnel) * (specScale * 1.00f + envRefl * ao);
    float outB = linB * diffScale * (ndotlKey * 1.02f + ndotlFill * 0.42f + skyAmb * 1.08f) * ao +
        (f0B + (1.0f - f0B) * fresnel) * (specScale * 0.95f + envRefl * ao);

    if (clearcoat > 0.02f) {
        const float coatPow = mixF(96.0f, 16.0f, clearcoatRough);
        const float coatSpec = std::pow(ndoth, coatPow) * clearcoat * 0.78f + softbox * clearcoat * 0.34f;
        outR += coatSpec; outG += coatSpec; outB += coatSpec;
    }

    if (sssStrength > 0.02f) {
        const float wrap = std::max(0.0f, (nx * keyLx + ny * keyLy + nz * keyLz + 0.45f) / 1.45f) * (1.0f - ndotlKey);
        const float sssAmt = sssStrength * wrap * 0.32f;
        outR += sssR * sssAmt; outG += sssG * sssAmt; outB += sssB * sssAmt;
    }

    const float sheen = (sheenBoost * om2 * (0.35f + 0.65f * ndotlKey)) * ao;
    outR += (linR * 0.65f + 0.14f) * sheen + 0.16f * rimWrap;
    outG += (linG * 0.65f + 0.14f) * sheen + 0.19f * rimWrap;
    outB += (linB * 0.65f + 0.16f) * sheen + 0.24f * rimWrap;

    outRgb[0] = std::sqrt(clampF(outR / (1.0f + outR * 0.85f), 0.0f, 1.0f));
    outRgb[1] = std::sqrt(clampF(outG / (1.0f + outG * 0.85f), 0.0f, 1.0f));
    outRgb[2] = std::sqrt(clampF(outB / (1.0f + outB * 0.85f), 0.0f, 1.0f));
}

} // namespace draftrig_turbo

using namespace draftrig_turbo;

extern "C" {

// ============================================================================
// JNI 1: BATCH SKELETON FK + IK (2-BONE / 3-BONE / FABRIK / PIN) + 128-BONE UBO
// ============================================================================
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeEvaluateSkeletonBatch(
    JNIEnv* env,
    jclass,
    jint boneCount,
    jintArray jParentIndices,
    jfloatArray jLocalOffsets,
    jfloatArray jRestRotDeg,
    jfloatArray jPoseRotDeg,
    jfloatArray jBoneLengths,
    jint ikOpCount,
    jintArray jIkOpTypes,
    jintArray jIkChainOffsets,
    jintArray jIkChainLengths,
    jintArray jIkChainIndices,
    jfloatArray jIkTargetsWorld,
    jfloatArray jIkPolesAndParams,
    jboolean packDualQuat,
    jfloatArray jOutSkinPalette
) {
    if (!jOutSkinPalette || env->GetArrayLength(jOutSkinPalette) < kMaxBones * 16) return 0;
    const int n = std::min(static_cast<int>(boneCount), kMaxBones);
    float palette[kMaxBones * 16];
    for (int i = 0; i < kMaxBones; ++i) setIdentityMat4(palette + i * 16);

    if (n <= 0 || !jParentIndices || !jLocalOffsets || !jRestRotDeg || !jPoseRotDeg || !jBoneLengths) {
        if (packDualQuat) packDualQuatInPlace(palette, kMaxBones);
        env->SetFloatArrayRegion(jOutSkinPalette, 0, kMaxBones * 16, palette);
        return 0;
    }

    int parentIdx[kMaxBones];
    float localOff[kMaxBones * 3];
    float restRot[kMaxBones * 3];
    float poseRot[kMaxBones * 3];
    float lengths[kMaxBones];

    env->GetIntArrayRegion(jParentIndices, 0, n, parentIdx);
    env->GetFloatArrayRegion(jLocalOffsets, 0, n * 3, localOff);
    env->GetFloatArrayRegion(jRestRotDeg, 0, n * 3, restRot);
    env->GetFloatArrayRegion(jPoseRotDeg, 0, n * 3, poseRot);
    env->GetFloatArrayRegion(jBoneLengths, 0, n, lengths);

    float restWorld[kMaxBones * 16];
    float poseWorld[kMaxBones * 16];
    evaluateFk(n, parentIdx, localOff, restRot, restWorld);
    evaluateFk(n, parentIdx, localOff, poseRot, poseWorld);

    if (ikOpCount > 0 && jIkOpTypes && jIkChainOffsets && jIkChainLengths &&
        jIkChainIndices && jIkTargetsWorld && jIkPolesAndParams) {
        const int ops = std::min(static_cast<int>(ikOpCount), 32);
        std::vector<int> opTypes(ops), chOff(ops), chLen(ops);
        std::vector<float> targets(ops * 3), poles(ops * 4);
        env->GetIntArrayRegion(jIkOpTypes, 0, ops, opTypes.data());
        env->GetIntArrayRegion(jIkChainOffsets, 0, ops, chOff.data());
        env->GetIntArrayRegion(jIkChainLengths, 0, ops, chLen.data());
        env->GetFloatArrayRegion(jIkTargetsWorld, 0, ops * 3, targets.data());
        env->GetFloatArrayRegion(jIkPolesAndParams, 0, ops * 4, poles.data());

        jsize flatLen = env->GetArrayLength(jIkChainIndices);
        std::vector<int> chainFlat(flatLen);
        if (flatLen > 0) env->GetIntArrayRegion(jIkChainIndices, 0, flatLen, chainFlat.data());

        for (int op = 0; op < ops; ++op) {
            int off = chOff[op];
            int len = chLen[op];
            if (off < 0 || len < 2 || off + len > flatLen) continue;
            Vec3 tgt{targets[op * 3 + 0], targets[op * 3 + 1], targets[op * 3 + 2]};
            Vec3 pole{poles[op * 4 + 0], poles[op * 4 + 1], poles[op * 4 + 2]};
            float inf = poles[op * 4 + 3];
            int type = opTypes[op];
            if (type == 0 || type == 3) {
                solveTwoBoneIk(n, parentIdx, localOff, lengths, poseRot, poseWorld,
                               chainFlat.data() + off, len, tgt, pole, inf);
            } else {
                // Type 1 (3-Bone Animal) & Type 2 (FABRIK) solved via iterative chain reaching
                solveFabrikChain(n, parentIdx, localOff, lengths, poseRot, poseWorld,
                                 chainFlat.data() + off, len, tgt, inf);
            }
        }
        // Write solved pose rotations back into caller buffer
        env->SetFloatArrayRegion(jPoseRotDeg, 0, n * 3, poseRot);
    }

    // Pack final 128-bone GPU skinning palette: skinMat[i] = poseWorld[i] * inv(restWorld[i])
    for (int i = 0; i < n; ++i) {
        float invBind[16];
        invertMat4(restWorld + i * 16, invBind);
        mulMat4(poseWorld + i * 16, invBind, palette + i * 16);
        bool ok = true;
        for (int k = 0; k < 16; ++k) {
            if (!std::isfinite(palette[i * 16 + k])) { ok = false; break; }
        }
        if (!ok) setIdentityMat4(palette + i * 16);
    }
    if (packDualQuat) {
        packDualQuatInPlace(palette, kMaxBones);
    }
    env->SetFloatArrayRegion(jOutSkinPalette, 0, kMaxBones * 16, palette);
    return n;
}

// ============================================================================
// JNI 2A: FLAT-ARRAY AABB BVH BUILD, RAYCAST & RELEASE
// ============================================================================
JNIEXPORT jlong JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeBuildMeshBvh(
    JNIEnv* env,
    jclass,
    jfloatArray jVertices,
    jintArray jIndices
) {
    if (!jVertices || !jIndices) return 0L;
    jsize vLen = env->GetArrayLength(jVertices);
    jsize iLen = env->GetArrayLength(jIndices);
    int32_t vCount = vLen / 3;
    int32_t tCount = iLen / 3;
    if (vCount <= 0 || tCount <= 0) return 0L;

    auto bvh = std::make_shared<MeshBvh>();
    bvh->vertexCount = vCount;
    bvh->triCount = tCount;
    bvh->vertices.resize(static_cast<size_t>(vCount) * 3);
    bvh->indices.resize(static_cast<size_t>(tCount) * 3);
    env->GetFloatArrayRegion(jVertices, 0, vCount * 3, bvh->vertices.data());
    env->GetIntArrayRegion(jIndices, 0, tCount * 3, bvh->indices.data());

    bvh->triOrder.resize(tCount);
    std::vector<float> centroids(static_cast<size_t>(tCount) * 3);
    for (int32_t t = 0; t < tCount; ++t) {
        bvh->triOrder[t] = t;
        int32_t i0 = bvh->indices[t * 3 + 0];
        int32_t i1 = bvh->indices[t * 3 + 1];
        int32_t i2 = bvh->indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) {
            centroids[t * 3 + 0] = 0.0f;
            centroids[t * 3 + 1] = 0.0f;
            centroids[t * 3 + 2] = 0.0f;
        } else {
            centroids[t * 3 + 0] = (bvh->vertices[i0 * 3 + 0] + bvh->vertices[i1 * 3 + 0] + bvh->vertices[i2 * 3 + 0]) * (1.0f / 3.0f);
            centroids[t * 3 + 1] = (bvh->vertices[i0 * 3 + 1] + bvh->vertices[i1 * 3 + 1] + bvh->vertices[i2 * 3 + 1]) * (1.0f / 3.0f);
            centroids[t * 3 + 2] = (bvh->vertices[i0 * 3 + 2] + bvh->vertices[i1 * 3 + 2] + bvh->vertices[i2 * 3 + 2]) * (1.0f / 3.0f);
        }
    }

    bvh->nodes.reserve(static_cast<size_t>(tCount) * 2);
    BvhNode root{};
    root.leftFirst = 0;
    root.count = tCount;
    bvh->nodes.push_back(root);
    updateNodeBounds(*bvh, 0);
    subdivideBvh(*bvh, centroids, 0);

    std::lock_guard<std::mutex> lock(gBvhMutex);
    int64_t id = gNextBvhId++;
    gBvhStore[id] = std::move(bvh);
    gBvhLru.push_back(id);
    while (static_cast<int>(gBvhLru.size()) > kMaxCachedBvhs) {
        int64_t evictId = gBvhLru.front();
        gBvhLru.erase(gBvhLru.begin());
        gBvhStore.erase(evictId);
    }
    return static_cast<jlong>(id);
}

JNIEXPORT jboolean JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeRaycastMeshBvh(
    JNIEnv* env,
    jclass,
    jlong handle,
    jfloat ox, jfloat oy, jfloat oz,
    jfloat dx, jfloat dy, jfloat dz,
    jfloatArray jOutHit5
) {
    if (!jOutHit5 || env->GetArrayLength(jOutHit5) < 5) return JNI_FALSE;
    std::shared_ptr<MeshBvh> bvh;
    {
        std::lock_guard<std::mutex> lock(gBvhMutex);
        auto it = gBvhStore.find(static_cast<int64_t>(handle));
        if (it == gBvhStore.end()) return JNI_FALSE;
        bvh = it->second;
    }
    if (!bvh || bvh->nodes.empty()) return JNI_FALSE;

    const float invDx = (std::fabs(dx) > 1e-8f) ? (1.0f / dx) : 1e30f;
    const float invDy = (std::fabs(dy) > 1e-8f) ? (1.0f / dy) : 1e30f;
    const float invDz = (std::fabs(dz) > 1e-8f) ? (1.0f / dz) : 1e30f;

    float bestT = std::numeric_limits<float>::infinity();
    int32_t bestTri = -1;
    float bestU = 0.0f;
    float bestV = 0.0f;

    int32_t stack[64];
    int sp = 0;
    if (std::isfinite(intersectRayAabb(bvh->nodes[0], ox, oy, oz, invDx, invDy, invDz, bestT))) {
        stack[sp++] = 0;
    }

    const float* verts = bvh->vertices.data();
    const int32_t* idx = bvh->indices.data();
    const int32_t vCount = bvh->vertexCount;

    while (sp > 0) {
        const BvhNode& node = bvh->nodes[stack[--sp]];
        if (node.count > 0) {
            for (int32_t k = 0; k < node.count; ++k) {
                int32_t tIdx = bvh->triOrder[node.leftFirst + k];
                int32_t i0 = idx[tIdx * 3 + 0];
                int32_t i1 = idx[tIdx * 3 + 1];
                int32_t i2 = idx[tIdx * 3 + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) continue;

                const float v0x = verts[i0 * 3 + 0], v0y = verts[i0 * 3 + 1], v0z = verts[i0 * 3 + 2];
                const float e1x = verts[i1 * 3 + 0] - v0x, e1y = verts[i1 * 3 + 1] - v0y, e1z = verts[i1 * 3 + 2] - v0z;
                const float e2x = verts[i2 * 3 + 0] - v0x, e2y = verts[i2 * 3 + 1] - v0y, e2z = verts[i2 * 3 + 2] - v0z;

                const float px = dy * e2z - dz * e2y;
                const float py = dz * e2x - dx * e2z;
                const float pz = dx * e2y - dy * e2x;
                const float det = e1x * px + e1y * py + e1z * pz;
                if (std::fabs(det) < 1e-6f) continue;
                const float invDet = 1.0f / det;

                const float tx = ox - v0x, ty = oy - v0y, tz = oz - v0z;
                const float bu = (tx * px + ty * py + tz * pz) * invDet;
                if (bu < 0.0f || bu > 1.0f) continue;

                const float qx = ty * e1z - tz * e1y;
                const float qy = tz * e1x - tx * e1z;
                const float qz = tx * e1y - ty * e1x;
                const float bv = (dx * qx + dy * qy + dz * qz) * invDet;
                if (bv < 0.0f || bu + bv > 1.0f) continue;

                const float tHit = (e2x * qx + e2y * qy + e2z * qz) * invDet;
                if (tHit > 1e-4f && tHit < bestT) {
                    bestT = tHit;
                    bestTri = tIdx;
                    bestU = bu;
                    bestV = bv;
                }
            }
        } else {
            int32_t left = node.leftFirst;
            int32_t right = left + 1;
            float dL = intersectRayAabb(bvh->nodes[left], ox, oy, oz, invDx, invDy, invDz, bestT);
            float dR = intersectRayAabb(bvh->nodes[right], ox, oy, oz, invDx, invDy, invDz, bestT);
            if (dL > dR) {
                std::swap(left, right);
                std::swap(dL, dR);
            }
            if (std::isfinite(dR) && sp < 63) stack[sp++] = right;
            if (std::isfinite(dL) && sp < 63) stack[sp++] = left;
        }
    }

    float out[5];
    if (bestTri >= 0 && std::isfinite(bestT)) {
        out[0] = bestT;
        out[1] = static_cast<float>(bestTri);
        out[2] = bestU;
        out[3] = bestV;
        out[4] = 1.0f;
        env->SetFloatArrayRegion(jOutHit5, 0, 5, out);
        return JNI_TRUE;
    }
    out[0] = 0.0f; out[1] = -1.0f; out[2] = 0.0f; out[3] = 0.0f; out[4] = 0.0f;
    env->SetFloatArrayRegion(jOutHit5, 0, 5, out);
    return JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeReleaseMeshBvh(
    JNIEnv*,
    jclass,
    jlong handle
) {
    std::lock_guard<std::mutex> lock(gBvhMutex);
    gBvhStore.erase(static_cast<int64_t>(handle));
    gBvhLru.erase(std::remove(gBvhLru.begin(), gBvhLru.end(), static_cast<int64_t>(handle)), gBvhLru.end());
}

// ============================================================================
// JNI 2B: BATCH BRUSH KERNELS (WEIGHT PAINT, TEXTURE PAINT, PROPORTIONAL EDIT)
// ============================================================================
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeApplyWeightPaintBatch(
    JNIEnv* env,
    jclass,
    jfloatArray jVerts,
    jint vCount,
    jintArray jJointIndices,
    jfloatArray jJointWeights,
    jint boneIndex,
    jint brushType, // 0=DRAW, 1=SUBTRACT, 2=BLUR, 3=SMEAR, 4=GRADIENT
    jfloat cx, jfloat cy, jfloat cz,
    jfloat radius, jfloat strength, jfloat targetWeight,
    jboolean autoNormalize,
    jfloat dirX, jfloat dirY, jfloat dirZ,
    jfloat startX, jfloat startY, jfloat startZ
) {
    if (!jVerts || !jJointIndices || !jJointWeights || vCount <= 0) return 0;
    const float* verts = env->GetFloatArrayElements(jVerts, nullptr);
    int32_t* jIdx = env->GetIntArrayElements(jJointIndices, nullptr);
    float* jWgt = env->GetFloatArrayElements(jJointWeights, nullptr);
    if (!verts || !jIdx || !jWgt) {
        if (verts) env->ReleaseFloatArrayElements(jVerts, const_cast<float*>(verts), JNI_ABORT);
        if (jIdx) env->ReleaseIntArrayElements(jJointIndices, jIdx, JNI_ABORT);
        if (jWgt) env->ReleaseFloatArrayElements(jJointWeights, jWgt, JNI_ABORT);
        return 0;
    }

    const float r = std::max(0.01f, radius);
    const float rSq = r * r;
    const float str = clampF(strength, 0.01f, 1.0f);
    const float tgt = clampF(targetWeight, 0.0f, 1.0f);
    const float gx = cx - startX, gy = cy - startY, gz = cz - startZ;
    const float gLenSq = std::max(gx * gx + gy * gy + gz * gz, 1e-5f);
    Vec3 nDir = vNorm({dirX, dirY, dirZ});

    std::vector<float> origW;
    if (brushType == 2 || brushType == 3) {
        origW.resize(vCount, 0.0f);
        for (int i = 0; i < vCount; ++i) {
            for (int s = 0; s < 4; ++s) {
                if (jIdx[i * 4 + s] == boneIndex) origW[i] += jWgt[i * 4 + s];
            }
        }
    }

    int affected = 0;
    for (int i = 0; i < vCount; ++i) {
        const float vx = verts[i * 3 + 0];
        const float vy = verts[i * 3 + 1];
        const float vz = verts[i * 3 + 2];
        const float dx = vx - cx, dy = vy - cy, dz = vz - cz;
        const float d2 = dx * dx + dy * dy + dz * dz;
        if (d2 > rSq) continue;

        const float dist = std::sqrt(d2);
        const float u = 1.0f - dist / r;
        const float falloff = u * u * (3.0f - 2.0f * u);
        const float alpha = clampF(falloff * str, 0.0f, 1.0f);
        if (alpha <= 1e-4f) continue;

        const int base = i * 4;
        float curW = 0.0f;
        int slot = -1;
        int minSlot = 0;
        float minSlotW = jWgt[base];
        for (int s = 0; s < 4; ++s) {
            if (jIdx[base + s] == boneIndex) {
                curW += jWgt[base + s];
                if (slot < 0) slot = s;
            }
            if (jWgt[base + s] < minSlotW) {
                minSlotW = jWgt[base + s];
                minSlot = s;
            }
        }

        float desired = curW;
        if (brushType == 0) {
            desired = curW + (tgt - curW) * alpha;
        } else if (brushType == 1) {
            desired = curW * (1.0f - alpha);
        } else if (brushType == 2) {
            // Spatial neighborhood smooth inside brush
            float sumW = origW[i], cnt = 1.0f;
            float nRadSq = (r * 0.45f) * (r * 0.45f);
            int lo = std::max(0, i - 64);
            int hi = std::min(vCount - 1, i + 64);
            for (int k = lo; k <= hi; ++k) {
                if (k == i) continue;
                float ex = verts[k * 3 + 0] - vx;
                float ey = verts[k * 3 + 1] - vy;
                float ez = verts[k * 3 + 2] - vz;
                if (ex * ex + ey * ey + ez * ez <= nRadSq) {
                    sumW += origW[k];
                    cnt += 1.0f;
                }
            }
            desired = mixF(curW, sumW / cnt, alpha);
        } else if (brushType == 3) {
            // Smear pull from behind dragDir
            float px = vx - nDir.x * (r * 0.25f);
            float py = vy - nDir.y * (r * 0.25f);
            float pz = vz - nDir.z * (r * 0.25f);
            float bestD2 = 1e30f;
            float srcW = origW[i];
            int lo = std::max(0, i - 96);
            int hi = std::min(vCount - 1, i + 96);
            for (int k = lo; k <= hi; ++k) {
                float ex = verts[k * 3 + 0] - px;
                float ey = verts[k * 3 + 1] - py;
                float ez = verts[k * 3 + 2] - pz;
                float ed2 = ex * ex + ey * ey + ez * ez;
                if (ed2 < bestD2) {
                    bestD2 = ed2;
                    srcW = origW[k];
                }
            }
            desired = mixF(curW, srcW, alpha);
        } else {
            // Gradient ramp
            float proj = ((vx - startX) * gx + (vy - startY) * gy + (vz - startZ) * gz) / gLenSq;
            float gTarget = clampF(proj, 0.0f, 1.0f) * tgt;
            desired = mixF(curW, gTarget, alpha);
        }
        desired = clampF(desired, 0.0f, 1.0f);

        int useSlot = (slot >= 0) ? slot : minSlot;
        jIdx[base + useSlot] = boneIndex;
        jWgt[base + useSlot] = desired;

        if (autoNormalize) {
            float otherSum = 0.0f;
            for (int s = 0; s < 4; ++s) {
                if (s != useSlot) otherSum += std::max(0.0f, jWgt[base + s]);
            }
            float rem = std::max(0.0f, 1.0f - desired);
            if (otherSum > 1e-5f) {
                float scale = rem / otherSum;
                for (int s = 0; s < 4; ++s) {
                    if (s != useSlot) jWgt[base + s] = std::max(0.0f, jWgt[base + s] * scale);
                }
            } else if (rem > 1e-5f) {
                int fallback = (useSlot == 0) ? 1 : 0;
                jWgt[base + fallback] = rem;
            }
            float total = jWgt[base] + jWgt[base + 1] + jWgt[base + 2] + jWgt[base + 3];
            if (total > 1e-5f) {
                float inv = 1.0f / total;
                for (int s = 0; s < 4; ++s) jWgt[base + s] *= inv;
            } else {
                jIdx[base] = boneIndex;
                jWgt[base] = 1.0f;
                jWgt[base + 1] = jWgt[base + 2] = jWgt[base + 3] = 0.0f;
            }
        }
        ++affected;
    }

    env->ReleaseFloatArrayElements(jVerts, const_cast<float*>(verts), JNI_ABORT);
    env->ReleaseIntArrayElements(jJointIndices, jIdx, 0);
    env->ReleaseFloatArrayElements(jJointWeights, jWgt, 0);
    return affected;
}

JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeApplyTexturePaintBatch(
    JNIEnv* env,
    jclass,
    jintArray jPixels,
    jbyteArray jMask,
    jint size,
    jfloat centerU, jfloat centerV,
    jfloat radiusPx, jfloat strength, jfloat hardness,
    jint brushType, // 0=BRUSH, 1=BLUR, 2=SMEAR, 3=CLONE, 4=MASK
    jint targetRgb,
    jfloat smearDx, jfloat smearDy,
    jint cloneOffX, jint cloneOffY,
    jintArray jOutDirtyRect4
) {
    if (!jPixels || !jMask || size <= 0) return 0;
    int32_t* pixels = env->GetIntArrayElements(jPixels, nullptr);
    int8_t* mask = env->GetByteArrayElements(jMask, nullptr);
    if (!pixels || !mask) {
        if (pixels) env->ReleaseIntArrayElements(jPixels, pixels, JNI_ABORT);
        if (mask) env->ReleaseByteArrayElements(jMask, mask, JNI_ABORT);
        return 0;
    }

    const float cx = clampF(centerU, 0.0f, 1.0f) * static_cast<float>(size - 1);
    const float cy = clampF(centerV, 0.0f, 1.0f) * static_cast<float>(size - 1);
    const float str = clampF(strength, 0.05f, 1.0f);
    const float hard = clampF(hardness, 0.05f, 1.0f);
    const float r = std::max(1.0f, radiusPx);
    const int rInt = static_cast<int>(std::ceil(r));
    const int minX = std::max(0, std::min(size - 1, static_cast<int>(std::floor(cx)) - rInt));
    const int maxX = std::max(0, std::min(size - 1, static_cast<int>(std::ceil(cx)) + rInt));
    const int minY = std::max(0, std::min(size - 1, static_cast<int>(std::floor(cy)) - rInt));
    const int maxY = std::max(0, std::min(size - 1, static_cast<int>(std::ceil(cy)) + rInt));

    const int tr = (targetRgb >> 16) & 0xFF;
    const int tg = (targetRgb >> 8) & 0xFF;
    const int tb = targetRgb & 0xFF;

    std::vector<int32_t> srcCopy;
    if (brushType == 1 || brushType == 2 || brushType == 3) {
        srcCopy.assign(pixels, pixels + static_cast<size_t>(size) * size);
    }
    const int32_t* src = srcCopy.empty() ? pixels : srcCopy.data();

    int modified = 0;
    for (int py = minY; py <= maxY; ++py) {
        const float dy = static_cast<float>(py) - cy;
        const int row = py * size;
        for (int px = minX; px <= maxX; ++px) {
            const float dx = static_cast<float>(px) - cx;
            const float dist = std::sqrt(dx * dx + dy * dy);
            if (dist > r) continue;
            const float normD = dist / r;
            float falloff;
            if (normD <= hard) {
                falloff = 1.0f;
            } else {
                float t = clampF((normD - hard) / std::max(1e-4f, 1.0f - hard), 0.0f, 1.0f);
                falloff = 1.0f - t * t * (3.0f - 2.0f * t);
            }
            const float alpha = clampF(falloff * str, 0.0f, 1.0f);
            if (alpha <= 0.002f) continue;

            const int idx = row + px;
            if (brushType == 4) {
                int curM = static_cast<uint8_t>(mask[idx]);
                int nextM = std::min(255, curM + static_cast<int>(std::lround(alpha * 255.0f)));
                mask[idx] = static_cast<int8_t>(nextM);
                int orig = pixels[idx];
                int or_ = (orig >> 16) & 0xFF;
                int og = (orig >> 8) & 0xFF;
                int ob = orig & 0xFF;
                float tintA = alpha * 0.28f;
                int nr = std::clamp(static_cast<int>(std::lround(or_ * (1.0f - tintA) + 45.0f * tintA)), 0, 255);
                int ng = std::clamp(static_cast<int>(std::lround(og * (1.0f - tintA) + 40.0f * tintA)), 0, 255);
                int nb = std::clamp(static_cast<int>(std::lround(ob * (1.0f - tintA) + 75.0f * tintA)), 0, 255);
                pixels[idx] = static_cast<int32_t>((0xFFu << 24) | (static_cast<uint32_t>(nr) << 16) |
                                                   (static_cast<uint32_t>(ng) << 8) | static_cast<uint32_t>(nb));
                ++modified;
                continue;
            }

            const float maskVal = static_cast<uint8_t>(mask[idx]) * (1.0f / 255.0f);
            const float effAlpha = alpha * (1.0f - maskVal);
            if (effAlpha <= 0.002f) continue;

            int dst = pixels[idx];
            int dr = (dst >> 16) & 0xFF;
            int dg = (dst >> 8) & 0xFF;
            int db = dst & 0xFF;
            int sr = tr, sg = tg, sb = tb;

            if (brushType == 1) {
                int sumR = 0, sumG = 0, sumB = 0;
                for (int oy = -1; oy <= 1; ++oy) {
                    int sy = std::clamp(py + oy, 0, size - 1);
                    for (int ox = -1; ox <= 1; ++ox) {
                        int sx = std::clamp(px + ox, 0, size - 1);
                        int sp = src[sy * size + sx];
                        sumR += (sp >> 16) & 0xFF;
                        sumG += (sp >> 8) & 0xFF;
                        sumB += sp & 0xFF;
                    }
                }
                sr = sumR / 9; sg = sumG / 9; sb = sumB / 9;
            } else if (brushType == 2) {
                float stepX = (std::fabs(smearDx) > 0.1f) ? clampF(smearDx, -r * 0.5f, r * 0.5f) : 2.0f;
                float stepY = (std::fabs(smearDy) > 0.1f) ? clampF(smearDy, -r * 0.5f, r * 0.5f) : 0.0f;
                int sx = std::clamp(static_cast<int>(std::lround(px - stepX)), 0, size - 1);
                int sy = std::clamp(static_cast<int>(std::lround(py - stepY)), 0, size - 1);
                int sp = src[sy * size + sx];
                sr = (sp >> 16) & 0xFF; sg = (sp >> 8) & 0xFF; sb = sp & 0xFF;
            } else if (brushType == 3) {
                int sx = std::clamp(px + cloneOffX, 0, size - 1);
                int sy = std::clamp(py + cloneOffY, 0, size - 1);
                int sp = src[sy * size + sx];
                sr = (sp >> 16) & 0xFF; sg = (sp >> 8) & 0xFF; sb = sp & 0xFF;
            }

            int nr = std::clamp(static_cast<int>(std::lround(dr * (1.0f - effAlpha) + sr * effAlpha)), 0, 255);
            int ng = std::clamp(static_cast<int>(std::lround(dg * (1.0f - effAlpha) + sg * effAlpha)), 0, 255);
            int nb = std::clamp(static_cast<int>(std::lround(db * (1.0f - effAlpha) + sb * effAlpha)), 0, 255);
            pixels[idx] = static_cast<int32_t>((0xFFu << 24) | (static_cast<uint32_t>(nr) << 16) |
                                               (static_cast<uint32_t>(ng) << 8) | static_cast<uint32_t>(nb));
            ++modified;
        }
    }

    if (jOutDirtyRect4 && env->GetArrayLength(jOutDirtyRect4) >= 4) {
        int32_t rect[4] = {minX, minY, maxX, maxY};
        env->SetIntArrayRegion(jOutDirtyRect4, 0, 4, rect);
    }

    env->ReleaseIntArrayElements(jPixels, pixels, 0);
    env->ReleaseByteArrayElements(jMask, mask, 0);
    return modified;
}

JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeApplyProportionalEditBatch(
    JNIEnv* env,
    jclass,
    jfloatArray jVerts,
    jint vCount,
    jbyteArray jSeedMask,
    jbyteArray jAllowedMask,
    jbyteArray jMirrorAllowedMask,
    jfloat pivotX, jfloat pivotY, jfloat pivotZ,
    jfloat deltaX, jfloat deltaY, jfloat deltaZ,
    jfloat radius,
    jint falloffType, // 0=SMOOTH, 1=SPHERE, 2=SHARP, 3=LINEAR
    jboolean enabled,
    jboolean mirrorX,
    jfloatArray jOutVerts
) {
    if (!jVerts || !jOutVerts || !jSeedMask || vCount <= 0) return 0;
    const float* inV = env->GetFloatArrayElements(jVerts, nullptr);
    float* outV = env->GetFloatArrayElements(jOutVerts, nullptr);
    const int8_t* seeds = env->GetByteArrayElements(jSeedMask, nullptr);
    const int8_t* allowed = jAllowedMask ? env->GetByteArrayElements(jAllowedMask, nullptr) : nullptr;
    const int8_t* mAllowed = jMirrorAllowedMask ? env->GetByteArrayElements(jMirrorAllowedMask, nullptr) : nullptr;

    auto evalFalloff = [falloffType](float dist, float rad) -> float {
        if (rad <= 1e-6f) return (dist <= 1e-6f) ? 1.0f : 0.0f;
        if (dist >= rad) return 0.0f;
        if (dist <= 0.0f) return 1.0f;
        float t = clampF(1.0f - dist / rad, 0.0f, 1.0f);
        switch (falloffType) {
            case 3: return t; // LINEAR
            case 1: return std::sqrt(clampF(1.0f - (1.0f - t) * (1.0f - t), 0.0f, 1.0f)); // SPHERE
            case 2: return t * t; // SHARP
            default: return t * t * (3.0f - 2.0f * t); // SMOOTH
        }
    };

    const float rad = std::max(1e-4f, radius);
    const float mPivX = -pivotX;
    int moved = 0;

    for (int i = 0; i < vCount; ++i) {
        const float px = inV[i * 3 + 0];
        const float py = inV[i * 3 + 1];
        const float pz = inV[i * 3 + 2];

        float dx = 0.0f, dy = 0.0f, dz = 0.0f;
        float primaryW = 0.0f;
        if (seeds[i] != 0) {
            primaryW = 1.0f;
        } else if (enabled && (!allowed || allowed[i] != 0)) {
            float ex = px - pivotX, ey = py - pivotY, ez = pz - pivotZ;
            primaryW = evalFalloff(std::sqrt(ex * ex + ey * ey + ez * ez), rad);
        }
        if (primaryW > 0.0f) {
            dx += deltaX * primaryW;
            dy += deltaY * primaryW;
            dz += deltaZ * primaryW;
        }
        if (mirrorX && (!mAllowed || mAllowed[i] != 0)) {
            float ex = px - mPivX, ey = py - pivotY, ez = pz - pivotZ;
            float mDist = std::sqrt(ex * ex + ey * ey + ez * ez);
            float mw = enabled ? evalFalloff(mDist, rad) : (mDist < 0.02f ? 1.0f : 0.0f);
            float effMw = (std::fabs(px) < 1e-3f) ? 0.0f : mw * (1.0f - primaryW);
            if (effMw > 0.0f) {
                dx += (-deltaX) * effMw;
                dy += deltaY * effMw;
                dz += deltaZ * effMw;
            }
        }
        outV[i * 3 + 0] = px + dx;
        outV[i * 3 + 1] = py + dy;
        outV[i * 3 + 2] = pz + dz;
        if (dx != 0.0f || dy != 0.0f || dz != 0.0f) ++moved;
    }

    env->ReleaseFloatArrayElements(jVerts, const_cast<float*>(inV), JNI_ABORT);
    env->ReleaseFloatArrayElements(jOutVerts, outV, 0);
    env->ReleaseByteArrayElements(jSeedMask, const_cast<int8_t*>(seeds), JNI_ABORT);
    if (allowed) env->ReleaseByteArrayElements(jAllowedMask, const_cast<int8_t*>(allowed), JNI_ABORT);
    if (mAllowed) env->ReleaseByteArrayElements(jMirrorAllowedMask, const_cast<int8_t*>(mAllowed), JNI_ABORT);
    return moved;
}

// ============================================================================
// JNI 3: BATCH SCENE TRANSFORM HIERARCHY & 6-PLANE AABB FRUSTUM CULLING
// ============================================================================
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeBatchTransformAndCull(
    JNIEnv* env,
    jclass,
    jint count,
    jintArray jParentIndices,
    jfloatArray jPositions,
    jfloatArray jRotationsDeg,
    jfloatArray jScales,
    jfloatArray jLocalBoundsMinMax,
    jfloatArray jFrustumPlanes24,
    jfloatArray jOutWorldMatrices,
    jbyteArray jOutVisible
) {
    if (count <= 0 || !jPositions || !jRotationsDeg || !jScales ||
        !jLocalBoundsMinMax || !jFrustumPlanes24 || !jOutWorldMatrices || !jOutVisible) {
        return 0;
    }
    const int n = static_cast<int>(count);
    const int32_t* parents = jParentIndices ? env->GetIntArrayElements(jParentIndices, nullptr) : nullptr;
    const float* pos = env->GetFloatArrayElements(jPositions, nullptr);
    const float* rot = env->GetFloatArrayElements(jRotationsDeg, nullptr);
    const float* scl = env->GetFloatArrayElements(jScales, nullptr);
    const float* bounds = env->GetFloatArrayElements(jLocalBoundsMinMax, nullptr);
    const float* planes = env->GetFloatArrayElements(jFrustumPlanes24, nullptr);
    float* worldOut = env->GetFloatArrayElements(jOutWorldMatrices, nullptr);
    int8_t* visOut = env->GetByteArrayElements(jOutVisible, nullptr);

    std::vector<uint8_t> state(static_cast<size_t>(n), 0);
    auto evalNode = [&](auto&& self, int idx) -> void {
        if (state[idx] == 2) return;
        if (state[idx] == 1) {
            setIdentityMat4(worldOut + idx * 16);
            return;
        }
        state[idx] = 1;
        float local[16];
        createTrsMat4(
            pos[idx * 3 + 0], pos[idx * 3 + 1], pos[idx * 3 + 2],
            rot[idx * 3 + 0], rot[idx * 3 + 1], rot[idx * 3 + 2],
            scl[idx * 3 + 0], scl[idx * 3 + 1], scl[idx * 3 + 2],
            local
        );
        int p = parents ? parents[idx] : -1;
        if (p >= 0 && p < n && p != idx) {
            self(self, p);
            mulMat4(worldOut + p * 16, local, worldOut + idx * 16);
        } else {
            std::memcpy(worldOut + idx * 16, local, 16 * sizeof(float));
        }
        state[idx] = 2;
    };

    int visibleCount = 0;
    for (int i = 0; i < n; ++i) {
        evalNode(evalNode, i);
        const float* wm = worldOut + i * 16;
        const float minX = bounds[i * 6 + 0], minY = bounds[i * 6 + 1], minZ = bounds[i * 6 + 2];
        const float maxX = bounds[i * 6 + 3], maxY = bounds[i * 6 + 4], maxZ = bounds[i * 6 + 5];
        const float lcx = (minX + maxX) * 0.5f;
        const float lcy = (minY + maxY) * 0.5f;
        const float lcz = (minZ + maxZ) * 0.5f;
        const float hx = (maxX - minX) * 0.5f;
        const float hy = (maxY - minY) * 0.5f;
        const float hz = (maxZ - minZ) * 0.5f;

        // Arvo world-AABB transform
        const float wcx = wm[0] * lcx + wm[4] * lcy + wm[8] * lcz + wm[12];
        const float wcy = wm[1] * lcx + wm[5] * lcy + wm[9] * lcz + wm[13];
        const float wcz = wm[2] * lcx + wm[6] * lcy + wm[10] * lcz + wm[14];
        const float ex = std::fabs(wm[0]) * hx + std::fabs(wm[4]) * hy + std::fabs(wm[8]) * hz + 0.05f;
        const float ey = std::fabs(wm[1]) * hx + std::fabs(wm[5]) * hy + std::fabs(wm[9]) * hz + 0.05f;
        const float ez = std::fabs(wm[2]) * hx + std::fabs(wm[6]) * hy + std::fabs(wm[10]) * hz + 0.05f;

        const float aMinX = wcx - ex, aMaxX = wcx + ex;
        const float aMinY = wcy - ey, aMaxY = wcy + ey;
        const float aMinZ = wcz - ez, aMaxZ = wcz + ez;

        bool visible = true;
        for (int p = 0; p < 6; ++p) {
            const float nx = planes[p * 4 + 0];
            const float ny = planes[p * 4 + 1];
            const float nz = planes[p * 4 + 2];
            const float d = planes[p * 4 + 3];
            const float pvx = (nx >= 0.0f) ? aMaxX : aMinX;
            const float pvy = (ny >= 0.0f) ? aMaxY : aMinY;
            const float pvz = (nz >= 0.0f) ? aMaxZ : aMinZ;
            if (nx * pvx + ny * pvy + nz * pvz + d < 0.0f) {
                visible = false;
                break;
            }
        }
        visOut[i] = visible ? 1 : 0;
        if (visible) ++visibleCount;
    }

    if (parents) env->ReleaseIntArrayElements(jParentIndices, const_cast<int32_t*>(parents), JNI_ABORT);
    env->ReleaseFloatArrayElements(jPositions, const_cast<float*>(pos), JNI_ABORT);
    env->ReleaseFloatArrayElements(jRotationsDeg, const_cast<float*>(rot), JNI_ABORT);
    env->ReleaseFloatArrayElements(jScales, const_cast<float*>(scl), JNI_ABORT);
    env->ReleaseFloatArrayElements(jLocalBoundsMinMax, const_cast<float*>(bounds), JNI_ABORT);
    env->ReleaseFloatArrayElements(jFrustumPlanes24, const_cast<float*>(planes), JNI_ABORT);
    env->ReleaseFloatArrayElements(jOutWorldMatrices, worldOut, 0);
    env->ReleaseByteArrayElements(jOutVisible, visOut, 0);
    return visibleCount;
}

// ============================================================================
// JNI 4: NATIVE 160x160 3D DRAPED-CLOTH & LIT-SPHERE THUMBNAIL RASTERIZER
// ============================================================================
JNIEXPORT jboolean JNICALL
Java_com_example_engine_model_NativeTurboBatchBridge_nativeRasterizeMaterialThumbnail(
    JNIEnv* env,
    jclass,
    jint mode, // 0 = Draped Cloth Mesh, 1 = Lit Sphere
    jint outSize,
    jint texSize,
    jintArray jAlbedo,
    jintArray jNormal,
    jintArray jRah,
    jfloatArray jPbrParams10,
    jfloatArray jPosX, jfloatArray jPosY, jfloatArray jPosZ,
    jfloatArray jNormX, jfloatArray jNormY, jfloatArray jNormZ,
    jfloatArray jTanX, jfloatArray jTanY, jfloatArray jTanZ,
    jfloatArray jU, jfloatArray jV, jfloatArray jFoldAo,
    jintArray jIndices,
    jintArray jOutArgb
) {
    if (!jAlbedo || !jNormal || !jRah || !jPbrParams10 || !jOutArgb || outSize <= 0 || texSize <= 0) {
        return JNI_FALSE;
    }
    const int32_t* albedo = env->GetIntArrayElements(jAlbedo, nullptr);
    const int32_t* normal = env->GetIntArrayElements(jNormal, nullptr);
    const int32_t* rah = env->GetIntArrayElements(jRah, nullptr);
    const float* pbr = env->GetFloatArrayElements(jPbrParams10, nullptr);
    int32_t* outPixels = env->GetIntArrayElements(jOutArgb, nullptr);

    if (mode == 0) {
        if (!jPosX || !jPosY || !jPosZ || !jNormX || !jNormY || !jNormZ ||
            !jTanX || !jTanY || !jTanZ || !jU || !jV || !jFoldAo || !jIndices) {
            env->ReleaseIntArrayElements(jAlbedo, const_cast<int32_t*>(albedo), JNI_ABORT);
            env->ReleaseIntArrayElements(jNormal, const_cast<int32_t*>(normal), JNI_ABORT);
            env->ReleaseIntArrayElements(jRah, const_cast<int32_t*>(rah), JNI_ABORT);
            env->ReleaseFloatArrayElements(jPbrParams10, const_cast<float*>(pbr), JNI_ABORT);
            env->ReleaseIntArrayElements(jOutArgb, outPixels, JNI_ABORT);
            return JNI_FALSE;
        }
        const int vCount = env->GetArrayLength(jPosX);
        const int triCount = env->GetArrayLength(jIndices) / 3;
        const float* pxA = env->GetFloatArrayElements(jPosX, nullptr);
        const float* pyA = env->GetFloatArrayElements(jPosY, nullptr);
        const float* pzA = env->GetFloatArrayElements(jPosZ, nullptr);
        const float* nxA = env->GetFloatArrayElements(jNormX, nullptr);
        const float* nyA = env->GetFloatArrayElements(jNormY, nullptr);
        const float* nzA = env->GetFloatArrayElements(jNormZ, nullptr);
        const float* txA = env->GetFloatArrayElements(jTanX, nullptr);
        const float* tyA = env->GetFloatArrayElements(jTanY, nullptr);
        const float* tzA = env->GetFloatArrayElements(jTanZ, nullptr);
        const float* uA = env->GetFloatArrayElements(jU, nullptr);
        const float* vA = env->GetFloatArrayElements(jV, nullptr);
        const float* aoA = env->GetFloatArrayElements(jFoldAo, nullptr);
        const int32_t* idxA = env->GetIntArrayElements(jIndices, nullptr);

        const int ss = (outSize <= 180) ? 2 : 1;
        const int w = outSize * ss;
        const int h = outSize * ss;
        const int total = w * h;
        std::vector<float> colR(total), colG(total), colB(total);
        std::vector<float> zBuf(total, std::numeric_limits<float>::infinity());

        const float invW = 2.0f / static_cast<float>(std::max(1, w - 1));
        const float invH = 2.0f / static_cast<float>(std::max(1, h - 1));
        for (int py = 0; py < h; ++py) {
            const float ndcY = 1.0f - py * invH;
            const int row = py * w;
            for (int px = 0; px < w; ++px) {
                const float ndcX = px * invW - 1.0f;
                const float dSq = ndcX * ndcX + ndcY * ndcY;
                const float bgGrad = clampF(1.0f - dSq * 0.22f, 0.68f, 1.06f);
                const float shDist = (ndcX * 0.90f) * (ndcX * 0.90f) + ((ndcY + 0.80f) * 3.0f) * ((ndcY + 0.80f) * 3.0f);
                const float floorShadow = (ndcY < -0.58f) ? (1.0f - smoothstepF(0.75f, 0.08f, shDist) * 0.50f) : 1.0f;
                const int idx = row + px;
                colR[idx] = 0.098f * bgGrad * floorShadow;
                colG[idx] = 0.104f * bgGrad * floorShadow;
                colB[idx] = 0.118f * bgGrad * floorShadow;
            }
        }

        const float eyeX = 0.0f, eyeY = 0.36f, eyeZ = 3.10f;
        const float targetY = -0.08f;
        float fx = -eyeX, fy = targetY - eyeY, fz = -eyeZ;
        float fLen = std::sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fLen; fy /= fLen; fz /= fLen;
        float rx = -fz, ry = 0.0f, rz = fx;
        float rLen = std::sqrt(rx * rx + rz * rz);
        rx /= rLen; rz /= rLen;
        const float ux = ry * fz - rz * fy;
        const float uy = rz * fx - rx * fz;
        const float uz = rx * fy - ry * fx;
        const float focal = 2.55f;

        std::vector<float> scrX(vCount), scrY(vCount), camZ(vCount);
        for (int i = 0; i < vCount; ++i) {
            float dx = pxA[i] - eyeX, dy = pyA[i] - eyeY, dz = pzA[i] - eyeZ;
            float cx = dx * rx + dy * ry + dz * rz;
            float cy = dx * ux + dy * uy + dz * uz;
            float cz = std::max(0.1f, dx * fx + dy * fy + dz * fz);
            camZ[i] = cz;
            float invZ = focal / cz;
            scrX[i] = (cx * invZ * 0.5f + 0.5f) * (w - 1);
            scrY[i] = (0.5f - cy * invZ * 0.5f) * (h - 1);
        }

        const float uvRepeat = clampF(pbr[2] * 0.42f, 1.2f, 3.2f);
        const float bumpStrength = clampF(pbr[1] * 0.85f, 0.15f, 1.15f);
        const float sheenBoost = clampF(0.20f + pbr[3] * 0.34f, 0.18f, 0.62f);

        float aTmp[3], nTmp[3], rTmp[3], lit[3];
        for (int t = 0; t < triCount; ++t) {
            int i0 = idxA[t * 3 + 0], i1 = idxA[t * 3 + 1], i2 = idxA[t * 3 + 2];
            float x0 = scrX[i0], y0 = scrY[i0];
            float x1 = scrX[i1], y1 = scrY[i1];
            float x2 = scrX[i2], y2 = scrY[i2];
            float area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (std::fabs(area) < 1e-4f) continue;
            float invArea = 1.0f / area;
            bool flipN = area > 0.0f;

            int minX = std::max(0, static_cast<int>(std::floor(std::min({x0, x1, x2}))));
            int maxX = std::min(w - 1, static_cast<int>(std::floor(std::max({x0, x1, x2}))) + 1);
            int minY = std::max(0, static_cast<int>(std::floor(std::min({y0, y1, y2}))));
            int maxY = std::min(h - 1, static_cast<int>(std::floor(std::max({y0, y1, y2}))) + 1);

            for (int py = minY; py <= maxY; ++py) {
                float fyP = py + 0.5f;
                int rowOff = py * w;
                for (int px = minX; px <= maxX; ++px) {
                    float fxP = px + 0.5f;
                    float w0 = ((x1 - fxP) * (y2 - fyP) - (y1 - fyP) * (x2 - fxP)) * invArea;
                    float w1 = ((x2 - fxP) * (y0 - fyP) - (y2 - fyP) * (x0 - fxP)) * invArea;
                    float w2 = 1.0f - w0 - w1;
                    if (w0 < -1e-4f || w1 < -1e-4f || w2 < -1e-4f) continue;

                    float depth = w0 * camZ[i0] + w1 * camZ[i1] + w2 * camZ[i2];
                    int pixIdx = rowOff + px;
                    if (depth >= zBuf[pixIdx]) continue;
                    zBuf[pixIdx] = depth;

                    float nx = w0 * nxA[i0] + w1 * nxA[i1] + w2 * nxA[i2];
                    float ny = w0 * nyA[i0] + w1 * nyA[i1] + w2 * nyA[i2];
                    float nz = w0 * nzA[i0] + w1 * nzA[i1] + w2 * nzA[i2];
                    if (flipN) { nx = -nx; ny = -ny; nz = -nz; }
                    float nLen = std::max(1e-5f, std::sqrt(nx * nx + ny * ny + nz * nz));
                    nx /= nLen; ny /= nLen; nz /= nLen;

                    float tx = w0 * txA[i0] + w1 * txA[i1] + w2 * txA[i2];
                    float ty = w0 * tyA[i0] + w1 * tyA[i1] + w2 * tyA[i2];
                    float tz = w0 * tzA[i0] + w1 * tzA[i1] + w2 * tzA[i2];
                    float tLen = std::max(1e-5f, std::sqrt(tx * tx + ty * ty + tz * tz));
                    tx /= tLen; ty /= tLen; tz /= tLen;

                    float bx = ny * tz - nz * ty;
                    float by = nz * tx - nx * tz;
                    float bz = nx * ty - ny * tx;

                    float u = (w0 * uA[i0] + w1 * uA[i1] + w2 * uA[i2]) * uvRepeat;
                    float v = (w0 * vA[i0] + w1 * vA[i1] + w2 * vA[i2]) * uvRepeat;
                    float foldAoVal = (w0 * aoA[i0] + w1 * aoA[i1] + w2 * aoA[i2]) * (flipN ? 0.58f : 1.0f);

                    sampleBilinearWrapped(albedo, texSize, u, v, aTmp);
                    sampleBilinearWrapped(normal, texSize, u, v, nTmp);
                    sampleBilinearWrapped(rah, texSize, u, v, rTmp);

                    nTmp[0] = nTmp[0] * 2.0f - 1.0f;
                    nTmp[1] = nTmp[1] * 2.0f - 1.0f;
                    nTmp[2] = nTmp[2] * 2.0f - 1.0f;
                    float snL = std::max(1e-5f, std::sqrt(nTmp[0] * nTmp[0] + nTmp[1] * nTmp[1] + nTmp[2] * nTmp[2]));
                    float tnX = (nTmp[0] / snL) * bumpStrength;
                    float tnY = (nTmp[1] / snL) * bumpStrength;
                    float tnZ = (nTmp[2] / snL);

                    float pnx = tx * tnX + bx * tnY + nx * tnZ;
                    float pny = ty * tnX + by * tnY + ny * tnZ;
                    float pnz = tz * tnX + bz * tnY + nz * tnZ;
                    float pnLen = std::max(1e-5f, std::sqrt(pnx * pnx + pny * pny + pnz * pnz));
                    pnx /= pnLen; pny /= pnLen; pnz /= pnLen;

                    shadeStudioPixel(
                        aTmp[0], aTmp[1], aTmp[2],
                        rTmp[0], rTmp[1], pbr,
                        pnx, pny, pnz,
                        0.0f, 0.14f, 0.99f,
                        -0.46f, 0.68f, 0.56f,
                        0.68f, 0.16f, 0.71f,
                        0.54f, 0.44f, -0.71f,
                        foldAoVal, sheenBoost, lit
                    );
                    colR[pixIdx] = lit[0];
                    colG[pixIdx] = lit[1];
                    colB[pixIdx] = lit[2];
                }
            }
        }

        if (ss == 2) {
            for (int oy = 0; oy < outSize; ++oy) {
                int y0 = (oy << 1) * w;
                int y1 = ((oy << 1) + 1) * w;
                int outRow = oy * outSize;
                for (int ox = 0; ox < outSize; ++ox) {
                    int x0 = ox << 1;
                    int x1 = x0 + 1;
                    float r = (colR[y0 + x0] + colR[y0 + x1] + colR[y1 + x0] + colR[y1 + x1]) * 0.25f;
                    float g = (colG[y0 + x0] + colG[y0 + x1] + colG[y1 + x0] + colG[y1 + x1]) * 0.25f;
                    float b = (colB[y0 + x0] + colB[y0 + x1] + colB[y1 + x0] + colB[y1 + x1]) * 0.25f;
                    outPixels[outRow + ox] = packArgb(r, g, b);
                }
            }
        } else {
            for (int i = 0; i < total; ++i) {
                outPixels[i] = packArgb(colR[i], colG[i], colB[i]);
            }
        }

        env->ReleaseFloatArrayElements(jPosX, const_cast<float*>(pxA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jPosY, const_cast<float*>(pyA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jPosZ, const_cast<float*>(pzA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jNormX, const_cast<float*>(nxA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jNormY, const_cast<float*>(nyA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jNormZ, const_cast<float*>(nzA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jTanX, const_cast<float*>(txA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jTanY, const_cast<float*>(tyA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jTanZ, const_cast<float*>(tzA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jU, const_cast<float*>(uA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jV, const_cast<float*>(vA), JNI_ABORT);
        env->ReleaseFloatArrayElements(jFoldAo, const_cast<float*>(aoA), JNI_ABORT);
        env->ReleaseIntArrayElements(jIndices, const_cast<int32_t*>(idxA), JNI_ABORT);
    } else {
        // Mode 1: 2x2 AA Analytical Lit Sphere
        const float radius = 0.84f;
        const float invSize = 2.0f / static_cast<float>(std::max(1, outSize - 1));
        const float halfStep = invSize * 0.25f;
        const float uvTile = clampF(pbr[2] * 0.42f, 0.85f, 2.2f);
        const float bumpStrength = clampF(pbr[1] * 0.95f, 0.10f, 1.35f);
        float aTmp[3], nTmp[3], rTmp[3], lit[3];

        for (int py = 0; py < outSize; ++py) {
            const float cy = 1.0f - py * invSize;
            const int rowOff = py * outSize;
            for (int px = 0; px < outSize; ++px) {
                const float cx = px * invSize - 1.0f;
                const float distSqCenter = cx * cx + cy * cy;
                const float bgGrad = clampF(1.0f - distSqCenter * 0.24f, 0.68f, 1.08f);
                const float shDist = (cx * 0.85f) * (cx * 0.85f) + ((cy + 0.78f) * 2.6f) * ((cy + 0.78f) * 2.6f);
                const float floorShadow = (cy < -0.58f) ? (1.0f - smoothstepF(0.65f, 0.08f, shDist) * 0.48f) : 1.0f;
                const float bgR = 0.105f * bgGrad * floorShadow;
                const float bgG = 0.110f * bgGrad * floorShadow;
                const float bgB = 0.125f * bgGrad * floorShadow;

                if (distSqCenter > (radius + 0.045f) * (radius + 0.045f)) {
                    outPixels[rowOff + px] = packArgb(bgR, bgG, bgB);
                    continue;
                }

                float accR = 0.0f, accG = 0.0f, accB = 0.0f;
                for (int syi = 0; syi <= 1; ++syi) {
                    const float ny = cy + ((syi == 0) ? halfStep : -halfStep);
                    for (int sxi = 0; sxi <= 1; ++sxi) {
                        const float nx = cx + ((sxi == 0) ? -halfStep : halfStep);
                        const float dSq = nx * nx + ny * ny;
                        if (dSq >= radius * radius) {
                            accR += bgR; accG += bgG; accB += bgB;
                            continue;
                        }
                        const float sx = clampF(nx / radius, -0.999f, 0.999f);
                        const float sy = clampF(ny / radius, -0.999f, 0.999f);
                        const float sz = std::sqrt(std::max(0.0001f, 1.0f - sx * sx - sy * sy));

                        const float u = (std::atan2(sx, sz) / kPi * 0.90f + 0.5f) * uvTile;
                        const float v = (sy * 0.65f + 0.5f) * uvTile;
                        sampleBilinearWrapped(albedo, texSize, u, v, aTmp);
                        sampleBilinearWrapped(normal, texSize, u, v, nTmp);
                        sampleBilinearWrapped(rah, texSize, u, v, rTmp);

                        nTmp[0] = nTmp[0] * 2.0f - 1.0f;
                        nTmp[1] = nTmp[1] * 2.0f - 1.0f;
                        nTmp[2] = nTmp[2] * 2.0f - 1.0f;
                        float snL = std::max(1e-5f, std::sqrt(nTmp[0] * nTmp[0] + nTmp[1] * nTmp[1] + nTmp[2] * nTmp[2]));
                        const float tnX = (nTmp[0] / snL) * bumpStrength;
                        const float tnY = (nTmp[1] / snL) * bumpStrength;
                        const float tnZ = (nTmp[2] / snL);

                        const float tLen = std::max(0.001f, std::sqrt(sx * sx + sz * sz));
                        const float tx = sz / tLen, ty = 0.0f, tz = -sx / tLen;
                        const float bx = -sy * tx, by = tLen, bz = -sy * tz;
                        float nmx = tx * tnX + bx * tnY + sx * tnZ;
                        float nmy = ty * tnX + by * tnY + sy * tnZ;
                        float nmz = tz * tnX + bz * tnY + sz * tnZ;
                        const float nLen = std::max(0.0001f, std::sqrt(nmx * nmx + nmy * nmy + nmz * nmz));
                        nmx /= nLen; nmy /= nLen; nmz /= nLen;

                        shadeStudioPixel(
                            aTmp[0], aTmp[1], aTmp[2],
                            rTmp[0], rTmp[1], pbr,
                            nmx, nmy, nmz,
                            0.0f, 0.0f, 1.0f,
                            -0.48f, 0.68f, 0.55f,
                            0.70f, 0.15f, 0.69f,
                            0.56f, 0.42f, -0.71f,
                            0.78f + 0.22f * sz, 0.0f, lit
                        );
                        accR += lit[0]; accG += lit[1]; accB += lit[2];
                    }
                }
                outPixels[rowOff + px] = packArgb(accR * 0.25f, accG * 0.25f, accB * 0.25f);
            }
        }
    }

    env->ReleaseIntArrayElements(jAlbedo, const_cast<int32_t*>(albedo), JNI_ABORT);
    env->ReleaseIntArrayElements(jNormal, const_cast<int32_t*>(normal), JNI_ABORT);
    env->ReleaseIntArrayElements(jRah, const_cast<int32_t*>(rah), JNI_ABORT);
    env->ReleaseFloatArrayElements(jPbrParams10, const_cast<float*>(pbr), JNI_ABORT);
    env->ReleaseIntArrayElements(jOutArgb, outPixels, 0);
    return JNI_TRUE;
}

} // extern "C"
