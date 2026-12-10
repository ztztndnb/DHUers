package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dhuers.app.data.ScorePollLog
import com.dhuers.app.data.ScorePollStatus
import com.dhuers.app.data.ServerInfoCache
import com.dhuers.app.data.UrpRepository
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 成绩轮询设置页（整页，不再是弹窗）。
 *
 * 原来是一个 Dialog，内容一多就变成一条细长的滚动条，
 * 屏幕上看不到几行还要来回滚。现在改成整页，和「我的」里的
 * 子页面同一套交互：顶部有返回、内容占满全屏。
 *
 * 两个分类：
 *   ① 设置与日志（默认）—— 总开关状态、轮询时段、最近登录、运行统计、日志
 *   ② 服务器          —— 教务延迟分段、OCR 服务、服务端性能、配置清单
 *
 * 设置在前是因为用户点进来通常是想改设置；
 * 服务器信息是排查用的，放在第二位。
 */
@Composable
internal fun ScorePollPage(
    context: android.content.Context,
    urp: UrpRepository?,
    settings: AppSettings,
    heartbeatOn: Boolean,
    onToggleHeartbeat: (Boolean) -> Unit,
    onStartTimeChange: (String) -> Unit,
    onEndTimeChange: (String) -> Unit,
    haptic: () -> Unit,
    onBack: () -> Unit,
) {
    var status by remember { mutableStateOf(ScorePollStatus.load(context)) }
    var logText by remember { mutableStateOf("") }
    var probing by remember { mutableStateOf(true) }
    var probe by remember { mutableStateOf<UrpRepository.ServerProbe?>(null) }
    var serverCfg by remember { mutableStateOf<UrpRepository.ServerConfig?>(null) }
    var ocrStatus by remember { mutableStateOf<UrpRepository.OcrStatus?>(null) }
    var tab by remember { mutableStateOf(0) }
    var editingStart by remember { mutableStateOf(false) }
    var editingEnd by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    /** Python 侧失败原因的诊断信息，直接显示在页面顶部 */
    var diagMsg by remember { mutableStateOf("") }
    /** 当前显示的服务器数据是否来自缓存（界面据此标注「缓存」/「实时」） */
    var fromCache by remember { mutableStateOf(false) }
    /** 缓存快照的保存时间，用于显示「更新于 xx:xx」 */
    var cacheAt by remember { mutableStateOf(0L) }

    val infoCache = remember { ServerInfoCache(context) }

    // ── 开屏先读缓存：让页面立刻有内容，不出现「先空一片、几秒后突然全出来」
    LaunchedEffect(Unit) {
        val snap = infoCache.load()
        if (snap.hasAny) {
            probe = snap.toProbe()
            serverCfg = snap.toConfig()
            ocrStatus = snap.toOcr()
            cacheAt = snap.savedAt
            fromCache = true
            probing = true   // 仍在后台刷新，但已有内容可看
        }
    }

    // 进入动效：从右侧滑入 + 淡入，退出反向。
    // Dialog 内容自己控制动画，比靠 Activity 转场更容易做到和 App 其余部分一致的手感。
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    // 本地日志瞬时读取（不联网，秒开）
    LaunchedEffect(tick) {
        status = ScorePollStatus.load(context)
        logText = ScorePollLog(context).read()
    }

    // ★ 探测必须跑在**不随 Composable 销毁而取消**的作用域里。
    //
    //   用 LaunchedEffect(tick) 的话，它跟着 Composable 的生命周期走。
    //   这个页面是全屏 Dialog，切 tab、状态变化都会触发重组，
    //   Dialog 一重建 LaunchedEffect 就被取消，正在跑的 Python 调用
    //   直接被中断，报
    //     "ir0: The coroutine scope left the composition"
    //
    //   结果就是：第一个请求（教务探测）跑完了有数据，
    //   第二、三个（读配置 / OCR 状态）全被砍在半路。
    //
    //   改成 remember 出来的独立作用域：只有页面真正退出（onBack）
    //   才 cancel，重组不影响它在跑的请求。
    val probeScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    DisposableEffect(Unit) {
        onDispose { probeScope.cancel() }
    }

    LaunchedEffect(tick) {
        if (urp == null) {
            probing = false
            diagMsg = "URP 仓库未初始化（urp == null）"
            return@LaunchedEffect
        }
        probing = true
        diagMsg = ""

        // ★ 三个请求并行跑，且整体放在不随重组取消的作用域里。
        //
        //   串行时最坏要等 30 秒以上（教务 15s + 配置 12s + OCR 24s），
        //   界面表现就是「一直刷新不出来」。
        //   三个请求互不依赖，并行后总耗时 ≈ 最慢那个。
        probeScope.launch {
            coroutineScope {
                val pJob = async {
                    runCatching { urp.probeServerDetail() }
                        .onFailure { diagMsg += "探测失败：${it.shortMsg()}\n" }
                        .getOrNull()
                }
                val cfgJob = async {
                    runCatching { urp.serverConfig() }
                        .onFailure { diagMsg += "读配置失败：${it.shortMsg()}\n" }
                        .getOrNull()
                }
                val ocrJob = async {
                    runCatching { urp.ocrStatus() }
                        .onFailure { diagMsg += "OCR 状态失败：${it.shortMsg()}\n" }
                        .getOrNull()
                }

                val p = pJob.await()
                val cfg = cfgJob.await()
                val ocr = ocrJob.await()

                withContext(Dispatchers.Main) {
                    probe = p
                    serverCfg = cfg
                    ocrStatus = ocr
                }

                val alive = runCatching { urp.sessionState(probe = true).alive }
                    .getOrDefault(false)
                withContext(Dispatchers.Main) {
                    probing = false
                    fromCache = false
                    status = status.copy(
                        serverReachable = p?.ok == true,
                        serverMs = p?.totalMs ?: -1L,
                        sessionAlive = alive,
                    )
                }

                // 刷新成功就落盘，供下次开屏秒显
                runCatching {
                    infoCache.save(
                        ServerInfoCache.Snapshot(
                            probeOk = p?.ok == true,
                            totalMs = p?.totalMs ?: -1L,
                            dnsMs = p?.dnsMs ?: -1L,
                            tcpMs = p?.tcpMs ?: -1L,
                            tlsMs = p?.tlsMs ?: -1L,
                            ttfbMs = p?.ttfbMs ?: -1L,
                            status = p?.status ?: 0,
                            bytes = p?.bytes ?: 0L,
                            server = p?.server.orEmpty(),
                            contentType = p?.contentType.orEmpty(),
                            hops = p?.hops ?: 0,
                            probeBase = p?.base.orEmpty(),
                            probeError = p?.error.orEmpty(),

                            urpBase = cfg?.urpBase.orEmpty(),
                            urpCaptcha = cfg?.urpCaptcha.orEmpty(),
                            urpLogin = cfg?.urpLogin.orEmpty(),
                            urpScore = cfg?.urpScore.orEmpty(),
                            urpSchedule = cfg?.urpSchedule.orEmpty(),
                            ocrBase = cfg?.ocrBase.orEmpty(),
                            ocrTokenMasked = cfg?.ocrTokenMasked.orEmpty(),
                            ocrEnabled = cfg?.ocrEnabled == true,
                            ocrAvailable = cfg?.ocrAvailable == true,
                            ocrTimeout = cfg?.ocrTimeout ?: 0,
                            ocrMinConf = cfg?.ocrMinConf ?: 0.0,
                            ocrLastError = cfg?.ocrLastError.orEmpty(),
                            pythonVersion = cfg?.pythonVersion.orEmpty(),
                            cookieDir = cfg?.cookieDir.orEmpty(),
                            hasCookies = cfg?.hasCookies == true,
                            ttlMinutes = cfg?.ttlMinutes ?: 60,
                            timezone = cfg?.timezone.orEmpty(),
                            utcOffset = cfg?.utcOffset.orEmpty(),
                            nowLocal = cfg?.nowLocal.orEmpty(),
                            nowUtc = cfg?.nowUtc.orEmpty(),
                            configError = cfg?.error.orEmpty(),

                            ocrReachable = ocr?.reachable == true,
                            ocrHealthOk = ocr?.healthOk == true,
                            ocrPool = ocr?.pool.orEmpty(),
                            ocrSessions = ocr?.sessions ?: -1,
                            ocrSamples = ocr?.samples ?: -1,
                            ocrHealthMs = ocr?.healthMs ?: -1L,
                            ok4 = ocr?.ok4 ?: -1,
                            ok4Rate = ocr?.ok4Rate ?: -1.0,
                            totalSamples = ocr?.totalSamples ?: -1,
                            autoAccuracy = ocr?.autoAccuracy ?: -1.0,
                            autoLabeled = ocr?.autoLabeled ?: -1,
                            manualAccuracy = ocr?.manualAccuracy ?: -1.0,
                            manualLabeled = ocr?.manualLabeled ?: -1,
                            samplesToday = ocr?.samplesToday ?: -1,
                            cpuPercent = ocr?.cpuPercent,
                            cpuLimitPercent = ocr?.cpuLimitPercent,
                            memUsedMb = ocr?.memUsedMb,
                            memLimitMb = ocr?.memLimitMb,
                            diskUsedMb = ocr?.diskUsedMb,
                            diskLimitMb = ocr?.diskLimitMb,
                            netDownMb = ocr?.netDownMb,
                            netUpMb = ocr?.netUpMb,
                            uptimeSeconds = ocr?.uptimeSeconds,
                            perfAvailable = ocr?.perfAvailable == true,
                            perfErr = ocr?.perfErr.orEmpty(),
                            ocrServerTime = ocr?.serverTime.orEmpty(),
                            ocrVersion = ocr?.version.orEmpty(),
                        )
                    )
                    withContext(Dispatchers.Main) { cacheAt = System.currentTimeMillis() }
                }
            }
        }
    }

    if (editingStart) {
        TimePickerSheet(
            title = "轮询开始时间",
            initial = settings.pollWindowStart,
            allowMidnightEnd = false,
            onDismiss = { editingStart = false },
            onConfirm = {
                onStartTimeChange(it)
                editingStart = false
                tick++
            },
        )
    }
    if (editingEnd) {
        TimePickerSheet(
            title = "轮询结束时间",
            initial = settings.pollWindowEnd,
            allowMidnightEnd = true,
            onDismiss = { editingEnd = false },
            onConfirm = {
                onEndTimeChange(it)
                editingEnd = false
                tick++
            },
        )
    }

    // 全屏 Dialog + 自定义进出场动画。
    //
    // 为什么不用「在 ScoreSection 里画一整页」：
    //   ScoreSection 被塞在 verticalScroll 的 Column 里，
    //   fillMaxSize 在里面拿不到父高度，会直接塌成 0 —— 表现就是整页空白。
    //   用 Dialog 能拿到真正的窗口尺寸，也不会被外层滚动容器影响。
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SyncSystemBarIcons()
        // ── 转场：从齿轮「长出来」，不是从屏幕右边推进来
        //
        // 原来是 translationX 14% + 淡入 240/180ms。
        // 问题是它读起来像「又一个设置页滑进来了」——
        // 整页横穿屏幕，跟点的那颗齿轮没有任何关系。
        //
        // 现在按 skill 册16 的位移轴重做：
        //   · 主词：共享元素转场 shared element（册16，参数 450–600ms，缓动 (.22,1,.36,1)）
        //     做法不是真的搬运节点，而是让新页面从齿轮所在的**右下方向**展开，
        //     缩放中心一起移动 —— 观感上等于从那颗齿轮长出来。
        //   · 副词：弹窗 modal（册16，180–260ms，scale .96→1）压在首段，
        //     保证第一帧就有实体，不是从 0 缩放到 1（那会有一瞬间看不见东西）。
        //   · 停稳：spring 收尾（册11，0.4–0.9s，过冲 ≤8%）。
        //
        // 册16 技术口径还有一条必须守：播完清 transform ——
        // 所以终态 scale=1.0、offset=0、alpha=1，全部归位，不留残余。
        val transition = updateTransition(visible, label = "score-poll-page")

        // 展开进度：0 = 收起（贴着齿轮的小块），1 = 满屏
        val expand by transition.animateFloat(
            transitionSpec = {
                if (visible) {
                    // 进入 520ms 落在册16 共享元素 450–600 区间中部；
                    // 缓动 (.22,1,.36,1)：起步快、尾部缓，和齿轮按下的反馈同族
                    tween(
                        durationMillis = 520,
                        easing = androidx.compose.animation.core.CubicBezierEasing(
                            0.22f, 1f, 0.36f, 1f,
                        ),
                    )
                } else {
                    // 退出 340ms 落在册16 抽屉 320–420 区间，
                    // 用 (.4,0,.2,1)：起步慢一点，避免「啪一下没了」
                    tween(
                        durationMillis = 340,
                        easing = androidx.compose.animation.core.CubicBezierEasing(
                            0.4f, 0f, 0.2f, 1f,
                        ),
                    )
                }
            },
            label = "page-expand",
        ) { v -> if (v) 1f else 0f }

        // 内容淡入：比容器晚一拍起步，避免「白板先出现、文字后涌上」
        val contentAlpha by transition.animateFloat(
            transitionSpec = {
                if (visible) {
                    tween(
                        durationMillis = 320,
                        // 延迟 120ms：容器先成形，内容再显影（编排·错峰，册10 60–140ms）
                        delayMillis = 120,
                    )
                } else {
                    tween(durationMillis = 160)
                }
            },
            label = "page-content-alpha",
        ) { v -> if (v) 1f else 0f }

        // 首帧实体感：scale 从 .96 起（册16 弹窗口径），不是从 0
        val startScale = 0.96f
        val scale = startScale + (1f - startScale) * expand

        // 缩放中心：齿轮在成绩卡片的右下偏中位置，用 0.62 / 0.42 让
        // 页面「朝那颗齿轮的方向」收放，而不是默认的中心缩放
        val pivotX = 0.62f
        val pivotY = 0.42f

        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // 以齿轮为原点的缩放：pivot 用 0–1 比例，不写死像素，
                    // 换屏幕尺寸也不会跑位。
                    transformOrigin = TransformOrigin(pivotX, pivotY)
                    scaleX = scale
                    scaleY = scale
                    // 版面透明度不动，靠内容层单独淡入（见下方 contentAlpha），
                    // 这样收起时背景色还在，不会露出下面的成绩卡片
                    this.alpha = 1f
                }
                // 圆角随展开收拢：收起时像一张 22dp 的卡片，展开到满屏归 0。
                // 落幕必须精确归 0（skill 册16：FLIP 播完必须清 transform，残差 0px）
                // —— 用 clip + shape 而不是在 graphicsLayer 里塞半径，
                //    半径随 expand 线性收，终态 0 = 无残余圆角。
                .clip(RoundedCornerShape((1f - expand) * 22f))
                .background(appBackground())
                .statusBarsPadding(),
        ) {
        // 内容整体淡入，比容器晚 120ms 起步（编排·错峰 册10 60–140ms）
        // 包一层 Column 而不是逐个子项加 alpha：一次写好，后面加内容不用改。
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = contentAlpha },
        ) {
        // ── 顶部栏：返回 + 标题
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = CdsSpace.sm, end = CdsSpace.lg, top = CdsSpace.xs, bottom = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable {
                        haptic()
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.AutoMirroredArrowBack,
                    contentDescription = "返回",
                    tint = InkDark,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Column(Modifier.weight(1f)) {
                Text(
                    "成绩轮询",
                    fontSize = CdsType.display,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                )
                Text(
                    when {
                        !heartbeatOn -> "已关闭"
                        settings.shouldPollNow() -> "运行中 · 每小时检查一次"
                        else -> "当前时段不轮询"
                    },
                    fontSize = CdsType.caption,
                    color = InkMid,
                )
            }
        }

        // ── 分类标签
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.lg)
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(InkDark.copy(alpha = 0.04f))
                .padding(CdsSpace.hairline),
        ) {
            TabChip("设置与日志", tab == 0, Modifier.weight(1f)) {
                if (tab != 0) haptic()
                tab = 0
            }
            TabChip("服务器", tab == 1, Modifier.weight(1f)) {
                if (tab != 1) haptic()
                tab = 1
            }
        }

        Spacer(Modifier.height(CdsSpace.md))

        // ── 内容区（整页滚动）
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CdsSpace.lg),
        ) {
            if (tab == 0) {
                SettingsAndLogTab(
                    context = context,
                    settings = settings,
                    heartbeatOn = heartbeatOn,
                    status = status,
                    logText = logText,
                    probing = probing,
                    onToggleHeartbeat = onToggleHeartbeat,
                    onEditStart = { editingStart = true },
                    onEditEnd = { editingEnd = true },
                    onRefresh = { tick++ },
                    onClearLog = {
                        ScorePollLog(context).clear()
                        tick++
                    },
                )
            } else {
                ServerInfoPage(
                    probing = probing,
                    probe = probe,
                    config = serverCfg,
                    ocr = ocrStatus,
                    diag = diagMsg,
                    fromCache = fromCache,
                    cacheAt = cacheAt,
                    onRefresh = { tick++ },
                )
            }
            Spacer(Modifier.height(40.dp))
        }
        }
        }
    }
}

