#pragma once

#include "DspMath.h"
#include <atomic>
#include <cstdint>
#include <memory>
#include <vector>

namespace chune::dsp {

struct BackingTrackBuffer {
    std::vector<float> interleavedStereo; // Always stored as stereo (L, R, L, R...)
    int32_t numFrames = 0;
    int32_t sampleRate = 48000;
};

/**
 * BackingTrackPlayer
 * Lock-free real-time stereo instrumental player with automatic sample-rate conversion
 * (Hermite/linear interpolation when track rate differs from hardware native Oboe rate),
 * play/pause, instant seek, loop option, and volume control.
 */
class BackingTrackPlayer {
public:
    void setEngineSampleRate(float engineSampleRate) {
        engineSampleRate_.store((engineSampleRate > 8000.0f) ? engineSampleRate : 48000.0f,
                                std::memory_order_relaxed);
    }

    // v4.3 Pro Beat Key-Capo / Varispeed Pitch Shift (-6..+6 semitones -> 0.707x..1.414x rate)
    void setPitchSemitones(float semitones) {
        pitchSemitones_.store(clampf(semitones, -6.0f, 6.0f), std::memory_order_relaxed);
    }
    float getPitchSemitones() const { return pitchSemitones_.load(std::memory_order_relaxed); }

    // Called from UI / background decoder thread: swaps immutable track buffer atomically
    void loadTrack(const float* samples, int32_t numFrames, int32_t channels, int32_t trackSampleRate);
    void clearTrack();

    void setPlaying(bool playing) { isPlaying_.store(playing, std::memory_order_release); }
    bool isPlaying() const { return isPlaying_.load(std::memory_order_acquire); }

    void setLooping(bool looping) { isLooping_.store(looping, std::memory_order_relaxed); }
    bool isLooping() const { return isLooping_.load(std::memory_order_relaxed); }

    // v2.7: A-B Section Loop region in normalized [0..1] song coordinates
    void setLoopRegionNormalized(float start01, float end01);
    void clearLoopRegion();
    bool hasLoopRegion() const { return loopRegionActive_.load(std::memory_order_relaxed); }
    float getLoopStartNormalized() const { return loopStartNorm_.load(std::memory_order_relaxed); }
    float getLoopEndNormalized() const { return loopEndNorm_.load(std::memory_order_relaxed); }

    // Supports signed frame seek (< 0 holds silent pre-roll frames until pos reaches 0.0!)
    void seekToSignedFrame(int64_t signedFrameIndex);
    void seekToFrame(int64_t frameIndex);
    void seekNormalized(float position01);

    void setVolume(float gain01) {
        volume_.store(clampf(gain01, 0.0f, 1.5f), std::memory_order_relaxed);
    }
    float getVolume() const { return volume_.load(std::memory_order_relaxed); }

    bool hasTrack() const;
    float getProgressNormalized() const;
    float getPositionSeconds() const;
    float getDurationSeconds() const;

    // Called on real-time audio callback thread: adds stereo instrumental into mixLeft/mixRight.
    // Sets `*outDidWrapLoop = true` whenever an A-B or end-of-song loop wrap occurs in this block.
    void mixIntoStereo(float* addLeft, float* addRight, int32_t numFrames, bool* outDidWrapLoop = nullptr);

    // v2.0 Non-destructive offline remix helper: returns current playhead and immutable track snapshot
    double getPlayheadFrames() const { return playheadFrames_.load(std::memory_order_acquire); }
    std::shared_ptr<const BackingTrackBuffer> getTrackSnapshot() const {
        return std::atomic_load(&activeTrack_);
    }

private:
    std::shared_ptr<const BackingTrackBuffer> activeTrack_;
    // Simple spinlock-free atomic pointer exchange using std::atomic_load / std::atomic_store on shared_ptr
    std::atomic<bool> isPlaying_{false};
    std::atomic<bool> isLooping_{false};
    std::atomic<bool> loopRegionActive_{false};
    std::atomic<float> loopStartNorm_{0.0f};
    std::atomic<float> loopEndNorm_{1.0f};
    std::atomic<float> volume_{0.72f};
    std::atomic<float> pitchSemitones_{0.0f};
    std::atomic<float> engineSampleRate_{48000.0f};
    std::atomic<double> playheadFrames_{0.0};
    std::atomic<int32_t> totalFrames_{0};
    std::atomic<int32_t> trackRate_{48000};
};

} // namespace chune::dsp
