#include "PitchCorrectorPsola.h"
#include <algorithm>
#include <cmath>

namespace chune::dsp {

void PitchCorrectorPsola::prepare(float sampleRate) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;

    const int32_t needed = static_cast<int32_t>(sampleRate_ * 0.12f); // 120 ms circular history
    bufferSize_ = 1;
    while (bufferSize_ < needed) {
        bufferSize_ <<= 1;
    }
    bufferMask_ = bufferSize_ - 1;
    historyBuffer_.assign(static_cast<size_t>(bufferSize_), 0.0f);

    nominalDelaySamples_ = sampleRate_ * 0.010f; // 10 ms ultra-low-latency center tap
    minDelaySamples_ = std::max(8.0f, sampleRate_ * 0.001f);
    maxDelaySamples_ = sampleRate_ * 0.042f;
    voicedBlendCoeff_ = calcOnePoleCoeff(4.5f, sampleRate_); // 4.5 ms click-free voiced/unvoiced crossfade

    reset();
}

void PitchCorrectorPsola::reset() {
    std::fill(historyBuffer_.begin(), historyBuffer_.end(), 0.0f);
    writeIndex_ = 0;
    masterPhase_ = 0.0f;
    delayA_ = nominalDelaySamples_;
    delayB_ = nominalDelaySamples_;
    grainAWrapped_ = false;
    grainBWrapped_ = false;
    currentRatio_ = 1.0f;
    voicedBlend_ = 0.0f;
    formantFilterState_ = 0.0f;
}

float PitchCorrectorPsola::readCubic(float delaySamples) const {
    const float clampedDelay = clampf(delaySamples, 2.0f, static_cast<float>(bufferSize_ - 4));
    const float readPos = static_cast<float>(writeIndex_) - clampedDelay;
    const int32_t idx1 = static_cast<int32_t>(std::floor(readPos));
    const float frac = readPos - static_cast<float>(idx1);

    const float y0 = historyBuffer_[(idx1 - 1) & bufferMask_];
    const float y1 = historyBuffer_[idx1 & bufferMask_];
    const float y2 = historyBuffer_[(idx1 + 1) & bufferMask_];
    const float y3 = historyBuffer_[(idx1 + 2) & bufferMask_];

    // 4-point Catmull-Rom / Hermite cubic interpolation preserves high-frequency vocal air
    const float c0 = y1;
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * frac + c2) * frac + c1) * frac + c0;
}

float PitchCorrectorPsola::findPhaseAlignedDelay(
    float targetDelay,
    float referenceDelay,
    int32_t searchRadius) const {

    if (searchRadius < 4) {
        return targetDelay;
    }

    // Correlate a full pitch-period glottal template behind the active reference grain
    // (must ONLY access already-written samples <= writeIndex_!) against candidate delays
    // around targetDelay (+/- 0.5 pitch period) so overlapping Hann grains sum coherently
    // in phase with zero comb cancellation and zero future-ringbuffer wrap corruption!
    const int32_t templateLen = std::max(24, std::min(searchRadius * 2, 128));
    const int32_t refBase = writeIndex_ - static_cast<int32_t>(std::round(referenceDelay));
    const int32_t candCenter = static_cast<int32_t>(std::round(targetDelay));

    int32_t bestOffset = 0;
    float bestScore = -1.0e30f;

    for (int32_t offset = -searchRadius; offset <= searchRadius; ++offset) {
        const float candDelay = static_cast<float>(candCenter + offset);
        if (candDelay < minDelaySamples_ + 8.0f || candDelay > maxDelaySamples_ - 8.0f) {
            continue;
        }
        const int32_t candBase = writeIndex_ - (candCenter + offset);
        float dot = 0.0f;
        float candEnergy = 1e-7f;
        for (int32_t k = 0; k < templateLen; k += 2) {
            // Subtract k so we read strictly older samples in the valid history buffer!
            const float r = historyBuffer_[(refBase - k) & bufferMask_];
            const float c = historyBuffer_[(candBase - k) & bufferMask_];
            dot += r * c;
            candEnergy += c * c;
        }
        const float normCorr = dot / std::sqrt(candEnergy);
        if (normCorr > bestScore) {
            bestScore = normCorr;
            bestOffset = offset;
        }
    }

    return clampf(static_cast<float>(candCenter + bestOffset), minDelaySamples_, maxDelaySamples_);
}