/** 顶部 tab 胶囊。 */
@Composable
private fun TabChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(if (selected) CardWhite else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = CdsSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = CdsType.body,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) InkDark else InkGray,
        )
    }
}

// ── 设置与日志 tab ──────────────────────────────────────────────────────

@Composable
private fun SettingsAndLogTab(
    context: android.content.Context,
    settings: AppSettings,
    heartbeatOn: Boolean,
    status: ScorePollStatus,
    logText: String,
    probing: Boolean,
    onToggleHeartbeat: (Boolean) -> Unit,
    onEditStart: () -> Unit,
    onEditEnd: () -> Unit,
    onRefresh: () -> Unit,
    onClearLog: () -> Unit,
) {
    // ① 总开关
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(CdsRadius.panel))
                .background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                CdsIcons.Settings, null,
                tint = BrandGreen,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(CdsSpace.md))
        Column(Modifier.weight(1f)) {
            Text(
                "开启成绩轮询",
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                if (heartbeatOn) "每小时检查一次，有新课发布就通知"
                else "关闭后不会自动检查成绩",
                fontSize = CdsType.caption,
                lineHeight = 14.sp,
                color = InkGray,
            )
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Switch(
            checked = heartbeatOn,
            onCheckedChange = onToggleHeartbeat,
            modifier = Modifier.size(width = 44.dp, height = 26.dp),
        )
    }

    Spacer(Modifier.height(CdsSpace.sm))

    // ② 轮询时段
    PollWindowSection(
        settings = settings,
        onEditStart = onEditStart,
        onEditEnd = onEditEnd,
    )

    Spacer(Modifier.height(CdsSpace.sm))

    // ③ 最近登录 + 统计
    StatsSection(status)

    Spacer(Modifier.height(CdsSpace.lg))

    // ④ 日志
    LogSection(
        logText = logText,
        onRefresh = onRefresh,
        onClear = onClearLog,
    )
}

