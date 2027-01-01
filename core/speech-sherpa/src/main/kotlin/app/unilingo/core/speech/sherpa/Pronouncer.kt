package app.unilingo.core.speech.sherpa

/** Turns a sentence into the sounds a voice was trained on. Free of Android, so it can be tested on its own. */
internal class Pronouncer(private val find: (String) -> String?, private val letters: LetterSounds) {
    /** [marks] are the punctuation marks the voice knows; any other becomes a full stop or a comma. */
    fun sounds(sentence: String, marks: String): String {
        val out = StringBuilder()
        TOKEN.findAll(sentence).forEach { match ->
            val token = match.value
            if (token[0].isLetter() || token.length > 1) {
                val sounds = word(token.lowercase().replace('’', '\''))
                if (sounds.isNotEmpty()) {
                    if (out.isNotEmpty()) out.append(' ')
                    out.append(sounds)
                }
            } else if (out.isNotEmpty() && out.last() !in PAUSES) {
                out.append(mark(token[0], marks))
            }
        }
        return out.toString()
    }

    private fun mark(c: Char, marks: String): Char {
        val latin = when (c) {
            '؟' -> '?'
            '،' -> ','
            '؛' -> ';'
            '…' -> '.'
            else -> c
        }
        return if (latin in marks) {
            latin
        } else if (latin in ".!?") {
            '.'
        } else {
            ','
        }
    }

    private fun word(word: String): String = find(word) ?: inParts(word) ?: letters.read(word)

    /** Hyphens, and words written together, which Afrikaans and Persian do freely. */
    private fun inParts(word: String): String? {
        val pieces = word.split('-', '\u200c', '\'').filter { it.isNotEmpty() }
        if (pieces.size > 1) return pieces.joinToString("") { word(it) }
        return compound(word, MAX_PARTS)
    }

    private fun compound(word: String, parts: Int): String? {
        for (i in word.length - MIN_PART downTo MIN_PART) {
            val first = find(word.substring(0, i)) ?: continue
            val rest = word.substring(i)
            val second = find(rest) ?: if (parts > 2) compound(rest, parts - 1) else null
            if (second != null) return first + second.replace(STRESS, WEAK_STRESS)
        }
        return null
    }

    private companion object {
        const val MAX_PARTS = 4
        const val MIN_PART = 3
        const val PAUSES = ".,;:!?"
        const val STRESS = 'ˈ'
        const val WEAK_STRESS = 'ˌ'

        /** A word, or one punctuation mark. The Afrikaans article is written 'n. */
        val TOKEN = Regex("['’]n\\b|[\\p{L}\\p{M}]+(?:['’\\u200c-][\\p{L}\\p{M}]+)*|[.,;:!?؟،؛…]")
    }
}

/**
 * Reads a word that is not in the list, mostly a name, letter by letter with [table]; the longest match wins.
 * Less exact than the list, but better than leaving the word out.
 */
internal class LetterSounds(
    table: Map<String, String>,
    private val vowels: String,
    private val between: String = "",
    private val first: Map<Char, String> = emptyMap()
) {
    private val table = table.toList().groupBy({ it.first.length }, { it }).toSortedMap(reverseOrder()).mapValues { (_, v) -> v.toMap() }

    fun read(word: String): String {
        val out = StringBuilder()
        var i = 0
        var stressed = false
        var afterConsonant = false
        while (i < word.length) {
            val (length, sound) = match(word, i)
            i += length
            if (sound.isEmpty()) continue
            val vowel = sound[0] in vowels
            if (!vowel && afterConsonant && i < word.length) out.append(between)
            if (vowel && !stressed) {
                out.append('ˈ')
                stressed = true
            }
            out.append(sound)
            afterConsonant = !vowel
        }
        return out.toString()
    }

    private fun match(word: String, at: Int): Pair<Int, String> {
        if (at == 0) first[word[0]]?.let { return 1 to it }
        for ((length, entries) in table) {
            if (at + length <= word.length) entries[word.substring(at, at + length)]?.let { return length to it }
        }
        return 1 to ""
    }

    companion object {
        val AFRIKAANS = LetterSounds(
            mapOf(
                "aai" to "ɑːɪ", "ooi" to "ʊɪ", "oei" to "uɪ", "eeu" to "iu", "sch" to "sk", "aa" to "ɑː", "ee" to "iə", "oo" to "ʊə", "uu" to "y",
                "ie" to "i", "oe" to "u", "eu" to "øə", "ui" to "øy", "ei" to "ɛɪ", "ou" to "əʊ", "ai" to "ɐɪ", "ng" to "ŋ", "nk" to "ŋk", "ch" to "x",
                "sj" to "ʃ", "tj" to "k", "gh" to "ɡ", "ph" to "f", "th" to "t", "ck" to "k", "ss" to "s", "ll" to "l", "nn" to "n", "mm" to "m",
                "tt" to "t", "rr" to "r", "pp" to "p", "kk" to "k", "bb" to "b", "dd" to "d", "ff" to "f", "gg" to "x", "a" to "ɐ", "e" to "ɛ",
                "i" to "ə", "o" to "ɔ", "u" to "œ", "y" to "ɛɪ", "b" to "b", "c" to "k", "d" to "d", "f" to "f", "g" to "x", "h" to "h", "j" to "j",
                "k" to "k", "l" to "l", "m" to "m", "n" to "n", "p" to "p", "q" to "k", "r" to "r", "s" to "s", "t" to "t", "v" to "f", "w" to "v",
                "x" to "ks", "z" to "z", "ê" to "æː", "ë" to "ə", "é" to "iə", "è" to "ɛ", "ô" to "ɔː", "ö" to "ɔ", "ó" to "ɔ", "û" to "œː", "ü" to "y",
                "ú" to "u", "î" to "əː", "ï" to "i", "í" to "i", "á" to "ɑː", "à" to "ɐ", "ä" to "ɐ", "ç" to "s", "ñ" to "n"
            ),
            vowels = "ɑɐʊuiøɛəɔœyæ"
        )

        /** Persian leaves out short vowels, so one is put between consonants. */
        val PERSIAN = LetterSounds(
            mapOf(
                "ا" to "ɑ", "آ" to "ɑ", "أ" to "a", "ب" to "b", "پ" to "p", "ت" to "t", "ث" to "s", "ج" to "dʒ", "چ" to "tʃ", "ح" to "h", "خ" to "x",
                "د" to "d", "ذ" to "z", "ر" to "r", "ز" to "z", "ژ" to "ʒ", "س" to "s", "ش" to "ʃ", "ص" to "s", "ض" to "z", "ط" to "t", "ظ" to "z",
                "ف" to "f", "ق" to "q", "ک" to "k", "ك" to "k", "گ" to "ɡ", "ل" to "l", "م" to "m", "ن" to "n", "و" to "u", "ه" to "h", "ة" to "e",
                "ی" to "i", "ي" to "i", "ئ" to "j", "غ" to "q", "\u064e" to "a", "\u064f" to "o", "\u0650" to "e"
            ),
            vowels = "ɑaiueo",
            between = "e",
            first = mapOf('و' to "v", 'ی' to "j", 'ا' to "a", 'ع' to "a")
        )
    }
}
