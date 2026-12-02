package com.chune.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.StudioViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

private val Context.chuneDataStore: DataStore<Preferences> by preferencesDataStore(name = "chune_studio_v2_prefs")

data class PersistedStudioSettings(
    val viewMode: StudioViewMode = StudioViewMode.NORMAL,
    val presetOrdinal: Int = 1, // Modern Pop
    val autoKeyEnabled: Boolean = true,
    val rootKeyPitchClass: Int = 0,
    val scaleOrdinal: Int = 2, // Natural Minor
    val customNoteMask: Int = 0,
    val retuneSpeedMs: Float = 16f,
    val humanize: Float = 0.22f,
    val flexTune: Float = 0.0f,
    val noteStabilizerMs: Float = 0.0f,
    val noteTransitionMs: Float = 0.0f,
    val vibratoDepthCents: Float = 0.0f,
    val transposeSemitones: Float = 0.0f,
    val reverbMix: Float = 0.20f,
    val harmonyMix: Float = 0.0f,
    val harmonyVoicingMode: Int = 0,
    val subOctaveMix: Float = 0.0f,
    val doublerMix: Float = 0.14f,
    val delayMix: Float = 0.08f,
    val delaySubdivision: Int = 0,
    val formantSemitones: Float = 0.0f,
    val deEsserStrength: Float = 0.75f,
    val deEsserCrossoverHz: Float = 4800f,
    val plosiveShieldStrength: Float = 0.85f,
    val tubeDrive: Float = 0f,
    val breathControlStrength: Float = 0.45f,
    val stereoWidth: Float = 1.0f,
    val beatDuckingAmount: Float = 0.25f,
    val noiseGateThresholdDb: Float = -50.0f,
    val vocalVolume: Float = 1.0f,
    val inputTrimDb: Float = 0.0f,
    val a4ReferenceHz: Float = 440.0f,
    val denoiserEnabled: Boolean = true,
    val denoiserSuppressionAmount: Float = 1.0f,
    val lyricsText: String = "",
    val customPresets: List<CustomUserPreset> = emptyList(),
    val calibratedDeviceLatenciesMs: Map<String, Float> = emptyMap()
)

/**
 * StudioPreferencesStore (Milestone 4.1 + M2.1)
 * Pure-Kotlin line-delimited serialization (zero Android `org.json` stub dependency so JVM unit
 * tests and Android runtime behave identically).
 */
class StudioPreferencesStore(private val context: Context) {

