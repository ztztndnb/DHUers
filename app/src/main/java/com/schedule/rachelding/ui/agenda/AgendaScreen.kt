package com.schedule.rachelding.ui.agenda

import androidx.compose.animation.core.animateFloatAsState
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import com.schedule.rachelding.ui.theme.cds.CdsLayout
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.FillSubtle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.data.TermSpec
import com.schedule.rachelding.data.local.mergedCourses
import com.schedule.rachelding.data.model.CourseBlock
import com.schedule.rachelding.data.model.PeriodTime
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.CoursePalette
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.ui.theme.appBackground
import com.schedule.rachelding.ui.theme.paletteFor
import com.schedule.rachelding.ui.theme.paletteMapForCourses
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/**
 * 日程页：今日课程时间轴 + 实时进度 + 上课提醒设置。
 *
 * 进度每 30 秒刷新一次，不做秒级——按分钟展示已足够，秒级会让整个列表持续重组。
 */
// 轮询间隔：10 秒。
//
// 原来 30 秒，最多会滞后 30 秒。而到达下课时刻前，
// 向上取整的剩余分钟会在整分钟边界上与小组件对不上（一个刚跳一个没跳）。
// 10 秒把这个顺序差压到可忽略，又不会像 1 秒那样吃电。

private const val TICK_MILLIS = 10_000L

private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private sealed interface AgendaRow {
    data class Course(
        val course: CourseBlock,
        val startText: String,
        val endText: String,
        val state: SlotState,
        val progress: Float,
    ) : AgendaRow

    data object Now : AgendaRow
}

private enum class SlotState { DONE, ONGOING, NEXT, LATER }

