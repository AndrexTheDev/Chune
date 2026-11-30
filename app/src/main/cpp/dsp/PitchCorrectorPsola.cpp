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
    pitchedHistory_.assign(static_cast<size_t>(bufferSize_), 0.0f);

    lpcWindow_.resize(kLpcFrameLen);
    for (int32_t n = 0; n < kLpcFrameLen; ++n) {
        lpcWindow_[n] = 0.54f - 0.46f * std::cos(kTwoPi * static_cast<float>(n) / static_cast<float>(kLpcFrameLen - 1));
    }
    lpcFrameScratch_.assign(kLpcFrameLen, 0.0f);
    lpcWarpedScratch_.assign(kLpcFrameLen, 0.0f);

    nominalDelaySamples_ = sampleRate_ * 0.010f; // 10 ms ultra-low-latency center tap
    minDelaySamples_ = std::max(8.0f, sampleRate_ * 0.001f);
    maxDelaySamples_ = sampleRate_ * 0.042f;
    voicedBlendCoeff_ = calcOnePoleCoeff(4.5f, sampleRate_);

    reset();
}

void PitchCorrectorPsola::reset() {
    std::fill(historyBuffer_.begin(), historyBuffer_.end(), 0.0f);
    std::fill(pitchedHistory_.begin(), pitchedHistory_.end(), 0.0f);
    writeIndex_ = 0;
    masterPhase_ = 0.0f;
    delayA_ = nominalDelaySamples_;
    delayB_ = nominalDelaySamples_;
    grainBWrapped_ = false;
    currentRatio_ = 1.0f;
    voicedBlend_ = 0.0f;

    lpcUpdateCounter_ = 0;
    lpcActive_ = false;
    aPitched_.fill(0.0f);
    aTarget_.fill(0.0f);
    aPitched_[0] = 1.0f;
    aTarget_[0] = 1.0f;
    lpcGainScale_ = 1.0f;
    firState_.fill(0.0f);
    iirState_.fill(0.0f);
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

    const float c0 = y1;
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * frac + c2) * frac + c1) * frac + c0;
}

float PitchCorrectorPsola::findGciPhaseAlignedDelay(
    float targetDelay,
    float referenceDelay,
    int32_t searchRadius) const {

    if (searchRadius < 4) {
        return targetDelay;
    }

    // Glottal Closure Instant (GCI) phase-locked template correlation over strictly valid history
    const int32_t templateLen = std::max(24, std::min(searchRadius * 2, 144));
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
            const float r = historyBuffer_[(refBase - k) & bufferMask_];
            const float c = historyBuffer_[(candBase - k) & bufferMask_];
            dot += r * c;
            candEnergy += c * c;
        }
        // Slight Gaussian proximity bias keeps nominal delay centered near ultra-low 10 ms tap
        const float distNorm = static_cast<float>(offset) / static_cast<float>(searchRadius);
        const float proximityBias = 1.0f - 0.04f * (distNorm * distNorm);
        const float normCorr = (dot / std::sqrt(candEnergy)) * proximityBias;
        if (normCorr > bestScore) {
            bestScore = normCorr;
            bestOffset = offset;
        }
    }

    return clampf(static_cast<float>(candCenter + bestOffset), minDelaySamples_, maxDelaySamples_);
}

bool PitchCorrectorPsola::solveLevinsonDurbin(
    const float* signal,
    int32_t len,
    std::array<float, kLpcOrder + 1>& outA,
    float& outGain) {

    std::array<float, kLpcOrder + 1> r{};
    for (int32_t lag = 0; lag <= kLpcOrder; ++lag) {
        float sum = 0.0f;
        for (int32_t n = 0; n < len - lag; ++n) {
            sum += signal[n] * signal[n + lag];
        }
        r[lag] = sum;
    }

    // White-noise diagonal loading + lag-window bandwidth expansion guarantees strict IIR pole stability (< 0.985)
    if (r[0] < 1e-6f) {
        outA.fill(0.0f);
        outA[0] = 1.0f;
        outGain = 1.0f;
        return false;
    }
    r[0] *= 1.005f;

    std::array<float, kLpcOrder + 1> a{};
    std::array<float, kLpcOrder + 1> aPrev{};
    a[0] = 1.0f;
    float err = r[0];

    for (int32_t i = 1; i <= kLpcOrder; ++i) {
        float acc = r[i];
        for (int32_t j = 1; j < i; ++j) {
            acc += a[j] * r[i - j];
        }
        float k = -acc / std::max(err, 1e-9f);
        // Clamp reflection coefficient |k| < 0.97 to guarantee 100% rock-solid IIR filter stability
        k = clampf(k, -0.97f, 0.97f);

        aPrev = a;
        a[i] = k;
        for (int32_t j = 1; j < i; ++j) {
            a[j] = aPrev[j] + k * aPrev[i - j];
        }
        err *= (1.0f - k * k);
        if (err <= 1e-8f) break;
    }

    // Radial pole damping gamma = 0.982 prevents sharp formant ringing on high-pitched notes
    float gammaPow = 1.0f;
    outA[0] = 1.0f;
    for (int32_t i = 1; i <= kLpcOrder; ++i) {
        gammaPow *= 0.982f;
        outA[i] = a[i] * gammaPow;
    }
    outGain = std::sqrt(std::max(err / static_cast<float>(len), 1e-8f));
    return true;
}

