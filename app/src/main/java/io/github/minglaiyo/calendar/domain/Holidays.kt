package io.github.minglaiyo.calendar.domain

import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.DayOfWeek
import java.time.LocalDate

/** 法定节假日标记：[isRest] 休，false 为调休上班（班）。 */
data class HolidayMark(val name: String, val isRest: Boolean)

/** 节日条目（节日页/议程卡用）。 */
data class Festival(
    val name: String,
    val date: LocalDate,
    val kind: String, // 传统节日 / 节气 / 现代节日
    val description: String,
)

/**
 * 法定节假日 + 调休（内置近年国务院办公厅通知数据）与节日表（阶段 4）。
 * 数据覆盖 2025–2027 年；超出范围不标记，等新通知公布后补数据。
 */
object Holidays {

    val supportedYears = 2025..2027

    private data class Range(val start: LocalDate, val end: LocalDate, val name: String)

    private fun range(year: Int, start: String, end: String, name: String): Range {
        fun parse(s: String): LocalDate {
            val (month, day) = s.split("-").map { it.toInt() }
            return LocalDate.of(year, month, day)
        }
        return Range(parse(start), parse(end), name)
    }

    private val restRanges: List<Range> = listOf(
        // 2025
        range(2025, "1-1", "1-1", "元旦"),
        range(2025, "1-28", "2-4", "春节"),
        range(2025, "4-4", "4-6", "清明节"),
        range(2025, "5-1", "5-5", "劳动节"),
        range(2025, "5-31", "6-2", "端午节"),
        range(2025, "10-1", "10-8", "国庆节"),
        // 2026（国办发明电〔2025〕7号）
        range(2026, "1-1", "1-3", "元旦"),
        range(2026, "2-15", "2-23", "春节"),
        range(2026, "4-4", "4-6", "清明节"),
        range(2026, "5-1", "5-5", "劳动节"),
        range(2026, "6-19", "6-21", "端午节"),
        range(2026, "9-25", "9-27", "中秋节"),
        range(2026, "10-1", "10-7", "国庆节"),
        // 2027（国办发明电〔2026〕10号）
        range(2027, "1-1", "1-3", "元旦"),
        range(2027, "2-5", "2-13", "春节"),
        range(2027, "4-3", "4-5", "清明节"),
        range(2027, "5-1", "5-5", "劳动节"),
        range(2027, "6-9", "6-9", "端午节"),
        range(2027, "9-15", "9-15", "中秋节"),
        range(2027, "10-1", "10-7", "国庆节"),
    )

    private val workDays: Map<LocalDate, String> = listOf(
        // 2025
        LocalDate.of(2025, 1, 26) to "春节",
        LocalDate.of(2025, 2, 8) to "春节",
        LocalDate.of(2025, 4, 27) to "劳动节",
        LocalDate.of(2025, 9, 28) to "国庆节",
        LocalDate.of(2025, 10, 11) to "国庆节",
        // 2026
        LocalDate.of(2026, 1, 4) to "元旦",
        LocalDate.of(2026, 2, 14) to "春节",
        LocalDate.of(2026, 2, 28) to "春节",
        LocalDate.of(2026, 5, 9) to "劳动节",
        LocalDate.of(2026, 9, 20) to "国庆节",
        LocalDate.of(2026, 10, 10) to "国庆节",
        // 2027
        LocalDate.of(2027, 1, 31) to "春节",
        LocalDate.of(2027, 2, 14) to "春节",
        LocalDate.of(2027, 5, 8) to "劳动节",
        LocalDate.of(2027, 9, 26) to "国庆节",
        LocalDate.of(2027, 10, 9) to "国庆节",
    ).toMap()

    // 生效的节假日数据包（HolidayPackStore 已按 manual > synced 选好每一年一份）：
    // 某年有数据包时该年以数据包为准（替换内置同年数据），无数据包年份用内置。
    @Volatile
    private var customRests: List<Range> = emptyList()

    @Volatile
    private var customWorks: Map<LocalDate, String> = emptyMap()

    @Volatile
    private var customYears: Set<Int> = emptySet()

    /** 应用生效数据包（整体替换，优先级已由存储层选好）；空列表恢复仅内置数据。 */
    fun setCustomPacks(packs: List<HolidayPack>) {
        customRests = packs.flatMap { pack ->
            pack.rests.map { Range(it.start, it.end, it.name) }
        }
        customWorks = packs.flatMap { pack ->
            pack.works.map { it.date to it.name }
        }.toMap()
        customYears = packs.map { it.year }.toSet()
    }

