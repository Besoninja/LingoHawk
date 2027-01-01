package app.unilingo.feature.translate

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import app.unilingo.core.designsystem.component.ErrorText
import app.unilingo.core.designsystem.component.currentLocale
import app.unilingo.core.domain.DeviceStatus
import app.unilingo.core.domain.EspeakConsent
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.domain.OnlineVoiceConsent
import app.unilingo.core.domain.SpeakResult
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SpokenOutput
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.SystemVoice
import app.unilingo.core.domain.VoiceChoices
import app.unilingo.core.domain.VoicePackFailure
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.VoiceSource
import app.unilingo.core.domain.bestVoice
import app.unilingo.core.domain.onlineVoice
import app.unilingo.core.domain.ownVoice
import app.unilingo.core.domain.spokenSupport
import app.unilingo.core.domain.voiceToDownload
import app.unilingo.core.domain.voices
import app.unilingo.core.domain.voicesToPick
import app.unilingo.core.model.LanguageTag
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Fetching a voice. Kept per language, so that another language never shows or inherits it. */
enum class VoiceDownload { Running, Failed }

/**
 * [internet] is offline unless the connection really works. [problem] is why speaking failed. [askConsent] shows
 * what online speech means before the first use.
 */
data class SpokenUiState(
    val engine: SpeechEngine = SpeechEngine.Checking,
    val internet: NetworkState = NetworkState.Offline,
    val speaking: Boolean = false,
    val problem: SpeakResult? = null,
    val downloads: Map<LanguageTag, VoiceDownload> = emptyMap(),
    val askConsent: Boolean = false,
    val onlineAllowed: Boolean = false,
    val chosen: Map<LanguageTag, String> = emptyMap()
) {
    val online get() = internet != NetworkState.Offline
}

