package com.hongguo.tv.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val HgRed = Color(0xFFE4393C)
val HgBackground = Color(0xFF0E0E10)
val HgSurface = Color(0xFF1A1A1D)
val HgSurfaceFocused = Color(0xFF2A2A2F)
val HgTextPrimary = Color(0xFFF5F5F7)
val HgTextSecondary = Color(0xFF9A9AA0)

private val HgColors = darkColorScheme(
    primary = HgRed,
    onPrimary = Color.White,
    background = HgBackground,
    onBackground = HgTextPrimary,
    surface = HgSurface,
    onSurface = HgTextPrimary,
    surfaceVariant = HgSurfaceFocused,
    onSurfaceVariant = HgTextSecondary,
)

private val HgTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp, color = HgTextSecondary),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun HongguoTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = HgColors,
        typography = HgTypography,
        content = content,
    )
}
