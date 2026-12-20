#include "mesh_uv_pro_engine.h"

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>
#include <unordered_map>
#include <vector>

#include "manifold/manifold.h"
#include "meshoptimizer.h"
#include "xatlas/xatlas.h"

namespace draftrig::meshpro {
namespace {

struct VertexAttribs {
    float px = 0.0f, py = 0.0f, pz = 0.0f;
    float nx = 0.0f, ny = 1.0f, nz = 0.0f;
    float u = 0.0f, v = 0.0f;
};

struct QuantizedKey {
    int64_t x, y, z;
    int32_t nx, ny, nz;
    int32_t u, v;
    bool operator==(const QuantizedKey& o) const {
        return x == o.x && y == o.y && z == o.z &&
               nx == o.nx && ny == o.ny && nz == o.nz &&
               u == o.u && v == o.v;
    }
};

struct QuantizedKeyHash {
    size_t operator()(const QuantizedKey& k) const noexcept {
        uint64_t h = 14695981039346656037ULL;
        auto mix = [&](uint64_t v) {
            h ^= v;
            h *= 1099511628211ULL;
        };
        mix(static_cast<uint64_t>(k.x));
        mix(static_cast<uint64_t>(k.y));
        mix(static_cast<uint64_t>(k.z));
        mix(static_cast<uint32_t>(k.nx));
        mix(static_cast<uint32_t>(k.ny));
        mix(static_cast<uint32_t>(k.nz));
        mix(static_cast<uint32_t>(k.u));
        mix(static_cast<uint32_t>(k.v));
        return static_cast<size_t>(h);
    }
};

bool isFiniteVec3(const float* p, size_t idx3) {
    return std::isfinite(p[idx3]) && std::isfinite(p[idx3 + 1]) && std::isfinite(p[idx3 + 2]);
}

bool validateMeshInput(
    const float* positions,
    size_t vertexCount,
    const int32_t* indices,
    size_t indexCount,
    std::string& outError
) {
    if (!positions || !indices) {
        outError = "Null vertex or index buffer.";
        return false;
    }
    if (vertexCount < 3 || indexCount < 3 || (indexCount % 3) != 0) {
        outError = "Mesh must contain at least 3 vertices and a multiple of 3 indices.";
        return false;
    }
    if (vertexCount > kMaxProVertices || (indexCount / 3) > kMaxProTriangles) {
        outError = "Mesh exceeds safe mobile processing limit (500K verts/tris).";
        return false;
    }
    for (size_t i = 0; i < vertexCount * 3; ++i) {
        if (!std::isfinite(positions[i])) {
            outError = "Mesh contains non-finite (NaN/Inf) vertex coordinates.";
            return false;
        }
    }
    for (size_t i = 0; i < indexCount; ++i) {
        if (indices[i] < 0 || static_cast<size_t>(indices[i]) >= vertexCount) {
            outError = "Mesh contains out-of-bounds triangle index.";
            return false;
        }
    }
    return true;
}

void recomputeAreaWeightedNormals(MeshBuffer& mesh) {
    const size_t vc = mesh.positions.size() / 3;
    mesh.normals.assign(vc * 3, 0.0f);
    for (size_t t = 0; t + 2 < mesh.indices.size(); t += 3) {
        const size_t a = static_cast<size_t>(mesh.indices[t]);
        const size_t b = static_cast<size_t>(mesh.indices[t + 1]);
        const size_t c = static_cast<size_t>(mesh.indices[t + 2]);
        if (a >= vc || b >= vc || c >= vc) continue;
        const float ax = mesh.positions[a * 3], ay = mesh.positions[a * 3 + 1], az = mesh.positions[a * 3 + 2];
        const float abx = mesh.positions[b * 3] - ax;
        const float aby = mesh.positions[b * 3 + 1] - ay;
        const float abz = mesh.positions[b * 3 + 2] - az;
        const float acx = mesh.positions[c * 3] - ax;
        const float acy = mesh.positions[c * 3 + 1] - ay;
        const float acz = mesh.positions[c * 3 + 2] - az;
        const float fnx = aby * acz - abz * acy;
        const float fny = abz * acx - abx * acz;
        const float fnz = abx * acy - aby * acx;
        if (!std::isfinite(fnx) || !std::isfinite(fny) || !std::isfinite(fnz)) continue;
        mesh.normals[a * 3] += fnx; mesh.normals[a * 3 + 1] += fny; mesh.normals[a * 3 + 2] += fnz;
        mesh.normals[b * 3] += fnx; mesh.normals[b * 3 + 1] += fny; mesh.normals[b * 3 + 2] += fnz;
        mesh.normals[c * 3] += fnx; mesh.normals[c * 3 + 1] += fny; mesh.normals[c * 3 + 2] += fnz;
    }
    for (size_t i = 0; i < vc; ++i) {
        const size_t i3 = i * 3;
        const float nx = mesh.normals[i3], ny = mesh.normals[i3 + 1], nz = mesh.normals[i3 + 2];
        const float lenSq = nx * nx + ny * ny + nz * nz;
        if (lenSq > 1e-12f && std::isfinite(lenSq)) {
            const float inv = 1.0f / std::sqrt(lenSq);
            mesh.normals[i3] = nx * inv;
            mesh.normals[i3 + 1] = ny * inv;
            mesh.normals[i3 + 2] = nz * inv;
        } else {
            mesh.normals[i3] = 0.0f;
            mesh.normals[i3 + 1] = 1.0f;
            mesh.normals[i3 + 2] = 0.0f;
        }
    }
}

void generateBoxProjectedUvs(MeshBuffer& mesh) {
    const size_t vc = mesh.positions.size() / 3;
    mesh.uvs.assign(vc * 2, 0.0f);
    if (vc == 0) return;

    float minX = mesh.positions[0], maxX = mesh.positions[0];
    float minY = mesh.positions[1], maxY = mesh.positions[1];
    float minZ = mesh.positions[2], maxZ = mesh.positions[2];
    for (size_t i = 1; i < vc; ++i) {
        minX = std::min(minX, mesh.positions[i * 3]);
        maxX = std::max(maxX, mesh.positions[i * 3]);
        minY = std::min(minY, mesh.positions[i * 3 + 1]);
        maxY = std::max(maxY, mesh.positions[i * 3 + 1]);
        minZ = std::min(minZ, mesh.positions[i * 3 + 2]);
        maxZ = std::max(maxZ, mesh.positions[i * 3 + 2]);
    }
    const float spanX = std::max(1e-4f, maxX - minX);
    const float spanY = std::max(1e-4f, maxY - minY);
    const float spanZ = std::max(1e-4f, maxZ - minZ);
    const float invMax = 1.0f / std::max({spanX, spanY, spanZ});

    for (size_t i = 0; i < vc; ++i) {
        const float px = (mesh.positions[i * 3] - minX) * invMax;
        const float py = (mesh.positions[i * 3 + 1] - minY) * invMax;
        const float pz = (mesh.positions[i * 3 + 2] - minZ) * invMax;
        const float anx = std::fabs(mesh.normals[i * 3]);
        const float any = std::fabs(mesh.normals[i * 3 + 1]);
        const float anz = std::fabs(mesh.normals[i * 3 + 2]);
        float u = px, v = pz;
        if (anx >= any && anx >= anz) {
            u = pz; v = py;
        } else if (anz >= anx && anz >= any) {
            u = px; v = py;
        }
        mesh.uvs[i * 2] = std::clamp(u, 0.0f, 1.0f);
        mesh.uvs[i * 2 + 1] = std::clamp(v, 0.0f, 1.0f);
    }
}

void packMeshBufferToInterleaved(
    const MeshBuffer& src,
    std::vector<VertexAttribs>& outVerts
) {
    const size_t vc = src.positions.size() / 3;
    outVerts.resize(vc);
    for (size_t i = 0; i < vc; ++i) {
        VertexAttribs& v = outVerts[i];
        v.px = src.positions[i * 3];
        v.py = src.positions[i * 3 + 1];
        v.pz = src.positions[i * 3 + 2];
        if (src.normals.size() >= (i + 1) * 3 && isFiniteVec3(src.normals.data(), i * 3)) {
            v.nx = src.normals[i * 3];
            v.ny = src.normals[i * 3 + 1];
            v.nz = src.normals[i * 3 + 2];
        }
        if (src.uvs.size() >= (i + 1) * 2 &&
            std::isfinite(src.uvs[i * 2]) && std::isfinite(src.uvs[i * 2 + 1])) {
            v.u = src.uvs[i * 2];
            v.v = src.uvs[i * 2 + 1];
        }
    }
}

void unpackInterleavedToMeshBuffer(
    const std::vector<VertexAttribs>& verts,
    const std::vector<unsigned int>& indices,
    MeshBuffer& out
) {
    const size_t vc = verts.size();
    out.positions.resize(vc * 3);
    out.normals.resize(vc * 3);
    out.uvs.resize(vc * 2);
    for (size_t i = 0; i < vc; ++i) {
        const VertexAttribs& v = verts[i];
        out.positions[i * 3] = v.px;
        out.positions[i * 3 + 1] = v.py;
        out.positions[i * 3 + 2] = v.pz;
        out.normals[i * 3] = v.nx;
        out.normals[i * 3 + 1] = v.ny;
        out.normals[i * 3 + 2] = v.nz;
        out.uvs[i * 2] = v.u;
        out.uvs[i * 2 + 1] = v.v;
    }
    out.indices.resize(indices.size());
    for (size_t i = 0; i < indices.size(); ++i) {
        out.indices[i] = static_cast<int32_t>(indices[i]);
    }
}

} // namespace

OptimizeMeshProResult optimizeMeshPro(
    const float* positions,
    const float* normals,
    const float* uvs,
    size_t vertexCount,
    const int32_t* indices,
    size_t indexCount,
    int32_t targetTris,
    float targetError,
    bool cacheOptimize,
    bool overdrawOptimize,
    float weldEps
) {
    OptimizeMeshProResult res;
    if (!validateMeshInput(positions, vertexCount, indices, indexCount, res.error)) {
        return res;
    }
    res.inputVertices = static_cast<int32_t>(vertexCount);
    res.inputTriangles = static_cast<int32_t>(indexCount / 3);

    MeshBuffer initial;
    initial.positions.assign(positions, positions + vertexCount * 3);
    if (normals) {
        initial.normals.assign(normals, normals + vertexCount * 3);
    } else {
        initial.indices.assign(indices, indices + indexCount);
        recomputeAreaWeightedNormals(initial);
    }
    if (uvs) {
        initial.uvs.assign(uvs, uvs + vertexCount * 2);
    } else {
        initial.uvs.assign(vertexCount * 2, 0.0f);
    }

    std::vector<VertexAttribs> srcVerts;
    packMeshBufferToInterleaved(initial, srcVerts);
    std::vector<unsigned int> workIndices(indexCount);
    for (size_t i = 0; i < indexCount; ++i) {
        workIndices[i] = static_cast<unsigned int>(indices[i]);
    }

    // 1. Optional epsilon weld (attribute-safe: position + normal + uv)
    std::vector<VertexAttribs> weldedVerts;
    if (weldEps > 0.0f && std::isfinite(weldEps)) {
        const float safeEps = std::clamp(weldEps, 1e-6f, 0.05f);
        const float invPos = 1.0f / safeEps;
        std::unordered_map<QuantizedKey, unsigned int, QuantizedKeyHash> map;
        map.reserve(vertexCount);
        weldedVerts.reserve(vertexCount);
        std::vector<unsigned int> remap(vertexCount, 0);
        for (size_t i = 0; i < vertexCount; ++i) {
            const VertexAttribs& v = srcVerts[i];
            const QuantizedKey key{
                static_cast<int64_t>(std::llround(v.px * invPos)),
                static_cast<int64_t>(std::llround(v.py * invPos)),
                static_cast<int64_t>(std::llround(v.pz * invPos)),
                static_cast<int32_t>(std::lround(v.nx * 100.0f)),
                static_cast<int32_t>(std::lround(v.ny * 100.0f)),
                static_cast<int32_t>(std::lround(v.nz * 100.0f)),
                static_cast<int32_t>(std::lround(v.u * 2048.0f)),
                static_cast<int32_t>(std::lround(v.v * 2048.0f))
            };
            auto it = map.find(key);
            if (it != map.end()) {
                remap[i] = it->second;
            } else {
                const unsigned int ni = static_cast<unsigned int>(weldedVerts.size());
                map.emplace(key, ni);
                weldedVerts.push_back(v);
                remap[i] = ni;
            }
        }
        for (size_t i = 0; i < workIndices.size(); ++i) {
            workIndices[i] = remap[workIndices[i]];
        }
    } else {
        std::vector<unsigned int> remap(vertexCount);
        const size_t uniqueCount = meshopt_generateVertexRemap(
            remap.data(), workIndices.data(), workIndices.size(),
            srcVerts.data(), srcVerts.size(), sizeof(VertexAttribs)
        );
        weldedVerts.resize(uniqueCount);
        meshopt_remapVertexBuffer(
            weldedVerts.data(), srcVerts.data(), srcVerts.size(),
            sizeof(VertexAttribs), remap.data()
        );
        meshopt_remapIndexBuffer(
            workIndices.data(), workIndices.data(), workIndices.size(), remap.data()
        );
    }

    // Drop degenerate triangles introduced by welding
    {
        std::vector<unsigned int> cleanIdx;
        cleanIdx.reserve(workIndices.size());
        for (size_t t = 0; t + 2 < workIndices.size(); t += 3) {
            const unsigned int a = workIndices[t];
            const unsigned int b = workIndices[t + 1];
            const unsigned int c = workIndices[t + 2];
            if (a != b && b != c && a != c) {
                cleanIdx.push_back(a);
                cleanIdx.push_back(b);
                cleanIdx.push_back(c);
            }
        }
        if (cleanIdx.size() >= 3) {
            workIndices.swap(cleanIdx);
        }
    }

    // 2. Optional attribute-aware simplification via meshoptimizer
    float simpError = 0.0f;
    if (targetTris > 0 && static_cast<size_t>(targetTris) < (workIndices.size() / 3)) {
        const size_t targetIdxCount = static_cast<size_t>(std::max<int32_t>(4, targetTris)) * 3;
        const float safeErr = std::clamp(targetError, 0.0001f, 0.5f);
        std::vector<float> attrStream(weldedVerts.size() * 5);
        for (size_t i = 0; i < weldedVerts.size(); ++i) {
            attrStream[i * 5 + 0] = weldedVerts[i].nx;
            attrStream[i * 5 + 1] = weldedVerts[i].ny;
            attrStream[i * 5 + 2] = weldedVerts[i].nz;
            attrStream[i * 5 + 3] = weldedVerts[i].u;
            attrStream[i * 5 + 4] = weldedVerts[i].v;
        }
        const float attrWeights[5] = {0.5f, 0.5f, 0.5f, 1.0f, 1.0f};
        std::vector<unsigned int> lodIndices(workIndices.size());
        const size_t newIdxCount = meshopt_simplifyWithAttributes(
            lodIndices.data(),
            workIndices.data(),
            workIndices.size(),
            &weldedVerts[0].px,
            weldedVerts.size(),
            sizeof(VertexAttribs),
            attrStream.data(),
            sizeof(float) * 5,
            attrWeights,
            5,
            nullptr,
            targetIdxCount,
            safeErr,
            0,
            &simpError
        );
        if (newIdxCount >= 3 && (newIdxCount % 3) == 0) {
            lodIndices.resize(newIdxCount);
            workIndices.swap(lodIndices);
        }
    }

    // 3. GPU vertex-cache optimization
    if (cacheOptimize && workIndices.size() >= 3) {
        meshopt_optimizeVertexCache(
            workIndices.data(), workIndices.data(), workIndices.size(), weldedVerts.size()
        );
    }

    // 4. GPU overdraw optimization
    if (overdrawOptimize && workIndices.size() >= 3) {
        meshopt_optimizeOverdraw(
            workIndices.data(), workIndices.data(), workIndices.size(),
            &weldedVerts[0].px, weldedVerts.size(), sizeof(VertexAttribs), 1.05f
        );
    }

    // 5. GPU vertex-fetch compaction & reordering (drops unused verts post-simplify)
    std::vector<VertexAttribs> finalVerts(weldedVerts.size());
    const size_t finalVertCount = meshopt_optimizeVertexFetch(
        finalVerts.data(),
        workIndices.data(),
        workIndices.size(),
        weldedVerts.data(),
        weldedVerts.size(),
        sizeof(VertexAttribs)
    );
    finalVerts.resize(finalVertCount);

    unpackInterleavedToMeshBuffer(finalVerts, workIndices, res.mesh);
    res.outputVertices = static_cast<int32_t>(finalVertCount);
    res.outputTriangles = static_cast<int32_t>(workIndices.size() / 3);
    res.resultError = simpError;
    res.ok = (res.outputVertices >= 3 && res.outputTriangles >= 1);
    if (!res.ok) {
        res.error = "Optimization produced an empty mesh.";
    }
    return res;
}

UnwrapUvXatlasResult unwrapUvXatlas(
    const float* positions,
    const float* normals,
    const float* uvs,
    size_t vertexCount,
    const int32_t* indices,
    size_t indexCount,
    int32_t resolution,
    int32_t padding,
    float maxChartArea,
    float normalSeamWeight
) {
    UnwrapUvXatlasResult res;
    if (!validateMeshInput(positions, vertexCount, indices, indexCount, res.error)) {
        return res;
    }

    const uint32_t safeRes = static_cast<uint32_t>(std::clamp(resolution, 256, 4096));
    const uint32_t safePad = static_cast<uint32_t>(std::clamp(padding, 0, 32));
    const float safeMaxArea = std::max(0.0f, std::isfinite(maxChartArea) ? maxChartArea : 0.0f);
    const float safeNormalWeight = std::clamp(
        std::isfinite(normalSeamWeight) ? normalSeamWeight : 4.0f, 0.0f, 1000.0f
    );

    // Prepare owned uint32 indices + fallback normals if absent
    std::vector<uint32_t> u32Indices(indexCount);
    for (size_t i = 0; i < indexCount; ++i) {
        u32Indices[i] = static_cast<uint32_t>(indices[i]);
    }
    std::vector<float> normalStorage;
    const float* normPtr = normals;
    if (!normPtr) {
        MeshBuffer tmp;
        tmp.positions.assign(positions, positions + vertexCount * 3);
        tmp.indices.assign(indices, indices + indexCount);
        recomputeAreaWeightedNormals(tmp);
        normalStorage.swap(tmp.normals);
        normPtr = normalStorage.data();
    }

    xatlas::Atlas* atlas = xatlas::Create();
    if (!atlas) {
        res.error = "Failed to allocate xatlas context.";
        return res;
    }

    xatlas::MeshDecl decl;
    decl.vertexCount = static_cast<uint32_t>(vertexCount);
    decl.vertexPositionData = positions;
    decl.vertexPositionStride = sizeof(float) * 3;
    decl.vertexNormalData = normPtr;
    decl.vertexNormalStride = sizeof(float) * 3;
    if (uvs) {
        decl.vertexUvData = uvs;
        decl.vertexUvStride = sizeof(float) * 2;
    }
    decl.indexCount = static_cast<uint32_t>(u32Indices.size());
    decl.indexData = u32Indices.data();
    decl.indexFormat = xatlas::IndexFormat::UInt32;

    const xatlas::AddMeshError addErr = xatlas::AddMesh(atlas, decl, 1);
    if (addErr != xatlas::AddMeshError::Success) {
        xatlas::Destroy(atlas);
        res.error = "xatlas rejected input mesh.";
        return res;
    }

    xatlas::ChartOptions chartOpts;
    chartOpts.maxChartArea = safeMaxArea;
    chartOpts.normalSeamWeight = safeNormalWeight;

    xatlas::PackOptions packOpts;
    packOpts.resolution = safeRes;
    packOpts.padding = safePad;
    packOpts.bilinear = true;
    packOpts.blockAlign = false;
    packOpts.bruteForce = false;

    xatlas::Generate(atlas, chartOpts, packOpts);

    if (atlas->meshCount == 0 || atlas->width == 0 || atlas->height == 0) {
        xatlas::Destroy(atlas);
        res.error = "xatlas failed to generate UV atlas.";
        return res;
    }

    const xatlas::Mesh& outMesh = atlas->meshes[0];
    if (outMesh.vertexCount < 3 || outMesh.indexCount < 3) {
        xatlas::Destroy(atlas);
        res.error = "xatlas output mesh is empty.";
        return res;
    }

    const float invW = 1.0f / static_cast<float>(atlas->width);
    const float invH = 1.0f / static_cast<float>(atlas->height);

    res.mesh.positions.resize(static_cast<size_t>(outMesh.vertexCount) * 3);
    res.mesh.normals.resize(static_cast<size_t>(outMesh.vertexCount) * 3);
    res.mesh.uvs.resize(static_cast<size_t>(outMesh.vertexCount) * 2);
    for (uint32_t i = 0; i < outMesh.vertexCount; ++i) {
        const xatlas::Vertex& xv = outMesh.vertexArray[i];
        const size_t srcIdx = std::min<size_t>(xv.xref, vertexCount - 1);
        res.mesh.positions[i * 3 + 0] = positions[srcIdx * 3 + 0];
        res.mesh.positions[i * 3 + 1] = positions[srcIdx * 3 + 1];
        res.mesh.positions[i * 3 + 2] = positions[srcIdx * 3 + 2];
        res.mesh.normals[i * 3 + 0] = normPtr[srcIdx * 3 + 0];
        res.mesh.normals[i * 3 + 1] = normPtr[srcIdx * 3 + 1];
        res.mesh.normals[i * 3 + 2] = normPtr[srcIdx * 3 + 2];
        const float nu = xv.uv[0] * invW;
        const float nv = xv.uv[1] * invH;
        res.mesh.uvs[i * 2 + 0] = std::isfinite(nu) ? std::clamp(nu, 0.0f, 1.0f) : 0.0f;
        res.mesh.uvs[i * 2 + 1] = std::isfinite(nv) ? std::clamp(nv, 0.0f, 1.0f) : 0.0f;
    }

    res.mesh.indices.resize(outMesh.indexCount);
    for (uint32_t i = 0; i < outMesh.indexCount; ++i) {
        res.mesh.indices[i] = static_cast<int32_t>(outMesh.indexArray[i]);
    }

    res.chartCount = static_cast<int32_t>(outMesh.chartCount);
    res.atlasWidth = static_cast<int32_t>(atlas->width);
    res.atlasHeight = static_cast<int32_t>(atlas->height);
    if (atlas->atlasCount > 0 && atlas->utilization) {
        res.utilizationPercent = std::clamp(atlas->utilization[0] * 100.0f, 0.0f, 100.0f);
    }

    xatlas::Destroy(atlas);
    res.ok = true;
    return res;
}

BooleanManifoldResult booleanManifold(
    const float* targetPositions,
    size_t targetVertexCount,
    const int32_t* targetIndices,
    size_t targetIndexCount,
    const float* cutterPositions,
    size_t cutterVertexCount,
    const int32_t* cutterIndices,
    size_t cutterIndexCount,
    ManifoldBoolOp op
) {
    BooleanManifoldResult res;
    if (!validateMeshInput(targetPositions, targetVertexCount, targetIndices, targetIndexCount, res.error)) {
        return res;
    }
    if (!validateMeshInput(cutterPositions, cutterVertexCount, cutterIndices, cutterIndexCount, res.error)) {
        return res;
    }
    res.inputTargetTriangles = static_cast<int32_t>(targetIndexCount / 3);
    res.inputCutterTriangles = static_cast<int32_t>(cutterIndexCount / 3);

    auto toManifold = [](const float* pos, size_t vc, const int32_t* idx, size_t ic) -> manifold::Manifold {
        manifold::MeshGL gl;
        gl.numProp = 3;
        gl.vertProperties.assign(pos, pos + vc * 3);
        gl.triVerts.resize(ic);
        for (size_t i = 0; i < ic; ++i) {
            gl.triVerts[i] = static_cast<uint32_t>(idx[i]);
        }
        // Merge duplicate split-seam vertices so faceted box/cylinder primitives become watertight 2-manifolds
        gl.Merge();
        return manifold::Manifold(gl);
    };

    const manifold::Manifold mTarget = toManifold(targetPositions, targetVertexCount, targetIndices, targetIndexCount);
    const manifold::Manifold mCutter = toManifold(cutterPositions, cutterVertexCount, cutterIndices, cutterIndexCount);

    if (mTarget.Status() != manifold::Manifold::Error::NoError) {
        res.error = "Target mesh is not a closed watertight 2-manifold.";
        return res;
    }
    if (mCutter.Status() != manifold::Manifold::Error::NoError) {
        res.error = "Cutter mesh is not a closed watertight 2-manifold.";
        return res;
    }

    manifold::OpType mOp = manifold::OpType::Subtract;
    switch (op) {
        case ManifoldBoolOp::Union:        mOp = manifold::OpType::Add; break;
        case ManifoldBoolOp::Difference:   mOp = manifold::OpType::Subtract; break;
        case ManifoldBoolOp::Intersection: mOp = manifold::OpType::Intersect; break;
    }

    const manifold::Manifold outM = mTarget.Boolean(mCutter, mOp);
    if (outM.Status() != manifold::Manifold::Error::NoError) {
        res.error = "Manifold CSG Boolean operation failed.";
        return res;
    }

    const manifold::MeshGL outGl = outM.GetMeshGL();
    if (outGl.numProp < 3 || outGl.vertProperties.empty() || outGl.triVerts.size() < 3) {
        res.error = "Manifold CSG Boolean produced an empty mesh.";
        return res;
    }
    const size_t outVc = outGl.vertProperties.size() / outGl.numProp;
    if (outVc > kMaxProVertices || (outGl.triVerts.size() / 3) > kMaxProTriangles) {
        res.error = "Manifold CSG result exceeds mobile vertex/triangle limit.";
        return res;
    }

    res.mesh.positions.resize(outVc * 3);
    for (size_t i = 0; i < outVc; ++i) {
        res.mesh.positions[i * 3 + 0] = outGl.vertProperties[i * outGl.numProp + 0];
        res.mesh.positions[i * 3 + 1] = outGl.vertProperties[i * outGl.numProp + 1];
        res.mesh.positions[i * 3 + 2] = outGl.vertProperties[i * outGl.numProp + 2];
    }
    res.mesh.indices.resize(outGl.triVerts.size());
    for (size_t i = 0; i < outGl.triVerts.size(); ++i) {
        res.mesh.indices[i] = static_cast<int32_t>(outGl.triVerts[i]);
    }
    recomputeAreaWeightedNormals(res.mesh);
    generateBoxProjectedUvs(res.mesh);

    res.outputTriangles = static_cast<int32_t>(res.mesh.indices.size() / 3);
    res.ok = true;
    return res;
}

} // namespace draftrig::meshpro

