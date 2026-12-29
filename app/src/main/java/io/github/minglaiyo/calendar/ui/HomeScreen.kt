package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.DateCalc
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

// 页数与 ViewModel 的钳制范围同源：原点 ±600 月（±50 年），
// 跳远年由 ViewModel 钳制，标题/网格/议程不会脱节。
private const val PAGER_INITIAL = HomeViewModel.PAGER_MONTH_RANGE
private const val PAGER_PAGES = HomeViewModel.PAGER_MONTH_RANGE * 2 + 1

/**
 * 主界面（仿原版 AllInOne 布局思路）：顶栏年月 + 回今天，
 * 月视图（左右滑月）/折叠周条随议程滚动联动收起与展开，下方议程列表，右下 FAB。
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = viewModel(),
    eventViewModel: EventViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by SettingsStore.state.collectAsStateWithLifecycle()

    // 回前台刷新：权限可能在系统设置里变了、日期可能跨了午夜、外部日程可能已同步。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // 月视图折叠进度：0=整月、1=周条。由议程列表滚动跟手驱动，松手补齐（见下方 connection）。
    var collapseProgress by rememberSaveable {
        mutableStateOf(if (state.collapsed) 1f else 0f)
    }
    val agendaListState = rememberLazyListState()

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
    var pendingCreateDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var pendingCreateHour by rememberSaveable { mutableStateOf<Int?>(null) }
    // 长按日期格的该日操作底页（epochDay，null=关）；生日页入口参数。
    var dayActionEpoch by rememberSaveable { mutableStateOf<Long?>(null) }
    var specialsSession by rememberSaveable { mutableStateOf(0) }
    var specialsInitialEpoch by rememberSaveable { mutableStateOf<Long?>(null) }
    var specialsAutoNew by rememberSaveable { mutableStateOf(false) }
    var specialsInitialId by rememberSaveable { mutableStateOf<Long?>(null) }
    var specialsInitialKind by rememberSaveable { mutableStateOf<String?>(null) }
    // 统一新建页当前类型：EVENT 日程，其余为 SpecialKind 名；名称/日期
    // 在类型间切换时同步，不跳独立入口页。
    var createType by rememberSaveable { mutableStateOf("EVENT") }
    var createTitle by rememberSaveable { mutableStateOf("") }
    var createEpoch by rememberSaveable { mutableStateOf<Long?>(null) }
    val specialRepository = remember { SpecialDayRepository(context) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    var almanacEpoch by rememberSaveable { mutableStateOf<Long?>(null) }
    fun openSpecials(
        date: LocalDate?,
        autoNew: Boolean,
        initialId: Long? = null,
        kind: String? = null,
    ) {
        specialsSession++
        specialsInitialEpoch = date?.toEpochDay()
        specialsAutoNew = autoNew
        specialsInitialId = initialId
        specialsInitialKind = kind
        screen = "specials"
    }
    fun openAlmanac(date: LocalDate) {
        almanacEpoch = date.toEpochDay()
        screen = "almanac"
    }

    fun openEditorNew(date: LocalDate = state.selectedDate, hour: Int? = null) {
        detailEventId = -1L
        detailReturnTo = "home"
        createType = "EVENT"
        createTitle = ""
        createEpoch = date.toEpochDay()
        editorSession++
        eventViewModel.prepareNewDraft(date, hour)
        screen = "editor"
    }
    // 统一新建页选生日/纪念/倒计时/提醒时的保存：与特殊日列表页同一
    // 存储与闹钟排程，保存后直接回日历，不进列表页。
    fun saveSpecialFromCreate(draft: io.github.minglaiyo.calendar.domain.SpecialDay) {
        val stored = specialRepository.upsert(draft)
        SpecialDayReminder.schedule(context, stored)
        if (Build.VERSION.SDK_INT >= 33) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val alarmManager = context.getSystemService(android.app.AlarmManager::class.java)
        if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
            Toast.makeText(
                context,
                "精确闹钟未授权，提醒可能延迟；可在系统设置中为本应用开启",
                Toast.LENGTH_LONG,
            ).show()
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:" + context.packageName),
                    ),
                )
            }
        }
        eventViewModel.clearEditorDraft()
        viewModel.refreshSpecials()
        WidgetUpdater.refreshAll(context)
        screen = "home"
        scope.launch { snackbarHostState.showSnackbar("已保存") }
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
                "new" -> openEditorNew(pendingCreateDate ?: state.selectedDate, pendingCreateHour)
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
        if (CalendarPermission.openSettingsIfPermanentlyDenied(context)) return
        CalendarPermission.markRequested(context)
        permissionLauncher.launch(CalendarPermission.PERMISSIONS)
    }
    fun requestWrite(action: String) {
        pendingWriteAction = action
        requestPermissions()
    }
    // 须在 requestWrite 之后声明：局部函数不能前向引用。
    fun createAt(date: LocalDate, hour: Int? = null) {
        // 统一新建页直接打开：生日/纪念/倒计时/提醒不需要日历写权限，
        // 选日程且无可写日历时编辑页内会提示。
        openEditorNew(date, hour)
    }
    fun openEvent(event: CalendarEvent, returnTo: String) {
        detailEventId = event.eventId
        detailBeginMillis = event.beginMillis
        detailEndMillis = event.endMillis
        detailReturnTo = returnTo
        screen = "detail"
    }

    // 稳定回调：rememberUpdatedState 持有最新闭包，外层 lambda 只建一次。
    // 否则每次重组新建 lambda 传给 MonthGrid/DayCell 等，126 格全被拖着重组，
    // 参数收窄也白做。ViewModel 方法引用同理只记一次。
    val createAtLatest = rememberUpdatedState { date: LocalDate, hour: Int? ->
        createAt(date, hour)
    }
    val stableCreateAt = remember {
        { date: LocalDate, hour: Int? -> createAtLatest.value(date, hour) }
    }
    val dayLongPressLatest = rememberUpdatedState { date: LocalDate ->
        viewModel.selectDate(date)
        dayActionEpoch = date.toEpochDay()
    }
    val stableDayLongPress = remember {
        { date: LocalDate -> dayLongPressLatest.value(date) }
    }
    val openSpecialByIdLatest = rememberUpdatedState { id: Long? ->
        openSpecials(null, autoNew = false, initialId = id)
    }
    val stableOpenSpecialById = remember {
        { id: Long? -> openSpecialByIdLatest.value(id) }
    }
    val openEventLatest = rememberUpdatedState { event: CalendarEvent, returnTo: String ->
        openEvent(event, returnTo)
    }
    val stableOpenEventHome = remember {
        { event: CalendarEvent -> openEventLatest.value(event, "home") }
    }
    val stableOpenEventSearch = remember {
        { event: CalendarEvent -> openEventLatest.value(event, "search") }
    }
    val navigateLatest = rememberUpdatedState { target: String -> screen = target }
    val stableNavigate = remember { { target: String -> navigateLatest.value(target) } }
    val openAlmanacLatest = rememberUpdatedState { date: LocalDate -> openAlmanac(date) }
    val stableOpenAlmanac = remember {
        { date: LocalDate -> openAlmanacLatest.value(date) }
    }
    val stableSelectDate = remember(viewModel) { { date: LocalDate -> viewModel.selectDate(date) } }
    val stableGoToday = remember(viewModel) { { viewModel.goToday() } }
    val stableToggleCollapsed: () -> Unit = remember {
        {
            val target = if (collapseProgress > 0.5f) 0f else 1f
            scope.launch {
                animate(
                    initialValue = collapseProgress,
                    targetValue = target,
                    animationSpec = tween(240),
                ) { value, _ -> collapseProgress = value }
            }
        }
    }
    val stableSetViewMode = remember(viewModel) {
        { mode: CalendarViewMode -> viewModel.setViewMode(mode) }
    }
    val stableShiftWeek = remember(viewModel) { { weeks: Long -> viewModel.shiftWeek(weeks) } }
    val stableShiftYear = remember(viewModel) { { years: Long -> viewModel.shiftYear(years) } }
    val stableSelectDayShowMonth = remember(viewModel) {
        { date: LocalDate -> viewModel.selectDateAndShowMonth(date) }
    }
    val stableOpenMonth = remember(viewModel) {
        { month: YearMonth -> viewModel.openMonth(month) }
    }
    val stableSearch = remember(viewModel) { { query: String -> viewModel.search(query) } }
    val requestPermissionsLatest = rememberUpdatedState { requestPermissions() }
    val stableRequestPermissions = remember { { requestPermissionsLatest.value() } }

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
            if (detailEventId < 0 && createType != "EVENT") {
                // 同一新建流程内换成特殊日表单：顶部五类切换仍在，
                // 保存走特殊日存储后回日历，不跳生日列表页。
                SpecialDayEditor(
                    initial = null,
                    initialKind = SpecialKind.valueOf(createType),
                    initialDate = createEpoch?.let { LocalDate.ofEpochDay(it) }
                        ?: state.selectedDate,
                    initialName = createTitle,
                    createType = createType,
                    onCreateTypeChange = { createType = it },
                    onCreateFieldsChange = { title, date ->
                        createTitle = title
                        createEpoch = date.toEpochDay()
                        eventViewModel.syncCreateFields(title, date)
                    },
                    onBack = {
                        eventViewModel.clearEditorDraft()
                        screen = "home"
                    },
                    onSave = { draft -> saveSpecialFromCreate(draft) },
                    onDelete = { },
                )
                return
            }
            EventEditorScreen(
                sessionKey = editorSession,
                viewModel = eventViewModel,
                createType = if (detailEventId < 0) createType else null,
                onCreateTypeChange = if (detailEventId < 0) {
                    { type: String -> createType = type }
                } else {
                    null
                },
                onCreateFieldsChange = { title, date ->
                    createTitle = title
                    createEpoch = date.toEpochDay()
                },
                onBack = {
                    eventViewModel.clearEditorDraft()
                    screen = if (detailEventId > 0) "detail" else "home"
                },
                onSaved = { savedId, draft ->
                    val wasNew = detailEventId < 0
                    detailEventId = savedId
                    detailBeginMillis = draft.startMillis()
                    detailEndMillis = draft.endMillis()
                    viewModel.refresh()
                    WidgetUpdater.refreshAll(context)
                    if (wasNew) {
                        screen = "home"
                        scope.launch { snackbarHostState.showSnackbar("已保存") }
                    } else {
                        screen = "detail"
                    }
                },
            )
            return
        }
        "almanac" -> {
            AlmanacScreen(
                initialDate = almanacEpoch?.let { LocalDate.ofEpochDay(it) } ?: state.selectedDate,
                onBack = { screen = "home" },
                onPickDate = { date ->
                    viewModel.selectDate(date)
                    screen = "home"
                },
            )
            return
        }
        "dateCalc" -> {
            DateCalcScreen(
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
                sessionKey = specialsSession,
                initialDate = specialsInitialEpoch?.let { LocalDate.ofEpochDay(it) },
                autoNew = specialsAutoNew,
                initialEditingId = specialsInitialId,
                initialKindName = specialsInitialKind,
                onBack = { screen = "home" },
                onChanged = { viewModel.refreshSpecials() },
            )
            return
        }
        "settings" -> {
            SettingsScreen(
                onBack = { screen = "home" },
                onDataChanged = { viewModel.forceRefreshAll() },
            )
            return
        }
        "search" -> {
            SearchScreen(
                state = state,
                onBack = { screen = "home" },
                onSearch = stableSearch,
                onRequestPermission = stableRequestPermissions,
                onEventClick = stableOpenEventSearch,
            )
            return
        }
    }


    val baseMonth = viewModel.baseMonth
    // 初始页直接落在可见月：离开首页（详情/设置等分支）pagerState 被销毁，
    // 回来时若从原点月起步再动画穿过中间月份，又慢又会误改选中日。
    // visibleMonth 已被 ViewModel 钳制在 ±PAGER_INITIAL 月内，页码必在范围内。
    val pagerState = rememberPagerState(
        initialPage = PAGER_INITIAL +
            (state.visibleMonth.year - baseMonth.year) * 12 +
            (state.visibleMonth.monthValue - baseMonth.monthValue),
        pageCount = { PAGER_PAGES },
    )

    // 折叠行程（px）：展开 426dp（表头 + 6×66dp 月格）→ 折叠 66dp 周条。
    // 用常量而非测量，跟手过程零延迟；字体放大导致的溢出由 clipToBounds 兜底。
    val collapseRangePx = with(LocalDensity.current) { 360.dp.toPx() }
    // 列表滚动与月历折叠联动（原版小米日历的滚动逻辑）：
    // 上滑先把日历头收成周条，收完再滚议程；列表回到顶部继续下拉则展开回整月。
    val collapseConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy < -0.5f && collapseProgress < 1f) {
                    val consume = minOf(-dy, (1f - collapseProgress) * collapseRangePx)
                    collapseProgress = (collapseProgress + consume / collapseRangePx)
                        .coerceAtMost(1f)
                    return Offset(0f, -consume)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val dy = available.y
                if (dy > 0.5f && collapseProgress > 0f) {
                    val consume = minOf(dy, collapseProgress * collapseRangePx)
                    collapseProgress = (collapseProgress - consume / collapseRangePx)
                        .coerceAtLeast(0f)
                    return Offset(0f, consume)
                }
                return Offset.Zero
            }
        }
    }
    // 松手时若日历头停在半路，就近补齐到整月或周条。
    LaunchedEffect(agendaListState.isScrollInProgress) {
        if (!agendaListState.isScrollInProgress &&
            collapseProgress > 0f && collapseProgress < 1f
        ) {
            val target = if (collapseProgress >= 0.35f) 1f else 0f
            animate(
                initialValue = collapseProgress,
                targetValue = target,
                animationSpec = tween(180),
            ) { value, _ -> collapseProgress = value }
        }
    }
    val headerCollapsed = collapseProgress >= 1f

    // 滑月落定后同步可见月（用 settledPage，动画途经页不误触发）。
    // drop(1) 丢掉订阅时的初始页：旋转重建后初始页不是用户滑出来的，
    // 不能拿它把可见月重置回原点月。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.drop(1).collect { page ->
            viewModel.onVisibleMonthChanged(baseMonth.plusMonths((page - PAGER_INITIAL).toLong()))
        }
    }
    // 选中日跳月（回今天/议程点选）时把 pager 带过去。
    // 折叠时 pager 不在组合里，先不滚，展开后本 effect 因 headerCollapsed 变化重跑再对齐。
    LaunchedEffect(state.visibleMonth, headerCollapsed, state.viewMode) {
        if (headerCollapsed || state.viewMode != CalendarViewMode.MONTH) {
            return@LaunchedEffect
        }
        val target = PAGER_INITIAL +
            (state.visibleMonth.year - baseMonth.year) * 12 +
            (state.visibleMonth.monthValue - baseMonth.monthValue)
        if (target in 0 until PAGER_PAGES && pagerState.settledPage != target) {
            if (kotlin.math.abs(target - pagerState.settledPage) > 1) {
                // 跳远月（回今天/黄历选日/年视图切回）瞬时定位，
                // 不动画穿过中间页逐页组合月格。
                pagerState.scrollToPage(target)
            } else {
                pagerState.animateScrollToPage(target)
            }
        }
    }

    Scaffold(
        // 非月视图预返回先回月视图，不直接退出 App；月视图不拦截，系统处理退出。
        modifier = predictiveBackModifier(
            enabled = state.viewMode != CalendarViewMode.MONTH,
        ) { viewModel.setViewMode(CalendarViewMode.MONTH) },
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(snackbarData = data, shape = RoundedCornerShape(16.dp))
            }
        },
        floatingActionButton = {
            // 「+」直接进统一新建页，类型在页内选，不先弹菜单分流。
            FloatingActionButton(
                onClick = { openEditorNew() },
                containerColor = CalendarColors.fab,
                contentColor = CalendarColors.onFab,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.size(72.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新建")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TopBar(
                selectedDate = state.selectedDate,
                visibleMonth = state.visibleMonth,
                today = state.today,
                collapsed = collapseProgress > 0.5f,
                viewMode = state.viewMode,
                onToday = stableGoToday,
                onToggleCollapsed = stableToggleCollapsed,
                onNavigate = stableNavigate,
                onSetViewMode = stableSetViewMode,
            )
            if (state.viewMode == CalendarViewMode.WEEK) {
                SelectedDaySummary(
                    selectedDate = state.selectedDate,
                    today = state.today,
                    showAlmanac = settings.showAlmanac,
                    onAlmanacClick = stableOpenAlmanac,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                WeekView(
                    selectedDate = state.selectedDate,
                    today = state.today,
                    eventsByDate = state.eventsByDate,
                    firstDayOfWeek = settings.firstDayOfWeek,
                    showWeekNumber = settings.showWeekNumber,
                    showLunar = settings.showLunar,
                    showFestival = settings.showFestival,
                    writeGranted = state.writeGranted,
                    onSelect = stableSelectDate,
                    onShiftWeek = stableShiftWeek,
                    onEventClick = stableOpenEventHome,
                    onCreateAt = stableCreateAt,
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }
            if (state.viewMode == CalendarViewMode.AGENDA) {
                Agenda(
                    selectedDate = state.selectedDate,
                    eventsByDate = state.eventsByDate,
                    specialsByDate = state.specialsByDate,
                    permissionGranted = state.permissionGranted,
                    showFestival = settings.showFestival,
                    onRequestPermission = stableRequestPermissions,
                    onEventClick = stableOpenEventHome,
                    summaryDate = state.selectedDate,
                    summaryToday = state.today,
                    showAlmanac = settings.showAlmanac,
                    onAlmanacClick = stableOpenAlmanac,
                    onSpecialsClick = stableOpenSpecialById,
                    rangeDays = 60,
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }
            if (state.viewMode == CalendarViewMode.YEAR) {
                YearView(
                    selectedDate = state.selectedDate,
                    today = state.today,
                    yearEventDates = state.yearEventDates,
                    firstDayOfWeek = settings.firstDayOfWeek,
                    onSelectDay = stableSelectDayShowMonth,
                    onOpenMonth = stableOpenMonth,
                    onShiftYear = stableShiftYear,
                    modifier = Modifier.weight(1f),
                )
                return@Column
            }
            // 月历/周条容器：高度随 collapseProgress 连续插值，列表上滑即跟手收成周条。
            // 展开层（表头 + 月 pager）向上平移淡出，折叠层（周条）淡入；
            // 完全折叠后不再组合展开层，避免透明视图继续吃触摸。
            val headerHeight = lerp(426.dp, 66.dp, collapseProgress)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .clipToBounds()
                    // 月历区本身也能上下拖收起/展开，不只靠滑下方列表。
                    .pointerInput(collapseRangePx) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val target = if (collapseProgress >= 0.35f) 1f else 0f
                                scope.launch {
                                    animate(
                                        initialValue = collapseProgress,
                                        targetValue = target,
                                        animationSpec = tween(180),
                                    ) { value, _ -> collapseProgress = value }
                                }
                            },
                            onVerticalDrag = { _, amount ->
                                collapseProgress = (collapseProgress - amount / collapseRangePx)
                                    .coerceIn(0f, 1f)
                            },
                        )
                    },
            ) {
                if (collapseProgress < 1f) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = -collapseRangePx * collapseProgress
                                alpha = (1f - collapseProgress * 1.35f).coerceIn(0f, 1f)
                            },
                    ) {
                        WeekdayHeader(settings.firstDayOfWeek, settings.showWeekNumber)
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth(),
                            beyondViewportPageCount = 1,
                        ) { page ->
                            val month = baseMonth.plusMonths((page - PAGER_INITIAL).toLong())
                            MonthGrid(
                                month = month,
                                selectedDay = if (month == YearMonth.from(state.selectedDate)) {
                                    state.selectedDate.dayOfMonth
                                } else {
                                    -1
                                },
                                today = state.today,
                                eventDates = state.eventDates,
                                specialDates = state.specialDates,
                                firstDayOfWeek = settings.firstDayOfWeek,
                                showWeekNumber = settings.showWeekNumber,
                                showLunar = settings.showLunar,
                                showFestival = settings.showFestival,
                                onSelect = stableSelectDate,
                                showAlmanac = settings.showAlmanac,
                                onAlmanacClick = stableOpenAlmanac,
                                onLongPress = stableDayLongPress,
                            )
                        }
                    }
                }
                if (collapseProgress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = ((collapseProgress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                            },
                    ) {
                        WeekStrip(
                            selectedDate = state.selectedDate,
                            today = state.today,
                            eventDates = state.eventDates,
                            specialDates = state.specialDates,
                            firstDayOfWeek = settings.firstDayOfWeek,
                            showLunar = settings.showLunar,
                            showFestival = settings.showFestival,
                            onSelect = stableSelectDate,
                            showAlmanac = settings.showAlmanac,
                            onAlmanacClick = stableOpenAlmanac,
                            showWeekNumber = settings.showWeekNumber,
                            onShiftWeek = stableShiftWeek,
                            onLongPress = stableDayLongPress,
                        )
                    }
                }
                // 折叠把手：提示月历可上下拖。
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            Agenda(
                selectedDate = state.selectedDate,
                eventsByDate = state.eventsByDate,
                specialsByDate = state.specialsByDate,
                permissionGranted = state.permissionGranted,
                showFestival = settings.showFestival,
                onRequestPermission = stableRequestPermissions,
                onEventClick = stableOpenEventHome,
                listState = agendaListState,
                summaryDate = state.selectedDate,
                summaryToday = state.today,
                showAlmanac = settings.showAlmanac,
                onAlmanacClick = stableOpenAlmanac,
                onSpecialsClick = stableOpenSpecialById,
                rangeDays = 45,
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(collapseConnection),
            )
        }
    }
    // 长按日期格：该日操作都在日历表内完成，不再塞顶栏菜单。
    val dayActionDate = dayActionEpoch?.let { LocalDate.ofEpochDay(it) }
    if (dayActionDate != null) {
        CalendarBottomSheet(
            title = "${dayActionDate.monthValue}月${dayActionDate.dayOfMonth}日 周" +
                CalendarDates.weekdayName(dayActionDate.dayOfWeek) +
                " · " + LunarCalendar.fullLabel(dayActionDate),
            onDismiss = { dayActionEpoch = null },
        ) {
            DayActionRow("新建", "日程 / 生日 / 纪念 / 倒计时 / 提醒，日期已定为这一天") {
                dayActionEpoch = null
                createAt(dayActionDate)
            }
            DayActionRow("生日 · 纪念 · 倒计时", "查看全部") {
                dayActionEpoch = null
                openSpecials(null, autoNew = false)
            }
        }
    }
}

@Composable
private fun DayActionRow(label: String, sub: String? = null, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (sub != null) {
            Text(
                sub,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun TopBar(
    selectedDate: LocalDate,
    visibleMonth: YearMonth,
    today: LocalDate,
    collapsed: Boolean,
    viewMode: CalendarViewMode,
    onToday: () -> Unit,
    onToggleCollapsed: () -> Unit,
    onNavigate: (String) -> Unit,
    onSetViewMode: (CalendarViewMode) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // 顶栏只保留原有部分：大标题 + 回今天胶囊 + ⋮，无后加的常驻切换行。
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 原版标题可点：月视图点标题进年视图，年视图点标题回月视图。
        // 标题与「回今天」/「⋮」同一行，省掉原版单独一行的顶栏空间。
        Text(
            text = if (viewMode == CalendarViewMode.YEAR) {
                "${selectedDate.year}年"
            } else {
                "${visibleMonth.year}年${visibleMonth.monthValue}月"
            },
            fontSize = 32.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            // 标题占满剩余宽度，字号随可用宽度自适应（20–32sp）：窄屏/大字体下完整显示年月，不截成 202…。
            autoSize = TextAutoSize.StepBased(
                minFontSize = 20.sp,
                maxFontSize = 32.sp,
                stepSize = 2.sp,
            ),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) {
                    onSetViewMode(
                        if (viewMode == CalendarViewMode.YEAR) {
                            CalendarViewMode.MONTH
                        } else {
                            CalendarViewMode.YEAR
                        },
                    )
                }
                .padding(vertical = 6.dp, horizontal = 4.dp),
        )
        // 原版回今天是顶栏常驻按钮（allinone_menu_backtoday），不藏菜单；
        // 已在今天则不显示。
        if (selectedDate != today || visibleMonth != YearMonth.from(today)) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "回今天",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button, onClick = onToday)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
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
                if (viewMode == CalendarViewMode.MONTH) {
                    DropdownMenuItem(
                        text = { Text(if (collapsed) "展开月视图" else "折叠为周条") },
                        onClick = {
                            menuOpen = false
                            onToggleCollapsed()
                        },
                    )
                }
                if (viewMode != CalendarViewMode.MONTH) {
                    DropdownMenuItem(
                        text = { Text("月视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.MONTH)
                        },
                    )
                }
                if (viewMode != CalendarViewMode.YEAR) {
                    DropdownMenuItem(
                        text = { Text("年视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.YEAR)
                        },
                    )
                }
                if (viewMode != CalendarViewMode.AGENDA) {
                    DropdownMenuItem(
                        text = { Text("议程视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.AGENDA)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("搜索") },
                    onClick = { menuOpen = false; onNavigate("search") },
                )
                DropdownMenuItem(
                    text = { Text("日期推算") },
                    onClick = { menuOpen = false; onNavigate("dateCalc") },
                )
                DropdownMenuItem(
                    text = { Text("设置") },
                    onClick = {
                        menuOpen = false
                        onNavigate("settings")
                    },
                )
            }
        }
    }
    }
}

@Composable
private fun WeekdayHeader(firstDayOfWeek: java.time.DayOfWeek, showWeekNumber: Boolean) {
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
        if (showWeekNumber) {
            Spacer(Modifier.width(28.dp))
        }
        for (dayOfWeek in CalendarDates.weekdayHeader(firstDayOfWeek)) {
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
    selectedDay: Int,
    today: LocalDate,
    eventDates: Set<LocalDate>,
    specialDates: Set<LocalDate>,
    firstDayOfWeek: java.time.DayOfWeek,
    showWeekNumber: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    showAlmanac: Boolean,
    onAlmanacClick: (LocalDate) -> Unit,
    onLongPress: (LocalDate) -> Unit,
) {
    // 参数收窄：非选中月的 selectedDay 恒为 -1，点选日期时相邻月页整页跳过重组。
    val grid = remember(month, firstDayOfWeek) {
        CalendarDates.monthGrid(month, firstDayOfWeek)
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
                if (showWeekNumber) {
                    val rowStart = grid[row * 7]
                    val containsToday = (0 until 7).any { grid[row * 7 + it] == today }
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
                    val inMonth = YearMonth.from(date) == month
                    DayCell(
                        date = date,
                        inMonth = inMonth,
                        isToday = date == today,
                        isSelected = inMonth && date.dayOfMonth == selectedDay,
                        hasEvents = date in eventDates,
                        hasSpecials = date in specialDates,
                        showLunar = showLunar,
                        showFestival = showFestival,
                        onSelect = onSelect,
                        showAlmanac = showAlmanac,
                        onAlmanacClick = onAlmanacClick,
                        onLongPress = onLongPress,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekStrip(
    selectedDate: LocalDate,
    today: LocalDate,
    eventDates: Set<LocalDate>,
    specialDates: Set<LocalDate>,
    firstDayOfWeek: java.time.DayOfWeek,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    showAlmanac: Boolean,
    onAlmanacClick: (LocalDate) -> Unit,
    showWeekNumber: Boolean,
    onShiftWeek: (Long) -> Unit,
    onLongPress: (LocalDate) -> Unit,
) {
    // 原版周条是 weekpager 可左右滑切周，不只靠箭头。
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
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 无左右箭头（占宽挤压日期列）：左右滑动切周；周数列宽与月视图对齐。
        if (showWeekNumber) {
            Spacer(Modifier.width(28.dp))
        }
        for (date in CalendarDates.weekOf(selectedDate, firstDayOfWeek)) {
            DayCell(
                date = date,
                inMonth = true,
                isToday = date == today,
                isSelected = date == selectedDate,
                hasEvents = date in eventDates,
                hasSpecials = date in specialDates,
                showLunar = showLunar,
                showFestival = showFestival,
                onSelect = onSelect,
                showAlmanac = showAlmanac,
                onAlmanacClick = onAlmanacClick,
                onLongPress = onLongPress,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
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
    showAlmanac: Boolean,
    onAlmanacClick: (LocalDate) -> Unit,
    onLongPress: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 参数全是稳定类型（含上层稳定 lambda）：选中日变化时只有新旧两格重组。
    // 农历走按日期缓存（补位/正位、滑出滑回都命中），开关全关时不换算。
    val lunarInfo = remember(date, showLunar, showFestival) {
        if (!showLunar && !showFestival) {
            null
        } else {
            cachedLunar(date) to cachedLunarEve(date)
        }
    }
    val lunar = lunarInfo?.first
    val eve = lunarInfo?.second ?: false
    val festival = showFestival && lunar != null && LunarCalendar.isFestival(lunar, eve)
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
            // 单击日期格选中；再点已选中格进黄历（黄历关时仍只是选中）。
            // 长按出该日操作底页：新建事件/生日纪念在表内，推算在顶栏菜单。
            .combinedClickable(
                role = Role.Button,
                onClick = {
                    if (isSelected && showAlmanac) onAlmanacClick(date) else onSelect(date)
                },
                onLongClick = { onLongPress(date) },
            ),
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
                festival && lunar != null -> LunarCalendar.cellLabel(lunar, eve)
                solarTerm != null -> solarTerm
                showLunar && lunar != null -> LunarCalendar.cellLabel(lunar, eve)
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

/**
 * 首页选中日摘要条：点摘要行进黄历·节日（再点已选中日期格也可进）。
 * 生日·纪念·倒计时并入统一新建页，日期推算在顶栏菜单。
 * 长按日期格另有该日操作底页。
 */
