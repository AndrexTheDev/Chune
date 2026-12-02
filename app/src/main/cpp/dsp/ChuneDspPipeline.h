#pragma once

#include "BackingTrackPlayer.h"
#include "BarkSpectralDenoiser.h"
#include "LatencyCalibrator.h"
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
    float smoothedTargetMidi = 0.0f;
    float centsError = 0.0f;
    float pitchConfidence = 0.0f;
    bool isVoiced = false;
    int32_t targetNoteClass = 0; // 0..11 (C..B)
    int32_t targetOctave = 4;

    int32_t activeRootKey = 0;
    int32_t activeScaleType = 0;
    bool autoKeyLocked = false;
    float detectedBpm = 120.0f;

    float inputLevelDb = -80.0f;
    float outputLevelDb = -80.0f;
    float autoGainBoostDb = 0.0f;
    float deEsserReductionDb = 0.0f;
    float plosiveReductionDb = 0.0f;
    float compReductionDb = 0.0f;
    float breathReductionDb = 0.0f;
    float beatDuckingDb = 0.0f;

    bool backingTrackLoaded = false;
    bool backingTrackPlaying = false;
    float backingTrackProgress = 0.0f;
    float backingTrackPositionSec = 0.0f;
    float backingTrackDurationSec = 0.0f;

    bool isRecording = false;
    float recordedDurationSec = 0.0f;
};

struct NonDestructiveRemixParams {
    PresetId presetId = PresetId::ModernPop;
    int32_t rootKey = 0;
    ScaleType scaleType = ScaleType::NaturalMinor;
    uint16_t customNoteMask = 0U;    // v2.3: 12-bit scale bypass bitmask (bit c = 1 bypasses pitch class c)
    float a4ReferenceHz = 440.0f;    // v2.5: Concert pitch reference (e.g. 432 / 440 / 444 Hz)
    float retuneSpeedMs = -1.0f;     // < 0 uses preset default
    float humanize = -1.0f;          // < 0 uses preset default
    float flexTune = -1.0f;          // v4.0: < 0 uses 0.0f
    float noteStabilizerMs = -1.0f;  // v4.0: < 0 uses 0.0f
    float noteTransitionMs = -1.0f;  // v4.2: < 0 uses 0.0f (Waves-style inter-note glide)
    float vibratoDepthCents = -1.0f; // v4.0: < 0 uses preset default
    float transposeSemitones = 0.0f; // v4.0: -12..+12 semitone/octave shift
    float formantSemitones = -99.0f; // < -50 uses preset default
    float harmonyMix = -1.0f;        // < 0 uses preset default
    int32_t harmonyVoicingMode = 0;  // v4.2: 0 = +3rd/-4th, 1 = +3rd/+5th, 2 = +5th/-4th, 3 = +Oct/-Oct
    float reverbMix = -1.0f;         // < 0 uses preset default
    float subOctaveMix = -1.0f;      // v4.0: < 0 uses preset default
    float doublerMix = -1.0f;        // v4.0: < 0 uses preset default
    float delayMix = -1.0f;          // v4.0: < 0 uses preset default
    int32_t delaySubdivision = 0;    // v4.5: 0 = Auto, 1 = 1/8, 2 = 1/8D, 3 = 1/4, 4 = 1/4T
    float vocalVolume = 1.0f;
    float backingVolume = 0.72f;
    float backingPitchSemitones = 0.0f; // v4.3: Beat Key-Capo / Varispeed shift (-6..+6 st)
    float beatDuckingAmount = 0.0f;
    float tubeDrive = 0.0f;  // v4.6: asymmetric tube saturation + parallel air exciter (0..1)
    float stereoWidth = 1.0f; // v4.7: Mid/Side width (0=mono, 1=neutral, 1.5=wide)
    float denoiserSuppressionAmount = 0.65f; // v4.9: 24-Bark suppression strength (0..1)
    float bpm = 120.0f;
    float latencyCompensationMs = 0.0f;
    double backingStartFrame = 0.0;
    bool enableDenoiser = false;     // v3.0: optional offline 24-Bark spectral denoiser pass
    bool includeBackingTrack = true;
    int32_t latencyShiftMode = -1;   // v3.0: -1 = auto (shift iff includeBackingTrack), 0 = zero-shift (DAW stem), 1 = force-shift (live Overdub stem)
    int16_t outputBitsPerSample = 16; // 16 or 24-bit PCM WAV
};

