#include "UniversalMicConditioner.h"

namespace chune::dsp {

void UniversalMicConditioner::prepare(float sampleRate) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    dcR_ = clampf(1.0f - (kTwoPi * 15.0f / sampleRate_), 0.98f, 0.9995f);

    envAttackCoeff_ = calcOnePoleCoeff(1.5f, sampleRate_);
    envReleaseCoeff_ = calcOnePoleCoeff(45.0f, sampleRate_);
    gateAttackCoeff_ = calcOnePoleCoeff(2.5f, sampleRate_);
    // Hold the gate open briefly after a phrase falls below threshold, then release smoothly.
    // This protects quiet consonant tails and room-tone transitions from chattering shut.
    gateReleaseCoeff_ = calcOnePoleCoeff(120.0f, sampleRate_);
    gateHoldSamples_ = std::max(1, static_cast<int32_t>(sampleRate_ * 0.065f));

    // Dynamic Plosive Pop-Filter: 1.1 ms transient blast catch, 42 ms natural chest-warmth recovery
    plosiveAttackCoeff_ = calcOnePoleCoeff(1.1f, sampleRate_);
    plosiveReleaseCoeff_ = calcOnePoleCoeff(42.0f, sampleRate_);

    // Singing-Safe Breath Control: 18 ms gentle inhale catch (preserves short consonants!), 70 ms smooth release
    breathAttackCoeff_ = calcOnePoleCoeff(18.0f, sampleRate_);
    breathReleaseCoeff_ = calcOnePoleCoeff(70.0f, sampleRate_);

    // Dynamic De-Esser: 0.9 ms ultra-fast fricative catch, 35 ms transparent vowel recovery
    deEssAttackCoeff_ = calcOnePoleCoeff(0.9f, sampleRate_);
    deEssReleaseCoeff_ = calcOnePoleCoeff(35.0f, sampleRate_);
    // Smooth the applied gain independently of the detector envelope to avoid
    // per-sample gain jumps (and modulation distortion) on sustained sibilants.
    deEssGainAttackCoeff_ = calcOnePoleCoeff(1.2f, sampleRate_);
    deEssGainReleaseCoeff_ = calcOnePoleCoeff(28.0f, sampleRate_);

    rmsCoeff_ = calcOnePoleCoeff(180.0f, sampleRate_);
    gainSmoothUpCoeff_ = calcOnePoleCoeff(450.0f, sampleRate_);
    gainSmoothDownCoeff_ = calcOnePoleCoeff(95.0f, sampleRate_);

    plosiveLowLpf_.setLowPass(sampleRate_, 130.0f, 0.707f);
    plosiveBodyHpf_.setHighPass(sampleRate_, 280.0f, 0.707f);
    breathLowLpf_.setLowPass(sampleRate_, 450.0f, 0.707f);
    breathHighHpf_.setHighPass(sampleRate_, 1100.0f, 0.707f);
    crossoverFilterInitialized_ = false;
    setDeEsserCrossoverHz(deEsserCrossoverHz_);
    setNoiseGateThresholdDb(-52.0f);
    updateFilters();
    reset();
}