    private object Keys {
        val VIEW_MODE_PRO = booleanPreferencesKey("studio_view_mode_pro_v40")
        val PRESET_ORDINAL = intPreferencesKey("preset_ordinal")
        val AUTO_KEY = booleanPreferencesKey("auto_key_enabled")
        val ROOT_KEY = intPreferencesKey("root_key_pc")
        val SCALE_ORDINAL = intPreferencesKey("scale_ordinal")
        val CUSTOM_NOTE_MASK = intPreferencesKey("custom_note_mask_v26")
        val RETUNE_MS = floatPreferencesKey("retune_speed_ms")
        val HUMANIZE = floatPreferencesKey("pro_humanize_v41")
        val FLEX_TUNE = floatPreferencesKey("pro_flex_tune_v41")
        val NOTE_STABILIZER_MS = floatPreferencesKey("pro_note_stabilizer_ms_v41")
        val NOTE_TRANSITION_MS = floatPreferencesKey("pro_note_transition_ms_v42")
        val VIBRATO_CENTS = floatPreferencesKey("pro_vibrato_cents_v41")
        val TRANSPOSE_ST = floatPreferencesKey("pro_transpose_st_v41")
        val REVERB_MIX = floatPreferencesKey("reverb_mix")
        val HARMONY_MIX = floatPreferencesKey("harmony_mix")
        val HARMONY_VOICING = intPreferencesKey("pro_harmony_voicing_v42")
        val SUB_OCTAVE_MIX = floatPreferencesKey("pro_sub_octave_mix_v41")
        val DOUBLER_MIX = floatPreferencesKey("pro_doubler_mix_v41")
        val DELAY_MIX = floatPreferencesKey("pro_delay_mix_v41")
        val DELAY_SUBDIV = intPreferencesKey("pro_delay_subdiv_v45")
        val FORMANT_ST = floatPreferencesKey("formant_semitones")
        val DE_ESSER_STRENGTH = floatPreferencesKey("pro_de_esser_strength_v41")
        val DE_ESSER_CROSSOVER_HZ = floatPreferencesKey("pro_de_esser_crossover_hz_v410")
        val PLOSIVE_STRENGTH = floatPreferencesKey("pro_plosive_strength_v45")
        val TUBE_DRIVE = floatPreferencesKey("pro_tube_drive_v46")
        val BREATH_CONTROL = floatPreferencesKey("pro_breath_control_v46")
        val STEREO_WIDTH = floatPreferencesKey("pro_stereo_width_v47")
        val BEAT_DUCKING = floatPreferencesKey("pro_beat_ducking_v45")
        val NOISE_GATE_DB = floatPreferencesKey("pro_noise_gate_db_v41")
        val VOCAL_VOLUME = floatPreferencesKey("vocal_volume_v29")
        val INPUT_TRIM_DB = floatPreferencesKey("input_trim_db_v28")
        val A4_REF_HZ = floatPreferencesKey("a4_reference_hz")
        val DENOISER_ENABLED = booleanPreferencesKey("denoiser_enabled")
        val DENOISER_SUPPRESSION = floatPreferencesKey("denoiser_suppression_v49")
        val LYRICS_TEXT = stringPreferencesKey("lyrics_pad_text")
        val CUSTOM_PRESETS_DATA = stringPreferencesKey("custom_presets_v21")
        val DEVICE_LATENCY_MAP_DATA = stringPreferencesKey("device_latency_map_v21")
    }

