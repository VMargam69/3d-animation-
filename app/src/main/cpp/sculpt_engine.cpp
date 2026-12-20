#include "sculpt_engine.h"

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace draftrig::sculpt {
namespace {

struct Vec3f {
    float x;
    float y;
    float z;
};

struct OctantDab {
    Vec3f center;
    Vec3f delta;
    float sx;
    float sy;
    float sz;
};

inline bool isFiniteVec3(float x, float y, float z) {
    return std::isfinite(x) && std::isfinite(y) && std::isfinite(z);
}

inline Vec3f normalizeSafe(float x, float y, float z, Vec3f fallback = {0.0f, 1.0f, 0.0f}) {
    const float lenSq = x * x + y * y + z * z;
    if (lenSq > 1e-12f && std::isfinite(lenSq)) {
        const float inv = 1.0f / std::sqrt(lenSq);
        return {x * inv, y * inv, z * inv};
    }
    return fallback;
}

inline float smoothstepFalloff(float distSq, float radiusSq) {
    if (distSq >= radiusSq || radiusSq <= 1e-12f) return 0.0f;
    const float t = 1.0f - (distSq / radiusSq);
    return t * t * (3.0f - 2.0f * t);
}

int buildSymmetryDabs(
    float cx, float cy, float cz,
    float dx, float dy, float dz,
    bool mirrorX, bool mirrorY, bool mirrorZ,
    OctantDab outDabs[8]
) {
    const int nx = (mirrorX && std::fabs(cx) > 1e-4f) ? 2 : 1;
    const int ny = (mirrorY && std::fabs(cy) > 1e-4f) ? 2 : 1;
    const int nz = (mirrorZ && std::fabs(cz) > 1e-4f) ? 2 : 1;
    int count = 0;
    for (int ix = 0; ix < nx; ++ix) {
        const float sx = (ix == 0) ? 1.0f : -1.0f;
        for (int iy = 0; iy < ny; ++iy) {
            const float sy = (iy == 0) ? 1.0f : -1.0f;
            for (int iz = 0; iz < nz; ++iz) {
                const float sz = (iz == 0) ? 1.0f : -1.0f;
                outDabs[count++] = {
                    {cx * sx, cy * sy, cz * sz},
                    {dx * sx, dy * sy, dz * sz},
                    sx, sy, sz
                };
            }
        }
    }
    return count;
}

struct SmoothAccum {
    float sx = 0.0f;
    float sy = 0.0f;
    float sz = 0.0f;
    int32_t count = 0;
    int32_t smallNbrs[16];
    int32_t smallNbrCount = 0;

    void addNeighbor(int32_t nbr, const float* origPos) {
        if (smallNbrCount < 16) {
            for (int32_t k = 0; k < smallNbrCount; ++k) {
                if (smallNbrs[k] == nbr) return;
            }
            smallNbrs[smallNbrCount++] = nbr;
        }
        const size_t n3 = static_cast<size_t>(nbr) * 3u;
        sx += origPos[n3];
        sy += origPos[n3 + 1];
        sz += origPos[n3 + 2];
        ++count;
    }
};

void recomputeLocalNormals(
    const float* positions,
    float* normals,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount,
    const uint8_t* touched
) {
    if (indexCount < 3 || indices == nullptr || normals == nullptr) return;
    std::vector<uint8_t> normDirty(static_cast<size_t>(vertexCount), 0u);

    // 1. Mark all vertices sharing any triangle with a moved vertex
    for (int32_t t = 0; t + 2 < indexCount; t += 3) {
        const int32_t a = indices[t];
        const int32_t b = indices[t + 1];
        const int32_t c = indices[t + 2];
        if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount || c < 0 || c >= vertexCount) {
            continue;
        }
        if (touched[a] || touched[b] || touched[c]) {
            normDirty[static_cast<size_t>(a)] = 1u;
            normDirty[static_cast<size_t>(b)] = 1u;
            normDirty[static_cast<size_t>(c)] = 1u;
        }
    }

    // 2. Zero only dirty vertex normals
    for (int32_t v = 0; v < vertexCount; ++v) {
        if (normDirty[static_cast<size_t>(v)]) {
            const size_t v3 = static_cast<size_t>(v) * 3u;
            normals[v3] = 0.0f;
            normals[v3 + 1] = 0.0f;
            normals[v3 + 2] = 0.0f;
        }
    }

    // 3. Accumulate area-weighted triangle normals ONLY into dirty vertices
    for (int32_t t = 0; t + 2 < indexCount; t += 3) {
        const int32_t a = indices[t];
        const int32_t b = indices[t + 1];
        const int32_t c = indices[t + 2];
        if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount || c < 0 || c >= vertexCount) {
            continue;
        }
        const bool da = normDirty[static_cast<size_t>(a)] != 0u;
        const bool db = normDirty[static_cast<size_t>(b)] != 0u;
        const bool dc = normDirty[static_cast<size_t>(c)] != 0u;
        if (!da && !db && !dc) continue;

        const size_t a3 = static_cast<size_t>(a) * 3u;
        const size_t b3 = static_cast<size_t>(b) * 3u;
        const size_t c3 = static_cast<size_t>(c) * 3u;
        const float abx = positions[b3] - positions[a3];
        const float aby = positions[b3 + 1] - positions[a3 + 1];
        const float abz = positions[b3 + 2] - positions[a3 + 2];
        const float acx = positions[c3] - positions[a3];
        const float acy = positions[c3 + 1] - positions[a3 + 1];
        const float acz = positions[c3 + 2] - positions[a3 + 2];
        const float fnx = aby * acz - abz * acy;
        const float fny = abz * acx - abx * acz;
        const float fnz = abx * acy - aby * acx;
        if (!isFiniteVec3(fnx, fny, fnz)) continue;

        if (da) {
            normals[a3] += fnx;
            normals[a3 + 1] += fny;
            normals[a3 + 2] += fnz;
        }
        if (db) {
            normals[b3] += fnx;
            normals[b3 + 1] += fny;
            normals[b3 + 2] += fnz;
        }
        if (dc) {
            normals[c3] += fnx;
            normals[c3 + 1] += fny;
            normals[c3 + 2] += fnz;
        }
    }

    // 4. Normalize only dirty vertex normals with safe fallback
    for (int32_t v = 0; v < vertexCount; ++v) {
        if (!normDirty[static_cast<size_t>(v)]) continue;
        const size_t v3 = static_cast<size_t>(v) * 3u;
        const Vec3f n = normalizeSafe(normals[v3], normals[v3 + 1], normals[v3 + 2], {0.0f, 1.0f, 0.0f});
        normals[v3] = n.x;
        normals[v3 + 1] = n.y;
        normals[v3 + 2] = n.z;
    }
}

