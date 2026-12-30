package io.github.minglaiyo.calendar

import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Backup
import io.github.minglaiyo.calendar.domain.NightMode
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialKind
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    @Test
    fun roundTripSettingsAndSpecialDays() {
        val settings = AppSettings(
            nightMode = NightMode.DARK,
            showLunar = false,
            firstDayOfWeek = DayOfWeek.MONDAY,
            defaultReminderMinutes = 30,
            reminderVibrate = false,
        )
        val days = listOf(
            SpecialDay(
                id = 7,
                kind = SpecialKind.BIRTHDAY,
                name = "妈妈|生日",
                basis = SpecialBasis.BOTH,
                year = 1970,
                month = 5,
                day = 6,
                lunarMonth = 4,
                lunarDay = 2,
                lunarLeap = false,
                lunarYear = 1970,
                note = "买花",
            ),
        )
        val decoded = Backup.decode(Backup.encode(settings, days))
        assertEquals(settings, decoded?.settings)
        assertEquals(days, decoded?.specialDays)
    }

    @Test
    fun rejectsForeignOrTruncatedFile() {
        assertNull(Backup.decode("BEGIN:VCALENDAR"))
        assertNull(Backup.decode(Backup.HEADER))
        assertNull(Backup.decode(""))
    }

    private fun sampleDay(id: Long = 7) = SpecialDay(
        id = id,
        kind = SpecialKind.BIRTHDAY,
        name = "妈妈",
        basis = SpecialBasis.BOTH,
        year = 1970,
        month = 5,
        day = 6,
        lunarMonth = 4,
        lunarDay = 2,
        lunarLeap = false,
        lunarYear = 1970,
    )

    @Test
    fun roundTripEventRemindersFlagAndEmptyDays() {
        val settings = AppSettings(eventRemindersEnabled = false)
        val text = Backup.encode(settings, emptyList())
        // settings 行 12 段，末段是 eventRemindersEnabled flag。
        val settingsParts = text.lines()[1].split("|")
        assertEquals(12, settingsParts.size)
        assertEquals("0", settingsParts[11])
        val decoded = Backup.decode(text)
        assertEquals(settings, decoded?.settings)
        assertEquals(emptyList<SpecialDay>(), decoded?.specialDays)
    }

    @Test
    fun decodeOldElevenSegmentSettingsDefaultsEventRemindersOn() {
        val settings = AppSettings(
            nightMode = NightMode.DARK,
            reminderVibrate = false,
            eventRemindersEnabled = false,
        )
        val lines = Backup.encode(settings, listOf(sampleDay())).lines().toMutableList()
        // 去掉末段模拟旧版备份：eventRemindersEnabled 按默认 true，其余不变。
        lines[1] = lines[1].split("|").dropLast(1).joinToString("|")
        val decoded = Backup.decode(lines.joinToString("\n"))
        assertEquals(settings.copy(eventRemindersEnabled = true), decoded?.settings)
        assertEquals(listOf(sampleDay()), decoded?.specialDays)
    }

    /** 把 encode 结果的 settings 行第 [index] 段换成 [value]。 */
    private fun withSettingsField(index: Int, value: String): String {
        val lines = Backup.encode(AppSettings(), listOf(sampleDay()))
            .lines()
            .toMutableList()
        val parts = lines[1].split("|").toMutableList()
        parts[index] = value
        lines[1] = parts.joinToString("|")
        return lines.joinToString("\n")
    }

    @Test
    fun decodeRejectsAnyIllegalSettingsField() {
        // 枚举非法。
        assertNull(Backup.decode(withSettingsField(1, "MIDNIGHT")))
        assertNull(Backup.decode(withSettingsField(6, "FUNDAY")))
        // flag 只认 0/1。
        assertNull(Backup.decode(withSettingsField(2, "2")))
        assertNull(Backup.decode(withSettingsField(10, "yes")))
        assertNull(Backup.decode(withSettingsField(11, "")))
        // 数值：自定义分钟允许 0..30 天，越界/非整数一律拒，不回退默认值。
        assertNotNull(Backup.decode(withSettingsField(7, "7")))
        assertNotNull(Backup.decode(withSettingsField(7, "9999")))
        assertNull(Backup.decode(withSettingsField(7, "99999")))
        assertNull(Backup.decode(withSettingsField(7, "-2")))
        assertNull(Backup.decode(withSettingsField(7, "abc")))
        assertNull(Backup.decode(withSettingsField(8, "31")))
        assertNull(Backup.decode(withSettingsField(8, "-1")))
        assertNull(Backup.decode(withSettingsField(9, "1440")))
        assertNull(Backup.decode(withSettingsField(9, "-1")))
        // 段数不对（10 段/13 段）。
        val lines = Backup.encode(AppSettings(), listOf(sampleDay()))
            .lines()
            .toMutableList()
        val tenSegments = lines.toMutableList()
        tenSegments[1] = lines[1].split("|").dropLast(2).joinToString("|")
        assertNull(Backup.decode(tenSegments.joinToString("\n")))
        val thirteenSegments = lines.toMutableList()
        thirteenSegments[1] = lines[1] + "|1"
        assertNull(Backup.decode(thirteenSegments.joinToString("\n")))
    }

    @Test
    fun decodeRejectsBadSpecialDayRowsAndTruncation() {
        val text = Backup.encode(AppSettings(), listOf(sampleDay(), sampleDay(id = 8)))
        // 特殊日任一行越界（月=13）整表拒。
        assertNull(Backup.decode(text.replace("|1970|5|6|", "|1970|13|6|")))
        // id 重复整表拒。
        val duplicate = Backup.encode(
            AppSettings(),
            listOf(sampleDay(), sampleDay()),
        )
        assertNull(Backup.decode(duplicate))
        // 行间空行拒。
        val lines = text.lines().toMutableList()
        lines.add(4, "")
        assertNull(Backup.decode(lines.joinToString("\n")))
        // 截断：砍尾、去末尾换行、只剩到 special-days 标记都拒。
        assertNull(Backup.decode(text.dropLast(5)))
        assertNull(Backup.decode(text.removeSuffix("\n")))
        assertNull(
            Backup.decode(
                text.lines().take(3).joinToString("\n") + "\n",
            ),
        )
        // 完好文本仍可解（防上面的 replace 误伤正常路径）。
        assertTrue(Backup.decode(text) != null)
    }
}
