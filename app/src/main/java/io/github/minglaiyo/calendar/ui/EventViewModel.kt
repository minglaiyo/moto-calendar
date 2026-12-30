package io.github.minglaiyo.calendar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.EventDetail
import io.github.minglaiyo.calendar.domain.ConflictSlot
import io.github.minglaiyo.calendar.domain.EventConflicts
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.decodeEventDraft
import io.github.minglaiyo.calendar.domain.encodeToString
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EventUiState(
    val loading: Boolean = false,
    val saving: Boolean = false,
    val detail: EventDetail? = null,
    val calendars: List<CalendarInfo> = emptyList(),
    /** 编辑器初始草稿；null 表示还没加载完。 */
    val editorDraft: EventDraft? = null,
    val error: String? = null,
)

/**
 * 事件详情/编辑的数据层：详情加载、编辑器草稿准备、保存、删除。
 *
 * 竞态防护：详情/准备共用一个 Job + generation，旧请求后到不覆盖新页面
 * （看 A 慢加载、返回打开 B，A 的结果不能盖掉 B 更不能删错）；
 * 保存/删除期间 saving 锁导航（UI 层），回调只认当前 generation。
 * 草稿防抖写 SavedStateHandle（停止输入 500ms 后落盘），进程死亡恢复后
 * 编辑器不死页、输入不丢；每敲一字全量序列化太贵，长备注可感知延迟。
 */
class EventViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val repository = CalendarRepository(application)

    /** 编辑器当前草稿（旋转/进程死亡恢复未保存输入；prepare 时清空）。 */
    var currentDraft: EventDraft? = null
        private set

    private val _uiState = MutableStateFlow(EventUiState())
    val uiState: StateFlow<EventUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var draftWriteJob: Job? = null
    private var generation = 0

    init {
        // 进程死亡恢复：草稿还在就直接进编辑器，并补查日历列表。
        val restored = decodeEventDraft(savedStateHandle[KEY_DRAFT])
        if (restored != null) {
            currentDraft = restored
            _uiState.update { it.copy(editorDraft = restored) }
            val gen = ++generation
            loadJob = viewModelScope.launch {
                val calendars = withContext(Dispatchers.IO) { repository.queryCalendars() }
                if (gen == generation) {
                    _uiState.update { it.copy(calendars = calendars) }
                }
            }
        }
    }

    fun onDraftChanged(draft: EventDraft) {
        currentDraft = draft
        // 防抖：连续输入只取消重排，停手 500ms 才全量序列化写 SavedStateHandle。
        draftWriteJob?.cancel()
        draftWriteJob = viewModelScope.launch {
            delay(DRAFT_WRITE_DEBOUNCE_MS)
            savedStateHandle[KEY_DRAFT] = draft.encodeToString()
        }
    }

    /** 立即落盘待写的草稿（保存前调用，进程在保存中被杀也能恢复最新输入）。 */
    private fun flushDraftWrite() {
        draftWriteJob?.cancel()
        draftWriteJob = null
        currentDraft?.let { savedStateHandle[KEY_DRAFT] = it.encodeToString() }
    }

    /** 放弃/离开编辑器时清掉恢复草稿，避免下次冷启冒出旧输入。 */
    fun clearEditorDraft() {
        // 先取消待写任务，否则它会在清掉之后把旧草稿写回来。
        draftWriteJob?.cancel()
        draftWriteJob = null
        currentDraft = null
        savedStateHandle.remove<String>(KEY_DRAFT)
    }

    fun loadDetail(eventId: Long) {
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, detail = null, error = null) }
        loadJob = viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) { repository.queryEvent(eventId) }
            if (gen != generation) return@launch
            _uiState.update {
                it.copy(
                    loading = false,
                    detail = detail,
                    error = if (detail == null) "事件不存在或无权读取" else null,
                )
            }
        }
    }

    /** 新建草稿：默认选中日下一整点开始、1 小时，日历选第一个可写的。 */
    fun prepareNewDraft(
        date: LocalDate,
        hour: Int? = null,
        prefill: InsertPrefill? = null,
    ) {
        clearEditorDraft()
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, editorDraft = null, error = null) }
        loadJob = viewModelScope.launch {
            val calendars = withContext(Dispatchers.IO) { repository.queryCalendars() }
            if (gen != generation) return@launch
            val now = LocalDateTime.now()
            val start = if (hour != null) {
                LocalDateTime.of(date, LocalTime.of(hour.coerceIn(0, 23), 0))
            } else if (date == now.toLocalDate()) {
                now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
            } else {
                LocalDateTime.of(date, LocalTime.of(9, 0))
            }
            val defaultReminder = SettingsStore.current(getApplication<Application>())
                .defaultReminderMinutes
            val draft = EventDraft(
                calendarId = calendars.firstOrNull { cal -> cal.canCreate }?.id,
                start = start,
                end = start.plusHours(1),
                reminders = if (defaultReminder >= 0) {
                    listOf(EventReminder(defaultReminder))
                } else {
                    emptyList()
                },
            ).let { base ->
                if (prefill == null) {
                    base
                } else {
                    val zone = if (prefill.allDay) {
                        java.time.ZoneOffset.UTC
                    } else {
                        java.time.ZoneId.systemDefault()
                    }
                    val prefilledEnd = prefill.endMillis?.let {
                        java.time.LocalDateTime.ofInstant(
                            java.time.Instant.ofEpochMilli(it),
                            zone,
                        )
                    }?.takeIf { it.isAfter(base.start) }
                    base.copy(
                        title = prefill.title,
                        allDay = prefill.allDay,
                        end = prefilledEnd ?: base.end,
                    )
                }
            }
            currentDraft = draft
            savedStateHandle[KEY_DRAFT] = draft.encodeToString()
            _uiState.update {
                it.copy(loading = false, calendars = calendars, editorDraft = draft)
            }
        }
    }

    /**
     * 统一新建页在日程与生日/纪念/倒计时/提醒间切换时同步名称与日期：
     * 切回日程时标题与开始日跟上特殊日表单，起止时刻与时长不变。
     */
    fun syncCreateFields(title: String, date: LocalDate) {
        val draft = currentDraft ?: return
        val shift = ChronoUnit.DAYS.between(draft.start.toLocalDate(), date)
        val synced = draft.copy(
            title = title,
            start = draft.start.plusDays(shift),
            end = draft.end.plusDays(shift),
        )
        currentDraft = synced
        onDraftChanged(synced)
    }

    fun prepareEditDraft(
        eventId: Long,
        singleInstance: Boolean = false,
        instanceBeginMillis: Long = 0L,
        instanceEndMillis: Long = 0L,
    ) {
        clearEditorDraft()
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, editorDraft = null, error = null) }
        loadJob = viewModelScope.launch {
            val (detail, calendars) = withContext(Dispatchers.IO) {
                repository.queryEvent(eventId) to repository.queryCalendars()
            }
            if (gen != generation) return@launch
            val draft = detail?.toDraft(
                singleInstance = singleInstance,
                instanceBeginMillis = instanceBeginMillis,
                instanceEndMillis = instanceEndMillis,
            )
            currentDraft = draft
            if (draft != null) {
                savedStateHandle[KEY_DRAFT] = draft.encodeToString()
            }
            _uiState.update {
                it.copy(
                    loading = false,
                    calendars = calendars,
                    detail = detail,
                    editorDraft = draft,
                    error = if (detail == null) "事件不存在或无权读取" else null,
                )
            }
        }
    }

    /**
     * 保存前查时间冲突：查询草稿起止日（前后各放宽一天覆盖跨时区）内的事件实例，
     * 用 [EventConflicts] 过滤；回调在主线程序列上触发（generation 不匹配则丢弃）。
     */
    fun findConflicts(draft: EventDraft, onResult: (List<ConflictSlot>) -> Unit) {
        if (draft.validationError() != null) return
        val gen = ++generation
        loadJob?.cancel()
        viewModelScope.launch {
            val conflicts = withContext(Dispatchers.IO) {
                val zone = draft.effectiveZone()
                val target = ConflictSlot(
                    eventId = draft.eventId,
                    title = draft.title.trim().ifBlank { "（无标题）" },
                    startMillis = draft.startMillis(zone),
                    endMillis = draft.endMillis(zone),
                    allDay = draft.allDay,
                )
                val from = draft.start.toLocalDate().minusDays(1)
                val to = draft.end.toLocalDate().plusDays(1)
                val candidates = repository.queryEvents(from, to).map { event ->
                    ConflictSlot(
                        eventId = event.eventId,
                        title = event.title,
                        startMillis = event.beginMillis,
                        endMillis = event.endMillis,
                        allDay = event.allDay,
                    )
                }
                EventConflicts.find(target, candidates)
            }
            if (gen == generation) onResult(conflicts)
        }
    }

    /** 保存；成功回调新/原事件 id，失败留在编辑器并报错。保存中不接受第二次。 */
    fun save(draft: EventDraft, onSaved: (Long) -> Unit) {
        if (_uiState.value.saving) return
        flushDraftWrite()
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val savedId = withContext(Dispatchers.IO) { repository.saveEvent(draft) }
            if (gen != generation) return@launch
            _uiState.update {
                it.copy(
                    saving = false,
                    error = if (savedId == null) "保存失败：日历不可写或权限不足" else null,
                )
            }
            if (savedId != null) {
                clearEditorDraft()
                onSaved(savedId)
            }
        }
    }

    fun delete(eventId: Long, onDeleted: () -> Unit) {
        if (_uiState.value.saving) return
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { repository.deleteEvent(eventId) }
            if (gen != generation) return@launch
            _uiState.update {
                it.copy(
                    saving = false,
                    error = if (!deleted) "删除失败：日历不可写或权限不足" else null,
                )
            }
            if (deleted) onDeleted()
        }
    }

    /** 仅此次删除重复事件的一次实例（取消例外），成功回调同 [delete]。 */
    fun deleteInstance(
        eventId: Long,
        instanceBeginMillis: Long,
        allDay: Boolean,
        onDeleted: () -> Unit,
    ) {
        if (_uiState.value.saving) return
        val gen = ++generation
        loadJob?.cancel()
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                repository.deleteEventInstance(eventId, instanceBeginMillis, allDay)
            }
            if (gen != generation) return@launch
            _uiState.update {
                it.copy(
                    saving = false,
                    error = if (!deleted) "删除失败：日历不可写或权限不足" else null,
                )
            }
            if (deleted) onDeleted()
        }
    }

    fun clearError() = _uiState.update { it.copy(error = null) }

    private companion object {
        const val KEY_DRAFT = "editorDraft"
        const val DRAFT_WRITE_DEBOUNCE_MS = 500L
    }
}