int32_t applyDabInternal(
    float* positions,
    const float* origPos,
    const float* origNorm,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount,
    BrushKind brush,
    float cx, float cy, float cz,
    float dx, float dy, float dz,
    float radius,
    float strength,
    bool subtract,
    bool mirrorX,
    bool mirrorY,
    bool mirrorZ,
    uint8_t* globalTouched
) {
    const float safeRadius = std::clamp(radius, 0.02f, 8.0f);
    const float radiusSq = safeRadius * safeRadius;
    const float safeStrength = std::clamp(strength, 0.01f, 1.0f);
    const float sign = subtract ? -1.0f : 1.0f;

    OctantDab dabs[8];
    const int dabCount = buildSymmetryDabs(cx, cy, cz, dx, dy, dz, mirrorX, mirrorY, mirrorZ, dabs);

    // Compute per-dab average position & normal for DRAW, CLAY, CREASE, FLATTEN
    Vec3f avgPos[8];
    Vec3f avgNorm[8];
    int32_t dabHitCount[8] = {0};

    const bool needsPlaneStats = (brush == BrushKind::kDraw || brush == BrushKind::kClay ||
                                  brush == BrushKind::kCrease || brush == BrushKind::kFlatten);
    if (needsPlaneStats) {
        for (int d = 0; d < dabCount; ++d) {
            avgPos[d] = {0.0f, 0.0f, 0.0f};
            avgNorm[d] = {0.0f, 0.0f, 0.0f};
        }
        for (int32_t v = 0; v < vertexCount; ++v) {
            const size_t v3 = static_cast<size_t>(v) * 3u;
            const float vx = origPos[v3];
            const float vy = origPos[v3 + 1];
            const float vz = origPos[v3 + 2];
            const float nx = origNorm[v3];
            const float ny = origNorm[v3 + 1];
            const float nz = origNorm[v3 + 2];
            for (int d = 0; d < dabCount; ++d) {
                const float ex = vx - dabs[d].center.x;
                const float ey = vy - dabs[d].center.y;
                const float ez = vz - dabs[d].center.z;
                if (ex * ex + ey * ey + ez * ez < radiusSq) {
                    avgPos[d].x += vx;
                    avgPos[d].y += vy;
                    avgPos[d].z += vz;
                    avgNorm[d].x += nx;
                    avgNorm[d].y += ny;
                    avgNorm[d].z += nz;
                    ++dabHitCount[d];
                }
            }
        }
        for (int d = 0; d < dabCount; ++d) {
            if (dabHitCount[d] > 0) {
                const float inv = 1.0f / static_cast<float>(dabHitCount[d]);
                avgPos[d] = {avgPos[d].x * inv, avgPos[d].y * inv, avgPos[d].z * inv};
                avgNorm[d] = normalizeSafe(avgNorm[d].x, avgNorm[d].y, avgNorm[d].z, {0.0f, 1.0f, 0.0f});
            } else {
                avgPos[d] = dabs[d].center;
                avgNorm[d] = normalizeSafe(dabs[d].center.x, dabs[d].center.y, dabs[d].center.z, {0.0f, 1.0f, 0.0f});
            }
        }
    }

    // Build sparse local Laplacian neighbor table ONLY for touched vertices when SMOOTH is active
    std::vector<int32_t> smoothSlot;
    std::vector<SmoothAccum> smoothAccum;
    if (brush == BrushKind::kSmooth && indices != nullptr && indexCount >= 3) {
        smoothSlot.assign(static_cast<size_t>(vertexCount), -1);
        for (int32_t v = 0; v < vertexCount; ++v) {
            const size_t v3 = static_cast<size_t>(v) * 3u;
            const float vx = origPos[v3];
            const float vy = origPos[v3 + 1];
            const float vz = origPos[v3 + 2];
            for (int d = 0; d < dabCount; ++d) {
                const float ex = vx - dabs[d].center.x;
                const float ey = vy - dabs[d].center.y;
                const float ez = vz - dabs[d].center.z;
                if (ex * ex + ey * ey + ez * ez < radiusSq) {
                    smoothSlot[static_cast<size_t>(v)] = static_cast<int32_t>(smoothAccum.size());
                    smoothAccum.emplace_back();
                    break;
                }
            }
        }
        if (!smoothAccum.empty()) {
            for (int32_t t = 0; t + 2 < indexCount; t += 3) {
                const int32_t a = indices[t];
                const int32_t b = indices[t + 1];
                const int32_t c = indices[t + 2];
                if (a < 0 || a >= vertexCount || b < 0 || b >= vertexCount || c < 0 || c >= vertexCount) {
                    continue;
                }
                const int32_t sa = smoothSlot[static_cast<size_t>(a)];
                const int32_t sb = smoothSlot[static_cast<size_t>(b)];
                const int32_t sc = smoothSlot[static_cast<size_t>(c)];
                if (sa >= 0) {
                    smoothAccum[static_cast<size_t>(sa)].addNeighbor(b, origPos);
                    smoothAccum[static_cast<size_t>(sa)].addNeighbor(c, origPos);
                }
                if (sb >= 0) {
                    smoothAccum[static_cast<size_t>(sb)].addNeighbor(a, origPos);
                    smoothAccum[static_cast<size_t>(sb)].addNeighbor(c, origPos);
                }
                if (sc >= 0) {
                    smoothAccum[static_cast<size_t>(sc)].addNeighbor(a, origPos);
                    smoothAccum[static_cast<size_t>(sc)].addNeighbor(b, origPos);
                }
            }
        }
    }

    int32_t affected = 0;
    const float baseStep = 0.08f * safeRadius;

    for (int32_t v = 0; v < vertexCount; ++v) {
        const size_t v3 = static_cast<size_t>(v) * 3u;
        const float vx = origPos[v3];
        const float vy = origPos[v3 + 1];
        const float vz = origPos[v3 + 2];
        const Vec3f vNorm = normalizeSafe(origNorm[v3], origNorm[v3 + 1], origNorm[v3 + 2], {0.0f, 1.0f, 0.0f});

        float accDx = 0.0f;
        float accDy = 0.0f;
        float accDz = 0.0f;
        int32_t hits = 0;

        for (int d = 0; d < dabCount; ++d) {
            const float ex = vx - dabs[d].center.x;
            const float ey = vy - dabs[d].center.y;
            const float ez = vz - dabs[d].center.z;
            const float distSq = ex * ex + ey * ey + ez * ez;
            if (distSq >= radiusSq) continue;

            const float w = smoothstepFalloff(distSq, radiusSq) * safeStrength;
            if (w <= 1e-6f) continue;

            float ox = 0.0f;
            float oy = 0.0f;
            float oz = 0.0f;

            switch (brush) {
                case BrushKind::kDraw: {
                    const float disp = baseStep * w * sign;
                    ox = avgNorm[d].x * disp;
                    oy = avgNorm[d].y * disp;
                    oz = avgNorm[d].z * disp;
                    break;
                }
                case BrushKind::kClay: {
                    const float planeOffset = baseStep * sign;
                    const float targetX = avgPos[d].x + avgNorm[d].x * planeOffset;
                    const float targetY = avgPos[d].y + avgNorm[d].y * planeOffset;
                    const float targetZ = avgPos[d].z + avgNorm[d].z * planeOffset;
                    const float distToPlane = (vx - targetX) * avgNorm[d].x +
                                              (vy - targetY) * avgNorm[d].y +
                                              (vz - targetZ) * avgNorm[d].z;
                    // Pull vertices smoothly toward the elevated/recessed clay strip plane
                    const float move = -distToPlane * std::clamp(w * 0.85f, 0.0f, 1.0f) + avgNorm[d].x * 0.0f;
                    const float bias = baseStep * 0.35f * w * sign;
                    ox = avgNorm[d].x * (move + bias);
                    oy = avgNorm[d].y * (move + bias);
                    oz = avgNorm[d].z * (move + bias);
                    break;
                }
                case BrushKind::kGrab: {
                    ox = dabs[d].delta.x * w;
                    oy = dabs[d].delta.y * w;
                    oz = dabs[d].delta.z * w;
                    break;
                }
                case BrushKind::kInflate: {
                    const float disp = baseStep * w * sign;
                    ox = vNorm.x * disp;
                    oy = vNorm.y * disp;
                    oz = vNorm.z * disp;
                    break;
                }
                case BrushKind::kSmooth: {
                    if (!smoothSlot.empty()) {
                        const int32_t slot = smoothSlot[static_cast<size_t>(v)];
                        if (slot >= 0) {
                            const SmoothAccum& sa = smoothAccum[static_cast<size_t>(slot)];
                            if (sa.count > 0) {
                                const float inv = 1.0f / static_cast<float>(sa.count);
                                const float smW = std::clamp(w * 0.65f, 0.0f, 0.9f);
                                ox = (sa.sx * inv - vx) * smW;
                                oy = (sa.sy * inv - vy) * smW;
                                oz = (sa.sz * inv - vz) * smW;
                            }
                        }
                    }
                    break;
                }
                case BrushKind::kPinch: {
                    const float pull = std::clamp(w * 0.40f, 0.0f, 0.75f) * sign;
                    ox = (dabs[d].center.x - vx) * pull;
                    oy = (dabs[d].center.y - vy) * pull;
                    oz = (dabs[d].center.z - vz) * pull;
                    break;
                }
                case BrushKind::kCrease: {
                    const float t = 1.0f - (distSq / radiusSq);
                    const float sharpW = t * t * t * safeStrength;
                    const float pinchPull = std::clamp(sharpW * 0.42f, 0.0f, 0.72f);
                    const float carve = -baseStep * 1.15f * sharpW * sign;
                    ox = (dabs[d].center.x - vx) * pinchPull + avgNorm[d].x * carve;
                    oy = (dabs[d].center.y - vy) * pinchPull + avgNorm[d].y * carve;
                    oz = (dabs[d].center.z - vz) * pinchPull + avgNorm[d].z * carve;
                    break;
                }
                case BrushKind::kFlatten: {
                    const float distToPlane = (vx - avgPos[d].x) * avgNorm[d].x +
                                              (vy - avgPos[d].y) * avgNorm[d].y +
                                              (vz - avgPos[d].z) * avgNorm[d].z;
                    const float flatW = std::clamp(w * 0.85f, 0.0f, 0.95f);
                    const float proj = -distToPlane * flatW;
                    ox = avgNorm[d].x * proj;
                    oy = avgNorm[d].y * proj;
                    oz = avgNorm[d].z * proj;
                    break;
                }
            }

            if (isFiniteVec3(ox, oy, oz)) {
                accDx += ox;
                accDy += oy;
                accDz += oz;
                ++hits;
            }
        }

        if (hits > 0) {
            const float scale = (hits > 1) ? (1.0f / static_cast<float>(hits)) : 1.0f;
            const float nx = vx + accDx * scale;
            const float ny = vy + accDy * scale;
            const float nz = vz + accDz * scale;
            if (isFiniteVec3(nx, ny, nz)) {
                positions[v3] = nx;
                positions[v3 + 1] = ny;
                positions[v3 + 2] = nz;
                globalTouched[static_cast<size_t>(v)] = 1u;
                ++affected;
            }
        }
    }

    return affected;
}

} // namespace