@Composable
fun AgendaScreen(
    viewModel: MainViewModel,
    /** 常用应用点击：id → 由 MainScaffold 决定切到哪个 tab / 哪一栏 */
    onQuickAction: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(LocalTime.now()) }
    var today by remember { mutableStateOf(LocalDate.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MILLIS)
            now = LocalTime.now()
            today = LocalDate.now()
        }
    }

    val settings = state.settings
    // ★ 必须走 mergedCourses，不能只取 state.schedule?.courses。
    //
    // 手动添加的课程存在 AppSettings.customCourses 里，不在教务课表缓存中。
    // 原来这一行只读教务课，导致「课表页能看到、日程页完全看不到」——
    // 两张页面对同一天给出不同答案。统一由 CourseMerge.kt 拼接。
    //
    // 包一层 remember：mergedCourses 在有手动课时会新建 list 对象，
    // 不记住的话下面 dayCourses 的 remember key 每次都变，白白重算。
    val courses = remember(state.schedule, settings.customCourses) {
        mergedCourses(state.schedule, settings)
    }
    val pts = settings.periodTimes()
    // ★ 开学日期必须走 termStartFor() 的兜底，不能直接读 termStartEpochDay。
    //
    // 原来写 settings.termStartEpochDay.takeIf { it > 0 }：
    // DataStore 里没有 term_start_epoch_day 时它是 0L，takeIf 直接变 null，
    // 于是 inTerm=false → dayCourses=emptyList()，日程页一片空白
    // （课表缓存其实完好，首页照样有课）。
    //
    // AppSettings.termStartFor() 本来就有兜底：缺值时回落到
    // TermCalculator.defaultTermStart(xnm, term)，第1学期取 8 月末所在周的周一。
    // MainViewModel 走的正是这条路，所以出现「首页有课、日程页空白」的不一致。
    val termSpec = state.term
        ?: state.schedule?.let { TermSpec(it.xnm, it.term) }
        ?: TermSpec(TermCalculator.autoTerm().xnm, TermCalculator.autoTerm().term)
    val termStart: LocalDate = settings.termStartFor(termSpec)
    val week = TermCalculator.weekOf(termStart, today)
    // termStart 已非空，这里只需判断「今天是否已到开学」以及周次是否越界。
    val inTerm = !today.isBefore(termStart) && week <= settings.termWeeks

    /**
     * 今天实际要上的课。
     *
     * ★ 必须套上「调课 / 停课」规则，否则会和课表页打架：
     *   课表里已经被你停掉的课，日程页照样列出来算「今天要上」，
     *   两张页面对同一天给出完全不同的答案。
     *
     * 用 applyAdjustments 统一处理：
     *   · 停课的 → 剔除（日程页不需要占位，这里只列真正要上的）
     *   · 调走的 → 从原时段移除
     *   · 调来的 → 以新时段出现在今天
     */
    val dayCourses = remember(
        courses, today, week, settings.hiddenCourses, inTerm, state.courseAdjustments,
    ) {
        if (!inTerm) {
            emptyList()
        } else {
            // ⚠ 不能先按 today.dayOfWeek 过滤再调 applyAdjustments。
            //
            //   调课可以从别的日子挪到「今天」：applyAdjustments 靠
            //       courses.firstOrNull { it.stableKey == m.courseKey }
            //   找到源课程再生成新位置。若传进去的列表只含今天的课，
            //   那门「从周三调来」的课根本不在里面 → 找不到 → 新位置不生成
            //   → 日程页看不到调进今天的课（原实现的实际 bug）。
            //
            //   正确顺序：吃全周课程 → 套规则 → 再按今天筛。
            val base = courses.filter {
                week in it.weeks && it.stableKey !in settings.hiddenCourses
            }
            val adjusted = com.schedule.rachelding.data.model.applyAdjustments(
                courses = base,
                adjustments = state.courseAdjustments,
                week = week,
            )
            adjusted
                // 占位（已停课 / 已调走）不算「今天要上」，直接跳过
                .filter { !it.isPlaceholder }
                .map { it.course }
                .filter { it.dayOfWeek == today.dayOfWeek.value && week in it.weeks }
                .sortedBy { it.startPeriod }
        }
    }

    // ── 配色：跟课表页同一套 ────────────────────────────────────
    // 课表页用 paletteMapForCourses（按名排序 + 贪心避开同周撞色），
    // 首页原来用 paletteFor(name)（hashCode 取模）——两套算法各算各的，
    // 同一门课在两张页面上颜色对不上。现在都走 paletteMapForCourses。
    val paletteMap = remember(courses) { paletteMapForCourses(courses) }
    val paletteOf: (String) -> CoursePalette = remember(paletteMap) {
        { name -> paletteMap[name] ?: paletteFor(name) }
    }

    val allRows = remember(dayCourses, now, pts) { buildRows(dayCourses, pts, now) }

    // 今天的时间跨度：第一节课开始 → 最后一节结束
    val timeRange = remember(dayCourses, pts) {
        val first = dayCourses.minOfOrNull { it.startPeriod }
        val last = dayCourses.maxOfOrNull { it.endPeriod }
        val start = first?.let { pts.getOrNull(it - 1)?.startText() }
        val end = last?.let { pts.getOrNull(it - 1)?.endText() }
        if (start != null && end != null) "$start – $end" else null
    }
    // 今日节次点阵：有课取该课的马卡龙色，空节是浅灰点
    val dotCount = remember(dayCourses, pts) {
        maxOf(8, dayCourses.maxOfOrNull { it.endPeriod } ?: 8)
            .coerceAtMost(maxOf(13, pts.size))
    }
    val dots = remember(dayCourses, dotCount, paletteMap) {
        (1..dotCount).map { p ->
            dayCourses.firstOrNull { p in it.startPeriod..it.endPeriod }
                ?.let { paletteOf(it.name).title }
        }
    }
    // 正在上的那一节（1 起；0 = 课间或没课）
    val activePeriod = remember(now, pts) {
        val n = now.hour * 60 + now.minute
        val idx = pts.indexOfFirst { pt ->
            val st = pt.startHour * 60 + pt.startMinute
            val en = pt.endHour * 60 + pt.endMinute
            n in st..en
        }
        if (idx >= 0) idx + 1 else 0
    }
    val ongoing = allRows.filterIsInstance<AgendaRow.Course>().firstOrNull { it.state == SlotState.ONGOING }
    val next = allRows.filterIsInstance<AgendaRow.Course>().firstOrNull { it.state == SlotState.NEXT }
    // ★ 正在上的那门课只保留一处。
    //
    //   原来大卡（NowCard）写「正在上课 · 高数 · 还有 23 分钟本节下课」，
    //   紧跟着的时间轴里又有一行同样的课，还带一遍时间和小节胶囊 ——
    //   同一门课在一屏里出现两次，第二处没有多给信息，只是把列表拉长。
    //
    //   现在：正在上的课交给大卡，时间轴从它开始摘掉这一行，
    //   由 buildRows 已经插在下一节课前的「现在」分隔线接住位置，
    //   视觉上就是「大卡 = 此刻」，往下才是还没上的课。
    val rows = remember(allRows, ongoing) {
        if (ongoing == null) allRows
        else allRows.filterNot { it is AgendaRow.Course && it.state == SlotState.ONGOING }
    }

    // 顶部标题与日期固定在屏幕上方，不随内容滚动。
    // 旧写法把 AgendaHeader 当成 LazyColumn 的第一个 item，一滚动就跟着滑走，
    // 想看「今天是周几/第几周」必须再滑回顶部。现在拆成两层：
    //   Column { 固定头 → LazyColumn(剩余内容) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        AgendaHeader(
            today = today,
            week = week,
            termWeeks = settings.termWeeks,
            inTerm = inTerm,
            total = dayCourses.size,
            timeRange = timeRange,
            dots = dots,
            activePeriod = activePeriod,
            modifier = Modifier.padding(start = CdsSpace.lg, end = CdsSpace.lg),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            item {
                NowCard(
                    ongoing = ongoing,
                    next = next,
                    now = now,
                    pts = pts,
                    paletteOf = paletteOf,
                )
            }
            if (dayCourses.isEmpty()) {
                item { EmptyDayCard(inTerm = inTerm) }
            } else {
                items(rows) { row ->
                    when (row) {
                        is AgendaRow.Course -> CourseRow(row, now, paletteOf)
                        AgendaRow.Now -> NowDivider()
                    }
                }
            }
            item {
                Spacer(Modifier.height(CdsSpace.xs))
                QuickAppsSection(
                    viewModel = viewModel,
                    epoch = state.quickAppsEpoch,
                    onAction = onQuickAction,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 顶部

@Composable
private fun AgendaHeader(
    today: LocalDate,
    week: Int,
    termWeeks: Int,
    inTerm: Boolean,
    total: Int,
    /** 今天第一节课开始 ~ 最后一节结束，例如 "08:20 – 12:00" */
    timeRange: String?,
    /** 今天每一节的占位色：null = 空节 */
    dots: List<Color?>,
    /** 正在上的那一节（1 起；0 = 课间或没课） */
    activePeriod: Int,
    modifier: Modifier = Modifier,
) {
    val dateText = today.format(DateTimeFormatter.ofPattern("M月d日"))
    val dayName = DAY_NAMES.getOrElse(today.dayOfWeek.value - 1) { "" }

    Column(
        modifier
            .fillMaxWidth()
            .padding(top = CdsSpace.md, bottom = CdsSpace.sm),
    ) {
        // ── 品牌行 ────────────────────────────────────────────────
        // 原来这里是「首页」两个大字，和底栏那个 label 完全重复。
        // 换成 SchedR + 作者，行数不变，信息不重复。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "SchedR",
                fontSize = CdsType.display,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                letterSpacing = (-0.3).sp,
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                "by RachelDing",
                fontSize = CdsType.caption,
                color = InkGray,
                modifier = Modifier.padding(top = CdsSpace.sm),
            )
            Spacer(Modifier.weight(1f))
            if (inTerm) {
                Text(
                    "第 $week 周",
                    fontSize = CdsType.caption,
                    color = CdsBrand.onSoft,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .background(CdsBrand.soft)
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.hairline))

        // ── 日期行：左侧日期与节数，右侧今天的时间跨度 ──────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append("$dateText $dayName")
                    if (total > 0) append(" · $total 节课")
                },
                fontSize = CdsType.body,
                color = InkMid,
                modifier = Modifier.weight(1f),
            )
            if (timeRange != null) {
                Text(
                    timeRange,
                    style = androidx.compose.ui.text.TextStyle(
                        fontFeatureSettings = "tnum",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    ),
                )
            }
        }

        // ── 今日节次点阵 + 学期进度 ──────────────────────────────
        // 点阵不新增一行高度：把原来那条学期进度条压短，让点和条共处一行。
        Spacer(Modifier.height(CdsSpace.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.hairline)) {
                dots.forEachIndexed { i, color ->
                    // 只在「这一节确实有课」时才点亮；否则现在这个点落在空节上，
                    // 光晕会亮起来，看着像今天还有一节课没上。
                    val active = activePeriod == i + 1 && color != null
                    if (active) {
                        // 正在上的那一节：外面一圈淡色光晕，中间实心
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background((color ?: BrandGreen).copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(color ?: BrandGreen),
                            )
                        }
                    } else {
                        Box(
                            Modifier.size(7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(if (color != null) 5.dp else 4.dp)
                                    .clip(CircleShape)
                                    .background(color ?: InkGray.copy(alpha = 0.20f)),
                            )
                        }
                    }
                }
            }
            if (inTerm && termWeeks > 0) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .width(56.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(CdsRadius.xs))
                        .background(FillSubtle),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((week.toFloat() / termWeeks).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(CdsRadius.xs))
                            .background(BrandGreen),
                    )
                }
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    "$week/$termWeeks 周",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 当前/下一节

