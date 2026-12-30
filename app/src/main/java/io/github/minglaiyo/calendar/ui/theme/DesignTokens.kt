package io.github.minglaiyo.calendar.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 视觉 token 基线（布局动效 UI 规范审查报告的推荐值）：
 * 间距以 4dp 为基准，圆角按「主卡片 / 次级容器 / 按钮标签」分级，
 * 动效按时长分层，避免颜色、圆角、间距、高度散落在各页面硬编码。
 */
object DesignTokens {
    // 间距：紧凑 4/8，常规 12/16，分区 20/24。
    val Space1 = 4.dp
    val Space2 = 8.dp
    val Space3 = 12.dp
    val Space4 = 16.dp
    val Space5 = 20.dp
    val Space6 = 24.dp

    /** 页面左右边距，同一页面保持一致。 */
    val PageHorizontal = Space4

    /** 大区块之间，不要每个组件都加大留白。 */
    val SectionGap = Space6

    /** 连续列表项靠分组与分隔线，而不是每项独立大卡片。 */
    val ListItemGap = Space2

    // MD3E 大圆角：主卡片 28、次级容器 20、按钮/标签 16、底页 32。
    val RadiusChip = Space4
    val RadiusContainer = Space5
    val RadiusCard = 28.dp
    val RadiusSheet = 32.dp

    /** 日期格、顶栏图标、菜单入口等主要触控目标下限。 */
    val MinTouchTarget = 48.dp

    // 动效：跟手阶段直接映射不加缓动，松手吸附 220–320ms，
    // 页面淡入淡出 150–220ms，普通导航 250–350ms。
    const val SnapDurationMs = 260
    const val FadeDurationMs = 180
    const val NavigationDurationMs = 300

    // 排版：页面标题 24–28sp，避免小屏被大标题挤压。
    const val TitleMaxSp = 30
    const val TitleMinSp = 24
}

/** 首页月历折叠的度量：由窗口高度与字体缩放推导，常规机型保持原版 426dp/66dp。 */
object CalendarMetrics {
    /** WeekdayHeader 的实际高度（padding 4+8 + 单行文本）。 */
    val WeekdayHeaderHeight = 30.dp

    const val GRID_ROWS = 6
    val BaseCellHeight = 66.dp
    val MinCellHeight = DesignTokens.MinTouchTarget
    val MaxCellHeight = 82.dp

    // 顶栏 + 状态栏等固定开销；留给议程列表的最小高度。
    private val ChromeHeight = 88.dp
    private val MinAgendaHeight = 180.dp

    /**
     * 常规手机：66dp → 展开 30 + 6×66 = 426dp，折叠 66dp，行程 360dp。
     * 小屏/横屏：按可用高度收窄格高，不再固定 426dp 抢占议程空间。
     * 大字体：格高按平方根温和增长，给农历/节日小字留行高；空间不足时仍以议程优先。
     */
    fun cellHeight(screenHeightDp: Int, fontScale: Float): Dp {
        val scale = fontScale.coerceIn(1f, 1.5f)
        val preferred = (BaseCellHeight.value * (1f + (scale - 1f) * 0.35f)).dp
        val budget = screenHeightDp.dp - ChromeHeight - MinAgendaHeight - WeekdayHeaderHeight
        val bySpace = (budget.value / GRID_ROWS).dp
        return minOf(preferred, bySpace, MaxCellHeight).coerceAtLeast(MinCellHeight)
    }

    /** 展开态日历头高度（表头 + 6 行月格）。 */
    fun expandedHeight(cellHeight: Dp): Dp =
        (WeekdayHeaderHeight.value + cellHeight.value * GRID_ROWS).dp

    /** 折叠行程 = 展开高度 − 折叠后的周条高度。 */
    fun collapseRange(cellHeight: Dp): Dp = expandedHeight(cellHeight) - cellHeight
}

/** 当前窗口推导出的日期格高度，供首页折叠行程与日期格共用，保证两者同源。 */
val LocalCalendarCellHeight = staticCompositionLocalOf { CalendarMetrics.BaseCellHeight }