int32_t applySculptStroke(
    float* positions,
    float* normals,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount,
    int32_t brushId,
    float cx, float cy, float cz,
    float dx, float dy, float dz,
    float radius,
    float strength,
    bool subtract,
    bool mirrorX,
    bool mirrorY,
    bool mirrorZ
) {
    if (positions == nullptr || normals == nullptr || vertexCount <= 0 || vertexCount > kMaxSculptVertices) {
        return 0;
    }
    const int32_t clampedBrush = std::clamp(brushId, 0, 7);
    const BrushKind brush = static_cast<BrushKind>(clampedBrush);
    const size_t floatCount = static_cast<size_t>(vertexCount) * 3u;

    std::vector<float> origPos(positions, positions + floatCount);
    std::vector<float> origNorm(normals, normals + floatCount);
    std::vector<uint8_t> touched(static_cast<size_t>(vertexCount), 0u);

    const int32_t affected = applyDabInternal(
        positions, origPos.data(), origNorm.data(), vertexCount,
        indices, indexCount, brush,
        cx, cy, cz, dx, dy, dz,
        radius, strength, subtract, mirrorX, mirrorY, mirrorZ,
        touched.data()
    );

    if (affected > 0) {
        recomputeLocalNormals(positions, normals, vertexCount, indices, indexCount, touched.data());
    }
    return affected;
}

