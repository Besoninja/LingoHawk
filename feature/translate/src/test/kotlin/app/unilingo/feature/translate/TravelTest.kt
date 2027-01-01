package app.unilingo.feature.translate

import app.unilingo.core.domain.ArrivalMemory
import app.unilingo.core.domain.CountryDetector
import app.unilingo.core.domain.LocatedCountry
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.domain.UnusedLanguageCleaner
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeCountries(var network: String? = null, var located: LocatedCountry = LocatedCountry.NotFound) : CountryDetector {
    var locationUses = 0

    override fun networkCountry() = network

    override suspend fun locationCountry(): LocatedCountry {
        locationUses++
        return located
    }

    override fun mainLanguage(country: String) = mapOf("DE" to "de", "FR" to "fr", "AU" to "en", "RS" to "sr")[country]?.let(::LanguageTag)
}

private class FakeMemory : ArrivalMemory {
    override val answered = MutableStateFlow<String?>(null)

    override suspend fun setAnswered(country: String) {
        answered.value = country
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TravelTest {
    private val countries = FakeCountries()
    private val memory = FakeMemory()
    private val trip = FakeTrip(TripLanguages(EN, DE))
    private val usage = FakeUsage()

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.travel(country: String?): TravelViewModel {
        countries.network = country
        return TravelViewModel(countries, memory, trip, usage, FakePhrases()).also {
            backgroundScope.launch { it.state.collect {} }
            it.refresh()
            advanceUntilIdle()
        }
    }

    @Test
    fun arrivingSuggestsTheLanguageOncePerCountry() = runTest {
        val vm = travel("FR")
        val arrival = vm.state.value.arrival!!
        assertEquals(Arrival("FR", FR), arrival)
        vm.dismiss(arrival)
        advanceUntilIdle()
        assertNull(vm.state.value.arrival)
        assertEquals(TripLanguages(EN, DE), trip.languages.value)
    }

    @Test
    fun acceptingChangesTheDestinationOnly() = runTest {
        val vm = travel("FR")
        vm.accept(vm.state.value.arrival!!)
        advanceUntilIdle()
        assertEquals(TripLanguages(EN, FR), trip.languages.value)
        assertNull(vm.state.value.arrival)
    }

    @Test
    fun nothingIsSuggestedAtHomeOrForTheCurrentDestinationOrAnUnsupportedLanguage() = runTest {
        for (country in listOf("AU", "DE", "RS", null)) assertNull(country, travel(country).state.value.arrival)
        assertEquals(0, countries.locationUses)
    }

    @Test
    fun theLocationIsOnlyUsedAfterTheUserAgreed() = runTest {
        val vm = travel(null)
        countries.located = LocatedCountry.Found("FR")
        vm.lookUp()
        advanceUntilIdle()
        assertEquals(LookUp.NeedsLocation, vm.state.value.lookUp)
        assertEquals(0, countries.locationUses)
        vm.locate()
        advanceUntilIdle()
        assertEquals(LookUp.Found(Arrival("FR", FR)), vm.state.value.lookUp)
        assertEquals(1, countries.locationUses)
    }

    @Test
    fun theMobileNetworkMakesTheLocationUnnecessary() = runTest {
        val vm = travel("AU")
        vm.lookUp()
        advanceUntilIdle()
        assertEquals(LookUp.AlreadySet(Arrival("AU", EN)), vm.state.value.lookUp)
    }

    @Test
    fun setupDoesNotOfferTheUsersOwnLanguage() = runTest {
        trip.languages.value = null
        val vm = travel("AU")
        vm.lookUp(mine = EN)
        advanceUntilIdle()
        assertEquals(LookUp.AlreadySet(Arrival("AU", EN)), vm.state.value.lookUp)
    }

    private val now = TimeUnit.DAYS.toMillis(1_000)

    private fun daysAgo(days: Long) = now - TimeUnit.DAYS.toMillis(days)

    @Test
    fun onlyLanguagesUsedAndThenLeftAloneAreRemoved() = runTest {
        val packs = FakePacks(setOf(EN, DE, FR))
        val cleaner = UnusedLanguageCleaner(packs, usage, trip)
        // Downloaded for a later trip, never used: kept.
        assertTrue(cleaner.run(now).isEmpty())
        usage.lastUsed.value = mapOf(EN to daysAgo(90), DE to daysAgo(90), FR to daysAgo(29))
        assertTrue(cleaner.run(now).isEmpty())
        usage.lastUsed.value += FR to daysAgo(31)
        assertEquals(listOf(FR), cleaner.run(now))
        assertEquals(ModelStatus.NotDownloaded, packs.status.value[FR])
        // The current pair stays, however old.
        assertEquals(ModelStatus.Downloaded, packs.status.value[DE])
        assertEquals(listOf(FR), usage.removed.value)
        assertTrue(FR !in usage.lastUsed.value)
    }

    @Test
    fun nothingIsRemovedWhenSwitchedOff() = runTest {
        usage.autoRemove.value = false
        usage.lastUsed.value = mapOf(FR to daysAgo(400))
        assertTrue(UnusedLanguageCleaner(FakePacks(setOf(EN, DE, FR)), usage, trip).run(now).isEmpty())
    }
}
