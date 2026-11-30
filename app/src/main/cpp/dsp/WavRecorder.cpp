#include "WavRecorder.h"
#include "DspMath.h"
#include <chrono>
#include <cstring>

namespace chune::dsp {

WavRecorder::WavRecorder()
    : ringBuffer_(262144), // ~2.7 seconds stereo cushion @ 48 kHz
      tempFloatInterleaved_(8192, 0.0f) {}

WavRecorder::~WavRecorder() {
    stopRecording();
}

bool WavRecorder::startRecording(const std::string& filePath, int32_t sampleRate, int32_t numChannels) {
    stopRecording();

    file_ = std::fopen(filePath.c_str(), "wb");
    if (!file_) {
        return false;
    }

    sampleRate_ = (sampleRate > 8000) ? sampleRate : 48000;
    channels_ = static_cast<int16_t>((numChannels == 1) ? 1 : 2);
    ringBuffer_.clear();
    framesWritten_.store(0, std::memory_order_relaxed);

    // Reserve 44-byte RIFF WAVE header
    writeWavHeader(file_, sampleRate_, channels_, 0);

    isRecording_.store(true, std::memory_order_release);
    writerThread_ = std::thread(&WavRecorder::writerThreadLoop, this);
    return true;
}

void WavRecorder::stopRecording() {
    const bool wasRecording = isRecording_.exchange(false, std::memory_order_acq_rel);
    if (writerThread_.joinable()) {
        writerThread_.join();
    }

    if (wasRecording && file_) {
        const uint64_t totalFrames = framesWritten_.load(std::memory_order_acquire);
        const uint32_t dataBytes = static_cast<uint32_t>(
            std::min<uint64_t>(totalFrames * static_cast<uint64_t>(channels_) * sizeof(int16_t), 0xFFFFFF00ULL));
        std::fseek(file_, 0, SEEK_SET);
        writeWavHeader(file_, sampleRate_, channels_, dataBytes);
        std::fflush(file_);
        std::fclose(file_);
        file_ = nullptr;
    } else if (file_) {
        std::fclose(file_);
        file_ = nullptr;
    }
}

float WavRecorder::getRecordedDurationSeconds() const {
    if (sampleRate_ <= 0) return 0.0f;
    return static_cast<float>(framesWritten_.load(std::memory_order_relaxed)) /
           static_cast<float>(sampleRate_);
}

void WavRecorder::pushStereoFrames(const float* left, const float* right, int32_t numFrames) {
    if (!isRecording_.load(std::memory_order_acquire) || !left || !right || numFrames <= 0) {
        return;
    }

    // Interleave in small fixed stack chunks (no heap allocation on RT thread!)
    constexpr int32_t kChunkFrames = 128;
    float stackInterleaved[kChunkFrames * 2];

    int32_t offset = 0;
    while (offset < numFrames) {
        const int32_t count = std::min(kChunkFrames, numFrames - offset);
        for (int32_t i = 0; i < count; ++i) {
            stackInterleaved[i * 2] = left[offset + i];
            stackInterleaved[i * 2 + 1] = right[offset + i];
        }
        ringBuffer_.push(stackInterleaved, static_cast<size_t>(count * 2));
        offset += count;
    }
}

void WavRecorder::writerThreadLoop() {
    std::vector<float> floatChunk(4096);
    std::vector<int16_t> pcm16Chunk(4096);

    auto drainOnce = [&]() {
        while (true) {
            const size_t popped = ringBuffer_.pop(floatChunk.data(), floatChunk.size());
            if (popped == 0) break;

            for (size_t i = 0; i < popped; ++i) {
                const float clamped = clampf(floatChunk[i], -1.0f, 1.0f);
                pcm16Chunk[i] = static_cast<int16_t>(std::lrintf(clamped * 32767.0f));
            }
            if (file_) {
                std::fwrite(pcm16Chunk.data(), sizeof(int16_t), popped, file_);
            }
            framesWritten_.fetch_add(popped / static_cast<size_t>(channels_), std::memory_order_release);
        }
    };

    while (isRecording_.load(std::memory_order_acquire)) {
        drainOnce();
        std::this_thread::sleep_for(std::chrono::milliseconds(8));
    }
    // Final drain after stop
    drainOnce();
}

void WavRecorder::writeWavHeader(std::FILE* fp, int32_t sampleRate, int16_t channels, uint32_t dataBytes) {
    if (!fp) return;
    const uint32_t riffSize = 36U + dataBytes;
    const uint32_t fmtChunkSize = 16U;
    const uint16_t audioFormat = 1U; // PCM
    const uint16_t bitsPerSample = 16U;
    const uint32_t byteRate = static_cast<uint32_t>(sampleRate) * channels * (bitsPerSample / 8U);
    const uint16_t blockAlign = channels * (bitsPerSample / 8U);

    std::fwrite("RIFF", 1, 4, fp);
    std::fwrite(&riffSize, 4, 1, fp);
    std::fwrite("WAVE", 1, 4, fp);
    std::fwrite("fmt ", 1, 4, fp);
    std::fwrite(&fmtChunkSize, 4, 1, fp);
    std::fwrite(&audioFormat, 2, 1, fp);
    std::fwrite(&channels, 2, 1, fp);
    std::fwrite(&sampleRate, 4, 1, fp);
    std::fwrite(&byteRate, 4, 1, fp);
    std::fwrite(&blockAlign, 2, 1, fp);
    std::fwrite(&bitsPerSample, 2, 1, fp);
    std::fwrite("data", 1, 4, fp);
    std::fwrite(&dataBytes, 4, 1, fp);
}

} // namespace chune::dsp
