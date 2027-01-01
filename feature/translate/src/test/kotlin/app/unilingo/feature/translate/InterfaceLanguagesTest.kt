package app.unilingo.feature.translate

import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Every language that can be translated must also be an interface language, found from a phone's real locale. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35])
class InterfaceLanguagesTest {
    private fun context(tag: String): Context {
        val base = RuntimeEnvironment.getApplication()
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })
    }

    @Test
    fun everyPhoneLanguageIsFoundAndFillsInItsPlaceholders() {
        val phones = (
            "af-ZA ar-EG be-BY bg-BG bn-BD ca-ES cs-CZ cy-GB da-DK de-DE el-GR eo es-MX et-EE fa-IR fi-FI fr-CA ga-IE gl-ES gu-IN he-IL hi-IN hr-HR " +
                "ht-HT hu-HU id-ID is-IS it-IT ja-JP ka-GE kn-IN ko-KR lt-LT lv-LV mk-MK mr-IN ms-MY mt-MT nl-NL nb-NO nn-NO pl-PL pt-BR pt-PT ro-RO " +
                "ru-RU sk-SK sl-SI sq-AL sv-SE sw-KE ta-IN te-IN th-TH fil-PH tr-TR uk-UA ur-PK vi-VN zh-CN zh-TW zh-HK"
            ).split(" ")
        val english = context("en-AU")
        for (tag in phones) {
            val c = context(tag)
            assertNotEquals("$tag is in English", "Swap languages", c.getString(R.string.translate_swap))
            val size = c.getString(R.string.download_size, "FIRST", "SECOND")
            assertTrue("$tag: $size", "FIRST" in size && "SECOND" in size)
            val aboutVoices = listOf(
                R.string.spoken_download, R.string.spoken_download_help, R.string.spoken_download_offline, R.string.spoken_either,
                R.string.spoken_either_offline, R.string.spoken_online_only, R.string.spoken_online_only_offline, R.string.spoken_unavailable,
                R.string.spoken_unknown, R.string.spoken_downloading, R.string.spoken_download_failed
            )
            for (id in aboutVoices) assertTrue("$tag: ${c.getString(id, "NAME")}", "NAME" in c.getString(id, "NAME"))
            assertNotEquals(tag, english.getString(R.string.spoken_consent), c.getString(R.string.spoken_consent))
            assertTrue(tag, "%" in c.getString(R.string.voice_pack_progress, 42) || "\u066a" in c.getString(R.string.voice_pack_progress, 42))
            assertTrue(tag, "Hugging Face" in c.getString(R.string.voice_privacy))
        }
    }

    @Test
    fun chineseUsesTheRightCharactersAndOtherLanguagesStayEnglish() {
        assertEquals("\u6e05\u9664\u6587\u5b57", context("zh-CN").getString(R.string.translate_clear))
        assertTrue("\u8a9e\u8a00" in context("zh-TW").getString(R.string.setup_choose))
        assertEquals("Swap languages", context("mn-MN").getString(R.string.translate_swap))
    }
}