/**
 * 轮询时段设置。
 *
 * 没有「启用时段」的开关：时段本身就是条件，
 * 在时段内轮询、在时段外不轮询。总开关控制开不开。
 */
@Composable
private fun PollWindowSection(
    settings: AppSettings,
    onEditStart: () -> Unit,
    onEditEnd: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
            .padding(CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                CdsIcons.Schedule, null,
                tint = BrandGreen,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    "轮询时段",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = InkDark,
                )
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(
                    "只在这个时段内检查成绩",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
            }
            val inWindow = settings.shouldPollAt(
                java.time.LocalTime.now().let { it.hour * 60 + it.minute }
            )
            Badge(
                text = if (inWindow) "时段内" else "时段外",
                color = if (inWindow) CdsPalette.studyPollWindowSectFgGreen else CdsPalette.studyPollWindowSectFgAmber,
            )
        }

        Spacer(Modifier.height(CdsSpace.md))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            TimeField(
                modifier = Modifier.weight(1f),
                label = "开始",
                value = settings.pollWindowStart,
                onClick = onEditStart,
            )
            TimeField(
                modifier = Modifier.weight(1f),
                label = "结束",
                value = settings.pollWindowEnd,
                onClick = onEditEnd,
            )
        }

        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            buildString {
                append(settings.pollWindowText())
                append(" 内每 60 分钟检查一次")
                val now = java.time.LocalTime.now()
                append(" · 现在 %02d:%02d".format(now.hour, now.minute))
                if (!settings.urpHeartbeatServiceEnabled) append("（总开关未开启）")
            },
            fontSize = CdsType.caption,
            lineHeight = 15.sp,
            color = InkGray,
        )
    }
}

