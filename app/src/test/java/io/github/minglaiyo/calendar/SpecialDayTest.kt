package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 生日/纪念/倒计时/独立提醒纯逻辑单测；农历换算注入假实现
 * （农历正月初一固定映射到公历 2 月 1 日、腊月三十映射到次年 1 月 31 日）。
 */
class SpecialDayTest {

    private val fakeLunarToSolar: (Int, Int, Int, Boolean) -> LocalDate? =
        { year, month, day, _ ->
            when {
                month == 1 && day == 1 -> LocalDate.of(year, 2, 1)
                month == 12 && day == 30 -> LocalDate.of(year + 1, 1, 31)
                else -> LocalDate.of(year, month, minOf(day, 28))
            }
        }

    private fun birthday(
        basis: SpecialBasis = SpecialBasis.SOLAR,
        year: Int? = 1990,
        month: Int = 3,
        day: Int = 5,
        lunarMonth: Int = 2,
        lunarDay: Int = 9,
        lunarYear: Int? = 1990,
    ) = SpecialDay(
        id = 1,
        kind = SpecialKind.BIRTHDAY,
        name = "妈妈",
        basis = basis,
        year = year,
        month = month,
        day = day,
        lunarMonth = lunarMonth,
        lunarDay = lunarDay,
        lunarLeap = false,
        lunarYear = lunarYear,
    )

    @Test
    fun solarBirthdayAgeAndNext() {
        val day = birthday()
        val next = SpecialDays.nextOccurrence(day, LocalDate.of(2026, 12, 27), fakeLunarToSolar)
        assertEquals(LocalDate.of(2027, 3, 5), next?.date)
        assertEquals(37, next?.years)
        assertEquals("37岁", SpecialDays.yearsLabel(next!!))
        // 当天算就是今天。
        val sameDay = SpecialDays.nextOccurrence(day, LocalDate.of(2027, 3, 5), fakeLunarToSolar)
        assertEquals(LocalDate.of(2027, 3, 5), sameDay?.date)
    }

    @Test
    fun feb29ClampsToFeb28() {
        val day = birthday(month = 2, day = 29)
        val next = SpecialDays.nextOccurrence(day, LocalDate.of(2027, 1, 1), fakeLunarToSolar)
        assertEquals(LocalDate.of(2027, 2, 28), next?.date)
    }

    @Test
    fun lunarOnlyAndBoth() {
        val lunar = birthday(basis = SpecialBasis.LUNAR, lunarMonth = 1, lunarDay = 1)
        val nextLunar =
            SpecialDays.nextOccurrence(lunar, LocalDate.of(2026, 12, 27), fakeLunarToSolar)
        assertEquals(LocalDate.of(2027, 2, 1), nextLunar?.date)
        assertTrue(nextLunar!!.lunar)

        val both = birthday(basis = SpecialBasis.BOTH, lunarMonth = 1, lunarDay = 1)
        val inYear = SpecialDays.occurrencesInYear(both, 2027, fakeLunarToSolar)
        assertEquals(2, inYear.size)
        assertEquals(LocalDate.of(2027, 2, 1), inYear[0].date)
        assertEquals(LocalDate.of(2027, 3, 5), inYear[1].date)
    }

