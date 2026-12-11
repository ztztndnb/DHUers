package com.dhuers.app.ui.schedule

import com.dhuers.app.data.model.CourseBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleDisplayResolverTest {

    private fun block(
        name: String,
        day: Int,
        start: Int,
        end: Int,
        weeks: List<Int>,
        isOneOff: Boolean = false,
    ) = CourseBlock(
        name = name,
        teacher = "李老师",
        place = "二教201",
        campus = "松江校区",
        dayOfWeek = day,
        startPeriod = start,
        endPeriod = end,
        weeks = weeks,
        weeksText = "",
        isOneOff = isOneOff,
    )

    @Test
    fun disabledFlagReturnsNoInactiveCourses() {
        val active = listOf(block("高数", 1, 1, 2, listOf(1, 2, 3)))
        val other = block("大物实验", 2, 3, 4, listOf(4, 5))
        val res = resolveWeekDisplayCourses(
            allCourses = active + other,
            hiddenKeys = emptySet(),
            week = 2,
            activeCourses = active,
            showNonCurrentWeek = false,
        )
        assertEquals(active, res.active)
        assertTrue(res.inactive.isEmpty())
    }

    @Test
    fun inactiveCourseYieldsToActiveCourseOnOverlap() {
        val active = listOf(block("高数", 1, 1, 2, listOf(2)))
        val overlap = block("线性代数", 1, 2, 3, listOf(3))
        val freeSlot = block("英语", 2, 1, 2, listOf(3))
        val oneOff = block("临时补课", 3, 1, 2, listOf(4), isOneOff = true)

        val res = resolveWeekDisplayCourses(
            allCourses = active + listOf(overlap, freeSlot, oneOff),
            hiddenKeys = emptySet(),
            week = 2,
            activeCourses = active,
            showNonCurrentWeek = true,
        )
        assertEquals(listOf("英语"), res.inactive.map { it.name })
    }

    @Test
    fun multipleOverlappingInactiveCoursesPreferNearestWeek() {
        val farCourse = block("远处课程", 3, 5, 6, listOf(10, 11))
        val nearCourse = block("下周课程", 3, 5, 6, listOf(4, 5))
        val res = resolveWeekDisplayCourses(
            allCourses = listOf(farCourse, nearCourse),
            hiddenKeys = emptySet(),
            week = 3,
            activeCourses = emptyList(),
            showNonCurrentWeek = true,
        )
        assertEquals(listOf("下周课程"), res.inactive.map { it.name })
    }

    @Test
    fun selectPreviewPeriodRangePicksBusiestFourPeriodWindow() {
        val afternoon = listOf(
            block("课程A", 1, 5, 6, listOf(1)),
            block("课程B", 2, 7, 8, listOf(1)),
        )
        assertEquals(5..8, selectPreviewPeriodRange(afternoon, emptyList(), windowSize = 4, maxPeriod = 13))
        assertEquals(1..4, selectPreviewPeriodRange(emptyList(), emptyList(), windowSize = 4, maxPeriod = 13))
    }
}
