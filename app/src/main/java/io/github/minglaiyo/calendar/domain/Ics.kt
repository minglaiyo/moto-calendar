package io.github.minglaiyo.calendar.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * 一条可导入/导出的 ics 事件（VEVENT 的子集）。
 * 时间统一存墙钟 [start]/[end] + [timeZoneId]（全天时时间部分为午夜，
 * [end] 为不含的次日，与 ics VALUE=DATE 的 DTEND 语义一致）；
 * RRULE/RDATE/EXDATE 原样透传，不做语义改写。
 */
data class IcsEvent(
    val uid: String? = null,
    val title: String = "",
    val location: String = "",
    val description: String = "",
    val allDay: Boolean = false,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val timeZoneId: String? = null,
    val rrule: String? = null,
    val rdate: String? = null,
    val exdate: String? = null,
    /** VALARM 提前分钟（正数=提前）。 */
    val reminderMinutes: List<Int> = emptyList(),
)

/**
 * ics（RFC 5545）解析/生成，纯 Kotlin 无第三方依赖。
 * 解析容错：折行、参数（TZID/VALUE=DATE）、UTC/浮动/带时区时间、
 * DURATION 代替 DTEND、VALARM TRIGGER、文本转义；坏事件跳过不整表失败。
 */
object Ics {

