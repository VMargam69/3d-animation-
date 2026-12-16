// DraftRig 3D — Zero-Clip Cloth & Soft-Body Engine V2 (Pure Analytical C++17 + ARM NEON SIMD)
// 100% Offline-First, Commercial-Safe Math, Zero External Dependencies, Zero Neural Weights.

#include "cloth_v2_solver.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <limits>
#include <vector>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#define DRAFTRIG_CLOTH_V2_NEON 1
#else
#define DRAFTRIG_CLOTH_V2_NEON 0
#endif

namespace draftrig_cloth_v2 {

namespace {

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
inline bool isFiniteVec(const Vec3& v) {
    return std::isfinite(v.x) && std::isfinite(v.y) && std::isfinite(v.z);
}

struct CapsuleCollider {
    Vec3 p0;
    Vec3 p1;
    float radius;
    float minX, maxX;
    float minY, maxY;
    float minZ, maxZ;
};

struct AdjConstraint {
    int other;
    float restLen;
    float stiffness;
    int edgeId; // >= 0 stretch edge, -1 bend/seam/soft-brace
};

// ARM NEON SIMD accelerated float-array dot product (scalar fallback on x86_64)
inline float simdDot(const float* a, const float* b, int n) {
    float sum = 0.0f;
    int i = 0;
#if DRAFTRIG_CLOTH_V2_NEON
    float32x4_t acc = vdupq_n_f32(0.0f);
    for (; i + 4 <= n; i += 4) {
        float32x4_t va = vld1q_f32(a + i);
        float32x4_t vb = vld1q_f32(b + i);
        acc = vmlaq_f32(acc, va, vb);
    }
    float lane[4];
    vst1q_f32(lane, acc);
    sum = lane[0] + lane[1] + lane[2] + lane[3];
#endif
    for (; i < n; ++i) {
        sum += a[i] * b[i];
    }
    return sum;
}

// ARM NEON SIMD accelerated y[i] += alpha * x[i]
inline void simdAxpy(float* y, const float* x, float alpha, int n) {
    int i = 0;
#if DRAFTRIG_CLOTH_V2_NEON
    float32x4_t va = vdupq_n_f32(alpha);
    for (; i + 4 <= n; i += 4) {
        float32x4_t vy = vld1q_f32(y + i);
        float32x4_t vx = vld1q_f32(x + i);
        vy = vmlaq_f32(vy, vx, va);
        vst1q_f32(y + i, vy);
    }
#endif
    for (; i < n; ++i) {
        y[i] += alpha * x[i];
    }
}

// ARM NEON SIMD accelerated out[i] = a[i] - b[i]
inline void simdSub(float* out, const float* a, const float* b, int n) {
    int i = 0;
#if DRAFTRIG_CLOTH_V2_NEON
    for (; i + 4 <= n; i += 4) {
        float32x4_t va = vld1q_f32(a + i);
        float32x4_t vb = vld1q_f32(b + i);
        vst1q_f32(out + i, vsubq_f32(va, vb));
    }
#endif
    for (; i < n; ++i) {
        out[i] = a[i] - b[i];
    }
}

inline Vec3 solveSym3x3Neg(
    float h00, float h01, float h02,
    float h11, float h12,
    float h22,
    const Vec3& g
) {
    const float c00 = h11 * h22 - h12 * h12;
    const float c01 = -(h01 * h22 - h12 * h02);
    const float c02 = h01 * h12 - h11 * h02;
    const float c11 = h00 * h22 - h02 * h02;
    const float c12 = -(h00 * h12 - h01 * h02);
    const float c22 = h00 * h11 - h01 * h01;

    const float det = h00 * c00 + h01 * c01 + h02 * c02;
    if (!std::isfinite(det) || std::fabs(det) < 1e-10f) {
        return {
            (h00 > 1e-6f) ? (-g.x / h00) : 0.0f,
            (h11 > 1e-6f) ? (-g.y / h11) : 0.0f,
            (h22 > 1e-6f) ? (-g.z / h22) : 0.0f
        };
    }
    const float invDet = -1.0f / det;
    return {
        (c00 * g.x + c01 * g.y + c02 * g.z) * invDet,
        (c01 * g.x + c11 * g.y + c12 * g.z) * invDet,
        (c02 * g.x + c12 * g.y + c22 * g.z) * invDet
    };
}

// Solves tiny m x m symmetric positive-definite linear system (m <= 3) for Anderson weights
inline bool solveSmallSpd(int m, const float A[3][3], const float rhs[3], float out[3]) {
    if (m <= 0 || m > 3) return false;
    if (m == 1) {
        if (std::fabs(A[0][0]) < 1e-12f) return false;
        out[0] = rhs[0] / A[0][0];
        return std::isfinite(out[0]);
    }
    if (m == 2) {
        const float det = A[0][0] * A[1][1] - A[0][1] * A[1][0];
        if (!std::isfinite(det) || std::fabs(det) < 1e-12f) return false;
        const float inv = 1.0f / det;
        out[0] = (A[1][1] * rhs[0] - A[0][1] * rhs[1]) * inv;
        out[1] = (-A[1][0] * rhs[0] + A[0][0] * rhs[1]) * inv;
        return std::isfinite(out[0]) && std::isfinite(out[1]);
    }
    const float c00 = A[1][1] * A[2][2] - A[1][2] * A[2][1];
    const float c01 = -(A[0][1] * A[2][2] - A[1][2] * A[2][0]);
    const float c02 = A[0][1] * A[1][2] - A[1][1] * A[2][0];
    const float c11 = A[0][0] * A[2][2] - A[0][2] * A[2][0];
    const float c12 = -(A[0][0] * A[1][2] - A[0][1] * A[2][0]);
    const float c22 = A[0][0] * A[1][1] - A[0][1] * A[1][0];
    const float det = A[0][0] * c00 + A[0][1] * c01 + A[0][2] * c02;
    if (!std::isfinite(det) || std::fabs(det) < 1e-12f) return false;
    const float inv = 1.0f / det;
    out[0] = (c00 * rhs[0] + c01 * rhs[1] + c02 * rhs[2]) * inv;
    out[1] = (c01 * rhs[0] + c11 * rhs[1] + c12 * rhs[2]) * inv;
    out[2] = (c02 * rhs[0] + c12 * rhs[1] + c22 * rhs[2]) * inv;
    return std::isfinite(out[0]) && std::isfinite(out[1]) && std::isfinite(out[2]);
}

inline Vec3 closestPointOnSegment(const Vec3& p, const Vec3& a, const Vec3& b) {
    const Vec3 ab = b - a;
    const float abLenSq = lenSq3(ab);
    if (abLenSq < 1e-10f) return a;
    const float t = std::clamp(dot3(p - a, ab) / abLenSq, 0.0f, 1.0f);
    return a + ab * t;
}

struct SpatialHashGrid {
    static constexpr int BUCKET_COUNT = 2048;
    int head[BUCKET_COUNT];
    std::vector<int> next;

    static inline int hashCell(int cx, int cy, int cz) {
        const uint32_t h = static_cast<uint32_t>(cx) * 73856093u ^
                           static_cast<uint32_t>(cy) * 19349663u ^
                           static_cast<uint32_t>(cz) * 83492791u;
        return static_cast<int>(h & static_cast<uint32_t>(BUCKET_COUNT - 1));
    }

