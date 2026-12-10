package com.schedule.rachelding.data.model

import kotlinx.serialization.Serializable

/**
 * 一门课程在课表中的一个“格子”：第 dayOfWeek 天的第 startPeriod..endPeriod 节，
 * 在 weeks 中的每一周上课。字段名与 new-school-sdk 解析结果保持一致。
 */
@Serializable
data class CourseBlock(
    val name: String,
    val place: String,
    val teacher: String,
    val campus: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int>,
    val weeksText: String,
    val className: String = "",
    /**
     * 一次性调课 / 补课标记。
     *
     * 判据（梧州金智教务实证）：周次表达式是**单周值**（如 "14"）而不是区间（"13-18"）。
     * 教务用单周来表达「这次调课只影响这一周」，所以单周 = 一次性的。
     *
     * 该字段不参与 [stableKey]，加它不会让已有的隐藏 / 调课规则失效。
     */
    val isOneOff: Boolean = false,
) {
    fun coversWeek(week: Int): Boolean = week in weeks

    /** 本地管理（隐藏/恢复）用的稳定标识：同一门课的同一格子 */
    val stableKey: String
        get() = listOf(name, dayOfWeek, startPeriod, endPeriod, teacher, className).joinToString("|")
}

@Serializable
data class StudentInfo(
    val name: String = "",
    val studentId: String = "",
    val className: String = "",
    val department: String = "",
    val major: String = "",
    val grade: String = "",
)

/**
 * 统计页「空闲时间块分析」：用户手动添加的事务占用（每周重复）。
 * startMin / endMin 为当日 0 点起的分钟数，[startMin, endMin) 视为被占用。
 */
@Serializable
data class BusyBlock(
    val id: Long,
    val title: String,
    val dayOfWeek: Int,   // 1=周一 .. 7=周日
    val startMin: Int,
    val endMin: Int,
)

@Serializable
data class CachedSchedule(
    val xnm: Int = 0,
    val term: Int = 1,
    val fetchedAt: Long = 0L,
    val student: StudentInfo = StudentInfo(),
    val courses: List<CourseBlock> = emptyList(),
    /**
     * 这份课表是从哪个教务地址抓回来的。
     *
     * ★ 为什么要记在课表里，而不是读当前的 settings.baseUrl
     *
     *   用户可能在学习页把「教务地址」切到另一所学校去查成绩，
     *   但课表还是原来那所学校的缓存。只看设置会把两边张冠李戴：
     *   天津的课表配上梧州的地址，课程页就冒出一条本来不存在的「调课通知」。
     *   来源跟着数据走，换个设置不会污染已有的课表。
     *
     *   老缓存没有这个字段，反序列化成空串，判定时回退到设置里的地址。
     */
    val baseUrl: String = "",
) {
    fun isEmpty() = courses.isEmpty()
}

/** 单节课的作息时间（24 小时制） */
@Serializable
data class PeriodTime(
    val period: Int,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
) {
    fun startText(): String = "%02d:%02d".format(startHour, startMinute)
    fun endText(): String = "%02d:%02d".format(endHour, endMinute)
}

/** 用户手动添加的课程（本地，独立于教务同步数据，合并进课表显示） */
@Serializable
data class CustomCourse(
    val name: String,
    val place: String = "",
    val teacher: String = "",
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val startWeek: Int,
    val endWeek: Int,
    val oddOnly: Boolean = false,
    val evenOnly: Boolean = false,
) {
    fun toCourseBlock(): CourseBlock {
        val weeks = (startWeek..endWeek).filter {
            if (oddOnly) it % 2 == 1 else if (evenOnly) it % 2 == 0 else true
        }
        return CourseBlock(
            name = name, place = place, teacher = teacher, campus = "",
            dayOfWeek = dayOfWeek, startPeriod = startPeriod, endPeriod = endPeriod,
            weeks = weeks, weeksText = "",
        )
    }
}

/**
 * 课程笔记：一门课下用户自己记的东西。
 *
 * 三种类型（作业 / 笔记 / 考点）用同一张表，只是 kind 不同——
 * 用户心里「这门课要交什么、老师讲了什么、考什么」本来就是同一处翻。
 */