    private val DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT)
    private val DATE_TIME_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss").withResolverStyle(ResolverStyle.STRICT)
    private val UTC_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
            .withResolverStyle(ResolverStyle.STRICT)
            .withZone(ZoneOffset.UTC)

    fun parse(text: String): List<IcsEvent> {
        val events = mutableListOf<IcsEvent>()
        var current: MutableMap<String, MutableList<Pair<Map<String, String>, String>>>? = null
        var alarmTrigger: String? = null
        var inAlarm = false
        val alarms = mutableListOf<Int>()

        fun finishEvent() {
            val props = current ?: return
            current = null
            buildEvent(props, alarms.toList())?.let { events += it }
            alarms.clear()
        }

        for (line in unfold(text)) {
            val parsed = parseLine(line) ?: continue
            val (name, params, value) = parsed
            when {
                name == "BEGIN" && value.equals("VEVENT", ignoreCase = true) -> {
                    current = mutableMapOf()
                    alarms.clear()
                    inAlarm = false
                }
                name == "END" && value.equals("VEVENT", ignoreCase = true) -> finishEvent()
                name == "BEGIN" && value.equals("VALARM", ignoreCase = true) -> {
                    inAlarm = true
                    alarmTrigger = null
                }
                name == "END" && value.equals("VALARM", ignoreCase = true) -> {
                    inAlarm = false
                    alarmTrigger?.let { trigger ->
                        parseTriggerMinutes(trigger)?.let { alarms += it }
                    }
                    alarmTrigger = null
                }
                current != null && inAlarm && name == "TRIGGER" -> alarmTrigger = value
                current != null && !inAlarm -> {
                    current!!.getOrPut(name) { mutableListOf() } += params to value
                }
            }
        }
        finishEvent()
        return events
    }

    private fun buildEvent(
        props: Map<String, List<Pair<Map<String, String>, String>>>,
        reminderMinutes: List<Int>,
    ): IcsEvent? {
        fun first(name: String): Pair<Map<String, String>, String>? = props[name]?.firstOrNull()
        val dtStart = first("DTSTART") ?: return null
        val start = parseDateTime(dtStart.first, dtStart.second) ?: return null
        val allDay = start.isDate
        val dtEnd = first("DTEND")?.let { parseDateTime(it.first, it.second) }
        val durationMillis = first("DURATION")?.second?.let { parseDurationMillis(it) }
        val end: LocalDateTime = when {
            dtEnd != null -> dtEnd.value
            durationMillis != null -> start.value.plusSeconds(durationMillis / 1000)
            allDay -> start.value.plusDays(1)
            else -> start.value.plusHours(1)
        }
        if (!end.isAfter(start.value)) return null
        return IcsEvent(
            uid = first("UID")?.second?.trim()?.takeIf { it.isNotEmpty() },
            title = unescapeText(first("SUMMARY")?.second.orEmpty()),
            location = unescapeText(first("LOCATION")?.second.orEmpty()),
            description = unescapeText(first("DESCRIPTION")?.second.orEmpty()),
            allDay = allDay,
            start = start.value,
            end = end,
            timeZoneId = if (allDay) null else start.timeZoneId,
            rrule = first("RRULE")?.second?.trim()?.takeIf { it.isNotEmpty() },
            rdate = props["RDATE"]?.joinToString(",") { it.second.trim() }
                ?.takeIf { it.isNotEmpty() },
            exdate = props["EXDATE"]?.joinToString(",") { it.second.trim() }
                ?.takeIf { it.isNotEmpty() },
            reminderMinutes = reminderMinutes.distinct().sorted(),
        )
    }

    private data class ParsedDateTime(
        val value: LocalDateTime,
        val isDate: Boolean,
        val timeZoneId: String?,
    )

    private fun parseDateTime(
        params: Map<String, String>,
        rawValue: String,
    ): ParsedDateTime? {
        val value = rawValue.trim()
        val isDate = params["VALUE"]?.equals("DATE", ignoreCase = true) == true ||
            (value.length == 8 && value.all { it.isDigit() })
        return try {
            when {
                isDate -> ParsedDateTime(
                    LocalDate.parse(value, DATE_FORMAT).atStartOfDay(),
                    isDate = true,
                    timeZoneId = null,
                )
                value.endsWith("Z") -> {
                    val instant = Instant.from(UTC_FORMAT.parse(value))
                    val zone = ZoneId.systemDefault()
                    ParsedDateTime(
                        LocalDateTime.ofInstant(instant, zone),
                        isDate = false,
                        timeZoneId = zone.id,
                    )
                }
                else -> ParsedDateTime(
                    LocalDateTime.parse(value, DATE_TIME_FORMAT),
                    isDate = false,
                    timeZoneId = params["TZID"]?.trim('"')
                        ?.takeIf { parseZoneIdOrNull(it) != null },
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /** TRIGGER:-PT15M → 15；TRIGGER:PT0S → 0；开始后触发（正值）忽略。 */
    private fun parseTriggerMinutes(trigger: String): Int? {
        val millis = parseDurationMillis(trigger.trim()) ?: return null
        if (millis > 0) return null
        return (-millis / 60_000).toInt()
    }

    /** 折行还原：以空格/Tab 开头的行拼回上一行。 */
    private fun unfold(text: String): List<String> {
        val lines = mutableListOf<String>()
        for (raw in text.split(Regex("\r\n|\n|\r"))) {
            if (raw.isEmpty()) continue
            if ((raw[0] == ' ' || raw[0] == '\t') && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + raw.substring(1)
            } else {
                lines += raw
            }
        }
        return lines
    }

    /** `DTSTART;TZID=Asia/Shanghai:20261227T090000` → (名, 参数, 值)。 */
    private fun parseLine(line: String): Triple<String, Map<String, String>, String>? {
        val colon = line.indexOf(':')
        if (colon <= 0) return null
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val segments = head.split(';')
        val name = segments[0].trim().uppercase()
        if (name.isEmpty()) return null
        val params = mutableMapOf<String, String>()
        for (segment in segments.drop(1)) {
            val kv = segment.split('=', limit = 2)
            if (kv.size == 2) params[kv[0].trim().uppercase()] = kv[1].trim()
        }
        return Triple(name, params, value)
    }

    fun generate(events: List<IcsEvent>, nowMillis: Long = System.currentTimeMillis()): String {
        val builder = StringBuilder()
        fun line(text: String) {
            builder.append(foldLine(text)).append("\r\n")
        }
        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//minglaiyo//moto-calendar//CN")
        line("CALSCALE:GREGORIAN")
        for (event in events) {
            line("BEGIN:VEVENT")
            line("UID:${event.uid ?: generatedUid(event)}")
            line("DTSTAMP:${UTC_FORMAT.format(Instant.ofEpochMilli(nowMillis))}")
            if (event.allDay) {
                line("DTSTART;VALUE=DATE:${event.start.toLocalDate().format(DATE_FORMAT)}")
                line("DTEND;VALUE=DATE:${event.end.toLocalDate().format(DATE_FORMAT)}")
            } else {
                val zone = parseZoneIdOrNull(event.timeZoneId) ?: ZoneId.systemDefault()
                line("DTSTART;TZID=${zone.id}:${event.start.format(DATE_TIME_FORMAT)}")
                line("DTEND;TZID=${zone.id}:${event.end.format(DATE_TIME_FORMAT)}")
            }
            if (event.title.isNotBlank()) line("SUMMARY:${escapeText(event.title)}")
            if (event.location.isNotBlank()) line("LOCATION:${escapeText(event.location)}")
            if (event.description.isNotBlank()) {
                line("DESCRIPTION:${escapeText(event.description)}")
            }
            event.rrule?.let { line("RRULE:$it") }
            event.rdate?.let { line("RDATE:$it") }
            event.exdate?.let { line("EXDATE:$it") }
            for (minutes in event.reminderMinutes) {
                line("BEGIN:VALARM")
                line("ACTION:DISPLAY")
                line("TRIGGER:${triggerString(minutes)}")
                line("DESCRIPTION:${escapeText(event.title.ifBlank { "提醒" })}")
                line("END:VALARM")
            }
            line("END:VEVENT")
        }
        line("END:VCALENDAR")
        return builder.toString()
    }

    private fun generatedUid(event: IcsEvent): String {
        val seed = "${event.title}|${event.start}|${event.end}"
        return "moto-${seed.hashCode().toUInt().toString(16)}@moto-calendar"
    }

    private fun triggerString(minutes: Int): String = when {
        minutes <= 0 -> "PT0S"
        minutes % (60 * 24) == 0 -> "-P${minutes / (60 * 24)}D"
        minutes % 60 == 0 -> "-PT${minutes / 60}H"
        else -> "-PT${minutes}M"
    }

    private fun escapeText(text: String): String = text
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")

    private fun unescapeText(text: String): String {
        val builder = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (val next = text[i + 1]) {
                    'n', 'N' -> builder.append('\n')
                    else -> builder.append(next)
                }
                i += 2
            } else {
                builder.append(c)
                i++
            }
        }
        return builder.toString()
    }

    /** 按 75 字节折行（不切断 UTF-8 多字节字符），续行以空格开头。 */
    private fun foldLine(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val builder = StringBuilder()
        var bytesInLine = 0
        for (c in line) {
            val charBytes = c.toString().toByteArray(Charsets.UTF_8).size
            if (bytesInLine + charBytes > 74) {
                builder.append("\r\n ")
                bytesInLine = 1
            }
            builder.append(c)
            bytesInLine += charBytes
        }
        return builder.toString()
    }
}
