package io.github.minglaiyo.calendar.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.MainActivity
import io.github.minglaiyo.calendar.R
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 生日/纪念日/倒计时/独立提醒的提醒：AlarmManager 逐条排下一次触发，
 * 触发后发通知并续排下一次；开机与应用启动时全量重排。
 * 通知带「稍后 10 分钟」action：点后取消本条通知，
 * 10 分钟后再发同一条（可反复稍后）。
 * 有精确闹钟权限走 exact，否则退化为 inexact（可能延迟几分钟）。
 *
 * 补发：每条的已排触发时间与最近已送达的触发时间存 SharedPreferences
 * （trigger_<id> / delivered_<id>）。全量重排时若已排时间已过、未送达
 * 且在 7 天窗口内，先补发通知再排下一次（一次性条目补发后停排），
 * 避免 inexact 闹钟延迟期间打开应用把本次提醒覆盖掉、关机错过不补。
 * 补发/正常触发成功后立刻把 delivered 写为该触发时间（commit），
 * 且排下一次闹钟用同一 PendingIntent 覆盖待发的延迟闹钟，
 * 因此同一触发时间不会重复补发、延迟闹钟也不会再响一遍。
 */
object SpecialDayReminder {

    private const val CHANNEL_ID = "special_days"
    // 振动与不振动分两个渠道：渠道的振动属性创建后应用改不了，
    // 靠切渠道实现设置开关（系统通知设置里仍可逐渠道改，以系统为准）。
    private const val CHANNEL_ID_VIBRATE = "special_days_vibrate"
    private const val EXTRA_ID = "special_day_id"

    /** 通知「稍后 10 分钟」按钮点击（Receiver 收到后排 snooze 闹钟）。 */
    internal const val ACTION_SNOOZE =
        "io.github.minglaiyo.calendar.action.SNOOZE_SPECIAL_DAY"

    /** snooze 闹钟到点（Receiver 收到后重发同一条通知）。 */
    internal const val ACTION_SNOOZE_FIRE =
        "io.github.minglaiyo.calendar.action.SNOOZE_FIRE_SPECIAL_DAY"

    private const val SNOOZE_MINUTES = 10L

    /** 补发状态存储：trigger_<id>=已排触发 millis，delivered_<id>=最近送达的触发 millis。 */
    private const val STATE_PREFS = "special_day_reminder_state"

    /** 错过多久还补发：超过 7 天的陈年触发不再补，防关机/停用很久后打开刷屏。 */
    private const val CATCH_UP_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

    /**
     * 排程/补发/触发处理共用一把锁：闹钟触发与全量重排可能并发
     * （如 inexact 延迟送达的同时用户打开应用），串行化后
     * 「查 delivered → 发通知 → 写 delivered → 覆盖闹钟」不可交错，
     * 同一触发时间只发一次。synchronized 可重入，嵌套调用安全。
     */
    private val stateLock = Any()

    // snooze 闹钟与通知按钮的 requestCode 基数，与主闹钟（id 本身）错开，
    // 同一条目的三路 PendingIntent 互不覆盖；action 本身也参与区分。
    private const val SNOOZE_REQUEST_CODE_BASE = 1_000_000_000
    private const val SNOOZE_FIRE_REQUEST_CODE_BASE = 1_100_000_000

