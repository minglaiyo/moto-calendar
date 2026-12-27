package io.github.minglaiyo.calendar.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private const val PAGER_PAGES = 481
private const val PAGER_INITIAL = 240

/**
 * 主界面（仿原版 AllInOne 布局思路）：顶栏年月 + 回今天，
 * 月视图（左右滑月）/折叠周条，拖拽把手切换，下方议程列表，右下 FAB。
 */
@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }

    // 只自动弹一次授权：拒绝后旋转/重建不再反复弹（议程卡片里仍可手动授权）。
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!state.permissionGranted && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
        }
    }

    val baseMonth = viewModel.baseMonth
    val pagerState = rememberPagerState(
        initialPage = PAGER_INITIAL,
        pageCount = { PAGER_PAGES },
    )

    // 滑月落定后同步可见月（用 settledPage，动画途经页不误触发）。
    // drop(1) 丢掉订阅时的初始页：旋转重建后初始页不是用户滑出来的，
    // 不能拿它把可见月重置回原点月。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.drop(1).collect { page ->
            viewModel.onVisibleMonthChanged(baseMonth.plusMonths((page - PAGER_INITIAL).toLong()))
        }
    }
    // 选中日跳月（回今天/议程点选）时把 pager 带过去。
    // 折叠时 pager 不在组合里，先不滚，展开时本 effect 因 collapsed 变化重跑再对齐。
    LaunchedEffect(state.visibleMonth, state.collapsed) {
        if (state.collapsed) return@LaunchedEffect
        val target = PAGER_INITIAL +
            (state.visibleMonth.year - baseMonth.year) * 12 +
            (state.visibleMonth.monthValue - baseMonth.monthValue)
        if (target in 0 until PAGER_PAGES && pagerState.settledPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    scope.launch {
                        snackbarHostState.showSnackbar("新建事件在下一阶段")
                    }
                },
                containerColor = CalendarColors.accent,
                contentColor = CalendarColors.onAccent,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新建事件")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TopBar(
                state = state,
                onToday = viewModel::goToday,
                onToggleCollapsed = viewModel::toggleCollapsed,
            )
            WeekdayHeader()
            AnimatedVisibility(visible = !state.collapsed) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val month = baseMonth.plusMonths((page - PAGER_INITIAL).toLong())
                    MonthGrid(
                        month = month,
                        state = state,
                        onSelect = viewModel::selectDate,
                    )
                }
            }
            AnimatedVisibility(visible = state.collapsed) {
                WeekStrip(
                    state = state,
                    onSelect = viewModel::selectDate,
                    onShiftWeek = viewModel::shiftWeek,
                )
            }
            CollapseHandle(
                collapsed = state.collapsed,
                onToggle = viewModel::toggleCollapsed,
            )
            Agenda(
                state = state,
                onRequestPermission = {
                    permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TopBar(
    state: HomeUiState,
    onToday: () -> Unit,
    onToggleCollapsed: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${state.visibleMonth.year}年${state.visibleMonth.monthValue}月",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            if (state.selectedDate != state.today) {
                TextButton(onClick = onToday) { Text("今天") }
            }
            IconButton(onClick = onToggleCollapsed) {
                Icon(
                    imageVector = if (state.collapsed) {
                        Icons.Filled.KeyboardArrowDown
                    } else {
                        Icons.Filled.KeyboardArrowUp
                    },
                    contentDescription = if (state.collapsed) "展开月视图" else "折叠为周条",
                )
            }
        }
        val selected = state.selectedDate
        Text(
            text = "${selected.monthValue}月${selected.dayOfMonth}日 " +
                "周${CalendarDates.weekdayName(selected.dayOfWeek)} · " +
                LunarCalendar.fullLabel(selected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WeekdayHeader() {
    val festivalColor = if (isSystemInDarkTheme()) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        for (dayOfWeek in CalendarDates.weekdayHeader()) {
            val weekend = dayOfWeek.value >= 6
            Text(
                text = CalendarDates.weekdayName(dayOfWeek),
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = if (weekend) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    state: HomeUiState,
    onSelect: (LocalDate) -> Unit,
) {
    val grid = remember(month) { CalendarDates.monthGrid(month) }
    Column(modifier = Modifier.padding(horizontal = 8.dp)) {
        for (row in 0 until 6) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val date = grid[row * 7 + col]
                    DayCell(
                        date = date,
                        inMonth = YearMonth.from(date) == month,
                        state = state,
                        onSelect = onSelect,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekStrip(
    state: HomeUiState,
    onSelect: (LocalDate) -> Unit,
    onShiftWeek: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onShiftWeek(-1) }) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "上一周",
            )
        }
        for (date in CalendarDates.weekOf(state.selectedDate)) {
            DayCell(
                date = date,
                inMonth = true,
                state = state,
                onSelect = onSelect,
                modifier = Modifier.weight(1f),
            )
        }
        IconButton(onClick = { onShiftWeek(1) }) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "下一周",
            )
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    inMonth: Boolean,
    state: HomeUiState,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isToday = date == state.today
    val isSelected = date == state.selectedDate
    val lunar = remember(date) { LunarCalendar.from(date) }
    val eve = remember(date) { LunarCalendar.isEve(date) }
    val festival = LunarCalendar.isFestival(lunar, eve)
    val events = state.eventsByDate[date].orEmpty()
    val festivalColor = if (isSystemInDarkTheme()) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }

    Column(
        modifier = modifier
            .height(56.dp)
            .alpha(if (inMonth) 1f else 0.35f)
            .clickable(role = Role.Button) { onSelect(date) }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isToday -> CalendarColors.accent
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        else -> Color.Transparent
                    },
                )
                .then(
                    if (isSelected && !isToday) {
                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = date.dayOfMonth.toString(),
                    fontSize = 16.sp,
                    lineHeight = 17.sp,
                    fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        isToday -> CalendarColors.onAccent
                        CalendarDates.isWeekend(date) -> festivalColor
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = LunarCalendar.cellLabel(lunar, eve),
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    maxLines = 1,
                    color = when {
                        festival -> festivalColor
                        isToday -> CalendarColors.onAccent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Row(
            modifier = Modifier
                .height(6.dp)
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (event in events.take(3)) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(
                            event.color?.let { Color(it) }
                                ?: MaterialTheme.colorScheme.primary,
                        ),
                )
            }
        }
    }
}

@Composable
private fun CollapseHandle(collapsed: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = if (collapsed) "展开月视图" else "折叠为周条",
                role = Role.Button,
                onClick = onToggle,
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Agenda(
    state: HomeUiState,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val days = remember(state.selectedDate, state.eventsByDate) {
        (0..45).map { state.selectedDate.plusDays(it.toLong()) }
            .filter { it == state.selectedDate || !state.eventsByDate[it].isNullOrEmpty() }
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 88.dp),
    ) {
        if (!state.permissionGranted) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "未授权读取日历",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "授权后月格圆点与议程会显示系统日历里的事件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Button(onClick = onRequestPermission) { Text("授权") }
                    }
                }
            }
        }
        items(days, key = { it.toEpochDay() }) { date ->
            AgendaDay(date = date, state = state)
        }
    }
}

@Composable
private fun AgendaDay(date: LocalDate, state: HomeUiState) {
    val events = state.eventsByDate[date].orEmpty()
    val isToday = date == state.today
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${date.monthValue}月${date.dayOfMonth}日",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isToday) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "周${CalendarDates.weekdayName(date.dayOfWeek)} · " +
                    LunarCalendar.fullLabel(date) +
                    if (isToday) " · 今天" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (events.isEmpty()) {
            Text(
                "暂无日程",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            for (event in events) {
                EventRow(event)
            }
        }
    }
}

@Composable
private fun EventRow(event: CalendarEvent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    event.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary,
                ),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                event.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = listOfNotNull(
                eventTimeLabel(event),
                event.location,
            ).joinToString(" · ")
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun eventTimeLabel(event: CalendarEvent): String {
    if (event.allDay) return "全天"
    val zone = ZoneId.systemDefault()
    val begin = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
    val end = Instant.ofEpochMilli(event.endMillis).atZone(zone)
    return if (begin.toLocalDate() == end.toLocalDate()) {
        "${begin.format(timeFormatter)}–${end.format(timeFormatter)}"
    } else {
        "${begin.monthValue}月${begin.dayOfMonth}日 ${begin.format(timeFormatter)} 起"
    }
}