/** Reads a translation aloud: which voices there are, fetching them, and asking before text leaves the phone. */
@HiltViewModel
class SpokenViewModel @Inject constructor(
    private val output: SpokenOutput,
    private val device: DeviceStatus,
    private val choices: VoiceChoices,
    private val consent: OnlineVoiceConsent,
    private val espeak: EspeakConsent
) : ViewModel() {
    private data class Session(val speaking: Boolean = false, val problem: SpeakResult? = null, val askConsent: Boolean = false)

    private val session = MutableStateFlow(Session())
    private val downloads = MutableStateFlow(emptyMap<LanguageTag, VoiceDownload>())
    private val fetching = mutableMapOf<LanguageTag, Deferred<Boolean>>()
    private var job: Job? = null
    private var watching: Job? = null

    private val speech = combine(output.engine, session, downloads, ::Triple)
    private val surroundings = combine(device.internet, consent.given, choices.chosen, ::Triple)

    val state: StateFlow<SpokenUiState> = combine(speech, surroundings) { (engine, s, downloads), (internet, allowed, chosen) ->
        SpokenUiState(engine, internet, s.speaking, s.problem, downloads, s.askConsent, allowed, chosen)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpokenUiState())

    /** Also finds voices the user has just downloaded in the speech app's settings. */
    fun shown() {
        if (watching != null && job?.isActive == true) return
        // Reconnecting, for example after rotation, reads the voices again.
        if (watching != null) output.disconnect()
        output.connect()
        watching?.cancel()
        watching = viewModelScope.launch { device.internet.drop(1).collect { output.refresh() } }
        // A download the user left behind goes on in the speech app. Asking again does no harm.
        downloads.value.filterValues { it == VoiceDownload.Running }.keys.forEach { if (fetching[it]?.isActive != true) getVoice(it) }
    }

    fun left() {
        stop()
        if (watching == null) return
        watching?.cancel()
        watching = null
        fetching.values.forEach { it.cancel() }
        fetching.clear()
        output.disconnect()
    }

    /** Looks again, for example for another language or because the user asked to. */
    fun refresh() {
        viewModelScope.launch { output.refresh() }
    }

    /** With an offline voice only. */
    fun speak(text: String, language: LanguageTag) {
        val voice = state.value.voiceFor(language)
        if (voice == null) session.value = Session(problem = SpeakResult.Failed) else start { say(text, voice) }
    }

    /** With an online voice, which sends the text away. Asks first if the user has not agreed yet. */
    fun speakOnline(text: String, language: LanguageTag) = start {
        if (consent.given.first()) sayOnline(text, language) else session.value = Session(askConsent = true)
    }

    /** The user agreed after "Speak online". */
    fun agreeAndSpeak(text: String, language: LanguageTag) = start {
        session.value = Session()
        consent.set(true)
        sayOnline(text, language)
    }

    /** The switch: turning it on explains first, turning it off works at once. */
    fun setOnlineVoices(on: Boolean) = start {
        if (on) session.value = Session(askConsent = true) else consent.set(false)
    }

    fun agree() = start {
        session.value = Session()
        consent.set(true)
    }

    /** Nothing is remembered, so the question comes again next time. */
    fun declineOnline() = stop()

    /** Remembers [voice] for [language] and lets the user hear it, after a download if needed. */
    fun choose(language: LanguageTag, voice: SystemVoice, sample: String) = start {
        choices.choose(language, voice.id)
        if (voice.installed == true || fetch(language, voice).await()) say(sample, voice)
    }

    private fun start(work: suspend () -> Unit) {
        job?.cancel()
        session.value = Session()
        job = viewModelScope.launch { work() }
    }

    private suspend fun sayOnline(text: String, language: LanguageTag) {
        val voice = onlineVoice(language, phoneLocale(), state.value.engine.voices)
        if (voice == null) session.value = Session(problem = SpeakResult.Failed) else say(text, voice, onlineAllowed = true)
    }

    private suspend fun say(text: String, voice: SystemVoice, onlineAllowed: Boolean = false) {
        session.value = Session(speaking = true)
        val result = output.speak(text, voice, onlineAllowed)
        session.value = Session(problem = result.takeIf { it != SpeakResult.Done })
        if (result != SpeakResult.Done && result != SpeakResult.Muted) output.refresh()
    }

    fun getVoice(language: LanguageTag) {
        val now = state.value
        val own = ownVoice(language, now.engine.voices)
        if (own == null) {
            voiceToDownload(language, phoneLocale(), now.engine.voices)?.let { fetch(language, it) }
        } else {
            // It reports its own progress, and goes on when the app is left. Mobile data was mentioned on the screen.
            viewModelScope.launch { output.requestDownload(own, allowMetered = now.internet == NetworkState.Metered) }
        }
    }

    fun cancelDownload(language: LanguageTag) {
        ownVoice(language, state.value.engine.voices)?.let { viewModelScope.launch { output.cancelDownload(it) } }
    }

    /** The user has read that eSpeak NG gets the text, and tapped "Get" or "Use". Or has switched it off. */
    fun allowEspeak(allowed: Boolean) {
        if (!allowed) stop()
        viewModelScope.launch { espeak.set(allowed) }
    }

    /**
     * Asks the speech app for [voice] and looks every second whether it has arrived. The app cannot see the
     * progress, or that the speech app has given up, so it stops waiting after [DOWNLOAD_TIMEOUT_MS].
     */
    private fun fetch(language: LanguageTag, voice: SystemVoice): Deferred<Boolean> {
        fetching[language]?.cancel()
        downloads.update { it + (language to VoiceDownload.Running) }
        val fetch = viewModelScope.async {
            val firstForLanguage = spokenSupport(language, state.value.engine) != SpokenSupport.Ready
            val arrived = output.requestDownload(voice) && withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { waitFor(language, voice, firstForLanguage) } == true
            downloads.update { if (arrived) it - language else it + (language to VoiceDownload.Failed) }
            arrived
        }
        fetching[language] = fetch
        return fetch
    }

    /** False as soon as the internet is gone. */
    private suspend fun waitFor(language: LanguageTag, voice: SystemVoice, firstForLanguage: Boolean): Boolean {
        while (true) {
            output.refresh()
            val engine = output.engine.first()
            // One download often brings several voices, and any of them will do if there was none.
            if (engine.voices.any { it.id == voice.id && it.installed == true }) return true
            if (firstForLanguage && spokenSupport(language, engine) == SpokenSupport.Ready) return true
            if (device.internet.first() == NetworkState.Offline) return false
            delay(DOWNLOAD_POLL_MS)
        }
    }

    /** Stops speaking. A download goes on. */
    fun stop() {
        job?.cancel()
        job = null
        session.value = Session()
    }

    /** The phone has neither the speech app nor the Play Store. */
    fun nothingOpened() {
        session.value = Session(problem = SpeakResult.Failed)
    }

    override fun onCleared() = left()

    internal companion object {
        const val DOWNLOAD_TIMEOUT_MS = 120_000L
        const val DOWNLOAD_POLL_MS = 1_000L
    }
}

