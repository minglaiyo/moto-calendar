package io.github.minglaiyo.calendar.ui

import android.content.Intent
import android.provider.CalendarContract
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.data.EventDetail
import io.github.minglaiyo.calendar.domain.ConflictSlot
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.REMINDER_PRESETS
import io.github.minglaiyo.calendar.domain.RepeatEnd
import io.github.minglaiyo.calendar.domain.RepeatFreq
import io.github.minglaiyo.calendar.domain.formatDate
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val EVENT_COLORS: List<Int> = listOf(
    0xFFE53935, 0xFFFB8C00, 0xFFF9A825, 0xFF9EC73D, 0xFF43A047,
    0xFF00ACC1, 0xFF1E88E5, 0xFF5E35B1, 0xFFD81B60, 0xFF6D4C41, 0xFF757575,
).map { it.toInt() }

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 参会人状态文案（原始值见 CalendarContract.Attendees 的状态常量）。 */
/** 冲突条目时间文案：全天事件写「全天」，定时写系统时区的起止时刻（跨日带日期）。 */
private fun conflictRangeLabel(slot: ConflictSlot): String {
    if (slot.allDay) return "全天"
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(slot.startMillis).atZone(zone)
    val end = Instant.ofEpochMilli(slot.endMillis).atZone(zone)
    return if (start.toLocalDate() == end.toLocalDate()) {
        "%02d:%02d–%02d:%02d".format(
            start.hour,
            start.minute,
            end.hour,
            end.minute,
        )
    } else {
        "%d/%d %02d:%02d–%d/%d %02d:%02d".format(
            start.monthValue,
            start.dayOfMonth,
            start.hour,
            start.minute,
            end.monthValue,
            end.dayOfMonth,
            end.hour,
            end.minute,
        )
    }
}

/** 备注里字面 \n / \r\n（同步或导入写入的转义）显示时转真换行。 */
private fun unescapeLiteralNewlines(text: String): String =
    text.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n")

private fun attendeeStatusLabel(status: Int): String = when (status) {
    CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED -> "已接受"
    CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED -> "已拒绝"
    CalendarContract.Attendees.ATTENDEE_STATUS_INVITED -> "已邀请"
    CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE -> "暂定"
    CalendarContract.Attendees.ATTENDEE_STATUS_NONE -> "未回复"
    else -> "状态 ${status}"
}

/**
 * 编辑器常用时区（时区 id to 城市名）；系统时区与事件原时区在选择页另行置顶，
 * 不靠这张表覆盖全部时区。
 */
private val COMMON_TIME_ZONES: List<Pair<String, String>> = listOf(
    "Asia/Shanghai" to "上海（中国）",
    "Asia/Hong_Kong" to "香港",
    "Asia/Taipei" to "台北",
    "Asia/Tokyo" to "东京",
    "Asia/Seoul" to "首尔",
    "Asia/Singapore" to "新加坡",
    "Asia/Bangkok" to "曼谷",
    "Asia/Kolkata" to "加尔各答（印度）",
    "Asia/Dubai" to "迪拜",
    "Europe/London" to "伦敦",
    "Europe/Paris" to "巴黎",
    "Europe/Berlin" to "柏林",
    "Europe/Moscow" to "莫斯科",
    "America/New_York" to "纽约",
    "America/Chicago" to "芝加哥",
    "America/Denver" to "丹佛",
    "America/Los_Angeles" to "洛杉矶",
    "America/Toronto" to "多伦多",
    "America/Sao_Paulo" to "圣保罗",
    "Australia/Sydney" to "悉尼",
    "Pacific/Auckland" to "奥克兰",
    "UTC" to "世界协调时",
)

/** 顶栏：返回 + 标题 + 右侧操作，全圆角无直角。 */
@Composable
private fun ScreenTopBar(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, enabled = backEnabled) {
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
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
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
private fun ClickRow(
    label: String,
    value: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        if (enabled) {
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 18.sp)
        }
    }
}

/**
 * 起止行：原版编辑页日期与时间同行并排（edit_event_single_column），
 * 全天时只显示日期整行。日期/时间各自点开底部选择页。
 */
@Composable
private fun DateTimeRow(
    label: String,
    dateText: String,
    timeText: String?,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            dateText,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, enabled = enabled, onClick = onDateClick)
                .padding(vertical = 10.dp, horizontal = 8.dp),
        )
        if (timeText != null) {
            Text(
                timeText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, enabled = enabled, onClick = onTimeClick)
                    .padding(vertical = 10.dp, horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun ColorDot(color: Int?, size: Int = 14) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color?.let { Color(it) } ?: CalendarColors.accent),
    )
}

