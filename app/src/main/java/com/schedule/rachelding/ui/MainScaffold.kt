package com.schedule.rachelding.ui

import androidx.compose.animation.AnimatedContent
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsPalette
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.schedule.rachelding.ui.common.GlassTabBar
import com.schedule.rachelding.ui.common.GlassBarState
import com.schedule.rachelding.ui.common.LocalTabPressScale
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.schedule.rachelding.ui.glass.DampedDragAnimation
import com.schedule.rachelding.ui.glass.GlassElevation
import com.schedule.rachelding.ui.glass.liquidGlassSurface
import com.schedule.rachelding.ui.glass.InteractiveHighlight
import com.schedule.rachelding.ui.profile.ProfileScreen
import com.schedule.rachelding.ui.navigation.LocalPredictiveBack
import com.schedule.rachelding.ui.navigation.LocalPageActive
import com.schedule.rachelding.ui.schedule.ScheduleScreen
import com.schedule.rachelding.data.pickup.IdentityCode
import com.schedule.rachelding.data.pickup.PickupLauncher
import com.schedule.rachelding.data.local.BottomBarConfig
import com.schedule.rachelding.data.local.TabId
import com.schedule.rachelding.ui.theme.BarCenterVeil
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.BarScrim
import com.schedule.rachelding.ui.theme.BarTopGlint
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.IsDark
import com.schedule.rachelding.ui.theme.SageBg
import com.schedule.rachelding.ui.theme.appBackground
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** 底栏档位数上限（用于药丸动画的 valueRange 兜底） */
private const val MaxTabs = 5

/** 「首页」那个 tab（议程页）：1。返回键统一回到这里，不直接退到桌面。 */
private const val HOME_TAB = 1

/**
 * 底栏顺序：课程 / 日程 / U净 / 学习 / 我的。
 *
 * ★ 索引是硬约定，改顺序必须同步改 MainScaffold 里 when(tab) 的分支，
 *   以及任何依赖 selectedTab 数值的逻辑。
 */
/**
 * tab id → (图标, 名称)。
 *
 * 与 [com.schedule.rachelding.data.local.TabId] 一一对应：
 * id 决定页面内容，顺序与显隐由 BottomBarConfig 决定，
 * 所以这里只做「查定义」，不再承担排序职责。
 */
private val TabDefs: Map<Int, Pair<ImageVector, String>> = mapOf(
    0 to (CdsIcons.CalendarMonth to "课程"),
    // 日程用 Schedule（表盘 + 指针），与「课程」的 CalendarMonth（日历格子）在轮廓上
    // 区分明显；之前用的 EventNote 也是带横线的纸面，缩小到 22dp 后和日历几乎一样。
    1 to (CdsIcons.Schedule to "首页"),
    // U净：校园共享设备（饮水 / 洗浴 / 吹风 / 洗衣），插在学习与我的之间
    2 to (com.schedule.rachelding.ui.ujing.UJingIcon to "U净"),
    // 「学习」承载校内学业相关入口（成绩/考试/六级/考研）
    3 to (CdsIcons.School to "学习"),
    4 to (CdsIcons.Person to "我的"),
)

/** tab id 与 BottomBarConfig 里字符串 id 的映射（同一套语义，两处表示） */
private val TAB_ID_BY_INDEX = listOf(
    TabId.COURSE, TabId.SCHEDULE, TabId.UJING, TabId.STUDY, TabId.PROFILE,
)

private fun indexOfTabId(id: String): Int = TAB_ID_BY_INDEX.indexOf(id).takeIf { it >= 0 } ?: 0

/**
 * 把用户配置解析成实际要渲染的 tab 列表。
 *
 * 返回的每一项是 (tab id, 图标, 名称)，
 * **顺序即渲染顺序**，长度即底栏档位数。
 */
private fun resolveTabs(config: BottomBarConfig): List<Triple<Int, ImageVector, String>> {
    val out = ArrayList<Triple<Int, ImageVector, String>>(config.visible.size)
    for (id in config.visible) {
        val idx = indexOfTabId(id)
        val def = TabDefs[idx] ?: continue
        out.add(Triple(idx, def.first, def.second))
    }
    if (out.isEmpty()) {
        // 兜底：配置全空时回到默认 5 个，绝不让底栏消失
        for (entry in TabDefs.entries.sortedBy { it.key }) {
            out.add(Triple(entry.key, entry.value.first, entry.value.second))
        }
    }
    return out
}

