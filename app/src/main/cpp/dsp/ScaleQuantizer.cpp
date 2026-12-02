#include "ScaleQuantizer.h"
#include "YinPitchDetector.h"
#include <cmath>

namespace chune::dsp {

namespace {

// 12-semitone scale masks relative to root (bit i = interval i semitones above root)
constexpr uint16_t getScaleBitmask(ScaleType scale) {
    switch (scale) {
        case ScaleType::Chromatic:
            return 0b111111111111; // All 12 semitones
        case ScaleType::Major:
            // 0, 2, 4, 5, 7, 9, 11
            return (1 << 0) | (1 << 2) | (1 << 4) | (1 << 5) | (1 << 7) | (1 << 9) | (1 << 11);
        case ScaleType::NaturalMinor:
            // 0, 2, 3, 5, 7, 8, 10
            return (1 << 0) | (1 << 2) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 8) | (1 << 10);
        case ScaleType::HarmonicMinor:
            // 0, 2, 3, 5, 7, 8, 11
            return (1 << 0) | (1 << 2) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 8) | (1 << 11);
        case ScaleType::MajorPentatonic:
            // 0, 2, 4, 7, 9
            return (1 << 0) | (1 << 2) | (1 << 4) | (1 << 7) | (1 << 9);
        case ScaleType::MinorPentatonic:
            // 0, 3, 5, 7, 10
            return (1 << 0) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 10);
        case ScaleType::Blues:
            // 0, 3, 5, 6, 7, 10
            return (1 << 0) | (1 << 3) | (1 << 5) | (1 << 6) | (1 << 7) | (1 << 10);
        case ScaleType::TrapPhrygian:
            // 0, 1, 3, 5, 7, 8, 10 (Dark Trap / Drill signature minor-b2 scale)
            return (1 << 0) | (1 << 1) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 8) | (1 << 10);
        case ScaleType::Dorian:
            // 0, 2, 3, 5, 7, 9, 10 (R&B / Neo-Soul / Funk / House minor-natural-6th)
            return (1 << 0) | (1 << 2) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 9) | (1 << 10);
        case ScaleType::Mixolydian:
            // 0, 2, 4, 5, 7, 9, 10 (Afrobeats / Gospel / Pop-Rock dominant-b7)
            return (1 << 0) | (1 << 2) | (1 << 4) | (1 << 5) | (1 << 7) | (1 << 9) | (1 << 10);
        case ScaleType::MelodicMinor:
            // 0, 2, 3, 5, 7, 9, 11 (Jazz / Contemporary R&B ascending minor)
            return (1 << 0) | (1 << 2) | (1 << 3) | (1 << 5) | (1 << 7) | (1 << 9) | (1 << 11);
        case ScaleType::PhrygianDom:
            // 0, 1, 4, 5, 7, 8, 10 (Hijaz / Flamenco / Reggaeton / Drill exotic major-3rd b2)
            return (1 << 0) | (1 << 1) | (1 << 4) | (1 << 5) | (1 << 7) | (1 << 8) | (1 << 10);
    }
    return 0b111111111111;
}

// Krumhansl-Kessler / Temperley normalized tonal profiles
constexpr std::array<float, 12> kMajorProfile = {
    6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f,
    2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
};

constexpr std::array<float, 12> kMinorProfile = {
    6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f,
    2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
};

// v4.6 Modal Genre Profiles (Trap Phrygian b2, R&B Dorian nat6, Afrobeats Mixolydian b7, Hijaz Phrygian Dom)
constexpr std::array<float, 12> kTrapPhrygianProfile = {
    6.40f, 5.15f, 2.10f, 5.10f, 2.30f, 3.60f,
    2.40f, 4.85f, 4.10f, 2.40f, 3.45f, 2.20f
};

constexpr std::array<float, 12> kDorianProfile = {
    6.35f, 2.35f, 3.60f, 5.25f, 2.40f, 3.60f,
    2.45f, 4.85f, 2.25f, 4.65f, 3.85f, 2.40f
};

constexpr std::array<float, 12> kMixolydianProfile = {
    6.35f, 2.20f, 3.55f, 2.30f, 4.45f, 3.95f,
    2.40f, 5.15f, 2.30f, 3.65f, 4.45f, 2.15f
};

