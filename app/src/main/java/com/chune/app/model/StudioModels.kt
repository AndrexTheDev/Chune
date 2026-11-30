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
    TRAP_PHRYGIAN(7, "Dark Trap (Phrygian)", "Trap Dark");

    companion object {
        fun fromOrdinal(ord: Int): MusicalScale =
            entries.firstOrNull { it.nativeOrdinal == ord } ?: NATURAL_MINOR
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
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 1,
            title = "Modern Pop",
            genreTag = "POP • EDM • RADIO",
            description = "Tight 16 ms radio gloss with stereo vocal sheen & upfront leveling",
            defaultRetuneMs = 16f,
            defaultReverbMix = 0.20f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 2,
            title = "R&B / Melodic",
            genreTag = "R&B • AFROBEATS • SOUL",
            description = "Silky 28 ms glide preserving vocal runs & vibrato with lush hall",
            defaultRetuneMs = 28f,
            defaultReverbMix = 0.26f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 3,
            title = "Natural / Indie",
            genreTag = "ACOUSTIC • ROCK • BALLAD",
            description = "Transparent 65 ms invisible pitch assist with intimate room",
            defaultRetuneMs = 65f,
            defaultReverbMix = 0.11f,
            isHardSnap = false
        ),
        VocalPresetUi(
            nativeOrdinal = 4,
            title = "Hyperpop",
            genreTag = "CYBER • DIGICORE • ELECTRO",
            description = "Hard 0 ms snap + bright cyber formant lift & wide stereo doubler",
            defaultRetuneMs = 0f,
            defaultReverbMix = 0.24f,
            isHardSnap = true
        ),
        VocalPresetUi(
            nativeOrdinal = 5,
            title = "Studio Raw",
            genreTag = "CLEAN • DRY VOCAL",
            description = "Pure vocal clarity & gentle pitch assist with zero wet space FX",
            defaultRetuneMs = 38f,
            defaultReverbMix = 0.0f,
            isHardSnap = false
        )
    )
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
    val detectedScale: MusicalScale?
)

data class RecordedTake(
    val id: String,
    val title: String,
    val filePath: String,
    val durationSec: Float,
    val createdAtEpochMs: Long,
    val sizeBytes: Long
)

data class LivePitchTelemetry(
    val detectedHz: Float = 0f,
    val targetNoteName: String = "—",
    val targetOctave: Int = 4,
    val centsError: Float = 0f,
    val confidence: Float = 0f,
    val isVoiced: Boolean = false,
    val activeKey: MusicalKey = MusicalKey.C,
    val activeScale: MusicalScale = MusicalScale.NATURAL_MINOR,
    val autoKeyLocked: Boolean = false,
    val inputLevelDb: Float = -80f,
    val outputLevelDb: Float = -80f,
    val autoGainBoostDb: Float = 0f,
    val backingPlaying: Boolean = false,
    val backingProgress: Float = 0f,
    val backingPositionSec: Float = 0f,
    val backingDurationSec: Float = 0f,
    val isRecording: Boolean = false,
    val recordedDurationSec: Float = 0f,
    val latencyMs: Float = 10f,
    val sampleRateHz: Int = 48000
)
