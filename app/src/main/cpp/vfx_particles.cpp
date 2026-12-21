#include "vfx_particles.h"

#include <algorithm>
#include <cmath>
#include <cstdint>

#if defined(__ANDROID__)
#include <jni.h>
#endif

namespace draftrig::vfx {

namespace {

// Fast deterministic SplitMix32 hash -> [0, 1)
inline uint32_t hash32(uint32_t x) {
    x += 0x9E3779B9u;
    x = (x ^ (x >> 16)) * 0x85EBCA6Bu;
    x = (x ^ (x >> 13)) * 0xC2B2AE35u;
    return x ^ (x >> 16);
}

inline float rand01(uint32_t seed) {
    return static_cast<float>(hash32(seed) & 0x00FFFFFFu) * (1.0f / 16777216.0f);
}

inline float clamp01(float v) {
    return v < 0.0f ? 0.0f : (v > 1.0f ? 1.0f : v);
}

inline float lerpf(float a, float b, float t) {
    return a + (b - a) * t;
}

inline void writeParticle(
    float* out,
    int32_t idx,
    float px, float py, float pz, float size,
    float r, float g, float b, float a
) {
    const int32_t base = idx * kFloatsPerParticle;
    out[base + 0] = px;
    out[base + 1] = py;
    out[base + 2] = pz;
    out[base + 3] = size;
    out[base + 4] = clamp01(r);
    out[base + 5] = clamp01(g);
    out[base + 6] = clamp01(b);
    out[base + 7] = clamp01(a);
}

} // namespace

int32_t simulateEmitters(
    const EmitterParams* emitters,
    int32_t emitterCount,
    float timeSec,
    float* outBuffer,
    int32_t outFloatCapacity
) {
    if (!emitters || !outBuffer || emitterCount <= 0 || outFloatCapacity < kFloatsPerParticle) {
        return 0;
    }

    const int32_t maxCapacityParticles =
        std::min(kMaxTotalParticles, outFloatCapacity / kFloatsPerParticle);
    const float tSafe = std::isfinite(timeSec) ? std::max(0.0f, timeSec) : 0.0f;

    int32_t written = 0;

    for (int32_t e = 0; e < emitterCount && written < maxCapacityParticles; ++e) {
        const EmitterParams& em = emitters[e];
        const int32_t budget = std::min(
            std::max(0, em.maxParticles),
            maxCapacityParticles - written
        );
        if (budget <= 0) continue;

        const float scale = std::clamp(em.scale, 0.1f, 8.0f);
        const float radius = std::clamp(em.radius, 0.05f, 12.0f) * scale;
        const uint32_t baseSeed = em.seed ^ (static_cast<uint32_t>(e) * 747796405u);

        float defaultLife = 1.6f;
        switch (em.preset) {
            case PRESET_FIRE: defaultLife = 1.15f; break;
            case PRESET_SMOKE: defaultLife = 3.20f; break;
            case PRESET_SPARKS: defaultLife = 1.05f; break;
            case PRESET_RAIN: defaultLife = 1.25f; break;
            case PRESET_SNOW: defaultLife = 4.60f; break;
            case PRESET_MAGIC: defaultLife = 2.40f; break;
            case PRESET_STREAKS: defaultLife = 0.65f; break;
            case PRESET_SHOCKWAVE_RING: defaultLife = 1.05f; break;
            case PRESET_DEBRIS_ROCKS: defaultLife = 1.85f; break;
            case PRESET_LOOSE_WISPS: defaultLife = 1.90f; break;
            default: defaultLife = 1.6f; break;
        }
        const float life = std::clamp(
            em.lifetimeSec > 0.05f ? em.lifetimeSec : defaultLife,
            0.25f,
            10.0f
        );

        constexpr float kTwoPi = 6.28318530718f;

        for (int32_t i = 0; i < budget; ++i) {
            const uint32_t pSeed = baseSeed ^ (static_cast<uint32_t>(i) * 2654435761u);
            const float r0 = rand01(pSeed + 1u);
            const float r1 = rand01(pSeed + 2u);
            const float r2 = rand01(pSeed + 3u);
            const float r3 = rand01(pSeed + 4u);
            const float r4 = rand01(pSeed + 5u);

            const float cycleOffset = r0 * life;
            const float ageFull = tSafe + cycleOffset;
            const float cycleIdx = std::floor(ageFull / life);
            const float localT = ageFull - cycleIdx * life;
            const float u = clamp01(localT / life);

            // Slight deterministic per-cycle jitter
            const uint32_t cSeed = pSeed ^ (static_cast<uint32_t>(cycleIdx) * 1597334677u);
            const float jx = (rand01(cSeed + 11u) - 0.5f) * 2.0f;
            const float jz = (rand01(cSeed + 13u) - 0.5f) * 2.0f;

            const float angle = r1 * kTwoPi;
            const float radDist = std::sqrt(r2) * radius;
            const float ox = std::cos(angle) * radDist;
            const float oz = std::sin(angle) * radDist;

            float px = em.posX;
            float py = em.posY;
            float pz = em.posZ;
            float pSize = 0.2f * scale;
            float cr = 1.0f, cg = 1.0f, cb = 1.0f, ca = 1.0f;

            switch (em.preset) {
                case PRESET_FIRE: {
                    const float riseSpeed = (1.6f + r3 * 1.4f) * scale;
                    const float curl = std::sin(localT * 5.2f + r4 * kTwoPi) * 0.16f * scale * u;
                    const float cone = 1.0f - u * 0.55f;
                    px += ox * cone * 0.55f + curl + jx * 0.08f * u * scale;
                    py += u * riseSpeed * life * 0.72f;
                    pz += oz * cone * 0.55f + std::cos(localT * 4.4f + r2 * kTwoPi) * 0.14f * scale * u + jz * 0.08f * u * scale;
                    pSize = lerpf(0.36f, 0.08f, u) * scale * (0.75f + 0.5f * r4);
                    // Hot yellow-white core -> orange -> deep red -> fade
                    cr = 1.0f;
                    cg = lerpf(0.95f, 0.16f, u);
                    cb = lerpf(0.45f, 0.02f, std::min(1.0f, u * 1.8f));
                    ca = std::sin(u * 3.14159265f) * (1.0f - u * 0.45f) * 0.92f;
                    break;
                }
                case PRESET_SMOKE: {
                    const float riseSpeed = (0.75f + r3 * 0.55f) * scale;
                    const float drift = u * 0.85f * scale;
                    px += ox * (0.4f + u * 1.1f) + drift * 0.7f + std::sin(localT * 1.9f + r4 * kTwoPi) * 0.18f * scale;
                    py += u * riseSpeed * life * 0.65f;
                    pz += oz * (0.4f + u * 1.1f) + std::cos(localT * 1.5f + r2 * kTwoPi) * 0.18f * scale;
                    pSize = lerpf(0.28f, 1.05f, u) * scale * (0.8f + 0.4f * r4);
                    const float shade = lerpf(0.26f, 0.56f, u);
                    cr = shade;
                    cg = shade * 1.01f;
                    cb = shade * 1.05f;
                    const float fadeIn = std::min(1.0f, u * 5.0f);
                    const float fadeOut = 1.0f - u;
                    ca = fadeIn * fadeOut * fadeOut * 0.55f;
                    break;
                }
                case PRESET_SPARKS: {
                    const float vx = (std::cos(angle) * (1.2f + r3 * 2.2f) + jx * 0.35f) * scale;
                    const float vy = (2.1f + r4 * 2.6f) * scale;
                    const float vz = (std::sin(angle) * (1.2f + r3 * 2.2f) + jz * 0.35f) * scale;
                    const float g = 5.4f * scale;
                    const float drag = 1.0f - 0.18f * u;
                    px += vx * localT * drag;
                    py += vy * localT - 0.5f * g * localT * localT;
                    if (py < em.posY) py = em.posY + std::abs(py - em.posY) * 0.35f;
                    pz += vz * localT * drag;
                    pSize = lerpf(0.11f, 0.03f, u) * scale;
                    cr = 1.0f;
                    cg = lerpf(0.92f, 0.35f, u);
                    cb = lerpf(0.55f, 0.05f, u);
                    ca = (1.0f - u * u) * 0.98f;
                    break;
                }
                case PRESET_RAIN: {
                    const float area = 4.2f * scale;
                    const float rx = (r1 - 0.5f) * 2.0f * area;
                    const float rz = (r2 - 0.5f) * 2.0f * area;
                    const float topY = 5.8f * scale;
                    const float windX = 0.45f * scale * u;
                    px += rx + windX;
                    py += topY * (1.0f - u);
                    pz += rz;
                    pSize = (0.09f + 0.04f * r3) * scale;
                    cr = 0.68f;
                    cg = 0.84f;
                    cb = 1.0f;
                    ca = (u < 0.08f ? u / 0.08f : (u > 0.92f ? (1.0f - u) / 0.08f : 1.0f)) * 0.62f;
                    break;
                }
                case PRESET_SNOW: {
                    const float area = 4.5f * scale;
                    const float sx = (r1 - 0.5f) * 2.0f * area;
                    const float sz = (r2 - 0.5f) * 2.0f * area;
                    const float topY = 5.2f * scale;
                    const float swayX = std::sin(tSafe * 1.4f + r3 * kTwoPi) * 0.38f * scale;
                    const float swayZ = std::cos(tSafe * 1.1f + r4 * kTwoPi) * 0.32f * scale;
                    px += sx + swayX;
                    py += topY * (1.0f - u);
                    pz += sz + swayZ;
                    pSize = (0.08f + 0.06f * r4) * scale;
                    cr = 0.94f;
                    cg = 0.97f;
                    cb = 1.0f;
                    ca = std::min(1.0f, u * 5.0f) * (1.0f - std::max(0.0f, (u - 0.82f) / 0.18f)) * 0.82f;
                    break;
                }
                case PRESET_STREAKS: {
                    const float elev = (r2 - 0.42f) * 0.85f;
                    const float speed = 3.2f + r3 * 3.8f;
                    const float travel = radius * (0.25f + u * speed * 1.4f);
                    px += std::cos(angle) * std::cos(elev) * travel;
                    py += std::sin(elev) * travel;
                    pz += std::sin(angle) * std::cos(elev) * travel;
                    pSize = lerpf(0.22f, 0.05f, u) * scale * (0.75f + 0.5f * r4);
                    cr = 0.88f + 0.12f * r4;
                    cg = 0.94f;
                    cb = 1.0f;
                    ca = (1.0f - u) * (1.0f - u) * 0.96f;
                    break;
                }
                case PRESET_SHOCKWAVE_RING: {
                    const float ringAng = angle + u * 0.35f;
                    const float ringRad = radius * (0.2f + u * (2.6f + r2 * 0.55f));
                    px += std::cos(ringAng) * ringRad;
                    py += 0.05f + std::sin(u * 3.14159265f) * (0.12f + r3 * 0.18f) * scale;
                    pz += std::sin(ringAng) * ringRad;
                    pSize = lerpf(0.26f, 0.10f, u) * scale * (0.8f + 0.4f * r4);
                    cr = 0.92f;
                    cg = lerpf(0.96f, 0.71f, u);
                    cb = 1.0f;
                    ca = std::sin(u * 3.14159265f) * (1.0f - u * 0.35f) * 0.90f;
                    break;
                }
                case PRESET_DEBRIS_ROCKS: {
                    const float hSpeed = (1.1f + r2 * 2.4f) * std::max(radius, 0.3f);
                    const float vSpeed = (2.6f + r3 * 3.4f) * scale;
                    px += std::cos(angle) * hSpeed * localT;
                    const float y = em.posY + vSpeed * localT - 4.9f * scale * localT * localT;
                    py = std::max(em.posY - 0.12f * scale, y);
                    pz += std::sin(angle) * hSpeed * localT;
                    pSize = lerpf(0.18f, 0.10f, u) * scale * (0.7f + 0.6f * r4);
                    const float rockShade = 0.28f + 0.28f * r4;
                    cr = rockShade * 1.08f;
                    cg = rockShade * 0.98f;
                    cb = rockShade * 0.90f;
                    ca = (1.0f - clamp01((u - 0.72f) / 0.28f)) * 0.96f;
                    break;
                }
                case PRESET_LOOSE_WISPS: {
                    const float wispAng = angle + localT * (1.2f + r3 * 1.1f);
                    const float wispRad = radius * (0.35f + 0.85f * r2 + u * 0.4f);
                    px += std::cos(wispAng) * wispRad + std::sin(localT * 2.7f + r4 * kTwoPi) * 0.18f * scale;
                    py += localT * (0.85f + r4 * 1.1f) * scale;
                    pz += std::sin(wispAng) * wispRad + std::cos(localT * 2.3f + r3 * kTwoPi) * 0.18f * scale;
                    pSize = (0.12f + 0.14f * r3) * scale * std::sin(u * 3.14159265f);
                    cr = 0.55f + 0.40f * r4;
                    cg = 0.80f + 0.18f * r3;
                    cb = 1.0f;
                    ca = std::sin(u * 3.14159265f) * 0.78f;
                    break;
                }
                case PRESET_MAGIC:
                default: {
                    const float theta = angle + u * 4.2f + (r3 > 0.5f ? 1.0f : -1.0f) * localT * 1.6f;
                    const float swirlR = (0.35f + 0.95f * std::sin(u * 3.14159265f) + 0.25f * r2) * scale;
                    px += std::cos(theta) * swirlR;
                    py += u * (2.6f + r4 * 0.8f) * scale;
                    pz += std::sin(theta) * swirlR;
                    pSize = lerpf(0.07f, 0.19f, std::sin(u * 3.14159265f)) * scale;
                    // Cyan-to-Violet-Gold shimmer
                    cr = lerpf(0.20f, 0.82f, u);
                    cg = lerpf(0.88f, 0.38f, u);
                    cb = lerpf(1.0f, 0.98f, u * 0.5f);
                    ca = std::sin(u * 3.14159265f) * 0.90f;
                    break;
                }
            }

            writeParticle(outBuffer, written++, px, py, pz, pSize, cr, cg, cb, ca);
        }
    }

    return written;
}

} // namespace draftrig::vfx

