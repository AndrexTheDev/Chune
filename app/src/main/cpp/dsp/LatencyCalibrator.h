#pragma once

#include "DspMath.h"
#include <atomic>
#include <cmath>
#include <cstdint>
#include <vector>

namespace chune::dsp {

/**
 * LatencyCalibrator (v2.1)
 * Zero-allocation Acoustic / Electrical Matched-Filter Chirp Loopback Calibrator.
 *
 * Emits 3 logarithmic sine sweeps (800 Hz -> 4200 Hz, 32 ms each, spaced 260 ms apart)
 * into the output stream while capturing a 1.1-second window from the microphone input.
 * Cross-correlates the captured mic buffer against the exact analytical chirp template
 * to measure the true physical DAC -> Headphones/Air -> Mic -> ADC round-trip latency
 * in milliseconds with sub-millisecond precision!
 */
class LatencyCalibrator {
public:
    void prepare(float sampleRate) {
        sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
        chirpLenSamples_ = static_cast<int32_t>(sampleRate_ * 0.032f); // 32 ms chirp
        captureCapacity_ = static_cast<int32_t>(sampleRate_ * 1.15f);  // 1.15 s total window

        chirpTemplate_.resize(static_cast<size_t>(chirpLenSamples_));
        const double f1 = 800.0;
        const double f2 = 4200.0;
        const double dur = static_cast<double>(chirpLenSamples_) / static_cast<double>(sampleRate_);
        const double k = std::log(f2 / f1) / dur;

        for (int32_t n = 0; n < chirpLenSamples_; ++n) {
            const double t = static_cast<double>(n) / static_cast<double>(sampleRate_);
            const double phase = kTwoPi * f1 * (std::exp(k * t) - 1.0) / k;
            const double hann = 0.5 * (1.0 - std::cos(kTwoPi * static_cast<double>(n) /
                                                      static_cast<double>(chirpLenSamples_ - 1)));
            chirpTemplate_[n] = static_cast<float>(0.55 * hann * std::sin(phase));
        }

        capturedMic_.assign(static_cast<size_t>(captureCapacity_), 0.0f);
        emittedRef_.assign(static_cast<size_t>(captureCapacity_), 0.0f);

        // Pre-fill emitted reference with 3 chirps at t = 40ms, 340ms, 640ms
        const int32_t pulseOffsetsMs[3] = {40, 340, 640};
        for (int32_t ms : pulseOffsetsMs) {
            const int32_t startIdx = static_cast<int32_t>((static_cast<float>(ms) * 0.001f) * sampleRate_);
            for (int32_t i = 0; i < chirpLenSamples_ && (startIdx + i) < captureCapacity_; ++i) {
                emittedRef_[startIdx + i] = chirpTemplate_[i];
            }
        }
        reset();
    }

    void reset() {
        isActive_.store(false, std::memory_order_release);
        hasResult_.store(false, std::memory_order_release);
        cursor_ = 0;
    }

    void triggerCalibration() {
        cursor_ = 0;
        hasResult_.store(false, std::memory_order_release);
        isActive_.store(true, std::memory_order_release);
    }

    bool isActive() const { return isActive_.load(std::memory_order_acquire); }
    bool hasResult() const { return hasResult_.load(std::memory_order_acquire); }
    float getMeasuredLatencyMs() const { return measuredLatencyMs_.load(std::memory_order_acquire); }
    float getConfidence() const { return measuredConfidence_.load(std::memory_order_acquire); }

