package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.DateCalc
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateCalcTest {

    private fun date(text: String): LocalDate = LocalDate.parse(text)

    @Test
    fun sameDayIsZeroDaysOneInclusiveDay() {
        val day = date("2026-03-04") // 周三，无节假日
        val diff = DateCalc.diff(day, day)
        assertEquals(0L, diff.days)
        assertEquals(1L, diff.inclusiveDays)
        assertEquals(1, diff.workdays)
        assertEquals(0, diff.restDays)
    }

    @Test
    fun crossYearCountsNewYearHoliday() {
        // 2026-12-31（周四）→ 2027-01-01（周五，元旦假期内）
        val diff = DateCalc.diff(date("2026-12-31"), date("2027-01-01"))
        assertEquals(1L, diff.days)
        assertEquals(2L, diff.inclusiveDays)
        assertEquals(1, diff.restDays)
        assertEquals(1, diff.workdays)
        assertEquals(0L, diff.weeks)
        assertEquals(1L, diff.extraDays)
    }

    @Test
    fun reversedDatesKeepSignButCountBothDays() {
        val diff = DateCalc.diff(date("2027-01-01"), date("2026-12-31"))
        assertEquals(-1L, diff.days)
        assertEquals(1L, diff.absDays)
        assertEquals(2L, diff.inclusiveDays)
        assertEquals(1, diff.workdays)
        assertEquals(1, diff.restDays)
    }

    @Test
    fun nationalDayWeekIsAllRest() {
        // 2026 国庆 10-01 ~ 10-07 全休
        val diff = DateCalc.diff(date("2026-10-01"), date("2026-10-07"))
        assertEquals(6L, diff.days)
        assertEquals(7L, diff.inclusiveDays)
        assertEquals(0, diff.workdays)
        assertEquals(7, diff.restDays)
        assertEquals(0L, diff.weeks)
        assertEquals(6L, diff.extraDays)
    }

    @Test
    fun fullWeekSplitsWorkAndRest() {
        // 2026-03-02 周一 ~ 2026-03-08 周日，中间无节假日
        val diff = DateCalc.diff(date("2026-03-02"), date("2026-03-08"))
        assertEquals(6L, diff.days)
        assertEquals(7L, diff.inclusiveDays)
        assertEquals(5, diff.workdays)
        assertEquals(2, diff.restDays)
        assertEquals(0L, diff.weeks)
        assertEquals(6L, diff.extraDays)
    }

    @Test
    fun weekendMakeupWorkdaysOverrideWeekend() {
        // 2026-10-10 周六、2026-09-20 周日 都是国庆调休上班日
        assertTrue(DateCalc.isWorkday(date("2026-10-10")))
        assertTrue(DateCalc.isWorkday(date("2026-09-20")))
        // 普通周六不工作
        assertFalse(DateCalc.isWorkday(date("2026-12-26")))
    }

    @Test
    fun festivalWorkdayCountsAsRest() {
        // 2026-10-01 周四为国庆
        assertFalse(DateCalc.isWorkday(date("2026-10-01")))
        // 2026-10-08 周四假期结束，按普通工作日算
        assertTrue(DateCalc.isWorkday(date("2026-10-08")))
    }

    @Test
    fun unknownYearFallsBackToWeekdays() {
        assertTrue(DateCalc.isWorkday(date("2030-01-07"))) // 周一
        assertFalse(DateCalc.isWorkday(date("2030-01-05"))) // 周六
    }

    @Test
    fun relativeDayLabelCoversNearDaysAndFarDays() {
        assertEquals("今天", DateCalc.relativeDayLabel(0))
        assertEquals("明天", DateCalc.relativeDayLabel(1))
        assertEquals("后天", DateCalc.relativeDayLabel(2))
        assertEquals("昨天", DateCalc.relativeDayLabel(-1))
        assertEquals("前天", DateCalc.relativeDayLabel(-2))
        assertEquals("距今天还有 5 天", DateCalc.relativeDayLabel(5))
        assertEquals("已过去 5 天", DateCalc.relativeDayLabel(-5))
    }

    @Test
    fun shiftDaysAndWeeks() {
        assertEquals(date("2027-01-05"), DateCalc.shift(date("2026-12-29"), 7, DateCalc.Unit.DAY))
        assertEquals(date("2026-12-26"), DateCalc.shift(date("2026-12-29"), -3, DateCalc.Unit.DAY))
        assertEquals(date("2027-01-12"), DateCalc.shift(date("2026-12-29"), 2, DateCalc.Unit.WEEK))
        assertEquals(date("2026-12-15"), DateCalc.shift(date("2026-12-29"), -2, DateCalc.Unit.WEEK))
    }

    @Test
    fun shiftMonthsClampsToMonthEnd() {
        assertEquals(date("2026-02-28"), DateCalc.shift(date("2026-01-31"), 1, DateCalc.Unit.MONTH))
        assertEquals(date("2028-02-29"), DateCalc.shift(date("2028-01-31"), 1, DateCalc.Unit.MONTH))
        assertEquals(date("2026-12-31"), DateCalc.shift(date("2027-01-31"), -1, DateCalc.Unit.MONTH))
    }

    @Test
    fun shiftYearsHandlesLeapDay() {
        assertEquals(date("2025-02-28"), DateCalc.shift(date("2024-02-29"), 1, DateCalc.Unit.YEAR))
        assertEquals(date("2020-02-29"), DateCalc.shift(date("2024-02-29"), -4, DateCalc.Unit.YEAR))
        assertEquals(date("2027-12-29"), DateCalc.shift(date("2026-12-29"), 1, DateCalc.Unit.YEAR))
    }
}
