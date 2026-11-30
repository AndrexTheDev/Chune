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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
    val lyricsText: String = ""
)

/**
 * StudioPreferencesStore (Milestone 4.1)
 * Persists user vocal preset, key/scale, retune speed, reverb, harmony mix, denoiser toggle,
 * and studio Lyrics Pad notes across app restarts via Jetpack DataStore.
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
            lyricsText = prefs[Keys.LYRICS_TEXT] ?: ""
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
}
