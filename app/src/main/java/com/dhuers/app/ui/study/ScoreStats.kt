package com.dhuers.app.ui.study

import com.dhuers.app.data.dhu.DhuScoreParser
import com.dhuers.app.data.model.ScoreItem

/** 分数对应的档位文字，用于列表里的颜色与标签 */
fun scoreLevelOf(score: String): ScoreLevel {
    val v = score.toDoubleOrNull() ?: return ScoreLevel.Unknown
    return when {
        v >= 90 -> ScoreLevel.Excellent
        v >= 80 -> ScoreLevel.Good
        v >= 70 -> ScoreLevel.Middle
        v >= 60 -> ScoreLevel.Pass
        else -> ScoreLevel.Fail
    }
}

enum class ScoreLevel(val label: String) {
    Excellent("优秀"),
    Good("良好"),
    Middle("中等"),
    Pass("及格"),
    Fail("不及格"),
    Unknown("—"),
}

/**
 * 东华大学 5.0 制成绩统计（按教务官方 SFJRJD / SFJXF 标记统计）。
 */
data class DhuScoreStats(
    val count: Int = 0,
    /** 参与绩点统计的学分和 */
    val gpaCredit: Double = 0.0,
    /** 计绩点课程的学分加权平均分 */
    val gpaWeightedAverage: Double = 0.0,
    /** 东华 5.0 制平均学分绩点；无计绩点课程时为 null */
    val weightedGpa: Double? = null,
    /** 已获学分（记学分且及格） */
    val earnedCredit: Double = 0.0,
    val passCount: Int = 0,
    val failCount: Int = 0,
    /** 明确标为「不计绩点」的课程门数 */
    val excludedFromGpaCount: Int = 0,
    /** 等级制等无法转数值的门数 */
    val unknownCount: Int = 0,
) {
    val hasAny: Boolean get() = count > 0 || unknownCount > 0
}

private val DHU_PASS_LABELS = setOf("优秀", "良好", "中等", "优", "良", "中", "及格", "合格", "通过")

fun dhuScoreStatsOf(items: List<ScoreItem>): DhuScoreStats {
    if (items.isEmpty()) return DhuScoreStats()

    var numericCount = 0
    var gpaCreditSum = 0.0
    var gpaWeightedScoreSum = 0.0
    var gpaWeightedSum = 0.0
    var earnedCreditSum = 0.0
    var pass = 0
    var fail = 0
    var excludedFromGpa = 0
    var unknown = 0

    for (item in items) {
        val credit = item.credit.toDoubleOrNull() ?: 0.0
        val score = item.score.toDoubleOrNull()
        val gpa = item.gpa.toDoubleOrNull()
        val noCredit = item.nature.contains(DhuScoreParser.TAG_NO_CREDIT)
        val noGpa = item.nature.contains(DhuScoreParser.TAG_NO_GPA)

        if (noGpa) excludedFromGpa++

        if (score == null) {
            unknown++
            if (item.score.trim() in DHU_PASS_LABELS) {
                pass++
                if (!noCredit && credit > 0) earnedCreditSum += credit
            }
            continue
        }

        numericCount++
        if (score >= 60.0) {
            pass++
            if (!noCredit && credit > 0) earnedCreditSum += credit
        } else {
            fail++
        }

        if (!noGpa && gpa != null && credit > 0) {
            gpaCreditSum += credit
            gpaWeightedScoreSum += credit * score
            gpaWeightedSum += credit * gpa
        }
    }

    return DhuScoreStats(
        count = numericCount,
        gpaCredit = gpaCreditSum,
        gpaWeightedAverage = if (gpaCreditSum > 0) gpaWeightedScoreSum / gpaCreditSum else 0.0,
        weightedGpa = if (gpaCreditSum > 0) gpaWeightedSum / gpaCreditSum else null,
        earnedCredit = earnedCreditSum,
        passCount = pass,
        failCount = fail,
        excludedFromGpaCount = excludedFromGpa,
        unknownCount = unknown,
    )
}
