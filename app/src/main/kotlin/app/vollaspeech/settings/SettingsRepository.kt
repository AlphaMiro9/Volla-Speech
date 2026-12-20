package app.vollaspeech.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.vollaspeech.engine.Transcript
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
    /** Days between automatic update checks; 0: never. */
    val updateIntervalDays: Int = 30,
    /** Automatic updates may download over mobile data, not only Wi-Fi. */
    val updateOnMobile: Boolean = false,
    val haptics: Boolean = true,
    /** An extra emoji key on the voice keyboard; holding Enter opens the picker either way. */
    val emojiKey: Boolean = false,
    /** The user's own words, newest first; see [Dictionary]. */
    val words: List<String> = emptyList(),
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val autoDetect = booleanPreferencesKey("auto_detect")
        val autoLanguages = stringSetPreferencesKey("auto_languages")
        val fixedLanguage = stringPreferencesKey("fixed_language")
        val lastLanguage = stringPreferencesKey("heard_language") // not "last_language": that one also held wrong guesses
        val updateIntervalDays = intPreferencesKey("update_interval_days")
        val updateOnMobile = booleanPreferencesKey("update_on_mobile")
        val haptics = booleanPreferencesKey("haptics")
        val emojiKey = booleanPreferencesKey("emoji_key")
        val recentEmoji = stringPreferencesKey("recent_emoji")
        val emojiTones = stringPreferencesKey("emoji_tones")
        val words = stringPreferencesKey("words")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            autoDetect = p[Keys.autoDetect] ?: true,
            autoLanguages = p[Keys.autoLanguages] ?: emptySet(),
            fixedLanguage = p[Keys.fixedLanguage] ?: "",
            lastLanguage = p[Keys.lastLanguage] ?: "",
            updateIntervalDays = p[Keys.updateIntervalDays] ?: 30,
            updateOnMobile = p[Keys.updateOnMobile] ?: false,
            haptics = p[Keys.haptics] ?: true,
            emojiKey = p[Keys.emojiKey] ?: false,
            words = p[Keys.words].toWordList(),
        )
    }.distinctUntilChanged()

    suspend fun current(): Settings = settings.first()

    /** Always recognize [code]: no language detection. */
    suspend fun selectLanguage(code: String) = store.edit {
        it[Keys.fixedLanguage] = code
        it[Keys.autoDetect] = false
    }

    /** Detect among all downloaded languages. */
    suspend fun useAutoDetect() = store.edit {
        it[Keys.autoDetect] = true
        it.remove(Keys.autoLanguages)
    }

    suspend fun setUpdateInterval(days: Int) = store.edit { it[Keys.updateIntervalDays] = days }
    suspend fun setUpdateOnMobile(v: Boolean) = store.edit { it[Keys.updateOnMobile] = v }
    suspend fun setHaptics(v: Boolean) = store.edit { it[Keys.haptics] = v }
    suspend fun setEmojiKey(v: Boolean) = store.edit { it[Keys.emojiKey] = v }

    suspend fun addWord(word: String) = store.edit {
        it[Keys.words] = Dictionary.add(it[Keys.words].toWordList(), word).joinToString("\n")
    }

    suspend fun removeWord(word: String) = store.edit {
        it[Keys.words] = (it[Keys.words].toWordList() - word).joinToString("\n")
    }

    /** One per line: words have no line breaks, see [Dictionary.clean]. */
    private fun String?.toWordList(): List<String> = orEmpty().split('\n').filter(String::isNotEmpty)

    /** The emoji used last, newest first. */
    suspend fun recentEmoji(): List<String> = store.data.first()[Keys.recentEmoji].toEmojiList()

    suspend fun rememberEmoji(emoji: String) = store.edit {
        val next = listOf(emoji) + (it[Keys.recentEmoji].toEmojiList() - emoji)
        it[Keys.recentEmoji] = next.take(RECENT_EMOJI).joinToString(" ")
    }

    /** The skin tone picked last for each emoji that has them: emoji -> the variant to show. */
    suspend fun emojiTones(): Map<String, String> = store.data.first()[Keys.emojiTones].toEmojiList()
        .mapNotNull { pair -> pair.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        .toMap()

    suspend fun rememberTone(emoji: String, variant: String) = store.edit {
        val pairs = it[Keys.emojiTones].toEmojiList().filterNot { p -> p.startsWith("$emoji=") }
        it[Keys.emojiTones] = (pairs + "$emoji=$variant").joinToString(" ")
    }

    private fun String?.toEmojiList(): List<String> = orEmpty().split(' ').filter(String::isNotEmpty)

    /** Where the next dictation starts. Only a certain language counts: a wrong guess would be the start of the next one. */
    suspend fun rememberLanguage(t: Transcript) {
        val code = t.lang
        if (t.sure && code.isNotEmpty()) store.edit { if (it[Keys.lastLanguage] != code) it[Keys.lastLanguage] = code }
    }

    private companion object {
        const val RECENT_EMOJI = 24
    }
}
