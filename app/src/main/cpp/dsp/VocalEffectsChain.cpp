#include "VocalEffectsChain.h"
#include <algorithm>
#include <cmath>

namespace chune::dsp {

void VocalEffectsChain::prepare(float sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    const size_t scratchCap = static_cast<size_t>(std::max(maxBlockFrames, 4096));

    compAttack_ = calcOnePoleCoeff(8.0f, sampleRate_);
    compRelease_ = calcOnePoleCoeff(110.0f, sampleRate_);

    harmonyHighShifter_.prepare(sampleRate_);
    harmonyHighShifter_.setFormantShiftSemitones(-1.2f); // Keep +3rd harmony natural, non-chipmunk
    harmonyLowShifter_.prepare(sampleRate_);
    harmonyLowShifter_.setFormantShiftSemitones(1.0f);   // Keep -4th harmony clear & warm
    subOctaveShifter_.prepare(sampleRate_);
    subOctaveShifter_.setFormantShiftSemitones(-2.4f);   // Deep resonant chest sub-octave
    harmHighScratch_.assign(scratchCap, 0.0f);
    harmLowScratch_.assign(scratchCap, 0.0f);
    subOctaveScratch_.assign(scratchCap, 0.0f);

    telHpf_.setHighPass(sampleRate_, 380.0f, 0.90f);
    telLpf_.setLowPass(sampleRate_, 3300.0f, 0.90f);
    exciterHpf_.setHighPass(sampleRate_, 2600.0f, 0.707f);
    tubeDcR_ = clampf(1.0f - (kTwoPi * 18.0f / sampleRate_), 0.985f, 0.9995f);

    int32_t dCap = 1;
    while (dCap < static_cast<int32_t>(sampleRate_ * 0.055f)) {
        dCap <<= 1;
    }
    doublerBuf_.assign(static_cast<size_t>(dCap), 0.0f);
    doublerMask_ = dCap - 1;
    doublerWrite_ = 0;
    lfoPhase_ = 0.0f;
    lfoInc_ = 0.85f / sampleRate_;

    // Stereo Ping-Pong Delay buffer (~1.3s max delay capacity)
    int32_t pCap = 1;
    while (pCap < static_cast<int32_t>(sampleRate_ * 1.25f)) {
        pCap <<= 1;
    }
    pingBufL_.assign(static_cast<size_t>(pCap), 0.0f);
    pingBufR_.assign(static_cast<size_t>(pCap), 0.0f);
    pingMask_ = pCap - 1;
    pingWrite_ = 0;
    setDelayBpm(120.0f);
    delayFeedbackLpf_.setLowPass(sampleRate_, 3600.0f, 0.707f); // Warm analog tape-echo roll-off

    const float scale = sampleRate_ / 44100.0f;
    constexpr int32_t kCombBase[4] = {1116, 1277, 1422, 1557};
    constexpr int32_t kAllpassBase[2] = {556, 441};
    constexpr int32_t kStereoSpread = 23;

    for (size_t i = 0; i < 4; ++i) {
        combsL_[i].init(static_cast<int32_t>(kCombBase[i] * scale));
        combsR_[i].init(static_cast<int32_t>((kCombBase[i] + kStereoSpread) * scale));
    }
    for (size_t i = 0; i < 2; ++i) {
        allpassL_[i].init(static_cast<int32_t>(kAllpassBase[i] * scale));
        allpassR_[i].init(static_cast<int32_t>((kAllpassBase[i] + kStereoSpread) * scale));
    }

    reverbPreHpf_.setHighPass(sampleRate_, 240.0f, 0.707f);
    applyPresetParameters(getBuiltInPreset(PresetId::ModernPop));
    reset();
}

void VocalEffectsChain::reset() {
    warmthEq_.reset();
    airEq_.reset();
    telHpf_.reset();
    telLpf_.reset();
    exciterHpf_.reset();
    reverbPreHpf_.reset();
    delayFeedbackLpf_.reset();
    tubeDcX1_ = 0.0f;
    tubeDcY1_ = 0.0f;
    compEnv_ = 0.0f;
    compReductionDb_ = 0.0f;
    harmonyHighShifter_.reset();
    harmonyLowShifter_.reset();
    subOctaveShifter_.reset();
    std::fill(doublerBuf_.begin(), doublerBuf_.end(), 0.0f);
    std::fill(pingBufL_.begin(), pingBufL_.end(), 0.0f);
    std::fill(pingBufR_.begin(), pingBufR_.end(), 0.0f);
    doublerWrite_ = 0;
    pingWrite_ = 0;
    lfoPhase_ = 0.0f;
    for (auto& c : combsL_) c.clear();
    for (auto& c : combsR_) c.clear();
    for (auto& a : allpassL_) a.clear();
    for (auto& a : allpassR_) a.clear();
}

void VocalEffectsChain::applyPresetParameters(const VocalPreset& preset) {
    warmthEq_.setLowShelf(sampleRate_, 220.0f, preset.warmthDb, 0.707f);
    airEq_.setHighShelf(sampleRate_, 6500.0f, preset.presenceAirDb, 0.707f);
    compAmount_ = clampf(preset.compressionAmount, 0.0f, 1.0f);
    doublerMix_ = clampf(preset.doublerMix, 0.0f, 0.7f);
    harmonyMix_ = clampf(preset.harmonyMix, 0.0f, 0.65f);
    subOctaveMix_ = clampf(preset.subOctaveMix, 0.0f, 0.65f);
    telephoneBandpass_ = clampf(preset.telephoneBandpass, 0.0f, 1.0f);
    delayMix_ = clampf(preset.delayMix, 0.0f, 0.55f);
    reverbMix_ = clampf(preset.reverbMix, 0.0f, 0.65f);
    reverbFeedback_ = clampf(0.55f + preset.reverbDecay * 0.36f, 0.50f, 0.91f);
    reverbDamp_ = 0.30f;
}

void VocalEffectsChain::setReverbMixOverride(float reverbMix01) {
    reverbMix_ = clampf(reverbMix01, 0.0f, 0.65f);
}

void VocalEffectsChain::setHarmonyMixOverride(float harmonyMix01) {
    harmonyMix_ = clampf(harmonyMix01, 0.0f, 0.65f);
}

void VocalEffectsChain::setSubOctaveMixOverride(float subMix01) {
    subOctaveMix_ = clampf(subMix01, 0.0f, 0.65f);
}

void VocalEffectsChain::setDoublerMixOverride(float doublerMix01) {
    doublerMix_ = clampf(doublerMix01, 0.0f, 0.70f);
}

void VocalEffectsChain::setDelayMixOverride(float delayMix01) {
    delayMix_ = clampf(delayMix01, 0.0f, 0.55f);
}

void VocalEffectsChain::setDelayBpm(float bpm) {
    delayBpm_ = clampf(bpm, 65.0f, 190.0f);
    updateDelayTiming();
}

void VocalEffectsChain::setDelaySubdivision(DelaySubdivision subdiv) {
    delaySubdivision_ = subdiv;
    updateDelayTiming();
}

void VocalEffectsChain::updateDelayTiming() {
    const float beatSec = 60.0f / clampf(delayBpm_, 65.0f, 190.0f);
    float delaySec = beatSec * 0.5f;
    switch (delaySubdivision_) {
        case DelaySubdivision::AutoAdaptive:
            delaySec = beatSec * 0.5f;
            if (delaySec < 0.21f) delaySec *= 1.5f;
            break;
        case DelaySubdivision::Eighth:
            delaySec = beatSec * 0.50f;
            break;
        case DelaySubdivision::DottedEighth:
            delaySec = beatSec * 0.75f;
            break;
        case DelaySubdivision::Quarter:
            delaySec = beatSec * 1.00f;
            break;
        case DelaySubdivision::Triplet:
            delaySec = beatSec * (2.0f / 3.0f);
            break;
    }
    const float maxSamples = static_cast<float>(std::max(1024, pingMask_ - 64));
    delaySamples_ = static_cast<int32_t>(
        clampf(delaySec * sampleRate_, sampleRate_ * 0.11f, maxSamples));
}

float VocalEffectsChain::computeDiatonicIntervalRatio(
    float baseMidi,
    int32_t scaleSteps,
    int32_t rootKey,
    ScaleType scale,
    uint16_t customNoteMask) {

    if (scaleSteps == 0) return 1.0f;
    const uint16_t mask12 = static_cast<uint16_t>(customNoteMask & 0x0FFFU);
    if (mask12 == 0U && scale == ScaleType::Chromatic) {
        // Default musical minor/major 3rd (+4 st) or perfect 4th below (-5 st) when Chromatic
        const float st = (scaleSteps > 0) ? 4.0f : -5.0f;
        return semitonesToRatio(st);
    }

    const int32_t startNote = static_cast<int32_t>(std::round(baseMidi));
    int32_t cur = startNote;
    const int32_t dir = (scaleSteps > 0) ? 1 : -1;
    int32_t remaining = std::abs(scaleSteps);

    int32_t guard = 0;
    while (remaining > 0 && guard < 24) {
        cur += dir;
        const int32_t pc = ((cur % 12) + 12) % 12;
        const bool allowed = (mask12 != 0U)
            ? ((mask12 & (1U << pc)) != 0U)
            : ScaleQuantizer::isNoteInScale(cur, rootKey, scale);
        if (allowed) {
            remaining--;
        }
        guard++;
    }
    return semitonesToRatio(static_cast<float>(cur - startNote));
}

void VocalEffectsChain::processMonoToStereo(
    const float* monoIn,
    float* outLeft,
    float* outRight,
    int32_t numFrames,
    float targetMidi,
    int32_t rootKey,
    ScaleType scale,
    bool voiced,
    uint16_t customNoteMask,
    float a4ReferenceHz) {

    if (!monoIn || !outLeft || !outRight || numFrames <= 0) return;

    const float periodSamples = sampleRate_ / std::max(midiToHz(targetMidi, a4ReferenceHz), 65.0f);
    const bool useHarmony = (harmonyMix_ > 0.008f) && (numFrames <= static_cast<int32_t>(harmHighScratch_.size()));
    if (useHarmony) {
        float ratioVoiceA = 1.0f;
        float ratioVoiceB = 1.0f;
        switch (harmonyVoicingMode_) {
            case HarmonyVoicingMode::Diatonic3rdAnd4th:
                ratioVoiceA = computeDiatonicIntervalRatio(targetMidi, +2, rootKey, scale, customNoteMask);
                ratioVoiceB = computeDiatonicIntervalRatio(targetMidi, -2, rootKey, scale, customNoteMask);
                harmonyHighShifter_.setFormantShiftSemitones(-1.2f);
                harmonyLowShifter_.setFormantShiftSemitones(1.0f);
                break;
            case HarmonyVoicingMode::Power3rdAnd5th:
                ratioVoiceA = computeDiatonicIntervalRatio(targetMidi, +2, rootKey, scale, customNoteMask);
                ratioVoiceB = computeDiatonicIntervalRatio(targetMidi, +4, rootKey, scale, customNoteMask);
                harmonyHighShifter_.setFormantShiftSemitones(-1.2f);
                harmonyLowShifter_.setFormantShiftSemitones(-1.8f); // Keep +5th warm & natural (anti-chipmunk)
                break;
            case HarmonyVoicingMode::FifthAnd4th:
                ratioVoiceA = computeDiatonicIntervalRatio(targetMidi, +4, rootKey, scale, customNoteMask);
                ratioVoiceB = computeDiatonicIntervalRatio(targetMidi, -2, rootKey, scale, customNoteMask);
                harmonyHighShifter_.setFormantShiftSemitones(-1.8f);
                harmonyLowShifter_.setFormantShiftSemitones(1.0f);
                break;
            case HarmonyVoicingMode::OctaveShimmer:
                ratioVoiceA = 2.0f;  // +12 st upper octave shimmer
                ratioVoiceB = 0.5f;  // -12 st lower octave body
                harmonyHighShifter_.setFormantShiftSemitones(-2.6f); // Silky vocal shimmer without harshness
                harmonyLowShifter_.setFormantShiftSemitones(-1.6f);
                break;
        }

        harmonyHighShifter_.processBlock(monoIn, harmHighScratch_.data(), numFrames, ratioVoiceA, periodSamples, voiced);
        harmonyLowShifter_.processBlock(monoIn, harmLowScratch_.data(), numFrames, ratioVoiceB, periodSamples, voiced);
    }

    const bool useSubOctave = (subOctaveMix_ > 0.008f) && (numFrames <= static_cast<int32_t>(subOctaveScratch_.size()));
    if (useSubOctave) {
        subOctaveShifter_.processBlock(monoIn, subOctaveScratch_.data(), numFrames, 0.5f, periodSamples, voiced);
    }

    const float compThreshold = 0.16f;
    const float makeupGain = 1.0f + compAmount_ * 0.38f;
    const float baseDelayL = sampleRate_ * 0.014f;
    const float baseDelayR = sampleRate_ * 0.021f;
    const float modDepth = sampleRate_ * 0.0018f;
    float maxReductionDb = 0.0f;

    for (int32_t i = 0; i < numFrames; ++i) {
        // 1. Tone EQ + Optional Vintage Lo-Fi Telephone Bandpass + Warm Asymmetric Tube Saturation & Air Exciter
        float v = warmthEq_.process(monoIn[i]);
        v = airEq_.process(v);
        if (telephoneBandpass_ > 0.01f) {
            const float band = telLpf_.process(telHpf_.process(v));
            const float grit = std::tanh(band * 2.35f) * 0.86f;
            v = v * (1.0f - telephoneBandpass_) + grit * telephoneBandpass_;
        }
        if (tubeDrive_ > 0.005f) {
            // Asymmetric Class-A triode saturation (2nd + 3rd harmonics) + parallel >2.6 kHz vocal air exciter
            const float driveGain = 1.0f + tubeDrive_ * 3.2f;
            const float bias = 0.14f * tubeDrive_;
            const float satRaw = (std::tanh(v * driveGain + bias) - std::tanh(bias)) / std::tanh(driveGain);
            const float satClean = satRaw - tubeDcX1_ + tubeDcR_ * tubeDcY1_;
            tubeDcX1_ = satRaw;
            tubeDcY1_ = satClean;

            const float highAir = exciterHpf_.process(v);
            const float airSparkle = std::tanh(highAir * (1.6f + tubeDrive_ * 3.8f)) * (0.28f * tubeDrive_);
            v = v * (1.0f - 0.58f * tubeDrive_) + satClean * (0.58f * tubeDrive_) + airSparkle;
        }

        // 2. Optical Vocal Compressor
        const float absV = std::fabs(v);
        const float coeff = (absV > compEnv_) ? compAttack_ : compRelease_;
        compEnv_ = coeff * compEnv_ + (1.0f - coeff) * absV;

        float compGain = 1.0f;
        if (compEnv_ > compThreshold && compAmount_ > 0.01f) {
            const float overRatio = compEnv_ / compThreshold;
            const float fullGain = std::pow(overRatio, -0.71f);
            compGain = 1.0f - compAmount_ * (1.0f - fullGain);
            const float redDb = -20.0f * std::log10(std::max(compGain, 0.05f));
            if (redDb > maxReductionDb) maxReductionDb = redDb;
        }
        v *= compGain * makeupGain;

        // 3. Stereo Vocal Doubler
        doublerBuf_[doublerWrite_ & doublerMask_] = v;
        float dblL = 0.0f;
        float dblR = 0.0f;
        if (doublerMix_ > 0.005f) {
            lfoPhase_ += lfoInc_;
            if (lfoPhase_ >= 1.0f) lfoPhase_ -= 1.0f;
            const float sinLfo = std::sin(kTwoPi * lfoPhase_);
            const float cosLfo = std::cos(kTwoPi * lfoPhase_);

            const auto readDoubler = [&](float delaySamples) -> float {
                const float pos = static_cast<float>(doublerWrite_) - delaySamples;
                const int32_t idx0 = static_cast<int32_t>(std::floor(pos));
                const float frac = pos - static_cast<float>(idx0);
                const float s0 = doublerBuf_[idx0 & doublerMask_];
                const float s1 = doublerBuf_[(idx0 + 1) & doublerMask_];
                return s0 + frac * (s1 - s0);
            };

            dblL = readDoubler(baseDelayL + modDepth * sinLfo);
            dblR = readDoubler(baseDelayR + modDepth * cosLfo);
        }
        doublerWrite_++;

        float sigL = v + doublerMix_ * 0.45f * dblL;
        float sigR = v + doublerMix_ * 0.45f * dblR;

        // 4. Blend Scale-Locked Stereo Harmonies (+3rd Left / -4th Right) + Centered Sub-Octave (-12st)
        if (useHarmony) {
            const float hUp = harmHighScratch_[i] * compGain;
            const float hLo = harmLowScratch_[i] * compGain;
            sigL += harmonyMix_ * (0.68f * hUp + 0.32f * hLo);
            sigR += harmonyMix_ * (0.32f * hUp + 0.68f * hLo);
        }
        if (useSubOctave) {
            const float sub = subOctaveScratch_[i] * compGain * subOctaveMix_;
            sigL += sub;
            sigR += sub;
        }

        // 5. Ducked Stereo Ping-Pong Delay (automatically ducks by up to -9 dB while singing actively!)
        if (delayMix_ > 0.005f) {
            const int32_t readIdx = (pingWrite_ - delaySamples_) & pingMask_;
            const float tapL = pingBufL_[readIdx];
            const float tapR = pingBufR_[readIdx];

            const float filteredCross = delayFeedbackLpf_.process(v * 0.65f + tapR * delayFeedback_);
            pingBufL_[pingWrite_ & pingMask_] = filteredCross;
            pingBufR_[pingWrite_ & pingMask_] = tapL * delayFeedback_;
            pingWrite_++;

            // Duck echo tail when lead vocal envelope is loud, bloom cleanly between phrases!
            const float duckGain = 1.0f / (1.0f + compEnv_ * 6.5f);
            sigL += tapL * delayMix_ * duckGain;
            sigR += tapR * delayMix_ * duckGain;
        }

        // 6. Studio Stereo Plate Reverb
        if (reverbMix_ > 0.005f) {
            const float revIn = reverbPreHpf_.process(0.5f * (sigL + sigR)) * 0.032f;
            float sumL = 0.0f;
            float sumR = 0.0f;
            for (size_t c = 0; c < 4; ++c) {
                sumL += combsL_[c].process(revIn, reverbFeedback_, reverbDamp_);
                sumR += combsR_[c].process(revIn, reverbFeedback_, reverbDamp_);
            }
            for (size_t a = 0; a < 2; ++a) {
                sumL = allpassL_[a].process(sumL);
                sumR = allpassR_[a].process(sumR);
            }
            sigL = sigL * (1.0f - reverbMix_ * 0.25f) + sumL * (reverbMix_ * 2.2f);
            sigR = sigR * (1.0f - reverbMix_ * 0.25f) + sumR * (reverbMix_ * 2.2f);
        }

        // Mid/Side width control: width=0 is mono-safe, 1 is transparent, >1 expands only the side.
        const float mid = 0.5f * (sigL + sigR);
        const float side = 0.5f * (sigL - sigR) * stereoWidth_;
        outLeft[i] = mid + side;
        outRight[i] = mid - side;
    }
    compReductionDb_ = (maxReductionDb > compReductionDb_)
        ? maxReductionDb
        : (compReductionDb_ * 0.86f + maxReductionDb * 0.14f);
}

} // namespace chune::dsp
