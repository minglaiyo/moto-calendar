package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.lunar.LunarDate
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import io.github.minglaiyo.calendar.ui.theme.LocalIsDark
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 月格/周表头农历小字缓存（按公历日期）。
 * LunarCalendar.from() 每次构造 ICU ChineseCalendar，月 pager 常驻
 * 3 页 × 42 格、同一天补位/正位重复出现，无缓存时滑月一帧要算几十次。
 * 这里只缓存换算结果（不改 LunarCalendar 本身），LRU 上限约 18 个月格，
 * 滑出再滑回直接命中。除夕判定复用次日的缓存，不再单独换算一次。
 * 只在主线程组合期调用，synchronized 只是防将来误用。
 */
private val lunarCache = object : LinkedHashMap<LocalDate, LunarDate>(256, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<LocalDate, LunarDate>?,
    ): Boolean = size > 768
}

internal fun cachedLunar(date: LocalDate): LunarDate = synchronized(lunarCache) {
    lunarCache.getOrPut(date) { LunarCalendar.from(date) }
}

/** 除夕判定走缓存：明天是正月初一则今天是除夕（与 LunarCalendar.isEve 同义）。 */
internal fun cachedLunarEve(date: LocalDate): Boolean {
    val tomorrow = cachedLunar(date.plusDays(1))
    return tomorrow.month == 1 && tomorrow.day == 1 && !tomorrow.isLeapMonth
}

private const val DAY_MILLIS = 86_400_000L

/**
 * 全天归类，返回名义日期；定时事件返回 null。
 * 订阅日历的节日常是 allDay=false、UTC 午夜起止的整 24 小时事件，
 * 本地看是 08:00 到次日 08:00，旧逻辑按跨天展开成 0–8 / 8–24 两根通栏柱。
 * 这类（及本地午夜起止的整天倍数）一律归全天，名义日按对齐时区算。
 */
internal fun allDayNominalDates(
    event: CalendarEvent,
    zone: ZoneId = ZoneId.systemDefault(),
): List<LocalDate>? {
    if (event.allDay) return event.dates(zone)
    val duration = event.endMillis - event.beginMillis
    if (duration <= 0L) return null
    val beginUtc = Instant.ofEpochMilli(event.beginMillis).atZone(ZoneOffset.UTC)
    val endUtc = Instant.ofEpochMilli(event.endMillis).atZone(ZoneOffset.UTC)
    if (duration % DAY_MILLIS == 0L && beginUtc.toLocalTime() == LocalTime.MIDNIGHT) {
        val days = (duration / DAY_MILLIS).toInt().coerceIn(1, 62)
        return (0 until days).map { beginUtc.toLocalDate().plusDays(it.toLong()) }
    }
    val beginLocal = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
    val endLocal = Instant.ofEpochMilli(event.endMillis).atZone(zone)
    if (beginLocal.toLocalTime() == LocalTime.MIDNIGHT &&
        endLocal.toLocalTime() == LocalTime.MIDNIGHT &&
        endLocal.toLocalDate().isAfter(beginLocal.toLocalDate())
    ) {
        val days = java.time.temporal.ChronoUnit.DAYS
            .between(beginLocal.toLocalDate(), endLocal.toLocalDate())
            .toInt().coerceIn(1, 62)
        return (0 until days).map { beginLocal.toLocalDate().plusDays(it.toLong()) }
    }
    return null
}

/**
 * 年视图：2 列迷你月卡纵向滚动（3 列时每格太窄，大字体下两位数日期
 * 会被挤到换行竖排）；左右滑/箭头切年，点月份标题进月视图，
 * 点某天选中并进月视图。补位日留空，今天动态主色圆，选中日描边框。
 * 所有日期/星期文字单行不换行，杜绝挤压竖排。
 */
