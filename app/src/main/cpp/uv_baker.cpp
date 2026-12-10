#include <jni.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <unordered_map>
#include <vector>

namespace {

constexpr int kMaxHighBakeTris = 150000;

struct Vec3f {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
};

struct Vec2f {
    float u = 0.0f;
    float v = 0.0f;
};

inline Vec3f vSub(const Vec3f& a, const Vec3f& b) {
    return {a.x - b.x, a.y - b.y, a.z - b.z};
}

inline Vec3f vAdd(const Vec3f& a, const Vec3f& b) {
    return {a.x + b.x, a.y + b.y, a.z + b.z};
}

inline Vec3f vScale(const Vec3f& a, float s) {
    return {a.x * s, a.y * s, a.z * s};
}

inline float vDot(const Vec3f& a, const Vec3f& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

inline Vec3f vCross(const Vec3f& a, const Vec3f& b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}

inline float vLenSq(const Vec3f& a) {
    return a.x * a.x + a.y * a.y + a.z * a.z;
}

inline Vec3f vNormalize(const Vec3f& a) {
    const float lenSq = vLenSq(a);
    if (lenSq <= 1e-12f) return {0.0f, 1.0f, 0.0f};
    const float inv = 1.0f / std::sqrt(lenSq);
    return {a.x * inv, a.y * inv, a.z * inv};
}

inline float clampf(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

inline bool isFiniteVec3(const Vec3f& v) {
    return std::isfinite(v.x) && std::isfinite(v.y) && std::isfinite(v.z);
}

inline int dominantAxisCluster(const Vec3f& n) {
    const float ax = std::fabs(n.x);
    const float ay = std::fabs(n.y);
    const float az = std::fabs(n.z);
    if (ax >= ay && ax >= az) return n.x >= 0.0f ? 0 : 1;
    if (ay >= ax && ay >= az) return n.y >= 0.0f ? 2 : 3;
    return n.z >= 0.0f ? 4 : 5;
}

inline void buildOrthonormalBasis(const Vec3f& n, Vec3f& tOut, Vec3f& bOut) {
    const Vec3f up = (std::fabs(n.y) < 0.9f) ? Vec3f{0.0f, 1.0f, 0.0f} : Vec3f{1.0f, 0.0f, 0.0f};
    tOut = vNormalize(vCross(up, n));
    bOut = vNormalize(vCross(n, tOut));
}

struct QuantizedVertexKey {
    int32_t x;
    int32_t y;
    int32_t z;
    bool operator==(const QuantizedVertexKey& o) const {
        return x == o.x && y == o.y && z == o.z;
    }
};

struct EdgeKey {
    int64_t a;
    int64_t b;
    bool operator==(const EdgeKey& o) const {
        return a == o.a && b == o.b;
    }
};

struct EdgeKeyHash {
    size_t operator()(const EdgeKey& k) const {
        const uint64_t h1 = static_cast<uint64_t>(k.a) * 0x9E3779B97F4A7C15ULL;
        const uint64_t h2 = static_cast<uint64_t>(k.b) * 0xBF58476D1CE4E5B9ULL;
        return static_cast<size_t>(h1 ^ (h2 + 0x9E3779B97F4A7C15ULL + (h1 << 6) + (h1 >> 2)));
    }
};

struct QuantizedKeyHash {
    size_t operator()(const QuantizedVertexKey& k) const {
        uint64_t h = static_cast<uint64_t>(static_cast<uint32_t>(k.x)) * 73856093ULL;
        h ^= static_cast<uint64_t>(static_cast<uint32_t>(k.y)) * 19349663ULL;
        h ^= static_cast<uint64_t>(static_cast<uint32_t>(k.z)) * 83492791ULL;
        return static_cast<size_t>(h);
    }
};

struct UvChart {
    std::vector<int> triIndices;
    std::vector<Vec2f> localUvs; // 3 per triangle in triIndices
    float width = 0.0f;
    float height = 0.0f;
    float packedX = 0.0f;
    float packedY = 0.0f;
};

struct SkylineNode {
    float x;
    float y;
    float w;
};

bool tryPackSkyline(
    std::vector<UvChart>& charts,
    const std::vector<int>& order,
    float scale,
    float pad,
    std::vector<float>& outX,
    std::vector<float>& outY
) {
    const float usable = 1.0f - 2.0f * pad;
    if (usable <= 1e-4f) return false;

    std::vector<SkylineNode> skyline;
    skyline.push_back({0.0f, 0.0f, usable});
    outX.assign(charts.size(), 0.0f);
    outY.assign(charts.size(), 0.0f);

    for (const int cid : order) {
        const UvChart& c = charts[static_cast<size_t>(cid)];
        const float rw = c.width * scale + pad;
        const float rh = c.height * scale + pad;
        if (rw > usable + 1e-5f || rh > usable + 1e-5f) return false;

        int bestIdx = -1;
        float bestY = 1e9f;
        float bestX = 1e9f;

        for (size_t i = 0; i < skyline.size(); ++i) {
            const float x = skyline[i].x;
            if (x + rw > usable + 1e-5f) continue;

            float widthLeft = rw;
            float maxY = skyline[i].y;
            size_t j = i;
            bool fits = true;
            while (widthLeft > 1e-6f) {
                if (j >= skyline.size()) {
                    fits = false;
                    break;
                }
                if (skyline[j].y > maxY) maxY = skyline[j].y;
                if (maxY + rh > usable + 1e-5f) {
                    fits = false;
                    break;
                }
                widthLeft -= skyline[j].w;
                ++j;
            }
            if (fits && (maxY < bestY - 1e-6f || (std::fabs(maxY - bestY) <= 1e-6f && x < bestX))) {
                bestY = maxY;
                bestX = x;
                bestIdx = static_cast<int>(i);
            }
        }

        if (bestIdx < 0) return false;

        outX[static_cast<size_t>(cid)] = pad + bestX;
        outY[static_cast<size_t>(cid)] = pad + bestY;

        // Update skyline
        const SkylineNode newNode{bestX, bestY + rh, rw};
        skyline.insert(skyline.begin() + bestIdx, newNode);

        for (size_t i = static_cast<size_t>(bestIdx) + 1; i < skyline.size(); ) {
            const float prevRight = skyline[i - 1].x + skyline[i - 1].w;
            if (skyline[i].x < prevRight - 1e-6f) {
                const float shrink = prevRight - skyline[i].x;
                skyline[i].x += shrink;
                skyline[i].w -= shrink;
                if (skyline[i].w <= 1e-6f) {
                    skyline.erase(skyline.begin() + static_cast<ptrdiff_t>(i));
                    continue;
                }
            }
            ++i;
        }

        // Merge adjacent nodes with identical height
        for (size_t i = 0; i + 1 < skyline.size(); ) {
            if (std::fabs(skyline[i].y - skyline[i + 1].y) <= 1e-6f) {
                skyline[i].w += skyline[i + 1].w;
                skyline.erase(skyline.begin() + static_cast<ptrdiff_t>(i + 1));
            } else {
                ++i;
            }
        }
    }
    return true;
}

struct BakeTri {
    Vec3f p0, p1, p2;
    Vec3f n0, n1, n2;
    Vec3f c0, c1, c2;
    Vec3f bmin, bmax;
};

struct SpatialGrid {
    Vec3f gMin;
    Vec3f gMax;
    Vec3f invCell;
    int nx = 1;
    int ny = 1;
    int nz = 1;
    std::vector<int> cellOffsets;
    std::vector<int> cellTriIndices;
    std::vector<BakeTri> tris;

    void build(const std::vector<BakeTri>& inputTris) {
        tris = inputTris;
        if (tris.empty()) return;

        gMin = {1e30f, 1e30f, 1e30f};
        gMax = {-1e30f, -1e30f, -1e30f};
        for (const auto& t : tris) {
            gMin.x = std::min(gMin.x, t.bmin.x);
            gMin.y = std::min(gMin.y, t.bmin.y);
            gMin.z = std::min(gMin.z, t.bmin.z);
            gMax.x = std::max(gMax.x, t.bmax.x);
            gMax.y = std::max(gMax.y, t.bmax.y);
            gMax.z = std::max(gMax.z, t.bmax.z);
        }
        const float eps = 1e-3f;
        gMin = vSub(gMin, {eps, eps, eps});
        gMax = vAdd(gMax, {eps, eps, eps});

        const Vec3f ext = vSub(gMax, gMin);
        const int targetRes = std::min(24, std::max(4, static_cast<int>(std::cbrt(static_cast<double>(tris.size())) * 1.4)));
        nx = targetRes;
        ny = targetRes;
        nz = targetRes;
        invCell = {
            ext.x > 1e-6f ? static_cast<float>(nx) / ext.x : 1.0f,
            ext.y > 1e-6f ? static_cast<float>(ny) / ext.y : 1.0f,
            ext.z > 1e-6f ? static_cast<float>(nz) / ext.z : 1.0f
        };

        const int totalCells = nx * ny * nz;
        std::vector<int> counts(static_cast<size_t>(totalCells), 0);

        auto clampIdx = [](int v, int hi) { return v < 0 ? 0 : (v >= hi ? hi - 1 : v); };

        for (size_t ti = 0; ti < tris.size(); ++ti) {
            const auto& t = tris[ti];
            const int x0 = clampIdx(static_cast<int>((t.bmin.x - gMin.x) * invCell.x), nx);
            const int y0 = clampIdx(static_cast<int>((t.bmin.y - gMin.y) * invCell.y), ny);
            const int z0 = clampIdx(static_cast<int>((t.bmin.z - gMin.z) * invCell.z), nz);
            const int x1 = clampIdx(static_cast<int>((t.bmax.x - gMin.x) * invCell.x), nx);
            const int y1 = clampIdx(static_cast<int>((t.bmax.y - gMin.y) * invCell.y), ny);
            const int z1 = clampIdx(static_cast<int>((t.bmax.z - gMin.z) * invCell.z), nz);
            for (int z = z0; z <= z1; ++z) {
                for (int y = y0; y <= y1; ++y) {
                    for (int x = x0; x <= x1; ++x) {
                        ++counts[static_cast<size_t>((z * ny + y) * nx + x)];
                    }
                }
            }
        }

        cellOffsets.assign(static_cast<size_t>(totalCells + 1), 0);
        for (int i = 0; i < totalCells; ++i) {
            cellOffsets[static_cast<size_t>(i + 1)] = cellOffsets[static_cast<size_t>(i)] + counts[static_cast<size_t>(i)];
        }
        cellTriIndices.assign(static_cast<size_t>(cellOffsets[static_cast<size_t>(totalCells)]), 0);
        std::vector<int> cursor = cellOffsets;

        for (size_t ti = 0; ti < tris.size(); ++ti) {
            const auto& t = tris[ti];
            const int x0 = clampIdx(static_cast<int>((t.bmin.x - gMin.x) * invCell.x), nx);
            const int y0 = clampIdx(static_cast<int>((t.bmin.y - gMin.y) * invCell.y), ny);
            const int z0 = clampIdx(static_cast<int>((t.bmin.z - gMin.z) * invCell.z), nz);
            const int x1 = clampIdx(static_cast<int>((t.bmax.x - gMin.x) * invCell.x), nx);
            const int y1 = clampIdx(static_cast<int>((t.bmax.y - gMin.y) * invCell.y), ny);
            const int z1 = clampIdx(static_cast<int>((t.bmax.z - gMin.z) * invCell.z), nz);
            for (int z = z0; z <= z1; ++z) {
                for (int y = y0; y <= y1; ++y) {
                    for (int x = x0; x <= x1; ++x) {
                        const size_t cIdx = static_cast<size_t>((z * ny + y) * nx + x);
                        cellTriIndices[static_cast<size_t>(cursor[cIdx]++)] = static_cast<int>(ti);
                    }
                }
            }
        }
    }

    static bool intersectTri(
        const Vec3f& orig,
        const Vec3f& dir,
        const BakeTri& tri,
        float tMin,
        float tMax,
        float& outT,
        float& outU,
        float& outV
    ) {
        const Vec3f e1 = vSub(tri.p1, tri.p0);
        const Vec3f e2 = vSub(tri.p2, tri.p0);
        const Vec3f pvec = vCross(dir, e2);
        const float det = vDot(e1, pvec);
        if (std::fabs(det) < 1e-8f) return false;
        const float invDet = 1.0f / det;
        const Vec3f tvec = vSub(orig, tri.p0);
        const float u = vDot(tvec, pvec) * invDet;
        if (u < -1e-5f || u > 1.0f + 1e-5f) return false;
        const Vec3f qvec = vCross(tvec, e1);
        const float v = vDot(dir, qvec) * invDet;
        if (v < -1e-5f || u + v > 1.0f + 1e-5f) return false;
        const float t = vDot(e2, qvec) * invDet;
        if (t < tMin || t > tMax) return false;
        outT = t;
        outU = clampf(u, 0.0f, 1.0f);
        outV = clampf(v, 0.0f, 1.0f - outU);
        return true;
    }

    bool raycastSegment(
        const Vec3f& orig,
        const Vec3f& dir,
        float tMin,
        float tMax,
        float targetT,
        bool anyHit,
        int& outTri,
        float& outT,
        float& outU,
        float& outV
    ) const {
        if (tris.empty()) return false;

        // Clip ray against grid AABB
        float rMin = tMin;
        float rMax = tMax;
        const float oArr[3] = {orig.x, orig.y, orig.z};
        const float dArr[3] = {dir.x, dir.y, dir.z};
        const float bMinArr[3] = {gMin.x, gMin.y, gMin.z};
        const float bMaxArr[3] = {gMax.x, gMax.y, gMax.z};
        for (int a = 0; a < 3; ++a) {
            if (std::fabs(dArr[a]) < 1e-8f) {
                if (oArr[a] < bMinArr[a] || oArr[a] > bMaxArr[a]) return false;
            } else {
                const float invD = 1.0f / dArr[a];
                float t0 = (bMinArr[a] - oArr[a]) * invD;
                float t1 = (bMaxArr[a] - oArr[a]) * invD;
                if (t0 > t1) std::swap(t0, t1);
                rMin = std::max(rMin, t0);
                rMax = std::min(rMax, t1);
                if (rMax < rMin) return false;
            }
        }

        const Vec3f start = vAdd(orig, vScale(dir, rMin));
        const Vec3f end = vAdd(orig, vScale(dir, rMax));
        auto clampIdx = [](int v, int hi) { return v < 0 ? 0 : (v >= hi ? hi - 1 : v); };

        const int x0 = clampIdx(static_cast<int>((std::min(start.x, end.x) - gMin.x) * invCell.x), nx);
        const int y0 = clampIdx(static_cast<int>((std::min(start.y, end.y) - gMin.y) * invCell.y), ny);
        const int z0 = clampIdx(static_cast<int>((std::min(start.z, end.z) - gMin.z) * invCell.z), nz);
        const int x1 = clampIdx(static_cast<int>((std::max(start.x, end.x) - gMin.x) * invCell.x), nx);
        const int y1 = clampIdx(static_cast<int>((std::max(start.y, end.y) - gMin.y) * invCell.y), ny);
        const int z1 = clampIdx(static_cast<int>((std::max(start.z, end.z) - gMin.z) * invCell.z), nz);

        bool found = false;
        float bestDist = 1e30f;

        for (int z = z0; z <= z1; ++z) {
            for (int y = y0; y <= y1; ++y) {
                for (int x = x0; x <= x1; ++x) {
                    const size_t cIdx = static_cast<size_t>((z * ny + y) * nx + x);
                    const int begin = cellOffsets[cIdx];
                    const int finish = cellOffsets[cIdx + 1];
                    for (int k = begin; k < finish; ++k) {
                        const int ti = cellTriIndices[static_cast<size_t>(k)];
                        float ht = 0.0f, hu = 0.0f, hv = 0.0f;
                        if (intersectTri(orig, dir, tris[static_cast<size_t>(ti)], rMin, rMax, ht, hu, hv)) {
                            if (anyHit) {
                                outTri = ti;
                                outT = ht;
                                outU = hu;
                                outV = hv;
                                return true;
                            }
                            const float score = std::fabs(ht - targetT);
                            if (score < bestDist) {
                                bestDist = score;
                                found = true;
                                outTri = ti;
                                outT = ht;
                                outU = hu;
                                outV = hv;
                            }
                        }
                    }
                }
            }
        }
        return found;
    }
};

inline int32_t packArgb(int r, int g, int b) {
    const int cr = r < 0 ? 0 : (r > 255 ? 255 : r);
    const int cg = g < 0 ? 0 : (g > 255 ? 255 : g);
    const int cb = b < 0 ? 0 : (b > 255 ? 255 : b);
    return static_cast<int32_t>((0xFFU << 24) | (static_cast<uint32_t>(cr) << 16) |
                                (static_cast<uint32_t>(cg) << 8) | static_cast<uint32_t>(cb));
}

void dilateMap(std::vector<int32_t>& pixels, std::vector<uint8_t>& valid, int res) {
    std::vector<int32_t> nextPixels = pixels;
    std::vector<uint8_t> nextValid = valid;
    static const int kDx[4] = {-1, 1, 0, 0};
    static const int kDy[4] = {0, 0, -1, 1};
    for (int pass = 0; pass < 3; ++pass) {
        for (int y = 0; y < res; ++y) {
            for (int x = 0; x < res; ++x) {
                const size_t idx = static_cast<size_t>(y * res + x);
                if (valid[idx]) continue;
                int sumR = 0, sumG = 0, sumB = 0, count = 0;
                for (int d = 0; d < 4; ++d) {
                    const int nx = x + kDx[d];
                    const int ny = y + kDy[d];
                    if (nx < 0 || nx >= res || ny < 0 || ny >= res) continue;
                    const size_t nIdx = static_cast<size_t>(ny * res + nx);
                    if (!valid[nIdx]) continue;
                    const uint32_t p = static_cast<uint32_t>(pixels[nIdx]);
                    sumR += static_cast<int>((p >> 16) & 0xFFU);
                    sumG += static_cast<int>((p >> 8) & 0xFFU);
                    sumB += static_cast<int>(p & 0xFFU);
                    ++count;
                }
                if (count > 0) {
                    nextPixels[idx] = packArgb(sumR / count, sumG / count, sumB / count);
                    nextValid[idx] = 1;
                }
            }
        }
        pixels.swap(nextPixels);
        valid.swap(nextValid);
        nextPixels = pixels;
        nextValid = valid;
    }
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_engine_model_NativeUvBakerBridge_nativeAutoUvUnwrapAndPack(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray verticesArr,
    jfloatArray /*normalsArr*/,
    jintArray indicesArr,
    jint resolution,
    jint paddingPx,
    jint preRotateDeg,
    jfloatArray outCornerUvsArr,
    jfloatArray outStatsArr
) {
    const auto tStart = std::chrono::steady_clock::now();
    if (!verticesArr || !indicesArr || !outCornerUvsArr || !outStatsArr) return JNI_FALSE;

    const jsize vertFloats = env->GetArrayLength(verticesArr);
    const jsize idxCount = env->GetArrayLength(indicesArr);
    const jsize outUvLen = env->GetArrayLength(outCornerUvsArr);
    const int vertCount = static_cast<int>(vertFloats / 3);
    const int triCount = static_cast<int>(idxCount / 3);
    if (vertCount < 3 || triCount < 1 || outUvLen < triCount * 6) return JNI_FALSE;

    jfloat* verts = env->GetFloatArrayElements(verticesArr, nullptr);
    jint* indices = env->GetIntArrayElements(indicesArr, nullptr);
    if (!verts || !indices) {
        if (verts) env->ReleaseFloatArrayElements(verticesArr, verts, JNI_ABORT);
        if (indices) env->ReleaseIntArrayElements(indicesArr, indices, JNI_ABORT);
        return JNI_FALSE;
    }

    const int res = std::max(64, std::min(4096, static_cast<int>(resolution)));
    const int padPx = std::max(0, std::min(32, static_cast<int>(paddingPx)));
    const float normPad = static_cast<float>(padPx) / static_cast<float>(res);

    // Quantize spatial positions so pre-split coplanar faces merge into clean islands
    std::vector<int64_t> spatialVertId(static_cast<size_t>(vertCount), 0);
    std::unordered_map<QuantizedVertexKey, int64_t, QuantizedKeyHash> quantMap;
    quantMap.reserve(static_cast<size_t>(vertCount));
    int64_t nextSpatialId = 1;
    for (int i = 0; i < vertCount; ++i) {
        const float vx = verts[i * 3];
        const float vy = verts[i * 3 + 1];
        const float vz = verts[i * 3 + 2];
        const QuantizedVertexKey key{
            static_cast<int32_t>(std::lround(vx * 2000.0f)),
            static_cast<int32_t>(std::lround(vy * 2000.0f)),
            static_cast<int32_t>(std::lround(vz * 2000.0f))
        };
        auto it = quantMap.find(key);
        if (it == quantMap.end()) {
            quantMap.emplace(key, nextSpatialId);
            spatialVertId[static_cast<size_t>(i)] = nextSpatialId++;
        } else {
            spatialVertId[static_cast<size_t>(i)] = it->second;
        }
    }

    std::vector<Vec3f> faceNormal(static_cast<size_t>(triCount));
    std::vector<int> faceCluster(static_cast<size_t>(triCount), 0);
    std::unordered_map<EdgeKey, std::vector<int>, EdgeKeyHash> edgeToTris;
    edgeToTris.reserve(static_cast<size_t>(triCount) * 2);

    for (int t = 0; t < triCount; ++t) {
        const int i0 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[t * 3])));
        const int i1 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[t * 3 + 1])));
        const int i2 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[t * 3 + 2])));
        const Vec3f p0{verts[i0 * 3], verts[i0 * 3 + 1], verts[i0 * 3 + 2]};
        const Vec3f p1{verts[i1 * 3], verts[i1 * 3 + 1], verts[i1 * 3 + 2]};
        const Vec3f p2{verts[i2 * 3], verts[i2 * 3 + 1], verts[i2 * 3 + 2]};
        const Vec3f fn = vNormalize(vCross(vSub(p1, p0), vSub(p2, p0)));
        faceNormal[static_cast<size_t>(t)] = fn;
        faceCluster[static_cast<size_t>(t)] = dominantAxisCluster(fn);

        const int64_t s[3] = {
            spatialVertId[static_cast<size_t>(i0)],
            spatialVertId[static_cast<size_t>(i1)],
            spatialVertId[static_cast<size_t>(i2)]
        };
        for (int e = 0; e < 3; ++e) {
            const int64_t ea = std::min(s[e], s[(e + 1) % 3]);
            const int64_t eb = std::max(s[e], s[(e + 1) % 3]);
            if (ea != eb) {
                edgeToTris[{ea, eb}].push_back(t);
            }
        }
    }

    // Build connected charts inside each dominant-normal cluster via BFS
    std::vector<uint8_t> visited(static_cast<size_t>(triCount), 0);
    std::vector<UvChart> charts;
    std::vector<int> queue;
    queue.reserve(256);

    for (int t = 0; t < triCount; ++t) {
        if (visited[static_cast<size_t>(t)]) continue;
        const int cluster = faceCluster[static_cast<size_t>(t)];
        UvChart chart;
        queue.clear();
        queue.push_back(t);
        visited[static_cast<size_t>(t)] = 1;
        size_t head = 0;
        while (head < queue.size()) {
            const int cur = queue[head++];
            chart.triIndices.push_back(cur);
            const int i0 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[cur * 3])));
            const int i1 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[cur * 3 + 1])));
            const int i2 = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[cur * 3 + 2])));
            const int64_t s[3] = {
                spatialVertId[static_cast<size_t>(i0)],
                spatialVertId[static_cast<size_t>(i1)],
                spatialVertId[static_cast<size_t>(i2)]
            };
            for (int e = 0; e < 3; ++e) {
                const int64_t ea = std::min(s[e], s[(e + 1) % 3]);
                const int64_t eb = std::max(s[e], s[(e + 1) % 3]);
                if (ea == eb) continue;
                auto it = edgeToTris.find({ea, eb});
                if (it == edgeToTris.end()) continue;
                for (const int nb : it->second) {
                    if (!visited[static_cast<size_t>(nb)] && faceCluster[static_cast<size_t>(nb)] == cluster) {
                        visited[static_cast<size_t>(nb)] = 1;
                        queue.push_back(nb);
                    }
                }
            }
        }
        charts.push_back(std::move(chart));
    }

    // Project each chart onto its orthonormal tangent plane + test pre-rotation orientations
    std::vector<float> testAnglesRad;
    if (preRotateDeg == 45) {
        testAnglesRad = {0.0f, 0.78539816f, 1.57079633f, 2.35619449f};
    } else if (preRotateDeg == 90) {
        testAnglesRad = {0.0f, 1.57079633f};
    } else {
        testAnglesRad = {0.0f};
    }

    for (auto& chart : charts) {
        Vec3f avgN{0.0f, 0.0f, 0.0f};
        for (const int ti : chart.triIndices) {
            avgN = vAdd(avgN, faceNormal[static_cast<size_t>(ti)]);
        }
        avgN = vNormalize(avgN);
        Vec3f axisU, axisV;
        buildOrthonormalBasis(avgN, axisU, axisV);

        std::vector<Vec2f> rawUvs;
        rawUvs.reserve(chart.triIndices.size() * 3);
        for (const int ti : chart.triIndices) {
            for (int c = 0; c < 3; ++c) {
                const int vi = std::max(0, std::min(vertCount - 1, static_cast<int>(indices[ti * 3 + c])));
                const Vec3f p{verts[vi * 3], verts[vi * 3 + 1], verts[vi * 3 + 2]};
                rawUvs.push_back({vDot(p, axisU), vDot(p, axisV)});
            }
        }

        float bestArea = 1e30f;
        float bestW = 1e-4f;
        float bestH = 1e-4f;
        float bestMinU = 0.0f;
        float bestMinV = 0.0f;
        float bestCos = 1.0f;
        float bestSin = 0.0f;

        for (const float ang : testAnglesRad) {
            const float ca = std::cos(ang);
            const float sa = std::sin(ang);
            float minU = 1e30f, maxU = -1e30f, minV = 1e30f, maxV = -1e30f;
            for (const auto& uv : rawUvs) {
                const float ru = uv.u * ca - uv.v * sa;
                const float rv = uv.u * sa + uv.v * ca;
                if (ru < minU) minU = ru;
                if (ru > maxU) maxU = ru;
                if (rv < minV) minV = rv;
                if (rv > maxV) maxV = rv;
            }
            const float w = std::max(1e-4f, maxU - minU);
            const float h = std::max(1e-4f, maxV - minV);
            const float area = w * h;
            if (area < bestArea - 1e-6f || (std::fabs(area - bestArea) <= 1e-6f && h < bestH)) {
                bestArea = area;
                bestW = w;
                bestH = h;
                bestMinU = minU;
                bestMinV = minV;
                bestCos = ca;
                bestSin = sa;
            }
        }

        chart.width = bestW;
        chart.height = bestH;
        chart.localUvs.resize(rawUvs.size());
        for (size_t i = 0; i < rawUvs.size(); ++i) {
            const float ru = rawUvs[i].u * bestCos - rawUvs[i].v * bestSin - bestMinU;
            const float rv = rawUvs[i].u * bestSin + rawUvs[i].v * bestCos - bestMinV;
            chart.localUvs[i] = {ru, rv};
        }
    }

    // Sort charts tallest-first (classic Skyline heuristic)
    std::vector<int> order(charts.size());
    for (size_t i = 0; i < charts.size(); ++i) order[i] = static_cast<int>(i);
    std::sort(order.begin(), order.end(), [&](int a, int b) {
        const float ha = charts[static_cast<size_t>(a)].height;
        const float hb = charts[static_cast<size_t>(b)].height;
        if (std::fabs(ha - hb) > 1e-5f) return ha > hb;
        return charts[static_cast<size_t>(a)].width > charts[static_cast<size_t>(b)].width;
    });

    double totalChartBoxArea = 0.0;
    float maxSide = 1e-4f;
    for (const auto& c : charts) {
        totalChartBoxArea += static_cast<double>(c.width) * static_cast<double>(c.height);
        maxSide = std::max(maxSide, std::max(c.width, c.height));
    }

    const float usable = std::max(0.1f, 1.0f - 2.0f * normPad);
    float hiScale = std::min(
        usable / maxSide,
        static_cast<float>(std::sqrt(static_cast<double>(usable * usable) / std::max(1e-8, totalChartBoxArea))) * 1.15f
    );
    float loScale = hiScale * 0.05f;
    std::vector<float> bestX(charts.size(), normPad);
    std::vector<float> bestY(charts.size(), normPad);
    std::vector<float> tmpX, tmpY;

    // Ensure loScale definitely fits
    int safetyShrink = 0;
    while (!tryPackSkyline(charts, order, loScale, normPad, bestX, bestY) && safetyShrink < 12) {
        loScale *= 0.5f;
        ++safetyShrink;
    }
    float bestScale = loScale;

    for (int iter = 0; iter < 14; ++iter) {
        const float mid = 0.5f * (loScale + hiScale);
        if (tryPackSkyline(charts, order, mid, normPad, tmpX, tmpY)) {
            bestScale = mid;
            bestX = tmpX;
            bestY = tmpY;
            loScale = mid;
        } else {
            hiScale = mid;
        }
    }

    std::vector<float> outCornerUvs(static_cast<size_t>(triCount) * 6, 0.0f);
    double totalUvTriArea = 0.0;

    for (size_t ci = 0; ci < charts.size(); ++ci) {
        const auto& chart = charts[ci];
        const float ox = bestX[ci];
        const float oy = bestY[ci];
        for (size_t k = 0; k < chart.triIndices.size(); ++k) {
            const int ti = chart.triIndices[k];
            Vec2f triUv[3];
            for (int c = 0; c < 3; ++c) {
                const Vec2f& luv = chart.localUvs[k * 3 + static_cast<size_t>(c)];
                const float u = clampf(ox + luv.u * bestScale, 0.0f, 1.0f);
                const float v = clampf(oy + luv.v * bestScale, 0.0f, 1.0f);
                triUv[c] = {std::isfinite(u) ? u : 0.0f, std::isfinite(v) ? v : 0.0f};
                outCornerUvs[static_cast<size_t>(ti * 6 + c * 2)] = triUv[c].u;
                outCornerUvs[static_cast<size_t>(ti * 6 + c * 2 + 1)] = triUv[c].v;
            }
            const double area = 0.5 * std::fabs(
                static_cast<double>(triUv[1].u - triUv[0].u) * static_cast<double>(triUv[2].v - triUv[0].v) -
                static_cast<double>(triUv[2].u - triUv[0].u) * static_cast<double>(triUv[1].v - triUv[0].v)
            );
            totalUvTriArea += area;
        }
    }

    env->ReleaseFloatArrayElements(verticesArr, verts, JNI_ABORT);
    env->ReleaseIntArrayElements(indicesArr, indices, JNI_ABORT);

    env->SetFloatArrayRegion(outCornerUvsArr, 0, triCount * 6, outCornerUvs.data());

    const auto tEnd = std::chrono::steady_clock::now();
    const float elapsedMs = static_cast<float>(
        std::chrono::duration_cast<std::chrono::microseconds>(tEnd - tStart).count()
    ) / 1000.0f;
    const float coveragePct = clampf(static_cast<float>(totalUvTriArea * 100.0), 0.0f, 100.0f);
    const float stats[3] = {coveragePct, static_cast<float>(charts.size()), elapsedMs};
    if (env->GetArrayLength(outStatsArr) >= 3) {
        env->SetFloatArrayRegion(outStatsArr, 0, 3, stats);
    }
    return JNI_TRUE;
}

