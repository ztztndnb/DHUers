package com.dhuers.app.ui.friends

import androidx.compose.animation.AnimatedContent
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsEmptyState
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dhuers.app.data.FriendFetcher
import com.dhuers.app.data.FriendShare
import com.dhuers.app.data.local.Crypto
import com.dhuers.app.data.local.Friend
import com.dhuers.app.data.local.FriendsStore
import com.dhuers.app.data.local.QuickAppId
import com.dhuers.app.data.local.QuickAppsConfig
import com.dhuers.app.data.local.QuickAppsStore
import com.dhuers.app.data.local.SCHOOL_PRESETS
import com.dhuers.app.data.local.SchoolPreset
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.ui.common.SyncSystemBarIcons
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.schedule.ScheduleGrid
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * 好友页。
 *
 * 1 我的好友码：报给对方用，互相认人
 * 2 好友列表：昵称、学校、上次同步
 * 3 好友详情：课表（与课程页同一套 ScheduleGrid）+ 双方都空的时间段
 *
 * 动效按 Emil 口径：卡片错峰 30ms、按压缩放 0.985 / 120ms、
 * 弹窗 0.96 到 1 + 200ms ease-out；关掉减少动效后全部瞬时落位。
 */
@Composable
fun FriendsScreen(
    periodTimes: List<PeriodTime>,
    weekStart: LocalDate,
    today: LocalDate?,
    /** 当前教学周：好友课表也按它过滤，否则所有周次的课会叠在一起 */
    week: Int,
    /** 学期总周数，给周次切换用 */
    termWeeks: Int = 20,
    /** 我的整学期课程（导出的就是这一份，不按周过滤） */
    myAllCourses: List<CourseBlock> = emptyList(),
    myPeriods: List<PeriodTime> = emptyList(),
    myAccount: String = "",
    myBaseUrl: String = "",
    myName: String = "",
    /** 我的停课/调课规则与隐藏课程：共同空闲要按「真实这一周」算 */
    myAdjustments: List<com.dhuers.app.data.model.CourseAdjustment> = emptyList(),
    myHidden: Set<String> = emptySet(),
    /** 从首页「常用应用」的好友快捷入口进来时，直接落到这个好友的课表 */
    initialFriendId: String? = null,
    /** 星标改动后通知首页重读常用应用 */
    onQuickAppsChanged: () -> Unit = {},
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { FriendsStore(ctx) }
    val clipboard = LocalClipboardManager.current

    var friends by remember { mutableStateOf(store.list()) }
    val myCode = remember { store.myCode() }
    var detailId by remember { mutableStateOf(initialFriendId) }
    /**
     * 是不是从首页「常用应用」的好友格子直落进来的。
     *
     * 这条路径没经过好友列表，所以返回时不该退回列表再退一次，
     * 而是一路回到首页——用户没走过的那一步不该出现在返回栈里。
     */
    var directEntry by remember { mutableStateOf(false) }
    LaunchedEffect(initialFriendId) {
        if (!initialFriendId.isNullOrBlank()) {
            detailId = initialFriendId
            directEntry = true
        } else {
            directEntry = false
        }
    }
    // 哪些好友被放进了首页「常用应用」
    val quickApps = remember { QuickAppsStore(ctx) }
    var pinnedIds by remember { mutableStateOf(quickApps.load().ids.toSet()) }
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Friend?>(null) }
    var menuFor by remember { mutableStateOf<Friend?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var shareText by remember { mutableStateOf<String?>(null) }

    // 一旦退回列表（比如删了人），「直落」这层语义就结束了
    LaunchedEffect(detailId) {
        if (detailId == null) directEntry = false
    }

    val detail = friends.firstOrNull { it.id == detailId }

    // 覆盖层必须自己接管返回：否则侧滑/返回键会直接退出 App
    androidx.activity.compose.BackHandler(enabled = true) {
        if (detail != null && !directEntry) detailId = null else onBack()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            // ★ 必须自己消费点击。
            //   这一页是盖在主页之上的覆盖层，但空白区域原本没有任何 pointer 输入，
            //   Compose 会把触摸继续派发给**下层**的 MainScaffold —— 于是点空白处
            //   会命中学习通页顶部的「通知中心」入口，看起来像自己弹出来的。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .clickable {
                        if (detail != null && !directEntry) detailId = null else onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.ArrowBack, "返回",
                    tint = InkDark, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                if (detail != null) detail.nickname.ifBlank { detail.account } else "好友",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (detail == null) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { addMenu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CdsIcons.Add, "添加好友",
                        tint = BrandGreen, modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (detail != null) {
            FriendDetail(
                friend = detail,
                periodTimes = periodTimes,
                weekStart = weekStart,
                today = today,
                initWeek = week,
                termWeeks = termWeeks,
                myName = myName,
                myCourses = myAllCourses,
                myAdjustments = myAdjustments,
                myHidden = myHidden,
                onRefresh = { updated ->
                    store.upsert(updated)
                    friends = store.list()
                },
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CdsLayout.gutter),
            ) {
                Spacer(Modifier.height(CdsSpace.xs))
                MyCodeCard(
                    code = myCode,
                    onCopy = { clipboard.setText(AnnotatedString(myCode)) },
                )
                Spacer(Modifier.height(CdsSpace.lg))
                Text(
                    "好友列表",
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.SemiBold,
                    color = InkMid,
                )
                Spacer(Modifier.height(CdsSpace.sm))
                if (friends.isEmpty()) {
                    EmptyFriends { adding = true }
                } else {
                    friends.forEachIndexed { index, f ->
                        FriendRow(
                            friend = f,
                            index = index,
                            pinned = QuickAppId.friendEntry(f.id) in pinnedIds,
                            onClick = { detailId = f.id },
                            onLongClick = { menuFor = f },
                            onTogglePin = {
                                val key = QuickAppId.friendEntry(f.id)
                                val next = if (key in pinnedIds) {
                                    pinnedIds - key
                                } else {
                                    pinnedIds + key
                                }
                                val fixed = QuickAppsConfig.sanitize(next.toList())
                                quickApps.save(fixed)
                                pinnedIds = fixed.toSet()
                                onQuickAppsChanged()
                            },
                        )
                    }
                }
                Spacer(Modifier.height(90.dp))
            }
        }
    }

    if (addMenu) {
        AddMenuDialog(
            onAccount = { addMenu = false; adding = true },
            onImport = { addMenu = false; importing = true },
            onShare = {
                addMenu = false
                shareText = FriendShare.encode(
                    FriendShare.Payload(
                        code = myCode,
                        nickname = myName,
                        account = myAccount,
                        baseUrl = myBaseUrl,
                        student = com.dhuers.app.data.model.StudentInfo(name = myName),
                        courses = myAllCourses,
                        periodTimes = myPeriods,
                    ),
                )
            },
            onDismiss = { addMenu = false },
        )
    }

    shareText?.let { text ->
        ShareTextDialog(
            text = text,
            onDismiss = { shareText = null },
        )
    }

    if (importing) {
        ImportFriendDialog(
            onDismiss = { importing = false },
            onImported = { f ->
                store.upsert(f)
                friends = store.list()
                importing = false
                detailId = f.id
            },
        )
    }

    if (adding) {
        AddFriendDialog(
            onDismiss = { adding = false },
            onAdded = { f ->
                store.upsert(f)
                friends = store.list()
                adding = false
                detailId = f.id
            },
            scope = scope,
        )
    }

    menuFor?.let { target ->
        FriendMenuDialog(
            friend = target,
            onRename = {
                menuFor = null
                renaming = target
            },
            onDelete = {
                menuFor = null
                store.remove(target.id)
                friends = store.list()
                if (detailId == target.id) detailId = null
            },
            onDismiss = { menuFor = null },
        )
    }

    renaming?.let { target ->
        RenameDialog(
            current = target.nickname.ifBlank { target.account },
            onDismiss = { renaming = null },
            onConfirm = { name ->
                store.rename(target.id, name)
                friends = store.list()
                renaming = null
            },
        )
    }
}

