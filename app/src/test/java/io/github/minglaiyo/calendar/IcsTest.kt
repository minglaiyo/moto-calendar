package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.IcsEvent
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IcsTest {

    @Test
    fun parseTimedEventWithAlarmAndRrule() {
        val text = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:abc-123@example.com
            DTSTART;TZID=Asia/Shanghai:20261227T090000
            DTEND;TZID=Asia/Shanghai:20261227T100000
            SUMMARY:周会\, 第一场
            LOCATION:会议室 A
            DESCRIPTION:带电脑\n带水杯
            RRULE:FREQ=WEEKLY;COUNT=10
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER:-PT15M
            END:VALARM
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val events = Ics.parse(text)
        assertEquals(1, events.size)
        val event = events[0]
        assertEquals("abc-123@example.com", event.uid)
        assertEquals("周会, 第一场", event.title)
        assertEquals("会议室 A", event.location)
        assertEquals("带电脑\n带水杯", event.description)
        assertEquals(LocalDateTime.of(2026, 12, 27, 9, 0), event.start)
        assertEquals(LocalDateTime.of(2026, 12, 27, 10, 0), event.end)
        assertEquals("Asia/Shanghai", event.timeZoneId)
        assertEquals("FREQ=WEEKLY;COUNT=10", event.rrule)
        assertEquals(listOf(15), event.reminderMinutes)
    }

    @Test
    fun parseAllDayAndDurationAndFoldedLines() {
        val text = "BEGIN:VCALENDAR\r\n" +
            "BEGIN:VEVENT\r\n" +
            "DTSTART;VALUE=DATE:20270101\r\n" +
            "DTEND;VALUE=DATE:20270103\r\n" +
            "SUMMARY:元旦假期这是一个很长的标题需要折行继续\r\n" +
            " 接着写\r\n" +
            "END:VEVENT\r\n" +
            "BEGIN:VEVENT\r\n" +
            "DTSTART:20261227T010000Z\r\n" +
            "DURATION:PT2H\r\n" +
            "SUMMARY:UTC 事件\r\n" +
            "END:VEVENT\r\n" +
            "BEGIN:VEVENT\r\n" +
            "SUMMARY:没有开始时间，跳过\r\n" +
            "END:VEVENT\r\n" +
            "END:VCALENDAR\r\n"
        val events = Ics.parse(text)
        assertEquals(2, events.size)
        assertTrue(events[0].allDay)
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), events[0].start)
        assertEquals(LocalDateTime.of(2027, 1, 3, 0, 0), events[0].end)
        assertTrue(events[0].title.endsWith("接着写"))
        assertEquals(2L, java.time.Duration.between(events[1].start, events[1].end).toHours())
    }

    @Test
    fun generateThenParseRoundTrip() {
        val original = listOf(
            IcsEvent(
                uid = "uid-1",
                title = "标题;含,特殊\\字符",
                location = "地点",
                description = "第一行\n第二行",
                allDay = false,
                start = LocalDateTime.of(2026, 12, 27, 9, 30),
                end = LocalDateTime.of(2026, 12, 27, 10, 30),
                timeZoneId = "Asia/Shanghai",
                rrule = "FREQ=DAILY;COUNT=5",
                reminderMinutes = listOf(0, 60, 1440),
            ),
            IcsEvent(
                uid = "uid-2",
                title = "全天",
                allDay = true,
                start = LocalDateTime.of(2027, 2, 6, 0, 0),
                end = LocalDateTime.of(2027, 2, 7, 0, 0),
            ),
        )
        val parsed = Ics.parse(Ics.generate(original, nowMillis = 0L))
        assertEquals(original, parsed)
    }
}
