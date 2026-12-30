package io.github.minglaiyo.calendar.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.minglaiyo.calendar.domain.reminderLabel
import io.github.minglaiyo.calendar.ui.theme.DesignTokens

/**
 * 事件详情：从议程卡片点入，显示该实例的时间；重复事件编辑/删除时
 * 先选「仅此次 / 整个系列」，已是例外实例的直接改该例外。
 * 操作在底栏（原版 event_info 底部等宽栏）。
 */
@Composable
fun EventDetailScreen(
    eventId: Long,
    instanceBeginMillis: Long,
    instanceEndMillis: Long,
    viewModel: EventViewModel,
    onBack: () -> Unit,
    onEdit: (Long, Boolean) -> Unit,
    onDeleted: () -> Unit,
    onRequestWrite: (String) -> Unit,
    writeGranted: Boolean,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var editScopeChoice by remember { mutableStateOf(false) }
    var deleteScopeChoice by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // 只认当前 eventId 的详情，旧请求结果不串页。
    val detail = state.detail?.takeIf { it.eventId == eventId }

    LaunchedEffect(eventId) { viewModel.loadDetail(eventId) }
    Scaffold(
        // 保存/删除中锁返回：始终拦截，saving 时吞掉（enabled=false 是撤拦截、会退应用）。
        modifier = predictiveBackModifier { if (!state.saving) onBack() },
        containerColor = MaterialTheme.colorScheme.background,
        // 原版 event_info：操作在底部等宽栏（编辑/分享/删除），顶栏不放操作。
        // 只读日历只留分享（原版第三格按条件隐藏同理，这里反过来隐藏编辑/删除）。
        bottomBar = {
            if (detail != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(DesignTokens.RadiusCard),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        if (detail.canModify) {
                            BottomBarAction(
                                icon = Icons.Filled.Edit,
                                label = "编辑",
                                enabled = !state.saving,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    // 先选范围再走权限：授权回来不丢「仅此次」选择。
                                    if (detail.repeat.isRepeating &&
                                        !detail.isExceptionInstance
                                    ) {
                                        editScopeChoice = true
                                    } else {
                                        onEdit(eventId, false)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        BottomBarAction(
                            icon = Icons.Filled.Share,
                            label = "分享",
                            enabled = !state.saving,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                val text = buildString {
                                    append(detail.title.ifBlank { "（无标题）" })
                                    append("\n")
                                    append(
                                        detailTimeLabel(
                                            detail,
                                            instanceBeginMillis,
                                            instanceEndMillis,
                                        ),
                                    )
                                    detail.location?.let { append("\n地点：$it") }
                                    detail.description?.let { append("\n${unescapeLiteralNewlines(it)}") }
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, detail.title)
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(
                                    Intent.createChooser(intent, "分享事件"),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (detail.canModify) {
                            BottomBarAction(
                                icon = Icons.Filled.Delete,
                                label = "删除",
                                enabled = !state.saving,
                                tint = MaterialTheme.colorScheme.error,
                                onClick = {
                                    when {
                                        !writeGranted -> onRequestWrite("delete")
                                        detail.repeat.isRepeating &&
                                            !detail.isExceptionInstance ->
                                            deleteScopeChoice = true
                                        else -> confirmDelete = true
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ScreenTopBar(title = "事件详情", onBack = onBack, backEnabled = !state.saving)
            when {
                state.loading || (detail == null && state.error == null) -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                detail == null -> Text(
                    state.error ?: "事件不存在",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
                // 原版顺序：标题/时间（headline）→ 地点 → 提醒 → 重复 → 日历/时区 → 备注，
                // 每项一张圆角卡（event_info_sub_item），底栏上方留滚动边距。
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionCard {
                        Row(
                            modifier = Modifier.padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ColorDot(detail.color ?: detail.calendar?.color, size = 16)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                detail.title.ifBlank { "（无标题）" },
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        EventInfoRow(
                            "时间",
                            detailTimeLabel(detail, instanceBeginMillis, instanceEndMillis),
                        )
                    }
                    detail.location?.let { location ->
                        SectionCard { EventInfoRow("地点", location) }
                    }
                    if (detail.reminders.isNotEmpty()) {
                        SectionCard {
                            EventInfoRow(
                                "提醒",
                                detail.reminders.joinToString("、") { reminderLabel(it) },
                            )
                        }
                    }
                    if (detail.repeat.isRepeating) {
                        SectionCard {
                            EventInfoRow("重复", detail.repeat.summary())
                        }
                    }
                    if (detail.calendar != null || !detail.canModify ||
                        (!detail.allDay && detail.timeZoneId != null)
                    ) {
                        SectionCard {
                            detail.calendar?.let { calendar ->
                                EventInfoRow(
                                    "日历",
                                    listOfNotNull(calendar.displayName, calendar.accountName)
                                        .joinToString(" · "),
                                )
                            }
                            if (!detail.allDay) {
                                detail.timeZoneId?.let { EventInfoRow("时区", it) }
                            }
                            if (!detail.canModify) {
                                EventInfoRow("权限", "只读日历，不能编辑")
                            }
                        }
                    }
                    if (detail.attendees.isNotEmpty()) {
                        SectionCard {
                            Text(
                                "参会人",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                            for (attendee in detail.attendees) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            attendee.name ?: attendee.email
                                                ?: "（未命名）",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        val email = attendee.email
                                        if (attendee.name != null && email != null &&
                                            email != attendee.name
                                        ) {
                                            Text(
                                                email,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        attendeeStatusLabel(attendee.status),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    detail.description?.let { description ->
                        SectionCard {
                            Text(
                                "备注",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            Text(
                                unescapeLiteralNewlines(description),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                    state.error?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (editScopeChoice) {
        AlertDialog(
            onDismissRequest = { editScopeChoice = false },
            title = { Text("编辑重复事件") },
            text = { Text("只修改这一次，还是修改整个系列？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        editScopeChoice = false
                        onEdit(eventId, true)
                    },
                ) { Text("仅此次") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { editScopeChoice = false }) {
                        Text("取消")
                    }
                    TextButton(
                        onClick = {
                            editScopeChoice = false
                            onEdit(eventId, false)
                        },
                    ) { Text("整个系列") }
                }
            },
        )
    }

    if (deleteScopeChoice) {
        AlertDialog(
            onDismissRequest = { deleteScopeChoice = false },
            title = { Text("删除重复事件") },
            text = { Text("只删除这一次，还是删除整个系列？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteScopeChoice = false
                        viewModel.deleteInstance(
                            eventId,
                            instanceBeginMillis,
                            detail?.allDay == true,
                            onDeleted,
                        )
                    },
                ) { Text("仅此次", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { deleteScopeChoice = false }) {
                        Text("取消")
                    }
                    TextButton(
                        onClick = {
                            deleteScopeChoice = false
                            confirmDelete = true
                        },
                    ) {
                        Text(
                            "整个系列",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
    }

    if (confirmDelete) {
        val repeating = state.detail?.repeat?.isRepeating == true
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除事件") },
            text = {
                Text(
                    if (repeating) {
                        "删除整个系列？系列的全部重复都将移除。"
                    } else {
                        "确定删除这个事件吗？"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(eventId, onDeleted)
                    },
                ) { Text(if (repeating) "删除整个系列" else "删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}
