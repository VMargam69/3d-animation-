#include <jni.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>
#include <unordered_map>
#include <utility>
#include <vector>

namespace {

constexpr uint32_t kDsubMagic = 0x44535542u; // 'DSUB'
constexpr float kPi = 3.14159265358979323846f;
constexpr float kDegToRad = kPi / 180.0f;
constexpr int32_t kMaxOutputTris = 120000;
constexpr float kWeldEps = 1e-5f;
constexpr float kInfiniteSharp = 100.0f;

struct Vec3 {
    float x;
    float y;
    float z;

    Vec3 operator+(const Vec3& o) const { return { x + o.x, y + o.y, z + o.z }; }
    Vec3 operator-(const Vec3& o) const { return { x - o.x, y - o.y, z - o.z }; }
    Vec3 operator*(float s) const { return { x * s, y * s, z * s }; }
    Vec3& operator+=(const Vec3& o) {
        x += o.x;
        y += o.y;
        z += o.z;
        return *this;
    }
};

struct Vec2 {
    float u;
    float v;

    Vec2 operator+(const Vec2& o) const { return { u + o.u, v + o.v }; }
    Vec2 operator*(float s) const { return { u * s, v * s }; }
    Vec2& operator+=(const Vec2& o) {
        u += o.u;
        v += o.v;
        return *this;
    }
};

inline float dot(const Vec3& a, const Vec3& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}

inline float lengthSq(const Vec3& v) {
    return dot(v, v);
}

inline float length(const Vec3& v) {
    return std::sqrt(std::max(0.0f, lengthSq(v)));
}

inline Vec3 normalizeSafe(const Vec3& v, const Vec3& fallback = { 0.0f, 1.0f, 0.0f }) {
    const float len = length(v);
    if (len < 1e-12f || !std::isfinite(len)) return fallback;
    const float inv = 1.0f / len;
    return { v.x * inv, v.y * inv, v.z * inv };
}

inline Vec3 lerp(const Vec3& a, const Vec3& b, float t) {
    return a * (1.0f - t) + b * t;
}

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline uint64_t makeEdgeKey(int32_t a, int32_t b) {
    const uint32_t lo = static_cast<uint32_t>(std::min(a, b));
    const uint32_t hi = static_cast<uint32_t>(std::max(a, b));
    return (static_cast<uint64_t>(lo) << 32) | static_cast<uint64_t>(hi);
}

struct CellKey {
    int64_t x;
    int64_t y;
    int64_t z;

