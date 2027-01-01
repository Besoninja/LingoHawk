package app.unilingo.feature.translate

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.unilingo.core.designsystem.component.LanguagePickerDialog
import app.unilingo.core.designsystem.component.currentLocale
import app.unilingo.core.domain.ESPEAK_APP
import app.unilingo.core.domain.GOOGLE_SPEECH_APP
import app.unilingo.core.domain.SpokenSupport
import app.unilingo.core.domain.VoicePackStatus
import app.unilingo.core.domain.ownVoice
import app.unilingo.core.domain.voices
import app.unilingo.core.model.LanguageTag
import java.util.Locale

@Composable
private fun countryName(code: String): String = Locale.Builder().setRegion(code).build().getDisplayCountry(currentLocale())

/** Opens Google's list of voices, or its page in the Play Store if the phone does not have the speech app. */
internal fun openVoiceDownloads(context: Context): Boolean =
    openVoiceSettings(context) ||
        context.opens(Intent(Intent.ACTION_VIEW, "market://details?id=$GOOGLE_SPEECH_APP".toUri()).setPackage("com.android.vending"))

private val voiceSettings get() = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(GOOGLE_SPEECH_APP)

internal fun hasVoiceSettings(context: Context): Boolean = voiceSettings.resolveActivity(context.packageManager) != null

/** Coming back from there says nothing about success, so the voices are read again when the screen is shown. */
internal fun openVoiceSettings(context: Context): Boolean = context.opens(voiceSettings)

internal fun openEspeakInStore(context: Context): Boolean =
    context.opens(Intent(Intent.ACTION_VIEW, "market://details?id=$ESPEAK_APP".toUri()).setPackage("com.android.vending"))

/** It unpacks its voices the first time it is opened. */
internal fun openEspeak(context: Context): Boolean = context.packageManager.getLaunchIntentForPackage(ESPEAK_APP)?.let(context::opens) ?: false

private fun Context.opens(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    // The screen exists but is closed to other apps.
    false
}

@Composable
private fun Notice(text: String, actions: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { actions() }
        }
    }
}

/** "You seem to be in Germany": asked once per country, and only a suggestion. */
@Composable
internal fun ArrivalNotice(arrival: Arrival, onAccept: () -> Unit, onDismiss: (() -> Unit)?) {
    val language = arrival.language.name()
    Notice(stringResource(R.string.arrival_question, countryName(arrival.country), language)) {
        if (onDismiss != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.arrival_no)) }
        Button(onClick = onAccept) { Text(stringResource(R.string.arrival_yes, language)) }
    }
}

@Composable
internal fun RemovedNotice(removed: List<LanguageTag>, onSeen: () -> Unit) {
    Notice(stringResource(R.string.removed_notice, languageNames(removed))) {
        TextButton(onClick = onSeen) { Text(stringResource(R.string.travel_ok)) }
    }
}

/** The dialogs behind "Suggest the language here", including why and how the location is used. */
@Composable
internal fun LookUpDialogs(state: LookUp, onAccept: (Arrival) -> Unit, onLocate: () -> Unit, onRefused: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onLocate() else onRefused() }
    when (state) {
        LookUp.Idle -> Unit
        LookUp.NeedsLocation -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.location_title)) },
            text = { Text(stringResource(R.string.location_text)) },
            confirmButton = {
                TextButton(onClick = {
                    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        onLocate()
                    } else {
                        permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                }) { Text(stringResource(R.string.location_use)) }
            },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.languages_cancel)) } }
        )
        LookUp.Locating -> AlertDialog(
            onDismissRequest = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.location_working))
                }
            },
            confirmButton = {}
        )
        is LookUp.Found -> {
            val language = state.arrival.language.name()
            AlertDialog(
                onDismissRequest = onClose,
                text = { Text(stringResource(R.string.arrival_question, countryName(state.arrival.country), language)) },
                confirmButton = { TextButton(onClick = { onAccept(state.arrival) }) { Text(stringResource(R.string.arrival_yes, language)) } },
                dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.arrival_no)) } }
            )
        }
        is LookUp.AlreadySet ->
            Message(stringResource(R.string.arrival_already, countryName(state.arrival.country), state.arrival.language.name()), onClose)
        is LookUp.NoLanguage -> Message(stringResource(R.string.arrival_no_language, countryName(state.country)), onClose)
        LookUp.LocationOff -> Message(stringResource(R.string.location_off), onClose)
        LookUp.Failed -> Message(stringResource(R.string.location_failed), onClose)
    }
}

@Composable
private fun Message(text: String, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.travel_ok)) } }
)

