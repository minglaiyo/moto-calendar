package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalCalendarCellHeight
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun TopBar(
    selectedDate: LocalDate,
    visibleMonth: YearMonth,
    today: LocalDate,
    viewMode: CalendarViewMode,
    onToday: () -> Unit,
    onNavigate: (String) -> Unit,
    onSetViewMode: (CalendarViewMode) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // 顶栏只保留原有部分：大标题 + 「今」字圆形按钮 + ⋮，无后加的常驻切换行。
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 标题只显示年月，不可点：年/月/议程切换只走 ⋮ 菜单一个入口。
        // 标题与「回今天」/「⋮」同一行，省掉原版单独一行的顶栏空间。
        Text(
            text = if (viewMode == CalendarViewMode.YEAR) {
                "${selectedDate.year}年"
            } else {
                "${visibleMonth.year}年${visibleMonth.monthValue}月"
            },
            fontSize = DesignTokens.TitleMaxSp.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            // 标题占满剩余宽度，字号随可用宽度自适应（22–28sp）：窄屏/大字体下完整显示年月，不截成 202…。
            autoSize = TextAutoSize.StepBased(
                minFontSize = DesignTokens.TitleMinSp.sp,
                maxFontSize = DesignTokens.TitleMaxSp.sp,
                stepSize = 2.sp,
            ),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        )
        // 回今天只保留首页月视图一个：「今」字 MD3 tonal 圆形 logo，
        // 年/议程视图与黄历页都不放；已在今天则不显示。
        if (viewMode == CalendarViewMode.MONTH &&
            (selectedDate != today || visibleMonth != YearMonth.from(today))
        ) {
            Spacer(Modifier.width(8.dp))
            TodayLogoButton(onClick = onToday)
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(20.dp),
            ) {
                if (viewMode != CalendarViewMode.MONTH) {
                    DropdownMenuItem(
                        text = { Text("月视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.MONTH)
                        },
                    )
                }
                if (viewMode != CalendarViewMode.YEAR) {
                    DropdownMenuItem(
                        text = { Text("年视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.YEAR)
                        },
                    )
                }
                if (viewMode != CalendarViewMode.AGENDA) {
                    DropdownMenuItem(
                        text = { Text("议程视图") },
                        onClick = {
                            menuOpen = false
                            onSetViewMode(CalendarViewMode.AGENDA)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("搜索") },
                    onClick = { menuOpen = false; onNavigate("search") },
                )
                DropdownMenuItem(
                    text = { Text("日期推算") },
                    onClick = { menuOpen = false; onNavigate("dateCalc") },
                )
                DropdownMenuItem(
                    text = { Text("设置") },
                    onClick = {
                        menuOpen = false
                        onNavigate("settings")
                    },
                )
            }
        }
    }
    }
}