void UniversalMicConditioner::reset() {
    dcX1_ = 0.0f;
    dcY1_ = 0.0f;
    rumbleHpf_.reset();
    plosiveLowLpf_.reset();
    plosiveBodyHpf_.reset();
    breathLowLpf_.reset();
    breathHighHpf_.reset();
    memsGentleTrim_.reset();
    ultrasonicLpf_.reset();
    sibilanceCrossoverHpf_.reset();
    previousSibilanceCrossoverHpf_.reset();
    crossoverFadeRemaining_ = 0;
    plosiveLowEnv_ = 0.0f;
    plosiveMidHighEnv_ = 0.0f;
    plosiveGain_ = 1.0f;
    breathLowEnv_ = 0.0f;
    breathHighEnv_ = 0.0f;
    breathGain_ = 1.0f;
    sibilantEnv_ = 0.0f;
    vocalBroadEnv_ = 0.0f;
    deEssGain_ = 1.0f;
    gateIsOpen_ = false;
    gateHoldRemaining_ = 0;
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

void UniversalMicConditioner::setDeEsserCrossoverHz(float frequencyHz) {
    const float maxUsableHz = std::max(3000.0f, std::min(9000.0f, sampleRate_ * 0.45f));
    const float clampedHz = clampf(frequencyHz, 3000.0f, maxUsableHz);
    if (crossoverFilterInitialized_ && std::fabs(clampedHz - deEsserCrossoverHz_) < 0.5f) return;

    deEsserCrossoverHz_ = clampedHz;
    if (crossoverFilterInitialized_) {
        // Keep the old filter state and crossfade to the new cutoff instead of exposing an
        // abrupt coefficient/state change as a click when the user moves the Pro slider.
        previousSibilanceCrossoverHpf_ = sibilanceCrossoverHpf_;
    }
    sibilanceCrossoverHpf_.setHighPass(sampleRate_, deEsserCrossoverHz_, 0.707f);
    crossoverFilterInitialized_ = true;
    crossoverFadeSamples_ = std::max(1, static_cast<int32_t>(sampleRate_ * 0.010f));
    crossoverFadeRemaining_ = crossoverFadeSamples_;
}

void UniversalMicConditioner::setNoiseGateThresholdDb(float thresholdDb) {
    const float clamped = clampf(thresholdDb, -75.0f, -24.0f);
    gateOpenLinear_ = dbToLinear(clamped);
    gateCloseLinear_ = dbToLinear(clamped - 5.0f);
}

void UniversalMicConditioner::updateFilters() {
    switch (profile_) {
        case MicProfile::BuiltInPhoneMic:
            // Light -2 dB static trim + strong Split-Band Dynamic De-Esser & Plosive Pop-Filter preserves
            // open vowel air & chest warmth while clamping MEMS sibilants & handheld "P/B" air blasts!
            rumbleHpf_.setHighPass(sampleRate_, 85.0f, 0.707f);
            memsGentleTrim_.setHighShelf(sampleRate_, 5200.0f, -2.0f, 0.707f);
            ultrasonicLpf_.setLowPass(sampleRate_, 14000.0f, 0.707f);
            deEsserStrength_ = 0.85f;
            plosiveStrength_ = 0.90f;
            break;

        case MicProfile::WiredHeadsetMic:
            rumbleHpf_.setHighPass(sampleRate_, 95.0f, 0.707f);
            memsGentleTrim_.setHighShelf(sampleRate_, 5200.0f, -1.5f, 0.707f);
            ultrasonicLpf_.setLowPass(sampleRate_, 15000.0f, 0.707f);
            deEsserStrength_ = 0.65f;
            plosiveStrength_ = 0.80f;
            break;

        case MicProfile::ExternalUsbMic:
        default:
            rumbleHpf_.setHighPass(sampleRate_, 65.0f, 0.707f);
            memsGentleTrim_.setBypass();
            ultrasonicLpf_.setLowPass(sampleRate_, 18500.0f, 0.707f);
            deEsserStrength_ = 0.35f; // Gentle studio de-essing on condenser mics
            plosiveStrength_ = 0.45f; // Gentle pop protection (condensers usually have physical pop filter)
            break;
    }
}

void UniversalMicConditioner::process(float* samples, int32_t numFrames, bool isVoiced) {
    if (!samples || numFrames <= 0) return;

    const float maxAutoGain = (profile_ == MicProfile::BuiltInPhoneMic)
        ? dbToLinear(16.5f)
        : dbToLinear(10.0f);
    const float minAutoGain = dbToLinear(-12.0f);

    for (int32_t i = 0; i < numFrames; ++i) {
        const float raw = samples[i];

        // 1. DC Blocker + Rumble HPF + Ultrasonic LPF
        const float dcOut = raw - dcX1_ + dcR_ * dcY1_;
        dcX1_ = raw;
        dcY1_ = dcOut;

        float x = rumbleHpf_.process(dcOut);
        x = memsGentleTrim_.process(x);
        x = ultrasonicLpf_.process(x);
        x = softClip(x * manualGainLinear_, 0.98f); // Pre-de-esser headroom guard for +12..+18 dB USB preamp boost

        // 1b. Dynamic Plosive Pop-Filter (< 130 Hz Transient Burst Suppressor)
        // Splits x into lowPopBand (< 130 Hz) and upperBodyBand (`x - lowPopBand` for transparent audio sum),
        // while measuring true vocal harmonic support via dedicated `plosiveBodyHpf_` (> 280 Hz) so IIR phase
        // shift at 95 Hz can never leak low-frequency thump into the reference detector!
        const float lowPopBand = plosiveLowLpf_.process(x);
        const float upperBodyBand = x - lowPopBand;
        const float harmonicBody = plosiveBodyHpf_.process(x);
        const float absLowPop = std::fabs(lowPopBand);
        const float absUpperBody = std::fabs(harmonicBody);

        plosiveLowEnv_ = (absLowPop > plosiveLowEnv_)
            ? (plosiveAttackCoeff_ * plosiveLowEnv_ + (1.0f - plosiveAttackCoeff_) * absLowPop)
            : (plosiveReleaseCoeff_ * plosiveLowEnv_ + (1.0f - plosiveReleaseCoeff_) * absLowPop);

        plosiveMidHighEnv_ = (absUpperBody > plosiveMidHighEnv_)
            ? (envAttackCoeff_ * plosiveMidHighEnv_ + (1.0f - envAttackCoeff_) * absUpperBody)
            : (envReleaseCoeff_ * plosiveMidHighEnv_ + (1.0f - envReleaseCoeff_) * absUpperBody);

        float targetPlosiveGain = 1.0f;
        const float plosiveRelThreshold = plosiveMidHighEnv_ * 1.85f + 0.010f;
        if (plosiveLowEnv_ > plosiveRelThreshold && plosiveStrength_ > 0.01f) {
            const float popRatio = plosiveRelThreshold / std::max(plosiveLowEnv_, 1e-6f);
            const float maxPopCut = 0.20f; // Up to -14 dB transient plosive clamp
            targetPlosiveGain = std::max(maxPopCut, std::pow(popRatio, plosiveStrength_ * 1.25f));
        }
        plosiveGain_ = 0.82f * plosiveGain_ + 0.18f * targetPlosiveGain;
        x = upperBodyBand + lowPopBand * plosiveGain_;

        // 2. Split-Band Relative-Threshold Dynamic Vocal De-Esser
        // Splits x into lowMid (< 4.8 kHz) and highSibilance (> 4.8 kHz).
        // When high-band energy exceeds 0.42 * broadband vocal energy ("S/T/Sh" fricative),
        // dynamically attenuates ONLY the high sibilance band while leaving vowel body untouched!
        float highBand = sibilanceCrossoverHpf_.process(x);
        if (crossoverFadeRemaining_ > 0) {
            const float previousHighBand = previousSibilanceCrossoverHpf_.process(x);
            const float fade = 1.0f - static_cast<float>(crossoverFadeRemaining_) /
                                      static_cast<float>(crossoverFadeSamples_);
            highBand = previousHighBand + (highBand - previousHighBand) * fade;
            --crossoverFadeRemaining_;
        }
        const float lowMidBand = x - highBand;

        const float absHigh = std::fabs(highBand);
        const float absBroad = std::fabs(x);

        sibilantEnv_ = (absHigh > sibilantEnv_)
            ? (deEssAttackCoeff_ * sibilantEnv_ + (1.0f - deEssAttackCoeff_) * absHigh)
            : (deEssReleaseCoeff_ * sibilantEnv_ + (1.0f - deEssReleaseCoeff_) * absHigh);

        vocalBroadEnv_ = (absBroad > vocalBroadEnv_)
            ? (envAttackCoeff_ * vocalBroadEnv_ + (1.0f - envAttackCoeff_) * absBroad)
            : (envReleaseCoeff_ * vocalBroadEnv_ + (1.0f - envReleaseCoeff_) * absBroad);

        float targetDeEssGain = 1.0f;
        const float relThreshold = vocalBroadEnv_ * 0.38f + 0.0015f;
        if (sibilantEnv_ > relThreshold && deEsserStrength_ > 0.01f) {
            const float ratio = relThreshold / std::max(sibilantEnv_, 1e-6f);
            const float maxCut = 0.28f; // Up to -11 dB clamp on harsh close-mic sibilants
            const float compressedGain = std::max(maxCut, std::pow(ratio, deEsserStrength_));
            targetDeEssGain = compressedGain;
        }
        const float deEssGainCoeff = (targetDeEssGain < deEssGain_)
            ? deEssGainAttackCoeff_ : deEssGainReleaseCoeff_;
        deEssGain_ = deEssGainCoeff * deEssGain_ +
                     (1.0f - deEssGainCoeff) * targetDeEssGain;
        x = lowMidBand + highBand * deEssGain_;

        // 2b. Singing-Safe Breath Control (Unvoiced Aspiration / Inhale Attenuator)
        // Detects sustained unvoiced mid-high aspiration (> 1.1 kHz) lacking < 450 Hz voiced
        // fundamental energy (`!isVoiced && breathHighEnv_ > breathLowEnv_ * 2.1`). Uses an 18 ms
        // smooth attack so fast unvoiced consonants stay crisp while loud breath gasps between
        // lines are gently attenuated by up to -11 dB!
        const float breathLow = std::fabs(breathLowLpf_.process(x));
        const float breathHigh = std::fabs(breathHighHpf_.process(x));
        breathLowEnv_ = (breathLow > breathLowEnv_)
            ? (envAttackCoeff_ * breathLowEnv_ + (1.0f - envAttackCoeff_) * breathLow)
            : (envReleaseCoeff_ * breathLowEnv_ + (1.0f - envReleaseCoeff_) * breathLow);
        breathHighEnv_ = (breathHigh > breathHighEnv_)
            ? (envAttackCoeff_ * breathHighEnv_ + (1.0f - envAttackCoeff_) * breathHigh)
            : (envReleaseCoeff_ * breathHighEnv_ + (1.0f - envReleaseCoeff_) * breathHigh);

        float targetBreathGain = 1.0f;
        const float breathRefThreshold = breathLowEnv_ * 2.10f + 0.0040f;
        if (!isVoiced && breathStrength_ > 0.01f && breathHighEnv_ > breathRefThreshold) {
            const float breathRatio = breathRefThreshold / std::max(breathHighEnv_, 1e-6f);
            const float maxBreathCut = 0.28f; // Up to -11 dB smooth breath reduction
            targetBreathGain = std::max(maxBreathCut, std::pow(breathRatio, breathStrength_ * 1.15f));
        }
        const float bCoeff = (targetBreathGain < breathGain_) ? breathAttackCoeff_ : breathReleaseCoeff_;
        breathGain_ = bCoeff * breathGain_ + (1.0f - bCoeff) * targetBreathGain;
        x *= breathGain_;

        // 3. Adaptive Hysteresis Noise Gate / Downward Expander
        const float absX = std::fabs(x);
        fastEnv_ = (absX > fastEnv_)
            ? (envAttackCoeff_ * fastEnv_ + (1.0f - envAttackCoeff_) * absX)
            : (envReleaseCoeff_ * fastEnv_ + (1.0f - envReleaseCoeff_) * absX);

        if (!gateIsOpen_ && fastEnv_ >= gateOpenLinear_) {
            gateIsOpen_ = true;
            gateHoldRemaining_ = gateHoldSamples_;
        } else if (gateIsOpen_) {
            if (fastEnv_ >= gateCloseLinear_) {
                gateHoldRemaining_ = gateHoldSamples_;
            } else if (gateHoldRemaining_ > 0) {
                --gateHoldRemaining_;
            } else {
                gateIsOpen_ = false;
            }
        }

        const float targetGate = gateIsOpen_ ? 1.0f : 0.05f;
        const float gCoeff = (targetGate > gateEnv_) ? gateAttackCoeff_ : gateReleaseCoeff_;
        gateEnv_ = gCoeff * gateEnv_ + (1.0f - gCoeff) * targetGate;

        // 4. Universal Vocal Auto-Leveler (-18 dBFS studio operating target)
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
