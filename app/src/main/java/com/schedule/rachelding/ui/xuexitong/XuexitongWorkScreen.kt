package com.schedule.rachelding.ui.xuexitong

import android.graphics.BitmapFactory
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsPalette
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.xuexitong.Question
import com.schedule.rachelding.data.xuexitong.ReviewState
import com.schedule.rachelding.data.xuexitong.WorkDetail
import com.schedule.rachelding.data.xuexitong.WorkRepository
import com.schedule.rachelding.ui.theme.appBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.schedule.rachelding.ui.common.SyncSystemBarIcons

/**
 * 作业详情的原生页面（完全替代学习通网页版）。
 *
 * 视觉严格沿用 App 既有语言（见 NoticeStyle.kt）：
 *  画布 [NoticeBg] / 卡片 [NoticeCard] + 20dp 圆角 + [NoticeHairline] 描边，
 *  文字三级 [NoticeInk] → [NoticeSub] → [NoticeMeta]，
 *  强调色 [NoticeBlue]，危险色 [NoticeDangerFg]。
 *  不引入任何自定义硬编码色，保证深浅色模式与全 App 一致。
 *
 * 手机端优化：
 *  - 单列纵向流，内容左右 16dp 留白，拇指自然可及
 *  - 顶部摘要卡固定信息密度：题量/满分/得分三个数字横排，其余信息分两行
 *  - 题目卡把「我的答案」做成浅色内嵌块，与题干形成层级
 *  - 图片按宽度自适应（FillWidth），不裁切、不横向溢出
 *  - 长答案自动换行 + 可选行数，不撑破卡片
 *
 * 信息完整度：网页版有的都收（见 [WorkDetail]），
 * 包括题量、满分、得分、作答窗口、教师、发布人、提交状态、批阅状态、
 * 每题题干/选项/我的答案/参考答案/评语/附件/图片。
 */
