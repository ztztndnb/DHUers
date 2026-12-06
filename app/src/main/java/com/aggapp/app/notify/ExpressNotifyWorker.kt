package com.aggapp.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aggapp.app.di.AppGraph
import com.schedule.rachelding.R
import java.util.concurrent.TimeUnit

/**
 * 取件码巡检：每 60 分钟拉一次各平台的包裹列表，**只有出现新取件码才发通知**。
 *
 * 口径（与主人确认过）：
 *   · 只看取件码，不看「待取件数量」—— 数量先变、码后补的情况不会提前响；
 *   · 同一个码只通知一次，去重键是「平台 | 包裹 id | 取件码」；
 *   · 没有新码就静默退出，不打扰。
 *
 * 只在已经登录了至少一个平台、并且用户允许通知时才干活；否则直接返回。
 */
class ExpressNotifyWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!AppGraph.ready) return Result.success()
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return Result.success()

        val creds = AppGraph.sessionRepo.credentials.value
            .filterValues { it.token.isNotBlank() }
        if (creds.isEmpty()) return Result.success()

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 上次已通知过的码；超过 600 条就重来一次，防止无限增长
        val seen = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty().toMutableSet()
        if (seen.size > 600) seen.clear()

        val fresh = ArrayList<String>()   // "平台：取件码"

        for ((platform, cred) in creds) {
            val adapter = AppGraph.registry.adapters[platform] ?: continue
            for (page in 1..2) {
                val list = runCatching { adapter.fetchExpressList(cred, page) }.getOrNull()
                if (list.isNullOrEmpty()) break
                for (item in list) {
                    val code = item.pickupCode?.takeIf { it.isNotBlank() } ?: continue
                    val key = platform.name + "|" + item.id + "|" + code
                    if (seen.add(key)) fresh += platform.label + "：" + code
                }
            }
        }

        if (fresh.isEmpty()) return Result.success()

        notifyNewCodes(ctx, fresh)
        prefs.edit().putStringSet(KEY_SEEN, seen).apply()
        return Result.success()
    }

    private fun notifyNewCodes(ctx: Context, codes: List<String>) {
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "快递取件码",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "有新包裹取件码时提醒"
                setShowBadge(true)
            }
            manager.createNotificationChannel(ch)
        }

        val intent = Intent().apply {
            setClassName(ctx, "com.schedule.rachelding.MainActivity")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_express", true)
            data = Uri.parse("schedr://express/" + System.currentTimeMillis())
        }
        val pi = PendingIntent.getActivity(
            ctx,
            7,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val shown = codes.take(3).joinToString("\n")
        val more = if (codes.size > 3) "\n…共 ${codes.size} 个新取件码" else ""
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle("有 ${codes.size} 个新取件码")
            .setContentText(codes.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(shown + more))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFY_ID, n) }
    }

    companion object {
        private const val CHANNEL_ID = "express_pickup_code"
        private const val NOTIFY_ID = 0x5C01
        private const val PREFS = "agg_express_notify"
        private const val KEY_SEEN = "seen_codes"
        private const val WORK_NAME = "express-pickup-code-check"

        /** 注册 60 分钟一次的巡检（重复注册不会叠加，KEEP 策略）。 */
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<ExpressNotifyWorker>(60, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    req,
                )
            }
        }
    }
}
