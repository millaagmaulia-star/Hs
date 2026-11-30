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

// -45 dB Noise Gate threshold -> 10^(-45/20)
constexpr float kNoiseGateOpenThreshold = 0.005623413f;
// -49 dB hysteresis close threshold to prevent vocal tail chattering
constexpr float kNoiseGateCloseThreshold = 0.003548134f;
// -1.0 dBFS Hard Limiter ceiling -> 10^(-1/20)
constexpr float kLimiterCeiling = 0.891250938f;

inline float flushDenormal(float x) {
    return (std::fabs(x) < 1.0e-18f) ? 0.0f : x;
}

// ============================================================================
// Stereo Biquad Filter (Direct Form I / Transposed Direct Form II)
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
// Fixed-Allocation Freeverb-Style Stereo Reverb (4 Combs + 2 Allpass / ch)
// ============================================================================
template <size_t MaxSize>
struct CombFilter {
    std::array<float, MaxSize> buffer{};
    size_t size = MaxSize;
    size_t index = 0;
    float filterStore = 0.0f;
    float feedback = 0.78f;
    float damp1 = 0.35f;
    float damp2 = 0.65f;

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

class StereoReverb {
public:
    StereoReverb() {
        // Tuned prime-ish delay lengths at 48kHz with stereo spread (+29 samples)
        combL[0].configure(1217);
        combL[1].configure(1399);
        combL[2].configure(1553);
        combL[3].configure(1709);

        combR[0].configure(1217 + 29);
        combR[1].configure(1399 + 29);
        combR[2].configure(1553 + 29);
        combR[3].configure(1709 + 29);

        allpassL[0].configure(241);
        allpassL[1].configure(577);

        allpassR[0].configure(241 + 23);
        allpassR[1].configure(577 + 23);
    }

    void reset() {
        for (auto &c : combL) c.reset();
        for (auto &c : combR) c.reset();
        for (auto &a : allpassL) a.reset();
        for (auto &a : allpassR) a.reset();
    }

    inline void processStereo(float &left, float &right, float wetMix) {
        if (wetMix <= 0.0001f) {
            return;
        }
        const float monoIn = (left + right) * 0.018f;
        float wetL = 0.0f;
        float wetR = 0.0f;

        for (size_t i = 0; i < 4; ++i) {
            wetL += combL[i].process(monoIn);
            wetR += combR[i].process(monoIn);
        }

        wetL = allpassL[0].process(wetL);
        wetL = allpassL[1].process(wetL);

        wetR = allpassR[0].process(wetR);
        wetR = allpassR[1].process(wetR);

        const float dryMix = 1.0f - (wetMix * 0.35f);
        left = left * dryMix + wetL * wetMix;
        right = right * dryMix + wetR * wetMix;
    }

private:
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

        // 1. Open Output Stream (48kHz, Stereo, Float, LowLatency, Shared)
        oboe::AudioStreamBuilder outBuilder;
        outBuilder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(kSampleRateInt)
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Best)
            ->setDataCallback(this)
            ->setErrorCallback(this);

        if (outputDeviceId > 0) {
            outBuilder.setDeviceId(outputDeviceId);
        }

        oboe::Result outResult = outBuilder.openStream(mOutputStream);
        if (outResult != oboe::Result::OK || !mOutputStream) {
            LOGE("Failed to open Output stream: %s", oboe::convertToText(outResult));
            return false;
        }

        // Tune output buffer size to 2x bursts for low latency + stability
        const int32_t framesPerBurst = mOutputStream->getFramesPerBurst();
        if (framesPerBurst > 0) {
            mOutputStream->setBufferSizeInFrames(framesPerBurst * 2);
        }

