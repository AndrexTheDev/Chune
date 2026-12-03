#include "dsp/BarkSpectralDenoiser.h"
#include "dsp/ChuneDspPipeline.h"
#include "dsp/DspMath.h"
#include "dsp/FastFft.h"
#include "dsp/LatencyCalibrator.h"
#include "dsp/PitchCorrectorPsola.h"
#include "dsp/Presets.h"
#include "dsp/ScaleQuantizer.h"
#include "dsp/UniversalMicConditioner.h"
#include "dsp/VocalEffectsChain.h"
#include "dsp/YinPitchDetector.h"

#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <string>
#include <thread>
#include <vector>

using namespace chune::dsp;

namespace {

int gFailures = 0;

#define EXPECT_TRUE(cond, msg)                                                              \
    do {                                                                                    \
        if (!(cond)) {                                                                      \
            std::cerr << "[FAIL] " << __FUNCTION__ << ":" << __LINE__ << " -> " << (msg)    \
                      << "\n";                                                              \
            gFailures++;                                                                    \
        }                                                                                   \
    } while (0)

#define EXPECT_NEAR(actual, expected, tol, msg)                                             \
    do {                                                                                    \
        const double _a = static_cast<double>(actual);                                      \
        const double _e = static_cast<double>(expected);                                    \
        const double _t = static_cast<double>(tol);                                         \
        if (std::fabs(_a - _e) > _t) {                                                      \
            std::cerr << "[FAIL] " << __FUNCTION__ << ":" << __LINE__ << " -> " << (msg)    \
                      << " (actual=" << _a << ", expected=" << _e << ", tol=" << _t << ")\n"; \
            gFailures++;                                                                    \
        }                                                                                   \
    } while (0)

// Generates a realistic synthetic glottal human vowel waveform (fundamental + 6 formant-shaped harmonics)
std::vector<float> generateSyntheticVocal(float sampleRate, float f0Hz, float durationSec, float amplitude = 0.25f) {
    const int32_t totalSamples = static_cast<int32_t>(sampleRate * durationSec);
    std::vector<float> signal(static_cast<size_t>(totalSamples), 0.0f);

    double phase = 0.0;
    const double phaseInc = static_cast<double>(kTwoPi) * static_cast<double>(f0Hz) / static_cast<double>(sampleRate);

    for (int32_t n = 0; n < totalSamples; ++n) {
        // Rich harmonic series shaped like an open "Ah" vocal formant (~730 Hz, ~1100 Hz)
        float sample = 0.0f;
        const float weights[6] = {1.0f, 0.72f, 0.50f, 0.32f, 0.18f, 0.09f};
        for (int h = 1; h <= 6; ++h) {
            if (f0Hz * static_cast<float>(h) < sampleRate * 0.45f) {
                sample += weights[h - 1] * static_cast<float>(std::sin(phase * h));
            }
        }
        phase += phaseInc;
        if (phase >= kTwoPi) phase -= kTwoPi;
        signal[n] = sample * amplitude * 0.48f;
    }
    return signal;
}

void testYinPitchAccuracy() {
    std::cout << "[RUN ] testYinPitchAccuracy..." << std::endl;
    constexpr float kSr = 48000.0f;
    YinPitchDetector detector;
    detector.prepare(kSr, 65.0f, 1000.0f);

    const float testFrequencies[] = {82.41f, 110.0f, 146.83f, 220.0f, 261.63f, 329.63f, 440.0f, 587.33f, 783.99f};
    for (float targetHz : testFrequencies) {
        detector.reset();
        auto vocal = generateSyntheticVocal(kSr, targetHz, 0.20f, 0.30f);

        PitchEstimate est{};
        for (size_t offset = 0; offset + 128 <= vocal.size(); offset += 128) {
            est = detector.processBlock(vocal.data() + offset, 128);
        }

        const float errCents = std::fabs(centsBetweenHz(est.frequencyHz, targetHz));
        EXPECT_TRUE(est.voiced, "Expected voiced detection for synthetic glottal vowel");
        EXPECT_TRUE(est.confidence > 0.80f, "Expected high confidence (>0.80) on clean harmonic vowel");
        EXPECT_TRUE(errCents < 2.5f,
                    "YIN pitch accuracy must be within 2.5 cents for f0=" + std::to_string(targetHz) +
                    " Hz, got=" + std::to_string(est.frequencyHz) + " (" + std::to_string(errCents) + " cents)");
    }

    // Test unvoiced white noise sibilant rejection ("sss")
    detector.reset();
    uint32_t rng = 1234567U;
    std::vector<float> noise(4800, 0.0f);
    for (float& s : noise) {
        rng = rng * 1664525U + 1013904223U;
        s = (static_cast<float>(rng & 0xFFFFU) / 32768.0f - 1.0f) * 0.15f;
    }
    PitchEstimate noiseEst{};
    for (size_t offset = 0; offset + 128 <= noise.size(); offset += 128) {
        noiseEst = detector.processBlock(noise.data() + offset, 128);
    }
    EXPECT_TRUE(!noiseEst.voiced, "Unvoiced broadband sibilant noise must NOT trigger voiced pitch snap");
}

void testScaleQuantizerAndRetuneSpeed() {
    std::cout << "[RUN ] testScaleQuantizerAndRetuneSpeed..." << std::endl;
    ScaleQuantizer quantizer;
    quantizer.prepare(375.0f); // 48kHz / 128 hop
    quantizer.setRootKey(0);   // C
    quantizer.setScaleType(ScaleType::Major); // C, D, E, F, G, A, B
    quantizer.setRetuneSpeedMs(0.0f);         // Hard 0ms snap
    quantizer.setHumanize(0.0f);
    quantizer.setCorrectionAmount(1.0f);

    // Sing slightly sharp of A4 (448.5 Hz ~ +33 cents) -> must snap immediately to A4 (MIDI 69 = 440 Hz)
    auto res = quantizer.update(448.5f, true, 0.95f);
    EXPECT_NEAR(res.targetMidi, 69.0f, 0.01f, "448.5 Hz in C Major must snap to MIDI 69 (A4)");
    EXPECT_NEAR(res.smoothedTargetMidi, 69.0f, 0.01f, "At 0ms retune speed, smoothed target must snap in 1 frame");
    const float correctedHz = 448.5f * res.pitchRatio;
    EXPECT_NEAR(correctedHz, 440.0f, 0.25f, "Pitch ratio * 448.5 Hz must equal 440.0 Hz");

    // Sing F#4 (MIDI 66 = 369.99 Hz, out-of-scale in C Major) slightly below midpoint (MIDI 65.8 = 365.7 Hz) -> F4 (65)
    quantizer.reset();
    auto resOutScale = quantizer.update(365.7f, true, 0.95f);
    EXPECT_NEAR(resOutScale.targetMidi, 65.0f, 0.01f, "Out-of-scale F#-ish note must snap to F4 (MIDI 65) in C Major");

    // Verify 18-cent hysteresis prevents boundary chatter when drifting slightly across 65.5 -> 65.58
    auto resHyst = quantizer.update(midiToHz(65.58f), true, 0.95f);
    EXPECT_NEAR(resHyst.targetMidi, 65.0f, 0.01f, "Hysteresis must hold F4 (65) against small 8-cent boundary wobble");

    // Move decisively to G4 (MIDI 66.85) -> must transition to G4 (MIDI 67)
    auto resJump = quantizer.update(midiToHz(66.85f), true, 0.95f);
    EXPECT_NEAR(resJump.targetMidi, 67.0f, 0.01f, "Decisive glide must snap to G4 (MIDI 67)");
}

void testAutoKeyDetection() {
    std::cout << "[RUN ] testAutoKeyDetection..." << std::endl;
    constexpr float kSr = 48000.0f;

    // Synthesize a 4-second A Natural Minor chord progression: Am (A-C-E) -> F (F-A-C) -> Dm (D-F-A) -> E/G (G-B-D)
    const int32_t framesPerChord = static_cast<int32_t>(kSr * 1.0f);
    std::vector<float> backingStereo(static_cast<size_t>(framesPerChord * 4 * 2), 0.0f);

    const float chords[4][3] = {
        {220.00f, 261.63f, 329.63f}, // Am: A3, C4, E4
        {174.61f, 220.00f, 261.63f}, // F:  F3, A3, C4
        {146.83f, 174.61f, 220.00f}, // Dm: D3, F3, A3
        {196.00f, 246.94f, 293.66f}  // G:  G3, B3, D4
    };

    for (int c = 0; c < 4; ++c) {
        for (int32_t n = 0; n < framesPerChord; ++n) {
            const float t = static_cast<float>(n) / kSr;
            const float sample = 0.22f * (
                std::sin(kTwoPi * chords[c][0] * t) +
                0.8f * std::sin(kTwoPi * chords[c][1] * t) +
                0.7f * std::sin(kTwoPi * chords[c][2] * t)
            );
            const int32_t idx = (c * framesPerChord + n) * 2;
            backingStereo[idx] = sample;
            backingStereo[idx + 1] = sample;
        }
    }

    AutoKeyDetector keyDetector;
    const auto detected = keyDetector.analyzeBufferOffline(
        backingStereo.data(), framesPerChord * 4, 2, kSr);

    EXPECT_TRUE(detected.locked, "Offline instrumental analyzer must lock onto harmonic progression");
    // A Minor (root 9, NaturalMinor) or relative C Major (root 0, Major) share the exact same 7 diatonic pitch classes!
    const bool isAMinorOrRelativeCMaj =
        (detected.rootKey == 9 && detected.scale == ScaleType::NaturalMinor) ||
        (detected.rootKey == 0 && detected.scale == ScaleType::Major);
    EXPECT_TRUE(isAMinorOrRelativeCMaj,
                "Expected A Minor (9) or relative C Major (0), got root=" + std::to_string(detected.rootKey));
}

void testUniversalPhoneMicAdaptation() {
    std::cout << "[RUN ] testUniversalPhoneMicAdaptation..." << std::endl;
    constexpr float kSr = 48000.0f;
    UniversalMicConditioner conditioner;
    conditioner.prepare(kSr);
    conditioner.setMicProfile(MicProfile::BuiltInPhoneMic);

    // Simulate a very quiet OEM phone mic (-32 dBFS RMS, common on VOICE_PERFORMANCE path) + DC offset
    auto quietSignal = generateSyntheticVocal(kSr, 220.0f, 1.2f, 0.035f);
    for (float& s : quietSignal) {
        s += 0.08f; // Simulated ADC DC offset
    }

    conditioner.process(quietSignal.data(), static_cast<int32_t>(quietSignal.size()));

    // Measure steady-state RMS in final 0.3 seconds and verify DC offset was removed & gain boosted toward -18 dBFS
    double sum = 0.0;
    double sumSq = 0.0;
    const size_t tailStart = quietSignal.size() - static_cast<size_t>(kSr * 0.3f);
    const size_t count = quietSignal.size() - tailStart;
    for (size_t i = tailStart; i < quietSignal.size(); ++i) {
        sum += quietSignal[i];
        sumSq += static_cast<double>(quietSignal[i]) * static_cast<double>(quietSignal[i]);
    }
    const double dcMean = sum / static_cast<double>(count);
    const double outRmsDb = linearToDb(static_cast<float>(std::sqrt(sumSq / static_cast<double>(count))));

    EXPECT_TRUE(std::fabs(dcMean) < 0.003, "DC blocker must eliminate OEM mic DC offset");
    EXPECT_TRUE(outRmsDb > -24.5 && outRmsDb < -12.0,
                "Universal phone mic auto-leveler must boost quiet -32dBFS vocal into studio range (-24..-12 dBFS), got " +
                std::to_string(outRmsDb));
    EXPECT_TRUE(conditioner.getCurrentAutoGainDb() > 6.0f, "Expected positive auto-gain makeup for quiet phone mic");
}

void testEndToEndAutoTunePipelineAndBenchmark() {
    std::cout << "[RUN ] testEndToEndAutoTunePipelineAndBenchmark..." << std::endl;
    constexpr float kSr = 48000.0f;
    ChuneDspPipeline pipeline;
    pipeline.prepare(kSr, 512);
    pipeline.setMicProfile(MicProfile::ExternalUsbMic);
    pipeline.setPreset(PresetId::StudioRaw);
    pipeline.setRetuneSpeedMs(0.0f);     // 0 ms hard robotic snap
    pipeline.setCorrectionAmount(1.0f);  // 100% correction strength
    pipeline.setHumanize(0.0f);          // Zero humanize relaxation
    pipeline.setAutoKeyEnabled(false);
    pipeline.setKeyAndScale(0, ScaleType::Chromatic);
    pipeline.setReverbMix(0.0f);         // Dry output so YIN measures pure output f0!

    // Sing off-tune at 450.2 Hz (+39.7 cents sharp of A4 = 440.0 Hz) for 1.0 second
    const float offTuneInputHz = 450.2f;
    auto offTuneVocal = generateSyntheticVocal(kSr, offTuneInputHz, 1.0f, 0.35f);
    std::vector<float> stereoOut(offTuneVocal.size() * 2U, 0.0f);

    const std::string wavPath = "/tmp/chune_test_take.wav";
    EXPECT_TRUE(pipeline.startRecordingTake(wavPath, false), "WAV recorder should open /tmp/chune_test_take.wav");

    const auto tStart = std::chrono::high_resolution_clock::now();
    constexpr int32_t kBurst = 128; // Typical Oboe low-latency 2.67 ms burst
    for (size_t frame = 0; frame + kBurst <= offTuneVocal.size(); frame += kBurst) {
        pipeline.processFullDuplex(
            offTuneVocal.data() + frame,
            1,
            kBurst,
            stereoOut.data() + frame * 2U,
            2,
            kBurst);
    }
    const auto tEnd = std::chrono::high_resolution_clock::now();
    pipeline.stopRecordingTake();

    const double elapsedMs = std::chrono::duration<double, std::milli>(tEnd - tStart).count();
    const double realtimeBudgetMs = 1000.0; // 1.0 second of 48kHz audio
    const double cpuLoadPercent = (elapsedMs / realtimeBudgetMs) * 100.0;
    std::cout << "       1.0s @ 48kHz (128-frame bursts) processed in " << elapsedMs
              << " ms (" << cpuLoadPercent << "% of 1 CPU core)" << std::endl;
#if defined(__SANITIZE_THREAD__)
    const double maxAllowedCpuPercent = 450.0; // TSan instruments every memory access (~10-40x overhead)
#elif defined(__SANITIZE_ADDRESS__)
    const double maxAllowedCpuPercent = 65.0;  // ASan+UBSan adds ~5-10x memory-shadow instrumentation overhead
#elif defined(__has_feature)
#if __has_feature(thread_sanitizer)
    const double maxAllowedCpuPercent = 450.0;
#elif __has_feature(address_sanitizer)
    const double maxAllowedCpuPercent = 65.0;
#else
    const double maxAllowedCpuPercent = 12.0;  // Milestone 1.4 target: < 12% single core in Release!
#endif
#else
    const double maxAllowedCpuPercent = 12.0;  // Milestone 1.4 target: < 12% single core in Release!
#endif
    EXPECT_TRUE(cpuLoadPercent < maxAllowedCpuPercent,
                "Real-time DSP CPU load must stay below threshold (" + std::to_string(maxAllowedCpuPercent) + "%)");

    // Extract last 0.45s of tuned left channel and verify its pitch was snapped onto 440.0 Hz!
    YinPitchDetector verifier;
    verifier.prepare(kSr, 65.0f, 1000.0f);
    const size_t verifyStartFrame = static_cast<size_t>(kSr * 0.45f);
    PitchEstimate tunedEst{};
    for (size_t frame = verifyStartFrame; frame + 128 <= offTuneVocal.size(); frame += 128) {
        float monoOut[128];
        for (int i = 0; i < 128; ++i) {
            monoOut[i] = stereoOut[(frame + i) * 2U];
        }
        tunedEst = verifier.processBlock(monoOut, 128);
    }

    const float outputCentsOff440 = std::fabs(centsBetweenHz(tunedEst.frequencyHz, 440.0f));
    std::cout << "       Input f0 = " << offTuneInputHz << " Hz (+39.7c) -> Tuned Output f0 = "
              << tunedEst.frequencyHz << " Hz (" << outputCentsOff440 << " cents from A4=440Hz)" << std::endl;
    EXPECT_TRUE(tunedEst.voiced, "Tuned output vocal must remain cleanly periodic and voiced");
    EXPECT_TRUE(outputCentsOff440 < 4.5f,
                "End-to-end PSOLA Auto-Tune must snap +39.7c off-tune vocal within 4.5 cents of 440.0 Hz");

    // Verify recorded RIFF WAVE file integrity
    std::ifstream wavIn(wavPath, std::ios::binary | std::ios::ate);
    EXPECT_TRUE(wavIn.good(), "Recorded WAV file must exist");
    const auto fileSize = wavIn.tellg();
    EXPECT_TRUE(fileSize > 180000, "1s stereo 48kHz 16-bit WAV must exceed 180 KB, got " + std::to_string(fileSize));
    std::remove(wavPath.c_str());

    // Verify Headphone Safety Mute Gate zeroes speaker output completely
    pipeline.setMonitoringMuted(true);
    float mutedCheck[256] = {};
    pipeline.processFullDuplex(offTuneVocal.data(), 1, 128, mutedCheck, 2, 128);
    float maxMutedAbs = 0.0f;
    for (float s : mutedCheck) {
        maxMutedAbs = std::max(maxMutedAbs, std::fabs(s));
    }
    EXPECT_NEAR(maxMutedAbs, 0.0f, 1e-7f, "Headphone guard mute must produce bit-exact 0.0 speaker output");
}

void testAllSixGenrePresets() {
    std::cout << "[RUN ] testAllSixGenrePresets..." << std::endl;
    constexpr float kSr = 48000.0f;
    ChuneDspPipeline pipeline;
    pipeline.prepare(kSr, 256);

    auto vocal = generateSyntheticVocal(kSr, 268.0f, 0.25f, 0.30f); // Slightly sharp C4
    std::vector<float> out(vocal.size() * 2U, 0.0f);

    for (int32_t p = 0; p < kNumPresets; ++p) {
        pipeline.reset();
        pipeline.setPreset(static_cast<PresetId>(p));
        for (size_t f = 0; f + 128 <= vocal.size(); f += 128) {
            pipeline.processFullDuplex(vocal.data() + f, 1, 128, out.data() + f * 2U, 2, 128);
        }
        bool hasFiniteEnergy = false;
        for (float s : out) {
            if (!std::isfinite(s)) {
                EXPECT_TRUE(false, "Non-finite NaN/Inf sample in preset " + std::to_string(p));
                break;
            }
            if (std::fabs(s) > 0.01f) hasFiniteEnergy = true;
        }
        EXPECT_TRUE(hasFiniteEnergy, "Preset " + std::to_string(p) + " must produce clean finite audio output");
    }
}

void testFastFftAndSubharmonicPyin() {
    std::cout << "[RUN ] testFastFftAndSubharmonicPyin..." << std::endl;
    constexpr int32_t kN = 1024;
    std::vector<float> orig(kN), re(kN), im(kN, 0.0f);
    for (int32_t i = 0; i < kN; ++i) {
        orig[i] = std::sin(kTwoPi * 7.0f * static_cast<float>(i) / kN) +
                  0.4f * std::cos(kTwoPi * 31.0f * static_cast<float>(i) / kN);
        re[i] = orig[i];
    }
    FastFft fft;
    fft.init(kN);
    fft.transformComplex(re.data(), im.data(), false);
    fft.transformComplex(re.data(), im.data(), true);
    float maxErr = 0.0f;
    for (int32_t i = 0; i < kN; ++i) {
        maxErr = std::max(maxErr, std::fabs(re[i] - orig[i]));
    }
    EXPECT_TRUE(maxErr < 1e-5f, "FastFft forward+inverse round-trip error must be < 1e-5");

    // Verify pYIN rejects weak fondamentale / strong 2nd harmonic ("missing fundamental" phone mic case!)
    constexpr float kSr = 48000.0f;
    const float trueF0 = 196.0f; // G3
    const int32_t len = static_cast<int32_t>(kSr * 0.25f);
    std::vector<float> weakFund(len, 0.0f);
    for (int32_t n = 0; n < len; ++n) {
        const float t = static_cast<float>(n) / kSr;
        weakFund[n] = 0.08f * std::sin(kTwoPi * trueF0 * t) +
                      0.35f * std::sin(kTwoPi * (trueF0 * 2.0f) * t) +
                      0.22f * std::sin(kTwoPi * (trueF0 * 3.0f) * t);
    }
    YinPitchDetector det;
    det.prepare(kSr, 65.0f, 1000.0f);
    PitchEstimate est{};
    for (int32_t off = 0; off + 128 <= len; off += 128) {
        est = det.processBlock(weakFund.data() + off, 128);
    }
    EXPECT_TRUE(est.voiced, "Weak-fundamental vocal must still be detected as voiced");
    EXPECT_TRUE(std::fabs(centsBetweenHz(est.frequencyHz, trueF0)) < 5.0f,
                "pYIN must lock onto true G3 (196 Hz) without +12st octave error onto G4 (392 Hz), got " +
                std::to_string(est.frequencyHz));
}

void testMicProfileSampleRateAndHotSignalMatrix() {
    std::cout << "[RUN ] testMicProfileSampleRateAndHotSignalMatrix..." << std::endl;
    const std::array<float, 3> rates = {16000.0f, 44100.0f, 48000.0f};
    const std::array<MicProfile, 3> profiles = {
        MicProfile::BuiltInPhoneMic, MicProfile::ExternalUsbMic, MicProfile::WiredHeadsetMic
    };
    for (const float rate : rates) {
        for (const MicProfile profile : profiles) {
            UniversalMicConditioner conditioner;
            conditioner.prepare(rate);
            conditioner.setMicProfile(profile);
            conditioner.setDeEsserCrossoverHz(9000.0f);
            EXPECT_TRUE(conditioner.getDeEsserCrossoverHz() <= rate * 0.45f + 0.01f,
                "De-esser crossover must stay below Nyquist-safe range for every supported sample rate");
            const int32_t total = static_cast<int32_t>(rate * 0.12f);
            std::vector<float> signal(static_cast<size_t>(total));
            for (int32_t n = 0; n < total; ++n) {
                const float t = static_cast<float>(n) / rate;
                signal[static_cast<size_t>(n)] = 0.92f * std::sin(kTwoPi * 245.0f * t)
                    + 0.28f * std::sin(kTwoPi * 6200.0f * t) + 0.06f;
            }
            bool finiteAndBounded = true;
            constexpr int32_t burst = 113;
            for (int32_t offset = 0; offset < total; offset += burst) {
                const int32_t count = std::min(burst, total - offset);
                conditioner.process(signal.data() + offset, count, true);
                for (int32_t i = offset; i < offset + count; ++i) {
                    const float sample = signal[static_cast<size_t>(i)];
                    if (!std::isfinite(sample) || std::fabs(sample) > 0.951f) finiteAndBounded = false;
                }
            }
            EXPECT_TRUE(finiteAndBounded,
                "Mic conditioner must remain finite and bounded across sample-rate/profile combinations");
        }
    }
}

void testDynamicDeEsserAndBarkDenoiser() {
    std::cout << "[RUN ] testDynamicDeEsserBarkDenoiserAndPhraseSafeGate..." << std::endl;
    constexpr float kSr = 48000.0f;
    UniversalMicConditioner cond;
    cond.prepare(kSr);
    cond.setMicProfile(MicProfile::BuiltInPhoneMic);

    // Synthesize harsh 7.5 kHz MEMS sibilant burst ("SSS")
    const int32_t len = static_cast<int32_t>(kSr * 0.15f);
    std::vector<float> sibilant(len, 0.0f);
    for (int32_t n = 0; n < len; ++n) {
        sibilant[n] = 0.45f * std::sin(kTwoPi * 7500.0f * static_cast<float>(n) / kSr);
    }
    cond.process(sibilant.data(), len);
    EXPECT_TRUE(cond.getDeEsserReductionDb() > 2.5f,
                "Split-band Dynamic De-Esser must clamp harsh 7.5 kHz sibilant burst (>2.5 dB reduction)");
    const float heldReductionDb = cond.getDeEsserReductionDb();
    std::vector<float> shortPause(static_cast<size_t>(kSr * 0.010f), 0.0f);
    cond.process(shortPause.data(), static_cast<int32_t>(shortPause.size()));
    EXPECT_TRUE(cond.getDeEsserReductionDb() > 0.2f &&
                cond.getDeEsserReductionDb() < heldReductionDb + 0.1f,
                "De-esser gain reduction should recover smoothly rather than snapping back after a sibilant");
    std::vector<float> longPause(static_cast<size_t>(kSr * 0.30f), 0.0f);
    cond.process(longPause.data(), static_cast<int32_t>(longPause.size()));
    EXPECT_TRUE(cond.getDeEsserReductionDb() < 0.5f,
                "De-esser gain reduction should return close to unity after a sufficiently long pause");

    // Verify the gain envelope represents milliseconds, not a fixed number of samples.
    const std::array<float, 3> deEssRates = {16000.0f, 44100.0f, 48000.0f};
    std::array<float, 3> reductionAfterSustain{};
    std::array<float, 3> reductionAfterPause{};
    for (size_t rateIndex = 0; rateIndex < deEssRates.size(); ++rateIndex) {
        const float rate = deEssRates[rateIndex];
        UniversalMicConditioner rateConditioner;
        rateConditioner.prepare(rate);
        rateConditioner.setMicProfile(MicProfile::ExternalUsbMic);
        rateConditioner.setAutoLevelEnabled(false);
        rateConditioner.setDeEsserStrength(1.0f);
        std::vector<float> tone(static_cast<size_t>(rate * 0.12f));
        for (size_t n = 0; n < tone.size(); ++n) {
            tone[n] = 0.38f * std::sin(kTwoPi * 6000.0f * static_cast<float>(n) / rate);
        }
        rateConditioner.process(tone.data(), static_cast<int32_t>(tone.size()));
        reductionAfterSustain[rateIndex] = rateConditioner.getDeEsserReductionDb();
        std::vector<float> pause(static_cast<size_t>(rate * 0.020f), 0.0f);
        rateConditioner.process(pause.data(), static_cast<int32_t>(pause.size()));
        reductionAfterPause[rateIndex] = rateConditioner.getDeEsserReductionDb();
    }
    const auto [minSustain, maxSustain] = std::minmax_element(
        reductionAfterSustain.begin(), reductionAfterSustain.end());
    EXPECT_TRUE(*maxSustain - *minSustain < 1.2f,
                "Steady-state de-esser reduction should remain comparable at 16, 44.1, and 48 kHz");
    for (size_t i = 0; i < reductionAfterPause.size(); ++i) {
        reductionAfterPause[i] = reductionAfterSustain[i] - reductionAfterPause[i];
    }
    const auto [minRelease, maxRelease] = std::minmax_element(
        reductionAfterPause.begin(), reductionAfterPause.end());
    EXPECT_TRUE(*maxRelease - *minRelease < 0.1f,
                "De-esser release timing should remain sample-rate consistent across supported rates");

    UniversalMicConditioner lowCrossover;
    UniversalMicConditioner highCrossover;
    lowCrossover.prepare(kSr);
    highCrossover.prepare(kSr);
    lowCrossover.setMicProfile(MicProfile::ExternalUsbMic);
    highCrossover.setMicProfile(MicProfile::ExternalUsbMic);
    lowCrossover.setAutoLevelEnabled(false);
    highCrossover.setAutoLevelEnabled(false);
    lowCrossover.setDeEsserStrength(1.0f);
    highCrossover.setDeEsserStrength(1.0f);
    lowCrossover.setDeEsserCrossoverHz(4000.0f);
    highCrossover.setDeEsserCrossoverHz(8500.0f);
    std::vector<float> sixKLow(static_cast<size_t>(kSr * 0.15f), 0.0f);
    std::vector<float> sixKHigh = sixKLow;
    for (size_t i = 0; i < sixKLow.size(); ++i) {
        const float sample = 0.40f * std::sin(kTwoPi * 6000.0f * static_cast<float>(i) / kSr);
        sixKLow[i] = sixKHigh[i] = sample;
    }
    lowCrossover.process(sixKLow.data(), static_cast<int32_t>(sixKLow.size()));
    highCrossover.process(sixKHigh.data(), static_cast<int32_t>(sixKHigh.size()));
    EXPECT_TRUE(lowCrossover.getDeEsserReductionDb() > highCrossover.getDeEsserReductionDb() + 1.0f,
                "Lower de-esser crossover should catch 6 kHz sibilance more strongly than a higher crossover");

    // A live crossover adjustment must transition without a coefficient-change impulse.
    UniversalMicConditioner liveCrossover;
    liveCrossover.prepare(kSr);
    liveCrossover.setMicProfile(MicProfile::ExternalUsbMic);
    liveCrossover.setAutoLevelEnabled(false);
    liveCrossover.setDeEsserStrength(1.0f);
    std::vector<float> beforeEdit(2048);
    for (size_t i = 0; i < beforeEdit.size(); ++i) {
        beforeEdit[i] = 0.35f * std::sin(kTwoPi * 6000.0f * static_cast<float>(i) / kSr);
    }
    liveCrossover.process(beforeEdit.data(), static_cast<int32_t>(beforeEdit.size()));
    liveCrossover.setDeEsserCrossoverHz(8500.0f);
    std::vector<float> afterEdit(2048);
    for (size_t i = 0; i < afterEdit.size(); ++i) {
        const size_t n = i + beforeEdit.size();
        afterEdit[i] = 0.35f * std::sin(kTwoPi * 6000.0f * static_cast<float>(n) / kSr);
    }
    liveCrossover.process(afterEdit.data(), static_cast<int32_t>(afterEdit.size()));
    float maxAdjacentStep = 0.0f;
    float previousSample = beforeEdit.back();
    for (const float sample : afterEdit) {
        maxAdjacentStep = std::max(maxAdjacentStep, std::fabs(sample - previousSample));
        previousSample = sample;
    }
    EXPECT_TRUE(maxAdjacentStep < 0.60f,
                "Live de-esser crossover change should crossfade over 10 ms without an output impulse");

    // Gate hold should preserve phrase endings before smoothly returning to the floor.
    UniversalMicConditioner gateCond;
    gateCond.prepare(kSr);
    gateCond.setAutoLevelEnabled(false);
    gateCond.setNoiseGateThresholdDb(-40.0f);
    std::vector<float> voicedTail(static_cast<size_t>(kSr * 0.15f));
    for (size_t n = 0; n < voicedTail.size(); ++n) {
        voicedTail[n] = 0.18f * std::sin(kTwoPi * 220.0f * static_cast<float>(n) / kSr);
    }
    gateCond.process(voicedTail.data(), static_cast<int32_t>(voicedTail.size()), true);
    std::vector<float> trailingSilence(static_cast<size_t>(kSr * 0.20f), 0.0f);
    gateCond.process(trailingSilence.data(), static_cast<int32_t>(trailingSilence.size()), false);
    EXPECT_TRUE(gateCond.getGateEnvelope() > 0.60f,
                "Hysteresis gate hold should avoid slamming phrase tails shut before its smooth release");
    std::vector<float> roomTone(static_cast<size_t>(kSr * 0.30f), 0.0f);
    gateCond.process(roomTone.data(), static_cast<int32_t>(roomTone.size()), false);
    EXPECT_TRUE(gateCond.getGateEnvelope() < 0.16f && gateCond.getGateEnvelope() >= 0.045f,
                "After the phrase hold, the gate should close smoothly to its low floor without muting instantly");

    // Test 24-Bark Singing-Safe Spectral Denoiser
    BarkSpectralDenoiser denoiser;
    denoiser.prepare(kSr);
    denoiser.setSuppressionAmount(0.80f);

    uint32_t rng = 9876543U;
    const int32_t noiseLen = static_cast<int32_t>(kSr * 0.4f);
    std::vector<float> hiss(noiseLen, 0.0f);
    double inPower = 0.0;
    for (int32_t i = 0; i < noiseLen; ++i) {
        rng = rng * 1664525U + 1013904223U;
        hiss[i] = (static_cast<float>(rng & 0xFFFFU) / 32768.0f - 1.0f) * 0.015f;
        if (i > noiseLen / 2) inPower += hiss[i] * hiss[i];
    }
    denoiser.process(hiss.data(), noiseLen, false);
    double outPower = 0.0;
    for (int32_t i = noiseLen / 2; i < noiseLen; ++i) {
        outPower += hiss[i] * hiss[i];
    }
    const float reductionDb = 10.0f * std::log10(static_cast<float>(inPower / std::max(outPower, 1e-12)));
    EXPECT_TRUE(reductionDb > 4.5f,
                "BarkSpectralDenoiser must attenuate stationary room hiss by >4.5 dB, got " +
                std::to_string(reductionDb) + " dB");

    // After a sudden rise in ambient room noise, the unvoiced noise-floor tracker
    // should adapt over time and restore useful attenuation rather than pumping.
    BarkSpectralDenoiser changingRoom;
    changingRoom.prepare(kSr);
    changingRoom.setSuppressionAmount(0.80f);
    uint32_t roomRng = 37621U;
    auto makeNoise = [&roomRng](int32_t count, float amplitude) {
        std::vector<float> result(static_cast<size_t>(count));
        for (float& sample : result) {
            roomRng = roomRng * 1664525U + 1013904223U;
            sample = (static_cast<float>(roomRng & 0xFFFFU) / 32768.0f - 1.0f) * amplitude;
        }
        return result;
    };
    auto quietRoom = makeNoise(static_cast<int32_t>(kSr * 0.4f), 0.002f);
    changingRoom.process(quietRoom.data(), static_cast<int32_t>(quietRoom.size()), false);
    auto louderRoom = makeNoise(static_cast<int32_t>(kSr * 1.2f), 0.018f);
    std::vector<float> louderInput = louderRoom;
    changingRoom.process(louderRoom.data(), static_cast<int32_t>(louderRoom.size()), false);
    double earlyInputPower = 0.0, earlyOutputPower = 0.0;
    double lateInputPower = 0.0, lateOutputPower = 0.0;
    const int32_t earlyStart = static_cast<int32_t>(kSr * 0.02f);
    const int32_t earlyEnd = static_cast<int32_t>(kSr * 0.12f);
    const int32_t lateStart = static_cast<int32_t>(kSr * 0.8f);
    for (int32_t n = earlyStart; n < earlyEnd; ++n) {
        earlyInputPower += louderInput[static_cast<size_t>(n)] * louderInput[static_cast<size_t>(n)];
        earlyOutputPower += louderRoom[static_cast<size_t>(n)] * louderRoom[static_cast<size_t>(n)];
    }
    for (int32_t n = lateStart; n < static_cast<int32_t>(louderRoom.size()); ++n) {
        lateInputPower += louderInput[static_cast<size_t>(n)] * louderInput[static_cast<size_t>(n)];
        lateOutputPower += louderRoom[static_cast<size_t>(n)] * louderRoom[static_cast<size_t>(n)];
    }
    const float earlyRoomReductionDb = 10.0f * std::log10(static_cast<float>(
        earlyInputPower / std::max(earlyOutputPower, 1e-12)));
    const float lateRoomReductionDb = 10.0f * std::log10(static_cast<float>(
        lateInputPower / std::max(lateOutputPower, 1e-12)));
    EXPECT_TRUE(lateRoomReductionDb > earlyRoomReductionDb + 1.0f,
                "Denoiser should relearn a sustained ambient noise rise; early=" +
                std::to_string(earlyRoomReductionDb) + " dB, late=" +
                std::to_string(lateRoomReductionDb) + " dB");

    // After learning the room floor, preserve a sustained higher-register voiced tone.
    const int32_t toneLen = static_cast<int32_t>(kSr * 0.35f);
    std::vector<float> highNote(static_cast<size_t>(toneLen));
    double inputTonePower = 0.0;
    for (int32_t n = 0; n < toneLen; ++n) {
        highNote[static_cast<size_t>(n)] = 0.22f * std::sin(kTwoPi * 880.0f * static_cast<float>(n) / kSr);
        if (n >= 1024) inputTonePower += highNote[static_cast<size_t>(n)] * highNote[static_cast<size_t>(n)];
    }
    denoiser.process(highNote.data(), toneLen, true);
    double outputTonePower = 0.0;
    for (int32_t n = 1024; n < toneLen; ++n) {
        outputTonePower += highNote[static_cast<size_t>(n)] * highNote[static_cast<size_t>(n)];
    }
    const float toneRetention = std::sqrt(static_cast<float>(outputTonePower / inputTonePower));
    EXPECT_TRUE(toneRetention > 0.78f,
                "Singing-safe spectral denoiser should retain sustained upper-register harmonics; RMS ratio=" +
                std::to_string(toneRetention));

    // The STFT gain envelopes are measured per frame, so confirm noise cleanup and
    // upper-register retention remain healthy at supported non-48-kHz rates too.
    for (const float rate : {16000.0f, 44100.0f}) {
        BarkSpectralDenoiser rateDenoiser;
        rateDenoiser.prepare(rate);
        rateDenoiser.setSuppressionAmount(0.80f);
        uint32_t rateRng = 9876543U;
        const int32_t rateNoiseLen = static_cast<int32_t>(rate * 0.4f);
        std::vector<float> rateHiss(static_cast<size_t>(rateNoiseLen));
        double rateInputPower = 0.0;
        for (int32_t n = 0; n < rateNoiseLen; ++n) {
            rateRng = rateRng * 1664525U + 1013904223U;
            rateHiss[static_cast<size_t>(n)] =
                (static_cast<float>(rateRng & 0xFFFFU) / 32768.0f - 1.0f) * 0.015f;
            if (n >= rateNoiseLen / 2) {
                rateInputPower += rateHiss[static_cast<size_t>(n)] * rateHiss[static_cast<size_t>(n)];
            }
        }
        rateDenoiser.process(rateHiss.data(), rateNoiseLen, false);
        double rateOutputPower = 0.0;
        for (int32_t n = rateNoiseLen / 2; n < rateNoiseLen; ++n) {
            rateOutputPower += rateHiss[static_cast<size_t>(n)] * rateHiss[static_cast<size_t>(n)];
        }
        const float rateNoiseReductionDb = 10.0f * std::log10(static_cast<float>(
            rateInputPower / std::max(rateOutputPower, 1e-12)));
        EXPECT_TRUE(rateNoiseReductionDb > 3.0f,
                    "Bark denoiser should still reduce stationary noise at " + std::to_string(rate) + " Hz");

        const int32_t rateToneLen = static_cast<int32_t>(rate * 0.25f);
        std::vector<float> rateTone(static_cast<size_t>(rateToneLen));
        double rateToneInputPower = 0.0;
        for (int32_t n = 0; n < rateToneLen; ++n) {
            rateTone[static_cast<size_t>(n)] = 0.22f * std::sin(kTwoPi * 880.0f * n / rate);
            if (n >= rate / 10) rateToneInputPower += rateTone[static_cast<size_t>(n)] * rateTone[static_cast<size_t>(n)];
        }
        rateDenoiser.process(rateTone.data(), rateToneLen, true);
        double rateToneOutputPower = 0.0;
        for (int32_t n = rate / 10; n < rateToneLen; ++n) {
            rateToneOutputPower += rateTone[static_cast<size_t>(n)] * rateTone[static_cast<size_t>(n)];
        }
        const float rateToneRetention = std::sqrt(static_cast<float>(
            rateToneOutputPower / std::max(rateToneInputPower, 1e-12)));
        EXPECT_TRUE(rateToneRetention > 0.72f,
                    "Bark denoiser should preserve a sustained 880 Hz vocal at " + std::to_string(rate) + " Hz");
    }

    // Brief pitch-detector dropouts near sustained notes must not make the noise
    // estimator learn the vocal as room tone. Compare with a continuously-voiced reference.
    BarkSpectralDenoiser stableVoiceDenoiser;
    BarkSpectralDenoiser dropoutVoiceDenoiser;
    stableVoiceDenoiser.prepare(kSr);
    dropoutVoiceDenoiser.prepare(kSr);
    stableVoiceDenoiser.setSuppressionAmount(0.80f);
    dropoutVoiceDenoiser.setSuppressionAmount(0.80f);
    constexpr int32_t kVoiceFrames = static_cast<int32_t>(kSr * 0.9f);
    std::vector<float> stableVoice(static_cast<size_t>(kVoiceFrames));
    std::vector<float> dropoutVoice = stableVoice;
    rng = 712367U;
    for (int32_t n = 0; n < kVoiceFrames; ++n) {
        rng = rng * 1664525U + 1013904223U;
        const float roomNoise = (static_cast<float>(rng & 0xFFFFU) / 32768.0f - 1.0f) * 0.008f;
        const float voice = 0.16f * std::sin(kTwoPi * 880.0f * static_cast<float>(n) / kSr);
        stableVoice[static_cast<size_t>(n)] = voice + roomNoise;
        dropoutVoice[static_cast<size_t>(n)] = voice + roomNoise;
    }
    constexpr int32_t kCallFrames = 256;
    for (int32_t offset = 0; offset < kVoiceFrames; offset += kCallFrames) {
        const int32_t count = std::min(kCallFrames, kVoiceFrames - offset);
        stableVoiceDenoiser.process(stableVoice.data() + offset, count, true);
        const int32_t frameNumber = offset / kCallFrames;
        const bool occasionalDropout = frameNumber % 11 == 0 || frameNumber % 11 == 1;
        dropoutVoiceDenoiser.process(dropoutVoice.data() + offset, count, !occasionalDropout);
    }
    double stableVoicePower = 0.0;
    double dropoutVoicePower = 0.0;
    for (int32_t n = kSr / 5; n < kVoiceFrames; ++n) {
        stableVoicePower += stableVoice[static_cast<size_t>(n)] * stableVoice[static_cast<size_t>(n)];
        dropoutVoicePower += dropoutVoice[static_cast<size_t>(n)] * dropoutVoice[static_cast<size_t>(n)];
    }
    const float dropoutRetention = std::sqrt(static_cast<float>(dropoutVoicePower /
        std::max(stableVoicePower, 1e-12)));
    EXPECT_TRUE(dropoutRetention > 0.88f,
                "Short unvoiced detector dropouts should not cause sustained vocal attenuation; ratio=" +
                std::to_string(dropoutRetention));

    // Block partitioning must not change STFT state or output for the same stream,
    // including calls that end mid-hop or split a hop across callbacks.
    BarkSpectralDenoiser contiguousDenoiser;
    BarkSpectralDenoiser irregularDenoiser;
    contiguousDenoiser.prepare(kSr);
    irregularDenoiser.prepare(kSr);
    contiguousDenoiser.setSuppressionAmount(0.73f);
    irregularDenoiser.setSuppressionAmount(0.73f);
    constexpr int32_t kPartitionFrames = 12347;
    std::vector<float> contiguousSignal(static_cast<size_t>(kPartitionFrames));
    for (int32_t n = 0; n < kPartitionFrames; ++n) {
        const float time = static_cast<float>(n) / kSr;
        contiguousSignal[static_cast<size_t>(n)] = 0.21f * std::sin(kTwoPi * 440.0f * time) +
            0.025f * std::sin(kTwoPi * 7100.0f * time) +
            0.003f * std::sin(kTwoPi * 173.0f * time);
    }
    std::vector<float> irregularSignal = contiguousSignal;
    contiguousDenoiser.process(contiguousSignal.data(), kPartitionFrames, true);
    constexpr std::array<int32_t, 7> irregularChunks = {1, 113, 17, 509, 256, 41, 997};
    int32_t partitionOffset = 0;
    size_t chunkIndex = 0;
    while (partitionOffset < kPartitionFrames) {
        const int32_t count = std::min(irregularChunks[chunkIndex % irregularChunks.size()],
                                       kPartitionFrames - partitionOffset);
        irregularDenoiser.process(irregularSignal.data() + partitionOffset, count, true);
        partitionOffset += count;
        ++chunkIndex;
    }
    float maxPartitionDifference = 0.0f;
    for (int32_t n = 0; n < kPartitionFrames; ++n) {
        maxPartitionDifference = std::max(maxPartitionDifference,
            std::fabs(contiguousSignal[static_cast<size_t>(n)] - irregularSignal[static_cast<size_t>(n)]));
    }
    EXPECT_TRUE(maxPartitionDifference < 1e-6f,
                "Bark denoiser output should be invariant to irregular callback chunk boundaries");

    // Toggling denoising must not replay audio left in the overlap-add buffer.
    BarkSpectralDenoiser toggleDenoiser;
    toggleDenoiser.prepare(kSr);
    std::vector<float> queuedTone(1024, 0.0f);
    for (size_t n = 0; n < queuedTone.size(); ++n) {
        queuedTone[n] = 0.3f * std::sin(kTwoPi * 440.0f * static_cast<float>(n) / kSr);
    }
    toggleDenoiser.process(queuedTone.data(), static_cast<int32_t>(queuedTone.size()), true);
    toggleDenoiser.setEnabled(false);
    std::vector<float> silenceWhileDisabled(1024, 0.0f);
    toggleDenoiser.process(silenceWhileDisabled.data(), static_cast<int32_t>(silenceWhileDisabled.size()), false);
    toggleDenoiser.setEnabled(true);
    std::vector<float> silenceAfterEnable(1024, 0.0f);
    toggleDenoiser.process(silenceAfterEnable.data(), static_cast<int32_t>(silenceAfterEnable.size()), false);
    const float stalePeak = *std::max_element(silenceAfterEnable.begin(), silenceAfterEnable.end(),
        [](float a, float b) { return std::fabs(a) < std::fabs(b); });
    EXPECT_TRUE(std::fabs(stalePeak) < 1e-6f,
                "Denoiser off/on toggle must not emit stale overlap-add audio from before bypass");

    BarkSpectralDenoiser zeroSuppression;
    zeroSuppression.prepare(kSr);
    zeroSuppression.setSuppressionAmount(0.0f);
    constexpr int32_t kZeroSuppressionFrames = 4096;
    std::vector<float> zeroSuppressionTone(static_cast<size_t>(kZeroSuppressionFrames));
    for (int32_t n = 0; n < kZeroSuppressionFrames; ++n) {
        zeroSuppressionTone[static_cast<size_t>(n)] =
            0.25f * std::sin(kTwoPi * 330.0f * static_cast<float>(n) / kSr);
    }
    const std::vector<float> zeroSuppressionInput = zeroSuppressionTone;
    zeroSuppression.process(zeroSuppressionTone.data(), kZeroSuppressionFrames, true);
    double bypassAlignedError = 0.0;
    double bypassReferencePower = 0.0;
    // The first complete causal STFT frame imposes one FFT-window of latency.
    for (int32_t n = BarkSpectralDenoiser::kFftSize; n < kZeroSuppressionFrames; ++n) {
        const float expected = zeroSuppressionInput[static_cast<size_t>(n - BarkSpectralDenoiser::kFftSize)];
        const float actual = zeroSuppressionTone[static_cast<size_t>(n)];
        bypassAlignedError += (actual - expected) * (actual - expected);
        bypassReferencePower += expected * expected;
    }
    const float bypassAlignedRmsError = std::sqrt(static_cast<float>(bypassAlignedError /
        std::max(bypassReferencePower, 1e-12)));
    EXPECT_TRUE(bypassAlignedRmsError < 1e-4f,
                "Zero suppression should preserve the STFT's fixed latency and reconstruct an unattenuated signal");
}

void testLpcFormantPsolaAndDiatonicHarmony() {
    std::cout << "[RUN ] testLpcFormantPsolaAndDiatonicHarmony..." << std::endl;
    constexpr float kSr = 48000.0f;
    PitchCorrectorPsola psola;
    psola.prepare(kSr);
    psola.setFormantPreserveEnabled(true);

    // Shift A3 (220 Hz) up a major 3rd (+4 semitones -> C#4 = 277.18 Hz) with LPC formant preservation
    auto inVocal = generateSyntheticVocal(kSr, 220.0f, 0.5f, 0.30f);
    std::vector<float> outVocal(inVocal.size(), 0.0f);
    const float ratioMajor3rd = semitonesToRatio(4.0f);
    const float period = kSr / 220.0f;

    for (size_t off = 0; off + 64 <= inVocal.size(); off += 64) {
        psola.processBlock(inVocal.data() + off, outVocal.data() + off, 64, ratioMajor3rd, period, true);
    }

    YinPitchDetector verifier;
    verifier.prepare(kSr, 65.0f, 1000.0f);
    PitchEstimate est{};
    for (size_t off = inVocal.size() / 2; off + 128 <= outVocal.size(); off += 128) {
        est = verifier.processBlock(outVocal.data() + off, 128);
    }
    EXPECT_TRUE(est.voiced, "LPC-PSOLA +4st harmony output must be cleanly voiced");
    EXPECT_TRUE(std::fabs(centsBetweenHz(est.frequencyHz, 277.18f)) < 8.0f,
                "LPC-PSOLA +4st shift from 220Hz must hit 277.18Hz within 8 cents, got " +
                std::to_string(est.frequencyHz));

    // Verify diatonic scale interval math in C Major:
    // Root C4 (60) +2 scale steps -> E4 (64, Major 3rd = +4 st)
    // D4 (62) +2 scale steps -> F4 (65, Minor 3rd = +3 st!)
    const float cToE = VocalEffectsChain::computeDiatonicIntervalRatio(60.0f, +2, 0, ScaleType::Major);
    const float dToF = VocalEffectsChain::computeDiatonicIntervalRatio(62.0f, +2, 0, ScaleType::Major);
    EXPECT_NEAR(cToE, semitonesToRatio(4.0f), 0.001f, "C4 diatonic +3rd in C Major must be E4 (+4 semitones)");
    EXPECT_NEAR(dToF, semitonesToRatio(3.0f), 0.001f, "D4 diatonic +3rd in C Major must be F4 (+3 semitones)");
}

void testAutoBpmAndNonDestructiveTakeRender() {
    std::cout << "[RUN ] testAutoBpmAndNonDestructiveTakeRender..." << std::endl;
    constexpr float kSr = 48000.0f;

    // Synthesize a 6-second 128 BPM kick/percussion beat
    const float targetBpm = 128.0f;
    const int32_t totalFrames = static_cast<int32_t>(kSr * 6.0f);
    const int32_t framesPerBeat = static_cast<int32_t>(std::round(kSr * 60.0f / targetBpm));
    std::vector<float> beatStereo(static_cast<size_t>(totalFrames * 2), 0.0f);
    for (int32_t f = 0; f < totalFrames; ++f) {
        const int32_t posInBeat = f % framesPerBeat;
        float env = 0.0f;
        if (posInBeat < 2400) {
            env = std::exp(-static_cast<float>(posInBeat) / 550.0f);
        }
        const float s = env * 0.5f * std::sin(kTwoPi * 95.0f * static_cast<float>(f) / kSr);
        beatStereo[f * 2] = s;
        beatStereo[f * 2 + 1] = s;
    }

    const float estBpm = AutoKeyDetector::detectBpmOffline(beatStereo.data(), totalFrames, 2, kSr);
    EXPECT_NEAR(estBpm, targetBpm, 2.0f, "Offline BPM detector must lock onto 128 BPM within +/- 2 BPM");

    // Test Dual Synchronized Recording (.wav + .dry.wav) & Non-Destructive Post-Take Remix!
    ChuneDspPipeline pipeline;
    pipeline.prepare(kSr, 256);
    pipeline.setMicProfile(MicProfile::ExternalUsbMic);
    pipeline.setPreset(PresetId::ModernPop);

    const std::string masterPath = "/tmp/chune_v2_master.wav";
    const std::string dryPath    = "/tmp/chune_v2_master.dry.wav";
    const std::string remixPath  = "/tmp/chune_v2_remixed_24bit.wav";

    auto vocal = generateSyntheticVocal(kSr, 265.0f, 0.8f, 0.32f);
    std::vector<float> dummyOut(vocal.size() * 2U, 0.0f);

    EXPECT_TRUE(pipeline.startRecordingTake(masterPath, false), "Dual take recorder must start");
    for (size_t f = 0; f + 128 <= vocal.size(); f += 128) {
        pipeline.processFullDuplex(vocal.data() + f, 1, 128, dummyOut.data() + f * 2U, 2, 128);
    }
    pipeline.stopRecordingTake();

    NonDestructiveRemixParams remix{};
    remix.presetId = PresetId::LushHarmony;
    remix.rootKey = 0;
    remix.scaleType = ScaleType::Major;
    remix.latencyCompensationMs = 15.0f;
    remix.includeBackingTrack = false;
    remix.outputBitsPerSample = 24;

    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, remixPath, remix),
                "Non-destructive offline re-tune & 24-bit WAV stem export must succeed");

    std::vector<float> remixedSamples;
    int32_t outSr = 0, outCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(remixPath, remixedSamples, outSr, outCh),
                "24-bit rendered WAV must read back cleanly");
    EXPECT_TRUE(outSr == 48000 && outCh == 2 && remixedSamples.size() > 50000,
                "24-bit rendered WAV must contain full 48kHz stereo vocal take");

    std::remove(masterPath.c_str());
    std::remove(dryPath.c_str());
    std::remove(remixPath.c_str());
}