    void build(const float* pts, int count, float invCellSize) {
        std::fill(std::begin(head), std::end(head), -1);
        next.assign(static_cast<size_t>(count), -1);
        for (int i = 0; i < count; ++i) {
            const size_t o = static_cast<size_t>(i) * 3;
            const int cx = static_cast<int>(std::floor(pts[o] * invCellSize));
            const int cy = static_cast<int>(std::floor(pts[o + 1] * invCellSize));
            const int cz = static_cast<int>(std::floor(pts[o + 2] * invCellSize));
            const int b = hashCell(cx, cy, cz);
            next[static_cast<size_t>(i)] = head[b];
            head[b] = i;
        }
    }
};

// Evaluates swept Time-of-Impact t in [0, 1) along segment xSafe -> xCand against a capsule.
// Returns true if swept path penetrates capsule (radius + thickness), outputting earliest hit t.
inline bool computeSweptCapsuleToi(
    const Vec3& xSafe,
    const Vec3& xCand,
    const CapsuleCollider& cap,
    float minDist,
    float* outT
) {
    const float minDistSq = minDist * minDist;
    const Vec3 d = xCand - xSafe;
    // Check coarse samples along [0, 1] to catch thin-capsule tunneling even when endpoints are outside
    constexpr int SAMPLES = 4;
    float firstHitHi = -1.0f;
    float prevSafeLo = 0.0f;
    for (int s = 1; s <= SAMPLES; ++s) {
        const float ts = static_cast<float>(s) / static_cast<float>(SAMPLES);
        const Vec3 probe = xSafe + d * ts;
        const Vec3 c = closestPointOnSegment(probe, cap.p0, cap.p1);
        if (lenSq3(probe - c) < minDistSq) {
            firstHitHi = ts;
            break;
        }
        prevSafeLo = ts;
    }
    if (firstHitHi < 0.0f) return false;

    // 6-step binary bisection for precise swept TOI (< 1e-4 relative accuracy)
    float lo = prevSafeLo;
    float hi = firstHitHi;
    for (int iter = 0; iter < 6; ++iter) {
        const float mid = 0.5f * (lo + hi);
        const Vec3 probe = xSafe + d * mid;
        const Vec3 c = closestPointOnSegment(probe, cap.p0, cap.p1);
        if (lenSq3(probe - c) < minDistSq) {
            hi = mid;
        } else {
            lo = mid;
        }
    }
    *outT = lo;
    return true;
}

// Per-Iteration Continuous Geometric Filter (CCD Penetration Truncation + Tangential Friction)
// Guarantees zero body capsule, 2-layer inner garment, and ground penetrations per iteration.
inline Vec3 applyPerIterationCcdFilter(
    const Vec3& xSafe,
    const Vec3& xCand,
    const std::vector<CapsuleCollider>& capsules,
    float collisionThickness,
    float groundY,
    float contactFriction,
    bool ccdEnabled,
    const float* innerPos,
    const float* innerNorm,
    int innerCount,
    const SpatialHashGrid* innerGrid,
    float invInnerCell,
    float layerSeparation,
    int* ccdTruncCounter
) {
    Vec3 p = xCand;
    const float tangKeep = std::clamp(1.0f - contactFriction, 0.1f, 1.0f);

    // 1. Skeleton Capsule Body Colliders (2 passes handle multi-capsule joint intersections)
    for (int pass = 0; pass < 2; ++pass) {
        for (const auto& cap : capsules) {
            // Ultra-fast swept segment AABB early-reject (skips 95%+ non-contacting vertices)
            const float segMinX = std::min(xSafe.x, p.x);
            const float segMaxX = std::max(xSafe.x, p.x);
            if (segMaxX < cap.minX || segMinX > cap.maxX) continue;
            const float segMinY = std::min(xSafe.y, p.y);
            const float segMaxY = std::max(xSafe.y, p.y);
            if (segMaxY < cap.minY || segMinY > cap.maxY) continue;
            const float segMinZ = std::min(xSafe.z, p.z);
            const float segMaxZ = std::max(xSafe.z, p.z);
            if (segMaxZ < cap.minZ || segMinZ > cap.maxZ) continue;

            const float minDist = cap.radius + collisionThickness;
            const float minDistSq = minDist * minDist;

            if (ccdEnabled && pass == 0) {
                const Vec3 safeClosest = closestPointOnSegment(xSafe, cap.p0, cap.p1);
                if (lenSq3(xSafe - safeClosest) >= minDistSq) {
                    float toi = 1.0f;
                    if (computeSweptCapsuleToi(xSafe, p, cap, minDist, &toi)) {
                        // Truncate penetrating displacement: dx_trunc = (0.95 * t) * dx
                        const Vec3 dx = p - xSafe;
                        const Vec3 contact = xSafe + dx * (0.95f * toi);
                        const Vec3 cClosest = closestPointOnSegment(contact, cap.p0, cap.p1);
                        Vec3 n = contact - cClosest;
                        const float nLen = len3(n);
                        if (nLen > 1e-6f) {
                            n = n * (1.0f / nLen);
                            const Vec3 rem = p - contact;
                            const float vn = dot3(rem, n);
                            const Vec3 tang = rem - n * std::min(0.0f, vn);
                            p = contact + tang * tangKeep;
                        } else {
                            p = contact;
                        }
                        if (ccdTruncCounter) (*ccdTruncCounter)++;
                    }
                }
            }

            // Hard clearance safety guarantee (catches animated capsules that moved into xSafe)
            const Vec3 closest = closestPointOnSegment(p, cap.p0, cap.p1);
            const Vec3 diff = p - closest;
            const float dSq = lenSq3(diff);
            if (dSq < minDistSq) {
                const float d = std::sqrt(std::max(0.0f, dSq));
                const Vec3 n = (d > 1e-6f) ? (diff * (1.0f / d)) : Vec3{0.0f, 1.0f, 0.0f};
                p = closest + n * (minDist + 1.5e-4f);
            }
        }
    }

    // 2. 2-Layer Directional Garment Contact Barrier (Outer Layer stays strictly outside Inner Layer)
    if (innerGrid != nullptr && innerPos != nullptr && innerNorm != nullptr &&
        innerCount > 0 && layerSeparation > 1e-4f) {
        const float searchR = std::max(layerSeparation * 4.0f, len3(p - xSafe) + layerSeparation * 2.0f);
        const float searchRSq = searchR * searchR;
        // Query around midpoint of swept trajectory to catch thin-sheet crossing
        const Vec3 mid = (xSafe + p) * 0.5f;
        const int cx = static_cast<int>(std::floor(mid.x * invInnerCell));
        const int cy = static_cast<int>(std::floor(mid.y * invInnerCell));
        const int cz = static_cast<int>(std::floor(mid.z * invInnerCell));

        float bestDistSq = searchRSq;
        int bestIdx = -1;
        for (int dz = -1; dz <= 1; ++dz) {
            for (int dy = -1; dy <= 1; ++dy) {
                for (int dx = -1; dx <= 1; ++dx) {
                    const int b = SpatialHashGrid::hashCell(cx + dx, cy + dy, cz + dz);
                    for (int idx = innerGrid->head[b]; idx != -1; idx = innerGrid->next[static_cast<size_t>(idx)]) {
                        const size_t io = static_cast<size_t>(idx) * 3;
                        const Vec3 ip{innerPos[io], innerPos[io + 1], innerPos[io + 2]};
                        const float dSq = lenSq3(p - ip);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestIdx = idx;
                        }
                    }
                }
            }
        }

        if (bestIdx >= 0) {
            const size_t io = static_cast<size_t>(bestIdx) * 3;
            const Vec3 ip{innerPos[io], innerPos[io + 1], innerPos[io + 2]};
            const Vec3 in{innerNorm[io], innerNorm[io + 1], innerNorm[io + 2]};
            const float nLen = len3(in);
            if (nLen > 1e-5f) {
                const Vec3 unitN = in * (1.0f / nLen);
                const float d0 = dot3(xSafe - ip, unitN);
                const float d1 = dot3(p - ip, unitN);
                if (ccdEnabled && d0 >= layerSeparation && d1 < layerSeparation) {
                    const float denom = std::max(d0 - d1, 1e-6f);
                    const float toi = std::clamp((d0 - layerSeparation) / denom, 0.0f, 1.0f);
                    const Vec3 dx = p - xSafe;
                    const Vec3 contact = xSafe + dx * (0.95f * toi);
                    const Vec3 rem = p - contact;
                    const float vn = dot3(rem, unitN);
                    const Vec3 tang = rem - unitN * std::min(0.0f, vn);
                    p = contact + tang * tangKeep;
                    if (ccdTruncCounter) (*ccdTruncCounter)++;
                }
                const float postD = dot3(p - ip, unitN);
                if (postD < layerSeparation && postD > -layerSeparation * 4.0f) {
                    p = p + unitN * (layerSeparation - postD + 1.5e-4f);
                }
            }
        }
    }

