package com.dhuers.app.data.local

import android.content.Context
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.applyAdjustments
import java.time.LocalDate

/**
 * 「本周实际要上的课」统一入口。
 *
 * ── 为什么需要这一层 ────────────────────────────────────────────────
 * 原来只有 UI（AgendaScreen / ScheduleScreen）调 applyAdjustments 处理停课与调课，
 * 三个通知链路全都只用了 mergedCourses：
 *
 *   ClassNoticeService     常驻通知「即将上课」
 *   ClassAlarm             精确闹钟
 *   ClassNoticeBootReceiver 开机重建
 *
 * 于是出现在主人截图里的那个 bug：**课已经停掉了，通知照样提示「3 分钟后上课」**，
 * 点进去课表那一格却是「已停课」占位 —— 两边口径不一致。
 *
 * ── 这一层做什么 ───────────────────────────────────────────────────
 *   ① mergedCourses：教务缓存 + 手动添加的课
 *   ② applyAdjustments：剔除本周被停课的、把调课挪到新位置
 *   ③ 只保留「不是占位」的条目 —— 占位是给 UI 点进去撤销用的，
 *      通知和闹钟不该把它们当成真课
 *
 * ── 周次口径 ───────────────────────────────────────────────────────
 * 必须与课表页完全一致：termStartEpochDay <= 0 时说明用户还没定第一周，
 * 这时周次传 0，applyAdjustments 内部会跳过 weeks 过滤（coversWeek(0) 恒 false
 * 的分支不会被命中），保持「全部课程都算本周」的旧行为，
 * 否则用户没设学期起始日就会导致所有课都被判成「本周没课」。
 */
object EffectiveCourses {

    /**
     * 当前周的周次。
     *
     * @return 0 表示无法确定（用户没设学期起始日），调用方应按「不按周过滤」处理
     */
    fun currentWeek(settings: AppSettings): Int {
        if (settings.termStartEpochDay <= 0L) return 0
        return runCatching {
            TermCalculator.weekOf(LocalDate.ofEpochDay(settings.termStartEpochDay))
        }.getOrDefault(0).coerceIn(0, settings.termWeeks)
    }

    /**
     * 取「本周真正要上」的课。
     *
     * 与 UI 的区别：UI 需要占位（让用户能点进去撤销停课），
     * 通知/闹钟只需要真课，所以这里把占位全部滤掉。
     *
     * @param week 指定周次；传 null 表示按系统当前日期自动推算
     */
    fun forWeek(
        context: Context,
        settings: AppSettings,
        week: Int? = null,
    ): List<CourseBlock> {
        val ctx = context.applicationContext

        // ① 教务缓存 + 手动添加
        val merged = mergedCourses(
            runCatching { ScheduleCache(ctx).load() }.getOrNull(),
            settings,
        )
        if (merged.isEmpty()) return emptyList()

        // ② 停课 / 调课规则
        val adjustments = runCatching {
            CourseAdjustmentStore(ctx).load()
        }.getOrDefault(emptyList())

        val w = week ?: currentWeek(settings)

        // ③ 套规则，并把占位滤掉。
        //
        //   两个「不做」的条件都要显式处理，且都必须继续往下走去滤 hiddenCourses：
        //     · adjustments 为空   → 没有规则可套，用原列表
        //     · w <= 0（周次未知） → 不能套 applyAdjustments，
        //       因为它内部按 coversWeek(week) 判断，传 0 会把所有课当成「本周不上」，
        //       通知会全部消失。这时保持「全部课程都算本周」的旧行为。
        val afterAdjust = if (adjustments.isEmpty() || w <= 0) {
            merged
        } else {
            applyAdjustments(merged, adjustments, w)
                .filterNot { it.isPlaceholder }
                .map { it.course }
        }

        // ④ 永久隐藏（hiddenCourses）也要滤掉 —— 与停课同属「这门课这周不上」，
        //    原来通知链路只调 mergedCourses，连这一层都漏了：
        //    用户在课表里长按隐藏掉的课，照样会收到「即将上课」。
        //
        //    注意 stableKey 含 dayOfWeek / startPeriod / endPeriod，
        //    所以调课产生的新位置 stableKey 与原位不同 ——
        //    隐藏原位不会连带隐藏调课后的新位置，这是想要的行为。
        return if (settings.hiddenCourses.isEmpty()) {
            afterAdjust
        } else {
            afterAdjust.filterNot { it.stableKey in settings.hiddenCourses }
        }
    }

    /**
     * 某一节具体的课是否已被本周停课 / 调走。
     *
     * 用于「已经排出去的闹钟」在响之前二次校验：
     * 用户可能在上课前一分钟把课停了，那时闹钟已经写好，必须能拦住。
     */
    fun isCancelled(
        context: Context,
        settings: AppSettings,
        course: CourseBlock,
        week: Int? = null,
    ): Boolean {
        val w = week ?: currentWeek(settings)
        if (w <= 0) return false
        val adjustments = runCatching {
            CourseAdjustmentStore(context.applicationContext).load()
        }.getOrDefault(emptyList())
        if (adjustments.isEmpty()) return false
        return adjustments.any {
            it.week == w && it.courseKey == course.stableKey &&
                (it.isSuspend || it.isMove)
        }
    }
}
