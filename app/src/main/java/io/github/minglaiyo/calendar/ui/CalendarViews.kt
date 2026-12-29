package io.github.minglaiyo.calendar.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.lunar.LunarDate
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.delay

/**
 * 月格/周表头农历小字缓存（按公历日期）。
 * LunarCalendar.from() 每次构造 ICU ChineseCalendar，月 pager 常驻
 * 3 页 × 42 格、同一天补位/正位重复出现，无缓存时滑月一帧要算几十次。
 * 这里只缓存换算结果（不改 LunarCalendar 本身），LRU 上限约 18 个月格，
 * 滑出再滑回直接命中。除夕判定复用次日的缓存，不再单独换算一次。
 * 只在主线程组合期调用，synchronized 只是防将来误用。
 */
private val lunarCache = object : LinkedHashMap<LocalDate, LunarDate>(256, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<LocalDate, LunarDate>?,
    ): Boolean = size > 768
}

internal fun cachedLunar(date: LocalDate): LunarDate = synchronized(lunarCache) {
    lunarCache.getOrPut(date) { LunarCalendar.from(date) }
}

/** 除夕判定走缓存：明天是正月初一则今天是除夕（与 LunarCalendar.isEve 同义）。 */
internal fun cachedLunarEve(date: LocalDate): Boolean {
    val tomorrow = cachedLunar(date.plusDays(1))
    return tomorrow.month == 1 && tomorrow.day == 1 && !tomorrow.isLeapMonth
}

private const val DAY_MILLIS = 86_400_000L

/**
 * 全天归类，返回名义日期；定时事件返回 null。
 * 订阅日历的节日常是 allDay=false、UTC 午夜起止的整 24 小时事件，
 * 本地看是 08:00 到次日 08:00，旧逻辑按跨天展开成 0–8 / 8–24 两根通栏柱。
 * 这类（及本地午夜起止的整天倍数）一律归全天，名义日按对齐时区算。
 */
