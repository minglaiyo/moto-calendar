package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.HolidayPackStore
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Backup
import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.IcsEvent
import io.github.minglaiyo.calendar.domain.LineEvents
import io.github.minglaiyo.calendar.domain.NightMode
import io.github.minglaiyo.calendar.domain.firstDayLabel
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId

/**
 * 设置页：分组顺序对原版 general_preferences（除联想账号/广告）——
 * 显示（lenovo_display_content 开关序 + 夜间/动态取色）→ 周起始 → 提醒 → 时区 →
 * 日历账号与可见性 → 备份与恢复（ics）→ 关于。
 * 选择类项点开底部选择页（原版 ListPreference 弹窗逻辑）；改动即时写 [SettingsStore] 并刷新小部件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val settings by SettingsStore.state.collectAsStateWithLifecycle()
    // 长任务跑 ViewModel 作用域，旋转不中断导入/恢复。
    val settingsViewModel: SettingsViewModel = viewModel()
    val scope = settingsViewModel.workScope
    val repository = remember { CalendarRepository(context) }
    // 关于卡：应用名与版本现取，取不到用兜底文案，不硬编码版本号。
    val appName = remember {
        runCatching {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "日历"
    }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            ).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "未知版本"
    }

    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    // 正在切换可见性的日历 id：期间禁用其开关，避免连点把乐观状态与落库结果打乱。
    var visibilityBusyIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var importCalendarId by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showSpecialTimePicker by remember { mutableStateOf(false) }
    // ics 导入预览（原版导入预览页）：解析后先列出来，确认才落库。
    var pendingIcs by remember { mutableStateOf<List<IcsEvent>?>(null) }
    // 逐行文本导入预览：解析后先列出来，确认才落库。
    var pendingLineImport by remember { mutableStateOf<LineEvents.Result?>(null) }
    // 已导入的节假日数据包（按年份展示）。
    var holidayPacks by remember { mutableStateOf(HolidayPackStore.loadAll(context)) }
    // 本地备份恢复预览：确认后才覆盖设置与特殊日。
    var pendingBackup by remember { mutableStateOf<Backup.Content?>(null) }
    var choiceDialog by remember { mutableStateOf<String?>(null) }
    var widgetRefreshJob by remember { mutableStateOf<Job?>(null) }

    BackHandler { if (!busy) onBack() }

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

    // 只有影响小部件显示的设置才刷新小部件，且合并连续改动，避免每次点选都全量重绘部件。
    fun update(refreshWidgets: Boolean = false, transform: (AppSettings) -> AppSettings) {
        SettingsStore.update(context, transform)
        if (refreshWidgets) {
            widgetRefreshJob?.cancel()
            widgetRefreshJob = scope.launch {
                delay(500)
                WidgetUpdater.refreshAll(context)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { reloadCalendars() }

    // 日历可见性：先乐观翻开关，落库失败回滚并提示；成功后回调上层刷新事件与小部件。
    fun toggleCalendarVisibility(calendar: CalendarInfo, visible: Boolean) {
        if (calendar.id in visibilityBusyIds) return
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                context,
                "切换日历可见性需要写入日历权限，请先授权",
                Toast.LENGTH_LONG,
            ).show()
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR,
                ),
            )
            return
        }
        calendars = calendars.map {
            if (it.id == calendar.id) it.copy(visible = visible) else it
        }
        visibilityBusyIds = visibilityBusyIds + calendar.id
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                repository.setCalendarVisible(calendar.id, visible)
            }
            visibilityBusyIds = visibilityBusyIds - calendar.id
            if (saved) {
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } else {
                calendars = calendars.map {
                    if (it.id == calendar.id) it.copy(visible = calendar.visible) else it
                }
                Toast.makeText(
                    context,
                    "切换「${calendar.displayName}」可见性失败，请确认已授权写入日历",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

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
            try {
                val events = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        readIcsText(input)
                    } ?: throw IOException("无法打开文件")
                    Ics.parse(text)
                }
                if (events.isEmpty()) {
                    Toast.makeText(
                        context,
                        "文件里没有可导入的事件",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    pendingIcs = events
                }
            } catch (e: IcsTooLargeException) {
                Toast.makeText(
                    context,
                    "文件过大（超过 ${MAX_ICS_BYTES / 1024 / 1024}MB），无法导入",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败：文件可能已损坏或无法读取", Toast.LENGTH_LONG)
                    .show()
            } finally {
                busy = false
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                // 先查全再写文件：查询失败抛异常，不拿空文件覆盖旧导出还报成功。
                val result = withContext(Dispatchers.IO) {
                    val exported = repository.queryAllEventsForExportResult()
                    val text = Ics.generate(exported.events)
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IOException("无法打开文件")
                    output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    exported
                }
                Toast.makeText(
                    context,
                    "已导出 ${result.events.size} 条事件" +
                        if (result.truncated) "（超过上限，导出不完整）" else "",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导出失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    fun confirmIcsImport() {
        val events = pendingIcs ?: return
        val calendarId = importCalendarId ?: return
        pendingIcs = null
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    repository.importIcsEvents(events, calendarId)
                }
                Toast.makeText(
                    context,
                    "导入 ${result.imported} 条，跳过重复 ${result.skipped} 条" +
                        if (result.failed > 0) "，失败 ${result.failed} 条" else "",
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    val lineImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val calendarId = importCalendarId
        if (calendarId == null) {
            Toast.makeText(context, "没有可写的日历，先授权日历权限", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val defaultReminder = SettingsStore.current(context).defaultReminderMinutes
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        readIcsText(input)
                    } ?: throw IOException("无法打开文件")
                    LineEvents.parse(text, defaultReminder)
                }
                if (result.events.isEmpty()) {
                    val reason = result.errors.firstOrNull()
                    Toast.makeText(
                        context,
                        reason?.let { "没有可导入的日程：$it" } ?: "文件里没有可导入的日程",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    pendingLineImport = result
                }
            } catch (e: IcsTooLargeException) {
                Toast.makeText(
                    context,
                    "文件过大（超过 ${MAX_ICS_BYTES / 1024 / 1024}MB），无法导入",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败：文件可能已损坏或无法读取", Toast.LENGTH_LONG)
                    .show()
            } finally {
                busy = false
            }
        }
    }

    fun confirmLineImport() {
        val result = pendingLineImport ?: return
        val calendarId = importCalendarId ?: return
        pendingLineImport = null
        busy = true
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repository.importIcsEvents(result.events, calendarId)
                }
                Toast.makeText(
                    context,
                    "导入 ${outcome.imported} 条，跳过重复 ${outcome.skipped} 条" +
                        if (outcome.failed > 0) "，失败 ${outcome.failed} 条" else "",
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    // 节假日数据包导入：解析校验后按年份落盘并立即生效（替换该年内置数据）。
    val holidayPackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val pack = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        readIcsText(input)
                    } ?: throw IOException("无法打开文件")
                    val parsed = HolidayPack.parse(text) ?: return@withContext null
                    if (HolidayPackStore.save(context, text, parsed)) parsed else null
                }
                if (pack == null) {
                    Toast.makeText(
                        context,
                        "数据包格式不对或无法保存，未做任何修改",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    holidayPacks = HolidayPackStore.loadAll(context)
                    Toast.makeText(context, "已导入 ${pack.summary()}", Toast.LENGTH_LONG).show()
                    runCatching { WidgetUpdater.refreshAll(context) }
                }
            } catch (e: IcsTooLargeException) {
                Toast.makeText(context, "文件过大，无法导入", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败：文件可能已损坏或无法读取", Toast.LENGTH_LONG)
                    .show()
            } finally {
                busy = false
            }
        }
    }

    fun clearHolidayPacks() {
        busy = true
        scope.launch {
            try {
                val cleared = withContext(Dispatchers.IO) {
                    HolidayPackStore.clear(context)
                    HolidayPackStore.loadAll(context).isEmpty()
                }
                holidayPacks = emptyList()
                if (cleared) {
                    Toast.makeText(context, "已清除导入的节假日数据，恢复内置 2025–2027", Toast.LENGTH_LONG)
                        .show()
                    runCatching { WidgetUpdater.refreshAll(context) }
                } else {
                    Toast.makeText(context, "清除失败", Toast.LENGTH_LONG).show()
                }
            } finally {
                busy = false
            }
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val days = SpecialDayRepository(context).load()
                    val text = Backup.encode(SettingsStore.current(context), days)
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IOException("无法打开文件")
                    output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    days.size
                }
                Toast.makeText(
                    context,
                    "已备份设置与 $count 条生日/纪念/倒计时/提醒",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "备份失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        readIcsText(input)
                    } ?: throw IOException("无法打开文件")
                    Backup.decode(text)
                }
                if (content == null) {
                    Toast.makeText(
                        context,
                        "不是本应用的备份文件，未做任何修改",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    pendingBackup = content
                }
            } catch (e: IcsTooLargeException) {
                Toast.makeText(context, "文件过大，无法恢复", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "恢复失败：文件可能已损坏", Toast.LENGTH_LONG)
                    .show()
            } finally {
                busy = false
            }
        }
    }

    fun confirmBackupRestore() {
        val content = pendingBackup ?: return
        pendingBackup = null
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val specialRepository = SpecialDayRepository(context)
                    // 覆盖前：留一份旧数据备份文件，并取消旧条目闹钟，
                    // 防 id 复用时旧稍后提醒误发到新条目。
                    val oldDays = specialRepository.load()
                    runCatching {
                        val backupFile = java.io.File(
                            context.filesDir,
                            "backup-before-restore.txt",
                        )
                        backupFile.writeText(
                            Backup.encode(SettingsStore.current(context), oldDays),
                        )
                    }
                    SpecialDayReminder.cancelAll(context, oldDays)
                    SettingsStore.update(context) { content.settings }
                    if (!specialRepository.replaceAll(content.specialDays)) {
                        throw IOException("恢复落盘失败")
                    }
                    SpecialDayReminder.rescheduleAll(context)
                }
                Toast.makeText(
                    context,
                    "已恢复设置与 ${content.specialDays.size} 条生日/纪念/倒计时/提醒",
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "恢复失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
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
                IconButton(onClick = onBack, enabled = !busy) {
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
                // 显示：开关序对 lenovo_display_content（节假日/农历/黄历/节日/周数；
                // 本地 showFestival 合并节日与节假日，故合并行置首），夜间/动态取色附后。
                SettingsCard(title = "显示") {
                    SwitchRow(
                        label = "节日与节假日",
                        description = "节日/节气小字、休·班角标、议程节日卡",
                        checked = settings.showFestival,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showFestival = it) } },
                    )
                    SwitchRow(
                        label = "农历",
                        description = "月格农历小字",
                        checked = settings.showLunar,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showLunar = it) } },
                    )
                    SwitchRow(
                        label = "黄历",
                        description = "顶栏菜单黄历 · 节日入口",
                        checked = settings.showAlmanac,
                        onCheckedChange = { update { s -> s.copy(showAlmanac = it) } },
                    )
                    SwitchRow(
                        label = "周数",
                        description = "月视图左侧周数",
                        checked = settings.showWeekNumber,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showWeekNumber = it) } },
                    )
                    OptionRow(
                        label = "夜间模式",
                        value = settings.nightMode.label,
                        onClick = { choiceDialog = "nightMode" },
                    )
                    Text(
                        "主题色跟随系统动态取色（Material You）",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 节假日数据包：内置近年数据，新年份通知公布后用户可手动导入 JSON。
                SettingsCard(title = "节假日数据") {
                    Text(
                        "内置 ${Holidays.supportedYears.first}–${Holidays.supportedYears.last} 年法定节假日与调休；" +
                            "新年份可导入 JSON 数据包，导入某年后该年以内置数据为底替换为数据包。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingsInfoRow(
                        label = "已导入",
                        value = if (holidayPacks.isEmpty()) {
                            "无"
                        } else {
                            holidayPacks.joinToString("、") { "${it.year} 年" }
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = {
                                holidayPackLauncher.launch(
                                    arrayOf("application/json", "text/plain", "*/*"),
                                )
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("导入节假日数据包") }
                        if (holidayPacks.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { clearHolidayPacks() },
                                enabled = !busy,
                                shape = RoundedCornerShape(percent = 50),
                            ) { Text("清除已导入") }
                        }
                    }
                    Text(
                        "格式：{\"year\":2028,\"rest\":[{\"name\":\"元旦\",\"start\":\"1-1\",\"end\":\"1-1\"}]" +
                            ",\"work\":[{\"name\":\"春节\",\"date\":\"1-22\"}]}，日期写 月-日。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SettingsCard(title = "周起始") {
                    OptionRow(
                        label = "一周从哪天开始",
                        value = firstDayLabel(settings.firstDayOfWeek),
                        onClick = { choiceDialog = "firstDay" },
                    )
                }

                SettingsCard(title = "提醒") {
                    OptionRow(
                        label = "新建事件默认提醒",
                        value = if (settings.defaultReminderMinutes < 0) {
                            "不提醒"
                        } else {
                            reminderLabel(settings.defaultReminderMinutes)
                        },
                        onClick = { choiceDialog = "reminder" },
                    )
                    OptionRow(
                        label = "生日/纪念/倒计时默认提前",
                        value = if (settings.specialRemindDaysBefore == 0) {
                            "当天"
                        } else {
                            "提前 ${settings.specialRemindDaysBefore} 天"
                        },
                        onClick = { choiceDialog = "specialDays" },
                    )
                    OptionRow(
                        label = "默认提醒时刻",
                        value = "%02d:%02d".format(
                            settings.specialRemindMinuteOfDay / 60,
                            settings.specialRemindMinuteOfDay % 60,
                        ),
                        onClick = { showSpecialTimePicker = true },
                    )
                    SwitchRow(
                        label = "提醒振动",
                        description = "生日/纪念/倒计时/独立提醒通知时振动",
                        checked = settings.reminderVibrate,
                        onCheckedChange = {
                            update { s -> s.copy(reminderVibrate = it) }
                        },
                    )
                    SwitchRow(
                        label = "日程提醒通知",
                        description = "系统日程到提醒时刻由本应用发通知；" +
                            "若其他日历应用也在提醒，可关掉避免重复",
                        checked = settings.eventRemindersEnabled,
                        onCheckedChange = {
                            update { s -> s.copy(eventRemindersEnabled = it) }
                        },
                    )
                    val exactAlarmGranted = remember(settings) {
                        context.getSystemService(android.app.AlarmManager::class.java)
                            ?.canScheduleExactAlarms() == true
                    }
                    OptionRow(
                        label = "精确闹钟",
                        value = if (exactAlarmGranted) "已授权" else "未授权，点此开启",
                        onClick = {
                            if (!exactAlarmGranted) {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings
                                                .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            android.net.Uri.parse(
                                                "package:" + context.packageName,
                                            ),
                                        ),
                                    )
                                }.onFailure {
                                    Toast.makeText(
                                        context,
                                        "无法打开系统设置，请到应用设置中开启精确闹钟",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        },
                    )
                }

                // 时区：原版为家庭时区开关+选择；本地无家庭时区设置项，
                // 只读展示当前系统时区，不放假开关。
                SettingsCard(title = "时区") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "跟随系统时区",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            ZoneId.systemDefault().id,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "事件时间按系统时区显示；带原时区的事件在详情里标注。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SettingsCard(title = "日历账号与可见性") {
                    if (calendars.isEmpty()) {
                        Text(
                            "未授权日历或系统里没有日历账号，授权后可在这里开关每个日历的显示。",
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
                        for (calendar in calendars) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(
                                            calendar.color?.let { Color(it) }
                                                ?: MaterialTheme.colorScheme.primary,
                                        ),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        calendar.displayName,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        calendar.accountName ?: "本地日历",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = calendar.visible,
                                    enabled = calendar.id !in visibilityBusyIds,
                                    onCheckedChange = { visible ->
                                        toggleCalendarVisibility(calendar, visible)
                                    },
                                )
                            }
                        }
                        Text(
                            "关闭后该日历的事件将隐藏，重新打开即可恢复显示。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SettingsCard(title = "备份与恢复") {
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
                        OptionRow(
                            label = "导入到",
                            value = writable.firstOrNull { it.id == importCalendarId }
                                ?.displayName ?: "未选择",
                            onClick = { choiceDialog = "importCalendar" },
                        )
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
                        "导出全部事件（含重复规则与提醒）；导入先预览确认，按 UID 去重，" +
                            "重复导入不翻倍。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = {
                                lineImportLauncher.launch(
                                    arrayOf("text/plain", "application/octet-stream", "*/*"),
                                )
                            },
                            enabled = !busy && importCalendarId != null,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("逐行导入文本") }
                    }
                    Text(
                        "每行一条：2026-12-31 跨年晚会（全天）或 2026-12-31 19:30 跨年晚会" +
                            "（定时 1 小时，可写 19:30-21:00）；# 开头为注释，无法识别的行会列出行号。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = {
                                backupExportLauncher.launch("moto-calendar-backup.txt")
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("备份设置与提醒") }
                        OutlinedButton(
                            onClick = {
                                backupImportLauncher.launch(
                                    arrayOf("text/plain", "application/octet-stream", "*/*"),
                                )
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("恢复备份") }
                    }
                    Text(
                        "备份含显示/提醒等设置与生日、纪念日、倒计时、独立提醒；" +
                            "系统事件请用上面的 ics 导出。恢复前先预览确认，确认后覆盖现有设置与提醒。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsCard(title = "关于") {
                    SettingsInfoRow(label = "应用", value = appName)
                    SettingsInfoRow(label = "版本", value = versionName)
                    Text(
                        "仿制 Motorola 日历的布局与操作逻辑；不含联想账号等联想服务，" +
                            "不含广告；主题色跟随系统动态取色（Material You）。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }

    when (choiceDialog) {
        "nightMode" -> ChoiceBottomSheet(
            title = "夜间模式",
            options = NightMode.entries.map { it.label },
            selectedIndex = NightMode.entries.indexOf(settings.nightMode),
            onDismiss = { choiceDialog = null },
            onPick = { index ->
                update(refreshWidgets = true) {
                    it.copy(nightMode = NightMode.entries[index])
                }
                choiceDialog = null
            },
        )
        "firstDay" -> ChoiceBottomSheet(
            title = "一周从哪天开始",
            options = AppSettings.FIRST_DAY_OPTIONS.map { firstDayLabel(it) },
            selectedIndex = AppSettings.FIRST_DAY_OPTIONS.indexOf(settings.firstDayOfWeek),
            onDismiss = { choiceDialog = null },
            onPick = { index ->
                update(refreshWidgets = true) {
                    it.copy(firstDayOfWeek = AppSettings.FIRST_DAY_OPTIONS[index])
                }
                choiceDialog = null
            },
        )
        "reminder" -> ChoiceBottomSheet(
            title = "新建事件默认提醒",
            options = AppSettings.REMINDER_OPTIONS.map {
                if (it < 0) "不提醒" else reminderLabel(it)
            },
            selectedIndex = AppSettings.REMINDER_OPTIONS
                .indexOf(settings.defaultReminderMinutes),
            onDismiss = { choiceDialog = null },
            onPick = { index ->
                update { it.copy(defaultReminderMinutes = AppSettings.REMINDER_OPTIONS[index]) }
                choiceDialog = null
            },
        )
        "specialDays" -> ChoiceBottomSheet(
            title = "生日/纪念/倒计时默认提前",
            options = AppSettings.SPECIAL_DAYS_OPTIONS.map {
                if (it == 0) "当天" else "提前 $it 天"
            },
            selectedIndex = AppSettings.SPECIAL_DAYS_OPTIONS
                .indexOf(settings.specialRemindDaysBefore),
            onDismiss = { choiceDialog = null },
            onPick = { index ->
                update {
                    it.copy(specialRemindDaysBefore = AppSettings.SPECIAL_DAYS_OPTIONS[index])
                }
                choiceDialog = null
            },
        )
        "importCalendar" -> {
            val writable = calendars.filter { it.canCreate }
            ChoiceBottomSheet(
                title = "导入到",
                options = writable.map { it.displayName },
                selectedIndex = writable.indexOfFirst { it.id == importCalendarId },
                onDismiss = { choiceDialog = null },
                onPick = { index ->
                    importCalendarId = writable[index].id
                    choiceDialog = null
                },
            )
        }
    }

    pendingIcs?.let { events ->
        val targetName = calendars.firstOrNull { it.id == importCalendarId }
            ?.displayName ?: "所选日历"
        CalendarBottomSheet(
            title = "导入预览",
            onDismiss = { pendingIcs = null },
        ) {
            Text(
                "共 ${events.size} 条事件，将导入到「${targetName}」；" +
                    "与已有事件 UID 相同的会跳过。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(bottom = 8.dp))
            for (event in events.take(20)) {
                val dateText = if (event.allDay) {
                    "${event.start.toLocalDate()} 全天"
                } else {
                    event.start.toString().replace('T', ' ').take(16)
                }
                Text(
                    text = "· ${event.title.ifBlank { "（无标题）" }}  $dateText" +
                        if (event.rrule != null) "  重复" else "",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
            if (events.size > 20) {
                Text(
                    "…其余 ${events.size - 20} 条一并导入",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val icsWarnings = events.flatMap { it.warnings }.distinct()
            for (warning in icsWarnings.take(5)) {
                Text(
                    warning,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            SheetActionRow(
                onCancel = { pendingIcs = null },
                onConfirm = { confirmIcsImport() },
                confirmLabel = "导入",
            )
        }
    }

    pendingLineImport?.let { result ->
        val targetName = calendars.firstOrNull { it.id == importCalendarId }
            ?.displayName ?: "所选日历"
        CalendarBottomSheet(
            title = "逐行导入预览",
            onDismiss = { pendingLineImport = null },
        ) {
            Text(
                "共 ${result.events.size} 条可导入，将导入到「${targetName}」" +
                    if (result.errors.isNotEmpty()) "；${result.errors.size} 行无法识别，已跳过。" else "。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(bottom = 8.dp))
            for (event in result.events.take(20)) {
                val dateText = if (event.allDay) {
                    "${event.start.toLocalDate()} 全天"
                } else {
                    val startText = event.start.toString().replace('T', ' ').take(16)
                    val endText = event.end.toString().substringAfter('T').take(5)
                    "$startText–$endText"
                }
                Text(
                    text = "· ${event.title}  $dateText",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
            if (result.events.size > 20) {
                Text(
                    "…其余 ${result.events.size - 20} 条一并导入",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (error in result.errors.take(3)) {
                Text(
                    error,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (result.errors.size > 3) {
                Text(
                    "…另有 ${result.errors.size - 3} 行无法识别",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            SheetActionRow(
                onCancel = { pendingLineImport = null },
                onConfirm = { confirmLineImport() },
                confirmLabel = "导入",
            )
        }
    }

    pendingBackup?.let { content ->
        CalendarBottomSheet(
            title = "恢复备份",
            onDismiss = { pendingBackup = null },
        ) {
            Text(
                "备份含 ${content.specialDays.size} 条生日/纪念/倒计时/提醒与一份设置。" +
                    "确认后将覆盖当前的设置与提醒（系统事件不受影响）。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (day in content.specialDays.take(20)) {
                Text(
                    text = "· ${day.name}",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
            if (content.specialDays.size > 20) {
                Text(
                    "…其余 ${content.specialDays.size - 20} 条一并恢复",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SheetActionRow(
                onCancel = { pendingBackup = null },
                onConfirm = { confirmBackupRestore() },
                confirmLabel = "恢复",
            )
        }
    }

    if (showSpecialTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = settings.specialRemindMinuteOfDay / 60,
            initialMinute = settings.specialRemindMinuteOfDay % 60,
            is24Hour = true,
        )
        CalendarBottomSheet(
            title = "默认提醒时刻",
            onDismiss = { showSpecialTimePicker = false },
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = pickerState)
            }
            SheetActionRow(
                onCancel = { showSpecialTimePicker = false },
                onConfirm = {
                    update {
                        it.copy(
                            specialRemindMinuteOfDay =
                                pickerState.hour * 60 + pickerState.minute,
                        )
                    }
                    showSpecialTimePicker = false
                },
            )
        }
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

/** 只读信息行：左标签右当前值（关于卡用）。 */
@Composable
private fun SettingsInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 设置摘要行：左标签右当前值，点开选择弹窗，替代平铺的芯片墙。 */
@Composable
private fun OptionRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** ics 导入上限：选择器接受任意类型，大文件整读进内存会 OOM，流式读超限即停。 */
private const val MAX_ICS_BYTES = 10 * 1024 * 1024

private class IcsTooLargeException : Exception()

private fun readIcsText(input: InputStream): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > MAX_ICS_BYTES) throw IcsTooLargeException()
        out.write(buffer, 0, read)
    }
    return out.toByteArray().toString(Charsets.UTF_8)
}