    val settingsFlow: Flow<PersistedStudioSettings> = context.chuneDataStore.data.map { prefs ->
        val presetOrd = prefs[Keys.PRESET_ORDINAL] ?: 1
        val basePreset = BuiltInPresets.fromOrdinal(presetOrd)
        val defaultFormant = basePreset.defaultFormantSemitones
        val isPro = prefs[Keys.VIEW_MODE_PRO] ?: false
        PersistedStudioSettings(
            viewMode = if (isPro) StudioViewMode.PRO else StudioViewMode.NORMAL,
            presetOrdinal = presetOrd,
            autoKeyEnabled = prefs[Keys.AUTO_KEY] ?: true,
            rootKeyPitchClass = prefs[Keys.ROOT_KEY] ?: 0,
            scaleOrdinal = prefs[Keys.SCALE_ORDINAL] ?: 2,
            customNoteMask = (prefs[Keys.CUSTOM_NOTE_MASK] ?: 0) and 0x0FFF,
            retuneSpeedMs = prefs[Keys.RETUNE_MS] ?: basePreset.defaultRetuneMs,
            humanize = (prefs[Keys.HUMANIZE] ?: if (basePreset.isHardSnap) 0.0f else 0.22f).coerceIn(0f, 1f),
            flexTune = (prefs[Keys.FLEX_TUNE] ?: 0.0f).coerceIn(0f, 1f),
            noteStabilizerMs = (prefs[Keys.NOTE_STABILIZER_MS] ?: 0.0f).coerceIn(0f, 120f),
            noteTransitionMs = (prefs[Keys.NOTE_TRANSITION_MS] ?: 0.0f).coerceIn(0f, 200f),
            vibratoDepthCents = (prefs[Keys.VIBRATO_CENTS] ?: if (presetOrd == 2) 9.5f else 0.0f).coerceIn(0f, 35f),
            transposeSemitones = (prefs[Keys.TRANSPOSE_ST] ?: 0.0f).coerceIn(-12f, 12f),
            reverbMix = prefs[Keys.REVERB_MIX] ?: basePreset.defaultReverbMix,
            harmonyMix = prefs[Keys.HARMONY_MIX] ?: basePreset.defaultHarmonyMix,
            harmonyVoicingMode = (prefs[Keys.HARMONY_VOICING] ?: 0).coerceIn(0, 3),
            subOctaveMix = (prefs[Keys.SUB_OCTAVE_MIX] ?: if (presetOrd == 8) 0.42f else 0.0f).coerceIn(0f, 0.60f),
            doublerMix = (prefs[Keys.DOUBLER_MIX] ?: if (presetOrd == 4) 0.35f else 0.14f).coerceIn(0f, 0.65f),
            delayMix = (prefs[Keys.DELAY_MIX] ?: if (presetOrd == 7) 0.34f else 0.08f).coerceIn(0f, 0.50f),
            delaySubdivision = (prefs[Keys.DELAY_SUBDIV] ?: 0).coerceIn(0, 4),
            formantSemitones = prefs[Keys.FORMANT_ST] ?: defaultFormant,
            deEsserStrength = (prefs[Keys.DE_ESSER_STRENGTH] ?: 0.75f).coerceIn(0f, 1f),
            deEsserCrossoverHz = (prefs[Keys.DE_ESSER_CROSSOVER_HZ] ?: 4800f).coerceIn(3000f, 9000f),
            plosiveShieldStrength = (prefs[Keys.PLOSIVE_STRENGTH] ?: 0.85f).coerceIn(0f, 1f),
            tubeDrive = (prefs[Keys.TUBE_DRIVE] ?: 0f).coerceIn(0f, 1f),
            breathControlStrength = (prefs[Keys.BREATH_CONTROL] ?: 0.45f).coerceIn(0f, 1f),
            stereoWidth = (prefs[Keys.STEREO_WIDTH] ?: 1.0f).coerceIn(0f, 1.5f),
            beatDuckingAmount = (prefs[Keys.BEAT_DUCKING] ?: 0.25f).coerceIn(0f, 1f),
            noiseGateThresholdDb = (prefs[Keys.NOISE_GATE_DB] ?: -50.0f).coerceIn(-65f, -28f),
            vocalVolume = (prefs[Keys.VOCAL_VOLUME] ?: 1.0f).coerceIn(0.0f, 1.5f),
            inputTrimDb = (prefs[Keys.INPUT_TRIM_DB] ?: 0.0f).coerceIn(-12f, 18f),
            a4ReferenceHz = (prefs[Keys.A4_REF_HZ] ?: 440.0f).coerceIn(415f, 466f),
            denoiserEnabled = prefs[Keys.DENOISER_ENABLED] ?: true,
            denoiserSuppressionAmount = (prefs[Keys.DENOISER_SUPPRESSION] ?: 1.0f).coerceIn(0f, 1f),
            lyricsText = prefs[Keys.LYRICS_TEXT] ?: "",
            customPresets = parseCustomPresets(prefs[Keys.CUSTOM_PRESETS_DATA].orEmpty()),
            calibratedDeviceLatenciesMs = parseLatencyMap(prefs[Keys.DEVICE_LATENCY_MAP_DATA].orEmpty())
        )
    }

    suspend fun savePresetAndParameters(
        presetOrdinal: Int,
        retuneMs: Float,
        reverbMix: Float,
        harmonyMix: Float,
        formantSemitones: Float = BuiltInPresets.fromOrdinal(presetOrdinal).defaultFormantSemitones
    ) {
        val base = BuiltInPresets.fromOrdinal(presetOrdinal)
        context.chuneDataStore.edit { p ->
            p[Keys.PRESET_ORDINAL] = presetOrdinal
            p[Keys.RETUNE_MS] = retuneMs
            p[Keys.HUMANIZE] = if (base.isHardSnap) 0.0f else 0.22f
            p[Keys.FLEX_TUNE] = 0.0f
            p[Keys.NOTE_STABILIZER_MS] = 0.0f
            p[Keys.NOTE_TRANSITION_MS] = 0.0f
            p[Keys.VIBRATO_CENTS] = if (presetOrdinal == 2) 9.5f else 0.0f
            p[Keys.TRANSPOSE_ST] = 0.0f
            p[Keys.REVERB_MIX] = reverbMix
            p[Keys.HARMONY_MIX] = harmonyMix
            p[Keys.HARMONY_VOICING] = 0
            p[Keys.SUB_OCTAVE_MIX] = if (presetOrdinal == 8) 0.42f else 0.0f
            p[Keys.DOUBLER_MIX] = if (presetOrdinal == 4) 0.35f else 0.14f
            p[Keys.DELAY_MIX] = if (presetOrdinal == 7) 0.34f else 0.08f
            p[Keys.DELAY_SUBDIV] = 0
            p[Keys.FORMANT_ST] = formantSemitones
        }
    }

