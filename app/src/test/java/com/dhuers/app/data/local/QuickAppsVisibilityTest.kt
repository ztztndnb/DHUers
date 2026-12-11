package com.dhuers.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAppsVisibilityTest {

    @Test
    fun removedCampusEntriesAreAbsentFromAllAndDroppedBySanitize() {
        val removed = listOf("power", "seat", "notices", "free_classroom")
        for (id in removed) {
            assertFalse(id in QuickAppId.ALL)
        }
        assertTrue(QuickAppId.TIMETABLE in QuickAppId.ALL)
        assertTrue(QuickAppId.GRADES in QuickAppId.ALL)
        assertTrue(QuickAppId.EXAMS in QuickAppId.ALL)
        assertTrue(QuickAppId.UJING in QuickAppId.ALL)
        assertTrue(QuickAppId.EXPRESS in QuickAppId.ALL)

        val legacyMixed = listOf(
            QuickAppId.TIMETABLE,
            "power",
            "seat",
            QuickAppId.GRADES,
            "notices",
            "free_classroom",
            QuickAppId.friendEntry("alice"),
        )
        assertEquals(
            listOf(QuickAppId.TIMETABLE, QuickAppId.GRADES, QuickAppId.friendEntry("alice")),
            QuickAppsConfig.sanitize(legacyMixed),
        )

        // 若旧配置全部都是已移除的入口，回落到默认常用应用，避免首页出现空白宫格
        assertEquals(
            QuickAppsConfig.DEFAULT_IDS,
            QuickAppsConfig.sanitize(removed),
        )

        // 上滑工具栏允许为空，仅丢弃失效 ID
        assertEquals(
            listOf(QuickAppId.TIMETABLE),
            SheetToolsConfig.sanitize(listOf("power", QuickAppId.TIMETABLE, "free_classroom")),
        )
        assertEquals(emptyList<String>(), SheetToolsConfig.sanitize(removed))
    }
}
