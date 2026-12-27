package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.CalendarRepository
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 主界面视图模式：月（默认）/ 周 / 年。 */
enum class CalendarViewMode { MONTH, WEEK, YEAR }

data class HomeUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val visibleMonth: YearMonth = YearMonth.now(),
    val collapsed: Boolean = false,
    val permissionGranted: Boolean = false,
    val writeGranted: Boolean = false,
    val eventsByDate: Map<LocalDate, List<CalendarEvent>> = emptyMap(),
    val loading: Boolean = false,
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
) {
    val today: LocalDate get() = LocalDate.now()
}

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
     * 月 pager 的页码原点（第 240 页对应的月份）。放在 ViewModel 里跨旋转稳定；
     * 若在 Composable 里 remember，旋转后原点重置为当月，
     * pager 页码与可见月会对不上、把用户甩回当月。
     */
    val baseMonth: YearMonth = YearMonth.now()

    private var refreshJob: Job? = null
    private var yearJob: Job? = null
    private var searchJob: Job? = null
    private var specialsJob: Job? = null
    private var loadedFrom: LocalDate? = null
    private var loadedTo: LocalDate? = null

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
        refresh()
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

    fun selectDate(date: LocalDate) {
        if (date == _uiState.value.selectedDate) return
        _uiState.update {
            it.copy(selectedDate = date, visibleMonth = YearMonth.from(date))
        }
        refreshIfNeeded()
    }

    fun onVisibleMonthChanged(month: YearMonth) {
        val state = _uiState.value
        if (month == state.visibleMonth) return
        val day = minOf(state.selectedDate.dayOfMonth, month.lengthOfMonth())
        _uiState.update {
            it.copy(visibleMonth = month, selectedDate = month.atDay(day))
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
        if (mode == CalendarViewMode.WEEK) refreshIfNeeded()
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
        val date = _uiState.value.selectedDate.plusYears(years)
        _uiState.update {
            it.copy(selectedDate = date, visibleMonth = YearMonth.from(date))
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
                    for (date in event.dates()) if (date.year == year) result += date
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
     * 加载窗口：可见月前后各一月的月格范围，与议程往后 45 天取并集，
     * 一次查询喂月格圆点 + 周条 + 议程。
     */
    /** 选中日/可见月变化时调用：已加载窗口够用就不重复查询（点日期不再全量查）。 */
    private fun refreshIfNeeded() {
        val state = _uiState.value
        val (from, to) = neededWindow(state)
        val lf = loadedFrom
        val lt = loadedTo
        if (lf != null && lt != null && !from.isBefore(lf) && !to.isAfter(lt)) return
        refresh()
    }

    private fun neededWindow(state: HomeUiState): Pair<LocalDate, LocalDate> {
        val from = minOf(
            CalendarDates.monthGrid(state.visibleMonth.minusMonths(1)).first(),
            state.selectedDate,
        )
        val to = maxOf(
            CalendarDates.monthGrid(state.visibleMonth.plusMonths(1)).last(),
            state.selectedDate.plusDays(45),
        )
        return from to to
    }

    fun refresh() {
        val state = _uiState.value
        val (from, to) = neededWindow(state)
        refreshSpecials(from, to)
        if (!state.permissionGranted) {
            loadedFrom = from
            loadedTo = to
            _uiState.update { it.copy(loading = false) }
            return
        }
        _uiState.update { it.copy(loading = true) }
        // 快速滑月时取消上一轮查询，避免旧窗口结果后到、覆盖新窗口。
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // 查询 + 按日分组排序都在 IO 线程，主线程只收结果。
            val byDate = withContext(Dispatchers.IO) {
                val events = repository.queryEvents(from, to)
                val grouped = mutableMapOf<LocalDate, MutableList<CalendarEvent>>()
                for (event in events) {
                    for (date in event.dates()) {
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
                it.copy(eventsByDate = byDate, eventDates = byDate.keys, loading = false)
            }
        }
        if (state.viewMode == CalendarViewMode.YEAR) loadYearEventDates()
    }

    /** 生日/纪念/倒计时增删后调用：重算当前窗口的发生表。 */
    fun refreshSpecials() {
        val state = _uiState.value
        val from = minOf(
            CalendarDates.monthGrid(state.visibleMonth.minusMonths(1)).first(),
            state.selectedDate,
        )
        val to = maxOf(
            CalendarDates.monthGrid(state.visibleMonth.plusMonths(1)).last(),
            state.selectedDate.plusDays(45),
        )
        refreshSpecials(from, to)
    }

    private fun refreshSpecials(from: LocalDate, to: LocalDate) {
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
