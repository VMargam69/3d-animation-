#include "world_nature_pro.h"

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <vector>

namespace draftrig::world_nature {

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;
constexpr float kDegToRad = kPi / 180.0f;

struct Vec3 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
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
    const float l = length(a);
    if (!std::isfinite(l) || l < 1e-7f) return fallback;
    const float inv = 1.0f / l;
    return {a.x * inv, a.y * inv, a.z * inv};
}
inline float clampf(float v, float lo, float hi) { return std::max(lo, std::min(hi, v)); }
inline float lerpf(float a, float b, float t) { return a + (b - a) * t; }
inline Vec3 lerpV3(const Vec3& a, const Vec3& b, float t) {
    return {lerpf(a.x, b.x, t), lerpf(a.y, b.y, t), lerpf(a.z, b.z, t)};
}
inline float smoothstepf(float e0, float e1, float x) {
    const float d = e1 - e0;
    if (std::fabs(d) < 1e-7f) return x >= e1 ? 1.0f : 0.0f;
    const float t = clampf((x - e0) / d, 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

struct XorShift32 {
    uint32_t state;
    explicit XorShift32(int32_t seed) {
        uint32_t s = static_cast<uint32_t>(seed);
        state = (s == 0u) ? 0x9E3779B9u : (s * 747796405u + 2891336453u);
        if (state == 0u) state = 0x6C078965u;
    }
    uint32_t nextU32() {
        uint32_t x = state;
        x ^= x << 13u;
        x ^= x >> 17u;
        x ^= x << 5u;
        state = x;
        return x;
    }
    float next01() {
        return static_cast<float>(nextU32() & 0x00FFFFFFu) * (1.0f / 16777215.0f);
    }
    float range(float lo, float hi) {
        return lo + (hi - lo) * next01();
    }
};

inline float hash2(int32_t x, int32_t y, uint32_t seed) {
    uint32_t n = static_cast<uint32_t>(x) * 374761393u +
                 static_cast<uint32_t>(y) * 668265263u +
                 seed * 1442695041u;
    n = (n ^ (n >> 13u)) * 1274126177u;
    n ^= (n >> 16u);
    return static_cast<float>(n & 0x00FFFFFFu) * (1.0f / 16777215.0f);
}

inline float noise2D(float x, float y, uint32_t seed) {
    const int32_t ix = static_cast<int32_t>(std::floor(x));
    const int32_t iy = static_cast<int32_t>(std::floor(y));
    const float fx = x - static_cast<float>(ix);
    const float fy = y - static_cast<float>(iy);
    const float ux = fx * fx * (3.0f - 2.0f * fx);
    const float uy = fy * fy * (3.0f - 2.0f * fy);
    const float a = hash2(ix, iy, seed);
    const float b = hash2(ix + 1, iy, seed);
    const float c = hash2(ix, iy + 1, seed);
    const float d = hash2(ix + 1, iy + 1, seed);
    return lerpf(lerpf(a, b, ux), lerpf(c, d, ux), uy);
}

inline float ridgedFbm2D(float x, float y, uint32_t seed) {
    float sum = 0.0f;
    float amp = 0.52f;
    float freq = 1.0f;
    float norm = 0.0f;
    for (int32_t o = 0; o < 5; ++o) {
        const float n = noise2D(x * freq, y * freq, seed + static_cast<uint32_t>(o * 19));
        const float r = 1.0f - std::fabs(n * 2.0f - 1.0f);
        sum += r * r * amp;
        norm += amp;
        freq *= 2.05f;
        amp *= 0.5f;
    }
    return norm > 0.0f ? (sum / norm) : 0.0f;
}

inline void pushVert(
    NatureMeshOutput& out,
    const Vec3& p,
    const Vec3& n,
    float u,
    float v,
    const Vec3& c
) {
    out.vertices.push_back(p.x);
    out.vertices.push_back(p.y);
    out.vertices.push_back(p.z);
    out.normals.push_back(n.x);
    out.normals.push_back(n.y);
    out.normals.push_back(n.z);
    out.uvs.push_back(u);
    out.uvs.push_back(v);
    out.vertexColors.push_back(clampf(c.x, 0.0f, 1.0f));
    out.vertexColors.push_back(clampf(c.y, 0.0f, 1.0f));
    out.vertexColors.push_back(clampf(c.z, 0.0f, 1.0f));
}

inline void pushTri(NatureMeshOutput& out, int32_t a, int32_t b, int32_t c) {
    out.indices.push_back(a);
    out.indices.push_back(b);
    out.indices.push_back(c);
}

inline float sampleBilinearHeight(
    const float* h,
    int32_t g,
    float fx,
    float fz,
    float* outGx,
    float* outGz
) {
    const float cx = clampf(fx, 0.0f, static_cast<float>(g - 1) - 1e-4f);
    const float cz = clampf(fz, 0.0f, static_cast<float>(g - 1) - 1e-4f);
    const int32_t ix = std::min(g - 2, std::max(0, static_cast<int32_t>(cx)));
    const int32_t iz = std::min(g - 2, std::max(0, static_cast<int32_t>(cz)));
    const float tx = cx - static_cast<float>(ix);
    const float tz = cz - static_cast<float>(iz);

    const float h00 = h[static_cast<size_t>(iz * g + ix)];
    const float h10 = h[static_cast<size_t>(iz * g + ix + 1)];
    const float h01 = h[static_cast<size_t>((iz + 1) * g + ix)];
    const float h11 = h[static_cast<size_t>((iz + 1) * g + ix + 1)];

    if (outGx) *outGx = (h10 - h00) * (1.0f - tz) + (h11 - h01) * tz;
    if (outGz) *outGz = (h01 - h00) * (1.0f - tx) + (h11 - h10) * tx;

    const float hx0 = lerpf(h00, h10, tx);
    const float hx1 = lerpf(h01, h11, tx);
    return lerpf(hx0, hx1, tz);
}

void addTaperedTubeSegment(
    NatureMeshOutput& out,
    const Vec3& p0,
    const Vec3& p1,
    float r0,
    float r1,
    int32_t sides,
    float v0,
    float v1,
    const Vec3& c0,
    const Vec3& c1
) {
    const Vec3 axisRaw = sub(p1, p0);
    const float segLen = length(axisRaw);
    if (segLen < 1e-5f) return;
    const Vec3 axis = mul(axisRaw, 1.0f / segLen);
    const Vec3 ref = (std::fabs(axis.y) < 0.90f) ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
    const Vec3 tangent = normalizeSafe(cross(ref, axis), {1.0f, 0.0f, 0.0f});
    const Vec3 bitangent = normalizeSafe(cross(axis, tangent), {0.0f, 0.0f, 1.0f});

    const int32_t baseIdx = static_cast<int32_t>(out.vertices.size() / 3u);
    const int32_t ringVerts = sides + 1;

    for (int32_t s = 0; s <= sides; ++s) {
        const float u = static_cast<float>(s) / static_cast<float>(sides);
        const float ang = u * kTwoPi;
        const float ca = std::cos(ang);
        const float sa = std::sin(ang);
        const Vec3 radial = normalizeSafe(add(mul(tangent, ca), mul(bitangent, sa)));
        pushVert(out, add(p0, mul(radial, r0)), radial, u, v0, c0);
    }
    for (int32_t s = 0; s <= sides; ++s) {
        const float u = static_cast<float>(s) / static_cast<float>(sides);
        const float ang = u * kTwoPi;
        const float ca = std::cos(ang);
        const float sa = std::sin(ang);
        const Vec3 radial = normalizeSafe(add(mul(tangent, ca), mul(bitangent, sa)));
        pushVert(out, add(p1, mul(radial, r1)), radial, u, v1, c1);
    }

    for (int32_t s = 0; s < sides; ++s) {
        const int32_t a = baseIdx + s;
        const int32_t b = baseIdx + s + 1;
        const int32_t c = baseIdx + ringVerts + s;
        const int32_t d = baseIdx + ringVerts + s + 1;
        // Strict CCW outward winding
        pushTri(out, a, c, b);
        pushTri(out, b, c, d);
    }
}

void addLeafDiamondCluster(
    NatureMeshOutput& out,
    const Vec3& center,
    const Vec3& upBias,
    float radius,
    const Vec3& colDark,
    const Vec3& colLight,
    XorShift32& rng
) {
    // Emit 2 crossed angled leaf quads around tip for lush 3D volume from all camera angles
    for (int32_t q = 0; q < 2; ++q) {
        const float yaw = rng.range(0.0f, kTwoPi);
        const float tilt = rng.range(0.25f, 0.95f) * (q == 0 ? 1.0f : -1.0f);
        const Vec3 dir = normalizeSafe({
            std::cos(yaw) * std::cos(tilt) + upBias.x * 0.35f,
            std::sin(tilt) * 0.7f + upBias.y * 0.35f,
            std::sin(yaw) * std::cos(tilt) + upBias.z * 0.35f
        });
        const Vec3 ref = (std::fabs(dir.y) < 0.9f) ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
        const Vec3 right = normalizeSafe(cross(ref, dir), {1.0f, 0.0f, 0.0f});
        const Vec3 fwd = normalizeSafe(cross(dir, right), {0.0f, 0.0f, 1.0f});
        const float w = radius * rng.range(0.75f, 1.15f);
        const float l = radius * rng.range(1.05f, 1.45f);
        const float shade = clampf((center.y * 0.12f) + rng.range(0.15f, 0.85f), 0.0f, 1.0f);
        const Vec3 col = lerpV3(colDark, colLight, shade);
        const Vec3 nrm = normalizeSafe(add(dir, {0.0f, 0.45f, 0.0f}));

        const int32_t b = static_cast<int32_t>(out.vertices.size() / 3u);
        pushVert(out, sub(center, mul(fwd, l * 0.55f)), nrm, 0.5f, 0.0f, mul(col, 0.78f));
        pushVert(out, add(center, mul(right, w * 0.55f)), nrm, 1.0f, 0.5f, col);
        pushVert(out, add(center, mul(fwd, l * 0.75f)), nrm, 0.5f, 1.0f, mul(col, 1.08f));
        pushVert(out, sub(center, mul(right, w * 0.55f)), nrm, 0.0f, 0.5f, col);
        pushTri(out, b, b + 1, b + 2);
        pushTri(out, b, b + 2, b + 3);
    }
}

void writeU32LE(std::vector<uint8_t>& buf, uint32_t v) {
    buf.push_back(static_cast<uint8_t>(v & 0xFFu));
    buf.push_back(static_cast<uint8_t>((v >> 8) & 0xFFu));
    buf.push_back(static_cast<uint8_t>((v >> 16) & 0xFFu));
    buf.push_back(static_cast<uint8_t>((v >> 24) & 0xFFu));
}

void writeI32LE(std::vector<uint8_t>& buf, int32_t v) {
    writeU32LE(buf, static_cast<uint32_t>(v));
}

void writeF32LE(std::vector<uint8_t>& buf, float f) {
    uint32_t u = 0;
    std::memcpy(&u, &f, sizeof(float));
    writeU32LE(buf, u);
}

jbyteArray packNatureMeshToBytes(JNIEnv* env, const NatureMeshOutput& mesh) {
    const int32_t vc = static_cast<int32_t>(mesh.vertices.size() / 3u);
    const int32_t tc = static_cast<int32_t>(mesh.indices.size() / 3u);
    const int32_t hg = (mesh.heightfield.size() == static_cast<size_t>(mesh.heightGridSize) * static_cast<size_t>(mesh.heightGridSize))
        ? mesh.heightGridSize
        : 0;
    const size_t totalBytes =
        16u +
        static_cast<size_t>(vc) * (3u + 3u + 2u + 3u) * 4u +
        static_cast<size_t>(tc) * 3u * 4u +
        static_cast<size_t>(hg * hg) * 4u;

    std::vector<uint8_t> buf;
    buf.reserve(totalBytes);
    writeU32LE(buf, kDnatMagic);
    writeI32LE(buf, vc);
    writeI32LE(buf, tc);
    writeI32LE(buf, hg);

    for (float f : mesh.vertices) writeF32LE(buf, f);
    for (float f : mesh.normals) writeF32LE(buf, f);
    for (float f : mesh.uvs) writeF32LE(buf, f);
    for (float f : mesh.vertexColors) writeF32LE(buf, f);
    for (int32_t i : mesh.indices) writeI32LE(buf, i);
    for (int32_t k = 0; k < hg * hg; ++k) writeF32LE(buf, mesh.heightfield[static_cast<size_t>(k)]);

    jbyteArray arr = env->NewByteArray(static_cast<jsize>(buf.size()));
    if (arr != nullptr && !buf.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(buf.size()), reinterpret_cast<const jbyte*>(buf.data()));
    }
    return arr;
}

} // namespace