@Composable
private fun NowCard(
    ongoing: AgendaRow.Course?,
    next: AgendaRow.Course?,
    now: LocalTime,
    pts: List<PeriodTime>,
    paletteOf: (String) -> CoursePalette,
) {
    val focus = ongoing ?: next ?: return
    val isOngoing = ongoing != null
    val palette = paletteOf(focus.course.name)

    // 状态全交给 nowStatus 一次算完：
    // 它区分「某一节进行中」「课间」「尚未开始」，
    // 并因此决定剩余时间到底算到本节还是整门课结束。
    val status = remember(now, focus, isOngoing, pts) {
        nowStatus(focus, pts, now, isOngoing)
    }

    // CDS：强调卡片用 md 阴影（近场 2px + 远场 16px），
    // 渐变底本身有体积感，但缺边界，阴影补上「悬浮」的暗示
    val nowShape = RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.composer)
    Column(
        Modifier
            .fillMaxWidth()
            .then(com.schedule.rachelding.ui.theme.cds.CdsShadow.md(nowShape))
            .clip(nowShape)
            .background(
                // ★ 深色下不能再用 title→body 那条亮色渐变。
                //   palette.title 在深色方案里是 L≈0.75 的亮色，一小块当文字没问题，
                //   铺成整张卡就是一块发光的大色块 —— 在 #0B0B0B 画布上非常晃眼。
                //   深色改用 container（L≈0.22）打底、往 title 方向只提 22%，
                //   保住课程色相，又不会在暗背景上「亮起来」。白字对比也够。
                Brush.linearGradient(
                    if (com.schedule.rachelding.ui.theme.IsDark) {
                        listOf(
                            palette.container,
                            androidx.compose.ui.graphics.lerp(
                                palette.container, palette.title, 0.22f,
                            ),
                        )
                    } else {
                        listOf(palette.title, palette.body)
                    },
                )
            )
            .padding(horizontal = CdsLayout.cardPaddingLg, vertical = CdsLayout.cardPadding),
    ) {
        // ── 第一行：状态圆点 + 状态文案｜右侧剩余时间
        // 两端对齐，中间 weight 撑开，不会挤在一起。
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isOngoing) 1f else 0.55f))
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                status.headline,
                fontSize = CdsType.bodySm,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.95f),
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            // 剩余时间可能较长（「还有 1 小时 25 分本节下课」），
            // 允许缩小字号保证不被截断。
            Text(
                status.remainText,
                fontSize = CdsType.bodySm,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(CdsSpace.sm))

        // ── 第二行：课程名（主体，允许两行）
        Text(
            focus.course.name,
            fontSize = CdsType.display,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(CdsSpace.sm))

        // ── 第三行：时间 + 小节胶囊
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                CdsIcons.AccessTime, null,
                tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                "${focus.startText}–${focus.endText}",
                fontSize = CdsType.bodySm, color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
            )
            if (status.periodLabel != null) {
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.md))
                        .background(Color.White.copy(alpha = 0.20f))
                        .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
                ) {
                    Text(
                        status.periodLabel,
                        fontSize = CdsType.caption,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.96f),
                        maxLines = 1,
                    )
                }
            }
        }

        // ── 第四行：地点（单独一行，长地址不会把时间挤掉）
        if (focus.course.place.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    CdsIcons.LocationOn, null,
                    tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(CdsSpace.xs))
                Text(
                    focus.course.place,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ── 进度区：仅上课中 / 课间显示
        //
        // 右上角已经写了「还有 25 分钟本节下课」，
        // 进度条下方再写一遍「还剩 25 分钟」就重复了。
        // 现在改成：进度条加长加粗，右侧同行给百分比，不多占高度。
        if (status.showProgress) {
            Spacer(Modifier.height(CdsSpace.lg))
            val animated by animateFloatAsState(
                targetValue = focus.progress,
                animationSpec = tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSlow),
                label = "progress",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(CdsRadius.sm))
                        .background(Color.White.copy(alpha = 0.28f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(animated.coerceIn(0f, 1f))
                            .height(8.dp)
                            .clip(RoundedCornerShape(CdsRadius.sm))
                            .background(Color.White)
                    )
                }
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    "${(animated.coerceIn(0f, 1f) * 100).toInt()}%",
                    fontSize = CdsType.caption,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.92f),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 时间轴

