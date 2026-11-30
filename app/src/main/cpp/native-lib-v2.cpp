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
        const float output = *(buffer.data() + index);
        filterStore = flushDenormal(output * damp2 + filterStore * damp1);
        *(buffer.data() + index) = flushDenormal(input + filterStore * feedback);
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
        const float bufOut = *(buffer.data() + index);
        const float output = -input + bufOut;
        *(buffer.data() + index) = flushDenormal(input + bufOut * kFeedback);
        if (++index >= size) {
            index = 0;
        }
        return output;
    }
};

class StereoVocalEffect {
public:
    StereoVocalEffect() {
        combL1.configure(1217);
        combL2.configure(1399);
        combL3.configure(1553);
        combL4.configure(1709);

        combR1.configure(1217 + 37);
        combR2.configure(1399 + 37);
        combR3.configure(1553 + 37);
        combR4.configure(1709 + 37);

        allpassL1.configure(241);
        allpassL2.configure(577);

        allpassR1.configure(241 + 29);
        allpassR2.configure(577 + 29);

        reset();
    }

    void reset() {
        combL1.reset(); combL2.reset(); combL3.reset(); combL4.reset();
        combR1.reset(); combR2.reset(); combR3.reset(); combR4.reset();
        allpassL1.reset(); allpassL2.reset();
        allpassR1.reset(); allpassR2.reset();
        echoBufferL.fill(0.0f);
        echoBufferR.fill(0.0f);
        echoIdx = 0;
    }

    inline void processStereo(float &left, float &right, float effectMix) {
        if (effectMix <= 0.001f) {
            return;
        }

        constexpr size_t kDelayL = 10080;
        constexpr size_t kDelayR = 11280;
        const size_t readIdxL = (echoIdx + kMaxEchoSamples - kDelayL) % kMaxEchoSamples;
        const size_t readIdxR = (echoIdx + kMaxEchoSamples - kDelayR) % kMaxEchoSamples;

        const float echoOutL = *(echoBufferL.data() + readIdxL);
        const float echoOutR = *(echoBufferR.data() + readIdxR);

        const float echoFeedback = 0.34f * std::min(effectMix * 1.4f, 1.0f);
        *(echoBufferL.data() + echoIdx) = flushDenormal(left + echoOutR * echoFeedback);
        *(echoBufferR.data() + echoIdx) = flushDenormal(right + echoOutL * echoFeedback);

        if (++echoIdx >= kMaxEchoSamples) {
            echoIdx = 0;
        }

        const float revIn = ((left + right) * 0.5f + (echoOutL + echoOutR) * 0.25f) * 0.11f;
        float wetL = combL1.process(revIn) + combL2.process(revIn) + combL3.process(revIn) + combL4.process(revIn);
        float wetR = combR1.process(revIn) + combR2.process(revIn) + combR3.process(revIn) + combR4.process(revIn);

        wetL = allpassL2.process(allpassL1.process(wetL));
        wetR = allpassR2.process(allpassR1.process(wetR));

        const float echoWet = effectMix * 0.42f;
        const float reverbWet = effectMix * 0.95f;

        left = left + (echoOutL * echoWet) + (wetL * reverbWet);
        right = right + (echoOutR * echoWet) + (wetR * reverbWet);
    }

private:
    static constexpr size_t kMaxEchoSamples = 14400;
    std::array<float, kMaxEchoSamples> echoBufferL{};
    std::array<float, kMaxEchoSamples> echoBufferR{};
    size_t echoIdx = 0;

    CombFilter<1900> combL1, combL2, combL3, combL4;
    CombFilter<1900> combR1, combR2, combR3, combR4;
    AllpassFilter<700> allpassL1, allpassL2;
    AllpassFilter<700> allpassR1, allpassR2;
};

