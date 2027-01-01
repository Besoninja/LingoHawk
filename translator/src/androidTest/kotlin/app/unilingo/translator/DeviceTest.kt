package app.unilingo.translator

import android.app.ActivityManager
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.unilingo.core.domain.GOOGLE_SPEECH_APP
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.speech.sherpa.ParakeetVoicePack
import app.unilingo.core.speech.sherpa.SherpaSpeechToText
import app.unilingo.feature.translate.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * For phones we do not have: a guided walk through a fresh install,
 * in the phone's own language, with real downloads and the real engines. Needs Wi-Fi.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun text(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun language(tag: String): String {
        val locale = compose.activity.resources.configuration.locales[0]
        return Locale.forLanguageTag(tag).getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }

    /** False also while the app has not drawn anything yet. */
    private fun shown(text: String) = try {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false
    }

    private fun waitFor(text: String, seconds: Int = 15) = compose.waitUntil("'$text' on ${Build.MODEL}", seconds * 1000L) { shown(text) }

    private fun tap(text: String) = compose.onAllNodesWithText(text).onLast().performClick()

    private fun choose(label: String, tag: String) {
        tap(label)
        waitFor(text(R.string.languages_search))
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput(Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH))
        compose.waitUntil("one language left", 5_000) { compose.onAllNodesWithText(language(tag)).fetchSemanticsNodes().isNotEmpty() }
        tap(language(tag))
    }

    @Test
    fun translatesChecksAndReadsAloud() {
        waitFor(text(R.string.setup_title))
        // From English to French, whatever the phone speaks. The phone's language is a third one, or the test swaps it.
        choose(text(R.string.setup_mine), "en")
        choose(text(R.string.setup_destination), "fr")
        tap(text(R.string.setup_continue))
        waitFor(text(R.string.download_title, language("fr")))
        compose.onNode(hasSetTextAction()).performTextInput("Where is the station?")
        val started = SystemClock.elapsedRealtime()
        compose.onAllNodesWithText(text(R.string.download_button)).onFirst().performScrollTo().performClick()
        waitFor(text(R.string.translate_result, language("fr")), 240)
        report("download and first translation", SystemClock.elapsedRealtime() - started)
        assertTrue("not French", shown("gare") || shown("station"))
        waitFor(text(R.string.translate_disclaimer))

        compose.onAllNodesWithText(text(R.string.check_button, language("en"))).onFirst().performScrollTo().performClick()
        waitFor(text(R.string.check_result, language("en")))

        val play = text(R.string.spoken_play, language("fr"))
        compose.waitUntil("an answer about voices", 15_000) {
            shown(play) ||
                shown(text(R.string.spoken_download, language("fr"))) ||
                shown(text(R.string.spoken_unavailable, language("fr"))) ||
                shown(text(R.string.spoken_online_only, language("fr"))) ||
                shown(text(R.string.spoken_unknown, language("fr"))) ||
                shown(text(R.string.spoken_needs_app))
        }
        val get = text(R.string.spoken_download, language("fr"))
        if (shown(get)) {
            assertTrue("the phone has a French voice that the app does not see", !hasFrenchVoice())
            val started = SystemClock.elapsedRealtime()
            compose.onAllNodesWithText(get).onFirst().performScrollTo().performClick()
            // After two minutes the app gives up and says so.
            while (!shown(play) && SystemClock.elapsedRealtime() - started < 130_000) SystemClock.sleep(500)
            report("the app fetched a French voice: ${shown(play)}", SystemClock.elapsedRealtime() - started)
        }
        if (shown(play)) {
            compose.onAllNodesWithText(play).onFirst().performScrollTo().performClick()
            SystemClock.sleep(1_500)
            compose.waitUntil("the voice to finish", 30_000) { shown(play) }
            report("spoken; muted=${shown(text(R.string.spoken_muted))}", 0)
            assertTrue("reading aloud failed", !shown(text(R.string.spoken_failed)))
        } else {
            report("no installed French voice; app missing=${shown(text(R.string.spoken_needs_app))}", 0)
        }

        compose.onNodeWithContentDescription(text(R.string.translate_languages)).performClick()
        compose.waitUntil("the trip card", 15_000) { shown(text(R.string.trip_text)) }
        tap(text(R.string.arrival_look_up))
        compose.waitForIdle()
    }

    /** Asks Google's speech app directly. */
    private fun hasFrenchVoice(): Boolean {
        val ready = CountDownLatch(1)
        val tts = TextToSpeech(InstrumentationRegistry.getInstrumentation().targetContext, { ready.countDown() }, GOOGLE_SPEECH_APP)
        ready.await(15, TimeUnit.SECONDS)
        val found = tts.voices.orEmpty().any {
            it.isFrench() && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }
        tts.shutdown()
        return found
    }

    private fun Voice.isFrench() = locale.language == "fr" || locale.language == "fra"

    /** Which speech engines the maker ships, which one is preferred, and what it offers. */
    @Test
    fun reportsSpeechEngines() {
        val ready = CountDownLatch(1)
        val tts = TextToSpeech(InstrumentationRegistry.getInstrumentation().targetContext) { ready.countDown() }
        report("engine answered: ${ready.await(15, TimeUnit.SECONDS)}", 0)
        report("engines ${tts.engines.map { it.name }}, preferred ${tts.defaultEngine}", 0)
        val offline = tts.voices.orEmpty().filter { !it.isNetworkConnectionRequired }
        val (missing, installed) = offline.partition { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
        report("installed ${installed.map { it.locale.language }.toSortedSet()}", 0)
        report("to download ${missing.map { it.locale.language }.toSortedSet()}", 0)
        for (engine in tts.engines) {
            val answered = CountDownLatch(1)
            val one = TextToSpeech(InstrumentationRegistry.getInstrumentation().targetContext, { answered.countDown() }, engine.name)
            answered.await(15, TimeUnit.SECONDS)
            val counts = one.voices.orEmpty().filter { !it.isNetworkConnectionRequired && !it.name.endsWith("-language") }
                .groupingBy { it.locale.language }.eachCount().toSortedMap()
            report("offline voices of ${engine.name}: $counts", 0)
            one.shutdown()
        }
        // The app's "Download voice" button counts on this.
        val french = missing.firstOrNull { it.isFrench() }
        if (french != null && installed.none { it.isFrench() }) {
            val started = SystemClock.elapsedRealtime()
            tts.setVoice(french)
            var arrived = false
            while (!arrived && SystemClock.elapsedRealtime() - started < 45_000) {
                SystemClock.sleep(1_000)
                arrived = tts.voices.orEmpty().any { it.name == french.name && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            }
            report("fetched a French voice by itself: $arrived", SystemClock.elapsedRealtime() - started)
        }
        tts.shutdown()
    }

    /** Downloads the 671 MB voice pack and transcribes a recorded sentence, on phones the app offers it to. */
    @Test
    fun understandsARecordedSentence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val pack = ParakeetVoicePack(context, scope)
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        report("memory ${memory.totalMem / 1_000_000} MB, voice offered: ${pack.phoneSupported}", 0)
        assumeTrue(pack.phoneSupported)

        var started = SystemClock.elapsedRealtime()
        pack.download(allowMetered = true)
        val status = withTimeout(8 * 60_000) { pack.status.first { it == VoicePackStatus.Installed || it is VoicePackStatus.Failed } }
        report("voice pack $status", SystemClock.elapsedRealtime() - started)
        assertTrue("$status", status == VoicePackStatus.Installed)

        val wav = InstrumentationRegistry.getInstrumentation().context.assets.open("speech-en.wav").use { it.readBytes() }
        val pcm = ByteBuffer.wrap(wav, WAV_HEADER, wav.size - WAV_HEADER).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = FloatArray(pcm.remaining()) { pcm.get(it) / 32768f }
        val engine = SherpaSpeechToText({ pack.directory }, scope)
        started = SystemClock.elapsedRealtime()
        engine.prepare()
        report("model loaded", SystemClock.elapsedRealtime() - started)
        started = SystemClock.elapsedRealtime()
        val heard = engine.transcribe(samples)
        report("heard '$heard', using ${Debug.getPss() / 1024} MB", SystemClock.elapsedRealtime() - started)
        assertTrue(heard, "cabbage juice" in heard)
    }

    private fun report(what: String, ms: Long) = Log.w("DEVICETEST", "${Build.MODEL} Android ${Build.VERSION.RELEASE}: $what${if (ms > 0) ", $ms ms" else ""}")

    private companion object {
        const val WAV_HEADER = 44
    }
}
