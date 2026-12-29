package io.github.minglaiyo.calendar.domain

import java.time.DayOfWeek

/**
 * 本地备份（原版备份恢复的本地版）：设置 + 生日/纪念/倒计时/独立提醒。
 * 系统事件走 ics 导出，不进此文件。纯文本格式、带版本头，
 * 解析失败返回 null，调用方不落盘，避免坏文件覆盖现有数据。
 */
object Backup {

    const val HEADER = "MOTO-CALENDAR-BACKUP 1"

    data class Content(val settings: AppSettings, val specialDays: List<SpecialDay>)

    fun encode(settings: AppSettings, specialDays: List<SpecialDay>): String {
        val s = settings.sanitized()
        fun flag(value: Boolean): String = if (value) "1" else "0"
        val settingsLine = listOf(
            "settings",
            s.nightMode.name,
            flag(s.showLunar),
            flag(s.showAlmanac),
            flag(s.showFestival),
            flag(s.showWeekNumber),
            s.firstDayOfWeek.name,
            s.defaultReminderMinutes.toString(),
            s.specialRemindDaysBefore.toString(),
            s.specialRemindMinuteOfDay.toString(),
            flag(s.reminderVibrate),
        ).joinToString("|")
        return buildString {
            appendLine(HEADER)
            appendLine(settingsLine)
            appendLine("special-days")
            append(SpecialDays.encode(specialDays))
            appendLine()
        }
    }

    fun decode(text: String): Content? {
        val lines = text.lineSequence().toList()
        if (lines.firstOrNull()?.trim() != HEADER) return null
        val settingsLine = lines.getOrNull(1) ?: return null
        if (lines.getOrNull(2)?.trim() != "special-days") return null
        val parts = settingsLine.split("|")
        if (parts.size != 11 || parts[0] != "settings") return null
        val defaults = AppSettings()
        fun flag(index: Int, fallback: Boolean): Boolean = when (parts[index]) {
            "1" -> true
            "0" -> false
            else -> fallback
        }
        val settings = AppSettings(
            nightMode = NightMode.entries.firstOrNull { it.name == parts[1] }
                ?: defaults.nightMode,
            showLunar = flag(2, defaults.showLunar),
            showAlmanac = flag(3, defaults.showAlmanac),
            showFestival = flag(4, defaults.showFestival),
            showWeekNumber = flag(5, defaults.showWeekNumber),
            firstDayOfWeek = DayOfWeek.entries.firstOrNull { it.name == parts[6] }
                ?: defaults.firstDayOfWeek,
            defaultReminderMinutes = parts[7].toIntOrNull()
                ?: defaults.defaultReminderMinutes,
            specialRemindDaysBefore = parts[8].toIntOrNull()
                ?: defaults.specialRemindDaysBefore,
            specialRemindMinuteOfDay = parts[9].toIntOrNull()
                ?: defaults.specialRemindMinuteOfDay,
            reminderVibrate = flag(10, defaults.reminderVibrate),
        ).sanitized()
        val daysText = lines.drop(3).joinToString("\n")
        return Content(settings, SpecialDays.decode(daysText))
    }
}
