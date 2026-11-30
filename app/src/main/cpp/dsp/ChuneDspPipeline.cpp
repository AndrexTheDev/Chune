#include "ChuneDspPipeline.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace chune::dsp {

ChuneDspPipeline::ChuneDspPipeline() {
    prepare(48000.0f, 2048);
}

void ChuneDspPipeline::prepare(float sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    maxBlockFrames_ = std::max(256, maxBlockFrames);

    micConditioner_.prepare(sampleRate_);
    pitchDetector_.prepare(sampleRate_, 65.0f, 1000.0f);

    // Control rate matches sub-block hop of 64 frames (~750 Hz @ 48 kHz)
    scaleQuantizer_.prepare(sampleRate_ / 64.0f);
    pitchCorrector_.prepare(sampleRate_);
    vocalFx_.prepare(sampleRate_);
    backingPlayer_.setEngineSampleRate(sampleRate_);

    monoMicScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    tunedVocalScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    vocalLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    vocalRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    mixLeftScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);
    mixRightScratch_.assign(static_cast<size_t>(maxBlockFrames_), 0.0f);

    presetDirty_.store(true, std::memory_order_release);
    micProfileDirty_.store(true, std::memory_order_release);
    applyPendingParameterUpdates();
}

void ChuneDspPipeline::reset() {
    micConditioner_.reset();
    pitchDetector_.reset();
    scaleQuantizer_.reset();
    autoKeyDetector_.reset();
    pitchCorrector_.reset();
    vocalFx_.reset();
}