internal fun allDayNominalDates(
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

/**
 * 年视图：2 列迷你月卡纵向滚动（3 列时每格太窄，大字体下两位数日期
 * 会被挤到换行竖排）；左右滑/箭头切年，点月份标题进月视图，
 * 点某天选中并进月视图。补位日留空，今天动态主色圆，选中日描边框。
 * 所有日期/星期文字单行不换行，杜绝挤压竖排。
 */
@Composable
fun YearView(
    selectedDate: LocalDate,
    today: LocalDate,
    yearEventDates: Set<LocalDate>,
    firstDayOfWeek: DayOfWeek,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
    onShiftYear: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val year = selectedDate.year
    Column(modifier = modifier.fillMaxWidth()) {
        // 原版整页左右滑切年；滑动区放导航行，年网格保留竖滚，箭头作入口保留。
        var dragX by remember { mutableStateOf(0f) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragEnd = {
                            if (dragX < -80f) onShiftYear(1)
                            if (dragX > 80f) onShiftYear(-1)
                        },
                        onHorizontalDrag = { _, amount -> dragX += amount },
                    )
                }
                .padding(start = 20.dp, end = 8.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 年份已在顶栏大标题显示，这里只留今年标记与切年箭头，不重复。
            if (year == today.year) {
                Text(
                    text = "今年",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onShiftYear(-1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一年",
                )
            }
            IconButton(onClick = { onShiftYear(1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一年",
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(CalendarDates.yearMonths(year), key = { it.toString() }) { month ->
                // 参数收窄到本月：选中日变化时只有新旧两个迷你月重组，
                // 其余 10 个整块跳过（事件日只传本月的日号集合）。
                val eventDays = remember(yearEventDates, month) {
                    yearEventDates
                        .filter { YearMonth.from(it) == month }
                        .mapTo(mutableSetOf()) { it.dayOfMonth }
                }
                MiniMonth(
                    month = month,
                    todayDay = if (month == YearMonth.from(today)) today.dayOfMonth else -1,
                    selectedDay = if (month == YearMonth.from(selectedDate)) {
                        selectedDate.dayOfMonth
                    } else {
                        -1
                    },
                    eventDays = eventDays,
                    firstDayOfWeek = firstDayOfWeek,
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
    todayDay: Int,
    selectedDay: Int,
    eventDays: Set<Int>,
    firstDayOfWeek: DayOfWeek,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val grid = remember(month, firstDayOfWeek) {
        CalendarDates.monthGrid(month, firstDayOfWeek)
    }
    val dark = LocalIsDark.current
    val festivalColor = if (dark) CalendarColors.festivalDark else CalendarColors.festival
    val isCurrentMonth = todayDay > 0
    val isSelectedMonth = selectedDay > 0
    val sectionShape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(sectionShape)
            .background(
                if (isSelectedMonth) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                sectionShape,
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        // 月份标题整行可点进月视图；本月标题走动态主色（不再借节日红）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { onOpenMonth(month) }
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${month.monthValue}月",
                fontSize = 16.sp,
                maxLines = 1,
                softWrap = false,
                fontWeight = FontWeight.Bold,
                color = if (isCurrentMonth) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (isCurrentMonth) {
                Text(
                    text = "本月",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(start = 5.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            for (dayOfWeek in CalendarDates.weekdayHeader(firstDayOfWeek)) {
                Text(
                    text = CalendarDates.weekdayName(dayOfWeek),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = if (dayOfWeek.value >= 6) {
                        festivalColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        for (row in 0 until 6) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val date = grid[row * 7 + col]
                    val inMonth = YearMonth.from(date) == month
                    if (!inMonth) {
                        // 原版迷你月补位留空，不画上下月日期，避免同日多处出现。
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp),
                        )
                        continue
                    }
                    val isToday = date.dayOfMonth == todayDay
                    val isSelected = date.dayOfMonth == selectedDay
                    val shape = RoundedCornerShape(8.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(shape)
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        1.dp,
                                        if (dark) {
                                            CalendarColors.selectedBorderDark
                                        } else {
                                            CalendarColors.selectedBorder
                                        },
                                        shape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable(role = Role.Button) { onSelectDay(date) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .then(
                                    if (isToday) {
                                        Modifier.background(
                                            MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 13.sp,
                                lineHeight = 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = if (isToday) {
                                    FontWeight.ExtraBold
                                } else {
                                    FontWeight.Normal
                                },
                                color = if (isToday) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(
                                    if (date.dayOfMonth in eventDays) {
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

/**
 * 事件搜索页（原版 agenda_list_search_layout + AgendaListView 逻辑）：
 * 顶部返回 + 胶囊搜索框，结果按日分组、日期头粘性吸顶
 * （原版 StickyHeaderListView），组内事件卡（events_card_moto）点进详情。
 * 标题/地点/备注多词 AND，排序沿用仓库层（今后升序、过去降序）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    state: HomeUiState,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(state.searchQuery) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // 语音搜索（原版搜索页语音入口）：走系统识别器，无识别服务时提示不崩。
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) query = spoken
        }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    // 输入防抖 300ms 再查，避免每敲一个字扫一遍三年窗口。
    LaunchedEffect(query) {
        delay(300L)
        onSearch(query)
    }
    Scaffold(
        modifier = predictiveBackModifier(onBack = onBack),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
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
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor =
                            MaterialTheme.colorScheme.outlineVariant,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                )
                TextButton(onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "说出要搜索的事件")
                    }
                    runCatching { voiceLauncher.launch(intent) }.onFailure {
                        Toast.makeText(
                            context,
                            "这台设备没有可用的语音识别服务",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }) { Text("语音") }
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
                    // 按名义日期分组（全天/订阅整天事件同一归类），
                    // 组序与组内序沿用仓库层排序，不二次重排。
                    val grouped = remember(state.searchResults) {
                        state.searchResults.groupBy { event ->
                            allDayNominalDates(event)?.first()
                                ?: Instant.ofEpochMilli(event.beginMillis)
                                    .atZone(ZoneId.systemDefault()).toLocalDate()
                        }
                    }
                    val listState = rememberLazyListState()
                    // 新一轮结果回到顶部，不停在上一轮的滚动位置。
                    LaunchedEffect(state.searchResults) {
                        listState.scrollToItem(0)
                    }
                    Text(
                        text = "共 ${state.searchResults.size} 条",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp),
                    )
                    LazyColumn(
                        state = listState,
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
                        for ((date, events) in grouped) {
                            stickyHeader(key = "search-day-$date") {
                                SearchDayHeader(date = date, today = state.today)
                            }
                            items(
                                events,
                                key = { "search-${it.eventId}-${it.beginMillis}" },
                            ) { event ->
                                EventCard(event, onEventClick = onEventClick)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 搜索结果日期头（原版 agenda_day 分组头逻辑）：日号圆标 + 月日星期，
 * 今天/明天/昨天附相对标签；吸顶时带页面底色圆角底，不透出下层卡片。
 */
@Composable
private fun SearchDayHeader(date: LocalDate, today: LocalDate) {
    val relative = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> null
    }
    val isToday = date == today
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (isToday) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (isToday) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
        Text(
            text = buildString {
                if (date.year != today.year) append("${date.year}年")
                append("${date.monthValue}月${date.dayOfMonth}日")
                append(" 周${CalendarDates.weekdayName(date.dayOfWeek)}")
                if (relative != null) append(" · $relative")
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 10.dp),
        )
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
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                title,
                modifier = Modifier.padding(top = 12.dp),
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

