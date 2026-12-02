#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include <cstdint>

namespace chune::dsp {

enum class MicProfile : int32_t {
    BuiltInPhoneMic = 0, // Built-in MEMS phone mic -> Universal leveling + Dynamic De-Esser + 85Hz HPF
    ExternalUsbMic  = 1, // USB condenser/dynamic mic or audio interface -> Studio flat path + gentle De-Esser
    WiredHeadsetMic = 2  // 3.5mm TRRS inline mic -> Midrange clarity + plosive HPF + Dynamic De-Esser
};

/**
 * UniversalMicConditioner v4.5
 * Adapts arbitrary Android built-in phone microphones and external USB microphones
 * into a clean, studio-level vocal signal prior to pYIN pitch tracking & PSOLA:
 *  - Stage 1: DC Blocker + Butterworth Subsonic Rumble HPF
 *  - Stage 1b: Dynamic Plosive Pop-Filter (< 130 Hz transient "P/B" burst suppressor for handheld phone mics!)
 *  - Stage 2: Split-Band Relative-Threshold Dynamic Vocal De-Esser (5.2 - 9.5 kHz)
 *             Tames harsh MEMS sibilant spikes ("S/Sh/Ch") dynamically while keeping open vowels airy!
 *  - Stage 3: Adaptive Hysteresis Noise Gate & Singing-Safe Floor Expander
 *  - Stage 4: Universal Vocal Auto-Leveler (-18 dBFS target)
 */
class UniversalMicConditioner {
public:
    void prepare(float sampleRate);
    void reset();

    void setMicProfile(MicProfile profile);
    MicProfile getMicProfile() const { return profile_; }

    void setInputGainDb(float gainDb) { manualGainLinear_ = dbToLinear(clampf(gainDb, -18.0f, 24.0f)); }
    void setAutoLevelEnabled(bool enabled) { autoLevelEnabled_ = enabled; }
    void setNoiseGateThresholdDb(float thresholdDb);
    void setDeEsserStrength(float strength01) { deEsserStrength_ = clampf(strength01, 0.0f, 1.0f); }
    void setDeEsserCrossoverHz(float frequencyHz);
    float getDeEsserCrossoverHz() const { return deEsserCrossoverHz_; }
    void setPlosiveShieldStrength(float strength01) { plosiveStrength_ = clampf(strength01, 0.0f, 1.0f); }
    void setBreathControlStrength(float strength01) { breathStrength_ = clampf(strength01, 0.0f, 1.0f); }

    void process(float* samples, int32_t numFrames, bool isVoiced = false);

    float getCurrentAutoGainDb() const { return linearToDb(smoothedAutoGain_); }
    float getInputRmsDb() const { return linearToDb(std::sqrt(std::max(rmsSq_, kEpsilon))); }
    float getGateEnvelope() const { return gateEnv_; }
    float getDeEsserReductionDb() const { return std::max(0.0f, -linearToDb(deEssGain_)); }
    float getPlosiveReductionDb() const { return std::max(0.0f, -linearToDb(plosiveGain_)); }
    float getBreathReductionDb() const { return std::max(0.0f, -linearToDb(breathGain_)); }

private:
    void updateFilters();

    float sampleRate_ = 48000.0f;
    MicProfile profile_ = MicProfile::BuiltInPhoneMic;

    // DC Blocker
    float dcX1_ = 0.0f;
    float dcY1_ = 0.0f;
    float dcR_ = 0.997f;

    // Tone, Dynamic Plosive Pop-Filter, Breath-Control Detector & Split-Band Dynamic De-Esser filters
    BiquadFilter rumbleHpf_;
    BiquadFilter plosiveLowLpf_;  // Splits < 130 Hz sub-chest/plosive band for transient pop suppression
    BiquadFilter plosiveBodyHpf_; // Measures > 280 Hz vocal harmonic body (phase-immune detector!)
    BiquadFilter breathLowLpf_;   // Measures < 450 Hz voiced fundamental body for breath vs vowel separation
    BiquadFilter breathHighHpf_;  // Measures > 1100 Hz turbulent aspiration band for breath gasp detection
    BiquadFilter memsGentleTrim_;
    BiquadFilter ultrasonicLpf_;
    BiquadFilter sibilanceCrossoverHpf_; // Current high-band split for dynamic de-essing
    BiquadFilter previousSibilanceCrossoverHpf_; // Previous split, crossfaded during live edits
    int32_t crossoverFadeRemaining_ = 0;
    int32_t crossoverFadeSamples_ = 0;
    bool crossoverFilterInitialized_ = false;

    float plosiveStrength_ = 0.85f;
    float plosiveLowEnv_ = 0.0f;
    float plosiveMidHighEnv_ = 0.0f;
    float plosiveAttackCoeff_ = 0.0f;
    float plosiveReleaseCoeff_ = 0.0f;
    float plosiveGain_ = 1.0f;

    float breathStrength_ = 0.0f;
    float breathLowEnv_ = 0.0f;
    float breathHighEnv_ = 0.0f;
    float breathAttackCoeff_ = 0.0f;
    float breathReleaseCoeff_ = 0.0f;
    float breathGain_ = 1.0f;

    float deEsserStrength_ = 0.75f;
    float deEsserCrossoverHz_ = 4800.0f;
    float sibilantEnv_ = 0.0f;
    float vocalBroadEnv_ = 0.0f;
    float deEssAttackCoeff_ = 0.0f;
    float deEssReleaseCoeff_ = 0.0f;
    float deEssGainAttackCoeff_ = 0.0f;
    float deEssGainReleaseCoeff_ = 0.0f;
    float deEssGain_ = 1.0f;

    // Noise gate / downward expander
    float gateOpenLinear_ = 0.00316f;   // -50 dBFS
    float gateCloseLinear_ = 0.00178f;  // -55 dBFS
    bool gateIsOpen_ = false;
    float gateEnv_ = 0.0f;
    float fastEnv_ = 0.0f;
    float envAttackCoeff_ = 0.0f;
    float envReleaseCoeff_ = 0.0f;
    float gateAttackCoeff_ = 0.0f;
    float gateReleaseCoeff_ = 0.0f;
    int32_t gateHoldSamples_ = 0;
    int32_t gateHoldRemaining_ = 0;

    // Universal Auto-Leveler
    bool autoLevelEnabled_ = true;
    float manualGainLinear_ = 1.0f;
    float rmsSq_ = 0.0001f;
    float rmsCoeff_ = 0.0f;
    float targetRmsLinear_ = 0.12589f; // -18 dBFS studio vocal target
    float smoothedAutoGain_ = 1.8f;
    float gainSmoothUpCoeff_ = 0.0f;
    float gainSmoothDownCoeff_ = 0.0f;
};

} // namespace chune::dsp
