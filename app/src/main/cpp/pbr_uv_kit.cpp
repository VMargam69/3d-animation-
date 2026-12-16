#include "pbr_uv_kit.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <thread>
#include <unordered_map>
#include <vector>

#if defined(__ARM_NEON) || defined(__ARM_NEON__) || defined(__aarch64__)
#include <arm_neon.h>
#define DRAFTRIG_USE_NEON 1
#else
#define DRAFTRIG_USE_NEON 0
#endif

namespace draftrig {

namespace {

inline uint8_t clampByte(int v) {
    return static_cast<uint8_t>(v < 0 ? 0 : (v > 255 ? 255 : v));
}

inline uint8_t floatToByte(float v) {
    int iv = static_cast<int>(v * 255.0f + 0.5f);
    return clampByte(iv);
}

inline uint32_t packPixel(uint8_t r, uint8_t g, uint8_t b, uint8_t a, bool isRgbaBytes) {
    if (isRgbaBytes) {
        return static_cast<uint32_t>(r) |
               (static_cast<uint32_t>(g) << 8) |
               (static_cast<uint32_t>(b) << 16) |
               (static_cast<uint32_t>(a) << 24);
    }
    return (static_cast<uint32_t>(a) << 24) |
           (static_cast<uint32_t>(r) << 16) |
           (static_cast<uint32_t>(g) << 8) |
           static_cast<uint32_t>(b);
}

inline void unpackPixel(uint32_t p, bool isRgbaBytes, uint8_t& r, uint8_t& g, uint8_t& b) {
    if (isRgbaBytes) {
        r = static_cast<uint8_t>(p & 0xFFu);
        g = static_cast<uint8_t>((p >> 8) & 0xFFu);
        b = static_cast<uint8_t>((p >> 16) & 0xFFu);
    } else {
        r = static_cast<uint8_t>((p >> 16) & 0xFFu);
        g = static_cast<uint8_t>((p >> 8) & 0xFFu);
        b = static_cast<uint8_t>(p & 0xFFu);
    }
}

inline float fastInvSqrt(float x) {
    float xhalf = 0.5f * x;
    uint32_t i = 0;
    std::memcpy(&i, &x, sizeof(i));
    i = 0x5f3759dfu - (i >> 1);
    float y = 0.0f;
    std::memcpy(&y, &i, sizeof(y));
    y = y * (1.5f - xhalf * y * y);
    y = y * (1.5f - xhalf * y * y);
    return y;
}

inline void computeRowPbr(
    int y,
    int width,
    int height,
    const float* luma,
    float bumpStrength,
    float roughnessBias,
    bool isRgbaBytes,
    uint32_t* outHeightPixels,
    uint32_t* outNormalPixels,
    uint32_t* outRoughnessPixels
) {
    const int ym1 = (y > 0) ? (y - 1) : 0;
    const int yp1 = (y + 1 < height) ? (y + 1) : (height - 1);
    const float* rowM1 = luma + static_cast<size_t>(ym1) * width;
    const float* row0  = luma + static_cast<size_t>(y) * width;
    const float* rowP1 = luma + static_cast<size_t>(yp1) * width;
    const size_t outOff = static_cast<size_t>(y) * width;

    const float gradScale = bumpStrength * 2.2f;
    const float inv16 = 1.0f / 16.0f;
    const float inv9 = 1.0f / 9.0f;

    auto processScalar = [&](int x) {
        const int xm1 = (x > 0) ? (x - 1) : 0;
        const int xp1 = (x + 1 < width) ? (x + 1) : (width - 1);

        const float tl = rowM1[xm1];
        const float tc = rowM1[x];
        const float tr = rowM1[xp1];
        const float ml = row0[xm1];
        const float mc = row0[x];
        const float mr = row0[xp1];
        const float bl = rowP1[xm1];
        const float bc = rowP1[x];
        const float br = rowP1[xp1];

        const uint8_t hByte = floatToByte(mc);
        outHeightPixels[outOff + x] = packPixel(hByte, hByte, hByte, 255, isRgbaBytes);

        // 3x3 Scharr gradient (rotationally isotropic compared to Sobel)
        const float gx = ((3.0f * tr + 10.0f * mr + 3.0f * br) -
                          (3.0f * tl + 10.0f * ml + 3.0f * bl)) * inv16;
        const float gy = ((3.0f * bl + 10.0f * bc + 3.0f * br) -
                          (3.0f * tl + 10.0f * tc + 3.0f * tr)) * inv16;

        const float nx = -gx * gradScale;
        const float ny = -gy * gradScale;
        const float nz = 1.0f;
        const float invLen = fastInvSqrt(nx * nx + ny * ny + nz * nz);
        const uint8_t nr = floatToByte(nx * invLen * 0.5f + 0.5f);
        const uint8_t ng = floatToByte(ny * invLen * 0.5f + 0.5f);
        const uint8_t nb = floatToByte(nz * invLen * 0.5f + 0.5f);
        outNormalPixels[outOff + x] = packPixel(nr, ng, nb, 255, isRgbaBytes);

        // Local 3x3 variance + cavity term -> roughness
        const float mean = (tl + tc + tr + ml + mc + mr + bl + bc + br) * inv9;
        const float d0 = tl - mean, d1 = tc - mean, d2 = tr - mean;
        const float d3 = ml - mean, d4 = mc - mean, d5 = mr - mean;
        const float d6 = bl - mean, d7 = bc - mean, d8 = br - mean;
        const float variance = (d0*d0 + d1*d1 + d2*d2 + d3*d3 + d4*d4 + d5*d5 + d6*d6 + d7*d7 + d8*d8) * inv9;
        const float stdDev = (variance > 1e-8f) ? (variance * fastInvSqrt(variance)) : 0.0f;
        const float cavity = std::max(0.0f, mean - mc);
        const float rough = std::clamp(roughnessBias + stdDev * 1.45f + cavity * 0.65f - 0.08f, 0.04f, 0.98f);
        const uint8_t rByte = floatToByte(rough);
        outRoughnessPixels[outOff + x] = packPixel(rByte, rByte, rByte, 255, isRgbaBytes);
    };

    processScalar(0);

    int x = 1;
#if DRAFTRIG_USE_NEON
    const float32x4_t v3 = vdupq_n_f32(3.0f);
    const float32x4_t v10 = vdupq_n_f32(10.0f);
    const float32x4_t vInv16 = vdupq_n_f32(inv16);
    const float32x4_t vNegGrad = vdupq_n_f32(-gradScale);
    const float32x4_t vOne = vdupq_n_f32(1.0f);
    const float32x4_t vHalf = vdupq_n_f32(0.5f);
    const float32x4_t vInv9 = vdupq_n_f32(inv9);
    const float32x4_t vBiasMinus = vdupq_n_f32(roughnessBias - 0.08f);
    const float32x4_t vStdGain = vdupq_n_f32(1.45f);
    const float32x4_t vCavGain = vdupq_n_f32(0.65f);
    const float32x4_t vZero = vdupq_n_f32(0.0f);
    const float32x4_t vEps = vdupq_n_f32(1e-8f);
    const float32x4_t vRMin = vdupq_n_f32(0.04f);
    const float32x4_t vRMax = vdupq_n_f32(0.98f);
    const float32x4_t v255 = vdupq_n_f32(255.0f);

    for (; x + 4 <= width - 1; x += 4) {
        const float32x4_t tl = vld1q_f32(rowM1 + x - 1);
        const float32x4_t tc = vld1q_f32(rowM1 + x);
        const float32x4_t tr = vld1q_f32(rowM1 + x + 1);
        const float32x4_t ml = vld1q_f32(row0 + x - 1);
        const float32x4_t mc = vld1q_f32(row0 + x);
        const float32x4_t mr = vld1q_f32(row0 + x + 1);
        const float32x4_t bl = vld1q_f32(rowP1 + x - 1);
        const float32x4_t bc = vld1q_f32(rowP1 + x);
        const float32x4_t br = vld1q_f32(rowP1 + x + 1);

        const float32x4_t gx = vmulq_f32(
            vsubq_f32(
                vmlaq_f32(vmlaq_f32(vmulq_f32(v3, tr), v10, mr), v3, br),
                vmlaq_f32(vmlaq_f32(vmulq_f32(v3, tl), v10, ml), v3, bl)
            ),
            vInv16
        );
        const float32x4_t gy = vmulq_f32(
            vsubq_f32(
                vmlaq_f32(vmlaq_f32(vmulq_f32(v3, bl), v10, bc), v3, br),
                vmlaq_f32(vmlaq_f32(vmulq_f32(v3, tl), v10, tc), v3, tr)
            ),
            vInv16
        );

        const float32x4_t nx = vmulq_f32(gx, vNegGrad);
        const float32x4_t ny = vmulq_f32(gy, vNegGrad);
        const float32x4_t lenSq = vmlaq_f32(vmlaq_f32(vOne, nx, nx), ny, ny);
        float32x4_t invLen = vrsqrteq_f32(lenSq);
        invLen = vmulq_f32(invLen, vrsqrtsq_f32(vmulq_f32(lenSq, invLen), invLen));
        invLen = vmulq_f32(invLen, vrsqrtsq_f32(vmulq_f32(lenSq, invLen), invLen));

        const float32x4_t nrF = vmlaq_f32(vHalf, vmulq_f32(nx, invLen), vHalf);
        const float32x4_t ngF = vmlaq_f32(vHalf, vmulq_f32(ny, invLen), vHalf);
        const float32x4_t nbF = vmlaq_f32(vHalf, invLen, vHalf);

        const float32x4_t sum = vaddq_f32(
            vaddq_f32(vaddq_f32(tl, tc), vaddq_f32(tr, ml)),
            vaddq_f32(vaddq_f32(mc, mr), vaddq_f32(vaddq_f32(bl, bc), br))
        );
        const float32x4_t mean = vmulq_f32(sum, vInv9);

        const float32x4_t d0 = vsubq_f32(tl, mean);
        const float32x4_t d1 = vsubq_f32(tc, mean);
        const float32x4_t d2 = vsubq_f32(tr, mean);
        const float32x4_t d3 = vsubq_f32(ml, mean);
        const float32x4_t d4 = vsubq_f32(mc, mean);
        const float32x4_t d5 = vsubq_f32(mr, mean);
        const float32x4_t d6 = vsubq_f32(bl, mean);
        const float32x4_t d7 = vsubq_f32(bc, mean);
        const float32x4_t d8 = vsubq_f32(br, mean);

        float32x4_t var = vmulq_f32(d0, d0);
        var = vmlaq_f32(var, d1, d1);
        var = vmlaq_f32(var, d2, d2);
        var = vmlaq_f32(var, d3, d3);
        var = vmlaq_f32(var, d4, d4);
        var = vmlaq_f32(var, d5, d5);
        var = vmlaq_f32(var, d6, d6);
        var = vmlaq_f32(var, d7, d7);
        var = vmlaq_f32(var, d8, d8);
        var = vmulq_f32(var, vInv9);

        const float32x4_t safeVar = vmaxq_f32(var, vEps);
        float32x4_t invStd = vrsqrteq_f32(safeVar);
        invStd = vmulq_f32(invStd, vrsqrtsq_f32(vmulq_f32(safeVar, invStd), invStd));
        const float32x4_t stdDev = vmulq_f32(var, invStd);
        const float32x4_t cavity = vmaxq_f32(vZero, vsubq_f32(mean, mc));

        float32x4_t rough = vmlaq_f32(vmlaq_f32(vBiasMinus, stdDev, vStdGain), cavity, vCavGain);
        rough = vminq_f32(vRMax, vmaxq_f32(vRMin, rough));

        alignas(16) float hArr[4], rArr[4], nrArr[4], ngArr[4], nbArr[4];
        vst1q_f32(hArr, vmulq_f32(mc, v255));
        vst1q_f32(rArr, vmulq_f32(rough, v255));
        vst1q_f32(nrArr, vmulq_f32(nrF, v255));
        vst1q_f32(ngArr, vmulq_f32(ngF, v255));
        vst1q_f32(nbArr, vmulq_f32(nbF, v255));

        for (int k = 0; k < 4; ++k) {
            const uint8_t hb = clampByte(static_cast<int>(hArr[k] + 0.5f));
            const uint8_t rb = clampByte(static_cast<int>(rArr[k] + 0.5f));
            const uint8_t nrb = clampByte(static_cast<int>(nrArr[k] + 0.5f));
            const uint8_t ngb = clampByte(static_cast<int>(ngArr[k] + 0.5f));
            const uint8_t nbb = clampByte(static_cast<int>(nbArr[k] + 0.5f));
            outHeightPixels[outOff + x + k] = packPixel(hb, hb, hb, 255, isRgbaBytes);
            outNormalPixels[outOff + x + k] = packPixel(nrb, ngb, nbb, 255, isRgbaBytes);
            outRoughnessPixels[outOff + x + k] = packPixel(rb, rb, rb, 255, isRgbaBytes);
        }
    }
#endif

    for (; x < width; ++x) {
        processScalar(x);
    }
}

inline void blendWhitePixel(uint32_t* buf, int res, int x, int y, float alpha, bool isRgbaBytes) {
    if (x < 0 || y < 0 || x >= res || y >= res || alpha <= 0.0f) return;
    const size_t idx = static_cast<size_t>(y) * res + x;
    uint8_t curR = 0, curG = 0, curB = 0;
    unpackPixel(buf[idx], isRgbaBytes, curR, curG, curB);
    const int addVal = static_cast<int>(std::clamp(alpha, 0.0f, 1.0f) * 255.0f + 0.5f);
    const uint8_t nextVal = clampByte(std::max(static_cast<int>(curR), addVal));
    buf[idx] = packPixel(nextVal, nextVal, nextVal, 255, isRgbaBytes);
}

void drawWuLineWhite(uint32_t* buf, int res, float x0, float y0, float x1, float y1, float intensity, bool isRgbaBytes) {
    const bool steep = std::fabs(y1 - y0) > std::fabs(x1 - x0);
    if (steep) {
        std::swap(x0, y0);
        std::swap(x1, y1);
    }
    if (x0 > x1) {
        std::swap(x0, x1);
        std::swap(y0, y1);
    }
    const float dx = x1 - x0;
    const float dy = y1 - y0;
    const float gradient = (dx < 1e-5f) ? 0.0f : (dy / dx);

    auto plot = [&](int px, int py, float c) {
        if (steep) {
            blendWhitePixel(buf, res, py, px, c * intensity, isRgbaBytes);
        } else {
            blendWhitePixel(buf, res, px, py, c * intensity, isRgbaBytes);
        }
    };
    auto fpart = [](float v) -> float { return v - std::floor(v); };
    auto rfpart = [](float v) -> float { return 1.0f - (v - std::floor(v)); };

    const float xend0 = std::round(x0);
    const float yend0 = y0 + gradient * (xend0 - x0);
    const float xgap0 = rfpart(x0 + 0.5f);
    const int xpxl1 = static_cast<int>(xend0);
    const int ypxl1 = static_cast<int>(std::floor(yend0));
    plot(xpxl1, ypxl1, rfpart(yend0) * xgap0);
    plot(xpxl1, ypxl1 + 1, fpart(yend0) * xgap0);
    float intery = yend0 + gradient;

    const float xend1 = std::round(x1);
    const float yend1 = y1 + gradient * (xend1 - x1);
    const float xgap1 = fpart(x1 + 0.5f);
    const int xpxl2 = static_cast<int>(xend1);
    const int ypxl2 = static_cast<int>(std::floor(yend1));
    plot(xpxl2, ypxl2, rfpart(yend1) * xgap1);
    plot(xpxl2, ypxl2 + 1, fpart(yend1) * xgap1);

    for (int x = xpxl1 + 1; x < xpxl2; ++x) {
        const int iy = static_cast<int>(std::floor(intery));
        plot(x, iy, rfpart(intery));
        plot(x, iy + 1, fpart(intery));
        intery += gradient;
    }
}

struct EdgeFaceInfo {
    float nx = 0.0f;
    float ny = 1.0f;
    float nz = 0.0f;
    int count = 0;
};

inline uint64_t makeEdgeKey(int32_t a, int32_t b) {
    const uint32_t lo = static_cast<uint32_t>(std::min(a, b));
    const uint32_t hi = static_cast<uint32_t>(std::max(a, b));
    return (static_cast<uint64_t>(lo) << 32) | static_cast<uint64_t>(hi);
}

}  // namespace

bool generatePbrMapsFromAlbedo(
    int width,
    int height,
    const uint32_t* albedoPixels,
    float bumpStrength,
    float roughnessBias,
    bool isRgbaBytes,
    uint32_t* outHeightPixels,
    uint32_t* outNormalPixels,
    uint32_t* outRoughnessPixels
) {
    if (width < 2 || height < 2 || !albedoPixels ||
        !outHeightPixels || !outNormalPixels || !outRoughnessPixels) {
        return false;
    }

    const size_t total = static_cast<size_t>(width) * static_cast<size_t>(height);
    const float clampedBump = std::clamp(bumpStrength, 0.1f, 3.0f);
    const float clampedBias = std::clamp(roughnessBias, 0.0f, 1.0f);

    std::vector<float> luma(total);
    float minL = 1.0f;
    float maxL = 0.0f;

    // Pass 1: Rec.709 perceptual luminance extraction (ARM NEON 8-pixel deinterleave when available)
    size_t i = 0;
#if DRAFTRIG_USE_NEON
    if (isRgbaBytes) {
        const uint8_t* rawBytes = reinterpret_cast<const uint8_t*>(albedoPixels);
        const float32x4_t vInv255 = vdupq_n_f32(1.0f / 255.0f);
        const float32x4_t wR = vdupq_n_f32(0.2126f);
        const float32x4_t wG = vdupq_n_f32(0.7152f);
        const float32x4_t wB = vdupq_n_f32(0.0722f);
        float32x4_t vMin = vdupq_n_f32(1.0f);
        float32x4_t vMax = vdupq_n_f32(0.0f);

        for (; i + 8 <= total; i += 8) {
            const uint8x8x4_t rgba = vld4_u8(rawBytes + i * 4);
            const uint16x8_t r16 = vmovl_u8(rgba.val[0]);
            const uint16x8_t g16 = vmovl_u8(rgba.val[1]);
            const uint16x8_t b16 = vmovl_u8(rgba.val[2]);

            const float32x4_t rLo = vcvtq_f32_u32(vmovl_u16(vget_low_u16(r16)));
            const float32x4_t gLo = vcvtq_f32_u32(vmovl_u16(vget_low_u16(g16)));
            const float32x4_t bLo = vcvtq_f32_u32(vmovl_u16(vget_low_u16(b16)));
            const float32x4_t lLo = vmulq_f32(vmlaq_f32(vmlaq_f32(vmulq_f32(rLo, wR), gLo, wG), bLo, wB), vInv255);
            vst1q_f32(luma.data() + i, lLo);
            vMin = vminq_f32(vMin, lLo);
            vMax = vmaxq_f32(vMax, lLo);

            const float32x4_t rHi = vcvtq_f32_u32(vmovl_u16(vget_high_u16(r16)));
            const float32x4_t gHi = vcvtq_f32_u32(vmovl_u16(vget_high_u16(g16)));
            const float32x4_t bHi = vcvtq_f32_u32(vmovl_u16(vget_high_u16(b16)));
            const float32x4_t lHi = vmulq_f32(vmlaq_f32(vmlaq_f32(vmulq_f32(rHi, wR), gHi, wG), bHi, wB), vInv255);
            vst1q_f32(luma.data() + i + 4, lHi);
            vMin = vminq_f32(vMin, lHi);
            vMax = vmaxq_f32(vMax, lHi);
        }
        alignas(16) float minArr[4], maxArr[4];
        vst1q_f32(minArr, vMin);
        vst1q_f32(maxArr, vMax);
        for (int k = 0; k < 4; ++k) {
            minL = std::min(minL, minArr[k]);
            maxL = std::max(maxL, maxArr[k]);
        }
    }
#endif
    for (; i < total; ++i) {
        uint8_t r = 0, g = 0, b = 0;
        unpackPixel(albedoPixels[i], isRgbaBytes, r, g, b);
        const float lv = (0.2126f * r + 0.7152f * g + 0.0722f * b) * (1.0f / 255.0f);
        luma[i] = lv;
        if (lv < minL) minL = lv;
        if (lv > maxL) maxL = lv;
    }

    // Gentle micro-contrast normalization (preserves flat surfaces without amplifying noise)
    const float span = maxL - minL;
    if (span > 0.02f) {
        const float invSpan = 1.0f / span;
        for (size_t k = 0; k < total; ++k) {
            const float raw = luma[k];
            const float norm = (raw - minL) * invSpan;
            luma[k] = raw * 0.45f + norm * 0.55f;
        }
    }

    // Pass 2: Multi-threaded row-strip Scharr Normal + Local Variance Roughness + Height output
    const unsigned int hw = std::thread::hardware_concurrency();
    const int numThreads = (width * height >= 65536 && hw > 1)
        ? static_cast<int>(std::min<unsigned int>(4u, hw))
        : 1;

    if (numThreads <= 1) {
        for (int y = 0; y < height; ++y) {
            computeRowPbr(y, width, height, luma.data(), clampedBump, clampedBias, isRgbaBytes,
                          outHeightPixels, outNormalPixels, outRoughnessPixels);
        }
    } else {
        std::vector<std::thread> workers;
        workers.reserve(static_cast<size_t>(numThreads - 1));
        const int rowsPerChunk = (height + numThreads - 1) / numThreads;
        for (int t = 1; t < numThreads; ++t) {
            const int yStart = t * rowsPerChunk;
            const int yEnd = std::min(height, yStart + rowsPerChunk);
            if (yStart < yEnd) {
                workers.emplace_back([&, yStart, yEnd]() {
                    for (int y = yStart; y < yEnd; ++y) {
                        computeRowPbr(y, width, height, luma.data(), clampedBump, clampedBias, isRgbaBytes,
                                      outHeightPixels, outNormalPixels, outRoughnessPixels);
                    }
                });
            }
        }
        const int yEnd0 = std::min(height, rowsPerChunk);
        for (int y = 0; y < yEnd0; ++y) {
            computeRowPbr(y, width, height, luma.data(), clampedBump, clampedBias, isRgbaBytes,
                          outHeightPixels, outNormalPixels, outRoughnessPixels);
        }
        for (auto& w : workers) {
            w.join();
        }
    }

    return true;
}

int rasterizeUvPaintKit(
    int resolution,
    const float* positions,
    const float* normals,
    const float* uvs,
    const float* vertexColors,
    bool useVertexColors,
    int vertexCount,
    const int32_t* indices,
    int indexCount,
    uint32_t baseColorArgb,
    int gutterPx,
    bool flipV,
    bool isRgbaBytes,
    uint32_t* outTargetColorPixels,
    uint32_t* outEdgeGuidePixels
) {
    (void)normals;
    if (resolution < 64 || !uvs || !indices || vertexCount < 3 || indexCount < 3 ||
        !outTargetColorPixels || !outEdgeGuidePixels) {
        return -1;
    }

    const size_t total = static_cast<size_t>(resolution) * static_cast<size_t>(resolution);
    const uint32_t bgColor = packPixel(22, 24, 28, 255, isRgbaBytes);
    const uint32_t blackPx = packPixel(0, 0, 0, 255, isRgbaBytes);
    std::fill(outTargetColorPixels, outTargetColorPixels + total, bgColor);
    std::fill(outEdgeGuidePixels, outEdgeGuidePixels + total, blackPx);

    std::vector<uint8_t> occupied(total, 0);
    const float scale = static_cast<float>(resolution - 1);
    const uint8_t baseR = static_cast<uint8_t>((baseColorArgb >> 16) & 0xFFu);
    const uint8_t baseG = static_cast<uint8_t>((baseColorArgb >> 8) & 0xFFu);
    const uint8_t baseB = static_cast<uint8_t>(baseColorArgb & 0xFFu);

    const int triCount = indexCount / 3;
    std::unordered_map<uint64_t, EdgeFaceInfo> edgeFaces;
    if (positions && triCount <= 120000) {
        edgeFaces.reserve(static_cast<size_t>(triCount) * 2);
        for (int t = 0; t < triCount; ++t) {
            const int32_t i0 = indices[t * 3 + 0];
            const int32_t i1 = indices[t * 3 + 1];
            const int32_t i2 = indices[t * 3 + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue;
            const float ax = positions[i1 * 3 + 0] - positions[i0 * 3 + 0];
            const float ay = positions[i1 * 3 + 1] - positions[i0 * 3 + 1];
            const float az = positions[i1 * 3 + 2] - positions[i0 * 3 + 2];
            const float bx = positions[i2 * 3 + 0] - positions[i0 * 3 + 0];
            const float by = positions[i2 * 3 + 1] - positions[i0 * 3 + 1];
            const float bz = positions[i2 * 3 + 2] - positions[i0 * 3 + 2];
            float fnx = ay * bz - az * by;
            float fny = az * bx - ax * bz;
            float fnz = ax * by - ay * bx;
            const float len = std::sqrt(fnx * fnx + fny * fny + fnz * fnz);
            if (len > 1e-6f) {
                fnx /= len; fny /= len; fnz /= len;
            }
            const uint64_t keys[3] = { makeEdgeKey(i0, i1), makeEdgeKey(i1, i2), makeEdgeKey(i2, i0) };
            for (int e = 0; e < 3; ++e) {
                auto& info = edgeFaces[keys[e]];
                if (info.count == 0) {
                    info.nx = fnx; info.ny = fny; info.nz = fnz;
                    info.count = 1;
                } else {
                    const float dot = info.nx * fnx + info.ny * fny + info.nz * fnz;
                    // Mark sharp crease (> 28 deg -> cos(28) ~ 0.883) with negative count
                    info.count = (dot < 0.883f) ? -1 : 2;
                }
            }
        }
    }

    int rasterized = 0;
    for (int t = 0; t < triCount; ++t) {
        const int32_t i0 = indices[t * 3 + 0];
        const int32_t i1 = indices[t * 3 + 1];
        const int32_t i2 = indices[t * 3 + 2];
        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) continue;

        const float u0 = std::clamp(uvs[i0 * 2 + 0], 0.0f, 1.0f);
        const float v0Raw = std::clamp(uvs[i0 * 2 + 1], 0.0f, 1.0f);
        const float u1 = std::clamp(uvs[i1 * 2 + 0], 0.0f, 1.0f);
        const float v1Raw = std::clamp(uvs[i1 * 2 + 1], 0.0f, 1.0f);
        const float u2 = std::clamp(uvs[i2 * 2 + 0], 0.0f, 1.0f);
        const float v2Raw = std::clamp(uvs[i2 * 2 + 1], 0.0f, 1.0f);

        const float x0 = u0 * scale;
        const float y0 = (flipV ? (1.0f - v0Raw) : v0Raw) * scale;
        const float x1 = u1 * scale;
        const float y1 = (flipV ? (1.0f - v1Raw) : v1Raw) * scale;
        const float x2 = u2 * scale;
        const float y2 = (flipV ? (1.0f - v2Raw) : v2Raw) * scale;

        const float denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2);
        if (std::fabs(denom) >= 1e-4f) {
            const float invDenom = 1.0f / denom;
            const int minX = std::max(0, static_cast<int>(std::floor(std::min({x0, x1, x2}))));
            const int maxX = std::min(resolution - 1, static_cast<int>(std::ceil(std::max({x0, x1, x2}))));
            const int minY = std::max(0, static_cast<int>(std::floor(std::min({y0, y1, y2}))));
            const int maxY = std::min(resolution - 1, static_cast<int>(std::ceil(std::max({y0, y1, y2}))));

            for (int py = minY; py <= maxY; ++py) {
                const float fy = static_cast<float>(py) + 0.5f;
                for (int px = minX; px <= maxX; ++px) {
                    const float fx = static_cast<float>(px) + 0.5f;
                    const float w0 = ((y1 - y2) * (fx - x2) + (x2 - x1) * (fy - y2)) * invDenom;
                    const float w1 = ((y2 - y0) * (fx - x2) + (x0 - x2) * (fy - y2)) * invDenom;
                    const float w2 = 1.0f - w0 - w1;
                    if (w0 >= -1e-4f && w1 >= -1e-4f && w2 >= -1e-4f) {
                        uint8_t cr = baseR;
                        uint8_t cg = baseG;
                        uint8_t cb = baseB;
                        if (useVertexColors && vertexColors) {
                            const float rf = vertexColors[i0 * 3 + 0] * w0 + vertexColors[i1 * 3 + 0] * w1 + vertexColors[i2 * 3 + 0] * w2;
                            const float gf = vertexColors[i0 * 3 + 1] * w0 + vertexColors[i1 * 3 + 1] * w1 + vertexColors[i2 * 3 + 1] * w2;
                            const float bf = vertexColors[i0 * 3 + 2] * w0 + vertexColors[i1 * 3 + 2] * w1 + vertexColors[i2 * 3 + 2] * w2;
                            cr = floatToByte(std::clamp(rf, 0.0f, 1.0f));
                            cg = floatToByte(std::clamp(gf, 0.0f, 1.0f));
                            cb = floatToByte(std::clamp(bf, 0.0f, 1.0f));
                        }
                        const size_t idx = static_cast<size_t>(py) * resolution + px;
                        outTargetColorPixels[idx] = packPixel(cr, cg, cb, 255, isRgbaBytes);
                        occupied[idx] = 1;
                    }
                }
            }
            ++rasterized;
        }

        // Anti-aliased UV Edge Guide (emphasize seam/boundary/sharp crease edges at 1.0, interior edges at 0.78)
        auto edgeIntensity = [&](int32_t a, int32_t b) -> float {
            if (edgeFaces.empty()) return 0.92f;
            const auto it = edgeFaces.find(makeEdgeKey(a, b));
            if (it == edgeFaces.end()) return 0.95f;
            return (it->second.count != 2) ? 1.0f : 0.78f;
        };
        drawWuLineWhite(outEdgeGuidePixels, resolution, x0, y0, x1, y1, edgeIntensity(i0, i1), isRgbaBytes);
        drawWuLineWhite(outEdgeGuidePixels, resolution, x1, y1, x2, y2, edgeIntensity(i1, i2), isRgbaBytes);
        drawWuLineWhite(outEdgeGuidePixels, resolution, x2, y2, x0, y0, edgeIntensity(i2, i0), isRgbaBytes);
    }

