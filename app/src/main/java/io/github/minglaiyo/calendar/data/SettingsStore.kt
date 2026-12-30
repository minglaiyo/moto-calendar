package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.NightMode
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置的进程内单例 + SharedPreferences 持久化。
 * 主题/主界面/小部件都读同一份 [state]，设置页改完立即全局生效，
 * 不用重启。冷启动由 MainActivity 先 [load] 再 setContent，避免主题闪一下。
 */
object SettingsStore {

    private const val PREFS_NAME = "app_settings"

    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): AppSettings {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaults = AppSettings()
        val settings = AppSettings(
            nightMode = NightMode.entries.firstOrNull {
                it.name == prefs.getString("night_mode", null)
            } ?: defaults.nightMode,
            showLunar = prefs.getBoolean("show_lunar", defaults.showLunar),
            showAlmanac = prefs.getBoolean("show_almanac", defaults.showAlmanac),
            showFestival = prefs.getBoolean("show_festival", defaults.showFestival),
            showWeekNumber = prefs.getBoolean("show_week_number", defaults.showWeekNumber),
            firstDayOfWeek = DayOfWeek.entries.firstOrNull {
                it.name == prefs.getString("first_day", null)
            } ?: defaults.firstDayOfWeek,
            defaultReminderMinutes = prefs.getInt(
                "default_reminder",
                defaults.defaultReminderMinutes,
            ),
            specialRemindDaysBefore = prefs.getInt(
                "special_days_before",
                defaults.specialRemindDaysBefore,
            ),
            specialRemindMinuteOfDay = prefs.getInt(
                "special_minute_of_day",
                defaults.specialRemindMinuteOfDay,
            ),
            reminderVibrate = prefs.getBoolean(
                "reminder_vibrate",
                defaults.reminderVibrate,
            ),
            eventRemindersEnabled = prefs.getBoolean(
                "event_reminders_enabled",
                defaults.eventRemindersEnabled,
            ),
            reminderSoundUri = prefs.getString("reminder_sound_uri", null),
            reminderSoundLoop = prefs.getBoolean(
                "reminder_sound_loop",
                defaults.reminderSoundLoop,
            ),
        ).sanitized()
        _state.value = settings
        loaded = true
        // 已导入的节假日数据包随设置一起加载，界面与小部件共享同一份缓存。
        HolidayPackStore.apply(context)
        return settings
    }

    /** 小部件等无 Activity 场景读设置：没加载过就先从磁盘读。 */
    fun current(context: Context): AppSettings =
        if (loaded) _state.value else load(context)

    fun update(context: Context, transform: (AppSettings) -> AppSettings) {
        if (!loaded) load(context)
        val next = transform(_state.value).sanitized()
        if (next == _state.value) return
        _state.value = next
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("night_mode", next.nightMode.name)
            .putBoolean("show_lunar", next.showLunar)
            .putBoolean("show_almanac", next.showAlmanac)
            .putBoolean("show_festival", next.showFestival)
            .putBoolean("show_week_number", next.showWeekNumber)
            .putString("first_day", next.firstDayOfWeek.name)
            .putInt("default_reminder", next.defaultReminderMinutes)
            .putInt("special_days_before", next.specialRemindDaysBefore)
            .putInt("special_minute_of_day", next.specialRemindMinuteOfDay)
            .putBoolean("reminder_vibrate", next.reminderVibrate)
            .putBoolean("event_reminders_enabled", next.eventRemindersEnabled)
            .putString("reminder_sound_uri", next.reminderSoundUri)
            .putBoolean("reminder_sound_loop", next.reminderSoundLoop)
            .apply()
    }
}
