package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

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
                    // 边到边下窗口不自动缩高：表单区吃掉输入法高度，键盘弹起时输入框不被遮挡。
                    .imePadding()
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
            shape = RoundedCornerShape(DesignTokens.RadiusCard),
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
            shape = RoundedCornerShape(DesignTokens.RadiusCard),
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
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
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
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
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
