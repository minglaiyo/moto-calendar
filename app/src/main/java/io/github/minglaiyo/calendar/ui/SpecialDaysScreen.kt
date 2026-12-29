package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 生日/纪念日/倒计时/独立提醒（对齐原版 ReminderListActivity 布局与弹窗逻辑）：
 * - 列表页 reminder_list_fragment：顶部大数字头（最近一条还有几天）+
 *   ExpandableListView 分组（生日/纪念日/倒计时/提醒，可折叠）+ 空状态图+文案；
 *   长按条目弹操作底页（编辑/删除），删除走居中确认（底页只做选择类）。
 * - 编辑页 birthday_edit_layout / editcountdown_fragment：顶部大标题输入、
 *   类型页签（选中下划线）、逐行「标签 + 值 + ›」点开选择底页；
 *   生日不许选未来日期（原版文案），有未保存修改返回先确认放弃。
 *   独立提醒为一次性：只编名称/日期/时刻/备注，无农历基准/年份/提前天数。
 * - 「从联系人导入生日」入口：申请 READ_CONTACTS 后查联系人生日事件，
 *   按姓名+月日去重导入为生日条目。
 * 本地存储 + 通知提醒；保存/删除/导入后重排闹钟并回调首页刷新标记。
 * 除联想账号/广告外不缺项；颜色走 MD 动态取色，全圆角、无直角。
 */
