#pragma once

#include "DspMath.h"
#include "FastFft.h"
#include <array>
#include <cstdint>
#include <vector>

namespace chune::dsp {

/**
 * BarkSpectralDenoiser (v2.0)
 * Singing-Safe 24-Bark-Band Wiener Spectral Denoiser.
 *
 * Why Bark-band minimum-statistics instead of standard speech-trained RNNoise:
 *   AES 155th Convention benchmarks show speech-trained neural denoisers attenuate high
 *   musical soprano/falsetto harmonics (> 350 Hz F0) and sustained vibrato tails.
 *   This processor uses a 512-sample (10.6 ms @ 48 kHz) 50%-overlapsqrt-Hann STFT mapped to
 *   24 psychoacoustic Bark critical bands. During unvoiced/silent intervals between vocal
 *   phrases, it tracks the room/MEMS noise floor; the moment voiced singing is detected,
 *   the noise estimate freezes so long sustained notes are never eaten away, while softly
 *   clamping background hiss up to -13 dB with zero "musical noise" birdies.
 */
class BarkSpectralDenoiser {
public:
    static constexpr int32_t kFftSize = 512;
    static constexpr int32_t kHopSize = 256;
    static constexpr int32_t kNumBins = kFftSize / 2 + 1;
    static constexpr int32_t kNumBarkBands = 24;

    void prepare(float sampleRate);
    void reset();

    void setEnabled(bool enabled) {
        if (enabled_ != enabled) {
            enabled_ = enabled;
            // Drop partial STFT frames/overlap audio so an off/on toggle cannot replay stale samples.
            reset();
        }
    }
    bool isEnabled() const { return enabled_; }

    void setSuppressionAmount(float amount01) {
        const float clamped = clampf(amount01, 0.0f, 1.0f);
        const bool wasBypassed = suppressionAmount_ < 0.02f;
        const bool willBeBypassed = clamped < 0.02f;
        suppressionAmount_ = clamped;
        if (wasBypassed != willBeBypassed) {
            // Like enable/disable transitions, entering or leaving zero-suppression
            // bypass must discard pending STFT/overlap-add audio to prevent stale replay.
            reset();
        }
    }

    // Zero-allocation real-time block processor
    void process(float* samples, int32_t numFrames, bool isVoicedSinging);

private:
    void processStftFrame(bool isVoicedSinging);

    float sampleRate_ = 48000.0f;
    bool enabled_ = true;
    float suppressionAmount_ = 0.65f;
    bool noiseInitialized_ = false;
    int32_t unvoicedFrameCount_ = 0;
    int32_t voicedFrameCount_ = 0;
    float voicedHangoverFrames_ = 0.0f;

    std::vector<float> sqrtHannWindow_;
    std::vector<float> inFifo_;
    std::vector<float> outAccum_;
    std::vector<float> outReady_;
    int32_t fifoCount_ = 0;
    int32_t outReadPos_ = 0;

    FastFft fftEngine_;
    std::vector<float> fftRe_;
    std::vector<float> fftIm_;

    std::array<int32_t, kNumBarkBands + 1> barkBinEdges_{};
    std::array<float, kNumBarkBands> noiseFloorBark_{};
    std::array<float, kNumBarkBands> smoothedGainBark_{};
    float gainAttackCoeff_ = 0.25f;
    float gainReleaseCoeff_ = 0.72f;
    float noiseFloorFastUpCoeff_ = 0.992f;
    float noiseFloorSlowUpCoeff_ = 0.96f;
    float noiseFloorDownCoeff_ = 0.75f;
    float noiseFloorSingingDownCoeff_ = 0.85f;
    int32_t ambientAdaptFramesBeforeFastUp_ = 6;
    std::vector<float> binGains_;
};

} // namespace chune::dsp
