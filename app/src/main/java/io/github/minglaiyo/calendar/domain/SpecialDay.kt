package io.github.minglaiyo.calendar.domain

import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 独立于系统事件的特殊日类型（原版 ReminderList 四类：生日/纪念日/倒计时/提醒）。 */
enum class SpecialKind { BIRTHDAY, ANNIVERSARY, COUNTDOWN, REMINDER }

/**
 * 日期基准：公历 / 农历 / 双提醒（公历与农历同日各提醒一次，原版生日双提醒）。
 * 倒计时与独立提醒只用公历目标日（[SpecialBasis.SOLAR]）。
 */
enum class SpecialBasis { SOLAR, LUNAR, BOTH }

/**
 * 一条生日/纪念日/倒计时/独立提醒，本地存储（不进系统 CalendarProvider）。
 *
 * - [year] 起始年份（出生/纪念起始年），null 表示不记年份（不显示年龄/周年数）；
 *   倒计时与独立提醒为目标年份，恒有值、只发生一次，过后不再发生。
 * - [month]/[day] 公历月日；[lunarMonth]/[lunarDay]/[lunarLeap] 农历月日。
 *   新建时由所选公历日期换算同时存下两套，之后每年各自推算，
 *   双提醒因此不依赖起始年份也能算。
 * - [remindDaysBefore] 提前天数（0=当天），[remindMinuteOfDay] 提醒时刻（分钟）。
 *   独立提醒的 [remindMinuteOfDay] 即目标日当天的触发时刻，
 *   [remindDaysBefore] 恒为 0（不提前）。
 */
data class SpecialDay(
    val id: Long,
    val kind: SpecialKind,
    val name: String,
    val basis: SpecialBasis,
    val year: Int?,
    val month: Int,
    val day: Int,
    val lunarMonth: Int,
    val lunarDay: Int,
    val lunarLeap: Boolean,
    /**
     * 起始农历年，公历等值口径（农历发生的年龄/周年按此算，
     * 与公历起始年可能差一年）。旧版误存的 ICU EXTENDED_YEAR 值（>3000）
     * 在 decode/encode/推算时统一归一化，见 LunarCalendar.normalizeStoredLunarYear。
     */
    val lunarYear: Int? = null,
    val remindDaysBefore: Int = 0,
    val remindMinuteOfDay: Int = 9 * 60,
    val note: String = "",
) {
    val isCountdown: Boolean get() = kind == SpecialKind.COUNTDOWN

    val isReminder: Boolean get() = kind == SpecialKind.REMINDER

    /** 一次性条目（倒计时/独立提醒）：只有目标年月日那一次发生。 */
    val isOneShot: Boolean get() = isCountdown || isReminder
}

/** 一次发生：公历日期 + 是否农历那次 + 该次的年龄/周年数（不记年份为 null）。 */
data class SpecialOccurrence(
    val day: SpecialDay,
    val date: LocalDate,
    val lunar: Boolean,
    val years: Int?,
)

/**
 * 农历→公历换算注入点：生产走 ICU（LunarCalendar.lunarToSolar），
 * 单测注入假实现。返回 null 表示该年无此农历日（调用方跳过该年）。
 */
typealias LunarToSolar = (year: Int, month: Int, day: Int, leap: Boolean) -> LocalDate?

object SpecialDays {

    /** 公历某年月日，月末钳制（2 月 29 日在平年落 2 月 28 日）。 */
    fun solarInYear(year: Int, month: Int, day: Int): LocalDate {
        val first = LocalDate.of(year, month, 1)
        return first.withDayOfMonth(minOf(day, first.lengthOfMonth()))
    }

    /** 某一年内的全部发生（双提醒最多两次，倒计时/独立提醒只有目标年一次）。 */
    fun occurrencesInYear(
        day: SpecialDay,
        year: Int,
        lunarToSolar: LunarToSolar,
    ): List<SpecialOccurrence> {
        if (day.isOneShot) {
            if (year != day.year) return emptyList()
            return listOf(
                SpecialOccurrence(day, solarInYear(year, day.month, day.day), false, null),
            )
        }
        val result = mutableListOf<SpecialOccurrence>()
        if (day.basis == SpecialBasis.SOLAR || day.basis == SpecialBasis.BOTH) {
            result += SpecialOccurrence(
                day,
                solarInYear(year, day.month, day.day),
                lunar = false,
                years = day.year?.let { year - it },
            )
        }
        if (day.basis == SpecialBasis.LUNAR || day.basis == SpecialBasis.BOTH) {
            lunarToSolar(year, day.lunarMonth, day.lunarDay, day.lunarLeap)?.let { date ->
                // 农历年末可能落到次年公历 1 月，仍算该农历年的这次；
                // 年龄按起始农历年算（春节前出生时与公历起始年差一年）。
                // 起始农历年先归一化：内存里若还是旧 EXTENDED 值，年龄不为负。
                val startLunarYear = day.lunarYear
                    ?.let { LunarCalendar.normalizeStoredLunarYear(it) }
                    ?: day.year
                result += SpecialOccurrence(
                    day,
                    date,
                    lunar = true,
                    years = startLunarYear?.let { year - it },
                )
            }
        }
        return result.sortedBy { it.date }
    }

