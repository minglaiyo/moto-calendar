package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.lunar.LunarDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 只测纯函数（名称/节日/月格小字）；ICU 换算本身在真机验，
 * 宿主机单测没有 android.icu 实现。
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
