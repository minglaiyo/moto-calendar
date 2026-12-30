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
            flag(s.eventRemindersEnabled),
        ).joinToString("|")
        return buildString {
            appendLine(HEADER)
            appendLine(settingsLine)
            appendLine("special-days")
            append(SpecialDays.encode(specialDays))
            appendLine()
        }
    }

    /**
     * 严格解析：任一字段/行非法或文件截断都返回 null，不用默认值兜底，
     * 避免坏文件悄悄覆盖现有设置与特殊日。
     * settings 行兼容旧 11 段（无 eventRemindersEnabled，按默认 true）
     * 与新 12 段；枚举须为合法名、flag 只认 0/1、
     * defaultReminderMinutes 为 -1 或 0..30 天（允许自定义分钟）、提前天数 0..30、
     * 提醒时刻 0..1439；special-days 每行走 [SpecialDays.decodeStrict]。
     * encode 恒以换行结尾且 special-days 段至少一行（空表为空行），
     * 缺了视为截断拒绝。
     */
    fun decode(text: String): Content? {
        if (!text.endsWith("\n")) return null
        // 按 \n 切分保留末尾空段：encode 恒为
        // 头/settings/标记/(特殊日行或空行)/末尾换行，至少 5 段；
        // 只剩到标记（4 段）是截断，不能当空表解。
        val lines = text.removePrefix("\uFEFF")
            .split("\n")
            .map { it.removeSuffix("\r") }
        if (lines.size < 5 || lines.last().isNotEmpty()) return null
        if (lines[0].trim() != HEADER) return null
        if (lines[2].trim() != "special-days") return null
        val parts = lines[1].split("|")
        if (parts.size !in 11..12 || parts[0] != "settings") return null
        fun flag(index: Int): Boolean? = when (parts[index]) {
            "1" -> true
            "0" -> false
            else -> null
        }
        fun strictInt(index: Int): Int? =
            if (Regex("-?\\d+").matches(parts[index])) parts[index].toIntOrNull() else null
        val settings = AppSettings(
            nightMode = NightMode.entries.firstOrNull { it.name == parts[1] }
                ?: return null,
            showLunar = flag(2) ?: return null,
            showAlmanac = flag(3) ?: return null,
            showFestival = flag(4) ?: return null,
            showWeekNumber = flag(5) ?: return null,
            firstDayOfWeek = DayOfWeek.entries.firstOrNull { it.name == parts[6] }
                ?: return null,
            defaultReminderMinutes = strictInt(7)
                ?.takeIf { it == -1 || it in 0..(60 * 24 * 30) }
                ?: return null,
            specialRemindDaysBefore = strictInt(8)?.takeIf { it in 0..30 }
                ?: return null,
            specialRemindMinuteOfDay = strictInt(9)?.takeIf { it in 0..1439 }
                ?: return null,
            reminderVibrate = flag(10) ?: return null,
            eventRemindersEnabled = if (parts.size == 12) {
                flag(11) ?: return null
            } else {
                true
            },
        )
        val daysText = lines.drop(3).joinToString("\n")
        val specialDays = SpecialDays.decodeStrict(daysText) ?: return null
        return Content(settings, specialDays)
    }
}
