package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.AiModelOption
import com.example.core.AssistantSettings
import com.example.core.LanguageMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aetherDataStore by preferencesDataStore(name = "aether_settings")

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val LANGUAGE_MODE = stringPreferencesKey("language_mode")
        val CONTINUOUS_LISTENING = booleanPreferencesKey("continuous_listening")
        val WAKE_PHRASE = booleanPreferencesKey("wake_phrase_enabled")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val CONFIRM_SENSITIVE = booleanPreferencesKey("confirm_sensitive_actions")
        val PREFERRED_MODEL = stringPreferencesKey("preferred_model")
        val FOREGROUND_SERVICE = booleanPreferencesKey("foreground_service_enabled")
    }

    val settings: Flow<AssistantSettings> = context.aetherDataStore.data.map { prefs ->
        val languageName = prefs[Keys.LANGUAGE_MODE] ?: LanguageMode.AUTO.name
        val modelName = prefs[Keys.PREFERRED_MODEL] ?: AiModelOption.HYDROGEN.name
        AssistantSettings(
            languageMode = LanguageMode.entries.firstOrNull { it.name == languageName }
                ?: LanguageMode.AUTO,
            continuousListening = prefs[Keys.CONTINUOUS_LISTENING] ?: false,
            wakePhraseEnabled = prefs[Keys.WAKE_PHRASE] ?: false,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            ttsSpeechRate = prefs[Keys.TTS_SPEECH_RATE] ?: 1.05f,
            confirmSensitiveActions = prefs[Keys.CONFIRM_SENSITIVE] ?: true,
            preferredModel = AiModelOption.entries.firstOrNull { it.name == modelName }
                ?: AiModelOption.HYDROGEN,
            foregroundServiceEnabled = prefs[Keys.FOREGROUND_SERVICE] ?: true
        )
    }

    suspend fun updateLanguageMode(mode: LanguageMode) {
        context.aetherDataStore.edit { it[Keys.LANGUAGE_MODE] = mode.name }
    }

    suspend fun setContinuousListening(enabled: Boolean) {
        context.aetherDataStore.edit { it[Keys.CONTINUOUS_LISTENING] = enabled }
    }

    suspend fun setWakePhraseEnabled(enabled: Boolean) {
        context.aetherDataStore.edit { it[Keys.WAKE_PHRASE] = enabled }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.aetherDataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.aetherDataStore.edit { it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setConfirmSensitiveActions(enabled: Boolean) {
        context.aetherDataStore.edit { it[Keys.CONFIRM_SENSITIVE] = enabled }
    }

    suspend fun setPreferredModel(model: AiModelOption) {
        context.aetherDataStore.edit { it[Keys.PREFERRED_MODEL] = model.name }
    }

    suspend fun setForegroundServiceEnabled(enabled: Boolean) {
        context.aetherDataStore.edit { it[Keys.FOREGROUND_SERVICE] = enabled }
    }
}