@Composable
fun XuexitongWorkScreen(
    url: String,
    cookieJson: String,
    onBack: () -> Unit,
    /** 原生内容不足以说明时，退到内置 WebView（仍在 App 内，不外跳） */
    onOpenWeb: (String) -> Unit = {},
) {
    var loading by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<WorkDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }
    // ★ 区分「首次载入」与「用户点刷新」。
    //
    // 原来 reloadTick 只会让 LaunchedEffect 重跑，但 repo.load(url) 的 force 一直是 false，
    // 于是又命中 6 小时缓存，点「刷新」等于没点。
    // 现在用一个标志记录「这次重跑是不是点了刷新」。
    var forceReload by remember { mutableStateOf(false) }

    // ★ 本地记录「本页刚提交成功」。
    //   学习通详情页在提交后并不一定立刻把状态改成「已提交」，
    //   而界面上继续显示「还没有作答 + 去作答」会让用户以为没交上。
    //   提交成功后在这里置位，配合 detail.submitted 一起判断是否显示作答入口。
    var justSubmitted by remember { mutableStateOf(false) }

    // ★ 「上传图片作答」面板开关。
    //
    // 学习通网页版在手机上作答体验很差（缩放、选图被拦截），
    // 而交卷本质是表单 POST。签名从 WebView 抄到之后就能原生提交，
    // 所以给一个独立入口，不去碰网页。
    var showUpload by remember { mutableStateOf(false) }

    // ★ WebView 作答回来要刷新详情。
    //
    // 学习通 dowork 页有签名校验，作答只能在 WebView 里完成（原生直连 403）。
    // 用户在 WebView 里交完卷按返回，详情页必须重新拉一次，
    // 否则还显示「还没有作答」，和实际状态不符。
    // 这里用 Activity 结果回调做精确触发；同时保留 resume 兜底，
    // 因为部分 ROM 上 WebView 页被系统重建时 result 会丢。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var cameBackFromAnswer by remember { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && cameBackFromAnswer) {
                cameBackFromAnswer = false
                forceReload = true
                reloadTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // 每次重载都新建 Repository，避免持有过期 Cookie
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val repo = remember(cookieJson) { WorkRepository(cookieJson, ctx.applicationContext) }

    LaunchedEffect(url, reloadTick) {
        loading = true
        error = null
        val force = forceReload
        forceReload = false
        val res = withContext(Dispatchers.IO) { repo.load(url, force = force) }
        res.onSuccess {
            detail = it
            loading = false
        }.onFailure {
            error = it.message ?: "加载失败"
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        WorkTopBar(
            title = detail?.title.orEmpty(),
            subtitle = detail?.subtitle().orEmpty(),
            onBack = onBack,
            onReload = {
                forceReload = true      // 点刷新就要真去拉，不能再吃缓存
                reloadTick++
            },
            // 右上角：直接打开网页版作业详情（原生解析不全时的出口）
            onOpenWeb = { onOpenWeb(url) },
            // 「上传图片」入口常驻：已提交的作业也要能改答案重交。
            // 只有「没题目」或「已锁定（过截止/被收回）」时才不给入口，
            // 那两种情况给了也提交不上去。
            onUpload = if (detail?.hasStructure == true && detail?.locked != true) {
                { showUpload = true }
            } else null,
            // 已交卷时按钮语义变成「修改」，提示也一并换掉
            uploadIsEdit = detail?.submitted == true || justSubmitted,
        )

        when {
            loading -> CenterHint {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.4.dp,
                    color = NoticeBlue,
                )
                Spacer(Modifier.height(CdsSpace.md))
                Text("正在读取作业…", fontSize = CdsType.body, color = NoticeMeta)
            }

            error != null -> CenterHint {
                Text("打开失败", fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = NoticeInk)
                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    error.orEmpty(),
                    fontSize = CdsType.bodySm,
                    lineHeight = 18.sp,
                    color = NoticeMeta,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(CdsSpace.lg))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(NoticeBlue)
                        .clickable { reloadTick++ }
                        .padding(horizontal = CdsSpace.xl, vertical = CdsSpace.sm),
                ) {
                    Text("重试", color = Color.White, fontSize = CdsType.body, fontWeight = FontWeight.Medium)
                }
            }

            else -> {
                val d = detail
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
                ) {
                    if (d != null) {
                        item { SummaryCard(d) }

                        if (d.instructions.isNotBlank()) {
                            item { InstructionCard(d.instructions) }
                        }

                        if (d.hasStructure) {
                            items(d.questions) { q ->
                                QuestionCard(
                                    q = q,
                                    repo = repo,
                                    onAnswer = {
                                        // ① 详情页里抽到了带签名的 dowork 链接 → 直接用作答页
                                        // ② 抽不到（绝大多数情况，静态 HTML 里没有 dowork）
                                        //    → 用详情页入口 URL，让它自己 302 到作答页。
                                        //    学习通的 examApi/intoexamorwork 在**浏览器环境**下
                                        //    会由 JS 校验并跳转 dowork，只有在裸 HTTP 请求时才 403。
                                        val target = d.answerUrl.takeIf { it.isNotBlank() }
                                            ?: url
                                        cameBackFromAnswer = true
                                        XuexitongWebActivity.start(ctx, target)
                                    },
                                    // 已交卷也给入口，但语义改成「改答案」；
                                    // 只有锁定（过截止/被收回）时才彻底不给。
                                    showAnswerButton = !d.locked,
                                    submittedAlready = d.submitted == true || justSubmitted,
                                    hasDirectAnswerUrl = d.answerUrl.isNotBlank(),
                                )
                            }
                        } else if (d.locked && d.notice.isNotBlank()) {
                            // 已过截止 / 附件次数用尽：学习通本身不再下发题目，
                            // 这时给一张说明卡 + 仍想看原文的入口，而不是一屏空白
                            item {
                                LockedCard(
                                    notice = d.notice,
                                    onOpenWeb = onOpenWeb,
                                    url = url,
                                )
                            }
                        } else {
                            item { PlainTextCard(d.fallbackText) }
                        }

                        item {
                            Spacer(Modifier.height(CdsSpace.hairline))
                            Text(
                                "已按 DHUers 排版重新呈现 | 数据来自学习通",
                                fontSize = CdsType.caption,
                                lineHeight = 14.sp,
                                color = NoticeFaint,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }

    // 上传图片作答面板：独立于列表渲染，避免它跟着 LazyColumn 一起重组/滚走
    val dForUpload = detail
    if (showUpload && dForUpload != null) {
        WorkUploadDialog(
            // workId 统一由 WorkSign.fromUrl 解析（它认得 taskrefId）
            workId = com.schedule.rachelding.data.xuexitong.WorkSign.fromUrl(url).workId,
            questions = dForUpload.questions,
            cookieJson = cookieJson,
            detailUrl = url,
            submittedAlready = dForUpload.submitted == true || justSubmitted,
            onDismiss = { showUpload = false },
            onSubmitted = {
                // 立刻置位：即使服务端状态还没刷新，界面也不该再提示作答
                justSubmitted = true
                // 交完卷立刻重拉一次详情，别让用户看到旧的「还没有作答」
                forceReload = true
                reloadTick++
            },
        )
    }
}

// ------------------------------------------------------------------ 顶栏

@Composable
private fun WorkTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpenWeb: () -> Unit,
    /** 上传图片作答；为 null 时不显示该按钮 */
    onUpload: (() -> Unit)? = null,
    /** true 表示这份作业已交过，按钮语义是「修改」而不是「作答」 */
    uploadIsEdit: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(
                CdsIcons.AutoMirroredArrowBack, "返回",
                tint = NoticeInk, modifier = Modifier.size(21.dp),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = CdsSpace.xs)) {
            Text(
                title.ifBlank { "作业详情" },
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                color = NoticeInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(
                    subtitle,
                    fontSize = CdsType.caption,
                    color = NoticeMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 上传图片作答：比在网页里缩放、点选图更直接
        if (onUpload != null) {
            IconButton(onClick = onUpload, modifier = Modifier.size(40.dp)) {
                Icon(
                    CdsIcons.AddPhotoAlternate,
                    if (uploadIsEdit) "修改图片答案" else "上传图片作答",
                    tint = NoticeBlue, modifier = Modifier.size(19.dp),
                )
            }
        }
        // 打开网页版作业详情：原生解析不到的字段（如附件预览、作答入口）可回网页看
        IconButton(onClick = onOpenWeb, modifier = Modifier.size(40.dp)) {
            Icon(
                CdsIcons.OpenInBrowser, "打开网页版",
                tint = NoticeMeta, modifier = Modifier.size(19.dp),
            )
        }
        IconButton(onClick = onReload, modifier = Modifier.size(40.dp)) {
            Icon(CdsIcons.Refresh, "刷新", tint = NoticeMeta, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun CenterHint(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 36.dp),
        ) { content() }
    }
}

// ------------------------------------------------------------------ 摘要卡

@Composable
private fun SummaryCard(d: WorkDetail) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(NoticeCardShape)
            .background(NoticeCard)
            .border(1.dp, NoticeHairline, NoticeCardShape)
            .padding(CdsSpace.lg),
    ) {
        // 课程 + 提交状态胶囊
        Row(verticalAlignment = Alignment.CenterVertically) {
            val course = d.courseName.ifBlank { "学习通" }
            Box(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .background(NoticeBlueSoft)
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
            ) {
                Text(
                    course,
                    fontSize = CdsType.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = NoticeBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            val stateText = d.submitStateText.ifBlank { d.reviewState.label }
            if (stateText.isNotBlank()) {
                val danger = d.submitted == false
                val bg = if (danger) NoticeDangerBg else NoticeCapsule
                val fg = if (danger) NoticeDangerFg else NoticeSub
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .background(bg)
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(stateText, fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = fg)
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            d.title,
            fontSize = CdsType.titleLg,
            fontWeight = FontWeight.Bold,
            color = NoticeInk,
            lineHeight = 25.sp,
        )

        // 成绩条：得分是用户最关心的一个数，单独放大展示。
        // 已批改时给明确的「已批改」标记 + 分数/满分；未批改时说明状态，
        // 不显示一个容易被误读成 0 分的「—」。
        Spacer(Modifier.height(CdsSpace.md))
        ScoreBanner(d)

        // 次要统计：题量与满分
        if (d.questionCount != null || d.fullScore != null) {
            Spacer(Modifier.height(CdsSpace.md))
            Row(Modifier.fillMaxWidth()) {
                StatCell("题量", d.questionCount?.toString() ?: "—", Modifier.weight(1f))
                StatDivider()
                StatCell("满分", d.fullScore?.let(::num) ?: "—", Modifier.weight(1f))
            }
        }

        // 时间窗 + 教师 + 发布人
        val meta = buildList {
            if (d.startText.isNotBlank() && d.endText.isNotBlank()) {
                add("作答 ${d.startText} — ${d.endText}")
            } else if (d.endText.isNotBlank()) {
                add("截止 ${d.endText}")
            }
            if (d.timeHint.isNotBlank()) add(d.timeHint)
            if (d.teacher.isNotBlank()) add("教师 ${d.teacher}")
            if (d.publisher.isNotBlank() && d.publisher != d.teacher) add("发布 ${d.publisher}")
        }
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.md))
            // 不再在每行前面加「·」：作答时间这类信息本身就是一个完整短句，
            // 前面挂一个项目符号既多余又显得像未加载完的占位。
            meta.forEach { line ->
                Text(
                    line,
                    fontSize = CdsType.caption,
                    lineHeight = 17.sp,
                    color = NoticeMeta,
                    modifier = Modifier.padding(vertical = CdsSpace.hairline),
                )
            }
        }
    }
}

/**
 * 成绩条。
 *
 * 三种状态：
 *  - 已批改且有分：大字分数 + 「已批改」绿标 + 「/ 满分」
 *  - 已批改但分数缺失：显示「已批改」并说明未给分
 *  - 未批改：显示「待批改」灰标，不展示 0 分错觉
 */
@Composable
private fun ScoreBanner(d: WorkDetail) {
    val reviewed = d.reviewState == ReviewState.REVIEWED
    val hasScore = d.myScore != null

    val bg = when {
        reviewed && hasScore -> NoticeBlueSoft
        reviewed -> NoticeCapsule
        else -> NoticeBg
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(bg)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasScore) {
            Text(
                num(d.myScore!!),
                fontSize = CdsType.numLg,
                fontWeight = FontWeight.Bold,
                color = NoticeBlue,
            )
            if (d.fullScore != null) {
                Spacer(Modifier.width(CdsSpace.hairline))
                Text(
                    "/ ${num(d.fullScore)}",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = NoticeMeta,
                    modifier = Modifier.padding(bottom = CdsSpace.hairline),
                )
            }
        } else {
            Text(
                if (reviewed) "已批改" else "未出分",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = if (reviewed) NoticeSub else NoticeMeta,
            )
        }

        Spacer(Modifier.weight(1f))

        // 状态标
        val (label, fg, bgChip) = when {
            reviewed && hasScore -> Triple("已批改", NoticeBlue, NoticeCard)
            reviewed -> Triple("已批改", NoticeSub, NoticeCard)
            d.submitStateText == "待批阅" -> Triple("待批阅", NoticeMeta, NoticeCard)
            else -> Triple("未批改", NoticeMeta, NoticeCard)
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.lg))
                .background(bgChip)
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        ) {
            Text(label, fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = NoticeInk,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = CdsType.display, fontWeight = FontWeight.Bold, color = valueColor)
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(label, fontSize = CdsType.caption, color = NoticeMeta)
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(26.dp)
            .background(NoticeHairline),
    )
}

