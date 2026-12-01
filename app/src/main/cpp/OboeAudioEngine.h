#pragma once

#include "dsp/ChuneDspPipeline.h"
#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/LatencyTuner.h>
#include <oboe/Oboe.h>
#include <thread>

namespace chune::audio {

/**
 * OboeAudioEngine v2.0
 * Low-latency Android native audio engine built on Google Oboe FullDuplexStream (AAudio).
 *
 * v2.0 Upgrades:
 *  - Enables Android Dynamic Performance Framework (`ADPF` via `setPerformanceHintEnabled(true)`)
 *    so Android 12–16 CPU schedulers maintain elevated clock frequencies under heavy DSP load.
 *  - Integrates `oboe::LatencyTuner` for automatic XRun-aware burst sizing (starts at 2 bursts,
 *    steps up smoothly only if hardware XRuns occur) + exposes real-time XRun telemetry.
 *  - Queries non-blocking hardware `calculateLatencyMillis()` on a background poll call (never
 *    blocking the real-time audio callback!) and synchronizes round-trip latency compensation
 *    into `ChuneDspPipeline` for beat-accurate post-take vocal alignment.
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

    // Called from UI telemetry polling thread (~60 Hz, outside real-time audio callback!)
    void pollHardwareDiagnostics();

    double getEstimatedLatencyMs() const { return estimatedLatencyMs_.load(std::memory_order_relaxed); }
    int32_t getActiveSampleRate() const { return activeSampleRate_.load(std::memory_order_relaxed); }
    int32_t getFramesPerBurst() const { return framesPerBurst_.load(std::memory_order_relaxed); }
    int32_t getXRunCount() const { return totalXRuns_.load(std::memory_order_relaxed); }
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
    void updateLatencyAndXRunsLocked();

    mutable std::mutex streamLock_;
    std::shared_ptr<oboe::AudioStream> playStream_;
    std::shared_ptr<oboe::AudioStream> recordStream_;
    std::unique_ptr<oboe::LatencyTuner> latencyTuner_;

    dsp::ChuneDspPipeline dspPipeline_;

    std::atomic<bool> isRunning_{false};
    std::atomic<bool> disconnectingRecoveryActive_{false};
    std::atomic<int32_t> recordingDeviceId_{oboe::kUnspecified};
    std::atomic<int32_t> playbackDeviceId_{oboe::kUnspecified};
    std::atomic<int32_t> micProfile_{static_cast<int32_t>(dsp::MicProfile::BuiltInPhoneMic)};
    std::atomic<bool> unprocessedSupported_{false};

    std::atomic<int32_t> activeSampleRate_{48000};
    std::atomic<int32_t> framesPerBurst_{128};
    std::atomic<double> estimatedLatencyMs_{12.0};
    std::atomic<int32_t> totalXRuns_{0};
    std::atomic<bool> isLowLatency_{true};
    std::atomic<uint32_t> diagDivider_{0};
};

} // namespace chune::audio
