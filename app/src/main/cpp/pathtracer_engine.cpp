#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <thread>
#include <vector>

namespace draftrig_pt {

static constexpr float kPi = 3.14159265358979323846f;
static constexpr float kInvPi = 1.0f / kPi;
static constexpr float kInf = 1e30f;
static constexpr float kEps = 1e-4f;
static constexpr int kMaxLights = 8;
static constexpr int kMaxStack = 64;
static constexpr int kSahBins = 8;
static constexpr int kTileSize = 16;

struct Vec3 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;

    Vec3() = default;
    Vec3(float x_, float y_, float z_) : x(x_), y(y_), z(z_) {}

    Vec3 operator+(const Vec3& b) const { return Vec3(x + b.x, y + b.y, z + b.z); }
    Vec3 operator-(const Vec3& b) const { return Vec3(x - b.x, y - b.y, z - b.z); }
    Vec3 operator*(float s) const { return Vec3(x * s, y * s, z * s); }
    Vec3 operator*(const Vec3& b) const { return Vec3(x * b.x, y * b.y, z * b.z); }
    Vec3 operator/(float s) const { return Vec3(x / s, y / s, z / s); }
    Vec3 operator-() const { return Vec3(-x, -y, -z); }

    Vec3& operator+=(const Vec3& b) {
        x += b.x;
        y += b.y;
        z += b.z;
        return *this;
    }

    Vec3& operator*=(const Vec3& b) {
        x *= b.x;
        y *= b.y;
        z *= b.z;
        return *this;
    }

    float at(int axis) const {
        return axis == 0 ? x : (axis == 1 ? y : z);
    }
};

static inline float dot(const Vec3& a, const Vec3& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

static inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return Vec3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    );
}

static inline float lengthSq(const Vec3& v) {
    return dot(v, v);
}

static inline float length(const Vec3& v) {
    return std::sqrt(lengthSq(v));
}

static inline Vec3 normalize(const Vec3& v) {
    const float lenSq = lengthSq(v);
    if (!std::isfinite(lenSq) || lenSq <= 1e-12f) {
        return Vec3(0.0f, 1.0f, 0.0f);
    }
    const float inv = 1.0f / std::sqrt(lenSq);
    return Vec3(v.x * inv, v.y * inv, v.z * inv);
}

static inline float clamp01(float v) {
    if (!std::isfinite(v)) return 0.0f;
    return v < 0.0f ? 0.0f : (v > 1.0f ? 1.0f : v);
}

static inline float clampF(float v, float lo, float hi) {
    if (!std::isfinite(v)) return lo;
    return v < lo ? lo : (v > hi ? hi : v);
}

static inline float luminance(const Vec3& c) {
    return 0.2126f * c.x + 0.7152f * c.y + 0.0722f * c.z;
}

static inline Vec3 clampRadiance(const Vec3& c, float maxVal) {
    return Vec3(
        clampF(c.x, 0.0f, maxVal),
        clampF(c.y, 0.0f, maxVal),
        clampF(c.z, 0.0f, maxVal)
    );
}

static inline Vec3 vmin(const Vec3& a, const Vec3& b) {
    return Vec3(std::min(a.x, b.x), std::min(a.y, b.y), std::min(a.z, b.z));
}

static inline Vec3 vmax(const Vec3& a, const Vec3& b) {
    return Vec3(std::max(a.x, b.x), std::max(a.y, b.y), std::max(a.z, b.z));
}

struct Aabb {
    Vec3 bmin = Vec3(kInf, kInf, kInf);
    Vec3 bmax = Vec3(-kInf, -kInf, -kInf);

    void grow(const Vec3& p) {
        bmin = vmin(bmin, p);
        bmax = vmax(bmax, p);
    }

    void grow(const Aabb& o) {
        bmin = vmin(bmin, o.bmin);
        bmax = vmax(bmax, o.bmax);
    }

    float surfaceArea() const {
        const Vec3 e = bmax - bmin;
        if (e.x < 0.0f || e.y < 0.0f || e.z < 0.0f) return 0.0f;
        return 2.0f * (e.x * e.y + e.y * e.z + e.z * e.x);
    }
};

struct Ray {
    Vec3 orig;
    Vec3 dir;
    Vec3 invDir;

    Ray(const Vec3& o, const Vec3& d) : orig(o), dir(d) {
        const float eps = 1e-8f;
        invDir = Vec3(
            1.0f / (std::fabs(d.x) > eps ? d.x : (d.x >= 0.0f ? eps : -eps)),
            1.0f / (std::fabs(d.y) > eps ? d.y : (d.y >= 0.0f ? eps : -eps)),
            1.0f / (std::fabs(d.z) > eps ? d.z : (d.z >= 0.0f ? eps : -eps))
        );
    }
};

struct Tri {
    Vec3 v0;
    Vec3 e1;
    Vec3 e2;
    Vec3 n0;
    Vec3 n1;
    Vec3 n2;
    Vec3 centroid;
    Aabb bounds;
    int matIdx = 0;
};

struct Material {
    Vec3 baseColor = Vec3(0.8f, 0.8f, 0.8f);
    float roughness = 0.45f;
    float metallic = 0.0f;
    float clearcoat = 0.0f;
    float transmission = 0.0f;
    float emissive = 0.0f;
    float ior = 1.45f;
};

struct Light {
    Vec3 pos;
    Vec3 color = Vec3(1.0f, 1.0f, 1.0f);
    float intensity = 1.0f;
    float radius = 0.35f;
};

struct BvhNode {
    Aabb bounds;
    int left = -1;   // internal: left child index; leaf: first tri offset in triIndices
    int right = -1;  // internal: right child index
    int count = 0;   // 0 = internal node, >0 = leaf tri count
};

struct HitInfo {
    float t = kInf;
    float u = 0.0f;
    float v = 0.0f;
    int triIdx = -1;
};

struct Rng {
    uint64_t state = 0x853c49e6748fea9bULL;
    uint64_t inc = 0xda3e39cb94b95bdbULL;

