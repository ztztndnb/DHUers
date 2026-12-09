package com.schedule.rachelding.data.local

import com.schedule.rachelding.data.model.CachedSchedule
import com.schedule.rachelding.data.model.CourseBlock

/**
 * 「教务课表 + 用户手动添加的课程 / 用户对教务课的覆盖」统一合并入口。
 *
 * ── 为什么需要这个函数 ─────────────────────────────────────────────
 * [AppSettings.customCourses] 是本地数据，不在 [CachedSchedule] 里，
 * 而 [CachedSchedule.courses] 只有教务同步下来的课。
 *
 * 结果是每个「取课的地方」都要自己记得拼一次 `+ settings.customCourses`。
 * 事实上只有课表页记得（ScheduleScreen:209），其余三个地方全漏了：
 *
 *   · 日程页（AgendaScreen）  —— 今天有手动课但不显示
 *   · 桌面小组件（WidgetData）—— 今天格子里看不到手动课
 *   · 上课提醒（ClassNoticeService）—— 手动课不会提醒
 *
 * 新建这门课的人看到的表现就是「加了课，日程/小组件都没有」。
 *
 * 所以把拼接收敛到一处，所有取课点一律走这里。以后再加取课的地方，
 * 只要调用这个函数就不会再漏。
 *
 * ── 两种 customCourses，语义不同（★ 关键）────────────────────────────
 *  ① 「编课」页手动加课 —— 凭空多一门课，追加在列表末尾（原名语义）
 *  ② 「编辑课程」弹窗 —— 改的是某一门已存在的教务课，
 *     它必须**顶掉**教务那条，而不是并排追加。
 *
 * ② 如果只是追加，教务那条原始记录仍留在列表里，而周视图按
 * `coversWeek(week)` 过滤时它照样命中 —— 编辑对话框把结束周从 16 改成 15，
 * 保存提示「已更新课程信息」，第 16 周那一格却依旧画出这门课：
 * 用户看到的是「改了没用」。所以这里按
 * 「同名 + 同星期 + 同节次」把教务那条换成覆盖版。
 *
 * 判定不用 [CourseBlock.stableKey]：stableKey 里含教师与班级，
 * 而编辑课程时正好可能改教师，改完就匹配不上、又会退回「追加」的老毛病。
 *
 * @param schedule 教务课表缓存，可为 null（还没同步过）
 * @param settings 本地设置，里面带着手动课程（含编辑产生的覆盖版）
 */
fun mergedCourses(schedule: CachedSchedule?, settings: AppSettings): List<CourseBlock> {
    val official = schedule?.courses.orEmpty()
    // 没有手动课程时直接返回原列表，不额外拷一份，保持原来的快路径
    if (settings.customCourses.isEmpty()) return official

    val custom = settings.customCourses.map { it.toCourseBlock() }

    // 覆盖表：同名 + 同星期 + 同节次 → 用户编辑过的那一版
    val overrides = custom.associateBy { overrideKey(it) }
    val officialKeys = official.mapTo(HashSet(official.size)) { overrideKey(it) }

    val merged = official.map { course ->
        val o = overrides[overrideKey(course)] ?: return@map course
        // 覆盖版只带用户能编辑的字段。校区、班级名照抄教务那条：
        //   · 校区 CustomCourse 里根本没有字段可存（编辑框里的校区改了也不落地）
        //   · className 参与 stableKey，抄回来才能让既有的
        //     「隐藏课程 / 停课 / 调课」规则在编辑后继续有效
        // weeksText 不抄：教务那条写的是原始周次（如「1-16周」），
        // 周次被改小之后抄过来就是错的，留空让 UI 回落到 weeks 列表。
        o.copy(
            campus = course.campus,
            className = course.className,
            weeksText = "",
        )
    }

    // 没顶掉任何教务课的手动课（编课页新加的那些）照旧追加在末尾
    return merged + custom.filterNot { overrideKey(it) in officialKeys }
}

/** 覆盖判定的键：同一门课的同一次排课位 */
private fun overrideKey(c: CourseBlock): String =
    "${c.name}|${c.dayOfWeek}|${c.startPeriod}|${c.endPeriod}"
