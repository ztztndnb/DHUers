package com.dhuers.app.ui.theme

import androidx.compose.ui.graphics.luminance
import com.dhuers.app.data.local.ScheduleStyleConfig
import com.dhuers.app.data.model.CourseBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoursePaletteResolverTest {

    private fun course(name: String, weeks: List<Int> = listOf(1, 2)) = CourseBlock(
        name = name,
        teacher = "张老师",
        place = "一教101",
        campus = "松江校区",
        dayOfWeek = 1,
        startPeriod = 1,
        endPeriod = 2,
        weeks = weeks,
        weeksText = "1-2周",
    )

    @Test
    fun allSixPresetsProduceLightAndDarkContrastPalettes() {
        assertEquals(6, COURSE_PALETTE_PRESETS.size)
        COURSE_PALETTE_PRESETS.forEach { preset ->
            val light = coursePalettesFor(preset.id, dark = false)
            val dark = coursePalettesFor(preset.id, dark = true)
            assertEquals(12, light.size)
            assertEquals(12, dark.size)
            light.forEach { p ->
                assertTrue("light container should be brighter than title for ${preset.id}", p.container.luminance() > p.title.luminance())
            }
            dark.forEach { p ->
                assertTrue("dark title should be brighter than container for ${preset.id}", p.title.luminance() > p.container.luminance())
            }
        }
    }

    @Test
    fun customHexDerivesReadableLightAndDarkPalettes() {
        val light = coursePaletteFromHex("#E11D48", dark = false)
        val dark = coursePaletteFromHex("#E11D48", dark = true)
        assertNotNull(light)
        assertNotNull(dark)
        assertTrue(light!!.container.luminance() > light.title.luminance())
        assertTrue(dark!!.title.luminance() > dark.container.luminance())
        assertNull(coursePaletteFromHex("invalid", dark = false))
    }

    @Test
    fun paletteMapAppliesCustomOverrideAndAvoidsSameWeekCollision() {
        val courses = listOf(
            course("高等数学", listOf(1, 2)),
            course("大学英语", listOf(1, 2)),
            course("大学物理", listOf(1, 2)),
        )
        val style = ScheduleStyleConfig(
            paletteId = "ocean",
            courseColors = mapOf("高等数学" to "#F59E0B"),
        )
        val map = paletteMapForCourses(courses, style, dark = false)
        assertEquals(coursePaletteFromHex("#F59E0B", dark = false), map["高等数学"])
        assertNotEquals(map["大学英语"], map["大学物理"])
        assertNotEquals(map["高等数学"], map["大学英语"])
    }

    @Test
    fun unknownPaletteIdFallsBackToDefault() {
        val fallback = coursePalettesFor("unknown_id", dark = false)
        val defaultList = coursePalettesFor("default", dark = false)
        assertEquals(defaultList, fallback)
    }
}
