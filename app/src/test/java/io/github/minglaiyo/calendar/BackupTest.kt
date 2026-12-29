package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Backup
import io.github.minglaiyo.calendar.domain.NightMode
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialKind
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {

    @Test
    fun roundTripSettingsAndSpecialDays() {
        val settings = AppSettings(
            nightMode = NightMode.DARK,
            showLunar = false,
            firstDayOfWeek = DayOfWeek.MONDAY,
            defaultReminderMinutes = 30,
            reminderVibrate = false,
        )
        val days = listOf(
            SpecialDay(
                id = 7,
                kind = SpecialKind.BIRTHDAY,
                name = "妈妈|生日",
                basis = SpecialBasis.BOTH,
                year = 1970,
                month = 5,
                day = 6,
                lunarMonth = 4,
                lunarDay = 2,
                lunarLeap = false,
                lunarYear = 1970,
                note = "买花",
            ),
        )
        val decoded = Backup.decode(Backup.encode(settings, days))
        assertEquals(settings, decoded?.settings)
        assertEquals(days, decoded?.specialDays)
    }

    @Test
    fun rejectsForeignOrTruncatedFile() {
        assertNull(Backup.decode("BEGIN:VCALENDAR"))
        assertNull(Backup.decode(Backup.HEADER))
        assertNull(Backup.decode(""))
    }
}