private val Hairline = Color.Black.copy(alpha = 0.16f)

@Composable
private fun MyCodeCard(code: String, onCopy: () -> Unit) {
    val shape = RoundedCornerShape(CdsRadius.xxl)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, Hairline, shape)
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
    ) {
        Text("我的好友码", fontSize = CdsType.bodySm, color = InkGray)
        Spacer(Modifier.height(CdsSpace.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                code,
                fontSize = CdsType.numLg,
                fontWeight = FontWeight.Bold,
                color = BrandGreen,
                letterSpacing = 4.sp,
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Box(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .clickable { onCopy() }
                    .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.xs),
            ) {
                Icon(
                    CdsIcons.ContentCopy, "复制好友码",
                    tint = InkGray, modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "报给好友用来互相认人。课表还是要用对方的教务账号登录一次才能拿到。",
            fontSize = CdsType.caption,
            lineHeight = 16.sp,
            color = InkGray,
        )
    }
}

@Composable
private fun EmptyFriends(onAdd: () -> Unit) {
    val shape = RoundedCornerShape(CdsRadius.xxl)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, Hairline, shape)
            .padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CdsEmptyState(
            title = "还没有好友",
            subtitle = "加好友需要对方的教务账号，添加后可以看他的课表、找双方都空的时间",
            action = {
                TextButton(onClick = onAdd) { Text("添加好友", color = BrandGreen) }
            },
        )
    }
}