void PitchCorrectorPsola::processBlock(
    const float* input,
    float* output,
    int32_t numFrames,
    float pitchRatio,
    float detectedPeriodSamples,
    bool voiced) {

    if (!input || !output || numFrames <= 0) return;

    const float targetRatio = clampf(pitchRatio, 0.5f, 2.0f);
    // Grain duration tracks ~2.2 pitch periods (clamped 10 ms .. 26 ms) for pitch-synchronous warmth
    const float period = (detectedPeriodSamples > 24.0f && detectedPeriodSamples < sampleRate_ * 0.02f)
        ? detectedPeriodSamples
        : (sampleRate_ / 180.0f);
    const float grainLengthSamples = clampf(period * 2.2f, sampleRate_ * 0.010f, sampleRate_ * 0.026f);
    const float phaseIncrement = 1.0f / grainLengthSamples;
    const int32_t alignRadius = std::min(static_cast<int32_t>(period * 0.55f), 220);

    const float ratioStep = (targetRatio - currentRatio_) / static_cast<float>(numFrames);

    for (int32_t i = 0; i < numFrames; ++i) {
        const float dryIn = input[i];
        historyBuffer_[writeIndex_ & bufferMask_] = dryIn;

        currentRatio_ += ratioStep;
        // Rate at which delay tap changes:
        //   pitchRatio > 1.0 (pitch UP): read head advances faster than write head -> delay shrinks (dDelay = 1 - R < 0)
        //   pitchRatio < 1.0 (pitch DOWN): read head advances slower than write head -> delay grows (dDelay = 1 - R > 0)
        const float delayDelta = 1.0f - currentRatio_;

        delayA_ += delayDelta;
        delayB_ += delayDelta;

        masterPhase_ += phaseIncrement;
        if (masterPhase_ >= 1.0f) {
            masterPhase_ -= 1.0f;
            // Grain A is at window zero (sin^2(0) = 0): seamlessly re-anchor Grain A near nominalDelay
            // phase-locked to Grain B (which is currently at peak window weight 1.0)!
            float idealTarget = nominalDelaySamples_;
            if (delayDelta < 0.0f) {
                // Pitching up: delay shrinks over grain lifetime, start slightly deeper so it sweeps across nominalDelay
                idealTarget = clampf(nominalDelaySamples_ - delayDelta * grainLengthSamples * 0.5f,
                                     minDelaySamples_ + 32.0f, maxDelaySamples_ - 32.0f);
            } else if (delayDelta > 0.0f) {
                idealTarget = clampf(nominalDelaySamples_ * 0.65f, minDelaySamples_ + 16.0f, maxDelaySamples_ - 32.0f);
            }
            delayA_ = findPhaseAlignedDelay(idealTarget, delayB_, alignRadius);
        }

        float phaseB = masterPhase_ + 0.5f;
        if (phaseB >= 1.0f) {
            phaseB -= 1.0f;
            if (!grainBWrapped_) {
                grainBWrapped_ = true;
                float idealTarget = nominalDelaySamples_;
                if (delayDelta < 0.0f) {
                    idealTarget = clampf(nominalDelaySamples_ - delayDelta * grainLengthSamples * 0.5f,
                                         minDelaySamples_ + 32.0f, maxDelaySamples_ - 32.0f);
                } else if (delayDelta > 0.0f) {
                    idealTarget = clampf(nominalDelaySamples_ * 0.65f, minDelaySamples_ + 16.0f, maxDelaySamples_ - 32.0f);
                }
                delayB_ = findPhaseAlignedDelay(idealTarget, delayA_, alignRadius);
            }
        } else {
            grainBWrapped_ = false;
        }

        // Guard against extreme delay wrap if ratio jumped abruptly
        delayA_ = clampf(delayA_, minDelaySamples_, maxDelaySamples_);
        delayB_ = clampf(delayB_, minDelaySamples_, maxDelaySamples_);

        // Hann window weights: wA + wB == sin^2(pi*phi) + cos^2(pi*phi) == 1.000000 identically!
        const float winA = std::sin(kPi * masterPhase_);
        const float weightA = winA * winA;
        const float weightB = 1.0f - weightA;

        const float sampleA = readCubic(delayA_);
        const float sampleB = readCubic(delayB_);
        float pitchedSample = weightA * sampleA + weightB * sampleB;

        // Optional Formant Character tilt (used by Hyperpop / Cyber preset or deeper voice tone)
        if (std::fabs(formantShiftSemitones_) > 0.1f) {
            const float lpAlpha = 0.82f;
            formantFilterState_ = lpAlpha * formantFilterState_ + (1.0f - lpAlpha) * pitchedSample;
            const float highFormant = pitchedSample - formantFilterState_;
            const float tiltGain = semitonesToRatio(formantShiftSemitones_ * 0.65f);
            pitchedSample = formantFilterState_ * (2.0f - std::min(tiltGain, 1.45f)) + highFormant * tiltGain;
        }

        // Latency-aligned dry signal so voiced <-> unvoiced consonant crossfades have zero comb phasing!
        const float alignedDry = readCubic(nominalDelaySamples_);

        const float targetVoiced = (voiced && std::fabs(currentRatio_ - 1.0f) > 0.0004f) ? 1.0f : 0.0f;
        voicedBlend_ = voicedBlendCoeff_ * voicedBlend_ + (1.0f - voicedBlendCoeff_) * targetVoiced;

        const float corrected = alignedDry * (1.0f - voicedBlend_) + pitchedSample * voicedBlend_;
        output[i] = alignedDry * (1.0f - wetMix_) + corrected * wetMix_;

        writeIndex_++;
    }
}

} // namespace chune::dsp
