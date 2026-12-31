#include "smart_pbr_atlas_baker.h"

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <vector>

namespace draftrig::pbr_atlas {

namespace {

struct Vec3 {
    float x;
    float y;
    float z;
};

inline Vec3 add(const Vec3& a, const Vec3& b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
inline Vec3 sub(const Vec3& a, const Vec3& b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
inline Vec3 mul(const Vec3& a, float s) { return {a.x * s, a.y * s, a.z * s}; }
inline float dot(const Vec3& a, const Vec3& b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}
inline float lengthSq(const Vec3& a) { return dot(a, a); }
inline float length(const Vec3& a) { return std::sqrt(std::max(0.0f, lengthSq(a))); }
inline Vec3 normalizeSafe(const Vec3& a, const Vec3& fallback = {0.0f, 1.0f, 0.0f}) {
    const float len = length(a);
    if (!std::isfinite(len) || len < 1e-7f) return fallback;
    const float inv = 1.0f / len;
    return {a.x * inv, a.y * inv, a.z * inv};
}
inline float clampf(float v, float lo, float hi) { return std::max(lo, std::min(hi, v)); }
inline float lerpf(float a, float b, float t) { return a + (b - a) * t; }
inline Vec3 lerpVec3(const Vec3& a, const Vec3& b, float t) {
    return {lerpf(a.x, b.x, t), lerpf(a.y, b.y, t), lerpf(a.z, b.z, t)};
}
inline float fracf(float v) { return v - std::floor(v); }
inline float smoothstepf(float e0, float e1, float x) {
    const float denom = e1 - e0;
    if (std::fabs(denom) < 1e-7f) return x >= e1 ? 1.0f : 0.0f;
    const float t = clampf((x - e0) / denom, 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

inline int32_t packArgb(float r, float g, float b, float a = 1.0f) {
    const uint32_t ri = static_cast<uint32_t>(clampf(std::isfinite(r) ? r : 0.0f, 0.0f, 1.0f) * 255.0f + 0.5f);
    const uint32_t gi = static_cast<uint32_t>(clampf(std::isfinite(g) ? g : 0.0f, 0.0f, 1.0f) * 255.0f + 0.5f);
    const uint32_t bi = static_cast<uint32_t>(clampf(std::isfinite(b) ? b : 0.0f, 0.0f, 1.0f) * 255.0f + 0.5f);
    const uint32_t ai = static_cast<uint32_t>(clampf(std::isfinite(a) ? a : 1.0f, 0.0f, 1.0f) * 255.0f + 0.5f);
    return static_cast<int32_t>((ai << 24u) | (ri << 16u) | (gi << 8u) | bi);
}

inline Vec3 unpackRgb(uint32_t rgb) {
    return {
        static_cast<float>((rgb >> 16u) & 0xFFu) * (1.0f / 255.0f),
        static_cast<float>((rgb >> 8u) & 0xFFu) * (1.0f / 255.0f),
        static_cast<float>(rgb & 0xFFu) * (1.0f / 255.0f)
    };
}

// ---------- Deterministic 2D / 3D Noise & Cellular Helpers ----------

inline float hash2(int32_t x, int32_t y) {
    uint32_t n = static_cast<uint32_t>(x) * 374761393u + static_cast<uint32_t>(y) * 668265263u;
    n = (n ^ (n >> 13u)) * 1274126177u;
    n ^= (n >> 16u);
    return static_cast<float>(n & 0x00FFFFFFu) * (1.0f / 16777215.0f);
}

inline float noise2D(float x, float y) {
    const int32_t ix = static_cast<int32_t>(std::floor(x));
    const int32_t iy = static_cast<int32_t>(std::floor(y));
    const float fx = x - static_cast<float>(ix);
    const float fy = y - static_cast<float>(iy);
    const float ux = fx * fx * (3.0f - 2.0f * fx);
    const float uy = fy * fy * (3.0f - 2.0f * fy);
    const float a = hash2(ix, iy);
    const float b = hash2(ix + 1, iy);
    const float c = hash2(ix, iy + 1);
    const float d = hash2(ix + 1, iy + 1);
    return lerpf(lerpf(a, b, ux), lerpf(c, d, ux), uy);
}

inline float fbm2D(float x, float y, int32_t octaves = 3) {
    float sum = 0.0f;
    float amp = 0.5f;
    float norm = 0.0f;
    float fx = x;
    float fy = y;
    for (int32_t o = 0; o < octaves; ++o) {
        sum += noise2D(fx, fy) * amp;
        norm += amp;
        fx = fx * 2.07f + 13.1f;
        fy = fy * 2.03f - 7.7f;
        amp *= 0.5f;
    }
    return norm > 0.0f ? (sum / norm) : 0.0f;
}

inline float cell2D(float x, float y) {
    const int32_t ix = static_cast<int32_t>(std::floor(x));
    const int32_t iy = static_cast<int32_t>(std::floor(y));
    const float fx = x - static_cast<float>(ix);
    const float fy = y - static_cast<float>(iy);
    float minD = 9.0f;
    for (int32_t oy = -1; oy <= 1; ++oy) {
        for (int32_t ox = -1; ox <= 1; ++ox) {
            const float px = static_cast<float>(ox) + hash2(ix + ox, iy + oy) * 0.8f + 0.1f;
            const float py = static_cast<float>(oy) + hash2(ix + ox + 57, iy + oy + 113) * 0.8f + 0.1f;
            const float dx = px - fx;
            const float dy = py - fy;
            const float d = std::sqrt(dx * dx + dy * dy);
            if (d < minD) minD = d;
        }
    }
    return clampf(minD, 0.0f, 1.0f);
}

inline float triplanarSample(const Vec3& p, const Vec3& n, float freq, int32_t octaves = 3) {
    float wx = std::pow(std::fabs(n.x), 4.0f);
    float wy = std::pow(std::fabs(n.y), 4.0f);
    float wz = std::pow(std::fabs(n.z), 4.0f);
    const float wSum = std::max(wx + wy + wz, 1e-6f);
    wx /= wSum;
    wy /= wSum;
    wz /= wSum;
    const float sx = fbm2D(p.y * freq, p.z * freq, octaves);
    const float sy = fbm2D(p.x * freq, p.z * freq, octaves);
    const float sz = fbm2D(p.x * freq, p.y * freq, octaves);
    return sx * wx + sy * wy + sz * wz;
}

inline float triplanarCell(const Vec3& p, const Vec3& n, float freq) {
    float wx = std::pow(std::fabs(n.x), 4.0f);
    float wy = std::pow(std::fabs(n.y), 4.0f);
    float wz = std::pow(std::fabs(n.z), 4.0f);
    const float wSum = std::max(wx + wy + wz, 1e-6f);
    wx /= wSum;
    wy /= wSum;
    wz /= wSum;
    return cell2D(p.y * freq, p.z * freq) * wx +
           cell2D(p.x * freq, p.z * freq) * wy +
           cell2D(p.x * freq, p.y * freq) * wz;
}

// ---------- Compact Iterative Midpoint BVH for AO, Thickness & High-to-Low Normal Transfer ----------

struct BvhNode {
    Vec3 bmin;
    Vec3 bmax;
    int32_t leftOrFirst;
    int32_t count; // > 0 means leaf, 0 means internal (left = leftOrFirst, right = leftOrFirst + 1)
};

struct MeshBvh {
    std::vector<BvhNode> nodes;
    std::vector<int32_t> triOrder;
    const float* vertices = nullptr;
    const float* normals = nullptr;
    const int32_t* indices = nullptr;
    int32_t vertexCount = 0;
    int32_t triCount = 0;

    bool isValid() const { return !nodes.empty() && triCount > 0; }
};

inline Vec3 loadVec3(const float* arr, int32_t idx) {
    const size_t base = static_cast<size_t>(idx) * 3u;
    return {arr[base], arr[base + 1], arr[base + 2]};
}

MeshBvh buildMeshBvh(
    const float* vertices,
    const float* normals,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount
) {
    MeshBvh bvh;
    bvh.vertices = vertices;
    bvh.normals = normals;
    bvh.indices = indices;
    bvh.vertexCount = vertexCount;
    const int32_t rawTris = indexCount / 3;
    if (!vertices || !indices || vertexCount <= 0 || rawTris <= 0) {
        return bvh;
    }

    struct TriInfo {
        Vec3 bmin;
        Vec3 bmax;
        Vec3 center;
        int32_t triIdx;
    };
    std::vector<TriInfo> infos;
    infos.reserve(static_cast<size_t>(rawTris));
    for (int32_t t = 0; t < rawTris; ++t) {
        const int32_t i0 = indices[t * 3];
        const int32_t i1 = indices[t * 3 + 1];
        const int32_t i2 = indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue;
        const Vec3 v0 = loadVec3(vertices, i0);
        const Vec3 v1 = loadVec3(vertices, i1);
        const Vec3 v2 = loadVec3(vertices, i2);
        TriInfo ti;
        ti.bmin = {std::min(v0.x, std::min(v1.x, v2.x)), std::min(v0.y, std::min(v1.y, v2.y)), std::min(v0.z, std::min(v1.z, v2.z))};
        ti.bmax = {std::max(v0.x, std::max(v1.x, v2.x)), std::max(v0.y, std::max(v1.y, v2.y)), std::max(v0.z, std::max(v1.z, v2.z))};
        ti.center = mul(add(add(v0, v1), v2), 1.0f / 3.0f);
        ti.triIdx = t;
        infos.push_back(ti);
    }
    if (infos.empty()) return bvh;

    bvh.triCount = static_cast<int32_t>(infos.size());
    bvh.triOrder.resize(infos.size());
    bvh.nodes.reserve(infos.size() * 2);

    struct BuildTask {
        int32_t nodeIdx;
        int32_t start;
        int32_t end;
    };
    bvh.nodes.push_back({});
    std::vector<BuildTask> stack;
    stack.reserve(64);
    stack.push_back({0, 0, static_cast<int32_t>(infos.size())});

    constexpr int32_t kLeafSize = 4;
    while (!stack.empty()) {
        const BuildTask task = stack.back();
        stack.pop_back();

        Vec3 bmin{std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity()};
        Vec3 bmax{-std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity()};
        Vec3 cmin = bmin;
        Vec3 cmax = bmax;
        for (int32_t i = task.start; i < task.end; ++i) {
            const TriInfo& ti = infos[static_cast<size_t>(i)];
            bmin.x = std::min(bmin.x, ti.bmin.x); bmin.y = std::min(bmin.y, ti.bmin.y); bmin.z = std::min(bmin.z, ti.bmin.z);
            bmax.x = std::max(bmax.x, ti.bmax.x); bmax.y = std::max(bmax.y, ti.bmax.y); bmax.z = std::max(bmax.z, ti.bmax.z);
            cmin.x = std::min(cmin.x, ti.center.x); cmin.y = std::min(cmin.y, ti.center.y); cmin.z = std::min(cmin.z, ti.center.z);
            cmax.x = std::max(cmax.x, ti.center.x); cmax.y = std::max(cmax.y, ti.center.y); cmax.z = std::max(cmax.z, ti.center.z);
        }

        const int32_t count = task.end - task.start;
        const float ex = cmax.x - cmin.x;
        const float ey = cmax.y - cmin.y;
        const float ez = cmax.z - cmin.z;
        const float maxExtent = std::max(ex, std::max(ey, ez));

        if (count <= kLeafSize || maxExtent < 1e-6f) {
            bvh.nodes[static_cast<size_t>(task.nodeIdx)] = {bmin, bmax, task.start, count};
            continue;
        }

        int32_t axis = 0;
        float midVal = 0.5f * (cmin.x + cmax.x);
        if (ey >= ex && ey >= ez) {
            axis = 1;
            midVal = 0.5f * (cmin.y + cmax.y);
        } else if (ez >= ex && ez >= ey) {
            axis = 2;
            midVal = 0.5f * (cmin.z + cmax.z);
        }

        auto midIt = std::partition(
            infos.begin() + task.start,
            infos.begin() + task.end,
            [axis, midVal](const TriInfo& ti) {
                const float c = axis == 0 ? ti.center.x : (axis == 1 ? ti.center.y : ti.center.z);
                return c < midVal;
            }
        );
        int32_t split = static_cast<int32_t>(midIt - infos.begin());
        if (split <= task.start || split >= task.end) {
            split = task.start + count / 2;
        }

        const int32_t leftIdx = static_cast<int32_t>(bvh.nodes.size());
        bvh.nodes.push_back({});
        bvh.nodes.push_back({});
        bvh.nodes[static_cast<size_t>(task.nodeIdx)] = {bmin, bmax, leftIdx, 0};
        stack.push_back({leftIdx + 1, split, task.end});
        stack.push_back({leftIdx, task.start, split});
    }

    for (size_t i = 0; i < infos.size(); ++i) {
        bvh.triOrder[i] = infos[i].triIdx;
    }
    return bvh;
}

inline bool intersectRayAabb(
    const Vec3& orig,
    const Vec3& invDir,
    const Vec3& bmin,
    const Vec3& bmax,
    float maxT
) {
    const float tx1 = (bmin.x - orig.x) * invDir.x;
    const float tx2 = (bmax.x - orig.x) * invDir.x;
    float tmin = std::min(tx1, tx2);
    float tmax = std::max(tx1, tx2);

    const float ty1 = (bmin.y - orig.y) * invDir.y;
    const float ty2 = (bmax.y - orig.y) * invDir.y;
    tmin = std::max(tmin, std::min(ty1, ty2));
    tmax = std::min(tmax, std::max(ty1, ty2));

    const float tz1 = (bmin.z - orig.z) * invDir.z;
    const float tz2 = (bmax.z - orig.z) * invDir.z;
    tmin = std::max(tmin, std::min(tz1, tz2));
    tmax = std::min(tmax, std::max(tz1, tz2));

    return tmax >= std::max(0.0f, tmin) && tmin <= maxT;
}

struct RayHit {
    bool hit = false;
    float t = 0.0f;
    Vec3 normal{0.0f, 1.0f, 0.0f};
};

RayHit raycastBvh(
    const MeshBvh& bvh,
    const Vec3& orig,
    const Vec3& dir,
    float minT,
    float maxT
) {
    RayHit best;
    if (!bvh.isValid()) return best;
    best.t = maxT;

    const Vec3 invDir{
        std::fabs(dir.x) > 1e-8f ? (1.0f / dir.x) : 1e8f,
        std::fabs(dir.y) > 1e-8f ? (1.0f / dir.y) : 1e8f,
        std::fabs(dir.z) > 1e-8f ? (1.0f / dir.z) : 1e8f
    };

    int32_t stack[64];
    int32_t sp = 0;
    stack[sp++] = 0;

    while (sp > 0) {
        const BvhNode& node = bvh.nodes[static_cast<size_t>(stack[--sp])];
        if (!intersectRayAabb(orig, invDir, node.bmin, node.bmax, best.t)) continue;
        if (node.count > 0) {
            for (int32_t k = 0; k < node.count; ++k) {
                const int32_t tIdx = bvh.triOrder[static_cast<size_t>(node.leftOrFirst + k)];
                const int32_t i0 = bvh.indices[tIdx * 3];
                const int32_t i1 = bvh.indices[tIdx * 3 + 1];
                const int32_t i2 = bvh.indices[tIdx * 3 + 2];
                const Vec3 v0 = loadVec3(bvh.vertices, i0);
                const Vec3 v1 = loadVec3(bvh.vertices, i1);
                const Vec3 v2 = loadVec3(bvh.vertices, i2);
                const Vec3 e1 = sub(v1, v0);
                const Vec3 e2 = sub(v2, v0);
                const Vec3 h = cross(dir, e2);
                const float det = dot(e1, h);
                if (std::fabs(det) < 1e-8f) continue;
                const float invDet = 1.0f / det;
                const Vec3 s = sub(orig, v0);
                const float u = dot(s, h) * invDet;
                if (u < -1e-4f || u > 1.0001f) continue;
                const Vec3 q = cross(s, e1);
                const float v = dot(dir, q) * invDet;
                if (v < -1e-4f || u + v > 1.0001f) continue;
                const float t = dot(e2, q) * invDet;
                if (t > minT && t < best.t) {
                    best.hit = true;
                    best.t = t;
                    const float w = 1.0f - u - v;
                    if (bvh.normals) {
                        const Vec3 n0 = loadVec3(bvh.normals, i0);
                        const Vec3 n1 = loadVec3(bvh.normals, i1);
                        const Vec3 n2 = loadVec3(bvh.normals, i2);
                        best.normal = normalizeSafe(add(add(mul(n0, w), mul(n1, u)), mul(n2, v)));
                    } else {
                        best.normal = normalizeSafe(cross(e1, e2));
                    }
                }
            }
        } else if (sp + 2 <= 64) {
            stack[sp++] = node.leftOrFirst;
            stack[sp++] = node.leftOrFirst + 1;
        }
    }
    return best;
}

// ---------- Material Evaluation for 9 Universal Pro Presets ----------

struct MicroSample {
    Vec3 albedo;
    float roughness;
    float metallic;
    float height;
    float dHdx;
    float dHdy;
};

inline float evalPresetHeight(
    int32_t presetId,
    const Vec3& p,
    const Vec3& n,
    float scale
) {
    switch (presetId) {
        case 0: // skin_pro: fine pores + subtle micro-variation
            return triplanarSample(p, n, scale * 11.0f, 2) * 0.65f + triplanarCell(p, n, scale * 18.0f) * 0.35f;
        case 1: { // denim_stitch: diagonal 2x2 twill weave
            const float wx = std::fabs(n.x);
            const float wy = std::fabs(n.y);
            const float wz = std::fabs(n.z);
            const float u = (wx >= wy && wx >= wz) ? p.z : p.x;
            const float v = (wy >= wx && wy >= wz) ? p.z : p.y;
            const float f = scale * 22.0f;
            const float diag = std::sin((u * f + v * f) * 6.28318f);
            const float warp = std::sin((u * f - v * f * 0.5f) * 6.28318f) * 0.35f;
            return clampf(0.5f + 0.32f * diag + 0.14f * warp, 0.0f, 1.0f);
        }
        case 2: { // hair_strands: directional grooves
            const float f = scale * 14.0f;
            const float s = std::sin((p.x * f + p.z * f * 0.6f + fbm2D(p.x * scale * 2.0f, p.y * scale * 2.0f, 2) * 1.4f) * 6.28318f);
            return clampf(0.5f + 0.42f * s, 0.0f, 1.0f);
        }
        case 3: // leather_wear: cellular pebble grain
            return 1.0f - triplanarCell(p, n, scale * 12.0f) * 0.85f;
        case 4: { // wood_bark: elongated vertical fissures
            const float s = fbm2D((p.x + p.z) * scale * 4.5f, p.y * scale * 0.9f, 3);
            const float ridge = std::abs(s * 2.0f - 1.0f);
            return clampf(ridge, 0.0f, 1.0f);
        }
        case 5: { // brick_mortar: running-bond bricks
            const float bx = (std::fabs(n.x) > std::fabs(n.z) ? p.z : p.x) * scale * 1.8f;
            const float by = p.y * scale * 3.6f;
            const float row = std::floor(by);
            const float ox = fracf(bx + (static_cast<int32_t>(row) & 1) * 0.5f);
            const float oy = fracf(by);
            const float mortarX = smoothstepf(0.03f, 0.08f, ox) * smoothstepf(0.03f, 0.08f, 1.0f - ox);
            const float mortarY = smoothstepf(0.04f, 0.11f, oy) * smoothstepf(0.04f, 0.11f, 1.0f - oy);
            return clampf(mortarX * mortarY * (0.75f + 0.25f * triplanarSample(p, n, scale * 4.0f, 2)), 0.0f, 1.0f);
        }
        case 6: { // rock_moss: multi-octave stone strata/cracks
            const float base = triplanarSample(p, n, scale * 2.5f, 3);
            const float crack = triplanarCell(p, n, scale * 3.2f);
            return clampf(base * 0.65f + crack * 0.35f, 0.0f, 1.0f);
        }
        case 7: // terrain_biome: ridged rock & soil micro-height
            return triplanarSample(p, n, scale * 2.2f, 3);
        case 8: { // brushed_metal: anisotropic linear scratches
            const float f = scale * 18.0f;
            return clampf(fbm2D(p.x * f * 0.18f, (p.y + p.z) * f, 2), 0.0f, 1.0f);
        }
        default:
            return triplanarSample(p, n, scale * 4.0f, 2);
    }
}

MicroSample evalSmartMaterial(
    int32_t presetId,
    const Vec3& p,
    const Vec3& n,
    float curvature,
    float cavityAo,
    float thickness,
    float uvEdgeDist,
    float normHeight,
    const Vec3& baseColor,
    const Vec3& secondaryColor,
    const AtlasBakeParams& params
) {
    MicroSample out;
    const float h = evalPresetHeight(presetId, p, n, params.detailScale);
    const float eps = std::max(0.004f, 0.04f / std::max(params.detailScale, 0.5f));
    const float hx = evalPresetHeight(presetId, {p.x + eps, p.y, p.z}, n, params.detailScale) - h;
    const float hy = evalPresetHeight(presetId, {p.x, p.y + eps, p.z}, n, params.detailScale) - h;
    const float hz = evalPresetHeight(presetId, {p.x, p.y, p.z + eps}, n, params.detailScale) - h;

    const float convex = clampf((curvature - 0.5f) * 2.0f, 0.0f, 1.0f);
    const float concave = clampf((0.5f - curvature) * 2.0f, 0.0f, 1.0f);
    const float aoFactor = lerpf(1.0f, clampf(cavityAo, 0.15f, 1.0f), params.aoStrength);
    const float wear = convex * params.wearStrength;

    out.height = h;
    out.dHdx = clampf(hx * 6.0f, -1.0f, 1.0f);
    out.dHdy = clampf((hy + hz * 0.5f) * 6.0f, -1.0f, 1.0f);

    switch (presetId) {
        case 0: { // skin_pro
            const Vec3 blush{0.910f, 0.416f, 0.345f}; // #E86A58 warm peach/red subsurface blush
            const float sssMask = clampf((1.0f - thickness) * 0.72f + convex * 0.25f, 0.0f, 0.65f);
            Vec3 col = lerpVec3(baseColor, blush, sssMask * 0.42f);
            col = mul(col, lerpf(0.84f, 1.08f, convex * 0.6f + h * 0.4f));
            col = mul(col, aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.40f, 0.52f, 1.0f - h * 0.65f - convex * 0.25f), 0.38f, 0.58f);
            out.metallic = 0.0f;
            break;
        }
        case 1: { // denim_stitch
            Vec3 col = lerpVec3(baseColor, secondaryColor, clampf(wear * 0.75f + (h - 0.5f) * 0.28f, 0.0f, 1.0f));
            const float stitchZone = clampf((1.0f - smoothstepf(0.015f, 0.065f, uvEdgeDist)) + smoothstepf(0.68f, 0.85f, curvature) * 0.55f, 0.0f, 1.0f);
            const float dash = std::sin((p.x + p.y + p.z) * params.detailScale * 34.0f) > 0.15f ? 1.0f : 0.0f;
            const float stitchMask = stitchZone * dash * params.stitchStrength;
            const Vec3 threadCol{0.94f, 0.76f, 0.36f};
            col = lerpVec3(col, threadCol, stitchMask);
            col = mul(col, lerpf(0.76f, 1.0f, 1.0f - concave * 0.55f) * aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.78f, 0.92f, 0.65f - h * 0.35f + concave * 0.3f), 0.72f, 0.95f);
            out.metallic = 0.0f;
            out.height = clampf(h + stitchMask * 0.35f, 0.0f, 1.0f);
            break;
        }
        case 2: { // hair_strands
            Vec3 col = lerpVec3(mul(baseColor, 0.72f), secondaryColor, clampf(normHeight * 0.6f + h * 0.4f, 0.0f, 1.0f));
            col = mul(col, aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.36f, 0.52f, 1.0f - h * 0.7f), 0.32f, 0.56f);
            out.metallic = 0.05f;
            break;
        }
        case 3: { // leather_wear
            Vec3 col = lerpVec3(baseColor, secondaryColor, clampf(wear * 0.85f + (1.0f - h) * 0.18f, 0.0f, 1.0f));
            col = mul(col, lerpf(0.72f, 1.0f, h * 0.45f + 0.55f) * aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.32f, 0.48f, (1.0f - h) * 0.65f + wear * 0.2f), 0.28f, 0.55f);
            out.metallic = 0.0f;
            break;
        }
        case 4: { // wood_bark
            const Vec3 mossCol{0.22f, 0.36f, 0.16f};
            const float mossMask = clampf((n.y - 0.45f) * 2.4f, 0.0f, 1.0f) * clampf(concave * 1.15f + (1.0f - h) * 0.45f, 0.0f, 1.0f);
            Vec3 col = lerpVec3(mul(baseColor, 0.68f + h * 0.45f), mossCol, mossMask * 0.82f);
            col = mul(col, aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.72f, 0.92f, 1.0f - h * 0.55f), 0.68f, 0.95f);
            out.metallic = 0.0f;
            break;
        }
        case 5: { // brick_mortar
            const float isBrick = smoothstepf(0.18f, 0.48f, h);
            const Vec3 mortarCol = secondaryColor;
            const Vec3 brickCol = mul(baseColor, 0.82f + triplanarSample(p, n, params.detailScale * 2.2f, 2) * 0.34f);
            Vec3 col = lerpVec3(mortarCol, brickCol, isBrick);
            col = mul(col, aoFactor * lerpf(0.78f, 1.0f, isBrick));
            out.albedo = col;
            out.roughness = clampf(lerpf(0.92f, 0.68f, isBrick * 0.85f), 0.62f, 0.96f);
            out.metallic = 0.0f;
            break;
        }
        case 6: { // rock_moss
            const Vec3 mossCol{0.24f, 0.38f, 0.17f};
            const float mossMask = clampf((n.y - 0.38f) * 2.1f, 0.0f, 1.0f) * clampf(concave * 1.2f + (1.0f - cavityAo) * 0.8f, 0.0f, 1.0f);
            Vec3 col = lerpVec3(baseColor, secondaryColor, clampf(wear * 0.8f + h * 0.25f, 0.0f, 1.0f));
            col = lerpVec3(col, mossCol, mossMask * 0.78f);
            col = mul(col, aoFactor);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.68f, 0.94f, 1.0f - wear * 0.5f), 0.62f, 0.96f);
            out.metallic = 0.0f;
            break;
        }
        case 7: { // terrain_biome
            const Vec3 grassCol{0.26f, 0.44f, 0.19f};
            const Vec3 cliffCol = baseColor;
            const Vec3 snowCol{0.92f, 0.95f, 0.98f};
            const Vec3 gullyCol{0.20f, 0.18f, 0.14f};
            const float flat = smoothstepf(0.45f, 0.82f, n.y);
            const float snowMask = smoothstepf(0.66f, 0.88f, normHeight) * smoothstepf(0.35f, 0.72f, n.y);
            Vec3 col = lerpVec3(cliffCol, grassCol, flat);
            col = lerpVec3(col, gullyCol, concave * 0.55f);
            col = lerpVec3(col, snowCol, snowMask);
            col = mul(col, aoFactor * (0.85f + h * 0.25f));
            out.albedo = col;
            out.roughness = clampf(lerpf(0.92f, 0.48f, snowMask * 0.8f + concave * 0.25f), 0.42f, 0.95f);
            out.metallic = 0.0f;
            break;
        }
        case 8: { // brushed_metal
            const float grime = clampf((1.0f - cavityAo) * params.aoStrength * 1.1f + concave * 0.35f, 0.0f, 0.85f);
            const Vec3 grimeCol{0.18f, 0.17f, 0.16f};
            Vec3 col = lerpVec3(baseColor, secondaryColor, clampf(wear * 0.85f + (h - 0.5f) * 0.2f, 0.0f, 1.0f));
            col = lerpVec3(col, grimeCol, grime * 0.65f);
            out.albedo = col;
            out.roughness = clampf(lerpf(0.18f, 0.45f, grime * 0.85f + (1.0f - h) * 0.25f), 0.14f, 0.72f);
            out.metallic = clampf(lerpf(0.98f, 0.85f, grime), 0.72f, 1.0f);
            break;
        }
        default: {
            out.albedo = mul(baseColor, aoFactor);
            out.roughness = 0.55f;
            out.metallic = 0.0f;
            break;
        }
    }
    return out;
}

