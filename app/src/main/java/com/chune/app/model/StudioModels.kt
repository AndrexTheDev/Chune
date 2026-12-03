package com.chune.app.model

enum class MusicalKey(val pitchClass: Int, val label: String) {
    C(0, "C"),
    C_SHARP(1, "C#"),
    D(2, "D"),
    D_SHARP(3, "D#"),
    E(4, "E"),
    F(5, "F"),
    F_SHARP(6, "F#"),
    G(7, "G"),
    G_SHARP(8, "G#"),
    A(9, "A"),
    A_SHARP(10, "A#"),
    B(11, "B");

    companion object {
        fun fromPitchClass(pc: Int): MusicalKey {
            val normalized = ((pc % 12) + 12) % 12
            return entries.first { it.pitchClass == normalized }
        }
    }
}

enum class MusicalScale(val nativeOrdinal: Int, val label: String, val shortLabel: String) {
    CHROMATIC(0, "Chromatic (12-Note)", "Chromatic"),
    MAJOR(1, "Major", "Major"),
    NATURAL_MINOR(2, "Minor", "Minor"),
    HARMONIC_MINOR(3, "Harmonic Minor", "Harm Min"),
    MAJOR_PENTATONIC(4, "Major Pentatonic", "Maj Pent"),
    MINOR_PENTATONIC(5, "Minor Pentatonic", "Min Pent"),
    BLUES(6, "Blues", "Blues"),
    TRAP_PHRYGIAN(7, "Dark Trap (Phrygian)", "Trap Dark"),
    DORIAN(8, "Dorian (R&B / Neo-Soul)", "Dorian"),
    MIXOLYDIAN(9, "Mixolydian (Afrobeats)", "Mixolyd"),
    MELODIC_MINOR(10, "Melodic Minor (Soul/Jazz)", "Mel Min"),
    PHRYGIAN_DOMINANT(11, "Hijaz / Phrygian Dom", "Hijaz");

    fun defaultPitchClassMask(root: MusicalKey): Int {
        val relMask = when (this) {
            CHROMATIC -> 0x0FFF
            MAJOR -> (1 shl 0) or (1 shl 2) or (1 shl 4) or (1 shl 5) or (1 shl 7) or (1 shl 9) or (1 shl 11)
            NATURAL_MINOR -> (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 8) or (1 shl 10)
            HARMONIC_MINOR -> (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 8) or (1 shl 11)
            MAJOR_PENTATONIC -> (1 shl 0) or (1 shl 2) or (1 shl 4) or (1 shl 7) or (1 shl 9)
            MINOR_PENTATONIC -> (1 shl 0) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 10)
            BLUES -> (1 shl 0) or (1 shl 3) or (1 shl 5) or (1 shl 6) or (1 shl 7) or (1 shl 10)
            TRAP_PHRYGIAN -> (1 shl 0) or (1 shl 1) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 8) or (1 shl 10)
            DORIAN -> (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 9) or (1 shl 10)
            MIXOLYDIAN -> (1 shl 0) or (1 shl 2) or (1 shl 4) or (1 shl 5) or (1 shl 7) or (1 shl 9) or (1 shl 10)
            MELODIC_MINOR -> (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 5) or (1 shl 7) or (1 shl 9) or (1 shl 11)
            PHRYGIAN_DOMINANT -> (1 shl 0) or (1 shl 1) or (1 shl 4) or (1 shl 5) or (1 shl 7) or (1 shl 8) or (1 shl 10)
        }
        var absMask = 0
        for (rel in 0 until 12) {
            if (((relMask shr rel) and 1) != 0) {
                val pc = (root.pitchClass + rel) % 12
                absMask = absMask or (1 shl pc)
            }
        }
        return absMask and 0x0FFF
    }

    companion object {
        fun fromOrdinal(ord: Int): MusicalScale =
            entries.firstOrNull { it.nativeOrdinal == ord } ?: NATURAL_MINOR
    }
}

enum class HarmonyVoicingUi(val nativeOrdinal: Int, val shortLabel: String, val description: String) {
    CHOIR_3RD_4TH(0, "+3rd / -4th", "Classic Choir Stack (+3rd Left / -4th Right)"),
    POWER_3RD_5TH(1, "+3rd / +5th", "Modern Pop/R&B Triad (+3rd Left / +5th Right)"),
    FIFTH_AND_4TH(2, "+5th / -4th", "Open Stadium Fifths (+5th Left / -4th Right)"),
    OCTAVE_SHIMMER(3, "+Oct / -Oct", "Cyber Octave Shimmer (+12st Left / -12st Right)");

