#pragma once

#include "SpscRingBuffer.h"
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <string>
#include <thread>
#include <vector>

namespace chune::dsp {

/**
 * WavRecorder
 * Lock-free real-time stereo WAV take recorder.
 * Audio callback pushes stereo float samples into a pre-allocated SPSC ring buffer
 * with zero blocking; a background worker thread converts to 16-bit PCM and streams
 * to disk, finalizing the RIFF/WAVE header cleanly on stopRecording().
 */
class WavRecorder {
public:
    WavRecorder();
    ~WavRecorder();

    bool startRecording(const std::string& filePath, int32_t sampleRate, int32_t numChannels = 2);
    void stopRecording();

    bool isRecording() const { return isRecording_.load(std::memory_order_acquire); }
    float getRecordedDurationSeconds() const;

    // Called from real-time audio callback thread (non-blocking, allocation-free)
    void pushStereoFrames(const float* left, const float* right, int32_t numFrames);

private:
    void writerThreadLoop();
    void writeWavHeader(std::FILE* fp, int32_t sampleRate, int16_t channels, uint32_t dataBytes);

    SpscRingBuffer<float> ringBuffer_;
    std::atomic<bool> isRecording_{false};
    std::atomic<uint64_t> framesWritten_{0};
    int32_t sampleRate_ = 48000;
    int16_t channels_ = 2;

    std::FILE* file_ = nullptr;
    std::thread writerThread_;
    std::vector<float> tempFloatInterleaved_;
};

} // namespace chune::dsp
