#pragma once

#include <cstdint>
#include <vector>

namespace draftrig {

enum class Viseme6 : int32_t {
    SIL = 0, // Silence
    MBP = 1, // Bilabial closure / low hum (M/B/P)
    AO  = 2, // Open vowel (A/O)
    EI  = 3, // Spread vowel (E/I)
    UW  = 4, // Rounded vowel (U/W)
    FV  = 5  // Fricative / labiodental (F/V)
};

struct LipSync6Result {
    Viseme6 viseme = Viseme6::SIL;
    float energy = 0.0f;
    float mouthOpen = 0.0f;
    float mouthWidth = 0.96f;
    float mouthSmile = 0.0f;
    float emphasis = 0.0f;
};

/**
 * Pure C++17 offline multi-band spectral + RMS lip-sync analyzer.
 * Deterministic, allocation-bounded, zero external dependencies.
 * Outputs 1 LipSync6Result per timeline frame at `fps` (clamped 10..60).
 */
std::vector<LipSync6Result> analyzePcm16LipSync(
    const int16_t* samples,
    int32_t sampleCount,
    int32_t sampleRateHz,
    int32_t fps,
    float sensitivity,
    float noiseGate,
    int32_t maxFrames = 18000
);

/**
 * Packs a vector of LipSync6Result into flat floats (6 floats/frame):
 * [visemeId, energy, mouthOpen, mouthWidth, mouthSmile, emphasis].
 */
void packLipSync6Results(const std::vector<LipSync6Result>& frames, std::vector<float>& outPacked);

} // namespace draftrig
