package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.lunar.LunarDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 只测纯函数（名称/节日/月格小字/年份偏移/回读校验）；ICU 换算本身在真机验，
 * 宿主机单测没有 android.icu 实现。真机应验的真实日期：
 * lunarToSolar(2026,1,1)=2026-02-17、(2025,1,1)=2025-01-29、
 * (2026,8,15)=2026-09-25、(2026,1,15)=2026-03-03；
 * from(2026-02-16) 应为农历 2025 年腊月廿九（农历年在春节翻年）；
 * lunarToSolar(2017,6,30,false) 应钳到 2017-07-22（六月廿九），
 * 不是闰六月初一的 2017-07-23。
 */
class LunarCalendarTest {

    @Test
    fun monthAndDayNames() {
        assertEquals("正月", LunarCalendar.monthName(1, isLeapMonth = false))
        assertEquals("冬月", LunarCalendar.monthName(11, isLeapMonth = false))
        assertEquals("腊月", LunarCalendar.monthName(12, isLeapMonth = false))
        assertEquals("闰六月", LunarCalendar.monthName(6, isLeapMonth = true))
        assertEquals("初一", LunarCalendar.dayName(1))
        assertEquals("十五", LunarCalendar.dayName(15))
        assertEquals("廿三", LunarCalendar.dayName(23))
        assertEquals("三十", LunarCalendar.dayName(30))
    }

    @Test
    fun festivals() {
        assertEquals(
            "春节",
            LunarCalendar.festivalName(LunarDate(1, 1, false), isEve = false),
        )
        assertEquals(
            "中秋",
            LunarCalendar.festivalName(LunarDate(8, 15, false), isEve = false),
        )
        assertEquals(
            "除夕",
            LunarCalendar.festivalName(LunarDate(12, 30, false), isEve = true),
        )
        // 闰月同日不算节日。
        assertNull(LunarCalendar.festivalName(LunarDate(8, 15, true), isEve = false))
        assertNull(LunarCalendar.festivalName(LunarDate(3, 3, false), isEve = false))
    }

    @Test
    fun extendedYearOffset() {
        // EXTENDED_YEAR = 公历等值农历年 + 2637（2026 农历年为 4663）。
        assertEquals(2637, LunarCalendar.EXTENDED_YEAR_OFFSET)
        assertEquals(4663, LunarCalendar.toExtendedYear(2026))
        assertEquals(4662, LunarCalendar.toExtendedYear(2025))
        assertEquals(4627, LunarCalendar.toExtendedYear(1990))
        assertEquals(2026, LunarCalendar.fromExtendedYear(4663))
        assertEquals(2025, LunarCalendar.fromExtendedYear(4662))
        assertEquals(1990, LunarCalendar.fromExtendedYear(4627))
    }

    @Test
    fun normalizeStoredLunarYear() {
        // 旧版误存的 EXTENDED 值减偏移。
        assertEquals(2026, LunarCalendar.normalizeStoredLunarYear(4663))
        assertEquals(1990, LunarCalendar.normalizeStoredLunarYear(4627))
        // 正常公历等值年原样保留，阈值本身不算旧值。
        assertEquals(2026, LunarCalendar.normalizeStoredLunarYear(2026))
        assertEquals(1990, LunarCalendar.normalizeStoredLunarYear(1990))
        assertEquals(3000, LunarCalendar.normalizeStoredLunarYear(3000))
        assertFalse(LunarCalendar.isLegacyExtendedYear(3000))
        assertTrue(LunarCalendar.isLegacyExtendedYear(4663))
    }

    @Test
    fun matchesLunarTargetChecksDayAndLeap() {
        // 精确命中。
        assertTrue(
            LunarCalendar.matchesLunarTarget(
                LunarDate(1, 1, false, 2026), 2026, 1, 1, isLeapMonth = false,
            ),
        )
        assertTrue(
            LunarCalendar.matchesLunarTarget(
                LunarDate(6, 1, true, 2025), 2025, 6, 1, isLeapMonth = true,
            ),
        )
        // 三十溢出到同名闰月初一：旧校验只查月名会误收，必须判失败，
        // 才会走钳到廿九的重试（如 2017 六月三十 → 廿九 07-22）。
        assertFalse(
            LunarCalendar.matchesLunarTarget(
                LunarDate(6, 1, true, 2017), 2017, 6, 30, isLeapMonth = false,
            ),
        )
        // 钳制后的廿九与目标日 29 一致才收，与 30 不一致。
        assertTrue(
            LunarCalendar.matchesLunarTarget(
                LunarDate(6, 29, false, 2017), 2017, 6, 29, isLeapMonth = false,
            ),
        )
        assertFalse(
            LunarCalendar.matchesLunarTarget(
                LunarDate(6, 29, false, 2017), 2017, 6, 30, isLeapMonth = false,
            ),
        )
        // 闰月目标落回正月、年份/月份不一致都判失败。
        assertFalse(
            LunarCalendar.matchesLunarTarget(
                LunarDate(6, 15, false, 2025), 2025, 6, 15, isLeapMonth = true,
            ),
        )
        assertFalse(
            LunarCalendar.matchesLunarTarget(
                LunarDate(12, 29, false, 2025), 2026, 12, 29, isLeapMonth = false,
            ),
        )
        assertFalse(
            LunarCalendar.matchesLunarTarget(
                LunarDate(2, 1, false, 2026), 2026, 1, 30, isLeapMonth = false,
            ),
        )
    }

    @Test
    fun cellLabelPriority() {
        // 节日优先于初一月名。
        assertEquals("春节", LunarCalendar.cellLabel(LunarDate(1, 1, false), isEve = false))
        // 初一显示月名。
        assertEquals("冬月", LunarCalendar.cellLabel(LunarDate(11, 1, false), isEve = false))
        assertEquals("闰六月", LunarCalendar.cellLabel(LunarDate(6, 1, true), isEve = false))
        // 其余显示农历日。
        assertEquals("初八", LunarCalendar.cellLabel(LunarDate(11, 8, false), isEve = false))
    }
}
