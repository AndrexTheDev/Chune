#include "BarkSpectralDenoiser.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace chune::dsp {

void BarkSpectralDenoiser::prepare(float sampleRate) {
    sampleRate_ = (sampleRate > 8000.0f) ? sampleRate : 48000.0f;
    const float frameRate = sampleRate_ / static_cast<float>(kHopSize);
    // Preserve the existing 48 kHz behavior (0.25/0.72 old-gain weights per hop)
    // while keeping attack/release timing in milliseconds at other rates.
    constexpr float kAttackMs = 3.85f;
    constexpr float kReleaseMs = 15.4f;
    gainAttackCoeff_ = calcOnePoleCoeff(kAttackMs, frameRate);
    gainReleaseCoeff_ = calcOnePoleCoeff(kReleaseMs, frameRate);
    // Keep noise-floor tracking time constants stable across sample rates as well.
    noiseFloorFastUpCoeff_ = calcOnePoleCoeff(664.0f, frameRate);
    noiseFloorSlowUpCoeff_ = calcOnePoleCoeff(130.6f, frameRate);
    noiseFloorDownCoeff_ = calcOnePoleCoeff(18.54f, frameRate);
    noiseFloorSingingDownCoeff_ = calcOnePoleCoeff(32.82f, frameRate);
    const int32_t fastAdaptFrameCount = std::max(1, static_cast<int32_t>(std::round(
        7.0f * frameRate / (48000.0f / static_cast<float>(kHopSize)))));
    ambientAdaptFramesBeforeFastUp_ = fastAdaptFrameCount - 1;
    voicedHangoverFrames_ = std::max(1.0f, 45.0f * frameRate / 1000.0f);

    sqrtHannWindow_.resize(kFftSize);
    for (int32_t n = 0; n < kFftSize; ++n) {
        // Periodic Hann window whose square sums to 1.0 identically at 50% overlap (COLA)
        const float hann = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(n) / static_cast<float>(kFftSize)));
        sqrtHannWindow_[n] = std::sqrt(std::max(hann, 0.0f));
    }

    inFifo_.assign(kFftSize, 0.0f);
    outAccum_.assign(kFftSize, 0.0f);
    outReady_.assign(kHopSize, 0.0f);
    fftEngine_.init(kFftSize);
    fftRe_.assign(kFftSize, 0.0f);
    fftIm_.assign(kFftSize, 0.0f);
    binGains_.assign(kNumBins, 1.0f);

    // Compute psychoacoustic 24-Bark band bin boundaries from 0 Hz up to Nyquist
    constexpr float kBarkEdgesHz[kNumBarkBands + 1] = {
        0.0f, 100.0f, 200.0f, 300.0f, 400.0f, 510.0f, 630.0f, 770.0f, 920.0f,
        1080.0f, 1270.0f, 1480.0f, 1720.0f, 2000.0f, 2320.0f, 2700.0f, 3150.0f,
        3700.0f, 4400.0f, 5300.0f, 6400.0f, 7700.0f, 9500.0f, 12000.0f, 24000.0f
    };

    const float binHz = sampleRate_ / static_cast<float>(kFftSize);
    barkBinEdges_[0] = 0;
    for (int32_t b = 1; b < kNumBarkBands; ++b) {
        const int32_t idx = static_cast<int32_t>(std::round(kBarkEdgesHz[b] / binHz));
        barkBinEdges_[b] = std::max(barkBinEdges_[b - 1] + 1, std::min(idx, kNumBins - (kNumBarkBands - b)));
    }
    barkBinEdges_[kNumBarkBands] = kNumBins;

    reset();
}

void BarkSpectralDenoiser::reset() {
    std::fill(inFifo_.begin(), inFifo_.end(), 0.0f);
    std::fill(outAccum_.begin(), outAccum_.end(), 0.0f);
    std::fill(outReady_.begin(), outReady_.end(), 0.0f);
    fifoCount_ = 0;
    outReadPos_ = 0;
    noiseInitialized_ = false;
    unvoicedFrameCount_ = 0;
    voicedFrameCount_ = 0;
    noiseFloorBark_.fill(1e-6f);
    smoothedGainBark_.fill(1.0f);
    std::fill(binGains_.begin(), binGains_.end(), 1.0f);
}