@Composable
private fun SelectedDaySummary(
    selectedDate: LocalDate,
    today: LocalDate,
    showAlmanac: Boolean,
    onAlmanacClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val days = remember(selectedDate, today) { ChronoUnit.DAYS.between(today, selectedDate) }
    val label = remember(days) { DateCalc.relativeDayLabel(days) }
    val lunar = remember(selectedDate) { LunarCalendar.fullLabel(selectedDate) }
    Column(modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .then(
                        if (showAlmanac) {
                            Modifier.clickable(role = Role.Button) { onAlmanacClick(selectedDate) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 周" +
                        CalendarDates.weekdayName(selectedDate.dayOfWeek),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    lunar,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(
                        if (days == 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (days == 0L) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }
        }
    }
}

private data class AgendaDay(
    val date: LocalDate,
    val events: List<CalendarEvent>,
    val specials: List<SpecialOccurrence>,
    val mark: io.github.minglaiyo.calendar.domain.HolidayMark?,
    val festivals: List<io.github.minglaiyo.calendar.domain.Festival>,
)

/**
 * 原版议程（AgendaListView）：从选中日起按日分组连续往后列，
 * 不是只列选中日一天。选中日即使无日程也显示日期头。
 */
@Composable
private fun Agenda(
    selectedDate: LocalDate,
    eventsByDate: Map<LocalDate, List<CalendarEvent>>,
    specialsByDate: Map<LocalDate, List<SpecialOccurrence>>,
    permissionGranted: Boolean,
    showFestival: Boolean,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    summaryDate: LocalDate? = null,
    summaryToday: LocalDate = LocalDate.now(),
    showAlmanac: Boolean = true,
    onAlmanacClick: (LocalDate) -> Unit = {},
    onSpecialsClick: (Long?) -> Unit = {},
    rangeDays: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val days = remember(
        selectedDate,
        eventsByDate,
        specialsByDate,
        showFestival,
        rangeDays,
    ) {
        (0L..rangeDays).mapNotNull { offset ->
            val date = selectedDate.plusDays(offset)
            val events = eventsByDate[date].orEmpty()
            val specials = specialsByDate[date].orEmpty()
            val mark = if (showFestival) Holidays.mark(date) else null
            val festivals = if (showFestival) {
                Holidays.festivalsOn(date)
            } else {
                emptyList()
            }
            if (events.isNotEmpty() || specials.isNotEmpty() ||
                mark != null || festivals.isNotEmpty()
            ) {
                AgendaDay(date, events, specials, mark, festivals)
            } else {
                null
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (summaryDate != null) {
            item(key = "summary") {
                SelectedDaySummary(
                    selectedDate = summaryDate,
                    today = summaryToday,
                    showAlmanac = showAlmanac,
                    onAlmanacClick = onAlmanacClick,
                )
            }
        }
        if (!permissionGranted) {
            item(key = "permission") {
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
        }
        for (day in days) {
            if (rangeDays > 0) {
                item(key = "header-${day.date}") {
                    val today = LocalDate.now()
                    val suffix = " · " + DateCalc.relativeDayLabel(
                        ChronoUnit.DAYS.between(today, day.date),
                    )
                    Text(
                        "${day.date.monthValue}月${day.date.dayOfMonth}日 " +
                            "周" + CalendarDates.weekdayName(day.date.dayOfWeek) + suffix,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (day.mark != null || day.festivals.isNotEmpty()) {
                item(key = "festival-${day.date}") {
                    FestivalAgendaCard(day, onClick = { onAlmanacClick(day.date) })
                }
            }
            items(
                day.specials,
                key = { "special-${day.date}-${it.day.id}-${it.lunar}" },
            ) { occurrence ->
                SpecialOccurrenceCard(occurrence, onClick = { onSpecialsClick(occurrence.day.id) })
            }
            items(
                day.events,
                key = { "event-${day.date}-${it.eventId}-${it.beginMillis}" },
            ) { event ->
                EventCard(event, onEventClick = onEventClick)
            }
        }
    }
}

@Composable
private fun FestivalAgendaCard(day: AgendaDay, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
            Text(
                listOfNotNull(
                    day.mark?.let { "${it.name}假期 · ${if (it.isRest) "休" else "调休上班"}" },
                    day.festivals.joinToString("、") { it.name }.ifBlank { null },
                ).joinToString(" · "),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val description = day.festivals.firstOrNull {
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

@Composable
private fun SpecialOccurrenceCard(occurrence: SpecialOccurrence, onClick: () -> Unit) {
    val day = occurrence.day
    Card(
        onClick = onClick,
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
internal fun EventCard(event: CalendarEvent, onEventClick: (CalendarEvent) -> Unit) {
    // 回调直接传稳定 lambda：列表项不因每帧新建的 { onEventClick(event) } 重组。
    Card(
        onClick = { onEventClick(event) },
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
