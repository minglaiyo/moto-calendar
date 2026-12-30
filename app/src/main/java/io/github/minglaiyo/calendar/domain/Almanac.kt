package io.github.minglaiyo.calendar.domain

import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.sin

/**
 * 黄历自算（阶段 4）：干支/纳音/建除/黄黑道/彭祖百忌/冲煞/宜忌/节气
 * 全部由公开历法算法推算，不搬原包 huangli.db。
 * 宜忌按建除十二神的传统口径整理，各家通书说法不一，仅作民俗参考。
 */
object Almanac {

    private val stems = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸")
    private val branches = listOf(
        "子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥",
    )
    private val zodiacs = listOf(
        "鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪",
    )

    /** 纳音五行，六十甲子两两一组共 30 名。 */
    private val nayin = listOf(
        "海中金", "炉中火", "大林木", "路旁土", "剑锋金", "山头火",
        "涧下水", "城头土", "白蜡金", "杨柳木", "泉中水", "屋上土",
        "霹雳火", "松柏木", "长流水", "沙中金", "山下火", "平地木",
        "壁上土", "金箔金", "覆灯火", "天河水", "大驿土", "钗钏金",
        "桑柘木", "大溪水", "沙中土", "天上火", "石榴木", "大海水",
    )

    private val jianchuNames = listOf(
        "建", "除", "满", "平", "定", "执", "破", "危", "成", "收", "开", "闭",
    )

    /** 建除十二神宜忌（传统口径整理）。 */
    private val jianchuYiJi: List<Pair<List<String>, List<String>>> = listOf(
        listOf("出行", "上任", "会友", "上书") to listOf("动土", "开仓", "嫁娶"),
        listOf("除服", "疗病", "出行", "拆卸", "入宅") to listOf("嫁娶", "移徙"),
        listOf("祭祀", "祈福", "进人口", "开市", "交易") to listOf("服药", "求医", "栽种"),
        listOf("修造", "动土", "平治道涂", "祭祀") to listOf("嫁娶", "开市", "出行"),
        listOf("冠带", "嫁娶", "纳采", "会亲友", "进人口") to listOf("诉讼", "出行"),
        listOf("捕捉", "畋猎", "祭祀", "祈福", "求嗣") to listOf("开市", "交易", "移徙"),
        listOf("求医", "治病", "破屋", "坏垣") to listOf("嫁娶", "开市", "出行", "入宅"),
        listOf("安床", "祭祀", "祈福", "纳财") to listOf("登高", "行船", "出行"),
        listOf("嫁娶", "开市", "入学", "出行", "移徙", "入宅") to listOf("诉讼"),
        listOf("纳财", "开市", "交易", "入宅", "安葬") to listOf("出行", "嫁娶"),
        listOf("开市", "出行", "嫁娶", "入宅", "动土") to listOf("安葬", "破土"),
        listOf("筑堤", "补垣", "塞穴", "纳财", "安葬") to listOf("开市", "出行", "嫁娶"),
    )

    /** 黄黑道十二值神，青龙起例随月支轮转。 */
    private val huangheiNames = listOf(
        "青龙", "明堂", "天刑", "朱雀", "金匮", "天德",
        "白虎", "玉堂", "天牢", "玄武", "司命", "勾陈",
    )
    private val huangdao = setOf("青龙", "明堂", "金匮", "天德", "玉堂", "司命")

    /** 彭祖百忌：天干忌。 */
    private val pengzuStem = listOf(
        "甲不开仓，财物耗散", "乙不栽植，千株不长", "丙不修灶，必见灾殃",
        "丁不剃头，头必生疮", "戊不受田，田主不祥", "己不破券，二比并亡",
        "庚不经络，织机虚张", "辛不合酱，主人不尝", "壬不决水，更难提防",
        "癸不词讼，理弱敌强",
    )

    /** 彭祖百忌：地支忌。 */
    private val pengzuBranch = listOf(
        "子不问卜，自惹祸殃", "丑不冠带，主不还乡", "寅不祭祀，神鬼不尝",
        "卯不穿井，水泉不香", "辰不哭泣，必主重丧", "巳不远行，财物伏藏",
        "午不苫盖，屋主更张", "未不服药，毒气入肠", "申不安床，鬼祟入房",
        "酉不会客，醉坐颠狂", "戌不吃犬，作怪上床", "亥不嫁娶，不利新郎",
    )

    /** 喜神方位（按日干）：甲己东北、乙庚西北、丙辛西南、丁壬正南、戊癸东南。 */
    private val xishen = listOf(
        "东北", "西北", "西南", "正南", "东南",
        "东北", "西北", "西南", "正南", "东南",
    )

    data class Day(
        val date: LocalDate,
        val yearPillar: String,
        val monthPillar: String,
        val dayPillar: String,
        val zodiac: String,
        /** 年柱纳音（如丙午年天河水），与生肖同属年柱。 */
        val yearNayin: String,
        /** 日柱纳音（如庚午日路旁土），与年柱纳音不可混标。 */
        val dayNayin: String,
        val jianchu: String,
        val huanghei: String,
        val isHuangdao: Boolean,
        val yi: List<String>,
        val ji: List<String>,
        val pengzu: List<String>,
        val chong: String,
        val sha: String,
        val xishen: String,
        val solarTerm: String?,
        val nextSolarTerm: Pair<String, LocalDate>?,
    )

