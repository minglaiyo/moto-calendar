package io.github.minglaiyo.calendar.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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

    // 选中日与节日色不再写死：跟随当前动态取色方案派生，
    // 避免固定灰/红与壁纸动态色冲突、深色主题对比度不足。
    var selectedFill: Color by mutableStateOf(Color(0xFFE2E3DD))
        private set
    var selectedBorder: Color by mutableStateOf(Color(0xFF7E8178))
        private set
    var selectedFillDark: Color by mutableStateOf(Color(0xFF2C332A))
        private set
    var selectedBorderDark: Color by mutableStateOf(Color(0xFF9AA695))
        private set

    /** 节日/周末红（取当前主题的 error 语义色）。 */
    var festival: Color by mutableStateOf(Color(0xFFC62828))
        private set
    var festivalDark: Color by mutableStateOf(Color(0xFFEF9A9A))
        private set

    fun applyScheme(scheme: ColorScheme, dark: Boolean) {
        accent = scheme.primary
        onAccent = scheme.onPrimary
        // MD3E FAB：primary 实底（效果图），不再 tonal 浅底。
        fab = scheme.primary
        onFab = scheme.onPrimary
        // 当前主题一律用动态方案的成对色彩；另一套只作切换瞬间的静态回退。
        val light = if (dark) lightColorScheme() else scheme
        val night = if (dark) scheme else darkColorScheme()
        selectedFill = light.secondaryContainer
        selectedBorder = light.secondary
        festival = light.error
        selectedFillDark = night.secondaryContainer
        selectedBorderDark = night.secondary
        festivalDark = night.error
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
    CalendarColors.applyScheme(colorScheme, darkTheme)
    // 日期格高度由窗口可用高度/字体缩放推导（LocalWindowInfo 跟随窗口尺寸变化），
    // 首页折叠行程与日期格共用同一值。
    val density = LocalDensity.current
    val windowHeightDp = with(density) {
        LocalWindowInfo.current.containerSize.height.toDp().value
    }
    val cellHeight = CalendarMetrics.cellHeight(
        windowHeightDp.toInt(),
        density.fontScale,
    )
    CompositionLocalProvider(
        LocalIsDark provides darkTheme,
        LocalCalendarCellHeight provides cellHeight,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            // 全局圆角阶梯：菜单/按钮/Snackbar 等默认组件不留直角。
            // MD3E 排版层级：标题更重、字号拉开。
            typography = Typography(
                headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
                headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
                titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
                titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
                labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            ),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(DesignTokens.Space2),
                small = RoundedCornerShape(DesignTokens.RadiusChip),
                medium = RoundedCornerShape(DesignTokens.RadiusContainer),
                large = RoundedCornerShape(DesignTokens.RadiusCard),
                extraLarge = RoundedCornerShape(DesignTokens.RadiusSheet),
            ),
            content = content,
        )
    }
}