inline float edgeFunc(float ax, float ay, float bx, float by, float px, float py) {
    return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
}

} // namespace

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
    const AtlasBakeParams& rawParams,
    int32_t* outAlbedoArgb,
    int32_t* outNormalArgb,
    int32_t* outRoughnessArgb,
    int32_t* outMetallicArgb,
    int32_t* outHeightArgb
) {
    AtlasBakeStats stats{0, 0};
    if (!vertices || !normals || !uvs || !indices || vertexCount <= 0 || indexCount < 3 ||
        !outAlbedoArgb || !outNormalArgb || !outRoughnessArgb || !outMetallicArgb || !outHeightArgb) {
        return stats;
    }

    AtlasBakeParams params = rawParams;
    params.resolution = std::max(kMinResolution, std::min(kMaxResolution, params.resolution));
    params.presetId = std::max(0, std::min(8, params.presetId));
    params.wearStrength = clampf(params.wearStrength, 0.0f, 1.0f);
    params.aoStrength = clampf(params.aoStrength, 0.0f, 1.0f);
    params.detailScale = clampf(params.detailScale, 0.2f, 20.0f);
    params.stitchStrength = clampf(params.stitchStrength, 0.0f, 1.0f);
    params.gutterPx = std::max(0, std::min(kMaxGutterPx, params.gutterPx));

    const int32_t W = params.resolution;
    const int32_t H = params.resolution;
    const size_t texCount = static_cast<size_t>(W) * static_cast<size_t>(H);

    // Clear outputs to transparent black / neutral normal
    const int32_t neutralNormal = packArgb(0.5f, 0.5f, 1.0f, 1.0f);
    std::fill(outAlbedoArgb, outAlbedoArgb + texCount, 0);
    std::fill(outNormalArgb, outNormalArgb + texCount, neutralNormal);
    std::fill(outRoughnessArgb, outRoughnessArgb + texCount, 0);
    std::fill(outMetallicArgb, outMetallicArgb + texCount, 0);
    std::fill(outHeightArgb, outHeightArgb + texCount, 0);

    const Vec3 baseColor = unpackRgb(params.baseColorRgb);
    const Vec3 secondaryColor = unpackRgb(params.secondaryColorRgb);

    // Mesh bounds & radius
    Vec3 bmin{std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity()};
    Vec3 bmax{-std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity()};
    for (int32_t i = 0; i < vertexCount; ++i) {
        const Vec3 p = loadVec3(vertices, i);
        bmin.x = std::min(bmin.x, p.x); bmin.y = std::min(bmin.y, p.y); bmin.z = std::min(bmin.z, p.z);
        bmax.x = std::max(bmax.x, p.x); bmax.y = std::max(bmax.y, p.y); bmax.z = std::max(bmax.z, p.z);
    }
    const float meshRadius = std::max(length(sub(bmax, bmin)) * 0.5f, 0.1f);
    const float heightSpan = std::max(bmax.y - bmin.y, 1e-4f);

    // Step A: Per-vertex Curvature, TBN Tangents, Cavity AO & Thickness
    const int32_t triCount = indexCount / 3;
    std::vector<Vec3> neighborSum(static_cast<size_t>(vertexCount), {0.0f, 0.0f, 0.0f});
    std::vector<int32_t> neighborDeg(static_cast<size_t>(vertexCount), 0);
    std::vector<Vec3> tanAccum(static_cast<size_t>(vertexCount), {0.0f, 0.0f, 0.0f});
    std::vector<Vec3> bitAccum(static_cast<size_t>(vertexCount), {0.0f, 0.0f, 0.0f});
    double edgeLenSum = 0.0;
    int64_t edgeCount = 0;

    for (int32_t t = 0; t < triCount; ++t) {
        const int32_t i0 = indices[t * 3];
        const int32_t i1 = indices[t * 3 + 1];
        const int32_t i2 = indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue;

        const Vec3 p0 = loadVec3(vertices, i0);
        const Vec3 p1 = loadVec3(vertices, i1);
        const Vec3 p2 = loadVec3(vertices, i2);

        neighborSum[static_cast<size_t>(i0)] = add(neighborSum[static_cast<size_t>(i0)], add(p1, p2));
        neighborSum[static_cast<size_t>(i1)] = add(neighborSum[static_cast<size_t>(i1)], add(p0, p2));
        neighborSum[static_cast<size_t>(i2)] = add(neighborSum[static_cast<size_t>(i2)], add(p0, p1));
        neighborDeg[static_cast<size_t>(i0)] += 2;
        neighborDeg[static_cast<size_t>(i1)] += 2;
        neighborDeg[static_cast<size_t>(i2)] += 2;

        const Vec3 e1 = sub(p1, p0);
        const Vec3 e2 = sub(p2, p0);
        edgeLenSum += static_cast<double>(length(e1) + length(e2));
        edgeCount += 2;

        const float u0 = uvs[static_cast<size_t>(i0) * 2];
        const float v0 = uvs[static_cast<size_t>(i0) * 2 + 1];
        const float u1 = uvs[static_cast<size_t>(i1) * 2];
        const float v1 = uvs[static_cast<size_t>(i1) * 2 + 1];
        const float u2 = uvs[static_cast<size_t>(i2) * 2];
        const float v2 = uvs[static_cast<size_t>(i2) * 2 + 1];
        const float du1 = u1 - u0;
        const float dv1 = v1 - v0;
        const float du2 = u2 - u0;
        const float dv2 = v2 - v0;
        const float det = du1 * dv2 - du2 * dv1;
        if (std::fabs(det) > 1e-8f) {
            const float inv = 1.0f / det;
            const Vec3 tan = mul(sub(mul(e1, dv2), mul(e2, dv1)), inv);
            const Vec3 bit = mul(sub(mul(e2, du1), mul(e1, du2)), inv);
            tanAccum[static_cast<size_t>(i0)] = add(tanAccum[static_cast<size_t>(i0)], tan);
            tanAccum[static_cast<size_t>(i1)] = add(tanAccum[static_cast<size_t>(i1)], tan);
            tanAccum[static_cast<size_t>(i2)] = add(tanAccum[static_cast<size_t>(i2)], tan);
            bitAccum[static_cast<size_t>(i0)] = add(bitAccum[static_cast<size_t>(i0)], bit);
            bitAccum[static_cast<size_t>(i1)] = add(bitAccum[static_cast<size_t>(i1)], bit);
            bitAccum[static_cast<size_t>(i2)] = add(bitAccum[static_cast<size_t>(i2)], bit);
        }
    }

    const float avgEdge = edgeCount > 0 ? static_cast<float>(edgeLenSum / static_cast<double>(edgeCount)) : (meshRadius * 0.1f);
    const float curvScale = std::max(avgEdge * 0.25f, meshRadius * 0.02f);

    const MeshBvh targetBvh = buildMeshBvh(vertices, normals, vertexCount, indices, indexCount);
    const MeshBvh hpBvh = (hpVertices && hpNormals && hpIndices && hpVertexCount > 0 && hpIndexCount >= 3)
        ? buildMeshBvh(hpVertices, hpNormals, hpVertexCount, hpIndices, hpIndexCount)
        : MeshBvh{};

    std::vector<float> curvature(static_cast<size_t>(vertexCount), 0.5f);
    std::vector<float> cavityAo(static_cast<size_t>(vertexCount), 1.0f);
    std::vector<float> thickness(static_cast<size_t>(vertexCount), 0.7f);
    std::vector<Vec3> tangents(static_cast<size_t>(vertexCount), {1.0f, 0.0f, 0.0f});
    std::vector<Vec3> bitangents(static_cast<size_t>(vertexCount), {0.0f, 1.0f, 0.0f});

    const bool doFullAoRays = targetBvh.isValid() && vertexCount <= 20000;
    const float rayBias = std::max(1e-4f, meshRadius * 0.002f);

    for (int32_t i = 0; i < vertexCount; ++i) {
        const size_t si = static_cast<size_t>(i);
        const Vec3 p = loadVec3(vertices, i);
        const Vec3 n = normalizeSafe(loadVec3(normals, i));

        // Gram-Schmidt orthogonalized TBN
        const Vec3 ref = std::fabs(n.y) < 0.92f ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
        const Vec3 fallbackT = normalizeSafe(cross(ref, n), {1.0f, 0.0f, 0.0f});
        Vec3 t = sub(tanAccum[si], mul(n, dot(n, tanAccum[si])));
        t = normalizeSafe(t, fallbackT);
        const float handed = dot(cross(n, t), bitAccum[si]) < 0.0f ? -1.0f : 1.0f;
        const Vec3 b = mul(cross(n, t), handed);
        tangents[si] = t;
        bitangents[si] = b;

        // Curvature
        if (neighborDeg[si] > 0) {
            const Vec3 avgNb = mul(neighborSum[si], 1.0f / static_cast<float>(neighborDeg[si]));
            const float convexSigned = -dot(sub(avgNb, p), n) / curvScale;
            curvature[si] = clampf(0.5f + 0.5f * std::tanh(convexSigned), 0.0f, 1.0f);
        }

        // Thickness along -normal
        if (targetBvh.isValid() && vertexCount <= 30000) {
            const RayHit hit = raycastBvh(targetBvh, sub(p, mul(n, rayBias * 2.0f)), mul(n, -1.0f), rayBias, meshRadius * 2.0f);
            if (hit.hit) {
                thickness[si] = clampf(hit.t / (meshRadius * 1.2f), 0.0f, 1.0f);
            }
        }

        // Cavity & Crevice AO
        const float curvAo = clampf(0.55f + curvature[si] * 0.72f, 0.30f, 1.0f);
        if (doFullAoRays) {
            const Vec3 dirs[4] = {
                normalizeSafe(add(n, mul(t, 0.7f))),
                normalizeSafe(sub(n, mul(t, 0.7f))),
                normalizeSafe(add(n, mul(b, 0.7f))),
                normalizeSafe(sub(n, mul(b, 0.7f)))
            };
            float occ = 0.0f;
            const float aoDist = meshRadius * 0.45f;
            const Vec3 orig = add(p, mul(n, rayBias * 2.0f));
            for (int32_t d = 0; d < 4; ++d) {
                const RayHit h = raycastBvh(targetBvh, orig, dirs[d], rayBias, aoDist);
                if (h.hit) {
                    occ += (1.0f - clampf(h.t / aoDist, 0.0f, 1.0f));
                }
            }
            const float rayAo = clampf(1.0f - occ * 0.22f, 0.25f, 1.0f);
            cavityAo[si] = clampf(rayAo * curvAo, 0.15f, 1.0f);
        } else {
            cavityAo[si] = curvAo;
        }
    }

    // Step B: UV-Space Triangle Rasterization
    std::vector<uint8_t> filled(texCount, 0);
    const float maxTransferDist = meshRadius * 0.25f;

    for (int32_t t = 0; t < triCount; ++t) {
        const int32_t i0 = indices[t * 3];
        const int32_t i1 = indices[t * 3 + 1];
        const int32_t i2 = indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue;

        const float u0 = uvs[static_cast<size_t>(i0) * 2] * static_cast<float>(W - 1);
        const float v0 = (1.0f - uvs[static_cast<size_t>(i0) * 2 + 1]) * static_cast<float>(H - 1);
        const float u1 = uvs[static_cast<size_t>(i1) * 2] * static_cast<float>(W - 1);
        const float v1 = (1.0f - uvs[static_cast<size_t>(i1) * 2 + 1]) * static_cast<float>(H - 1);
        const float u2 = uvs[static_cast<size_t>(i2) * 2] * static_cast<float>(W - 1);
        const float v2 = (1.0f - uvs[static_cast<size_t>(i2) * 2 + 1]) * static_cast<float>(H - 1);

        const float area = edgeFunc(u0, v0, u1, v1, u2, v2);
        if (std::fabs(area) < 1e-5f) continue;
        const float invArea = 1.0f / area;

        const int32_t minX = std::max(0, static_cast<int32_t>(std::floor(std::min(u0, std::min(u1, u2)))));
        const int32_t maxX = std::min(W - 1, static_cast<int32_t>(std::ceil(std::max(u0, std::max(u1, u2)))));
        const int32_t minY = std::max(0, static_cast<int32_t>(std::floor(std::min(v0, std::min(v1, v2)))));
        const int32_t maxY = std::min(H - 1, static_cast<int32_t>(std::ceil(std::max(v0, std::max(v1, v2)))));

        const Vec3 p0 = loadVec3(vertices, i0), p1 = loadVec3(vertices, i1), p2 = loadVec3(vertices, i2);
        const Vec3 n0 = loadVec3(normals, i0), n1 = loadVec3(normals, i1), n2 = loadVec3(normals, i2);
        const Vec3 t0 = tangents[static_cast<size_t>(i0)], t1 = tangents[static_cast<size_t>(i1)], t2 = tangents[static_cast<size_t>(i2)];
        const Vec3 b0v = bitangents[static_cast<size_t>(i0)], b1v = bitangents[static_cast<size_t>(i1)], b2v = bitangents[static_cast<size_t>(i2)];

        const float cu0 = curvature[static_cast<size_t>(i0)], cu1 = curvature[static_cast<size_t>(i1)], cu2 = curvature[static_cast<size_t>(i2)];
        const float ao0 = cavityAo[static_cast<size_t>(i0)], ao1 = cavityAo[static_cast<size_t>(i1)], ao2 = cavityAo[static_cast<size_t>(i2)];
        const float th0 = thickness[static_cast<size_t>(i0)], th1 = thickness[static_cast<size_t>(i1)], th2 = thickness[static_cast<size_t>(i2)];

        for (int32_t py = minY; py <= maxY; ++py) {
            const float fpy = static_cast<float>(py) + 0.5f;
            for (int32_t px = minX; px <= maxX; ++px) {
                const float fpx = static_cast<float>(px) + 0.5f;
                const float w0 = edgeFunc(u1, v1, u2, v2, fpx, fpy) * invArea;
                const float w1 = edgeFunc(u2, v2, u0, v0, fpx, fpy) * invArea;
                const float w2 = edgeFunc(u0, v0, u1, v1, fpx, fpy) * invArea;
                if (w0 < -0.002f || w1 < -0.002f || w2 < -0.002f) continue;

                const size_t pidx = static_cast<size_t>(py) * static_cast<size_t>(W) + static_cast<size_t>(px);
                const Vec3 wp = add(add(mul(p0, w0), mul(p1, w1)), mul(p2, w2));
                const Vec3 wn = normalizeSafe(add(add(mul(n0, w0), mul(n1, w1)), mul(n2, w2)));
                const Vec3 wt = normalizeSafe(add(add(mul(t0, w0), mul(t1, w1)), mul(t2, w2)), {1.0f, 0.0f, 0.0f});
                const Vec3 wb = normalizeSafe(add(add(mul(b0v, w0), mul(b1v, w1)), mul(b2v, w2)), {0.0f, 1.0f, 0.0f});

                const float curv = clampf(cu0 * w0 + cu1 * w1 + cu2 * w2, 0.0f, 1.0f);
                const float ao = clampf(ao0 * w0 + ao1 * w1 + ao2 * w2, 0.0f, 1.0f);
                const float thick = clampf(th0 * w0 + th1 * w1 + th2 * w2, 0.0f, 1.0f);
                const float uvEdge = std::max(0.0f, std::min(w0, std::min(w1, w2)));
                const float normH = clampf((wp.y - bmin.y) / heightSpan, 0.0f, 1.0f);

                const MicroSample ms = evalSmartMaterial(
                    params.presetId, wp, wn, curv, ao, thick, uvEdge, normH,
                    baseColor, secondaryColor, params
                );

                // Tangent-space normal: start with micro-normal, blend optional high-poly BVH normal transfer
                Vec3 tn = normalizeSafe({ms.dHdx * 0.42f, ms.dHdy * 0.42f, 1.0f}, {0.0f, 0.0f, 1.0f});
                if (hpBvh.isValid()) {
                    const RayHit hOut = raycastBvh(hpBvh, sub(wp, mul(wn, maxTransferDist * 0.5f)), wn, 0.0f, maxTransferDist);
                    const RayHit hIn = raycastBvh(hpBvh, add(wp, mul(wn, maxTransferDist * 0.5f)), mul(wn, -1.0f), 0.0f, maxTransferDist);
                    const RayHit* pick = nullptr;
                    const float halfD = maxTransferDist * 0.5f;
                    const float dOut = hOut.hit ? std::fabs(hOut.t - halfD) : 1e9f;
                    const float dIn = hIn.hit ? std::fabs(hIn.t - halfD) : 1e9f;
                    if (hOut.hit && dOut <= dIn && dot(hOut.normal, wn) > -0.2f) pick = &hOut;
                    else if (hIn.hit && dot(hIn.normal, wn) > -0.2f) pick = &hIn;
                    if (pick) {
                        const Vec3 hpTs = normalizeSafe({
                            dot(pick->normal, wt),
                            dot(pick->normal, wb),
                            std::max(0.05f, dot(pick->normal, wn))
                        }, {0.0f, 0.0f, 1.0f});
                        tn = normalizeSafe({hpTs.x + ms.dHdx * 0.25f, hpTs.y + ms.dHdy * 0.25f, hpTs.z}, {0.0f, 0.0f, 1.0f});
                    }
                }

                if (filled[pidx] == 0u) {
                    filled[pidx] = 1u;
                    stats.filledTexels++;
                }
                outAlbedoArgb[pidx] = packArgb(ms.albedo.x, ms.albedo.y, ms.albedo.z, 1.0f);
                outNormalArgb[pidx] = packArgb(tn.x * 0.5f + 0.5f, tn.y * 0.5f + 0.5f, tn.z * 0.5f + 0.5f, 1.0f);
                outRoughnessArgb[pidx] = packArgb(ms.roughness, ms.roughness, ms.roughness, 1.0f);
                outMetallicArgb[pidx] = packArgb(ms.metallic, ms.metallic, ms.metallic, 1.0f);
                const float heightOut = clampf(ms.height * 0.7f + ao * 0.3f, 0.0f, 1.0f);
                outHeightArgb[pidx] = packArgb(heightOut, heightOut, heightOut, 1.0f);
            }
        }
    }

    // Step C: Multi-Pass 8-Neighbor UV Gutter Dilation
    if (params.gutterPx > 0 && stats.filledTexels > 0) {
        std::vector<int32_t> newlyFilled;
        newlyFilled.reserve(texCount / 4);

        auto avgChannel = [](const int32_t* buf, const int32_t* nbIdx, int32_t nCount) -> int32_t {
            int32_t rs = 0, gs = 0, bs = 0;
            for (int32_t k = 0; k < nCount; ++k) {
                const uint32_t px = static_cast<uint32_t>(buf[static_cast<size_t>(nbIdx[k])]);
                rs += static_cast<int32_t>((px >> 16u) & 0xFFu);
                gs += static_cast<int32_t>((px >> 8u) & 0xFFu);
                bs += static_cast<int32_t>(px & 0xFFu);
            }
            const uint32_t r = static_cast<uint32_t>(rs / nCount);
            const uint32_t g = static_cast<uint32_t>(gs / nCount);
            const uint32_t b = static_cast<uint32_t>(bs / nCount);
            return static_cast<int32_t>(0xFF000000u | (r << 16u) | (g << 8u) | b);
        };

        for (int32_t pass = 0; pass < params.gutterPx; ++pass) {
            newlyFilled.clear();
            for (int32_t y = 0; y < H; ++y) {
                for (int32_t x = 0; x < W; ++x) {
                    const size_t idx = static_cast<size_t>(y) * static_cast<size_t>(W) + static_cast<size_t>(x);
                    if (filled[idx] != 0u) continue;
                    int32_t nbs[8];
                    int32_t nCount = 0;
                    const int32_t y0 = std::max(0, y - 1);
                    const int32_t y1 = std::min(H - 1, y + 1);
                    const int32_t x0 = std::max(0, x - 1);
                    const int32_t x1 = std::min(W - 1, x + 1);
                    for (int32_t ny = y0; ny <= y1; ++ny) {
                        for (int32_t nx = x0; nx <= x1; ++nx) {
                            const size_t nIdx = static_cast<size_t>(ny) * static_cast<size_t>(W) + static_cast<size_t>(nx);
                            if (filled[nIdx] != 0u) {
                                nbs[nCount++] = static_cast<int32_t>(nIdx);
                            }
                        }
                    }
                    if (nCount > 0) {
                        outAlbedoArgb[idx] = avgChannel(outAlbedoArgb, nbs, nCount);
                        outNormalArgb[idx] = avgChannel(outNormalArgb, nbs, nCount);
                        outRoughnessArgb[idx] = avgChannel(outRoughnessArgb, nbs, nCount);
                        outMetallicArgb[idx] = avgChannel(outMetallicArgb, nbs, nCount);
                        outHeightArgb[idx] = avgChannel(outHeightArgb, nbs, nCount);
                        newlyFilled.push_back(static_cast<int32_t>(idx));
                    }
                }
            }
            if (newlyFilled.empty()) break;
            for (int32_t idx : newlyFilled) {
                filled[static_cast<size_t>(idx)] = 1u;
                stats.dilatedTexels++;
            }
        }
    }

    return stats;
}

} // namespace draftrig::pbr_atlas

