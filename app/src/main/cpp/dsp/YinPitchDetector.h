#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include <array>
#include <cstdint>
#include <vector>

namespace chune::dsp {

struct PitchEstimate {
    float frequencyHz = 0.0f;
    float confidence = 0.0f;  // 0.0 (unvoiced/noise) -> 1.0 (pure periodic vocal)
    bool voiced = false;
};

/**
 * Real-Time Decimated YIN Fundamental Frequency (f0) Detector.
 * Reference: de Cheveigné & Kawahara (2002), "YIN, a fundamental frequency estimator for speech and music".
 *
 * Pre-allocates all buffers during prepare() for strictly lock-free, allocation-free
 * execution on the Oboe real-time callback thread.
 */
class YinPitchDetector {
public:
    void prepare(float sampleRate, float minFreqHz = 65.0f, float maxFreqHz = 1000.0f);
    void reset();

    void setVoicingThreshold(float yinThreshold) {
        yinThreshold_ = clampf(yinThreshold, 0.05f, 0.35f);
    }

    // Feed incoming mono samples; updates pitch estimate every hop interval (~2.67 ms)
    PitchEstimate processBlock(const float* samples, int32_t numFrames);

    PitchEstimate getLatestEstimate() const { return latestEstimate_; }

private:
    PitchEstimate computeYin();
    float applyMedian3(float f0);

    float sampleRate_ = 48000.0f;
    int32_t decimation_ = 2;
    float decimatedRate_ = 24000.0f;

    int32_t ringSize_ = 2048;
    int32_t ringMask_ = 2047;
    int32_t writePos_ = 0;

    int32_t windowSize_ = 768; // Half-window integration length W (~32ms @ 24kHz; supports 65Hz)
    int32_t tauMin_ = 24;
    int32_t tauMax_ = 369;
    int32_t hopDecimated_ = 64; // ~2.67 ms @ 24 kHz
    int32_t samplesSinceLastHop_ = 0;
    int32_t decimateCounter_ = 0;

    float yinThreshold_ = 0.15f;

    BiquadFilter preLowPass_;
    std::vector<float> ringBuffer_;
    std::vector<float> analysisFrame_;
    std::vector<float> yinBuffer_;

    std::array<float, 3> medianHistory_{0.0f, 0.0f, 0.0f};
    int32_t voicedStreak_ = 0;
    int32_t unvoicedStreak_ = 0;
    PitchEstimate latestEstimate_{};
};

} // namespace chune::dsp
