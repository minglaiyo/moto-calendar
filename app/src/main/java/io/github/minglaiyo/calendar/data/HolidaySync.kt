package io.github.minglaiyo.calendar.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Holidays
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * 法定节假日数据更新（双版本共用逻辑，差异只在 flavor）：
 * - 本地版（无网络权限）：数据临近过期时提醒导入新数据包，可关闭不再提醒。
 * - 联网版：从公开数据源 holiday-cn 拉取当年与次年 JSON 存本地覆盖内置，
 *   JobScheduler 每两个月自动更新一次，设置里也可手动刷新；
 *   只下载节假日 JSON，不上传任何数据；失败保留旧数据。
 * 用系统 JobScheduler 而非 WorkManager：零第三方依赖，离线本地构建不受影响，
 * 周期/持久化/联网约束/退避重试能力等价。
 */
object HolidaySync {

    private const val PREFS_NAME = "holiday_sync"
    private const val KEY_LAST_SYNC = "last_sync_millis"
    private const val KEY_EXPIRY_DISMISSED_YEAR = "expiry_dismissed_year"
    private const val JOB_ID = 7301
    private const val MAX_BYTES = 256 * 1024

    // 数据源：jsdelivr CDN 为主、GitHub raw 兜底（同一 holiday-cn 仓库）。
    private val SOURCES = listOf(
        "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/%d.json",
        "https://raw.githubusercontent.com/NateScarlet/holiday-cn/master/%d.json",
    )

    /** 当前数据覆盖到的最后一年（内置与已导入取大）。 */
    fun latestCoveredYear(context: Context): Int =
        maxOf(Holidays.supportedYears.last, HolidayPackStore.loadAll(context).maxOfOrNull { it.year } ?: 0)

    /**
     * 本地版过期提醒：覆盖最后一年下半年（7 月起）开始提醒导入新数据包，
     * 用户关闭后该覆盖年份内不再提醒；导入更新年份后到其下半年再提醒。
     */
    fun shouldWarnExpiry(context: Context, today: LocalDate = LocalDate.now()): Boolean {
        val latest = latestCoveredYear(context)
        if (today.isBefore(LocalDate.of(latest, 7, 1))) return false
        val dismissed = prefs(context).getInt(KEY_EXPIRY_DISMISSED_YEAR, 0)
        return dismissed < latest
    }

    fun dismissExpiryWarning(context: Context) {
        prefs(context).edit()
            .putInt(KEY_EXPIRY_DISMISSED_YEAR, latestCoveredYear(context))
            .apply()
    }

    /** 上次联网更新成功时间（毫秒），从未更新返回 0。 */
    fun lastSyncMillis(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC, 0L)

    /**
     * 拉取当年与次年数据并落盘（次年未公布时该年拉不到属正常，不算失败）。
     * 只写 synced 键，不覆盖手动导入：同年有手动数据时生效的仍是手动那份，
     * 同步数据先存着，手动清除后重新生效（仍算更新成功，不触发退避重试）。
     * 返回成功更新的年份列表；一年都没更新成功返回空列表，旧数据原样保留。
     * 须在后台线程调用。
     */
    fun syncNow(context: Context): List<Int> {
        val thisYear = LocalDate.now().year
        val updated = mutableListOf<Int>()
        for (year in thisYear..thisYear + 1) {
            val pack = fetchYear(year) ?: continue
            val saved = HolidayPackStore.save(
                context,
                pack.toJson(),
                pack,
                HolidayPackStore.Source.SYNCED,
            )
            if (saved) updated += year
        }
        if (updated.isNotEmpty()) {
            prefs(context).edit()
                .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                .apply()
        }
        return updated
    }

    private fun fetchYear(year: Int): HolidayPack? {
        for (template in SOURCES) {
            val text = try {
                download(template.format(year))
            } catch (_: IOException) {
                null
            } ?: continue
            val pack = HolidayPack.parseHolidayCn(text)
            if (pack != null && pack.year == year) return pack
        }
        return null
    }

    private fun download(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(MAX_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = input.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                if (total > MAX_BYTES) return null
                buffer.copyOf(total)
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    /** 联网版：登记每两个月一次的周期更新（已登记则不重复）。 */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(
            JOB_ID,
            ComponentName(context, HolidaySyncJobService::class.java),
        )
            .setPeriodic(TimeUnit.DAYS.toMillis(60))
            .setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(TimeUnit.HOURS.toMillis(6), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build()
        scheduler.schedule(job)
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/** 联网版周期更新任务（清单声明只在 online flavor，本地版无此组件）。 */
class HolidaySyncJobService : JobService() {

    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val appContext = applicationContext
        worker = Thread {
            val updated = try {
                HolidaySync.syncNow(appContext)
            } catch (_: Exception) {
                emptyList()
            }
            // 一年都没拉到才要求系统退避重试；次年未公布不算失败（syncNow 已区分）。
            jobFinished(params, updated.isEmpty())
        }.apply { start() }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        worker?.interrupt()
        return true
    }
}
