package app.unilingo.feature.translate

import app.unilingo.core.domain.EspeakConsent
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.OnlineVoiceConsent
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SpokenOutput
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.VoiceChoices
import app.unilingo.core.domain.VoiceSource
import app.unilingo.core.domain.spokenSupport
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun german(id: String, installed: Boolean? = true, offline: Boolean = true) = SystemVoice(id, LanguageTag("de-DE"), offline, installed)

private fun french(id: String, installed: Boolean?) = SystemVoice(id, LanguageTag("fr-FR"), offline = true, installed)

private class FakeChoices : VoiceChoices {
    override val chosen = MutableStateFlow(emptyMap<LanguageTag, String>())

    override suspend fun choose(language: LanguageTag, voiceId: String) {
        chosen.value += language to voiceId
    }
}

private class FakeConsent : OnlineVoiceConsent {
    override val given = MutableStateFlow(false)

    override suspend fun set(given: Boolean) {
        this.given.value = given
    }
}

private class FakeEspeak : EspeakConsent {
    override val given = MutableStateFlow(false)

    override suspend fun set(given: Boolean) {
        this.given.value = given
    }
}

private class FakeOutput : SpokenOutput {
    override val engine = MutableStateFlow<SpeechEngine>(SpeechEngine.Ready(listOf(german("a"), german("b"))))

    /** What the speech app would say if asked again. */
    var next: SpeechEngine? = null
    var connected = false
    var speaking = false
    var finish = CompletableDeferred<SpeakResult>()
    var refreshed = 0

    override fun connect() {
        connected = true
    }

    override fun disconnect() {
        connected = false
    }

    override suspend fun refresh() {
        refreshed++
        next?.let { engine.value = it }
    }

    val used = mutableListOf<Pair<String, Boolean>>()
    val asked = mutableListOf<String>()
    var accepts = true

    val metered = mutableListOf<Boolean>()
    val cancelled = mutableListOf<String>()

    override suspend fun requestDownload(voice: SystemVoice, allowMetered: Boolean): Boolean {
        asked += voice.id
        metered += allowMetered
        return accepts
    }

    override suspend fun cancelDownload(voice: SystemVoice) {
        cancelled += voice.id
    }