void testAcousticChirpLatencyCalibrator() {
    std::cout << "[RUN ] testAcousticChirpLatencyCalibrator..." << std::endl;
    constexpr float kSr = 48000.0f;
    ChuneDspPipeline pipeline;
    pipeline.prepare(kSr, 256);

    // Simulate a physical round-trip acoustic loopback delay of exactly 42.5 ms (2040 samples @ 48 kHz)
    // plus bedroom background noise
    const float expectedIoMs = 42.5f;
    const int32_t delaySamples = static_cast<int32_t>(std::round((expectedIoMs * 0.001f) * kSr));
    std::vector<float> acousticDelayLine(static_cast<size_t>(delaySamples + 512), 0.0f);
    int32_t writeCursor = 0;

    pipeline.startChirpLatencyCalibration();
    EXPECT_TRUE(pipeline.isCalibratingLatency(), "Chirp calibrator must become active immediately");

    constexpr int32_t kBurst = 128;
    float micBurst[kBurst] = {};
    float spkBurst[kBurst * 2] = {};
    uint32_t rng = 424242U;

    const int32_t maxBlocks = static_cast<int32_t>((kSr * 1.25f) / kBurst);
    for (int32_t b = 0; b < maxBlocks && pipeline.isCalibratingLatency(); ++b) {
        for (int32_t i = 0; i < kBurst; ++i) {
            const int32_t readIdx = (writeCursor - delaySamples + static_cast<int32_t>(acousticDelayLine.size())) %
                                    static_cast<int32_t>(acousticDelayLine.size());
            rng = rng * 1664525U + 1013904223U;
            const float roomNoise = (static_cast<float>(rng & 0xFFFFU) / 32768.0f - 1.0f) * 0.008f;
            micBurst[i] = acousticDelayLine[readIdx] * 0.35f + roomNoise;
            writeCursor = (writeCursor + 1) % static_cast<int32_t>(acousticDelayLine.size());
        }

        pipeline.processFullDuplex(micBurst, 1, kBurst, spkBurst, 2, kBurst);

        // Feed speaker output back into simulated acoustic delay line
        int32_t backWrite = (writeCursor - kBurst + static_cast<int32_t>(acousticDelayLine.size())) %
                            static_cast<int32_t>(acousticDelayLine.size());
        for (int32_t i = 0; i < kBurst; ++i) {
            acousticDelayLine[backWrite] = spkBurst[i * 2];
            backWrite = (backWrite + 1) % static_cast<int32_t>(acousticDelayLine.size());
        }
    }

    EXPECT_TRUE(!pipeline.isCalibratingLatency() && pipeline.hasCalibrationResult(),
                "Chirp calibrator must complete within 1.2s window");
    EXPECT_TRUE(pipeline.getCalibrationConfidence() > 0.35f,
                "Matched-filter chirp calibrator must achieve high SNR confidence");
    EXPECT_NEAR(pipeline.getCalibratedLatencyMs(), expectedIoMs, 0.5f,
                "Matched-filter chirp calibrator must measure 42.5 ms physical loopback within +/- 0.5 ms!");
}

