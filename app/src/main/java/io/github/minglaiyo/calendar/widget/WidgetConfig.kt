package io.github.minglaiyo.calendar.widget

import android.content.Context
import androidx.core.content.edit
import io.github.minglaiyo.calendar.data.CalendarEvent

/**
 * 每个桌面小部件实例独立的外观/数据配置（按 appWidgetId 存）。
 * 借鉴 Etar/GKUICalendar 的小部件配置思路：同一款小部件放多个实例时，
 * 可以一个只看工作日历、一个只看生日，颜色与透明度也互不影响。
 */
enum class WidgetStyle(val label: String) {
    /** 原版观感：纯文本行。 */
    CLASSIC("经典文本"),

    /** 参照 GKUICalendar：彩色圆角胶囊卡片。 */
    CARD("彩色卡片"),
}

data class WidgetConfig(
    /** true = 显示全部日历；false = 只显示 [calendarIds] 中的日历。 */
    val allCalendars: Boolean = true,
    val calendarIds: Set<Long> = emptySet(),
    /** 整体不透明度 20..100（%），桌面壁纸对比度不同时可自行调节。 */
    val alpha: Int = 100,
    val style: WidgetStyle = WidgetStyle.CARD,
    /** 是否用日程自身/日历的颜色给卡片染色。 */
    val colorful: Boolean = true,
    /** 重要日子小部件选定的特殊日 id；null = 自动取最近一条。 */
    val specialDayId: Long? = null,
) {
    fun accepts(event: CalendarEvent): Boolean =
        allCalendars || (event.calendarId != null && event.calendarId in calendarIds)
}

object WidgetConfigStore {

    private const val PREFS_NAME = "widget_config"

    private fun key(id: Int, field: String) = "w${id}_$field"

    fun load(context: Context, id: Int): WidgetConfig {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val default = WidgetConfig()
        if (id == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return default
        return WidgetConfig(
            allCalendars = prefs.getBoolean(key(id, "all_calendars"), default.allCalendars),
            calendarIds = prefs.getStringSet(key(id, "calendar_ids"), null)
                ?.mapNotNull { it.toLongOrNull() }
                ?.toSet()
                ?: emptySet(),
            alpha = prefs.getInt(key(id, "alpha"), default.alpha).coerceIn(20, 100),
            style = WidgetStyle.entries.firstOrNull {
                it.name == prefs.getString(key(id, "style"), null)
            } ?: default.style,
            colorful = prefs.getBoolean(key(id, "colorful"), default.colorful),
            specialDayId = prefs.getLong(key(id, "special_day_id"), -1L)
                .takeIf { it > 0 },
        )
    }

    fun save(context: Context, id: Int, config: WidgetConfig) {
        if (id == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(key(id, "all_calendars"), config.allCalendars)
                putStringSet(
                    key(id, "calendar_ids"),
                    config.calendarIds.map { it.toString() }.toSet(),
                )
                putInt(key(id, "alpha"), config.alpha.coerceIn(20, 100))
                putString(key(id, "style"), config.style.name)
                putBoolean(key(id, "colorful"), config.colorful)
                if (config.specialDayId != null) {
                    putLong(key(id, "special_day_id"), config.specialDayId)
                } else {
                    remove(key(id, "special_day_id"))
                }
            }
    }

    /** 小部件被移除时清掉对应配置，避免 id 复用后残留旧设置。 */
    fun remove(context: Context, id: Int) {
        if (id == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            for (field in listOf("all_calendars", "calendar_ids", "alpha", "style", "colorful", "special_day_id")) {
                remove(key(id, field))
            }
        }
    }
}