    void seed(uint32_t x, uint32_t y, uint32_t sample) {
        state = 0ULL;
        const uint64_t s0 = static_cast<uint64_t>(x) * 1973ULL +
                            static_cast<uint64_t>(y) * 9277ULL +
                            static_cast<uint64_t>(sample) * 26699ULL + 1ULL;
        inc = ((s0 << 1u) | 1ULL);
        nextU32();
        state += s0;
        nextU32();
    }

    uint32_t nextU32() {
        const uint64_t old = state;
        state = old * 6364136223846793005ULL + inc;
        const uint32_t xorshifted = static_cast<uint32_t>(((old >> 18u) ^ old) >> 27u);
        const uint32_t rot = static_cast<uint32_t>(old >> 59u);
        return (xorshifted >> rot) | (xorshifted << ((0u - rot) & 31u));
    }

    float nextF() {
        return static_cast<float>(nextU32() >> 8u) * (1.0f / 16777216.0f);
    }
};

static inline bool intersectAabb(const Aabb& box, const Ray& r, float tMax, float& tOut) {
    float t0 = (box.bmin.x - r.orig.x) * r.invDir.x;
    float t1 = (box.bmax.x - r.orig.x) * r.invDir.x;
    if (t0 > t1) std::swap(t0, t1);
    float tmin = t0;
    float tmax = t1;

    t0 = (box.bmin.y - r.orig.y) * r.invDir.y;
    t1 = (box.bmax.y - r.orig.y) * r.invDir.y;
    if (t0 > t1) std::swap(t0, t1);
    tmin = std::max(tmin, t0);
    tmax = std::min(tmax, t1);

    t0 = (box.bmin.z - r.orig.z) * r.invDir.z;
    t1 = (box.bmax.z - r.orig.z) * r.invDir.z;
    if (t0 > t1) std::swap(t0, t1);
    tmin = std::max(tmin, t0);
    tmax = std::min(tmax, t1);

    if (tmax >= std::max(tmin, 0.0f) && tmin <= tMax) {
        tOut = std::max(tmin, 0.0f);
        return true;
    }
    return false;
}

static inline bool intersectTri(const Tri& tri, const Ray& r, float tMax, float& tOut, float& uOut, float& vOut) {
    const Vec3 pvec = cross(r.dir, tri.e2);
    const float det = dot(tri.e1, pvec);
    if (std::fabs(det) < 1e-8f) return false;
    const float invDet = 1.0f / det;
    const Vec3 tvec = r.orig - tri.v0;
    const float u = dot(tvec, pvec) * invDet;
    if (u < 0.0f || u > 1.0f) return false;
    const Vec3 qvec = cross(tvec, tri.e1);
    const float v = dot(r.dir, qvec) * invDet;
    if (v < 0.0f || u + v > 1.0f) return false;
    const float t = dot(tri.e2, qvec) * invDet;
    if (t > kEps && t < tMax) {
        tOut = t;
        uOut = u;
        vOut = v;
        return true;
    }
    return false;
}

class SahBvh {
public:
    std::vector<Tri> tris;
    std::vector<int> triIndices;
    std::vector<BvhNode> nodes;

    void build(std::vector<Tri>&& inputTris) {
        tris = std::move(inputTris);
        triIndices.resize(tris.size());
        for (size_t i = 0; i < tris.size(); ++i) {
            triIndices[i] = static_cast<int>(i);
        }
        nodes.clear();
        if (tris.empty()) return;
        nodes.reserve(tris.size() * 2u);
        buildRecursive(0, static_cast<int>(tris.size()), 0);
    }

    bool intersect(const Ray& r, HitInfo& hit) const {
        if (nodes.empty()) return false;
        hit.t = kInf;
        hit.triIdx = -1;

        int stack[kMaxStack];
        int sp = 0;
        stack[sp++] = 0;

        while (sp > 0) {
            const int nodeIdx = stack[--sp];
            const BvhNode& node = nodes[static_cast<size_t>(nodeIdx)];
            float boxT = 0.0f;
            if (!intersectAabb(node.bounds, r, hit.t, boxT)) continue;

            if (node.count > 0) {
                const int end = node.left + node.count;
                for (int i = node.left; i < end; ++i) {
                    const int ti = triIndices[static_cast<size_t>(i)];
                    float t = 0.0f;
                    float u = 0.0f;
                    float v = 0.0f;
                    if (intersectTri(tris[static_cast<size_t>(ti)], r, hit.t, t, u, v)) {
                        hit.t = t;
                        hit.u = u;
                        hit.v = v;
                        hit.triIdx = ti;
                    }
                }
            } else {
                const int c0 = node.left;
                const int c1 = node.right;
                float t0 = kInf;
                float t1 = kInf;
                const bool h0 = intersectAabb(nodes[static_cast<size_t>(c0)].bounds, r, hit.t, t0);
                const bool h1 = intersectAabb(nodes[static_cast<size_t>(c1)].bounds, r, hit.t, t1);
                if (h0 && h1) {
                    if (t0 < t1) {
                        if (sp < kMaxStack) stack[sp++] = c1;
                        if (sp < kMaxStack) stack[sp++] = c0;
                    } else {
                        if (sp < kMaxStack) stack[sp++] = c0;
                        if (sp < kMaxStack) stack[sp++] = c1;
                    }
                } else if (h0) {
                    if (sp < kMaxStack) stack[sp++] = c0;
                } else if (h1) {
                    if (sp < kMaxStack) stack[sp++] = c1;
                }
            }
        }
        return hit.triIdx >= 0;
    }

