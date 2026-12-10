package com.schedule.rachelding.ui.study

import androidx.compose.foundation.background
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsPalette
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.ScoreCache
import com.schedule.rachelding.data.ScorePollLog
import com.schedule.rachelding.data.ScorePollStatus
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.data.local.StudyNoteStore
import com.schedule.rachelding.data.local.StudySection
import com.schedule.rachelding.ui.theme.IsDark
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.Hairline
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import kotlinx.coroutines.launch

/**
 * 教务数据抓取的公共状态机。
 *
 * 抽出来是因为成绩区和考试区的失败路径完全一样：会话过期 → 弹验证码 → 登录 → 重抓。
 * 以前两边各写一份，needsLogin 时都只是原地重试，导致「点一下闪一下什么都没发生」。
 * 现在统一走 [load]：先探会话，不通就直接弹验证码框，登录成功再抓。
 */
internal class UrpLoader(
    val urp: UrpRepository?,
    private val scope: kotlinx.coroutines.CoroutineScope,
    /** 用来写轮询日志，可为 null（比如预览环境） */
    val appContext: android.content.Context? = null,
) {
    var loading by mutableStateOf(false)
    var captchaImage by mutableStateOf<ByteArray?>(null)
    var captchaVisible by mutableStateOf(false)
    var loginBusy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf("")
    /** 是否已经成功抓过至少一次（决定空态显示「读取」还是「暂无」） */
    var loadedOnce by mutableStateOf(false)

    /** 真正的抓取动作，由调用方提供（fetchScores / fetchExams） */

    /**
     * 开始一次读取：会话不可用就先登录，可用就直接抓。
     *
     * 这里有个必须守住的不变式：**弹验证码期间 loading 必须为 false**。
     * 曾经写成 beginLogin() 之后又被外层重新置 true，结果「读取成绩」按钮闪一下、
     * 弹窗被整页 loading 覆盖掉，用户看到的就是「点了什么都不发生」。
     */
    fun start(
        fetch: suspend () -> UrpRepository.Result<*>,
        onItems: (List<*>) -> Unit,
    ) {
        if (urp == null) {
            error = "数据模块未初始化"
            return
        }
        if (loading || loginBusy || captchaVisible) return
        loading = true
        error = null
        scope.launch {
            try {
                val state = runCatching { urp.sessionState() }.getOrNull()
                if (state?.alive == true) {
                    doFetch(fetch, onItems)
                } else {
                    // 会话不可用：关掉 loading 再弹登录框，不要让转圈盖住弹窗
                    loading = false
                    beginLogin()
                }
            } finally {
                // 兜底复位：这个 Composable 会被 SaveableStateProvider 保活，
                // remember 的状态跨 Tab 保留。只要有任何一条异常路径漏了复位，
                // 用户切走再回来就会永远看到「正在读取教务系统…」。
                if (!captchaVisible) loading = false
            }
        }
    }

    private suspend fun doFetch(
        fetch: suspend () -> UrpRepository.Result<*>,
        onItems: (List<*>) -> Unit,
    ) {
        // 取消不是失败；真失败先静默重试一次（登录后首次取数偶发失败会自愈，不用用户点重试）
        suspend fun attempt(): UrpRepository.Result<*>? = try {
            fetch()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            null
        }
        // 登录后首次取数常因会话刚建立/TLS 抖动而失败，自动重试几次（间隔递增），不用用户手点
        var res: UrpRepository.Result<*>? = null
        val delays = longArrayOf(0L, 900L, 2000L)
        for (i in delays.indices) {
            if (delays[i] > 0) kotlinx.coroutines.delay(delays[i])
            res = attempt()
            if (res != null && !res.needsLogin) break
        }
        if (res == null) {
            error = "读取失败，请重试"
            loading = false
            return
        }
        if (res.needsLogin) {
            loading = false
            beginLogin()
            return
        }
        onItems(res.items)
        note = res.note
        error = null
        loading = false
        loadedOnce = true
    }

    /** 取验证码图并弹框 */
    fun beginLogin() {
        if (urp == null) return
        // 弹框期间不该再显示「正在读取」——真正的读取发生在登录成功之后
        loading = false
        scope.launch {
            loginBusy = true
            val image = urp.fetchCaptcha()
            captchaImage = image
            captchaVisible = true
            loginBusy = false
            if (image == null) error = "验证码获取失败，请检查网络"
        }
    }

    fun refreshCaptcha() {
        if (urp == null) return
        scope.launch {
            loginBusy = true
            captchaImage = urp.refreshCaptcha()
            loginBusy = false
        }
    }

    fun cancelLogin() {
        captchaVisible = false
        captchaImage = null
        loginBusy = false
        // 必须把 loading 一起复位：beginLogin 是从 loading=true 的状态里跳出来的，
        // 只关弹窗不复位的话页面会永远卡在「正在读取教务系统…」。
        loading = false
    }

    /** 提交验证码：登录成功后自动重抓一次 */
    fun submitCaptcha(
        code: String,
        fetch: suspend () -> UrpRepository.Result<*>,
        onItems: (List<*>) -> Unit,
    ) {
        if (urp == null) return
        if (loginBusy) return
        loginBusy = true
        scope.launch {
            val t0 = System.currentTimeMillis()
            when (val outcome = urp.login(code)) {
                is UrpRepository.LoginOutcome.Ok -> {
                    captchaVisible = false
                    captchaImage = null
                    loginBusy = false
                    loading = true
                    // 手动登录也写进轮询日志：这样「什么时候登录过」是完整的一条时间线，
                    // 不会出现「自动登录有记录、手动登录没记录」的断层。
                    runCatching {
                        val ctx = appContext
                        if (ctx != null) {
                            val ms = System.currentTimeMillis() - t0
                            ScorePollLog(ctx).info(
                                "登录成功 · 手动输入验证码 $code · 耗时 ${ms}ms"
                            )
                            ScorePollStatus.update(ctx) { st -> st.copy(
                                lastLoginAt = System.currentTimeMillis(),
                                lastLoginMode = "manual",
                                lastLoginMs = ms,
                                lastLoginAttempts = 1,
                                loginCount = st.loginCount + 1,
                                sessionAlive = true,
                            ) }
                        }
                    }
                    doFetch(fetch, onItems)
                }
                is UrpRepository.LoginOutcome.NeedsCaptcha -> {
                    captchaImage = outcome.image
                    captchaVisible = true
                    loginBusy = false
                    error = "验证码已刷新，请重新输入"
                }
                is UrpRepository.LoginOutcome.Failed -> {
                    loginBusy = false
                    error = outcome.message
                    runCatching {
                        appContext?.let { ctx ->
                            ScorePollLog(ctx).warn("手动登录失败：${outcome.message}")
                        }
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────────────────────────────
// 成绩区
// ────────────────────────────────────────────────────────────────────────

/**
 * 成绩区。
 *
 * 交互契约（按主人要求定死）：
 *   1. **进页面不联网、不弹验证码** —— 直接渲染本地缓存。
 *   2. 只有用户点「读取成绩 / 刷新」才真的去抓。
 *   3. 抓的时候会话不可用**才**弹验证码框。
 *
 * 为什么改成这样：以前一进页面就 sessionState() 探测，探测失败立刻弹验证码，
 * 用户光切个 Tab 就被糊一脸验证码。缓存已经把「看数据」和「联网」解耦了，
 * 网络只该在用户明确要求时发生。
 */
@Composable
internal fun ScoreSection(
    urp: UrpRepository?,
    cache: ScoreCache?,
    haptic: () -> Unit,
    /** 是否已开启「后台保持登录」前台服务 */
    heartbeatServiceOn: Boolean = false,
    /** 切换「后台保持登录」 */
    onToggleHeartbeatService: (Boolean) -> Unit = {},
    /** 当前设置，轮询面板需要读时段配置 */
    pollSettings: AppSettings = AppSettings(),
    /** 改轮询开始时间 */
    onPollStartChange: (String) -> Unit = {},
    /** 改轮询结束时间 */
    onPollEndChange: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val loader = remember(urp) { UrpLoader(urp, scope, appCtx) }
    var items by remember { mutableStateOf<List<UrpRepository.ScoreItem>>(emptyList()) }
    var fetchedAt by remember { mutableStateOf(0L) }
    /** 是否已经有可展示的数据（来自缓存或本次抓取） */
    var hasData by remember { mutableStateOf(false) }
    /** 当前选中的学期；空串表示「跟着最新学期走」 */
    var selectedTerm by remember { mutableStateOf("") }

    // ── 轮询日志面板 ────────────────────────────────────────────────────
    // 开关左边那个按钮控制它。
    // 轮询是纯后台行为，用户看不见任何过程；没有这个面板，
    // 「成绩没更新」「通知没来」就只能靠猜。
    val ctx = LocalContext.current
    var showPollLog by remember { mutableStateOf(false) }

    // 授权链路已下线：不再请求 de2.nodaroo.fun（那次请求要等 8s 连接超时），弹窗秒开
    var showAuthDialog by remember { mutableStateOf(false) }

    if (showAuthDialog) {
        OcrAuthDialog(onClose = { showAuthDialog = false })
    }

    // 点齿轮进入整页设置（原来是弹窗，内容一多就变成细长滚动条）
    if (showPollLog) {
        ScorePollPage(
            context = ctx,
            urp = urp,
            settings = pollSettings,
            heartbeatOn = heartbeatServiceOn,
            onToggleHeartbeat = onToggleHeartbeatService,
            onStartTimeChange = onPollStartChange,
            onEndTimeChange = onPollEndChange,
            haptic = haptic,
            onBack = { showPollLog = false },
        )
        // 整页已接管屏幕，下面的成绩卡片不再绘制
        return
    }

    // 首帧只读缓存，不发任何网络请求。
    //
    // 同时强制复位 loader 的运行态：这个 Composable 被 SaveableStateProvider 保活，
    // remember 的状态会跨 Tab 保留。如果上次离开时协程被 rememberCoroutineScope
    // 取消在半路，loading 就永远停在 true，回来时会一直转圈。
    LaunchedEffect(cache) {
        loader.loading = false
        loader.loginBusy = false
        loader.captchaVisible = false
        val (cached, at) = cache?.loadScores() ?: (emptyList<UrpRepository.ScoreItem>() to 0L)
        if (cached.isNotEmpty()) {
            items = cached
            fetchedAt = at
            hasData = true
        }
    }

    val fetch: suspend () -> UrpRepository.Result<*> = { urp!!.fetchScores() }
    val apply: (List<*>) -> Unit = { raw ->
        @Suppress("UNCHECKED_CAST")
        val list = raw as List<UrpRepository.ScoreItem>
        items = list
        loader.loadedOnce = true
        if (list.isNotEmpty()) {
            hasData = true
            fetchedAt = System.currentTimeMillis()
            // 抓到就立刻落缓存，下次进页面直接有数据
            cache?.saveScores(list, source = "manual")
        }
    }

    Column {
        StudyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardSectionTitle(
                    icon = CdsIcons.EmojiEvents,
                    title = "成绩",
                    trailing = if (items.isNotEmpty()) "${items.size} 门" else "",
                )
                Spacer(Modifier.weight(1f))
                if (hasData) {
                    IconAction(
                        icon = CdsIcons.Refresh,
                        label = "刷新",
                        onClick = {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        },
                    )
                }
            }

            // 固定高度占位：切学校时数据会清空，这行若整体消失，
            // 下面的「后台保持登录」会往上跳一格
            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                if (fetchedAt > 0L) {
                    Text(
                        "更新于 ${formatStudyTime(fetchedAt)}",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            /*
             * 后台保持登录（现在真的会轮询成绩了）。
             *
             * 放在成绩卡片里而不是设置页：用户来查成绩时，如果会话过期，
             * 这里就是最直接的那个"为什么会过期 / 怎么避免"的答案。
             * 设置页里那一条要翻很久，跟查成绩这个场景也离得远。
             */
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(CdsPalette.studyScoreSectionBgBlue)
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // ── 设置按钮：轮询的全部设置与日志都在里面 ──
                // 放在开关左边（主人指定位置）。
                // 视觉：32dp 圆形热区 + 19dp 齿轮，颜色跟随开关状态，
                // 开着是品牌蓝（在跑），关着是灰（没跑）。
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic()
                            showAuthDialog = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CdsIcons.Settings,
                        contentDescription = "轮询设置与日志",
                        tint = if (heartbeatServiceOn) BrandGreen else InkMid,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(CdsSpace.sm))

                Text(
                    "后台保持登录",
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.Medium,
                    color = InkDark,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.Switch(
                    checked = heartbeatServiceOn,
                    onCheckedChange = {
                        haptic()
                        // 功能已下线：不落库，只弹说明窗
                        showAuthDialog = true
                    },
                    modifier = Modifier.size(width = 52.dp, height = 32.dp),
                )
            }

            // 说明文字独占整行：原来和开关挤在同一行，被压成两行还显得乱。
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                if (heartbeatServiceOn)
                    "已开启：每小时检查新成绩，有更新会通知你"
                else
                    "开启后每小时检查一次新成绩，发布时通知你",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
                modifier = Modifier.padding(horizontal = CdsSpace.md),
            )

            Spacer(Modifier.height(CdsSpace.md))

            when {
                loader.loading -> LoadingRow("正在读取教务系统…")

                items.isNotEmpty() -> {
                    // 按学期分组，但**只展示选中的那一个学期**。
                    //
                    // URP 的 zxjxjhh 形如 "2025-2026-1-1"：前三段是学年与学期，
                    // 末段是培养计划序号（同学期可能出现 1/2），所以分组只取前三段。
                    // 「未知」是 term 缺失时的兜底分组，必须垫底：
                    // 它的字符串在降序里会排到最前（U+672A > '2'），抢走 firstOrNull 的默认选中。
                    val grouped = items
                        .groupBy { termKey(it.term) }
                        .toList()
                        .sortedByDescending { group -> if (group.first == "未知") "" else group.first }

                    // 默认选最新学期；选中项已失效（如学期数据变化）时也回落到最新。
                    // 回落时再次排除「未知」，双保险：排序代理键万一被改动也不会选错。
                    val realTerms = grouped.map { it.first }.filter { it != "未知" }
                    val activeTerm = selectedTerm.takeIf { t -> grouped.any { it.first == t } }
                        ?.let { t -> t }
                        ?: realTerms.firstOrNull()
                        ?: grouped.firstOrNull()?.first.orEmpty()
                    val activeRows = grouped.firstOrNull { it.first == activeTerm }?.second
                        ?: emptyList()

                    // 学期切换 chip：横向可滚，避免学期多了挤成一行
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    ) {
                        grouped.forEach { (term, rows) ->
                            TermChip(
                                label = termLabel(term),
                                selected = term == activeTerm,
                                onClick = {
                                    haptic()
                                    selectedTerm = term
                                },
                            )
                        }
                    }

                    Spacer(Modifier.height(CdsSpace.md))

                    // 概览只统计当前选中的学期，否则数字和下面的列表对不上
                    ScoreOverview(scoreStatsOf(activeRows))
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        "${termLabel(activeTerm)} · ${activeRows.size} 门",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                    Spacer(Modifier.height(CdsSpace.sm))

                    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                    Spacer(Modifier.height(CdsSpace.xs))
                    activeRows.forEachIndexed { index, item ->
                        if (index > 0) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                        }
                        ScoreRow(item)
                    }
                }

                else -> Column {
                    if (loader.error != null) {
                        ErrorBanner(loader.error!!) {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        }
                        Spacer(Modifier.height(CdsSpace.md))
                    }
                    HintBlock(
                        title = if (loader.loadedOnce) "暂无成绩" else "读取成绩",
                        desc = when {
                            loader.error != null -> "上面是本次失败的原因，可以再试一次。"
                            loader.loadedOnce -> loader.note.ifBlank { "教务系统还没有发布本学期的成绩。" }
                            else -> "点一下会去教务系统取一次，成功后本地留存，下次打开直接显示。"
                        },
                        action = if (loader.error != null) "重新读取" else "读取成绩",
                        onAction = {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        },
                    )
                }
            }
        }
    }

    if (loader.captchaVisible) {
        CaptchaDialog(
            image = loader.captchaImage,
            busy = loader.loginBusy,
            error = loader.error,
            onRefresh = { loader.refreshCaptcha() },
            onCancel = { loader.cancelLogin() },
            onSubmit = { code ->
                loader.submitCaptcha(code, fetch = fetch, onItems = apply)
            },
        )
    }
}

// ────────────────────────────────────────────────────────────────────────
// 考试区
// ────────────────────────────────────────────────────────────────────────

/**
 * 考试区。数据源是教务的考试安排页
 * （/student/examinationManagement/examPlan/index），按考试时间升序排。
 *
 * 与成绩区同一套交互契约：进页面只读缓存、不联网、不弹验证码，
 * 只有点「读取考试 / 刷新」才真的去抓。
 */
@Composable
internal fun ExamSection(
    urp: UrpRepository?,
    cache: ScoreCache?,
    notes: StudyNoteStore?,
    haptic: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val appCtx2 = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val loader = remember(urp) { UrpLoader(urp, scope, appCtx2) }
    var items by remember { mutableStateOf<List<UrpRepository.ExamItem>>(emptyList()) }
    var fetchedAt by remember { mutableStateOf(0L) }
    var hasData by remember { mutableStateOf(false) }

    LaunchedEffect(cache) {
        // 同成绩区：跨 Tab 保活时残留的运行态必须复位，否则会一直转圈
        loader.loading = false
        loader.loginBusy = false
        loader.captchaVisible = false
        val (cached, at) = cache?.loadExams() ?: (emptyList<UrpRepository.ExamItem>() to 0L)
        if (cached.isNotEmpty()) {
            items = sortExams(cached)
            fetchedAt = at
            hasData = true
        }
    }

    val fetch: suspend () -> UrpRepository.Result<*> = { urp!!.fetchExams() }
    val apply: (List<*>) -> Unit = { raw ->
        @Suppress("UNCHECKED_CAST")
        val list = sortExams(raw as List<UrpRepository.ExamItem>)
        items = list
        loader.loadedOnce = true
        if (list.isNotEmpty()) {
            hasData = true
            fetchedAt = System.currentTimeMillis()
            cache?.saveExams(list, source = "manual")
        }
    }

    Column {
        StudyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardSectionTitle(
                    icon = CdsIcons.School,
                    title = "考试安排",
                    trailing = if (items.isNotEmpty()) "${items.size} 场" else "",
                )
                Spacer(Modifier.weight(1f))
                if (hasData) {
                    IconAction(
                        icon = CdsIcons.Refresh,
                        label = "刷新",
                        onClick = {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        },
                    )
                }
            }

            // 同成绩页：固定 20dp 占位，切学校时这一行不会消失导致下面往上跳
            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                if (fetchedAt > 0L) {
                    Text("更新于 ${formatStudyTime(fetchedAt)}", fontSize = CdsType.caption, color = InkGray)
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            when {
                loader.loading -> LoadingRow("正在读取教务系统…")

                items.isNotEmpty() -> {
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                        }
                        ExamRow(item)
                    }
                }

                else -> Column {
                    if (loader.error != null) {
                        ErrorBanner(loader.error!!) {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        }
                        Spacer(Modifier.height(CdsSpace.md))
                    }
                    HintBlock(
                        title = if (loader.loadedOnce) "暂无考试安排" else "读取考试安排",
                        desc = when {
                            loader.error != null -> "上面是本次失败的原因，可以再试一次。"
                            loader.loadedOnce -> loader.note.ifBlank { "教务系统还没有公布考试安排。" }
                            else -> "点一下会去教务系统取一次，成功后本地留存，下次打开直接显示。"
                        },
                        action = if (loader.error != null) "重新读取" else "读取考试",
                        onAction = {
                            haptic()
                            loader.start(fetch = fetch, onItems = apply)
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        StickyNoteWall(
            section = StudySection.EXAM,
            notes = notes,
            haptic = haptic,
            title = "考试便签",
            hint = "复习重点、要带的证件、找辅导员问的事…",
        )
    }

    if (loader.captchaVisible) {
        CaptchaDialog(
            image = loader.captchaImage,
            busy = loader.loginBusy,
            error = loader.error,
            onRefresh = { loader.refreshCaptcha() },
            onCancel = { loader.cancelLogin() },
            onSubmit = { code ->
                loader.submitCaptcha(code, fetch = fetch, onItems = apply)
            },
        )
    }
}

/** 考试排序：有时间的按时间升序在前，解析不出时间的排最后 */
internal fun sortExams(list: List<UrpRepository.ExamItem>) = list.sortedWith(
    compareBy(
        { if (it.startAt > 0L) 0 else 1 },
        { it.startAt },
        { it.course },
    )
)

/** 顶部小图标动作（刷新） */
@Composable
internal fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = InkMid, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(CdsSpace.xs))
        Text(label, fontSize = CdsType.bodySm, color = InkMid)
    }
}


/** 把时间戳格式化成「MM-dd HH:mm」（加 Study 前缀避免与同包 ScorePollPage 的私有 formatTime 冲突） */
internal fun formatStudyTime(ts: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(ts))

// ────────────────────────────────────────────────────────────────────────
// 局部组件
// ────────────────────────────────────────────────────────────────────────

private val DHU_ZH_TERM_RE = Regex("""^(\d{4})(\d{4})学年第([一二三123])学期$""")
private val DHU_CODE_TERM_RE = Regex("""^(\d{4})(\d{4})([as])$""", RegexOption.IGNORE_CASE)

/** 学期键归一化：兼容天大四段格式与东华学年学期格式 */
internal fun termKey(raw: String): String {
    val trimmed = raw.trim()
    DHU_ZH_TERM_RE.matchEntire(trimmed)?.let { m ->
        val termNum = when (m.groupValues[3]) {
            "一", "1" -> "1"
            "二", "2" -> "2"
            else -> "3"
        }
        return "${m.groupValues[1]}-${m.groupValues[2]}-$termNum"
    }
    DHU_CODE_TERM_RE.matchEntire(trimmed)?.let { m ->
        val termNum = if (m.groupValues[3].equals("a", ignoreCase = true)) "1" else "2"
        return "${m.groupValues[1]}-${m.groupValues[2]}-$termNum"
    }
    val parts = trimmed.split("-")
    return if (parts.size >= 3) parts.take(3).joinToString("-") else trimmed.ifBlank { "未知" }
}

/** 学期显示名：「2025-2026-1」转为「25-26 秋」，「2025-2026-2」转为「25-26 春」 */
internal fun termLabel(term: String): String {
    val normalized = if (term.isBlank() || term.contains("-")) term else termKey(term)
    val p = normalized.split("-")
    return if (p.size >= 3) {
        val a = p[0].takeLast(2)
        val b = p[1].takeLast(2)
        val season = when (p[2]) {
            "1" -> "秋"
            "2" -> "春"
            else -> "第${p[2]}学期"
        }
        "$a-$b $season"
    } else term
}

/** 学期切换 chip：选中实心，未选中描边 */
@Composable
internal fun TermChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (selected) BrandGreen else CardWhite)
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            label,
            fontSize = CdsType.bodySm,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else InkMid,
        )
    }
}