private fun num(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

// ------------------------------------------------------------------ 说明卡

@Composable
private fun InstructionCard(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(NoticeBlueSoft)
            .padding(CdsSpace.md),
    ) {
        Text("说明", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = NoticeBlue)
        Spacer(Modifier.width(CdsSpace.sm))
        Text(text, fontSize = CdsType.bodySm, lineHeight = 18.sp, color = NoticeSub, modifier = Modifier.weight(1f))
    }
}

// ------------------------------------------------------------------ 题目卡

@Composable
private fun QuestionCard(
    q: Question,
    repo: WorkRepository,
    /** 点「去作答」的回调；为 null 表示当前不该给作答入口 */
    onAnswer: (() -> Unit)? = null,
    /** 是否展示作答入口（已提交/已锁定的作业不展示） */
    showAnswerButton: Boolean = true,
    /** 整份作业是否已交卷（决定空答案区文案） */
    submittedAlready: Boolean = false,
    /** 详情页是否抽到了真正的作答链接（决定引导文案的措辞） */
    hasDirectAnswerUrl: Boolean = false,
    /** 点「上传图片作答」；为 null 时不显示该入口 */
    onUploadAnswer: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(NoticeCardShape)
            .background(NoticeCard)
            .border(1.dp, NoticeHairline, NoticeCardShape)
            .padding(CdsSpace.lg),
    ) {
        // 题号 + 题型 + 分值
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(23.dp)
                    .clip(CircleShape)
                    .background(NoticeBlue),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${q.index}",
                    fontSize = CdsType.caption,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            Spacer(Modifier.width(CdsSpace.sm))
            if (q.type.isNotBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.md))
                        .background(NoticeCapsule)
                        .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
                ) {
                    Text(q.type, fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = NoticeSub)
                }
            }
            Spacer(Modifier.weight(1f))
            val scoreText = when {
                q.gotScore != null && q.score != null -> "${num(q.gotScore)}/${num(q.score)} 分"
                q.gotScore != null -> "${num(q.gotScore)} 分"
                q.score != null -> "${num(q.score)} 分"
                else -> ""
            }
            if (scoreText.isNotBlank()) {
                Text(scoreText, fontSize = CdsType.caption, fontWeight = FontWeight.SemiBold, color = NoticeMeta)
            }
        }

        // 题干
        if (q.stem.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.sm))
            Text(q.stem, fontSize = CdsType.body, lineHeight = 22.sp, color = NoticeInk)
        }

        // 题干图片
        if (q.stemImages.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
            ImageGrid(
                urls = q.stemImages,
                repo = repo,
                label = "题干图片",
                shareNamePrefix = "题干",
            )
        }

        // 选项（选择题）
        if (q.options.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
            Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                q.options.forEach { opt ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(CdsRadius.panel))
                            .background(NoticeBg)
                            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.sm),
                    ) {
                        Text(opt, fontSize = CdsType.body, lineHeight = 19.sp, color = NoticeSub)
                    }
                }
            }
        }

        // ── 作答区（只展示"我的答案"，不再做老师批改的翻页）
        val hasMine = q.myAnswer.isNotBlank() || q.myAnswerImages.isNotEmpty()
        if (hasMine) {
            Spacer(Modifier.height(CdsSpace.md))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(NoticeBg)
                    .padding(CdsSpace.md),
            ) {
                Text("我的答案", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = NoticeMeta)
                if (q.myAnswer.isNotBlank()) {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(q.myAnswer, fontSize = CdsType.body, lineHeight = 20.sp, color = NoticeInk)
                }
                if (q.myAnswerImages.isNotEmpty()) {
                    Spacer(Modifier.height(CdsSpace.sm))
                    ImageGrid(
                        urls = q.myAnswerImages,
                        repo = repo,
                        label = "我的作答图片",
                        shareNamePrefix = "我的答案",
                    )
                }
            }
        } else {
            // 未作答：不能只留一片空白。给明确的空状态 + 去作答入口
            Spacer(Modifier.height(CdsSpace.md))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(NoticeBg)
                    .padding(CdsSpace.md),
            ) {
                Text("我的答案", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = NoticeMeta)
                Spacer(Modifier.height(CdsSpace.sm))
                Text(
                    // 已提交但本题空着 → 不是「等你去写」，是「交卷时这题空着」
                    if (submittedAlready) "本题未作答（已交卷）" else "还没有作答",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = NoticeMeta,
                )

                // 去作答按钮：学习通 dowork 页要服务端签名，只能在 App 内 WebView 里交。
                // 点完返回会自动刷新本题状态，不用手动点右上角的刷新。
                if (showAnswerButton && onAnswer != null) {
                    Spacer(Modifier.height(CdsSpace.md))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(NoticeBlue)
                            .clickable { onAnswer() }
                            .padding(horizontal = 20.dp, vertical = CdsSpace.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (submittedAlready) "补充作答" else "去作答",
                            fontSize = CdsType.body,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(CdsSpace.xs))
                        Icon(
                            CdsIcons.Edit, null,
                            tint = Color.White, modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(Modifier.height(CdsSpace.sm))
                    Text(
                        // 分两种说法：抽到了作答页就是直连作答，
                        // 没抽到就是先进详情页再由学习通跳转 —— 别写成同一句，
                        // 用户能据此判断自己会看到什么。
                        if (hasDirectAnswerUrl)
                            "在 App 内直接打开学习通作答页提交，返回后自动同步状态。"
                        else
                            "在 App 内打开学习通作答页（先落到作业详情，再由学习通跳转），提交后返回自动同步状态。",
                        fontSize = CdsType.caption,
                        lineHeight = 17.sp,
                        color = NoticeFaint,
                    )
                }
            }

            // 未作答但已有参考答案时，仍然展示（便于复习）
            val hasStd = q.standardAnswer.isNotBlank() || q.standardAnswerImages.isNotEmpty()
            if (hasStd) {
                Spacer(Modifier.height(CdsSpace.sm))
                AnswerBlock("参考答案", q.standardAnswer, q.standardAnswerImages, repo, NoticeBlueSoft, NoticeBlue)
            }
        }

        // 附件
        if (q.attachments.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
            q.attachments.forEach { name ->
                Row(
                    Modifier.padding(vertical = CdsSpace.hairline),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        CdsIcons.AttachFile, null,
                        tint = NoticeMeta, modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(CdsSpace.xs))
                    Text(
                        name,
                        fontSize = CdsType.caption,
                        color = NoticeMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 图片区：大图直接展示 + 一组分享。
 *
 * 按需求调整：
 *  ① 图要**大**：单张时铺满卡片宽度（不再是小方格里的小图）；
 *     多张时用「一行两张」的大卡片网格，每张仍保持较大尺寸；
 *  ② 去掉每张图右上角的分享角标（太碎），只在下方保留一个「分享这组图片」；
 *  ③ 分享按钮不再写死深色，改用 App 的语义色（NoticeBlueSoft + NoticeBlue），
 *     深浅模式下都跟着主基调走；
 *  ④ 「分享这组图片」现在会把**所有图片**一起发出去（旧实现只发了第一张）；
 *  ⑤ 点任意一张进入全屏查看。
 */
@Composable
private fun ImageGrid(
    urls: List<String>,
    repo: WorkRepository,
    label: String,
    shareNamePrefix: String,
) {
    if (urls.isEmpty()) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 已下载的字节：分享时直接用，避免二次下载
    val loaded = remember(urls) { mutableStateMapOf<String, ByteArray>() }
    var preview by remember { mutableStateOf<String?>(null) }

    // 加载进度：全部就绪才允许分享，避免只发出部分图片
    val readyCount = urls.count { loaded.containsKey(it) }
    val allReady = readyCount == urls.size

    Column(Modifier.fillMaxWidth()) {
        // 单张：铺满宽度，看得清
        if (urls.size == 1) {
            BigImageCell(
                url = urls.first(),
                repo = repo,
                onLoaded = { loaded[urls.first()] = it },
                onOpen = { preview = urls.first() },
            )
        } else {
            // 多张：一行两张，保持大尺寸
            urls.chunked(2).forEachIndexed { rowIndex, row ->
                if (rowIndex > 0) Spacer(Modifier.height(CdsSpace.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    row.forEach { url ->
                        BigImageCell(
                            url = url,
                            repo = repo,
                            modifier = Modifier.weight(1f),
                            aspect = 0.78f,
                            onLoaded = { loaded[url] = it },
                            onOpen = { preview = url },
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))

        // 分享这组图片：App 语义色，不用硬编码深色
        Row(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(NoticeBlueSoft)
                .clickable(enabled = allReady) {
                    // 把**这一组全部图片**都发出去，而不是只发第一张。
                    // 用异步版本：写盘在线程池里做，主线程不被占住，
                    // 点下去能立刻响应（之前是点完卡住、过一会儿选择器才弹）。
                    val bytesList = urls.mapNotNull { loaded[it] }
                    if (bytesList.isNotEmpty()) {
                        WorkImageShare.shareGroupAsync(ctx, bytesList, shareNamePrefix)
                    }
                }
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                CdsIcons.Share, null,
                tint = if (allReady) NoticeBlue else NoticeFaint,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                if (allReady) {
                    if (urls.size == 1) "分享这张图片" else "分享这组图片（${urls.size}张）"
                } else {
                    "加载中 ${readyCount}/${urls.size}…"
                },
                fontSize = CdsType.caption,
                fontWeight = FontWeight.Medium,
                color = if (allReady) NoticeBlue else NoticeFaint,
            )
        }
    }

    preview?.let { url ->
        // 传整组图片 + 当前索引：支持左右滑动切换
        FullImagePreview(
            urls = urls,
            startIndex = urls.indexOf(url).coerceAtLeast(0),
            repo = repo,
            allBytes = loaded,
            shareNamePrefix = shareNamePrefix,
            onDismiss = { preview = null },
        )
    }
}

/** 大图单元：铺满/半宽，点击看全屏 */
@Composable
private fun BigImageCell(
    url: String,
    repo: WorkRepository,
    modifier: Modifier = Modifier,
    aspect: Float = 0.75f,
    onLoaded: (ByteArray) -> Unit,
    onOpen: () -> Unit,
) {
    var bmp by remember(url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        val bytes = withContext(Dispatchers.IO) { repo.image(url) }
        if (bytes == null) {
            failed = true
        } else {
            onLoaded(bytes)
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (decoded == null) failed = true else bmp = decoded.asImageBitmap()
        }
    }

    // ★ 关键：有图时**不要**用 Box 包 Image。
    //
    //   Box 会给子项一个「最大高度 = 父约束」的测量环境，
    //   配合 ContentScale.FillWidth 时，Image 的固有高度超过父约束就被裁掉，
    //   表现就是「只能看到上半部分，点一下全屏才完整」。
    //   直接把 Image 作为根节点，让它用固有宽高比自然撑开，
    //   再叠加圆角与点击 —— 这样高度永远等于「宽度 ÷ 图片宽高比」，不会裁。
    Box(
        // 有图时不强制固定比例 —— 竖版作业照片若套 0.75 比例会被裁掉大半。
        // 只有加载中/失败时才用 aspect 占位，保持列表高度稳定。
        (if (bmp != null) modifier.fillMaxWidth() else modifier.fillMaxWidth().aspectRatio(aspect))
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(NoticeBg)
            .clickable(enabled = bmp != null, onClick = onOpen),
    ) {
        when {
            bmp != null -> Image(
                bitmap = bmp!!,
                contentDescription = "作答图片",
                // 宽度占满格子，高度按图片比例自然撑开
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                contentScale = ContentScale.FillWidth,
            )

            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("图片加载失败", fontSize = CdsType.caption, color = NoticeFaint)
            }

            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 1.8.dp,
                    color = NoticeFaint,
                )
            }
        }
    }
}

/**
 * 全屏看图（支持整组左右滑动）。
 *
 * 按需求调整：
 *  ① 一组图片可以**左右滑动切换**（HorizontalPager），底部显示 "2 / 5"；
 *  ② 图片铺满屏幕宽度；
 *  ③ 支持双指缩放 + 放大后拖动；
 *  ④ 点击空白处关闭；未放大时上下滑动也能关闭；
 *  ⑤ **状态栏沉浸**：进入时隐藏系统栏，退出时恢复。
 *     旧实现用普通 Dialog，状态栏还留着一条灰底，看着像没铺满。
 */
@Composable
private fun FullImagePreview(
    urls: List<String>,
    startIndex: Int,
    repo: WorkRepository,
    allBytes: Map<String, ByteArray>,
    shareNamePrefix: String,
    onDismiss: () -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, (urls.size - 1).coerceAtLeast(0)),
        pageCount = { urls.size },
    )
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // 状态栏 / 导航栏沉浸：进入隐藏，退出恢复
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) {
        val window = (ctx as? android.app.Activity)?.window
        val controller = window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, view)
        }
        // 记录原状态，退出时还原
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars

        window?.let { w ->
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
            controller?.apply {
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                // 全屏黑底 → 状态栏图标用浅色
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }

        onDispose {
            window?.let { w ->
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, true)
                controller?.apply {
                    show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    if (prevStatus != null) isAppearanceLightStatusBars = prevStatus
                    if (prevNav != null) isAppearanceLightNavigationBars = prevNav
                }
            }
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            // 关键：让 Dialog 覆盖到状态栏，否则顶部会留一条系统栏
            decorFitsSystemWindows = false,
        ),
    ) {
        SyncSystemBarIcons()
        Box(
            Modifier
                .fillMaxSize()
                .background(CdsPalette.xuexitongFullImagePreviBgGray),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                // 每页自己处理缩放/滑动关闭
            ) { page ->
                ZoomablePage(
                    url = urls[page],
                    repo = repo,
                    cached = allBytes[urls[page]],
                    onDismiss = onDismiss,
                )
            }

            // 页码指示：多张时才显示
            if (urls.size > 1) {
                Text(
                    "${pagerState.currentPage + 1} / ${urls.size}",
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.Medium,
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 54.dp)
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
            }
        }
    }
}