/** 时间显示块。 */
@Composable
private fun TimeField(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(InkDark.copy(alpha = 0.04f))
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
    ) {
        Text(label, fontSize = CdsType.caption, color = InkGray)
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(
            value,
            fontSize = CdsType.titleLg,
            fontWeight = FontWeight.SemiBold,
            color = BrandGreen,
        )
    }
}

/** 最近登录 + 运行统计。 */
@Composable
private fun StatsSection(status: ScorePollStatus) {
    Column {
        InfoCard(
            icon = CdsIcons.Key,
            title = "最近登录",
            value = if (status.lastLoginAt > 0L) {
                buildString {
                    append(formatTime(status.lastLoginAt))
                    append(" · ")
                    append(
                        when (status.lastLoginMode) {
                            "auto" -> "自动识别"
                            "manual" -> "手动输入"
                            "reuse" -> "复用会话"
                            else -> "未知"
                        }
                    )
                    if (status.lastLoginMs > 0) append(" · ${status.lastLoginMs}ms")
                    if (status.lastLoginAttempts > 1) append(" · 试码 ${status.lastLoginAttempts} 次")
                }
            } else "还没有登录记录",
            accent = status.lastLoginAt > 0L,
        )

        Spacer(Modifier.height(CdsSpace.sm))

        InfoCard(
            icon = CdsIcons.History,
            title = "运行统计",
            value = buildString {
                append("成功 ${status.successCount} 次")
                if (status.loginCount > 0) append(" · 登录 ${status.loginCount} 次")
                if (status.notifyCount > 0) append(" · 通知 ${status.notifyCount} 条")
                if (status.lastRunAt > 0L) append("\n上次运行 ${formatTime(status.lastRunAt)}")
            },
            accent = false,
            multiline = true,
        )

        if (status.lastResult.isNotBlank() && status.lastMessage.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.sm))
            InfoCard(
                icon = if (status.lastResult == "ok") CdsIcons.Schedule
                       else CdsIcons.CloudOff,
                title = "上次结果",
                value = status.lastMessage,
                accent = status.lastResult != "ok",
            )
        }
    }
}

