package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.UrpRepository
import org.json.JSONObject
import java.util.Locale

/**
 * 东华大学成绩解析器与 5.0 线性绩点换算。
 *
 * 对应接口：
 * - POST /dhu/student/xstj/getXqAfterRxn
 * - POST /dhu/grade/gradeAnalysis/showPsersonalGrades
 */
object DhuScoreParser {

    const val TAG_NO_GPA = "不计绩点"
    const val TAG_NO_CREDIT = "不计学分"

    fun parseEnrolledSemestersJson(rawJson: String): List<DhuSemester> {
        val root = JSONObject(rawJson)
        if (!root.optBoolean("success", true)) return emptyList()
        val arr = root.optJSONArray("list") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = optCleanString(obj, "id")
                val name = optCleanString(obj, "semesterNo")
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    // 兼容接口返回整数 1/0 或布尔值 true/false 的两种写法
                    val isCurrent = obj.optInt("current", 0) == 1 || obj.optBoolean("current", false)
                    add(DhuSemester(id = id, name = name, current = isCurrent))
                }
            }
        }
    }

    /**
     * 东华官方 5.0 线性绩点：>= 60 分为 0.1 * 分数 - 5，< 60 分为 0.0，上限 5.0。
     */
    fun dhuCourseGpa(score: Double): Double {
        if (score < 60.0) return 0.0
        return (0.1 * score - 5.0).coerceIn(1.0, 5.0)
    }

    fun parsePersonalGradesJson(rawJson: String): List<UrpRepository.ScoreItem> {
        val root = JSONObject(rawJson)
        if (!root.optBoolean("success", false)) return emptyList()
        val list = root.optJSONArray("list") ?: return emptyList()
        val out = mutableListOf<UrpRepository.ScoreItem>()
        for (i in 0 until list.length()) {
            val termObj = list.optJSONObject(i) ?: continue
            val termName = optCleanString(termObj, "XNXQMC")
            val grades = termObj.optJSONArray("courseGrades") ?: continue
            for (j in 0 until grades.length()) {
                val g = grades.optJSONObject(j) ?: continue
                val score = optCleanString(g, "CJ")
                // 未出分课程跳过，不混入已出成绩单
                if (score.isEmpty()) continue
                val course = optCleanString(g, "KCMC")
                if (course.isEmpty()) continue

                val credit = optCleanString(g, "XF")
                val rawNature = optCleanString(g, "KCXZ")
                val countsCredit = optCleanString(g, "SFJXF") != "否"
                val countsGpa = optCleanString(g, "SFJRJD") == "是"

                val tags = buildList {
                    if (rawNature.isNotEmpty()) add(rawNature)
                    if (!countsGpa) add(TAG_NO_GPA)
                    if (!countsCredit) add(TAG_NO_CREDIT)
                }
                val numScore = score.toDoubleOrNull()
                val gpaText = if (countsGpa && numScore != null) {
                    String.format(Locale.US, "%.2f", dhuCourseGpa(numScore))
                } else {
                    ""
                }

                out += UrpRepository.ScoreItem(
                    course = course,
                    score = score,
                    credit = credit,
                    gpa = gpaText,
                    nature = tags.joinToString(" / "),
                    teacher = "",
                    term = termName,
                    code = "",
                )
            }
        }
        return out
    }

    /** 避免 org.json 对 null 值字段调用 optString 时返回字面量 "null"。 */
    private fun optCleanString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val raw = obj.opt(key) ?: return ""
        return raw.toString().trim()
    }
}
