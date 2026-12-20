#include "lipsync_analyzer.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

#ifdef __ANDROID__
#include <jni.h>
#endif

namespace draftrig {
namespace {

constexpr float kPi = 3.14159265358979323846f;

struct BiquadBandpass {
    float b0 = 0.0f;
    float b2 = 0.0f;
    float a1 = 0.0f;
    float a2 = 0.0f;
    float z1 = 0.0f;
    float z2 = 0.0f;

    void configure(float centerHz, float q, float sampleRateHz) {
        const float safeSr = std::max(8000.0f, sampleRateHz);
        const float clampedFc = std::clamp(centerHz, 40.0f, safeSr * 0.45f);
        const float w0 = 2.0f * kPi * (clampedFc / safeSr);
        const float alpha = std::sin(w0) / (2.0f * std::max(0.25f, q));
        const float norm = 1.0f / (1.0f + alpha);
        b0 = alpha * norm;
        b2 = -alpha * norm;
        a1 = (-2.0f * std::cos(w0)) * norm;
        a2 = (1.0f - alpha) * norm;
        z1 = 0.0f;
        z2 = 0.0f;
    }

    inline float step(float x) {
        const float y = b0 * x + z1;
        z1 = -a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
};

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

} // namespace

std::vector<LipSync6Result> analyzePcm16LipSync(
    const int16_t* samples,
    int32_t sampleCount,
    int32_t sampleRateHz,
    int32_t fps,
    float sensitivity,
    float noiseGate,
    int32_t maxFrames
) {
    if (samples == nullptr || sampleCount <= 0) {
        return {};
    }

    const int32_t safeSr = std::clamp(sampleRateHz, 8000, 192000);
    const int32_t safeFps = std::clamp(fps, 10, 60);
    const int32_t safeMaxFrames = std::clamp(maxFrames, 1, 18000);
    const float safeSens = clampf(sensitivity, 0.2f, 2.5f);
    const float safeGate = clampf(noiseGate, 0.0f, 0.5f);

    const double samplesPerFrame = static_cast<double>(safeSr) / static_cast<double>(safeFps);
    const int32_t frameCount = std::clamp(
        static_cast<int32_t>(std::ceil(static_cast<double>(sampleCount) / samplesPerFrame)),
        1,
        safeMaxFrames
    );

    // 3 formant-band biquads (low: 380Hz, mid: 1200Hz, high/fricative: 3600Hz)
    BiquadBandpass bpLow;
    BiquadBandpass bpMid;
    BiquadBandpass bpHigh;
    bpLow.configure(380.0f, 1.15f, static_cast<float>(safeSr));
    bpMid.configure(1200.0f, 1.05f, static_cast<float>(safeSr));
    bpHigh.configure(3600.0f, 1.25f, static_cast<float>(safeSr));

    std::vector<float> rawRms(frameCount, 0.0f);
    std::vector<float> lowE(frameCount, 0.0f);
    std::vector<float> midE(frameCount, 0.0f);
    std::vector<float> highE(frameCount, 0.0f);

    float maxRms = 1e-4f;
    for (int32_t f = 0; f < frameCount; ++f) {
        const int32_t start = std::clamp(static_cast<int32_t>(f * samplesPerFrame), 0, sampleCount - 1);
        const int32_t end = std::clamp(static_cast<int32_t>((f + 1) * samplesPerFrame), start + 1, sampleCount);
        const float invN = 1.0f / static_cast<float>(std::max(1, end - start));

        double sumAll = 0.0;
        double sumLow = 0.0;
        double sumMid = 0.0;
        double sumHigh = 0.0;

        for (int32_t i = start; i < end; ++i) {
            const float x = static_cast<float>(samples[i]) * (1.0f / 32768.0f);
            const float l = bpLow.step(x);
            const float m = bpMid.step(x);
            const float h = bpHigh.step(x);
            sumAll += static_cast<double>(x) * static_cast<double>(x);
            sumLow += static_cast<double>(l) * static_cast<double>(l);
            sumMid += static_cast<double>(m) * static_cast<double>(m);
            sumHigh += static_cast<double>(h) * static_cast<double>(h);
        }

        const float rms = std::sqrt(static_cast<float>(sumAll) * invN);
        rawRms[f] = rms;
        lowE[f] = std::sqrt(static_cast<float>(sumLow) * invN);
        midE[f] = std::sqrt(static_cast<float>(sumMid) * invN);
        highE[f] = std::sqrt(static_cast<float>(sumHigh) * invN);
        if (rms > maxRms) {
            maxRms = rms;
        }
    }

    // Use robust normalization ceiling so quiet recordings still animate cleanly
    const float normScale = 1.0f / std::max(maxRms, 0.08f);

    std::vector<LipSync6Result> out(frameCount);
    float smoothEnergy = 0.0f;
    float smoothOpen = 0.0f;
    float smoothWidth = 0.96f;
    float smoothSmile = 0.0f;
    float prevEnergy = 0.0f;

    for (int32_t f = 0; f < frameCount; ++f) {
        const float energy = clampf(rawRms[f] * normScale * safeSens, 0.0f, 1.0f);
        const float l = lowE[f];
        const float m = midE[f];
        const float h = highE[f];
        const float sumBands = l + m + h + 1e-6f;
        const float rLow = l / sumBands;
        const float rMid = m / sumBands;
        const float rHigh = h / sumBands;

        Viseme6 viseme = Viseme6::SIL;
        float targetOpen = 0.0f;
        float targetWidth = 0.96f;
        float targetSmile = 0.0f;

        if (energy < safeGate) {
            viseme = Viseme6::SIL;
        } else if (energy < safeGate + 0.08f && rLow > 0.56f && rHigh < 0.22f) {
            // Soft closed-lip bilabial hum (M/B/P)
            viseme = Viseme6::MBP;
            targetOpen = 0.06f * energy;
            targetWidth = 0.90f;
            targetSmile = -0.05f;
        } else if (rHigh > 0.42f) {
            // High-frequency fricative / labiodental (F/V)
            viseme = Viseme6::FV;
            targetOpen = clampf(0.18f + energy * 0.22f, 0.0f, 0.45f);
            targetWidth = 1.12f;
            targetSmile = 0.14f;
        } else if (rLow > 0.50f && rMid < 0.36f) {
            // Rounded back vowel (U/W)
            viseme = Viseme6::UW;
            targetOpen = clampf(0.28f + energy * 0.34f, 0.0f, 0.65f);
            targetWidth = 0.62f;
            targetSmile = -0.10f;
        } else if (rMid > 0.36f && rLow >= 0.22f && rHigh < 0.35f) {
            // Wide open jaw vowel (A/O)
            viseme = Viseme6::AO;
            targetOpen = clampf(0.45f + energy * 0.55f, 0.0f, 1.0f);
            targetWidth = 1.02f;
            targetSmile = 0.08f;
        } else {
            // Spread front vowel (E/I)
            viseme = Viseme6::EI;
            targetOpen = clampf(0.24f + energy * 0.42f, 0.0f, 0.72f);
            targetWidth = 1.32f;
            targetSmile = 0.34f;
        }

        // Asymmetric smoothing: snappy consonant attack, smooth vowel release
        const float atkOpen = (targetOpen > smoothOpen) ? 0.58f : 0.34f;
        smoothOpen += (targetOpen - smoothOpen) * atkOpen;
        smoothWidth += (targetWidth - smoothWidth) * 0.42f;
        smoothSmile += (targetSmile - smoothSmile) * 0.36f;
        smoothEnergy += (energy - smoothEnergy) * ((energy > smoothEnergy) ? 0.65f : 0.35f);

        const float rise = std::max(0.0f, energy - prevEnergy);
        const float emphasis = clampf(rise * 2.2f + energy * 0.35f, 0.0f, 1.0f);
        prevEnergy = energy;

        LipSync6Result res;
        res.viseme = viseme;
        res.energy = smoothEnergy;
        res.mouthOpen = (smoothEnergy < safeGate * 0.65f) ? 0.0f : clampf(smoothOpen, 0.0f, 1.0f);
        res.mouthWidth = clampf(smoothWidth, 0.45f, 1.45f);
        res.mouthSmile = clampf(smoothSmile, -1.0f, 1.0f);
        res.emphasis = emphasis;
        out[f] = res;
    }

    return out;
}

void packLipSync6Results(const std::vector<LipSync6Result>& frames, std::vector<float>& outPacked) {
    outPacked.resize(frames.size() * 6);
    for (size_t i = 0; i < frames.size(); ++i) {
        const LipSync6Result& r = frames[i];
        const size_t base = i * 6;
        outPacked[base + 0] = static_cast<float>(static_cast<int32_t>(r.viseme));
        outPacked[base + 1] = r.energy;
        outPacked[base + 2] = r.mouthOpen;
        outPacked[base + 3] = r.mouthWidth;
        outPacked[base + 4] = r.mouthSmile;
        outPacked[base + 5] = r.emphasis;
    }
}

} // namespace draftrig

#ifdef __ANDROID__
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_example_engine_audio_NativeLipSyncBridge_nativeAnalyzePcm16(
    JNIEnv* env,
    jclass /*clazz*/,
    jshortArray pcmArray,
    jint sampleRateHz,
    jint fps,
    jfloat sensitivity,
    jfloat noiseGate
) {
    if (pcmArray == nullptr) {
        return env->NewFloatArray(0);
    }
    const jsize count = env->GetArrayLength(pcmArray);
    if (count <= 0) {
        return env->NewFloatArray(0);
    }

    jshort* ptr = env->GetShortArrayElements(pcmArray, nullptr);
    if (ptr == nullptr) {
        return env->NewFloatArray(0);
    }

    std::vector<draftrig::LipSync6Result> frames = draftrig::analyzePcm16LipSync(
        reinterpret_cast<const int16_t*>(ptr),
        static_cast<int32_t>(count),
        static_cast<int32_t>(sampleRateHz),
        static_cast<int32_t>(fps),
        static_cast<float>(sensitivity),
        static_cast<float>(noiseGate),
        18000
    );
    env->ReleaseShortArrayElements(pcmArray, ptr, JNI_ABORT);

    std::vector<float> packed;
    draftrig::packLipSync6Results(frames, packed);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    if (out != nullptr && !packed.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return out;
}
#endif
