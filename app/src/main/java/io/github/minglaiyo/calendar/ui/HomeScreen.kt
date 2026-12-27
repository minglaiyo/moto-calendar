package io.github.minglaiyo.calendar.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import io.github.minglaiyo.calendar.widget.WidgetUpdater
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
fun HomeScreen(
    viewModel: HomeViewModel = viewModel(),
    eventViewModel: EventViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by SettingsStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // 页面导航：home / detail / editor（eventId<0 表示新建）。
    var screen by rememberSaveable { mutableStateOf("home") }
    // 详情返回去向：home / search（从搜索点进详情，返回回搜索结果）。
    var detailReturnTo by rememberSaveable { mutableStateOf("home") }
    var detailEventId by rememberSaveable { mutableStateOf(-1L) }
    var detailBeginMillis by rememberSaveable { mutableStateOf(0L) }
    var detailEndMillis by rememberSaveable { mutableStateOf(0L) }
    var editorSession by rememberSaveable { mutableStateOf(0) }
    // 等写权限批下来再执行的动作：new / edit / delete。
    var pendingWriteAction by rememberSaveable { mutableStateOf<String?>(null) }

    fun openEditorNew() {
        detailEventId = -1L
        editorSession++
        eventViewModel.prepareNewDraft(state.selectedDate)
        screen = "editor"
    }
    fun openEditorExisting(eventId: Long) {
        editorSession++
        eventViewModel.prepareEditDraft(eventId)
        screen = "editor"
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val read = result[Manifest.permission.READ_CALENDAR] == true ||
            state.permissionGranted
        val write = result[Manifest.permission.WRITE_CALENDAR] == true ||
            state.writeGranted
        viewModel.onPermissionResult(read, write)
        val pending = pendingWriteAction
        pendingWriteAction = null
        if (write && pending != null) {
            when (pending) {
                "new" -> openEditorNew()
                "edit" -> openEditorExisting(detailEventId)
                // delete 在详情页再点一次确认，避免授权回来直接删。
                "delete" -> Unit
            }
        } else if (!write && pending != null && screen == "home") {
            // 详情页没有 SnackbarHost，排队会在回首页时冒出过期提示，故只在首页弹。
            scope.launch { snackbarHostState.showSnackbar("未授权写入日历") }
        }
    }
    fun requestPermissions() {
        permissionLauncher.launch(
            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
        )
    }
    fun requestWrite(action: String) {
        pendingWriteAction = action
        requestPermissions()
    }

    // 只自动弹一次授权：拒绝后旋转/重建不再反复弹（议程卡片里仍可手动授权）。
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!state.permissionGranted && !permissionRequested) {
            permissionRequested = true
            requestPermissions()
        }
    }

    when (screen) {
        "detail" -> {
            EventDetailScreen(
                eventId = detailEventId,
                instanceBeginMillis = detailBeginMillis,
                instanceEndMillis = detailEndMillis,
                viewModel = eventViewModel,
                onBack = { screen = detailReturnTo },
                onEdit = { openEditorExisting(it) },
                onDeleted = {
                    screen = detailReturnTo
                    viewModel.refresh()
                    WidgetUpdater.refreshAll(context)
                    if (detailReturnTo == "search") {
                        viewModel.search(state.searchQuery)
                    } else {
                        scope.launch { snackbarHostState.showSnackbar("已删除") }
                    }
                },
                onRequestWrite = { requestWrite(it) },
                writeGranted = state.writeGranted,
            )
            return
        }
        "editor" -> {
            // 进程死亡恢复到编辑器但草稿没恢复出来（如加载中被杀）时重新准备，
            // 不留死页；有恢复草稿/正在加载/已报错则不动。
            LaunchedEffect(Unit) {
                val eventState = eventViewModel.uiState.value
                if (eventState.editorDraft == null && !eventState.loading &&
                    eventState.error == null
                ) {
                    if (detailEventId > 0) {
                        eventViewModel.prepareEditDraft(detailEventId)
                    } else {
                        eventViewModel.prepareNewDraft(state.selectedDate)
                    }
                }
            }
            EventEditorScreen(
                sessionKey = editorSession,
                viewModel = eventViewModel,
                onBack = {
                    eventViewModel.clearEditorDraft()
                    screen = if (detailEventId > 0) "detail" else "home"
                },
                onSaved = { savedId, draft ->
                    detailEventId = savedId
                    detailBeginMillis = draft.startMillis()
                    detailEndMillis = draft.endMillis()
                    screen = "detail"
                    viewModel.refresh()
                    WidgetUpdater.refreshAll(context)
                },
            )
            return
        }
        "almanac" -> {
            AlmanacScreen(
                initialDate = state.selectedDate,
                onBack = { screen = "home" },
                onPickDate = { date ->
                    viewModel.selectDate(date)
                    screen = "home"
                },
            )
            return
        }
        "specials" -> {
            SpecialDaysScreen(
                onBack = { screen = "home" },
                onChanged = { viewModel.refreshSpecials() },
            )
            return
        }
        "settings" -> {
            SettingsScreen(
                onBack = { screen = "home" },
                onDataChanged = { viewModel.refresh() },
            )
            return
        }
        "search" -> {
            SearchScreen(
                state = state,
                onBack = { screen = "home" },
                onSearch = viewModel::search,
                onRequestPermission = { requestPermissions() },
                onEventClick = { event ->
                    detailEventId = event.eventId
                    detailBeginMillis = event.beginMillis
                    detailEndMillis = event.endMillis
                    detailReturnTo = "search"
                    screen = "detail"
                },
            )
            return
        }
    }

    val baseMonth = viewModel.baseMonth
    val selectDate = remember(viewModel) { { date: LocalDate -> viewModel.selectDate(date) } }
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
    LaunchedEffect(state.visibleMonth, state.collapsed, state.viewMode) {
        if (state.collapsed || state.viewMode != CalendarViewMode.MONTH) {
            return@LaunchedEffect
        }
        val target = PAGER_INITIAL +
            (state.visibleMonth.year - baseMonth.year) * 12 +
            (state.visibleMonth.monthValue - baseMonth.monthValue)
        if (target in 0 until PAGER_PAGES && pagerState.settledPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(snackbarData = data, shape = RoundedCornerShape(16.dp))
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (state.writeGranted) openEditorNew() else requestWrite("new")
                },
                containerColor = CalendarColors.fab,
                contentColor = CalendarColors.onFab,
                shape = RoundedCornerShape(20.dp),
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
                onSearch = { screen = "search" },
                onSetViewMode = viewModel::setViewMode,
                onOpenSpecials = { screen = "specials" },
                onOpenAlmanac = { screen = "almanac" },
                onOpenSettings = { screen = "settings" },
                settings = settings,
            )
            if (state.viewMode == CalendarViewMode.WEEK) {
                WeekView(
                    state = state,
                    settings = settings,
                    onSelect = selectDate,
                    onShiftWeek = viewModel::shiftWeek,
                    onEventClick = { event ->
                        detailEventId = event.eventId
                        detailBeginMillis = event.beginMillis
                        detailEndMillis = event.endMillis
                        detailReturnTo = "home"
                        screen = "detail"
                    },
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }
            if (state.viewMode == CalendarViewMode.YEAR) {
                YearView(
                    state = state,
                    settings = settings,
                    onSelectDay = viewModel::selectDateAndShowMonth,
                    onOpenMonth = viewModel::openMonth,
                    onShiftYear = viewModel::shiftYear,
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }
            WeekdayHeader(settings)
            AnimatedVisibility(visible = !state.collapsed) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val month = baseMonth.plusMonths((page - PAGER_INITIAL).toLong())
                    MonthGrid(
                        month = month,
                        state = state,
                        settings = settings,
                        onSelect = selectDate,
                    )
                }
            }
            AnimatedVisibility(visible = state.collapsed) {
                WeekStrip(
                    state = state,
                    settings = settings,
                    onSelect = selectDate,
                    onShiftWeek = viewModel::shiftWeek,
                )
            }
            CollapseHandle(
                collapsed = state.collapsed,
                onToggle = viewModel::toggleCollapsed,
            )
            Agenda(
                state = state,
                settings = settings,
                onRequestPermission = { requestPermissions() },
                onEventClick = { event ->
                    detailEventId = event.eventId
                    detailBeginMillis = event.beginMillis
                    detailEndMillis = event.endMillis
                    detailReturnTo = "home"
                    screen = "detail"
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
    onSearch: () -> Unit,
    onSetViewMode: (CalendarViewMode) -> Unit,
    onOpenSpecials: () -> Unit,
    onOpenAlmanac: () -> Unit,
    onOpenSettings: () -> Unit,
    settings: AppSettings,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 8.dp, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (state.viewMode == CalendarViewMode.YEAR) {
                "${state.selectedDate.year}年"
            } else {
                "${state.visibleMonth.year}年${state.visibleMonth.monthValue}月"
            },
            fontSize = 34.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSearch) {
            Icon(Icons.Filled.Search, contentDescription = "搜索事件")
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(16.dp),
            ) {
                DropdownMenuItem(
                    text = { Text("回今天") },
                    onClick = {
                        menuOpen = false
                        onToday()
                    },
                )
                for ((mode, label) in listOf(
                    CalendarViewMode.MONTH to "月视图",
                    CalendarViewMode.WEEK to "周视图",
                    CalendarViewMode.YEAR to "年视图",
                )) {
                    DropdownMenuItem(
                        text = {
                            Text(if (state.viewMode == mode) "✓ $label" else label)
                        },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(mode)
                        },
                    )
                }
                if (settings.showAlmanac) {
                    DropdownMenuItem(
                        text = { Text("黄历 · 节日") },
                        onClick = {
                            menuOpen = false
                            onOpenAlmanac()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("设置") },
                    onClick = {
                        menuOpen = false
                        onOpenSettings()
                    },
                )
                DropdownMenuItem(
                    text = { Text("生日 · 纪念 · 倒计时") },
                    onClick = {
                        menuOpen = false
                        onOpenSpecials()
                    },
                )
                if (state.viewMode == CalendarViewMode.MONTH) {
                    DropdownMenuItem(
                        text = { Text(if (state.collapsed) "展开月视图" else "折叠为周条") },
                        onClick = {
                            menuOpen = false
                            onToggleCollapsed()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader(settings: AppSettings) {
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        if (settings.showWeekNumber) {
            Spacer(Modifier.width(28.dp))
        }
        for (dayOfWeek in CalendarDates.weekdayHeader(settings.firstDayOfWeek)) {
            val weekend = dayOfWeek.value >= 6
            Text(
                text = CalendarDates.weekdayName(dayOfWeek),
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (weekend) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    state: HomeUiState,
    settings: AppSettings,
    onSelect: (LocalDate) -> Unit,
) {
    val grid = remember(month, settings.firstDayOfWeek) {
        CalendarDates.monthGrid(month, settings.firstDayOfWeek)
    }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Column(modifier = Modifier.padding(start = 8.dp, end = 16.dp)) {
        for (row in 0 until 6) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (settings.showWeekNumber) {
                    val rowStart = grid[row * 7]
                    val containsToday = (0 until 7).any { grid[row * 7 + it] == state.today }
                    Text(
                        text = "%02d".format(CalendarDates.weekNumber(rowStart)),
                        modifier = Modifier.width(28.dp),
                        fontSize = 12.sp,
                        color = if (containsToday) {
                            festivalColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                for (col in 0 until 7) {
                    val date = grid[row * 7 + col]
                    DayCell(
                        date = date,
                        inMonth = YearMonth.from(date) == month,
                        isToday = date == state.today,
                        isSelected = date == state.selectedDate,
                        hasEvents = !state.eventsByDate[date].isNullOrEmpty(),
                        hasSpecials = !state.specialsByDate[date].isNullOrEmpty(),
                        showLunar = settings.showLunar,
                        showFestival = settings.showFestival,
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
    settings: AppSettings,
    onSelect: (LocalDate) -> Unit,
    onShiftWeek: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onShiftWeek(-1) }) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "上一周",
            )
        }
        for (date in CalendarDates.weekOf(state.selectedDate, settings.firstDayOfWeek)) {
            DayCell(
                date = date,
                inMonth = true,
                isToday = date == state.today,
                isSelected = date == state.selectedDate,
                hasEvents = !state.eventsByDate[date].isNullOrEmpty(),
                hasSpecials = !state.specialsByDate[date].isNullOrEmpty(),
                showLunar = settings.showLunar,
                showFestival = settings.showFestival,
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
    isToday: Boolean,
    isSelected: Boolean,
    hasEvents: Boolean,
    hasSpecials: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 参数全是稳定类型：选中日变化时只有新旧两格重组，其余 40 格跳过。
    val lunar = remember(date) { LunarCalendar.from(date) }
    val eve = remember(date) { LunarCalendar.isEve(date) }
    val festival = showFestival && LunarCalendar.isFestival(lunar, eve)
    val mark = remember(date, showFestival) {
        if (showFestival) Holidays.mark(date) else null
    }
    val solarTerm = remember(date, showFestival) {
        if (showFestival) Almanac.solarTermOn(date) else null
    }
    val dark = LocalIsDark.current
    val festivalColor = if (dark) CalendarColors.festivalDark else CalendarColors.festival

    val cellShape = RoundedCornerShape(14.dp)
    Box(modifier = modifier) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp)
            .alpha(if (inMonth) 1f else 0.35f)
            .padding(horizontal = 2.dp, vertical = 2.dp)
            // clip 必须在 clickable 之前：否则按压水波纹按整格矩形画，
            // 选中日圆角框外会留一圈方形底色（真机截图 29 日）。
            .clip(cellShape)
            .then(
                if (isSelected) {
                    Modifier
                        .background(
                            color = if (dark) {
                                CalendarColors.selectedFillDark
                            } else {
                                CalendarColors.selectedFill
                            },
                            shape = cellShape,
                        )
                        .border(
                            1.dp,
                            if (dark) {
                                CalendarColors.selectedBorderDark
                            } else {
                                CalendarColors.selectedBorder
                            },
                            cellShape,
                        )
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button) { onSelect(date) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            fontSize = 20.sp,
            lineHeight = 22.sp,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            // 小字优先级：农历节日 > 节气 > 农历日；开关关掉的来源不显示。
            text = when {
                festival -> LunarCalendar.cellLabel(lunar, eve)
                solarTerm != null -> solarTerm
                showLunar -> LunarCalendar.cellLabel(lunar, eve)
                else -> ""
            },
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            color = if (festival || solarTerm != null) {
                festivalColor
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        // 事件灰点 + 生日纪念橙点并排（原版月格标记思路）。
        Row(
            modifier = Modifier.padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasEvents) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            Color.Transparent
                        },
                    ),
            )
            if (hasSpecials) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFB8C00)),
                )
            }
        }
    }
    // 法定节假日角标：休（红）/ 班（灰），贴格子右上角。
    if (mark != null) {
        Text(
            text = if (mark.isRest) "休" else "班",
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (mark.isRest) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .alpha(if (inMonth) 1f else 0.35f)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (mark.isRest) {
                        festivalColor
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
                .padding(horizontal = 3.dp, vertical = 1.dp),
        )
    }
    }
}

@Composable
private fun CollapseHandle(collapsed: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        // 点击区收成圆角胶囊，水波纹不再是整行矩形。
        Box(
            modifier = Modifier
                .width(72.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(
                    onClickLabel = if (collapsed) "展开月视图" else "折叠为周条",
                    role = Role.Button,
                    onClick = onToggle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Agenda(
    state: HomeUiState,
    settings: AppSettings,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val events = state.eventsByDate[state.selectedDate].orEmpty()
    val specials = state.specialsByDate[state.selectedDate].orEmpty()
    val dayMark = remember(state.selectedDate, settings.showFestival) {
        if (settings.showFestival) Holidays.mark(state.selectedDate) else null
    }
    val dayFestivals = remember(state.selectedDate, settings.showFestival) {
        if (settings.showFestival) Holidays.festivalsOn(state.selectedDate) else emptyList()
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 节假日/节日/节气卡片置顶（与日历权限无关）。
        if (dayMark != null || dayFestivals.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                    ) {
                        Text(
                            listOfNotNull(
                                dayMark?.let {
                                    "${it.name}假期 · ${if (it.isRest) "休" else "调休上班"}"
                                },
                                dayFestivals.joinToString("、") { it.name }
                                    .ifBlank { null },
                            ).joinToString(" · "),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val description = dayFestivals.firstOrNull {
                            it.description.isNotBlank()
                        }?.description
                        if (description != null) {
                            Text(
                                description,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        // 生日/纪念/倒计时卡片与日历权限无关，始终显示在议程最前。
        items(specials, key = { "special-${it.day.id}-${it.lunar}" }) { occurrence ->
            SpecialOccurrenceCard(occurrence)
        }
        if (!state.permissionGranted) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "未授权读取日历",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "授权后月格圆点与下方卡片会显示系统日历里的事件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Button(
                            onClick = onRequestPermission,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("授权") }
                    }
                }
            }
        } else if (events.isEmpty() && specials.isEmpty() && dayMark == null && dayFestivals.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Text(
                        "暂无日程",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        } else {
            items(events, key = { it.eventId to it.beginMillis }) { event ->
                EventCard(event, onClick = { onEventClick(event) })
            }
        }
    }
}

@Composable
private fun SpecialOccurrenceCard(occurrence: SpecialOccurrence) {
    val day = occurrence.day
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    day.name,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    specialCountdownLabel(day, LocalDate.now()),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFB8C00),
                )
            }
            val years = SpecialDays.yearsLabel(occurrence)
            Text(
                listOf(
                    SpecialDays.kindLabel(day.kind),
                    if (occurrence.lunar) "农历" else "公历",
                    years,
                    specialDateLabel(day),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}


@Composable
internal fun EventCard(event: CalendarEvent, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                event.title,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                eventTimeLabel(event),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (!event.location.isNullOrBlank()) {
                Text(
                    event.location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val dateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")

private fun eventTimeLabel(event: CalendarEvent): String {
    val zone = ZoneId.systemDefault()
    val begin = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
    val end = Instant.ofEpochMilli(event.endMillis).atZone(zone)
    return if (event.allDay) {
        "${begin.year}年${begin.monthValue}月${begin.dayOfMonth}日 全天"
    } else {
        "${begin.format(dateTimeFormatter)} - ${end.format(dateTimeFormatter)}"
    }
}