    /** [from]..[to] 闭区间内的发生（月视图标记/议程用），按日期排序。 */
    fun occurrencesBetween(
        days: List<SpecialDay>,
        from: LocalDate,
        to: LocalDate,
        lunarToSolar: LunarToSolar,
    ): List<SpecialOccurrence> {
        if (to.isBefore(from)) return emptyList()
        val result = mutableListOf<SpecialOccurrence>()
        for (day in days) {
            // 农历年末发生可能溢到次年公历，起始年往前多算一年。
            for (year in (from.year - 1)..to.year) {
                for (occurrence in occurrencesInYear(day, year, lunarToSolar)) {
                    if (!occurrence.date.isBefore(from) && !occurrence.date.isAfter(to)) {
                        result += occurrence
                    }
                }
            }
        }
        return result.sortedWith(
            compareBy<SpecialOccurrence> { it.date }.thenBy { it.day.name },
        )
    }

    /** [from] 当天或之后最近一次发生；倒计时/独立提醒已过返回 null。 */
    fun nextOccurrence(
        day: SpecialDay,
        from: LocalDate,
        lunarToSolar: LunarToSolar,
    ): SpecialOccurrence? {
        if (day.isOneShot) {
            val target = solarInYear(day.year ?: return null, day.month, day.day)
            return if (target.isBefore(from)) {
                null
            } else {
                SpecialOccurrence(day, target, lunar = false, years = null)
            }
        }
        // 双提醒/农历年末溢出：从去年扫到后两年足够覆盖最近一次。
        return ((from.year - 1)..(from.year + 2))
            .flatMap { occurrencesInYear(day, it, lunarToSolar) }
            .filter { !it.date.isBefore(from) }
            .minByOrNull { it.date }
    }

    /** 一次性条目（倒计时/独立提醒）的目标日，其余类型返回 null。 */
    fun oneShotTarget(day: SpecialDay): LocalDate? =
        if (day.isOneShot && day.year != null) {
            solarInYear(day.year, day.month, day.day)
        } else {
            null
        }

    /** 倒计时目标日（非倒计时返回 null）。 */
    fun countdownTarget(day: SpecialDay): LocalDate? =
        if (day.isCountdown) oneShotTarget(day) else null

    /** 倒计时剩余天数：正数未到、0 当天、负数已过。 */
    fun countdownDaysLeft(day: SpecialDay, today: LocalDate): Long? =
        countdownTarget(day)?.let { ChronoUnit.DAYS.between(today, it) }

    /**
     * 下一次提醒触发时刻（发生日提前 [SpecialDay.remindDaysBefore] 天的提醒时刻；
     * 独立提醒不提前，目标日当天的触发时刻即提醒时刻），
     * 严格晚于 [now]；无下一次（倒计时/独立提醒已过）返回 null。
     * 当天提醒时刻已过但发生日未到时不再补发，等下一次发生。
     */
    fun nextReminderAt(
        day: SpecialDay,
        now: LocalDateTime,
        lunarToSolar: LunarToSolar,
    ): LocalDateTime? {
        val time = LocalTime.of(
            (day.remindMinuteOfDay / 60).coerceIn(0, 23),
            (day.remindMinuteOfDay % 60).coerceIn(0, 59),
        )
        // 从今天往后逐次发生找第一个触发时刻在未来的（提前量最大 30 天，
        // 故发生日扫描起点只需覆盖 now 之后）。
        var cursor = now.toLocalDate()
        repeat(4) {
            val occurrence = nextOccurrence(day, cursor, lunarToSolar) ?: return null
            // 独立提醒恒不提前：存量数据里即使提前天数非 0 也按 0 算。
            val daysBefore = if (day.isReminder) 0 else day.remindDaysBefore
            val trigger = occurrence.date
                .minusDays(daysBefore.toLong())
                .atTime(time)
            if (trigger.isAfter(now)) return trigger
            cursor = occurrence.date.plusDays(1)
        }
        return null
    }

    /** 发生文案：生日「29岁」、纪念日「5周年」、不记年份/倒计时/独立提醒为空。 */
    fun yearsLabel(occurrence: SpecialOccurrence): String {
        val years = occurrence.years ?: return ""
        if (years < 0) return ""
        return when (occurrence.day.kind) {
            SpecialKind.BIRTHDAY -> if (years == 0) "出生" else "${years}岁"
            SpecialKind.ANNIVERSARY -> if (years == 0) "起始日" else "${years}周年"
            SpecialKind.COUNTDOWN, SpecialKind.REMINDER -> ""
        }
    }

