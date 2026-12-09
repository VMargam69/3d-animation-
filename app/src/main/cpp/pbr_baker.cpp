#include <jni.h>
#include <cmath>
#include <cstdint>
#include <algorithm>
#include <vector>

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// 28 specialized photorealistic periodic PBR recipes (covering all 64 Studio Material Vault entries)
enum BakerRecipe : int {
    RECIPE_MOSSY_GRASS_TURF       = 0,
    RECIPE_FOREST_FLOOR_LOAM      = 1,
    RECIPE_RIVER_GRAVEL_PEBBLES   = 2,
    RECIPE_ROCKY_MOUNTAIN_GROUND  = 3,
    RECIPE_RIPPLED_DESERT_SAND    = 4,
    RECIPE_FRESH_POWDER_SNOW      = 5,
    RECIPE_WET_DARK_MUD           = 6,
    RECIPE_CRACKED_DRY_EARTH      = 7,
    RECIPE_FINE_WOVEN_CLOTH       = 8,
    RECIPE_DENIM_TWILL            = 9,
    RECIPE_SILK_SATIN             = 10,
    RECIPE_VELVET_SUEDE_WOOL      = 11,
    RECIPE_FINE_PEBBLE_LEATHER    = 12,
    RECIPE_PLAID_TARTAN           = 13,
    RECIPE_WAFFLE_KNIT            = 14,
    RECIPE_RAW_BURLAP             = 15,
    RECIPE_BRICK_BLOCK            = 16,
    RECIPE_HERRINGBONE_COBBLE     = 17,
    RECIPE_CONCRETE_PLASTER       = 18,
    RECIPE_ASPHALT_BITUMEN        = 19,
    RECIPE_MARBLE_VEIN            = 20,
    RECIPE_GRANITE_SLATE_STONE    = 21,
    RECIPE_WOOD_PLANK_PARQUET     = 22,
    RECIPE_TREE_BARK              = 23,
    RECIPE_CERAMIC_TERRACOTTA     = 24,
    RECIPE_BRUSHED_METAL          = 25,
    RECIPE_RUSTED_HAMMERED_METAL  = 26,
    RECIPE_SKIN_SCALE_FUR_TECH    = 27
};

inline float clamp01(float v) {
    return v < 0.0f ? 0.0f : (v > 1.0f ? 1.0f : v);
}

inline float lerpf(float a, float b, float t) {
    return a + (b - a) * t;
}

inline float smoothstepf(float e0, float e1, float x) {
    float denom = e1 - e0;
    if (std::fabs(denom) < 1e-6f) return x >= e1 ? 1.0f : 0.0f;
    float t = clamp01((x - e0) / denom);
    return t * t * (3.0f - 2.0f * t);
}

inline float fractf(float x) {
    return x - std::floor(x);
}

inline float stepf(float edge, float x) {
    return x < edge ? 0.0f : 1.0f;
}

inline int wrapInt(int v, int period) {
    int r = v % period;
    return r < 0 ? r + period : r;
}

inline uint32_t wangHash(uint32_t x) {
    x = (x ^ 61u) ^ (x >> 16u);
    x *= 9u;
    x = x ^ (x >> 4u);
    x *= 0x27d4eb2du;
    x = x ^ (x >> 15u);
    return x;
}

inline float tileHash(int ix, int iy, int px, int py, uint32_t seed) {
    uint32_t wx = static_cast<uint32_t>(wrapInt(ix, px));
    uint32_t wy = static_cast<uint32_t>(wrapInt(iy, py));
    uint32_t h = wangHash(wx * 374761393u + wy * 668265263u + seed * 2246822519u);
    return static_cast<float>(h & 0x00FFFFFFu) * (1.0f / 16777216.0f);
}

inline uint32_t tileHashU32(int ix, int iy, int px, int py, uint32_t seed) {
    uint32_t wx = static_cast<uint32_t>(wrapInt(ix, px));
    uint32_t wy = static_cast<uint32_t>(wrapInt(iy, py));
    return wangHash(wx * 374761393u + wy * 668265263u + seed * 2246822519u);
}

// 100% mathematically periodic value noise on [0,1) x [0,1)
float tileValueNoise(float u, float v, int px, int py, uint32_t seed) {
    float fx = u * static_cast<float>(px);
    float fy = v * static_cast<float>(py);
    int ix = static_cast<int>(std::floor(fx));
    int iy = static_cast<int>(std::floor(fy));
    float tx = fx - static_cast<float>(ix);
    float ty = fy - static_cast<float>(iy);
    float ux = tx * tx * (3.0f - 2.0f * tx);
    float uy = ty * ty * (3.0f - 2.0f * ty);

    float n00 = tileHash(ix,     iy,     px, py, seed);
    float n10 = tileHash(ix + 1, iy,     px, py, seed);
    float n01 = tileHash(ix,     iy + 1, px, py, seed);
    float n11 = tileHash(ix + 1, iy + 1, px, py, seed);
    return lerpf(lerpf(n00, n10, ux), lerpf(n01, n11, ux), uy);
}

// 100% periodic multi-octave fBm (every octave doubles integer period -> exact wrap!)
float tileFbm(float u, float v, int basePx, int basePy, int octaves, uint32_t seed) {
    float sum = 0.0f;
    float amp = 0.5f;
    float norm = 0.0f;
    int px = basePx;
    int py = basePy;
    for (int i = 0; i < octaves; ++i) {
        sum += tileValueNoise(u, v, px, py, seed + static_cast<uint32_t>(i) * 1013u) * amp;
        norm += amp;
        amp *= 0.5f;
        px <<= 1;
        py <<= 1;
    }
    return sum / std::max(norm, 1e-5f);
}

// 100% periodic toroidal Voronoi returning F1, F2, cell hash, and local offset from cell center
struct VoronoiHit {
    float f1;
    float f2;
    float cellRand;
    float cellRand2;
    float dx;
    float dy;
};

VoronoiHit tileVoronoi(float u, float v, int cx, int cy, float jitter, uint32_t seed) {
    float fx = u * static_cast<float>(cx);
    float fy = v * static_cast<float>(cy);
    int ix = static_cast<int>(std::floor(fx));
    int iy = static_cast<int>(std::floor(fy));
    float lx = fx - static_cast<float>(ix);
    float ly = fy - static_cast<float>(iy);

    float best1 = 99.0f;
    float best2 = 99.0f;
    uint32_t bestHash = 0u;
    float bestDx = 0.0f;
    float bestDy = 0.0f;

    for (int oy = -1; oy <= 1; ++oy) {
        for (int ox = -1; ox <= 1; ++ox) {
            uint32_t h = tileHashU32(ix + ox, iy + oy, cx, cy, seed);
            float rx = static_cast<float>(h & 0xFFFu) * (1.0f / 4096.0f);
            float ry = static_cast<float>((h >> 12u) & 0xFFFu) * (1.0f / 4096.0f);
            float px = static_cast<float>(ox) + 0.5f + (rx - 0.5f) * jitter;
            float py = static_cast<float>(oy) + 0.5f + (ry - 0.5f) * jitter;
            float dx = px - lx;
            float dy = py - ly;
            float d2 = dx * dx + dy * dy;
            if (d2 < best1) {
                best2 = best1;
                best1 = d2;
                bestHash = h;
                bestDx = dx;
                bestDy = dy;
            } else if (d2 < best2) {
                best2 = d2;
            }
        }
    }

    VoronoiHit hit{};
    hit.f1 = std::sqrt(best1);
    hit.f2 = std::sqrt(best2);
    hit.cellRand = static_cast<float>(bestHash & 0xFFFFu) * (1.0f / 65536.0f);
    hit.cellRand2 = static_cast<float>((bestHash >> 16u) & 0xFFFFu) * (1.0f / 65536.0f);
    hit.dx = bestDx;
    hit.dy = bestDy;
    return hit;
}

struct BakeInput {
    int recipe;
    int subVariant;
    float bR, bG, bB;
    float sR, sG, sB;
    float roughness;
    float metallic;
    float bumpScale;
    float wear;
    float aoStrength;
    float weaveFreq;
    float anisotropy;
    uint32_t seed;
};

struct PixelSample {
    float r, g, b;
    float height;
    float roughness;
    float extraAo;
};

