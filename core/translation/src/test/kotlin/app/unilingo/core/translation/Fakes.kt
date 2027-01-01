package app.unilingo.core.translation

import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

val EN = LanguageTag("en")
val TH = LanguageTag("th")
val JA = LanguageTag("ja")
val FR = LanguageTag("fr")

/** Detects Thai script, kana/kanji, and treats other letters as English with fixed confidence. */
class FakeIdentifier(var confidence: Float = 0.95f) : LanguageIdentifier {
    val calls = mutableListOf<String>()

    override suspend fun identify(text: String): List<LanguageGuess> {
        calls += text
        val language = when {
            text.any { it in '฀'..'๿' } -> TH
            text.any { it in '぀'..'ヿ' || it in '一'..'鿿' } -> JA
            text.isBlank() -> return emptyList()
            else -> EN
        }
        return listOf(LanguageGuess(language, confidence))
    }
}

/** "Translates" by tagging the text, so tests can see exactly what was translated and how. */
class FakeTranslator(override val modelVersion: String = "v1") : TextTranslator {
    override val provider = "fake"
    val calls = mutableListOf<Triple<String, LanguageTag, LanguageTag>>()
    var failWith: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    override fun supportedLanguages() = listOf(EN, TH, JA)

    override suspend fun translate(text: String, source: LanguageTag, target: LanguageTag): String {
        gate?.await()
        failWith?.let { throw it }
        calls += Triple(text, source, target)
        return "[$source>$target]$text"
    }
}

class FakeModelStore(initial: Set<LanguageTag> = setOf(EN, TH)) : ModelStore {
    val installedSet = MutableStateFlow(initial)
    val downloads = mutableListOf<Pair<LanguageTag, Boolean>>()
    var failDownload: Exception? = null
    var downloadGate: CompletableDeferred<Unit>? = null

    override suspend fun installed() = installedSet.value

    override fun requiredFor(source: LanguageTag, target: LanguageTag) = setOf(source, target)

    override suspend fun download(language: LanguageTag, wifiOnly: Boolean) {
        downloads += language to wifiOnly
        downloadGate?.await()
        failDownload?.let { throw it }
        installedSet.update { it + language }
    }

    override suspend fun delete(language: LanguageTag) = installedSet.update { it - language }

    override fun approximateSizeBytes(language: LanguageTag): Long = 30_000_000
}
