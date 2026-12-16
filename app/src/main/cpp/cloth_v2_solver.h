#pragma once

// DraftRig 3D — Zero-Clip Cloth & Soft-Body Engine V2 (Pure Analytical C++17 + ARM NEON SIMD)
// 100% Offline-First, Commercial-Safe Math, Zero External Dependencies, Zero Neural Weights.
// Features:
//  1. Per-Iteration Continuous Swept Penetration Truncation (CCD) against Skeleton Capsules,
//     2-Layer Garment Shells, Ground Plane, and Spatial-Hash Self-Cloth Neighbors
//  2. Safeguarded Anderson-Accelerated Vertex Block Descent (m = 2..3 history window) with
//     Exact Incremental Potential Energy-Monotonicity Safeguard
//  3. Motion-Aware Adaptive Iteration Scaling (5 -> 20) with Mobile Frame-Budget Guard
//  4. 2-Layer Directional Contact Barrier, Progressive Garment Seam Stitching (1.0 -> 0.0),
//     and Volume-Preserving Soft-Body + Plasticity Yield Deformation

#include <cstdint>

namespace draftrig_cloth_v2 {

struct ClothV2Params {
    float dt = 1.0f / 60.0f;
    int subSteps = 2;
    bool ccdFilterEnabled = true;
    bool andersonAccelEnabled = true;
    int andersonWindow = 3; // 2..3
    bool adaptiveItersEnabled = true;
    int minIters = 5;
    int maxIters = 20;
    float motionLinearSpeed = 0.0f;   // m/s from skeleton/root motion
    float motionAngularSpeed = 0.0f;  // rad/s from skeleton/root spin
    float frameBudgetMs = 0.0f;       // > 0 enables mobile frame-budget guard

    float stretchStiffness = 3800.0f;
    float bendStiffness = 65.0f;
    float damping = 0.18f;
    float gravityY = -9.81f;
    float windX = 0.0f;
    float windY = 0.0f;
    float windZ = 0.0f;

    float collisionThickness = 0.012f;
    float groundY = 0.0f;
    bool selfCollisionEnabled = true;
    float tearThreshold = 0.0f;

    int garmentLayer = 0;            // 0 = Inner, 1 = Outer, 2 = Top
    float layerSeparation = 0.015f;
    float contactFriction = 0.35f;   // Tangential sliding friction [0..0.9]

    float seamProgress = 0.0f;       // 0.0 -> 1.0 contracts seam rest length 1.0 -> 0.0
    float softBodyStiffness = 0.0f;  // [0..1] enables volume-preserving cross-brace/tet constraints
    float plasticity = 0.0f;         // [0..1] permanent deformation yield rate
};

struct ClothV2Buffers {
    int vertexCount = 0;
    float* positions = nullptr;      // 3 * vertexCount (in/out)
    float* prevPositions = nullptr;  // 3 * vertexCount (in/out)
    const float* restTargets = nullptr;   // 3 * vertexCount
    const float* maxDistances = nullptr;  // vertexCount (<=0 pinned)
    const float* invMass = nullptr;       // vertexCount (<=0 pinned)

    int edgeCount = 0;
    const int* edgeIndices = nullptr;     // 2 * edgeCount
    float* edgeRestLengths = nullptr;     // edgeCount (in/out for plasticity)
    const float* edgeOrigRestLengths = nullptr; // optional edgeCount (defaults to edgeRestLengths)
    int8_t* edgeActive = nullptr;         // edgeCount (1 intact, 0 torn)

    int bendCount = 0;
    const int* bendIndices = nullptr;     // 2 * bendCount
    const float* bendRestLengths = nullptr;

    int seamCount = 0;
    const int* seamIndices = nullptr;     // 2 * seamCount
    const float* seamInitRestLengths = nullptr; // seamCount

    int softBraceCount = 0;
    const int* softBraceIndices = nullptr;      // 2 * softBraceCount
    float* softBraceRestLengths = nullptr;      // softBraceCount (in/out for plasticity)
    const float* softBraceOrigRestLengths = nullptr; // optional softBraceCount

    int tetCount = 0;
    const int* tetIndices = nullptr;      // 4 * tetCount
    const float* tetRestVolumes = nullptr; // tetCount

    int capsuleCount = 0;
    const float* capsuleData = nullptr;   // 7 * capsuleCount: p0(3), p1(3), radius(1)

    int innerLayerVertCount = 0;
    const float* innerLayerPos = nullptr;  // 3 * innerLayerVertCount
    const float* innerLayerNorm = nullptr; // 3 * innerLayerVertCount
};

struct ClothV2Stats {
    int newlyTornEdges = 0;
    int usedIterations = 0;
    int andersonAccepted = 0;
    int andersonRejected = 0;
    int ccdTruncations = 0;
    float initialEnergy = 0.0f;
    float finalEnergy = 0.0f;
    double stepTimeMs = 0.0;
};

/**
 * Computes motion-aware adaptive iteration count in `[minIters, maxIters]` (`5..20`).
 */
int computeAdaptiveIterations(
    bool adaptiveEnabled,
    int minIters,
    int maxIters,
    float linearSpeed,
    float angularSpeed
);

/**
 * Executes one Zero-Clip Cloth & Soft-Body V2 simulation step.
 * Returns `true` on success, `false` on invalid buffers.
 */
bool stepClothV2(
    const ClothV2Buffers& buf,
    const ClothV2Params& params,
    ClothV2Stats* outStats = nullptr
);

/**
 * Counts strict capsule penetrations (`dist < radius + thickness - tolerance`) for verification.
 */
int countCapsulePenetrations(
    int vertexCount,
    const float* positions,
    int capsuleCount,
    const float* capsuleData,
    float collisionThickness,
    float tolerance = 1e-4f
);

/**
 * Counts strict 2-layer inter-garment penetrations (`dot(outer - inner, innerNorm) < sep - tol`).
 */
int countInterLayerPenetrations(
    int outerVertCount,
    const float* outerPositions,
    int innerVertCount,
    const float* innerPositions,
    const float* innerNormals,
    float layerSeparation,
    float tolerance = 1e-4f
);

} // namespace draftrig_cloth_v2
