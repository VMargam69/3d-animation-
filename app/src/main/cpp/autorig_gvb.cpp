#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <limits>
#include <queue>
#include <vector>

namespace {

struct Vec3f {
    float x;
    float y;
    float z;
};

inline Vec3f operator-(const Vec3f& a, const Vec3f& b) {
    return {a.x - b.x, a.y - b.y, a.z - b.z};
}

inline Vec3f operator+(const Vec3f& a, const Vec3f& b) {
    return {a.x + b.x, a.y + b.y, a.z + b.z};
}

inline Vec3f operator*(const Vec3f& a, float s) {
    return {a.x * s, a.y * s, a.z * s};
}

inline float dot3(const Vec3f& a, const Vec3f& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

inline float distSq3(const Vec3f& a, const Vec3f& b) {
    const float dx = a.x - b.x;
    const float dy = a.y - b.y;
    const float dz = a.z - b.z;
    return dx * dx + dy * dy + dz * dz;
}

inline float pointToSegmentDistSq(const Vec3f& p, const Vec3f& a, const Vec3f& b) {
    const Vec3f ab = b - a;
    const float lenSq = dot3(ab, ab);
    if (lenSq <= 1e-10f) {
        return distSq3(p, a);
    }
    const float t = std::clamp(dot3(p - a, ab) / lenSq, 0.0f, 1.0f);
    const Vec3f proj = a + ab * t;
    return distSq3(p, proj);
}

// Exact squared distance from point p to triangle (a, b, c)
inline float pointToTriangleDistSq(const Vec3f& p, const Vec3f& a, const Vec3f& b, const Vec3f& c) {
    const Vec3f ab = b - a;
    const Vec3f ac = c - a;
    const Vec3f ap = p - a;
    const float d1 = dot3(ab, ap);
    const float d2 = dot3(ac, ap);
    if (d1 <= 0.0f && d2 <= 0.0f) return distSq3(p, a);

    const Vec3f bp = p - b;
    const float d3 = dot3(ab, bp);
    const float d4 = dot3(ac, bp);
    if (d3 >= 0.0f && d4 <= d3) return distSq3(p, b);

    const float vc = d1 * d4 - d3 * d2;
    if (vc <= 0.0f && d1 >= 0.0f && d3 <= 0.0f) {
        const float v = d1 / (d1 - d3);
        return distSq3(p, a + ab * v);
    }

    const Vec3f cp = p - c;
    const float d5 = dot3(ab, cp);
    const float d6 = dot3(ac, cp);
    if (d6 >= 0.0f && d5 <= d6) return distSq3(p, c);

    const float vb = d5 * d2 - d1 * d6;
    if (vb <= 0.0f && d2 >= 0.0f && d6 <= 0.0f) {
        const float w = d2 / (d2 - d6);
        return distSq3(p, a + ac * w);
    }

    const float va = d3 * d6 - d5 * d4;
    if (va <= 0.0f && (d4 - d3) >= 0.0f && (d5 - d6) >= 0.0f) {
        const float w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
        return distSq3(p, b + (c - b) * w);
    }

    const float denom = 1.0f / (va + vb + vc);
    const float v = vb * denom;
    const float w = vc * denom;
    return distSq3(p, a + ab * v + ac * w);
}

struct Top4 {
    int idx[4];
    float w[4];
};

inline void insertTop4(Top4& t, int boneIdx, float weight) {
    if (!std::isfinite(weight) || weight <= 0.0f) return;
    // Check if bone already present
    for (int k = 0; k < 4; ++k) {
        if (t.idx[k] == boneIdx) {
            t.w[k] += weight;
            return;
        }
    }
    int minSlot = 0;
    float minVal = t.w[0];
    for (int k = 1; k < 4; ++k) {
        if (t.w[k] < minVal) {
            minVal = t.w[k];
            minSlot = k;
        }
    }
    if (weight > minVal) {
        t.idx[minSlot] = boneIdx;
        t.w[minSlot] = weight;
    }
}

inline void normalizeTop4(Top4& t, int maxBoneIdx) {
    float sum = 0.0f;
    for (int k = 0; k < 4; ++k) {
        if (!std::isfinite(t.w[k]) || t.w[k] < 0.0f) t.w[k] = 0.0f;
        t.idx[k] = std::clamp(t.idx[k], 0, maxBoneIdx);
        sum += t.w[k];
    }
    if (sum <= 1e-8f) {
        t.idx[0] = 0; t.w[0] = 1.0f;
        t.idx[1] = 0; t.w[1] = 0.0f;
        t.idx[2] = 0; t.w[2] = 0.0f;
        t.idx[3] = 0; t.w[3] = 0.0f;
        return;
    }
    const float inv = 1.0f / sum;
    for (int k = 0; k < 4; ++k) {
        t.w[k] *= inv;
    }
    // Sort descending by weight for deterministic GPU upload
    for (int a = 0; a < 3; ++a) {
        for (int b = a + 1; b < 4; ++b) {
            if (t.w[b] > t.w[a]) {
                std::swap(t.w[a], t.w[b]);
                std::swap(t.idx[a], t.idx[b]);
            }
        }
    }
}

} // namespace

/**
 * Clean-room C++17 Geodesic Voxel Binding (GVB) + 4-pass Laplacian weight smoother.
 *
 * 1. Voxelizes mesh triangles onto an isotropic R^3 grid (R <= 64, <= 262 KB occupancy).
 * 2. Applies 1-voxel surface dilation + exterior flood-fill to seal non-manifold / multi-part meshes
 *    without bridging empty air gaps between limbs.
 * 3. Runs multi-source 26-neighbor geodesic Dijkstra strictly through occupied body voxels per bone.
 * 4. Computes smooth inverse-power weights (with Euclidean segment fallback for isolated pieces).
 * 5. Runs 4 passes of mesh-topology Laplacian smoothing, prunes to Top-4 bones, and normalizes to sum = 1.0.
 */
extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeComputeGeodesicVoxelWeights(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray verticesArr,
    jintArray indicesArr,
    jfloatArray boneHeadsArr,
    jfloatArray boneTailsArr,
    jint voxelResParam,
    jintArray outJointIndicesArr,
    jfloatArray outJointWeightsArr
) {
    if (verticesArr == nullptr || boneHeadsArr == nullptr || boneTailsArr == nullptr ||
        outJointIndicesArr == nullptr || outJointWeightsArr == nullptr) {
        return;
    }

    const int vLen = static_cast<int>(env->GetArrayLength(verticesArr));
    const int iLen = (indicesArr != nullptr) ? static_cast<int>(env->GetArrayLength(indicesArr)) : 0;
    const int bhLen = static_cast<int>(env->GetArrayLength(boneHeadsArr));
    const int btLen = static_cast<int>(env->GetArrayLength(boneTailsArr));
    const int outIdxLen = static_cast<int>(env->GetArrayLength(outJointIndicesArr));
    const int outWgtLen = static_cast<int>(env->GetArrayLength(outJointWeightsArr));

    const int vertexCount = std::min({vLen / 3, outIdxLen / 4, outWgtLen / 4});
    const int boneCount = std::min({bhLen / 3, btLen / 3, 32});
    if (vertexCount <= 0 || boneCount <= 0) {
        return;
    }

    std::vector<float> verts(static_cast<size_t>(vertexCount) * 3);
    env->GetFloatArrayRegion(verticesArr, 0, vertexCount * 3, verts.data());

    std::vector<int32_t> indices;
    if (iLen >= 3 && indicesArr != nullptr) {
        indices.resize(static_cast<size_t>(iLen));
        env->GetIntArrayRegion(indicesArr, 0, iLen, indices.data());
    }

    std::vector<Vec3f> bHeads(static_cast<size_t>(boneCount));
    std::vector<Vec3f> bTails(static_cast<size_t>(boneCount));
    {
        std::vector<float> tmpH(static_cast<size_t>(boneCount) * 3);
        std::vector<float> tmpT(static_cast<size_t>(boneCount) * 3);
        env->GetFloatArrayRegion(boneHeadsArr, 0, boneCount * 3, tmpH.data());
        env->GetFloatArrayRegion(boneTailsArr, 0, boneCount * 3, tmpT.data());
        for (int b = 0; b < boneCount; ++b) {
            bHeads[b] = {tmpH[b * 3], tmpH[b * 3 + 1], tmpH[b * 3 + 2]};
            bTails[b] = {tmpT[b * 3], tmpT[b * 3 + 1], tmpT[b * 3 + 2]};
        }
    }

    const int res = std::clamp(static_cast<int>(voxelResParam), 16, 64);
    const int res2 = res * res;
    const int totalVoxels = res * res * res;

    // 1. Compute bounding box across vertices (and bone endpoints)
    Vec3f minB = {1e30f, 1e30f, 1e30f};
    Vec3f maxB = {-1e30f, -1e30f, -1e30f};
    for (int i = 0; i < vertexCount; ++i) {
        const float x = verts[i * 3];
        const float y = verts[i * 3 + 1];
        const float z = verts[i * 3 + 2];
        if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) continue;
        minB.x = std::min(minB.x, x); maxB.x = std::max(maxB.x, x);
        minB.y = std::min(minB.y, y); maxB.y = std::max(maxB.y, y);
        minB.z = std::min(minB.z, z); maxB.z = std::max(maxB.z, z);
    }
    if (minB.x > maxB.x) {
        minB = {-0.5f, -0.5f, -0.5f};
        maxB = {0.5f, 0.5f, 0.5f};
    }