    // Called inside real-time audio callback when isActive() == true (zero allocations!)
    void processCallback(const float* monoMicIn,
                         int32_t numInputFrames,
                         float* stereoOutInterleaved,
                         int32_t outputChannels,
                         int32_t numOutputFrames) {

        for (int32_t i = 0; i < numOutputFrames; ++i) {
            float outSample = 0.0f;
            if (cursor_ < captureCapacity_) {
                outSample = emittedRef_[cursor_];
                capturedMic_[cursor_] = (monoMicIn && i < numInputFrames) ? monoMicIn[i] : 0.0f;
                cursor_++;
            }

            const int32_t base = i * outputChannels;
            for (int32_t c = 0; c < outputChannels; ++c) {
                stereoOutInterleaved[base + c] = outSample;
            }
        }

        if (cursor_ >= captureCapacity_) {
            isActive_.store(false, std::memory_order_release);
            analyzeLoopbackResult();
        }
    }

private:
    void analyzeLoopbackResult() {
        // Evaluate matched-filter peak lag across all 3 chirp pulses (valid lag range: 2 ms .. 320 ms)
        const int32_t minLag = std::max(1, static_cast<int32_t>(sampleRate_ * 0.002f));
        const int32_t maxLag = static_cast<int32_t>(sampleRate_ * 0.320f);
        const int32_t pulseOffsetsMs[3] = {40, 340, 640};

        float lagEstimatesMs[3] = {0.0f, 0.0f, 0.0f};
        float peakSnrSum = 0.0f;
        int32_t validPulses = 0;

        for (int p = 0; p < 3; ++p) {
            const int32_t emitStart = static_cast<int32_t>((static_cast<float>(pulseOffsetsMs[p]) * 0.001f) * sampleRate_);
            int32_t bestLag = minLag;
            float bestCorr = 0.0f;
            float meanAbsCorr = 1e-8f;
            int32_t lagCount = 0;

            const float invCoarseTerms = 1.0f / static_cast<float>(std::max((chirpLenSamples_ + 1) / 2, 1));
            const float invFineTerms = 1.0f / static_cast<float>(std::max(chirpLenSamples_, 1));

            // Coarse 2-sample stride search normalized per sample product
            for (int32_t lag = minLag; lag <= maxLag; lag += 2) {
                const int32_t micStart = emitStart + lag;
                if (micStart + chirpLenSamples_ >= captureCapacity_) break;
                float sum = 0.0f;
                for (int32_t k = 0; k < chirpLenSamples_; k += 2) {
                    sum += capturedMic_[micStart + k] * chirpTemplate_[k];
                }
                const float absCorr = std::fabs(sum) * invCoarseTerms;
                meanAbsCorr += absCorr;
                lagCount++;
                if (absCorr > bestCorr) {
                    bestCorr = absCorr;
                    bestLag = lag;
                }
            }

            // Full 1-sample refinement across [bestLag - 3 .. bestLag + 3] on exact same normalized scale
            const int32_t refLo = std::max(minLag, bestLag - 3);
            const int32_t refHi = std::min(maxLag, bestLag + 3);
            float fineCorr[7] = {};
            int32_t fineBestIdx = 0;
            float fineBestVal = -1.0f;
            int32_t fineCount = 0;

            for (int32_t lag = refLo; lag <= refHi; ++lag) {
                const int32_t micStart = emitStart + lag;
                float absCorr = 0.0f;
                if (micStart + chirpLenSamples_ < captureCapacity_) {
                    float sum = 0.0f;
                    for (int32_t k = 0; k < chirpLenSamples_; ++k) {
                        sum += capturedMic_[micStart + k] * chirpTemplate_[k];
                    }
                    absCorr = std::fabs(sum) * invFineTerms;
                }
                fineCorr[fineCount] = absCorr;
                if (absCorr > fineBestVal) {
                    fineBestVal = absCorr;
                    bestLag = lag;
                    fineBestIdx = fineCount;
                }
                fineCount++;
            }
            bestCorr = std::max(fineBestVal, 0.0f);

            // 3-point parabolic sub-sample peak interpolation for < 0.05 ms precision
            float subSampleOffset = 0.0f;
            if (fineBestIdx > 0 && fineBestIdx + 1 < fineCount) {
                const float cLeft = fineCorr[fineBestIdx - 1];
                const float cMid = fineCorr[fineBestIdx];
                const float cRight = fineCorr[fineBestIdx + 1];
                const float denom = cLeft - 2.0f * cMid + cRight;
                if (std::fabs(denom) > 1e-9f) {
                    subSampleOffset = clampf(0.5f * (cLeft - cRight) / denom, -0.5f, 0.5f);
                }
            }

            meanAbsCorr /= static_cast<float>(std::max(lagCount, 1));
            const float snr = bestCorr / std::max(meanAbsCorr, 1e-8f);
            if (snr > 3.2f) {
                const float exactLagSamples = static_cast<float>(bestLag) + subSampleOffset;
                lagEstimatesMs[validPulses++] = (exactLagSamples / sampleRate_) * 1000.0f;
                peakSnrSum += snr;
            }
        }

        if (validPulses >= 2) {
            // Take median/average of consistent pulses
            if (validPulses == 3) {
                if (lagEstimatesMs[0] > lagEstimatesMs[1]) std::swap(lagEstimatesMs[0], lagEstimatesMs[1]);
                if (lagEstimatesMs[1] > lagEstimatesMs[2]) std::swap(lagEstimatesMs[1], lagEstimatesMs[2]);
                if (lagEstimatesMs[0] > lagEstimatesMs[1]) std::swap(lagEstimatesMs[0], lagEstimatesMs[1]);
                measuredLatencyMs_.store(lagEstimatesMs[1], std::memory_order_release);
            } else {
                measuredLatencyMs_.store(0.5f * (lagEstimatesMs[0] + lagEstimatesMs[1]), std::memory_order_release);
            }
            measuredConfidence_.store(clampf(peakSnrSum / (validPulses * 12.0f), 0.25f, 1.0f),
                                      std::memory_order_release);
            hasResult_.store(true, std::memory_order_release);
        } else {
            measuredConfidence_.store(0.0f, std::memory_order_release);
            hasResult_.store(true, std::memory_order_release);
        }
    }

    float sampleRate_ = 48000.0f;
    int32_t chirpLenSamples_ = 1536;
    int32_t captureCapacity_ = 55200;
    int32_t cursor_ = 0;

    std::vector<float> chirpTemplate_;
    std::vector<float> emittedRef_;
    std::vector<float> capturedMic_;

    std::atomic<bool> isActive_{false};
    std::atomic<bool> hasResult_{false};
    std::atomic<float> measuredLatencyMs_{14.0f};
    std::atomic<float> measuredConfidence_{0.0f};
};

} // namespace chune::dsp
