package io.github.minglaiyo.calendar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.NightMode

/** 当前是否深色（由主题按设置决定，强制浅/深时与系统不一致也以此为准）。 */
val LocalIsDark = staticCompositionLocalOf { false }

/**
 * 全局强调色（FAB/事件默认色等），取自当前 MD 动态取色方案，
 * 随壁纸/夜间模式切换更新；用 mutableState 保证已组合的界面跟着重组。
 */
object CalendarColors {
    var accent: Color by mutableStateOf(Color(0xFF4E7A1F))
        private set
    var onAccent: Color by mutableStateOf(Color.White)
        private set

    var fab: Color by mutableStateOf(Color(0xFFDDE5DA))
        private set
    var onFab: Color by mutableStateOf(Color(0xFF2E3A2A))
        private set

    /** 选中日圆角框填充/描边（原版截图）。 */
    val selectedFill = Color(0xFFE2E3DD)
    val selectedBorder = Color(0xFF7E8178)
    val selectedFillDark = Color(0xFF2C332A)
    val selectedBorderDark = Color(0xFF9AA695)

    /** 节日/周末红。 */
    val festival = Color(0xFFC62828)
    val festivalDark = Color(0xFFEF9A9A)

    fun applyScheme(scheme: ColorScheme) {
        accent = scheme.primary
        onAccent = scheme.onPrimary
        fab = scheme.primaryContainer
        onFab = scheme.onPrimaryContainer
    }
}

@Composable
fun MotoCalendarTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit,
) {
    val darkTheme = when (settings.nightMode) {
        NightMode.SYSTEM -> isSystemInDarkTheme()
        NightMode.LIGHT -> false
        NightMode.DARK -> true
    }
    // MD 动态取色（Material You，Android 12+；minSdk 33 恒可用，低版本回退默认方案）。
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme ->
            dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    CalendarColors.applyScheme(colorScheme)
    CompositionLocalProvider(LocalIsDark provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            // 全局圆角阶梯：菜单/按钮/Snackbar 等默认组件不留直角。
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(20.dp),
                extraLarge = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}
