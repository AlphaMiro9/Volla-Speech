package app.vollaspeech.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class Settings(
    /** Identify the language automatically among [autoLanguages]; otherwise always [fixedLanguage]. */
    val autoDetect: Boolean = true,
    /** Languages (model codes) automatic detection chooses from; empty: every installed one. */
    val autoLanguages: Set<String> = emptySet(),
    val fixedLanguage: String = "",
    /** The language last recognized: where the next session starts. */
    val lastLanguage: String = "",
    /** Full-context beam search (best accuracy) instead of greedy decoding (least CPU). */
    val highAccuracy: Boolean = true,
    /** Fewer re-decodes for low-end devices. */
    val batterySaver: Boolean = false,
    val haptics: Boolean = true,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val autoDetect = booleanPreferencesKey("auto_detect")
        val autoLanguages = stringSetPreferencesKey("auto_languages")
        val fixedLanguage = stringPreferencesKey("fixed_language")
        val lastLanguage = stringPreferencesKey("last_language")
        val highAccuracy = booleanPreferencesKey("high_accuracy")
        val batterySaver = booleanPreferencesKey("battery_saver")
        val haptics = booleanPreferencesKey("haptics")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            autoDetect = p[Keys.autoDetect] ?: true,
            autoLanguages = p[Keys.autoLanguages] ?: emptySet(),
            fixedLanguage = p[Keys.fixedLanguage] ?: "",
            lastLanguage = p[Keys.lastLanguage] ?: "",
            highAccuracy = p[Keys.highAccuracy] ?: true,
            batterySaver = p[Keys.batterySaver] ?: false,
            haptics = p[Keys.haptics] ?: true,
        )
    }.distinctUntilChanged()

    suspend fun current(): Settings = settings.first()

    suspend fun setAutoDetect(v: Boolean) = store.edit { it[Keys.autoDetect] = v }
    suspend fun setFixedLanguage(code: String) = store.edit { it[Keys.fixedLanguage] = code }
    suspend fun setHighAccuracy(v: Boolean) = store.edit { it[Keys.highAccuracy] = v }
    suspend fun setBatterySaver(v: Boolean) = store.edit { it[Keys.batterySaver] = v }
    suspend fun setHaptics(v: Boolean) = store.edit { it[Keys.haptics] = v }

    suspend fun toggleAutoLanguage(code: String, allInstalled: Collection<String>) = store.edit { p ->
        // an empty set means "all": materialize it before removing one
        val current = (p[Keys.autoLanguages] ?: emptySet()).ifEmpty { allInstalled.toSet() }
        val next = if (code in current) current - code else current + code
        p[Keys.autoLanguages] = if (next.containsAll(allInstalled)) emptySet() else next
    }

    suspend fun rememberLanguage(code: String) {
        if (code.isNotEmpty()) store.edit { if (it[Keys.lastLanguage] != code) it[Keys.lastLanguage] = code }
    }
}