internal const val ESPEAK_NAME = "eSpeak NG"

private const val MB = 1_000_000

internal fun phoneLocale() = LanguageTag(Locale.getDefault().toLanguageTag())

internal fun SpokenUiState.voiceFor(language: LanguageTag) = bestVoice(language, phoneLocale(), engine.voices, chosen[language])

/** Keeps the engine connected only while the screen is visible. */
@Composable
internal fun SpokenLifecycle(onShown: () -> Unit, onLeft: () -> Unit) {
    val activity = LocalActivity.current
    LifecycleStartEffect(Unit) {
        onShown()
        onStopOrDispose { if (activity?.isChangingConfigurations != true) onLeft() }
    }
}

/** What the speech bar can ask for. */
internal class SpokenActions(
    val onSpeak: () -> Unit = {},
    val onSpeakOnline: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onGetVoice: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onGetApp: () -> Unit = {},
    val onCancelDownload: () -> Unit = {},
    val onGetEspeak: () -> Unit = {},
    val onUseEspeak: () -> Unit = {},
    val onOpenEspeak: () -> Unit = {},
    /** Null if the speech app has no such screen. */
    val onVoiceSettings: (() -> Unit)? = null,
    val onChoose: (SystemVoice) -> Unit = {}
)

@Composable
internal fun SpokenBar(language: LanguageTag, state: SpokenUiState, spoken: SpokenViewModel, translation: String) {
    val context = LocalContext.current
    LaunchedEffect(language) { spoken.refresh() }
    val hasSettings = remember(state.engine) { hasVoiceSettings(context) }
    SpokenBarContent(
        language,
        state,
        SpokenActions(
            onSpeak = { spoken.speak(translation, language) },
            onSpeakOnline = { spoken.speakOnline(translation, language) },
            onStop = spoken::stop,
            onGetVoice = { spoken.getVoice(language) },
            onRetry = spoken::refresh,
            onGetApp = { if (!openVoiceDownloads(context)) spoken.nothingOpened() },
            onCancelDownload = { spoken.cancelDownload(language) },
            onGetEspeak = { getEspeak(context, spoken) },
            onUseEspeak = { spoken.allowEspeak(true) },
            onOpenEspeak = { if (!openEspeak(context)) spoken.nothingOpened() },
            onVoiceSettings = if (hasSettings) ({ if (!openVoiceSettings(context)) spoken.nothingOpened() }) else null,
            onChoose = { spoken.choose(language, it, translation) }
        )
    )
    if (state.askConsent) OnlineVoiceDialog({ spoken.agreeAndSpeak(translation, language) }, spoken::declineOnline)
}

internal fun getEspeak(context: Context, spoken: SpokenViewModel) {
    spoken.allowEspeak(true)
    if (!openEspeakInStore(context)) spoken.nothingOpened()
}

/** Shown before any text can leave the phone. Closing it in any way but "Continue" is a no. */
@Composable
internal fun OnlineVoiceDialog(onContinue: () -> Unit, onCancel: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text(stringResource(R.string.spoken_online)) },
    text = { Text(stringResource(R.string.spoken_consent)) },
    confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.setup_continue)) } },
    dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.languages_cancel)) } }
)

