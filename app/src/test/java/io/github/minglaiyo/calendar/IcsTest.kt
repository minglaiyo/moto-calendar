package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.IcsEvent
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun singleEvent(vararg lines: String): IcsEvent {
        val text = buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("BEGIN:VEVENT")
            for (line in lines) appendLine(line)
            appendLine("END:VEVENT")
            appendLine("END:VCALENDAR")
        }
        val events = Ics.parse(text)
        assertEquals(1, events.size)
        return events[0]
    }

    @Test
    fun windowsTimeZoneNamesMapToIana() {
        val cases = mapOf(
            "China Standard Time" to "Asia/Shanghai",
            "Eastern Standard Time" to "America/New_York",
            "GMT Standard Time" to "Europe/London",
            "Tokyo Standard Time" to "Asia/Tokyo",
            "India Standard Time" to "Asia/Kolkata",
            "AUS Eastern Standard Time" to "Australia/Sydney",
            "Pacific Standard Time" to "America/Los_Angeles",
            "Central Standard Time" to "America/Chicago",
            "Mountain Standard Time" to "America/Denver",
            "W. Europe Standard Time" to "Europe/Berlin",
            "UTC" to "UTC",
        )
        for ((windowsName, iana) in cases) {
            val event = singleEvent(
                "DTSTART;TZID=${windowsName}:20261227T090000",
                "DTEND;TZID=${windowsName}:20261227T100000",
                "SUMMARY:会议",
            )
            assertEquals(windowsName, iana, event.timeZoneId)
            assertEquals(LocalDateTime.of(2026, 12, 27, 9, 0), event.start)
            assertEquals(LocalDateTime.of(2026, 12, 27, 10, 0), event.end)
            assertTrue(windowsName, event.warnings.isEmpty())
        }
    }

    @Test
    fun unknownTimeZoneWarnsInsteadOfSilentFloating() {
        val event = singleEvent(
            "DTSTART;TZID=Customized Time Zone:20261227T090000",
            "DTEND;TZID=Customized Time Zone:20261227T100000",
            "SUMMARY:会议",
        )
        assertNull(event.timeZoneId)
        assertEquals(LocalDateTime.of(2026, 12, 27, 9, 0), event.start)
        assertTrue(event.warnings.any { it.contains("Customized Time Zone") })
    }

    @Test
    fun dtendInDifferentZoneConvertsToStartZoneWallClock() {
        // 上海 09:00 开始，东京 11:00 结束：真实时长 1 小时，
        // 结束墙钟换算回上海为 10:00（不按墙钟直减成 2 小时）。
        val event = singleEvent(
            "DTSTART;TZID=Asia/Shanghai:20261227T090000",
            "DTEND;TZID=Tokyo Standard Time:20261227T110000",
            "SUMMARY:跨时区",
        )
        assertEquals("Asia/Shanghai", event.timeZoneId)
        assertEquals(LocalDateTime.of(2026, 12, 27, 10, 0), event.end)
        // 纽约冬令时 09:00（UTC-5）开始，UTC 16:00 结束 → 纽约墙钟 11:00。
        val utcEnd = singleEvent(
            "DTSTART;TZID=America/New_York:20261227T090000",
            "DTEND:20261227T160000Z",
            "SUMMARY:跨时区",
        )
        assertEquals(LocalDateTime.of(2026, 12, 27, 11, 0), utcEnd.end)
    }

    @Test
    fun rdateExdateKeepParameterSemantics() {
        val event = singleEvent(
            "DTSTART;TZID=Asia/Shanghai:20261227T090000",
            "DTEND;TZID=Asia/Shanghai:20261227T100000",
            "RRULE:FREQ=DAILY;COUNT=10",
            // 带 TZID 的多值换算为 UTC 形式。
            "EXDATE;TZID=Asia/Shanghai:20261228T090000,20261229T090000",
            // 第二条 EXDATE（Windows 名）合并进来同样换算。
            "EXDATE;TZID=Eastern Standard Time:20261230T090000",
            // VALUE=DATE 保持日期原样；浮动时间保持墙钟原样。
            "RDATE;VALUE=DATE:20270101,20270102",
            "SUMMARY:系列",
        )
        assertEquals(
            "20261228T010000Z,20261229T010000Z,20261230T140000Z",
            event.exdate,
        )
        assertEquals("20270101,20270102", event.rdate)
        assertTrue(event.warnings.isEmpty())
        // 生成时日期值带回 VALUE=DATE，UTC 值保持 Z 形式，往返不丢。
        val generated = Ics.generate(listOf(event), nowMillis = 0L)
        assertTrue(generated.contains("RDATE;VALUE=DATE:20270101,20270102"))
        assertTrue(
            generated.contains(
                "EXDATE:20261228T010000Z,20261229T010000Z,20261230T140000Z",
            ),
        )
        val reparsed = Ics.parse(generated)[0]
        assertEquals(event.rdate, reparsed.rdate)
        assertEquals(event.exdate, reparsed.exdate)

        val floating = singleEvent(
            "DTSTART:20261227T090000",
            "DTEND:20261227T100000",
            "EXDATE:20261228T090000",
            "SUMMARY:浮动",
        )
        assertEquals("20261228T090000", floating.exdate)

        // 未知 TZID：记警告，按 DTSTART 时区锚定换算，不静默丢语义。
        val unknown = singleEvent(
            "DTSTART;TZID=Asia/Shanghai:20261227T090000",
            "DTEND;TZID=Asia/Shanghai:20261227T100000",
            "EXDATE;TZID=Customized Time Zone:20261228T090000",
            "SUMMARY:系列",
        )
        assertEquals("20261228T010000Z", unknown.exdate)
        assertTrue(unknown.warnings.any { it.contains("Customized Time Zone") })
    }

    @Test
    fun recurrenceIdParsesAndGenerates() {
        val event = singleEvent(
            "UID:series-1",
            "DTSTART;TZID=Asia/Shanghai:20261228T100000",
            "DTEND;TZID=Asia/Shanghai:20261228T110000",
            "RECURRENCE-ID;TZID=Asia/Shanghai:20261227T090000",
            "SUMMARY:例外实例",
        )
        assertEquals(
            Instant.parse("2026-12-27T01:00:00Z").toEpochMilli(),
            event.recurrenceIdMillis,
        )
        val generated = Ics.generate(listOf(event), nowMillis = 0L)
        assertTrue(generated.contains("RECURRENCE-ID:20261227T010000Z"))
        val reparsed = Ics.parse(generated)
        assertEquals(event.recurrenceIdMillis, reparsed[0].recurrenceIdMillis)

        // 全天：RECURRENCE-ID 按 UTC 午夜，生成 VALUE=DATE 形式。
        val allDay = singleEvent(
            "UID:series-2",
            "DTSTART;VALUE=DATE:20270102",
            "DTEND;VALUE=DATE:20270103",
            "RECURRENCE-ID;VALUE=DATE:20270101",
            "SUMMARY:全天例外",
        )
        assertEquals(
            Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(),
            allDay.recurrenceIdMillis,
        )
        val generatedAllDay = Ics.generate(listOf(allDay), nowMillis = 0L)
        assertTrue(generatedAllDay.contains("RECURRENCE-ID;VALUE=DATE:20270101"))
        assertEquals(
            allDay.recurrenceIdMillis,
            Ics.parse(generatedAllDay)[0].recurrenceIdMillis,
        )
    }

    @Test
    fun foldLineDoesNotSplitSurrogatePairs() {
        val title = "会议🎉".repeat(30)
        val event = IcsEvent(
            uid = "fold-1",
            title = title,
            start = LocalDateTime.of(2026, 12, 27, 9, 0),
            end = LocalDateTime.of(2026, 12, 27, 10, 0),
            timeZoneId = "Asia/Shanghai",
        )
        val generated = Ics.generate(listOf(event), nowMillis = 0L)
        for (physicalLine in generated.split("\r\n")) {
            assertTrue(
                physicalLine.toByteArray(Charsets.UTF_8).size <= 75,
            )
            // 行尾不能是高代理、行首（续行空格后）不能是低代理。
            assertTrue(
                physicalLine.isEmpty() ||
                    !Character.isHighSurrogate(physicalLine.last()),
            )
            val firstContent = physicalLine.removePrefix(" ").firstOrNull()
            assertTrue(
                firstContent == null || !Character.isLowSurrogate(firstContent),
            )
        }
        assertEquals(title, Ics.parse(generated)[0].title)
    }

    @Test
    fun generatedUidSeedCoversLocationDescriptionAllDayAndZone() {
        fun uidOf(event: IcsEvent): String =
            Ics.generate(listOf(event), nowMillis = 0L)
                .lines()
                .first { it.startsWith("UID:") }
        val base = IcsEvent(
            title = "会议",
            start = LocalDateTime.of(2026, 12, 27, 9, 0),
            end = LocalDateTime.of(2026, 12, 27, 10, 0),
            timeZoneId = "Asia/Shanghai",
        )
        val uids = listOf(
            uidOf(base),
            uidOf(base.copy(location = "会议室 A")),
            uidOf(base.copy(description = "带电脑")),
            uidOf(base.copy(allDay = true, timeZoneId = null)),
            uidOf(base.copy(timeZoneId = "Asia/Tokyo")),
        )
        assertEquals(uids.size, uids.distinct().size)
        // 同一事件生成 UID 稳定不变。
        assertEquals(uidOf(base), uidOf(base.copy()))
    }
}
