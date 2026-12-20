package tech.tushardevx01.ari.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class AriColorPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentMuted: Color,
    val onAccent: Color,
    val statusListening: Color,
    val statusThinking: Color,
    val statusSpeaking: Color,
    val statusIdle: Color,
    val userBubble: Color,
    val systemNoticeBg: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
)

val AriDarkCyanPalette = AriColorPalette(
    isDark = true,
    background = Color(0xFF090C10),
    surface = Color(0xFF10151C),
    surfaceElevated = Color(0xFF161D26),
    surfaceSubtle = Color(0xFF1B232E),
    border = Color(0xFF212B37),
    borderStrong = Color(0xFF2E3C4E),
    textPrimary = Color(0xFFEAF0F6),
    textSecondary = Color(0xFF9AA8B8),
    textTertiary = Color(0xFF667587),
    accentPrimary = Color(0xFF22D3EE),
    accentSecondary = Color(0xFF3B82F6),
    accentMuted = Color(0x1F22D3EE),
    onAccent = Color(0xFF06131A),
    statusListening = Color(0xFF22D3EE),
    statusThinking = Color(0xFF3B82F6),
    statusSpeaking = Color(0xFF38BDF8),
    statusIdle = Color(0xFF667587),
    userBubble = Color(0xFF172230),
    systemNoticeBg = Color(0xFF111821),
    danger = Color(0xFFEF6B6B),
    success = Color(0xFF34D399),
    warning = Color(0xFFF5B749),
)

val AriDarkBluePalette = AriDarkCyanPalette.copy(
    accentPrimary = Color(0xFF3B82F6),
    accentSecondary = Color(0xFF22D3EE),
    accentMuted = Color(0x243B82F6),
    onAccent = Color(0xFFF5F9FF),
    statusListening = Color(0xFF3B82F6),
    statusThinking = Color(0xFF22D3EE),
    statusSpeaking = Color(0xFF60A5FA),
)

val AriLightCyanPalette = AriColorPalette(
    isDark = false,
    background = Color(0xFFF5F7FA),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFECEFF4),
    surfaceSubtle = Color(0xFFE4E9F0),
    border = Color(0xFFD6DEE8),
    borderStrong = Color(0xFFB9C6D6),
    textPrimary = Color(0xFF0F1722),
    textSecondary = Color(0xFF475569),
    textTertiary = Color(0xFF728197),
    accentPrimary = Color(0xFF0891B2),
    accentSecondary = Color(0xFF2563EB),
    accentMuted = Color(0x1A0891B2),
    onAccent = Color(0xFFFFFFFF),
    statusListening = Color(0xFF0891B2),
    statusThinking = Color(0xFF2563EB),
    statusSpeaking = Color(0xFF0284C7),
    statusIdle = Color(0xFF728197),
    userBubble = Color(0xFFE5EFF7),
    systemNoticeBg = Color(0xFFEEF2F6),
    danger = Color(0xFFDC2626),
    success = Color(0xFF059669),
    warning = Color(0xFFD97706),
)

val AriLightBluePalette = AriLightCyanPalette.copy(
    accentPrimary = Color(0xFF2563EB),
    accentSecondary = Color(0xFF0891B2),
    accentMuted = Color(0x1A2563EB),
    statusListening = Color(0xFF2563EB),
    statusThinking = Color(0xFF0891B2),
    statusSpeaking = Color(0xFF3B82F6),
)