@Composable
private fun FriendRow(
    friend: Friend,
    index: Int,
    pinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(
            CdsReduceMotion.scale(CdsMotion.durSnap),
            easing = CdsMotion.EaseOut,
        ),
        label = "friendRow",
    )
    val appear = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (CdsReduceMotion.enabled) delay(index * 30L)
        appear.animateTo(1f, tween(CdsReduceMotion.scale(140), easing = CdsMotion.EaseOut))
    }

    val shape = RoundedCornerShape(CdsRadius.xxl)
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = appear.value
                translationY = (1f - appear.value) * 6.dp.toPx()
            }
            .padding(bottom = CdsSpace.sm)
            .clip(shape)
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, Hairline, shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                friend.nickname.ifBlank { friend.account },
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                buildString {
                    append(schoolNameOf(friend.baseUrl))
                    append(" · ")
                    append(friend.account)
                    if (friend.code.isNotBlank()) {
                        append(" · 码 ")
                        append(friend.code)
                    }
                },
                fontSize = CdsType.caption,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (friend.hasSchedule()) "${friend.courses.size} 门" else "未抓取",
            fontSize = CdsType.caption,
            color = if (friend.hasSchedule()) BrandGreen else InkGray,
        )
        Spacer(Modifier.width(CdsSpace.xs))
        // 星标：把这个人放进首页「常用应用」，再点一次移出
        Icon(
            imageVector = if (pinned) CdsIcons.Check else CdsIcons.StarBorder,
            contentDescription = if (pinned) "移出常用应用" else "加入常用应用",
            tint = if (pinned) BrandGreen else InkGray,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(CdsRadius.panel))
                .clickable { onTogglePin() }
                .padding(CdsSpace.xs),
        )
    }
}

