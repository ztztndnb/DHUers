package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.UrpRepository
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 东华大学考场查询解析器。
 *
 * 对应接口：POST /dhu/StudentExamQuery/getStudentExam（jQuery DataTables aaData 结构）。
 */
object DhuExamParser {

    private val DATE_RE = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""")
    private val TIME_RE = Regex("""(\d{1,2}):(\d{2})""")

    /**
     * 解析考场 DataTables JSON，返回考试安排列表。
     *
     * @param rawJson 教务考场查询接口返回的原始 JSON 字符串
     * @param termLabel 正考条目展示的学期标签（补考条目固定标记为「补考」）
     */
    fun parseExamResponseJson(rawJson: String, termLabel: String = ""): List<UrpRepository.ExamItem> {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("aaData") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val baseCourse = optCleanString(row, "KCMC")
                if (baseCourse.isEmpty()) continue
                val dateText = optCleanString(row, "KSRQ")
                val timeRange = optCleanString(row, "KSSJD")
                val place = optCleanString(row, "KC")
                // BKXQ 非空代表补考场次，需在课程名与考试名称中显式区分以避免与正考混淆
                val isMakeup = !row.isNull("BKXQ") && optCleanString(row, "BKXQ").isNotEmpty()
                val timeText = listOf(dateText, timeRange).filter { it.isNotEmpty() }.joinToString(" ")
                add(
                    UrpRepository.ExamItem(
                        course = if (isMakeup) "${baseCourse}（补考）" else baseCourse,
                        timeText = timeText,
                        place = place,
                        seat = "",
                        name = if (isMakeup) "补考" else termLabel,
                        teacher = "",
                        startAt = parseStartEpochMs(dateText, timeRange),
                    ),
                )
            }
        }
    }

    /**
     * 将考试日期与时间段首时间解析为本地时区毫秒时间戳，无法解析时返回 0L 以保证排序安全降级。
     */
    fun parseStartEpochMs(dateText: String, timeRange: String): Long {
        val dm = DATE_RE.find(dateText) ?: return 0L
        val year = dm.groupValues[1].toIntOrNull() ?: return 0L
        val month = dm.groupValues[2].toIntOrNull() ?: return 0L
        val day = dm.groupValues[3].toIntOrNull() ?: return 0L
        val tm = TIME_RE.find(timeRange)
        val hour = tm?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val minute = tm?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        return runCatching {
            LocalDateTime.of(LocalDate.of(year, month, day), LocalTime.of(hour, minute))
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(0L)
    }

    /** 避免 org.json 对 null 值字段调用 optString 时返回字面量 "null"。 */
    private fun optCleanString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val raw = obj.opt(key) ?: return ""
        return raw.toString().trim()
    }
}
