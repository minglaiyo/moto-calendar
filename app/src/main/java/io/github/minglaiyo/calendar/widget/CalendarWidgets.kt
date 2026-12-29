package io.github.minglaiyo.calendar.widget

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.MainActivity
import io.github.minglaiyo.calendar.R
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.CalendarDates
import io.github.minglaiyo.calendar.domain.Holidays
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialOccurrence
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.lunar.LunarCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class WidgetKind { MONTH, WEEK, AGENDA, COUNTDOWN }

/** 月历小部件（4x4）：整月网格 + 农历小字 + 事件点，今天圆角框。 */
class MonthWidgetProvider : BaseWidgetProvider(WidgetKind.MONTH)

/** 周历小部件（4x2）：本周七天 + 今日日程。 */
class WeekWidgetProvider : BaseWidgetProvider(WidgetKind.WEEK)

/** 议程小部件（4x2）：未来七天日程列表。 */
class AgendaWidgetProvider : BaseWidgetProvider(WidgetKind.AGENDA)

/** 倒数小部件（4x2）：最近的三条倒计时/生日/纪念日与剩余天数。 */
class CountdownWidgetProvider : BaseWidgetProvider(WidgetKind.COUNTDOWN)

abstract class BaseWidgetProvider(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // 查询 CalendarProvider 可能慢，放后台线程，goAsync 保活广播。
        val pending = goAsync()
        Thread {
            try {
                for (id in appWidgetIds) {
                    val views = WidgetRenderer.render(context, kind)
                    appWidgetManager.updateAppWidget(id, views)
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** 应用内数据/设置变化后主动刷新全部小部件（不等系统 30 分钟周期）。 */
object WidgetUpdater {
    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val providers = listOf(
            MonthWidgetProvider::class.java,
            WeekWidgetProvider::class.java,
            AgendaWidgetProvider::class.java,
            CountdownWidgetProvider::class.java,
        )
        for (provider in providers) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isEmpty()) continue
            val intent = Intent(context, provider).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}

object WidgetRenderer {

    fun render(context: Context, kind: WidgetKind): RemoteViews {
        val settings = SettingsStore.current(context)
        val today = LocalDate.now()
        val views = RemoteViews(context.packageName, R.layout.widget_root)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            kind.ordinal,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

        val repository = CalendarRepository(context)
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

        when (kind) {
            WidgetKind.MONTH -> renderMonth(context, views, settings, today, repository)
            WidgetKind.WEEK -> renderWeek(context, views, settings, today, repository)
            WidgetKind.AGENDA -> renderAgenda(context, views, settings, today, repository)
            WidgetKind.COUNTDOWN -> renderCountdown(context, views, today)
        }
        // 倒数小部件只读本地特殊日数据，不依赖日历权限。
        if (!hasPermission && kind != WidgetKind.COUNTDOWN) {
            views.addView(
                R.id.widget_container,
                line(context, "未授权日历，点开应用授权", secondary = true),
            )
        }
        return views
    }

    private fun renderMonth(
        context: Context,
        views: RemoteViews,
        settings: AppSettings,
        today: LocalDate,
        repository: CalendarRepository,
    ) {
        val month = YearMonth.from(today)
        views.setTextViewText(R.id.widget_title, "${month.year}年${month.monthValue}月")
        views.setTextViewText(R.id.widget_subtitle, subtitle(settings, today))
        val grid = CalendarDates.monthGrid(month, settings.firstDayOfWeek)
        val eventDates = repository.queryEvents(grid.first(), grid.last())
            .flatMap { it.dates() }
            .toSet()
        val specialDates = specialOccurrences(context, grid.first(), grid.last())
            .map { it.date }
            .toSet()

        views.addView(R.id.widget_container, weekdayRow(context, settings))
        for (row in 0 until 6) {
            val rowViews = RemoteViews(context.packageName, R.layout.widget_row)
            if (settings.showWeekNumber) {
                val weekCell = cell(context, "%02d".format(
                    CalendarDates.weekNumber(grid[row * 7]),
                ))
                weekCell.setTextColor(
                    R.id.widget_cell_text,
                    ContextCompat.getColor(context, R.color.widget_text_secondary),
                )
                weekCell.setTextViewTextSize(
                    R.id.widget_cell_text,
                    TypedValue.COMPLEX_UNIT_SP,
                    10f,
                )
                rowViews.addView(R.id.widget_row, weekCell)
            }
            for (col in 0 until 7) {
                val date = grid[row * 7 + col]
                val inMonth = YearMonth.from(date) == month
                val lunarLabel = cellLunarLabel(settings, date)
                val dot = if (date in eventDates || date in specialDates) "•" else ""
                val text = buildString {
                    append(date.dayOfMonth)
                    append(dot)
                    if (lunarLabel.isNotEmpty()) {
                        append('\n')
                        append(lunarLabel)
                    }
                }
                val cellViews = cell(context, text)
                if (!inMonth) {
                    cellViews.setTextColor(
                        R.id.widget_cell_text,
                        ContextCompat.getColor(context, R.color.widget_text_secondary),
                    )
                }
                if (date == today) {
                    cellViews.setInt(
                        R.id.widget_cell_text,
                        "setBackgroundResource",
                        R.drawable.widget_today_bg,
                    )
                }
                rowViews.addView(R.id.widget_row, cellViews)
            }
            views.addView(R.id.widget_container, rowViews)
        }
    }

    private fun renderWeek(
        context: Context,
        views: RemoteViews,
        settings: AppSettings,
        today: LocalDate,
        repository: CalendarRepository,
    ) {
        val week = CalendarDates.weekOf(today, settings.firstDayOfWeek)
        views.setTextViewText(
            R.id.widget_title,
            "${week.first().monthValue}月${week.first().dayOfMonth}日–" +
                "${week.last().monthValue}月${week.last().dayOfMonth}日",
        )
        views.setTextViewText(R.id.widget_subtitle, subtitle(settings, today))
        val events = repository.queryEvents(week.first(), week.last())
        val eventDates = events.flatMap { it.dates() }.toSet()

        val headerRow = RemoteViews(context.packageName, R.layout.widget_row)
        for (date in week) {
            val header = cell(context, CalendarDates.weekdayName(date.dayOfWeek))
            header.setTextColor(
                R.id.widget_cell_text,
                ContextCompat.getColor(
                    context,
                    if (CalendarDates.isWeekend(date)) {
                        R.color.widget_festival
                    } else {
                        R.color.widget_text_secondary
                    },
                ),
            )
            headerRow.addView(R.id.widget_row, header)
        }
        views.addView(R.id.widget_container, headerRow)

        val dayRow = RemoteViews(context.packageName, R.layout.widget_row)
        for (date in week) {
            val lunarLabel = cellLunarLabel(settings, date)
            val dot = if (date in eventDates) "•" else ""
            val text = buildString {
                append(date.dayOfMonth)
                append(dot)
                if (lunarLabel.isNotEmpty()) {
                    append('\n')
                    append(lunarLabel)
                }
            }
            val cellViews = cell(context, text)
            if (date == today) {
                cellViews.setInt(
                    R.id.widget_cell_text,
                    "setBackgroundResource",
                    R.drawable.widget_today_bg,
                )
            }
            dayRow.addView(R.id.widget_row, cellViews)
        }
        views.addView(R.id.widget_container, dayRow)

        val todayEvents = events.filter { today in it.dates() }
            .sortedWith(
                compareByDescending<CalendarEvent> { it.allDay }
                    .thenBy { it.beginMillis },
            )
        val lines = todayLines(context, today, todayEvents, maxLines = 3)
        if (lines.isEmpty()) {
            views.addView(R.id.widget_container, line(context, "今日暂无日程", secondary = true))
        } else {
            lines.forEach { views.addView(R.id.widget_container, it) }
        }
    }

    private fun renderAgenda(
        context: Context,
        views: RemoteViews,
        settings: AppSettings,
        today: LocalDate,
        repository: CalendarRepository,
    ) {
        views.setTextViewText(
            R.id.widget_title,
            "${today.monthValue}月${today.dayOfMonth}日 " +
                "周${CalendarDates.weekdayName(today.dayOfWeek)}",
        )
        views.setTextViewText(R.id.widget_subtitle, subtitle(settings, today))
        val to = today.plusDays(6)
        val events = repository.queryEvents(today, to)
            .sortedWith(
                compareBy<CalendarEvent> { it.beginMillis }
                    .thenByDescending { it.allDay },
            )
        val specials = specialOccurrences(context, today, to)
        val lines = mutableListOf<RemoteViews>()
        for (occurrence in specials) {
            if (lines.size >= 6) break
            val years = SpecialDays.yearsLabel(occurrence)
            lines += line(
                context,
                "${datePrefix(occurrence.date, today)} " +
                    "${occurrence.day.name} ${SpecialDays.kindLabel(occurrence.day.kind)}" +
                    if (years.isNotBlank()) " · $years" else "",
            )
        }
        for (event in events) {
            if (lines.size >= 6) break
            val firstDate = event.dates().firstOrNull { !it.isBefore(today) } ?: continue
            lines += line(
                context,
                "${datePrefix(firstDate, today)} ${timeLabel(event)} ${event.title}",
            )
        }
        if (lines.isEmpty()) {
            views.addView(
                R.id.widget_container,
                line(context, "未来七天暂无日程", secondary = true),
            )
        } else {
            lines.forEach { views.addView(R.id.widget_container, it) }
        }
    }

    private fun renderCountdown(
        context: Context,
        views: RemoteViews,
        today: LocalDate,
    ) {
        views.setTextViewText(R.id.widget_title, "倒数日")
        val entries: List<Pair<SpecialOccurrence, Long>> =
            SpecialDayRepository(context).load()
                .filter { it.kind != SpecialKind.REMINDER }
                .mapNotNull { day ->
                    val occurrence = SpecialDays.nextOccurrence(
                        day,
                        today,
                        LunarCalendar::lunarToSolar,
                    ) ?: return@mapNotNull null
                    occurrence to ChronoUnit.DAYS.between(today, occurrence.date)
                }
                .sortedWith(
                    compareBy<Pair<SpecialOccurrence, Long>> { it.first.date }
                        .thenBy { it.first.day.name },
                )
        views.setTextViewText(
            R.id.widget_subtitle,
            if (entries.isEmpty()) {
                "暂无倒计时与纪念日"
            } else {
                "${today.monthValue}月${today.dayOfMonth}日 · 共 ${entries.size} 个日子"
            },
        )
        if (entries.isEmpty()) {
            views.addView(
                R.id.widget_container,
                line(context, "点开应用添加倒数日/生日/纪念日", secondary = true),
            )
            return
        }
        for ((occurrence, left) in entries.take(3)) {
            val prefix = if (left == 0L) {
                "今天"
            } else {
                "${occurrence.date.monthValue}/${occurrence.date.dayOfMonth}"
            }
            val leftText = if (left == 0L) "就是今天" else "还有 $left 天"
            val years = SpecialDays.yearsLabel(occurrence)
            views.addView(
                R.id.widget_container,
                line(
                    context,
                    "$prefix  ${occurrence.day.name} · $leftText" +
                        if (years.isBlank()) "" else " · $years",
                ),
            )
        }
    }

    private fun todayLines(
        context: Context,
        today: LocalDate,
        events: List<CalendarEvent>,
        maxLines: Int,
    ): List<RemoteViews> {
        val lines = mutableListOf<RemoteViews>()
        for (occurrence in specialOccurrences(context, today, today)) {
            if (lines.size >= maxLines) break
            lines += line(
                context,
                "${occurrence.day.name} ${SpecialDays.kindLabel(occurrence.day.kind)}",
            )
        }
        for (event in events) {
            if (lines.size >= maxLines) break
            lines += line(context, "${timeLabel(event)} ${event.title}")
        }
        return lines
    }

    private fun specialOccurrences(context: Context, from: LocalDate, to: LocalDate) =
        SpecialDays.occurrencesBetween(
            SpecialDayRepository(context).load(),
            from,
            to,
            LunarCalendar::lunarToSolar,
        )

    private fun subtitle(settings: AppSettings, today: LocalDate): String {
        val parts = mutableListOf<String>()
        if (settings.showLunar) {
            val lunar = LunarCalendar.from(today)
            parts += "农历${LunarCalendar.monthName(lunar.month, lunar.isLeapMonth)}${LunarCalendar.dayName(lunar.day)}"
        }
        if (settings.showFestival) {
            Holidays.festivalsOn(today).firstOrNull()?.let { parts += it.name }
            Holidays.mark(today)?.let {
                parts += "${it.name}${if (it.isRest) "假期" else "调休上班"}"
            }
        }
        return parts.joinToString(" · ")
    }

    private fun cellLunarLabel(settings: AppSettings, date: LocalDate): String {
        if (!settings.showLunar && !settings.showFestival) return ""
        val lunar = LunarCalendar.from(date)
        val eve = LunarCalendar.isEve(date)
        val festival = LunarCalendar.isFestival(lunar, eve)
        return when {
            settings.showFestival && festival -> LunarCalendar.cellLabel(lunar, eve)
            settings.showLunar -> LunarCalendar.cellLabel(lunar, eve)
            else -> ""
        }
    }

    private fun weekdayRow(context: Context, settings: AppSettings): RemoteViews {
        val row = RemoteViews(context.packageName, R.layout.widget_row)
        if (settings.showWeekNumber) {
            row.addView(R.id.widget_row, cell(context, ""))
        }
        for (dayOfWeek in CalendarDates.weekdayHeader(settings.firstDayOfWeek)) {
            val header = cell(context, CalendarDates.weekdayName(dayOfWeek))
            val weekend = dayOfWeek.value >= 6
            header.setTextColor(
                R.id.widget_cell_text,
                ContextCompat.getColor(
                    context,
                    if (weekend) R.color.widget_festival else R.color.widget_text_secondary,
                ),
            )
            header.setTextViewTextSize(R.id.widget_cell_text, TypedValue.COMPLEX_UNIT_SP, 11f)
            row.addView(R.id.widget_row, header)
        }
        return row
    }

    private fun cell(context: Context, text: String): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_cell)
        views.setTextViewText(R.id.widget_cell_text, text)
        return views
    }

    private fun line(context: Context, text: String, secondary: Boolean = false): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_line)
        views.setTextViewText(R.id.widget_line_text, text)
        if (secondary) {
            views.setTextColor(
                R.id.widget_line_text,
                ContextCompat.getColor(context, R.color.widget_text_secondary),
            )
        }
        return views
    }

    private fun datePrefix(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> "${date.monthValue}/${date.dayOfMonth}"
    }

    private fun timeLabel(event: CalendarEvent): String {
        if (event.allDay) return "全天"
        val begin = Instant.ofEpochMilli(event.beginMillis)
            .atZone(ZoneId.systemDefault())
        return "%02d:%02d".format(begin.hour, begin.minute)
    }
}
