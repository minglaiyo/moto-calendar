package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.MoonPhase
import io.github.minglaiyo.calendar.widget.WidgetConfig
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本轮借鉴同行后新增能力：月相、十二时辰、小部件实例配置的纯逻辑回归。 */
class PeerFeaturesTest {

    @Test
    fun `moon phase anchors at reference new moon`() {
        val phase = MoonPhase.of(LocalDate.of(2000, 1, 6))
        assertTrue("参考日应接近新月", phase.illuminationPercent <= 5)
        assertEquals("新月", phase.label)
    }

    @Test
    fun `moon phase reaches full about half a synodic month later`() {
        val phase = MoonPhase.of(LocalDate.of(2000, 1, 21))
        assertTrue("约 15 天后应接近满月", phase.illuminationPercent >= 90)
    }

    @Test
    fun `moon phase labels and illumination stay in range over a year`() {
        val labels = setOf(
            "新月", "蛾眉月", "上弦月", "盈凸月",
            "满月", "亏凸月", "下弦月", "残月",
        )
        var date = LocalDate.of(2026, 1, 1)
        repeat(366) {
            val phase = MoonPhase.of(date)
            assertTrue(phase.label in labels)
            assertTrue(phase.illuminationPercent in 0..100)
            assertTrue(phase.fraction in 0.0..1.0)
            date = date.plusDays(1)
        }
    }

    @Test
    fun `hour luck returns twelve ordered hours with six lucky ones`() {
        val hours = Almanac.hourLuck(LocalDate.of(2026, 12, 30))
        assertEquals(12, hours.size)
        assertEquals("子时", hours.first().name)
        assertEquals("亥时", hours.last().name)
        assertEquals(6, hours.count { it.isLucky })
        assertEquals(hours.filter { it.isLucky }.map { it.name }, Almanac.luckyHours(LocalDate.of(2026, 12, 30)))
        assertTrue(hours.all { it.god.isNotBlank() && it.range.contains(":") })
    }

    @Test
    fun `hour luck starting point rotates with day branch`() {
        val distinctStarts = (0L until 12L).map { offset ->
            val date = LocalDate.of(2026, 12, 30).plusDays(offset)
            Almanac.hourLuck(date).first { it.god == "青龙" }.name
        }.toSet()
        assertTrue("日支不同，青龙起时辰应不同", distinctStarts.size >= 6)
    }

    @Test
    fun `widget config filters events by calendar id`() {
        val event = CalendarEvent(
            eventId = 1L,
            title = "会议",
            beginMillis = 0L,
            endMillis = 3_600_000L,
            allDay = false,
            location = null,
            color = null,
            calendarId = 7L,
        )
        assertTrue(WidgetConfig().accepts(event))
        assertTrue(WidgetConfig(allCalendars = false, calendarIds = setOf(7L)).accepts(event))
        assertTrue(!WidgetConfig(allCalendars = false, calendarIds = setOf(8L)).accepts(event))
        val noCalendar = event.copy(calendarId = null)
        assertTrue(!WidgetConfig(allCalendars = false, calendarIds = setOf(7L)).accepts(noCalendar))
    }
}
