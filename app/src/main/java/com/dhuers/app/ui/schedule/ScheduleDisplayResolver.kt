package com.dhuers.app.ui.schedule

import com.dhuers.app.data.model.CourseBlock
import kotlin.math.abs

data class WeekDisplayCourses(
    val active: List<CourseBlock>,
    val inactive: List<CourseBlock>,
)

private fun CourseBlock.overlapsSlot(other: CourseBlock): Boolean =
    dayOfWeek == other.dayOfWeek && startPeriod <= other.endPeriod && other.startPeriod <= endPeriod

/**
 * 解析指定周次需要渲染的「本周课程」与「非本周置灰课程」。
 *
 * 冲突消解原则：
 * 1. 本周课程（含停课/调走占位格）永远优先，任何与之重叠的非本周课程一律隐藏；
 * 2. 多门非本周课程在同一时段重叠时，优先保留距离当前周次最近的那一门；
 * 3. 单周临时调课/补课（isOneOff）不作为非本周置灰课程展示，避免干扰他周视角。
 */
fun resolveWeekDisplayCourses(
    allCourses: List<CourseBlock>,
    hiddenKeys: Set<String>,
    week: Int,
    activeCourses: List<CourseBlock>,
    showNonCurrentWeek: Boolean,
): WeekDisplayCourses {
    if (!showNonCurrentWeek) {
        return WeekDisplayCourses(active = activeCourses, inactive = emptyList())
    }
    val candidates = allCourses
        .asSequence()
        .filter { !it.isOneOff }
        .filter { it.stableKey !in hiddenKeys }
        .filter { it.weeks.isNotEmpty() && !it.coversWeek(week) }
        .filter { cand -> activeCourses.none { act -> cand.overlapsSlot(act) } }
        .sortedWith(
            compareBy<CourseBlock>(
                { c -> c.weeks.minOf { w -> abs(w - week) } },
                { it.name },
                { it.dayOfWeek },
                { it.startPeriod },
            )
        )
        .toList()

    val picked = mutableListOf<CourseBlock>()
    candidates.forEach { cand ->
        if (picked.none { existing -> cand.overlapsSlot(existing) }) {
            picked += cand
        }
    }
    return WeekDisplayCourses(active = activeCourses, inactive = picked)
}

private fun CourseBlock.overlapPeriods(start: Int, end: Int): Int {
    val overlapStart = maxOf(startPeriod, start)
    val overlapEnd = minOf(endPeriod, end)
    return (overlapEnd - overlapStart + 1).coerceAtLeast(0)
}

/**
 * 为样式自定义页的迷你预览选择最有代表性的连续 4 节窗口。
 * 若课表为空或前 4 节已有课且最多，默认返回 1..4。
 */
fun selectPreviewPeriodRange(
    active: List<CourseBlock>,
    inactive: List<CourseBlock>,
    windowSize: Int = 4,
    maxPeriod: Int = 13,
): IntRange {
    val cappedWindow = windowSize.coerceIn(1, maxPeriod)
    val all = active + inactive
    if (all.isEmpty()) return 1..cappedWindow
    var bestStart = 1
    var bestScore = -1
    for (start in 1..(maxPeriod - cappedWindow + 1)) {
        val end = start + cappedWindow - 1
        // 按落在窗口内的实际节次数计分（本周课权重 3，非本周课权重 1），避免仅边缘重叠 1 节的窗口抢占完整课程窗口
        val score = active.sumOf { it.overlapPeriods(start, end) } * 3 +
            inactive.sumOf { it.overlapPeriods(start, end) }
        if (score > bestScore) {
            bestScore = score
            bestStart = start
        }
    }
    return bestStart..(bestStart + cappedWindow - 1)
}