NatureMeshOutput erodeTerrainAndBuildMesh(
    const TerrainErodeParams& rawParams,
    const float* optionalInputHeights,
    int32_t optionalInputCount
) {
    NatureMeshOutput out;
    const int32_t g = std::max(kMinGrid, std::min(kMaxGrid, rawParams.gridSize));
    const float worldSize = clampf(rawParams.worldSize, 2.0f, 200.0f);
    const float heightScale = clampf(rawParams.heightScale, 0.2f, 50.0f);
    const int32_t droplets = std::max(0, std::min(kMaxDroplets, rawParams.droplets));
    const int32_t thermalSteps = std::max(0, std::min(kMaxThermalSteps, rawParams.thermalSteps));
    const float talusAngleDeg = clampf(rawParams.talusAngleDeg, 20.0f, 70.0f);
    const float cellStep = worldSize / static_cast<float>(g - 1);
    const size_t totalCells = static_cast<size_t>(g) * static_cast<size_t>(g);

    std::vector<float> h(totalCells, 0.0f);
    const uint32_t seedU = static_cast<uint32_t>(rawParams.seed * 73856093 + 19349663);

    if (optionalInputHeights != nullptr && optionalInputCount >= static_cast<int32_t>(totalCells)) {
        for (size_t i = 0; i < totalCells; ++i) {
            const float v = optionalInputHeights[i];
            h[i] = std::isfinite(v) ? v : 0.0f;
        }
    } else {
        for (int32_t z = 0; z < g; ++z) {
            const float nz = (static_cast<float>(z) / static_cast<float>(g - 1)) * 2.0f - 1.0f;
            for (int32_t x = 0; x < g; ++x) {
                const float nx = (static_cast<float>(x) / static_cast<float>(g - 1)) * 2.0f - 1.0f;
                const float radial = std::sqrt(nx * nx + nz * nz);
                const float dome = clampf(1.0f - radial * 0.68f, 0.08f, 1.0f);
                const float ridge = ridgedFbm2D((nx + 1.3f) * 2.2f, (nz - 0.7f) * 2.2f, seedU);
                h[static_cast<size_t>(z * g + x)] = ridge * dome * heightScale;
            }
        }
    }

    const std::vector<float> initialH = h;

    // 1. Hydraulic Droplet Erosion (normalized 3x3 Gaussian-like radius brush)
    if (droplets > 0) {
        constexpr float kInertia = 0.08f;
        constexpr float kGravity = 4.0f;
        constexpr float kEvap = 0.985f;
        constexpr float kDepositRate = 0.28f;
        constexpr float kErodeRate = 0.30f;
        constexpr float kCapacityMult = 4.0f;
        constexpr int32_t kMaxSteps = 48;

        static constexpr float kBrush[9] = {
            0.0625f, 0.125f, 0.0625f,
            0.125f,  0.25f,  0.125f,
            0.0625f, 0.125f, 0.0625f
        };

        XorShift32 rng(rawParams.seed ^ 0x517CC1B7);
        for (int32_t d = 0; d < droplets; ++d) {
            float px = rng.range(1.0f, static_cast<float>(g - 2));
            float pz = rng.range(1.0f, static_cast<float>(g - 2));
            float dx = 0.0f;
            float dz = 0.0f;
            float speed = 1.0f;
            float water = 1.0f;
            float sediment = 0.0f;

            for (int32_t step = 0; step < kMaxSteps; ++step) {
                float gx = 0.0f, gz = 0.0f;
                const float oldH = sampleBilinearHeight(h.data(), g, px, pz, &gx, &gz);

                dx = dx * kInertia - gx * (1.0f - kInertia);
                dz = dz * kInertia - gz * (1.0f - kInertia);
                const float dirLen = std::sqrt(dx * dx + dz * dz);
                if (dirLen < 1e-5f) {
                    const float a = rng.range(0.0f, kTwoPi);
                    dx = std::cos(a);
                    dz = std::sin(a);
                } else {
                    dx /= dirLen;
                    dz /= dirLen;
                }

                const float nx = px + dx;
                const float nz = pz + dz;
                if (nx < 1.0f || nx >= static_cast<float>(g - 2) || nz < 1.0f || nz >= static_cast<float>(g - 2)) {
                    break;
                }

                const float newH = sampleBilinearHeight(h.data(), g, nx, nz, nullptr, nullptr);
                const float deltaH = newH - oldH;
                const float cap = std::max(-deltaH, 0.01f) * speed * water * kCapacityMult;

                const int32_t cx = std::min(g - 2, std::max(1, static_cast<int32_t>(std::lround(px))));
                const int32_t cz = std::min(g - 2, std::max(1, static_cast<int32_t>(std::lround(pz))));

                if (sediment > cap || deltaH > 0.0f) {
                    const float amount = (deltaH > 0.0f)
                        ? std::min(deltaH, sediment)
                        : (sediment - cap) * kDepositRate;
                    sediment -= amount;
                    for (int32_t oz = -1; oz <= 1; ++oz) {
                        for (int32_t ox = -1; ox <= 1; ++ox) {
                            const float w = kBrush[(oz + 1) * 3 + (ox + 1)];
                            h[static_cast<size_t>((cz + oz) * g + (cx + ox))] += amount * w;
                        }
                    }
                } else {
                    const float maxErode = std::max(0.0f, -deltaH);
                    const float amount = std::min((cap - sediment) * kErodeRate, maxErode * 0.99f + 0.002f * water);
                    for (int32_t oz = -1; oz <= 1; ++oz) {
                        for (int32_t ox = -1; ox <= 1; ++ox) {
                            const float w = kBrush[(oz + 1) * 3 + (ox + 1)];
                            float& cell = h[static_cast<size_t>((cz + oz) * g + (cx + ox))];
                            const float delta = std::min(cell, amount * w);
                            cell -= delta;
                            sediment += delta;
                        }
                    }
                }

                speed = std::sqrt(std::max(0.0f, speed * speed + std::max(0.0f, -deltaH) * kGravity));
                water *= kEvap;
                if (water < 0.01f) break;
                px = nx;
                pz = nz;
            }
        }
    }

    // 2. Thermal Talus-Slip Erosion
    if (thermalSteps > 0) {
        const float talusThreshold = std::tan(talusAngleDeg * kDegToRad) * cellStep;
        std::vector<float> deltaBuf(totalCells, 0.0f);
        static constexpr int32_t kNx[8] = {-1, 0, 1, -1, 1, -1, 0, 1};
        static constexpr int32_t kNz[8] = {-1, -1, -1, 0, 0, 1, 1, 1};
        static constexpr float kDistScale[8] = {1.4142f, 1.0f, 1.4142f, 1.0f, 1.0f, 1.4142f, 1.0f, 1.4142f};

        for (int32_t step = 0; step < thermalSteps; ++step) {
            std::fill(deltaBuf.begin(), deltaBuf.end(), 0.0f);
            for (int32_t z = 1; z < g - 1; ++z) {
                for (int32_t x = 1; x < g - 1; ++x) {
                    const size_t idx = static_cast<size_t>(z * g + x);
                    const float ch = h[idx];
                    float maxDiff = 0.0f;
                    float totalExcess = 0.0f;
                    float diffs[8];
                    for (int32_t n = 0; n < 8; ++n) {
                        const float nh = h[static_cast<size_t>((z + kNz[n]) * g + (x + kNx[n]))];
                        const float d = (ch - nh) - talusThreshold * kDistScale[n];
                        if (d > 0.0f) {
                            diffs[n] = d;
                            totalExcess += d;
                            if (d > maxDiff) maxDiff = d;
                        } else {
                            diffs[n] = 0.0f;
                        }
                    }
                    if (totalExcess > 1e-6f && maxDiff > 0.0f) {
                        const float moveAmount = 0.35f * maxDiff;
                        deltaBuf[idx] -= moveAmount;
                        for (int32_t n = 0; n < 8; ++n) {
                            if (diffs[n] > 0.0f) {
                                const size_t nIdx = static_cast<size_t>((z + kNz[n]) * g + (x + kNx[n]));
                                deltaBuf[nIdx] += moveAmount * (diffs[n] / totalExcess);
                            }
                        }
                    }
                }
            }
            for (size_t i = 0; i < totalCells; ++i) {
                h[i] = std::max(0.0f, h[i] + deltaBuf[i]);
            }
        }
    }

    // 3. Build Watertight Terrain Grid Mesh (CCW outward +Y normals & biome/gully vertexColors)
    float minH = std::numeric_limits<float>::infinity();
    float maxH = -std::numeric_limits<float>::infinity();
    for (float v : h) {
        if (v < minH) minH = v;
        if (v > maxH) maxH = v;
    }
    const float spanH = std::max(maxH - minH, 1e-4f);
    const float halfW = worldSize * 0.5f;

    out.vertices.reserve(totalCells * 3u);
    out.normals.reserve(totalCells * 3u);
    out.uvs.reserve(totalCells * 2u);
    out.vertexColors.reserve(totalCells * 3u);
    out.indices.reserve(static_cast<size_t>(g - 1) * static_cast<size_t>(g - 1) * 6u);
    out.heightfield = h;
    out.heightGridSize = g;

    const Vec3 colValley{0.24f, 0.42f, 0.18f};
    const Vec3 colGrass{0.31f, 0.49f, 0.22f};
    const Vec3 colCliff{0.44f, 0.42f, 0.39f};
    const Vec3 colGully{0.30f, 0.24f, 0.18f};
    const Vec3 colSnow{0.92f, 0.95f, 0.98f};

    for (int32_t z = 0; z < g; ++z) {
        const float vz = static_cast<float>(z) / static_cast<float>(g - 1);
        const float wz = -halfW + vz * worldSize;
        for (int32_t x = 0; x < g; ++x) {
            const float ux = static_cast<float>(x) / static_cast<float>(g - 1);
            const float wx = -halfW + ux * worldSize;
            const size_t idx = static_cast<size_t>(z * g + x);
            const float wy = h[idx];

            const float hL = h[static_cast<size_t>(z * g + std::max(0, x - 1))];
            const float hR = h[static_cast<size_t>(z * g + std::min(g - 1, x + 1))];
            const float hD = h[static_cast<size_t>(std::max(0, z - 1) * g + x)];
            const float hU = h[static_cast<size_t>(std::min(g - 1, z + 1) * g + x)];
            const Vec3 nrm = normalizeSafe({hL - hR, 2.0f * cellStep, hD - hU}, {0.0f, 1.0f, 0.0f});

            const float normH = clampf((wy - minH) / spanH, 0.0f, 1.0f);
            const float slope = 1.0f - clampf(nrm.y, 0.0f, 1.0f);
            const float eroded = clampf((initialH[idx] - wy) / std::max(heightScale * 0.18f, 0.05f), 0.0f, 1.0f);

            Vec3 col = lerpV3(colValley, colGrass, smoothstepf(0.10f, 0.50f, normH));
            col = lerpV3(col, colCliff, smoothstepf(0.22f, 0.52f, slope));
            col = lerpV3(col, colGully, eroded * 0.65f);
            const float snowMask = smoothstepf(0.68f, 0.88f, normH) * smoothstepf(0.42f, 0.72f, nrm.y);
            col = lerpV3(col, colSnow, snowMask);

            pushVert(out, {wx, wy, wz}, nrm, ux, vz, col);
        }
    }

    for (int32_t z = 0; z < g - 1; ++z) {
        for (int32_t x = 0; x < g - 1; ++x) {
            const int32_t i00 = z * g + x;
            const int32_t i10 = i00 + 1;
            const int32_t i01 = i00 + g;
            const int32_t i11 = i01 + 1;
            // Strict CCW winding facing +Y
            pushTri(out, i00, i01, i10);
            pushTri(out, i10, i01, i11);
        }
    }

    return out;
}