/**
 * 详情底栏单格：原版 event_info 底部等宽图标格（layout_weight=1），
 * 这里图标下加小字标签，整格可点、圆角裁剪无直角。
 */
@Composable
private fun BottomBarAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint)
        Text(label, fontSize = 12.sp, color = tint)
    }
}

private fun detailTimeLabel(
    detail: EventDetail,
    instanceBeginMillis: Long,
    instanceEndMillis: Long,
): String {
    val zone = if (detail.allDay) ZoneOffset.UTC else ZoneId.systemDefault()
    val begin = Instant.ofEpochMilli(instanceBeginMillis).atZone(zone)
    val end = Instant.ofEpochMilli(instanceEndMillis).atZone(zone)
    return if (detail.allDay) {
        val lastDay = end.toLocalDate().minusDays(1).let {
            if (it.isBefore(begin.toLocalDate())) begin.toLocalDate() else it
        }
        if (lastDay == begin.toLocalDate()) {
            "${formatDate(begin.toLocalDate())} 全天"
        } else {
            "${formatDate(begin.toLocalDate())} - ${formatDate(lastDay)} 全天"
        }
    } else {
        val beginText = "${formatDate(begin.toLocalDate())} ${begin.format(TIME_FORMAT)}"
        val endText = if (end.toLocalDate() == begin.toLocalDate()) {
            end.format(TIME_FORMAT)
        } else {
            "${formatDate(end.toLocalDate())} ${end.format(TIME_FORMAT)}"
        }
        "$beginText - $endText"
    }
}

/**
 * 事件详情：从议程卡片点入，显示该实例的时间；重复事件标注系列，
 * 编辑/删除作用于整个系列（与原版一致）。操作在底栏（原版 event_info 底部等宽栏）。
 */
