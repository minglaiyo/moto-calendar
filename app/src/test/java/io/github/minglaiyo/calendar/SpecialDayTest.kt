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
 * 生日/纪念/倒计时纯逻辑单测；农历换算注入假实现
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
        )
        assertEquals(days, SpecialDays.decode(SpecialDays.encode(days)))
        assertEquals(emptyList<SpecialDay>(), SpecialDays.decode(""))
        // 损坏行跳过，不拖垮整表。
        assertEquals(1, SpecialDays.decode("garbage\n" + SpecialDays.encode(days.take(1))).size)
    }
}
