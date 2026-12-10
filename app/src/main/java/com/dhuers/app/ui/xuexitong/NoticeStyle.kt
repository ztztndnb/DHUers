package com.dhuers.app.ui.xuexitong

import androidx.compose.foundation.shape.RoundedCornerShape
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsBrand
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.xuexitong.NoticeCategory
import com.dhuers.app.data.xuexitong.NoticeFormat
import com.dhuers.app.data.xuexitong.XuexitongNotice
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.paletteFor

// 设计稿强调色：科技蓝
val NoticeBlue: Color get() = if (IsDark) CdsPalette.xuexitongToneBlue2 else CdsBrand.ink
val NoticeBlueSoft: Color get() = if (IsDark) CdsBrand.soft else com.dhuers.app.ui.theme.TintInfo
val NoticeBg: Color get() = CdsPalette.xuexitongBgBlue7
val NoticeCard: Color get() = CdsPalette.sharedBgGray
val NoticeHairline: Color get() = CdsPalette.xuexitongBgBlue2
val NoticeCapsule: Color get() = CdsPalette.xuexitongBgBlue
val NoticeInk: Color get() = CdsPalette.xuexitongBgBlue3
val NoticeSub: Color get() = CdsPalette.xuexitongGlassModeCardBgBlue

// 11–12sp 的 meta 文字按 WCAG AA 要 4.5:1。#718096 在白底只有 4.02、
// 在画布 #F7F8FA 上 3.78，属不合格；#667085 是 4.97 / 4.68，跨这两种底都过线。
val NoticeMeta: Color get() = CdsPalette.xuexitongBgBlue4

// 只用于「非文字」场景（图标 tint、轨道、占位装饰）。任何会被阅读的小字
// 都不该用它：它在白底只有 2.26:1，正是 P4 那批不合格文字的来源。
val NoticeFaint: Color get() = CdsPalette.xuexitongBgBlue5

// 作业红：原来的 #E53E3E 落在 #FFF5F5 上只有 3.86:1，#C53030 是 5.11:1。
val NoticeDangerFg: Color get() = if (IsDark) CdsPalette.xuexitongToneRed else CdsRole.danger
val NoticeDangerBg: Color get() = if (IsDark) CdsRole.dangerSoft else com.dhuers.app.ui.theme.TintDangerSoft
val NoticeDangerBorder: Color get() = CdsPalette.xuexitongBgRed
val NoticeNeutral: Color get() = CdsPalette.xuexitongBgBlue6

/** 玻璃卡外缘描边：白卡落在浅灰背景上，需要一点冷灰对比才看得出玻璃边 */
val GlassEdgeShadow: Color get() = if (IsDark) com.dhuers.app.ui.theme.FillFaint else CdsPalette.xuexitongToneBlue.copy(alpha = 0.1f)

val NoticeCardShape = RoundedCornerShape(CdsRadius.composer)
val NoticeSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

data class NoticeCourseVisual(
    val courseName: String,
    val base: Color,
    val pillBg: Color,
    val pillText: Color,
)

/** 设计稿指定的课表马卡龙联动色；其余课程沿用应用既有课程色。 */
fun courseBaseColor(courseName: String): Color = when {
    courseName.isBlank() -> NoticeNeutral
    courseName.contains("软件工程") -> CdsPalette.xuexitongcourseBaseColoToneRed2
    courseName.contains("WEB应用开发", ignoreCase = true) ||
        courseName.contains("WEB 应用开发", ignoreCase = true) -> CdsPalette.xuexitongcourseBaseColoToneRed
    courseName.contains("计算机网络") -> CdsPalette.xuexitongcourseBaseColoTonePink
    courseName.contains("操作系统") -> CdsBrand.border
    else -> paletteFor(courseName).container
}

fun noticeCourseVisual(notice: XuexitongNotice, courses: List<CourseBlock>): NoticeCourseVisual {
    val name = NoticeFormat.matchCourseName(
        notice.title,
        notice.content,
        courses.map { it.name },
    )
    val base = courseBaseColor(name)
    return NoticeCourseVisual(
        courseName = name,
        base = base,
        pillBg = if (IsDark) lerp(base, Color.Black, 0.55f) else lerp(base, Color.White, 0.55f),
        pillText = if (IsDark) lerp(base, Color.White, 0.40f) else lerp(base, Color.Black, 0.48f),
    )
}

data class CategoryStyle(val bg: Color, val fg: Color, val border: Color)

fun categoryStyle(category: NoticeCategory): CategoryStyle = when (category) {
    NoticeCategory.HOMEWORK -> CategoryStyle(NoticeDangerBg, NoticeDangerFg, NoticeDangerBorder)
    NoticeCategory.SIGNIN -> CategoryStyle(NoticeBlueSoft, NoticeBlue, NoticeBlue.copy(alpha = 0.35f))
    NoticeCategory.ANNOUNCEMENT -> CategoryStyle(NoticeCapsule, NoticeSub, NoticeHairline)
    NoticeCategory.OTHER -> CategoryStyle(NoticeCapsule, NoticeMeta, NoticeHairline)
}
