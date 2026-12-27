package io.github.minglaiyo.calendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.delay

private val HOUR_HEIGHT = 48.dp
private const val TIME_GUTTER_DP = 44

/** 周视图：7 列时间轴（全天行 + 0–23 时网格 + 当前时间线），左右按钮切周。 */
@Composable
fun WeekView(
    state: HomeUiState,
    settings: AppSettings,
    onSelect: (LocalDate) -> Unit,
    onShiftWeek: (Long) -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    onCreateAt: (LocalDate, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val week = remember(state.selectedDate, settings.firstDayOfWeek) {
        CalendarDates.weekOf(state.selectedDate, settings.firstDayOfWeek)
    }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        // 原版周视图左右滑切周（表头区滑动，时间轴保留竖滚）。
        var dragX by remember { mutableStateOf(0f) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragEnd = {
                            if (dragX < -80f) onShiftWeek(1)
                            if (dragX > 80f) onShiftWeek(-1)
                        },
                        onHorizontalDrag = { _, amount -> dragX += amount },
                    )
                }
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onShiftWeek(-1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一周",
                )
            }
            Text(
                text = weekRangeLabel(week.first(), week.last()) +
                    if (settings.showWeekNumber) {
                        " · 第${CalendarDates.weekNumber(week.first())}周"
                    } else {
                        ""
                    },
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(onClick = { onShiftWeek(1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一周",
                )
            }
        }
        // 日期表头：星期 + 日号，选中日圆角框，今天加粗。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp, bottom = 6.dp),
        ) {
            Spacer(Modifier.width(TIME_GUTTER_DP.dp))
            for (date in week) {
                val selected = date == state.selectedDate
                val shape = RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp)
                        .clip(shape)
                        .then(
                            if (selected) {
                                Modifier.background(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = shape,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable(role = Role.Button) { onSelect(date) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = CalendarDates.weekdayName(date.dayOfWeek),
                        fontSize = 12.sp,
                        color = when {
                            selected -> MaterialTheme.colorScheme.onPrimaryContainer
                            CalendarDates.isWeekend(date) -> festivalColor
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = date.dayOfMonth.toString(),
                        fontSize = 17.sp,
                        fontWeight = if (date == state.today) {
                            FontWeight.ExtraBold
                        } else {
                            FontWeight.Medium
                        },
                        color = when {
                            selected -> MaterialTheme.colorScheme.onPrimaryContainer
                            date == state.today -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
        AllDayRow(state = state, week = week, onEventClick = onEventClick)
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        WeekTimeGrid(
            state = state,
            week = week,
            onSelect = onSelect,
            onEventClick = onEventClick,
            onCreateAt = onCreateAt,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun weekRangeLabel(first: LocalDate, last: LocalDate): String =
    if (first.year == last.year && first.month == last.month) {
        "${first.monthValue}月${first.dayOfMonth}日–${last.dayOfMonth}日"
    } else if (first.year == last.year) {
        "${first.monthValue}月${first.dayOfMonth}日–${last.monthValue}月${last.dayOfMonth}日"
    } else {
        "${first.year}年${first.monthValue}月${first.dayOfMonth}日–" +
            "${last.year}年${last.monthValue}月${last.dayOfMonth}日"
    }

@Composable
private fun AllDayRow(
    state: HomeUiState,
    week: List<LocalDate>,
    onEventClick: (CalendarEvent) -> Unit,
) {
    // 从整周事件里按名义日期归位：订阅节日这类 08:00 开始的 24 小时事件
    // 在 eventsByDate 里横跨两天，只在名义日出现一次，不重复、不进时间轴。
    val byDate = remember(state.eventsByDate, week) {
        val map = week.associateWith { mutableListOf<CalendarEvent>() }
        val all = distinctWeekEvents(week.flatMap { state.eventsByDate[it].orEmpty() })
        for (event in all) {
            val nominal = weekAllDayDates(event)
            if (nominal != null) {
                for (date in nominal) map[date]?.add(event)
            } else {
                for (date in week) {
                    if (isAllDayOn(event, date)) map[date]?.add(event)
                }
            }
        }
        map
    }
    if (byDate.values.all { it.isEmpty() }) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 6.dp, top = 2.dp, bottom = 8.dp),
    ) {
        Text(
            text = "全天",
            modifier = Modifier
                .width(TIME_GUTTER_DP.dp)
                .padding(top = 3.dp),
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (date in week) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                for (event in byDate[date].orEmpty().take(3)) {
                    val shape = RoundedCornerShape(10.dp)
                    Text(
                        text = event.title,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = eventContentColor(event),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(eventContainerColor(event), shape)
                            .border(1.dp, eventAccentColor(event).copy(alpha = 0.45f), shape)
                            .clickable(role = Role.Button) { onEventClick(event) }
                            .padding(horizontal = 5.dp, vertical = 3.dp),
                    )
                }
                val extra = byDate[date].orEmpty().size - 3
                if (extra > 0) {
                    Text(
                        text = "+$extra",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private const val DAY_MILLIS = 86_400_000L

/**
 * 周视图全天归类，返回名义日期；定时事件返回 null（进时间轴）。
 * 订阅日历的节日常是 allDay=false、UTC 午夜起止的整 24 小时事件，
 * 本地看是 08:00 到次日 08:00，旧逻辑按跨天展开成 0–8 / 8–24 两根通栏柱。
 * 这类（及本地午夜起止的整天倍数）一律归全天行，名义日按对齐时区算。
 */
internal fun weekAllDayDates(
    event: CalendarEvent,
    zone: ZoneId = ZoneId.systemDefault(),
): List<LocalDate>? {
    if (event.allDay) return event.dates(zone)
    val duration = event.endMillis - event.beginMillis
    if (duration <= 0L) return null
    val beginUtc = Instant.ofEpochMilli(event.beginMillis).atZone(ZoneOffset.UTC)
    val endUtc = Instant.ofEpochMilli(event.endMillis).atZone(ZoneOffset.UTC)
    if (duration % DAY_MILLIS == 0L && beginUtc.toLocalTime() == LocalTime.MIDNIGHT) {
        val days = (duration / DAY_MILLIS).toInt().coerceIn(1, 62)
        return (0 until days).map { beginUtc.toLocalDate().plusDays(it.toLong()) }
    }
    val beginLocal = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
    val endLocal = Instant.ofEpochMilli(event.endMillis).atZone(zone)
    if (beginLocal.toLocalTime() == LocalTime.MIDNIGHT &&
        endLocal.toLocalTime() == LocalTime.MIDNIGHT &&
        endLocal.toLocalDate().isAfter(beginLocal.toLocalDate())
    ) {
        val days = java.time.temporal.ChronoUnit.DAYS
            .between(beginLocal.toLocalDate(), endLocal.toLocalDate())
            .toInt().coerceIn(1, 62)
        return (0 until days).map { beginLocal.toLocalDate().plusDays(it.toLong()) }
    }
    return null
}

/** 同名同起止的重复订阅在周视图只画一次。 */
internal fun distinctWeekEvents(events: List<CalendarEvent>): List<CalendarEvent> =
    events.distinctBy { listOf(it.title, it.beginMillis, it.endMillis, it.allDay) }

/** 全天事件，或定时但整天被占满的跨天事件，在周视图里进全天行。 */
private fun isAllDayOn(event: CalendarEvent, date: LocalDate): Boolean {
    weekAllDayDates(event)?.let { return date in it }
    val zone = ZoneId.systemDefault()
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return event.beginMillis <= dayStart && event.endMillis >= dayEnd
}

private data class PlacedEvent(
    val event: CalendarEvent,
    val startMinute: Int,
    val endMinute: Int,
    val lane: Int,
    val lanes: Int,
)

/** 一天内定时事件排版：按重叠簇分栏，互不重叠的事件占满列宽。 */
private fun placeDayEvents(events: List<CalendarEvent>, date: LocalDate): List<PlacedEvent> {
    val zone = ZoneId.systemDefault()
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val spans = distinctWeekEvents(events)
        .filter { event -> weekAllDayDates(event) == null && !isAllDayOn(event, date) }
        .map { event ->
            val start = ((maxOf(event.beginMillis, dayStart) - dayStart) / 60_000L)
                .toInt().coerceIn(0, 1439)
            val end = ((minOf(event.endMillis, dayEnd) - dayStart) / 60_000L)
                .toInt().coerceIn(start + 15, 1440)
            Triple(event, start, end)
        }
        .sortedWith(compareBy({ it.second }, { it.third }))
    val placed = mutableListOf<PlacedEvent>()
    var cluster = mutableListOf<Triple<CalendarEvent, Int, Int>>()
    var clusterEnd = -1
    fun flushCluster() {
        if (cluster.isEmpty()) return
        val laneEnds = mutableListOf<Int>()
        val lanesOf = cluster.map { (_, start, end) ->
            val lane = laneEnds.indexOfFirst { laneEnd -> laneEnd <= start }
            if (lane >= 0) {
                laneEnds[lane] = end
                lane
            } else {
                laneEnds += end
                laneEnds.lastIndex
            }
        }
        cluster.forEachIndexed { index, (event, start, end) ->
            placed += PlacedEvent(event, start, end, lanesOf[index], laneEnds.size)
        }
        cluster = mutableListOf()
        clusterEnd = -1
    }
    for (span in spans) {
        if (cluster.isNotEmpty() && span.second >= clusterEnd) flushCluster()
        cluster += span
        clusterEnd = maxOf(clusterEnd, span.third)
    }
    flushCluster()
    return placed
}

@Composable
private fun WeekTimeGrid(
    state: HomeUiState,
    week: List<LocalDate>,
    onSelect: (LocalDate) -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    onCreateAt: (LocalDate, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    // 首次进入滚到早上 7 点附近（今天在本周时滚到当前时间前一小时）。
    LaunchedEffect(Unit) {
        val targetHour = if (state.today in week) {
            (LocalTime.now().hour - 1).coerceIn(0, 23)
        } else {
            7
        }
        with(density) { scrollState.scrollTo((HOUR_HEIGHT * targetHour).roundToPx()) }
    }
    // 当前时间线每分钟刷新。
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            now = LocalTime.now()
        }
    }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp, bottom = 72.dp),
        ) {
            Column(modifier = Modifier.width(TIME_GUTTER_DP.dp)) {
                for (hour in 0 until 24) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HOUR_HEIGHT),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        if (hour > 0) {
                            Text(
                                text = "%02d:00".format(hour),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier.offset(y = (-6).dp),
                            )
                        }
                    }
                }
            }
            for (date in week) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .height(HOUR_HEIGHT * 24),
                ) {
                    // 选中/今天列淡色底 + 弱整点线，不画竖线网格。
                    if (date == state.selectedDate || date == state.today) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (date == state.selectedDate) {
                                        MaterialTheme.colorScheme.primaryContainer
                                            .copy(alpha = 0.22f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                            .copy(alpha = 0.35f)
                                    },
                                ),
                        )
                    }
                    for (hour in 1 until 24) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant
                                .copy(alpha = 0.32f),
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .offset(y = HOUR_HEIGHT * hour),
                        )
                    }
                    // 点空白处选中该日；长按在该小时新建（原版周/日视图逻辑）。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(date) {
                                detectTapGestures(
                                    onTap = { onSelect(date) },
                                    onLongPress = { offset ->
                                        val hour = (offset.y / size.height * 24)
                                            .toInt().coerceIn(0, 23)
                                        onCreateAt(date, hour)
                                    },
                                )
                            },
                    )
                    val placed = remember(state.eventsByDate, date) {
                        placeDayEvents(state.eventsByDate[date].orEmpty(), date)
                    }
                    for (item in placed) {
                        val top = HOUR_HEIGHT * (item.startMinute / 60f)
                        val height = (HOUR_HEIGHT * ((item.endMinute - item.startMinute) / 60f))
                            .coerceAtLeast(22.dp)
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .offset(
                                    x = maxWidth * (item.lane.toFloat() / item.lanes) + 2.dp,
                                    y = top + 1.dp,
                                )
                                .width(maxWidth / item.lanes - 4.dp)
                                .height(height - 3.dp)
                                .clip(shape)
                                .background(eventContainerColor(item.event), shape)
                                .border(
                                    1.dp,
                                    eventAccentColor(item.event).copy(alpha = 0.45f),
                                    shape,
                                )
                                .clickable(role = Role.Button) { onEventClick(item.event) }
                                .padding(horizontal = 5.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = item.event.title,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (height >= 44.dp) 3 else 1,
                                overflow = TextOverflow.Ellipsis,
                                color = eventContentColor(item.event),
                            )
                            if (height >= 44.dp) {
                                Text(
                                    text = minuteLabel(item.startMinute),
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    color = eventContentColor(item.event)
                                        .copy(alpha = 0.75f),
                                )
                            }
                        }
                    }
                    if (date == state.today) {
                        val nowMinute = now.hour * 60 + now.minute
                        Box(
                            modifier = Modifier
                                .offset(y = HOUR_HEIGHT * (nowMinute / 60f) - 1.dp)
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(festivalColor),
                        )
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = 1.dp,
                                    y = HOUR_HEIGHT * (nowMinute / 60f) - 3.dp,
                                )
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(festivalColor),
                        )
                    }
                }
            }
        }
    }
}

