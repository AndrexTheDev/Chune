#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include "Presets.h"
#include <array>
#include <cstdint>
#include <vector>

namespace chune::dsp {

/**
 * VocalEffectsChain
 * Studio vocal polish chain transforming mono pitch-corrected vocals into a lush,
 * radio-ready stereo mix:
 *   1. Warmth Low-Shelf (220 Hz) + Studio Presence Air High-Shelf (6.5 kHz)
 *   2. Smooth Optical-Style Vocal Compressor (consistent vocal upfrontness)
 *   3. Modulated Stereo Micro-Pitch Doubler (Haas/Chorus stereo width without mono cancellation)
 *   4. Tuned Stereo Plate Reverb (4 parallel damped feedback comb filters + 2 series allpass diffusers per channel)
 */
class VocalEffectsChain {
public:
    void prepare(float sampleRate);
    void reset();

    void applyPresetParameters(const VocalPreset& preset);
    void setReverbMixOverride(float reverbMix01);
    float getReverbMix() const { return reverbMix_; }

    // Input: mono tuned vocal; Output: stereo left & right arrays of length numFrames
    void processMonoToStereo(const float* monoIn,
                             float* outLeft,
                             float* outRight,
                             int32_t numFrames);

private:
    struct CombLine {
        std::vector<float> buf;
        int32_t idx = 0;
        float filterStore = 0.0f;

        void init(int32_t len) {
            buf.assign(static_cast<size_t>(std::max(len, 16)), 0.0f);
            idx = 0;
            filterStore = 0.0f;
        }
        void clear() {
            std::fill(buf.begin(), buf.end(), 0.0f);
            idx = 0;
            filterStore = 0.0f;
        }
        inline float process(float input, float feedback, float damp) {
            const float out = buf[idx];
            filterStore = out * (1.0f - damp) + filterStore * damp;
            buf[idx] = input + filterStore * feedback;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return out;
        }
    };

    struct AllpassLine {
        std::vector<float> buf;
        int32_t idx = 0;

        void init(int32_t len) {
            buf.assign(static_cast<size_t>(std::max(len, 16)), 0.0f);
            idx = 0;
        }
        void clear() {
            std::fill(buf.begin(), buf.end(), 0.0f);
            idx = 0;
        }
        inline float process(float input) {
            const float bufOut = buf[idx];
            const float out = -input + bufOut;
            buf[idx] = input + bufOut * 0.5f;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return out;
        }
    };

    float sampleRate_ = 48000.0f;

    // Vocal Tone EQ
    BiquadFilter warmthEq_;
    BiquadFilter airEq_;
    BiquadFilter reverbPreHpf_; // Keeps reverb tail clean of muddy vocal lows (< 240 Hz)

    // Optical Vocal Compressor
    float compAmount_ = 0.5f;
    float compEnv_ = 0.0f;
    float compAttack_ = 0.0f;
    float compRelease_ = 0.0f;

    // Stereo Chorus / Vocal Doubler delay line
    float doublerMix_ = 0.15f;
    std::vector<float> doublerBuf_;
    int32_t doublerMask_ = 2047;
    int32_t doublerWrite_ = 0;
    float lfoPhase_ = 0.0f;
    float lfoInc_ = 0.0f;

    // Stereo Plate Reverb (Schroeder-Moorer / Freeverb stereo-spread tuned delays)
    float reverbMix_ = 0.18f;
    float reverbFeedback_ = 0.78f;
    float reverbDamp_ = 0.32f;
    std::array<CombLine, 4> combsL_;
    std::array<CombLine, 4> combsR_;
    std::array<AllpassLine, 2> allpassL_;
    std::array<AllpassLine, 2> allpassR_;
};

} // namespace chune::dsp
