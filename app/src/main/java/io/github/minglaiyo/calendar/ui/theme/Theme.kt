package io.github.minglaiyo.calendar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.NightMode

/** 当前是否深色（由主题按设置决定，强制浅/深时与系统不一致也以此为准）。 */
val LocalIsDark = staticCompositionLocalOf { false }

/** 一套主题色：accent 为原版主题色原值，primary 压暗保证文字对比度。 */
data class ThemePalette(
    val name: String,
    val accent: Color,
    val primary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val fab: Color,
    val onFab: Color,
    val darkPrimary: Color,
    val darkPrimaryContainer: Color,
)

/** 原版 5 套主题色：绿 9EC73D / 青 00D8F1 / 橙 FF8518 / 紫 606AC1 / 青绿 0097A7。 */
val ThemePalettes: List<ThemePalette> = listOf(
    ThemePalette(
        name = "绿",
        accent = Color(0xFF9EC73D),
        primary = Color(0xFF4E7A1F),
        primaryContainer = Color(0xFFDCEBC2),
        onPrimaryContainer = Color(0xFF243300),
        fab = Color(0xFFDDE5DA),
        onFab = Color(0xFF2E3A2A),
        darkPrimary = Color(0xFFB7DC7E),
        darkPrimaryContainer = Color(0xFF3A5416),
    ),
    ThemePalette(
        name = "青",
        accent = Color(0xFF00D8F1),
        primary = Color(0xFF007A8C),
        primaryContainer = Color(0xFFB8EEF7),
        onPrimaryContainer = Color(0xFF00323A),
        fab = Color(0xFFD3EEF2),
        onFab = Color(0xFF173A40),
        darkPrimary = Color(0xFF6FE3F5),
        darkPrimaryContainer = Color(0xFF00505E),
    ),
    ThemePalette(
        name = "橙",
        accent = Color(0xFFFF8518),
        primary = Color(0xFFB35A00),
        primaryContainer = Color(0xFFFFDFC4),
        onPrimaryContainer = Color(0xFF3D1E00),
        fab = Color(0xFFF5E3D3),
        onFab = Color(0xFF40301C),
        darkPrimary = Color(0xFFFFB877),
        darkPrimaryContainer = Color(0xFF7A3E00),
    ),
    ThemePalette(
        name = "紫",
        accent = Color(0xFF606AC1),
        primary = Color(0xFF4A54A8),
        primaryContainer = Color(0xFFDDE0F5),
        onPrimaryContainer = Color(0xFF1B1F4A),
        fab = Color(0xFFE1E2EF),
        onFab = Color(0xFF2C2E44),
        darkPrimary = Color(0xFFB4B9EC),
        darkPrimaryContainer = Color(0xFF343B7A),
    ),
    ThemePalette(
        name = "青绿",
        accent = Color(0xFF0097A7),
        primary = Color(0xFF00707C),
        primaryContainer = Color(0xFFBDE9EE),
        onPrimaryContainer = Color(0xFF00272C),
        fab = Color(0xFFD2E9EB),
        onFab = Color(0xFF1D363A),
        darkPrimary = Color(0xFF5FD3E0),
        darkPrimaryContainer = Color(0xFF004A52),
    ),
)

fun paletteOf(settings: AppSettings): ThemePalette =
    ThemePalettes[settings.themeIndex.coerceIn(0, ThemePalettes.lastIndex)]

/**
 * 全局强调色（FAB/事件默认色等）。随主题切换更新，
 * 用 mutableState 保证已组合的界面跟着重组。
 */
object CalendarColors {
    var accent: Color by mutableStateOf(ThemePalettes[0].accent)
        private set
    val onAccent = Color(0xFF243300)

    var fab: Color by mutableStateOf(ThemePalettes[0].fab)
        private set
    var onFab: Color by mutableStateOf(ThemePalettes[0].onFab)
        private set

    /** 选中日圆角框填充/描边（原版截图）。 */
    val selectedFill = Color(0xFFE2E3DD)
    val selectedBorder = Color(0xFF7E8178)
    val selectedFillDark = Color(0xFF2C332A)
    val selectedBorderDark = Color(0xFF9AA695)

    /** 节日/周末红。 */
    val festival = Color(0xFFC62828)
    val festivalDark = Color(0xFFEF9A9A)

    fun applyPalette(palette: ThemePalette) {
        accent = palette.accent
        fab = palette.fab
        onFab = palette.onFab
    }
}

private fun lightScheme(palette: ThemePalette) = lightColorScheme(
    primary = palette.primary,
    onPrimary = Color.White,
    primaryContainer = palette.primaryContainer,
    onPrimaryContainer = palette.onPrimaryContainer,
    secondary = Color(0xFF5B6B4C),
    background = Color(0xFFF4F0ED),
    onBackground = Color(0xFF26241F),
    surface = Color(0xFFFDFCF8),
    onSurface = Color(0xFF26241F),
    surfaceVariant = Color(0xFFF0EAE3),
    onSurfaceVariant = Color(0xFF8A857C),
    outlineVariant = Color(0xFFE6DED4),
)

private fun darkScheme(palette: ThemePalette) = darkColorScheme(
    primary = palette.darkPrimary,
    onPrimary = Color(0xFF1E2A12),
    primaryContainer = palette.darkPrimaryContainer,
    onPrimaryContainer = palette.primaryContainer,
    secondary = Color(0xFFBCC7AC),
    background = Color(0xFF12140F),
    surface = Color(0xFF12140F),
    surfaceVariant = Color(0xFF23271D),
    onSurfaceVariant = Color(0xFFC2C9B4),
    outlineVariant = Color(0xFF3A4032),
)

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
    val palette = paletteOf(settings)
    CalendarColors.applyPalette(palette)
    CompositionLocalProvider(LocalIsDark provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme(palette) else lightScheme(palette),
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