    bool occluded(const Ray& r, float maxT) const {
        if (nodes.empty()) return false;
        int stack[kMaxStack];
        int sp = 0;
        stack[sp++] = 0;

        while (sp > 0) {
            const int nodeIdx = stack[--sp];
            const BvhNode& node = nodes[static_cast<size_t>(nodeIdx)];
            float boxT = 0.0f;
            if (!intersectAabb(node.bounds, r, maxT, boxT)) continue;

            if (node.count > 0) {
                const int end = node.left + node.count;
                for (int i = node.left; i < end; ++i) {
                    const int ti = triIndices[static_cast<size_t>(i)];
                    float t = 0.0f;
                    float u = 0.0f;
                    float v = 0.0f;
                    if (intersectTri(tris[static_cast<size_t>(ti)], r, maxT, t, u, v)) {
                        return true;
                    }
                }
            } else {
                if (sp < kMaxStack) stack[sp++] = node.left;
                if (sp < kMaxStack) stack[sp++] = node.right;
            }
        }
        return false;
    }

private:
    int buildRecursive(int start, int end, int depth) {
        const int nodeIdx = static_cast<int>(nodes.size());
        nodes.push_back(BvhNode{});

        Aabb fullBounds;
        Aabb centBounds;
        for (int i = start; i < end; ++i) {
            const Tri& t = tris[static_cast<size_t>(triIndices[static_cast<size_t>(i)])];
            fullBounds.grow(t.bounds);
            centBounds.grow(t.centroid);
        }
        nodes[static_cast<size_t>(nodeIdx)].bounds = fullBounds;

        const int count = end - start;
        if (count <= 4 || depth >= 48) {
            nodes[static_cast<size_t>(nodeIdx)].left = start;
            nodes[static_cast<size_t>(nodeIdx)].count = count;
            return nodeIdx;
        }

        const Vec3 ext = centBounds.bmax - centBounds.bmin;
        int axis = 0;
        if (ext.y > ext.x && ext.y >= ext.z) axis = 1;
        else if (ext.z > ext.x && ext.z > ext.y) axis = 2;

        float bestCost = kInf;
        int bestAxis = axis;
        float bestSplit = 0.5f * (centBounds.bmin.at(axis) + centBounds.bmax.at(axis));
        const float parentArea = std::max(1e-6f, fullBounds.surfaceArea());

        struct Bin {
            Aabb bounds;
            int count = 0;
        };

        for (int a = 0; a < 3; ++a) {
            const float bminA = centBounds.bmin.at(a);
            const float bmaxA = centBounds.bmax.at(a);
            const float span = bmaxA - bminA;
            if (span <= 1e-6f) continue;

            Bin bins[kSahBins];
            const float scale = static_cast<float>(kSahBins) / span;
            for (int i = start; i < end; ++i) {
                const Tri& t = tris[static_cast<size_t>(triIndices[static_cast<size_t>(i)])];
                int b = static_cast<int>((t.centroid.at(a) - bminA) * scale);
                if (b < 0) b = 0;
                if (b >= kSahBins) b = kSahBins - 1;
                bins[b].count++;
                bins[b].bounds.grow(t.bounds);
            }

            float leftArea[kSahBins - 1];
            int leftCount[kSahBins - 1];
            Aabb accL;
            int cntL = 0;
            for (int i = 0; i < kSahBins - 1; ++i) {
                accL.grow(bins[i].bounds);
                cntL += bins[i].count;
                leftArea[i] = accL.surfaceArea();
                leftCount[i] = cntL;
            }

            Aabb accR;
            int cntR = 0;
            for (int i = kSahBins - 1; i >= 1; --i) {
                accR.grow(bins[i].bounds);
                cntR += bins[i].count;
                const int splitIdx = i - 1;
                const float cost = 1.0f +
                    (leftCount[splitIdx] * leftArea[splitIdx] + cntR * accR.surfaceArea()) / parentArea;
                if (leftCount[splitIdx] > 0 && cntR > 0 && cost < bestCost) {
                    bestCost = cost;
                    bestAxis = a;
                    bestSplit = bminA + (static_cast<float>(i) / static_cast<float>(kSahBins)) * span;
                }
            }
        }

        int mid = start;
        if (bestCost < static_cast<float>(count)) {
            auto it = std::partition(
                triIndices.begin() + start,
                triIndices.begin() + end,
                [&](int idx) {
                    return tris[static_cast<size_t>(idx)].centroid.at(bestAxis) < bestSplit;
                }
            );
            mid = static_cast<int>(it - triIndices.begin());
        }
        if (mid <= start || mid >= end) {
            mid = start + count / 2;
            std::nth_element(
                triIndices.begin() + start,
                triIndices.begin() + mid,
                triIndices.begin() + end,
                [&](int a, int b) {
                    return tris[static_cast<size_t>(a)].centroid.at(axis) <
                           tris[static_cast<size_t>(b)].centroid.at(axis);
                }
            );
        }

        const int leftChild = buildRecursive(start, mid, depth + 1);
        const int rightChild = buildRecursive(mid, end, depth + 1);
        nodes[static_cast<size_t>(nodeIdx)].left = leftChild;
        nodes[static_cast<size_t>(nodeIdx)].right = rightChild;
        nodes[static_cast<size_t>(nodeIdx)].count = 0;
        return nodeIdx;
    }
};

// Studio cyclorama vertical gradient + two soft overhead studio light panels
static inline Vec3 evalEnv(const Vec3& rawDir) {
    const Vec3 d = normalize(rawDir);
    const float t = clamp01(0.5f * (d.y + 1.0f));
    const Vec3 floorCol(0.04f, 0.045f, 0.055f);
    const Vec3 horizonCol(0.14f, 0.16f, 0.20f);
    const Vec3 zenithCol(0.28f, 0.35f, 0.46f);

    Vec3 col;
    if (t < 0.5f) {
        const float k = t * 2.0f;
        col = floorCol * (1.0f - k) + horizonCol * k;
    } else {
        const float k = (t - 0.5f) * 2.0f;
        const float s = std::pow(k, 0.8f);
        col = horizonCol * (1.0f - s) + zenithCol * s;
    }

    // Soft overhead warm key softbox panel
    const Vec3 keyPanel = normalize(Vec3(0.55f, 0.78f, 0.45f));
    const float dk = std::max(0.0f, dot(d, keyPanel));
    if (dk > 0.82f) {
        const float p = (dk - 0.82f) / 0.18f;
        col += Vec3(2.8f, 2.55f, 2.2f) * (p * p);
    }

    // Soft cool rim strip panel
    const Vec3 rimPanel = normalize(Vec3(-0.62f, 0.52f, -0.58f));
    const float dr = std::max(0.0f, dot(d, rimPanel));
    if (dr > 0.84f) {
        const float p = (dr - 0.84f) / 0.16f;
        col += Vec3(1.55f, 1.85f, 2.4f) * (p * p);
    }

    return col;
}