class LiveRspEngine : public oboe::AudioStreamDataCallback,
                      public oboe::AudioStreamErrorCallback {
public:
    LiveRspEngine() {
        mHpf.setHighPass(80.0f, 0.7071f, kSampleRate);
        updateEqCoefficients(1.0f, 1.5f, -0.5f, 1.5f, 2.5f, 3.0f, 2.0f);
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

        if (!openOutputStreamLocked(outputDeviceId, oboe::SharingMode::Exclusive)) {
            if (!openOutputStreamLocked(outputDeviceId, oboe::SharingMode::Shared)) {
                return false;
            }
        }

        const int32_t framesPerBurst = mOutputStream->getFramesPerBurst();
        if (framesPerBurst > 0) {
            mOutputStream->setBufferSizeInFrames(framesPerBurst * 2);
        }

         bool inputOpened = openInputStreamLocked(inputDeviceId, oboe::ChannelCount::Stereo, oboe::SharingMode::Exclusive);
        if (!inputOpened) inputOpened = openInputStreamLocked(inputDeviceId, oboe::ChannelCount::Mono, oboe::SharingMode::Exclusive);
        if (!inputOpened) inputOpened = openInputStreamLocked(inputDeviceId, oboe::ChannelCount::Stereo, oboe::SharingMode::Shared);
             if (!inputOpened or !mInputStream) {
            mOutputStream->close();
            mOutputStream.reset();
            return false;
        }

        mInputChannelCount = mInputStream->getChannelCount();
        const int32_t inBurst = mInputStream->getFramesPerBurst();
        if (inBurst > 0) {
            mInputStream->setBufferSizeInFrames(inBurst * 2);
        }

        if (mInputStream->requestStart() != oboe::Result::OK) {
            stopLocked();
            return false;
        }

        primeInputStreamLocked();

        if (mOutputStream->requestStart() != oboe::Result::OK) {
            stopLocked();
            return false;
        }

        mIsRunning.store(true, std::memory_order_release);
        return true;
    }

    void stop() {
        std::lock_guard<std::mutex> lock(mStreamMutex);
        stopLocked();
    }

    void updateParameters(float masterGain, float eq63HzDb, float eq160HzDb,
                          float eq400HzDb, float eq1kHzDb, float eq2_5kHzDb,
                          float eq6_3kHzDb, float eq16kHzDb, float reverbMix,
                          float stereoWidth, bool noiseGateEnabled,
                          bool bypass, bool /*monitorEnabled*/) {
        mMasterGain.store(std::clamp(masterGain, 0.0f, 2.5f));
        mEq63Db.store(std::clamp(eq63HzDb, -12.0f, 12.0f));
        mEq160Db.store(std::clamp(eq160HzDb, -12.0f, 12.0f));
        mEq400Db.store(std::clamp(eq400HzDb, -12.0f, 12.0f));
        mEq1kDb.store(std::clamp(eq1kHzDb, -12.0f, 12.0f));
        mEq2_5kDb.store(std::clamp(eq2_5kHzDb, -12.0f, 12.0f));
        mEq6_3kDb.store(std::clamp(eq6_3kHzDb, -12.0f, 12.0f));
        mEq16kDb.store(std::clamp(eq16kHzDb, -12.0f, 12.0f));
        mReverbMix.store(std::clamp(reverbMix, 0.0f, 0.85f));
        mStereoWidth.store(std::clamp(stereoWidth, 1.0f, 1.50f));
        mNoiseGateEnabled.store(noiseGateEnabled);
        mBypass.store(bypass);
        mEqDirty.store(true);
    }

    void getMetrics(float *outArray) {
        *(outArray + 0) = mPeakLeft.load();
        *(outArray + 1) = mPeakRight.load();
        *(outArray + 2) = mIsRunning.load() ? 1.0f : 0.0f;
        *(outArray + 3) = kSampleRate;
        *(outArray + 4) = static_cast<float>(mXRunCount.load());
    }

    bool isRunning() const { return mIsRunning.load(); }
        if (!inputOpened or !mInputStream) {
            mOutputStream->close();
            mOutputStream.reset();
            return false;
        }

        mInputChannelCount = mInputStream->getChannelCount();
        const int32_t inBurst = mInputStream->getFramesPerBurst();
        if (inBurst > 0) {
            mInputStream->setBufferSizeInFrames(inBurst * 2);
        }

        if (mInputStream->requestStart() != oboe::Result::OK) {
            stopLocked();
            return false;
        }

        primeInputStreamLocked();

        if (mOutputStream->requestStart() != oboe::Result::OK) {
            stopLocked();
            return false;
        }

        mIsRunning.store(true, std::memory_order_release);
        return true;
    }

    void stop() {
        std::lock_guard<std::mutex> lock(mStreamMutex);
        stopLocked();
    }

    void updateParameters(float masterGain, float eq63HzDb, float eq160HzDb,
                          float eq400HzDb, float eq1kHzDb, float eq2_5kHzDb,
                          float eq6_3kHzDb, float eq16kHzDb, float reverbMix,
                          float stereoWidth, bool noiseGateEnabled,
                          bool bypass, bool /*monitorEnabled*/) {
        mMasterGain.store(std::clamp(masterGain, 0.0f, 2.5f));
        mEq63Db.store(std::clamp(eq63HzDb, -12.0f, 12.0f));
        mEq160Db.store(std::clamp(eq160HzDb, -12.0f, 12.0f));
        mEq400Db.store(std::clamp(eq400HzDb, -12.0f, 12.0f));
        mEq1kDb.store(std::clamp(eq1kHzDb, -12.0f, 12.0f));
        mEq2_5kDb.store(std::clamp(eq2_5kHzDb, -12.0f, 12.0f));
        mEq6_3kDb.store(std::clamp(eq6_3kHzDb, -12.0f, 12.0f));
        mEq16kDb.store(std::clamp(eq16kHzDb, -12.0f, 12.0f));
        mReverbMix.store(std::clamp(reverbMix, 0.0f, 0.85f));
        mStereoWidth.store(std::clamp(stereoWidth, 1.0f, 1.50f));
        mNoiseGateEnabled.store(noiseGateEnabled);
        mBypass.store(bypass);
        mEqDirty.store(true);
    }

    void getMetrics(float *outArray) {
        *(outArray + 0) = mPeakLeft.load();
        *(outArray + 1) = mPeakRight.load();
        *(outArray + 2) = mIsRunning.load() ? 1.0f : 0.0f;
        *(outArray + 3) = kSampleRate;
        *(outArray + 4) = static_cast<float>(mXRunCount.load());
    }

    bool isRunning() const { return mIsRunning.load(); }
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *, void *audioData, int32_t numFrames) override {
        auto *out = static_cast<float *>(audioData);
        if (!mInputStream or numFrames <= 0) {
            std::memset(out, 0, static_cast<size_t>(numFrames) * 2 * sizeof(float));
            return oboe::DataCallbackResult::Continue;
        }

        if (mEqDirty.exchange(false)) {
            updateEqCoefficients(mEq63Db.load(), mEq160Db.load(), mEq400Db.load(),
                                 mEq1kDb.load(), mEq2_5kDb.load(), mEq6_3kDb.load(), mEq16kDb.load());
        }

        const float masterGain = mMasterGain.load(), reverbMix = mReverbMix.load(), stereoWidth = mStereoWidth.load();
        const bool gateEnabled = mNoiseGateEnabled.load(), bypass = mBypass.load();
        const int32_t inCh = mInputChannelCount;

        int32_t availableFrames = mInputStream->getAvailableFrames();
        if (availableFrames > numFrames * 3) {
            int32_t toDrop = availableFrames - numFrames;
            while (toDrop > 0) {
                auto r = mInputStream->read(mInputScratch.data(), std::min(toDrop, kMaxScratchFrames), 0);
                if (!r or r.value() <= 0) break;
                toDrop -= r.value();
            }
        }

        int32_t framesRemaining = numFrames, outOffset = 0;
        float blockPeakL = 0.0f, blockPeakR = 0.0f;

        while (framesRemaining > 0) {
            const int32_t chunkFrames = std::min(framesRemaining, kMaxScratchFrames);
            auto readRes = mInputStream->read(mInputScratch.data(), chunkFrames, 0);
            int32_t framesRead = readRes ? readRes.value() : 0;

            if (framesRead < chunkFrames) {
                std::memset(mInputScratch.data() + framesRead * inCh, 0, (chunkFrames - framesRead) * inCh * sizeof(float));
                if (framesRead == 0) mXRunCount.fetch_add(1);
            }

            const float *scratchPtr = mInputScratch.data();
            for (int32_t i = 0; i < chunkFrames; ++i) {
                float left = (inCh == 2) ? *(scratchPtr + i * 2) : *(scratchPtr + i);
                float right = (inCh == 2) ? *(scratchPtr + i * 2 + 1) : left;

                if (!bypass) {
                    if (gateEnabled) {
                        const float det = std::max(std::fabs(left), std::fabs(right));
                        if (det >= kNoiseGateOpenThreshold) mGateOpen = true;
                        else if (det < kNoiseGateCloseThreshold) mGateOpen = false;
                        const float tgt = mGateOpen ? 1.0f : 0.0f;
                        mGateGain += ((tgt > mGateGain) ? kGateAttackCoeff : kGateReleaseCoeff) * (tgt - mGateGain);
                        left *= mGateGain; right *= mGateGain;
                    }

                    mHpf.processStereo(left, right);
                    mEq63.processStereo(left, right); mEq160.processStereo(left, right); mEq400.processStereo(left, right);
                    mEq1k.processStereo(left, right); mEq2_5k.processStereo(left, right); mEq6_3k.processStereo(left, right);
                    mEq16k.processStereo(left, right);
                    mVocalEffect.processStereo(left, right, reverbMix);

                    if (stereoWidth > 1.001f) {
                        const float mid = 0.5f * (left + right);
                        const float side = 0.5f * (left - right) * stereoWidth;
                        left = mid + side; right = mid - side;
                    }
                }

                left *= masterGain; right *= masterGain;
                const float pk = std::max(std::fabs(left), std::fabs(right));
                const float dLim = (pk > kLimiterCeiling) ? (kLimiterCeiling / pk) : 1.0f;
                mLimiterGain += ((dLim < mLimiterGain) ? kLimiterAttackCoeff : kLimiterReleaseCoeff) * (dLim - mLimiterGain);
                left = std::clamp(left * mLimiterGain, -kLimiterCeiling, kLimiterCeiling);
                right = std::clamp(right * mLimiterGain, -kLimiterCeiling, kLimiterCeiling);

                *(out + (outOffset + i) * 2) = left;
                *(out + (outOffset + i) * 2 + 1) = right;
                blockPeakL = std::max(blockPeakL, std::fabs(left));
                blockPeakR = std::max(blockPeakR, std::fabs(right));
            }
            framesRemaining -= chunkFrames; outOffset += chunkFrames;
        }

        mPeakLeft.store(std::max(blockPeakL, mPeakLeft.load() * 0.86f));
        mPeakRight.store(std::max(blockPeakR, mPeakRight.load() * 0.86f));
        return oboe::DataCallbackResult::Continue;
    }
    void onErrorAfterClose(oboe::AudioStream *, oboe::Result error) override {
        mIsRunning.store(false, std::memory_order_release);
        if (error == oboe::Result::ErrorDisconnected and !mRestarting.exchange(true)) {
            std::thread([this]() {
                start(mInputDeviceId, mOutputDeviceId);
                mRestarting.store(false);
            }).detach();
        }
    }

