package com.dhuers.app.ui.schedule

import android.widget.Toast
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsLayout
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsBrand
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.dhuers.app.ui.homework.HomeworkActivity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.WeatherRepository
import com.dhuers.app.data.local.mergedCourses
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.CourseNote
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.ui.MainViewModel
import com.dhuers.app.ui.LocalArrangeMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.dhuers.app.ui.glass.GlassElevation
import com.dhuers.app.ui.glass.liquidGlassSurface
import com.dhuers.app.ui.common.GlassBarState
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.GlassControlColor
import com.dhuers.app.ui.theme.GlassEdge
import com.dhuers.app.ui.theme.GlassSelectedColor
import com.dhuers.app.ui.theme.SheetColor
import com.dhuers.app.ui.theme.GlassSurfaceColor
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.theme.brandGradient
import com.dhuers.app.ui.theme.CoursePalette
import com.dhuers.app.ui.theme.paletteFor
import com.dhuers.app.ui.theme.paletteMapForCourses
import com.dhuers.app.ui.common.ServiceMessage
import com.dhuers.app.ui.xuexitong.NextClassUi
import com.dhuers.app.ui.xuexitong.NoticeCenterSheet
import com.dhuers.app.ui.xuexitong.SmartNoticeCard
import com.dhuers.app.ui.xuexitong.XuexitongLogin
import com.dhuers.app.ui.xuexitong.XuexitongViewModel
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import com.dhuers.app.ui.common.SyncSystemBarIcons

private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

// 学期/周次选框 chip 配色（浅/暗自适应，保证深色下可读）
private val ChipBg get() = com.dhuers.app.ui.theme.cds.alpha2
private val ChipSelBg get() = com.dhuers.app.ui.theme.cds.CdsBrand.soft
private val ChipText get() = com.dhuers.app.ui.theme.cds.CdsText.secondary
private val ChipSelText get() = com.dhuers.app.ui.theme.cds.CdsBrand.onSoft

private fun periodRangeText(pts: List<PeriodTime>, s: Int, e: Int): String {
    val st = pts.getOrNull(s - 1)?.startText() ?: "--:--"
    val en = pts.getOrNull(e - 1)?.endText() ?: "--:--"
    return "$st – $en"
}

/** 单节写「第3节」，连堂写「3-5节」：手动加的课常常只有一节，写 3-3 节读起来很怪。 */
private fun periodSpanText(start: Int, end: Int): String =
    if (end <= start) "第${start}节" else "${start}-${end}节"

