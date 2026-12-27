package io.github.minglaiyo.calendar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.EventDetail
import io.github.minglaiyo.calendar.domain.EventDraft
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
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

/** 事件详情/编辑的数据层：详情加载、编辑器草稿准备、保存、删除。 */
class EventViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CalendarRepository(application)

    /** 编辑器当前草稿（旋转重建时恢复未保存输入；prepare 时清空）。 */
    var currentDraft: EventDraft? = null
        private set

    fun onDraftChanged(draft: EventDraft) {
        currentDraft = draft
    }

    private val _uiState = MutableStateFlow(EventUiState())
    val uiState: StateFlow<EventUiState> = _uiState.asStateFlow()

    fun loadDetail(eventId: Long) {
        _uiState.update { it.copy(loading = true, detail = null, error = null) }
        viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) { repository.queryEvent(eventId) }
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
    fun prepareNewDraft(date: LocalDate) {
        currentDraft = null
        _uiState.update { it.copy(loading = true, editorDraft = null, error = null) }
        viewModelScope.launch {
            val calendars = withContext(Dispatchers.IO) { repository.queryCalendars() }
            val now = LocalDateTime.now()
            val start = if (date == now.toLocalDate()) {
                now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
            } else {
                LocalDateTime.of(date, LocalTime.of(9, 0))
            }
            _uiState.update {
                it.copy(
                    loading = false,
                    calendars = calendars,
                    editorDraft = EventDraft(
                        calendarId = calendars.firstOrNull { cal -> cal.canCreate }?.id,
                        start = start,
                        end = start.plusHours(1),
                    ),
                )
            }
        }
    }

    fun prepareEditDraft(eventId: Long) {
        currentDraft = null
        _uiState.update { it.copy(loading = true, editorDraft = null, error = null) }
        viewModelScope.launch {
            val (detail, calendars) = withContext(Dispatchers.IO) {
                repository.queryEvent(eventId) to repository.queryCalendars()
            }
            _uiState.update {
                it.copy(
                    loading = false,
                    calendars = calendars,
                    detail = detail,
                    editorDraft = detail?.toDraft(),
                    error = if (detail == null) "事件不存在或无权读取" else null,
                )
            }
        }
    }

    /** 保存；成功回调新/原事件 id，失败留在编辑器并报错。 */
    fun save(draft: EventDraft, onSaved: (Long) -> Unit) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val savedId = withContext(Dispatchers.IO) { repository.saveEvent(draft) }
            _uiState.update {
                it.copy(
                    saving = false,
                    error = if (savedId == null) "保存失败：日历不可写或权限不足" else null,
                )
            }
            if (savedId != null) onSaved(savedId)
        }
    }

    fun delete(eventId: Long, onDeleted: () -> Unit) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { repository.deleteEvent(eventId) }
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
}
