#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace draftrig::meshpro {

constexpr size_t kMaxProVertices = 500000;
constexpr size_t kMaxProTriangles = 500000;

struct MeshBuffer {
    std::vector<float> positions; // xyz * vertexCount
    std::vector<float> normals;   // xyz * vertexCount
    std::vector<float> uvs;       // uv * vertexCount
    std::vector<int32_t> indices; // 3 * triCount
};

struct OptimizeMeshProResult {
    bool ok = false;
    MeshBuffer mesh;
    int32_t inputVertices = 0;
    int32_t inputTriangles = 0;
    int32_t outputVertices = 0;
    int32_t outputTriangles = 0;
    float resultError = 0.0f;
    std::string error;
};

struct UnwrapUvXatlasResult {
    bool ok = false;
    MeshBuffer mesh;
    int32_t chartCount = 0;
    int32_t atlasWidth = 0;
    int32_t atlasHeight = 0;
    float utilizationPercent = 0.0f;
    std::string error;
};

enum class ManifoldBoolOp : int32_t {
    Union = 0,
    Difference = 1,
    Intersection = 2
};

struct BooleanManifoldResult {
    bool ok = false;
    MeshBuffer mesh;
    int32_t inputTargetTriangles = 0;
    int32_t inputCutterTriangles = 0;
    int32_t outputTriangles = 0;
    std::string error;
};

/**
 * Runs meshoptimizer (MIT) pipeline:
 * 1) Optional position-quantized vertex welding within weldEps
 * 2) Optional attribute-aware simplification to targetTris (> 0) within targetError
 * 3) GPU vertex-cache, overdraw, and vertex-fetch reordering
 */
OptimizeMeshProResult optimizeMeshPro(
    const float* positions,
    const float* normals,
    const float* uvs,
    size_t vertexCount,
    const int32_t* indices,
    size_t indexCount,
    int32_t targetTris,
    float targetError,
    bool cacheOptimize,
    bool overdrawOptimize,
    float weldEps
);

/**
 * Runs xatlas (MIT) distortion-free UV chart parameterization and atlas packing,
 * splitting seams cleanly and returning normalized [0..1] UVs.
 */
UnwrapUvXatlasResult unwrapUvXatlas(
    const float* positions,
    const float* normals,
    const float* uvs,
    size_t vertexCount,
    const int32_t* indices,
    size_t indexCount,
    int32_t resolution,
    int32_t padding,
    float maxChartArea,
    float normalSeamWeight
);

/**
 * Runs manifold (Apache-2.0) exact watertight 2-manifold CSG Boolean on world-space
 * triangle meshes (target, cutter), returning a clean manifold result with recomputed
 * area-weighted vertex normals and planar fallback UVs.
 */
BooleanManifoldResult booleanManifold(
    const float* targetPositions,
    size_t targetVertexCount,
    const int32_t* targetIndices,
    size_t targetIndexCount,
    const float* cutterPositions,
    size_t cutterVertexCount,
    const int32_t* cutterIndices,
    size_t cutterIndexCount,
    ManifoldBoolOp op
);

} // namespace draftrig::meshpro