/**
 * ChuneDspPipeline v2.0
 * Master real-time & non-destructive vocal studio graph integrating:
 *   - UniversalMicConditioner (Phone Mic vs. USB Mic + Split-Band Dynamic De-Esser)
 *   - BarkSpectralDenoiser (24-Bark Singing-Safe Spectral Noise Suppressor)
 *   - YinPitchDetector v2 (FFT Wiener-Khinchin + Probabilistic Multi-Candidate pYIN)
 *   - AutoKeyDetector + AutoBpm + ScaleQuantizer
 *   - PitchCorrectorPsola v2 (GCI Epoch TD-PSOLA + 14-Pole LPC Formant Preservation)
 *   - VocalEffectsChain v2 (EQ, Optical Comp, Scale-Locked Harmonies, Ducked Ping-Pong Delay, Plate Reverb)
 *   - BackingTrackPlayer + Overdub Lead Layer Player
 *   - Dual Synchronized WavRecorder (Live Stereo Master `.wav` + Non-Destructive Conditioned `.dry.wav` Stem)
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
    // v2.9 Hardware Direct Monitor Mode: mutes ONLY the live vocal ear-monitor loop while keeping
    // mic pitch tracking, instrumental/overdub + click playback, and WAV/stem recording 100% active!
    void setVocalEarMonitorMuted(bool muted) { vocalMonitorMuted_.store(muted, std::memory_order_release); }
    bool isVocalEarMonitorMuted() const { return vocalMonitorMuted_.load(std::memory_order_acquire); }

    void setBypassAutoTune(bool bypass) { bypassTune_.store(bypass, std::memory_order_release); }
    void setAutoKeyEnabled(bool enabled) { autoKeyEnabled_.store(enabled, std::memory_order_release); }
    bool isAutoKeyEnabled() const { return autoKeyEnabled_.load(std::memory_order_acquire); }

    void setDenoiserEnabled(bool enabled) { denoiserEnabled_.store(enabled, std::memory_order_release); }
    void setDenoiserSuppressionAmount(float amount01);
    bool isDenoiserEnabled() const { return denoiserEnabled_.load(std::memory_order_acquire); }

    void setKeyAndScale(int32_t rootKey, ScaleType scale);
    void setCustomNoteMask(uint16_t mask12) {
        const uint16_t clampedMask = static_cast<uint16_t>(mask12 & 0x0FFFU);
        customNoteMask_.store(clampedMask, std::memory_order_release);
        noteMaskDirty_.store(true, std::memory_order_release);
        if (clampedMask != 0U) {
            telEffectiveMask_.store(clampedMask, std::memory_order_relaxed);
        }
    }
    uint16_t getCustomNoteMask() const { return customNoteMask_.load(std::memory_order_acquire); }
    uint16_t getEffectivePitchClassMask() const { return telEffectiveMask_.load(std::memory_order_relaxed); }

    void setRetuneSpeedMs(float retuneMs);
    void setCorrectionAmount(float amount01);
    void setHumanize(float humanize01);
    void setFlexTune(float flex01);
    void setNoteStabilizerMs(float stabMs);
    void setNoteTransitionMs(float transitionMs);
    void setSustainedVibratoCents(float cents);
    void setTransposeSemitones(float semitones);
    void setFormantSemitones(float semitones);
    void setReverbMix(float reverb01);
    void setHarmonyMix(float harmony01);
    void setHarmonyVoicingMode(int32_t voicingOrdinal);
    void setSubOctaveMix(float sub01);
    void setDoublerMix(float doubler01);
    void setDelayMix(float delay01);
    void setDelaySubdivision(int32_t subdivOrdinal);
    int32_t getDelaySubdivision() const { return customDelaySubdiv_.load(std::memory_order_acquire); }
    void setTubeDrive(float drive01);
    void setStereoWidth(float width01);
    void setBreathControlStrength(float strength01);
    void setDeEsserStrength(float strength01);
    void setDeEsserCrossoverHz(float frequencyHz);
    void setPlosiveShieldStrength(float strength01);
    void setNoiseGateThresholdDb(float thresholdDb);
    void setVocalVolume(float gain01) { vocalVolume_.store(clampf(gain01, 0.0f, 1.8f), std::memory_order_relaxed); }
    void setBeatDuckingAmount(float amount01) {
        beatDuckingAmount_.store(clampf(amount01, 0.0f, 1.0f), std::memory_order_release);
    }
    float getBeatDuckingAmount() const { return beatDuckingAmount_.load(std::memory_order_acquire); }

    // Round-trip latency compensation (ms) + 2-second Acoustic Chirp Loopback Calibrator (M2.1)
    void setRoundTripLatencyMs(float latencyMs) {
        roundTripLatencyMs_.store(clampf(latencyMs, 0.0f, 350.0f), std::memory_order_relaxed);
    }
    void setManualLatencyOverrideMs(float latencyMs) {
        manualLatencyOverrideMs_.store(latencyMs, std::memory_order_relaxed);
    }
    float getEffectiveRoundTripLatencyMs() const {
        const float manual = manualLatencyOverrideMs_.load(std::memory_order_relaxed);
        return (manual >= 0.0f) ? manual : roundTripLatencyMs_.load(std::memory_order_relaxed);
    }
    float getRoundTripLatencyMs() const { return getEffectiveRoundTripLatencyMs(); }

    void startChirpLatencyCalibration() { latencyCalibrator_.triggerCalibration(); }
    bool isCalibratingLatency() const { return latencyCalibrator_.isActive(); }
    bool hasCalibrationResult() const { return latencyCalibrator_.hasResult(); }
    bool hasValidCalibrationResult() const {
        return latencyCalibrator_.hasResult() && latencyCalibrator_.getConfidence() >= 0.25f;
    }
    float getCalibratedLatencyMs() const { return latencyCalibrator_.getMeasuredLatencyMs(); }
    float getCalibrationConfidence() const { return latencyCalibrator_.getConfidence(); }

    void setInputTrimDb(float trimDb) {
        inputTrimDb_.store(clampf(trimDb, -12.0f, 18.0f), std::memory_order_relaxed);
        inputTrimDirty_.store(true, std::memory_order_release);
    }

    void setA4ReferenceHz(float a4Hz) {
        a4ReferenceHz_.store(clampf(a4Hz, 415.0f, 466.0f), std::memory_order_relaxed);
        a4Dirty_.store(true, std::memory_order_release);
    }
    float getA4ReferenceHz() const { return a4ReferenceHz_.load(std::memory_order_relaxed); }

    void setManualBpm(float bpm) {
        detectedBpm_.store(clampf(bpm, 65.0f, 190.0f), std::memory_order_relaxed);
        bpmDirty_.store(true, std::memory_order_release);
    }

    // Instrumental Backing Track API
    AutoKeyDetector::DetectedKey loadInstrumentalTrack(const float* interleavedPcm,
                                                       int32_t numFrames,
                                                       int32_t channels,
                                                       int32_t trackSampleRate,
                                                       bool autoApplyDetectedKey = true);
    void clearInstrumentalTrack();
    void setInstrumentalPlaying(bool playing);
    void setInstrumentalLooping(bool looping) {
        if (!looping) {
            backingPlayer_.clearLoopRegion();
        }
        backingPlayer_.setLooping(looping);
    }
    bool isInstrumentalLooping() const { return backingPlayer_.isLooping(); }
    void setInstrumentalLoopRegionNormalized(float start01, float end01) {
        backingPlayer_.setLoopRegionNormalized(start01, end01);
        syncOverdubPlayheadToBacking();
    }
    void clearInstrumentalLoopRegion() {
        backingPlayer_.clearLoopRegion();
    }
    bool hasInstrumentalLoopRegion() const { return backingPlayer_.hasLoopRegion(); }
    float getInstrumentalLoopStartNormalized() const { return backingPlayer_.getLoopStartNormalized(); }
    float getInstrumentalLoopEndNormalized() const { return backingPlayer_.getLoopEndNormalized(); }
    void seekInstrumentalNormalized(float pos01);
    void setInstrumentalVolume(float gain01);
    void setInstrumentalPitchSemitones(float semitones) {
        backingPlayer_.setPitchSemitones(semitones);
    }
    float getInstrumentalPitchSemitones() const { return backingPlayer_.getPitchSemitones(); }
    float getDetectedBpm() const { return detectedBpm_.load(std::memory_order_relaxed); }

    // v4.3 Live BPM Metronome Click Track (Headphone Ear-Monitor ONLY — never bleeds into recorded WAVs!)
    void setMetronomeEnabled(bool enabled) {
        metronomeEnabled_.store(enabled, std::memory_order_release);
    }
    bool isMetronomeEnabled() const { return metronomeEnabled_.load(std::memory_order_acquire); }

    // v4.3 Vocal Root Reference Tone Generator (Pure + Octave Warm-Up Tuner Pad in Ear-Monitor ONLY!)
    void setReferenceToneEnabled(bool enabled) {
        referenceToneEnabled_.store(enabled, std::memory_order_release);
    }
    bool isReferenceToneEnabled() const { return referenceToneEnabled_.load(std::memory_order_acquire); }

    // v2.0 Lead Vocal Overdub Layer API (play previous vocal take while recording ad-libs/doubles!)
    // `backingStartFrame` anchors the overdub vocal stem to the exact song position it was recorded at.
    bool loadOverdubReferenceWav(const std::string& wavPath, double backingStartFrame = 0.0);
    void clearOverdubReference();
    bool hasOverdubReference() const { return overdubPlayer_.hasTrack(); }

    // Dual WAV Take Recording API (Master `.wav` + Non-Destructive `.dry.wav` stem)
    // Optional `countInBeats` (e.g. 4) synthesizes a BPM-locked studio click count-in before beat 1!
    bool startRecordingTake(const std::string& filePath,
                            bool syncRestartInstrumental = false,
                            int32_t countInBeats = 0);
    void stopRecordingTake();
    bool isRecordingTake() const { return recorder_.isRecording(); }
    bool isCountingIn() const { return countInRemainingFrames_.load(std::memory_order_acquire) > 0; }
    int32_t getCountInBeatNumber() const { return countInCurrentBeat_.load(std::memory_order_relaxed); }
    double getLastRecordingBackingStartFrame() const {
        return lastRecordingBackingStartFrame_.load(std::memory_order_acquire);
    }

    // v2.0 Non-Destructive Post-Take Re-Tuning & Stem Renderer (runs offline at ~35x real-time speed!)
    bool renderNonDestructiveTake(const std::string& dryStemWavPath,
                                  const std::string& outputWavPath,
                                  const NonDestructiveRemixParams& params);

    // v4.0 Vocal-to-MIDI Melody Extractor (offline pYIN + ScaleQuantizer note event segmenter)
    struct ExtractedMidiNote {
        int32_t midiNote = 60;      // 0..127 (already includes transposeSemitones)
        int32_t velocity = 100;     // 1..127
        int32_t startMs = 0;        // onset millisecond from start of stem
        int32_t durationMs = 120;   // note gate length in milliseconds
    };
    static std::vector<ExtractedMidiNote> extractVocalMidiNotes(
        const std::string& dryStemWavPath,
        int32_t rootKey,
        ScaleType scaleType,
        uint16_t customNoteMask = 0U,
        float a4ReferenceHz = 440.0f,
        int32_t transposeSemitones = 0);

    LiveTelemetrySnapshot getTelemetry() const;

private:
    void applyPendingParameterUpdates();
    void syncOverdubPlayheadToBacking();

    float sampleRate_ = 48000.0f;
    int32_t maxBlockFrames_ = 2048;

    UniversalMicConditioner micConditioner_;
    BarkSpectralDenoiser spectralDenoiser_;
    LatencyCalibrator latencyCalibrator_;
    YinPitchDetector pitchDetector_;
    ScaleQuantizer scaleQuantizer_;
    AutoKeyDetector autoKeyDetector_;
    PitchCorrectorPsola pitchCorrector_;
    VocalEffectsChain vocalFx_;
    BackingTrackPlayer backingPlayer_;
    BackingTrackPlayer overdubPlayer_;
    WavRecorder recorder_;
    WavRecorder dryStemRecorder_;

    // Pre-allocated scratch buffers for audio callback
    std::vector<float> monoMicScratch_;
    std::vector<float> tunedVocalScratch_;
    std::vector<float> vocalLeftScratch_;
    std::vector<float> vocalRightScratch_;
    std::vector<float> accompLeftScratch_;
    std::vector<float> accompRightScratch_;
    std::vector<float> mixLeftScratch_;
    std::vector<float> mixRightScratch_;
    std::vector<float> recLeftScratch_;
    std::vector<float> recRightScratch_;

    // v2.2 Real-Time Beat-Sync Recording Delay Line (up to 400 ms @ 48kHz -> 32768 stereo frames)
    // Delays accompaniment ONLY in the recorded stereo master `.wav` by `effectiveRoundTripLatencyMs`
    // so live ear monitoring stays 0-added-delay instant while recorded takes land dead-on the beat!
    std::vector<float> beatSyncDelayL_;
    std::vector<float> beatSyncDelayR_;
    int32_t beatSyncMask_ = 0;
    int32_t beatSyncWritePos_ = 0;

    // Atomic control flags for lock-free parameter changes from UI thread
    std::atomic<int32_t> activePresetId_{static_cast<int32_t>(PresetId::ModernPop)};
    std::atomic<bool> presetDirty_{true};

    std::atomic<int32_t> pendingMicProfile_{static_cast<int32_t>(MicProfile::BuiltInPhoneMic)};
    std::atomic<bool> micProfileDirty_{true};

    std::atomic<bool> monitorMuted_{false};
    std::atomic<bool> vocalMonitorMuted_{false};
    std::atomic<bool> bypassTune_{false};
    std::atomic<bool> autoKeyEnabled_{true};
    std::atomic<bool> denoiserEnabled_{true};
    std::atomic<float> customDenoiserSuppression_{-1.0f};
    float denoiserProfileBaseAmount_ = 0.65f;

    std::atomic<int32_t> manualRootKey_{0};
    std::atomic<int32_t> manualScaleType_{static_cast<int32_t>(ScaleType::NaturalMinor)};
    std::atomic<bool> keyScaleDirty_{false};
    std::atomic<uint16_t> customNoteMask_{0};
    std::atomic<bool> noteMaskDirty_{false};

    // v2.2 Sample-accurate BPM-locked 4-Beat Studio Count-In state
    std::atomic<int32_t> countInTotalFrames_{0};
    std::atomic<int32_t> countInRemainingFrames_{0};
    std::atomic<int32_t> countInFramesPerBeat_{24000};
    std::atomic<int32_t> countInTotalBeats_{4};
    std::atomic<int32_t> countInCurrentBeat_{0};
    std::atomic<bool> countInSyncRestartBeat_{false};
    float countInClickPhase_ = 0.0f;

    // v4.3 Live BPM Metronome & Root Reference Tone state (Headphone Monitor ONLY!)
    std::atomic<bool> metronomeEnabled_{false};
    int32_t metronomeFrameCounter_ = 0;
    float metronomeClickPhase_ = 0.0f;
    std::atomic<bool> referenceToneEnabled_{false};
    float refTonePhaseFund_ = 0.0f;
    float refTonePhaseOct_ = 0.0f;
    float refToneEnv_ = 0.0f;

    std::atomic<float> customRetuneMs_{-1.0f};
    std::atomic<float> customAmount_{-1.0f};
    std::atomic<float> customHumanize_{-1.0f};
    std::atomic<float> customFlexTune_{-1.0f};
    std::atomic<float> customNoteStabilizerMs_{-1.0f};
    std::atomic<float> customNoteTransitionMs_{-1.0f};
    std::atomic<float> customVibratoCents_{-1.0f};
    std::atomic<float> customTransposeSt_{0.0f};
    std::atomic<float> customFormantSt_{-99.0f};
    std::atomic<float> customReverb_{-1.0f};
    std::atomic<float> customHarmony_{-1.0f};
    std::atomic<int32_t> customHarmonyVoicing_{0};
    std::atomic<float> customSubOctave_{-1.0f};
    std::atomic<float> customDoubler_{-1.0f};
    std::atomic<float> customDelay_{-1.0f};
    std::atomic<int32_t> customDelaySubdiv_{0};
    std::atomic<float> customDeEsser_{-1.0f};
    std::atomic<float> customDeEsserCrossoverHz_{-1.0f};
    std::atomic<float> customPlosive_{-1.0f};
    std::atomic<float> customTubeDrive_{-1.0f};
    std::atomic<float> customStereoWidth_{-1.0f};
    std::atomic<float> customBreathControl_{-1.0f};
    std::atomic<float> customGateDb_{99.0f};
    std::atomic<bool> micProDirty_{false};
    std::atomic<float> vocalVolume_{1.0f};
    std::atomic<float> beatDuckingAmount_{0.0f};
    float beatDuckEnv_ = 0.0f;
    float beatDuckAttackCoeff_ = 0.0f;
    float beatDuckReleaseCoeff_ = 0.0f;
    std::atomic<float> detectedBpm_{120.0f};
    std::atomic<bool> bpmDirty_{false};
    std::atomic<float> roundTripLatencyMs_{14.0f};
    std::atomic<float> manualLatencyOverrideMs_{-1.0f};
    std::atomic<float> inputTrimDb_{0.0f};
    std::atomic<bool> inputTrimDirty_{false};
    std::atomic<float> a4ReferenceHz_{440.0f};
    std::atomic<bool> a4Dirty_{false};
    std::atomic<double> lastRecordingBackingStartFrame_{0.0};
    std::atomic<double> overdubBackingStartFrame_{0.0};
    std::atomic<int32_t> overdubSampleRate_{48000};

    // Atomic telemetry read by UI @ 60 Hz
    std::atomic<float> telDetectedHz_{0.0f};
    std::atomic<float> telTargetMidi_{0.0f};
    std::atomic<float> telSmoothedTargetMidi_{0.0f};
    std::atomic<float> telCentsError_{0.0f};
    std::atomic<float> telConfidence_{0.0f};
    std::atomic<bool> telVoiced_{false};
    std::atomic<int32_t> telNoteClass_{0};
    std::atomic<int32_t> telOctave_{4};
    std::atomic<int32_t> telActiveRoot_{0};
    std::atomic<int32_t> telActiveScale_{static_cast<int32_t>(ScaleType::NaturalMinor)};
    std::atomic<uint16_t> telEffectiveMask_{0x0FFFU};
    std::atomic<bool> telAutoKeyLocked_{false};
    std::atomic<float> telInputDb_{-80.0f};
    std::atomic<float> telOutputDb_{-80.0f};
    std::atomic<float> telAutoGainDb_{0.0f};
    std::atomic<float> telDeEsserDb_{0.0f};
    std::atomic<float> telPlosiveDb_{0.0f};
    std::atomic<float> telCompReductionDb_{0.0f};
    std::atomic<float> telBreathReductionDb_{0.0f};
    std::atomic<float> telBeatDuckDb_{0.0f};
};

} // namespace chune::dsp
