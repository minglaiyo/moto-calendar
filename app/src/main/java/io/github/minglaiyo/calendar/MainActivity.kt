package io.github.minglaiyo.calendar

import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.minglaiyo.calendar.data.HolidaySync
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.reminder.EventReminderActions
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.AlmanacOpenRequest
import io.github.minglaiyo.calendar.ui.ExternalInsert
import io.github.minglaiyo.calendar.ui.HomeScreen
import io.github.minglaiyo.calendar.ui.InsertPrefill
import io.github.minglaiyo.calendar.ui.theme.MotoCalendarTheme
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MainActivity : ComponentActivity() {

    /** 冷启动的 onResume 紧跟 onCreate，onCreate 已做过一遍，跳过首次。 */
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 设置先加载再组合，避免主题/夜间模式冷启动闪一下。
        SettingsStore.load(this)
        // 点日程提醒通知进来（冷启动）：关闭该条提醒（标记 dismissed+撤通知）。
        handleEventReminderIntent(intent)
        handleInsertIntent(intent)
        handleOpenAlmanacIntent(intent)
        // 生日/纪念/倒计时闹钟全量重排（覆盖系统清理/时区变化等情况）、
        // 小部件刷新、联网版节假日同步排程都放后台线程，不拖慢首帧。
        val appContext = applicationContext
        Thread {
            try {
                SpecialDayReminder.rescheduleAll(appContext)
            } catch (_: Exception) {
                // 后台自愈失败不崩，等下次回前台/开机广播再补。
            }
            try {
                WidgetUpdater.refreshAll(appContext)
            } catch (_: Exception) {
                // 同上。
            }
            try {
                // 联网版：节假日数据每两个月自动更新（本地版无此任务、无网络权限）。
                if (BuildConfig.ONLINE) HolidaySync.schedule(appContext)
            } catch (_: Exception) {
                // 同上。
            }
        }.start()
        setContent {
            val settings by SettingsStore.state.collectAsState()
            MotoCalendarTheme(settings = settings) {
                HomeScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 点日程提醒通知进来（已有实例）：同样关闭该条提醒。
        handleEventReminderIntent(intent)
        handleInsertIntent(intent)
        handleOpenAlmanacIntent(intent)
    }

    /** 月相小部件点击：投递给首页打开今日黄历，移除 extra 防重建重复打开。 */
    private fun handleOpenAlmanacIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_ALMANAC, false) != true) return
        intent.removeExtra(EXTRA_OPEN_ALMANAC)
        AlmanacOpenRequest.offer()
    }

    companion object {
        const val EXTRA_OPEN_ALMANAC =
            "io.github.minglaiyo.calendar.extra.OPEN_ALMANAC"
    }

    /**
     * 第三方 App「添加到日历」：读标准 beginTime/endTime/allDay 与标题，
     * 暂存给首页预填新建页。处理完把 action 改回 MAIN，防止重建时重复进入。
     */
    private fun handleInsertIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_INSERT) return
        val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1L)
        val end = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1L)
        val allDay = intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
        val zone = if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()
        val start = if (begin > 0) Instant.ofEpochMilli(begin).atZone(zone) else null
        ExternalInsert.offer(InsertPrefill(
            date = start?.toLocalDate(),
            hour = if (allDay) null else start?.hour,
            allDay = allDay,
            title = intent.getStringExtra(Intent.EXTRA_TITLE)
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ?: "",
            endMillis = end.takeIf { it > 0 },
        ))
        intent.action = Intent.ACTION_MAIN
    }

    /**
     * 日程提醒通知的点击动作是 PendingIntent.getActivity 直达本页并带
     * alertId（广播跳板在 Android 12+ 会被拦截）：取出后后台关闭该条
     * （复用接收器的关闭逻辑：标记 dismissed + 撤通知），
     * 并移除 extra，免得配置变更重建时重复处理。
     */
    private fun handleEventReminderIntent(intent: Intent?) {
        val alertId = intent?.getLongExtra(
            EventReminderActions.EXTRA_ALERT_ID,
            -1L,
        ) ?: -1L
        if (alertId < 0) return
        intent?.removeExtra(EventReminderActions.EXTRA_ALERT_ID)
        val appContext = applicationContext
        Thread {
            try {
                EventReminderActions.dismissAlert(appContext, alertId)
            } catch (_: Exception) {
                // 关闭失败不崩，下次广播可能再提醒。
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        // 回到前台：特殊日闹钟重排（改过系统时间/权限等自愈）、
        // 小部件刷新，并通知 UI 重新拉数据。放后台线程，不卡首帧。
        // UI 刷新由 HomeScreen 的 ON_RESUME 观察者调 viewModel.onResume()。
        val appContext = applicationContext
        Thread {
            try {
                SpecialDayReminder.rescheduleAll(appContext)
            } catch (_: Exception) {
                // 后台自愈失败不崩，等下次回前台/开机广播再补。
            }
            try {
                WidgetUpdater.refreshAll(appContext)
            } catch (_: Exception) {
                // 同上。
            }
        }.start()
    }
}
