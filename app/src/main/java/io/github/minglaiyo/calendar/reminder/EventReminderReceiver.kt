package io.github.minglaiyo.calendar.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.MainActivity
import io.github.minglaiyo.calendar.R
import io.github.minglaiyo.calendar.data.SettingsStore
import java.time.Instant
import java.time.ZoneId

/**
 * 系统日程提醒：CalendarProvider 到点广播 EVENT_REMINDER（Manifest 里
 * exported=true + content scheme），本接收器查 CalendarAlerts 里到期
 * 未 dismissed 的项逐条发通知。设置「系统日程提醒」关掉时不发，
 * 避免与其它日历应用重复提醒（Provider 的提醒行本身不动）。
 *
 * 通知带「稍后 10 分钟」与「关闭」：关闭把提醒行 STATE 写为
 * STATE_DISMISSED（写不进则删行）；稍后用 AlarmManager 排一次性闹钟
 * 回本接收器重发（精确闹钟不可用时退 inexact，与特殊日提醒同口径）。
 * 点通知本体/划掉通知等同关闭，不会下次又冒出来。
 */
class EventReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        // 查 Provider/写提醒行可能慢，放后台线程，goAsync 保活广播。
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    "android.intent.action.EVENT_REMINDER" -> notifyDueAlerts(appContext)
                    ACTION_SNOOZE -> snooze(appContext, intent)
                    ACTION_SNOOZE_FIRE -> refire(appContext, intent)
                    ACTION_DISMISS -> dismiss(appContext, intent, openApp = false)
                    ACTION_OPEN -> dismiss(appContext, intent, openApp = true)
                }
            } catch (_: Exception) {
                // 后台广播不崩：提醒失败等下一次广播/打开应用再说。
            } finally {
                pending.finish()
            }
        }.start()
    }

    /** 到期未 dismissed 的提醒逐条发通知（只看近 7 天，防陈年 fired 行复活）。 */
    private fun notifyDueAlerts(context: Context) {
        if (!SettingsStore.current(context).eventRemindersEnabled) return
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) return
        val now = System.currentTimeMillis()
        val alerts = queryAlerts(
            context,
            selection = "${CalendarContract.CalendarAlerts.ALARM_TIME} <= ? AND " +
                "${CalendarContract.CalendarAlerts.ALARM_TIME} >= ? AND " +
                "${CalendarContract.CalendarAlerts.STATE} != ?",
            args = arrayOf(
                now.toString(),
                (now - DUE_WINDOW_MILLIS).toString(),
                CalendarContract.CalendarAlerts.STATE_DISMISSED.toString(),
            ),
        )
        for (alert in alerts.take(MAX_NOTIFICATIONS)) {
            notify(context, alert)
        }
    }

    /** 稍后 10 分钟：撤通知，排一次性闹钟到点重发同一条。 */
    private fun snooze(context: Context, intent: Intent) {
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId < 0) return
        cancelNotification(context, alertId)
        // 以 Provider 现查为准组装重发载荷，不信任广播 extras 里的标题等字段。
        val alert = queryAlertById(context, alertId) ?: return
        if (alert.dismissed) return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val fireIntent = Intent(context, EventReminderReceiver::class.java)
            .setAction(ACTION_SNOOZE_FIRE)
            .setData(alertUri(alertId, "snooze-fire"))
            .putExtra(EXTRA_ALERT_ID, alertId)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            SNOOZE_FIRE_REQUEST_CODE_BASE + requestOffset(alertId),
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        SpecialDayReminder.setAlarm(
            alarmManager,
            System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L,
            pendingIntent,
        )
    }

    /** 稍后闹钟到点：提醒行还在且未 dismissed、开关还开着才重发。 */
    private fun refire(context: Context, intent: Intent) {
        if (!SettingsStore.current(context).eventRemindersEnabled) return
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId < 0) return
        val alert = queryAlertById(context, alertId) ?: return
        if (alert.dismissed) return
        notify(context, alert)
    }

    /** 关闭：提醒行标记 dismissed（写不进则删行），撤通知；[openApp] 时顺带打开应用。 */
    private fun dismiss(context: Context, intent: Intent, openApp: Boolean) {
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId >= 0) {
            cancelNotification(context, alertId)
            if (
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_CALENDAR,
                ) == PackageManager.PERMISSION_GRANTED) {
                val values = ContentValues().apply {
                    put(
                        CalendarContract.CalendarAlerts.STATE,
                        CalendarContract.CalendarAlerts.STATE_DISMISSED,
                    )
                }
                val updated = try {
                    context.contentResolver.update(
                        CalendarContract.CalendarAlerts.CONTENT_URI,
                        values,
                        "${CalendarContract.CalendarAlerts._ID} = ?",
                        arrayOf(alertId.toString()),
                    )
                } catch (_: Exception) {
                    0
                }
                if (updated <= 0) {
                    try {
                        context.contentResolver.delete(
                            CalendarContract.CalendarAlerts.CONTENT_URI,
                            "${CalendarContract.CalendarAlerts._ID} = ?",
                            arrayOf(alertId.toString()),
                        )
                    } catch (_: Exception) {
                        // 删也失败就只撤通知，下次广播可能再提醒，不崩。
                    }
                }
            }
        }
        if (openApp) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
            )
        }
    }

    private data class AlertInfo(
        val alertId: Long,
        val eventId: Long,
        val title: String,
        val location: String?,
        val beginMillis: Long,
        val endMillis: Long,
        val allDay: Boolean,
        val dismissed: Boolean,
    )

    private fun queryAlertById(context: Context, alertId: Long): AlertInfo? {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) return null
        return queryAlerts(
            context,
            selection = "${CalendarContract.CalendarAlerts._ID} = ?",
            args = arrayOf(alertId.toString()),
        ).firstOrNull()
    }

    /**
     * 查 CalendarAlerts 并补事件标题/全天/地点（提醒行本身没有这些列）。
     * 无权限/查询失败返回空，不抛。
     */
    private fun queryAlerts(
        context: Context,
        selection: String,
        args: Array<String>,
    ): List<AlertInfo> {
        // 方法内守卫：既防权限中途被撤销，也让 lint MissingPermission 看到检查点。
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val rows = mutableListOf<AlertInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.CalendarAlerts.CONTENT_URI,
                arrayOf(
                    CalendarContract.CalendarAlerts._ID,
                    CalendarContract.CalendarAlerts.EVENT_ID,
                    CalendarContract.CalendarAlerts.BEGIN,
                    CalendarContract.CalendarAlerts.END,
                    CalendarContract.CalendarAlerts.STATE,
                ),
                selection,
                args,
                "${CalendarContract.CalendarAlerts.ALARM_TIME} ASC",
            )?.use { cursor ->
                fun longOrNull(column: String): Long? {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0 && !cursor.isNull(index)) {
                        cursor.getLong(index)
                    } else {
                        null
                    }
                }
                while (cursor.moveToNext()) {
                    val alertId = longOrNull(CalendarContract.CalendarAlerts._ID)
                        ?: continue
                    val eventId = longOrNull(CalendarContract.CalendarAlerts.EVENT_ID)
                        ?: continue
                    val begin = longOrNull(CalendarContract.CalendarAlerts.BEGIN)
                        ?: continue
                    val end = longOrNull(CalendarContract.CalendarAlerts.END) ?: begin
                    val state = longOrNull(CalendarContract.CalendarAlerts.STATE)
                    val detail = queryEventDetail(context, eventId)
                    rows += AlertInfo(
                        alertId = alertId,
                        eventId = eventId,
                        title = detail?.first?.takeIf { it.isNotBlank() } ?: "（无标题）",
                        location = detail?.third?.takeIf { it.isNotBlank() },
                        beginMillis = begin,
                        endMillis = end,
                        allDay = detail?.second == true,
                        dismissed = state ==
                            CalendarContract.CalendarAlerts.STATE_DISMISSED.toLong(),
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return rows
    }

    /** 事件标题/全天/地点；查不到返回 null，通知仍按提醒行时间发。 */
    private fun queryEventDetail(
        context: Context,
        eventId: Long,
    ): Triple<String?, Boolean, String?>? {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = ContentUris.withAppendedId(
                CalendarContract.Events.CONTENT_URI,
                eventId,
            )
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.ALL_DAY,
                    CalendarContract.Events.EVENT_LOCATION,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                fun stringOrNull(column: String): String? {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0) cursor.getString(index) else null
                }
                val allDayIndex = cursor.getColumnIndex(CalendarContract.Events.ALL_DAY)
                Triple(
                    stringOrNull(CalendarContract.Events.TITLE),
                    allDayIndex >= 0 && !cursor.isNull(allDayIndex) &&
                        cursor.getInt(allDayIndex) != 0,
                    stringOrNull(CalendarContract.Events.EVENT_LOCATION),
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun notify(context: Context, alert: AlertInfo) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return
        // 独立渠道（与特殊日提醒分开，系统设置里可单独关）；
        // 振动/不振动分两渠道，理由同 SpecialDayReminder。
        val vibrate = SettingsStore.current(context).reminderVibrate
        val channelId = if (vibrate) CHANNEL_ID_VIBRATE else CHANNEL_ID
        val channel = NotificationChannel(
            channelId,
            if (vibrate) "日程提醒（振动）" else "日程提醒",
            NotificationManager.IMPORTANCE_HIGH,
        )
        if (vibrate) {
            channel.enableVibration(true)
            channel.vibrationPattern = longArrayOf(0, 250, 150, 250)
        }
        manager.createNotificationChannel(channel)

        val timeText = timeLabel(alert)
        val contentText = if (alert.location.isNullOrBlank()) {
            timeText
        } else {
            "$timeText · ${alert.location}"
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(contentText)
            .setAutoCancel(true)
            .apply {
                if (vibrate) setVibrate(longArrayOf(0, 250, 150, 250))
            }
            .setContentIntent(
                actionPendingIntent(
                    context,
                    alert.alertId,
                    ACTION_OPEN,
                    OPEN_REQUEST_CODE_BASE,
                ),
            )
            .setDeleteIntent(
                actionPendingIntent(
                    context,
                    alert.alertId,
                    ACTION_DISMISS,
                    DISMISS_REQUEST_CODE_BASE,
                ),
            )
            .addAction(
                R.drawable.ic_notification,
                "稍后 10 分钟",
                actionPendingIntent(
                    context,
                    alert.alertId,
                    ACTION_SNOOZE,
                    SNOOZE_REQUEST_CODE_BASE,
                ),
            )
            .addAction(
                R.drawable.ic_notification,
                "关闭",
                actionPendingIntent(
                    context,
                    alert.alertId,
                    ACTION_DISMISS,
                    DISMISS_REQUEST_CODE_BASE,
                ),
            )
            .build()
        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_BASE + requestOffset(alert.alertId), notification)
    }

    private fun timeLabel(alert: AlertInfo): String {
        val zone = ZoneId.systemDefault()
        val begin = Instant.ofEpochMilli(alert.beginMillis).atZone(zone)
        if (alert.allDay) {
            // 全天事件 begin 是 UTC 午夜，本地日期可能差一天，按 UTC 读日期。
            val date = Instant.ofEpochMilli(alert.beginMillis)
                .atZone(java.time.ZoneOffset.UTC)
                .toLocalDate()
            return "全天 · ${date.monthValue}月${date.dayOfMonth}日"
        }
        val end = Instant.ofEpochMilli(alert.endMillis).atZone(zone)
        val beginText = "${begin.monthValue}月${begin.dayOfMonth}日 " +
            "%02d:%02d".format(begin.hour, begin.minute)
        return if (end.toLocalDate() == begin.toLocalDate()) {
            "$beginText–%02d:%02d".format(end.hour, end.minute)
        } else {
            "$beginText – ${end.monthValue}月${end.dayOfMonth}日 " +
                "%02d:%02d".format(end.hour, end.minute)
        }
    }

    private fun actionPendingIntent(
        context: Context,
        alertId: Long,
        action: String,
        requestCodeBase: Int,
    ): PendingIntent {
        val intent = Intent(context, EventReminderReceiver::class.java)
            .setAction(action)
            .setData(alertUri(alertId, action.substringAfterLast('.').lowercase()))
            .putExtra(EXTRA_ALERT_ID, alertId)
        return PendingIntent.getBroadcast(
            context,
            requestCodeBase + requestOffset(alertId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelNotification(context: Context, alertId: Long) {
        NotificationManagerCompat.from(context)
            .cancel(NOTIFICATION_ID_BASE + requestOffset(alertId))
    }

    private fun alertUri(alertId: Long, kind: String): Uri =
        Uri.parse("moto-calendar://event-reminder/$alertId/$kind")

    /** requestCode/通知 id 偏移：与特殊日提醒的基数（0/10亿/11亿）错开。 */
    private fun requestOffset(alertId: Long): Int =
        Math.floorMod(alertId, 90_000_000L).toInt()

    private companion object {
        const val CHANNEL_ID = "event_reminders"
        const val CHANNEL_ID_VIBRATE = "event_reminders_vibrate"
        const val EXTRA_ALERT_ID = "event_alert_id"
        const val SNOOZE_MINUTES = 10L
        const val MAX_NOTIFICATIONS = 20
        const val DUE_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

        const val ACTION_SNOOZE =
            "io.github.minglaiyo.calendar.action.SNOOZE_EVENT_REMINDER"
        const val ACTION_SNOOZE_FIRE =
            "io.github.minglaiyo.calendar.action.SNOOZE_FIRE_EVENT_REMINDER"
        const val ACTION_DISMISS =
            "io.github.minglaiyo.calendar.action.DISMISS_EVENT_REMINDER"
        const val ACTION_OPEN =
            "io.github.minglaiyo.calendar.action.OPEN_EVENT_REMINDER"

        const val SNOOZE_REQUEST_CODE_BASE = 1_200_000_000
        const val DISMISS_REQUEST_CODE_BASE = 1_300_000_000
        const val SNOOZE_FIRE_REQUEST_CODE_BASE = 1_400_000_000
        const val OPEN_REQUEST_CODE_BASE = 1_500_000_000
        const val NOTIFICATION_ID_BASE = 1_600_000_000
    }
}
