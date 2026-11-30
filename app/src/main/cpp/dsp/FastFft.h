#pragma once

#include "DspMath.h"
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <vector>

#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define CHUNE_HAS_NEON 1
#else
#define CHUNE_HAS_NEON 0
#endif

namespace chune::dsp {

/**
 * FastFft
 * Zero-allocation in-place Radix-2 Cooley-Tukey FFT & Wiener-Khinchin Autocorrelation.
 * Precomputes bit-reversal tables and twiddle factors during init(N) so real-time
 * pitch tracking & Bark-band spectral denoising run in O(N log N) with zero heap churn.
 */
class FastFft {
public:
    void init(int32_t fftSizePowerOfTwo) {
        int32_t n = 1;
        int32_t log2n = 0;
        while (n < fftSizePowerOfTwo) {
            n <<= 1;
            log2n++;
        }
        size_ = n;
        log2Size_ = log2n;

        bitRev_.resize(static_cast<size_t>(size_));
        for (int32_t i = 0; i < size_; ++i) {
            int32_t rev = 0;
            int32_t x = i;
            for (int32_t b = 0; b < log2Size_; ++b) {
                rev = (rev << 1) | (x & 1);
                x >>= 1;
            }
            bitRev_[i] = rev;
        }

        // Precompute cos/sin twiddles for all stages
        twiddleCos_.resize(static_cast<size_t>(size_ / 2));
        twiddleSin_.resize(static_cast<size_t>(size_ / 2));
        for (int32_t k = 0; k < size_ / 2; ++k) {
            const float angle = -kTwoPi * static_cast<float>(k) / static_cast<float>(size_);
            twiddleCos_[k] = std::cos(angle);
            twiddleSin_[k] = std::sin(angle);
        }

        scratchRe_.assign(static_cast<size_t>(size_), 0.0f);
        scratchIm_.assign(static_cast<size_t>(size_), 0.0f);
    }

    int32_t size() const { return size_; }

    // In-place complex FFT (inverse = false -> forward, inverse = true -> IFFT scaled by 1/N)
    void transformComplex(float* __restrict re, float* __restrict im, bool inverse) const {
        const int32_t n = size_;
        if (n <= 1) return;

        // Bit-reversal permutation
        for (int32_t i = 0; i < n; ++i) {
            const int32_t j = bitRev_[i];
            if (i < j) {
                std::swap(re[i], re[j]);
                std::swap(im[i], im[j]);
            }
        }

        const float signFlip = inverse ? -1.0f : 1.0f;

        // Radix-2 butterfly stages
        for (int32_t len = 2, step = n / 2; len <= n; len <<= 1, step >>= 1) {
            const int32_t half = len >> 1;
            for (int32_t i = 0; i < n; i += len) {
                int32_t twIdx = 0;
                for (int32_t j = 0; j < half; ++j, twIdx += step) {
                    const float wRe = twiddleCos_[twIdx];
                    const float wIm = twiddleSin_[twIdx] * signFlip;

                    const int32_t u = i + j;
                    const int32_t v = u + half;

                    const float tRe = re[v] * wRe - im[v] * wIm;
                    const float tIm = re[v] * wIm + im[v] * wRe;

                    re[v] = re[u] - tRe;
                    im[v] = im[u] - tIm;
                    re[u] += tRe;
                    im[u] += tIm;
                }
            }
        }

        if (inverse) {
            const float invN = 1.0f / static_cast<float>(n);
#if CHUNE_HAS_NEON
            const float32x4_t vInvN = vdupq_n_f32(invN);
            int32_t i = 0;
            for (; i + 4 <= n; i += 4) {
                vst1q_f32(re + i, vmulq_f32(vld1q_f32(re + i), vInvN));
                vst1q_f32(im + i, vmulq_f32(vld1q_f32(im + i), vInvN));
            }
            for (; i < n; ++i) {
                re[i] *= invN;
                im[i] *= invN;
            }
#else
            for (int32_t i = 0; i < n; ++i) {
                re[i] *= invN;
                im[i] *= invN;
            }
#endif
        }
    }