        // 2. Open Input Stream (48kHz, Unprocessed, Shared, Best resampling)
        if (!openInputStreamLocked(inputDeviceId, oboe::ChannelCount::Stereo)) {
            LOGW("Stereo input open failed, falling back to Mono input...");
            if (!openInputStreamLocked(inputDeviceId, oboe::ChannelCount::Mono)) {
                LOGE("Failed to open Input stream (Stereo & Mono)");
                mOutputStream->close();
                mOutputStream.reset();
                return false;
            }
            mInputChannelCount = 1;
        } else {
            mInputChannelCount = 2;
        }

        // 3. Start Input then Output
        oboe::Result resIn = mInputStream->requestStart();
        if (resIn != oboe::Result::OK) {
            LOGE("Failed to start Input stream: %s", oboe::convertToText(resIn));
            stopLocked();
            return false;
        }

        // Prime / flush initial stale input buffer for minimum roundtrip latency
        primeInputStreamLocked();

        oboe::Result resOut = mOutputStream->requestStart();
        if (resOut != oboe::Result::OK) {
            LOGE("Failed to start Output stream: %s", oboe::convertToText(resOut));
            stopLocked();
            return false;
        }

        mIsRunning.store(true, std::memory_order_release);
        LOGI("liveRSP started! InCh=%d InDev=%d OutDev=%d Burst=%d SR=%d",
             mInputChannelCount,
             mInputStream->getDeviceId(),
             mOutputStream->getDeviceId(),
             framesPerBurst,
             mOutputStream->getSampleRate());
        return true;
    }

    void stop() {
        std::lock_guard<std::mutex> lock(mStreamMutex);
        stopLocked();
    }

    void updateParameters(float masterGain,
                          float lowDb,
                          float midDb,
                          float highDb,
                          float reverbMix,
                          float stereoWidth,
                          bool noiseGateEnabled,
                          bool bypass) {
        mMasterGain.store(std::clamp(masterGain, 0.0f, 2.0f), std::memory_order_relaxed);
        mTargetLowDb.store(std::clamp(lowDb, -12.0f, 12.0f), std::memory_order_relaxed);
        mTargetMidDb.store(std::clamp(midDb, -12.0f, 12.0f), std::memory_order_relaxed);
        mTargetHighDb.store(std::clamp(highDb, -12.0f, 12.0f), std::memory_order_relaxed);
        mReverbMix.store(std::clamp(reverbMix, 0.0f, 0.40f), std::memory_order_relaxed);
        mStereoWidth.store(std::clamp(stereoWidth, 1.0f, 1.50f), std::memory_order_relaxed);
        mNoiseGateEnabled.store(noiseGateEnabled, std::memory_order_relaxed);
        mBypass.store(bypass, std::memory_order_relaxed);
        mEqDirty.store(true, std::memory_order_release);
    }

    void getMetrics(float *outArray) {
        outArray[0] = mPeakLeft.load(std::memory_order_relaxed);
        outArray[1] = mPeakRight.load(std::memory_order_relaxed);
        outArray[2] = mIsRunning.load(std::memory_order_acquire) ? 1.0f : 0.0f;
        outArray[3] = kSampleRate;
        outArray[4] = static_cast<float>(mXRunCount.load(std::memory_order_relaxed));
    }

    bool isRunning() const {
        return mIsRunning.load(std::memory_order_acquire);
    }

    // Real-time Oboe Output Audio Callback (NO locks, NO heap allocations!)
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream * /*audioStream*/,
                                          void *audioData,
                                          int32_t numFrames) override {
        auto *out = static_cast<float *>(audioData);
        if (!mInputStream || numFrames <= 0) {
            std::memset(out, 0, static_cast<size_t>(numFrames) * 2 * sizeof(float));
            return oboe::DataCallbackResult::Continue;
        }

        // Refresh EQ biquads only when sliders moved
        if (mEqDirty.exchange(false, std::memory_order_acquire)) {
            updateEqCoefficients(
                mTargetLowDb.load(std::memory_order_relaxed),
                mTargetMidDb.load(std::memory_order_relaxed),
                mTargetHighDb.load(std::memory_order_relaxed)
            );
        }

        const float masterGain = mMasterGain.load(std::memory_order_relaxed);
        const float reverbMix = mReverbMix.load(std::memory_order_relaxed);
        const float stereoWidth = mStereoWidth.load(std::memory_order_relaxed);
        const bool gateEnabled = mNoiseGateEnabled.load(std::memory_order_relaxed);
        const bool bypass = mBypass.load(std::memory_order_relaxed);
        const int32_t inCh = mInputChannelCount;

        // Read and process in bounded chunks <= kMaxScratchFrames
        int32_t framesRemaining = numFrames;
        int32_t outOffset = 0;

        float blockPeakL = 0.0f;
        float blockPeakR = 0.0f;

        while (framesRemaining > 0) {
            const int32_t chunkFrames = std::min(framesRemaining, kMaxScratchFrames);

            // Non-blocking read from input stream (timeout = 0)
            oboe::ResultWithValue<int32_t> readRes =
                mInputStream->read(mInputScratch.data(), chunkFrames, 0);

            int32_t framesRead = 0;
            if (readRes) {
                framesRead = readRes.value();
            } else {
                mXRunCount.fetch_add(1, std::memory_order_relaxed);
            }

            if (framesRead < chunkFrames) {
                // Zero-fill any missing frames to avoid stale scratch noise
                const size_t startIdx = static_cast<size_t>(framesRead) * static_cast<size_t>(inCh);
                const size_t missingSamples =
                    static_cast<size_t>(chunkFrames - framesRead) * static_cast<size_t>(inCh);
                std::memset(mInputScratch.data() + startIdx, 0, missingSamples * sizeof(float));
                if (framesRead == 0) {
                    mXRunCount.fetch_add(1, std::memory_order_relaxed);
                }
            }

            for (int32_t i = 0; i < chunkFrames; ++i) {
                float left = 0.0f;
                float right = 0.0f;

                if (inCh == 2) {
                    left = mInputScratch[static_cast<size_t>(i) * 2];
                    right = mInputScratch[static_cast<size_t>(i) * 2 + 1];
                } else {
                    left = mInputScratch[static_cast<size_t>(i)];
                    right = left;
                }

                if (!bypass) {
                    // 1. Noise Gate (-45 dB threshold with smooth envelope & hysteresis)
                    if (gateEnabled) {
                        const float detector = std::max(std::fabs(left), std::fabs(right));
                        if (detector >= kNoiseGateOpenThreshold) {
                            mGateOpen = true;
                        } else if (detector < kNoiseGateCloseThreshold) {
                            mGateOpen = false;
                        }
                        const float targetGate = mGateOpen ? 1.0f : 0.0f;
                        const float coeff = (targetGate > mGateGain) ? kGateAttackCoeff : kGateReleaseCoeff;
                        mGateGain += coeff * (targetGate - mGateGain);
                        left *= mGateGain;
                        right *= mGateGain;
                    }

                    // 2. High-Pass Filter (80 Hz Butterworth)
                    mHpf.processStereo(left, right);

                    // 3. 3-Band Equalizer (Low 150Hz, Mid 1.5kHz, High 10kHz)
                    mEqLow.processStereo(left, right);
                    mEqMid.processStereo(left, right);
                    mEqHigh.processStereo(left, right);

                    // 4. Stereo Reverb ringan (mix 0% - 40%)
                    mReverb.processStereo(left, right, reverbMix);

                    // 5. Mid-Side (M/S) Stereo Widener (width 1.0f - 1.5f)
                    if (stereoWidth > 1.001f) {
                        const float mid = 0.5f * (left + right);
                        const float side = 0.5f * (left - right) * stereoWidth;
                        left = mid + side;
                        right = mid - side;
                    }
                }

                // 6. Master Gain + Hard Limiter at -1.0 dB (0.89125f)
                left *= masterGain;
                right *= masterGain;

                const float peakSample = std::max(std::fabs(left), std::fabs(right));
                const float desiredLimitGain =
                    (peakSample > kLimiterCeiling) ? (kLimiterCeiling / peakSample) : 1.0f;
                const float limCoeff =
                    (desiredLimitGain < mLimiterGain) ? kLimiterAttackCoeff : kLimiterReleaseCoeff;
                mLimiterGain += limCoeff * (desiredLimitGain - mLimiterGain);

                left = std::clamp(left * mLimiterGain, -kLimiterCeiling, kLimiterCeiling);
                right = std::clamp(right * mLimiterGain, -kLimiterCeiling, kLimiterCeiling);

                out[(outOffset + i) * 2] = left;
                out[(outOffset + i) * 2 + 1] = right;

                blockPeakL = std::max(blockPeakL, std::fabs(left));
                blockPeakR = std::max(blockPeakR, std::fabs(right));
            }

            framesRemaining -= chunkFrames;
            outOffset += chunkFrames;
        }

        // Smooth meter ballistics (instant attack, smooth decay)
        const float prevL = mPeakLeft.load(std::memory_order_relaxed);
        const float prevR = mPeakRight.load(std::memory_order_relaxed);
        mPeakLeft.store(std::max(blockPeakL, prevL * 0.86f), std::memory_order_relaxed);
        mPeakRight.store(std::max(blockPeakR, prevR * 0.86f), std::memory_order_relaxed);

        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream * /*stream*/, oboe::Result error) override {
        LOGW("Oboe stream error after close: %s", oboe::convertToText(error));
        mIsRunning.store(false, std::memory_order_release);
        if (error == oboe::Result::ErrorDisconnected && !mRestarting.exchange(true)) {
            std::thread([this]() {
                start(mInputDeviceId, mOutputDeviceId);
                mRestarting.store(false);
            }).detach();
        }
    }

