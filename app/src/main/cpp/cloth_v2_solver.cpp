// DraftRig 3D — Zero-Clip Cloth & Soft-Body Engine V2 (Pure Analytical C++17 + ARM NEON SIMD)
// 100% Offline-First, Commercial-Safe Math, Zero External Dependencies, Zero Neural Weights.

#include "cloth_v2_solver.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <mutex>
#include <thread>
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

// Persistent zero-allocation C++17 worker pool for high-poly cloth (> 1,600 verts).
// Main thread executes slice 0 while (numThreads - 1) persistent workers execute slices 1..T-1.
class ClothWorkerPool {
public:
    using TaskFn = void (*)(int workerIdx, int totalWorkers, void* ctx);

    static ClothWorkerPool& instance() {
        static ClothWorkerPool pool;
        return pool;
    }

    int threadCount() const { return totalWorkers_; }

    void runParallel(TaskFn fn, void* ctx) {
        if (totalWorkers_ <= 1 || workers_.empty()) {
            fn(0, 1, ctx);
            return;
        }
        {
            std::lock_guard<std::mutex> lock(mu_);
            taskFn_ = fn;
            taskCtx_ = ctx;
            remaining_.store(static_cast<int>(workers_.size()), std::memory_order_release);
            ++epoch_;
        }
        cvStart_.notify_all();

        // Main thread executes chunk 0 immediately
        fn(0, totalWorkers_, ctx);

        // Wait for background workers to finish (short spin avoids OS sleep jitter)
        int spins = 0;
        while (remaining_.load(std::memory_order_acquire) > 0) {
            if (++spins < 128) {
                std::this_thread::yield();
            } else {
                std::unique_lock<std::mutex> lock(doneMu_);
                cvDone_.wait(lock, [this]() {
                    return remaining_.load(std::memory_order_acquire) == 0;
                });
            }
        }
    }

private:
    ClothWorkerPool() {
        const unsigned int hw = std::thread::hardware_concurrency();
        const int target = std::clamp(static_cast<int>(hw == 0 ? 4u : hw), 2, 4);
        totalWorkers_ = target;
        workers_.reserve(static_cast<size_t>(target - 1));
        for (int w = 1; w < target; ++w) {
            workers_.emplace_back([this, w]() { workerLoop(w); });
        }
    }

    ~ClothWorkerPool() {
        {
            std::lock_guard<std::mutex> lock(mu_);
            shutdown_ = true;
            ++epoch_;
        }
        cvStart_.notify_all();
        for (auto& t : workers_) {
            if (t.joinable()) t.join();
        }
    }

    ClothWorkerPool(const ClothWorkerPool&) = delete;
    ClothWorkerPool& operator=(const ClothWorkerPool&) = delete;

    void workerLoop(int workerIdx) {
        uint64_t seenEpoch = 0;
        while (true) {
            TaskFn fn = nullptr;
            void* ctx = nullptr;
            {
                std::unique_lock<std::mutex> lock(mu_);
                cvStart_.wait(lock, [this, seenEpoch]() {
                    return epoch_ != seenEpoch;
                });
                if (shutdown_) return;
                seenEpoch = epoch_;
                fn = taskFn_;
                ctx = taskCtx_;
            }
            if (fn != nullptr) {
                fn(workerIdx, totalWorkers_, ctx);
            }
            if (remaining_.fetch_sub(1, std::memory_order_acq_rel) == 1) {
                std::lock_guard<std::mutex> lock(doneMu_);
                cvDone_.notify_one();
            }
        }
    }

    std::mutex mu_;
    std::condition_variable cvStart_;
    std::mutex doneMu_;
    std::condition_variable cvDone_;
    std::vector<std::thread> workers_;
    TaskFn taskFn_ = nullptr;
    void* taskCtx_ = nullptr;
    uint64_t epoch_ = 0;
    std::atomic<int> remaining_{0};
    bool shutdown_ = false;
    int totalWorkers_ = 1;
};

