package com.yourapp.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0A0D14)
val CardSurface = Color(0xFF141A26)
val CardSurfaceAlt = Color(0xFF1C2434)
val NeonCyan = Color(0xFF00E5FF)
val NeonViolet = Color(0xFF8B5CF6)
val NeonEmerald = Color(0xFF10B981)
val NeonRose = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val AssistantDarkScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF04131A),
    secondary = NeonViolet,
    onSecondary = Color.White,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurfaceAlt,
    onSurfaceVariant = TextSecondary,
    error = NeonRose,
    onError = Color.White
)

@Composable
fun VoiceAssistantTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AssistantDarkScheme,
        content = content
    )
}
