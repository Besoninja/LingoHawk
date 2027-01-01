package app.unilingo.feature.translate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unilingo.core.domain.ArrivalMemory
import app.unilingo.core.domain.CountryDetector
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.DownloadPlan
import app.unilingo.core.domain.LanguageModelRepository
import app.unilingo.core.domain.LanguageUsageRepository
import app.unilingo.core.domain.LocatedCountry
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.PhraseRepository
import app.unilingo.core.domain.SpokenOutput
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.TripLanguages
import app.unilingo.core.domain.TripLanguagesRepository
import app.unilingo.core.domain.VoicePackRepository
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.spokenSupport
import app.unilingo.core.domain.supportedLanguageFor
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Arrival(val country: String, val language: LanguageTag)

/** What became of "Suggest the language here". */
sealed interface LookUp {
    data object Idle : LookUp

    /** The mobile network does not know. Explain the location request before Android asks. */
    data object NeedsLocation : LookUp

    data object Locating : LookUp

    data class Found(val arrival: Arrival) : LookUp

    /** The user already translates to or from the language spoken there. */
    data class AlreadySet(val arrival: Arrival) : LookUp

    data class NoLanguage(val country: String) : LookUp

    data object LocationOff : LookUp

    data object Failed : LookUp
}

data class TravelUiState(
    /** Shown by itself, once per country, from the mobile network only. */
    val arrival: Arrival? = null,
    val lookUp: LookUp = LookUp.Idle,
    val removed: List<LanguageTag> = emptyList()
)

/** Suggests the language of the country the user is in. The location is used only when the user asks. */
@HiltViewModel
class TravelViewModel @Inject constructor(
    private val countries: CountryDetector,
    private val memory: ArrivalMemory,
    private val trip: TripLanguagesRepository,
    private val usage: LanguageUsageRepository,
    phrases: PhraseRepository
) : ViewModel() {
    private val supported = phrases.languages
    private val network = MutableStateFlow<String?>(null)
    private var setupLanguage: LanguageTag? = null
    private val lookUp = MutableStateFlow<LookUp>(LookUp.Idle)

    val state: StateFlow<TravelUiState> = combine(network, trip.languages, memory.answered, lookUp, usage.removed) { country, languages, answered, l, removed ->
        val arrival = country?.takeIf { it != answered }?.let(::arrivalIn)?.takeIf { !it.isKnownTo(languages) }
        TravelUiState(arrival, l, removed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TravelUiState())

    /** Reads the network's country again, whenever a screen comes to the front. Nothing runs in the background. */
    fun refresh() {
        network.value = countries.networkCountry()
    }

    /** [mine] is the user's own language while setup has not saved it yet. */
    fun lookUp(mine: LanguageTag? = null) {
        setupLanguage = mine
        val country = countries.networkCountry()
        if (country == null) lookUp.value = LookUp.NeedsLocation else conclude(country)
    }

    /** After the user agreed and granted the permission. */
    fun locate() {
        lookUp.value = LookUp.Locating
        viewModelScope.launch {
            when (val found = countries.locationCountry()) {
                is LocatedCountry.Found -> conclude(found.country)
                LocatedCountry.SwitchedOff -> lookUp.value = LookUp.LocationOff
                LocatedCountry.NotFound -> lookUp.value = LookUp.Failed
            }
        }
    }

    fun locationRefused() {
        lookUp.value = LookUp.Failed
    }

    fun closeLookUp() {
        lookUp.value = LookUp.Idle
    }

    /** Makes [arrival] the destination. During setup there is no trip yet, and the setup screen takes it over. */
    fun accept(arrival: Arrival) {
        lookUp.value = LookUp.Idle
        viewModelScope.launch {
            trip.languages.first()?.let { if (it.mine != arrival.language) trip.set(it.copy(destination = arrival.language)) }
            memory.setAnswered(arrival.country)
        }
    }

    fun dismiss(arrival: Arrival) {
        viewModelScope.launch { memory.setAnswered(arrival.country) }
    }

    fun removedSeen() {
        viewModelScope.launch { usage.clearRemoved() }
    }

    private fun conclude(country: String) {
        viewModelScope.launch {
            val arrival = arrivalIn(country)
            lookUp.value = when {
                arrival == null -> LookUp.NoLanguage(country)
                arrival.language == setupLanguage || arrival.isKnownTo(trip.languages.first()) -> LookUp.AlreadySet(arrival)
                else -> LookUp.Found(arrival)
            }
        }
    }

    private fun arrivalIn(country: String): Arrival? =
        countries.mainLanguage(country)?.let { supportedLanguageFor(it, supported) }?.let { Arrival(country, it) }

    private fun Arrival.isKnownTo(languages: TripLanguages?) = languages != null && (language == languages.mine || language == languages.destination)
}

/** Whether everything for the current destination is on the phone, before the traveller loses the internet. */
data class TripReadiness(
    val mine: LanguageTag,
    val destination: LanguageTag,
    val missing: DownloadPlan?,
    val downloading: Boolean,
    val voiceInput: VoiceReadiness,
    val spoken: SpokenSupport,
    val network: NetworkState
)

enum class VoiceReadiness { Ready, Available, InProgress, Unavailable }

@HiltViewModel
class TripViewModel @Inject constructor(
    private val phrases: PhraseRepository,
    private val packs: LanguageModelRepository,
    private val device: DeviceStatus,
    private val trip: TripLanguagesRepository,
    voice: VoicePackRepository,
    spoken: SpokenOutput
) : ViewModel() {
    val state: StateFlow<TripReadiness?> =
        combine(trip.languages, packs.models(), voice.status, spoken.engine, device.network) { languages, models, voiceStatus, engine, network ->
            if (languages == null) return@combine null
            val needed = phrases.requiredFor(languages.mine, languages.destination)
            val missing = models.filter { it.status != ModelStatus.Downloaded && it.language in needed }
            TripReadiness(
                mine = languages.mine,
                destination = languages.destination,
                missing = if (missing.isEmpty()) null else planFor(missing, device.freeBytes()),
                downloading = missing.any { it.status == ModelStatus.Downloading },
                voiceInput = when {
                    !voice.phoneSupported || !voice.pack.covers(languages.destination) -> VoiceReadiness.Unavailable
                    voiceStatus == VoicePackStatus.Installed -> VoiceReadiness.Ready
                    voiceStatus is VoicePackStatus.Downloading || voiceStatus == VoicePackStatus.Checking -> VoiceReadiness.InProgress
                    else -> VoiceReadiness.Available
                },
                spoken = spokenSupport(languages.destination, engine),
                network = network
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val supported: List<LanguageTag> = phrases.languages

    /** Choosing the destination's language turns the two around. */
    fun setMine(language: LanguageTag) {
        viewModelScope.launch {
            val now = trip.languages.first() ?: return@launch
            trip.set(TripLanguages(language, if (language == now.destination) now.mine else now.destination))
        }
    }

    fun download() {
        val request = state.value ?: return
        val plan = request.missing ?: return
        if (device.freeBytes() < plan.requiredFreeBytes || request.network == NetworkState.Offline) return
        val allowMetered = request.network == NetworkState.Metered
        plan.languages.forEach { language -> viewModelScope.launch { packs.download(language, allowMetered) } }
    }
}
