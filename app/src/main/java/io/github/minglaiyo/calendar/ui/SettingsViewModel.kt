package io.github.minglaiyo.calendar.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope

/**
 * 设置页长任务（ics 导入/导出、备份恢复、节假日包）的宿主。
 * 任务跑在 viewModelScope：旋转屏幕 Activity 重建不取消，
 * 避免导入到一半被打断、只落库一部分。
 */
class SettingsViewModel : ViewModel() {
    val workScope: CoroutineScope get() = viewModelScope
}
