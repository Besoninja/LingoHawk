package app.unilingo.core.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTextTest {
    private val text = SpokenText(mapOf('€' to "euro", '%' to "persent")) { n -> "<" + (if (n % 1 == 0.0) n.toLong().toString() else n.toString()) + ">" }

    @Test
    fun `figures and symbols are never dropped`() {
        assertEquals("Dit kos <12.5> euro .", text.withWords("Dit kos €12,50."))
        assertEquals("<12.5> euro", text.withWords("12.50 €"))
        assertEquals("<20> persent", text.withWords("20%"))
        assertEquals("<50> rand", text.withWords("R50"))
        assertEquals("<1500>", text.withWords("1 500".replace(" ", ".")))
        assertEquals("<1250000>", text.withWords("1,250,000"))
        assertEquals("<10> <30>", text.withWords("10:30"))
        assertEquals("<24> <12> <2027>", text.withWords("24.12.2027"))
        assertEquals("<0> <8> <2> <5>", text.withWords("0825"))
        assertEquals("<15>", text.withWords("۱۵"))
    }

    @Test
    fun `text is spoken sentence by sentence`() {
        assertEquals(listOf("Een.", "Twee?", "Drie"), text.sentences("Een. Twee?\nDrie"))
        assertEquals(emptyList<String>(), text.sentences(" ... "))
        val long = "woord, ".repeat(100)
        val parts = text.sentences(long)
        assertTrue(parts.all { it.length <= 221 })
        assertEquals(100, parts.sumOf { p -> Regex("woord").findAll(p).count() })
        assertEquals(1000, text.sentences("a".repeat(1000)).sumOf { it.length })
    }

    @Test
    fun `a quiet voice is made louder, silence is not`() {
        assertEquals(0.9f, louder(floatArrayOf(0.3f, -0.1f)).max(), 0.001f)
        assertEquals(0.4f, louder(floatArrayOf(0.1f)).max(), 0.001f)
        assertEquals(0f, louder(floatArrayOf(0f)).max(), 0f)
        assertEquals(0, louder(FloatArray(0)).size)
    }
}
