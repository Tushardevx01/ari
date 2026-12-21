package tech.tushardevx01.ari

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.core.ui.theme.AriDarkBluePalette
import tech.tushardevx01.ari.core.ui.theme.AriDarkCyanPalette
import tech.tushardevx01.ari.core.ui.theme.AriLightBluePalette
import tech.tushardevx01.ari.core.ui.theme.AriLightCyanPalette
import tech.tushardevx01.ari.presentation.home.AriFeatureCatalog
import tech.tushardevx01.ari.presentation.home.formatConversationTimestamp
import tech.tushardevx01.ari.presentation.home.resolveTimeOfDayGreeting
import java.time.Instant
import java.time.ZoneOffset

class HomeDashboardTest {

    @Test
    fun resolvesGreetingAcrossAllDaySegments() {
        val zone = ZoneOffset.UTC
        val morning = Instant.parse("2026-12-21T08:15:00Z").toEpochMilli()
        val afternoon = Instant.parse("2026-12-21T14:30:00Z").toEpochMilli()
        val evening = Instant.parse("2026-12-21T20:05:00Z").toEpochMilli()
        val lateNight = Instant.parse("2026-12-21T02:10:00Z").toEpochMilli()

        assertEquals("Good morning", resolveTimeOfDayGreeting(morning, zone))
        assertEquals("Good afternoon", resolveTimeOfDayGreeting(afternoon, zone))
        assertEquals("Good evening", resolveTimeOfDayGreeting(evening, zone))
        assertEquals("Good evening", resolveTimeOfDayGreeting(lateNight, zone))
    }

    @Test
    fun formatsRecentConversationTimestampsSafely() {
        val zone = ZoneOffset.UTC
        val now = Instant.parse("2026-12-21T22:00:00Z").toEpochMilli()

        assertEquals(
            "Today · 19:45",
            formatConversationTimestamp("2026-12-21T19:45:00Z", now, zone),
        )
        assertEquals(
            "Yesterday · 11:05",
            formatConversationTimestamp("2026-12-20T11:05:00Z", now, zone),
        )
        assertEquals(
            "Dec 18 · 09:30",
            formatConversationTimestamp("2026-12-18T09:30:00Z", now, zone),
        )
        assertNull(formatConversationTimestamp("", now, zone))
        assertNull(formatConversationTimestamp("not-a-timestamp", now, zone))
    }

    @Test
    fun separatesAvailableCapabilitiesFromPlannedCapabilities() {
        assertTrue(AriFeatureCatalog.availableFeatures.isNotEmpty())
        assertTrue(AriFeatureCatalog.plannedFeatures.isNotEmpty())
        assertTrue(AriFeatureCatalog.availableFeatures.all { it.isAvailable })
        assertTrue(AriFeatureCatalog.plannedFeatures.none { it.isAvailable })
        assertFalse(AriFeatureCatalog.availableFeatures.any { it.title.contains("Wake-Word", ignoreCase = true) })
    }

    @Test
    fun maintainsDistinctLightAndDarkThemePalettes() {
        assertTrue(AriDarkCyanPalette.isDark)
        assertTrue(AriDarkBluePalette.isDark)
        assertFalse(AriLightCyanPalette.isDark)
        assertFalse(AriLightBluePalette.isDark)
        assertNotEquals(AriDarkCyanPalette.background, AriLightCyanPalette.background)
        assertNotEquals(AriDarkCyanPalette.surface, AriLightCyanPalette.surface)
        assertNotEquals(AriDarkCyanPalette.textPrimary, AriLightCyanPalette.textPrimary)
    }
}
