#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace chune::dsp {

/**
 * Lock-free Single-Producer Single-Consumer (SPSC) Ring Buffer.
 * Cache-line aligned indices prevent false sharing between the real-time
 * Oboe audio callback thread (producer) and background WAV disk writer (consumer).
 */
template <typename T>
class SpscRingBuffer {
public:
    explicit SpscRingBuffer(size_t capacityPowerOfTwo = 65536) {
        resize(capacityPowerOfTwo);
    }

    void resize(size_t requestedCapacity) {
        size_t cap = 1;
        while (cap < requestedCapacity) {
            cap <<= 1;
        }
        buffer_.assign(cap, T{});
        mask_ = cap - 1;
        writeIdx_.store(0, std::memory_order_relaxed);
        readIdx_.store(0, std::memory_order_relaxed);
    }

    void clear() {
        writeIdx_.store(0, std::memory_order_relaxed);
        readIdx_.store(0, std::memory_order_relaxed);
    }

    size_t capacity() const {
        return buffer_.size();
    }

    size_t availableToRead() const {
        const size_t w = writeIdx_.load(std::memory_order_acquire);
        const size_t r = readIdx_.load(std::memory_order_relaxed);
        return w - r;
    }

    size_t availableToWrite() const {
        const size_t w = writeIdx_.load(std::memory_order_relaxed);
        const size_t r = readIdx_.load(std::memory_order_acquire);
        return buffer_.size() - (w - r);
    }

    size_t push(const T* data, size_t count) {
        const size_t writable = availableToWrite();
        const size_t toWrite = (count < writable) ? count : writable;
        if (toWrite == 0) return 0;

        const size_t w = writeIdx_.load(std::memory_order_relaxed);
        const size_t firstIdx = w & mask_;
        const size_t firstChunk = std::min(toWrite, buffer_.size() - firstIdx);
        std::memcpy(&buffer_[firstIdx], data, firstChunk * sizeof(T));

        const size_t secondChunk = toWrite - firstChunk;
        if (secondChunk > 0) {
            std::memcpy(&buffer_[0], data + firstChunk, secondChunk * sizeof(T));
        }

        writeIdx_.store(w + toWrite, std::memory_order_release);
        return toWrite;
    }

    size_t pop(T* dest, size_t maxCount) {
        const size_t readable = availableToRead();
        const size_t toRead = (maxCount < readable) ? maxCount : readable;
        if (toRead == 0) return 0;

        const size_t r = readIdx_.load(std::memory_order_relaxed);
        const size_t firstIdx = r & mask_;
        const size_t firstChunk = std::min(toRead, buffer_.size() - firstIdx);
        std::memcpy(dest, &buffer_[firstIdx], firstChunk * sizeof(T));

        const size_t secondChunk = toRead - firstChunk;
        if (secondChunk > 0) {
            std::memcpy(dest + firstChunk, &buffer_[0], secondChunk * sizeof(T));
        }

        readIdx_.store(r + toRead, std::memory_order_release);
        return toRead;
    }

private:
    std::vector<T> buffer_;
    size_t mask_ = 0;
    alignas(64) std::atomic<size_t> writeIdx_{0};
    alignas(64) std::atomic<size_t> readIdx_{0};
};

} // namespace chune::dsp
