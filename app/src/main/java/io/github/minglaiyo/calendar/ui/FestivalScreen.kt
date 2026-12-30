package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.Festival
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
internal fun FestivalPage(
    year: Int,
    onShiftYear: (Long) -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    val festivals = remember(year) { Holidays.festivalsOfYear(year) }
    val arrangements = remember(year) { Holidays.arrangements(year) }
    val today = LocalDate.now()
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    // 点条目先看详情（原版 FestivalDetail），详情里再跳该日。
    var detail by remember { mutableStateOf<Festival?>(null) }
    val nextFestival = remember(festivals, today) {
        festivals.firstOrNull { !it.date.isBefore(today) }
    }
    val byMonth = remember(festivals) { festivals.groupBy { it.date.monthValue } }
    // 整页左右滑切年（同黄历翻日/年视图切年）：横滑挂外层，列表自身竖滚不受影响。
    // 拖动累计在松手时结算，触发行程按密度换算成 80dp；每次拖完清零，
    // pointerInput 以 year 为 key，切年后手势检测器随新年份重建，两个方向都不残留状态。
    val swipeThreshold = with(LocalDensity.current) { 80.dp.toPx() }
    var dragX by remember { mutableStateOf(0f) }
    // 换年后列表回到顶部：否则停在旧年滚到的月份，新年的横幅与 1 月都不在视野里。
    val listState = rememberLazyListState()
    LaunchedEffect(year) { listState.scrollToItem(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(year) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f },
                    onDragEnd = {
                        val total = dragX
                        dragX = 0f
                        if (total < -swipeThreshold) onShiftYear(1)
                        if (total > swipeThreshold) onShiftYear(-1)
                    },
                    onDragCancel = { dragX = 0f },
                ) { _, dragAmount -> dragX += dragAmount }
            },
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 头图横幅（festivallunar 顶部 ImageView 的位置）：动态取色渐变，
        // 年份切换 + 下一个节日倒计时，不搬原版图片资产。
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(DesignTokens.RadiusCard))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer,
                            ),
                        ),
                    )
                    .padding(horizontal = 12.dp, vertical = 18.dp),
            ) {
                Column {
                    Text(
                        "${year}年节日",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        when {
                            year != today.year -> "共 ${festivals.size} 个节日与节气"
                            nextFestival == null -> "今年的节日已全部过去"
                            nextFestival.date == today -> "今天是${nextFestival.name}"
                            else -> {
                                val days = ChronoUnit.DAYS.between(today, nextFestival.date)
                                "下一个：${nextFestival.name} · 还有 $days 天"
                            }
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (arrangements.isNotEmpty()) {
            item {
                AlmanacCard {
                    Text(
                        "法定假期安排",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    for (arrangement in arrangements) {
                        Row(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            AlmanacPill(
                                text = "休",
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp),
                            ) {
                                Text(
                                    "${arrangement.name} ${arrangement.start.monthValue}月" +
                                        "${arrangement.start.dayOfMonth}日–" +
                                        "${arrangement.end.monthValue}月" +
                                        "${arrangement.end.dayOfMonth}日" +
                                        "（${arrangement.days}天）",
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (arrangement.workDays.isNotEmpty()) {
                                    Text(
                                        "调休上班 " + arrangement.workDays.joinToString("、") {
                                            "${it.monthValue}月${it.dayOfMonth}日"
                                        },
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // 按月分组列表（原版 ListView 快速滚动的分组等价物）。
        for ((month, monthFestivals) in byMonth) {
            item(key = "month-$month") {
                Text(
                    "${month}月",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
            items(monthFestivals, key = { "${it.date}-${it.name}" }) { festival ->
                FestivalCard(festival, today, festivalColor) { detail = festival }
            }
        }
    }
    }

    detail?.let { festival ->
        FestivalDetailSheet(
            festival = festival,
            today = today,
            onDismiss = { detail = null },
            onViewDay = {
                detail = null
                onPickDate(festival.date)
            },
        )
    }
}

@Composable
private fun FestivalCard(
    festival: Festival,
    today: LocalDate,
    festivalColor: Color,
    onClick: () -> Unit,
) {
    val days = ChronoUnit.DAYS.between(today, festival.date)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧日期块：日数大字 + 月份小字（原版列表行首日期的排法）。
            Column(
                modifier = Modifier.width(52.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${festival.date.dayOfMonth}",
                    fontSize = 24.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (days == 0L) {
                        festivalColor
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    "${festival.date.monthValue}月",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
            ) {
                Text(
                    festival.name,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    festival.kind,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                when {
                    days == 0L -> "就是今天"
                    days > 0 -> "还有 $days 天"
                    else -> "已过 ${-days} 天"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (days >= 0) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** 节日详情底页（原版 FestivalDetail 长文）：名称/日期/农历/倒计时/介绍。 */
@Composable
private fun FestivalDetailSheet(
    festival: Festival,
    today: LocalDate,
    onDismiss: () -> Unit,
    onViewDay: () -> Unit,
) {
    val days = ChronoUnit.DAYS.between(today, festival.date)
    CalendarBottomSheet(title = festival.name, onDismiss = onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AlmanacPill(
                text = festival.kind,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            AlmanacPill(
                text = when {
                    days == 0L -> "就是今天"
                    days > 0 -> "还有 $days 天"
                    else -> "已过 ${-days} 天"
                },
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.height(14.dp))
        AlmanacInfoRow(
            "日期",
            "${festival.date.year}年${festival.date.monthValue}月" +
                "${festival.date.dayOfMonth}日 · 星期" +
                CalendarDates.weekdayName(festival.date.dayOfWeek),
        )
        AlmanacInfoRow("农历", LunarCalendar.fullLabel(festival.date))
        Holidays.mark(festival.date)?.let { mark ->
            AlmanacInfoRow("假期", "${mark.name} · ${if (mark.isRest) "休" else "调休上班"}")
        }
        if (festival.description.isNotBlank()) {
            Text(
                festival.description,
                fontSize = 16.sp,
                lineHeight = 26.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(percent = 50))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(role = Role.Button, onClick = onViewDay)
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "查看该日",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/**
 * 胎神占方：六十甲子日胎神所在方位的传统口诀表（公开历法常识整理，
 * 与宜忌同为民俗参考）。下标为日柱序号（0=甲子），取自 [Almanac.dayIndex]。
 */
private val taishenTable = listOf(
    "占门碓外东南", "碓磨厕外东南", "炉灶厕外南", "仓库门外南", "房床栖外南",
    "占门床外南", "占碓磨外南", "厨灶厕外西南", "仓库炉外南", "房床门外西南",
    "门鸡栖外西南", "碓磨床外西南", "炉灶碓外西南", "仓库厕外西南", "房床炉外西南",
    "占门厕外西南", "碓磨栖外西南", "厨灶床外西", "仓库碓外西南", "房床厕外西",
    "门炉外西南", "碓磨门外西", "炉灶栖外西", "仓库床外西", "房床碓外西",
    "占门厕外西", "碓磨炉外西", "厨灶门外西", "仓库栖外西", "房床床外西北",
    "门碓外西北", "碓磨厕外西北", "炉灶厨外西北", "仓库门外西北", "房床栖外西北",
    "占门炉外西北", "碓磨碓外西北", "厨灶厕外西北", "仓库炉外西北", "房床门外西北",
    "门栖外西北", "碓磨床外西北", "炉灶碓外西北", "仓库厕外西北", "房床炉外北",
    "占门厕外北", "碓磨栖外北", "厨灶床外北", "仓库碓外北", "房床厕外北",
    "门炉外北", "碓磨门外北", "炉灶栖外北", "仓库床外北", "房床碓外北",
    "占门厕外北", "碓磨炉外北", "厨灶门外北", "仓库栖外东北", "房床炉外东北",
)

internal fun taishenOf(date: LocalDate): String =
    taishenTable.getOrElse(Almanac.dayIndex(date)) { "" }
