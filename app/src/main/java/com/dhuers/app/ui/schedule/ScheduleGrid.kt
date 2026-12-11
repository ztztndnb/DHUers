package com.dhuers.app.ui.schedule

import androidx.compose.runtime.LaunchedEffect
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsRadius
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.dhuers.app.data.local.HolidayRepo
import com.dhuers.app.ui.common.rememberEmilEnter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import java.time.LocalTime

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsBrand
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.local.CardBottomStyle
import com.dhuers.app.data.local.CardSurfaceStyle
import com.dhuers.app.data.local.GridLineStyle
import com.dhuers.app.data.local.ScheduleStyleConfig
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CoursePalette
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.paletteFor
import java.time.LocalDate

private val DAY_CHARS = listOf("一", "二", "三", "四", "五", "六", "日")
private val MONTH_EN = listOf(
    "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
)

private val RowHeight = 64.dp

/** 供排课面板把课表滚到当前草稿时段用（网格行高 + 表头高度） */
internal val ScheduleRowHeight = RowHeight
internal fun scheduleRowHeightFor(style: ScheduleStyleConfig): Dp =
    style.rowHeightDp
        .coerceIn(ScheduleStyleConfig.MIN_ROW_HEIGHT_DP, ScheduleStyleConfig.MAX_ROW_HEIGHT_DP)
        .dp
private val LeftColumnWidth = 58.dp
/** 横轴（表头）行高：配合表头文字的显式 lineHeight 收紧，由原 60dp 降到 46dp */
private val HeaderHeight = 46.dp
internal val ScheduleHeaderHeight = HeaderHeight

/** 今日强调（示例图的暖红） */
private val TodayAccent: Color
    get() = if (IsDark) CdsRole.danger else CdsRole.danger

/** 当前时间线：比今日强调再亮一点，压在课程卡上也看得清 */
private val NowLineColor: Color
    get() = if (IsDark) CdsRole.danger else CdsRole.danger

private fun nowMinuteOfDay(): Int {
    val now = LocalTime.now()
    return now.hour * 60 + now.minute
}

/**
 * 当前时刻在网格里的纵向像素位置。
 *
 * 行高是按「节次」等分的，不是按真实分钟等分，所以只能节内插值：
 *   - 落在某一节内 → 该行内按 (now - start) / (end - start) 取比例
 *   - 落在课间     → 吸附到下一节行顶（课间没有独立高度可分）
 *   - 第一节课前 / 最后一节后 / 超出当前可见节次范围 → null，整条线不画
 */
private fun nowLineY(
    periodTimes: List<PeriodTime>,
    rowPx: Float,
    nowMinutes: Int,
    firstPeriod: Int = 1,
    visibleCount: Int = periodTimes.size,
): Float? {
    if (periodTimes.isEmpty() || rowPx <= 0f || visibleCount <= 0) return null
    val dayStart = periodTimes.first().let { it.startHour * 60 + it.startMinute }
    val dayEnd = periodTimes.last().let { it.endHour * 60 + it.endMinute }
    if (nowMinutes < dayStart || nowMinutes > dayEnd) return null

    var rawY: Float? = null
    for (index in periodTimes.indices) {
        val pt = periodTimes[index]
        val start = pt.startHour * 60 + pt.startMinute
        val end = pt.endHour * 60 + pt.endMinute
        if (nowMinutes in start..end) {
            val frac = (nowMinutes - start).toFloat() / (end - start).coerceAtLeast(1)
            rawY = index * rowPx + frac * rowPx
            break
        }
        val next = periodTimes.getOrNull(index + 1) ?: continue
        val nextStart = next.startHour * 60 + next.startMinute
        if (nowMinutes > end && nowMinutes < nextStart) {
            rawY = (index + 1) * rowPx
            break
        }
    }
    val shiftedY = (rawY ?: return null) - (firstPeriod - 1) * rowPx
    val maxY = visibleCount * rowPx
    return shiftedY.takeIf { it in 0f..maxY }
}

/**
 * 当前时间线：只画在「今天」那一列里的横线 + 左端圆点。
 *
 * 列宽要跟 Row 里的布局对齐：左边 leftColumnWidth 时间列，然后每天一条 1dp 竖线槽
 * + 一个 weight(1f) 的日列。所以第 index 天的起点是
 *   left + index * (colW + 1dp) + 1dp
 *
 * 单独抽成一个 composable，是为了让「每 20 秒更新一次现在几点」
 * 只重组这一条线，不带着整张网格一起重算。
 */