@Composable
private fun CourseRow(
    row: AgendaRow.Course,
    now: LocalTime,
    paletteOf: (String) -> CoursePalette,
) {
    val palette: CoursePalette = paletteOf(row.course.name)
    val dim = row.state == SlotState.DONE
    val isNext = row.state == SlotState.NEXT
    val isOngoing = row.state == SlotState.ONGOING

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(
            Modifier.width(52.dp).padding(top = CdsSpace.md),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                row.startText,
                fontSize = CdsType.body,
                fontWeight = if (isOngoing || isNext) FontWeight.Bold else FontWeight.Medium,
                color = if (dim) InkGray else InkDark,
            )
            Text(row.endText, fontSize = CdsType.caption, color = InkGray)
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Column(Modifier.width(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .padding(top = CdsSpace.lg)
                    .size(if (isOngoing) 10.dp else 7.dp)
                    .clip(CircleShape)
                    .background(if (dim) InkGray.copy(alpha = 0.35f) else palette.dot)
            )
            Box(
                Modifier
                    .width(2.dp)
                    .height(52.dp)
                    .background(if (dim) InkGray.copy(alpha = 0.18f) else palette.dot.copy(alpha = 0.3f))
            )
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(CdsRadius.xxl))
                .background(
                    if (isOngoing) palette.container
                    else CardWhite.copy(alpha = if (dim) 0.55f else 1f)
                )
                .padding(CdsSpace.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.course.name,
                    fontSize = CdsType.title,
                    fontWeight = FontWeight.SemiBold,
                    color = if (dim) InkMid else palette.title,
                    modifier = Modifier.weight(1f),
                )
                if (isOngoing) {
                    Text("进行中", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = palette.title)
                } else if (isNext) {
                    Text("下一节", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = palette.title)
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.course.place.isNotBlank()) {
                    Icon(
                        CdsIcons.LocationOn, null, tint = InkGray,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(CdsSpace.hairline))
                    Text(row.course.place, fontSize = CdsType.caption, color = InkMid)
                    Spacer(Modifier.width(CdsSpace.sm))
                }
                if (row.course.teacher.isNotBlank()) {
                    Icon(
                        CdsIcons.Person, null, tint = InkGray,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(CdsSpace.hairline))
                    Text(row.course.teacher, fontSize = CdsType.caption, color = InkGray)
                }
            }
            if (row.course.weeksText.isNotBlank()) {
                Spacer(Modifier.height(CdsSpace.xs))
                Text(row.course.weeksText, fontSize = CdsType.caption, color = InkGray)
            }

            // ── 正在上的课：进度条 + 剩余时间
            //
            // progress 由 buildRows 算好（已过分钟 / 总分钟），这里只负责画。
            // 剩余时间优先显示「x 小时 x 分」，不足 1 小时就只显示「x 分钟」——
            // 写「0 小时 25 分」是没必要的噪声。
            if (isOngoing) {
                // 剩余时间：与大卡、小组件共用 minutesUntil（向上取整）。
                // 原来用 (1-progress)*total 反推，progress 本身已取整，
                // 再乘回去会把误差放大，导致与大卡差一分钟。
                val endTime = parseTime(row.endText)
                val remainMinutes = if (endTime != null)
                    minutesUntil(now, endTime).coerceAtLeast(0).toInt() else 0

                Spacer(Modifier.height(CdsSpace.sm))

                // 进度条
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(palette.title.copy(alpha = 0.18f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(row.progress.coerceIn(0f, 1f))
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(palette.title),
                    )
                }

                Spacer(Modifier.height(CdsSpace.xs))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        // 与大卡同源：formatRemain 也是「x 小时 x 分」，
                        // 两处文案一致，不会一个写“22 分钟”另一个写“23 分钟”。
                        "还剩 " + formatRemain(remainMinutes),
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.Medium,
                        color = palette.title,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${(row.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                        fontSize = CdsType.caption,
                        color = palette.title.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NowDivider() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = CdsSpace.hairline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(62.dp))
        Box(Modifier.weight(1f).height(1.dp).background(InkDark.copy(alpha = 0.25f)))
        Text(
            "现在", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = InkDark,
            modifier = Modifier.padding(horizontal = CdsSpace.sm),
        )
        Box(Modifier.weight(1f).height(1.dp).background(InkDark.copy(alpha = 0.25f)))
    }
}

