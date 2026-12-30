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
            defaultReminderMinutes = 7,
            specialRemindDaysBefore = 99,
            specialRemindMinuteOfDay = 99999,
        ).sanitized()
        // 自定义分钟已放开：7 分钟是合法值，不再是非法档位回退到 15。
        assertEquals(7, settings.defaultReminderMinutes)
        assertEquals(30, settings.specialRemindDaysBefore)
        assertEquals(24 * 60 - 1, settings.specialRemindMinuteOfDay)
    }

    @Test
    fun sanitizedAllowsCustomReminderMinutesAndClampsExtremes() {
        assertEquals(
            45,
            AppSettings(defaultReminderMinutes = 45).sanitized().defaultReminderMinutes,
        )
        assertEquals(
            -1,
            AppSettings(defaultReminderMinutes = -1).sanitized().defaultReminderMinutes,
        )
        assertEquals(
            60 * 24 * 30,
            AppSettings(defaultReminderMinutes = Int.MAX_VALUE)
                .sanitized().defaultReminderMinutes,
        )
        assertEquals(
            0,
            AppSettings(defaultReminderMinutes = -99).sanitized().defaultReminderMinutes,
        )
    }
}
