package io.github.minglaiyo.calendar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 默认主题色取原版 5 套主题的第一套绿（9EC73D）做强调色，
 * 主色压暗保证文字对比度；其余 4 套在阶段 5 设置里开放切换。
 */
object CalendarColors {
    /** 原版主题绿，今天圆圈/强调填充。 */
    val accent = Color(0xFF9EC73D)
    val onAccent = Color(0xFF243300)

    /** FAB 浅绿（原版截图）。 */
    val fab = Color(0xFFDDE5DA)
    val onFab = Color(0xFF2E3A2A)

    /** 选中日圆角框填充/描边（原版截图）。 */
    val selectedFill = Color(0xFFE2E3DD)
    val selectedBorder = Color(0xFF7E8178)
    val selectedFillDark = Color(0xFF2C332A)
    val selectedBorderDark = Color(0xFF9AA695)

    /** 节日/周末红。 */
    val festival = Color(0xFFC62828)
    val festivalDark = Color(0xFFEF9A9A)
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFF4E7A1F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBC2),
    onPrimaryContainer = Color(0xFF243300),
    secondary = Color(0xFF5B6B4C),
    background = Color(0xFFF4F0ED),
    onBackground = Color(0xFF26241F),
    surface = Color(0xFFFDFCF8),
    onSurface = Color(0xFF26241F),
    surfaceVariant = Color(0xFFF0EAE3),
    onSurfaceVariant = Color(0xFF8A857C),
    outlineVariant = Color(0xFFE6DED4),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB7DC7E),
    onPrimary = Color(0xFF243300),
    primaryContainer = Color(0xFF3A5416),
    onPrimaryContainer = Color(0xFFDCEBC2),
    secondary = Color(0xFFBCC7AC),
    background = Color(0xFF12140F),
    surface = Color(0xFF12140F),
    surfaceVariant = Color(0xFF23271D),
    onSurfaceVariant = Color(0xFFC2C9B4),
    outlineVariant = Color(0xFF3A4032),
)

@Composable
fun MotoCalendarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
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
