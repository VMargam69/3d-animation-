// DraftRig 3D — Native C++17 VBD + Chebyshev + DAT Penetration-Free Character Cloth Engine
// 100% Original, Offline-First, MIT-Clean Implementation for Android NDK (16 KB ELF aligned)
// Zero external neural/GPL dependencies. Designed for 60 FPS on 3-4 GB RAM Android devices.

#include <jni.h>
#include <cmath>
#include <cstdint>
#include <algorithm>
#include <vector>
#include "cloth_v2_solver.h"

namespace draftrig_cloth {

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

inline float lenSq3(const Vec3& v) {
    return dot3(v, v);
}

inline float len3(const Vec3& v) {
    return std::sqrt(std::max(0.0f, lenSq3(v)));
}

inline bool isFiniteVec(const Vec3& v) {
    return std::isfinite(v.x) && std::isfinite(v.y) && std::isfinite(v.z);
}

struct CapsuleCollider {
    Vec3 p0;
    Vec3 p1;
    float radius;
};

struct AdjEdge {
    int other;
    float restLen;
    float stiffness;
    int edgeId; // >= 0 for stretch edges (tearable), -1 for bend springs
};

// Analytical 3x3 symmetric positive-definite linear solve: H * dx = -g
// Uses cofactor/Cramer formula with Tikhonov regularization fallback.
inline Vec3 solveSym3x3Neg(
    float h00, float h01, float h02,
    float h11, float h12,
    float h22,
    const Vec3& g
) {
    // Cofactors of symmetric 3x3 matrix H
    float c00 = h11 * h22 - h12 * h12;
    float c01 = -(h01 * h22 - h12 * h02);
    float c02 = h01 * h12 - h11 * h02;
    float c11 = h00 * h22 - h02 * h02;
    float c12 = -(h00 * h12 - h01 * h02);
    float c22 = h00 * h11 - h01 * h01;

    float det = h00 * c00 + h01 * c01 + h02 * c02;
    if (!std::isfinite(det) || std::fabs(det) < 1e-10f) {
        // Safe diagonal Jacobi fallback
        float dx = (h00 > 1e-6f) ? (-g.x / h00) : 0.0f;
        float dy = (h11 > 1e-6f) ? (-g.y / h11) : 0.0f;
        float dz = (h22 > 1e-6f) ? (-g.z / h22) : 0.0f;
        return {dx, dy, dz};
    }

    float invDet = -1.0f / det;
    return {
        (c00 * g.x + c01 * g.y + c02 * g.z) * invDet,
        (c01 * g.x + c11 * g.y + c12 * g.z) * invDet,
        (c02 * g.x + c12 * g.y + c22 * g.z) * invDet
    };
}

// Closest point on capsule segment [p0, p1] to point p
inline Vec3 closestPointOnSegment(const Vec3& p, const Vec3& a, const Vec3& b) {
    Vec3 ab = b - a;
    float abLenSq = lenSq3(ab);
    if (abLenSq < 1e-10f) return a;
    float t = dot3(p - a, ab) / abLenSq;
    t = std::clamp(t, 0.0f, 1.0f);
    return a + ab * t;
}

// Spatial hash for lightweight O(N) self-collision and multi-layer shell collision
struct SpatialHashGrid {
    static constexpr int BUCKET_COUNT = 2048;
    int head[BUCKET_COUNT];
    std::vector<int> next;

    static inline int hashCell(int cx, int cy, int cz) {
        uint32_t h = static_cast<uint32_t>(cx) * 73856093u ^
                     static_cast<uint32_t>(cy) * 19349663u ^
                     static_cast<uint32_t>(cz) * 83492791u;
        return static_cast<int>(h & static_cast<uint32_t>(BUCKET_COUNT - 1));
    }

