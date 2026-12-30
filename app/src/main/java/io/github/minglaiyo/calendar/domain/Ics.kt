package io.github.minglaiyo.calendar.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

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
    /**
     * STATUS:CANCELLED。带 [recurrenceIdMillis] 的取消例外在解析/生成/
     * 导出时转成主事件 EXDATE（见 [Ics.mergeCancelledExceptions]），
     * 不作为正常事件出现；无 RECURRENCE-ID 的整条取消事件直接跳过。
     */
    val cancelled: Boolean = false,
    /** 本地 Provider 行 id（导出时填），只用于派生稳定共享 UID，不序列化。 */
    val localId: Long? = null,
    /** 例外行指向的主事件本地行 id（导出时填），与主事件共用 UID。 */
    val masterLocalId: Long? = null,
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
        // STATUS:CANCELLED 的例外转主事件 EXDATE、整条取消跳过，
        // 不把已取消的单次当正常事件交给导入/预览。
        return mergeCancelledExceptions(events)
    }

    /**
     * 把取消例外并入主事件 EXDATE 并移除取消行：
     * - 带 RECURRENCE-ID 的取消例外：按例外行 original instance time
     *   生成 EXDATE 值并入同 UID（或同 [IcsEvent.masterLocalId]）主事件；
     *   找不到主事件的孤儿取消例外直接丢弃，不复活为正常事件。
     * - 无 RECURRENCE-ID 的整条取消事件：跳过，其例外实例一并跳过。
     * 解析、生成、导出共用，保证往返一致；重复调用幂等（EXDATE 去重）。
     */
    fun mergeCancelledExceptions(events: List<IcsEvent>): List<IcsEvent> {
        if (events.none { it.cancelled }) return events
        val cancelledMasters = events.filter {
            it.cancelled && it.recurrenceIdMillis == null
        }
        val cancelledMasterUids = cancelledMasters.mapNotNull { it.uid }.toSet()
        val cancelledMasterLocalIds = cancelledMasters.mapNotNull { it.localId }.toSet()
        val result = events.filter { event ->
            !event.cancelled &&
                // 整条系列已取消时，其例外实例也不保留。
                !(event.recurrenceIdMillis != null &&
                    ((event.uid != null && event.uid in cancelledMasterUids) ||
                        (event.masterLocalId != null &&
                            event.masterLocalId in cancelledMasterLocalIds)))
        }.toMutableList()
        for (cancelled in events) {
            val recurrenceId = cancelled.recurrenceIdMillis ?: continue
            if (!cancelled.cancelled) continue
            val masterIndex = result.indexOfFirst { candidate ->
                candidate.recurrenceIdMillis == null &&
                    ((cancelled.masterLocalId != null &&
                        candidate.localId == cancelled.masterLocalId) ||
                        (cancelled.uid != null && candidate.uid == cancelled.uid))
            }
            if (masterIndex < 0) continue
            val master = result[masterIndex]
            result[masterIndex] = master.copy(
                exdate = mergeExdateValues(
                    master.exdate,
                    exdateToken(recurrenceId, master.allDay),
                ),
            )
        }
        return result
    }

    /** EXDATE 单值：全天用 VALUE=DATE 的日期形式，定时用 UTC 形式。 */
    fun exdateToken(recurrenceIdMillis: Long, allDay: Boolean): String {
        val instant = Instant.ofEpochMilli(recurrenceIdMillis)
        return if (allDay) {
            instant.atZone(ZoneOffset.UTC).toLocalDate().format(DATE_FORMAT)
        } else {
            UTC_FORMAT.format(instant)
        }
    }

    /** EXDATE 值串合并：逗号分词、保序去重，全空返回 null。 */
    fun mergeExdateValues(existing: String?, vararg additions: String?): String? {
        val tokens = mutableListOf<String>()
        for (value in listOf(existing) + additions.toList()) {
            value?.split(',')?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { if (it !in tokens) tokens += it }
        }
        return tokens.joinToString(",").takeIf { it.isNotEmpty() }
    }

    private fun buildEvent(
        props: Map<String, List<Pair<Map<String, String>, String>>>,
        reminderMinutes: List<Int>,
    ): IcsEvent? {
        fun first(name: String): Pair<Map<String, String>, String>? = props[name]?.firstOrNull()
        val warnings = mutableListOf<String>()
        val cancelled = first("STATUS")?.second?.trim()?.let {
            it.equals("CANCELLED", ignoreCase = true) ||
                it.equals("CANCELED", ignoreCase = true)
        } == true
        val dtStart = first("DTSTART")
        val start = dtStart?.let { parseDateTime(it.first, it.second) }
        if (start == null) {
            // 无（可解析）DTSTART 的取消例外：只要 RECURRENCE-ID 可解析，
            // 就合成占位事件交给 mergeCancelledExceptions 转 EXDATE；
            // 其余无开始时间的事件跳过。
            if (!cancelled) return null
            val recurrenceProp = first("RECURRENCE-ID") ?: return null
            val recurrence = parseDateTime(recurrenceProp.first, recurrenceProp.second)
                ?: return null
            val anchorZone = recurrence.zone ?: ZoneId.systemDefault()
            val recurrenceMillis = if (recurrence.isDate) {
                recurrence.value.toLocalDate().atStartOfDay(ZoneOffset.UTC)
                    .toInstant().toEpochMilli()
            } else {
                recurrence.instant?.toEpochMilli()
                    ?: recurrence.value.atZone(anchorZone).toInstant().toEpochMilli()
            }
            return IcsEvent(
                uid = first("UID")?.second?.trim()?.takeIf { it.isNotEmpty() },
                title = unescapeText(first("SUMMARY")?.second.orEmpty()),
                allDay = recurrence.isDate,
                start = recurrence.value,
                end = if (recurrence.isDate) {
                    recurrence.value.plusDays(1)
                } else {
                    recurrence.value.plusHours(1)
                },
                timeZoneId = if (recurrence.isDate) null else recurrence.zone?.id,
                recurrenceIdMillis = recurrenceMillis,
                warnings = listOfNotNull(recurrence.warning),
                cancelled = true,
            )
        }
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
            cancelled = cancelled,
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

    fun generate(
        inputEvents: List<IcsEvent>,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        // 取消例外不单独导出，转主事件 EXDATE；整条取消不导出。
        val events = mergeCancelledExceptions(inputEvents)
        val uids = effectiveUids(events)
        val builder = StringBuilder()
        fun line(text: String) {
            builder.append(foldLine(text)).append("\r\n")
        }
        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//minglaiyo//moto-calendar//CN")
        line("CALSCALE:GREGORIAN")
        // 用到的每个 TZID 都写 VTIMEZONE，部分客户端没有它会读错时间。
        for (vtimezoneLine in vtimezoneLines(events, nowMillis)) line(vtimezoneLine)
        for ((index, event) in events.withIndex()) {
            line("BEGIN:VEVENT")
            line("UID:${uids[index]}")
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

    /**
     * 每条事件实际导出的 UID：例外行沿用主事件 UID（主事件在列表内时
     * 以主事件为准，例外行自带的异 UID 不用）；本地无 UID 时用主事件
     * 本地行 id 生成稳定 UID，例外行共用同一个；都无从关联时才按
     * 内容哈希生成。
     */
    private fun effectiveUids(events: List<IcsEvent>): List<String> {
        val masterByLocalId = events
            .filter { it.localId != null && it.recurrenceIdMillis == null }
            .associateBy { it.localId }
        return events.map { event ->
            val master = event.masterLocalId?.let { masterByLocalId[it] }
            when {
                master != null ->
                    master.uid ?: derivedUid(master.localId) ?: generatedUid(master)
                event.uid != null -> event.uid
                event.masterLocalId != null -> derivedUid(event.masterLocalId)!!
                event.localId != null -> derivedUid(event.localId)!!
                else -> generatedUid(event)
            }
        }
    }

    private fun derivedUid(localId: Long?): String? =
        localId?.let { "moto-event-$it@moto-calendar" }

    /**
     * 为事件用到的每个 TZID 生成 VTIMEZONE（UTC 除外）。
     * 固定偏移/无未来转换规则的时区（如 Asia/Shanghai 现行 +08:00）
     * 写单个 STANDARD；有夏令时规则的用 java.time ZoneRules 的
     * transitionRules 生成 STANDARD/DAYLIGHT + 每年 RRULE
     * （BYMONTH + BYDAY 序数，如 2SU / -1SU），DTSTART 取事件
     * 最早年份前一年的转换墙钟（转换前偏移下），覆盖此后所有年份。
     */
    private fun vtimezoneLines(events: List<IcsEvent>, nowMillis: Long): List<String> {
        val yearsByZone = mutableMapOf<ZoneId, MutableList<Int>>()
        for (event in events) {
            if (event.allDay) continue
            val zone = parseZoneIdOrNull(event.timeZoneId) ?: ZoneId.systemDefault()
            if (zone.id == "UTC" || zone.id == "Z") continue
            yearsByZone.getOrPut(zone) { mutableListOf() } += event.start.year
        }
        val lines = mutableListOf<String>()
        for ((zone, years) in yearsByZone) {
            val sampleYear = ((years.minOrNull() ?: 1970) - 1).coerceAtLeast(1970)
            val rules = zone.rules
            lines += "BEGIN:VTIMEZONE"
            lines += "TZID:${zone.id}"
            if (rules.transitionRules.isEmpty()) {
                val offset = rules.getOffset(LocalDateTime.of(sampleYear, 1, 1, 0, 0))
                lines += "BEGIN:STANDARD"
                lines += "DTSTART:${sampleYear}0101T000000"
                lines += "TZOFFSETFROM:${formatOffset(offset)}"
                lines += "TZOFFSETTO:${formatOffset(offset)}"
                lines += "TZNAME:${escapeText(tzName(zone, Instant.ofEpochMilli(nowMillis), offset))}"
                lines += "END:STANDARD"
            } else {
                for (rule in rules.transitionRules.sortedBy { it.month.value }) {
                    val transition = rule.createTransition(sampleYear)
                    lines += if (rule.offsetAfter.totalSeconds > rule.standardOffset.totalSeconds) {
                        "BEGIN:DAYLIGHT"
                    } else {
                        "BEGIN:STANDARD"
                    }
                    lines += "DTSTART:${transition.dateTimeBefore.format(DATE_TIME_FORMAT)}"
                    val dayOfWeek = rule.dayOfWeek
                    val byDay = if (dayOfWeek != null) {
                        val indicator = rule.dayOfMonthIndicator
                        val ordinal = if (indicator > 0) {
                            (indicator - 1) / 7 + 1
                        } else {
                            -((-indicator - 1) / 7 + 1)
                        }
                        "BYDAY=$ordinal${dayOfWeek.name.take(2)}"
                    } else {
                        "BYMONTHDAY=${rule.dayOfMonthIndicator}"
                    }
                    lines += "RRULE:FREQ=YEARLY;BYMONTH=${rule.month.value};$byDay"
                    lines += "TZOFFSETFROM:${formatOffset(rule.offsetBefore)}"
                    lines += "TZOFFSETTO:${formatOffset(rule.offsetAfter)}"
                    lines += "TZNAME:${escapeText(
                        tzName(
                            zone,
                            transition.instant.plusSeconds(86_400),
                            rule.offsetAfter,
                        ),
                    )}"
                    lines += if (rule.offsetAfter.totalSeconds > rule.standardOffset.totalSeconds) {
                        "END:DAYLIGHT"
                    } else {
                        "END:STANDARD"
                    }
                }
            }
            lines += "END:VTIMEZONE"
        }
        return lines
    }

    /** 时区缩写（如 CST/EDT），取不到时用 UTC 偏移形式。 */
    private fun tzName(zone: ZoneId, instant: Instant, offset: ZoneOffset): String =
        try {
            DateTimeFormatter.ofPattern("zzz", Locale.US)
                .withZone(zone)
                .format(instant)
                .takeIf { it.isNotBlank() }
                ?: "UTC${formatOffset(offset)}"
        } catch (_: Exception) {
            "UTC${formatOffset(offset)}"
        }

    /** ZoneOffset → RFC 5545 的 ±HHMM（带秒偏移再加 SS）。 */
    private fun formatOffset(offset: ZoneOffset): String {
        val totalSeconds = offset.totalSeconds
        val sign = if (totalSeconds < 0) '-' else '+'
        val abs = kotlin.math.abs(totalSeconds)
        val base = String.format(
            Locale.US,
            "%c%02d%02d",
            sign,
            abs / 3600,
            (abs % 3600) / 60,
        )
        val seconds = abs % 60
        return if (seconds == 0) {
            base
        } else {
            base + String.format(Locale.US, "%02d", seconds)
        }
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
