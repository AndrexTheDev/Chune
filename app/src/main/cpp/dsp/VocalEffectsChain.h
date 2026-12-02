#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include "PitchCorrectorPsola.h"
#include "Presets.h"
#include "ScaleQuantizer.h"
#include <array>
#include <cstdint>
#include <vector>

namespace chune::dsp {

enum class HarmonyVoicingMode : int32_t {
    Diatonic3rdAnd4th = 0, // Classic Choir Stack: +3rd (+2 steps) Left / -4th (-2 steps) Right
    Power3rdAnd5th    = 1, // Modern Pop/R&B Triad: +3rd (+2 steps) Left / +5th (+4 steps) Right
    FifthAnd4th       = 2, // Open Gospel / Stadium Fifths: +5th (+4 steps) Left / -4th (-2 steps) Right
    OctaveShimmer     = 3  // Cyber / Hyperpop Octave Stack: +12st Shimmer Left / -12st Warmth Right
};

enum class DelaySubdivision : int32_t {
    AutoAdaptive = 0, // Automatic 1/8 note (promotes to 1/8 Dotted when BPM > ~142)
    Eighth       = 1, // Tight 1/8 note (0.50 beats)
    DottedEighth = 2, // Classic R&B / Pop syncopated 1/8D bounce (0.75 beats)
    Quarter      = 3, // Wide 1/4 note throw (1.00 beat)
    Triplet      = 4  // Rolling Trap / Drill 1/4T triplet (0.667 beats)
};

/**
 * VocalEffectsChain v4.5
 * Studio vocal polish & creative spatial processor:
 *   1. Warmth Low-Shelf (220 Hz) + Studio Presence Air High-Shelf (6.5 kHz)
 *   2. Smooth Optical-Style Vocal Compressor
 *   3. Scale-Locked Stereo Diatonic Vocal Harmonizer (4 Selectable Voicing Modes)
 *   4. Modulated Stereo Micro-Pitch Doubler
 *   5. Vocal-Ducked Tempo-Synced Stereo Ping-Pong Delay (5 Selectable Tempo Subdivisions!)
 *   6. Tuned Stereo Plate Reverb
 */
class VocalEffectsChain {
public:
    void prepare(float sampleRate, int32_t maxBlockFrames = 4096);
    void reset();

    void applyPresetParameters(const VocalPreset& preset);
    void setReverbMixOverride(float reverbMix01);
    void setHarmonyMixOverride(float harmonyMix01);
    void setHarmonyVoicingMode(HarmonyVoicingMode mode) { harmonyVoicingMode_ = mode; }
    HarmonyVoicingMode getHarmonyVoicingMode() const { return harmonyVoicingMode_; }
    void setSubOctaveMixOverride(float subMix01);
    void setDoublerMixOverride(float doublerMix01);
    void setDelayMixOverride(float delayMix01);
    void setDelayBpm(float bpm);
    void setDelaySubdivision(DelaySubdivision subdiv);
    DelaySubdivision getDelaySubdivision() const { return delaySubdivision_; }
    int32_t getDelaySamples() const { return delaySamples_; }
    void setTubeDriveOverride(float drive01) { tubeDrive_ = clampf(drive01, 0.0f, 1.0f); }
    float getTubeDrive() const { return tubeDrive_; }
    void setStereoWidth(float width01) { stereoWidth_ = clampf(width01, 0.0f, 1.5f); }
    float getStereoWidth() const { return stereoWidth_; }
    float getCompressorReductionDb() const { return compReductionDb_; }

    float getReverbMix() const { return reverbMix_; }
    float getHarmonyMix() const { return harmonyMix_; }
    float getSubOctaveMix() const { return subOctaveMix_; }
    float getDoublerMix() const { return doublerMix_; }
    float getDelayMix() const { return delayMix_; }

