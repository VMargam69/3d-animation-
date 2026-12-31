#include "sculpt_field_sdf.h"

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <vector>

namespace draftrig::sdf {

namespace {

struct Vec3 {
    float x;
    float y;
    float z;
};

inline Vec3 add(const Vec3& u, const Vec3& v) { return {u.x + v.x, u.y + v.y, u.z + v.z}; }
inline Vec3 sub(const Vec3& u, const Vec3& v) { return {u.x - v.x, u.y - v.y, u.z - v.z}; }
inline Vec3 mul(const Vec3& u, float s) { return {u.x * s, u.y * s, u.z * s}; }
inline float dot(const Vec3& u, const Vec3& v) { return u.x * v.x + u.y * v.y + u.z * v.z; }
inline float lengthSq(const Vec3& u) { return dot(u, u); }
inline float length(const Vec3& u) { return std::sqrt(std::max(0.0f, lengthSq(u))); }

inline Vec3 normalizeSafe(const Vec3& u) {
    const float len = length(u);
    if (!std::isfinite(len) || len < 1e-8f) {
        return {0.0f, 1.0f, 0.0f};
    }
    const float inv = 1.0f / len;
    return {u.x * inv, u.y * inv, u.z * inv};
}

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float finiteOr(float v, float fallback) {
    return std::isfinite(v) ? v : fallback;
}

inline float hash3(int32_t x, int32_t y, int32_t z) {
    uint32_t n = static_cast<uint32_t>(x) * 374761393u +
                 static_cast<uint32_t>(y) * 668265263u +
                 static_cast<uint32_t>(z) * 2147483647u;
    n = (n ^ (n >> 13u)) * 1274126177u;
    n = n ^ (n >> 16u);
    return static_cast<float>(n & 0x00FFFFFFu) * (1.0f / 16777215.0f);
}

inline float fade(float t) {
    return t * t * (3.0f - 2.0f * t);
}

inline float valueNoise3D(float x, float y, float z) {
    const int32_t ix = static_cast<int32_t>(std::floor(x));
    const int32_t iy = static_cast<int32_t>(std::floor(y));
    const int32_t iz = static_cast<int32_t>(std::floor(z));
    const float fx = fade(x - static_cast<float>(ix));
    const float fy = fade(y - static_cast<float>(iy));
    const float fz = fade(z - static_cast<float>(iz));

    const float c000 = hash3(ix, iy, iz);
    const float c100 = hash3(ix + 1, iy, iz);
    const float c010 = hash3(ix, iy + 1, iz);
    const float c110 = hash3(ix + 1, iy + 1, iz);
    const float c001 = hash3(ix, iy, iz + 1);
    const float c101 = hash3(ix + 1, iy, iz + 1);
    const float c011 = hash3(ix, iy + 1, iz + 1);
    const float c111 = hash3(ix + 1, iy + 1, iz + 1);

    const float x00 = c000 + (c100 - c000) * fx;
    const float x10 = c010 + (c110 - c010) * fx;
    const float x01 = c001 + (c101 - c001) * fx;
    const float x11 = c011 + (c111 - c011) * fx;

    const float y0 = x00 + (x10 - x00) * fy;
    const float y1 = x01 + (x11 - x01) * fy;
    return (y0 + (y1 - y0) * fz) * 2.0f - 1.0f;
}

inline float fbm3D(const Vec3& p, float freq) {
    float amp = 0.5f;
    float f = freq;
    float sum = 0.0f;
    float norm = 0.0f;
    for (int32_t o = 0; o < 3; ++o) {
        sum += valueNoise3D(p.x * f, p.y * f, p.z * f) * amp;
        norm += amp;
        f *= 2.03f;
        amp *= 0.5f;
    }
    return norm > 0.0f ? (sum / norm) : 0.0f;
}

inline float sminPoly(float d1, float d2, float k) {
    if (k <= 1e-6f) {
        return std::min(d1, d2);
    }
    const float h = std::max(k - std::fabs(d1 - d2), 0.0f) / k;
    return std::min(d1, d2) - h * h * k * 0.25f;
}

inline float evalPrimitive(const SdfOp& op, const Vec3& pRaw) {
    const Vec3 p = op.mirrorX != 0 ? Vec3{std::fabs(pRaw.x), pRaw.y, pRaw.z} : pRaw;
    const Vec3 p0{op.px, op.py, op.pz};

    switch (op.kind) {
        case 0: { // SPHERE
            const float r = std::max(op.a, 1e-4f);
            return length(sub(p, p0)) - r;
        }
        case 1: { // ELLIPSOID
            const Vec3 q = sub(p, p0);
            const float rx = std::max(op.a, 1e-4f);
            const float ry = std::max(op.b, 1e-4f);
            const float rz = std::max(op.c, 1e-4f);
            const float qx0 = q.x / rx;
            const float qy0 = q.y / ry;
            const float qz0 = q.z / rz;
            const float k0 = std::sqrt(qx0 * qx0 + qy0 * qy0 + qz0 * qz0);
            const float qx1 = q.x / (rx * rx);
            const float qy1 = q.y / (ry * ry);
            const float qz1 = q.z / (rz * rz);
            const float k1 = std::sqrt(qx1 * qx1 + qy1 * qy1 + qz1 * qz1);
            if (k1 < 1e-8f) {
                return -std::min(rx, std::min(ry, rz));
            }
            return k0 * (k0 - 1.0f) / k1;
        }
        case 2: { // CAPSULE
            const Vec3 p1{op.a, op.b, op.c};
            const float r = std::max(op.d, 1e-4f);
            const Vec3 pa = sub(p, p0);
            const Vec3 ba = sub(p1, p0);
            const float denom = dot(ba, ba);
            if (denom < 1e-8f) {
                return length(pa) - r;
            }
            const float h = clampf(dot(pa, ba) / denom, 0.0f, 1.0f);
            return length(sub(pa, mul(ba, h))) - r;
        }
        case 3: { // ROUND_CONE
            const Vec3 p1{op.a, op.b, op.c};
            const float r1 = std::max(op.d, 1e-4f);
            const float r2 = std::max(op.e, 1e-4f);
            const Vec3 ba = sub(p1, p0);
            const float l2 = dot(ba, ba);
            if (l2 < 1e-8f) {
                return length(sub(p, p0)) - std::max(r1, r2);
            }
            const float rr = r1 - r2;
            const float a2 = l2 - rr * rr;
            if (a2 <= 1e-8f) {
                return std::min(length(sub(p, p0)) - r1, length(sub(p, p1)) - r2);
            }
            const float il2 = 1.0f / l2;
            const Vec3 pa = sub(p, p0);
            const float y = dot(pa, ba);
            const float z = y - l2;
            const Vec3 xv = sub(mul(pa, l2), mul(ba, y));
            const float x2 = dot(xv, xv);
            const float y2 = y * y * l2;
            const float z2 = z * z * l2;
            const float srr = rr < 0.0f ? -1.0f : 1.0f;
            const float sz = z < 0.0f ? -1.0f : 1.0f;
            const float sy = y < 0.0f ? -1.0f : 1.0f;
            const float k = srr * rr * rr * x2;
            if (sz * a2 * z2 > k) {
                return std::sqrt(std::max(0.0f, x2 + z2)) * il2 - r2;
            }
            if (sy * a2 * y2 < k) {
                return std::sqrt(std::max(0.0f, x2 + y2)) * il2 - r1;
            }
            return (std::sqrt(std::max(0.0f, x2 * a2 * il2)) + y * rr) * il2 - r1;
        }
        case 4: { // ROUND_BOX
            const Vec3 qRaw = sub(p, p0);
            const float ha = std::max(op.a, 1e-4f);
            const float hb = std::max(op.b, 1e-4f);
            const float hc = std::max(op.c, 1e-4f);
            const float minHalf = std::min(ha, std::min(hb, hc));
            const float r = clampf(op.d, 0.0f, minHalf * 0.99f);
            const float qx = std::fabs(qRaw.x) - (ha - r);
            const float qy = std::fabs(qRaw.y) - (hb - r);
            const float qz = std::fabs(qRaw.z) - (hc - r);
            const float ox = std::max(qx, 0.0f);
            const float oy = std::max(qy, 0.0f);
            const float oz = std::max(qz, 0.0f);
            const float outDist = std::sqrt(ox * ox + oy * oy + oz * oz);
            const float inDist = std::min(std::max(qx, std::max(qy, qz)), 0.0f);
            return outDist + inDist - r;
        }
        case 5: { // TORUS (Y-axis oriented)
            const Vec3 q = sub(p, p0);
            const float major = std::max(op.a, 1e-4f);
            const float minor = std::max(op.b, 1e-4f);
            const float rxz = std::sqrt(q.x * q.x + q.z * q.z) - major;
            return std::sqrt(rxz * rxz + q.y * q.y) - minor;
        }
        case 6: { // CONE (base center at p0, height a, bottom r1=b, top r2=c)
            const float h = std::max(op.a, 1e-4f);
            const float halfH = h * 0.5f;
            const float r1 = std::max(op.b, 1e-4f);
            const float r2 = std::max(op.c, 0.0f);
            const float lx = p.x - p0.x;
            const float ly = p.y - (p0.y + halfH);
            const float lz = p.z - p0.z;
            const float qx = std::sqrt(lx * lx + lz * lz);
            const float qy = ly;
            const float k1x = r2;
            const float k1y = halfH;
            const float k2x = r2 - r1;
            const float k2y = 2.0f * halfH;
            const float cax = qx - std::min(qx, (qy < 0.0f) ? r1 : r2);
            const float cay = std::fabs(qy) - halfH;
            const float k2Len2 = std::max(k2x * k2x + k2y * k2y, 1e-8f);
            const float t = clampf(((k1x - qx) * k2x + (k1y - qy) * k2y) / k2Len2, 0.0f, 1.0f);
            const float cbx = qx - k1x + k2x * t;
            const float cby = qy - k1y + k2y * t;
            const float s = (cbx < 0.0f && cay < 0.0f) ? -1.0f : 1.0f;
            return s * std::sqrt(std::min(cax * cax + cay * cay, cbx * cbx + cby * cby));
        }
        default: {
            const float r = std::max(op.a, 1e-4f);
            return length(sub(p, p0)) - r;
        }
    }
}

inline float evalField(
    const std::vector<SdfOp>& ops,
    const Vec3& p,
    float defaultSmoothK,
    float noiseAmp,
    float noiseFreq
) {
    float acc = 1e6f;
    for (size_t i = 0; i < ops.size(); ++i) {
        const SdfOp& op = ops[i];
        const float d = evalPrimitive(op, p);
        const float k = op.k >= 0.0f ? op.k : defaultSmoothK;
        if (i == 0) {
            if (op.combine == 1) {
                acc = -d;
            } else {
                acc = d;
            }
            continue;
        }
        switch (op.combine) {
            case 0: // SMOOTH_UNION
                acc = sminPoly(acc, d, k);
                break;
            case 1: // SMOOTH_SUBTRACT
                acc = -sminPoly(-acc, d, k);
                break;
            case 2: // SMOOTH_INTERSECT
                acc = -sminPoly(-acc, -d, k);
                break;
            case 3: // HARD_UNION
                acc = std::min(acc, d);
                break;
            default:
                acc = sminPoly(acc, d, k);
                break;
        }
    }
    if (std::fabs(noiseAmp) > 1e-6f && noiseFreq > 1e-6f) {
        acc += fbm3D(p, noiseFreq) * noiseAmp;
    }
    return std::isfinite(acc) ? acc : 1e6f;
}

inline Vec3 calcNormalTet(
    const std::vector<SdfOp>& ops,
    const Vec3& p,
    float eps,
    float defaultSmoothK,
    float noiseAmp,
    float noiseFreq
) {
    const float h = std::max(eps, 1e-4f);
    const float d0 = evalField(ops, {p.x + h, p.y - h, p.z - h}, defaultSmoothK, noiseAmp, noiseFreq);
    const float d1 = evalField(ops, {p.x - h, p.y - h, p.z + h}, defaultSmoothK, noiseAmp, noiseFreq);
    const float d2 = evalField(ops, {p.x - h, p.y + h, p.z - h}, defaultSmoothK, noiseAmp, noiseFreq);
    const float d3 = evalField(ops, {p.x + h, p.y + h, p.z + h}, defaultSmoothK, noiseAmp, noiseFreq);
    return normalizeSafe({
        d0 - d1 - d2 + d3,
        -d0 - d1 + d2 + d3,
        -d0 + d1 - d2 + d3
    });
}

inline void expandBounds(Vec3& bmin, Vec3& bmax, float x, float y, float z) {
    bmin.x = std::min(bmin.x, x);
    bmin.y = std::min(bmin.y, y);
    bmin.z = std::min(bmin.z, z);
    bmax.x = std::max(bmax.x, x);
    bmax.y = std::max(bmax.y, y);
    bmax.z = std::max(bmax.z, z);
}

inline void expandOpBounds(const SdfOp& op, Vec3& bmin, Vec3& bmax, bool mirrorPass) {
    const float px = mirrorPass ? -op.px : op.px;
    const float py = op.py;
    const float pz = op.pz;
    switch (op.kind) {
        case 0: {
            const float r = std::max(op.a, 1e-4f);
            expandBounds(bmin, bmax, px - r, py - r, pz - r);
            expandBounds(bmin, bmax, px + r, py + r, pz + r);
            break;
        }
        case 1: {
            const float rx = std::max(op.a, 1e-4f);
            const float ry = std::max(op.b, 1e-4f);
            const float rz = std::max(op.c, 1e-4f);
            expandBounds(bmin, bmax, px - rx, py - ry, pz - rz);
            expandBounds(bmin, bmax, px + rx, py + ry, pz + rz);
            break;
        }
        case 2: {
            const float p1x = mirrorPass ? -op.a : op.a;
            const float r = std::max(op.d, 1e-4f);
            expandBounds(bmin, bmax, std::min(px, p1x) - r, std::min(py, op.b) - r, std::min(pz, op.c) - r);
            expandBounds(bmin, bmax, std::max(px, p1x) + r, std::max(py, op.b) + r, std::max(pz, op.c) + r);
            break;
        }
        case 3: {
            const float p1x = mirrorPass ? -op.a : op.a;
            const float r = std::max(std::max(op.d, op.e), 1e-4f);
            expandBounds(bmin, bmax, std::min(px, p1x) - r, std::min(py, op.b) - r, std::min(pz, op.c) - r);
            expandBounds(bmin, bmax, std::max(px, p1x) + r, std::max(py, op.b) + r, std::max(pz, op.c) + r);
            break;
        }
        case 4: {
            const float hx = std::max(op.a, 1e-4f);
            const float hy = std::max(op.b, 1e-4f);
            const float hz = std::max(op.c, 1e-4f);
            expandBounds(bmin, bmax, px - hx, py - hy, pz - hz);
            expandBounds(bmin, bmax, px + hx, py + hy, pz + hz);
            break;
        }
        case 5: {
            const float rr = std::max(op.a, 1e-4f) + std::max(op.b, 1e-4f);
            const float ry = std::max(op.b, 1e-4f);
            expandBounds(bmin, bmax, px - rr, py - ry, pz - rr);
            expandBounds(bmin, bmax, px + rr, py + ry, pz + rr);
            break;
        }
        case 6: {
            const float h = std::max(op.a, 1e-4f);
            const float r = std::max(std::max(op.b, op.c), 1e-4f);
            expandBounds(bmin, bmax, px - r, py, pz - r);
            expandBounds(bmin, bmax, px + r, py + h, pz + r);
            break;
        }
        default: {
            const float r = std::max(op.a, 1e-4f);
            expandBounds(bmin, bmax, px - r, py - r, pz - r);
            expandBounds(bmin, bmax, px + r, py + r, pz + r);
            break;
        }
    }
}

std::vector<float> buildAxisCoords(
    float dMin,
    float dMax,
    int32_t res,
    bool useRoi,
    float rMin,
    float rMax
) {
    std::vector<float> coords(static_cast<size_t>(res) + 1);
    const float span = std::max(dMax - dMin, 1e-4f);
    if (!useRoi || !(rMax > rMin)) {
        for (int32_t i = 0; i <= res; ++i) {
            coords[static_cast<size_t>(i)] = dMin + (static_cast<float>(i) / static_cast<float>(res)) * span;
        }
        return coords;
    }

    const float a = clampf((rMin - dMin) / span, 0.0f, 1.0f);
    const float b = clampf((rMax - dMin) / span, 0.0f, 1.0f);
    const float w = b - a;
    if (w <= 0.02f || w >= 0.98f) {
        for (int32_t i = 0; i <= res; ++i) {
            coords[static_cast<size_t>(i)] = dMin + (static_cast<float>(i) / static_cast<float>(res)) * span;
        }
        return coords;
    }

    // Smooth C1 monotonic density warp concentrating ~2x samples inside [rMin, rMax]
    constexpr int32_t kSamples = 128;
    const float s = std::max(0.02f, 0.08f * w);
    constexpr float kBoost = 1.0f;
    std::vector<float> cdf(static_cast<size_t>(kSamples) + 1, 0.0f);
    auto rho = [&](float t) -> float {
        return 1.0f + kBoost * 0.5f * (std::tanh((t - a) / s) - std::tanh((t - b) / s));
    };
    float prevRho = rho(0.0f);
    for (int32_t j = 1; j <= kSamples; ++j) {
        const float t = static_cast<float>(j) / static_cast<float>(kSamples);
        const float curRho = rho(t);
        cdf[static_cast<size_t>(j)] = cdf[static_cast<size_t>(j - 1)] + 0.5f * (prevRho + curRho);
        prevRho = curRho;
    }
    const float total = cdf.back();
    if (total <= 1e-6f || !std::isfinite(total)) {
        for (int32_t i = 0; i <= res; ++i) {
            coords[static_cast<size_t>(i)] = dMin + (static_cast<float>(i) / static_cast<float>(res)) * span;
        }
        return coords;
    }
    for (int32_t j = 0; j <= kSamples; ++j) {
        cdf[static_cast<size_t>(j)] /= total;
    }

    coords[0] = dMin;
    coords[static_cast<size_t>(res)] = dMax;
    int32_t cursor = 0;
    for (int32_t i = 1; i < res; ++i) {
        const float u = static_cast<float>(i) / static_cast<float>(res);
        while (cursor < kSamples - 1 && cdf[static_cast<size_t>(cursor + 1)] < u) {
            ++cursor;
        }
        const float c0 = cdf[static_cast<size_t>(cursor)];
        const float c1 = cdf[static_cast<size_t>(cursor + 1)];
        const float frac = (c1 > c0 + 1e-8f) ? clampf((u - c0) / (c1 - c0), 0.0f, 1.0f) : 0.0f;
        const float t = (static_cast<float>(cursor) + frac) / static_cast<float>(kSamples);
        coords[static_cast<size_t>(i)] = dMin + t * span;
    }
    return coords;
}

bool solveSymmetric3x3(const float m[6], const float rhs[3], float outDx[3]) {
    // m stores [m00, m01, m02, m11, m12, m22]
    const float a00 = m[0], a01 = m[1], a02 = m[2];
    const float a11 = m[3], a12 = m[4], a22 = m[5];

    const float c00 = a11 * a22 - a12 * a12;
    const float c01 = a02 * a12 - a01 * a22;
    const float c02 = a01 * a12 - a02 * a11;
    const float c11 = a00 * a22 - a02 * a02;
    const float c12 = a01 * a02 - a00 * a12;
    const float c22 = a00 * a11 - a01 * a01;

    const float det = a00 * c00 + a01 * c01 + a02 * c02;
    if (!std::isfinite(det) || std::fabs(det) < 1e-8f) {
        outDx[0] = 0.0f;
        outDx[1] = 0.0f;
        outDx[2] = 0.0f;
        return false;
    }
    const float invDet = 1.0f / det;
    const float x = (c00 * rhs[0] + c01 * rhs[1] + c02 * rhs[2]) * invDet;
    const float y = (c01 * rhs[0] + c11 * rhs[1] + c12 * rhs[2]) * invDet;
    const float z = (c02 * rhs[0] + c12 * rhs[1] + c22 * rhs[2]) * invDet;
    if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(z)) {
        outDx[0] = 0.0f;
        outDx[1] = 0.0f;
        outDx[2] = 0.0f;
        return false;
    }
    outDx[0] = x;
    outDx[1] = y;
    outDx[2] = z;
    return true;
}

inline void emitQuad(
    int32_t q0, int32_t q1, int32_t q2, int32_t q3,
    const std::vector<float>& vertices,
    std::vector<int32_t>& indices
) {
    if (q0 < 0 || q1 < 0 || q2 < 0 || q3 < 0) return;
    if (static_cast<int32_t>(indices.size() / 3) + 2 > kMaxOutputTriangles) return;
    auto distSq = [&](int32_t ia, int32_t ib) -> float {
        const float dx = vertices[static_cast<size_t>(ia) * 3] - vertices[static_cast<size_t>(ib) * 3];
        const float dy = vertices[static_cast<size_t>(ia) * 3 + 1] - vertices[static_cast<size_t>(ib) * 3 + 1];
        const float dz = vertices[static_cast<size_t>(ia) * 3 + 2] - vertices[static_cast<size_t>(ib) * 3 + 2];
        return dx * dx + dy * dy + dz * dz;
    };
    if (distSq(q0, q2) <= distSq(q1, q3)) {
        indices.push_back(q0); indices.push_back(q1); indices.push_back(q2);
        indices.push_back(q0); indices.push_back(q2); indices.push_back(q3);
    } else {
        indices.push_back(q0); indices.push_back(q1); indices.push_back(q3);
        indices.push_back(q1); indices.push_back(q2); indices.push_back(q3);
    }
}

} // namespace

