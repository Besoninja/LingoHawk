package app.unilingo.core.model

import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanguageTagTest {
    @Test
    fun `base language ignores region and case`() {
        assertEquals("zh", LanguageTag("zh-TW").base)
        assertTrue(LanguageTag("EN-gb").sameLanguageAs(LanguageTag.English))
        assertFalse(LanguageTag.Thai.sameLanguageAs(LanguageTag.English))
    }

    @Test
    fun `display names are localised`() {
        assertEquals("Thai", LanguageTag.Thai.displayName(Locale.ENGLISH))
        assertEquals("ไทย", LanguageTag.Thai.nativeName())
    }

    @Test
    fun `blank tags are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { LanguageTag(" ") }
    }
}
