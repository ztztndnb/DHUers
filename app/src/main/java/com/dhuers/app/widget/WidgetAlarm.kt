package com.dhuers.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dhuers.app.widget.Widget2x2Provider

/**
 * 分钟级刷新调度：
 * - 有同日倒计时/上课中 → 每分钟对齐刷新（倒计时文案随真实时间变化）
 * - 其余状态（明天/假期/无数据）→ 只在次日 00:00:30 翻转状态
 * 精确闹钟权限不可用时自动退化为非精确（桌面 Widget 分钟级足够）。
 */
object WidgetAlarm {

    const val ACTION_TICK = "com.dhuers.app.widget.ALARM_TICK"
    private const val RC_TICK = 42

    fun scheduleNext(context: Context, snap: WidgetSnapshot) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pendingIntent(context)
        am.cancel(pi)

        // 按状态分档：上课中/临近上课 → 分钟级；当天倒计时中 → 数分钟；
        // 其余静态状态（明天/假期/无数据）→ 30 分钟兜底（覆盖深浅切换、跨天、天气过期）
        val minutes = snap.status.refreshMinutes.coerceIn(1, 30)

        // ★ 对齐到整分钟边界，不能用「现在 + N 分钟」。
        //
        // 原来写 System.currentTimeMillis() + minutes * 60_000，
        // 假如 14:00:47 刷新，闹钟就落在 14:01:47。
        // 而「还剩 xx 分钟」是用 LocalTime.now() 算的：
        // 14:01:47 那一刻显示的是「14:02 减现在」，
        // 向上取整后比整点计算慢了 47 秒。
        // 每次都从「当前瞬间」算，偏差还会累积。
        //
        // 做法：先加上档位间隔，再向上对齐到整分钟，
        // 闹钟就会在 xx:xx:00 触发，与界面上的整分钟计算完全对齐。
        //
        // 注意顺序：必须先加间隔再对齐，不能先对齐到下一个整分再加 (minutes-1)。
        // 后者在 minutes=5、当前 14:00:47 时，会先跳到 14:01 再加 4 分钟得到 14:05，
        // 然后为了「对齐到 5 分钟整数倍」又推到 14:10 —— 间隔变成 9 分 13 秒。
        // 正确做法是 14:00:47 + 5 分钟 = 14:05:47，向上取整到 14:06:00，
        // 间隔 5 分 13 秒，接近档位设定。
        val nowMs = System.currentTimeMillis()
        val minuteMs = 60_000L
        // 1 分钟档特殊处理：直接取「下一个整分钟」，不再先加 60 秒。
        //   14:00:47 → 14:01:00（13 秒后），而不是 14:01:47 再取整成 14:02（73 秒后）。
        // 上课中/临近上课都是这一档，必须每分钟准点跳一次。
        // 更长档位则先加间隔再取整，避免被拉长一整分钟。
        val target = if (minutes <= 1) {
            (nowMs / minuteMs + 1) * minuteMs
        } else {
            val rawTarget = nowMs + minutes * minuteMs
            ((rawTarget + minuteMs - 1) / minuteMs) * minuteMs
        }
        try {
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RC_TICK,
            Intent(context, Widget2x2Provider::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
