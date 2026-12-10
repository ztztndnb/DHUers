package com.schedule.rachelding.data.dhu

import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.data.local.DEFAULT_BASE_URL
import com.schedule.rachelding.data.local.DHU_BASE_URL
import com.schedule.rachelding.data.local.SCHOOL_PRESETS
import com.schedule.rachelding.data.local.URP_BASE_URL
import com.schedule.rachelding.data.local.WZZY_BASE_URL
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.data.local.schoolSourceLabel
import com.schedule.rachelding.data.model.dhuDefaultPeriodTimes
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuPresetAndPeriodsTest {

    @Test
    fun dhuPresetIsFirstAndDefault() {
        assertEquals("https://jwgl.dhu.edu.cn/dhu", DHU_BASE_URL)
        assertEquals(DHU_BASE_URL, DEFAULT_BASE_URL)
        assertEquals("东华大学", SCHOOL_PRESETS.first().name)
        assertEquals("DHU", SCHOOL_PRESETS.first().short)
        assertEquals("DONGHUA UNIVERSITY", SCHOOL_PRESETS.first().english)
        assertTrue(SCHOOL_PRESETS.any { it.short == "URP" && it.baseUrl == "https://jwxs.tiangong.edu.cn" })
        assertTrue(SCHOOL_PRESETS.any { it.short == "金智" })
        assertTrue(isDhuBaseUrl("https://jwgl.dhu.edu.cn/dhu"))
        assertTrue(isDhuBaseUrl("https://jwgl.dhu.edu.cn/dhu/"))
        assertTrue(isDhuBaseUrl("https://dhu.edu.cn"))
        assertTrue(isDhuBaseUrl("  https://JWGL.DHU.EDU.CN/dhu  "))
        assertFalse(isDhuBaseUrl(URP_BASE_URL))
        assertFalse(isDhuBaseUrl("https://notdhu.edu.cn"))
        assertFalse(isDhuBaseUrl("https://evil.com/?q=dhu.edu.cn"))
        assertFalse(isDhuBaseUrl("https://dhu.edu.cn.evil.com"))
        assertFalse(isDhuBaseUrl("://malformed uri"))
        assertFalse(isDhuBaseUrl(""))
    }

    @Test
    fun dhuDefaultPeriodTimesHas13PeriodsWithExactTimes() {
        val periods = dhuDefaultPeriodTimes()
        assertEquals(13, periods.size)
        val expected = listOf(
            Triple(1, "08:15", "09:00"),
            Triple(2, "09:00", "09:45"),
            Triple(3, "10:05", "10:50"),
            Triple(4, "10:50", "11:35"),
            Triple(5, "13:00", "13:45"),
            Triple(6, "13:45", "14:30"),
            Triple(7, "14:50", "15:35"),
            Triple(8, "15:35", "16:20"),
            Triple(9, "16:20", "17:05"),
            Triple(10, "18:00", "18:45"),
            Triple(11, "18:45", "19:30"),
            Triple(12, "19:50", "20:35"),
            Triple(13, "20:35", "21:20"),
        )
        assertEquals(
            expected,
            periods.map { Triple(it.period, it.startText(), it.endText()) },
        )
    }

    @Test
    fun appSettingsPeriodTimesKeeps13ForDhuAndCaps10ForUrp() {
        val dhuSettings = AppSettings(baseUrl = DHU_BASE_URL, periodTimesJson = "")
        assertEquals(13, dhuSettings.periodTimes().size)
        assertEquals("21:20", dhuSettings.periodTimes().last().endText())

        val urpSettings = AppSettings(baseUrl = URP_BASE_URL, periodTimesJson = "")
        assertEquals(10, urpSettings.periodTimes().size)

        val serialized13 = Json.encodeToString(
            ListSerializer(com.schedule.rachelding.data.model.PeriodTime.serializer()),
            dhuDefaultPeriodTimes(),
        )
        assertEquals(13, AppSettings(baseUrl = DHU_BASE_URL, periodTimesJson = serialized13).periodTimes().size)
        assertEquals(10, AppSettings(baseUrl = URP_BASE_URL, periodTimesJson = serialized13).periodTimes().size)
    }

    @Test
    fun schoolSourceLabelMatchesSchoolBackend() {
        assertEquals("东华大学本科教务", schoolSourceLabel(DHU_BASE_URL))
        assertEquals("东华大学本科教务", schoolSourceLabel("https://jwgl.dhu.edu.cn/dhu/studenthome.jsp"))
        assertEquals("梧州职业学院教务（金智）", schoolSourceLabel(WZZY_BASE_URL))
        assertEquals("URP 教务系统", schoolSourceLabel(URP_BASE_URL))
    }
}
