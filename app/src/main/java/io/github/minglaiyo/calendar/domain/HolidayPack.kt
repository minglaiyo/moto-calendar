package io.github.minglaiyo.calendar.domain

import java.time.LocalDate

/**
 * 节假日数据包（用户手动导入的新年份数据），JSON 格式：
 * {"year":2028,"rest":[{"name":"元旦","start":"1-1","end":"1-1"}],
 *  "work":[{"name":"春节","date":"1-22"}]}
 * rest 为放假区间（含首尾，月-日），work 为调休上班日（月-日）。
 * 解析或校验失败返回 null，调用方不做任何修改；导入某年后该年以数据包为准。
 */
data class HolidayPack(
    val year: Int,
    val rests: List<Rest>,
    val works: List<Work>,
) {
    data class Rest(val name: String, val start: LocalDate, val end: LocalDate) {
        val days: Long get() = end.toEpochDay() - start.toEpochDay() + 1
    }

    data class Work(val name: String, val date: LocalDate)

    fun summary(): String {
        val restDays = rests.sumOf { it.days }
        return if (works.isEmpty()) {
            "${year}年：休假 ${rests.size} 段共 $restDays 天"
        } else {
            "${year}年：休假 ${rests.size} 段共 $restDays 天、调休 ${works.size} 天"
        }
    }

    /** 序列化回数据包 JSON（联网拉取后落盘用，与 [parse] 互逆）。 */
    fun toJson(): String {
        fun md(date: LocalDate) = "${date.monthValue}-${date.dayOfMonth}"
        val rest = rests.joinToString(",") {
            "{\"name\":\"${it.name}\",\"start\":\"${md(it.start)}\",\"end\":\"${md(it.end)}\"}"
        }
        val work = works.joinToString(",") {
            "{\"name\":\"${it.name}\",\"date\":\"${md(it.date)}\"}"
        }
        return "{\"year\":$year,\"rest\":[$rest],\"work\":[$work]}"
    }

    companion object {
        private const val MAX_ITEMS = 60
        private const val MIN_YEAR = 2020
        private const val MAX_YEAR = 2100

        fun parse(text: String): HolidayPack? {
            val parsed = try {
                MiniJson.parse(text)
            } catch (_: IllegalArgumentException) {
                return null
            }
            val root = parsed as? Map<*, *> ?: return null
            val year = (root["year"] as? Long)?.toInt() ?: return null
            if (year !in MIN_YEAR..MAX_YEAR) return null

            val restRaw = root["rest"] as? List<*> ?: return null
            if (restRaw.isEmpty() || restRaw.size > MAX_ITEMS) return null
            val rests = restRaw.map { item ->
                val map = item as? Map<*, *> ?: return null
                val name = map.nonBlankString("name") ?: return null
                val start = parseMonthDay(map["start"] as? String, year) ?: return null
                val end = parseMonthDay(map["end"] as? String, year) ?: return null
                if (end.isBefore(start)) return null
                HolidayPack.Rest(name, start, end)
            }

            val workValue = root["work"]
            if (workValue != null && workValue !is List<*>) return null
            val workRaw = workValue as? List<*> ?: emptyList<Any?>()
            if (workRaw.size > MAX_ITEMS) return null
            val works = workRaw.map { item ->
                val map = item as? Map<*, *> ?: return null
                val name = map.nonBlankString("name") ?: return null
                val date = parseMonthDay(map["date"] as? String, year) ?: return null
                HolidayPack.Work(name, date)
            }

            // 同一年的休假区间不能重叠（相邻也不行，避免歧义），调休日不能落在休假日里。
            val restDates = mutableSetOf<LocalDate>()
            for (rest in rests) {
                var date = rest.start
                while (!date.isAfter(rest.end)) {
                    if (!restDates.add(date)) return null
                    date = date.plusDays(1)
                }
            }
            if (works.any { it.date in restDates }) return null
            if (works.distinctBy { it.date }.size != works.size) return null
            return HolidayPack(year, rests, works)
        }

        /**
         * 解析 holiday-cn 公开数据（联网版数据源）：{"year":2027,"days":[
         * {"name":"元旦","date":"2027-01-01","isOffDay":true},…]}。
         * 连续同名休假日合并为区间；只取该年内的日期（跨年段归各自年份文件）。
         * 校验不过返回 null，调用方保留旧数据。
         */
        fun parseHolidayCn(text: String): HolidayPack? {
            val parsed = try {
                MiniJson.parse(text)
            } catch (_: IllegalArgumentException) {
                return null
            }
            val root = parsed as? Map<*, *> ?: return null
            val year = (root["year"] as? Long)?.toInt() ?: return null
            if (year !in MIN_YEAR..MAX_YEAR) return null
            val days = root["days"] as? List<*> ?: return null
            if (days.isEmpty() || days.size > MAX_ITEMS * 8) return null
            val off = mutableListOf<Pair<String, LocalDate>>()
            val works = mutableListOf<Work>()
            for (item in days) {
                val map = item as? Map<*, *> ?: return null
                val name = map.nonBlankString("name") ?: return null
                val date = try {
                    LocalDate.parse(map["date"] as? String ?: return null)
                } catch (_: Exception) {
                    return null
                }
                if (date.year != year) continue
                when (map["isOffDay"]) {
                    true -> off += name to date
                    false -> works += Work(name, date)
                    else -> return null
                }
            }
            if (off.isEmpty()) return null
            val rests = mutableListOf<Rest>()
            for ((name, date) in off.sortedBy { it.second }) {
                val last = rests.lastOrNull()
                if (last != null && last.name == name && last.end.plusDays(1) == date) {
                    rests[rests.lastIndex] = last.copy(end = date)
                } else {
                    rests += Rest(name, date, date)
                }
            }
            // 复用数据包校验：序列化再 parse，重叠/调休落休假等一并拦下。
            return parse(HolidayPack(year, rests, works).toJson())
        }

        private fun Map<*, *>.nonBlankString(key: String): String? =
            (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 24 }

        private fun parseMonthDay(raw: String?, year: Int): LocalDate? {
            val normalized = raw?.trim()?.replace('/', '-') ?: return null
            val parts = normalized.split('-')
            if (parts.size != 2) return null
            val month = parts[0].toIntOrNull() ?: return null
            val day = parts[1].toIntOrNull() ?: return null
            return try {
                LocalDate.of(year, month, day)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * 极简 JSON 解析（纯 Kotlin，无第三方依赖，便于 JVM 单测）。
 * 只覆盖数据包需要的 JSON 子集：对象/数组/字符串/数字/布尔/null；
 * 语法错误、尾随内容、嵌套过深一律抛 [IllegalArgumentException]。
 */
internal object MiniJson {

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.readValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) parser.fail()
        return value
    }

    private class Parser(private val source: String) {
        private var index = 0
        private var depth = 0

        fun atEnd(): Boolean = index >= source.length

        fun skipWhitespace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }

        fun fail(): Nothing = throw IllegalArgumentException("invalid json at $index")

        fun readValue(): Any? {
            skipWhitespace()
            if (atEnd()) fail()
            return when (val c = source[index]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> {
                    expect("true")
                    true
                }
                'f' -> {
                    expect("false")
                    false
                }
                'n' -> {
                    expect("null")
                    null
                }
                else -> if (c == '-' || c.isDigit()) readNumber() else fail()
            }
        }

        private fun readObject(): Map<String, Any?> {
            enter()
            index++
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                exit()
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail()
                val key = readString()
                skipWhitespace()
                if (peek() != ':') fail()
                index++
                if (result.containsKey(key)) fail()
                result[key] = readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        exit()
                        return result
                    }
                    else -> fail()
                }
            }
        }

        private fun readArray(): List<Any?> {
            enter()
            index++
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                exit()
                return result
            }
            while (true) {
                result += readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        exit()
                        return result
                    }
                    else -> fail()
                }
            }
        }

        private fun readString(): String {
            index++
            val builder = StringBuilder()
            while (index < source.length) {
                val c = source[index++]
                when {
                    c == '"' -> return builder.toString()
                    c == '\\' -> {
                        if (index >= source.length) fail()
                        when (val escaped = source[index++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > source.length) fail()
                                val hex = source.substring(index, index + 4)
                                val code = hex.toIntOrNull(16) ?: fail()
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> fail()
                        }
                    }
                    c < ' ' -> fail()
                    else -> builder.append(c)
                }
            }
            fail()
        }

        private fun readNumber(): Any {
            val start = index
            if (peek() == '-') index++
            while (index < source.length && source[index].isDigit()) index++
            var isInteger = true
            if (index < source.length && source[index] == '.') {
                isInteger = false
                index++
                if (index >= source.length || !source[index].isDigit()) fail()
                while (index < source.length && source[index].isDigit()) index++
            }
            if (index < source.length && (source[index] == 'e' || source[index] == 'E')) {
                isInteger = false
                index++
                if (index < source.length && (source[index] == '+' || source[index] == '-')) index++
                if (index >= source.length || !source[index].isDigit()) fail()
                while (index < source.length && source[index].isDigit()) index++
            }
            val token = source.substring(start, index)
            if (token == "-" || token.isEmpty()) fail()
            return if (isInteger) {
                token.toLongOrNull() ?: token.toDoubleOrNull() ?: fail()
            } else {
                token.toDoubleOrNull() ?: fail()
            }
        }

        private fun expect(word: String) {
            if (!source.startsWith(word, index)) fail()
            index += word.length
        }

        private fun peek(): Char? = if (index < source.length) source[index] else null

        private fun enter() {
            if (++depth > MAX_DEPTH) fail()
        }

        private fun exit() {
            depth--
        }
    }

    private const val MAX_DEPTH = 16
}
