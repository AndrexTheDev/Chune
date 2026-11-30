#include "YinPitchDetector.h"
#include <algorithm>
#include <cmath>

namespace chune::dsp {

void YinPitchDetector::prepare(float sampleRate, float minFreqHz, float maxFreqHz) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    decimation_ = (sampleRate_ >= 40000.0f) ? 2 : 1;
    decimatedRate_ = sampleRate_ / static_cast<float>(decimation_);

    const float safeMinHz = clampf(minFreqHz, 50.0f, 300.0f);
    const float safeMaxHz = clampf(maxFreqHz, safeMinHz + 100.0f, 1500.0f);

    tauMin_ = std::max(4, static_cast<int32_t>(std::floor(decimatedRate_ / safeMaxHz)));
    tauMax_ = std::max(tauMin_ + 16, static_cast<int32_t>(std::ceil(decimatedRate_ / safeMinHz)));

    // Integration window W covers ~1.5x max pitch period (~23 ms at 65 Hz -> 552 decimated samples)
    // Total lookback needed is windowSize_ + tauMax_ (~38 ms total)
    windowSize_ = std::max(tauMax_ + 64, static_cast<int32_t>(decimatedRate_ * 0.024f));
    hopDecimated_ = std::max(16, static_cast<int32_t>(decimatedRate_ * 0.00267f)); // ~2.67 ms hop

    const int32_t requiredTotal = windowSize_ + tauMax_ + 32;
    ringSize_ = 1;
    while (ringSize_ < requiredTotal) {
        ringSize_ <<= 1;
    }
    ringMask_ = ringSize_ - 1;

    ringBuffer_.assign(static_cast<size_t>(ringSize_), 0.0f);
    analysisFrame_.assign(static_cast<size_t>(windowSize_ + tauMax_ + 4), 0.0f);
    yinBuffer_.assign(static_cast<size_t>(tauMax_ + 4), 0.0f);

    // Anti-aliasing + harmonic focus low-pass at 2.2 kHz (vocals f0 <= 1 kHz; keeping 1st-3rd harmonics clean)
    preLowPass_.setLowPass(sampleRate_, std::min(2400.0f, decimatedRate_ * 0.42f), 0.707f);
    reset();
}

void YinPitchDetector::reset() {
    std::fill(ringBuffer_.begin(), ringBuffer_.end(), 0.0f);
    std::fill(analysisFrame_.begin(), analysisFrame_.end(), 0.0f);
    std::fill(yinBuffer_.begin(), yinBuffer_.end(), 0.0f);
    preLowPass_.reset();
    writePos_ = 0;
    samplesSinceLastHop_ = 0;
    decimateCounter_ = 0;
    medianHistory_ = {0.0f, 0.0f, 0.0f};
    voicedStreak_ = 0;
    unvoicedStreak_ = 0;
    latestEstimate_ = PitchEstimate{};
}

PitchEstimate YinPitchDetector::processBlock(const float* samples, int32_t numFrames) {
    if (!samples || numFrames <= 0) {
        return latestEstimate_;
    }

    for (int32_t i = 0; i < numFrames; ++i) {
        const float filtered = preLowPass_.process(samples[i]);
        decimateCounter_++;
        if (decimateCounter_ >= decimation_) {
            decimateCounter_ = 0;
            ringBuffer_[writePos_ & ringMask_] = filtered;
            writePos_++;
            samplesSinceLastHop_++;

            if (samplesSinceLastHop_ >= hopDecimated_) {
                samplesSinceLastHop_ = 0;
                latestEstimate_ = computeYin();
            }
        }
    }

    return latestEstimate_;
}

float YinPitchDetector::applyMedian3(float f0) {
    medianHistory_[0] = medianHistory_[1];
    medianHistory_[1] = medianHistory_[2];
    medianHistory_[2] = f0;

    float a = medianHistory_[0];
    float b = medianHistory_[1];
    float c = medianHistory_[2];
    if (a <= 0.0f || b <= 0.0f) {
        return c;
    }
    if (a > b) std::swap(a, b);
    if (b > c) std::swap(b, c);
    if (a > b) std::swap(a, b);
    return b;
}