    bool operator==(const CellKey& o) const {
        return x == o.x && y == o.y && z == o.z;
    }
};

struct CellKeyHash {
    size_t operator()(const CellKey& k) const {
        const uint64_t h1 = static_cast<uint64_t>(k.x) * 73856093ull;
        const uint64_t h2 = static_cast<uint64_t>(k.y) * 19349663ull;
        const uint64_t h3 = static_cast<uint64_t>(k.z) * 83492791ull;
        return static_cast<size_t>(h1 ^ h2 ^ h3);
    }
};

inline Vec3 computeFaceNormalRaw(const std::vector<Vec3>& pos, const std::vector<int32_t>& face) {
    Vec3 n = { 0.0f, 0.0f, 0.0f };
    const size_t m = face.size();
    if (m < 3) return n;
    for (size_t i = 0; i < m; ++i) {
        const Vec3& a = pos[static_cast<size_t>(face[i])];
        const Vec3& b = pos[static_cast<size_t>(face[(i + 1) % m])];
        n.x += (a.y - b.y) * (a.z + b.z);
        n.y += (a.z - b.z) * (a.x + b.x);
        n.z += (a.x - b.x) * (a.y + b.y);
    }
    return n;
}

inline Vec3 computeFaceNormalUnit(const std::vector<Vec3>& pos, const std::vector<int32_t>& face) {
    return normalizeSafe(computeFaceNormalRaw(pos, face), { 0.0f, 1.0f, 0.0f });
}

struct EdgeInfo {
    int32_t a = 0;
    int32_t b = 0;
    int32_t f0 = -1;
    int32_t f1 = -1;
    float sharpness = 0.0f;
};

struct PolyMesh {
    std::vector<Vec3> pos;
    std::vector<Vec2> uv;
    std::vector<std::vector<int32_t>> faces;
    std::unordered_map<uint64_t, float> edgeSharpness;
};

std::vector<EdgeInfo> buildEdges(const PolyMesh& mesh) {
    std::vector<EdgeInfo> edges;
    edges.reserve(mesh.faces.size() * 2);
    std::unordered_map<uint64_t, int32_t> edgeMap;
    edgeMap.reserve(mesh.faces.size() * 2);

    for (size_t fi = 0; fi < mesh.faces.size(); ++fi) {
        const auto& f = mesh.faces[fi];
        const size_t m = f.size();
        for (size_t j = 0; j < m; ++j) {
            const int32_t u = f[j];
            const int32_t v = f[(j + 1) % m];
            if (u == v) continue;
            const uint64_t key = makeEdgeKey(u, v);
            const auto it = edgeMap.find(key);
            if (it == edgeMap.end()) {
                EdgeInfo info;
                info.a = std::min(u, v);
                info.b = std::max(u, v);
                info.f0 = static_cast<int32_t>(fi);
                const auto sit = mesh.edgeSharpness.find(key);
                info.sharpness = (sit != mesh.edgeSharpness.end()) ? sit->second : 0.0f;
                const int32_t idx = static_cast<int32_t>(edges.size());
                edges.push_back(info);
                edgeMap.emplace(key, idx);
            } else {
                EdgeInfo& info = edges[static_cast<size_t>(it->second)];
                if (info.f1 < 0) {
                    info.f1 = static_cast<int32_t>(fi);
                }
            }
        }
    }
    return edges;
}

PolyMesh weldAndQuadify(
    const float* vertices, int32_t inVertCount,
    const float* uvs, int32_t inUvCount,
    const int32_t* indices, int32_t inTriCount
) {
    PolyMesh out;
    if (inVertCount <= 0 || inTriCount <= 0) return out;

    const float invEps = 1.0f / kWeldEps;
    const float epsSq = kWeldEps * kWeldEps;
    std::unordered_map<CellKey, std::vector<int32_t>, CellKeyHash> grid;
    grid.reserve(static_cast<size_t>(inVertCount));
    std::vector<int32_t> remap(static_cast<size_t>(inVertCount), -1);

    out.pos.reserve(static_cast<size_t>(inVertCount));
    out.uv.reserve(static_cast<size_t>(inVertCount));

    for (int32_t i = 0; i < inVertCount; ++i) {
        const Vec3 p = {
            vertices[static_cast<size_t>(i) * 3u],
            vertices[static_cast<size_t>(i) * 3u + 1u],
            vertices[static_cast<size_t>(i) * 3u + 2u]
        };
        const Vec2 t = (uvs != nullptr && i < inUvCount)
            ? Vec2{ uvs[static_cast<size_t>(i) * 2u], uvs[static_cast<size_t>(i) * 2u + 1u] }
            : Vec2{ 0.0f, 0.0f };

        if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) {
            remap[static_cast<size_t>(i)] = -1;
            continue;
        }

        const CellKey base = {
            static_cast<int64_t>(std::llround(static_cast<double>(p.x) * invEps)),
            static_cast<int64_t>(std::llround(static_cast<double>(p.y) * invEps)),
            static_cast<int64_t>(std::llround(static_cast<double>(p.z) * invEps))
        };

        int32_t found = -1;
        for (int64_t dx = -1; dx <= 1 && found < 0; ++dx) {
            for (int64_t dy = -1; dy <= 1 && found < 0; ++dy) {
                for (int64_t dz = -1; dz <= 1 && found < 0; ++dz) {
                    const CellKey ck = { base.x + dx, base.y + dy, base.z + dz };
                    const auto it = grid.find(ck);
                    if (it == grid.end()) continue;
                    for (int32_t cand : it->second) {
                        if (lengthSq(out.pos[static_cast<size_t>(cand)] - p) <= epsSq) {
                            found = cand;
                            break;
                        }
                    }
                }
            }
        }

        if (found >= 0) {
            remap[static_cast<size_t>(i)] = found;
        } else {
            const int32_t nid = static_cast<int32_t>(out.pos.size());
            out.pos.push_back(p);
            out.uv.push_back(t);
            grid[base].push_back(nid);
            remap[static_cast<size_t>(i)] = nid;
        }
    }

    struct TriRec {
        int32_t i0;
        int32_t i1;
        int32_t i2;
        Vec3 normal;
        bool merged;
    };

    std::vector<TriRec> tris;
    tris.reserve(static_cast<size_t>(inTriCount));
    std::unordered_map<uint64_t, std::vector<int32_t>> edgeToTris;
    edgeToTris.reserve(static_cast<size_t>(inTriCount) * 2u);

    for (int32_t ti = 0; ti < inTriCount; ++ti) {
        const int32_t r0 = indices[static_cast<size_t>(ti) * 3u];
        const int32_t r1 = indices[static_cast<size_t>(ti) * 3u + 1u];
        const int32_t r2 = indices[static_cast<size_t>(ti) * 3u + 2u];
        if (r0 < 0 || r0 >= inVertCount || r1 < 0 || r1 >= inVertCount || r2 < 0 || r2 >= inVertCount) continue;
        const int32_t a = remap[static_cast<size_t>(r0)];
        const int32_t b = remap[static_cast<size_t>(r1)];
        const int32_t c = remap[static_cast<size_t>(r2)];
        if (a < 0 || b < 0 || c < 0 || a == b || b == c || c == a) continue;
        const Vec3 e1 = out.pos[static_cast<size_t>(b)] - out.pos[static_cast<size_t>(a)];
        const Vec3 e2 = out.pos[static_cast<size_t>(c)] - out.pos[static_cast<size_t>(a)];
        const Vec3 cr = cross(e1, e2);
        if (lengthSq(cr) < 1e-16f) continue;

        const int32_t tid = static_cast<int32_t>(tris.size());
        tris.push_back({ a, b, c, normalizeSafe(cr), false });
        edgeToTris[makeEdgeKey(a, b)].push_back(tid);
        edgeToTris[makeEdgeKey(b, c)].push_back(tid);
        edgeToTris[makeEdgeKey(c, a)].push_back(tid);
    }