@Composable
fun YearView(
    selectedDate: LocalDate,
    today: LocalDate,
    yearEventDates: Set<LocalDate>,
    firstDayOfWeek: DayOfWeek,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
    onShiftYear: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val year = selectedDate.year
    Column(modifier = modifier.fillMaxWidth()) {
        // 原版整页左右滑切年；滑动区放导航行，年网格保留竖滚，箭头作入口保留。
        var dragX by remember { mutableStateOf(0f) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragEnd = {
                            if (dragX < -80f) onShiftYear(1)
                            if (dragX > 80f) onShiftYear(-1)
                        },
                        onHorizontalDrag = { _, amount -> dragX += amount },
                    )
                }
                .padding(start = 20.dp, end = 8.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 年份已在顶栏大标题显示，这里只留今年标记与切年箭头，不重复。
            if (year == today.year) {
                Text(
                    text = "今年",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onShiftYear(-1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一年",
                )
            }
            IconButton(onClick = { onShiftYear(1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一年",
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(CalendarDates.yearMonths(year), key = { it.toString() }) { month ->
                // 参数收窄到本月：选中日变化时只有新旧两个迷你月重组，
                // 其余 10 个整块跳过（事件日只传本月的日号集合）。
                val eventDays = remember(yearEventDates, month) {
                    yearEventDates
                        .filter { YearMonth.from(it) == month }
                        .mapTo(mutableSetOf()) { it.dayOfMonth }
                }
                MiniMonth(
                    month = month,
                    todayDay = if (month == YearMonth.from(today)) today.dayOfMonth else -1,
                    selectedDay = if (month == YearMonth.from(selectedDate)) {
                        selectedDate.dayOfMonth
                    } else {
                        -1
                    },
                    eventDays = eventDays,
                    firstDayOfWeek = firstDayOfWeek,
                    onSelectDay = onSelectDay,
                    onOpenMonth = onOpenMonth,
                )
            }
        }
    }
}

@Composable
private fun MiniMonth(
    month: YearMonth,
    todayDay: Int,
    selectedDay: Int,
    eventDays: Set<Int>,
    firstDayOfWeek: DayOfWeek,
    onSelectDay: (LocalDate) -> Unit,
    onOpenMonth: (YearMonth) -> Unit,
) {
    val grid = remember(month, firstDayOfWeek) {
        CalendarDates.monthGrid(month, firstDayOfWeek)
    }
    val dark = LocalIsDark.current
    val festivalColor = if (dark) CalendarColors.festivalDark else CalendarColors.festival
    val isCurrentMonth = todayDay > 0
    val isSelectedMonth = selectedDay > 0
    val sectionShape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(sectionShape)
            .background(
                if (isSelectedMonth) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                sectionShape,
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        // 月份标题整行可点进月视图；本月标题走动态主色（不再借节日红）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { onOpenMonth(month) }
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${month.monthValue}月",
                fontSize = 16.sp,
                maxLines = 1,
                softWrap = false,
                fontWeight = FontWeight.Bold,
                color = if (isCurrentMonth) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (isCurrentMonth) {
                Text(
                    text = "本月",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(start = 5.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            for (dayOfWeek in CalendarDates.weekdayHeader(firstDayOfWeek)) {
                Text(
                    text = CalendarDates.weekdayName(dayOfWeek),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = if (dayOfWeek.value >= 6) {
                        festivalColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        for (row in 0 until 6) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val date = grid[row * 7 + col]
                    val inMonth = YearMonth.from(date) == month
                    if (!inMonth) {
                        // 原版迷你月补位留空，不画上下月日期，避免同日多处出现。
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp),
                        )
                        continue
                    }
                    val isToday = date.dayOfMonth == todayDay
                    val isSelected = date.dayOfMonth == selectedDay
                    val shape = RoundedCornerShape(8.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(shape)
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        1.dp,
                                        if (dark) {
                                            CalendarColors.selectedBorderDark
                                        } else {
                                            CalendarColors.selectedBorder
                                        },
                                        shape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable(role = Role.Button) { onSelectDay(date) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .then(
                                    if (isToday) {
                                        Modifier.background(
                                            MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 13.sp,
                                lineHeight = 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = if (isToday) {
                                    FontWeight.ExtraBold
                                } else {
                                    FontWeight.Normal
                                },
                                color = if (isToday) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(
                                    if (date.dayOfMonth in eventDays) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}
