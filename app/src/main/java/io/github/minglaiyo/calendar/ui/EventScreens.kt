package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.domain.ConflictSlot
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.REMINDER_PRESETS
import io.github.minglaiyo.calendar.domain.RepeatEnd
import io.github.minglaiyo.calendar.domain.RepeatFreq
import io.github.minglaiyo.calendar.domain.formatDate
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId


private enum class EditorDialog { NONE, CALENDAR, REPEAT, REMINDER, START_DATE, START_TIME, END_DATE, END_TIME, UNTIL_DATE, TIME_ZONE }

/**
 * 事件编辑器：新建（eventId == null）/编辑共用。行序对原版：
 * 标题/全天/起止 → 重复 → 提醒 → 地点 → 日历/颜色 → 备注；选择类弹窗走底部页。
 * [sessionKey] 每次打开递增，保证草稿状态不串上一次编辑。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventEditorScreen(
    sessionKey: Int,
    viewModel: EventViewModel,
    onBack: () -> Unit,
    onSaved: (Long, EventDraft) -> Unit,
    // 统一新建页：非 null 时页内可选类型（日程/生日/纪念/倒计时/提醒），
    // 切到特殊日类型由外层在同一新建流程内换表单，名称/日期先经
    // onCreateFieldsChange 同步过去，不跳独立入口页。
    createType: String? = null,
    onCreateTypeChange: ((String) -> Unit)? = null,
    onCreateFieldsChange: ((String, java.time.LocalDate) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val initialDraft = state.editorDraft

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (initialDraft == null) {
                ScreenTopBar(title = "编辑事件", onBack = onBack)
                // 加载/报错分支也要拦系统返回回上一页，否则直接退应用。
                Box(
                    Modifier.fillMaxSize().then(predictiveBackModifier(onBack = onBack)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.loading) {
                        CircularProgressIndicator()
                    } else {
                        Text(
                            state.error ?: "加载失败",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                return@Column
            }

            var draft by remember(sessionKey) {
                mutableStateOf(viewModel.currentDraft ?: initialDraft)
            }
            LaunchedEffect(draft) { viewModel.onDraftChanged(draft) }
            var dialog by remember(sessionKey) { mutableStateOf(EditorDialog.NONE) }
            var confirmDiscard by remember(sessionKey) { mutableStateOf(false) }
            // 保存前冲突检查：有重叠时先弹确认（草稿快照 + 冲突列表）。
            var pendingConflict by remember(sessionKey) {
                mutableStateOf<Pair<EventDraft, List<ConflictSlot>>?>(null)
            }
            var checkingConflicts by remember(sessionKey) { mutableStateOf(false) }
            val dirty = draft != initialDraft
            val validationError = draft.validationError()

            // 保存中冻结编辑：控件全禁用（键盘也改不了草稿），不只靠触摸遮罩。
            val editable = !state.saving
            fun tryBack() {
                if (state.saving) return
                if (dirty) confirmDiscard = true else onBack()
            }
            // 点保存：先查冲突；无冲突直接保存，有冲突弹确认框由用户决定。
            fun requestSave() {
                if (state.saving || checkingConflicts) return
                val snapshot = draft
                checkingConflicts = true
                viewModel.findConflicts(snapshot) { conflicts ->
                    checkingConflicts = false
                    if (conflicts.isEmpty()) {
                        viewModel.save(snapshot) { id -> onSaved(id, snapshot) }
                    } else {
                        pendingConflict = snapshot to conflicts
                    }
                }
            }
            // 预返回容器包住顶栏与表单：始终拦截，saving 时 tryBack 吞掉，
            // 有未保存修改时滑完弹放弃确认（enabled=false 会撤拦截退应用）。
            Box(modifier = predictiveBackModifier(onBack = ::tryBack).weight(1f)) {
            Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopBar(
                title = when {
                    draft.eventId != null -> "编辑事件"
                    onCreateTypeChange != null -> "新建"
                    else -> "新建事件"
                },
                onBack = ::tryBack,
                backEnabled = !state.saving,
            ) {
                Button(
                    onClick = { requestSave() },
                    enabled = validationError == null && !state.saving && !checkingConflicts,
                    shape = RoundedCornerShape(percent = 50),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        when {
                            state.saving -> "保存中"
                            checkingConflicts -> "检查中"
                            else -> "保存"
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 边到边下窗口不再自动缩高：表单区自身吃掉输入法高度，
                    // 键盘弹起时可视区缩到键盘上方，聚焦的输入框随滚动露出。
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (draft.eventId == null && onCreateTypeChange != null) {
                    CreateTypeSelector(createType ?: "EVENT") { type ->
                        onCreateFieldsChange?.invoke(
                            draft.title,
                            draft.start.toLocalDate(),
                        )
                        onCreateTypeChange(type)
                    }
                }
                if (draft.originalEventId != null) {
                    Text(
                        "仅修改这一次，系列其余重复不变",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (draft.repeat.isRepeating && draft.eventId != null) {
                    Text(
                        "重复事件：修改将应用于整个系列",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.error?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error)
                }

                SectionCard {
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { draft = draft.copy(title = it) },
                        enabled = editable,
                        label = { Text("标题") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "全天",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = draft.allDay,
                            // 复杂重复系列连同时间一起锁定，防例外实例错位。
                            enabled = editable && !draft.recurrenceLocked,
                            onCheckedChange = { allDay ->
                                draft = if (allDay) {
                                    val endDate = if (
                                        draft.end.toLocalTime() == LocalTime.MIDNIGHT &&
                                        draft.end.toLocalDate().isAfter(draft.start.toLocalDate())
                                    ) {
                                        draft.end.toLocalDate().minusDays(1)
                                    } else {
                                        draft.end.toLocalDate()
                                    }
                                    draft.copy(
                                        allDay = true,
                                        start = draft.start.toLocalDate().atStartOfDay(),
                                        end = endDate.atStartOfDay(),
                                    )
                                } else {
                                    val start = draft.start.toLocalDate()
                                        .atTime(LocalTime.of(9, 0))
                                    val end = draft.end.toLocalDate()
                                        .atTime(LocalTime.of(10, 0))
                                    draft.copy(
                                        allDay = false,
                                        start = start,
                                        end = if (end.isAfter(start)) end else start.plusHours(1),
                                        // 全天原时区是 UTC，转定时改回系统时区锚定。
                                        timeZoneId = draft.timeZoneId
                                            ?.takeIf { it != "UTC" },
                                    )
                                }
                            },
                        )
                    }
                    DateTimeRow(
                        label = "开始",
                        dateText = formatDate(draft.start.toLocalDate()),
                        timeText = if (draft.allDay) {
                            null
                        } else {
                            draft.start.format(TIME_FORMAT)
                        },
                        onDateClick = { dialog = EditorDialog.START_DATE },
                        onTimeClick = { dialog = EditorDialog.START_TIME },
                        enabled = editable && !draft.recurrenceLocked,
                    )
                    DateTimeRow(
                        label = "结束",
                        dateText = formatDate(draft.end.toLocalDate()),
                        timeText = if (draft.allDay) {
                            null
                        } else {
                            draft.end.format(TIME_FORMAT)
                        },
                        onDateClick = { dialog = EditorDialog.END_DATE },
                        onTimeClick = { dialog = EditorDialog.END_TIME },
                        enabled = editable && !draft.recurrenceLocked,
                    )
                    // 时区可选择（原版编辑页时区行）；全天事件固定 UTC，不显示也不改。
                    // draft.timeZoneId 为 null 表示跟随系统时区。
                    if (!draft.allDay) {
                        val systemZoneId = ZoneId.systemDefault().id
                        EventClickRow(
                            "时区",
                            draft.timeZoneId ?: "${systemZoneId}（系统时区）",
                            enabled = editable && !draft.recurrenceLocked,
                        ) { dialog = EditorDialog.TIME_ZONE }
                    }
                    if (validationError != null) {
                        Text(
                            validationError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }

                SectionCard {
                    if (draft.originalEventId != null) {
                        EventInfoRow("重复", "不重复（仅此次）")
                    } else if (draft.recurrenceLocked) {
                        // RDATE/EXDATE/例外实例等复杂结构：重复不可改，防改坏系列。
                        EventInfoRow("重复", draft.repeat.summary() + "（含例外，时间与重复已锁定）")
                    } else {
                        EventClickRow("重复", draft.repeat.summary(), enabled = editable) {
                            dialog = EditorDialog.REPEAT
                        }
                    }
                    if (draft.repeat.customRule == null &&
                        draft.repeat.freq != RepeatFreq.NONE
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "间隔",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(72.dp),
                            )
                            Stepper(
                                value = draft.repeat.interval,
                                min = 1,
                                max = 99,
                                enabled = editable && !draft.recurrenceLocked,
                                onChange = {
                                    draft = draft.copy(
                                        repeat = draft.repeat.copy(interval = it),
                                    )
                                },
                            )
                            Text(
                                draft.repeat.freq.unitLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChoiceChip(
                                "永不结束",
                                draft.repeat.end == RepeatEnd.NEVER,
                                enabled = editable && !draft.recurrenceLocked,
                            ) {
                                draft = draft.copy(
                                    repeat = draft.repeat.copy(end = RepeatEnd.NEVER),
                                )
                            }
                            ChoiceChip(
                                "按次数",
                                draft.repeat.end == RepeatEnd.COUNT,
                                enabled = editable && !draft.recurrenceLocked,
                            ) {
                                draft = draft.copy(
                                    repeat = draft.repeat.copy(end = RepeatEnd.COUNT),
                                )
                            }
                            ChoiceChip(
                                "按日期",
                                draft.repeat.end == RepeatEnd.UNTIL,
                                enabled = editable && !draft.recurrenceLocked,
                            ) {
                                draft = draft.copy(
                                    repeat = draft.repeat.copy(
                                        end = RepeatEnd.UNTIL,
                                        untilDate = draft.repeat.untilDate
                                            ?: draft.start.toLocalDate().plusMonths(3),
                                    ),
                                )
                            }
                        }
                        when (draft.repeat.end) {
                            RepeatEnd.COUNT -> Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "次数",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(72.dp),
                                )
                                Stepper(
                                    value = draft.repeat.count,
                                    min = 1,
                                    max = 999,
                                    enabled = editable && !draft.recurrenceLocked,
                                    onChange = {
                                        draft = draft.copy(
                                            repeat = draft.repeat.copy(count = it),
                                        )
                                    },
                                )
                                Text(
                                    "次",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            RepeatEnd.UNTIL -> EventClickRow(
                                "截止日期",
                                draft.repeat.untilDate?.let { formatDate(it) } ?: "未设置",
                                enabled = editable && !draft.recurrenceLocked,
                            ) { dialog = EditorDialog.UNTIL_DATE }
                            RepeatEnd.NEVER -> Unit
                        }
                    }
                }

                SectionCard {
                    Text(
                        "提醒",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    if (draft.reminders.isEmpty()) {
                        Text(
                            "无提醒",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    for (reminder in draft.reminders.sortedWith(
                        compareBy({ it.minutes }, { it.method }),
                    )) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                reminderLabel(reminder),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    draft = draft.copy(
                                        reminders = draft.reminders - reminder,
                                    )
                                },
                                enabled = editable,
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "移除提醒")
                            }
                        }
                    }
                    TextButton(
                        onClick = { dialog = EditorDialog.REMINDER },
                        enabled = editable,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加提醒")
                    }
                }

                // 原版行序：标题/全天/起止 → 重复 → 提醒 → 地点 → 日历/颜色 → 备注。
                SectionCard {
                    OutlinedTextField(
                        value = draft.location,
                        onValueChange = { draft = draft.copy(location = it) },
                        enabled = editable,
                        label = { Text("地点") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                }

                SectionCard {
                    val calendar = state.calendars.firstOrNull { it.id == draft.calendarId }
                    val calendarLabel = calendar?.let {
                        listOfNotNull(it.displayName, it.accountName).joinToString(" · ")
                    } ?: "没有可写的日历"
                    if (draft.eventId == null) {
                        EventClickRow("日历", calendarLabel, enabled = editable) {
                            dialog = EditorDialog.CALENDAR
                        }
                    } else {
                        // 已有事件禁止换日历（新建+删旧会丢参会人/例外实例）。
                        EventInfoRow("日历", calendarLabel)
                    }
                    Text(
                        "颜色",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        // 跟随日历颜色
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    calendar?.color?.let { Color(it) }
                                        ?: CalendarColors.accent,
                                )
                                .then(
                                    if (draft.color == null) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable(role = Role.Button, enabled = editable) {
                                    draft = draft.copy(color = null)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "随",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        for (color in EVENT_COLORS) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .then(
                                        if (draft.color == color) {
                                            Modifier.border(
                                                2.dp,
                                                MaterialTheme.colorScheme.onSurface,
                                                CircleShape,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable(role = Role.Button, enabled = editable) {
                                        draft = draft.copy(color = color)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (draft.color == color) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "已选颜色",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                SectionCard {
                    OutlinedTextField(
                        value = draft.description,
                        onValueChange = { draft = draft.copy(description = it) },
                        enabled = editable,
                        label = { Text("备注") },
                        minLines = 3,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }

            when (dialog) {
                EditorDialog.NONE -> Unit
                EditorDialog.START_DATE -> DatePickDialog(
                    initial = draft.start.toLocalDate(),
                    onDismiss = { dialog = EditorDialog.NONE },
                    onPick = { date ->
                        val span = java.time.Duration.between(draft.start, draft.end)
                        val newStart = LocalDateTime.of(date, draft.start.toLocalTime())
                        draft = draft.copy(start = newStart, end = newStart.plus(span))
                    },
                )
                EditorDialog.END_DATE -> DatePickDialog(
                    initial = draft.end.toLocalDate(),
                    onDismiss = { dialog = EditorDialog.NONE },
                    onPick = { date ->
                        draft = draft.copy(
                            end = LocalDateTime.of(date, draft.end.toLocalTime()),
                        )
                    },
                )
                EditorDialog.UNTIL_DATE -> DatePickDialog(
                    initial = draft.repeat.untilDate ?: draft.start.toLocalDate(),
                    onDismiss = { dialog = EditorDialog.NONE },
                    onPick = { date ->
                        draft = draft.copy(repeat = draft.repeat.copy(untilDate = date))
                    },
                )
                EditorDialog.START_TIME -> TimePickDialog(
                    initial = draft.start.toLocalTime(),
                    onDismiss = { dialog = EditorDialog.NONE },
                    onPick = { time ->
                        val span = java.time.Duration.between(draft.start, draft.end)
                        val newStart = LocalDateTime.of(draft.start.toLocalDate(), time)
                        draft = draft.copy(start = newStart, end = newStart.plus(span))
                    },
                )
                EditorDialog.END_TIME -> TimePickDialog(
                    initial = draft.end.toLocalTime(),
                    onDismiss = { dialog = EditorDialog.NONE },
                    onPick = { time ->
                        draft = draft.copy(
                            end = LocalDateTime.of(draft.end.toLocalDate(), time),
                        )
                    },
                )
                EditorDialog.TIME_ZONE -> CalendarBottomSheet(
                    title = "选择时区",
                    onDismiss = { dialog = EditorDialog.NONE },
                ) {
                        Column {
                            val systemZoneId = ZoneId.systemDefault().id
                            val currentZoneId = draft.timeZoneId
                            // 选项三元组：主文案、副文案、写入值（null = 跟随系统时区）。
                            // 原时区不在常用表里时单独置顶，保证当前项可见可保留；
                            // 常用表里与系统时区重复的一项去掉，避免两行同区。
                            val options = buildList {
                                add(Triple<String, String, String?>(
                                    "系统时区", systemZoneId, null,
                                ))
                                if (currentZoneId != null &&
                                    currentZoneId != systemZoneId &&
                                    COMMON_TIME_ZONES.none { it.first == currentZoneId }
                                ) {
                                    add(Triple<String, String, String?>(
                                        currentZoneId, "当前时区", currentZoneId,
                                    ))
                                }
                                for ((zoneId, city) in COMMON_TIME_ZONES) {
                                    if (zoneId == systemZoneId) continue
                                    add(Triple<String, String, String?>(
                                        city, zoneId, zoneId,
                                    ))
                                }
                            }
                            for (option in options) {
                                val selected = option.third == currentZoneId ||
                                    (option.third == null &&
                                        currentZoneId == systemZoneId)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(role = Role.Button, enabled = editable) {
                                            // 全天事件不改时区（行已隐藏，这里再守一道）；
                                            // 只换锚定时区，墙钟起止时间保持不变。
                                            if (!draft.allDay) {
                                                draft = draft.copy(
                                                    timeZoneId = option.third,
                                                )
                                            }
                                            dialog = EditorDialog.NONE
                                        }
                                        .padding(vertical = 12.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            option.first,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                        )
                                        Text(
                                            option.second,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = "当前时区",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                }
                EditorDialog.CALENDAR -> CalendarBottomSheet(
                    title = "选择日历",
                    onDismiss = { dialog = EditorDialog.NONE },
                ) {
                        Column {
                            val writable = state.calendars.filter { it.canCreate }
                            if (writable.isEmpty()) {
                                Text("没有可写的日历，请先在系统里添加日历账号。")
                            }
                            for (calendar in writable) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(role = Role.Button, enabled = editable) {
                                            draft = draft.copy(calendarId = calendar.id)
                                            dialog = EditorDialog.NONE
                                        }
                                        .padding(vertical = 12.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ColorDot(calendar.color)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            calendar.displayName,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        calendar.accountName?.let {
                                            Text(
                                                it,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (calendar.id == draft.calendarId) {
                                        Icon(Icons.Filled.Check, contentDescription = "当前日历")
                                    }
                                }
                            }
                        }
                }
                EditorDialog.REPEAT -> CalendarBottomSheet(
                    title = "重复",
                    onDismiss = { dialog = EditorDialog.NONE },
                ) {
                        Column {
                            if (draft.repeat.customRule != null) {
                                Text(
                                    "当前是自定义重复规则，选择下方任意一项将替换它。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            for (freq in RepeatFreq.entries) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(role = Role.Button, enabled = editable) {
                                            draft = draft.copy(
                                                repeat = draft.repeat.copy(
                                                    freq = freq,
                                                    customRule = null,
                                                ),
                                            )
                                            dialog = EditorDialog.NONE
                                        }
                                        .padding(vertical = 12.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        freq.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (draft.repeat.customRule == null &&
                                        draft.repeat.freq == freq
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = "当前重复")
                                    }
                                }
                            }
                        }
                }
                EditorDialog.REMINDER -> {
                    var customMinutes by remember(sessionKey) { mutableStateOf("") }
                    CalendarBottomSheet(
                        title = "添加提醒",
                        onDismiss = { dialog = EditorDialog.NONE },
                    ) {
                            Column {
                                for (minutes in REMINDER_PRESETS) {
                                    if (draft.reminders.any {
                                            it.minutes == minutes &&
                                                it.method == EventReminder.METHOD_ALERT
                                        }
                                    ) {
                                        continue
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(role = Role.Button, enabled = editable) {
                                                draft = draft.copy(
                                                    reminders = (draft.reminders + EventReminder(minutes))
                                                        .sortedBy { it.minutes },
                                                )
                                                dialog = EditorDialog.NONE
                                            }
                                            .padding(vertical = 12.dp, horizontal = 8.dp),
                                    ) {
                                        Text(
                                            reminderLabel(minutes),
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = customMinutes,
                                        enabled = editable,
                                        onValueChange = { value ->
                                            customMinutes = value.filter { it.isDigit() }
                                                .take(6)
                                        },
                                        label = { Text("自定义提前分钟") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                        ),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Button(
                                        onClick = {
                                            val minutes = customMinutes.toIntOrNull()
                                            if (minutes != null && minutes >= 0) {
                                                draft = draft.copy(
                                                    reminders = (draft.reminders + EventReminder(minutes))
                                                        .distinct()
                                                        .sortedBy { it.minutes },
                                                )
                                                dialog = EditorDialog.NONE
                                            }
                                        },
                                        enabled = editable && customMinutes.toIntOrNull() != null,
                                        shape = RoundedCornerShape(percent = 50),
                                    ) { Text("添加") }
                                }
                            }
                    }
                }
            }

            if (confirmDiscard) {
                AlertDialog(
                    onDismissRequest = { confirmDiscard = false },
                    title = { Text("放弃修改") },
                    text = { Text("有未保存的修改，确定放弃吗？") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmDiscard = false
                                onBack()
                            },
                        ) { Text("放弃", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") }
                    },
                )
            }

            // 时间冲突确认：列出重叠日程，用户可返回修改或坚持保存。
            pendingConflict?.let { (snapshot, conflicts) ->
                AlertDialog(
                    onDismissRequest = { pendingConflict = null },
                    title = { Text("时间冲突") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "与 ${conflicts.size} 个日程时间重叠" +
                                    if (snapshot.repeat.isRepeating) "（按首次发生时间检查）：" else "：",
                            )
                            for (conflict in conflicts.take(5)) {
                                Text(
                                    "· ${conflictRangeLabel(conflict)}  ${conflict.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (conflicts.size > 5) {
                                Text(
                                    "…等 ${conflicts.size} 个日程",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("仍要保存吗？")
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingConflict = null
                                viewModel.save(snapshot) { id -> onSaved(id, snapshot) }
                            },
                        ) { Text("仍然保存") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingConflict = null }) { Text("返回修改") }
                    },
                )
            }
            }
            }
        }
        // 保存中盖一层拦截触摸；键盘靠 editable 禁用控件、返回靠预返回容器吞掉。
        if (state.saving) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                        indication = null,
                        onClick = {},
                    ),
            )
        }
        }
    }
}