    void build(const std::vector<Vec3>& pts, float invCellSize) {
        std::fill(std::begin(head), std::end(head), -1);
        const int n = static_cast<int>(pts.size());
        next.assign(static_cast<size_t>(n), -1);
        for (int i = 0; i < n; ++i) {
            int cx = static_cast<int>(std::floor(pts[static_cast<size_t>(i)].x * invCellSize));
            int cy = static_cast<int>(std::floor(pts[static_cast<size_t>(i)].y * invCellSize));
            int cz = static_cast<int>(std::floor(pts[static_cast<size_t>(i)].z * invCellSize));
            int b = hashCell(cx, cy, cz);
            next[static_cast<size_t>(i)] = head[b];
            head[b] = i;
        }
    }
};

// DAT (Divide-and-Truncate) Penetration-Free Step Filter against Capsules, Ground, and Inner Garment Layer
inline Vec3 applyDatFilter(
    const Vec3& xSafe,
    const Vec3& xCand,
    const std::vector<CapsuleCollider>& capsules,
    float collisionThickness,
    float groundY,
    const std::vector<Vec3>& innerPos,
    const std::vector<Vec3>& innerNorm,
    const SpatialHashGrid* innerGrid,
    float invInnerCellSize,
    float layerSeparation
) {
    Vec3 p = xCand;

    // 1. Divide-and-Truncate against Skeleton Body Capsules (2-pass guarantees multi-capsule corners never poke through)
    for (int pass = 0; pass < 2; ++pass) {
        for (const auto& cap : capsules) {
            float minDist = cap.radius + collisionThickness;
            Vec3 closest = closestPointOnSegment(p, cap.p0, cap.p1);
            Vec3 diff = p - closest;
            float dSq = lenSq3(diff);
            if (dSq < minDist * minDist) {
                // Binary Divide-and-Truncate along [xSafe -> p] to find exact penetration-free contact point
                Vec3 safeClosest = closestPointOnSegment(xSafe, cap.p0, cap.p1);
                float safeDistSq = lenSq3(xSafe - safeClosest);
                if (pass == 0 && safeDistSq >= minDist * minDist) {
                    float lo = 0.0f;
                    float hi = 1.0f;
                    for (int bis = 0; bis < 4; ++bis) {
                        float mid = 0.5f * (lo + hi);
                        Vec3 probe = xSafe + (p - xSafe) * mid;
                        Vec3 pc = closestPointOnSegment(probe, cap.p0, cap.p1);
                        if (lenSq3(probe - pc) < minDist * minDist) {
                            hi = mid;
                        } else {
                            lo = mid;
                        }
                    }
                    // Allow damped tangential slide while truncating inward normal penetration
                    Vec3 contact = xSafe + (p - xSafe) * lo;
                    Vec3 cClosest = closestPointOnSegment(contact, cap.p0, cap.p1);
                    Vec3 n = contact - cClosest;
                    float nLen = len3(n);
                    if (nLen > 1e-6f) {
                        n = n * (1.0f / nLen);
                        Vec3 rem = p - contact;
                        float vn = dot3(rem, n);
                        Vec3 tang = rem - n * vn;
                        p = contact + tang * 0.65f; // gentle fabric friction on skin
                    } else {
                        p = contact;
                    }
                    // Re-verify exact surface clearance after slide
                    closest = closestPointOnSegment(p, cap.p0, cap.p1);
                    diff = p - closest;
                    dSq = lenSq3(diff);
                }
                if (dSq < minDist * minDist) {
                    float d = std::sqrt(std::max(0.0f, dSq));
                    Vec3 n = (d > 1e-6f) ? (diff * (1.0f / d)) : Vec3{0.0f, 1.0f, 0.0f};
                    p = closest + n * (minDist + 1e-4f);
                }
            }
        }
    }

    // 2. Multi-Layer Garment Shell Anti-Penetration (outer layer stays outside inner garment layer)
    if (innerGrid != nullptr && !innerPos.empty() && layerSeparation > 1e-4f) {
        int cx = static_cast<int>(std::floor(p.x * invInnerCellSize));
        int cy = static_cast<int>(std::floor(p.y * invInnerCellSize));
        int cz = static_cast<int>(std::floor(p.z * invInnerCellSize));
        float searchR = layerSeparation * 3.0f;
        float bestDistSq = searchR * searchR;
        int bestIdx = -1;

        for (int dz = -1; dz <= 1; ++dz) {
            for (int dy = -1; dy <= 1; ++dy) {
                for (int dx = -1; dx <= 1; ++dx) {
                    int b = SpatialHashGrid::hashCell(cx + dx, cy + dy, cz + dz);
                    for (int idx = innerGrid->head[b]; idx != -1; idx = innerGrid->next[static_cast<size_t>(idx)]) {
                        float dSq = lenSq3(p - innerPos[static_cast<size_t>(idx)]);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestIdx = idx;
                        }
                    }
                }
            }
        }

        if (bestIdx >= 0) {
            const Vec3& ip = innerPos[static_cast<size_t>(bestIdx)];
            const Vec3& in = innerNorm[static_cast<size_t>(bestIdx)];
            float nLen = len3(in);
            if (nLen > 1e-5f) {
                Vec3 unitN = in * (1.0f / nLen);
                float signedD = dot3(p - ip, unitN);
                // Only project when vertex is within lateral footprint and behind or too close to inner shell
                if (signedD < layerSeparation && signedD > -layerSeparation * 2.5f) {
                    p = p + unitN * (layerSeparation - signedD);
                }
            }
        }
    }

    // 3. Ground Plane Constraint
    float minFloorY = groundY + collisionThickness;
    if (p.y < minFloorY) {
        p.y = minFloorY;
    }

    return isFiniteVec(p) ? p : xSafe;
}

} // namespace draftrig_cloth

