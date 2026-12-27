package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.RepeatEnd
import io.github.minglaiyo.calendar.domain.RepeatFreq
import io.github.minglaiyo.calendar.domain.RepeatState
import io.github.minglaiyo.calendar.domain.durationString
import io.github.minglaiyo.calendar.domain.parseDurationMillis
import io.github.minglaiyo.calendar.domain.reminderLabel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventDraftTest {

    @Test
    fun `rrule build standard rules`() {
        assertNull(RepeatState().toRrule(allDay = false))
        assertEquals(
            "FREQ=DAILY",
            RepeatState(freq = RepeatFreq.DAILY).toRrule(allDay = false),
        )
        assertEquals(
            "FREQ=WEEKLY;INTERVAL=2;COUNT=10",
            RepeatState(
                freq = RepeatFreq.WEEKLY,
                interval = 2,
                end = RepeatEnd.COUNT,
                count = 10,
            ).toRrule(allDay = false),
        )
        assertEquals(
            "FREQ=MONTHLY;UNTIL=20271231",
            RepeatState(
                freq = RepeatFreq.MONTHLY,
                end = RepeatEnd.UNTIL,
                untilDate = LocalDate.of(2027, 12, 31),
            ).toRrule(allDay = true),
        )
    }

    @Test
    fun `rrule parse roundtrip and custom preserved`() {
        val parsed = RepeatState.parse("FREQ=WEEKLY;INTERVAL=2;COUNT=10")
        assertEquals(RepeatFreq.WEEKLY, parsed.freq)
        assertEquals(2, parsed.interval)
        assertEquals(RepeatEnd.COUNT, parsed.end)
        assertEquals(10, parsed.count)
        assertEquals("FREQ=WEEKLY;INTERVAL=2;COUNT=10", parsed.toRrule(allDay = false))

        val until = RepeatState.parse("FREQ=DAILY;UNTIL=20270131")
        assertEquals(LocalDate.of(2027, 1, 31), until.untilDate)

        val custom = RepeatState.parse("FREQ=MONTHLY;BYDAY=1MO")
        assertEquals("FREQ=MONTHLY;BYDAY=1MO", custom.customRule)
        assertEquals("FREQ=MONTHLY;BYDAY=1MO", custom.toRrule(allDay = false))

        assertEquals(RepeatFreq.NONE, RepeatState.parse(null).freq)
        assertEquals(RepeatFreq.NONE, RepeatState.parse("").freq)
    }

    @Test
    fun `duration build and parse`() {
        assertEquals("PT1H", durationString(3_600_000))
        assertEquals("P1D", durationString(86_400_000))
        assertEquals("P1DT2H30M", durationString(86_400_000 + 2 * 3_600_000 + 30 * 60_000))
        assertEquals("PT0S", durationString(0))
        assertEquals(3_600_000L, parseDurationMillis("PT1H"))
        assertEquals(7 * 86_400_000L, parseDurationMillis("P1W"))
        assertEquals(90 * 60_000L, parseDurationMillis("PT1H30M"))
        assertNull(parseDurationMillis(null))
        assertNull(parseDurationMillis("garbage"))
    }

    @Test
    fun `reminder labels`() {
        assertEquals("事件发生时", reminderLabel(0))
        assertEquals("提前 15 分钟", reminderLabel(15))
        assertEquals("提前 1 小时", reminderLabel(60))
        assertEquals("提前 1 天", reminderLabel(60 * 24))
        assertEquals("提前 1 周", reminderLabel(60 * 24 * 7))
    }

    @Test
    fun `all day millis use utc and exclusive end`() {
        val draft = EventDraft(
            calendarId = 1,
            allDay = true,
            start = LocalDateTime.of(2027, 1, 1, 0, 0),
            end = LocalDateTime.of(2027, 1, 1, 0, 0),
        )
        assertEquals(86_400_000L, draft.endMillis() - draft.startMillis())
        assertNull(draft.validationError())
    }

    @Test
    fun `validation catches bad ranges`() {
        val base = EventDraft(
            calendarId = 1,
            start = LocalDateTime.of(2027, 1, 1, 10, 0),
            end = LocalDateTime.of(2027, 1, 1, 9, 0),
        )
        assertEquals("结束时间必须晚于开始时间", base.validationError())
        assertEquals(
            "没有可写的日历",
            base.copy(calendarId = null, end = base.start.plusHours(1)).validationError(),
        )
        val zone = ZoneId.of("Asia/Shanghai")
        val timed = base.copy(end = base.start.plusHours(2))
        assertEquals(2 * 3_600_000L, timed.endMillis(zone) - timed.startMillis(zone))
    }
}
