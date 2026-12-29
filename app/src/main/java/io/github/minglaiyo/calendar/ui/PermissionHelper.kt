package io.github.minglaiyo.calendar.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * 日历权限请求：永久拒绝后系统不再弹框，点「授权」毫无反应。
 * 用 prefs 记「请求过」区分从未请求与永久拒绝（两者 rationale 都是 false）；
 * 永久拒绝改跳系统应用设置页。
 */
object CalendarPermission {
    private const val PREFS = "calendar_permission"
    private const val KEY_REQUESTED = "requested"
    val PERMISSIONS = arrayOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
    )

    private fun activity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /** 返回 true 表示已处理（跳设置页），调用方不要再 launch 系统弹框。 */
    fun openSettingsIfPermanentlyDenied(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_REQUESTED, false)) return false
        val act = activity(context) ?: return false
        val permanentlyDenied = PERMISSIONS.any { permission ->
            ContextCompat.checkSelfPermission(context, permission) !=
                PackageManager.PERMISSION_GRANTED &&
                !ActivityCompat.shouldShowRequestPermissionRationale(act, permission)
        }
        if (!permanentlyDenied) return false
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName),
                ),
            )
        }
        return true
    }

    fun markRequested(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_REQUESTED, true).apply()
    }
}
