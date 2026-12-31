#pragma once

#include <cstdint>
#include <vector>

namespace draftrig::world_nature {

constexpr uint32_t kDnatMagic = 0x444E4154u; // 'DNAT'

constexpr int32_t kMinGrid = 16;
constexpr int32_t kMaxGrid = 192;
constexpr int32_t kMaxDroplets = 100000;
constexpr int32_t kMaxThermalSteps = 40;
constexpr int32_t kMinAttractors = 40;
constexpr int32_t kMaxAttractors = 600;
constexpr int32_t kMinGrassBlades = 50;
constexpr int32_t kMaxGrassBlades = 12000;

enum class TreeSpecies : int32_t {
    kOak = 0,
    kPine = 1,
    kBanyan = 2,
    kWillow = 3,
    kPalm = 4
};

struct TerrainErodeParams {
    int32_t gridSize = 64;
    float worldSize = 24.0f;
    float heightScale = 5.5f;
    int32_t droplets = 25000;
    int32_t thermalSteps = 8;
    float talusAngleDeg = 42.0f;
    int32_t seed = 42;
};

struct TreeGrowParams {
    int32_t speciesId = 0;
    float height = 5.5f;
    float crownRadius = 2.4f;
    float trunkRadius = 0.28f;
    int32_t attractors = 220;
    float leafDensity = 0.85f;
    int32_t seed = 42;
};

struct WindGrassParams {
    float width = 14.0f;
    float depth = 14.0f;
    int32_t bladeCount = 2000;
    float bladeHeight = 0.35f;
    float bladeWidth = 0.045f;
    float windLean = 0.35f;
    int32_t seed = 42;
    float terrainOriginX = 0.0f;
    float terrainOriginY = 0.0f;
    float terrainOriginZ = 0.0f;
    float terrainWorldSize = 24.0f;
    int32_t terrainGridSize = 0;
};

struct NatureMeshOutput {
    std::vector<float> vertices;      // 3 * vertexCount
    std::vector<float> normals;       // 3 * vertexCount
    std::vector<float> uvs;           // 2 * vertexCount
    std::vector<float> vertexColors;  // 3 * vertexCount
    std::vector<int32_t> indices;     // 3 * triCount
    std::vector<float> heightfield;   // gridSize * gridSize (only filled by erodeTerrainAndBuildMesh)
    int32_t heightGridSize = 0;
};

NatureMeshOutput erodeTerrainAndBuildMesh(
    const TerrainErodeParams& params,
    const float* optionalInputHeights,
    int32_t optionalInputCount
);

NatureMeshOutput growTreePro(const TreeGrowParams& params);

NatureMeshOutput buildWindGrassField(
    const WindGrassParams& params,
    const float* optionalTerrainHeights,
    int32_t optionalTerrainCount
);

} // namespace draftrig::world_nature
