#pragma once

#include "dsp/ChuneDspPipeline.h"
#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/Oboe.h>
#include <thread>

namespace chune::audio {

/**
 * OboeAudioEngine
 * Low-latency Android native audio engine built on Google Oboe FullDuplexStream (AAudio).
 *
 * Implements all best-practice Android low-latency rules:
 *  - SharingMode::Exclusive + PerformanceMode::LowLatency
 *  - Opens Output stream first to discover native sampleRate & framesPerBurst,
 *    then locks Input stream to that exact sampleRate
 *  - Adapts InputPreset automatically:
 *      * Built-in Phone Mic -> InputPreset::VoiceRecognition (zero OEM AGC/NS, flat response)
 *      * External USB Mic   -> InputPreset::Unprocessed (or VoiceRecognition fallback)
 *  - Automatic background stream recovery on ErrorDisconnected (e.g. plugging/unplugging
 *    USB-C headphones or USB microphones while the app is open!)
 */
class OboeAudioEngine : public oboe::FullDuplexStream, public oboe::AudioStreamErrorCallback {
public:
    OboeAudioEngine();
    ~OboeAudioEngine() override;

    bool startEngine();
    void stopEngine();
    bool restartEngine();
    bool isRunning() const { return isRunning_.load(std::memory_order_acquire); }

    void setInputDevice(int32_t deviceId, dsp::MicProfile profile, bool supportsUnprocessed);
    void setOutputDevice(int32_t deviceId);

    double getEstimatedLatencyMs() const { return estimatedLatencyMs_.load(std::memory_order_relaxed); }
    int32_t getActiveSampleRate() const { return activeSampleRate_.load(std::memory_order_relaxed); }
    int32_t getFramesPerBurst() const { return framesPerBurst_.load(std::memory_order_relaxed); }
    bool isLowLatencyStream() const { return isLowLatency_.load(std::memory_order_relaxed); }

    dsp::ChuneDspPipeline& dsp() { return dspPipeline_; }
    const dsp::ChuneDspPipeline& dsp() const { return dspPipeline_; }

    // oboe::FullDuplexStream override
    oboe::DataCallbackResult onBothStreamsReady(
        const void* inputData,
        int numInputFrames,
        void* outputData,
        int numOutputFrames) override;

    // oboe::AudioStreamErrorCallback overrides
    void onErrorBeforeClose(oboe::AudioStream* oboeStream, oboe::Result error) override;
    void onErrorAfterClose(oboe::AudioStream* oboeStream, oboe::Result error) override;

private:
    oboe::Result openStreamsLocked();
    void closeStreamsLocked();
    void updateLatencyEstimate();

    mutable std::mutex streamLock_;
    std::shared_ptr<oboe::AudioStream> playStream_;
    std::shared_ptr<oboe::AudioStream> recordStream_;

    dsp::ChuneDspPipeline dspPipeline_;

    std::atomic<bool> isRunning_{false};
    std::atomic<int32_t> recordingDeviceId_{oboe::kUnspecified};
    std::atomic<int32_t> playbackDeviceId_{oboe::kUnspecified};
    std::atomic<int32_t> micProfile_{static_cast<int32_t>(dsp::MicProfile::BuiltInPhoneMic)};
    std::atomic<bool> unprocessedSupported_{false};

    std::atomic<int32_t> activeSampleRate_{48000};
    std::atomic<int32_t> framesPerBurst_{128};
    std::atomic<double> estimatedLatencyMs_{12.0};
    std::atomic<bool> isLowLatency_{true};
    std::atomic<uint32_t> callbackCounter_{0};
};

} // namespace chune::audio
