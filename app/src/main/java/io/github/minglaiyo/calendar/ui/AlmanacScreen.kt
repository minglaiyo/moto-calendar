package io.github.minglaiyo.calendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.Festival
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.CalendarColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 黄历页 / 节日页（阶段 4）：宜忌、彭祖百忌、冲煞、干支自算；
 * 节日页列全年传统节日/节气/现代节日与法定假期安排，点条目回首页选中该日。
 */
@Composable
fun AlmanacScreen(
    initialDate: LocalDate,
    onBack: () -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    BackHandler { onBack() }
    var tab by rememberSaveable { mutableStateOf("almanac") }
    var dateEpoch by rememberSaveable { mutableStateOf(initialDate.toEpochDay()) }
    val date = LocalDate.ofEpochDay(dateEpoch)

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
                    "黄历 · 节日",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                TabChip("黄历", tab == "almanac") { tab = "almanac" }
                Spacer(Modifier.width(8.dp))
                TabChip("节日", tab == "festivals") { tab = "festivals" }
            }
            if (tab == "almanac") {
                AlmanacPage(
                    date = date,
                    onShiftDay = { dateEpoch = date.plusDays(it).toEpochDay() },
                    onToday = { dateEpoch = LocalDate.now().toEpochDay() },
                )
            } else {
                FestivalPage(
                    year = date.year,
                    onShiftYear = { dateEpoch = date.plusYears(it).toEpochDay() },
                    onPickDate = onPickDate,
                )
            }
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(
                if (selected) {
                    if (dark) CalendarColors.selectedFillDark else CalendarColors.selectedFill
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun AlmanacPage(
    date: LocalDate,
    onShiftDay: (Long) -> Unit,
    onToday: () -> Unit,
) {
    val day = remember(date) { Almanac.of(date) }
    val lunarLabel = remember(date) { LunarCalendar.fullLabel(date) }
    val mark = remember(date) { Holidays.mark(date) }
    val festivals = remember(date) { Holidays.festivalsOn(date) }
    val festivalColor = if (isSystemInDarkTheme()) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }
    val yiColor = if (isSystemInDarkTheme()) Color(0xFFB7DC7E) else Color(0xFF4E7A1F)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onShiftDay(-1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "前一天",
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${date.year}年${date.monthValue}月${date.dayOfMonth}日",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    lunarLabel,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onShiftDay(1) }) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "后一天",
                )
            }
            TextButton(onClick = onToday) { Text("今天") }
        }

        AlmanacCard {
            Text(
                "${day.yearPillar}年 · ${day.monthPillar}月 · ${day.dayPillar}日",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                listOf(
                    "生肖${day.zodiac}",
                    "纳音${day.nayin}",
                    "${day.jianchu}日",
                    "${day.huanghei}${if (day.isHuangdao) "黄道" else "黑道"}",
                    day.solarTerm?.let { "节气$it" },
                    day.nextSolarTerm?.let { (name, termDate) ->
                        val days = ChronoUnit.DAYS.between(date, termDate)
                        "距$name $days 天"
                    },
                ).filterNotNull().joinToString(" · "),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (mark != null || festivals.isNotEmpty()) {
                Text(
                    listOfNotNull(
                        mark?.let { "${it.name}假期 · ${if (it.isRest) "休" else "调休上班"}" },
                        festivals.joinToString("、") { it.name }.ifBlank { null },
                    ).joinToString(" · "),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = festivalColor,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        AlmanacCard {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "宜",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = yiColor,
                    modifier = Modifier.width(36.dp),
                )
                Text(
                    day.yi.joinToString("  "),
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.padding(top = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    "忌",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = festivalColor,
                    modifier = Modifier.width(36.dp),
                )
                Text(
                    day.ji.joinToString("  "),
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        AlmanacCard {
            InfoRow("彭祖百忌", day.pengzu.joinToString("；"))
            InfoRow("冲煞", "${day.chong} · ${day.sha}")
            InfoRow("喜神方位", day.xishen)
        }

        Text(
            "宜忌按建除十二神传统口径推算，各家通书说法不一，仅作民俗参考。",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun AlmanacCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            value,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FestivalPage(
    year: Int,
    onShiftYear: (Long) -> Unit,
    onPickDate: (LocalDate) -> Unit,
) {
    val festivals = remember(year) { Holidays.festivalsOfYear(year) }
    val arrangements = remember(year) { Holidays.arrangements(year) }
    val today = LocalDate.now()
    val festivalColor = if (isSystemInDarkTheme()) {
        CalendarColors.festivalDark
    } else {
        CalendarColors.festival
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onShiftYear(-1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "上一年",
                    )
                }
                Text(
                    "${year}年",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = { onShiftYear(1) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "下一年",
                    )
                }
            }
        }
        if (arrangements.isNotEmpty()) {
            item {
                AlmanacCard {
                    Text(
                        "法定假期安排",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    for (arrangement in arrangements) {
                        Text(
                            "${arrangement.name} ${arrangement.start.monthValue}月" +
                                "${arrangement.start.dayOfMonth}日–" +
                                "${arrangement.end.monthValue}月${arrangement.end.dayOfMonth}日" +
                                "（${arrangement.days}天）" +
                                if (arrangement.workDays.isEmpty()) {
                                    ""
                                } else {
                                    " · 调休上班 " + arrangement.workDays.joinToString("、") {
                                        "${it.monthValue}月${it.dayOfMonth}日"
                                    }
                                },
                            fontSize = 15.sp,
                            lineHeight = 24.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
        items(festivals, key = { "${it.date}-${it.name}" }) { festival ->
            FestivalCard(festival, today, festivalColor) { onPickDate(festival.date) }
        }
    }
}

@Composable
private fun FestivalCard(
    festival: Festival,
    today: LocalDate,
    festivalColor: Color,
    onClick: () -> Unit,
) {
    val days = ChronoUnit.DAYS.between(today, festival.date)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    festival.name,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when {
                        days == 0L -> "就是今天"
                        days > 0 -> "还有 $days 天"
                        else -> "已过 ${-days} 天"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = festivalColor,
                )
            }
            Text(
                "${festival.date.monthValue}月${festival.date.dayOfMonth}日 · ${festival.kind}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (festival.description.isNotBlank()) {
                Text(
                    festival.description,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
