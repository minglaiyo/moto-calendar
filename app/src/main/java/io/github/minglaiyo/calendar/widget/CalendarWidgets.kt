package io.github.minglaiyo.calendar.widget

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.app.PendingIntent
import android.graphics.Color
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import io.github.minglaiyo.calendar.MainActivity
import io.github.minglaiyo.calendar.R
import io.github.minglaiyo.calendar.data.CalendarEvent
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.Almanac
import io.github.minglaiyo.calendar.domain.AppSettings
import io.github.minglaiyo.calendar.domain.MoonPhase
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

enum class WidgetKind { MONTH, WEEK, AGENDA, COUNTDOWN, ALMANAC, MOON, TEXT_CLOCK, IMPORTANT_DAY }

/** 月历小部件（4x4）：整月网格 + 农历小字 + 事件点，今天圆角框。 */
class MonthWidgetProvider : BaseWidgetProvider(WidgetKind.MONTH)

/** 周历小部件（4x2）：本周七天 + 今日日程。 */
class WeekWidgetProvider : BaseWidgetProvider(WidgetKind.WEEK)

/** 议程小部件（4x2）：未来七天日程列表。 */
class AgendaWidgetProvider : BaseWidgetProvider(WidgetKind.AGENDA)

/** 倒数小部件（4x2）：最近的三条倒计时/生日/纪念日与剩余天数。 */
class CountdownWidgetProvider : BaseWidgetProvider(WidgetKind.COUNTDOWN)

/** 黄历小部件（4x2）：大日期、农历/节气/干支、宜忌圆标与月相。 */
class AlmanacWidgetProvider : BaseWidgetProvider(WidgetKind.ALMANAC)

/** 今日月相小部件：月相图 + 相位名/照明/距下一相位，点击进黄历。 */
class MoonWidgetProvider : BaseWidgetProvider(WidgetKind.MOON)

/** 重要日子小部件：单个选定倒计时/生日/纪念日大字剩余天数。 */
class ImportantDayWidgetProvider : BaseWidgetProvider(WidgetKind.IMPORTANT_DAY)

/**
 * 中文文字时钟小部件（借鉴 AviumUI MoonWidget TextClockWidgetProvider，
 * Apache-2.0，Copyright (C) 2025 The AviumUI Project）。
 * 系统 updatePeriodMillis 最小 30 分钟，分钟级刷新靠 AlarmManager
 * 每分钟整点闹钟广播回本 Provider；无精确闹钟权限时退回普通闹钟
 * （可能延迟数分钟，系统限制）。无实例时取消闹钟。
 */
class TextClockWidgetProvider : BaseWidgetProvider(WidgetKind.TEXT_CLOCK) {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        TextClockTick.schedule(context)
    }

    override fun onDisabled(context: Context) {
        TextClockTick.cancel(context)
        super.onDisabled(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        TextClockTick.schedule(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == TextClockTick.ACTION) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, TextClockWidgetProvider::class.java),
            )
            if (ids.isEmpty()) {
                TextClockTick.cancel(context)
            } else {
                onUpdate(context, manager, ids)
            }
        }
    }
}

internal object TextClockTick {
    const val ACTION = "io.github.minglaiyo.calendar.action.TEXT_CLOCK_TICK"

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            730_100,
            Intent(context, TextClockWidgetProvider::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    @SuppressLint("ScheduleExactAlarm")
    fun schedule(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, TextClockWidgetProvider::class.java),
            )
            if (ids.isEmpty()) {
                cancel(context)
                return
            }
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            val now = System.currentTimeMillis()
            val trigger = (now / 60_000L + 1) * 60_000L
            if (alarm.canScheduleExactAlarms()) {
                try {
                    alarm.setExact(AlarmManager.RTC, trigger, pendingIntent(context))
                    return
                } catch (_: SecurityException) {
                    // 落到普通闹钟。
                }
            }
            alarm.set(AlarmManager.RTC, trigger, pendingIntent(context))
        } catch (_: Exception) {
            // 后台排程失败退回系统 30 分钟周期更新，不崩。
        }
    }

    fun cancel(context: Context) {
        try {
            context.getSystemService(AlarmManager::class.java)
                ?.cancel(pendingIntent(context))
        } catch (_: Exception) {
            // 同上。
        }
    }
}

