package app.unilingo.core.translation

import app.unilingo.core.domain.PhraseRepository
import app.unilingo.core.model.LanguageTag

/**
 * Translates text the user typed, between two languages they chose. Links, e-mail addresses and
 * emoji are kept as written ([TextSegmenter]). Nothing is stored.
 */
class PhraseTranslator(private val translator: TextTranslator, private val models: ModelStore) : PhraseRepository {
    override val languages: List<LanguageTag> get() = translator.supportedLanguages()

    override fun requiredFor(from: LanguageTag, to: LanguageTag): Set<LanguageTag> = models.requiredFor(from, to)

    override suspend fun translate(text: String, from: LanguageTag, to: LanguageTag): String =
        TextSegmenter.rebuild(TextSegmenter.split(text)) { run -> translator.translate(run, from, to) }
}