    /**
     * Wiener-Khinchin Exact Cross-Correlation for YIN:
     * Computes r(tau) = sum_{j=0}^{W-1} x[j] * x[j + tau] for tau = 0 .. maxTau
     * in O(N log N) time using two zero-padded FFTs (A = x[0..W-1], B = x[0..W+maxTau-1]).
     * Requires size_ >= 2 * (W + maxTau).
     */
    void crossCorrelateYin(const float* x,
                           int32_t W,
                           int32_t maxTau,
                           float* outCorr,
                           float* workBRe,
                           float* workBIm) {
        const int32_t n = size_;
        // Transform A: first W samples zero-padded to n
        for (int32_t i = 0; i < W; ++i) {
            scratchRe_[i] = x[i];
            scratchIm_[i] = 0.0f;
        }
        for (int32_t i = W; i < n; ++i) {
            scratchRe_[i] = 0.0f;
            scratchIm_[i] = 0.0f;
        }
        transformComplex(scratchRe_.data(), scratchIm_.data(), false);

        // Transform B: W + maxTau samples zero-padded to n
        const int32_t lenB = std::min(W + maxTau + 1, n);
        for (int32_t i = 0; i < lenB; ++i) {
            workBRe[i] = x[i];
            workBIm[i] = 0.0f;
        }
        for (int32_t i = lenB; i < n; ++i) {
            workBRe[i] = 0.0f;
            workBIm[i] = 0.0f;
        }
        transformComplex(workBRe, workBIm, false);

        // Multiply conj(A) * B so IFFT[tau] = sum_{j=0}^{W-1} A[j] * B[j + tau]
#if CHUNE_HAS_NEON
        int32_t k = 0;
        for (; k + 4 <= n; k += 4) {
            const float32x4_t aRe = vld1q_f32(scratchRe_.data() + k);
            const float32x4_t aIm = vld1q_f32(scratchIm_.data() + k);
            const float32x4_t bRe = vld1q_f32(workBRe + k);
            const float32x4_t bIm = vld1q_f32(workBIm + k);

            // conj(A) * B = (aRe*bRe + aIm*bIm) + j*(aRe*bIm - aIm*bRe)
            const float32x4_t pRe = vmlaq_f32(vmulq_f32(aRe, bRe), aIm, bIm);
            const float32x4_t pIm = vmlsq_f32(vmulq_f32(aRe, bIm), aIm, bRe);
            vst1q_f32(scratchRe_.data() + k, pRe);
            vst1q_f32(scratchIm_.data() + k, pIm);
        }
        for (; k < n; ++k) {
            const float aRe = scratchRe_[k];
            const float aIm = scratchIm_[k];
            const float bRe = workBRe[k];
            const float bIm = workBIm[k];
            scratchRe_[k] = aRe * bRe + aIm * bIm;
            scratchIm_[k] = aRe * bIm - aIm * bRe;
        }
#else
        for (int32_t k = 0; k < n; ++k) {
            const float aRe = scratchRe_[k];
            const float aIm = scratchIm_[k];
            const float bRe = workBRe[k];
            const float bIm = workBIm[k];
            scratchRe_[k] = aRe * bRe + aIm * bIm;
            scratchIm_[k] = aRe * bIm - aIm * bRe;
        }
#endif

        transformComplex(scratchRe_.data(), scratchIm_.data(), true);
        for (int32_t tau = 0; tau <= maxTau; ++tau) {
            outCorr[tau] = scratchRe_[tau];
        }
    }

private:
    int32_t size_ = 0;
    int32_t log2Size_ = 0;
    std::vector<int32_t> bitRev_;
    std::vector<float> twiddleCos_;
    std::vector<float> twiddleSin_;
    std::vector<float> scratchRe_;
    std::vector<float> scratchIm_;
};

} // namespace chune::dsp
