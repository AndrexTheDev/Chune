#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace chune::dsp {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;
constexpr float kEpsilon = 1.0e-12f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float dbToLinear(float db) {
    return std::pow(10.0f, db * 0.05f);
}

inline float linearToDb(float lin) {
    return 20.0f * std::log10(std::max(lin, kEpsilon));
}

inline float hzToMidi(float hz, float a4Hz = 440.0f) {
    if (hz <= 0.0f || a4Hz <= 0.0f) return 0.0f;
    return 69.0f + 12.0f * std::log2(hz / a4Hz);
}

inline float midiToHz(float midi, float a4Hz = 440.0f) {
    return a4Hz * std::pow(2.0f, (midi - 69.0f) / 12.0f);
}

inline float centsBetweenHz(float measuredHz, float targetHz) {
    if (measuredHz <= 0.0f || targetHz <= 0.0f) return 0.0f;
    return 1200.0f * std::log2(measuredHz / targetHz);
}

inline float semitonesToRatio(float semitones) {
    return std::pow(2.0f, semitones / 12.0f);
}

// Compute 1-pole smoothing coefficient for a given time constant tauMs at sample/frame rate
inline float calcOnePoleCoeff(float tauMs, float updateRateHz) {
    if (tauMs <= 0.05f || updateRateHz <= 0.0f) return 0.0f;
    const float tauSec = tauMs * 0.001f;
    return std::exp(-1.0f / (tauSec * updateRateHz));
}

// Soft-knee saturator / limiter helper: smooth asymptotic ceiling near +/-limit
inline float softClip(float x, float ceiling = 0.966f) {
    const float absX = std::fabs(x);
    const float knee = ceiling * 0.82f;
    if (absX <= knee) {
        return x;
    }
    const float sign = (x >= 0.0f) ? 1.0f : -1.0f;
    const float excess = (absX - knee) / std::max(ceiling - knee, 1e-4f);
    const float shaped = knee + (ceiling - knee) * std::tanh(excess);
    return sign * std::min(shaped, ceiling);
}

} // namespace chune::dsp