/** Nothing left to fetch: the voice is there, or there is none to have offline. */
private val COMPLETE = setOf(SpokenSupport.Ready, SpokenSupport.OnlineOnly, SpokenSupport.Unavailable)

/** What is on the phone for the current destination, and what can still be fetched before the trip. */
@Composable
internal fun TripCard(trip: TripReadiness, onDownload: () -> Unit, onVoicePack: () -> Unit, speech: SpokenUiState, voices: SpokenActions) {
    val name = trip.destination.name()
    val complete = trip.missing == null &&
        trip.voiceInput != VoiceReadiness.Available &&
        trip.voiceInput != VoiceReadiness.InProgress &&
        trip.spoken in COMPLETE
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(if (complete) R.string.trip_ready else R.string.trip_title, name),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Item(
                if (trip.missing == null) Icons.Filled.CheckCircle else Icons.Filled.Download,
                stringResource(R.string.trip_text),
                stringResource(
                    when {
                        trip.missing == null -> R.string.trip_on_phone
                        trip.downloading -> R.string.languages_downloading
                        else -> R.string.trip_missing
                    }
                )
            )
            if (trip.missing != null && !trip.downloading) DownloadControls(trip.missing, trip.network, onDownload)
            when (trip.voiceInput) {
                VoiceReadiness.Ready -> Item(Icons.Filled.CheckCircle, stringResource(R.string.voice_title), stringResource(R.string.trip_on_phone))
                VoiceReadiness.Available ->
                    Item(Icons.Filled.Download, stringResource(R.string.voice_title), stringResource(R.string.trip_optional), onVoicePack)
                VoiceReadiness.InProgress ->
                    Item(Icons.Filled.Download, stringResource(R.string.voice_title), stringResource(R.string.languages_downloading), onVoicePack)
                VoiceReadiness.Unavailable ->
                    Item(Icons.Filled.RemoveCircleOutline, stringResource(R.string.voice_title), stringResource(R.string.trip_unavailable, name))
            }
            val spoken = stringResource(R.string.trip_spoken)
            val message = spokenMessage(trip.destination, trip.spoken, speech) ?: stringResource(R.string.trip_on_phone)
            val own = ownVoice(trip.destination, speech.engine.voices)
            val running = speech.downloads[trip.destination] == VoiceDownload.Running ||
                own?.download is VoicePackStatus.Downloading ||
                own?.download == VoicePackStatus.Checking
            when (trip.spoken) {
                SpokenSupport.Ready -> Item(Icons.Filled.CheckCircle, spoken, message)
                SpokenSupport.NeedsApp -> Item(Icons.Filled.Download, spoken, stringResource(R.string.trip_optional), voices.onGetApp)
                SpokenSupport.NeedsDownload, SpokenSupport.NeedsDownloadOrOnline -> {
                    val untouched = own == null && trip.destination !in speech.downloads && speech.online
                    val detail = if (untouched) stringResource(R.string.trip_optional) else message
                    Item(Icons.Filled.Download, spoken, detail, voices.onGetVoice.takeIf { speech.online && !running })
                }
                SpokenSupport.Unknown -> Item(Icons.Filled.Refresh, spoken, message, voices.onRetry)
                SpokenSupport.Checking -> Item(Icons.Filled.Refresh, spoken, message)
                SpokenSupport.GetEspeak -> Item(Icons.Filled.Download, spoken, message, voices.onGetEspeak.takeIf { speech.online })
                SpokenSupport.AllowEspeak -> Item(Icons.Filled.Download, spoken, message, voices.onUseEspeak)
                SpokenSupport.OpenEspeak -> Item(Icons.Filled.Refresh, spoken, stringResource(R.string.espeak_setup), voices.onOpenEspeak)
                SpokenSupport.OnlineOnly -> Item(Icons.Filled.RemoveCircleOutline, spoken, message)
                SpokenSupport.Unavailable -> Item(Icons.Filled.RemoveCircleOutline, spoken, stringResource(R.string.trip_unavailable, name))
            }
        }
    }
}

@Composable
private fun Item(icon: ImageVector, title: String, detail: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The user's own language, which decides what is suggested and in which direction the app starts. */
@Composable
internal fun MineRow(mine: LanguageTag, supported: List<LanguageTag>, onSelect: (LanguageTag) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.setup_mine), style = MaterialTheme.typography.bodyLarge)
            Text(mine.name(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (picking) {
        LanguagePickerDialog(
            title = stringResource(R.string.setup_mine),
            languages = supported,
            selected = mine,
            onSelect = { it?.let(onSelect) },
            onDismiss = { picking = false },
            dismissLabel = stringResource(R.string.languages_cancel),
            searchLabel = stringResource(R.string.languages_search)
        )
    }
}