    companion object {
        fun fromOrdinal(ord: Int): HarmonyVoicingUi =
            entries.firstOrNull { it.nativeOrdinal == ord } ?: CHOIR_3RD_4TH
    }
}

enum class DelaySubdivisionUi(val nativeOrdinal: Int, val shortLabel: String, val description: String) {
    AUTO_ADAPTIVE(0, "AUTO", "Smart BPM Sync (1/8 or 1/8D at fast tempos)"),
    EIGHTH(1, "1/8", "Tight 1/8 Note Echo"),
    DOTTED_EIGHTH(2, "1/8D", "Syncopated 1/8 Dotted Bounce"),
    QUARTER(3, "1/4", "Wide 1/4 Note Throw"),
    TRIPLET(4, "1/4T", "Rolling Trap / Drill 1/4 Triplet");

    companion object {
        fun fromOrdinal(ord: Int): DelaySubdivisionUi =
            entries.firstOrNull { it.nativeOrdinal == ord } ?: AUTO_ADAPTIVE
    }
}

enum class MicProfileType(val nativeOrdinal: Int, val badgeLabel: String) {
    BUILTIN_PHONE_MIC(0, "PHONE MIC • UNIVERSAL ADAPT"),
    EXTERNAL_USB_MIC(1, "USB MIC • STUDIO RAW"),
    WIRED_HEADSET_MIC(2, "HEADSET MIC • ADAPTED")
}

data class VocalPresetUi(
    val nativeOrdinal: Int,
    val title: String,
    val genreTag: String,
    val description: String,
    val defaultRetuneMs: Float,
    val defaultReverbMix: Float,
    val defaultHarmonyMix: Float = 0.0f,
    val defaultFormantSemitones: Float = 0.0f,
    val isHardSnap: Boolean
)

object BuiltInPresets {
    val all: List<VocalPresetUi> = listOf(
        VocalPresetUi(
            nativeOrdinal = 0,
            title = "Trap / Hard",
            genreTag = "HIP-HOP • DRILL • RAGE",
            description = "0 ms instant robotic pitch snap with crisp studio air & dark plate",
            defaultRetuneMs = 0f,
            defaultReverbMix = 0.18f,
            defaultHarmonyMix = 0f,
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 1,
            title = "Modern Pop",
            genreTag = "POP • EDM • RADIO",
            description = "Tight 16 ms radio gloss with stereo vocal sheen & upfront leveling",
            defaultRetuneMs = 16f,
            defaultReverbMix = 0.20f,
            defaultHarmonyMix = 0f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 2,
            title = "R&B / Melodic",
            genreTag = "R&B • AFROBEATS • SOUL",
            description = "Silky 28 ms glide preserving vocal runs & vibrato with lush hall",
            defaultRetuneMs = 28f,
            defaultReverbMix = 0.26f,
            defaultHarmonyMix = 0f,
            defaultFormantSemitones = -0.3f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 6,
            title = "Choir Harmony",
            genreTag = "3-PART SCALE HARMONY",
            description = "Scale-locked +3rd & -4th diatonic vocal harmonies with LPC formants",
            defaultRetuneMs = 12f,
            defaultReverbMix = 0.30f,
            defaultHarmonyMix = 0.42f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 7,
            title = "Ad-Lib Echo",
            genreTag = "MELODIC RAP • PING-PONG",
            description = "4 ms crisp snap + vocal-ducked BPM stereo ping-pong echo",
            defaultRetuneMs = 4f,
            defaultReverbMix = 0.28f,
            defaultHarmonyMix = 0.14f,
            defaultFormantSemitones = 0.3f,
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 8,
            title = "Dark Octave",
            genreTag = "DEEP -12ST • TRAVIS / DRILL",
            description = "2 ms hard snap + deep -12 semitone sub-octave & dark throat formant",
            defaultRetuneMs = 2f,
            defaultReverbMix = 0.25f,
            defaultHarmonyMix = 0f,
            defaultFormantSemitones = -2.6f,
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 9,
            title = "Lo-Fi Phone",
            genreTag = "VINTAGE RADIO • INTRO",
            description = "Band-limited 380 Hz–3.3 kHz telephone intro filter with warm analog grit",
            defaultRetuneMs = 8f,
            defaultReverbMix = 0.16f,
            defaultHarmonyMix = 0f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 3,
            title = "Natural / Indie",
            genreTag = "ACOUSTIC • ROCK • BALLAD",
            description = "Transparent 65 ms invisible pitch assist with intimate room",
            defaultRetuneMs = 65f,
            defaultReverbMix = 0.11f,
            defaultHarmonyMix = 0f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 4,
            title = "Hyperpop",
            genreTag = "CYBER • DIGICORE • ELECTRO",
            description = "Hard 0 ms snap + bright LPC formant lift & wide stereo doubler",
            defaultRetuneMs = 0f,
            defaultReverbMix = 0.24f,
            defaultHarmonyMix = 0.18f,
            defaultFormantSemitones = 1.8f,
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 5,
            title = "Studio Raw",
            genreTag = "CLEAN • DRY VOCAL",
            description = "Pure vocal clarity & gentle pitch assist with zero wet space FX",
            defaultRetuneMs = 38f,
            defaultReverbMix = 0.0f,
            defaultHarmonyMix = 0f,
            isHardSnap = false
        )
    )