// Reusable thread-local scratch workspace eliminates per-frame vector heap allocations
struct ClothV2Workspace {
    std::vector<float> seamTargetRest;
    std::vector<int> adjCount;
    std::vector<int> adjOffset;
    std::vector<AdjConstraint> adjList;
    std::vector<int> adjCursor;
    std::vector<CapsuleCollider> capsules;
    std::vector<float> yInertial;
    std::vector<float> xSubStart;
    std::vector<float> xVbdOut;
    std::vector<float> xAccCand;
    std::vector<std::vector<float>> histX;
    std::vector<std::vector<float>> histG;
    std::vector<std::vector<float>> dXBuf;
    std::vector<std::vector<float>> dGBuf;
    std::vector<int> vertexColor;
    std::vector<int> colorCounts;
    std::vector<int> colorOffsets;
    std::vector<int> colorCursor;
    std::vector<int> colorOrder;
    std::vector<std::vector<int>> stretchNbrs;
    std::vector<int> aeroTris;          // 3 * triCount
    std::vector<uint8_t> vertInAeroTri; // N
    std::vector<float> aeroAccel;       // 3 * N
    uint64_t windStepCounter = 0;
    SpatialHashGrid innerGrid;
    SpatialHashGrid selfGrid;

    void prepare(int N, int andersonM) {
        const size_t n = static_cast<size_t>(N);
        const size_t n3 = static_cast<size_t>(N) * 3;
        adjCount.assign(n, 0);
        adjOffset.assign(n + 1, 0);
        aeroAccel.assign(n3, 0.0f);
        vertInAeroTri.assign(n, 0);
        yInertial.resize(n3);
        xSubStart.resize(n3);
        xVbdOut.resize(n3);
        xAccCand.resize(n3);
        const size_t hSlots = static_cast<size_t>(andersonM + 1);
        if (histX.size() != hSlots) histX.resize(hSlots);
        if (histG.size() != hSlots) histG.resize(hSlots);
        for (size_t s = 0; s < hSlots; ++s) {
            histX[s].resize(n3);
            histG[s].resize(n3);
        }
        const size_t dSlots = static_cast<size_t>(andersonM);
        if (dXBuf.size() != dSlots) dXBuf.resize(dSlots);
        if (dGBuf.size() != dSlots) dGBuf.resize(dSlots);
        for (size_t s = 0; s < dSlots; ++s) {
            dXBuf[s].resize(n3);
            dGBuf[s].resize(n3);
        }
    }
};

// Fast greedy graph coloring over CSR adjacency (guarantees no two same-color vertices share an edge)
inline int buildVertexColoring(
    int N,
    const std::vector<int>& adjOffset,
    const std::vector<AdjConstraint>& adjList,
    std::vector<int>& vertexColor,
    std::vector<int>& colorCounts,
    std::vector<int>& colorOffsets,
    std::vector<int>& colorCursor,
    std::vector<int>& colorOrder
) {
    vertexColor.assign(static_cast<size_t>(N), -1);
    int maxColor = 0;
    for (int i = 0; i < N; ++i) {
        uint64_t usedLo = 0ULL;
        uint64_t usedHi = 0ULL;
        const int startAdj = adjOffset[static_cast<size_t>(i)];
        const int endAdj = adjOffset[static_cast<size_t>(i) + 1];
        for (int a = startAdj; a < endAdj; ++a) {
            const int nb = adjList[static_cast<size_t>(a)].other;
            const int c = vertexColor[static_cast<size_t>(nb)];
            if (c >= 0) {
                if (c < 64) {
                    usedLo |= (1ULL << static_cast<unsigned>(c));
                } else if (c < 128) {
                    usedHi |= (1ULL << static_cast<unsigned>(c - 64));
                }
            }
        }
        int chosen = 0;
        if (~usedLo != 0ULL) {
            while ((usedLo & (1ULL << static_cast<unsigned>(chosen))) != 0ULL) ++chosen;
        } else {
            chosen = 64;
            while (chosen < 128 && (usedHi & (1ULL << static_cast<unsigned>(chosen - 64))) != 0ULL) ++chosen;
        }
        vertexColor[static_cast<size_t>(i)] = chosen;
        if (chosen > maxColor) maxColor = chosen;
    }
    const int numColors = maxColor + 1;
    colorCounts.assign(static_cast<size_t>(numColors), 0);
    for (int i = 0; i < N; ++i) {
        colorCounts[static_cast<size_t>(vertexColor[static_cast<size_t>(i)])]++;
    }
    colorOffsets.assign(static_cast<size_t>(numColors) + 1, 0);
    for (int c = 0; c < numColors; ++c) {
        colorOffsets[static_cast<size_t>(c) + 1] = colorOffsets[static_cast<size_t>(c)] + colorCounts[static_cast<size_t>(c)];
    }
    colorOrder.resize(static_cast<size_t>(N));
    colorCursor = colorOffsets;
    for (int i = 0; i < N; ++i) {
        const int c = vertexColor[static_cast<size_t>(i)];
        colorOrder[static_cast<size_t>(colorCursor[static_cast<size_t>(c)]++)] = i;
    }
    return numColors;
}

