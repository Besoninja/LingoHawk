package app.unilingo.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.unilingo.core.domain.ArrivalMemory
import app.unilingo.core.domain.EspeakConsent
import app.unilingo.core.domain.LanguageUsageRepository
import app.unilingo.core.domain.OnlineVoiceConsent
import app.unilingo.core.domain.VoiceChoices
import app.unilingo.core.model.LanguageTag
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** On a full disk the setting is lost, which is better than a crash. The app goes on with the old one. */
internal suspend fun DataStore<Preferences>.editIfPossible(change: (MutablePreferences) -> Unit) {
    try {
        edit { change(it) }
    } catch (e: IOException) {
        // Nothing the user could do about it here; the download screens explain missing storage.
    }
}

class DataStoreArrivalMemory(private val store: DataStore<Preferences>) : ArrivalMemory {
    override val answered: Flow<String?> = store.data.map { it[ANSWERED] }.distinctUntilChanged()

    override suspend fun setAnswered(country: String) {
        store.editIfPossible { it[ANSWERED] = country }
    }

    private companion object {
        val ANSWERED = stringPreferencesKey("arrival_answered_v1")
    }
}

class DataStoreVoiceChoices(private val store: DataStore<Preferences>) : VoiceChoices {
    override val chosen: Flow<Map<LanguageTag, String>> = store.data.map { prefs ->
        prefs.asMap().entries.mapNotNull { (key, value) ->
            if (key.name.startsWith(VOICE) && value is String) LanguageTag(key.name.removePrefix(VOICE)) to value else null
        }.toMap()
    }.distinctUntilChanged()

    override suspend fun choose(language: LanguageTag, voiceId: String) {
        store.editIfPossible { it[stringPreferencesKey(VOICE + language.value)] = voiceId }
    }

    private companion object {
        const val VOICE = "spoken_voice_v2_"
    }
}

class DataStoreOnlineVoiceConsent(private val store: DataStore<Preferences>) : OnlineVoiceConsent {
    override val given: Flow<Boolean> = store.data.map { it[GIVEN] ?: false }.distinctUntilChanged()

    override suspend fun set(given: Boolean) {
        store.editIfPossible { it[GIVEN] = given }
    }

    private companion object {
        val GIVEN = booleanPreferencesKey("online_voices_v1")
    }
}

class DataStoreEspeakConsent(private val store: DataStore<Preferences>) : EspeakConsent {
    override val given: Flow<Boolean> = store.data.map { it[GIVEN] ?: false }.distinctUntilChanged()

    override suspend fun set(given: Boolean) {
        store.editIfPossible { it[GIVEN] = given }
    }

    private companion object {
        val GIVEN = booleanPreferencesKey("espeak_v1")
    }
}

/** Keeps the day a language was last used, nothing about what was translated. */
class DataStoreLanguageUsageRepository(private val store: DataStore<Preferences>) : LanguageUsageRepository {
    override val lastUsed: Flow<Map<LanguageTag, Long>> = store.data.map { prefs ->
        prefs.asMap().entries.mapNotNull { (key, value) ->
            if (key.name.startsWith(USED) && value is Long) LanguageTag(key.name.removePrefix(USED)) to value else null
        }.toMap()
    }.distinctUntilChanged()

    override val autoRemove: Flow<Boolean> = store.data.map { it[AUTO_REMOVE] ?: true }.distinctUntilChanged()

    override val removed: Flow<List<LanguageTag>> = store.data.map { it[REMOVED].orEmpty().sorted().map(::LanguageTag) }.distinctUntilChanged()

    override suspend fun markUsed(languages: Set<LanguageTag>, now: Long) {
        val day = now - now % TimeUnit.DAYS.toMillis(1)
        val known = lastUsed.first()
        if (languages.all { known[it] == day }) return
        store.editIfPossible { prefs -> languages.forEach { prefs[used(it)] = day } }
    }

    override suspend fun forget(language: LanguageTag) {
        store.editIfPossible { it.remove(used(language)) }
    }

    override suspend fun setAutoRemove(enabled: Boolean) {
        store.editIfPossible { it[AUTO_REMOVE] = enabled }
    }

    override suspend fun addRemoved(languages: List<LanguageTag>) {
        store.editIfPossible { it[REMOVED] = it[REMOVED].orEmpty() + languages.map { l -> l.value } }
    }

    override suspend fun clearRemoved() {
        store.editIfPossible { it.remove(REMOVED) }
    }

    private companion object {
        const val USED = "language_used_v1_"
        val AUTO_REMOVE = booleanPreferencesKey("language_auto_remove_v1")
        val REMOVED = stringSetPreferencesKey("language_removed_v1")

        fun used(language: LanguageTag) = longPreferencesKey(USED + language.value)
    }
}