private:
    bool openInputStreamLocked(int32_t inputDeviceId, oboe::ChannelCount channels) {
        oboe::AudioStreamBuilder inBuilder;
        inBuilder.setDirection(oboe::Direction::Input)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setInputPreset(oboe::InputPreset::Unprocessed)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(channels)
            ->setSampleRate(kSampleRateInt)
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Best);

        if (inputDeviceId > 0) {
            inBuilder.setDeviceId(inputDeviceId);
        }

        oboe::Result res = inBuilder.openStream(mInputStream);
        if (res != oboe::Result::OK || !mInputStream) {
            LOGW("Input openStream(%dch) failed: %s",
                 static_cast<int>(channels),
                 oboe::convertToText(res));
            mInputStream.reset();
            return false;
        }
        return true;
    }

    void primeInputStreamLocked() {
        if (!mInputStream) return;
        // Drain up to 4 small blocks without blocking so input/output stay tightly aligned
        for (int i = 0; i < 4; ++i) {
            auto r = mInputStream->read(mInputScratch.data(), 128, 0);
            if (!r || r.value() <= 0) break;
        }
    }

    void stopLocked() {
        mIsRunning.store(false, std::memory_order_release);
        if (mOutputStream) {
            mOutputStream->requestStop();
            mOutputStream->close();
            mOutputStream.reset();
        }
        if (mInputStream) {
            mInputStream->requestStop();
            mInputStream->close();
            mInputStream.reset();
        }
        mPeakLeft.store(0.0f, std::memory_order_relaxed);
        mPeakRight.store(0.0f, std::memory_order_relaxed);
    }

    void resetDspState() {
        mHpf.reset();
        mEqLow.reset();
        mEqMid.reset();
        mEqHigh.reset();
        mReverb.reset();
        mGateGain = 0.0f;
        mGateOpen = false;
        mLimiterGain = 1.0f;
    }

    void updateEqCoefficients(float lowDb, float midDb, float highDb) {
        mEqLow.setLowShelf(150.0f, 0.7071f, lowDb, kSampleRate);
        mEqMid.setPeaking(1500.0f, 1.0f, midDb, kSampleRate);
        mEqHigh.setHighShelf(10000.0f, 0.7071f, highDb, kSampleRate);
    }

    // Envelope coefficients at 48kHz
    static constexpr float kGateAttackCoeff = 0.0206f;   // ~2ms
    static constexpr float kGateReleaseCoeff = 0.00026f; // ~80ms
    static constexpr float kLimiterAttackCoeff = 0.35f;  // sub-ms brickwall
    static constexpr float kLimiterReleaseCoeff = 0.001f;// ~20ms release

    std::mutex mStreamMutex;
    std::shared_ptr<oboe::AudioStream> mOutputStream;
    std::shared_ptr<oboe::AudioStream> mInputStream;
    int32_t mInputChannelCount = 2;
    int32_t mInputDeviceId = 0;
    int32_t mOutputDeviceId = 0;

    std::array<float, kMaxScratchFrames * 2> mInputScratch{};

    // DSP Nodes
    StereoBiquad mHpf;
    StereoBiquad mEqLow;
    StereoBiquad mEqMid;
    StereoBiquad mEqHigh;
    StereoReverb mReverb;

    float mGateGain = 0.0f;
    bool mGateOpen = false;
    float mLimiterGain = 1.0f;

    // Lock-free atomic parameters
    std::atomic<float> mMasterGain{1.0f};
    std::atomic<float> mTargetLowDb{0.0f};
    std::atomic<float> mTargetMidDb{0.0f};
    std::atomic<float> mTargetHighDb{0.0f};
    std::atomic<float> mReverbMix{0.20f};
    std::atomic<float> mStereoWidth{1.20f};
    std::atomic<bool> mNoiseGateEnabled{true};
    std::atomic<bool> mBypass{false};
    std::atomic<bool> mEqDirty{true};

    // Telemetry
    std::atomic<bool> mIsRunning{false};
    std::atomic<bool> mRestarting{false};
    std::atomic<float> mPeakLeft{0.0f};
    std::atomic<float> mPeakRight{0.0f};
    std::atomic<int32_t> mXRunCount{0};
};

