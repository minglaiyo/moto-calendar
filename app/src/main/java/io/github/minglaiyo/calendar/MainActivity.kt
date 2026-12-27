package io.github.minglaiyo.calendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.HomeScreen
import io.github.minglaiyo.calendar.ui.theme.MotoCalendarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 生日/纪念/倒计时闹钟全量重排（覆盖系统清理/时区变化等情况）。
        SpecialDayReminder.rescheduleAll(this)
        setContent {
            MotoCalendarTheme {
                HomeScreen()
            }
        }
    }
}
