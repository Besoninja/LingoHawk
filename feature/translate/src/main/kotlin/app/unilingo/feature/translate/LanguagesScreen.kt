package app.unilingo.feature.translate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unilingo.core.designsystem.component.ScreenTitle
import app.unilingo.core.designsystem.component.SectionHeader
import app.unilingo.core.designsystem.component.SettingsRow
import app.unilingo.core.designsystem.component.SwitchRow
import app.unilingo.core.designsystem.component.currentLocale
import app.unilingo.core.designsystem.component.filterLanguages
import app.unilingo.core.designsystem.component.sortedByName
import app.unilingo.core.domain.ESPEAK_LANGUAGES
import app.unilingo.core.domain.SpeechEngine
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.VoiceSource
import app.unilingo.core.domain.speaks
import app.unilingo.core.domain.spokenSupport
import app.unilingo.core.domain.voices
import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import app.unilingo.core.model.ModelStatus

@Composable
fun LanguagesScreen(
    onBack: () -> Unit,
    onVoice: () -> Unit,
    onAbout: () -> Unit,
    viewModel: LanguagesViewModel = hiltViewModel(),
    trip: TripViewModel = hiltViewModel(),
    spoken: SpokenViewModel = hiltViewModel(),
    travel: TravelViewModel = hiltViewModel()
) {
    val spokenState by spoken.state.collectAsStateWithLifecycle()
    val tripState by trip.state.collectAsStateWithLifecycle()
    val travelState by travel.state.collectAsStateWithLifecycle()
    SpokenLifecycle(spoken::shown, spoken::left)
    if (spokenState.askConsent) OnlineVoiceDialog(spoken::agree, spoken::declineOnline)
    val context = LocalContext.current
    LookUpDialogs(travelState.lookUp, travel::accept, travel::locate, travel::locationRefused, travel::closeLookUp)
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }
    LanguagesContent(
        state,
        onBack,
        viewModel::toggle,
        viewModel::download,
        viewModel::remove,
        viewModel::setAutoRemove,
        onLookUp = { travel.lookUp() },
        onAbout = onAbout,
        onlineVoices = spokenState.onlineAllowed,
        onOnlineVoices = spoken::setOnlineVoices,
        engine = spokenState.engine,
        onEspeak = spoken::allowEspeak
    ) {
        tripState?.let {
            LaunchedEffect(it.destination) { spoken.refresh() }
            val voices = SpokenActions(
                onGetVoice = { spoken.getVoice(it.destination) },
                onRetry = spoken::refresh,
                onGetApp = { if (!openVoiceDownloads(context)) spoken.nothingOpened() },
                onGetEspeak = { getEspeak(context, spoken) },
                onUseEspeak = { spoken.allowEspeak(true) },
                onOpenEspeak = { if (!openEspeak(context)) spoken.nothingOpened() }
            )
            TripCard(it, trip::download, onVoice, spokenState, voices)
            MineRow(it.mine, trip.supported, trip::setMine)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanguagesContent(
    state: LanguagesUiState,
    onBack: () -> Unit,
    onToggle: (LanguageTag) -> Unit,
    onDownload: () -> Unit,
    onRemove: (LanguageTag) -> Unit,
    onAutoRemove: (Boolean) -> Unit,
    onLookUp: () -> Unit,
    onAbout: () -> Unit,
    onlineVoices: Boolean = false,
    onOnlineVoices: (Boolean) -> Unit = {},
    engine: SpeechEngine = SpeechEngine.Checking,
    onEspeak: (Boolean) -> Unit = {},
    tripCard: @Composable () -> Unit = {}
) {
    var query by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = currentLocale()
    fun List<LanguageModelInfo>.shown(): List<LanguageModelInfo> {
        val byLanguage = associateBy { it.language }
        return filterLanguages(query, map { it.language }.sortedByName(locale), locale).mapNotNull { byLanguage[it] }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(stringResource(R.string.translate_languages)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.languages_back))
                    }
                }
            )
        },
        bottomBar = { if (state.selected.isNotEmpty()) SelectionBar(state, onDownload) }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tripCard()
                }
                SettingsRow(
                    stringResource(R.string.arrival_look_up),
                    subtitle = stringResource(R.string.arrival_look_up_sub),
                    icon = Icons.Filled.MyLocation,
                    onClick = onLookUp
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.languages_intro), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.languages_free, sizeText(state.plan.freeBytes)), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.languages_search)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            val installed = state.installed.shown()
            if (installed.isNotEmpty()) item { SectionHeader(stringResource(R.string.trip_on_phone)) }
            items(installed, key = { it.language.value }) { InstalledRow(it, engine) { removing = it.language.value } }
            item {
                SwitchRow(
                    stringResource(R.string.cleanup_title),
                    state.autoRemove,
                    onAutoRemove,
                    subtitle = stringResource(R.string.cleanup_subtitle)
                )
                SwitchRow(stringResource(R.string.spoken_use_online), onlineVoices, onOnlineVoices)
                // Only to switch it off: it is switched on where it is offered, next to what it means.
                if ((engine as? SpeechEngine.Combined)?.espeakAllowed == true) SwitchRow(stringResource(R.string.espeak_use), true, onEspeak)
            }
            val available = state.available.shown()
            if (available.isNotEmpty()) item { SectionHeader(stringResource(R.string.languages_available)) }
            items(available, key = { it.language.value }) { AvailableRow(it, engine, it.language in state.selected) { onToggle(it.language) } }
            item {
                SettingsRow(
                    stringResource(R.string.about_title),
                    subtitle = stringResource(R.string.about_subtitle),
                    icon = Icons.Filled.Info,
                    onClick = onAbout
                )
            }
            item {
                Text(
                    stringResource(R.string.languages_privacy) + "\n\n" + stringResource(R.string.about_privacy_online),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
    removing?.let { tag ->
        val language = LanguageTag(tag)
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.languages_remove_title, language.name())) },
            text = { Text(stringResource(R.string.languages_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(language)
                    removing = null
                }) { Text(stringResource(R.string.languages_remove_confirm)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.languages_cancel)) } }
        )
    }
}

