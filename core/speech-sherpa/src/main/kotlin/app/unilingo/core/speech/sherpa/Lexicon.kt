package app.unilingo.core.speech.sherpa

/**
 * Words and how they sound, one `word<TAB>sounds` per line, sorted by bytes. Searched in place: as a map, the
 * list would take ten times the memory.
 */
internal class Lexicon(private val data: ByteArray) {
    fun find(word: String): String? {
        val wanted = word.toByteArray()
        var low = 0
        var high = data.size
        while (low < high) {
            val start = lineStart((low + high) / 2, low)
            val order = compare(start, wanted)
            if (order == 0) {
                val from = start + wanted.size + 1
                return String(data, from, lineEnd(from) - from)
            }
            if (order < 0) low = lineEnd(start) + 1 else high = start
        }
        return null
    }

    private fun lineStart(position: Int, low: Int): Int {
        var i = position
        while (i > low && data[i - 1] != NEW_LINE) i--
        return i
    }

    private fun lineEnd(position: Int): Int {
        var i = position
        while (i < data.size && data[i] != NEW_LINE) i++
        return i
    }

    /** The order of the word at [start] against [wanted]. Its end, the tab, sorts before every letter. */
    private fun compare(start: Int, wanted: ByteArray): Int {
        for (i in wanted.indices) {
            val difference = (data[start + i].toInt() and 0xff) - (wanted[i].toInt() and 0xff)
            if (difference != 0) return difference
        }
        return if (data[start + wanted.size] == TAB) 0 else 1
    }

    private companion object {
        const val NEW_LINE = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
    }
}
