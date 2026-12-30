package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.Holidays
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlmanacTest {

    @Test
    fun `day pillar anchors`() {
        // 已知锚点：1949-10-01 甲子日、2000-01-01 戊午日、2026-12-27 乙亥日。
        assertEquals("甲子", Almanac.of(LocalDate.of(1949, 10, 1)).dayPillar)
        assertEquals("戊午", Almanac.of(LocalDate.of(2000, 1, 1)).dayPillar)
        assertEquals("乙亥", Almanac.of(LocalDate.of(2026, 12, 27)).dayPillar)
    }

    @Test
    fun `2026-12-27 full almanac`() {
        val day = Almanac.of(LocalDate.of(2026, 12, 27))
        assertEquals("丙午", day.yearPillar)
        assertEquals("庚子", day.monthPillar)
        assertEquals("马", day.zodiac)
        // 年柱丙午纳音天河水、日柱乙亥纳音山头火，两者分开标。
        assertEquals("天河水", day.yearNayin)
        assertEquals("山头火", day.dayNayin)
        assertEquals("闭", day.jianchu)
        assertEquals("朱雀", day.huanghei)
        assertFalse(day.isHuangdao)
        assertEquals("冲蛇（巳）", day.chong)
        assertEquals("煞西", day.sha)
        assertEquals("西北", day.xishen)
        assertTrue(day.pengzu[0].startsWith("乙不栽植"))
        assertTrue(day.pengzu[1].startsWith("亥不嫁娶"))
        assertTrue(day.yi.isNotEmpty())
        assertTrue(day.ji.isNotEmpty())
        assertNull(day.solarTerm)
        assertEquals("小寒" to LocalDate.of(2027, 1, 5), day.nextSolarTerm)
    }

    @Test
    fun `year pillar changes at lichun`() {
        // 2026 立春 2 月 4 日：之前仍乙巳年，之后丙午年。
        assertEquals("乙巳", Almanac.of(LocalDate.of(2026, 2, 3)).yearPillar)
        assertEquals("丙午", Almanac.of(LocalDate.of(2026, 2, 4)).yearPillar)
        // 2027 年 1 月（立春前）仍丙午年、辛丑月。
        val jan = Almanac.of(LocalDate.of(2027, 1, 15))
        assertEquals("丙午", jan.yearPillar)
        assertEquals("辛丑", jan.monthPillar)
    }

    @Test
    fun `solar terms 2026`() {
        val terms = Almanac.solarTerms(2026).toMap()
        assertEquals(24, terms.size)
        assertEquals(LocalDate.of(2026, 1, 5), terms["小寒"])
        assertEquals(LocalDate.of(2026, 2, 4), terms["立春"])
        assertEquals(LocalDate.of(2026, 4, 5), terms["清明"])
        assertEquals(LocalDate.of(2026, 6, 21), terms["夏至"])
        assertEquals(LocalDate.of(2026, 12, 7), terms["大雪"])
        assertEquals(LocalDate.of(2026, 12, 22), terms["冬至"])
        assertEquals("冬至", Almanac.solarTermOn(LocalDate.of(2026, 12, 22)))
        assertNull(Almanac.solarTermOn(LocalDate.of(2026, 12, 27)))
    }

    @Test
    fun `holiday marks 2026 and 2027`() {
        val newYear = Holidays.mark(LocalDate.of(2026, 1, 1))
        assertEquals("元旦", newYear?.name)
        assertTrue(newYear!!.isRest)
        // 2026-01-04 周日调休上班。
        val work = Holidays.mark(LocalDate.of(2026, 1, 4))
        assertEquals("元旦", work?.name)
        assertFalse(work!!.isRest)
        // 2026 春节 2/15–2/23，2/14 与 2/28 上班。
        assertTrue(Holidays.mark(LocalDate.of(2026, 2, 17))!!.isRest)
        assertFalse(Holidays.mark(LocalDate.of(2026, 2, 14))!!.isRest)
        assertFalse(Holidays.mark(LocalDate.of(2026, 2, 28))!!.isRest)
        // 2027 端午只放 6/9 一天。
        assertTrue(Holidays.mark(LocalDate.of(2027, 6, 9))!!.isRest)
        assertNull(Holidays.mark(LocalDate.of(2027, 6, 10)))
        // 普通日子与数据范围外无标记。
        assertNull(Holidays.mark(LocalDate.of(2026, 12, 27)))
        assertNull(Holidays.mark(LocalDate.of(2028, 1, 1)))
    }

    @Test
    fun `arrangements 2027`() {
        val arrangements = Holidays.arrangements(2027)
        assertEquals(7, arrangements.size)
        val spring = arrangements.first { it.name == "春节" }
        assertEquals(9L, spring.days)
        assertEquals(
            listOf(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 14)),
            spring.workDays,
        )
    }
}
