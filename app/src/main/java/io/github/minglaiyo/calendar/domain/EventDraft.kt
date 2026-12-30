package io.github.minglaiyo.calendar.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Base64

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
        private val BASIC_DATE: DateTimeFormatter =
            DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT)
        private val UTC_DATE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
                .withResolverStyle(ResolverStyle.STRICT)
                .withZone(ZoneOffset.UTC)
        private val LOCAL_DATE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss")
                .withResolverStyle(ResolverStyle.STRICT)

        /**
         * 解析 RRULE；复杂规则返回 customRule 原样保留。
         * 严格匹配才走标准模型：任何键重复/畸形、INTERVAL/COUNT 非法、
         * COUNT 与 UNTIL 同存、UNTIL 解析失败或不是当天 23:59:59，
         * 都整条转 customRule——否则只改标题也可能把有限系列改成无限，
         * 或把截止时刻推迟到日终多展开一次。
         */
        fun parse(rrule: String?, zone: ZoneId = ZoneId.systemDefault()): RepeatState {
            if (rrule.isNullOrBlank()) return RepeatState()
            val parts = mutableMapOf<String, String>()
            for (part in rrule.split(';')) {
                val kv = part.split('=', limit = 2)
                if (kv.size != 2) return RepeatState(customRule = rrule)
                val key = kv[0].trim().uppercase()
                val value = kv[1].trim()
                if (key.isEmpty() || value.isEmpty() || parts.put(key, value) != null) {
                    return RepeatState(customRule = rrule)
                }
            }
            val freq = RepeatFreq.entries.firstOrNull {
                it != RepeatFreq.NONE && it.rruleValue == parts["FREQ"]?.uppercase()
            } ?: return RepeatState(customRule = rrule)
            // 标准规则只认 FREQ/INTERVAL/COUNT/UNTIL，多出任何键都按自定义保留。
            if (parts.keys.any { it !in setOf("FREQ", "INTERVAL", "COUNT", "UNTIL") }) {
                return RepeatState(customRule = rrule)
            }
            val intervalRaw = parts["INTERVAL"]
            val interval = if (intervalRaw == null) {
                1
            } else {
                intervalRaw.toIntOrNull()?.takeIf { it >= 1 }
                    ?: return RepeatState(customRule = rrule)
            }
            val countRaw = parts["COUNT"]
            val count = if (countRaw == null) {
                null
            } else {
                countRaw.toIntOrNull()?.takeIf { it >= 1 }
                    ?: return RepeatState(customRule = rrule)
            }
            val untilRaw = parts["UNTIL"]
            if (count != null && untilRaw != null) return RepeatState(customRule = rrule)
            return when {
                count != null -> RepeatState(
                    freq = freq,
                    interval = interval,
                    end = RepeatEnd.COUNT,
                    count = count,
                )
                untilRaw != null -> {
                    val untilDate = parseUntil(untilRaw, zone)
                        ?: return RepeatState(customRule = rrule)
                    RepeatState(
                        freq = freq,
                        interval = interval,
                        end = RepeatEnd.UNTIL,
                        untilDate = untilDate,
                    )
                }
                else -> RepeatState(freq = freq, interval = interval)
            }
        }

        /**
         * UNTIL 只认三种可无损往返的形态：日期（全天）、
         * 事件时区当天 23:59:59 的 UTC 时间戳、本地 23:59:59。
         * 其他时刻返回 null，整条规则转 customRule 原样保留。
         */
        private fun parseUntil(raw: String, zone: ZoneId): LocalDate? = try {
            when {
                raw.length == 8 -> LocalDate.parse(raw, BASIC_DATE)
                raw.endsWith("Z") -> {
                    val zoned = Instant.from(UTC_DATE_TIME.parse(raw)).atZone(zone)
                    if (zoned.toLocalTime() == java.time.LocalTime.of(23, 59, 59)) {
                        zoned.toLocalDate()
                    } else {
                        null
                    }
                }
                else -> {
                    val local = LocalDateTime.parse(raw, LOCAL_DATE_TIME)
                    if (local.toLocalTime() == java.time.LocalTime.of(23, 59, 59)) {
                        local.toLocalDate()
                    } else {
                        null
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * 一条提醒：提前量 + 方式。method 与 CalendarContract.Reminders.METHOD_* 同值
 * （0 默认 / 1 弹窗 / 2 邮件 / 3 短信），整表替换时原样保留，
 * 不能把邮件/短信提醒全改成弹窗。
 */
data class EventReminder(val minutes: Int, val method: Int = METHOD_ALERT) {
    companion object {
        const val METHOD_DEFAULT = 0
        const val METHOD_ALERT = 1
        const val METHOD_EMAIL = 2
        const val METHOD_SMS = 3
    }
}

fun reminderLabel(reminder: EventReminder): String {
    val base = reminderLabel(reminder.minutes)
    return when (reminder.method) {
        EventReminder.METHOD_EMAIL -> "$base（邮件）"
        EventReminder.METHOD_SMS -> "$base（短信）"
        EventReminder.METHOD_DEFAULT, EventReminder.METHOD_ALERT -> base
        else -> "$base（方式 ${reminder.method}）"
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
    /** 提醒（提前量+方式），可多条。 */
    val reminders: List<EventReminder> = listOf(EventReminder(15)),
    /** 事件颜色 ARGB；null = 跟随日历颜色。 */
    val color: Int? = null,
    /**
     * 事件时区 id：编辑已有定时事件时先保留原时区，编辑器里可改选
     * （常用时区或系统时区），保存时按所选时区锚定墙钟起止时间；
     * null = 跟随系统时区。全天事件不用此字段，固定 UTC。
     */
    val timeZoneId: String? = null,
    /** 复杂事件（RDATE/EXDATE/例外实例）锁定重复编辑，避免改坏系列。 */
    val recurrenceLocked: Boolean = false,
    /**
     * 仅此次编辑：非 null 时保存为该系列的例外实例（eventId 为系列 id，
     * [originalInstanceMillis] 为被改实例的原开始时刻，Provider 口径：
     * 全天为 UTC 午夜、定时为实例开始毫秒）。重复规则恒为空。
     */
    val originalEventId: Long? = null,
    val originalInstanceMillis: Long? = null,
    val originalAllDay: Boolean = false,
) {
    /** 草稿墙钟时间所在的时区：原时区优先，解析不了回退系统时区。 */
    fun effectiveZone(): ZoneId = parseZoneIdOrNull(timeZoneId) ?: ZoneId.systemDefault()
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

    /** 写 Provider 的 DTSTART 毫秒：全天按 UTC 午夜，定时按草稿时区（原时区优先）。 */
    fun startMillis(zone: ZoneId = effectiveZone()): Long =
        if (allDay) {
            start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            start.atZone(zone).toInstant().toEpochMilli()
        }

    /** 写 Provider 的 DTEND 毫秒：全天为最后一天的次日 UTC 午夜（不含）。 */
    fun endMillis(zone: ZoneId = effectiveZone()): Long =
        if (allDay) {
            end.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
                .toInstant().toEpochMilli()
        } else {
            end.atZone(zone).toInstant().toEpochMilli()
        }
}

/** 时区 id 解析；空/非法返回 null（调用方回退系统时区）。 */
fun parseZoneIdOrNull(id: String?): ZoneId? {
    if (id.isNullOrBlank()) return null
    return try {
        ZoneId.of(id)
    } catch (_: Exception) {
        null
    }
}

/**
 * 草稿序列化（进程死亡后从 SavedStateHandle 恢复未保存输入）。
 * 字符串字段 Base64，避免分隔符冲突；解析失败返回 null。
 */
fun EventDraft.encodeToString(): String {
    fun b64(value: String?): String =
        if (value == null) {
            ""
        } else {
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.toByteArray(Charsets.UTF_8))
        }
    return listOf(
        "2",
        eventId?.toString().orEmpty(),
        calendarId?.toString().orEmpty(),
        b64(title),
        b64(location),
        b64(description),
        if (allDay) "1" else "0",
        start.toString(),
        end.toString(),
        repeat.freq.name,
        repeat.interval.toString(),
        repeat.end.name,
        repeat.count.toString(),
        repeat.untilDate?.toString().orEmpty(),
        b64(repeat.customRule),
        reminders.joinToString(",") { "${it.minutes}:${it.method}" },
        color?.toString().orEmpty(),
        b64(timeZoneId),
        if (recurrenceLocked) "1" else "0",
        originalEventId?.toString().orEmpty(),
        originalInstanceMillis?.toString().orEmpty(),
        if (originalAllDay) "1" else "0",
    ).joinToString("|")
}

fun decodeEventDraft(encoded: String?): EventDraft? {
    if (encoded.isNullOrBlank()) return null
    return try {
        val fields = encoded.split('|')
        // v1（19 字段，无例外信息）与 v2（22 字段）都认，旧草稿不丢。
        if (!((fields.size == 19 && fields[0] == "1") ||
                (fields.size == 22 && fields[0] == "2"))
        ) return null
        fun unb64(value: String): String? =
            if (value.isEmpty()) {
                null
            } else {
                String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
            }
        EventDraft(
            eventId = fields[1].toLongOrNull(),
            calendarId = fields[2].toLongOrNull(),
            title = unb64(fields[3]).orEmpty(),
            location = unb64(fields[4]).orEmpty(),
            description = unb64(fields[5]).orEmpty(),
            allDay = fields[6] == "1",
            start = LocalDateTime.parse(fields[7]),
            end = LocalDateTime.parse(fields[8]),
            repeat = RepeatState(
                freq = RepeatFreq.valueOf(fields[9]),
                interval = fields[10].toInt(),
                end = RepeatEnd.valueOf(fields[11]),
                count = fields[12].toInt(),
                untilDate = fields[13].takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) },
                customRule = unb64(fields[14]),
            ),
            reminders = fields[15].takeIf { it.isNotEmpty() }
                ?.split(',')
                ?.map { pair ->
                    val kv = pair.split(':', limit = 2)
                    EventReminder(kv[0].toInt(), kv.getOrNull(1)?.toInt() ?: EventReminder.METHOD_ALERT)
                }
                ?: emptyList(),
            color = fields[16].toIntOrNull(),
            timeZoneId = unb64(fields[17]),
            recurrenceLocked = fields[18] == "1",
            originalEventId = fields.getOrNull(19)?.toLongOrNull(),
            originalInstanceMillis = fields.getOrNull(20)?.toLongOrNull(),
            originalAllDay = fields.getOrNull(21) == "1",
        )
    } catch (_: Exception) {
        null
    }
}
