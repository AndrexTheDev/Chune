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

    windowSize_ = std::max(tauMax_ + 64, static_cast<int32_t>(decimatedRate_ * 0.024f));
    hopDecimated_ = std::max(16, static_cast<int32_t>(decimatedRate_ * 0.00267f));

    const int32_t requiredTotal = windowSize_ + tauMax_ + 32;
    ringSize_ = 1;
    while (ringSize_ < requiredTotal) {
        ringSize_ <<= 1;
    }
    ringMask_ = ringSize_ - 1;

    // FFT size >= 2 * (W + tauMax) prevents circular wrap-around in linear cross-correlation
    int32_t fftLen = 1;
    while (fftLen < (windowSize_ + tauMax_ + windowSize_)) {
        fftLen <<= 1;
    }
    fft_.init(fftLen);

    ringBuffer_.assign(static_cast<size_t>(ringSize_), 0.0f);
    analysisFrame_.assign(static_cast<size_t>(windowSize_ + tauMax_ + 4), 0.0f);
    prefixSq_.assign(static_cast<size_t>(windowSize_ + tauMax_ + 5), 0.0f);
    corrBuffer_.assign(static_cast<size_t>(tauMax_ + 4), 0.0f);
    workBRe_.assign(static_cast<size_t>(fft_.size()), 0.0f);
    workBIm_.assign(static_cast<size_t>(fft_.size()), 0.0f);
    yinBuffer_.assign(static_cast<size_t>(tauMax_ + 4), 0.0f);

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
    trackedMidi_ = 0.0f;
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
                latestEstimate_ = computePyin();
            }
        }
    }

    return latestEstimate_;
}

