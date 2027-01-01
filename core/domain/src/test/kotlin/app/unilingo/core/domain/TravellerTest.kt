package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TravellerTest {
    private val supported = listOf("en", "he", "id", "no", "tl", "zh").map(::LanguageTag)

    private fun match(locale: String) = supportedLanguageFor(LanguageTag(locale), supported)?.value

    @Test
    fun `phone locales map to supported languages`() {
        assertEquals("en", match("en-AU"))
        assertEquals("he", match("iw-IL"))
        assertEquals("id", match("in-ID"))
        assertEquals("no", match("nb-NO"))
        assertEquals("tl", match("fil-PH"))
        assertEquals("zh", match("zh-Hant-TW"))
        assertNull(match("eu-ES"))
    }

    private fun voice(locale: String, offline: Boolean = true, installed: Boolean? = true, quality: Int = 0) =
        SystemVoice("$locale-$offline-$installed-$quality", LanguageTag(locale), offline, installed, quality)

    @Test
    fun `the voice follows the phone's region, then the language's home, never the network`() {
        val voices = listOf(
            voice("en-US"),
            voice("en-GB"),
            voice("en-AU"),
            voice("pt-BR"),
            voice("pt-PT"),
            voice("de-DE"),
            voice("de-DE", quality = 9, offline = false),
            voice("de-DE", quality = 9, installed = false)
        )
        fun best(language: String, phone: String) = bestVoice(LanguageTag(language), LanguageTag(phone), voices)?.locale?.value
        assertEquals("en-AU", best("en", "en-AU"))
        assertEquals("en-GB", best("en", "de-DE"))
        assertEquals("pt-PT", best("pt", "en-AU"))
        assertEquals(0, bestVoice(LanguageTag("de"), LanguageTag("en-AU"), voices)!!.quality)
        assertNull(best("fr", "fr-FR"))
    }

    @Test
    fun `a picked voice is used while it is on the phone`() {
        val el = LanguageTag("el")
        val phone = LanguageTag("en-AU")
        val good = voice("el-GR", quality = 9)
        val picked = voice("el-GR", quality = 1)
        assertEquals(good, bestVoice(el, phone, listOf(good, picked)))
        assertEquals(picked, bestVoice(el, phone, listOf(good, picked), picked.id))
        // A picked voice that has been removed from the phone does not silence the app.
        assertEquals(good, bestVoice(el, phone, listOf(good, picked.copy(installed = false)), picked.id))
    }

    @Test
    fun `a download needs room to unpack plus a margin`() {
        assertTrue(DownloadPlan(emptyList(), 45_000_000, 190_000_000).fits)
        assertFalse(DownloadPlan(emptyList(), 45_000_000, 189_999_999).fits)
    }
}
