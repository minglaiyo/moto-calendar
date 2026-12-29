package io.github.minglaiyo.calendar.domain

import java.time.LocalDate

/**
 * 本地文本逐行导入日程（纯解析，不碰数据库）。
 * 每行一条，格式：
 *   2026-12-31 跨年晚会                  → 全天事件
 *   2026-12-31 19:30 跨年晚会            → 定时事件，默认 1 小时
 *   2026-12-31 19:30-21:00 跨年晚会      → 定时事件，指定结束时间
 * 行首 # 或 // 为注释；空行忽略；无法识别的行进入 errors（带行号），不静默丢弃。
 * [defaultReminderMinutes] 非空且 >= 0 时给每条导入事件带上默认提前提醒。
 */
object LineEvents {

    data class Result(val events: List<IcsEvent>, val errors: List<String>)

    private const val MAX_EVENTS = 2000
    private const val MAX_ERRORS = 100

    private val DATE_RE = Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?:\s+(.*))?$""")
    // 时间与标题之间支持空格或冒号分隔（中文输入法常直接敲全角冒号，归一化成 :）。
    private val TIME_RE = Regex(
        """^(\d{1,2}):(\d{2})(?:\s*[-~至到]\s*(\d{1,2}):(\d{2}))?(?:\s*:\s*|\s+)(.+)$""",
    )
    private val SPACES_RE = Regex("""\s+""")

    fun parse(text: String, defaultReminderMinutes: Int? = null): Result {
        val reminder = listOfNotNull(
            defaultReminderMinutes?.takeIf { it >= 0 },
        )
        val events = mutableListOf<IcsEvent>()
        val errors = mutableListOf<String>()

        fun error(lineNumber: Int, message: String) {
            if (errors.size < MAX_ERRORS) errors += "第 $lineNumber 行：$message"
        }

        text.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, raw ->
            val lineNumber = index + 1
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) {
                return@forEachIndexed
            }
            if (events.size >= MAX_EVENTS) {
                if (events.size == MAX_EVENTS) {
                    error(lineNumber, "超过单次导入上限 $MAX_EVENTS 条，其余行未解析")
                }
                return@forEachIndexed
            }
            // 全角冒号/全角空格与连续空白归一化，中文输入法直接敲的也能认。
            val line = trimmed
                .replace('：', ':')
                .replace('\u3000', ' ')
                .replace(SPACES_RE, " ")

            val dateMatch = DATE_RE.matchEntire(line)
            if (dateMatch == null) {
                error(lineNumber, "格式不对（应为 2026-12-31 或 2026-12-31 19:30 标题）")
                return@forEachIndexed
            }
            val date = try {
                LocalDate.of(
                    dateMatch.groupValues[1].toInt(),
                    dateMatch.groupValues[2].toInt(),
                    dateMatch.groupValues[3].toInt(),
                )
            } catch (_: Exception) {
                null
            }
            if (date == null) {
                error(lineNumber, "日期无效")
                return@forEachIndexed
            }
            val rest = dateMatch.groupValues[4].trim()
            if (rest.isEmpty()) {
                error(lineNumber, "缺少标题")
                return@forEachIndexed
            }

            val timeMatch = TIME_RE.matchEntire(rest)
            if (timeMatch == null) {
                events += IcsEvent(
                    title = rest,
                    allDay = true,
                    start = date.atStartOfDay(),
                    end = date.plusDays(1).atStartOfDay(),
                    reminderMinutes = reminder,
                )
                return@forEachIndexed
            }

            val startHour = timeMatch.groupValues[1].toInt()
            val startMinute = timeMatch.groupValues[2].toInt()
            if (startHour !in 0..23 || startMinute !in 0..59) {
                error(lineNumber, "开始时间无效")
                return@forEachIndexed
            }
            val start = date.atTime(startHour, startMinute)
            val endText = timeMatch.groupValues[3]
            val end = if (endText.isNotEmpty()) {
                val endHour = endText.toInt()
                val endMinute = timeMatch.groupValues[4].toInt()
                if (endHour !in 0..23 || endMinute !in 0..59) {
                    error(lineNumber, "结束时间无效")
                    return@forEachIndexed
                }
                val parsedEnd = date.atTime(endHour, endMinute)
                if (!parsedEnd.isAfter(start)) {
                    error(lineNumber, "结束时间必须晚于开始时间")
                    return@forEachIndexed
                }
                parsedEnd
            } else {
                start.plusHours(1)
            }
            val title = timeMatch.groupValues[5].trim()
            if (title.isEmpty()) {
                error(lineNumber, "缺少标题")
                return@forEachIndexed
            }
            events += IcsEvent(
                title = title,
                allDay = false,
                start = start,
                end = end,
                reminderMinutes = reminder,
            )
        }
        return Result(events, errors)
    }
}