void ChuneDspPipeline::setPreset(PresetId presetId) {
    activePresetId_.store(static_cast<int32_t>(presetId), std::memory_order_release);
    // Reset custom slider overrides so the preset's signature character engages cleanly
    customRetuneMs_.store(-1.0f, std::memory_order_relaxed);
    customAmount_.store(-1.0f, std::memory_order_relaxed);
    customHumanize_.store(-1.0f, std::memory_order_relaxed);
    customReverb_.store(-1.0f, std::memory_order_relaxed);
    presetDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setMicProfile(MicProfile profile) {
    pendingMicProfile_.store(static_cast<int32_t>(profile), std::memory_order_release);
    micProfileDirty_.store(true, std::memory_order_release);
}

void ChuneDspPipeline::setKeyAndScale(int32_t rootKey, ScaleType scale) {
    manualRootKey_.store(((rootKey % 12) + 12) % 12, std::memory_order_relaxed);
    manualScaleType_.store(static_cast<int32_t>(scale), std::memory_order_relaxed);
    keyScaleDirty_.store(true, std::memory_order_release);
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

void ChuneDspPipeline::setReverbMix(float reverb01) {
    customReverb_.store(clampf(reverb01, 0.0f, 0.65f), std::memory_order_release);
}

void ChuneDspPipeline::applyPendingParameterUpdates() {
    if (micProfileDirty_.exchange(false, std::memory_order_acq_rel)) {
        micConditioner_.setMicProfile(
            static_cast<MicProfile>(pendingMicProfile_.load(std::memory_order_acquire)));
    }

    if (presetDirty_.exchange(false, std::memory_order_acq_rel)) {
        const auto preset = getBuiltInPreset(
            static_cast<PresetId>(activePresetId_.load(std::memory_order_acquire)));
        scaleQuantizer_.setRetuneSpeedMs(preset.retuneSpeedMs);
        scaleQuantizer_.setHumanize(preset.humanize);
        scaleQuantizer_.setCorrectionAmount(preset.correctionAmount);
        pitchCorrector_.setFormantShiftSemitones(preset.formantSemitones);
        vocalFx_.applyPresetParameters(preset);
    }

    if (keyScaleDirty_.exchange(false, std::memory_order_acq_rel)) {
        scaleQuantizer_.setRootKey(manualRootKey_.load(std::memory_order_relaxed));
        scaleQuantizer_.setScaleType(
            static_cast<ScaleType>(manualScaleType_.load(std::memory_order_relaxed)));
    }

    const float rMs = customRetuneMs_.load(std::memory_order_relaxed);
    if (rMs >= 0.0f) scaleQuantizer_.setRetuneSpeedMs(rMs);

    const float amt = customAmount_.load(std::memory_order_relaxed);
    if (amt >= 0.0f) scaleQuantizer_.setCorrectionAmount(amt);

    const float hum = customHumanize_.load(std::memory_order_relaxed);
    if (hum >= 0.0f) scaleQuantizer_.setHumanize(hum);

    const float rev = customReverb_.load(std::memory_order_relaxed);
    if (rev >= 0.0f) vocalFx_.setReverbMixOverride(rev);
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

    applyPendingParameterUpdates();

    const bool muted = monitorMuted_.load(std::memory_order_acquire);
    const bool bypass = bypassTune_.load(std::memory_order_acquire);
    const bool useAutoKey = autoKeyEnabled_.load(std::memory_order_acquire);
    const float vocGain = vocalVolume_.load(std::memory_order_relaxed);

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
                    // For stereo USB interfaces where XLR mic is plugged into Ch 1 (or Ch 1+2),
                    // pick louder active channel or sum cleanly without -6dB loss on single-input XLR!
                    const float ch0 = micInput[globalIdx * inputChannels];
                    const float ch1 = micInput[globalIdx * inputChannels + 1];
                    monoMicScratch_[i] = (std::fabs(ch0) > std::fabs(ch1) * 2.5f) ? ch0
                        : ((std::fabs(ch1) > std::fabs(ch0) * 2.5f) ? ch1 : 0.5f * (ch0 + ch1));
                }
            } else {
                monoMicScratch_[i] = 0.0f;
            }
        }

        // 2. Universal Phone Mic / USB Mic Conditioning
        micConditioner_.process(monoMicScratch_.data(), chunkFrames);

        // 3. Process in tight 64-sample sub-blocks (~1.33 ms @ 48 kHz) for smooth pitch ratio trajectories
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

        // 4. Studio Vocal Effects Chain (EQ -> Compressor -> Stereo Doubler -> Plate Reverb)
        vocalFx_.processMonoToStereo(
            tunedVocalScratch_.data(),
            vocalLeftScratch_.data(),
            vocalRightScratch_.data(),
            chunkFrames);

        // 5. Mix Vocal + Optional Instrumental Backing Track + Brickwall Soft-Clip Master Limiter
        for (int32_t i = 0; i < chunkFrames; ++i) {
            mixLeftScratch_[i] = vocalLeftScratch_[i] * vocGain;
            mixRightScratch_[i] = vocalRightScratch_[i] * vocGain;
        }

        backingPlayer_.mixIntoStereo(mixLeftScratch_.data(), mixRightScratch_.data(), chunkFrames);

        for (int32_t i = 0; i < chunkFrames; ++i) {
            const float masterL = softClip(mixLeftScratch_[i], 0.966f); // -0.3 dBFS ceiling
            const float masterR = softClip(mixRightScratch_[i], 0.966f);
            mixLeftScratch_[i] = masterL;
            mixRightScratch_[i] = masterR;

            peakOut = std::max(peakOut, std::max(std::fabs(masterL), std::fabs(masterR)));

            const int32_t outFrameIdx = (processedOffset + i) * outputChannels;
            if (muted) {
                // Acoustic Guard active (Phone Mic without headphones): zero speaker output!
                for (int32_t c = 0; c < outputChannels; ++c) {
                    stereoOutputInterleaved[outFrameIdx + c] = 0.0f;
                }
            } else if (outputChannels == 1) {
                stereoOutputInterleaved[outFrameIdx] = 0.5f * (masterL + masterR);
            } else {
                stereoOutputInterleaved[outFrameIdx] = masterL;
                stereoOutputInterleaved[outFrameIdx + 1] = masterR;
                for (int32_t c = 2; c < outputChannels; ++c) {
                    stereoOutputInterleaved[outFrameIdx + c] = 0.0f;
                }
            }
        }

        // 6. Push stereo master mix to lock-free WAV recorder if active
        if (!muted && recorder_.isRecording()) {
            recorder_.pushStereoFrames(mixLeftScratch_.data(), mixRightScratch_.data(), chunkFrames);
        }

        // Update UI telemetry atomics
        telDetectedHz_.store(lastEst.frequencyHz, std::memory_order_relaxed);
        telConfidence_.store(lastEst.confidence, std::memory_order_relaxed);
        telVoiced_.store(lastEst.voiced, std::memory_order_relaxed);
        if (lastEst.voiced) {
            telTargetMidi_.store(lastQuant.targetMidi, std::memory_order_relaxed);
            telCentsError_.store(lastQuant.centsError, std::memory_order_relaxed);
            telNoteClass_.store(lastQuant.targetNoteClass, std::memory_order_relaxed);
            telOctave_.store(lastQuant.targetOctave, std::memory_order_relaxed);
        }
        telActiveRoot_.store(scaleQuantizer_.getRootKey(), std::memory_order_relaxed);
        telActiveScale_.store(static_cast<int32_t>(scaleQuantizer_.getScaleType()), std::memory_order_relaxed);

        processedOffset += chunkFrames;
    }

    telInputDb_.store(micConditioner_.getInputRmsDb(), std::memory_order_relaxed);
    telOutputDb_.store(linearToDb(peakOut), std::memory_order_relaxed);
    telAutoGainDb_.store(micConditioner_.getCurrentAutoGainDb(), std::memory_order_relaxed);
}

