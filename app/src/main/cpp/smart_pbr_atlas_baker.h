#pragma once

#include <cstdint>

namespace draftrig::pbr_atlas {

constexpr int32_t kMinResolution = 64;
constexpr int32_t kMaxResolution = 2048;
constexpr int32_t kMaxGutterPx = 16;

enum class SmartPbrPreset : int32_t {
    kSkinPro = 0,
    kDenimStitch = 1,
    kHairStrands = 2,
    kLeatherWear = 3,
    kWoodBark = 4,
    kBrickMortar = 5,
    kRockMoss = 6,
    kTerrainBiome = 7,
    kBrushedMetal = 8
};

struct AtlasBakeParams {
    int32_t resolution;
    int32_t presetId;
    uint32_t baseColorRgb;
    uint32_t secondaryColorRgb;
    float wearStrength;
    float aoStrength;
    float detailScale;
    float stitchStrength;
    int32_t gutterPx;
};

struct AtlasBakeStats {
    int32_t filledTexels;
    int32_t dilatedTexels;
};

/**
 * Bakes 5 ARGB_8888 PBR atlas buffers (albedo, tangent-space OpenGL +Y normal,
 * roughness, metallic, height) in UV space with mesh-aware Smart Masks,
 * 3D world-space triplanar micro-materials, optional high-to-low BVH normal transfer,
 * and multi-pass UV gutter dilation.
 */
AtlasBakeStats bakeSmartPbrAtlas(
    const float* vertices,
    const float* normals,
    const float* uvs,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount,
    const float* hpVertices,
    const float* hpNormals,
    int32_t hpVertexCount,
    const int32_t* hpIndices,
    int32_t hpIndexCount,
    const AtlasBakeParams& params,
    int32_t* outAlbedoArgb,
    int32_t* outNormalArgb,
    int32_t* outRoughnessArgb,
    int32_t* outMetallicArgb,
    int32_t* outHeightArgb
);

} // namespace draftrig::pbr_atlas
