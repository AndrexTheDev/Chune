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

    // Tune output buffer size to 2 bursts for glitch-free ultra-low latency
    const int32_t burst = playStream_->getFramesPerBurst();
    if (burst > 0) {
        playStream_->setBufferSizeInFrames(burst * 2);
    }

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
        ->setBufferCapacityInFrames(playStream_->getBufferCapacityInFrames() * 2);

    const int32_t inDev = recordingDeviceId_.load(std::memory_order_acquire);
    if (inDev != oboe::kUnspecified && inDev > 0) {
        inBuilder.setDeviceId(inDev);
    }

    result = inBuilder.openStream(recordStream_);
    if (result != oboe::Result::OK || !recordStream_) {
        LOGW("Mono Exclusive input open returned %s; retrying with unspecified channel/shared fallback",
             oboe::convertToText(result));
        inBuilder.setSharingMode(oboe::SharingMode::Shared)
            ->setChannelConversionAllowed(true);
        result = inBuilder.openStream(recordStream_);
        if (result != oboe::Result::OK || !recordStream_) {
            LOGE("Failed to open input stream: %s", oboe::convertToText(result));
            playStream_->close();
            playStream_.reset();
            return result;
        }
    }

    setSharedInputStream(recordStream_);
    setSharedOutputStream(playStream_);

    result = start(); // FullDuplexStream::start() starts input then output
    if (result != oboe::Result::OK) {
        LOGE("FullDuplexStream::start failed: %s", oboe::convertToText(result));
        closeStreamsLocked();
        return result;
    }

    LOGI("Chune Oboe streams started: %d Hz, burst=%d, outMode=%d, inPreset=%d",
         sampleRate, burst, static_cast<int>(playStream_->getPerformanceMode()),
         static_cast<int>(inputPreset));
    updateLatencyEstimate();
    return oboe::Result::OK;
}

void OboeAudioEngine::closeStreamsLocked() {
    stop(); // FullDuplexStream::stop()

    // Always close output stream BEFORE input stream so output callback cannot read closed input!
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

void OboeAudioEngine::updateLatencyEstimate() {
    if (!playStream_) return;
    auto latRes = playStream_->calculateLatencyMillis();
    if (latRes) {
        // Output hardware latency + ~1.5 bursts input cushion + 10ms PSOLA lookback
        const double outMs = latRes.value();
        const double sr = static_cast<double>(std::max(activeSampleRate_.load(), 8000));
        const double inMs = (static_cast<double>(framesPerBurst_.load()) * 1.5 / sr) * 1000.0;
        estimatedLatencyMs_.store(outMs + inMs, std::memory_order_relaxed);
    } else {
        const double sr = static_cast<double>(std::max(activeSampleRate_.load(), 8000));
        const double fallbackMs = (static_cast<double>(framesPerBurst_.load()) * 3.5 / sr) * 1000.0 + 4.0;
        estimatedLatencyMs_.store(fallbackMs, std::memory_order_relaxed);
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

    // Refresh hardware timestamp latency estimate roughly once per second
    const uint32_t count = callbackCounter_.fetch_add(1, std::memory_order_relaxed);
    if ((count & 255U) == 128U) {
        updateLatencyEstimate();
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
        // Spawn detached recovery thread (never block Oboe's internal callback thread!)
        std::thread([this]() {
            LOGI("Audio hardware route changed (ErrorDisconnected) — restarting Chune streams");
            restartEngine();
        }).detach();
    }
}

} // namespace chune::audio