JNIEXPORT jfloat JNICALL
Java_com_example_engine_model_NativeUvBakerBridge_nativeBakeHighToLowMaps(
    JNIEnv* env,
    jobject /*thiz*/,
    jfloatArray lowVertsArr,
    jfloatArray lowNormsArr,
    jfloatArray lowUvsArr,
    jintArray lowIndicesArr,
    jfloatArray highVertsArr,
    jfloatArray highNormsArr,
    jfloatArray highColorsArr,
    jintArray highIndicesArr,
    jint highBaseColorArgb,
    jint resolution,
    jboolean bakeNormal,
    jboolean bakeAo,
    jboolean bakeAlbedo,
    jintArray outNormalPixelsArr,
    jintArray outAoPixelsArr,
    jintArray outAlbedoPixelsArr
) {
    const auto tStart = std::chrono::steady_clock::now();
    if (!lowVertsArr || !lowNormsArr || !lowUvsArr || !lowIndicesArr ||
        !highVertsArr || !highNormsArr || !highIndicesArr) {
        return -1.0f;
    }

    const int res = std::max(64, std::min(1024, static_cast<int>(resolution)));
    const int pixelCount = res * res;

    const int lowVertCount = static_cast<int>(env->GetArrayLength(lowVertsArr) / 3);
    const int lowTriCount = static_cast<int>(env->GetArrayLength(lowIndicesArr) / 3);
    const int highVertCount = static_cast<int>(env->GetArrayLength(highVertsArr) / 3);
    const int highTriCount = static_cast<int>(env->GetArrayLength(highIndicesArr) / 3);
    if (lowVertCount < 3 || lowTriCount < 1 || highVertCount < 3 || highTriCount < 1) {
        return -1.0f;
    }

    jfloat* lowV = env->GetFloatArrayElements(lowVertsArr, nullptr);
    jfloat* lowN = env->GetFloatArrayElements(lowNormsArr, nullptr);
    jfloat* lowUv = env->GetFloatArrayElements(lowUvsArr, nullptr);
    jint* lowI = env->GetIntArrayElements(lowIndicesArr, nullptr);
    jfloat* highV = env->GetFloatArrayElements(highVertsArr, nullptr);
    jfloat* highN = env->GetFloatArrayElements(highNormsArr, nullptr);
    jfloat* highC = highColorsArr ? env->GetFloatArrayElements(highColorsArr, nullptr) : nullptr;
    const int highColorLen = highColorsArr ? static_cast<int>(env->GetArrayLength(highColorsArr)) : 0;
    jint* highI = env->GetIntArrayElements(highIndicesArr, nullptr);

    const float baseR = static_cast<float>((static_cast<uint32_t>(highBaseColorArgb) >> 16) & 0xFFU) / 255.0f;
    const float baseG = static_cast<float>((static_cast<uint32_t>(highBaseColorArgb) >> 8) & 0xFFU) / 255.0f;
    const float baseB = static_cast<float>(static_cast<uint32_t>(highBaseColorArgb) & 0xFFU) / 255.0f;

    // Collect high triangles (cap at 50K tris gracefully)
    const int stride = highTriCount > kMaxHighBakeTris
        ? (highTriCount + kMaxHighBakeTris - 1) / kMaxHighBakeTris
        : 1;
    std::vector<BakeTri> highTris;
    highTris.reserve(static_cast<size_t>(std::min(highTriCount, kMaxHighBakeTris)));

    for (int t = 0; t < highTriCount; t += stride) {
        const int i0 = std::max(0, std::min(highVertCount - 1, static_cast<int>(highI[t * 3])));
        const int i1 = std::max(0, std::min(highVertCount - 1, static_cast<int>(highI[t * 3 + 1])));
        const int i2 = std::max(0, std::min(highVertCount - 1, static_cast<int>(highI[t * 3 + 2])));
        BakeTri bt;
        bt.p0 = {highV[i0 * 3], highV[i0 * 3 + 1], highV[i0 * 3 + 2]};
        bt.p1 = {highV[i1 * 3], highV[i1 * 3 + 1], highV[i1 * 3 + 2]};
        bt.p2 = {highV[i2 * 3], highV[i2 * 3 + 1], highV[i2 * 3 + 2]};
        if (!isFiniteVec3(bt.p0) || !isFiniteVec3(bt.p1) || !isFiniteVec3(bt.p2)) continue;
        bt.n0 = vNormalize({highN[i0 * 3], highN[i0 * 3 + 1], highN[i0 * 3 + 2]});
        bt.n1 = vNormalize({highN[i1 * 3], highN[i1 * 3 + 1], highN[i1 * 3 + 2]});
        bt.n2 = vNormalize({highN[i2 * 3], highN[i2 * 3 + 1], highN[i2 * 3 + 2]});
        if (highC && highColorLen >= highVertCount * 3) {
            bt.c0 = {highC[i0 * 3] * baseR, highC[i0 * 3 + 1] * baseG, highC[i0 * 3 + 2] * baseB};
            bt.c1 = {highC[i1 * 3] * baseR, highC[i1 * 3 + 1] * baseG, highC[i1 * 3 + 2] * baseB};
            bt.c2 = {highC[i2 * 3] * baseR, highC[i2 * 3 + 1] * baseG, highC[i2 * 3 + 2] * baseB};
        } else {
            bt.c0 = {baseR, baseG, baseB};
            bt.c1 = {baseR, baseG, baseB};
            bt.c2 = {baseR, baseG, baseB};
        }
        bt.bmin = {
            std::min(bt.p0.x, std::min(bt.p1.x, bt.p2.x)),
            std::min(bt.p0.y, std::min(bt.p1.y, bt.p2.y)),
            std::min(bt.p0.z, std::min(bt.p1.z, bt.p2.z))
        };
        bt.bmax = {
            std::max(bt.p0.x, std::max(bt.p1.x, bt.p2.x)),
            std::max(bt.p0.y, std::max(bt.p1.y, bt.p2.y)),
            std::max(bt.p0.z, std::max(bt.p1.z, bt.p2.z))
        };
        highTris.push_back(bt);
    }

    SpatialGrid grid;
    grid.build(highTris);

    // Compute low mesh diagonal for cage distance & AO ray radius
    Vec3f lowMin{1e30f, 1e30f, 1e30f}, lowMax{-1e30f, -1e30f, -1e30f};
    for (int i = 0; i < lowVertCount; ++i) {
        lowMin.x = std::min(lowMin.x, lowV[i * 3]);
        lowMin.y = std::min(lowMin.y, lowV[i * 3 + 1]);
        lowMin.z = std::min(lowMin.z, lowV[i * 3 + 2]);
        lowMax.x = std::max(lowMax.x, lowV[i * 3]);
        lowMax.y = std::max(lowMax.y, lowV[i * 3 + 1]);
        lowMax.z = std::max(lowMax.z, lowV[i * 3 + 2]);
    }
    const float lowDiag = std::max(0.1f, std::sqrt(vLenSq(vSub(lowMax, lowMin))));
    const float cageDist = lowDiag * 0.14f;
    const float aoRadius = lowDiag * 0.22f;

    std::vector<int32_t> normalPx(static_cast<size_t>(pixelCount), packArgb(128, 128, 255));
    std::vector<int32_t> aoPx(static_cast<size_t>(pixelCount), packArgb(255, 255, 255));
    std::vector<int32_t> albedoPx(static_cast<size_t>(pixelCount), highBaseColorArgb);
    std::vector<uint8_t> written(static_cast<size_t>(pixelCount), 0);

    // 8 deterministic cosine-weighted hemisphere directions (tangent space: +Z is normal)
    static const Vec3f kHemiDirs[8] = {
        { 0.55f,  0.00f, 0.835f},
        {-0.55f,  0.00f, 0.835f},
        { 0.00f,  0.55f, 0.835f},
        { 0.00f, -0.55f, 0.835f},
        { 0.62f,  0.62f, 0.480f},
        {-0.62f,  0.62f, 0.480f},
        { 0.62f, -0.62f, 0.480f},
        {-0.62f, -0.62f, 0.480f}
    };

    const int lowUvCount = static_cast<int>(env->GetArrayLength(lowUvsArr) / 2);

    for (int t = 0; t < lowTriCount; ++t) {
        const int i0 = std::max(0, std::min(lowVertCount - 1, static_cast<int>(lowI[t * 3])));
        const int i1 = std::max(0, std::min(lowVertCount - 1, static_cast<int>(lowI[t * 3 + 1])));
        const int i2 = std::max(0, std::min(lowVertCount - 1, static_cast<int>(lowI[t * 3 + 2])));
        if (i0 >= lowUvCount || i1 >= lowUvCount || i2 >= lowUvCount) continue;

        const Vec2f uv0{lowUv[i0 * 2] * static_cast<float>(res), lowUv[i0 * 2 + 1] * static_cast<float>(res)};
        const Vec2f uv1{lowUv[i1 * 2] * static_cast<float>(res), lowUv[i1 * 2 + 1] * static_cast<float>(res)};
        const Vec2f uv2{lowUv[i2 * 2] * static_cast<float>(res), lowUv[i2 * 2 + 1] * static_cast<float>(res)};

        const float denom = (uv1.v - uv2.v) * (uv0.u - uv2.u) + (uv2.u - uv1.u) * (uv0.v - uv2.v);
        if (std::fabs(denom) < 1e-6f) continue;
        const float invDenom = 1.0f / denom;

        const Vec3f p0{lowV[i0 * 3], lowV[i0 * 3 + 1], lowV[i0 * 3 + 2]};
        const Vec3f p1{lowV[i1 * 3], lowV[i1 * 3 + 1], lowV[i1 * 3 + 2]};
        const Vec3f p2{lowV[i2 * 3], lowV[i2 * 3 + 1], lowV[i2 * 3 + 2]};
        const Vec3f n0 = vNormalize({lowN[i0 * 3], lowN[i0 * 3 + 1], lowN[i0 * 3 + 2]});
        const Vec3f n1 = vNormalize({lowN[i1 * 3], lowN[i1 * 3 + 1], lowN[i1 * 3 + 2]});
        const Vec3f n2 = vNormalize({lowN[i2 * 3], lowN[i2 * 3 + 1], lowN[i2 * 3 + 2]});

        // Compute triangle tangent basis
        const Vec3f e1 = vSub(p1, p0);
        const Vec3f e2 = vSub(p2, p0);
        const float du1 = (uv1.u - uv0.u) / static_cast<float>(res);
        const float dv1 = (uv1.v - uv0.v) / static_cast<float>(res);
        const float du2 = (uv2.u - uv0.u) / static_cast<float>(res);
        const float dv2 = (uv2.v - uv0.v) / static_cast<float>(res);
        const float uvDet = du1 * dv2 - du2 * dv1;
        Vec3f triT{1.0f, 0.0f, 0.0f};
        if (std::fabs(uvDet) > 1e-7f) {
            const float f = 1.0f / uvDet;
            triT = vNormalize({
                f * (dv2 * e1.x - dv1 * e2.x),
                f * (dv2 * e1.y - dv1 * e2.y),
                f * (dv2 * e1.z - dv1 * e2.z)
            });
        }

        const int minX = std::max(0, static_cast<int>(std::floor(std::min(uv0.u, std::min(uv1.u, uv2.u)))));
        const int maxX = std::min(res - 1, static_cast<int>(std::ceil(std::max(uv0.u, std::max(uv1.u, uv2.u)))));
        const int minY = std::max(0, static_cast<int>(std::floor(std::min(uv0.v, std::min(uv1.v, uv2.v)))));
        const int maxY = std::min(res - 1, static_cast<int>(std::ceil(std::max(uv0.v, std::max(uv1.v, uv2.v)))));

        for (int py = minY; py <= maxY; ++py) {
            const float cy = static_cast<float>(py) + 0.5f;
            for (int px = minX; px <= maxX; ++px) {
                const float cx = static_cast<float>(px) + 0.5f;
                const float w0 = ((uv1.v - uv2.v) * (cx - uv2.u) + (uv2.u - uv1.u) * (cy - uv2.v)) * invDenom;
                const float w1 = ((uv2.v - uv0.v) * (cx - uv2.u) + (uv0.u - uv2.u) * (cy - uv2.v)) * invDenom;
                const float w2 = 1.0f - w0 - w1;
                if (w0 < -0.01f || w1 < -0.01f || w2 < -0.01f) continue;

                const Vec3f pos = vAdd(vAdd(vScale(p0, w0), vScale(p1, w1)), vScale(p2, w2));
                const Vec3f nLow = vNormalize(vAdd(vAdd(vScale(n0, w0), vScale(n1, w1)), vScale(n2, w2)));
                // Gram-Schmidt orthogonal TBN
                Vec3f T = vSub(triT, vScale(nLow, vDot(triT, nLow)));
                if (vLenSq(T) < 1e-6f) {
                    Vec3f fallbackB;
                    buildOrthonormalBasis(nLow, T, fallbackB);
                } else {
                    T = vNormalize(T);
                }
                const Vec3f B = vNormalize(vCross(nLow, T));

                const Vec3f rayOrig = vAdd(pos, vScale(nLow, cageDist));
                const Vec3f rayDir = vScale(nLow, -1.0f);
                int hitTriIdx = -1;
                float hitT = 0.0f, hitU = 0.0f, hitV = 0.0f;
                const bool hit = grid.raycastSegment(
                    rayOrig, rayDir, 0.0f, cageDist * 2.0f, cageDist, false,
                    hitTriIdx, hitT, hitU, hitV
                );

                const size_t pIdx = static_cast<size_t>(py * res + px);
                written[pIdx] = 1;

                Vec3f samplePos = pos;
                Vec3f sampleN = nLow;
                Vec3f sampleCol = {baseR, baseG, baseB};

                if (hit && hitTriIdx >= 0) {
                    const auto& ht = grid.tris[static_cast<size_t>(hitTriIdx)];
                    const float hw0 = 1.0f - hitU - hitV;
                    samplePos = vAdd(rayOrig, vScale(rayDir, hitT));
                    sampleN = vNormalize(vAdd(vAdd(vScale(ht.n0, hw0), vScale(ht.n1, hitU)), vScale(ht.n2, hitV)));
                    sampleCol = vAdd(vAdd(vScale(ht.c0, hw0), vScale(ht.c1, hitU)), vScale(ht.c2, hitV));
                }

                if (bakeNormal) {
                    const float nx = clampf(vDot(sampleN, T), -1.0f, 1.0f);
                    const float ny = clampf(vDot(sampleN, B), -1.0f, 1.0f);
                    const float nz = clampf(std::max(0.05f, vDot(sampleN, nLow)), 0.05f, 1.0f);
                    normalPx[pIdx] = packArgb(
                        static_cast<int>(std::lround((nx * 0.5f + 0.5f) * 255.0f)),
                        static_cast<int>(std::lround((ny * 0.5f + 0.5f) * 255.0f)),
                        static_cast<int>(std::lround((nz * 0.5f + 0.5f) * 255.0f))
                    );
                }

                if (bakeAo) {
                    Vec3f aoT, aoB;
                    buildOrthonormalBasis(sampleN, aoT, aoB);
                    const Vec3f aoOrig = vAdd(samplePos, vScale(sampleN, lowDiag * 0.0025f));
                    int occluded = 0;
                    for (int r = 0; r < 8; ++r) {
                        const Vec3f hd = kHemiDirs[r];
                        const Vec3f wDir = vNormalize(vAdd(
                            vAdd(vScale(aoT, hd.x), vScale(aoB, hd.y)),
                            vScale(sampleN, hd.z)
                        ));
                        int dummyTri = -1;
                        float dummyT = 0.0f, dummyU = 0.0f, dummyV = 0.0f;
                        if (grid.raycastSegment(aoOrig, wDir, 0.0f, aoRadius, 0.0f, true,
                                                dummyTri, dummyT, dummyU, dummyV)) {
                            ++occluded;
                        }
                    }
                    // Subtle cavity modulation from normal deviation + hemisphere occlusion
                    const float nAlign = clampf(vDot(sampleN, nLow), 0.0f, 1.0f);
                    const float hemiAo = 1.0f - (static_cast<float>(occluded) / 8.0f) * 0.72f;
                    const float finalAo = clampf(hemiAo * (0.82f + 0.18f * nAlign), 0.12f, 1.0f);
                    const int g = static_cast<int>(std::lround(finalAo * 255.0f));
                    aoPx[pIdx] = packArgb(g, g, g);
                }

                if (bakeAlbedo) {
                    albedoPx[pIdx] = packArgb(
                        static_cast<int>(std::lround(clampf(sampleCol.x, 0.0f, 1.0f) * 255.0f)),
                        static_cast<int>(std::lround(clampf(sampleCol.y, 0.0f, 1.0f) * 255.0f)),
                        static_cast<int>(std::lround(clampf(sampleCol.z, 0.0f, 1.0f) * 255.0f))
                    );
                }
            }
        }
    }

    if (bakeNormal && outNormalPixelsArr && env->GetArrayLength(outNormalPixelsArr) >= pixelCount) {
        std::vector<uint8_t> wCopy = written;
        dilateMap(normalPx, wCopy, res);
        env->SetIntArrayRegion(outNormalPixelsArr, 0, pixelCount, normalPx.data());
    }
    if (bakeAo && outAoPixelsArr && env->GetArrayLength(outAoPixelsArr) >= pixelCount) {
        std::vector<uint8_t> wCopy = written;
        dilateMap(aoPx, wCopy, res);
        env->SetIntArrayRegion(outAoPixelsArr, 0, pixelCount, aoPx.data());
    }
    if (bakeAlbedo && outAlbedoPixelsArr && env->GetArrayLength(outAlbedoPixelsArr) >= pixelCount) {
        std::vector<uint8_t> wCopy = written;
        dilateMap(albedoPx, wCopy, res);
        env->SetIntArrayRegion(outAlbedoPixelsArr, 0, pixelCount, albedoPx.data());
    }

    env->ReleaseFloatArrayElements(lowVertsArr, lowV, JNI_ABORT);
    env->ReleaseFloatArrayElements(lowNormsArr, lowN, JNI_ABORT);
    env->ReleaseFloatArrayElements(lowUvsArr, lowUv, JNI_ABORT);
    env->ReleaseIntArrayElements(lowIndicesArr, lowI, JNI_ABORT);
    env->ReleaseFloatArrayElements(highVertsArr, highV, JNI_ABORT);
    env->ReleaseFloatArrayElements(highNormsArr, highN, JNI_ABORT);
    if (highC) env->ReleaseFloatArrayElements(highColorsArr, highC, JNI_ABORT);
    env->ReleaseIntArrayElements(highIndicesArr, highI, JNI_ABORT);

    const auto tEnd = std::chrono::steady_clock::now();
    return static_cast<float>(
        std::chrono::duration_cast<std::chrono::microseconds>(tEnd - tStart).count()
    ) / 1000.0f;
}

} // extern "C"
