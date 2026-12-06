package io.github.jcrabapple.hermesinbox.ui.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class HermesExtendedColors(
    val ok: Color,
    val okContainer: Color,
    val warn: Color,
    val warnContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val diffAddedBg: Color,
    val diffAddedText: Color,
    val diffRemovedBg: Color,
    val diffRemovedText: Color,
    val hairline: Color,
)

// Instrument Deck WCAG 2.2 AA/AAA-verified dark palette
val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8FB4FF),
    onPrimary = Color(0xFF0A1D3D),
    primaryContainer = Color(0xFF1E3258),
    onPrimaryContainer = Color(0xFFDDE8FF),
    secondary = Color(0xFFE5B567),
    onSecondary = Color(0xFF281A00),
    secondaryContainer = Color(0xFF3E2D0F),
    onSecondaryContainer = Color(0xFFFFE4B5),
    background = Color(0xFF0E1015),
    onBackground = Color(0xFFEAECEF),
    surface = Color(0xFF12151E),
    onSurface = Color(0xFFEAECEF),
    surfaceVariant = Color(0xFF1B1F2E),
    onSurfaceVariant = Color(0xFFA7B0C0),
    surfaceContainerLowest = Color(0xFF0B0D12),
    surfaceContainerLow = Color(0xFF141722),
    surfaceContainer = Color(0xFF1A1E2C),
    surfaceContainerHigh = Color(0xFF222738),
    surfaceContainerHighest = Color(0xFF2A3045),
    outline = Color(0xFF6B7488),
    outlineVariant = Color(0xFF353C52),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3A0706),
    errorContainer = Color(0xFF531312),
    onErrorContainer = Color(0xFFFFDAD6),
)

// Instrument Deck WCAG 2.2 AA/AAA-verified light palette
val LightColorScheme = lightColorScheme(
    primary = Color(0xFF244C99),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0B2252),
    secondary = Color(0xFF8A5200),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE5BD),
    onSecondaryContainer = Color(0xFF2E1A00),
    background = Color(0xFFFAF9F6),
    onBackground = Color(0xFF14171F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14171F),
    surfaceVariant = Color(0xFFF0EEE9),
    onSurfaceVariant = Color(0xFF474E5C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F4F0),
    surfaceContainer = Color(0xFFF0EEE9),
    surfaceContainerHigh = Color(0xFFE8E5DF),
    surfaceContainerHighest = Color(0xFFDFDCD4),
    outline = Color(0xFF5E6675),
    outlineVariant = Color(0xFF8A919E),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

val DarkExtendedColors = HermesExtendedColors(
    ok = Color(0xFF7BE0A0),
    okContainer = Color(0xFF133624),
    warn = Color(0xFFF6C26B),
    warnContainer = Color(0xFF3D2B0D),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF4E1514),
    diffAddedBg = Color(0xFF112E1F),
    diffAddedText = Color(0xFF9CE8B7),
    diffRemovedBg = Color(0xFF3A1618),
    diffRemovedText = Color(0xFFFFABA4),
    hairline = Color(0xFF5A637A),
)

val LightExtendedColors = HermesExtendedColors(
    ok = Color(0xFF146638),
    okContainer = Color(0xFFD8F3E2),
    warn = Color(0xFF874E00),
    warnContainer = Color(0xFFFFE9C4),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFFFDAD6),
    diffAddedBg = Color(0xFFE4F6EB),
    diffAddedText = Color(0xFF10552E),
    diffRemovedBg = Color(0xFFFCE8E6),
    diffRemovedText = Color(0xFF8C1D18),
    hairline = Color(0xFF747C8B),
)

val LocalHermesColors = staticCompositionLocalOf { DarkExtendedColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

val TabularMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontSize = 12.sp,
    lineHeight = 16.sp,
)

val HermesTypography = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum"),
)

@Composable
fun HermesInboxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    reducedMotionOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val reducedMotion = reducedMotionOverride ?: runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    CompositionLocalProvider(
        LocalHermesColors provides extended,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = HermesTypography,
            content = content,
        )
    }
}