@Composable
fun EventDetailScreen(
    eventId: Long,
    instanceBeginMillis: Long,
    instanceEndMillis: Long,
    viewModel: EventViewModel,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onDeleted: () -> Unit,
    onRequestWrite: (String) -> Unit,
    writeGranted: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // 只认当前 eventId 的详情，旧请求结果不串页。
    val detail = state.detail?.takeIf { it.eventId == eventId }

    LaunchedEffect(eventId) { viewModel.loadDetail(eventId) }
    Scaffold(
        // 保存/删除中锁返回：始终拦截，saving 时吞掉（enabled=false 是撤拦截、会退应用）。
        modifier = predictiveBackModifier { if (!state.saving) onBack() },
        containerColor = MaterialTheme.colorScheme.background,
        // 原版 event_info：操作在底部等宽栏（编辑/分享/删除），顶栏不放操作。
        // 只读日历只留分享（原版第三格按条件隐藏同理，这里反过来隐藏编辑/删除）。
        bottomBar = {
            if (detail != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        if (detail.canModify) {
                            BottomBarAction(
                                icon = Icons.Filled.Edit,
                                label = "编辑",
                                enabled = !state.saving,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    if (writeGranted) onEdit(eventId)
                                    else onRequestWrite("edit")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        BottomBarAction(
                            icon = Icons.Filled.Share,
                            label = "分享",
                            enabled = !state.saving,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                val text = buildString {
                                    append(detail.title.ifBlank { "（无标题）" })
                                    append("\n")
                                    append(
                                        detailTimeLabel(
                                            detail,
                                            instanceBeginMillis,
                                            instanceEndMillis,
                                        ),
                                    )
                                    detail.location?.let { append("\n地点：$it") }
                                    detail.description?.let { append("\n${unescapeLiteralNewlines(it)}") }
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, detail.title)
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(
                                    Intent.createChooser(intent, "分享事件"),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (detail.canModify) {
                            BottomBarAction(
                                icon = Icons.Filled.Delete,
                                label = if (detail.repeat.isRepeating) "删除整个系列" else "删除",
                                enabled = !state.saving,
                                tint = MaterialTheme.colorScheme.error,
                                onClick = {
                                    if (writeGranted) confirmDelete = true
                                    else onRequestWrite("delete")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ScreenTopBar(title = "事件详情", onBack = onBack, backEnabled = !state.saving)
            when {
                state.loading || (detail == null && state.error == null) -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                detail == null -> Text(
                    state.error ?: "事件不存在",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
                // 原版顺序：标题/时间（headline）→ 地点 → 提醒 → 重复 → 日历/时区 → 备注，
                // 每项一张圆角卡（event_info_sub_item），底栏上方留滚动边距。
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionCard {
                        Row(
                            modifier = Modifier.padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ColorDot(detail.color ?: detail.calendar?.color, size = 16)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                detail.title.ifBlank { "（无标题）" },
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        InfoRow(
                            "时间",
                            detailTimeLabel(detail, instanceBeginMillis, instanceEndMillis),
                        )
                    }
                    detail.location?.let { location ->
                        SectionCard { InfoRow("地点", location) }
                    }
                    if (detail.reminders.isNotEmpty()) {
                        SectionCard {
                            InfoRow(
                                "提醒",
                                detail.reminders.joinToString("、") { reminderLabel(it) },
                            )
                        }
                    }
                    if (detail.repeat.isRepeating) {
                        SectionCard {
                            InfoRow("重复", detail.repeat.summary() + "（整个系列）")
                        }
                    }
                    if (detail.calendar != null || !detail.canModify ||
                        (!detail.allDay && detail.timeZoneId != null)
                    ) {
                        SectionCard {
                            detail.calendar?.let { calendar ->
                                InfoRow(
                                    "日历",
                                    listOfNotNull(calendar.displayName, calendar.accountName)
                                        .joinToString(" · "),
                                )
                            }
                            if (!detail.allDay) {
                                detail.timeZoneId?.let { InfoRow("时区", it) }
                            }
                            if (!detail.canModify) {
                                InfoRow("权限", "只读日历，不能编辑")
                            }
                        }
                    }
                    if (detail.attendees.isNotEmpty()) {
                        SectionCard {
                            Text(
                                "参会人",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                            for (attendee in detail.attendees) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            attendee.name ?: attendee.email
                                                ?: "（未命名）",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        val email = attendee.email
                                        if (attendee.name != null && email != null &&
                                            email != attendee.name
                                        ) {
                                            Text(
                                                email,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        attendeeStatusLabel(attendee.status),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    detail.description?.let { description ->
                        SectionCard {
                            Text(
                                "备注",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            Text(
                                unescapeLiteralNewlines(description),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                    state.error?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (confirmDelete) {
        val repeating = state.detail?.repeat?.isRepeating == true
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除事件") },
            text = {
                Text(
                    if (repeating) {
                        "这是重复事件，删除将移除整个系列，确定吗？"
                    } else {
                        "确定删除这个事件吗？"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(eventId, onDeleted)
                    },
                ) { Text(if (repeating) "删除整个系列" else "删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli(),
    )
    CalendarBottomSheet(title = "选择日期", onDismiss = onDismiss) {
        DatePicker(state = pickerState, showModeToggle = false)
        SheetActionRow(
            onCancel = onDismiss,
            onConfirm = {
                pickerState.selectedDateMillis?.let { millis ->
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onDismiss()
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    val pickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    CalendarBottomSheet(title = "选择时间", onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TimePicker(state = pickerState)
        }
        SheetActionRow(
            onCancel = onDismiss,
            onConfirm = {
                onPick(LocalTime.of(pickerState.hour, pickerState.minute))
                onDismiss()
            },
        )
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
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
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                selected -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun Stepper(
    value: Int,
    min: Int,
    max: Int,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onChange((value - 1).coerceAtLeast(min)) },
            enabled = enabled && value > min,
        ) { Text("−", fontSize = 20.sp) }
        Text(
            value.toString(),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.width(36.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        IconButton(
            onClick = { onChange((value + 1).coerceAtMost(max)) },
            enabled = enabled && value < max,
        ) { Icon(Icons.Filled.Add, contentDescription = "增加") }
    }
}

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
                if (draft.repeat.isRepeating && draft.eventId != null) {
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
                        ClickRow(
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
                    if (draft.recurrenceLocked) {
                        // RDATE/EXDATE/例外实例等复杂结构：重复不可改，防改坏系列。
                        InfoRow("重复", draft.repeat.summary() + "（含例外，时间与重复已锁定）")
                    } else {
                        ClickRow("重复", draft.repeat.summary(), enabled = editable) {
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
                            RepeatEnd.UNTIL -> ClickRow(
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
                        ClickRow("日历", calendarLabel, enabled = editable) {
                            dialog = EditorDialog.CALENDAR
                        }
                    } else {
                        // 已有事件禁止换日历（新建+删旧会丢参会人/例外实例）。
                        InfoRow("日历", calendarLabel)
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

/**
 * 统一新建页的类型切换：日程/生日/纪念/倒计时/提醒同一流程，
 * 选哪类就按哪类表单与存储保存，不再从日历表内另开入口。
 */
@Composable
internal fun CreateTypeSelector(selected: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((key, label) in listOf(
            "EVENT" to "日程",
            "BIRTHDAY" to "生日",
            "ANNIVERSARY" to "纪念",
            "COUNTDOWN" to "倒计时",
            "REMINDER" to "提醒",
        )) {
            val isSelected = selected == key
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    )
                    .clickable(role = Role.Button) { onSelect(key) }
                    .padding(vertical = 10.dp),
            )
        }
    }
}
