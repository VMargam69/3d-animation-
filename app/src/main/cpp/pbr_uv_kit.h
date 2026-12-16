#ifndef DRAFTRIG_PBR_UV_KIT_H
#define DRAFTRIG_PBR_UV_KIT_H

#include <cstdint>

namespace draftrig {

/**
 * Generates aligned Height, Tangent-Space Scharr Normal, and Local-Variance/Cavity Roughness
 * maps from an input Albedo buffer (Android ARGB_8888 / ABGR pixel bytes: [R,G,B,A] in memory
 * for AndroidBitmap_lockPixels or ARGB int32 for JNI IntArray).
 *
 * When `isRgbaBytes == true`, pixel layout in memory is R=[0], G=[1], B=[2], A=[3]
 * (matching AndroidBitmap_lockPixels for Bitmap.Config.ARGB_8888 on little-endian ARM/x86).
 * When `isRgbaBytes == false`, pixel uint32 is packed Java ARGB: (A<<24)|(R<<16)|(G<<8)|B.
 */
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
);

/**
 * Rasterizes a UV-Guided Paint Kit:
 *  1) `outTargetColorPixels`: UV-mapped base/vertex color islands with `gutterPx` (default 4px)
 *     morphological edge dilation so external 2D paint programs never suffer mipmap seam bleed.
 *  2) `outEdgeGuidePixels`: Crisp Xiaolin-Wu anti-aliased white-on-black wireframe & crease/seam
 *     guide map aligned 1:1 with the UV Target Color Map.
 *
 * Returns the number of rasterized UV triangles (>= 0), or -1 on invalid inputs.
 */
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
);

}  // namespace draftrig

#endif  // DRAFTRIG_PBR_UV_KIT_H