static inline void buildOnb(const Vec3& n, Vec3& tangent, Vec3& bitangent) {
    const Vec3 up = std::fabs(n.y) < 0.99f ? Vec3(0.0f, 1.0f, 0.0f) : Vec3(1.0f, 0.0f, 0.0f);
    tangent = normalize(cross(up, n));
    bitangent = cross(n, tangent);
}

static inline Vec3 sampleCosineHemisphere(const Vec3& n, float r1, float r2) {
    const float phi = 2.0f * kPi * r1;
    const float rad = std::sqrt(std::max(0.0f, r2));
    const float lx = rad * std::cos(phi);
    const float ly = rad * std::sin(phi);
    const float lz = std::sqrt(std::max(0.0f, 1.0f - r2));
    Vec3 t, b;
    buildOnb(n, t, b);
    return normalize(t * lx + b * ly + n * lz);
}

static inline Vec3 sampleGgxHalfVector(const Vec3& n, float roughness, float r1, float r2) {
    const float a = std::max(0.025f, roughness * roughness);
    const float a2 = a * a;
    const float phi = 2.0f * kPi * r1;
    const float cosTheta = std::sqrt(std::max(0.0f, (1.0f - r2) / (1.0f + (a2 - 1.0f) * r2)));
    const float sinTheta = std::sqrt(std::max(0.0f, 1.0f - cosTheta * cosTheta));
    const Vec3 lh(sinTheta * std::cos(phi), sinTheta * std::sin(phi), cosTheta);
    Vec3 t, b;
    buildOnb(n, t, b);
    return normalize(t * lh.x + b * lh.y + n * lh.z);
}

static inline Vec3 sampleSpherePoint(float r1, float r2) {
    const float z = 1.0f - 2.0f * r1;
    const float r = std::sqrt(std::max(0.0f, 1.0f - z * z));
    const float phi = 2.0f * kPi * r2;
    return Vec3(r * std::cos(phi), z, r * std::sin(phi));
}

static inline float ggxD(float ndoth, float alpha) {
    const float a2 = alpha * alpha;
    const float denom = ndoth * ndoth * (a2 - 1.0f) + 1.0f;
    return a2 / std::max(1e-6f, kPi * denom * denom);
}

static inline float schlickG1(float ndotv, float alpha) {
    const float k = (alpha * 0.5f);
    return ndotv / std::max(1e-6f, ndotv * (1.0f - k) + k);
}

static inline Vec3 fresnelSchlick(float cosTheta, const Vec3& f0) {
    const float m = clamp01(1.0f - cosTheta);
    const float m2 = m * m;
    const float m5 = m2 * m2 * m;
    return f0 + (Vec3(1.0f, 1.0f, 1.0f) - f0) * m5;
}

static inline float fresnelDielectric(float cosI, float etaI, float etaT) {
    float ci = clampF(cosI, -1.0f, 1.0f);
    float ei = etaI;
    float et = etaT;
    if (ci < 0.0f) {
        std::swap(ei, et);
        ci = -ci;
    }
    const float sinT = (ei / et) * std::sqrt(std::max(0.0f, 1.0f - ci * ci));
    if (sinT >= 1.0f) return 1.0f;
    const float cosT = std::sqrt(std::max(0.0f, 1.0f - sinT * sinT));
    const float rs = (ei * ci - et * cosT) / std::max(1e-6f, ei * ci + et * cosT);
    const float rp = (et * ci - ei * cosT) / std::max(1e-6f, et * ci + ei * cosT);
    return 0.5f * (rs * rs + rp * rp);
}

static inline Vec3 refractVec(const Vec3& incident, const Vec3& normal, float eta, bool& ok) {
    const float cosI = clampF(-dot(incident, normal), -1.0f, 1.0f);
    const float k = 1.0f - eta * eta * (1.0f - cosI * cosI);
    if (k < 0.0f) {
        ok = false;
        return Vec3(0.0f, 0.0f, 0.0f);
    }
    ok = true;
    return normalize(incident * eta + normal * (eta * cosI - std::sqrt(k)));
}

static inline Vec3 evalDirectLights(
    const SahBvh& bvh,
    const std::vector<Light>& lights,
    const Vec3& pos,
    const Vec3& n,
    const Vec3& v,
    const Material& mat,
    Rng& rng
) {
    Vec3 accum(0.0f, 0.0f, 0.0f);
    const float rough = clampF(mat.roughness, 0.04f, 1.0f);
    const float alpha = rough * rough;
    const float metal = clamp01(mat.metallic);
    const float coat = clamp01(mat.clearcoat);
    const Vec3 diffAlbedo = mat.baseColor * (1.0f - metal) * (1.0f - clamp01(mat.transmission));
    const Vec3 f0 = Vec3(0.04f, 0.04f, 0.04f) * (1.0f - metal) + mat.baseColor * metal;
    const float ndotv = std::max(1e-4f, dot(n, v));

    const size_t nLights = std::min(lights.size(), static_cast<size_t>(kMaxLights));
    for (size_t i = 0; i < nLights; ++i) {
        const Light& lt = lights[i];
        const Vec3 jitter = sampleSpherePoint(rng.nextF(), rng.nextF()) * std::max(0.0f, lt.radius);
        const Vec3 target = lt.pos + jitter;
        const Vec3 toL = target - pos;
        const float distSq = std::max(0.04f, lengthSq(toL));
        const float dist = std::sqrt(distSq);
        const Vec3 l = toL / dist;
        const float ndotl = dot(n, l);
        if (ndotl <= 0.0f) continue;

        const Ray shadowRay(pos + n * 0.002f, l);
        if (bvh.occluded(shadowRay, dist - 0.004f)) continue;

        // Smooth studio-calibrated inverse-square falloff
        const float atten = lt.intensity / (1.0f + 0.14f * distSq);
        const Vec3 li = lt.color * (atten * ndotl);

        const Vec3 h = normalize(v + l);
        const float ndoth = std::max(0.0f, dot(n, h));
        const float vdoth = std::max(0.0f, dot(v, h));

        const Vec3 diff = diffAlbedo * kInvPi;
        const float dTerm = ggxD(ndoth, alpha);
        const float gTerm = schlickG1(ndotv, alpha) * schlickG1(ndotl, alpha);
        const Vec3 fTerm = fresnelSchlick(vdoth, f0);
        const Vec3 spec = fTerm * (dTerm * gTerm / std::max(1e-4f, 4.0f * ndotv * ndotl));

        Vec3 coatSpec(0.0f, 0.0f, 0.0f);
        if (coat > 0.01f) {
            const float ca = 0.04f;
            const float cd = ggxD(ndoth, ca);
            const float cg = schlickG1(ndotv, ca) * schlickG1(ndotl, ca);
            const Vec3 cf = fresnelSchlick(vdoth, Vec3(0.04f, 0.04f, 0.04f));
            coatSpec = cf * (coat * 0.5f * cd * cg / std::max(1e-4f, 4.0f * ndotv * ndotl));
        }

        accum += (diff + spec + coatSpec) * li;
    }
    return clampRadiance(accum, 16.0f);
}

