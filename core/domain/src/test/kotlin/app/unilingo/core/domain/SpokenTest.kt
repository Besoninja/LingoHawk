package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SpokenTest {
    private val af = LanguageTag("af")
    private val phone = LanguageTag("en-AU")

    private fun voice(id: String, offline: Boolean = true, installed: Boolean? = true, locale: String = "af-ZA", quality: Int = 0) =
        SystemVoice(id, LanguageTag(locale), offline, installed, quality)

    private val installed = voice("installed")
    private val missing = voice("missing", installed = false)
    private val online = voice("online", offline = false)
    private val unclear = voice("unclear", installed = null)

    private fun support(vararg voices: SystemVoice, language: LanguageTag = af) = spokenSupport(language, SpeechEngine.Ready(voices.toList()))

    @Test
    fun `every mix of voices has its own answer`() {
        assertEquals(SpokenSupport.Ready, support(installed))
        assertEquals(SpokenSupport.Ready, support(installed, missing, online))
        assertEquals(SpokenSupport.NeedsDownload, support(missing))
        assertEquals(SpokenSupport.NeedsDownloadOrOnline, support(missing, online))
        assertEquals(SpokenSupport.OnlineOnly, support(online))
        assertEquals(SpokenSupport.Unavailable, support(voice("german", locale = "de-DE")))
    }

    @Test
    fun `an engine that has not answered says nothing about the language`() {
        assertEquals(SpokenSupport.Checking, spokenSupport(af, SpeechEngine.Checking))
        assertEquals(SpokenSupport.Unknown, spokenSupport(af, SpeechEngine.Failed))
        assertEquals(SpokenSupport.NeedsApp, spokenSupport(af, SpeechEngine.Missing))
    }

    @Test
    fun `missing details do not count as installed, and do not send anyone online`() {
        assertEquals(SpokenSupport.Unknown, support(unclear))
        assertEquals(SpokenSupport.Unknown, support(unclear, online))
        assertEquals(SpokenSupport.NeedsDownload, support(unclear, missing))
        assertEquals(SpokenSupport.Ready, support(unclear, installed))
        assertNull(bestVoice(af, phone, listOf(unclear)))
        assertNull(voiceToDownload(af, phone, listOf(unclear)))
    }

    @Test
    fun `each purpose gets only its own kind of voice`() {
        val all = listOf(online.copy(quality = 9), missing.copy(quality = 5), installed)
        assertEquals(installed, bestVoice(af, phone, all))
        // Even a picked voice is not used if it needs the network.
        assertEquals(installed, bestVoice(af, phone, all, chosen = "online"))
        assertEquals("missing", voiceToDownload(af, phone, all)?.id)
        assertEquals("online", onlineVoice(af, phone, all)?.id)
        assertNull(onlineVoice(af, phone, listOf(installed, missing)))
    }

    @Test
    fun `an exact locale wins, then another region of the same language, never another language`() {
        val brazil = voice("br", locale = "pt-BR", quality = 9)
        val portugal = voice("pt", locale = "pt-PT")
        val spanish = voice("es", locale = "es-ES", quality = 9)
        val all = listOf(spanish, brazil, portugal)
        assertEquals("br", bestVoice(LanguageTag("pt-BR"), LanguageTag("pt-PT"), all)?.id)
        assertEquals("pt", bestVoice(LanguageTag("pt"), phone, all)?.id)
        assertEquals("br", bestVoice(LanguageTag("pt"), phone, listOf(spanish, brazil))?.id)
        assertNull(bestVoice(LanguageTag("gl"), phone, all))
        assertEquals(SpokenSupport.Unavailable, support(spanish, brazil, language = LanguageTag("gl")))
    }
}