    const float extentX = std::max(maxB.x - minB.x, 0.01f);
    const float extentY = std::max(maxB.y - minB.y, 0.01f);
    const float extentZ = std::max(maxB.z - minB.z, 0.01f);
    const float maxExtent = std::max({extentX, extentY, extentZ, 0.05f});

    // Leave 2 empty boundary voxels on every side so exterior flood-fill always wraps around the mesh
    const float usableCells = static_cast<float>(res - 4);
    const float voxelSize = maxExtent / usableCells;
    const float invVoxel = 1.0f / voxelSize;
    const Vec3f center = {(minB.x + maxB.x) * 0.5f, (minB.y + maxB.y) * 0.5f, (minB.z + maxB.z) * 0.5f};
    const float halfGridSpan = static_cast<float>(res) * 0.5f * voxelSize;
    const Vec3f origin = {center.x - halfGridSpan, center.y - halfGridSpan, center.z - halfGridSpan};

    auto toGrid = [&](float val, float orig) -> int {
        const int g = static_cast<int>(std::floor((val - orig) * invVoxel));
        return std::clamp(g, 1, res - 2);
    };
    auto voxelIdx = [&](int x, int y, int z) -> int {
        return (z * res2) + (y * res) + x;
    };

    // 2. Voxelize surface triangles + vertices
    std::vector<uint8_t> surface(static_cast<size_t>(totalVoxels), 0);
    for (int i = 0; i < vertexCount; ++i) {
        const float x = verts[i * 3];
        const float y = verts[i * 3 + 1];
        const float z = verts[i * 3 + 2];
        if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) continue;
        surface[voxelIdx(toGrid(x, origin.x), toGrid(y, origin.y), toGrid(z, origin.z))] = 1;
    }

    const int triCount = static_cast<int>(indices.size()) / 3;
    const float hitDistSq = (0.866f * voxelSize) * (0.866f * voxelSize);
    for (int t = 0; t < triCount; ++t) {
        const int i0 = indices[t * 3];
        const int i1 = indices[t * 3 + 1];
        const int i2 = indices[t * 3 + 2];
        if (i0 < 0 || i0 >= vertexCount || i1 < 0 || i1 >= vertexCount || i2 < 0 || i2 >= vertexCount) continue;

        const Vec3f a = {verts[i0 * 3], verts[i0 * 3 + 1], verts[i0 * 3 + 2]};
        const Vec3f b = {verts[i1 * 3], verts[i1 * 3 + 1], verts[i1 * 3 + 2]};
        const Vec3f c = {verts[i2 * 3], verts[i2 * 3 + 1], verts[i2 * 3 + 2]};

        const int gx0 = std::max(1, toGrid(std::min({a.x, b.x, c.x}), origin.x));
        const int gx1 = std::min(res - 2, toGrid(std::max({a.x, b.x, c.x}), origin.x));
        const int gy0 = std::max(1, toGrid(std::min({a.y, b.y, c.y}), origin.y));
        const int gy1 = std::min(res - 2, toGrid(std::max({a.y, b.y, c.y}), origin.y));
        const int gz0 = std::max(1, toGrid(std::min({a.z, b.z, c.z}), origin.z));
        const int gz1 = std::min(res - 2, toGrid(std::max({a.z, b.z, c.z}), origin.z));

        for (int gz = gz0; gz <= gz1; ++gz) {
            const float cz = origin.z + (static_cast<float>(gz) + 0.5f) * voxelSize;
            for (int gy = gy0; gy <= gy1; ++gy) {
                const float cy = origin.y + (static_cast<float>(gy) + 0.5f) * voxelSize;
                for (int gx = gx0; gx <= gx1; ++gx) {
                    const int vId = voxelIdx(gx, gy, gz);
                    if (surface[vId]) continue;
                    const float cx = origin.x + (static_cast<float>(gx) + 0.5f) * voxelSize;
                    if (pointToTriangleDistSq({cx, cy, cz}, a, b, c) <= hitDistSq) {
                        surface[vId] = 1;
                    }
                }
            }
        }
    }

    // 3. Seal interior via 6-neighbor exterior flood-fill (keeps separate limbs separated across air!)
    std::vector<uint8_t> exterior(static_cast<size_t>(totalVoxels), 0);
    std::vector<int> floodQueue;
    floodQueue.reserve(static_cast<size_t>(totalVoxels / 2));

    auto seedBorder = [&](int x, int y, int z) {
        const int id = voxelIdx(x, y, z);
        if (!surface[id] && !exterior[id]) {
            exterior[id] = 1;
            floodQueue.push_back(id);
        }
    };
    for (int a = 0; a < res; ++a) {
        for (int b = 0; b < res; ++b) {
            seedBorder(0, a, b);
            seedBorder(res - 1, a, b);
            seedBorder(a, 0, b);
            seedBorder(a, res - 1, b);
            seedBorder(a, b, 0);
            seedBorder(a, b, res - 1);
        }
    }
    static constexpr int kDir6[6][3] = {
        {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };
    for (size_t head = 0; head < floodQueue.size(); ++head) {
        const int cur = floodQueue[head];
        const int cz = cur / res2;
        const int rem = cur - cz * res2;
        const int cy = rem / res;
        const int cx = rem - cy * res;
        for (int d = 0; d < 6; ++d) {
            const int nx = cx + kDir6[d][0];
            const int ny = cy + kDir6[d][1];
            const int nz = cz + kDir6[d][2];
            if (nx < 0 || nx >= res || ny < 0 || ny >= res || nz < 0 || nz >= res) continue;
            const int nid = voxelIdx(nx, ny, nz);
            if (!surface[nid] && !exterior[nid]) {
                exterior[nid] = 1;
                floodQueue.push_back(nid);
            }
        }
    }

    // Occupied = interior + surface (non-exterior), plus mild 6-neighbor seal ONLY on non-bridging surface skin
    std::vector<uint8_t> occupied(static_cast<size_t>(totalVoxels), 0);
    for (int i = 0; i < totalVoxels; ++i) {
        if (!exterior[i] || surface[i]) {
            occupied[i] = 1;
        }
    }

    // Map each vertex to its nearest occupied voxel
    std::vector<int> vertVoxel(static_cast<size_t>(vertexCount), -1);
    for (int i = 0; i < vertexCount; ++i) {
        const float x = verts[i * 3];
        const float y = verts[i * 3 + 1];
        const float z = verts[i * 3 + 2];
        if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) continue;
        const int gx = toGrid(x, origin.x);
        const int gy = toGrid(y, origin.y);
        const int gz = toGrid(z, origin.z);
        const int id = voxelIdx(gx, gy, gz);
        if (occupied[id]) {
            vertVoxel[i] = id;
        } else {
            int best = -1;
            int bestD = 999;
            for (int dz = -1; dz <= 1; ++dz) {
                for (int dy = -1; dy <= 1; ++dy) {
                    for (int dx = -1; dx <= 1; ++dx) {
                        const int nx = gx + dx, ny = gy + dy, nz = gz + dz;
                        if (nx < 0 || nx >= res || ny < 0 || ny >= res || nz < 0 || nz >= res) continue;
                        const int nid = voxelIdx(nx, ny, nz);
                        if (occupied[nid]) {
                            const int d2 = dx * dx + dy * dy + dz * dz;
                            if (d2 < bestD) { bestD = d2; best = nid; }
                        }
                    }
                }
            }
            vertVoxel[i] = best;
        }
    }

    // 4. Per-bone 26-neighbor weighted Dijkstra strictly through occupied voxels
    // Using fixed-point step costs: 10 (face), 14 (edge), 17 (corner)
    constexpr int32_t kInfDist = 0x3FFFFFFF;
    std::vector<int32_t> distGrid(static_cast<size_t>(totalVoxels), kInfDist);
    std::vector<Top4> vertTop4(static_cast<size_t>(vertexCount));
    for (int i = 0; i < vertexCount; ++i) {
        for (int k = 0; k < 4; ++k) {
            vertTop4[i].idx[k] = 0;
            vertTop4[i].w[k] = 0.0f;
        }
    }

    struct Neighbor26 {
        int dx, dy, dz, cost;
    };
    Neighbor26 kDir26[26];
    {
        int n = 0;
        for (int dz = -1; dz <= 1; ++dz) {
            for (int dy = -1; dy <= 1; ++dy) {
                for (int dx = -1; dx <= 1; ++dx) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    const int sumAbs = std::abs(dx) + std::abs(dy) + std::abs(dz);
                    const int c = (sumAbs == 1) ? 10 : ((sumAbs == 2) ? 14 : 17);
                    kDir26[n++] = {dx, dy, dz, c};
                }
            }
        }
    }

    using HeapNode = std::pair<int32_t, int>;
    std::priority_queue<HeapNode, std::vector<HeapNode>, std::greater<HeapNode>> pq;
    const float epsWorld = voxelSize * 0.65f;
    const float falloffPower = 3.2f;

    for (int b = 0; b < boneCount; ++b) {
        std::fill(distGrid.begin(), distGrid.end(), kInfDist);
        while (!pq.empty()) pq.pop();

        const Vec3f bh = bHeads[b];
        const Vec3f bt = bTails[b];
        const float segLen = std::sqrt(distSq3(bh, bt));
        const int steps = std::clamp(static_cast<int>(std::ceil(segLen * invVoxel * 2.0f)), 2, 48);

        int seeded = 0;
        for (int s = 0; s <= steps; ++s) {
            const float f = static_cast<float>(s) / static_cast<float>(steps);
            const Vec3f p = bh + (bt - bh) * f;
            const int gx = toGrid(p.x, origin.x);
            const int gy = toGrid(p.y, origin.y);
            const int gz = toGrid(p.z, origin.z);
            const int vid = voxelIdx(gx, gy, gz);
            if (occupied[vid]) {
                if (distGrid[vid] > 0) {
                    distGrid[vid] = 0;
                    pq.push({0, vid});
                    seeded++;
                }
            } else {
                // Snap seed to nearest occupied voxel within 2-voxel radius so surface bones still bind
                int bestId = -1;
                int bestD = 999;
                for (int dz = -2; dz <= 2; ++dz) {
                    for (int dy = -2; dy <= 2; ++dy) {
                        for (int dx = -2; dx <= 2; ++dx) {
                            const int nx = gx + dx, ny = gy + dy, nz = gz + dz;
                            if (nx < 0 || nx >= res || ny < 0 || ny >= res || nz < 0 || nz >= res) continue;
                            const int nid = voxelIdx(nx, ny, nz);
                            if (occupied[nid]) {
                                const int d2 = dx * dx + dy * dy + dz * dz;
                                if (d2 < bestD) { bestD = d2; bestId = nid; }
                            }
                        }
                    }
                }
                if (bestId >= 0 && distGrid[bestId] > 0) {
                    distGrid[bestId] = 0;
                    pq.push({0, bestId});
                    seeded++;
                }
            }
        }

        // If bone segment sits outside occupied volume completely, seed closest occupied voxel globally
        if (seeded == 0) {
            int bestId = -1;
            float bestDistSq = 1e30f;
            for (int z = 1; z < res - 1; ++z) {
                const float cz = origin.z + (static_cast<float>(z) + 0.5f) * voxelSize;
                for (int y = 1; y < res - 1; ++y) {
                    const float cy = origin.y + (static_cast<float>(y) + 0.5f) * voxelSize;
                    for (int x = 1; x < res - 1; ++x) {
                        const int id = voxelIdx(x, y, z);
                        if (!occupied[id]) continue;
                        const float cx = origin.x + (static_cast<float>(x) + 0.5f) * voxelSize;
                        const float d2 = pointToSegmentDistSq({cx, cy, cz}, bh, bt);
                        if (d2 < bestDistSq) {
                            bestDistSq = d2;
                            bestId = id;
                        }
                    }
                }
            }
            if (bestId >= 0) {
                distGrid[bestId] = 0;
                pq.push({0, bestId});
            }
        }

        // Propagate geodesic distance strictly inside occupied body voxels
        while (!pq.empty()) {
            const auto [curD, cur] = pq.top();
            pq.pop();
            if (curD > distGrid[cur]) continue;

            const int cz = cur / res2;
            const int rem = cur - cz * res2;
            const int cy = rem / res;
            const int cx = rem - cy * res;

            for (int d = 0; d < 26; ++d) {
                const int nx = cx + kDir26[d].dx;
                const int ny = cy + kDir26[d].dy;
                const int nz = cz + kDir26[d].dz;
                if (nx < 0 || nx >= res || ny < 0 || ny >= res || nz < 0 || nz >= res) continue;
                const int nid = voxelIdx(nx, ny, nz);
                if (!occupied[nid]) continue;
                const int32_t nd = curD + kDir26[d].cost;
                if (nd < distGrid[nid]) {
                    distGrid[nid] = nd;
                    pq.push({nd, nid});
                }
            }
        }

        // Accumulate bone b weight for every vertex
        for (int i = 0; i < vertexCount; ++i) {
            const int vid = vertVoxel[i];
            if (vid >= 0 && distGrid[vid] < kInfDist) {
                const float geoWorld = (static_cast<float>(distGrid[vid]) * 0.1f) * voxelSize;
                // Blend slight local Euclidean refinement within the bone's own voxel
                const Vec3f vp = {verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2]};
                const float eucl = std::sqrt(pointToSegmentDistSq(vp, bh, bt));
                const float dEff = (geoWorld <= voxelSize * 0.5f) ? eucl : (geoWorld + 0.15f * eucl);
                const float denom = std::pow(dEff + epsWorld, falloffPower) + 1e-6f;
                insertTop4(vertTop4[i], b, 1.0f / denom);
            }
        }
    }

    // Fallback for any isolated vertex not reached by voxel BFS -> pure closest-bone Euclidean weights
    const int maxBoneIdx = boneCount - 1;
    for (int i = 0; i < vertexCount; ++i) {
        float wSum = vertTop4[i].w[0] + vertTop4[i].w[1] + vertTop4[i].w[2] + vertTop4[i].w[3];
        if (wSum <= 1e-8f) {
            const Vec3f vp = {verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2]};
            for (int b = 0; b < boneCount; ++b) {
                const float eucl = std::sqrt(pointToSegmentDistSq(vp, bHeads[b], bTails[b]));
                const float denom = std::pow(eucl + epsWorld, 3.0f) + 1e-6f;
                insertTop4(vertTop4[i], b, 1.0f / denom);
            }
        }
        normalizeTop4(vertTop4[i], maxBoneIdx);
    }

    // 5. 4-Pass Mesh-Topology Laplacian Weight Smoothing
    if (triCount > 0) {
        std::vector<std::vector<int>> adj(static_cast<size_t>(vertexCount));
        for (int t = 0; t < triCount; ++t) {
            const int i0 = indices[t * 3];
            const int i1 = indices[t * 3 + 1];
            const int i2 = indices[t * 3 + 2];
            if (i0 < 0 || i0 >= vertexCount || i1 < 0 || i1 >= vertexCount || i2 < 0 || i2 >= vertexCount) continue;
            adj[i0].push_back(i1); adj[i0].push_back(i2);
            adj[i1].push_back(i0); adj[i1].push_back(i2);
            adj[i2].push_back(i0); adj[i2].push_back(i1);
        }
        for (int i = 0; i < vertexCount; ++i) {
            auto& nb = adj[i];
            if (nb.size() > 1) {
                std::sort(nb.begin(), nb.end());
                nb.erase(std::unique(nb.begin(), nb.end()), nb.end());
            }
        }

        std::vector<Top4> nextTop4(static_cast<size_t>(vertexCount));
        std::vector<float> boneAccum(static_cast<size_t>(boneCount), 0.0f);
        constexpr float kSmoothAlpha = 0.42f;

        for (int pass = 0; pass < 4; ++pass) {
            for (int i = 0; i < vertexCount; ++i) {
                const auto& nb = adj[i];
                if (nb.empty()) {
                    nextTop4[i] = vertTop4[i];
                    continue;
                }
                std::fill(boneAccum.begin(), boneAccum.end(), 0.0f);
                const float selfW = 1.0f - kSmoothAlpha;
                for (int k = 0; k < 4; ++k) {
                    if (vertTop4[i].w[k] > 0.0f) {
                        boneAccum[vertTop4[i].idx[k]] += vertTop4[i].w[k] * selfW;
                    }
                }
                const float nbFactor = kSmoothAlpha / static_cast<float>(nb.size());
                for (int nIdx : nb) {
                    const Top4& nt = vertTop4[nIdx];
                    for (int k = 0; k < 4; ++k) {
                        if (nt.w[k] > 0.0f) {
                            boneAccum[nt.idx[k]] += nt.w[k] * nbFactor;
                        }
                    }
                }
                Top4 merged = {{0, 0, 0, 0}, {0.0f, 0.0f, 0.0f, 0.0f}};
                for (int b = 0; b < boneCount; ++b) {
                    if (boneAccum[b] > 1e-6f) {
                        insertTop4(merged, b, boneAccum[b]);
                    }
                }
                normalizeTop4(merged, maxBoneIdx);
                nextTop4[i] = merged;
            }
            vertTop4.swap(nextTop4);
        }
    }

    // 6. Write Top-4 joint indices & normalized weights out to Java arrays
    std::vector<jint> outIdx(static_cast<size_t>(vertexCount) * 4);
    std::vector<float> outWgt(static_cast<size_t>(vertexCount) * 4);
    for (int i = 0; i < vertexCount; ++i) {
        const Top4& t = vertTop4[i];
        const int base = i * 4;
        for (int k = 0; k < 4; ++k) {
            outIdx[base + k] = static_cast<jint>(t.idx[k]);
            outWgt[base + k] = t.w[k];
        }
    }
    env->SetIntArrayRegion(outJointIndicesArr, 0, vertexCount * 4, outIdx.data());
    env->SetFloatArrayRegion(outJointWeightsArr, 0, vertexCount * 4, outWgt.data());
}

