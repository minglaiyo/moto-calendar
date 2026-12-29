package io.github.minglaiyo.calendar.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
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
import io.github.minglaiyo.calendar.domain.Almanac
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

private val HOUR_HEIGHT = 48.dp
private const val TIME_GUTTER_DP = 44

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

/**
 * 周视图（原版 month_and_week_layout 的 weekpager + AOSP DayView 逻辑）：
 * 顶部周范围行（左右滑/箭头切周）→ 星期/日号/农历表头 → 虚线分隔
 * （原版 XuiDashLightLine）→ 全天行（跨天事件连成一条）→ 时间轴网格。
 * 颜色全走动态取色方案，选中框与月格一致（selectedFill + 描边），无直角。
 */
@Composable
fun WeekView(
    selectedDate: LocalDate,
    today: LocalDate,
    eventsByDate: Map<LocalDate, List<CalendarEvent>>,
    firstDayOfWeek: DayOfWeek,
    showWeekNumber: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    writeGranted: Boolean,
    onSelect: (LocalDate) -> Unit,
    onShiftWeek: (Long) -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    onCreateAt: (LocalDate, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val week = remember(selectedDate, firstDayOfWeek) {
        CalendarDates.weekOf(selectedDate, firstDayOfWeek)
    }
    Column(modifier = modifier.fillMaxWidth()) {
        // 原版周视图靠 weekpager 左右滑切周；滑动区覆盖范围行+表头+全天行，
        // 时间轴保留竖滚。箭头保留作无障碍/可发现入口，不再居中抢大标题层级
        // （年月大标题已在首页顶栏）。
        var dragX by remember { mutableStateOf(0f) }
        Column(
            modifier = Modifier.pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f },
                    onDragEnd = {
                        if (dragX < -80f) onShiftWeek(1)
                        if (dragX > 80f) onShiftWeek(-1)
                    },
                    onHorizontalDrag = { _, amount -> dragX += amount },
                )
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = weekRangeLabel(week.first(), week.last()),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (showWeekNumber) {
                    Text(
                        text = "第${CalendarDates.weekNumber(week.first())}周",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onShiftWeek(-1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "上一周",
                    )
                }
                IconButton(onClick = { onShiftWeek(1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "下一周",
                    )
                }
            }
            // 日期表头：星期 + 日号 + 农历小字，与月格同一套选中/今天逻辑。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 12.dp, bottom = 6.dp),
            ) {
                Spacer(Modifier.width(TIME_GUTTER_DP.dp))
                for (date in week) {
                    WeekHeaderCell(
                        date = date,
                        isToday = date == today,
                        isSelected = date == selectedDate,
                        showLunar = showLunar,
                        showFestival = showFestival,
                        onSelect = onSelect,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            DashedDivider(
                modifier = Modifier.padding(start = 20.dp, end = 20.dp),
            )
            AllDayRow(eventsByDate = eventsByDate, week = week, onEventClick = onEventClick)
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            modifier = Modifier.padding(start = 12.dp, end = 12.dp),
        )
        WeekTimeGrid(
            selectedDate = selectedDate,
            today = today,
            eventsByDate = eventsByDate,
            writeGranted = writeGranted,
            week = week,
            onSelect = onSelect,
            onEventClick = onEventClick,
            onCreateAt = onCreateAt,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WeekHeaderCell(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalIsDark.current
    val festivalColor = if (dark) CalendarColors.festivalDark else CalendarColors.festival
    // 农历小字优先级与月格一致：农历节日 > 节气 > 农历日，开关关掉的来源不显示也不算；
    // 换算走按日期缓存，与月格共享同一份结果。
    val lunarLabel = remember(date, showLunar, showFestival) {
        if (!showLunar && !showFestival) {
            "" to false
        } else {
            val lunar = cachedLunar(date)
            val eve = cachedLunarEve(date)
            val festival = showFestival && LunarCalendar.isFestival(lunar, eve)
            val solarTerm = if (showFestival) Almanac.solarTermOn(date) else null
            val text = when {
                festival -> LunarCalendar.cellLabel(lunar, eve)
                solarTerm != null -> solarTerm
                showLunar -> LunarCalendar.cellLabel(lunar, eve)
                else -> ""
            }
            text to (festival || solarTerm != null)
        }
    }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .padding(horizontal = 2.dp)
            .clip(shape)
            .then(
                if (isSelected) {
                    Modifier
                        .background(
                            color = if (dark) {
                                CalendarColors.selectedFillDark
                            } else {
                                CalendarColors.selectedFill
                            },
                            shape = shape,
                        )
                        .border(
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
        // 今天：动态主色圆底 + onPrimary 字（原版年/周视图的今天标记逻辑），
        // 与选中框叠加时圆在框内，两层含义不混。
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .then(
                    if (isToday) {
                        Modifier.background(MaterialTheme.colorScheme.primary)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                fontSize = 16.sp,
                lineHeight = 18.sp,
                fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (isToday) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
        if (lunarLabel.first.isNotEmpty()) {
            Text(
                text = lunarLabel.first,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (lunarLabel.second) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/** 原版 XuiDashLightLine：圆头虚线分隔，颜色走动态方案的 outlineVariant。 */
@Composable
private fun DashedDivider(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .drawBehind {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(5.dp.toPx(), 5.dp.toPx()),
                    ),
                )
            },
    )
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

private data class AllDaySegment(
    val event: CalendarEvent,
    val startCol: Int,
    val endCol: Int,
    val lane: Int,
)

/**
 * 全天行（原版 AOSP DayView 全天区逻辑）：跨天全天事件连成一条横跨多列，
 * 不在每天重复一枚芯片；同日多条按道（lane）上下排，超出 3 道折叠计数。
 * 归类仍走名义日期：订阅节日这类 08:00 开始的 24 小时事件只在名义日
 * 出现一次，不重复、不进时间轴。
 */
@Composable
private fun AllDayRow(
    eventsByDate: Map<LocalDate, List<CalendarEvent>>,
    week: List<LocalDate>,
    onEventClick: (CalendarEvent) -> Unit,
) {
    val segments = remember(eventsByDate, week) {
        val all = distinctWeekEvents(week.flatMap { eventsByDate[it].orEmpty() })
        val spans = all.mapNotNull { event ->
            val dates = weekAllDayDates(event)?.filter { it in week }
                ?: week.filter { isAllDayOn(event, it) }
            if (dates.isEmpty()) {
                null
            } else {
                Triple(event, week.indexOf(dates.first()), week.indexOf(dates.last()))
            }
        }.sortedWith(
            compareBy<Triple<CalendarEvent, Int, Int>> { it.second }
                .thenByDescending { it.third - it.second }
                .thenBy { it.first.title },
        )
        val laneEnds = mutableListOf<Int>()
        spans.map { (event, startCol, endCol) ->
            val lane = laneEnds.indexOfFirst { laneEnd -> laneEnd < startCol }
            if (lane >= 0) {
                laneEnds[lane] = endCol
                AllDaySegment(event, startCol, endCol, lane)
            } else {
                laneEnds += endCol
                AllDaySegment(event, startCol, endCol, laneEnds.lastIndex)
            }
        }
    }
    if (segments.isEmpty()) return
    val visibleLanes = minOf(3, segments.maxOf { it.lane } + 1)
    val hidden = segments.count { it.lane >= visibleLanes }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 12.dp, top = 6.dp, bottom = 8.dp),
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
        Column(modifier = Modifier.weight(1f)) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((visibleLanes * 22 - 3).dp),
            ) {
                val colWidth = maxWidth / 7
                for (segment in segments.filter { it.lane < visibleLanes }) {
                    val shape = RoundedCornerShape(10.dp)
                    Text(
                        text = segment.event.title,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = eventContentColor(segment.event),
                        modifier = Modifier
                            .offset(
                                x = colWidth * segment.startCol + 2.dp,
                                y = (segment.lane * 22).dp,
                            )
                            .width(colWidth * (segment.endCol - segment.startCol + 1) - 4.dp)
                            .height(19.dp)
                            .clip(shape)
                            .background(eventContainerColor(segment.event), shape)
                            .border(
                                1.dp,
                                eventAccentColor(segment.event).copy(alpha = 0.45f),
                                shape,
                            )
                            .clickable(role = Role.Button) {
                                onEventClick(segment.event)
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
            if (hidden > 0) {
                Text(
                    text = "另有 $hidden 条全天日程",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 3.dp),
                )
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
            // 最短 15 分钟，但 23:46 后开始时 start+15 超过 1440，
            // 直接 coerceIn(start+15, 1440) 会 min>max 抛异常崩周视图；
            // 先把下限钳到 1440 再取 max，晚间短事件贴到午夜为止。
            val rawEnd = ((minOf(event.endMillis, dayEnd) - dayStart) / 60_000L).toInt()
            val end = maxOf(rawEnd, minOf(start + 15, 1440)).coerceAtMost(1440)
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
    selectedDate: LocalDate,
    today: LocalDate,
    eventsByDate: Map<LocalDate, List<CalendarEvent>>,
    writeGranted: Boolean,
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
        val targetHour = if (today in week) {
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
                .padding(end = 12.dp, bottom = 72.dp),
        ) {
            Column(modifier = Modifier.width(TIME_GUTTER_DP.dp)) {
                for (hour in 0 until 24) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HOUR_HEIGHT),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        if (hour > 0) {
                            Text(
                                text = "%02d:00".format(hour),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                    .copy(alpha = 0.75f),
                                modifier = Modifier
                                    .offset(y = (-6).dp)
                                    .padding(end = 8.dp),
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
                    // 选中/今天列淡色底；整点线、半点弱线、列间竖分隔
                    // 按原版时间轴网格画，竖线收圆头。
                    if (date == selectedDate || date == today) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (date == selectedDate) {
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
                    for (hour in 0 until 24) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant
                                .copy(alpha = 0.14f),
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .offset(y = HOUR_HEIGHT * hour + HOUR_HEIGHT / 2),
                        )
                    }
                    if (date != week.first()) {
                        Box(
                            modifier = Modifier
                                .offset(x = (-1).dp, y = 4.dp)
                                .width(1.dp)
                                .height(HOUR_HEIGHT * 24 - 8.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(
                                    MaterialTheme.colorScheme.outlineVariant
                                        .copy(alpha = 0.32f),
                                ),
                        )
                    }
                    // 点空白处选中该日；长按在该小时新建（原版周/日视图逻辑）。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // key 含写权限状态：无权限长按弹授权、授权回来后
                            // 手势闭包必须重建，否则仍走旧的无权限分支。
                            .pointerInput(date, writeGranted) {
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
                    // 按当天事件列表记：整表刷新但当天没变时不重排版。
                    val dayEvents = eventsByDate[date].orEmpty()
                    val placed = remember(dayEvents, date) {
                        placeDayEvents(dayEvents, date)
                    }
                    for (item in placed) {
                        val top = HOUR_HEIGHT * (item.startMinute / 60f)
                        val height = (HOUR_HEIGHT * ((item.endMinute - item.startMinute) / 60f))
                            .coerceAtLeast(22.dp)
                        val shape = RoundedCornerShape(12.dp)
                        Box(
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
                                .clickable(role = Role.Button) { onEventClick(item.event) },
                        ) {
                            // 左侧事件色条：无事件色时走动态主色，圆头胶囊。
                            Box(
                                modifier = Modifier
                                    .offset(x = 3.dp, y = 4.dp)
                                    .width(3.dp)
                                    .height(height - 11.dp)
                                    .clip(RoundedCornerShape(percent = 50))
                                    .background(eventAccentColor(item.event)),
                            )
                            Column(
                                modifier = Modifier.padding(
                                    start = 9.dp,
                                    end = 5.dp,
                                    top = 3.dp,
                                    bottom = 3.dp,
                                ),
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
                                        text = minuteLabel(item.startMinute) +
                                            "–" + minuteLabel(item.endMinute),
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = eventContentColor(item.event)
                                            .copy(alpha = 0.75f),
                                    )
                                }
                                val location = item.event.location
                                if (height >= 72.dp && !location.isNullOrBlank()) {
                                    Text(
                                        text = location,
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = eventContentColor(item.event)
                                            .copy(alpha = 0.75f),
                                    )
                                }
                            }
                        }
                    }
                    if (date == today) {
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

/**
 * 年视图（原版 activity_full_year_by_month 整页 ViewPager + year_grid_layout
 * 12 月网格逻辑）：3 列 × 4 行迷你月平铺在页面底色上，不再每格一张卡；
 * 左右滑/箭头切年，点月份标题进月视图，点某天选中并进月视图。
 * 补位日留空（原版迷你月只画本月日期），今天动态主色圆，选中日描边框。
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
            Text(
                text = "${year}年",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (year == today.year) {
                Text(
                    text = "今年",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(start = 8.dp)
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
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
            .then(
                if (isSelectedMonth) {
                    Modifier.background(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        sectionShape,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 6.dp, vertical = 8.dp),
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
                fontSize = 15.sp,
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
                    fontSize = 9.sp,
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
                                .height(26.dp),
                        )
                        continue
                    }
                    val isToday = date.dayOfMonth == todayDay
                    val isSelected = date.dayOfMonth == selectedDay
                    val shape = RoundedCornerShape(8.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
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
                                .size(18.dp)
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
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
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
                                .size(3.dp)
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
    BackHandler(onBack = onBack)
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
                    // 按名义日期分组（全天/订阅整天事件与周视图同一归类），
                    // 组序与组内序沿用仓库层排序，不二次重排。
                    val grouped = remember(state.searchResults) {
                        state.searchResults.groupBy { event ->
                            weekAllDayDates(event)?.first()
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