/** Why [language] cannot simply be played, for every screen that says so. Null if it can. */
@Composable
internal fun spokenMessage(language: LanguageTag, support: SpokenSupport, state: SpokenUiState): String? {
    val download = state.downloads[language].takeIf { support != SpokenSupport.Ready }
    val own = ownVoice(language, state.engine.voices).takeIf { support.canDownload }
    val megabytes = ((own?.bytes ?: 0) / MB).toInt()
    when (val status = own?.download) {
        is VoicePackStatus.Downloading -> {
            val text = if (status.waiting) R.string.voice_waiting else R.string.voice_downloading
            return stringResource(text, (status.bytes / MB).toInt(), megabytes)
        }
        VoicePackStatus.Checking -> return stringResource(R.string.spoken_downloading, language.name())
        is VoicePackStatus.Failed -> if (status.reason == VoicePackFailure.Storage) return stringResource(R.string.voice_failed_storage)
        else -> Unit
    }
    val failed = download == VoiceDownload.Failed || own?.download is VoicePackStatus.Failed
    val message = when {
        download == VoiceDownload.Running -> R.string.spoken_downloading
        failed && support.canDownload && state.online -> R.string.spoken_download_failed
        else -> when (support) {
            SpokenSupport.Ready -> return null
            SpokenSupport.Checking -> return stringResource(R.string.spoken_checking)
            SpokenSupport.NeedsApp -> return stringResource(R.string.spoken_needs_app)
            SpokenSupport.Unknown -> R.string.spoken_unknown
            SpokenSupport.NeedsDownload -> if (state.online) R.string.spoken_download_help else R.string.spoken_download_offline
            SpokenSupport.NeedsDownloadOrOnline -> if (state.online) R.string.spoken_either else R.string.spoken_either_offline
            SpokenSupport.OnlineOnly -> if (state.online) R.string.spoken_online_only else R.string.spoken_online_only_offline
            SpokenSupport.GetEspeak -> if (state.online) R.string.espeak_offer else R.string.spoken_download_offline
            SpokenSupport.AllowEspeak -> R.string.espeak_offer
            SpokenSupport.OpenEspeak -> return null
            SpokenSupport.Unavailable -> R.string.spoken_unavailable
        }
    }
    val text = stringResource(message, language.name())
    return if (own != null && message == R.string.spoken_download_help) text + " " + stringResource(R.string.voice_sizes, megabytes) else text
}

@Composable
internal fun SpokenBarContent(language: LanguageTag, state: SpokenUiState, actions: SpokenActions = SpokenActions()) {
    val support = spokenSupport(language, state.engine)
    val button = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.speaking) {
            Button(onClick = actions.onStop, modifier = button) { IconAndText(Icons.Filled.Stop, stringResource(R.string.spoken_stop)) }
        } else {
            spokenMessage(language, support, state)?.let { Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            SpokenButtons(language, support, state, actions, button)
        }
        SpokenProblem(state.problem, state.online)
        if (support == SpokenSupport.Ready && state.voiceFor(language)?.source == VoiceSource.Espeak) {
            Note(ESPEAK_NAME + " · " + stringResource(R.string.languages_robotic))
        }
        if (support == SpokenSupport.Ready) VoicePicker(language, state, actions.onChoose)
    }
}