@Composable
private fun FriendDetail(
    friend: Friend,
    periodTimes: List<PeriodTime>,
    weekStart: LocalDate,
    today: LocalDate?,
    initWeek: Int,
    termWeeks: Int,
    /** 我的信息：共同空闲要拿我的课表和她的比 */
    myName: String = "",
    myCourses: List<CourseBlock> = emptyList(),
    myAdjustments: List<com.dhuers.app.data.model.CourseAdjustment> = emptyList(),
    myHidden: Set<String> = emptySet(),
    onRefresh: (Friend) -> Unit,
) {
    val ctx = LocalContext.current
    var freeTimeOpen by remember(friend.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var week by remember(friend.id) { mutableIntStateOf(initWeek.coerceAtLeast(1)) }
    // 她的作息优先，没抓到就回落到我自己的
    val herPt = if (friend.periodTimes.isNotEmpty()) friend.periodTimes else periodTimes
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var okHint by remember { mutableStateOf(false) }
    LaunchedEffect(okHint) {
        if (okHint) {
            delay(1600)
            okHint = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.xs),
            horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "第 $week 周",
                fontSize = CdsType.body,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
            )
            Spacer(Modifier.weight(1f))
            WeekStepper(
                week = week,
                max = termWeeks.coerceAtLeast(1),
                onChange = { week = it },
                onOpenFreeTime = { freeTimeOpen = true },
            )
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .clickable(enabled = !busy) {
                        val pwd = runCatching { Crypto.decrypt(friend.passwordEnc) }.getOrNull()
                        if (pwd.isNullOrBlank()) {
                            error = "这是导入的课表，没有密码，抓不了新的。" +
                                "需要最新课表就让对方再分享一次。"
                            return@clickable
                        }
                        busy = true
                        error = null
                        scope.launch {
                            FriendFetcher.fetch(
                                ctx, friend.baseUrl, friend.account, pwd,
                                friend.code, friend.nickname,
                            ).onSuccess { fresh ->
                                busy = false
                                okHint = true
                                onRefresh(fresh.copy(id = friend.id))
                            }.onFailure {
                                busy = false
                                error = it.message
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = BrandGreen,
                    )
                } else {
                    Icon(
                        CdsIcons.Refresh, "刷新课表",
                        tint = BrandGreen,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (busy) {
            Column(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg, vertical = CdsSpace.xs)) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = BrandGreen,
                    trackColor = BrandGreen.copy(alpha = 0.12f),
                )
                Spacer(Modifier.height(CdsSpace.xs))
                Text("正在获取她的课表…", fontSize = CdsType.caption, color = InkGray)
            }
        }
        error?.let {
            Text(
                it,
                fontSize = CdsType.caption,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = CdsSpace.xs),
            )
        }
        if (okHint) {
            Text(
                "已更新",
                fontSize = CdsType.caption,
                color = BrandGreen,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = CdsSpace.xs),
            )
        }

        // 切周与课程页同一套：左右拖动 + AnimatedContent 水平滑动
        AnimatedContent(
            targetState = week,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                val move = tween<androidx.compose.ui.unit.IntOffset>(
                    300,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                )
                (slideInHorizontally(move) { it * dir } + fadeIn(tween(CdsMotion.durBase))) togetherWith
                    (slideOutHorizontally(move) { -it * dir } + fadeOut(tween(CdsMotion.durBase)))
            },
            label = "friendWeekSlide",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(termWeeks) {
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { acc = 0f },
                        onDragEnd = {
                            if (acc < -90f) {
                                week = (week + 1).coerceAtMost(termWeeks)
                            } else if (acc > 90f) {
                                week = (week - 1).coerceAtLeast(1)
                            }
                        },
                    ) { change, dragAmount ->
                        acc += dragAmount
                        change.consume()
                    }
                },
        ) { w ->
            // 每一帧按它自己的 w 取数据：否则滑动过程中旧页会用新一周的课重画
            val weekCourses = remember(friend.courses, w) {
                friend.courses.filter { it.coversWeek(w) }
            }
            val headerStart = remember(weekStart, w, initWeek) {
                weekStart.plusWeeks((w - initWeek).toLong())
            }
            // 共同空闲是浮层，和「这周有没有课」无关，
            // 所以放在 when 外面：她这周没课也照样能看共同空档
            if (freeTimeOpen) {
                FreeTimeDialog(
                    week = week,
                    meName = myName,
                    meCourses = myCourses,
                    friends = listOf(friend),
                    presetFriendIds = setOf(friend.id),
                    termWeeks = termWeeks,
                    myAdjustments = myAdjustments,
                    myHidden = myHidden,
                    onDismiss = { freeTimeOpen = false },
                )
            }
            when {
                !friend.hasSchedule() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("还没有课表，点右上角刷新", fontSize = CdsType.body, color = InkGray)
                }
                weekCourses.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("第 $w 周没有课", fontSize = CdsType.body, color = InkGray)
                }
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    ScheduleGrid(
                        weekCourses = weekCourses,
                        weekStart = headerStart,
                        today = today,
                        periodTimes = herPt,
                        // 红线只属于「本周」；翻到其它周不该出现
                        showNowLine = w == initWeek,
                        onCourseClick = {},
                    )
                    Spacer(Modifier.height(CdsSpace.xl))
                }
            }
        }

    }
}