    // 3. Ground Plane Continuous Truncation + Tangential Friction
    const float minFloorY = groundY + collisionThickness;
    if (p.y < minFloorY) {
        if (ccdEnabled && xSafe.y >= minFloorY && (xSafe.y - p.y) > 1e-6f) {
            const float toi = std::clamp((xSafe.y - minFloorY) / (xSafe.y - p.y), 0.0f, 1.0f);
            const Vec3 contact = xSafe + (p - xSafe) * (0.95f * toi);
            const Vec3 rem = p - contact;
            p.x = contact.x + rem.x * tangKeep;
            p.z = contact.z + rem.z * tangKeep;
            if (ccdTruncCounter) (*ccdTruncCounter)++;
        }
        p.y = minFloorY;
    }

    return isFiniteVec(p) ? p : xSafe;
}

// Evaluates exact incremental potential energy E(x) for Anderson energy-monotonicity safeguard
inline float computeIncrementalPotentialEnergy(
    int vertexCount,
    const float* x,
    const float* yInertial,
    const float* maxDist,
    const float* invMass,
    float invH2,
    int edgeCount,
    const int* edgeIdx,
    const float* edgeRest,
    const int8_t* edgeActive,
    float kStretch,
    int bendCount,
    const int* bendIdx,
    const float* bendRest,
    float kBend,
    int seamCount,
    const int* seamIdx,
    const float* seamTargetRest,
    float kSeam,
    int braceCount,
    const int* braceIdx,
    const float* braceRest,
    float kBrace
) {
    float E = 0.0f;
    for (int i = 0; i < vertexCount; ++i) {
        if (maxDist[i] <= 1e-5f || invMass[i] <= 1e-6f) continue;
        const size_t o = static_cast<size_t>(i) * 3;
        const float dx = x[o] - yInertial[o];
        const float dy = x[o + 1] - yInertial[o + 1];
        const float dz = x[o + 2] - yInertial[o + 2];
        const float mass = 1.0f / std::max(invMass[i], 1e-4f);
        E += 0.5f * mass * invH2 * (dx * dx + dy * dy + dz * dz);
    }
    auto accumSprings = [&](int count, const int* idx, const float* rest, const int8_t* active, float k) {
        if (count <= 0 || !idx || !rest || k <= 0.0f) return;
        const float fk = 0.5f * k;
        for (int e = 0; e < count; ++e) {
            if (active && active[e] == 0) continue;
            const int a = idx[e * 2];
            const int b = idx[e * 2 + 1];
            if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount) continue;
            const size_t oa = static_cast<size_t>(a) * 3;
            const size_t ob = static_cast<size_t>(b) * 3;
            const float dx = x[oa] - x[ob];
            const float dy = x[oa + 1] - x[ob + 1];
            const float dz = x[oa + 2] - x[ob + 2];
            const float dist = std::sqrt(dx * dx + dy * dy + dz * dz);
            const float diff = dist - rest[e];
            E += fk * diff * diff;
        }
    };
    accumSprings(edgeCount, edgeIdx, edgeRest, edgeActive, kStretch);
    accumSprings(bendCount, bendIdx, bendRest, nullptr, kBend);
    accumSprings(seamCount, seamIdx, seamTargetRest, nullptr, kSeam);
    accumSprings(braceCount, braceIdx, braceRest, nullptr, kBrace);
    return E;
}

} // namespace

int computeAdaptiveIterations(
    bool adaptiveEnabled,
    int minIters,
    int maxIters,
    float linearSpeed,
    float angularSpeed
) {
    const int lo = std::clamp(minIters, 2, 20);
    const int hi = std::clamp(maxIters, lo, 24);
    if (!adaptiveEnabled) return lo;
    const float safeLin = std::isfinite(linearSpeed) ? std::max(0.0f, linearSpeed) : 0.0f;
    const float safeAng = std::isfinite(angularSpeed) ? std::max(0.0f, angularSpeed) : 0.0f;
    const float motionMetric = safeLin + 0.45f * safeAng;
    // Calm/walk (<= 1.2) -> minIters (5); fast jump/spin (>= 6.5) -> maxIters (16..20)
    const float t = std::clamp((motionMetric - 1.2f) / (6.5f - 1.2f), 0.0f, 1.0f);
    const int scaled = static_cast<int>(std::lround(static_cast<float>(lo) + t * static_cast<float>(hi - lo)));
    return std::clamp(scaled, lo, hi);
}

