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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * 黄历页 / 节日页（对齐原版 AlmanacActivity / FestivalLunarActivity 布局思路）：
 * - 原版黄历是工具栏 + 内容容器（activity_almanac），宜忌、彭祖百忌、
 *   相冲岁煞、胎神占方、节气逐项成行；此处同序逐行列，日期头大号日数，
 *   左右滑 / 箭头换日，点日期头弹底页选日，顶栏常驻「回今天」。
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
    val today = LocalDate.now()

    Scaffold(
        modifier = predictiveBackModifier(onBack = onBack),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 原版工具栏：返回 + 标题左对齐；回今天常驻右上（同首页顶栏逻辑）。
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
                if (date != today) {
                    Text(
                        text = "回今天",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable(role = Role.Button) {
                                dateEpoch = today.toEpochDay()
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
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
                IconButton(onClick = { onShiftDay(-1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "前一天",
                    )
                }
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
                IconButton(onClick = { onShiftDay(1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "后一天",
                    )
                }
            }
            if (mark != null || festivals.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    mark?.let {
                        Pill(
                            text = "${it.name} · ${if (it.isRest) "休" else "调休上班"}",
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    for (festival in festivals) {
                        Pill(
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
            InfoRow("彭祖百忌", day.pengzu.joinToString("；"))
            InfoRow("相冲岁煞", "${day.chong} · ${day.sha}")
            InfoRow("胎神占方", taishenOf(date))
            InfoRow("喜神方位", day.xishen)
            InfoRow("生肖纳音", "属${day.zodiac} · ${day.nayin}")
            InfoRow(
                "建除黄黑",
                "${day.jianchu}日 · ${day.huanghei}${if (day.isHuangdao) "黄道" else "黑道"}",
            )
            InfoRow(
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

        Text(
            "宜忌按建除十二神传统口径推算，各家通书说法不一，仅作民俗参考。",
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
private fun Pill(text: String, container: Color, content: Color) {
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
private fun AlmanacCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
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
private fun InfoRow(label: String, value: String) {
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

@Composable
private fun FestivalPage(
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

    LazyColumn(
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
                    .clip(RoundedCornerShape(28.dp))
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onShiftYear(-1) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "上一年",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            "${year}年节日",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                        )
                        IconButton(onClick = { onShiftYear(1) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "下一年",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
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
                            Pill(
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
        shape = RoundedCornerShape(28.dp),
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
            Pill(
                text = festival.kind,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Pill(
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
        InfoRow(
            "日期",
            "${festival.date.year}年${festival.date.monthValue}月" +
                "${festival.date.dayOfMonth}日 · 星期" +
                CalendarDates.weekdayName(festival.date.dayOfWeek),
        )
        InfoRow("农历", LunarCalendar.fullLabel(festival.date))
        Holidays.mark(festival.date)?.let { mark ->
            InfoRow("假期", "${mark.name} · ${if (mark.isRest) "休" else "调休上班"}")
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

private fun taishenOf(date: LocalDate): String =
    taishenTable.getOrElse(Almanac.dayIndex(date)) { "" }
