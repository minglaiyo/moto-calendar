package io.github.minglaiyo.calendar.domain

import java.time.DayOfWeek

/** 夜间模式：跟随系统 / 浅色 / 深色。 */
enum class NightMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

/**
 * 应用设置（阶段 5）。默认值与前四阶段的既有观感一致：
 * 主题色走 MD 动态取色、跟随系统夜间、农历/黄历/节日/周数全开、周日起始、
 * 新建事件提前 15 分钟提醒（与 EventDraft 旧默认一致）。
 */
data class AppSettings(
    val nightMode: NightMode = NightMode.SYSTEM,
    /** 月格农历小字。 */
    val showLunar: Boolean = true,
    /** 黄历入口（点选中日/农历行进入）。 */
    val showAlmanac: Boolean = true,
    /** 节日/节气小字与议程节日卡、休·班角标。 */
    val showFestival: Boolean = true,
    /** 月视图左侧周数。 */
    val showWeekNumber: Boolean = true,
    /** 周起始日（月/年视图与小部件统一）。 */
    val firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY,
    /** 新建事件默认提醒提前分钟；-1 = 不提醒。 */
    val defaultReminderMinutes: Int = 15,
    /** 新建生日/纪念/倒计时默认提前天数。 */
    val specialRemindDaysBefore: Int = 0,
    /** 新建生日/纪念/倒计时默认提醒时刻（分钟，540=09:00）。 */
    val specialRemindMinuteOfDay: Int = 9 * 60,
    /** 生日/纪念/倒计时/独立提醒通知是否振动。 */
    val reminderVibrate: Boolean = true,
    /** 系统日程提醒是否由本应用发通知（关掉可避免与其他日历应用重复提醒）。 */
    val eventRemindersEnabled: Boolean = true,
    /** 自定义提醒音（content URI 字符串）；null = 系统默认通知音。 */
    val reminderSoundUri: String? = null,
    /** 提醒音循环播放直到查看通知（Notification.FLAG_INSIST）。 */
    val reminderSoundLoop: Boolean = false,
) {
    fun sanitized(): AppSettings = copy(
        // 自定义分钟允许任意 0..30 天的值；-1 保留为「不提醒」。
        defaultReminderMinutes = when {
            defaultReminderMinutes == -1 -> -1
            else -> defaultReminderMinutes.coerceIn(0, 60 * 24 * 30)
        },
        reminderSoundUri = reminderSoundUri?.takeIf { it.isNotBlank() },
        specialRemindDaysBefore = specialRemindDaysBefore.coerceIn(0, 30),
        specialRemindMinuteOfDay = specialRemindMinuteOfDay.coerceIn(0, 24 * 60 - 1),
    )

    companion object {
        /** 设置页可选的默认提醒（分钟），-1 = 不提醒。 */
        val REMINDER_OPTIONS: List<Int> = listOf(-1, 0, 5, 10, 15, 30, 60, 120, 60 * 24)
        val FIRST_DAY_OPTIONS: List<DayOfWeek> = listOf(
            DayOfWeek.SUNDAY,
            DayOfWeek.MONDAY,
            DayOfWeek.SATURDAY,
        )
        val SPECIAL_DAYS_OPTIONS: List<Int> = listOf(0, 1, 3, 7)
    }
}

fun firstDayLabel(day: DayOfWeek): String = when (day) {
    DayOfWeek.SUNDAY -> "周日"
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.SATURDAY -> "周六"
    else -> "周${CalendarDates.weekdayName(day)}"
}