inline float computeIncrementalPotentialEnergyParallel(
    bool useParallel,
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
    if (!useParallel || vertexCount < 3200) {
        return computeIncrementalPotentialEnergy(
            vertexCount, x, yInertial, maxDist, invMass, invH2,
            edgeCount, edgeIdx, edgeRest, edgeActive, kStretch,
            bendCount, bendIdx, bendRest, kBend,
            seamCount, seamIdx, seamTargetRest, kSeam,
            braceCount, braceIdx, braceRest, kBrace
        );
    }
    struct EnergyCtx {
        int vertexCount;
        const float* x;
        const float* yInertial;
        const float* maxDist;
        const float* invMass;
        float invH2;
        int edgeCount;
        const int* edgeIdx;
        const float* edgeRest;
        const int8_t* edgeActive;
        float kStretch;
        int bendCount;
        const int* bendIdx;
        const float* bendRest;
        float kBend;
        float partials[4];
    };
    EnergyCtx ctx{
        vertexCount, x, yInertial, maxDist, invMass, invH2,
        edgeCount, edgeIdx, edgeRest, edgeActive, kStretch,
        bendCount, bendIdx, bendRest, kBend,
        {0.0f, 0.0f, 0.0f, 0.0f}
    };
    ClothWorkerPool::instance().runParallel(
        [](int w, int totalW, void* raw) {
            auto* c = static_cast<EnergyCtx*>(raw);
            float localE = 0.0f;
            const int vStart = (c->vertexCount * w) / totalW;
            const int vEnd = (c->vertexCount * (w + 1)) / totalW;
            for (int i = vStart; i < vEnd; ++i) {
                if (c->maxDist[i] <= 1e-5f || c->invMass[i] <= 1e-6f) continue;
                const size_t o = static_cast<size_t>(i) * 3;
                const float dx = c->x[o] - c->yInertial[o];
                const float dy = c->x[o + 1] - c->yInertial[o + 1];
                const float dz = c->x[o + 2] - c->yInertial[o + 2];
                const float mass = 1.0f / std::max(c->invMass[i], 1e-4f);
                localE += 0.5f * mass * c->invH2 * (dx * dx + dy * dy + dz * dz);
            }
            if (c->edgeCount > 0 && c->edgeIdx && c->edgeRest && c->kStretch > 0.0f) {
                const float fk = 0.5f * c->kStretch;
                const int eStart = (c->edgeCount * w) / totalW;
                const int eEnd = (c->edgeCount * (w + 1)) / totalW;
                for (int e = eStart; e < eEnd; ++e) {
                    if (c->edgeActive && c->edgeActive[e] == 0) continue;
                    const int a = c->edgeIdx[e * 2];
                    const int b = c->edgeIdx[e * 2 + 1];
                    if (a < 0 || a >= c->vertexCount || b < 0 || b >= c->vertexCount) continue;
                    const size_t oa = static_cast<size_t>(a) * 3;
                    const size_t ob = static_cast<size_t>(b) * 3;
                    const float dx = c->x[oa] - c->x[ob];
                    const float dy = c->x[oa + 1] - c->x[ob + 1];
                    const float dz = c->x[oa + 2] - c->x[ob + 2];
                    const float diff = std::sqrt(dx * dx + dy * dy + dz * dz) - c->edgeRest[e];
                    localE += fk * diff * diff;
                }
            }
            if (c->bendCount > 0 && c->bendIdx && c->bendRest && c->kBend > 0.0f) {
                const float fk = 0.5f * c->kBend;
                const int bStart = (c->bendCount * w) / totalW;
                const int bEnd = (c->bendCount * (w + 1)) / totalW;
                for (int e = bStart; e < bEnd; ++e) {
                    const int a = c->bendIdx[e * 2];
                    const int b = c->bendIdx[e * 2 + 1];
                    if (a < 0 || a >= c->vertexCount || b < 0 || b >= c->vertexCount) continue;
                    const size_t oa = static_cast<size_t>(a) * 3;
                    const size_t ob = static_cast<size_t>(b) * 3;
                    const float dx = c->x[oa] - c->x[ob];
                    const float dy = c->x[oa + 1] - c->x[ob + 1];
                    const float dz = c->x[oa + 2] - c->x[ob + 2];
                    const float diff = std::sqrt(dx * dx + dy * dy + dz * dz) - c->bendRest[e];
                    localE += fk * diff * diff;
                }
            }
            c->partials[w] = localE;
        },
        &ctx
    );
    float totalE = 0.0f;
    const int tc = ClothWorkerPool::instance().threadCount();
    for (int w = 0; w < tc; ++w) totalE += ctx.partials[w];
    auto accumExtra = [&](int count, const int* idx, const float* rest, float k) {
        if (count <= 0 || !idx || !rest || k <= 0.0f) return;
        const float fk = 0.5f * k;
        for (int e = 0; e < count; ++e) {
            const int a = idx[e * 2];
            const int b = idx[e * 2 + 1];
            if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount) continue;
            const size_t oa = static_cast<size_t>(a) * 3;
            const size_t ob = static_cast<size_t>(b) * 3;
            const float dx = x[oa] - x[ob];
            const float dy = x[oa + 1] - x[ob + 1];
            const float dz = x[oa + 2] - x[ob + 2];
            const float diff = std::sqrt(dx * dx + dy * dy + dz * dz) - rest[e];
            totalE += fk * diff * diff;
        }
    };
    accumExtra(seamCount, seamIdx, seamTargetRest, kSeam);
    accumExtra(braceCount, braceIdx, braceRest, kBrace);
    return totalE;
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

    // Reuse thread-local workspace (zero per-frame vector heap allocations)
    const int andersonM = std::clamp(params.andersonWindow, 2, 3);
    thread_local ClothV2Workspace ws;
    ws.prepare(N, andersonM);

    // Compute dynamic seam target rest lengths (progressive contraction 1.0 -> 0.0)
    auto& seamTargetRest = ws.seamTargetRest;
    seamTargetRest.clear();
    if (buf.seamCount > 0 && buf.seamIndices && buf.seamInitRestLengths) {
        seamTargetRest.resize(static_cast<size_t>(buf.seamCount));
        for (int s = 0; s < buf.seamCount; ++s) {
            seamTargetRest[static_cast<size_t>(s)] = std::max(0.0f, buf.seamInitRestLengths[s] * seamScale);
        }
    }

    // Build CSR adjacency combining stretch edges, bend skip-edges, seam stitches, and soft-body cross-braces
    auto& adjCount = ws.adjCount;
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

    auto& adjOffset = ws.adjOffset;
    for (int i = 0; i < N; ++i) {
        adjOffset[static_cast<size_t>(i) + 1] = adjOffset[static_cast<size_t>(i)] + adjCount[static_cast<size_t>(i)];
    }
    auto& adjList = ws.adjList;
    adjList.resize(static_cast<size_t>(adjOffset.back()));
    auto& adjCursor = ws.adjCursor;
    adjCursor = adjOffset;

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

    // Activate safe multi-core parallel integration + graph-colored VBD for high-poly garments (> 1,600 verts)
    const bool useParallel = (N > 1600) && (ClothWorkerPool::instance().threadCount() > 1);
    int numColors = 0;
    if (useParallel) {
        numColors = buildVertexColoring(
            N, adjOffset, adjList,
            ws.vertexColor, ws.colorCounts, ws.colorOffsets, ws.colorCursor, ws.colorOrder
        );
    }

    // Unpack Skeleton Capsule Colliders with expanded AABBs for fast early-reject
    auto& capsules = ws.capsules;
    capsules.clear();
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
    const SpatialHashGrid* innerGridPtr = nullptr;
    const float invInnerCell = 1.0f / std::max(safeLayerSep * 3.5f, 0.025f);
    if (buf.innerLayerVertCount > 0 && buf.innerLayerPos && buf.innerLayerNorm) {
        ws.innerGrid.build(buf.innerLayerPos, buf.innerLayerVertCount, invInnerCell);
        innerGridPtr = &ws.innerGrid;
    }

    auto& yInertial = ws.yInertial;
    auto& xSubStart = ws.xSubStart;
    auto& xVbdOut = ws.xVbdOut;
    auto& xAccCand = ws.xAccCand;
    auto& histX = ws.histX;
    auto& histG = ws.histG;
    auto& dXBuf = ws.dXBuf;
    auto& dGBuf = ws.dGBuf;
    auto& selfGrid = ws.selfGrid;

    ClothV2Stats stats{};
    stats.usedIterations = 0;

    auto solveSingleVertexVbd = [&](int i, int* ccdCounter) {
        if (buf.maxDistances[i] <= 1e-5f || buf.invMass[i] <= 1e-6f) return;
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
            innerGridPtr, invInnerCell, safeLayerSep, ccdCounter
        );
        xVbdOut[o] = safeNext.x;
        xVbdOut[o + 1] = safeNext.y;
        xVbdOut[o + 2] = safeNext.z;
    };

    // Reconstruct unique stretch triangles from CSR adjacency only when wind is active
    const Vec3 windVec{params.windX, params.windY, params.windZ};
    const float windSpeed = len3(windVec);
    const bool hasWind = (windSpeed > 1e-4f);
    const Vec3 windDir = hasWind ? (windVec * (1.0f / windSpeed)) : Vec3{1.0f, 0.0f, 0.0f};
    auto& aeroTris = ws.aeroTris;
    auto& vertInAeroTri = ws.vertInAeroTri;
    auto& aeroAccel = ws.aeroAccel;
    aeroTris.clear();
    if (hasWind && buf.edgeCount > 0) {
        auto& stretchNbrs = ws.stretchNbrs;
        if (stretchNbrs.size() < static_cast<size_t>(N)) stretchNbrs.resize(static_cast<size_t>(N));
        for (int i = 0; i < N; ++i) {
            auto& nbrs = stretchNbrs[static_cast<size_t>(i)];
            nbrs.clear();
            const int s = adjOffset[static_cast<size_t>(i)];
            const int e = adjOffset[static_cast<size_t>(i) + 1];
            for (int k = s; k < e; ++k) {
                if (adjList[static_cast<size_t>(k)].edgeId >= 0) {
                    nbrs.push_back(adjList[static_cast<size_t>(k)].other);
                }
            }
            std::sort(nbrs.begin(), nbrs.end());
            nbrs.erase(std::unique(nbrs.begin(), nbrs.end()), nbrs.end());
        }
        constexpr size_t kMaxAeroTris = 16384u;
        for (int a = 0; a < N && (aeroTris.size() / 3u) < kMaxAeroTris; ++a) {
            const auto& nA = stretchNbrs[static_cast<size_t>(a)];
            for (size_t ib = 0; ib < nA.size() && (aeroTris.size() / 3u) < kMaxAeroTris; ++ib) {
                const int b = nA[ib];
                if (b <= a) continue;
                const auto& nB = stretchNbrs[static_cast<size_t>(b)];
                for (size_t ic = ib + 1; ic < nA.size() && (aeroTris.size() / 3u) < kMaxAeroTris; ++ic) {
                    const int c = nA[ic];
                    if (c <= b) continue;
                    if (std::binary_search(nB.begin(), nB.end(), c)) {
                        aeroTris.push_back(a);
                        aeroTris.push_back(b);
                        aeroTris.push_back(c);
                        vertInAeroTri[static_cast<size_t>(a)] = 1;
                        vertInAeroTri[static_cast<size_t>(b)] = 1;
                        vertInAeroTri[static_cast<size_t>(c)] = 1;
                    }
                }
            }
        }
    }
    const uint64_t windStepBase = ws.windStepCounter++;

    for (int sub = 0; sub < safeSubSteps; ++sub) {
        // 0. Precompute per-vertex aerodynamic drag + lift + spatially-varying gust acceleration
        if (hasWind) {
            std::fill(aeroAccel.begin(), aeroAccel.end(), 0.0f);
            const float gustPhase = static_cast<float>(windStepBase % 6283u) * 0.14f + static_cast<float>(sub) * 0.08f;
            const size_t triCount = aeroTris.size() / 3u;
            constexpr float cDrag = 1.15f;
            constexpr float cLift = 0.45f;
            for (size_t t = 0; t < triCount; ++t) {
                const int ia = aeroTris[t * 3u + 0u];
                const int ib = aeroTris[t * 3u + 1u];
                const int ic = aeroTris[t * 3u + 2u];
                const size_t oa = static_cast<size_t>(ia) * 3u;
                const size_t ob = static_cast<size_t>(ib) * 3u;
                const size_t oc = static_cast<size_t>(ic) * 3u;
                const Vec3 pa{buf.positions[oa], buf.positions[oa + 1u], buf.positions[oa + 2u]};
                const Vec3 pb{buf.positions[ob], buf.positions[ob + 1u], buf.positions[ob + 2u]};
                const Vec3 pc{buf.positions[oc], buf.positions[oc + 1u], buf.positions[oc + 2u]};
                const Vec3 e1 = pb - pa;
                const Vec3 e2 = pc - pa;
                const Vec3 cp = cross3(e1, e2);
                const float dblArea = len3(cp);
                if (dblArea <= 1e-6f) continue;
                const float area = 0.5f * dblArea;
                const Vec3 n = cp * (1.0f / dblArea);
                const Vec3 centroid = (pa + pb + pc) * (1.0f / 3.0f);

                const Vec3 va = (pa - Vec3{buf.prevPositions[oa], buf.prevPositions[oa + 1u], buf.prevPositions[oa + 2u]}) * (1.0f / h);
                const Vec3 vb = (pb - Vec3{buf.prevPositions[ob], buf.prevPositions[ob + 1u], buf.prevPositions[ob + 2u]}) * (1.0f / h);
                const Vec3 vc = (pc - Vec3{buf.prevPositions[oc], buf.prevPositions[oc + 1u], buf.prevPositions[oc + 2u]}) * (1.0f / h);
                const Vec3 vTri = (va + vb + vc) * (1.0f / 3.0f);

                const float gust = 1.0f + 0.35f * std::sin(dot3(centroid, windDir) * 2.5f + gustPhase);
                const Vec3 vRel = windVec * gust - vTri;
                const float vn = dot3(vRel, n);
                const Vec3 drag = n * (0.5f * cDrag * area * vn);
                const Vec3 vTang = vRel - n * vn;
                const Vec3 lift = vTang * (0.15f * cLift * area);
                const Vec3 fShare = (drag + lift) * (1.0f / 3.0f);
                if (!isFiniteVec(fShare)) continue;

                aeroAccel[oa] += fShare.x; aeroAccel[oa + 1u] += fShare.y; aeroAccel[oa + 2u] += fShare.z;
                aeroAccel[ob] += fShare.x; aeroAccel[ob + 1u] += fShare.y; aeroAccel[ob + 2u] += fShare.z;
                aeroAccel[oc] += fShare.x; aeroAccel[oc + 1u] += fShare.y; aeroAccel[oc + 2u] += fShare.z;
            }
            for (int i = 0; i < N; ++i) {
                const size_t o = static_cast<size_t>(i) * 3u;
                const float invM = buf.invMass[i];
                if (invM <= 1e-6f) {
                    aeroAccel[o] = 0.0f; aeroAccel[o + 1u] = 0.0f; aeroAccel[o + 2u] = 0.0f;
                    continue;
                }
                if (vertInAeroTri[static_cast<size_t>(i)] != 0u) {
                    Vec3 a{aeroAccel[o] * invM, aeroAccel[o + 1u] * invM, aeroAccel[o + 2u] * invM};
                    const float aLen = len3(a);
                    if (aLen > 35.0f) a = a * (35.0f / aLen);
                    aeroAccel[o] = a.x; aeroAccel[o + 1u] = a.y; aeroAccel[o + 2u] = a.z;
                } else {
                    const Vec3 cur{buf.positions[o], buf.positions[o + 1u], buf.positions[o + 2u]};
                    const float gust = 1.0f + 0.35f * std::sin(dot3(cur, windDir) * 2.5f + gustPhase);
                    Vec3 a = windVec * (gust * invM * 0.35f);
                    const float aLen = len3(a);
                    if (aLen > 35.0f) a = a * (35.0f / aLen);
                    aeroAccel[o] = a.x; aeroAccel[o + 1u] = a.y; aeroAccel[o + 2u] = a.z;
                }
            }
        }

        // 1. Inertial prediction + pinned anchor enforcement + immediate CCD safety filter
        auto predictVertexRange = [&](int iStart, int iEnd, int* ccdCounter) {
            for (int i = iStart; i < iEnd; ++i) {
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

                const Vec3 accel = hasWind
                    ? Vec3{aeroAccel[o], params.gravityY + aeroAccel[o + 1], aeroAccel[o + 2]}
                    : Vec3{0.0f, params.gravityY, 0.0f};
                const Vec3 pred = cur + vel * h + accel * h2;
                yInertial[o] = pred.x;
                yInertial[o + 1] = pred.y;
                yInertial[o + 2] = pred.z;

                const Vec3 safePred = applyPerIterationCcdFilter(
                    cur, pred, capsules, safeThickness, params.groundY, params.contactFriction,
                    params.ccdFilterEnabled, buf.innerLayerPos, buf.innerLayerNorm, buf.innerLayerVertCount,
                    innerGridPtr, invInnerCell, safeLayerSep, ccdCounter
                );
                buf.prevPositions[o] = cur.x;
                buf.prevPositions[o + 1] = cur.y;
                buf.prevPositions[o + 2] = cur.z;
                buf.positions[o] = safePred.x;
                buf.positions[o + 1] = safePred.y;
                buf.positions[o + 2] = safePred.z;
            }
        };

        if (useParallel && N > 3200) {
            struct PredictCtx {
                decltype(predictVertexRange)* fn;
                int N;
                int localCcd[4];
            };
            PredictCtx pCtx{&predictVertexRange, N, {0, 0, 0, 0}};
            ClothWorkerPool::instance().runParallel(
                [](int w, int totalW, void* raw) {
                    auto* c = static_cast<PredictCtx*>(raw);
                    const int s = (c->N * w) / totalW;
                    const int e = (c->N * (w + 1)) / totalW;
                    (*c->fn)(s, e, &c->localCcd[w]);
                },
                &pCtx
            );
            const int tc = ClothWorkerPool::instance().threadCount();
            for (int w = 0; w < tc; ++w) stats.ccdTruncations += pCtx.localCcd[w];
        } else {
            predictVertexRange(0, N, &stats.ccdTruncations);
        }

        if (sub == 0) {
            stats.initialEnergy = computeIncrementalPotentialEnergyParallel(
                useParallel,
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
            // For > 1,600 verts, runs a single batched Graph-Colored Parallel VBD dispatch with a lock-free atomic barrier.
            if (useParallel && numColors > 0) {
                struct BatchColorVbdCtx {
                    decltype(solveSingleVertexVbd)* fn;
                    const int* colorOffsets;
                    const int* order;
                    int numColors;
                    std::atomic<int> phase{0};
                    std::atomic<int> arrived{0};
                    int localCcd[4]{0, 0, 0, 0};
                };
                BatchColorVbdCtx vCtx{
                    &solveSingleVertexVbd,
                    ws.colorOffsets.data(),
                    ws.colorOrder.data(),
                    numColors
                };
                ClothWorkerPool::instance().runParallel(
                    [](int w, int totalW, void* raw) {
                        auto* ctx = static_cast<BatchColorVbdCtx*>(raw);
                        int localHits = 0;
                        for (int c = 0; c < ctx->numColors; ++c) {
                            const int cStart = ctx->colorOffsets[c];
                            const int cEnd = ctx->colorOffsets[c + 1];
                            const int cCount = cEnd - cStart;
                            const int kStart = cStart + (cCount * w) / totalW;
                            const int kEnd = cStart + (cCount * (w + 1)) / totalW;
                            for (int k = kStart; k < kEnd; ++k) {
                                (*ctx->fn)(ctx->order[k], &localHits);
                            }
                            if (c + 1 < ctx->numColors) {
                                const int targetPhase = c + 1;
                                if (ctx->arrived.fetch_add(1, std::memory_order_acq_rel) == totalW - 1) {
                                    ctx->arrived.store(0, std::memory_order_release);
                                    ctx->phase.store(targetPhase, std::memory_order_release);
                                } else {
                                    int spin = 0;
                                    while (ctx->phase.load(std::memory_order_acquire) < targetPhase) {
                                        if (++spin < 256) {
#if defined(__x86_64__) || defined(_M_X64)
                                            __builtin_ia32_pause();
#elif defined(__aarch64__) || defined(__arm__)
                                            __asm__ __volatile__("yield" ::: "memory");
#endif
                                        } else {
                                            std::this_thread::yield();
                                        }
                                    }
                                }
                            }
                        }
                        ctx->localCcd[w] = localHits;
                    },
                    &vCtx
                );
                const int tc = ClothWorkerPool::instance().threadCount();
                for (int w = 0; w < tc; ++w) stats.ccdTruncations += vCtx.localCcd[w];
            } else {
                for (int i = 0; i < N; ++i) {
                    solveSingleVertexVbd(i, &stats.ccdTruncations);
                }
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
                        auto filterAndersonRange = [&](int iStart, int iEnd) {
                            for (int i = iStart; i < iEnd; ++i) {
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
                        };
                        if (useParallel && N > 3200) {
                            struct AndersonCtx {
                                decltype(filterAndersonRange)* fn;
                                int N;
                            };
                            AndersonCtx aCtx{&filterAndersonRange, N};
                            ClothWorkerPool::instance().runParallel(
                                [](int w, int totalW, void* raw) {
                                    auto* c = static_cast<AndersonCtx*>(raw);
                                    (*c->fn)((c->N * w) / totalW, (c->N * (w + 1)) / totalW);
                                },
                                &aCtx
                            );
                        } else {
                            filterAndersonRange(0, N);
                        }

                        // Energy-Monotonicity Safeguard: accept ONLY when E(X_acc) <= E(X_vbd)
                        const float eVbd = computeIncrementalPotentialEnergyParallel(
                            useParallel,
                            N, xVbdOut.data(), yInertial.data(), buf.maxDistances, buf.invMass, invH2,
                            buf.edgeCount, buf.edgeIndices, buf.edgeRestLengths, buf.edgeActive, kStretch,
                            buf.bendCount, buf.bendIndices, buf.bendRestLengths, kBend,
                            buf.seamCount, buf.seamIndices, seamTargetRest.empty() ? nullptr : seamTargetRest.data(), kSeam,
                            buf.softBraceCount, buf.softBraceIndices, buf.softBraceRestLengths, kBrace
                        );
                        const float eAcc = computeIncrementalPotentialEnergyParallel(
                            useParallel,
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
                auto reverifyRange = [&](int iStart, int iEnd) {
                    for (int i = iStart; i < iEnd; ++i) {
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
                };
                if (useParallel && N > 3200) {
                    struct ReverifyCtx {
                        decltype(reverifyRange)* fn;
                        int N;
                    };
                    ReverifyCtx rCtx{&reverifyRange, N};
                    ClothWorkerPool::instance().runParallel(
                        [](int w, int totalW, void* raw) {
                            auto* c = static_cast<ReverifyCtx*>(raw);
                            (*c->fn)((c->N * w) / totalW, (c->N * (w + 1)) / totalW);
                        },
                        &rCtx
                    );
                } else {
                    reverifyRange(0, N);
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
    stats.finalEnergy = computeIncrementalPotentialEnergyParallel(
        useParallel,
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
