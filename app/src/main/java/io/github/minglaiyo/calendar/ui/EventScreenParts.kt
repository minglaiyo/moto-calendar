package io.github.minglaiyo.calendar.ui

import android.provider.CalendarContract
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.data.EventDetail
import io.github.minglaiyo.calendar.domain.ConflictSlot
import io.github.minglaiyo.calendar.domain.formatDate
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal val EVENT_COLORS: List<Int> = listOf(
    0xFFE53935, 0xFFFB8C00, 0xFFF9A825, 0xFF9EC73D, 0xFF43A047,
    0xFF00ACC1, 0xFF1E88E5, 0xFF5E35B1, 0xFFD81B60, 0xFF6D4C41, 0xFF757575,
).map { it.toInt() }

internal val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 参会人状态文案（原始值见 CalendarContract.Attendees 的状态常量）。 */
/** 冲突条目时间文案：全天事件写「全天」，定时写系统时区的起止时刻（跨日带日期）。 */
internal fun conflictRangeLabel(slot: ConflictSlot): String {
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
internal fun unescapeLiteralNewlines(text: String): String =
    text.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n")

internal fun attendeeStatusLabel(status: Int): String = when (status) {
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
internal val COMMON_TIME_ZONES: List<Pair<String, String>> = listOf(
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
internal fun ScreenTopBar(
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
internal fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            content()
        }
    }
}

@Composable
internal fun EventInfoRow(label: String, value: String) {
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
internal fun EventClickRow(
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
internal fun DateTimeRow(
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
internal fun ColorDot(color: Int?, size: Int = 14) {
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
internal fun BottomBarAction(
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

internal fun detailTimeLabel(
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


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickDialog(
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
internal fun TimePickDialog(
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
internal fun ChoiceChip(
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
internal fun Stepper(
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
            modifier = Modifier.semantics { contentDescription = "减少" },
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
