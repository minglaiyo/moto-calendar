package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.DateCalc
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 首页选中日摘要条：点摘要行进黄历·节日（再点已选中日期格也可进）。
 * 生日·纪念·倒计时并入统一新建页，日期推算在顶栏菜单。
 * 长按日期格另有该日操作底页。
 */
@Composable
private fun SelectedDaySummary(
    selectedDate: LocalDate,
    today: LocalDate,
    showAlmanac: Boolean,
    onAlmanacClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val days = remember(selectedDate, today) { ChronoUnit.DAYS.between(today, selectedDate) }
    val label = remember(days) { DateCalc.relativeDayLabel(days) }
    val lunar = remember(selectedDate) { LunarCalendar.fullLabel(selectedDate) }
    Column(modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .then(
                        if (showAlmanac) {
                            Modifier.clickable(role = Role.Button, onClick = onAlmanacClick)
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 周" +
                        CalendarDates.weekdayName(selectedDate.dayOfWeek),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    lunar,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(
                        if (days == 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (days == 0L) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }
        }
    }
}

private data class AgendaDay(
    val date: LocalDate,
    val events: List<CalendarEvent>,
    val specials: List<SpecialOccurrence>,
    val mark: io.github.minglaiyo.calendar.domain.HolidayMark?,
    val festivals: List<io.github.minglaiyo.calendar.domain.Festival>,
)

/**
 * 议程列表：月视图下方只列选中这一天（rangeDays=0，无重复日期头）；
 * 议程视图传 rangeDays>0，从选中日起按日分组连续往后列并带日期头。
 */
@Composable
internal fun Agenda(
    selectedDate: LocalDate,
    eventsByDate: Map<LocalDate, List<CalendarEvent>>,
    specialsByDate: Map<LocalDate, List<SpecialOccurrence>>,
    permissionGranted: Boolean,
    showFestival: Boolean,
    onRequestPermission: () -> Unit,
    onEventClick: (CalendarEvent) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    summaryDate: LocalDate? = null,
    summaryToday: LocalDate = LocalDate.now(),
    showAlmanac: Boolean = true,
    onAlmanacClick: () -> Unit = {},
    onSpecialsClick: (Long?) -> Unit = {},
    rangeDays: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val days = remember(
        selectedDate,
        eventsByDate,
        specialsByDate,
        showFestival,
        rangeDays,
    ) {
        (0L..rangeDays).mapNotNull { offset ->
            val date = selectedDate.plusDays(offset)
            val events = eventsByDate[date].orEmpty()
            val specials = specialsByDate[date].orEmpty()
            val mark = if (showFestival) Holidays.mark(date) else null
            val festivals = if (showFestival) {
                Holidays.festivalsOn(date)
            } else {
                emptyList()
            }
            if (events.isNotEmpty() || specials.isNotEmpty() ||
                mark != null || festivals.isNotEmpty()
            ) {
                AgendaDay(date, events, specials, mark, festivals)
            } else {
                null
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (summaryDate != null) {
            item(key = "summary") {
                SelectedDaySummary(
                    selectedDate = summaryDate,
                    today = summaryToday,
                    showAlmanac = showAlmanac,
                    onAlmanacClick = onAlmanacClick,
                )
            }
        }
        if (!permissionGranted) {
            item(key = "permission") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "未授权读取日历",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "授权后月格圆点与下方卡片会显示系统日历里的事件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Button(
                            onClick = onRequestPermission,
                            shape = RoundedCornerShape(percent = 50),
                        ) { Text("授权") }
                    }
                }
            }
        }
        for (day in days) {
            if (rangeDays > 0) {
                item(key = "header-${day.date}") {
                    val today = LocalDate.now()
                    val suffix = " · " + DateCalc.relativeDayLabel(
                        ChronoUnit.DAYS.between(today, day.date),
                    )
                    Text(
                        "${day.date.monthValue}月${day.date.dayOfMonth}日 " +
                            "周" + CalendarDates.weekdayName(day.date.dayOfWeek) + suffix,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (day.mark != null || day.festivals.isNotEmpty()) {
                item(key = "festival-${day.date}") {
                    FestivalAgendaCard(day, onClick = onAlmanacClick)
                }
            }
            items(
                day.specials,
                key = { "special-${day.date}-${it.day.id}-${it.lunar}" },
            ) { occurrence ->
                SpecialOccurrenceCard(occurrence, onClick = { onSpecialsClick(occurrence.day.id) })
            }
            items(
                day.events,
                key = { "event-${day.date}-${it.eventId}-${it.beginMillis}" },
            ) { event ->
                EventCard(event, onEventClick = onEventClick)
            }
        }
    }
}

@Composable
private fun FestivalAgendaCard(day: AgendaDay, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
            Text(
                listOfNotNull(
                    day.mark?.let { "${it.name}假期 · ${if (it.isRest) "休" else "调休上班"}" },
                    day.festivals.joinToString("、") { it.name }.ifBlank { null },
                ).joinToString(" · "),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val description = day.festivals.firstOrNull {
                it.description.isNotBlank()
            }?.description
            if (description != null) {
                Text(
                    description,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun SpecialOccurrenceCard(occurrence: SpecialOccurrence, onClick: () -> Unit) {
    val day = occurrence.day
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    day.name,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    specialCountdownLabel(day, LocalDate.now()),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFB8C00),
                )
            }
            val years = SpecialDays.yearsLabel(occurrence)
            Text(
                listOf(
                    SpecialDays.kindLabel(day.kind),
                    if (occurrence.lunar) "农历" else "公历",
                    years,
                    specialDateLabel(day),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}


@Composable
internal fun EventCard(event: CalendarEvent, onEventClick: (CalendarEvent) -> Unit) {
    // 回调直接传稳定 lambda：列表项不因每帧新建的 { onEventClick(event) } 重组。
    Card(
        onClick = { onEventClick(event) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                event.title,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                eventTimeLabel(event),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (!event.location.isNullOrBlank()) {
                Text(
                    event.location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val dateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")

private fun eventTimeLabel(event: CalendarEvent): String {
    val zone = ZoneId.systemDefault()
    val begin = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
    val end = Instant.ofEpochMilli(event.endMillis).atZone(zone)
    return if (event.allDay) {
        "${begin.year}年${begin.monthValue}月${begin.dayOfMonth}日 全天"
    } else {
        "${begin.format(dateTimeFormatter)} - ${end.format(dateTimeFormatter)}"
    }
}