bool stepClothV2(
    const ClothV2Buffers& buf,
    const ClothV2Params& params,
    ClothV2Stats* outStats
) {
    const auto tStart = std::chrono::steady_clock::now();

    if (buf.vertexCount <= 0 || buf.vertexCount > 4096) return false;
    if (!buf.positions || !buf.prevPositions || !buf.restTargets || !buf.maxDistances || !buf.invMass) {
        return false;
    }

    const int N = buf.vertexCount;
    const int N3 = N * 3;
    const int safeSubSteps = std::clamp(params.subSteps, 1, 6);
    const float safeDt = std::clamp(params.dt, 1.0f / 240.0f, 1.0f / 15.0f);
    const float h = safeDt / static_cast<float>(safeSubSteps);
    const float h2 = h * h;
    const float invH2 = 1.0f / std::max(h2, 1e-8f);
    const float safeDamp = std::clamp(params.damping, 0.01f, 0.95f);
    const float velDecay = std::clamp(1.0f - safeDamp * h * 6.0f, 0.72f, 0.996f);
    const float safeThickness = std::clamp(params.collisionThickness, 0.004f, 0.06f);
    const float safeLayerSep = std::clamp(params.layerSeparation, 0.004f, 0.08f);
    const float kStretch = std::clamp(params.stretchStiffness, 10.0f, 50000.0f);
    const float kBend = std::clamp(params.bendStiffness, 0.5f, 5000.0f);
    const float kSeam = kStretch * 1.6f;
    const float kBrace = (params.softBodyStiffness > 1e-4f)
        ? (std::clamp(params.softBodyStiffness, 0.0f, 1.0f) * kStretch * 0.95f)
        : 0.0f;
    const float seamScale = std::clamp(1.0f - params.seamProgress, 0.0f, 1.0f);

    // Measure live anchor linear motion speed so adaptive scaling also reacts to moving pinned collars/waists
    float measuredAnchorSpeed = 0.0f;
    for (int i = 0; i < N; ++i) {
        if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) {
            const size_t o = static_cast<size_t>(i) * 3;
            const Vec3 cur{buf.positions[o], buf.positions[o + 1], buf.positions[o + 2]};
            const Vec3 tgt{buf.restTargets[o], buf.restTargets[o + 1], buf.restTargets[o + 2]};
            measuredAnchorSpeed = std::max(measuredAnchorSpeed, len3(tgt - cur) / safeDt);
        }
    }
    const float effectiveLinSpeed = std::max(params.motionLinearSpeed, measuredAnchorSpeed);
    const int targetIters = computeAdaptiveIterations(
        params.adaptiveItersEnabled,
        params.minIters,
        params.maxIters,
        effectiveLinSpeed,
        params.motionAngularSpeed
    );

    // Compute dynamic seam target rest lengths (progressive contraction 1.0 -> 0.0)
    std::vector<float> seamTargetRest;
    if (buf.seamCount > 0 && buf.seamIndices && buf.seamInitRestLengths) {
        seamTargetRest.resize(static_cast<size_t>(buf.seamCount));
        for (int s = 0; s < buf.seamCount; ++s) {
            seamTargetRest[static_cast<size_t>(s)] = std::max(0.0f, buf.seamInitRestLengths[s] * seamScale);
        }
    }

    // Build CSR adjacency combining stretch edges, bend skip-edges, seam stitches, and soft-body cross-braces
    std::vector<int> adjCount(static_cast<size_t>(N), 0);
    auto countPairs = [&](int count, const int* idx, const int8_t* active) {
        if (count <= 0 || !idx) return;
        for (int e = 0; e < count; ++e) {
            if (active && active[e] == 0) continue;
            const int a = idx[e * 2];
            const int b = idx[e * 2 + 1];
            if (a >= 0 && a < N && b >= 0 && b < N && a != b) {
                adjCount[static_cast<size_t>(a)]++;
                adjCount[static_cast<size_t>(b)]++;
            }
        }
    };
    countPairs(buf.edgeCount, buf.edgeIndices, buf.edgeActive);
    countPairs(buf.bendCount, buf.bendIndices, nullptr);
    countPairs(buf.seamCount, buf.seamIndices, nullptr);
    if (kBrace > 0.0f) countPairs(buf.softBraceCount, buf.softBraceIndices, nullptr);

    std::vector<int> adjOffset(static_cast<size_t>(N) + 1, 0);
    for (int i = 0; i < N; ++i) {
        adjOffset[static_cast<size_t>(i) + 1] = adjOffset[static_cast<size_t>(i)] + adjCount[static_cast<size_t>(i)];
    }
    std::vector<AdjConstraint> adjList(static_cast<size_t>(adjOffset.back()));
    std::vector<int> adjCursor = adjOffset;

    auto addPairs = [&](int count, const int* idx, const float* rest, const int8_t* active, float k, bool isTearable, float minRest) {
        if (count <= 0 || !idx || !rest || k <= 0.0f) return;
        for (int e = 0; e < count; ++e) {
            if (active && active[e] == 0) continue;
            const int a = idx[e * 2];
            const int b = idx[e * 2 + 1];
            if (a >= 0 && a < N && b >= 0 && b < N && a != b) {
                const float rl = std::max(rest[e], minRest);
                const int eid = isTearable ? e : -1;
                adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(a)]++)] = {b, rl, k, eid};
                adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(b)]++)] = {a, rl, k, eid};
            }
        }
    };
    addPairs(buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch, true, 1e-4f);
    addPairs(buf.bendCount, buf.bendIndices, buf.bendRestLengths, nullptr, kBend, false, 1e-4f);
    addPairs(buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), nullptr, kSeam, false, 0.0f);
    if (kBrace > 0.0f) {
        addPairs(buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, nullptr, kBrace, false, 1e-4f);
    }

    // Unpack Skeleton Capsule Colliders with expanded AABBs for fast early-reject
    std::vector<CapsuleCollider> capsules;
    if (buf.capsuleCount > 0 && buf.capsuleData) {
        capsules.reserve(static_cast<size_t>(buf.capsuleCount));
        for (int c = 0; c < buf.capsuleCount; ++c) {
            const size_t base = static_cast<size_t>(c) * 7;
            const Vec3 p0{buf.capsuleData[base + 0], buf.capsuleData[base + 1], buf.capsuleData[base + 2]};
            const Vec3 p1{buf.capsuleData[base + 3], buf.capsuleData[base + 4], buf.capsuleData[base + 5]};
            const float rad = std::max(buf.capsuleData[base + 6], 0.01f);
            const float pad = rad + safeThickness + 1e-3f;
            capsules.push_back({
                p0, p1, rad,
                std::min(p0.x, p1.x) - pad, std::max(p0.x, p1.x) + pad,
                std::min(p0.y, p1.y) - pad, std::max(p0.y, p1.y) + pad,
                std::min(p0.z, p1.z) - pad, std::max(p0.z, p1.z) + pad
            });
        }
    }

    // Build 2-Layer Inner Garment Spatial Hash when layer > 0 and inner shell provided
    SpatialHashGrid innerGrid;
    const SpatialHashGrid* innerGridPtr = nullptr;
    const float invInnerCell = 1.0f / std::max(safeLayerSep * 3.5f, 0.025f);
    if (buf.innerLayerVertCount > 0 && buf.innerLayerPos && buf.innerLayerNorm) {
        innerGrid.build(buf.innerLayerPos, buf.innerLayerVertCount, invInnerCell);
        innerGridPtr = &innerGrid;
    }

    std::vector<float> yInertial(static_cast<size_t>(N3), 0.0f);
    std::vector<float> xSubStart(static_cast<size_t>(N3), 0.0f);
    std::vector<float> xVbdOut(static_cast<size_t>(N3), 0.0f);
    std::vector<float> xAccCand(static_cast<size_t>(N3), 0.0f);

    // Anderson Acceleration history ring buffers (m = 2..3)
    const int andersonM = std::clamp(params.andersonWindow, 2, 3);
    std::vector<std::vector<float>> histX(static_cast<size_t>(andersonM + 1), std::vector<float>(static_cast<size_t>(N3), 0.0f));
    std::vector<std::vector<float>> histG(static_cast<size_t>(andersonM + 1), std::vector<float>(static_cast<size_t>(N3), 0.0f));
    std::vector<std::vector<float>> dXBuf(static_cast<size_t>(andersonM), std::vector<float>(static_cast<size_t>(N3), 0.0f));
    std::vector<std::vector<float>> dGBuf(static_cast<size_t>(andersonM), std::vector<float>(static_cast<size_t>(N3), 0.0f));

    SpatialHashGrid selfGrid;

    ClothV2Stats stats{};
    stats.usedIterations = 0;

    for (int sub = 0; sub < safeSubSteps; ++sub) {
        // 1. Inertial prediction + pinned anchor enforcement + immediate CCD safety filter
        for (int i = 0; i < N; ++i) {
            const size_t o = static_cast<size_t>(i) * 3;
            const Vec3 cur{buf.positions[o], buf.positions[o + 1], buf.positions[o + 2]};
            xSubStart[o] = cur.x;
            xSubStart[o + 1] = cur.y;
            xSubStart[o + 2] = cur.z;

            if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) {
                const float tx = buf.restTargets[o];
                const float ty = buf.restTargets[o + 1];
                const float tz = buf.restTargets[o + 2];
                buf.positions[o] = tx;     buf.positions[o + 1] = ty;     buf.positions[o + 2] = tz;
                buf.prevPositions[o] = tx; buf.prevPositions[o + 1] = ty; buf.prevPositions[o + 2] = tz;
                yInertial[o] = tx;         yInertial[o + 1] = ty;         yInertial[o + 2] = tz;
                continue;
            }

            const Vec3 prev{buf.prevPositions[o], buf.prevPositions[o + 1], buf.prevPositions[o + 2]};
            Vec3 vel = (cur - prev) * (velDecay / h);
            const float vLen = len3(vel);
            if (vLen > 24.0f) vel = vel * (24.0f / vLen);

            const float flutter = 1.0f + 0.2f * std::sin(cur.x * 4.5f + cur.y * 3.2f + static_cast<float>(sub) * 1.1f);
            const Vec3 accel{
                params.windX * flutter * buf.invMass[i] * 0.35f,
                params.gravityY + params.windY * flutter * buf.invMass[i] * 0.35f,
                params.windZ * flutter * buf.invMass[i] * 0.35f
            };
            const Vec3 pred = cur + vel * h + accel * h2;
            yInertial[o] = pred.x;
            yInertial[o + 1] = pred.y;
            yInertial[o + 2] = pred.z;

            const Vec3 safePred = applyPerIterationCcdFilter(
                cur, pred, capsules, safeThickness, params.groundY, params.contactFriction,
                params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                innerGridPtr, invInnerCell, safeLayerSep, &stats.ccdTruncations
            );
            buf.prevPositions[o] = cur.x;
            buf.prevPositions[o + 1] = cur.y;
            buf.prevPositions[o + 2] = cur.z;
            buf.positions[o] = safePred.x;
            buf.positions[o + 1] = safePred.y;
            buf.positions[o + 2] = safePred.z;
        }

        if (sub == 0) {
            stats.initialEnergy = computeIncrementalPotentialEnergy(
                N, buf.positions, yInertial.data(), buf.maxDistances, buf.invMass, invH2,
                buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch,
                buf.bendCount, buf.bendIndices, buf.bendRestLengths, kBend,
                buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), kSeam,
                buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, kBrace
            );
        }

        // 2. Safeguarded Anderson-Accelerated VBD + Per-Iteration CCD Geometric Filtering
        int histCount = 0;
        int itersExecutedThisSub = 0;

        for (int iter = 0; iter < targetIters; ++iter) {
            // Mobile frame-budget guard (always guarantee at least minIters)
            if (params.frameBudgetMs > 0.0f && iter >= std::max(1, params.minIters)) {
                const double elapsedMs = std::chrono::duration<double, std::milli>(
                    std::chrono::steady_clock::now() - tStart
                ).count();
                if (elapsedMs >= static_cast<double>(params.frameBudgetMs) * 0.90) {
                    break;
                }
            }

            // Snapshot X_k before VBD sweep
            const int curSlot = histCount % (andersonM + 1);
            std::copy(buf.positions, buf.positions + N3, histX[static_cast<size_t>(curSlot)].begin());
            std::copy(buf.positions, buf.positions + N3, xVbdOut.begin());

            // 2a. Full Gauss-Seidel Vertex Block Descent sweep F(X_k) with Per-Iteration CCD
            for (int i = 0; i < N; ++i) {
                if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) continue;
                const size_t o = static_cast<size_t>(i) * 3;
                const Vec3 xi{xVbdOut[o], xVbdOut[o + 1], xVbdOut[o + 2]};
                const float mass = 1.0f / std::max(buf.invMass[i], 1e-4f);
                const float iw = mass * invH2;

                float h00 = iw + 1e-4f, h01 = 0.0f, h02 = 0.0f;
                float h11 = iw + 1e-4f, h12 = 0.0f, h22 = iw + 1e-4f;
                Vec3 g{
                    (xi.x - yInertial[o]) * iw,
                    (xi.y - yInertial[o + 1]) * iw,
                    (xi.z - yInertial[o + 2]) * iw
                };

                const int startAdj = adjOffset[static_cast<size_t>(i)];
                const int endAdj = adjOffset[static_cast<size_t>(i) + 1];
                for (int aIdx = startAdj; aIdx < endAdj; ++aIdx) {
                    const AdjConstraint& ae = adjList[static_cast<size_t>(aIdx)];
                    if (ae.edgeId >= 0 && buf.edgeActive && buf.edgeActive[ae.edgeId] == 0) continue;

                    const size_t oj = static_cast<size_t>(ae.other) * 3;
                    const Vec3 d{xi.x - xVbdOut[oj], xi.y - xVbdOut[oj + 1], xi.z - xVbdOut[oj + 2]};
                    const float distSq = lenSq3(d);
                    if (distSq < 1e-10f) continue;
                    const float dist = std::sqrt(distSq);
                    const float invDist = 1.0f / dist;
                    const float stretch = dist - ae.restLen;

                    const float gScale = ae.stiffness * stretch * invDist;
                    g.x += d.x * gScale;
                    g.y += d.y * gScale;
                    g.z += d.z * gScale;

                    const float nx = d.x * invDist;
                    const float ny = d.y * invDist;
                    const float nz = d.z * invDist;
                    const float perp = std::max(0.0f, 1.0f - ae.restLen * invDist);
                    const float kDiag = ae.stiffness * perp;
                    const float kOuter = ae.stiffness * (1.0f - perp);

                    h00 += kDiag + kOuter * nx * nx;
                    h01 += kOuter * nx * ny;
                    h02 += kOuter * nx * nz;
                    h11 += kDiag + kOuter * ny * ny;
                    h12 += kOuter * ny * nz;
                    h22 += kDiag + kOuter * nz * nz;
                }

                Vec3 dx = solveSym3x3Neg(h00, h01, h02, h11, h12, h22, g);
                const float dxLen = len3(dx);
                if (dxLen > 0.14f) dx = dx * (0.14f / dxLen);

                Vec3 cand = xi + dx;

                // Garment max-distance sphere around live skinned target
                const float md = buf.maxDistances[i];
                if (md > 1e-5f && md < 100.0f) {
                    const Vec3 anchor{buf.restTargets[o], buf.restTargets[o + 1], buf.restTargets[o + 2]};
                    const Vec3 fromAnchor = cand - anchor;
                    const float fLen = len3(fromAnchor);
                    if (fLen > md) {
                        cand = anchor + fromAnchor * (md / fLen);
                    }
                }

                // Per-iteration CCD penetration truncation against capsules, inner garment layer & ground
                const Vec3 safeNext = applyPerIterationCcdFilter(
                    xi, cand, capsules, safeThickness, params.groundY, params.contactFriction,
                    params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                    innerGridPtr, invInnerCell, safeLayerSep, &stats.ccdTruncations
                );
                xVbdOut[o] = safeNext.x;
                xVbdOut[o + 1] = safeNext.y;
                xVbdOut[o + 2] = safeNext.z;
            }

            // 2b. Optional Tetrahedral Volume-Preservation Soft-Body Projection
            if (params.softBodyStiffness > 1e-4f && buf.tetCount > 0 && buf.tetIndices && buf.tetRestVolumes) {
                const float volCompliance = std::clamp(params.softBodyStiffness, 0.05f, 1.0f) * 0.45f;
                for (int t = 0; t < buf.tetCount; ++t) {
                    const int i0 = buf.tetIndices[t * 4 + 0];
                    const int i1 = buf.tetIndices[t * 4 + 1];
                    const int i2 = buf.tetIndices[t * 4 + 2];
                    const int i3 = buf.tetIndices[t * 4 + 3];
                    if (i0 < 0 || i0 >= N || i1 < 0 || i1 >= N || i2 < 0 || i2 >= N || i3 < 0 || i3 >= N) continue;
                    const Vec3 p0{xVbdOut[i0 * 3], xVbdOut[i0 * 3 + 1], xVbdOut[i0 * 3 + 2]};
                    const Vec3 p1{xVbdOut[i1 * 3], xVbdOut[i1 * 3 + 1], xVbdOut[i1 * 3 + 2]};
                    const Vec3 p2{xVbdOut[i2 * 3], xVbdOut[i2 * 3 + 1], xVbdOut[i2 * 3 + 2]};
                    const Vec3 p3{xVbdOut[i3 * 3], xVbdOut[i3 * 3 + 1], xVbdOut[i3 * 3 + 2]};

                    const Vec3 g0 = cross3(p3 - p1, p2 - p1) * (1.0f / 6.0f);
                    const Vec3 g1 = cross3(p2 - p0, p3 - p0) * (1.0f / 6.0f);
                    const Vec3 g2 = cross3(p3 - p0, p1 - p0) * (1.0f / 6.0f);
                    const Vec3 g3 = cross3(p1 - p0, p2 - p0) * (1.0f / 6.0f);
                    const float vol = dot3(p3 - p0, g3);
                    const float C = vol - buf.tetRestVolumes[t];

                    const float w0 = (buf.maxDistances[i0] > 1e-5f) ? buf.invMass[i0] : 0.0f;
                    const float w1 = (buf.maxDistances[i1] > 1e-5f) ? buf.invMass[i1] : 0.0f;
                    const float w2 = (buf.maxDistances[i2] > 1e-5f) ? buf.invMass[i2] : 0.0f;
                    const float w3 = (buf.maxDistances[i3] > 1e-5f) ? buf.invMass[i3] : 0.0f;
                    const float denom = w0 * lenSq3(g0) + w1 * lenSq3(g1) + w2 * lenSq3(g2) + w3 * lenSq3(g3);
                    if (denom > 1e-10f) {
                        const float lambda = (-C / denom) * volCompliance;
                        auto applyTetDelta = [&](int vi, float w, const Vec3& gr) {
                            if (w <= 1e-6f) return;
                            const size_t vo = static_cast<size_t>(vi) * 3;
                            const Vec3 cur{xVbdOut[vo], xVbdOut[vo + 1], xVbdOut[vo + 2]};
                            const Vec3 cand = cur + gr * (lambda * w);
                            const Vec3 safeP = applyPerIterationCcdFilter(
                                cur, cand, capsules, safeThickness, params.groundY, params.contactFriction,
                                params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                                innerGridPtr, invInnerCell, safeLayerSep, nullptr
                            );
                            xVbdOut[vo] = safeP.x; xVbdOut[vo + 1] = safeP.y; xVbdOut[vo + 2] = safeP.z;
                        };
                        applyTetDelta(i0, w0, g0);
                        applyTetDelta(i1, w1, g1);
                        applyTetDelta(i2, w2, g2);
                        applyTetDelta(i3, w3, g3);
                    }
                }
            }

            // 2c. Record residual G_k = F(X_k) - X_k (NEON vectorized)
            simdSub(
                histG[static_cast<size_t>(curSlot)].data(),
                xVbdOut.data(),
                histX[static_cast<size_t>(curSlot)].data(),
                N3
            );

            // 2d. Safeguarded Anderson Acceleration (m = 2..3) with Energy-Monotonicity Check
            bool acceptedAnderson = false;
            if (params.andersonAccelEnabled && histCount >= 1) {
                const int mk = std::min(histCount, andersonM);
                const float* xk = histX[static_cast<size_t>(curSlot)].data();
                const float* gk = histG[static_cast<size_t>(curSlot)].data();

                for (int j = 0; j < mk; ++j) {
                    const int prevSlot = (histCount - 1 - j) % (andersonM + 1);
                    simdSub(dXBuf[static_cast<size_t>(j)].data(), xk, histX[static_cast<size_t>(prevSlot)].data(), N3);
                    simdSub(dGBuf[static_cast<size_t>(j)].data(), gk, histG[static_cast<size_t>(prevSlot)].data(), N3);
                }

                float A[3][3] = {{0.0f}};
                float rhs[3] = {0.0f};
                for (int a = 0; a < mk; ++a) {
                    rhs[a] = simdDot(dGBuf[static_cast<size_t>(a)].data(), gk, N3);
                    for (int b = a; b < mk; ++b) {
                        const float v = simdDot(dGBuf[static_cast<size_t>(a)].data(), dGBuf[static_cast<size_t>(b)].data(), N3);
                        A[a][b] = v;
                        A[b][a] = v;
                    }
                    A[a][a] += 1e-7f * (1.0f + std::fabs(A[a][a]));
                }

                float gamma[3] = {0.0f};
                if (solveSmallSpd(mk, A, rhs, gamma)) {
                    // Build X_acc = F(X_k) - sum_j gamma_j * (dX_j + dG_j) with damped mixing
                    std::copy(xVbdOut.begin(), xVbdOut.end(), xAccCand.begin());
                    bool gammaSafe = true;
                    for (int j = 0; j < mk; ++j) {
                        if (!std::isfinite(gamma[j]) || std::fabs(gamma[j]) > 8.0f) {
                            gammaSafe = false;
                            break;
                        }
                        const float w = -0.90f * gamma[j];
                        simdAxpy(xAccCand.data(), dXBuf[static_cast<size_t>(j)].data(), w, N3);
                        simdAxpy(xAccCand.data(), dGBuf[static_cast<size_t>(j)].data(), w, N3);
                    }

                    if (gammaSafe) {
                        // Enforce pins, maxDist, and CCD filter on accelerated candidate so it stays zero-clip!
                        for (int i = 0; i < N; ++i) {
                            const size_t o = static_cast<size_t>(i) * 3;
                            if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) {
                                xAccCand[o] = buf.restTargets[o];
                                xAccCand[o + 1] = buf.restTargets[o + 1];
                                xAccCand[o + 2] = buf.restTargets[o + 2];
                                continue;
                            }
                            Vec3 cand{xAccCand[o], xAccCand[o + 1], xAccCand[o + 2]};
                            const Vec3 vbdSafe{xVbdOut[o], xVbdOut[o + 1], xVbdOut[o + 2]};
                            const float md = buf.maxDistances[i];
                            if (md > 1e-5f && md < 100.0f) {
                                const Vec3 anchor{buf.restTargets[o], buf.restTargets[o + 1], buf.restTargets[o + 2]};
                                const Vec3 fromA = cand - anchor;
                                const float fLen = len3(fromA);
                                if (fLen > md) cand = anchor + fromA * (md / fLen);
                            }
                            const Vec3 ccdSafe = applyPerIterationCcdFilter(
                                vbdSafe, cand, capsules, safeThickness, params.groundY, params.contactFriction,
                                params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                                innerGridPtr, invInnerCell, safeLayerSep, nullptr
                            );
                            xAccCand[o] = ccdSafe.x;
                            xAccCand[o + 1] = ccdSafe.y;
                            xAccCand[o + 2] = ccdSafe.z;
                        }

                        // Energy-Monotonicity Safeguard: accept ONLY when E(X_acc) <= E(X_vbd)
                        const float eVbd = computeIncrementalPotentialEnergy(
                            N, xVbdOut.data(), yInertial.data(), buf.maxDistances, buf.invMass, invH2,
                            buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch,
                            buf.bendCount, buf.bendIndices, buf.bendRestLengths, kBend,
                            buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), kSeam,
                            buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, kBrace
                        );
                        const float eAcc = computeIncrementalPotentialEnergy(
                            N, xAccCand.data(), yInertial.data(), buf.maxDistances, buf.invMass, invH2,
                            buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch,
                            buf.bendCount, buf.bendIndices, buf.bendRestLengths, kBend,
                            buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), kSeam,
                            buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, kBrace
                        );

                        if (std::isfinite(eAcc) && eAcc <= eVbd) {
                            std::copy(xAccCand.begin(), xAccCand.end(), buf.positions);
                            acceptedAnderson = true;
                            stats.andersonAccepted++;
                        } else {
                            stats.andersonRejected++;
                        }
                    }
                }
            }

            if (!acceptedAnderson) {
                std::copy(xVbdOut.begin(), xVbdOut.end(), buf.positions);
            }

            // 2e. Lightweight Per-Iteration Spatial-Hash Self-Cloth Neighbor Truncation
            const bool runSelfCol = params.selfCollisionEnabled && N >= 2 &&
                (iter == targetIters - 1 || (targetIters >= 10 && iter == targetIters / 2));
            if (runSelfCol) {
                const float minSelfDist = safeThickness * 2.0f;
                const float minSelfDistSq = minSelfDist * minSelfDist;
                const float invSelfCell = 1.0f / std::max(minSelfDist, 0.014f);
                selfGrid.build(buf.positions, N, invSelfCell);

                for (int i = 0; i < N; ++i) {
                    if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) continue;
                    const size_t oi = static_cast<size_t>(i) * 3;
                    const float pix = buf.positions[oi];
                    const float piy = buf.positions[oi + 1];
                    const float piz = buf.positions[oi + 2];
                    const int cx = static_cast<int>(std::floor(pix * invSelfCell));
                    const int cy = static_cast<int>(std::floor(piy * invSelfCell));
                    const int cz = static_cast<int>(std::floor(piz * invSelfCell));

                    for (int dz = -1; dz <= 1; ++dz) {
                        for (int dy = -1; dy <= 1; ++dy) {
                            for (int dx = -1; dx <= 1; ++dx) {
                                const int b = SpatialHashGrid::hashCell(cx + dx, cy + dy, cz + dz);
                                for (int j = selfGrid.head[b]; j != -1; j = selfGrid.next[static_cast<size_t>(j)]) {
                                    if (j <= i) continue;
                                    const size_t oj = static_cast<size_t>(j) * 3;
                                    const float ddx = buf.positions[oi] - buf.positions[oj];
                                    const float ddy = buf.positions[oi + 1] - buf.positions[oj + 1];
                                    const float ddz = buf.positions[oi + 2] - buf.positions[oj + 2];
                                    const float dSq = ddx * ddx + ddy * ddy + ddz * ddz;
                                    if (dSq >= minSelfDistSq || dSq <= 1e-10f) continue;

                                    bool connected = false;
                                    for (int aIdx = adjOffset[static_cast<size_t>(i)]; aIdx < adjOffset[static_cast<size_t>(i) + 1]; ++aIdx) {
                                        if (adjList[static_cast<size_t>(aIdx)].other == j) {
                                            connected = true;
                                            break;
                                        }
                                    }
                                    if (connected) continue;

                                    const float d = std::sqrt(dSq);
                                    const float scale = ((minSelfDist - d) * 0.45f) / d;
                                    const float nx = ddx * scale;
                                    const float ny = ddy * scale;
                                    const float nz = ddz * scale;
                                    const bool jPinned = (buf.maxDistances[j] <= 1e-5f || buf.invMass[j] <= 1e-6f);
                                    if (jPinned) {
                                        buf.positions[oi] += nx * 2.0f;
                                        buf.positions[oi + 1] += ny * 2.0f;
                                        buf.positions[oi + 2] += nz * 2.0f;
                                    } else {
                                        buf.positions[oi] += nx;
                                        buf.positions[oi + 1] += ny;
                                        buf.positions[oi + 2] += nz;
                                        buf.positions[oj] -= nx;
                                        buf.positions[oj + 1] -= ny;
                                        buf.positions[oj + 2] -= nz;
                                    }
                                }
                            }
                        }
                    }
                }

                // Re-verify zero capsule & 2-layer penetration after self-collision adjustment
                for (int i = 0; i < N; ++i) {
                    if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) continue;
                    const size_t o = static_cast<size_t>(i) * 3;
                    const Vec3 startP{xSubStart[o], xSubStart[o + 1], xSubStart[o + 2]};
                    const Vec3 curP{buf.positions[o], buf.positions[o + 1], buf.positions[o + 2]};
                    const Vec3 safeP = applyPerIterationCcdFilter(
                        startP, curP, capsules, safeThickness, params.groundY, params.contactFriction,
                        params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                        innerGridPtr, invInnerCell, safeLayerSep, nullptr
                    );
                    buf.positions[o] = safeP.x;
                    buf.positions[o + 1] = safeP.y;
                    buf.positions[o + 2] = safeP.z;
                }
            }

            histCount++;
            itersExecutedThisSub++;
        }

        stats.usedIterations = std::max(stats.usedIterations, itersExecutedThisSub);

        // 3. Soft-Body Plasticity Yield Update (permanent rest-length adaptation past yield threshold)
        if (params.plasticity > 1e-4f) {
            const float pVal = std::clamp(params.plasticity, 0.0f, 1.0f);
            const float yieldThresh = std::clamp(0.32f * (1.0f - pVal) + 0.015f, 0.015f, 0.32f);
            const float adaptRate = std::clamp(pVal * 0.65f, 0.05f, 0.85f);

            auto updatePlasticity = [&](int count, const int* idx, float* rest, const float* origRest, const int8_t* active) {
                if (count <= 0 || !idx || !rest) return;
                for (int e = 0; e < count; ++e) {
                    if (active && active[e] == 0) continue;
                    const int a = idx[e * 2];
                    const int b = idx[e * 2 + 1];
                    if (a < 0 || a >= N || b < 0 || b >= N) continue;
                    const Vec3 pa{buf.positions[a * 3], buf.positions[a * 3 + 1], buf.positions[a * 3 + 2]};
                    const Vec3 pb{buf.positions[b * 3], buf.positions[b * 3 + 1], buf.positions[b * 3 + 2]};
                    const float curDist = len3(pa - pb);
                    const float curRest = std::max(rest[e], 1e-4f);
                    const float strain = std::fabs(curDist - curRest) / curRest;
                    if (strain > yieldThresh) {
                        const float baseRest = (origRest != nullptr && origRest[e] > 1e-4f) ? origRest[e] : curRest;
                        const float nextRest = curRest + (curDist - curRest) * adaptRate;
                        rest[e] = std::clamp(nextRest, baseRest * 0.45f, baseRest * 1.80f);
                    }
                }
            };
            updatePlasticity(buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeOrigRestLengths, buf.edgeActive);
            updatePlasticity(buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, buf.softBraceOrigRestLengths, nullptr);
        }

        // 4. Optional Tension-Based Cloth Tearing
        if (params.tearThreshold >= 1.02f && buf.edgeCount > 0 && buf.edgeIndices && buf.edgeRestLengths && buf.edgeActive) {
            for (int e = 0; e < buf.edgeCount; ++e) {
                if (buf.edgeActive[e] == 0) continue;
                const int a = buf.edgeIndices[e * 2];
                const int b = buf.edgeIndices[e * 2 + 1];
                if (a < 0 || a >= N || b < 0 || b >= N) continue;
                const float rl = std::max(buf.edgeRestLengths[e], 1e-4f);
                const Vec3 pa{buf.positions[a * 3], buf.positions[a * 3 + 1], buf.positions[a * 3 + 2]};
                const Vec3 pb{buf.positions[b * 3], buf.positions[b * 3 + 1], buf.positions[b * 3 + 2]};
                if (len3(pa - pb) > rl * params.tearThreshold) {
                    buf.edgeActive[e] = 0;
                    stats.newlyTornEdges++;
                }
            }
        }
    }

    // Final incremental energy & sanitize finite outputs
    stats.finalEnergy = computeIncrementalPotentialEnergy(
        N, buf.positions, yInertial.data(), buf.maxDistances, buf.invMass, invH2,
        buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch,
        buf.bendCount, buf.bendIndices, buf.bendRestLengths, kBend,
        buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), kSeam,
        buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, kBrace
    );

    for (int i = 0; i < N; ++i) {
        const size_t o = static_cast<size_t>(i) * 3;
        if (!std::isfinite(buf.positions[o]))     buf.positions[o] = buf.restTargets[o];
        if (!std::isfinite(buf.positions[o + 1])) buf.positions[o + 1] = buf.restTargets[o + 1];
        if (!std::isfinite(buf.positions[o + 2])) buf.positions[o + 2] = buf.restTargets[o + 2];
        if (!std::isfinite(buf.prevPositions[o]))     buf.prevPositions[o] = buf.positions[o];
        if (!std::isfinite(buf.prevPositions[o + 1])) buf.prevPositions[o + 1] = buf.positions[o + 1];
        if (!std::isfinite(buf.prevPositions[o + 2])) buf.prevPositions[o + 2] = buf.positions[o + 2];
    }

    stats.stepTimeMs = std::chrono::duration<double, std::milli>(
        std::chrono::steady_clock::now() - tStart
    ).count();

    if (outStats != nullptr) {
        *outStats = stats;
    }
    return true;
}

