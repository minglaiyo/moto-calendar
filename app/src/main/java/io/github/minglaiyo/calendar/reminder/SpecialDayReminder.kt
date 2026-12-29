package io.github.minglaiyo.calendar.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 生日/纪念日/倒计时/独立提醒的提醒：AlarmManager 逐条排下一次触发，
 * 触发后发通知并续排下一次；开机与应用启动时全量重排。
 * 通知带「稍后 10 分钟」action：点后取消本条通知，
 * 10 分钟后再发同一条（可反复稍后）。
 * 有精确闹钟权限走 exact，否则退化为 inexact（可能延迟几分钟）。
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

    // snooze 闹钟与通知按钮的 requestCode 基数，与主闹钟（id 本身）错开，
    // 同一条目的三路 PendingIntent 互不覆盖；action 本身也参与区分。
    private const val SNOOZE_REQUEST_CODE_BASE = 1_000_000_000
    private const val SNOOZE_FIRE_REQUEST_CODE_BASE = 1_100_000_000

    /** 全量重排：先按当前列表逐条排，删除的条目靠同 requestCode 覆盖/取消。 */
    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        val days = SpecialDayRepository(appContext).load()
        for (day in days) schedule(appContext, day)
    }

    fun schedule(context: Context, day: SpecialDay) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = pendingIntent(appContext, day.id)
        val triggerAt = SpecialDays.nextReminderAt(
            day,
            LocalDateTime.now(),
            LunarCalendar::lunarToSolar,
        )
        if (triggerAt == null) {
            alarmManager.cancel(pendingIntent)
            return
        }
        val triggerMillis = triggerAt.atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        setAlarm(alarmManager, triggerMillis, pendingIntent)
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
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(appContext, id))
        // 删除条目时待发的稍后提醒一并取消，通知也撤掉。
        alarmManager.cancel(snoozeFirePendingIntent(appContext, id))
        NotificationManagerCompat.from(appContext).cancel(id.toInt())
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

    internal fun notify(context: Context, day: SpecialDay) {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = appContext.getSystemService(NotificationManager::class.java)
            ?: return
        val vibrate = SettingsStore.current(appContext).reminderVibrate
        val channelId = if (vibrate) CHANNEL_ID_VIBRATE else CHANNEL_ID
        val channel = NotificationChannel(
            channelId,
            if (vibrate) "生日纪念与提醒（振动）" else "生日纪念与提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        if (vibrate) {
            channel.enableVibration(true)
            channel.vibrationPattern = longArrayOf(0, 250, 150, 250)
        }
        manager.createNotificationChannel(channel)
        val today = LocalDate.now()
        val occurrence = SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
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
            }
            .setContentIntent(contentIntent)
            .addAction(
                R.drawable.ic_notification,
                "稍后 10 分钟",
                snoozePendingIntent(appContext, day.id),
            )
            .build()
        NotificationManagerCompat.from(appContext)
            .notify(day.id.toInt(), notification)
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
                SpecialDayReminder.notify(context, day)
                SpecialDayReminder.schedule(context, day)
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
