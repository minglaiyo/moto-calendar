package io.github.minglaiyo.calendar.domain

/**
 * 日程时间冲突检测（本地规则版）：同一时间段重叠即算冲突。
 * 全天事件与定时事件互不冲突（日历惯例），只比较同为全天或同为定时的事件；
 * 编辑已有事件时排除自己。纯函数，便于单测。
 */
data class ConflictSlot(
    /** 系统事件 id；新建草稿为 null。 */
    val eventId: Long?,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
)

object EventConflicts {

    /** [target] 与 [candidates] 中重叠的事件，按开始时间升序；去重同一事件实例。 */
    fun find(target: ConflictSlot, candidates: List<ConflictSlot>): List<ConflictSlot> =
        candidates
            .filter { it !== target }
            .filter { it.eventId == null || it.eventId != target.eventId }
            .filter { overlaps(target, it) }
            .distinctBy { Triple(it.eventId, it.startMillis, it.endMillis) }
            .sortedBy { it.startMillis }

    fun overlaps(a: ConflictSlot, b: ConflictSlot): Boolean {
        if (a.allDay != b.allDay) return false
        if (a.endMillis <= a.startMillis || b.endMillis <= b.startMillis) return false
        return a.startMillis < b.endMillis && b.startMillis < a.endMillis
    }
}
