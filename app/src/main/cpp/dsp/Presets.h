#pragma once

#include "ScaleQuantizer.h"
#include <cstdint>

namespace chune::dsp {

enum class PresetId : int32_t {
    TrapHardTune  = 0, // Instant 0ms robotic snap, bright air, punchy comp, crisp plate reverb
    ModernPop     = 1, // Tight 16ms radio polish, subtle stereo width, silky sheen
    RnBMelodic    = 2, // Smooth 28ms glide, warm mids, preserves vibrato & runs, lush reverb
    NaturalIndie  = 3, // Transparent 65ms gentle pitch assist, intimate acoustic room
    HyperpopCyber = 4, // 0ms hard snap + +1.8st bright formant lift + wide stereo chorus doubler
    StudioRaw     = 5, // Clean studio vocal tracking, gentle correction, 0% wet FX
    LushHarmony   = 6, // v2.0: Scale-locked Diatonic +3rd & -5th Choir Harmonies + Lush Hall
    MelodicAdLib  = 7  // v2.0: Hard 4ms snap + Ducked Stereo Ping-Pong Delay + Octave Shimmer
};

struct VocalPreset {
    PresetId id;
    const char* name;
    const char* subtitle;
    float retuneSpeedMs;      // 0 ms = instant robotic -> 80+ ms = transparent
    float humanize;           // 0.0 .. 1.0
    float correctionAmount;   // 0.0 .. 1.0
    float formantSemitones;   // -6.0 .. +6.0
    float warmthDb;           // 220 Hz low-shelf warmth
    float presenceAirDb;      // 6.5 kHz high-shelf air
    float compressionAmount;  // 0.0 .. 1.0 optical vocal comp
    float doublerMix;         // 0.0 .. 1.0 stereo micro-pitch widener
    float harmonyMix;         // v2.0: 0.0 .. 0.65 diatonic scale-locked vocal harmony blend
    float delayMix;           // v2.0: 0.0 .. 0.55 ducked stereo ping-pong vocal delay
    float reverbMix;          // 0.0 .. 1.0 studio plate reverb
    float reverbDecay;        // 0.2 .. 0.92 room/plate tail size
    ScaleType suggestedScale;
};

inline constexpr int32_t kNumPresets = 8;

inline VocalPreset getBuiltInPreset(PresetId id) {
    switch (id) {
        case PresetId::TrapHardTune:
            return VocalPreset{
                PresetId::TrapHardTune,
                "Trap / Hard",
                "0ms Robotic Snap • Hip-Hop & Drill",
                0.0f, 0.0f, 1.0f, 0.0f,
                1.2f, 3.2f, 0.65f, 0.14f,
                0.0f, 0.10f, 0.18f, 0.62f,
                ScaleType::NaturalMinor
            };

        case PresetId::ModernPop:
            return VocalPreset{
                PresetId::ModernPop,
                "Modern Pop",
                "Polished Radio Gloss • Pop & EDM",
                16.0f, 0.20f, 0.95f, 0.0f,
                0.8f, 2.8f, 0.55f, 0.18f,
                0.0f, 0.06f, 0.20f, 0.58f,
                ScaleType::Major
            };

        case PresetId::RnBMelodic:
            return VocalPreset{
                PresetId::RnBMelodic,
                "R&B / Melodic",
                "Silky Glide & Runs • Soul & Afrobeats",
                28.0f, 0.38f, 0.88f, -0.3f,
                2.0f, 2.0f, 0.50f, 0.12f,
                0.0f, 0.12f, 0.26f, 0.72f,
                ScaleType::NaturalMinor
            };

        case PresetId::NaturalIndie:
            return VocalPreset{
                PresetId::NaturalIndie,
                "Natural / Indie",
                "Invisible Pitch Assist • Acoustic & Rock",
                65.0f, 0.60f, 0.74f, 0.0f,
                1.0f, 1.2f, 0.35f, 0.04f,
                0.0f, 0.0f, 0.11f, 0.45f,
                ScaleType::Major
            };

        case PresetId::HyperpopCyber:
            return VocalPreset{
                PresetId::HyperpopCyber,
                "Hyperpop",
                "Cyber Snap + Formant Lift • Wide",
                0.0f, 0.0f, 1.0f, 1.8f,
                -1.0f, 4.2f, 0.75f, 0.36f,
                0.18f, 0.14f, 0.24f, 0.68f,
                ScaleType::Major
            };

        case PresetId::StudioRaw:
            return VocalPreset{
                PresetId::StudioRaw,
                "Studio Raw",
                "Dry Clean Vocal • Zero Space FX",
                38.0f, 0.45f, 0.78f, 0.0f,
                0.5f, 1.0f, 0.30f, 0.0f,
                0.0f, 0.0f, 0.0f, 0.35f,
                ScaleType::Chromatic
            };

        case PresetId::LushHarmony:
            return VocalPreset{
                PresetId::LushHarmony,
                "Choir Harmony",
                "Scale-Locked +3rd & -4th Vocal Stack",
                12.0f, 0.15f, 0.96f, 0.0f,
                1.4f, 2.6f, 0.60f, 0.22f,
                0.42f, // Rich diatonic 3-part vocal harmony stack
                0.08f, 0.30f, 0.76f,
                ScaleType::NaturalMinor
            };

        case PresetId::MelodicAdLib:
        default:
            return VocalPreset{
                PresetId::MelodicAdLib,
                "Ad-Lib Echo",
                "4ms Snap + Ducked Ping-Pong Delay",
                4.0f, 0.05f, 1.0f, 0.3f,
                0.6f, 3.6f, 0.70f, 0.24f,
                0.14f,
                0.34f, // Signature stereo ping-pong echo that ducks cleanly while singing
                0.28f, 0.72f,
                ScaleType::NaturalMinor
            };
    }
}

} // namespace chune::dsp