/** 运行日志。 */
@Composable
private fun LogSection(logText: String, onRefresh: () -> Unit, onClear: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "运行日志",
                fontSize = CdsType.body,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                java.time.LocalTime.now().let { "%02d:%02d".format(it.hour, it.minute) },
                fontSize = CdsType.caption,
                color = InkGray,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "刷新",
                fontSize = CdsType.bodySm,
                color = BrandGreen,
                modifier = Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .clickable { onRefresh() }
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            )
            if (logText.isNotBlank()) {
                Text(
                    "清空",
                    fontSize = CdsType.bodySm,
                    color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .clickable { onClear() }
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))

        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp)
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        ) {
            if (logText.isBlank()) {
                Text(
                    "暂无日志。\n开启开关后每小时写一条，能在这里看到每次登录和读取的结果。",
                    fontSize = CdsType.caption,
                    lineHeight = 17.sp,
                    color = InkGray,
                )
            } else {
                Text(
                    logText,
                    fontSize = CdsType.caption,
                    lineHeight = 16.sp,
                    color = InkMid,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

/** 带图标的信息卡。 */
@Composable
private fun InfoCard(
    icon: ImageVector,
    title: String,
    value: String,
    accent: Boolean,
    multiline: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically,
    ) {
        Icon(
            icon, null,
            tint = if (accent) BrandGreen else InkGray,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(CdsSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = CdsType.caption, color = InkGray)
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                value,
                fontSize = CdsType.bodySm,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                color = InkDark,
            )
        }
    }
}

/** 小圆角徽章。 */
@Composable
private fun Badge(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.md))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
    ) {
        Text(text, fontSize = CdsType.caption, color = color, fontWeight = FontWeight.Medium)
    }
}

