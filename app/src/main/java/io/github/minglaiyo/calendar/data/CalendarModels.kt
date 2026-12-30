package io.github.minglaiyo.calendar.data

import android.provider.CalendarContract
import io.github.minglaiyo.calendar.domain.EventDraft
import io.github.minglaiyo.calendar.domain.EventReminder
import io.github.minglaiyo.calendar.domain.RepeatState
import io.github.minglaiyo.calendar.domain.parseZoneIdOrNull
import java.time.Instant
import java.time.LocalDate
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
    /** 所属日历 id（Instances.CALENDAR_ID）；小部件按实例筛选日历时用。 */
    val calendarId: Long? = null,
) {
    /**
     * 事件覆盖的公历日期（跨天展开；结束恰在午夜不占次日）。
     * 给了查询窗口 [windowStart]..[windowEnd]（含）就按窗口裁剪，
     * 超过 61 天的长事件在窗口内不再被截断；调用方应传自己查询
     * Instances 时用的窗口。无窗口时展开全程，仅以
     * [MAX_UNWINDOWED_SPAN_DAYS] 防异常数据的超长跨度把列表撑爆
     * （重复实例本身已由查询窗口展开，不会无限）。
     */
    fun dates(
        zone: ZoneId = ZoneId.systemDefault(),
        windowStart: LocalDate? = null,
        windowEnd: LocalDate? = null,
    ): List<LocalDate> {
        val effectiveZone = if (allDay) ZoneOffset.UTC else zone
        val start = Instant.ofEpochMilli(beginMillis).atZone(effectiveZone).toLocalDate()
        var end = Instant.ofEpochMilli(endMillis).atZone(effectiveZone).toLocalDate()
        val endTime = Instant.ofEpochMilli(endMillis).atZone(effectiveZone).toLocalTime()
        if (end.isAfter(start) && endTime == java.time.LocalTime.MIDNIGHT) {
            end = end.minusDays(1)
        }
        if (end.isBefore(start)) end = start
        val from = maxOf(start, windowStart ?: start)
        val to = minOf(
            end,
            windowEnd ?: minOf(end, start.plusDays(MAX_UNWINDOWED_SPAN_DAYS)),
        )
        if (to.isBefore(from)) return emptyList()
        return generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .toList()
    }

    private companion object {
        /** 无查询窗口时的展开安全上限（约 10 年），正常长事件不受影响。 */
        const val MAX_UNWINDOWED_SPAN_DAYS = 3660L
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
    /** 非 null = 本行本身是某系列的例外实例（仅此次改过的那次）。 */
    val originalId: Long? = null,
    val originalInstanceMillis: Long? = null,
    val originalAllDay: Boolean = false,
) {
    val canModify: Boolean get() = calendar?.canModify == true
    val isExceptionInstance: Boolean get() = originalId != null

    /**
     * 转编辑草稿。[singleInstance] 为 true 时按被点实例的起止生成
     * 仅此次草稿（重复清空、带例外定位信息）；例外实例本身直接编辑该行。
     */
    fun toDraft(
        zone: ZoneId = ZoneId.systemDefault(),
        singleInstance: Boolean = false,
        instanceBeginMillis: Long = startMillis,
        instanceEndMillis: Long = endMillis,
    ): EventDraft {
        // 定时事件按原时区读墙钟时间，保存时也按原时区写回，不重新锚定。
        val effectiveZone = if (allDay) {
            ZoneOffset.UTC
        } else {
            parseZoneIdOrNull(timeZoneId) ?: zone
        }
        val draftStartMillis = if (singleInstance) instanceBeginMillis else startMillis
        val draftEndMillis = if (singleInstance) instanceEndMillis else endMillis
        val start = Instant.ofEpochMilli(draftStartMillis)
            .atZone(effectiveZone).toLocalDateTime()
        val end = Instant.ofEpochMilli(draftEndMillis)
            .atZone(effectiveZone).toLocalDateTime()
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
            repeat = if (singleInstance) RepeatState() else repeat,
            reminders = reminders,
            color = color,
            timeZoneId = timeZoneId,
            // 仅此次草稿时间可改（改的就是这一次）；系列草稿保持复杂锁定。
            recurrenceLocked = hasComplexRecurrence && !singleInstance &&
                !isExceptionInstance,
            originalEventId = if (singleInstance && !isExceptionInstance) {
                eventId
            } else {
                null
            },
            originalInstanceMillis = if (singleInstance && !isExceptionInstance) {
                instanceBeginMillis
            } else {
                null
            },
            originalAllDay = allDay,
        )
    }
}