    // Input: mono tuned vocal + current musical scale context (+ optional 12-bit customNoteMask) for diatonic harmony intervals
    void processMonoToStereo(const float* monoIn,
                             float* outLeft,
                             float* outRight,
                             int32_t numFrames,
                             float targetMidi = 60.0f,
                             int32_t rootKey = 0,
                             ScaleType scale = ScaleType::NaturalMinor,
                             bool voiced = false,
                             uint16_t customNoteMask = 0U,
                             float a4ReferenceHz = 440.0f);

    // Helper to compute exact diatonic scale interval (+2 scale degrees = 3rd, -2 degrees = 4th below),
    // strictly honoring any non-zero 12-bit customNoteMask so bypassed notes are never harmonized!
    static float computeDiatonicIntervalRatio(float baseMidi,
                                              int32_t scaleSteps,
                                              int32_t rootKey,
                                              ScaleType scale,
                                              uint16_t customNoteMask = 0U);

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

    // Vocal Tone EQ + Lo-Fi Telephone Bandpass + v4.6 Asymmetric Tube Saturation / Air Exciter
    BiquadFilter warmthEq_;
    BiquadFilter airEq_;
    BiquadFilter telHpf_;
    BiquadFilter telLpf_;
    BiquadFilter exciterHpf_;
    BiquadFilter reverbPreHpf_;
    BiquadFilter delayFeedbackLpf_;
    float telephoneBandpass_ = 0.0f;
    float tubeDrive_ = 0.0f;
    float stereoWidth_ = 1.0f;
    float tubeDcX1_ = 0.0f;
    float tubeDcY1_ = 0.0f;
    float tubeDcR_ = 0.997f;

    // Optical Vocal Compressor
    float compAmount_ = 0.5f;
    float compEnv_ = 0.0f;
    float compAttack_ = 0.0f;
    float compRelease_ = 0.0f;
    float compReductionDb_ = 0.0f;

    // v2.0 Diatonic Scale-Locked Dual Harmony Voices (+ v4.2 4-Mode Voicing Selector) + v2.1 Sub-Octave (-12st)
    float harmonyMix_ = 0.0f;
    HarmonyVoicingMode harmonyVoicingMode_ = HarmonyVoicingMode::Diatonic3rdAnd4th;
    float subOctaveMix_ = 0.0f;
    PitchCorrectorPsola harmonyHighShifter_;
    PitchCorrectorPsola harmonyLowShifter_;
    PitchCorrectorPsola subOctaveShifter_;
    std::vector<float> harmHighScratch_;
    std::vector<float> harmLowScratch_;
    std::vector<float> subOctaveScratch_;

    // Stereo Chorus / Vocal Doubler
    float doublerMix_ = 0.15f;
    std::vector<float> doublerBuf_;
    int32_t doublerMask_ = 2047;
    int32_t doublerWrite_ = 0;
    float lfoPhase_ = 0.0f;
    float lfoInc_ = 0.0f;

    // v2.0 / v4.5 Ducked Stereo Ping-Pong Delay (BPM-synced with selectable Tempo Subdivisions)
    void updateDelayTiming();
    float delayMix_ = 0.0f;
    float delayFeedback_ = 0.36f;
    float delayBpm_ = 120.0f;
    DelaySubdivision delaySubdivision_ = DelaySubdivision::AutoAdaptive;
    int32_t delaySamples_ = 18000; // 375 ms @ 48 kHz (120 BPM 1/8 dotted)
    std::vector<float> pingBufL_;
    std::vector<float> pingBufR_;
    int32_t pingMask_ = 65535;
    int32_t pingWrite_ = 0;

    // Stereo Plate Reverb
    float reverbMix_ = 0.18f;
    float reverbFeedback_ = 0.78f;
    float reverbDamp_ = 0.32f;
    std::array<CombLine, 4> combsL_;
    std::array<CombLine, 4> combsR_;
    std::array<AllpassLine, 2> allpassL_;
    std::array<AllpassLine, 2> allpassR_;
};

} // namespace chune::dsp
