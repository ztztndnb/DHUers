package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.TermSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuScheduleParserTest {

    @Test
    fun parsesTermSpecAndFormatsBack() {
        assertEquals(TermSpec(2026, 1), DhuScheduleParser.parseTermSpec("20262027a"))
        assertEquals(TermSpec(2026, 2), DhuScheduleParser.parseTermSpec("20262027s"))
        assertNull(DhuScheduleParser.parseTermSpec("2026-2027-1"))
        assertEquals("20262027a", DhuScheduleParser.formatTermName(TermSpec(2026, 1)))
        assertEquals("20262027s", DhuScheduleParser.formatTermName(TermSpec(2026, 2)))
    }

    @Test
    fun parsesSemestersJsonAndFindsCurrent() {
        val raw = """
            {"success":true,"semesterSS":[
              {"id":89,"name":"20262027s","current":0},
              {"id":88,"name":"20262027a","current":1},
              {"id":85,"name":"20252026s","current":0}
            ]}
        """.trimIndent()
        val list = DhuScheduleParser.parseSemestersJson(raw)
        assertEquals(3, list.size)
        val cur = list.first { it.current }
        assertEquals("88", cur.id)
        assertEquals("20262027a", cur.name)
    }

    @Test
    fun parsesStudentIdentityFromCourseTablePageHtml() {
        val html = """
            <script>
            function loadData() {
                var studentCode = '251310129';
                ${'$'}("#changeName2").html("学号：251310129&nbsp;&nbsp;&nbsp;姓名：<font style='color:red'>张三</font>");
            }
            </script>
        """.trimIndent()
        val id = DhuScheduleParser.parseStudentIdentityFromHtml(html)
        assertNotNull(id)
        assertEquals("251310129", id!!.studentCode)
        assertEquals("张三", id.studentName)
        assertNull(DhuScheduleParser.parseStudentIdentityFromHtml("<html></html>"))
    }

    @Test
    fun parsesRealRowspanGridAndSpecialCells() {
        val html = """
            <table><tbody>
            <tr><td>节</td><td>星期一</td><td>星期二</td><td>星期三</td><td>星期四</td><td>星期五</td><td>星期六</td><td>星期日</td></tr>
            <tr>
              <td>一节</td>
              <td rowspan="4">AI辅助软件开发实践 1-8周 卢婷 </td>
              <td rowspan="2">游泳俱乐部（男、女） 1-16周 侯秀文 松江校区体育馆</td>
              <td rowspan="2">数据科学技术 1-16周 张亮 松1446</td>
              <td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td>
            </tr>
            <tr><td>二节</td></tr>
            <tr>
              <td>三节</td>
              <td rowspan="2"></td><td rowspan="2"></td>
              <td rowspan="2">人工智能 1-16周 赵晓鹏 松1450</td>
              <td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td>
            </tr>
            <tr><td>四节</td></tr>
            <tr>
              <td>五节</td>
              <td rowspan="2"></td><td rowspan="2"></td>
              <td rowspan="2">数据库系统原理 1-8周 孙国豪 松1329</td>
              <td rowspan="2">数据库系统原理 1-16周 孙国豪 松1329</td>
              <td rowspan="3">算法分析与设计 1-16周 章昭辉 松1325</td>
              <td rowspan="2"></td><td rowspan="2"></td>
            </tr>
            <tr><td>六节</td></tr>
            <tr>
              <td>七节</td>
              <td rowspan="3">概率论与数理统计 1-16周 谢臻赟 松2321</td>
              <td rowspan="3"></td>
              <td rowspan="3">马克思主义基本原理 1-16周 马欣 松1334</td>
              <td rowspan="3">线性代数 1-16周 汪永海 松2221</td>
              <td rowspan="3"></td><td rowspan="3"></td>
            </tr>
            <tr><td>八节</td><td rowspan="2"></td></tr>
            <tr><td>九节</td></tr>
            <tr>
              <td>十节</td>
              <td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td>
              <td rowspan="2">形势与政策（3） 2-7周 木拉提&#183;阿哈拜克 松1221</td>
              <td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td>
            </tr>
            <tr><td>十一节</td></tr>
            <tr><td>十二节</td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td><td rowspan="2"></td></tr>
            <tr><td>十三节</td></tr>
            </tbody></table>
        """.trimIndent()

        val courses = DhuScheduleParser.parseScheduleTableHtml(html)
        assertEquals(11, courses.size)

        val aiPractice = courses.first { it.name == "AI辅助软件开发实践" }
        assertEquals(1, aiPractice.dayOfWeek)
        assertEquals(1, aiPractice.startPeriod)
        assertEquals(4, aiPractice.endPeriod)
        assertEquals((1..8).toList(), aiPractice.weeks)
        assertEquals("卢婷", aiPractice.teacher)
        assertEquals("", aiPractice.place)

        val swim = courses.first { it.name == "游泳俱乐部（男、女）" }
        assertEquals(2, swim.dayOfWeek)
        assertEquals(1, swim.startPeriod)
        assertEquals(2, swim.endPeriod)
        assertEquals("侯秀文", swim.teacher)
        assertEquals("松江校区体育馆", swim.place)

        val ai = courses.first { it.name == "人工智能" }
        assertEquals(4, ai.dayOfWeek)
        assertEquals(3, ai.startPeriod)
        assertEquals(4, ai.endPeriod)
        assertEquals("松1450", ai.place)

        val algo = courses.first { it.name == "算法分析与设计" }
        assertEquals(5, algo.dayOfWeek)
        assertEquals(5, algo.startPeriod)
        assertEquals(7, algo.endPeriod)

        val policy = courses.first { it.name == "形势与政策（3）" }
        assertEquals(4, policy.dayOfWeek)
        assertEquals(10, policy.startPeriod)
        assertEquals(11, policy.endPeriod)
        assertEquals((2..7).toList(), policy.weeks)
        assertEquals("木拉提\u00B7阿哈拜克", policy.teacher)
        assertEquals("松1221", policy.place)
        assertTrue(policy.weeksText == "2-7周")
    }

    @Test
    fun parsesOddEvenCommaWeeksAndMultiCourseCell() {
        assertEquals(listOf(1, 3, 5, 7), DhuScheduleParser.parseWeeks("1-8单"))
        assertEquals(listOf(2, 4, 6, 8), DhuScheduleParser.parseWeeks("1-8双"))
        assertEquals(listOf(1, 2, 3, 7, 9, 10), DhuScheduleParser.parseWeeks("1-3,7,9-10"))
        assertEquals(listOf(5), DhuScheduleParser.parseWeeks("5"))

        val cellHtml = """
            <table><tbody>
            <tr><td>节</td><td>星期一</td><td>星期二</td><td>星期三</td><td>星期四</td><td>星期五</td><td>星期六</td><td>星期日</td></tr>
            <tr><td>一节</td><td rowspan="2">课程甲 1-8单周 王一 松1101<br/>课程乙 2-8双周 李二 松1102</td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
            <tr><td>二节</td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
            </tbody></table>
        """.trimIndent()
        val parsed = DhuScheduleParser.parseScheduleTableHtml(cellHtml)
        assertEquals(2, parsed.size)
        assertEquals("课程甲", parsed[0].name)
        assertEquals(listOf(1, 3, 5, 7), parsed[0].weeks)
        assertEquals("课程乙", parsed[1].name)
        assertEquals(listOf(2, 4, 6, 8), parsed[1].weeks)
    }

    @Test
    fun parsesScheduleResponseWithUnscheduledCoursesAndFailureCase() {
        val raw = """
            {
              "success": true,
              "content": "<table><tr><td>节</td><td>星期一</td></tr><tr><td>一节</td><td rowspan=\"2\">线性代数 1-16周 汪永海 松2221</td></tr><tr><td>二节</td></tr></table>",
              "list": [
                {"ID": 290526, "KCBH": "139965", "KCMC": "数据库课程设计", "SZBH": "1", "XM": "李雪阳", "PD": 0}
              ]
            }
        """.trimIndent()
        val result = DhuScheduleParser.parseScheduleResponseJson(raw)
        assertEquals(1, result.courses.size)
        assertEquals(1, result.unscheduled.size)
        assertEquals("290526", result.unscheduled.first().selectId)
        assertEquals("139965", result.unscheduled.first().code)
        assertEquals("数据库课程设计", result.unscheduled.first().name)
        assertEquals("1", result.unscheduled.first().groupNo)
        assertEquals("李雪阳", result.unscheduled.first().teacher)

        val failRaw = """{"success": false, "msg": "会话已过期"}"""
        assertThrows(IllegalStateException::class.java) {
            DhuScheduleParser.parseScheduleResponseJson(failRaw)
        }
    }
}
