package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.reminder.SpecialDayReminder
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.widget.WidgetUpdater
import java.time.LocalDate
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
