#pragma once

#include <cstdint>

namespace draftrig::sculpt {

constexpr int32_t kMaxSculptVertices = 250000;

enum class BrushKind : int32_t {
    kDraw = 0,
    kClay = 1,
    kGrab = 2,
    kInflate = 3,
    kSmooth = 4,
    kPinch = 5,
    kCrease = 6,
    kFlatten = 7
};

/**
 * Applies a single sculpted brush dab directly in-place on interleaved vertex positions/normals.
 * Returns the number of vertices actually modified (>= 0).
 */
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
);

/**
 * Interpolates a piecewise-linear path across `steps` evenly spaced dabs in a single native call.
 * Returns the total number of unique vertices modified across the stroke (>= 0).
 */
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
);

} // namespace draftrig::sculpt