private:
    bool openOutputStreamLocked(int32_t outputDeviceId, oboe::SharingMode sharingMode) {
        oboe::AudioStreamBuilder outBuilder;
        outBuilder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(sharingMode)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setSampleRate(kSampleRateInt)
            ->setDataCallback(this)
            ->setErrorCallback(this);
        if (outputDeviceId > 0) outBuilder.setDeviceId(outputDeviceId);
        return (outBuilder.openStream(mOutputStream) == oboe::Result::OK and mOutputStream);
    }

    bool openInputStreamLocked(int32_t inputDeviceId, oboe::ChannelCount channels, oboe::SharingMode sharingMode) {
        oboe::AudioStreamBuilder inBuilder;
        inBuilder.setDirection(oboe::Direction::Input)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(sharingMode)
            ->setInputPreset(oboe::InputPreset::Unprocessed)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(channels)
            ->setSampleRate(kSampleRateInt);
        if (inputDeviceId > 0) inBuilder.setDeviceId(inputDeviceId);
        return (inBuilder.openStream(mInputStream) == oboe::Result::OK and mInputStream);
    }

    void primeInputStreamLocked() {
        if (!mInputStream) return;
        for (int i = 0; i < 8; ++i) {
            auto r = mInputStream->read(mInputScratch.data(), 256, 0);
            if (!r or r.value() <= 0) break;
        }
    }

    void stopLocked() {
        mIsRunning.store(false, std::memory_order_release);
        if (mOutputStream) { mOutputStream->requestStop(); mOutputStream->close(); mOutputStream.reset(); }
        if (mInputStream) { mInputStream->requestStop(); mInputStream->close(); mInputStream.reset(); }
        mPeakLeft.store(0.0f); mPeakRight.store(0.0f);
    }

    void resetDspState() {
        mHpf.reset(); mEq63.reset(); mEq160.reset(); mEq400.reset();
        mEq1k.reset(); mEq2_5k.reset(); mEq6_3k.reset(); mEq16k.reset();
        mVocalEffect.reset(); mGateGain = 0.0f; mGateOpen = false; mLimiterGain = 1.0f;
    }

    void updateEqCoefficients(float b63, float b160, float b400, float b1k, float b2_5k, float b6_3k, float b16k) {
        mEq63.setLowShelf(63.0f, 0.7071f, b63, kSampleRate);
        mEq160.setPeaking(160.0f, 1.4f, b160, kSampleRate);
        mEq400.setPeaking(400.0f, 1.4f, b400, kSampleRate);
        mEq1k.setPeaking(1000.0f, 1.4f, b1k, kSampleRate);
        mEq2_5k.setPeaking(2500.0f, 1.4f, b2_5k, kSampleRate);
        mEq6_3k.setPeaking(6300.0f, 1.4f, b6_3k, kSampleRate);
        mEq16k.setHighShelf(16000.0f, 0.7071f, b16k, kSampleRate);
    }

    static constexpr float kGateAttackCoeff = 0.0206f;
    static constexpr float kGateReleaseCoeff = 0.00026f;
    static constexpr float kLimiterAttackCoeff = 0.35f;
    static constexpr float kLimiterReleaseCoeff = 0.001f;

    std::mutex mStreamMutex;
    std::shared_ptr<oboe::AudioStream> mOutputStream, mInputStream;
    int32_t mInputChannelCount = 2, mInputDeviceId = 0, mOutputDeviceId = 0;
    std::array<float, kMaxScratchFrames * 2> mScratch{};
    std::array<float, kMaxScratchFrames * 2> mInputScratch{};
    StereoBiquad mHpf, mEq63, mEq160, mEq400, mEq1k, mEq2_5k, mEq6_3k, mEq16k;
    StereoVocalEffect mEffect, mVocalEffect;
    float mGateGain = 0.0f, mLimiterGain = 1.0f;
    bool mGateOpen = false;
    std::atomic<float> mMasterGain{1.0f}, mEq63Db{1.0f}, mEq160Db{1.5f}, mEq400Db{-0.5f};
    std::atomic<float> mEq1kDb{1.5f}, mEq2_5kDb{2.5f}, mEq6_3kDb{3.0f}, mEq16kDb{2.0f};
    std::atomic<float> mReverbMix{0.35f}, mStereoWidth{1.25f};
    std::atomic<bool> mNoiseGateEnabled{true}, mBypass{false}, mEqDirty{true};
    std::atomic<bool> mIsRunning{false}, mRestarting{false};
    std::atomic<float> mPeakLeft{0.0f}, mPeakRight{0.0f};
    std::atomic<int32_t> mXRunCount{0};
};

