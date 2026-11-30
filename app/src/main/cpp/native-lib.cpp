#include <jni.h>
#include <oboe/Oboe.h>
#include <android/log.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>

#define LOG_TAG "liveRSP-DSP"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr float kSampleRate = 48000.0f;
constexpr int32_t kSampleRateInt = 48000;
constexpr int32_t kMaxScratchFrames = 2048;
constexpr float kPi = 3.14159265358979323846f;

constexpr float kNoiseGateOpenThreshold = 0.0045f;
constexpr float kNoiseGateCloseThreshold = 0.0028f;
constexpr float kLimiterCeiling = 0.891250938f;

inline float flushDenormal(float x) {
    return (std::fabs(x) < 1.0e-18f) ? 0.0f : x;
}

// ============================================================================
// Stereo Biquad Filter
// ============================================================================
struct StereoBiquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1L = 0.0f, z2L = 0.0f;
    float z1R = 0.0f, z2R = 0.0f;

    void reset() {
        z1L = z2L = z1R = z2R = 0.0f;
    }

    void setHighPass(float freqHz, float q, float sampleRate) {
        const float w0 = 2.0f * kPi * freqHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * q);
        const float a0 = 1.0f + alpha;

        b0 = ((1.0f + cosW0) * 0.5f) / a0;
        b1 = (-(1.0f + cosW0)) / a0;
        b2 = ((1.0f + cosW0) * 0.5f) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha) / a0;
    }

    void setLowShelf(float freqHz, float q, float gainDb, float sampleRate) {
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * kPi * freqHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * q);
        const float sqrtA2Alpha = 2.0f * std::sqrt(A) * alpha;

        const float a0 = (A + 1.0f) + (A - 1.0f) * cosW0 + sqrtA2Alpha;
        b0 = (A * ((A + 1.0f) - (A - 1.0f) * cosW0 + sqrtA2Alpha)) / a0;
        b1 = (2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosW0)) / a0;
        b2 = (A * ((A + 1.0f) - (A - 1.0f) * cosW0 - sqrtA2Alpha)) / a0;
        a1 = (-2.0f * ((A - 1.0f) + (A + 1.0f) * cosW0)) / a0;
        a2 = ((A + 1.0f) + (A - 1.0f) * cosW0 - sqrtA2Alpha) / a0;
    }

    void setPeaking(float freqHz, float q, float gainDb, float sampleRate) {
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * kPi * freqHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * q);

        const float a0 = 1.0f + alpha / A;
        b0 = (1.0f + alpha * A) / a0;
        b1 = (-2.0f * cosW0) / a0;
        b2 = (1.0f - alpha * A) / a0;
        a1 = (-2.0f * cosW0) / a0;
        a2 = (1.0f - alpha / A) / a0;
    }

    void setHighShelf(float freqHz, float q, float gainDb, float sampleRate) {
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * kPi * freqHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * q);
        const float sqrtA2Alpha = 2.0f * std::sqrt(A) * alpha;

        const float a0 = (A + 1.0f) - (A - 1.0f) * cosW0 + sqrtA2Alpha;
        b0 = (A * ((A + 1.0f) + (A - 1.0f) * cosW0 + sqrtA2Alpha)) / a0;
        b1 = (-2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosW0)) / a0;
        b2 = (A * ((A + 1.0f) + (A - 1.0f) * cosW0 - sqrtA2Alpha)) / a0;
        a1 = (2.0f * ((A - 1.0f) - (A + 1.0f) * cosW0)) / a0;
        a2 = ((A + 1.0f) - (A - 1.0f) * cosW0 - sqrtA2Alpha) / a0;
    }

    inline void processStereo(float &left, float &right) {
        const float outL = b0 * left + z1L;
        z1L = flushDenormal(b1 * left - a1 * outL + z2L);
        z2L = flushDenormal(b2 * left - a2 * outL);
        left = outL;

        const float outR = b0 * right + z1R;
        z1R = flushDenormal(b1 * right - a1 * outR + z2R);
        z2R = flushDenormal(b2 * right - a2 * outR);
        right = outR;
    }
};

// ============================================================================
// Stereo Echo (Delay) + Freeverb-Style Stereo Reverb
// ============================================================================
template <size_t MaxSize>
struct CombFilter {
    std::array<float, MaxSize> buffer{};
    size_t size = MaxSize;
    size_t index = 0;
    float filterStore = 0.0f;
    float feedback = 0.84f;
    float damp1 = 0.25f;
    float damp2 = 0.75f;

    void configure(size_t delaySamples) {
        size = std::min(delaySamples, MaxSize);
        buffer.fill(0.0f);
        index = 0;
        filterStore = 0.0f;
    }

    void reset() {
        buffer.fill(0.0f);
        index = 0;
        filterStore = 0.0f;
    }

    inline float process(float input) {
        const float output = buffer[index];
        filterStore = flushDenormal(output * damp2 + filterStore * damp1);
        buffer[index] = flushDenormal(input + filterStore * feedback);
        if (++index >= size) {
            index = 0;
        }
        return output;
    }
};