    override suspend fun speak(text: String, voice: SystemVoice, onlineAllowed: Boolean): SpeakResult {
        used += voice.id to onlineAllowed
        speaking = true
        try {
            return finish.await()
        } finally {
            speaking = false
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SpokenTest {
    private val output = FakeOutput()
    private val choices = FakeChoices()
    private val consent = FakeConsent()
    private val espeak = FakeEspeak()
    private val device = FakeDevice()

    private fun TestScope.viewModel() = SpokenViewModel(output, device, choices, consent, espeak).also {
        it.shown()
        runCurrent()
    }

    private fun voices(vararg voices: SystemVoice) {
        output.engine.value = SpeechEngine.Ready(voices.toList())
    }

    private fun later(vararg voices: SystemVoice) {
        output.next = SpeechEngine.Ready(voices.toList())
    }

    private fun SpokenViewModel.support(language: LanguageTag = DE) = spokenSupport(language, state.value.engine)

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    // Speaking

    @Test
    fun speakingEndsByItselfAndExplainsAMutedPhone() = runTest {
        val vm = viewModel()
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertTrue(vm.state.value.speaking)
        output.finish.complete(SpeakResult.Muted)
        advanceUntilIdle()
        assertFalse(vm.state.value.speaking)
        assertEquals(SpeakResult.Muted, vm.state.value.problem)
    }

    @Test
    fun anOfflineVoiceIsPlayedWithoutPermissionToGoOnline() = runTest {
        device.internet.value = NetworkState.Offline
        consent.given.value = true
        voices(german("a"), german("net", offline = false))
        val vm = viewModel()
        output.finish.complete(SpeakResult.Done)
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertEquals(listOf("a" to false), output.used)
        assertNull(vm.state.value.problem)
    }

    @Test
    fun everyFailureIsShownAndTheVoicesAreReadAgain() = runTest {
        val vm = viewModel()
        for (failure in listOf(SpeakResult.Failed, SpeakResult.NotInstalled, SpeakResult.Network)) {
            output.finish = CompletableDeferred(failure)
            val before = output.refreshed
            vm.speak("Hallo", DE)
            advanceUntilIdle()
            assertEquals(failure, vm.state.value.problem)
            assertTrue(output.refreshed > before)
            assertTrue("a network error does not mean that the phone is offline", vm.state.value.online)
        }
        assertTrue("never online after an offline failure", output.used.none { it.second })
    }

    @Test
    fun aVoiceThatTurnsOutToBeUnfinishedIsOfferedForDownload() = runTest {
        val vm = viewModel()
        later(german("a", installed = false))
        output.finish.complete(SpeakResult.NotInstalled)
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertEquals(SpokenSupport.NeedsDownload, vm.support())
    }

    @Test
    fun leavingTheScreenSilencesThePhoneAndLetsGoOfTheEngine() = runTest {
        val vm = viewModel()
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertTrue(output.speaking && output.connected)
        vm.left()
        advanceUntilIdle()
        assertFalse(output.speaking || output.connected || vm.state.value.speaking)
    }

    // Online voices and consent

    private fun onlineOnly() = voices(german("net", offline = false))

    @Test
    fun onlineSpeechAsksFirstAndRemembersOnlyYes() = runTest {
        onlineOnly()
        val vm = viewModel()
        repeat(2) {
            vm.speakOnline("Hallo", DE)
            advanceUntilIdle()
            assertTrue(vm.state.value.askConsent)
            vm.declineOnline()
            advanceUntilIdle()
            assertFalse(vm.state.value.askConsent || consent.given.value)
        }
        assertTrue(output.used.isEmpty())

        vm.speakOnline("Hallo", DE)
        advanceUntilIdle()
        output.finish.complete(SpeakResult.Done)
        vm.agreeAndSpeak("Hallo", DE)
        advanceUntilIdle()
        assertTrue(consent.given.value)
        vm.speakOnline("Hallo", DE)
        advanceUntilIdle()
        assertFalse(vm.state.value.askConsent)
        assertEquals(listOf("net" to true, "net" to true), output.used)
    }

    @Test
    fun theSwitchExplainsBeforeTurningOnAndRevokesAtOnce() = runTest {
        onlineOnly()
        val vm = viewModel()
        vm.setOnlineVoices(true)
        advanceUntilIdle()
        assertTrue(vm.state.value.askConsent)
        assertFalse(consent.given.value)
        vm.agree()
        advanceUntilIdle()
        assertTrue(vm.state.value.onlineAllowed)
        assertFalse(vm.state.value.askConsent)

        vm.setOnlineVoices(false)
        advanceUntilIdle()
        assertFalse(vm.state.value.onlineAllowed)
        vm.speakOnline("Hallo", DE)
        advanceUntilIdle()
        assertTrue(vm.state.value.askConsent)
        assertTrue(output.used.isEmpty())
    }

    @Test
    fun playNeverFallsBackToAnOnlineVoice() = runTest {
        onlineOnly()
        consent.given.value = true
        val vm = viewModel()
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertTrue(output.used.isEmpty())
        assertEquals(SpeakResult.Failed, vm.state.value.problem)
    }

    // Downloads

    private fun missing() = voices(german("a", installed = false))

    @Test
    fun aDownloadedVoiceCanBePlayedAtOnce() = runTest {
        missing()
        val vm = viewModel()
        vm.getVoice(DE)
        runCurrent()
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        advanceTimeBy(5_000)
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        later(german("a"))
        advanceTimeBy(1_001)
        runCurrent()
        assertNull(vm.state.value.downloads[DE])
        assertEquals(SpokenSupport.Ready, vm.support())
        assertEquals(listOf("a"), output.asked)
        assertTrue("downloading sends no text", output.used.isEmpty())
    }

    @Test
    fun aRefusedDownloadFailsAtOnceAndCanBeTriedAgain() = runTest {
        missing()
        output.accepts = false
        val vm = viewModel()
        vm.getVoice(DE)
        runCurrent()
        assertEquals(VoiceDownload.Failed, vm.state.value.downloads[DE])
        output.accepts = true
        vm.getVoice(DE)
        runCurrent()
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        vm.left()
    }

    @Test
    fun afterTwoMinutesTheAppStopsWaitingButStillFindsTheVoiceLater() = runTest {
        missing()
        val vm = viewModel()
        vm.getVoice(DE)
        advanceTimeBy(119_000)
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        advanceTimeBy(1_500)
        assertEquals(VoiceDownload.Failed, vm.state.value.downloads[DE])
        later(german("a"))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(SpokenSupport.Ready, vm.support())
    }

    @Test
    fun losingTheConnectionEndsTheDownload() = runTest {
        missing()
        val vm = viewModel()
        vm.getVoice(DE)
        advanceTimeBy(3_000)
        device.internet.value = NetworkState.Offline
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(VoiceDownload.Failed, vm.state.value.downloads[DE])
        assertFalse(vm.state.value.online)
    }

    @Test
    fun anotherLanguageDoesNotInheritTheDownload() = runTest {
        voices(german("a", installed = false), french("f", installed = false))
        val vm = viewModel()
        vm.getVoice(DE)
        advanceTimeBy(2_000)
        // The screen does this when the language changes.
        vm.stop()
        vm.refresh()
        runCurrent()
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        assertNull(vm.state.value.downloads[FR])
        later(german("a"), french("f", installed = false))
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(SpokenSupport.Ready, vm.support(DE))
        assertEquals(SpokenSupport.NeedsDownload, vm.support(FR))
        assertTrue("nothing is spoken by itself", output.used.isEmpty())
    }

    @Test
    fun leavingStopsLookingAndComingBackGoesOn() = runTest {
        missing()
        val vm = viewModel()
        vm.getVoice(DE)
        advanceTimeBy(2_000)
        vm.left()
        val looked = output.refreshed
        advanceTimeBy(300_000)
        assertEquals(looked, output.refreshed)
        later(german("a"))
        vm.shown()
        advanceUntilIdle()
        assertEquals(SpokenSupport.Ready, vm.support())
        assertNull(vm.state.value.downloads[DE])
    }

    @Test
    fun aCancelledInstallationIsNotTakenForSuccess() = runTest {
        missing()
        output.accepts = false
        val vm = viewModel()
        vm.getVoice(DE)
        runCurrent()
        // To the speech app's settings and back, with nothing installed.
        vm.left()
        vm.shown()
        advanceUntilIdle()
        assertEquals(SpokenSupport.NeedsDownload, vm.support())
        assertEquals(VoiceDownload.Failed, vm.state.value.downloads[DE])
    }

    // Looking again

    @Test
    fun aChangedConnectionIsShownAndTheVoicesAreReadAgain() = runTest {
        val vm = viewModel()
        val before = output.refreshed
        device.internet.value = NetworkState.Offline
        advanceUntilIdle()
        assertFalse(vm.state.value.online)
        device.internet.value = NetworkState.Metered
        advanceUntilIdle()
        assertTrue(vm.state.value.online)
        assertEquals(before + 2, output.refreshed)
        vm.left()
        device.internet.value = NetworkState.Offline
        advanceUntilIdle()
        assertEquals("nothing is read while the screen is hidden", before + 2, output.refreshed)
    }

    @Test
    fun tryingAgainAfterAnEngineFailureFindsTheVoices() = runTest {
        output.engine.value = SpeechEngine.Failed
        val vm = viewModel()
        assertEquals(SpokenSupport.Unknown, vm.support())
        later(german("a"))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(SpokenSupport.Ready, vm.support())
    }

    // Picking a voice

    @Test
    fun aPickedVoiceIsPlayedAtOnceAndUsedFromThenOn() = runTest {
        val vm = viewModel()
        for (id in listOf("b", "a", "b")) {
            vm.choose(DE, german(id), "Hallo")
            advanceUntilIdle()
            assertEquals(id to false, output.used.last())
        }
        vm.stop()
        output.used.clear()
        vm.speak("Hallo", DE)
        advanceUntilIdle()
        assertEquals(listOf("b" to false), output.used)
    }

    @Test
    fun aPickedVoiceThatIsMissingIsFetchedFirst() = runTest {
        voices(german("a"), german("c", installed = false))
        val vm = viewModel()
        vm.choose(DE, german("c", installed = false), "Hallo")
        advanceTimeBy(2_000)
        assertEquals(VoiceDownload.Running, vm.state.value.downloads[DE])
        assertTrue(output.used.isEmpty())
        later(german("a"), german("c"))
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(listOf("c" to false), output.used)
    }

    @Test
    fun aPickedVoiceIsNotPlayedAfterTheTextHasChanged() = runTest {
        voices(german("a"), german("c", installed = false))
        val vm = viewModel()
        vm.choose(DE, german("c", installed = false), "Hallo")
        advanceTimeBy(2_000)
        vm.stop()
        later(german("a"), german("c"))
        advanceUntilIdle()
        assertTrue(output.used.isEmpty())
    }

    // The app's own voices and eSpeak NG

    @Test
    fun theAppsOwnVoiceIsFetchedWithoutATimeLimit() = runTest {
        val own = german("own", installed = false).copy(source = VoiceSource.Own, bytes = 76_000_000)
        voices(own)
        val vm = viewModel()
        vm.getVoice(DE)
        advanceTimeBy(SpokenViewModel.DOWNLOAD_TIMEOUT_MS * 2)
        runCurrent()
        assertEquals(listOf("own"), output.asked)
        assertEquals(listOf(false), output.metered)
        assertTrue(vm.state.value.downloads.isEmpty())
        device.internet.value = NetworkState.Metered
        runCurrent()
        vm.getVoice(DE)
        runCurrent()
        assertEquals(listOf(false, true), output.metered)
        vm.cancelDownload(DE)
        runCurrent()
        assertEquals(listOf("own"), output.cancelled)
    }

    @Test
    fun espeakIsUsedOnlyAfterTheUserAgreedAndCanBeSwitchedOff() = runTest {
        val vm = viewModel()
        assertFalse(espeak.given.value)
        vm.allowEspeak(true)
        runCurrent()
        assertTrue(espeak.given.value)
        vm.speak("Hallo", DE)
        runCurrent()
        vm.allowEspeak(false)
        runCurrent()
        assertFalse(espeak.given.value)
        assertFalse(output.speaking)
    }
}
