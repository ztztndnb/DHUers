package com.dhuers.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleStyleConfigTest {

    @Test
    fun defaultConfigMatchesLegacyBaseline() {
        val cfg = ScheduleStyleConfig()
        assertEquals("default", cfg.paletteId)
        assertTrue(cfg.courseColors.isEmpty())
        assertEquals(10, cfg.cardCornerDp)
        assertEquals(1.0f, cfg.cardAlpha, 0.001f)
        assertEquals(CardSurfaceStyle.SHADOW, cfg.cardSurface)
        assertEquals(1.0f, cfg.fontScale, 0.001f)
        assertTrue(cfg.showTeacher)
        assertTrue(cfg.showPlace)
        assertEquals(CardBottomStyle.FROSTED, cfg.bottomBarStyle)
        assertEquals(64, cfg.rowHeightDp)
        assertEquals(GridLineStyle.SOLID, cfg.gridLineStyle)
        assertTrue(cfg.showTimeAxis)
        assertTrue(cfg.showNowLine)
        assertFalse(cfg.showNonCurrentWeek)
        assertTrue(cfg.isDefault())
    }

    @Test
    fun codecRoundTripAndInvalidFallback() {
        val original = ScheduleStyleConfig(
            paletteId = "morandi",
            courseColors = mapOf("高等数学" to "#3b82f6"),
            cardCornerDp = 14,
            cardAlpha = 0.85f,
            cardSurface = CardSurfaceStyle.BORDER,
            fontScale = 1.15f,
            showTeacher = false,
            showPlace = true,
            bottomBarStyle = CardBottomStyle.INLINE,
            rowHeightDp = 72,
            gridLineStyle = GridLineStyle.DASHED,
            showTimeAxis = false,
            showNowLine = false,
            showNonCurrentWeek = true,
        )
        val decoded = ScheduleStyleCodec.decode(ScheduleStyleCodec.encode(original))
        assertEquals(original.sanitized(), decoded)
        assertEquals("#3B82F6", decoded.courseColors["高等数学"])

        assertEquals(ScheduleStyleConfig(), ScheduleStyleCodec.decode(""))
        assertEquals(ScheduleStyleConfig(), ScheduleStyleCodec.decode("{broken json"))
    }

    @Test
    fun sanitizedClampsOutOfRangeValuesAndFiltersBadHex() {
        val dirty = ScheduleStyleConfig(
            paletteId = "nonexistent",
            courseColors = mapOf(
                "" to "#FF0000",
                "大学物理" to "not-a-hex",
                "线性代数" to "#a1b2c3",
            ),
            cardCornerDp = 99,
            cardAlpha = 0.1f,
            fontScale = 3.0f,
            rowHeightDp = 20,
        ).sanitized()

        assertEquals("default", dirty.paletteId)
        assertEquals(mapOf("线性代数" to "#A1B2C3"), dirty.courseColors)
        assertEquals(16, dirty.cardCornerDp)
        assertEquals(0.60f, dirty.cardAlpha, 0.001f)
        assertEquals(1.15f, dirty.fontScale, 0.001f)
        assertEquals(36, dirty.rowHeightDp)
    }

    @Test
    fun withCourseColorSetsAndClearsEntry() {
        val base = ScheduleStyleConfig()
        val colored = base.withCourseColor("高等数学", "#ef4444")
        assertEquals("#EF4444", colored.courseColors["高等数学"])
        assertFalse(colored.isDefault())

        val cleared = colored.withCourseColor("高等数学", null)
        assertNull(cleared.courseColors["高等数学"])
        assertTrue(cleared.isDefault())
    }
}