    /** 生效数据包覆盖的年份（升序）。 */
    fun importedYears(): List<Int> = customYears.sorted()

    /** 某日的休/班标记，无标记返回 null。导入年份以内置数据为底不再叠加。 */
    fun mark(date: LocalDate): HolidayMark? {
        if (date.year in customYears) {
            customWorks[date]?.let { return HolidayMark(it, isRest = false) }
            val customRest = customRests.firstOrNull {
                !date.isBefore(it.start) && !date.isAfter(it.end)
            }
            return customRest?.let { HolidayMark(it.name, isRest = true) }
        }
        workDays[date]?.let { return HolidayMark(it, isRest = false) }
        val rest = restRanges.firstOrNull { !date.isBefore(it.start) && !date.isAfter(it.end) }
        return rest?.let { HolidayMark(it.name, isRest = true) }
    }

    /** 某年假期安排一览（节日页顶部用）：假期名 + 区间 + 调休上班日。 */
    data class Arrangement(
        val name: String,
        val start: LocalDate,
        val end: LocalDate,
        val workDays: List<LocalDate>,
    ) {
        val days: Long get() = end.toEpochDay() - start.toEpochDay() + 1
    }

    fun arrangements(year: Int): List<Arrangement> {
        val rests = if (year in customYears) {
            customRests.filter { it.start.year == year }
        } else {
            restRanges.filter { it.start.year == year }
        }
        val works = workDays.filterKeys { it.year !in customYears } + customWorks
        return rests.sortedBy { it.start }.map { range ->
            Arrangement(
                name = range.name,
                start = range.start,
                end = range.end,
                workDays = works.filterValues { it == range.name }
                    .keys.filter { it.year == year }.sorted(),
            )
        }
    }

    // ---- 节日表 ----

    private data class LunarFestival(
        val month: Int,
        val day: Int,
        val name: String,
        val description: String,
    )

    private val lunarFestivals = listOf(
        LunarFestival(1, 1, "春节", "农历新年，贴春联、拜年、吃年夜饭，辞旧迎新。"),
        LunarFestival(1, 15, "元宵节", "正月十五赏花灯、吃元宵，春节庆祝的收尾。"),
        LunarFestival(2, 2, "龙抬头", "二月二，春耕将始，民间有剃头、吃春饼的习俗。"),
        LunarFestival(5, 5, "端午节", "五月初五，赛龙舟、吃粽子、挂艾草，纪念屈原。"),
        LunarFestival(7, 7, "七夕", "七月初七，牛郎织女相会之日，传统乞巧节。"),
        LunarFestival(7, 15, "中元节", "七月十五，祭祖、放河灯，慎终追远。"),
        LunarFestival(8, 15, "中秋节", "八月十五月圆之夜，赏月、吃月饼，阖家团圆。"),
        LunarFestival(9, 9, "重阳节", "九月初九登高、赏菊、敬老，又称老人节。"),
        LunarFestival(12, 8, "腊八节", "腊月初八喝腊八粥，年味渐浓。"),
        LunarFestival(12, 23, "小年", "腊月廿三祭灶，扫尘迎新，春节序幕拉开。"),
    )

    private data class SolarFestival(
        val month: Int,
        val day: Int,
        val name: String,
        val description: String,
    )

    private val solarFestivals = listOf(
        SolarFestival(1, 1, "元旦", "公历新年第一天。"),
        SolarFestival(2, 14, "情人节", "西方传统节日，互赠鲜花与巧克力。"),
        SolarFestival(3, 8, "妇女节", "国际劳动妇女节。"),
        SolarFestival(3, 12, "植树节", "提倡植树造林、绿化环境。"),
        SolarFestival(4, 1, "愚人节", "西方民间节日，以玩笑为乐。"),
        SolarFestival(5, 1, "劳动节", "国际劳动节，致敬劳动者。"),
        SolarFestival(5, 4, "青年节", "纪念五四运动的青年节日。"),
        SolarFestival(6, 1, "儿童节", "国际儿童节。"),
        SolarFestival(7, 1, "建党节", "中国共产党成立纪念日。"),
        SolarFestival(8, 1, "建军节", "中国人民解放军建军纪念日。"),
        SolarFestival(9, 10, "教师节", "尊师重教，感谢师恩。"),
        SolarFestival(10, 1, "国庆节", "中华人民共和国国庆日。"),
        SolarFestival(12, 25, "圣诞节", "西方传统节日。"),
    )