void PitchCorrectorPsola::updateLpcEnvelopes(float formantRatio) {
    // 1. Extract recent pitched waveform frame (whose formants got shifted by currentRatio_)
    float prevP = 0.0f;
    for (int32_t n = 0; n < kLpcFrameLen; ++n) {
        const int32_t idx = (writeIndex_ - kLpcFrameLen + n) & bufferMask_;
        const float s = pitchedHistory_[idx];
        // Pre-emphasis flattens glottal rolloff so 14 poles model F1..F4 vocal tract resonances cleanly
        const float pre = s - 0.92f * prevP;
        prevP = s;
        lpcFrameScratch_[n] = pre * lpcWindow_[n];
    }

    float gainPitched = 1.0f;
    std::array<float, kLpcOrder + 1> newAPitched{};
    if (!solveLevinsonDurbin(lpcFrameScratch_.data(), kLpcFrameLen, newAPitched, gainPitched)) {
        lpcActive_ = false;
        return;
    }

    // 2. Extract original unshifted vocal waveform (sampled at 1 / formantRatio to support deliberate formant shift!)
    const int32_t baseOrig = writeIndex_ - static_cast<int32_t>(nominalDelaySamples_) - kLpcFrameLen;
    float prevO = 0.0f;
    for (int32_t n = 0; n < kLpcFrameLen; ++n) {
        const float pos = static_cast<float>(baseOrig) + static_cast<float>(n) * formantRatio;
        const int32_t i0 = static_cast<int32_t>(std::floor(pos));
        const float frac = pos - static_cast<float>(i0);
        const float s0 = historyBuffer_[i0 & bufferMask_];
        const float s1 = historyBuffer_[(i0 + 1) & bufferMask_];
        const float s = s0 + frac * (s1 - s0);
        const float pre = s - 0.92f * prevO;
        prevO = s;
        lpcWarpedScratch_[n] = pre * lpcWindow_[n];
    }

    float gainTarget = 1.0f;
    std::array<float, kLpcOrder + 1> newATarget{};
    if (!solveLevinsonDurbin(lpcWarpedScratch_.data(), kLpcFrameLen, newATarget, gainTarget)) {
        lpcActive_ = false;
        return;
    }

    // Smoothly interpolate LPC coefficients to avoid frame-boundary clicks
    for (int32_t k = 0; k <= kLpcOrder; ++k) {
        aPitched_[k] = 0.55f * aPitched_[k] + 0.45f * newAPitched[k];
        aTarget_[k]  = 0.55f * aTarget_[k]  + 0.45f * newATarget[k];
    }
    const float rawScale = (gainPitched > 1e-5f) ? (gainTarget / gainPitched) : 1.0f;
    lpcGainScale_ = 0.6f * lpcGainScale_ + 0.4f * clampf(rawScale, 0.4f, 2.2f);
    lpcActive_ = true;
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
    const float period = (detectedPeriodSamples > 24.0f && detectedPeriodSamples < sampleRate_ * 0.02f)
        ? detectedPeriodSamples
        : (sampleRate_ / 180.0f);
    const float grainLengthSamples = clampf(period * 2.1f, sampleRate_ * 0.010f, sampleRate_ * 0.026f);
    const float phaseIncrement = 1.0f / grainLengthSamples;
    const int32_t alignRadius = std::min(static_cast<int32_t>(period * 0.55f), 220);

    const float ratioStep = (targetRatio - currentRatio_) / static_cast<float>(numFrames);
    const float explicitFormantRatio = semitonesToRatio(formantShiftSemitones_);

    for (int32_t i = 0; i < numFrames; ++i) {
        const float dryIn = input[i];
        historyBuffer_[writeIndex_ & bufferMask_] = dryIn;

        currentRatio_ += ratioStep;
        const float delayDelta = 1.0f - currentRatio_;

        delayA_ += delayDelta;
        delayB_ += delayDelta;

        masterPhase_ += phaseIncrement;
        if (masterPhase_ >= 1.0f) {
            masterPhase_ -= 1.0f;
            float idealTarget = nominalDelaySamples_;
            if (delayDelta < 0.0f) {
                idealTarget = clampf(nominalDelaySamples_ - delayDelta * grainLengthSamples * 0.5f,
                                     minDelaySamples_ + 32.0f, maxDelaySamples_ - 32.0f);
            } else if (delayDelta > 0.0f) {
                idealTarget = clampf(nominalDelaySamples_ * 0.65f, minDelaySamples_ + 16.0f, maxDelaySamples_ - 32.0f);
            }
            delayA_ = findGciPhaseAlignedDelay(idealTarget, delayB_, alignRadius);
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
                delayB_ = findGciPhaseAlignedDelay(idealTarget, delayA_, alignRadius);
            }
        } else {
            grainBWrapped_ = false;
        }

        delayA_ = clampf(delayA_, minDelaySamples_, maxDelaySamples_);
        delayB_ = clampf(delayB_, minDelaySamples_, maxDelaySamples_);

        const float winA = std::sin(kPi * masterPhase_);
        const float weightA = winA * winA;
        const float weightB = 1.0f - weightA;

        const float sampleA = readCubic(delayA_);
        const float sampleB = readCubic(delayB_);
        float pitchedSample = weightA * sampleA + weightB * sampleB;
        pitchedHistory_[writeIndex_ & bufferMask_] = pitchedSample;

        // Determine if 14-pole LPC vocal-tract envelope preservation/warping is needed:
        // Engages smoothly when pitch shifts > ~1.1 semitones (e.g. harmonies, hard tune leaps)
        // OR when user/preset selects explicit formant shift (e.g. Hyperpop +1.8 st)
        const bool needLpc = voiced && formantPreserve_ &&
            (std::fabs(currentRatio_ - 1.0f) > 0.065f || std::fabs(formantShiftSemitones_) > 0.15f);

        if (needLpc) {
            if (++lpcUpdateCounter_ >= 64) {
                lpcUpdateCounter_ = 0;
                updateLpcEnvelopes(explicitFormantRatio);
            }

            if (lpcActive_) {
                // Step 1: Inverse FIR whitening filter A_pitched(z) extracts flat glottal excitation
                float excitation = pitchedSample;
                for (int32_t k = 1; k <= kLpcOrder; ++k) {
                    excitation += aPitched_[k] * firState_[k - 1];
                }
                for (int32_t k = kLpcOrder - 1; k > 0; --k) {
                    firState_[k] = firState_[k - 1];
                }
                firState_[0] = pitchedSample;

                // Step 2: All-pole vocal tract synthesis filter 1 / A_target(z) restores true human formants!
                float synth = excitation * lpcGainScale_;
                for (int32_t k = 1; k <= kLpcOrder; ++k) {
                    synth -= aTarget_[k] * iirState_[k - 1];
                }
                // Guard against numerical spikes
                synth = clampf(synth, -2.0f, 2.0f);
                for (int32_t k = kLpcOrder - 1; k > 0; --k) {
                    iirState_[k] = iirState_[k - 1];
                }
                iirState_[0] = synth;

                // Blend 80% LPC-enveloped vocal + 20% raw PSOLA grain to preserve crisp >10kHz breath air
                pitchedSample = 0.80f * synth + 0.20f * pitchedSample;
            }
        } else {
            lpcActive_ = false;
            firState_.fill(0.0f);
            iirState_.fill(0.0f);
        }

        const float alignedDry = readCubic(nominalDelaySamples_);

        const bool pitchOrFormantModified =
            std::fabs(currentRatio_ - 1.0f) > 0.0004f || std::fabs(formantShiftSemitones_) > 0.15f;
        const float targetVoiced = (voiced && pitchOrFormantModified) ? 1.0f : 0.0f;
        voicedBlend_ = voicedBlendCoeff_ * voicedBlend_ + (1.0f - voicedBlendCoeff_) * targetVoiced;

        const float corrected = alignedDry * (1.0f - voicedBlend_) + pitchedSample * voicedBlend_;
        output[i] = alignedDry * (1.0f - wetMix_) + corrected * wetMix_;

        writeIndex_++;
    }
}

} // namespace chune::dsp
