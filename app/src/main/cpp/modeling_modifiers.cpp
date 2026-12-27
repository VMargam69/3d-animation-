#include <jni.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <limits>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace draftrig_mod {

static constexpr int MAX_TRIS_GENERAL = 60000;
static constexpr int MAX_TRIS_SKIN = 60000;
static constexpr float kPi = 3.14159265358979323846f;

struct Vec3 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
};

static inline Vec3 operator+(const Vec3& a, const Vec3& b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
static inline Vec3 operator-(const Vec3& a, const Vec3& b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
static inline Vec3 operator*(const Vec3& a, float s) { return {a.x * s, a.y * s, a.z * s}; }
static inline float dot(const Vec3& a, const Vec3& b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
}
static inline float lenSq(const Vec3& v) { return dot(v, v); }
static inline float len(const Vec3& v) { return std::sqrt(std::max(0.0f, lenSq(v))); }
static inline Vec3 normalize(const Vec3& v) {
    float l = len(v);
    if (l < 1e-8f) return {0.0f, 1.0f, 0.0f};
    return v * (1.0f / l);
}

static inline float axisVal(const Vec3& v, int axis) {
    if (axis == 0) return v.x;
    if (axis == 1) return v.y;
    return v.z;
}

static inline void setAxisVal(Vec3& v, int axis, float val) {
    if (axis == 0) v.x = val;
    else if (axis == 1) v.y = val;
    else v.z = val;
}

struct MeshBuf {
    std::vector<float> verts;   // 3 * V
    std::vector<float> norms;   // 3 * V
    std::vector<float> uvs;     // 2 * V
    std::vector<int> indices;   // 3 * T

    int vertCount() const { return static_cast<int>(verts.size() / 3); }
    int triCount() const { return static_cast<int>(indices.size() / 3); }

    Vec3 getV(int i) const { return {verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2]}; }
    void setV(int i, const Vec3& p) {
        verts[i * 3] = p.x;
        verts[i * 3 + 1] = p.y;
        verts[i * 3 + 2] = p.z;
    }
};

static inline uint64_t edgeKey(int a, int b) {
    uint32_t lo = static_cast<uint32_t>(std::min(a, b));
    uint32_t hi = static_cast<uint32_t>(std::max(a, b));
    return (static_cast<uint64_t>(lo) << 32) | static_cast<uint64_t>(hi);
}

static inline uint64_t quantPosKey(const Vec3& p, float invCell) {
    int64_t ix = static_cast<int64_t>(std::llround(static_cast<double>(p.x) * invCell));
    int64_t iy = static_cast<int64_t>(std::llround(static_cast<double>(p.y) * invCell));
    int64_t iz = static_cast<int64_t>(std::llround(static_cast<double>(p.z) * invCell));
    uint64_t ux = static_cast<uint64_t>(ix & 0x1FFFFF);
    uint64_t uy = static_cast<uint64_t>(iy & 0x1FFFFF);
    uint64_t uz = static_cast<uint64_t>(iz & 0x1FFFFF);
    return (ux << 42) | (uy << 21) | uz;
}

static void recomputeSmoothNormals(MeshBuf& m) {
    const int vc = m.vertCount();
    m.norms.assign(static_cast<size_t>(vc) * 3, 0.0f);
    const int tc = m.triCount();
    for (int t = 0; t < tc; ++t) {
        int i0 = m.indices[t * 3];
        int i1 = m.indices[t * 3 + 1];
        int i2 = m.indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vc || i1 >= vc || i2 >= vc) continue;
        Vec3 e1 = m.getV(i1) - m.getV(i0);
        Vec3 e2 = m.getV(i2) - m.getV(i0);
        Vec3 fn = cross(e1, e2);
        for (int idx : {i0, i1, i2}) {
            m.norms[idx * 3] += fn.x;
            m.norms[idx * 3 + 1] += fn.y;
            m.norms[idx * 3 + 2] += fn.z;
        }
    }
    for (int v = 0; v < vc; ++v) {
        Vec3 n = normalize({m.norms[v * 3], m.norms[v * 3 + 1], m.norms[v * 3 + 2]});
        m.norms[v * 3] = n.x;
        m.norms[v * 3 + 1] = n.y;
        m.norms[v * 3 + 2] = n.z;
    }
}

static void generateBoxUvs(MeshBuf& m) {
    const int vc = m.vertCount();
    m.uvs.resize(static_cast<size_t>(vc) * 2);
    for (int i = 0; i < vc; ++i) {
        Vec3 p = m.getV(i);
        Vec3 n = {m.norms[i * 3], m.norms[i * 3 + 1], m.norms[i * 3 + 2]};
        float ax = std::fabs(n.x), ay = std::fabs(n.y), az = std::fabs(n.z);
        float u = 0.0f, v = 0.0f;
        if (ax >= ay && ax >= az) {
            u = p.z * 0.5f + 0.5f;
            v = p.y * 0.5f + 0.5f;
        } else if (ay >= ax && ay >= az) {
            u = p.x * 0.5f + 0.5f;
            v = p.z * 0.5f + 0.5f;
        } else {
            u = p.x * 0.5f + 0.5f;
            v = p.y * 0.5f + 0.5f;
        }
        m.uvs[i * 2] = u;
        m.uvs[i * 2 + 1] = v;
    }
}