inline PixelSample evalMaterialPixel(float u, float v, const BakeInput& in) {
    PixelSample out{};
    out.r = in.bR;
    out.g = in.bG;
    out.b = in.bB;
    out.height = 0.5f;
    out.roughness = in.roughness;
    out.extraAo = 1.0f;

    const float wear = clamp01(in.wear);
    const float wf = std::max(in.weaveFreq, 0.5f);
    const uint32_t seed = in.seed;

    switch (in.recipe) {
        case RECIPE_MOSSY_GRASS_TURF: {
            // Dense multi-directional fine grass blades + organic clover/moss + dark soil cavities
            float macro = tileFbm(u, v, 6, 6, 3, seed + 11u);
            float soilPatch = smoothstepf(0.28f, 0.62f, macro);
            // 3 rotated periodic blade layers (integer lattice shears keep exact periodicity!)
            float b1 = tileValueNoise(fractf(u + v * 0.25f), v, 112, 24, seed + 23u);
            float b2 = tileValueNoise(u, fractf(v + u * 0.5f), 28, 116, seed + 47u);
            float b3 = tileValueNoise(fractf(u - v * 0.5f), fractf(v + u * 0.25f), 96, 32, seed + 71u);
            float blades = std::max(b1, std::max(b2 * 0.96f, b3 * 0.92f));
            float fineTip = tileValueNoise(u, v, 144, 144, seed + 97u);
            float bladeMask = smoothstepf(0.32f, 0.78f, blades * 0.78f + fineTip * 0.22f);

            // Rich natural olive/meadow/fresh green blade hues over deep humus soil cavities
            float dryHue = tileFbm(u, v, 10, 10, 2, seed + 131u);
            float sunlitTip = smoothstepf(0.55f, 0.94f, blades * 0.72f + fineTip * 0.28f);
            float gR = clamp01(lerpf(in.bR * 0.56f, in.bR * 1.44f + 0.10f * dryHue + 0.08f * sunlitTip, bladeMask));
            float gG = clamp01(lerpf(in.bG * 0.60f, in.bG * 1.48f + 0.11f * sunlitTip, bladeMask));
            float gB = clamp01(lerpf(in.bB * 0.50f, in.bB * 1.18f + 0.03f * sunlitTip, bladeMask));
            // Dark shadowed soil cavities show clearly between grass clumps
            float cover = clamp01(bladeMask * (0.34f + 0.66f * soilPatch) * (1.0f - wear * 0.35f));
            out.r = lerpf(in.sR * 0.44f, gR, cover);
            out.g = lerpf(in.sG * 0.44f, gG, cover);
            out.b = lerpf(in.sB * 0.40f, gB, cover);
            out.height = clamp01(0.12f + cover * 0.64f + blades * 0.24f);
            out.roughness = clamp01(lerpf(0.94f, 0.72f, bladeMask) + wear * 0.06f);
            out.extraAo = clamp01(0.48f + 0.52f * out.height);
            break;
        }

        case RECIPE_FOREST_FLOOR_LOAM: {
            // Rich damp dark humus + fine organic grit + scattered fallen leaf/twig flecks
            float baseSoil = tileFbm(u, v, 8, 8, 4, seed + 13u);
            float grit = tileFbm(u, v, 48, 48, 3, seed + 37u);
            VoronoiHit pebbles = tileVoronoi(u, v, 28, 28, 0.88f, seed + 61u);
            float tinyPebble = (1.0f - smoothstepf(0.14f, 0.26f, pebbles.f1)) * stepf(0.68f, pebbles.cellRand);
            // Organic fallen leaf / twig bits via elongated periodic noise
            float twigA = smoothstepf(0.72f, 0.88f, tileValueNoise(fractf(u + v * 0.5f), v, 96, 18, seed + 89u));
            float twigB = smoothstepf(0.74f, 0.90f, tileValueNoise(u, fractf(v - u * 0.5f), 20, 92, seed + 113u));
            float litter = clamp01((twigA + twigB) * 0.78f);

            float humus = clamp01(baseSoil * 0.60f + grit * 0.40f);
            out.r = lerpf(in.sR * 0.46f, in.bR * 1.28f, humus);
            out.g = lerpf(in.sG * 0.45f, in.bG * 1.24f, humus);
            out.b = lerpf(in.sB * 0.42f, in.bB * 1.18f, humus);
            // Warm russet dead-leaf / twig flecks
            out.r = clamp01(lerpf(out.r, in.bR * 1.56f + 0.14f, litter * 0.65f));
            out.g = clamp01(lerpf(out.g, in.bG * 1.32f + 0.08f, litter * 0.65f));
            out.b = clamp01(lerpf(out.b, in.bB * 0.94f + 0.02f, litter * 0.65f));
            // Occasional tiny light mineral stones
            out.r = lerpf(out.r, 0.54f, tinyPebble * 0.65f);
            out.g = lerpf(out.g, 0.51f, tinyPebble * 0.65f);
            out.b = lerpf(out.b, 0.47f, tinyPebble * 0.65f);

            out.height = clamp01(0.16f + humus * 0.54f + litter * 0.18f + tinyPebble * 0.22f);
            out.roughness = clamp01(in.roughness + (0.5f - grit) * 0.16f - tinyPebble * 0.14f);
            out.extraAo = clamp01(0.50f + 0.50f * out.height);
            break;
        }

        case RECIPE_RIVER_GRAVEL_PEBBLES: {
            // 3-scale overlapping rounded river stones + sandy dirt crevices (ZERO giant soccer balls!)
            float sand = tileFbm(u, v, 32, 32, 3, seed + 17u);
            float warpX = (tileFbm(u, v, 8, 8, 2, seed + 29u) - 0.5f) * 0.035f;
            float warpY = (tileFbm(u, v, 8, 8, 2, seed + 43u) - 0.5f) * 0.035f;
            float wu = fractf(u + warpX);
            float wv = fractf(v + warpY);

            VoronoiHit bigPeb = tileVoronoi(wu, wv, 14, 14, 0.88f, seed + 59u);
            VoronoiHit medPeb = tileVoronoi(fractf(wu + 0.37f), fractf(wv + 0.61f), 26, 26, 0.90f, seed + 83u);
            VoronoiHit smlPeb = tileVoronoi(fractf(wu + 0.19f), fractf(wv + 0.73f), 48, 48, 0.92f, seed + 109u);

            // Smooth rounded elliptical stone dome profiles (sqrt(1 - r^2))
            float rBig = bigPeb.f1 / lerpf(0.34f, 0.47f, bigPeb.cellRand2);
            float hBig = rBig < 1.0f ? std::sqrt(std::max(0.0f, 1.0f - rBig * rBig)) * (0.68f + 0.32f * bigPeb.cellRand) : 0.0f;

            float rMed = medPeb.f1 / lerpf(0.32f, 0.45f, medPeb.cellRand2);
            float hMed = rMed < 1.0f ? std::sqrt(std::max(0.0f, 1.0f - rMed * rMed)) * 0.62f : 0.0f;

            float rSml = smlPeb.f1 / 0.44f;
            float hSml = rSml < 1.0f ? std::sqrt(std::max(0.0f, 1.0f - rSml * rSml)) * 0.38f : 0.0f;

            // Natural per-pebble mineral color palette (warm tan, cool river slate, ochre, dark basalt)
            float stoneH = 0.0f;
            float sRand = sand;
            float sRand2 = 0.5f;
            bool isStone = false;
            if (hBig >= hMed && hBig >= hSml && hBig > 0.06f) {
                stoneH = hBig;
                sRand = bigPeb.cellRand;
                sRand2 = bigPeb.cellRand2;
                isStone = true;
            } else if (hMed >= hSml && hMed > 0.06f) {
                stoneH = hMed;
                sRand = medPeb.cellRand;
                sRand2 = medPeb.cellRand2;
                isStone = true;
            } else if (hSml > 0.06f) {
                stoneH = hSml;
                sRand = smlPeb.cellRand;
                sRand2 = smlPeb.cellRand2;
                isStone = true;
            }

            // Sandy dark dirt filling all gaps between pebbles
            float dirtR = in.sR * (0.72f + 0.38f * sand);
            float dirtG = in.sG * (0.70f + 0.38f * sand);
            float dirtB = in.sB * (0.66f + 0.36f * sand);

            if (isStone) {
                float microGrain = tileValueNoise(u, v, 96, 96, seed + 137u);
                float tone = 0.62f + 0.56f * sRand;
                float warmShift = (sRand2 - 0.5f) * 0.24f;
                float pR = clamp01((in.bR * tone + warmShift) * (0.90f + 0.18f * microGrain));
                float pG = clamp01((in.bG * tone + warmShift * 0.55f) * (0.90f + 0.18f * microGrain));
                float pB = clamp01((in.bB * tone - warmShift * 0.50f) * (0.90f + 0.18f * microGrain));
                float blend = smoothstepf(0.06f, 0.22f, stoneH);
                out.r = lerpf(dirtR, pR, blend);
                out.g = lerpf(dirtG, pG, blend);
                out.b = lerpf(dirtB, pB, blend);
                out.height = clamp01(0.10f + stoneH * 0.85f + microGrain * 0.05f);
                out.roughness = clamp01(lerpf(0.88f, in.roughness * (0.75f + 0.35f * sRand2), blend));
                out.extraAo = clamp01(0.40f + 0.60f * smoothstepf(0.05f, 0.55f, stoneH));
            } else {
                out.r = dirtR * 0.78f;
                out.g = dirtG * 0.76f;
                out.b = dirtB * 0.74f;
                out.height = clamp01(0.06f + sand * 0.12f);
                out.roughness = 0.94f;
                out.extraAo = 0.42f;
            }
            break;
        }

        case RECIPE_ROCKY_MOUNTAIN_GROUND: {
            // Layered sedimentary strata + angular fractures + mossy/dusty crevices + fine granite speckle
            float warp = (tileFbm(u, v, 6, 6, 3, seed + 19u) - 0.5f) * 0.18f;
            float strata = tileFbm(fractf(u + warp), fractf(v + warp * 0.5f), 6, 18, 4, seed + 41u);
            VoronoiHit rock = tileVoronoi(fractf(u + warp * 0.4f), fractf(v + warp * 0.4f), 10, 10, 0.85f, seed + 67u);
            float fracture = 1.0f - smoothstepf(0.02f, 0.09f, rock.f2 - rock.f1);
            float speckle = tileValueNoise(u, v, 128, 128, seed + 97u);
            float dust = tileFbm(u, v, 16, 16, 3, seed + 127u);

            float h = clamp01(strata * 0.68f + (1.0f - fracture) * 0.24f + speckle * 0.08f);
            float faceTone = 0.78f + 0.34f * rock.cellRand;
            out.r = clamp01(lerpf(in.sR, in.bR * faceTone, h) * (0.88f + 0.24f * speckle));
            out.g = clamp01(lerpf(in.sG, in.bG * faceTone, h) * (0.88f + 0.24f * speckle));
            out.b = clamp01(lerpf(in.sB, in.bB * faceTone, h) * (0.88f + 0.24f * speckle));
            // Moss / mountain dust settled into crevices
            float crevice = clamp01(fracture * 0.85f + wear * (1.0f - h) * 0.55f);
            out.r = lerpf(out.r, in.sR * 0.65f, crevice * 0.72f);
            out.g = lerpf(out.g, lerpf(in.sG * 0.68f, 0.26f, wear * dust), crevice * 0.72f);
            out.b = lerpf(out.b, in.sB * 0.60f, crevice * 0.72f);

            out.height = clamp01(h * (1.0f - fracture * 0.55f));
            out.roughness = clamp01(in.roughness + (fracture * 0.14f) + (0.5f - speckle) * 0.08f);
            out.extraAo = clamp01(0.45f + 0.55f * (1.0f - fracture * 0.75f));
            break;
        }

        case RECIPE_RIPPLED_DESERT_SAND: {
            // Wind-blown asymmetric periodic sand ripples + sparkling fine micro-grains
            float warp = (tileFbm(u, v, 4, 4, 3, seed + 23u) - 0.5f) * 1.45f;
            float phase = v * kTwoPi * 10.0f + std::sin(u * kTwoPi * 2.0f) * 0.65f + warp;
            // Asymmetric dune profile (steeper leeward slope, gentler windward slope)
            float ripple = 0.5f + 0.5f * std::sin(phase + 0.32f * std::sin(phase));
            float grain = tileValueNoise(u, v, 160, 160, seed + 79u);
            float sparkle = smoothstepf(0.92f, 0.99f, tileValueNoise(u, v, 224, 224, seed + 151u));
            float shade = clamp01(ripple * 0.82f + grain * 0.18f);

            out.r = lerpf(in.sR, in.bR, shade);
            out.g = lerpf(in.sG, in.bG, shade);
            out.b = lerpf(in.sB, in.bB, shade);
            out.height = clamp01(ripple * 0.86f + grain * 0.14f);
            out.roughness = clamp01(in.roughness - sparkle * 0.34f + (1.0f - ripple) * 0.08f);
            out.extraAo = clamp01(0.76f + 0.24f * ripple);
            break;
        }

        case RECIPE_FRESH_POWDER_SNOW: {
            // Soft wind-drifted snow mounds + subtle cool-blue shadow troughs + ice crystal sparkle
            float drift = tileFbm(u, v, 4, 4, 4, seed + 31u);
            float micro = tileValueNoise(u, v, 144, 144, seed + 73u);
            float glint = smoothstepf(0.93f, 0.995f, tileValueNoise(u, v, 224, 224, seed + 139u));
            out.r = lerpf(in.sR, in.bR, drift);
            out.g = lerpf(in.sG, in.bG, drift);
            out.b = lerpf(in.sB, in.bB, drift);
            out.height = clamp01(drift * 0.88f + micro * 0.12f);
            out.roughness = clamp01(in.roughness - glint * 0.42f + (0.5f - micro) * 0.08f);
            out.extraAo = clamp01(0.80f + 0.20f * drift);
            break;
        }

        case RECIPE_WET_DARK_MUD: {
            // Damp earthy mud ridges contrasted with mirror-smooth puddles in basins
            float terrain = tileFbm(u, v, 6, 6, 4, seed + 19u);
            float grit = tileFbm(u, v, 40, 40, 3, seed + 53u);
            float rawH = terrain * 0.78f + grit * 0.22f;
            float puddleLevel = 0.42f + wear * 0.12f;
            float isPuddle = 1.0f - smoothstepf(puddleLevel - 0.04f, puddleLevel + 0.05f, rawH);

            float mudTone = clamp01(terrain * 0.65f + grit * 0.35f);
            out.r = lerpf(in.sR, in.bR, mudTone);
            out.g = lerpf(in.sG, in.bG, mudTone);
            out.b = lerpf(in.sB, in.bB, mudTone);
            // Puddles darken the mud significantly and flatten the height
            out.r = lerpf(out.r, in.sR * 0.52f, isPuddle);
            out.g = lerpf(out.g, in.sG * 0.52f, isPuddle);
            out.b = lerpf(out.b, in.sB * 0.55f, isPuddle);
            out.height = lerpf(rawH, puddleLevel - 0.02f, isPuddle);
            out.roughness = clamp01(lerpf(0.78f, 0.10f, isPuddle));
            out.extraAo = clamp01(lerpf(0.60f + 0.40f * rawH, 0.88f, isPuddle));
            break;
        }

        case RECIPE_CRACKED_DRY_EARTH: {
            // Irregular mudflat shrinkage cracks with curled beveled edges & baked clay dust
            float warpX = (tileFbm(u, v, 6, 6, 2, seed + 17u) - 0.5f) * 0.055f;
            float warpY = (tileFbm(u, v, 6, 6, 2, seed + 37u) - 0.5f) * 0.055f;
            VoronoiHit cell = tileVoronoi(fractf(u + warpX), fractf(v + warpY), 8, 8, 0.88f, seed + 71u);
            float edgeDist = cell.f2 - cell.f1;
            float crackMask = 1.0f - smoothstepf(0.025f, 0.085f, edgeDist);
            // Subtle curled-up edge lip next to each crack
            float curlLip = smoothstepf(0.06f, 0.14f, edgeDist) * (1.0f - smoothstepf(0.14f, 0.32f, edgeDist)) * 0.18f;
            float clayGrit = tileFbm(u, v, 36, 36, 3, seed + 101u);

            float plateTone = 0.86f + 0.24f * cell.cellRand;
            out.r = lerpf(in.bR * plateTone * (0.90f + 0.18f * clayGrit), in.sR * 0.58f, crackMask);
            out.g = lerpf(in.bG * plateTone * (0.90f + 0.18f * clayGrit), in.sG * 0.56f, crackMask);
            out.b = lerpf(in.bB * plateTone * (0.90f + 0.18f * clayGrit), in.sB * 0.54f, crackMask);
            out.height = clamp01((1.0f - crackMask) * (0.64f + curlLip + clayGrit * 0.18f));
            out.roughness = clamp01(in.roughness + crackMask * 0.10f);
            out.extraAo = clamp01(lerpf(0.95f, 0.28f, crackMask));
            break;
        }

        case RECIPE_FINE_WOVEN_CLOTH: {
            // Crisp high-frequency warp/weft woven cotton or windowpane linen (84..120 threads/tile)
            float threads = (in.subVariant == 1) ? 88.0f : 104.0f; // 1 = windowpane linen
            float gx = u * threads;
            float gy = v * threads;
            float fx = fractf(gx);
            float fy = fractf(gy);
            int ix = static_cast<int>(std::floor(gx));
            int iy = static_cast<int>(std::floor(gy));
            bool warpOver = ((ix + iy) & 1) == 0;

            float warpProfile = std::sin(fx * kPi);
            float weftProfile = std::sin(fy * kPi);
            float alongWarp = 0.55f + 0.45f * std::sin(fy * kPi);
            float alongWeft = 0.55f + 0.45f * std::sin(fx * kPi);
            float weaveH = warpOver ? (warpProfile * alongWarp) : (weftProfile * alongWeft);
            float slub = tileValueNoise(u, v, 16, 96, seed + 29u) * 0.5f + tileValueNoise(u, v, 96, 16, seed + 53u) * 0.5f;

            float r = lerpf(in.sR, in.bR, 0.62f + 0.38f * weaveH) * (0.92f + 0.14f * slub);
            float g = lerpf(in.sG, in.bG, 0.62f + 0.38f * weaveH) * (0.92f + 0.14f * slub);
            float b = lerpf(in.sB, in.bB, 0.62f + 0.38f * weaveH) * (0.92f + 0.14f * slub);

            if (in.subVariant == 1) {
                // Delicate windowpane linen check lines (6 checks/tile)
                float wx = fractf(u * 6.0f);
                float wy = fractf(v * 6.0f);
                float lineX = 1.0f - smoothstepf(0.015f, 0.032f, std::fabs(wx - 0.5f));
                float lineY = 1.0f - smoothstepf(0.015f, 0.032f, std::fabs(wy - 0.5f));
                float checkLine = clamp01(lineX + lineY);
                r = lerpf(r, in.sR * 0.80f, checkLine * 0.55f);
                g = lerpf(g, in.sG * 0.80f, checkLine * 0.55f);
                b = lerpf(b, in.sB * 0.80f, checkLine * 0.55f);
            }

            out.r = clamp01(r);
            out.g = clamp01(g);
            out.b = clamp01(b);
            out.height = clamp01(0.22f + weaveH * 0.66f + slub * 0.12f);
            out.roughness = clamp01(in.roughness + (1.0f - weaveH) * 0.10f);
            out.extraAo = clamp01(0.72f + 0.28f * weaveH);
            break;
        }

        case RECIPE_DENIM_TWILL: {
            // Authentic fine 3x1 diagonal twill weave (112 threads/tile) + indigo slub streaks
            const float threads = 112.0f;
            float gx = u * threads;
            float gy = v * threads;
            int ix = static_cast<int>(std::floor(gx));
            int iy = static_cast<int>(std::floor(gy));
            int diagPhase = (ix + iy) & 3;
            bool isIndigoWarp = (diagPhase != 0); // 3x1 classic denim twill
            float fx = fractf(gx);
            float fy = fractf(gy);
            float threadProfile = isIndigoWarp ? std::sin(fx * kPi) : std::sin(fy * kPi);
            float slub = tileValueNoise(u, v, 96, 12, seed + 41u);
            float vintageFade = tileFbm(u, v, 6, 6, 3, seed + 83u);

            float fadeAmt = wear * 0.55f * vintageFade;
            float warpR = lerpf(in.bR, in.sR, fadeAmt);
            float warpG = lerpf(in.bG, in.sG, fadeAmt);
            float warpB = lerpf(in.bB, in.sB, fadeAmt);
            // Undyed light weft peeks through every 4th diagonal rib
            float weftR = lerpf(in.sR, 0.84f, 0.45f);
            float weftG = lerpf(in.sG, 0.85f, 0.45f);
            float weftB = lerpf(in.sB, 0.88f, 0.45f);

            float mixW = isIndigoWarp ? 0.88f : 0.34f;
            out.r = clamp01(lerpf(weftR, warpR, mixW) * (0.86f + 0.22f * threadProfile + 0.08f * slub));
            out.g = clamp01(lerpf(weftG, warpG, mixW) * (0.86f + 0.22f * threadProfile + 0.08f * slub));
            out.b = clamp01(lerpf(weftB, warpB, mixW) * (0.86f + 0.22f * threadProfile + 0.08f * slub));
            out.height = clamp01(0.28f + threadProfile * 0.56f + slub * 0.16f);
            out.roughness = clamp01(in.roughness + (1.0f - threadProfile) * 0.08f);
            out.extraAo = clamp01(0.76f + 0.24f * threadProfile);
            break;
        }

        case RECIPE_SILK_SATIN: {
            // Ultra-smooth lustrous satin with microscopic high-freq sheen (ZERO burlap lines!)
            float microWeave = 0.5f + 0.5f * std::sin(u * kTwoPi * 160.0f) * std::sin(v * kTwoPi * 160.0f);
            float sheenWave = tileFbm(u, v, 4, 12, 2, seed + 61u);
            float luster = 0.88f + 0.16f * sheenWave + 0.04f * microWeave;
            out.r = clamp01(lerpf(in.sR, in.bR, 0.65f + 0.35f * sheenWave) * luster);
            out.g = clamp01(lerpf(in.sG, in.bG, 0.65f + 0.35f * sheenWave) * luster);
            out.b = clamp01(lerpf(in.sB, in.bB, 0.65f + 0.35f * sheenWave) * luster);
            // Very subtle silk height so normals stay silky-smooth and specular glides cleanly
            out.height = clamp01(0.46f + microWeave * 0.08f + sheenWave * 0.08f);
            out.roughness = clamp01(in.roughness + (0.5f - sheenWave) * 0.06f);
            out.extraAo = 0.96f;
            break;
        }

        case RECIPE_VELVET_SUEDE_WOOL: {
            // Plush fine micro-nap fibrous grain (Velvet / Suede / Soft Wool / Boucle)
            float macroNap = tileFbm(u, v, 8, 8, 3, seed + 29u);
            float fineFibers = tileFbm(u, v, 64, 64, 3, seed + 71u);
            float tuft = (in.subVariant == 1) // Boucle / Wool
                ? tileValueNoise(u, v, 48, 48, seed + 109u)
                : tileValueNoise(u, v, 144, 144, seed + 109u);
            float m = clamp01(macroNap * 0.45f + fineFibers * 0.35f + tuft * 0.20f);
            out.r = lerpf(in.sR, in.bR, m);
            out.g = lerpf(in.sG, in.bG, m);
            out.b = lerpf(in.sB, in.bB, m);
            out.height = clamp01(0.24f + fineFibers * 0.44f + tuft * 0.32f);
            out.roughness = clamp01(in.roughness + (0.5f - fineFibers) * 0.08f);
            out.extraAo = clamp01(0.74f + 0.26f * out.height);
            break;
        }

        case RECIPE_FINE_PEBBLE_LEATHER: {
            // Authentic fine micro-pebble hide grain (72..88 micro-cells/tile, ZERO giant cobblestones!)
            const int cells = (in.subVariant == 1) ? 68 : 84; // 0 = smooth saddle, 1 = worn espresso
            float warpX = (tileFbm(u, v, 8, 8, 2, seed + 19u) - 0.5f) * 0.012f;
            float warpY = (tileFbm(u, v, 8, 8, 2, seed + 37u) - 0.5f) * 0.012f;
            VoronoiHit grain = tileVoronoi(fractf(u + warpX), fractf(v + warpY), cells, cells, 0.86f, seed + 67u);
            float poreGroove = smoothstepf(0.03f, 0.16f, grain.f2 - grain.f1);
            float softCrease = tileFbm(u, v, 6, 12, 3, seed + 107u);
            float hidePatina = tileFbm(u, v, 5, 5, 3, seed + 139u);

            float tone = clamp01(0.68f + 0.24f * poreGroove + 0.14f * hidePatina - wear * (1.0f - hidePatina) * 0.32f);
            out.r = clamp01(lerpf(in.sR, in.bR, tone));
            out.g = clamp01(lerpf(in.sG, in.bG, tone));
            out.b = clamp01(lerpf(in.sB, in.bB, tone));
            // Gentle leather micro-pebble height (keeps specular satin-smooth like real saddle leather!)
            out.height = clamp01(0.35f + poreGroove * 0.34f + softCrease * 0.22f);
            out.roughness = clamp01(in.roughness + (1.0f - poreGroove) * 0.12f + wear * (1.0f - hidePatina) * 0.14f);
            out.extraAo = clamp01(0.78f + 0.22f * poreGroove);
            break;
        }

        case RECIPE_PLAID_TARTAN: {
            // Crisp authentic Scottish tartan plaid layered over fine 96-thread twill weave
            const float reps = 4.0f;
            float pu = fractf(u * reps);
            float pv = fractf(v * reps);
            float wideU = 1.0f - smoothstepf(0.14f, 0.16f, std::fabs(pu - 0.5f));
            float wideV = 1.0f - smoothstepf(0.14f, 0.16f, std::fabs(pv - 0.5f));
            float thinU = 1.0f - smoothstepf(0.022f, 0.032f, std::fabs(pu - 0.18f));
            float thinV = 1.0f - smoothstepf(0.022f, 0.032f, std::fabs(pv - 0.18f));

            // Fine 96-thread twill texture
            float tw = 0.5f + 0.5f * std::sin((u + v) * kTwoPi * 96.0f);
            float weave = 0.86f + 0.20f * tw;

            float bandMix = clamp01(wideU * 0.52f + wideV * 0.52f);
            float accentMix = clamp01((thinU + thinV) * 0.72f);

            float r = lerpf(in.bR, in.sR, bandMix);
            float g = lerpf(in.bG, in.sG, bandMix);
            float b = lerpf(in.bB, in.sB, bandMix);
            // Crisp golden-cream pin-stripe accent
            r = lerpf(r, 0.86f, accentMix * 0.65f);
            g = lerpf(g, 0.74f, accentMix * 0.65f);
            b = lerpf(b, 0.36f, accentMix * 0.65f);

            out.r = clamp01(r * weave);
            out.g = clamp01(g * weave);
            out.b = clamp01(b * weave);
            out.height = clamp01(0.32f + tw * 0.52f + accentMix * 0.12f);
            out.roughness = clamp01(in.roughness + (1.0f - tw) * 0.08f);
            out.extraAo = clamp01(0.78f + 0.22f * tw);
            break;
        }

        case RECIPE_WAFFLE_KNIT: {
            // Structured waffle knit pockets with soft yarn twist micro-detail
            const float cells = 24.0f;
            float fx = fractf(u * cells);
            float fy = fractf(v * cells);
            float dx = std::fabs(fx - 0.5f) * 2.0f;
            float dy = std::fabs(fy - 0.5f) * 2.0f;
            float rib = smoothstepf(0.46f, 0.90f, std::max(dx, dy));
            float yarn = 0.5f + 0.5f * std::sin((u - v) * kTwoPi * 96.0f);
            float fuzz = tileValueNoise(u, v, 96, 96, seed + 43u);
            float h = clamp01(0.18f + rib * 0.62f + yarn * 0.14f + fuzz * 0.06f);
            out.r = lerpf(in.sR, in.bR, h);
            out.g = lerpf(in.sG, in.bG, h);
            out.b = lerpf(in.sB, in.bB, h);
            out.height = h;
            out.roughness = clamp01(in.roughness + (1.0f - rib) * 0.10f);
            out.extraAo = clamp01(0.55f + 0.45f * rib);
            break;
        }

        case RECIPE_RAW_BURLAP: {
            // Coarse open jute basket-weave fibers with natural straw color variation
            const float threads = 38.0f;
            float gx = u * threads;
            float gy = v * threads;
            int ix = static_cast<int>(std::floor(gx));
            int iy = static_cast<int>(std::floor(gy));
            float fx = fractf(gx);
            float fy = fractf(gy);
            bool horiz = ((ix + iy) & 1) == 0;
            float strandX = std::sin(fx * kPi);
            float strandY = std::sin(fy * kPi);
            float fiber = horiz ? (strandY * (0.45f + 0.55f * strandX)) : (strandX * (0.45f + 0.55f * strandY));
            float straw = tileValueNoise(u, v, 38, 38, seed + 61u);
            float fuzz = tileValueNoise(u, v, 128, 128, seed + 97u);

            out.r = lerpf(in.sR * 0.72f, in.bR * (0.86f + 0.26f * straw), fiber * 0.85f + fuzz * 0.15f);
            out.g = lerpf(in.sG * 0.70f, in.bG * (0.86f + 0.26f * straw), fiber * 0.85f + fuzz * 0.15f);
            out.b = lerpf(in.sB * 0.66f, in.bB * (0.84f + 0.24f * straw), fiber * 0.85f + fuzz * 0.15f);
            out.height = clamp01(0.10f + fiber * 0.76f + fuzz * 0.14f);
            out.roughness = clamp01(in.roughness + (1.0f - fiber) * 0.08f);
            out.extraAo = clamp01(0.46f + 0.54f * fiber);
            break;
        }

        case RECIPE_BRICK_BLOCK: {
            // Running-bond bricks / cinder blocks with recessed sandy mortar & per-brick variation
            const int cols = (in.subVariant == 1) ? 4 : 6;
            const int rows = (in.subVariant == 1) ? 8 : 12;
            float ry = v * static_cast<float>(rows);
            int rowIdx = static_cast<int>(std::floor(ry));
            float rowOffset = (rowIdx & 1) ? 0.5f : 0.0f;
            float rx = u * static_cast<float>(cols) + rowOffset;
            int colIdx = static_cast<int>(std::floor(rx));
            float fx = fractf(rx);
            float fy = fractf(ry);

            float chip = (tileFbm(u, v, 32, 32, 2, seed + 17u) - 0.5f) * 0.032f;
            float mX = smoothstepf(0.038f, 0.085f, fx + chip) * smoothstepf(0.038f, 0.085f, 1.0f - fx - chip);
            float mY = smoothstepf(0.065f, 0.135f, fy + chip) * smoothstepf(0.065f, 0.135f, 1.0f - fy - chip);
            float brickMask = mX * mY;

            float brickId = tileHash(colIdx, rowIdx, cols, rows, seed + 43u);
            float surfacePores = tileFbm(u, v, 32, 32, 3, seed + 79u);
            float grime = tileFbm(u, v, 8, 8, 3, seed + 113u);

            float bTone = 0.78f + 0.42f * brickId;
            float bR = clamp01(in.bR * bTone * (0.86f + 0.26f * surfacePores));
            float bG = clamp01(in.bG * bTone * (0.86f + 0.26f * surfacePores));
            float bB = clamp01(in.bB * bTone * (0.86f + 0.26f * surfacePores));
            float mortR = in.sR * (0.86f + 0.24f * surfacePores);
            float mortG = in.sG * (0.86f + 0.24f * surfacePores);
            float mortB = in.sB * (0.86f + 0.24f * surfacePores);

            out.r = lerpf(mortR, bR, brickMask);
            out.g = lerpf(mortG, bG, brickMask);
            out.b = lerpf(mortB, bB, brickMask);
            // Weathering soot/moss
            out.r = lerpf(out.r, in.sR * 0.55f, wear * grime * 0.48f);
            out.g = lerpf(out.g, in.sG * 0.56f, wear * grime * 0.48f);
            out.b = lerpf(out.b, in.sB * 0.52f, wear * grime * 0.48f);

            out.height = clamp01(0.14f + brickMask * (0.64f + 0.22f * surfacePores));
            out.roughness = clamp01(lerpf(0.94f, in.roughness + (0.5f - surfacePores) * 0.12f, brickMask));
            out.extraAo = clamp01(lerpf(0.44f, 0.96f, brickMask));
            break;
        }

        case RECIPE_HERRINGBONE_COBBLE: {
            // Interlocking pavers or multi-tone rounded street cobblestones
            float grit = tileFbm(u, v, 36, 36, 3, seed + 29u);
            if (in.subVariant == 1) {
                // Cobblestone street: slightly irregular rounded pavers in coursed rows
                const int cols = 10;
                const int rows = 10;
                VoronoiHit cob = tileVoronoi(u, v, cols, rows, 0.52f, seed + 53u);
                float edge = smoothstepf(0.055f, 0.14f, cob.f2 - cob.f1);
                float tone = 0.72f + 0.46f * cob.cellRand;
                out.r = lerpf(in.sR * 0.72f, in.bR * tone * (0.88f + 0.22f * grit), edge);
                out.g = lerpf(in.sG * 0.72f, in.bG * tone * (0.88f + 0.22f * grit), edge);
                out.b = lerpf(in.sB * 0.68f, in.bB * tone * (0.88f + 0.22f * grit), edge);
                out.height = clamp01(0.12f + edge * (0.70f + 0.18f * grit));
                out.roughness = clamp01(lerpf(0.94f, in.roughness, edge));
                out.extraAo = clamp01(lerpf(0.38f, 0.95f, edge));
            } else {
                // Herringbone brick pavers
                const int n = 8;
                float gx = u * static_cast<float>(n);
                float gy = v * static_cast<float>(n);
                int ix = static_cast<int>(std::floor(gx));
                int iy = static_cast<int>(std::floor(gy));
                float fx = fractf(gx);
                float fy = fractf(gy);
                bool vertical = ((ix + iy) & 1) == 0;
                float lx = vertical ? fx : fy;
                float ly = vertical ? fractf(gy * 0.5f) : fractf(gx * 0.5f);
                float joint = smoothstepf(0.05f, 0.11f, lx) * smoothstepf(0.05f, 0.11f, 1.0f - lx)
                            * smoothstepf(0.04f, 0.09f, ly) * smoothstepf(0.04f, 0.09f, 1.0f - ly);
                float idTone = 0.80f + 0.36f * tileHash(ix, iy, n, n, seed + 71u);
                out.r = lerpf(in.sR * 0.76f, in.bR * idTone * (0.88f + 0.20f * grit), joint);
                out.g = lerpf(in.sG * 0.76f, in.bG * idTone * (0.88f + 0.20f * grit), joint);
                out.b = lerpf(in.sB * 0.74f, in.bB * idTone * (0.88f + 0.20f * grit), joint);
                out.height = clamp01(0.15f + joint * (0.68f + 0.17f * grit));
                out.roughness = clamp01(lerpf(0.92f, in.roughness, joint));
                out.extraAo = clamp01(lerpf(0.45f, 0.96f, joint));
            }
            break;
        }

        case RECIPE_CONCRETE_PLASTER: {
            // Architectural concrete / stucco / cracked sidewalk / exposed aggregate
            float macro = tileFbm(u, v, 6, 6, 4, seed + 17u);
            float mid = tileFbm(u, v, 24, 24, 3, seed + 47u);
            float pores = tileValueNoise(u, v, 112, 112, seed + 89u);
            float mixN = clamp01(macro * 0.52f + mid * 0.32f + pores * 0.16f);

            out.r = lerpf(in.sR, in.bR, mixN);
            out.g = lerpf(in.sG, in.bG, mixN);
            out.b = lerpf(in.sB, in.bB, mixN);

            float h = clamp01(0.32f + mixN * 0.52f);
            if (in.subVariant == 1) {
                // Cracked sidewalk concrete: subtle expansion joints + Voronoi hairline crack
                VoronoiHit cr = tileVoronoi(u, v, 5, 5, 0.85f, seed + 131u);
                float crack = 1.0f - smoothstepf(0.012f, 0.038f, cr.f2 - cr.f1);
                out.r *= (1.0f - crack * 0.45f);
                out.g *= (1.0f - crack * 0.45f);
                out.b *= (1.0f - crack * 0.45f);
                h *= (1.0f - crack * 0.65f);
                out.extraAo = clamp01(1.0f - crack * 0.55f);
            } else {
                out.extraAo = clamp01(0.72f + 0.28f * mixN);
            }
            out.height = h;
            out.roughness = clamp01(in.roughness + (0.5f - pores) * 0.12f + wear * (1.0f - macro) * 0.12f);
            break;
        }

        case RECIPE_ASPHALT_BITUMEN: {
            // Fine dark stone aggregate speckle + tar binder + optional hairline cracks
            float macro = tileFbm(u, v, 8, 8, 3, seed + 23u);
            float agg1 = tileValueNoise(u, v, 96, 96, seed + 59u);
            float agg2 = tileValueNoise(u, v, 176, 176, seed + 101u);
            float grit = agg1 * 0.58f + agg2 * 0.42f;
            float whiteFleck = smoothstepf(0.84f, 0.96f, agg2) * 0.22f;

            out.r = clamp01(lerpf(in.sR, in.bR, grit * 0.65f + macro * 0.35f) + whiteFleck);
            out.g = clamp01(lerpf(in.sG, in.bG, grit * 0.65f + macro * 0.35f) + whiteFleck);
            out.b = clamp01(lerpf(in.sB, in.bB, grit * 0.65f + macro * 0.35f) + whiteFleck);
            float h = clamp01(0.24f + grit * 0.60f + macro * 0.16f);

            if (in.subVariant == 1) {
                VoronoiHit cr = tileVoronoi(u, v, 6, 6, 0.88f, seed + 149u);
                float tarCrack = 1.0f - smoothstepf(0.015f, 0.048f, cr.f2 - cr.f1);
                out.r *= (1.0f - tarCrack * 0.62f);
                out.g *= (1.0f - tarCrack * 0.62f);
                out.b *= (1.0f - tarCrack * 0.62f);
                h *= (1.0f - tarCrack * 0.65f);
                out.extraAo = clamp01(1.0f - tarCrack * 0.60f);
            } else {
                out.extraAo = clamp01(0.68f + 0.32f * grit);
            }
            out.height = h;
            out.roughness = clamp01(in.roughness - macro * 0.12f + (0.5f - grit) * 0.10f);
            break;
        }

        case RECIPE_MARBLE_VEIN: {
            // Polished stone with delicate domain-warped mineral veins
            float warp1 = tileFbm(u, v, 4, 4, 4, seed + 29u);
            float warp2 = tileFbm(u, v, 10, 10, 3, seed + 67u);
            float phase = (u * 2.0f + v * 1.0f) * kTwoPi + warp1 * 5.2f + warp2 * 1.8f;
            float primaryVein = std::pow(1.0f - std::fabs(std::sin(phase)), 9.0f);
            float fineVein = std::pow(1.0f - std::fabs(std::sin(phase * 2.0f + warp2 * 3.0f)), 14.0f) * 0.55f;
            float vein = clamp01(primaryVein + fineVein);
            float cloud = tileFbm(u, v, 6, 6, 3, seed + 109u);

            float r = lerpf(in.bR * 0.94f, in.bR * 1.04f, cloud);
            float g = lerpf(in.bG * 0.94f, in.bG * 1.04f, cloud);
            float b = lerpf(in.bB * 0.94f, in.bB * 1.04f, cloud);
            out.r = clamp01(lerpf(r, in.sR, vein * 0.85f));
            out.g = clamp01(lerpf(g, in.sG, vein * 0.85f));
            out.b = clamp01(lerpf(b, in.sB, vein * 0.85f));
            out.height = clamp01(0.84f - vein * 0.24f + cloud * 0.08f);
            out.roughness = clamp01(in.roughness + vein * 0.14f);
            out.extraAo = clamp01(0.92f - vein * 0.12f);
            break;
        }

        case RECIPE_GRANITE_SLATE_STONE: {
            // Speckled granite, layered dark slate, mossy ruin stone, or rough limestone
            if (in.subVariant == 1) {
                // Layered dark slate: horizontal cleavage ledges
                float warp = (tileFbm(u, v, 6, 6, 3, seed + 19u) - 0.5f) * 0.10f;
                float layers = tileFbm(u, fractf(v + warp), 6, 24, 4, seed + 53u);
                float fine = tileValueNoise(u, v, 96, 96, seed + 97u);
                out.r = lerpf(in.sR, in.bR, layers * 0.82f + fine * 0.18f);
                out.g = lerpf(in.sG, in.bG, layers * 0.82f + fine * 0.18f);
                out.b = lerpf(in.sB, in.bB, layers * 0.82f + fine * 0.18f);
                out.height = clamp01(0.20f + layers * 0.68f + fine * 0.12f);
                out.roughness = clamp01(in.roughness + (0.5f - layers) * 0.14f);
                out.extraAo = clamp01(0.60f + 0.40f * layers);
            } else {
                // Speckled granite / limestone / mossy ruin stone
                float macro = tileFbm(u, v, 8, 8, 4, seed + 23u);
                float speck1 = tileValueNoise(u, v, 80, 80, seed + 61u);
                float speck2 = tileValueNoise(u, v, 144, 144, seed + 107u);
                float crystal = clamp01(speck1 * 0.55f + speck2 * 0.45f);
                out.r = lerpf(in.sR, in.bR, clamp01(macro * 0.50f + crystal * 0.50f));
                out.g = lerpf(in.sG, in.bG, clamp01(macro * 0.50f + crystal * 0.50f));
                out.b = lerpf(in.sB, in.bB, clamp01(macro * 0.50f + crystal * 0.50f));
                if (in.subVariant == 2) {
                    // Mossy ruin stone: green moss cushions in low cavities
                    float moss = smoothstepf(0.45f, 0.78f, tileFbm(u, v, 10, 10, 3, seed + 157u)) * (1.0f - macro * 0.5f);
                    out.r = lerpf(out.r, 0.18f, moss * 0.75f);
                    out.g = lerpf(out.g, 0.34f, moss * 0.75f);
                    out.b = lerpf(out.b, 0.14f, moss * 0.75f);
                }
                out.height = clamp01(0.22f + macro * 0.52f + crystal * 0.26f);
                out.roughness = clamp01(in.roughness + (0.5f - speck2) * 0.16f);
                out.extraAo = clamp01(0.66f + 0.34f * macro);
            }
            break;
        }

        case RECIPE_WOOD_PLANK_PARQUET: {
            // Realistic staggered wood planks or parquet strips with heartwood rings & plank seams
            const int planksY = (in.subVariant == 1) ? 8 : 6;
            const int planksX = (in.subVariant == 1) ? 4 : 2;
            float py = v * static_cast<float>(planksY);
            int row = static_cast<int>(std::floor(py));
            float px = u * static_cast<float>(planksX) + static_cast<float>(row % 3) * 0.3333f;
            int col = static_cast<int>(std::floor(px));
            float fx = fractf(px);
            float fy = fractf(py);

            float seamX = smoothstepf(0.010f, 0.025f, fx) * smoothstepf(0.010f, 0.025f, 1.0f - fx);
            float seamY = smoothstepf(0.024f, 0.055f, fy) * smoothstepf(0.024f, 0.055f, 1.0f - fy);
            float plankMask = seamX * seamY;

            float plankSeed = tileHash(col, row, planksX, planksY, seed + 31u);
            // Elongated periodic annual growth rings + wood fiber pores
            float ringWarp = tileFbm(u, v, 4, 16, 3, seed + 67u) * 3.6f;
            float rings = 0.5f + 0.5f * std::sin((v * 14.0f + plankSeed * 6.0f + ringWarp) * kTwoPi * 0.35f);
            float pores = tileValueNoise(u, v, 16, 128, seed + 109u);
            float grain = clamp01(rings * 0.72f + pores * 0.28f);

            float pTone = 0.82f + 0.34f * plankSeed;
            float wR = lerpf(in.sR, in.bR, grain) * pTone;
            float wG = lerpf(in.sG, in.bG, grain) * pTone;
            float wB = lerpf(in.sB, in.bB, grain) * pTone;
            out.r = clamp01(lerpf(in.sR * 0.32f, wR, plankMask));
            out.g = clamp01(lerpf(in.sG * 0.32f, wG, plankMask));
            out.b = clamp01(lerpf(in.sB * 0.30f, wB, plankMask));
            out.height = clamp01(0.10f + plankMask * (0.58f + grain * 0.32f));
            out.roughness = clamp01(in.roughness + (1.0f - grain) * 0.14f + (1.0f - plankMask) * 0.22f);
            out.extraAo = clamp01(lerpf(0.35f, 0.94f, plankMask));
            break;
        }

        case RECIPE_TREE_BARK: {
            // Deep vertical bark furrows, flaky plates & mossy crevices
            float warp = (tileFbm(u, v, 6, 4, 3, seed + 17u) - 0.5f) * 0.08f;
            float ridge = tileFbm(fractf(u + warp), v, 20, 6, 4, seed + 47u);
            float flake = tileFbm(u, v, 48, 20, 3, seed + 89u);
            float furrow = smoothstepf(0.26f, 0.76f, ridge);
            float h = clamp01(furrow * 0.72f + flake * 0.28f);

            out.r = lerpf(in.sR, in.bR, h);
            out.g = lerpf(in.sG, in.bG, h);
            out.b = lerpf(in.sB, in.bB, h);
            // Subtle green lichen/moss in recessed cracks
            float moss = wear * (1.0f - furrow) * smoothstepf(0.42f, 0.76f, flake);
            out.r = lerpf(out.r, 0.18f, moss * 0.70f);
            out.g = lerpf(out.g, 0.32f, moss * 0.70f);
            out.b = lerpf(out.b, 0.13f, moss * 0.70f);
            out.height = h;
            out.roughness = clamp01(in.roughness + (1.0f - furrow) * 0.08f);
            out.extraAo = clamp01(0.42f + 0.58f * furrow);
            break;
        }

        case RECIPE_CERAMIC_TERRACOTTA: {
            if (in.subVariant == 1) {
                // Scalloped overlapping terracotta clay roof tiles
                const int cols = 8;
                const int rows = 6;
                float ry = v * static_cast<float>(rows);
                int row = static_cast<int>(std::floor(ry));
                float rx = u * static_cast<float>(cols) + ((row & 1) ? 0.5f : 0.0f);
                int col = static_cast<int>(std::floor(rx));
                float fx = fractf(rx);
                float fy = fractf(ry);
                float arch = std::sin(fx * kPi);
                float lip = smoothstepf(0.0f, 0.14f, fy);
                float clayN = tileFbm(u, v, 24, 24, 3, seed + 43u);
                float tileTone = 0.84f + 0.30f * tileHash(col, row, cols, rows, seed + 79u);
                out.r = clamp01(lerpf(in.sR, in.bR, clayN) * tileTone * (0.76f + 0.24f * lip));
                out.g = clamp01(lerpf(in.sG, in.bG, clayN) * tileTone * (0.76f + 0.24f * lip));
                out.b = clamp01(lerpf(in.sB, in.bB, clayN) * tileTone * (0.76f + 0.24f * lip));
                out.height = clamp01(arch * 0.62f + lip * 0.32f + clayN * 0.06f);
                out.roughness = clamp01(in.roughness + (1.0f - lip) * 0.14f);
                out.extraAo = clamp01(0.55f + 0.45f * lip);
            } else {
                // Glazed subway ceramic or porcelain mosaic tile grid
                const int cols = (in.subVariant == 2) ? 12 : 6;
                const int rows = (in.subVariant == 2) ? 12 : 12;
                float ry = v * static_cast<float>(rows);
                int row = static_cast<int>(std::floor(ry));
                float rx = u * static_cast<float>(cols) + ((in.subVariant == 0 && (row & 1)) ? 0.5f : 0.0f);
                int col = static_cast<int>(std::floor(rx));
                float fx = fractf(rx);
                float fy = fractf(ry);
                float grout = smoothstepf(0.035f, 0.075f, fx) * smoothstepf(0.035f, 0.075f, 1.0f - fx)
                            * smoothstepf(0.045f, 0.095f, fy) * smoothstepf(0.045f, 0.095f, 1.0f - fy);
                float glazeVar = 0.93f + 0.13f * tileHash(col, row, cols, rows, seed + 61u);
                out.r = clamp01(lerpf(in.sR, in.bR * glazeVar, grout));
                out.g = clamp01(lerpf(in.sG, in.bG * glazeVar, grout));
                out.b = clamp01(lerpf(in.sB, in.bB * glazeVar, grout));
                out.height = clamp01(0.16f + grout * 0.78f);
                out.roughness = clamp01(lerpf(0.88f, in.roughness, grout));
                out.extraAo = clamp01(lerpf(0.52f, 0.98f, grout));
            }
            break;
        }

        case RECIPE_BRUSHED_METAL: {
            // Fine anisotropic horizontal brush streaks (Steel / Gold / Gunmetal)
            float streak = tileFbm(u, v, 4, 144, 3, seed + 29u);
            float fine = tileValueNoise(u, v, 8, 224, seed + 73u);
            float micro = clamp01(streak * 0.68f + fine * 0.32f);
            float wearN = tileFbm(u, v, 10, 10, 3, seed + 127u);
            out.r = clamp01(lerpf(in.sR, in.bR, 0.45f + 0.55f * micro));
            out.g = clamp01(lerpf(in.sG, in.bG, 0.45f + 0.55f * micro));
            out.b = clamp01(lerpf(in.sB, in.bB, 0.45f + 0.55f * micro));
            out.height = clamp01(0.36f + micro * 0.40f);
            out.roughness = clamp01(in.roughness + (0.5f - micro) * 0.10f + wear * wearN * 0.16f);
            out.extraAo = clamp01(0.86f + 0.14f * micro);
            break;
        }

        case RECIPE_RUSTED_HAMMERED_METAL: {
            if (in.subVariant == 1) {
                // Hammered copper: soft rounded planishing hammer dimples
                VoronoiHit dimp = tileVoronoi(u, v, 16, 16, 0.82f, seed + 47u);
                float cup = clamp01(dimp.f1 * 1.45f);
                float sheen = tileFbm(u, v, 12, 12, 3, seed + 89u);
                out.r = clamp01(lerpf(in.bR * 1.06f, in.sR, cup * 0.55f + wear * (1.0f - sheen) * 0.25f));
                out.g = clamp01(lerpf(in.bG * 1.04f, in.sG, cup * 0.55f + wear * (1.0f - sheen) * 0.25f));
                out.b = clamp01(lerpf(in.bB * 1.02f, in.sB, cup * 0.55f + wear * (1.0f - sheen) * 0.25f));
                out.height = clamp01(0.28f + cup * 0.56f + sheen * 0.12f);
                out.roughness = clamp01(in.roughness + (1.0f - cup) * 0.12f);
                out.extraAo = clamp01(0.74f + 0.26f * cup);
            } else {
                // Corroded rusty iron: pitted ochre-orange rust patches over dark steel
                float baseN = tileFbm(u, v, 8, 8, 4, seed + 19u);
                float pitN = tileFbm(u, v, 36, 36, 3, seed + 61u);
                float rustMask = smoothstepf(0.46f - wear * 0.30f, 0.70f - wear * 0.22f, baseN * 0.68f + pitN * 0.32f);
                out.r = lerpf(in.sR * (0.85f + 0.28f * pitN), in.bR * (0.82f + 0.36f * pitN), rustMask);
                out.g = lerpf(in.sG * (0.85f + 0.28f * pitN), in.bG * (0.82f + 0.36f * pitN), rustMask);
                out.b = lerpf(in.sB * (0.85f + 0.28f * pitN), in.bB * (0.80f + 0.32f * pitN), rustMask);
                out.height = clamp01(lerpf(0.72f, 0.22f + pitN * 0.44f, rustMask));
                out.roughness = clamp01(lerpf(0.32f, 0.88f, rustMask));
                out.extraAo = clamp01(lerpf(0.92f, 0.52f + 0.38f * pitN, rustMask));
            }
            break;
        }

        case RECIPE_SKIN_SCALE_FUR_TECH:
        default: {
            if (in.subVariant == 0) {
                // Human skin micro-pores: subtle organic dermal tone + microscopic pores
                float blotch = tileFbm(u, v, 6, 6, 3, seed + 19u);
                float pore = tileValueNoise(u, v, 112, 112, seed + 67u);
                float micro = tileValueNoise(u, v, 176, 176, seed + 113u);
                out.r = lerpf(in.sR, in.bR, 0.65f + 0.35f * blotch);
                out.g = lerpf(in.sG, in.bG, 0.65f + 0.35f * blotch);
                out.b = lerpf(in.sB, in.bB, 0.65f + 0.35f * blotch);
                out.height = clamp01(0.42f + pore * 0.32f + micro * 0.16f);
                out.roughness = clamp01(in.roughness + (0.5f - pore) * 0.08f);
                out.extraAo = clamp01(0.86f + 0.14f * pore);
            } else if (in.subVariant == 1) {
                // Reptile armor scales: overlapping ridged diamond/hex scales
                const int cols = 14;
                const int rows = 16;
                float ry = v * static_cast<float>(rows);
                int row = static_cast<int>(std::floor(ry));
                float rx = u * static_cast<float>(cols) + ((row & 1) ? 0.5f : 0.0f);
                float fx = fractf(rx) - 0.5f;
                float fy = fractf(ry) - 0.5f;
                float d = std::sqrt(fx * fx * 1.25f + fy * fy);
                float scale = 1.0f - smoothstepf(0.24f, 0.48f, d);
                float ridge = (1.0f - std::fabs(fx) * 2.0f) * scale;
                out.r = lerpf(in.sR, in.bR, clamp01(scale * 0.78f + ridge * 0.22f));
                out.g = lerpf(in.sG, in.bG, clamp01(scale * 0.78f + ridge * 0.22f));
                out.b = lerpf(in.sB, in.bB, clamp01(scale * 0.78f + ridge * 0.22f));
                out.height = clamp01(0.14f + scale * 0.64f + ridge * 0.22f);
                out.roughness = clamp01(in.roughness + (1.0f - scale) * 0.24f);
                out.extraAo = clamp01(0.46f + 0.54f * scale);
            } else if (in.subVariant == 2) {
                // Soft combed wool fur strands
                float strand = tileFbm(u, v, 64, 14, 3, seed + 41u);
                float fine = tileValueNoise(u, v, 144, 28, seed + 83u);
                float m = clamp01(strand * 0.65f + fine * 0.35f);
                out.r = lerpf(in.sR, in.bR, m);
                out.g = lerpf(in.sG, in.bG, m);
                out.b = lerpf(in.sB, in.bB, m);
                out.height = clamp01(0.20f + m * 0.72f);
                out.roughness = clamp01(in.roughness);
                out.extraAo = clamp01(0.64f + 0.36f * m);
            } else if (in.subVariant == 3) {
                // 2x2 Anisotropic Woven Carbon Fiber Twill
                const float cells = 36.0f;
                float gx = u * cells;
                float gy = v * cells;
                int ix = static_cast<int>(std::floor(gx));
                int iy = static_cast<int>(std::floor(gy));
                int phase = (ix + iy) & 3;
                bool warpDir = phase < 2;
                float fx = fractf(gx);
                float fy = fractf(gy);
                float sheen = warpDir ? std::sin(fx * kPi) : std::sin(fy * kPi);
                float dirTone = warpDir ? 0.82f : 0.32f;
                float m = clamp01(dirTone * 0.58f + sheen * 0.42f);
                out.r = lerpf(in.sR, in.bR, m);
                out.g = lerpf(in.sG, in.bG, m);
                out.b = lerpf(in.sB, in.bB, m);
                out.height = clamp01(0.28f + sheen * 0.56f);
                out.roughness = clamp01(in.roughness + (1.0f - sheen) * 0.14f);
                out.extraAo = clamp01(0.76f + 0.24f * sheen);
            } else if (in.subVariant == 4) {
                // Corrugated cardboard / craft paper / polymer / rubber tread
                float flute = 0.5f + 0.5f * std::sin(u * kTwoPi * (16.0f * std::max(1.0f, wf * 0.5f)));
                float fiber = tileFbm(u, v, 32, 32, 3, seed + 59u);
                float h = clamp01(flute * 0.55f + fiber * 0.45f);
                out.r = lerpf(in.sR, in.bR, h);
                out.g = lerpf(in.sG, in.bG, h);
                out.b = lerpf(in.sB, in.bB, h);
                out.height = h;
                out.roughness = clamp01(in.roughness + (0.5f - fiber) * 0.10f);
                out.extraAo = clamp01(0.72f + 0.28f * flute);
            } else {
                // Matte polymer / treaded tire rubber
                float micro = tileFbm(u, v, 48, 48, 3, seed + 71u);
                float tread = (in.subVariant == 5)
                    ? smoothstepf(0.28f, 0.36f, std::fabs(fractf(u * 12.0f + std::fabs(fractf(v * 6.0f) - 0.5f) * 2.0f) - 0.5f))
                    : 1.0f;
                out.r = lerpf(in.sR, in.bR, clamp01(tread * 0.72f + micro * 0.28f));
                out.g = lerpf(in.sG, in.bG, clamp01(tread * 0.72f + micro * 0.28f));
                out.b = lerpf(in.sB, in.bB, clamp01(tread * 0.72f + micro * 0.28f));
                out.height = clamp01(0.18f + tread * 0.66f + micro * 0.16f);
                out.roughness = clamp01(in.roughness + (1.0f - tread) * 0.12f);
                out.extraAo = clamp01(lerpf(0.45f, 0.94f, tread));
            }
            break;
        }
    }

    return out;
}

