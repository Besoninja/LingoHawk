package app.unilingo.feature.translate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.SpeechToText
import app.unilingo.core.domain.VoicePack
import app.unilingo.core.domain.VoicePackRepository
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.VoiceRecorder
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VoicePhase { Idle, Listening, Recognising }

enum class VoiceProblem { NothingHeard, Failed }

/** [heard] is handed to the text field once; [status] is null until it is known. */
data class VoiceUiState(
    val pack: VoicePack,
    val phoneSupported: Boolean,
    val status: VoicePackStatus? = null,
    val phase: VoicePhase = VoicePhase.Idle,
    val problem: VoiceProblem? = null,
    val heard: String? = null
)

/** Turns speech into text for the text field. Audio lives in memory only until it is transcribed. */
@HiltViewModel
class VoiceViewModel @Inject constructor(packs: VoicePackRepository, private val recorder: VoiceRecorder, private val engine: SpeechToText) : ViewModel() {
    private data class Session(val phase: VoicePhase = VoicePhase.Idle, val problem: VoiceProblem? = null, val heard: String? = null)

    private val session = MutableStateFlow(Session())
    private var job: Job? = null
    private var stop = CompletableDeferred<Unit>()

    val state: StateFlow<VoiceUiState> = VoiceUiState(packs.pack, packs.phoneSupported).let { initial ->
        combine(packs.status, session) { status, s -> initial.copy(status = status, phase = s.phase, problem = s.problem, heard = s.heard) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, initial)
    }

    fun start() {
        if (job?.isActive == true || state.value.status != VoicePackStatus.Installed) return
        val stopped = CompletableDeferred<Unit>()
        stop = stopped
        session.value = Session(VoicePhase.Listening)
        job = viewModelScope.launch {
            session.value = try {
                // Load the model while the user is speaking. A failure shows up again in transcribe().
                val loading = launch { runCatchingUnlessCancelled { engine.prepare() } }
                val samples = recorder.record(stopped)
                session.value = Session(VoicePhase.Recognising)
                loading.join()
                val text = if (samples.isEmpty()) "" else engine.transcribe(samples)
                if (text.isBlank()) Session(problem = VoiceProblem.NothingHeard) else Session(heard = text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Session(problem = VoiceProblem.Failed)
            }
        }
    }

    /** The user has finished speaking. */
    fun stop() {
        stop.complete(Unit)
    }

    /** Throws the recording away, for example because the language changed. */
    fun cancel() {
        job?.cancel()
        job = null
        session.value = Session()
    }

    /** The screen is no longer visible: free the microphone and the model's memory. */
    fun left() {
        if (job?.isActive == true) cancel()
        engine.release()
    }

    fun heardTaken() = session.update { it.copy(heard = null) }

    private suspend fun runCatchingUnlessCancelled(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Reported by the transcription that follows.
        }
    }
}

data class VoicePackUiState(
    val pack: VoicePack,
    val phoneSupported: Boolean,
    val status: VoicePackStatus? = null,
    val freeBytes: Long = 0,
    val network: NetworkState = NetworkState.Offline
) {
    val fits: Boolean get() = freeBytes >= pack.requiredFreeBytes
}

@HiltViewModel
class VoicePackViewModel @Inject constructor(
    private val packs: VoicePackRepository,
    private val device: DeviceStatus,
    private val engine: SpeechToText
) : ViewModel() {
    private val storageCheck = MutableStateFlow(0)

    val state: StateFlow<VoicePackUiState> = VoicePackUiState(packs.pack, packs.phoneSupported).let { initial ->
        combine(packs.status, device.network, storageCheck) { status, network, _ ->
            initial.copy(status = status, freeBytes = device.freeBytes(), network = network)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
    }

    fun refreshStorage() = storageCheck.update { it + 1 }

    fun download() {
        val network = state.value.network
        refreshStorage()
        if (!packs.phoneSupported || network == NetworkState.Offline || device.freeBytes() < packs.pack.requiredFreeBytes) return
        viewModelScope.launch { packs.download(allowMetered = network == NetworkState.Metered) }
    }

    fun cancel() {
        viewModelScope.launch { packs.cancel() }
    }

    fun remove() {
        engine.release()
        viewModelScope.launch {
            packs.remove()
            refreshStorage()
        }
    }
}
