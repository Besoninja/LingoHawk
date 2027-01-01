package app.unilingo.core.speech.sherpa

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PronouncerTest {
    private fun list(name: String) = Lexicon(File("src/main/assets/pronunciation/$name.txt").readBytes())

    private val afrikaans = list("af")
    private val persian = list("fa")
    private val af = Pronouncer(afrikaans::find, LetterSounds.AFRIKAANS)
    private val fa = Pronouncer(persian::find, LetterSounds.PERSIAN)

    @Test
    fun `every word in the lists can be found, and nothing else`() {
        for ((name, lexicon) in listOf("af" to afrikaans, "fa" to persian)) {
            val lines = File("src/main/assets/pronunciation/$name.txt").readLines()
            assertTrue(lines.size > 80_000)
            (lines.take(5) + lines.takeLast(5) + lines.filterIndexed { i, _ -> i % 97 == 0 }).forEach {
                val (word, sounds) = it.split('\t')
                assertEquals(word, sounds, lexicon.find(word))
            }
        }
        listOf("", "zzzzzz", "hospitaa", "hospitaalx", "!", "ÿÿ").forEach { assertNull(it, afrikaans.find(it)) }
    }

    @Test
    fun `a sentence becomes sounds with its pauses`() {
        assertEquals("xˈuɪə mˈɔːrə. kɐn jɛɪ mɛɪ ˌɐsəblˈif hˈælp.", af.sounds("Goeie môre. Kan jy my asseblief help?", ".,"))
        assertEquals("kɐn jɛɪ?", af.sounds("Kan jy?!", ".,?"))
        assertEquals("ə", af.sounds("’n", ".,").filter { it.isLetter() })
        assertTrue(fa.sounds("کجا هستید؟", ".,?").endsWith("?"))
    }

    @Test
    fun `no word is left out, even an unknown name`() {
        for (name in listOf("Xhanti", "Tokyo", "Woolworths", "Bjørn", "Ndlovu")) assertTrue(name, af.sounds(name, ".,").length >= 3)
        for (name in listOf("تاتوئبا", "ژبژبژ")) assertTrue(name, fa.sounds(name, ".,").length >= 3)
    }

    @Test
    fun `words written together are read from their parts`() {
        val parts = mapOf("hospitaal" to "hˈA", "bed" to "bˈE", "kamer" to "kˈA")
        val p = Pronouncer(parts::get, LetterSounds.AFRIKAANS)
        assertEquals("hˈAbˌE", p.sounds("hospitaalbed", ".,"))
        assertEquals("hˈAbˌEkˌA", p.sounds("hospitaalbedkamer", ".,"))
        assertEquals("hˈAbˈE", p.sounds("hospitaal-bed", ".,"))
        assertNotNull(persian.find("کتاب"))
    }

    @Test
    fun `the sounds are ones the voice was trained on`() {
        // From the tokens.txt of the two voices.
        val known = mapOf(
            "af" to ",.ˈˌ-abcdefhijklmnoprstuvwxyzæðõøŋœɐɑɒɔəɛɜɡɪɬɹʁʃʊʌʒʔːθẽ ".toSet() + '\u0303',
            "fa" to File("src/main/assets/pronunciation/fa-tokens.txt").readLines().map { it[0] }.toSet()
        )
        for ((name, symbols) in known) {
            val strange = File("src/main/assets/pronunciation/$name.txt").readLines().flatMap {
                it.substringAfter('\t').toSet()
            }.groupingBy { it }.eachCount().filterKeys {
                it !in
                    symbols
            }
            assertTrue("$name $strange", strange.values.sum() < 300)
        }
    }
}
