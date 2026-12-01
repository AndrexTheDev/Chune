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

void WavRecorder::pushMonoFrames(const float* mono, int32_t numFrames) {
    if (!isRecording_.load(std::memory_order_acquire) || !mono || numFrames <= 0) {
        return;
    }
    ringBuffer_.push(mono, static_cast<size_t>(numFrames));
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

void WavRecorder::writeWavHeader(
    std::FILE* fp,
    int32_t sampleRate,
    int16_t channels,
    uint32_t dataBytes,
    uint16_t bitsPerSample) {

    if (!fp) return;
    const uint32_t riffSize = 36U + dataBytes;
    const uint32_t fmtChunkSize = 16U;
    const uint16_t audioFormat = 1U; // PCM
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

bool WavRecorder::readMonoOrStereoWav(
    const std::string& filePath,
    std::vector<float>& outSamples,
    int32_t& outSampleRate,
    int32_t& outChannels) {

    std::FILE* fp = std::fopen(filePath.c_str(), "rb");
    if (!fp) return false;

    uint8_t riffHdr[12];
    if (std::fread(riffHdr, 1, 12, fp) != 12) {
        std::fclose(fp);
        return false;
    }
    if (std::memcmp(riffHdr, "RIFF", 4) != 0 || std::memcmp(riffHdr + 8, "WAVE", 4) != 0) {
        std::fclose(fp);
        return false;
    }

    uint16_t audioFormat = 0;
    uint16_t channels = 0;
    uint32_t sampleRate = 0;
    uint16_t bitsPerSample = 0;
    uint32_t dataBytes = 0;
    bool foundFmt = false;
    bool foundData = false;

    while (true) {
        char chunkId[4];
        uint32_t chunkSize = 0;
        if (std::fread(chunkId, 1, 4, fp) != 4 || std::fread(&chunkSize, 4, 1, fp) != 1) {
            break;
        }
        if (std::memcmp(chunkId, "fmt ", 4) == 0 && chunkSize >= 16U) {
            uint8_t fmtBuf[40] = {};
            const size_t toRead = std::min<size_t>(chunkSize, sizeof(fmtBuf));
            if (std::fread(fmtBuf, 1, toRead, fp) != toRead) {
                std::fclose(fp);
                return false;
            }
            std::memcpy(&audioFormat, fmtBuf, 2);
            std::memcpy(&channels, fmtBuf + 2, 2);
            std::memcpy(&sampleRate, fmtBuf + 4, 4);
            std::memcpy(&bitsPerSample, fmtBuf + 14, 2);
            // Support WAVE_FORMAT_EXTENSIBLE (0xFFFE) subformat code at byte 24..25
            if (audioFormat == 0xFFFEU && toRead >= 26U) {
                std::memcpy(&audioFormat, fmtBuf + 24, 2);
            }
            foundFmt = true;
            const long rem = static_cast<long>(chunkSize) - static_cast<long>(toRead) +
                             static_cast<long>(chunkSize & 1U);
            if (rem > 0) std::fseek(fp, rem, SEEK_CUR);
            continue;
        }
        if (std::memcmp(chunkId, "data", 4) == 0) {
            dataBytes = chunkSize;
            foundData = true;
            break;
        }
        const long skip = static_cast<long>(chunkSize) + static_cast<long>(chunkSize & 1U);
        if (std::fseek(fp, skip, SEEK_CUR) != 0) {
            break;
        }
    }

    const bool validPcm = (audioFormat == 1U && (bitsPerSample == 16U || bitsPerSample == 24U || bitsPerSample == 32U));
    const bool validFloat = (audioFormat == 3U && bitsPerSample == 32U);
    if (!foundFmt || !foundData || channels < 1 || channels > 2 || sampleRate < 8000 || (!validPcm && !validFloat)) {
        std::fclose(fp);
        return false;
    }

    const size_t bytesPerSample = bitsPerSample / 8U;
    const size_t totalSamples = dataBytes / bytesPerSample;
    outSamples.resize(totalSamples);

    if (audioFormat == 3U && bitsPerSample == 32U) {
        const size_t readCount = std::fread(outSamples.data(), sizeof(float), totalSamples, fp);
        outSamples.resize(readCount);
        for (size_t i = 0; i < readCount; ++i) {
            const float v = outSamples[i];
            outSamples[i] = std::isfinite(v) ? clampf(v, -1.0f, 1.0f) : 0.0f;
        }
    } else if (bitsPerSample == 16U) {
        std::vector<int16_t> raw(totalSamples);
        const size_t readCount = std::fread(raw.data(), sizeof(int16_t), totalSamples, fp);
        outSamples.resize(readCount);
        for (size_t i = 0; i < readCount; ++i) {
            outSamples[i] = static_cast<float>(raw[i]) / 32768.0f;
        }
    } else if (bitsPerSample == 32U) {
        std::vector<int32_t> raw(totalSamples);
        const size_t readCount = std::fread(raw.data(), sizeof(int32_t), totalSamples, fp);
        outSamples.resize(readCount);
        for (size_t i = 0; i < readCount; ++i) {
            outSamples[i] = clampf(static_cast<float>(static_cast<double>(raw[i]) / 2147483648.0), -1.0f, 1.0f);
        }
    } else {
        std::vector<uint8_t> raw(totalSamples * 3U);
        const size_t readBytes = std::fread(raw.data(), 1, raw.size(), fp);
        const size_t readSamples = readBytes / 3U;
        outSamples.resize(readSamples);
        for (size_t i = 0; i < readSamples; ++i) {
            const uint32_t b0 = static_cast<uint32_t>(raw[i * 3]);
            const uint32_t b1 = static_cast<uint32_t>(raw[i * 3 + 1]);
            const uint32_t b2 = static_cast<uint32_t>(raw[i * 3 + 2]);
            uint32_t u = b0 | (b1 << 8U) | (b2 << 16U);
            if ((u & 0x800000U) != 0U) {
                u |= 0xFF000000U; // Well-defined two's-complement 24-to-32-bit sign extension
            }
            int32_t s = 0;
            std::memcpy(&s, &u, sizeof(int32_t));
            outSamples[i] = static_cast<float>(s) / 8388608.0f;
        }
    }

    std::fclose(fp);
    outSampleRate = static_cast<int32_t>(sampleRate);
    outChannels = static_cast<int32_t>(channels);
    return !outSamples.empty();
}

bool WavRecorder::writeOfflineWav(
    const std::string& filePath,
    const float* interleavedSamples,
    int32_t numFrames,
    int32_t sampleRate,
    int16_t channels,
    int16_t bitsPerSample) {

    if (!interleavedSamples || numFrames <= 0 || channels < 1 || sampleRate < 8000) {
        return false;
    }
    const uint16_t bits = (bitsPerSample == 24) ? 24U : 16U;
    std::FILE* fp = std::fopen(filePath.c_str(), "wb");
    if (!fp) return false;

    const size_t totalSamples = static_cast<size_t>(numFrames) * static_cast<size_t>(channels);
    const uint32_t dataBytes = static_cast<uint32_t>(totalSamples * (bits / 8U));
    writeWavHeader(fp, sampleRate, channels, dataBytes, bits);

    if (bits == 24) {
        std::vector<uint8_t> pcm24(totalSamples * 3U);
        for (size_t i = 0; i < totalSamples; ++i) {
            const float c = clampf(interleavedSamples[i], -1.0f, 1.0f);
            const int32_t v = static_cast<int32_t>(std::lrintf(c * 8388607.0f));
            pcm24[i * 3]     = static_cast<uint8_t>(v & 0xFF);
            pcm24[i * 3 + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
            pcm24[i * 3 + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
        }
        std::fwrite(pcm24.data(), 1, pcm24.size(), fp);
    } else {
        std::vector<int16_t> pcm16(totalSamples);
        for (size_t i = 0; i < totalSamples; ++i) {
            const float c = clampf(interleavedSamples[i], -1.0f, 1.0f);
            pcm16[i] = static_cast<int16_t>(std::lrintf(c * 32767.0f));
        }
        std::fwrite(pcm16.data(), sizeof(int16_t), pcm16.size(), fp);
    }

    std::fflush(fp);
    std::fclose(fp);
    return true;
}

} // namespace chune::dsp
