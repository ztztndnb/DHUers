package com.dhuers.app.data.model

import kotlinx.serialization.Serializable

/**
 * 单次课的临时调整（调课 / 停课）。
 *
 * 和现有机制的区别：
 *  · [CustomCourse] 是「凭空加一门课」，会一直存在于课表；
 *  · `hiddenCourses` 是「永久隐藏某个格子」，按 stableKey 生效，不区分周；
 *  · 本类解决的是「**第 13 周周二 3-4 节这次不上了**」这类一次性情况 ——
 *    教务系统不会同步这种临时调整，而每周都隐藏又不合适。
 *
 * 两种动作：
 *  · [Kind.SUSPEND]  停课：这一周的这一节直接不显示
 *  · [Kind.MOVE]     调课：这一周从原时间挪到新时间，原时间消失、新时间出现
 *
 * 只影响 [week] 这一周，其他周照常。
 */
@Serializable
data class CourseAdjustment(
    /** 被调整的课程：用 stableKey 精确定位（含教师与教学班，避免同名课串台） */
    val courseKey: String,
    /** 课程名（冗余存一份，便于 UI 展示与课程改名后仍能识别） */
    val courseName: String,
    /** 生效周次，例如 13 */
    val week: Int,
    /** suspend / move */
    val kind: String,
    // ── 以下是 Kind.MOVE 才会用到的目标位置 ──
    /** 调整后的星期（1=周一 … 7=周日） */
    val targetDayOfWeek: Int = 0,
    /** 调整后的起始节 */
    val targetStartPeriod: Int = 0,
    /** 调整后的结束节 */
    val targetEndPeriod: Int = 0,
    /** 调整后的地点（留空表示沿用原地点） */
    val targetPlace: String = "",
    /** 备注，例如「老师出差」「换到实验楼」 */
    val note: String = "",
    /** 创建时间戳 */
    val createdAt: Long = 0L,
) {
    companion object {
        const val KIND_SUSPEND = "suspend"
        const val KIND_MOVE = "move"
    }

    val isSuspend: Boolean get() = kind == KIND_SUSPEND
    val isMove: Boolean get() = kind == KIND_MOVE

    /**
     * 内容是否与 [other] 相同（忽略 createdAt）。
     *
     * 用于「表单没改就别再写一条」：用户在弹窗里点了确认，
     * 但表单值本来就是已存在的这条规则 —— 再写一次会覆盖 createdAt，
     * 也会让「同一周同一门课」看起来像又加了一条。
     */
    fun sameContent(other: CourseAdjustment): Boolean =
        courseKey == other.courseKey &&
            week == other.week &&
            kind == other.kind &&
            targetDayOfWeek == other.targetDayOfWeek &&
            targetStartPeriod == other.targetStartPeriod &&
            targetEndPeriod == other.targetEndPeriod &&
            targetPlace == other.targetPlace &&
            note == other.note
}

/**
 * 课表格子的一项：正常课程，或被停课/被调走的占位。
 *
 * 为什么需要这个包装：停课之后那一格不能是空白。
 * 空白会让人分不清「我停的」还是「数据丢了」，
 * 而且课不在网格上就点不到，想撤销也没入口。
 */
data class ScheduleSlot(
    val course: CourseBlock,
    /** 该格子是否已被停课（显示占位、不可启动） */
    val suspended: Boolean = false,
    /** 该格子是否已被调走（显示占位、并提示调到哪） */
    val movedAway: Boolean = false,
    /** 调走时的新位置说明，如「周四 第3-4节」 */
    val movedToText: String = "",
) {
    /** 是不是只是一个占位（被停或被调走），不参与「下一节课」等业务判断 */
    val isPlaceholder: Boolean get() = suspended || movedAway
}

/**
 * 把调课 / 停课规则套到课程列表上，得到「某一周实际该上的课」。
 *
 * 为什么不改原始 [CourseBlock]：
 *   教务缓存每次同步会全量覆盖，改进去等于白改；
 *   而这些调整是本地的、跨同步必须保留的，所以做成叠加层。
 *
 * 处理顺序：
 *   1. 先按周过滤出这一周本来就该上的课；
 *   2. 剔除被 SUSPEND 的；
 *   3. 把 MOVE 的目标位置作为**新的一条**追加进去（原位置已被剔除）。
 *
 * 返回的列表里，调课产生的新条目 weeks 会被收窄成只有 [week] 这一周，
 * 这样上层按周渲染时它只出现在目标那一周，不会溢出到别的周。
 */
fun applyAdjustments(
    courses: List<CourseBlock>,
    adjustments: List<CourseAdjustment>,
    week: Int,
): List<ScheduleSlot> {
    if (adjustments.isEmpty()) return courses.map { ScheduleSlot(it) }

    // 只挑出这一周生效的规则
    val active = adjustments.filter { it.week == week }
    if (active.isEmpty()) return courses.map { ScheduleSlot(it) }

    val suspendedKeys = active.filter { it.isSuspend }.map { it.courseKey }.toSet()
    val moves = active.filter { it.isMove && it.targetDayOfWeek in 1..7 }

    val result = ArrayList<ScheduleSlot>(courses.size + moves.size)

    courses.forEach { c ->
        if (!c.coversWeek(week)) {
            result += ScheduleSlot(c)
            return@forEach
        }
        // 被停课 → 保留占位（不是删掉），这样用户还能点进去撤销
        if (c.stableKey in suspendedKeys) {
            result += ScheduleSlot(c, suspended = true)
            return@forEach
        }
        // 被调走 → 原位留占位，并写明调到哪里
        val mv = moves.firstOrNull { it.courseKey == c.stableKey }
        if (mv != null) {
            val dayName = DAY_NAMES_SCHEDULE.getOrElse(mv.targetDayOfWeek - 1) { "?" }
            result += ScheduleSlot(
                c,
                movedAway = true,
                movedToText = "$dayName 第${mv.targetStartPeriod}-${mv.targetEndPeriod}节",
            )
            return@forEach
        }
        result += ScheduleSlot(c)
    }

    // 追加调课后的新位置
    moves.forEach { m ->
        val origin = courses.firstOrNull { it.stableKey == m.courseKey } ?: return@forEach
        result += ScheduleSlot(
            origin.copy(
                place = m.targetPlace.ifBlank { origin.place },
                dayOfWeek = m.targetDayOfWeek,
                startPeriod = m.targetStartPeriod,
                endPeriod = m.targetEndPeriod,
                // 收窄成只有这一周，避免目标位置在其它周也冒出来
                weeks = listOf(week),
                weeksText = "第${week}周",
            ),
        )
    }

    return result
}

private val DAY_NAMES_SCHEDULE = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
