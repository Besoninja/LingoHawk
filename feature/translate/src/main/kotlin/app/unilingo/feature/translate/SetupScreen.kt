package app.unilingo.feature.translate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unilingo.core.designsystem.component.LanguagePickerDialog
import app.unilingo.core.model.LanguageTag

@Composable
fun SetupScreen(viewModel: SetupViewModel = hiltViewModel(), travel: TravelViewModel = hiltViewModel()) {
    val state by travel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(travel) {
        travel.refresh()
        onPauseOrDispose { }
    }
    SetupContent(viewModel.supported, viewModel.suggested, state.arrival, travel::lookUp, onDone = { mine, destination ->
        state.arrival?.takeIf { it.language == destination }?.let(travel::dismiss)
        viewModel.save(mine, destination)
    }) { onLanguage ->
        LookUpDialogs(
            state.lookUp,
            onAccept = {
                onLanguage(it.language)
                travel.accept(it)
            },
            onLocate = travel::locate,
            onRefused = travel::locationRefused,
            onClose = travel::closeLookUp
        )
    }
}

private enum class Picker { None, First, Second }

@Composable
internal fun SetupContent(
    supported: List<LanguageTag>,
    suggested: LanguageTag?,
    arrival: Arrival?,
    onLookUp: (LanguageTag?) -> Unit,
    onDone: (LanguageTag, LanguageTag) -> Unit,
    lookUpDialogs: @Composable (onLanguage: (LanguageTag) -> Unit) -> Unit = {}
) {
    var mineTag by rememberSaveable { mutableStateOf(suggested?.value) }
    var destinationTag by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf(Picker.None) }
    val mine = mineTag?.let(::LanguageTag)
    val destination = destinationTag?.let(::LanguageTag)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge)
            LanguageField(stringResource(R.string.setup_mine), mine) { picker = Picker.First }
            LanguageField(stringResource(R.string.setup_destination), destination) { picker = Picker.Second }
            // The user may already be there: suggest, but never choose for them.
            if (destination == null) {
                if (arrival != null && arrival.language != mine) {
                    ArrivalNotice(arrival, { destinationTag = arrival.language.value }, null)
                } else {
                    TextButton(onClick = { onLookUp(mine) }) { Text(stringResource(R.string.arrival_look_up)) }
                }
            }
            lookUpDialogs { if (it != mine) destinationTag = it.value }
            Button(
                onClick = { if (mine != null && destination != null) onDone(mine, destination) },
                enabled = mine != null && destination != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.setup_continue)) }
        }
    }
    if (picker != Picker.None) {
        val first = picker == Picker.First
        LanguagePickerDialog(
            title = stringResource(if (first) R.string.setup_mine else R.string.setup_destination),
            languages = supported.filter { it != if (first) destination else mine },
            selected = if (first) mine else destination,
            onSelect = { if (first) mineTag = it?.value else destinationTag = it?.value },
            onDismiss = { picker = Picker.None },
            dismissLabel = stringResource(R.string.languages_cancel),
            searchLabel = stringResource(R.string.languages_search)
        )
    }
}

@Composable
private fun LanguageField(label: String, language: LanguageTag?, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(language?.name() ?: stringResource(R.string.setup_choose), style = MaterialTheme.typography.titleLarge)
        }
    }
}
