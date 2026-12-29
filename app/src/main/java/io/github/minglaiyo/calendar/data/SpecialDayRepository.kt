package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.lunar.LunarCalendar

/**
 * 生日/纪念日/倒计时的本地存储（SharedPreferences + 纯字符串序列化）。
 * 不进系统 CalendarProvider，与原版自有 Provider 的定位一致：
 * 系统日历里不出现，月视图标记与通知由本应用自己负责。
 *
 * 全部读改写在进程级锁内串行：多个 Repository 实例（界面/提醒/小部件）
 * 并发 upsert/delete 时不会互相覆盖。存储里无法解析的坏行在 [save] 时
 * 原样写回保留，不因一次正常保存被抹掉（将来修好解析还能救回来）；
 * 只有 [replaceAll]（恢复备份）是整表替换，会清掉坏行。
 */
class SpecialDayRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<SpecialDay> = synchronized(LOCK) {
        val raw = prefs.getString(KEY_DAYS, "") ?: ""
        // decode 已把旧版误存的 EXTENDED 农历年归一化为公历等值年；
        // 检出旧值时把归一化结果写回，一次性完成落盘迁移，
        // 之后读取不再触发写。正常年份的文本不重写。
        val days = SpecialDays.decode(raw)
        if (SpecialDays.needsLunarYearMigration(raw)) saveLocked(days)
        days
    }

    fun save(days: List<SpecialDay>) {
        synchronized(LOCK) { saveLocked(days) }
    }

    /**
     * 整表替换（恢复备份用）：不保留旧存储里的坏行，同步落盘。
     * 返回 commit 是否成功，失败时调用方不要报恢复成功。
     */
    fun replaceAll(days: List<SpecialDay>): Boolean = synchronized(LOCK) {
        prefs.edit().putString(KEY_DAYS, SpecialDays.encode(days)).commit()
    }

    /** 新增（id=0 时分配新 id）或更新，返回落盘后的条目（含分配的 id）。 */
    fun upsert(day: SpecialDay): SpecialDay = synchronized(LOCK) {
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
        saveLocked(days)
        stored
    }

    fun delete(id: Long): List<SpecialDay> = synchronized(LOCK) {
        val days = load().filterNot { it.id == id }
        saveLocked(days)
        days
    }

    /** 调用方须已持有 [LOCK]。坏行原样拼回新文本末尾，不丢失。 */
    private fun saveLocked(days: List<SpecialDay>) {
        val badLines = badLines(prefs.getString(KEY_DAYS, "") ?: "")
        val encoded = SpecialDays.encode(days)
        val merged = (listOf(encoded).filter { it.isNotEmpty() } + badLines)
            .joinToString("\n")
        prefs.edit().putString(KEY_DAYS, merged).apply()
    }

    /** 无法解析成条目的非空行（逐行试解，解出条目的不算坏行）。 */
    private fun badLines(raw: String): List<String> =
        raw.lineSequence()
            .filter { it.isNotBlank() && SpecialDays.decode(it).isEmpty() }
            .toList()

    private companion object {
        const val PREFS_NAME = "special_days"
        const val KEY_DAYS = "days_v1"

        /** 进程级锁：不同实例指向同一份 prefs，必须共用一把。 */
        val LOCK = Any()
    }
}
