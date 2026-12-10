package com.schedule.rachelding.data.dhu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuExamParserTest {

    @Test
    fun parsesEmptyOrMissingAaData() {
        val emptyRaw = """{"sEcho":1,"iTotalRecords":0,"iTotalDisplayRecords":0,"aaData":[]}"""
        assertTrue(DhuExamParser.parseExamResponseJson(emptyRaw).isEmpty())

        val missingRaw = """{"sEcho":1}"""
        assertTrue(DhuExamParser.parseExamResponseJson(missingRaw).isEmpty())
    }

    @Test
    fun parsesNormalAndMakeupExamsWithTimestamp() {
        val raw = """
            {
              "aaData": [
                {"KSRQ": "2027-01-08", "KSSJD": "08:30-10:30", "KCMC": "线性代数", "BKXQ": null, "KC": "松2221"},
                {"KSRQ": "2027-01-10", "KSSJD": "13:30-15:30", "KCMC": "高等数学", "BKXQ": "20262027a", "KC": "松1329"},
                {"KSRQ": "2027-01-12", "KSSJD": "08:30-10:30", "KCMC": "   ", "BKXQ": null, "KC": "松1101"},
                {"KSRQ": null, "KSSJD": null, "KCMC": null, "BKXQ": null, "KC": null}
              ]
            }
        """.trimIndent()
        val items = DhuExamParser.parseExamResponseJson(raw, "20262027a")
        // 空白或 null 课程名的无效行应被过滤
        assertEquals(2, items.size)

        assertEquals("线性代数", items[0].course)
        assertEquals("2027-01-08 08:30-10:30", items[0].timeText)
        assertEquals("松2221", items[0].place)
        assertEquals("", items[0].seat)
        assertEquals("20262027a", items[0].name)
        assertEquals("", items[0].teacher)
        assertTrue(items[0].startAt > 0L)

        assertEquals("高等数学（补考）", items[1].course)
        assertEquals("2027-01-10 13:30-15:30", items[1].timeText)
        assertEquals("松1329", items[1].place)
        assertEquals("补考", items[1].name)
        assertTrue(items[1].startAt > items[0].startAt)
    }

    @Test
    fun invalidOrEmptyDateReturnsZeroEpochAndSupportsMultipleDateFormats() {
        assertEquals(0L, DhuExamParser.parseStartEpochMs("", "08:30-10:30"))
        assertEquals(0L, DhuExamParser.parseStartEpochMs("待定", "08:30-10:30"))
        assertEquals(0L, DhuExamParser.parseStartEpochMs("2027-02-30", "08:30-10:30"))

        val slashMs = DhuExamParser.parseStartEpochMs("2027/1/8", "08:30-10:30")
        val dotMs = DhuExamParser.parseStartEpochMs("2027.01.08", "08:30-10:30")
        val cnMs = DhuExamParser.parseStartEpochMs("2027年1月8日", "08:30-10:30")
        val dashMs = DhuExamParser.parseStartEpochMs("2027-01-08", "08:30-10:30")
        assertTrue(dashMs > 0L)
        assertEquals(dashMs, slashMs)
        assertEquals(dashMs, dotMs)
        assertEquals(dashMs, cnMs)
    }
}