    @Test
    fun lunarEveSpillsToNextSolarYear() {
        // 腊月三十（农历 2026 年）落在公历 2027-01-31，区间查询要能找到。
        val day = birthday(basis = SpecialBasis.LUNAR, lunarMonth = 12, lunarDay = 30)
        val found = SpecialDays.occurrencesBetween(
            listOf(day),
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 31),
            fakeLunarToSolar,
        )
        assertEquals(1, found.size)
        assertEquals(LocalDate.of(2027, 1, 31), found[0].date)
    }

    @Test
    fun anniversaryYearsAndNoYear() {
        val anniversary = birthday().copy(
            kind = SpecialKind.ANNIVERSARY,
            year = 2020,
            lunarYear = 2020,
        )
        val next = SpecialDays.nextOccurrence(
            anniversary,
            LocalDate.of(2026, 1, 1),
            fakeLunarToSolar,
        )
        assertEquals("6周年", SpecialDays.yearsLabel(next!!))

        val noYear = birthday(year = null, lunarYear = null)
        val nextNoYear =
            SpecialDays.nextOccurrence(noYear, LocalDate.of(2026, 1, 1), fakeLunarToSolar)
        assertNull(nextNoYear?.years)
        assertEquals("", SpecialDays.yearsLabel(nextNoYear!!))
    }

    @Test
    fun countdownDaysAndPast() {
        val countdown = birthday().copy(
            kind = SpecialKind.COUNTDOWN,
            name = "考试",
            year = 2027,
            month = 6,
            day = 7,
        )
        assertEquals(
            162L,
            SpecialDays.countdownDaysLeft(countdown, LocalDate.of(2026, 12, 27)),
        )
        assertEquals(
            0L,
            SpecialDays.countdownDaysLeft(countdown, LocalDate.of(2027, 6, 7)),
        )
        assertTrue(
            SpecialDays.countdownDaysLeft(countdown, LocalDate.of(2027, 6, 10))!! < 0,
        )
        assertNull(
            SpecialDays.nextOccurrence(countdown, LocalDate.of(2027, 6, 8), fakeLunarToSolar),
        )
    }

    @Test
    fun nextReminderRespectsAdvanceAndTime() {
        val day = birthday().copy(remindDaysBefore = 1, remindMinuteOfDay = 9 * 60)
        // 2027-03-05 生日，提前 1 天 09:00 提醒。
        assertEquals(
            LocalDateTime.of(2027, 3, 4, 9, 0),
            SpecialDays.nextReminderAt(
                day,
                LocalDateTime.of(2026, 12, 27, 10, 0),
                fakeLunarToSolar,
            ),
        )
        // 提醒时刻已过（当天 10:00）→ 等下一年，不补发。
        assertEquals(
            LocalDateTime.of(2028, 3, 4, 9, 0),
            SpecialDays.nextReminderAt(
                day,
                LocalDateTime.of(2027, 3, 4, 10, 0),
                fakeLunarToSolar,
            ),
        )
    }

    @Test
    fun legacyExtendedLunarYearMigratesOnDecode() {
        // 旧版落盘：lunarYear 存的是 ICU EXTENDED_YEAR（1990 农历年 = 4627）。
        val legacyText = SpecialDays.encode(listOf(birthday(lunarYear = 1990)))
            .removeSuffix("|1990") + "|4627"
        assertTrue(SpecialDays.needsLunarYearMigration(legacyText))
        val decoded = SpecialDays.decode(legacyText)
        assertEquals(1990, decoded[0].lunarYear)
        // 归一化后重新落盘写公历等值年，不再需要迁移。
        val migratedText = SpecialDays.encode(decoded)
        assertTrue(migratedText.endsWith("|1990"))
        assertFalse(SpecialDays.needsLunarYearMigration(migratedText))
        // 正常年份不触发迁移、原样保留。
        val normalText = SpecialDays.encode(listOf(birthday(lunarYear = 2026)))
        assertFalse(SpecialDays.needsLunarYearMigration(normalText))
        assertEquals(2026, SpecialDays.decode(normalText)[0].lunarYear)
    }

    @Test
    fun legacyExtendedLunarYearAgeNotNegative() {
        // 内存里仍是旧 EXTENDED 值时，农历发生年龄也按归一化后的起始年算。
        val day = birthday(
            basis = SpecialBasis.LUNAR,
            lunarMonth = 1,
            lunarDay = 1,
            lunarYear = 4627,
        )
        val occurrences = SpecialDays.occurrencesInYear(day, 2027, fakeLunarToSolar)
        assertEquals(1, occurrences.size)
        assertEquals(LocalDate.of(2027, 2, 1), occurrences[0].date)
        assertEquals(37, occurrences[0].years)
        assertEquals("37岁", SpecialDays.yearsLabel(occurrences[0]))
        // encode 同样归一化，不把旧口径写回去。
        assertTrue(SpecialDays.encode(listOf(day)).endsWith("|1990"))
    }

    private fun reminder() = birthday().copy(
        kind = SpecialKind.REMINDER,
        name = "交房租",
        year = 2027,
        month = 1,
        day = 15,
        lunarYear = null,
        remindDaysBefore = 0,
        remindMinuteOfDay = 14 * 60 + 30,
    )

    @Test
    fun reminderOccursOnceAtTargetDate() {
        val day = reminder()
        // 只有目标年一次发生，前后年份都没有（月视图标记/议程靠此）。
        assertEquals(
            listOf(LocalDate.of(2027, 1, 15)),
            SpecialDays.occurrencesInYear(day, 2027, fakeLunarToSolar).map { it.date },
        )
        assertTrue(SpecialDays.occurrencesInYear(day, 2026, fakeLunarToSolar).isEmpty())
        assertTrue(SpecialDays.occurrencesInYear(day, 2028, fakeLunarToSolar).isEmpty())
        assertEquals(
            LocalDate.of(2027, 1, 15),
            SpecialDays.nextOccurrence(
                day,
                LocalDate.of(2027, 1, 15),
                fakeLunarToSolar,
            )?.date,
        )
        // 过后不再发生。
        assertNull(
            SpecialDays.nextOccurrence(day, LocalDate.of(2027, 1, 16), fakeLunarToSolar),
        )
        assertEquals(LocalDate.of(2027, 1, 15), SpecialDays.oneShotTarget(day))
        assertNull(SpecialDays.countdownTarget(day))
        assertEquals("提醒", SpecialDays.kindLabel(day.kind))
        val occurrence = SpecialDays.nextOccurrence(
            day,
            LocalDate.of(2026, 12, 27),
            fakeLunarToSolar,
        )
        assertEquals("", SpecialDays.yearsLabel(occurrence!!))
    }

    @Test
    fun reminderTriggersAtTargetTimeWithoutAdvance() {
        val day = reminder()
        // 目标日 14:30 触发；即使存量数据提前天数非 0 也恒不提前。
        assertEquals(
            LocalDateTime.of(2027, 1, 15, 14, 30),
            SpecialDays.nextReminderAt(
                day.copy(remindDaysBefore = 3),
                LocalDateTime.of(2026, 12, 27, 10, 0),
                fakeLunarToSolar,
            ),
        )
        // 当天触发时刻已过：一次性条目不再补发、也没有下一次。
        assertNull(
            SpecialDays.nextReminderAt(
                day,
                LocalDateTime.of(2027, 1, 15, 14, 31),
                fakeLunarToSolar,
            ),
        )
        assertNull(
            SpecialDays.nextReminderAt(
                day,
                LocalDateTime.of(2027, 1, 16, 0, 0),
                fakeLunarToSolar,
            ),
        )
    }

    @Test
    fun parseContactBirthdayFormats() {
        // 无年份与带年份两种联系人写法。
        assertEquals(
            SpecialDays.ContactBirthday(null, 3, 5),
            SpecialDays.parseContactBirthday("--03-05"),
        )
        assertEquals(
            SpecialDays.ContactBirthday(1990, 3, 5),
            SpecialDays.parseContactBirthday("1990-03-05"),
        )
        // 无年份 2 月 29 日合法；非闰年带年份的 2 月 29 日不合法。
        assertEquals(
            SpecialDays.ContactBirthday(null, 2, 29),
            SpecialDays.parseContactBirthday("--02-29"),
        )
        assertNull(SpecialDays.parseContactBirthday("2027-02-29"))
        assertEquals(
            SpecialDays.ContactBirthday(2028, 2, 29),
            SpecialDays.parseContactBirthday("2028-02-29"),
        )
        // 无法识别的一律跳过（null）。
        assertNull(SpecialDays.parseContactBirthday(null))
        assertNull(SpecialDays.parseContactBirthday(""))
        assertNull(SpecialDays.parseContactBirthday("03/05"))
        assertNull(SpecialDays.parseContactBirthday("--13-01"))
        assertNull(SpecialDays.parseContactBirthday("--04-31"))
    }

    @Test
    fun contactBirthdayDedupeKey() {
        // 姓名去空白、忽略大小写后与月日组成去重键。
        assertEquals(
            SpecialDays.contactBirthdayKey("妈妈", 3, 5),
            SpecialDays.contactBirthdayKey(" 妈妈 ", 3, 5),
        )
        assertEquals(
            SpecialDays.contactBirthdayKey("Alice", 3, 5),
            SpecialDays.contactBirthdayKey("alice", 3, 5),
        )
        assertTrue(
            SpecialDays.contactBirthdayKey("妈妈", 3, 5) !=
                SpecialDays.contactBirthdayKey("妈妈", 3, 6),
        )
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val days = listOf(
            birthday().copy(name = "妈|妈%100", note = "买花\n订蛋糕"),
            birthday().copy(
                id = 2,
                kind = SpecialKind.COUNTDOWN,
                name = "考试",
                year = 2027,
                lunarYear = null,
            ),
            reminder().copy(id = 3, note = "带身份证"),
        )
        assertEquals(days, SpecialDays.decode(SpecialDays.encode(days)))
        assertEquals(emptyList<SpecialDay>(), SpecialDays.decode(""))
        // 损坏行跳过，不拖垮整表。
        assertEquals(1, SpecialDays.decode("garbage\n" + SpecialDays.encode(days.take(1))).size)
    }

    /** 把一条 encode 结果的第 [index] 字段换成 [value]。 */
    private fun withField(day: SpecialDay, index: Int, value: String): String {
        val parts = SpecialDays.encode(listOf(day)).split("|").toMutableList()
        parts[index] = value
        return parts.joinToString("|")
    }

    @Test
    fun decodeStrictAcceptsValidAndLegacy() {
        val days = listOf(birthday(), reminder().copy(id = 3))
        assertEquals(days, SpecialDays.decodeStrict(SpecialDays.encode(days)))
        assertEquals(emptyList<SpecialDay>(), SpecialDays.decodeStrict(""))
        // 末尾换行容忍；2 月 29 日（平年起始年）合法。
        assertEquals(
            days,
            SpecialDays.decodeStrict(SpecialDays.encode(days) + "\n"),
        )
        assertEquals(
            1,
            SpecialDays.decodeStrict(
                SpecialDays.encode(listOf(birthday(month = 2, day = 29))),
            )?.size,
        )
        // 旧 EXTENDED 农历年归一化后在范围内，不拒。
        val legacy = SpecialDays.encode(listOf(birthday(lunarYear = 1990)))
            .removeSuffix("|1990") + "|4627"
        assertEquals(1990, SpecialDays.decodeStrict(legacy)?.get(0)?.lunarYear)
    }

    @Test
    fun decodeStrictRejectsAnyBadField() {
        val day = birthday()
        // 字段序：0 id,1 kind,2 name,3 basis,4 year,5 month,6 day,
        // 7 lunarMonth,8 lunarDay,9 lunarLeap,10 daysBefore,
        // 11 minuteOfDay,12 note,13 lunarYear。
        val badRows = listOf(
            withField(day, 0, "0"),
            withField(day, 0, "-1"),
            withField(day, 0, "abc"),
            withField(day, 1, "PARTY"),
            withField(day, 2, ""),
            withField(day, 2, "坏%ZZ名"),
            withField(day, 3, "SOLARISH"),
            withField(day, 4, "1700"),
            withField(day, 4, "2201"),
            withField(day, 4, "abc"),
            withField(day, 5, "0"),
            withField(day, 5, "13"),
            withField(day, 6, "0"),
            withField(day, 6, "32"),
            withField(day.copy(month = 4), 6, "31"),
            withField(day, 7, "13"),
            withField(day, 8, "0"),
            withField(day, 8, "31"),
            withField(day, 9, "2"),
            withField(day, 10, "-1"),
            withField(day, 10, "31"),
            withField(day, 11, "-1"),
            withField(day, 11, "1440"),
            withField(day, 13, "9999"),
            // 一次性条目缺目标年。
            withField(reminder(), 4, ""),
            // 截断：少一字段。
            SpecialDays.encode(listOf(day)).split("|").dropLast(1)
                .joinToString("|"),
        )
        for (row in badRows) {
            assertNull("应拒绝坏行：${row}", SpecialDays.decodeStrict(row))
        }
        // 一好一坏、行间空行、id 重复都整表拒。
        val good = SpecialDays.encode(listOf(day))
        assertNull(SpecialDays.decodeStrict(good + "\n" + withField(day, 5, "13")))
        assertNull(SpecialDays.decodeStrict(good + "\n\n" + good.replaceFirst("1|", "2|")))
        assertNull(SpecialDays.decodeStrict(good + "\n" + good))
    }

    @Test
    fun decodeDropsOutOfRangeRowsButKeepsGood() {
        val good = birthday()
        val text = listOf(
            withField(good.copy(id = 2), 5, "13"),
            SpecialDays.encode(listOf(good)),
            withField(good.copy(id = 3), 11, "9999"),
            withField(good.copy(id = 4), 10, "99"),
            "garbage",
        ).joinToString("\n")
        // 越界行丢弃不进推算，合法行保留。
        assertEquals(listOf(good), SpecialDays.decode(text))
    }
}