NatureMeshOutput growTreePro(const TreeGrowParams& rawParams) {
    NatureMeshOutput out;
    const int32_t species = std::max(0, std::min(4, rawParams.speciesId));
    const float height = clampf(rawParams.height, 1.5f, 25.0f);
    const float crownR = clampf(rawParams.crownRadius, 0.8f, 12.0f);
    const float trunkR = clampf(rawParams.trunkRadius, 0.08f, 2.0f);
    const int32_t attractorCount = std::max(kMinAttractors, std::min(kMaxAttractors, rawParams.attractors));
    const float leafDensity = clampf(rawParams.leafDensity, 0.0f, 1.0f);
    XorShift32 rng(rawParams.seed ^ (species * 2654435761));

    struct SkelNode {
        Vec3 pos;
        int32_t parent;
        float radius;
        bool isTip;
        Vec3 growDir;
        int32_t pullCount;
        std::vector<int32_t> children;
    };

    struct Attractor {
        Vec3 pos;
        bool active;
    };

    Vec3 barkDark{0.26f, 0.17f, 0.11f};
    Vec3 barkLight{0.42f, 0.30f, 0.21f};
    Vec3 leafDark{0.16f, 0.34f, 0.12f};
    Vec3 leafLight{0.34f, 0.56f, 0.20f};
    if (species == 1) { // pine
        barkDark = {0.24f, 0.15f, 0.10f}; barkLight = {0.38f, 0.26f, 0.18f};
        leafDark = {0.09f, 0.24f, 0.13f}; leafLight = {0.18f, 0.39f, 0.20f};
    } else if (species == 2) { // banyan
        barkDark = {0.28f, 0.22f, 0.16f}; barkLight = {0.46f, 0.38f, 0.29f};
        leafDark = {0.14f, 0.33f, 0.11f}; leafLight = {0.29f, 0.52f, 0.18f};
    } else if (species == 3) { // willow
        barkDark = {0.27f, 0.20f, 0.14f}; barkLight = {0.42f, 0.34f, 0.24f};
        leafDark = {0.22f, 0.39f, 0.15f}; leafLight = {0.44f, 0.62f, 0.24f};
    } else if (species == 4) { // palm
        barkDark = {0.34f, 0.25f, 0.16f}; barkLight = {0.50f, 0.38f, 0.25f};
        leafDark = {0.18f, 0.38f, 0.13f}; leafLight = {0.36f, 0.60f, 0.22f};
    }

    // Palm special curved trunk + radial fronds (clean biological morphology)
    if (species == 4) {
        const int32_t segs = 12;
        const float leanX = rng.range(-0.18f, 0.18f) * height;
        const float leanZ = rng.range(-0.18f, 0.18f) * height;
        Vec3 prev{0.0f, 0.0f, 0.0f};
        for (int32_t i = 1; i <= segs; ++i) {
            const float t0 = static_cast<float>(i - 1) / static_cast<float>(segs);
            const float t1 = static_cast<float>(i) / static_cast<float>(segs);
            const float curve = t1 * t1;
            const Vec3 cur{leanX * curve, height * t1, leanZ * curve};
            const float r0 = trunkR * lerpf(1.45f, 0.42f, t0) * (1.0f + 0.06f * std::sin(t0 * 24.0f));
            const float r1 = trunkR * lerpf(1.45f, 0.42f, t1) * (1.0f + 0.06f * std::sin(t1 * 24.0f));
            addTaperedTubeSegment(out, prev, cur, r0, r1, 8, t0 * 3.0f, t1 * 3.0f, lerpV3(barkDark, barkLight, t0), lerpV3(barkDark, barkLight, t1));
            prev = cur;
        }
        const int32_t frondCount = 9;
        for (int32_t f = 0; f < frondCount; ++f) {
            const float yaw = (static_cast<float>(f) / static_cast<float>(frondCount)) * kTwoPi + rng.range(-0.18f, 0.18f);
            const float fLen = crownR * rng.range(0.85f, 1.15f);
            const float lift = rng.range(0.25f, 0.65f);
            const Vec3 dir{std::cos(yaw), 0.0f, std::sin(yaw)};
            Vec3 fp = prev;
            for (int32_t s = 1; s <= 4; ++s) {
                const float st = static_cast<float>(s) / 4.0f;
                const float dy = lift * st - st * st * 0.92f;
                const Vec3 next = add(prev, {dir.x * fLen * st, dy * fLen * 0.55f, dir.z * fLen * st});
                addTaperedTubeSegment(out, fp, next, trunkR * 0.14f * (1.0f - st * 0.6f), trunkR * 0.06f, 5, st, st + 0.25f, barkLight, leafDark);
                if (leafDensity > 0.05f) {
                    addLeafDiamondCluster(out, next, {0.0f, 0.2f, 0.0f}, crownR * 0.28f * (0.6f + 0.5f * leafDensity), leafDark, leafLight, rng);
                }
                fp = next;
            }
        }
        return out;
    }

    // 1. Seed species-specific Space Colonization crown attractors
    std::vector<Attractor> attractors;
    attractors.reserve(static_cast<size_t>(attractorCount));
    const float crownBaseY = height * (species == 1 ? 0.20f : (species == 2 ? 0.34f : 0.38f));
    const float crownSpanY = std::max(0.8f, height - crownBaseY);

    for (int32_t i = 0; i < attractorCount; ++i) {
        Vec3 p;
        if (species == 1) { // conical pine spire
            const float u = rng.next01();
            const float y = crownBaseY + u * crownSpanY;
            const float coneR = crownR * (1.0f - u * 0.88f) * std::sqrt(rng.next01());
            const float ang = rng.range(0.0f, kTwoPi);
            p = {std::cos(ang) * coneR, y, std::sin(ang) * coneR};
        } else if (species == 2) { // wide banyan umbrella
            const float ang = rng.range(0.0f, kTwoPi);
            const float r = crownR * 1.25f * std::pow(rng.next01(), 0.45f);
            const float y = crownBaseY + crownSpanY * rng.range(0.32f, 0.98f);
            p = {std::cos(ang) * r, y, std::sin(ang) * r};
        } else { // oak dome / willow weeping dome
            float rx = 0.0f, ry = 0.0f, rz = 0.0f;
            for (int32_t tries = 0; tries < 8; ++tries) {
                rx = rng.range(-1.0f, 1.0f);
                ry = rng.range(-0.6f, 1.0f);
                rz = rng.range(-1.0f, 1.0f);
                if (rx * rx + ry * ry + rz * rz <= 1.0f) break;
            }
            const float yNorm = (ry + 0.6f) / 1.6f;
            p = {rx * crownR, crownBaseY + yNorm * crownSpanY, rz * crownR};
        }
        attractors.push_back({p, true});
    }

    // 2. Grow initial trunk skeleton up to crown entry
    std::vector<SkelNode> nodes;
    nodes.reserve(static_cast<size_t>(attractorCount) * 2u + 32u);
    const float stepLen = clampf(height * 0.068f, 0.16f, 0.72f);
    const float di = std::max(crownR * 1.25f, stepLen * 4.2f);
    const float dk = std::max(stepLen * 1.15f, 0.18f);

    nodes.push_back({{0.0f, 0.0f, 0.0f}, -1, trunkR, true, {0.0f, 1.0f, 0.0f}, 0, {}});
    int32_t trunkSteps = std::max(2, static_cast<int32_t>(std::ceil(crownBaseY / stepLen)));
    for (int32_t s = 0; s < trunkSteps; ++s) {
        const int32_t pIdx = static_cast<int32_t>(nodes.size()) - 1;
        const Vec3 nextPos{
            nodes[static_cast<size_t>(pIdx)].pos.x + rng.range(-0.04f, 0.04f) * stepLen,
            nodes[static_cast<size_t>(pIdx)].pos.y + stepLen,
            nodes[static_cast<size_t>(pIdx)].pos.z + rng.range(-0.04f, 0.04f) * stepLen
        };
        const int32_t nIdx = static_cast<int32_t>(nodes.size());
        nodes.push_back({nextPos, pIdx, trunkR * 0.8f, true, {0.0f, 1.0f, 0.0f}, 0, {}});
        nodes[static_cast<size_t>(pIdx)].children.push_back(nIdx);
        nodes[static_cast<size_t>(pIdx)].isTip = false;
    }

    // 3. Space Colonization iterative branching
    const Vec3 biasDir = (species == 3) ? Vec3{0.0f, -0.35f, 0.0f} : Vec3{0.0f, 0.22f, 0.0f};
    const int32_t maxIters = 56;
    const size_t maxNodes = 650u;
    for (int32_t iter = 0; iter < maxIters && nodes.size() < maxNodes; ++iter) {
        for (auto& nd : nodes) {
            nd.growDir = {0.0f, 0.0f, 0.0f};
            nd.pullCount = 0;
        }
        bool anyActive = false;
        for (auto& at : attractors) {
            if (!at.active) continue;
            float bestD = di;
            int32_t bestIdx = -1;
            for (size_t ni = 0; ni < nodes.size(); ++ni) {
                const float d = length(sub(at.pos, nodes[ni].pos));
                if (d < dk) {
                    at.active = false;
                    bestIdx = -1;
                    break;
                }
                if (d < bestD) {
                    bestD = d;
                    bestIdx = static_cast<int32_t>(ni);
                }
            }
            if (bestIdx >= 0) {
                anyActive = true;
                SkelNode& target = nodes[static_cast<size_t>(bestIdx)];
                target.growDir = add(target.growDir, normalizeSafe(sub(at.pos, target.pos)));
                target.pullCount++;
            }
        }
        if (!anyActive) break;

        const size_t prevCount = nodes.size();
        bool addedAny = false;
        for (size_t ni = 0; ni < prevCount && nodes.size() < maxNodes; ++ni) {
            if (nodes[ni].pullCount <= 0) continue;
            const Vec3 avgDir = normalizeSafe(add(mul(nodes[ni].growDir, 1.0f / static_cast<float>(nodes[ni].pullCount)), biasDir));
            const Vec3 newPos = add(nodes[ni].pos, mul(avgDir, stepLen));
            // Skip near-duplicate branch positions
            bool tooClose = false;
            for (size_t c = 0; c < nodes[ni].children.size(); ++c) {
                if (length(sub(nodes[static_cast<size_t>(nodes[ni].children[c])].pos, newPos)) < stepLen * 0.25f) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) continue;
            const int32_t newIdx = static_cast<int32_t>(nodes.size());
            nodes.push_back({newPos, static_cast<int32_t>(ni), trunkR * 0.08f, true, {0.0f, 1.0f, 0.0f}, 0, {}});
            nodes[ni].children.push_back(newIdx);
            nodes[ni].isTip = false;
            addedAny = true;
        }
        if (!addedAny) break;
    }

    // 4. Leonardo da Vinci Pipe-Model bottom-up thickness propagation (r^2.5)
    const float tipR = std::max(0.014f, trunkR * 0.08f);
    for (int32_t ni = static_cast<int32_t>(nodes.size()) - 1; ni >= 0; --ni) {
        SkelNode& nd = nodes[static_cast<size_t>(ni)];
        if (nd.children.empty()) {
            nd.radius = tipR;
        } else {
            double accum = 0.0;
            for (int32_t ci : nd.children) {
                accum += std::pow(static_cast<double>(nodes[static_cast<size_t>(ci)].radius), 2.5);
            }
            nd.radius = clampf(static_cast<float>(std::pow(std::max(accum, 1e-12), 0.4)), tipR, trunkR * 1.15f);
        }
    }
    // Root flare at ground anchor
    if (!nodes.empty()) {
        nodes[0].radius = std::max(nodes[0].radius, trunkR * 1.45f);
    }

    // 5. Emit tapered branch tubes & optional banyan aerial roots + leaf clusters
    for (size_t ni = 1; ni < nodes.size(); ++ni) {
        const SkelNode& child = nodes[ni];
        const SkelNode& par = nodes[static_cast<size_t>(child.parent)];
        const int32_t sides = (child.radius > trunkR * 0.45f) ? 8 : 6;
        const float hNorm0 = clampf(par.pos.y / height, 0.0f, 1.0f);
        const float hNorm1 = clampf(child.pos.y / height, 0.0f, 1.0f);
        addTaperedTubeSegment(
            out,
            par.pos,
            child.pos,
            par.radius,
            child.radius,
            sides,
            hNorm0 * 3.0f,
            hNorm1 * 3.0f,
            lerpV3(barkDark, barkLight, hNorm0),
            lerpV3(barkDark, barkLight, hNorm1)
        );
    }

    // Banyan aerial roots from mid-canopy spreading limbs down to ground y=0
    if (species == 2) {
        int32_t rootsPlaced = 0;
        for (size_t ni = 3; ni < nodes.size() && rootsPlaced < 6; ++ni) {
            const Vec3 p = nodes[ni].pos;
            const float rHoriz = std::sqrt(p.x * p.x + p.z * p.z);
            if (p.y > crownBaseY * 0.9f && p.y < height * 0.72f && rHoriz > crownR * 0.42f && rng.next01() < 0.25f) {
                const Vec3 gPt{p.x * 0.92f, 0.0f, p.z * 0.92f};
                addTaperedTubeSegment(out, p, gPt, trunkR * 0.14f, trunkR * 0.19f, 5, 0.0f, 1.0f, barkDark, barkLight);
                rootsPlaced++;
            }
        }
    }

    if (leafDensity > 0.02f) {
        const float leafScale = clampf(crownR * (species == 1 ? 0.22f : 0.30f) * (0.55f + 0.65f * leafDensity), 0.18f, 1.45f);
        for (size_t ni = 0; ni < nodes.size(); ++ni) {
            const SkelNode& nd = nodes[ni];
            if (nd.pos.y < crownBaseY * 0.85f) continue;
            const bool emit = nd.isTip || (nd.children.size() == 1 && rng.next01() < leafDensity * 0.45f);
            if (!emit) continue;
            addLeafDiamondCluster(out, nd.pos, biasDir, leafScale, leafDark, leafLight, rng);
            if (species == 3 && nd.isTip && leafDensity > 0.4f) {
                // Hanging willow leaf drape
                Vec3 drape = nd.pos;
                for (int32_t k = 0; k < 2; ++k) {
                    drape.y -= leafScale * 0.9f;
                    addLeafDiamondCluster(out, drape, {0.0f, -0.6f, 0.0f}, leafScale * 0.78f, leafDark, leafLight, rng);
                }
            }
        }
    }

    return out;
}

