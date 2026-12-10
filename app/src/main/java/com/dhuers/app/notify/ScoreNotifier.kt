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
import com.dhuers.app.data.UrpRepository

/**
 * 成绩更新通知。
 *
 * 与 XuexitongNotifier 同一套写法（通道、权限检查、PendingIntent 跳转），
 * 保持项目里通知风格一致。
 */
object ScoreNotifier {

    const val CHANNEL_ID = "score_updates"
    const val ACTION_OPEN_SCORES = "com.dhuers.app.OPEN_SCORES"
    private const val NOTIFICATION_ID = 7301
    private const val REQUEST_CODE = 7302

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "成绩更新",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "教务系统发布新成绩时提醒"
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
     * 推送「发现新成绩」。
     *
     * @param added 本次新增的成绩条目
     */
    fun notifyNewScores(context: Context, added: List<UrpRepository.ScoreItem>) {
        if (added.isEmpty() || !canNotify(context)) return
        ensureChannel(context)

        val title = if (added.size == 1) {
            "出成绩了 · ${added.first().course.ifBlank { "新成绩" }}"
        } else {
            "出成绩了 · ${added.size} 门新课"
        }

        // 正文：单条显示「课名 成绩」，多条逐行列出（最多 5 条）
        val text = if (added.size == 1) {
            val s = added.first()
            listOfNotNull(
                s.course.ifBlank { "未知课程" },
                s.score.takeIf { it.isNotBlank() }?.let { "$it 分" },
                s.credit.takeIf { it.isNotBlank() }?.let { "$it 学分" },
            ).joinToString(" · ")
        } else {
            added.take(5).joinToString("\n") { s ->
                "· ${s.course.ifBlank { "未知课程" }}  ${s.score}"
            } + if (added.size > 5) "\n… 另有 ${added.size - 5} 门" else ""
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SCORES
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    /**
     * 通用入口：梧州那套不产出 URP 的 ScoreItem，直接给文本行。
     * 通知 id 单独一个，避免和 URP 的成绩通知互相覆盖。
     */
    fun notifyScoreLines(context: Context, lines: List<String>) {
        if (lines.isEmpty() || !canNotify(context)) return
        ensureChannel(context)

        val title = if (lines.size == 1) {
            "出成绩了 · ${lines.first().substringBefore("  ").ifBlank { "新成绩" }}"
        } else {
            "出成绩了 · ${lines.size} 条变化"
        }
        val text = lines.take(5).joinToString("\n") { "· $it" } +
            if (lines.size > 5) "\n… 另有 ${lines.size - 5} 条" else ""

        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SCORES
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            REQUEST_CODE + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID + 1, notification)
        }
    }

    /** 轮询连续失败时提示一次（低频，避免打扰）。 */
    fun notifyPollBroken(context: Context, reason: String) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SCORES
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context, REQUEST_CODE + 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle("成绩轮询已暂停")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID + 1, n)
        }
    }
}
