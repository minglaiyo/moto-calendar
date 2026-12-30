package io.github.minglaiyo.calendar.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.minglaiyo.calendar.domain.SpecialBasis
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import io.github.minglaiyo.calendar.ui.theme.DesignTokens
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 顶部大数字头：最近一条的名称 + 大号剩余天数 + 日期（原版头部排法）。 */
@Composable
internal fun NearestHeader(day: SpecialDay, next: SpecialOccurrence?, today: LocalDate) {
    val left = when {
        day.isOneShot -> SpecialDays.oneShotTarget(day)
            ?.let { ChronoUnit.DAYS.between(today, it) }
        next != null -> ChronoUnit.DAYS.between(today, next.date)
        else -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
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
internal fun SheetOptionRow(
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
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun kindIcon(kind: SpecialKind): ImageVector = when (kind) {
    SpecialKind.BIRTHDAY -> Icons.Filled.Person
    SpecialKind.ANNIVERSARY -> Icons.Filled.Favorite
    SpecialKind.COUNTDOWN -> Icons.Filled.DateRange
    SpecialKind.REMINDER -> Icons.Filled.Notifications
}

@Composable
internal fun SpecialTopBar(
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
internal fun SpecialDayCard(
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
            .clip(RoundedCornerShape(DesignTokens.RadiusCard))
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(DesignTokens.RadiusCard),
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