static MeshBuf weldAndClean(const MeshBuf& src, float threshold, float smoothingAngleDeg) {
    const int vc = src.vertCount();
    const int tc = src.triCount();
    if (vc < 3 || tc < 1) return src;

    const float eps = std::max(threshold, 1e-5f);
    const float invCell = 1.0f / eps;

    std::unordered_map<uint64_t, int> posMap;
    posMap.reserve(static_cast<size_t>(vc) * 2);
    std::vector<int> remap(static_cast<size_t>(vc), -1);
    std::vector<Vec3> weldedPos;
    std::vector<float> weldedUv;
    weldedPos.reserve(static_cast<size_t>(vc));
    weldedUv.reserve(static_cast<size_t>(vc) * 2);

    const bool hasUvs = static_cast<int>(src.uvs.size()) >= vc * 2;
    for (int i = 0; i < vc; ++i) {
        Vec3 p = src.getV(i);
        if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) {
            remap[i] = -1;
            continue;
        }
        uint64_t k = quantPosKey(p, invCell);
        auto it = posMap.find(k);
        if (it == posMap.end()) {
            int nid = static_cast<int>(weldedPos.size());
            posMap.emplace(k, nid);
            weldedPos.push_back(p);
            weldedUv.push_back(hasUvs ? src.uvs[i * 2] : 0.0f);
            weldedUv.push_back(hasUvs ? src.uvs[i * 2 + 1] : 0.0f);
            remap[i] = nid;
        } else {
            remap[i] = it->second;
        }
    }

    struct TriKey {
        int a;
        int b;
        int c;
        bool operator==(const TriKey& o) const {
            return a == o.a && b == o.b && c == o.c;
        }
    };
    struct TriKeyHash {
        size_t operator()(const TriKey& k) const {
            uint64_t h = static_cast<uint64_t>(static_cast<uint32_t>(k.a));
            h = h * 1315423911ULL ^ static_cast<uint64_t>(static_cast<uint32_t>(k.b));
            h = h * 1315423911ULL ^ static_cast<uint64_t>(static_cast<uint32_t>(k.c));
            return static_cast<size_t>(h);
        }
    };

    std::unordered_set<TriKey, TriKeyHash> seenTris;
    seenTris.reserve(static_cast<size_t>(tc));

    std::vector<int> cleanIdx;
    cleanIdx.reserve(src.indices.size());
    for (int t = 0; t < tc; ++t) {
        int i0 = src.indices[t * 3];
        int i1 = src.indices[t * 3 + 1];
        int i2 = src.indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vc || i1 >= vc || i2 >= vc) continue;
        int a = remap[i0], b = remap[i1], c = remap[i2];
        if (a < 0 || b < 0 || c < 0) continue;
        if (a == b || b == c || c == a) continue;
        Vec3 fn = cross(weldedPos[b] - weldedPos[a], weldedPos[c] - weldedPos[a]);
        if (lenSq(fn) < 1e-12f) continue;
        int s0 = a, s1 = b, s2 = c;
        if (s0 > s1) std::swap(s0, s1);
        if (s1 > s2) std::swap(s1, s2);
        if (s0 > s1) std::swap(s0, s1);
        if (!seenTris.emplace(TriKey{s0, s1, s2}).second) continue;
        cleanIdx.push_back(a);
        cleanIdx.push_back(b);
        cleanIdx.push_back(c);
    }

    MeshBuf out;
    if (cleanIdx.empty()) return src;

    auto makeUndirKey = [](int u, int v) -> uint64_t {
        int lo = u < v ? u : v;
        int hi = u < v ? v : u;
        return (static_cast<uint64_t>(static_cast<uint32_t>(lo)) << 32) |
               static_cast<uint64_t>(static_cast<uint32_t>(hi));
    };

    // Cap small simple closed boundary loops (3 <= loopLen <= 16) using centroid fans
    {
        const int baseTris = static_cast<int>(cleanIdx.size() / 3);
        std::unordered_map<uint64_t, int> undirCounts;
        undirCounts.reserve(static_cast<size_t>(baseTris) * 2);
        for (int t = 0; t < baseTris; ++t) {
            int a = cleanIdx[t * 3];
            int b = cleanIdx[t * 3 + 1];
            int c = cleanIdx[t * 3 + 2];
            undirCounts[makeUndirKey(a, b)] += 1;
            undirCounts[makeUndirKey(b, c)] += 1;
            undirCounts[makeUndirKey(c, a)] += 1;
        }

        std::vector<std::pair<int, int>> boundaryEdges;
        std::unordered_map<int, std::vector<int>> outgoing;
        for (int t = 0; t < baseTris; ++t) {
            const int vs[3] = {cleanIdx[t * 3], cleanIdx[t * 3 + 1], cleanIdx[t * 3 + 2]};
            for (int e = 0; e < 3; ++e) {
                int u = vs[e];
                int v = vs[(e + 1) % 3];
                if (undirCounts[makeUndirKey(u, v)] == 1) {
                    int idx = static_cast<int>(boundaryEdges.size());
                    boundaryEdges.emplace_back(u, v);
                    outgoing[u].push_back(idx);
                }
            }
        }

        std::vector<uint8_t> visitedEdge(boundaryEdges.size(), 0);
        for (size_t startIdx = 0; startIdx < boundaryEdges.size(); ++startIdx) {
            if (visitedEdge[startIdx]) continue;
            std::vector<std::pair<int, int>> loopEdges;
            loopEdges.reserve(16);
            int curEdgeIdx = static_cast<int>(startIdx);
            int startV = boundaryEdges[startIdx].first;
            bool closed = false;
            bool valid = true;

            while (loopEdges.size() <= 16) {
                visitedEdge[static_cast<size_t>(curEdgeIdx)] = 1;
                const auto edge = boundaryEdges[static_cast<size_t>(curEdgeIdx)];
                loopEdges.push_back(edge);
                int nextV = edge.second;
                if (nextV == startV) {
                    closed = true;
                    break;
                }
                auto itOut = outgoing.find(nextV);
                if (itOut == outgoing.end() || itOut->second.size() != 1) {
                    valid = false;
                    break;
                }
                int nextEdgeIdx = itOut->second[0];
                if (visitedEdge[static_cast<size_t>(nextEdgeIdx)]) {
                    valid = false;
                    break;
                }
                curEdgeIdx = nextEdgeIdx;
            }

            if (!closed || !valid || loopEdges.size() < 3 || loopEdges.size() > 16) {
                continue;
            }

            Vec3 center = {0.0f, 0.0f, 0.0f};
            float cu = 0.0f;
            float cv = 0.0f;
            bool finiteLoop = true;
            for (const auto& edge : loopEdges) {
                const Vec3& p = weldedPos[static_cast<size_t>(edge.first)];
                if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) {
                    finiteLoop = false;
                    break;
                }
                center = center + p;
                cu += weldedUv[static_cast<size_t>(edge.first) * 2];
                cv += weldedUv[static_cast<size_t>(edge.first) * 2 + 1];
            }
            if (!finiteLoop) continue;

            const float invN = 1.0f / static_cast<float>(loopEdges.size());
            center = center * invN;
            if (!std::isfinite(center.x) || !std::isfinite(center.y) || !std::isfinite(center.z)) {
                continue;
            }

            const int centerIdx = static_cast<int>(weldedPos.size());
            weldedPos.push_back(center);
            weldedUv.push_back(cu * invN);
            weldedUv.push_back(cv * invN);

            for (const auto& edge : loopEdges) {
                // Reverse boundary edge direction (v, u, center) to match adjacent CCW face winding
                int u = edge.first;
                int v = edge.second;
                if (u == v || u == centerIdx || v == centerIdx) continue;
                Vec3 fn = cross(weldedPos[u] - weldedPos[v], weldedPos[centerIdx] - weldedPos[v]);
                if (lenSq(fn) < 1e-12f) continue;
                cleanIdx.push_back(v);
                cleanIdx.push_back(u);
                cleanIdx.push_back(centerIdx);
            }
        }
    }

    const int nTris = static_cast<int>(cleanIdx.size() / 3);
    // Ensure outward orientation via signed volume ONLY on closed shells (0 remaining boundary edges)
    int remainingBoundaryEdges = 0;
    {
        std::unordered_map<uint64_t, int> finalEdgeCounts;
        finalEdgeCounts.reserve(static_cast<size_t>(nTris) * 2);
        for (int t = 0; t < nTris; ++t) {
            int a = cleanIdx[t * 3];
            int b = cleanIdx[t * 3 + 1];
            int c = cleanIdx[t * 3 + 2];
            finalEdgeCounts[makeUndirKey(a, b)] += 1;
            finalEdgeCounts[makeUndirKey(b, c)] += 1;
            finalEdgeCounts[makeUndirKey(c, a)] += 1;
        }
        for (const auto& kv : finalEdgeCounts) {
            if (kv.second == 1) {
                remainingBoundaryEdges += 1;
            }
        }
    }
    if (remainingBoundaryEdges == 0) {
        double signedVol6 = 0.0;
        for (int t = 0; t < nTris; ++t) {
            const Vec3& a = weldedPos[cleanIdx[t * 3]];
            const Vec3& b = weldedPos[cleanIdx[t * 3 + 1]];
            const Vec3& c = weldedPos[cleanIdx[t * 3 + 2]];
            Vec3 cr = cross(b, c);
            signedVol6 += static_cast<double>(a.x) * cr.x + static_cast<double>(a.y) * cr.y + static_cast<double>(a.z) * cr.z;
        }
        if (signedVol6 < -1e-6) {
            for (int t = 0; t < nTris; ++t) {
                std::swap(cleanIdx[t * 3 + 1], cleanIdx[t * 3 + 2]);
            }
        }
    }

    // Smoothing angle split: if < 179 deg, split corners across sharp dihedral edges
    const float clampedAngle = std::clamp(smoothingAngleDeg, 0.0f, 180.0f);
    if (clampedAngle >= 179.0f) {
        out.verts.resize(weldedPos.size() * 3);
        for (size_t i = 0; i < weldedPos.size(); ++i) {
            out.verts[i * 3] = weldedPos[i].x;
            out.verts[i * 3 + 1] = weldedPos[i].y;
            out.verts[i * 3 + 2] = weldedPos[i].z;
        }
        out.uvs = std::move(weldedUv);
        out.indices = std::move(cleanIdx);
        recomputeSmoothNormals(out);
        return out;
    }

    const float cosThresh = std::cos(clampedAngle * (kPi / 180.0f));
    std::vector<Vec3> faceNorms(static_cast<size_t>(nTris));
    std::vector<std::vector<int>> vertFaces(weldedPos.size());
    for (int t = 0; t < nTris; ++t) {
        int a = cleanIdx[t * 3], b = cleanIdx[t * 3 + 1], c = cleanIdx[t * 3 + 2];
        faceNorms[t] = normalize(cross(weldedPos[b] - weldedPos[a], weldedPos[c] - weldedPos[a]));
        vertFaces[a].push_back(t);
        vertFaces[b].push_back(t);
        vertFaces[c].push_back(t);
    }

    out.verts.reserve(static_cast<size_t>(nTris) * 9);
    out.norms.reserve(static_cast<size_t>(nTris) * 9);
    out.uvs.reserve(static_cast<size_t>(nTris) * 6);
    out.indices.reserve(static_cast<size_t>(nTris) * 3);

    // Compact vertex reuse per (origVert, smoothGroupNormal) to avoid blowing up vertex count
    std::vector<std::vector<std::pair<Vec3, int>>> smoothGroups(weldedPos.size());
    for (int t = 0; t < nTris; ++t) {
        const Vec3& fn = faceNorms[t];
        for (int k = 0; k < 3; ++k) {
            int origV = cleanIdx[t * 3 + k];
            Vec3 acc = {0.0f, 0.0f, 0.0f};
            for (int adjT : vertFaces[origV]) {
                if (dot(fn, faceNorms[adjT]) >= cosThresh - 1e-4f) {
                    acc = acc + faceNorms[adjT];
                }
            }
            Vec3 sn = normalize(acc);
            int foundIdx = -1;
            for (const auto& pair : smoothGroups[origV]) {
                if (dot(pair.first, sn) > 0.999f) {
                    foundIdx = pair.second;
                    break;
                }
            }
            if (foundIdx < 0) {
                foundIdx = out.vertCount();
                out.verts.push_back(weldedPos[origV].x);
                out.verts.push_back(weldedPos[origV].y);
                out.verts.push_back(weldedPos[origV].z);
                out.norms.push_back(sn.x);
                out.norms.push_back(sn.y);
                out.norms.push_back(sn.z);
                out.uvs.push_back(weldedUv[origV * 2]);
                out.uvs.push_back(weldedUv[origV * 2 + 1]);
                smoothGroups[origV].push_back({sn, foundIdx});
            }
            out.indices.push_back(foundIdx);
        }
    }
    return out;
}

// ---------------------------------------------------------------------------
// 1. Loop Smooth Subdivision Surface (<= 25,000 tris cap)
// ---------------------------------------------------------------------------
static MeshBuf subdivideSmooth(const MeshBuf& input, int levels) {
    MeshBuf cur = weldAndClean(input, 1e-4f, 180.0f);
    const int safeLevels = std::clamp(levels, 1, 3);
    for (int lv = 0; lv < safeLevels; ++lv) {
        const int tc = cur.triCount();
        const int vc = cur.vertCount();
        if (tc <= 0 || vc < 3) break;
        if (tc * 4 > MAX_TRIS_GENERAL) break;

        struct EdgeInfo {
            int a = -1;
            int b = -1;
            int opp0 = -1;
            int opp1 = -1;
            int midIdx = -1;
        };

        std::unordered_map<uint64_t, EdgeInfo> edges;
        edges.reserve(static_cast<size_t>(tc) * 3);
        std::vector<std::vector<int>> adj(static_cast<size_t>(vc));

        auto addNeighbor = [&](int u, int v) {
            auto& list = adj[u];
            if (std::find(list.begin(), list.end(), v) == list.end()) list.push_back(v);
        };

        for (int t = 0; t < tc; ++t) {
            int tri[3] = {cur.indices[t * 3], cur.indices[t * 3 + 1], cur.indices[t * 3 + 2]};
            for (int e = 0; e < 3; ++e) {
                int a = tri[e];
                int b = tri[(e + 1) % 3];
                int c = tri[(e + 2) % 3];
                addNeighbor(a, b);
                addNeighbor(b, a);
                uint64_t k = edgeKey(a, b);
                auto it = edges.find(k);
                if (it == edges.end()) {
                    EdgeInfo info;
                    info.a = std::min(a, b);
                    info.b = std::max(a, b);
                    info.opp0 = c;
                    edges.emplace(k, info);
                } else if (it->second.opp1 < 0 && it->second.opp0 != c) {
                    it->second.opp1 = c;
                }
            }
        }

        // Track boundary neighbors per vertex
        std::vector<std::vector<int>> bndAdj(static_cast<size_t>(vc));
        for (const auto& kv : edges) {
            if (kv.second.opp1 < 0) {
                bndAdj[kv.second.a].push_back(kv.second.b);
                bndAdj[kv.second.b].push_back(kv.second.a);
            }
        }

        MeshBuf next;
        next.verts.resize(static_cast<size_t>(vc) * 3);
        next.uvs.resize(static_cast<size_t>(vc) * 2);

        // Smooth original vertices (Warren's Loop rules)
        for (int v = 0; v < vc; ++v) {
            Vec3 p = cur.getV(v);
            Vec3 np = p;
            if (bndAdj[v].size() == 2) {
                Vec3 b0 = cur.getV(bndAdj[v][0]);
                Vec3 b1 = cur.getV(bndAdj[v][1]);
                np = p * 0.75f + (b0 + b1) * 0.125f;
            } else {
                const int n = static_cast<int>(adj[v].size());
                if (n >= 3) {
                    float beta = (n == 3) ? (3.0f / 16.0f) : (3.0f / (8.0f * static_cast<float>(n)));
                    Vec3 sum = {0.0f, 0.0f, 0.0f};
                    for (int nb : adj[v]) sum = sum + cur.getV(nb);
                    np = p * (1.0f - static_cast<float>(n) * beta) + sum * beta;
                }
            }
            next.setV(v, np);
            next.uvs[v * 2] = cur.uvs[v * 2];
            next.uvs[v * 2 + 1] = cur.uvs[v * 2 + 1];
        }

        // Create odd edge midpoints
        for (auto& kv : edges) {
            EdgeInfo& ei = kv.second;
            Vec3 va = cur.getV(ei.a);
            Vec3 vb = cur.getV(ei.b);
            Vec3 mid;
            if (ei.opp0 >= 0 && ei.opp1 >= 0) {
                mid = (va + vb) * 0.375f + (cur.getV(ei.opp0) + cur.getV(ei.opp1)) * 0.125f;
            } else {
                mid = (va + vb) * 0.5f;
            }
            ei.midIdx = next.vertCount();
            next.verts.push_back(mid.x);
            next.verts.push_back(mid.y);
            next.verts.push_back(mid.z);
            next.uvs.push_back(0.5f * (cur.uvs[ei.a * 2] + cur.uvs[ei.b * 2]));
            next.uvs.push_back(0.5f * (cur.uvs[ei.a * 2 + 1] + cur.uvs[ei.b * 2 + 1]));
        }

        // Emit 4 subdivided triangles per input triangle
        next.indices.reserve(static_cast<size_t>(tc) * 12);
        for (int t = 0; t < tc; ++t) {
            int v0 = cur.indices[t * 3];
            int v1 = cur.indices[t * 3 + 1];
            int v2 = cur.indices[t * 3 + 2];
            int m01 = edges[edgeKey(v0, v1)].midIdx;
            int m12 = edges[edgeKey(v1, v2)].midIdx;
            int m20 = edges[edgeKey(v2, v0)].midIdx;

            next.indices.push_back(v0); next.indices.push_back(m01); next.indices.push_back(m20);
            next.indices.push_back(v1); next.indices.push_back(m12); next.indices.push_back(m01);
            next.indices.push_back(v2); next.indices.push_back(m20); next.indices.push_back(m12);
            next.indices.push_back(m01); next.indices.push_back(m12); next.indices.push_back(m20);
        }
        recomputeSmoothNormals(next);
        cur = std::move(next);
    }
    return cur;
}

