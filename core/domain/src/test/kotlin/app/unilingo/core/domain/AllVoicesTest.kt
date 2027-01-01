package app.unilingo.core.domain

import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AllVoicesTest {
    private val log = mutableListOf<String>()

    private inner class App(val name: String, start: SpeechEngine) : SpokenOutput {
        override val engine = MutableStateFlow(start)

        override fun connect() {
            log += "$name connect"
        }

        override fun disconnect() {
            log += "$name disconnect"
        }

        override suspend fun refresh() {
            log += "$name refresh"
        }

        override suspend fun requestDownload(voice: SystemVoice, allowMetered: Boolean): Boolean {
            log += "$name download ${voice.id}"
            return true
        }

        override suspend fun speak(text: String, voice: SystemVoice, onlineAllowed: Boolean): SpeakResult {
            log += "$name speak ${voice.id} $onlineAllowed"
            return SpeakResult.Done
        }
    }

    private inner class Own : OwnVoices {
        override val voices = MutableStateFlow(listOf(voice("af-ZA", VoiceSource.Own, installed = false)))

        override suspend fun download(voice: SystemVoice, allowMetered: Boolean) {
            log += "own download ${voice.id} $allowMetered"
        }

        override suspend fun cancel(voice: SystemVoice) {
            log += "own cancel ${voice.id}"
        }

        override suspend fun remove(language: LanguageTag) {
            log += "own remove $language"
        }

        override suspend fun speak(text: String, voice: SystemVoice): SpeakResult {
            log += "own speak ${voice.id}"
            return SpeakResult.Done
        }

        override fun release() {
            log += "own release"
        }
    }

    private class Consent : EspeakConsent {
        override val given = MutableStateFlow(false)

        override suspend fun set(given: Boolean) {
            this.given.value = given
        }
    }

    private fun voice(locale: String, source: VoiceSource = VoiceSource.Google, offline: Boolean = true, installed: Boolean? = true) =
        SystemVoice("$source-$locale", LanguageTag(locale), offline, installed, source = source)

    private val google = App("google", SpeechEngine.Ready(listOf(voice("de-DE"))))
    private val own = Own()
    private val espeak = App("espeak", SpeechEngine.Ready(listOf("ka", "de", "af", "gl").map { voice(it).copy(id = "Espeak-$it") }))
    private val consent = Consent()
    private val all = AllVoices(google, own, espeak, consent)

    private fun engine() = runBlocking { all.engine.first() }

    private fun support(language: String) = spokenSupport(LanguageTag(language), engine())

    @Test
    fun `each language gets the best source there is`() {
        assertEquals(SpokenSupport.Ready, support("de"))
        assertEquals(SpokenSupport.NeedsDownload, support("af"))
        assertEquals(SpokenSupport.AllowEspeak, support("ka"))
        // Not one of the languages it is suggested for.
        assertEquals(SpokenSupport.Unavailable, support("gl"))
        consent.given.value = true
        assertEquals(SpokenSupport.Ready, support("ka"))
        assertEquals(SpokenSupport.Unavailable, support("gl"))
        assertEquals(listOf("Google-de-DE", "Own-af-ZA", "Espeak-ka"), engine().voices.map { it.id })
    }

    @Test
    fun `a problem with one source does not touch the others`() {
        own.voices.value = own.voices.value.map { it.copy(installed = true) }
        consent.given.value = true
        for (broken in listOf(SpeechEngine.Missing, SpeechEngine.Failed, SpeechEngine.Checking)) {
            google.engine.value = broken
            assertEquals(SpokenSupport.Ready, support("af"))
            assertEquals(SpokenSupport.Ready, support("ka"))
            assertEquals(spokenSupport(LanguageTag("de"), broken), support("de"))
        }
    }

    @Test
    fun `eSpeak NG goes from missing to ready in clear steps`() {
        espeak.engine.value = SpeechEngine.Missing
        assertEquals(SpokenSupport.GetEspeak, support("ka"))
        consent.given.value = true
        assertEquals(SpokenSupport.GetEspeak, support("ka"))
        espeak.engine.value = SpeechEngine.Checking
        assertEquals(SpokenSupport.Checking, support("ka"))
        espeak.engine.value = SpeechEngine.Failed
        assertEquals(SpokenSupport.OpenEspeak, support("ka"))
    }

    @Test
    fun `once Google speaks a language offline, its voice is used`() {
        google.engine.value = SpeechEngine.Ready(listOf(voice("af-ZA", offline = false)))
        assertEquals(SpokenSupport.NeedsDownloadOrOnline, support("af"))
        google.engine.value = SpeechEngine.Ready(listOf(voice("af-ZA"), voice("ka-GE", installed = false)))
        consent.given.value = true
        assertEquals(SpokenSupport.Ready, support("af"))
        assertEquals(SpokenSupport.NeedsDownload, support("ka"))
        assertTrue(engine().voices.all { it.source == VoiceSource.Google })
    }

    @Test
    fun `each voice is spoken and fetched by its own source`() = runBlocking {
        val georgian = voice("ka", VoiceSource.Espeak)
        assertEquals(SpeakResult.Failed, all.speak("text", georgian, onlineAllowed = true))
        assertTrue(log.isEmpty())
        consent.given.value = true
        all.speak("text", georgian, onlineAllowed = true)
        all.speak("text", voice("de-DE"), onlineAllowed = true)
        val afrikaans = own.voices.value.single()
        all.speak("text", afrikaans)
        all.requestDownload(afrikaans, allowMetered = true)
        all.requestDownload(voice("de-DE"))
        all.cancelDownload(afrikaans)
        all.cancelDownload(voice("de-DE"))
        all.disconnect()
        assertEquals(
            listOf(
                "espeak speak Espeak-ka false", "google speak Google-de-DE true", "own speak Own-af-ZA", "own download Own-af-ZA true",
                "google download Google-de-DE", "own cancel Own-af-ZA", "google disconnect", "espeak disconnect", "own release"
            ),
            log
        )
    }

    @Test
    fun `removing a language removes its voice too`() = runBlocking {
        val packs = object : LanguageModelRepository {
            override fun models() = flowOf(emptyList<LanguageModelInfo>())

            override suspend fun download(language: LanguageTag, allowMetered: Boolean) = Unit

            override suspend fun delete(language: LanguageTag) {
                log += "text remove $language"
            }
        }
        PacksWithVoices(packs, own).delete(LanguageTag("af"))
        assertEquals(listOf("text remove af", "own remove af"), log)
    }
}
