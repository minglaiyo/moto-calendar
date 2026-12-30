package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TimePicker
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.BuildConfig
import io.github.minglaiyo.calendar.data.HolidayPackStore
import io.github.minglaiyo.calendar.data.HolidaySync
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.Backup
import io.github.minglaiyo.calendar.domain.HolidayPack
import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.IcsEvent
import io.github.minglaiyo.calendar.domain.LineEvents
import io.github.minglaiyo.calendar.domain.NightMode
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.firstDayLabel
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.reminder.ReminderSound
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var showCustomReminder by remember { mutableStateOf(false) }
    var customMinutesText by remember { mutableStateOf("") }
    // ics 导入预览（原版导入预览页）：解析后先列出来，确认才落库。
    var pendingIcs by remember { mutableStateOf<List<IcsEvent>?>(null) }
    // 逐行文本导入预览：解析后先列出来，确认才落库。
    var pendingLineImport by remember { mutableStateOf<LineEvents.Result?>(null) }
    // 已导入的节假日数据包（按年份展示）。
    var holidayPacks by remember { mutableStateOf(HolidayPackStore.loadAll(context)) }
    // 本地版节假日数据临近过期提醒（可关闭）；联网版上次自动/手动更新时间。
    var showExpiryWarning by remember {
        mutableStateOf(!BuildConfig.ONLINE && HolidaySync.shouldWarnExpiry(context))
    }
    var lastHolidaySync by remember { mutableStateOf(HolidaySync.lastSyncMillis(context)) }
    // 本地备份恢复预览：确认后才覆盖设置与特殊日。
    var pendingBackup by remember { mutableStateOf<Backup.Content?>(null) }
    // 上次恢复前的旧数据副本（可解码才算数）：存在时显示「撤销上次恢复」入口。
    var hasRestoreUndo by remember { mutableStateOf(readRestoreUndo(context) != null) }
    var showUndoRestoreConfirm by remember { mutableStateOf(false) }
    var choiceDialog by remember { mutableStateOf<String?>(null) }
    var widgetRefreshJob by remember { mutableStateOf<Job?>(null) }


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

    // 自定义提醒音：系统铃声选择器（通知音类型），空选中 = 系统默认。
    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = result.data?.getParcelableExtra(
                RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                android.net.Uri::class.java,
            )
            update { it.copy(reminderSoundUri = picked?.toString()) }
        }
    }
    fun pickRingtone() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
            )
            settings.reminderSoundUri?.let {
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, it.toUri())
            }
        }
        ringtoneLauncher.launch(intent)
    }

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
            if (!CalendarPermission.openSettingsIfPermanentlyDenied(context)) {
                CalendarPermission.markRequested(context)
                permissionLauncher.launch(CalendarPermission.PERMISSIONS)
            }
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
                    // 手动导入写 manual 键，联网同步盖不掉（见 HolidayPackStore）。
                    val saved = HolidayPackStore.save(
                        context,
                        text,
                        parsed,
                        HolidayPackStore.Source.MANUAL,
                    )
                    if (saved) parsed else null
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

    // 联网版手动刷新节假日数据：失败保留旧数据并提示。
    fun refreshHolidayData() {
        busy = true
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) { HolidaySync.syncNow(context) }
                if (updated.isEmpty()) {
                    Toast.makeText(
                        context,
                        "更新失败，已保留现有节假日数据",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    holidayPacks = HolidayPackStore.loadAll(context)
                    lastHolidaySync = HolidaySync.lastSyncMillis(context)
                    Toast.makeText(
                        context,
                        "节假日数据已更新：${updated.joinToString("、") { "$it 年" }}",
                        Toast.LENGTH_LONG,
                    ).show()
                    runCatching { WidgetUpdater.refreshAll(context) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(
                    context,
                    "更新失败，已保留现有节假日数据",
                    Toast.LENGTH_LONG,
                ).show()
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
                    // 先把恢复前旧数据写成可撤销副本，写失败直接中止、不动现有数据；
                    // 覆盖中途失败由 applyBackupContent 回滚设置+纪念日并重排闹钟。
                    applyBackupContent(context, content, saveUndoCopy = true)
                }
                hasRestoreUndo = true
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
            } catch (_: RestoreUndoWriteException) {
                Toast.makeText(
                    context,
                    "无法保存恢复前的旧数据副本，已中止恢复，未做任何修改",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: BackupRestoreException) {
                // 回滚成功时副本已被清掉（恢复没发生）；回滚不完整时保留副本，
                // 入口还在，用户可再点「撤销上次恢复」重试。
                hasRestoreUndo = readRestoreUndo(context) != null
                Toast.makeText(
                    context,
                    if (e.rolledBack) {
                        "恢复失败，已回滚到恢复前的数据"
                    } else {
                        "恢复失败且回滚不完整，可用「撤销上次恢复」再试"
                    },
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } catch (_: Exception) {
                Toast.makeText(context, "恢复失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    // 撤销上次恢复：把恢复前副本写回（设置+纪念日），重排闹钟，成功后清掉副本。
    fun undoBackupRestore() {
        showUndoRestoreConfirm = false
        busy = true
        scope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    val content = readRestoreUndo(context) ?: return@withContext false
                    // 撤销本身失败时 applyBackupContent 回滚到撤销前状态，副本保留可重试。
                    applyBackupContent(context, content, saveUndoCopy = false)
                    restoreUndoFile(context).delete()
                    true
                }
                if (restored) {
                    // 副本删除失败时入口保留，不假装已清掉。
                    hasRestoreUndo = readRestoreUndo(context) != null
                    Toast.makeText(context, "已撤销上次恢复", Toast.LENGTH_LONG).show()
                    runCatching {
                        onDataChanged()
                        WidgetUpdater.refreshAll(context)
                    }
                } else {
                    hasRestoreUndo = false
                    Toast.makeText(
                        context,
                        "恢复前副本已损坏或不存在，无法撤销",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupRestoreException) {
                hasRestoreUndo = readRestoreUndo(context) != null
                Toast.makeText(
                    context,
                    if (e.rolledBack) {
                        "撤销失败，已保留当前数据，可再试"
                    } else {
                        "撤销失败且回滚不完整，可再点「撤销上次恢复」重试"
                    },
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    onDataChanged()
                    WidgetUpdater.refreshAll(context)
                }
            } catch (_: Exception) {
                Toast.makeText(context, "撤销失败", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        modifier = predictiveBackModifier { if (!busy) onBack() },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // 显示：开关序对 lenovo_display_content（节假日/农历/黄历/节日/周数；
                // 本地 showFestival 合并节日与节假日，故合并行置首），夜间/动态取色附后。
                SettingsCard(title = "显示") {
                    SwitchRow(
                        label = "节日与节假日",
                        checked = settings.showFestival,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showFestival = it) } },
                    )
                    SwitchRow(
                        label = "农历",
                        checked = settings.showLunar,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showLunar = it) } },
                    )
                    SwitchRow(
                        label = "黄历",
                        checked = settings.showAlmanac,
                        onCheckedChange = { update { s -> s.copy(showAlmanac = it) } },
                    )
                    SwitchRow(
                        label = "周数",
                        checked = settings.showWeekNumber,
                        onCheckedChange = { update(refreshWidgets = true) { s -> s.copy(showWeekNumber = it) } },
                    )
                    OptionRow(
                        label = "夜间模式",
                        value = settings.nightMode.label,
                        onClick = { choiceDialog = "nightMode" },
                    )
                }

                // 节假日数据：本地版手动导入数据包（临近过期提醒）；
                // 联网版每两个月自动更新，也可手动刷新。
                SettingsCard(title = "节假日数据") {
                    if (showExpiryWarning) {
                        SettingsInfoRow(
                            label = "数据即将过期",
                            value = "当前数据覆盖到 ${HolidaySync.latestCoveredYear(context)} 年，" +
                                "新年份公布后请导入新数据包",
                        )
                        OutlinedButton(
                            onClick = {
                                HolidaySync.dismissExpiryWarning(context)
                                showExpiryWarning = false
                            },
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("知道了，不再提醒") }
                    }
                    if (BuildConfig.ONLINE) {
                        SettingsInfoRow(
                            label = "自动更新",
                            value = if (lastHolidaySync == 0L) {
                                "每两个月自动更新，尚未更新过"
                            } else {
                                "每两个月自动更新，上次 " + DateTimeFormatter
                                    .ofPattern("yyyy-MM-dd HH:mm")
                                    .withZone(ZoneId.systemDefault())
                                    .format(Instant.ofEpochMilli(lastHolidaySync))
                            },
                        )
                        Button(
                            onClick = { refreshHolidayData() },
                            enabled = !busy,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("立即更新节假日数据") }
                    }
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
                    OptionRow(
                        label = "提醒音",
                        value = ReminderSound.label(context, settings),
                        onClick = { pickRingtone() },
                    )
                    SwitchRow(
                        label = "提醒音循环播放",
                        checked = settings.reminderSoundLoop,
                        onCheckedChange = {
                            update { s -> s.copy(reminderSoundLoop = it) }
                        },
                    )
                    SwitchRow(
                        label = "提醒振动",
                        checked = settings.reminderVibrate,
                        onCheckedChange = {
                            update { s -> s.copy(reminderVibrate = it) }
                        },
                    )
                    SwitchRow(
                        label = "日程提醒通知",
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
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(
                            "跟随系统时区",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            ZoneId.systemDefault().id,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SettingsCard(title = "日历账号与可见性") {
                    if (calendars.isEmpty()) {
                        Text(
                            "未授权日历",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                if (!CalendarPermission
                                        .openSettingsIfPermanentlyDenied(context)
                                ) {
                                    CalendarPermission.markRequested(context)
                                    permissionLauncher.launch(CalendarPermission.PERMISSIONS)
                                }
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
                    }
                }

                SettingsCard(title = "备份与恢复") {
                    val writable = calendars.filter { it.canCreate }
                    if (writable.isEmpty()) {
                        Text(
                            "未授权日历",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                    // 恢复前旧数据副本还在时才显示，撤销后入口消失。
                    if (hasRestoreUndo) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(
                                onClick = { showUndoRestoreConfirm = true },
                                enabled = !busy,
                                shape = RoundedCornerShape(percent = 50),
                            ) { Text("撤销上次恢复") }
                        }
                    }
                }
                SettingsCard(title = "关于") {
                    SettingsInfoRow(label = "应用", value = appName)
                    SettingsInfoRow(label = "版本", value = versionName)
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }

    if (showCustomReminder) {
        AlertDialog(
            onDismissRequest = { showCustomReminder = false },
            title = { Text("自定义默认提醒") },
            text = {
                TextField(
                    value = customMinutesText,
                    onValueChange = { customMinutesText = it.filter(Char::isDigit).take(6) },
                    label = { Text("提前分钟数（0 = 准时）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val minutes = customMinutesText.toIntOrNull()
                    if (minutes != null) {
                        update { it.copy(defaultReminderMinutes = minutes) }
                        showCustomReminder = false
                    }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomReminder = false }) { Text("取消") }
            },
        )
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
            } + "自定义分钟…",
            selectedIndex = AppSettings.REMINDER_OPTIONS
                .indexOf(settings.defaultReminderMinutes),
            onDismiss = { choiceDialog = null },
            onPick = { index ->
                if (index == AppSettings.REMINDER_OPTIONS.size) {
                    customMinutesText = settings.defaultReminderMinutes
                        .takeIf { it >= 0 }?.toString() ?: ""
                    showCustomReminder = true
                } else {
                    update {
                        it.copy(defaultReminderMinutes = AppSettings.REMINDER_OPTIONS[index])
                    }
                }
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

    if (showUndoRestoreConfirm) {
        CalendarBottomSheet(
            title = "撤销上次恢复",
            onDismiss = { showUndoRestoreConfirm = false },
        ) {
            Text(
                "将回到上次恢复之前的设置与生日/纪念/倒计时/提醒，" +
                    "恢复之后的新增与修改会被覆盖（系统事件不受影响）。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SheetActionRow(
                onCancel = { showUndoRestoreConfirm = false },
                onConfirm = { undoBackupRestore() },
                confirmLabel = "撤销恢复",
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

// ---- 备份恢复安全网 ----

/** 恢复前旧数据副本写不进去：恢复尚未开始，现有数据原样未动。 */
private class RestoreUndoWriteException(cause: Throwable) : Exception(cause)

/** 覆盖中途失败：[rolledBack] 为 true 表示已完整回到操作前数据。 */
private class BackupRestoreException(cause: Throwable, val rolledBack: Boolean) :
    Exception(cause)

private fun restoreUndoFile(context: Context): File =
    File(context.filesDir, "backup-before-restore.txt")

/** 读恢复前副本并严格解码；不存在/损坏返回 null（入口据此隐藏）。 */
private fun readRestoreUndo(context: Context): Backup.Content? = runCatching {
    val file = restoreUndoFile(context)
    if (!file.isFile) null else Backup.decode(file.readText())
}.getOrNull()

/**
 * 把操作前数据写成可撤销副本：先写临时文件并回读校验可解码，
 * 再改名替换旧副本，任一步失败抛 [RestoreUndoWriteException]，
 * 调用方据此中止恢复，旧副本也不会被写坏一半。
 */
private fun writeRestoreUndo(
    context: Context,
    settings: AppSettings,
    days: List<SpecialDay>,
) {
    val target = restoreUndoFile(context)
    val temp = File(context.filesDir, "backup-before-restore.txt.tmp")
    try {
        temp.writeText(Backup.encode(settings, days))
        if (Backup.decode(temp.readText()) == null) {
            throw IOException("恢复前副本校验失败")
        }
        if (!temp.renameTo(target)) throw IOException("恢复前副本落盘失败")
    } catch (e: Exception) {
        runCatching { temp.delete() }
        throw RestoreUndoWriteException(e)
    }
}

/**
 * 把一份备份内容写进设置+纪念日并重排闹钟（恢复与撤销共用），须在后台线程调用。
 * [saveUndoCopy] 为 true 时先留操作前副本，写失败抛 [RestoreUndoWriteException]
 * 且不动任何数据；覆盖任一步失败则回滚设置+纪念日、重排闹钟，
 * 不停在半恢复状态，再抛 [BackupRestoreException]。
 * 完整回滚后清掉刚写的副本（恢复没发生，入口不该留着）；
 * 回滚不完整则保留副本，用户可从「撤销上次恢复」重试。
 */
private fun applyBackupContent(
    context: Context,
    content: Backup.Content,
    saveUndoCopy: Boolean,
) {
    val repository = SpecialDayRepository(context)
    val oldSettings = SettingsStore.current(context)
    val oldDays = repository.load()
    if (saveUndoCopy) writeRestoreUndo(context, oldSettings, oldDays)
    try {
        // 取消旧条目闹钟，防 id 复用时旧稍后提醒误发到新条目。
        SpecialDayReminder.cancelAll(context, oldDays)
        SettingsStore.update(context) { content.settings }
        if (!repository.replaceAll(content.specialDays)) {
            throw IOException("恢复落盘失败")
        }
        SpecialDayReminder.rescheduleAll(context)
    } catch (e: Exception) {
        var rolledBack = true
        // 先撤掉新条目可能已排的闹钟，再把设置与纪念日写回操作前。
        runCatching { SpecialDayReminder.cancelAll(context, content.specialDays) }
        runCatching { SettingsStore.update(context) { oldSettings } }
            .onFailure { rolledBack = false }
        if (!runCatching { repository.replaceAll(oldDays) }.getOrDefault(false)) {
            rolledBack = false
        }
        // 无论回滚是否完整都按仓库现状重排闹钟，不留无闹钟/错闹钟状态。
        runCatching { SpecialDayReminder.rescheduleAll(context) }
            .onFailure { rolledBack = false }
        if (rolledBack && saveUndoCopy) {
            runCatching { restoreUndoFile(context).delete() }
        }
        throw BackupRestoreException(e, rolledBack)
    }
}