NatureMeshOutput buildWindGrassField(
    const WindGrassParams& rawParams,
    const float* optionalTerrainHeights,
    int32_t optionalTerrainCount
) {
    NatureMeshOutput out;
    const float width = clampf(rawParams.width, 0.5f, 200.0f);
    const float depth = clampf(rawParams.depth, 0.5f, 200.0f);
    const int32_t bladeCount = std::max(kMinGrassBlades, std::min(kMaxGrassBlades, rawParams.bladeCount));
    const float baseH = clampf(rawParams.bladeHeight, 0.08f, 1.5f);
    const float baseW = clampf(rawParams.bladeWidth, 0.01f, 0.12f);
    const float windLean = clampf(rawParams.windLean, 0.0f, 1.0f);

    const bool hasTerrain = optionalTerrainHeights != nullptr &&
                            rawParams.terrainGridSize >= kMinGrid &&
                            optionalTerrainCount >= rawParams.terrainGridSize * rawParams.terrainGridSize;
    const int32_t tg = hasTerrain ? rawParams.terrainGridSize : 0;
    const float tws = std::max(rawParams.terrainWorldSize, 1e-4f);

    out.vertices.reserve(static_cast<size_t>(bladeCount) * 7u * 3u);
    out.normals.reserve(static_cast<size_t>(bladeCount) * 7u * 3u);
    out.uvs.reserve(static_cast<size_t>(bladeCount) * 7u * 2u);
    out.vertexColors.reserve(static_cast<size_t>(bladeCount) * 7u * 3u);
    out.indices.reserve(static_cast<size_t>(bladeCount) * 5u * 3u);

    XorShift32 rng(rawParams.seed ^ 0x27D4EB2D);
    const float halfW = width * 0.5f;
    const float halfD = depth * 0.5f;

    for (int32_t b = 0; b < bladeCount; ++b) {
        const float lx = rng.range(-halfW, halfW);
        const float lz = rng.range(-halfD, halfD);
        float ly = 0.0f;
        Vec3 surfN{0.0f, 1.0f, 0.0f};
        if (hasTerrain) {
            const float gx = ((lx - rawParams.terrainOriginX) / tws + 0.5f) * static_cast<float>(tg - 1);
            const float gz = ((lz - rawParams.terrainOriginZ) / tws + 0.5f) * static_cast<float>(tg - 1);
            float dHx = 0.0f, dHz = 0.0f;
            const float sampled = sampleBilinearHeight(optionalTerrainHeights, tg, gx, gz, &dHx, &dHz);
            ly = rawParams.terrainOriginY + sampled;
            const float cell = tws / static_cast<float>(tg - 1);
            surfN = normalizeSafe({-dHx, cell, -dHz}, {0.0f, 1.0f, 0.0f});
        }

        const float yaw = rng.range(0.0f, kTwoPi);
        const float h = baseH * rng.range(0.65f, 1.38f);
        const float w = baseW * rng.range(0.75f, 1.25f);
        const float bend = h * (0.14f + windLean * 0.45f) * rng.range(0.75f, 1.25f);
        const Vec3 side{std::cos(yaw), 0.0f, std::sin(yaw)};
        const Vec3 windDir = normalizeSafe({0.85f + rng.range(-0.18f, 0.18f), 0.0f, 0.35f + rng.range(-0.18f, 0.18f)});

        const float greenShift = rng.range(-0.06f, 0.08f);
        const Vec3 baseTint{clampf(0.24f + greenShift * 0.4f, 0.0f, 1.0f), clampf(0.46f + greenShift, 0.0f, 1.0f), 0.16f};
        const Vec3 rootCol = mul(baseTint, 0.45f);
        const Vec3 mid1Col = mul(baseTint, 0.72f);
        const Vec3 mid2Col = mul(baseTint, 0.96f);
        const Vec3 tipCol{clampf(baseTint.x * 1.15f + 0.06f, 0.0f, 1.0f), clampf(baseTint.y * 1.15f + 0.04f, 0.0f, 1.0f), clampf(baseTint.z * 1.15f, 0.0f, 1.0f)};

        const Vec3 nBlade = normalizeSafe(add(surfN, mul(windDir, 0.25f)));
        const int32_t vBase = static_cast<int32_t>(out.vertices.size() / 3u);

        const float w0 = w * 0.5f;
        const float w1 = w * 0.38f;
        const float w2 = w * 0.20f;

        const Vec3 p0{lx, ly, lz};
        const Vec3 p1{lx + windDir.x * bend * 0.16f, ly + h * 0.33f, lz + windDir.z * bend * 0.16f};
        const Vec3 p2{lx + windDir.x * bend * 0.52f, ly + h * 0.67f, lz + windDir.z * bend * 0.52f};
        const Vec3 pTip{lx + windDir.x * bend, ly + h, lz + windDir.z * bend};

        pushVert(out, sub(p0, mul(side, w0)), nBlade, 0.0f, 0.0f, rootCol);
        pushVert(out, add(p0, mul(side, w0)), nBlade, 1.0f, 0.0f, rootCol);
        pushVert(out, sub(p1, mul(side, w1)), nBlade, 0.1f, 0.33f, mid1Col);
        pushVert(out, add(p1, mul(side, w1)), nBlade, 0.9f, 0.33f, mid1Col);
        pushVert(out, sub(p2, mul(side, w2)), nBlade, 0.25f, 0.67f, mid2Col);
        pushVert(out, add(p2, mul(side, w2)), nBlade, 0.75f, 0.67f, mid2Col);
        pushVert(out, pTip, nBlade, 0.5f, 1.0f, tipCol);

        // 3-segment blade = 5 CCW triangles
        pushTri(out, vBase + 0, vBase + 1, vBase + 2);
        pushTri(out, vBase + 1, vBase + 3, vBase + 2);
        pushTri(out, vBase + 2, vBase + 3, vBase + 4);
        pushTri(out, vBase + 3, vBase + 5, vBase + 4);
        pushTri(out, vBase + 4, vBase + 5, vBase + 6);
    }

    return out;
}

} // namespace draftrig::world_nature