@Serializable
data class CourseNote(
    val id: String,
    /** 归属课程名，与 CourseBlock.name 对齐 */
    val course: String,
    val kind: NoteKind = NoteKind.NOTE,
    val content: String = "",
    /** 图片的本地绝对路径（复制到 files/notes 后再存，原图被删也不影响） */
    val images: List<String> = emptyList(),
    /** 可选提醒时间；null 表示不提醒 */
    val remindAt: Long? = null,
    val remindText: String = "",
    val done: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
enum class NoteKind(val label: String) {
    HOMEWORK("作业"),
    NOTE("笔记"),
    POINT("考点"),
}

/**
 * 学校作息时间表。上限 10 节（主人学校实际只到第十节）。
 *
 * 原来默认列了 12 节，多出的第11、第12节在设置页会列出来、
 * 在课表里也占位，对实际上课没意义。
 *
 * 注意这只是**默认值**：设置里已保存的时间表不会被覆盖；
 * 课表网格行数也是按实际课程动态算的（maxOf(8, 最大节次)）。
 */
fun defaultPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, 8, 0, 8, 40),
    PeriodTime(2, 8, 45, 9, 25),
    PeriodTime(3, 9, 35, 10, 15),
    PeriodTime(4, 10, 25, 11, 5),
    PeriodTime(5, 11, 10, 11, 50),
    PeriodTime(6, 14, 30, 15, 10),
    PeriodTime(7, 15, 15, 15, 55),
    PeriodTime(8, 16, 5, 16, 45),
    PeriodTime(9, 16, 50, 17, 30),
    PeriodTime(10, 19, 30, 20, 10),
)

/**
 * 东华大学松江与延安路校区统一 13 节标准作息时间表。
 *
 * 东华大学除白天 1-9 节外包含晚间 10-13 节课程，与原有 10 节默认作息时间不同，
 * 单独定义以避免影响原有天大与梧州预设。
 */
fun dhuDefaultPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, 8, 15, 9, 0),
    PeriodTime(2, 9, 0, 9, 45),
    PeriodTime(3, 10, 5, 10, 50),
    PeriodTime(4, 10, 50, 11, 35),
    PeriodTime(5, 13, 0, 13, 45),
    PeriodTime(6, 13, 45, 14, 30),
    PeriodTime(7, 14, 50, 15, 35),
    PeriodTime(8, 15, 35, 16, 20),
    PeriodTime(9, 16, 20, 17, 5),
    PeriodTime(10, 18, 0, 18, 45),
    PeriodTime(11, 18, 45, 19, 30),
    PeriodTime(12, 19, 50, 20, 35),
    PeriodTime(13, 20, 35, 21, 20),
)

/**
 * 连堂合并：把「同一门课、同一天、节次相连」的几条合成一条。
 *
 * ★ 为什么需要
 *
 *   教务下发的是**单节粒度**：1-2 节的课会拆成 section="1" 和 section="2"
 *   两条，除节次外字段完全一样。直接按条渲染，课表里同一门课就显示成上下
 *   两块，看起来像两门课（主人截图里「大学英语1」占了两格）。
 *
 * ★ 为什么先分组再扫描
 *
 *   同一格里可能同时躺着不同周次的课（第 1 节在第 10-11 周是军事技能、
 *   在 3-8 周是大学英语1）。如果只按 (星期, 节次) 排序后相邻比较，
 *   两条不同课的记录会插在中间，导致该合的都合不上 —— 实测 150 条只合掉 13 条。
 *
 *   所以先按「课名 + 星期 + 教师 + 教室 + 校区 + 周次 + isOneOff」分组，
 *   组内按节次排序，再合并严格相邻的段（b.start == a.end + 1）。
 *   周次必须完全相等：单双周不同的两门课地址可能一样，合起来会让某一周多一节课。
 */
fun List<CourseBlock>.mergeContiguousCourses(): List<CourseBlock> {
    val merged = groupBy { b ->
        listOf(
            b.name,
            b.dayOfWeek.toString(),
            b.place,
            b.teacher,
            b.campus,
            b.weeks.joinToString(","),
            b.isOneOff.toString(),
        )
    }.flatMap { (_, group) ->
        val out = mutableListOf<CourseBlock>()
        for (b in group.sortedBy { it.startPeriod }) {
            val last = out.lastOrNull()
            if (last != null && b.startPeriod == last.endPeriod + 1) {
                out[out.lastIndex] = last.copy(endPeriod = b.endPeriod)
            } else {
                out += b
            }
        }
        out
    }
    return merged.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.name }))
}