constexpr std::array<float, 12> kPhrygianDomProfile = {
    6.40f, 5.05f, 2.05f, 2.25f, 5.15f, 3.70f,
    2.35f, 4.90f, 4.05f, 2.35f, 3.45f, 2.15f
};

const std::array<float, 12>& profileForDetectedScale(ScaleType scale) {
    switch (scale) {
        case ScaleType::Major:        return kMajorProfile;
        case ScaleType::TrapPhrygian: return kTrapPhrygianProfile;
        case ScaleType::Dorian:       return kDorianProfile;
        case ScaleType::Mixolydian:   return kMixolydianProfile;
        case ScaleType::PhrygianDom:  return kPhrygianDomProfile;
        default:                      return kMinorProfile;
    }
}

ScaleType refineModalScale(const std::array<float, 12>& chroma,
                           int32_t root,
                           ScaleType baseScale) {
    const auto deg = [&](int32_t semi) -> float {
        return chroma[(root + semi) % 12];
    };
    const float tonic = std::max(deg(0), 1e-6f);

    if (baseScale == ScaleType::NaturalMinor) {
        const float b2   = deg(1);
        const float nat2 = deg(2);
        const float min3 = deg(3);
        const float maj3 = deg(4);
        const float min6 = deg(8);
        const float nat6 = deg(9);

        // Phrygian Dominant (Hijaz / Reggaeton / Drill): strong b2 AND Major 3rd dominating Minor 3rd
        if (b2 > tonic * 0.18f && b2 > nat2 * 1.45f && maj3 > min3 * 1.25f) {
            return ScaleType::PhrygianDom;
        }
        // Dark Trap Phrygian: prominent b2 half-step tension dominating natural 2nd
        if (b2 > tonic * 0.18f && b2 > nat2 * 1.45f) {
            return ScaleType::TrapPhrygian;
        }
        // R&B / Neo-Soul Dorian: minor 3rd + raised natural 6th clearly dominating b6
        if (min3 > maj3 * 1.15f && nat6 > tonic * 0.20f && nat6 > min6 * 1.55f) {
            return ScaleType::Dorian;
        }
    } else if (baseScale == ScaleType::Major) {
        const float b2   = deg(1);
        const float nat2 = deg(2);
        const float min3 = deg(3);
        const float maj3 = deg(4);
        const float b7   = deg(10);
        const float maj7 = deg(11);

        // Phrygian Dominant when major 3rd + b2 initially correlated closer to Major
        if (b2 > tonic * 0.18f && b2 > nat2 * 1.45f && maj3 > min3 * 1.25f) {
            return ScaleType::PhrygianDom;
        }
        // Afrobeats / Pop-Rock Mixolydian: Major 3rd + dominant b7 clearly dominating Major 7th
        if (maj3 > min3 * 1.15f && b7 > tonic * 0.20f && b7 > maj7 * 1.55f) {
            return ScaleType::Mixolydian;
        }
    }
    return baseScale;
}

float pearsonCorrelation(const std::array<float, 12>& chroma,
                         const std::array<float, 12>& profile,
                         int32_t rootOffset) {
    float meanX = 0.0f;
    float meanY = 0.0f;
    for (int i = 0; i < 12; ++i) {
        meanX += chroma[i];
        meanY += profile[i];
    }
    meanX /= 12.0f;
    meanY /= 12.0f;

    float num = 0.0f;
    float denX = 0.0f;
    float denY = 0.0f;
    for (int i = 0; i < 12; ++i) {
        const float dx = chroma[(i + rootOffset) % 12] - meanX;
        const float dy = profile[i] - meanY;
        num += dx * dy;
        denX += dx * dx;
        denY += dy * dy;
    }
    const float denom = std::sqrt(denX * denY);
    if (denom < 1e-9f) return 0.0f;
    return num / denom;
}

} // namespace

void ScaleQuantizer::prepare(float controlUpdateRateHz) {
    updateRateHz_ = (controlUpdateRateHz > 10.0f) ? controlUpdateRateHz : 375.0f;
    reset();
}

void ScaleQuantizer::reset() {
    hasLockedNote_ = false;
    lockedTargetMidi_ = 60.0f;
    glidedTargetMidi_ = 60.0f;
    pendingCandidateMidi_ = 60.0f;
    pendingCandidateFrames_ = 0;
    smoothedShiftSemitones_ = 0.0f;
    sustainedFramesOnNote_ = 0;
    vibratoPhase_ = 0.0f;
}

