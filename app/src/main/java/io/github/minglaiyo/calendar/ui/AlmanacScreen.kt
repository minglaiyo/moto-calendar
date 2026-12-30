package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.MoonPhase
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * 黄历页 / 节日页（对齐原版 AlmanacActivity / FestivalLunarActivity 布局思路）：
 * - 原版黄历是工具栏 + 内容容器（activity_almanac），宜忌、彭祖百忌、
 *   相冲岁煞、胎神占方、节气逐项成行；此处同序逐行列，日期头大号日数，
 *   左右滑换日（无箭头），点日期头弹底页选日；回今天只在首页月视图。
 * - 原版节日是工具栏 + 头图 + 列表（festivallunar，fastScroll），点条目进
 *   节日详情长文（FestivalDetail）；此处头图换动态取色渐变横幅（不搬原图），
 *   列表按月分组，点条目弹详情底页，再点「查看该日」回首页选中。
 * 除联想账号/广告外不缺项；颜色走 MD 动态取色，节日红为语义色，全圆角。
 */
@Composable
fun AlmanacScreen(
    initialDate: LocalDate,
    onBack: () -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf("almanac") }
    var dateEpoch by rememberSaveable { mutableStateOf(initialDate.toEpochDay()) }
    val date = LocalDate.ofEpochDay(dateEpoch)

    Scaffold(
        modifier = predictiveBackModifier(onBack = onBack),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 原版工具栏：返回 + 标题左对齐；回今天只保留首页月视图一个，此处不放。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text(
                    if (tab == "almanac") "黄历" else "节日",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            // 黄历/节日分段切换（原版为两个独立页，入口合并故用分段页签）。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
            ) {
                SegmentTab("黄历", tab == "almanac", Modifier.weight(1f)) { tab = "almanac" }
                SegmentTab("节日", tab == "festivals", Modifier.weight(1f)) { tab = "festivals" }
            }
            if (tab == "almanac") {
                AlmanacPage(
                    date = date,
                    onShiftDay = { dateEpoch = date.plusDays(it).toEpochDay() },
                    onPickDate = { dateEpoch = it.toEpochDay() },
                )
            } else {
                FestivalPage(
                    year = date.year,
                    onShiftYear = { dateEpoch = date.plusYears(it).toEpochDay() },
                    onPickDate = onPickDate,
                )
            }
        }
    }
}

@Composable
private fun SegmentTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun AlmanacPage(
    date: LocalDate,
    onShiftDay: (Long) -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    val day = remember(date) { Almanac.of(date) }
    val lunarLabel = remember(date) { LunarCalendar.fullLabel(date) }
    val mark = remember(date) { Holidays.mark(date) }
    val festivals = remember(date) { Holidays.festivalsOn(date) }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var dragTotal by remember(date) { mutableStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 原版黄历可左右翻日：整页横滑换日（阈值防误触，纵滚不受影响）。
            .pointerInput(date) {
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragEnd = {
                        when {
                            dragTotal < -120f -> onShiftDay(1)
                            dragTotal > 120f -> onShiftDay(-1)
                        }
                        dragTotal = 0f
                    },
                    onDragCancel = { dragTotal = 0f },
                ) { _, dragAmount -> dragTotal += dragAmount }
            }
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 日期头：大号日数 + 年月星期/农历（原版提醒页大数字头的同款排法）。
        AlmanacCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(role = Role.Button) { showDatePicker = true }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "${date.dayOfMonth}",
                        fontSize = 56.sp,
                        lineHeight = 56.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            "${date.year}年${date.monthValue}月 · " +
                                "星期${CalendarDates.weekdayName(date.dayOfWeek)}",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            lunarLabel,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            "${day.yearPillar}年 ${day.monthPillar}月 ${day.dayPillar}日",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            if (mark != null || festivals.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    mark?.let {
                        AlmanacPill(
                            text = "${it.name} · ${if (it.isRest) "休" else "调休上班"}",
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    for (festival in festivals) {
                        AlmanacPill(
                            text = festival.name,
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        // 宜忌（原版首项）：圆徽 + 词条，宜走动态主色、忌走节日红。
        AlmanacCard {
            YiJiRow("宜", day.yi, MaterialTheme.colorScheme.primary)
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            YiJiRow("忌", day.ji, festivalColor)
        }

        // 逐项成行（原版顺序）：彭祖百忌、相冲岁煞、胎神占方，其余黄历项续列。
        AlmanacCard {
            AlmanacInfoRow("彭祖百忌", day.pengzu.joinToString("；"))
            AlmanacInfoRow("相冲岁煞", "${day.chong} · ${day.sha}")
            AlmanacInfoRow("胎神占方", taishenOf(date))
            AlmanacInfoRow("喜神方位", day.xishen)
            AlmanacInfoRow("生肖", "属${day.zodiac}")
            AlmanacInfoRow("纳音", "年柱${day.yearNayin} · 日柱${day.dayNayin}")
            AlmanacInfoRow(
                "建除黄黑",
                "${day.jianchu}日 · ${day.huanghei}${if (day.isHuangdao) "黄道" else "黑道"}",
            )
            AlmanacInfoRow(
                "节气",
                when {
                    day.solarTerm != null -> "今日${day.solarTerm}"
                    day.nextSolarTerm != null -> {
                        val (name, termDate) = day.nextSolarTerm
                        val days = ChronoUnit.DAYS.between(date, termDate)
                        "距${name}还有 $days 天（${termDate.monthValue}月${termDate.dayOfMonth}日）"
                    }
                    else -> "—"
                },
            )
        }

        // 月相与十二时辰（本地推算，不依赖网络/订阅数据）。
        AlmanacCard {
            val phase = MoonPhase.of(date)
            AlmanacInfoRow("月相", "${phase.label} · 月面照亮 ${phase.illuminationPercent}%")
            AlmanacInfoRow("黄道吉时", Almanac.luckyHours(date).joinToString("、"))
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(
                "十二时辰 · 黄黑道",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (hour in Almanac.hourLuck(date)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        hour.name,
                        fontSize = 14.sp,
                        modifier = Modifier.width(60.dp),
                        color = if (hour.isLucky) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        hour.range,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        hour.god + if (hour.isLucky) " 吉" else "",
                        fontSize = 13.sp,
                        color = if (hour.isLucky) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        Text(
            "宜忌按建除十二神传统口径推算，月相为平均朔望月近似，各家通书说法不一，仅作民俗参考。",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }

    if (showDatePicker) {
        AlmanacDatePickSheet(
            initial = date,
            onDismiss = { showDatePicker = false },
            onPick = onPickDate,
        )
    }
}

@Composable
private fun YiJiRow(label: String, words: List<String>, color: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = color)
        }
        Text(
            words.joinToString("  "),
            fontSize = 16.sp,
            lineHeight = 26.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp, top = 6.dp),
        )
    }
}

@Composable
internal fun AlmanacPill(text: String, container: Color, content: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = content)
    }
}

@Composable
internal fun AlmanacCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            content()
        }
    }
}

@Composable
internal fun AlmanacInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            value,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlmanacDatePickSheet(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli(),
    )
    CalendarBottomSheet(title = "选择日期", onDismiss = onDismiss) {
        DatePicker(state = pickerState, showModeToggle = false)
        SheetActionRow(
            onCancel = onDismiss,
            onConfirm = {
                pickerState.selectedDateMillis?.let { millis ->
                    onPick(
                        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate(),
                    )
                }
                onDismiss()
            },
        )
    }
}
