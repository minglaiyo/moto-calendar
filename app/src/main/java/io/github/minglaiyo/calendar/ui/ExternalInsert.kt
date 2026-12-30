package io.github.minglaiyo.calendar.ui

import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 第三方 App 通过 ACTION_INSERT 传进来的新建预填信息。
 * MainActivity 解析 intent 后投递到状态流，首页收集并消费一次；
 * 用 StateFlow 而非裸变量，App 已在后台、走 onNewIntent 复用实例时也能触发。
 */
data class InsertPrefill(
    val date: LocalDate? = null,
    val hour: Int? = null,
    val allDay: Boolean = false,
    val title: String = "",
    val endMillis: Long? = null,
)

/** 月相小部件点击直达今日黄历：MainActivity 投递，首页消费一次。 */
object AlmanacOpenRequest {
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    fun offer() {
        _pending.value = true
    }

    fun consume() {
        _pending.value = false
    }
}

object ExternalInsert {
    private val _pending = MutableStateFlow<InsertPrefill?>(null)
    val pending: StateFlow<InsertPrefill?> = _pending.asStateFlow()

    fun offer(value: InsertPrefill) {
        _pending.value = value
    }

    fun consume() {
        _pending.value = null
    }
}
