package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.NightMode
import io.github.minglaiyo.calendar.domain.firstDayLabel
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.ui.theme.ThemePalettes
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页（阶段 5）：主题色/夜间、显示开关、周起始、提醒规则、ics 导入导出。
 * 改动即时写 [SettingsStore] 并刷新小部件，回首页立即生效。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val settings by SettingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repository = remember { CalendarRepository(context) }

    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var importCalendarId by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showSpecialTimePicker by remember { mutableStateOf(false) }

    fun reloadCalendars() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { repository.queryCalendars() }
            calendars = loaded
            if (importCalendarId == null) {
                importCalendarId = loaded.firstOrNull { it.canCreate }?.id
            }
        }
    }
    LaunchedEffect(Unit) { reloadCalendars() }

    fun update(transform: (AppSettings) -> AppSettings) {
        SettingsStore.update(context, transform)
        WidgetUpdater.refreshAll(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { reloadCalendars() }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val calendarId = importCalendarId
        if (calendarId == null) {
            Toast.makeText(context, "没有可写的日历，先授权日历权限", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull()
                if (text == null) {
                    null
                } else {
                    repository.importIcsEvents(Ics.parse(text), calendarId)
                }
            }
            busy = false
            if (result == null) {
                Toast.makeText(context, "读取文件失败", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(
                    context,
                    "导入 ${result.imported} 条，跳过重复 ${result.skipped} 条" +
                        if (result.failed > 0) "，失败 ${result.failed} 条" else "",
                    Toast.LENGTH_LONG,
                ).show()
                onDataChanged()
                WidgetUpdater.refreshAll(context)
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                val events = repository.queryAllEventsForExport()
                val text = Ics.generate(events)
                val written = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(text.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                if (written) events.size else -1
            }
            busy = false
            Toast.makeText(
                context,
                if (count >= 0) "已导出 $count 条事件" else "导出失败",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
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
                    "设置",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsCard(title = "主题色") {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ThemePalettes.forEachIndexed { index, palette ->
                            val selected = settings.themeIndex == index
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent)
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    3.dp,
                                                    MaterialTheme.colorScheme.onSurface,
                                                    CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable(role = Role.RadioButton) {
                                            update { it.copy(themeIndex = index) }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Text(
                                            "✓",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                Text(
                                    palette.name,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.padding(top = 6.dp))
                    Text(
                        "夜间模式",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mode in NightMode.entries) {
                            FilterChip(
                                selected = settings.nightMode == mode,
                                onClick = { update { it.copy(nightMode = mode) } },
                                label = { Text(mode.label) },
                                shape = RoundedCornerShape(percent = 50),
                            )
                        }
                    }
                }

                SettingsCard(title = "显示") {
                    SwitchRow(
                        label = "农历",
                        description = "月格农历小字",
                        checked = settings.showLunar,
                        onCheckedChange = { update { s -> s.copy(showLunar = it) } },
                    )
                    SwitchRow(
                        label = "黄历",
                        description = "顶栏菜单黄历 · 节日入口",
                        checked = settings.showAlmanac,
                        onCheckedChange = { update { s -> s.copy(showAlmanac = it) } },
                    )
                    SwitchRow(
                        label = "节日与节假日",
                        description = "节日/节气小字、休·班角标、议程节日卡",
                        checked = settings.showFestival,
                        onCheckedChange = { update { s -> s.copy(showFestival = it) } },
                    )
                    SwitchRow(
                        label = "周数",
                        description = "月视图左侧周数",
                        checked = settings.showWeekNumber,
                        onCheckedChange = { update { s -> s.copy(showWeekNumber = it) } },
                    )
                    Spacer(Modifier.padding(top = 6.dp))
                    Text(
                        "一周从哪天开始",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (day in AppSettings.FIRST_DAY_OPTIONS) {
                            FilterChip(
                                selected = settings.firstDayOfWeek == day,
                                onClick = { update { it.copy(firstDayOfWeek = day) } },
                                label = { Text(firstDayLabel(day)) },
                                shape = RoundedCornerShape(percent = 50),
                            )
                        }
                    }
                }

                SettingsCard(title = "提醒规则") {
                    Text(
                        "新建事件默认提醒",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (minutes in AppSettings.REMINDER_OPTIONS) {
                            FilterChip(
                                selected = settings.defaultReminderMinutes == minutes,
                                onClick = {
                                    update { it.copy(defaultReminderMinutes = minutes) }
                                },
                                label = {
                                    Text(if (minutes < 0) "不提醒" else reminderLabel(minutes))
                                },
                                shape = RoundedCornerShape(percent = 50),
                            )
                        }
                    }
                    Spacer(Modifier.padding(top = 6.dp))
                    Text(
                        "新建生日/纪念/倒计时默认提前",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (days in AppSettings.SPECIAL_DAYS_OPTIONS) {
                            FilterChip(
                                selected = settings.specialRemindDaysBefore == days,
                                onClick = {
                                    update { it.copy(specialRemindDaysBefore = days) }
                                },
                                label = { Text(if (days == 0) "当天" else "提前 $days 天") },
                                shape = RoundedCornerShape(percent = 50),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "默认提醒时刻",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showSpecialTimePicker = true }) {
                            Text(
                                "%02d:%02d".format(
                                    settings.specialRemindMinuteOfDay / 60,
                                    settings.specialRemindMinuteOfDay % 60,
                                ),
                            )
                        }
                    }
                }

                SettingsCard(title = "ics 导入导出") {
                    val writable = calendars.filter { it.canCreate }
                    if (writable.isEmpty()) {
                        Text(
                            "未授权日历或没有可写日历，导入导出不可用。",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CALENDAR,
                                        Manifest.permission.WRITE_CALENDAR,
                                    ),
                                )
                            },
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("授权日历") }
                    } else {
                        Text(
                            "导入到",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (calendar in writable) {
                                FilterChip(
                                    selected = importCalendarId == calendar.id,
                                    onClick = { importCalendarId = calendar.id },
                                    label = { Text(calendar.displayName) },
                                    shape = RoundedCornerShape(percent = 50),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf(
                                        "text/calendar",
                                        "text/x-vcalendar",
                                        "application/octet-stream",
                                        "*/*",
                                    ),
                                )
                            },
                            enabled = !busy && importCalendarId != null,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text(if (busy) "处理中…" else "导入 ics") }
                        OutlinedButton(
                            onClick = { exportLauncher.launch("moto-calendar.ics") },
                            enabled = !busy && calendars.isNotEmpty(),
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("导出 ics") }
                    }
                    Text(
                        "导出全部事件（含重复规则与提醒）；导入按 UID 去重，重复导入不翻倍。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }

    if (showSpecialTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = settings.specialRemindMinuteOfDay / 60,
            initialMinute = settings.specialRemindMinuteOfDay % 60,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showSpecialTimePicker = false },
            shape = RoundedCornerShape(28.dp),
            confirmButton = {
                TextButton(
                    onClick = {
                        update {
                            it.copy(
                                specialRemindMinuteOfDay =
                                    pickerState.hour * 60 + pickerState.minute,
                            )
                        }
                        showSpecialTimePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showSpecialTimePicker = false }) { Text("取消") }
            },
            text = { TimePicker(state = pickerState) },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                description,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
