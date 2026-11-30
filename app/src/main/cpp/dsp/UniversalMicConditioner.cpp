#include "UniversalMicConditioner.h"

namespace chune::dsp {

void UniversalMicConditioner::prepare(float sampleRate) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    // ~15 Hz DC pole
    dcR_ = 1.0f - (kTwoPi * 15.0f / sampleRate_);
    dcR_ = clampf(dcR_, 0.98f, 0.9995f);

    envAttackCoeff_ = calcOnePoleCoeff(1.5f, sampleRate_);
    envReleaseCoeff_ = calcOnePoleCoeff(45.0f, sampleRate_);
    gateAttackCoeff_ = calcOnePoleCoeff(2.5f, sampleRate_);
    gateReleaseCoeff_ = calcOnePoleCoeff(90.0f, sampleRate_);

    // Slow, transparent vocal leveler time constants (400 ms up, 120 ms down)
    rmsCoeff_ = calcOnePoleCoeff(180.0f, sampleRate_);
    gainSmoothUpCoeff_ = calcOnePoleCoeff(450.0f, sampleRate_);
    gainSmoothDownCoeff_ = calcOnePoleCoeff(95.0f, sampleRate_);

    setNoiseGateThresholdDb(-52.0f);
    updateFilters();
    reset();
}

void UniversalMicConditioner::reset() {
    dcX1_ = 0.0f;
    dcY1_ = 0.0f;
    rumbleHpf_.reset();
    presenceShelf_.reset();
    ultrasonicLpf_.reset();
    gateIsOpen_ = false;
    gateEnv_ = 0.0f;
    fastEnv_ = 0.0f;
    rmsSq_ = 0.0001f;
    smoothedAutoGain_ = (profile_ == MicProfile::BuiltInPhoneMic) ? 2.0f : 1.0f;
}

void UniversalMicConditioner::setMicProfile(MicProfile profile) {
    if (profile_ != profile) {
        profile_ = profile;
        updateFilters();
    }
}

void UniversalMicConditioner::setNoiseGateThresholdDb(float thresholdDb) {
    const float clamped = clampf(thresholdDb, -75.0f, -24.0f);
    gateOpenLinear_ = dbToLinear(clamped);
    gateCloseLinear_ = dbToLinear(clamped - 5.0f); // 5 dB hysteresis prevents chatter
}

void UniversalMicConditioner::updateFilters() {
    switch (profile_) {
        case MicProfile::BuiltInPhoneMic:
            // Built-in phone MEMS mics have strong handling rumble (<85Hz) and a sharp
            // 5-9 kHz resonant peak that causes harsh sibilance when pitch-corrected.
            rumbleHpf_.setHighPass(sampleRate_, 85.0f, 0.707f);
            presenceShelf_.setHighShelf(sampleRate_, 4200.0f, -4.5f, 0.707f);
            ultrasonicLpf_.setLowPass(sampleRate_, 12500.0f, 0.707f);
            break;

        case MicProfile::WiredHeadsetMic:
            rumbleHpf_.setHighPass(sampleRate_, 95.0f, 0.707f);
            presenceShelf_.setHighShelf(sampleRate_, 4500.0f, -2.5f, 0.707f);
            ultrasonicLpf_.setLowPass(sampleRate_, 14000.0f, 0.707f);
            break;

        case MicProfile::ExternalUsbMic:
        default:
            // Preserve external studio USB microphone natural frequency response
            rumbleHpf_.setHighPass(sampleRate_, 65.0f, 0.707f);
            presenceShelf_.setBypass();
            ultrasonicLpf_.setLowPass(sampleRate_, 18000.0f, 0.707f);
            break;
    }
}

void UniversalMicConditioner::process(float* samples, int32_t numFrames) {
    if (!samples || numFrames <= 0) return;

    const float maxAutoGain = (profile_ == MicProfile::BuiltInPhoneMic)
        ? dbToLinear(16.5f)   // Up to +16.5 dB boost for quiet VOICE_PERFORMANCE / UNPROCESSED phone paths
        : dbToLinear(10.0f);  // Gentle +10 dB ceiling on USB interfaces
    const float minAutoGain = dbToLinear(-12.0f); // Pad down hot mics preventing clipping

    for (int32_t i = 0; i < numFrames; ++i) {
        const float raw = samples[i];

        // 1. DC Blocker
        const float dcOut = raw - dcX1_ + dcR_ * dcY1_;
        dcX1_ = raw;
        dcY1_ = dcOut;

        // 2. Frequency conditioning (HPF + MEMS compensation + LPF)
        float x = rumbleHpf_.process(dcOut);
        x = presenceShelf_.process(x);
        x = ultrasonicLpf_.process(x);
        x *= manualGainLinear_;

        // 3. Fast envelope follower for hysteresis noise gate
        const float absX = std::fabs(x);
        if (absX > fastEnv_) {
            fastEnv_ = envAttackCoeff_ * fastEnv_ + (1.0f - envAttackCoeff_) * absX;
        } else {
            fastEnv_ = envReleaseCoeff_ * fastEnv_ + (1.0f - envReleaseCoeff_) * absX;
        }

        if (!gateIsOpen_ && fastEnv_ >= gateOpenLinear_) {
            gateIsOpen_ = true;
        } else if (gateIsOpen_ && fastEnv_ < gateCloseLinear_) {
            gateIsOpen_ = false;
        }

        // Smooth downward expander (attenuates background room floor by -24 dB rather than hard chop)
        const float targetGate = gateIsOpen_ ? 1.0f : 0.063f;
        const float gCoeff = (targetGate > gateEnv_) ? gateAttackCoeff_ : gateReleaseCoeff_;
        gateEnv_ = gCoeff * gateEnv_ + (1.0f - gCoeff) * targetGate;

        // 4. Universal Vocal Auto-Leveler (updates only when voice is present above gate!)
        if (gateIsOpen_ && absX > gateOpenLinear_ * 1.4f) {
            rmsSq_ = rmsCoeff_ * rmsSq_ + (1.0f - rmsCoeff_) * (x * x);
        }

        float desiredGain = smoothedAutoGain_;
        if (autoLevelEnabled_ && gateIsOpen_) {
            const float currentRms = std::sqrt(std::max(rmsSq_, 1e-7f));
            desiredGain = clampf(targetRmsLinear_ / currentRms, minAutoGain, maxAutoGain);
        } else if (!autoLevelEnabled_) {
            desiredGain = 1.0f;
        }

        const float smoothCoeff = (desiredGain > smoothedAutoGain_) ? gainSmoothUpCoeff_ : gainSmoothDownCoeff_;
        smoothedAutoGain_ = smoothCoeff * smoothedAutoGain_ + (1.0f - smoothCoeff) * desiredGain;

        const float conditioned = x * gateEnv_ * smoothedAutoGain_;
        samples[i] = softClip(conditioned, 0.95f);
    }
}

} // namespace chune::dsp
