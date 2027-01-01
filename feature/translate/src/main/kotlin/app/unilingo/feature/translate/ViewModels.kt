package app.unilingo.feature.translate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.DownloadPlan
import app.unilingo.core.domain.LanguageModelRepository
import app.unilingo.core.domain.LanguageUsageRepository
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.PhraseRepository
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.core.domain.supportedLanguageFor
import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val STOP_TIMEOUT_MS = 5_000L

/** Text and languages are kept here only: nothing the user types is written to storage or saved state. */
sealed interface TranslationResult {
    data object None : TranslationResult

    data object Working : TranslationResult

    data class Done(val original: String, val translation: String, val from: LanguageTag, val to: LanguageTag) : TranslationResult

    data object Failed : TranslationResult
}

/** The translation [of] turned back into the user's language, so they can judge a language they cannot read. */
data class MeaningCheck(val of: TranslationResult.Done, val text: String? = null, val failed: Boolean = false)

enum class DownloadStatus { Ready, Running, Failed }

/** Shown instead of a result while a language is missing. */
data class DownloadPrompt(val plan: DownloadPlan, val network: NetworkState, val status: DownloadStatus)

data class TranslateUiState(
    val from: LanguageTag,
    val to: LanguageTag,
    val supported: List<LanguageTag> = emptyList(),
    val result: TranslationResult = TranslationResult.None,
    val download: DownloadPrompt? = null,
    val check: MeaningCheck? = null
)

@HiltViewModel
class SetupViewModel @Inject constructor(phrases: PhraseRepository, private val trip: TripLanguagesRepository) : ViewModel() {
    val supported: List<LanguageTag> = phrases.languages

    /** The phone's own language, if it can be translated. */
    val suggested: LanguageTag? = supportedLanguageFor(LanguageTag(Locale.getDefault().toLanguageTag()), supported)