@Composable
private fun EmptyDayCard(inTerm: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.composer))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
            .padding(CdsSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (inTerm) "今天没有课" else "假期中，暂无课程安排",
            fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = InkDark,
        )
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            if (inTerm) "好好休息，或者提前看看明天的安排" else "开学后这里会显示每天的课程时间轴",
            fontSize = CdsType.bodySm, color = InkMid,
        )
    }
}

// ------------------------------------------------------------------ 计算

/**
 * 剩余时间格式化：
 *   >= 60 分钟 → 「x 小时 x 分」（整点不带分）
 *   <  60 分钟 → 「x 分钟」
 * 主人要求：不足 1 小时直接显示 xmin，不要出现「0 小时 xx 分」这种冗余。
 */
/**
 * 到目标时刻还有多少分钟。
 *
 * ★ 必须与小组件 WidgetData.minutesUntil 完全一致：
 *   (Duration.between(now, target).toMillis() + 59_999) / 60_000   ← 向上取整
 *
 * 原来日程页用 Duration.toMinutes()（向下取整），
 * 而且小卡又用 (1-progress)*total 反算，三处基准不同，
 * 所以会出现「22 分钟 / 23 分钟」这种对不上的情况。
 */
/**
 * 大卡要显示的「此刻状态」。
 *
 * 一门课可能跨多个小节，中间有课间，所以「还有多久下课」这个说法
 * 在三种时刻含义完全不同：
 *
 *   8:42 第1节进行中 → 还有 23 分钟本节下课（第1节 9:05 结束）
 *   9:10 课间        → 5 分钟后上第2节
 *   9:37 第2节进行中 → 还有 23 分钟下课（整门课 10:00 结束）
 *
 * 只看整门课的结束时间会误导：9:10 明明在休息，却显示「还有 50 分钟下课」。
 */
