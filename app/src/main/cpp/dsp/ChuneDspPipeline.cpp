#include "ChuneDspPipeline.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace chune::dsp {

namespace {
std::string deriveDryStemPath(const std::string& masterWavPath) {
    if (masterWavPath.size() > 4 && masterWavPath.substr(masterWavPath.size() - 4) == ".wav") {
        return masterWavPath.substr(0, masterWavPath.size() - 4) + ".dry.wav";
    }
    return masterWavPath + ".dry.wav";
}
} // namespace

ChuneDspPipeline::ChuneDspPipeline() {
    prepare(48000.0f, 2048);
}

void ChuneDspPipeline::prepare(float sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    maxBlockFrames_ = std::max(256, maxBlockFrames);

    micConditioner_.prepare(sampleRate_);
    spectralDenoiser_.prepare(sampleRate_);
    latencyCalibrator_.prepare(sampleRate_);
    pitchDetector_.prepare(sampleRate_, 65.0f, 1000.0f);

    // Control rate matches sub-block hop of 64 frames (~750 Hz @ 48 kHz)
    scaleQuantizer_.prepare(sampleRate_ / 64.0f);
    pitchCorrector_.prepare(sampleRate_);
    vocalFx_.prepare(sampleRate_, maxBlockFrames_);
    backingPlayer_.setEngineSampleRate(sampleRate_);
    overdubPlayer_.setEngineSampleRate(sampleRate_);
    overdubPlayer_.setVolume(0.85f);

    monoMicScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    tunedVocalScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    vocalLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    vocalRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    accompLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    accompRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    mixLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    mixRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    recLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    recRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);

    int32_t delayCap = 1;
    const int32_t neededDelayFrames = static_cast<int32_t>(sampleRate_ * 0.42f);
    while (delayCap < neededDelayFrames) {
        delayCap <<= 1;
    }
    beatSyncDelayL_.assign(static_cast<size_t>(delayCap), 0.0f);
    beatSyncDelayR_.assign(static_cast<size_t>(delayCap), 0.0f);
    beatSyncMask_ = delayCap - 1;
    beatSyncWritePos_ = 0;

    // v4.5 Sidechain Vocal Pocket Beat Ducking (14 ms fast vocal catch, 185 ms musical release)
    beatDuckAttackCoeff_ = calcOnePoleCoeff(14.0f, sampleRate_);
    beatDuckReleaseCoeff_ = calcOnePoleCoeff(185.0f, sampleRate_);
    beatDuckEnv_ = 0.0f;

    presetDirty_.store(true, std::memory_order_release);
    micProfileDirty_.store(true, std::memory_order_release);
    inputTrimDirty_.store(true, std::memory_order_release);
    a4Dirty_.store(true, std::memory_order_release);
    bpmDirty_.store(true, std::memory_order_release);
    noteMaskDirty_.store(true, std::memory_order_release);
    if (!autoKeyEnabled_.load(std::memory_order_acquire)) {
        keyScaleDirty_.store(true, std::memory_order_release);
    }
    applyPendingParameterUpdates();
}

void ChuneDspPipeline::reset() {
    micConditioner_.reset();
    spectralDenoiser_.reset();
    pitchDetector_.reset();
    scaleQuantizer_.reset();
    autoKeyDetector_.reset();
    pitchCorrector_.reset();
    vocalFx_.reset();
    std::fill(beatSyncDelayL_.begin(), beatSyncDelayL_.end(), 0.0f);
    std::fill(beatSyncDelayR_.begin(), beatSyncDelayR_.end(), 0.0f);
    beatSyncWritePos_ = 0;
    countInRemainingFrames_.store(0, std::memory_order_release);
    countInCurrentBeat_.store(0, std::memory_order_relaxed);
    metronomeFrameCounter_ = 0;
    metronomeClickPhase_ = 0.0f;
    refTonePhaseFund_ = 0.0f;
    refTonePhaseOct_ = 0.0f;
    refToneEnv_ = 0.0f;
    beatDuckEnv_ = 0.0f;
}

