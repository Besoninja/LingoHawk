package app.unilingo.translator

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CountryLanguageTest {
    @Test
    fun countriesMapToTheirMostSpokenLanguage() {
        val expected = mapOf(
            "DE" to "de", "AT" to "de", "CH" to "de", "FR" to "fr", "ES" to "es", "IT" to "it", "PL" to "pl", "PT" to "pt", "NL" to "nl",
            "BE" to "nl", "GB" to "en", "IE" to "en", "DK" to "da", "SE" to "sv", "FI" to "fi", "CZ" to "cs", "GR" to "el", "HU" to "hu",
            "RO" to "ro", "HR" to "hr", "UA" to "uk", "TH" to "th", "AU" to "en"
        )
        val detector = AndroidCountryDetector(RuntimeEnvironment.getApplication())
        assertEquals(expected, expected.mapValues { detector.mainLanguage(it.key)?.value })
    }
}
