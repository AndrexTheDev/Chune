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
    val reverbMix: Float = 0.20f,
    val harmonyMix: Float = 0.0f,
    val formantSemitones: Float = 0.0f,
    val vocalVolume: Float = 1.0f,
    val inputTrimDb: Float = 0.0f,
    val a4ReferenceHz: Float = 440.0f,
    val denoiserEnabled: Boolean = true,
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
        val REVERB_MIX = floatPreferencesKey("reverb_mix")
        val HARMONY_MIX = floatPreferencesKey("harmony_mix")
        val FORMANT_ST = floatPreferencesKey("formant_semitones")
        val VOCAL_VOLUME = floatPreferencesKey("vocal_volume_v29")
        val INPUT_TRIM_DB = floatPreferencesKey("input_trim_db_v28")
        val A4_REF_HZ = floatPreferencesKey("a4_reference_hz")
        val DENOISER_ENABLED = booleanPreferencesKey("denoiser_enabled")
        val LYRICS_TEXT = stringPreferencesKey("lyrics_pad_text")
        val CUSTOM_PRESETS_DATA = stringPreferencesKey("custom_presets_v21")
        val DEVICE_LATENCY_MAP_DATA = stringPreferencesKey("device_latency_map_v21")
    }

    val settingsFlow: Flow<PersistedStudioSettings> = context.chuneDataStore.data.map { prefs ->
        val presetOrd = prefs[Keys.PRESET_ORDINAL] ?: 1
        val defaultFormant = BuiltInPresets.fromOrdinal(presetOrd).defaultFormantSemitones
        val isPro = prefs[Keys.VIEW_MODE_PRO] ?: false
        PersistedStudioSettings(
            viewMode = if (isPro) StudioViewMode.PRO else StudioViewMode.NORMAL,
            presetOrdinal = presetOrd,
            autoKeyEnabled = prefs[Keys.AUTO_KEY] ?: true,
            rootKeyPitchClass = prefs[Keys.ROOT_KEY] ?: 0,
            scaleOrdinal = prefs[Keys.SCALE_ORDINAL] ?: 2,
            customNoteMask = (prefs[Keys.CUSTOM_NOTE_MASK] ?: 0) and 0x0FFF,
            retuneSpeedMs = prefs[Keys.RETUNE_MS] ?: 16f,
            reverbMix = prefs[Keys.REVERB_MIX] ?: 0.20f,
            harmonyMix = prefs[Keys.HARMONY_MIX] ?: 0.0f,
            formantSemitones = prefs[Keys.FORMANT_ST] ?: defaultFormant,
            vocalVolume = (prefs[Keys.VOCAL_VOLUME] ?: 1.0f).coerceIn(0.0f, 1.5f),
            inputTrimDb = (prefs[Keys.INPUT_TRIM_DB] ?: 0.0f).coerceIn(-12f, 18f),
            a4ReferenceHz = (prefs[Keys.A4_REF_HZ] ?: 440.0f).coerceIn(415f, 466f),
            denoiserEnabled = prefs[Keys.DENOISER_ENABLED] ?: true,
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
        context.chuneDataStore.edit { p ->
            p[Keys.PRESET_ORDINAL] = presetOrdinal
            p[Keys.RETUNE_MS] = retuneMs
            p[Keys.REVERB_MIX] = reverbMix
            p[Keys.HARMONY_MIX] = harmonyMix
            p[Keys.FORMANT_ST] = formantSemitones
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
                    "%s\t%s\t%d\t%.3f\t%.4f\t%.4f\t%.3f",
                    cp.id,
                    safeName,
                    cp.basePresetOrdinal,
                    cp.retuneSpeedMs,
                    cp.reverbMix,
                    cp.harmonyMix,
                    cp.formantSemitones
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
                        val formantSt = if (parts.size >= 7) {
                            parts[6].toFloat()
                        } else {
                            BuiltInPresets.fromOrdinal(baseOrd).defaultFormantSemitones
                        }
                        CustomUserPreset(
                            id = parts[0],
                            name = parts[1],
                            basePresetOrdinal = baseOrd,
                            retuneSpeedMs = parts[3].toFloat(),
                            reverbMix = parts[4].toFloat(),
                            harmonyMix = parts[5].toFloat(),
                            formantSemitones = formantSt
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