@Composable
private fun WeekStepper(
    week: Int,
    max: Int,
    onChange: (Int) -> Unit,
    /** 点中间那颗进共同空闲；为 null 时中间仍显示周次 */
    onOpenFreeTime: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NavArrow(
            icon = CdsIcons.ChevronLeft,
            enabled = week > 1,
        ) { onChange(week - 1) }
        if (onOpenFreeTime != null) {
            // 左边标题已经写着「第 N 周」了，这里再写一遍就是重复。
            // 空出来的位置正好放「共同空闲」——它是看这张课表时最想问的问题：
            // 「她什么时候有空」。
            Text(
                "共同空闲",
                fontSize = CdsType.bodySm,
                fontWeight = FontWeight.Medium,
                color = BrandGreen,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(BrandGreen.copy(alpha = 0.10f))
                    .emilTap(onTap = onOpenFreeTime)
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            )
        } else {
            Text(
                "第 $week 周",
                fontSize = CdsType.bodySm,
                fontWeight = FontWeight.Medium,
                color = InkMid,
                modifier = Modifier.padding(horizontal = CdsSpace.hairline),
            )
        }
        NavArrow(
            icon = CdsIcons.ChevronRight,
            enabled = week < max,
        ) { onChange(week + 1) }
    }
}

@Composable
private fun NavArrow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(CdsRadius.lg))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) InkMid else InkGray.copy(alpha = 0.3f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SegChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) BrandGreen else CardWhite)
            .border(0.5.dp, if (selected) BrandGreen else Hairline, shape)
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            text,
            fontSize = CdsType.bodySm,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else InkMid,
        )
    }
}

private fun schoolNameOf(baseUrl: String): String =
    SCHOOL_PRESETS.firstOrNull {
        it.baseUrl.trimEnd('/').equals(baseUrl.trimEnd('/'), ignoreCase = true)
    }?.name ?: "未知学校"

@Composable
private fun AddFriendDialog(
    onDismiss: () -> Unit,
    onAdded: (Friend) -> Unit,
    scope: CoroutineScope,
) {
    var school by remember { mutableStateOf<SchoolPreset?>(SCHOOL_PRESETS.firstOrNull()) }
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl)
                .graphicsLayer {
                    val p = enter.value
                    alpha = p
                    val s = 0.96f + 0.04f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.lg),
        ) {
            Text("添加好友", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "用对方的教务账号登录一次，把他这学期的课表抓回来",
                fontSize = CdsType.caption,
                color = InkGray,
            )
            Spacer(Modifier.height(CdsSpace.md))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                SCHOOL_PRESETS.forEach { p ->
                    SegChip(p.short.ifBlank { p.name }, school == p) { school = p }
                }
            }
            Spacer(Modifier.height(CdsSpace.sm))

            FriendField(account, { account = it }, "学号")
            Spacer(Modifier.height(CdsSpace.sm))
            FriendField(password, { password = it }, "密码", password = true)
            Spacer(Modifier.height(CdsSpace.sm))
            FriendField(nickname, { nickname = it }, "昵称（可空，默认用学号）")
            Spacer(Modifier.height(CdsSpace.sm))
            FriendField(code, { code = it.uppercase() }, "对方好友码（可空）")

            error?.let {
                Spacer(Modifier.height(CdsSpace.sm))
                Text(it, fontSize = CdsType.caption, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(CdsSpace.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { if (!busy) onDismiss() }) {
                    Text("取消", color = InkMid)
                }
                TextButton(
                    enabled = !busy && account.isNotBlank() && password.isNotBlank(),
                    onClick = {
                        val s = school ?: return@TextButton
                        busy = true
                        error = null
                        scope.launch {
                            FriendFetcher.fetch(
                                ctx, s.baseUrl, account.trim(), password, code, nickname,
                            )
                                .onSuccess {
                                    busy = false
                                    onAdded(it)
                                }.onFailure {
                                    busy = false
                                    error = it.message
                                }
                        }
                    },
                ) {
                    Text(
                        if (busy) "正在登录…" else "添加",
                        color = if (busy) InkGray else BrandGreen,
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = CdsType.caption, color = InkMid) },
        singleLine = true,
        shape = RoundedCornerShape(com.dhuers.app.ui.theme.cds.CdsRadius.xl),
        visualTransformation = if (password) PasswordVisualTransformation()
        else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 「＋」点的菜单：三条入口。 */
@Composable
private fun AddMenuDialog(
    onAccount: () -> Unit,
    onImport: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
                .graphicsLayer {
                    val p = enter.value
                    alpha = p
                    val s = 0.96f + 0.04f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(vertical = CdsSpace.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MenuAction("用对方教务账号添加", BrandGreen, onAccount)
            MenuAction("导入好友分享的课表", BrandGreen, onImport)
            MenuAction("分享我的课表", BrandGreen, onShare)
            MenuAction("取消", InkGray, onDismiss)
        }
    }
}

/** 分享：把导出的文本摊出来，附一键复制。 */
@Composable
private fun ShareTextDialog(text: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl)
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.lg),
        ) {
            Text("分享我的课表", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "把下面这段发给好友，他粘贴到「导入好友分享的课表」就能看到你的课表。\n" +
                    "里面不含账号密码，也不含登录态。",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
            )
            Spacer(Modifier.height(CdsSpace.sm))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(appBackground())
                    .padding(CdsSpace.sm),
            ) {
                Text(
                    text,
                    fontSize = CdsType.caption,
                    lineHeight = 14.sp,
                    color = InkMid,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
            Spacer(Modifier.height(CdsSpace.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(text))
                }) { Text("复制", color = BrandGreen) }
                TextButton(onClick = onDismiss) { Text("关闭", color = InkMid) }
            }
        }
    }
}