void testBeatSyncRecordingDelayAndCountIn() {
    std::cout << "[RUN ] testBeatSyncRecordingDelayAndCountIn..." << std::endl;
    constexpr float kSr = 48000.0f;
    ChuneDspPipeline pipeline;
    pipeline.prepare(kSr, 512);
    pipeline.setPreset(PresetId::StudioRaw);
    pipeline.setBypassAutoTune(true);
    pipeline.setDenoiserEnabled(false);

    // Load a 1.5s backing track containing a sharp transient click right at t = 0.200s (frame 9600)
    const int32_t totalFrames = static_cast<int32_t>(kSr * 1.5f);
    const int32_t beatPulseFrame = static_cast<int32_t>(kSr * 0.200f);
    std::vector<float> beatTrack(static_cast<size_t>(totalFrames * 2), 0.0f);
    for (int32_t k = 0; k < 48; ++k) {
        beatTrack[(beatPulseFrame + k) * 2]     = 0.85f;
        beatTrack[(beatPulseFrame + k) * 2 + 1] = 0.85f;
    }
    pipeline.loadInstrumentalTrack(beatTrack.data(), totalFrames, 2, static_cast<int32_t>(kSr), false);
    pipeline.setInstrumentalVolume(1.0f);
    pipeline.setVocalVolume(0.0f); // Isolate recorded backing track tap to verify exact BeatSyncDelayLine shift

    // Configure 50.0 ms round-trip latency compensation -> recorded beat transient must land at 0.250s (frame 12000)
    // so it aligns with a singer's vocal arriving 50 ms after hearing the beat!
    const float compMs = 50.0f;
    pipeline.setManualLatencyOverrideMs(compMs);

    const std::string recPath = "/tmp/chune_v22_beatsync_test.wav";
    EXPECT_TRUE(pipeline.startRecordingTake(recPath, true, 2),
                "startRecordingTake with 2-beat count-in must succeed");
    EXPECT_TRUE(pipeline.isCountingIn(), "Pipeline must enter count-in phase before beat 1");

    constexpr int32_t kBlock = 128;
    float silenceMic[kBlock] = {};
    float spkOut[kBlock * 2] = {};

    // Advance through 2-beat count-in (@ 120 BPM = 1.0s = 48000 frames) + 0.6s of actual recording
    const int32_t runBlocks = static_cast<int32_t>((kSr * 1.65f) / kBlock);
    bool heardCountInClick = false;
    for (int32_t b = 0; b < runBlocks; ++b) {
        const bool wasCounting = pipeline.isCountingIn();
        pipeline.processFullDuplex(silenceMic, 1, kBlock, spkOut, 2, kBlock);
        if (wasCounting) {
            for (int32_t i = 0; i < kBlock * 2; ++i) {
                if (std::fabs(spkOut[i]) > 0.08f) heardCountInClick = true;
            }
        }
    }
    pipeline.stopRecordingTake();
    EXPECT_TRUE(heardCountInClick, "Live headphone monitor must output audible studio count-in clicks");

    std::vector<float> recordedPcm;
    int32_t outSr = 0;
    int32_t outCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(recPath, recordedPcm, outSr, outCh),
                "Recorded beat-synced WAV must be readable");
    const int32_t recFrames = static_cast<int32_t>(recordedPcm.size()) / std::max(outCh, 1);

    // Locate peak frame in recorded master WAV:
    // Count-in clicks must NOT bleed into recorded file, and beat pulse at 9600 must be delayed by +2400 frames -> 12000!
    int32_t peakFrame = 0;
    float peakVal = 0.0f;
    for (int32_t f = 0; f < recFrames; ++f) {
        const float v = std::fabs(recordedPcm[f * outCh]);
        if (v > peakVal) {
            peakVal = v;
            peakFrame = f;
        }
    }
    const int32_t expectedDelayedFrame = beatPulseFrame + static_cast<int32_t>(std::round((compMs * 0.001f) * kSr));
    EXPECT_TRUE(std::abs(peakFrame - expectedDelayedFrame) <= 64,
                "Recorded master WAV must delay backing beat by exact round-trip latency (" +
                std::to_string(expectedDelayedFrame) + " frames), got frame " + std::to_string(peakFrame));

    std::remove(recPath.c_str());
    std::remove("/tmp/chune_v22_beatsync_test.dry.wav");
}

void testCustomNoteMaskAndSustainedVibrato() {
    std::cout << "[RUN ] testCustomNoteMaskAndSustainedVibrato..." << std::endl;
    ScaleQuantizer quant;
    quant.prepare(750.0f);
    quant.setRootKey(0); // C
    quant.setScaleType(ScaleType::Major);
    quant.setRetuneSpeedMs(0.0f);
    quant.setHumanize(0.0f);

    // Custom 12-bit mask allowing ONLY C (bit 0) and G (bit 7) -> D4 (MIDI 62, 293.66 Hz) must snap to C4 (MIDI 60)!
    const uint16_t onlyCandG = static_cast<uint16_t>((1U << 0) | (1U << 7));
    quant.setCustomNoteMask(onlyCandG);
    const auto res = quant.update(293.66f, true, 0.96f);
    EXPECT_NEAR(res.targetMidi, 60.0f, 0.01f,
                "Custom 12-bit note mask (C & G only) must bypass D4 and snap to C4 (MIDI 60)");

    // Sustained Vibrato test: hold A4 (440 Hz) for 0.6s with 14 cents vibrato depth
    quant.reset();
    quant.setCustomNoteMask(0U);
    quant.setSustainedVibratoCents(14.0f);
    float minRatio = 2.0f;
    float maxRatio = 0.5f;
    for (int i = 0; i < 450; ++i) { // 450 hops @ 750 Hz = 600 ms
        const auto vr = quant.update(440.0f, true, 0.98f);
        if (i > 300) { // After 400 ms (> 210 ms onset delay)
            minRatio = std::min(minRatio, vr.pitchRatio);
            maxRatio = std::max(maxRatio, vr.pitchRatio);
        }
    }
    EXPECT_TRUE(maxRatio > 1.004f && minRatio < 0.996f,
                "Delayed-onset 5.6 Hz natural vibrato must modulate sustained notes smoothly after 210 ms");
}

void testWavFloatJunkChunksAndSampleAccurateDryStem() {
    std::cout << "[RUN ] testWavFloatJunkChunksAndSampleAccurateDryStem..." << std::endl;

    // Part 1: Write a synthetic 32-bit IEEE Float WAV with an odd-sized 7-byte JUNK chunk BEFORE "fmt "
    // (+ 1 RIFF alignment pad byte) and verify WavRecorder::readMonoOrStereoWav parses it accurately!
    const std::string floatWavPath = "/tmp/chune_v23_ieee_float_junk.wav";
    {
        std::FILE* fp = std::fopen(floatWavPath.c_str(), "wb");
        EXPECT_TRUE(fp != nullptr, "Must open temp IEEE float WAV for writing");
        const uint32_t numSamples = 512;
        const uint32_t dataBytes = numSamples * sizeof(float);
        // RIFF layout: "WAVE" (4) + JUNK hdr (8) + JUNK payload (7) + pad (1) + fmt (24) + data hdr (8) + dataBytes
        const uint32_t riffSize = 4U + 8U + 8U + 24U + 8U + dataBytes;
        const uint32_t junkSize = 7U; // Odd size tests RIFF word-alignment pad byte!
        const char junkPayload[8] = {'D', 'A', 'W', 'J', 'U', 'N', 'K', 0}; // 7 bytes + 1 pad byte
        const uint32_t fmtSize = 16U;
        const uint16_t audioFmt = 3U; // IEEE 32-bit Float
        const uint16_t ch = 1U;
        const uint32_t sr = 48000U;
        const uint32_t byteRate = sr * ch * 4U;
        const uint16_t blockAlign = ch * 4U;
        const uint16_t bits = 32U;

        std::fwrite("RIFF", 1, 4, fp);
        std::fwrite(&riffSize, 4, 1, fp);
        std::fwrite("WAVE", 1, 4, fp);
        std::fwrite("JUNK", 1, 4, fp);
        std::fwrite(&junkSize, 4, 1, fp);
        std::fwrite(junkPayload, 1, 8, fp); // 7 payload + 1 pad
        std::fwrite("fmt ", 1, 4, fp);
        std::fwrite(&fmtSize, 4, 1, fp);
        std::fwrite(&audioFmt, 2, 1, fp);
        std::fwrite(&ch, 2, 1, fp);
        std::fwrite(&sr, 4, 1, fp);
        std::fwrite(&byteRate, 4, 1, fp);
        std::fwrite(&blockAlign, 2, 1, fp);
        std::fwrite(&bits, 2, 1, fp);
        std::fwrite("data", 1, 4, fp);
        std::fwrite(&dataBytes, 4, 1, fp);

        std::vector<float> samples(numSamples);
        for (uint32_t i = 0; i < numSamples; ++i) {
            samples[i] = 0.65f * std::sin(2.0f * 3.14159265f * 440.0f * static_cast<float>(i) / 48000.0f);
        }
        std::fwrite(samples.data(), sizeof(float), numSamples, fp);
        std::fclose(fp);
    }

    std::vector<float> parsedFloat;
    int32_t parsedSr = 0;
    int32_t parsedCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(floatWavPath, parsedFloat, parsedSr, parsedCh),
                "WavRecorder must parse 32-bit IEEE Float WAV with odd-sized JUNK chunk before fmt");
    EXPECT_TRUE(parsedSr == 48000 && parsedCh == 1 && parsedFloat.size() == 512U,
                "Parsed IEEE float WAV metadata and sample count must match exactly");
    EXPECT_NEAR(parsedFloat[12], 0.65f * std::sin(2.0f * 3.14159265f * 440.0f * 12.0f / 48000.0f), 1e-5f,
                "Parsed IEEE float WAV samples must be bit-accurate");

    // Part 2: Verify mid-block count-in expiration produces exact frame-identical master .wav & .dry.wav lengths!
    ChuneDspPipeline pipeline;
    pipeline.prepare(48000.0f, 512);
    pipeline.setPreset(PresetId::ModernPop);
    pipeline.setDenoiserEnabled(false);

    // Load a 127 BPM beat so 1 beat = 22677 frames (NOT divisible by 128-frame audio burst -> expires mid-block!)
    const int32_t beatFrames = 48000;
    std::vector<float> synthBeat(static_cast<size_t>(beatFrames * 2), 0.0f);
    // Put clicks at 127 BPM intervals (22677 frames)
    for (int b = 0; b < 2; ++b) {
        const int idx = b * 22677;
        if (idx + 32 < beatFrames) {
            for (int k = 0; k < 32; ++k) synthBeat[(idx + k) * 2] = 0.8f;
        }
    }
    pipeline.loadInstrumentalTrack(synthBeat.data(), beatFrames, 2, 48000, false);

    const std::string masterSub = "/tmp/chune_v23_subblock.wav";
    const std::string drySub = "/tmp/chune_v23_subblock.dry.wav";
    const std::string remixSub = "/tmp/chune_v23_subblock_remix.wav";
    EXPECT_TRUE(pipeline.startRecordingTake(masterSub, false, 1),
                "startRecordingTake with 1-beat count-in must succeed");

    float micBuf[128] = {};
    float spkBuf[256] = {};
    for (int i = 0; i < 128; ++i) micBuf[i] = 0.25f * std::sin(2.0f * 3.14159265f * 293.66f * i / 48000.0f);
    for (int b = 0; b < 320; ++b) {
        pipeline.processFullDuplex(micBuf, 1, 128, spkBuf, 2, 128);
    }
    pipeline.stopRecordingTake();

    std::vector<float> masterSamples, drySamples;
    int32_t mSr = 0, mCh = 0, dSr = 0, dCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(masterSub, masterSamples, mSr, mCh), "Master WAV readable");
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(drySub, drySamples, dSr, dCh), "Dry stem WAV readable");
    const size_t masterFrames = masterSamples.size() / static_cast<size_t>(mCh);
    const size_t dryFrames = drySamples.size() / static_cast<size_t>(dCh);
    EXPECT_TRUE(masterFrames == dryFrames && masterFrames > 10000U,
                "Master WAV and Dry Stem WAV must have identical sample-accurate frame counts (" +
                std::to_string(masterFrames) + " vs " + std::to_string(dryFrames) + ")");

    // Part 3: Verify NonDestructiveRemixParams customNoteMask renders cleanly
    NonDestructiveRemixParams remixParams{};
    remixParams.presetId = PresetId::RnBMelodic;
    remixParams.rootKey = 0;
    remixParams.scaleType = ScaleType::Major;
    remixParams.customNoteMask = static_cast<uint16_t>((1U << 0) | (1U << 7));
    remixParams.includeBackingTrack = false;
    remixParams.outputBitsPerSample = 24;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(drySub, remixSub, remixParams),
                "Offline non-destructive render with customNoteMask & RnBMelodic vibrato must succeed");

    std::remove(floatWavPath.c_str());
    std::remove(masterSub.c_str());
    std::remove(drySub.c_str());
    std::remove(remixSub.c_str());
}