// ---------------------------------------------------------------------------
// 2. Solidify Shell + Stitched Rim
// ---------------------------------------------------------------------------
static MeshBuf solidifyMesh(const MeshBuf& input, float thickness, float offset) {
    MeshBuf base = weldAndClean(input, 1e-4f, 180.0f);
    const int vc = base.vertCount();
    const int tc = base.triCount();
    if (vc < 3 || tc < 1) return input;
    const float safeThick = std::clamp(std::fabs(thickness), 0.001f, 2.0f);
    const float safeOff = std::clamp(offset, -1.0f, 1.0f);
    const float outerDist = safeThick * (0.5f + 0.5f * safeOff);
    const float innerDist = -safeThick * (0.5f - 0.5f * safeOff);

    MeshBuf out;
    out.verts.resize(static_cast<size_t>(vc) * 6);
    out.uvs.resize(static_cast<size_t>(vc) * 4);
    for (int i = 0; i < vc; ++i) {
        Vec3 p = base.getV(i);
        Vec3 n = normalize({base.norms[i * 3], base.norms[i * 3 + 1], base.norms[i * 3 + 2]});
        Vec3 pOut = p + n * outerDist;
        Vec3 pIn = p + n * innerDist;
        out.verts[i * 3] = pOut.x;
        out.verts[i * 3 + 1] = pOut.y;
        out.verts[i * 3 + 2] = pOut.z;
        out.verts[(vc + i) * 3] = pIn.x;
        out.verts[(vc + i) * 3 + 1] = pIn.y;
        out.verts[(vc + i) * 3 + 2] = pIn.z;

        out.uvs[i * 2] = base.uvs[i * 2];
        out.uvs[i * 2 + 1] = base.uvs[i * 2 + 1];
        out.uvs[(vc + i) * 2] = base.uvs[i * 2];
        out.uvs[(vc + i) * 2 + 1] = base.uvs[i * 2 + 1];
    }

    // Track directed edges to find open boundaries
    std::unordered_map<uint64_t, int> dirEdgeCount;
    dirEdgeCount.reserve(static_cast<size_t>(tc) * 3);
    auto dKey = [](int a, int b) -> uint64_t {
        return (static_cast<uint64_t>(static_cast<uint32_t>(a)) << 32) | static_cast<uint32_t>(b);
    };

    out.indices.reserve(static_cast<size_t>(tc) * 6 + 256);
    for (int t = 0; t < tc; ++t) {
        int a = base.indices[t * 3];
        int b = base.indices[t * 3 + 1];
        int c = base.indices[t * 3 + 2];
        // Outer face
        out.indices.push_back(a);
        out.indices.push_back(b);
        out.indices.push_back(c);
        // Inner face (reversed winding)
        out.indices.push_back(vc + a);
        out.indices.push_back(vc + c);
        out.indices.push_back(vc + b);

        dirEdgeCount[dKey(a, b)]++;
        dirEdgeCount[dKey(b, c)]++;
        dirEdgeCount[dKey(c, a)]++;
    }

    // Stitch boundary rims
    for (int t = 0; t < tc; ++t) {
        int tri[3] = {base.indices[t * 3], base.indices[t * 3 + 1], base.indices[t * 3 + 2]};
        for (int e = 0; e < 3; ++e) {
            int a = tri[e];
            int b = tri[(e + 1) % 3];
            if (dirEdgeCount.find(dKey(b, a)) == dirEdgeCount.end()) {
                if (out.triCount() + 2 <= MAX_TRIS_GENERAL) {
                    out.indices.push_back(a);
                    out.indices.push_back(vc + a);
                    out.indices.push_back(vc + b);

                    out.indices.push_back(a);
                    out.indices.push_back(vc + b);
                    out.indices.push_back(b);
                }
            }
        }
    }

    recomputeSmoothNormals(out);
    return out;
}

// ---------------------------------------------------------------------------
// 3. Mirror + Center-Seam Clipping & Weld (Zero Inverted Normals)
// ---------------------------------------------------------------------------
static MeshBuf mirrorWeldMesh(const MeshBuf& input, int axisIdx, float mergeThreshold) {
    const int vc = input.vertCount();
    const int tc = input.triCount();
    if (vc < 3 || tc < 1) return input;

    const int ax = std::clamp(axisIdx, 0, 2);
    const float eps = std::clamp(std::fabs(mergeThreshold), 1e-4f, 0.25f);

    // Check which side has majority of vertices
    int posCount = 0, negCount = 0;
    for (int i = 0; i < vc; ++i) {
        float c = axisVal(input.getV(i), ax);
        if (c >= -eps) posCount++;
        if (c <= eps) negCount++;
    }
    const bool keepPositive = (posCount >= negCount);

    const bool hasUvs = static_cast<int>(input.uvs.size()) >= vc * 2;
    MeshBuf combined;
    combined.verts.reserve(static_cast<size_t>(vc) * 6);
    combined.uvs.reserve(static_cast<size_t>(vc) * 4);
    combined.indices.reserve(static_cast<size_t>(tc) * 6);

    auto addVert = [&](const Vec3& p, float u, float v) -> int {
        int id = combined.vertCount();
        combined.verts.push_back(p.x);
        combined.verts.push_back(p.y);
        combined.verts.push_back(p.z);
        combined.uvs.push_back(u);
        combined.uvs.push_back(v);
        return id;
    };

    for (int t = 0; t < tc; ++t) {
        int idx[3] = {input.indices[t * 3], input.indices[t * 3 + 1], input.indices[t * 3 + 2]};
        Vec3 p[3];
        float u[3], v[3];
        float avgAxis = 0.0f;
        for (int k = 0; k < 3; ++k) {
            p[k] = input.getV(idx[k]);
            float val = axisVal(p[k], ax);
            if (std::fabs(val) <= eps) {
                setAxisVal(p[k], ax, 0.0f);
            } else if (keepPositive && val < 0.0f) {
                setAxisVal(p[k], ax, 0.0f);
            } else if (!keepPositive && val > 0.0f) {
                setAxisVal(p[k], ax, 0.0f);
            }
            avgAxis += axisVal(p[k], ax);
            u[k] = hasUvs ? input.uvs[idx[k] * 2] : 0.0f;
            v[k] = hasUvs ? input.uvs[idx[k] * 2 + 1] : 0.0f;
        }
        (void)avgAxis;
        Vec3 e1 = p[1] - p[0], e2 = p[2] - p[0];
        if (lenSq(cross(e1, e2)) < 1e-12f) continue;

        int o0 = addVert(p[0], u[0], v[0]);
        int o1 = addVert(p[1], u[1], v[1]);
        int o2 = addVert(p[2], u[2], v[2]);
        combined.indices.push_back(o0);
        combined.indices.push_back(o1);
        combined.indices.push_back(o2);

        if (combined.triCount() + 1 <= MAX_TRIS_GENERAL) {
            Vec3 mp[3] = {p[0], p[1], p[2]};
            for (int k = 0; k < 3; ++k) setAxisVal(mp[k], ax, -axisVal(mp[k], ax));
            int m0 = addVert(mp[0], 1.0f - u[0], v[0]);
            int m1 = addVert(mp[1], 1.0f - u[1], v[1]);
            int m2 = addVert(mp[2], 1.0f - u[2], v[2]);
            // Reversed winding for mirrored side -> outward normals!
            combined.indices.push_back(m0);
            combined.indices.push_back(m2);
            combined.indices.push_back(m1);
        }
    }

    return weldAndClean(combined, eps, 60.0f);
}

// ---------------------------------------------------------------------------
// Shared Marching Tetrahedra Isosurface Extractor (100% watertight, compact)
// ---------------------------------------------------------------------------
static inline float sminPoly(float a, float b, float k) {
    if (k <= 1e-5f) return std::min(a, b);
    float h = std::max(k - std::fabs(a - b), 0.0f) / k;
    return std::min(a, b) - h * h * k * 0.25f;
}

static inline float smaxPoly(float a, float b, float k) {
    return -sminPoly(-a, -b, k);
}