    fun fromOrdinal(ordinal: Int): VocalPresetUi =
        all.firstOrNull { it.nativeOrdinal == ordinal } ?: all[1]
}

data class AudioRouteState(
    val inputDeviceId: Int = 0,
    val inputDeviceName: String = "Phone Microphone",
    val micProfile: MicProfileType = MicProfileType.BUILTIN_PHONE_MIC,
    val isExternalUsbMic: Boolean = false,
    val availableInputs: List<AudioInputOption> = emptyList(),
    val outputDeviceId: Int = 0,
    val outputDeviceName: String = "Speaker",
    val hasHeadphonesConnected: Boolean = false,
    val isBluetoothOutput: Boolean = false,
    val supportsUnprocessed: Boolean = false
) {
    /**
     * Mandatory Acoustic Safety Rule requested by product specification:
     * When using the built-in Phone Microphone, the user MUST wear headphones
     * to prevent speaker-to-mic acoustic feedback howling.
     * External USB microphones unlock singing immediately (with headphone monitoring recommended).
     */
    val requiresHeadphonePrompt: Boolean
        get() = (micProfile == MicProfileType.BUILTIN_PHONE_MIC) && !hasHeadphonesConnected

    val canMonitorAndSingLive: Boolean
        get() = !requiresHeadphonePrompt
}

data class AudioInputOption(
    val deviceId: Int,
    val displayName: String,
    val profile: MicProfileType,
    val isUsb: Boolean
)

data class InstrumentalTrackInfo(
    val title: String,
    val durationSec: Float,
    val waveformPeaks: List<Float>,
    val detectedKey: MusicalKey?,
    val detectedScale: MusicalScale?,
    val detectedBpm: Int = 120,
    val sourcePath: String? = null,
    val sampleRateHz: Int = 48_000
)

enum class StudioViewMode {
    NORMAL,
    PRO
}

enum class ExportFormat(val label: String) {
    WAV_16("WAV (16-bit)"),
    WAV_24_STEM("24-bit Vocal Stem"),
    STEM_BUNDLE_ZIP("DAW Stem ZIP"),
    VOCAL_MIDI_MID("Vocal MIDI (.mid)"),
    M4A_AAC("AAC (.m4a)"),
    NEON_VIDEO_MP4("Neon Video (.mp4)")
}