    auto getTriEdgeInfo = [](const TriRec& t, int32_t k, int32_t& u, int32_t& v, int32_t& opp) {
        if (k == 0) { u = t.i0; v = t.i1; opp = t.i2; }
        else if (k == 1) { u = t.i1; v = t.i2; opp = t.i0; }
        else { u = t.i2; v = t.i0; opp = t.i1; }
    };

    auto isStrictlyConvexQuad = [&](int32_t q0, int32_t q1, int32_t q2, int32_t q3, const Vec3& refN) -> bool {
        const int32_t q[4] = { q0, q1, q2, q3 };
        for (int i = 0; i < 4; ++i) {
            const Vec3& pPrev = out.pos[static_cast<size_t>(q[i])];
            const Vec3& pCurr = out.pos[static_cast<size_t>(q[(i + 1) % 4])];
            const Vec3& pNext = out.pos[static_cast<size_t>(q[(i + 2) % 4])];
            const Vec3 c = cross(pCurr - pPrev, pNext - pCurr);
            if (dot(c, refN) <= 1e-6f) return false;
        }
        return true;
    };

    out.faces.reserve(tris.size());
    for (size_t ti = 0; ti < tris.size(); ++ti) {
        if (tris[ti].merged) continue;
        bool didMerge = false;
        for (int k = 0; k < 3 && !didMerge; ++k) {
            int32_t u = 0, v = 0, a = 0;
            getTriEdgeInfo(tris[ti], k, u, v, a);
            const auto it = edgeToTris.find(makeEdgeKey(u, v));
            if (it == edgeToTris.end() || it->second.size() != 2) continue;
            const int32_t otherId = (it->second[0] == static_cast<int32_t>(ti)) ? it->second[1] : it->second[0];
            if (otherId <= static_cast<int32_t>(ti) || tris[static_cast<size_t>(otherId)].merged) continue;
            const TriRec& o = tris[static_cast<size_t>(otherId)];
            if (dot(tris[ti].normal, o.normal) <= 0.999f) continue;

            int32_t b = -1;
            int32_t ou = 0, ov = 0, oopp = 0;
            bool reverseMatch = false;
            for (int ok = 0; ok < 3; ++ok) {
                getTriEdgeInfo(o, ok, ou, ov, oopp);
                if (ou == v && ov == u) {
                    b = oopp;
                    reverseMatch = true;
                    break;
                }
            }
            if (!reverseMatch || b < 0 || b == a) continue;
            const Vec3 avgN = normalizeSafe(tris[ti].normal + o.normal, tris[ti].normal);
            if (!isStrictlyConvexQuad(a, u, b, v, avgN)) continue;

            tris[ti].merged = true;
            tris[static_cast<size_t>(otherId)].merged = true;
            out.faces.push_back({ a, u, b, v });
            didMerge = true;
        }
        if (!didMerge) {
            tris[ti].merged = true;
            out.faces.push_back({ tris[ti].i0, tris[ti].i1, tris[ti].i2 });
        }
    }

    return out;
}

void assignInitialSharpness(PolyMesh& mesh, int32_t levels, float crease, float angleDeg, int32_t regionCode) {
    mesh.edgeSharpness.clear();
    if (mesh.pos.empty() || mesh.faces.empty()) return;

    float minY = std::numeric_limits<float>::infinity();
    float maxY = -std::numeric_limits<float>::infinity();
    for (const auto& p : mesh.pos) {
        minY = std::min(minY, p.y);
        maxY = std::max(maxY, p.y);
    }
    const float spanY = std::max(1e-6f, maxY - minY);
    const float baseS = (crease >= 0.995f) ? kInfiniteSharp : (crease * static_cast<float>(levels));

    std::vector<Vec3> faceNormals(mesh.faces.size());
    for (size_t fi = 0; fi < mesh.faces.size(); ++fi) {
        faceNormals[fi] = computeFaceNormalUnit(mesh.pos, mesh.faces[fi]);
    }

    const auto edges = buildEdges(mesh);
    for (const auto& e : edges) {
        const uint64_t key = makeEdgeKey(e.a, e.b);
        if (e.f1 < 0) {
            mesh.edgeSharpness[key] = kInfiniteSharp;
            continue;
        }
        if (baseS <= 0.0f) continue;

        const Vec3& n0 = faceNormals[static_cast<size_t>(e.f0)];
        const Vec3& n1 = faceNormals[static_cast<size_t>(e.f1)];
        const float d = clampf(dot(n0, n1), -1.0f, 1.0f);
        const float dihedralDeg = std::acos(d) / kDegToRad;
        const float midY = 0.5f * (mesh.pos[static_cast<size_t>(e.a)].y + mesh.pos[static_cast<size_t>(e.b)].y);

        bool shouldCrease = false;
        switch (regionCode) {
            case 1: // TOP
                shouldCrease = (n0.y > 0.65f || n1.y > 0.65f || midY >= minY + 0.88f * spanY) && (dihedralDeg >= 20.0f);
                break;
            case 2: // BOTTOM
                shouldCrease = (n0.y < -0.65f || n1.y < -0.65f || midY <= minY + 0.12f * spanY) && (dihedralDeg >= 20.0f);
                break;
            case 3: // SIDES / VERTICAL
                shouldCrease = (std::fabs(n0.y) < 0.45f && std::fabs(n1.y) < 0.45f) && (dihedralDeg >= 20.0f);
                break;
            case 4: // RIM
                shouldCrease =
                    ((std::fabs(n0.y) > 0.65f && std::fabs(n1.y) < 0.45f) ||
                     (std::fabs(n1.y) > 0.65f && std::fabs(n0.y) < 0.45f));
                break;
            default: // 0 = AUTO_ANGLE
                shouldCrease = dihedralDeg >= angleDeg;
                break;
        }
        if (shouldCrease) {
            mesh.edgeSharpness[key] = baseS;
        }
    }
}