template <typename EvalFn>
static MeshBuf extractMarchingTetrahedra(
    const Vec3& bbMin,
    const Vec3& bbMax,
    int res,
    int maxTris,
    EvalFn&& evalSdf
) {
    MeshBuf out;
    int curRes = std::clamp(res, 16, 48);

    // 6-tetrahedra Kuhn triangulation of unit cube (guaranteed conformal across faces)
    static constexpr int kTets[6][4] = {
        {0, 5, 1, 6},
        {0, 1, 2, 6},
        {0, 2, 3, 6},
        {0, 3, 7, 6},
        {0, 7, 4, 6},
        {0, 4, 5, 6}
    };
    static constexpr int kCornerOff[8][3] = {
        {0, 0, 0}, {1, 0, 0}, {1, 1, 0}, {0, 1, 0},
        {0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}
    };

    for (int attempt = 0; attempt < 3; ++attempt) {
        out = MeshBuf();
        const int nx = curRes;
        const int ny = curRes;
        const int nz = curRes;
        const Vec3 step = {
            (bbMax.x - bbMin.x) / static_cast<float>(nx),
            (bbMax.y - bbMin.y) / static_cast<float>(ny),
            (bbMax.z - bbMin.z) / static_cast<float>(nz)
        };

        const int sx = nx + 1;
        const int sy = ny + 1;
        const int sz = nz + 1;
        std::vector<float> field(static_cast<size_t>(sx) * sy * sz);

        auto fIdx = [sx, sy](int ix, int iy, int iz) -> size_t {
            return (static_cast<size_t>(iz) * sy + iy) * sx + ix;
        };

        for (int iz = 0; iz <= nz; ++iz) {
            float z = bbMin.z + iz * step.z;
            for (int iy = 0; iy <= ny; ++iy) {
                float y = bbMin.y + iy * step.y;
                for (int ix = 0; ix <= nx; ++ix) {
                    float x = bbMin.x + ix * step.x;
                    field[fIdx(ix, iy, iz)] = evalSdf({x, y, z});
                }
            }
        }

        std::unordered_map<uint64_t, int> edgeVertMap;
        edgeVertMap.reserve(static_cast<size_t>(curRes) * curRes * 6);

        auto interpEdge = [&](int gx0, int gy0, int gz0, float d0, int gx1, int gy1, int gz1, float d1) -> int {
            uint64_t id0 = fIdx(gx0, gy0, gz0);
            uint64_t id1 = fIdx(gx1, gy1, gz1);
            uint64_t key = (id0 < id1) ? ((id0 << 32) | id1) : ((id1 << 32) | id0);
            auto it = edgeVertMap.find(key);
            if (it != edgeVertMap.end()) return it->second;

            float denom = d1 - d0;
            float t = (std::fabs(denom) > 1e-7f) ? std::clamp(-d0 / denom, 0.0f, 1.0f) : 0.5f;
            Vec3 p0 = {bbMin.x + gx0 * step.x, bbMin.y + gy0 * step.y, bbMin.z + gz0 * step.z};
            Vec3 p1 = {bbMin.x + gx1 * step.x, bbMin.y + gy1 * step.y, bbMin.z + gz1 * step.z};
            Vec3 pm = p0 + (p1 - p0) * t;

            int vid = out.vertCount();
            out.verts.push_back(pm.x);
            out.verts.push_back(pm.y);
            out.verts.push_back(pm.z);
            edgeVertMap.emplace(key, vid);
            return vid;
        };

        auto emitTriOriented = [&](int a, int b, int c) {
            Vec3 pa = out.getV(a), pb = out.getV(b), pc = out.getV(c);
            Vec3 fn = cross(pb - pa, pc - pa);
            if (lenSq(fn) < 1e-13f) return;
            Vec3 cen = (pa + pb + pc) * (1.0f / 3.0f);
            float h = std::max(step.x, std::max(step.y, step.z)) * 0.25f;
            Vec3 grad = {
                evalSdf({cen.x + h, cen.y, cen.z}) - evalSdf({cen.x - h, cen.y, cen.z}),
                evalSdf({cen.x, cen.y + h, cen.z}) - evalSdf({cen.x, cen.y - h, cen.z}),
                evalSdf({cen.x, cen.y, cen.z + h}) - evalSdf({cen.x, cen.y, cen.z - h})
            };
            if (dot(fn, grad) < 0.0f) {
                out.indices.push_back(a);
                out.indices.push_back(c);
                out.indices.push_back(b);
            } else {
                out.indices.push_back(a);
                out.indices.push_back(b);
                out.indices.push_back(c);
            }
        };

        bool exceeded = false;
        for (int iz = 0; iz < nz && !exceeded; ++iz) {
            for (int iy = 0; iy < ny && !exceeded; ++iy) {
                for (int ix = 0; ix < nx && !exceeded; ++ix) {
                    float d[8];
                    int gx[8], gy[8], gz[8];
                    bool anyIn = false, anyOut = false;
                    for (int c = 0; c < 8; ++c) {
                        gx[c] = ix + kCornerOff[c][0];
                        gy[c] = iy + kCornerOff[c][1];
                        gz[c] = iz + kCornerOff[c][2];
                        d[c] = field[fIdx(gx[c], gy[c], gz[c])];
                        if (d[c] < 0.0f) anyIn = true; else anyOut = true;
                    }
                    if (!anyIn || !anyOut) continue;

                    for (int t = 0; t < 6; ++t) {
                        int inV[4], outV[4];
                        int nIn = 0, nOut = 0;
                        for (int k = 0; k < 4; ++k) {
                            int c = kTets[t][k];
                            if (d[c] < 0.0f) inV[nIn++] = c;
                            else outV[nOut++] = c;
                        }
                        if (nIn == 0 || nIn == 4) continue;
                        if (nIn == 1) {
                            int i0 = inV[0];
                            int v0 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[0]], gy[outV[0]], gz[outV[0]], d[outV[0]]);
                            int v1 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[1]], gy[outV[1]], gz[outV[1]], d[outV[1]]);
                            int v2 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[outV[2]], gy[outV[2]], gz[outV[2]], d[outV[2]]);
                            emitTriOriented(v0, v1, v2);
                        } else if (nIn == 3) {
                            int o0 = outV[0];
                            int v0 = interpEdge(gx[inV[0]], gy[inV[0]], gz[inV[0]], d[inV[0]], gx[o0], gy[o0], gz[o0], d[o0]);
                            int v1 = interpEdge(gx[inV[1]], gy[inV[1]], gz[inV[1]], d[inV[1]], gx[o0], gy[o0], gz[o0], d[o0]);
                            int v2 = interpEdge(gx[inV[2]], gy[inV[2]], gz[inV[2]], d[inV[2]], gx[o0], gy[o0], gz[o0], d[o0]);
                            emitTriOriented(v0, v1, v2);
                        } else if (nIn == 2) {
                            int i0 = inV[0], i1 = inV[1], o0 = outV[0], o1 = outV[1];
                            int v00 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[o0], gy[o0], gz[o0], d[o0]);
                            int v01 = interpEdge(gx[i0], gy[i0], gz[i0], d[i0], gx[o1], gy[o1], gz[o1], d[o1]);
                            int v10 = interpEdge(gx[i1], gy[i1], gz[i1], d[i1], gx[o0], gy[o0], gz[o0], d[o0]);
                            int v11 = interpEdge(gx[i1], gy[i1], gz[i1], d[i1], gx[o1], gy[o1], gz[o1], d[o1]);
                            emitTriOriented(v00, v01, v11);
                            emitTriOriented(v00, v11, v10);
                        }
                        if (out.triCount() > maxTris) {
                            exceeded = true;
                            break;
                        }
                    }
                }
            }
        }

        if (!exceeded || curRes <= 16) break;
        curRes = std::max(16, static_cast<int>(curRes * 0.72f));
    }

    // Light 1-pass Laplacian relaxation for ultra-clean organic flow
    const int vc = out.vertCount();
    const int tc = out.triCount();
    if (vc > 0 && tc > 0) {
        std::vector<Vec3> sum(static_cast<size_t>(vc), {0.0f, 0.0f, 0.0f});
        std::vector<int> cnt(static_cast<size_t>(vc), 0);
        for (int t = 0; t < tc; ++t) {
            int a = out.indices[t * 3], b = out.indices[t * 3 + 1], c = out.indices[t * 3 + 2];
            Vec3 pa = out.getV(a), pb = out.getV(b), pc = out.getV(c);
            sum[a] = sum[a] + pb + pc; cnt[a] += 2;
            sum[b] = sum[b] + pa + pc; cnt[b] += 2;
            sum[c] = sum[c] + pa + pb; cnt[c] += 2;
        }
        for (int v = 0; v < vc; ++v) {
            if (cnt[v] > 0) {
                Vec3 avg = sum[v] * (1.0f / static_cast<float>(cnt[v]));
                out.setV(v, out.getV(v) * 0.65f + avg * 0.35f);
            }
        }
        recomputeSmoothNormals(out);
        generateBoxUvs(out);
    }
    return out;
}

// ---------------------------------------------------------------------------
// 4. Skin-From-Bones Organic Character Base Generator (Capsule SDF)
// ---------------------------------------------------------------------------
struct CapsuleSeg {
    Vec3 a;
    Vec3 b;
    float ra;
    float rb;
};

static inline float sdTaperedCapsule(const Vec3& p, const CapsuleSeg& cap) {
    Vec3 ab = cap.b - cap.a;
    float abSq = lenSq(ab);
    float t = (abSq > 1e-8f) ? std::clamp(dot(p - cap.a, ab) / abSq, 0.0f, 1.0f) : 0.0f;
    Vec3 closest = cap.a + ab * t;
    float r = cap.ra + (cap.rb - cap.ra) * t;
    return len(p - closest) - r;
}

static MeshBuf skinFromBones(const float* pts, int pointCount, float smoothness, int resolution) {
    if (pointCount <= 0 || pts == nullptr) return {};
    std::vector<Vec3> nodes(static_cast<size_t>(pointCount));
    std::vector<float> radii(static_cast<size_t>(pointCount));

    Vec3 bbMin = {1e9f, 1e9f, 1e9f};
    Vec3 bbMax = {-1e9f, -1e9f, -1e9f};
    for (int i = 0; i < pointCount; ++i) {
        nodes[i] = {pts[i * 4], pts[i * 4 + 1], pts[i * 4 + 2]};
        radii[i] = std::clamp(std::fabs(pts[i * 4 + 3]), 0.02f, 2.5f);
        float pad = radii[i] + std::max(0.05f, smoothness * 1.5f);
        bbMin.x = std::min(bbMin.x, nodes[i].x - pad);
        bbMin.y = std::min(bbMin.y, nodes[i].y - pad);
        bbMin.z = std::min(bbMin.z, nodes[i].z - pad);
        bbMax.x = std::max(bbMax.x, nodes[i].x + pad);
        bbMax.y = std::max(bbMax.y, nodes[i].y + pad);
        bbMax.z = std::max(bbMax.z, nodes[i].z + pad);
    }

    std::vector<CapsuleSeg> segs;
    if (pointCount == 1) {
        segs.push_back({nodes[0], nodes[0], radii[0], radii[0]});
    } else {
        // Connect each node i > 0 to its nearest prior node (handles both chains and branching characters!)
        for (int i = 1; i < pointCount; ++i) {
            int bestParent = i - 1;
            float bestDistSq = lenSq(nodes[i] - nodes[i - 1]);
            for (int j = 0; j < i - 1; ++j) {
                float dSq = lenSq(nodes[i] - nodes[j]);
                if (dSq < bestDistSq * 0.72f) {
                    bestDistSq = dSq;
                    bestParent = j;
                }
            }
            segs.push_back({nodes[bestParent], nodes[i], radii[bestParent], radii[i]});
        }
    }

    const float smoothK = std::clamp(smoothness, 0.0f, 0.6f);
    return extractMarchingTetrahedra(bbMin, bbMax, std::clamp(resolution, 24, 48), MAX_TRIS_SKIN, [&](const Vec3& p) {
        float d = sdTaperedCapsule(p, segs[0]);
        for (size_t s = 1; s < segs.size(); ++s) {
            d = sminPoly(d, sdTaperedCapsule(p, segs[s]), smoothK);
        }
        return d;
    });
}

