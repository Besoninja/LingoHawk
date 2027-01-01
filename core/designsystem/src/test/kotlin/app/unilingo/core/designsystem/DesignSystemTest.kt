package app.unilingo.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.unilingo.core.designsystem.component.ChoiceDialog
import app.unilingo.core.designsystem.component.ErrorText
import app.unilingo.core.designsystem.component.ScreenTitle
import app.unilingo.core.designsystem.component.SectionHeader
import app.unilingo.core.designsystem.component.TimeFormat
import app.unilingo.core.designsystem.theme.UnilingoTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun choiceDialogsSayWhichOptionIsSelected() {
        compose.setContent {
            UnilingoTheme { ChoiceDialog("Theme", listOf(1 to "Light", 2 to "Dark"), 2, onSelect = {}, onDismiss = {}, dismissLabel = "Cancel") }
        }
        compose.onNodeWithText("Dark").assertIsSelected()
        compose.onNodeWithText("Light").assertIsNotSelected()
    }

    @Test
    fun titlesAreHeadings() {
        compose.setContent {
            UnilingoTheme {
                Column {
                    ScreenTitle("Settings")
                    SectionHeader("Privacy")
                }
            }
        }
        compose.onNodeWithText("Settings").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Privacy").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun errorsAreReadOutWhenTheyAppear() {
        compose.setContent { UnilingoTheme { ErrorText("Sign-in failed") } }
        compose.onNodeWithText("Sign-in failed").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
    }
}

class FormattingTest {
    @Test
    fun listLabelUsesTimeTodayAndYesterdayLabel() {
        val now = Instant.parse("2026-12-04T15:00:00Z")
        val zone = ZoneOffset.UTC
        assertTrue(TimeFormat.listLabel(Instant.parse("2026-12-04T09:30:00Z"), now, "Yesterday", zone, Locale.UK).contains("09:30"))
        assertEquals("Yesterday", TimeFormat.listLabel(Instant.parse("2026-12-03T09:30:00Z"), now, "Yesterday", zone, Locale.UK))
        assertEquals("Mon", TimeFormat.listLabel(Instant.parse("2026-11-30T09:30:00Z"), now, "Yesterday", zone, Locale.UK))
    }

    @Test
    fun dayLabel() {
        val today = LocalDate.of(2026, 12, 4)
        assertEquals("Today", TimeFormat.dayLabel(today, today, "Today", "Yesterday"))
        assertEquals("Yesterday", TimeFormat.dayLabel(today.minusDays(1), today, "Today", "Yesterday"))
    }
}
