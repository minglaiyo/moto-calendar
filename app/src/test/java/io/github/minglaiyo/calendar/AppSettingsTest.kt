package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.AppSettings
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

    @Test
    fun defaultsMatchPreviousStages() {
        val settings = AppSettings()
        assertEquals(0, settings.themeIndex)
        assertTrue(settings.showLunar)
        assertTrue(settings.showAlmanac)
        assertTrue(settings.showFestival)
        assertTrue(settings.showWeekNumber)
        assertEquals(DayOfWeek.SUNDAY, settings.firstDayOfWeek)
        assertEquals(15, settings.defaultReminderMinutes)
    }

    @Test
    fun sanitizedClampsOutOfRange() {
        val settings = AppSettings(
            themeIndex = 99,
            defaultReminderMinutes = 7,
            specialRemindDaysBefore = 99,
            specialRemindMinuteOfDay = 99999,
        ).sanitized()
        assertEquals(4, settings.themeIndex)
        assertEquals(15, settings.defaultReminderMinutes)
        assertEquals(30, settings.specialRemindDaysBefore)
        assertEquals(24 * 60 - 1, settings.specialRemindMinuteOfDay)
    }
}