uint16_t ScaleQuantizer::getEffectivePitchClassMask() const {
    if ((customNoteMask_ & 0x0FFFU) != 0U) {
        return static_cast<uint16_t>(customNoteMask_ & 0x0FFFU);
    }
    uint16_t absMask = 0U;
    for (int32_t pc = 0; pc < 12; ++pc) {
        if (isNoteInScale(pc, rootKey_, scaleType_)) {
            absMask |= static_cast<uint16_t>(1U << pc);
        }
    }
    return absMask;
}

bool ScaleQuantizer::isNoteInScale(int32_t pitchClass, int32_t rootKey, ScaleType scale) {
    const int32_t rel = (((pitchClass - rootKey) % 12) + 12) % 12;
    const uint16_t mask = getScaleBitmask(scale);
    return ((mask >> rel) & 1U) != 0;
}

const char* ScaleQuantizer::noteName(int32_t pitchClass) {
    static constexpr const char* kNames[12] = {
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    };
    const int32_t idx = ((pitchClass % 12) + 12) % 12;
    return kNames[idx];
}

float ScaleQuantizer::snapToNearestScaleMidi(float inputMidi) {
    const int32_t centerMidi = static_cast<int32_t>(std::round(inputMidi));
    int32_t bestMidi = centerMidi;
    float bestDist = 999.0f;
    const uint16_t effMask = getEffectivePitchClassMask();

    for (int32_t candidate = centerMidi - 6; candidate <= centerMidi + 6; ++candidate) {
        const int32_t pc = ((candidate % 12) + 12) % 12;
        if (((effMask >> pc) & 1U) != 0U) {
            const float dist = std::fabs(inputMidi - static_cast<float>(candidate));
            if (dist < bestDist) {
                bestDist = dist;
                bestMidi = candidate;
            }
        }
    }
    return static_cast<float>(bestMidi);
}

