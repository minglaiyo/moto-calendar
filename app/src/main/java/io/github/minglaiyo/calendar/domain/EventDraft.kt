package io.github.minglaiyo.calendar.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** 重复频率（RRULE FREQ）。NONE 表示不重复。 */
enum class RepeatFreq(val rruleValue: String, val label: String, val unitLabel: String) {
    NONE("", "不重复", ""),
    DAILY("DAILY", "每天", "天"),
    WEEKLY("WEEKLY", "每周", "周"),
    MONTHLY("MONTHLY", "每月", "月"),
    YEARLY("YEARLY", "每年", "年"),
}

/** 重复结束方式。 */
enum class RepeatEnd { NEVER, COUNT, UNTIL }

/**
 * 编辑器里的重复设置。能解析成标准规则的走 freq/interval/end；
 * 解析不了的复杂原规则（BYDAY/BYSETPOS 等）原样保留在 [customRule]，
 * 用户不主动改重复类型时不覆盖，避免把别人的规则改坏。
 */
data class RepeatState(
    val freq: RepeatFreq = RepeatFreq.NONE,
    val interval: Int = 1,
    val end: RepeatEnd = RepeatEnd.NEVER,
    val count: Int = 10,
    /** UNTIL 日期（含当天），end == UNTIL 时有效。 */
    val untilDate: LocalDate? = null,
    val customRule: String? = null,
) {
    val isRepeating: Boolean get() = customRule != null || freq != RepeatFreq.NONE

    fun summary(): String {
        if (customRule != null) return "自定义重复"
        if (freq == RepeatFreq.NONE) return "不重复"
        val base = if (interval <= 1) {
            freq.label
        } else {
            "每 $interval ${freq.unitLabel}"
        }
        return when (end) {
            RepeatEnd.NEVER -> base
            RepeatEnd.COUNT -> "$base，共 $count 次"
            RepeatEnd.UNTIL -> "$base，至 ${untilDate?.let { formatDate(it) } ?: ""}"
        }
    }

    /**
     * 生成 RRULE 字符串；不重复返回 null。
     * 全天事件 UNTIL 用日期格式，定时事件用 UTC 时间戳（取 until 当天结束），
     * 两种格式混用会被 Provider 拒绝展开。
     */
    fun toRrule(allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? {
        customRule?.let { return it }
        if (freq == RepeatFreq.NONE) return null
        val parts = mutableListOf("FREQ=${freq.rruleValue}")
        if (interval > 1) parts += "INTERVAL=$interval"
        when (end) {
            RepeatEnd.NEVER -> Unit
            RepeatEnd.COUNT -> parts += "COUNT=${count.coerceAtLeast(1)}"
            RepeatEnd.UNTIL -> untilDate?.let { date ->
                parts += if (allDay) {
                    "UNTIL=${date.format(BASIC_DATE)}"
                } else {
                    val endOfDayUtc = date.plusDays(1).atStartOfDay(zone)
                        .minusSeconds(1).toInstant()
                    "UNTIL=${UTC_DATE_TIME.format(endOfDayUtc)}"
                }
            }
        }
        return parts.joinToString(";")
    }

    companion object {
        private val BASIC_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
        private val UTC_DATE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

        /** 解析 RRULE；复杂规则返回 customRule 原样保留。 */
        fun parse(rrule: String?, zone: ZoneId = ZoneId.systemDefault()): RepeatState {
            if (rrule.isNullOrBlank()) return RepeatState()
            val parts = rrule.split(';')
                .mapNotNull { part ->
                    val kv = part.split('=', limit = 2)
                    if (kv.size == 2) kv[0].trim().uppercase() to kv[1].trim() else null
                }
                .toMap()
            val freq = RepeatFreq.entries.firstOrNull {
                it != RepeatFreq.NONE && it.rruleValue == parts["FREQ"]?.uppercase()
            } ?: return RepeatState(customRule = rrule)
            // 标准规则只认 FREQ/INTERVAL/COUNT/UNTIL，多出任何键都按自定义保留。
            if (parts.keys.any { it !in setOf("FREQ", "INTERVAL", "COUNT", "UNTIL") }) {
                return RepeatState(customRule = rrule)
            }
            val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val count = parts["COUNT"]?.toIntOrNull()
            val untilRaw = parts["UNTIL"]
            return when {
                count != null -> RepeatState(
                    freq = freq,
                    interval = interval,
                    end = RepeatEnd.COUNT,
                    count = count.coerceAtLeast(1),
                )
                untilRaw != null -> RepeatState(
                    freq = freq,
                    interval = interval,
                    end = RepeatEnd.UNTIL,
                    untilDate = parseUntil(untilRaw, zone),
                )
                else -> RepeatState(freq = freq, interval = interval)
            }
        }

        private fun parseUntil(raw: String, zone: ZoneId): LocalDate? = try {
            when {
                raw.length == 8 -> LocalDate.parse(raw, BASIC_DATE)
                raw.endsWith("Z") -> Instant.from(UTC_DATE_TIME.parse(raw))
                    .atZone(zone).toLocalDate()
                else -> LocalDateTime.parse(
                    raw,
                    DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"),
                ).toLocalDate()
            }
        } catch (_: Exception) {
            null
        }
    }
}

/** 提醒提前量文案：0=事件发生时。 */
fun reminderLabel(minutes: Int): String = when {
    minutes <= 0 -> "事件发生时"
    minutes < 60 -> "提前 $minutes 分钟"
    minutes % (60 * 24 * 7) == 0 -> "提前 ${minutes / (60 * 24 * 7)} 周"
    minutes % (60 * 24) == 0 -> "提前 ${minutes / (60 * 24)} 天"
    minutes % 60 == 0 -> "提前 ${minutes / 60} 小时"
    else -> "提前 $minutes 分钟"
}

/** 常用提醒提前量（分钟），编辑器里一键添加。 */
val REMINDER_PRESETS: List<Int> = listOf(0, 5, 10, 15, 30, 60, 120, 60 * 24, 60 * 24 * 2, 60 * 24 * 7)

/**
 * 重复事件必须用 DURATION 而不是 DTEND（CalendarProvider 约束），
 * 把时长毫秒数写成 RFC 2445 duration，如 PT1H、P1D、P1DT2H30M。
 */
fun durationString(durationMillis: Long): String {
    var rest = (durationMillis / 1000).coerceAtLeast(0)
    val days = rest / 86_400
    rest %= 86_400
    val hours = rest / 3_600
    rest %= 3_600
    val minutes = rest / 60
    val seconds = rest % 60
    val builder = StringBuilder("P")
    if (days > 0) builder.append("${days}D")
    if (hours > 0 || minutes > 0 || seconds > 0 || days == 0L) {
        builder.append('T')
        if (hours > 0) builder.append("${hours}H")
        if (minutes > 0) builder.append("${minutes}M")
        if (seconds > 0 || (hours == 0L && minutes == 0L)) builder.append("${seconds}S")
    }
    return builder.toString()
}

private val DURATION_REGEX =
    Regex("""^([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$""")

/** 解析 RFC 2445 duration 为毫秒；解析不了返回 null。 */
fun parseDurationMillis(duration: String?): Long? {
    if (duration.isNullOrBlank()) return null
    val match = DURATION_REGEX.matchEntire(duration.trim().uppercase()) ?: return null
    val (sign, weeks, days, hours, minutes, seconds) = match.destructured
    val totalSeconds = (weeks.toLongOrNull() ?: 0) * 7 * 86_400 +
        (days.toLongOrNull() ?: 0) * 86_400 +
        (hours.toLongOrNull() ?: 0) * 3_600 +
        (minutes.toLongOrNull() ?: 0) * 60 +
        (seconds.toLongOrNull() ?: 0)
    return (if (sign == "-") -totalSeconds else totalSeconds) * 1000
}

fun formatDate(date: LocalDate): String = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"

/**
 * 编辑器草稿。时间统一存本地 [LocalDateTime]（全天时时间部分忽略，
 * endDate 为含当天的最后一天），写 Provider 时再按全天/定时换算。
 */
data class EventDraft(
    val eventId: Long? = null,
    val calendarId: Long? = null,
    val title: String = "",
    val location: String = "",
    val description: String = "",
    val allDay: Boolean = false,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val repeat: RepeatState = RepeatState(),
    /** 提醒提前量（分钟），可多条。 */
    val reminders: List<Int> = listOf(15),
    /** 事件颜色 ARGB；null = 跟随日历颜色。 */
    val color: Int? = null,
) {
    /** 校验错误文案；null 表示可保存。 */
    fun validationError(): String? = when {
        calendarId == null -> "没有可写的日历"
        allDay && end.toLocalDate().isBefore(start.toLocalDate()) -> "结束日期不能早于开始日期"
        !allDay && !end.isAfter(start) -> "结束时间必须晚于开始时间"
        repeat.end == RepeatEnd.UNTIL && repeat.customRule == null &&
            repeat.untilDate != null && repeat.untilDate.isBefore(start.toLocalDate()) ->
            "重复截止日期不能早于开始日期"
        else -> null
    }

    /** 写 Provider 的 DTSTART 毫秒：全天按 UTC 午夜，定时按本地时区。 */
    fun startMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
        if (allDay) {
            start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            start.atZone(zone).toInstant().toEpochMilli()
        }

    /** 写 Provider 的 DTEND 毫秒：全天为最后一天的次日 UTC 午夜（不含）。 */
    fun endMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
        if (allDay) {
            end.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
                .toInstant().toEpochMilli()
        } else {
            end.atZone(zone).toInstant().toEpochMilli()
        }
}
