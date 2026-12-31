#pragma once

#include <cstdint>
#include <vector>

namespace draftrig::sdf {

constexpr int32_t kMinResolution = 16;
constexpr int32_t kMaxResolution = 144;
constexpr int32_t kMaxOutputVertices = 120000;
constexpr int32_t kMaxOutputTriangles = 240000;

enum class PrimitiveKind : int32_t {
    kSphere = 0,
    kEllipsoid = 1,
    kCapsule = 2,
    kRoundCone = 3,
    kRoundBox = 4,
    kTorus = 5,
    kCone = 6
};

enum class CombineMode : int32_t {
    kSmoothUnion = 0,
    kSmoothSubtract = 1,
    kSmoothIntersect = 2,
    kHardUnion = 3
};

struct SdfOp {
    int32_t kind;
    int32_t combine;
    int32_t mirrorX;
    float k;
    float px;
    float py;
    float pz;
    float a;
    float b;
    float c;
    float d;
    float e;
};

struct SdfRoi {
    bool enabled;
    float minX;
    float minY;
    float minZ;
    float maxX;
    float maxY;
    float maxZ;
};

struct SdfMeshOutput {
    std::vector<float> vertices;
    std::vector<float> normals;
    std::vector<float> uvs;
    std::vector<int32_t> indices;
};

SdfMeshOutput extractSdfMesh(
    const std::vector<SdfOp>& ops,
    int32_t resolution,
    float defaultSmoothK,
    float noiseAmp,
    float noiseFreq,
    const SdfRoi& roi
);

} // namespace draftrig::sdf