QuantizedPitchResult ScaleQuantizer::update(float detectedHz, bool voiced, float confidence) {
    QuantizedPitchResult out{};

    if (!voiced || detectedHz <= 40.0f || confidence < 0.25f) {
        // Unvoiced / breath / silence: smoothly decay shift ratio toward transposeSemitones_
        const float releaseAlpha = calcOnePoleCoeff(18.0f, updateRateHz_);
        smoothedShiftSemitones_ = releaseAlpha * smoothedShiftSemitones_ +
                                  (1.0f - releaseAlpha) * transposeSemitones_;
        hasLockedNote_ = false;
        pendingCandidateFrames_ = 0;
        sustainedFramesOnNote_ = 0;
        out.pitchRatio = semitonesToRatio(smoothedShiftSemitones_);
        return out;
    }

    const float detectedMidi = hzToMidi(detectedHz, a4Hz_);
    const float candidateTarget = snapToNearestScaleMidi(detectedMidi);

    // 18-cent note-boundary hysteresis + v4.0 Slate-style Note Stabilizer anti-flutter hold:
    // Keep previous target note unless the singer moves decisively (> 0.18 semitones past midpoint)
    // AND sustains the new candidate for at least `requiredStabFrames` (eliminating consonant/scoop warble!).
    const int32_t requiredStabFrames = std::max(
        1,
        static_cast<int32_t>(std::round((noteStabilizerMs_ * 0.001f) * updateRateHz_)));

    if (!hasLockedNote_) {
        lockedTargetMidi_ = candidateTarget;
        glidedTargetMidi_ = candidateTarget;
        pendingCandidateMidi_ = candidateTarget;
        pendingCandidateFrames_ = 0;
        hasLockedNote_ = true;
        sustainedFramesOnNote_ = 1;
    } else if (std::fabs(candidateTarget - lockedTargetMidi_) > 0.01f) {
        const float distToCurrent = std::fabs(detectedMidi - lockedTargetMidi_);
        const float distToCandidate = std::fabs(detectedMidi - candidateTarget);
        if (distToCandidate + 0.18f < distToCurrent) {
            if (std::fabs(candidateTarget - pendingCandidateMidi_) < 0.01f) {
                pendingCandidateFrames_++;
            } else {
                pendingCandidateMidi_ = candidateTarget;
                pendingCandidateFrames_ = 1;
            }
            if (pendingCandidateFrames_ >= requiredStabFrames) {
                lockedTargetMidi_ = candidateTarget;
                pendingCandidateFrames_ = 0;
                sustainedFramesOnNote_ = 1;
            } else {
                sustainedFramesOnNote_++;
            }
        } else {
            pendingCandidateFrames_ = 0;
            sustainedFramesOnNote_++;
        }
    } else {
        pendingCandidateFrames_ = 0;
        sustainedFramesOnNote_++;
    }

    // v4.2 Waves Tune Real-Time Benchmark: Note Transition Glide (`noteTransitionMs_`)
    // Smooths step transitions between distinct scale notes (portamento) while keeping held notes rock-solid!
    if (noteTransitionMs_ <= 0.5f) {
        glidedTargetMidi_ = lockedTargetMidi_;
    } else {
        const float transAlpha = calcOnePoleCoeff(noteTransitionMs_ * 0.333f, updateRateHz_);
        glidedTargetMidi_ = transAlpha * glidedTargetMidi_ + (1.0f - transAlpha) * lockedTargetMidi_;
    }

    const float rawErrorSemitones = glidedTargetMidi_ - detectedMidi;
    const float discreteErrorSemitones = lockedTargetMidi_ - detectedMidi;
    const float absErrCents = std::fabs(discreteErrorSemitones) * 100.0f;

    // v4.0 Antares-style Flex-Tune: expressive pitch window that tightens notes settled near
    // a scale degree while allowing intentional wide vocal scoops, bends, and expressive glides!
    float effectiveAmount = correctionAmount_;
    if (flexTune_ > 0.01f) {
        // Window narrows from 95 cents down to 22 cents as flexTune_ approaches 1.0
        const float flexWindowCents = 95.0f - 73.0f * flexTune_;
        if (absErrCents > flexWindowCents) {
            const float excess = clampf((absErrCents - flexWindowCents) / 65.0f, 0.0f, 1.0f);
            effectiveAmount *= (1.0f - 0.88f * flexTune_ * excess);
        }
    }

    // Humanize: on sustained notes (> ~110 ms), allow subtle natural micro-drift/vibrato
    // proportional to humanize_ while still pulling larger pitch errors cleanly into tune.
    const float holdTimeMs = (static_cast<float>(sustainedFramesOnNote_) / updateRateHz_) * 1000.0f;
    if (humanize_ > 0.01f && holdTimeMs > 110.0f) {
        const float deadzoneCents = humanize_ * 26.0f; // Up to 26 cents gentle vibrato window
        if (absErrCents < deadzoneCents) {
            const float relax = (absErrCents / std::max(deadzoneCents, 1.0f));
            effectiveAmount *= (1.0f - 0.65f * humanize_ * (1.0f - relax));
        }
    }

    // Clamp maximum pitch jump to +/- 7 semitones, then add Pro Transpose/Octave shift (-12..+12 st)
    float desiredShift = clampf(rawErrorSemitones * effectiveAmount, -7.0f, 7.0f) + transposeSemitones_;

    // Optional delayed-onset natural studio vibrato (5.6 Hz, smoothly ramping in after 210 ms hold)
    if (vibratoDepthCents_ > 0.2f && holdTimeMs > 210.0f) {
        const float ramp = clampf((holdTimeMs - 210.0f) / 240.0f, 0.0f, 1.0f);
        vibratoPhase_ += 5.6f / updateRateHz_;
        if (vibratoPhase_ >= 1.0f) vibratoPhase_ -= 1.0f;
        const float vibSemitones = (vibratoDepthCents_ * 0.01f) * ramp * std::sin(kTwoPi * vibratoPhase_);
        desiredShift += vibSemitones;
    } else {
        vibratoPhase_ = 0.0f;
    }

    // Retune Speed Smoother: tau = retuneSpeedMs / 3 so that 95% convergence occurs in retuneSpeedMs!
    // At 0 ms (Trap / Hard Tune), alpha = 0 -> immediate stair-step snap!
    if (retuneSpeedMs_ <= 0.5f) {
        smoothedShiftSemitones_ = desiredShift;
    } else {
        const float alpha = calcOnePoleCoeff(retuneSpeedMs_ * 0.333f, updateRateHz_);
        smoothedShiftSemitones_ = alpha * smoothedShiftSemitones_ + (1.0f - alpha) * desiredShift;
    }

    const float transposedTargetMidi = lockedTargetMidi_ + std::round(transposeSemitones_);
    const int32_t midiInt = static_cast<int32_t>(std::round(transposedTargetMidi));
    out.detectedMidi = detectedMidi;
    out.targetMidi = transposedTargetMidi;
    out.smoothedTargetMidi = detectedMidi + smoothedShiftSemitones_;
    out.pitchRatio = semitonesToRatio(smoothedShiftSemitones_);
    out.centsError = (detectedMidi - lockedTargetMidi_) * 100.0f; // negative = flat, positive = sharp
    out.targetNoteClass = ((midiInt % 12) + 12) % 12;
    out.targetOctave = static_cast<int32_t>(std::floor(static_cast<float>(midiInt) / 12.0f)) - 1;
    return out;
}

