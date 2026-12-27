package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays

/**
 * 生日/纪念日/倒计时的本地存储（SharedPreferences + 纯字符串序列化）。
 * 不进系统 CalendarProvider，与原版自有 Provider 的定位一致：
 * 系统日历里不出现，月视图标记与通知由本应用自己负责。
 */
class SpecialDayRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<SpecialDay> =
        SpecialDays.decode(prefs.getString(KEY_DAYS, "") ?: "")

    fun save(days: List<SpecialDay>) {
        prefs.edit().putString(KEY_DAYS, SpecialDays.encode(days)).apply()
    }

    /** 新增（id=0 时分配新 id）或更新，返回落盘后的条目（含分配的 id）。 */
    fun upsert(day: SpecialDay): SpecialDay {
        val days = load().toMutableList()
        val stored = if (day.id == 0L) {
            day.copy(id = (days.maxOfOrNull { it.id } ?: 0L) + 1L)
        } else {
            day
        }
        val index = days.indexOfFirst { it.id == stored.id }
        if (index >= 0) days[index] = stored else days += stored
        save(days)
        return stored
    }

    fun delete(id: Long): List<SpecialDay> {
        val days = load().filterNot { it.id == id }
        save(days)
        return days
    }

    private companion object {
        const val PREFS_NAME = "special_days"
        const val KEY_DAYS = "days_v1"
    }
}