extern "C" JNIEXPORT jint JNICALL
Java_com_example_engine_physics_CharacterClothNativeBridge_nativeStepVbdDatCloth(
    JNIEnv* env,
    jobject /*thiz*/,
    jint vertexCount,
    jfloatArray jPositions,
    jfloatArray jPrevPositions,
    jfloatArray jRestTargets,
    jfloatArray jMaxDistances,
    jfloatArray jInvMass,
    jint edgeCount,
    jintArray jEdgeIndices,
    jfloatArray jEdgeRestLengths,
    jbyteArray jEdgeActive,
    jint bendCount,
    jintArray jBendIndices,
    jfloatArray jBendRestLengths,
    jint capsuleCount,
    jfloatArray jCapsuleData,
    jint innerLayerVertCount,
    jfloatArray jInnerLayerPos,
    jfloatArray jInnerLayerNorm,
    jfloat dt,
    jint subSteps,
    jint vbdIterations,
    jfloat stretchStiffness,
    jfloat bendStiffness,
    jfloat damping,
    jfloat gravityY,
    jfloat windX,
    jfloat windY,
    jfloat windZ,
    jfloat collisionThickness,
    jfloat groundY,
    jboolean selfCollisionEnabled,
    jfloat tearThreshold,
    jfloat layerSeparation
) {
    using namespace draftrig_cloth;

    if (vertexCount <= 0 || vertexCount > 4096) return -1;
    if (!jPositions || !jPrevPositions || !jRestTargets || !jMaxDistances || !jInvMass) return -1;
    if (env->GetArrayLength(jPositions) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jPrevPositions) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jRestTargets) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jMaxDistances) < vertexCount) return -1;
    if (env->GetArrayLength(jInvMass) < vertexCount) return -1;

    std::vector<float> posRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> prevRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> targetRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> maxDist(static_cast<size_t>(vertexCount));
    std::vector<float> invMass(static_cast<size_t>(vertexCount));

    env->GetFloatArrayRegion(jPositions, 0, vertexCount * 3, posRaw.data());
    env->GetFloatArrayRegion(jPrevPositions, 0, vertexCount * 3, prevRaw.data());
    env->GetFloatArrayRegion(jRestTargets, 0, vertexCount * 3, targetRaw.data());
    env->GetFloatArrayRegion(jMaxDistances, 0, vertexCount, maxDist.data());
    env->GetFloatArrayRegion(jInvMass, 0, vertexCount, invMass.data());

    std::vector<Vec3> x(static_cast<size_t>(vertexCount));
    std::vector<Vec3> xPrev(static_cast<size_t>(vertexCount));
    std::vector<Vec3> restTarget(static_cast<size_t>(vertexCount));
    for (int i = 0; i < vertexCount; ++i) {
        size_t s = static_cast<size_t>(i);
        x[s] = {posRaw[s * 3], posRaw[s * 3 + 1], posRaw[s * 3 + 2]};
        xPrev[s] = {prevRaw[s * 3], prevRaw[s * 3 + 1], prevRaw[s * 3 + 2]};
        restTarget[s] = {targetRaw[s * 3], targetRaw[s * 3 + 1], targetRaw[s * 3 + 2]};
    }

    // Read stretch edges & active mask
    std::vector<int> edgeIdx;
    std::vector<float> edgeRest;
    std::vector<jbyte> edgeActive;
    if (edgeCount > 0 && jEdgeIndices && jEdgeRestLengths && jEdgeActive) {
        edgeIdx.resize(static_cast<size_t>(edgeCount) * 2);
        edgeRest.resize(static_cast<size_t>(edgeCount));
        edgeActive.resize(static_cast<size_t>(edgeCount));
        env->GetIntArrayRegion(jEdgeIndices, 0, edgeCount * 2, edgeIdx.data());
        env->GetFloatArrayRegion(jEdgeRestLengths, 0, edgeCount, edgeRest.data());
        env->GetByteArrayRegion(jEdgeActive, 0, edgeCount, edgeActive.data());
    } else {
        edgeCount = 0;
    }

    // Read bending skip-edges
    std::vector<int> bendIdx;
    std::vector<float> bendRest;
    if (bendCount > 0 && jBendIndices && jBendRestLengths) {
        bendIdx.resize(static_cast<size_t>(bendCount) * 2);
        bendRest.resize(static_cast<size_t>(bendCount));
        env->GetIntArrayRegion(jBendIndices, 0, bendCount * 2, bendIdx.data());
        env->GetFloatArrayRegion(jBendRestLengths, 0, bendCount, bendRest.data());
    } else {
        bendCount = 0;
    }

    // Build compact CSR adjacency for fast per-vertex VBD block assembly
    std::vector<int> adjCount(static_cast<size_t>(vertexCount), 0);
    for (int e = 0; e < edgeCount; ++e) {
        if (!edgeActive[static_cast<size_t>(e)]) continue;
        int a = edgeIdx[static_cast<size_t>(e) * 2];
        int b = edgeIdx[static_cast<size_t>(e) * 2 + 1];
        if (a >= 0 && a < vertexCount && b >= 0 && b < vertexCount && a != b) {
            adjCount[static_cast<size_t>(a)]++;
            adjCount[static_cast<size_t>(b)]++;
        }
    }
    for (int bIdx = 0; bIdx < bendCount; ++bIdx) {
        int a = bendIdx[static_cast<size_t>(bIdx) * 2];
        int b = bendIdx[static_cast<size_t>(bIdx) * 2 + 1];
        if (a >= 0 && a < vertexCount && b >= 0 && b < vertexCount && a != b) {
            adjCount[static_cast<size_t>(a)]++;
            adjCount[static_cast<size_t>(b)]++;
        }
    }

    std::vector<int> adjOffset(static_cast<size_t>(vertexCount) + 1, 0);
    for (int i = 0; i < vertexCount; ++i) {
        adjOffset[static_cast<size_t>(i) + 1] = adjOffset[static_cast<size_t>(i)] + adjCount[static_cast<size_t>(i)];
    }
    std::vector<AdjEdge> adjList(static_cast<size_t>(adjOffset.back()));
    std::vector<int> adjCursor = adjOffset;

    const float kStretch = std::clamp(stretchStiffness, 10.0f, 50000.0f);
    const float kBend = std::clamp(bendStiffness, 0.5f, 5000.0f);

    for (int e = 0; e < edgeCount; ++e) {
        if (!edgeActive[static_cast<size_t>(e)]) continue;
        int a = edgeIdx[static_cast<size_t>(e) * 2];
        int b = edgeIdx[static_cast<size_t>(e) * 2 + 1];
        if (a >= 0 && a < vertexCount && b >= 0 && b < vertexCount && a != b) {
            float rl = std::max(edgeRest[static_cast<size_t>(e)], 1e-4f);
            adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(a)]++)] = {b, rl, kStretch, e};
            adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(b)]++)] = {a, rl, kStretch, e};
        }
    }
    for (int bIdx = 0; bIdx < bendCount; ++bIdx) {
        int a = bendIdx[static_cast<size_t>(bIdx) * 2];
        int b = bendIdx[static_cast<size_t>(bIdx) * 2 + 1];
        if (a >= 0 && a < vertexCount && b >= 0 && b < vertexCount && a != b) {
            float rl = std::max(bendRest[static_cast<size_t>(bIdx)], 1e-4f);
            adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(a)]++)] = {b, rl, kBend, -1};
            adjList[static_cast<size_t>(adjCursor[static_cast<size_t>(b)]++)] = {a, rl, kBend, -1};
        }
    }

    // Read Skeleton Capsule Body Colliders
    std::vector<CapsuleCollider> capsules;
    if (capsuleCount > 0 && jCapsuleData && env->GetArrayLength(jCapsuleData) >= capsuleCount * 7) {
        std::vector<float> capRaw(static_cast<size_t>(capsuleCount) * 7);
        env->GetFloatArrayRegion(jCapsuleData, 0, capsuleCount * 7, capRaw.data());
        capsules.reserve(static_cast<size_t>(capsuleCount));
        for (int c = 0; c < capsuleCount; ++c) {
            size_t base = static_cast<size_t>(c) * 7;
            capsules.push_back({
                {capRaw[base + 0], capRaw[base + 1], capRaw[base + 2]},
                {capRaw[base + 3], capRaw[base + 4], capRaw[base + 5]},
                std::max(capRaw[base + 6], 0.01f)
            });
        }
    }

    // Read Multi-Layer Inner Garment Shell (optional, layerIndex > 0)
    std::vector<Vec3> innerPos;
    std::vector<Vec3> innerNorm;
    SpatialHashGrid innerGrid;
    const SpatialHashGrid* innerGridPtr = nullptr;
    const float safeLayerSep = std::clamp(layerSeparation, 0.004f, 0.06f);
    const float invInnerCell = 1.0f / std::max(safeLayerSep * 3.0f, 0.02f);
    if (innerLayerVertCount > 0 && jInnerLayerPos && jInnerLayerNorm &&
        env->GetArrayLength(jInnerLayerPos) >= innerLayerVertCount * 3 &&
        env->GetArrayLength(jInnerLayerNorm) >= innerLayerVertCount * 3) {
        std::vector<float> ipRaw(static_cast<size_t>(innerLayerVertCount) * 3);
        std::vector<float> inRaw(static_cast<size_t>(innerLayerVertCount) * 3);
        env->GetFloatArrayRegion(jInnerLayerPos, 0, innerLayerVertCount * 3, ipRaw.data());
        env->GetFloatArrayRegion(jInnerLayerNorm, 0, innerLayerVertCount * 3, inRaw.data());
        innerPos.resize(static_cast<size_t>(innerLayerVertCount));
        innerNorm.resize(static_cast<size_t>(innerLayerVertCount));
        for (int i = 0; i < innerLayerVertCount; ++i) {
            size_t s = static_cast<size_t>(i);
            innerPos[s] = {ipRaw[s * 3], ipRaw[s * 3 + 1], ipRaw[s * 3 + 2]};
            innerNorm[s] = {inRaw[s * 3], inRaw[s * 3 + 1], inRaw[s * 3 + 2]};
        }
        innerGrid.build(innerPos, invInnerCell);
        innerGridPtr = &innerGrid;
    }

    const int safeSubSteps = std::clamp(static_cast<int>(subSteps), 1, 6);
    const int safeVbdIters = std::clamp(static_cast<int>(vbdIterations), 1, 8);
    const float safeDt = std::clamp(dt, 1.0f / 240.0f, 1.0f / 15.0f);
    const float h = safeDt / static_cast<float>(safeSubSteps);
    const float h2 = h * h;
    const float invH2 = 1.0f / std::max(h2, 1e-8f);
    const float safeDamp = std::clamp(damping, 0.01f, 0.95f);
    const float velDecay = std::clamp(1.0f - safeDamp * h * 6.0f, 0.72f, 0.996f);
    const float safeThickness = std::clamp(collisionThickness, 0.004f, 0.06f);
    const Vec3 windVec{windX, windY, windZ};

    std::vector<Vec3> yInertial(static_cast<size_t>(vertexCount));
    std::vector<Vec3> xIterPrev(static_cast<size_t>(vertexCount));
    std::vector<Vec3> xSubStart(static_cast<size_t>(vertexCount));
    SpatialHashGrid selfGrid;

    int newlyTornCount = 0;

    for (int sub = 0; sub < safeSubSteps; ++sub) {
        // 1. Inertial prediction + pinned anchor enforcement
        for (int i = 0; i < vertexCount; ++i) {
            size_t s = static_cast<size_t>(i);
            xSubStart[s] = x[s];
            if (maxDist[s] <= 1e-5f || invMass[s] <= 1e-6f) {
                x[s] = restTarget[s];
                xPrev[s] = restTarget[s];
                yInertial[s] = restTarget[s];
                xIterPrev[s] = restTarget[s];
                continue;
            }

            Vec3 vel = (x[s] - xPrev[s]) * (velDecay / h);
            float vLen = len3(vel);
            if (vLen > 16.0f) {
                vel = vel * (16.0f / vLen);
            }

            // Slight spatial wind turbulence so silk/cotton billows organically
            float flutter = 1.0f + 0.25f * std::sin(x[s].x * 4.5f + x[s].y * 3.2f + static_cast<float>(sub) * 1.1f);
            Vec3 accel{
                windVec.x * flutter * invMass[s] * 0.35f,
                gravityY + windVec.y * flutter * invMass[s] * 0.35f,
                windVec.z * flutter * invMass[s] * 0.35f
            };

            Vec3 pred = x[s] + vel * h + accel * h2;
            yInertial[s] = pred;

            // Clamp predicted step with DAT right away so VBD begins collision-free
            Vec3 safePred = applyDatFilter(
                x[s], pred, capsules, safeThickness, groundY,
                innerPos, innerNorm, innerGridPtr, invInnerCell, safeLayerSep
            );
            xPrev[s] = x[s];
            xIterPrev[s] = x[s];
            x[s] = safePred;
        }

        // 2. Vertex Block Descent (VBD) + Chebyshev Acceleration + DAT Penetration-Free Filter
        float omega = 1.0f;
        const float rhoSq = 0.78f; // conservative spectral radius squared for cloth
        for (int iter = 0; iter < safeVbdIters; ++iter) {
            if (iter == 0) {
                omega = 1.0f;
            } else if (iter == 1) {
                omega = 2.0f / (2.0f - rhoSq);
            } else {
                omega = std::min(1.55f, 4.0f / (4.0f - rhoSq * omega));
            }

            for (int i = 0; i < vertexCount; ++i) {
                size_t s = static_cast<size_t>(i);
                if (maxDist[s] <= 1e-5f || invMass[s] <= 1e-6f) continue;

                const float mass = 1.0f / std::max(invMass[s], 1e-4f);
                const float inertialW = mass * invH2;

                // Start with inertial Hessian H = (m/h^2 + eps) * I and gradient g = (m/h^2)(x - y)
                float h00 = inertialW + 1e-4f;
                float h01 = 0.0f;
                float h02 = 0.0f;
                float h11 = inertialW + 1e-4f;
                float h12 = 0.0f;
                float h22 = inertialW + 1e-4f;

                Vec3 g = (x[s] - yInertial[s]) * inertialW;

                // Accumulate stretch, shear, and bending edge energies
                int startAdj = adjOffset[s];
                int endAdj = adjOffset[s + 1];
                for (int aIdx = startAdj; aIdx < endAdj; ++aIdx) {
                    const AdjEdge& ae = adjList[static_cast<size_t>(aIdx)];
                    if (ae.edgeId >= 0 && !edgeActive[static_cast<size_t>(ae.edgeId)]) continue;

                    Vec3 d = x[s] - x[static_cast<size_t>(ae.other)];
                    float distSq = lenSq3(d);
                    if (distSq < 1e-10f) continue;
                    float dist = std::sqrt(distSq);
                    float invDist = 1.0f / dist;
                    float stretch = dist - ae.restLen;

                    // Gradient contribution: k * (dist - L0) * (d / dist)
                    float gScale = ae.stiffness * stretch * invDist;
                    g.x += d.x * gScale;
                    g.y += d.y * gScale;
                    g.z += d.z * gScale;

                    // SPD-projected Hessian contribution: k * [ n*n^T + max(0, 1 - L0/dist) * (I - n*n^T) ]
                    float nx = d.x * invDist;
                    float ny = d.y * invDist;
                    float nz = d.z * invDist;
                    float perp = std::max(0.0f, 1.0f - ae.restLen * invDist);
                    float kDiag = ae.stiffness * perp;
                    float kOuter = ae.stiffness * (1.0f - perp);

                    h00 += kDiag + kOuter * nx * nx;
                    h01 += kOuter * nx * ny;
                    h02 += kOuter * nx * nz;
                    h11 += kDiag + kOuter * ny * ny;
                    h12 += kOuter * ny * nz;
                    h22 += kDiag + kOuter * nz * nz;
                }

                Vec3 dx = solveSym3x3Neg(h00, h01, h02, h11, h12, h22, g);
                float dxLen = len3(dx);
                if (dxLen > 0.12f) {
                    dx = dx * (0.12f / dxLen);
                }

                Vec3 xGaussSeidel = x[s] + dx;
                Vec3 xCheb = (iter > 0)
                    ? (xIterPrev[s] + (xGaussSeidel - xIterPrev[s]) * omega)
                    : xGaussSeidel;

                // Garment Auto Max-Distance Sphere Constraint around live skinned reference position
                float md = maxDist[s];
                if (md > 1e-5f && md < 100.0f) {
                    Vec3 fromAnchor = xCheb - restTarget[s];
                    float fLen = len3(fromAnchor);
                    if (fLen > md) {
                        xCheb = restTarget[s] + fromAnchor * (md / fLen);
                    }
                }

                // DAT Penetration-Free Step Filter (Capsules + Multi-Layer Shell + Ground)
                Vec3 xNext = applyDatFilter(
                    x[s], xCheb, capsules, safeThickness, groundY,
                    innerPos, innerNorm, innerGridPtr, invInnerCell, safeLayerSep
                );

                xIterPrev[s] = x[s];
                x[s] = xNext;
            }
        }

        // 3. Lightweight O(N) Spatial-Hash Soft Self-Collision
        if (selfCollisionEnabled && vertexCount >= 2) {
            float minSelfDist = safeThickness * 2.0f;
            float minSelfDistSq = minSelfDist * minSelfDist;
            float invSelfCell = 1.0f / std::max(minSelfDist, 0.012f);
            selfGrid.build(x, invSelfCell);

            for (int i = 0; i < vertexCount; ++i) {
                size_t si = static_cast<size_t>(i);
                if (maxDist[si] <= 1e-5f || invMass[si] <= 1e-6f) continue;

                int cx = static_cast<int>(std::floor(x[si].x * invSelfCell));
                int cy = static_cast<int>(std::floor(x[si].y * invSelfCell));
                int cz = static_cast<int>(std::floor(x[si].z * invSelfCell));

                for (int dz = -1; dz <= 1; ++dz) {
                    for (int dy = -1; dy <= 1; ++dy) {
                        for (int dx = -1; dx <= 1; ++dx) {
                            int b = SpatialHashGrid::hashCell(cx + dx, cy + dy, cz + dz);
                            for (int j = selfGrid.head[b]; j != -1; j = selfGrid.next[static_cast<size_t>(j)]) {
                                if (j <= i) continue;
                                size_t sj = static_cast<size_t>(j);
                                // Skip directly connected stretch/bend neighbors
                                bool connected = false;
                                for (int aIdx = adjOffset[si]; aIdx < adjOffset[si + 1]; ++aIdx) {
                                    if (adjList[static_cast<size_t>(aIdx)].other == j) {
                                        connected = true;
                                        break;
                                    }
                                }
                                if (connected) continue;

                                Vec3 diff = x[si] - x[sj];
                                float dSq = lenSq3(diff);
                                if (dSq < minSelfDistSq && dSq > 1e-10f) {
                                    float d = std::sqrt(dSq);
                                    float push = (minSelfDist - d) * 0.45f;
                                    Vec3 n = diff * (push / d);
                                    bool jPinned = (maxDist[sj] <= 1e-5f || invMass[sj] <= 1e-6f);
                                    if (jPinned) {
                                        x[si] = x[si] + n * 2.0f;
                                    } else {
                                        x[si] = x[si] + n;
                                        x[sj] = x[sj] - n;
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Re-enforce DAT filter after self-collision so cloth never gets pushed into body capsules
            for (int i = 0; i < vertexCount; ++i) {
                size_t s = static_cast<size_t>(i);
                if (maxDist[s] <= 1e-5f || invMass[s] <= 1e-6f) continue;
                x[s] = applyDatFilter(
                    xSubStart[s], x[s], capsules, safeThickness, groundY,
                    innerPos, innerNorm, innerGridPtr, invInnerCell, safeLayerSep
                );
            }
        }

        // 4. Optional Tension-Based Cloth Tearing
        if (tearThreshold >= 1.02f && edgeCount > 0) {
            for (int e = 0; e < edgeCount; ++e) {
                size_t se = static_cast<size_t>(e);
                if (!edgeActive[se]) continue;
                int a = edgeIdx[se * 2];
                int b = edgeIdx[se * 2 + 1];
                if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount) continue;
                float rl = std::max(edgeRest[se], 1e-4f);
                float curDist = len3(x[static_cast<size_t>(a)] - x[static_cast<size_t>(b)]);
                if (curDist > rl * tearThreshold) {
                    edgeActive[se] = 0;
                    newlyTornCount++;
                }
            }
        }
    }

    // Write back positions, prevPositions, and updated edgeActive tear mask
    for (int i = 0; i < vertexCount; ++i) {
        size_t s = static_cast<size_t>(i);
        posRaw[s * 3]     = std::isfinite(x[s].x) ? x[s].x : restTarget[s].x;
        posRaw[s * 3 + 1] = std::isfinite(x[s].y) ? x[s].y : restTarget[s].y;
        posRaw[s * 3 + 2] = std::isfinite(x[s].z) ? x[s].z : restTarget[s].z;

        prevRaw[s * 3]     = std::isfinite(xPrev[s].x) ? xPrev[s].x : posRaw[s * 3];
        prevRaw[s * 3 + 1] = std::isfinite(xPrev[s].y) ? xPrev[s].y : posRaw[s * 3 + 1];
        prevRaw[s * 3 + 2] = std::isfinite(xPrev[s].z) ? xPrev[s].z : posRaw[s * 3 + 2];
    }

    env->SetFloatArrayRegion(jPositions, 0, vertexCount * 3, posRaw.data());
    env->SetFloatArrayRegion(jPrevPositions, 0, vertexCount * 3, prevRaw.data());
    if (edgeCount > 0 && jEdgeActive && newlyTornCount > 0) {
        env->SetByteArrayRegion(jEdgeActive, 0, edgeCount, edgeActive.data());
    }

    return static_cast<jint>(newlyTornCount);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_engine_physics_CharacterClothNativeBridge_nativeStepClothV2(
    JNIEnv* env,
    jobject /*thiz*/,
    jint vertexCount,
    jfloatArray jPositions,
    jfloatArray jPrevPositions,
    jfloatArray jRestTargets,
    jfloatArray jMaxDistances,
    jfloatArray jInvMass,
    jint edgeCount,
    jintArray jEdgeIndices,
    jfloatArray jEdgeRestLengths,
    jfloatArray jEdgeOrigRestLengths,
    jbyteArray jEdgeActive,
    jint bendCount,
    jintArray jBendIndices,
    jfloatArray jBendRestLengths,
    jint seamCount,
    jintArray jSeamIndices,
    jfloatArray jSeamInitRestLengths,
    jint softBraceCount,
    jintArray jSoftBraceIndices,
    jfloatArray jSoftBraceRestLengths,
    jfloatArray jSoftBraceOrigRestLengths,
    jint capsuleCount,
    jfloatArray jCapsuleData,
    jint innerLayerVertCount,
    jfloatArray jInnerLayerPos,
    jfloatArray jInnerLayerNorm,
    jfloat dt,
    jint subSteps,
    jboolean ccdFilterEnabled,
    jboolean andersonAccelEnabled,
    jboolean adaptiveItersEnabled,
    jint minIters,
    jint maxIters,
    jfloat motionLinearSpeed,
    jfloat motionAngularSpeed,
    jfloat frameBudgetMs,
    jfloat stretchStiffness,
    jfloat bendStiffness,
    jfloat damping,
    jfloat gravityY,
    jfloat windX,
    jfloat windY,
    jfloat windZ,
    jfloat collisionThickness,
    jfloat groundY,
    jboolean selfCollisionEnabled,
    jfloat tearThreshold,
    jint garmentLayer,
    jfloat layerSeparation,
    jfloat seamProgress,
    jfloat softBodyStiffness,
    jfloat plasticity,
    jintArray jOutStats4
) {
    if (vertexCount <= 0 || vertexCount > 4096) return -1;
    if (!jPositions || !jPrevPositions || !jRestTargets || !jMaxDistances || !jInvMass) return -1;
    if (env->GetArrayLength(jPositions) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jPrevPositions) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jRestTargets) < vertexCount * 3) return -1;
    if (env->GetArrayLength(jMaxDistances) < vertexCount) return -1;
    if (env->GetArrayLength(jInvMass) < vertexCount) return -1;

    std::vector<float> posRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> prevRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> targetRaw(static_cast<size_t>(vertexCount) * 3);
    std::vector<float> maxDist(static_cast<size_t>(vertexCount));
    std::vector<float> invMass(static_cast<size_t>(vertexCount));

    env->GetFloatArrayRegion(jPositions, 0, vertexCount * 3, posRaw.data());
    env->GetFloatArrayRegion(jPrevPositions, 0, vertexCount * 3, prevRaw.data());
    env->GetFloatArrayRegion(jRestTargets, 0, vertexCount * 3, targetRaw.data());
    env->GetFloatArrayRegion(jMaxDistances, 0, vertexCount, maxDist.data());
    env->GetFloatArrayRegion(jInvMass, 0, vertexCount, invMass.data());

    std::vector<int> edgeIdx;
    std::vector<float> edgeRest;
    std::vector<float> edgeOrigRest;
    std::vector<int8_t> edgeActive;
    if (edgeCount > 0 && jEdgeIndices && jEdgeRestLengths && jEdgeActive) {
        edgeIdx.resize(static_cast<size_t>(edgeCount) * 2);
        edgeRest.resize(static_cast<size_t>(edgeCount));
        edgeActive.resize(static_cast<size_t>(edgeCount));
        env->GetIntArrayRegion(jEdgeIndices, 0, edgeCount * 2, edgeIdx.data());
        env->GetFloatArrayRegion(jEdgeRestLengths, 0, edgeCount, edgeRest.data());
        env->GetByteArrayRegion(jEdgeActive, 0, edgeCount, reinterpret_cast<jbyte*>(edgeActive.data()));
        if (jEdgeOrigRestLengths && env->GetArrayLength(jEdgeOrigRestLengths) >= edgeCount) {
            edgeOrigRest.resize(static_cast<size_t>(edgeCount));
            env->GetFloatArrayRegion(jEdgeOrigRestLengths, 0, edgeCount, edgeOrigRest.data());
        }
    } else {
        edgeCount = 0;
    }

    std::vector<int> bendIdx;
    std::vector<float> bendRest;
    if (bendCount > 0 && jBendIndices && jBendRestLengths) {
        bendIdx.resize(static_cast<size_t>(bendCount) * 2);
        bendRest.resize(static_cast<size_t>(bendCount));
        env->GetIntArrayRegion(jBendIndices, 0, bendCount * 2, bendIdx.data());
        env->GetFloatArrayRegion(jBendRestLengths, 0, bendCount, bendRest.data());
    } else {
        bendCount = 0;
    }

    std::vector<int> seamIdx;
    std::vector<float> seamRest;
    if (seamCount > 0 && jSeamIndices && jSeamInitRestLengths) {
        seamIdx.resize(static_cast<size_t>(seamCount) * 2);
        seamRest.resize(static_cast<size_t>(seamCount));
        env->GetIntArrayRegion(jSeamIndices, 0, seamCount * 2, seamIdx.data());
        env->GetFloatArrayRegion(jSeamInitRestLengths, 0, seamCount, seamRest.data());
    } else {
        seamCount = 0;
    }

    std::vector<int> braceIdx;
    std::vector<float> braceRest;
    std::vector<float> braceOrigRest;
    if (softBraceCount > 0 && jSoftBraceIndices && jSoftBraceRestLengths) {
        braceIdx.resize(static_cast<size_t>(softBraceCount) * 2);
        braceRest.resize(static_cast<size_t>(softBraceCount));
        env->GetIntArrayRegion(jSoftBraceIndices, 0, softBraceCount * 2, braceIdx.data());
        env->GetFloatArrayRegion(jSoftBraceRestLengths, 0, softBraceCount, braceRest.data());
        if (jSoftBraceOrigRestLengths && env->GetArrayLength(jSoftBraceOrigRestLengths) >= softBraceCount) {
            braceOrigRest.resize(static_cast<size_t>(softBraceCount));
            env->GetFloatArrayRegion(jSoftBraceOrigRestLengths, 0, softBraceCount, braceOrigRest.data());
        }
    } else {
        softBraceCount = 0;
    }

    std::vector<float> capRaw;
    if (capsuleCount > 0 && jCapsuleData && env->GetArrayLength(jCapsuleData) >= capsuleCount * 7) {
        capRaw.resize(static_cast<size_t>(capsuleCount) * 7);
        env->GetFloatArrayRegion(jCapsuleData, 0, capsuleCount * 7, capRaw.data());
    } else {
        capsuleCount = 0;
    }

    std::vector<float> innerPosRaw;
    std::vector<float> innerNormRaw;
    if (innerLayerVertCount > 0 && jInnerLayerPos && jInnerLayerNorm &&
        env->GetArrayLength(jInnerLayerPos) >= innerLayerVertCount * 3 &&
        env->GetArrayLength(jInnerLayerNorm) >= innerLayerVertCount * 3) {
        innerPosRaw.resize(static_cast<size_t>(innerLayerVertCount) * 3);
        innerNormRaw.resize(static_cast<size_t>(innerLayerVertCount) * 3);
        env->GetFloatArrayRegion(jInnerLayerPos, 0, innerLayerVertCount * 3, innerPosRaw.data());
        env->GetFloatArrayRegion(jInnerLayerNorm, 0, innerLayerVertCount * 3, innerNormRaw.data());
    } else {
        innerLayerVertCount = 0;
    }

    draftrig_cloth_v2::ClothV2Buffers buf{};
    buf.vertexCount = vertexCount;
    buf.positions = posRaw.data();
    buf.prevPositions = prevRaw.data();
    buf.restTargets = targetRaw.data();
    buf.maxDistances = maxDist.data();
    buf.invMass = invMass.data();
    buf.edgeCount = edgeCount;
    buf.edgeIndices = edgeIdx.empty() ? nullptr : edgeIdx.data();
    buf.edgeRestLengths = edgeRest.empty() ? nullptr : edgeRest.data();
    buf.edgeOrigRestLengths = edgeOrigRest.empty() ? nullptr : edgeOrigRest.data();
    buf.edgeActive = edgeActive.empty() ? nullptr : edgeActive.data();
    buf.bendCount = bendCount;
    buf.bendIndices = bendIdx.empty() ? nullptr : bendIdx.data();
    buf.bendRestLengths = bendRest.empty() ? nullptr : bendRest.data();
    buf.seamCount = seamCount;
    buf.seamIndices = seamIdx.empty() ? nullptr : seamIdx.data();
    buf.seamInitRestLengths = seamRest.empty() ? nullptr : seamRest.data();
    buf.softBraceCount = softBraceCount;
    buf.softBraceIndices = braceIdx.empty() ? nullptr : braceIdx.data();
    buf.softBraceRestLengths = braceRest.empty() ? nullptr : braceRest.data();
    buf.softBraceOrigRestLengths = braceOrigRest.empty() ? nullptr : braceOrigRest.data();
    buf.capsuleCount = capsuleCount;
    buf.capsuleData = capRaw.empty() ? nullptr : capRaw.data();
    buf.innerLayerVertCount = innerLayerVertCount;
    buf.innerLayerPos = innerPosRaw.empty() ? nullptr : innerPosRaw.data();
    buf.innerLayerNorm = innerNormRaw.empty() ? nullptr : innerNormRaw.data();

    draftrig_cloth_v2::ClothV2Params p{};
    p.dt = dt;
    p.subSteps = subSteps;
    p.ccdFilterEnabled = (ccdFilterEnabled == JNI_TRUE);
    p.andersonAccelEnabled = (andersonAccelEnabled == JNI_TRUE);
    p.andersonWindow = 3;
    p.adaptiveItersEnabled = (adaptiveItersEnabled == JNI_TRUE);
    p.minIters = minIters;
    p.maxIters = maxIters;
    p.motionLinearSpeed = motionLinearSpeed;
    p.motionAngularSpeed = motionAngularSpeed;
    p.frameBudgetMs = frameBudgetMs;
    p.stretchStiffness = stretchStiffness;
    p.bendStiffness = bendStiffness;
    p.damping = damping;
    p.gravityY = gravityY;
    p.windX = windX;
    p.windY = windY;
    p.windZ = windZ;
    p.collisionThickness = collisionThickness;
    p.groundY = groundY;
    p.selfCollisionEnabled = (selfCollisionEnabled == JNI_TRUE);
    p.tearThreshold = tearThreshold;
    p.garmentLayer = garmentLayer;
    p.layerSeparation = layerSeparation;
    p.seamProgress = seamProgress;
    p.softBodyStiffness = softBodyStiffness;
    p.plasticity = plasticity;

    draftrig_cloth_v2::ClothV2Stats st{};
    const bool ok = draftrig_cloth_v2::stepClothV2(buf, p, &st);
    if (!ok) return -1;

    env->SetFloatArrayRegion(jPositions, 0, vertexCount * 3, posRaw.data());
    env->SetFloatArrayRegion(jPrevPositions, 0, vertexCount * 3, prevRaw.data());
    if (edgeCount > 0 && jEdgeActive && st.newlyTornEdges > 0) {
        env->SetByteArrayRegion(jEdgeActive, 0, edgeCount, reinterpret_cast<const jbyte*>(edgeActive.data()));
    }
    if (plasticity > 1e-4f) {
        if (edgeCount > 0 && jEdgeRestLengths) {
            env->SetFloatArrayRegion(jEdgeRestLengths, 0, edgeCount, edgeRest.data());
        }
        if (softBraceCount > 0 && jSoftBraceRestLengths) {
            env->SetFloatArrayRegion(jSoftBraceRestLengths, 0, softBraceCount, braceRest.data());
        }
    }
    if (jOutStats4 && env->GetArrayLength(jOutStats4) >= 4) {
        jint packed[4] = {
            static_cast<jint>(st.usedIterations),
            static_cast<jint>(st.andersonAccepted),
            static_cast<jint>(st.ccdTruncations),
            static_cast<jint>(std::lround(st.stepTimeMs * 1000.0)) // microseconds
        };
        env->SetIntArrayRegion(jOutStats4, 0, 4, packed);
    }

    return static_cast<jint>(st.newlyTornEdges);
}