// ============================================================================
// AutoKeyDetector
// ============================================================================

void AutoKeyDetector::reset() {
    chromaHistogram_.fill(0.0f);
    totalWeight_ = 0.0f;
    currentKey_ = {0, ScaleType::NaturalMinor, 0.0f, false};
}

void AutoKeyDetector::feedPitch(float frequencyHz, float pitchConfidence, float durationWeight) {
    if (frequencyHz < 55.0f || frequencyHz > 1200.0f || pitchConfidence < 0.65f) {
        return;
    }
    const float midi = hzToMidi(frequencyHz, a4Hz_);
    const int32_t nearestMidi = static_cast<int32_t>(std::round(midi));
    const int32_t pc = ((nearestMidi % 12) + 12) % 12;

    // Gentle exponential forgetting factor so key adapts over multi-minute live sessions
    if (totalWeight_ > 450.0f) {
        for (float& bin : chromaHistogram_) {
            bin *= 0.996f;
        }
        totalWeight_ *= 0.996f;
    }

    const float w = pitchConfidence * durationWeight;
    chromaHistogram_[pc] += w;
    totalWeight_ += w;

    // Need ~1.5 seconds of confident pitched singing before locking key automatically
    if (totalWeight_ >= 35.0f) {
        evaluateProfiles();
    }
}

void AutoKeyDetector::evaluateProfiles() {
    int32_t bestRoot = 0;
    ScaleType bestScale = ScaleType::NaturalMinor;
    float bestCorr = -2.0f;
    float secondBestCorr = -2.0f;

    for (int32_t root = 0; root < 12; ++root) {
        const float majCorr = pearsonCorrelation(chromaHistogram_, kMajorProfile, root);
        if (majCorr > bestCorr) {
            secondBestCorr = bestCorr;
            bestCorr = majCorr;
            bestRoot = root;
            bestScale = ScaleType::Major;
        } else if (majCorr > secondBestCorr) {
            secondBestCorr = majCorr;
        }

        const float minCorr = pearsonCorrelation(chromaHistogram_, kMinorProfile, root);
        if (minCorr > bestCorr) {
            secondBestCorr = bestCorr;
            bestCorr = minCorr;
            bestRoot = root;
            bestScale = ScaleType::NaturalMinor;
        } else if (minCorr > secondBestCorr) {
            secondBestCorr = minCorr;
        }
    }

    // Stage 2: Modal Color Refinement. Scan all candidate tonics instead of only the winning
    // Major/Minor tonic: relative-key ambiguity otherwise hides modal roots (e.g. C Phrygian Dominant
    // can initially look like F Natural Minor). Strong characteristic-degree gates in
    // refineModalScale() protect diatonic Major/Natural Minor from false promotion.
    int32_t modalRoot = bestRoot;
    ScaleType modalScale = bestScale;
    float modalCorr = bestCorr;
    constexpr ScaleType kBaseScales[2] = {ScaleType::Major, ScaleType::NaturalMinor};
    for (int32_t root = 0; root < 12; ++root) {
        for (const ScaleType base : kBaseScales) {
            const ScaleType candidate = refineModalScale(chromaHistogram_, root, base);
            if (candidate == base) continue;
            const float corr = pearsonCorrelation(chromaHistogram_, profileForDetectedScale(candidate), root);
            if (corr > modalCorr) {
                modalRoot = root;
                modalScale = candidate;
                modalCorr = corr;
            }
        }
    }
    if (modalScale != bestScale && modalCorr >= bestCorr - 0.01f) {
        bestRoot = modalRoot;
        bestScale = modalScale;
        bestCorr = modalCorr;
    }

    // Hysteresis against key flipping unless new key correlation beats current key by margin
    if (currentKey_.locked) {
        const auto& activeProf = profileForDetectedScale(currentKey_.scale);
        const float currentKeyCorr = pearsonCorrelation(chromaHistogram_, activeProf, currentKey_.rootKey);
        if (bestCorr < currentKeyCorr + 0.06f) {
            currentKey_.confidence = clampf((currentKeyCorr + 1.0f) * 0.5f, 0.0f, 1.0f);
            return;
        }
    }

    const float margin = clampf((bestCorr - secondBestCorr) * 2.5f, 0.0f, 1.0f);
    const float conf = clampf(bestCorr * 0.75f + margin * 0.25f, 0.0f, 1.0f);
    if (bestCorr > 0.38f) {
        currentKey_.rootKey = bestRoot;
        currentKey_.scale = bestScale;
        currentKey_.confidence = conf;
        currentKey_.locked = true;
    }
}

