package io.github.minglaiyo.calendar.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/**
 * 安卓预返回（Predictive Back）统一接入：所有二级页/视图切换都用它
 * 代替普通 BackHandler。手势进行中页面跟随进度缩放、向滑动方向位移、
 * 圆角渐显；松手取消回弹不返回，滑完才执行 [onBack]（脏检查/保存中
 * 拦截等原有逻辑都在 onBack 里，语义不变）。按钮返回无进度事件，
 * 直接执行 onBack。弹窗/底页/菜单是独立窗口或 Material3 组件，
 * 系统与组件自身已处理预返回，不在此重复拦截。
 * Manifest 已开 enableOnBackInvokedCallback。
 */
@Composable
fun predictiveBackModifier(
    enabled: Boolean = true,
    onBack: () -> Unit,
): Modifier {
    var progress by remember { mutableFloatStateOf(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { event ->
                progress = event.progress
                swipeEdge = event.swipeEdge
            }
            onBack()
        } catch (e: CancellationException) {
            // 手势取消：不返回，进度在 finally 回弹归零。
        } finally {
            progress = 0f
        }
    }
    return Modifier.graphicsLayer {
        val p = progress
        if (p > 0f) {
            val scale = 1f - 0.08f * p
            scaleX = scale
            scaleY = scale
            translationX = (if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f) *
                size.width * 0.12f * p
            alpha = 1f - 0.2f * p
            clip = true
            shape = RoundedCornerShape((28f * p).dp)
        }
    }
}
