package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.ui.study.dhuScoreStatsOf
import com.schedule.rachelding.ui.study.termKey
import com.schedule.rachelding.ui.study.termLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuScoreParserTest {

    @Test
    fun parsesEnrolledSemestersJson() {
        val raw = """
            {"success":true,"list":[
              {"id":88,"semesterNo":"20262027a","current":1},
              {"id":85,"semesterNo":"20252026s","current":0}
            ]}
        """.trimIndent()
        val list = DhuScoreParser.parseEnrolledSemestersJson(raw)
        assertEquals(2, list.size)
        assertEquals("88", list[0].id)
        assertEquals("20262027a", list[0].name)
        assertTrue(list[0].current)
        assertEquals("85", list[1].id)
        assertEquals("20252026s", list[1].name)
        assertFalse(list[1].current)
    }

    @Test
    fun parsesPersonalGradesSkipsEmptyAndComputesDhu5Gpa() {
        val raw = """
            {
              "success": true,
              "list": [
                {
                  "XNXQMC": "20262027学年第一学期",
                  "ORGNAME": "计算机学院",
                  "courseGrades": [
                    {"KCMC": "线性代数", "XF": "3", "KCXZ": "必修课", "CJ": "", "SFJXF": "是", "SFJRJD": "是"},
                    {"KCMC": "形势与政策（3）", "XF": "0.5", "KCXZ": "必修课", "CJ": "87", "SFJXF": "是", "SFJRJD": "否"},
                    {"KCMC": "高等数学", "XF": "4", "KCXZ": "必修课", "CJ": "90", "SFJXF": "是", "SFJRJD": "是"},
                    {"KCMC": "数据科学技术", "XF": "2", "KCXZ": "选修课", "CJ": "80", "SFJXF": "是", "SFJRJD": "是"},
                    {"KCMC": "物理实验", "XF": "1", "KCXZ": "必修课", "CJ": "55", "SFJXF": "是", "SFJRJD": "是"},
                    {"KCMC": "劳动实践", "XF": "1", "KCXZ": "选修课", "CJ": "合格", "SFJXF": "否", "SFJRJD": "否"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val items = DhuScoreParser.parsePersonalGradesJson(raw)
        // 空成绩课程「线性代数」应被跳过
        assertEquals(5, items.size)

        val policy = items.first { it.course == "形势与政策（3）" }
        assertEquals("", policy.gpa)
        assertTrue(policy.nature.contains(DhuScoreParser.TAG_NO_GPA))
        assertFalse(policy.nature.contains(DhuScoreParser.TAG_NO_CREDIT))

        val math = items.first { it.course == "高等数学" }
        assertEquals("4.00", math.gpa)
        assertEquals("20262027学年第一学期", math.term)

        val ds = items.first { it.course == "数据科学技术" }
        assertEquals("3.00", ds.gpa)

        val fail = items.first { it.course == "物理实验" }
        assertEquals("0.00", fail.gpa)

        val labor = items.first { it.course == "劳动实践" }
        assertEquals("", labor.gpa)
        assertTrue(labor.nature.contains(DhuScoreParser.TAG_NO_GPA))
        assertTrue(labor.nature.contains(DhuScoreParser.TAG_NO_CREDIT))
    }

    @Test
    fun dhuLinearGpaFormulaMatchesBoundaryValues() {
        assertEquals(0.0, DhuScoreParser.dhuCourseGpa(59.9), 1e-6)
        assertEquals(1.0, DhuScoreParser.dhuCourseGpa(60.0), 1e-6)
        assertEquals(3.7, DhuScoreParser.dhuCourseGpa(87.0), 1e-6)
        assertEquals(5.0, DhuScoreParser.dhuCourseGpa(100.0), 1e-6)
        assertEquals(5.0, DhuScoreParser.dhuCourseGpa(105.0), 1e-6)
    }

    @Test
    fun dhuScoreStatsComputesWeightedGpaEarnedCreditAndExclusions() {
        val items = listOf(
            UrpRepository.ScoreItem("形势与政策（3）", "87", "0.5", "", "必修课 / 不计绩点", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("高等数学", "90", "4", "4.00", "必修课", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("数据科学技术", "80", "2", "3.00", "选修课", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("物理实验", "55", "1", "0.00", "必修课", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("毕业实习", "合格", "2", "", "必修课 / 不计绩点", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("劳动实践", "合格", "1", "", "选修课 / 不计绩点 / 不计学分", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("体育测试", "不合格", "1", "", "必修课 / 不计绩点", "", "20262027学年第一学期", ""),
        )

        val stats = dhuScoreStatsOf(items)
        // 计绩点课程：高数(4*4.0) + 数据科学(2*3.0) + 物理实验(1*0.0) = 22.0 / 7
        assertEquals(7.0, stats.gpaCredit, 1e-4)
        assertNotNull(stats.weightedGpa)
        assertEquals(22.0 / 7.0, stats.weightedGpa!!, 1e-4)
        // 计绩点均分：(4*90 + 2*80 + 1*55) / 7 = 575 / 7
        assertEquals(575.0 / 7.0, stats.gpaWeightedAverage, 1e-4)
        // 已获学分：形势与政策(0.5) + 高数(4) + 数据科学(2) + 毕业实习(2) = 8.5（排除不及格物理实验、不计学分劳动实践、不合格体育测试）
        assertEquals(8.5, stats.earnedCredit, 1e-4)
        // 通过门数：形势与政策、高数、数据科学、毕业实习、劳动实践共 5 门（排除物理实验 55 分与体育测试「不合格」）
        assertEquals(5, stats.passCount)
        assertEquals(1, stats.failCount)
        assertEquals(4, stats.excludedFromGpaCount)
        assertEquals(3, stats.unknownCount)
        assertTrue(stats.hasAny)

        val emptyStats = dhuScoreStatsOf(emptyList())
        assertNull(emptyStats.weightedGpa)
        assertFalse(emptyStats.hasAny)
    }

    @Test
    fun dhuScoreStatsCountsSingleCharacterGradeLabelsAsPass() {
        val items = listOf(
            UrpRepository.ScoreItem("艺术导论", "优", "2", "", "通识课 / 不计绩点", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("工程训练", "良", "1.5", "", "必修课 / 不计绩点", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("体育专项", "中", "1", "", "必修课 / 不计绩点", "", "20262027学年第一学期", ""),
            UrpRepository.ScoreItem("创新实践", "不及格", "1", "", "选修课 / 不计绩点", "", "20262027学年第一学期", ""),
        )
        val stats = dhuScoreStatsOf(items)
        assertEquals(3, stats.passCount)
        assertEquals(4.5, stats.earnedCredit, 1e-4)
        assertEquals(4, stats.unknownCount)
    }

    @Test
    fun termKeyAndTermLabelSupportDhuAndTguFormats() {
        assertEquals("2026-2027-1", termKey("20262027学年第一学期"))
        assertEquals("2026-2027-2", termKey("20262027学年第二学期"))
        assertEquals("2026-2027-1", termKey("20262027a"))
        assertEquals("2026-2027-2", termKey("20262027s"))
        assertEquals("2025-2026-1", termKey("2025-2026-1-1"))
        assertEquals("未知", termKey(""))

        assertEquals("26-27 秋", termLabel("2026-2027-1"))
        assertEquals("26-27 春", termLabel("2026-2027-2"))
    }
}