@Composable
fun SpecialDaysScreen(
    onBack: () -> Unit,
    onChanged: () -> Unit,
    sessionKey: Int = 0,
    initialDate: LocalDate? = null,
    autoNew: Boolean = false,
    initialEditingId: Long? = null,
    initialKindName: String? = null,
) {
    val context = LocalContext.current
    val repository = remember { SpecialDayRepository(context) }
    var days by remember { mutableStateOf(repository.load()) }
    // null=列表；id=0 新建；id>0 编辑该条。
    // 长按日期格「添加」进来直接开编辑器且日期预置该日；sessionKey 区分每次进入。
    var editingId by rememberSaveable(sessionKey) {
        mutableStateOf<Long?>(initialEditingId ?: if (autoNew) 0L else null)
    }
    var editorSession by rememberSaveable(sessionKey) { mutableStateOf(sessionKey) }
    var newKind by rememberSaveable(
        stateSaver = Saver<SpecialKind, String>(
            save = { it.name },
            restore = { SpecialKind.valueOf(it) },
        ),
    ) {
        mutableStateOf(
            initialKindName?.let { runCatching { SpecialKind.valueOf(it) }.getOrNull() }
                ?: SpecialKind.BIRTHDAY,
        )
    }
    var showNewKindSheet by remember { mutableStateOf(false) }

    // 保存/删除/导入后除了通知首页刷新标记，也刷新桌面倒数小部件。
    fun notifyChanged() {
        onChanged()
        runCatching { WidgetUpdater.refreshAll(context) }
    }

    // 通知权限：保存时申请（拒绝也能存，只是收不到通知）。
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 从联系人导入生日：查询与落库走 IO 线程，结果回主线程刷新列表/闹钟/Toast。
    val importScope = rememberCoroutineScope()
    var importingContacts by remember { mutableStateOf(false) }
    fun importContactBirthdays() {
        if (importingContacts) return
        importingContacts = true
        importScope.launch {
            val result = withContext(Dispatchers.IO) {
                importBirthdaysFromContacts(context, repository)
            }
            importingContacts = false
            if (result == null) {
                Toast.makeText(
                    context,
                    "读取联系人失败，未导入生日",
                    Toast.LENGTH_SHORT,
                ).show()
                return@launch
            }
            days = repository.load()
            result.imported.forEach { SpecialDayReminder.schedule(context, it) }
            if (result.imported.isNotEmpty()) {
                requestNotificationPermission()
                notifyChanged()
            }
            Toast.makeText(
                context,
                when {
                    result.imported.isEmpty() && result.skipped == 0 ->
                        "联系人中没有可导入的生日"
                    result.skipped == 0 ->
                        "已导入 ${result.imported.size} 个生日"
                    else ->
                        "已导入 ${result.imported.size} 个生日，" +
                            "跳过 ${result.skipped} 个（重复或日期无法识别）"
                },
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            importContactBirthdays()
        } else {
            Toast.makeText(
                context,
                "未获得联系人权限，无法导入生日",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    fun requestContactImport() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            importContactBirthdays()
        } else {
            contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    val editing = editingId
    if (editing != null) {
        key(editorSession) {
            SpecialDayEditor(
                initial = days.firstOrNull { it.id == editing },
                initialKind = newKind,
                initialDate = initialDate,
                onBack = { editingId = null },
                onSave = { draft ->
                    val stored = repository.upsert(draft)
                    days = repository.load()
                    SpecialDayReminder.schedule(context, stored)
                    requestNotificationPermission()
                    // 精确闹钟未授权时提醒可能延迟，引导去系统设置开启（只提示不拦截保存）。
                    val alarmManager = context.getSystemService(android.app.AlarmManager::class.java)
                    if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
                        Toast.makeText(
                            context,
                            "精确闹钟未授权，提醒可能延迟；可在系统设置中为本应用开启",
                            Toast.LENGTH_LONG,
                        ).show()
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    android.net.Uri.parse("package:" + context.packageName),
                                ),
                            )
                        }
                    }
                    editingId = null
                    notifyChanged()
                },
                onDelete = { id ->
                    days = repository.delete(id)
                    SpecialDayReminder.cancel(context, id)
                    editingId = null
                    notifyChanged()
                },
            )
        }
        return
    }

    val today = LocalDate.now()
    // decorate-sort：nextOccurrence（农历走 ICU 换算）每条只预计算一次，
    // 排序比较器与卡片/头部组合都复用结果，不再每次比较、每卡重算。
    val sorted = remember(days, today) {
        days.map { day ->
            day to SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
        }.sortedWith(
            compareBy<Pair<SpecialDay, SpecialOccurrence?>> {
                it.second?.date ?: LocalDate.MAX
            }.thenBy { it.first.name },
        )
    }
    // 长按操作底页的目标条目；删除确认目标（居中弹窗）。
    var actionDay by remember { mutableStateOf<SpecialDay?>(null) }
    var deleteDay by remember { mutableStateOf<SpecialDay?>(null) }
    var collapsedKinds by remember { mutableStateOf<Set<SpecialKind>>(emptySet()) }

    Scaffold(
        modifier = predictiveBackModifier(onBack = onBack),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewKindSheet = true },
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
            SpecialTopBar(title = "生日 · 纪念 · 倒计时 · 提醒", onBack = onBack)
            // 从联系人导入生日入口（空状态时也在，方便首次导入）。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button, enabled = !importingContacts) {
                        requestContactImport()
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                ) {
                    Text(
                        if (importingContacts) "正在导入联系人生日…" else "从联系人导入生日",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "读取联系人里记的生日，按姓名和月日去重",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sorted.isEmpty()) {
                // 原版空状态：居中图 + 文案（reminder_list_fragment 空视图）。
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 40.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                    Text(
                        "还没有生日、纪念日、倒计时或提醒",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                    Text(
                        "点右下角添加，支持公历、农历与双提醒，到时通知你；" +
                            "也可以从联系人导入生日。",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 4.dp,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 大数字头：最近一条还有几天（reminder_list_fragment 头部）。
                    item { NearestHeader(sorted.first().first, sorted.first().second, today) }
                    // 分组列表（ExpandableListView）：组头可折叠，组内按最近排序。
                    for (kind in SpecialKind.entries) {
                        val group = sorted.filter { it.first.kind == kind }
                        if (group.isEmpty()) continue
                        val collapsed = kind in collapsedKinds
                        item(key = "group-$kind") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(role = Role.Button) {
                                        collapsedKinds = if (collapsed) {
                                            collapsedKinds - kind
                                        } else {
                                            collapsedKinds + kind
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${SpecialDays.kindLabel(kind)} · ${group.size}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    if (collapsed) {
                                        Icons.Filled.KeyboardArrowDown
                                    } else {
                                        Icons.Filled.KeyboardArrowUp
                                    },
                                    contentDescription = if (collapsed) "展开" else "折叠",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!collapsed) {
                            items(group, key = { it.first.id }) { (day, next) ->
                                SpecialDayCard(
                                    day = day,
                                    next = next,
                                    today = today,
                                    onClick = {
                                        editorSession++
                                        editingId = day.id
                                    },
                                    onLongClick = { actionDay = day },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewKindSheet) {
        // 原版新建先选类型，再进对应编辑页（四类各一页）。
        CalendarBottomSheet(title = "新建", onDismiss = { showNewKindSheet = false }) {
            for (kind in SpecialKind.entries) {
                SheetOptionRow(
                    icon = kindIcon(kind),
                    label = SpecialDays.kindLabel(kind),
                    detail = when (kind) {
                        SpecialKind.BIRTHDAY -> "公历 / 农历 / 双提醒，显示年龄"
                        SpecialKind.ANNIVERSARY -> "每年重复，显示周年数"
                        SpecialKind.COUNTDOWN -> "到目标日还剩几天"
                        SpecialKind.REMINDER -> "一次性，目标日到时刻通知你"
                    },
                ) {
                    showNewKindSheet = false
                    newKind = kind
                    editorSession++
                    editingId = 0L
                }
            }
        }
    }

    actionDay?.let { day ->
        CalendarBottomSheet(title = day.name, onDismiss = { actionDay = null }) {
            SheetOptionRow(Icons.Filled.Edit, "编辑", specialDateLabel(day)) {
                actionDay = null
                editorSession++
                editingId = day.id
            }
            SheetOptionRow(Icons.Filled.Delete, "删除", "月视图标记与提醒一并取消") {
                actionDay = null
                deleteDay = day
            }
        }
    }

    deleteDay?.let { day ->
        AlertDialog(
            onDismissRequest = { deleteDay = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text("删除「${day.name}」？") },
            text = { Text("删除后月视图标记与提醒一并取消。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDay = null
                        days = repository.delete(day.id)
                        SpecialDayReminder.cancel(context, day.id)
                        notifyChanged()
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteDay = null }) { Text("取消") }
            },
        )
    }
}

/** 顶部大数字头：最近一条的名称 + 大号剩余天数 + 日期（原版头部排法）。 */
@Composable
private fun NearestHeader(day: SpecialDay, next: SpecialOccurrence?, today: LocalDate) {
    val left = when {
        day.isOneShot -> SpecialDays.oneShotTarget(day)
            ?.let { ChronoUnit.DAYS.between(today, it) }
        next != null -> ChronoUnit.DAYS.between(today, next.date)
        else -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                when {
                    left == null -> day.name
                    left == 0L -> "今天 · ${day.name}"
                    left > 0 -> "距离${day.name}还有"
                    else -> "${day.name}已过"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (left != null && left != 0L) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(
                        "${kotlin.math.abs(left)}",
                        fontSize = 60.sp,
                        lineHeight = 60.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "天",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                    )
                }
            }
            Text(
                listOf(
                    SpecialDays.kindLabel(day.kind),
                    specialDateLabel(day),
                    next?.let { SpecialDays.yearsLabel(it) } ?: "",
                ).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SheetOptionRow(
    icon: ImageVector,
    label: String,
    detail: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp),
        ) {
            Text(
                label,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                detail,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun kindIcon(kind: SpecialKind): ImageVector = when (kind) {
    SpecialKind.BIRTHDAY -> Icons.Filled.Person
    SpecialKind.ANNIVERSARY -> Icons.Filled.Favorite
    SpecialKind.COUNTDOWN -> Icons.Filled.DateRange
    SpecialKind.REMINDER -> Icons.Filled.Notifications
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpecialDayCard(
    day: SpecialDay,
    next: SpecialOccurrence?,
    today: LocalDate,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val (avatarContainer, avatarContent) = when (day.kind) {
        SpecialKind.BIRTHDAY ->
            MaterialTheme.colorScheme.primaryContainer to
                MaterialTheme.colorScheme.onPrimaryContainer
        SpecialKind.ANNIVERSARY ->
            MaterialTheme.colorScheme.secondaryContainer to
                MaterialTheme.colorScheme.onSecondaryContainer
        SpecialKind.COUNTDOWN ->
            MaterialTheme.colorScheme.tertiaryContainer to
                MaterialTheme.colorScheme.onTertiaryContainer
        SpecialKind.REMINDER ->
            MaterialTheme.colorScheme.errorContainer to
                MaterialTheme.colorScheme.onErrorContainer
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(avatarContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    kindIcon(day.kind),
                    contentDescription = SpecialDays.kindLabel(day.kind),
                    tint = avatarContent,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
            ) {
                Text(
                    day.name,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val years = next?.let { SpecialDays.yearsLabel(it) } ?: ""
                Text(
                    listOf(
                        specialDateLabel(day),
                        if (day.isOneShot) {
                            ""
                        } else {
                            SpecialDays.basisLabel(day.basis)
                        },
                        years,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
                if (day.isReminder) {
                    Text(
                        "%02d:%02d 提醒".format(
                            day.remindMinuteOfDay / 60,
                            day.remindMinuteOfDay % 60,
                        ),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                } else if (next != null && !day.isCountdown) {
                    Text(
                        "下次 ${next.date.year}年${next.date.monthValue}月" +
                            "${next.date.dayOfMonth}日" +
                            if (next.lunar) "（农历）" else "",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            // 右侧倒计时徽标（原版列表行尾天数）。
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    specialCountdownLabel(day, today, next),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

/** 还剩/就是今天/已过文案（列表与议程卡共用）。 */
internal fun specialCountdownLabel(day: SpecialDay, today: LocalDate): String =
    specialCountdownLabel(
        day,
        today,
        if (day.isOneShot) {
            null
        } else {
            SpecialDays.nextOccurrence(day, today, LunarCalendar::lunarToSolar)
        },
    )

/** 同上，但复用调用方已预计算的下一次发生，不再重算（列表卡片用）。 */
private fun specialCountdownLabel(
    day: SpecialDay,
    today: LocalDate,
    next: SpecialOccurrence?,
): String {
    if (day.isOneShot) {
        val target = SpecialDays.oneShotTarget(day) ?: return ""
        val left = ChronoUnit.DAYS.between(today, target)
        return when {
            left == 0L -> "就是今天"
            left > 0 -> if (day.isCountdown) "还剩 $left 天" else "还有 $left 天"
            else -> "已过 ${-left} 天"
        }
    }
    val occurrence = next ?: return ""
    val left = ChronoUnit.DAYS.between(today, occurrence.date)
    return if (left == 0L) "就是今天" else "还有 $left 天"
}

/** 日期文案：公历/农历/双提醒/倒计时目标日/提醒目标日与时刻。 */
internal fun specialDateLabel(day: SpecialDay): String {
    val solar = "${day.month}月${day.day}日"
    val lunar = "农历${LunarCalendar.monthName(day.lunarMonth, day.lunarLeap)}" +
        LunarCalendar.dayName(day.lunarDay)
    return when {
        day.isReminder -> "${day.year}年$solar " +
            "%02d:%02d".format(day.remindMinuteOfDay / 60, day.remindMinuteOfDay % 60)
        day.isCountdown -> "${day.year}年$solar"
        day.basis == SpecialBasis.SOLAR ->
            if (day.year != null) "${day.year}年$solar" else solar
        day.basis == SpecialBasis.LUNAR -> lunar
        else -> "公历$solar · $lunar"
    }
}

@Composable
internal fun SpecialDayEditor(
    initial: SpecialDay?,
    initialKind: SpecialKind,
    initialDate: LocalDate? = null,
    onBack: () -> Unit,
    onSave: (SpecialDay) -> Unit,
    onDelete: (Long) -> Unit,
    // 统一新建页：非 null 时顶部是日程/生日/纪念/倒计时/提醒五类切换，
    // 切回日程经 onCreateFieldsChange 把名称/日期同步回日程草稿；
    // 特殊日之间切换只换 kind，表单状态不丢。initialName 为日程侧已填标题。
    createType: String? = null,
    onCreateTypeChange: ((String) -> Unit)? = null,
    onCreateFieldsChange: ((String, LocalDate) -> Unit)? = null,
    initialName: String = "",
) {
    var kind by rememberSaveable(
        stateSaver = Saver<SpecialKind, String>(
            save = { it.name },
            restore = { SpecialKind.valueOf(it) },
        ),
    ) { mutableStateOf(initial?.kind ?: initialKind) }
    var name by rememberSaveable { mutableStateOf(initial?.name ?: initialName) }
    var basis by rememberSaveable(
        stateSaver = Saver<SpecialBasis, String>(
            save = { it.name },
            restore = { SpecialBasis.valueOf(it) },
        ),
    ) { mutableStateOf(initial?.basis ?: SpecialBasis.SOLAR) }
    // 以所选公历日期为锚：农历月日由它换算存下（编辑已有条目时先还原锚点日）。
    // initialAnchorDate 记打开时的锚点：用户没改日期时保存原样保留已存的
    // 公历/农历两套字段，不由锚点重算（见 buildDraft）。
    val initialAnchorDate = remember {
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
        } ?: initialDate ?: LocalDate.now()
    }
    var anchorDate by rememberSaveable(
        stateSaver = Saver<LocalDate, Long>(
            save = { it.toEpochDay() },
            restore = { LocalDate.ofEpochDay(it) },
        ),
    ) { mutableStateOf(initialAnchorDate) }
    var rememberYear by rememberSaveable { mutableStateOf(initial?.year != null) }
    val defaultSettings by SettingsStore.state.collectAsStateWithLifecycle()
    var remindDaysBefore by rememberSaveable {
        mutableStateOf(initial?.remindDaysBefore ?: defaultSettings.specialRemindDaysBefore)
    }
    var remindTime by rememberSaveable(
        stateSaver = Saver<LocalTime, Int>(
            save = { it.hour * 60 + it.minute },
            restore = { LocalTime.of(it / 60, it % 60) },
        ),
    ) {
        mutableStateOf(
            initial?.let {
                LocalTime.of(it.remindMinuteOfDay / 60, it.remindMinuteOfDay % 60)
            } ?: LocalTime.of(
                defaultSettings.specialRemindMinuteOfDay / 60,
                defaultSettings.specialRemindMinuteOfDay % 60,
            ),
        )
    }
    var note by rememberSaveable { mutableStateOf(initial?.note ?: "") }
    // 当前打开的选择底页：date/time/basis/remind，null 为无（原版选择页逻辑）。
    var sheet by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val anchorLunar = remember(anchorDate) { LunarCalendar.from(anchorDate) }
    // 原版校验：生日不能选未来日期（记年份时才判，年份不记只看月日无从判）。
    val futureBirthday = kind == SpecialKind.BIRTHDAY && rememberYear &&
        anchorDate.isAfter(LocalDate.now())
    // 独立提醒是一次性的：时刻已过存下去永远不会触发，禁止保存并提示改时间。
    val pastReminder = kind == SpecialKind.REMINDER &&
        !anchorDate.atTime(remindTime).isAfter(java.time.LocalDateTime.now())
    val canSave = name.isNotBlank() && !futureBirthday && !pastReminder

    // 用户是否改过日期：改回打开时的锚点视为没改。
    val dateEdited = anchorDate != initialAnchorDate

    fun buildDraft(): SpecialDay {
        val isCountdown = kind == SpecialKind.COUNTDOWN
        val isReminder = kind == SpecialKind.REMINDER
        // 一次性条目（倒计时/独立提醒）：目标年月日恒有值、无农历基准。
        val isOneShot = isCountdown || isReminder
        // 编辑已有条目且日期没动过：公历/农历两套字段原样保留，只改用户
        // 动过的其它项。锚点只是当年/当前年的还原（不记年份用当前年拼、
        // 2 月 29 日平年钳 28 日、农历三十遇廿九月钳廿九、双提醒农历字段
        // 与今年公历日对应不上），由它全重算会悄悄挪走没改的那套日期。
        // 用户改了日期（或新建）才两套都由所选日推算，与新建流程一致。
        val stored = if (dateEdited) null else initial
        // 年份同理：原有年份时保留原 year/lunarYear（农历腊月锚点落在
        // 次年公历 1 月，由锚点取年会把起始年改掉一年）；原不记年份、
        // 这次打开记年份开关（或转倒计时）时才由锚点取年。
        val storedYear = stored?.year
        return SpecialDay(
            id = initial?.id ?: 0L,
            kind = kind,
            name = name.trim(),
            basis = if (isOneShot) SpecialBasis.SOLAR else basis,
            year = when {
                isOneShot -> storedYear ?: anchorDate.year
                !rememberYear -> null
                else -> storedYear ?: anchorDate.year
            },
            month = stored?.month ?: anchorDate.monthValue,
            day = stored?.day ?: anchorDate.dayOfMonth,
            lunarMonth = stored?.lunarMonth ?: anchorLunar.month,
            lunarDay = stored?.lunarDay ?: anchorLunar.day,
            lunarLeap = stored?.lunarLeap ?: anchorLunar.isLeapMonth,
            lunarYear = when {
                isOneShot || !rememberYear -> null
                storedYear != null -> stored?.lunarYear
                else -> anchorLunar.year
            },
            // 独立提醒恒不提前：触发时刻就是 remindMinuteOfDay。
            remindDaysBefore = if (isReminder) 0 else remindDaysBefore,
            remindMinuteOfDay = remindTime.hour * 60 + remindTime.minute,
            note = note.trim(),
        )
    }
    val draft = buildDraft()

    // 未保存修改判定：返回时先确认放弃（原版逻辑）。编辑已有条目时
    // draft 与 initial 全字段比（含农历月日/闰月/lunarYear）：没动过
    // draft 与 initial 完全相等，不假 dirty；只改基准/开关等也会被比出。
    // 新建保持原判定：任一项偏离打开时的初值即 dirty。
    val dirty = if (initial != null) {
        draft != initial
    } else {
        kind != initialKind ||
            name.isNotEmpty() ||
            basis != SpecialBasis.SOLAR ||
            rememberYear ||
            note.isNotEmpty() ||
            remindDaysBefore != defaultSettings.specialRemindDaysBefore ||
            remindTime != LocalTime.of(
                defaultSettings.specialRemindMinuteOfDay / 60,
                defaultSettings.specialRemindMinuteOfDay % 60,
            ) ||
            dateEdited
    }

    fun requestBack() {
        if (dirty) showDiscardConfirm = true else onBack()
    }

    Scaffold(
        modifier = predictiveBackModifier(onBack = ::requestBack),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SpecialTopBar(
                title = when {
                    initial != null -> "编辑${SpecialDays.kindLabel(kind)}"
                    onCreateTypeChange != null -> "新建"
                    else -> "新建${SpecialDays.kindLabel(kind)}"
                },
                onBack = ::requestBack,
            ) {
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
                if (onCreateTypeChange != null) {
                    // 统一新建页五类切换，替代特殊日四类页签。
                    CreateTypeSelector(createType ?: kind.name) { type ->
                        if (type == "EVENT") {
                            onCreateFieldsChange?.invoke(name, anchorDate)
                            onCreateTypeChange(type)
                        } else {
                            kind = SpecialKind.valueOf(type)
                            onCreateTypeChange(type)
                        }
                    }
                } else {
                    // 类型页签：选中项下划线（editcountdown_fragment 页签排法）。
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (option in SpecialKind.entries) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(role = Role.Button) { kind = option }
                                    .padding(top = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    SpecialDays.kindLabel(option),
                                    fontSize = 16.sp,
                                    fontWeight = if (kind == option) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Medium
                                    },
                                    color = if (kind == option) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Box(
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .width(48.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(percent = 50))
                                        .background(
                                            if (kind == option) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.Transparent
                                            },
                                        ),
                                )
                            }
                        }
                    }
                }

                EditorCard {
                    // 顶部大标题输入（editcountdown_fragment 首行 EditText）。
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = {
                            Text(
                                when (kind) {
                                    SpecialKind.BIRTHDAY -> "谁的生日"
                                    SpecialKind.ANNIVERSARY -> "纪念日名称"
                                    SpecialKind.COUNTDOWN -> "倒计时名称"
                                    SpecialKind.REMINDER -> "提醒名称"
                                },
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                    if (kind == SpecialKind.BIRTHDAY ||
                        kind == SpecialKind.ANNIVERSARY
                    ) {
                        ClickRow(
                            label = "日期基准",
                            value = SpecialDays.basisLabel(basis),
                            onClick = { sheet = "basis" },
                        )
                    }
                    ClickRow(
                        label = when (kind) {
                            SpecialKind.COUNTDOWN -> "目标日"
                            SpecialKind.REMINDER -> "提醒日期"
                            else -> "日期"
                        },
                        // draft 的两套字段：未改日期时是已存值（不记年份的
                        // 2 月 29 日/农历三十、双提醒的农历日都按存的显示，
                        // 年份不记时借锚点年份占位），改了日期即所选日推算值。
                        // 独立提醒只显示公历目标日，不带农历。
                        value = if (kind == SpecialKind.REMINDER) {
                            "${draft.year ?: anchorDate.year}年${draft.month}月" +
                                "${draft.day}日"
                        } else {
                            "${draft.year ?: anchorDate.year}年${draft.month}月" +
                                "${draft.day}日 · 农历" +
                                LunarCalendar.monthName(
                                    draft.lunarMonth,
                                    draft.lunarLeap,
                                ) +
                                LunarCalendar.dayName(draft.lunarDay)
                        },
                        onClick = { sheet = "date" },
                    )
                    if (futureBirthday) {
                        Text(
                            "你不能输入未来的生日哦！",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    if (kind == SpecialKind.BIRTHDAY ||
                        kind == SpecialKind.ANNIVERSARY
                    ) {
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
                    if (kind == SpecialKind.COUNTDOWN ||
                        kind == SpecialKind.REMINDER
                    ) {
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
                    if (kind != SpecialKind.REMINDER) {
                        ClickRow(
                            label = "提前",
                            value = remindLabel(remindDaysBefore),
                            onClick = { sheet = "remind" },
                        )
                    }
                    ClickRow(
                        label = if (kind == SpecialKind.REMINDER) "提醒时刻" else "时刻",
                        value = "%02d:%02d".format(remindTime.hour, remindTime.minute),
                        onClick = { sheet = "time" },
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

                if (pastReminder) {
                    Text(
                        "提醒时刻已过，请改到将来的日期和时刻",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (futureBirthday) {
                    Text(
                        "生日不能选未来日期",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // 保存只在顶部 ✓，删除只在底部（与日程编辑页统一）。
                if (initial != null) {
                    Text(
                        "删除${SpecialDays.kindLabel(kind)}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(role = Role.Button) { showDeleteConfirm = true }
                            .padding(vertical = 12.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    when (sheet) {
        "date" -> SpecialDatePickDialog(
            initial = anchorDate,
            onDismiss = { sheet = null },
            onPick = { anchorDate = it },
        )
        "time" -> SpecialTimePickDialog(
            initial = remindTime,
            onDismiss = { sheet = null },
            onPick = { remindTime = it },
        )
        "basis" -> ChoiceBottomSheet(
            title = "日期基准",
            options = SpecialBasis.entries.map { SpecialDays.basisLabel(it) },
            selectedIndex = SpecialBasis.entries.indexOf(basis),
            onDismiss = { sheet = null },
            onPick = { index ->
                basis = SpecialBasis.entries[index]
                sheet = null
            },
        )
        "remind" -> ChoiceBottomSheet(
            title = "提前提醒",
            options = remindOptions.map { remindLabel(it) },
            selectedIndex = remindOptions.indexOf(remindDaysBefore).coerceAtLeast(0),
            onDismiss = { sheet = null },
            onPick = { index ->
                remindDaysBefore = remindOptions[index]
                sheet = null
            },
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
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("放弃修改？") },
            text = { Text("尚未保存的修改将丢失。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        onBack()
                    },
                ) { Text("放弃") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("继续编辑") }
            },
        )
    }
}

private val remindOptions = listOf(0, 1, 3, 7)

private fun remindLabel(days: Int): String = if (days == 0) "当天" else "提前${days}天"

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

/** 编辑行：标签 + 值 + ›（原版编辑页行排法），整行点开选择底页。 */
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
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
    CalendarBottomSheet(title = "选择日期", onDismiss = onDismiss) {
        DatePicker(state = pickerState, showModeToggle = true)
        SheetActionRow(
            onCancel = onDismiss,
            onConfirm = {
                pickerState.selectedDateMillis?.let { millis ->
                    onPick(
                        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate(),
                    )
                }
                onDismiss()
            },
        )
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
    CalendarBottomSheet(title = "提醒时刻", onDismiss = onDismiss) {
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

/** 联系人导入结果：实际落库的条目（待排闹钟）与跳过数（重复/日期无法识别）。 */
private data class ContactImportResult(
    val imported: List<SpecialDay>,
    val skipped: Int,
)

/**
 * 查联系人事件里的生日并导入为生日条目（IO 线程调用）。
 * 无权限时查询会抛 SecurityException、无联系人数据时游标为空，
 * 都收敛为返回 null 或空结果，不崩；姓名为空、日期无法识别、
 * 与已有生日（或本批已导入）同名同月日的计入跳过。
 */
private fun importBirthdaysFromContacts(
    context: Context,
    repository: SpecialDayRepository,
): ContactImportResult? {
    val projection = arrayOf(
        ContactsContract.Data.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Event.START_DATE,
    )
    val selection = "${ContactsContract.Data.MIMETYPE} = ? AND " +
        "${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
    val selectionArgs = arrayOf(
        ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
        ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString(),
    )
    val rows = runCatching {
        val found = mutableListOf<Pair<String, String?>>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null,
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(
                ContactsContract.Data.DISPLAY_NAME,
            )
            val dateIndex = cursor.getColumnIndex(
                ContactsContract.CommonDataKinds.Event.START_DATE,
            )
            while (cursor.moveToNext()) {
                val name = if (nameIndex >= 0) {
                    cursor.getString(nameIndex).orEmpty()
                } else {
                    ""
                }
                val rawDate = if (dateIndex >= 0) {
                    cursor.getString(dateIndex)
                } else {
                    null
                }
                found += name to rawDate
            }
        }
        found
    }.getOrNull() ?: return null
    val existingKeys = repository.load()
        .filter { it.kind == SpecialKind.BIRTHDAY }
        .map { SpecialDays.contactBirthdayKey(it.name, it.month, it.day) }
        .toMutableSet()
    val defaults = SettingsStore.state.value
    val imported = mutableListOf<SpecialDay>()
    var skipped = 0
    for ((rawName, rawDate) in rows) {
        val name = rawName.trim()
        val birthday = SpecialDays.parseContactBirthday(rawDate)
        if (name.isEmpty() || birthday == null) {
            skipped++
            continue
        }
        val key = SpecialDays.contactBirthdayKey(name, birthday.month, birthday.day)
        if (!existingKeys.add(key)) {
            skipped++
            continue
        }
        // 农历月日由公历锚点换算存下（与新建生日一致）；无年份的
        // 2 月 29 日借闰年锚点换算，发生推算时平年钳到 28 日。
        val anchor = LocalDate.of(
            birthday.year ?: 2024,
            birthday.month,
            birthday.day,
        )
        val anchorLunar = LunarCalendar.from(anchor)
        imported += repository.upsert(
            SpecialDay(
                id = 0L,
                kind = SpecialKind.BIRTHDAY,
                name = name,
                basis = SpecialBasis.SOLAR,
                year = birthday.year,
                month = birthday.month,
                day = birthday.day,
                lunarMonth = anchorLunar.month,
                lunarDay = anchorLunar.day,
                lunarLeap = anchorLunar.isLeapMonth,
                lunarYear = if (birthday.year != null) anchorLunar.year else null,
                remindDaysBefore = defaults.specialRemindDaysBefore,
                remindMinuteOfDay = defaults.specialRemindMinuteOfDay,
                note = "",
            ),
        )
    }
    return ContactImportResult(imported, skipped)
}
