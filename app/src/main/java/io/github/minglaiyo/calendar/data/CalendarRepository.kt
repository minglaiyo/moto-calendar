package io.github.minglaiyo.calendar.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.os.RemoteException
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.Ics
import io.github.minglaiyo.calendar.domain.IcsEvent
import io.github.minglaiyo.calendar.domain.RepeatState
import io.github.minglaiyo.calendar.domain.SearchQuery
import io.github.minglaiyo.calendar.domain.durationString
import io.github.minglaiyo.calendar.domain.parseDurationMillis
import io.github.minglaiyo.calendar.domain.parseZoneIdOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset


private fun LocalDateTime.coerceAtLeast(other: LocalDateTime): LocalDateTime =
    if (isBefore(other)) other else this

/**
 * 系统 CalendarProvider 读写。列表走 Instances（重复由系统展开），
 * 详情/编辑走 Events 原始行（改的是整个重复系列，与原版一致）。
 */
class CalendarRepository(private val context: Context) {

    /**
     * 查询 [from]..[to]（含）内的事件实例，按开始时间升序。
     * 无权限/查询失败返回空列表，权限状态由 UI 层单独判断并引导授权。
     */
    fun queryEvents(from: LocalDate, to: LocalDate): List<CalendarEvent> {
        // 显式权限守卫：既防 UI 检查与查询之间权限被撤销，
        // 也让 lint MissingPermission 能看到检查点（abortOnError 会拦）。
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val zone = ZoneId.systemDefault()
        val beginMillis = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { builder ->
            ContentUris.appendId(builder, beginMillis)
            ContentUris.appendId(builder, endMillis)
        }.build()

        // 隐藏日历（VISIBLE=0）的事件不展示；查不到隐藏集（无权限/ROM 不给）
        // 时为空集，保持不过滤的原行为。
        val hiddenCalendarIds = queryHiddenCalendarIds()

        val fullProjection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.EVENT_COLOR,
            CalendarContract.Instances.DESCRIPTION,
        )
        // 个别 ROM 的 Provider 不认某些列会整表抛 IllegalArgumentException：
        // 退到最小列集再查一次，颜色/地点/备注/隐藏过滤降级，事件本身不丢。
        return queryInstances(uri, fullProjection, hiddenCalendarIds)
            ?: queryInstances(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                ),
                emptySet(),
            )
            ?: emptyList()
    }

    /** 隐藏日历 id 集（Calendars.VISIBLE=0）；查询失败返回空集（不过滤）。 */
    private fun queryHiddenCalendarIds(): Set<Long> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptySet()
        val ids = mutableSetOf<Long>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.VISIBLE} = 0",
                null,
                null,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(CalendarContract.Calendars._ID)
                if (idIndex < 0) return emptySet()
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(idIndex)) ids += cursor.getLong(idIndex)
                }
            }
        } catch (_: SecurityException) {
            return emptySet()
        } catch (_: IllegalArgumentException) {
            return emptySet()
        }
        return ids
    }

    /**
     * 按给定列集查 Instances；列不被 Provider 接受时返回 null 供上层降级重试，
     * 无权限返回空列表（不重试）。可选列缺失逐列降级为 null。
     * 颜色优先 DISPLAY_COLOR（事件色与日历色合成后的展示色），
     * 缺失/为 0 时退 EVENT_COLOR。
     */
    private fun queryInstances(
        uri: android.net.Uri,
        projection: Array<String>,
        hiddenCalendarIds: Set<Long>,
    ): List<CalendarEvent>? {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val events = mutableListOf<CalendarEvent>()
        try {
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val calendarIdIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_ID)
                val locationIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val displayColorIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.DISPLAY_COLOR)
                val eventColorIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.EVENT_COLOR)
                val descriptionIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                fun colorOrNull(index: Int): Int? =
                    if (index >= 0 && !cursor.isNull(index)) {
                        // 未设颜色时不少 Provider 回 0 而不是 NULL，
                        // 0 是全透明色，直接用会让圆点/色条隐形。
                        cursor.getInt(index).takeIf { it != 0 }
                    } else {
                        null
                    }
                while (cursor.moveToNext()) {
                    if (calendarIdIndex >= 0 && !cursor.isNull(calendarIdIndex) &&
                        cursor.getLong(calendarIdIndex) in hiddenCalendarIds
                    ) {
                        continue
                    }
                    events += CalendarEvent(
                        eventId = cursor.getLong(idIndex),
                        title = cursor.getString(titleIndex)?.takeIf { it.isNotBlank() }
                            ?: "（无标题）",
                        beginMillis = cursor.getLong(beginIndex),
                        endMillis = cursor.getLong(endIndex),
                        allDay = cursor.getInt(allDayIndex) != 0,
                        location = if (locationIndex >= 0) {
                            cursor.getString(locationIndex)?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        },
                        description = if (descriptionIndex >= 0) {
                            cursor.getString(descriptionIndex)?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        },
                        color = colorOrNull(displayColorIndex)
                            ?: colorOrNull(eventColorIndex),
                        calendarId = if (calendarIdIndex >= 0 && !cursor.isNull(calendarIdIndex)) {
                            cursor.getLong(calendarIdIndex)
                        } else {
                            null
                        },
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return events
    }

    /**
     * 事件搜索：近一年到未来两年窗口内按标题/地点/备注匹配
     * （多词 AND，见 [SearchQuery]）。重复事件按实例展开，
     * 同一系列只保留离今天最近的一次，避免结果被重复刷屏。
     * 排序：今后事件按时间升序在前，过去事件按时间降序在后，上限 200 条。
     */
    fun searchEvents(query: String, today: LocalDate = LocalDate.now()): List<CalendarEvent> {
        if (query.isBlank()) return emptyList()
        val matched = queryEvents(today.minusDays(366), today.plusDays(731))
            .filter { event ->
                SearchQuery.matches(event.title, event.location, event.description, query)
            }
        val todayStart = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val nearestBySeries = matched
            .groupBy { it.eventId }
            .values
            .map { instances ->
                instances.minByOrNull { kotlin.math.abs(it.beginMillis - todayStart) }
                    ?: instances.first()
            }
        val (upcoming, past) = nearestBySeries.partition { it.beginMillis >= todayStart }
        return (upcoming.sortedBy { it.beginMillis } +
            past.sortedByDescending { it.beginMillis }).take(200)
    }

    /** 全部日历，主日历/可见/同步的排前面（编辑器默认选第一个可写的）。 */
    fun queryCalendars(): List<CalendarInfo> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.VISIBLE,
            CalendarContract.Calendars.SYNC_EVENTS,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        val calendars = mutableListOf<CalendarInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    fun intOrNull(column: String): Int? {
                        val index = cursor.getColumnIndex(column)
                        return if (index >= 0 && !cursor.isNull(index)) {
                            cursor.getInt(index)
                        } else {
                            null
                        }
                    }
                    calendars += CalendarInfo(
                        id = cursor.getLong(
                            cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID),
                        ),
                        displayName = cursor.getString(
                            cursor.getColumnIndexOrThrow(
                                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                            ),
                        )?.takeIf { it.isNotBlank() } ?: "日历",
                        accountName = cursor.getString(
                            cursor.getColumnIndexOrThrow(
                                CalendarContract.Calendars.ACCOUNT_NAME,
                            ),
                        )?.takeIf { it.isNotBlank() },
                        color = intOrNull(CalendarContract.Calendars.CALENDAR_COLOR)
                            ?.takeIf { it != 0 },
                        visible = (intOrNull(CalendarContract.Calendars.VISIBLE) ?: 1) != 0,
                        syncEvents = (intOrNull(CalendarContract.Calendars.SYNC_EVENTS) ?: 0) != 0,
                        accessLevel = intOrNull(
                            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                        ) ?: CalendarContract.Calendars.CAL_ACCESS_READ,
                        isPrimary = (intOrNull(CalendarContract.Calendars.IS_PRIMARY) ?: 0) != 0,
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return calendars.sortedWith(
            compareByDescending<CalendarInfo> { it.isPrimary }
                .thenByDescending { it.visible }
                .thenByDescending { it.syncEvents }
                .thenBy { it.displayName },
        )
    }

    /**
     * 切换某个系统日历的可见性（设置页「日历账号与可见性」开关）。
     * 写 Calendars.VISIBLE，需 WRITE_CALENDAR；无权限/更新 0 行/异常返回 false，
     * 由 UI 回滚开关并提示，不静默报成功。
     */
    fun setCalendarVisible(calendarId: Long, visible: Boolean): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.VISIBLE, if (visible) 1 else 0)
        }
        return try {
            val uri = ContentUris.withAppendedId(
                CalendarContract.Calendars.CONTENT_URI,
                calendarId,
            )
            context.contentResolver.update(uri, values, null, null) > 0
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /** 事件详情（系列原始行 + 提醒 + 参会人 + 所属日历）；不存在/无权限返回 null。 */
    fun queryEvent(eventId: Long): EventDetail? {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return null
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val projection = arrayOf(
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.EVENT_COLOR,
            CalendarContract.Events.RDATE,
            CalendarContract.Events.EXDATE,
            CalendarContract.Events.ORIGINAL_ID,
            CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Events.ORIGINAL_ALL_DAY,
        )
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                fun stringOrNull(column: String): String? {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0) cursor.getString(index) else null
                }
                fun longOrNull(column: String): Long? {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
                }
                val calendarId = longOrNull(CalendarContract.Events.CALENDAR_ID) ?: return null
                val startMillis = longOrNull(CalendarContract.Events.DTSTART) ?: return null
                val allDay = (longOrNull(CalendarContract.Events.ALL_DAY) ?: 0L) != 0L
                // 重复事件只有 DURATION 没有 DTEND，结束 = 开始 + 时长。
                val endMillis = longOrNull(CalendarContract.Events.DTEND)
                    ?: parseDurationMillis(stringOrNull(CalendarContract.Events.DURATION))
                        ?.let { startMillis + it }
                    ?: startMillis + if (allDay) 86_400_000L else 3_600_000L
                val colorIndex = cursor.getColumnIndex(CalendarContract.Events.EVENT_COLOR)
                val timeZoneId = stringOrNull(CalendarContract.Events.EVENT_TIMEZONE)
                val eventZone = parseZoneIdOrNull(timeZoneId) ?: ZoneId.systemDefault()
                val hasComplexRecurrence =
                    !stringOrNull(CalendarContract.Events.RDATE).isNullOrBlank() ||
                        !stringOrNull(CalendarContract.Events.EXDATE).isNullOrBlank() ||
                        longOrNull(CalendarContract.Events.ORIGINAL_ID) != null ||
                        hasExceptionInstances(eventId)
                EventDetail(
                    eventId = eventId,
                    calendarId = calendarId,
                    title = stringOrNull(CalendarContract.Events.TITLE).orEmpty(),
                    location = stringOrNull(CalendarContract.Events.EVENT_LOCATION)
                        ?.takeIf { it.isNotBlank() },
                    description = stringOrNull(CalendarContract.Events.DESCRIPTION)
                        ?.takeIf { it.isNotBlank() },
                    allDay = allDay,
                    startMillis = startMillis,
                    endMillis = endMillis,
                    timeZoneId = timeZoneId,
                    repeat = RepeatState.parse(
                        stringOrNull(CalendarContract.Events.RRULE),
                        eventZone,
                    ),
                    reminders = queryReminders(eventId),
                    color = if (colorIndex >= 0 && !cursor.isNull(colorIndex)) {
                        cursor.getInt(colorIndex).takeIf { it != 0 }
                    } else {
                        null
                    },
                    calendar = queryCalendars().firstOrNull { it.id == calendarId },
                    hasComplexRecurrence = hasComplexRecurrence,
                    attendees = queryAttendees(eventId),
                    originalId = longOrNull(CalendarContract.Events.ORIGINAL_ID),
                    originalInstanceMillis = longOrNull(
                        CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                    ),
                    originalAllDay = (longOrNull(
                        CalendarContract.Events.ORIGINAL_ALL_DAY,
                    ) ?: 0L) != 0L,
                )
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** 该系列是否有例外实例（ORIGINAL_ID 指向本事件的行）。 */
    private fun hasExceptionInstances(eventId: Long): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events.ORIGINAL_ID} = ?",
                arrayOf(eventId.toString()),
                null,
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /**
     * 参会人列表（姓名/邮箱/状态），按姓名、邮箱排序。
     * 列缺失的 ROM 降级为空列；姓名与邮箱都空的行不展示。
     */
    private fun queryAttendees(eventId: Long): List<EventAttendee> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val attendees = mutableListOf<EventAttendee>()
        try {
            context.contentResolver.query(
                CalendarContract.Attendees.CONTENT_URI,
                arrayOf(
                    CalendarContract.Attendees.ATTENDEE_NAME,
                    CalendarContract.Attendees.ATTENDEE_EMAIL,
                    CalendarContract.Attendees.ATTENDEE_STATUS,
                ),
                "${CalendarContract.Attendees.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
                null,
            )?.use { cursor ->
                val nameIndex =
                    cursor.getColumnIndex(CalendarContract.Attendees.ATTENDEE_NAME)
                val emailIndex =
                    cursor.getColumnIndex(CalendarContract.Attendees.ATTENDEE_EMAIL)
                val statusIndex =
                    cursor.getColumnIndex(CalendarContract.Attendees.ATTENDEE_STATUS)
                while (cursor.moveToNext()) {
                    val name = if (nameIndex >= 0) {
                        cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    val email = if (emailIndex >= 0) {
                        cursor.getString(emailIndex)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    if (name == null && email == null) continue
                    attendees += EventAttendee(
                        name = name,
                        email = email,
                        status = if (statusIndex >= 0 && !cursor.isNull(statusIndex)) {
                            cursor.getInt(statusIndex)
                        } else {
                            CalendarContract.Attendees.ATTENDEE_STATUS_NONE
                        },
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return attendees.sortedWith(
            compareBy<EventAttendee> { it.name ?: it.email.orEmpty() }
                .thenBy { it.email.orEmpty() },
        )
    }

    private fun queryReminders(eventId: Long): List<EventReminder> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val reminders = mutableListOf<EventReminder>()
        try {
            context.contentResolver.query(
                CalendarContract.Reminders.CONTENT_URI,
                arrayOf(
                    CalendarContract.Reminders.MINUTES,
                    CalendarContract.Reminders.METHOD,
                ),
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
                "${CalendarContract.Reminders.MINUTES} ASC",
            )?.use { cursor ->
                val minutesIndex =
                    cursor.getColumnIndexOrThrow(CalendarContract.Reminders.MINUTES)
                val methodIndex = cursor.getColumnIndex(CalendarContract.Reminders.METHOD)
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(minutesIndex)) {
                        reminders += EventReminder(
                            minutes = cursor.getInt(minutesIndex),
                            method = if (methodIndex >= 0 && !cursor.isNull(methodIndex)) {
                                cursor.getInt(methodIndex)
                            } else {
                                EventReminder.METHOD_ALERT
                            },
                        )
                    }
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return reminders
    }

    /**
     * 保存草稿：新建返回新 id，编辑返回原 id，失败返回 null。
     * 已有事件禁止换日历：新建+删旧会丢参会人/UID/例外实例，
     * 删旧失败还会留两个事件；阶段 1 直接拒绝（UI 也不给选）。
     * 提醒替换失败同样报失败，不静默报成功。
     */
    fun saveEvent(draft: EventDraft): Long? {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return null
        val calendarId = draft.calendarId ?: return null
        if (draft.validationError() != null) return null
        val values = draft.toContentValues(calendarId)
        return try {
            val existingId = draft.eventId
            when {
                // 仅此次编辑：往系列的 CONTENT_EXCEPTION_URI 插例外实例，
                // Provider 据 ORIGINAL_INSTANCE_TIME 抑制原实例展开与提醒，
                // 例外行自带提醒行（下方整表写入），不会双响。
                draft.originalEventId != null &&
                    draft.originalInstanceMillis != null ->
                    insertExceptionInstance(draft)
                existingId == null -> insertEvent(values, draft.reminders)
                else -> {
                    val current = queryEvent(existingId)
                    if (current != null && current.calendarId != calendarId) return null
                    // 更新不写 CALENDAR_ID，杜绝任何路径把事件挪到别的日历。
                    values.remove(CalendarContract.Events.CALENDAR_ID)
                    val uri = ContentUris.withAppendedId(
                        CalendarContract.Events.CONTENT_URI,
                        existingId,
                    )
                    val updated = context.contentResolver.update(uri, values, null, null)
                    if (updated <= 0) return null
                    if (!replaceReminders(existingId, draft.reminders)) return null
                    existingId
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun insertEvent(values: ContentValues, reminders: List<EventReminder>): Long? {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return null
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: return null
        val id = ContentUris.parseId(uri)
        if (!replaceReminders(id, reminders)) {
            // 提醒没写成则回滚刚插入的事件，避免留半成品还报失败让人重试出重复。
            deleteEvent(id)
            return null
        }
        return id
    }

    /**
     * 提醒整表替换：删除+插入走一个 applyBatch（原子），方式原样保留；
     * 成功返回 true，任何失败返回 false 由调用方报出来。
     */
    private fun replaceReminders(eventId: Long, reminders: List<EventReminder>): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        val operations = ArrayList<ContentProviderOperation>()
        operations += ContentProviderOperation
            .newDelete(CalendarContract.Reminders.CONTENT_URI)
            .withSelection(
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
            )
            .build()
        for (reminder in reminders.distinct()) {
            operations += ContentProviderOperation
                .newInsert(CalendarContract.Reminders.CONTENT_URI)
                .withValue(CalendarContract.Reminders.EVENT_ID, eventId)
                .withValue(CalendarContract.Reminders.MINUTES, reminder.minutes)
                .withValue(CalendarContract.Reminders.METHOD, reminder.method)
                .build()
        }
        return try {
            context.contentResolver.applyBatch(CalendarContract.AUTHORITY, operations)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: RemoteException) {
            false
        } catch (_: OperationApplicationException) {
            false
        }
    }

    /**
     * 仅此次编辑落库（借鉴 AviumCalendar 的 SINGLE_INSTANCE 做法，
     * Apache-2.0）：例外 URI 只接受 ALLOWED_IN_EXCEPTION 列——
     * 不写 CALENDAR_ID/ORIGINAL_ID（Provider 填充）、不用 DTEND
     * （用 DURATION，Provider 推算结束）、不写 RRULE。
     * 全天原实例时刻归一化为 UTC 午夜，与 Provider 存储口径一致。
     */
    private fun insertExceptionInstance(draft: EventDraft): Long? {
        val seriesId = draft.originalEventId ?: return null
        val originalMillis = draft.originalInstanceMillis ?: return null
        val zone = draft.effectiveZone()
        val start = draft.startMillis(zone)
        val end = draft.endMillis(zone)
        val values = ContentValues().apply {
            put(
                CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                normalizeOriginalInstanceMillis(originalMillis, draft.originalAllDay),
            )
            put(CalendarContract.Events.ORIGINAL_ALL_DAY, if (draft.originalAllDay) 1 else 0)
            put(CalendarContract.Events.TITLE, draft.title.trim())
            put(CalendarContract.Events.EVENT_LOCATION, draft.location.trim())
            put(CalendarContract.Events.DESCRIPTION, draft.description.trim())
            put(CalendarContract.Events.ALL_DAY, if (draft.allDay) 1 else 0)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DURATION, durationString(end - start))
            put(
                CalendarContract.Events.EVENT_TIMEZONE,
                if (draft.allDay) "UTC" else zone.id,
            )
            put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
            put(
                CalendarContract.Events.HAS_ALARM,
                if (draft.reminders.isEmpty()) 0 else 1,
            )
            if (draft.color != null) {
                put(CalendarContract.Events.EVENT_COLOR, draft.color)
            }
        }
        val uri = ContentUris.withAppendedId(
            CalendarContract.Events.CONTENT_EXCEPTION_URI,
            seriesId,
        )
        val inserted = context.contentResolver.insert(uri, values) ?: return null
        val exceptionId = ContentUris.parseId(inserted)
        if (!replaceReminders(exceptionId, draft.reminders)) {
            // 提醒没写成回滚例外行，避免半成品让人重试出两条例外。
            deleteEvent(exceptionId)
            return null
        }
        return exceptionId
    }

    /** 全天实例时刻归一化：Instances 给的已是 UTC 午夜，向下取整到 UTC 日界。 */
    private fun normalizeOriginalInstanceMillis(millis: Long, allDay: Boolean): Long =
        if (allDay) millis - Math.floorMod(millis, 86_400_000L) else millis

    /**
     * 仅此次删除：插一条 STATUS_CANCELED 例外实例（Avium 同做法）。
     * Provider 据此抑制该实例展开与 CalendarAlerts 提醒；
     * ics 导出已把取消例外转主事件 EXDATE，不改坏导出。
     * 选它而非直接改主事件 EXDATE：不触碰系列行、同步账号可回传删除。
     */
    fun deleteEventInstance(
        eventId: Long,
        instanceBeginMillis: Long,
        allDay: Boolean,
    ): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            val values = ContentValues().apply {
                put(
                    CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                    normalizeOriginalInstanceMillis(instanceBeginMillis, allDay),
                )
                put(CalendarContract.Events.ORIGINAL_ALL_DAY, if (allDay) 1 else 0)
                put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CANCELED)
            }
            val uri = ContentUris.withAppendedId(
                CalendarContract.Events.CONTENT_EXCEPTION_URI,
                eventId,
            )
            context.contentResolver.insert(uri, values) != null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /** 删除事件（重复事件删整个系列）；成功返回 true。 */
    fun deleteEvent(eventId: Long): Boolean {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }


    /** 导出结果：事件列表 + 是否因超过上限被截断。 */
    data class ExportResult(val events: List<IcsEvent>, val truncated: Boolean)

    /**
     * 导出用：全部事件原始行（重复系列一条，不展开），转成 [IcsEvent]。
     * 已删除（DELETED=1）的跳过；上限 5000 条防异常数据把文件撑爆，
     * 超出时 [ExportResult.truncated] 为 true，UI 须提示用户导出不完整。
     * 例外实例行（ORIGINAL_ID 非空）带 recurrenceIdMillis =
     * ORIGINAL_INSTANCE_TIME，导出为带 RECURRENCE-ID 的 VEVENT，
     * 并与主事件共用 UID（本地无 UID 时由主事件行 id 派生，见
     * Ics.generate）。STATUS 为取消的例外行不作为正常事件导出，
     * 转成主事件 EXDATE；整条取消的系列不导出。
     *
     * 无权限/查询失败抛异常（不回空列表冒充导出成功），UI 捕获后报失败。
     */
    fun queryAllEventsForExportResult(): ExportResult {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) throw SecurityException("未授权读取日历，无法导出")
        val projection = arrayOf(
            CalendarContract.Events.UID_2445,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.RDATE,
            CalendarContract.Events.EXDATE,
            CalendarContract.Events.ORIGINAL_ID,
            CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Events.STATUS,
            CalendarContract.Events._ID,
        )
        val events = mutableListOf<IcsEvent>()
        var truncated = false
        val cursor = context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events.DELETED} = 0",
            null,
            "${CalendarContract.Events.DTSTART} ASC",
        ) ?: throw IllegalStateException("日历查询无结果，无法导出")
        cursor.use {
            fun stringOrNull(column: String): String? {
                val index = cursor.getColumnIndex(column)
                return if (index >= 0) cursor.getString(index) else null
            }
            fun longOrNull(column: String): Long? {
                val index = cursor.getColumnIndex(column)
                return if (index >= 0 && !cursor.isNull(index)) {
                    cursor.getLong(index)
                } else {
                    null
                }
            }
            while (cursor.moveToNext()) {
                if (events.size >= EXPORT_LIMIT) {
                    truncated = true
                    break
                }
                val startMillis = longOrNull(CalendarContract.Events.DTSTART) ?: continue
                val allDay = (longOrNull(CalendarContract.Events.ALL_DAY) ?: 0L) != 0L
                val endMillis = longOrNull(CalendarContract.Events.DTEND)
                    ?: parseDurationMillis(stringOrNull(CalendarContract.Events.DURATION))
                        ?.let { startMillis + it }
                    ?: startMillis + if (allDay) 86_400_000L else 3_600_000L
                val timeZoneId = stringOrNull(CalendarContract.Events.EVENT_TIMEZONE)
                val zone = if (allDay) {
                    ZoneOffset.UTC
                } else {
                    parseZoneIdOrNull(timeZoneId) ?: ZoneId.systemDefault()
                }
                val eventId = longOrNull(CalendarContract.Events._ID) ?: 0L
                val originalId = longOrNull(CalendarContract.Events.ORIGINAL_ID)
                val cancelled = longOrNull(CalendarContract.Events.STATUS) ==
                    CalendarContract.Events.STATUS_CANCELED.toLong()
                events += IcsEvent(
                    uid = stringOrNull(CalendarContract.Events.UID_2445)
                        ?.takeIf { it.isNotBlank() },
                    title = stringOrNull(CalendarContract.Events.TITLE).orEmpty(),
                    location = stringOrNull(CalendarContract.Events.EVENT_LOCATION)
                        .orEmpty(),
                    description = stringOrNull(CalendarContract.Events.DESCRIPTION)
                        .orEmpty(),
                    allDay = allDay,
                    start = Instant.ofEpochMilli(startMillis).atZone(zone)
                        .toLocalDateTime(),
                    end = Instant.ofEpochMilli(endMillis).atZone(zone)
                        .toLocalDateTime(),
                    timeZoneId = if (allDay) null else zone.id,
                    rrule = stringOrNull(CalendarContract.Events.RRULE)
                        ?.takeIf { it.isNotBlank() },
                    rdate = stringOrNull(CalendarContract.Events.RDATE)
                        ?.takeIf { it.isNotBlank() },
                    exdate = stringOrNull(CalendarContract.Events.EXDATE)
                        ?.takeIf { it.isNotBlank() },
                    reminderMinutes = queryReminders(eventId).map { it.minutes },
                    recurrenceIdMillis = if (originalId != null) {
                        longOrNull(CalendarContract.Events.ORIGINAL_INSTANCE_TIME)
                            // 取消例外缺 ORIGINAL_INSTANCE_TIME 时用其
                            // DTSTART 兜底原实例时刻，否则 EXDATE 无从生成、
                            // 已删单次导入后会复活。
                            ?: if (cancelled) startMillis else null
                    } else {
                        null
                    },
                    cancelled = cancelled,
                    localId = eventId.takeIf { it != 0L },
                    masterLocalId = originalId,
                )
            }
        }
        // 取消例外并入主事件 EXDATE 后再返回，条数与实际导出一致。
        return ExportResult(Ics.mergeCancelledExceptions(events), truncated)
    }

    /**
     * 旧导出入口（兼容保留）：失败回空列表。新调用方请用
     * [queryAllEventsForExportResult]，能区分失败与截断，不误报成功。
     */
    fun queryAllEventsForExport(): List<IcsEvent> = try {
        queryAllEventsForExportResult().events
    } catch (_: Exception) {
        emptyList()
    }

    /** 导入结果：成功/跳过（重复）/失败条数。 */
    data class ImportResult(val imported: Int, val skipped: Int, val failed: Int)

    /**
     * 导入 ics 事件到指定日历。去重只与目标日历内已有事件比对：
     * 主事件按 UID 或「标题 trim + 开始 + 结束 + 地点 trim」去重；
     * 带 RECURRENCE-ID 的例外实例按 Provider 例外机制导入
     * （ORIGINAL_ID 指向同 UID 主事件 + ORIGINAL_INSTANCE_TIME），
     * 不被 UID 去重跳过，同例外已存在则跳过；找不到主事件时按普通事件导入。
     * 重复导入同一文件不会翻倍。RRULE/RDATE/EXDATE 原样写入；
     * 主事件因重复被跳过时，文件里的 EXDATE 仍合并进已有主事件，
     * 取消例外（STATUS:CANCELLED）转已有主事件 EXDATE，不落成事件行。
     */
    fun importIcsEvents(events: List<IcsEvent>, calendarId: Long): ImportResult {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return ImportResult(0, 0, events.size)

        // 目标日历内已有事件的去重/关联索引。
        val existingUids = mutableSetOf<String>()
        val existingKeys = mutableSetOf<String>()
        // UID -> 主事件（行 id + 开始时刻），例外实例靠它找 ORIGINAL_ID。
        val masterByUid = mutableMapOf<String, Pair<Long, Long>>()
        // 已存在的例外：(ORIGINAL_ID, ORIGINAL_INSTANCE_TIME)。
        val existingExceptions = mutableSetOf<Pair<Long, Long>>()
        // 主事件行 id -> 现有 EXDATE（合并取消例外/文件 EXDATE 用）。
        val exdateByMasterId = mutableMapOf<Long, String?>()
        // 内容键 -> 已有主事件（行 id + EXDATE），无 UID 去重时也能并 EXDATE。
        val existingByKey = mutableMapOf<String, Pair<Long, String?>>()
        try {
            queryExistingForImport(calendarId) { row ->
                val key = importKey(row.title, row.startMillis, row.endMillis, row.location)
                existingKeys += key
                if (row.originalId != null && row.originalInstanceTime != null) {
                    existingExceptions += row.originalId to row.originalInstanceTime
                } else {
                    if (row.id !in exdateByMasterId) {
                        exdateByMasterId[row.id] = row.exdate
                    }
                    if (key !in existingByKey) {
                        existingByKey[key] = row.id to row.exdate
                    }
                    val uid = row.uid
                    if (!uid.isNullOrBlank()) {
                        existingUids += uid
                        if (uid !in masterByUid) {
                            masterByUid[uid] = row.id to row.startMillis
                        }
                    }
                }
            }
        } catch (_: SecurityException) {
            return ImportResult(0, 0, events.size)
        }
        // 个别 ROM 列不全时 queryExistingForImport 已降级重试；
        // 仍查不到就按无已有事件继续导入（与旧行为一致，不整表失败）。

        var imported = 0
        var skipped = 0
        var failed = 0

        // 先导主事件、后导例外实例、最后处理取消例外（并 EXDATE）：
        // 文件里例外排在主事件前面也能找到关联。解析层已把同文件内的
        // 取消例外并入主事件 EXDATE，这里处理的是主事件只在库里、
        // 或调用方直接传入的取消行。
        val ordered = events.filter { it.recurrenceIdMillis == null && !it.cancelled } +
            events.filter { it.recurrenceIdMillis != null && !it.cancelled } +
            events.filter { it.cancelled }
        for (event in ordered) {
            if (event.cancelled) {
                val recurrenceId = event.recurrenceIdMillis
                val master = if (recurrenceId != null) {
                    event.uid?.let { masterByUid[it] }
                } else {
                    null
                }
                if (recurrenceId == null || master == null) {
                    // 整条取消/找不到主事件：跳过，绝不落成正常事件。
                    skipped++
                    continue
                }
                val mergedExdate = Ics.mergeExdateValues(
                    exdateByMasterId[master.first],
                    Ics.exdateToken(recurrenceId, event.allDay),
                )
                when {
                    mergedExdate == exdateByMasterId[master.first] -> skipped++
                    updateExdate(master.first, mergedExdate) -> {
                        imported++
                        exdateByMasterId[master.first] = mergedExdate
                    }
                    else -> failed++
                }
                continue
            }
            val draft = event.toDraft(calendarId)
            val key = importKey(
                event.title,
                draft.startMillis(),
                draft.endMillis(),
                event.location,
            )
            val recurrenceId = event.recurrenceIdMillis
            val master = if (recurrenceId != null) {
                event.uid?.let { masterByUid[it] }
            } else {
                null
            }
            if (recurrenceId != null && master != null) {
                // 例外实例：同例外已存在跳过；其余不看 UID/内容去重，
                // 标题时间与主事件相同也可能是只改了备注的例外。
                if ((master.first to recurrenceId) in existingExceptions) {
                    skipped++
                    continue
                }
                // 上次找不到主事件时按普通事件导过同一条（同 UID 行的
                // 开始时刻就是例外的新时刻且内容键相同）：视为已导入，
                // 不再补一条例外行造成重复展示。
                if (master.second == draft.startMillis() && key in existingKeys) {
                    skipped++
                    continue
                }
                // 例外行本身不带重复规则，DTEND 必须落值。
                val exceptionDraft = draft.copy(repeat = RepeatState())
                val values = exceptionDraft.toContentValues(calendarId)
                event.uid?.let { values.put(CalendarContract.Events.UID_2445, it) }
                values.put(CalendarContract.Events.ORIGINAL_ID, master.first)
                values.put(
                    CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                    recurrenceId,
                )
                values.put(
                    CalendarContract.Events.ORIGINAL_ALL_DAY,
                    if (event.allDay) 1 else 0,
                )
                val id = tryInsert(values, exceptionDraft.reminders)
                if (id == null) {
                    failed++
                } else {
                    imported++
                    existingExceptions += master.first to recurrenceId
                    existingKeys += key
                }
                continue
            }
            // 普通事件（含找不到主事件的例外实例）：UID 或内容键重复则跳过。
            // 孤儿例外不按 UID 跳过——UID 属于别处的主系列，
            // 只靠内容键防重复导入。
            val uidDuplicate = recurrenceId == null &&
                event.uid != null && event.uid in existingUids
            if (uidDuplicate || key in existingKeys) {
                // 主事件已存在被跳过时，文件里的 EXDATE 仍要并进已有
                // 主事件，否则已取消的单次会在已有系列里复活。
                if (recurrenceId == null && event.exdate != null) {
                    val existing = event.uid?.let { masterByUid[it] }
                        ?.let { it.first to exdateByMasterId[it.first] }
                        ?: existingByKey[key]
                    if (existing != null) {
                        val mergedExdate = Ics.mergeExdateValues(
                            existing.second,
                            event.exdate,
                        )
                        if (mergedExdate != existing.second &&
                            updateExdate(existing.first, mergedExdate)
                        ) {
                            exdateByMasterId[existing.first] = mergedExdate
                            if (existingByKey[key]?.first == existing.first) {
                                existingByKey[key] = existing.first to mergedExdate
                            }
                        }
                    }
                }
                skipped++
                continue
            }
            val values = draft.toContentValues(calendarId)
            event.uid?.let { values.put(CalendarContract.Events.UID_2445, it) }
            event.rdate?.let { values.put(CalendarContract.Events.RDATE, it) }
            event.exdate?.let { values.put(CalendarContract.Events.EXDATE, it) }
            val id = tryInsert(values, draft.reminders)
            if (id == null) {
                failed++
            } else {
                imported++
                existingKeys += key
                if (recurrenceId == null) {
                    // EXDATE 已随主事件写入；登记供后续取消例外合并。
                    exdateByMasterId[id] = event.exdate
                    if (key !in existingByKey) existingByKey[key] = id to event.exdate
                }
                val uid = event.uid
                if (!uid.isNullOrBlank()) {
                    existingUids += uid
                    // 孤儿例外导成的普通行不登记为主事件，
                    // 免得同批后续例外错挂到它身上。
                    if (recurrenceId == null && uid !in masterByUid) {
                        masterByUid[uid] = id to draft.startMillis()
                    }
                }
            }
        }
        return ImportResult(imported, skipped, failed)
    }

    /** 导入去重内容键：标题/地点 trim 后与起止时刻组合。 */
    private fun importKey(
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String?,
    ): String = listOf(
        title.trim(),
        startMillis.toString(),
        endMillis.toString(),
        location.orEmpty().trim(),
    ).joinToString("\u0000")

    private fun tryInsert(
        values: ContentValues,
        reminders: List<EventReminder>,
    ): Long? = try {
        insertEvent(values, reminders)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** 把合并后的 EXDATE 写回已有主事件行；成功返回 true。 */
    private fun updateExdate(eventId: Long, exdate: String?): Boolean = try {
        val uri = ContentUris.withAppendedId(
            CalendarContract.Events.CONTENT_URI,
            eventId,
        )
        val values = ContentValues().apply {
            if (exdate.isNullOrBlank()) {
                putNull(CalendarContract.Events.EXDATE)
            } else {
                put(CalendarContract.Events.EXDATE, exdate)
            }
        }
        context.contentResolver.update(uri, values, null, null) > 0
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    /** 目标日历内一行已有事件（导入去重/例外关联用）。 */
    private data class ExistingRow(
        val id: Long,
        val uid: String?,
        val title: String,
        val startMillis: Long,
        val endMillis: Long,
        val location: String?,
        val originalId: Long?,
        val originalInstanceTime: Long?,
        val exdate: String?,
    )

    /**
     * 逐行回调目标日历内未删除事件。完整列集被 ROM 拒绝时退最小列集重试
     * （例外关联降级为内容去重）；两次都失败则静默无行。
     * SecurityException 上抛，由调用方整表报失败。
     */
    private fun queryExistingForImport(
        calendarId: Long,
        onRow: (ExistingRow) -> Unit,
    ) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) throw SecurityException("未授权读取日历，无法导入去重")
        val fullProjection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.UID_2445,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.ORIGINAL_ID,
            CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Events.EXDATE,
        )
        val basicProjection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.UID_2445,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.EVENT_LOCATION,
        )
        for (projection in listOf(fullProjection, basicProjection)) {
            try {
                context.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    projection,
                    "${CalendarContract.Events.CALENDAR_ID} = ? AND " +
                        "${CalendarContract.Events.DELETED} = 0",
                    arrayOf(calendarId.toString()),
                    null,
                )?.use { cursor ->
                    fun stringOrNull(column: String): String? {
                        val index = cursor.getColumnIndex(column)
                        return if (index >= 0) cursor.getString(index) else null
                    }
                    fun longOrNull(column: String): Long? {
                        val index = cursor.getColumnIndex(column)
                        return if (index >= 0 && !cursor.isNull(index)) {
                            cursor.getLong(index)
                        } else {
                            null
                        }
                    }
                    while (cursor.moveToNext()) {
                        val startMillis =
                            longOrNull(CalendarContract.Events.DTSTART) ?: continue
                        val allDay =
                            (longOrNull(CalendarContract.Events.ALL_DAY) ?: 0L) != 0L
                        val endMillis = longOrNull(CalendarContract.Events.DTEND)
                            ?: parseDurationMillis(
                                stringOrNull(CalendarContract.Events.DURATION),
                            )?.let { startMillis + it }
                            ?: startMillis + if (allDay) 86_400_000L else 3_600_000L
                        onRow(
                            ExistingRow(
                                id = longOrNull(CalendarContract.Events._ID) ?: 0L,
                                uid = stringOrNull(CalendarContract.Events.UID_2445)
                                    ?.takeIf { it.isNotBlank() },
                                title = stringOrNull(CalendarContract.Events.TITLE)
                                    .orEmpty(),
                                startMillis = startMillis,
                                endMillis = endMillis,
                                location = stringOrNull(
                                    CalendarContract.Events.EVENT_LOCATION,
                                ),
                                originalId = longOrNull(
                                    CalendarContract.Events.ORIGINAL_ID,
                                ),
                                originalInstanceTime = longOrNull(
                                    CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                                ),
                                exdate = stringOrNull(
                                    CalendarContract.Events.EXDATE,
                                )?.takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
                return
            } catch (_: IllegalArgumentException) {
                // 换最小列集重试；已回调的行可能重复登记，
                // 去重索引是集合/先到先得，重复登记无害。
                continue
            }
        }
    }

    private companion object {
        /** 导出条数上限，超出截断并在 ExportResult 里标记。 */
        const val EXPORT_LIMIT = 5000
    }

    private fun IcsEvent.toDraft(calendarId: Long): EventDraft {
        val zone = parseZoneIdOrNull(timeZoneId) ?: ZoneId.systemDefault()
        return EventDraft(
            calendarId = calendarId,
            title = title,
            location = location,
            description = description,
            allDay = allDay,
            start = start,
            // ics 全天 DTEND 不含最后一天，草稿 end 存含当天的最后一天。
            end = if (allDay) {
                end.minusDays(1).coerceAtLeast(start)
            } else {
                end
            },
            repeat = RepeatState.parse(rrule, zone),
            reminders = reminderMinutes.map { EventReminder(it) },
            timeZoneId = timeZoneId,
        )
    }

    private fun EventDraft.toContentValues(calendarId: Long): ContentValues {
        // 按草稿时区（原事件时区优先）锚定，异时区系列不被重新锚到系统时区。
        val zone = effectiveZone()
        val start = startMillis(zone)
        val end = endMillis(zone)
        val rrule = repeat.toRrule(allDay, zone)
        return ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, title.trim())
            put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            put(CalendarContract.Events.DESCRIPTION, description.trim())
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            put(CalendarContract.Events.DTSTART, start)
            // 全天事件时区固定 UTC（Provider 约束），定时事件保留原时区。
            put(
                CalendarContract.Events.EVENT_TIMEZONE,
                if (allDay) "UTC" else zone.id,
            )
            if (rrule != null) {
                // 重复事件必须 DURATION + RRULE，DTEND 必须为空。
                putNull(CalendarContract.Events.DTEND)
                put(CalendarContract.Events.DURATION, durationString(end - start))
                put(CalendarContract.Events.RRULE, rrule)
            } else {
                put(CalendarContract.Events.DTEND, end)
                putNull(CalendarContract.Events.DURATION)
                putNull(CalendarContract.Events.RRULE)
            }
            if (color != null) {
                put(CalendarContract.Events.EVENT_COLOR, color)
            } else {
                putNull(CalendarContract.Events.EVENT_COLOR)
            }
            // 有提醒时 HAS_ALARM 必须为 1，否则系统不排闹钟。
            put(CalendarContract.Events.HAS_ALARM, if (reminders.isEmpty()) 0 else 1)
        }
    }
}