private data class NowStatus(
    /** 大卡左上角状态文案：正在上课 / 课间休息 / 即将开始 */
    val headline: String,
    /** 大卡右上角剩余时间：还有 23 分钟本节下课 / 5 分钟后上第2节 */
    val remainText: String,
    /** 时间行的小胶囊：第1/2节 / 第2/2节 / 课间；null 表示不显示 */
    val periodLabel: String?,
    /**
     * 是否显示进度条 + 百分比。
     *   上课中 / 课间 → true（进度条画的是整门课，课间停在半途是合理的）
     *   尚未开始       → false（进度为 0，画出来只是空条）
     */
    val showProgress: Boolean,
)

/**
 * 计算此刻状态。
 *
 * 优先按「小节」判断，而不是按整门课：
 *   - 落在某一节的 [start, end) 内 → 该节进行中
 *   - 落在两节之间 → 课间
 *   - 还没到第一节 → 即将开始
 */
private fun nowStatus(
    row: AgendaRow.Course,
    pts: List<PeriodTime>,
    now: LocalTime,
    isOngoing: Boolean,
): NowStatus {
    val startP = row.course.startPeriod
    val endP = row.course.endPeriod
    val multi = endP > startP
    val total = endP - startP + 1

    fun startOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.startHour, it.startMinute) }
    fun endOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.endHour, it.endMinute) }

    // ── 尚未开始
    if (!isOngoing) {
        val s = parseTime(row.startText)
        val mins = if (s != null) minutesUntil(now, s).coerceAtLeast(0).toInt() else 0
        return NowStatus(
            headline = "即将开始",
            remainText = "还有 ${formatRemain(mins)}上课",
            periodLabel = if (multi) "第1/${total}节" else null,
            showProgress = false,
        )
    }

    // ── 找出此刻落在哪一节，或是否在课间
    var inPeriod = 0
    var nextStart: LocalTime? = null
    for (p in startP..endP) {
        val s = startOf(p) ?: continue
        val e = endOf(p) ?: continue
        if (!now.isBefore(s) && now.isBefore(e)) { inPeriod = p; break }
        if (now.isBefore(s) && nextStart == null) nextStart = s
    }

    // ① 某一节进行中：剩余算到**本节**结束
    if (inPeriod != 0) {
        val e = endOf(inPeriod) ?: parseTime(row.endText) ?: now
        val mins = minutesUntil(now, e).coerceAtLeast(0).toInt()
        val idx = inPeriod - startP + 1
        // 最后一节才说「下课」，中间节次说「本节下课」
        val suffix = if (inPeriod == endP) "下课" else "本节下课"
        return NowStatus(
            headline = "正在上课",
            remainText = "还有 ${formatRemain(mins)}$suffix",
            periodLabel = if (multi) "第${idx}/${total}节" else null,
            showProgress = true,
        )
    }

    // ② 课间：说清楚多久之后上下一节
    val ns = nextStart
    if (ns != null) {
        val mins = minutesUntil(now, ns).coerceAtLeast(0).toInt()
        var np = startP
        for (p in startP..endP) {
            val s = startOf(p) ?: continue
            if (s == ns) { np = p; break }
        }
        val idx = np - startP + 1
        // 小节号只指向即将上的那节，不再拼「· 课间」，
        // 因为左上角已经写了「课间休息」，重复且拉长胶囊。
        return NowStatus(
            headline = "课间休息",
            remainText = "还有 ${formatRemain(mins)}上第${idx}节",
            periodLabel = if (multi) "下一节 第${idx}/${total}节" else null,
            showProgress = true,
        )
    }

    // ③ 兜底：理论上不会走到
    val e = parseTime(row.endText) ?: now
    val mins = minutesUntil(now, e).coerceAtLeast(0).toInt()
    return NowStatus(
        headline = "正在上课",
        remainText = "还有 ${formatRemain(mins)}下课",
        periodLabel = if (multi) "第${total}/${total}节" else null,
        showProgress = true,
    )
}