    fun kindLabel(kind: SpecialKind): String = when (kind) {
        SpecialKind.BIRTHDAY -> "生日"
        SpecialKind.ANNIVERSARY -> "纪念日"
        SpecialKind.COUNTDOWN -> "倒计时"
        SpecialKind.REMINDER -> "提醒"
    }

    fun basisLabel(basis: SpecialBasis): String = when (basis) {
        SpecialBasis.SOLAR -> "公历"
        SpecialBasis.LUNAR -> "农历"
        SpecialBasis.BOTH -> "双提醒"
    }

    // ---- 联系人导入生日（纯解析，界面层负责查询与落库） ----

    /** 联系人事件里的生日：[year] 为 null 表示联系人只记了月日。 */
    data class ContactBirthday(val year: Int?, val month: Int, val day: Int)

    /**
     * 解析联系人生日日期串：无年份的「--MM-dd」与带年份的「yyyy-MM-dd」
     * 两种（月日允许一位数）。非法月日、非闰年 2 月 29 日等返回 null，
     * 调用方跳过该联系人；无年份的 2 月 29 日合法（平年发生时钳到 28 日）。
     */
    fun parseContactBirthday(raw: String?): ContactBirthday? {
        val text = raw?.trim().orEmpty()
        val noYear = Regex("^--(\\d{1,2})-(\\d{1,2})$").matchEntire(text)
        val withYear = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$").matchEntire(text)
        val (year, month, day) = when {
            noYear != null -> Triple(
                null,
                noYear.groupValues[1].toInt(),
                noYear.groupValues[2].toInt(),
            )
            withYear != null -> Triple(
                withYear.groupValues[1].toInt(),
                withYear.groupValues[2].toInt(),
                withYear.groupValues[3].toInt(),
            )
            else -> return null
        }
        if (month !in 1..12 || day !in 1..31) return null
        // 借闰年校验月日合法性；带年份时再按该年校验（非闰年无 2 月 29 日）。
        val probeYear = year ?: 2024
        return runCatching { LocalDate.of(probeYear, month, day) }
            .map { ContactBirthday(year, month, day) }
            .getOrNull()
    }

    /** 导入去重键：姓名（去空白、忽略大小写）+ 月日，同名同月日视为同一条。 */
    fun contactBirthdayKey(name: String, month: Int, day: Int): String =
        "${name.trim().lowercase()}|$month|$day"

    // ---- 本地存储序列化（纯字符串，免引入 JSON 依赖，可单测往返） ----

    private fun escape(value: String): String = value
        .replace("%", "%25")
        .replace("|", "%7C")
        .replace("\n", "%0A")
        .replace("\r", "%0D")

