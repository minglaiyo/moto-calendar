package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Holidays

/**
 * 用户导入的节假日数据包本地存储：SharedPreferences 按年份各存一条原始 JSON。
 * 读取时重新解析校验，坏数据忽略；应用后通过 [Holidays] 全局生效，
 * 主界面、节日页、小部件读同一份缓存。
 */
object HolidayPackStore {

    private const val PREFS_NAME = "holiday_packs"
    private const val KEY_PREFIX = "pack_"

    fun loadAll(context: Context): List<HolidayPack> {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.all.values
            .mapNotNull { raw -> (raw as? String)?.let(HolidayPack::parse) }
            .distinctBy { it.year }
            .sortedBy { it.year }
    }

    /** 保存一份已校验的数据包并立即应用；落盘失败返回 false。 */
    fun save(context: Context, rawText: String, pack: HolidayPack): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.edit()
            .putString(KEY_PREFIX + pack.year, rawText)
            .commit()
        if (saved) apply(context)
        return saved
    }

    /** 清除全部已导入数据包，恢复仅内置数据。 */
    fun clear(context: Context) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        apply(context)
    }

    /** 从本地存储重读全部数据包并应用到 [Holidays]。 */
    fun apply(context: Context) {
        Holidays.setCustomPacks(loadAll(context))
    }
}
