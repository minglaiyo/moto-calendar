package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Holidays
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidayPackTest {

    @After
    fun tearDown() {
        Holidays.setCustomPacks(emptyList())
    }

    private val validJson = """
        {
          "year": 2028,
          "rest": [
            {"name": "元旦", "start": "1-1", "end": "1-3"},
            {"name": "春节", "start": "1-24", "end": "2-1"}
          ],
          "work": [
            {"name": "春节", "date": "1-22"}
          ]
        }
    """.trimIndent()

    @Test
    fun parseValidPack() {
        val pack = HolidayPack.parse(validJson)
        assertNotNull(pack)
        pack!!
        assertEquals(2028, pack.year)
        assertEquals(2, pack.rests.size)
        assertEquals(LocalDate.of(2028, 1, 24), pack.rests[1].start)
        assertEquals(LocalDate.of(2028, 2, 1), pack.rests[1].end)
        assertEquals(9L, pack.rests[1].days)
        assertEquals(1, pack.works.size)
        assertEquals(LocalDate.of(2028, 1, 22), pack.works[0].date)
        assertTrue(pack.summary().contains("2028年"))
    }

    @Test
    fun parseRejectsMalformedOrInvalid() {
        assertNull(HolidayPack.parse(""))
        assertNull(HolidayPack.parse("not json"))
        assertNull(HolidayPack.parse("""[]"""))
        assertNull(HolidayPack.parse("""{"year": 2028}"""))
        assertNull(HolidayPack.parse("""{"year": "2028", "rest": []}"""))
        // 年份越界
        assertNull(HolidayPack.parse("""{"year": 1999, "rest": [{"name":"元旦","start":"1-1","end":"1-1"}]}"""))
        // rest 为空
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": []}"""))
        // 日期非法
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":"元旦","start":"2-30","end":"3-1"}]}"""))
        // 结束早于开始
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":"元旦","start":"1-3","end":"1-1"}]}"""))
        // 缺名字
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":" ","start":"1-1","end":"1-1"}]}"""))
        // rest 区间重叠
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":"A","start":"1-1","end":"1-3"},{"name":"B","start":"1-3","end":"1-4"}]}"""))
        // 调休日落在休假日里
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":"A","start":"1-1","end":"1-3"}],"work":[{"name":"A","date":"1-2"}]}"""))
        // 重复调休日
        assertNull(HolidayPack.parse("""{"year": 2028, "rest": [{"name":"A","start":"1-1","end":"1-3"}],"work":[{"name":"A","date":"1-4"},{"name":"A","date":"1-4"}]}"""))
        // 尾随内容
        assertNull(HolidayPack.parse(validJson + " trailing"))
    }

    @Test
    fun importedPackOverridesBuiltInYearOnly() {
        // 导入前：2028 无标记，2026 是内置数据。
        assertNull(Holidays.mark(LocalDate.of(2028, 1, 1)))
        assertEquals("元旦", Holidays.mark(LocalDate.of(2026, 1, 1))?.name)

        val pack = HolidayPack.parse(validJson)!!
        Holidays.setCustomPacks(listOf(pack))
        assertEquals(listOf(2028), Holidays.importedYears())

        // 2028 按数据包标记（休 + 调休）
        val newYear = Holidays.mark(LocalDate.of(2028, 1, 2))
        assertNotNull(newYear)
        assertTrue(newYear!!.isRest)
        assertEquals("元旦", newYear.name)
        val newYearEve = Holidays.mark(LocalDate.of(2028, 2, 1))
        assertTrue(newYearEve!!.isRest)
        val makeUp = Holidays.mark(LocalDate.of(2028, 1, 22))
        assertNotNull(makeUp)
        assertFalse(makeUp!!.isRest)
        assertEquals("春节", makeUp.name)
        assertNull(Holidays.mark(LocalDate.of(2028, 1, 23)))

        // 内置年份不受影响
        val builtin = Holidays.mark(LocalDate.of(2026, 1, 1))
        assertTrue(builtin!!.isRest)
        assertNull(Holidays.mark(LocalDate.of(2027, 6, 10)))

        // 假期一览按数据包生成
        val arrangements = Holidays.arrangements(2028)
        assertEquals(listOf("元旦", "春节"), arrangements.map { it.name })
        assertEquals(listOf(LocalDate.of(2028, 1, 22)), arrangements[1].workDays)
        assertEquals(9L, arrangements[1].days)

        // 清除后恢复原样
        Holidays.setCustomPacks(emptyList())
        assertNull(Holidays.mark(LocalDate.of(2028, 1, 1)))
        assertEquals("元旦", Holidays.mark(LocalDate.of(2026, 1, 1))?.name)
    }

    @Test
    fun importedPackReplacesBuiltInSameYear() {
        val pack = HolidayPack.parse(validJson)!!
        val overridden = pack.copy(
            year = 2026,
            rests = listOf(HolidayPack.Rest("测试假", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 2))),
            works = emptyList(),
        )
        Holidays.setCustomPacks(listOf(overridden))
        // 2026 内置元旦被替换掉，只认数据包
        assertNull(Holidays.mark(LocalDate.of(2026, 1, 1)))
        val custom = Holidays.mark(LocalDate.of(2026, 3, 1))
        assertNotNull(custom)
        assertEquals("测试假", custom!!.name)
        assertNull(Holidays.mark(LocalDate.of(2026, 2, 14)))
        assertEquals(listOf("测试假"), Holidays.arrangements(2026).map { it.name })
    }
}
