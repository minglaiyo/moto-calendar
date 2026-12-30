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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.DateCalc
import io.github.minglaiyo.calendar.domain.DateCalc.Unit as CalcUnit
import io.github.minglaiyo.calendar.domain.Festival
import io.github.minglaiyo.calendar.domain.HolidayMark
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * 日期推算页：对标国产日历「日期推算」工具的两件套，全部本地计算（[DateCalc]）。
 * - 日期间隔：两个日期相差天数、周数、含首尾总天数与工作日/休息日；
 * - 日期加减：某天往后/往前推 N 天/周/月/年得目标日，给出星期、农历、
 *   节日/节气与休/班标记，并可回首页查看这一天的日程。
 * 风格与黄历页一致：顶栏返回 + 卡片（圆角 28）+ 底页选日期。
 */
@Composable
fun DateCalcScreen(
    initialDate: LocalDate,
    onBack: () -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    val today = LocalDate.now()
    // 日期间隔的起止日
    var startEpoch by rememberSaveable { mutableStateOf(initialDate.toEpochDay()) }
    var endEpoch by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    // 日期加减：基准日、方向（true=往后推）、数目、单位
    var baseEpoch by rememberSaveable { mutableStateOf(initialDate.toEpochDay()) }
    var forward by rememberSaveable { mutableStateOf(true) }
    var amountText by rememberSaveable { mutableStateOf("7") }
    var unitName by rememberSaveable { mutableStateOf(CalcUnit.DAY.name) }
    // 正在选日期的槽位：start / end / base，空串为无。
    var picking by rememberSaveable { mutableStateOf("") }

    val start = LocalDate.ofEpochDay(startEpoch)
    val end = LocalDate.ofEpochDay(endEpoch)
    val diff = remember(start, end) { DateCalc.diff(start, end) }

    val base = LocalDate.ofEpochDay(baseEpoch)
    val unit = CalcUnit.valueOf(unitName)
    val amount = amountText.toLongOrNull() ?: 0L
    val target = remember(base, amount, unit, forward) {
        runCatching { DateCalc.shift(base, if (forward) amount else -amount, unit) }
            .getOrNull()
            ?.takeIf { it.year in 1..9999 }
    }

    Scaffold(
        modifier = predictiveBackModifier(onBack = onBack),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 顶栏：返回 + 标题左对齐（同黄历页）。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text(
                    "日期推算",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── 日期间隔 ──
                CalcCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "日期间隔",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (startEpoch != endEpoch) {
                            PillAction("交换") {
                                val swap = startEpoch
                                startEpoch = endEpoch
                                endEpoch = swap
                            }
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                    DatePickRow(label = "起始日期", date = start) { picking = "start" }
                    DatePickRow(label = "结束日期", date = end) { picking = "end" }
                    Spacer(Modifier.size(8.dp))
                    ResultBlock {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                diff.absDays.toString(),
                                fontSize = 38.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "天",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        Text(
                            if (diff.days < 0) "结束日期早于起始日期，按相差天数展示" else
                                if (diff.days == 0L) "两个日期是同一天" else "结束日期晚于起始日期",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "约 ${weeksLabel(diff.weeks, diff.extraDays)} · 含首尾共 ${diff.inclusiveDays} 天",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "工作日 ${diff.workdays} 天 · 休息日 ${diff.restDays} 天",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "工作日按内置/导入的法定节假日与调休判定，其余年份按周一至周五估算。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // ── 日期加减 ──
                CalcCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "日期加减",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (base != today) {
                            PillAction("基准设为今天") { baseEpoch = today.toEpochDay() }
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                    DatePickRow(label = "基准日期", date = base) { picking = "base" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(4.dp),
                    ) {
                        SegmentPill("往后推", forward, Modifier.weight(1f)) { forward = true }
                        SegmentPill("往前推", !forward, Modifier.weight(1f)) { forward = false }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StepButton("−") {
                            val next = ((amountText.toLongOrNull() ?: 0L) - 1).coerceAtLeast(0L)
                            amountText = next.toString()
                        }
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { input ->
                                amountText = input.filter { it.isDigit() }.take(5)
                            },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(
                                textAlign = TextAlign.Center,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        StepButton("+") {
                            val next = ((amountText.toLongOrNull() ?: 0L) + 1).coerceAtMost(99999L)
                            amountText = next.toString()
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(4.dp),
                    ) {
                        CalcUnit.entries.forEach { option ->
                            SegmentPill(option.label, unit == option, Modifier.weight(1f)) {
                                unitName = option.name
                            }
                        }
                    }
                    Spacer(Modifier.size(12.dp))
                    val day = target
                    if (day == null) {
                        ResultBlock {
                            Text(
                                "日期超出可计算范围，请减小数目",
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        val festival: Festival? = remember(day) {
                            Holidays.festivalsOfYear(day.year).firstOrNull { it.date == day }
                        }
                        val mark: HolidayMark? = remember(day) { Holidays.mark(day) }
                        val fromToday = remember(day) { ChronoUnit.DAYS.between(today, day) }
                        ResultBlock {
                            Text(
                                fullDateLabel(day),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "星期${CalendarDates.weekdayName(day.dayOfWeek)} · " +
                                    LunarCalendar.fullLabel(day),
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (mark != null || festival != null) {
                                Row(
                                    modifier = Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (mark != null) {
                                        Pill(
                                            text = (if (mark.isRest) "休 · " else "班 · ") + mark.name,
                                            container = MaterialTheme.colorScheme.secondaryContainer,
                                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                    if (festival != null) {
                                        Pill(
                                            text = festival.name,
                                            container = MaterialTheme.colorScheme.primaryContainer,
                                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                            Text(
                                when {
                                    fromToday == 0L -> "就是今天"
                                    fromToday > 0 -> "距今天还有 $fromToday 天"
                                    else -> "距今天已过 ${-fromToday} 天"
                                },
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        TextButton(onClick = { onPickDate(day) }) {
                            Text("在日历中查看这天")
                        }
                    }
                }
            }
        }
    }

    // 选日期底页（按槽位复用同一个 DatePicker）。
    when (picking) {
        "start" -> DatePickSheet(
            initial = start,
            onDismiss = { picking = "" },
        ) { date -> startEpoch = date.toEpochDay() }
        "end" -> DatePickSheet(
            initial = end,
            onDismiss = { picking = "" },
        ) { date -> endEpoch = date.toEpochDay() }
        "base" -> DatePickSheet(
            initial = base,
            onDismiss = { picking = "" },
        ) { date -> baseEpoch = date.toEpochDay() }
    }
}

/** 「0 周 3 天」-> 「3 天」；整除周时不带 0 天。 */
private fun weeksLabel(weeks: Long, extraDays: Long): String = when {
    weeks == 0L -> "$extraDays 天"
    extraDays == 0L -> "$weeks 周"
    else -> "$weeks 周 $extraDays 天"
}

private fun fullDateLabel(date: LocalDate): String =
    "${date.year}年${date.monthValue}月${date.dayOfMonth}日"

@Composable
private fun CalcCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun DatePickRow(label: String, date: LocalDate, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                fullDateLabel(date),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "星期${CalendarDates.weekdayName(date.dayOfWeek)} · " +
                    LunarCalendar.fullLabel(date),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ResultBlock(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        content()
    }
}

@Composable
private fun PillAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun SegmentPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun Pill(text: String, container: Color, content: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickSheet(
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
                    onPick(
                        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate(),
                    )
                }
                onDismiss()
            },
        )
    }
}
