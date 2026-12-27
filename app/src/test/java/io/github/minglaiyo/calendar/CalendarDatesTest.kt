package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.CalendarDates
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarDatesTest {

    @Test
    fun monthGridIs42CellsStartingMonday() {
        // 2026-12-01 是周二，周一起始的网格从 2026-11-30 开始。
        val grid = CalendarDates.monthGrid(YearMonth.of(2026, 12))
        assertEquals(42, grid.size)
        assertEquals(LocalDate.of(2026, 11, 30), grid.first())
        assertEquals(DayOfWeek.MONDAY, grid.first().dayOfWeek)
        assertEquals(LocalDate.of(2027, 1, 10), grid.last())
        assertTrue(grid.contains(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun monthGridWhenFirstIsMonday() {
        // 2026-06-01 是周一，网格正好从 1 号开始。
        val grid = CalendarDates.monthGrid(YearMonth.of(2026, 6))
        assertEquals(LocalDate.of(2026, 6, 1), grid.first())
    }

    @Test
    fun weekOfReturnsMondayToSunday() {
        // 2026-12-26 是周六。
        val week = CalendarDates.weekOf(LocalDate.of(2026, 12, 26))
        assertEquals(LocalDate.of(2026, 12, 21), week.first())
        assertEquals(LocalDate.of(2026, 12, 27), week.last())
        assertEquals(7, week.size)
    }

    @Test
    fun weekdayHeaderMondayFirst() {
        val header = CalendarDates.weekdayHeader()
        assertEquals(DayOfWeek.MONDAY, header.first())
        assertEquals(DayOfWeek.SUNDAY, header.last())
        assertEquals("日", CalendarDates.weekdayName(DayOfWeek.SUNDAY))
    }
}
