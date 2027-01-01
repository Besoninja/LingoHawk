package app.unilingo.feature.translate

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.unilingo.core.designsystem.component.ErrorText
import app.unilingo.core.designsystem.component.currentLocale
import app.unilingo.core.domain.DownloadPlan
import app.unilingo.core.domain.NetworkState
import app.unilingo.core.model.LanguageTag

@Composable
internal fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun LanguageTag.name(): String = displayName(currentLocale())

@Composable
internal fun languageNames(languages: List<LanguageTag>): String {
    val names = languages.map { it.name() }
    return if (names.size == 2) stringResource(R.string.download_and, names[0], names[1]) else names.joinToString()
}

@Composable
internal fun DownloadControls(plan: DownloadPlan, network: NetworkState, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    DownloadControls(
        size = stringResource(R.string.download_size, sizeText(plan.bytes), sizeText(plan.freeBytes)),
        fits = plan.fits,
        requiredFreeBytes = plan.requiredFreeBytes,
        network = network,
        label = stringResource(R.string.download_button),
        onDownload = onDownload,
        modifier = modifier
    )
}

/** Size, free storage, connection and the button: the same rules wherever a download starts. */
@Composable
internal fun DownloadControls(
    size: String,
    fits: Boolean,
    requiredFreeBytes: Long,
    network: NetworkState,
    label: String,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(size, style = MaterialTheme.typography.bodyMedium)
        when {
            !fits -> ErrorText(stringResource(R.string.download_no_space, sizeText(requiredFreeBytes)))
            network == NetworkState.Offline -> ErrorText(stringResource(R.string.download_offline))
            network == NetworkState.Metered -> Text(stringResource(R.string.download_metered), style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = onDownload, enabled = fits && network != NetworkState.Offline, modifier = Modifier.fillMaxWidth()) {
            Text(if (network == NetworkState.Metered) stringResource(R.string.download_button_metered) else label)
        }
    }
}

@Composable
internal fun DownloadRunning(languages: List<LanguageTag>, network: NetworkState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (network ==
                NetworkState.Offline
            ) {
                stringResource(R.string.download_waiting)
            } else {
                stringResource(R.string.download_running, languageNames(languages))
            },
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