int32_t applySculptPath(
    float* positions,
    float* normals,
    int32_t vertexCount,
    const int32_t* indices,
    int32_t indexCount,
    int32_t brushId,
    const float* pointsXyz,
    int32_t pointCount,
    float radius,
    float strength,
    bool subtract,
    bool mirrorX,
    bool mirrorY,
    bool mirrorZ,
    int32_t steps
) {
    if (positions == nullptr || normals == nullptr || pointsXyz == nullptr ||
        vertexCount <= 0 || vertexCount > kMaxSculptVertices || pointCount <= 0) {
        return 0;
    }
    const int32_t clampedBrush = std::clamp(brushId, 0, 7);
    const BrushKind brush = static_cast<BrushKind>(clampedBrush);
    const int32_t safeSteps = std::clamp(steps, 1, 128);
    const size_t floatCount = static_cast<size_t>(vertexCount) * 3u;

    std::vector<float> origPos(floatCount);
    std::vector<float> origNorm(floatCount);
    std::vector<uint8_t> allTouched(static_cast<size_t>(vertexCount), 0u);
    std::vector<uint8_t> stepTouched(static_cast<size_t>(vertexCount), 0u);

    // Precompute cumulative arc length along waypoints for evenly spaced dabs
    std::vector<float> cumLen(static_cast<size_t>(pointCount), 0.0f);
    for (int32_t i = 1; i < pointCount; ++i) {
        const size_t p0 = static_cast<size_t>(i - 1) * 3u;
        const size_t p1 = static_cast<size_t>(i) * 3u;
        const float ex = pointsXyz[p1] - pointsXyz[p0];
        const float ey = pointsXyz[p1 + 1] - pointsXyz[p0 + 1];
        const float ez = pointsXyz[p1 + 2] - pointsXyz[p0 + 2];
        cumLen[static_cast<size_t>(i)] = cumLen[static_cast<size_t>(i - 1)] + std::sqrt(ex * ex + ey * ey + ez * ez);
    }
    const float totalLen = cumLen.back();
    const int32_t actualSteps = (pointCount == 1 || totalLen <= 1e-6f) ? 1 : safeSteps;

    float prevX = pointsXyz[0];
    float prevY = pointsXyz[1];
    float prevZ = pointsXyz[2];

    for (int32_t s = 0; s < actualSteps; ++s) {
        const float tNorm = (actualSteps <= 1) ? 0.0f : (static_cast<float>(s) / static_cast<float>(actualSteps - 1));
        const float targetDist = tNorm * totalLen;
        float cx = pointsXyz[0];
        float cy = pointsXyz[1];
        float cz = pointsXyz[2];

        if (pointCount > 1 && totalLen > 1e-6f) {
            int32_t seg = 0;
            while (seg + 1 < pointCount - 1 && cumLen[static_cast<size_t>(seg + 1)] < targetDist) {
                ++seg;
            }
            const float d0 = cumLen[static_cast<size_t>(seg)];
            const float d1 = cumLen[static_cast<size_t>(seg + 1)];
            const float denom = std::max(1e-6f, d1 - d0);
            const float u = std::clamp((targetDist - d0) / denom, 0.0f, 1.0f);
            const size_t i0 = static_cast<size_t>(seg) * 3u;
            const size_t i1 = static_cast<size_t>(seg + 1) * 3u;
            cx = pointsXyz[i0] + (pointsXyz[i1] - pointsXyz[i0]) * u;
            cy = pointsXyz[i0 + 1] + (pointsXyz[i1 + 1] - pointsXyz[i0 + 1]) * u;
            cz = pointsXyz[i0 + 2] + (pointsXyz[i1 + 2] - pointsXyz[i0 + 2]) * u;
        }

        const float dx = cx - prevX;
        const float dy = cy - prevY;
        const float dz = cz - prevZ;
        prevX = cx;
        prevY = cy;
        prevZ = cz;

        std::copy(positions, positions + floatCount, origPos.begin());
        std::copy(normals, normals + floatCount, origNorm.begin());
        std::fill(stepTouched.begin(), stepTouched.end(), 0u);

        const int32_t stepAff = applyDabInternal(
            positions, origPos.data(), origNorm.data(), vertexCount,
            indices, indexCount, brush,
            cx, cy, cz, dx, dy, dz,
            radius, strength, subtract, mirrorX, mirrorY, mirrorZ,
            stepTouched.data()
        );

        if (stepAff > 0) {
            for (int32_t v = 0; v < vertexCount; ++v) {
                if (stepTouched[static_cast<size_t>(v)]) {
                    allTouched[static_cast<size_t>(v)] = 1u;
                }
            }
            recomputeLocalNormals(positions, normals, vertexCount, indices, indexCount, stepTouched.data());
        }
    }

    int32_t totalAffected = 0;
    for (uint8_t flag : allTouched) {
        if (flag != 0u) ++totalAffected;
    }
    return totalAffected;
}

} // namespace draftrig::sculpt

