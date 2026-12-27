package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.ui.distinctWeekEvents
import io.github.minglaiyo.calendar.ui.weekAllDayDates
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeekAllDayTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun event(begin: Long, end: Long, allDay: Boolean = false, title: String = "节日") =
        CalendarEvent(
            eventId = 1L,
            title = title,
            beginMillis = begin,
            endMillis = end,
            allDay = allDay,
            location = null,
            color = null,
        )

    @Test
    fun utcMidnight24hTimedEventIsAllDayOnNominalDate() {
        // 订阅节日常见形态：allDay=false，UTC 2026-12-01 00:00 起、24 小时，
        // 上海本地看是 12-01 08:00 到 12-02 08:00，不能画成两根通栏柱。
        val begin = LocalDate.of(2026, 12, 1).atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val e = event(begin, begin + 86_400_000L)
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), weekAllDayDates(e, shanghai))
    }

    @Test
    fun localMidnightWholeDaysAreAllDay() {
        val begin = LocalDate.of(2026, 12, 5).atStartOfDay(shanghai)
            .toInstant().toEpochMilli()
        val end = LocalDate.of(2026, 12, 7).atStartOfDay(shanghai)
            .toInstant().toEpochMilli()
        assertEquals(
            listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6)),
            weekAllDayDates(event(begin, end), shanghai),
        )
    }

    @Test
    fun timedAndMultiDayPartialEventsStayOnTimeline() {
        val day = LocalDate.of(2026, 12, 1)
        val nine = day.atTime(9, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertNull(weekAllDayDates(event(nine, nine + 3_600_000L), shanghai))
        // 周一 09:00 到周三 17:00 的跨天定时事件不归全天。
        val wedEnd = day.plusDays(2).atTime(17, 0).atZone(shanghai)
            .toInstant().toEpochMilli()
        assertNull(weekAllDayDates(event(nine, wedEnd), shanghai))
        // 08:00 开始但只有 8 小时，不是整天。
        val eight = day.atTime(8, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertNull(weekAllDayDates(event(eight, eight + 8 * 3_600_000L), shanghai))
    }

    @Test
    fun trueAllDayUsesUtcNominalDate() {
        val begin = LocalDate.of(2026, 12, 3).atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val e = event(begin, begin + 86_400_000L, allDay = true)
        assertEquals(listOf(LocalDate.of(2026, 12, 3)), weekAllDayDates(e, shanghai))
    }

    @Test
    fun duplicateSubscriptionsDrawnOnce() {
        val begin = LocalDate.of(2026, 12, 5).atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val a = event(begin, begin + 86_400_000L)
        val b = a.copy(eventId = 2L)
        val c = a.copy(eventId = 3L, title = "另一个节日")
        assertEquals(listOf(a, c), distinctWeekEvents(listOf(a, b, c)))
    }
}
