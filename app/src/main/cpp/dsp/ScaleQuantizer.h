#pragma once

#include "DspMath.h"
#include <array>
#include <cstdint>

namespace chune::dsp {

enum class ScaleType : int32_t {
    Chromatic      = 0,
    Major          = 1,
    NaturalMinor   = 2,
    HarmonicMinor  = 3,
    MajorPentatonic= 4,
    MinorPentatonic= 5,
    Blues          = 6,
    TrapPhrygian   = 7,
    Dorian         = 8, // v4.2: R&B / Neo-Soul / Funk / House (0, 2, 3, 5, 7, 9, 10)
    Mixolydian     = 9, // v4.2: Afrobeats / Pop-Rock / Gospel (0, 2, 4, 5, 7, 9, 10)
    MelodicMinor   = 10,// v4.2: Modern Jazz / Contemporary Soul (0, 2, 3, 5, 7, 9, 11)
    PhrygianDom    = 11 // v4.2: Arabic Maqam Hijaz / Reggaeton / Flamenco (0, 1, 4, 5, 7, 8, 10)
};

struct QuantizedPitchResult {
    float detectedMidi = 0.0f;
    float targetMidi = 0.0f;       // Exact quantized scale MIDI note
    float smoothedTargetMidi = 0.0f; // Retune-speed smoothed MIDI target
    float pitchRatio = 1.0f;       // Synthesis ratio = 2^((smoothedTarget - detected)/12)
    float centsError = 0.0f;       // Sung note deviation from target note (-50..+50 cents)
    int32_t targetNoteClass = 0;   // 0=C, 1=C#, ..., 11=B
    int32_t targetOctave = 4;
};

/**
 * ScaleQuantizer
 * Maps detected fundamental frequency f0 to musical scales with:
 *  - 18-cent note-boundary hysteresis (eliminates warbling on boundaries)
 *  - Retune Speed 1-pole trajectory smoothing (0 ms = instant robotic snap -> 120 ms = transparent)
 *  - Humanize sustained-note relaxation (leaves subtle natural vibrato intact on held notes)
 *  - Correction Strength (0..100%)
 */
class ScaleQuantizer {
public:
    void prepare(float controlUpdateRateHz);
    void reset();

    void setRootKey(int32_t rootPitchClass) {
        rootKey_ = ((rootPitchClass % 12) + 12) % 12;
    }
    int32_t getRootKey() const { return rootKey_; }

    void setScaleType(ScaleType scale) { scaleType_ = scale; }
    ScaleType getScaleType() const { return scaleType_; }

    void setRetuneSpeedMs(float retuneMs) {
        retuneSpeedMs_ = clampf(retuneMs, 0.0f, 250.0f);
    }
    float getRetuneSpeedMs() const { return retuneSpeedMs_; }

    void setHumanize(float humanize01) {
        humanize_ = clampf(humanize01, 0.0f, 1.0f);
    }
    float getHumanize() const { return humanize_; }

    void setCorrectionAmount(float amount01) {
        correctionAmount_ = clampf(amount01, 0.0f, 1.0f);
    }
    float getCorrectionAmount() const { return correctionAmount_; }

    void setA4ReferenceHz(float a4Hz) {
        a4Hz_ = clampf(a4Hz, 415.0f, 466.0f);
    }
    float getA4ReferenceHz() const { return a4Hz_; }

    // Optional 12-bit absolute pitch-class mask override (bit 0=C .. bit 11=B).
    // Passing 0 restores automatic rootKey_ + scaleType_ diatonic quantization.
    void setCustomNoteMask(uint16_t mask12) {
        customNoteMask_ = static_cast<uint16_t>(mask12 & 0x0FFFU);
    }
    uint16_t getCustomNoteMask() const { return customNoteMask_; }
    uint16_t getEffectivePitchClassMask() const;

    void setSustainedVibratoCents(float cents) {
        vibratoDepthCents_ = clampf(cents, 0.0f, 35.0f);
    }
    float getSustainedVibratoCents() const { return vibratoDepthCents_; }

    // v4.0 Pro Pitch & Expression Controls (Antares Auto-Tune Pro / Slate MetaTune Benchmarks)
    void setFlexTune(float flex01) {
        flexTune_ = clampf(flex01, 0.0f, 1.0f);
    }
    float getFlexTune() const { return flexTune_; }