/** 成绩概览：四个数字并排，模仿查成绩小程序的头部 */
@Composable
private fun ScoreOverview(stats: ScoreStats) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(com.schedule.rachelding.ui.theme.FillSubtle)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        OverviewCell(
            value = if (stats.requiredWeightedAverage > 0) format1(stats.requiredWeightedAverage) else "—",
            label = "必修均分",
        )
        OverviewCell(
            value = stats.requiredGpa?.let { format2(it) } ?: "—",
            label = "必修绩点",
        )
        OverviewCell(
            value = if (stats.totalCredit > 0) format1(stats.totalCredit) else "—",
            label = "总学分",
        )
        OverviewCell(
            value = if (stats.passCount + stats.failCount > 0) {
                "${stats.passCount}/${stats.passCount + stats.failCount}"
            } else "—",
            label = "通过",
        )
    }
    if (stats.unknownCount > 0) {
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "另有 ${stats.unknownCount} 门为等级制或缓考，未计入均分",
            fontSize = CdsType.caption,
            color = InkGray,
        )
    }
    if (stats.unclassifiedCount > 0) {
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "另有 ${stats.unclassifiedCount} 门课程性质未识别，未计入必修绩点",
            fontSize = CdsType.caption,
            color = InkGray,
        )
    }
}