@Composable
internal fun WeekdayHeader(firstDayOfWeek: java.time.DayOfWeek, showWeekNumber: Boolean) {
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        if (showWeekNumber) {
            Spacer(Modifier.width(28.dp))
        }
        for (dayOfWeek in CalendarDates.weekdayHeader(firstDayOfWeek)) {
            val weekend = dayOfWeek.value >= 6
            Text(
                text = CalendarDates.weekdayName(dayOfWeek),
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (weekend) {
                    festivalColor
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
internal fun MonthGrid(
    month: YearMonth,
    selectedDay: Int,
    today: LocalDate,
    eventDates: Set<LocalDate>,
    specialDates: Set<LocalDate>,
    firstDayOfWeek: java.time.DayOfWeek,
    showWeekNumber: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    showAlmanac: Boolean,
    onAlmanacClick: () -> Unit,
    onLongPress: (LocalDate) -> Unit,
) {
    // 参数收窄：非选中月的 selectedDay 恒为 -1，点选日期时相邻月页整页跳过重组。
    val grid = remember(month, firstDayOfWeek) {
        CalendarDates.monthGrid(month, firstDayOfWeek)
    }
    val festivalColor = if (LocalIsDark.current) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    Column(modifier = Modifier.padding(start = 8.dp, end = 16.dp)) {
        for (row in 0 until 6) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showWeekNumber) {
                    val rowStart = grid[row * 7]
                    val containsToday = (0 until 7).any { grid[row * 7 + it] == today }
                    Text(
                        text = "%02d".format(CalendarDates.weekNumber(rowStart)),
                        modifier = Modifier.width(28.dp),
                        fontSize = 12.sp,
                        color = if (containsToday) {
                            festivalColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                for (col in 0 until 7) {
                    val date = grid[row * 7 + col]
                    val inMonth = YearMonth.from(date) == month
                    DayCell(
                        date = date,
                        inMonth = inMonth,
                        isToday = date == today,
                        isSelected = inMonth && date.dayOfMonth == selectedDay,
                        hasEvents = date in eventDates,
                        hasSpecials = date in specialDates,
                        showLunar = showLunar,
                        showFestival = showFestival,
                        onSelect = onSelect,
                        showAlmanac = showAlmanac,
                        onAlmanacClick = onAlmanacClick,
                        onLongPress = onLongPress,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun WeekStrip(
    selectedDate: LocalDate,
    today: LocalDate,
    eventDates: Set<LocalDate>,
    specialDates: Set<LocalDate>,
    firstDayOfWeek: java.time.DayOfWeek,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    showAlmanac: Boolean,
    onAlmanacClick: () -> Unit,
    showWeekNumber: Boolean,
    onShiftWeek: (Long) -> Unit,
    onLongPress: (LocalDate) -> Unit,
) {
    // 原版周条是 weekpager 可左右滑切周，不只靠箭头。
    var dragX by remember { mutableStateOf(0f) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f },
                    onDragEnd = {
                        if (dragX < -80f) onShiftWeek(1)
                        if (dragX > 80f) onShiftWeek(-1)
                    },
                    onHorizontalDrag = { _, amount -> dragX += amount },
                )
            }
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 无左右箭头（占宽挤压日期列）：左右滑动切周；周数列宽与月视图对齐。
        if (showWeekNumber) {
            Spacer(Modifier.width(28.dp))
        }
        for (date in CalendarDates.weekOf(selectedDate, firstDayOfWeek)) {
            DayCell(
                date = date,
                inMonth = true,
                isToday = date == today,
                isSelected = date == selectedDate,
                hasEvents = date in eventDates,
                hasSpecials = date in specialDates,
                showLunar = showLunar,
                showFestival = showFestival,
                onSelect = onSelect,
                showAlmanac = showAlmanac,
                onAlmanacClick = onAlmanacClick,
                onLongPress = onLongPress,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    hasEvents: Boolean,
    hasSpecials: Boolean,
    showLunar: Boolean,
    showFestival: Boolean,
    onSelect: (LocalDate) -> Unit,
    showAlmanac: Boolean,
    onAlmanacClick: () -> Unit,
    onLongPress: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 参数全是稳定类型（含上层稳定 lambda）：选中日变化时只有新旧两格重组。
    // 农历走按日期缓存（补位/正位、滑出滑回都命中），开关全关时不换算。
    val lunarInfo = remember(date, showLunar, showFestival) {
        if (!showLunar && !showFestival) {
            null
        } else {
            cachedLunar(date) to cachedLunarEve(date)
        }
    }
    val lunar = lunarInfo?.first
    val eve = lunarInfo?.second ?: false
    val festival = showFestival && lunar != null && LunarCalendar.isFestival(lunar, eve)
    val mark = remember(date, showFestival) {
        if (showFestival) Holidays.mark(date) else null
    }
    val solarTerm = remember(date, showFestival) {
        if (showFestival) Almanac.solarTermOn(date) else null
    }
    val dark = LocalIsDark.current
    val festivalColor = if (dark) CalendarColors.festivalDark else CalendarColors.festival
    val cellHeight = LocalCalendarCellHeight.current
    val cellLabel = when {
        festival -> lunar?.let { LunarCalendar.cellLabel(it, eve, showFestival) } ?: ""
        solarTerm != null -> solarTerm
        // 节日开关关时 cellLabel 不回节日名，只显示月名/农历日。
        showLunar && lunar != null -> LunarCalendar.cellLabel(lunar, eve, showFestival)
        else -> ""
    }
    // TalkBack 读完整日期与状态，不只读一个数字。
    val dayDescription = buildString {
        append("${date.year}年${date.monthValue}月${date.dayOfMonth}日")
        append(" 周${CalendarDates.weekdayName(date.dayOfWeek)}")
        if (!inMonth) append("，非本月")
        if (isToday) append("，今天")
        if (isSelected) append("，已选中")
        if (cellLabel.isNotEmpty()) append("，$cellLabel")
        if (mark != null) append(if (mark.isRest) "，休" else "，班")
        if (hasEvents) append("，有日程")
        if (hasSpecials) append("，有生日纪念")
    }

    val cellShape = RoundedCornerShape(18.dp)
    Box(modifier = modifier) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(cellHeight)
            .alpha(if (inMonth) 1f else 0.35f)
            .padding(horizontal = 2.dp, vertical = 2.dp)
            // clip 必须在 clickable 之前：否则按压水波纹按整格矩形画，
            // 选中日圆角框外会留一圈方形底色（真机截图 29 日）。
            .clip(cellShape)
            .then(
                // 选中即今天只显示今天实心圆，不叠选中胶囊底（两个形状叠一起丑）。
                if (isSelected && !isToday) {
                    Modifier
                        .background(
                            color = if (dark) {
                                CalendarColors.selectedFillDark
                            } else {
                                CalendarColors.selectedFill
                            },
                            shape = cellShape,
                        )
                } else {
                    Modifier
                },
            )
            // 单击日期格选中；再点已选中格进黄历（黄历关时仍只是选中）。
            // 长按出该日操作底页：新建事件/生日纪念在表内，推算在顶栏菜单。
            .combinedClickable(
                role = Role.Button,
                onClick = {
                    if (isSelected && showAlmanac) onAlmanacClick() else onSelect(date)
                },
                onLongClick = { onLongPress(date) },
            )
            .semantics { contentDescription = dayDescription },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // MD3E：今天实心圆（primary/onPrimary），其余日期纯文字。
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = if (isToday) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Text(
            // 小字优先级：农历节日 > 节气 > 农历日；开关关掉的来源不显示。
            text = cellLabel,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            color = if (festival || solarTerm != null) {
                festivalColor
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        // 事件灰点 + 生日纪念橙点并排（原版月格标记思路）。
        Row(
            modifier = Modifier.padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasEvents) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            Color.Transparent
                        },
                    ),
            )
            if (hasSpecials) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFB8C00)),
                )
            }
        }
    }
    // 法定节假日角标：休（红）/ 班（灰），贴格子右上角。
    if (mark != null) {
        Text(
            text = if (mark.isRest) "休" else "班",
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (mark.isRest) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .alpha(if (inMonth) 1f else 0.35f)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (mark.isRest) {
                        festivalColor
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
                .padding(horizontal = 3.dp, vertical = 1.dp),
        )
    }
    }
}

/**
 * 回今天：「今」字 logo 按 MD3 原生设计——FilledTonalIconButton 标准圆形
 * tonal 样式（primaryContainer/onPrimaryContainer 动态取色、40dp 标准尺寸），
 * 不仿原版样式。无障碍描述「回今天」。
 */
@Composable
internal fun TodayLogoButton(onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = "回今天" },
    ) {
        Text(
            text = "今",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