abstract class BaseWidgetProvider(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // 查询 CalendarProvider 可能慢，放后台线程，goAsync 保活广播。
        // 后台更新不崩：单个小部件渲染失败只跳过它，不拖垮整批广播。
        val pending = goAsync()
        Thread {
            try {
                for (id in appWidgetIds) {
                    try {
                        val views = WidgetRenderer.render(context, kind, id)
                        appWidgetManager.updateAppWidget(id, views)
                    } catch (_: Exception) {
                        // 保留上一帧内容，等下次刷新/周期更新再试。
                    }
                }
            } catch (_: Exception) {
                // 同上，后台路径绝不把异常抛回系统。
            } finally {
                pending.finish()
            }
        }.start()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetConfigStore.remove(context, id)
    }
}

/** 应用内数据/设置变化后主动刷新全部小部件（不等系统 30 分钟周期）。 */
object WidgetUpdater {

    /** 日历内容变化监听 Job 的 id（固定值防重复注册）。 */
    private const val CALENDAR_CHANGE_JOB_ID = 730_001

    fun refreshAll(context: Context) {
        // 顺带确保内容变化监听在位：外部应用改了系统日历也能及时刷新。
        scheduleCalendarChangeJob(context)
        refreshWidgets(context)
    }

    /** 只发刷新广播（Job 触发时用，避免与重新武装监听互相打架）。 */
    internal fun refreshWidgets(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val providers = listOf(
                MonthWidgetProvider::class.java,
                WeekWidgetProvider::class.java,
                AgendaWidgetProvider::class.java,
                CountdownWidgetProvider::class.java,
                AlmanacWidgetProvider::class.java,
                MoonWidgetProvider::class.java,
                TextClockWidgetProvider::class.java,
                ImportantDayWidgetProvider::class.java,
            )
            for (provider in providers) {
                try {
                    val ids = manager.getAppWidgetIds(ComponentName(context, provider))
                    if (ids.isEmpty()) continue
                    val intent = Intent(context, provider).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                } catch (_: Exception) {
                    // 单个小部件刷新失败不影响其余，后台路径不崩。
                }
            }
        } catch (_: Exception) {
            // 同上。
        }
    }

    /**
     * 注册 JobScheduler 内容 URI 触发器监听系统日历变化。
     * 已有待执行的同 id Job 时不重复注册（不重置已武装的触发器）；
     * Job 触发后由 [CalendarChangeJobService] 刷新并重新武装。
     * 内容触发 Job 不能 persisted，开机/打开应用时靠 refreshAll 补注册。
     */
    internal fun scheduleCalendarChangeJob(context: Context) {
        try {
            val appContext = context.applicationContext
            val scheduler = appContext.getSystemService(JobScheduler::class.java)
                ?: return
            if (scheduler.getPendingJob(CALENDAR_CHANGE_JOB_ID) != null) return
            val job = JobInfo.Builder(
                CALENDAR_CHANGE_JOB_ID,
                ComponentName(appContext, CalendarChangeJobService::class.java),
            )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        CalendarContract.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                // 批量写入时合并触发：变化后至少等 2 秒、至多等 10 秒。
                .setTriggerContentUpdateDelay(2_000L)
                .setTriggerContentMaxDelay(10_000L)
                .build()
            scheduler.schedule(job)
        } catch (_: Exception) {
            // 注册失败（如个别 ROM 限制）退回系统周期更新，不崩。
        }
    }
}

/**
 * 系统日历内容变化时被 JobScheduler 唤醒：刷新全部小部件，
 * 然后重新武装内容触发器（该类 Job 是一次性的）。
 * Manifest 里声明，带 BIND_JOB_SERVICE 权限。
 */
class CalendarChangeJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val appContext = applicationContext
        Thread {
            try {
                WidgetUpdater.refreshWidgets(appContext)
            } catch (_: Exception) {
                // 后台刷新不崩。
            } finally {
                jobFinished(params, false)
                // 当前 Job 结束后再注册下一次监听，避免同 id 替换掉正在跑的。
                WidgetUpdater.scheduleCalendarChangeJob(appContext)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

object WidgetRenderer {

    fun render(
        context: Context,
        kind: WidgetKind,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ): RemoteViews {
        val settings = SettingsStore.current(context)
        val config = WidgetConfigStore.load(context, widgetId)
        val today = LocalDate.now()
        val rootLayout = when (kind) {
            WidgetKind.ALMANAC -> R.layout.widget_almanac
            WidgetKind.MOON -> R.layout.widget_moon
            WidgetKind.TEXT_CLOCK -> R.layout.widget_text_clock
            WidgetKind.IMPORTANT_DAY -> R.layout.widget_important_day
            else -> R.layout.widget_root
        }
        val views = RemoteViews(context.packageName, rootLayout)
        // 实例级不透明度：作用于整张卡片（含文字），壁纸对比度由用户自定。
        if (config.alpha < 100) {
            views.setFloat(R.id.widget_root, "setAlpha", config.alpha / 100f)
        }
        // 桌面可能复用已有视图：先清空容器再 addView，
        // 否则新行追加在旧行后面，超出部分被裁掉、内容不更新。
        // 本文件所有顶层 addView 都进 widget_container（行内 cell 进
        // 每行新建的 widget_row，无需清理），清这一处即可。
        if (kind != WidgetKind.MOON && kind != WidgetKind.TEXT_CLOCK &&
            kind != WidgetKind.IMPORTANT_DAY
        ) {
            views.removeAllViews(R.id.widget_container)
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            // 月相小部件点击直达今日黄历（MainActivity 转投递给首页）。
            if (kind == WidgetKind.MOON) {
                putExtra(MainActivity.EXTRA_OPEN_ALMANAC, true)
            }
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
            WidgetKind.MONTH -> renderMonth(context, views, settings, config, today, repository)
            WidgetKind.WEEK -> renderWeek(context, views, settings, config, today, repository)
            WidgetKind.AGENDA -> renderAgenda(context, views, settings, config, today, repository)
            WidgetKind.COUNTDOWN -> renderCountdown(context, views, config, today)
            WidgetKind.ALMANAC -> renderAlmanac(context, views, settings, today)
            WidgetKind.MOON -> renderMoon(context, views, today)
            WidgetKind.TEXT_CLOCK -> renderTextClock(context, views)
            WidgetKind.IMPORTANT_DAY -> renderImportantDay(context, views, config, today)
        }
        // 倒数/黄历小部件只读本地数据，不依赖日历权限。
        if (!hasPermission && kind != WidgetKind.COUNTDOWN && kind != WidgetKind.ALMANAC &&
            kind != WidgetKind.MOON && kind != WidgetKind.TEXT_CLOCK &&
            kind != WidgetKind.IMPORTANT_DAY
        ) {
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
        config: WidgetConfig,
        today: LocalDate,
        repository: CalendarRepository,
    ) {
        val month = YearMonth.from(today)
        views.setTextViewText(R.id.widget_title, "${month.year}年${month.monthValue}月")
        views.setTextViewText(R.id.widget_subtitle, subtitle(settings, today))
        val grid = CalendarDates.monthGrid(month, settings.firstDayOfWeek)
        val eventDates = repository.queryEvents(grid.first(), grid.last())
            .filter(config::accepts)
            .flatMap { it.dates(windowStart = grid.first(), windowEnd = grid.last()) }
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
        config: WidgetConfig,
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
        val events = repository.queryEvents(week.first(), week.last()).filter(config::accepts)
        val eventDates = events.flatMap {
            it.dates(windowStart = week.first(), windowEnd = week.last())
        }.toSet()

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

        val todayEvents = events.filter {
            today in it.dates(windowStart = today, windowEnd = today)
        }
            .sortedWith(
                compareByDescending<CalendarEvent> { it.allDay }
                    .thenBy { it.beginMillis },
            )
        val lines = todayLines(context, config, today, todayEvents, maxLines = 3)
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
        config: WidgetConfig,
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
        val events = repository.queryEvents(today, to).filter(config::accepts)
        val specials = specialOccurrences(context, today, to)
        // 生日/纪念/提醒与日程混排：统一按日期时刻排序后截前 6 行，
        // 不再特殊日整段排在日程前面。
        val entries = mutableListOf<WidgetLine>()
        for (occurrence in specials) {
            val years = SpecialDays.yearsLabel(occurrence)
            val prefix = datePrefix(occurrence.date, today)
            val kind = SpecialDays.kindLabel(occurrence.day.kind)
            entries += WidgetLine(
                sort = specialSortMillis(occurrence),
                type = 0,
                text = "$prefix ${occurrence.day.name} $kind" +
                    if (years.isNotBlank()) " · $years" else "",
                title = occurrence.day.name,
                sub = listOf(prefix, kind, years).filter { it.isNotBlank() }.joinToString(" · "),
                color = CARD_COLORS[3],
            )
        }
        for ((index, event) in events.withIndex()) {
            val firstDate = event.dates(windowStart = today, windowEnd = to)
                .firstOrNull { !it.isBefore(today) } ?: continue
            val prefix = datePrefix(firstDate, today)
            val time = timeLabel(event)
            entries += WidgetLine(
                sort = eventSortMillis(event, firstDate),
                type = 1,
                text = "$prefix $time ${event.title}",
                title = event.title,
                sub = "$prefix $time",
                color = cardColor(event, index, config),
            )
        }
        val lines = entries
            .sortedWith(
                compareBy<WidgetLine> { it.sort }
                    .thenBy { it.type }
                    .thenBy { it.title },
            )
            .take(6)
            .map { it.views(context, config) }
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
        config: WidgetConfig,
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
        for ((index, entry) in entries.take(3).withIndex()) {
            val (occurrence, left) = entry
            val prefix = if (left == 0L) {
                "今天"
            } else {
                "${occurrence.date.monthValue}/${occurrence.date.dayOfMonth}"
            }
            val leftText = if (left == 0L) "就是今天" else "还有 $left 天"
            val years = SpecialDays.yearsLabel(occurrence)
            val text = "$prefix  ${occurrence.day.name} · $leftText" +
                if (years.isBlank()) "" else " · $years"
            val row = if (config.style == WidgetStyle.CARD) {
                card(
                    context,
                    config,
                    title = occurrence.day.name,
                    sub = listOf(prefix, years, leftText)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    value = if (left == 0L) "0" else left.toString(),
                    color = CARD_COLORS[index % CARD_COLORS.size],
                )
            } else {
                line(context, text)
            }
            views.addView(R.id.widget_container, row)
        }
    }

    private fun todayLines(
        context: Context,
        config: WidgetConfig,
        today: LocalDate,
        events: List<CalendarEvent>,
        maxLines: Int,
    ): List<RemoteViews> {
        // 与议程组件同口径：特殊日与今日日程按时刻混排。
        val entries = mutableListOf<WidgetLine>()
        for (occurrence in specialOccurrences(context, today, today)) {
            val kind = SpecialDays.kindLabel(occurrence.day.kind)
            entries += WidgetLine(
                sort = specialSortMillis(occurrence),
                type = 0,
                text = "${occurrence.day.name} $kind",
                title = occurrence.day.name,
                sub = kind,
                color = CARD_COLORS[3],
            )
        }
        for ((index, event) in events.withIndex()) {
            entries += WidgetLine(
                sort = eventSortMillis(event, today),
                type = 1,
                text = "${timeLabel(event)} ${event.title}",
                title = event.title,
                sub = timeLabel(event),
                color = cardColor(event, index, config),
            )
        }
        return entries
            .sortedWith(
                compareBy<WidgetLine> { it.sort }
                    .thenBy { it.type }
                    .thenBy { it.title },
            )
            .take(maxLines)
            .map { it.views(context, config) }
    }

    /**
     * 特殊日排序时刻：独立提醒按提醒时刻，其余（生日/纪念/倒计时）
     * 按当天零点，与全天事件同档排在定时日程前面。
     */
    private fun specialSortMillis(occurrence: SpecialOccurrence): Long {
        val minute = if (occurrence.day.isReminder) {
            occurrence.day.remindMinuteOfDay
        } else {
            0
        }
        return occurrence.date.atTime(minute / 60, minute % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    /**
     * 日程排序时刻：全天事件 begin 是 UTC 午夜，直接比会排到上午之后，
     * 归一化为展示日期的本地零点；跨天进行中的定时事件以展示日零点计，
     * 不因开始时刻在过去而排到最前。
     */
    private fun eventSortMillis(event: CalendarEvent, displayDate: LocalDate): Long {
        val dayStart = displayDate.atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        return if (event.allDay) dayStart else maxOf(event.beginMillis, dayStart)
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
            settings.showFestival && festival ->
                LunarCalendar.cellLabel(lunar, eve, settings.showFestival)
            // 节日开关关时 cellLabel 不回节日名，只显示月名/农历日。
            settings.showLunar -> LunarCalendar.cellLabel(lunar, eve, settings.showFestival)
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

    /** 卡片染色的备用色板（事件/日历没给颜色时轮换，参照 GKUICalendar 绿蓝黄）。 */
    private val CARD_COLORS = intArrayOf(
        "#2E7D32".toColorInt(),
        "#1565C0".toColorInt(),
        "#F9A825".toColorInt(),
        "#6A1B9A".toColorInt(),
        "#00838F".toColorInt(),
    )
    private val CARD_FALLBACK = "#1565C0".toColorInt()

    /** 一条可渲染成经典文本行或彩色卡片的日程/特殊日。 */
    private data class WidgetLine(
        val sort: Long,
        val type: Int,
        val text: String,
        val title: String,
        val sub: String,
        val value: String = "",
        val color: Int? = null,
    )

    private fun WidgetLine.views(context: Context, config: WidgetConfig): RemoteViews =
        if (config.style == WidgetStyle.CARD && color != null) {
            card(context, config, title, sub, value, color)
        } else {
            line(context, text)
        }

    private fun cardColor(event: CalendarEvent, index: Int, config: WidgetConfig): Int {
        if (!config.colorful) return CARD_FALLBACK
        val raw = event.color
        return if (raw != null) {
            Color.argb(255, Color.red(raw), Color.green(raw), Color.blue(raw))
        } else {
            CARD_COLORS[index % CARD_COLORS.size]
        }
    }

    /** 彩色圆角胶囊：setColorFilter 只染 shape 本身，圆角不丢。 */
    private fun card(
        context: Context,
        config: WidgetConfig,
        title: String,
        sub: String,
        value: String,
        color: Int,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_card_row)
        views.setInt(
            R.id.widget_card_bg,
            "setColorFilter",
            if (config.colorful) color else CARD_FALLBACK,
        )
        views.setTextViewText(R.id.widget_card_title, title)
        views.setTextViewText(R.id.widget_card_sub, sub)
        views.setTextViewText(R.id.widget_card_value, value)
        return views
    }

    private fun yijiRow(
        context: Context,
        badge: String,
        items: List<String>,
        badgeRes: Int,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_yiji_row)
        views.setTextViewText(R.id.widget_yiji_badge, badge)
        views.setInt(R.id.widget_yiji_badge, "setBackgroundResource", badgeRes)
        views.setTextViewText(R.id.widget_yiji_text, items.joinToString(" "))
        return views
    }

    /**
     * 黄历小部件（参照 GKUICalendar 黄历卡片）：大日期 + 农历/星期节气/干支，
     * 宜/忌圆标与词条，底部一行月相与吉时。
     */
    private fun renderAlmanac(
        context: Context,
        views: RemoteViews,
        settings: AppSettings,
        today: LocalDate,
    ) {
        val lunar = LunarCalendar.from(today)
        val day = Almanac.of(today)
        val phase = MoonPhase.of(today)
        views.setTextViewText(R.id.widget_almanac_day, today.dayOfMonth.toString())
        views.setTextViewText(
            R.id.widget_almanac_lunar,
            if (settings.showLunar) {
                "农历${LunarCalendar.monthName(lunar.month, lunar.isLeapMonth)}" +
                    LunarCalendar.dayName(lunar.day)
            } else {
                "${today.year}年${today.monthValue}月"
            },
        )
        views.setTextViewText(
            R.id.widget_almanac_week,
            "周${CalendarDates.weekdayName(today.dayOfWeek)}" +
                (day.solarTerm?.let { " · $it" } ?: ""),
        )
        views.setTextViewText(
            R.id.widget_almanac_pillar,
            "${day.yearPillar}年 ${day.monthPillar}月 ${day.dayPillar}日",
        )
        views.addView(
            R.id.widget_container,
            yijiRow(context, "宜", day.yi, R.drawable.widget_yi_badge),
        )
        views.addView(
            R.id.widget_container,
            yijiRow(context, "忌", day.ji, R.drawable.widget_ji_badge),
        )
        views.setTextViewText(
            R.id.widget_almanac_moon,
            "${phase.label} · 照亮 ${phase.illuminationPercent}%" +
                " · 吉时 ${Almanac.luckyHours(today).take(3).joinToString("、")}",
        )
    }

    /**
     * 今日月相（借鉴 AviumUI MoonWidget，Apache-2.0）：Bitmap 画相位形状
     * （亮面半圆 + 晨昏线椭圆），文字为相位名/照明%/距下一相位天数。
     */
    private fun renderMoon(context: Context, views: RemoteViews, today: LocalDate) {
        val phase = MoonPhase.of(today)
        views.setImageViewBitmap(
            R.id.widget_moon_image,
            moonBitmap(context, phase.fraction, 224),
        )
        views.setTextViewText(R.id.widget_moon_phase, phase.label)
        views.setTextViewText(
            R.id.widget_moon_detail,
            "照明 ${phase.illuminationPercent}%\n" +
                "距${phase.nextLabel} ${phase.daysToNextPhase}天",
        )
    }

    private fun moonBitmap(context: Context, fraction: Double, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.widget_moon_light)
        }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.widget_moon_dark)
        }
        val inset = size * 0.04f
        val rect = RectF(inset, inset, size - inset, size - inset)
        canvas.save()
        canvas.clipPath(Path().apply { addOval(rect, Path.Direction.CW) })
        canvas.drawRect(rect, dark)
        val widthScale = kotlin.math.cos(2.0 * Math.PI * fraction).toFloat()
        val innerWidth = rect.width() * kotlin.math.abs(widthScale)
        if (fraction < 0.5) {
            canvas.drawRect(rect.centerX(), rect.top, rect.right, rect.bottom, light)
        } else {
            canvas.drawRect(rect.left, rect.top, rect.centerX(), rect.bottom, light)
        }
        if (innerWidth > 0.5f) {
            val inner = RectF(
                rect.centerX() - innerWidth / 2f,
                rect.top - 1f,
                rect.centerX() + innerWidth / 2f,
                rect.bottom + 1f,
            )
            canvas.drawOval(inner, if (widthScale >= 0f) dark else light)
        }
        canvas.restore()
        return bitmap
    }

    /** 中文文字时钟：「现在是 / 二十一点 / 四十六分」大字（Avium TimeUtil 移植）。 */
    private fun renderTextClock(context: Context, views: RemoteViews) {
        val now = java.time.LocalTime.now()
        val use24Hour = DateFormat.is24HourFormat(context)
        val displayHour = if (use24Hour) {
            now.hour
        } else if (now.hour % 12 == 0) {
            12
        } else {
            now.hour % 12
        }
        views.setTextViewText(R.id.widget_clock_intro, "现在是")
        views.setTextViewText(
            R.id.widget_clock_hour,
            chineseNumber(displayHour, hour = true) + "点",
        )
        views.setTextViewText(
            R.id.widget_clock_minute,
            when {
                now.minute == 0 -> "整"
                now.minute < 10 -> "〇" + chineseNumber(now.minute) + "分"
                else -> chineseNumber(now.minute) + "分"
            },
        )
    }

    private val CHINESE_NUM = arrayOf(
        "〇", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十",
    )

    private fun chineseNumber(num: Int, hour: Boolean = false): String = when {
        hour && num == 2 -> "两"
        num <= 10 -> CHINESE_NUM[num]
        num < 20 -> "十" + CHINESE_NUM[num % 10]
        num % 10 == 0 -> CHINESE_NUM[num / 10] + "十"
        else -> CHINESE_NUM[num / 10] + "十" + CHINESE_NUM[num % 10]
    }

    /**
     * 重要日子：单个大字倒数，与已有「倒数」小部件（最近三条列表）区别是
     * 只盯一条。数据接现有特殊日存储：配置页选定一条，未选/已删时
     * 自动取最近一条（倒计时/生日/纪念日，不含独立提醒）。
     */
    private fun renderImportantDay(
        context: Context,
        views: RemoteViews,
        config: WidgetConfig,
        today: LocalDate,
    ) {
        val candidates = SpecialDayRepository(context).load()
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
        val chosen = candidates.firstOrNull { it.first.day.id == config.specialDayId }
            ?: candidates.firstOrNull()
        if (chosen == null) {
            views.setTextViewText(R.id.widget_important_title, "重要日子")
            views.setTextViewText(R.id.widget_important_days, "暂无倒数日")
            views.setTextViewText(
                R.id.widget_important_sub,
                "点开应用添加倒计时/生日/纪念日",
            )
            return
        }
        val (occurrence, left) = chosen
        val years = SpecialDays.yearsLabel(occurrence)
        views.setTextViewText(
            R.id.widget_important_title,
            occurrence.day.name +
                if (years.isBlank()) "" else " · $years",
        )
        views.setTextViewText(
            R.id.widget_important_days,
            if (left == 0L) "就是今天" else "还剩 $left 天",
        )
        views.setTextViewText(
            R.id.widget_important_sub,
            "${occurrence.date.year}年${occurrence.date.monthValue}月" +
                "${occurrence.date.dayOfMonth}日 · " +
                SpecialDays.kindLabel(occurrence.day.kind),
        )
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
