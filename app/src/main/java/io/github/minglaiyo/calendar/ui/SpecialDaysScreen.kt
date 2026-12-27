package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * 生日/纪念日/倒计时（阶段 3）：本地存储 + 通知提醒，
 * 列表按最近一次发生排序，点进编辑；保存/删除后重排闹钟并回调首页刷新标记。
 */
@Composable
fun SpecialDaysScreen(
    onBack: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { SpecialDayRepository(context) }
    var days by remember { mutableStateOf(repository.load()) }
    // null=列表；id=0 新建；id>0 编辑该条。
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editorSession by remember { mutableStateOf(0) }

    // 通知权限：保存时申请（拒绝也能存，只是收不到通知）。
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val editing = editingId
    if (editing != null) {
        BackHandler { editingId = null }
        key(editorSession) {
            SpecialDayEditor(
                initial = days.firstOrNull { it.id == editing },
                onBack = { editingId = null },
                onSave = { draft ->
                    val stored = repository.upsert(draft)
                    days = repository.load()
                    SpecialDayReminder.schedule(context, stored)
                    requestNotificationPermission()
                    editingId = null
                    onChanged()
                },
                onDelete = { id ->
                    days = repository.delete(id)
                    SpecialDayReminder.cancel(context, id)
                    editingId = null
                    onChanged()
                },
            )
        }
        return
    }

    BackHandler(onBack = onBack)
    val today = LocalDate.now()
    val sorted = remember(days, today) {
        days.sortedWith(
            compareBy<SpecialDay> {
                SpecialDays.nextOccurrence(it, today, LunarCalendar::lunarToSolar)?.date
                    ?: LocalDate.MAX
            }.thenBy { it.name },
        )
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editorSession++
                    editingId = 0L
                },
                containerColor = CalendarColors.fab,
                contentColor = CalendarColors.onFab,
                shape = RoundedCornerShape(20.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新建生日纪念")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SpecialTopBar(title = "生日 · 纪念 · 倒计时", onBack = onBack)
            if (sorted.isEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "还没有生日、纪念日或倒计时",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "点右下角添加，支持公历、农历与双提醒，到时通知你。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(sorted, key = { it.id }) { day ->
                        SpecialDayCard(
                            day = day,
                            today = today,
                            onClick = {
                                editorSession++
                                editingId = day.id
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecialTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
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
        Text(
            text = title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
private fun SpecialDayCard(day: SpecialDay, today: LocalDate, onClick: () -> Unit) {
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
                    specialCountdownLabel(day, today),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                specialDateLabel(day),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            val next = SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
            val years = next?.let { SpecialDays.yearsLabel(it) } ?: ""
            val detail = listOf(
                SpecialDays.kindLabel(day.kind) +
                    if (day.isCountdown) "" else " · ${SpecialDays.basisLabel(day.basis)}",
                years,
                if (next != null && !day.isCountdown) {
                    "下次 ${next.date.year}年${next.date.monthValue}月${next.date.dayOfMonth}日" +
                        if (next.lunar) "（农历）" else ""
                } else {
                    ""
                },
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 还剩/就是今天/已过文案（列表与议程卡共用）。 */
internal fun specialCountdownLabel(day: SpecialDay, today: LocalDate): String {
    if (day.isCountdown) {
        val left = SpecialDays.countdownDaysLeft(day, today) ?: return ""
        return when {
            left == 0L -> "就是今天"
            left > 0 -> "还剩 $left 天"
            else -> "已过 ${-left} 天"
        }
    }
    val next = SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
        ?: return ""
    val left = ChronoUnit.DAYS.between(today, next.date)
    return if (left == 0L) "就是今天" else "还有 $left 天"
}

/** 日期文案：公历/农历/双提醒/倒计时目标日。 */
internal fun specialDateLabel(day: SpecialDay): String {
    val solar = "${day.month}月${day.day}日"
    val lunar = "农历${LunarCalendar.monthName(day.lunarMonth, day.lunarLeap)}" +
        LunarCalendar.dayName(day.lunarDay)
    return when {
        day.isCountdown -> "${day.year}年$solar"
        day.basis == SpecialBasis.SOLAR ->
            if (day.year != null) "${day.year}年$solar" else solar
        day.basis == SpecialBasis.LUNAR -> lunar
        else -> "公历$solar · $lunar"
    }
}

@Composable
private fun SpecialDayEditor(
    initial: SpecialDay?,
    onBack: () -> Unit,
    onSave: (SpecialDay) -> Unit,
    onDelete: (Long) -> Unit,
) {
    var kind by remember { mutableStateOf(initial?.kind ?: SpecialKind.BIRTHDAY) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var basis by remember { mutableStateOf(initial?.basis ?: SpecialBasis.SOLAR) }
    // 以所选公历日期为锚：农历月日由它换算存下（编辑已有条目时先还原锚点日）。
    var anchorDate by remember {
        mutableStateOf(
            initial?.let { day ->
                // 农历基准的锚点须还原到农历月日对应的公历日，
                // 否则打开编辑器直接保存会把农历日期改掉。
                if (day.basis == SpecialBasis.LUNAR) {
                    LunarCalendar.lunarToSolar(
                        day.lunarYear ?: day.year ?: LocalDate.now().year,
                        day.lunarMonth,
                        day.lunarDay,
                        day.lunarLeap,
                    ) ?: SpecialDays.solarInYear(
                        day.year ?: LocalDate.now().year,
                        day.month,
                        day.day,
                    )
                } else {
                    SpecialDays.solarInYear(
                        day.year ?: LocalDate.now().year,
                        day.month,
                        day.day,
                    )
                }
            } ?: LocalDate.now(),
        )
    }
    var rememberYear by remember { mutableStateOf(initial?.year != null) }
    val defaultSettings by SettingsStore.state.collectAsStateWithLifecycle()
    var remindDaysBefore by remember {
        mutableStateOf(initial?.remindDaysBefore ?: defaultSettings.specialRemindDaysBefore)
    }
    var remindTime by remember {
        mutableStateOf(
            initial?.let {
                LocalTime.of(it.remindMinuteOfDay / 60, it.remindMinuteOfDay % 60)
            } ?: LocalTime.of(
                defaultSettings.specialRemindMinuteOfDay / 60,
                defaultSettings.specialRemindMinuteOfDay % 60,
            ),
        )
    }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val anchorLunar = remember(anchorDate) { LunarCalendar.from(anchorDate) }
    val canSave = name.isNotBlank()

    fun buildDraft(): SpecialDay {
        val isCountdown = kind == SpecialKind.COUNTDOWN
        return SpecialDay(
            id = initial?.id ?: 0L,
            kind = kind,
            name = name.trim(),
            basis = if (isCountdown) SpecialBasis.SOLAR else basis,
            year = if (isCountdown || rememberYear) anchorDate.year else null,
            month = anchorDate.monthValue,
            day = anchorDate.dayOfMonth,
            lunarMonth = anchorLunar.month,
            lunarDay = anchorLunar.day,
            lunarLeap = anchorLunar.isLeapMonth,
            lunarYear = if (!isCountdown && rememberYear) anchorLunar.year else null,
            remindDaysBefore = remindDaysBefore,
            remindMinuteOfDay = remindTime.hour * 60 + remindTime.minute,
            note = note.trim(),
        )
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SpecialTopBar(
                title = if (initial == null) "新建" else "编辑",
                onBack = onBack,
            ) {
                if (initial != null) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "删除")
                    }
                }
                IconButton(
                    onClick = { if (canSave) onSave(buildDraft()) },
                    enabled = canSave,
                ) {
                    Icon(Icons.Filled.Check, contentDescription = "保存")
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EditorCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in SpecialKind.entries) {
                            ChoiceChip(
                                label = SpecialDays.kindLabel(option),
                                selected = kind == option,
                                onClick = { kind = option },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = {
                            Text(
                                when (kind) {
                                    SpecialKind.BIRTHDAY -> "谁的生日"
                                    SpecialKind.ANNIVERSARY -> "纪念日名称"
                                    SpecialKind.COUNTDOWN -> "倒计时名称"
                                },
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    )
                }
                EditorCard {
                    if (kind != SpecialKind.COUNTDOWN) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (option in SpecialBasis.entries) {
                                ChoiceChip(
                                    label = SpecialDays.basisLabel(option),
                                    selected = basis == option,
                                    onClick = { basis = option },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ClickRow(
                        label = if (kind == SpecialKind.COUNTDOWN) "目标日" else "日期",
                        value = "${anchorDate.year}年${anchorDate.monthValue}月" +
                            "${anchorDate.dayOfMonth}日 · 农历" +
                            LunarCalendar.monthName(anchorLunar.month, anchorLunar.isLeapMonth) +
                            LunarCalendar.dayName(anchorLunar.day),
                        onClick = { showDatePicker = true },
                    )
                    if (kind != SpecialKind.COUNTDOWN) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (kind == SpecialKind.BIRTHDAY) {
                                    "记年份（显示年龄）"
                                } else {
                                    "记年份（显示周年数）"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = rememberYear,
                                onCheckedChange = { rememberYear = it },
                            )
                        }
                    }
                    if (kind == SpecialKind.COUNTDOWN) {
                        val left = ChronoUnit.DAYS.between(LocalDate.now(), anchorDate)
                        Text(
                            when {
                                left == 0L -> "就是今天"
                                left > 0 -> "还剩 $left 天"
                                else -> "已过 ${-left} 天"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                }
                EditorCard {
                    Text(
                        "提醒",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((days, label) in listOf(
                            0 to "当天",
                            1 to "提前1天",
                            3 to "提前3天",
                            7 to "提前7天",
                        )) {
                            ChoiceChip(
                                label = label,
                                selected = remindDaysBefore == days,
                                onClick = { remindDaysBefore = days },
                            )
                        }
                    }
                    ClickRow(
                        label = "时刻",
                        value = "%02d:%02d".format(remindTime.hour, remindTime.minute),
                        onClick = { showTimePicker = true },
                    )
                }
                EditorCard {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可选）") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    )
                }
                Button(
                    onClick = { onSave(buildDraft()) },
                    enabled = canSave,
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) { Text("保存") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showDatePicker) {
        SpecialDatePickDialog(
            initial = anchorDate,
            onDismiss = { showDatePicker = false },
            onPick = { anchorDate = it },
        )
    }
    if (showTimePicker) {
        SpecialTimePickDialog(
            initial = remindTime,
            onDismiss = { showTimePicker = false },
            onPick = { remindTime = it },
        )
    }
    if (showDeleteConfirm && initial != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("删除「${initial.name}」？") },
            text = { Text("删除后月视图标记与提醒一并取消。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(initial.id)
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun EditorCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            content()
        }
    }
}

@Composable
private fun ClickRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpecialDatePickDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onPick(
                            Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate(),
                        )
                    }
                    onDismiss()
                },
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    ) {
        DatePicker(state = pickerState, showModeToggle = false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpecialTimePickDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val pickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text("提醒时刻") },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onPick(LocalTime.of(pickerState.hour, pickerState.minute))
                    onDismiss()
                },
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
