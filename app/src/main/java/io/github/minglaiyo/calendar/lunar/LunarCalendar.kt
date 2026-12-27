package io.github.minglaiyo.calendar.lunar

import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import java.time.LocalDate
import java.time.ZoneId

/** 一天的农历信息。[month] 1..12，[day] 1..30，[isLeapMonth] 闰月，[year] 农历年。 */
data class LunarDate(
    val month: Int,
    val day: Int,
    val isLeapMonth: Boolean,
    val year: Int = 0,
)

/**
 * 农历换算走 Android ICU 的 [ChineseCalendar]（平台实现，含闰月与节气历法），
 * 不搬原包黄历库。名称/节日为纯函数，可单测。
 */
object LunarCalendar {

    private val monthNames = listOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )

    private val dayNames = listOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )

    /** 农历传统节日（不含节气与法定节假日，后者在阶段 4 单独做）。 */
    private val festivals = mapOf(
        (1 to 1) to "春节",
        (1 to 15) to "元宵",
        (2 to 2) to "龙抬头",
        (5 to 5) to "端午",
        (7 to 7) to "七夕",
        (7 to 15) to "中元",
        (8 to 15) to "中秋",
        (9 to 9) to "重阳",
        (12 to 8) to "腊八",
        (12 to 23) to "小年",
    )

    fun from(date: LocalDate): LunarDate {
        // 取本地正午换算，避开午夜/DST 边界把农历日算偏一天。
        val millis = date.atTime(12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val calendar = ChineseCalendar(TimeZone.getDefault())
        calendar.timeInMillis = millis
        return LunarDate(
            month = calendar.get(ChineseCalendar.MONTH) + 1,
            day = calendar.get(ChineseCalendar.DAY_OF_MONTH),
            isLeapMonth = calendar.get(ChineseCalendar.IS_LEAP_MONTH) == 1,
            year = calendar.get(ChineseCalendar.EXTENDED_YEAR),
        )
    }

    /**
     * 农历年月日 → 公历日期（生日/纪念日农历发生推算）。
     * - 闰月：该年无此闰月时退回同名正月（民间惯例）；
     * - 农历三十而该月只有廿九时钳到廿九（月末）。
     * 换算结果与目标农历月不一致（ICU 滚动溢出）时返回 null，调用方跳过该年。
     */
    fun lunarToSolar(year: Int, month: Int, day: Int, isLeapMonth: Boolean): LocalDate? {
        fun convert(leap: Boolean, dayOfMonth: Int): LocalDate? {
            val calendar = ChineseCalendar(TimeZone.getDefault())
            calendar.clear()
            calendar.set(ChineseCalendar.EXTENDED_YEAR, year)
            calendar.set(ChineseCalendar.MONTH, month - 1)
            calendar.set(ChineseCalendar.IS_LEAP_MONTH, if (leap) 1 else 0)
            calendar.set(ChineseCalendar.DAY_OF_MONTH, dayOfMonth)
            // 正午锚定，避开午夜/DST 边界。
            calendar.set(ChineseCalendar.HOUR_OF_DAY, 12)
            val date = java.time.Instant.ofEpochMilli(calendar.timeInMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val back = from(date)
            val monthMatches = back.month == month &&
                back.year == year &&
                (!leap || back.isLeapMonth)
            return if (monthMatches) date else null
        }
        // 先按目标日试，溢出（三十→下月初一）则钳到廿九再试。
        convert(isLeapMonth, day)?.let { return it }
        if (day > 29) convert(isLeapMonth, 29)?.let { return it }
        if (isLeapMonth) {
            convert(false, day)?.let { return it }
            if (day > 29) convert(false, 29)?.let { return it }
        }
        return null
    }

    fun monthName(month: Int, isLeapMonth: Boolean): String {
        val base = monthNames.getOrElse(month - 1) { "" }
        return if (isLeapMonth) "闰$base" else base
    }

    fun dayName(day: Int): String = dayNames.getOrElse(day - 1) { "" }

    fun festivalName(lunar: LunarDate, isEve: Boolean): String? {
        if (isEve) return "除夕"
        if (lunar.isLeapMonth) return null
        return festivals[lunar.month to lunar.day]
    }

    /** 明天是正月初一则今天是除夕。 */
    fun isEve(date: LocalDate): Boolean {
        val tomorrow = from(date.plusDays(1))
        return tomorrow.month == 1 && tomorrow.day == 1 && !tomorrow.isLeapMonth
    }

    /**
     * 月格小字：节日优先，其次初一显示月名，其余显示农历日。
     * [isEve] 由调用方按公历日期算好传入，保持本函数纯净可测。
     */
    fun cellLabel(lunar: LunarDate, isEve: Boolean): String {
        festivalName(lunar, isEve)?.let { return it }
        if (lunar.day == 1) return monthName(lunar.month, lunar.isLeapMonth)
        return dayName(lunar.day)
    }

    fun isFestival(lunar: LunarDate, isEve: Boolean): Boolean =
        festivalName(lunar, isEve) != null

    /** 议程/顶栏用的完整农历，如「农历冬月初八」「农历腊月三十 · 除夕」。 */
    fun fullLabel(date: LocalDate): String {
        val lunar = from(date)
        val base = "农历${monthName(lunar.month, lunar.isLeapMonth)}${dayName(lunar.day)}"
        val festival = festivalName(lunar, isEve(date))
        return if (festival != null) "$base · $festival" else base
    }
}