static Vec3 tracePath(
    const SahBvh& bvh,
    const std::vector<Material>& mats,
    const std::vector<Light>& lights,
    Ray ray,
    int maxBounces,
    Rng& rng,
    Vec3& outAlbedo,
    Vec3& outNormal,
    float& outDepth
) {
    Vec3 radiance(0.0f, 0.0f, 0.0f);
    Vec3 throughput(1.0f, 1.0f, 1.0f);
    bool recordedGbuf = false;

    for (int bounce = 0; bounce < maxBounces; ++bounce) {
        HitInfo hit;
        if (!bvh.intersect(ray, hit)) {
            const Vec3 env = evalEnv(ray.dir);
            radiance += throughput * (bounce == 0 ? env : clampRadiance(env, 6.0f));
            if (!recordedGbuf) {
                outAlbedo = env;
                outNormal = Vec3(0.0f, 0.0f, 0.0f);
                outDepth = 1000.0f;
            }
            break;
        }

        const Tri& tri = bvh.tris[static_cast<size_t>(hit.triIdx)];
        const float w = 1.0f - hit.u - hit.v;
        Vec3 n = normalize(tri.n0 * w + tri.n1 * hit.u + tri.n2 * hit.v);
        const bool frontFace = dot(ray.dir, n) < 0.0f;
        const Vec3 orientN = frontFace ? n : -n;
        const Vec3 pos = ray.orig + ray.dir * hit.t;

        const size_t mi = static_cast<size_t>(
            std::max(0, std::min(tri.matIdx, static_cast<int>(mats.size()) - 1))
        );
        const Material& mat = mats.empty() ? Material{} : mats[mi];

        if (!recordedGbuf) {
            outAlbedo = mat.baseColor;
            outNormal = orientN;
            outDepth = hit.t;
            recordedGbuf = true;
        }

        if (mat.emissive > 0.001f) {
            radiance += throughput * clampRadiance(mat.baseColor * mat.emissive, 12.0f);
        }

        const Vec3 v = -ray.dir;
        const float rough = clampF(mat.roughness, 0.04f, 1.0f);
        const float metal = clamp01(mat.metallic);
        const float coat = clamp01(mat.clearcoat);
        const float trans = clamp01(mat.transmission);
        const float ior = clampF(mat.ior, 1.05f, 2.5f);

        // Dielectric transmission / glass branch
        if (trans > 0.05f) {
            const float fr = fresnelDielectric(dot(ray.dir, n), 1.0f, ior);
            const float refProb = clampF(fr, 0.04f, 0.96f);
            if (rng.nextF() < (1.0f - refProb) * trans) {
                const float eta = frontFace ? (1.0f / ior) : ior;
                bool ok = false;
                Vec3 refr = refractVec(ray.dir, orientN, eta, ok);
                if (ok) {
                    const Vec3 tint = mat.baseColor * 0.25f + Vec3(0.75f, 0.75f, 0.75f);
                    throughput *= tint;
                    ray = Ray(pos - orientN * 0.002f, refr);
                    continue;
                }
            }
            // Specular reflection fallback (or TIR)
            const Vec3 refl = normalize(ray.dir - orientN * (2.0f * dot(ray.dir, orientN)));
            ray = Ray(pos + orientN * 0.002f, refl);
            throughput *= Vec3(0.95f, 0.97f, 1.0f);
            continue;
        }

        // Next-event estimation for soft direct lighting
        const Vec3 direct = evalDirectLights(bvh, lights, pos, orientN, v, mat, rng);
        radiance += throughput * (bounce == 0 ? direct : clampRadiance(direct, 12.0f));

        // Indirect bounce selection
        const Vec3 f0 = Vec3(0.04f, 0.04f, 0.04f) * (1.0f - metal) + mat.baseColor * metal;
        const float fLum = clampF(luminance(fresnelSchlick(std::max(0.0f, dot(orientN, v)), f0)), 0.05f, 0.95f);
        const float specProb = clampF(std::max(metal * 0.85f, fLum), 0.08f, 0.92f);
        const float coatProb = coat * 0.25f;
        const float roll = rng.nextF();

        Vec3 nextDir;
        if (roll < coatProb) {
            const Vec3 h = sampleGgxHalfVector(orientN, 0.08f, rng.nextF(), rng.nextF());
            nextDir = normalize(ray.dir - h * (2.0f * dot(ray.dir, h)));
            if (dot(nextDir, orientN) <= 0.0f) break;
            throughput *= Vec3(0.92f, 0.92f, 0.92f);
        } else if (roll < coatProb + specProb * (1.0f - coatProb)) {
            const Vec3 h = sampleGgxHalfVector(orientN, rough, rng.nextF(), rng.nextF());
            nextDir = normalize(ray.dir - h * (2.0f * dot(ray.dir, h)));
            if (dot(nextDir, orientN) <= 0.0f) break;
            const Vec3 specTint = mat.baseColor * metal + Vec3(1.0f, 1.0f, 1.0f) * (1.0f - metal);
            throughput *= specTint;
        } else {
            nextDir = sampleCosineHemisphere(orientN, rng.nextF(), rng.nextF());
            throughput *= mat.baseColor * (1.0f - metal);
        }

        // Clamp throughput to suppress fireflies
        throughput = clampRadiance(throughput, 4.0f);

        if (bounce >= 2) {
            const float survive = clampF(std::max(throughput.x, std::max(throughput.y, throughput.z)), 0.15f, 0.95f);
            if (rng.nextF() > survive) break;
            throughput = throughput * (1.0f / survive);
        }
        ray = Ray(pos + orientN * 0.002f, nextDir);
    }

    return clampRadiance(radiance, 24.0f);
}

