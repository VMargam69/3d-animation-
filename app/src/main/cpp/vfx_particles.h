#ifndef DRAFTRIG_VFX_PARTICLES_H
#define DRAFTRIG_VFX_PARTICLES_H

#include <cstdint>

namespace draftrig::vfx {

constexpr int kMaxTotalParticles = 2000;
constexpr int kFloatsPerParticle = 8; // [px, py, pz, size, r, g, b, a]

enum Preset : int32_t {
    PRESET_FIRE = 0,
    PRESET_SMOKE = 1,
    PRESET_SPARKS = 2,
    PRESET_RAIN = 3,
    PRESET_SNOW = 4,
    PRESET_MAGIC = 5,
    PRESET_STREAKS = 6,
    PRESET_SHOCKWAVE_RING = 7,
    PRESET_DEBRIS_ROCKS = 8,
    PRESET_LOOSE_WISPS = 9
};

struct EmitterParams {
    int32_t preset;
    int32_t maxParticles;
    uint32_t seed;
    float posX;
    float posY;
    float posZ;
    float scale;
    float radius;
    float lifetimeSec;
};

/**
 * Deterministic, frame-seeded particle simulator producing packed GPU instance data
 * [px, py, pz, size, r, g, b, a] per particle.
 *
 * - Hard-capped at kMaxTotalParticles (2,000) across all emitters.
 * - Identical inputs (emitters, timeSec) always produce bit-identical particle positions/colors,
 *   guaranteeing clean scrubbing and deterministic MP4 export.
 * - Zero heap allocations during simulation.
 */
int32_t simulateEmitters(
    const EmitterParams* emitters,
    int32_t emitterCount,
    float timeSec,
    float* outBuffer,
    int32_t outFloatCapacity
);

} // namespace draftrig::vfx

#endif // DRAFTRIG_VFX_PARTICLES_H
