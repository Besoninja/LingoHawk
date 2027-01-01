package app.unilingo.feature.translate

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unilingo.core.designsystem.component.ErrorText
import app.unilingo.core.designsystem.component.ScreenTitle
import app.unilingo.core.designsystem.component.currentLocale
import app.unilingo.core.designsystem.component.sortedByName
import app.unilingo.core.domain.VoicePackFailure
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.model.LanguageTag

/** Asks for the microphone only when the user taps to speak, and stops listening when the screen is left. */
@Composable
internal fun VoiceBar(language: LanguageTag, state: VoiceUiState, onStart: () -> Unit, onStop: () -> Unit, onPack: () -> Unit, onLeft: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) onStart()
    }
    LifecycleStartEffect(Unit) {
        onStopOrDispose { if (activity?.isChangingConfigurations != true) onLeft() }
    }
    VoiceBarContent(
        language,
        state,
        denied,
        onStart = {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                denied = false
                onStart()
            } else {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onStop = onStop,
        onPack = onPack
    )
}

@Composable
internal fun VoiceBarContent(
    language: LanguageTag,
    state: VoiceUiState,
    microphoneDenied: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPack: () -> Unit
) {
    when {
        !state.pack.covers(language) -> Note(stringResource(R.string.voice_no_language, language.name()))
        !state.phoneSupported -> Note(stringResource(R.string.voice_no_phone))
        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val status = state.status) {
                null -> Unit
                VoicePackStatus.Installed -> {
                    SpeakButton(language, state.phase, onStart, onStop)
                    if (state.pack.isWeakIn(language)) Note(stringResource(R.string.voice_weak, language.name()))
                }
                VoicePackStatus.NotInstalled, is VoicePackStatus.Failed -> PackButton(stringResource(R.string.voice_get), onPack)
                VoicePackStatus.Checking -> PackButton(stringResource(R.string.voice_pack_checking), onPack)
                is VoicePackStatus.Downloading ->
                    PackButton(stringResource(R.string.voice_pack_progress, (100 * status.bytes / state.pack.bytes).toInt()), onPack)
            }
            when {
                microphoneDenied -> ErrorText(stringResource(R.string.voice_no_permission))
                state.problem == VoiceProblem.NothingHeard -> ErrorText(stringResource(R.string.voice_nothing_heard))
                state.problem == VoiceProblem.Failed -> ErrorText(stringResource(R.string.voice_failed))
            }
        }
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun PackButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { IconAndText(Icons.Filled.Mic, text) }
}

@Composable
private fun SpeakButton(language: LanguageTag, phase: VoicePhase, onStart: () -> Unit, onStop: () -> Unit) {
    when (phase) {
        VoicePhase.Idle -> Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
            IconAndText(Icons.Filled.Mic, stringResource(R.string.voice_speak, language.name()))
        }
        VoicePhase.Listening -> Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            modifier = Modifier.fillMaxWidth()
        ) { IconAndText(Icons.Filled.Stop, stringResource(R.string.voice_done)) }
        VoicePhase.Recognising -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.voice_recognising), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun IconAndText(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Text(text, modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
}

@Composable
fun VoicePackScreen(onBack: () -> Unit, viewModel: VoicePackViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }
    VoicePackContent(state, onBack, viewModel::download, viewModel::cancel, viewModel::remove)
}

private const val MB = 1_000_000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoicePackContent(state: VoicePackUiState, onBack: () -> Unit, onDownload: () -> Unit, onCancel: () -> Unit, onRemove: () -> Unit) {
    val locale = currentLocale()
    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(stringResource(R.string.voice_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.languages_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.voice_intro), style = MaterialTheme.typography.bodyLarge)
            if (state.phoneSupported) PackStatus(state, onDownload, onCancel, onRemove) else Text(stringResource(R.string.voice_no_phone))
            val names = state.pack.languages.sortedByName(locale).map { it.displayName(locale) }
            Text(stringResource(R.string.voice_covers, names.size, names.joinToString()), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.voice_privacy), style = small, color = muted)
            Text(stringResource(R.string.voice_credit), style = small, color = muted)
        }
    }
}

@Composable
private fun PackStatus(state: VoicePackUiState, onDownload: () -> Unit, onCancel: () -> Unit, onRemove: () -> Unit) {
    val megabytes = (state.pack.bytes / MB).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val status = state.status) {
            null -> Unit
            VoicePackStatus.NotInstalled, is VoicePackStatus.Failed -> {
                if (status is VoicePackStatus.Failed) {
                    ErrorText(
                        stringResource(
                            when (status.reason) {
                                VoicePackFailure.Download -> R.string.download_failed
                                VoicePackFailure.Storage -> R.string.voice_failed_storage
                                VoicePackFailure.Damaged -> R.string.voice_failed_damaged
                            }
                        )
                    )
                }
                Text(stringResource(R.string.voice_sizes, megabytes), style = MaterialTheme.typography.titleMedium)
                DownloadControls(
                    size = stringResource(R.string.voice_space, sizeText(state.pack.requiredFreeBytes), sizeText(state.freeBytes)),
                    fits = state.fits,
                    requiredFreeBytes = state.pack.requiredFreeBytes,
                    network = state.network,
                    label = stringResource(R.string.voice_download),
                    onDownload = onDownload
                )
            }
            is VoicePackStatus.Downloading -> {
                val text = if (status.waiting) R.string.voice_waiting else R.string.voice_downloading
                Text(stringResource(text, (status.bytes / MB).toInt(), megabytes), style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(progress = { status.bytes.toFloat() / state.pack.bytes }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.voice_background), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.download_cancel)) }
            }
            VoicePackStatus.Checking -> {
                Text(
                    stringResource(R.string.voice_checking),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            VoicePackStatus.Installed -> Installed(megabytes, onRemove)
        }
    }
}

@Composable
private fun Installed(megabytes: Int, onRemove: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.voice_installed, megabytes), style = MaterialTheme.typography.titleMedium)
    OutlinedButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.voice_remove)) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.voice_remove_title)) },
            text = { Text(stringResource(R.string.languages_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    onRemove()
                }) { Text(stringResource(R.string.languages_remove_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.languages_cancel)) } }
        )
    }
}