/** 选项内容的按压缩放系数（拖动药丸时图标随之放大） */

/** 画布排课模式开关：开启时底栏让位，把底部空间还给排课表单 */
val LocalArrangeMode = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** 主框架：内容 + 悬浮液态玻璃底栏（backdrop 实时折射课程内容） */
@Composable
fun MainScaffold(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    /** 底栏顺序与显隐：用户改完立刻生效 */
    val bottomBarConfig by viewModel.bottomBar.collectAsStateWithLifecycle()
    // 提前取好 context：面板里的身份码入口要用，而它比原来那处 context 声明更早。
    val context = androidx.compose.ui.platform.LocalContext.current
    val xuexitongModel: com.schedule.rachelding.ui.xuexitong.XuexitongViewModel = viewModel()
    com.schedule.rachelding.ui.xuexitong.XuexitongNotificationPermissionEffect(xuexitongModel)
    // 学习页的数据源：教务考试/成绩 + 学习笔记。直接从 Application 容器取，
    // 这两者是进程级单例，没必要再包一层 ViewModel。
    val appContainer = (androidx.compose.ui.platform.LocalContext.current.applicationContext
        as com.schedule.rachelding.TimetableApp).container
    val tabStateHolder = rememberSaveableStateHolder()
    val backdrop = rememberLayerBackdrop()
    // 画布排课模式：底栏让位，否则会压住底部的排课表单（demo 也是这么处理的）
    var arrangeActive by remember { mutableStateOf(false) }

    // ── 底栏中央上滑面板
    var sheetOpen by remember { mutableStateOf(false) }
    // 上滑累计位移（px）；超过阈值就展开
    var pullUp by remember { mutableStateOf(0f) }
    // ★ 跟手阶段（册16 位移轴·抽屉的前置）
    //
    //   原来只有「累计位移超过 22dp 就置 sheetOpen=true」这一条路，
    //   手感和开关一样：划一下、啪地出来，中间没有任何过渡。
    //
    //   现在把手势拆成两段：
    //     拖动中 → pullFraction 0..1 连续跟随手指，面板同步上浮（跟手）
    //     松手   → 按「位移 + 速度」决定开/关，交给 spring 落位
    //
    //   只有超过 12% 才开始跟手，避免轻触时面板跟着抖。
    var pullFraction by remember { mutableStateOf(0f) }
    // 拖动速度（px/s），松手时用它做甩动判定
    var dragVelocity by remember { mutableStateOf(0f) }
    // ★ 把手位移直接从 pullUp 算，不用 Animatable。
    //
    //   原来用 Animatable + 每帧 launch 协程 snapTo，多个协程抢同一个
    //   Animatable 会互相打断，手感是高频抽搐。
    //   这里的位移是「拖动的纯函数」，没有任何动画插值需求：
    //   手指划多少，把手就移多少（阻尼 0.5），松手 pullUp 归零就自然回位。
    //   要回弹的顺滑感，用 animateFloatAsState 做一次插值即可，它内部只有一个协程。
    val handleLift by androidx.compose.animation.core.animateFloatAsState(
        targetValue = (pullUp / 2f).coerceIn(0f, 40f),
        animationSpec = androidx.compose.animation.core.spring(
            // ζ=0.6 的过冲 = e^(-πζ/√(1-ζ²)) = 9.48%，超 skill 的 ≤8%。
            // 0.72 → 3.84%，同时保持「弹一下」的手感，不会软成阻尼。
            dampingRatio = 0.72f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
        ),
        label = "handle-lift",
    )
    // 触点反馈：按住时把手横向绷开一点点（微交互 160–260ms，册3/10）
    var handlePressed by remember { mutableStateOf(false) }
    val handleScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (handlePressed || pullFraction > 0.02f) 1.35f else 1f,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 180),
        label = "handle-scale",
    )
    // ★ 宽度是 Dp，必须用 animateDpAsState。
    //   animateFloatAsState 只吃 Float —— 写成 30.dp 会报
    //   "Argument type mismatch: actual type is 'Dp', but 'Float' was expected"。
    val handleWidth by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (handlePressed || pullFraction > 0.02f) 30.dp else 20.dp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 200,
            easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
        ),
        label = "handle-width",
    )
    val pullThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        22.dp.toPx()
    }
    // 回弹动画用（给别处复用）
    val animationScope = rememberCoroutineScope()

    // ── 震动反馈（四个节点分档）
    //
    //   项目原有做法是统一 KEYBOARD_TAP（轻震），够用但「不爽」。
    //   这里按交互语义分档，不同事件给不同手感：
    //
    //     按住把手        → VIRTUAL_KEY      极轻，确认「摸到了」
    //     越过展开阈值    → CONFIRM          中重，明确「成了」
    //     面板展开完成    → SEGMENT_TICK     轻，落位结束
    //     甩动关闭 / 上滑开 → GESTURE_START  重，动作起点
    //
    //   ★ 荣耀/华为 ROM 的坑：Compose 的 HapticFeedbackType.TextHandleMove
    //     会被归类成「文本光标移动」而静默忽略，所以全部走
    //     View.performHapticFeedback + FLAG_IGNORE_GLOBAL_SETTING
    //     （与 MainScaffold 底栏、StudyScreen 保持同一套）。
    val hapticView = androidx.compose.ui.platform.LocalView.current
    val hapticOf: (Int) -> Unit = { kind ->
        runCatching {
            hapticView.performHapticFeedback(
                kind,
                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
            )
        }
        Unit
    }
    // 阈值穿越只响一次，避免拖动过程中连续震
    var thresholdArmed by remember { mutableStateOf(true) }

    // 面板里的功能模块，按主人指定的布局：
    //
    //   第一行：拼多多身份码 | 拼多多待取快递
    //   第二行：淘宝身份码   | 淘宝待取快递
    //
    // 菜鸟/京东/小红书不要。
    var showFriends by remember { mutableStateOf(false) }
    var showPower by remember { mutableStateOf(false) }
    /** 快递（码上取）覆盖层：和电费/座位同一套 EmilRoute 入场 */
    var showExpress by remember { mutableStateOf(false) }
    /** 作业覆盖层：和电费/座位同一套 EmilRoute 入场 */
    var showHomework by remember { mutableStateOf(false) }
    var homeworkFocus by remember { mutableStateOf<String?>(null) }
    var homeworkAutoOpen by remember { mutableStateOf(false) }
    var homeworkFromNotice by remember { mutableStateOf(false) }

    val closeHomework: () -> Unit = {
        if (homeworkFromNotice) {
            com.schedule.rachelding.ui.homework.NoticeCenterResume.pending = true
        }
        homeworkFocus = null
        homeworkAutoOpen = false
        homeworkFromNotice = false
        showHomework = false
    }

    // 取件码通知点开：落到快递页
    LaunchedEffect(com.aggapp.app.notify.ExpressOpenRequest.pending) {
        if (com.aggapp.app.notify.ExpressOpenRequest.pending) {
            com.aggapp.app.notify.ExpressOpenRequest.pending = false
            showExpress = true
        }
    }

    // 通知中心 / 课表长按的「直达某条作业」请求
    val pendingHomework by com.schedule.rachelding.ui.homework.HomeworkRequest.flow
        .collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(pendingHomework) {
        val req = pendingHomework ?: return@LaunchedEffect
        homeworkFocus = req.focusKey
        homeworkAutoOpen = req.autoOpen
        homeworkFromNotice = req.fromNoticeCenter
        showHomework = true
        com.schedule.rachelding.ui.homework.HomeworkRequest.consume()
    }
    /** 从常用应用点好友快捷入口时，要直接落在那个人的课表 */
    var pendingFriendId by remember { mutableStateOf<String?>(null) }
    /** 座位预约（学习通）覆盖层 */
    var showSeat by remember { mutableStateOf(false) }
    /** 空闲教室覆盖层：和座位/作业/快递同一套 EmilRoute 入场 */
    var showFreeClassroom by remember { mutableStateOf(false) }

    // ── 上滑工具栏
    //
    //   ★ 条目集合和「常用应用」相同：可选工具都是 QuickAppId.ALL，
    //     图标、文案、点击动作同一套（sheetItemOf / quickAction）。
    //   ★ 但**不是同步的设置**：留哪几个、什么顺序各存一份
    //     （quick_apps.json / sheet_tools.json），改一边不会动另一边。
    val sheetToolStore = remember { com.schedule.rachelding.data.local.SheetToolsStore(context) }
    var sheetIds by remember { mutableStateOf(sheetToolStore.load().ids) }
    var sheetEditing by remember { mutableStateOf(false) }

    /** 取件：deep link 打不开就退到应用商店，和原来工具栏里的行为一致 */
    val openPickup: (String) -> Unit = { key ->
        val t = com.schedule.rachelding.data.pickup.PickupLauncher.ALL.firstOrNull { it.key == key }
        if (t != null && !com.schedule.rachelding.data.pickup.PickupLauncher.open(context, t)) {
            com.schedule.rachelding.data.pickup.PickupLauncher.openStore(context, t.pkg)
        }
    }

    /** 常用应用 id → 动作。首页宫格与上滑工具栏共用，不再各写一份 */
    val quickAction: (String) -> Unit = { id ->
        val Q = com.schedule.rachelding.data.local.QuickAppId
        when (id) {
            Q.TIMETABLE -> viewModel.setTab(0)
            Q.GRADES -> viewModel.openStudy(0)
            Q.EXAMS -> viewModel.openStudy(1)
            Q.CET -> viewModel.openStudy(2)
            Q.KAOYAN -> viewModel.openStudy(3)
            Q.BACK_HOME -> if (com.schedule.rachelding.data.local.DevFlagsState.showHome) viewModel.openStudy(4)
            Q.UJING -> viewModel.setTab(2)
            Q.NOTICES -> viewModel.requestOpenNotices()
            Q.FRIENDS -> showFriends = true
            Q.POWER -> showPower = true
            Q.SEAT -> showSeat = true
            Q.EXPRESS -> showExpress = true
            Q.FREE_CLASSROOM -> showFreeClassroom = true
            Q.HOMEWORK -> {
                homeworkFocus = null
                homeworkAutoOpen = false
                homeworkFromNotice = false
                showHomework = true
            }
            else -> if (id.startsWith(Q.FRIEND_PREFIX)) {
                pendingFriendId = id.removePrefix(Q.FRIEND_PREFIX)
                showFriends = true
            }
        }
    }

    /** 取件入口的副标题：装了就写用途，没装直接说没装 */
    val pickHint: (String, String) -> String = { pkg, text ->
        if (com.schedule.rachelding.data.pickup.PickupLauncher.installed(context, pkg)) text else "未安装"
    }

    /** id → 面板格子。图标直接复用首页宫格那套 iconOf，两处长得一模一样 */
    val sheetItemOf: (String) -> SheetItem = { id ->
        val Q = com.schedule.rachelding.data.local.QuickAppId
        val hint = when (id) {
            Q.TIMETABLE -> "回到本周课表"
            Q.GRADES -> "期末成绩 · 绩点"
            Q.EXAMS -> "考试安排与倒计时"
            Q.HOMEWORK -> "未交作业 · 截止提醒"
            Q.UJING -> "饮水 · 吹风 · 洗衣"
            Q.CET -> "六级备考"
            Q.KAOYAN -> "考研计划与分数"
            Q.BACK_HOME -> "回家路线"
            Q.NOTICES -> "教务调课 · 停课变动"
            Q.FRIENDS -> "看好友课表 · 找共同空档"
            Q.POWER -> "宿舍电费 · 余额与缴费"
            Q.SEAT -> "图书馆座位预约"
            Q.EXPRESS -> "身份码 · 包裹动态 · 取件码"
            Q.FREE_CLASSROOM -> "查空闲教室"
            else -> if (id.startsWith(Q.FRIEND_PREFIX)) "好友课表" else ""
        }
        SheetItem(
            id = id,
            label = Q.label(id),
            icon = com.schedule.rachelding.ui.agenda.iconOf(id),
            hint = hint,
            onClick = { quickAction(id) },
        )
    }

    // 候选固定按 QuickAppId.availableFor 排，编辑态不会因为「当前顺序」而跳来跳去，
    // 东华大学下自动隐藏电费、座位预约与调课通知。
    val sheetCandidates = com.schedule.rachelding.data.local.QuickAppId
        .availableFor(state.settings.baseUrl)
        // 「回家」默认隐藏；开发者模式打开后才进候选
        .filter { it != com.schedule.rachelding.data.local.QuickAppId.BACK_HOME ||
            com.schedule.rachelding.data.local.DevFlagsState.showHome }
        .map(sheetItemOf)
    val sheetItems = sheetIds
        .filter { com.schedule.rachelding.data.local.QuickAppId.isVisibleFor(it, state.settings.baseUrl) }
        .map(sheetItemOf)

    // 学习页的学校与账号：只服务成绩/考试，与课表来源分开。
    // 解密一次就够，key 变化（切学校、换账号）才重算。
    val studyCreds = remember(
        state.settings.studyBaseUrl,
        state.settings.baseUrl,
        state.settings.account,
        state.settings.passwordEnc,
        // 在学习页里填完账号 → 这个号变 → 立刻重算，不再「保存了没反应」
        state.studyCredsEpoch,
    ) { viewModel.studyCredsOf() }

    // 好友页用的「我的本周课程」：与课程页同一套 EffectiveCourses 口径
    val friendWeek = remember(state.schedule, state.settings) {
        runCatching {
            com.schedule.rachelding.data.local.EffectiveCourses.currentWeek(state.settings)
        }.getOrDefault(0)
    }
    // 返回键：先关功能面板，再回首页，最后才交给系统退出。
    // 内层页（电费、好友课表、订单、笔记）自己的 BackHandler 会先响应，
    // 这里只兜住「停在某个 tab 里按返回」这一层。
    androidx.activity.compose.BackHandler(
        enabled = sheetOpen || state.selectedTab != HOME_TAB,
    ) {
        if (sheetOpen) {
            sheetOpen = false
            sheetEditing = false
        } else {
            viewModel.setTab(HOME_TAB)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(appBackground())
    ) {
        // 内容注册为玻璃折射源：底栏实时折射滚动的课程卡片
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
        ) {
            AnimatedContent(
                targetState = state.selectedTab,
                // 切 tab：淡入 + 0.985 的落定（emil 口径）。缩放小到几乎看不出，
                // 但整块内容会「落下来」，比纯淡入有实感。动画时长受 CdsReduceMotion 约束。
                transitionSpec = {
                    (
                        fadeIn(
                            tween(
                                com.schedule.rachelding.ui.theme.cds.CdsReduceMotion.scale(
                                    com.schedule.rachelding.ui.theme.cds.CdsMotion.durBase
                                ),
                                easing = com.schedule.rachelding.ui.theme.cds.CdsMotion.EaseOut,
                            )
                        ) + scaleIn(
                            initialScale = 0.985f,
                            transformOrigin = TransformOrigin(0.5f, 0.35f),
                            animationSpec = tween(
                                com.schedule.rachelding.ui.theme.cds.CdsReduceMotion.scale(
                                    com.schedule.rachelding.ui.theme.cds.CdsMotion.durBase
                                ),
                                easing = com.schedule.rachelding.ui.theme.cds.CdsMotion.EaseOut,
                            ),
                        )
                    ) togetherWith fadeOut(
                        tween(
                            com.schedule.rachelding.ui.theme.cds.CdsReduceMotion.scale(
                                com.schedule.rachelding.ui.theme.cds.CdsMotion.durBase
                            )
                        )
                    )
                },
                label = "tab",
            ) { tab ->
                tabStateHolder.SaveableStateProvider(tab) {
                    CompositionLocalProvider(LocalPredictiveBack provides state.settings.predictiveBack, LocalPageActive provides (tab == state.selectedTab), LocalArrangeMode provides { on: Boolean -> arrangeActive = on }) {
                    when (tab) {
                        1 -> com.schedule.rachelding.ui.agenda.AgendaScreen(
                            viewModel = viewModel,
                            // 常用应用的动作统一在 quickAction 里解释，工具栏共用同一个
                            onQuickAction = quickAction,
                        )
                        // U净：四个共享设备业务。ViewModel 用 Factory 注入自己的 Store，
                        // 与教务 / 学习通的状态完全隔离。
                        2 -> com.schedule.rachelding.ui.ujing.UJingScreen(
                            androidx.lifecycle.viewmodel.compose.viewModel(
                                factory = com.schedule.rachelding.ui.ujing.UJingViewModel
                                    .Factory(appContainer.ujing),
                            )
                        )
                        3 -> com.schedule.rachelding.ui.study.StudyScreen(
                            urp = appContainer.urp,
                            wzzy = appContainer.wzzy,
                            dhu = appContainer.dhu,
                            notes = appContainer.studyNotes,
                            cache = appContainer.scoreCache,
                            showHome = com.schedule.rachelding.data.local.DevFlagsState.showHome,
                            pickStore = appContainer.pickOverrides,
                            kaoyanRepo = appContainer.kaoyan,
                            kaoyanPlan = appContainer.kaoyanPlan,
                            kaoyanScore = appContainer.kaoyanScore,
                            kaoyanProfile = appContainer.kaoyanProfile,
                            settings = state.settings,
                            onPickSchool = viewModel::setStudySchool,
                            focusSection = state.studySectionRequested,
                            studyBaseUrl = state.settings.studyBaseUrl.ifBlank { state.settings.baseUrl },
                            studyAccount = studyCreds.first,
                            studyPassword = studyCreds.second,
                            onSaveStudyCreds = viewModel::saveStudyCreds,
                            scheduleSourceBaseUrl = state.schedule?.baseUrl.orEmpty(),
                            onFixScheduleBaseUrl = viewModel::setBaseUrl,
                            keepAliveOn = state.settings.wzzyKeepAliveEnabled,
                            onToggleKeepAlive = viewModel::setWzzyKeepAliveEnabled,
                            wzzyPollStart = state.settings.wzzyPollStart,
                            wzzyPollEnd = state.settings.wzzyPollEnd,
                            onWzzyPollStartChange = viewModel::setWzzyPollStart,
                            onWzzyPollEndChange = viewModel::setWzzyPollEnd,
                            onFocusConsumed = viewModel::consumeStudySection,
                            heartbeatServiceOn = state.settings.urpHeartbeatServiceEnabled,
                            onToggleHeartbeatService = viewModel::setUrpHeartbeatServiceEnabled,
                            pollSettings = state.settings,
                            onPollStartChange = viewModel::setPollWindowStart,
                            onPollEndChange = viewModel::setPollWindowEnd,
                        )
                        4 -> ProfileScreen(viewModel, xuexitongModel)
                        else -> ScheduleScreen(viewModel, xuexitongModel, wzzy = appContainer.wzzy)
                    }
                    }
                }
            }
        }

        // 排课模式收起底栏：底部整块让给排课表单，避免两张卡叠在一起
        androidx.compose.animation.AnimatedVisibility(
            visible = !arrangeActive,
            enter = fadeIn(tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSnap)),
            exit = fadeOut(tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSnap)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box {
                GlassTabBar(
                    tabs = resolveTabs(bottomBarConfig),
                    selectedId = state.selectedTab,
                    onTabSelected = viewModel::setTab,
                    backdrop = backdrop,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .navigationBarsPadding()
                        .padding(bottom = CdsSpace.sm),
                )

                // ★ 底栏中央上滑把手。
                //
                //   底栏 5 个 tab 已经占满宽度，再加功能只能缩图标或做二级菜单。
                //   这里在中央叠一个很小的把手，**上滑**弹出功能抽屉。
                //
                //   注意是上滑不是点击：用 draggable 记录纵向位移，
                //   累计上滑超过阈值才展开（同时点一下也能开，作为兜底）。
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        // ★ offset 用 handleLift 驱动，让把手真的跟着手指上移。
                        //   原来只用 draggable 累加数值、但没把数值画出来，
                        //   所以手感是「划了但把手不动」。
                        .offset(y = (-14).dp - (handleLift / 2).dp)
                        .size(width = 48.dp, height = 22.dp)
                        .clip(Capsule())
                        .layerBackdrop(rememberLayerBackdrop())
                        .liquidGlassSurface(
                            backdrop = backdrop,
                            elevation = GlassElevation.Chrome,
                            lensDp = 18.dp,
                            chromatic = true,
                            shadowAlpha = 0.06f,
                            highlightAlpha = 0.60f,
                            onSurface = {
                                drawRect(BarScrim.copy(alpha = BarScrim.alpha + 0.08f))
                            },
                        )
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                // ★ 不要在这里 launch 协程去 snapTo。
                                //
                                //   拖动回调每帧都会触发，每帧 launch 一个新协程抢着
                                //   snapTo 同一个 Animatable，互相打断 —— 表现就是把手
                                //   高频抖动（抽搐）。
                                //   Animatable 本身有互斥，正确做法是只用一个常驻协程
                                //   去消费目标值，这里只更新状态。
                                if (delta < 0) {
                                    pullUp += -delta
                                    // 跟手进度：从 threshold 到 threshold×4 之间线性映射 0→1
                                    // 低于 12% 不动，避免轻触时面板抖动（册16 跟手 lerp 思路）
                                    val lo = pullThresholdPx
                                    val hi = pullThresholdPx * 4f
                                    val raw = ((pullUp - lo) / (hi - lo)).coerceIn(0f, 1f)
                                    pullFraction = if (raw < 0.12f) 0f else raw
                                    // ② 越过阈值：中重一记，只响一次（thresholdArmed 复位）
                                    if (pullFraction > 0.5f && thresholdArmed) {
                                        thresholdArmed = false
                                        hapticOf(android.view.HapticFeedbackConstants.CONFIRM)
                                    } else if (pullFraction < 0.4f && !thresholdArmed) {
                                        // 退回去再给一次「回弹」感，但换成轻档，避免同一种味道
                                        thresholdArmed = true
                                    }
                                } else {
                                    pullUp = (pullUp - delta).coerceAtLeast(0f)
                                    val lo = pullThresholdPx
                                    val hi = pullThresholdPx * 4f
                                    val raw = ((pullUp - lo) / (hi - lo)).coerceIn(0f, 1f)
                                    pullFraction = if (raw < 0.12f) 0f else raw
                                }
                            },
                            onDragStarted = {
                                handlePressed = true
                                dragVelocity = 0f
                                thresholdArmed = true
                                // ① 摸到了：极轻一记
                                hapticOf(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                            },
                            onDragStopped = { velocity ->
                                handlePressed = false
                                dragVelocity = velocity
                                // ★ 松手判定：位移过半 或 向上甩得够快，就开。
                                //
                                //   只看位移的话，快速轻扫（位移不到一半但速度很大）
                                //   会被判成「没想开」，手感很闷。
                                //   速度阈值 600px/s 是常见甩动判定的下沿。
                                val flungUp = velocity < -600f
                                val passedHalf = pullFraction > 0.5f
                                if (flungUp || passedHalf) {
                                    // 甩动开：重档，动作起点
                                    if (flungUp) {
                                        hapticOf(
                                            android.view.HapticFeedbackConstants.GESTURE_START
                                        )
                                    }
                                    sheetOpen = true
                                }
                                pullUp = 0f
                                pullFraction = 0f
                            },
                        )
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { sheetOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(handleWidth)
                            .height(3.dp)
                            .clip(Capsule())
                            .graphicsLayer {
                                scaleX = handleScale
                                scaleY = handleScale
                            }
                            // 拖动中加深：当前态用 Ink 系，不用强调色（强调色只给数据）
                            .background(
                                InkGray.copy(
                                    alpha = 0.45f + 0.35f * pullFraction.coerceIn(0f, 1f)
                                )
                            )
                    )
                }
            }
        }
    }

    if (showFriends) {
        com.schedule.rachelding.ui.common.EmilRoute(key = "friends") {
        com.schedule.rachelding.ui.friends.FriendsScreen(
            // ★ 必须走 mergedCourses：手动添加的课程存在 settings.customCourses 里，
            //   不在教务课表缓存中。只传 schedule.courses 的话，
            //   「共同空闲」会漏掉自己手动加的那些课，算出来的空档是假的。
            myAllCourses = remember(state.schedule, state.settings.customCourses) {
                com.schedule.rachelding.data.local.mergedCourses(state.schedule, state.settings)
            },
            myPeriods = state.settings.periodTimes(),
            myAccount = state.settings.account,
            myBaseUrl = state.settings.baseUrl,
            myName = state.schedule?.student?.name.orEmpty(),
            myAdjustments = state.courseAdjustments,
            myHidden = state.settings.hiddenCourses,
            periodTimes = state.settings.periodTimes(),
            // weekStart 必须是本周一。以前直接传 LocalDate.now()，
            // 于是「今天」被当成周一画在表头第一列，后面的「二三四」跟着整体错位一天。
            weekStart = java.time.LocalDate.now()
                .minusDays((java.time.LocalDate.now().dayOfWeek.value - 1).toLong()),
            today = java.time.LocalDate.now(),
            week = friendWeek,
            termWeeks = state.settings.termWeeks,
            initialFriendId = pendingFriendId,
            onQuickAppsChanged = { viewModel.bumpQuickApps() },
            onBack = {
                showFriends = false
                pendingFriendId = null
            },
        )
        }
    }

    if (showSeat) {
        com.schedule.rachelding.ui.common.EmilRoute(key = "seat") {
            com.schedule.rachelding.ui.seat.SeatScreen(onBack = { showSeat = false })
        }
    }

    if (showFreeClassroom) {
        // 侧滑/返回键 → 关闭覆盖层回上页，不退出 App
        androidx.activity.compose.BackHandler(enabled = true) { showFreeClassroom = false }
        com.schedule.rachelding.ui.common.EmilRoute(key = "free_classroom") {
            com.schedule.rachelding.ui.freeclassroom.FreeClassroomScreen(
                urp = appContainer.urp,
                settings = state.settings,
                onBack = { showFreeClassroom = false },
            )
        }
    }

    if (showHomework) {
        // 返回先关作答页（HomeworkHost 内部的 BackHandler），再关整个覆盖层回到原处，
        // 而不是直接退到桌面。
        androidx.activity.compose.BackHandler(enabled = true) { closeHomework() }
        com.schedule.rachelding.ui.common.EmilRoute(key = "homework") {
            com.schedule.rachelding.ui.homework.HomeworkHost(
                focusKey = homeworkFocus,
                autoOpen = homeworkAutoOpen,
                onBack = closeHomework,
            )
        }
    }

    if (showExpress) {
        com.schedule.rachelding.ui.common.EmilRoute(key = "express") {
            // 必须包一层 AggTheme：否则覆盖层用的是主 App 的 M3 配色，
            // 登录卡片会变成紫色系，和 CDS 不搭。
            com.aggapp.app.ui.theme.AggTheme {
                com.aggapp.app.ui.AggScaffold(onExit = { showExpress = false })
            }
        }
    }

    if (showPower) {
        com.schedule.rachelding.ui.common.EmilRoute(key = "power") {
            com.schedule.rachelding.ui.power.PowerScreen(onBack = { showPower = false })
        }
    }

    // ── 上滑功能面板
    BottomSheetPanel(
        visible = sheetOpen,
        backdrop = backdrop,
        // 跟手进度：面板在拖动阶段就跟着手指上浮，不是等松手才动
        pullFraction = pullFraction,
        onDismiss = {
            sheetOpen = false
            sheetEditing = false
        },
        items = sheetItems,
        editing = sheetEditing,
        onEnterEditing = { sheetEditing = true },
        candidates = sheetCandidates,
        selectedIds = sheetIds.toSet(),
        onToggleTool = { id ->
            // 只写工具栏自己的文件；首页「常用应用」不受影响（不是同步）。
            // 优先保留当前学校下可见项，避免其它学校的隐藏项占满 MAX=8 导致新加工具被静默截断。
            val visible = sheetIds.filter {
                com.schedule.rachelding.data.local.QuickAppId.isVisibleFor(it, state.settings.baseUrl)
            }
            val hidden = sheetIds.filterNot {
                com.schedule.rachelding.data.local.QuickAppId.isVisibleFor(it, state.settings.baseUrl)
            }
            val nextVisible = com.schedule.rachelding.data.local.SheetToolsConfig.sanitize(
                if (id in visible) visible - id else visible + id,
            )
            val next = com.schedule.rachelding.data.local.SheetToolsConfig.sanitize(nextVisible + hidden)
            sheetToolStore.save(next)
            sheetIds = next
        },
        onDoneEditing = { sheetEditing = false },
    )

    // 检查更新：冷启动在后台静默查一次（12 小时内不重复），命中就弹窗
    LaunchedEffect(Unit) { viewModel.autoCheckUpdate() }
    // 常驻后台不销毁时 LaunchedEffect 不会重跑；回到前台再查一次（12h 节流在 VM 里）
    val lcOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lcOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.autoCheckUpdate()
        }
        lcOwner.lifecycle.addObserver(obs)
        onDispose { lcOwner.lifecycle.removeObserver(obs) }
    }
    state.updateAvailable?.let { info ->
        com.schedule.rachelding.ui.update.UpdateDialog(
            info = info,
            onDownload = {
                com.schedule.rachelding.ui.update.openUpdatePage(context, info)
                viewModel.dismissUpdatePrompt()
            },
            onLater = { viewModel.dismissUpdatePrompt() },
            onSkipVersion = { viewModel.skipUpdateVersion(info.version) },
        )
    }
}

/**
 * 液态玻璃底栏（AndroidLiquidGlass 官方 LiquidBottomTabs 交互）：
 * - 药丸可随手指在选项间无极拖动，松手回弹到最近档位，边缘经过时 lens 色散折射
 * - 手指按下时整体微微放大，药丸带阻尼压缩 + 速度挤压形变
 * - 高光跟随手指位置（AGSL 镜面反射）
 */