/**
 * 时间选择弹窗。
 *
 * 页面是整页，但时间选择仍然用弹窗——它是个模态的小交互，
 * 铺成整页反而要来回跳。
 */
@Composable
private fun TimePickerSheet(
    title: String,
    initial: String,
    allowMidnightEnd: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val initH = initial.substringBefore(":").toIntOrNull() ?: 6
    val initM = initial.substringAfter(":", "0").toIntOrNull() ?: 0
    var hour by remember { mutableStateOf(initH.coerceIn(0, 24)) }
    var minute by remember { mutableStateOf(initM.coerceIn(0, 59)) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(decorFitsSystemWindows = false),
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp)
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp),
        ) {
            Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                if (allowMidnightEnd) "选 24:00 表示到当天结束" else "轮询从这一刻开始",
                fontSize = CdsType.caption,
                color = InkGray,
            )

            Spacer(Modifier.height(CdsSpace.lg))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("时", fontSize = CdsType.caption, color = InkGray)
                    Spacer(Modifier.height(CdsSpace.xs))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(InkDark.copy(alpha = 0.04f))
                            .verticalScroll(rememberScrollState()),
                    ) {
                        val maxH = if (allowMidnightEnd) 24 else 23
                        (0..maxH).forEach { h ->
                            PickerCell("%02d".format(h), h == hour) { hour = h }
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("分", fontSize = CdsType.caption, color = InkGray)
                    Spacer(Modifier.height(CdsSpace.xs))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(InkDark.copy(alpha = 0.04f))
                            .verticalScroll(rememberScrollState()),
                    ) {
                        (0..11).forEach { i ->
                            val m = i * 5
                            PickerCell("%02d".format(m), m == minute) { minute = m }
                        }
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.lg))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "取消",
                    fontSize = CdsType.body,
                    color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { onDismiss() }
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(BrandGreen)
                        .clickable {
                            val h = hour.coerceIn(0, 24)
                            val m = if (h == 24) 0 else minute
                            onConfirm("%02d:%02d".format(h, m))
                        }
                        .padding(horizontal = CdsSpace.xl, vertical = CdsSpace.sm),
                ) {
                    Text("确定", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun PickerCell(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.lg))
            .background(if (selected) BrandGreenSoft else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = CdsSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = CdsType.title,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) BrandGreen else InkMid,
        )
    }
}

private fun formatTime(ts: Long): String = runCatching {
    java.time.Instant.ofEpochMilli(ts)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}.getOrDefault("—")

/**
 * 把异常压成一行可读文字。
 *
 * Python 侧的异常经常层层包裹（Chaquopy 会把 Java 异常再包一层），
 * 直接打印 e.message 可能是一大段类名前缀。这里取「类名 + 首行消息」，
 * 截断到 160 字，够定位问题又不至于把界面撑爆。
 */
private fun Throwable.shortMsg(): String {
    val type = this.javaClass.simpleName
    val msg = (message ?: "").lineSequence().firstOrNull()?.trim().orEmpty()
    return if (msg.isBlank()) type else "$type: ${msg.take(160)}"
}
