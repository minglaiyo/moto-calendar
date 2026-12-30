package io.github.minglaiyo.calendar.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.minglaiyo.calendar.domain.AppSettings

/**
 * 自定义提醒音与循环响铃。
 *
 * Android 8+ 通知渠道一旦创建，应用就不能再改它的声音，只能在声音变化时
 * 删除并重建同名渠道（用户在系统设置里的手动覆盖会丢，故只在真正变化时重建）。
 * 循环响铃用 [Notification.FLAG_INSISTENT]：声音重复播放直到用户查看/清除通知。
 */
object ReminderSound {

    private const val PREFS_NAME = "reminder_channel_state"
    private const val KEY_PREFIX = "sound_"

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /**
     * 保证渠道存在且声音与当前设置一致；返回传入的 channelId 便于链式使用。
     */
    fun ensureChannel(
        context: Context,
        manager: NotificationManager,
        channelId: String,
        name: String,
        importance: Int,
        vibrate: Boolean,
        settings: AppSettings,
    ): String {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = KEY_PREFIX + channelId
        val sound = settings.reminderSoundUri
        val existing = manager.getNotificationChannel(channelId)
        // putString(null) 会删掉该键；用 contains 区分「系统默认」与「从未创建」。
        val recorded = if (prefs.contains(key)) prefs.getString(key, null) else null
        val needsRecreate = existing == null || !prefs.contains(key) || recorded != sound
        if (needsRecreate) {
            if (existing != null) manager.deleteNotificationChannel(channelId)
            val channel = NotificationChannel(channelId, name, importance)
            if (vibrate) {
                channel.enableVibration(true)
                channel.vibrationPattern = longArrayOf(0, 250, 150, 250)
            }
            if (sound != null) {
                channel.setSound(sound.toUri(), audioAttributes)
            }
            manager.createNotificationChannel(channel)
            prefs.edit { putString(key, sound) }
        }
        return channelId
    }

    /** 通知自身也带上声音（渠道重建前后都生效）。 */
    fun decorate(builder: NotificationCompat.Builder, settings: AppSettings) {
        settings.reminderSoundUri?.let { builder.setSound(it.toUri()) }
    }

    /** 循环响铃：build 之后给通知加 FLAG_INSIST。 */
    fun applyLoop(notification: Notification, settings: AppSettings) {
        if (settings.reminderSoundLoop) {
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
        }
    }

    /** 设置页显示当前铃声名。 */
    fun label(context: Context, settings: AppSettings): String {
        val uri = settings.reminderSoundUri ?: return "系统默认"
        return try {
            RingtoneManager.getRingtone(context, uri.toUri())?.getTitle(context)
                ?: "已选铃声"
        } catch (_: Exception) {
            "已选铃声"
        }
    }
}
