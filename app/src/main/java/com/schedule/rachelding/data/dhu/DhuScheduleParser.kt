package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.TermSpec
import com.schedule.rachelding.data.model.CourseBlock
import org.json.JSONObject

data class DhuSemester(
    val id: String,
    val name: String,
    val current: Boolean,
)

data class DhuUnscheduledCourse(
    val selectId: String,
    val code: String,
    val name: String,
    val groupNo: String,
    val teacher: String,
)

data class DhuStudentIdentity(
    val studentCode: String,
    val studentName: String,
)

data class DhuScheduleParseResult(
    val courses: List<CourseBlock>,
    val unscheduled: List<DhuUnscheduledCourse>,
)

/**
 * 东华大学课表、学期与身份信息解析器（纯函数实现，不依赖 Android 运行时以支持离线单测）。
 *
 * 对应教务接口：
 * - POST /dhu/common/semesterSS
 * - GET  /dhu/StudentCourseTable/toPage
 * - POST /dhu/StudentCourseTable/getData
 */
object DhuScheduleParser {

    private val TERM_NAME_RE = Regex("""^(\d{4})(\d{4})([as])$""", RegexOption.IGNORE_CASE)
    private val TR_RE = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TD_RE = Regex("""<t[dh]\b([^>]*)>(.*?)</t[dh]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ROWSPAN_RE = Regex("""rowspan\s*=\s*["']?(\d+)["']?""", RegexOption.IGNORE_CASE)
    private val BR_RE = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val TAG_RE = Regex("""<[^>]+>""")
    private val WEEK_ANCHOR_RE = Regex("""(\d+(?:-\d+)?(?:[单双])?(?:,\d+(?:-\d+)?(?:[单双])?)*)\s*周""")
    private val STUDENT_CODE_RE = Regex("""var\s+studentCode\s*=\s*['"]([0-9A-Za-z]+)['"]""")
    private val STUDENT_NAME_RE = Regex("""姓名[：:]\s*<font[^>]*>([^<]+)</font>""")
    private val WHITESPACE_RE = Regex("""\s+""")

    fun parseTermSpec(yearTermName: String): TermSpec? {
        val m = TERM_NAME_RE.matchEntire(yearTermName.trim()) ?: return null
        val startYear = m.groupValues[1].toIntOrNull() ?: return null
        // 东华学年后缀 a 表示秋季第 1 学期，s 表示春季第 2 学期
        val term = if (m.groupValues[3].equals("a", ignoreCase = true)) 1 else 2
        return TermSpec(startYear, term)
    }

    fun formatTermName(spec: TermSpec): String {
        val suffix = if (spec.term == 1) "a" else "s"
        return "${spec.xnm}${spec.xnm + 1}$suffix"
    }

    fun parseSemestersJson(rawJson: String): List<DhuSemester> {
        val root = JSONObject(rawJson)
        if (!root.optBoolean("success", true)) return emptyList()
        val arr = root.optJSONArray("semesterSS") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = optCleanString(obj, "id")
                val name = optCleanString(obj, "name")
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    // 兼容接口返回整数 1/0 或布尔值 true/false 的两种写法
                    val isCurrent = obj.optInt("current", 0) == 1 || obj.optBoolean("current", false)
                    add(DhuSemester(id = id, name = name, current = isCurrent))
                }
            }
        }
    }

    fun parseStudentIdentityFromHtml(html: String): DhuStudentIdentity? {
        val code = STUDENT_CODE_RE.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (code.isBlank()) return null
        val rawName = STUDENT_NAME_RE.find(html)?.groupValues?.getOrNull(1).orEmpty()
        val name = decodeHtml(rawName).trim()
        return DhuStudentIdentity(studentCode = code, studentName = name)
    }

    fun parseScheduleResponseJson(rawJson: String): DhuScheduleParseResult {
        val root = JSONObject(rawJson)
        if (!root.optBoolean("success", false)) {
            throw IllegalStateException(optCleanString(root, "msg").ifBlank { "获取东华课表失败" })
        }
        val contentHtml = optCleanString(root, "content")
        val courses = parseScheduleTableHtml(contentHtml)
        val unscheduled = buildList {
            val arr = root.optJSONArray("list")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = optCleanString(o, "KCMC")
                    if (name.isEmpty()) continue
                    add(
                        DhuUnscheduledCourse(
                            selectId = optCleanString(o, "ID"),
                            code = optCleanString(o, "KCBH"),
                            name = name,
                            groupNo = optCleanString(o, "SZBH"),
                            teacher = optCleanString(o, "XM"),
                        ),
                    )
                }
            }
        }
        return DhuScheduleParseResult(courses = courses, unscheduled = unscheduled)
    }

    fun parseScheduleTableHtml(tableHtml: String): List<CourseBlock> {
        val rows = TR_RE.findAll(tableHtml).map { it.groupValues[1] }.toList()
        if (rows.size <= 1) return emptyList()

        // 跳过首行星期表头，按东华 13 节作息上限截取数据行
        val dataRows = rows.drop(1).take(13)
        // 用二维占位表跟踪跨行 rowspan，避免后续行中已占用的星期列发生错位
        val occupied = Array(dataRows.size) { BooleanArray(7) }
        val result = mutableListOf<CourseBlock>()

        for ((rowIdx, rowHtml) in dataRows.withIndex()) {
            val cells = TD_RE.findAll(rowHtml).toList()
            if (cells.size <= 1) continue

            // 第 0 列固定为「一节」等节次标题，课程单元格从索引 1 开始
            var colCursor = 0
            for (cellIdx in 1 until cells.size) {
                while (colCursor < 7 && occupied[rowIdx][colCursor]) {
                    colCursor++
                }
                if (colCursor >= 7) break

                val attrs = cells[cellIdx].groupValues[1]
                val innerHtml = cells[cellIdx].groupValues[2]
                val span = (ROWSPAN_RE.find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1)
                    .coerceAtLeast(1)

                for (r in rowIdx until minOf(dataRows.size, rowIdx + span)) {
                    occupied[r][colCursor] = true
                }

                val dayOfWeek = colCursor + 1
                val startPeriod = rowIdx + 1
                val endPeriod = minOf(13, rowIdx + span)
                result += parseCellSegments(innerHtml, dayOfWeek, startPeriod, endPeriod)
                colCursor++
            }
        }
        // 仅按星期与起始节次排序，保留同一格内课程在 HTML 中的原有顺序
        return result.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
    }

    private fun parseCellSegments(
        innerHtml: String,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
    ): List<CourseBlock> {
        // 同一个格子可能用 <br> 拼了多门不同周次的课程，按行切分后再用周次锚点定位字段边界
        val lines = BR_RE.split(innerHtml)
            .map { decodeHtml(TAG_RE.replace(it, " ")).trim() }
            .filter { it.isNotEmpty() }

        val out = mutableListOf<CourseBlock>()
        for (line in lines) {
            val match = WEEK_ANCHOR_RE.find(line) ?: continue
            val name = line.substring(0, match.range.first).trim()
            if (name.isEmpty()) continue

            val weeksSpec = match.groupValues[1]
            val weeks = parseWeeks(weeksSpec)
            val tail = line.substring(match.range.last + 1).trim()
            val tailTokens = if (tail.isEmpty()) emptyList() else tail.split(WHITESPACE_RE)
            val teacher = tailTokens.firstOrNull().orEmpty()
            val place = if (tailTokens.size > 1) tailTokens.drop(1).joinToString(" ") else ""

            out += CourseBlock(
                name = name,
                place = place,
                teacher = teacher,
                campus = "",
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                weeks = weeks,
                weeksText = "${weeksSpec}周",
            )
        }
        return out
    }

    fun parseWeeks(weeksSpec: String): List<Int> {
        val set = sortedSetOf<Int>()
        for (part in weeksSpec.split(",", "，")) {
            // 先去掉末尾可能带入的「周」字，再判断单双周标记，兼容两种入参格式
            val token = part.trim().trimEnd('周').trim()
            if (token.isEmpty()) continue
            val oddOnly = token.endsWith("单")
            val evenOnly = token.endsWith("双")
            val clean = token.trimEnd('单', '双').trim()
            val rangeParts = clean.split("-")
            if (rangeParts.size == 2) {
                val start = rangeParts[0].toIntOrNull() ?: continue
                val end = rangeParts[1].toIntOrNull() ?: continue
                for (w in start..end) {
                    if (oddOnly && w % 2 == 0) continue
                    if (evenOnly && w % 2 != 0) continue
                    set += w
                }
            } else {
                clean.toIntOrNull()?.let { set += it }
            }
        }
        return set.toList()
    }

    /** 避免 org.json 对 null 值字段调用 optString 时返回字面量 "null"。 */
    private fun optCleanString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        val raw = obj.opt(key) ?: return ""
        return raw.toString().trim()
    }

    private fun decodeHtml(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        // 使用 Unicode 转义解码常见间隔号实体，兼容少数民族教师姓名
        .replace("&#183;", "\u00B7")
        .replace("&middot;", "\u00B7")
        .replace(WHITESPACE_RE, " ")
}
