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
 * exported=true + content scheme），本接收器查 CalendarAlerts 里新到期
 * （未 fired、未 dismissed）的项逐条发通知，发后写 STATE_FIRED，
 * 避免下次广播把旧提醒再发一遍。设置「系统日程提醒」关掉时不发，
 * 避免与其它日历应用重复提醒（Provider 的提醒行本身不动）。
 *
 * 本接收器只收系统广播。自定义动作（稍后/关闭/稍后到点）拆到
 * [EventReminderActionReceiver]（exported=false），免得其它应用
 * 显式发广播借本应用的写权限关闭提醒。点通知本体用
 * PendingIntent.getActivity 直接打开 MainActivity 并带 alertId，
 * 由 MainActivity 关闭该条（Android 12 起通知广播跳板 startActivity
 * 会被拦截，不能再走接收器中转）。
 */
class EventReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.intent.action.EVENT_REMINDER") return
        val appContext = context.applicationContext
        // 查 Provider/写提醒行可能慢，放后台线程，goAsync 保活广播。
        val pending = goAsync()
        Thread {
            try {
                EventReminderActions.notifyDueAlerts(appContext)
            } catch (_: Exception) {
                // 后台广播不崩：提醒失败等下一次广播/打开应用再说。
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/**
 * 通知的自定义动作接收器（Manifest exported=false，只收本应用
 * PendingIntent 发出的显式广播）：「稍后 10 分钟」、「关闭」、
 * 划掉通知（deleteIntent 同关闭）与稍后闹钟到点重发。
 */
class EventReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    EventReminderActions.ACTION_SNOOZE ->
                        EventReminderActions.snooze(appContext, intent)
                    EventReminderActions.ACTION_SNOOZE_FIRE ->
                        EventReminderActions.refire(appContext, intent)
                    EventReminderActions.ACTION_DISMISS ->
                        EventReminderActions.dismissAlert(
                            appContext,
                            intent.getLongExtra(
                                EventReminderActions.EXTRA_ALERT_ID,
                                -1L,
                            ),
                        )
                }
            } catch (_: Exception) {
                // 后台广播不崩。
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/**
 * 日程提醒的动作实现：系统广播、通知动作与 MainActivity 点通知关闭
 * 共用同一套逻辑（[dismissAlert] 由 MainActivity 直接调用）。
 */
internal object EventReminderActions {

    /** 点通知打开 MainActivity 时带的提醒行 id，MainActivity 据此关闭。 */
    const val EXTRA_ALERT_ID = "event_alert_id"

    const val ACTION_SNOOZE =
        "io.github.minglaiyo.calendar.action.SNOOZE_EVENT_REMINDER"
    const val ACTION_SNOOZE_FIRE =
        "io.github.minglaiyo.calendar.action.SNOOZE_FIRE_EVENT_REMINDER"
    const val ACTION_DISMISS =
        "io.github.minglaiyo.calendar.action.DISMISS_EVENT_REMINDER"

    private const val CHANNEL_ID = "event_reminders"
    private const val CHANNEL_ID_VIBRATE = "event_reminders_vibrate"
    private const val SNOOZE_MINUTES = 10L
    private const val MAX_NOTIFICATIONS = 20
    private const val DUE_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

    private const val SNOOZE_REQUEST_CODE_BASE = 1_200_000_000
    private const val DISMISS_REQUEST_CODE_BASE = 1_300_000_000
    private const val SNOOZE_FIRE_REQUEST_CODE_BASE = 1_400_000_000
    private const val OPEN_REQUEST_CODE_BASE = 1_500_000_000
    private const val NOTIFICATION_ID_BASE = 1_600_000_000

    /**
     * 新到期的提醒逐条发通知：只查近 7 天内未 fired、未 dismissed 的项，
     * 按到期时间倒序取最新 20 条再正序发出（积压时先保最新，
     * 更旧的留待下次广播）。发出后写 STATE_FIRED，下次广播不再重发；
     * 写失败（无写权限等）不崩，代价是下次广播可能再发一遍。
     */
    fun notifyDueAlerts(context: Context) {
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
                "${CalendarContract.CalendarAlerts.STATE} != ? AND " +
                "${CalendarContract.CalendarAlerts.STATE} != ?",
            args = arrayOf(
                now.toString(),
                (now - DUE_WINDOW_MILLIS).toString(),
                CalendarContract.CalendarAlerts.STATE_DISMISSED.toString(),
                CalendarContract.CalendarAlerts.STATE_FIRED.toString(),
            ),
            sortOrder = "${CalendarContract.CalendarAlerts.ALARM_TIME} DESC",
        )
        for (alert in alerts.take(MAX_NOTIFICATIONS).reversed()) {
            if (notify(context, alert)) {
                markFired(context, alert.alertId)
            }
        }
    }

    /** 发出后把提醒行写为 STATE_FIRED；无写权限/写失败静默跳过，不崩。 */
    private fun markFired(context: Context, alertId: Long) {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) return
        try {
            val values = ContentValues().apply {
                put(
                    CalendarContract.CalendarAlerts.STATE,
                    CalendarContract.CalendarAlerts.STATE_FIRED,
                )
            }
            context.contentResolver.update(
                CalendarContract.CalendarAlerts.CONTENT_URI,
                values,
                "${CalendarContract.CalendarAlerts._ID} = ?",
                arrayOf(alertId.toString()),
            )
        } catch (_: Exception) {
            // 写不进就只发通知，下次广播可能再提醒，不崩。
        }
    }

    /** 稍后 10 分钟：撤通知，排一次性闹钟到点重发同一条。 */
    fun snooze(context: Context, intent: Intent) {
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId < 0) return
        cancelNotification(context, alertId)
        // 以 Provider 现查为准组装重发载荷，不信任广播 extras 里的标题等字段。
        val alert = queryAlertById(context, alertId) ?: return
        if (alert.dismissed) return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val fireIntent = Intent(context, EventReminderActionReceiver::class.java)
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

    /**
     * 稍后闹钟到点：直接重发同一条，不受 STATE_FIRED 过滤影响
     * （首次发出时已写 fired）；提醒行已 dismissed 或开关已关则不发。
     */
    fun refire(context: Context, intent: Intent) {
        if (!SettingsStore.current(context).eventRemindersEnabled) return
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId < 0) return
        val alert = queryAlertById(context, alertId) ?: return
        if (alert.dismissed) return
        notify(context, alert)
    }

    /**
     * 关闭一条提醒：撤通知，提醒行标记 dismissed（写不进则删行）。
     * 通知「关闭」/划掉与点通知进 MainActivity 共用；点通知时应用
     * 已由 PendingIntent.getActivity 打开，这里只做关闭处理。
     */
    fun dismissAlert(context: Context, alertId: Long) {
        if (alertId < 0) return
        cancelNotification(context, alertId)
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED) return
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
        sortOrder: String = "${CalendarContract.CalendarAlerts.ALARM_TIME} ASC",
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
                sortOrder,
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

    /** 发一条提醒通知；无通知权限/发不出去返回 false（调用方据此不写 fired）。 */
    private fun notify(context: Context, alert: AlertInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        // 独立渠道（与特殊日提醒分开，系统设置里可单独关）；
        // 振动/不振动分两渠道，理由同 SpecialDayReminder。
        val settings = SettingsStore.current(context)
        val vibrate = settings.reminderVibrate
        val channelId = if (vibrate) CHANNEL_ID_VIBRATE else CHANNEL_ID
        ReminderSound.ensureChannel(
            context,
            manager,
            channelId,
            if (vibrate) "日程提醒（振动）" else "日程提醒",
            NotificationManager.IMPORTANCE_HIGH,
            vibrate,
            settings,
        )

        val timeText = timeLabel(alert)
        val contentText = if (alert.location.isNullOrBlank()) {
            timeText
        } else {
            "$timeText · ${alert.location}"
        }
        // 点通知本体：直接打开 MainActivity 并带 alertId，由它关闭该条；
        // 不走广播跳板（Android 12 起会被拦截）。CLEAR_TOP + SINGLE_TOP
        // 让已有实例走 onNewIntent，没有实例走 onCreate，两边都处理。
        val openIntent = Intent(context, MainActivity::class.java)
            .setData(alertUri(alert.alertId, "open"))
            .putExtra(EXTRA_ALERT_ID, alert.alertId)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        val openPendingIntent = PendingIntent.getActivity(
            context,
            OPEN_REQUEST_CODE_BASE + requestOffset(alert.alertId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(contentText)
            .setAutoCancel(true)
            .apply {
                if (vibrate) setVibrate(longArrayOf(0, 250, 150, 250))
                ReminderSound.decorate(this, settings)
            }
            .setContentIntent(openPendingIntent)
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
            .also { ReminderSound.applyLoop(it, settings) }
        return try {
            NotificationManagerCompat.from(context)
                .notify(NOTIFICATION_ID_BASE + requestOffset(alert.alertId), notification)
            true
        } catch (_: Exception) {
            false
        }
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

    /** 自定义动作 PendingIntent：一律指向 exported=false 的动作接收器。 */
    private fun actionPendingIntent(
        context: Context,
        alertId: Long,
        action: String,
        requestCodeBase: Int,
    ): PendingIntent {
        val intent = Intent(context, EventReminderActionReceiver::class.java)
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
}
