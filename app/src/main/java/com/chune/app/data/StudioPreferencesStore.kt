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
import com.chune.app.model.CustomUserPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.chuneDataStore: DataStore<Preferences> by preferencesDataStore(name = "chune_studio_v2_prefs")

data class PersistedStudioSettings(
    val presetOrdinal: Int = 1, // Modern Pop
    val autoKeyEnabled: Boolean = true,
    val rootKeyPitchClass: Int = 0,
    val scaleOrdinal: Int = 2, // Natural Minor
    val retuneSpeedMs: Float = 16f,
    val reverbMix: Float = 0.20f,
    val harmonyMix: Float = 0.0f,
    val denoiserEnabled: Boolean = true,
    val lyricsText: String = "",
    val customPresets: List<CustomUserPreset> = emptyList(),
    val calibratedDeviceLatenciesMs: Map<String, Float> = emptyMap()
)

/**
 * StudioPreferencesStore (Milestone 4.1 + M2.1)
 * Persists user vocal preset, key/scale, retune speed, reverb, harmony mix, denoiser toggle,
 * studio Lyrics Pad notes, user-saved Custom Presets, and per-device calibrated round-trip
 * latencies across app restarts via Jetpack DataStore.
 */
class StudioPreferencesStore(private val context: Context) {

    private object Keys {
        val PRESET_ORDINAL = intPreferencesKey("preset_ordinal")
        val AUTO_KEY = booleanPreferencesKey("auto_key_enabled")
        val ROOT_KEY = intPreferencesKey("root_key_pc")
        val SCALE_ORDINAL = intPreferencesKey("scale_ordinal")
        val RETUNE_MS = floatPreferencesKey("retune_speed_ms")
        val REVERB_MIX = floatPreferencesKey("reverb_mix")
        val HARMONY_MIX = floatPreferencesKey("harmony_mix")
        val DENOISER_ENABLED = booleanPreferencesKey("denoiser_enabled")
        val LYRICS_TEXT = stringPreferencesKey("lyrics_pad_text")
        val CUSTOM_PRESETS_JSON = stringPreferencesKey("custom_presets_json")
        val DEVICE_LATENCY_MAP_JSON = stringPreferencesKey("device_latency_map_json")
    }

    val settingsFlow: Flow<PersistedStudioSettings> = context.chuneDataStore.data.map { prefs ->
        PersistedStudioSettings(
            presetOrdinal = prefs[Keys.PRESET_ORDINAL] ?: 1,
            autoKeyEnabled = prefs[Keys.AUTO_KEY] ?: true,
            rootKeyPitchClass = prefs[Keys.ROOT_KEY] ?: 0,
            scaleOrdinal = prefs[Keys.SCALE_ORDINAL] ?: 2,
            retuneSpeedMs = prefs[Keys.RETUNE_MS] ?: 16f,
            reverbMix = prefs[Keys.REVERB_MIX] ?: 0.20f,
            harmonyMix = prefs[Keys.HARMONY_MIX] ?: 0.0f,
            denoiserEnabled = prefs[Keys.DENOISER_ENABLED] ?: true,
            lyricsText = prefs[Keys.LYRICS_TEXT] ?: "",
            customPresets = parseCustomPresets(prefs[Keys.CUSTOM_PRESETS_JSON].orEmpty()),
            calibratedDeviceLatenciesMs = parseLatencyMap(prefs[Keys.DEVICE_LATENCY_MAP_JSON].orEmpty())
        )
    }

    suspend fun savePresetAndParameters(
        presetOrdinal: Int,
        retuneMs: Float,
        reverbMix: Float,
        harmonyMix: Float
    ) {
        context.chuneDataStore.edit { p ->
            p[Keys.PRESET_ORDINAL] = presetOrdinal
            p[Keys.RETUNE_MS] = retuneMs
            p[Keys.REVERB_MIX] = reverbMix
            p[Keys.HARMONY_MIX] = harmonyMix
        }
    }

    suspend fun saveKeyAndScale(autoKey: Boolean, rootKeyPc: Int, scaleOrdinal: Int) {
        context.chuneDataStore.edit { p ->
            p[Keys.AUTO_KEY] = autoKey
            p[Keys.ROOT_KEY] = rootKeyPc
            p[Keys.SCALE_ORDINAL] = scaleOrdinal
        }
    }

    suspend fun saveMacroOverrides(retuneMs: Float, reverbMix: Float, harmonyMix: Float) {
        context.chuneDataStore.edit { p ->
            p[Keys.RETUNE_MS] = retuneMs
            p[Keys.REVERB_MIX] = reverbMix
            p[Keys.HARMONY_MIX] = harmonyMix
        }
    }

    suspend fun saveDenoiserEnabled(enabled: Boolean) {
        context.chuneDataStore.edit { p ->
            p[Keys.DENOISER_ENABLED] = enabled
        }
    }

    suspend fun saveLyricsText(text: String) {
        context.chuneDataStore.edit { p ->
            p[Keys.LYRICS_TEXT] = text
        }
    }

    suspend fun saveCustomPresets(presets: List<CustomUserPreset>) {
        val arr = JSONArray()
        for (cp in presets) {
            arr.put(
                JSONObject().apply {
                    put("id", cp.id)
                    put("name", cp.name)
                    put("basePresetOrdinal", cp.basePresetOrdinal)
                    put("retuneSpeedMs", cp.retuneSpeedMs.toDouble())
                    put("reverbMix", cp.reverbMix.toDouble())
                    put("harmonyMix", cp.harmonyMix.toDouble())
                }
            )
        }
        context.chuneDataStore.edit { p ->
            p[Keys.CUSTOM_PRESETS_JSON] = arr.toString()
        }
    }

    suspend fun saveCalibratedDeviceLatency(routeSignature: String, latencyMs: Float) {
        context.chuneDataStore.edit { p ->
            val current = parseLatencyMap(p[Keys.DEVICE_LATENCY_MAP_JSON].orEmpty()).toMutableMap()
            current[routeSignature] = latencyMs
            val obj = JSONObject()
            for ((k, v) in current) {
                obj.put(k, v.toDouble())
            }
            p[Keys.DEVICE_LATENCY_MAP_JSON] = obj.toString()
        }
    }

    companion object {
        fun parseCustomPresets(jsonStr: String): List<CustomUserPreset> {
            if (jsonStr.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(jsonStr)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            CustomUserPreset(
                                id = o.getString("id"),
                                name = o.getString("name"),
                                basePresetOrdinal = o.optInt("basePresetOrdinal", 1),
                                retuneSpeedMs = o.optDouble("retuneSpeedMs", 16.0).toFloat(),
                                reverbMix = o.optDouble("reverbMix", 0.2).toFloat(),
                                harmonyMix = o.optDouble("harmonyMix", 0.0).toFloat()
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun parseLatencyMap(jsonStr: String): Map<String, Float> {
            if (jsonStr.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(jsonStr)
                val out = LinkedHashMap<String, Float>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    out[k] = obj.optDouble(k, 14.0).toFloat()
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}