LiveRspEngine gEngine;
} // namespace

extern "C" {
JNIEXPORT jboolean JNICALL Java_com_example_audio_NativeDspBridge_nativeStartEngine(JNIEnv *, jobject, jint inId, jint outId) {
    return gEngine.start(inId, outId) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT void JNICALL Java_com_example_audio_NativeDspBridge_nativeStopEngine(JNIEnv *, jobject) { gEngine.stop(); }
JNIEXPORT void JNICALL Java_com_example_audio_NativeDspBridge_nativeUpdateParameters(
    JNIEnv *, jobject, jfloat gain, jfloat b63, jfloat b160, jfloat b400, jfloat b1k,
    jfloat b2_5k, jfloat b6_3k, jfloat b16k, jfloat rev, jfloat width, jboolean gate, jboolean bypass, jboolean mon) {
    gEngine.updateParameters(gain, b63, b160, b400, b1k, b2_5k, b6_3k, b16k, rev, width, gate == JNI_TRUE, bypass == JNI_TRUE, mon == JNI_TRUE);
}
JNIEXPORT void JNICALL Java_com_example_audio_NativeDspBridge_nativeGetMetrics(JNIEnv *env, jobject, jfloatArray out) {
    if (!out or env->GetArrayLength(out) < 5) return;
    std::array<float, 5> m{}; gEngine.getMetrics(m.data());
    env->SetFloatArrayRegion(out, 0, 5, m.data());
}
JNIEXPORT jboolean JNICALL Java_com_example_audio_NativeDspBridge_nativeIsRunning(JNIEnv *, jobject) {
    return gEngine.isRunning() ? JNI_TRUE : JNI_FALSE;
}
}
