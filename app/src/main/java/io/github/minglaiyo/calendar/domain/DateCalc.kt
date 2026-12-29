package io.github.minglaiyo.calendar.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 日期推算（日期差 / 日期加减）的纯日期数学，不依赖 Android，便于单测。
 *
 * 工作日口径与历法模块一致：先看内置/导入的节假日与调休（[Holidays.mark]），
 * 无标记时周一到周五算工作日。区间超过内置年份（2025–2027 且无导入数据）时
 * 节假日未知，只按周末判定，UI 上对跨未知年份的区间需如实说明。
 */
object DateCalc {

    enum class Unit(val label: String) {
        DAY("天"),
        WEEK("周"),
        MONTH("月"),
        YEAR("年"),
    }

    /**
     * 两个日期之差。
     * - [days]：结束日 − 起始日，有符号（结束早于起始为负）；
     * - [inclusiveDays]：含首尾两天的总天数（同一天为 1）；
     * - [workdays] / [restDays]：区间（含首尾）内的工作日与休息日天数。
     */
    data class Diff(
        val days: Long,
        val inclusiveDays: Long,
        val workdays: Int,
        val restDays: Int,
    ) {
        val absDays: Long get() = abs(days)
        val weeks: Long get() = absDays / 7
        val extraDays: Long get() = absDays % 7
    }

    /** 是否工作日：调休上班与法定节假日优先，其余按周一至周五。 */
    fun isWorkday(date: LocalDate): Boolean {
        Holidays.mark(date)?.let { return !it.isRest }
        val day = date.dayOfWeek
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY
    }

    /**
     * 某天相对今天的天数口语标签：[days] 为「目标日 − 今天」。
     * 近几天用「今天/明天/后天/昨天/前天」，其余用「距今天还有 N 天 / 已过去 N 天」。
     */
    fun relativeDayLabel(days: Long): String = when (days) {
        0L -> "今天"
        1L -> "明天"
        2L -> "后天"
        -1L -> "昨天"
        -2L -> "前天"
        else -> if (days > 0) "距今天还有 $days 天" else "已过去 ${-days} 天"
    }

    /**
     * 计算 [start] 与 [end] 的日期差。顺序不敏感（反着选按大减小统计工作日），
     * [Diff.days] 保留方向。
     */
    fun diff(start: LocalDate, end: LocalDate): Diff {
        val from = if (start.isAfter(end)) end else start
        val to = if (start.isAfter(end)) start else end
        var work = 0
        var rest = 0
        var cursor = from
        while (!cursor.isAfter(to)) {
            if (isWorkday(cursor)) work++ else rest++
            cursor = cursor.plusDays(1)
        }
        return Diff(
            days = ChronoUnit.DAYS.between(start, end),
            inclusiveDays = ChronoUnit.DAYS.between(from, to) + 1,
            workdays = work,
            restDays = rest,
        )
    }

    /**
     * 日期加减：[amount] 可负；月/年按 java.time 规则钳制到月末
     * （1-31 加 1 月 → 2-28/29，闰日加 1 年 → 2-28）。
     */
    fun shift(start: LocalDate, amount: Long, unit: Unit): LocalDate = when (unit) {
        Unit.DAY -> start.plusDays(amount)
        Unit.WEEK -> start.plusWeeks(amount)
        Unit.MONTH -> start.plusMonths(amount)
        Unit.YEAR -> start.plusYears(amount)
    }
}