SdfMeshOutput extractSdfMesh(
    const std::vector<SdfOp>& ops,
    int32_t resolution,
    float defaultSmoothK,
    float noiseAmp,
    float noiseFreq,
    const SdfRoi& roi
) {
    SdfMeshOutput out;
    if (ops.empty()) return out;

    const int32_t res = std::max(kMinResolution, std::min(kMaxResolution, resolution));
    const float safeK = std::max(0.0f, finiteOr(defaultSmoothK, 0.05f));
    const float safeNoiseAmp = clampf(finiteOr(noiseAmp, 0.0f), -0.5f, 0.5f);
    const float safeNoiseFreq = clampf(finiteOr(noiseFreq, 4.0f), 0.1f, 64.0f);

    Vec3 bmin{std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity(), std::numeric_limits<float>::infinity()};
    Vec3 bmax{-std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity(), -std::numeric_limits<float>::infinity()};
    for (const SdfOp& op : ops) {
        if (op.combine == 1) continue; // subtractive cutters don't expand solid bounds
        expandOpBounds(op, bmin, bmax, false);
        if (op.mirrorX != 0) {
            expandOpBounds(op, bmin, bmax, true);
        }
    }
    if (!std::isfinite(bmin.x)) {
        bmin = {-0.5f, -0.5f, -0.5f};
        bmax = {0.5f, 0.5f, 0.5f};
    }

    const float maxDim = std::max(bmax.x - bmin.x, std::max(bmax.y - bmin.y, bmax.z - bmin.z));
    const float estVoxel = std::max(maxDim, 0.2f) / static_cast<float>(res);
    const float margin = std::max(0.08f, estVoxel * 2.0f + std::fabs(safeNoiseAmp) * 1.5f + safeK * 0.5f);
    bmin = {bmin.x - margin, bmin.y - margin, bmin.z - margin};
    bmax = {bmax.x + margin, bmax.y + margin, bmax.z + margin};

    const bool roiValid = roi.enabled &&
        std::isfinite(roi.minX) && std::isfinite(roi.minY) && std::isfinite(roi.minZ) &&
        std::isfinite(roi.maxX) && std::isfinite(roi.maxY) && std::isfinite(roi.maxZ) &&
        roi.maxX > roi.minX && roi.maxY > roi.minY && roi.maxZ > roi.minZ;

    const std::vector<float> xs = buildAxisCoords(bmin.x, bmax.x, res, roiValid, roi.minX, roi.maxX);
    const std::vector<float> ys = buildAxisCoords(bmin.y, bmax.y, res, roiValid, roi.minY, roi.maxY);
    const std::vector<float> zs = buildAxisCoords(bmin.z, bmax.z, res, roiValid, roi.minZ, roi.maxZ);

    const int32_t stride = res + 1;
    const size_t gridCount = static_cast<size_t>(stride) * static_cast<size_t>(stride) * static_cast<size_t>(stride);
    std::vector<float> field(gridCount);

    auto fIdx = [stride](int32_t ix, int32_t iy, int32_t iz) -> size_t {
        return (static_cast<size_t>(iz) * static_cast<size_t>(stride) + static_cast<size_t>(iy)) * static_cast<size_t>(stride) + static_cast<size_t>(ix);
    };
    auto cIdx = [res](int32_t ix, int32_t iy, int32_t iz) -> size_t {
        return (static_cast<size_t>(iz) * static_cast<size_t>(res) + static_cast<size_t>(iy)) * static_cast<size_t>(res) + static_cast<size_t>(ix);
    };

    for (int32_t iz = 0; iz <= res; ++iz) {
        const float z = zs[static_cast<size_t>(iz)];
        for (int32_t iy = 0; iy <= res; ++iy) {
            const float y = ys[static_cast<size_t>(iy)];
            for (int32_t ix = 0; ix <= res; ++ix) {
                field[fIdx(ix, iy, iz)] = evalField(ops, {xs[static_cast<size_t>(ix)], y, z}, safeK, safeNoiseAmp, safeNoiseFreq);
            }
        }
    }

    static constexpr int32_t kEdgePairs[12][2] = {
        {0, 1}, {2, 3}, {4, 5}, {6, 7}, // X
        {0, 2}, {1, 3}, {4, 6}, {5, 7}, // Y
        {0, 4}, {1, 5}, {2, 6}, {3, 7}  // Z
    };

    std::vector<int32_t> cellVertIdx(static_cast<size_t>(res) * static_cast<size_t>(res) * static_cast<size_t>(res), -1);
    out.vertices.reserve(4096 * 3);

    for (int32_t iz = 0; iz < res; ++iz) {
        const float z0 = zs[static_cast<size_t>(iz)];
        const float z1 = zs[static_cast<size_t>(iz + 1)];
        const float hz = std::max(z1 - z0, 1e-5f);
        for (int32_t iy = 0; iy < res; ++iy) {
            const float y0 = ys[static_cast<size_t>(iy)];
            const float y1 = ys[static_cast<size_t>(iy + 1)];
            const float hy = std::max(y1 - y0, 1e-5f);
            for (int32_t ix = 0; ix < res; ++ix) {
                const float x0 = xs[static_cast<size_t>(ix)];
                const float x1 = xs[static_cast<size_t>(ix + 1)];
                const float hx = std::max(x1 - x0, 1e-5f);

                float cd[8];
                uint32_t mask = 0;
                for (int32_t c = 0; c < 8; ++c) {
                    const float d = field[fIdx(ix + (c & 1), iy + ((c >> 1) & 1), iz + ((c >> 2) & 1))];
                    cd[c] = d;
                    if (d < 0.0f) mask |= (1u << c);
                }
                if (mask == 0u || mask == 255u) continue;
                if (static_cast<int32_t>(out.vertices.size() / 3) >= kMaxOutputVertices) break;

                Vec3 cp[8];
                for (int32_t c = 0; c < 8; ++c) {
                    cp[c] = {
                        (c & 1) ? x1 : x0,
                        ((c >> 1) & 1) ? y1 : y0,
                        ((c >> 2) & 1) ? z1 : z0
                    };
                }

                Vec3 crossings[12];
                Vec3 normals[12];
                int32_t crossCount = 0;
                Vec3 mp{0.0f, 0.0f, 0.0f};
                const float minH = std::min(hx, std::min(hy, hz));
                const float nEps = std::max(1e-4f, minH * 0.25f);

                for (int32_t e = 0; e < 12; ++e) {
                    const int32_t c0 = kEdgePairs[e][0];
                    const int32_t c1 = kEdgePairs[e][1];
                    const float d0 = cd[c0];
                    const float d1 = cd[c1];
                    const bool in0 = d0 < 0.0f;
                    const bool in1 = d1 < 0.0f;
                    if (in0 == in1) continue;
                    const float denom = d1 - d0;
                    const float t = (std::fabs(denom) > 1e-8f) ? clampf(-d0 / denom, 0.0f, 1.0f) : 0.5f;
                    const Vec3 pt = add(cp[c0], mul(sub(cp[c1], cp[c0]), t));
                    crossings[crossCount] = pt;
                    normals[crossCount] = calcNormalTet(ops, pt, nEps, safeK, safeNoiseAmp, safeNoiseFreq);
                    mp = add(mp, pt);
                    ++crossCount;
                }
                if (crossCount == 0) continue;
                const float invCount = 1.0f / static_cast<float>(crossCount);
                mp = mul(mp, invCount);

                Vec3 avgN{0.0f, 0.0f, 0.0f};
                for (int32_t m = 0; m < crossCount; ++m) {
                    avgN = add(avgN, normals[m]);
                }
                avgN = normalizeSafe(avgN);

                float minDot = 1.0f;
                for (int32_t m = 0; m < crossCount; ++m) {
                    minDot = std::min(minDot, dot(normals[m], avgN));
                }

                Vec3 v = mp;
                if (minDot < 0.86f && crossCount >= 3) {
                    // Selective QEF Dual Contouring with Tikhonov regularization
                    float ata[6] = {1e-3f, 0.0f, 0.0f, 1e-3f, 0.0f, 1e-3f};
                    float atb[3] = {0.0f, 0.0f, 0.0f};
                    for (int32_t m = 0; m < crossCount; ++m) {
                        const Vec3& n = normals[m];
                        const Vec3 rel = sub(crossings[m], mp);
                        const float bm = dot(n, rel);
                        ata[0] += n.x * n.x;
                        ata[1] += n.x * n.y;
                        ata[2] += n.x * n.z;
                        ata[3] += n.y * n.y;
                        ata[4] += n.y * n.z;
                        ata[5] += n.z * n.z;
                        atb[0] += n.x * bm;
                        atb[1] += n.y * bm;
                        atb[2] += n.z * bm;
                    }
                    float dx[3] = {0.0f, 0.0f, 0.0f};
                    if (solveSymmetric3x3(ata, atb, dx)) {
                        v = {
                            clampf(mp.x + dx[0], x0, x1),
                            clampf(mp.y + dx[1], y0, y1),
                            clampf(mp.z + dx[2], z0, z1)
                        };
                    }
                } else {
                    // Smooth organic Surface Nets + 2 damped Newton zero-surface projection steps
                    for (int32_t step = 0; step < 2; ++step) {
                        const float d = evalField(ops, v, safeK, safeNoiseAmp, safeNoiseFreq);
                        const Vec3 n = calcNormalTet(ops, v, nEps, safeK, safeNoiseAmp, safeNoiseFreq);
                        const float delta = clampf(d, -0.35f * minH, 0.35f * minH);
                        v = {
                            clampf(v.x - n.x * delta, x0, x1),
                            clampf(v.y - n.y * delta, y0, y1),
                            clampf(v.z - n.z * delta, z0, z1)
                        };
                    }
                }

                const int32_t vIndex = static_cast<int32_t>(out.vertices.size() / 3);
                out.vertices.push_back(finiteOr(v.x, mp.x));
                out.vertices.push_back(finiteOr(v.y, mp.y));
                out.vertices.push_back(finiteOr(v.z, mp.z));
                cellVertIdx[cIdx(ix, iy, iz)] = vIndex;
            }
        }
    }

    // Emit crack-free quads for every sign-changing interior grid edge with CCW outward winding
    for (int32_t iz = 0; iz < res; ++iz) {
        for (int32_t iy = 0; iy < res; ++iy) {
            for (int32_t ix = 0; ix < res; ++ix) {
                const float d0 = field[fIdx(ix, iy, iz)];
                const bool in0 = d0 < 0.0f;

                // X-edge: (ix, iy, iz) -> (ix+1, iy, iz)
                if (iy > 0 && iz > 0) {
                    const bool in1 = field[fIdx(ix + 1, iy, iz)] < 0.0f;
                    if (in0 != in1) {
                        const int32_t c00 = cellVertIdx[cIdx(ix, iy - 1, iz - 1)];
                        const int32_t c10 = cellVertIdx[cIdx(ix, iy, iz - 1)];
                        const int32_t c11 = cellVertIdx[cIdx(ix, iy, iz)];
                        const int32_t c01 = cellVertIdx[cIdx(ix, iy - 1, iz)];
                        if (in0) emitQuad(c00, c10, c11, c01, out.vertices, out.indices);
                        else emitQuad(c00, c01, c11, c10, out.vertices, out.indices);
                    }
                }
                // Y-edge: (ix, iy, iz) -> (ix, iy+1, iz)
                if (ix > 0 && iz > 0) {
                    const bool in1 = field[fIdx(ix, iy + 1, iz)] < 0.0f;
                    if (in0 != in1) {
                        const int32_t c00 = cellVertIdx[cIdx(ix - 1, iy, iz - 1)];
                        const int32_t c01 = cellVertIdx[cIdx(ix - 1, iy, iz)];
                        const int32_t c11 = cellVertIdx[cIdx(ix, iy, iz)];
                        const int32_t c10 = cellVertIdx[cIdx(ix, iy, iz - 1)];
                        if (in0) emitQuad(c00, c01, c11, c10, out.vertices, out.indices);
                        else emitQuad(c00, c10, c11, c01, out.vertices, out.indices);
                    }
                }
                // Z-edge: (ix, iy, iz) -> (ix, iy, iz+1)
                if (ix > 0 && iy > 0) {
                    const bool in1 = field[fIdx(ix, iy, iz + 1)] < 0.0f;
                    if (in0 != in1) {
                        const int32_t c00 = cellVertIdx[cIdx(ix - 1, iy - 1, iz)];
                        const int32_t c10 = cellVertIdx[cIdx(ix, iy - 1, iz)];
                        const int32_t c11 = cellVertIdx[cIdx(ix, iy, iz)];
                        const int32_t c01 = cellVertIdx[cIdx(ix - 1, iy, iz)];
                        if (in0) emitQuad(c00, c10, c11, c01, out.vertices, out.indices);
                        else emitQuad(c00, c01, c11, c10, out.vertices, out.indices);
                    }
                }
            }
        }
    }

    const size_t vc = out.vertices.size() / 3;
    out.normals.resize(vc * 3);
    out.uvs.resize(vc * 2);
    const float finalEps = std::max(1e-4f, estVoxel * 0.2f);
    const float spanX = std::max(bmax.x - bmin.x, 1e-4f);
    const float spanY = std::max(bmax.y - bmin.y, 1e-4f);
    const float spanZ = std::max(bmax.z - bmin.z, 1e-4f);

    for (size_t i = 0; i < vc; ++i) {
        const Vec3 p{out.vertices[i * 3], out.vertices[i * 3 + 1], out.vertices[i * 3 + 2]};
        const Vec3 n = calcNormalTet(ops, p, finalEps, safeK, safeNoiseAmp, safeNoiseFreq);
        out.normals[i * 3] = n.x;
        out.normals[i * 3 + 1] = n.y;
        out.normals[i * 3 + 2] = n.z;

        const float ax = std::fabs(n.x);
        const float ay = std::fabs(n.y);
        const float az = std::fabs(n.z);
        float u = 0.0f;
        float vCoord = 0.0f;
        if (ax >= ay && ax >= az) {
            u = (p.z - bmin.z) / spanZ;
            vCoord = (p.y - bmin.y) / spanY;
        } else if (ay >= ax && ay >= az) {
            u = (p.x - bmin.x) / spanX;
            vCoord = (p.z - bmin.z) / spanZ;
        } else {
            u = (p.x - bmin.x) / spanX;
            vCoord = (p.y - bmin.y) / spanY;
        }
        out.uvs[i * 2] = clampf(u, 0.0f, 1.0f);
        out.uvs[i * 2 + 1] = clampf(vCoord, 0.0f, 1.0f);
    }

    return out;
}

} // namespace draftrig::sdf