PolyMesh subdivideOnce(const PolyMesh& in) {
    const int32_t nv = static_cast<int32_t>(in.pos.size());
    const int32_t nf = static_cast<int32_t>(in.faces.size());
    const auto edges = buildEdges(in);
    const int32_t ne = static_cast<int32_t>(edges.size());

    std::unordered_map<uint64_t, int32_t> edgeIndexMap;
    edgeIndexMap.reserve(static_cast<size_t>(ne));
    for (int32_t ei = 0; ei < ne; ++ei) {
        edgeIndexMap.emplace(makeEdgeKey(edges[static_cast<size_t>(ei)].a, edges[static_cast<size_t>(ei)].b), ei);
    }

    // 1. Face Points
    std::vector<Vec3> facePos(static_cast<size_t>(nf), { 0.0f, 0.0f, 0.0f });
    std::vector<Vec2> faceUv(static_cast<size_t>(nf), { 0.0f, 0.0f });
    std::vector<std::vector<int32_t>> vertFaces(static_cast<size_t>(nv));
    for (int32_t fi = 0; fi < nf; ++fi) {
        const auto& f = in.faces[static_cast<size_t>(fi)];
        const float invM = 1.0f / static_cast<float>(f.size());
        Vec3 sp = { 0.0f, 0.0f, 0.0f };
        Vec2 su = { 0.0f, 0.0f };
        for (int32_t vi : f) {
            sp += in.pos[static_cast<size_t>(vi)];
            su += in.uv[static_cast<size_t>(vi)];
            vertFaces[static_cast<size_t>(vi)].push_back(fi);
        }
        facePos[static_cast<size_t>(fi)] = sp * invM;
        faceUv[static_cast<size_t>(fi)] = su * invM;
    }

    // 2. Edge Points (OpenUSD TRI_SUB_SMOOTH = 0.470) + Vertex Incident Edges
    std::vector<Vec3> edgePos(static_cast<size_t>(ne), { 0.0f, 0.0f, 0.0f });
    std::vector<Vec2> edgeUv(static_cast<size_t>(ne), { 0.0f, 0.0f });
    std::vector<std::vector<int32_t>> vertEdges(static_cast<size_t>(nv));

    for (int32_t ei = 0; ei < ne; ++ei) {
        const EdgeInfo& e = edges[static_cast<size_t>(ei)];
        vertEdges[static_cast<size_t>(e.a)].push_back(ei);
        vertEdges[static_cast<size_t>(e.b)].push_back(ei);

        const Vec3& pa = in.pos[static_cast<size_t>(e.a)];
        const Vec3& pb = in.pos[static_cast<size_t>(e.b)];
        const Vec3 eSharp = (pa + pb) * 0.5f;
        edgeUv[static_cast<size_t>(ei)] = (in.uv[static_cast<size_t>(e.a)] + in.uv[static_cast<size_t>(e.b)]) * 0.5f;

        if (e.f1 < 0) {
            edgePos[static_cast<size_t>(ei)] = eSharp;
            continue;
        }
        const float w0 = (in.faces[static_cast<size_t>(e.f0)].size() == 3) ? 0.470f : 0.25f;
        const float w1 = (in.faces[static_cast<size_t>(e.f1)].size() == 3) ? 0.470f : 0.25f;
        const float wFace = 0.5f * (w0 + w1);
        const float wVert = 0.5f - wFace;
        const Vec3 eSmooth = (pa + pb) * wVert + (facePos[static_cast<size_t>(e.f0)] + facePos[static_cast<size_t>(e.f1)]) * wFace;

        const float s = e.sharpness;
        if (s >= 1.0f) edgePos[static_cast<size_t>(ei)] = eSharp;
        else if (s <= 0.0f) edgePos[static_cast<size_t>(ei)] = eSmooth;
        else edgePos[static_cast<size_t>(ei)] = lerp(eSmooth, eSharp, s);
    }

    // 3. Vertex Points (Smooth / Dart / Crease / Corner)
    std::vector<Vec3> newVertPos(static_cast<size_t>(nv));
    std::vector<int32_t> vertSharpCount(static_cast<size_t>(nv), 0);
    std::vector<int32_t> vertOtherEdge0(static_cast<size_t>(nv), -1);
    std::vector<int32_t> vertOtherEdge1(static_cast<size_t>(nv), -1);

    for (int32_t vi = 0; vi < nv; ++vi) {
        const Vec3& p = in.pos[static_cast<size_t>(vi)];
        const auto& incEdges = vertEdges[static_cast<size_t>(vi)];
        const auto& incFaces = vertFaces[static_cast<size_t>(vi)];
        const int32_t n = static_cast<int32_t>(incEdges.size());

        Vec3 vSmooth = p;
        if (n >= 3 && !incFaces.empty()) {
            Vec3 qSum = { 0.0f, 0.0f, 0.0f };
            for (int32_t fi : incFaces) qSum += facePos[static_cast<size_t>(fi)];
            const Vec3 Q = qSum * (1.0f / static_cast<float>(incFaces.size()));

            Vec3 rSum = { 0.0f, 0.0f, 0.0f };
            for (int32_t ei : incEdges) {
                const EdgeInfo& e = edges[static_cast<size_t>(ei)];
                const int32_t nb = (e.a == vi) ? e.b : e.a;
                rSum += (p + in.pos[static_cast<size_t>(nb)]) * 0.5f;
            }
            const Vec3 R = rSum * (1.0f / static_cast<float>(n));
            vSmooth = (Q + R * 2.0f + p * static_cast<float>(n - 3)) * (1.0f / static_cast<float>(n));
        }

        int32_t k = 0;
        float sSum = 0.0f;
        Vec3 sn0 = p;
        Vec3 sn1 = p;
        for (int32_t ei : incEdges) {
            const EdgeInfo& e = edges[static_cast<size_t>(ei)];
            if (e.sharpness > 0.0f) {
                const int32_t nb = (e.a == vi) ? e.b : e.a;
                if (k == 0) {
                    sn0 = in.pos[static_cast<size_t>(nb)];
                    vertOtherEdge0[static_cast<size_t>(vi)] = ei;
                } else if (k == 1) {
                    sn1 = in.pos[static_cast<size_t>(nb)];
                    vertOtherEdge1[static_cast<size_t>(vi)] = ei;
                }
                sSum += e.sharpness;
                ++k;
            }
        }
        vertSharpCount[static_cast<size_t>(vi)] = k;

        if (k < 2) {
            newVertPos[static_cast<size_t>(vi)] = vSmooth;
        } else if (k == 2) {
            const float sAvg = clampf(sSum * 0.5f, 0.0f, 1.0f);
            const Vec3 vCrease = (sn0 + p * 6.0f + sn1) * 0.125f;
            newVertPos[static_cast<size_t>(vi)] = lerp(vSmooth, vCrease, sAvg);
        } else {
            const float sAvg = clampf(sSum / static_cast<float>(k), 0.0f, 1.0f);
            newVertPos[static_cast<size_t>(vi)] = lerp(vSmooth, p, sAvg);
        }
    }

    // 4. Assemble Output Mesh & Chaikin Child-Edge Sharpness Decay (CREASE_CHAIKIN)
    PolyMesh out;
    out.pos.reserve(static_cast<size_t>(nv + ne + nf));
    out.uv.reserve(static_cast<size_t>(nv + ne + nf));
    for (int32_t vi = 0; vi < nv; ++vi) {
        out.pos.push_back(newVertPos[static_cast<size_t>(vi)]);
        out.uv.push_back(in.uv[static_cast<size_t>(vi)]);
    }
    const int32_t edgeBase = nv;
    for (int32_t ei = 0; ei < ne; ++ei) {
        out.pos.push_back(edgePos[static_cast<size_t>(ei)]);
        out.uv.push_back(edgeUv[static_cast<size_t>(ei)]);
    }
    const int32_t faceBase = nv + ne;
    for (int32_t fi = 0; fi < nf; ++fi) {
        out.pos.push_back(facePos[static_cast<size_t>(fi)]);
        out.uv.push_back(faceUv[static_cast<size_t>(fi)]);
    }

    out.edgeSharpness.reserve(static_cast<size_t>(ne) * 2u);
    auto computeChildSharpness = [&](int32_t parentEi, int32_t vEnd) -> float {
        const float se = edges[static_cast<size_t>(parentEi)].sharpness;
        if (se <= 0.0f) return 0.0f;
        if (se >= 99.0f) return kInfiniteSharp;
        if (vertSharpCount[static_cast<size_t>(vEnd)] == 2) {
            const int32_t e0 = vertOtherEdge0[static_cast<size_t>(vEnd)];
            const int32_t e1 = vertOtherEdge1[static_cast<size_t>(vEnd)];
            const int32_t otherEi = (e0 == parentEi) ? e1 : e0;
            if (otherEi >= 0) {
                float sOther = edges[static_cast<size_t>(otherEi)].sharpness;
                if (sOther >= 99.0f) sOther = se;
                return std::max(0.0f, (3.0f * se + sOther) * 0.25f - 1.0f);
            }
        }
        return std::max(0.0f, se - 1.0f);
    };

    for (int32_t ei = 0; ei < ne; ++ei) {
        const EdgeInfo& e = edges[static_cast<size_t>(ei)];
        if (e.sharpness <= 0.0f) continue;
        const int32_t ev = edgeBase + ei;
        const float sa = computeChildSharpness(ei, e.a);
        const float sb = computeChildSharpness(ei, e.b);
        if (sa > 0.0f) out.edgeSharpness[makeEdgeKey(e.a, ev)] = sa;
        if (sb > 0.0f) out.edgeSharpness[makeEdgeKey(e.b, ev)] = sb;
    }

    out.faces.reserve(static_cast<size_t>(ne) * 2u);
    for (int32_t fi = 0; fi < nf; ++fi) {
        const auto& f = in.faces[static_cast<size_t>(fi)];
        const size_t m = f.size();
        const int32_t fv = faceBase + fi;
        for (size_t j = 0; j < m; ++j) {
            const int32_t vj = f[j];
            const int32_t vNext = f[(j + 1) % m];
            const int32_t vPrev = f[(j + m - 1) % m];
            const int32_t eNext = edgeBase + edgeIndexMap.at(makeEdgeKey(vj, vNext));
            const int32_t ePrev = edgeBase + edgeIndexMap.at(makeEdgeKey(vPrev, vj));
            out.faces.push_back({ vj, eNext, fv, ePrev });
        }
    }
    return out;
}

