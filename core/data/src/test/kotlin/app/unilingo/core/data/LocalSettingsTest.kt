package app.unilingo.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.model.LanguageTag
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LocalSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.store() = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("s${System.nanoTime()}.preferences_pb") }

    @Test
    fun tripLanguagesAreUnsetUntilSavedAndThenPersist() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        assertEquals(null, DataStoreTripLanguagesRepository(store).languages.first())
        val trip = TripLanguages(LanguageTag("en"), LanguageTag("de"))
        DataStoreTripLanguagesRepository(store).set(trip)
        assertEquals(trip, DataStoreTripLanguagesRepository(store).languages.first())
    }

    @Test
    fun onlineVoicesAreOffUntilAllowedAndCanBeRevoked() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        assertFalse(DataStoreOnlineVoiceConsent(store).given.first())
        DataStoreOnlineVoiceConsent(store).set(true)
        assertTrue(DataStoreOnlineVoiceConsent(store).given.first())
        DataStoreOnlineVoiceConsent(store).set(false)
        assertFalse(DataStoreOnlineVoiceConsent(store).given.first())
    }

    @Test
    fun languageUseIsKeptToTheDayAndCanBeForgotten() = runTest(UnconfinedTestDispatcher()) {
        val usage = DataStoreLanguageUsageRepository(store())
        val german = LanguageTag("de")
        val day = 86_400_000L
        assertTrue(usage.autoRemove.first())
        usage.markUsed(setOf(german, LanguageTag("en")), 20 * day + 12_345)
        assertEquals(20 * day, usage.lastUsed.first()[german])
        usage.forget(german)
        assertEquals(setOf(LanguageTag("en")), usage.lastUsed.first().keys)
        usage.addRemoved(listOf(german))
        assertEquals(listOf(german), usage.removed.first())
        usage.clearRemoved()
        assertTrue(usage.removed.first().isEmpty())
    }

    @Test
    fun aFullDiskDoesNotCrashTheTranslator() = runTest(UnconfinedTestDispatcher()) {
        val broken = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = throw IOException("No space left on device")
        }
        DataStoreTripLanguagesRepository(broken).set(TripLanguages(LanguageTag("en"), LanguageTag("de")))
        DataStoreArrivalMemory(broken).setAnswered("DE")
        DataStoreLanguageUsageRepository(broken).markUsed(setOf(LanguageTag("de")), 0)
    }

    @Test
    fun aPickedVoiceIsKeptPerLanguage() = runTest(UnconfinedTestDispatcher()) {
        val store = store()
        DataStoreVoiceChoices(store).choose(LanguageTag("de"), "old")
        DataStoreVoiceChoices(store).choose(LanguageTag("de"), "de-de-x-1")
        assertEquals(mapOf(LanguageTag("de") to "de-de-x-1"), DataStoreVoiceChoices(store).chosen.first())
    }
}