    private val termDescriptions = mapOf(
        "小寒" to "一年中最冷时段的开始，防寒保暖。",
        "大寒" to "寒冷到极点，岁末迎新。",
        "立春" to "春季开始，万物复苏，年柱以此为界。",
        "雨水" to "降雨渐多，气温回升。",
        "惊蛰" to "春雷始鸣，蛰虫惊醒，春耕忙碌。",
        "春分" to "昼夜平分，春意正浓。",
        "清明" to "气清景明，扫墓祭祖、踏青郊游。",
        "谷雨" to "雨生百谷，播种移苗的好时节。",
        "立夏" to "夏季开始，万物繁茂。",
        "小满" to "麦类灌浆，籽粒渐满。",
        "芒种" to "有芒作物成熟，夏收夏种两头忙。",
        "夏至" to "白昼最长，盛夏将至。",
        "小暑" to "暑气渐盛，防暑降温。",
        "大暑" to "一年中最热的时段。",
        "立秋" to "秋季开始，暑去凉来。",
        "处暑" to "暑气至此而止，秋高气爽。",
        "白露" to "露凝而白，昼夜温差加大。",
        "秋分" to "昼夜再次平分，秋收时节。",
        "寒露" to "露气寒冷，深秋已至。",
        "霜降" to "初霜出现，草木黄落。",
        "立冬" to "冬季开始，收藏进补。",
        "小雪" to "开始降雪，雪量不大。",
        "大雪" to "降雪渐盛，银装素裹。",
        "冬至" to "白昼最短，数九寒天开始，北方吃饺子、南方吃汤圆。",
    )

    // 全年节日表缓存：festivalsOn 曾每次重算全年农历换算，议程/月格反复调用是卡顿源。
    private val yearCache = mutableMapOf<Int, List<Festival>>()

    /** 某公历年的全部节日（传统+节气+现代），按日期排序。 */
    fun festivalsOfYear(year: Int): List<Festival> =
        synchronized(yearCache) { yearCache.getOrPut(year) { computeFestivalsOfYear(year) } }

    private fun computeFestivalsOfYear(year: Int): List<Festival> {
        val result = mutableListOf<Festival>()
        // 农历节日：腊八/小年/除夕可能落在次年公历 1 月，故扫前后两个农历年再过滤。
        // lunarYear 为公历等值农历年（2026 年正月初一即农历 2026 年，
        // lunarToSolar 内部再换 ICU EXTENDED_YEAR），与公历 year 同口径比较。
        for (lunarYear in year - 1..year) {
            for (festival in lunarFestivals) {
                val date = LunarCalendar.lunarToSolar(
                    lunarYear, festival.month, festival.day, isLeapMonth = false,
                )
                if (date != null && date.year == year) {
                    result += Festival(festival.name, date, "传统节日", festival.description)
                }
            }
            // 除夕 = 下一年春节前一天。
            val spring = LunarCalendar.lunarToSolar(lunarYear + 1, 1, 1, isLeapMonth = false)
            val eve = spring?.minusDays(1)
            if (eve != null && eve.year == year) {
                result += Festival("除夕", eve, "传统节日", "岁除之夜，年夜饭、守岁、迎新春。")
            }
        }
        for (festival in solarFestivals) {
            result += Festival(
                festival.name,
                LocalDate.of(year, festival.month, festival.day),
                "现代节日",
                festival.description,
            )
        }
        // 母亲节 5 月第二个周日、父亲节 6 月第三个周日、感恩节 11 月第四个周四。
        result += Festival("母亲节", nthWeekday(year, 5, DayOfWeek.SUNDAY, 2), "现代节日", "感恩母亲，送花表心意。")
        result += Festival("父亲节", nthWeekday(year, 6, DayOfWeek.SUNDAY, 3), "现代节日", "感恩父亲。")
        result += Festival("感恩节", nthWeekday(year, 11, DayOfWeek.THURSDAY, 4), "现代节日", "西方传统节日，阖家聚餐感恩。")
        for ((name, date) in Almanac.solarTerms(year)) {
            result += Festival(name, date, "节气", termDescriptions[name] ?: "")
        }
        return result.sortedWith(compareBy({ it.date }, { it.name }))
    }

    fun festivalsOn(date: LocalDate): List<Festival> =
        festivalsOfYear(date.year).filter { it.date == date }

    private fun nthWeekday(year: Int, month: Int, dayOfWeek: DayOfWeek, n: Int): LocalDate {
        var date = LocalDate.of(year, month, 1)
        while (date.dayOfWeek != dayOfWeek) date = date.plusDays(1)
        return date.plusWeeks((n - 1).toLong())
    }
}
