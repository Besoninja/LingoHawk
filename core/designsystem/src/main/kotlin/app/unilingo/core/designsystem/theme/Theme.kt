package app.unilingo.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Deep indigo with a warm coral accent.
private val Indigo10 = Color(0xFF0E1046)
private val Indigo20 = Color(0xFF1E2478)
private val Indigo40 = Color(0xFF3D46C9)
private val Indigo80 = Color(0xFFBEC2FF)
private val Indigo90 = Color(0xFFE0E0FF)
private val Coral40 = Color(0xFFB3402A)
private val Coral80 = Color(0xFFFFB4A3)
private val Coral90 = Color(0xFFFFDAD2)
private val Neutral10 = Color(0xFF1B1B21)
private val Neutral12 = Color(0xFF1F1F26)
private val Neutral17 = Color(0xFF292931)
private val Neutral95 = Color(0xFFF3F2FA)
private val Neutral98 = Color(0xFFFBF8FF)

private val LightColors = lightColorScheme(
    primary = Indigo40,
    onPrimary = Color.White,
    primaryContainer = Indigo90,
    onPrimaryContainer = Indigo10,
    secondary = Coral40,
    onSecondary = Color.White,
    secondaryContainer = Coral90,
    background = Neutral98,
    surface = Neutral98,
    surfaceContainer = Neutral95
)

private val DarkColors = darkColorScheme(
    primary = Indigo80,
    onPrimary = Indigo20,
    primaryContainer = Indigo20,
    onPrimaryContainer = Indigo90,
    secondary = Coral80,
    background = Neutral10,
    surface = Neutral10,
    surfaceContainer = Neutral17
)

/** Messaging-specific colours not covered by the Material colour scheme. */
@Immutable
data class ChatColors(
    val outgoingBubble: Color,
    val onOutgoingBubble: Color,
    val incomingBubble: Color,
    val onIncomingBubble: Color,
    val translationAccent: Color,
    val readReceipt: Color,
    val warning: Color,
    val onWarning: Color
)

private fun chatColors(scheme: ColorScheme, dark: Boolean) = ChatColors(
    outgoingBubble = scheme.primaryContainer,
    onOutgoingBubble = scheme.onPrimaryContainer,
    incomingBubble = if (dark) Neutral12 else Color.White,
    onIncomingBubble = scheme.onSurface,
    translationAccent = if (dark) Coral80 else Coral40,
    readReceipt = if (dark) Indigo80 else Indigo40,
    warning = if (dark) Color(0xFF5C4300) else Color(0xFFFFDFA0),
    onWarning = if (dark) Color(0xFFFFDFA0) else Color(0xFF261A00)
)

/** Spacing scale (4 dp grid). */
@Immutable
data class Spacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp
)

val LocalChatColors = staticCompositionLocalOf { chatColors(LightColors, dark = false) }
val LocalSpacing = staticCompositionLocalOf { Spacing() }

private val UnilingoShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun UnilingoTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(
        LocalChatColors provides chatColors(scheme, darkTheme),
        LocalSpacing provides Spacing()
    ) {
        MaterialTheme(colorScheme = scheme, shapes = UnilingoShapes, content = content)
    }
}

object UnilingoTheme {
    val chatColors: ChatColors @Composable get() = LocalChatColors.current
    val spacing: Spacing @Composable get() = LocalSpacing.current
}
