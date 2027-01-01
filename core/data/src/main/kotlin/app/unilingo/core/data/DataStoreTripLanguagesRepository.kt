package app.unilingo.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The two languages of the traveller translator. Holds no text the user typed. */
class DataStoreTripLanguagesRepository(private val store: DataStore<Preferences>) : TripLanguagesRepository {
    override val languages: Flow<TripLanguages?> = store.data.map { prefs ->
        val mine = prefs[MINE]?.takeIf { it.isNotBlank() }
        val destination = prefs[DESTINATION]?.takeIf { it.isNotBlank() }
        if (mine == null || destination == null) null else TripLanguages(LanguageTag(mine), LanguageTag(destination))
    }.distinctUntilChanged()

    override suspend fun set(languages: TripLanguages) {
        store.editIfPossible {
            it[MINE] = languages.mine.value
            it[DESTINATION] = languages.destination.value
        }
    }

    private companion object {
        val MINE = stringPreferencesKey("trip_my_language_v1")
        val DESTINATION = stringPreferencesKey("trip_destination_v1")
    }
}