namespace {

jobjectArray packResult(
    JNIEnv* env,
    const draftrig::meshpro::MeshBuffer& mesh,
    const int32_t* stats,
    jsize statsLen,
    const float* fstats,
    jsize fstatsLen
) {
    jclass objClass = env->FindClass("java/lang/Object");
    if (!objClass) return nullptr;
    jobjectArray out = env->NewObjectArray(6, objClass, nullptr);
    if (!out) return nullptr;

    jfloatArray posArr = env->NewFloatArray(static_cast<jsize>(mesh.positions.size()));
    jfloatArray normArr = env->NewFloatArray(static_cast<jsize>(mesh.normals.size()));
    jfloatArray uvArr = env->NewFloatArray(static_cast<jsize>(mesh.uvs.size()));
    jintArray idxArr = env->NewIntArray(static_cast<jsize>(mesh.indices.size()));
    jintArray statArr = env->NewIntArray(statsLen);
    jfloatArray fstatArr = env->NewFloatArray(fstatsLen);

    if (posArr && !mesh.positions.empty()) {
        env->SetFloatArrayRegion(posArr, 0, static_cast<jsize>(mesh.positions.size()), mesh.positions.data());
    }
    if (normArr && !mesh.normals.empty()) {
        env->SetFloatArrayRegion(normArr, 0, static_cast<jsize>(mesh.normals.size()), mesh.normals.data());
    }
    if (uvArr && !mesh.uvs.empty()) {
        env->SetFloatArrayRegion(uvArr, 0, static_cast<jsize>(mesh.uvs.size()), mesh.uvs.data());
    }
    if (idxArr && !mesh.indices.empty()) {
        env->SetIntArrayRegion(idxArr, 0, static_cast<jsize>(mesh.indices.size()), mesh.indices.data());
    }
    if (statArr && stats && statsLen > 0) {
        env->SetIntArrayRegion(statArr, 0, statsLen, stats);
    }
    if (fstatArr && fstats && fstatsLen > 0) {
        env->SetFloatArrayRegion(fstatArr, 0, fstatsLen, fstats);
    }

    env->SetObjectArrayElement(out, 0, posArr);
    env->SetObjectArrayElement(out, 1, normArr);
    env->SetObjectArrayElement(out, 2, uvArr);
    env->SetObjectArrayElement(out, 3, idxArr);
    env->SetObjectArrayElement(out, 4, statArr);
    env->SetObjectArrayElement(out, 5, fstatArr);
    return out;
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_mesh_NativeMeshUvProBridge_nativeOptimizeMeshPro(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray posArr,
    jfloatArray normArr,
    jfloatArray uvArr,
    jintArray idxArr,
    jint targetTris,
    jfloat targetError,
    jboolean cacheOptimize,
    jboolean overdrawOptimize,
    jfloat weldEps
) {
    if (!posArr || !idxArr) return nullptr;
    const jsize posLen = env->GetArrayLength(posArr);
    const jsize idxLen = env->GetArrayLength(idxArr);
    const size_t vc = static_cast<size_t>(posLen / 3);
    std::vector<float> pos(static_cast<size_t>(posLen));
    std::vector<int32_t> idx(static_cast<size_t>(idxLen));
    env->GetFloatArrayRegion(posArr, 0, posLen, pos.data());
    env->GetIntArrayRegion(idxArr, 0, idxLen, idx.data());

    std::vector<float> norm;
    const float* normPtr = nullptr;
    if (normArr && env->GetArrayLength(normArr) >= static_cast<jsize>(vc * 3)) {
        norm.resize(vc * 3);
        env->GetFloatArrayRegion(normArr, 0, static_cast<jsize>(vc * 3), norm.data());
        normPtr = norm.data();
    }
    std::vector<float> uv;
    const float* uvPtr = nullptr;
    if (uvArr && env->GetArrayLength(uvArr) >= static_cast<jsize>(vc * 2)) {
        uv.resize(vc * 2);
        env->GetFloatArrayRegion(uvArr, 0, static_cast<jsize>(vc * 2), uv.data());
        uvPtr = uv.data();
    }

    const auto r = draftrig::meshpro::optimizeMeshPro(
        pos.data(), normPtr, uvPtr, vc, idx.data(), static_cast<size_t>(idxLen),
        static_cast<int32_t>(targetTris), static_cast<float>(targetError),
        cacheOptimize == JNI_TRUE, overdrawOptimize == JNI_TRUE, static_cast<float>(weldEps)
    );
    if (!r.ok) return nullptr;
    const int32_t stats[4] = {r.inputVertices, r.inputTriangles, r.outputVertices, r.outputTriangles};
    const float fstats[1] = {r.resultError};
    return packResult(env, r.mesh, stats, 4, fstats, 1);
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_mesh_NativeMeshUvProBridge_nativeUnwrapUvXatlas(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray posArr,
    jfloatArray normArr,
    jfloatArray uvArr,
    jintArray idxArr,
    jint resolution,
    jint padding,
    jfloat maxChartArea,
    jfloat normalSeamWeight
) {
    if (!posArr || !idxArr) return nullptr;
    const jsize posLen = env->GetArrayLength(posArr);
    const jsize idxLen = env->GetArrayLength(idxArr);
    const size_t vc = static_cast<size_t>(posLen / 3);
    std::vector<float> pos(static_cast<size_t>(posLen));
    std::vector<int32_t> idx(static_cast<size_t>(idxLen));
    env->GetFloatArrayRegion(posArr, 0, posLen, pos.data());
    env->GetIntArrayRegion(idxArr, 0, idxLen, idx.data());

    std::vector<float> norm;
    const float* normPtr = nullptr;
    if (normArr && env->GetArrayLength(normArr) >= static_cast<jsize>(vc * 3)) {
        norm.resize(vc * 3);
        env->GetFloatArrayRegion(normArr, 0, static_cast<jsize>(vc * 3), norm.data());
        normPtr = norm.data();
    }
    std::vector<float> uv;
    const float* uvPtr = nullptr;
    if (uvArr && env->GetArrayLength(uvArr) >= static_cast<jsize>(vc * 2)) {
        uv.resize(vc * 2);
        env->GetFloatArrayRegion(uvArr, 0, static_cast<jsize>(vc * 2), uv.data());
        uvPtr = uv.data();
    }

    const auto r = draftrig::meshpro::unwrapUvXatlas(
        pos.data(), normPtr, uvPtr, vc, idx.data(), static_cast<size_t>(idxLen),
        static_cast<int32_t>(resolution), static_cast<int32_t>(padding),
        static_cast<float>(maxChartArea), static_cast<float>(normalSeamWeight)
    );
    if (!r.ok) return nullptr;
    const int32_t stats[3] = {r.chartCount, r.atlasWidth, r.atlasHeight};
    const float fstats[1] = {r.utilizationPercent};
    return packResult(env, r.mesh, stats, 3, fstats, 1);
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_example_engine_mesh_NativeMeshUvProBridge_nativeBooleanManifold(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray targetPosArr,
    jintArray targetIdxArr,
    jfloatArray cutterPosArr,
    jintArray cutterIdxArr,
    jint opCode
) {
    if (!targetPosArr || !targetIdxArr || !cutterPosArr || !cutterIdxArr) return nullptr;
    const jsize tPosLen = env->GetArrayLength(targetPosArr);
    const jsize tIdxLen = env->GetArrayLength(targetIdxArr);
    const jsize cPosLen = env->GetArrayLength(cutterPosArr);
    const jsize cIdxLen = env->GetArrayLength(cutterIdxArr);

    std::vector<float> tPos(static_cast<size_t>(tPosLen));
    std::vector<int32_t> tIdx(static_cast<size_t>(tIdxLen));
    std::vector<float> cPos(static_cast<size_t>(cPosLen));
    std::vector<int32_t> cIdx(static_cast<size_t>(cIdxLen));
    env->GetFloatArrayRegion(targetPosArr, 0, tPosLen, tPos.data());
    env->GetIntArrayRegion(targetIdxArr, 0, tIdxLen, tIdx.data());
    env->GetFloatArrayRegion(cutterPosArr, 0, cPosLen, cPos.data());
    env->GetIntArrayRegion(cutterIdxArr, 0, cIdxLen, cIdx.data());

    const auto op = (opCode == 0) ? draftrig::meshpro::ManifoldBoolOp::Union
        : (opCode == 2) ? draftrig::meshpro::ManifoldBoolOp::Intersection
        : draftrig::meshpro::ManifoldBoolOp::Difference;

    const auto r = draftrig::meshpro::booleanManifold(
        tPos.data(), static_cast<size_t>(tPosLen / 3), tIdx.data(), static_cast<size_t>(tIdxLen),
        cPos.data(), static_cast<size_t>(cPosLen / 3), cIdx.data(), static_cast<size_t>(cIdxLen),
        op
    );
    if (!r.ok) return nullptr;
    const int32_t stats[3] = {r.inputTargetTriangles, r.inputCutterTriangles, r.outputTriangles};
    const float fstats[1] = {0.0f};
    return packResult(env, r.mesh, stats, 3, fstats, 1);
}