AutoKeyDetector::DetectedKey ChuneDspPipeline::loadInstrumentalTrack(
    const float* interleavedPcm,
    int32_t numFrames,
    int32_t channels,
    int32_t trackSampleRate,
    bool autoApplyDetectedKey) {

    backingPlayer_.loadTrack(interleavedPcm, numFrames, channels, trackSampleRate);

    AutoKeyDetector offlineAnalyzer;
    const auto key = offlineAnalyzer.analyzeBufferOffline(
        interleavedPcm, numFrames, channels, static_cast<float>(trackSampleRate));

    if (autoApplyDetectedKey && key.locked) {
        // Lock key to the instrumental song's detected harmonic key!
        autoKeyEnabled_.store(false, std::memory_order_release);
        setKeyAndScale(key.rootKey, key.scale);
        telAutoKeyLocked_.store(true, std::memory_order_relaxed);
    }
    return key;
}

void ChuneDspPipeline::clearInstrumentalTrack() {
    backingPlayer_.clearTrack();
}

void ChuneDspPipeline::setInstrumentalPlaying(bool playing) {
    backingPlayer_.setPlaying(playing);
}

void ChuneDspPipeline::seekInstrumentalNormalized(float pos01) {
    backingPlayer_.seekNormalized(pos01);
}

void ChuneDspPipeline::setInstrumentalVolume(float gain01) {
    backingPlayer_.setVolume(gain01);
}

bool ChuneDspPipeline::startRecordingTake(const std::string& filePath, bool syncRestartInstrumental) {
    if (syncRestartInstrumental && backingPlayer_.hasTrack()) {
        backingPlayer_.seekNormalized(0.0f);
        backingPlayer_.setPlaying(true);
    }
    return recorder_.startRecording(filePath, static_cast<int32_t>(sampleRate_), 2);
}

void ChuneDspPipeline::stopRecordingTake() {
    recorder_.stopRecording();
}

LiveTelemetrySnapshot ChuneDspPipeline::getTelemetry() const {
    LiveTelemetrySnapshot snap{};
    snap.detectedHz = telDetectedHz_.load(std::memory_order_relaxed);
    snap.targetMidi = telTargetMidi_.load(std::memory_order_relaxed);
    snap.centsError = telCentsError_.load(std::memory_order_relaxed);
    snap.pitchConfidence = telConfidence_.load(std::memory_order_relaxed);
    snap.isVoiced = telVoiced_.load(std::memory_order_relaxed);
    snap.targetNoteClass = telNoteClass_.load(std::memory_order_relaxed);
    snap.targetOctave = telOctave_.load(std::memory_order_relaxed);
    snap.activeRootKey = telActiveRoot_.load(std::memory_order_relaxed);
    snap.activeScaleType = telActiveScale_.load(std::memory_order_relaxed);
    snap.autoKeyLocked = telAutoKeyLocked_.load(std::memory_order_relaxed);
    snap.inputLevelDb = telInputDb_.load(std::memory_order_relaxed);
    snap.outputLevelDb = telOutputDb_.load(std::memory_order_relaxed);
    snap.autoGainBoostDb = telAutoGainDb_.load(std::memory_order_relaxed);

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