void BarkSpectralDenoiser::process(float* samples, int32_t numFrames, bool isVoicedSinging) {
    if (!samples || numFrames <= 0) return;
    if (!enabled_ || suppressionAmount_ < 0.02f) {
        return;
    }

    for (int32_t i = 0; i < numFrames; ++i) {
        const float inSample = samples[i];
        // Read ready output sample from previous overlap-add hop (5.3 ms STFT latency @ 48 kHz)
        samples[i] = outReady_[outReadPos_];

        // Push into sliding input FIFO at position (kHopSize + fifoCount_)
        inFifo_[kHopSize + fifoCount_] = inSample;
        fifoCount_++;
        outReadPos_++;

        if (fifoCount_ >= kHopSize) {
            processStftFrame(isVoicedSinging);

            // Shift input FIFO left by kHopSize
            std::memmove(inFifo_.data(), inFifo_.data() + kHopSize, kHopSize * sizeof(float));
            fifoCount_ = 0;
            outReadPos_ = 0;
        }
    }
}

void BarkSpectralDenoiser::processStftFrame(bool isVoicedSinging) {
    float framePower = 0.0f;
    for (int32_t n = 0; n < kFftSize; ++n) {
        const float w = inFifo_[n] * sqrtHannWindow_[n];
        fftRe_[n] = w;
        fftIm_[n] = 0.0f;
        framePower += w * w;
    }
    framePower /= static_cast<float>(kFftSize);

    fftEngine_.transformComplex(fftRe_.data(), fftIm_.data(), false);

    // Compute power per Bark critical band
    std::array<float, kNumBarkBands> bandPower{};
    for (int32_t b = 0; b < kNumBarkBands; ++b) {
        const int32_t startBin = barkBinEdges_[b];
        const int32_t endBin = barkBinEdges_[b + 1];
        float sum = 0.0f;
        for (int32_t k = startBin; k < endBin; ++k) {
            sum += fftRe_[k] * fftRe_[k] + fftIm_[k] * fftIm_[k];
        }
        bandPower[b] = sum / static_cast<float>(std::max(endBin - startBin, 1));
    }

    // Singing-safe noise floor tracker:
    // Smooth the external voiced/unvoiced indication into a frame-rate-aware hangover so brief
    // detector dropouts at note tails do not immediately let the noise estimate chase the voice.
    if (isVoicedSinging) {
        voicedFrameCount_ = static_cast<int32_t>(std::ceil(voicedHangoverFrames_));
    } else if (voicedFrameCount_ > 0) {
        --voicedFrameCount_;
    }
    const bool voiceProtected = isVoicedSinging || voicedFrameCount_ > 0;
    // Initialize conservatively on low-energy ambient frames; NEVER raise noise floor during singing.
    const bool quietAmbient = !voiceProtected && (framePower < 0.0008f);
    if (!noiseInitialized_ && quietAmbient) {
        for (int32_t b = 0; b < kNumBarkBands; ++b) {
            noiseFloorBark_[b] = std::max(bandPower[b] * 1.15f, 1e-8f);
        }
        noiseInitialized_ = true;
    } else if (noiseInitialized_) {
        if (quietAmbient) {
            unvoicedFrameCount_++;
            const float upCoeff = (unvoicedFrameCount_ > ambientAdaptFramesBeforeFastUp_)
                ? noiseFloorSlowUpCoeff_ : noiseFloorFastUpCoeff_;
            for (int32_t b = 0; b < kNumBarkBands; ++b) {
                if (bandPower[b] < noiseFloorBark_[b]) {
                    // Track quieter room tone promptly, with the same time constant at every rate.
                    noiseFloorBark_[b] = noiseFloorDownCoeff_ * noiseFloorBark_[b] +
                                         (1.0f - noiseFloorDownCoeff_) * bandPower[b];
                } else {
                    // Slow upward adaptation only during confirmed non-singing ambient pauses.
                    noiseFloorBark_[b] = upCoeff * noiseFloorBark_[b] +
                                         (1.0f - upCoeff) * bandPower[b];
                }
            }
        } else {
            unvoicedFrameCount_ = 0;
            // During voiced audio and its short detector hangover, only track lower minima.
            for (int32_t b = 0; b < kNumBarkBands; ++b) {
                if (bandPower[b] < noiseFloorBark_[b]) {
                    noiseFloorBark_[b] = noiseFloorSingingDownCoeff_ * noiseFloorBark_[b] +
                                         (1.0f - noiseFloorSingingDownCoeff_) * bandPower[b];
                }
            }
        }
    }

    // Wiener gain computation with musical floor (-13 dB max attenuation so breaths stay natural)
    const float minGain = 1.0f - 0.78f * suppressionAmount_; // e.g., ~0.49 (-6.2dB) to 0.22 (-13dB)
    const float oversubtract = 1.0f + 0.9f * suppressionAmount_;

    for (int32_t b = 0; b < kNumBarkBands; ++b) {
        const float noise = std::max(noiseFloorBark_[b] * oversubtract, 1e-9f);
        const float postSnr = std::max(bandPower[b] - noise, 0.0f);
        const float wiener = postSnr / (postSnr + noise);
        // Protect core vocal fundamental & warmth bands (Bands 1..8: 100 Hz .. 1.1 kHz) while singing
        const float singingBoost = (isVoicedSinging && b >= 1 && b <= 10) ? 0.30f : 0.0f;
        const float targetGain = clampf(wiener + singingBoost, minGain, 1.0f);

        // Fast attack (open immediately on consonant/note onset), smooth release (no musical birdies)
        const float smooth = (targetGain > smoothedGainBark_[b])
            ? gainAttackCoeff_ : gainReleaseCoeff_;
        smoothedGainBark_[b] = smooth * smoothedGainBark_[b] + (1.0f - smooth) * targetGain;
    }

    // Smoothly interpolate Bark gains onto linear FFT bins
    for (int32_t b = 0; b < kNumBarkBands; ++b) {
        const int32_t startBin = barkBinEdges_[b];
        const int32_t endBin = barkBinEdges_[b + 1];
        const float gCurr = smoothedGainBark_[b];
        const float gNext = smoothedGainBark_[std::min(b + 1, kNumBarkBands - 1)];
        const float invSpan = 1.0f / static_cast<float>(std::max(endBin - startBin, 1));
        for (int32_t k = startBin; k < endBin; ++k) {
            const float t = static_cast<float>(k - startBin) * invSpan;
            binGains_[k] = gCurr + t * (gNext - gCurr);
        }
    }

    // Apply zero-phase real gains to positive & conjugate negative frequency bins
    fftRe_[0] *= binGains_[0];
    fftIm_[0] = 0.0f;
    fftRe_[kFftSize / 2] *= binGains_[kNumBins - 1];
    fftIm_[kFftSize / 2] = 0.0f;

    for (int32_t k = 1; k < kFftSize / 2; ++k) {
        const float g = binGains_[k];
        fftRe_[k] *= g;
        fftIm_[k] *= g;
        fftRe_[kFftSize - k] = fftRe_[k];
        fftIm_[kFftSize - k] = -fftIm_[k];
    }

    fftEngine_.transformComplex(fftRe_.data(), fftIm_.data(), true);

    // Synthesis sqrt-Hann window + 50% COLA overlap-add
    for (int32_t n = 0; n < kFftSize; ++n) {
        outAccum_[n] += fftRe_[n] * sqrtHannWindow_[n];
    }

    std::memcpy(outReady_.data(), outAccum_.data(), kHopSize * sizeof(float));
    std::memmove(outAccum_.data(), outAccum_.data() + kHopSize, kHopSize * sizeof(float));
    std::memset(outAccum_.data() + kHopSize, 0, kHopSize * sizeof(float));
}

} // namespace chune::dsp
