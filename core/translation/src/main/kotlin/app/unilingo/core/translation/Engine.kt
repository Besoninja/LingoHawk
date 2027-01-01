package app.unilingo.core.translation

import app.unilingo.core.model.LanguageTag

/** One candidate language for a text, with the identifier's confidence in 0..1. */
data class LanguageGuess(val language: LanguageTag, val confidence: Float)

/** On-device language identification. Must not send text off the device. */
interface LanguageIdentifier {
    /** Candidates sorted by confidence, highest first. Empty when the language is undetermined. */
    suspend fun identify(text: String): List<LanguageGuess>
}

/** On-device machine translation. Must not send text off the device, and never falls back to a cloud service. */
interface TextTranslator {
    /** Stable provider name, part of the cache key (a provider change invalidates cached output). */
    val provider: String

    /** Version of the models in use, part of the cache key. */
    val modelVersion: String

    /** Languages this provider can translate between. */
    fun supportedLanguages(): List<LanguageTag>

    /** Translates [text]; requires the models for both languages to be installed. Throws on failure. */
    suspend fun translate(text: String, source: LanguageTag, target: LanguageTag): String
}

/** Installed translation models. */
interface ModelStore {
    /** Languages whose models are on the device. */
    suspend fun installed(): Set<LanguageTag>

    /** Languages whose models must be installed to translate from [source] to [target]. */
    fun requiredFor(source: LanguageTag, target: LanguageTag): Set<LanguageTag>

    /** Downloads the model for [language]; with [wifiOnly] it waits for an unmetered network. */
    suspend fun download(language: LanguageTag, wifiOnly: Boolean)

    suspend fun delete(language: LanguageTag)

    /** Approximate download size, if known. */
    fun approximateSizeBytes(language: LanguageTag): Long?
}