void ChuneDspPipeline::setPreset(PresetId presetId) {
    activePresetId_.store(static_cast<int32_t>(presetId), std::memory_order_release);
    // Reset custom slider overrides so the preset's signature character engages cleanly
    customRetuneMs_.store(-1.0f, std::memory_order_relaxed);
    customAmount_.store(-1.0f, std::memory_order_relaxed);
    customHumanize_.store(-1.0f, std::memory_order_relaxed);
    customFlexTune_.store(-1.0f, std::memory_order_relaxed);
    customNoteStabilizerMs_.store(-1.0f, std::memory_order_relaxed);
    customNoteTransitionMs_.store(-1.0f, std::memory_order_relaxed);
    customVibratoCents_.store(-1.0f, std::memory_order_relaxed);
    customTransposeSt_.store(0.0f, std::memory_order_relaxed);
    customFormantSt_.store(-99.0f, std::memory_order_relaxed);
    customReverb_.store(-1.0f, std::memory_order_relaxed);
    customHarmony_.store(-1.0f, std::memory_order_relaxed);
    customHarmonyVoicing_.store(0, std::memory_order_relaxed);
    customSubOctave_.store(-1.0f, std::memory_order_relaxed);
    customDoubler_.store(-1.0f, std::memory_order_relaxed);
    customDelay_.store(-1.0f, std::memory_order_relaxed);
    customDelaySubdiv_.store(0, std::memory_order_relaxed);
    customTubeDrive_.store(-1.0f, std::memory_order_relaxed);
    customStereoWidth_.store(-1.0f, std::memory_order_relaxed);
    customBreathControl_.store(-1.0f, std::memory_order_relaxed);
    presetDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setMicProfile(MicProfile profile) {
    pendingMicProfile_.store(static_cast<int32_t>(profile), std::memory_order_release);
    micProfileDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setDenoiserSuppressionAmount(float amount01) {
    // User amount is a 0..1 scale of the active mic profile's default suppression.
    customDenoiserSuppression_.store(clampf(amount01, 0.0f, 1.0f), std::memory_order_release);
}

void ChuneDspPipeline::setKeyAndScale(int32_t rootKey, ScaleType scale) {
    const int32_t normRoot = ((rootKey % 12) + 12) % 12;
    manualRootKey_.store(normRoot, std::memory_order_relaxed);
    manualScaleType_.store(static_cast<int32_t>(scale), std::memory_order_relaxed);
    customNoteMask_.store(0U, std::memory_order_relaxed); // Reset note bypasses when picking new key/scale
    uint16_t mask = 0U;
    for (int32_t pc = 0; pc < 12; ++pc) {
        if (ScaleQuantizer::isNoteInScale(pc, normRoot, scale)) {
            mask |= static_cast<uint16_t>(1U << pc);
        }
    }
    telEffectiveMask_.store(mask != 0U ? mask : 0x0FFFU, std::memory_order_relaxed);
    keyScaleDirty_.store(true, std::memory_order_release);
    noteMaskDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setRetuneSpeedMs(float retuneMs) {
    customRetuneMs_.store(clampf(retuneMs, 0.0f, 250.0f), std::memory_order_release);
}

void ChuneDspPipeline::setCorrectionAmount(float amount01) {
    customAmount_.store(clampf(amount01, 0.0f, 1.0f), std::memory_order_release);
}

void ChuneDspPipeline::setHumanize(float humanize01) {
    customHumanize_.store(clampf(humanize01, 0.0f, 1.0f), std::memory_order_release);
}

void ChuneDspPipeline::setFlexTune(float flex01) {
    customFlexTune_.store(clampf(flex01, 0.0f, 1.0f), std::memory_order_release);
}

void ChuneDspPipeline::setNoteStabilizerMs(float stabMs) {
    customNoteStabilizerMs_.store(clampf(stabMs, 0.0f, 140.0f), std::memory_order_release);
}

void ChuneDspPipeline::setNoteTransitionMs(float transitionMs) {
    customNoteTransitionMs_.store(clampf(transitionMs, 0.0f, 250.0f), std::memory_order_release);
}

void ChuneDspPipeline::setSustainedVibratoCents(float cents) {
    customVibratoCents_.store(clampf(cents, 0.0f, 35.0f), std::memory_order_release);
}

void ChuneDspPipeline::setTransposeSemitones(float semitones) {
    customTransposeSt_.store(clampf(semitones, -12.0f, 12.0f), std::memory_order_release);
}

void ChuneDspPipeline::setFormantSemitones(float semitones) {
    customFormantSt_.store(clampf(semitones, -6.0f, 6.0f), std::memory_order_release);
}

void ChuneDspPipeline::setReverbMix(float reverb01) {
    customReverb_.store(clampf(reverb01, 0.0f, 0.65f), std::memory_order_release);
}

void ChuneDspPipeline::setHarmonyMix(float harmony01) {
    customHarmony_.store(clampf(harmony01, 0.0f, 0.65f), std::memory_order_release);
}

void ChuneDspPipeline::setHarmonyVoicingMode(int32_t voicingOrdinal) {
    customHarmonyVoicing_.store(std::clamp(voicingOrdinal, 0, 3), std::memory_order_release);
}

void ChuneDspPipeline::setSubOctaveMix(float sub01) {
    customSubOctave_.store(clampf(sub01, 0.0f, 0.65f), std::memory_order_release);
}

void ChuneDspPipeline::setDoublerMix(float doubler01) {
    customDoubler_.store(clampf(doubler01, 0.0f, 0.70f), std::memory_order_release);
}

void ChuneDspPipeline::setDelayMix(float delay01) {
    customDelay_.store(clampf(delay01, 0.0f, 0.55f), std::memory_order_release);
}

void ChuneDspPipeline::setDelaySubdivision(int32_t subdivOrdinal) {
    customDelaySubdiv_.store(std::clamp(subdivOrdinal, 0, 4), std::memory_order_release);
}

void ChuneDspPipeline::setTubeDrive(float drive01) {
    customTubeDrive_.store(clampf(drive01, 0.0f, 1.0f), std::memory_order_relaxed);
}

void ChuneDspPipeline::setStereoWidth(float width01) {
    customStereoWidth_.store(clampf(width01, 0.0f, 1.5f), std::memory_order_relaxed);
}

void ChuneDspPipeline::setBreathControlStrength(float strength01) {
    customBreathControl_.store(clampf(strength01, 0.0f, 1.0f), std::memory_order_relaxed);
    micProDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setDeEsserStrength(float strength01) {
    customDeEsser_.store(clampf(strength01, 0.0f, 1.0f), std::memory_order_relaxed);
    micProDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setDeEsserCrossoverHz(float frequencyHz) {
    customDeEsserCrossoverHz_.store(clampf(frequencyHz, 3000.0f, 9000.0f), std::memory_order_relaxed);
    micProDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setPlosiveShieldStrength(float strength01) {
    customPlosive_.store(clampf(strength01, 0.0f, 1.0f), std::memory_order_relaxed);
    micProDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setNoiseGateThresholdDb(float thresholdDb) {
    customGateDb_.store(clampf(thresholdDb, -70.0f, -24.0f), std::memory_order_relaxed);
    micProDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::applyPendingParameterUpdates() {
    if (micProfileDirty_.exchange(false, std::memory_order_acq_rel)) {
        const auto profile = static_cast<MicProfile>(pendingMicProfile_.load(std::memory_order_acquire));
        micConditioner_.setMicProfile(profile);
        // Adapt Bark denoiser intensity to microphone noise characteristics:
        // Phone/Headset mics get clean ambient suppression; studio USB interfaces stay ultra-transparent
        denoiserProfileBaseAmount_ = (profile == MicProfile::ExternalUsbMic) ? 0.25f : 0.65f;
        spectralDenoiser_.setSuppressionAmount(denoiserProfileBaseAmount_);
        micProDirty_.store(true, std::memory_order_release);
    }

    const float customDenoiserSuppression = customDenoiserSuppression_.load(std::memory_order_acquire);
    if (customDenoiserSuppression >= 0.0f) {
        spectralDenoiser_.setSuppressionAmount(denoiserProfileBaseAmount_ * customDenoiserSuppression);
    }

    if (micProDirty_.exchange(false, std::memory_order_acq_rel)) {
        const float deEss = customDeEsser_.load(std::memory_order_relaxed);
        if (deEss >= 0.0f) micConditioner_.setDeEsserStrength(deEss);
        const float deEssCrossover = customDeEsserCrossoverHz_.load(std::memory_order_relaxed);
        if (deEssCrossover >= 0.0f) micConditioner_.setDeEsserCrossoverHz(deEssCrossover);
        const float plosive = customPlosive_.load(std::memory_order_relaxed);
        if (plosive >= 0.0f) micConditioner_.setPlosiveShieldStrength(plosive);
        const float breath = customBreathControl_.load(std::memory_order_relaxed);
        if (breath >= 0.0f) micConditioner_.setBreathControlStrength(breath);
        const float gateDb = customGateDb_.load(std::memory_order_relaxed);
        if (gateDb <= 0.0f) micConditioner_.setNoiseGateThresholdDb(gateDb);
    }

    if (inputTrimDirty_.exchange(false, std::memory_order_acq_rel)) {
        micConditioner_.setInputGainDb(inputTrimDb_.load(std::memory_order_relaxed));
    }

    if (a4Dirty_.exchange(false, std::memory_order_acq_rel)) {
        const float a4 = a4ReferenceHz_.load(std::memory_order_relaxed);
        scaleQuantizer_.setA4ReferenceHz(a4);
        autoKeyDetector_.setA4ReferenceHz(a4);
    }

    if (presetDirty_.exchange(false, std::memory_order_acq_rel)) {
        const auto presetId = static_cast<PresetId>(activePresetId_.load(std::memory_order_acquire));
        const auto preset = getBuiltInPreset(presetId);
        scaleQuantizer_.setRetuneSpeedMs(preset.retuneSpeedMs);
        scaleQuantizer_.setHumanize(preset.humanize);
        scaleQuantizer_.setCorrectionAmount(preset.correctionAmount);
        scaleQuantizer_.setFlexTune(0.0f);
        scaleQuantizer_.setNoteStabilizerMs(0.0f);
        scaleQuantizer_.setNoteTransitionMs(0.0f);
        scaleQuantizer_.setTransposeSemitones(0.0f);
        // Subtle natural delayed-onset vibrato on expressive melodic presets
        const float vibCents = (presetId == PresetId::RnBMelodic) ? 9.5f
                             : (presetId == PresetId::LushHarmony) ? 7.0f
                             : (presetId == PresetId::NaturalIndie) ? 6.0f : 0.0f;
        scaleQuantizer_.setSustainedVibratoCents(vibCents);
        pitchCorrector_.setFormantShiftSemitones(preset.formantSemitones);
        vocalFx_.applyPresetParameters(preset);
        vocalFx_.setHarmonyVoicingMode(HarmonyVoicingMode::Diatonic3rdAnd4th);
        vocalFx_.setDelayBpm(detectedBpm_.load(std::memory_order_relaxed));
    }

    if (bpmDirty_.exchange(false, std::memory_order_acq_rel)) {
        vocalFx_.setDelayBpm(detectedBpm_.load(std::memory_order_relaxed));
    }

    if (keyScaleDirty_.exchange(false, std::memory_order_acq_rel)) {
        scaleQuantizer_.setRootKey(manualRootKey_.load(std::memory_order_relaxed));
        scaleQuantizer_.setScaleType(
            static_cast<ScaleType>(manualScaleType_.load(std::memory_order_relaxed)));
    }

    if (noteMaskDirty_.exchange(false, std::memory_order_acq_rel)) {
        scaleQuantizer_.setCustomNoteMask(customNoteMask_.load(std::memory_order_acquire));
    }

    const float rMs = customRetuneMs_.load(std::memory_order_relaxed);
    if (rMs >= 0.0f) scaleQuantizer_.setRetuneSpeedMs(rMs);

    const float amt = customAmount_.load(std::memory_order_relaxed);
    if (amt >= 0.0f) scaleQuantizer_.setCorrectionAmount(amt);

    const float hum = customHumanize_.load(std::memory_order_relaxed);
    if (hum >= 0.0f) scaleQuantizer_.setHumanize(hum);

    const float flx = customFlexTune_.load(std::memory_order_relaxed);
    if (flx >= 0.0f) scaleQuantizer_.setFlexTune(flx);

    const float stb = customNoteStabilizerMs_.load(std::memory_order_relaxed);
    if (stb >= 0.0f) scaleQuantizer_.setNoteStabilizerMs(stb);

    const float trn = customNoteTransitionMs_.load(std::memory_order_relaxed);
    if (trn >= 0.0f) scaleQuantizer_.setNoteTransitionMs(trn);

    const float vib = customVibratoCents_.load(std::memory_order_relaxed);
    if (vib >= 0.0f) scaleQuantizer_.setSustainedVibratoCents(vib);

    scaleQuantizer_.setTransposeSemitones(customTransposeSt_.load(std::memory_order_relaxed));

    const float fSt = customFormantSt_.load(std::memory_order_relaxed);
    if (fSt > -50.0f) pitchCorrector_.setFormantShiftSemitones(fSt);

    const float rev = customReverb_.load(std::memory_order_relaxed);
    if (rev >= 0.0f) vocalFx_.setReverbMixOverride(rev);

    const float harm = customHarmony_.load(std::memory_order_relaxed);
    if (harm >= 0.0f) vocalFx_.setHarmonyMixOverride(harm);
    vocalFx_.setHarmonyVoicingMode(
        static_cast<HarmonyVoicingMode>(std::clamp(customHarmonyVoicing_.load(std::memory_order_relaxed), 0, 3)));

    const float sub = customSubOctave_.load(std::memory_order_relaxed);
    if (sub >= 0.0f) vocalFx_.setSubOctaveMixOverride(sub);

    const float dbl = customDoubler_.load(std::memory_order_relaxed);
    if (dbl >= 0.0f) vocalFx_.setDoublerMixOverride(dbl);

    const float dly = customDelay_.load(std::memory_order_relaxed);
    if (dly >= 0.0f) vocalFx_.setDelayMixOverride(dly);
    vocalFx_.setDelaySubdivision(
        static_cast<DelaySubdivision>(std::clamp(customDelaySubdiv_.load(std::memory_order_relaxed), 0, 4)));
    const float tubeDrive = customTubeDrive_.load(std::memory_order_relaxed);
    if (tubeDrive >= 0.0f) vocalFx_.setTubeDriveOverride(tubeDrive);
    const float stereoWidth = customStereoWidth_.load(std::memory_order_relaxed);
    if (stereoWidth >= 0.0f) vocalFx_.setStereoWidth(stereoWidth);
}

void ChuneDspPipeline::processFullDuplex(
    const float* micInput,
    int32_t inputChannels,
    int32_t numInputFrames,
    float* stereoOutputInterleaved,
    int32_t outputChannels,
    int32_t numOutputFrames) {

    if (!stereoOutputInterleaved || numOutputFrames <= 0 || outputChannels <= 0) {
        return;
    }

    // Handle 1.15-second Acoustic Chirp Loopback Latency Calibration mode cleanly
    // Supports arbitrary burst sizes (`numOutputFrames > maxBlockFrames_`) AND multi-channel USB
    // audio interfaces where an XLR mic is plugged into either Input 1 (`ch0`) or Input 2 (`ch1`)!
    if (latencyCalibrator_.isActive()) {
        int32_t calOffset = 0;
        while (calOffset < numOutputFrames) {
            const int32_t chunkOut = std::min(maxBlockFrames_, numOutputFrames - calOffset);
            const int32_t availIn = std::max(0, std::min(chunkOut, numInputFrames - calOffset));
            for (int32_t i = 0; i < availIn; ++i) {
                const int32_t globalIdx = calOffset + i;
                if (micInput && inputChannels > 0) {
                    if (inputChannels == 1) {
                        monoMicScratch_[i] = micInput[globalIdx];
                    } else {
                        const float ch0 = micInput[globalIdx * inputChannels];
                        const float ch1 = micInput[globalIdx * inputChannels + 1];
                        monoMicScratch_[i] = (std::fabs(ch0) > std::fabs(ch1) * 2.5f) ? ch0
                            : ((std::fabs(ch1) > std::fabs(ch0) * 2.5f) ? ch1 : 0.5f * (ch0 + ch1));
                    }
                } else {
                    monoMicScratch_[i] = 0.0f;
                }
            }
            latencyCalibrator_.processCallback(
                monoMicScratch_.data(),
                availIn,
                stereoOutputInterleaved + (calOffset * outputChannels),
                outputChannels,
                chunkOut);
            calOffset += chunkOut;
        }
        if (!latencyCalibrator_.isActive() && hasValidCalibrationResult()) {
            const float dspLookbackMs = denoiserEnabled_.load(std::memory_order_relaxed) ? 15.3f : 10.0f;
            manualLatencyOverrideMs_.store(
                latencyCalibrator_.getMeasuredLatencyMs() + dspLookbackMs,
                std::memory_order_release);
        }
        return;
    }

    applyPendingParameterUpdates();

    const bool muted = monitorMuted_.load(std::memory_order_acquire);
    const bool directMonitorVocalMute = vocalMonitorMuted_.load(std::memory_order_acquire);
    const bool bypass = bypassTune_.load(std::memory_order_acquire);
    const bool useAutoKey = autoKeyEnabled_.load(std::memory_order_acquire);
    const bool useDenoiser = denoiserEnabled_.load(std::memory_order_acquire);
    const float vocGain = vocalVolume_.load(std::memory_order_relaxed);

    spectralDenoiser_.setEnabled(useDenoiser && !muted);

    int32_t processedOffset = 0;
    float peakOut = 1e-6f;

    while (processedOffset < numOutputFrames) {
        const int32_t chunkFrames = std::min(maxBlockFrames_, numOutputFrames - processedOffset);

        // 1. Extract mono vocal from input buffer (handles mono Phone Mic or multi-channel USB Interface)
        for (int32_t i = 0; i < chunkFrames; ++i) {
            const int32_t globalIdx = processedOffset + i;
            if (!muted && micInput && globalIdx < numInputFrames && inputChannels > 0) {
                if (inputChannels == 1) {
                    monoMicScratch_[i] = micInput[globalIdx];
                } else {
                    const float ch0 = micInput[globalIdx * inputChannels];
                    const float ch1 = micInput[globalIdx * inputChannels + 1];
                    monoMicScratch_[i] = (std::fabs(ch0) > std::fabs(ch1) * 2.5f) ? ch0
                        : ((std::fabs(ch1) > std::fabs(ch0) * 2.5f) ? ch1 : 0.5f * (ch0 + ch1));
                }
            } else {
                monoMicScratch_[i] = 0.0f;
            }
        }

        // 2. Universal Phone Mic / USB Mic Conditioning + Split-Band Dynamic De-Esser
        micConditioner_.process(monoMicScratch_.data(), chunkFrames, telVoiced_.load(std::memory_order_relaxed));

        // 2b. Singing-Safe 24-Bark Spectral Denoiser (freezes noise floor during voiced singing)
        spectralDenoiser_.process(
            monoMicScratch_.data(),
            chunkFrames,
            telVoiced_.load(std::memory_order_relaxed));

        // (Conditioned dry vocal stem is pushed sample-accurately in step 6 using `firstRecSampleIdx` & `recValidCount`!)

        // 3. Process in tight 64-sample sub-blocks (~1.33 ms @ 48 kHz) for smooth pitch trajectories
        constexpr int32_t kSubBlock = 64;
        int32_t subPos = 0;
        PitchEstimate lastEst{};
        QuantizedPitchResult lastQuant{};

        while (subPos < chunkFrames) {
            const int32_t subLen = std::min(kSubBlock, chunkFrames - subPos);
            float* subIn = monoMicScratch_.data() + subPos;
            float* subOut = tunedVocalScratch_.data() + subPos;

            lastEst = pitchDetector_.processBlock(subIn, subLen);

            if (useAutoKey && lastEst.voiced) {
                autoKeyDetector_.feedPitch(lastEst.frequencyHz, lastEst.confidence, 1.0f);
                const auto detected = autoKeyDetector_.getDetectedKey();
                if (detected.locked) {
                    scaleQuantizer_.setRootKey(detected.rootKey);
                    scaleQuantizer_.setScaleType(detected.scale);
                }
                telAutoKeyLocked_.store(detected.locked, std::memory_order_relaxed);
            } else if (!useAutoKey) {
                telAutoKeyLocked_.store(false, std::memory_order_relaxed);
            }

            lastQuant = scaleQuantizer_.update(lastEst.frequencyHz, lastEst.voiced, lastEst.confidence);

            const float effectiveRatio = bypass ? 1.0f : lastQuant.pitchRatio;
            const float periodSamples = (lastEst.frequencyHz > 40.0f)
                ? (sampleRate_ / lastEst.frequencyHz)
                : (sampleRate_ / 180.0f);

            pitchCorrector_.setWetMix(bypass ? 0.0f : 1.0f);
            pitchCorrector_.processBlock(
                subIn,
                subOut,
                subLen,
                effectiveRatio,
                periodSamples,
                lastEst.voiced && !bypass);

            subPos += subLen;
        }

        // 4. Studio Vocal Effects Chain (EQ -> Comp -> Scale-Locked Harmonies -> Ducked Ping-Pong Delay -> Reverb)
        vocalFx_.processMonoToStereo(
            tunedVocalScratch_.data(),
            vocalLeftScratch_.data(),
            vocalRightScratch_.data(),
            chunkFrames,
            lastQuant.targetMidi > 20.0f ? lastQuant.targetMidi : 60.0f,
            scaleQuantizer_.getRootKey(),
            scaleQuantizer_.getScaleType(),
            lastEst.voiced && !bypass,
            scaleQuantizer_.getCustomNoteMask(),
            scaleQuantizer_.getA4ReferenceHz());

        // 5. Render Accompaniment (Overdub + Instrumental Beat), Live Zero-Delay Monitor Mix,
        //    BPM Count-In Click, and Latency-Compensated Beat-Synced Stereo Recording Mix!
        std::fill(accompLeftScratch_.begin(), accompLeftScratch_.begin() + chunkFrames, 0.0f);
        std::fill(accompRightScratch_.begin(), accompRightScratch_.begin() + chunkFrames, 0.0f);

        int32_t countRem = countInRemainingFrames_.load(std::memory_order_acquire);
        const int32_t countTotal = countInTotalFrames_.load(std::memory_order_relaxed);
        const int32_t framesPerBeat = std::max(1000, countInFramesPerBeat_.load(std::memory_order_relaxed));
        const int32_t totalBeats = std::max(1, countInTotalBeats_.load(std::memory_order_relaxed));

        if (countRem <= 0) {
            overdubPlayer_.mixIntoStereo(accompLeftScratch_.data(), accompRightScratch_.data(), chunkFrames);
            bool didWrap = false;
            backingPlayer_.mixIntoStereo(accompLeftScratch_.data(), accompRightScratch_.data(), chunkFrames, &didWrap);
            if (didWrap && overdubPlayer_.hasTrack()) {
                syncOverdubPlayheadToBacking();
                if (backingPlayer_.isPlaying()) {
                    overdubPlayer_.setPlaying(true);
                }
            }
        }

        const float effLatencyMs = clampf(getEffectiveRoundTripLatencyMs(), 0.0f, 350.0f);
        const int32_t delayFrames = std::min(
            beatSyncMask_ - 2,
            std::max(0, static_cast<int32_t>(std::round((effLatencyMs * 0.001f) * sampleRate_))));

        int32_t recValidCount = 0;
        int32_t firstRecSampleIdx = -1;

        const bool metroOn = metronomeEnabled_.load(std::memory_order_acquire);
        const bool refToneOn = referenceToneEnabled_.load(std::memory_order_acquire);
        const float liveBpm = clampf(detectedBpm_.load(std::memory_order_relaxed), 65.0f, 190.0f);
        const int32_t metroFramesPerBeat = std::max(
            4000, static_cast<int32_t>(std::round((60.0f / liveBpm) * sampleRate_)));
        const int32_t metroBarFrames = metroFramesPerBeat * 4;
        const float refRootMidi = 60.0f + static_cast<float>(scaleQuantizer_.getRootKey());
        const float refFundHz = midiToHz(refRootMidi, scaleQuantizer_.getA4ReferenceHz());
        const float refEnvCoeff = calcOnePoleCoeff(18.0f, sampleRate_);
        const float beatDuckAmt = clampf(beatDuckingAmount_.load(std::memory_order_acquire), 0.0f, 1.0f);
        float minBeatDuckGain = 1.0f;

        for (int32_t i = 0; i < chunkFrames; ++i) {
            const float vocL = vocalLeftScratch_[i] * vocGain;
            const float vocR = vocalRightScratch_[i] * vocGain;
            const bool isCountingThisFrame = (countRem > 0);

            float clickSample = 0.0f;
            if (isCountingThisFrame) {
                const int32_t elapsed = countTotal - countRem;
                const int32_t beatIdx = std::min(totalBeats - 1, elapsed / framesPerBeat);
                const int32_t posInBeat = elapsed % framesPerBeat;
                countInCurrentBeat_.store(beatIdx + 1, std::memory_order_relaxed);

                // Synthesize crisp 28 ms studio woodblock/sine click (1320 Hz Beat 1 accent, 880 Hz Beats 2..N)
                const int32_t clickDur = static_cast<int32_t>(sampleRate_ * 0.028f);
                if (posInBeat == 0) {
                    countInClickPhase_ = 0.0f;
                }
                if (posInBeat < clickDur) {
                    const float freq = (beatIdx == 0) ? 1320.0f : 880.0f;
                    const float env = std::exp(-5.5f * static_cast<float>(posInBeat) / static_cast<float>(clickDur));
                    clickSample = 0.38f * env * std::sin(kTwoPi * countInClickPhase_);
                    countInClickPhase_ += freq / sampleRate_;
                    if (countInClickPhase_ >= 1.0f) countInClickPhase_ -= 1.0f;
                }

                countRem--;
                if (countRem == 0) {
                    countInCurrentBeat_.store(0, std::memory_order_relaxed);
                    metronomeFrameCounter_ = 0;
                    metronomeClickPhase_ = 0.0f;
                    if (countInSyncRestartBeat_.load(std::memory_order_relaxed)) {
                        if (backingPlayer_.hasTrack()) {
                            backingPlayer_.seekNormalized(0.0f);
                            backingPlayer_.setPlaying(true);
                        }
                        if (overdubPlayer_.hasTrack()) {
                            syncOverdubPlayheadToBacking();
                            overdubPlayer_.setPlaying(true);
                        }
                    } else if (overdubPlayer_.hasTrack()) {
                        syncOverdubPlayheadToBacking();
                        overdubPlayer_.setPlaying(true);
                    }
                    lastRecordingBackingStartFrame_.store(
                        backingPlayer_.getPlayheadFrames(), std::memory_order_release);

                    // Immediately mix remaining sub-block accompaniment from exact downbeat sample!
                    const int32_t remAfterCountIn = chunkFrames - (i + 1);
                    if (remAfterCountIn > 0) {
                        overdubPlayer_.mixIntoStereo(
                            accompLeftScratch_.data() + (i + 1),
                            accompRightScratch_.data() + (i + 1),
                            remAfterCountIn);
                        bool didWrapAfterCountIn = false;
                        backingPlayer_.mixIntoStereo(
                            accompLeftScratch_.data() + (i + 1),
                            accompRightScratch_.data() + (i + 1),
                            remAfterCountIn,
                            &didWrapAfterCountIn);
                        if (didWrapAfterCountIn && overdubPlayer_.hasTrack()) {
                            syncOverdubPlayheadToBacking();
                            if (backingPlayer_.isPlaying()) {
                                overdubPlayer_.setPlaying(true);
                            }
                        }
                    }
                }
            } else if (metroOn) {
                // v4.3 Continuous Studio BPM Metronome Click (Headphone Ear-Monitor ONLY — zero bleed in recorded WAV!)
                if (metronomeFrameCounter_ >= metroBarFrames) {
                    metronomeFrameCounter_ %= metroBarFrames;
                }
                const int32_t mBeatIdx = metronomeFrameCounter_ / metroFramesPerBeat;
                const int32_t mPosInBeat = metronomeFrameCounter_ % metroFramesPerBeat;
                const int32_t clickDur = static_cast<int32_t>(sampleRate_ * 0.024f);
                if (mPosInBeat == 0) {
                    metronomeClickPhase_ = 0.0f;
                }
                if (mPosInBeat < clickDur) {
                    const float freq = (mBeatIdx == 0) ? 1320.0f : 880.0f;
                    const float env = std::exp(-6.0f * static_cast<float>(mPosInBeat) / static_cast<float>(clickDur));
                    clickSample = 0.30f * env * std::sin(kTwoPi * metronomeClickPhase_);
                    metronomeClickPhase_ += freq / sampleRate_;
                    if (metronomeClickPhase_ >= 1.0f) metronomeClickPhase_ -= 1.0f;
                }
                metronomeFrameCounter_++;
            } else {
                metronomeFrameCounter_ = 0;
            }

            // v4.3 Smooth Root-Key Reference Tone Pad (Warm Fundamental + Soft Octave Overtones — Headphone Monitor ONLY!)
            float refToneSample = 0.0f;
            const float targetRefEnv = refToneOn ? 1.0f : 0.0f;
            refToneEnv_ = refEnvCoeff * refToneEnv_ + (1.0f - refEnvCoeff) * targetRefEnv;
            if (refToneEnv_ > 1e-4f) {
                const float sFund = std::sin(kTwoPi * refTonePhaseFund_);
                const float sOct  = std::sin(kTwoPi * refTonePhaseOct_);
                refToneSample = refToneEnv_ * (0.16f * sFund + 0.05f * sOct);
                refTonePhaseFund_ += refFundHz / sampleRate_;
                if (refTonePhaseFund_ >= 1.0f) refTonePhaseFund_ -= 1.0f;
                refTonePhaseOct_ += (refFundHz * 2.0f) / sampleRate_;
                if (refTonePhaseOct_ >= 1.0f) refTonePhaseOct_ -= 1.0f;
            }

            const float accL = accompLeftScratch_[i];
            const float accR = accompRightScratch_[i];

            // Push live accompaniment into Beat-Sync Delay Line & read delayed tap for recorded master .wav
            beatSyncDelayL_[beatSyncWritePos_ & beatSyncMask_] = accL;
            beatSyncDelayR_[beatSyncWritePos_ & beatSyncMask_] = accR;
            const int32_t delayedIdx = (beatSyncWritePos_ - delayFrames) & beatSyncMask_;
            const float delayedAccL = beatSyncDelayL_[delayedIdx];
            const float delayedAccR = beatSyncDelayR_[delayedIdx];
            beatSyncWritePos_++;

            // v4.5 Sidechain Vocal Pocket Beat Ducking:
            // Smoothly carves up to -4.5 dB out of the instrumental beat when the lead vocal is active
            // (both in live ear monitoring AND at the latency-compensated master recording point!),
            // blooming back cleanly over 185 ms between vocal phrases!
            float beatDuckGain = 1.0f;
            const float vocAbs = 0.5f * (std::fabs(vocL) + std::fabs(vocR));
            beatDuckEnv_ = (vocAbs > beatDuckEnv_)
                ? (beatDuckAttackCoeff_ * beatDuckEnv_ + (1.0f - beatDuckAttackCoeff_) * vocAbs)
                : (beatDuckReleaseCoeff_ * beatDuckEnv_ + (1.0f - beatDuckReleaseCoeff_) * vocAbs);
            if (beatDuckAmt > 0.005f && beatDuckEnv_ > 0.025f) {
                const float drive = clampf((beatDuckEnv_ - 0.025f) / 0.24f, 0.0f, 1.0f);
                // Up to 0.5956x (-4.5 dB) smooth sidechain pocket at 100% ducking
                beatDuckGain = 1.0f - (0.4044f * beatDuckAmt * drive);
            }
            minBeatDuckGain = std::min(minBeatDuckGain, beatDuckGain);

            const float duckedAccL = accL * beatDuckGain;
            const float duckedAccR = accR * beatDuckGain;
            const float duckedDelayedAccL = delayedAccL * beatDuckGain;
            const float duckedDelayedAccR = delayedAccR * beatDuckGain;

            // Live Headphone Monitor Mix:
            // In Hardware Direct Monitor mode (`directMonitorVocalMute`), omit software vocal loop from
            // headphones while keeping Beat + Overdub + Count-In/Metronome Click + Ref Tone + Pitch + Recording 100% live!
            const float earVocL = directMonitorVocalMute ? 0.0f : vocL;
            const float earVocR = directMonitorVocalMute ? 0.0f : vocR;
            const float liveMonL = softClip(earVocL + duckedAccL + clickSample + refToneSample, 0.966f);
            const float liveMonR = softClip(earVocR + duckedAccR + clickSample + refToneSample, 0.966f);
            mixLeftScratch_[i] = liveMonL;
            mixRightScratch_[i] = liveMonR;

            // Recorded Stereo Master Mix & Dry Stem: start on the EXACT same frame (`!isCountingThisFrame`)!
            if (!isCountingThisFrame) {
                if (firstRecSampleIdx < 0) firstRecSampleIdx = i;
                recLeftScratch_[recValidCount]  = softClip(vocL + duckedDelayedAccL, 0.966f);
                recRightScratch_[recValidCount] = softClip(vocR + duckedDelayedAccR, 0.966f);
                recValidCount++;
            }

            peakOut = std::max(peakOut, std::max(std::fabs(vocL + duckedAccL), std::fabs(vocR + duckedAccR)));

            const int32_t outFrameIdx = (processedOffset + i) * outputChannels;
            if (muted) {
                for (int32_t c = 0; c < outputChannels; ++c) {
                    stereoOutputInterleaved[outFrameIdx + c] = 0.0f;
                }
            } else if (outputChannels == 1) {
                stereoOutputInterleaved[outFrameIdx] = 0.5f * (liveMonL + liveMonR);
            } else {
                stereoOutputInterleaved[outFrameIdx] = liveMonL;
                stereoOutputInterleaved[outFrameIdx + 1] = liveMonR;
                for (int32_t c = 2; c < outputChannels; ++c) {
                    stereoOutputInterleaved[outFrameIdx + c] = 0.0f;
                }
            }
        }
        countInRemainingFrames_.store(countRem, std::memory_order_release);

        // 6. Push identical-length beat-synced stereo master mix AND dry stem slice to lock-free WAV recorders!
        if (!muted && recValidCount > 0) {
            if (recorder_.isRecording()) {
                recorder_.pushStereoFrames(recLeftScratch_.data(), recRightScratch_.data(), recValidCount);
            }
            if (firstRecSampleIdx >= 0 && dryStemRecorder_.isRecording()) {
                dryStemRecorder_.pushMonoFrames(monoMicScratch_.data() + firstRecSampleIdx, recValidCount);
            }
        }

        // Update UI telemetry atomics
        telDetectedHz_.store(lastEst.frequencyHz, std::memory_order_relaxed);
        telConfidence_.store(lastEst.confidence, std::memory_order_relaxed);
        telVoiced_.store(lastEst.voiced, std::memory_order_relaxed);
        if (lastEst.voiced) {
            telTargetMidi_.store(lastQuant.targetMidi, std::memory_order_relaxed);
            telSmoothedTargetMidi_.store(lastQuant.smoothedTargetMidi, std::memory_order_relaxed);
            telCentsError_.store(lastQuant.centsError, std::memory_order_relaxed);
            telNoteClass_.store(lastQuant.targetNoteClass, std::memory_order_relaxed);
            telOctave_.store(lastQuant.targetOctave, std::memory_order_relaxed);
        }
        telActiveRoot_.store(scaleQuantizer_.getRootKey(), std::memory_order_relaxed);
        telActiveScale_.store(static_cast<int32_t>(scaleQuantizer_.getScaleType()), std::memory_order_relaxed);
        telEffectiveMask_.store(scaleQuantizer_.getEffectivePitchClassMask(), std::memory_order_relaxed);
        telBeatDuckDb_.store(std::max(0.0f, -linearToDb(minBeatDuckGain)), std::memory_order_relaxed);

        processedOffset += chunkFrames;
    }

    telInputDb_.store(micConditioner_.getInputRmsDb(), std::memory_order_relaxed);
    telOutputDb_.store(linearToDb(peakOut), std::memory_order_relaxed);
    telAutoGainDb_.store(micConditioner_.getCurrentAutoGainDb(), std::memory_order_relaxed);
    telDeEsserDb_.store(micConditioner_.getDeEsserReductionDb(), std::memory_order_relaxed);
    telPlosiveDb_.store(micConditioner_.getPlosiveReductionDb(), std::memory_order_relaxed);
    telBreathReductionDb_.store(micConditioner_.getBreathReductionDb(), std::memory_order_relaxed);
    telCompReductionDb_.store(vocalFx_.getCompressorReductionDb(), std::memory_order_relaxed);
}

AutoKeyDetector::DetectedKey ChuneDspPipeline::loadInstrumentalTrack(
    const float* interleavedPcm,
    int32_t numFrames,
    int32_t channels,
    int32_t trackSampleRate,
    bool autoApplyDetectedKey) {

    backingPlayer_.loadTrack(interleavedPcm, numFrames, channels, trackSampleRate);

    const float bpm = AutoKeyDetector::detectBpmOffline(
        interleavedPcm, numFrames, channels, static_cast<float>(trackSampleRate));
    detectedBpm_.store(bpm, std::memory_order_relaxed);
    bpmDirty_.store(true, std::memory_order_release);

    AutoKeyDetector offlineAnalyzer;
    offlineAnalyzer.setA4ReferenceHz(a4ReferenceHz_.load(std::memory_order_relaxed));
    const auto key = offlineAnalyzer.analyzeBufferOffline(
        interleavedPcm, numFrames, channels, static_cast<float>(trackSampleRate));

    if (autoApplyDetectedKey && key.locked) {
        autoKeyEnabled_.store(false, std::memory_order_release);
        setKeyAndScale(key.rootKey, key.scale);
        telAutoKeyLocked_.store(true, std::memory_order_relaxed);
    }
    return key;
}

void ChuneDspPipeline::clearInstrumentalTrack() {
    backingPlayer_.clearTrack();
}

void ChuneDspPipeline::syncOverdubPlayheadToBacking() {
    if (!overdubPlayer_.hasTrack()) return;
    if (!backingPlayer_.hasTrack()) {
        overdubPlayer_.seekToSignedFrame(0);
        return;
    }
    const auto backSnap = backingPlayer_.getTrackSnapshot();
    const double backSr = (backSnap && backSnap->sampleRate > 0) ? static_cast<double>(backSnap->sampleRate) : 48000.0;
    const double ovdSr = static_cast<double>(std::max(8000, overdubSampleRate_.load(std::memory_order_relaxed)));
    const double relSec = (backingPlayer_.getPlayheadFrames() - overdubBackingStartFrame_.load(std::memory_order_relaxed)) / backSr;
    // Signed frame seek: when relSec < 0 (e.g. song starts at 0:00 while chorus overdub starts at 0:30),
    // overdubPlayer_ holds negative pre-roll frames silently and enters sample-accurately at 0:30!
    overdubPlayer_.seekToSignedFrame(static_cast<int64_t>(std::llround(relSec * ovdSr)));
}

void ChuneDspPipeline::setInstrumentalPlaying(bool playing) {
    backingPlayer_.setPlaying(playing);
    if (overdubPlayer_.hasTrack()) {
        if (playing) {
            syncOverdubPlayheadToBacking();
        }
        overdubPlayer_.setPlaying(playing);
    }
}

void ChuneDspPipeline::seekInstrumentalNormalized(float pos01) {
    backingPlayer_.seekNormalized(pos01);
    syncOverdubPlayheadToBacking();
}

void ChuneDspPipeline::setInstrumentalVolume(float gain01) {
    backingPlayer_.setVolume(gain01);
}

bool ChuneDspPipeline::loadOverdubReferenceWav(const std::string& wavPath, double backingStartFrame) {
    std::vector<float> samples;
    int32_t sr = 0;
    int32_t ch = 0;
    if (!WavRecorder::readMonoOrStereoWav(wavPath, samples, sr, ch)) {
        return false;
    }
    const int32_t frames = static_cast<int32_t>(samples.size()) / std::max(ch, 1);
    overdubSampleRate_.store(sr, std::memory_order_relaxed);
    overdubBackingStartFrame_.store(std::max(0.0, backingStartFrame), std::memory_order_relaxed);
    overdubPlayer_.loadTrack(samples.data(), frames, ch, sr);
    syncOverdubPlayheadToBacking();
    return true;
}

void ChuneDspPipeline::clearOverdubReference() {
    overdubPlayer_.clearTrack();
}

bool ChuneDspPipeline::startRecordingTake(
    const std::string& filePath,
    bool syncRestartInstrumental,
    int32_t countInBeats) {

    std::fill(beatSyncDelayL_.begin(), beatSyncDelayL_.end(), 0.0f);
    std::fill(beatSyncDelayR_.begin(), beatSyncDelayR_.end(), 0.0f);
    beatSyncWritePos_ = 0;

    if (countInBeats > 0) {
        // Pause backing & overdub during count-in; audio thread starts them sample-accurately on Beat 1!
        if (syncRestartInstrumental && backingPlayer_.hasTrack()) {
            backingPlayer_.setPlaying(false);
            backingPlayer_.seekNormalized(0.0f);
        }
        if (overdubPlayer_.hasTrack()) {
            overdubPlayer_.setPlaying(false);
            syncOverdubPlayheadToBacking();
        }
        const float bpm = clampf(detectedBpm_.load(std::memory_order_relaxed), 65.0f, 190.0f);
        const int32_t fpb = std::max(4000, static_cast<int32_t>(std::round((60.0f / bpm) * sampleRate_)));
        const int32_t total = fpb * countInBeats;
        countInFramesPerBeat_.store(fpb, std::memory_order_relaxed);
        countInTotalBeats_.store(countInBeats, std::memory_order_relaxed);
        countInTotalFrames_.store(total, std::memory_order_relaxed);
        countInSyncRestartBeat_.store(syncRestartInstrumental, std::memory_order_relaxed);
        countInCurrentBeat_.store(1, std::memory_order_relaxed);
        countInRemainingFrames_.store(total, std::memory_order_release);
    } else {
        countInRemainingFrames_.store(0, std::memory_order_release);
        countInCurrentBeat_.store(0, std::memory_order_relaxed);
        if (syncRestartInstrumental) {
            if (backingPlayer_.hasTrack()) {
                backingPlayer_.seekNormalized(0.0f);
                backingPlayer_.setPlaying(true);
            }
            if (overdubPlayer_.hasTrack()) {
                syncOverdubPlayheadToBacking();
                overdubPlayer_.setPlaying(true);
            }
        } else if (overdubPlayer_.hasTrack()) {
            syncOverdubPlayheadToBacking();
            overdubPlayer_.setPlaying(true);
        }
        lastRecordingBackingStartFrame_.store(backingPlayer_.getPlayheadFrames(), std::memory_order_release);
    }

    const std::string dryStemPath = deriveDryStemPath(filePath);
    dryStemRecorder_.startRecording(dryStemPath, static_cast<int32_t>(sampleRate_), 1);
    return recorder_.startRecording(filePath, static_cast<int32_t>(sampleRate_), 2);
}

void ChuneDspPipeline::stopRecordingTake() {
    countInRemainingFrames_.store(0, std::memory_order_release);
    countInCurrentBeat_.store(0, std::memory_order_relaxed);
    recorder_.stopRecording();
    dryStemRecorder_.stopRecording();
    if (overdubPlayer_.hasTrack()) {
        overdubPlayer_.setPlaying(false);
    }
}

bool ChuneDspPipeline::renderNonDestructiveTake(
    const std::string& dryStemWavPath,
    const std::string& outputWavPath,
    const NonDestructiveRemixParams& params) {

    std::vector<float> dryVocal;
    int32_t sr = 0;
    int32_t ch = 0;
    if (!WavRecorder::readMonoOrStereoWav(dryStemWavPath, dryVocal, sr, ch)) {
        return false;
    }

    // Ensure mono vector
    const int32_t totalFrames = static_cast<int32_t>(dryVocal.size()) / std::max(ch, 1);
    if (totalFrames <= 0) return false;

    std::vector<float> monoDry(static_cast<size_t>(totalFrames), 0.0f);
    if (ch == 1) {
        monoDry = std::move(dryVocal);
    } else {
        for (int32_t i = 0; i < totalFrames; ++i) {
            monoDry[i] = 0.5f * (dryVocal[i * ch] + dryVocal[i * ch + 1]);
        }
    }

    // Apply round-trip latency compensation shift when aligning against an un-delayed beat
    // (`includeBackingTrack == true` or `latencyShiftMode == 1` for live Overdub stem playback).
    // When exporting pure DAW vocal stems (`latencyShiftMode == 0`, or `latencyShiftMode == -1` with
    // `includeBackingTrack == false`), preserve 1:1 sample alignment with `01_Dry_Vocal.wav` and `03_Master_Mix.wav`!
    const bool shouldShiftVocal = (params.latencyShiftMode < 0)
        ? params.includeBackingTrack
        : (params.latencyShiftMode > 0);
    const int32_t latencyFrames = shouldShiftVocal
        ? std::max(0, static_cast<int32_t>(
            std::round((params.latencyCompensationMs * 0.001f) * static_cast<float>(sr))))
        : 0;
    if (latencyFrames > 0 && latencyFrames < totalFrames / 2) {
        std::memmove(
            monoDry.data(),
            monoDry.data() + latencyFrames,
            static_cast<size_t>(totalFrames - latencyFrames) * sizeof(float));
        std::fill(monoDry.begin() + (totalFrames - latencyFrames), monoDry.end(), 0.0f);
    }

    // Instantiate isolated offline studio DSP instances (never disturbs live real-time engine!)
    const float fs = static_cast<float>(sr);
    BarkSpectralDenoiser offlineDenoiser;
    YinPitchDetector offlineDetector;
    ScaleQuantizer offlineQuantizer;
    PitchCorrectorPsola offlinePsola;
    VocalEffectsChain offlineFx;

    offlineDenoiser.prepare(fs);
    offlineDenoiser.setSuppressionAmount(params.denoiserSuppressionAmount);
    offlineDenoiser.setEnabled(params.enableDenoiser);
    offlineDetector.prepare(fs, 65.0f, 1000.0f);
    offlineQuantizer.prepare(fs / 64.0f);
    offlinePsola.prepare(fs);
    offlineFx.prepare(fs);
    offlineFx.setTubeDriveOverride(params.tubeDrive);
    offlineFx.setStereoWidth(params.stereoWidth);

    const VocalPreset preset = getBuiltInPreset(params.presetId);
    offlineQuantizer.setA4ReferenceHz(params.a4ReferenceHz);
    offlineQuantizer.setRootKey(params.rootKey);
    offlineQuantizer.setScaleType(params.scaleType);
    offlineQuantizer.setCustomNoteMask(static_cast<uint16_t>(params.customNoteMask & 0x0FFFU));
    offlineQuantizer.setRetuneSpeedMs(params.retuneSpeedMs >= 0.0f ? params.retuneSpeedMs : preset.retuneSpeedMs);
    offlineQuantizer.setHumanize(params.humanize >= 0.0f ? params.humanize : preset.humanize);
    offlineQuantizer.setCorrectionAmount(preset.correctionAmount);
    if (params.flexTune >= 0.0f) offlineQuantizer.setFlexTune(params.flexTune);
    if (params.noteStabilizerMs >= 0.0f) offlineQuantizer.setNoteStabilizerMs(params.noteStabilizerMs);
    if (params.noteTransitionMs >= 0.0f) offlineQuantizer.setNoteTransitionMs(params.noteTransitionMs);
    offlineQuantizer.setTransposeSemitones(params.transposeSemitones);
    const float defaultVibCents = (params.presetId == PresetId::RnBMelodic) ? 9.5f
                                : (params.presetId == PresetId::LushHarmony) ? 7.0f
                                : (params.presetId == PresetId::NaturalIndie) ? 6.0f : 0.0f;
    offlineQuantizer.setSustainedVibratoCents(
        params.vibratoDepthCents >= 0.0f ? params.vibratoDepthCents : defaultVibCents);

    offlinePsola.setFormantShiftSemitones(
        params.formantSemitones > -50.0f ? params.formantSemitones : preset.formantSemitones);

    offlineFx.applyPresetParameters(preset);
    offlineFx.setDelayBpm(params.bpm);
    if (params.reverbMix >= 0.0f) offlineFx.setReverbMixOverride(params.reverbMix);
    if (params.harmonyMix >= 0.0f) offlineFx.setHarmonyMixOverride(params.harmonyMix);
    offlineFx.setHarmonyVoicingMode(
        static_cast<HarmonyVoicingMode>(std::clamp(params.harmonyVoicingMode, 0, 3)));
    if (params.subOctaveMix >= 0.0f) offlineFx.setSubOctaveMixOverride(params.subOctaveMix);
    if (params.doublerMix >= 0.0f) offlineFx.setDoublerMixOverride(params.doublerMix);
    if (params.delayMix >= 0.0f) offlineFx.setDelayMixOverride(params.delayMix);
    offlineFx.setDelaySubdivision(
        static_cast<DelaySubdivision>(std::clamp(params.delaySubdivision, 0, 4)));

    // Prepare optional backing track snapshot synchronized to start frame (including loop & A-B section loop!)
    BackingTrackPlayer offlineBacking;
    if (params.includeBackingTrack) {
        auto snap = backingPlayer_.getTrackSnapshot();
        if (snap && snap->numFrames > 1) {
            offlineBacking.setEngineSampleRate(fs);
            offlineBacking.loadTrack(snap->interleavedStereo.data(), snap->numFrames, 2, snap->sampleRate);
            offlineBacking.setLooping(backingPlayer_.isLooping());
            if (backingPlayer_.hasLoopRegion()) {
                offlineBacking.setLoopRegionNormalized(
                    backingPlayer_.getLoopStartNormalized(),
                    backingPlayer_.getLoopEndNormalized());
            }
            offlineBacking.seekToFrame(static_cast<int64_t>(params.backingStartFrame));
            offlineBacking.setVolume(params.backingVolume);
            offlineBacking.setPitchSemitones(params.backingPitchSemitones);
            offlineBacking.setPlaying(true);
        }
    }

    std::vector<float> outInterleaved(static_cast<size_t>(totalFrames) * 2U, 0.0f);
    constexpr int32_t kChunk = 512;
    std::vector<float> tunedChunk(kChunk, 0.0f);
    std::vector<float> leftChunk(kChunk, 0.0f);
    std::vector<float> rightChunk(kChunk, 0.0f);
    std::vector<float> backLeftChunk(kChunk, 0.0f);
    std::vector<float> backRightChunk(kChunk, 0.0f);

    const float offBeatDuckAmt = clampf(params.beatDuckingAmount, 0.0f, 1.0f);
    const float offDuckAtk = calcOnePoleCoeff(14.0f, fs);
    const float offDuckRel = calcOnePoleCoeff(185.0f, fs);
    float offBeatDuckEnv = 0.0f;

    int32_t offset = 0;
    bool prevOfflineVoiced = false;
    while (offset < totalFrames) {
        const int32_t n = std::min(kChunk, totalFrames - offset);
        if (params.enableDenoiser) {
            offlineDenoiser.process(monoDry.data() + offset, n, prevOfflineVoiced);
        }
        int32_t sub = 0;
        PitchEstimate est{};
        QuantizedPitchResult quant{};

        while (sub < n) {
            const int32_t subLen = std::min(64, n - sub);
            const float* inPtr = monoDry.data() + offset + sub;
            float* outPtr = tunedChunk.data() + sub;

            est = offlineDetector.processBlock(inPtr, subLen);
            quant = offlineQuantizer.update(est.frequencyHz, est.voiced, est.confidence);
            const float period = (est.frequencyHz > 40.0f) ? (fs / est.frequencyHz) : (fs / 180.0f);
            offlinePsola.processBlock(inPtr, outPtr, subLen, quant.pitchRatio, period, est.voiced);
            sub += subLen;
        }
        prevOfflineVoiced = est.voiced;

        offlineFx.processMonoToStereo(
            tunedChunk.data(),
            leftChunk.data(),
            rightChunk.data(),
            n,
            quant.targetMidi > 20.0f ? quant.targetMidi : 60.0f,
            params.rootKey,
            params.scaleType,
            est.voiced,
            static_cast<uint16_t>(params.customNoteMask & 0x0FFFU),
            params.a4ReferenceHz);

        for (int32_t i = 0; i < n; ++i) {
            leftChunk[i] *= params.vocalVolume;
            rightChunk[i] *= params.vocalVolume;
        }

        if (params.includeBackingTrack && offlineBacking.hasTrack()) {
            std::fill(backLeftChunk.begin(), backLeftChunk.begin() + n, 0.0f);
            std::fill(backRightChunk.begin(), backRightChunk.begin() + n, 0.0f);
            offlineBacking.mixIntoStereo(backLeftChunk.data(), backRightChunk.data(), n);
            for (int32_t i = 0; i < n; ++i) {
                float duckGain = 1.0f;
                const float vocAbs = 0.5f * (std::fabs(leftChunk[i]) + std::fabs(rightChunk[i]));
                offBeatDuckEnv = (vocAbs > offBeatDuckEnv)
                    ? (offDuckAtk * offBeatDuckEnv + (1.0f - offDuckAtk) * vocAbs)
                    : (offDuckRel * offBeatDuckEnv + (1.0f - offDuckRel) * vocAbs);
                if (offBeatDuckAmt > 0.005f && offBeatDuckEnv > 0.025f) {
                    const float drive = clampf((offBeatDuckEnv - 0.025f) / 0.24f, 0.0f, 1.0f);
                    duckGain = 1.0f - (0.4044f * offBeatDuckAmt * drive);
                }
                leftChunk[i] += backLeftChunk[i] * duckGain;
                rightChunk[i] += backRightChunk[i] * duckGain;
            }
        }

        for (int32_t i = 0; i < n; ++i) {
            outInterleaved[(offset + i) * 2]     = softClip(leftChunk[i], 0.966f);
            outInterleaved[(offset + i) * 2 + 1] = softClip(rightChunk[i], 0.966f);
        }
        offset += n;
    }

    return WavRecorder::writeOfflineWav(
        outputWavPath,
        outInterleaved.data(),
        totalFrames,
        sr,
        2,
        params.outputBitsPerSample);
}

std::vector<ChuneDspPipeline::ExtractedMidiNote> ChuneDspPipeline::extractVocalMidiNotes(
    const std::string& dryStemWavPath,
    int32_t rootKey,
    ScaleType scaleType,
    uint16_t customNoteMask,
    float a4ReferenceHz,
    int32_t transposeSemitones) {

    std::vector<ExtractedMidiNote> events;
    std::vector<float> dryPcm;
    int32_t sr = 0;
    int32_t ch = 0;
    if (!WavRecorder::readMonoOrStereoWav(dryStemWavPath, dryPcm, sr, ch) || sr <= 0 || ch <= 0) {
        return events;
    }

    const int32_t totalFrames = static_cast<int32_t>(dryPcm.size()) / ch;
    if (totalFrames < 512) return events;

    std::vector<float> mono(static_cast<size_t>(totalFrames), 0.0f);
    if (ch == 1) {
        mono = std::move(dryPcm);
    } else {
        for (int32_t i = 0; i < totalFrames; ++i) {
            mono[i] = 0.5f * (dryPcm[i * ch] + dryPcm[i * ch + 1]);
        }
    }

    const float fs = static_cast<float>(sr);
    constexpr int32_t kStep = 64;
    YinPitchDetector detector;
    ScaleQuantizer quantizer;
    detector.prepare(fs, 65.0f, 1000.0f);
    quantizer.prepare(fs / static_cast<float>(kStep));
    quantizer.setA4ReferenceHz(a4ReferenceHz);
    quantizer.setRootKey(rootKey);
    quantizer.setScaleType(scaleType);
    quantizer.setCustomNoteMask(static_cast<uint16_t>(customNoteMask & 0x0FFFU));
    quantizer.setRetuneSpeedMs(0.0f);
    quantizer.setCorrectionAmount(1.0f);
    quantizer.setNoteStabilizerMs(32.0f); // Reject short consonant/breath blips cleanly

    int32_t activeMidi = -1;
    int32_t activeStartSample = 0;
    int32_t unvoicedGraceBlocks = 0;
    float peakRms = 0.0f;

    auto flushActiveNote = [&](int32_t endSample) {
        if (activeMidi < 0) return;
        const int32_t startMs = static_cast<int32_t>(
            std::round((static_cast<double>(activeStartSample) / static_cast<double>(sr)) * 1000.0));
        const int32_t endMs = static_cast<int32_t>(
            std::round((static_cast<double>(endSample) / static_cast<double>(sr)) * 1000.0));
        const int32_t durMs = endMs - startMs;
        if (durMs >= 55) { // Minimum musical note gate length (55 ms)
            const float db = linearToDb(std::max(peakRms, 1e-5f));
            const float normVel = clampf((db + 42.0f) / 36.0f, 0.28f, 1.0f);
            const int32_t vel = std::clamp(static_cast<int32_t>(std::round(normVel * 124.0f)), 32, 127);
            const int32_t shiftedMidi = std::clamp(activeMidi + std::clamp(transposeSemitones, -24, 24), 12, 114);
            events.push_back(ExtractedMidiNote{
                shiftedMidi,
                vel,
                std::max(0, startMs),
                durMs
            });
        }
        activeMidi = -1;
        peakRms = 0.0f;
        unvoicedGraceBlocks = 0;
    };

    for (int32_t pos = 0; pos + kStep <= totalFrames; pos += kStep) {
        const float* block = mono.data() + pos;
        float sqSum = 0.0f;
        for (int32_t k = 0; k < kStep; ++k) {
            sqSum += block[k] * block[k];
        }
        const float blockRms = std::sqrt(sqSum / static_cast<float>(kStep));

        const PitchEstimate est = detector.processBlock(block, kStep);
        const QuantizedPitchResult q = quantizer.update(est.frequencyHz, est.voiced, est.confidence);

        if (est.voiced && est.confidence >= 0.45f && q.targetMidi >= 24.0f) {
            const int32_t midiInt = static_cast<int32_t>(std::round(q.targetMidi));
            unvoicedGraceBlocks = 0;
            if (activeMidi < 0) {
                activeMidi = midiInt;
                activeStartSample = pos;
                peakRms = blockRms;
            } else if (midiInt == activeMidi) {
                peakRms = std::max(peakRms, blockRms);
            } else {
                flushActiveNote(pos);
                activeMidi = midiInt;
                activeStartSample = pos;
                peakRms = blockRms;
            }
        } else if (activeMidi >= 0) {
            unvoicedGraceBlocks++;
            // Allow up to ~24 ms consonant bridge before closing note
            if (unvoicedGraceBlocks * kStep >= static_cast<int32_t>(fs * 0.024f)) {
                flushActiveNote(pos - (unvoicedGraceBlocks - 1) * kStep);
            }
        }
    }
    if (activeMidi >= 0) {
        flushActiveNote(totalFrames);
    }

    return events;
}

LiveTelemetrySnapshot ChuneDspPipeline::getTelemetry() const {
    LiveTelemetrySnapshot snap{};
    snap.detectedHz = telDetectedHz_.load(std::memory_order_relaxed);
    snap.targetMidi = telTargetMidi_.load(std::memory_order_relaxed);
    snap.smoothedTargetMidi = telSmoothedTargetMidi_.load(std::memory_order_relaxed);
    snap.centsError = telCentsError_.load(std::memory_order_relaxed);
    snap.pitchConfidence = telConfidence_.load(std::memory_order_relaxed);
    snap.isVoiced = telVoiced_.load(std::memory_order_relaxed);
    snap.targetNoteClass = telNoteClass_.load(std::memory_order_relaxed);
    snap.targetOctave = telOctave_.load(std::memory_order_relaxed);
    snap.activeRootKey = telActiveRoot_.load(std::memory_order_relaxed);
    snap.activeScaleType = telActiveScale_.load(std::memory_order_relaxed);
    snap.autoKeyLocked = telAutoKeyLocked_.load(std::memory_order_relaxed);
    snap.detectedBpm = detectedBpm_.load(std::memory_order_relaxed);
    snap.inputLevelDb = telInputDb_.load(std::memory_order_relaxed);
    snap.outputLevelDb = telOutputDb_.load(std::memory_order_relaxed);
    snap.autoGainBoostDb = telAutoGainDb_.load(std::memory_order_relaxed);
    snap.deEsserReductionDb = telDeEsserDb_.load(std::memory_order_relaxed);
    snap.plosiveReductionDb = telPlosiveDb_.load(std::memory_order_relaxed);
    snap.compReductionDb = telCompReductionDb_.load(std::memory_order_relaxed);
    snap.breathReductionDb = telBreathReductionDb_.load(std::memory_order_relaxed);
    snap.beatDuckingDb = telBeatDuckDb_.load(std::memory_order_relaxed);

    snap.backingTrackLoaded = backingPlayer_.hasTrack();
    snap.backingTrackPlaying = backingPlayer_.isPlaying();
    snap.backingTrackProgress = backingPlayer_.getProgressNormalized();
    snap.backingTrackPositionSec = backingPlayer_.getPositionSeconds();
    snap.backingTrackDurationSec = backingPlayer_.getDurationSeconds();

    snap.isRecording = recorder_.isRecording();
    snap.recordedDurationSec = recorder_.getRecordedDurationSeconds();
    return snap;
}

} // namespace chune::dsp