@Composable
private fun NowTimeLine(
    periodTimes: List<PeriodTime>,
    rowPx: Float,
    todayDay: Int,
    firstDay: Int,
    dayCount: Int,
    leftColumnWidth: Dp = LeftColumnWidth,
    firstPeriod: Int = 1,
    visibleCount: Int = periodTimes.size,
    /** 只有「本周」这一页才画；好友课表翻到别的周时不画 */
    showNowLine: Boolean = true,
) {
    if (!showNowLine) return
    // todayDay 为 0（today == null）或落在隐藏的周末 → 不画
    if (todayDay <= 0) return
    if (todayDay < firstDay || todayDay >= firstDay + dayCount) return

    val nowMinutes by produceState(initialValue = nowMinuteOfDay()) {
        while (true) {
            value = nowMinuteOfDay()
            delay(20_000)
        }
    }
    val lineY = nowLineY(
        periodTimes = periodTimes,
        rowPx = rowPx,
        nowMinutes = nowMinutes,
        firstPeriod = firstPeriod,
        visibleCount = visibleCount,
    ) ?: return

    val density = LocalDensity.current
    val leftPx = with(density) { leftColumnWidth.toPx() }
    val divPx = with(density) { 1.dp.toPx() }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(9.dp)
            .offset { IntOffset(0, (lineY - 4.5.dp.toPx()).roundToInt()) },
    ) {
        val days = dayCount.coerceAtLeast(1)
        val colW = ((size.width - leftPx - days * divPx) / days).coerceAtLeast(1f)
        val index = (todayDay - firstDay).coerceIn(0, days - 1)
        val x0 = leftPx + index * (colW + divPx) + divPx
        val x1 = x0 + colW
        val cy = size.height / 2f

        drawLine(
            color = NowLineColor,
            start = Offset(x0, cy),
            end = Offset(x1, cy),
            strokeWidth = 1.4.dp.toPx(),
        )
        drawCircle(
            color = NowLineColor,
            radius = 3.2.dp.toPx(),
            center = Offset(x0, cy),
        )
    }
}

/** 白色网格底 + 浅灰网格线 */
private val GridBg: Color
    get() = if (IsDark) com.dhuers.app.ui.theme.FillSubtle else Color.White
private val GridLine: Color
    get() = if (IsDark) Color.White.copy(alpha = 0.08f) else com.dhuers.app.ui.theme.TintNeutral

/**
 * 二维网格（对照参考图）：
 * - 交叉角：月份（数字 + 英文缩写），强调色
 * - 横轴：单字星期 + 日期 + 圆点；周六/周日使用强调色；今日为“今” + 暖红点
 * - 纵轴：无底色，大节次号 + 紧凑起止时间
 * - 白色网格底 + 浅灰网格线；课程为马卡龙色块，教师/教室沉底浅色遮罩内居中
 */
