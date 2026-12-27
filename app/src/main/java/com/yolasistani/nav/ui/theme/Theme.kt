package com.yolasistani.nav.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.yolasistani.nav.domain.model.ThemeMode
import java.util.Calendar

private val LightColors = lightColorScheme(
    primary = DayPrimary,
    onPrimary = Color.White,
    primaryContainer = DayPrimaryContainer,
    onPrimaryContainer = DayOnPrimaryContainer,
    secondary = SuccessGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEEAD6),
    onSecondaryContainer = Color(0xFF073E20),
    tertiary = Color(0xFFE37400),
    onTertiary = Color.White,
    background = DayBackground,
    onBackground = DayOnSurface,
    surface = DaySurface,
    onSurface = DayOnSurface,
    surfaceVariant = DaySurfaceVariant,
    onSurfaceVariant = DayOnSurfaceVariant,
    outline = DayOutline,
    error = HazardRed,
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF5C0B06)
)

private val DarkColors = darkColorScheme(
    primary = NightPrimary,
    onPrimary = Color(0xFF062E6F),
    primaryContainer = NightPrimaryContainer,
    onPrimaryContainer = NightOnPrimaryContainer,
    secondary = Color(0xFF81C995),
    onSecondary = Color(0xFF04361A),
    secondaryContainer = Color(0xFF14532D),
    onSecondaryContainer = Color(0xFFCEEAD6),
    tertiary = Color(0xFFFFB95C),
    onTertiary = Color(0xFF3D2200),
    background = NightBackground,
    onBackground = NightOnSurface,
    surface = NightSurface,
    onSurface = NightOnSurface,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = NightOnSurfaceVariant,
    outline = NightOutline,
    error = Color(0xFFF28B82),
    onError = Color(0xFF5C0B06),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFFCE8E6)
)

@Composable
fun YolAsistaniTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}

/** Saate göre gece sürüş modu: 19:00 - 06:00 arası koyu tema. */
fun isNightHour(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean =
    hourOfDay < 6 || hourOfDay >= 19

/** Tema tercihini (Otomatik / Gündüz / Gece) kesin koyu-açık kararına çevirir. */
fun resolveDarkTheme(mode: ThemeMode, systemDark: Boolean, hourOfDay: Int): Boolean = when (mode) {
    ThemeMode.DAY -> false
    ThemeMode.NIGHT -> true
    ThemeMode.AUTO -> systemDark || isNightHour(hourOfDay)
}
