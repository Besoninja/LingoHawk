package app.unilingo.translator

import android.icu.text.MessageFormat
import android.icu.util.ULocale
import android.media.AudioManager
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.speech.sherpa.SherpaVoices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Fetches and speaks with each of the app's own voices on a real phone. Needs Wi-Fi the first time. */
@RunWith(AndroidJUnit4::class)
class OwnVoicesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val voices = SherpaVoices(context, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private val texts = mapOf(
        "af" to "Goeie môre. Waar is die naaste hospitaal? Dit kos R12,50 om 10:30.",
        "fa" to "سلام. نزدیک‌ترین بیمارستان کجاست؟ قیمت ۱۲ یورو است.",
        "ga" to "Dia duit. Cá bhfuil an t-ospidéal is gaire? Cosnaíonn sé €12.",
        "mt" to "Bonġu. Fejn hu l-eqreb sptar? Jiswa €12."
    )

    private fun voice(language: String): SystemVoice = runBlocking {
        voices.voices.first { all -> all.all { it.installed != null } }
    }.first { it.id.endsWith("-$language") }

    private fun note(text: String) = Log.i("OwnVoicesTest", text)

    @Test
    fun figures_have_words_in_every_language() {
        for (language in texts.keys) {
            val words = MessageFormat("{0,spellout}", ULocale(language)).let { f -> listOf(0.0, 12.0, 12.5, 1250.0).map { f.format(arrayOf<Any>(it)) } }
            note("$language figures $words")
            assertFalse("$language $words", words.any { w -> w.any { it.isDigit() } })
        }
    }

    @Test
    fun every_voice_can_be_fetched_and_heard() = runBlocking {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2, 0)
        for ((language, text) in texts) {
            var started = SystemClock.elapsedRealtime()
            if (voice(language).installed != true) {
                voices.download(voice(language), allowMetered = false)
                withTimeout(300_000) {
                    voices.voices.first { all ->
                        all.first { it.id.endsWith("-$language") }.download.let {
                            it == VoicePackStatus.Installed ||
                                it is VoicePackStatus.Failed
                        }
                    }
                }
                note("$language fetched in ${SystemClock.elapsedRealtime() - started} ms: ${voice(language).download}")
            }
            assertEquals(language, true, voice(language).installed)
            for (run in listOf("first", "second")) {
                started = SystemClock.elapsedRealtime()
                val result = voices.speak(text, voice(language))
                note("$language $run: $result after ${SystemClock.elapsedRealtime() - started} ms, memory ${Debug.getPss() / 1024} MB")
                assertEquals(language, SpeakResult.Done, result)
            }
        }
    }
}