    void setNoteStabilizerMs(float stabMs) {
        noteStabilizerMs_ = clampf(stabMs, 0.0f, 140.0f);
    }
    float getNoteStabilizerMs() const { return noteStabilizerMs_; }

    void setTransposeSemitones(float semitones) {
        transposeSemitones_ = clampf(semitones, -12.0f, 12.0f);
    }
    float getTransposeSemitones() const { return transposeSemitones_; }

    // v4.2 Waves Tune Real-Time Benchmark: Note Transition Speed (0..250 ms)
    // Smooths quantized target transitions (legato portamento glide between scale degrees)
    // independently of Retune Speed (which tightens pitch stability on held notes)!
    void setNoteTransitionMs(float transitionMs) {
        noteTransitionMs_ = clampf(transitionMs, 0.0f, 250.0f);
    }
    float getNoteTransitionMs() const { return noteTransitionMs_; }

    QuantizedPitchResult update(float detectedHz, bool voiced, float confidence);

    static bool isNoteInScale(int32_t pitchClass, int32_t rootKey, ScaleType scale);
    static const char* noteName(int32_t pitchClass);

private:
    float snapToNearestScaleMidi(float inputMidi);

    float updateRateHz_ = 375.0f; // e.g. 48000 / 128 = 375 Hz
    int32_t rootKey_ = 0;         // 0 = C
    ScaleType scaleType_ = ScaleType::NaturalMinor;
    uint16_t customNoteMask_ = 0; // 0 = follow scaleType_ + rootKey_
    float retuneSpeedMs_ = 15.0f;
    float humanize_ = 0.2f;
    float correctionAmount_ = 1.0f;
    float flexTune_ = 0.0f;
    float noteStabilizerMs_ = 0.0f;
    float noteTransitionMs_ = 0.0f;
    float transposeSemitones_ = 0.0f;
    float vibratoDepthCents_ = 0.0f;
    float vibratoPhase_ = 0.0f;
    float a4Hz_ = 440.0f;

    bool hasLockedNote_ = false;
    float lockedTargetMidi_ = 60.0f;
    float glidedTargetMidi_ = 60.0f;
    float pendingCandidateMidi_ = 60.0f;
    int32_t pendingCandidateFrames_ = 0;
    float smoothedShiftSemitones_ = 0.0f;
    int32_t sustainedFramesOnNote_ = 0;
};

/**
 * AutoKeyDetector
 * Continuously accumulates a weighted 12-pitch-class chroma vector from confident
 * sung pitches (or an analyzed instrumental backing track) and correlates against
 * Krumhansl-Schmuckler Major & Minor tonal profiles to automatically lock the song's
 * Root Key & Scale in real time!
 */
class AutoKeyDetector {
public:
    struct DetectedKey {
        int32_t rootKey = 0; // 0..11 (C..B)
        ScaleType scale = ScaleType::NaturalMinor;
        float confidence = 0.0f;
        bool locked = false;
    };

    void reset();
    void setA4ReferenceHz(float a4Hz) { a4Hz_ = clampf(a4Hz, 415.0f, 466.0f); }
    void feedPitch(float frequencyHz, float pitchConfidence, float durationWeight = 1.0f);

    // Offline bulk analysis helper for decoded instrumental PCM mono/stereo buffers
    DetectedKey analyzeBufferOffline(const float* interleavedSamples,
                                     int32_t numFrames,
                                     int32_t numChannels,
                                     float sampleRate);

    // v2.0: Auto-BPM estimator using transient onset envelope autocorrelation (70..175 BPM)
    static float detectBpmOffline(const float* interleavedSamples,
                                  int32_t numFrames,
                                  int32_t numChannels,
                                  float sampleRate);

    DetectedKey getDetectedKey() const { return currentKey_; }

private:
    void evaluateProfiles();

    std::array<float, 12> chromaHistogram_{};
    float totalWeight_ = 0.0f;
    float a4Hz_ = 440.0f;
    DetectedKey currentKey_{0, ScaleType::NaturalMinor, 0.0f, false};
};

} // namespace chune::dsp