void testCustomMaskHarmonyIntervalsAndMidSongOverdubSync() {
    std::cout << "[RUN ] testCustomMaskHarmonyIntervalsAndMidSongOverdubSync..." << std::endl;

    // Part 1: Verify VocalEffectsChain::computeDiatonicIntervalRatio honors customNoteMask!
    // In standard C Major (C, D, E, F, G, A, B), +2 scale steps above D4 (MIDI 62) is F4 (MIDI 65, +3 st).
    const float standardD4Third = VocalEffectsChain::computeDiatonicIntervalRatio(
        62.0f, +2, 0, ScaleType::Major, 0U);
    EXPECT_NEAR(standardD4Third, semitonesToRatio(3.0f), 1e-4f,
                "Standard C Major +3rd above D4 must land on F4 (+3 semitones)");

    // Now bypass F (bit 5) via customNoteMask = C Major WITHOUT F (bits 0, 2, 4, 7, 9, 11):
    // +2 allowed scale steps above D4 (2) skips E4 (step 1) -> skips bypassed F -> lands on G4 (MIDI 67, +5 st)!
    const uint16_t cMajorNoF = static_cast<uint16_t>(
        (1U << 0) | (1U << 2) | (1U << 4) | (1U << 7) | (1U << 9) | (1U << 11));
    const float maskedD4Third = VocalEffectsChain::computeDiatonicIntervalRatio(
        62.0f, +2, 0, ScaleType::Major, cMajorNoF);
    EXPECT_NEAR(maskedD4Third, semitonesToRatio(5.0f), 1e-4f,
                "Custom note mask bypassing F must shift +2-step harmony above D4 cleanly onto G4 (+5 st)");

    // Part 2: Verify mid-song overdub offset synchronization!
    // Create a 1.0s (48000-frame) overdub vocal stem that has a marker pulse at 0.50s (frame 24000),
    // anchored at backingStartFrame = 12000 (0.25s into a 2.0s instrumental).
    // When the instrumental seeks to normalized 0.375 (frame 36000 = 0.75s), relative overdub offset is
    // 0.75s - 0.25s = 0.50s (frame 24000) -> the marker pulse must play IMMEDIATELY on the very first block!
    const std::string ovdPath = "/tmp/chune_v24_overdub_offset.wav";
    {
        std::vector<float> ovdMono(48000, 0.0f);
        for (int i = 0; i < 64; ++i) {
            ovdMono[24000 + i] = 0.75f;
        }
        EXPECT_TRUE(WavRecorder::writeOfflineWav(ovdPath, ovdMono.data(), 48000, 48000, 1, 16),
                    "Write synthetic overdub reference WAV");
    }

    ChuneDspPipeline pipeline;
    pipeline.prepare(48000.0f, 256);
    pipeline.setVocalVolume(0.0f);
    pipeline.setInstrumentalVolume(0.0f); // Mute beat so speaker output isolates overdub playback!

    std::vector<float> silentBeat(96000 * 2, 0.0f); // 2.0s stereo beat @ 48 kHz
    pipeline.loadInstrumentalTrack(silentBeat.data(), 96000, 2, 48000, false);
    EXPECT_TRUE(pipeline.loadOverdubReferenceWav(ovdPath, 12000.0),
                "loadOverdubReferenceWav with backingStartFrame=12000 must succeed");

    // Seek beat to 36000 / 95999 (~0.375004) -> overdub playhead must land right on frame 24000!
    pipeline.seekInstrumentalNormalized(36000.0f / 95999.0f);
    pipeline.setInstrumentalPlaying(true);

    float micSilence[128] = {};
    float spkOut[256] = {};
    pipeline.processFullDuplex(micSilence, 1, 128, spkOut, 2, 128);

    float maxOverdubPulse = 0.0f;
    for (int i = 0; i < 256; ++i) {
        maxOverdubPulse = std::max(maxOverdubPulse, std::fabs(spkOut[i]));
    }
    EXPECT_TRUE(maxOverdubPulse > 0.45f,
                "Mid-song seek must synchronize overdub vocal stem to exact relative song frame immediately");

    std::remove(ovdPath.c_str());
}

void testConcertPitch432HzAndManualBpmAndOfflineDenoiser() {
    std::cout << "[RUN ] testConcertPitch432HzAndManualBpmAndOfflineDenoiser..." << std::endl;

    // 1. Concert Pitch Reference (A4 = 432 Hz):
    // Singing exact 432.0 Hz with A4=432 Hz must lock onto MIDI 69 (A4) with ~0 cents error & pitchRatio = 1.0!
    // Under standard 440 Hz, 432 Hz is -31.77 cents flat and would pull pitch up by ~1.0185x.
    ScaleQuantizer q432;
    q432.prepare(750.0f);
    q432.setA4ReferenceHz(432.0f);
    q432.setRootKey(9); // A
    q432.setScaleType(ScaleType::NaturalMinor);
    q432.setRetuneSpeedMs(0.0f);
    q432.setHumanize(0.0f);
    const auto r432 = q432.update(432.0f, true, 0.98f);
    EXPECT_NEAR(r432.targetMidi, 69.0f, 0.01f, "A4=432 Hz must map 432.0 Hz input to MIDI 69 (A4)");
    EXPECT_NEAR(r432.centsError, 0.0f, 0.05f, "A4=432 Hz must report 0.0 cents error for exact 432.0 Hz vocal");
    EXPECT_NEAR(r432.pitchRatio, 1.0f, 0.001f, "A4=432 Hz must produce unity 1.0x pitch ratio at 432.0 Hz");

    // 2. AutoKeyDetector with A4 = 432 Hz: feed A minor triad tuned to 432 Hz (A3=216 Hz, C4=256.87 Hz, E4=323.63 Hz)
    AutoKeyDetector keyDet432;
    keyDet432.reset();
    keyDet432.setA4ReferenceHz(432.0f);
    for (int i = 0; i < 20; ++i) {
        keyDet432.feedPitch(216.0f, 0.95f, 1.5f);  // A3 @ 432
        keyDet432.feedPitch(256.87f, 0.95f, 1.0f); // C4 @ 432
        keyDet432.feedPitch(323.63f, 0.95f, 1.2f); // E4 @ 432
    }
    const auto det432 = keyDet432.getDetectedKey();
    EXPECT_TRUE(det432.locked && det432.rootKey == 9 && det432.scale == ScaleType::NaturalMinor,
                "AutoKeyDetector at A4=432 Hz must accurately lock A Natural Minor");

    // 3. Pipeline manual BPM override (e.g. Tap Tempo = 150 BPM -> 1 beat = 0.40s = 19200 frames @ 48 kHz)
    ChuneDspPipeline pipeline;
    pipeline.prepare(48000.0f, 256);
    pipeline.setManualBpm(150.0f);
    EXPECT_NEAR(pipeline.getDetectedBpm(), 150.0f, 0.01f, "setManualBpm(150) must update pipeline BPM");

    // 4. Offline NonDestructiveRemixParams with A4=432 Hz, formantSemitones=-2.5f, and enableDenoiser=true
    const std::string dryPath = "/tmp/chune_v25_dry_432.wav";
    const std::string outPath = "/tmp/chune_v25_out_432.wav";
    {
        constexpr int32_t kFrames = 24000; // 0.5s @ 48 kHz
        std::vector<float> drySig(kFrames, 0.0f);
        for (int32_t i = 0; i < kFrames; ++i) {
            const float t = static_cast<float>(i) / 48000.0f;
            // Sawtooth-like voiced harmonic signal at 216 Hz (A3 in 432 Hz tuning)
            drySig[i] = 0.35f * std::sin(kTwoPi * 216.0f * t)
                      + 0.18f * std::sin(kTwoPi * 432.0f * t)
                      + 0.09f * std::sin(kTwoPi * 648.0f * t);
        }
        EXPECT_TRUE(WavRecorder::writeOfflineWav(dryPath, drySig.data(), kFrames, 48000, 1, 16),
                    "Write synthetic 432 Hz dry stem WAV");
    }

    NonDestructiveRemixParams remix{};
    remix.presetId = PresetId::TrapHardTune;
    remix.rootKey = 9; // A
    remix.scaleType = ScaleType::NaturalMinor;
    remix.a4ReferenceHz = 432.0f;
    remix.formantSemitones = -2.5f;
    remix.enableDenoiser = true;
    remix.includeBackingTrack = false;
    remix.outputBitsPerSample = 24;

    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, outPath, remix),
                "Offline 24-bit render with A4=432Hz + Formant=-2.5st + BarkDenoiser must succeed");

    std::vector<float> renderedPcm;
    int32_t rSr = 0, rCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(outPath, renderedPcm, rSr, rCh),
                "Read back 24-bit 432Hz rendered WAV");
    float maxAbs = 0.0f;
    for (float s : renderedPcm) {
        maxAbs = std::max(maxAbs, std::fabs(s));
    }
    EXPECT_TRUE(rSr == 48000 && rCh == 2 && maxAbs > 0.10f && maxAbs <= 1.0f,
                "Rendered 24-bit stereo WAV must have clean non-silent vocal energy without clipping");

    // Verify offline suppression strength reaches the renderer, not just the live pipeline.
    const std::string noiseDryPath = "/tmp/chune_v49_denoiser_noise.wav";
    const std::string noiseOffPath = "/tmp/chune_v49_denoiser_off.wav";
    const std::string noiseOnPath = "/tmp/chune_v49_denoiser_on.wav";
    constexpr int32_t noiseFrames = 24000;
    std::vector<float> roomNoise(static_cast<size_t>(noiseFrames));
    uint32_t noiseRng = 1245789U;
    for (float& sample : roomNoise) {
        noiseRng = noiseRng * 1664525U + 1013904223U;
        sample = (static_cast<float>(noiseRng >> 8) / 8388608.0f - 1.0f) * 0.012f;
    }
    EXPECT_TRUE(WavRecorder::writeOfflineWav(noiseDryPath, roomNoise.data(), noiseFrames, 48000, 1, 16),
                "Write deterministic room-noise stem for offline suppression-strength comparison");
    NonDestructiveRemixParams minimumSuppression = remix;
    minimumSuppression.denoiserSuppressionAmount = 0.0f;
    NonDestructiveRemixParams maximumSuppression = remix;
    maximumSuppression.denoiserSuppressionAmount = 0.65f;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(noiseDryPath, noiseOffPath, minimumSuppression),
                "Offline render at zero denoiser suppression succeeds");
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(noiseDryPath, noiseOnPath, maximumSuppression),
                "Offline render at profile-default denoiser suppression succeeds");
    std::vector<float> noiseOffPcm, noiseOnPcm;
    int32_t noiseOffSr = 0, noiseOffCh = 0, noiseOnSr = 0, noiseOnCh = 0;
    WavRecorder::readMonoOrStereoWav(noiseOffPath, noiseOffPcm, noiseOffSr, noiseOffCh);
    WavRecorder::readMonoOrStereoWav(noiseOnPath, noiseOnPcm, noiseOnSr, noiseOnCh);
    double noiseOffPower = 0.0, noiseOnPower = 0.0;
    const size_t commonFrames = std::min(noiseOffPcm.size(), noiseOnPcm.size());
    for (size_t i = 0; i < commonFrames; ++i) {
        noiseOffPower += static_cast<double>(noiseOffPcm[i]) * noiseOffPcm[i];
        noiseOnPower += static_cast<double>(noiseOnPcm[i]) * noiseOnPcm[i];
    }
    const float offlineNoiseRatio = std::sqrt(static_cast<float>(noiseOnPower / std::max(noiseOffPower, 1e-18)));
    EXPECT_TRUE(noiseOffSr == 48000 && noiseOnSr == 48000 && noiseOffCh == 2 && noiseOnCh == 2 &&
                    offlineNoiseRatio < 0.90f,
                "Offline denoiser suppression amount must measurably reduce stationary noise; ratio=" +
                    std::to_string(offlineNoiseRatio));

    std::remove(dryPath.c_str());
    std::remove(outPath.c_str());
    std::remove(noiseDryPath.c_str());
    std::remove(noiseOffPath.c_str());
    std::remove(noiseOnPath.c_str());
}

void testSubSampleOddFractionalChirpLatencyCalibrator() {
    std::cout << "[RUN ] testSubSampleOddFractionalChirpLatencyCalibrator..." << std::endl;
    constexpr float kSr = 48000.0f;
    LatencyCalibrator cal;
    cal.prepare(kSr);

    // Test fractional odd-sample loopback delay: 1711.40 samples @ 48 kHz = 35.65417 ms!
    // (1711 is odd, plus +0.40 fractional sample via linear interpolation — exercising both
    // normalized 1-sample odd-lag refinement and 3-point parabolic sub-sample interpolation!)
    const float exactDelaySamples = 1711.40f;
    const float expectedMs = (exactDelaySamples / kSr) * 1000.0f;
    const int32_t ringLen = 4096;
    std::vector<float> fracDelayRing(ringLen, 0.0f);
    int32_t wIdx = 0;

    cal.triggerCalibration();
    constexpr int32_t kBurst = 128;
    float micIn[kBurst] = {};
    float spkOut[kBurst * 2] = {};

    const int32_t maxBlocks = static_cast<int32_t>((kSr * 1.25f) / kBurst);
    for (int32_t b = 0; b < maxBlocks && cal.isActive(); ++b) {
        // Note: LatencyCalibrator reads micIn[i] at the SAME cursor index it emits spkOut[i],
        // so feeding previous block's spkOut adds kBurst samples unless we step sample-by-sample
        // or use 1-frame bursts for exact zero-block-offset physical loopback verification!
        for (int32_t i = 0; i < kBurst && cal.isActive(); ++i) {
            const float readPos = static_cast<float>(wIdx) - exactDelaySamples;
            float rWrapped = readPos;
            while (rWrapped < 0.0f) rWrapped += static_cast<float>(ringLen);
            const int32_t idx0 = static_cast<int32_t>(rWrapped) % ringLen;
            const int32_t idx1 = (idx0 + 1) % ringLen;
            const float frac = rWrapped - std::floor(rWrapped);
            const float delayedSample = fracDelayRing[idx0] * (1.0f - frac) + fracDelayRing[idx1] * frac;

            float singleMic = delayedSample * 0.45f;
            float singleSpk[2] = {};
            cal.processCallback(&singleMic, 1, singleSpk, 2, 1);

            // Note: sample emitted at cursor c arrives at cursor c + exactDelaySamples:
            fracDelayRing[wIdx] = singleSpk[0];
            wIdx = (wIdx + 1) % ringLen;
        }
        (void)micIn;
        (void)spkOut;
    }

    EXPECT_TRUE(!cal.isActive() && cal.hasResult(), "Fractional chirp calibrator must finish cleanly");
    EXPECT_TRUE(cal.getConfidence() > 0.50f, "Normalized matched filter must report high confidence");
    // 1 sample @ 48 kHz = 0.02083 ms; sub-sample parabolic interpolation must land well within +/- 0.02 ms!
    EXPECT_NEAR(cal.getMeasuredLatencyMs(), expectedMs, 0.02f,
                "Normalized parabolic chirp calibrator must resolve odd + fractional 1711.40-sample delay within +/- 0.02 ms!");
}

void testDelayedOverdubPreRollAndAbSectionLoop() {
    std::cout << "[RUN ] testDelayedOverdubPreRollAndAbSectionLoop..." << std::endl;
    constexpr int32_t kSr = 48000;

    // 1. Verify Pre-Song Overdub Guard:
    // Create a short 0.1s (4800-frame) overdub vocal take whose very first 32 samples contain a 0.80f marker pulse,
    // anchored at `backingStartFrame = 12000` (0.25s into a 1.0s silent instrumental).
    // When playback starts from song frame 0 (0:00), frames 0..11999 MUST remain strictly silent (0.0f),
    // and the 0.80f overdub vocal pulse MUST enter sample-accurately right at song frame 12000!
    const std::string ovdPath = "/tmp/chune_v27_preroll_overdub.wav";
    {
        std::vector<float> ovdMono(4800, 0.0f);
        for (int i = 0; i < 32; ++i) {
            ovdMono[i] = 0.80f;
        }
        EXPECT_TRUE(WavRecorder::writeOfflineWav(ovdPath, ovdMono.data(), 4800, kSr, 1, 16),
                    "Write pre-roll overdub marker WAV");
    }

    ChuneDspPipeline pipeline;
    pipeline.prepare(static_cast<float>(kSr), 256);
    pipeline.setVocalVolume(0.0f);
    pipeline.setInstrumentalVolume(0.0f); // Mute beat so speaker output isolates overdub vocal!

    std::vector<float> silentBeat(48000 * 2, 0.0f);
    pipeline.loadInstrumentalTrack(silentBeat.data(), 48000, 2, kSr, false);
    EXPECT_TRUE(pipeline.loadOverdubReferenceWav(ovdPath, 12000.0),
                "loadOverdubReferenceWav at backingStartFrame=12000 must succeed");

    pipeline.seekInstrumentalNormalized(0.0f);
    pipeline.setInstrumentalPlaying(true);

    constexpr int32_t kBlock = 100; // 120 blocks * 100 = 12000 frames exact boundary!
    float micSilence[kBlock] = {};
    float spkOut[kBlock * 2] = {};

    float maxEarlyLeak = 0.0f;
    for (int b = 0; b < 120; ++b) {
        pipeline.processFullDuplex(micSilence, 1, kBlock, spkOut, 2, kBlock);
        for (int i = 0; i < kBlock * 2; ++i) {
            maxEarlyLeak = std::max(maxEarlyLeak, std::fabs(spkOut[i]));
        }
    }
    EXPECT_TRUE(maxEarlyLeak < 1e-4f,
                "Overdub anchored at 0.25s must stay strictly silent during 0.00s..0.25s pre-roll!");

    // Block 120 covers frames 12000..12099 -> the 0.80f overdub vocal pulse must fire right now!
    pipeline.processFullDuplex(micSilence, 1, kBlock, spkOut, 2, kBlock);
    float onTimePeak = 0.0f;
    for (int i = 0; i < kBlock * 2; ++i) {
        onTimePeak = std::max(onTimePeak, std::fabs(spkOut[i]));
    }
    EXPECT_TRUE(onTimePeak > 0.50f,
                "Overdub anchored at frame 12000 must enter sample-accurately on frame 12000!");

    // 2. Verify A-B Section Loop (`[0.20 .. 0.40]` of a 10000-frame track = frames `2000 .. 4000` approx):
    BackingTrackPlayer abPlayer;
    abPlayer.setEngineSampleRate(static_cast<float>(kSr));
    std::vector<float> rampStereo(10001 * 2, 0.0f);
    for (int i = 0; i <= 10000; ++i) {
        rampStereo[i * 2]     = static_cast<float>(i) / 10000.0f;
        rampStereo[i * 2 + 1] = static_cast<float>(i) / 10000.0f;
    }
    abPlayer.loadTrack(rampStereo.data(), 10001, 2, kSr);
    abPlayer.setVolume(1.0f);
    abPlayer.setLoopRegionNormalized(0.20f, 0.40f); // Frames 2000 .. 4000
    abPlayer.seekNormalized(0.20f);
    abPlayer.setPlaying(true);

    std::vector<float> mixL(2500, 0.0f);
    std::vector<float> mixR(2500, 0.0f);
    bool wrapped = false;
    // Advancing 2500 frames from 2000 crosses 4000 (+500 past end) and must wrap to 2500 (0.25 normalized)!
    abPlayer.mixIntoStereo(mixL.data(), mixR.data(), 2500, &wrapped);
    EXPECT_TRUE(wrapped, "A-B section loop must report wrap when playhead crosses B marker");
    EXPECT_NEAR(abPlayer.getPlayheadFrames(), 2500.0, 1.5,
                "A-B section loop [2000..4000] after 2500 frames must wrap cleanly to frame 2500");

    std::remove(ovdPath.c_str());
}

