#include "BackingTrackPlayer.h"
#include <algorithm>
#include <cmath>

namespace chune::dsp {

void BackingTrackPlayer::loadTrack(
    const float* samples,
    int32_t numFrames,
    int32_t channels,
    int32_t trackSampleRate) {

    isPlaying_.store(false, std::memory_order_release);
    if (!samples || numFrames <= 0 || channels <= 0 || trackSampleRate <= 0) {
        clearTrack();
        return;
    }

    auto buf = std::make_shared<BackingTrackBuffer>();
    buf->numFrames = numFrames;
    buf->sampleRate = trackSampleRate;
    buf->interleavedStereo.resize(static_cast<size_t>(numFrames) * 2U);

    if (channels == 1) {
        for (int32_t i = 0; i < numFrames; ++i) {
            const float s = samples[i];
            buf->interleavedStereo[i * 2] = s;
            buf->interleavedStereo[i * 2 + 1] = s;
        }
    } else {
        for (int32_t i = 0; i < numFrames; ++i) {
            buf->interleavedStereo[i * 2] = samples[i * channels];
            buf->interleavedStereo[i * 2 + 1] = samples[i * channels + 1];
        }
    }

    std::atomic_store(&activeTrack_, std::shared_ptr<const BackingTrackBuffer>(buf));
    totalFrames_.store(numFrames, std::memory_order_release);
    trackRate_.store(trackSampleRate, std::memory_order_release);
    playheadFrames_.store(0.0, std::memory_order_release);
    clearLoopRegion();
}

void BackingTrackPlayer::clearTrack() {
    isPlaying_.store(false, std::memory_order_release);
    std::atomic_store(&activeTrack_, std::shared_ptr<const BackingTrackBuffer>(nullptr));
    totalFrames_.store(0, std::memory_order_release);
    playheadFrames_.store(0.0, std::memory_order_release);
    clearLoopRegion();
}

void BackingTrackPlayer::setLoopRegionNormalized(float start01, float end01) {
    float s = clampf(start01, 0.0f, 1.0f);
    float e = clampf(end01, 0.0f, 1.0f);
    if (e < s) std::swap(s, e);
    if (e - s < 0.01f) {
        clearLoopRegion();
        return;
    }
    loopStartNorm_.store(s, std::memory_order_relaxed);
    loopEndNorm_.store(e, std::memory_order_relaxed);
    loopRegionActive_.store(true, std::memory_order_release);
    isLooping_.store(true, std::memory_order_relaxed);
}

void BackingTrackPlayer::clearLoopRegion() {
    loopRegionActive_.store(false, std::memory_order_release);
    loopStartNorm_.store(0.0f, std::memory_order_relaxed);
    loopEndNorm_.store(1.0f, std::memory_order_relaxed);
}

void BackingTrackPlayer::seekToSignedFrame(int64_t signedFrameIndex) {
    const int32_t total = totalFrames_.load(std::memory_order_acquire);
    if (total <= 0) {
        playheadFrames_.store(0.0, std::memory_order_release);
        return;
    }
    if (signedFrameIndex >= static_cast<int64_t>(total)) {
        // Already past the end of this clip: park at end and pause cleanly
        playheadFrames_.store(static_cast<double>(total - 1), std::memory_order_release);
        isPlaying_.store(false, std::memory_order_release);
        return;
    }
    playheadFrames_.store(static_cast<double>(signedFrameIndex), std::memory_order_release);
}

void BackingTrackPlayer::seekToFrame(int64_t frameIndex) {
    const int32_t total = totalFrames_.load(std::memory_order_acquire);
    if (total <= 0) {
        playheadFrames_.store(0.0, std::memory_order_release);
        return;
    }
    const int64_t clamped = std::max<int64_t>(0, std::min<int64_t>(frameIndex, total - 1));
    playheadFrames_.store(static_cast<double>(clamped), std::memory_order_release);
}

void BackingTrackPlayer::seekNormalized(float position01) {
    const int32_t total = totalFrames_.load(std::memory_order_acquire);
    if (total <= 0) return;
    const float p = clampf(position01, 0.0f, 1.0f);
    playheadFrames_.store(static_cast<double>(p) * static_cast<double>(total - 1),
                          std::memory_order_release);
}

bool BackingTrackPlayer::hasTrack() const {
    return totalFrames_.load(std::memory_order_acquire) > 0;
}

float BackingTrackPlayer::getProgressNormalized() const {
    const int32_t total = totalFrames_.load(std::memory_order_acquire);
    if (total <= 1) return 0.0f;
    const double pos = playheadFrames_.load(std::memory_order_acquire);
    return clampf(static_cast<float>(pos / static_cast<double>(total)), 0.0f, 1.0f);
}

float BackingTrackPlayer::getPositionSeconds() const {
    const int32_t sr = trackRate_.load(std::memory_order_acquire);
    if (sr <= 0) return 0.0f;
    const double pos = std::max(0.0, playheadFrames_.load(std::memory_order_acquire));
    return static_cast<float>(pos / static_cast<double>(sr));
}

float BackingTrackPlayer::getDurationSeconds() const {
    const int32_t sr = trackRate_.load(std::memory_order_acquire);
    const int32_t total = totalFrames_.load(std::memory_order_acquire);
    if (sr <= 0 || total <= 0) return 0.0f;
    return static_cast<float>(total) / static_cast<float>(sr);
}

void BackingTrackPlayer::mixIntoStereo(float* addLeft, float* addRight, int32_t numFrames, bool* outDidWrapLoop) {
    if (outDidWrapLoop) *outDidWrapLoop = false;
    if (!addLeft || !addRight || numFrames <= 0) return;
    if (!isPlaying_.load(std::memory_order_acquire)) return;

    auto track = std::atomic_load(&activeTrack_);
    if (!track || track->numFrames <= 1) return;

    const float gain = volume_.load(std::memory_order_relaxed);
    const float pitchSt = pitchSemitones_.load(std::memory_order_relaxed);
    const double pitchRatio = (std::fabs(pitchSt) > 0.001f)
        ? static_cast<double>(semitonesToRatio(pitchSt))
        : 1.0;
    const double step = (static_cast<double>(track->sampleRate) /
                         static_cast<double>(engineSampleRate_.load(std::memory_order_relaxed))) * pitchRatio;
    double pos = playheadFrames_.load(std::memory_order_relaxed);
    const int32_t maxFrame = track->numFrames - 1;
    const float* data = track->interleavedStereo.data();
    const bool loop = isLooping_.load(std::memory_order_relaxed);
    const bool abActive = loopRegionActive_.load(std::memory_order_acquire);
    const double abStartFrame = abActive
        ? static_cast<double>(loopStartNorm_.load(std::memory_order_relaxed)) * static_cast<double>(maxFrame)
        : 0.0;
    const double abEndFrame = abActive
        ? static_cast<double>(loopEndNorm_.load(std::memory_order_relaxed)) * static_cast<double>(maxFrame)
        : static_cast<double>(maxFrame);
    const double abSpan = std::max(1.0, abEndFrame - abStartFrame);

    for (int32_t i = 0; i < numFrames; ++i) {
        // Silent pre-roll support for delayed mid-song overdub punch-ins (`pos < 0.0`)
        if (pos < 0.0) {
            pos += step;
            continue;
        }

        if (abActive && loop && pos >= abEndFrame) {
            pos = abStartFrame + std::fmod(pos - abStartFrame, abSpan);
            if (outDidWrapLoop) *outDidWrapLoop = true;
        } else if (pos >= static_cast<double>(maxFrame)) {
            if (loop) {
                pos = std::fmod(pos, static_cast<double>(maxFrame));
                if (outDidWrapLoop) *outDidWrapLoop = true;
            } else {
                isPlaying_.store(false, std::memory_order_release);
                pos = 0.0;
                break;
            }
        }

        const int32_t idx0 = static_cast<int32_t>(pos);
        const int32_t idx1 = std::min(idx0 + 1, maxFrame);
        const float frac = static_cast<float>(pos - static_cast<double>(idx0));

        const float l0 = data[idx0 * 2];
        const float r0 = data[idx0 * 2 + 1];
        const float l1 = data[idx1 * 2];
        const float r1 = data[idx1 * 2 + 1];

        addLeft[i] += (l0 + frac * (l1 - l0)) * gain;
        addRight[i] += (r0 + frac * (r1 - r0)) * gain;

        pos += step;
    }

    playheadFrames_.store(pos, std::memory_order_release);
}

} // namespace chune::dsp