    fun of(date: LocalDate): Day {
        val dayIndex = dayIndex(date)
        val dayStem = dayIndex % 10
        val dayBranch = dayIndex % 12

        val pillarYear = pillarYear(date)
        val yearIndex = Math.floorMod(pillarYear - 4, 60)
        val yearStem = yearIndex % 10
        val yearBranch = yearIndex % 12

        val monthBranch = monthBranch(date)
        // 五虎遁：甲己之年丙作首，乙庚之岁戊为头，丙辛必定寻庚起，
        // 丁壬壬位顺行流，戊癸甲寅好追求。
        val firstMonthStem = when (yearStem % 5) {
            0 -> 2 // 甲己 -> 丙
            1 -> 4 // 乙庚 -> 戊
            2 -> 6 // 丙辛 -> 庚
            3 -> 8 // 丁壬 -> 壬
            else -> 0 // 戊癸 -> 甲
        }
        val monthOffset = Math.floorMod(monthBranch - 2, 12) // 寅月为正月
        val monthStem = (firstMonthStem + monthOffset) % 10

        val jianchuIndex = Math.floorMod(dayBranch - monthBranch, 12)
        // 青龙起例：子午月起申、丑未月起戌、寅申月起子、卯酉月起寅、辰戌月起辰、巳亥月起午。
        val qinglongBranch = when (monthBranch % 6) {
            0 -> 8 // 子/午 -> 申
            1 -> 10 // 丑/未 -> 戌
            2 -> 0 // 寅/申 -> 子
            3 -> 2 // 卯/酉 -> 寅
            4 -> 4 // 辰/戌 -> 辰
            else -> 6 // 巳/亥 -> 午
        }
        val huanghei = huangheiNames[Math.floorMod(dayBranch - qinglongBranch, 12)]

        val (yi, ji) = jianchuYiJi[jianchuIndex]
        val chongBranch = (dayBranch + 6) % 12
        // 煞方按日支三合局：申子辰煞南、寅午戌煞北、巳酉丑煞东、亥卯未煞西。
        val sha = when (dayBranch % 4) {
            0 -> "南" // 子辰申
            1 -> "东" // 丑巳酉
            2 -> "北" // 寅午戌
            else -> "西" // 卯未亥
        }

        val terms = solarTerms(date.year) + solarTerms(date.year + 1)
        val todayTerm = terms.firstOrNull { it.second == date }?.first
        val nextTerm = terms.firstOrNull { it.second.isAfter(date) }

        return Day(
            date = date,
            yearPillar = stems[yearStem] + branches[yearBranch],
            monthPillar = stems[monthStem] + branches[monthBranch],
            dayPillar = stems[dayStem] + branches[dayBranch],
            zodiac = zodiacs[yearBranch],
            yearNayin = nayin[yearIndex / 2],
            dayNayin = nayin[dayIndex / 2],
            jianchu = jianchuNames[jianchuIndex],
            huanghei = huanghei,
            isHuangdao = huanghei in huangdao,
            yi = yi,
            ji = ji,
            pengzu = listOf(pengzuStem[dayStem], pengzuBranch[dayBranch]),
            chong = "冲${zodiacs[chongBranch]}（${branches[chongBranch]}）",
            sha = "煞$sha",
            xishen = xishen[dayStem],
            solarTerm = todayTerm,
            nextSolarTerm = nextTerm,
        )
    }

    /**
     * 日柱序号 0..59（0=甲子）。儒略日数锚定：
     * 1949-10-01 为甲子日，2000-01-01 为戊午日，2026-12-27 为乙亥日，均已核。
     */
    fun dayIndex(date: LocalDate): Int {
        val julianDayNumber = date.toEpochDay() + 2440588L
        return Math.floorMod(julianDayNumber + 49, 60L).toInt()
    }

    /** 年柱以立春为界：立春前仍属上一年干支。 */
    fun pillarYear(date: LocalDate): Int {
        val lichun = solarTerms(date.year).first { it.first == "立春" }.second
        return if (date.isBefore(lichun)) date.year - 1 else date.year
    }

    /**
     * 节气月支：以十二「节」为界（立春寅、惊蛰卯、清明辰、立夏巳、芒种午、
     * 小暑未、立秋申、白露酉、寒露戌、立冬亥、大雪子、小寒丑）。
     */
    fun monthBranch(date: LocalDate): Int {
        val jie = listOf(
            "立春" to 2, "惊蛰" to 3, "清明" to 4, "立夏" to 5,
            "芒种" to 6, "小暑" to 7, "立秋" to 8, "白露" to 9,
            "寒露" to 10, "立冬" to 11, "大雪" to 0, "小寒" to 1,
        )
        val candidates = (date.year - 1..date.year).flatMap { year ->
            val terms = solarTerms(year).toMap()
            jie.mapNotNull { (name, branch) -> terms[name]?.let { it to branch } }
        }.filter { !it.first.isAfter(date) }
        return candidates.maxByOrNull { it.first }?.second ?: 1
    }

