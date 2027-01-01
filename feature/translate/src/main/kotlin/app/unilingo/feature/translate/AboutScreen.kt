package app.unilingo.feature.translate

import androidx.activity.compose.BackHandler
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.unilingo.core.designsystem.component.ScreenTitle
import app.unilingo.core.designsystem.component.SectionHeader
import app.unilingo.core.designsystem.component.SettingsRow

private const val PRIVACY_POLICY = "https://besoninja.github.io/LingoHawk/privacy.html"
private const val SOURCE_CODE = "https://github.com/Besoninja/LingoHawk"

private enum class Licence(@RawRes val text: Int, val title: String) {
    Gpl(R.raw.licence_gpl, "GNU GPL 3.0"),
    Apache(R.raw.licence_apache, "Apache License 2.0"),
    Mit(R.raw.licence_mit, "MIT License")
}

private class Component(val name: String, val holder: String, val licence: Licence?)

/** Everything shipped in the app, grouped by project. Names are not translated. */
private val COMPONENTS = listOf(
    Component("AndroidX, Jetpack Compose, WorkManager", "The Android Open Source Project", Licence.Apache),
    Component("Kotlin, kotlinx.coroutines, kotlinx.serialization", "JetBrains s.r.o. and contributors", Licence.Apache),
    Component("Dagger, Hilt, Guava", "Google LLC and The Dagger Authors", Licence.Apache),
    Component("sherpa-onnx", "Xiaomi Corporation and the k2-fsa project", Licence.Apache),
    Component("ONNX Runtime", "Microsoft Corporation", Licence.Mit),
    Component("OkHttp, Okio", "Square, Inc.", Licence.Apache),
    Component("Java Native Access (JNA)", "Timothy Wall and contributors", Licence.Apache),
    Component("ML Kit, Google Play services", "Google LLC, under Google's own terms", null)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(version: String, onBack: () -> Unit) {
    var reading by rememberSaveable { mutableStateOf<Licence?>(null) }
    val licence = reading
    val back = { if (licence != null) reading = null else onBack() }
    BackHandler(enabled = licence != null) { reading = null }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(licence?.title ?: stringResource(R.string.about_title)) },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.languages_back))
                    }
                }
            )
        }
    ) { padding ->
        if (licence != null) {
            val resources = LocalResources.current
            // Paragraph by paragraph: the longest text is far too large for one Text.
            val paragraphs = remember(licence) { resources.openRawResource(licence.text).bufferedReader().use { it.readText() }.split(Regex("\\n\\s*\\n")) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            }
        } else {
            val browser = LocalUriHandler.current
            // A phone without a browser: the address is still on the screen.
            val open: (String) -> Unit = { url -> runCatching { browser.openUri(url) } }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item { Body(stringResource(R.string.about_version, version)) }
                item { Body(stringResource(R.string.about_text)) }
                item { Body(stringResource(R.string.translate_disclaimer)) }
                item { SectionHeader(stringResource(R.string.about_privacy)) }
                item { Body(stringResource(R.string.about_privacy_text)) }
                item { Body(stringResource(R.string.languages_privacy)) }
                item { Body(stringResource(R.string.about_privacy_online)) }
                item { LinkRow(stringResource(R.string.about_privacy), PRIVACY_POLICY, open) }
                item { SectionHeader(stringResource(R.string.about_licences)) }
                item { SettingsRow("LingoHawk", subtitle = Licence.Gpl.title, onClick = { reading = Licence.Gpl }) }
                item { LinkRow("GitHub", SOURCE_CODE, open) }
                item { Body(stringResource(R.string.voice_credit)) }
                item { Body(stringResource(R.string.own_voices_credit)) }
                items(COMPONENTS) { c ->
                    SettingsRow(
                        c.name,
                        subtitle = listOfNotNull(c.holder, c.licence?.title).joinToString("\n"),
                        onClick = c.licence?.let { { reading = it } }
                    )
                }
            }
        }
    }
}

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

@Composable
private fun LinkRow(title: String, url: String, open: (String) -> Unit) =
    SettingsRow(title, subtitle = url.removePrefix("https://"), onClick = { open(url) })
