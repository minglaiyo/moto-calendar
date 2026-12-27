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
    fun monthGridIs42CellsStartingSunday() {
        // 2026-12-01 是周二，周日起始的网格从 2026-11-29 开始（原版截图）。
        val grid = CalendarDates.monthGrid(YearMonth.of(2026, 12))
        assertEquals(42, grid.size)
        assertEquals(LocalDate.of(2026, 11, 29), grid.first())
        assertEquals(DayOfWeek.SUNDAY, grid.first().dayOfWeek)
        assertEquals(LocalDate.of(2027, 1, 9), grid.last())
        assertTrue(grid.contains(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun monthGridWhenFirstIsSunday() {
        // 2026-11-01 是周日，网格正好从 1 号开始。
        val grid = CalendarDates.monthGrid(YearMonth.of(2026, 11))
        assertEquals(LocalDate.of(2026, 11, 1), grid.first())
    }

    @Test
    fun weekOfReturnsSundayToSaturday() {
        // 2026-12-26 是周六。
        val week = CalendarDates.weekOf(LocalDate.of(2026, 12, 26))
        assertEquals(LocalDate.of(2026, 12, 20), week.first())
        assertEquals(LocalDate.of(2026, 12, 26), week.last())
        assertEquals(7, week.size)
    }

    @Test
    fun weekdayHeaderSundayFirst() {
        val header = CalendarDates.weekdayHeader()
        assertEquals(DayOfWeek.SUNDAY, header.first())
        assertEquals(DayOfWeek.SATURDAY, header.last())
        assertEquals("日", CalendarDates.weekdayName(DayOfWeek.SUNDAY))
    }

    @Test
    fun weekNumberMatchesOriginalScreenshot() {
        // 原版截图 2026 年 12 月左侧周数：49、50、51、52、01、02。
        assertEquals(49, CalendarDates.weekNumber(LocalDate.of(2026, 11, 29)))
        assertEquals(52, CalendarDates.weekNumber(LocalDate.of(2026, 12, 20)))
        assertEquals(1, CalendarDates.weekNumber(LocalDate.of(2026, 12, 27)))
        assertEquals(2, CalendarDates.weekNumber(LocalDate.of(2027, 1, 3)))
    }
}