    // ---- 节气：太阳视黄经每 15° 一节气，低精度天文公式自算 ----

    private val termNames = listOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分",
        "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
        "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
        "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
    )

    private val termCache = mutableMapOf<Int, List<Pair<String, LocalDate>>>()

    /** 某公历年的 24 节气日期（北京时间），如 2026 清明 4 月 5 日、冬至 12 月 22 日。 */
    fun solarTerms(year: Int): List<Pair<String, LocalDate>> =
        synchronized(termCache) { termCache.getOrPut(year) { computeSolarTerms(year) } }

    fun solarTermOn(date: LocalDate): String? =
        solarTerms(date.year).firstOrNull { it.second == date }?.first

    private fun computeSolarTerms(year: Int): List<Pair<String, LocalDate>> {
        val result = mutableListOf<Pair<String, LocalDate>>()
        var date = LocalDate.of(year, 1, 1)
        var previous = sunLongitude(julianDay(date))
        // 逐日采样正午（北京时间）太阳黄经，跨过节气黄经时按比例内插交节时刻。
        repeat(366) {
            val next = date.plusDays(1)
            val current = sunLongitude(julianDay(next))
            val span = mod360(current - previous)
            for (k in termNames.indices) {
                val target = (285.0 + 15.0 * k) % 360.0 // 小寒黄经 285°
                val travelled = mod360(target - previous)
                if (travelled > 0 && travelled <= span) {
                    // previous 采样点为 date 正午；交节在 date 正午后 travelled/span 天。
                    val crossing = date.atTime(12, 0)
                        .plusMinutes((travelled / span * 24 * 60).toLong())
                    if (crossing.year == year) {
                        result += termNames[k] to crossing.toLocalDate()
                    }
                }
            }
            previous = current
            date = next
        }
        return result.sortedBy { it.second }
    }

    private fun mod360(value: Double): Double =
        value - 360.0 * floor(value / 360.0)

    /** 北京时间正午对应的儒略日。 */
    private fun julianDay(date: LocalDate): Double =
        date.toEpochDay() + 2440588.0 - 0.5 + 4.0 / 24.0

    /** 太阳视黄经（Meeus 低精度公式，误差约 0.01°，定节气日期足够）。 */
    private fun sunLongitude(julianDay: Double): Double {
        val t = (julianDay - 2451545.0) / 36525.0
        val meanLongitude = (280.46646 + t * (36000.76983 + 0.0003032 * t)) % 360.0
        val meanAnomaly = Math.toRadians(357.52911 + t * (35999.05029 - 0.0001537 * t))
        val center = (1.914602 - t * (0.004817 + 0.000014 * t)) * sin(meanAnomaly) +
            (0.019993 - 0.000101 * t) * sin(2 * meanAnomaly) +
            0.000289 * sin(3 * meanAnomaly)
        val omega = Math.toRadians(125.04 - 1934.136 * t)
        val longitude = meanLongitude + center - 0.00569 - 0.00478 * sin(omega)
        return longitude - 360.0 * floor(longitude / 360.0)
    }

    /** 十二时辰黄黑道：时辰名、时刻、值神与是否黄道吉时。 */
    data class HourLuck(
        val name: String,
        val range: String,
        val god: String,
        val isLucky: Boolean,
    )

    private val hourRanges = listOf(
        "23:00–01:00", "01:00–03:00", "03:00–05:00", "05:00–07:00",
        "07:00–09:00", "09:00–11:00", "11:00–13:00", "13:00–15:00",
        "15:00–17:00", "17:00–19:00", "19:00–21:00", "21:00–23:00",
    )

    /**
     * 时辰吉凶：按日支起青龙（子午日起申、丑未起戌、寅申起子、
     * 卯酉起寅、辰戌起辰、巳亥起午），十二值神顺行十二时辰。
     * 青龙/明堂/金匮/天德/玉堂/司命为黄道吉时，其余为黑道。
     */
    fun hourLuck(date: LocalDate): List<HourLuck> {
        val dayBranch = Math.floorMod(dayIndex(date), 12)
        val qinglongBranch = when (dayBranch % 6) {
            0 -> 8
            1 -> 10
            2 -> 0
            3 -> 2
            4 -> 4
            else -> 6
        }
        return branches.mapIndexed { branch, name ->
            val god = huangheiNames[Math.floorMod(branch - qinglongBranch, 12)]
            HourLuck(
                name = "${name}时",
                range = hourRanges[branch],
                god = god,
                isLucky = god in huangdao,
            )
        }
    }

    /** 当日黄道吉时（时辰名），供黄历页与小部件摘要使用。 */
    fun luckyHours(date: LocalDate): List<String> =
        hourLuck(date).filter { it.isLucky }.map { it.name }
}
