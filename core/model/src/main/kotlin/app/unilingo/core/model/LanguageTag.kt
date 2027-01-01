package app.unilingo.core.model

import java.util.Locale

/**
 * A BCP-47 language tag such as `en`, `th` or `zh-TW`. Only the language (and script/region where
 * the translation provider distinguishes them) is significant for translation decisions.
 */
@JvmInline
value class LanguageTag(val value: String) {
    init {
        require(value.isNotBlank()) { "Language tag must not be blank" }
    }

    /** Primary language subtag, lower-cased (`zh-TW` -> `zh`). */
    val base: String get() = value.substringBefore('-').lowercase(Locale.ROOT)

    /** Two tags refer to the same language for the purpose of skipping translation. */
    fun sameLanguageAs(other: LanguageTag): Boolean = base == other.base

    /** Language name in [displayLocale], e.g. "Thai" or "ไทย". */
    fun displayName(displayLocale: Locale = Locale.getDefault()): String {
        val locale = Locale.forLanguageTag(value)
        val name = locale.getDisplayName(displayLocale)
        return if (name.isBlank() || name == value) value else name.replaceFirstChar { it.titlecase(displayLocale) }
    }

    /** Language name in the language itself, e.g. "ไทย" for Thai. */
    fun nativeName(): String = displayName(Locale.forLanguageTag(value))

    override fun toString(): String = value

    companion object {
        val English = LanguageTag("en")
        val Thai = LanguageTag("th")
    }
}