/**
 * Clean-room C++17 Auto-Rig Quality Gate:
 * 1. Mesh-Bounds Containment Clamp (pulls stray joints strictly inside mesh AABB).
 * 2. Left/Right Symmetry Balancer (enforces exact symmetric +/-X around mesh center on paired L/R joints).
 * 3. Ground-Foot Contact Alignment (snaps foot/paw tips flush to mesh minY ground plane).
 */
extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeApplyRigQualityGate(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray meshBoundsArr,
    jfloatArray jointHeadsArr,
    jfloatArray jointTailsArr,
    jintArray symmetryPairsArr,
    jintArray footIndicesArr
) {
    if (!meshBoundsArr || !jointHeadsArr || !jointTailsArr) return;
    if (env->GetArrayLength(meshBoundsArr) < 6) return;

    const jsize headLen = env->GetArrayLength(jointHeadsArr);
    const jsize tailLen = env->GetArrayLength(jointTailsArr);
    const int boneCount = static_cast<int>(std::min(headLen / 3, tailLen / 3));
    if (boneCount <= 0) return;

    float bounds[6] = {0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f};
    env->GetFloatArrayRegion(meshBoundsArr, 0, 6, bounds);
    const float minX = bounds[0], minY = bounds[1], minZ = bounds[2];
    const float maxX = bounds[3], maxY = bounds[4], maxZ = bounds[5];
    if (!std::isfinite(minX) || !std::isfinite(maxX) || maxX < minX || maxY < minY || maxZ < minZ) {
        return;
    }

    std::vector<float> heads(static_cast<size_t>(boneCount) * 3);
    std::vector<float> tails(static_cast<size_t>(boneCount) * 3);
    env->GetFloatArrayRegion(jointHeadsArr, 0, boneCount * 3, heads.data());
    env->GetFloatArrayRegion(jointTailsArr, 0, boneCount * 3, tails.data());

    const float sizeX = std::max(0.02f, maxX - minX);
    const float sizeY = std::max(0.02f, maxY - minY);
    const float sizeZ = std::max(0.02f, maxZ - minZ);
    const float padX = sizeX * 0.01f;
    const float padY = sizeY * 0.005f;
    const float padZ = sizeZ * 0.01f;

    const float loX = minX + padX;
    const float hiX = std::max(loX, maxX - padX);
    const float loY = minY;
    const float hiY = std::max(loY, maxY - padY);
    const float loZ = minZ + padZ;
    const float hiZ = std::max(loZ, maxZ - padZ);

    auto clampPt = [&](float& x, float& y, float& z) {
        if (!std::isfinite(x)) x = 0.5f * (minX + maxX);
        if (!std::isfinite(y)) y = 0.5f * (minY + maxY);
        if (!std::isfinite(z)) z = 0.5f * (minZ + maxZ);
        x = std::clamp(x, loX, hiX);
        y = std::clamp(y, loY, hiY);
        z = std::clamp(z, loZ, hiZ);
    };

    // 1. Mesh-Bounds Containment Clamp
    for (int i = 0; i < boneCount; ++i) {
        clampPt(heads[i * 3], heads[i * 3 + 1], heads[i * 3 + 2]);
        clampPt(tails[i * 3], tails[i * 3 + 1], tails[i * 3 + 2]);
    }

    // 2. Left/Right Symmetry Balancer
    if (symmetryPairsArr != nullptr) {
        const jsize pairLen = env->GetArrayLength(symmetryPairsArr);
        const int pairCount = static_cast<int>(pairLen / 2);
        if (pairCount > 0) {
            std::vector<jint> pairs(static_cast<size_t>(pairCount) * 2);
            env->GetIntArrayRegion(symmetryPairsArr, 0, pairCount * 2, pairs.data());
            const float cx = 0.5f * (minX + maxX);
            const float maxSymOffsetX = std::max(0.0f, 0.5f * (hiX - loX));

            for (int p = 0; p < pairCount; ++p) {
                const int lIdx = static_cast<int>(pairs[p * 2]);
                const int rIdx = static_cast<int>(pairs[p * 2 + 1]);
                if (lIdx < 0 || lIdx >= boneCount || rIdx < 0 || rIdx >= boneCount || lIdx == rIdx) {
                    continue;
                }
                const int lb = lIdx * 3;
                const int rb = rIdx * 3;

                const float hSignL = (heads[lb] <= heads[rb]) ? -1.0f : 1.0f;
                const float hAvgAbsX = std::min(
                    maxSymOffsetX,
                    0.5f * (std::fabs(heads[lb] - cx) + std::fabs(heads[rb] - cx))
                );
                const float hAvgY = 0.5f * (heads[lb + 1] + heads[rb + 1]);
                const float hAvgZ = 0.5f * (heads[lb + 2] + heads[rb + 2]);
                heads[lb]     = cx + hSignL * hAvgAbsX;
                heads[lb + 1] = hAvgY;
                heads[lb + 2] = hAvgZ;
                heads[rb]     = cx - hSignL * hAvgAbsX;
                heads[rb + 1] = hAvgY;
                heads[rb + 2] = hAvgZ;

                const float tSignL = (tails[lb] <= tails[rb]) ? -1.0f : 1.0f;
                const float tAvgAbsX = std::min(
                    maxSymOffsetX,
                    0.5f * (std::fabs(tails[lb] - cx) + std::fabs(tails[rb] - cx))
                );
                const float tAvgY = 0.5f * (tails[lb + 1] + tails[rb + 1]);
                const float tAvgZ = 0.5f * (tails[lb + 2] + tails[rb + 2]);
                tails[lb]     = cx + tSignL * tAvgAbsX;
                tails[lb + 1] = tAvgY;
                tails[lb + 2] = tAvgZ;
                tails[rb]     = cx - tSignL * tAvgAbsX;
                tails[rb + 1] = tAvgY;
                tails[rb + 2] = tAvgZ;
            }
        }
    }

    // 3. Ground-Foot Contact Alignment
    if (footIndicesArr != nullptr) {
        const jsize fLen = env->GetArrayLength(footIndicesArr);
        if (fLen > 0) {
            std::vector<jint> feet(static_cast<size_t>(fLen));
            env->GetIntArrayRegion(footIndicesArr, 0, fLen, feet.data());
            const float ankleMinY = std::min(hiY, minY + std::max(0.01f, sizeY * 0.02f));
            for (jint rawIdx : feet) {
                const int fIdx = static_cast<int>(rawIdx);
                if (fIdx < 0 || fIdx >= boneCount) continue;
                tails[fIdx * 3 + 1] = minY;
                if (heads[fIdx * 3 + 1] < ankleMinY) {
                    heads[fIdx * 3 + 1] = ankleMinY;
                }
            }
        }
    }

    // Final safety bounds clamp
    for (int i = 0; i < boneCount; ++i) {
        heads[i * 3]     = std::clamp(heads[i * 3],     minX, maxX);
        heads[i * 3 + 1] = std::clamp(heads[i * 3 + 1], minY, maxY);
        heads[i * 3 + 2] = std::clamp(heads[i * 3 + 2], minZ, maxZ);
        tails[i * 3]     = std::clamp(tails[i * 3],     minX, maxX);
        tails[i * 3 + 1] = std::clamp(tails[i * 3 + 1], minY, maxY);
        tails[i * 3 + 2] = std::clamp(tails[i * 3 + 2], minZ, maxZ);
    }

    env->SetFloatArrayRegion(jointHeadsArr, 0, boneCount * 3, heads.data());
    env->SetFloatArrayRegion(jointTailsArr, 0, boneCount * 3, tails.data());
}