extern "C" {

JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_model_NativeWorldNatureBridge_nativeErodeTerrain(
    JNIEnv* env,
    jclass /*clazz*/,
    jint gridSize,
    jfloat worldSize,
    jfloat heightScale,
    jint droplets,
    jint thermalSteps,
    jfloat talusAngleDeg,
    jint seed,
    jfloatArray optionalInputHeights
) {
    draftrig::world_nature::TerrainErodeParams params;
    params.gridSize = static_cast<int32_t>(gridSize);
    params.worldSize = worldSize;
    params.heightScale = heightScale;
    params.droplets = static_cast<int32_t>(droplets);
    params.thermalSteps = static_cast<int32_t>(thermalSteps);
    params.talusAngleDeg = talusAngleDeg;
    params.seed = static_cast<int32_t>(seed);

    std::vector<float> inH;
    const float* inPtr = nullptr;
    int32_t inCount = 0;
    if (optionalInputHeights != nullptr) {
        const jsize len = env->GetArrayLength(optionalInputHeights);
        if (len > 0) {
            inH.resize(static_cast<size_t>(len));
            env->GetFloatArrayRegion(optionalInputHeights, 0, len, inH.data());
            inPtr = inH.data();
            inCount = static_cast<int32_t>(len);
        }
    }

    const auto mesh = draftrig::world_nature::erodeTerrainAndBuildMesh(params, inPtr, inCount);
    return draftrig::world_nature::packNatureMeshToBytes(env, mesh);
}

JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_model_NativeWorldNatureBridge_nativeGrowTreePro(
    JNIEnv* env,
    jclass /*clazz*/,
    jint speciesId,
    jfloat height,
    jfloat crownRadius,
    jfloat trunkRadius,
    jint attractors,
    jfloat leafDensity,
    jint seed
) {
    draftrig::world_nature::TreeGrowParams params;
    params.speciesId = static_cast<int32_t>(speciesId);
    params.height = height;
    params.crownRadius = crownRadius;
    params.trunkRadius = trunkRadius;
    params.attractors = static_cast<int32_t>(attractors);
    params.leafDensity = leafDensity;
    params.seed = static_cast<int32_t>(seed);

    const auto mesh = draftrig::world_nature::growTreePro(params);
    return draftrig::world_nature::packNatureMeshToBytes(env, mesh);
}

JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_model_NativeWorldNatureBridge_nativeBuildWindGrass(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloat width,
    jfloat depth,
    jint bladeCount,
    jfloat bladeHeight,
    jfloat bladeWidth,
    jfloat windLean,
    jint seed,
    jfloatArray terrainHeights,
    jint terrainGridSize,
    jfloat terrainWorldSize,
    jfloat terrainOriginX,
    jfloat terrainOriginY,
    jfloat terrainOriginZ
) {
    draftrig::world_nature::WindGrassParams params;
    params.width = width;
    params.depth = depth;
    params.bladeCount = static_cast<int32_t>(bladeCount);
    params.bladeHeight = bladeHeight;
    params.bladeWidth = bladeWidth;
    params.windLean = windLean;
    params.seed = static_cast<int32_t>(seed);
    params.terrainGridSize = static_cast<int32_t>(terrainGridSize);
    params.terrainWorldSize = terrainWorldSize;
    params.terrainOriginX = terrainOriginX;
    params.terrainOriginY = terrainOriginY;
    params.terrainOriginZ = terrainOriginZ;

    std::vector<float> tH;
    const float* tPtr = nullptr;
    int32_t tCount = 0;
    if (terrainHeights != nullptr && terrainGridSize >= draftrig::world_nature::kMinGrid) {
        const jsize len = env->GetArrayLength(terrainHeights);
        if (len >= terrainGridSize * terrainGridSize) {
            tH.resize(static_cast<size_t>(len));
            env->GetFloatArrayRegion(terrainHeights, 0, len, tH.data());
            tPtr = tH.data();
            tCount = static_cast<int32_t>(len);
        }
    }

    const auto mesh = draftrig::world_nature::buildWindGrassField(params, tPtr, tCount);
    return draftrig::world_nature::packNatureMeshToBytes(env, mesh);
}

} // extern "C"
