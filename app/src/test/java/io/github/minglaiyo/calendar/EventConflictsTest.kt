package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.ConflictSlot
import io.github.minglaiyo.calendar.domain.EventConflicts
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.LineEvents
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventConflictsTest {

    private fun slot(
        id: Long? = null,
        title: String = "A",
        start: Long,
        end: Long,
        allDay: Boolean = false,
    ) = ConflictSlot(id, title, start, end, allDay)

    @Test
    fun overlapsOnlyWhenTimeRangesIntersect() {
        val target = slot(title = "会议", start = 1000, end = 2000)
        // 正常重叠、包含、部分重叠都算
        assertEquals(3, EventConflicts.find(target, listOf(
            slot(1, "重叠", 1500, 2500),
            slot(2, "包含", 1200, 1300),
            slot(3, "被包含", 500, 3000),
            // 相邻不算：结束等于开始
            slot(4, "相邻前", 0, 1000),
            slot(5, "相邻后", 2000, 3000),
            slot(6, "分离", 5000, 6000),
        )).size)
    }

    @Test
    fun resultSortedByStartTimeAndDeduplicated() {
        val target = slot(start = 1000, end = 2000)
        val found = EventConflicts.find(target, listOf(
            slot(2, "后", 1500, 2500),
            slot(1, "前", 500, 1500),
            slot(2, "后", 1500, 2500),
        ))
        assertEquals(listOf("前", "后"), found.map { it.title })
    }

    @Test
    fun excludesItselfOnEdit() {
        val target = slot(id = 7, title = "会议", start = 1000, end = 2000)
        val found = EventConflicts.find(target, listOf(
            slot(7, "会议", 1000, 2000),
            slot(8, "别的会", 1000, 2000),
        ))
        assertEquals(listOf(8L), found.map { it.eventId })
    }

    @Test
    fun allDayDoesNotConflictWithTimed() {
        val dayStart = 86_400_000L
        val allDay = slot(title = "全天", start = dayStart, end = 2 * dayStart, allDay = true)
        val timed = slot(title = "会议", start = dayStart + 3600_000, end = dayStart + 7200_000)
        val otherAllDay = slot(title = "另一个全天", start = dayStart, end = 2 * dayStart, allDay = true)
        assertEquals(listOf("另一个全天"), EventConflicts.find(allDay, listOf(timed, otherAllDay)).map { it.title })
        assertTrue(EventConflicts.find(timed, listOf(allDay)).isEmpty())
        assertFalse(EventConflicts.overlaps(allDay, timed))
    }

    @Test
    fun zeroLengthRangesNeverConflict() {
        val empty = slot(start = 1500, end = 1500)
        assertTrue(EventConflicts.find(empty, listOf(slot(1, "会议", 1000, 2000))).isEmpty())
        val target = slot(start = 1000, end = 2000)
        assertTrue(EventConflicts.find(target, listOf(slot(1, "空", 1200, 1200))).isEmpty())
    }
}

class LineEventsTest {

    @Test
    fun parsesAllDayAndTimedForms() {
        val text = """
            # 注释忽略
            2026-12-31 跨年晚会
            2026-12-31 19:30 跨年电影
            2026/12/30 09:00-10:30 评审会
            2026.12.29 08:15：晨会
        """.trimIndent()
        val result = LineEvents.parse(text)
        assertTrue(result.errors.isEmpty())
        assertEquals(4, result.events.size)

        val allDay = result.events[0]
        assertTrue(allDay.allDay)
        assertEquals("跨年晚会", allDay.title)
        assertEquals(LocalDate.of(2026, 12, 31).atStartOfDay(), allDay.start)
        // ics 全天结束为次日零点（不含）
        assertEquals(LocalDate.of(2027, 1, 1).atStartOfDay(), allDay.end)

        val timed = result.events[1]
        assertFalse(timed.allDay)
        assertEquals(LocalDateTime.of(2026, 12, 31, 19, 30), timed.start)
        assertEquals(LocalDateTime.of(2026, 12, 31, 20, 30), timed.end)

        val ranged = result.events[2]
        assertEquals(LocalDateTime.of(2026, 12, 30, 9, 0), ranged.start)
        assertEquals(LocalDateTime.of(2026, 12, 30, 10, 30), ranged.end)

        val fullWidth = result.events[3]
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 15), fullWidth.start)
        assertEquals("晨会", fullWidth.title)
    }

    @Test
    fun appliesDefaultReminderOnlyWhenRequested() {
        val text = "2026-12-31 19:30 跨年"
        assertEquals(emptyList<Int>(), LineEvents.parse(text, -1).events[0].reminderMinutes)
        assertEquals(emptyList<Int>(), LineEvents.parse(text).events[0].reminderMinutes)
        assertEquals(listOf(15), LineEvents.parse(text, 15).events[0].reminderMinutes)
    }

    @Test
    fun collectsErrorsWithLineNumbersAndKeepsValidLines() {
        val text = """
            2026-13-40 标题
            没有日期的一行
            2026-12-31
            2026-12-31 25:00 标题
            2026-12-31 19:30-19:00 标题
            2026-12-31 19:30-25:00 标题
            2026-12-31 有效
        """.trimIndent()
        val result = LineEvents.parse(text)
        assertEquals(listOf("有效"), result.events.map { it.title })
        assertEquals(6, result.errors.size)
        assertTrue(result.errors[0].startsWith("第 1 行：日期无效"))
        assertTrue(result.errors[2].startsWith("第 3 行：缺少标题"))
        assertTrue(result.errors[0].contains("第 1 行"))
        assertTrue(result.errors[3].contains("开始时间无效"))
        assertTrue(result.errors[4].contains("结束时间必须晚于开始时间"))
        assertTrue(result.errors[5].contains("结束时间无效"))
    }

    @Test
    fun midnightCrossingDefaultDurationGoesToNextDay() {
        val result = LineEvents.parse("2026-12-31 23:30 跨年")
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 30), result.events[0].start)
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 30), result.events[0].end)
    }

    @Test
    fun blankAndBomHandled() {
        val result = LineEvents.parse("\uFEFF\n   \n2026-01-01 元旦\n")
        assertTrue(result.errors.isEmpty())
        assertEquals(1, result.events.size)
        assertEquals("元旦", result.events[0].title)
    }

    @Test
    fun parsedLineEventFitsDraftValidation() {
        // 与导入落库同一路径：LineEvents 产出 IcsEvent，条数合理、时间合法
        val result = LineEvents.parse("2026-12-31 19:30 跨年\n2026-12-31 全天活动", 15)
        assertEquals(2, result.events.size)
        val draft = EventDraft(
            calendarId = 1L,
            title = result.events[1].title,
            start = result.events[1].start,
            end = result.events[1].end.minusDays(1),
            allDay = true,
        )
        assertEquals(null, draft.validationError())
    }
}