extern "C" {

JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeSculptBridge_nativeApplySculptStroke(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray positionsArr,
    jfloatArray normalsArr,
    jintArray indicesArr,
    jint brushId,
    jfloat cx, jfloat cy, jfloat cz,
    jfloat dx, jfloat dy, jfloat dz,
    jfloat radius,
    jfloat strength,
    jboolean subtract,
    jboolean mirrorX,
    jboolean mirrorY,
    jboolean mirrorZ
) {
    if (positionsArr == nullptr || normalsArr == nullptr) return 0;
    const jsize posLen = env->GetArrayLength(positionsArr);
    const jsize normLen = env->GetArrayLength(normalsArr);
    if (posLen < 3 || normLen < posLen) return 0;
    const int32_t vertexCount = static_cast<int32_t>(posLen / 3);
    const jsize idxLen = (indicesArr != nullptr) ? env->GetArrayLength(indicesArr) : 0;

    jfloat* pos = env->GetFloatArrayElements(positionsArr, nullptr);
    jfloat* norm = env->GetFloatArrayElements(normalsArr, nullptr);
    jint* idx = (indicesArr != nullptr && idxLen > 0) ? env->GetIntArrayElements(indicesArr, nullptr) : nullptr;
    if (pos == nullptr || norm == nullptr) {
        if (pos != nullptr) env->ReleaseFloatArrayElements(positionsArr, pos, JNI_ABORT);
        if (norm != nullptr) env->ReleaseFloatArrayElements(normalsArr, norm, JNI_ABORT);
        if (idx != nullptr) env->ReleaseIntArrayElements(indicesArr, idx, JNI_ABORT);
        return 0;
    }

    const int32_t affected = draftrig::sculpt::applySculptStroke(
        pos, norm, vertexCount,
        reinterpret_cast<const int32_t*>(idx), static_cast<int32_t>(idxLen),
        static_cast<int32_t>(brushId),
        cx, cy, cz, dx, dy, dz,
        radius, strength,
        subtract == JNI_TRUE,
        mirrorX == JNI_TRUE,
        mirrorY == JNI_TRUE,
        mirrorZ == JNI_TRUE
    );

    if (idx != nullptr) env->ReleaseIntArrayElements(indicesArr, idx, JNI_ABORT);
    const jint mode = (affected > 0) ? 0 : JNI_ABORT;
    env->ReleaseFloatArrayElements(positionsArr, pos, mode);
    env->ReleaseFloatArrayElements(normalsArr, norm, mode);
    return static_cast<jint>(affected);
}

JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeSculptBridge_nativeApplySculptPath(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray positionsArr,
    jfloatArray normalsArr,
    jintArray indicesArr,
    jint brushId,
    jfloatArray pointsXyzArr,
    jint pointCount,
    jfloat radius,
    jfloat strength,
    jboolean subtract,
    jboolean mirrorX,
    jboolean mirrorY,
    jboolean mirrorZ,
    jint steps
) {
    if (positionsArr == nullptr || normalsArr == nullptr || pointsXyzArr == nullptr) return 0;
    const jsize posLen = env->GetArrayLength(positionsArr);
    const jsize normLen = env->GetArrayLength(normalsArr);
    const jsize ptsLen = env->GetArrayLength(pointsXyzArr);
    if (posLen < 3 || normLen < posLen || pointCount <= 0 || ptsLen < pointCount * 3) return 0;
    const int32_t vertexCount = static_cast<int32_t>(posLen / 3);
    const jsize idxLen = (indicesArr != nullptr) ? env->GetArrayLength(indicesArr) : 0;

    jfloat* pos = env->GetFloatArrayElements(positionsArr, nullptr);
    jfloat* norm = env->GetFloatArrayElements(normalsArr, nullptr);
    jint* idx = (indicesArr != nullptr && idxLen > 0) ? env->GetIntArrayElements(indicesArr, nullptr) : nullptr;
    jfloat* pts = env->GetFloatArrayElements(pointsXyzArr, nullptr);
    if (pos == nullptr || norm == nullptr || pts == nullptr) {
        if (pos != nullptr) env->ReleaseFloatArrayElements(positionsArr, pos, JNI_ABORT);
        if (norm != nullptr) env->ReleaseFloatArrayElements(normalsArr, norm, JNI_ABORT);
        if (idx != nullptr) env->ReleaseIntArrayElements(indicesArr, idx, JNI_ABORT);
        if (pts != nullptr) env->ReleaseFloatArrayElements(pointsXyzArr, pts, JNI_ABORT);
        return 0;
    }

    const int32_t affected = draftrig::sculpt::applySculptPath(
        pos, norm, vertexCount,
        reinterpret_cast<const int32_t*>(idx), static_cast<int32_t>(idxLen),
        static_cast<int32_t>(brushId),
        pts, static_cast<int32_t>(pointCount),
        radius, strength,
        subtract == JNI_TRUE,
        mirrorX == JNI_TRUE,
        mirrorY == JNI_TRUE,
        mirrorZ == JNI_TRUE,
        static_cast<int32_t>(steps)
    );

    env->ReleaseFloatArrayElements(pointsXyzArr, pts, JNI_ABORT);
    if (idx != nullptr) env->ReleaseIntArrayElements(indicesArr, idx, JNI_ABORT);
    const jint mode = (affected > 0) ? 0 : JNI_ABORT;
    env->ReleaseFloatArrayElements(positionsArr, pos, mode);
    env->ReleaseFloatArrayElements(normalsArr, norm, mode);
    return static_cast<jint>(affected);
}

} // extern "C"
