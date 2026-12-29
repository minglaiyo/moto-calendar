package io.github.minglaiyo.calendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.HomeScreen
import io.github.minglaiyo.calendar.ui.theme.MotoCalendarTheme
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UI 数据刷新信号：应用回到前台（或外部数据可能已变）时递增。
 * HomeScreen 收集 [ticks]（跳过首个值）后调用 viewModel.refresh()，
 * 这样在其它应用改了系统日历、回来就能看到新数据，不用重启。
 */
object UiRefreshSignal {
    private val _ticks = MutableStateFlow(0L)
    val ticks: StateFlow<Long> = _ticks.asStateFlow()

    fun requestRefresh() {
        _ticks.value += 1
    }
}

class MainActivity : ComponentActivity() {

    /** 冷启动的 onResume 紧跟 onCreate，onCreate 已做过一遍，跳过首次。 */
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 设置先加载再组合，避免主题/夜间模式冷启动闪一下。
        SettingsStore.load(this)
        // 生日/纪念/倒计时闹钟全量重排（覆盖系统清理/时区变化等情况）。
        SpecialDayReminder.rescheduleAll(this)
        WidgetUpdater.refreshAll(this)
        setContent {
            val settings by SettingsStore.state.collectAsState()
            MotoCalendarTheme(settings = settings) {
                HomeScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        // 回到前台：特殊日闹钟重排（改过系统时间/权限等自愈）、
        // 小部件刷新，并通知 UI 重新拉数据。放后台线程，不卡首帧。
        UiRefreshSignal.requestRefresh()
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