    /**
     * 全量重排：逐条先补发错过未送达的（见类注释）再排下一次，
     * 并清掉已不在列表里的条目的补发状态（防 id 复用误补发）。
     * 删除条目的闹钟本身靠 cancel()/同 requestCode 覆盖处理。
     */
    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        val days = SpecialDayRepository(appContext).load()
        pruneState(appContext, days.map { it.id }.toSet())
        for (day in days) scheduleInternal(appContext, day, catchUp = true)
    }

    /**
     * 单条排程（新建/编辑/导入保存时调用）：只排下一次并记录已排时间，
     * 不补发——用户刚改过这条，旧触发时间已不代表当前配置；
     * 新建一条触发时间已过的也不立刻弹通知。
     */
    fun schedule(context: Context, day: SpecialDay) {
        scheduleInternal(context.applicationContext, day, catchUp = false)
    }

    /**
     * 排下一次触发并维护补发状态。[catchUp] 为真（全量重排）时，
     * 已排时间已过、未送达且在窗口内先补发；补发没发出去
     * （如无通知权限）则保留旧已排时间，下次全量重排再重试，
     * 但闹钟照常排下一次/取消，覆盖待发的延迟闹钟防重复响。
     * [pendingCatchUpTrigger] 是调用方（闹钟触发失败）要求保留的
     * 待补发触发时间，非 0 时同上保留。
     */
    private fun scheduleInternal(
        appContext: Context,
        day: SpecialDay,
        catchUp: Boolean,
        pendingCatchUpTrigger: Long = 0L,
    ) {
        synchronized(stateLock) {
            val alarmManager =
                appContext.getSystemService(AlarmManager::class.java) ?: return
            val prefs = statePrefs(appContext)
            val now = System.currentTimeMillis()
            var pendingTrigger = pendingCatchUpTrigger
            if (catchUp && pendingTrigger <= 0L) {
                val scheduledTrigger = prefs.getLong(triggerKey(day.id), 0L)
                val delivered = prefs.getLong(deliveredKey(day.id), 0L)
                if (scheduledTrigger in 1..now && delivered < scheduledTrigger) {
                    if (now - scheduledTrigger <= CATCH_UP_WINDOW_MILLIS) {
                        if (notify(appContext, day, catchUpTriggerMillis = scheduledTrigger)) {
                            // 送达立刻落盘（commit）：进程随即被杀也不重复补发。
                            putLongIfChanged(prefs, deliveredKey(day.id), scheduledTrigger)
                        } else {
                            pendingTrigger = scheduledTrigger
                        }
                    }
                    // 超过窗口的错过触发不再补发，下面排下一次时
                    // 已排时间会被覆盖（一次性则清除），不会每次打开都重试。
                }
            }
            val pendingIntent = pendingIntent(appContext, day.id)
            val triggerAt = SpecialDays.nextReminderAt(
                day,
                LocalDateTime.now(),
                LunarCalendar::lunarToSolar,
            )
            if (triggerAt == null) {
                // 一次性条目已过：补发已在上面完成（或待重试），停排。
                alarmManager.cancel(pendingIntent)
                if (pendingTrigger > 0L) {
                    putLongIfChanged(prefs, triggerKey(day.id), pendingTrigger)
                } else {
                    removeIfPresent(prefs, triggerKey(day.id))
                }
                return
            }
            val triggerMillis = triggerAt.atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            setAlarm(alarmManager, triggerMillis, pendingIntent)
            // 记录已排时间供下次重排判断补发；待补发未送达时保留旧值重试，
            // 闹钟本身已是下一次（同 PendingIntent 覆盖延迟中的旧闹钟）。
            putLongIfChanged(
                prefs,
                triggerKey(day.id),
                if (pendingTrigger > 0L) pendingTrigger else triggerMillis,
            )
        }
    }

    /**
     * 主闹钟触发：发通知、记录送达、续排下一次，整段在锁内与
     * 全量重排串行，避免延迟送达与打开应用补发各发一遍。
     * 通知没发出去（无通知权限）时保留本次触发时间待补发重试。
     */
    internal fun handleAlarmFired(context: Context, day: SpecialDay) {
        val appContext = context.applicationContext
        synchronized(stateLock) {
            val prefs = statePrefs(appContext)
            val now = System.currentTimeMillis()
            val scheduledTrigger = prefs.getLong(triggerKey(day.id), 0L)
            // 本次送达对应的触发时间：已排时间在过去就以它为准；
            // 缺失（旧版本排的闹钟）或在未来（改过系统时间等）时以现在计，
            // 续排的下一次触发晚于它，错过时仍能正常补发。
            val firedTrigger = if (scheduledTrigger in 1..now) scheduledTrigger else now
            if (notify(appContext, day)) {
                putLongIfChanged(prefs, deliveredKey(day.id), firedTrigger)
                scheduleInternal(appContext, day, catchUp = false)
            } else {
                scheduleInternal(
                    appContext,
                    day,
                    catchUp = false,
                    pendingCatchUpTrigger = firedTrigger,
                )
            }
        }
    }

    private fun statePrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)

    private fun triggerKey(id: Long): String = "trigger_$id"

    private fun deliveredKey(id: Long): String = "delivered_$id"

    /** 值变化才写并 commit：状态要扛进程被杀，重排常态无变化不落盘。 */
    private fun putLongIfChanged(prefs: SharedPreferences, key: String, value: Long) {
        if (prefs.getLong(key, 0L) == value) return
        prefs.edit().putLong(key, value).commit()
    }

    private fun removeIfPresent(prefs: SharedPreferences, key: String) {
        if (!prefs.contains(key)) return
        prefs.edit().remove(key).commit()
    }

    /** 清掉已不在当前列表里的条目的补发状态。 */
    private fun pruneState(appContext: Context, liveIds: Set<Long>) {
        synchronized(stateLock) {
            val prefs = statePrefs(appContext)
            val staleKeys = prefs.all.keys.filter { key ->
                val id = key.removePrefix("trigger_")
                    .removePrefix("delivered_")
                    .toLongOrNull()
                id == null || id !in liveIds
            }
            if (staleKeys.isEmpty()) return
            val editor = prefs.edit()
            staleKeys.forEach { editor.remove(it) }
            editor.commit()
        }
    }

    /**
     * 排闹钟：有精确闹钟权限走 exact，否则退化为 inexact（可能延迟几分钟）。
     * 权限在检查与排程之间被撤销时 exact 会抛 SecurityException，同样退 inexact。
     */
    internal fun setAlarm(
        alarmManager: AlarmManager,
        triggerMillis: Long,
        pendingIntent: PendingIntent,
    ) {
        if (alarmManager.canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerMillis,
                    pendingIntent,
                )
                return
            } catch (_: SecurityException) {
                // 落到下面的 inexact 兜底。
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerMillis,
            pendingIntent,
        )
    }

    fun cancel(context: Context, id: Long) {
        val appContext = context.applicationContext
        synchronized(stateLock) {
            val alarmManager =
                appContext.getSystemService(AlarmManager::class.java) ?: return
            alarmManager.cancel(pendingIntent(appContext, id))
            // 删除条目时待发的稍后提醒一并取消，通知也撤掉。
            alarmManager.cancel(snoozeFirePendingIntent(appContext, id))
            NotificationManagerCompat.from(appContext).cancel(id.toInt())
            // 补发状态一并清掉：删除/恢复备份覆盖后 id 复用时不误补发旧触发。
            val prefs = statePrefs(appContext)
            if (prefs.contains(triggerKey(id)) || prefs.contains(deliveredKey(id))) {
                prefs.edit()
                    .remove(triggerKey(id))
                    .remove(deliveredKey(id))
                    .commit()
            }
        }
    }

    /**
     * 批量取消一批条目的闹钟（含待发的稍后提醒与已发通知）。
     * 恢复备份前先对旧列表调用，再 replaceAll + rescheduleAll，
     * 避免已不在新列表里的旧条目闹钟残留误报。
     */
    fun cancelAll(context: Context, days: List<SpecialDay>) {
        for (day in days) cancel(context, day.id)
    }

    /** 排 10 分钟后重发同一条通知的一次性闹钟（稍后提醒）。 */
    internal fun scheduleSnooze(context: Context, id: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val triggerMillis = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        setAlarm(alarmManager, triggerMillis, snoozeFirePendingIntent(appContext, id))
    }

    /** 撤掉某条已发出的通知（点「稍后 10 分钟」时先撤，10 分钟后再发）。 */
    internal fun cancelNotification(context: Context, id: Long) {
        NotificationManagerCompat.from(context.applicationContext)
            .cancel(id.toInt())
    }

    private fun snoozePendingIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, SpecialDayReceiver::class.java)
            .setAction(ACTION_SNOOZE)
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context,
            SNOOZE_REQUEST_CODE_BASE + id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun snoozeFirePendingIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, SpecialDayReceiver::class.java)
            .setAction(ACTION_SNOOZE_FIRE)
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context,
            SNOOZE_FIRE_REQUEST_CODE_BASE + id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun pendingIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, SpecialDayReceiver::class.java)
            .putExtra(EXTRA_ID, id)
        // requestCode 用 id 本身：同条目重排覆盖旧闹钟，删除时可精确取消。
        return PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    internal fun extraId(intent: Intent): Long = intent.getLongExtra(EXTRA_ID, -1L)

    /**
     * 发一条特殊日通知；无通知权限/发不出去返回 false，
     * 调用方据此不记送达、留待补发重试。
     * [catchUpTriggerMillis] 非 0 表示补发错过的触发：文案按那次
     * 发生的日期算（触发日 + 提前天数），迟到几天也不误报
     * 「还有 362 天」指下一次发生。
     */
    internal fun notify(
        context: Context,
        day: SpecialDay,
        catchUpTriggerMillis: Long = 0L,
    ): Boolean {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = appContext.getSystemService(NotificationManager::class.java)
            ?: return false
        val settings = SettingsStore.current(appContext)
        val vibrate = settings.reminderVibrate
        val channelId = if (vibrate) CHANNEL_ID_VIBRATE else CHANNEL_ID
        ReminderSound.ensureChannel(
            appContext,
            manager,
            channelId,
            if (vibrate) "生日纪念与提醒（振动）" else "生日纪念与提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
            vibrate,
            settings,
        )
        val today = LocalDate.now()
        // 补发时以原触发对应的发生日为参照找那次发生，其余以今天为准。
        val referenceDate = if (catchUpTriggerMillis > 0L) {
            val daysBefore = if (day.isReminder) 0 else day.remindDaysBefore
            Instant.ofEpochMilli(catchUpTriggerMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .plusDays(daysBefore.toLong())
        } else {
            today
        }
        val occurrence =
            SpecialDays.nextOccurrence(day, referenceDate, LunarCalendar::lunarToSolar)
        val title = when {
            day.isReminder -> {
                val time = "%02d:%02d".format(
                    day.remindMinuteOfDay / 60,
                    day.remindMinuteOfDay % 60,
                )
                if (occurrence != null && occurrence.date == today) {
                    "${day.name} · $time"
                } else {
                    // 稍后提醒跨过午夜等场景：目标日已过也照常把名称发出来。
                    day.name
                }
            }
            day.isCountdown -> {
                val left = SpecialDays.countdownDaysLeft(day, today)
                when {
                    left == null -> day.name
                    left == 0L -> "${day.name} · 就是今天"
                    left > 0 -> "${day.name} · 还剩 $left 天"
                    else -> day.name
                }
            }
            occurrence != null && occurrence.date == today -> {
                val years = SpecialDays.yearsLabel(occurrence)
                if (years.isEmpty()) {
                    "${day.name} · ${SpecialDays.kindLabel(day.kind)}"
                } else {
                    "${day.name} · $years"
                }
            }
            occurrence != null && occurrence.date.isBefore(today) -> {
                // 补发迟到、发生日已过：只报名称与周年/年龄，不报距下一次的天数。
                val years = SpecialDays.yearsLabel(occurrence)
                if (years.isEmpty()) {
                    "${day.name} · ${SpecialDays.kindLabel(day.kind)}"
                } else {
                    "${day.name} · $years"
                }
            }
            occurrence != null -> {
                val daysLeft = java.time.temporal.ChronoUnit.DAYS
                    .between(today, occurrence.date)
                val years = SpecialDays.yearsLabel(occurrence)
                val suffix = if (years.isEmpty()) "" else "（$years）"
                "${day.name}$suffix · 还有 $daysLeft 天"
            }
            else -> day.name
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            day.id.toInt(),
            Intent(appContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(
                day.note.ifBlank { SpecialDays.kindLabel(day.kind) },
            )
            .setAutoCancel(true)
            .apply {
                if (vibrate) setVibrate(longArrayOf(0, 250, 150, 250))
                ReminderSound.decorate(this, settings)
            }
            .setContentIntent(contentIntent)
            .addAction(
                R.drawable.ic_notification,
                "稍后 10 分钟",
                snoozePendingIntent(appContext, day.id),
            )
            .build()
            .also { ReminderSound.applyLoop(it, settings) }
        return try {
            NotificationManagerCompat.from(appContext)
                .notify(day.id.toInt(), notification)
            true
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * 闹钟触发：发通知并续排下一次（独立提醒触发后无下一次，自动停排）。
 * 通知「稍后 10 分钟」按钮：撤通知并排 10 分钟后重发；
 * snooze 闹钟到点：只重发同一条通知，不动主闹钟的续排。
 */
class SpecialDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = SpecialDayReminder.extraId(intent)
        if (id < 0) return
        when (intent.action) {
            SpecialDayReminder.ACTION_SNOOZE -> {
                SpecialDayReminder.cancelNotification(context, id)
                SpecialDayReminder.scheduleSnooze(context, id)
            }
            SpecialDayReminder.ACTION_SNOOZE_FIRE -> {
                val day = SpecialDayRepository(context).load()
                    .firstOrNull { it.id == id } ?: return
                SpecialDayReminder.notify(context, day)
            }
            else -> {
                val day = SpecialDayRepository(context).load()
                    .firstOrNull { it.id == id } ?: return
                // 发通知+记送达+续排整段串行，防与全量重排补发重复。
                SpecialDayReminder.handleAlarmFired(context, day)
            }
        }
    }
}

/**
 * 系统状态变化后重排全部特殊日闹钟并刷新小部件：
 * 开机（闹钟全丢）、改系统时间、改时区（触发时刻的墙钟含义变了）、
 * 应用更新（闹钟可能被清）、精确闹钟权限变化（exact/inexact 档位变了）。
 * 这些广播只能 exported=true 接收，见 Manifest。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> {
                // 后台广播里不崩：重排/刷新失败等下次打开应用再补。
                runCatching { SpecialDayReminder.rescheduleAll(context) }
                runCatching { WidgetUpdater.refreshAll(context) }
            }
        }
    }
}