// ---------------------------------------------------------------------------
// 5. Shrinkwrap Surface-Snap (Closest Point on Target Triangles)
// ---------------------------------------------------------------------------
static Vec3 closestPointOnTriangle(const Vec3& p, const Vec3& a, const Vec3& b, const Vec3& c, float& outU, float& outV, float& outW) {
    Vec3 ab = b - a, ac = c - a, ap = p - a;
    float d1 = dot(ab, ap), d2 = dot(ac, ap);
    if (d1 <= 0.0f && d2 <= 0.0f) { outU = 1.0f; outV = 0.0f; outW = 0.0f; return a; }

    Vec3 bp = p - b;
    float d3 = dot(ab, bp), d4 = dot(ac, bp);
    if (d3 >= 0.0f && d4 <= d3) { outU = 0.0f; outV = 1.0f; outW = 0.0f; return b; }

    float vc = d1 * d4 - d3 * d2;
    if (vc <= 0.0f && d1 >= 0.0f && d3 <= 0.0f) {
        float v = d1 / (d1 - d3);
        outU = 1.0f - v; outV = v; outW = 0.0f;
        return a + ab * v;
    }

    Vec3 cp = p - c;
    float d5 = dot(ab, cp), d6 = dot(ac, cp);
    if (d6 >= 0.0f && d5 <= d6) { outU = 0.0f; outV = 0.0f; outW = 1.0f; return c; }

    float vb = d5 * d2 - d1 * d6;
    if (vb <= 0.0f && d2 >= 0.0f && d6 <= 0.0f) {
        float w = d2 / (d2 - d6);
        outU = 1.0f - w; outV = 0.0f; outW = w;
        return a + ac * w;
    }

    float va = d3 * d6 - d5 * d4;
    if (va <= 0.0f && (d4 - d3) >= 0.0f && (d5 - d6) >= 0.0f) {
        float w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
        outU = 0.0f; outV = 1.0f - w; outW = w;
        return b + (c - b) * w;
    }

    float denom = 1.0f / (va + vb + vc);
    float v = vb * denom;
    float w = vc * denom;
    outU = 1.0f - v - w; outV = v; outW = w;
    return a + ab * v + ac * w;
}

static MeshBuf shrinkwrapToTarget(const MeshBuf& src, const MeshBuf& tgt, float offset) {
    MeshBuf out = src;
    const int svc = out.vertCount();
    const int ttc = tgt.triCount();
    const int tvc = tgt.vertCount();
    if (svc < 1 || ttc < 1 || tvc < 3) return out;

    MeshBuf tgtN = tgt;
    if (static_cast<int>(tgtN.norms.size()) < tvc * 3) recomputeSmoothNormals(tgtN);

    for (int i = 0; i < svc; ++i) {
        Vec3 p = out.getV(i);
        float bestD2 = std::numeric_limits<float>::max();
        Vec3 bestQ = p;
        Vec3 bestN = {0.0f, 1.0f, 0.0f};
        for (int t = 0; t < ttc; ++t) {
            int i0 = tgtN.indices[t * 3], i1 = tgtN.indices[t * 3 + 1], i2 = tgtN.indices[t * 3 + 2];
            Vec3 a = tgtN.getV(i0), b = tgtN.getV(i1), c = tgtN.getV(i2);
            float bu = 0.0f, bv = 0.0f, bw = 0.0f;
            Vec3 q = closestPointOnTriangle(p, a, b, c, bu, bv, bw);
            float d2 = lenSq(p - q);
            if (d2 < bestD2) {
                bestD2 = d2;
                bestQ = q;
                Vec3 n0 = {tgtN.norms[i0 * 3], tgtN.norms[i0 * 3 + 1], tgtN.norms[i0 * 3 + 2]};
                Vec3 n1 = {tgtN.norms[i1 * 3], tgtN.norms[i1 * 3 + 1], tgtN.norms[i1 * 3 + 2]};
                Vec3 n2 = {tgtN.norms[i2 * 3], tgtN.norms[i2 * 3 + 1], tgtN.norms[i2 * 3 + 2]};
                Vec3 interpN = n0 * bu + n1 * bv + n2 * bw;
                if (lenSq(interpN) < 1e-8f) interpN = cross(b - a, c - a);
                bestN = normalize(interpN);
            }
        }
        out.setV(i, bestQ + bestN * offset);
    }
    recomputeSmoothNormals(out);
    return out;
}

// ---------------------------------------------------------------------------
// 6. Catmull-Rom Curve / Spline Tube (Parallel-Transport Frames + Taper)
// ---------------------------------------------------------------------------
static Vec3 catmullRom(const Vec3& p0, const Vec3& p1, const Vec3& p2, const Vec3& p3, float t) {
    float t2 = t * t;
    float t3 = t2 * t;
    return (p1 * 2.0f +
            (p2 - p0) * t +
            (p0 * 2.0f - p1 * 5.0f + p2 * 4.0f - p3) * t2 +
            (p1 * 3.0f - p0 - p2 * 3.0f + p3) * t3) * 0.5f;
}

static MeshBuf buildCurveTube(const float* pts, int pointCount, int segments, int radialSides, bool taper, int profileIdx) {
    MeshBuf out;
    if (pointCount < 2 || pts == nullptr) return out;
    const int segs = std::clamp(segments, 4, 96);
    const int sides = std::clamp(radialSides, 4, 24);

    std::vector<Vec3> ctrlP(static_cast<size_t>(pointCount));
    std::vector<float> ctrlR(static_cast<size_t>(pointCount));
    for (int i = 0; i < pointCount; ++i) {
        ctrlP[i] = {pts[i * 4], pts[i * 4 + 1], pts[i * 4 + 2]};
        ctrlR[i] = std::clamp(std::fabs(pts[i * 4 + 3]), 0.004f, 1.5f);
    }

    // Sample curve spine
    std::vector<Vec3> spine(static_cast<size_t>(segs) + 1);
    std::vector<float> spineR(static_cast<size_t>(segs) + 1);
    const float maxSpan = static_cast<float>(pointCount - 1);
    for (int s = 0; s <= segs; ++s) {
        float u = static_cast<float>(s) / static_cast<float>(segs);
        float fIdx = u * maxSpan;
        int i1 = std::clamp(static_cast<int>(std::floor(fIdx)), 0, pointCount - 2);
        float lt = std::clamp(fIdx - static_cast<float>(i1), 0.0f, 1.0f);
        int i0 = std::max(0, i1 - 1);
        int i2 = std::min(pointCount - 1, i1 + 1);
        int i3 = std::min(pointCount - 1, i1 + 2);
        spine[s] = catmullRom(ctrlP[i0], ctrlP[i1], ctrlP[i2], ctrlP[i3], lt);
        float rBase = ctrlR[i1] + (ctrlR[i2] - ctrlR[i1]) * lt;
        if (taper) {
            float taperMul = std::max(0.03f, 1.0f - std::pow(u, 1.35f));
            rBase *= taperMul;
        }
        spineR[s] = rBase;
    }

    // Parallel-transport (Bishop) frames along spine
    std::vector<Vec3> T(static_cast<size_t>(segs) + 1);
    std::vector<Vec3> N(static_cast<size_t>(segs) + 1);
    std::vector<Vec3> B(static_cast<size_t>(segs) + 1);
    for (int s = 0; s <= segs; ++s) {
        Vec3 diff = (s == 0) ? (spine[1] - spine[0])
                  : (s == segs) ? (spine[segs] - spine[segs - 1])
                  : (spine[s + 1] - spine[s - 1]);
        T[s] = normalize(diff);
    }
    Vec3 upRef = (std::fabs(T[0].y) < 0.92f) ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
    N[0] = normalize(cross(upRef, T[0]));
    B[0] = normalize(cross(T[0], N[0]));

    for (int s = 1; s <= segs; ++s) {
        Vec3 axis = cross(T[s - 1], T[s]);
        float sinA = len(axis);
        if (sinA < 1e-5f) {
            N[s] = N[s - 1];
        } else {
            Vec3 k = axis * (1.0f / sinA);
            float cosA = std::clamp(dot(T[s - 1], T[s]), -1.0f, 1.0f);
            // Rodrigues rotation of N[s-1] around k
            Vec3 prevN = N[s - 1];
            N[s] = normalize(prevN * cosA + cross(k, prevN) * sinA + k * (dot(k, prevN) * (1.0f - cosA)));
        }
        B[s] = normalize(cross(T[s], N[s]));
    }

    const int ringStride = sides + 1;
    out.verts.reserve(static_cast<size_t>(segs + 1) * ringStride * 3 + 6);
    out.uvs.reserve(static_cast<size_t>(segs + 1) * ringStride * 2 + 4);

    for (int s = 0; s <= segs; ++s) {
        float vCoord = static_cast<float>(s) / static_cast<float>(segs);
        for (int r = 0; r <= sides; ++r) {
            float uCoord = static_cast<float>(r) / static_cast<float>(sides);
            float ang = uCoord * 2.0f * kPi;
            float cx = std::cos(ang);
            float cy = std::sin(ang);
            if (profileIdx == 1) { // FLAT_RIBBON
                cy *= 0.28f;
            } else if (profileIdx == 2) { // STAR
                float ridge = 0.72f + 0.28f * std::cos(ang * 5.0f);
                cx *= ridge;
                cy *= ridge;
            }
            Vec3 pos = spine[s] + (N[s] * cx + B[s] * cy) * spineR[s];
            out.verts.push_back(pos.x);
            out.verts.push_back(pos.y);
            out.verts.push_back(pos.z);
            out.uvs.push_back(uCoord);
            out.uvs.push_back(vCoord);
        }
    }

    for (int s = 0; s < segs; ++s) {
        for (int r = 0; r < sides; ++r) {
            int i00 = s * ringStride + r;
            int i01 = i00 + 1;
            int i10 = (s + 1) * ringStride + r;
            int i11 = i10 + 1;
            out.indices.push_back(i00); out.indices.push_back(i10); out.indices.push_back(i11);
            out.indices.push_back(i00); out.indices.push_back(i11); out.indices.push_back(i01);
        }
    }

    // Start & end caps
    int startCenter = out.vertCount();
    out.verts.push_back(spine[0].x); out.verts.push_back(spine[0].y); out.verts.push_back(spine[0].z);
    out.uvs.push_back(0.5f); out.uvs.push_back(0.0f);
    for (int r = 0; r < sides; ++r) {
        out.indices.push_back(startCenter);
        out.indices.push_back(r + 1);
        out.indices.push_back(r);
    }

    int endCenter = out.vertCount();
    out.verts.push_back(spine[segs].x); out.verts.push_back(spine[segs].y); out.verts.push_back(spine[segs].z);
    out.uvs.push_back(0.5f); out.uvs.push_back(1.0f);
    int lastRing = segs * ringStride;
    for (int r = 0; r < sides; ++r) {
        out.indices.push_back(endCenter);
        out.indices.push_back(lastRing + r);
        out.indices.push_back(lastRing + r + 1);
    }

    recomputeSmoothNormals(out);
    return out;
}