private fun minuteLabel(minuteOfDay: Int): String =
    "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

@Composable
private fun eventAccentColor(event: CalendarEvent): Color =
    event.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary

/** 淡色事件块：事件色/动态主色降透明度，跟全站卡片风格走，不再整块饱和色。 */
@Composable
private fun eventContainerColor(event: CalendarEvent): Color =
    if (event.color != null) {
        Color(event.color).copy(alpha = if (LocalIsDark.current) 0.30f else 0.20f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    }

@Composable
private fun eventContentColor(event: CalendarEvent): Color =
    MaterialTheme.colorScheme.onSurface

/** 年视图：12 个迷你月卡（3 列），点月份标题进月视图，点某天选中并进月视图。 */
@Composable
fun YearView(
    state: HomeUiState,
    settings: AppSettings,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
    onShiftYear: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val year = state.selectedDate.year
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onShiftYear(-1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一年",
                )
            }
            Text(
                text = "${year}年",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(onClick = { onShiftYear(1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一年",
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(CalendarDates.yearMonths(year), key = { it.toString() }) { month ->
                MiniMonth(
                    month = month,
                    today = state.today,
                    selectedDate = state.selectedDate,
                    yearEventDates = state.yearEventDates,
                    firstDayOfWeek = settings.firstDayOfWeek,
                    onSelectDay = onSelectDay,
                    onOpenMonth = onOpenMonth,
                )
            }
        }
    }
}

@Composable
private fun MiniMonth(
    month: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    yearEventDates: Set<LocalDate>,
    firstDayOfWeek: java.time.DayOfWeek,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val grid = remember(month, firstDayOfWeek) {
        CalendarDates.monthGrid(month, firstDayOfWeek)
    }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(
                text = "${month.monthValue}月",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (month == YearMonth.from(today)) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { onOpenMonth(month) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                for (dayOfWeek in CalendarDates.weekdayHeader(firstDayOfWeek)) {
                    Text(
                        text = CalendarDates.weekdayName(dayOfWeek),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            for (row in 0 until 6) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (col in 0 until 7) {
                        val date = grid[row * 7 + col]
                        val inMonth = YearMonth.from(date) == month
                        val isToday = date == today
                        val isSelected = date == selectedDate
                        val shape = RoundedCornerShape(6.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                                .alpha(if (inMonth) 1f else 0.3f)
                                .clip(shape)
                                .then(
                                    when {
                                        isToday -> Modifier.background(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            shape,
                                        )
                                        isSelected -> Modifier.border(
                                            1.dp,
                                            if (LocalIsDark.current) {
                                                CalendarColors.selectedBorderDark
                                            } else {
                                                CalendarColors.selectedBorder
                                            },
                                            shape,
                                        )
                                        else -> Modifier
                                    },
                                )
                                .clickable(enabled = inMonth, role = Role.Button) {
                                    onSelectDay(date)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (isToday) {
                                    FontWeight.ExtraBold
                                } else {
                                    FontWeight.Normal
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Box(
                                modifier = Modifier
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (inMonth && date in yearEventDates) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            Color.Transparent
                                        },
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 事件搜索页：标题/地点/备注多词 AND，结果点进详情。 */
@Composable
fun SearchScreen(
    state: HomeUiState,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
) {
    BackHandler(onBack = onBack)
    var query by rememberSaveable { mutableStateOf(state.searchQuery) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    // 输入防抖 300ms 再查，避免每敲一个字扫一遍三年窗口。
    LaunchedEffect(query) {
        delay(300L)
        onSearch(query)
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    placeholder = { Text("搜索标题 / 地点 / 备注") },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "清空")
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(percent = 50),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                )
            }
            when {
                !state.permissionGranted -> {
                    SearchHintCard(
                        title = "未授权读取日历",
                        body = "授权后才能搜索系统日历里的事件。",
                        actionLabel = "授权",
                        onAction = onRequestPermission,
                    )
                }
                query.isBlank() -> {
                    SearchHintCard(
                        title = "搜索事件",
                        body = "按标题、地点或备注搜索，多词同时匹配；" +
                            "重复事件只显示离今天最近的一次。",
                    )
                }
                state.searching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                state.searchResults.isEmpty() -> {
                    SearchHintCard(
                        title = "没有找到",
                        body = "近一年到未来两年内没有匹配「${query.trim()}」的事件。",
                    )
                }
                else -> {
                    Text(
                        text = "共 ${state.searchResults.size} 条",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 8.dp,
                            bottom = 32.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            state.searchResults,
                            key = { it.eventId to it.beginMillis },
                        ) { event ->
                            EventCard(event, onClick = { onEventClick(event) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHintCard(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(percent = 50),
                ) { Text(actionLabel) }
            }
        }
    }
}

