package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 主界面视图模式：月（默认）/ 周 / 年。 */
enum class CalendarViewMode { MONTH, YEAR, AGENDA }

data class HomeUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val visibleMonth: YearMonth = YearMonth.now(),
    val collapsed: Boolean = false,
    val permissionGranted: Boolean = false,
    val writeGranted: Boolean = false,
    val eventsByDate: Map<LocalDate, List<CalendarEvent>> = emptyMap(),
    val viewMode: CalendarViewMode = CalendarViewMode.MONTH,
    /** 年视图圆点：该年有事件的日期集合（进年视图时单独加载）。 */
    val yearEventDates: Set<LocalDate> = emptySet(),
    val searchQuery: String = "",
    val searchResults: List<CalendarEvent> = emptyList(),
    val searching: Boolean = false,
    /** 生日/纪念日/倒计时发生表（月格标记 + 议程卡片，本地存储与日历权限无关）。 */
    val specialsByDate: Map<LocalDate, List<SpecialOccurrence>> = emptyMap(),
    /** 月格圆点日期集合（IO 线程预计算，月格不再查 map）。 */
    val eventDates: Set<LocalDate> = emptySet(),
    val specialDates: Set<LocalDate> = emptySet(),
    /** 今天（入状态，跨午夜/回前台时更新，界面高亮随之刷新）。 */
    val today: LocalDate = LocalDate.now(),
)