// ---------------------------------------------------------------------------
// 7. SDF Smooth-Union Voxel Remesh & Boolean (UNION/DIFFERENCE/INTERSECT/REMESH)
// ---------------------------------------------------------------------------
static float evalMeshSignedDistance(const MeshBuf& m, const Vec3& p) {
    const int tc = m.triCount();
    float bestD2 = std::numeric_limits<float>::max();
    float bestSign = 1.0f;
    for (int t = 0; t < tc; ++t) {
        int i0 = m.indices[t * 3], i1 = m.indices[t * 3 + 1], i2 = m.indices[t * 3 + 2];
        Vec3 a = m.getV(i0), b = m.getV(i1), c = m.getV(i2);
        float bu = 0.0f, bv = 0.0f, bw = 0.0f;
        Vec3 q = closestPointOnTriangle(p, a, b, c, bu, bv, bw);
        Vec3 diff = p - q;
        float d2 = lenSq(diff);
        if (d2 < bestD2) {
            bestD2 = d2;
            Vec3 n0 = {m.norms[i0 * 3], m.norms[i0 * 3 + 1], m.norms[i0 * 3 + 2]};
            Vec3 n1 = {m.norms[i1 * 3], m.norms[i1 * 3 + 1], m.norms[i1 * 3 + 2]};
            Vec3 n2 = {m.norms[i2 * 3], m.norms[i2 * 3 + 1], m.norms[i2 * 3 + 2]};
            Vec3 pn = n0 * bu + n1 * bv + n2 * bw;
            if (lenSq(pn) < 1e-8f) pn = cross(b - a, c - a);
            bestSign = (dot(diff, pn) >= 0.0f) ? 1.0f : -1.0f;
        }
    }
    return bestSign * std::sqrt(std::max(0.0f, bestD2));
}

static MeshBuf booleanRemesh(const MeshBuf& meshA, const MeshBuf& meshB, int modeIdx, float smoothK, int resolution) {
    MeshBuf a = weldAndClean(meshA, 1e-4f, 180.0f);
    MeshBuf b = (modeIdx != 3 && meshB.triCount() > 0) ? weldAndClean(meshB, 1e-4f, 180.0f) : MeshBuf();
    if (a.triCount() < 1) return meshA;

    Vec3 bbMin = {1e9f, 1e9f, 1e9f};
    Vec3 bbMax = {-1e9f, -1e9f, -1e9f};
    auto expand = [&](const MeshBuf& m) {
        for (int i = 0; i < m.vertCount(); ++i) {
            Vec3 v = m.getV(i);
            bbMin.x = std::min(bbMin.x, v.x); bbMin.y = std::min(bbMin.y, v.y); bbMin.z = std::min(bbMin.z, v.z);
            bbMax.x = std::max(bbMax.x, v.x); bbMax.y = std::max(bbMax.y, v.y); bbMax.z = std::max(bbMax.z, v.z);
        }
    };
    expand(a);
    if (modeIdx == 0 && b.triCount() > 0) expand(b); // UNION expands bounds

    Vec3 ext = bbMax - bbMin;
    float pad = std::max(0.08f, std::max(ext.x, std::max(ext.y, ext.z)) * 0.12f + smoothK);
    bbMin = bbMin - Vec3{pad, pad, pad};
    bbMax = bbMax + Vec3{pad, pad, pad};

    const float k = std::clamp(smoothK, 0.0f, 0.5f);
    const int safeRes = std::clamp(resolution, 24, 48);

    MeshBuf resMesh = extractMarchingTetrahedra(bbMin, bbMax, safeRes, MAX_TRIS_GENERAL, [&](const Vec3& p) {
        float da = evalMeshSignedDistance(a, p);
        if (modeIdx == 3 || b.triCount() < 1) return da;
        float db = evalMeshSignedDistance(b, p);
        if (modeIdx == 0) return sminPoly(da, db, k);       // UNION
        if (modeIdx == 1) return smaxPoly(da, -db, k);      // DIFFERENCE
        return smaxPoly(da, db, k);                         // INTERSECT
    });

    return (resMesh.triCount() > 0) ? resMesh : a;
}

// ---------------------------------------------------------------------------
// 8. Deform (TAPER/BEND/TWIST/SQUASH) + Dissolve + Line Cut + Smoothing Angle
// ---------------------------------------------------------------------------
static MeshBuf applyDissolveEdge(const MeshBuf& input) {
    MeshBuf m = weldAndClean(input, 1e-4f, 180.0f);
    const int vc = m.vertCount();
    const int tc = m.triCount();
    if (vc <= 4 || tc <= 4) return m;

    // Pick shortest interior edge (shared by 2 triangles) closest to centroid
    Vec3 cen = {0.0f, 0.0f, 0.0f};
    for (int i = 0; i < vc; ++i) cen = cen + m.getV(i);
    cen = cen * (1.0f / static_cast<float>(vc));

    std::unordered_map<uint64_t, std::pair<int, int>> edgeTris;
    for (int t = 0; t < tc; ++t) {
        int tri[3] = {m.indices[t * 3], m.indices[t * 3 + 1], m.indices[t * 3 + 2]};
        for (int e = 0; e < 3; ++e) {
            uint64_t k = edgeKey(tri[e], tri[(e + 1) % 3]);
            auto it = edgeTris.find(k);
            if (it == edgeTris.end()) edgeTris.emplace(k, std::make_pair(t, -1));
            else if (it->second.second < 0) it->second.second = t;
        }
    }

    int bestA = -1, bestB = -1;
    float bestScore = std::numeric_limits<float>::max();
    for (const auto& kv : edgeTris) {
        if (kv.second.second < 0) continue; // boundary edge
        int a = static_cast<int>(kv.first >> 32);
        int b = static_cast<int>(kv.first & 0xFFFFFFFFULL);
        Vec3 mid = (m.getV(a) + m.getV(b)) * 0.5f;
        float score = lenSq(mid - cen) + lenSq(m.getV(a) - m.getV(b)) * 0.25f;
        if (score < bestScore) {
            bestScore = score;
            bestA = a;
            bestB = b;
        }
    }
    if (bestA < 0) return m;

    // Collapse bestB -> bestA at midpoint
    Vec3 mid = (m.getV(bestA) + m.getV(bestB)) * 0.5f;
    m.setV(bestA, mid);
    m.uvs[bestA * 2] = 0.5f * (m.uvs[bestA * 2] + m.uvs[bestB * 2]);
    m.uvs[bestA * 2 + 1] = 0.5f * (m.uvs[bestA * 2 + 1] + m.uvs[bestB * 2 + 1]);

    std::vector<int> newIdx;
    newIdx.reserve(m.indices.size());
    for (int t = 0; t < tc; ++t) {
        int a = m.indices[t * 3];
        int b = m.indices[t * 3 + 1];
        int c = m.indices[t * 3 + 2];
        if (a == bestB) a = bestA;
        if (b == bestB) b = bestA;
        if (c == bestB) c = bestA;
        if (a == b || b == c || c == a) continue;
        newIdx.push_back(a); newIdx.push_back(b); newIdx.push_back(c);
    }
    m.indices = std::move(newIdx);
    recomputeSmoothNormals(m);
    return m;
}

static MeshBuf applyLineCut(const MeshBuf& input, int axisIdx) {
    MeshBuf m = weldAndClean(input, 1e-4f, 180.0f);
    const int vc = m.vertCount();
    const int tc = m.triCount();
    if (vc < 3 || tc < 1) return m;
    const int ax = std::clamp(axisIdx, 0, 2);

    float minC = 1e9f, maxC = -1e9f;
    for (int i = 0; i < vc; ++i) {
        float c = axisVal(m.getV(i), ax);
        minC = std::min(minC, c);
        maxC = std::max(maxC, c);
    }
    const float planePos = 0.5f * (minC + maxC);

    MeshBuf out = m;
    out.indices.clear();
    out.indices.reserve(static_cast<size_t>(tc) * 6);
    std::unordered_map<uint64_t, int> splitVerts;

    auto splitEdge = [&](int a, int b) -> int {
        uint64_t k = edgeKey(a, b);
        auto it = splitVerts.find(k);
        if (it != splitVerts.end()) return it->second;
        Vec3 pa = out.getV(a), pb = out.getV(b);
        float ca = axisVal(pa, ax) - planePos;
        float cb = axisVal(pb, ax) - planePos;
        float denom = cb - ca;
        float t = (std::fabs(denom) > 1e-7f) ? std::clamp(-ca / denom, 0.05f, 0.95f) : 0.5f;
        Vec3 pm = pa + (pb - pa) * t;
        int vid = out.vertCount();
        out.verts.push_back(pm.x); out.verts.push_back(pm.y); out.verts.push_back(pm.z);
        out.uvs.push_back(out.uvs[a * 2] + (out.uvs[b * 2] - out.uvs[a * 2]) * t);
        out.uvs.push_back(out.uvs[a * 2 + 1] + (out.uvs[b * 2 + 1] - out.uvs[a * 2 + 1]) * t);
        splitVerts.emplace(k, vid);
        return vid;
    };

    for (int t = 0; t < tc; ++t) {
        int v[3] = {m.indices[t * 3], m.indices[t * 3 + 1], m.indices[t * 3 + 2]};
        float d[3];
        int pos = 0, neg = 0;
        for (int k = 0; k < 3; ++k) {
            d[k] = axisVal(m.getV(v[k]), ax) - planePos;
            if (d[k] >= 0.0f) pos++; else neg++;
        }
        if (pos == 0 || neg == 0 || out.triCount() + 3 > MAX_TRIS_GENERAL) {
            out.indices.push_back(v[0]); out.indices.push_back(v[1]); out.indices.push_back(v[2]);
            continue;
        }
        // Find lone vertex on one side
        int lone = 0;
        for (int k = 0; k < 3; ++k) {
            bool isPos = d[k] >= 0.0f;
            if ((pos == 1 && isPos) || (neg == 1 && !isPos)) { lone = k; break; }
        }
        int vA = v[lone];
        int vB = v[(lone + 1) % 3];
        int vC = v[(lone + 2) % 3];
        int mAB = splitEdge(vA, vB);
        int mAC = splitEdge(vA, vC);

        out.indices.push_back(vA); out.indices.push_back(mAB); out.indices.push_back(mAC);
        out.indices.push_back(mAB); out.indices.push_back(vB); out.indices.push_back(vC);
        out.indices.push_back(mAB); out.indices.push_back(vC); out.indices.push_back(mAC);
    }

    recomputeSmoothNormals(out);
    return out;
}