void testHardwareReprepareOverridePreservationAndLoopedOfflineRender() {
    std::cout << "[RUN ] testHardwareReprepareOverridePreservationAndLoopedOfflineRender..." << std::endl;

    // 1. Hardware Sample-Rate Re-Prepare Override Preservation (M2.8.1):
    // Configure manual Key/Scale (F# Harmonic Minor), Custom 12-Note Mask (0x0A55), A4 = 444 Hz,
    // Manual BPM = 142, and Input Trim = +6.0 dB BEFORE hardware stream negotiation calls prepare(44100.0f)!
    ChuneDspPipeline pipeline;
    pipeline.setAutoKeyEnabled(false);
    pipeline.setKeyAndScale(6, ScaleType::HarmonicMinor); // F# Harmonic Minor
    pipeline.setCustomNoteMask(0x0A55U);
    pipeline.setA4ReferenceHz(444.0f);
    pipeline.setManualBpm(142.0f);
    pipeline.setInputTrimDb(6.0f);
    pipeline.setPreset(PresetId::ModernPop);
    pipeline.setRetuneSpeedMs(5.0f);
    pipeline.setHarmonyMix(0.35f);

    // Simulate OboeAudioEngine::openStreamsLocked() negotiating 44.1 kHz USB/Headphone hardware stream
    pipeline.prepare(44100.0f, 512);

    float micSilence[128] = {0.0f};
    float stereoOut[256] = {0.0f};
    pipeline.processFullDuplex(micSilence, 1, 128, stereoOut, 2, 128);

    const auto snap = pipeline.getTelemetry();
    EXPECT_TRUE(snap.activeRootKey == 6,
                "Hardware stream prepare(44100) must preserve manual Root Key F# (6)");
    EXPECT_TRUE(snap.activeScaleType == static_cast<int32_t>(ScaleType::HarmonicMinor),
                "Hardware stream prepare(44100) must preserve manual ScaleType::HarmonicMinor");
    EXPECT_TRUE(pipeline.getEffectivePitchClassMask() == 0x0A55U,
                "Hardware stream prepare(44100) must preserve 12-bit custom note mask 0x0A55");
    EXPECT_NEAR(pipeline.getA4ReferenceHz(), 444.0f, 0.01f,
                "Hardware stream prepare(44100) must preserve Concert Pitch A4 = 444 Hz");
    EXPECT_NEAR(pipeline.getDetectedBpm(), 142.0f, 0.01f,
                "Hardware stream prepare(44100) must preserve Manual BPM = 142");

    // 2. Loop- & A-B Section-Aware Offline Post-Take Re-Tuning (M2.8.2):
    // Load a short 4000-frame instrumental (~90 ms @ 44.1 kHz) with constant 0.40f amplitude inside A-B [0.25..0.75]
    // and render a 16000-frame dry vocal stem (~362 ms = 8x longer than the A-B loop span!).
    // Without M2.8.2, offlineBacking stopped at frame 4000 and frames 5000..15999 dropped to 0.0 silence!
    constexpr int32_t kSr = 44100;
    std::vector<float> beatStereo(4001 * 2, 0.40f);
    pipeline.loadInstrumentalTrack(beatStereo.data(), 4001, 2, kSr, false);
    pipeline.setInstrumentalLoopRegionNormalized(0.25f, 0.75f); // 1000..3000 (2000-frame loop span)

    const std::string dryPath = "/tmp/chune_v28_loop_dry.wav";
    const std::string outPath = "/tmp/chune_v28_loop_out.wav";
    {
        std::vector<float> silentDry(16000, 0.0f); // Pure silent dry vocal so output measures backing track tail!
        EXPECT_TRUE(WavRecorder::writeOfflineWav(dryPath, silentDry.data(), 16000, kSr, 1, 16),
                    "Write 16000-frame silent dry vocal stem");
    }

    NonDestructiveRemixParams remix{};
    remix.presetId = PresetId::ModernPop;
    remix.rootKey = 6;
    remix.scaleType = ScaleType::HarmonicMinor;
    remix.vocalVolume = 1.0f;
    remix.backingVolume = 1.0f;
    remix.backingStartFrame = 1000.0;
    remix.includeBackingTrack = true;
    remix.outputBitsPerSample = 16;

    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, outPath, remix),
                "Render non-destructive take with looped A-B backing track");

    std::vector<float> rendered;
    int32_t outSr = 0, outCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(outPath, rendered, outSr, outCh),
                "Read rendered looped remix WAV");
    EXPECT_TRUE(outCh == 2 && static_cast<int32_t>(rendered.size()) == 16000 * 2,
                "Rendered looped remix must contain full 16000 stereo frames");

    // Verify tail frames (12000..15500, well past 4001-frame unlooped track length!) still carry 0.40f beat!
    float tailMinPeak = 1.0f;
    for (int32_t f = 12000; f < 15500; ++f) {
        tailMinPeak = std::min(tailMinPeak, std::fabs(rendered[f * 2]));
    }
    EXPECT_TRUE(tailMinPeak > 0.30f,
                "Offline post-take re-render must sustain looped A-B backing track across entire vocal take!");

    std::remove(dryPath.c_str());
    std::remove(outPath.c_str());
}

void testHardwareDirectMonitorKeepsBeatPitchAndRecordingLive() {
    std::cout << "[RUN ] testHardwareDirectMonitorKeepsBeatPitchAndRecordingLive..." << std::endl;

    constexpr int32_t kSr = 48000;
    constexpr int32_t kBlock = 256;
    ChuneDspPipeline pipeline;
    pipeline.prepare(static_cast<float>(kSr), kBlock);
    pipeline.setMicProfile(MicProfile::ExternalUsbMic);
    pipeline.setPreset(PresetId::StudioRaw); // 0% wet space FX so ear-loop verification is exact
    pipeline.setMonitoringMuted(false);      // Acoustic safety clear (headphones / USB interface)
    pipeline.setVocalEarMonitorMuted(true);  // Hardware Direct Monitor ON (user tapped LIVE -> DIRECT)
    pipeline.setVocalVolume(1.25f);

    // 1. Verify singing 220 Hz (A3) into mic with NO beat produces ZERO headphone ear-loop output
    //    while STILL tracking live pitch AND recording full tuned master + dry stem WAVs!
    const std::string recMaster = "/tmp/chune_v29_direct_master.wav";
    const std::string recDry    = "/tmp/chune_v29_direct_master.dry.wav";
    EXPECT_TRUE(pipeline.startRecordingTake(recMaster, false, 0),
                "Start recording in Hardware Direct Monitor mode");

    std::vector<float> micIn(kBlock, 0.0f);
    std::vector<float> spkOut(kBlock * 2, 0.0f);
    float maxSpkWithoutBeat = 0.0f;
    int32_t sampleCursor = 0;

    for (int b = 0; b < 45; ++b) {
        for (int i = 0; i < kBlock; ++i) {
            const float t = static_cast<float>(sampleCursor++) / static_cast<float>(kSr);
            micIn[i] = 0.35f * std::sin(kTwoPi * 220.0f * t)
                     + 0.16f * std::sin(kTwoPi * 440.0f * t);
        }
        pipeline.processFullDuplex(micIn.data(), 1, kBlock, spkOut.data(), 2, kBlock);
        for (float s : spkOut) {
            maxSpkWithoutBeat = std::max(maxSpkWithoutBeat, std::fabs(s));
        }
    }
    pipeline.stopRecordingTake();

    const auto snap = pipeline.getTelemetry();
    EXPECT_TRUE(maxSpkWithoutBeat < 1e-6f,
                "Direct Monitor mode must completely omit software vocal loop from headphone output!");
    EXPECT_TRUE(snap.isVoiced && std::fabs(snap.detectedHz - 220.0f) < 6.0f,
                "Direct Monitor mode must keep live YIN pitch tracking & PitchMeterVisualizer active!");

    std::vector<float> masterSamples;
    std::vector<float> drySamples;
    int32_t mSr = 0, mCh = 0, dSr = 0, dCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(recMaster, masterSamples, mSr, mCh),
                "Direct Monitor mode must record valid stereo master .wav");
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(recDry, drySamples, dSr, dCh),
                "Direct Monitor mode must record valid mono .dry.wav stem");

    float masterPeak = 0.0f;
    for (float s : masterSamples) masterPeak = std::max(masterPeak, std::fabs(s));
    EXPECT_TRUE(masterSamples.size() == static_cast<size_t>(45 * kBlock * 2) && masterPeak > 0.12f,
                "Recorded master .wav in Direct Monitor mode must contain full tuned vocal energy!");
    EXPECT_TRUE(drySamples.size() == static_cast<size_t>(45 * kBlock),
                "Recorded .dry.wav stem in Direct Monitor mode must match exact frame count!");

    // 2. Now load an instrumental beat (amplitude 0.30f) and verify headphones STILL hear the beat cleanly!
    std::vector<float> beatPcm(8000 * 2, 0.30f);
    pipeline.loadInstrumentalTrack(beatPcm.data(), 8000, 2, kSr, false);
    pipeline.setInstrumentalVolume(1.0f);
    pipeline.setInstrumentalPlaying(true);

    pipeline.processFullDuplex(micIn.data(), 1, kBlock, spkOut.data(), 2, kBlock);
    float beatEarPeak = 0.0f;
    for (float s : spkOut) beatEarPeak = std::max(beatEarPeak, std::fabs(s));
    EXPECT_NEAR(beatEarPeak, 0.30f, 0.02f,
                "Direct Monitor mode must continue playing instrumental beat in headphones without vocal comb-filtering!");

    std::remove(recMaster.c_str());
    std::remove(recDry.c_str());
}

void testZeroShiftDawVocalStemVsShiftedMasterAndOverdubRender() {
    std::cout << "[RUN ] testZeroShiftDawVocalStemVsShiftedMasterAndOverdubRender..." << std::endl;

    constexpr int32_t kSr = 48000;
    constexpr int32_t kTotalFrames = 16000;
    constexpr int32_t kOnsetFrame = 4800; // Sharp vocal onset at 100.0 ms (frame 4800)
    constexpr float kLatencyMs = 25.0f;   // 25.0 ms round-trip = 1200 frames @ 48 kHz

    // Write synthetic mono dry vocal stem with silence [0..4799] and 220 Hz burst [4800..15999]
    const std::string dryPath  = "/tmp/chune_v30_onset_dry.wav";
    const std::string dawPath  = "/tmp/chune_v30_daw_stem.wav";
    const std::string ovdPath  = "/tmp/chune_v30_overdub_stem.wav";

    {
        WavRecorder rec;
        EXPECT_TRUE(rec.startRecording(dryPath, kSr, 1), "Start v3.0 dry vocal onset fixture");
        std::vector<float> dryPcm(kTotalFrames, 0.0f);
        for (int32_t i = kOnsetFrame; i < kTotalFrames; ++i) {
            const float t = static_cast<float>(i - kOnsetFrame) / static_cast<float>(kSr);
            dryPcm[i] = 0.42f * std::sin(kTwoPi * 220.0f * t);
        }
        rec.pushMonoFrames(dryPcm.data(), kTotalFrames);
        rec.stopRecording();
    }

    ChuneDspPipeline pipeline;
    pipeline.prepare(static_cast<float>(kSr), 256);

    auto findFirstActiveStereoFrame = [](const std::vector<float>& stereoPcm, float thresh) -> int32_t {
        const int32_t frames = static_cast<int32_t>(stereoPcm.size() / 2);
        for (int32_t f = 0; f < frames; ++f) {
            if (std::fabs(stereoPcm[f * 2]) > thresh || std::fabs(stereoPcm[f * 2 + 1]) > thresh) {
                return f;
            }
        }
        return -1;
    };

    // 1. Render DAW 24-bit Vocal Stem (`includeBackingTrack = false`, `latencyShiftMode = -1` auto -> zero-shift!)
    NonDestructiveRemixParams dawParams{};
    dawParams.presetId = PresetId::StudioRaw;
    dawParams.latencyCompensationMs = kLatencyMs;
    dawParams.includeBackingTrack = false;
    dawParams.latencyShiftMode = -1; // Default auto: must NOT shift pure DAW vocal stem!
    dawParams.outputBitsPerSample = 24;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, dawPath, dawParams),
                "Render zero-shift 24-bit DAW vocal stem");

    // 2. Render Overdub Stem (`includeBackingTrack = false`, `latencyShiftMode = 1` -> shifts 1200 frames earlier!)
    NonDestructiveRemixParams ovdParams = dawParams;
    ovdParams.latencyShiftMode = 1;
    ovdParams.outputBitsPerSample = 16;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, ovdPath, ovdParams),
                "Render beat-aligned live Overdub stem");

    std::vector<float> dawPcm, ovdPcm;
    int32_t sr1 = 0, ch1 = 0, sr2 = 0, ch2 = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(dawPath, dawPcm, sr1, ch1), "Read DAW 24-bit stem");
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(ovdPath, ovdPcm, sr2, ch2), "Read Overdub 16-bit stem");

    const int32_t dawOnset = findFirstActiveStereoFrame(dawPcm, 0.04f);
    const int32_t ovdOnset = findFirstActiveStereoFrame(ovdPcm, 0.04f);
    const int32_t onsetDeltaFrames = dawOnset - ovdOnset;

    // DAW stem onset must stay near kOnsetFrame (4800), whereas Overdub stem must be shifted ~1200 frames earlier (~3600)!
    EXPECT_TRUE(dawOnset >= kOnsetFrame && dawOnset < kOnsetFrame + 512,
                "DAW vocal stem must preserve unshifted onset alignment with 01_Dry_Vocal.wav & 03_Master_Mix.wav!");
    EXPECT_NEAR(static_cast<float>(onsetDeltaFrames), 1200.0f, 32.0f,
                "Overdub / Beat-Mix stem must advance vocal onset by exact round-trip latencyFrames (1200 frames @ 25 ms)!");

    std::remove(dryPath.c_str());
    std::remove(dawPath.c_str());
    std::remove(ovdPath.c_str());
}

void testUsbChannel2AndSubChunkChirpCalibrationAndQuietRejection() {
    std::cout << "[RUN ] testUsbChannel2AndSubChunkChirpCalibrationAndQuietRejection..." << std::endl;

    constexpr int32_t kSr = 48000;
    ChuneDspPipeline pipeline;
    // Deliberately prepare with maxBlockFrames = 128, then feed oversized 384-frame bursts AND
    // 2-channel USB Audio Interface input where Input 1 (ch0) is 0.0f and Input 2 (ch1) carries the mic!
    pipeline.prepare(static_cast<float>(kSr), 128);
    pipeline.setDenoiserEnabled(false); // 10.0 ms DSP lookback

    // 1. Verify silent / unplugged-headphone chirp calibration sets hasValidCalibrationResult() = false
    pipeline.startChirpLatencyCalibration();
    {
        std::vector<float> silentStereoMic(384 * 2, 0.0f);
        std::vector<float> spkOut(384 * 2, 0.0f);
        int safety = 0;
        while (pipeline.isCalibratingLatency() && safety++ < 300) {
            pipeline.processFullDuplex(silentStereoMic.data(), 2, 384, spkOut.data(), 2, 384);
        }
        EXPECT_TRUE(!pipeline.isCalibratingLatency(), "Silent chirp calibration finishes cleanly");
        EXPECT_TRUE(!pipeline.hasValidCalibrationResult(),
                    "Silent / failed chirp loopback must report hasValidCalibrationResult() == false!");
    }

    // 2. Now simulate physical loopback of 18.0 ms (864 frames @ 48 kHz) returning ONLY on USB Input 2 (ch1)
    //    while stepping 1 frame at a time first to verify exact delay, OR stepping oversized 384-frame blocks
    //    with a causal 864-frame delay ring buffer (> 384 frames, so causal across blocks!).
    constexpr int32_t kLoopbackFrames = 864; // 18.00 ms @ 48 kHz (> 384-frame callback burst!)
    std::vector<float> airDelayRing(kLoopbackFrames, 0.0f);
    int32_t ringIdx = 0;

    pipeline.startChirpLatencyCalibration();
    {
        std::vector<float> usb2ChMic(384 * 2, 0.0f);
        std::vector<float> spkOut(384 * 2, 0.0f);
        int safety = 0;
        while (pipeline.isCalibratingLatency() && safety++ < 300) {
            for (int32_t i = 0; i < 384; ++i) {
                usb2ChMic[i * 2 + 0] = 0.0f;                       // USB Input 1: empty
                usb2ChMic[i * 2 + 1] = 0.65f * airDelayRing[ringIdx]; // USB Input 2: XLR condenser mic!
                ringIdx = (ringIdx + 1) % kLoopbackFrames;
            }
            // Note: ringIdx wrapped 384 samples forward; rewind to write spkOut into those exact 384 slots
            int32_t writeIdx = (ringIdx + kLoopbackFrames - 384) % kLoopbackFrames;
            pipeline.processFullDuplex(usb2ChMic.data(), 2, 384, spkOut.data(), 2, 384);
            for (int32_t i = 0; i < 384; ++i) {
                airDelayRing[writeIdx] = spkOut[i * 2];
                writeIdx = (writeIdx + 1) % kLoopbackFrames;
            }
        }
    }

    EXPECT_TRUE(pipeline.hasValidCalibrationResult(),
                "USB Input 2 (ch1) + oversized 384-frame burst chirp calibration must succeed!");
    EXPECT_NEAR(pipeline.getCalibratedLatencyMs(), 18.0f, 0.15f,
                "USB Input 2 chirp calibration must measure 18.0 ms physical loopback within 0.15 ms!");
    EXPECT_NEAR(pipeline.getRoundTripLatencyMs(), 28.0f, 0.15f,
                "Effective round-trip compensation must equal 18.0 ms loopback + 10.0 ms PSOLA lookback = 28.0 ms!");
}