void projectToLimitSurface(PolyMesh& mesh) {
    const int32_t nv = static_cast<int32_t>(mesh.pos.size());
    if (nv == 0 || mesh.faces.empty()) return;

    const auto edges = buildEdges(mesh);
    std::vector<std::vector<int32_t>> vertEdges(static_cast<size_t>(nv));
    for (int32_t ei = 0; ei < static_cast<int32_t>(edges.size()); ++ei) {
        vertEdges[static_cast<size_t>(edges[static_cast<size_t>(ei)].a)].push_back(ei);
        vertEdges[static_cast<size_t>(edges[static_cast<size_t>(ei)].b)].push_back(ei);
    }

    std::vector<std::vector<int32_t>> vertFaces(static_cast<size_t>(nv));
    for (int32_t fi = 0; fi < static_cast<int32_t>(mesh.faces.size()); ++fi) {
        for (int32_t vi : mesh.faces[static_cast<size_t>(fi)]) {
            vertFaces[static_cast<size_t>(vi)].push_back(fi);
        }
    }

    std::vector<Vec3> projected(mesh.pos);
    for (int32_t vi = 0; vi < nv; ++vi) {
        const auto& incEdges = vertEdges[static_cast<size_t>(vi)];
        const auto& incFaces = vertFaces[static_cast<size_t>(vi)];
        const int32_t n = static_cast<int32_t>(incEdges.size());
        if (n < 3) continue;

        int32_t kRem = 0;
        Vec3 sharpA = mesh.pos[static_cast<size_t>(vi)];
        Vec3 sharpB = mesh.pos[static_cast<size_t>(vi)];
        for (int32_t ei : incEdges) {
            const EdgeInfo& e = edges[static_cast<size_t>(ei)];
            if (e.f1 < 0 || e.sharpness > 0.0f) {
                const int32_t nb = (e.a == vi) ? e.b : e.a;
                if (kRem == 0) sharpA = mesh.pos[static_cast<size_t>(nb)];
                else if (kRem == 1) sharpB = mesh.pos[static_cast<size_t>(nb)];
                ++kRem;
            }
        }

        if (kRem >= 3) {
            projected[static_cast<size_t>(vi)] = mesh.pos[static_cast<size_t>(vi)];
        } else if (kRem == 2) {
            projected[static_cast<size_t>(vi)] = (sharpA + mesh.pos[static_cast<size_t>(vi)] * 4.0f + sharpB) * (1.0f / 6.0f);
        } else if (kRem == 0) {
            Vec3 sumE = { 0.0f, 0.0f, 0.0f };
            for (int32_t ei : incEdges) {
                const EdgeInfo& e = edges[static_cast<size_t>(ei)];
                const int32_t nb = (e.a == vi) ? e.b : e.a;
                sumE += mesh.pos[static_cast<size_t>(nb)];
            }

            Vec3 sumD = { 0.0f, 0.0f, 0.0f };
            bool allQuads = (static_cast<int32_t>(incFaces.size()) == n);
            if (allQuads) {
                for (int32_t fi : incFaces) {
                    const auto& f = mesh.faces[static_cast<size_t>(fi)];
                    if (f.size() != 4) {
                        allQuads = false;
                        break;
                    }
                    int posInFace = -1;
                    for (int j = 0; j < 4; ++j) {
                        if (f[static_cast<size_t>(j)] == vi) { posInFace = j; break; }
                    }
                    if (posInFace < 0) {
                        allQuads = false;
                        break;
                    }
                    const int32_t diagV = f[static_cast<size_t>((posInFace + 2) % 4)];
                    sumD += mesh.pos[static_cast<size_t>(diagV)];
                }
            }

            if (allQuads) {
                const float nfF = static_cast<float>(n);
                const float denom = nfF * (nfF + 5.0f);
                projected[static_cast<size_t>(vi)] = (mesh.pos[static_cast<size_t>(vi)] * (nfF * nfF) + sumE * 4.0f + sumD) * (1.0f / denom);
            }
        }
    }

    mesh.pos = std::move(projected);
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

jbyteArray packTriangulatedWithCreaseNormals(JNIEnv* env, const PolyMesh& mesh) {
    std::vector<std::array<int32_t, 3>> tris;
    tris.reserve(mesh.faces.size() * 2u);
    std::vector<Vec3> triWeightedNormals;
    std::vector<Vec3> triUnitNormals;
    triWeightedNormals.reserve(mesh.faces.size() * 2u);
    triUnitNormals.reserve(mesh.faces.size() * 2u);

    std::vector<int32_t> triPolyId;
    triPolyId.reserve(mesh.faces.size() * 2u);

    for (size_t fi = 0; fi < mesh.faces.size(); ++fi) {
        const auto& f = mesh.faces[fi];
        if (f.size() < 3) continue;
        for (size_t j = 1; j + 1 < f.size(); ++j) {
            const int32_t a = f[0];
            const int32_t b = f[j];
            const int32_t c = f[j + 1];
            const Vec3 wn = cross(
                mesh.pos[static_cast<size_t>(b)] - mesh.pos[static_cast<size_t>(a)],
                mesh.pos[static_cast<size_t>(c)] - mesh.pos[static_cast<size_t>(a)]
            );
            tris.push_back({ a, b, c });
            triWeightedNormals.push_back(wn);
            triUnitNormals.push_back(normalizeSafe(wn));
            triPolyId.push_back(static_cast<int32_t>(fi));
        }
    }

    const float cosSplit = std::cos(40.0f * kDegToRad);
    const size_t nv = mesh.pos.size();
    std::vector<std::vector<int32_t>> vertTris(nv);
    for (size_t ti = 0; ti < tris.size(); ++ti) {
        vertTris[static_cast<size_t>(tris[ti][0])].push_back(static_cast<int32_t>(ti));
        vertTris[static_cast<size_t>(tris[ti][1])].push_back(static_cast<int32_t>(ti));
        vertTris[static_cast<size_t>(tris[ti][2])].push_back(static_cast<int32_t>(ti));
    }

    // Build edge sharpness lookup for faces
    const auto polyEdges = buildEdges(mesh);
    std::unordered_map<uint64_t, float> sharpMap;
    sharpMap.reserve(polyEdges.size());
    for (const auto& e : polyEdges) {
        sharpMap.emplace(makeEdgeKey(e.a, e.b), e.sharpness);
    }

    // Group smooth fans per vertex so sharp creases (>= 40 deg with sharpness > 0.5) split cleanly.
    std::vector<Vec3> outPos;
    std::vector<Vec3> outNrm;
    std::vector<Vec2> outUv;
    std::vector<int32_t> outIdx(tris.size() * 3u, 0);
    outPos.reserve(nv * 2u);
    outNrm.reserve(nv * 2u);
    outUv.reserve(nv * 2u);

    std::vector<int32_t> visitedTag(tris.size(), -1);
    int32_t tagCounter = 0;

    for (size_t vi = 0; vi < nv; ++vi) {
        const auto& incident = vertTris[vi];
        if (incident.empty()) continue;
        ++tagCounter;

        // Gather normals for each corner triangle using crease-aware dot filter
        std::vector<Vec3> cornerN(incident.size());
        for (size_t ci = 0; ci < incident.size(); ++ci) {
            const int32_t ti = incident[ci];
            const Vec3& refN = triUnitNormals[static_cast<size_t>(ti)];
            const auto& tri = tris[static_cast<size_t>(ti)];

            // Find sharpness of edges from vi inside ti
            bool hasSharpEdgeAtVert = false;
            for (int k = 0; k < 3; ++k) {
                const int32_t u = tri[static_cast<size_t>(k)];
                if (u == static_cast<int32_t>(vi)) continue;
                const auto sit = sharpMap.find(makeEdgeKey(static_cast<int32_t>(vi), u));
                if (sit != sharpMap.end() && sit->second > 0.5f) {
                    hasSharpEdgeAtVert = true;
                    break;
                }
            }

            Vec3 acc = triWeightedNormals[static_cast<size_t>(ti)];
            for (size_t cj = 0; cj < incident.size(); ++cj) {
                if (ci == cj) continue;
                const int32_t tj = incident[cj];
                const float d = dot(refN, triUnitNormals[static_cast<size_t>(tj)]);
                const bool samePoly = (triPolyId[static_cast<size_t>(ti)] == triPolyId[static_cast<size_t>(tj)]);
                if (samePoly || !hasSharpEdgeAtVert || d >= cosSplit) {
                    acc += triWeightedNormals[static_cast<size_t>(tj)];
                }
            }
            cornerN[ci] = normalizeSafe(acc, refN);
        }

        // Deduplicate vertices with matching normal within a tiny tolerance
        std::vector<int32_t> groupOutIdx;
        std::vector<Vec3> groupN;
        for (size_t ci = 0; ci < incident.size(); ++ci) {
            const int32_t ti = incident[ci];
            const Vec3& cn = cornerN[ci];
            int32_t chosenOut = -1;
            for (size_t gi = 0; gi < groupOutIdx.size(); ++gi) {
                if (dot(groupN[gi], cn) > 0.9998f) {
                    chosenOut = groupOutIdx[gi];
                    break;
                }
            }
            if (chosenOut < 0) {
                chosenOut = static_cast<int32_t>(outPos.size());
                outPos.push_back(mesh.pos[vi]);
                outNrm.push_back(cn);
                outUv.push_back(mesh.uv[vi]);
                groupOutIdx.push_back(chosenOut);
                groupN.push_back(cn);
            }
            const auto& tri = tris[static_cast<size_t>(ti)];
            for (int k = 0; k < 3; ++k) {
                if (tri[static_cast<size_t>(k)] == static_cast<int32_t>(vi)) {
                    outIdx[static_cast<size_t>(ti) * 3u + static_cast<size_t>(k)] = chosenOut;
                }
            }
            visitedTag[static_cast<size_t>(ti)] = tagCounter;
        }
    }
    (void)visitedTag;

    const int32_t outV = static_cast<int32_t>(outPos.size());
    const int32_t outT = static_cast<int32_t>(tris.size());
    const size_t totalBytes = 12u + static_cast<size_t>(outV) * 32u + static_cast<size_t>(outT) * 12u;

    std::vector<uint8_t> buf;
    buf.reserve(totalBytes);
    writeU32LE(buf, kDsubMagic);
    writeI32LE(buf, outV);
    writeI32LE(buf, outT);
    for (int32_t i = 0; i < outV; ++i) {
        writeF32LE(buf, outPos[static_cast<size_t>(i)].x);
        writeF32LE(buf, outPos[static_cast<size_t>(i)].y);
        writeF32LE(buf, outPos[static_cast<size_t>(i)].z);
    }
    for (int32_t i = 0; i < outV; ++i) {
        writeF32LE(buf, outNrm[static_cast<size_t>(i)].x);
        writeF32LE(buf, outNrm[static_cast<size_t>(i)].y);
        writeF32LE(buf, outNrm[static_cast<size_t>(i)].z);
    }
    for (int32_t i = 0; i < outV; ++i) {
        writeF32LE(buf, outUv[static_cast<size_t>(i)].u);
        writeF32LE(buf, outUv[static_cast<size_t>(i)].v);
    }
    for (size_t i = 0; i < outIdx.size(); ++i) {
        writeI32LE(buf, outIdx[i]);
    }

    jbyteArray arr = env->NewByteArray(static_cast<jsize>(buf.size()));
    if (arr != nullptr && !buf.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(buf.size()), reinterpret_cast<const jbyte*>(buf.data()));
    }
    return arr;
}

} // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_model_NativeSubdivCreaseBridge_nativeSubdivCrease(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray jVertices,
    jfloatArray jUvs,
    jintArray jIndices,
    jint levels,
    jfloat crease,
    jfloat angleDeg,
    jint regionCode,
    jboolean limitSurface
) {
    if (jVertices == nullptr || jIndices == nullptr) return nullptr;
    const jsize vFloats = env->GetArrayLength(jVertices);
    const jsize iInts = env->GetArrayLength(jIndices);
    if (vFloats < 9 || iInts < 3) return nullptr;

    const int32_t inVertCount = static_cast<int32_t>(vFloats / 3);
    const int32_t inTriCount = static_cast<int32_t>(iInts / 3);
    const int32_t inUvCount = (jUvs != nullptr) ? static_cast<int32_t>(env->GetArrayLength(jUvs) / 2) : 0;

    std::vector<float> verts(static_cast<size_t>(vFloats));
    env->GetFloatArrayRegion(jVertices, 0, vFloats, verts.data());
    std::vector<float> uvs;
    if (jUvs != nullptr && inUvCount > 0) {
        uvs.resize(static_cast<size_t>(inUvCount) * 2u);
        env->GetFloatArrayRegion(jUvs, 0, static_cast<jsize>(uvs.size()), uvs.data());
    }
    std::vector<int32_t> idxs(static_cast<size_t>(iInts));
    env->GetIntArrayRegion(jIndices, 0, iInts, idxs.data());

    const int32_t safeLevels = std::max(1, std::min(3, static_cast<int32_t>(levels)));
    const float safeCrease = clampf(static_cast<float>(crease), 0.0f, 1.0f);
    const float safeAngle = clampf(static_cast<float>(angleDeg), 5.0f, 175.0f);
    const int32_t safeRegion = std::max(0, std::min(4, static_cast<int32_t>(regionCode)));

    PolyMesh mesh = weldAndQuadify(
        verts.data(), inVertCount,
        uvs.empty() ? nullptr : uvs.data(), inUvCount,
        idxs.data(), inTriCount
    );
    if (mesh.pos.empty() || mesh.faces.empty()) return nullptr;

    assignInitialSharpness(mesh, safeLevels, safeCrease, safeAngle, safeRegion);

    for (int32_t lv = 0; lv < safeLevels; ++lv) {
        int64_t projectedTris = 0;
        for (const auto& f : mesh.faces) {
            projectedTris += static_cast<int64_t>(f.size()) * 2;
        }
        if (projectedTris > kMaxOutputTris) break;
        mesh = subdivideOnce(mesh);
    }

    if (limitSurface == JNI_TRUE) {
        projectToLimitSurface(mesh);
    }

    return packTriangulatedWithCreaseNormals(env, mesh);
}