extern "C" {

// Packed return format:
// [0] = vertexCount (as float bits? No, exact integer stored in float up to 2^24 == 16.7M, max 120k is exact!)
// [1] = indexCount
// [2 .. 2 + vc*3) = vertices
// [2 + vc*3 .. 2 + vc*6) = normals
// [2 + vc*6 .. 2 + vc*8) = uvs
// [2 + vc*8 .. 2 + vc*8 + ic) = indices (exact float cast; 120k < 2^24)
JNIEXPORT jfloatArray JNICALL
Java_com_example_engine_model_NativeSculptFieldBridge_nativeExtractSdfMesh(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray opsPackedArr,
    jint opCount,
    jint resolution,
    jfloat defaultSmoothK,
    jfloat noiseAmp,
    jfloat noiseFreq,
    jboolean hasRoi,
    jfloat roiMinX, jfloat roiMinY, jfloat roiMinZ,
    jfloat roiMaxX, jfloat roiMaxY, jfloat roiMaxZ
) {
    if (!opsPackedArr || opCount <= 0) {
        return nullptr;
    }
    constexpr int32_t kOpStride = 12;
    const jsize arrLen = env->GetArrayLength(opsPackedArr);
    const int32_t safeOpCount = std::min<int32_t>(opCount, static_cast<int32_t>(arrLen / kOpStride));
    if (safeOpCount <= 0) {
        return nullptr;
    }

    std::vector<float> buf(static_cast<size_t>(safeOpCount) * kOpStride);
    env->GetFloatArrayRegion(opsPackedArr, 0, safeOpCount * kOpStride, buf.data());

    std::vector<draftrig::sdf::SdfOp> ops(static_cast<size_t>(safeOpCount));
    for (int32_t i = 0; i < safeOpCount; ++i) {
        const size_t base = static_cast<size_t>(i) * kOpStride;
        draftrig::sdf::SdfOp& o = ops[static_cast<size_t>(i)];
        o.kind = static_cast<int32_t>(buf[base + 0]);
        o.combine = static_cast<int32_t>(buf[base + 1]);
        o.mirrorX = static_cast<int32_t>(buf[base + 2]);
        o.k = buf[base + 3];
        o.px = buf[base + 4];
        o.py = buf[base + 5];
        o.pz = buf[base + 6];
        o.a = buf[base + 7];
        o.b = buf[base + 8];
        o.c = buf[base + 9];
        o.d = buf[base + 10];
        o.e = buf[base + 11];
    }

    draftrig::sdf::SdfRoi roi{
        hasRoi == JNI_TRUE,
        roiMinX, roiMinY, roiMinZ,
        roiMaxX, roiMaxY, roiMaxZ
    };

    const draftrig::sdf::SdfMeshOutput mesh = draftrig::sdf::extractSdfMesh(
        ops,
        static_cast<int32_t>(resolution),
        defaultSmoothK,
        noiseAmp,
        noiseFreq,
        roi
    );

    const size_t vc = mesh.vertices.size() / 3;
    const size_t ic = mesh.indices.size();
    const size_t totalFloats = 2 + vc * 8 + ic;
    std::vector<float> packed(totalFloats);
    packed[0] = static_cast<float>(vc);
    packed[1] = static_cast<float>(ic);
    size_t offset = 2;
    std::copy(mesh.vertices.begin(), mesh.vertices.end(), packed.begin() + static_cast<ptrdiff_t>(offset));
    offset += vc * 3;
    std::copy(mesh.normals.begin(), mesh.normals.end(), packed.begin() + static_cast<ptrdiff_t>(offset));
    offset += vc * 3;
    std::copy(mesh.uvs.begin(), mesh.uvs.end(), packed.begin() + static_cast<ptrdiff_t>(offset));
    offset += vc * 2;
    for (size_t i = 0; i < ic; ++i) {
        packed[offset + i] = static_cast<float>(mesh.indices[i]);
    }

    jfloatArray result = env->NewFloatArray(static_cast<jsize>(totalFloats));
    if (!result) return nullptr;
    env->SetFloatArrayRegion(result, 0, static_cast<jsize>(totalFloats), packed.data());
    return result;
}

} // extern "C"