@Composable
fun ScheduleGrid(
    weekCourses: List<CourseBlock>,
    weekStart: LocalDate,
    today: LocalDate?,
    periodTimes: List<PeriodTime>,
    paletteMap: Map<String, CoursePalette> = emptyMap(),
    showWeekend: Boolean = true,
    draft: GridDraft? = null,
    onCourseClick: (CourseBlock) -> Unit,
    /** 长按课程：弹出「查看详情 / 删除」二级菜单。默认空实现保持向下兼容。 */
    onCourseLongClick: (CourseBlock) -> Unit = {},
    /**
     * 被停课 / 被调走的课程：stableKey 映射到占位说明。
     *
     * 这些格子**仍然画出来**，只是换成灰色占位样式：
     *   · 停课 → 「已停课」
     *   · 调走 → 「已调至周四 第3-4节」
     * 这样用户能看见、能点进去撤销，而不是课凭空消失、以为数据丢了。
     */
    placeholderNotes: Map<String, String> = emptyMap(),
    /** 是否画「现在」这条红线：只有正在看本周时才该出现 */
    showNowLine: Boolean = true,
    /** 是否在表头标注法定节假日 */
    holidayMark: Boolean = true,
    /** 是否标注调休补班日（可单独关掉） */
    holidayRestMark: Boolean = true,
    /** 被单独取消标注的日期（yyyy-MM-dd） */
    hiddenHolidays: Set<String> = emptySet(),
    /** 非本周课程列表（置灰展示，不抢占本周课程槽位） */
    inactiveCourses: List<CourseBlock> = emptyList(),
    /** 课表样式配置（默认值与 v1.0.2 视觉保持一致） */
    style: ScheduleStyleConfig = ScheduleStyleConfig(),
    /** 可选的展示节次窗口（用于样式设置页实时预览切片） */
    periodRange: IntRange? = null,
    modifier: Modifier = Modifier,
) {
    // 只由设置决定：勾选“显示周六 / 周日”就恒显示 7 列（即使当周末没课），
    // 避免列数随周次忽宽忽窄、也避免开关看起来“失灵”。
    val shownDays = if (showWeekend) 1..7 else 1..5
    val rowHeight = scheduleRowHeightFor(style)
    val leftColumnWidth = if (style.showTimeAxis) LeftColumnWidth else 32.dp
    val visibleRange = periodRange?.takeIf { !it.isEmpty() } ?: 1..maxOf(
        8,
        weekCourses.maxOfOrNull { it.endPeriod } ?: 8,
        inactiveCourses.maxOfOrNull { it.endPeriod } ?: 8,
    )
    val visibleCount = visibleRange.count()
    val firstPeriod = visibleRange.first
    val narrow = shownDays.last > 5
    val headerBg = if (IsDark) com.dhuers.app.ui.theme.TintNeutral else Color.White
    val weekendColor = BrandGreen

    // ── 节假日：先同步读本地缓存（毫秒级，不闪），再后台补一次网络
    // ★ 一周可能跨年：12/28 那一周的周五已经是次年 1/1，
    //   只按 weekStart.year 取会漏掉元旦，所以两年都取。
    val hctx = LocalContext.current
    val holidayYears = remember(weekStart) {
        val a = weekStart.year
        val b = weekStart.plusDays(6).year
        if (a == b) listOf(a) else listOf(a, b)
    }
    var holidays by remember(weekStart) {
        mutableStateOf(holidayYears.flatMap { HolidayRepo.cached(hctx, it).orEmpty() })
    }
    LaunchedEffect(weekStart) {
        val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            holidayYears.flatMap { HolidayRepo.load(hctx, it) }
        }
        if (fresh.isNotEmpty()) holidays = fresh
    }
    val holidayMap = remember(holidays) { holidays.associateBy { it.date } }

    Column(modifier) {
        // ---- 横轴：交叉角月份（强调色）+ 单字星期 + 日期 + 圆点 ----
        Row(
            Modifier
                .fillMaxWidth()
                .height(HeaderHeight)
                .background(headerBg)
        ) {
            Box(
                Modifier
                    .width(leftColumnWidth)
                    .fillMaxHeight(),
                // 月份始终居中于两轴交点
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${weekStart.monthValue}",
                        fontSize = if (style.showTimeAxis) 20.sp else 17.sp,
                        lineHeight = if (style.showTimeAxis) 21.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = BrandGreen,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (style.showTimeAxis) {
                        Text(
                            MONTH_EN[weekStart.monthValue - 1],
                            fontSize = 9.sp,
                            lineHeight = 10.sp,
                            letterSpacing = 1.sp,
                            color = BrandGreen.copy(alpha = 0.65f),
                        )
                    }
                }
            }
            shownDays.forEach { day ->
                val date = weekStart.plusDays((day - 1).toLong())
                val isToday = today != null && today == date
                val isWeekend = day >= 6
                val dateKey = date.toString()
                // 总开关关掉 / 这一天被单独取消，都不画标记
                val hol = if (dateKey in hiddenHolidays) null else {
                    holidayMap[dateKey]?.takeIf { it.off && holidayMark || !it.off && holidayRestMark }
                }
                val holidayInk = when {
                    hol == null -> null
                    hol.off -> com.dhuers.app.ui.theme.cds.CdsRole.danger   // 法定放假：正红
                    else -> com.dhuers.app.ui.theme.cds.CdsRole.warning      // 调休上班：琥珀
                }
                val dayColor = when {
                    isToday -> TodayAccent
                    isWeekend -> weekendColor
                    else -> InkMid
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (isToday) "今" else DAY_CHARS[day - 1],
                            // 横轴字号：14.3sp 调小 20% → 11.44sp
                            fontSize = 11.44.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (isToday || isWeekend) FontWeight.SemiBold else FontWeight.Medium,
                            color = dayColor,
                        )
                        Text(
                            "${date.dayOfMonth}",
                            // 横轴字号：10.4sp 调小 20% → 8.32sp
                            fontSize = 8.32.sp,
                            lineHeight = 10.sp,
                            color = when {
                                isToday -> TodayAccent
                                holidayInk != null -> holidayInk
                                isWeekend -> weekendColor.copy(alpha = 0.75f)
                                else -> InkGray
                            },
                            fontWeight = if (holidayInk != null) FontWeight.Bold else FontWeight.Normal,
                        )
                        Spacer(Modifier.height(CdsSpace.hairline))
                        if (hol != null && holidayInk != null) {
                            // 节假日小胶囊：法定写节日名前两个字，调休写「班」
                            val enter = rememberEmilEnter(day, key = hol.date)
                            Box(
                                Modifier
                                    .graphicsLayer {
                                        alpha = enter
                                        val sc = 0.86f + 0.14f * enter
                                        scaleX = sc
                                        scaleY = sc
                                    }
                                    .clip(RoundedCornerShape(CdsRadius.xs))
                                    .background(holidayInk)
                                    .padding(horizontal = CdsSpace.hairline),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (hol.off) hol.name.take(2) else "班",
                                    fontSize = 6.5.sp,
                                    lineHeight = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                )
                            }
                        } else {
                            Box(
                                Modifier
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isToday -> TodayAccent
                                            else -> InkGray.copy(alpha = 0.35f)
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        }

        if (style.gridLineStyle == GridLineStyle.NONE) {
            HorizontalDivider(thickness = 0.5.dp, color = GridLine)
        }

        // ---- 主体：时间轴（无底色）+ 网格区域 ----
        val density = LocalDensity.current
        val rowPx = with(density) { rowHeight.toPx() }
        val leftPx = with(density) { leftColumnWidth.toPx() }
        val divPx = with(density) { 1.dp.toPx() }
        Box(
            Modifier
                .fillMaxWidth()
                .height(rowHeight * visibleCount)
        ) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(leftColumnWidth)
                        .fillMaxHeight()
                ) {
                    for (p in visibleRange) {
                        val pt = periodTimes.getOrNull(p - 1)
                        Box(
                            Modifier.fillMaxWidth().height(rowHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            val compactAxis = style.rowHeightDp <= 44
                            if (style.showTimeAxis) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    // 节次号：行高紧凑时适当收小字号，防止 36dp 下裁切
                                    Text(
                                        "$p",
                                        fontSize = if (compactAxis) 12.sp else 15.sp,
                                        lineHeight = if (compactAxis) 13.sp else 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = InkDark,
                                    )
                                    if (!compactAxis) {
                                        Spacer(Modifier.height(CdsSpace.hairline))
                                    }
                                    // 上课 / 下课时间紧凑排列
                                    Text(
                                        pt?.startText() ?: " ",
                                        fontSize = if (compactAxis) 8.sp else 9.sp,
                                        lineHeight = if (compactAxis) 9.sp else 10.sp,
                                        color = InkMid,
                                    )
                                    Text(
                                        pt?.endText() ?: " ",
                                        fontSize = if (compactAxis) 8.sp else 9.sp,
                                        lineHeight = if (compactAxis) 9.sp else 10.sp,
                                        color = InkGray,
                                    )
                                }
                            } else {
                                Text(
                                    "$p",
                                    fontSize = if (compactAxis) 13.sp else 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = InkDark,
                                )
                            }
                        }
                    }
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(GridBg)
                ) {
                    if (style.gridLineStyle == GridLineStyle.DASHED) {
                        val days = shownDays.count().coerceAtLeast(1)
                        val dashEffect = remember {
                            PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        }
                        val lineColor = GridLine
                        Canvas(Modifier.fillMaxSize()) {
                            val colW = ((size.width - days * divPx) / days).coerceAtLeast(1f)
                            for (i in 0 until days) {
                                val x = i * (colW + divPx) + divPx / 2f
                                drawLine(
                                    color = lineColor,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = divPx,
                                    pathEffect = dashEffect,
                                )
                            }
                            for (r in 0 until visibleCount) {
                                val y = r * rowPx + divPx / 2f
                                drawLine(
                                    color = lineColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = divPx,
                                    pathEffect = dashEffect,
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxSize()) {
                        shownDays.forEach { day ->
                            // 竖向网格线槽位：SOLID 画实线，DASHED/NONE 保留 1dp 透明占位，防止卡片水平跳动
                            when (style.gridLineStyle) {
                                GridLineStyle.SOLID -> Box(
                                    Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(GridLine)
                                )
                                GridLineStyle.DASHED, GridLineStyle.NONE -> Spacer(
                                    Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                )
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                // 横向网格线（底层，仅 SOLID 模式逐行绘制）
                                if (style.gridLineStyle == GridLineStyle.SOLID) {
                                    Column(Modifier.fillMaxSize()) {
                                        repeat(visibleCount) {
                                            Box(Modifier.fillMaxWidth().height(rowHeight)) {
                                                HorizontalDivider(thickness = 1.dp, color = GridLine)
                                            }
                                        }
                                    }
                                }
                                val cardPadV = if (style.rowHeightDp <= 40) 2.dp else 3.dp
                                // 非本周课程卡（置灰渲染，位于本周课程下层）
                                inactiveCourses
                                    .filter {
                                        it.dayOfWeek == day &&
                                            it.endPeriod >= visibleRange.first &&
                                            it.startPeriod <= visibleRange.last
                                    }
                                    .forEach { course ->
                                        val clampedStart = course.startPeriod.coerceAtLeast(visibleRange.first)
                                        val clampedEnd = course.endPeriod.coerceAtMost(visibleRange.last)
                                        val top = ((clampedStart - firstPeriod) * rowHeight.value).dp + cardPadV
                                        val cardHeight =
                                            (((clampedEnd - clampedStart + 1) * rowHeight.value).dp - cardPadV * 2)
                                                .coerceAtLeast(18.dp)
                                        InactiveCourseCard(
                                            course = course,
                                            narrow = narrow,
                                            style = style,
                                            modifier = Modifier
                                                .offset(y = top)
                                                .height(cardHeight)
                                                .padding(horizontal = CdsSpace.hairline),
                                            onClick = { onCourseClick(course) },
                                            onLongClick = { onCourseLongClick(course) },
                                        )
                                    }
                                // 本周课程卡：位置与高度严格由节次决定
                                weekCourses
                                    .filter {
                                        it.dayOfWeek == day &&
                                            it.endPeriod >= visibleRange.first &&
                                            it.startPeriod <= visibleRange.last
                                    }
                                    .forEach { course ->
                                        val clampedStart = course.startPeriod.coerceAtLeast(visibleRange.first)
                                        val clampedEnd = course.endPeriod.coerceAtMost(visibleRange.last)
                                        val top = ((clampedStart - firstPeriod) * rowHeight.value).dp + cardPadV
                                        val cardHeight =
                                            (((clampedEnd - clampedStart + 1) * rowHeight.value).dp - cardPadV * 2)
                                                .coerceAtLeast(18.dp)
                                        CourseCard(
                                            course = course,
                                            narrow = narrow,
                                            paletteMap = paletteMap,
                                            style = style,
                                            modifier = Modifier
                                                .offset(y = top)
                                                .height(cardHeight)
                                                .padding(horizontal = CdsSpace.hairline),
                                            onClick = { onCourseClick(course) },
                                            onLongClick = { onCourseLongClick(course) },
                                            placeholderNote = placeholderNotes[course.stableKey],
                                        )
                                    }
                                // 排课草稿：半透明幽灵卡，压在真课程上面才看得见冲突
                                draft?.slots?.forEachIndexed { index, slot ->
                                    if (slot.day != day) return@forEachIndexed
                                    if (slot.end < visibleRange.first || slot.start > visibleRange.last) {
                                        return@forEachIndexed
                                    }
                                    val clampedStart = slot.start.coerceAtLeast(visibleRange.first)
                                    val clampedEnd = slot.end.coerceAtMost(visibleRange.last)
                                    val top = ((clampedStart - firstPeriod) * rowHeight.value).dp + cardPadV
                                    val cardHeight =
                                        (((clampedEnd - clampedStart + 1) * rowHeight.value).dp - cardPadV * 2)
                                            .coerceAtLeast(18.dp)
                                    GhostCard(
                                        title = draft.label.ifBlank { "新建课程" },
                                        place = draft.place,
                                        day = slot.day,
                                        start = slot.start,
                                        end = slot.end,
                                        conflict = index in draft.conflictIndexes,
                                        active = index == draft.activeIndex,
                                        narrow = narrow,
                                        modifier = Modifier
                                            .offset(y = top)
                                            .height(cardHeight)
                                            .padding(horizontal = CdsSpace.hairline),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── 当前时间线 ──────────────────────────────────────────
            // 只画在「今天」那一列里，不是整行——整行横穿会把别的日子也划一道。
            NowTimeLine(
                periodTimes = periodTimes,
                rowPx = rowPx,
                todayDay = today?.dayOfWeek?.value ?: 0,
                firstDay = shownDays.first,
                dayCount = shownDays.count(),
                leftColumnWidth = leftColumnWidth,
                firstPeriod = firstPeriod,
                visibleCount = visibleCount,
                showNowLine = showNowLine && style.showNowLine,
            )

            // 手势层：整个网格一块画布，按坐标换算成「周几 + 第几节」
            if (draft != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(draft, rowPx, leftPx, visibleRange, shownDays) {
                            fun hit(pos: Offset): Pair<Int, Int>? {
                                val x = pos.x - leftPx
                                if (x < 0f) return null
                                val colW = size.width - leftPx
                                if (colW <= 0f) return null
                                val day = (x / (colW / shownDays.count())).toInt() + shownDays.first
                                val period = (pos.y / rowPx).toInt() + firstPeriod
                                return day.coerceIn(shownDays.first, shownDays.last) to
                                    period.coerceIn(visibleRange.first, visibleRange.last)
                            }

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val at = hit(down.position) ?: return@awaitEachGesture
                                // 命中的是不是已有草稿块？靠几何判断，不额外铺热区
                                val y = down.position.y
                                val draftHit = draft.slots.indexOfFirst { s ->
                                    if (s.day != at.first) return@indexOfFirst false
                                    if (s.end < visibleRange.first || s.start > visibleRange.last) {
                                        return@indexOfFirst false
                                    }
                                    val startY = (s.start.coerceAtLeast(visibleRange.first) - firstPeriod) * rowPx
                                    val endY = (s.end.coerceAtMost(visibleRange.last) - firstPeriod + 1) * rowPx
                                    y >= startY && y < endY
                                }
                                val mode = when {
                                    draftHit < 0 -> ArrangeDragMode.NEW
                                    else -> {
                                        val hitSlot = draft.slots[draftHit]
                                        val startY =
                                            (hitSlot.start.coerceAtLeast(visibleRange.first) - firstPeriod) * rowPx
                                        val endY =
                                            (hitSlot.end.coerceAtMost(visibleRange.last) - firstPeriod + 1) * rowPx
                                        when {
                                            y - startY < rowPx * 0.45f -> ArrangeDragMode.TOP
                                            endY - y < rowPx * 0.45f -> ArrangeDragMode.BOTTOM
                                            else -> ArrangeDragMode.MOVE
                                        }
                                    }
                                }
                                draft.onGesture(
                                    GridGesture.Down(
                                        at.first,
                                        at.second,
                                        draftHit.takeIf { it >= 0 },
                                        mode,
                                    )
                                )
                                var moved = false
                                drag(down.id) { change ->
                                    change.consume()
                                    hit(change.position)?.let {
                                        moved = true
                                        draft.onGesture(GridGesture.Drag(it.first, it.second))
                                    }
                                }
                                if (!moved) {
                                    // 只是点了一下空白格：按一下的范围当两节连堂
                                    draft.onGesture(
                                        GridGesture.Drag(
                                            at.first,
                                            (at.second + 1).coerceAtMost(visibleRange.last),
                                        )
                                    )
                                }
                                draft.onGesture(GridGesture.Up)
                            }
                        }
                )
            }
        }
    }
}

/** 排课草稿卡：半透明底 + 虚线感描边，与真课程明显区分；撞课转红 */
@Composable
private fun GhostCard(
    title: String,
    place: String,
    day: Int,
    start: Int,
    end: Int,
    conflict: Boolean,
    active: Boolean,
    narrow: Boolean,
    modifier: Modifier = Modifier,
) {
    val base = if (conflict) com.dhuers.app.ui.theme.TintDanger else BrandGreen
    val ink = if (conflict) com.dhuers.app.ui.theme.cds.CdsRole.danger else com.dhuers.app.ui.theme.cds.CdsBrand.ink
    Column(
        modifier
            .fillMaxWidth()
            .alpha(if (active) 0.96f else 0.80f)
            // 与课程卡同圆角：10dp（CDS panel）。原来 6dp，比正常课程卡小一圈，
            // 在画布模式下新建的课会显得"不是一个系统的"。
            .clip(RoundedCornerShape(CdsRadius.courseCell))
            .background(base.copy(alpha = if (conflict) 0.92f else 0.14f))
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = ink.copy(alpha = if (active) 0.95f else 0.45f),
                shape = RoundedCornerShape(CdsRadius.courseCell),
            )
            .padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (conflict) "⚠ 撞课" else title,
            fontSize = if (narrow) 9.sp else 10.5.sp,
            lineHeight = if (narrow) 11.sp else 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            "周${DAY_CHARS[(day - 1).coerceIn(0, 6)]} $start-${end}节",
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink.copy(alpha = 0.85f),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        if (place.isNotBlank()) {
            Text(
                place,
                fontSize = 9.sp,
                lineHeight = 10.sp,
                color = ink.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.sm))
                    .background(Color.White.copy(alpha = 0.55f))
                    .padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 马卡龙课程卡：淡色底 + 同色系深色文字；名称顶部居中，教师/教室可沉底浅色遮罩或直排内联 */
@Composable
private fun CourseCard(
    course: CourseBlock,
    narrow: Boolean,
    paletteMap: Map<String, CoursePalette>,
    style: ScheduleStyleConfig = ScheduleStyleConfig(),
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    /** 非空表示这是「已停课 / 已调走」的占位格：换成灰底、写说明 */
    placeholderNote: String? = null,
) {
    val pal = paletteMap[course.name] ?: paletteFor(course.name)
    val isPh = placeholderNote != null
    val shape = RoundedCornerShape(
        style.cardCornerDp.coerceIn(ScheduleStyleConfig.MIN_CORNER_DP, ScheduleStyleConfig.MAX_CORNER_DP).dp
    )
    val scale = style.fontScale.coerceIn(ScheduleStyleConfig.MIN_FONT_SCALE, ScheduleStyleConfig.MAX_FONT_SCALE)
    val alpha = style.cardAlpha.coerceIn(ScheduleStyleConfig.MIN_CARD_ALPHA, ScheduleStyleConfig.MAX_CARD_ALPHA)
    val containerColor = pal.container.copy(alpha = alpha)

    val showTeacher = style.showTeacher && course.teacher.isNotBlank()
    val showPlace = style.showPlace && course.place.isNotBlank()
    val hasMeta = showTeacher || showPlace

    val surfaceModifier = when {
        isPh -> Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CdsPalette.scheduleCourseCardBgGray)
            .border(
                0.5.dp,
                com.dhuers.app.ui.theme.cds.CdsBorder.hairline,
                shape,
            )
        else -> when (style.cardSurface) {
            CardSurfaceStyle.SHADOW -> Modifier
                // CDS：双层阴影（近场硬边 + 远场弥散）
                .then(com.dhuers.app.ui.theme.cds.CdsShadow.sm(shape))
                .fillMaxWidth()
                .clip(shape)
                .background(containerColor)
            CardSurfaceStyle.BORDER -> Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(containerColor)
                .border(
                    width = 1.dp,
                    color = pal.title.copy(alpha = if (IsDark) 0.36f else 0.24f),
                    shape = shape,
                )
            CardSurfaceStyle.FLAT -> Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(containerColor)
        }
    }

    Column(
        modifier
            .then(surfaceModifier)
            // 占位格也要能点：点开详情才能撤销；长按仍是二级菜单
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        // 课程名（一级，顶部居中）；调课来的课右上角带「调」角标
        Box(Modifier.fillMaxWidth()) {
            Text(
                course.name,
                fontSize = ((if (narrow) 10f else 12f) * scale).sp,
                lineHeight = ((if (narrow) 12f else 14f) * scale).sp,
                fontWeight = FontWeight.Bold,
                color = if (isPh) InkGray else pal.title,
                maxLines = if (!isPh && !hasMeta && (!style.showTeacher || !style.showPlace)) {
                    if (narrow) 4 else 3
                } else {
                    if (narrow) 3 else 2
                },
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    // 调课块左右收至 6dp：角标不压文字，同时能放下两个字
                    .padding(
                        horizontal = if (course.isOneOff && !isPh) 6.dp else 4.dp,
                        vertical = if (style.rowHeightDp <= 40) 2.dp else 4.dp,
                    ),
            )
            if (course.isOneOff && !isPh) {
                // 一次性调课 / 补课：单周课程，右上角标出来
                Text(
                    "调",
                    fontSize = ((if (narrow) 7f else 8f) * scale).sp,
                    lineHeight = ((if (narrow) 8f else 9f) * scale).sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.title,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = CdsSpace.hairline, top = CdsSpace.hairline)
                        .clip(RoundedCornerShape(CdsRadius.xs))
                        .background(pal.title.copy(alpha = 0.18f))
                        .padding(horizontal = CdsSpace.hairline),
                )
            }
        }
        // 占位格：底部写「已停课」/「已调至周四 第3-4节」，替代教师教室
        if (isPh) {
            Spacer(Modifier.weight(1f).heightIn(min = 2.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(CdsPalette.scheduleCourseCardBgBlue)
                    .padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    placeholderNote.orEmpty(),
                    fontSize = ((if (narrow) 8f else 9f) * scale).sp,
                    lineHeight = ((if (narrow) 10f else 11f) * scale).sp,
                    fontWeight = FontWeight.Medium,
                    color = InkMid,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (hasMeta) {
            when (style.bottomBarStyle) {
                CardBottomStyle.FROSTED -> {
                    Spacer(Modifier.weight(1f).heightIn(min = 2.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            // 深色模式改用黑遮罩（压暗），浅色仍用白遮罩（提亮），随卡片透明度联动微调
                            .background(
                                if (IsDark) Color.Black.copy(alpha = 0.32f * alpha)
                                else Color.White.copy(alpha = 0.50f * alpha)
                            )
                            .padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (showTeacher) {
                            Text(
                                course.teacher,
                                fontSize = (9f * scale).sp,
                                lineHeight = (10f * scale).sp,
                                color = pal.body,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (showPlace) {
                            Text(
                                course.place,
                                fontSize = ((if (narrow) 8f else 9f) * scale).sp,
                                lineHeight = ((if (narrow) 9f else 11f) * scale).sp,
                                color = pal.body.copy(alpha = 0.85f),
                                maxLines = if (narrow) 3 else 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                CardBottomStyle.INLINE -> {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        if (showTeacher) {
                            Text(
                                course.teacher,
                                fontSize = (9f * scale).sp,
                                lineHeight = (10f * scale).sp,
                                color = pal.body,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (showPlace) {
                            Text(
                                course.place,
                                fontSize = ((if (narrow) 8f else 9f) * scale).sp,
                                lineHeight = ((if (narrow) 9f else 11f) * scale).sp,
                                color = pal.body.copy(alpha = 0.85f),
                                maxLines = if (narrow) 3 else 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 非本周课程卡：中性低饱和置灰底 + 细描边 + 右上角「非本周」徽标，支持点击详情与长按菜单 */
@Composable
private fun InactiveCourseCard(
    course: CourseBlock,
    narrow: Boolean,
    style: ScheduleStyleConfig = ScheduleStyleConfig(),
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val shape = RoundedCornerShape(
        style.cardCornerDp.coerceIn(ScheduleStyleConfig.MIN_CORNER_DP, ScheduleStyleConfig.MAX_CORNER_DP).dp
    )
    val scale = style.fontScale.coerceIn(ScheduleStyleConfig.MIN_FONT_SCALE, ScheduleStyleConfig.MAX_FONT_SCALE)
    val bgColor = if (IsDark) {
        com.dhuers.app.ui.theme.TintNeutral.copy(alpha = 0.72f)
    } else {
        com.dhuers.app.ui.theme.FillSubtle.copy(alpha = 0.88f)
    }
    val showTeacher = style.showTeacher && course.teacher.isNotBlank()
    val showPlace = style.showPlace && course.place.isNotBlank()
    val hasMeta = showTeacher || showPlace

    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(0.8.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                course.name,
                fontSize = ((if (narrow) 9.5f else 11f) * scale).sp,
                lineHeight = ((if (narrow) 11.5f else 13f) * scale).sp,
                fontWeight = FontWeight.SemiBold,
                color = InkGray,
                maxLines = if (hasMeta) 2 else if (narrow) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 13.dp, bottom = 2.dp),
            )
            Text(
                "非本周",
                fontSize = ((if (narrow) 6.5f else 7.5f) * scale).sp,
                lineHeight = ((if (narrow) 7.5f else 8.5f) * scale).sp,
                fontWeight = FontWeight.Medium,
                color = InkGray,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = CdsSpace.hairline, top = CdsSpace.hairline)
                    .clip(RoundedCornerShape(CdsRadius.xs))
                    .background(InkGray.copy(alpha = if (IsDark) 0.22f else 0.14f))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            )
        }
        if (hasMeta) {
            if (style.bottomBarStyle == CardBottomStyle.FROSTED) {
                Spacer(Modifier.weight(1f).heightIn(min = 1.dp))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                if (showTeacher) {
                    Text(
                        course.teacher,
                        fontSize = (8.5f * scale).sp,
                        lineHeight = (9.5f * scale).sp,
                        color = InkGray.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                if (showPlace) {
                    Text(
                        course.place,
                        fontSize = ((if (narrow) 7.5f else 8.5f) * scale).sp,
                        lineHeight = ((if (narrow) 8.5f else 10f) * scale).sp,
                        color = InkGray.copy(alpha = 0.80f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
