#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include "FastFft.h"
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
 * Real-Time FFT-Accelerated Probabilistic YIN (pYIN) Fundamental Frequency (f0) Detector.
 * References:
 *  - de Cheveigné & Kawahara (2002), "YIN, a fundamental frequency estimator for speech and music"
 *  - Mauch & Dixon (2014), "pYIN: A Fundamental Frequency Estimator Using Probabilistic Threshold Distributions"
 *
 * v2.0 Upgrades:
 *  - O(N log N) Wiener-Khinchin FFT cross-correlation (+ ARM NEON complex multiply)
 *  - Multi-candidate probabilistic threshold weighting + sub-harmonic / octave-jump continuity prior
 *  - Pre-allocates 100% of buffers during prepare() for zero heap churn on the audio thread
 */
class YinPitchDetector {
public:
    void prepare(float sampleRate, float minFreqHz = 60.0f, float maxFreqHz = 1050.0f);
    void reset();

    void setVoicingThreshold(float yinThreshold) {
        yinThreshold_ = clampf(yinThreshold, 0.05f, 0.35f);
    }

    PitchEstimate processBlock(const float* samples, int32_t numFrames);

    PitchEstimate getLatestEstimate() const { return latestEstimate_; }

private:
    PitchEstimate computePyin();
    float refineTauParabolic(int32_t tau) const;
    float applyMedian3(float f0);

    float sampleRate_ = 48000.0f;
    int32_t decimation_ = 2;
    float decimatedRate_ = 24000.0f;

    int32_t ringSize_ = 2048;
    int32_t ringMask_ = 2047;
    int32_t writePos_ = 0;

    int32_t windowSize_ = 600;
    int32_t tauMin_ = 22;
    int32_t tauMax_ = 400;
    int32_t hopDecimated_ = 64; // ~2.67 ms @ 24 kHz
    int32_t samplesSinceLastHop_ = 0;
    int32_t decimateCounter_ = 0;

    float yinThreshold_ = 0.15f;

    BiquadFilter preLowPass_;
    FastFft fft_;
    std::vector<float> ringBuffer_;
    std::vector<float> analysisFrame_;
    std::vector<float> prefixSq_;
    std::vector<float> corrBuffer_;
    std::vector<float> workBRe_;
    std::vector<float> workBIm_;
    std::vector<float> yinBuffer_;

    std::array<float, 3> medianHistory_{0.0f, 0.0f, 0.0f};
    float trackedMidi_ = 0.0f;
    int32_t voicedStreak_ = 0;
    int32_t unvoicedStreak_ = 0;
    PitchEstimate latestEstimate_{};
};

} // namespace chune::dsp