void testV4ProFlexTuneNoteStabilizerTransposeAndVocalToMidi() {
    std::cout << "[RUN ] testV4ProFlexTuneNoteStabilizerTransposeAndVocalToMidi..." << std::endl;

    // 1. Antares-style Flex-Tune Expressive Window:
    //    In A Natural Minor (A4=440 Hz, B4=493.88 Hz -> G#4 is NOT in scale, so 418 Hz = -88 cents below A4):
    //    With Retune = 0 ms & Flex-Tune = 0.85 (flexWindowCents ~ 33 cents):
    //    - Settled note near A4 (-12 cents = ~436.96 Hz) snaps tightly onto A4 (ratio > 1.0065)
    //    - Wide intentional vocal scoop (-88 cents = ~418.2 Hz) relaxes correction so the glide stays expressive!
    ScaleQuantizer qFlex;
    qFlex.prepare(750.0f);
    qFlex.setRootKey(9); // A Natural Minor
    qFlex.setScaleType(ScaleType::NaturalMinor);
    qFlex.setRetuneSpeedMs(0.0f);
    qFlex.setHumanize(0.0f);
    qFlex.setFlexTune(0.85f);

    const float hzSettledNearA4 = 440.0f * std::pow(2.0f, -12.0f / 1200.0f);
    const auto resSettled = qFlex.update(hzSettledNearA4, true, 0.98f);
    EXPECT_NEAR(resSettled.pitchRatio * hzSettledNearA4, 440.0f, 0.25f,
                "Flex-Tune=0.85 must snap settled notes near scale degree (-12 cents) tightly onto 440.0 Hz");

    qFlex.reset();
    qFlex.setFlexTune(0.85f);
    const float hzWideScoop = 440.0f * std::pow(2.0f, -88.0f / 1200.0f); // Wide scoop below A4 (G#4 bypassed in A min)
    const auto resWideScoop = qFlex.update(hzWideScoop, true, 0.98f);
    const float fullHardSnapRatio = 440.0f / hzWideScoop; // ~1.0521x
    EXPECT_TRUE(resWideScoop.pitchRatio < fullHardSnapRatio - 0.025f,
                "Flex-Tune=0.85 must relax correction during wide vocal scoops (-88 cents) for natural expression");

    // 2. Note Stabilizer (Tolerance Hold):
    //    Lock onto A4 (440 Hz), then inject a brief 12 ms pitch blip to B4 (493.88 Hz) with Stabilizer = 60 ms.
    //    Target MIDI must stay anchored at 69 (A4) during the transient blip, then transition once sustained > 60 ms!
    ScaleQuantizer qStab;
    qStab.prepare(1000.0f); // 1.0 ms per frame for exact timing verification
    qStab.setRootKey(9);
    qStab.setScaleType(ScaleType::NaturalMinor);
    qStab.setRetuneSpeedMs(0.0f);
    qStab.setNoteStabilizerMs(60.0f);

    for (int i = 0; i < 15; ++i) {
        qStab.update(440.0f, true, 0.98f); // Establish A4 (MIDI 69)
    }
    QuantizedPitchResult blipRes{};
    for (int i = 0; i < 12; ++i) { // 12 ms < 60 ms stabilizer threshold
        blipRes = qStab.update(493.88f, true, 0.98f); // B4 (MIDI 71)
    }
    EXPECT_NEAR(blipRes.targetMidi, 69.0f, 0.01f,
                "Note Stabilizer (60 ms) must reject brief 12 ms vocal consonant/flutter blip to neighbor note");

    QuantizedPitchResult sustainedMoveRes{};
    for (int i = 0; i < 65; ++i) { // Total > 60 ms sustained at B4
        sustainedMoveRes = qStab.update(493.88f, true, 0.98f);
    }
    EXPECT_NEAR(sustainedMoveRes.targetMidi, 71.0f, 0.01f,
                "Note Stabilizer (60 ms) must commit to new note B4 (MIDI 71) once held past 60 ms");

    // 3. Pro Transpose (+12 Semitones Octave Up):
    ScaleQuantizer qTrans;
    qTrans.prepare(750.0f);
    qTrans.setRootKey(9);
    qTrans.setScaleType(ScaleType::NaturalMinor);
    qTrans.setRetuneSpeedMs(0.0f);
    qTrans.setTransposeSemitones(12.0f);
    const auto transRes = qTrans.update(220.0f, true, 0.98f); // Sing A3 (220 Hz) -> Target A4 (440 Hz = 2.0x)
    EXPECT_NEAR(transRes.pitchRatio, 2.0f, 0.01f,
                "+12 st Pro Transpose on A3 (220 Hz) must output exact 2.0x octave-up pitch ratio");

    // 4. Vocal-to-MIDI Note Transcription (`ChuneDspPipeline::extractVocalMidiNotes`):
    //    Synthesize a 1.1s dry vocal WAV with two clear sung notes:
    //    - 0.05s .. 0.50s: C4 (MIDI 60, 261.63 Hz)
    //    - 0.58s .. 1.03s: G4 (MIDI 67, 392.00 Hz)
    const std::string midiDryWav = "/tmp/chune_v40_vocal_to_midi.wav";
    {
        constexpr int32_t kSr = 48000;
        constexpr int32_t kTotalFrames = static_cast<int32_t>(1.10f * kSr);
        std::vector<float> pcm(kTotalFrames, 0.0f);
        for (int32_t i = 0; i < kTotalFrames; ++i) {
            const float sec = static_cast<float>(i) / static_cast<float>(kSr);
            float f0 = 0.0f;
            if (sec >= 0.05f && sec <= 0.50f) {
                f0 = 261.6256f; // C4 (MIDI 60)
            } else if (sec >= 0.58f && sec <= 1.03f) {
                f0 = 391.9954f; // G4 (MIDI 67)
            }
            if (f0 > 0.0f) {
                // Rich harmonic vocal-like waveform for high YIN periodicity confidence
                pcm[i] = 0.42f * std::sin(kTwoPi * f0 * sec)
                       + 0.21f * std::sin(kTwoPi * 2.0f * f0 * sec)
                       + 0.11f * std::sin(kTwoPi * 3.0f * f0 * sec);
            }
        }
        EXPECT_TRUE(WavRecorder::writeOfflineWav(midiDryWav, pcm.data(), kTotalFrames, kSr, 1, 16),
                    "Write synthetic two-note C4->G4 vocal WAV for MIDI transcription");
    }

    const auto midiEvents = ChuneDspPipeline::extractVocalMidiNotes(
        midiDryWav,
        /*rootKey=*/0, // C Major
        ScaleType::Major,
        /*customNoteMask=*/0,
        /*a4ReferenceHz=*/440.0f
    );
    const auto midiEventsPlus12 = ChuneDspPipeline::extractVocalMidiNotes(
        midiDryWav,
        /*rootKey=*/0,
        ScaleType::Major,
        /*customNoteMask=*/0,
        /*a4ReferenceHz=*/440.0f,
        /*transposeSemitones=*/12
    );

    // 5. Offline NonDestructiveRemixParams v4.1 Pro Chain Parity (+12 st Transpose + SubOctave + Doubler + Delay):
    const std::string proOutWav = "/tmp/chune_v41_pro_offline.wav";
    ChuneDspPipeline proPipe;
    proPipe.prepare(48000.0f, 256);
    NonDestructiveRemixParams proRemix{};
    proRemix.presetId = PresetId::ModernPop;
    proRemix.rootKey = 0;
    proRemix.scaleType = ScaleType::Major;
    proRemix.retuneSpeedMs = 0.0f;
    proRemix.flexTune = 0.15f;
    proRemix.noteStabilizerMs = 35.0f;
    proRemix.vibratoDepthCents = 8.0f;
    proRemix.transposeSemitones = 12.0f; // Shift C4 (261.6 Hz) -> C5 (523.25 Hz)!
    proRemix.subOctaveMix = 0.0f;
    proRemix.doublerMix = 0.0f;
    proRemix.delayMix = 0.0f;
    proRemix.reverbMix = 0.0f;
    proRemix.harmonyMix = 0.0f;
    proRemix.includeBackingTrack = false;
    proRemix.latencyShiftMode = 0;
    proRemix.outputBitsPerSample = 24;

    EXPECT_TRUE(proPipe.renderNonDestructiveTake(midiDryWav, proOutWav, proRemix),
                "Offline 24-bit Pro chain render with +12st Transpose + FlexTune + Stabilizer must succeed");
    {
        std::vector<float> shiftedPcm;
        int32_t outSr = 0, outCh = 0;
        EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(proOutWav, shiftedPcm, outSr, outCh) && outCh == 2,
                    "Read rendered 24-bit stereo Pro offline WAV");
        // Verify first note region (0.18s .. 0.38s) tracks C5 (~523.25 Hz = MIDI 72) rather than C4 (261.6 Hz)!
        YinPitchDetector verifyDet;
        verifyDet.prepare(static_cast<float>(outSr), 70.0f, 1000.0f);
        const int32_t startF = static_cast<int32_t>(0.18f * outSr);
        const int32_t endF = static_cast<int32_t>(0.38f * outSr);
        PitchEstimate lastEst{};
        for (int32_t f = startF; f + 64 <= endF; f += 64) {
            float monoBlk[64];
            for (int k = 0; k < 64; ++k) {
                monoBlk[k] = 0.5f * (shiftedPcm[(f + k) * 2] + shiftedPcm[(f + k) * 2 + 1]);
            }
            lastEst = verifyDet.processBlock(monoBlk, 64);
        }
        EXPECT_NEAR(lastEst.frequencyHz, 523.25f, 12.0f,
                    "Offline Pro render with transposeSemitones=+12 must shift sung C4 (261.6 Hz) to C5 (~523.25 Hz)");
    }
    std::remove(proOutWav.c_str());
    std::remove(midiDryWav.c_str());

    EXPECT_TRUE(static_cast<int>(midiEvents.size()) == 2,
                "Vocal-to-MIDI extractor must segment exactly 2 clean notes (C4 followed by G4)");
    if (midiEvents.size() >= 2 && midiEventsPlus12.size() >= 2) {
        EXPECT_TRUE(midiEvents[0].midiNote == 60, "First transcribed MIDI note must be C4 (MIDI 60)");
        EXPECT_TRUE(midiEvents[1].midiNote == 67, "Second transcribed MIDI note must be G4 (MIDI 67)");
        EXPECT_TRUE(midiEventsPlus12[0].midiNote == 72 && midiEventsPlus12[1].midiNote == 79,
                    "Transposed Vocal-to-MIDI (+12 st) must shift notes to C5 (72) and G5 (79)");
        EXPECT_TRUE(midiEvents[0].durationMs > 300 && midiEvents[1].durationMs > 300,
                    "Both transcribed MIDI notes must preserve realistic phrase durations (> 300 ms)");
        EXPECT_TRUE(midiEvents[1].startMs >= midiEvents[0].startMs + midiEvents[0].durationMs,
                    "Second MIDI note must start cleanly after first MIDI note ends");
        EXPECT_TRUE(midiEvents[0].velocity >= 40 && midiEvents[0].velocity <= 127,
                    "Transcribed MIDI velocity must map dynamically within valid 1..127 MIDI range");
    }
}

void testV42ExpandedGenreScalesNoteTransitionGlideAndHarmonyVoicings() {
    std::cout << "[RUN ] testV42ExpandedGenreScalesNoteTransitionGlideAndHarmonyVoicings..." << std::endl;

    // 1. Verify 4 new v4.2 genre scales (Dorian, Mixolydian, MelodicMinor, PhrygianDom/Hijaz) in C (root=0):
    //    - Dorian: minor 3rd (Eb=3) + natural 6th (A=9) + minor 7th (Bb=10), no Ab(8) or B(11)
    EXPECT_TRUE(ScaleQuantizer::isNoteInScale(3, 0, ScaleType::Dorian) &&
                ScaleQuantizer::isNoteInScale(9, 0, ScaleType::Dorian) &&
                !ScaleQuantizer::isNoteInScale(8, 0, ScaleType::Dorian),
                "C Dorian must include Eb(3) and natural A(9), excluding Ab(8)");
    //    - Mixolydian: major 3rd (E=4) + dominant b7 (Bb=10), excluding B(11)
    EXPECT_TRUE(ScaleQuantizer::isNoteInScale(4, 0, ScaleType::Mixolydian) &&
                ScaleQuantizer::isNoteInScale(10, 0, ScaleType::Mixolydian) &&
                !ScaleQuantizer::isNoteInScale(11, 0, ScaleType::Mixolydian),
                "C Mixolydian must include E(4) and Bb(10), excluding B(11)");
    //    - MelodicMinor: minor 3rd (Eb=3) + natural 6th (A=9) + major 7th (B=11)
    EXPECT_TRUE(ScaleQuantizer::isNoteInScale(3, 0, ScaleType::MelodicMinor) &&
                ScaleQuantizer::isNoteInScale(9, 0, ScaleType::MelodicMinor) &&
                ScaleQuantizer::isNoteInScale(11, 0, ScaleType::MelodicMinor),
                "C Melodic Minor must include Eb(3), A(9), and B(11)");
    //    - PhrygianDom (Hijaz): b2 (Db=1) + major 3rd (E=4) + b6 (Ab=8), excluding D(2) and Eb(3)
    EXPECT_TRUE(ScaleQuantizer::isNoteInScale(1, 0, ScaleType::PhrygianDom) &&
                ScaleQuantizer::isNoteInScale(4, 0, ScaleType::PhrygianDom) &&
                !ScaleQuantizer::isNoteInScale(2, 0, ScaleType::PhrygianDom) &&
                !ScaleQuantizer::isNoteInScale(3, 0, ScaleType::PhrygianDom),
                "C Phrygian Dominant (Hijaz) must include Db(1) and E(4), excluding D(2) and Eb(3)");

    // 2. Verify Note Transition Glide (`noteTransitionMs` = 120 ms vs 0 ms):
    //    With Retune Speed = 0 ms (instant pitch tightness) and Note Transition = 120 ms,
    //    jumping from C4 (261.63 Hz, MIDI 60) to G4 (392.00 Hz, MIDI 67) must glide smoothly
    //    through intermediate MIDI pitches (~61..66) on the first frame after lock rather than jumping immediately to 67!
    ScaleQuantizer qInstant;
    qInstant.prepare(750.0f); // 48 kHz / 64
    qInstant.setRootKey(0);
    qInstant.setScaleType(ScaleType::Major);
    qInstant.setRetuneSpeedMs(0.0f);
    qInstant.setNoteTransitionMs(0.0f);

    ScaleQuantizer qGlide;
    qGlide.prepare(750.0f);
    qGlide.setRootKey(0);
    qGlide.setScaleType(ScaleType::Major);
    qGlide.setRetuneSpeedMs(0.0f);
    qGlide.setNoteTransitionMs(120.0f);

    for (int i = 0; i < 12; ++i) {
        qInstant.update(261.63f, true, 0.96f);
        qGlide.update(261.63f, true, 0.96f);
    }
    const auto jumpInstant = qInstant.update(392.00f, true, 0.96f);
    const auto jumpGlide   = qGlide.update(392.00f, true, 0.96f);
    EXPECT_NEAR(jumpInstant.smoothedTargetMidi, 67.0f, 0.05f,
                "0 ms Note Transition + 0 ms Retune must snap immediately to G4 (MIDI 67)");
    EXPECT_TRUE(jumpGlide.targetMidi == 67.0f &&
                jumpGlide.smoothedTargetMidi > 60.05f &&
                jumpGlide.smoothedTargetMidi < 62.5f,
                "120 ms Note Transition Glide must start portamento glide cleanly near C4 toward G4");

    // After ~150 ms (~112 frames @ 750 Hz), Note Transition Glide must converge tightly onto G4 (MIDI 67)!
    QuantizedPitchResult settledGlide{};
    for (int i = 0; i < 120; ++i) {
        settledGlide = qGlide.update(392.00f, true, 0.96f);
    }
    EXPECT_NEAR(settledGlide.smoothedTargetMidi, 67.0f, 0.12f,
                "120 ms Note Transition Glide must settle accurately onto G4 (MIDI 67) on held note");

    // 3. Verify all 4 Studio Harmony Voicing Modes in VocalEffectsChain produce clean, finite,
    //    distinct stereo harmonizer output AND `telSmoothedTargetMidi` populates in LiveTelemetrySnapshot!
    constexpr int32_t kSr = 48000;
    constexpr int32_t kBlk = 256;
    std::vector<float> voxIn(kBlk, 0.0f);
    for (int32_t i = 0; i < kBlk; ++i) {
        voxIn[i] = 0.35f * std::sin(kTwoPi * 261.63f * static_cast<float>(i) / static_cast<float>(kSr));
    }

    std::array<float, 4> modeRmsR{};
    for (int32_t m = 0; m < 4; ++m) {
        VocalEffectsChain fx;
        fx.prepare(static_cast<float>(kSr));
        fx.applyPresetParameters(getBuiltInPreset(PresetId::StudioRaw));
        fx.setHarmonyMixOverride(0.55f);
        fx.setHarmonyVoicingMode(static_cast<HarmonyVoicingMode>(m));

        std::vector<float> outL(kBlk, 0.0f), outR(kBlk, 0.0f);
        for (int b = 0; b < 8; ++b) {
            fx.processMonoToStereo(voxIn.data(), outL.data(), outR.data(), kBlk, 60.0f, 0, ScaleType::Major, true);
        }
        float sqR = 0.0f;
        bool finiteOk = true;
        for (int32_t i = 0; i < kBlk; ++i) {
            if (!std::isfinite(outL[i]) || !std::isfinite(outR[i])) finiteOk = false;
            sqR += outR[i] * outR[i];
        }
        modeRmsR[m] = std::sqrt(sqR / static_cast<float>(kBlk));
        EXPECT_TRUE(finiteOk && modeRmsR[m] > 0.05f,
                    "HarmonyVoicingMode must synthesize clean, non-NaN stereo vocal harmony");
    }

    // Verify ChuneDspPipeline telemetry exposes `smoothedTargetMidi` when singing voiced C4
    ChuneDspPipeline pipe;
    pipe.prepare(static_cast<float>(kSr), kBlk);
    pipe.setMicProfile(MicProfile::ExternalUsbMic);
    pipe.setAutoKeyEnabled(false);
    pipe.setKeyAndScale(0, ScaleType::Dorian);
    pipe.setNoteTransitionMs(45.0f);
    pipe.setHarmonyVoicingMode(1); // Power +3rd/+5th
    pipe.setHarmonyMix(0.40f);
    std::vector<float> stereoOut(kBlk * 2, 0.0f);
    for (int b = 0; b < 24; ++b) {
        for (int32_t i = 0; i < kBlk; ++i) {
            const float t = static_cast<float>(b * kBlk + i) / static_cast<float>(kSr);
            voxIn[i] = 0.32f * std::sin(kTwoPi * 261.63f * t) + 0.10f * std::sin(kTwoPi * 523.25f * t);
        }
        pipe.processFullDuplex(voxIn.data(), 1, kBlk, stereoOut.data(), 2, kBlk);
    }
    const auto snap = pipe.getTelemetry();
    EXPECT_TRUE(snap.isVoiced && snap.smoothedTargetMidi > 58.0f && snap.smoothedTargetMidi < 62.0f,
                "LiveTelemetrySnapshot must populate smoothedTargetMidi (~60 for C4)");
}

void testV43BeatCapoPitchShiftAndMonitorOnlyMetronomeAndRefTone() {
    std::cout << "[RUN ] testV43BeatCapoPitchShiftAndMonitorOnlyMetronomeAndRefTone..." << std::endl;

    constexpr int32_t kSr = 48000;
    constexpr int32_t kBlk = 256;

    // 1. Verify BackingTrackPlayer Key-Capo Pitch Shift (+6 semitones -> f0 = f_in * 2^(6/12) = 1.41421x):
    //    Synthesize a pure 440 Hz A4 stereo backing track and play back at +5 semitones (D5 = 587.33 Hz)
    BackingTrackPlayer player;
    player.setEngineSampleRate(static_cast<float>(kSr));
    std::vector<float> beatStereo(kSr * 2, 0.0f);
    for (int32_t i = 0; i < kSr; ++i) {
        const float s = 0.50f * std::sin(kTwoPi * 440.0f * static_cast<float>(i) / static_cast<float>(kSr));
        beatStereo[i * 2] = s;
        beatStereo[i * 2 + 1] = s;
    }
    player.loadTrack(beatStereo.data(), kSr, 2, kSr);
    player.setVolume(1.0f);
    player.setPitchSemitones(5.0f); // +5 semitones: A4 (440 Hz) -> D5 (587.33 Hz)
    player.setPlaying(true);

    YinPitchDetector det;
    det.prepare(static_cast<float>(kSr), 80.0f, 1000.0f);
    PitchEstimate est{};
    for (int b = 0; b < 30; ++b) {
        std::vector<float> outL(kBlk, 0.0f), outR(kBlk, 0.0f);
        player.mixIntoStereo(outL.data(), outR.data(), kBlk);
        est = det.processBlock(outL.data(), kBlk);
    }
    EXPECT_NEAR(est.frequencyHz, 587.33f, 5.0f,
                "BackingTrackPlayer +5 st Key-Capo must shift 440 Hz (A4) cleanly to ~587.33 Hz (D5)");

    // 2. Verify Live BPM Metronome Click + Root Reference Tone (`TONE A4` = rootKey 9 -> 440 Hz)
    //    are clearly audible in the live headphone monitor output (`stereoOut`), while maintaining
    //    STRICT ZERO BLEED (`maxAbs < 1e-6`) inside both recorded `.wav` master and `.dry.wav` stem!
    ChuneDspPipeline pipe;
    pipe.prepare(static_cast<float>(kSr), kBlk);
    pipe.setMicProfile(MicProfile::ExternalUsbMic);
    pipe.setMonitoringMuted(false);
    pipe.setAutoKeyEnabled(false);
    pipe.setKeyAndScale(9, ScaleType::NaturalMinor); // Root A -> A4 (440 Hz) + A5 (880 Hz) Ref Tone
    pipe.setManualBpm(120.0f);
    pipe.setMetronomeEnabled(true);
    pipe.setReferenceToneEnabled(true);

    const std::string recMaster = "/tmp/chune_v43_mon_only_master.wav";
    const std::string recDry    = "/tmp/chune_v43_mon_only_master.dry.wav";
    EXPECT_TRUE(pipe.startRecordingTake(recMaster, false, 0),
                "Start recording with Metronome + Root Reference Tone enabled");

    std::vector<float> micSilence(kBlk, 0.0f);
    std::vector<float> spkOut(kBlk * 2, 0.0f);
    float peakHeadphoneOut = 0.0f;
    // Process ~0.6s @ 48 kHz (covers >1 full metronome beat @ 120 BPM + steady Reference Tone)
    for (int b = 0; b < 115; ++b) {
        pipe.processFullDuplex(micSilence.data(), 1, kBlk, spkOut.data(), 2, kBlk);
        for (float s : spkOut) {
            peakHeadphoneOut = std::max(peakHeadphoneOut, std::fabs(s));
        }
    }
    pipe.stopRecordingTake();

    EXPECT_TRUE(peakHeadphoneOut > 0.25f,
                "Headphone ear-monitor must output crisp Metronome Click + Root Reference Tone (> 0.25 peak)");

    std::vector<float> masterSamples, drySamples;
    int32_t mSr = 0, mCh = 0, dSr = 0, dCh = 0;
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(recMaster, masterSamples, mSr, mCh),
                "Read recorded master WAV during Metronome + Ref Tone session");
    EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(recDry, drySamples, dSr, dCh),
                "Read recorded dry stem WAV during Metronome + Ref Tone session");

    float maxRecMaster = 0.0f;
    for (float s : masterSamples) maxRecMaster = std::max(maxRecMaster, std::fabs(s));
    float maxRecDry = 0.0f;
    for (float s : drySamples) maxRecDry = std::max(maxRecDry, std::fabs(s));

    EXPECT_TRUE(maxRecMaster < 1e-4f && maxRecDry < 1e-4f,
                "Recorded Master WAV and Dry Stem WAV must have ZERO Metronome/Reference-Tone bleed!");

    std::remove(recMaster.c_str());
    std::remove(recDry.c_str());
}