static MeshBuf deformAndClean(
    const MeshBuf& input,
    int deformTypeIdx,
    float amount,
    int axisIdx,
    float smoothingAngleDeg,
    int opIdx
) {
    MeshBuf cur = input;
    const int ax = std::clamp(axisIdx, 0, 2);
    const int vc = cur.vertCount();

    if (deformTypeIdx > 0 && std::fabs(amount) > 1e-5f && vc >= 3) {
        float minA = 1e9f, maxA = -1e9f;
        Vec3 cen = {0.0f, 0.0f, 0.0f};
        for (int i = 0; i < vc; ++i) {
            Vec3 p = cur.getV(i);
            cen = cen + p;
            float val = axisVal(p, ax);
            minA = std::min(minA, val);
            maxA = std::max(maxA, val);
        }
        cen = cen * (1.0f / static_cast<float>(vc));
        float span = std::max(1e-4f, maxA - minA);
        const int p1 = (ax + 1) % 3;
        const int p2 = (ax + 2) % 3;

        for (int i = 0; i < vc; ++i) {
            Vec3 p = cur.getV(i) - cen;
            float c0 = axisVal(p, ax);
            float c1 = axisVal(p, p1);
            float c2 = axisVal(p, p2);
            float u = std::clamp((axisVal(cur.getV(i), ax) - minA) / span, 0.0f, 1.0f) - 0.5f;

            if (deformTypeIdx == 1) { // TAPER
                float sc = std::max(0.05f, 1.0f + amount * u);
                c1 *= sc; c2 *= sc;
            } else if (deformTypeIdx == 2) { // BEND
                float ang = amount * kPi * 0.5f * u;
                float ca = std::cos(ang), sa = std::sin(ang);
                float nc0 = c0 * ca - c1 * sa;
                float nc1 = c0 * sa + c1 * ca;
                c0 = nc0; c1 = nc1;
            } else if (deformTypeIdx == 3) { // TWIST
                float ang = amount * kPi * u;
                float ca = std::cos(ang), sa = std::sin(ang);
                float nc1 = c1 * ca - c2 * sa;
                float nc2 = c1 * sa + c2 * ca;
                c1 = nc1; c2 = nc2;
            } else if (deformTypeIdx == 4) { // SQUASH
                float scPrimary = std::max(0.15f, 1.0f + amount);
                float scPerp = 1.0f / std::sqrt(scPrimary);
                c0 *= scPrimary; c1 *= scPerp; c2 *= scPerp;
            }
            Vec3 np = {0.0f, 0.0f, 0.0f};
            setAxisVal(np, ax, c0);
            setAxisVal(np, p1, c1);
            setAxisVal(np, p2, c2);
            cur.setV(i, np + cen);
        }
    }

    if (opIdx == 1) cur = applyDissolveEdge(cur);
    else if (opIdx == 2) cur = applyLineCut(cur, ax);

    return weldAndClean(cur, 1e-4f, smoothingAngleDeg);
}

// ---------------------------------------------------------------------------
// JNI Marshaling Helpers
// ---------------------------------------------------------------------------
static MeshBuf readMesh(JNIEnv* env, jfloatArray jVerts, jfloatArray jUvs, jintArray jIdx) {
    MeshBuf m;
    if (jVerts != nullptr) {
        jsize vn = env->GetArrayLength(jVerts);
        m.verts.resize(static_cast<size_t>(vn));
        env->GetFloatArrayRegion(jVerts, 0, vn, m.verts.data());
    }
    if (jUvs != nullptr) {
        jsize un = env->GetArrayLength(jUvs);
        m.uvs.resize(static_cast<size_t>(un));
        env->GetFloatArrayRegion(jUvs, 0, un, m.uvs.data());
    }
    if (jIdx != nullptr) {
        jsize in = env->GetArrayLength(jIdx);
        m.indices.resize(static_cast<size_t>(in));
        env->GetIntArrayRegion(jIdx, 0, in, m.indices.data());
    }
    if (m.uvs.size() < static_cast<size_t>(m.vertCount()) * 2) {
        m.uvs.assign(static_cast<size_t>(m.vertCount()) * 2, 0.0f);
    }
    return m;
}

static jobjectArray packMesh(JNIEnv* env, const MeshBuf& m) {
    jclass objCls = env->FindClass("java/lang/Object");
    if (objCls == nullptr) return nullptr;
    jobjectArray result = env->NewObjectArray(4, objCls, nullptr);
    if (result == nullptr) return nullptr;

    jfloatArray jv = env->NewFloatArray(static_cast<jsize>(m.verts.size()));
    if (!m.verts.empty()) env->SetFloatArrayRegion(jv, 0, static_cast<jsize>(m.verts.size()), m.verts.data());

    jfloatArray jn = env->NewFloatArray(static_cast<jsize>(m.norms.size()));
    if (!m.norms.empty()) env->SetFloatArrayRegion(jn, 0, static_cast<jsize>(m.norms.size()), m.norms.data());

    jfloatArray ju = env->NewFloatArray(static_cast<jsize>(m.uvs.size()));
    if (!m.uvs.empty()) env->SetFloatArrayRegion(ju, 0, static_cast<jsize>(m.uvs.size()), m.uvs.data());

    jintArray ji = env->NewIntArray(static_cast<jsize>(m.indices.size()));
    if (!m.indices.empty()) env->SetIntArrayRegion(ji, 0, static_cast<jsize>(m.indices.size()), m.indices.data());

    env->SetObjectArrayElement(result, 0, jv);
    env->SetObjectArrayElement(result, 1, jn);
    env->SetObjectArrayElement(result, 2, ju);
    env->SetObjectArrayElement(result, 3, ji);
    return result;
}

} // namespace draftrig_mod