@Composable
internal fun OverviewCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = CdsType.display,
            fontWeight = FontWeight.Bold,
            color = InkDark,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(label, fontSize = CdsType.caption, color = InkGray)
    }
}


/** 成绩一行：课名 + 成绩，下方小字性质/学分/绩点，左上角一条档位色 */
@Composable
internal fun ScoreRow(item: UrpRepository.ScoreItem) {
    val level = scoreLevelOf(item.score)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 34.dp)
                .clip(RoundedCornerShape(CdsRadius.xs))
                .background(levelColor(level))
        )
        Spacer(Modifier.width(CdsSpace.md))

        Column(Modifier.weight(1f)) {
            Text(
                item.course,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 2,
            )
            val meta = buildList {
                if (item.nature.isNotBlank()) add(item.nature)
                if (item.credit.isNotBlank()) add("${item.credit} 学分")
                if (item.gpa.isNotBlank()) add("绩点 ${item.gpa}")
                if (item.teacher.isNotBlank()) add(item.teacher)
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(meta, fontSize = CdsType.caption, color = InkGray, maxLines = 1)
            }
        }

        Spacer(Modifier.width(CdsSpace.md))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                item.score.ifBlank { "—" },
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = if (level == ScoreLevel.Fail) CdsPalette.studyCatalogCardFgRed else InkDark,
            )
            if (level != ScoreLevel.Unknown) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(level.label, fontSize = CdsType.caption, color = levelColor(level))
            }
        }
    }
}

