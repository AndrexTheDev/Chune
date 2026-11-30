#pragma once

#include "DspMath.h"
#include <array>
#include <cstdint>
#include <vector>

namespace chune::dsp {

/**
 * PitchCorrectorPsola v2.0
 * Studio-Grade Glottal-Epoch TD-PSOLA + 14-Pole Levinson-Durbin LPC Formant Preservation.
 *
 * Major v2.0 upgrades over v1.0:
 *  1. Glottal Closure Instant (GCI) Epoch Locking: when a trailing grain wraps, we locate the
 *     exact glottal excitation energy peak + cross-correlation match against the active grain,
 *     guaranteeing crisp phase-coherent vocal pulses without hollow chorus smearing.
 *  2. 14-Pole Levinson-Durbin Linear Predictive Coding (LPC) Vocal Tract Envelope Preservation:
 *     Whenever pitch shifts significantly (> 1.2 semitones, e.g., Hard-Tune jumps or +3rd/-4th
 *     Choir Harmonies) OR explicit `formantShiftSemitones_` is dialed in, we compute the 14-pole
 *     all-pole vocal tract transfer function $1/A(z)$ on the original unshifted voice, whiten the
 *     pitch-shifted signal by its shifted envelope $A_{\text{shifted}}(z)$, and re-synthesize
 *     through the target vocal tract envelope $1 / A_{\text{target}}(z)$ — completely eliminating
 *     the "chipmunk" / "Darth Vader" formant distortion on harmonies and large pitch leaps!
 *  3. Unvoiced consonant & breath preservation via delay-matched 4.5 ms crossfade.
 */
class PitchCorrectorPsola {
public:
    static constexpr int32_t kLpcOrder = 14;
    static constexpr int32_t kLpcFrameLen = 256; // ~5.3 ms vocal tract frame @ 48 kHz

    void prepare(float sampleRate);
    void reset();

    void setFormantShiftSemitones(float semitones) {
        formantShiftSemitones_ = clampf(semitones, -6.0f, 6.0f);
    }

    void setFormantPreserveEnabled(bool enabled) {
        formantPreserve_ = enabled;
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
    float findGciPhaseAlignedDelay(float targetDelay, float referenceDelay, int32_t searchRadius) const;

    static bool solveLevinsonDurbin(const float* signal,
                                    int32_t len,
                                    std::array<float, kLpcOrder + 1>& outA,
                                    float& outGain);
    void updateLpcEnvelopes(float effectiveFormantWarpRatio);

    float sampleRate_ = 48000.0f;
    int32_t bufferSize_ = 8192;
    int32_t bufferMask_ = 8191;
    int32_t writeIndex_ = 0;

    std::vector<float> historyBuffer_;
    std::vector<float> pitchedHistory_;
    std::vector<float> lpcWindow_;
    std::vector<float> lpcFrameScratch_;
    std::vector<float> lpcWarpedScratch_;

    // Dual pitch-synchronous overlapping grains (180 degrees out of phase)
    float masterPhase_ = 0.0f;
    float delayA_ = 384.0f;
    float delayB_ = 384.0f;
    bool grainBWrapped_ = false;

    float nominalDelaySamples_ = 480.0f;
    float minDelaySamples_ = 48.0f;
    float maxDelaySamples_ = 2400.0f;

    float currentRatio_ = 1.0f;
    float voicedBlend_ = 0.0f;
    float voicedBlendCoeff_ = 0.0f;
    float wetMix_ = 1.0f;
    bool formantPreserve_ = true;
    float formantShiftSemitones_ = 0.0f;

    // 14-Pole LPC Inverse-Whitening + Target Vocal-Tract Synthesis Filter
    int32_t lpcUpdateCounter_ = 0;
    bool lpcActive_ = false;
    std::array<float, kLpcOrder + 1> aPitched_{}; // Whitening FIR on pitched signal
    std::array<float, kLpcOrder + 1> aTarget_{};  // All-pole IIR vocal tract target
    float lpcGainScale_ = 1.0f;
    std::array<float, kLpcOrder> firState_{};
    std::array<float, kLpcOrder> iirState_{};
};

} // namespace chune::dsp