float YinPitchDetector::refineTauParabolic(int32_t tau) const {
    float refined = static_cast<float>(tau);
    if (tau > 1 && tau < tauMax_) {
        const float s0 = yinBuffer_[tau - 1];
        const float s1 = yinBuffer_[tau];
        const float s2 = yinBuffer_[tau + 1];
        const float denom = 2.0f * (2.0f * s1 - s2 - s0);
        if (std::fabs(denom) > 1e-9f) {
            const float delta = (s2 - s0) / denom;
            if (std::fabs(delta) < 1.0f) {
                refined += delta;
            }
        }
    }
    return refined;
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

PitchEstimate YinPitchDetector::computePyin() {
    const int32_t totalLen = windowSize_ + tauMax_;
    const int32_t startPos = writePos_ - totalLen;

    prefixSq_[0] = 0.0f;
    for (int32_t i = 0; i < totalLen; ++i) {
        const float s = ringBuffer_[(startPos + i) & ringMask_];
        analysisFrame_[i] = s;
        prefixSq_[i + 1] = prefixSq_[i] + s * s;
    }

    const int32_t W = windowSize_;
    const float recentEnergy = prefixSq_[totalLen] - prefixSq_[tauMax_];
    const float rms = std::sqrt(std::max(recentEnergy, 0.0f) / static_cast<float>(W));
    if (rms < 0.0012f) { // Below -58 dBFS -> unvoiced silence
        unvoicedStreak_++;
        if (unvoicedStreak_ >= 2) {
            voicedStreak_ = 0;
            trackedMidi_ = 0.0f;
            medianHistory_ = {0.0f, 0.0f, 0.0f};
            return PitchEstimate{0.0f, 0.0f, false};
        }
        return latestEstimate_;
    }

    // Step 1: O(N log N) Wiener-Khinchin Cross-Correlation + Prefix-Sum Energy Difference
    // Exact algebraic identity:
    //   d(tau) = sum_{j=0}^{W-1} (x[j]^2 + x[j+tau]^2 - 2 * x[j]*x[j+tau])
    fft_.crossCorrelateYin(
        analysisFrame_.data(),
        W,
        tauMax_,
        corrBuffer_.data(),
        workBRe_.data(),
        workBIm_.data());

    yinBuffer_[0] = 1.0f;
    float runningSum = 0.0f;
    const float energy0 = prefixSq_[W] - prefixSq_[0];

    for (int32_t tau = 1; tau <= tauMax_; ++tau) {
        const float energyTau = prefixSq_[tau + W] - prefixSq_[tau];
        const float dTau = std::max(0.0f, energy0 + energyTau - 2.0f * corrBuffer_[tau]);
        runningSum += dTau;
        yinBuffer_[tau] = (runningSum > 1e-12f)
            ? (dTau * static_cast<float>(tau) / runningSum)
            : 1.0f;
    }

    // Step 2: Probabilistic YIN (pYIN) Multi-Candidate Valley Extraction & Continuity Scoring
    // Collect up to 6 local minima dips in CMNDF and score each candidate using:
    //   - Beta-like probabilistic dip likelihood P(d' | voiced)
    //   - YIN's shortest-period preference (guards against sub-harmonic f0/2 locking)
    //   - Viterbi-style pitch trajectory transition prior from trackedMidi_ (prevents octave flips!)
    struct Candidate {
        int32_t tau;
        float cmndf;
        float score;
    };
    std::array<Candidate, 6> candidates{};
    int32_t numCandidates = 0;

    const float maxAcceptVal = yinThreshold_ * 1.95f;
    for (int32_t tau = tauMin_ + 1; tau < tauMax_; ++tau) {
        const float val = yinBuffer_[tau];
        if (val < maxAcceptVal && val <= yinBuffer_[tau - 1] && val < yinBuffer_[tau + 1]) {
            // Boltzmann / Beta-inspired likelihood favoring deep CMNDF valleys + first dip below yinThreshold_
            float prob = std::exp(-val / std::max(yinThreshold_ * 0.85f, 0.04f));
            if (val < yinThreshold_) {
                prob += 0.35f * (1.0f - val / yinThreshold_);
            }
            // Prefer shorter period (true f0) over 2*tau sub-harmonic unless 2*tau is dramatically deeper
            prob *= (1.0f - 0.14f * (static_cast<float>(tau - tauMin_) / static_cast<float>(tauMax_ - tauMin_)));

            // Pitch continuity transition prior (suppresses sudden 12-semitone octave glitches)
            if (trackedMidi_ > 20.0f && voicedStreak_ >= 3) {
                const float candHz = decimatedRate_ / static_cast<float>(tau);
                const float candMidi = hzToMidi(candHz);
                const float jumpSemitones = std::fabs(candMidi - trackedMidi_);
                if (jumpSemitones > 9.5f && jumpSemitones < 14.5f) {
                    // Penalize +/- 1 octave flip heavily unless current dip is near-zero
                    prob *= 0.62f;
                } else if (jumpSemitones <= 2.5f) {
                    prob *= 1.12f;
                }
            }

            if (numCandidates < static_cast<int32_t>(candidates.size())) {
                candidates[numCandidates++] = Candidate{tau, val, prob};
            } else {
                // Replace weakest candidate if better
                int32_t minIdx = 0;
                for (int32_t c = 1; c < numCandidates; ++c) {
                    if (candidates[c].score < candidates[minIdx].score) minIdx = c;
                }
                if (prob > candidates[minIdx].score) {
                    candidates[minIdx] = Candidate{tau, val, prob};
                }
            }
        }
    }

    if (numCandidates == 0) {
        unvoicedStreak_++;
        if (unvoicedStreak_ >= 3) {
            voicedStreak_ = 0;
            trackedMidi_ = 0.0f;
            medianHistory_ = {0.0f, 0.0f, 0.0f};
            return PitchEstimate{0.0f, 0.0f, false};
        }
        PitchEstimate held = latestEstimate_;
        held.confidence *= 0.7f;
        return held;
    }

    int32_t bestIdx = 0;
    for (int32_t c = 1; c < numCandidates; ++c) {
        if (candidates[c].score > candidates[bestIdx].score) {
            bestIdx = c;
        }
    }

    const int32_t chosenTau = candidates[bestIdx].tau;
    const float refinedTau = refineTauParabolic(chosenTau);
    const float rawHz = decimatedRate_ / refinedTau;
    const float aperiodicity = clampf(candidates[bestIdx].cmndf, 0.0f, 1.0f);
    const float confidence = clampf(1.0f - aperiodicity, 0.0f, 1.0f);

    unvoicedStreak_ = 0;
    voicedStreak_++;

    if (voicedStreak_ < 2) {
        medianHistory_[2] = rawHz;
        trackedMidi_ = hzToMidi(rawHz);
        return PitchEstimate{rawHz, confidence * 0.5f, false};
    }

    const float smoothedHz = applyMedian3(rawHz);
    trackedMidi_ = hzToMidi(smoothedHz);
    return PitchEstimate{smoothedHz, confidence, true};
}

} // namespace chune::dsp