@Composable
private fun SpokenButtons(language: LanguageTag, support: SpokenSupport, state: SpokenUiState, actions: SpokenActions, modifier: Modifier) {
    val own = ownVoice(language, state.engine.voices)
    val progress = own?.download.takeIf { it is VoicePackStatus.Downloading || it == VoicePackStatus.Checking }
    val download = state.downloads[language] ?: VoiceDownload.Failed.takeIf { own?.download is VoicePackStatus.Failed }
    when {
        support == SpokenSupport.Ready -> Button(onClick = actions.onSpeak, modifier = modifier) {
            IconAndText(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.spoken_play, language.name()))
        }
        own != null && progress is VoicePackStatus.Downloading -> {
            LinearProgressIndicator(progress = { progress.bytes.toFloat() / own.bytes }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = actions.onCancelDownload, modifier = modifier) { Text(stringResource(R.string.download_cancel)) }
        }
        progress != null || download == VoiceDownload.Running || support == SpokenSupport.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
        support == SpokenSupport.NeedsApp -> OutlinedButton(onClick = actions.onGetApp, modifier = modifier) {
            IconAndText(Icons.Filled.Download, stringResource(R.string.download_button))
        }
        support == SpokenSupport.Unknown -> OutlinedButton(onClick = actions.onRetry, modifier = modifier) { Text(stringResource(R.string.translate_retry)) }
        support == SpokenSupport.AllowEspeak -> OutlinedButton(onClick = actions.onUseEspeak, modifier = modifier) {
            IconAndText(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.espeak_use))
        }
        support == SpokenSupport.OpenEspeak -> OutlinedButton(onClick = actions.onOpenEspeak, modifier = modifier) {
            Text(stringResource(R.string.espeak_setup))
        }
        !state.online -> Unit
        support == SpokenSupport.GetEspeak -> OutlinedButton(onClick = actions.onGetEspeak, modifier = modifier) {
            IconAndText(Icons.Filled.Download, stringResource(R.string.espeak_get))
        }
        support.canDownload -> {
            if (state.internet == NetworkState.Metered) Note(stringResource(R.string.download_metered))
            if (download == VoiceDownload.Failed) {
                Button(onClick = actions.onGetVoice, modifier = modifier) { Text(stringResource(R.string.translate_retry)) }
                val settings = actions.onVoiceSettings
                if (own == null && settings != null) {
                    OutlinedButton(onClick = settings, modifier = modifier) { Text(stringResource(R.string.spoken_open_settings)) }
                }
            } else {
                Button(onClick = actions.onGetVoice, modifier = modifier) {
                    IconAndText(Icons.Filled.Download, stringResource(R.string.spoken_download, language.name()))
                }
            }
            if (support == SpokenSupport.NeedsDownloadOrOnline) OnlineButton(actions, modifier)
        }
        support == SpokenSupport.OnlineOnly -> OnlineButton(actions, modifier)
    }
}

@Composable
private fun OnlineButton(actions: SpokenActions, modifier: Modifier) = OutlinedButton(onClick = actions.onSpeakOnline, modifier = modifier) {
    IconAndText(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.spoken_online))
}

@Composable
private fun SpokenProblem(problem: SpeakResult?, online: Boolean) = when (problem) {
    SpeakResult.Muted -> ErrorText(stringResource(R.string.spoken_muted))
    SpeakResult.Failed, SpeakResult.NotInstalled -> ErrorText(stringResource(R.string.spoken_failed))
    // Without internet, the message above already says what is wrong.
    SpeakResult.Network -> if (online) ErrorText(stringResource(R.string.spoken_network)) else Unit
    else -> Unit
}

/** Android does not tell apps whether a voice is male or female, so voices are numbered and play when tapped. */
@Composable
private fun VoicePicker(language: LanguageTag, state: SpokenUiState, onChoose: (SystemVoice) -> Unit) {
    val voices = remember(language, state.engine) { voicesToPick(language, state.engine.voices) }
    if (voices.size < 2) return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.spoken_choose)) }
    if (!open) return
    val selected = state.chosen[language]?.takeIf { c -> voices.any { it.id == c } } ?: state.voiceFor(language)?.id
    val locale = currentLocale()
    val severalRegions = voices.distinctBy { it.locale.value.lowercase() }.size > 1
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.spoken_choose)) },
        text = {
            Column {
                Text(stringResource(R.string.spoken_choose_help))
                SpokenProblem(state.problem, state.online)
                if (state.downloads[language] == VoiceDownload.Failed) {
                    val failed = if (state.online) R.string.spoken_download_failed else R.string.spoken_download_offline
                    ErrorText(stringResource(failed, language.name()))
                }
                LazyColumn(Modifier.selectableGroup()) {
                    itemsIndexed(voices, key = { _, v -> v.id }) { i, voice ->
                        val details = listOfNotNull(
                            Locale.forLanguageTag(voice.locale.value).getDisplayCountry(locale).takeIf { severalRegions && it.isNotEmpty() },
                            when {
                                voice.installed == true -> null
                                state.downloads[language] == VoiceDownload.Running && voice.id == selected -> stringResource(R.string.languages_downloading)
                                else -> stringResource(R.string.trip_missing)
                            }
                        )
                        val usable = voice.installed == true || state.online
                        VoiceRow(stringResource(R.string.spoken_voice, i + 1), details.joinToString(" · "), voice.id == selected, usable) {
                            onChoose(voice)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.travel_ok)) } }
    )
}

@Composable
private fun VoiceRow(title: String, details: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
