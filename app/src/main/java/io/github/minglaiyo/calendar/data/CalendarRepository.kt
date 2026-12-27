package io.github.minglaiyo.calendar.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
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

/**
 * 只读系统 CalendarProvider（阶段 0）。用 Instances 查询，
 * 重复事件由系统展开，不自己算 RRULE。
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
        ) {
            return emptyList()
        }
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
}
