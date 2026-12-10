package com.schedule.rachelding.ui.study

import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.dhu.DhuScoreParser

/**
 * 成绩统计。放纯函数在这里，方便离线单测（见 _test_score_stats.py 对应的 Kotlin 逻辑）。
 *
 * 关键取舍：
 *   - 只统计**能解析成数字**的项。URP 里会出现「优秀/良好/合格/缓考/缺考」这类等级制，
 *     把它们当 0 分会把平均分拉垮，当 100 分又会虚高，所以整条排除在均分与及格率之外。
 *   - 加权绩点用「学分 × 绩点」求和再除以总学分，无学分的一律跳过（不能按 1 算）。
 *   - 及格线按 60，但「合格」这类等级制若无法换算，不计入及格率分母。
 *
 * 必修口径（注意与上面的全量口径并存，别混用）：
 *   - 学校评奖/推免看的是「必修课绩点」，公选、通识、任选课的成绩会把它拉高，
 *     所以绩点只统计课程性质判定为必修的课；总学分、通过数仍保持全量。
 *   - 绩点不再直接对教务返回的 gpa 字段做加权平均。教务的 score → gpa 是分段曲线表
 *     （非线性），各校换算表还不同；这里统一用学校公布的连续换算公式：
 *         绩点 = 4 − 3 × (均分 − 100)² / 1600
 *     其中均分是**必修课的学分加权平均分**，即先算均分再一次性换算，
 *     而不是「每门课绩点的加权平均」，两者在非线性曲线上差异会很明显。
 *   - 该公式在均分 100 时给 4.00、60 时给 1.00；均分低于 60 会给出负数，
 *     负绩点没有现实含义，故结果 clamp 到 [0, 4]。
 */
data class ScoreStats(
    val count: Int = 0,
    /** 参与统计的总学分 */
    val totalCredit: Double = 0.0,
    /** 学分加权平均分 */
    val weightedAverage: Double = 0.0,
    /** 学分加权平均绩点；没有任何绩点数据时为 null */
    val weightedGpa: Double? = null,
    /** 算术平均分（不计学分时用） */
    val average: Double = 0.0,
    val passCount: Int = 0,
    val failCount: Int = 0,
    /** 有成绩字符串但无法解析成数字的条数（等级制/缓考等） */
    val unknownCount: Int = 0,
    /** 参与必修统计的学分和；没有可统计的必修课时为 0 */
    val requiredCredit: Double = 0.0,
    /** 必修课学分加权平均分 */
    val requiredWeightedAverage: Double = 0.0,
    /** 按 4 − 3×(均分−100)²/1600 换算的必修绩点；无可统计必修课时为 null */
    val requiredGpa: Double? = null,
    /** 计入必修口径的课程数 */
    val requiredCount: Int = 0,
    /** 课程性质既不含「必修」也不含排除关键词的条数（含空值） */
    val unclassifiedCount: Int = 0,
) {
    val passRate: Double
        get() {
            val judged = passCount + failCount
            return if (judged == 0) 0.0 else passCount * 100.0 / judged
        }

    val hasAny: Boolean get() = count > 0
}

fun scoreStatsOf(items: List<UrpRepository.ScoreItem>): ScoreStats {
    if (items.isEmpty()) return ScoreStats()

    var creditSum = 0.0
    var weightedScoreSum = 0.0
    var scoreSum = 0.0
    var scoreCount = 0
    var gpaCreditSum = 0.0
    var gpaWeightedSum = 0.0
    var pass = 0
    var fail = 0
    var unknown = 0
    // 必修口径：只累加「课程性质=必修 且 成绩可解析 且 学分>0」的课
    var requiredCredit = 0.0
    var requiredScoreSum = 0.0
    var requiredCount = 0
    var unclassified = 0

    for (item in items) {
        val score = item.score.toDoubleOrNull()
        val credit = item.credit.toDoubleOrNull()
        val gpa = item.gpa.toDoubleOrNull()

        if (score == null) {
            // 等级制 / 缓考 / 缺考：不进均分，也不进及格率
            unknown++
            continue
        }

        scoreCount++
        scoreSum += score
        if (score >= 60.0) pass++ else fail++

        if (credit != null && credit > 0) {
            creditSum += credit
            weightedScoreSum += credit * score
            if (gpa != null) {
                gpaCreditSum += credit
                gpaWeightedSum += credit * gpa
            }
            // 必修口径与全量口径并行累计，互不影响
            if (isRequiredCourse(item.nature)) {
                requiredCredit += credit
                requiredScoreSum += credit * score
                requiredCount++
            } else if (!natureLooksKnown(item.nature)) {
                // 空值与未知标签都算未识别：单独计数并在界面提示，方便以后补映射
                unclassified++
            }
        }
    }

    val requiredAverage = if (requiredCredit > 0) requiredScoreSum / requiredCredit else 0.0
    // 绩点 = 4 − 3×(均分−100)²/1600；均分 < 60 时该式给负数，无意义，clamp 到 [0,4]
    val requiredGpa = if (requiredCredit > 0) {
        val raw = 4.0 - 3.0 * (requiredAverage - 100.0) * (requiredAverage - 100.0) / 1600.0
        raw.coerceIn(0.0, 4.0)
    } else {
        null
    }

    return ScoreStats(
        count = scoreCount,
        totalCredit = creditSum,
        weightedAverage = if (creditSum > 0) weightedScoreSum / creditSum else 0.0,
        weightedGpa = if (gpaCreditSum > 0) gpaWeightedSum / gpaCreditSum else null,
        average = if (scoreCount > 0) scoreSum / scoreCount else 0.0,
        passCount = pass,
        failCount = fail,
        unknownCount = unknown,
        requiredCredit = requiredCredit,
        requiredWeightedAverage = requiredAverage,
        requiredGpa = requiredGpa,
        requiredCount = requiredCount,
        unclassifiedCount = unclassified,
    )
}

/** 课程性质是否计入「必修」口径。
 *
 * 教务的 courseAttributeName 是自由文本，各校写法不同（必修 / 必修课 / 专业必修 / 学科基础课 …），
 * 所以用关键词包含匹配，而不是枚举等值。
 * 未识别的取值一律排除（fail-closed）：未知标签更可能是公选/通识/实践环节，
 * 误纳会把必修绩点虚高；误排至少不会算错必修课本身。未识别门数单独计数并在界面提示。
 */
private fun isRequiredCourse(nature: String): Boolean {
    val n = nature.trim()
    if (n.isEmpty()) return false
    if (n.contains("必修")) return true
    if (listOf("选修", "限选", "任选", "公选", "通识").any { n.contains(it) }) return false
    return false
}

/** 课程性质是否为「已识别的必修或已识别的排除项」；空值与未知标签都返回 false */
private fun natureLooksKnown(nature: String): Boolean {
    val n = nature.trim()
    if (n.isEmpty()) return false
    if (n.contains("必修")) return true
    return listOf("选修", "限选", "任选", "公选", "通识").any { n.contains(it) }
}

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

fun dhuScoreStatsOf(items: List<UrpRepository.ScoreItem>): DhuScoreStats {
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