LiveRspEngine gEngine;

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_audio_NativeDspBridge_nativeStartEngine(JNIEnv * /*env*/,
                                                         jobject /*thiz*/,
                                                         jint inputDeviceId,
                                                         jint outputDeviceId) {
    return gEngine.start(inputDeviceId, outputDeviceId) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_audio_NativeDspBridge_nativeStopEngine(JNIEnv * /*env*/, jobject /*thiz*/) {
    gEngine.stop();
}

JNIEXPORT void JNICALL
Java_com_example_audio_NativeDspBridge_nativeUpdateParameters(JNIEnv * /*env*/,
                                                              jobject /*thiz*/,
                                                              jfloat masterGain,
                                                              jfloat lowDb,
                                                              jfloat midDb,
                                                              jfloat highDb,
                                                              jfloat reverbMix,
                                                              jfloat stereoWidth,
                                                              jboolean noiseGateEnabled,
                                                              jboolean bypass) {
    gEngine.updateParameters(
        masterGain,
        lowDb,
        midDb,
        highDb,
        reverbMix,
        stereoWidth,
        noiseGateEnabled == JNI_TRUE,
        bypass == JNI_TRUE
    );
}

JNIEXPORT void JNICALL
Java_com_example_audio_NativeDspBridge_nativeGetMetrics(JNIEnv *env,
                                                        jobject /*thiz*/,
                                                        jfloatArray outMetrics) {
    if (!outMetrics || env->GetArrayLength(outMetrics) < 5) {
        return;
    }
    float metrics[5]{};
    gEngine.getMetrics(metrics);
    env->SetFloatArrayRegion(outMetrics, 0, 5, metrics);
}

JNIEXPORT jboolean JNICALL
Java_com_example_audio_NativeDspBridge_nativeIsRunning(JNIEnv * /*env*/, jobject /*thiz*/) {
    return gEngine.isRunning() ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
