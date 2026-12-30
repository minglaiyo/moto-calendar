package io.github.minglaiyo.calendar

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.lunar.LunarDate
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 农历换算设备测试：换算依赖 Android ICU（ChineseCalendar），
 * 宿主机单测跑不了，故已知日期放 androidTest 在真机/模拟器上验。
 * 日期取自 LunarCalendarTest 注释里列出的交叉核对值。
 */
@RunWith(AndroidJUnit4::class)
class LunarCalendarDeviceTest {

    @Test
    fun lunarToSolarKnownDates() {
        // 春节/元宵/中秋：公历等值农历年与 EXTENDED_YEAR 偏移 2637 的核对点。
        assertEquals(
            LocalDate.of(2026, 2, 17),
            LunarCalendar.lunarToSolar(2026, 1, 1, isLeapMonth = false),
        )
        assertEquals(
            LocalDate.of(2025, 1, 29),
            LunarCalendar.lunarToSolar(2025, 1, 1, isLeapMonth = false),
        )
        assertEquals(
            LocalDate.of(2026, 9, 25),
            LunarCalendar.lunarToSolar(2026, 8, 15, isLeapMonth = false),
        )
        assertEquals(
            LocalDate.of(2026, 3, 3),
            LunarCalendar.lunarToSolar(2026, 1, 15, isLeapMonth = false),
        )
    }

    @Test
    fun fromSolarKnownDates() {
        assertEquals(
            LunarDate(month = 1, day = 1, isLeapMonth = false, year = 2026),
            LunarCalendar.from(LocalDate.of(2026, 2, 17)),
        )
        // 春节前一天仍属上一农历年（腊月廿九），农历年在春节翻年。
        assertEquals(
            LunarDate(month = 12, day = 29, isLeapMonth = false, year = 2025),
            LunarCalendar.from(LocalDate.of(2026, 2, 16)),
        )
        assertTrue(LunarCalendar.isEve(LocalDate.of(2026, 2, 16)))
        assertEquals(
            LunarDate(month = 8, day = 15, isLeapMonth = false, year = 2026),
            LunarCalendar.from(LocalDate.of(2026, 9, 25)),
        )
    }

    @Test
    fun lunarDayThirtyClampsToTwentyNine() {
        // 2017 六月只有廿九：三十钳到六月廿九 07-22，
        // 不能溢出成闰六月初一的 07-23。
        assertEquals(
            LocalDate.of(2017, 7, 22),
            LunarCalendar.lunarToSolar(2017, 6, 30, isLeapMonth = false),
        )
        assertEquals(
            LunarDate(month = 6, day = 1, isLeapMonth = true, year = 2017),
            LunarCalendar.from(LocalDate.of(2017, 7, 23)),
        )
    }

    @Test
    fun cellLabelHidesFestivalWhenSwitchOff() {
        // 节日开关关：春节只显示月名、中秋/除夕只显示农历日。
        assertEquals(
            "正月",
            LunarCalendar.cellLabel(
                LunarDate(1, 1, false, 2026),
                isEve = false,
                showFestival = false,
            ),
        )
        assertEquals(
            "十五",
            LunarCalendar.cellLabel(
                LunarDate(8, 15, false, 2026),
                isEve = false,
                showFestival = false,
            ),
        )
        assertEquals(
            "廿九",
            LunarCalendar.cellLabel(
                LunarDate(12, 29, false, 2025),
                isEve = true,
                showFestival = false,
            ),
        )
        // 开关开时节日名照常优先。
        assertEquals(
            "春节",
            LunarCalendar.cellLabel(
                LunarDate(1, 1, false, 2026),
                isEve = false,
                showFestival = true,
            ),
        )
    }
}
