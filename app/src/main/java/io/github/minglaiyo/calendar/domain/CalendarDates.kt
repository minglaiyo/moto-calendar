package io.github.minglaiyo.calendar.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 月/周网格的纯日期数学。周起始默认周一（与国内日历习惯一致），
 * 设置项在阶段 5 再开放调整；这里把 firstDayOfWeek 做成参数预留。
 */
object CalendarDates {

    val defaultFirstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY

    /** 月视图固定 6 行 × 7 列 = 42 格，含上下月补位，滑月时高度不跳。 */
    fun monthGrid(
        month: YearMonth,
        firstDayOfWeek: DayOfWeek = defaultFirstDayOfWeek,
    ): List<LocalDate> {
        val first = month.atDay(1)
        val shift = (first.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
        val start = first.minusDays(shift.toLong())
        return (0 until 42).map { start.plusDays(it.toLong()) }
    }

    /** [date] 所在周的 7 天（周条用）。 */
    fun weekOf(
        date: LocalDate,
        firstDayOfWeek: DayOfWeek = defaultFirstDayOfWeek,
    ): List<LocalDate> {
        val shift = (date.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
        val start = date.minusDays(shift.toLong())
        return (0 until 7).map { start.plusDays(it.toLong()) }
    }

    /** 星期表头顺序，如周一起始：[一, 二, 三, 四, 五, 六, 日]。 */
    fun weekdayHeader(
        firstDayOfWeek: DayOfWeek = defaultFirstDayOfWeek,
    ): List<DayOfWeek> = (0 until 7).map {
        DayOfWeek.of((firstDayOfWeek.value - 1 + it) % 7 + 1)
    }

    fun weekdayName(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }

    fun isWeekend(date: LocalDate): Boolean =
        date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
}
