package io.github.minglaiyo.calendar.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields

/**
 * 月网格/周条的纯日期数学。周起始默认周日（与原版截图一致），
 * 设置项在阶段 5 再开放调整；这里把 firstDayOfWeek 做成参数预留。
 */
object CalendarDates {

    val defaultFirstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY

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

    /** 星期表头顺序，如周日起始：[日, 一, 二, 三, 四, 五, 六]。 */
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

    /**
     * 左侧周数（原版样式）：周日起始、含 1 月 1 日的那周为第 1 周
     * （美式 WeekFields），如 2026-12-27 所在行显示 01。
     */
    fun weekNumber(date: LocalDate): Int =
        date.get(WeekFields.of(DayOfWeek.SUNDAY, 1).weekOfWeekBasedYear())

    fun isWeekend(date: LocalDate): Boolean =
        date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    /** 年视图的 12 个月（1 月到 12 月）。 */
    fun yearMonths(year: Int): List<YearMonth> =
        (1..12).map { month -> YearMonth.of(year, month) }

    /** 把 [date] 平移到 [month] 的同日，月末钳制（如 1 月 31 日 → 2 月 28 日）。 */
    fun sameDayInMonth(date: LocalDate, month: YearMonth): LocalDate =
        month.atDay(minOf(date.dayOfMonth, month.lengthOfMonth()))
}
