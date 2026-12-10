package com.dhuers.app.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dhuers.app.MainActivity
import com.dhuers.app.R
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.PeriodTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 上课提醒的「通知」实现（不依赖 AlarmManager / 精确闹钟）。
 *
 * 之所以重做：1.5.3 用 setExactAndAllowWhileIdle 排闹钟，要求
 * SCHEDULE_EXACT_ALARM 权限；未授权时退化成非精确 set()，会被系统
 * 批量合并、延迟几分钟到几十分钟不等，「课前 10 分钟」实际误差不可控。
 *
 * 现在改为：一个前台服务持有一条常驻通知，每 30 秒按当前时刻重算一次，
 * 直接把「下一节课 / 正在上课 / 即将上课」写在通知栏里。到点靠通知本身
 * 变化来提示，不再往系统闹钟队列里塞任何东西。
 *
 * 状态机（[Kind]）：
 *  - BEFORE   距上课 <= advance 分钟：切高亮通道，走 heads-up + 振动
 *  - ONGOING  正在上课：显示进度条与剩余分钟
 *  - NEXT     今天还有课但还早：普通优先级，静默更新
 *  - IDLE     今天没课：显示下一节课是周几（无未来课程则不显示通知）
 */
object ClassNotice {

    /** 常驻通知通道：低打扰，静默更新 */
    const val CHANNEL_STANDBY = "class_notice_standby"

    /** 到点提醒通道：heads-up + 振动 */
    const val CHANNEL_ALERT = "class_notice_alert"

    const val NOTIFICATION_ID = 8401

    /** 前台服务通知 ID，与常驻通知合并成同一条，避免通知栏出现两条 */
    const val FOREGROUND_ID = NOTIFICATION_ID

    enum class Kind { BEFORE, ONGOING, NEXT, IDLE }

    /**
     * 一条通知要展示的全部内容，与 Android API 解耦，便于离线单测。
     *
     * @param alert true 表示这一条应该走高亮通道（已进入课前窗口或刚上课）
     * @param progress 0f..1f，仅在 [Kind.ONGOING] 时非空，用于进度条
     */
    data class State(
        val kind: Kind,
        val title: String,
        val body: String,
        val bigText: String,
        val alert: Boolean,
        val progress: Float? = null,
        val remainingMinutes: Long = 0L,
    )

