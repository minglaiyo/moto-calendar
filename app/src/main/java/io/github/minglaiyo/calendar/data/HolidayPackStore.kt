package io.github.minglaiyo.calendar.data

import android.content.Context
import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Holidays

/**
 * 用户导入/联网同步的节假日数据包本地存储：SharedPreferences 按年份各存一条原始 JSON。
 * 手动导入与联网同步分键存放，互不覆盖：同步只写 synced 键，
 * 读取优先级 manual > synced > 内置（内置兜底在 [Holidays.mark]），
 * 手动导入的年份不会被自动同步悄悄盖掉；手动数据清除后，
 * 已同步的数据重新生效。读取时重新解析校验，坏数据忽略；
 * 应用后通过 [Holidays] 全局生效，主界面、节日页、小部件读同一份缓存。
 */
object HolidayPackStore {

    /** 数据包来源：决定存哪个键、读取时谁优先。 */
    enum class Source { MANUAL, SYNCED }

    private const val PREFS_NAME = "holiday_packs"
    private const val MANUAL_KEY_PREFIX = "manual_pack_"
    private const val SYNCED_KEY_PREFIX = "synced_pack_"

    // 分键前的旧键（手动与同步共用）：来源不明，按手动导入保护，
    // 宁可同步暂时盖不过它，也不让旧的手动数据被自动同步覆盖；
    // 用户「清除已导入」后旧键一并清掉，同步数据即重新生效。
    private const val LEGACY_KEY_PREFIX = "pack_"

    private fun keyPrefix(source: Source): String = when (source) {
        Source.MANUAL -> MANUAL_KEY_PREFIX
        Source.SYNCED -> SYNCED_KEY_PREFIX
    }

    /**
     * 全部年份的生效数据包（每一年一份）：同年 manual 优先于 synced，
     * 旧键按 manual 计、新手动键优先于旧键。按年份升序。
     */
    fun loadAll(context: Context): List<HolidayPack> {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val synced = mutableMapOf<Int, HolidayPack>()
        val manual = mutableMapOf<Int, HolidayPack>()
        // 先收旧键与 synced，再收新手动键，保证同年优先级不被遍历顺序左右。
        for ((key, raw) in prefs.all) {
            val text = raw as? String ?: continue
            when {
                key.startsWith(SYNCED_KEY_PREFIX) ->
                    HolidayPack.parse(text)?.let { synced[it.year] = it }
                key.startsWith(LEGACY_KEY_PREFIX) ->
                    HolidayPack.parse(text)?.let { manual[it.year] = it }
            }
        }
        for ((key, raw) in prefs.all) {
            if (!key.startsWith(MANUAL_KEY_PREFIX)) continue
            val text = raw as? String ?: continue
            HolidayPack.parse(text)?.let { manual[it.year] = it }
        }
        return (synced + manual).values.sortedBy { it.year }
    }

    /**
     * 保存一份已校验的数据包并立即应用；落盘失败返回 false。
     * 只写 [source] 对应的键：同步不碰手动数据，手动导入不碰同步数据
     * （手动保存时顺带删掉同年旧键，它已被新手动数据取代）。
     */
    fun save(
        context: Context,
        rawText: String,
        pack: HolidayPack,
        source: Source = Source.MANUAL,
    ): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(keyPrefix(source) + pack.year, rawText)
        if (source == Source.MANUAL) editor.remove(LEGACY_KEY_PREFIX + pack.year)
        val saved = editor.commit()
        if (saved) apply(context)
        return saved
    }

    /** 清除全部已导入/已同步数据包（含旧键），恢复仅内置数据。 */
    fun clear(context: Context) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        apply(context)
    }

    /** 从本地存储重读全部生效数据包并应用到 [Holidays]。 */
    fun apply(context: Context) {
        Holidays.setCustomPacks(loadAll(context))
    }
}
