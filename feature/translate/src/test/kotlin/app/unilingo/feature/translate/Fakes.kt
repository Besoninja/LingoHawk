package app.unilingo.feature.translate

import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.LanguageModelRepository
import app.unilingo.core.domain.LanguageUsageRepository
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.PhraseRepository
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

val EN = LanguageTag("en")
val DE = LanguageTag("de")
val FR = LanguageTag("fr")
const val MB = 1_000_000L

class FakePhrases : PhraseRepository {
    val calls = mutableListOf<Triple<String, LanguageTag, LanguageTag>>()
    var failing = false
    override val languages = listOf(EN, DE, FR)

    override fun requiredFor(from: LanguageTag, to: LanguageTag) = setOf(from, to)

    override suspend fun translate(text: String, from: LanguageTag, to: LanguageTag): String {
        calls += Triple(text, from, to)
        check(!failing) { "engine failed" }
        return "[$to]$text"
    }
}

class FakePacks(installed: Set<LanguageTag>) : LanguageModelRepository {
    val status = MutableStateFlow(listOf(EN, DE, FR).associateWith { if (it in installed) ModelStatus.Downloaded else ModelStatus.NotDownloaded })
    val requested = mutableListOf<Pair<LanguageTag, Boolean>>()

    override fun models() = status.map { all -> all.map { (l, s) -> LanguageModelInfo(l, s, if (l == EN) 0 else 45 * MB) } }

    fun set(language: LanguageTag, to: ModelStatus) = status.update { it + (language to to) }

    override suspend fun download(language: LanguageTag, allowMetered: Boolean) {
        requested += language to allowMetered
        set(language, ModelStatus.Downloading)
    }

    override suspend fun delete(language: LanguageTag) = set(language, ModelStatus.NotDownloaded)
}

class FakeDevice(var free: Long = 10_000 * MB, state: NetworkState = NetworkState.Unmetered) : DeviceStatus {
    override val network = MutableStateFlow(state)
    override val internet = MutableStateFlow(state)

    override fun freeBytes() = free
}

class FakeTrip(initial: TripLanguages? = TripLanguages(EN, DE)) : TripLanguagesRepository {
    override val languages = MutableStateFlow(initial)

    override suspend fun set(languages: TripLanguages) {
        this.languages.value = languages
    }
}

class FakeUsage : LanguageUsageRepository {
    override val lastUsed = MutableStateFlow(emptyMap<LanguageTag, Long>())
    override val autoRemove = MutableStateFlow(true)
    override val removed = MutableStateFlow(emptyList<LanguageTag>())

    override suspend fun markUsed(languages: Set<LanguageTag>, now: Long) = lastUsed.update { it + languages.associateWith { now } }

    override suspend fun forget(language: LanguageTag) = lastUsed.update { it - language }

    override suspend fun setAutoRemove(enabled: Boolean) {
        autoRemove.value = enabled
    }

    override suspend fun addRemoved(languages: List<LanguageTag>) = removed.update { it + languages }

    override suspend fun clearRemoved() {
        removed.value = emptyList()
    }
}