    // ------------------------------------------------------------------ 通道

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_STANDBY) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STANDBY,
                    "课程通知",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "常驻显示下一节课与上课进度，不打扰"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                },
            )
        }

        if (manager.getNotificationChannel(CHANNEL_ALERT) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERT,
                    "上课提醒",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "课前提醒与上课时刻提醒"
                    enableVibration(true)
                    setShowBadge(true)
                },
            )
        }
    }

    // ------------------------------------------------------------------ 计算

    /**
     * 学期起始日。
     *
     * 这里修掉了 1.5.3 的一个硬伤：`termStartEpochDay` 只在「自动模式 + 手动选过」
     * 时才写入 DataStore，绝大多数装机状态里它是 0。旧代码 `?: return` 直接放弃排程，
     * 导致一条提醒都不生成。现在改成用 lastXnm/lastTerm 或校历规则兜底推算。
     */
    fun resolveTermStart(settings: AppSettings): LocalDate {
        if (settings.termStartEpochDay > 0L) {
            return LocalDate.ofEpochDay(settings.termStartEpochDay)
        }
        val auto = TermCalculator.autoTerm()
        val xnm = settings.lastXnm.takeIf { it > 0 } ?: auto.xnm
        val term = settings.lastTerm.takeIf { it > 0 } ?: auto.term
        return TermCalculator.defaultTermStart(xnm, term)
    }

    /** 指定日期处于第几周；低于 1 夹到 1，方便跨假期时仍能算出合理的展示 */
    fun weekOf(termStart: LocalDate, day: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(termStart, day)
        if (days < 0) return 1
        return (days / 7).toInt() + 1
    }

    /** 某天该上的课，已按开始节次排序，并过滤隐藏课程与不覆盖当周的课 */
    fun coursesOn(
        courses: List<CourseBlock>,
        settings: AppSettings,
        day: LocalDate,
    ): List<CourseBlock> {
        val termStart = resolveTermStart(settings)
        val week = weekOf(termStart, day)
        if (week > settings.termWeeks.coerceAtLeast(1)) return emptyList()
        val hidden = settings.hiddenCourses
        return courses
            .filter {
                it.dayOfWeek == day.dayOfWeek.value &&
                    week in it.weeks &&
                    it.stableKey !in hidden
            }
            .sortedBy { it.startPeriod }
    }

    /**
     * 按「现在」算出通知内容。返回 null 表示没有任何可展示的内容，
     * 此时服务应把通知撤下（而不是留一条空壳）。
     *
     * @param now 本地墙上时间；测试时传入固定值
     */
    fun compute(
        now: LocalDateTime,
        courses: List<CourseBlock>,
        pts: List<PeriodTime>,
        settings: AppSettings,
    ): State? {
        if (courses.isEmpty() || pts.isEmpty()) return null

        val advance = settings.classReminderAdvanceMinutes.coerceIn(0, 120).toLong()
        val today = now.toLocalDate()
        val todayCourses = coursesOn(courses, settings, today)

        fun startOf(c: CourseBlock): LocalDateTime? =
            pts.getOrNull(c.startPeriod - 1)
                ?.let { today.atTime(it.startHour, it.startMinute) }

        fun endOf(c: CourseBlock): LocalDateTime? {
            val endPt = pts.getOrNull(c.endPeriod - 1) ?: pts.getOrNull(c.startPeriod - 1)
            return endPt?.let { today.atTime(it.endHour, it.endMinute) }
        }

        // 1) 正在上的课（同一时刻可能有多门，取最早开始的那门）
        val ongoing = todayCourses.firstOrNull { c ->
            val s = startOf(c) ?: return@firstOrNull false
            val e = endOf(c) ?: return@firstOrNull false
            !now.isBefore(s) && now.isBefore(e)
        }
        if (ongoing != null) {
            val s = startOf(ongoing)
            val e = endOf(ongoing)
            if (s != null && e != null) {
                val total = ChronoUnit.MINUTES.between(s, e).coerceAtLeast(1)
                val passed = ChronoUnit.MINUTES.between(s, now).coerceIn(0, total)
                val left = total - passed
                return State(
                    kind = Kind.ONGOING,
                    title = "正在上课 · ${ongoing.name}",
                    body = "${ongoing.place.ifBlank { "地点待定" }} · 还剩 $left 分钟",
                    bigText = buildDetail(ongoing, s, e) + "\n已过 $passed 分钟，共 $total 分钟",
                    alert = passed <= 1L,
                    progress = (passed.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                    remainingMinutes = left,
                )
            }
        }

        // 2) 今天还没开始的课里最近的一节
        val upcoming = todayCourses
            .mapNotNull { c -> startOf(c)?.let { c to it } }
            .filter { it.second.isAfter(now) }
            .minByOrNull { it.second }

        if (upcoming != null) {
            val (course, startAt) = upcoming
            val endAt = endOf(course) ?: startAt
            val untilStart = ChronoUnit.MINUTES.between(now, startAt)
            val isBeforeWindow = settings.classReminderBefore && advance > 0 && untilStart <= advance
            return State(
                kind = if (isBeforeWindow) Kind.BEFORE else Kind.NEXT,
                title = if (isBeforeWindow) {
                    "即将上课 · $untilStart 分钟后"
                } else {
                    "下一节 · ${course.name}"
                },
                body = listOfNotNull(
                    startAt.toLocalTime().let { "%02d:%02d".format(it.hour, it.minute) },
                    course.place.takeIf { it.isNotBlank() },
                    "还有 $untilStart 分钟",
                ).joinToString(" · "),
                bigText = buildDetail(course, startAt, endAt),
                alert = isBeforeWindow,
                remainingMinutes = untilStart,
            )
        }

        // 3) 今天没课了：往后找 7 天内的下一节
        val next = (1..7).firstNotNullOfOrNull { offset ->
            val day = today.plusDays(offset.toLong())
            val list = coursesOn(courses, settings, day)
            list.firstOrNull()?.let { day to it }
        }
        if (next == null) return null

        val (day, course) = next
        val dayLabel = weekdayLabel(day.dayOfWeek.value)
        val startPt = pts.getOrNull(course.startPeriod - 1)
        val timeText = startPt?.let { "%02d:%02d".format(it.startHour, it.startMinute) } ?: ""
        return State(
            kind = Kind.IDLE,
            title = "今天没有课了",
            body = listOfNotNull(
                "$dayLabel $timeText",
                course.name,
                course.place.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            bigText = "$dayLabel $timeText · ${course.name}" +
                course.place.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty(),
            alert = false,
        )
    }

    private fun buildDetail(course: CourseBlock, start: LocalDateTime, end: LocalDateTime): String {
        val time = "%02d:%02d–%02d:%02d".format(
            start.hour, start.minute, end.hour, end.minute,
        )
        return listOfNotNull(
            course.name,
            time,
            course.place.takeIf { it.isNotBlank() },
            course.teacher.takeIf { it.isNotBlank() },
        ).joinToString("\n")
    }

    private fun weekdayLabel(value: Int): String = when (value) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> ""
    }

    // ------------------------------------------------------------------ 构建

    /** 把 [State] 组装成一条通知；[ongoing] 决定是否用前台服务形态 */
    fun buildNotification(context: Context, state: State, ongoing: Boolean): Notification {
        ensureChannels(context)

        val channel = if (state.alert) CHANNEL_ALERT else CHANNEL_STANDBY

        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(state.title)
            .setContentText(state.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(state.bigText))
            .setContentIntent(contentIntent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(!state.alert)
            .setShowWhen(false)
            .setOngoing(ongoing)
            .setAutoCancel(false)

        if (state.alert) {
            builder.setPriority(NotificationCompat.PRIORITY_HIGH)
        } else {
            builder.setPriority(NotificationCompat.PRIORITY_LOW)
            builder.setSilent(true)
        }

        // 进度条只在「正在上课」时出现，其他状态显式清掉，避免残影
        val progress = state.progress
        if (state.kind == Kind.ONGOING && progress != null) {
            builder.setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
            builder.setSubText("${state.remainingMinutes} 分钟后下课")
        }

        return builder.build()
    }
}