extern "C" {

JNIEXPORT jintArray JNICALL
Java_com_example_engine_gl_NativeSmartPbrAtlasBridge_nativeBakeSmartPbrAtlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray verticesArr,
    jfloatArray normalsArr,
    jfloatArray uvsArr,
    jint vertexCount,
    jintArray indicesArr,
    jint indexCount,
    jfloatArray hpVerticesArr,
    jfloatArray hpNormalsArr,
    jint hpVertexCount,
    jintArray hpIndicesArr,
    jint hpIndexCount,
    jint resolution,
    jint presetId,
    jint baseColorRgb,
    jint secondaryColorRgb,
    jfloat wearStrength,
    jfloat aoStrength,
    jfloat detailScale,
    jfloat stitchStrength,
    jint gutterPx,
    jintArray outAlbedoArr,
    jintArray outNormalArr,
    jintArray outRoughnessArr,
    jintArray outMetallicArr,
    jintArray outHeightArr
) {
    if (!verticesArr || !normalsArr || !uvsArr || !indicesArr ||
        !outAlbedoArr || !outNormalArr || !outRoughnessArr || !outMetallicArr || !outHeightArr) {
        return nullptr;
    }

    const int32_t clampedRes = std::max(
        draftrig::pbr_atlas::kMinResolution,
        std::min(draftrig::pbr_atlas::kMaxResolution, static_cast<int32_t>(resolution))
    );
    const int64_t expectedTex = static_cast<int64_t>(clampedRes) * static_cast<int64_t>(clampedRes);
    if (vertexCount <= 0 || indexCount < 3 ||
        static_cast<int64_t>(env->GetArrayLength(verticesArr)) < static_cast<int64_t>(vertexCount) * 3 ||
        static_cast<int64_t>(env->GetArrayLength(normalsArr)) < static_cast<int64_t>(vertexCount) * 3 ||
        static_cast<int64_t>(env->GetArrayLength(uvsArr)) < static_cast<int64_t>(vertexCount) * 2 ||
        static_cast<int64_t>(env->GetArrayLength(indicesArr)) < static_cast<int64_t>(indexCount) ||
        static_cast<int64_t>(env->GetArrayLength(outAlbedoArr)) < expectedTex ||
        static_cast<int64_t>(env->GetArrayLength(outNormalArr)) < expectedTex ||
        static_cast<int64_t>(env->GetArrayLength(outRoughnessArr)) < expectedTex ||
        static_cast<int64_t>(env->GetArrayLength(outMetallicArr)) < expectedTex ||
        static_cast<int64_t>(env->GetArrayLength(outHeightArr)) < expectedTex) {
        return nullptr;
    }

    const bool useHp = hpVerticesArr && hpNormalsArr && hpIndicesArr && hpVertexCount > 0 && hpIndexCount >= 3 &&
        static_cast<int64_t>(env->GetArrayLength(hpVerticesArr)) >= static_cast<int64_t>(hpVertexCount) * 3 &&
        static_cast<int64_t>(env->GetArrayLength(hpNormalsArr)) >= static_cast<int64_t>(hpVertexCount) * 3 &&
        static_cast<int64_t>(env->GetArrayLength(hpIndicesArr)) >= static_cast<int64_t>(hpIndexCount);

    jfloat* verts = env->GetFloatArrayElements(verticesArr, nullptr);
    jfloat* norms = env->GetFloatArrayElements(normalsArr, nullptr);
    jfloat* uvs = env->GetFloatArrayElements(uvsArr, nullptr);
    jint* inds = env->GetIntArrayElements(indicesArr, nullptr);

    jfloat* hpVerts = useHp ? env->GetFloatArrayElements(hpVerticesArr, nullptr) : nullptr;
    jfloat* hpNorms = useHp ? env->GetFloatArrayElements(hpNormalsArr, nullptr) : nullptr;
    jint* hpInds = useHp ? env->GetIntArrayElements(hpIndicesArr, nullptr) : nullptr;

    jint* outAlb = env->GetIntArrayElements(outAlbedoArr, nullptr);
    jint* outNrm = env->GetIntArrayElements(outNormalArr, nullptr);
    jint* outRgh = env->GetIntArrayElements(outRoughnessArr, nullptr);
    jint* outMet = env->GetIntArrayElements(outMetallicArr, nullptr);
    jint* outHgt = env->GetIntArrayElements(outHeightArr, nullptr);

    draftrig::pbr_atlas::AtlasBakeParams params{
        static_cast<int32_t>(resolution),
        static_cast<int32_t>(presetId),
        static_cast<uint32_t>(baseColorRgb),
        static_cast<uint32_t>(secondaryColorRgb),
        wearStrength,
        aoStrength,
        detailScale,
        stitchStrength,
        static_cast<int32_t>(gutterPx)
    };

    const draftrig::pbr_atlas::AtlasBakeStats stats = draftrig::pbr_atlas::bakeSmartPbrAtlas(
        verts, norms, uvs, static_cast<int32_t>(vertexCount),
        inds, static_cast<int32_t>(indexCount),
        hpVerts, hpNorms, static_cast<int32_t>(hpVertexCount),
        hpInds, static_cast<int32_t>(hpIndexCount),
        params,
        outAlb, outNrm, outRgh, outMet, outHgt
    );

    env->ReleaseFloatArrayElements(verticesArr, verts, JNI_ABORT);
    env->ReleaseFloatArrayElements(normalsArr, norms, JNI_ABORT);
    env->ReleaseFloatArrayElements(uvsArr, uvs, JNI_ABORT);
    env->ReleaseIntArrayElements(indicesArr, inds, JNI_ABORT);

    if (hpVerts) env->ReleaseFloatArrayElements(hpVerticesArr, hpVerts, JNI_ABORT);
    if (hpNorms) env->ReleaseFloatArrayElements(hpNormalsArr, hpNorms, JNI_ABORT);
    if (hpInds) env->ReleaseIntArrayElements(hpIndicesArr, hpInds, JNI_ABORT);

    env->ReleaseIntArrayElements(outAlbedoArr, outAlb, 0);
    env->ReleaseIntArrayElements(outNormalArr, outNrm, 0);
    env->ReleaseIntArrayElements(outRoughnessArr, outRgh, 0);
    env->ReleaseIntArrayElements(outMetallicArr, outMet, 0);
    env->ReleaseIntArrayElements(outHeightArr, outHgt, 0);

    jintArray statsArr = env->NewIntArray(2);
    if (!statsArr) return nullptr;
    const jint vals[2] = {stats.filledTexels, stats.dilatedTexels};
    env->SetIntArrayRegion(statsArr, 0, 2, vals);
    return statsArr;
}

} // extern "C"