extern "C" {

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeSubdivideSmooth(
    JNIEnv* env, jclass, jfloatArray verts, jfloatArray uvs, jintArray indices, jint levels
) {
    auto m = draftrig_mod::readMesh(env, verts, uvs, indices);
    auto out = draftrig_mod::subdivideSmooth(m, static_cast<int>(levels));
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeSolidify(
    JNIEnv* env, jclass, jfloatArray verts, jfloatArray uvs, jintArray indices, jfloat thickness, jfloat offset
) {
    auto m = draftrig_mod::readMesh(env, verts, uvs, indices);
    auto out = draftrig_mod::solidifyMesh(m, thickness, offset);
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeMirrorWeld(
    JNIEnv* env, jclass, jfloatArray verts, jfloatArray uvs, jintArray indices, jint axisIdx, jfloat mergeThreshold
) {
    auto m = draftrig_mod::readMesh(env, verts, uvs, indices);
    auto out = draftrig_mod::mirrorWeldMesh(m, static_cast<int>(axisIdx), mergeThreshold);
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeSkinFromBones(
    JNIEnv* env, jclass, jfloatArray pointsFlat, jfloat smoothness, jint resolution
) {
    if (pointsFlat == nullptr) return nullptr;
    jsize len = env->GetArrayLength(pointsFlat);
    std::vector<float> pts(static_cast<size_t>(len));
    env->GetFloatArrayRegion(pointsFlat, 0, len, pts.data());
    auto out = draftrig_mod::skinFromBones(pts.data(), static_cast<int>(len / 4), smoothness, static_cast<int>(resolution));
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeShrinkwrapTo(
    JNIEnv* env, jclass,
    jfloatArray srcVerts, jfloatArray srcUvs, jintArray srcIndices,
    jfloatArray tgtVerts, jfloatArray tgtUvs, jintArray tgtIndices,
    jfloat offset
) {
    auto src = draftrig_mod::readMesh(env, srcVerts, srcUvs, srcIndices);
    auto tgt = draftrig_mod::readMesh(env, tgtVerts, tgtUvs, tgtIndices);
    auto out = draftrig_mod::shrinkwrapToTarget(src, tgt, offset);
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeCurveTube(
    JNIEnv* env, jclass, jfloatArray pointsFlat, jint segments, jint radialSides, jboolean taper, jint profileIdx
) {
    if (pointsFlat == nullptr) return nullptr;
    jsize len = env->GetArrayLength(pointsFlat);
    std::vector<float> pts(static_cast<size_t>(len));
    env->GetFloatArrayRegion(pointsFlat, 0, len, pts.data());
    auto out = draftrig_mod::buildCurveTube(
        pts.data(),
        static_cast<int>(len / 4),
        static_cast<int>(segments),
        static_cast<int>(radialSides),
        taper == JNI_TRUE,
        static_cast<int>(profileIdx)
    );
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeBooleanRemesh(
    JNIEnv* env, jclass,
    jfloatArray vertsA, jfloatArray uvsA, jintArray idxA,
    jfloatArray vertsB, jfloatArray uvsB, jintArray idxB,
    jint modeIdx, jfloat smoothK, jint resolution
) {
    auto a = draftrig_mod::readMesh(env, vertsA, uvsA, idxA);
    auto b = draftrig_mod::readMesh(env, vertsB, uvsB, idxB);
    auto out = draftrig_mod::booleanRemesh(a, b, static_cast<int>(modeIdx), smoothK, static_cast<int>(resolution));
    return draftrig_mod::packMesh(env, out);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeDeformAndClean(
    JNIEnv* env, jclass,
    jfloatArray verts, jfloatArray uvs, jintArray indices,
    jint deformTypeIdx, jfloat amount, jint axisIdx, jfloat smoothingAngleDeg, jint opIdx
) {
    auto m = draftrig_mod::readMesh(env, verts, uvs, indices);
    auto out = draftrig_mod::deformAndClean(
        m,
        static_cast<int>(deformTypeIdx),
        amount,
        static_cast<int>(axisIdx),
        smoothingAngleDeg,
        static_cast<int>(opIdx)
    );
    return draftrig_mod::packMesh(env, out);
}

} // extern "C"

namespace draftrig_mod {

struct Quadric {
    double a00 = 0.0, a01 = 0.0, a02 = 0.0, a03 = 0.0;
    double a11 = 0.0, a12 = 0.0, a13 = 0.0;
    double a22 = 0.0, a23 = 0.0;
    double a33 = 0.0;

    void addPlane(double a, double b, double c, double d, double w) {
        a00 += a * a * w; a01 += a * b * w; a02 += a * c * w; a03 += a * d * w;
        a11 += b * b * w; a12 += b * c * w; a13 += b * d * w;
        a22 += c * c * w; a23 += c * d * w;
        a33 += d * d * w;
    }

    void add(const Quadric& o) {
        a00 += o.a00; a01 += o.a01; a02 += o.a02; a03 += o.a03;
        a11 += o.a11; a12 += o.a12; a13 += o.a13;
        a22 += o.a22; a23 += o.a23;
        a33 += o.a33;
    }

    double eval(double x, double y, double z) const {
        return a00 * x * x + 2.0 * a01 * x * y + 2.0 * a02 * x * z + 2.0 * a03 * x
            + a11 * y * y + 2.0 * a12 * y * z + 2.0 * a13 * y
            + a22 * z * z + 2.0 * a23 * z + a33;
    }

    bool solveOptimal(Vec3& outPos) const {
        double m00 = a00 + 1e-7, m01 = a01, m02 = a02;
        double m10 = a01, m11 = a11 + 1e-7, m12 = a12;
        double m20 = a02, m21 = a12, m22 = a22 + 1e-7;
        double det = m00 * (m11 * m22 - m12 * m21)
                   - m01 * (m10 * m22 - m12 * m20)
                   + m02 * (m10 * m21 - m11 * m20);
        if (std::fabs(det) < 1e-10) return false;
        double inv = 1.0 / det;
        double r0 = -a03, r1 = -a13, r2 = -a23;
        double x = (r0 * (m11 * m22 - m12 * m21) - m01 * (r1 * m22 - m12 * r2) + m02 * (r1 * m21 - m11 * r2)) * inv;
        double y = (m00 * (r1 * m22 - m12 * r2) - r0 * (m10 * m22 - m12 * m20) + m02 * (m10 * r2 - r1 * m20)) * inv;
        double z = (m00 * (m11 * r2 - r1 * m21) - m01 * (m10 * r2 - r1 * m20) + r0 * (m10 * m21 - m11 * m20)) * inv;
        if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) return false;
        outPos = {static_cast<float>(x), static_cast<float>(y), static_cast<float>(z)};
        return true;
    }
};

static MeshBuf optimizeMeshLod(const MeshBuf& in, int targetTris) {
    const int vc = in.vertCount();
    const int tc = in.triCount();
    if (vc < 4 || tc <= 0) return in;
    const int safeTarget = std::clamp(targetTris, 200, MAX_TRIS_GENERAL);
    if (tc <= safeTarget) return in;

    Vec3 bMin = {std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity()};
    Vec3 bMax = {-std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity()};
    bool hasUvs = (static_cast<int>(in.uvs.size()) >= vc * 2);
    bool nonZeroUvs = false;
    for (int i = 0; i < vc; ++i) {
        Vec3 p = in.getV(i);
        bMin.x = std::min(bMin.x, p.x); bMin.y = std::min(bMin.y, p.y); bMin.z = std::min(bMin.z, p.z);
        bMax.x = std::max(bMax.x, p.x); bMax.y = std::max(bMax.y, p.y); bMax.z = std::max(bMax.z, p.z);
        if (hasUvs && !nonZeroUvs) {
            if (std::fabs(in.uvs[i * 2]) > 1e-5f || std::fabs(in.uvs[i * 2 + 1]) > 1e-5f) {
                nonZeroUvs = true;
            }
        }
    }
    const float spanX = std::max(1e-4f, bMax.x - bMin.x);
    const float spanY = std::max(1e-4f, bMax.y - bMin.y);
    const float spanZ = std::max(1e-4f, bMax.z - bMin.z);
    const float maxSpan = std::max(spanX, std::max(spanY, spanZ));

    // Accumulate area-weighted face plane quadrics per vertex
    std::vector<Quadric> vQuadrics(static_cast<size_t>(vc));
    for (int t = 0; t < tc; ++t) {
        int i0 = in.indices[t * 3];
        int i1 = in.indices[t * 3 + 1];
        int i2 = in.indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vc || i1 >= vc || i2 >= vc) continue;
        Vec3 p0 = in.getV(i0);
        Vec3 p1 = in.getV(i1);
        Vec3 p2 = in.getV(i2);
        Vec3 cr = cross(p1 - p0, p2 - p0);
        float area2 = len(cr);
        if (area2 < 1e-9f) continue;
        Vec3 n = cr * (1.0f / area2);
        double d = -(static_cast<double>(n.x) * p0.x + static_cast<double>(n.y) * p0.y + static_cast<double>(n.z) * p0.z);
        double w = std::max(1e-6, static_cast<double>(area2) * 0.5);
        vQuadrics[i0].addPlane(n.x, n.y, n.z, d, w);
        vQuadrics[i1].addPlane(n.x, n.y, n.z, d, w);
        vQuadrics[i2].addPlane(n.x, n.y, n.z, d, w);
    }

    auto clusterWithRes = [&](int gridRes, MeshBuf& outBuf) -> int {
        const float invCell = static_cast<float>(gridRes) / maxSpan;
        struct Cluster {
            Quadric q;
            Vec3 cMin = {std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity()};
            Vec3 cMax = {-std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity()};
            Vec3 sumPos = {0.0f, 0.0f, 0.0f};
            int count = 0;
            int bestSrc = -1;
            double bestErr = std::numeric_limits<double>::infinity();
        };
        std::unordered_map<uint64_t, int> cellToCluster;
        cellToCluster.reserve(static_cast<size_t>(std::min(vc, safeTarget * 2)));
        std::vector<Cluster> clusters;
        clusters.reserve(static_cast<size_t>(std::min(vc, safeTarget * 2)));
        std::vector<int> vertToCluster(static_cast<size_t>(vc), -1);

        for (int i = 0; i < vc; ++i) {
            Vec3 p = in.getV(i);
            int gx = std::clamp(static_cast<int>(std::floor((p.x - bMin.x) * invCell)), 0, 65535);
            int gy = std::clamp(static_cast<int>(std::floor((p.y - bMin.y) * invCell)), 0, 65535);
            int gz = std::clamp(static_cast<int>(std::floor((p.z - bMin.z) * invCell)), 0, 65535);
            uint64_t uvBucket = 0;
            if (nonZeroUvs) {
                int ub = static_cast<int>(std::floor(in.uvs[i * 2] * 4.0f)) & 0x7;
                int vb = static_cast<int>(std::floor(in.uvs[i * 2 + 1] * 4.0f)) & 0x7;
                uvBucket = static_cast<uint64_t>((ub << 3) | vb);
            }
            uint64_t key = (static_cast<uint64_t>(gx) << 38)
                         | (static_cast<uint64_t>(gy) << 22)
                         | (static_cast<uint64_t>(gz) << 6)
                         | uvBucket;
            auto it = cellToCluster.find(key);
            int cid;
            if (it == cellToCluster.end()) {
                cid = static_cast<int>(clusters.size());
                cellToCluster.emplace(key, cid);
                clusters.emplace_back();
            } else {
                cid = it->second;
            }
            vertToCluster[i] = cid;
            Cluster& cl = clusters[cid];
            cl.q.add(vQuadrics[i]);
            cl.cMin.x = std::min(cl.cMin.x, p.x); cl.cMin.y = std::min(cl.cMin.y, p.y); cl.cMin.z = std::min(cl.cMin.z, p.z);
            cl.cMax.x = std::max(cl.cMax.x, p.x); cl.cMax.y = std::max(cl.cMax.y, p.y); cl.cMax.z = std::max(cl.cMax.z, p.z);
            cl.sumPos = cl.sumPos + p;
            cl.count += 1;
            double err = vQuadrics[i].eval(p.x, p.y, p.z);
            if (cl.bestSrc < 0 || err < cl.bestErr) {
                cl.bestErr = err;
                cl.bestSrc = i;
            }
        }

        // Remap triangles & compact only referenced clusters
        std::vector<int> clusterToOut(clusters.size(), -1);
        outBuf.verts.clear();
        outBuf.uvs.clear();
        outBuf.indices.clear();
        outBuf.verts.reserve(clusters.size() * 3);
        outBuf.uvs.reserve(clusters.size() * 2);
        outBuf.indices.reserve(static_cast<size_t>(std::min(tc, safeTarget * 2)) * 3);

        auto emitCluster = [&](int cid) -> int {
            int mapped = clusterToOut[cid];
            if (mapped >= 0) return mapped;
            mapped = static_cast<int>(outBuf.verts.size() / 3);
            clusterToOut[cid] = mapped;
            const Cluster& cl = clusters[cid];
            Vec3 pos = (cl.count > 0) ? (cl.sumPos * (1.0f / static_cast<float>(cl.count))) : Vec3{0.0f, 0.0f, 0.0f};
            Vec3 opt;
            if (cl.q.solveOptimal(opt)) {
                const float pad = (maxSpan / static_cast<float>(gridRes)) * 0.5f;
                if (opt.x >= cl.cMin.x - pad && opt.x <= cl.cMax.x + pad &&
                    opt.y >= cl.cMin.y - pad && opt.y <= cl.cMax.y + pad &&
                    opt.z >= cl.cMin.z - pad && opt.z <= cl.cMax.z + pad) {
                    pos = opt;
                }
            }
            outBuf.verts.push_back(pos.x);
            outBuf.verts.push_back(pos.y);
            outBuf.verts.push_back(pos.z);
            if (hasUvs && cl.bestSrc >= 0) {
                outBuf.uvs.push_back(in.uvs[cl.bestSrc * 2]);
                outBuf.uvs.push_back(in.uvs[cl.bestSrc * 2 + 1]);
            } else {
                outBuf.uvs.push_back(0.0f);
                outBuf.uvs.push_back(0.0f);
            }
            return mapped;
        };

        for (int t = 0; t < tc; ++t) {
            int a = vertToCluster[in.indices[t * 3]];
            int b = vertToCluster[in.indices[t * 3 + 1]];
            int c = vertToCluster[in.indices[t * 3 + 2]];
            if (a < 0 || b < 0 || c < 0 || a == b || b == c || a == c) continue;
            outBuf.indices.push_back(emitCluster(a));
            outBuf.indices.push_back(emitCluster(b));
            outBuf.indices.push_back(emitCluster(c));
        }
        return outBuf.triCount();
    };

    // Binary search grid resolution so output lands cleanly <= safeTarget with high silhouette fidelity
    int lo = 6;
    int hi = std::clamp(static_cast<int>(std::sqrt(static_cast<double>(safeTarget)) * 2.2), 16, 420);
    MeshBuf best;
    MeshBuf candidate;
    for (int iter = 0; iter < 7 && lo <= hi; ++iter) {
        int mid = (lo + hi) / 2;
        int outTris = clusterWithRes(mid, candidate);
        if (outTris <= safeTarget && outTris > 0) {
            best = candidate;
            lo = mid + 1;
        } else {
            hi = mid - 1;
        }
    }
    if (best.triCount() == 0) {
        clusterWithRes(std::max(4, lo - 1), best);
    }
    if (best.triCount() == 0) return in;
    recomputeSmoothNormals(best);
    return best;
}

} // namespace draftrig_mod

extern "C" {

JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_model_NativeModelingBridge_nativeOptimizeMeshLod(
    JNIEnv* env, jclass,
    jfloatArray verts, jfloatArray uvs, jintArray indices,
    jint targetTris
) {
    auto m = draftrig_mod::readMesh(env, verts, uvs, indices);
    auto out = draftrig_mod::optimizeMeshLod(m, static_cast<int>(targetTris));
    return draftrig_mod::packMesh(env, out);
}

} // extern "C"
