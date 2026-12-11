package com.dhuers.app.data.dhu

import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.local.DEFAULT_BASE_URL
import com.dhuers.app.data.local.DHU_BASE_URL
import com.dhuers.app.data.local.SCHOOL_PRESETS
import com.dhuers.app.data.local.isDhuBaseUrl
import com.dhuers.app.data.local.normalizeDhuBaseUrl
import com.dhuers.app.data.local.schoolSourceLabel
import com.dhuers.app.data.model.dhuDefaultPeriodTimes
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DhuPresetAndPeriodsTest {

    @Test
    fun dhuPresetIsOnlyAndDefault() {
        assertEquals("https://jwgl.dhu.edu.cn/dhu", DHU_BASE_URL)
        assertEquals(DHU_BASE_URL, DEFAULT_BASE_URL)
        assertEquals(1, SCHOOL_PRESETS.size)
        assertEquals("东华大学", SCHOOL_PRESETS.first().name)
        assertEquals("DHU", SCHOOL_PRESETS.first().short)
        assertEquals("DONGHUA UNIVERSITY", SCHOOL_PRESETS.first().english)
        assertTrue(isDhuBaseUrl("https://jwgl.dhu.edu.cn/dhu"))
        assertTrue(isDhuBaseUrl("https://jwgl.dhu.edu.cn/dhu/"))
        assertTrue(isDhuBaseUrl("https://dhu.edu.cn"))
        assertTrue(isDhuBaseUrl("  https://JWGL.DHU.EDU.CN/dhu  "))
        assertFalse(isDhuBaseUrl("https://jwxs.tiangong.edu.cn"))
        assertFalse(isDhuBaseUrl("http://222.217.195.24:805/wzzyjw"))
        assertFalse(isDhuBaseUrl("https://notdhu.edu.cn"))
        assertFalse(isDhuBaseUrl("https://evil.com/?q=dhu.edu.cn"))
        assertFalse(isDhuBaseUrl("https://dhu.edu.cn.evil.com"))
        assertFalse(isDhuBaseUrl("://malformed uri"))
        assertFalse(isDhuBaseUrl(""))
    }

    @Test
    fun legacyNonDhuBaseUrlsNormalizeToDhu() {
        assertEquals(DHU_BASE_URL, normalizeDhuBaseUrl(null))
        assertEquals(DHU_BASE_URL, normalizeDhuBaseUrl(""))
        assertEquals(DHU_BASE_URL, normalizeDhuBaseUrl("https://jwxs.tiangong.edu.cn"))
        assertEquals(DHU_BASE_URL, normalizeDhuBaseUrl("http://222.217.195.24:805/wzzyjw"))
        assertEquals("https://jwgl.dhu.edu.cn/dhu", normalizeDhuBaseUrl("  https://jwgl.dhu.edu.cn/dhu  "))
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
    fun appSettingsPeriodTimesKeeps13Periods() {
        val dhuSettings = AppSettings(baseUrl = DHU_BASE_URL, periodTimesJson = "")
        assertEquals(13, dhuSettings.periodTimes().size)
        assertEquals("21:20", dhuSettings.periodTimes().last().endText())

        val serialized13 = Json.encodeToString(
            ListSerializer(com.dhuers.app.data.model.PeriodTime.serializer()),
            dhuDefaultPeriodTimes(),
        )
        assertEquals(13, AppSettings(baseUrl = DHU_BASE_URL, periodTimesJson = serialized13).periodTimes().size)
    }

    @Test
    fun schoolSourceLabelReturnsDhu() {
        assertEquals("东华大学本科教务", schoolSourceLabel(DHU_BASE_URL))
        assertEquals("东华大学本科教务", schoolSourceLabel("https://jwgl.dhu.edu.cn/dhu/studenthome.jsp"))
    }
}
