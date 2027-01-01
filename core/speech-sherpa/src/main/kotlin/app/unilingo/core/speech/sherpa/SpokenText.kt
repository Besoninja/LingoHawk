package app.unilingo.core.speech.sherpa

/**
 * Prepares text for a voice: figures and symbols as words, because the voices skip what they do not know, and a
 * price must never be left out without a word. Free of Android; [spell] writes a number in words.
 */
internal class SpokenText(private val symbols: Map<Char, String>, private val spell: (Double) -> String) {
    fun sentences(text: String): List<String> = withWords(text)
        .split(SENTENCE_END)
        .flatMap(::shorter)
        .map { it.trim() }
        .filter { s -> s.any { it.isLetter() } }

    fun withWords(text: String): String {
        val digits = text.map { if (it.isDigit()) '0' + Character.digit(it, DECIMAL) else it }.joinToString("")
        // A currency is written before the number and said after it.
        val turned = AMOUNT.replace(digits) { "${it.groupValues[2]} ${if (it.groupValues[1] == "R") "rand" else it.groupValues[1]}" }
        val words = NUMBER.replace(turned) { " ${number(it.value)} " }
        return words.map { c -> symbols[c]?.let { " $it " } ?: c.toString() }.joinToString("").replace(SPACES, " ").trim()
    }

    private fun number(figures: String): String {
        val parts = figures.split(SEPARATORS)
        val single = { s: String -> s.map { spell((it - '0').toDouble()) }.joinToString(" ") }
        return when {
            // Times, dates and the like: each number by itself.
            ':' in figures || parts.size > 2 && parts.drop(1).any { it.length != THOUSAND } -> parts.joinToString(" ") { spell(it.toDouble()) }
            // Phone and booking numbers.
            parts.size == 1 && (figures.length > MAX_LENGTH || figures.length > 1 && figures[0] == '0') -> single(figures)
            parts.size == 1 -> spell(figures.toDouble())
            parts.drop(1).all { it.length == THOUSAND } && parts[0] != "0" -> spell(parts.joinToString("").toDouble())
            else -> spell("${parts[0]}.${parts[1]}".toDouble())
        }
    }

    /** A very long sentence is cut at commas, then at spaces: it would take too long before anything is heard. */
    private fun shorter(sentence: String): List<String> {
        if (sentence.length <= LONGEST) return listOf(sentence)
        val cut =
            sentence.lastIndexOfAny(charArrayOf(',', ';', ':', '،'), LONGEST).takeIf { it > 0 } ?: sentence.lastIndexOf(' ', LONGEST).takeIf { it > 0 }
                ?: (LONGEST - 1)
        return listOf(sentence.substring(0, cut + 1)) + shorter(sentence.substring(cut + 1))
    }

    private companion object {
        const val DECIMAL = 10
        const val THOUSAND = 3
        const val MAX_LENGTH = 7
        const val LONGEST = 220
        val SENTENCE_END = Regex("(?<=[.!?؟…])\\s+|\\n+")
        val SPACES = Regex("[ \\t]+")
        val SEPARATORS = Regex("[.,:٫٬]")
        val NUMBER = Regex("\\d+(?:[.,:٫٬]\\d+)*")
        val AMOUNT = Regex("([€$£₪¥]|\\bR(?=\\s?\\d))\\s?(\\d+(?:[.,]\\d+)*)")
    }
}
