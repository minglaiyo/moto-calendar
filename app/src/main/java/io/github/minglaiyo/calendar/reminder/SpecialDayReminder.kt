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
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 生日/纪念日/倒计时提醒：AlarmManager 逐条排下一次触发，
 * 触发后发通知并续排下一次；开机与应用启动时全量重排。
 * 有精确闹钟权限走 exact，否则退化为 inexact（可能延迟几分钟）。
 */
object SpecialDayReminder {

    private const val CHANNEL_ID = "special_days"
    private const val EXTRA_ID = "special_day_id"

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
        if (alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerMillis,
                pendingIntent,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerMillis,
                pendingIntent,
            )
        }
    }

    fun cancel(context: Context, id: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(appContext, id))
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
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "生日纪念提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val today = LocalDate.now()
        val occurrence = SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
        val title = when {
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
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(
                day.note.ifBlank { SpecialDays.kindLabel(day.kind) },
            )
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        NotificationManagerCompat.from(appContext)
            .notify(day.id.toInt(), notification)
    }
}

/** 闹钟触发：发通知并续排下一次。 */
class SpecialDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = SpecialDayReminder.extraId(intent)
        if (id < 0) return
        val day = SpecialDayRepository(context).load().firstOrNull { it.id == id }
            ?: return
        SpecialDayReminder.notify(context, day)
        SpecialDayReminder.schedule(context, day)
    }
}

/** 开机后闹钟全丢，重排全部。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            SpecialDayReminder.rescheduleAll(context)
        }
    }
}
