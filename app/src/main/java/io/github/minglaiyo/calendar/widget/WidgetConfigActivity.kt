package io.github.minglaiyo.calendar.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.minglaiyo.calendar.data.CalendarInfo
import io.github.minglaiyo.calendar.data.CalendarRepository
import io.github.minglaiyo.calendar.data.SettingsStore
import io.github.minglaiyo.calendar.data.SpecialDayRepository
import io.github.minglaiyo.calendar.domain.SpecialDay
import io.github.minglaiyo.calendar.domain.SpecialKind
import io.github.minglaiyo.calendar.domain.SpecialDays
import io.github.minglaiyo.calendar.ui.theme.MotoCalendarTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 添加小部件时由桌面调起的配置页：日历筛选、不透明度、样式模板。
 * 配置按 appWidgetId 落盘，桌面移除实例后由 [BaseWidgetProvider.onDeleted] 清理。
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SettingsStore.load(this)
        val widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        // 用户按返回键直接离开时桌面会撤掉这次添加，先给 CANCELED。
        setResult(
            RESULT_CANCELED,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContent {
            val settings by SettingsStore.state.collectAsState()
            MotoCalendarTheme(settings = settings) {
                ConfigPage(
                    widgetId = widgetId,
                    onDone = {
                        WidgetUpdater.refreshAll(applicationContext)
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(
                                AppWidgetManager.EXTRA_APPWIDGET_ID,
                                widgetId,
                            ),
                        )
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun ConfigPage(widgetId: Int, onDone: () -> Unit) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(WidgetConfigStore.load(context, widgetId)) }
    var calendars by remember { mutableStateOf(emptyList<CalendarInfo>()) }
    var specialDays by remember { mutableStateOf(emptyList<SpecialDay>()) }
    // 重要日子小部件多一段选日子；按 provider 类名识别实例类型。
    val isImportantDay = remember {
        try {
            AppWidgetManager.getInstance(context)
                .getAppWidgetInfo(widgetId)?.provider?.className ==
                ImportantDayWidgetProvider::class.java.name
        } catch (_: Exception) {
            false
        }
    }
    LaunchedEffect(Unit) {
        calendars = withContext(Dispatchers.IO) {
            try {
                CalendarRepository(context.applicationContext).queryCalendars()
            } catch (_: Exception) {
                emptyList()
            }
        }
        if (isImportantDay) {
            specialDays = withContext(Dispatchers.IO) {
                try {
                    SpecialDayRepository(context.applicationContext).load()
                        .filter { it.kind != SpecialKind.REMINDER }
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Text(
                "小部件设置",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isImportantDay) {
                    item { SectionTitle("盯哪一个日子") }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "自动（最近一条）",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    Switch(
                                        checked = config.specialDayId == null,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                config = config.copy(specialDayId = null)
                                            }
                                        },
                                    )
                                }
                                if (specialDays.isEmpty()) {
                                    Text(
                                        "暂无倒计时/生日/纪念日，先在主应用添加。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                specialDays.forEach { day ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                day.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                            Text(
                                                SpecialDays.kindLabel(day.kind),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                        Switch(
                                            checked = config.specialDayId == day.id,
                                            onCheckedChange = { checked ->
                                                config = config.copy(
                                                    specialDayId = if (checked) {
                                                        day.id
                                                    } else {
                                                        null
                                                    },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item { SectionTitle("样式模板") }
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WidgetStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = config.style == style,
                                        onClick = { config = config.copy(style = style) },
                                        label = { Text(style.label) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            LabelSwitch(
                                "使用日程颜色",
                                "彩色卡片按日历/事件自身颜色染色",
                                config.colorful,
                            ) { config = config.copy(colorful = it) }
                        }
                    }
                }
                item { SectionTitle("背景不透明度") }
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("${config.alpha}%", style = MaterialTheme.typography.bodyMedium)
                            Slider(
                                value = config.alpha.toFloat(),
                                onValueChange = { config = config.copy(alpha = it.toInt()) },
                                valueRange = 20f..100f,
                                steps = 15,
                            )
                            Text(
                                "壁纸对比度不同时可自行调节，作用于整个小部件。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item { SectionTitle("显示哪些日历") }
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            LabelSwitch("全部日历", "跟随应用内日历可见性设置", config.allCalendars) {
                                config = config.copy(allCalendars = it)
                            }
                            if (!config.allCalendars) {
                                if (calendars.isEmpty()) {
                                    Text(
                                        "未读取到日历，请先在主应用授权日历权限。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                calendars.forEach { calendar ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    calendar.color?.let { Color(it) }
                                                        ?: MaterialTheme.colorScheme.primary,
                                                ),
                                        )
                                        Spacer(Modifier.size(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                calendar.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                            calendar.accountName?.let {
                                                Text(
                                                    it,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = calendar.id in config.calendarIds,
                                            onCheckedChange = { checked ->
                                                config = config.copy(
                                                    calendarIds = if (checked) {
                                                        config.calendarIds + calendar.id
                                                    } else {
                                                        config.calendarIds - calendar.id
                                                    },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Button(
                onClick = {
                    WidgetConfigStore.save(context, widgetId, config)
                    onDone()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
            ) { Text("完成") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun LabelSwitch(
    label: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