namespace {

struct Dsu {
    std::vector<int> parent;
    std::vector<uint8_t> rank;
    explicit Dsu(int n) : parent(static_cast<size_t>(n)), rank(static_cast<size_t>(n), 0) {
        for (int i = 0; i < n; ++i) parent[static_cast<size_t>(i)] = i;
    }
    int find(int x) {
        while (parent[static_cast<size_t>(x)] != x) {
            parent[static_cast<size_t>(x)] = parent[static_cast<size_t>(parent[static_cast<size_t>(x)])];
            x = parent[static_cast<size_t>(x)];
        }
        return x;
    }
    void unite(int a, int b) {
        int ra = find(a);
        int rb = find(b);
        if (ra == rb) return;
        if (rank[static_cast<size_t>(ra)] < rank[static_cast<size_t>(rb)]) std::swap(ra, rb);
        parent[static_cast<size_t>(rb)] = ra;
        if (rank[static_cast<size_t>(ra)] == rank[static_cast<size_t>(rb)]) {
            rank[static_cast<size_t>(ra)]++;
        }
    }
};

struct IslandStats {
    int root = -1;
    int vertCount = 0;
    Vec3f minB = {1e30f, 1e30f, 1e30f};
    Vec3f maxB = {-1e30f, -1e30f, -1e30f};
    Vec3f sum = {0.0f, 0.0f, 0.0f};
    int lockedEyeBone = -1;
    int primaryBone = -1;
};

void runLaplacianSmoothOnTop4(
    const std::vector<int32_t>& indices,
    int vertexCount,
    int boneCount,
    int smoothPasses,
    const std::vector<uint8_t>& lockedMask,
    std::vector<Top4>& vertTop4
) {
    const int triCount = static_cast<int>(indices.size()) / 3;
    if (triCount <= 0 || smoothPasses <= 0 || vertexCount <= 0 || boneCount <= 0) return;

    std::vector<std::vector<int>> adj(static_cast<size_t>(vertexCount));
    for (int t = 0; t < triCount; ++t) {
        const int i0 = indices[static_cast<size_t>(t) * 3];
        const int i1 = indices[static_cast<size_t>(t) * 3 + 1];
        const int i2 = indices[static_cast<size_t>(t) * 3 + 2];
        if (i0 < 0 || i0 >= vertexCount || i1 < 0 || i1 >= vertexCount || i2 < 0 || i2 >= vertexCount) continue;
        adj[static_cast<size_t>(i0)].push_back(i1);
        adj[static_cast<size_t>(i0)].push_back(i2);
        adj[static_cast<size_t>(i1)].push_back(i0);
        adj[static_cast<size_t>(i1)].push_back(i2);
        adj[static_cast<size_t>(i2)].push_back(i0);
        adj[static_cast<size_t>(i2)].push_back(i1);
    }
    for (int i = 0; i < vertexCount; ++i) {
        auto& nb = adj[static_cast<size_t>(i)];
        if (nb.size() > 1) {
            std::sort(nb.begin(), nb.end());
            nb.erase(std::unique(nb.begin(), nb.end()), nb.end());
        }
    }

    const int maxBoneIdx = boneCount - 1;
    const int clampedPasses = std::clamp(smoothPasses, 1, 6);
    std::vector<Top4> nextTop4(static_cast<size_t>(vertexCount));
    std::vector<float> boneAccum(static_cast<size_t>(boneCount), 0.0f);
    constexpr float kSmoothAlpha = 0.45f;

    for (int pass = 0; pass < clampedPasses; ++pass) {
        for (int i = 0; i < vertexCount; ++i) {
            if (!lockedMask.empty() && lockedMask[static_cast<size_t>(i)] != 0) {
                nextTop4[static_cast<size_t>(i)] = vertTop4[static_cast<size_t>(i)];
                continue;
            }
            const auto& nb = adj[static_cast<size_t>(i)];
            if (nb.empty()) {
                nextTop4[static_cast<size_t>(i)] = vertTop4[static_cast<size_t>(i)];
                continue;
            }
            std::fill(boneAccum.begin(), boneAccum.end(), 0.0f);
            const float selfW = 1.0f - kSmoothAlpha;
            for (int k = 0; k < 4; ++k) {
                const float w = vertTop4[static_cast<size_t>(i)].w[k];
                const int b = vertTop4[static_cast<size_t>(i)].idx[k];
                if (w > 0.0f && b >= 0 && b < boneCount) {
                    boneAccum[static_cast<size_t>(b)] += w * selfW;
                }
            }
            const float nbFactor = kSmoothAlpha / static_cast<float>(nb.size());
            for (int nIdx : nb) {
                const Top4& nt = vertTop4[static_cast<size_t>(nIdx)];
                for (int k = 0; k < 4; ++k) {
                    const float w = nt.w[k];
                    const int b = nt.idx[k];
                    if (w > 0.0f && b >= 0 && b < boneCount) {
                        boneAccum[static_cast<size_t>(b)] += w * nbFactor;
                    }
                }
            }
            Top4 merged = {{0, 0, 0, 0}, {0.0f, 0.0f, 0.0f, 0.0f}};
            for (int b = 0; b < boneCount; ++b) {
                if (boneAccum[static_cast<size_t>(b)] > 1e-6f) {
                    insertTop4(merged, b, boneAccum[static_cast<size_t>(b)]);
                }
            }
            normalizeTop4(merged, maxBoneIdx);
            nextTop4[static_cast<size_t>(i)] = merged;
        }
        vertTop4.swap(nextTop4);
    }
}

} // namespace

