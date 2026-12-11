package com.dhuers.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dhuers.app.MainActivity
import com.dhuers.app.R
import com.dhuers.app.data.model.ChangeType
import com.dhuers.app.data.model.CourseChange

/**
 * 调课提醒。
 *
 * 触发时机：每次打开 App 刷新课表后，若检测到课程异动（被调课 / 取消 / 新增），
 * 立刻推一条通知，用户不用自己盯着课表看。
 *
 * 与 XuexitongNotifier 同一套写法（通道、权限检查、PendingIntent 跳转）。
 */
object CourseChangeNotifier {

    const val CHANNEL_ID = "course_changes"
    private const val NOTIFICATION_ID = 7401
    private const val REQUEST_CODE = 7402

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "调课提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "课程被调课、取消或新增时提醒"
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * 推送调课提醒。
     *
     * @param changes 本次检测到的异动
     * @param summary 摘要文案，如「2 节课被调课」
     */
    fun notifyChanges(context: Context, changes: List<CourseChange>, summary: String = "") {
        if (changes.isEmpty() || !canNotify(context)) return
        ensureChannel(context)

        val moved = changes.filter { it.type == ChangeType.CHANGED }
        val removed = changes.filter { it.type == ChangeType.REMOVED }
        val added = changes.filter { it.type == ChangeType.ADDED }

        val title = when {
            moved.isNotEmpty() -> "课表有调课 · ${moved.size} 节"
            removed.isNotEmpty() -> "课表有课程取消"
            else -> "课表有变化"
        }

        // 正文：调课优先，最多列 4 条，超出用「等 N 项」收尾
        val lines = ArrayList<String>(5)
        moved.take(4).forEach { lines += "· ${it.detail}" }
        if (moved.size > 4) lines += "· 另有 ${moved.size - 4} 节调课"
        if (lines.isEmpty()) {
            (removed + added).take(4).forEach { lines += "· ${it.detail}" }
        }
        val body = lines.joinToString("\n").ifBlank { summary.ifBlank { "课表已更新" } }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_schedule", true)
        }
        val pending = PendingIntent.getActivity(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull() ?: summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }
}
