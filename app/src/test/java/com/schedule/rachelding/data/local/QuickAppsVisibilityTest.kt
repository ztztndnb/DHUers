package com.schedule.rachelding.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsVisibilityTest {

    @Test
    fun dhuHidesPowerSeatAndNotices() {
        val dhuUrls = listOf(
            DHU_BASE_URL,
            "https://jwgl.dhu.edu.cn/dhu/studenthome.jsp",
        )
        for (url in dhuUrls) {
            assertFalse(QuickAppId.isVisibleFor(QuickAppId.POWER, url))
            assertFalse(QuickAppId.isVisibleFor(QuickAppId.SEAT, url))
            assertFalse(QuickAppId.isVisibleFor(QuickAppId.NOTICES, url))

            val available = QuickAppId.availableFor(url)
            assertFalse(QuickAppId.POWER in available)
            assertFalse(QuickAppId.SEAT in available)
            assertFalse(QuickAppId.NOTICES in available)
            assertTrue(QuickAppId.TIMETABLE in available)
            assertTrue(QuickAppId.GRADES in available)
            assertTrue(QuickAppId.EXAMS in available)
            assertTrue(QuickAppId.isVisibleFor(QuickAppId.friendEntry("friend_1"), url))
        }
    }

    @Test
    fun otherSchoolsKeepPowerSeatAndNoticesVisible() {
        for (preset in SCHOOL_PRESETS.filterNot { isDhuBaseUrl(it.baseUrl) }) {
            assertTrue(QuickAppId.isVisibleFor(QuickAppId.POWER, preset.baseUrl))
            assertTrue(QuickAppId.isVisibleFor(QuickAppId.SEAT, preset.baseUrl))
            assertTrue(QuickAppId.isVisibleFor(QuickAppId.NOTICES, preset.baseUrl))
            assertEquals(QuickAppId.ALL, QuickAppId.availableFor(preset.baseUrl))
        }
    }

    @Test
    fun visibleForFiltersHiddenAndFallsBackToDefaultsWhenAllHidden() {
        val mixed = listOf(
            QuickAppId.TIMETABLE,
            QuickAppId.POWER,
            QuickAppId.SEAT,
            QuickAppId.GRADES,
            QuickAppId.NOTICES,
            QuickAppId.friendEntry("alice"),
        )
        assertEquals(
            listOf(QuickAppId.TIMETABLE, QuickAppId.GRADES, QuickAppId.friendEntry("alice")),
            QuickAppsConfig.visibleFor(mixed, DHU_BASE_URL),
        )

        val onlyHidden = listOf(QuickAppId.POWER, QuickAppId.SEAT, QuickAppId.NOTICES)
        assertEquals(
            QuickAppsConfig.DEFAULT_IDS,
            QuickAppsConfig.visibleFor(onlyHidden, DHU_BASE_URL),
        )
    }
}