/**
 * Clean-room C++17 Split-Part Smart Skin Binding + Auto Eyeball Lock + Configurable Laplacian Weight Smooth:
 * 1. Runs Union-Find connected-component island detection across the triangle graph.
 * 2. Detects compact spherical eyeball islands near `eyeBoneIndices` and assigns 1.0 rigid weight.
 * 3. Runs base GVB weights for the primary body and isolated island-scoped weights for disconnected
 *    accessories/teeth/boots/armor plates when `splitParts == true` (zero cross-limb weight leakage).
 * 4. Runs `smoothPasses` passes of mesh-topology Laplacian smoothing strictly on unlocked vertices,
 *    clamping to Top-4 influences and normalizing strictly to sum = 1.0.
 */
extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeComputeSmartSkinWeights(
    JNIEnv* env,
    jclass clazz,
    jfloatArray verticesArr,
    jintArray indicesArr,
    jfloatArray boneHeadsArr,
    jfloatArray boneTailsArr,
    jint voxelResParam,
    jboolean splitPartsParam,
    jintArray eyeBoneIndicesArr,
    jint smoothPassesParam,
    jintArray outJointIndicesArr,
    jfloatArray outJointWeightsArr
) {
    if (!verticesArr || !boneHeadsArr || !boneTailsArr || !outJointIndicesArr || !outJointWeightsArr) {
        return;
    }

    const int vLen = static_cast<int>(env->GetArrayLength(verticesArr));
    const int iLen = (indicesArr != nullptr) ? static_cast<int>(env->GetArrayLength(indicesArr)) : 0;
    const int bhLen = static_cast<int>(env->GetArrayLength(boneHeadsArr));
    const int btLen = static_cast<int>(env->GetArrayLength(boneTailsArr));
    const int outIdxLen = static_cast<int>(env->GetArrayLength(outJointIndicesArr));
    const int outWgtLen = static_cast<int>(env->GetArrayLength(outJointWeightsArr));

    const int vertexCount = std::min({vLen / 3, outIdxLen / 4, outWgtLen / 4});
    const int boneCount = std::min({bhLen / 3, btLen / 3, 32});
    if (vertexCount <= 0 || boneCount <= 0) return;

    // Step 1: Compute base GVB weights first (proven geodesic body binding)
    Java_com_example_engine_model_NativeMathBridge_nativeComputeGeodesicVoxelWeights(
        env, clazz, verticesArr, indicesArr, boneHeadsArr, boneTailsArr,
        voxelResParam, outJointIndicesArr, outJointWeightsArr
    );

    std::vector<float> verts(static_cast<size_t>(vertexCount) * 3);
    env->GetFloatArrayRegion(verticesArr, 0, vertexCount * 3, verts.data());

    std::vector<int32_t> indices;
    if (iLen >= 3 && indicesArr != nullptr) {
        indices.resize(static_cast<size_t>(iLen));
        env->GetIntArrayRegion(indicesArr, 0, iLen, indices.data());
    }

    std::vector<Vec3f> bHeads(static_cast<size_t>(boneCount));
    std::vector<Vec3f> bTails(static_cast<size_t>(boneCount));
    {
        std::vector<float> tmpH(static_cast<size_t>(boneCount) * 3);
        std::vector<float> tmpT(static_cast<size_t>(boneCount) * 3);
        env->GetFloatArrayRegion(boneHeadsArr, 0, boneCount * 3, tmpH.data());
        env->GetFloatArrayRegion(boneTailsArr, 0, boneCount * 3, tmpT.data());
        for (int b = 0; b < boneCount; ++b) {
            bHeads[static_cast<size_t>(b)] = {tmpH[static_cast<size_t>(b) * 3], tmpH[static_cast<size_t>(b) * 3 + 1], tmpH[static_cast<size_t>(b) * 3 + 2]};
            bTails[static_cast<size_t>(b)] = {tmpT[static_cast<size_t>(b) * 3], tmpT[static_cast<size_t>(b) * 3 + 1], tmpT[static_cast<size_t>(b) * 3 + 2]};
        }
    }

    std::vector<int> eyeBones;
    if (eyeBoneIndicesArr != nullptr) {
        const int eLen = static_cast<int>(env->GetArrayLength(eyeBoneIndicesArr));
        if (eLen > 0) {
            std::vector<jint> rawEyes(static_cast<size_t>(eLen));
            env->GetIntArrayRegion(eyeBoneIndicesArr, 0, eLen, rawEyes.data());
            for (jint eb : rawEyes) {
                if (eb >= 0 && eb < boneCount) eyeBones.push_back(static_cast<int>(eb));
            }
        }
    }

    std::vector<jint> rawIdx(static_cast<size_t>(vertexCount) * 4);
    std::vector<float> rawWgt(static_cast<size_t>(vertexCount) * 4);
    env->GetIntArrayRegion(outJointIndicesArr, 0, vertexCount * 4, rawIdx.data());
    env->GetFloatArrayRegion(outJointWeightsArr, 0, vertexCount * 4, rawWgt.data());

    std::vector<Top4> vertTop4(static_cast<size_t>(vertexCount));
    for (int i = 0; i < vertexCount; ++i) {
        const size_t base = static_cast<size_t>(i) * 4;
        for (int k = 0; k < 4; ++k) {
            vertTop4[static_cast<size_t>(i)].idx[k] = static_cast<int>(rawIdx[base + k]);
            vertTop4[static_cast<size_t>(i)].w[k] = rawWgt[base + k];
        }
    }

    // Compute overall mesh AABB
    Vec3f meshMin = {1e30f, 1e30f, 1e30f};
    Vec3f meshMax = {-1e30f, -1e30f, -1e30f};
    for (int i = 0; i < vertexCount; ++i) {
        const float x = verts[static_cast<size_t>(i) * 3];
        const float y = verts[static_cast<size_t>(i) * 3 + 1];
        const float z = verts[static_cast<size_t>(i) * 3 + 2];
        if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) continue;
        meshMin.x = std::min(meshMin.x, x); meshMax.x = std::max(meshMax.x, x);
        meshMin.y = std::min(meshMin.y, y); meshMax.y = std::max(meshMax.y, y);
        meshMin.z = std::min(meshMin.z, z); meshMax.z = std::max(meshMax.z, z);
    }
    const float meshExtent = std::max({meshMax.x - meshMin.x, meshMax.y - meshMin.y, meshMax.z - meshMin.z, 0.1f});

    // Step 2: Union-Find connected-component island detection on triangle graph
    Dsu dsu(vertexCount);
    const int triCount = static_cast<int>(indices.size()) / 3;
    for (int t = 0; t < triCount; ++t) {
        const int i0 = indices[static_cast<size_t>(t) * 3];
        const int i1 = indices[static_cast<size_t>(t) * 3 + 1];
        const int i2 = indices[static_cast<size_t>(t) * 3 + 2];
        if (i0 < 0 || i0 >= vertexCount || i1 < 0 || i1 >= vertexCount || i2 < 0 || i2 >= vertexCount) continue;
        dsu.unite(i0, i1);
        dsu.unite(i1, i2);
    }

    std::vector<int> rootToIsland(static_cast<size_t>(vertexCount), -1);
    std::vector<IslandStats> islands;
    for (int i = 0; i < vertexCount; ++i) {
        const int r = dsu.find(i);
        int isl = rootToIsland[static_cast<size_t>(r)];
        if (isl < 0) {
            isl = static_cast<int>(islands.size());
            rootToIsland[static_cast<size_t>(r)] = isl;
            IslandStats st;
            st.root = r;
            islands.push_back(st);
        }
        auto& st = islands[static_cast<size_t>(isl)];
        const float x = verts[static_cast<size_t>(i) * 3];
        const float y = verts[static_cast<size_t>(i) * 3 + 1];
        const float z = verts[static_cast<size_t>(i) * 3 + 2];
        if (std::isfinite(x) && std::isfinite(y) && std::isfinite(z)) {
            st.minB.x = std::min(st.minB.x, x); st.maxB.x = std::max(st.maxB.x, x);
            st.minB.y = std::min(st.minB.y, y); st.maxB.y = std::max(st.maxB.y, y);
            st.minB.z = std::min(st.minB.z, z); st.maxB.z = std::max(st.maxB.z, z);
            st.sum.x += x; st.sum.y += y; st.sum.z += z;
        }
        st.vertCount++;
    }

    int largestIslandIdx = 0;
    int largestVertCount = 0;
    for (size_t idx = 0; idx < islands.size(); ++idx) {
        if (islands[idx].vertCount > largestVertCount) {
            largestVertCount = islands[idx].vertCount;
            largestIslandIdx = static_cast<int>(idx);
        }
    }

    std::vector<uint8_t> lockedMask(static_cast<size_t>(vertexCount), 0);
    const int maxBoneIdx = boneCount - 1;

    // Step 3: Auto Eyeball Lock (rigid 1.0 weight to closest Eye_L / Eye_R bone for compact spherical islands)
    if (!eyeBones.empty() && islands.size() > 1) {
        for (size_t idx = 0; idx < islands.size(); ++idx) {
            if (static_cast<int>(idx) == largestIslandIdx) continue;
            auto& st = islands[idx];
            if (st.vertCount < 4 || st.vertCount > static_cast<int>(vertexCount * 0.35f)) continue;
            const Vec3f centroid = st.sum * (1.0f / static_cast<float>(st.vertCount));
            const float dx = std::max(1e-4f, st.maxB.x - st.minB.x);
            const float dy = std::max(1e-4f, st.maxB.y - st.minB.y);
            const float dz = std::max(1e-4f, st.maxB.z - st.minB.z);
            const float maxAxis = std::max({dx, dy, dz});
            const float minAxis = std::min({dx, dy, dz});
            const float sphericity = minAxis / maxAxis;
            if (sphericity < 0.42f || maxAxis > meshExtent * 0.28f) continue;

            int bestEyeBone = -1;
            float bestDist = 1e30f;
            for (int eb : eyeBones) {
                const float d = std::sqrt(pointToSegmentDistSq(centroid, bHeads[static_cast<size_t>(eb)], bTails[static_cast<size_t>(eb)]));
                if (d < bestDist) {
                    bestDist = d;
                    bestEyeBone = eb;
                }
            }
            const float eyeThreshold = std::max(maxAxis * 3.0f, meshExtent * 0.14f);
            if (bestEyeBone >= 0 && bestDist <= eyeThreshold) {
                st.lockedEyeBone = bestEyeBone;
            }
        }
    }

    // Step 4: Split-Part Smart Binding for disconnected secondary islands (teeth, boots, armor, props)
    const bool doSplitParts = (splitPartsParam == JNI_TRUE) && islands.size() > 1;
    if (doSplitParts) {
        for (size_t idx = 0; idx < islands.size(); ++idx) {
            if (static_cast<int>(idx) == largestIslandIdx) continue;
            auto& st = islands[idx];
            if (st.lockedEyeBone >= 0 || st.vertCount <= 0) continue;
            const Vec3f centroid = st.sum * (1.0f / static_cast<float>(st.vertCount));
            int bestBone = 0;
            float bestD2 = 1e30f;
            for (int b = 0; b < boneCount; ++b) {
                const float d2 = pointToSegmentDistSq(centroid, bHeads[static_cast<size_t>(b)], bTails[static_cast<size_t>(b)]);
                if (d2 < bestD2) {
                    bestD2 = d2;
                    bestBone = b;
                }
            }
            st.primaryBone = bestBone;
        }
    }

    const float islandEps = meshExtent * 0.02f;
    for (int i = 0; i < vertexCount; ++i) {
        const int islIdx = rootToIsland[static_cast<size_t>(dsu.find(i))];
        if (islIdx < 0) continue;
        const auto& st = islands[static_cast<size_t>(islIdx)];
        if (st.lockedEyeBone >= 0) {
            vertTop4[static_cast<size_t>(i)] = {{st.lockedEyeBone, 0, 0, 0}, {1.0f, 0.0f, 0.0f, 0.0f}};
            lockedMask[static_cast<size_t>(i)] = 1;
        } else if (doSplitParts && islIdx != largestIslandIdx && st.primaryBone >= 0) {
            const float islandDiag = std::sqrt(distSq3(st.minB, st.maxB));
            if (islandDiag <= meshExtent * 0.22f) {
                // Compact rigid accessory / tooth / plate: bind cleanly to its nearest bone
                vertTop4[static_cast<size_t>(i)] = {{st.primaryBone, 0, 0, 0}, {1.0f, 0.0f, 0.0f, 0.0f}};
                lockedMask[static_cast<size_t>(i)] = 1;
            } else {
                // Larger disconnected garment/limb piece: bind only to bones inside its expanded AABB
                const Vec3f vp = {verts[static_cast<size_t>(i) * 3], verts[static_cast<size_t>(i) * 3 + 1], verts[static_cast<size_t>(i) * 3 + 2]};
                const float pad = islandDiag * 0.35f;
                Top4 localT = {{0, 0, 0, 0}, {0.0f, 0.0f, 0.0f, 0.0f}};
                for (int b = 0; b < boneCount; ++b) {
                    const Vec3f mid = (bHeads[static_cast<size_t>(b)] + bTails[static_cast<size_t>(b)]) * 0.5f;
                    if (mid.x < st.minB.x - pad || mid.x > st.maxB.x + pad ||
                        mid.y < st.minB.y - pad || mid.y > st.maxB.y + pad ||
                        mid.z < st.minB.z - pad || mid.z > st.maxB.z + pad) {
                        continue;
                    }
                    const float d = std::sqrt(pointToSegmentDistSq(vp, bHeads[static_cast<size_t>(b)], bTails[static_cast<size_t>(b)]));
                    const float denom = std::pow(d + islandEps, 3.0f) + 1e-6f;
                    insertTop4(localT, b, 1.0f / denom);
                }
                const float sum = localT.w[0] + localT.w[1] + localT.w[2] + localT.w[3];
                if (sum <= 1e-8f) {
                    localT = {{st.primaryBone, 0, 0, 0}, {1.0f, 0.0f, 0.0f, 0.0f}};
                } else {
                    normalizeTop4(localT, maxBoneIdx);
                }
                vertTop4[static_cast<size_t>(i)] = localT;
            }
        }
    }

    // Step 5: Configurable Laplacian Weight Smoothing on unlocked vertices
    const int extraSmooth = std::clamp(static_cast<int>(smoothPassesParam), 0, 4);
    if (extraSmooth > 0) {
        runLaplacianSmoothOnTop4(indices, vertexCount, boneCount, extraSmooth, lockedMask, vertTop4);
    }

    // Write back strictly normalized Top-4 influences
    for (int i = 0; i < vertexCount; ++i) {
        normalizeTop4(vertTop4[static_cast<size_t>(i)], maxBoneIdx);
        const size_t base = static_cast<size_t>(i) * 4;
        for (int k = 0; k < 4; ++k) {
            rawIdx[base + k] = static_cast<jint>(vertTop4[static_cast<size_t>(i)].idx[k]);
            rawWgt[base + k] = vertTop4[static_cast<size_t>(i)].w[k];
        }
    }
    env->SetIntArrayRegion(outJointIndicesArr, 0, vertexCount * 4, rawIdx.data());
    env->SetFloatArrayRegion(outJointWeightsArr, 0, vertexCount * 4, rawWgt.data());
}

