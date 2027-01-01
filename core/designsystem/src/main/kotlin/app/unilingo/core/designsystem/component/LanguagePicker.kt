package app.unilingo.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import app.unilingo.core.model.LanguageTag
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** One row of [LanguageList]: the language in the reader's locale plus its own name. */
@Composable
private fun LanguageRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun currentLocale(): Locale {
    val configuration = LocalConfiguration.current
    return ConfigurationCompat.getLocales(configuration)[0] ?: Locale.ROOT
}

/** In the alphabetical order of [locale], where for example Č does not come after Z. */
fun List<LanguageTag>.sortedByName(locale: Locale): List<LanguageTag> = Collator.getInstance(locale).let { order ->
    sortedWith { a, b -> order.compare(a.displayName(locale), b.displayName(locale)) }
}

private val ACCENTS = Regex("\\p{Mn}+")

private fun String.simplified() = Normalizer.normalize(this, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase(Locale.ROOT)

/** Filters languages by local, native or English name. Accents may be left out. */
fun filterLanguages(query: String, languages: List<LanguageTag>, locale: Locale): List<LanguageTag> {
    val q = query.trim().simplified()
    if (q.isEmpty()) return languages
    return languages.filter {
        listOf(it.displayName(locale), it.nativeName(), it.displayName(Locale.ENGLISH)).any { name -> q in name.simplified() } || it.value.equals(q, true)
    }
}

/**
 * Searchable language list. [nullOption] adds a leading entry such as "Automatic" or "Use my
 * default" that selects `null`.
 */
@Composable
fun LanguageList(
    languages: List<LanguageTag>,
    selected: LanguageTag?,
    onSelect: (LanguageTag?) -> Unit,
    modifier: Modifier = Modifier,
    nullOption: String? = null,
    searchLabel: String = "Search languages"
) {
    val locale = currentLocale()
    var query by rememberSaveable { mutableStateOf("") }
    val sorted = remember(languages, locale) { languages.sortedByName(locale) }
    val filtered = remember(query, sorted, locale) { filterLanguages(query, sorted, locale) }
    Column(modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(searchLabel) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
        LazyColumn {
            if (nullOption != null && query.isBlank()) {
                item { LanguageRow(nullOption, null, selected == null) { onSelect(null) } }
            }
            items(filtered, key = { it.value }) { lang ->
                val native = lang.nativeName()
                val local = lang.displayName(locale)
                LanguageRow(local, native.takeIf { it != local }, lang == selected) { onSelect(lang) }
            }
        }
    }
}

@Composable
fun LanguagePickerDialog(
    title: String,
    languages: List<LanguageTag>,
    selected: LanguageTag?,
    onSelect: (LanguageTag?) -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String,
    nullOption: String? = null,
    searchLabel: String = "Search languages"
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LanguageList(
                languages = languages,
                selected = selected,
                onSelect = {
                    onSelect(it)
                    onDismiss()
                },
                nullOption = nullOption,
                searchLabel = searchLabel,
                modifier = Modifier.heightIn(max = 420.dp)
            )
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}

/** Simple single-choice dialog for small option sets (theme, display mode, lock-screen privacy). */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}