    fun save(mine: LanguageTag, destination: LanguageTag) {
        if (mine == destination) return
        viewModelScope.launch { trip.set(TripLanguages(mine, destination)) }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TranslateViewModel @Inject constructor(
    private val phrases: PhraseRepository,
    private val packs: LanguageModelRepository,
    private val device: DeviceStatus,
    private val trip: TripLanguagesRepository,
    private val usage: LanguageUsageRepository
) : ViewModel() {
    private data class Direction(val from: LanguageTag, val to: LanguageTag)

    private val pair = MutableStateFlow<Direction?>(null)
    private val attempt = MutableStateFlow(0)

    /** The trip as this screen last saw or saved it. */
    private var own: TripLanguages? = null
    private val storageCheck = MutableStateFlow(0)

    private val check = MutableStateFlow<MeaningCheck?>(null)

    private val typed = MutableStateFlow("")
    val text: StateFlow<String> = typed

    private val prompt: Flow<DownloadPrompt?> =
        combine(pair.filterNotNull(), packs.models(), device.network, storageCheck) { p, models, network, _ -> promptFor(p, models, network) }
            .distinctUntilChanged()

    private val result: Flow<TranslationResult> =
        combine(pair.filterNotNull(), typed, prompt.map { it == null }.distinctUntilChanged(), attempt) { p, t, ready, _ -> Triple(p, t, ready) }
            .flatMapLatest { (p, t, ready) -> if (!ready || t.isBlank()) flowOf(TranslationResult.None) else translate(p, t) }

    val state: StateFlow<TranslateUiState?> = combine(pair.filterNotNull(), prompt, result, check) { p, download, r, c ->
        // A check belongs to one translation and disappears with it.
        TranslateUiState(p.from, p.to, phrases.languages, r, download, c?.takeIf { it.of == r })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        viewModelScope.launch {
            // Follows a trip changed on another screen. Changes made here are already in place, and a
            // swap for a reply is not saved, so it stays until the trip itself changes.
            trip.languages.filterNotNull().collect { saved ->
                if (saved != own) pair.value = Direction(saved.mine, saved.destination)
                own = saved
            }
        }
    }

    fun setText(text: String) {
        typed.value = text
    }

    fun setFrom(language: LanguageTag) = change { if (language == it.to) Direction(it.to, it.from) else it.copy(from = language) }

    fun setTo(language: LanguageTag) = change { if (language == it.from) Direction(it.to, it.from) else it.copy(to = language) }

    /** Turns the pair around for the reply. The finished translation becomes the text, so it can be checked by translating it back. */
    fun swap() {
        val done = state.value?.result as? TranslationResult.Done
        pair.update { it?.let { p -> Direction(p.to, p.from) } }
        if (done != null) typed.value = done.translation
    }

    /** Translates the finished translation back. What the user wrote stays as it is. */
    fun checkMeaning() {
        val done = state.value?.result as? TranslationResult.Done ?: return
        if (check.value?.let { it.of == done && !it.failed } == true) return
        check.value = MeaningCheck(done)
        viewModelScope.launch {
            val outcome = try {
                MeaningCheck(done, phrases.translate(done.translation, done.to, done.from))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MeaningCheck(done, failed = true)
            }
            check.update { if (it?.of == done) outcome else it }
        }
    }

    fun retry() = attempt.update { it + 1 }

    /** Free storage has no change event; the screen asks again whenever it comes back to the front. */
    fun refreshStorage() = storageCheck.update { it + 1 }

    fun download() {
        val request = state.value?.download ?: return
        refreshStorage()
        if (device.freeBytes() < request.plan.requiredFreeBytes || request.network == NetworkState.Offline) return
        val allowMetered = request.network == NetworkState.Metered
        request.plan.languages.forEach { language -> viewModelScope.launch { packs.download(language, allowMetered) } }
    }

    /** A new pair is remembered in the direction "my language first"; swapping for a reply is not. */
    private fun change(transform: (Direction) -> Direction) {
        val old = pair.value ?: return
        val new = transform(old)
        pair.value = new
        viewModelScope.launch {
            val saved = trip.languages.first()
            if (saved != null && setOf(saved.mine, saved.destination) == setOf(new.from, new.to)) return@launch
            val reversed = saved != null && (saved.mine == new.to || saved.destination == new.from)
            val next = if (reversed) TripLanguages(new.to, new.from) else TripLanguages(new.from, new.to)
            own = next
            trip.set(next)
        }
    }

    private fun promptFor(pair: Direction, models: List<LanguageModelInfo>, network: NetworkState): DownloadPrompt? {
        val needed = phrases.requiredFor(pair.from, pair.to)
        val missing = models.filter { m -> m.status != ModelStatus.Downloaded && needed.any { it == m.language } }
        if (missing.isEmpty()) return null
        val status = when {
            missing.any { it.status == ModelStatus.Downloading } -> DownloadStatus.Running
            missing.any { it.status == ModelStatus.Failed } -> DownloadStatus.Failed
            else -> DownloadStatus.Ready
        }
        return DownloadPrompt(planFor(missing, device.freeBytes()), network, status)
    }

    private fun translate(pair: Direction, text: String): Flow<TranslationResult> = flow {
        emit(TranslationResult.Working)
        delay(TYPING_PAUSE_MS)
        emit(
            try {
                val translation = phrases.translate(text, pair.from, pair.to)
                viewModelScope.launch { usage.markUsed(setOf(pair.from, pair.to), System.currentTimeMillis()) }
                TranslationResult.Done(text, translation, pair.from, pair.to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TranslationResult.Failed
            }
        )
    }

    internal companion object {
        /** Translate once the user pauses, not on every key. */
        const val TYPING_PAUSE_MS = 400L
    }
}

internal fun planFor(models: List<LanguageModelInfo>, freeBytes: Long) =
    DownloadPlan(models.map { it.language }, models.sumOf { it.approximateSizeBytes ?: 0 }, freeBytes)

data class LanguagesUiState(
    val installed: List<LanguageModelInfo> = emptyList(),
    val available: List<LanguageModelInfo> = emptyList(),
    val selected: Set<LanguageTag> = emptySet(),
    val plan: DownloadPlan = DownloadPlan(emptyList(), 0, 0),
    val network: NetworkState = NetworkState.Offline,
    val autoRemove: Boolean = true
)

/** Optional: download several languages before a trip, or remove some. */
@HiltViewModel
class LanguagesViewModel @Inject constructor(
    private val packs: LanguageModelRepository,
    private val device: DeviceStatus,
    private val usage: LanguageUsageRepository
) : ViewModel() {
    private val selected = MutableStateFlow<Set<LanguageTag>>(emptySet())
    private val storageCheck = MutableStateFlow(0)

    val state: StateFlow<LanguagesUiState> = combine(packs.models(), selected, device.network, usage.autoRemove, storageCheck) {
            models,
            chosen,
            network,
            autoRemove,
            _
        ->
        val (installed, available) = models.partition { it.status == ModelStatus.Downloaded }
        val picked = available.filter { it.language in chosen && it.status != ModelStatus.Downloading }
        LanguagesUiState(installed, available, picked.mapTo(HashSet()) { it.language }, planFor(picked, device.freeBytes()), network, autoRemove)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LanguagesUiState())

    fun setAutoRemove(enabled: Boolean) {
        viewModelScope.launch { usage.setAutoRemove(enabled) }
    }

    fun toggle(language: LanguageTag) = selected.update { if (language in it) it - language else it + language }

    fun refreshStorage() = storageCheck.update { it + 1 }

    fun download() {
        val request = state.value
        refreshStorage()
        if (request.plan.languages.isEmpty() || device.freeBytes() < request.plan.requiredFreeBytes || request.network == NetworkState.Offline) return
        selected.value = emptySet()
        val allowMetered = request.network == NetworkState.Metered
        request.plan.languages.forEach { language -> viewModelScope.launch { packs.download(language, allowMetered) } }
    }

    fun remove(language: LanguageTag) {
        viewModelScope.launch {
            try {
                packs.delete(language)
                usage.forget(language)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The list is read again either way, so a language that could not be removed stays visible.
            }
            refreshStorage()
        }
    }
}