static void atrousDenoise(
    std::vector<Vec3>& beauty,
    const std::vector<Vec3>& albedo,
    const std::vector<Vec3>& normal,
    const std::vector<float>& depth,
    int width,
    int height
) {
    static constexpr float kKernel[5] = { 1.0f / 16.0f, 4.0f / 16.0f, 6.0f / 16.0f, 4.0f / 16.0f, 1.0f / 16.0f };
    const size_t total = static_cast<size_t>(width) * static_cast<size_t>(height);
    std::vector<Vec3> temp(total);

    std::vector<Vec3>* src = &beauty;
    std::vector<Vec3>* dst = &temp;

    const float sigmaN = 16.0f;
    const float sigmaA = 0.25f;
    const float sigmaD = 0.35f;

    for (int pass = 0; pass < 3; ++pass) {
        const int step = 1 << pass;
        const float sigmaL = 0.65f / static_cast<float>(1 + pass);

        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < width; ++x) {
                const size_t idx = static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x);
                const Vec3 cP = (*src)[idx];
                const Vec3 nP = normal[idx];
                const Vec3 aP = albedo[idx];
                const float dP = depth[idx];
                const float lP = luminance(cP);
                const bool isBg = (dP >= 999.0f);

                if (isBg) {
                    (*dst)[idx] = cP;
                    continue;
                }

                Vec3 sum(0.0f, 0.0f, 0.0f);
                float wSum = 0.0f;

                for (int ky = -2; ky <= 2; ++ky) {
                    const int sy = std::max(0, std::min(height - 1, y + ky * step));
                    for (int kx = -2; kx <= 2; ++kx) {
                        const int sx = std::max(0, std::min(width - 1, x + kx * step));
                        const size_t qIdx = static_cast<size_t>(sy) * static_cast<size_t>(width) + static_cast<size_t>(sx);
                        const Vec3 cQ = (*src)[qIdx];
                        if (!std::isfinite(cQ.x) || !std::isfinite(cQ.y) || !std::isfinite(cQ.z)) continue;

                        const float dQ = depth[qIdx];
                        if (dQ >= 999.0f) continue;

                        const float h = kKernel[ky + 2] * kKernel[kx + 2];
                        const float lDiff = std::fabs(lP - luminance(cQ));
                        const float wL = std::exp(-lDiff / std::max(0.05f, sigmaL));

                        const float nDot = std::max(0.0f, dot(nP, normal[qIdx]));
                        const float wN = std::pow(nDot, sigmaN);

                        const Vec3 aDiffV = aP - albedo[qIdx];
                        const float wA = std::exp(-lengthSq(aDiffV) / (sigmaA * sigmaA));

                        const float dDiff = std::fabs(dP - dQ) / std::max(0.25f, dP);
                        const float wD = std::exp(-dDiff / sigmaD);

                        const float w = h * wL * wN * wA * wD;
                        sum += cQ * w;
                        wSum += w;
                    }
                }
                (*dst)[idx] = (wSum > 1e-6f) ? (sum / wSum) : cP;
            }
        }
        std::swap(src, dst);
    }

    if (src != &beauty) {
        beauty = std::move(*src);
    }
}

// Compact AgX-inspired filmic curve + sRGB encode
static inline float agxCurve(float x) {
    const float v = std::max(0.0f, x);
    // Log-compressed sigmoid approximation preserving bright highlight desaturation
    const float l = std::log2(std::max(1e-6f, v)) ;
    const float norm = clamp01((l + 12.47393f) / 16.5f);
    const float x2 = norm * norm;
    const float x3 = x2 * norm;
    const float x4 = x2 * x2;
    const float x5 = x4 * norm;
    const float x6 = x4 * x2;
    const float out = 15.5f * x6 - 40.14f * x5 + 31.96f * x4 - 6.868f * x3 + 0.4298f * x2 + 0.1191f * norm - 0.00232f;
    return clamp01(out);
}

static inline int32_t encodePixelArgb(const Vec3& linearHdr, float exposure) {
    const float e = std::max(0.1f, exposure);
    const float rIn = std::max(0.0f, std::isfinite(linearHdr.x) ? linearHdr.x * e : 0.0f);
    const float gIn = std::max(0.0f, std::isfinite(linearHdr.y) ? linearHdr.y * e : 0.0f);
    const float bIn = std::max(0.0f, std::isfinite(linearHdr.z) ? linearHdr.z * e : 0.0f);

    // Subtle inset matrix for smooth highlight roll-off
    const float ri = 0.842479f * rIn + 0.078434f * gIn + 0.079224f * bIn;
    const float gi = 0.042328f * rIn + 0.878469f * gIn + 0.079166f * bIn;
    const float bi = 0.042376f * rIn + 0.078434f * gIn + 0.879143f * bIn;

    const float ro = std::pow(agxCurve(ri), 2.2f);
    const float go = std::pow(agxCurve(gi), 2.2f);
    const float bo = std::pow(agxCurve(bi), 2.2f);

    // Outset blend back toward vibrant primaries in linear space + sRGB gamma
    const float rs = clamp01(1.14f * ro - 0.07f * go - 0.07f * bo);
    const float gs = clamp01(-0.04f * ro + 1.09f * go - 0.05f * bo);
    const float bs = clamp01(-0.04f * ro - 0.07f * go + 1.11f * bo);

    const float invGamma = 1.0f / 2.2f;
    const int32_t rb = static_cast<int32_t>(clamp01(std::pow(rs, invGamma)) * 255.0f + 0.5f);
    const int32_t gb = static_cast<int32_t>(clamp01(std::pow(gs, invGamma)) * 255.0f + 0.5f);
    const int32_t bb = static_cast<int32_t>(clamp01(std::pow(bs, invGamma)) * 255.0f + 0.5f);
    return static_cast<int32_t>(0xFF000000u | (static_cast<uint32_t>(rb) << 16u) | (static_cast<uint32_t>(gb) << 8u) | static_cast<uint32_t>(bb));
}

}  // namespace draftrig_pt

