package com.dhuers.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.dhuers.app.data.local.ScheduleCache
import com.dhuers.app.data.local.SettingsStore
import com.dhuers.app.data.local.mergedCourses

/**
 * 开机 / 应用更新后尝试恢复常驻通知服务。
 *
 * 注意：targetSdk 35 起，BOOT_COMPLETED 不允许启动 specialUse 类型的前台服务，
 * 系统会抛 ForegroundServiceStartNotAllowedException。所以这里必须用
 * runCatching 吞掉异常 —— 失败不影响功能，用户下次打开 App 时
 * [com.dhuers.app.TimetableApp.onCreate] 会重新把服务拉起来。
 *
 * 之所以仍然保留这个 Receiver：在允许的场景（低版本系统、或厂商豁免）
 * 能多恢复一次，成本只是一次空调用。
 */
class ClassNoticeBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                val ok = runCatching {
                    val app = context.applicationContext
                    val settings = kotlinx.coroutines.runBlocking {
                        SettingsStore(app).first()
                    }
                    if (!settings.classReminderEnabled) return@runCatching false
                    // 手动添加的课程也要能触发开机恢复，否则重启后就静默失效；
                    // 同时必须套停课 / 调课规则 —— 否则「全周停课」时开机还会把服务拉起来。
                    val courses = com.dhuers.app.data.local.EffectiveCourses
                        .forWeek(app, settings)
                    if (courses.isEmpty()) return@runCatching false
                    ClassNoticeService.start(app)
                    true
                }.getOrElse { e ->
                    Log.d(TAG, "开机恢复常驻通知失败（系统限制），等下次打开 App：${e.javaClass.simpleName}")
                    false
                }
                Log.d(TAG, "onReceive action=${intent.action} restored=$ok")
            }
        }
    }

    private companion object {
        const val TAG = "ClassNoticeBoot"
    }
}
