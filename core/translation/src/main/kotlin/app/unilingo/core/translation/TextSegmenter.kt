package app.unilingo.core.translation

/**
 * Splits a message into parts that must be kept verbatim (links, e-mail addresses, @mentions, code
 * spans, emoji) and text runs that may be translated, so that translation can never corrupt or drop
 * them. Line breaks always separate runs, which preserves the message's layout. Numbers and
 * punctuation stay inside runs because the sentence needs them for context.
 */
object TextSegmenter {
    sealed interface Part {
        val text: String

        /** Kept exactly as written. */
        data class Protected(override val text: String) : Part

        /** Whitespace, punctuation or numbers only: kept as written. */
        data class Neutral(override val text: String) : Part

        /** Contains letters: translated, with its surrounding whitespace preserved. */
        data class Translatable(val leading: String, val core: String, val trailing: String) : Part {
            override val text: String get() = leading + core + trailing
        }
    }

    // Order matters: code spans first, then URLs and e-mail addresses before @mentions.
    private val protectedPattern = Regex(
        listOf(
            "```[\\s\\S]*?```",
            "`[^`\\n]+`",
            "(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+",
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+",
            "@[A-Za-z0-9._=/-]+(?::[A-Za-z0-9.-]+(?::[0-9]+)?)?"
        ).joinToString("|")
    )

    /** Trailing characters that end a sentence rather than a link. */
    private const val URL_TRAILING = ".,!?;:)]}'\""

    fun split(text: String): List<Part> {
        val parts = mutableListOf<Part>()
        var index = 0
        for (match in protectedPattern.findAll(text)) {
            var token = match.value
            if (!token.startsWith("`") && !token.startsWith("@") && !token.contains('@')) {
                token = token.trimEnd { it in URL_TRAILING }
            }
            val start = match.range.first
            if (start < index) continue
            addText(text.substring(index, start), parts)
            parts += Part.Protected(token)
            index = start + token.length
        }
        addText(text.substring(index), parts)
        return merge(parts)
    }

    /** Number of letters in the translatable parts (emoji, links and mentions do not count). */
    fun letterCount(parts: List<Part>): Int =
        parts.filterIsInstance<Part.Translatable>().sumOf { p -> p.core.codePoints().filter(Character::isLetter).count().toInt() }

    /** The translatable text only, for language identification. */
    fun linguisticText(parts: List<Part>): String =
        parts.filterIsInstance<Part.Translatable>().joinToString(" ") { it.core }

    /** Re-assembles the message, translating each translatable run with [translate]. */
    suspend fun rebuild(parts: List<Part>, translate: suspend (String) -> String): String = buildString {
        for (part in parts) {
            when (part) {
                is Part.Translatable -> append(part.leading).append(translate(part.core).trim()).append(part.trailing)
                else -> append(part.text)
            }
        }
    }

    // Splits free text at line breaks and emoji, classifying each piece.
    private fun addText(text: String, out: MutableList<Part>) {
        if (text.isEmpty()) return
        val run = StringBuilder()
        fun flushRun() {
            if (run.isNotEmpty()) {
                out += classify(run.toString())
                run.setLength(0)
            }
        }
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val len = Character.charCount(cp)
            when {
                cp == '\n'.code || cp == '\r'.code -> {
                    flushRun()
                    out += Part.Neutral(text.substring(i, i + len))
                }
                isEmojiCodePoint(cp) -> {
                    flushRun()
                    out += Part.Protected(text.substring(i, i + len))
                }
                else -> run.append(text, i, i + len)
            }
            i += len
        }
        flushRun()
    }

    private fun classify(run: String): Part {
        if (run.codePoints().noneMatch(Character::isLetter)) return Part.Neutral(run)
        val core = run.trim()
        val leading = run.substring(0, run.indexOf(core))
        val trailing = run.substring(leading.length + core.length)
        return Part.Translatable(leading, core, trailing)
    }

    // Joins adjacent protected/neutral parts so emoji sequences (ZWJ, skin tones, flags) stay whole.
    private fun merge(parts: List<Part>): List<Part> {
        val out = mutableListOf<Part>()
        for (p in parts) {
            val last = out.lastOrNull()
            out += when {
                last is Part.Protected && p is Part.Protected && isEmojiOnly(last.text) && isEmojiOnly(p.text) -> {
                    out.removeAt(out.lastIndex)
                    Part.Protected(last.text + p.text)
                }
                last is Part.Neutral && p is Part.Neutral -> {
                    out.removeAt(out.lastIndex)
                    Part.Neutral(last.text + p.text)
                }
                else -> p
            }
        }
        return out
    }

    private fun isEmojiOnly(s: String) = s.codePoints().allMatch(::isEmojiCodePoint)

    /** Emoji, pictographs, flags and the joiners/modifiers that build emoji sequences. */
    internal fun isEmojiCodePoint(cp: Int): Boolean =
        cp in 0x1F000..0x1FAFF ||
            // pictographs, emoticons, transport, flags (regional indicators), skin tones
            cp in 0x2600..0x27BF ||
            // misc symbols, dingbats
            cp in 0x2B00..0x2BFF ||
            // arrows, stars
            cp in 0x2300..0x23FF ||
            // technical (watch, hourglass)
            cp == 0x200D ||
            // zero-width joiner
            cp == 0xFE0F ||
            cp == 0xFE0E ||
            // variation selectors
            cp == 0x20E3 ||
            // keycap
            cp in 0xE0020..0xE007F ||
            // tag characters (subdivision flags)
            cp == 0x00A9 ||
            cp == 0x00AE ||
            cp == 0x2122 ||
            cp == 0x3030 ||
            cp == 0x303D
}