inline int32_t packArgb(float r, float g, float b) {
    uint32_t ir = static_cast<uint32_t>(clamp01(r) * 255.0f + 0.5f);
    uint32_t ig = static_cast<uint32_t>(clamp01(g) * 255.0f + 0.5f);
    uint32_t ib = static_cast<uint32_t>(clamp01(b) * 255.0f + 0.5f);
    return static_cast<int32_t>(0xFF000000u | (ir << 16u) | (ig << 8u) | ib);
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_gl_NativePbrBakerBridge_nativeBakePbrMaps(
    JNIEnv* env,
    jobject /*thiz*/,
    jint size,
    jint recipeId,
    jint subVariant,
    jint baseColorArgb,
    jint secondaryColorArgb,
    jfloat roughness,
    jfloat metallic,
    jfloat bumpScale,
    jfloat wear,
    jfloat aoStrength,
    jfloat weaveFreq,
    jfloat anisotropy,
    jint seed,
    jintArray outAlbedo,
    jintArray outNormal,
    jintArray outRoughAoHeight
) {
    const int dim = std::max(32, std::min(1024, static_cast<int>(size)));
    const int total = dim * dim;
    if (outAlbedo == nullptr || outNormal == nullptr || outRoughAoHeight == nullptr) {
        return JNI_FALSE;
    }
    if (env->GetArrayLength(outAlbedo) < total ||
        env->GetArrayLength(outNormal) < total ||
        env->GetArrayLength(outRoughAoHeight) < total) {
        return JNI_FALSE;
    }

    BakeInput in{};
    in.recipe = static_cast<int>(recipeId);
    in.subVariant = static_cast<int>(subVariant);
    in.bR = static_cast<float>((static_cast<uint32_t>(baseColorArgb) >> 16u) & 0xFFu) * (1.0f / 255.0f);
    in.bG = static_cast<float>((static_cast<uint32_t>(baseColorArgb) >> 8u) & 0xFFu) * (1.0f / 255.0f);
    in.bB = static_cast<float>(static_cast<uint32_t>(baseColorArgb) & 0xFFu) * (1.0f / 255.0f);
    in.sR = static_cast<float>((static_cast<uint32_t>(secondaryColorArgb) >> 16u) & 0xFFu) * (1.0f / 255.0f);
    in.sG = static_cast<float>((static_cast<uint32_t>(secondaryColorArgb) >> 8u) & 0xFFu) * (1.0f / 255.0f);
    in.sB = static_cast<float>(static_cast<uint32_t>(secondaryColorArgb) & 0xFFu) * (1.0f / 255.0f);
    in.roughness = clamp01(roughness);
    in.metallic = clamp01(metallic);
    in.bumpScale = std::max(0.0f, std::min(2.0f, bumpScale));
    in.wear = clamp01(wear);
    in.aoStrength = clamp01(aoStrength);
    in.weaveFreq = std::max(0.25f, weaveFreq);
    in.anisotropy = clamp01(anisotropy);
    in.seed = static_cast<uint32_t>(seed);

    std::vector<int32_t> albedoBuf(static_cast<size_t>(total));
    std::vector<int32_t> normalBuf(static_cast<size_t>(total));
    std::vector<int32_t> packedBuf(static_cast<size_t>(total));
    std::vector<float> heightBuf(static_cast<size_t>(total));
    std::vector<float> roughBuf(static_cast<size_t>(total));
    std::vector<float> aoBuf(static_cast<size_t>(total));

    const float invDim = 1.0f / static_cast<float>(dim);

    // Pass 1: Bake seamless Albedo, Height, Roughness, and local AO
    for (int y = 0; y < dim; ++y) {
        const float v = static_cast<float>(y) * invDim;
        const int rowOff = y * dim;
        for (int x = 0; x < dim; ++x) {
            const float u = static_cast<float>(x) * invDim;
            PixelSample s = evalMaterialPixel(u, v, in);
            const size_t idx = static_cast<size_t>(rowOff + x);
            albedoBuf[idx] = packArgb(s.r, s.g, s.b);
            heightBuf[idx] = s.height;
            roughBuf[idx] = s.roughness;
            aoBuf[idx] = s.extraAo;
        }
    }

    // Pass 2: Toroidal Wrapped Sobel Tangent-Space Normal Map + Cavity AO
    const float normalStrength = std::max(0.35f, in.bumpScale * 2.8f);
    const float aoAmt = clamp01(in.aoStrength);
    for (int y = 0; y < dim; ++y) {
        const int ym1 = (y == 0) ? (dim - 1) : (y - 1);
        const int yp1 = (y == dim - 1) ? 0 : (y + 1);
        const int r0 = ym1 * dim;
        const int r1 = y * dim;
        const int r2 = yp1 * dim;
        for (int x = 0; x < dim; ++x) {
            const int xm1 = (x == 0) ? (dim - 1) : (x - 1);
            const int xp1 = (x == dim - 1) ? 0 : (x + 1);

            const float h00 = heightBuf[static_cast<size_t>(r0 + xm1)];
            const float h10 = heightBuf[static_cast<size_t>(r0 + x)];
            const float h20 = heightBuf[static_cast<size_t>(r0 + xp1)];
            const float h01 = heightBuf[static_cast<size_t>(r1 + xm1)];
            const float h11 = heightBuf[static_cast<size_t>(r1 + x)];
            const float h21 = heightBuf[static_cast<size_t>(r1 + xp1)];
            const float h02 = heightBuf[static_cast<size_t>(r2 + xm1)];
            const float h12 = heightBuf[static_cast<size_t>(r2 + x)];
            const float h22 = heightBuf[static_cast<size_t>(r2 + xp1)];

            const float gx = (h20 + 2.0f * h21 + h22) - (h00 + 2.0f * h01 + h02);
            const float gy = (h02 + 2.0f * h12 + h22) - (h00 + 2.0f * h10 + h20);

            float nx = -gx * normalStrength;
            float ny = -gy * normalStrength;
            float nz = 1.0f;
            const float invLen = 1.0f / std::sqrt(nx * nx + ny * ny + nz * nz);
            nx = nx * invLen * 0.5f + 0.5f;
            ny = ny * invLen * 0.5f + 0.5f;
            nz = nz * invLen * 0.5f + 0.5f;

            const size_t idx = static_cast<size_t>(r1 + x);
            normalBuf[idx] = packArgb(nx, ny, nz);

            // Cavity AO: compare center height against 8 wrapped neighbors
            const float avgNeigh = (h00 + h10 + h20 + h01 + h21 + h02 + h12 + h22) * 0.125f;
            const float cavity = clamp01(1.0f - std::max(0.0f, avgNeigh - h11) * 3.8f);
            const float combinedAo = lerpf(1.0f, aoBuf[idx] * cavity, aoAmt);
            packedBuf[idx] = packArgb(roughBuf[idx], combinedAo, h11);
        }
    }

    env->SetIntArrayRegion(outAlbedo, 0, total, albedoBuf.data());
    env->SetIntArrayRegion(outNormal, 0, total, normalBuf.data());
    env->SetIntArrayRegion(outRoughAoHeight, 0, total, packedBuf.data());
    return JNI_TRUE;
}