#if defined(__ANDROID__)
extern "C" JNIEXPORT jint JNICALL
Java_com_example_engine_vfx_NativeVfxBridge_nativeSimulateIntoBuffer(
    JNIEnv* env,
    jobject /* thiz */,
    jintArray presets,
    jintArray counts,
    jintArray seeds,
    jfloatArray params7, // [posX, posY, posZ, scale, radius, lifetimeSec, _reserved] per emitter
    jfloat timeSec,
    jobject directOutBuffer
) {
    if (!env || !presets || !counts || !seeds || !params7 || !directOutBuffer) return 0;
    const jsize n = env->GetArrayLength(presets);
    if (n <= 0 || env->GetArrayLength(counts) < n || env->GetArrayLength(seeds) < n ||
        env->GetArrayLength(params7) < n * 7) {
        return 0;
    }

    auto* outPtr = static_cast<float*>(env->GetDirectBufferAddress(directOutBuffer));
    const jlong outCapBytes = env->GetDirectBufferCapacity(directOutBuffer);
    if (!outPtr || outCapBytes < static_cast<jlong>(draftrig::vfx::kFloatsPerParticle * sizeof(float))) {
        return 0;
    }

    constexpr int32_t kMaxStackEmitters = 32;
    const int32_t clampedN = n > kMaxStackEmitters ? kMaxStackEmitters : static_cast<int32_t>(n);

    jint presetArr[kMaxStackEmitters];
    jint countArr[kMaxStackEmitters];
    jint seedArr[kMaxStackEmitters];
    jfloat paramArr[kMaxStackEmitters * 7];
    draftrig::vfx::EmitterParams emitters[kMaxStackEmitters];

    env->GetIntArrayRegion(presets, 0, clampedN, presetArr);
    env->GetIntArrayRegion(counts, 0, clampedN, countArr);
    env->GetIntArrayRegion(seeds, 0, clampedN, seedArr);
    env->GetFloatArrayRegion(params7, 0, clampedN * 7, paramArr);

    for (int32_t i = 0; i < clampedN; ++i) {
        const int32_t pBase = i * 7;
        emitters[i] = draftrig::vfx::EmitterParams{
            presetArr[i],
            countArr[i],
            static_cast<uint32_t>(seedArr[i]),
            paramArr[pBase + 0],
            paramArr[pBase + 1],
            paramArr[pBase + 2],
            paramArr[pBase + 3],
            paramArr[pBase + 4],
            paramArr[pBase + 5]
        };
    }

    const int32_t outFloatCap = static_cast<int32_t>(outCapBytes / static_cast<jlong>(sizeof(float)));
    return draftrig::vfx::simulateEmitters(emitters, clampedN, timeSec, outPtr, outFloatCap);
}
#endif
