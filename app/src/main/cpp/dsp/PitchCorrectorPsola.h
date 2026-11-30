#pragma once

#include "DspMath.h"
#include <cstdint>
#include <vector>

namespace chune::dsp {

/**
 * PitchCorrectorPsola
 * Real-time, ultra-low-latency Pitch-Synchronous Dual-Grain Overlap-Add vocal resynthesizer.
 *
 * Key engineering features for clean real-time vocal tuning:
 *  1. Pitch-period-adapted grain length (~2.0 fundamental periods, clamped 8 ms .. 28 ms)
 *     prevents inter-harmonic modulation and metallic comb filtering.
 *  2. Waveform cross-correlation splice alignment: when the trailing grain completes its Hann
 *     cycle and wraps to a new delay tap, it searches +/- 0.5 pitch period around the ideal
 *     delay tap to lock in-phase with the active grain — eliminating comb cancellation & clicks!
 *  3. Unvoiced consonant & breath preservation: smoothly crossfades (5 ms) to delay-matched
 *     dry vocal during unvoiced consonants ("s", "t", "k", "f") so diction stays razor-sharp.
 *  4. Optional Formant Character control (-6 .. +6 semitones spectral tilt/formant character)
 *     for Hyperpop / Cyber vocal presets.
 */
class PitchCorrectorPsola {
public:
    void prepare(float sampleRate);
    void reset();

    void setFormantShiftSemitones(float semitones) {
        formantShiftSemitones_ = clampf(semitones, -6.0f, 6.0f);
    }

    void setWetMix(float wet01) {
        wetMix_ = clampf(wet01, 0.0f, 1.0f);
    }

    void processBlock(const float* input,
                      float* output,
                      int32_t numFrames,
                      float pitchRatio,
                      float detectedPeriodSamples,
                      bool voiced);

private:
    float readCubic(float delaySamples) const;
    float findPhaseAlignedDelay(float targetDelay, float referenceDelay, int32_t searchRadius) const;

    float sampleRate_ = 48000.0f;
    int32_t bufferSize_ = 8192;
    int32_t bufferMask_ = 8191;
    int32_t writeIndex_ = 0;

    std::vector<float> historyBuffer_;

    // Dual pitch-synchronous overlapping grains (180 degrees out of phase: phaseB = fract(phaseA + 0.5))
    float masterPhase_ = 0.0f;
    float delayA_ = 384.0f;
    float delayB_ = 384.0f;
    bool grainAWrapped_ = false;
    bool grainBWrapped_ = false;

    float nominalDelaySamples_ = 384.0f; // ~8 ms nominal lookback cushion @ 48 kHz
    float minDelaySamples_ = 48.0f;      // 1 ms safety margin behind write head
    float maxDelaySamples_ = 2400.0f;    // 50 ms max excursion

    float currentRatio_ = 1.0f;
    float voicedBlend_ = 0.0f;
    float voicedBlendCoeff_ = 0.0f;
    float wetMix_ = 1.0f;
    float formantShiftSemitones_ = 0.0f;
    float formantFilterState_ = 0.0f;
};

} // namespace chune::dsp
