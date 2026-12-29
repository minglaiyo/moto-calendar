package io.github.minglaiyo.calendar.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.OperationApplicationException
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.RemoteException
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.IcsEvent
import io.github.minglaiyo.calendar.domain.SearchQuery
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.RepeatState
import io.github.minglaiyo.calendar.domain.durationString
import io.github.minglaiyo.calendar.domain.parseDurationMillis
import io.github.minglaiyo.calendar.domain.parseZoneIdOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** 系统日历里的一条事件实例（重复事件已由 Instances 展开）。 */
data class CalendarEvent(
    val eventId: Long,
    val title: String,
    val beginMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val location: String?,
    /** 备注（搜索用；列表查询一并带回，个别 ROM 不返回该列时为 null）。 */
    val description: String? = null,
    /** 事件颜色（ARGB），系统未给时为 null，UI 用主题色兜底。 */
    val color: Int?,
) {
    /** 事件覆盖的公历日期（跨天展开；结束恰在午夜不占次日）。 */
    fun dates(zone: ZoneId = ZoneId.systemDefault()): List<LocalDate> {
        val effectiveZone = if (allDay) ZoneOffset.UTC else zone
        val start = Instant.ofEpochMilli(beginMillis).atZone(effectiveZone).toLocalDate()
        var end = Instant.ofEpochMilli(endMillis).atZone(effectiveZone).toLocalDate()
        val endTime = Instant.ofEpochMilli(endMillis).atZone(effectiveZone).toLocalTime()
        if (end.isAfter(start) && endTime == java.time.LocalTime.MIDNIGHT) {
            end = end.minusDays(1)
        }
        if (end.isBefore(start)) end = start
        // 超长事件封顶展开，避免议程被一条事件刷屏。
        val cappedEnd = minOf(end, start.plusDays(61))
        return generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(cappedEnd) }
            .toList()
    }
}

/** 一个系统日历账号下的日历（编辑器里选归属用）。 */
data class CalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String?,
    val color: Int?,
    val visible: Boolean,
    val syncEvents: Boolean,
    val accessLevel: Int,
    val isPrimary: Boolean,
) {
    /** 能否往这个日历新建事件（CONTRIBUTOR 及以上）。 */
    val canCreate: Boolean
        get() = accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR

    /** 能否改/删这个日历里已有的事件（EDITOR 及以上）。 */
    val canModify: Boolean
        get() = accessLevel >= CalendarContract.Calendars.CAL_ACCESS_EDITOR
}

/**
 * 事件参会人（只读展示，不做邀请与回复）。
 * [status] 为 CalendarContract.Attendees.ATTENDEE_STATUS_* 的原始值。
 */
data class EventAttendee(
    val name: String?,
    val email: String?,
    val status: Int,
)