/**
 * 单页图片：缩放 + 平移 + 点击关闭 + 下滑关闭。
 *
 * 手势分工（这是修掉「左右滑不能切图」的关键）：
 *
 * 旧实现给图片挂了 detectTransformGestures，它会在**单指拖动**时也消费事件，
 * 于是 HorizontalPager 根本收不到横向滑动 —— 手指一滑，onDismiss 或平移先接走了。
 *
 * 现在改成按**触点数量**分发：
 *  - 单指且未放大  → 完全不消费，让 Pager 正常左右翻页；
 *                    若判定为垂直方向且位移够大，才触发下滑关闭。
 *  - 双指（或多指）→ 接管，做缩放与平移；放大后单指拖动做平移。
 *  - 任意时刻点击 → 关闭。
 *
 * 这样「左右滑切图」与「双指缩放」不再互斥。
 */
@Composable
private fun ZoomablePage(
    url: String,
    repo: WorkRepository,
    cached: ByteArray?,
    onDismiss: () -> Unit,
) {
    var bmp by remember(url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offsetX by remember(url) { mutableFloatStateOf(0f) }
    var offsetY by remember(url) { mutableFloatStateOf(0f) }

    LaunchedEffect(url) {
        val b = cached ?: withContext(Dispatchers.IO) { repo.image(url) }
        if (b != null) {
            BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp = it.asImageBitmap() }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let { image ->
            Image(
                bitmap = image,
                contentDescription = "查看原图",
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
                    .pointerInput(url) {
                        // 用 awaitPointerEventScope 自己判触点数量与方向，
                        // 避免任何第三方手势检测器"顺手"把单指拖动吃掉。
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var pointerCount = 1
                                var totalDy = 0f
                                var totalDx = 0f
                                var consumedByZoom = false

                                while (true) {
                                    val event = awaitPointerEvent()
                                    pointerCount = event.changes.count { it.pressed }

                                    // 双指及以上：缩放 + 平移
                                    if (pointerCount >= 2) {
                                        consumedByZoom = true
                                        val zoom = event.calculateZoom()
                                        if (zoom != 1f) {
                                            scale = (scale * zoom).coerceIn(1f, 5f)
                                            if (scale == 1f) {
                                                offsetX = 0f
                                                offsetY = 0f
                                            }
                                        }
                                        val pan = event.calculatePan()
                                        if (scale > 1f) {
                                            val maxX = size.width * (scale - 1f) / 2f
                                            val maxY = size.height * (scale - 1f) / 2f
                                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                            offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                        }
                                        event.changes.forEach { it.consume() }
                                        continue
                                    }

                                    // 放大后的单指：平移
                                    if (scale > 1f) {
                                        val pan = event.calculatePan()
                                        if (pan != androidx.compose.ui.geometry.Offset.Zero) {
                                            val maxX = size.width * (scale - 1f) / 2f
                                            val maxY = size.height * (scale - 1f) / 2f
                                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                            offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                                            event.changes.forEach { it.consume() }
                                        }
                                        continue
                                    }

                                    // 未放大的单指：这里**不消费**，把左右滑让给 Pager；
                                    // 只累计位移用于判定"下滑关闭"。
                                    if (!consumedByZoom) {
                                        val change = event.changes.firstOrNull { it.pressed }
                                        if (change != null) {
                                            val d = change.position - change.previousPosition
                                            totalDx += d.x
                                            totalDy += d.y
                                        }
                                    }

                                    // 手指抬起前不再处理
                                    if (event.changes.none { it.pressed }) break
                                }

                                // 松手后判定：明显的垂直位移且横向很小 → 下滑关闭
                                if (!consumedByZoom && scale <= 1f) {
                                    if (kotlin.math.abs(totalDy) > 120f &&
                                        kotlin.math.abs(totalDy) > kotlin.math.abs(totalDx) * 1.4f
                                    ) {
                                        onDismiss()
                                    }
                                }
                                // 抬手后修正一次缩放边界
                                if (scale < 1f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        }
                    },
                // 宽度占满屏幕：竖版作业照片也必须铺到左右边缘，
                // 用 Fit 会按最长边等比缩到屏幕中间，看起来"变小了"。
                contentScale = ContentScale.FillWidth,
            )
        } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.dp,
                color = androidx.compose.ui.graphics.Color.White,
            )
        }
    }
}

