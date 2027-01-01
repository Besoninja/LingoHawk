package app.unilingo.feature.translate

import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.model.ModelStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelsTest {
    private val phrases = FakePhrases()
    private val device = FakeDevice()
    private val trip = FakeTrip()
    private val usage = FakeUsage()

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.translator(packs: FakePacks) = TranslateViewModel(phrases, packs, device, trip, usage).also {
        backgroundScope.launch { it.state.collect {} }
        advanceUntilIdle()
    }

    private val TranslateViewModel.done get() = state.value?.result as TranslationResult.Done

    @Test
    fun aMissingLanguageIsOfferedForDownloadAndNothingIsTranslated() = runTest {
        val vm = translator(FakePacks(setOf(EN)))
        vm.setText("Hello")
        advanceUntilIdle()
        val prompt = vm.state.value!!.download!!
        assertEquals(listOf(DE), prompt.plan.languages)
        assertEquals(45 * MB, prompt.plan.bytes)
        assertEquals(DownloadStatus.Ready, prompt.status)
        assertTrue(phrases.calls.isEmpty())
    }

    @Test
    fun waitingTextIsTranslatedOnceTheDownloadFinishes() = runTest {
        val packs = FakePacks(setOf(EN))
        val vm = translator(packs)
        vm.setText("Hello")
        vm.download()
        advanceUntilIdle()
        assertEquals(DownloadStatus.Running, vm.state.value!!.download!!.status)
        packs.set(DE, ModelStatus.Downloaded)
        advanceUntilIdle()
        assertNull(vm.state.value!!.download)
        assertEquals(TranslationResult.Done("Hello", "[de]Hello", EN, DE), vm.done)
    }

    @Test
    fun aFailedDownloadCanBeRetried() = runTest {
        val packs = FakePacks(setOf(EN))
        val vm = translator(packs)
        packs.set(DE, ModelStatus.Failed)
        advanceUntilIdle()
        assertEquals(DownloadStatus.Failed, vm.state.value!!.download!!.status)
        vm.download()
        advanceUntilIdle()
        assertEquals(listOf(DE to false), packs.requested)
    }

    @Test
    fun noDownloadWithoutEnoughStorageEvenIfItRanOutAfterThePromptWasShown() = runTest {
        val packs = FakePacks(setOf(EN))
        val vm = translator(packs)
        assertTrue(vm.state.value!!.download!!.plan.fits)
        device.free = 150 * MB
        vm.download()
        advanceUntilIdle()
        assertTrue(packs.requested.isEmpty())
        assertFalse(vm.state.value!!.download!!.plan.fits)
        device.free = 500 * MB
        vm.refreshStorage()
        advanceUntilIdle()
        assertTrue(vm.state.value!!.download!!.plan.fits)
    }

    @Test
    fun mobileDataIsUsedOnlyWhenTheButtonSaidSo() = runTest {
        val packs = FakePacks(setOf(EN))
        val vm = translator(packs)
        device.network.value = NetworkState.Offline
        advanceUntilIdle()
        vm.download()
        advanceUntilIdle()
        assertTrue(packs.requested.isEmpty())
        device.network.value = NetworkState.Metered
        advanceUntilIdle()
        vm.download()
        advanceUntilIdle()
        assertEquals(listOf(DE to true), packs.requested)
    }

    @Test
    fun typingTranslatesOnlyAfterAPause() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setText("Hel")
        advanceTimeBy(TranslateViewModel.TYPING_PAUSE_MS / 2)
        vm.setText("Hello")
        advanceUntilIdle()
        assertEquals(listOf("Hello"), phrases.calls.map { it.first })
        vm.setText("")
        advanceUntilIdle()
        assertEquals(TranslationResult.None, vm.state.value!!.result)
    }

    @Test
    fun anEngineFailureIsShownAndCanBeRetried() = runTest {
        phrases.failing = true
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setText("Hello")
        advanceUntilIdle()
        assertEquals(TranslationResult.Failed, vm.state.value!!.result)
        assertEquals("Hello", vm.text.value)
        phrases.failing = false
        vm.retry()
        advanceUntilIdle()
        assertEquals("[de]Hello", vm.done.translation)
    }

    @Test
    fun checkingTheMeaningTranslatesBackAndKeepsTheText() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setText("Hello")
        advanceUntilIdle()
        vm.checkMeaning()
        advanceUntilIdle()
        assertEquals("[en][de]Hello", vm.state.value!!.check!!.text)
        assertEquals("Hello", vm.text.value)
        assertEquals(Triple("[de]Hello", DE, EN), phrases.calls.last())
        vm.setText("Goodbye")
        advanceUntilIdle()
        assertNull(vm.state.value!!.check)
    }

    @Test
    fun aFailedCheckKeepsTheTranslationAndCanBeRepeated() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setText("Hello")
        advanceUntilIdle()
        phrases.failing = true
        vm.checkMeaning()
        advanceUntilIdle()
        assertTrue(vm.state.value!!.check!!.failed)
        assertEquals("[de]Hello", vm.done.translation)
        phrases.failing = false
        vm.checkMeaning()
        advanceUntilIdle()
        assertEquals("[en][de]Hello", vm.state.value!!.check!!.text)
    }

    @Test
    fun translatingMarksBothLanguagesAsUsed() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        assertTrue(usage.lastUsed.value.isEmpty())
        vm.setText("Hello")
        advanceUntilIdle()
        assertEquals(setOf(EN, DE), usage.lastUsed.value.keys)
    }

    @Test
    fun turningTheTripAroundElsewhereIsTakenOverButAReplySwapIsKept() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.swap()
        advanceUntilIdle()
        assertEquals(DE to EN, vm.state.value!!.let { it.from to it.to })
        trip.set(TripLanguages(DE, EN))
        advanceUntilIdle()
        assertEquals(DE to EN, vm.state.value!!.let { it.from to it.to })
        trip.set(TripLanguages(EN, DE))
        advanceUntilIdle()
        assertEquals(EN to DE, vm.state.value!!.let { it.from to it.to })
    }

    @Test
    fun aDestinationAcceptedElsewhereIsTakenOver() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE, FR)))
        trip.set(TripLanguages(EN, FR))
        advanceUntilIdle()
        assertEquals(EN to FR, vm.state.value!!.let { it.from to it.to })
    }

    @Test
    fun swappingForAReplyDoesNotChangeTheSavedTrip() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setText("Hello")
        advanceUntilIdle()
        vm.swap()
        advanceUntilIdle()
        assertEquals("[de]Hello", vm.text.value)
        assertEquals(DE, vm.state.value!!.from)
        assertEquals(EN, vm.state.value!!.to)
        assertEquals(TripLanguages(EN, DE), trip.languages.value)
    }

    @Test
    fun aNewDestinationIsRememberedAlsoWhenChangedWhileSwapped() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE, FR)))
        vm.swap()
        vm.setFrom(FR)
        advanceUntilIdle()
        assertEquals(TripLanguages(EN, FR), trip.languages.value)
    }

    @Test
    fun choosingTheOtherSidesLanguageSwapsThem() = runTest {
        val vm = translator(FakePacks(setOf(EN, DE)))
        vm.setTo(EN)
        advanceUntilIdle()
        assertEquals(DE to EN, vm.state.value!!.let { it.from to it.to })
    }

    @Test
    fun severalLanguagesCanBePickedAndTheirSizeIsAddedUp() = runTest {
        val packs = FakePacks(setOf(EN))
        val vm = LanguagesViewModel(packs, device, usage)
        backgroundScope.launch { vm.state.collect {} }
        vm.toggle(DE)
        vm.toggle(FR)
        advanceUntilIdle()
        assertEquals(90 * MB, vm.state.value.plan.bytes)
        vm.download()
        advanceUntilIdle()
        assertEquals(setOf(DE, FR), packs.requested.map { it.first }.toSet())
        assertTrue(vm.state.value.selected.isEmpty())
    }
}