    suspend fun saveProChainParameters(
        humanize: Float,
        flexTune: Float,
        noteStabilizerMs: Float,
        noteTransitionMs: Float = 0.0f,
        vibratoDepthCents: Float,
        transposeSemitones: Float,
        harmonyVoicingMode: Int = 0,
        subOctaveMix: Float,
        doublerMix: Float,
        delayMix: Float,
        delaySubdivision: Int = 0,
        deEsserStrength: Float,
        plosiveShieldStrength: Float = 0.85f,
        tubeDrive: Float = 0f,
        breathControlStrength: Float = 0.45f,
        stereoWidth: Float = 1.0f,
        beatDuckingAmount: Float = 0.25f,
        noiseGateThresholdDb: Float
    ) {
        context.chuneDataStore.edit { p ->
            p[Keys.HUMANIZE] = humanize.coerceIn(0f, 1f)
            p[Keys.FLEX_TUNE] = flexTune.coerceIn(0f, 1f)
            p[Keys.NOTE_STABILIZER_MS] = noteStabilizerMs.coerceIn(0f, 120f)
            p[Keys.NOTE_TRANSITION_MS] = noteTransitionMs.coerceIn(0f, 200f)
            p[Keys.VIBRATO_CENTS] = vibratoDepthCents.coerceIn(0f, 35f)
            p[Keys.TRANSPOSE_ST] = transposeSemitones.coerceIn(-12f, 12f)
            p[Keys.HARMONY_VOICING] = harmonyVoicingMode.coerceIn(0, 3)
            p[Keys.SUB_OCTAVE_MIX] = subOctaveMix.coerceIn(0f, 0.60f)
            p[Keys.DOUBLER_MIX] = doublerMix.coerceIn(0f, 0.65f)
            p[Keys.DELAY_MIX] = delayMix.coerceIn(0f, 0.50f)
            p[Keys.DELAY_SUBDIV] = delaySubdivision.coerceIn(0, 4)
            p[Keys.DE_ESSER_STRENGTH] = deEsserStrength.coerceIn(0f, 1f)
            p[Keys.PLOSIVE_STRENGTH] = plosiveShieldStrength.coerceIn(0f, 1f)
            p[Keys.TUBE_DRIVE] = tubeDrive.coerceIn(0f, 1f)
            p[Keys.BREATH_CONTROL] = breathControlStrength.coerceIn(0f, 1f)
            p[Keys.STEREO_WIDTH] = stereoWidth.coerceIn(0f, 1.5f)
            p[Keys.BEAT_DUCKING] = beatDuckingAmount.coerceIn(0f, 1f)
            p[Keys.NOISE_GATE_DB] = noiseGateThresholdDb.coerceIn(-65f, -28f)
        }
    }

    suspend fun saveKeyAndScale(
        autoKey: Boolean,
        rootKeyPc: Int,
        scaleOrdinal: Int,
        customNoteMask: Int = 0
    ) {
        context.chuneDataStore.edit { p ->
            p[Keys.AUTO_KEY] = autoKey
            p[Keys.ROOT_KEY] = rootKeyPc
            p[Keys.SCALE_ORDINAL] = scaleOrdinal
            p[Keys.CUSTOM_NOTE_MASK] = customNoteMask and 0x0FFF
        }
    }