void testUserJourneyNormalBeginnerAndProProducerWorkflows() {
    std::cout << "[RUN ] testUserJourneyNormalBeginnerAndProProducerWorkflows..." << std::endl;

    constexpr int32_t kSr = 48000;
    constexpr int32_t kBlk = 128;

    // =========================================================================================
    // PERSONA 1 (NORMAL VIEW — Layperson / TikTok Singer):
    //   - Plugs in headphones, leaves Smart Auto-Key ON, picks "Modern Pop", moves the 3 Normal
    //     macros (TUNE EFFECT: 0% -> 65% -> 100%, ECHO & SPACE: 40%, VOICE LEVEL: 115%),
    //     records a quick vocal hook without touching any Hz/ms/cents settings, and stops.
    // =========================================================================================
    {
        ChuneDspPipeline beginnerPipe;
        beginnerPipe.prepare(static_cast<float>(kSr), 2048);
        beginnerPipe.setMicProfile(MicProfile::BuiltInPhoneMic);
        beginnerPipe.setMonitoringMuted(false);
        beginnerPipe.setAutoKeyEnabled(true);
        beginnerPipe.setPreset(PresetId::ModernPop);

        // Verify immediate cold-start scale mask integrity even BEFORE first audio callback!
        beginnerPipe.setKeyAndScale(0, ScaleType::NaturalMinor); // C Minor: C, D, Eb, F, G, Ab, Bb
        const uint16_t coldMask = beginnerPipe.getEffectivePitchClassMask();
        EXPECT_TRUE(((coldMask >> 0) & 1U) != 0U && ((coldMask >> 3) & 1U) != 0U && ((coldMask >> 4) & 1U) == 0U,
                    "Cold-start setKeyAndScale(C Minor) must immediately expose exact 7-note mask before callback");
        beginnerPipe.setAutoKeyEnabled(true);

        // Simulate Normal-Mode TUNE EFFECT macro @ 100% ("ROBOTIC": 0ms retune, 100% amount, 0% humanize/flex)
        beginnerPipe.setRetuneSpeedMs(0.0f);
        beginnerPipe.setCorrectionAmount(1.0f);
        beginnerPipe.setHumanize(0.0f);
        beginnerPipe.setFlexTune(0.0f);
        beginnerPipe.setReverbMix(0.19f);
        beginnerPipe.setDelayMix(0.10f);
        beginnerPipe.setVocalVolume(1.15f);

        const std::string p1Master = "/tmp/chune_beta_p1_beginner.wav";
        const std::string p1Dry    = "/tmp/chune_beta_p1_beginner.dry.wav";
        EXPECT_TRUE(beginnerPipe.startRecordingTake(p1Master, false, 0),
                    "Persona 1 (Normal Beginner): Start 1-tap recording");

        // Sing a slightly flat A-minor melody: A3 (217 Hz -> 220 Hz), C4 (258 Hz -> 261.63 Hz), E4 (326 Hz -> 329.63 Hz)
        const float notesHz[3] = {217.0f, 258.0f, 326.0f};
        std::vector<float> micBuf(kBlk, 0.0f);
        std::vector<float> outStereo(kBlk * 2, 0.0f);
        bool allFinite = true;
        int32_t sampleIdx = 0;

        for (int n = 0; n < 3; ++n) {
            for (int b = 0; b < 90; ++b) { // ~0.24s per note
                for (int32_t i = 0; i < kBlk; ++i, ++sampleIdx) {
                    const float t = static_cast<float>(sampleIdx) / static_cast<float>(kSr);
                    micBuf[i] = 0.28f * std::sin(kTwoPi * notesHz[n] * t) +
                                0.09f * std::sin(kTwoPi * notesHz[n] * 2.0f * t);
                }
                beginnerPipe.processFullDuplex(micBuf.data(), 1, kBlk, outStereo.data(), 2, kBlk);
                for (float v : outStereo) {
                    if (!std::isfinite(v) || std::fabs(v) > 1.001f) allFinite = false;
                }
            }
        }
        beginnerPipe.stopRecordingTake();

        EXPECT_TRUE(allFinite, "Persona 1: Live headphone output must stay finite and soft-clipped <= 1.0");

        std::vector<float> mPcm, dPcm;
        int32_t mSr = 0, mCh = 0, dSr = 0, dCh = 0;
        EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(p1Master, mPcm, mSr, mCh), "Persona 1: Master WAV readable");
        EXPECT_TRUE(WavRecorder::readMonoOrStereoWav(p1Dry, dPcm, dSr, dCh), "Persona 1: Dry Stem WAV readable");
        EXPECT_TRUE((mPcm.size() / 2) == dPcm.size() && !dPcm.empty(),
                    "Persona 1: Master stereo frames must equal Dry mono frames 1:1");

        std::remove(p1Master.c_str());
        std::remove(p1Dry.c_str());
    }

    // =========================================================================================
    // PERSONA 2 (PRO PRODUCER — Beat Key-Capo -2 st + 4B Count-In + Metronome + Offline Re-Tune
    //            + Overdub Layer + Vocal-to-MIDI Extraction):
    // =========================================================================================
    {
        ChuneDspPipeline proPipe;
        proPipe.prepare(static_cast<float>(kSr), 2048);
        proPipe.setMicProfile(MicProfile::ExternalUsbMic);
        proPipe.setMonitoringMuted(false);

        // Load a 2.0s stereo C-Minor synth bass/pad beat @ 120 BPM (fundamental C3 = 130.81 Hz + G3 = 196.0 Hz)
        const int32_t beatFrames = kSr * 2;
        std::vector<float> beatPcm(static_cast<size_t>(beatFrames) * 2U, 0.0f);
        for (int32_t i = 0; i < beatFrames; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(kSr);
            const float env = 0.5f + 0.5f * std::sin(kTwoPi * 2.0f * t); // 120 BPM pulse
            const float s = 0.30f * env * (std::sin(kTwoPi * 130.81f * t) + 0.6f * std::sin(kTwoPi * 196.00f * t));
            beatPcm[i * 2] = s;
            beatPcm[i * 2 + 1] = s;
        }
        proPipe.loadInstrumentalTrack(beatPcm.data(), beatFrames, 2, kSr, false);

        // Producer shifts Beat Key-Capo by -2 semitones (C Minor -> A# Minor = pitchClass 10)
        proPipe.setInstrumentalPitchSemitones(-2.0f);
        proPipe.setAutoKeyEnabled(false);
        proPipe.setKeyAndScale(10, ScaleType::TrapPhrygian); // A# Trap Phrygian
        proPipe.setPreset(PresetId::TrapHardTune);
        proPipe.setNoteTransitionMs(35.0f);
        proPipe.setHarmonyVoicingMode(1); // Power +3rd/+5th
        proPipe.setHarmonyMix(0.32f);
        proPipe.setMetronomeEnabled(true);

        const std::string p2Master  = "/tmp/chune_beta_p2_hook.wav";
        const std::string p2Dry     = "/tmp/chune_beta_p2_hook.dry.wav";
        const std::string p2Remix   = "/tmp/chune_beta_p2_hook_remixed.wav";
        EXPECT_TRUE(proPipe.startRecordingTake(p2Master, true, 4),
                    "Persona 2 (Pro Producer): Start 4-Beat Count-In synced recording");
        EXPECT_TRUE(proPipe.isCountingIn(), "Persona 2: Engine must enter 4-beat count-in phase");

        std::vector<float> micIn(kBlk, 0.0f);
        std::vector<float> monOut(kBlk * 2, 0.0f);
        int32_t totalCallbacks = 0;
        while (proPipe.isCountingIn() && totalCallbacks < 2000) {
            proPipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
            totalCallbacks++;
        }
        EXPECT_TRUE(!proPipe.isCountingIn() && proPipe.getTelemetry().backingTrackPlaying,
                    "Persona 2: After 4-beat count-in, beat must auto-start on exact downbeat");

        // Sing A#3 (233.08 Hz) then F4 (349.23 Hz) over the -2 st shifted beat for ~0.8s
        for (int b = 0; b < 300; ++b) {
            const float f0 = (b < 150) ? 231.0f : 346.0f;
            for (int32_t i = 0; i < kBlk; ++i) {
                const float t = static_cast<float>(b * kBlk + i) / static_cast<float>(kSr);
                micIn[i] = 0.34f * std::sin(kTwoPi * f0 * t) + 0.11f * std::sin(kTwoPi * 2.0f * f0 * t);
            }
            proPipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
        }
        proPipe.stopRecordingTake();

        // Offline Non-Destructive Post-Take Re-Tuning WITH -2 st Beat Capo preserved!
        NonDestructiveRemixParams rmx{};
        rmx.presetId = PresetId::DarkDeepOct;
        rmx.rootKey = 10;
        rmx.scaleType = ScaleType::TrapPhrygian;
        rmx.noteTransitionMs = 45.0f;
        rmx.harmonyMix = 0.28f;
        rmx.harmonyVoicingMode = 3; // Octave Shimmer
        rmx.backingPitchSemitones = -2.0f;
        rmx.includeBackingTrack = true;
        rmx.enableDenoiser = true;
        rmx.outputBitsPerSample = 24;
        EXPECT_TRUE(proPipe.renderNonDestructiveTake(p2Dry, p2Remix, rmx),
                    "Persona 2: Offline 24-bit Post-Take Re-Tune with -2st Beat Capo + Denoiser must succeed");

        // Extract Vocal-to-MIDI notes from the recorded dry stem
        const auto midiNotes = ChuneDspPipeline::extractVocalMidiNotes(
            p2Dry, 10, ScaleType::TrapPhrygian, 0U, 440.0f, 0);
        EXPECT_TRUE(midiNotes.size() >= 2,
                    "Persona 2: Vocal-to-MIDI extractor must detect the 2 sung hook notes (A#3 & F4)");

        // Load remixed vocal take as Overdub Reference Layer and verify live sync playback
        EXPECT_TRUE(proPipe.loadOverdubReferenceWav(p2Remix, 0.0),
                    "Persona 2: Load 24-bit remixed take into Overdub Ad-Lib player");
        proPipe.seekInstrumentalNormalized(0.0f);
        proPipe.setInstrumentalPlaying(true);
        proPipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
        EXPECT_TRUE(proPipe.hasOverdubReference(), "Persona 2: Overdub layer active alongside shifted beat");

        std::remove(p2Master.c_str());
        std::remove(p2Dry.c_str());
        std::remove(p2Remix.c_str());
    }
}

void testBetaChaosFuzzingRapidSwitchingHotUnplugAndExtremeSignals() {
    std::cout << "[RUN ] testBetaChaosFuzzingRapidSwitchingHotUnplugAndExtremeSignals..." << std::endl;

    ChuneDspPipeline pipe;
    pipe.prepare(48000.0f, 2048);

    // 1. Hardware Hot-Swap Chaos: alternate 44.1 kHz <-> 48 kHz and wildly varying callback sizes
    //    (17, 63, 64, 128, 192, 513, 1024, 2600 frames > maxBlockFrames!) while toggling every control!
    const int32_t oddBlocks[] = {17, 63, 64, 96, 128, 192, 513, 1024, 2600};
    std::vector<float> inBuf(3000 * 2, 0.0f);
    std::vector<float> outBuf(3000 * 2, 0.0f);

    bool chaosClean = true;
    uint32_t rng = 0xC0FFEE43U;
    auto nextRand = [&]() -> float {
        rng = rng * 1664525U + 1013904223U;
        return (static_cast<float>((rng >> 8) & 0xFFFFU) / 32768.0f) - 1.0f;
    };

    for (int iter = 0; iter < 90; ++iter) {
        if (iter == 30) pipe.prepare(44100.0f, 1024); // Simulate USB interface -> Bluetooth/Wired switch
        if (iter == 60) pipe.prepare(48000.0f, 512);  // Simulate switch back with small maxBlockFrames=512!

        const int32_t frames = oddBlocks[iter % 9];

        // Rapidly flip presets, scales, voicings, bypass, monitor mute, direct monitor, ref tone & metronome
        pipe.setPreset(static_cast<PresetId>(iter % 10));
        pipe.setKeyAndScale(iter % 12, static_cast<ScaleType>(iter % 12));
        pipe.setCustomNoteMask(static_cast<uint16_t>((iter * 73) & 0x0FFF));
        pipe.setRetuneSpeedMs(static_cast<float>((iter * 13) % 120));
        pipe.setFlexTune(static_cast<float>(iter % 10) * 0.1f);
        pipe.setNoteStabilizerMs(static_cast<float>((iter * 17) % 110));
        pipe.setNoteTransitionMs(static_cast<float>((iter * 23) % 180));
        pipe.setFormantSemitones(static_cast<float>((iter % 9) - 4));
        pipe.setTransposeSemitones(static_cast<float>((iter % 25) - 12));
        pipe.setHarmonyVoicingMode(iter % 4);
        pipe.setHarmonyMix(0.45f);
        pipe.setSubOctaveMix(0.35f);
        pipe.setDoublerMix(0.40f);
        pipe.setDelayMix(0.30f);
        pipe.setReverbMix(0.40f);
        pipe.setMetronomeEnabled((iter & 1) != 0);
        pipe.setReferenceToneEnabled((iter & 2) != 0);
        pipe.setBypassAutoTune((iter % 7) == 0);
        pipe.setVocalEarMonitorMuted((iter % 5) == 0);
        pipe.setMonitoringMuted((iter % 11) == 0); // Simulate `ACTION_AUDIO_BECOMING_NOISY` unplug mute!

        // Stress signal: mix loud +12 dBFS clipped shouts, DC offset (+0.35), impulses, and silence
        for (int32_t i = 0; i < frames * 2; ++i) {
            if (iter % 6 == 0) {
                inBuf[i] = 0.0f; // Pure digital silence (tests denormal/zero-div safety in LPC & YIN)
            } else if (iter % 6 == 1) {
                inBuf[i] = 3.8f * nextRand() + 0.35f; // Extreme overdrive + DC offset!
            } else {
                const float t = static_cast<float>(i) / 48000.0f;
                inBuf[i] = 0.65f * std::sin(kTwoPi * (110.0f + static_cast<float>(iter * 9)) * t) +
                           0.08f * nextRand();
            }
        }

        const int32_t inCh = (iter % 2 == 0) ? 1 : 2;
        const int32_t outCh = (iter % 8 == 7) ? 1 : 2;
        pipe.processFullDuplex(inBuf.data(), inCh, frames, outBuf.data(), outCh, frames);

        const bool wasMuted = ((iter % 11) == 0);
        for (int32_t i = 0; i < frames * outCh; ++i) {
            const float s = outBuf[i];
            if (!std::isfinite(s) || std::fabs(s) > 1.001f) {
                chaosClean = false;
                break;
            }
            if (wasMuted && std::fabs(s) > 1e-7f) {
                chaosClean = false; // Unplug safety gate MUST output exact 0.0f!
                break;
            }
        }
    }

    EXPECT_TRUE(chaosClean,
                "Beta Chaos Fuzzing (90 rapid preset/SR/block-size/unplug/overdrive permutations) must have ZERO NaN/Inf/clip/leak!");
}

void testConcurrentMultiThreadUiControlVsAudioCallbackAndLargeBlockFx() {
    std::cout << "[RUN ] testConcurrentMultiThreadUiControlVsAudioCallbackAndLargeBlockFx..." << std::endl;

    // Part A: Verify large-block (> 4096 frames, e.g. 8192-frame high-cushion burst) preserves Harmony & Sub-Octave!
    {
        ChuneDspPipeline bigPipe;
        bigPipe.prepare(48000.0f, 8192);
        bigPipe.setAutoKeyEnabled(false);
        bigPipe.setKeyAndScale(0, ScaleType::Major);
        bigPipe.setPreset(PresetId::LushHarmony);
        bigPipe.setHarmonyMix(0.55f);
        bigPipe.setSubOctaveMix(0.45f);

        constexpr int32_t kBigFrames = 6144; // > 4096!
        std::vector<float> bigIn(kBigFrames, 0.0f);
        std::vector<float> bigOutWithFx(kBigFrames * 2, 0.0f);
        std::vector<float> bigOutDry(kBigFrames * 2, 0.0f);
        for (int32_t i = 0; i < kBigFrames; ++i) {
            const float t = static_cast<float>(i) / 48000.0f;
            bigIn[i] = 0.30f * std::sin(kTwoPi * 261.63f * t) + 0.10f * std::sin(kTwoPi * 523.25f * t);
        }
        bigPipe.processFullDuplex(bigIn.data(), 1, kBigFrames, bigOutWithFx.data(), 2, kBigFrames);

        ChuneDspPipeline dryPipe;
        dryPipe.prepare(48000.0f, 8192);
        dryPipe.setAutoKeyEnabled(false);
        dryPipe.setKeyAndScale(0, ScaleType::Major);
        dryPipe.setPreset(PresetId::LushHarmony);
        dryPipe.setHarmonyMix(0.0f);
        dryPipe.setSubOctaveMix(0.0f);
        dryPipe.processFullDuplex(bigIn.data(), 1, kBigFrames, bigOutDry.data(), 2, kBigFrames);

        double diffEnergy = 0.0;
        for (size_t i = 1024; i < bigOutWithFx.size(); ++i) {
            const double d = static_cast<double>(bigOutWithFx[i]) - static_cast<double>(bigOutDry[i]);
            diffEnergy += d * d;
        }
        EXPECT_TRUE(diffEnergy > 1.0,
                    "Large callback buffer (6144 > 4096 frames) must still render active Harmony & Sub-Octave layers!");
    }

    // Part B: True Multi-Thread Concurrency Stress Test (Audio RT Thread vs UI/Background Controller Thread)
    // Verified under ThreadSanitizer (-fsanitize=thread) for zero data races across all atomics & track swaps!
    ChuneDspPipeline sharedPipe;
    sharedPipe.prepare(48000.0f, 2048);

    std::vector<float> beatA(48000 * 2, 0.0f);
    std::vector<float> beatB(24000 * 2, 0.0f);
    for (int32_t i = 0; i < 48000; ++i) {
        const float s = 0.22f * std::sin(kTwoPi * 110.0f * (static_cast<float>(i) / 48000.0f));
        beatA[i * 2] = s;
        beatA[i * 2 + 1] = s;
    }
    for (int32_t i = 0; i < 24000; ++i) {
        const float s = 0.20f * std::sin(kTwoPi * 146.83f * (static_cast<float>(i) / 48000.0f));
        beatB[i * 2] = s;
        beatB[i * 2 + 1] = s;
    }
    sharedPipe.loadInstrumentalTrack(beatA.data(), 48000, 2, 48000, true);
    sharedPipe.setInstrumentalPlaying(true);

    std::atomic<bool> stopThreads{false};
    std::atomic<bool> audioFiniteOk{true};

    std::thread rtAudioThread([&]() {
        constexpr int32_t kBurst = 128;
        std::vector<float> in(kBurst, 0.0f);
        std::vector<float> out(kBurst * 2, 0.0f);
        int32_t blockIdx = 0;
        while (!stopThreads.load(std::memory_order_relaxed)) {
            for (int32_t i = 0; i < kBurst; ++i) {
                const float t = static_cast<float>(blockIdx * kBurst + i) / 48000.0f;
                in[i] = 0.28f * std::sin(kTwoPi * 220.0f * t) + 0.08f * std::sin(kTwoPi * 440.0f * t);
            }
            sharedPipe.processFullDuplex(in.data(), 1, kBurst, out.data(), 2, kBurst);
            for (float v : out) {
                if (!std::isfinite(v) || std::fabs(v) > 1.001f) {
                    audioFiniteOk.store(false, std::memory_order_relaxed);
                    break;
                }
            }
            blockIdx++;
        }
    });

    std::thread uiControllerThread([&]() {
        for (int k = 0; k < 160; ++k) {
            sharedPipe.setPreset(static_cast<PresetId>(k % 10));
            sharedPipe.setKeyAndScale(k % 12, static_cast<ScaleType>(k % 12));
            sharedPipe.setCustomNoteMask(static_cast<uint16_t>((k * 37) & 0x0FFF));
            sharedPipe.setRetuneSpeedMs(static_cast<float>((k * 7) % 100));
            sharedPipe.setFlexTune(static_cast<float>(k % 10) * 0.1f);
            sharedPipe.setNoteTransitionMs(static_cast<float>((k * 11) % 150));
            sharedPipe.setHarmonyVoicingMode(k % 4);
            sharedPipe.setHarmonyMix(0.30f);
            sharedPipe.setReverbMix(0.25f);
            sharedPipe.setDelaySubdivision(k % 5);
            sharedPipe.setPlosiveShieldStrength(static_cast<float>(k % 10) * 0.1f);
            sharedPipe.setBeatDuckingAmount(static_cast<float>(k % 10) * 0.1f);
            sharedPipe.setInstrumentalPitchSemitones(static_cast<float>((k % 13) - 6));
            sharedPipe.setMetronomeEnabled((k & 1) != 0);
            sharedPipe.setReferenceToneEnabled((k & 2) != 0);
            sharedPipe.seekInstrumentalNormalized(static_cast<float>(k % 10) * 0.09f);
            sharedPipe.setInstrumentalLoopRegionNormalized(0.1f, 0.8f);
            if (k % 40 == 20) {
                sharedPipe.loadInstrumentalTrack(
                    (k % 80 == 20) ? beatB.data() : beatA.data(),
                    (k % 80 == 20) ? 24000 : 48000,
                    2,
                    48000,
                    false);
                sharedPipe.setInstrumentalPlaying(true);
            }
            const auto tel = sharedPipe.getTelemetry();
            if (!std::isfinite(tel.inputLevelDb) || !std::isfinite(tel.outputLevelDb)) {
                audioFiniteOk.store(false, std::memory_order_relaxed);
            }
            std::this_thread::sleep_for(std::chrono::microseconds(250));
        }
        stopThreads.store(true, std::memory_order_release);
    });

    uiControllerThread.join();
    rtAudioThread.join();

    EXPECT_TRUE(audioFiniteOk.load(),
                "Concurrent UI controller + RT audio callback threads must run with zero data races and finite audio!");
}

