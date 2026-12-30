package io.github.minglaiyo.calendar.lunar

import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import java.time.LocalDate
import java.time.ZoneId

/**
 * 一天的农历信息。[month] 1..12，[day] 1..30，[isLeapMonth] 闰月，
 * [year] 公历等值农历年（2026 年春节所在的农历年记为 2026，
 * 春节前一天仍属 2025 农历年），不是 ICU 的 EXTENDED_YEAR。
 */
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

    /**
     * ICU ChineseCalendar.EXTENDED_YEAR 与公历等值农历年的差：
     * EXTENDED_YEAR 自公元前 2637 年（黄帝纪年第 61 年）起顺序计数、该年为 1，
     * 故公元纪年 Y 的农历年 EXTENDED_YEAR = Y + 2637（如 2026 农历年 = 4663）。
     * 已知日期交叉核对：2026-02-17 农历正月初一、2025-01-29 农历正月初一、
     * 2026-09-25 农历八月十五，相关年（related year）均为公历等值年。
     * 本应用对外一律用公历等值农历年，EXTENDED_YEAR 只在 ICU 边界换算。
     */
    const val EXTENDED_YEAR_OFFSET = 2637

    /**
     * 已落盘旧值判定阈值：旧版把 EXTENDED_YEAR 直接存进农历年字段，
     * 现代年份的旧值都在 4600 上下；大于此值视为旧 EXTENDED 值。
     * 正常公历等值农历年（生日/纪念日/节日推算）不会超过此值，不受影响。
     */
    const val LEGACY_EXTENDED_YEAR_THRESHOLD = 3000

    /** 公历等值农历年 → ICU EXTENDED_YEAR（纯函数，可单测）。 */
    fun toExtendedYear(lunarYear: Int): Int = lunarYear + EXTENDED_YEAR_OFFSET

    /** ICU EXTENDED_YEAR → 公历等值农历年（纯函数，可单测）。 */
    fun fromExtendedYear(extendedYear: Int): Int = extendedYear - EXTENDED_YEAR_OFFSET

    /** 该值是否像旧版误存的 EXTENDED_YEAR（纯函数，可单测）。 */
    fun isLegacyExtendedYear(year: Int): Boolean = year > LEGACY_EXTENDED_YEAR_THRESHOLD

    /**
     * 归一化可能来自旧版落盘的农历年：旧 EXTENDED 值减偏移，
     * 正常公历等值年原样返回（纯函数，可单测）。
     */
    fun normalizeStoredLunarYear(year: Int): Int =
        if (isLegacyExtendedYear(year)) fromExtendedYear(year) else year

    /**
     * 回读校验（纯函数，可单测）：换算结果 [back] 须与目标农历年月日、
     * 闰月标记完全一致。非闰目标也要查闰月与日：农历三十遇廿九月时
     * ICU 会滚动到下月初一，若下月恰是同名闰月，只查月名会误收闰月初一，
     * 比钳到廿九晚一天（如 2017 六月廿九为 2017-07-22、闰六月初一为 07-23）。
     */
    fun matchesLunarTarget(
        back: LunarDate,
        year: Int,
        month: Int,
        day: Int,
        isLeapMonth: Boolean,
    ): Boolean = back.year == year &&
        back.month == month &&
        back.day == day &&
        back.isLeapMonth == isLeapMonth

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
            // EXTENDED_YEAR 换回公历等值农历年，与调用方口径统一。
            year = fromExtendedYear(calendar.get(ChineseCalendar.EXTENDED_YEAR)),
        )
    }

    /**
     * 农历年月日 → 公历日期（生日/纪念日农历发生推算）。
     * [year] 为公历等值农历年（如 2026 年正月初一传 2026，得 2026-02-17）；
     * 旧版误存的 EXTENDED 值（>3000）在此归一化，编辑器等使用处不必各自处理。
     * - 闰月：该年无此闰月时退回同名正月（民间惯例）；
     * - 农历三十而该月只有廿九时钳到廿九（月末）。
     * 换算结果回读与目标农历年月日/闰月不一致（ICU 滚动溢出）时返回 null，
     * 调用方跳过该年（钳制/闰月回退的重试见下）。
     */
    fun lunarToSolar(year: Int, month: Int, day: Int, isLeapMonth: Boolean): LocalDate? {
        val lunarYear = normalizeStoredLunarYear(year)
        fun convert(leap: Boolean, dayOfMonth: Int): LocalDate? {
            val calendar = ChineseCalendar(TimeZone.getDefault())
            calendar.clear()
            calendar.set(ChineseCalendar.EXTENDED_YEAR, toExtendedYear(lunarYear))
            calendar.set(ChineseCalendar.MONTH, month - 1)
            calendar.set(ChineseCalendar.IS_LEAP_MONTH, if (leap) 1 else 0)
            calendar.set(ChineseCalendar.DAY_OF_MONTH, dayOfMonth)
            // 正午锚定，避开午夜/DST 边界。
            calendar.set(ChineseCalendar.HOUR_OF_DAY, 12)
            val date = java.time.Instant.ofEpochMilli(calendar.timeInMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            val back = from(date)
            // 年/月/日/闰月全查：三十溢出到同名闰月初一也要判失败，
            // 才会走下面钳到廿九的重试，而不是晚一天。
            val matches = matchesLunarTarget(back, lunarYear, month, dayOfMonth, leap)
            return if (matches) date else null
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
     * [showFestival] 为 false（节日开关关）时不显示农历节日名（含除夕），
     * 只回落到月名/农历日，月视图与小组件共用此口径。
     */
    fun cellLabel(lunar: LunarDate, isEve: Boolean, showFestival: Boolean = true): String {
        if (showFestival) festivalName(lunar, isEve)?.let { return it }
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
