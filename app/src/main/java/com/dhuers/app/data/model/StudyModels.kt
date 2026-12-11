package com.dhuers.app.data.model

/** 一条考试安排 */
data class ExamItem(
    val course: String,
    /** 原始时间文本，如「2026-01-08 09:00-11:00」 */
    val timeText: String,
    val place: String,
    val seat: String,
    val name: String,
    val teacher: String,
    /** 毫秒时间戳；0 表示解析不出 */
    val startAt: Long,
)

/** 一条成绩 */
data class ScoreItem(
    val course: String,
    val score: String,
    val credit: String,
    val gpa: String,
    val nature: String,
    val teacher: String,
    val term: String,
    val code: String,
)
