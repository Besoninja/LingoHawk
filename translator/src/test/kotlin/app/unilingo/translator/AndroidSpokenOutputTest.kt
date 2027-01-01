package app.unilingo.translator

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import app.unilingo.core.domain.GOOGLE_SPEECH_APP
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.voices
import app.unilingo.core.model.LanguageTag
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

/** Against a simulated speech engine: what the real ones do can only be seen on a phone. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class)
class AndroidSpokenOutputTest {
    private val app = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val output = AndroidSpokenOutput(app, scope)
    private var engine: SpeechEngine = SpeechEngine.Checking

    private val tts get() = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    private fun voice(name: String, online: Boolean = false, features: Set<String>? = emptySet()) =
        Voice(name, Locale.forLanguageTag("af-ZA"), Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, online, features)

    private val notInstalled = setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "waited in vain for $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun <T> result(work: Deferred<T>): T {
        until("a result") { work.isCompleted }
        return work.getCompleted()
    }

    private fun installSpeechApp() {
        val service = ComponentName(GOOGLE_SPEECH_APP, "$GOOGLE_SPEECH_APP.Service")
        shadowOf(app.packageManager).addServiceIfNotPresent(service)
        shadowOf(app.packageManager).addIntentFilterForService(service, IntentFilter(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE))
    }

    private fun connect(status: Int = TextToSpeech.SUCCESS) {
        output.connect()
        until("the engine") { ShadowTextToSpeech.getLastTextToSpeechInstance() != null }
        tts.onInitListener.onInit(status)
        until("the voices") { engine != SpeechEngine.Checking }
    }

    private fun found(name: String) = engine.voices.first { it.id == name }

    private fun speak(voice: SystemVoice, onlineAllowed: Boolean = false) = scope.async { output.speak("toets", voice, onlineAllowed) }

    @Before
    fun setUp() {
        ShadowTextToSpeech.reset()
        app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        output.engine.onEach { engine = it }.launchIn(CoroutineScope(scope.coroutineContext + Dispatchers.Unconfined))
        installSpeechApp()
    }

    @After fun tearDown() = scope.cancel()

    @Test
    fun voicesAreReadWithWhatTheEngineSaysAboutThem() {
        listOf(voice("a"), voice("b", features = notInstalled), voice("c", online = true), voice("d", features = null))
            .forEach(ShadowTextToSpeech::addVoice)
        connect()
        assertEquals(true, found("a").installed)
        assertEquals(false, found("b").installed)
        assertFalse(found("c").offline)
        assertNull("no answer is not a yes", found("d").installed)
    }

    @Test
    fun anEngineThatFailsIsNotAnEngineWithoutVoices() {
        connect(TextToSpeech.ERROR)
        assertEquals(SpeechEngine.Failed, engine)
        // Trying again connects anew.
        ShadowTextToSpeech.addVoice(voice("a"))
        val old = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val again = scope.async { output.refresh() }
        until("a new connection") { ShadowTextToSpeech.getLastTextToSpeechInstance() !== old }
        tts.onInitListener.onInit(TextToSpeech.SUCCESS)
        result(again)
        assertEquals(1, engine.voices.size)
    }

    @Test
    fun withoutGooglesAppNoOtherEngineIsStarted() {
        shadowOf(app.packageManager).removePackage(GOOGLE_SPEECH_APP)
        shadowOf(app.packageManager).removeService(ComponentName(GOOGLE_SPEECH_APP, "$GOOGLE_SPEECH_APP.Service"))
        output.connect()
        until("an answer") { engine != SpeechEngine.Checking }
        assertEquals(SpeechEngine.Missing, engine)
        assertNull(ShadowTextToSpeech.getLastTextToSpeechInstance())
    }

    @Test
    fun newVoicesAnnouncedByTheEngineAreFound() {
        ShadowTextToSpeech.addVoice(voice("a", features = notInstalled))
        connect()
        ShadowTextToSpeech.addVoice(voice("b"))
        app.sendBroadcast(Intent(TextToSpeech.Engine.ACTION_TTS_DATA_INSTALLED))
        until("the new voice") { engine.voices.any { it.id == "b" } }
    }

    @Test
    fun downloadingSelectsTheVoiceAndSpeaksNothing() {
        ShadowTextToSpeech.addVoice(voice("a", features = notInstalled))
        ShadowTextToSpeech.addVoice(voice("net", online = true))
        connect()
        assertTrue(result(scope.async { output.requestDownload(found("a")) }))
        assertEquals("a", tts.currentVoice.name)
        assertFalse(result(scope.async { output.requestDownload(found("net")) }))
        assertTrue(tts.spokenTextList.isEmpty())
    }

    @Test
    fun anInstalledVoiceSpeaks() {
        ShadowTextToSpeech.addVoice(voice("a"))
        connect()
        assertEquals(SpeakResult.Done, result(speak(found("a"))))
        assertEquals(listOf("toets"), tts.spokenTextList)
        assertEquals("a", tts.currentVoice.name)
    }

    @Test
    fun anOnlineVoiceIsRefusedWithoutConsent() {
        ShadowTextToSpeech.addVoice(voice("net", online = true))
        connect()
        assertEquals(SpeakResult.Failed, result(speak(found("net"))))
        assertTrue(tts.spokenTextList.isEmpty())
        assertEquals(SpeakResult.Done, result(speak(found("net"), onlineAllowed = true)))
        assertEquals(listOf("toets"), tts.spokenTextList)
    }

    @Test
    fun aVoiceThatIsNotWhatItWasIsNotUsed() {
        ShadowTextToSpeech.addVoice(voice("a", features = notInstalled))
        ShadowTextToSpeech.addVoice(voice("net", online = true))
        connect()
        // The screen believes that it is installed, or offline, or another language's.
        assertEquals(SpeakResult.NotInstalled, result(speak(found("a").copy(installed = true))))
        assertEquals(SpeakResult.Failed, result(speak(found("net").copy(offline = true), onlineAllowed = true)))
        assertEquals(SpeakResult.Failed, result(speak(found("a").copy(locale = LanguageTag("nl-NL")))))
        assertEquals(SpeakResult.Failed, result(speak(found("a").copy(id = "gone"))))
        assertTrue(tts.spokenTextList.isEmpty())
    }

    @Test
    fun errorsWhileSpeakingAreToldApart() {
        ShadowTextToSpeech.addVoice(voice("net", online = true))
        connect()
        val expected = mapOf(
            TextToSpeech.ERROR_NOT_INSTALLED_YET to SpeakResult.NotInstalled,
            TextToSpeech.ERROR_NETWORK to SpeakResult.Network,
            TextToSpeech.ERROR_NETWORK_TIMEOUT to SpeakResult.Network,
            TextToSpeech.ERROR_SERVICE to SpeakResult.Failed,
            TextToSpeech.ERROR_SYNTHESIS to SpeakResult.Failed,
            TextToSpeech.ERROR_OUTPUT to SpeakResult.Failed
        )
        var utterance = 0
        for ((code, result) in expected) {
            val before = tts.utteranceProgressListener
            val speaking = speak(found("net"), onlineAllowed = true)
            val id = "${++utterance}-0"
            // Sent as soon as the listener is there, before the simulated engine reports success.
            val end = System.nanoTime() + 10_000_000_000
            while (tts.utteranceProgressListener === before && System.nanoTime() < end) {
                shadowOf(Looper.getMainLooper()).runOneTask()
                Thread.sleep(2)
            }
            tts.utteranceProgressListener.onError(id, code)
            assertEquals("error $code", result, result(speaking))
        }
    }
}