private fun levelColor(level: ScoreLevel): Color = when (level) {
    ScoreLevel.Excellent -> CdsPalette.studylevelColorToneGreen
    ScoreLevel.Good -> CdsPalette.studylevelColorToneBlue
    ScoreLevel.Middle -> CdsPalette.studylevelColorToneViolet
    ScoreLevel.Pass -> CdsPalette.studylevelColorToneAmber
    ScoreLevel.Fail -> CdsPalette.sharedFriendMenuDialToneRed
    ScoreLevel.Unknown -> CdsPalette.studylevelColorToneGray
}

internal fun format1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
internal fun format2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

/** 考试一行：课名 + 考场座位，下方小字时间 */
@Composable
internal fun ExamRow(item: UrpRepository.ExamItem) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.course,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            val placeText = buildList {
                if (item.place.isNotBlank()) add(item.place)
                if (item.seat.isNotBlank()) add("${item.seat} 号")
            }.joinToString(" ")
            if (placeText.isNotBlank()) {
                Spacer(Modifier.width(CdsSpace.sm))
                Text(placeText, fontSize = CdsType.bodySm, color = InkMid, maxLines = 1)
            }
        }
        val sub = buildList {
            if (item.timeText.isNotBlank()) add(item.timeText)
            if (item.name.isNotBlank()) add(item.name)
        }.joinToString(" · ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Text(sub, fontSize = CdsType.caption, color = InkGray, maxLines = 2)
        }
    }
}

@Composable
internal fun LoadingRow(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.lg),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = BrandGreen,
        )
        Spacer(Modifier.width(CdsSpace.sm))
        Text(text, fontSize = CdsType.bodySm, color = InkMid)
    }
}

@Composable
internal fun HintBlock(
    title: String,
    desc: String,
    action: String,
    onAction: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.sm)
    ) {
        Text(title, fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
        Spacer(Modifier.height(CdsSpace.xs))
        Text(desc, fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid)
        Spacer(Modifier.height(CdsSpace.md))
        Row(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.panel))
                .background(BrandGreen)
                .clickable { onAction() }
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
        ) {
            Text(action, fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}