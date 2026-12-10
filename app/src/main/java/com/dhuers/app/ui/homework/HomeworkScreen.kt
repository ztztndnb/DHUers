package com.dhuers.app.ui.homework

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.xuexitong.homework.HomeworkError
import com.dhuers.app.data.xuexitong.homework.HomeworkItem
import com.dhuers.app.data.xuexitong.homework.HomeworkSummary
import com.dhuers.app.ui.common.emilEnter
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.common.rememberEmilEnter
import com.dhuers.app.ui.theme.cds.CdsButton
import com.dhuers.app.ui.theme.cds.CdsButtonSize
import com.dhuers.app.ui.theme.cds.CdsButtonVariant
import com.dhuers.app.ui.theme.cds.CdsCard
import com.dhuers.app.ui.theme.cds.CdsDotMode
import com.dhuers.app.ui.theme.cds.CdsElevation
import com.dhuers.app.ui.theme.cds.CdsEmptyState
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsLayout
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsReduceMotion
import com.dhuers.app.ui.theme.cds.CdsShadow
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsStatusDot
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.orInstant
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 作业列表页（CDS 视觉规范 + EmilMotion 手感）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkScreen(
    state: HomeworkUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenItem: (HomeworkItem) -> Unit,
    onConsumeFocus: () -> Unit,
    onClearCooling: () -> Unit = {},
    onLoadCaptcha: () -> Unit = {},
    onSubmitCaptcha: (String) -> Unit = {},
    onDismissCaptcha: () -> Unit = {},
    onDismissBanner: () -> Unit = {},
    onConsumeToast: () -> Unit = {},
    /** 列表滚动状态由调用方持有：从详情返回时不会跳回首页。 */
    listState: LazyListState = rememberLazyListState(),
) {
    val toast = state.toast
    var highlightKey by remember { mutableStateOf<String?>(null) }
    var codeInput by remember { mutableStateOf("") }
    // 0=全部 1=今天 2=已完成 3=已截止
    var filter by rememberSaveable { mutableStateOf(0) }
    var showDone by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(filter) { if (filter == 2) showDone = true }

    LaunchedEffect(state.focusKey, state.items.size) {
        val key = state.focusKey ?: return@LaunchedEffect
        if (state.items.isEmpty()) return@LaunchedEffect
        val index = state.items.indexOfFirst { it.key == key || it.workId == key }
        if (index >= 0) {
            filter = 0
            if (state.items[index].isDone) showDone = true
            listState.animateScrollToItem((index + 4).coerceAtLeast(0))
            highlightKey = state.items[index].key
            delay(2000)
            highlightKey = null
        }
        onConsumeFocus()
    }

    LaunchedEffect(state.captcha?.imgUrl) {
        if (state.captcha != null && state.captchaImage == null) onLoadCaptcha()
    }

    Box(Modifier.fillMaxSize().background(HwColor.bg)) {
        Column(Modifier.fillMaxSize()) {
            HomeworkNavBar(
                title = "作业",
                onBack = onBack,
                onRefresh = onRefresh,
                refreshing = state.refreshing,
                onClearCooling = onClearCooling,
            )

            // 9010 验证码区块（独立在顶部，任何阶段都能解）
            AnimatedVisibility(
                visible = state.captcha != null && !state.captchaDismissed,
                enter = expandVertically(CdsMotion.sheet<androidx.compose.ui.unit.IntSize>().orInstant()) +
                    fadeIn(CdsMotion.base<Float>().orInstant()),
                exit = shrinkVertically(CdsMotion.snap<androidx.compose.ui.unit.IntSize>().orInstant()) +
                    fadeOut(CdsMotion.snap<Float>().orInstant()),
            ) {
                val challenge = state.captcha
                if (challenge != null) {
                    Column(Modifier.padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.sm)) {
                        CaptchaBlock(
                            onDismiss = onDismissCaptcha,
                            image = state.captchaImage,
                            busy = state.captchaBusy,
                            code = codeInput,
                            onCodeChange = { codeInput = it },
                            onReload = onLoadCaptcha,
                            onSubmit = { onSubmitCaptcha(codeInput) },
                        )
                        if (challenge.imgUrl.isBlank()) {
                            Text(
                                "（这个页面没有给出验证码图片地址）",
                                color = HwColor.muted,
                                fontSize = CdsType.caption,
                                modifier = Modifier.padding(top = CdsSpace.xs),
                            )
                        }
                    }
                }
            }

            Crossfade(
                targetState = state.phase,
                animationSpec = CdsMotion.base<Float>().orInstant(),
                label = "hw-phase",
                modifier = Modifier.weight(1f),
            ) { phase ->
                when (phase) {
                    HomeworkUiState.Phase.LOADING -> LoadingSkeleton()
                    HomeworkUiState.Phase.EMPTY -> EmptyCard(
                        title = "暂无作业",
                        subtitle = "学习通里的作业、测验会汇总到这里",
                        onRefresh = onRefresh,
                    )
                    HomeworkUiState.Phase.ERROR -> ErrorCard(
                        icon = CdsIcons.ErrorOutline,
                        title = "加载失败",
                        message = state.snapshot.message.ifBlank { "获取作业列表失败" },
                        detail = state.snapshot.detail,
                        onRetry = onRefresh,
                    )
                    HomeworkUiState.Phase.OFFLINE -> ErrorCard(
                        icon = CdsIcons.CloudOff,
                        title = "网络不通",
                        message = "当前无法连接学习通",
                        detail = "检查网络连接后重试",
                        onRetry = onRefresh,
                    )
                    HomeworkUiState.Phase.READY -> PullToRefreshBox(
                        isRefreshing = state.refreshing,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val visible = state.items.filter { item ->
                            when (filter) {
                                1 -> !item.isDone && !item.isClosed && item.leftMinutes in 1..(24 * 60)
                                2 -> item.isDone
                                3 -> !item.isDone && (item.isClosed || item.leftMinutes == 0)
                                else -> true
                            }
                        }

                        fun byLeft(rows: List<HomeworkItem>) = rows.sortedWith(
                            compareBy({ it.leftMinutes }, { it.name }),
                        )

                        // 分组口径：「本周内」放宽到 14 天与小程序对齐
                        val weekGroup = byLeft(visible.filter {
                            !it.isDone && !it.isClosed && it.leftMinutes in 1..(14 * 24 * 60)
                        })
                        val laterGroup = byLeft(visible.filter {
                            !it.isDone && !it.isClosed && it.leftMinutes > 14 * 24 * 60
                        })
                        val expiredGroup = visible.filter {
                            !it.isDone && (it.isClosed || it.leftMinutes == 0)
                        }
                        val doneGroup = visible.filter { it.isDone }

                        val nearestItem = state.items
                            .filter { !it.isDone && !it.isClosed && it.leftMinutes > 0 }
                            .minByOrNull { it.leftMinutes }

                        val filterItems = listOf(
                            HwSegmentItem("全部", CdsIcons.Apps),
                            HwSegmentItem("今天", CdsIcons.WbTwilight),
                            HwSegmentItem("已完成", CdsIcons.CheckCircle),
                            HwSegmentItem("已截止", CdsIcons.EventBusy),
                        )

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = CdsLayout.gutter,
                                end = CdsLayout.gutter,
                                top = CdsSpace.md,
                                bottom = 40.dp,
                            ),
                        ) {
                            // ① 账号信息行
                            item(key = "account") {
                                val enter = rememberEmilEnter(0, "hw-head")
                                AccountLine(
                                    phone = state.accountPhone,
                                    school = state.accountSchool,
                                    modifier = Modifier.emilEnter(enter),
                                )
                            }

                            // ② 今日概览大数字
                            item(key = "headline") {
                                val enter = rememberEmilEnter(1, "hw-head")
                                HeadlineBlock(
                                    todo = state.snapshot.summary.todoCount,
                                    fetchedAt = state.snapshot.fetchedAt,
                                    courses = state.snapshot.summary.courseCount,
                                    modifier = Modifier.emilEnter(enter),
                                )
                            }

                            // ③ 三格统计卡
                            item(key = "stats") {
                                val enter = rememberEmilEnter(2, "hw-head")
                                StatRow(
                                    summary = state.snapshot.summary,
                                    modifier = Modifier.emilEnter(enter),
                                )
                            }

                            // ④ 品牌深蓝焦点卡（最近截止）
                            if (nearestItem != null) {
                                item(key = "near") {
                                    val enter = rememberEmilEnter(3, "hw-head")
                                    NearCard(
                                        item = nearestItem,
                                        summary = state.snapshot.summary,
                                        modifier = Modifier.emilEnter(enter),
                                        onClick = { onOpenItem(nearestItem) },
                                    )
                                }
                            }

                            // 筛选弹簧胶囊条
                            item(key = "tabs") {
                                HwSegmentedFilter(
                                    items = filterItems,
                                    selectedIndex = filter,
                                    onSelect = { filter = it },
                                    modifier = Modifier.padding(top = CdsSpace.lg),
                                )
                            }

                            if (state.message != null && !state.bannerDismissed &&
                                state.snapshot.error != HomeworkError.NONE
                            ) {
                                item(key = "msg") {
                                    HwMessageBanner(
                                        text = state.message,
                                        icon = CdsIcons.Warning,
                                        fg = HwColor.warning,
                                        bg = HwColor.warningSoft,
                                        borderColor = HwColor.warning.copy(alpha = 0.28f),
                                        onDismiss = onDismissBanner,
                                        modifier = Modifier.padding(top = CdsSpace.md),
                                    )
                                }
                            }

                            if (visible.isEmpty()) {
                                item(key = "empty-filter") {
                                    EmptyFilterCard(
                                        title = when (filter) {
                                            1 -> "今天没有截止的作业"
                                            2 -> "还没有已完成的作业"
                                            3 -> "没有已截止的作业"
                                            else -> "暂无作业"
                                        },
                                        subtitle = "换个筛选条件看看，或下拉刷新同步",
                                    )
                                }
                            }

                            fun section(rows: List<HomeworkItem>, title: String, icon: ImageVector) {
                                if (rows.isEmpty()) return
                                item(key = "head-$title") {
                                    GroupHead(title = title, count = rows.size, icon = icon)
                                }
                                itemsIndexed(rows, key = { _, item -> item.key }) { idx, item ->
                                    val enter = rememberEmilEnter(idx.coerceAtMost(8), "sec-$filter-$title")
                                    HwCard(
                                        item = item,
                                        highlighted = highlightKey == item.key,
                                        modifier = Modifier
                                            .animateItem()
                                            .emilEnter(enter),
                                        onClick = { onOpenItem(item) },
                                    )
                                }
                            }

                            when (filter) {
                                1 -> section(weekGroup, "今天截止", CdsIcons.WbTwilight)
                                2 -> section(doneGroup, "已完成", CdsIcons.CheckCircle)
                                3 -> section(expiredGroup, "已截止", CdsIcons.EventBusy)
                                else -> {
                                    section(weekGroup, "本周内", CdsIcons.Schedule)
                                    section(laterGroup, "更晚", CdsIcons.Today)
                                    section(expiredGroup, "已截止", CdsIcons.EventBusy)
                                    if (doneGroup.isNotEmpty()) {
                                        item(key = "head-done") {
                                            DoneToggleRow(
                                                count = doneGroup.size,
                                                expanded = showDone,
                                                onClick = { showDone = !showDone },
                                            )
                                        }
                                        item(key = "done-collapsible") {
                                            androidx.compose.animation.AnimatedVisibility(
                                                visible = showDone,
                                                enter = expandVertically(
                                                    CdsMotion.sheet<androidx.compose.ui.unit.IntSize>().orInstant(),
                                                ) + fadeIn(CdsMotion.base<Float>().orInstant()),
                                                exit = shrinkVertically(
                                                    CdsMotion.snap<androidx.compose.ui.unit.IntSize>().orInstant(),
                                                ) + fadeOut(CdsMotion.snap<Float>().orInstant()),
                                            ) {
                                                Column {
                                                    doneGroup.forEachIndexed { idx, item ->
                                                        val enter = rememberEmilEnter(
                                                            idx.coerceAtMost(6),
                                                            "done-expand",
                                                        )
                                                        HwCard(
                                                            item = item,
                                                            highlighted = highlightKey == item.key,
                                                            modifier = Modifier.emilEnter(enter),
                                                            onClick = { onOpenItem(item) },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部悬浮 Toast
        AnimatedVisibility(
            visible = toast != null,
            enter = slideInVertically(CdsMotion.pop<androidx.compose.ui.unit.IntOffset>().orInstant()) { it / 2 } +
                fadeIn(CdsMotion.snap<Float>().orInstant()),
            exit = slideOutVertically(CdsMotion.snap<androidx.compose.ui.unit.IntOffset>().orInstant()) { it / 2 } +
                fadeOut(CdsMotion.snap<Float>().orInstant()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            val currentToast = toast.orEmpty()
            LaunchedEffect(toast) {
                if (toast != null) {
                    delay(2000)
                    onConsumeToast()
                }
            }
            val toastShape = CdsRadius.shapePill
            Row(
                Modifier
                    .then(CdsShadow.popover(toastShape))
                    .clip(toastShape)
                    .background(HwColor.elevated)
                    .border(0.5.dp, HwColor.hairline, toastShape)
                    .padding(horizontal = CdsSpace.lg, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (currentToast.contains("缓存")) CdsIcons.Info else CdsIcons.CheckCircle,
                    contentDescription = null,
                    tint = if (currentToast.contains("缓存")) HwColor.warning else HwColor.success,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    currentToast,
                    color = HwColor.ink,
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun HomeworkNavBar(
    title: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    refreshing: Boolean,
    onClearCooling: () -> Unit,
) {
    val spinTransition = rememberInfiniteTransition(label = "hw-refresh-spin")
    val angle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
        ),
        label = "hw-refresh-angle",
    )
    val iconRotation = if (refreshing && CdsReduceMotion.enabled) angle else 0f

    HwTopBar(title = title, onBack = onBack) {
        Row(
            Modifier
                .clip(CdsRadius.shapePill)
                .background(if (refreshing) HwColor.fillSubtle else HwColor.brandSoft)
                .emilTap(
                    enabled = !refreshing,
                    onTap = onRefresh,
                    onLongPress = onClearCooling,
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = CdsIcons.Refresh,
                contentDescription = "刷新",
                tint = if (refreshing) HwColor.muted else HwColor.brandOnSoft,
                modifier = Modifier
                    .size(15.dp)
                    .rotate(iconRotation),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                if (refreshing) "同步中" else "刷新",
                color = if (refreshing) HwColor.muted else HwColor.brandOnSoft,
                fontSize = CdsType.label,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun AccountLine(
    phone: String,
    school: String,
    modifier: Modifier = Modifier,
) {
    if (phone.isBlank() && school.isBlank()) return
    val sub = listOfNotNull(
        phone.takeIf { it.isNotBlank() },
        school.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val shape = CdsRadius.shapeXl
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = CdsSpace.md)
            .then(CdsShadow.sm(shape))
            .clip(shape)
            .background(HwColor.card)
            .cdsTopHighlight()
            .border(0.5.dp, HwColor.hairline, shape)
            .padding(horizontal = CdsSpace.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CdsRadius.shapeLg)
                .background(HwColor.brandSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = CdsIcons.School,
                contentDescription = null,
                tint = HwColor.brandInk,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            sub,
            color = HwColor.ink,
            fontSize = CdsType.body,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(CdsSpace.sm))
        CdsStatusDot(
            color = HwColor.success,
            size = 7.dp,
            mode = CdsDotMode.Static,
        )
    }
}

@Composable
private fun HeadlineBlock(
    todo: Int,
    fetchedAt: Long,
    courses: Int,
    modifier: Modifier = Modifier,
) {
    val cal = Calendar.getInstance()
    val week = listOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
    val dateText = "${cal.get(Calendar.MONTH) + 1}月" +
        "${cal.get(Calendar.DAY_OF_MONTH)}日 " +
        week[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]

    Column(modifier.fillMaxWidth().padding(top = CdsSpace.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = CdsIcons.Today,
                contentDescription = null,
                tint = HwColor.brandInk,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                dateText,
                color = HwColor.sub,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "还有",
                color = HwColor.ink,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 3.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                todo.toString(),
                color = if (todo > 0) HwColor.brandInk else HwColor.success,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 34.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "个作业没交",
                color = HwColor.ink,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        val time = if (fetchedAt > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(fetchedAt))
        } else ""
        val syncText = buildString {
            if (time.isNotBlank()) append("上次同步 ").append(time)
            if (courses > 0) {
                if (isNotEmpty()) append(" · ")
                append(courses).append(" 门课程")
            }
        }
        if (syncText.isNotBlank()) {
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = CdsIcons.Sync,
                    contentDescription = null,
                    tint = HwColor.muted,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    syncText,
                    color = HwColor.muted,
                    fontSize = CdsType.bodySm,
                )
            }
        }
    }
}

@Composable
private fun StatRow(
    summary: HomeworkSummary,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = CdsSpace.md),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatCell(
            label = "未交",
            value = summary.todoCount,
            color = HwColor.danger,
            icon = CdsIcons.EditNote,
            modifier = Modifier.weight(1f),
        )
        StatCell(
            label = "今天",
            value = summary.todayCount,
            color = HwColor.warning,
            icon = CdsIcons.WbTwilight,
            modifier = Modifier.weight(1f),
        )
        StatCell(
            label = "已交",
            value = summary.doneCount,
            color = HwColor.success,
            icon = CdsIcons.CheckCircle,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatCell(
    label: String,
    value: Int,
    color: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val shape = CdsRadius.shapeXl
    Column(
        modifier
            .then(CdsShadow.sm(shape))
            .clip(shape)
            .background(HwColor.card)
            .cdsTopHighlight()
            .border(0.5.dp, HwColor.hairline, shape)
            .padding(horizontal = CdsSpace.md, vertical = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                label,
                color = HwColor.muted,
                fontSize = CdsType.caption,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (value == 0) HwColor.faint else color,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            value.toString(),
            color = if (value == 0) HwColor.faint else color,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/** 最近截止焦点卡：品牌深蓝渐变 + 等宽倒计时 + 胶囊行动按钮。 */
@Composable
private fun NearCard(
    item: HomeworkItem,
    summary: HomeworkSummary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val (num, unit) = when {
        item.leftMinutes >= Int.MAX_VALUE / 2 -> "—" to "未限期"
        item.leftMinutes >= 24 * 60 -> ((item.leftMinutes + 1439) / 1440).toString() to "天后"
        else -> ((item.leftMinutes + 59) / 60).coerceAtLeast(1).toString() to "小时后"
    }
    val urgent = item.leftMinutes <= 24 * 60
    val shape = CdsRadius.shapeXxl

    Column(
        modifier
            .fillMaxWidth()
            .padding(top = CdsSpace.md)
            .then(CdsShadow.md(shape))
            .clip(shape)
            .background(HwColor.heroGradient)
            .border(0.5.dp, Color.White.copy(alpha = 0.20f), shape)
            .emilTap(onTap = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = CdsIcons.Schedule,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.80f),
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                "最近截止",
                color = Color.White.copy(alpha = 0.80f),
                fontSize = CdsType.caption,
                fontWeight = FontWeight.Medium,
            )
            if (urgent) {
                Spacer(Modifier.width(8.dp))
                CdsStatusDot(
                    color = Color(0xFFFCD34D),
                    size = 6.dp,
                    mode = CdsDotMode.Pulse,
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                num,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 36.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                unit,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = CdsType.title,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }

        Spacer(Modifier.height(8.dp))

        Text(
            item.name,
            color = Color.White,
            fontSize = CdsType.titleLg,
            fontWeight = FontWeight.Bold,
            lineHeight = 23.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = CdsIcons.School,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.70f),
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                item.courseName.ifBlank { "${summary.courseCount} 门课程" },
                color = Color.White.copy(alpha = 0.78f),
                fontSize = CdsType.bodySm,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Row(
                Modifier
                    .clip(CdsRadius.shapePill)
                    .background(Color.White.copy(alpha = 0.18f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.25f), CdsRadius.shapePill)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "去完成",
                    color = Color.White,
                    fontSize = CdsType.label,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = CdsIcons.AutoMirroredArrowForward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun GroupHead(
    title: String,
    count: Int,
    icon: ImageVector,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = CdsSpace.lg, bottom = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = HwColor.sub,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            color = HwColor.sub,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "$count",
            color = HwColor.muted,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun DoneToggleRow(
    count: Int,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val arrowRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = CdsMotion.base<Float>().orInstant(),
        label = "hw-done-arrow",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = CdsSpace.lg, bottom = CdsSpace.sm)
            .clip(CdsRadius.shapeLg)
            .emilTap(onTap = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = CdsIcons.CheckCircle,
            contentDescription = null,
            tint = HwColor.success,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "已交 / 已完成",
            color = HwColor.sub,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "$count",
            color = HwColor.muted,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.weight(1f))
        Text(
            if (expanded) "收起" else "展开",
            color = HwColor.brandInk,
            fontSize = CdsType.label,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = CdsIcons.ExpandMore,
            contentDescription = null,
            tint = HwColor.brandInk,
            modifier = Modifier
                .size(16.dp)
                .rotate(arrowRot),
        )
    }
}

/**
 * 作业卡片（A2 方案）：
 * CDS 卡片材质 + 左侧圆润状态色条 + 天数/图标块 + 课程淡色胶囊 + 右侧状态图标标签。
 */
@Composable
private fun HwCard(
    item: HomeworkItem,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val barColor = when {
        item.isDone -> HwColor.success
        item.isClosed -> HwColor.danger
        item.leftMinutes <= 24 * 60 -> HwColor.danger
        else -> HwColor.warning
    }
    val cardBg by animateColorAsState(
        targetValue = if (highlighted) HwColor.brandSoft else HwColor.card,
        animationSpec = CdsMotion.base<Color>().orInstant(),
        label = "hw-card-bg",
    )
    val cardBorder by animateColorAsState(
        targetValue = if (highlighted) HwColor.brandBorder else HwColor.hairline,
        animationSpec = CdsMotion.base<Color>().orInstant(),
        label = "hw-card-bd",
    )
    val shape = CdsRadius.shapeXl

    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .then(CdsShadow.sm(shape))
            .clip(shape)
            .background(cardBg)
            .cdsTopHighlight()
            .border(if (highlighted) 1.dp else 0.5.dp, cardBorder, shape)
            .emilTap(onTap = onClick)
            .height(IntrinsicSize.Min)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧圆润状态色条
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .heightIn(min = 38.dp)
                .clip(CdsRadius.shapePill)
                .background(barColor),
        )

        Spacer(Modifier.width(10.dp))

        // 天数 / 状态图标块
        Column(
            Modifier.width(48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                item.isDone -> {
                    Icon(
                        imageVector = CdsIcons.CheckCircle,
                        contentDescription = "已交",
                        tint = HwColor.success,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("已交", color = HwColor.muted, fontSize = CdsType.caption)
                }
                item.isClosed -> {
                    Icon(
                        imageVector = CdsIcons.EventBusy,
                        contentDescription = "已截止",
                        tint = HwColor.danger,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("已截止", color = HwColor.muted, fontSize = CdsType.caption)
                }
                else -> {
                    val (num, unit, color) = dayNumberBlock(item)
                    Text(
                        num,
                        color = color,
                        fontSize = if (num.length > 2) 18.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 24.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    if (unit.isNotBlank()) {
                        Text(
                            unit,
                            color = HwColor.muted,
                            fontSize = CdsType.caption,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        // 标题 + 课程胶囊 + 剩余时间 + 右侧状态标签
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = HwColor.ink,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HwCourseTag(
                    text = item.courseName.ifBlank { "未知课程" },
                    isDone = item.isDone,
                    // 状态徽章移到了这一行外面：课程胶囊和剩余时间不再和它抢宽度
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.leftText.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        item.leftText,
                        color = HwColor.muted,
                        fontSize = CdsType.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))
        HwStateBadge(item)
    }
}

@Composable
private fun HwCourseTag(
    text: String,
    isDone: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg = if (isDone) HwColor.fillSubtle else HwColor.brandSoft
    val fg = if (isDone) HwColor.sub else HwColor.brandOnSoft
    Box(
        modifier
            .heightIn(min = 22.dp)
            .clip(CdsRadius.shapePill)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = CdsType.caption,
            fontWeight = FontWeight.Medium,
            // 课程名常常比胶囊宽：给两行，别一上来就截断
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HwStateBadge(item: HomeworkItem) {
    val (label, color, dotMode) = when {
        item.isDone -> Triple("已完成", HwColor.success, null)
        item.isClosed -> Triple("已截止", HwColor.muted, null)
        item.leftMinutes <= 24 * 60 -> Triple(
            item.statusText.ifBlank { "即将截止" },
            HwColor.danger,
            CdsDotMode.Pulse,
        )
        else -> Triple(
            item.statusText.ifBlank { "未提交" },
            HwColor.sub,
            CdsDotMode.Static,
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (item.isDone) {
            Icon(
                imageVector = CdsIcons.Check,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(3.dp))
        } else if (dotMode != null) {
            CdsStatusDot(
                color = if (item.leftMinutes <= 24 * 60) HwColor.danger else HwColor.warning,
                size = 6.dp,
                mode = dotMode,
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            color = color,
            fontSize = CdsType.caption,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun dayNumberBlock(item: HomeworkItem): Triple<String, String, Color> = when {
    item.leftMinutes == Int.MAX_VALUE -> Triple("?", "未知", HwColor.faint)
    item.leftMinutes <= 0 -> Triple("0", "已到期", HwColor.danger)
    item.leftMinutes < 60 -> Triple(item.leftMinutes.toString(), "分钟", HwColor.danger)
    item.leftMinutes < 24 * 60 -> Triple(((item.leftMinutes + 59) / 60).toString(), "小时", HwColor.warning)
    else -> Triple(((item.leftMinutes + 1439) / 1440).toString(), "天", HwColor.ink)
}

@Composable
private fun EmptyFilterCard(title: String, subtitle: String) {
    CdsCard(
        modifier = Modifier.fillMaxWidth().padding(top = CdsSpace.lg),
        elevation = CdsElevation.S2,
        padding = CdsSpace.md,
    ) {
        CdsEmptyState(
            title = title,
            subtitle = subtitle,
        )
    }
}

/** 9010 验证码区块：CDS 卡片 + 矢量图标。 */
@Composable
internal fun CaptchaBlock(
    image: ByteArray?,
    busy: Boolean,
    code: String,
    onCodeChange: (String) -> Unit,
    onReload: () -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit = {},
    hint: String = "",
    hintIsError: Boolean = false,
) {
    CdsCard(
        modifier = Modifier.fillMaxWidth().padding(bottom = CdsSpace.sm),
        elevation = CdsElevation.S2,
        padding = CdsLayout.cardPadding,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CdsRadius.shapeLg)
                    .background(HwColor.brandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CdsIcons.Security,
                    contentDescription = null,
                    tint = HwColor.brandInk,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "超星要求输入验证码",
                color = HwColor.ink,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Row(
                Modifier
                    .clip(CdsRadius.shapePill)
                    .emilTap(onTap = onDismiss)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = CdsIcons.Close,
                    contentDescription = "忽略",
                    tint = HwColor.muted,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text("忽略", color = HwColor.muted, fontSize = CdsType.bodySm)
            }
        }
        Text(
            "过掉这一次，后面一小时就不会再被打断",
            color = HwColor.muted,
            fontSize = CdsType.bodySm,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(CdsSpace.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val imgShape = CdsRadius.shapeLg
            Box(
                Modifier
                    .size(width = 124.dp, height = 46.dp)
                    .clip(imgShape)
                    .background(HwColor.surfaceSubtle)
                    .border(0.5.dp, HwColor.borderStrong, imgShape)
                    .emilTap(onTap = onReload),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = remember(image) {
                    image?.takeIf { it.isNotEmpty() }?.let {
                        runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }
                            .getOrNull()?.asImageBitmap()
                    }
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "验证码",
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = CdsIcons.Refresh,
                            contentDescription = "换一张",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = CdsIcons.Refresh,
                            contentDescription = null,
                            tint = HwColor.muted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (busy) "加载中…" else "点击加载",
                            color = HwColor.muted,
                            fontSize = CdsType.bodySm,
                        )
                    }
                }
            }
            Spacer(Modifier.width(CdsSpace.sm))
            val inputShape = CdsRadius.shapeLg
            Box(
                Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(inputShape)
                    .background(HwColor.surfaceSubtle)
                    .border(0.5.dp, HwColor.borderStrong, inputShape)
                    .padding(horizontal = CdsSpace.md),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (code.isEmpty()) {
                    Text("输入验证码", color = HwColor.faint, fontSize = CdsType.body)
                }
                BasicTextField(
                    value = code,
                    onValueChange = onCodeChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = HwColor.ink,
                        fontSize = CdsType.title,
                    ),
                    cursorBrush = SolidColor(HwColor.brandInk),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(CdsSpace.md))
        CdsButton(
            text = if (busy) "提交中…" else "提交验证",
            onClick = onSubmit,
            enabled = !busy && code.isNotBlank(),
            loading = busy,
            icon = CdsIcons.CheckCircle,
            size = CdsButtonSize.LG,
            variant = CdsButtonVariant.Primary,
            modifier = Modifier.fillMaxWidth(),
        )
        if (hint.isNotBlank()) {
            Text(
                hint,
                color = if (hintIsError) HwColor.danger else HwColor.success,
                fontSize = CdsType.bodySm,
                modifier = Modifier.padding(top = CdsSpace.sm),
            )
        }
    }
}

@Composable
private fun EmptyCard(
    title: String,
    subtitle: String,
    onRefresh: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().padding(CdsLayout.gutter),
        contentAlignment = Alignment.Center,
    ) {
        CdsCard(elevation = CdsElevation.S2, padding = CdsSpace.md) {
            CdsEmptyState(
                title = title,
                subtitle = subtitle,
                action = {
                    CdsButton(
                        text = "刷新看看",
                        onClick = onRefresh,
                        icon = CdsIcons.Refresh,
                        variant = CdsButtonVariant.Secondary,
                    )
                },
            )
        }
    }
}

@Composable
private fun ErrorCard(
    icon: ImageVector,
    title: String,
    message: String,
    detail: String,
    onRetry: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().padding(CdsLayout.gutter),
        contentAlignment = Alignment.Center,
    ) {
        CdsCard(
            modifier = Modifier.fillMaxWidth(),
            elevation = CdsElevation.S2,
            padding = CdsSpace.xl,
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(HwColor.dangerSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = HwColor.danger,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.height(CdsSpace.md))
                Text(
                    title,
                    color = HwColor.ink,
                    fontSize = CdsType.titleLg,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    message,
                    color = HwColor.sub,
                    fontSize = CdsType.body,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = CdsSpace.xs),
                )
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        color = HwColor.muted,
                        fontSize = CdsType.bodySm,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = CdsSpace.xs),
                    )
                }
                Spacer(Modifier.height(CdsSpace.lg))
                CdsButton(
                    text = "重试",
                    onClick = onRetry,
                    icon = CdsIcons.Refresh,
                    size = CdsButtonSize.LG,
                    variant = CdsButtonVariant.Primary,
                )
            }
        }
    }
}

/** 列表骨架屏：贴合四段顶部 + 卡片流高度，避免加载完成时跳动。 */
@Composable
private fun LoadingSkeleton() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.md),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HwShimmerBox(Modifier.fillMaxWidth().height(48.dp), shape = CdsRadius.shapeXl)
        HwShimmerBox(Modifier.width(160.dp).height(18.dp), shape = CdsRadius.shapeMd)
        HwShimmerBox(Modifier.width(220.dp).height(34.dp), shape = CdsRadius.shapeMd)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            repeat(3) {
                HwShimmerBox(Modifier.weight(1f).height(68.dp), shape = CdsRadius.shapeXl)
            }
        }
        HwShimmerBox(Modifier.fillMaxWidth().height(144.dp), shape = CdsRadius.shapeXxl)
        HwShimmerBox(Modifier.fillMaxWidth().height(42.dp), shape = CdsRadius.shapeXl)
        repeat(3) {
            HwShimmerBox(Modifier.fillMaxWidth().height(76.dp), shape = CdsRadius.shapeXl)
        }
    }
}
