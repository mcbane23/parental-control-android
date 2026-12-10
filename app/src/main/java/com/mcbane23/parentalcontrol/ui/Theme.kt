package com.mcbane23.parentalcontrol.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.R

/** Which of the two looks the app wears. */
enum class ThemeMode(val label: String) {
    SYSTEM("Same as phone"),
    LIGHT("Light"),
    DARK("Dark"),
}

/**
 * The look chosen in the settings, kept on this phone only. Every screen that draws with
 * [AppTheme] follows it, also the block screen and the PIN pad on a child's phone.
 */
object ThemeSettings {
    private const val PREFS = "ui"
    private const val KEY_MODE = "theme_mode"
    private var loaded = false

    var mode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null)
        mode = ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM
    }

    fun set(context: Context, value: ThemeMode) {
        loaded = true
        mode = value
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, value.name).apply()
    }
}

/** Whether the app is drawing dark right now: the choice in the settings, else the phone's own. */
@Composable
fun isAppInDarkTheme(): Boolean {
    ThemeSettings.load(LocalContext.current)
    return when (ThemeSettings.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}

/**
 * The look shared by every screen: light blue on a pale ground, round cards without
 * outlines and pill buttons, the same on every phone, in a light and a dark version.
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isAppInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

/** Buttons, search fields and chips are fully round at the ends. */
val PillShape: Shape = CircleShape

private val LightColors = lightColorScheme(
    // Dark enough for blue text and white-on-blue to reach 4.5:1 (WCAG AA) on cards and ground.
    primary = Color(0xFF1170BD),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEEFC),
    onPrimaryContainer = Color(0xFF0B4F86),
    secondary = Color(0xFF475563),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCEEFC),
    onSecondaryContainer = Color(0xFF0B4F86),
    tertiary = Color(0xFF12703F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDF3E6),
    onTertiaryContainer = Color(0xFF12703F),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    // "Needs a look" is amber, not red: red is kept for a limit that is used up.
    errorContainer = Color(0xFFFFE7C2),
    onErrorContainer = Color(0xFF8A4B00),
    background = Color(0xFFF1F5F9),
    onBackground = Color(0xFF111C27),
    surface = Color(0xFFF1F5F9),
    onSurface = Color(0xFF111C27),
    surfaceVariant = Color(0xFFDDE6EF),
    onSurfaceVariant = Color(0xFF51606F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFE7EEF5),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFDDE6EF),
    outline = Color(0xFF8394A5),
    outlineVariant = Color(0xFFDDE6EF),
    inverseSurface = Color(0xFF111C27),
    inverseOnSurface = Color(0xFFEDF3F8),
    inversePrimary = Color(0xFF7CC4FF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CC4FF),
    onPrimary = Color(0xFF06263F),
    primaryContainer = Color(0xFF17344D),
    onPrimaryContainer = Color(0xFFBFE1FF),
    secondary = Color(0xFFB6C4D2),
    onSecondary = Color(0xFF111C27),
    secondaryContainer = Color(0xFF17344D),
    onSecondaryContainer = Color(0xFFBFE1FF),
    tertiary = Color(0xFF7BE0A6),
    onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF153325),
    onTertiaryContainer = Color(0xFF7BE0A6),
    error = Color(0xFFFF9B93),
    onError = Color(0xFF40181A),
    errorContainer = Color(0xFF3D2A0C),
    onErrorContainer = Color(0xFFFFC978),
    background = Color(0xFF0F1419),
    onBackground = Color(0xFFEDF3F8),
    surface = Color(0xFF0F1419),
    onSurface = Color(0xFFEDF3F8),
    surfaceVariant = Color(0xFF2B3743),
    onSurfaceVariant = Color(0xFFA9B8C6),
    surfaceContainerLowest = Color(0xFF0A0E12),
    surfaceContainerLow = Color(0xFF192028),
    surfaceContainer = Color(0xFF1E2630),
    surfaceContainerHigh = Color(0xFF232C37),
    surfaceContainerHighest = Color(0xFF2B3743),
    outline = Color(0xFF667889),
    outlineVariant = Color(0xFF2B3743),
    inverseSurface = Color(0xFFEDF3F8),
    inverseOnSurface = Color(0xFF111C27),
    inversePrimary = Color(0xFF1170BD),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Plus Jakarta Sans, one variable file drawn at the weights the app uses. */
@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: FontWeight) = Font(
    R.font.plus_jakarta_sans,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val AppFont = FontFamily(
    jakarta(FontWeight.Normal),
    jakarta(FontWeight.Medium),
    jakarta(FontWeight.SemiBold),
    jakarta(FontWeight.Bold),
)

private val Base = Typography()

private fun TextStyle.app(weight: FontWeight = FontWeight.Medium) = copy(fontFamily = AppFont, fontWeight = weight)

private val AppTypography = Typography(
    displayLarge = Base.displayLarge.app(FontWeight.Bold),
    displayMedium = Base.displayMedium.app(FontWeight.Bold),
    displaySmall = Base.displaySmall.app(FontWeight.Bold),
    headlineLarge = Base.headlineLarge.app(FontWeight.Bold),
    headlineMedium = Base.headlineMedium.app(FontWeight.Bold),
    headlineSmall = Base.headlineSmall.app(FontWeight.Bold),
    titleLarge = Base.titleLarge.app(FontWeight.Bold),
    titleMedium = Base.titleMedium.app(FontWeight.Bold),
    titleSmall = Base.titleSmall.app(FontWeight.Bold),
    bodyLarge = Base.bodyLarge.app(),
    bodyMedium = Base.bodyMedium.app(),
    bodySmall = Base.bodySmall.app(),
    labelLarge = Base.labelLarge.app(FontWeight.Bold),
    labelMedium = Base.labelMedium.app(FontWeight.Bold),
    labelSmall = Base.labelSmall.app(FontWeight.SemiBold),
)