AutoKeyDetector::DetectedKey AutoKeyDetector::analyzeBufferOffline(
    const float* interleavedSamples,
    int32_t numFrames,
    int32_t numChannels,
    float sampleRate) {

    reset();
    if (!interleavedSamples || numFrames <= 0 || numChannels <= 0 || sampleRate <= 8000.0f) {
        return currentKey_;
    }

    // Analyze bass + midrange harmonic energy across up to first 60 seconds of the backing track
    // using Goertzel / DFT pitch-class chroma accumulation across octaves C2 (65.4Hz) -> B5 (987.8Hz)
    const int32_t maxAnalyzeFrames = std::min(numFrames, static_cast<int32_t>(sampleRate * 60.0f));
    const int32_t frameLen = 4096;
    const int32_t hopFrames = 8192;

    std::array<float, 12> trackChroma{};
    std::vector<float> monoWindow(static_cast<size_t>(frameLen), 0.0f);

    // Precompute Hann window
    std::vector<float> hann(static_cast<size_t>(frameLen), 0.0f);
    for (int32_t n = 0; n < frameLen; ++n) {
        hann[n] = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(n) / static_cast<float>(frameLen - 1)));
    }

    // Precompute Goertzel coefficients for 4 octaves x 12 pitch classes = 48 musical notes (MIDI 36..83)
    struct NoteCoeff {
        int32_t pitchClass;
        float coeff;
        float octaveWeight;
    };
    std::array<NoteCoeff, 48> notes{};
    for (int32_t idx = 0; idx < 48; ++idx) {
        const int32_t midi = 36 + idx; // C2 (65.4 Hz) to B5 (987.8 Hz)
        const float freq = midiToHz(static_cast<float>(midi), a4Hz_);
        const float w = kTwoPi * freq / sampleRate;
        notes[idx].pitchClass = midi % 12;
        notes[idx].coeff = 2.0f * std::cos(w);
        // Bass & lower-midrange roots carry stronger tonal weight in modern instrumentals
        notes[idx].octaveWeight = (midi < 60) ? 1.25f : 0.85f;
    }

    int32_t analyzedWindows = 0;
    for (int32_t offset = 0; offset + frameLen <= maxAnalyzeFrames; offset += hopFrames) {
        float frameRms = 0.0f;
        for (int32_t n = 0; n < frameLen; ++n) {
            float mono = 0.0f;
            const int32_t base = (offset + n) * numChannels;
            for (int32_t c = 0; c < numChannels; ++c) {
                mono += interleavedSamples[base + c];
            }
            mono /= static_cast<float>(numChannels);
            frameRms += mono * mono;
            monoWindow[n] = mono * hann[n];
        }
        frameRms = std::sqrt(frameRms / static_cast<float>(frameLen));
        if (frameRms < 0.005f) continue; // Skip silent intro/outro frames

        for (const auto& nc : notes) {
            float s1 = 0.0f;
            float s2 = 0.0f;
            const float c = nc.coeff;
            for (int32_t n = 0; n < frameLen; ++n) {
                const float s0 = monoWindow[n] + c * s1 - s2;
                s2 = s1;
                s1 = s0;
            }
            const float power = s1 * s1 + s2 * s2 - c * s1 * s2;
            if (power > 0.0f) {
                trackChroma[nc.pitchClass] += std::sqrt(power) * nc.octaveWeight;
            }
        }
        analyzedWindows++;
    }

    if (analyzedWindows > 0) {
        chromaHistogram_ = trackChroma;
        totalWeight_ = 100.0f;
        evaluateProfiles();
    }
    return currentKey_;
}