    /**
     * 严格反转义：% 必须组成 encode 写出的四种转义之一，
     * 其它 % 序列（截断/手改坏）返回 null，不静默当普通字符收下。
     */
    private fun unescapeStrict(value: String): String? {
        val builder = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c != '%') {
                builder.append(c)
                i++
                continue
            }
            if (i + 2 >= value.length) return null
            when (value.substring(i + 1, i + 3).uppercase()) {
                "25" -> builder.append('%')
                "7C" -> builder.append('|')
                "0A" -> builder.append('\n')
                "0D" -> builder.append('\r')
                else -> return null
            }
            i += 3
        }
        return builder.toString()
    }

    fun encode(days: List<SpecialDay>): String = days.joinToString("\n") { day ->
        listOf(
            day.id.toString(),
            day.kind.name,
            escape(day.name),
            day.basis.name,
            day.year?.toString() ?: "",
            day.month.toString(),
            day.day.toString(),
            day.lunarMonth.toString(),
            day.lunarDay.toString(),
            if (day.lunarLeap) "1" else "0",
            day.remindDaysBefore.toString(),
            day.remindMinuteOfDay.toString(),
            escape(day.note),
            // 落盘只写公历等值农历年：内存里是旧 EXTENDED 值时，
            // 这次保存即完成迁移，不把旧口径再写回去。
            day.lunarYear
                ?.let { LunarCalendar.normalizeStoredLunarYear(it).toString() }
                ?: "",
        ).joinToString("|")
    }

    /**
     * 已落盘文本里是否还有旧版误存的 EXTENDED 农历年（第 14 字段 >3000），
     * 供存储层在读取时判断要不要把归一化结果写回、一次性完成迁移。
     */
    fun needsLunarYearMigration(text: String): Boolean =
        text.lineSequence().any { line ->
            val parts = line.split("|")
            parts.size == 14 &&
                (parts[13].toIntOrNull()
                    ?.let { LunarCalendar.isLegacyExtendedYear(it) } == true)
        }

    /** 年份合理范围（起始年/目标年/农历年归一化后）：防极端值让推算抛错或空转。 */
    private val YEAR_RANGE = 1800..2200

    /** 严格整数：只认可选负号加数字（不收 +5、空格、小数）。 */
    private fun strictInt(raw: String): Int? =
        if (Regex("-?\\d+").matches(raw)) raw.toIntOrNull() else null

    private fun strictLong(raw: String): Long? =
        if (Regex("-?\\d+").matches(raw)) raw.toLongOrNull() else null

    /**
     * 严格解析一行（14 字段），任一字段非法返回 null：
     * id 为正、kind/basis 为合法枚举、姓名非空、转义合法、
     * 年份在 [YEAR_RANGE]（空=不记年份；一次性条目必须有目标年）、
     * 公历月 1..12 且日为该月合法日（2 月 29 日按闰年口径放行，
     * 平年发生时钳到 28 日）、农历月 1..12/日 1..30、闰月 flag 只认 0/1、
     * 提前天数 0..30、提醒时刻 0..1439。
     * 农历年先归一化旧 EXTENDED 值再查范围，旧落盘数据不因此被拒。
     */
    private fun decodeLineStrict(line: String): SpecialDay? {
        val parts = line.split("|")
        if (parts.size != 14) return null
        val id = strictLong(parts[0])?.takeIf { it > 0 } ?: return null
        val kind = SpecialKind.entries.firstOrNull { it.name == parts[1] } ?: return null
        val name = unescapeStrict(parts[2])?.takeIf { it.isNotBlank() } ?: return null
        val basis = SpecialBasis.entries.firstOrNull { it.name == parts[3] } ?: return null
        val year = when {
            parts[4].isEmpty() -> null
            else -> strictInt(parts[4])?.takeIf { it in YEAR_RANGE } ?: return null
        }
        // 倒计时/独立提醒的目标年恒有值，缺了就是坏行。
        if ((kind == SpecialKind.COUNTDOWN || kind == SpecialKind.REMINDER) &&
            year == null
        ) {
            return null
        }
        val month = strictInt(parts[5])?.takeIf { it in 1..12 } ?: return null
        val day = strictInt(parts[6]) ?: return null
        // 借闰年校验月日合法性（4 月 31 日拒、2 月 29 日放行）。
        if (runCatching { LocalDate.of(2024, month, day) }.isFailure) return null
        val lunarMonth = strictInt(parts[7])?.takeIf { it in 1..12 } ?: return null
        val lunarDay = strictInt(parts[8])?.takeIf { it in 1..30 } ?: return null
        val lunarLeap = when (parts[9]) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        val remindDaysBefore = strictInt(parts[10])?.takeIf { it in 0..30 } ?: return null
        val remindMinuteOfDay = strictInt(parts[11])?.takeIf { it in 0..1439 } ?: return null
        val note = unescapeStrict(parts[12]) ?: return null
        val lunarYear = when {
            parts[13].isEmpty() -> null
            else -> strictInt(parts[13])
                ?.let { LunarCalendar.normalizeStoredLunarYear(it) }
                ?.takeIf { it in YEAR_RANGE }
                ?: return null
        }
        return SpecialDay(
            id = id,
            kind = kind,
            name = name,
            basis = basis,
            year = year,
            month = month,
            day = day,
            lunarMonth = lunarMonth,
            lunarDay = lunarDay,
            lunarLeap = lunarLeap,
            remindDaysBefore = remindDaysBefore,
            remindMinuteOfDay = remindMinuteOfDay,
            note = note,
            lunarYear = lunarYear,
        )
    }

    /**
     * 解析失败或字段越界的行跳过（存储损坏时不拖垮整表，
     * 也不让月=13 之类越界值进推算抛错）。空文本返回空表。
     */
    fun decode(text: String): List<SpecialDay> {
        if (text.isBlank()) return emptyList()
        return text.lineSequence().mapNotNull { decodeLineStrict(it) }.toList()
    }

    /**
     * 严格解析整表（备份恢复用）：任一行非法/越界、行间有空行、
     * id 重复都返回 null，调用方整表拒绝、不落盘。
     * 空文本是合法的空表；文本末尾的换行（空行）容忍。
     */
    fun decodeStrict(text: String): List<SpecialDay>? {
        if (text.isBlank()) return emptyList()
        val lines = text.lineSequence().toList().dropLastWhile { it.isEmpty() }
        if (lines.any { it.isBlank() }) return null
        val days = lines.map { decodeLineStrict(it) ?: return null }
        if (days.distinctBy { it.id }.size != days.size) return null
        return days
    }
}