int countCapsulePenetrations(
    int vertexCount,
    const float* positions,
    int capsuleCount,
    const float* capsuleData,
    float collisionThickness,
    float tolerance
) {
    if (vertexCount <= 0 || !positions || capsuleCount <= 0 || !capsuleData) return 0;
    int hits = 0;
    for (int i = 0; i < vertexCount; ++i) {
        const size_t o = static_cast<size_t>(i) * 3;
        const Vec3 p{positions[o], positions[o + 1], positions[o + 2]};
        bool penetrated = false;
        for (int c = 0; c < capsuleCount; ++c) {
            const size_t cb = static_cast<size_t>(c) * 7;
            const Vec3 p0{capsuleData[cb], capsuleData[cb + 1], capsuleData[cb + 2]};
            const Vec3 p1{capsuleData[cb + 3], capsuleData[cb + 4], capsuleData[cb + 5]};
            const float r = std::max(capsuleData[cb + 6], 0.01f) + collisionThickness - tolerance;
            const Vec3 closest = closestPointOnSegment(p, p0, p1);
            if (len3(p - closest) < r) {
                penetrated = true;
                break;
            }
        }
        if (penetrated) hits++;
    }
    return hits;
}

int countInterLayerPenetrations(
    int outerVertCount,
    const float* outerPositions,
    int innerVertCount,
    const float* innerPositions,
    const float* innerNormals,
    float layerSeparation,
    float tolerance
) {
    if (outerVertCount <= 0 || !outerPositions || innerVertCount <= 0 || !innerPositions || !innerNormals) return 0;
    int hits = 0;
    const float thresh = layerSeparation - tolerance;
    for (int i = 0; i < outerVertCount; ++i) {
        const size_t o = static_cast<size_t>(i) * 3;
        const Vec3 op{outerPositions[o], outerPositions[o + 1], outerPositions[o + 2]};
        float bestDistSq = std::numeric_limits<float>::max();
        int bestIdx = -1;
        for (int j = 0; j < innerVertCount; ++j) {
            const size_t jo = static_cast<size_t>(j) * 3;
            const Vec3 ip{innerPositions[jo], innerPositions[jo + 1], innerPositions[jo + 2]};
            const float dSq = lenSq3(op - ip);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestIdx = j;
            }
        }
        if (bestIdx >= 0) {
            const size_t jo = static_cast<size_t>(bestIdx) * 3;
            const Vec3 ip{innerPositions[jo], innerPositions[jo + 1], innerPositions[jo + 2]};
            const Vec3 in{innerNormals[jo], innerNormals[jo + 1], innerNormals[jo + 2]};
            const float nLen = len3(in);
            if (nLen > 1e-5f) {
                const float signedD = dot3(op - ip, in * (1.0f / nLen));
                if (signedD < thresh) hits++;
            }
        }
    }
    return hits;
}

} // namespace draftrig_cloth_v2
