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

class MainActivity : ComponentActivity() {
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
}