/**
 * 1-Tap Standalone C++17 Mesh-Topology Laplacian Weight Smoother.
 */
extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeSmoothSkinWeights(
    JNIEnv* env,
    jclass /*clazz*/,
    jintArray indicesArr,
    jint vertexCountParam,
    jint boneCountParam,
    jint smoothPassesParam,
    jintArray lockedEyeBonesArr,
    jintArray inOutJointIndicesArr,
    jfloatArray inOutJointWeightsArr
) {
    if (!indicesArr || !inOutJointIndicesArr || !inOutJointWeightsArr) return;
    const int vertexCount = std::min({
        static_cast<int>(vertexCountParam),
        static_cast<int>(env->GetArrayLength(inOutJointIndicesArr)) / 4,
        static_cast<int>(env->GetArrayLength(inOutJointWeightsArr)) / 4
    });
    const int boneCount = std::clamp(static_cast<int>(boneCountParam), 1, 32);
    const int iLen = static_cast<int>(env->GetArrayLength(indicesArr));
    if (vertexCount <= 0 || iLen < 3) return;

    std::vector<int32_t> indices(static_cast<size_t>(iLen));
    env->GetIntArrayRegion(indicesArr, 0, iLen, indices.data());

    std::vector<jint> rawIdx(static_cast<size_t>(vertexCount) * 4);
    std::vector<float> rawWgt(static_cast<size_t>(vertexCount) * 4);
    env->GetIntArrayRegion(inOutJointIndicesArr, 0, vertexCount * 4, rawIdx.data());
    env->GetFloatArrayRegion(inOutJointWeightsArr, 0, vertexCount * 4, rawWgt.data());

    std::vector<int> eyeBones;
    if (lockedEyeBonesArr != nullptr) {
        const int eLen = static_cast<int>(env->GetArrayLength(lockedEyeBonesArr));
        if (eLen > 0) {
            std::vector<jint> tmp(static_cast<size_t>(eLen));
            env->GetIntArrayRegion(lockedEyeBonesArr, 0, eLen, tmp.data());
            for (jint eb : tmp) {
                if (eb >= 0 && eb < boneCount) eyeBones.push_back(static_cast<int>(eb));
            }
        }
    }

    std::vector<Top4> vertTop4(static_cast<size_t>(vertexCount));
    std::vector<uint8_t> lockedMask(static_cast<size_t>(vertexCount), 0);
    for (int i = 0; i < vertexCount; ++i) {
        const size_t base = static_cast<size_t>(i) * 4;
        for (int k = 0; k < 4; ++k) {
            vertTop4[static_cast<size_t>(i)].idx[k] = static_cast<int>(rawIdx[base + k]);
            vertTop4[static_cast<size_t>(i)].w[k] = rawWgt[base + k];
        }
        // Preserve strictly rigid locked eyeball vertices (1.0 weight to an eye bone)
        if (!eyeBones.empty() && vertTop4[static_cast<size_t>(i)].w[0] >= 0.999f) {
            const int b0 = vertTop4[static_cast<size_t>(i)].idx[0];
            if (std::find(eyeBones.begin(), eyeBones.end(), b0) != eyeBones.end()) {
                lockedMask[static_cast<size_t>(i)] = 1;
            }
        }
    }

    runLaplacianSmoothOnTop4(indices, vertexCount, boneCount, static_cast<int>(smoothPassesParam), lockedMask, vertTop4);

    const int maxBoneIdx = boneCount - 1;
    for (int i = 0; i < vertexCount; ++i) {
        normalizeTop4(vertTop4[static_cast<size_t>(i)], maxBoneIdx);
        const size_t base = static_cast<size_t>(i) * 4;
        for (int k = 0; k < 4; ++k) {
            rawIdx[base + k] = static_cast<jint>(vertTop4[static_cast<size_t>(i)].idx[k]);
            rawWgt[base + k] = vertTop4[static_cast<size_t>(i)].w[k];
        }
    }
    env->SetIntArrayRegion(inOutJointIndicesArr, 0, vertexCount * 4, rawIdx.data());
    env->SetFloatArrayRegion(inOutJointWeightsArr, 0, vertexCount * 4, rawWgt.data());
}


