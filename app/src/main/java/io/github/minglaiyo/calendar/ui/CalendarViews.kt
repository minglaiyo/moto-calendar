package io.github.minglaiyo.calendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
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
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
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
                .padding(end = 12.dp, bottom = 6.dp),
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
                                    color = if (LocalIsDark.current) {
                                        CalendarColors.selectedFillDark
                                    } else {
                                        CalendarColors.selectedFill
                                    },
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
                        color = if (CalendarDates.isWeekend(date)) {
                            festivalColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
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
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        AllDayRow(state = state, week = week, onEventClick = onEventClick)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        WeekTimeGrid(
            state = state,
            week = week,
            onSelect = onSelect,
            onEventClick = onEventClick,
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
    val byDate = week.associateWith { date ->
        state.eventsByDate[date].orEmpty().filter { event -> isAllDayOn(event, date) }
    }
    if (byDate.values.all { it.isEmpty() }) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 12.dp, bottom = 6.dp),
    ) {
        Text(
            text = "全天",
            modifier = Modifier.width(TIME_GUTTER_DP.dp),
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (date in week) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 1.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (event in byDate[date].orEmpty().take(3)) {
                    val shape = RoundedCornerShape(6.dp)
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
                            .clickable(role = Role.Button) { onEventClick(event) }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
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

/** 全天事件，或定时但整天被占满的跨天事件，在周视图里进全天行。 */
private fun isAllDayOn(event: CalendarEvent, date: LocalDate): Boolean {
    if (event.allDay) return true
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
    val spans = events
        .filter { event -> !isAllDayOn(event, date) }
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
                .padding(end = 12.dp),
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    // 列分隔线与整点线。
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                    for (hour in 1 until 24) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.offset(y = HOUR_HEIGHT * hour),
                        )
                    }
                    // 点空白处选中该日。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(role = Role.Button) { onSelect(date) },
                    )
                    val placed = remember(state.eventsByDate, date) {
                        placeDayEvents(state.eventsByDate[date].orEmpty(), date)
                    }
                    for (item in placed) {
                        val top = HOUR_HEIGHT * (item.startMinute / 60f)
                        val height = (HOUR_HEIGHT * ((item.endMinute - item.startMinute) / 60f))
                            .coerceAtLeast(22.dp)
                        val shape = RoundedCornerShape(8.dp)
                        Column(
                            modifier = Modifier
                                .offset(
                                    x = maxWidth * (item.lane.toFloat() / item.lanes) + 1.dp,
                                    y = top + 1.dp,
                                )
                                .width(maxWidth / item.lanes - 2.dp)
                                .height(height - 2.dp)
                                .clip(shape)
                                .background(eventContainerColor(item.event), shape)
                                .clickable(role = Role.Button) { onEventClick(item.event) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = item.event.title,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                color = eventContentColor(item.event),
                            )
                            if (height >= 44.dp) {
                                Text(
                                    text = minuteLabel(item.startMinute),
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    color = eventContentColor(item.event),
                                )
                            }
                        }
                    }
                    if (date == state.today) {
                        val nowMinute = now.hour * 60 + now.minute
                        Box(
                            modifier = Modifier
                                .offset(y = HOUR_HEIGHT * (nowMinute / 60f))
                                .fillMaxWidth()
                                .height(2.dp)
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
private fun eventContainerColor(event: CalendarEvent): Color =
    event.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primaryContainer

@Composable
private fun eventContentColor(event: CalendarEvent): Color {
    val argb = event.color ?: return MaterialTheme.colorScheme.onPrimaryContainer
    val red = (argb shr 16) and 0xFF
    val green = (argb shr 8) and 0xFF
    val blue = argb and 0xFF
    val luminance = (0.299 * red + 0.587 * green + 0.114 * blue) / 255.0
    return if (luminance > 0.6) Color(0xFF26241F) else Color.White
}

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
                    state = state,
                    settings = settings,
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
    state: HomeUiState,
    settings: AppSettings,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val grid = remember(month, settings.firstDayOfWeek) {
        CalendarDates.monthGrid(month, settings.firstDayOfWeek)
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
                color = if (month == YearMonth.from(state.today)) {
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
                for (dayOfWeek in CalendarDates.weekdayHeader(settings.firstDayOfWeek)) {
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
                        val isToday = date == state.today
                        val isSelected = date == state.selectedDate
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
                                        if (inMonth && date in state.yearEventDates) {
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