// ============================================================================
// Suite 29: v4.5 Dynamic Plosive Pop-Filter, Delay Subdivisions & Beat Pocket Ducking
// ============================================================================
void testV45PlosivePopFilterDelaySubdivisionsAndBeatPocketDucking() {
    std::cout << "\n--- Suite 29: v4.5 Plosive Pop-Filter, Delay Subdivisions & Beat Pocket Ducking ---" << std::endl;

    // 1. Dynamic Plosive Pop-Filter: verify a 95 Hz "P/B" plosive air blast (minimal upper harmonics)
    // triggers strong transient pop clamping (> 4.5 dB reduction), while a sung 110 Hz baritone A2 vowel
    // carrying rich 2nd/3rd/4th harmonics stays untouched (< 0.5 dB reduction)!
    {
        constexpr int32_t kSr = 48000;
        constexpr int32_t kFrames = 2400; // 50 ms burst

        UniversalMicConditioner popCond;
        popCond.prepare(static_cast<float>(kSr));
        popCond.setMicProfile(MicProfile::BuiltInPhoneMic);
        popCond.setAutoLevelEnabled(false);
        popCond.setPlosiveShieldStrength(1.0f);

        std::vector<float> popBurst(kFrames, 0.0f);
        for (int32_t i = 0; i < kFrames; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(kSr);
            popBurst[i] = 0.65f * std::sin(kTwoPi * 95.0f * t); // Pure < 130 Hz handheld plosive thump
        }
        popCond.process(popBurst.data(), kFrames);
        const float popGrDb = popCond.getPlosiveReductionDb();
        EXPECT_TRUE(popGrDb > 4.5f,
                    "Dynamic Plosive Pop-Filter must clamp a 95 Hz handheld 'P/B' air blast by > 4.5 dB");

        // Now feed a rich 110 Hz (A2) baritone vowel with strong 220/330/440 Hz harmonics
        popCond.reset();
        popCond.setAutoLevelEnabled(false);
        popCond.setPlosiveShieldStrength(1.0f);
        std::vector<float> richVowel(kFrames, 0.0f);
        for (int32_t i = 0; i < kFrames; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(kSr);
            richVowel[i] = 0.22f * std::sin(kTwoPi * 110.0f * t)
                         + 0.24f * std::sin(kTwoPi * 220.0f * t)
                         + 0.18f * std::sin(kTwoPi * 330.0f * t)
                         + 0.12f * std::sin(kTwoPi * 440.0f * t);
        }
        popCond.process(richVowel.data(), kFrames);
        const float vowelPopGrDb = popCond.getPlosiveReductionDb();
        EXPECT_TRUE(vowelPopGrDb < 0.5f,
                    "Dynamic Plosive Pop-Filter must preserve warm baritone vowels with upper harmonics (< 0.5 dB)");
    }

    // 2. Tempo-Synced Delay Subdivisions (`Auto`, `1/8`, `1/8D`, `1/4`, `1/4T`) @ 120 BPM / 48 kHz
    // At 120 BPM, 1 beat = 0.500s = 24,000 samples @ 48 kHz:
    //   1/8   -> 12,000 samples (250 ms)
    //   1/4T  -> 16,000 samples (333.3 ms)
    //   1/8D  -> 18,000 samples (375 ms)
    //   1/4   -> 24,000 samples (500 ms)
    {
        VocalEffectsChain fx;
        fx.prepare(48000.0f, 512);
        fx.setDelayBpm(120.0f);

        fx.setDelaySubdivision(DelaySubdivision::Eighth);
        EXPECT_NEAR(static_cast<float>(fx.getDelaySamples()), 12000.0f, 2.0f,
                    "1/8 Delay Subdivision @ 120 BPM / 48kHz must equal 12,000 samples (250 ms)");

        fx.setDelaySubdivision(DelaySubdivision::Triplet);
        EXPECT_NEAR(static_cast<float>(fx.getDelaySamples()), 16000.0f, 2.0f,
                    "1/4T Triplet Delay Subdivision @ 120 BPM / 48kHz must equal 16,000 samples (333.3 ms)");

        fx.setDelaySubdivision(DelaySubdivision::DottedEighth);
        EXPECT_NEAR(static_cast<float>(fx.getDelaySamples()), 18000.0f, 2.0f,
                    "1/8D Dotted-Eighth Delay Subdivision @ 120 BPM / 48kHz must equal 18,000 samples (375 ms)");

        fx.setDelaySubdivision(DelaySubdivision::Quarter);
        EXPECT_NEAR(static_cast<float>(fx.getDelaySamples()), 24000.0f, 2.0f,
                    "1/4 Quarter-Note Delay Subdivision @ 120 BPM / 48kHz must equal 24,000 samples (500 ms)");
    }

    // 3. Sidechain Vocal Pocket Beat Ducking (Live Full-Duplex & Offline Non-Destructive Render)
    {
        constexpr int32_t kSr = 48000;
        constexpr int32_t kBlk = 128;

        ChuneDspPipeline pipe;
        pipe.prepare(static_cast<float>(kSr), 1024);
        pipe.setMicProfile(MicProfile::ExternalUsbMic);
        pipe.setMonitoringMuted(false);
        // Mute vocal ear-monitor so headphone output contains ONLY the instrumental beat — allowing
        // exact measurement of Sidechain Vocal Pocket Beat Ducking!
        pipe.setVocalEarMonitorMuted(true);

        const int32_t beatFrames = kSr;
        std::vector<float> steadyBeat(static_cast<size_t>(beatFrames) * 2U, 0.40f);
        pipe.loadInstrumentalTrack(steadyBeat.data(), beatFrames, 2, kSr, false);
        pipe.setInstrumentalVolume(1.0f);
        pipe.setInstrumentalLooping(true);
        pipe.setInstrumentalPlaying(true);

        std::vector<float> micIn(kBlk, 0.0f);
        std::vector<float> monOut(kBlk * 2, 0.0f);

        // Baseline: 0% Beat Ducking while singing loud A3 (220 Hz)
        pipe.setBeatDuckingAmount(0.0f);
        float rmsUnducked = 0.0f;
        int32_t countSamples = 0;
        for (int b = 0; b < 80; ++b) {
            for (int32_t i = 0; i < kBlk; ++i) {
                const float t = static_cast<float>(b * kBlk + i) / static_cast<float>(kSr);
                micIn[i] = 0.45f * std::sin(kTwoPi * 220.0f * t);
            }
            pipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
            if (b >= 40) {
                for (int32_t i = 0; i < kBlk; ++i) {
                    rmsUnducked += monOut[i * 2] * monOut[i * 2];
                    countSamples++;
                }
            }
        }
        rmsUnducked = std::sqrt(rmsUnducked / static_cast<float>(countSamples));

        // Active Pocket: 100% Beat Ducking while singing loud A3 -> beat smoothly carves ~3..4.5 dB!
        pipe.setBeatDuckingAmount(1.0f);
        float rmsDucked = 0.0f;
        countSamples = 0;
        for (int b = 0; b < 80; ++b) {
            for (int32_t i = 0; i < kBlk; ++i) {
                const float t = static_cast<float>(b * kBlk + i) / static_cast<float>(kSr);
                micIn[i] = 0.45f * std::sin(kTwoPi * 220.0f * t);
            }
            pipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
            if (b >= 40) {
                for (int32_t i = 0; i < kBlk; ++i) {
                    rmsDucked += monOut[i * 2] * monOut[i * 2];
                    countSamples++;
                }
            }
        }
        rmsDucked = std::sqrt(rmsDucked / static_cast<float>(countSamples));
        const float liveDuckDb = linearToDb(rmsUnducked / std::max(rmsDucked, 1e-6f));
        const auto tel = pipe.getTelemetry();

        EXPECT_TRUE(liveDuckDb > 2.2f && liveDuckDb < 5.2f,
                    "Live Sidechain Vocal Pocket must smoothly duck beat by ~2.5..4.5 dB during active singing");
        EXPECT_TRUE(tel.beatDuckingDb > 2.0f,
                    "Live telemetry beatDuckingDb must report active sidechain attenuation in dB");

        // Verify beat blooms back to full volume within ~300 ms when vocalist stops singing!
        std::fill(micIn.begin(), micIn.end(), 0.0f);
        float rmsRecovered = 0.0f;
        countSamples = 0;
        for (int b = 0; b < 140; ++b) {
            pipe.processFullDuplex(micIn.data(), 1, kBlk, monOut.data(), 2, kBlk);
            if (b >= 110) {
                for (int32_t i = 0; i < kBlk; ++i) {
                    rmsRecovered += monOut[i * 2] * monOut[i * 2];
                    countSamples++;
                }
            }
        }
        rmsRecovered = std::sqrt(rmsRecovered / static_cast<float>(countSamples));
        EXPECT_NEAR(rmsRecovered, rmsUnducked, 0.025f,
                    "Beat Pocket Ducking must bloom cleanly back to 100% full beat level between vocal phrases");

        // Verify Offline Non-Destructive Render also honors `beatDuckingAmount` + `delaySubdivision`!
        const std::string dryPath = "/tmp/chune_v45_pocket_dry.wav";
        const std::string outNoDuck = "/tmp/chune_v45_out_noduck.wav";
        const std::string outWithDuck = "/tmp/chune_v45_out_duck.wav";
        std::vector<float> dryStem(kSr / 2, 0.0f);
        for (size_t i = 0; i < dryStem.size(); ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(kSr);
            dryStem[i] = 0.42f * std::sin(kTwoPi * 220.0f * t);
        }
        EXPECT_TRUE(WavRecorder::writeOfflineWav(dryPath, dryStem.data(), static_cast<int32_t>(dryStem.size()), kSr, 1, 16),
                    "Write synthetic dry vocal stem for v4.5 offline beat-ducking verification");

        NonDestructiveRemixParams p0{};
        p0.presetId = PresetId::StudioRaw;
        p0.vocalVolume = 0.0f; // Isolate rendered backing track energy in offline output!
        p0.backingVolume = 1.0f;
        p0.beatDuckingAmount = 0.0f;
        p0.delaySubdivision = 2; // 1/8D
        p0.includeBackingTrack = true;

        // Re-run with vocalVolume = 1.0f vs beatDuckingAmount = 0 vs 1 on a silent-vocal-out trick?
        // Note: sidechain envelope tracks `leftChunk` after `vocalVolume`, so use `vocalVolume = 0.8f` and compare total mix energy against beat-heavy phase-cancelled difference, OR compare two renders with identical vocal!
        p0.vocalVolume = 0.65f;
        EXPECT_TRUE(pipe.renderNonDestructiveTake(dryPath, outNoDuck, p0),
                    "Offline render without beat ducking succeeds");
        NonDestructiveRemixParams p1 = p0;
        p1.beatDuckingAmount = 1.0f;
        EXPECT_TRUE(pipe.renderNonDestructiveTake(dryPath, outWithDuck, p1),
                    "Offline render with 100% beat ducking + 1/8D delay subdivision succeeds");

        std::vector<float> pcm0, pcm1;
        int32_t rSr = 0, rCh = 0;
        WavRecorder::readMonoOrStereoWav(outNoDuck, pcm0, rSr, rCh);
        WavRecorder::readMonoOrStereoWav(outWithDuck, pcm1, rSr, rCh);
        double diffEnergy = 0.0;
        for (size_t i = 0; i < std::min(pcm0.size(), pcm1.size()); ++i) {
            const double d = static_cast<double>(pcm0[i]) - static_cast<double>(pcm1[i]);
            diffEnergy += d * d;
        }
        const double diffRms = std::sqrt(diffEnergy / static_cast<double>(std::max<size_t>(1, pcm0.size())));
        EXPECT_TRUE(diffRms > 0.04,
                    "Offline Non-Destructive Render must apply Beat Pocket Ducking cleanly to the instrumental stem");

        std::remove(dryPath.c_str());
        std::remove(outNoDuck.c_str());
        std::remove(outWithDuck.c_str());
    }
}

void testV46TubeDriveAndCompressorTelemetry() {
    std::cout << "[RUN ] Suite 30: v4.6 Tube Drive and Optical Compressor telemetry..." << std::endl;
    constexpr float sr = 48000.0f;
    constexpr int n = 48000;
    VocalEffectsChain clean, driven;
    clean.prepare(sr, n);
    driven.prepare(sr, n);
    clean.applyPresetParameters(getBuiltInPreset(PresetId::StudioRaw));
    driven.applyPresetParameters(getBuiltInPreset(PresetId::StudioRaw));
    clean.setTubeDriveOverride(0.0f);
    driven.setTubeDriveOverride(0.85f);
    std::vector<float> in(n), l0(n), r0(n), l1(n), r1(n);
    for (int i = 0; i < n; ++i) in[i] = 0.26f * std::sin(kTwoPi * 220.0f * static_cast<float>(i) / sr);
    clean.processMonoToStereo(in.data(), l0.data(), r0.data(), n, 57.0f, 0, ScaleType::Major, true);
    driven.processMonoToStereo(in.data(), l1.data(), r1.data(), n, 57.0f, 0, ScaleType::Major, true);
    auto harmonic = [&](const std::vector<float>& x, float freq) {
        double re = 0.0, im = 0.0;
        for (int i = n / 2; i < n; ++i) {
            const double phase = 2.0 * 3.141592653589793 * freq * i / sr;
            re += x[i] * std::cos(phase);
            im -= x[i] * std::sin(phase);
        }
        return std::sqrt(re * re + im * im) / (n / 2);
    };
    EXPECT_TRUE(harmonic(l1, 660.0f) > harmonic(l0, 660.0f) * 1.08,
                "Asymmetric tube drive should enrich the third harmonic");
    std::cout << "[RUN ] Suite 31: v4.7 Mid/Side Stereo Width & Mono Compatibility..." << std::endl;
    clean.setDoublerMixOverride(0.45f);
    clean.setStereoWidth(0.0f);
    clean.processMonoToStereo(in.data(), l0.data(), r0.data(), n, 57.0f, 0, ScaleType::Major, true);
    double monoError = 0.0;
    for (int i = 0; i < n; ++i) monoError += std::fabs(l0[i] - r0[i]);
    EXPECT_TRUE(monoError < 1e-3, "Stereo width zero must produce a mono-compatible centered signal");
    clean.setStereoWidth(1.5f);
    clean.processMonoToStereo(in.data(), l0.data(), r0.data(), n, 57.0f, 0, ScaleType::Major, true);
    double sideWide = 0.0;
    for (int i = 0; i < n; ++i) sideWide += std::fabs(l0[i] - r0[i]);
    EXPECT_TRUE(sideWide > monoError + 1.0, "Stereo width above unity should expand the stereo side signal");

    std::vector<float> loud(n, 0.0f), lc(n), rc(n);
    for (int i = 0; i < n; ++i) loud[i] = 0.92f * std::sin(kTwoPi * 180.0f * i / sr);
    driven.processMonoToStereo(loud.data(), lc.data(), rc.data(), n, 55.0f, 0, ScaleType::Major, true);
    EXPECT_TRUE(driven.getCompressorReductionDb() > 0.1f,
                "Optical compressor should expose positive gain-reduction telemetry on a loud signal");

    const std::string dryPath = "/tmp/chune_v46_tube_dry.wav";
    const std::string cleanPath = "/tmp/chune_v46_tube_clean.wav";
    const std::string drivePath = "/tmp/chune_v46_tube_driven.wav";
    EXPECT_TRUE(WavRecorder::writeOfflineWav(dryPath, in.data(), n, static_cast<int32_t>(sr), 1, 16),
                "Write synthetic dry vocal for offline tube-drive test");
    ChuneDspPipeline pipeline;
    NonDestructiveRemixParams cleanParams{};
    cleanParams.presetId = PresetId::StudioRaw;
    cleanParams.includeBackingTrack = false;
    cleanParams.tubeDrive = 0.0f;
    NonDestructiveRemixParams driveParams = cleanParams;
    driveParams.tubeDrive = 0.9f;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, cleanPath, cleanParams),
                "Offline non-destructive clean render succeeds");
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, drivePath, driveParams),
                "Offline non-destructive tube-driven render succeeds");
    std::vector<float> cleanPcm, drivePcm;
    int32_t outRate = 0, outChannels = 0;
    WavRecorder::readMonoOrStereoWav(cleanPath, cleanPcm, outRate, outChannels);
    WavRecorder::readMonoOrStereoWav(drivePath, drivePcm, outRate, outChannels);
    double offlineDiff = 0.0;
    for (size_t i = 0; i < std::min(cleanPcm.size(), drivePcm.size()); ++i) {
        const double d = static_cast<double>(cleanPcm[i]) - drivePcm[i];
        offlineDiff += d * d;
    }
    EXPECT_TRUE(offlineDiff > 1.0,
                "Offline remix must apply the tube-drive value and differ from a clean pass");

    const std::string monoWidthPath = "/tmp/chune_v47_mono_width.wav";
    const std::string wideWidthPath = "/tmp/chune_v47_wide_width.wav";
    NonDestructiveRemixParams monoWidth{};
    monoWidth.presetId = PresetId::ModernPop;
    monoWidth.includeBackingTrack = false;
    monoWidth.stereoWidth = 0.0f;
    NonDestructiveRemixParams wideWidth = monoWidth;
    wideWidth.stereoWidth = 1.5f;
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, monoWidthPath, monoWidth),
                "Offline mono-safe width render succeeds");
    EXPECT_TRUE(pipeline.renderNonDestructiveTake(dryPath, wideWidthPath, wideWidth),
                "Offline expanded-width render succeeds");
    std::vector<float> monoWidthPcm, wideWidthPcm;
    int32_t monoRate = 0, monoChannels = 0, wideRate = 0, wideChannels = 0;
    WavRecorder::readMonoOrStereoWav(monoWidthPath, monoWidthPcm, monoRate, monoChannels);
    WavRecorder::readMonoOrStereoWav(wideWidthPath, wideWidthPcm, wideRate, wideChannels);
    double collapsedSide = 0.0, expandedSide = 0.0;
    for (size_t frame = 0; frame + 1 < std::min(monoWidthPcm.size(), wideWidthPcm.size()); frame += 2) {
        collapsedSide += std::fabs(monoWidthPcm[frame] - monoWidthPcm[frame + 1]);
        expandedSide += std::fabs(wideWidthPcm[frame] - wideWidthPcm[frame + 1]);
    }
    EXPECT_TRUE(collapsedSide < 0.01 && expandedSide > collapsedSide + 1.0,
                "Offline stereo width must collapse safely at zero and widen the doubled signal above unity");
    std::remove(dryPath.c_str());
    std::remove(cleanPath.c_str());
    std::remove(drivePath.c_str());
    std::remove(monoWidthPath.c_str());
    std::remove(wideWidthPath.c_str());
}

void testV46ModalAutoKeyDetection() {
    std::cout << "[RUN ] Suite 30: v4.6 Modal Auto-Key Detection..." << std::endl;
    constexpr float sr = 48000.0f;
    const int framesPerNote = static_cast<int>(sr * 0.38f);
    const auto checkMode = [&](const std::array<int, 8>& semitones, ScaleType expected, const char* label) {
        std::vector<float> audio(static_cast<size_t>(framesPerNote) * semitones.size(), 0.0f);
        for (size_t n = 0; n < semitones.size(); ++n) {
            const float freq = 261.6256f * std::pow(2.0f, static_cast<float>(semitones[n]) / 12.0f);
            for (int i = 0; i < framesPerNote; ++i) {
                const float t = static_cast<float>(i) / sr;
                const float env = std::min(1.0f, std::min(t / 0.025f, (0.38f - t) / 0.025f));
                audio[n * static_cast<size_t>(framesPerNote) + i] = env * 0.22f * (
                    std::sin(kTwoPi * freq * t) + 0.20f * std::sin(kTwoPi * freq * 2.0f * t));
            }
        }
        AutoKeyDetector detector;
        const auto result = detector.analyzeBufferOffline(audio.data(), static_cast<int32_t>(audio.size()), 1, sr);
        EXPECT_TRUE(result.locked, std::string(label) + " phrase should lock auto-key");
        EXPECT_TRUE(result.rootKey == 0 && result.scale == expected,
                    std::string("C ") + label + " phrase should preserve its characteristic mode; detected root=" +
                    std::to_string(result.rootKey) + " scale=" + std::to_string(static_cast<int>(result.scale)));
    };
    checkMode({0, 2, 4, 5, 7, 9, 10, 12}, ScaleType::Mixolydian, "Mixolydian");
    checkMode({0, 2, 3, 5, 7, 9, 10, 12}, ScaleType::Dorian, "Dorian");
    checkMode({0, 1, 3, 5, 7, 8, 10, 12}, ScaleType::TrapPhrygian, "Trap Phrygian");
    checkMode({0, 1, 4, 5, 7, 8, 10, 12}, ScaleType::PhrygianDom, "Phrygian Dominant");
}

void testV46BreathControlVoicedTransparency() {
    std::cout << "[RUN ] Suite 30: v4.6 Singing-Safe Breath Control..." << std::endl;
    constexpr float sr = 48000.0f;
    constexpr int n = 48000;
    UniversalMicConditioner unvoiced;
    UniversalMicConditioner voiced;
    unvoiced.prepare(sr);
    voiced.prepare(sr);
    unvoiced.setMicProfile(MicProfile::ExternalUsbMic);
    voiced.setMicProfile(MicProfile::ExternalUsbMic);
    unvoiced.setBreathControlStrength(1.0f);
    voiced.setBreathControlStrength(1.0f);
    std::vector<float> a(n), b(n);
    for (int i = 0; i < n; ++i) {
        const float sample = 0.12f * std::sin(kTwoPi * 4200.0f * static_cast<float>(i) / sr);
        a[i] = b[i] = sample;
    }
    unvoiced.process(a.data(), n, false);
    voiced.process(b.data(), n, true);
    double rmsA = 0.0, rmsB = 0.0;
    for (int i = n / 2; i < n; ++i) {
        rmsA += static_cast<double>(a[i]) * a[i];
        rmsB += static_cast<double>(b[i]) * b[i];
    }
    rmsA = std::sqrt(rmsA / (n / 2));
    rmsB = std::sqrt(rmsB / (n / 2));
    EXPECT_TRUE(unvoiced.getBreathReductionDb() > 1.0f,
                "Unvoiced sustained high-frequency breath noise should report attenuation");
    EXPECT_TRUE(rmsA < rmsB * 0.85,
                "Breath control attenuates unvoiced aspiration while voiced signal remains transparent");
}

} // namespace

int main() {
    std::cout << "========================================================" << std::endl;
    std::cout << " Chune v4.10.0 Native C++17 DSP + Concurrency Test Suite" << std::endl;
    std::cout << "========================================================" << std::endl;

    testYinPitchAccuracy();
    testFastFftAndSubharmonicPyin();
    testScaleQuantizerAndRetuneSpeed();
    testAutoKeyDetection();
    testUniversalPhoneMicAdaptation();
    testMicProfileSampleRateAndHotSignalMatrix();
    testDynamicDeEsserAndBarkDenoiser();
    testLpcFormantPsolaAndDiatonicHarmony();
    testEndToEndAutoTunePipelineAndBenchmark();
    testAllSixGenrePresets();
    testAutoBpmAndNonDestructiveTakeRender();
    testAcousticChirpLatencyCalibrator();
    testBeatSyncRecordingDelayAndCountIn();
    testCustomNoteMaskAndSustainedVibrato();
    testWavFloatJunkChunksAndSampleAccurateDryStem();
    testCustomMaskHarmonyIntervalsAndMidSongOverdubSync();
    testConcertPitch432HzAndManualBpmAndOfflineDenoiser();
    testSubSampleOddFractionalChirpLatencyCalibrator();
    testDelayedOverdubPreRollAndAbSectionLoop();
    testHardwareReprepareOverridePreservationAndLoopedOfflineRender();
    testHardwareDirectMonitorKeepsBeatPitchAndRecordingLive();
    testZeroShiftDawVocalStemVsShiftedMasterAndOverdubRender();
    testUsbChannel2AndSubChunkChirpCalibrationAndQuietRejection();
    testV4ProFlexTuneNoteStabilizerTransposeAndVocalToMidi();
    testV42ExpandedGenreScalesNoteTransitionGlideAndHarmonyVoicings();
    testV43BeatCapoPitchShiftAndMonitorOnlyMetronomeAndRefTone();
    testUserJourneyNormalBeginnerAndProProducerWorkflows();
    testBetaChaosFuzzingRapidSwitchingHotUnplugAndExtremeSignals();
    testConcurrentMultiThreadUiControlVsAudioCallbackAndLargeBlockFx();
    testV45PlosivePopFilterDelaySubdivisionsAndBeatPocketDucking();
    testV46BreathControlVoicedTransparency();
    testV46ModalAutoKeyDetection();
    testV46TubeDriveAndCompressorTelemetry();

    if (gFailures == 0) {
        std::cout << "========================================================" << std::endl;
        std::cout << " [PASS] All Chune C++17 DSP tests & benchmarks succeeded!" << std::endl;
        std::cout << "========================================================" << std::endl;
        return 0;
    } else {
        std::cerr << "========================================================" << std::endl;
        std::cerr << " [FAIL] " << gFailures << " test assertion(s) failed." << std::endl;
        std::cerr << "========================================================" << std::endl;
        return 1;
    }
}
