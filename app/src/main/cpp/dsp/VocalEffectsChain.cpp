#include "VocalEffectsChain.h"
#include <cmath>

namespace chune::dsp {

void VocalEffectsChain::prepare(float sampleRate) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;

    compAttack_ = calcOnePoleCoeff(8.0f, sampleRate_);
    compRelease_ = calcOnePoleCoeff(110.0f, sampleRate_);

    // Doubler buffer (~50 ms max delay)
    int32_t dCap = 1;
    while (dCap < static_cast<int32_t>(sampleRate_ * 0.055f)) {
        dCap <<= 1;
    }
    doublerBuf_.assign(static_cast<size_t>(dCap), 0.0f);
    doublerMask_ = dCap - 1;
    doublerWrite_ = 0;
    lfoPhase_ = 0.0f;
    lfoInc_ = 0.85f / sampleRate_; // 0.85 Hz smooth chorus modulation

    // Scale prime-ish reverb delay lengths from 44.1 kHz reference to native sampleRate_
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
    reverbPreHpf_.reset();
    compEnv_ = 0.0f;
    std::fill(doublerBuf_.begin(), doublerBuf_.end(), 0.0f);
    doublerWrite_ = 0;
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
    reverbMix_ = clampf(preset.reverbMix, 0.0f, 0.65f);
    reverbFeedback_ = clampf(0.55f + preset.reverbDecay * 0.36f, 0.50f, 0.91f);
    reverbDamp_ = 0.30f;
}

void VocalEffectsChain::setReverbMixOverride(float reverbMix01) {
    reverbMix_ = clampf(reverbMix01, 0.0f, 0.65f);
}

void VocalEffectsChain::processMonoToStereo(
    const float* monoIn,
    float* outLeft,
    float* outRight,
    int32_t numFrames) {

    if (!monoIn || !outLeft || !outRight || numFrames <= 0) return;

    const float compThreshold = 0.16f; // ~ -16 dBFS
    const float makeupGain = 1.0f + compAmount_ * 0.38f;
    const float baseDelayL = sampleRate_ * 0.014f; // 14 ms left doubler tap
    const float baseDelayR = sampleRate_ * 0.021f; // 21 ms right doubler tap
    const float modDepth = sampleRate_ * 0.0018f;  // +/- 1.8 ms gentle micro-detune

    for (int32_t i = 0; i < numFrames; ++i) {
        // 1. Tone EQ
        float v = warmthEq_.process(monoIn[i]);
        v = airEq_.process(v);

        // 2. Optical Vocal Compressor
        const float absV = std::fabs(v);
        const float coeff = (absV > compEnv_) ? compAttack_ : compRelease_;
        compEnv_ = coeff * compEnv_ + (1.0f - coeff) * absV;

        float compGain = 1.0f;
        if (compEnv_ > compThreshold && compAmount_ > 0.01f) {
            // Smooth 3.5:1 compression ratio scaled by compAmount_
            const float overRatio = compEnv_ / compThreshold;
            const float fullGain = std::pow(overRatio, -0.71f);
            compGain = 1.0f - compAmount_ * (1.0f - fullGain);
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

        // 4. Studio Stereo Plate Reverb
        if (reverbMix_ > 0.005f) {
            const float revIn = reverbPreHpf_.process(v) * 0.032f;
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

        outLeft[i] = sigL;
        outRight[i] = sigR;
    }
}

} // namespace chune::dsp