PitchEstimate YinPitchDetector::computeYin() {
    const int32_t totalLen = windowSize_ + tauMax_;
    const int32_t startPos = writePos_ - totalLen;

    float energy = 0.0f;
    for (int32_t i = 0; i < totalLen; ++i) {
        const float s = ringBuffer_[(startPos + i) & ringMask_];
        analysisFrame_[i] = s;
        if (i >= tauMax_) {
            energy += s * s;
        }
    }

    const float rms = std::sqrt(energy / static_cast<float>(windowSize_));
    if (rms < 0.0012f) { // Below -58 dBFS -> unvoiced silence
        unvoicedStreak_++;
        if (unvoicedStreak_ >= 2) {
            voicedStreak_ = 0;
            medianHistory_ = {0.0f, 0.0f, 0.0f};
            return PitchEstimate{0.0f, 0.0f, false};
        }
        return latestEstimate_;
    }

    // Step 1 & 2: Squared Difference Function d(tau) + Cumulative Mean Normalized Difference d'(tau)
    yinBuffer_[0] = 1.0f;
    float runningSum = 0.0f;

    const float* __restrict x = analysisFrame_.data();
    const int32_t W = windowSize_;

    for (int32_t tau = 1; tau <= tauMax_; ++tau) {
        float sumSq = 0.0f;
        const float* __restrict xTau = x + tau;
        // Compiler auto-vectorizes this tight inner loop cleanly with NEON / AVX2
        for (int32_t j = 0; j < W; ++j) {
            const float diff = x[j] - xTau[j];
            sumSq += diff * diff;
        }
        runningSum += sumSq;
        yinBuffer_[tau] = (runningSum > 1e-12f)
            ? (sumSq * static_cast<float>(tau) / runningSum)
            : 1.0f;
    }

    // Step 3: Absolute Threshold Search — find first local minimum below yinThreshold_
    int32_t tauEstimate = -1;
    for (int32_t tau = tauMin_; tau <= tauMax_; ++tau) {
        if (yinBuffer_[tau] < yinThreshold_) {
            while (tau + 1 <= tauMax_ && yinBuffer_[tau + 1] < yinBuffer_[tau]) {
                ++tau;
            }
            tauEstimate = tau;
            break;
        }
    }

    // Fallback global minimum check if voice is slightly breathy (< 0.28)
    if (tauEstimate < 0) {
        int32_t bestTau = tauMin_;
        float bestVal = yinBuffer_[tauMin_];
        for (int32_t tau = tauMin_ + 1; tau <= tauMax_; ++tau) {
            if (yinBuffer_[tau] < bestVal) {
                bestVal = yinBuffer_[tau];
                bestTau = tau;
            }
        }
        if (bestVal < yinThreshold_ * 1.65f && bestTau > tauMin_ && bestTau < tauMax_) {
            tauEstimate = bestTau;
        }
    }

    if (tauEstimate < 0) {
        unvoicedStreak_++;
        if (unvoicedStreak_ >= 3) {
            voicedStreak_ = 0;
            medianHistory_ = {0.0f, 0.0f, 0.0f};
            return PitchEstimate{0.0f, 0.0f, false};
        }
        // Brief 1-2 hop dropout inside a vowel: hold last pitch gently with decayed confidence
        PitchEstimate held = latestEstimate_;
        held.confidence *= 0.7f;
        return held;
    }

    // Step 4: Parabolic Interpolation around tauEstimate for sub-sample (< 1 cent) precision
    float refinedTau = static_cast<float>(tauEstimate);
    if (tauEstimate > 1 && tauEstimate < tauMax_) {
        const float s0 = yinBuffer_[tauEstimate - 1];
        const float s1 = yinBuffer_[tauEstimate];
        const float s2 = yinBuffer_[tauEstimate + 1];
        const float denom = 2.0f * (2.0f * s1 - s2 - s0);
        if (std::fabs(denom) > 1e-9f) {
            const float delta = (s2 - s0) / denom;
            if (std::fabs(delta) < 1.0f) {
                refinedTau += delta;
            }
        }
    }

    const float rawHz = decimatedRate_ / refinedTau;
    const float aperiodicity = clampf(yinBuffer_[tauEstimate], 0.0f, 1.0f);
    const float confidence = clampf(1.0f - aperiodicity, 0.0f, 1.0f);

    unvoicedStreak_ = 0;
    voicedStreak_++;

    // Require 2 agreeing voiced hops at onset to suppress transient consonant clicks
    if (voicedStreak_ < 2) {
        medianHistory_[2] = rawHz;
        return PitchEstimate{rawHz, confidence * 0.5f, false};
    }

    const float smoothedHz = applyMedian3(rawHz);
    return PitchEstimate{smoothedHz, confidence, true};
}

} // namespace chune::dsp