extern "C" JNIEXPORT jintArray JNICALL
Java_com_example_engine_render_NativePathTracerBridge_nativeRenderPathTrace(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray jPositions,
    jfloatArray jNormals,
    jintArray jTriMatIdx,
    jfloatArray jMaterials,
    jfloatArray jLights,
    jfloatArray jCamParams,
    jint widthRaw,
    jint heightRaw,
    jint samplesRaw,
    jint bouncesRaw,
    jboolean denoise,
    jfloat exposureRaw
) {
    using namespace draftrig_pt;

    const int width = std::max(64, std::min(1280, static_cast<int>(widthRaw)));
    const int height = std::max(64, std::min(1280, static_cast<int>(heightRaw)));
    const int samples = std::max(1, std::min(64, static_cast<int>(samplesRaw)));
    const int bounces = std::max(1, std::min(6, static_cast<int>(bouncesRaw)));
    const float exposure = clampF(static_cast<float>(exposureRaw), 0.1f, 8.0f);

    const jsize posLen = jPositions ? env->GetArrayLength(jPositions) : 0;
    const jsize nrmLen = jNormals ? env->GetArrayLength(jNormals) : 0;
    const jsize idxLen = jTriMatIdx ? env->GetArrayLength(jTriMatIdx) : 0;
    const jsize matLen = jMaterials ? env->GetArrayLength(jMaterials) : 0;
    const jsize lgtLen = jLights ? env->GetArrayLength(jLights) : 0;
    const jsize camLen = jCamParams ? env->GetArrayLength(jCamParams) : 0;

    std::vector<Tri> tris;
    const int triCount = static_cast<int>(posLen / 9);
    if (triCount > 0 && jPositions) {
        std::vector<jfloat> posBuf(static_cast<size_t>(posLen));
        env->GetFloatArrayRegion(jPositions, 0, posLen, posBuf.data());

        std::vector<jfloat> nrmBuf;
        if (jNormals && nrmLen >= posLen) {
            nrmBuf.resize(static_cast<size_t>(nrmLen));
            env->GetFloatArrayRegion(jNormals, 0, nrmLen, nrmBuf.data());
        }

        std::vector<jint> matIdxBuf;
        if (jTriMatIdx && idxLen >= triCount) {
            matIdxBuf.resize(static_cast<size_t>(idxLen));
            env->GetIntArrayRegion(jTriMatIdx, 0, idxLen, matIdxBuf.data());
        }

        tris.reserve(static_cast<size_t>(triCount));
        for (int i = 0; i < triCount; ++i) {
            const size_t base = static_cast<size_t>(i) * 9u;
            const Vec3 v0(posBuf[base], posBuf[base + 1], posBuf[base + 2]);
            const Vec3 v1(posBuf[base + 3], posBuf[base + 4], posBuf[base + 5]);
            const Vec3 v2(posBuf[base + 6], posBuf[base + 7], posBuf[base + 8]);
            const Vec3 e1 = v1 - v0;
            const Vec3 e2 = v2 - v0;
            const Vec3 faceN = normalize(cross(e1, e2));

            Tri t;
            t.v0 = v0;
            t.e1 = e1;
            t.e2 = e2;
            if (!nrmBuf.empty()) {
                t.n0 = normalize(Vec3(nrmBuf[base], nrmBuf[base + 1], nrmBuf[base + 2]));
                t.n1 = normalize(Vec3(nrmBuf[base + 3], nrmBuf[base + 4], nrmBuf[base + 5]));
                t.n2 = normalize(Vec3(nrmBuf[base + 6], nrmBuf[base + 7], nrmBuf[base + 8]));
            } else {
                t.n0 = faceN;
                t.n1 = faceN;
                t.n2 = faceN;
            }
            t.centroid = (v0 + v1 + v2) * (1.0f / 3.0f);
            t.bounds.grow(v0);
            t.bounds.grow(v1);
            t.bounds.grow(v2);
            t.matIdx = !matIdxBuf.empty() ? static_cast<int>(matIdxBuf[static_cast<size_t>(i)]) : 0;
            tris.push_back(t);
        }
    }

    std::vector<Material> materials;
    const int matCount = static_cast<int>(matLen / 9);
    if (matCount > 0 && jMaterials) {
        std::vector<jfloat> mb(static_cast<size_t>(matLen));
        env->GetFloatArrayRegion(jMaterials, 0, matLen, mb.data());
        materials.reserve(static_cast<size_t>(matCount));
        for (int i = 0; i < matCount; ++i) {
            const size_t b = static_cast<size_t>(i) * 9u;
            Material m;
            m.baseColor = Vec3(clamp01(mb[b]), clamp01(mb[b + 1]), clamp01(mb[b + 2]));
            m.roughness = clampF(mb[b + 3], 0.04f, 1.0f);
            m.metallic = clamp01(mb[b + 4]);
            m.clearcoat = clamp01(mb[b + 5]);
            m.transmission = clamp01(mb[b + 6]);
            m.emissive = std::max(0.0f, mb[b + 7]);
            m.ior = clampF(mb[b + 8], 1.05f, 2.5f);
            materials.push_back(m);
        }
    } else {
        materials.push_back(Material{});
    }

    std::vector<Light> lights;
    const int lightCount = std::min(kMaxLights, static_cast<int>(lgtLen / 8));
    if (lightCount > 0 && jLights) {
        std::vector<jfloat> lb(static_cast<size_t>(lgtLen));
        env->GetFloatArrayRegion(jLights, 0, lgtLen, lb.data());
        lights.reserve(static_cast<size_t>(lightCount));
        for (int i = 0; i < lightCount; ++i) {
            const size_t b = static_cast<size_t>(i) * 8u;
            Light l;
            l.pos = Vec3(lb[b], lb[b + 1], lb[b + 2]);
            l.color = Vec3(clamp01(lb[b + 3]), clamp01(lb[b + 4]), clamp01(lb[b + 5]));
            l.intensity = std::max(0.0f, lb[b + 6]);
            l.radius = clampF(lb[b + 7], 0.0f, 5.0f);
            lights.push_back(l);
        }
    }

    Vec3 camEye(0.0f, 1.5f, 4.0f);
    Vec3 camLook(0.0f, 0.5f, 0.0f);
    Vec3 camUp(0.0f, 1.0f, 0.0f);
    float fovDeg = 42.0f;
    if (camLen >= 10 && jCamParams) {
        jfloat cb[10];
        env->GetFloatArrayRegion(jCamParams, 0, 10, cb);
        camEye = Vec3(cb[0], cb[1], cb[2]);
        camLook = Vec3(cb[3], cb[4], cb[5]);
        camUp = Vec3(cb[6], cb[7], cb[8]);
        fovDeg = clampF(cb[9], 12.0f, 110.0f);
    }

    const Vec3 forward = normalize(camLook - camEye);
    const Vec3 right = normalize(cross(forward, normalize(camUp)));
    const Vec3 trueUp = normalize(cross(right, forward));
    const float halfH = std::tan(fovDeg * 0.5f * kPi / 180.0f);
    const float aspect = static_cast<float>(width) / static_cast<float>(height);
    const float halfW = halfH * aspect;

    SahBvh bvh;
    bvh.build(std::move(tris));

    const size_t totalPixels = static_cast<size_t>(width) * static_cast<size_t>(height);
    std::vector<Vec3> beauty(totalPixels);
    std::vector<Vec3> albedo(totalPixels);
    std::vector<Vec3> normal(totalPixels);
    std::vector<float> depth(totalPixels, 1000.0f);

    const int tilesX = (width + kTileSize - 1) / kTileSize;
    const int tilesY = (height + kTileSize - 1) / kTileSize;
    const int totalTiles = tilesX * tilesY;
    std::atomic<int> nextTile{0};

    const unsigned hwThreads = std::thread::hardware_concurrency();
    const unsigned workerCount = std::min<unsigned>(std::max<unsigned>(1u, hwThreads), 8u);

    auto workerFn = [&]() {
        Rng rng;
        while (true) {
            const int tile = nextTile.fetch_add(1, std::memory_order_relaxed);
            if (tile >= totalTiles) break;
            const int ty = tile / tilesX;
            const int tx = tile % tilesX;
            const int x0 = tx * kTileSize;
            const int y0 = ty * kTileSize;
            const int x1 = std::min(width, x0 + kTileSize);
            const int y1 = std::min(height, y0 + kTileSize);

            for (int y = y0; y < y1; ++y) {
                for (int x = x0; x < x1; ++x) {
                    Vec3 acc(0.0f, 0.0f, 0.0f);
                    Vec3 albAcc(0.0f, 0.0f, 0.0f);
                    Vec3 nrmAcc(0.0f, 0.0f, 0.0f);
                    float dAcc = 0.0f;

                    for (int s = 0; s < samples; ++s) {
                        rng.seed(static_cast<uint32_t>(x), static_cast<uint32_t>(y), static_cast<uint32_t>(s));
                        const float u = ((static_cast<float>(x) + rng.nextF()) / static_cast<float>(width)) * 2.0f - 1.0f;
                        const float v = 1.0f - ((static_cast<float>(y) + rng.nextF()) / static_cast<float>(height)) * 2.0f;
                        const Vec3 dir = normalize(forward + right * (u * halfW) + trueUp * (v * halfH));

                        Vec3 sAlb(0.0f, 0.0f, 0.0f);
                        Vec3 sNrm(0.0f, 0.0f, 0.0f);
                        float sDepth = 1000.0f;
                        acc += tracePath(bvh, materials, lights, Ray(camEye, dir), bounces, rng, sAlb, sNrm, sDepth);
                        albAcc += sAlb;
                        nrmAcc += sNrm;
                        dAcc += sDepth;
                    }

                    const float invS = 1.0f / static_cast<float>(samples);
                    const size_t pi = static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x);
                    beauty[pi] = acc * invS;
                    albedo[pi] = albAcc * invS;
                    const float nl = length(nrmAcc);
                    normal[pi] = nl > 1e-5f ? (nrmAcc / nl) : Vec3(0.0f, 0.0f, 0.0f);
                    depth[pi] = dAcc * invS;
                }
            }
        }
    };

    if (workerCount <= 1u || totalTiles <= 1) {
        workerFn();
    } else {
        std::vector<std::thread> threads;
        threads.reserve(workerCount);
        for (unsigned i = 0; i < workerCount; ++i) {
            threads.emplace_back(workerFn);
        }
        for (std::thread& th : threads) {
            if (th.joinable()) th.join();
        }
    }

    if (denoise == JNI_TRUE && triCount > 0) {
        atrousDenoise(beauty, albedo, normal, depth, width, height);
    }

    std::vector<jint> pixels(totalPixels);
    for (size_t i = 0; i < totalPixels; ++i) {
        pixels[i] = static_cast<jint>(encodePixelArgb(beauty[i], exposure));
    }

    jintArray out = env->NewIntArray(static_cast<jsize>(totalPixels));
    if (!out) return nullptr;
    env->SetIntArrayRegion(out, 0, static_cast<jsize>(totalPixels), pixels.data());
    return out;
}