data class CustomUserPreset(
    val id: String,
    val name: String,
    val basePresetOrdinal: Int,
    val retuneSpeedMs: Float,
    val reverbMix: Float,
    val harmonyMix: Float,
    val formantSemitones: Float = BuiltInPresets.fromOrdinal(basePresetOrdinal).defaultFormantSemitones,
    val humanize: Float = if (BuiltInPresets.fromOrdinal(basePresetOrdinal).isHardSnap) 0.0f else 0.22f,
    val flexTune: Float = 0.0f,
    val noteStabilizerMs: Float = 0.0f,
    val noteTransitionMs: Float = 0.0f,
    val vibratoDepthCents: Float = if (basePresetOrdinal == 2) 9.5f else 0.0f,
    val transposeSemitones: Float = 0.0f,
    val harmonyVoicingMode: Int = 0,
    val subOctaveMix: Float = if (basePresetOrdinal == 8) 0.42f else 0.0f,
    val doublerMix: Float = if (basePresetOrdinal == 4) 0.35f else 0.14f,
    val delayMix: Float = if (basePresetOrdinal == 7) 0.34f else 0.08f,
    val delaySubdivision: Int = 0,
    val tubeDrive: Float = 0f,
    val breathControlStrength: Float = 0.45f,
    val stereoWidth: Float = 1.0f
)

data class RecordedTake(
    val id: String,
    val title: String,
    val filePath: String,
    val dryStemPath: String?,
    val backingStartFrame: Double = 0.0,
    val presetOrdinal: Int = 1,
    val customPresetLabel: String? = null,
    val retuneSpeedMs: Float = -1f,
    val humanize: Float = -1f,
    val flexTune: Float = -1f,
    val noteStabilizerMs: Float = -1f,
    val noteTransitionMs: Float = -1f,
    val vibratoDepthCents: Float = -1f,
    val transposeSemitones: Float = 0f,
    val reverbMix: Float = -1f,
    val harmonyMix: Float = -1f,
    val harmonyVoicingMode: Int = 0,
    val subOctaveMix: Float = -1f,
    val doublerMix: Float = -1f,
    val delayMix: Float = -1f,
    val delaySubdivision: Int = 0,
    val formantSemitones: Float = -99f,
    val backingPitchSemitones: Float = 0f,
    val beatDuckingAmount: Float = 0f,
    val tubeDrive: Float = 0f,
    val breathControlStrength: Float = 0.45f,
    val stereoWidth: Float = 1.0f,
    val rootKeyPitchClass: Int = 0,
    val scaleOrdinal: Int = 2,
    val customNoteMask: Int = 0,
    val offlineCleanDenoise: Boolean = false,
    val durationSec: Float,
    val createdAtEpochMs: Long,
    val sizeBytes: Long
) {
    val hasNonDestructiveStem: Boolean
        get() = !dryStemPath.isNullOrBlank()

    val keyBadgeLabel: String
        get() = "${MusicalKey.fromPitchClass(rootKeyPitchClass).label} ${MusicalScale.fromOrdinal(scaleOrdinal).shortLabel}"

    val effectivePresetLabel: String
        get() = customPresetLabel?.takeIf { it.isNotBlank() }
            ?: BuiltInPresets.fromOrdinal(presetOrdinal).title
}

data class LivePitchTelemetry(
    val detectedHz: Float = 0f,
    val targetMidi: Float = 0f,
    val smoothedTargetMidi: Float = 0f,
    val targetNoteName: String = "—",
    val targetOctave: Int = 4,
    val centsError: Float = 0f,
    val confidence: Float = 0f,
    val isVoiced: Boolean = false,
    val activeKey: MusicalKey = MusicalKey.C,
    val activeScale: MusicalScale = MusicalScale.NATURAL_MINOR,
    val autoKeyLocked: Boolean = false,
    val detectedBpm: Float = 120f,
    val inputLevelDb: Float = -80f,
    val outputLevelDb: Float = -80f,
    val autoGainBoostDb: Float = 0f,
    val deEsserReductionDb: Float = 0f,
    val plosiveReductionDb: Float = 0f,
    val compReductionDb: Float = 0f,
    val breathReductionDb: Float = 0f,
    val beatDuckingDb: Float = 0f,
    val backingPlaying: Boolean = false,
    val backingProgress: Float = 0f,
    val backingPositionSec: Float = 0f,
    val backingDurationSec: Float = 0f,
    val isRecording: Boolean = false,
    val recordedDurationSec: Float = 0f,
    val latencyMs: Float = 10f,
    val sampleRateHz: Int = 48000,
    val xRunCount: Int = 0,
    val overdubLoaded: Boolean = false,
    val isCalibratingLatency: Boolean = false,
    val roundTripCompMs: Float = 14f,
    val countInBeat: Int = 0,
    val backingLooping: Boolean = false,
    val effectivePitchClassMask: Int = 0x0FFF,
    val calibrationSucceeded: Boolean = false
)