/**
 * 主界面状态：选中日 / 可见月 / 折叠周条 / 事件表。
 * 联动规则（仿原版 AllInOne）：
 * - 点月格或周条某天 → 选中日变，议程从该日往后列；
 * - 左右滑月 → 可见月变，选中日平移到新月同日（月末钳制），议程跟随；
 * - 折叠 → 月视图收成选中日所在周条，议程占满下方。
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CalendarRepository(application)
    private val specialDayRepository = SpecialDayRepository(application)

    /**
     * 月 pager 的页码原点（中间页对应的月份）。放在 ViewModel 里跨旋转稳定；
     * 若在 Composable 里 remember，旋转后原点重置为当月，
     * pager 页码与可见月会对不上、把用户甩回当月。
     * 可达月份钳制在原点 ±[PAGER_MONTH_RANGE] 月内，与 pager 页数同源，
     * 跳远年时标题/网格/议程始终一致，不会出现网格停在边缘月。
     */
    val baseMonth: YearMonth = YearMonth.now()

    companion object {
        /** 月 pager 单向可达月数（±50 年）；选中日/可见月都钳制在此范围内。 */
        const val PAGER_MONTH_RANGE: Int = 600
    }

    private var refreshJob: Job? = null
    private var yearJob: Job? = null
    private var searchJob: Job? = null
    private var specialsJob: Job? = null
    private var loadedFrom: LocalDate? = null
    private var loadedTo: LocalDate? = null
    /** 生日表已覆盖的窗口；refresh() 时窗口已被覆盖就不重读生日表。 */
    private var specialsLoadedFrom: LocalDate? = null
    private var specialsLoadedTo: LocalDate? = null
    private var observerJob: Job? = null

    /**
     * 外部变化观察：账号同步、其他应用改日程、可见性被改时，
     * CalendarProvider 通知 CONTENT_URI，防抖后全量刷新，
     * 不必等用户手动切页或重启应用。
     */
    private val calendarObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            observerJob?.cancel()
            observerJob = viewModelScope.launch {
                delay(500)
                refresh()
            }
        }
    }

    private val _uiState = MutableStateFlow(
        HomeUiState(
            visibleMonth = baseMonth,
            permissionGranted = ContextCompat.checkSelfPermission(
                application,
                Manifest.permission.READ_CALENDAR,
            ) == PackageManager.PERMISSION_GRANTED,
            writeGranted = ContextCompat.checkSelfPermission(
                application,
                Manifest.permission.WRITE_CALENDAR,
            ) == PackageManager.PERMISSION_GRANTED,
        ),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        try {
            getApplication<Application>().contentResolver.registerContentObserver(
                CalendarContract.CONTENT_URI,
                true,
                calendarObserver,
            )
        } catch (_: SecurityException) {
            // 无权限时个别 ROM 拒绝注册；授权后 onResume 刷新兜底。
        }
        refresh()
    }

    override fun onCleared() {
        try {
            getApplication<Application>().contentResolver
                .unregisterContentObserver(calendarObserver)
        } catch (_: Exception) {
            // 注销失败无副作用，进程回收时系统会清理。
        }
        super.onCleared()
    }

    /**
     * 回到前台时调用：重查权限（可能在系统设置里刚授权/撤销）、
     * 更新 today（跨午夜），并刷新事件与特殊日。
     */
    fun onResume() {
        val application = getApplication<Application>()
        val read = ContextCompat.checkSelfPermission(
            application,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(
            application,
            Manifest.permission.WRITE_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        _uiState.update {
            it.copy(
                permissionGranted = read,
                writeGranted = write,
                today = LocalDate.now(),
            )
        }
        refresh()
        refreshSpecials()
    }

    /** 数据整表变更后（恢复备份/导入）强制刷新事件与特殊日，不走窗口覆盖跳过。 */
    fun forceRefreshAll() {
        loadedFrom = null
        loadedTo = null
        specialsLoadedFrom = null
        specialsLoadedTo = null
        refresh()
        refreshSpecials()
    }

    fun onPermissionResult(readGranted: Boolean, writeGranted: Boolean) {
        _uiState.update {
            it.copy(permissionGranted = readGranted, writeGranted = writeGranted)
        }
        if (readGranted) {
            refresh()
            if (_uiState.value.viewMode == CalendarViewMode.YEAR) loadYearEventDates()
            val query = _uiState.value.searchQuery
            if (query.isNotBlank()) search(query)
        }
    }

    /** [month] 相对 pager 原点的月偏移。 */
    private fun monthOffset(month: YearMonth): Int =
        (month.year - baseMonth.year) * 12 + (month.monthValue - baseMonth.monthValue)

    /** 把月份钳制进 pager 可达范围（±[PAGER_MONTH_RANGE] 月）。 */
    private fun clampMonth(month: YearMonth): YearMonth =
        baseMonth.plusMonths(
            monthOffset(month).coerceIn(-PAGER_MONTH_RANGE, PAGER_MONTH_RANGE).toLong(),
        )

    /** 把日期钳制进 pager 可达范围，钳制后保留日号（月末钳制）。 */
    private fun clampDate(date: LocalDate): LocalDate {
        val month = YearMonth.from(date)
        val clamped = clampMonth(month)
        return if (clamped == month) date else CalendarDates.sameDayInMonth(date, clamped)
    }

    fun selectDate(date: LocalDate) {
        val clamped = clampDate(date)
        if (clamped == _uiState.value.selectedDate) return
        _uiState.update {
            it.copy(selectedDate = clamped, visibleMonth = YearMonth.from(clamped))
        }
        refreshIfNeeded()
    }

    fun onVisibleMonthChanged(month: YearMonth) {
        val state = _uiState.value
        val clamped = clampMonth(month)
        if (clamped == state.visibleMonth) return
        val day = minOf(state.selectedDate.dayOfMonth, clamped.lengthOfMonth())
        _uiState.update {
            it.copy(visibleMonth = clamped, selectedDate = clamped.atDay(day))
        }
        refreshIfNeeded()
    }

    fun toggleCollapsed() {
        _uiState.update { it.copy(collapsed = !it.collapsed) }
    }

    fun goToday() {
        selectDate(LocalDate.now())
        if (_uiState.value.viewMode == CalendarViewMode.YEAR) loadYearEventDates()
    }

    fun shiftWeek(weeks: Long) = selectDate(_uiState.value.selectedDate.plusWeeks(weeks))

    fun setViewMode(mode: CalendarViewMode) {
        if (_uiState.value.viewMode == mode) return
        _uiState.update { it.copy(viewMode = mode) }
        if (mode == CalendarViewMode.YEAR) loadYearEventDates()
        if (mode == CalendarViewMode.AGENDA) refreshIfNeeded()
    }

    /** 年视图点某天：选中并切回月视图。 */
    fun selectDateAndShowMonth(date: LocalDate) {
        _uiState.update { it.copy(viewMode = CalendarViewMode.MONTH) }
        selectDate(date)
    }

    /** 年视图点月份标题：跳到该月（选中日平移同日）并切回月视图。 */
    fun openMonth(month: YearMonth) {
        val date = CalendarDates.sameDayInMonth(_uiState.value.selectedDate, month)
        _uiState.update { it.copy(viewMode = CalendarViewMode.MONTH) }
        selectDate(date)
    }

    fun shiftYear(years: Long) {
        // 先按月偏移钳制再拼日期：连点下一年越过 pager 边缘时停在边缘年，
        // 标题/网格/议程一致；也避免 plusYears 无限累加溢出年份。
        val state = _uiState.value
        val targetMonth = clampMonth(state.visibleMonth.plusMonths(years * 12))
        val date = CalendarDates.sameDayInMonth(state.selectedDate, targetMonth)
        if (date == state.selectedDate) return
        _uiState.update {
            it.copy(selectedDate = date, visibleMonth = targetMonth)
        }
        refresh()
        loadYearEventDates()
    }

    /** 加载选中日所在年份的事件日期集合（年视图圆点）。 */
    fun loadYearEventDates() {
        val state = _uiState.value
        if (!state.permissionGranted) return
        val year = state.selectedDate.year
        yearJob?.cancel()
        yearJob = viewModelScope.launch {
            val dates = withContext(Dispatchers.IO) {
                val result = mutableSetOf<LocalDate>()
                for (event in repository.queryEvents(
                    LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31),
                )) {
                    for (date in event.dates(
                        windowStart = LocalDate.of(year, 1, 1),
                        windowEnd = LocalDate.of(year, 12, 31),
                    )) if (date.year == year) result += date
                }
                result
            }
            // 加载期间用户已切年，旧结果不覆盖。
            if (_uiState.value.selectedDate.year != year) return@launch
            _uiState.update { it.copy(yearEventDates = dates) }
        }
    }

    /** 事件搜索（标题/地点/备注）；空查询清空结果。快速输入时取消上一轮。 */
    fun search(query: String) {
        val trimmed = query.trim()
        searchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(searchQuery = "", searchResults = emptyList(), searching = false)
            }
            return
        }
        _uiState.update { it.copy(searchQuery = trimmed, searching = true) }
        if (!_uiState.value.permissionGranted) {
            _uiState.update { it.copy(searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                repository.searchEvents(trimmed)
            }
            if (_uiState.value.searchQuery != trimmed) return@launch
            _uiState.update { it.copy(searchResults = results, searching = false) }
        }
    }

    /**
     * 所需窗口：可见月 ±1 月的月格（pager 常驻相邻页的圆点也要准），
     * 与议程往后 45 天取并集。月格范围按设置里的周起始日算，
     * 否则周一/周六起始时边缘补位日的圆点恒缺。
     */
    private fun neededWindow(state: HomeUiState): Pair<LocalDate, LocalDate> {
        val firstDayOfWeek = SettingsStore.state.value.firstDayOfWeek
        val from = minOf(
            CalendarDates.monthGrid(state.visibleMonth.minusMonths(1), firstDayOfWeek).first(),
            state.selectedDate,
        )
        val to = maxOf(
            CalendarDates.monthGrid(state.visibleMonth.plusMonths(1), firstDayOfWeek).last(),
            state.selectedDate.plusDays(45),
        )
        return from to to
    }

    /**
     * 预取窗口：比所需窗口宽一圈（可见月 ±2 月、选中日往后 90 天）。
     * 滑一月后所需窗口仍被已加载窗口覆盖，不必每滑一月全量查询一轮；
     * 大约每滑 2~3 月才真正刷新一次。
     */
    private fun loadWindow(state: HomeUiState): Pair<LocalDate, LocalDate> {
        val firstDayOfWeek = SettingsStore.state.value.firstDayOfWeek
        val from = minOf(
            CalendarDates.monthGrid(state.visibleMonth.minusMonths(2), firstDayOfWeek).first(),
            state.selectedDate,
        )
        val to = maxOf(
            CalendarDates.monthGrid(state.visibleMonth.plusMonths(2), firstDayOfWeek).last(),
            state.selectedDate.plusDays(90),
        )
        return from to to
    }

    /** 选中日/可见月变化时调用：已加载窗口够用就不重复查询（点日期/滑月不再全量查）。 */
    private fun refreshIfNeeded() {
        val state = _uiState.value
        val (from, to) = neededWindow(state)
        val lf = loadedFrom
        val lt = loadedTo
        if (lf != null && lt != null && !from.isBefore(lf) && !to.isAfter(lt)) return
        refresh()
    }

    fun refresh() {
        val state = _uiState.value
        val (from, to) = loadWindow(state)
        refreshSpecialsIfNeeded(from, to)
        if (!state.permissionGranted) {
            loadedFrom = from
            loadedTo = to
            return
        }
        // 不再翻 loading 标志：UI 从没读过它，翻一次就是一轮全树重组。
        // 快速滑月时取消上一轮查询，避免旧窗口结果后到、覆盖新窗口。
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // 查询 + 按日分组排序都在 IO 线程，主线程只收结果。
            val byDate = withContext(Dispatchers.IO) {
                val events = repository.queryEvents(from, to)
                val grouped = mutableMapOf<LocalDate, MutableList<CalendarEvent>>()
                for (event in events) {
                    for (date in event.dates(windowStart = from, windowEnd = to)) {
                        grouped.getOrPut(date) { mutableListOf() } += event
                    }
                }
                grouped.mapValues { (_, list) ->
                    list.sortedWith(
                        compareByDescending<CalendarEvent> { event -> event.allDay }
                            .thenBy { event -> event.beginMillis },
                    )
                }
            }
            loadedFrom = from
            loadedTo = to
            _uiState.update {
                it.copy(eventsByDate = byDate, eventDates = byDate.keys)
            }
        }
        if (state.viewMode == CalendarViewMode.YEAR) loadYearEventDates()
    }

    /** 生日/纪念/倒计时增删后调用：强制重算当前预取窗口的发生表。 */
    fun refreshSpecials() {
        val (from, to) = loadWindow(_uiState.value)
        refreshSpecials(from, to)
    }

    /**
     * refresh() 连带调用：生日表已覆盖目标窗口就不重读。
     * 事件保存/删除、设置变更都会走 refresh()，与生日表无关，
     * 没必要每次连带全表重算（含农历发生推算）。
     */
    private fun refreshSpecialsIfNeeded(from: LocalDate, to: LocalDate) {
        val lf = specialsLoadedFrom
        val lt = specialsLoadedTo
        if (lf != null && lt != null && !from.isBefore(lf) && !to.isAfter(lt)) return
        refreshSpecials(from, to)
    }

    private fun refreshSpecials(from: LocalDate, to: LocalDate) {
        // 先记窗口再启动：进行中的一轮也算已覆盖，避免重复排队；
        // 被更新的一轮取消时，新一轮会覆盖这两个字段。
        specialsLoadedFrom = from
        specialsLoadedTo = to
        specialsJob?.cancel()
        specialsJob = viewModelScope.launch {
            val grouped = withContext(Dispatchers.Default) {
                val days: List<SpecialDay> = specialDayRepository.load()
                SpecialDays.occurrencesBetween(days, from, to, LunarCalendar::lunarToSolar)
                    .groupBy { occurrence -> occurrence.date }
            }
            _uiState.update {
                it.copy(specialsByDate = grouped, specialDates = grouped.keys)
            }
        }
    }
}
