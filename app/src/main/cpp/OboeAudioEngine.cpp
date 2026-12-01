#include "OboeAudioEngine.h"
#include <android/log.h>

#define LOG_TAG "ChuneOboeEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace chune::audio {

OboeAudioEngine::OboeAudioEngine() {
    setNumInputBurstsCushion(0); // Minimum input-to-output cushion for live vocal monitoring
}

OboeAudioEngine::~OboeAudioEngine() {
    stopEngine();
}

void OboeAudioEngine::setInputDevice(int32_t deviceId, dsp::MicProfile profile, bool supportsUnprocessed) {
    const int32_t prevDev = recordingDeviceId_.exchange(deviceId, std::memory_order_acq_rel);
    micProfile_.store(static_cast<int32_t>(profile), std::memory_order_release);
    unprocessedSupported_.store(supportsUnprocessed, std::memory_order_release);
    dspPipeline_.setMicProfile(profile);

    if (isRunning_.load(std::memory_order_acquire) && prevDev != deviceId) {
        restartEngine();
    }
}

void OboeAudioEngine::setOutputDevice(int32_t deviceId) {
    const int32_t prevDev = playbackDeviceId_.exchange(deviceId, std::memory_order_acq_rel);
    if (isRunning_.load(std::memory_order_acquire) && prevDev != deviceId) {
        restartEngine();
    }
}

bool OboeAudioEngine::startEngine() {
    std::lock_guard<std::mutex> lock(streamLock_);
    if (isRunning_.load(std::memory_order_acquire)) {
        return true;
    }
    const oboe::Result res = openStreamsLocked();
    if (res == oboe::Result::OK) {
        isRunning_.store(true, std::memory_order_release);
        return true;
    }
    return false;
}

void OboeAudioEngine::stopEngine() {
    std::lock_guard<std::mutex> lock(streamLock_);
    isRunning_.store(false, std::memory_order_release);
    closeStreamsLocked();
}

bool OboeAudioEngine::restartEngine() {
    std::lock_guard<std::mutex> lock(streamLock_);
    closeStreamsLocked();
    isRunning_.store(false, std::memory_order_release);

    const oboe::Result res = openStreamsLocked();
    if (res == oboe::Result::OK) {
        isRunning_.store(true, std::memory_order_release);
        return true;
    }
    return false;
}

oboe::Result OboeAudioEngine::openStreamsLocked() {
    // 1. Open Low-Latency Exclusive Output Stream FIRST
    oboe::AudioStreamBuilder outBuilder;
    outBuilder.setDirection(oboe::Direction::Output)
        ->setAudioApi(oboe::AudioApi::AAudio)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Music)
        ->setDataCallback(this)
        ->setErrorCallback(this);

    const int32_t outDev = playbackDeviceId_.load(std::memory_order_acquire);
    if (outDev != oboe::kUnspecified && outDev > 0) {
        outBuilder.setDeviceId(outDev);
    }

    oboe::Result result = outBuilder.openStream(playStream_);
    if (result != oboe::Result::OK || !playStream_) {
        LOGE("Failed to open output stream: %s", oboe::convertToText(result));
        return result;
    }

    // Enable Android ADPF (Android Dynamic Performance Framework) CPU performance hints
    playStream_->setPerformanceHintEnabled(true);

    // Initialize Oboe LatencyTuner starting at 2 bursts for glitch-free ultra-low latency
    const int32_t burst = playStream_->getFramesPerBurst();
    if (burst > 0) {
        playStream_->setBufferSizeInFrames(burst * 2);
    }
    latencyTuner_ = std::make_unique<oboe::LatencyTuner>(*playStream_);

    const int32_t sampleRate = playStream_->getSampleRate();
    activeSampleRate_.store(sampleRate, std::memory_order_release);
    framesPerBurst_.store(burst, std::memory_order_release);
    isLowLatency_.store(
        playStream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency,
        std::memory_order_release);

    // Prepare DSP pipeline with exact hardware sample rate & generous max block cushion
    const int32_t maxFrames = std::max(2048, playStream_->getBufferCapacityInFrames());
    dspPipeline_.prepare(static_cast<float>(sampleRate), maxFrames);
    dspPipeline_.setMicProfile(static_cast<dsp::MicProfile>(micProfile_.load(std::memory_order_acquire)));

    // 2. Open Synchronized Low-Latency Input Stream locked to output sampleRate
    const auto profile = static_cast<dsp::MicProfile>(micProfile_.load(std::memory_order_acquire));
    oboe::InputPreset inputPreset = oboe::InputPreset::VoiceRecognition;
    if (profile == dsp::MicProfile::ExternalUsbMic && unprocessedSupported_.load(std::memory_order_acquire)) {
        inputPreset = oboe::InputPreset::Unprocessed;
    }

    oboe::AudioStreamBuilder inBuilder;
    inBuilder.setDirection(oboe::Direction::Input)
        ->setAudioApi(oboe::AudioApi::AAudio)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setFormatConversionAllowed(true)
        ->setSampleRate(sampleRate)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setInputPreset(inputPreset)
        ->setBufferCapacityInFrames(playStream_->getBufferCapacityInFrames() * 2)
        ->setErrorCallback(this);

    const int32_t inDev = recordingDeviceId_.load(std::memory_order_acquire);
    if (inDev != oboe::kUnspecified && inDev > 0) {
        inBuilder.setDeviceId(inDev);
    }

    result = inBuilder.openStream(recordStream_);
    if (result != oboe::Result::OK || !recordStream_) {
        LOGW("Mono Exclusive input open returned %s; retrying with shared fallback",
             oboe::convertToText(result));
        inBuilder.setSharingMode(oboe::SharingMode::Shared)
            ->setChannelConversionAllowed(true);
        result = inBuilder.openStream(recordStream_);
        if (result != oboe::Result::OK || !recordStream_) {
            LOGE("Failed to open input stream: %s", oboe::convertToText(result));
            latencyTuner_.reset();
            playStream_->close();
            playStream_.reset();
            return result;
        }
    }

    setSharedInputStream(recordStream_);
    setSharedOutputStream(playStream_);

    result = start();
    if (result != oboe::Result::OK) {
        LOGE("FullDuplexStream::start failed: %s", oboe::convertToText(result));
        closeStreamsLocked();
        return result;
    }

    LOGI("Chune v2.0 Oboe ADPF streams started: %d Hz, burst=%d, outMode=%d, inPreset=%d",
         sampleRate, burst, static_cast<int>(playStream_->getPerformanceMode()),
         static_cast<int>(inputPreset));
    updateLatencyAndXRunsLocked();
    return oboe::Result::OK;
}