private fun minutesUntil(now: LocalTime, target: LocalTime): Long =
    (java.time.Duration.between(now, target).toMillis() + 59_999) / 60_000

private fun formatRemain(minutes: Int): String {
    if (minutes < 60) return "$minutes 分钟"
    val h = minutes / 60
    val m = minutes % 60
    return if (m > 0) "$h 小时 $m 分" else "$h 小时"
}

private fun parseTime(text: String): LocalTime? = runCatching {
    val parts = text.split(":")
    LocalTime.of(parts[0].toInt(), parts[1].toInt())
}.getOrNull()

private fun buildRows(
    courses: List<CourseBlock>,
    pts: List<PeriodTime>,
    now: LocalTime,
): List<AgendaRow> {
    if (courses.isEmpty() || pts.isEmpty()) return emptyList()

    fun startOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.startHour, it.startMinute) }
    fun endOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.endHour, it.endMinute) }

    val out = mutableListOf<AgendaRow>()
    var insertedNow = false
    var nextMarked = false

    for (course in courses) {
        val start = startOf(course.startPeriod) ?: continue
        val end = endOf(course.endPeriod) ?: start

        if (!insertedNow && now.isBefore(start)) {
            out.add(AgendaRow.Now)
            insertedNow = true
        }

        val state = when {
            !now.isBefore(start) && !now.isAfter(end) -> SlotState.ONGOING
            now.isAfter(end) -> SlotState.DONE
            !nextMarked -> {
                nextMarked = true
                SlotState.NEXT
            }
            else -> SlotState.LATER
        }

        val total = java.time.Duration.between(start, end).toMinutes().coerceAtLeast(1)
        val done = java.time.Duration.between(start, now).toMinutes().coerceIn(0, total)
        val progress = done.toFloat() / total.toFloat()

        out.add(
            AgendaRow.Course(
                course = course,
                startText = "%02d:%02d".format(start.hour, start.minute),
                endText = "%02d:%02d".format(end.hour, end.minute),
                state = state,
                progress = progress,
            )
        )
    }
    return out
}
