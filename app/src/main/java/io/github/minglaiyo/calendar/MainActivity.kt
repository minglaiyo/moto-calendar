package io.github.minglaiyo.calendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.minglaiyo.calendar.ui.HomeScreen
import io.github.minglaiyo.calendar.ui.theme.MotoCalendarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MotoCalendarTheme {
                HomeScreen()
            }
        }
    }
}