/** 卡片仅顶部两角圆角，左右与底边铺满屏幕 */
private val CardTopShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(
    viewModel: MainViewModel,
    xuexitongModel: XuexitongViewModel,
    /** 梧州（青果）仓库；只有金智后端才会用到，调课通知从这里取 */
    wzzy: com.dhuers.app.data.WzzyRepository? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var showWeekSheet by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showPlusSheet by remember { mutableStateOf(false) }
    // 画布排课模式：复用主课表本身做编辑器（不是再弹一个填表抽屉）
    var arrange by remember { mutableStateOf<ArrangeState?>(null) }
    // 排课模式下让底栏让位，否则液态玻璃底栏会压住底部表单
    val setArrangeMode = LocalArrangeMode.current
    LaunchedEffect(arrange != null) { setArrangeMode(arrange != null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { setArrangeMode(false) }
    }
    var showNoticeCenter by remember { mutableStateOf(false) }

    // 从通知中心长按进作业后退出：把通知中心重新浮出来
    LaunchedEffect(com.dhuers.app.ui.homework.NoticeCenterResume.pending) {
        if (com.dhuers.app.ui.homework.NoticeCenterResume.pending) {
            com.dhuers.app.ui.homework.NoticeCenterResume.pending = false
            showNoticeCenter = true
        }
    }
    // ── 梧州调课通知
    var lessonChanges by remember {
        mutableStateOf<List<com.dhuers.app.data.WzzyRepository.LessonChange>>(emptyList())
    }
    var showLessonChanges by remember { mutableStateOf(false) }
    var changesLoaded by remember { mutableStateOf(false) }
    var changeReadIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // ★ 判据跟着课表走，不跟着设置走。
    //
    //   原来读 settings.baseUrl：只要地址被切到梧州（比如去学习页查成绩），
    //   天津的课表也会长出一条「调课通知」——数据是上一次梧州留下的缓存，
    //   与眼前这张课表毫无关系。现在优先用课表自己记的来源，
    //   老缓存没有来源才回退到设置。
    // ★ 只认「课表自己记的来源」，不再回落到设置。
    //
    //   老缓存没有来源字段（升级前写的），这时如果把 settings.baseUrl 当来源，
    //   而那个地址早被旧版本切到梧州，天津课表就又会冒出调课通知。
    //   来源为空时先不显示，等下一次同步把来源写进去，梧州用户的入口自然回来。
    val scheduleOrigin = state.schedule?.baseUrl.orEmpty()
    val isWzzy = scheduleOrigin.contains("222.217.195.24") ||
        scheduleOrigin.contains("wzzy")
    androidx.compose.runtime.LaunchedEffect(isWzzy) {
        val repo = wzzy ?: return@LaunchedEffect
        if (!isWzzy) return@LaunchedEffect
        lessonChanges = repo.cachedLessonChanges()
        changeReadIds = repo.readChangeIds()
        changesLoaded = true
        // 缓存是上一次的，进页面在后台再拉一次；失败就继续用缓存
        repo.fetchLessonChanges().onSuccess {
            lessonChanges = it
            changesLoaded = true
        }
    }
    var showXuexitongLogin by remember { mutableStateOf(false) }
    var detailCourse by remember { mutableStateOf<CourseBlock?>(null) }
    // 长按课程弹出的二级菜单目标
    var actionCourse by remember { mutableStateOf<CourseBlock?>(null) }
    // 调课/停课弹窗操作的对象（长按弹窗里点进来）
    var adjustingCourse by remember { mutableStateOf<CourseBlock?>(null) }
    // 「改课表」预填：从课表异动卡把新时间/地点带进添加课程表单，用户确认后才落库
    var pendingChange by remember { mutableStateOf<com.dhuers.app.data.xuexitong.ScheduleChange?>(null) }

    LaunchedEffect(Unit) { xuexitongModel.enter() }
    LaunchedEffect(state.openNoticesRequested) {
        if (state.openNoticesRequested) {
            showNoticeCenter = true
            viewModel.consumeOpenNotices()
        }
    }
    LaunchedEffect(xuexitong.loggedIn, xuexitong.sessionExpired) {
        if (xuexitong.loggedIn && !xuexitong.sessionExpired) showXuexitongLogin = false
    }

    val settings = state.settings
    val periodTimes = remember(settings.baseUrl, settings.periodTimesJson) { settings.periodTimes() }
    val term = state.term ?: TermCalculator.autoTerm()
    val termStart = viewModel.termStartOf(settings, term)
    // 教务课表 + 用户手动添加课程（本地）合并展示
    // 统一走 CourseMerge.kt，日程页 / 小组件 / 上课提醒共用同一套拼接规则
    val courses = remember(state.schedule, settings) { mergedCourses(state.schedule, settings) }

    // 课表翻周使用 HorizontalPager 实时跟手；与 ViewModel.week 双向同步
    val pageCount = settings.termWeeks.coerceAtLeast(1)
    val targetPage = (state.week - 1).coerceIn(0, pageCount - 1)
    val pagerState = rememberPagerState(initialPage = targetPage) { pageCount }
    val latestStateWeek by rememberUpdatedState(state.week)
    val displayWeek = pagerState.currentPage + 1
    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage) {
            if (abs(pagerState.currentPage - targetPage) <= 3) {
                pagerState.animateScrollToPage(targetPage)
            } else {
                pagerState.scrollToPage(targetPage)
            }
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val week = page + 1
                if (week != latestStateWeek) {
                    viewModel.selectWeek(week)
                }
            }
    }

    /**
     * 只留下「能在当前课表里找到同名课」的调课通知。
     *
     * 缓存是按学校共用一个文件的，切换过学校就会留上一所的通知。
     * 课表换了、通知没换的情况下，胶囊还在、点开全是陌生课程 —— 这一层把它挡住。
     * 名称比较放宽：去空格后双向包含，避免「高等数学(上)」与「高等数学」互相漏掉。
     */
    val visibleChanges = remember(lessonChanges, courses) {
        fun norm(s: String) = s.replace(" ", "").replace("　", "")
        lessonChanges.filter { ch ->
            val n = norm(ch.course)
            n.isNotBlank() && courses.any { c ->
                val cn = norm(c.name)
                cn.isNotBlank() && (cn == n || cn.contains(n) || n.contains(cn))
            }
        }
    }
    val paletteMap = remember(courses) { paletteMapForCourses(courses) }
    val today = TermCalculator.today()

    // 桌面 Widget 深链：点击 Widget 课程 → 打开对应课程详情
    LaunchedEffect(state.widgetCourseKey) {
        val key = state.widgetCourseKey ?: return@LaunchedEffect
        viewModel.consumeWidgetCourseKey()
        courses.firstOrNull { it.stableKey == key }?.let { detailCourse = it }
    }

    // 笔记提醒通知深链：点通知 → 打开对应课程详情，看笔记
    LaunchedEffect(state.noteCourseRequested) {
        val name = state.noteCourseRequested ?: return@LaunchedEffect
        viewModel.consumeNoteCourseRequest()
        courses.firstOrNull { it.name == name }?.let { detailCourse = it }
    }

    // 课程笔记一次载入常驻：几十条的小文件，进详情页再读会有可见的空白闪一下
    LaunchedEffect(Unit) {
        if (!state.courseNotesLoaded) viewModel.loadCourseNotes()
    }

    // 实时天气（Open-Meteo，无 Key；取不到位置或请求失败时整行隐藏）
    var weather by remember { mutableStateOf<WeatherRepository.WeatherNow?>(null) }
    // 天气跟随设备定位；无权限时回落到设置里的手动城市，两者都没有则不显示
    LaunchedEffect(state.settings.weatherLat, state.settings.weatherLon) {
        weather = WeatherRepository.fetch(
            context = context,
            settings = state.settings,
            allowLocation = true,
        )
    }

    // 卡片内容的折射源（与底栏完全同机制）
    val scheduleBackdrop = rememberLayerBackdrop()

    // 问候称呼优先级：手动昵称 → 教务姓名（三字取后两字）→ “同学”
    val customName = state.settings.nickname.trim()
    val rawName = state.schedule?.student?.name?.trim().orEmpty()
    val displayName = when {
        customName.isNotEmpty() -> customName
        rawName.length >= 3 -> rawName.takeLast(2)
        rawName.isNotEmpty() -> rawName
        else -> "同学"
    }
    val hour = remember { java.time.LocalTime.now().hour }
    val (greetEmoji, greetingText) = when (hour) {
        in 5..8 -> "☀️" to "早安，$displayName。"
        in 9..11 -> "🌞" to "上午好，$displayName。"
        in 12..13 -> "🍃" to "午安，$displayName。"
        in 14..17 -> "🌤️" to "下午好，$displayName。"
        in 18..19 -> "🌆" to "傍晚好，$displayName。"
        in 20..21 -> "🌙" to "晚上好，$displayName。"
        in 22..22 -> "🌃" to "晚安，$displayName。"
        else -> "🌌" to "夜深了，$displayName。"
    }

    // 一级信息：正在上 / 下一节课状态（每 30 秒刷新）
    val nowClock by produceState(initialValue = java.time.LocalTime.now()) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            value = java.time.LocalTime.now()
        }
    }
    // 待办倒计时也要跟着走：「还剩 3 小时」不能停在打开页面的那一刻
    val nowMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            value = System.currentTimeMillis()
        }
    }
    val courseStatus = remember(nowClock, courses, settings, state.courseAdjustments) {
        computeCourseStatus(
            courses = courses,
            hidden = settings.hiddenCourses,
            today = TermCalculator.today(),
            now = nowClock,
            termStart = termStart,
            termWeeks = settings.termWeeks,
            pts = periodTimes,
            adjustments = state.courseAdjustments,
        )
    }
    val nextClassUi = courseStatus?.let {
        NextClassUi(
            statusTitle = it.title,
            courseName = it.name,
            timeText = it.timeText,
            place = it.place,
            startTime = it.timeText.substringBefore("–").substringBefore("-").trim(),
            teacher = it.teacher,
            dayPeriod = it.dayPeriod,
            autoFocus = it.autoFocus,
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding()
    ) {
        if (arrange == null) {
        Spacer(Modifier.height(CdsSpace.hairline))

        // ---- 头部：问候图标与问候语同行对齐，有天气时再展示下方天气行 ----
        val headerTextStyle = remember {
            TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            )
        }
        val weatherLine = weather?.let { w ->
            if (w.placeName.isNotBlank()) "${w.line} / ${w.placeName}" else w.line
        }.orEmpty()
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        greetEmoji,
                        fontSize = 24.sp,
                        lineHeight = 26.sp,
                        style = headerTextStyle,
                        // ColorOS 等把 emoji 渲染成方形单色字形：强制用系统彩色 emoji 字体
                        fontFamily = FontFamily(android.graphics.Typeface.create("sans-serif-emoji", android.graphics.Typeface.NORMAL)),
                    )
                    Spacer(Modifier.width(CdsSpace.sm))
                    Text(
                        greetingText,
                        fontSize = CdsType.display,
                        lineHeight = 26.sp,
                        style = headerTextStyle,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (weatherLine.isNotEmpty()) {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        weatherLine,
                        fontSize = CdsType.bodySm,
                        color = InkGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(CdsSpace.sm))
            GlassCircleButton(CdsIcons.Add, "添加", scheduleBackdrop) { showPlusSheet = true }
        }

        // ---- 智能双模卡片：学习通通知 / 临近上课 ----
        Spacer(Modifier.height(CdsSpace.sm))
        Box(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg)) {
            SmartNoticeCard(
                notices = xuexitong.notices,
                locallyReadIds = xuexitong.locallyReadIds,
                unreadCount = xuexitong.unreadCount,
                loggedIn = xuexitong.loggedIn,
                sessionExpired = xuexitong.sessionExpired,
                lastFetchAt = xuexitong.lastFetchAt,
                courses = courses,
                nextClass = nextClassUi,
                tasks = xuexitong.tasks,
                now = nowMillis,
                changesCount = xuexitong.changes.size,
                // 与底栏同一套 backdrop：卡片边缘的折射反射课表内容
                backdrop = scheduleBackdrop,
                onOpenCenter = { showNoticeCenter = true },
                onConnect = { showXuexitongLogin = true },
                // 长按整卡进作业页：点击仍是通知中心，长按是另一条路
                onOpenHomework = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    com.dhuers.app.ui.homework.HomeworkRequest.open()
                },
            )
        }

        // ---- 周次上下文（二级信息） ----
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "第 $displayWeek 周",
                fontSize = CdsType.body,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .clickable { showWeekSheet = true }
                    .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(term.label, fontSize = CdsType.caption, color = InkGray)
            if (isWzzy && visibleChanges.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                WzzyChangeChip(
                    count = visibleChanges.count {
                        it.week >= displayWeek && it.key !in changeReadIds
                    },
                    loading = !changesLoaded,
                    onClick = { showLessonChanges = true },
                )
            }
        }
        } else {
            // 排课模式下顶替问候与智能卡的窄条：把可视高度全部让给课表
            ArrangeTopBar(onExit = { arrange = null })
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "第 $displayWeek 周",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    "点课表空白格开始排课",
                    fontSize = CdsType.caption,
                    color = InkGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ---- 课表卡片：铺满左右与底部，仅顶部大圆角；HorizontalPager 实时跟手切换周次 ----
        Box(Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(scheduleBackdrop)
                    .background(GlassSurfaceColor, CardTopShape)
                    .border(1.dp, GlassEdge, CardTopShape)
                    .clip(CardTopShape) // 子元素背景（表头/网格）不越过顶部圆角
            ) {
                WeekPagerGrid(
                    pagerState = pagerState,
                    state = state,
                    courses = courses,
                    periodTimes = periodTimes,
                    paletteMap = paletteMap,
                    termStart = termStart,
                    today = today,
                    draft = arrange?.let { a ->
                        GridDraft(
                            slots = a.slots,
                            activeIndex = a.activeIndex,
                            conflictIndexes = a.conflictIndexes,
                            label = a.name,
                            place = a.place,
                            onGesture = a::onGesture,
                        )
                    },
                    onCourseClick = { if (arrange == null) detailCourse = it },
                    // 长按：弹二级菜单（查看详情 / 删除）。排课模式下不接管，
                    // 那时长按要留给拖拽改时段。
                    onCourseLongClick = { if (arrange == null) actionCourse = it },
                )
            }
        }

        // 底部精简表单：只填"课程信息"，时间已经在上面拖好了
        arrange?.let { a ->
            ArrangePanel(
                state = a,
                periodTimes = periodTimes,
                onCancel = { arrange = null },
                onSave = {
                    a.build().forEach { viewModel.addCustomCourse(it) }
                    arrange = null
                    val label = a.name.trim()
                    Toast.makeText(context, "已排入课表：$label", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    // ---- 学习通通知中心抽屉 ----
    if (showNoticeCenter) {
        NoticeCenterSheet(
            notices = xuexitong.notices,
            locallyReadIds = xuexitong.locallyReadIds,
            archivedIds = xuexitong.archivedIds,
            doneTaskKeys = xuexitong.doneTaskKeys,
            unreadCount = xuexitong.unreadCount,
            lastFetchAt = xuexitong.lastFetchAt,
            loggedIn = xuexitong.loggedIn,
            sessionExpired = xuexitong.sessionExpired,
            busy = xuexitong.busy,
            courses = courses,
            onDismiss = { showNoticeCenter = false },
            onRefresh = { xuexitongModel.refresh() },
            onMarkAllRead = { xuexitongModel.markAllRead() },
            onMarkRead = xuexitongModel::markRead,
            onArchive = xuexitongModel::archive,
            onUnarchive = xuexitongModel::unarchive,
            onArchiveRead = { xuexitongModel.archiveRead() },
            onTaskDone = { key, done -> xuexitongModel.setTaskDone(key, done) },
            onConnect = {
                showNoticeCenter = false
                showXuexitongLogin = true
            },
            // 长按通知中心的作业卡：进作业页并直接开这份的作答页。
            // workId 从通知附件 URL 里抠；抠不到就让作业页停在列表，用户自己点。
            onOpenWork = { task ->
                val url = task.latest.attachmentUrl
                val workId = Regex("[?&](?:workId|taskrefId)=([^&]+)")
                    .find(url)?.groupValues?.get(1).orEmpty()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                // 先收起通知中心，作业覆盖层才能显示；退出时由 NoticeCenterResume 再浮出来
                showNoticeCenter = false
                com.dhuers.app.ui.homework.HomeworkRequest.open(
                    focusKey = workId.ifBlank { null },
                    autoOpen = true,
                    fromNoticeCenter = true,
                )
            },
            now = nowMillis,
            onApplyChange = { change ->
                pendingChange = change
                showNoticeCenter = false
                // 直接进画布排课：调课通知的新时间会作为幽灵块涂在课表上
                arrange = buildArrangeState(
                    change = change,
                    courses = courses,
                    termWeeks = settings.termWeeks,
                    termStart = termStart,
                    visibleWeek = displayWeek,
                    maxPeriod = maxOf(12, periodTimes.size),
                )
                pendingChange = null
            },
        )
    }

    // ---- 梧州调课通知 ----
    if (showLessonChanges) {
        WzzyChangeSheet(
            changes = visibleChanges,
            currentWeek = displayWeek,
            readIds = changeReadIds,
            onRead = { key -> if (wzzy != null) changeReadIds = wzzy.markChangeRead(key) },
            onDismiss = { showLessonChanges = false },
            onRefresh = {
                val repo = wzzy
                if (repo != null) {
                    scope.launch { repo.fetchLessonChanges().onSuccess { lessonChanges = it } }
                }
            },
        )
    }

    // ---- 学习通登录 ----
    if (showXuexitongLogin) {
        ModalBottomSheet(
            onDismissRequest = { showXuexitongLogin = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SheetColor,
        ) {
            SyncSystemBarIcons()
            Column(Modifier.padding(horizontal = CdsSpace.lg).padding(bottom = 28.dp)) {
                XuexitongLogin(
                    state = xuexitong,
                    model = xuexitongModel,
                    showHeading = true,
                    submitLabel = if (xuexitong.sessionExpired) "重新登录学习通" else "登录学习通",
                )
                ServiceMessage(xuexitong.message, xuexitong.error)
            }
        }
    }

    // ---- "+" 面板 ----
    if (showPlusSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlusSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SheetColor,
        ) {
            SyncSystemBarIcons()
            Column(Modifier.padding(horizontal = CdsSpace.lg).padding(bottom = 28.dp)) {
                Text("更多操作", fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = InkDark)
                Spacer(Modifier.height(CdsSpace.sm))
                PlusAction(CdsIcons.Checkroom, "添加课程") {
                    showPlusSheet = false
                    arrange = buildArrangeState(
                        change = null,
                        courses = courses,
                        termWeeks = settings.termWeeks,
                        termStart = termStart,
                        visibleWeek = displayWeek,
                        maxPeriod = maxOf(12, periodTimes.size),
                    )
                }
                PlusAction(CdsIcons.Search, "搜索课程") { showPlusSheet = false; showSearch = true }
                PlusAction(CdsIcons.CalendarMonth, "切换学期 / 周次") { showPlusSheet = false; showWeekSheet = true }
                PlusAction(CdsIcons.Refresh, "立即刷新") { showPlusSheet = false; viewModel.refresh() }
                PlusAction(CdsIcons.Today, "回到本周") { showPlusSheet = false; viewModel.jumpToday() }
                HorizontalDivider(color = com.dhuers.app.ui.theme.cds.CdsBorder.hairline)
                PlusAction(CdsIcons.AutoMirroredLogout, "退出登录", tint = com.dhuers.app.ui.theme.cds.CdsRole.danger) {
                    showPlusSheet = false
                    viewModel.logout()
                }
            }
        }
    }

    // ---- 学期 / 周次选择 ----
    if (showWeekSheet) {
        ModalBottomSheet(
            onDismissRequest = { showWeekSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SheetColor,
        ) {
            SyncSystemBarIcons()
            Column(Modifier.padding(horizontal = CdsLayout.gutter).padding(bottom = CdsSpace.xl)) {
                Text("学期", fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
                Spacer(Modifier.height(CdsSpace.sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    TermCalculator.selectableTerms(term).forEach { t ->
                        FilterChip(
                            selected = t == term,
                            onClick = {
                                viewModel.selectTerm(t)
                                showWeekSheet = false
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ChipBg,
                                selectedContainerColor = ChipSelBg,
                                labelColor = ChipText,
                                selectedLabelColor = ChipSelText,
                            ),
                            label = { Text("${t.xnm}-${(t.xnm + 1) % 100} 第${t.term}学期") },
                        )
                    }
                }

                Spacer(Modifier.height(CdsSpace.lg))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("周次", fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        viewModel.jumpToday()
                        showWeekSheet = false
                    }) { Text("回到本周", color = BrandGreen) }
                }
                val realWeek = TermCalculator.weekOf(termStart, today)
                if (today.isBefore(termStart) || realWeek > settings.termWeeks) {
                    Text(
                        if (today.isBefore(termStart)) "本学期尚未开始" else "本学期已结束（共 ${settings.termWeeks} 周）",
                        fontSize = CdsType.bodySm,
                        color = InkGray,
                    )
                    Spacer(Modifier.height(CdsSpace.sm))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    for (w in 1..settings.termWeeks) {
                        FilterChip(
                            selected = w == displayWeek,
                            onClick = {
                                viewModel.selectWeek(w)
                                showWeekSheet = false
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ChipBg,
                                selectedContainerColor = ChipSelBg,
                                labelColor = ChipText,
                                selectedLabelColor = ChipSelText,
                            ),
                            label = {
                                Text(if (w == realWeek && !today.isBefore(termStart)) "本周($w)" else "$w")
                            },
                        )
                    }
                }
            }
        }
    }

    // ---- 搜索 ----
    if (showSearch) {
        SearchSheet(
            courses = courses,
            paletteMap = paletteMap,
            periodTimes = periodTimes,
            onDismiss = { showSearch = false },
            onPick = {
                showSearch = false
                detailCourse = it
            },
        )
    }

    // ---- 添加课程（可带「课表异动」预填） ----

    // ---- 长按二级菜单 ----
    actionCourse?.let { course ->
        // 只有本地手动添加的课才允许删：教务同步的课删了下次同步还会回来。
        // CustomCourse 转 CourseBlock 时没带来源标记，这里按「同名 + 同星期 + 同节次」
        // 反查是否属于 customCourses。
        val custom = state.settings.customCourses.firstOrNull { c ->
            c.name == course.name &&
                c.dayOfWeek == course.dayOfWeek &&
                c.startPeriod == course.startPeriod &&
                c.endPeriod == course.endPeriod
        }
        CourseActionSheet(
            course = course,
            deletable = custom != null,
            onDismiss = { actionCourse = null },
            onViewDetail = {
                actionCourse = null
                detailCourse = course
            },
            onDelete = {
                actionCourse = null
                if (custom != null) viewModel.removeCustomCourse(custom)
            },
            onAdjust = {
                actionCourse = null
                adjustingCourse = course
            },
        )
    }

    // ---- 课程详情 ----
    // 课程编辑弹窗：保存后写一条 CustomCourse 覆盖层，再关掉详情页让列表刷新
    var editingCourse by remember { mutableStateOf<CourseBlock?>(null) }

    detailCourse?.let { course ->
        var noteEditor by remember(course.stableKey) { mutableStateOf<CourseNote?>(null) }
        var noteEditorOpen by remember(course.stableKey) { mutableStateOf(false) }
        // 查看与编辑分两层：点笔记先看（大图/全文），要改再点笔进编辑器
        var noteView by remember(course.stableKey) { mutableStateOf<CourseNote?>(null) }
        val courseNotes = state.courseNotes.filter { it.course == course.name }
        // 详情页在「查看/编辑」开着时收起：两层 BottomSheet 叠在一起，下层卡片会透上来，
        // 看起来像渲染错位；关掉上层（保存/返回）详情页会原样回来
        if (!noteEditorOpen && noteView == null) {
            CourseDetailSheet(
                course = course,
                periodTimes = periodTimes,
                notes = courseNotes,
                onDismiss = { detailCourse = null },
                onAddNote = {
                    noteEditor = null
                    noteEditorOpen = true
                },
                onOpenNote = { noteView = it },
                onToggleNoteDone = { viewModel.setCourseNoteDone(it.id, !it.done) },
                onEdit = { editingCourse = course },
            )
        }
        noteView?.let { viewed ->
            // 笔记可能刚被删除或改了勾选状态，永远按 id 取最新一份
            val live = state.courseNotes.firstOrNull { it.id == viewed.id } ?: viewed
            NoteViewSheet(
                courseName = course.name,
                note = live,
                onDismiss = { noteView = null },
                onEdit = {
                    noteEditor = live
                    noteView = null
                    noteEditorOpen = true
                },
                onDelete = {
                    viewModel.deleteCourseNote(live.id)
                    noteView = null
                },
            )
        }
        if (noteEditorOpen) {
            NoteEditorSheet(
                courseName = course.name,
                existing = noteEditor,
                onDismiss = { noteEditorOpen = false },
                onSave = {
                    viewModel.saveCourseNote(it)
                    noteEditorOpen = false
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                },
                onDelete = {
                    viewModel.deleteCourseNote(it)
                    noteEditorOpen = false
                },
                onImportImage = { bytes -> viewModel.importNoteImage(bytes) },
            )
        }
    }

    // 调课 / 停课弹窗
    adjustingCourse?.let { target ->
        // ★ 默认周次取「课表当前显示的那一周」，不是今天所在的周。
        //
        //   课表可以左右翻周。用户翻到第 15 周、长按某门课点停课时，
        //   他要改的是眼前这一周；如果默认填「今天所在周」（比如第 13 周），
        //   不察觉就会停错周，而且改完回到第 15 周看不出任何变化，
        //   只会以为功能没生效。
        //
        //   state.week 就是顶部标题「第 N 周」显示的那个值，即当前视图周次。
        val targetWeek = state.week.coerceIn(1, settings.termWeeks.coerceAtLeast(1))
        CourseAdjustDialog(
            course = target,
            currentWeek = targetWeek,
            existing = state.courseAdjustments.filter { it.courseKey == target.stableKey },
            // 取消 = 整屏丢弃；只撤销没新增时也会走这里，所以顺手把详情 sheet 一起关掉，
            // 免得它继续显示「已停课」的旧格子
            onDismiss = {
                adjustingCourse = null
                detailCourse = null
            },
            onSave = { a ->
                viewModel.saveCourseAdjustment(a)
                Toast.makeText(
                    context,
                    if (a.isSuspend) "已停课（第${a.week}周）" else "已调课（第${a.week}周）",
                    Toast.LENGTH_SHORT,
                ).show()
                adjustingCourse = null
                detailCourse = null
            },
            onRemove = { a -> viewModel.removeCourseAdjustment(a) },
        )
    }

    // 课程信息编辑弹层。
    // 它是 ModalBottomSheet（独立窗口，但铺满屏幕），放在 detailCourse 块之外：
    // 放在里面会随详情 sheet 一起被销毁。
    editingCourse?.let { editing ->
        CourseEditDialog(
            course = editing,
            onDismiss = { editingCourse = null },
            onSave = { custom ->
                viewModel.saveCustomCourse(custom)
                editingCourse = null
                // 关掉详情页：字段已经变了，留在旧详情上看不到修改结果，
                // 反而会让人以为没保存成功。
                detailCourse = null
                Toast.makeText(context, "已更新课程信息", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

// ---------------------------------------------------------------- 周视图网格

@Composable
private fun WeekPagerGrid(
    pagerState: PagerState,
    state: com.dhuers.app.ui.MainUiState,
    courses: List<CourseBlock>,
    periodTimes: List<PeriodTime>,
    paletteMap: Map<String, CoursePalette>,
    termStart: LocalDate,
    today: LocalDate,
    draft: GridDraft? = null,
    onCourseClick: (CourseBlock) -> Unit,
    onCourseLongClick: (CourseBlock) -> Unit = {},
) {
    val settings = state.settings
    val hiddenSet = remember(settings.hiddenCourses) { settings.hiddenCourses.toSet() }
    val hiddenHolidays = remember(settings.holidayHidden) { settings.holidayHidden.toSet() }
    // 一次甩动最多翻 1 周，拖过 25% 即可自然翻页，手感更跟手
    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapPositionalThreshold = 0.25f,
    )
    HorizontalPager(
        state = pagerState,
        // 排课时锁定翻周：横向手势要让给「拖着色块换天」
        userScrollEnabled = draft == null,
        // 预加载左右各 1 周，起滑首帧无需临时组合网格
        beyondViewportPageCount = 1,
        flingBehavior = flingBehavior,
        key = { it },
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        val week = page + 1
        val isCurrentPage = page == pagerState.currentPage
        val ws = remember(termStart, week) { TermCalculator.weekStart(termStart, week) }
        // 这一周要画的全部格子：正常课 + 被停课/被调走的占位。
        //
        // ★ 占位必须留在列表里。停课之后如果直接把这门课从 wc 里去掉，
        //   那一格就是空白 —— 用户分不清是自己停的、还是数据丢了，
        //   而且课上没有卡片就点不开弹窗，想撤销也没入口。
        val (wc, placeholderNotes) = remember(week, courses, hiddenSet, state.courseAdjustments) {
            val wcBase = courses.filter { it.coversWeek(week) && it.stableKey !in hiddenSet }
            val weekAdjustments = state.courseAdjustments.filter { it.week == week }
            val suspendedKeys = weekAdjustments.filter { it.isSuspend }.map { it.courseKey }.toSet()
            val movedMap = weekAdjustments.filter { it.isMove }
                .associateBy { it.courseKey }

            // 调课的目标位置也要画进网格：它是"这一周额外多出来的那一格"。
            // weeks 收窄成只有这一周，所以不会跑到别的周去。
            val movedIn = weekAdjustments.filter { it.isMove && it.targetDayOfWeek in 1..7 }
                .mapNotNull { m ->
                    val origin = wcBase.firstOrNull { it.stableKey == m.courseKey }
                        ?: return@mapNotNull null
                    origin.copy(
                        dayOfWeek = m.targetDayOfWeek,
                        startPeriod = m.targetStartPeriod,
                        endPeriod = m.targetEndPeriod,
                        place = m.targetPlace.ifBlank { origin.place },
                        weeks = listOf(week),
                        weeksText = "第${week}周",
                    )
                }

            // stableKey → 占位文案（只标原位置，不标调过去的新格子）
            val notes = buildMap {
                wcBase.forEach { c ->
                    if (c.stableKey in suspendedKeys) {
                        put(c.stableKey, "已停课")
                    } else {
                        movedMap[c.stableKey]?.let { m ->
                            val day = listOf("周一","周二","周三","周四","周五","周六","周日")
                                .getOrElse(m.targetDayOfWeek - 1) { "?" }
                            put(c.stableKey, "已调至$day 第${m.targetStartPeriod}-${m.targetEndPeriod}节")
                        }
                    }
                }
            }
            (wcBase + movedIn) to notes
        }
        val we = remember(ws) { ws.plusDays(6) }
        val dow = today.takeIf { !it.isBefore(ws) && !it.isAfter(we) }
        val listScroll = rememberScrollState()
        SyncBarScrim(listScroll, active = isCurrentPage)
        // 排课草稿只挂在当前周，避免误画到预加载的相邻周里
        val pageDraft = if (isCurrentPage) draft else null
        // 排课时把草稿时段滚进视野：点「加时段」会挑一段最近的空闲时间（常在 9-11 节），
        // 它可能落在屏幕外，不滚过去用户会以为按钮点了没反应
        val draftTop = pageDraft?.slots?.getOrNull(pageDraft.activeIndex)?.start
        val density = androidx.compose.ui.platform.LocalDensity.current
        LaunchedEffect(draftTop) {
            if (draftTop == null) return@LaunchedEffect
            val rowPx = with(density) { ScheduleRowHeight.toPx() }
            // 往上留一行做上下文，别把草稿卡顶到表头下面
            val target = ((draftTop - 2) * rowPx).toInt().coerceAtLeast(0)
            listScroll.animateScrollTo(target)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(listScroll)
        ) {
            ScheduleGrid(
                weekCourses = wc,
                placeholderNotes = placeholderNotes,
                weekStart = ws,
                today = dow,
                periodTimes = periodTimes,
                paletteMap = paletteMap,
                showWeekend = settings.showWeekend,
                holidayMark = settings.holidayMark,
                holidayRestMark = settings.holidayRestMark,
                hiddenHolidays = hiddenHolidays,
                draft = pageDraft,
                onCourseClick = onCourseClick,
                onCourseLongClick = onCourseLongClick,
            )
            Spacer(Modifier.height(116.dp))
        }
    }
}

// ---------------------------------------------------------------- 通用组件

@Composable
private fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    backdrop: Backdrop,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "glassBtnScale",
    )
    Box(
        Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .liquidGlassSurface(backdrop = backdrop, elevation = GlassElevation.Control)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(20.dp), tint = InkDark)
    }
}

@Composable
private fun PlusAction(
    icon: ImageVector,
    title: String,
    tint: Color = InkDark,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .clickable(onClick = onClick)
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (tint == InkDark) BrandGreen else tint)
        Spacer(Modifier.width(CdsSpace.md))
        Text(title, fontSize = CdsType.body, color = tint)
    }
}

/** 课表滚动 → 底栏遮罩联动（仅当前页生效，避免预加载邻页互相重置） */
@Composable
private fun SyncBarScrim(
    scrollState: androidx.compose.foundation.ScrollState,
    active: Boolean,
) {
    LaunchedEffect(scrollState, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { scrollState.isScrollInProgress }
            .collectLatest { scrolling ->
                animate(
                    initialValue = GlassBarState.scrimBoost,
                    targetValue = if (scrolling) 1f else 0f,
                    animationSpec = tween(com.dhuers.app.ui.theme.cds.CdsMotion.durSlow),
                ) { v, _ -> GlassBarState.scrimBoost = v }
            }
    }
}

// ---------------------------------------------------------------- 课程详情

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDetailSheet(
    course: CourseBlock,
    periodTimes: List<PeriodTime>,
    notes: List<CourseNote>,
    onDismiss: () -> Unit,
    onAddNote: () -> Unit,
    onOpenNote: (CourseNote) -> Unit,
    onToggleNoteDone: (CourseNote) -> Unit,
    /** 点右上角编辑按钮：打开课程信息编辑弹窗 */
    onEdit: () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .padding(horizontal = CdsLayout.gutter)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 用课程自己的配色和首字做图标：与课表网格里的色块对得上，
                // 比所有课共用一个蓝色书本更能让人确认「点对了哪门课」
                CourseMonogram(course.name, size = 58.dp, corner = 17.dp, fontSize = CdsType.display)
                Spacer(Modifier.width(CdsSpace.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        course.name,
                        fontSize = CdsType.titleLg,
                        lineHeight = 25.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(CdsSpace.hairline))
                    Text(
                        "${course.teacher.ifBlank { "教师待定" }} · ${course.place.ifBlank { "教室待定" }}",
                        fontSize = CdsType.body,
                        lineHeight = 18.sp,
                        color = InkMid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 编辑入口放在标题右侧：改的就是上面这几项信息，
                // 放在「课程笔记」旁边会让人以为只能改笔记。
                IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                    Icon(
                        CdsIcons.Edit,
                        "编辑课程信息",
                        tint = InkMid,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.height(CdsSpace.lg))
            DetailInfoRow(
                CdsIcons.Schedule, "时间",
                "${DAY_NAMES[course.dayOfWeek - 1]} ${periodRangeText(periodTimes, course.startPeriod, course.endPeriod)}（${periodSpanText(course.startPeriod, course.endPeriod)}）",
            )
            DetailInfoRow(
                CdsIcons.Notes, "周次",
                course.weeksText.ifBlank { course.weeks.joinToString("、") }
                    + if (course.isOneOff) "（单周 · 调课/补课）" else "",
            )
            DetailInfoRow(CdsIcons.LocationOn, "地点", course.place.ifBlank { "—" })
            DetailInfoRow(CdsIcons.Person, "教师", course.teacher.ifBlank { "—" })
            DetailInfoRow(CdsIcons.LocationCity, "校区", course.campus.ifBlank { "—" })
            DetailInfoRow(CdsIcons.School, "教学班", course.className.ifBlank { "—" })

            Spacer(Modifier.height(CdsSpace.lg))
            CourseNotesSection(
                notes = notes,
                onAdd = onAddNote,
                onOpen = onOpenNote,
                onToggleDone = onToggleNoteDone,
            )
        }
    }
}

@Composable
private fun DetailInfoRow(icon: ImageVector, label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = InkGray)
        Spacer(Modifier.width(CdsSpace.sm))
        Text(label, fontSize = CdsType.body, color = InkGray, modifier = Modifier.width(44.dp))
        Text(
            value,
            fontSize = CdsType.body,
            color = InkDark,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------- 搜索

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(
    courses: List<CourseBlock>,
    paletteMap: Map<String, CoursePalette>,
    periodTimes: List<PeriodTime>,
    onDismiss: () -> Unit,
    onPick: (CourseBlock) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        SyncSystemBarIcons()
        Column(Modifier.padding(horizontal = CdsLayout.gutter).padding(bottom = CdsSpace.xl)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索课程 / 教师 / 教室") },
                leadingIcon = { Icon(CdsIcons.Search, null, tint = InkGray) },
                singleLine = true,
                shape = RoundedCornerShape(CdsRadius.xl),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(CdsSpace.sm))
            val trimmed = query.trim()
            val results = if (trimmed.isEmpty()) emptyList() else courses.filter {
                it.name.contains(trimmed, true) ||
                    it.teacher.contains(trimmed, true) ||
                    it.place.contains(trimmed, true)
            }
            if (results.isEmpty()) {
                Text(
                    if (trimmed.isEmpty()) "输入关键词查找本学期课程" else "没有匹配的课程",
                    fontSize = CdsType.body,
                    color = InkGray,
                    modifier = Modifier.padding(vertical = CdsSpace.lg).fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    results.forEach { c ->
                        SearchResultRow(c, periodTimes, paletteMap, onClick = { onPick(c) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    course: CourseBlock,
    periodTimes: List<PeriodTime>,
    paletteMap: Map<String, CoursePalette>,
    onClick: () -> Unit,
) {
    val pal = paletteMap[course.name] ?: paletteFor(course.name)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .clickable(onClick = onClick)
            .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(pal.container))
        Spacer(Modifier.width(CdsSpace.md))
        Column(Modifier.weight(1f)) {
            Text(course.name, fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
            Text(
                "${periodRangeText(periodTimes, course.startPeriod, course.endPeriod)} · ${course.place}",
                fontSize = CdsType.bodySm,
                color = InkMid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(DAY_NAMES[course.dayOfWeek - 1], fontSize = CdsType.bodySm, color = InkGray)
        Spacer(Modifier.width(CdsSpace.sm))
        Text("第${course.startPeriod}-${course.endPeriod}节", fontSize = CdsType.bodySm, color = InkGray)
    }
}



// ---------------------------------------------------------------- 动态课程状态

private data class CourseStatus(
    val title: String,
    val name: String,
    val timeText: String,
    val place: String,
    /** 任课老师：首页卡把它和教室并排做成两个小胶囊。 */
    val teacher: String = "",
    /** 「周一 第2-3节」：直接给课表格子里的坐标，比纯时间更容易对上课程表。 */
    val dayPeriod: String = "",
    /** 正在上课或距上课 ≤ 30 分钟：首页卡片自动切到课程模式。 */
    val autoFocus: Boolean = false,
)

private fun durationText(minutes: Long): String =
    if (minutes < 60) "${minutes}分钟"
    else "${minutes / 60}小时" + (if (minutes % 60 > 0) "${minutes % 60}分钟" else "")

private fun computeCourseStatus(
    courses: List<CourseBlock>,
    hidden: Set<String>,
    today: LocalDate,
    now: LocalTime,
    termStart: LocalDate,
    termWeeks: Int,
    pts: List<PeriodTime>,
    /** 调课 / 停课规则：不传的话「下一节课」卡片会和网格对不上 */
    adjustments: List<com.dhuers.app.data.model.CourseAdjustment> = emptyList(),
): CourseStatus? {
    if (courses.isEmpty() || pts.isEmpty()) return null
    val realWeek = TermCalculator.weekOf(termStart, today)
    val inTerm = !today.isBefore(termStart) && realWeek <= termWeeks

    fun startOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.startHour, it.startMinute) }
    fun endOf(p: Int) = pts.getOrNull(p - 1)?.let { LocalTime.of(it.endHour, it.endMinute) }
    /**
     * 某一天实际要上的课。
     *
     * ★ 这里是「调课 / 停课」唯一生效点。
     *   课表网格、下一节课卡片、今日时间轴全部走这个函数，
     *   所以只要在这一层套上调整规则，所有展示就自动一致 ——
     *   不用在每个 UI 里各写一遍，也不会出现网格改了、卡片没改。
     *
     * applyAdjustments 会：剔除被停课/被移走的原条目，
     * 并把调课后的目标位置作为新条目追加（只在该周出现）。
     */
    /**
     * 某天所有格子，含「已停课/已调走」的占位。
     *
     * 课表网格用它 —— 占位必须画出来，否则课"消失"后点不到、也撤销不了。
     */
    fun daySlots(day: LocalDate, week: Int): List<com.dhuers.app.data.model.ScheduleSlot> {
        // ⚠ 这里不能先按 dayOfWeek 过滤再调 applyAdjustments。
        //
        //   调课会把一门课从 A 日挪到 B 日。applyAdjustments 内部靠
        //       courses.firstOrNull { it.stableKey == m.courseKey }
        //   去找「被调走的那门课」并生成新位置条目。
        //   如果传进去的 courses 已经按当天过滤过，那么查 B 日格子时
        //   那门课根本不在列表里 → 找不到 → 新位置不追加
        //   → 调课目标日永远看不到这节课（原实现的实际 bug）。
        //
        //   正确顺序：先用**全周**课程套规则，再按 dayOfWeek 筛结果。
        //   hiddenCourses 是全周层面的「永久隐藏」，可以先滤，不影响调课查找 ——
        //   但要注意：被隐藏的课被调走后，新位置 stableKey 与原位不同，
        //   若用户只隐藏了原位，调课后仍会出现。这是可接受的语义（隐藏的是那个格子）。
        val base = courses.filter { week in it.weeks && it.stableKey !in hidden }
        return com.dhuers.app.data.model.applyAdjustments(
            courses = base,
            adjustments = adjustments,
            week = week,
        )
            .filter { it.course.dayOfWeek == day.dayOfWeek.value && week in it.course.weeks }
            .sortedBy { it.course.startPeriod }
    }

    /**
     * 某天**实际上要上**的课（不含占位）。
     *
     * 「下一节课」卡片、今日时间轴用它 —— 这些是业务判断，
     * 已停课的不能算成"要上课"。
     */
    fun dayCourses(day: LocalDate, week: Int): List<CourseBlock> =
        daySlots(day, week).filter { !it.isPlaceholder }.map { it.course }

    // 卡片上「周一 第2-3节」这两个信息来自课表格子本身，用户对着课表能立刻定位
    fun dayPeriodOf(day: LocalDate, c: CourseBlock): String {
        val wd = "一二三四五六日"[day.dayOfWeek.value - 1]
        val start = c.startPeriod
        val end = c.endPeriod
        val period = if (end > start) "第${start}-${end}节" else "第${start}节"
        return "周$wd $period"
    }

    if (inTerm) {
        val list = dayCourses(today, realWeek)
        for (c in list) {
            val st = startOf(c.startPeriod)
            val en = endOf(c.endPeriod)
            if (st != null && en != null && !now.isBefore(st) && !now.isAfter(en)) {
                val mins = java.time.Duration.between(now, en).toMinutes().coerceAtLeast(0)
                return CourseStatus(
                    "正在上课 · 还有${durationText(mins)}下课", c.name, "$st–$en", c.place,
                    teacher = c.teacher,
                    dayPeriod = dayPeriodOf(today, c),
                    autoFocus = true,
                )
            }
        }
        for (c in list) {
            val st = startOf(c.startPeriod) ?: continue
            if (now.isBefore(st)) {
                val mins = java.time.Duration.between(now, st).toMinutes()
                return CourseStatus(
                    "下一节课 · ${durationText(mins)}后", c.name, "$st–${endOf(c.endPeriod)}", c.place,
                    teacher = c.teacher,
                    dayPeriod = dayPeriodOf(today, c),
                    autoFocus = mins <= 30,
                )
            }
        }
    }
    for (d in 1..7L) {
        val day = today.plusDays(d)
        val week = TermCalculator.weekOf(termStart, day)
        if (week < 1 || week > termWeeks) continue
        val first = dayCourses(day, week).firstOrNull() ?: continue
        val st = startOf(first.startPeriod) ?: continue
        val dayLabel = if (d == 1L) "明天" else "周${"一二三四五六日"[day.dayOfWeek.value - 1]}"
        return CourseStatus(
            "下一节课 · $dayLabel $st", first.name, "$st–${endOf(first.endPeriod)}", first.place,
            teacher = first.teacher,
            dayPeriod = dayPeriodOf(day, first),
        )
    }
    return if (inTerm) CourseStatus("今日课程已结束", "近期无更多课程", "", "")
    else CourseStatus("假期中", "暂无课程安排", "", "")
}

/**
 * 进入画布排课模式：
 * - 从「课表异动」进来时，通知里写明的新时间直接作为幽灵块涂在课表上，用户确认即可；
 *   互调 / 停课 / 待确认的原文没写新时间，就留一个空格让他自己点。
 * - 从「+ 添加课程」进来时，自动找当天最近的一个空位作为起点。
 */
private fun buildArrangeState(
    change: com.dhuers.app.data.xuexitong.ScheduleChange?,
    courses: List<CourseBlock>,
    termWeeks: Int,
    termStart: LocalDate,
    /** 进入排课那一刻课表正在显示第几周，供「本周」快捷使用 */
    visibleWeek: Int,
    maxPeriod: Int = 13,
): ArrangeState {
    val known = change != null && change.applicable
    val day = if (known) change?.toDate?.dayOfWeek?.value else null
    val start = if (known) change?.toStartPeriod else null
    val end = if (known) change?.toEndPeriod else null
    val slot = if (day != null && start != null) {
        ArrangeSlot(day, start, (end ?: start).coerceAtLeast(start))
    } else {
        // 没有指定时间：从今天这一列往下找一段两节的空位
        val todayDay = TermCalculator.today().dayOfWeek.value
        firstFreeSlot(courses, todayDay, maxPeriod)
    }
    // 预填周次：任何时候都要给出「当前周」，不能因为不是调课通知就传 null。
    // 旧写法只在 known（来自调课通知）时才算周次，从「+ 添加课程」进来时
    // prefillWeek=null → ArrangeState 里回落到 startWeek=1 / endWeek=termWeeks，
    // 于是面板永远默认勾中「1-19周」，想只加「本周」得自己翻出隐藏的逐周网格。
    // 现在无通知时按今天推算，用户点进来默认就是本周。
    val week = TermCalculator.weekOf(
        termStart,
        if (known) change?.toDate ?: TermCalculator.today() else TermCalculator.today(),
    ).coerceIn(1, termWeeks)
    return ArrangeState(
        courses = courses,
        termWeeks = termWeeks,
        prefillName = change?.courseName.orEmpty(),
        prefillPlace = if (known) change?.place.orEmpty() else "",
        prefillSlots = listOf(slot),
        prefillWeek = week,
        // 「本周」= 屏幕上正在显示的那一周，不是今天所在的周
        visibleWeek = visibleWeek.coerceIn(1, termWeeks),
    )
}

/** 从指定那天开始，找第一段没被占用的两节课 */
private fun firstFreeSlot(
    courses: List<CourseBlock>,
    preferredDay: Int,
    maxPeriod: Int = 13,
): ArrangeSlot {
    val limit = maxPeriod.coerceAtLeast(2)
    val starts = buildList {
        for (s in 1..(limit - 1) step 2) add(s)
        // 上限为奇数（例如东华 13 节）时，补查末尾两节（12-13 节）
        if (limit % 2 == 1) add(limit - 1)
    }
    val days = listOf(preferredDay, 1, 3, 5, 2, 4, 6, 7).map { ((it - 1) % 7) + 1 }.distinct()
    for (d in days) {
        for (s in starts) {
            val e = s + 1
            val clash = courses.any { c ->
                c.dayOfWeek == d && !(e < c.startPeriod || s > c.endPeriod)
            }
            if (!clash) return ArrangeSlot(d, s, e)
        }
    }
    return ArrangeSlot(preferredDay, 1, 2)
}
