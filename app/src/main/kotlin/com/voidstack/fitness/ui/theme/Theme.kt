package com.voidstack.fitness.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Theme variants the user can pick in Settings. */
enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

/** Dynamic colour toggle (Material You) on supported Android versions. */
data class ThemePreferences(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
)

val LocalThemePreferences = staticCompositionLocalOf { ThemePreferences() }

/** Fallback brand palette used when dynamic colour is off or unavailable. */
private val VoidPrimary = Color(0xFF3B6E4F)
private val VoidSecondary = Color(0xFF6B8E5A)
private val VoidTertiary = Color(0xFF8C6A3F)

private val LightColors = lightColorScheme(
    primary = VoidPrimary,
    secondary = VoidSecondary,
    tertiary = VoidTertiary,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9BD3AE),
    secondary = Color(0xFFB6CFA4),
    tertiary = Color(0xFFE0C08F),
)

private val AmoledColors = darkColorScheme(
    primary = Color(0xFF9BD3AE),
    secondary = Color(0xFFB6CFA4),
    tertiary = Color(0xFFE0C08F),
    background = Color.Black,
    surface = Color.Black,
)

@Composable
fun VoidFitTheme(
    preferences: ThemePreferences = ThemePreferences(),
    content: @Composable () -> Unit,
) {
    val dark = when (preferences.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }

    val context = LocalContext.current
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val colorScheme = when {
        preferences.useDynamicColor && supportsDynamic && dark ->
            dynamicDarkColorScheme(context)
        preferences.useDynamicColor && supportsDynamic ->
            dynamicLightColorScheme(context)
        preferences.mode == ThemeMode.AMOLED -> AmoledColors
        dark -> DarkColors
        else -> LightColors
    }

    CompositionLocalProvider(LocalThemePreferences provides preferences) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
