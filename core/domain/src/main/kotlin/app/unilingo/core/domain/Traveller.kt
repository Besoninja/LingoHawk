package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.flow.Flow

/*
 * Ports and rules of the offline traveller translator (Version 1). No account, no server: text is
 * translated on the phone and never stored.
 */

/** On-device translation of text the user typed. */
interface PhraseRepository {
    /** Every language that can be translated. */
    val languages: List<LanguageTag>

    /** Languages that must be on the phone to translate between the two. */
    fun requiredFor(from: LanguageTag, to: LanguageTag): Set<LanguageTag>

    /** Throws if the languages are not on the phone or the engine fails. Never uses a cloud service. */
    suspend fun translate(text: String, from: LanguageTag, to: LanguageTag): String
}

/** The user's own language and the language of the place they are visiting. Null until set up. */
data class TripLanguages(val mine: LanguageTag, val destination: LanguageTag)

interface TripLanguagesRepository {
    val languages: Flow<TripLanguages?>

    suspend fun set(languages: TripLanguages)
}

enum class NetworkState { Offline, Metered, Unmetered }

interface DeviceStatus {
    val network: Flow<NetworkState>

    /** As [network], but offline until Android has confirmed that the connection really reaches the internet. */
    val internet: Flow<NetworkState>

    /** Free storage for this app, read now. */
    fun freeBytes(): Long
}

/** What a download needs, shown to the user before it starts. */
data class DownloadPlan(val languages: List<LanguageTag>, val bytes: Long, val freeBytes: Long) {
    /** Room for the packed and the unpacked files at the same time, plus a margin so the phone does not run full. */
    val requiredFreeBytes: Long get() = bytes * 2 + MARGIN_BYTES

    val fits: Boolean get() = freeBytes >= requiredFreeBytes

    companion object {
        const val MARGIN_BYTES = 100_000_000L
    }
}

/** The supported language for a phone locale such as `nb-NO` or `fil-PH`, or null. */
fun supportedLanguageFor(locale: LanguageTag, supported: List<LanguageTag>): LanguageTag? {
    val base = currentLanguageCode(locale.base)
    return supported.firstOrNull { it.base == base }
}

/** ML Kit's code for older Java codes and for languages it groups differently. */
internal fun currentLanguageCode(base: String) = when (base) {
    "iw" -> "he"
    "in" -> "id"
    "nb", "nn" -> "no"
    "fil" -> "tl"
    else -> base
}
