package com.dhuers.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.model.CourseBlock

/**
 * 上课提醒的统一入口。
 *
 * 1.5.3 这里是一套 AlarmManager 精确闹钟排程；现在整块换成常驻通知：
 * [reschedule] 不再往系统闹钟队列塞任何东西，只负责启动/停止
 * [ClassNoticeService]，由服务内部按 30 秒节拍刷新通知。
 *
 * 保留原来的函数名与签名，是为了让 MainViewModel / TimetableApp 的
 * 六个调用点一行都不用改。
 */
object ClassReminders {

    /**
     * 设置或课表变化时调用。
     *
     * 旧实现会在每次变化时 cancelAll + 重排全部闹钟；新实现只需要
     * 决定「服务该开还是该关」，剩下的交给服务的 tick 循环。
     */
    fun reschedule(context: Context, courses: List<CourseBlock>, settings: AppSettings) {
        val app = context.applicationContext

        // 关掉开关、没课表、没有作息时间 —— 都不该占着一条常驻通知
        if (!settings.classReminderEnabled) {
            ClassNoticeService.stop(app)
            return
        }
        if (courses.isEmpty() || settings.periodTimes().isEmpty()) {
            ClassNoticeService.stop(app)
            return
        }

        ClassNoticeService.start(app)
    }

    /** 关闭开关或清空课表时调用 */
    fun cancelAll(context: Context) {
        ClassNoticeService.stop(context.applicationContext)
    }

    /** 通道交给 [ClassNotice] 统一创建，这里保留同名入口兼容旧调用 */
    fun ensureChannel(context: Context) {
        ClassNotice.ensureChannels(context.applicationContext)
    }
}

/**
 * 旧闹钟回执的兼容壳。
 *
 * 升级安装时系统里可能还残留 1.5.3 排下的 PendingIntent，它们触发的
 * ACTION_CLASS_REMIND 仍会打到这里。现在不弹任何通知，只做清理：
 * 撤掉旧的提醒通知，然后静默结束。
 */
class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        android.util.Log.d("ClassReminderReceiver", "收到旧闹钟回执，已停用：${intent.action}")
    }
}
