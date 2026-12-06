package com.adoff.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

private val LightColors = lightColorScheme(
    primary = Color(0xFFB4378F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFBE3F1),
    onPrimaryContainer = Color(0xFF5A1A48),
    secondary = Color(0xFF7C4DFF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE6FF),
    onSecondaryContainer = Color(0xFF341A6B),
    tertiary = Color(0xFFE55A9B),
    onTertiary = Color.White,
    background = Color(0xFFFDF8FB),
    onBackground = Color(0xFF2A1B26),
    surface = Color.White,
    onSurface = Color(0xFF2A1B26),
    surfaceVariant = Color(0xFFF6ECF4),
    onSurfaceVariant = Color(0xFF7A5F72),
    outline = Color(0xFFE3CFDD)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF48FD0),
    onPrimary = Color(0xFF3B0F2C),
    primaryContainer = Color(0xFF6B2354),
    onPrimaryContainer = Color(0xFFFBE3F1),
    secondary = Color(0xFFB9A3FF),
    onSecondary = Color(0xFF23104F),
    secondaryContainer = Color(0xFF3A2570),
    onSecondaryContainer = Color(0xFFEDE6FF),
    tertiary = Color(0xFFFF8FB9),
    onTertiary = Color(0xFF3B0F22),
    background = Color(0xFF1A1016),
    onBackground = Color(0xFFF2E6EE),
    surface = Color(0xFF241720),
    onSurface = Color(0xFFF2E6EE),
    surfaceVariant = Color(0xFF32222C),
    onSurfaceVariant = Color(0xFFC4AAB9),
    outline = Color(0xFF4A3442)
)

/**
 * 应用主题。[language] 为 "zh" 或 "en"，通过给界面提供对应 Locale 的 Context，
 * 让 stringResource 读到该语言的资源，不依赖系统应用级语言设置。
 */
@Composable
fun AdOffTheme(language: String = "zh", content: @Composable () -> Unit) {
    val base = LocalContext.current
    val locale = Locale.forLanguageTag(language)
    val config = android.content.res.Configuration(base.resources.configuration)
    config.setLocale(locale)
    val localized = base.createConfigurationContext(config)

    CompositionLocalProvider(
        LocalContext provides localized,
        LocalConfiguration provides localized.resources.configuration
    ) {
        MaterialTheme(
            colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
            typography = Typography(),
            content = content
        )
    }
}