/** 导入：粘贴好友发来的文本。 */
@Composable
private fun ImportFriendDialog(
    onDismiss: () -> Unit,
    onImported: (Friend) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl)
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.lg),
        ) {
            Text("导入好友的课表", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "粘贴好友发来的那段文本（以 SCHEDR1: 开头）",
                fontSize = CdsType.caption,
                color = InkGray,
            )
            Spacer(Modifier.height(CdsSpace.sm))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                placeholder = { Text("SCHEDR1:…", fontSize = CdsType.caption, color = InkGray) },
                shape = RoundedCornerShape(CdsRadius.xl),
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(CdsSpace.xs))
            TextButton(onClick = {
                val clip = runCatching {
                    clipboard.getText()?.text.orEmpty()
                }.getOrDefault("")
                if (clip.isNotBlank()) text = clip
            }) { Text("从剪贴板粘贴", fontSize = CdsType.bodySm, color = BrandGreen) }

            error?.let {
                Spacer(Modifier.height(CdsSpace.xs))
                Text(it, fontSize = CdsType.caption, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(CdsSpace.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = InkMid) }
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        val payload = FriendShare.decode(text)
                        if (payload == null) {
                            error = "这段文本读不出来，确认没有漏字符"
                        } else if (payload.courses.isEmpty()) {
                            error = "里面没有课程"
                        } else {
                            onImported(FriendShare.toFriend(payload))
                        }
                    },
                ) { Text("导入", color = BrandGreen) }
            }
        }
    }
}

/** 长按好友弹的二级菜单：改昵称 / 删除。 */
@Composable
private fun FriendMenuDialog(
    friend: Friend,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
                .graphicsLayer {
                    val p = enter.value
                    alpha = p
                    val s = 0.96f + 0.04f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(vertical = CdsSpace.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                friend.nickname.ifBlank { friend.account },
                fontSize = CdsType.bodySm,
                color = InkGray,
                modifier = Modifier.padding(vertical = CdsSpace.sm),
            )
            MenuAction("改昵称", BrandGreen, onRename)
            MenuAction("删除好友", CdsPalette.sharedFriendMenuDialToneRed, onDelete)
        }
    }
}

@Composable
private fun MenuAction(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = CdsSpace.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = CdsType.body, color = color)
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xxl)
                .graphicsLayer {
                    val p = enter.value
                    alpha = p
                    val s = 0.96f + 0.04f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.lg),
        ) {
            Text("改昵称", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.sm))
            FriendField(name, { name = it }, "昵称")
            Spacer(Modifier.height(CdsSpace.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = InkMid) }
                TextButton(onClick = { onConfirm(name.trim()) }) {
                    Text("保存", color = BrandGreen)
                }
            }
        }
    }
}