void OboeAudioEngine::closeStreamsLocked() {
    stop();
    latencyTuner_.reset();

    if (playStream_) {
        playStream_->stop();
        playStream_->close();
        playStream_.reset();
    }
    if (recordStream_) {
        recordStream_->stop();
        recordStream_->close();
        recordStream_.reset();
    }
    std::shared_ptr<oboe::AudioStream> nullStream;
    setSharedInputStream(nullStream);
    setSharedOutputStream(nullStream);
}

void OboeAudioEngine::pollHardwareDiagnostics() {
    // Poll hardware timestamp latency & XRun counts roughly twice per second from UI thread
    // (safe & non-blocking: uses try_lock and never stalls real-time audio callback!)
    if ((diagDivider_.fetch_add(1, std::memory_order_relaxed) & 31U) != 0U) {
        return;
    }
    std::unique_lock<std::mutex> lock(streamLock_, std::try_to_lock);
    if (!lock.owns_lock() || !isRunning_.load(std::memory_order_acquire)) {
        return;
    }
    updateLatencyAndXRunsLocked();
}

void OboeAudioEngine::updateLatencyAndXRunsLocked() {
    if (!playStream_) return;

    int32_t xruns = 0;
    auto outXr = playStream_->getXRunCount();
    if (outXr) xruns += outXr.value();
    if (recordStream_) {
        auto inXr = recordStream_->getXRunCount();
        if (inXr) xruns += inXr.value();
    }
    totalXRuns_.store(xruns, std::memory_order_relaxed);

    auto outLatRes = playStream_->calculateLatencyMillis();
    const double sr = static_cast<double>(std::max(activeSampleRate_.load(), 8000));
    double inMs = (static_cast<double>(framesPerBurst_.load()) * 1.5 / sr) * 1000.0;
    if (recordStream_) {
        auto inLatRes = recordStream_->calculateLatencyMillis();
        if (inLatRes && inLatRes.value() > 0.2 && inLatRes.value() < 250.0) {
            inMs = inLatRes.value();
        }
    }
    // DSP internal lookback: 5.3 ms Bark denoiser + 10.0 ms PSOLA center tap = ~15.3 ms
    const double dspLookbackMs = dspPipeline_.isDenoiserEnabled() ? 15.3 : 10.0;

    if (outLatRes && outLatRes.value() > 0.5 && outLatRes.value() < 400.0) {
        const double outMs = outLatRes.value();
        const double totalRoundTripMs = outMs + inMs + dspLookbackMs;
        estimatedLatencyMs_.store(outMs + inMs, std::memory_order_relaxed);
        dspPipeline_.setRoundTripLatencyMs(static_cast<float>(totalRoundTripMs));
    } else {
        const double fallbackIoMs = (static_cast<double>(framesPerBurst_.load()) * 3.5 / sr) * 1000.0 + 4.0;
        estimatedLatencyMs_.store(fallbackIoMs, std::memory_order_relaxed);
        dspPipeline_.setRoundTripLatencyMs(static_cast<float>(fallbackIoMs + dspLookbackMs));
    }
}

oboe::DataCallbackResult OboeAudioEngine::onBothStreamsReady(
    const void* inputData,
    int numInputFrames,
    void* outputData,
    int numOutputFrames) {

    const auto* inFloats = static_cast<const float*>(inputData);
    auto* outFloats = static_cast<float*>(outputData);

    const int32_t inChannels = getInputStream() ? getInputStream()->getChannelCount() : 1;
    const int32_t outChannels = getOutputStream() ? getOutputStream()->getChannelCount() : 2;

    dspPipeline_.processFullDuplex(
        inFloats,
        inChannels,
        numInputFrames,
        outFloats,
        outChannels,
        numOutputFrames);

    // Dynamically tune AAudio burst buffer size if any hardware XRun occurred
    if (latencyTuner_) {
        latencyTuner_->tune();
    }

    return oboe::DataCallbackResult::Continue;
}

void OboeAudioEngine::onErrorBeforeClose(oboe::AudioStream* oboeStream, oboe::Result error) {
    LOGW("Stream error before close (%s): %s",
         oboe::convertToText(oboeStream->getDirection()),
         oboe::convertToText(error));
}

void OboeAudioEngine::onErrorAfterClose(oboe::AudioStream* /*oboeStream*/, oboe::Result error) {
    LOGW("Stream error after close: %s", oboe::convertToText(error));
    if (error == oboe::Result::ErrorDisconnected) {
        if (!disconnectingRecoveryActive_.exchange(true, std::memory_order_acq_rel)) {
            std::thread([this]() {
                LOGI("Audio hardware route changed (ErrorDisconnected) — restarting Chune streams");
                restartEngine();
                disconnectingRecoveryActive_.store(false, std::memory_order_release);
            }).detach();
        }
    }
}

} // namespace chune::audio
