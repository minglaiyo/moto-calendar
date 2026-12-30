package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.ui.theme.CalendarMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTokensTest {

    @Test
    fun regularPhoneKeepsOriginalGridHeight() {
        val cell = CalendarMetrics.cellHeight(800, 1.0f)
        assertEquals(66f, cell.value, 0.01f)
        assertEquals(426f, CalendarMetrics.expandedHeight(cell).value, 0.01f)
        assertEquals(360f, CalendarMetrics.collapseRange(cell).value, 0.01f)
    }

    @Test
    fun smallScreenShrinksGridButKeepsTouchTarget() {
        val cell = CalendarMetrics.cellHeight(640, 1.0f)
        assertTrue("小屏应收窄格高", cell.value < 66f)
        assertTrue("触控目标不低于 48dp", cell.value >= 48f)
        assertEquals(
            CalendarMetrics.expandedHeight(cell).value - cell.value,
            CalendarMetrics.collapseRange(cell).value,
            0.01f,
        )
    }

    @Test
    fun landscapeNeverExceedsMinimumTouchTarget() {
        val cell = CalendarMetrics.cellHeight(360, 1.0f)
        assertEquals(48f, cell.value, 0.01f)
        assertEquals(318f, CalendarMetrics.expandedHeight(cell).value, 0.01f)
    }

    @Test
    fun largeFontGrowsCellWithinCap() {
        val normal = CalendarMetrics.cellHeight(900, 1.0f)
        val large = CalendarMetrics.cellHeight(900, 1.5f)
        assertTrue("大字体应给日期格更多行高", large.value > normal.value)
        assertTrue("不得超过上限", large.value <= 82f)
    }
}
