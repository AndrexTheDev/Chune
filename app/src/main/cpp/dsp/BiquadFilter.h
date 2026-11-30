#pragma once

#include "DspMath.h"
#include <cmath>

namespace chune::dsp {

/**
 * Zero-allocation Transposed Direct-Form II Biquad Filter.
 * Used for rumble HPF, MEMS mic high-shelf de-harshing, vocal warmth/presence EQ,
 * and YIN pitch-tracker anti-alias low-pass filtering.
 */
class BiquadFilter {
public:
    void reset() {
        z1_ = 0.0f;
        z2_ = 0.0f;
    }

    void setBypass() {
        b0_ = 1.0f;
        b1_ = 0.0f;
        b2_ = 0.0f;
        a1_ = 0.0f;
        a2_ = 0.0f;
    }

    void setHighPass(float sampleRate, float cutoffHz, float q = 0.70710678f) {
        if (sampleRate <= 0.0f || cutoffHz <= 5.0f || cutoffHz >= sampleRate * 0.49f) {
            setBypass();
            return;
        }
        const float w0 = kTwoPi * cutoffHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.1f));

        const float b0 = (1.0f + cosW0) * 0.5f;
        const float b1 = -(1.0f + cosW0);
        const float b2 = (1.0f + cosW0) * 0.5f;
        const float a0 = 1.0f + alpha;
        const float a1 = -2.0f * cosW0;
        const float a2 = 1.0f - alpha;
        normalize(b0, b1, b2, a0, a1, a2);
    }

    void setLowPass(float sampleRate, float cutoffHz, float q = 0.70710678f) {
        if (sampleRate <= 0.0f || cutoffHz <= 10.0f || cutoffHz >= sampleRate * 0.49f) {
            setBypass();
            return;
        }
        const float w0 = kTwoPi * cutoffHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.1f));

        const float b0 = (1.0f - cosW0) * 0.5f;
        const float b1 = 1.0f - cosW0;
        const float b2 = (1.0f - cosW0) * 0.5f;
        const float a0 = 1.0f + alpha;
        const float a1 = -2.0f * cosW0;
        const float a2 = 1.0f - alpha;
        normalize(b0, b1, b2, a0, a1, a2);
    }

    void setHighShelf(float sampleRate, float shelfHz, float gainDb, float slopeQ = 0.70710678f) {
        if (sampleRate <= 0.0f || shelfHz <= 20.0f || shelfHz >= sampleRate * 0.48f ||
            std::fabs(gainDb) < 0.05f) {
            setBypass();
            return;
        }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * shelfHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(slopeQ, 0.1f));
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;

        const float b0 = A * ((A + 1.0f) + (A - 1.0f) * cosW0 + twoSqrtAAlpha);
        const float b1 = -2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosW0);
        const float b2 = A * ((A + 1.0f) + (A - 1.0f) * cosW0 - twoSqrtAAlpha);
        const float a0 = (A + 1.0f) - (A - 1.0f) * cosW0 + twoSqrtAAlpha;
        const float a1 = 2.0f * ((A - 1.0f) - (A + 1.0f) * cosW0);
        const float a2 = (A + 1.0f) - (A - 1.0f) * cosW0 - twoSqrtAAlpha;
        normalize(b0, b1, b2, a0, a1, a2);
    }

    void setLowShelf(float sampleRate, float shelfHz, float gainDb, float slopeQ = 0.70710678f) {
        if (sampleRate <= 0.0f || shelfHz <= 20.0f || shelfHz >= sampleRate * 0.48f ||
            std::fabs(gainDb) < 0.05f) {
            setBypass();
            return;
        }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * shelfHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(slopeQ, 0.1f));
        const float twoSqrtAAlpha = 2.0f * std::sqrt(A) * alpha;

        const float b0 = A * ((A + 1.0f) - (A - 1.0f) * cosW0 + twoSqrtAAlpha);
        const float b1 = 2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosW0);
        const float b2 = A * ((A + 1.0f) - (A - 1.0f) * cosW0 - twoSqrtAAlpha);
        const float a0 = (A + 1.0f) + (A - 1.0f) * cosW0 + twoSqrtAAlpha;
        const float a1 = -2.0f * ((A - 1.0f) + (A + 1.0f) * cosW0);
        const float a2 = (A + 1.0f) + (A - 1.0f) * cosW0 - twoSqrtAAlpha;
        normalize(b0, b1, b2, a0, a1, a2);
    }

    void setPeakingEq(float sampleRate, float centerHz, float q, float gainDb) {
        if (sampleRate <= 0.0f || centerHz <= 20.0f || centerHz >= sampleRate * 0.48f ||
            std::fabs(gainDb) < 0.05f) {
            setBypass();
            return;
        }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = kTwoPi * centerHz / sampleRate;
        const float cosW0 = std::cos(w0);
        const float sinW0 = std::sin(w0);
        const float alpha = sinW0 / (2.0f * std::max(q, 0.1f));

        const float b0 = 1.0f + alpha * A;
        const float b1 = -2.0f * cosW0;
        const float b2 = 1.0f - alpha * A;
        const float a0 = 1.0f + alpha / A;
        const float a1 = -2.0f * cosW0;
        const float a2 = 1.0f - alpha / A;
        normalize(b0, b1, b2, a0, a1, a2);
    }

    inline float process(float x) {
        const float y = b0_ * x + z1_;
        z1_ = b1_ * x - a1_ * y + z2_;
        z2_ = b2_ * x - a2_ * y;
        return y;
    }

private:
    void normalize(float b0, float b1, float b2, float a0, float a1, float a2) {
        const float invA0 = 1.0f / a0;
        b0_ = b0 * invA0;
        b1_ = b1 * invA0;
        b2_ = b2 * invA0;
        a1_ = a1 * invA0;
        a2_ = a2 * invA0;
    }

    float b0_ = 1.0f;
    float b1_ = 0.0f;
    float b2_ = 0.0f;
    float a1_ = 0.0f;
    float a2_ = 0.0f;
    float z1_ = 0.0f;
    float z2_ = 0.0f;
};

} // namespace chune::dsp