    // Morphological gutter dilation (default 4px) to prevent UV seam mipmap bleeding
    const int passes = std::clamp(gutterPx, 0, 12);
    if (passes > 0 && rasterized > 0) {
        std::vector<uint32_t> nextColor(outTargetColorPixels, outTargetColorPixels + total);
        std::vector<uint8_t> nextOcc(occupied);
        static const int kDx[8] = { -1, 0, 1, -1, 1, -1, 0, 1 };
        static const int kDy[8] = { -1, -1, -1, 0, 0, 1, 1, 1 };

        for (int p = 0; p < passes; ++p) {
            bool anyExpanded = false;
            for (int y = 0; y < resolution; ++y) {
                for (int x = 0; x < resolution; ++x) {
                    const size_t idx = static_cast<size_t>(y) * resolution + x;
                    if (occupied[idx]) continue;
                    int sumR = 0, sumG = 0, sumB = 0, cnt = 0;
                    for (int n = 0; n < 8; ++n) {
                        const int nx = x + kDx[n];
                        const int ny = y + kDy[n];
                        if (nx < 0 || ny < 0 || nx >= resolution || ny >= resolution) continue;
                        const size_t nIdx = static_cast<size_t>(ny) * resolution + nx;
                        if (occupied[nIdx]) {
                            uint8_t r = 0, g = 0, b = 0;
                            unpackPixel(outTargetColorPixels[nIdx], isRgbaBytes, r, g, b);
                            sumR += r; sumG += g; sumB += b;
                            ++cnt;
                        }
                    }
                    if (cnt > 0) {
                        nextColor[idx] = packPixel(
                            clampByte(sumR / cnt),
                            clampByte(sumG / cnt),
                            clampByte(sumB / cnt),
                            255,
                            isRgbaBytes
                        );
                        nextOcc[idx] = 1;
                        anyExpanded = true;
                    }
                }
            }
            if (!anyExpanded) break;
            std::memcpy(outTargetColorPixels, nextColor.data(), total * sizeof(uint32_t));
            occupied.swap(nextOcc);
            nextOcc = occupied;
        }
    }

    return rasterized;
}

}  // namespace draftrig
