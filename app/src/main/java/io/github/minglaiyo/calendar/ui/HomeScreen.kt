package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.CalendarMetrics
import io.github.minglaiyo.calendar.ui.theme.LocalCalendarCellHeight
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.LocalDate
import java.time.YearMonth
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

    fun openEditorNew(
        date: LocalDate = state.selectedDate,
        hour: Int? = null,
        prefill: InsertPrefill? = null,
    ) {
        detailEventId = -1L
        detailReturnTo = "home"
        createType = "EVENT"
        createTitle = prefill?.title ?: ""
        createEpoch = date.toEpochDay()
        editorSession++
        eventViewModel.prepareNewDraft(date, hour, prefill)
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
    fun openEditorExisting(eventId: Long, singleInstance: Boolean = false) {
        editorSession++
        eventViewModel.prepareEditDraft(
            eventId,
            singleInstance = singleInstance,
            instanceBeginMillis = detailBeginMillis,
            instanceEndMillis = detailEndMillis,
        )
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
                "edit-single" -> openEditorExisting(detailEventId, singleInstance = true)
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
    // 第三方 App「添加到日历」：冷启动与 onNewIntent 复用实例都会触发。
    val externalPrefill by ExternalInsert.pending.collectAsStateWithLifecycle()
    LaunchedEffect(externalPrefill) {
        val prefill = externalPrefill ?: return@LaunchedEffect
        openEditorNew(prefill.date ?: state.selectedDate, prefill.hour, prefill)
        ExternalInsert.consume()
    }
    // 月相小部件点击直达今日黄历。
    val openAlmanac by AlmanacOpenRequest.pending.collectAsStateWithLifecycle()
    LaunchedEffect(openAlmanac) {
        if (!openAlmanac) return@LaunchedEffect
        AlmanacOpenRequest.consume()
        viewModel.selectDate(LocalDate.now())
        screen = "almanac"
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
    val stableOpenAlmanac = remember { { navigateLatest.value("almanac") } }
    val stableSelectDate = remember(viewModel) { { date: LocalDate -> viewModel.selectDate(date) } }
    val stableGoToday = remember(viewModel) { { viewModel.goToday() } }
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
                onEdit = { id, single ->
                    if (state.writeGranted) {
                        openEditorExisting(id, single)
                    } else {
                        requestWrite(if (single) "edit-single" else "edit")
                    }
                },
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
                initialDate = state.selectedDate,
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

    // 折叠行程（px）与日期格高度同源：常规机型展开 426dp（表头 + 6×66dp）
    // → 折叠 66dp 周条；小屏/横屏/大字体由 CalendarMetrics 按窗口推导。
    // 用常量而非测量，跟手过程零延迟；溢出由 clipToBounds 兜底。
    val cellHeight = LocalCalendarCellHeight.current
    val expandedHeaderHeight = CalendarMetrics.expandedHeight(cellHeight)
    val collapseRangePx = with(LocalDensity.current) {
        CalendarMetrics.collapseRange(cellHeight).toPx()
    }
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
                animationSpec = tween(DesignTokens.SnapDurationMs),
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
                Snackbar(snackbarData = data, shape = RoundedCornerShape(20.dp))
            }
        },
        floatingActionButton = {
            // 「+」直接进统一新建页，类型在页内选，不先弹菜单分流。
            // MD3E 扩展 FAB：「＋ 新建」胶囊，primary 实底。
            ExtendedFloatingActionButton(
                onClick = { openEditorNew() },
                containerColor = CalendarColors.fab,
                contentColor = CalendarColors.onFab,
                shape = RoundedCornerShape(20.dp),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("新建", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            )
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
                viewMode = state.viewMode,
                onToday = stableGoToday,
                onNavigate = stableNavigate,
                onSetViewMode = stableSetViewMode,
            )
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
            val headerHeight = lerp(expandedHeaderHeight, cellHeight, collapseProgress)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .clipToBounds(),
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
                onSpecialsClick = stableOpenSpecialById,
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
