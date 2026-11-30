#pragma once

#include "BiquadFilter.h"
#include "DspMath.h"
#include <cstdint>

namespace chune::dsp {

enum class MicProfile : int32_t {
    BuiltInPhoneMic = 0, // Built-in MEMS phone mic -> Universal leveling + sibilance tamer + 85Hz HPF
    ExternalUsbMic  = 1, // USB condenser/dynamic mic or audio interface -> Studio flat path + 65Hz HPF
    WiredHeadsetMic = 2  // 3.5mm TRRS inline mic -> Midrange clarity + plosive HPF + auto-leveler
};

/**
 * UniversalMicConditioner
 * Adapts arbitrary Android built-in phone microphones and external USB microphones
 * into a clean, consistent, studio-level vocal signal prior to YIN pitch tracking
 * and PSOLA resynthesis.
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

    // Processes mono buffer in-place and updates peak/RMS telemetry
    void process(float* samples, int32_t numFrames);

    float getCurrentAutoGainDb() const { return linearToDb(smoothedAutoGain_); }
    float getInputRmsDb() const { return linearToDb(std::sqrt(std::max(rmsSq_, kEpsilon))); }
    float getGateEnvelope() const { return gateEnv_; }

private:
    void updateFilters();

    float sampleRate_ = 48000.0f;
    MicProfile profile_ = MicProfile::BuiltInPhoneMic;

    // DC Blocker state
    float dcX1_ = 0.0f;
    float dcY1_ = 0.0f;
    float dcR_ = 0.997f;

    // Tone conditioning filters
    BiquadFilter rumbleHpf_;
    BiquadFilter presenceShelf_;
    BiquadFilter ultrasonicLpf_;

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

    // Universal Auto-Leveler (normalizes varying OEM mic sensitivities to -18 dBFS target)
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
