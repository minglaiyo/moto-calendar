package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.lunar.LunarCalendar

/**
 * 生日/纪念日/倒计时的本地存储（SharedPreferences + 纯字符串序列化）。
 * 不进系统 CalendarProvider，与原版自有 Provider 的定位一致：
 * 系统日历里不出现，月视图标记与通知由本应用自己负责。
 */
class SpecialDayRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<SpecialDay> {
        val raw = prefs.getString(KEY_DAYS, "") ?: ""
        // decode 已把旧版误存的 EXTENDED 农历年归一化为公历等值年；
        // 检出旧值时把归一化结果写回，一次性完成落盘迁移，
        // 之后读取不再触发写。正常年份的文本不重写。
        val days = SpecialDays.decode(raw)
        if (SpecialDays.needsLunarYearMigration(raw)) save(days)
        return days
    }

    fun save(days: List<SpecialDay>) {
        prefs.edit().putString(KEY_DAYS, SpecialDays.encode(days)).apply()
    }

    /** 新增（id=0 时分配新 id）或更新，返回落盘后的条目（含分配的 id）。 */
    fun upsert(day: SpecialDay): SpecialDay {
        val days = load().toMutableList()
        // 入库前归一化农历年，返回的落盘条目与存储口径一致（公历等值年）。
        val normalized = day.copy(
            lunarYear = day.lunarYear
                ?.let { LunarCalendar.normalizeStoredLunarYear(it) },
        )
        val stored = if (normalized.id == 0L) {
            normalized.copy(id = (days.maxOfOrNull { it.id } ?: 0L) + 1L)
        } else {
            normalized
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
