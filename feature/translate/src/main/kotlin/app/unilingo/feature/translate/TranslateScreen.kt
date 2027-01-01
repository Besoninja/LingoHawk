package app.unilingo.feature.translate

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unilingo.core.designsystem.component.ErrorText
import app.unilingo.core.designsystem.component.LanguagePickerDialog
import app.unilingo.core.designsystem.component.ScreenTitle
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.launch

internal class TranslateActions(
    val onText: (String) -> Unit = {},
    val onFrom: (LanguageTag) -> Unit = {},
    val onTo: (LanguageTag) -> Unit = {},
    val onSwap: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onDownload: () -> Unit = {},
    val onLanguages: () -> Unit = {},
    val onCheck: () -> Unit = {}
)

@Composable
fun TranslateScreen(
    onLanguages: () -> Unit,
    onVoicePack: () -> Unit,
    viewModel: TranslateViewModel = hiltViewModel(),
    voice: VoiceViewModel = hiltViewModel(),
    spoken: SpokenViewModel = hiltViewModel(),
    travel: TravelViewModel = hiltViewModel()
) {
    val spokenState by spoken.state.collectAsStateWithLifecycle()
    SpokenLifecycle(spoken::shown, spoken::left)
    val travelState by travel.state.collectAsStateWithLifecycle()
    val voiceState by voice.state.collectAsStateWithLifecycle()
    LaunchedEffect(voiceState.heard) {
        voiceState.heard?.let {
            viewModel.setText(it)
            voice.heardTaken()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val text by viewModel.text.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshStorage()
        travel.refresh()
        onPauseOrDispose { }
    }
    state?.let {
        TranslateContent(
            it,
            text,
            TranslateActions(
                {
                    spoken.stop()
                    viewModel.setText(it)
                },
                { language ->
                    spoken.stop()
                    voice.cancel()
                    viewModel.setFrom(language)
                },
                { language ->
                    spoken.stop()
                    voice.cancel()
                    viewModel.setTo(language)
                },
                {
                    spoken.stop()
                    voice.cancel()
                    viewModel.swap()
                },
                viewModel::retry,
                viewModel::download,
                onLanguages,
                viewModel::checkMeaning
            ),
            notices = {
                travelState.arrival?.let { a -> ArrivalNotice(a, { travel.accept(a) }, { travel.dismiss(a) }) }
                if (travelState.removed.isNotEmpty()) RemovedNotice(travelState.removed, travel::removedSeen)
            },
            voiceBar = {
                // The microphone must not hear the phone's own voice.
                val start = {
                    spoken.stop()
                    voice.start()
                }
                VoiceBar(it.from, voiceState, start, voice::stop, onVoicePack, voice::left)
            },
            spokenBar = { done ->
                SpokenBar(done.to, spokenState, spoken, done.translation)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranslateContent(
    state: TranslateUiState,
    text: String,
    actions: TranslateActions,
    notices: @Composable () -> Unit = {},
    voiceBar: @Composable () -> Unit = {},
    spokenBar: @Composable (TranslationResult.Done) -> Unit = {}
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(stringResource(R.string.translate_title)) },
                actions = {
                    IconButton(onClick = actions.onLanguages) {
                        Icon(Icons.Filled.Language, contentDescription = stringResource(R.string.translate_languages))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            notices()
            LanguageBar(state, actions)
            // Above the text, so the button stays in place when the text grows.
            voiceBar()
            OutlinedTextField(
                value = text,
                onValueChange = actions.onText,
                label = { Text(stringResource(R.string.translate_input, state.from.name())) },
                trailingIcon = if (text.isEmpty()) {
                    null
                } else {
                    {
                        IconButton(onClick = { actions.onText("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.translate_clear))
                        }
                    }
                },
                textStyle = MaterialTheme.typography.titleLarge.inLanguage(state.from),
                // Enter closes the keyboard, which otherwise covers the translation and its buttons.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )
            val download = state.download
            if (download != null) DownloadCard(download, actions.onDownload) else ResultArea(state, actions, spokenBar)
        }
    }
}

/** Follows the text's own direction, and tells screen readers which language to speak. */
private fun TextStyle.inLanguage(language: LanguageTag) = copy(textDirection = TextDirection.Content, localeList = LocaleList(language.value))

private enum class Side { None, From, To }

@Composable
private fun LanguageBar(state: TranslateUiState, actions: TranslateActions) {
    var picking by rememberSaveable { mutableStateOf(Side.None) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val from = state.from.name()
        val to = state.to.name()
        val fromLabel = stringResource(R.string.translate_from, from)
        val toLabel = stringResource(R.string.translate_to, to)
        FilledTonalButton(onClick = { picking = Side.From }, modifier = Modifier.weight(1f).semantics { contentDescription = fromLabel }) {
            Text(from, textAlign = TextAlign.Center)
        }
        IconButton(onClick = actions.onSwap) { Icon(Icons.Filled.SwapHoriz, contentDescription = stringResource(R.string.translate_swap)) }
        FilledTonalButton(onClick = { picking = Side.To }, modifier = Modifier.weight(1f).semantics { contentDescription = toLabel }) {
            Text(to, textAlign = TextAlign.Center)
        }
    }
    if (picking != Side.None) {
        val isFrom = picking == Side.From
        LanguagePickerDialog(
            title = stringResource(if (isFrom) R.string.translate_pick_from else R.string.translate_pick_to),
            languages = state.supported,
            selected = if (isFrom) state.from else state.to,
            onSelect = { it?.let(if (isFrom) actions.onFrom else actions.onTo) },
            onDismiss = { picking = Side.None },
            dismissLabel = stringResource(R.string.languages_cancel),
            searchLabel = stringResource(R.string.languages_search)
        )
    }
}

@Composable
private fun DownloadCard(prompt: DownloadPrompt, onDownload: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val languages = prompt.plan.languages
            if (prompt.status == DownloadStatus.Running) {
                DownloadRunning(languages, prompt.network)
            } else {
                Text(
                    stringResource(R.string.download_title, languageNames(languages)),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() }
                )
                Text(stringResource(R.string.download_works_offline), style = MaterialTheme.typography.bodyMedium)
                if (prompt.status == DownloadStatus.Failed) ErrorText(stringResource(R.string.download_failed))
                DownloadControls(prompt.plan, prompt.network, onDownload)
            }
        }
    }
}

@Composable
private fun ResultArea(state: TranslateUiState, actions: TranslateActions, spokenBar: @Composable (TranslationResult.Done) -> Unit) {
    val result = state.result
    when (result) {
        TranslationResult.None -> Unit
        TranslationResult.Working -> Text(stringResource(R.string.translate_working), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TranslationResult.Failed -> Column {
            ErrorText(stringResource(R.string.translate_failed))
            TextButton(onClick = actions.onRetry) { Text(stringResource(R.string.translate_retry)) }
        }
        is TranslationResult.Done -> ResultCard(result, state.check, actions.onCheck) { spokenBar(result) }
    }
    if (result is TranslationResult.Done) {
        Text(
            stringResource(R.string.translate_disclaimer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ResultCard(result: TranslationResult.Done, check: MeaningCheck?, onCheck: () -> Unit, spokenBar: @Composable () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.translate_original, result.from.name()), style = MaterialTheme.typography.labelLarge)
            SelectionContainer {
                Text(result.original, style = MaterialTheme.typography.bodyLarge.inLanguage(result.from), modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.translate_result, result.to.name()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("", result.translation).toClipEntry()) } }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.translate_copy))
                }
            }
            SelectionContainer {
                Text(
                    result.translation,
                    style = MaterialTheme.typography.headlineSmall.inLanguage(result.to),
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            spokenBar()
            MeaningCheckArea(result, check, onCheck)
        }
    }
}

/** For users who cannot read the other language: a large button that shows what the translation says. */
@Composable
private fun MeaningCheckArea(result: TranslationResult.Done, check: MeaningCheck?, onCheck: () -> Unit) {
    val text = check?.text
    if (text == null) {
        if (check?.failed == true) ErrorText(stringResource(R.string.check_failed))
        // A colour of its own: in the quiet button style it was overlooked.
        Button(
            onClick = onCheck,
            enabled = check == null || check.failed,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        ) { IconAndText(Icons.Filled.Translate, stringResource(R.string.check_button, result.from.name())) }
        return
    }
    HorizontalDivider()
    Text(
        stringResource(R.string.check_result, result.from.name()),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    SelectionContainer {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.inLanguage(result.from),
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
    Note(stringResource(R.string.check_help))
}
