#pragma once

#include "BackingTrackPlayer.h"
#include "PitchCorrectorPsola.h"
#include "Presets.h"
#include "ScaleQuantizer.h"
#include "UniversalMicConditioner.h"
#include "VocalEffectsChain.h"
#include "WavRecorder.h"
#include "YinPitchDetector.h"
#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

namespace chune::dsp {

struct LiveTelemetrySnapshot {
    float detectedHz = 0.0f;
    float targetMidi = 0.0f;
    float centsError = 0.0f;
    float pitchConfidence = 0.0f;
    bool isVoiced = false;
    int32_t targetNoteClass = 0; // 0..11 (C..B)
    int32_t targetOctave = 4;

    int32_t activeRootKey = 0;
    int32_t activeScaleType = 0;
    bool autoKeyLocked = false;

    float inputLevelDb = -80.0f;
    float outputLevelDb = -80.0f;
    float autoGainBoostDb = 0.0f;

    bool backingTrackLoaded = false;
    bool backingTrackPlaying = false;
    float backingTrackProgress = 0.0f;
    float backingTrackPositionSec = 0.0f;
    float backingTrackDurationSec = 0.0f;

    bool isRecording = false;
    float recordedDurationSec = 0.0f;
};

/**
 * ChuneDspPipeline
 * Master real-time audio graph integrating:
 *   - UniversalMicConditioner (Phone Mic vs. USB Mic adaptation)
 *   - YinPitchDetector (low-latency fundamental frequency tracker)
 *   - AutoKeyDetector + ScaleQuantizer (automatic/manual key & scale snap + retune speed)
 *   - PitchCorrectorPsola (phase-aligned formant-safe vocal resynthesizer)
 *   - VocalEffectsChain (genre EQ, optical comp, stereo doubler, plate reverb)
 *   - BackingTrackPlayer (stereo instrumental accompaniment)
 *   - WavRecorder (lock-free 16-bit stereo WAV studio take recorder)
 */
class ChuneDspPipeline {
public:
    ChuneDspPipeline();

    void prepare(float sampleRate, int32_t maxBlockFrames = 2048);
    void reset();

    // Real-time audio callback entry point (strictly zero heap allocations, zero locks!)
    void processFullDuplex(const float* micInput,
                           int32_t inputChannels,
                           int32_t numInputFrames,
                           float* stereoOutputInterleaved,
                           int32_t outputChannels,
                           int32_t numOutputFrames);

    // Configuration controls (thread-safe via atomics)
    void setPreset(PresetId presetId);
    PresetId getPreset() const { return static_cast<PresetId>(activePresetId_.load(std::memory_order_acquire)); }

    void setMicProfile(MicProfile profile);
    void setMonitoringMuted(bool muted) { monitorMuted_.store(muted, std::memory_order_release); }
    bool isMonitoringMuted() const { return monitorMuted_.load(std::memory_order_acquire); }

    void setBypassAutoTune(bool bypass) { bypassTune_.store(bypass, std::memory_order_release); }
    void setAutoKeyEnabled(bool enabled) { autoKeyEnabled_.store(enabled, std::memory_order_release); }
    bool isAutoKeyEnabled() const { return autoKeyEnabled_.load(std::memory_order_acquire); }

    void setKeyAndScale(int32_t rootKey, ScaleType scale);
    void setRetuneSpeedMs(float retuneMs);
    void setCorrectionAmount(float amount01);
    void setHumanize(float humanize01);
    void setReverbMix(float reverb01);
    void setVocalVolume(float gain01) { vocalVolume_.store(clampf(gain01, 0.0f, 1.8f), std::memory_order_relaxed); }

    // Instrumental Backing Track API
    AutoKeyDetector::DetectedKey loadInstrumentalTrack(const float* interleavedPcm,
                                                       int32_t numFrames,
                                                       int32_t channels,
                                                       int32_t trackSampleRate,
                                                       bool autoApplyDetectedKey = true);
    void clearInstrumentalTrack();
    void setInstrumentalPlaying(bool playing);
    void seekInstrumentalNormalized(float pos01);
    void setInstrumentalVolume(float gain01);

    // WAV Take Recording API
    bool startRecordingTake(const std::string& filePath, bool syncRestartInstrumental = false);
    void stopRecordingTake();
    bool isRecordingTake() const { return recorder_.isRecording(); }

    LiveTelemetrySnapshot getTelemetry() const;

private:
    void applyPendingParameterUpdates();

    float sampleRate_ = 48000.0f;
    int32_t maxBlockFrames_ = 2048;

    UniversalMicConditioner micConditioner_;
    YinPitchDetector pitchDetector_;
    ScaleQuantizer scaleQuantizer_;
    AutoKeyDetector autoKeyDetector_;
    PitchCorrectorPsola pitchCorrector_;
    VocalEffectsChain vocalFx_;
    BackingTrackPlayer backingPlayer_;
    WavRecorder recorder_;

    // Pre-allocated scratch buffers for audio callback
    std::vector<float> monoMicScratch_;
    std::vector<float> tunedVocalScratch_;
    std::vector<float> vocalLeftScratch_;
    std::vector<float> vocalRightScratch_;
    std::vector<float> mixLeftScratch_;
    std::vector<float> mixRightScratch_;

    // Atomic control flags for lock-free parameter changes from UI thread
    std::atomic<int32_t> activePresetId_{static_cast<int32_t>(PresetId::ModernPop)};
    std::atomic<bool> presetDirty_{true};

    std::atomic<int32_t> pendingMicProfile_{static_cast<int32_t>(MicProfile::BuiltInPhoneMic)};
    std::atomic<bool> micProfileDirty_{true};

    std::atomic<bool> monitorMuted_{false};
    std::atomic<bool> bypassTune_{false};
    std::atomic<bool> autoKeyEnabled_{true};

    std::atomic<int32_t> manualRootKey_{0};
    std::atomic<int32_t> manualScaleType_{static_cast<int32_t>(ScaleType::NaturalMinor)};
    std::atomic<bool> keyScaleDirty_{false};

    std::atomic<float> customRetuneMs_{-1.0f};
    std::atomic<float> customAmount_{-1.0f};
    std::atomic<float> customHumanize_{-1.0f};
    std::atomic<float> customReverb_{-1.0f};
    std::atomic<float> vocalVolume_{1.0f};

    // Atomic telemetry read by UI @ 60 Hz
    std::atomic<float> telDetectedHz_{0.0f};
    std::atomic<float> telTargetMidi_{0.0f};
    std::atomic<float> telCentsError_{0.0f};
    std::atomic<float> telConfidence_{0.0f};
    std::atomic<bool> telVoiced_{false};
    std::atomic<int32_t> telNoteClass_{0};
    std::atomic<int32_t> telOctave_{4};
    std::atomic<int32_t> telActiveRoot_{0};
    std::atomic<int32_t> telActiveScale_{static_cast<int32_t>(ScaleType::NaturalMinor)};
    std::atomic<bool> telAutoKeyLocked_{false};
    std::atomic<float> telInputDb_{-80.0f};
    std::atomic<float> telOutputDb_{-80.0f};
    std::atomic<float> telAutoGainDb_{0.0f};
};

} // namespace chune::dsp
