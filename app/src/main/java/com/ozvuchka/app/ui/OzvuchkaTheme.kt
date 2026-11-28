package com.ozvuchka.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ozvuchka.app.R

/** App-wide appearance mode, independent from the reader's paper theme. */
enum class AppThemeMode(val label: String) {
    SYSTEM("Как в системе"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
    BLACK("Чёрная OLED"),
}

// Editorial book-paper & warm studio-audio palette (warm terracotta ink + studio sage live audio).
private val LightColors = lightColorScheme(
    primary = Color(0xFFA84A28),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF6DDD1),
    onPrimaryContainer = Color(0xFF471908),
    secondary = Color(0xFF2D6658),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6EAE4),
    onSecondaryContainer = Color(0xFF10352C),
    tertiary = Color(0xFF7D5A34),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF3E4CE),
    onTertiaryContainer = Color(0xFF33210B),
    background = Color(0xFFFBF8F3),
    onBackground = Color(0xFF1F1B18),
    surface = Color(0xFFFBF8F3),
    onSurface = Color(0xFF1F1B18),
    surfaceVariant = Color(0xFFEDE6DC),
    onSurfaceVariant = Color(0xFF5D534B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5EFE6),
    surfaceContainer = Color(0xFFEFE8DD),
    surfaceContainerHigh = Color(0xFFE8DFD2),
    surfaceContainerHighest = Color(0xFFE1D6C7),
    outline = Color(0xFF9C8F82),
    outlineVariant = Color(0xFFDDD3C6),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE69672),
    onPrimary = Color(0xFF421706),
    primaryContainer = Color(0xFF5E2813),
    onPrimaryContainer = Color(0xFFFBDCD0),
    secondary = Color(0xFF7EC4B2),
    onSecondary = Color(0xFF0A332A),
    secondaryContainer = Color(0xFF1E443B),
    onSecondaryContainer = Color(0xFFCBEAE1),
    tertiary = Color(0xFFDFB67E),
    onTertiary = Color(0xFF3A2508),
    tertiaryContainer = Color(0xFF523916),
    onTertiaryContainer = Color(0xFFF7E2C3),
    background = Color(0xFF141210),
    onBackground = Color(0xFFF2ECE4),
    surface = Color(0xFF141210),
    onSurface = Color(0xFFF2ECE4),
    surfaceVariant = Color(0xFF2A2521),
    onSurfaceVariant = Color(0xFFB8ACA1),
    surfaceContainerLowest = Color(0xFF0F0D0C),
    surfaceContainerLow = Color(0xFF1C1917),
    surfaceContainer = Color(0xFF231F1C),
    surfaceContainerHigh = Color(0xFF2D2824),
    surfaceContainerHighest = Color(0xFF37312C),
    outline = Color(0xFF7A6F65),
    outlineVariant = Color(0xFF3A332D),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

private val BlackColors = DarkColors.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0D0C0B),
    surfaceContainer = Color(0xFF151311),
    surfaceContainerHigh = Color(0xFF1E1B18),
    surfaceContainerHighest = Color(0xFF282420),
    outlineVariant = Color(0xFF2B2622),
)

@OptIn(ExperimentalTextApi::class)
internal val EditorialSerif = FontFamily(
    listOf(
        400 to FontWeight.Normal,
        500 to FontWeight.Medium,
        600 to FontWeight.SemiBold,
        700 to FontWeight.Bold,
    ).map { (weight, fontWeight) ->
        Font(
            resId = R.font.literata,
            weight = fontWeight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )
    },
)

private val OzvuchkaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = EditorialSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = EditorialSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = EditorialSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = EditorialSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = EditorialSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun OzvuchkaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = when {
        darkTheme && pureBlack -> BlackColors
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = OzvuchkaTypography,
        content = content,
    )
}