    suspend fun saveMacroOverrides(
        retuneMs: Float,
        reverbMix: Float,
        harmonyMix: Float,
        formantSemitones: Float
    ) {
        context.chuneDataStore.edit { p ->
            p[Keys.RETUNE_MS] = retuneMs
            p[Keys.REVERB_MIX] = reverbMix
            p[Keys.HARMONY_MIX] = harmonyMix
            p[Keys.FORMANT_ST] = formantSemitones
        }
    }

    suspend fun saveVocalVolume(volume01: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.VOCAL_VOLUME] = volume01.coerceIn(0.0f, 1.5f)
        }
    }

    suspend fun saveInputTrimDb(trimDb: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.INPUT_TRIM_DB] = trimDb.coerceIn(-12f, 18f)
        }
    }

    suspend fun saveA4ReferenceHz(a4Hz: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.A4_REF_HZ] = a4Hz.coerceIn(415f, 466f)
        }
    }

    suspend fun saveDenoiserEnabled(enabled: Boolean) {
        context.chuneDataStore.edit { p ->
            p[Keys.DENOISER_ENABLED] = enabled
        }
    }

    suspend fun saveDeEsserCrossoverHz(frequencyHz: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.DE_ESSER_CROSSOVER_HZ] = frequencyHz.coerceIn(3000f, 9000f)
        }
    }

    suspend fun saveDenoiserSuppressionAmount(amount01: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.DENOISER_SUPPRESSION] = amount01.coerceIn(0f, 1f)
        }
    }

    suspend fun saveStudioViewMode(mode: StudioViewMode) {
        context.chuneDataStore.edit { p ->
            p[Keys.VIEW_MODE_PRO] = (mode == StudioViewMode.PRO)
        }
    }

    suspend fun saveLyricsText(text: String) {
        context.chuneDataStore.edit { p ->
            p[Keys.LYRICS_TEXT] = text
        }
    }

    suspend fun saveCustomPresets(presets: List<CustomUserPreset>) {
        context.chuneDataStore.edit { p ->
            p[Keys.CUSTOM_PRESETS_DATA] = encodeCustomPresets(presets)
        }
    }

    suspend fun saveCalibratedDeviceLatency(routeSignature: String, latencyMs: Float) {
        context.chuneDataStore.edit { p ->
            val current = parseLatencyMap(p[Keys.DEVICE_LATENCY_MAP_DATA].orEmpty()).toMutableMap()
            current[routeSignature] = latencyMs
            p[Keys.DEVICE_LATENCY_MAP_DATA] = encodeLatencyMap(current)
        }
    }

    suspend fun removeCalibratedDeviceLatency(routeSignature: String) {
        context.chuneDataStore.edit { p ->
            val current = parseLatencyMap(p[Keys.DEVICE_LATENCY_MAP_DATA].orEmpty()).toMutableMap()
            current.remove(routeSignature)
            p[Keys.DEVICE_LATENCY_MAP_DATA] = encodeLatencyMap(current)
        }
    }

    companion object {
        fun encodeCustomPresets(presets: List<CustomUserPreset>): String =
            presets.joinToString("\n") { cp ->
                val safeName = cp.name.replace('\t', ' ').replace('\n', ' ')
                String.format(
                    Locale.US,
                    "%s\t%s\t%d\t%.3f\t%.4f\t%.4f\t%.3f\t%.4f\t%.4f\t%.3f\t%.3f\t%.3f\t%.4f\t%.4f\t%.4f\t%.3f\t%d\t%d\t%.3f\t%.3f\t%.3f",
                    cp.id,
                    safeName,
                    cp.basePresetOrdinal,
                    cp.retuneSpeedMs,
                    cp.reverbMix,
                    cp.harmonyMix,
                    cp.formantSemitones,
                    cp.humanize,
                    cp.flexTune,
                    cp.noteStabilizerMs,
                    cp.vibratoDepthCents,
                    cp.transposeSemitones,
                    cp.subOctaveMix,
                    cp.doublerMix,
                    cp.delayMix,
                    cp.noteTransitionMs,
                    cp.harmonyVoicingMode.coerceIn(0, 3),
                    cp.delaySubdivision.coerceIn(0, 4),
                    cp.tubeDrive.coerceIn(0f, 1f),
                    cp.breathControlStrength.coerceIn(0f, 1f),
                    cp.stereoWidth.coerceIn(0f, 1.5f)
                )
            }

        fun parseCustomPresets(encoded: String): List<CustomUserPreset> {
            if (encoded.isBlank()) return emptyList()
            return encoded.lineSequence()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val parts = line.split('\t')
                    if (parts.size < 6) return@mapNotNull null
                    runCatching {
                        val baseOrd = parts[2].toInt()
                        val basePreset = BuiltInPresets.fromOrdinal(baseOrd)
                        val formantSt = if (parts.size >= 7) parts[6].toFloat() else basePreset.defaultFormantSemitones
                        val humanize = if (parts.size >= 8) parts[7].toFloat() else (if (basePreset.isHardSnap) 0.0f else 0.22f)
                        val flexTune = if (parts.size >= 9) parts[8].toFloat() else 0.0f
                        val stabMs = if (parts.size >= 10) parts[9].toFloat() else 0.0f
                        val vibCents = if (parts.size >= 11) parts[10].toFloat() else (if (baseOrd == 2) 9.5f else 0.0f)
                        val transposeSt = if (parts.size >= 12) parts[11].toFloat() else 0.0f
                        val subOct = if (parts.size >= 13) parts[12].toFloat() else (if (baseOrd == 8) 0.42f else 0.0f)
                        val doubler = if (parts.size >= 14) parts[13].toFloat() else (if (baseOrd == 4) 0.35f else 0.14f)
                        val delay = if (parts.size >= 15) parts[14].toFloat() else (if (baseOrd == 7) 0.34f else 0.08f)
                        val transitionMs = if (parts.size >= 16) parts[15].toFloat() else 0.0f
                        val voicingMode = if (parts.size >= 17) parts[16].toInt().coerceIn(0, 3) else 0
                        val delaySubdiv = if (parts.size >= 18) parts[17].toInt().coerceIn(0, 4) else 0
                        val tubeDrive = if (parts.size >= 19) parts[18].toFloat().coerceIn(0f, 1f) else 0f
                        val breathControl = if (parts.size >= 20) parts[19].toFloat().coerceIn(0f, 1f) else 0.45f
                        val stereoWidth = if (parts.size >= 21) parts[20].toFloat().coerceIn(0f, 1.5f) else 1.0f
                        CustomUserPreset(
                            id = parts[0],
                            name = parts[1],
                            basePresetOrdinal = baseOrd,
                            retuneSpeedMs = parts[3].toFloat(),
                            reverbMix = parts[4].toFloat(),
                            harmonyMix = parts[5].toFloat(),
                            formantSemitones = formantSt,
                            humanize = humanize,
                            flexTune = flexTune,
                            noteStabilizerMs = stabMs,
                            noteTransitionMs = transitionMs,
                            vibratoDepthCents = vibCents,
                            transposeSemitones = transposeSt,
                            harmonyVoicingMode = voicingMode,
                            subOctaveMix = subOct,
                            doublerMix = doubler,
                            delayMix = delay,
                            delaySubdivision = delaySubdiv,
                            tubeDrive = tubeDrive,
                            breathControlStrength = breathControl,
                            stereoWidth = stereoWidth
                        )
                    }.getOrNull()
                }
                .toList()
        }

        fun encodeLatencyMap(map: Map<String, Float>): String =
            map.entries.joinToString("\n") { (sig, ms) ->
                val safeSig = sig.replace('\t', ' ').replace('\n', ' ')
                String.format(Locale.US, "%s\t%.2f", safeSig, ms)
            }

        fun parseLatencyMap(encoded: String): Map<String, Float> {
            if (encoded.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, Float>()
            for (line in encoded.lineSequence()) {
                if (line.isBlank()) continue
                val parts = line.split('\t')
                if (parts.size >= 2) {
                    val v = parts[1].toFloatOrNull()
                    if (v != null) out[parts[0]] = v
                }
            }
            return out
        }
    }
}
