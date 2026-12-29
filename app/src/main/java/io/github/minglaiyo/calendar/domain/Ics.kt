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
 * RRULE 原样透传，RDATE/EXDATE 带时区的值换算为 UTC 形式存回（见字段说明）。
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
    /**
     * RDATE 值串（逗号分隔）：带 TZID 的已换算为 UTC 形式（...Z），
     * VALUE=DATE 的保持日期原样，浮动时间保持墙钟原样。
     */
    val rdate: String? = null,
    /** EXDATE 值串，换算规则同 [rdate]。 */
    val exdate: String? = null,
    /** VALARM 提前分钟（正数=提前）。 */
    val reminderMinutes: List<Int> = emptyList(),
    /**
     * RECURRENCE-ID 指向的原实例开始时刻（UTC 毫秒）；
     * 全天事件为该日 UTC 午夜。null 表示不是重复系列的例外实例。
     */
    val recurrenceIdMillis: Long? = null,
    /**
     * 解析警告（如未知 TZID 已按浮动/锚定时区处理、坏 RDATE 值已丢弃），
     * 只作诊断提示，不参与生成（generate 不输出）。
     */
    val warnings: List<String> = emptyList(),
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
        val warnings = mutableListOf<String>()
        val dtStart = first("DTSTART") ?: return null
        val start = parseDateTime(dtStart.first, dtStart.second) ?: return null
        start.warning?.let { warnings += it }
        val allDay = start.isDate
        val dtEndProp = first("DTEND")
        val dtEnd = dtEndProp?.let { parseDateTime(it.first, it.second) }
        if (dtEndProp != null && dtEnd == null) {
            warnings += "DTEND 无法解析，已按默认时长处理：${dtEndProp.second.trim()}"
        }
        dtEnd?.warning?.let { warnings += it }
        val durationMillis = first("DURATION")?.second?.let { parseDurationMillis(it) }
        val end: LocalDateTime = when {
            dtEnd != null -> endInStartZone(start, dtEnd)
            durationMillis != null -> start.value.plusSeconds(durationMillis / 1000)
            allDay -> start.value.plusDays(1)
            else -> start.value.plusHours(1)
        }
        if (!end.isAfter(start.value)) return null
        // 浮动 RECURRENCE-ID/RDATE/EXDATE 的锚定时区：DTSTART 时区优先，
        // 否则系统时区（全天事件的日期值不走锚定）。
        val anchorZone = start.zone ?: ZoneId.systemDefault()
        val recurrenceIdMillis = first("RECURRENCE-ID")?.let { prop ->
            val parsed = parseDateTime(prop.first, prop.second)
            if (parsed == null) {
                warnings += "RECURRENCE-ID 无法解析，已忽略：${prop.second.trim()}"
                null
            } else {
                parsed.warning?.let { warnings += it }
                when {
                    parsed.isDate ->
                        parsed.value.toLocalDate()
                            .atStartOfDay(ZoneOffset.UTC)
                            .toInstant()
                            .toEpochMilli()
                    else -> parsed.instant?.toEpochMilli()
                        ?: parsed.value.atZone(anchorZone).toInstant().toEpochMilli()
                }
            }
        }
        val rdate = convertDateList(props["RDATE"], "RDATE", anchorZone, warnings)
        val exdate = convertDateList(props["EXDATE"], "EXDATE", anchorZone, warnings)
        return IcsEvent(
            uid = first("UID")?.second?.trim()?.takeIf { it.isNotEmpty() },
            title = unescapeText(first("SUMMARY")?.second.orEmpty()),
            location = unescapeText(first("LOCATION")?.second.orEmpty()),
            description = unescapeText(first("DESCRIPTION")?.second.orEmpty()),
            allDay = allDay,
            start = start.value,
            end = end,
            timeZoneId = if (allDay) null else start.zone?.id,
            rrule = first("RRULE")?.second?.trim()?.takeIf { it.isNotEmpty() },
            rdate = rdate,
            exdate = exdate,
            reminderMinutes = reminderMinutes.distinct().sorted(),
            recurrenceIdMillis = recurrenceIdMillis,
            warnings = warnings.distinct(),
        )
    }

    /**
     * DTEND 换算到 DTSTART 时区的墙钟：两者时区不同（或 DTEND 为 UTC 形式）
     * 时按真实时刻换算，时长不被时区差吃掉/撑大。
     * DTEND 浮动（无时区）按 DTSTART 时区墙钟原样；DTSTART 浮动而
     * DTEND 带时区时，DTEND 换算到系统时区墙钟（与 UTC 形式处理一致）。
     * 全天/日期形式的 DTEND 原样。
     */
    private fun endInStartZone(start: ParsedDateTime, end: ParsedDateTime): LocalDateTime {
        if (start.isDate || end.isDate) return end.value
        val endInstant = end.instant ?: return end.value
        val targetZone = start.zone ?: ZoneId.systemDefault()
        return LocalDateTime.ofInstant(endInstant, targetZone)
    }

    /**
     * RDATE/EXDATE 值列表换算：逐值保留参数语义——
     * VALUE=DATE（或纯日期）保持日期原样；带 TZID/UTC 形式换算为
     * UTC 形式（...Z）；浮动日期时间保持墙钟原样；
     * 未知 TZID 记警告并按 [anchorZone] 锚定换算；
     * PERIOD 值原样保留并记警告；无法解析的值丢弃并记警告。
     * 全部丢弃/无此属性时返回 null。
     */
    private fun convertDateList(
        props: List<Pair<Map<String, String>, String>>?,
        propName: String,
        anchorZone: ZoneId,
        warnings: MutableList<String>,
    ): String? {
        if (props.isNullOrEmpty()) return null
        val converted = mutableListOf<String>()
        for ((params, rawValue) in props) {
            for (token in rawValue.split(',')) {
                val value = token.trim()
                if (value.isEmpty()) continue
                if (value.contains('/')) {
                    warnings += "${propName} 的 PERIOD 值未转换，原样保留：${value}"
                    converted += value
                    continue
                }
                val parsed = parseDateTime(params, value)
                if (parsed == null) {
                    warnings += "${propName} 值无法解析，已丢弃：${value}"
                    continue
                }
                parsed.warning?.let { warnings += it }
                val instant = parsed.instant
                converted += when {
                    parsed.isDate -> parsed.value.toLocalDate().format(DATE_FORMAT)
                    instant != null -> UTC_FORMAT.format(instant)
                    params["TZID"] != null ->
                        // TZID 未知（已记警告）：按锚定时区解释墙钟再转 UTC。
                        UTC_FORMAT.format(parsed.value.atZone(anchorZone).toInstant())
                    else -> parsed.value.format(DATE_TIME_FORMAT)
                }
            }
        }
        return converted.distinct().joinToString(",").takeIf { it.isNotEmpty() }
    }

    private data class ParsedDateTime(
        /** 墙钟时间（带时区时为该时区墙钟，UTC 形式为系统时区墙钟）。 */
        val value: LocalDateTime,
        val isDate: Boolean,
        /** 解析出的时区（Windows 名已映射为 IANA）；浮动/日期/未知 TZID 为 null。 */
        val zone: ZoneId?,
        /** 真实时刻；仅带时区或 UTC 形式有值。 */
        val instant: Instant?,
        /** 未知 TZID 警告，无则 null。 */
        val warning: String?,
    )

    private fun parseDateTime(
        params: Map<String, String>,
        rawValue: String,
    ): ParsedDateTime? {
        val value = rawValue.trim()
        val isDate = params["VALUE"]?.equals("DATE", ignoreCase = true) == true ||
            (value.length == 8 && value.all { it.isDigit() })
        val tzid = params["TZID"]?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
        val zone = tzid?.let { resolveZoneId(it) }
        val warning = if (tzid != null && zone == null) {
            "未知时区 TZID=${tzid}，已按浮动时间处理"
        } else {
            null
        }
        return try {
            when {
                isDate -> ParsedDateTime(
                    value = LocalDate.parse(value, DATE_FORMAT).atStartOfDay(),
                    isDate = true,
                    zone = null,
                    instant = null,
                    warning = warning,
                )
                value.endsWith("Z") -> {
                    val instant = Instant.from(UTC_FORMAT.parse(value))
                    val systemZone = ZoneId.systemDefault()
                    ParsedDateTime(
                        value = LocalDateTime.ofInstant(instant, systemZone),
                        isDate = false,
                        zone = systemZone,
                        instant = instant,
                        warning = warning,
                    )
                }
                else -> {
                    val wall = LocalDateTime.parse(value, DATE_TIME_FORMAT)
                    ParsedDateTime(
                        value = wall,
                        isDate = false,
                        zone = zone,
                        instant = zone?.let { wall.atZone(it).toInstant() },
                        warning = warning,
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * TZID 解析：IANA 名直通，Windows/Outlook 时区名映射到 IANA，
     * 都不认识返回 null（调用方记警告，不静默当浮动）。
     */
    private fun resolveZoneId(tzid: String): ZoneId? {
        val cleaned = tzid.trim().trim('"').removePrefix("/")
        WINDOWS_ZONE_IDS[cleaned.lowercase()]?.let { return parseZoneIdOrNull(it) }
        return parseZoneIdOrNull(cleaned)
    }

    /** Windows 时区名（Outlook 导出常见）→ IANA 名，键为小写。 */
    private val WINDOWS_ZONE_IDS: Map<String, String> = mapOf(
        "utc" to "UTC",
        "china standard time" to "Asia/Shanghai",
        "taipei standard time" to "Asia/Taipei",
        "singapore standard time" to "Asia/Singapore",
        "korea standard time" to "Asia/Seoul",
        "tokyo standard time" to "Asia/Tokyo",
        "india standard time" to "Asia/Kolkata",
        "arab standard time" to "Asia/Riyadh",
        "arabic standard time" to "Asia/Baghdad",
        "russian standard time" to "Europe/Moscow",
        "turkey standard time" to "Europe/Istanbul",
        "israel standard time" to "Asia/Jerusalem",
        "gmt standard time" to "Europe/London",
        "greenwich standard time" to "Atlantic/Reykjavik",
        "w. europe standard time" to "Europe/Berlin",
        "romance standard time" to "Europe/Paris",
        "central europe standard time" to "Europe/Budapest",
        "central european standard time" to "Europe/Warsaw",
        "e. europe standard time" to "Europe/Chisinau",
        "gtb standard time" to "Europe/Bucharest",
        "fle standard time" to "Europe/Kiev",
        "south africa standard time" to "Africa/Johannesburg",
        "e. africa standard time" to "Africa/Nairobi",
        "eastern standard time" to "America/New_York",
        "us eastern standard time" to "America/Indianapolis",
        "central standard time" to "America/Chicago",
        "canada central standard time" to "America/Regina",
        "mountain standard time" to "America/Denver",
        "us mountain standard time" to "America/Phoenix",
        "pacific standard time" to "America/Los_Angeles",
        "alaskan standard time" to "America/Anchorage",
        "hawaiian standard time" to "Pacific/Honolulu",
        "atlantic standard time" to "America/Halifax",
        "central america standard time" to "America/Guatemala",
        "mexico standard time" to "America/Mexico_City",
        "sa eastern standard time" to "America/Cayenne",
        "e. south america standard time" to "America/Sao_Paulo",
        "argentina standard time" to "America/Argentina/Buenos_Aires",
        "pacific sa standard time" to "America/Santiago",
        "aus eastern standard time" to "Australia/Sydney",
        "aus central standard time" to "Australia/Darwin",
        "w. australia standard time" to "Australia/Perth",
        "tasmania standard time" to "Australia/Hobart",
        "new zealand standard time" to "Pacific/Auckland",
    )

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

    /**
     * `DTSTART;TZID=Asia/Shanghai:20261227T090000` → (名, 参数, 值)。
     * 参数值可带引号且引号内可含冒号/分号（如 Outlook 的引号 TZID），
     * 分隔符只认引号外的。
     */
    private fun parseLine(line: String): Triple<String, Map<String, String>, String>? {
        var colon = -1
        var inQuotes = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inQuotes = !inQuotes
                ':' -> if (!inQuotes) {
                    colon = i
                    break
                }
            }
        }
        if (colon <= 0) return null
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val segments = mutableListOf<String>()
        var segmentStart = 0
        inQuotes = false
        for (i in head.indices) {
            when (head[i]) {
                '"' -> inQuotes = !inQuotes
                ';' -> if (!inQuotes) {
                    segments += head.substring(segmentStart, i)
                    segmentStart = i + 1
                }
            }
        }
        segments += head.substring(segmentStart)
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
            event.recurrenceIdMillis?.let { millis ->
                val instant = Instant.ofEpochMilli(millis)
                if (event.allDay) {
                    val date = instant.atZone(ZoneOffset.UTC).toLocalDate()
                    line("RECURRENCE-ID;VALUE=DATE:${date.format(DATE_FORMAT)}")
                } else {
                    line("RECURRENCE-ID:${UTC_FORMAT.format(instant)}")
                }
            }
            if (event.title.isNotBlank()) line("SUMMARY:${escapeText(event.title)}")
            if (event.location.isNotBlank()) line("LOCATION:${escapeText(event.location)}")
            if (event.description.isNotBlank()) {
                line("DESCRIPTION:${escapeText(event.description)}")
            }
            event.rrule?.let { line("RRULE:$it") }
            // 纯日期值带回 VALUE=DATE 参数，与日期时间值分行输出，语义不丢。
            fun dateListLines(name: String, value: String?) {
                val tokens = value?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                val dates = tokens.filter { token ->
                    token.length == 8 && token.all { it.isDigit() }
                }
                val others = tokens.filterNot { it in dates }
                if (dates.isNotEmpty()) {
                    line("${name};VALUE=DATE:${dates.joinToString(",")}")
                }
                if (others.isNotEmpty()) {
                    line("${name}:${others.joinToString(",")}")
                }
            }
            dateListLines("RDATE", event.rdate)
            dateListLines("EXDATE", event.exdate)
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
        // seed 含地点/描述/全天/时区：仅这些字段不同的事件不撞 UID。
        val seed = listOf(
            event.title,
            event.location,
            event.description,
            event.allDay.toString(),
            event.timeZoneId.orEmpty(),
            event.start.toString(),
            event.end.toString(),
        ).joinToString("|")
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

    /**
     * 按 75 字节折行，续行以空格开头。按 code point 推进，
     * 不切断 UTF-8 多字节字符，也不把代理对（emoji 等）拆到两行。
     */
    private fun foldLine(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val builder = StringBuilder()
        var bytesInLine = 0
        var index = 0
        while (index < line.length) {
            val codePoint = line.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val chunk = line.substring(index, index + charCount)
            val charBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (bytesInLine + charBytes > 74) {
                builder.append("\r\n ")
                bytesInLine = 1
            }
            builder.append(chunk)
            bytesInLine += charBytes
            index += charCount
        }
        return builder.toString()
    }
}