/** 事件详情（Events 原始行，重复事件是整个系列）。 */
data class EventDetail(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String?,
    val description: String?,
    val allDay: Boolean,
    val startMillis: Long,
    val endMillis: Long,
    val timeZoneId: String?,
    val repeat: RepeatState,
    /** 提醒（提前量+方式），按提前量升序。 */
    val reminders: List<EventReminder>,
    val color: Int?,
    val calendar: CalendarInfo?,
    /** RDATE/EXDATE/例外实例等复杂结构：锁定重复编辑，避免改坏系列。 */
    val hasComplexRecurrence: Boolean = false,
    /** 参会人（只读）；无参会人或 Provider 不给该表时为空。 */
    val attendees: List<EventAttendee> = emptyList(),
) {
    val canModify: Boolean get() = calendar?.canModify == true

    fun toDraft(zone: ZoneId = ZoneId.systemDefault()): EventDraft {
        // 定时事件按原时区读墙钟时间，保存时也按原时区写回，不重新锚定。
        val effectiveZone = if (allDay) {
            ZoneOffset.UTC
        } else {
            parseZoneIdOrNull(timeZoneId) ?: zone
        }
        val start = Instant.ofEpochMilli(startMillis).atZone(effectiveZone).toLocalDateTime()
        val end = Instant.ofEpochMilli(endMillis).atZone(effectiveZone).toLocalDateTime()
        return EventDraft(
            eventId = eventId,
            calendarId = calendarId,
            title = title,
            location = location.orEmpty(),
            description = description.orEmpty(),
            allDay = allDay,
            start = start,
            // 全天 DTEND 不含最后一天，草稿里 end 存含当天的最后一天。
            end = if (allDay) end.minusDays(1).coerceAtLeast(start) else end,
            repeat = repeat,
            reminders = reminders,
            color = color,
            timeZoneId = timeZoneId,
            recurrenceLocked = hasComplexRecurrence,
        )
    }
}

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

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.EVENT_COLOR,
            CalendarContract.Instances.DESCRIPTION,
        )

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
                // 地点/颜色是可选列：个别 ROM 的 Provider 不返回时降级为 null，
                // 不要因为一列缺失把整表事件丢掉。
                val locationIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val colorIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.EVENT_COLOR)
                val descriptionIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                while (cursor.moveToNext()) {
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
                        // 未设事件颜色时不少 Provider 回 0 而不是 NULL，
                        // 0 是全透明色，直接用会让圆点/色条隐形。
                        description = if (descriptionIndex >= 0) {
                            cursor.getString(descriptionIndex)?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        },
                        color = if (colorIndex >= 0 && !cursor.isNull(colorIndex)) {
                            cursor.getInt(colorIndex).takeIf { it != 0 }
                        } else {
                            null
                        },
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            // 个别 ROM 的 CalendarProvider 列不全时降级为空，不崩。
            return emptyList()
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


    /**
     * 导出用：全部事件原始行（重复系列一条，不展开），转成 [IcsEvent]。
     * 已删除（DELETED=1）的跳过；上限 5000 条防异常数据把文件撑爆。
     */
    fun queryAllEventsForExport(): List<IcsEvent> {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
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
            CalendarContract.Events._ID,
        )
        val events = mutableListOf<IcsEvent>()
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                "${CalendarContract.Events.DELETED} = 0",
                null,
                "${CalendarContract.Events.DTSTART} ASC",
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
                while (cursor.moveToNext() && events.size < 5000) {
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
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return events
    }

    /** 导入结果：成功/跳过（重复）/失败条数。 */
    data class ImportResult(val imported: Int, val skipped: Int, val failed: Int)

    /**
     * 导入 ics 事件到指定日历。按 UID 去重（无 UID 时按标题+开始时刻），
     * 已存在的跳过，重复导入同一文件不会翻倍。RRULE/RDATE/EXDATE 原样写入。
     */
    fun importIcsEvents(events: List<IcsEvent>, calendarId: Long): ImportResult {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) return ImportResult(0, 0, events.size)
        val existingUids = mutableSetOf<String>()
        val existingKeys = mutableSetOf<String>()
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(
                    CalendarContract.Events.UID_2445,
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART,
                ),
                "${CalendarContract.Events.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                val uidIndex = cursor.getColumnIndex(CalendarContract.Events.UID_2445)
                val titleIndex = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val startIndex = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                while (cursor.moveToNext()) {
                    if (uidIndex >= 0) {
                        cursor.getString(uidIndex)?.takeIf { it.isNotBlank() }
                            ?.let { existingUids += it }
                    }
                    if (titleIndex >= 0 && startIndex >= 0 && !cursor.isNull(startIndex)) {
                        existingKeys += "${cursor.getString(titleIndex).orEmpty()}" +
                            "|${cursor.getLong(startIndex)}"
                    }
                }
            }
        } catch (_: SecurityException) {
            return ImportResult(0, 0, events.size)
        } catch (_: IllegalArgumentException) {
            // 个别 ROM 不给 UID 列时退化为标题+时刻去重，不整表失败。
        }
        var imported = 0
        var skipped = 0
        var failed = 0
        for (event in events) {
            val draft = event.toDraft(calendarId)
            val key = "${event.title}|${draft.startMillis()}"
            if ((event.uid != null && event.uid in existingUids) || key in existingKeys) {
                skipped++
                continue
            }
            val values = draft.toContentValues(calendarId)
            event.uid?.let { values.put(CalendarContract.Events.UID_2445, it) }
            event.rdate?.let { values.put(CalendarContract.Events.RDATE, it) }
            event.exdate?.let { values.put(CalendarContract.Events.EXDATE, it) }
            val id = try {
                insertEvent(values, draft.reminders)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (id == null) {
                failed++
            } else {
                imported++
                event.uid?.let { existingUids += it }
                existingKeys += key
            }
        }
        return ImportResult(imported, skipped, failed)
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