float AutoKeyDetector::detectBpmOffline(
    const float* interleavedSamples,
    int32_t numFrames,
    int32_t numChannels,
    float sampleRate) {

    if (!interleavedSamples || numFrames <= 0 || numChannels <= 0 || sampleRate <= 8000.0f) {
        return 120.0f;
    }

    // Extract onset flux envelope at ~86 Hz frame rate (hop = sampleRate / 86) across up to 45s
    const int32_t maxFrames = std::min(numFrames, static_cast<int32_t>(sampleRate * 45.0f));
    const int32_t hop = std::max(128, static_cast<int32_t>(std::round(sampleRate / 86.0f)));
    const float envRate = sampleRate / static_cast<float>(hop);

    const int32_t numHops = maxFrames / hop;
    if (numHops < 180) {
        return 120.0f;
    }

    std::vector<float> onsetFlux(static_cast<size_t>(numHops), 0.0f);
    float prevLogEnergy = 0.0f;
    float fluxMean = 0.0f;

    for (int32_t h = 0; h < numHops; ++h) {
        float sumSq = 0.0f;
        const int32_t startFrame = h * hop;
        for (int32_t n = 0; n < hop; ++n) {
            float mono = 0.0f;
            const int32_t base = (startFrame + n) * numChannels;
            for (int32_t c = 0; c < numChannels; ++c) {
                mono += interleavedSamples[base + c];
            }
            mono /= static_cast<float>(numChannels);
            sumSq += mono * mono;
        }
        const float logEnergy = std::log1p(1000.0f * (sumSq / static_cast<float>(hop)));
        const float flux = (h > 0) ? std::max(0.0f, logEnergy - prevLogEnergy) : 0.0f;
        prevLogEnergy = logEnergy;
        onsetFlux[h] = flux;
        fluxMean += flux;
    }

    fluxMean /= static_cast<float>(numHops);
    for (float& f : onsetFlux) {
        f -= fluxMean;
    }

    // Autocorrelate onset flux across 72..172 BPM with perceptual Gaussian preference around 118 BPM
    const int32_t minLag = std::max(4, static_cast<int32_t>(std::floor(envRate * 60.0f / 172.0f)));
    const int32_t maxLag = std::min(numHops / 2, static_cast<int32_t>(std::ceil(envRate * 60.0f / 72.0f)));

    float bestScore = -1.0f;
    float bestBpm = 120.0f;

    for (int32_t lag = minLag; lag <= maxLag; ++lag) {
        float corr = 0.0f;
        const int32_t count = numHops - lag;
        for (int32_t i = 0; i < count; ++i) {
            corr += onsetFlux[i] * onsetFlux[i + lag];
        }
        corr /= static_cast<float>(std::max(count, 1));

        // Add harmonic pulse reinforcement at 2x lag (half-bar consistency)
        if (lag * 2 < numHops) {
            float corr2 = 0.0f;
            const int32_t count2 = numHops - lag * 2;
            for (int32_t i = 0; i < count2; ++i) {
                corr2 += onsetFlux[i] * onsetFlux[i + lag * 2];
            }
            corr += 0.35f * (corr2 / static_cast<float>(std::max(count2, 1)));
        }

        const float candidateBpm = 60.0f * envRate / static_cast<float>(lag);
        const float logDiff = std::log2(candidateBpm / 120.0f);
        const float tempoPrior = std::exp(-0.5f * (logDiff * logDiff) / (0.55f * 0.55f));
        const float score = corr * tempoPrior;

        if (score > bestScore) {
            bestScore = score;
            bestBpm = candidateBpm;
        }
    }

    return clampf(std::round(bestBpm), 70.0f, 175.0f);
}

} // namespace chune::dsp
