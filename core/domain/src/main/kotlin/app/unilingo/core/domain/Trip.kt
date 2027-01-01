package app.unilingo.core.domain

import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/*
 * Trip packs (Version 1, step 4): suggesting the language of the country the user is in, and removing
 * languages they no longer use.
 */

/** Which country the phone is in, as an ISO code such as `DE`. */
interface CountryDetector {
    /** From the mobile network. Needs no permission and sends nothing. Null without a signal. */
    fun networkCountry(): String?

    /**
     * From the approximate location, once. Only call this after the user asked for it and granted the
     * permission: finding the country sends a rounded position to the phone's location service (Google).
     */
    suspend fun locationCountry(): LocatedCountry

    /** The most spoken language of [country], or null if unknown. */
    fun mainLanguage(country: String): LanguageTag?
}

sealed interface LocatedCountry {
    data class Found(val country: String) : LocatedCountry

    /** Location is switched off on the phone. */
    data object SwitchedOff : LocatedCountry

    data object NotFound : LocatedCountry
}

/** The last country the user answered a suggestion for, so that it is asked once per arrival. */
interface ArrivalMemory {
    val answered: Flow<String?>

    suspend fun setAnswered(country: String)
}

interface LanguageUsageRepository {
    /** When a language was last used, to the day. Languages downloaded but never used are missing. */
    val lastUsed: Flow<Map<LanguageTag, Long>>

    val autoRemove: Flow<Boolean>

    /** Removed automatically, and not yet seen by the user. */
    val removed: Flow<List<LanguageTag>>

    suspend fun markUsed(languages: Set<LanguageTag>, now: Long)

    suspend fun forget(language: LanguageTag)

    suspend fun setAutoRemove(enabled: Boolean)

    suspend fun addRemoved(languages: List<LanguageTag>)

    suspend fun clearRemoved()
}

/**
 * Removes languages that were used and then left alone for [UNUSED_DAYS]. Never the user's current two
 * languages, and never one that was downloaded but not used yet: it may be waiting for a trip.
 */
class UnusedLanguageCleaner(
    private val packs: LanguageModelRepository,
    private val usage: LanguageUsageRepository,
    private val trip: TripLanguagesRepository
) {
    suspend fun run(now: Long): List<LanguageTag> {
        val current = trip.languages.first() ?: return emptyList()
        if (!usage.autoRemove.first()) return emptyList()
        val lastUsed = usage.lastUsed.first()
        val limit = now - TimeUnit.DAYS.toMillis(UNUSED_DAYS)
        val removed = packs.models().first()
            // English is part of every language and takes no space of its own.
            .filter { it.status == ModelStatus.Downloaded && it.approximateSizeBytes != 0L }
            .map { it.language }
            .filter { it != current.mine && it != current.destination && (lastUsed[it] ?: Long.MAX_VALUE) < limit }
            .filter { remove(it) }
        if (removed.isNotEmpty()) usage.addRemoved(removed)
        return removed
    }

    private suspend fun remove(language: LanguageTag) = try {
        packs.delete(language)
        usage.forget(language)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    companion object {
        const val UNUSED_DAYS = 30L
    }
}
