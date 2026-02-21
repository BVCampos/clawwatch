package com.clawwatch.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "clawwatch_settings")

class SettingsStore(private val context: Context) {

    companion object {
        private val KEY_GATEWAY_URL = stringPreferencesKey("gateway_url")
        private val KEY_AUTH_TOKEN = stringPreferencesKey("auth_token")
        private val KEY_VOICE_MUTE = booleanPreferencesKey("voice_mute")

        const val DEFAULT_GATEWAY_URL = ""
        const val DEFAULT_AUTH_TOKEN = ""
    }

    val gatewayUrl: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_GATEWAY_URL] ?: DEFAULT_GATEWAY_URL
    }

    val authToken: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_AUTH_TOKEN] ?: DEFAULT_AUTH_TOKEN
    }

    val voiceMute: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_VOICE_MUTE] ?: false
    }

    suspend fun setVoiceMute(muted: Boolean) {
        context.dataStore.edit { it[KEY_VOICE_MUTE] = muted }
    }

    suspend fun setGatewayUrl(url: String) {
        context.dataStore.edit { it[KEY_GATEWAY_URL] = url }
    }

    suspend fun setAuthToken(token: String) {
        context.dataStore.edit { it[KEY_AUTH_TOKEN] = token }
    }
}