/** English is part of every language, so it cannot be downloaded or removed on its own. */
private val LanguageModelInfo.isIncluded get() = approximateSizeBytes == 0L

@Composable
private fun LanguageModelInfo.detail(): String = when {
    status == ModelStatus.Downloading -> stringResource(R.string.languages_downloading)
    status == ModelStatus.Failed -> stringResource(R.string.languages_failed)
    isIncluded -> stringResource(R.string.languages_included)
    else -> stringResource(R.string.languages_size, sizeText(approximateSizeBytes ?: 0))
}

/** Whether the language can also be read aloud, so that nobody finds out only after the download. */
@Composable
private fun spokenLabel(language: LanguageTag, engine: SpeechEngine): String? = when (spokenSupport(language, engine)) {
    SpokenSupport.Checking, SpokenSupport.Unknown, SpokenSupport.NeedsApp -> null
    SpokenSupport.Unavailable -> stringResource(R.string.languages_text_only)
    else -> {
        val robotic = ESPEAK_LANGUAGES.any { it.sameLanguageAs(language) } && engine.voices.none { it.source != VoiceSource.Espeak && it.speaks(language) }
        listOfNotNull(stringResource(R.string.trip_spoken), if (robotic) stringResource(R.string.languages_robotic) else null).joinToString(" · ")
    }
}

@Composable
private fun RowText(model: LanguageModelInfo, engine: SpeechEngine, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(model.language.name(), style = MaterialTheme.typography.bodyLarge)
        Text(
            listOfNotNull(model.detail(), spokenLabel(model.language, engine)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InstalledRow(model: LanguageModelInfo, engine: SpeechEngine, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RowText(model, engine, Modifier.weight(1f))
        if (!model.isIncluded) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.languages_remove, model.language.name()))
            }
        }
    }
}

@Composable
private fun AvailableRow(model: LanguageModelInfo, engine: SpeechEngine, selected: Boolean, onToggle: () -> Unit) {
    val enabled = model.status != ModelStatus.Downloading
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox) { onToggle() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        RowText(model, engine, Modifier.weight(1f))
    }
}

@Composable
private fun SelectionBar(state: LanguagesUiState, onDownload: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().padding(16.dp)) {
            val count = state.selected.size
            Text(
                stringResource(R.string.languages_selected, count),
                style = MaterialTheme.typography.titleMedium
            )
            DownloadControls(state.plan, state.network, onDownload)
        }
    }
}