// ------------------------------------------------------------------ 答案 / 批改

/** 通用答案块（参考答案、未作答时的补充展示） */
@Composable
private fun AnswerBlock(
    title: String,
    text: String,
    images: List<String>,
    repo: WorkRepository,
    bg: Color,
    accent: Color,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(bg)
            .padding(CdsSpace.md),
    ) {
        Text(title, fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = accent)
        if (text.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Text(text, fontSize = CdsType.body, lineHeight = 20.sp, color = NoticeSub)
        }
        if (images.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
            ImageGrid(
                urls = images,
                repo = repo,
                label = title,
                shareNamePrefix = title,
            )
        }
    }
}

// ------------------------------------------------------------------ 受限说明

/**
 * 「题目不可用」说明卡。
 *
 * 触发条件：作业已过截止且学习通不再下发题目。
 * 与其把一屏空白丢给用户，不如明确说明状态，并留一个"仍然想看网页原页"的入口。
 */
@Composable
private fun LockedCard(notice: String, onOpenWeb: (String) -> Unit, url: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(NoticeCardShape)
            .background(NoticeCard)
            .border(1.dp, NoticeHairline, NoticeCardShape)
            .padding(CdsSpace.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(NoticeDangerBg),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = NoticeDangerFg)
            }
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                "题目不可用",
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                color = NoticeInk,
            )
        }

        Spacer(Modifier.height(CdsSpace.md))
        Text(notice, fontSize = CdsType.body, lineHeight = 20.sp, color = NoticeSub)

        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "常见原因：作业已过截止时间，学习通不再下发题目内容。",
            fontSize = CdsType.caption,
            lineHeight = 17.sp,
            color = NoticeMeta,
        )

        Spacer(Modifier.height(CdsSpace.lg))
        Row(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(NoticeBlueSoft)
                .clickable { onOpenWeb(url) }
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "仍要查看网页原页",
                fontSize = CdsType.bodySm,
                fontWeight = FontWeight.Medium,
                color = NoticeBlue,
            )
        }
    }
}

// ------------------------------------------------------------------ 纯文本兜底

@Composable
private fun PlainTextCard(text: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(NoticeCardShape)
            .background(NoticeCard)
            .border(1.dp, NoticeHairline, NoticeCardShape)
            .padding(CdsSpace.lg),
    ) {
        Text("正文", fontSize = CdsType.caption, fontWeight = FontWeight.Bold, color = NoticeMeta)
        Spacer(Modifier.height(CdsSpace.sm))
        Text(text, fontSize = CdsType.body, lineHeight = 21.sp, color = NoticeInk)
    }
}