template <size_t MaxSize>
struct AllpassFilter {
    std::array<float, MaxSize> buffer{};
    size_t size = MaxSize;
    size_t index = 0;
    static constexpr float kFeedback = 0.5f;

    void configure(size_t delaySamples) {
        size = std::min(delaySamples, MaxSize);
        buffer.fill(0.0f);
        index = 0;
    }

    void reset() {
        buffer.fill(0.0f);
        index = 0;
    }

    inline float process(float input) {
        const float bufOut = buffer[index];
        const float output = -input + bufOut;
        buffer[index] = flushDenormal(input + bufOut * kFeedback);
        if (++index >= size) {
            index = 0;
        }
        return output;
    }
};

class StereoVocalEffect {
public:
    StereoVocalEffect() {
        combL[0].configure(1217);
        combL[1].configure(1399);
        combL[2].configure(1553);
        combL[3].configure(1709);

        combR[0].configure(1217 + 37);
        combR[1].configure(1399 + 37);
        combR[2].configure(1553 + 37);
        combR[3].configure(1709 + 37);

        allpassL[0].configure(241);
        allpassL[1].configure(577);

        allpassR[0].configure(241 + 29);
        allpassR[1].configure(577 + 29);

        reset();
    }

    void reset() {
        for (auto &c : combL) c.reset();
        for (auto &c : combR) c.reset();
        for (auto &a : allpassL) a.reset();
        for (auto &a : allpassR) a.reset();
        echoBufferL.fill(0.0f);
        echoBufferR.fill(0.0f);
        echoIdx = 0;
    }

    inline void processStereo(float &left, float &right, float effectMix) {
        if (effectMix <= 0.001f) {
            return;
        }

        // 1. Stereo Echo (210 ms L / 235 ms R ping-pong feel)
        constexpr size_t kDelayL = 10080; // 210ms @ 48kHz
        constexpr size_t kDelayR = 11280; // 235ms @ 48kHz
        const size_t readIdxL = (echoIdx + kMaxEchoSamples - kDelayL) % kMaxEchoSamples;
        const size_t readIdxR = (echoIdx + kMaxEchoSamples - kDelayR) % kMaxEchoSamples;

        const float echoOutL = echoBufferL[readIdxL];
        const float echoOutR = echoBufferR[readIdxR];

        const float echoFeedback = 0.34f * std::min(effectMix * 1.4f, 1.0f);
        echoBufferL[echoIdx] = flushDenormal(left + echoOutR * echoFeedback);
        echoBufferR[echoIdx] = flushDenormal(right + echoOutL * echoFeedback);

        if (++echoIdx >= kMaxEchoSamples) {
            echoIdx = 0;
        }

        // 2. Stereo Reverb (diberi input dari vokal + pantulan echo agar terasa luas)
        const float revIn = ((left + right) * 0.5f + (echoOutL + echoOutR) * 0.25f) * 0.11f;
        float wetL = 0.0f;
        float wetR = 0.0f;

        for (size_t i = 0; i < 4; ++i) {
            wetL += combL[i].process(revIn);
            wetR += combR[i].process(revIn);
        }

        wetL = allpassL[0].process(wetL);
        wetL = allpassL[1].process(wetL);

        wetR = allpassR[0].process(wetR);
        wetR = allpassR[1].process(wetR);

        // Gabungkan Dry + Echo + Reverb
        const float echoWet = effectMix * 0.42f;
        const float reverbWet = effectMix * 0.95f;

        left = left + (echoOutL * echoWet) + (wetL * reverbWet);
        right = right + (echoOutR * echoWet) + (wetR * reverbWet);
    }

private:
    static constexpr size_t kMaxEchoSamples = 14400; // 300ms @ 48kHz
    std::array<float, kMaxEchoSamples> echoBufferL{};
    std::array<float, kMaxEchoSamples> echoBufferR{};
    size_t echoIdx = 0;

    std::array<CombFilter<1900>, 4> combL;
    std::array<CombFilter<1900>, 4> combR;
    std::array<AllpassFilter<700>, 2> allpassL;
    std::array<AllpassFilter<700>, 2> allpassR;
};

// ============================================================================
// LiveRSP Full-Duplex Oboe + Real-Time C++ DSP Engine
// ============================================================================
class LiveRspEngine : public oboe::AudioStreamDataCallback,
                      public oboe::AudioStreamErrorCallback {
public:
    LiveRspEngine() {
        mHpf.setHighPass(80.0f, 0.7071f, kSampleRate);
        updateEqCoefficients(0.0f, 0.0f, 0.0f);
    }

    ~LiveRspEngine() override {
        stop();
    }

    bool start(int32_t inputDeviceId, int32_t outputDeviceId) {
        std::lock_guard<std::mutex> lock(mStreamMutex);
        stopLocked();

        mInputDeviceId = inputDeviceId;
        mOutputDeviceId = outputDeviceId;
        mXRunCount.store(0, std::memory_order_relaxed);
        resetDspState();

