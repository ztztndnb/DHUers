package com.dhuers.app.ui.homework

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.xuexitong.homework.HomeworkAnswerHtml
import com.dhuers.app.data.xuexitong.homework.HomeworkDetail
import com.dhuers.app.data.xuexitong.homework.HomeworkQuestion
import com.dhuers.app.data.xuexitong.homework.QuestionKind
import com.dhuers.app.data.xuexitong.homework.QuestionOption
import com.dhuers.app.ui.common.AppAlertDialog
import com.dhuers.app.ui.common.emilEnter
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.common.rememberEmilEnter
import com.dhuers.app.ui.theme.cds.CdsButton
import com.dhuers.app.ui.theme.cds.CdsButtonSize
import com.dhuers.app.ui.theme.cds.CdsButtonVariant
import com.dhuers.app.ui.theme.cds.CdsCard
import com.dhuers.app.ui.theme.cds.CdsDotMode
import com.dhuers.app.ui.theme.cds.CdsElevation
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsLayout
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsShadow
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsStatusDot
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.orInstant
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime

/**
 * 作业详情 / 作答页（CDS 视觉规范 + EmilMotion 手感）。
 */
@Composable
fun HomeworkDetailScreen(
    detail: HomeworkDetail,
    /** 列表里的剩余时间文案（「剩余329小时20分钟」），没有就空。 */
    leftText: String = "",
    submitting: Boolean,
    message: String?,
    messageIsError: Boolean,
    onBack: () -> Unit,
    onSaveDraft: (Map<String, String>) -> Unit,
    onSubmit: (Map<String, String>) -> Unit,
    onConsumeMessage: () -> Unit,
    onUploadImage: (String, ByteArray) -> Unit = { _, _ -> },
    onOpenAttachment: (String) -> Unit = {},
    attachmentEvent: HomeworkUiState.AttachmentEvent? = null,
    onConsumeAttachment: () -> Unit = {},
    onRedo: () -> Unit = {},
    onUploadFile: (String, ByteArray, String) -> Unit = { _, _, _ -> },
    /** 加载作业图片（答案图），带会话。 */
    imageLoader: suspend (String) -> ByteArray = { ByteArray(0) },
) {
    val ctx = LocalContext.current
    var pickFor by remember { mutableStateOf<String?>(null) }
    var fileFor by remember { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        val qid = fileFor
        if (uri != null && qid != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment.bin"
            val bytes = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) onUploadFile(qid, bytes, name)
        }
        fileFor = null
    }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        val qid = pickFor
        if (uri != null && qid != null) {
            val bytes = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) onUploadImage(qid, bytes)
        }
        pickFor = null
    }

    val answers = remember(detail) {
        mutableStateMapOf<String, String>().apply {
            detail.questions.forEach { q ->
                if (q.existingAnswer.isNotBlank()) put(q.questionId, q.existingAnswer)
            }
        }
    }

    LaunchedEffect(attachmentEvent) {
        val e = attachmentEvent ?: return@LaunchedEffect
        val cur = answers[e.questionId].orEmpty()
        answers[e.questionId] = if (cur.isBlank()) e.html else cur + e.html
        onConsumeAttachment()
    }

    var viewer by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    val questionListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var confirmSubmit by remember { mutableStateOf(false) }
    var sheetExpanded by remember { mutableStateOf(false) }
    var confirmClearQuestion by remember { mutableStateOf<HomeworkQuestion?>(null) }
    val answered = detail.questions.count { q -> q.answeredBy(answers[q.questionId].orEmpty()) }
    val activeQuestionIdx by remember {
        derivedStateOf {
            (questionListState.firstVisibleItemIndex - 1).coerceIn(0, (detail.questions.size - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize().background(HwColor.bg).imePadding()) {
        HwTopBar(
            title = "作业详情",
            onBack = onBack,
        ) {
            if (detail.questions.isNotEmpty()) {
                Row(
                    Modifier
                        .clip(CdsRadius.shapePill)
                        .background(if (sheetExpanded) HwColor.brandFill else HwColor.brandSoft)
                        .emilTap(onTap = { sheetExpanded = !sheetExpanded })
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = CdsIcons.AutoMirroredList,
                        contentDescription = "答题卡",
                        tint = if (sheetExpanded) Color.White else HwColor.brandOnSoft,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "$answered/${detail.questions.size}",
                        color = if (sheetExpanded) Color.White else HwColor.brandOnSoft,
                        fontSize = CdsType.label,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }

        // 顶部状态卡
        StatusCard(detail = detail, answered = answered, leftText = leftText)

        // 横向可滚动题号条 + 可展开多行答题卡（底部腾出空间，只留单层操作栏）
        if (detail.questions.isNotEmpty()) {
            QuestionNavigatorBar(
                questions = detail.questions,
                answers = answers,
                activeIndex = activeQuestionIdx,
                expanded = sheetExpanded,
                onToggleExpand = { sheetExpanded = !sheetExpanded },
                onJump = { idx ->
                    sheetExpanded = false
                    scope.launch { questionListState.animateScrollToItem(idx + 1) }
                },
            )
        }

        AnimatedVisibility(
            visible = message != null,
            enter = expandVertically(CdsMotion.base<androidx.compose.ui.unit.IntSize>().orInstant()) +
                fadeIn(CdsMotion.base<Float>().orInstant()),
            exit = shrinkVertically(CdsMotion.snap<androidx.compose.ui.unit.IntSize>().orInstant()) +
                fadeOut(CdsMotion.snap<Float>().orInstant()),
        ) {
            if (message != null) {
                HwMessageBanner(
                    text = message,
                    icon = if (messageIsError) CdsIcons.ErrorOutline else CdsIcons.CheckCircle,
                    fg = if (messageIsError) HwColor.danger else HwColor.success,
                    bg = if (messageIsError) HwColor.dangerSoft else HwColor.successSoft,
                    borderColor = (if (messageIsError) HwColor.danger else HwColor.success).copy(alpha = 0.25f),
                    onClick = onConsumeMessage,
                    onDismiss = onConsumeMessage,
                    modifier = Modifier.padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.xs),
                )
            }
        }

        if (detail.attachments.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.xs),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                detail.attachments.forEach { att ->
                    val attShape = CdsRadius.shapeLg
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(CdsShadow.sm(attShape))
                            .clip(attShape)
                            .background(HwColor.card)
                            .border(0.5.dp, HwColor.hairline, attShape)
                            .emilTap(
                                enabled = att.href.isNotBlank(),
                                onTap = { if (att.href.isNotBlank()) onOpenAttachment(att.href) },
                            )
                            .padding(horizontal = CdsSpace.md, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = CdsIcons.Description,
                            contentDescription = null,
                            tint = HwColor.brandInk,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(CdsSpace.sm))
                        Text(
                            att.name,
                            color = HwColor.ink,
                            fontSize = CdsType.bodySm,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(CdsSpace.sm))
                        Icon(
                            imageVector = CdsIcons.OpenInBrowser,
                            contentDescription = "打开附件",
                            tint = HwColor.muted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = questionListState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = CdsLayout.gutter,
                end = CdsLayout.gutter,
                top = CdsSpace.sm,
                bottom = CdsSpace.xl,
            ),
        ) {
            item(key = "q-head") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = CdsSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "题目列表",
                        color = HwColor.ink,
                        fontSize = CdsType.title,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "共 ${detail.questions.size} 道",
                        color = HwColor.muted,
                        fontSize = CdsType.bodySm,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
            itemsIndexed(
                detail.questions,
                key = { idx, q -> "q-$idx-${q.questionId}" },
            ) { idx, q ->
                val enter = rememberEmilEnter(idx.coerceAtMost(6), detail.workId)
                QuestionCard(
                    question = q,
                    value = answers[q.questionId].orEmpty(),
                    editable = !detail.readOnly,
                    canUpload = detail.upload.ready,
                    isAnswered = q.answeredBy(answers[q.questionId].orEmpty()),
                    onChange = { answers[q.questionId] = it },
                    onPickImage = {
                        pickFor = q.questionId
                        picker.launch("image/*")
                    },
                    onPickFile = {
                        fileFor = q.questionId
                        filePicker.launch("*/*")
                    },
                    onRequestClear = { confirmClearQuestion = q },
                    showMyAnswer = detail.readOnly,
                    imageLoader = imageLoader,
                    onOpenImage = { list, imgIdx -> viewer = list to imgIdx },
                    modifier = Modifier.emilEnter(enter),
                )
            }
            if (detail.questions.isEmpty() && detail.fallbackText.isNotBlank()) {
                item {
                    CdsCard(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CdsElevation.S2,
                        padding = CdsLayout.cardPaddingLg,
                    ) {
                        Text(
                            detail.fallbackText,
                            color = HwColor.sub,
                            fontSize = CdsType.body,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }

        // 底部唯一操作栏（只读栏 / 双按钮提交栏）
        if (detail.readOnly) {
            Column(Modifier.fillMaxWidth().background(HwColor.card).navigationBarsPadding()) {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(HwColor.hairline))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CdsLayout.gutter, vertical = 12.dp),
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
                            imageVector = CdsIcons.Visibility,
                            contentDescription = null,
                            tint = HwColor.brandInk,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "查看模式",
                            color = HwColor.ink,
                            fontSize = CdsType.body,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "仅可查看作答详情，当前不可提交",
                            color = HwColor.muted,
                            fontSize = CdsType.caption,
                        )
                    }
                }
            }
        } else {
            var barIn by remember { mutableStateOf(false) }
            LaunchedEffect(detail) { barIn = true }
            AnimatedVisibility(
                visible = barIn,
                enter = fadeIn(CdsMotion.base<Float>().orInstant()) +
                    slideInVertically(CdsMotion.sheet<androidx.compose.ui.unit.IntOffset>().orInstant()) { it },
            ) {
                Column(Modifier.fillMaxWidth().background(HwColor.card).navigationBarsPadding()) {
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(HwColor.hairline))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CdsLayout.gutter, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CdsButton(
                            text = if (submitting) "处理中…" else "暂存草稿",
                            onClick = { onSaveDraft(answers.toMap()) },
                            enabled = !submitting,
                            loading = submitting,
                            icon = CdsIcons.EditNote,
                            size = CdsButtonSize.LG,
                            variant = CdsButtonVariant.Outline,
                            modifier = Modifier.weight(1f),
                        )
                        CdsButton(
                            text = if (submitting) "提交中…" else "提交作业",
                            onClick = { confirmSubmit = true },
                            enabled = !submitting,
                            loading = submitting,
                            icon = CdsIcons.CloudUpload,
                            size = CdsButtonSize.LG,
                            variant = CdsButtonVariant.Primary,
                            modifier = Modifier.weight(1.15f),
                        )
                    }
                }
            }
        }
    }

    viewer?.let { (list, idx) ->
        HomeworkImageViewer(
            images = list,
            startIndex = idx,
            loader = imageLoader,
            onClose = { viewer = null },
        )
    }

    if (confirmSubmit) {
        AppAlertDialog(
            onDismissRequest = { confirmSubmit = false },
            containerColor = HwColor.card,
            icon = {
                Icon(
                    imageVector = CdsIcons.CloudUpload,
                    contentDescription = null,
                    tint = HwColor.brandInk,
                )
            },
            title = { Text("确认提交作业", color = HwColor.ink, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "提交后通常不能撤回。\n已答 $answered/${detail.questions.size} 题，建议先「暂存草稿」核对一遍。",
                    color = HwColor.sub,
                    fontSize = CdsType.body,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                CdsButton(
                    text = "确认交卷",
                    onClick = {
                        confirmSubmit = false
                        onSubmit(answers.toMap())
                    },
                    icon = CdsIcons.CheckCircle,
                    size = CdsButtonSize.MD,
                    variant = CdsButtonVariant.Primary,
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmSubmit = false }) {
                    Text("再想想", color = HwColor.sub)
                }
            },
        )
    }

    confirmClearQuestion?.let { q ->
        AppAlertDialog(
            onDismissRequest = { confirmClearQuestion = null },
            containerColor = HwColor.card,
            icon = {
                Icon(
                    imageVector = CdsIcons.DeleteOutline,
                    contentDescription = null,
                    tint = HwColor.danger,
                )
            },
            title = {
                Text("清空第 ${q.index} 题作答？", color = HwColor.ink, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    "清空将移除当前输入的文字和图片；如需恢复，可点击工具栏「还原」找回上次保存内容。",
                    color = HwColor.sub,
                    fontSize = CdsType.body,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                CdsButton(
                    text = "确认清空",
                    onClick = {
                        answers[q.questionId] = ""
                        confirmClearQuestion = null
                    },
                    icon = CdsIcons.DeleteOutline,
                    size = CdsButtonSize.MD,
                    variant = CdsButtonVariant.Danger,
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmClearQuestion = null }) {
                    Text("取消", color = HwColor.sub)
                }
            },
        )
    }
}

/**
 * 题号导航条（A4 方案）：
 * 单行可横向滚动，点击顶部或右侧「展开」可切换多行网格答题卡。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionNavigatorBar(
    questions: List<HomeworkQuestion>,
    answers: Map<String, String>,
    activeIndex: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val rowState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (!expanded && activeIndex in questions.indices) {
            runCatching { rowState.animateScrollToItem(activeIndex) }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsLayout.gutter, vertical = 4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                state = rowState,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    questions,
                    key = { idx, q -> "nav-$idx-${q.questionId}" },
                ) { i, q ->
                    QuestionNumberChip(
                        index = q.index,
                        answered = q.answeredBy(answers[q.questionId].orEmpty()),
                        active = i == activeIndex,
                        onClick = { onJump(i) },
                    )
                }
            }
            if (questions.size > 5) {
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier
                        .clip(CdsRadius.shapePill)
                        .background(HwColor.card)
                        .border(0.5.dp, HwColor.hairline, CdsRadius.shapePill)
                        .emilTap(onTap = onToggleExpand)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (expanded) "收起" else "全部",
                        color = HwColor.sub,
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(
                        imageVector = CdsIcons.ExpandMore,
                        contentDescription = null,
                        tint = HwColor.sub,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(CdsMotion.sheet<androidx.compose.ui.unit.IntSize>().orInstant()) +
                fadeIn(CdsMotion.base<Float>().orInstant()),
            exit = shrinkVertically(CdsMotion.snap<androidx.compose.ui.unit.IntSize>().orInstant()) +
                fadeOut(CdsMotion.snap<Float>().orInstant()),
        ) {
            CdsCard(
                modifier = Modifier.fillMaxWidth().padding(top = CdsSpace.sm),
                elevation = CdsElevation.S3,
                padding = CdsSpace.md,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = CdsIcons.Apps,
                        contentDescription = null,
                        tint = HwColor.brandInk,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "快速跳题",
                        color = HwColor.ink,
                        fontSize = CdsType.bodySm,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    questions.forEachIndexed { i, q ->
                        QuestionNumberChip(
                            index = q.index,
                            answered = q.answeredBy(answers[q.questionId].orEmpty()),
                            active = i == activeIndex,
                            onClick = { onJump(i) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionNumberChip(
    index: Int,
    answered: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = when {
            answered -> HwColor.successSoft
            active -> HwColor.brandSoft
            else -> HwColor.card
        },
        animationSpec = CdsMotion.snap<Color>().orInstant(),
        label = "qchip-bg",
    )
    val fg = when {
        answered -> HwColor.success
        active -> HwColor.brandInk
        else -> HwColor.sub
    }
    val borderColor = when {
        active -> HwColor.brandBorder
        answered -> HwColor.success.copy(alpha = 0.25f)
        else -> HwColor.hairline
    }
    val shape = CdsRadius.shapeLg
    Box(
        Modifier
            .size(32.dp)
            .clip(shape)
            .background(bg)
            .border(if (active) 1.dp else 0.5.dp, borderColor, shape)
            .emilTap(onTap = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$index",
            color = fg,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun StatusCard(detail: HomeworkDetail, answered: Int, leftText: String = "") {
    val stateText = when {
        detail.readOnly -> "已提交"
        detail.submitted -> "已提交"
        detail.canSubmit -> "进行中"
        else -> "只读"
    }
    val done = detail.readOnly || detail.submitted
    val remain = leftText.ifBlank { remainText(detail.deadlineText) }

    CdsCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.sm),
        elevation = CdsElevation.S2,
        padding = CdsSpace.md,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                detail.title,
                color = HwColor.ink,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            if (remain.isNotBlank()) {
                HwIconPill(
                    text = if (done) "已截止" else remain,
                    icon = if (done) CdsIcons.CheckCircle else CdsIcons.Schedule,
                    fg = if (done) HwColor.success else HwColor.warning,
                    bg = if (done) HwColor.successSoft else HwColor.warningSoft,
                )
            } else {
                HwIconPill(
                    text = if (done) "已完成" else stateText,
                    icon = if (done) CdsIcons.CheckCircle else CdsIcons.EditNote,
                    fg = if (done) HwColor.success else HwColor.brandOnSoft,
                    bg = if (done) HwColor.successSoft else HwColor.brandSoft,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        val total = detail.questions.size.coerceAtLeast(1)
        val ratio = if (done) 1f else (answered.toFloat() / total).coerceIn(0f, 1f)
        val animRatio by animateFloatAsState(
            targetValue = ratio,
            animationSpec = CdsMotion.slow<Float>().orInstant(),
            label = "hw-detail-progress",
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CdsRadius.shapePill)
                .background(HwColor.fillSubtle),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animRatio)
                    .height(6.dp)
                    .clip(CdsRadius.shapePill)
                    .background(if (done) HwColor.success else HwColor.brandFill),
            )
        }

        Spacer(Modifier.height(8.dp))

        val scored = detail.questions.any { (it.score ?: 0.0) > 0.0 }
        val gotScore = detail.questions.sumOf { it.score ?: 0.0 }
        val fullScore = detail.fullScore ?: 0.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append(detail.courseName.ifBlank { "作业" })
                    append(" · 已答 $answered/${detail.questions.size}")
                    if (scored || fullScore > 0) append(" · ")
                },
                color = HwColor.muted,
                fontSize = CdsType.bodySm,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (scored) {
                Text(
                    "${gotScore.toInt()} / ${fullScore.toInt()} 分",
                    color = HwColor.success,
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            } else if (fullScore > 0) {
                Text(
                    "满分 ${fullScore.toInt()}",
                    color = HwColor.muted,
                    fontSize = CdsType.bodySm,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun QuestionCard(
    question: HomeworkQuestion,
    value: String,
    editable: Boolean,
    canUpload: Boolean,
    isAnswered: Boolean,
    onChange: (String) -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onRequestClear: () -> Unit,
    modifier: Modifier = Modifier,
    showMyAnswer: Boolean = false,
    imageLoader: suspend (String) -> ByteArray = { ByteArray(0) },
    onOpenImage: (List<String>, Int) -> Unit = { _, _ -> },
) {
    val answerImgs = HomeworkAnswerHtml.imageUrls(value)
    val plainValue = HomeworkAnswerHtml.plainText(value)
    val shape = CdsRadius.shapeXxl

    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = CdsSpace.md)
            .then(CdsShadow.sm(shape))
            .clip(shape)
            .background(HwColor.card)
            .cdsTopHighlight()
            .border(0.5.dp, HwColor.hairline, shape)
            .padding(CdsLayout.cardPadding),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (question.groupId.isNotBlank() && question.groupStem.isNotBlank()) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(CdsRadius.shapePill)
                        .background(HwColor.brandInk),
                )
                Spacer(Modifier.width(CdsSpace.sm))
            }
            Box(
                Modifier
                    .clip(CdsRadius.shapePill)
                    .background(HwColor.brandSoft)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    "第 ${question.index} 题",
                    color = HwColor.brandOnSoft,
                    fontSize = CdsType.label,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                buildString {
                    append(question.typeLabel())
                    question.score?.let { append(" · ${it.toInt()} 分") }
                },
                color = HwColor.muted,
                fontSize = CdsType.bodySm,
                modifier = Modifier.weight(1f),
            )
            CdsStatusDot(
                color = if (isAnswered) HwColor.success else HwColor.faint,
                size = 7.dp,
                mode = CdsDotMode.Static,
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            question.stem
                .replace(Regex("^\\s*\\d+[.、]\\s*"), "")
                .replace(
                    Regex("^\\s*[（(]\\s*(单选题|多选题|判断题|填空题|简答题|论述题|名词解释|计算题)\\s*[）)]\\s*"),
                    "",
                )
                .ifBlank { "（题干为空）" },
            color = HwColor.ink,
            fontSize = CdsType.prose,
            lineHeight = CdsType.proseLeading,
        )

        if (question.stemImages.isNotEmpty()) {
            Row(
                Modifier.padding(top = CdsSpace.md),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                question.stemImages.forEachIndexed { i, url ->
                    AnswerImage(
                        url = url,
                        loader = imageLoader,
                        modifier = Modifier.width(108.dp),
                        onClick = { onOpenImage(question.stemImages, i) },
                    )
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.md))

        if (showMyAnswer && (value.isNotBlank() || question.myAnswerImages.isNotEmpty())) {
            val ansShape = CdsRadius.shapeXl
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(ansShape)
                    .background(HwColor.surfaceSubtle)
                    .border(0.5.dp, HwColor.hairline, ansShape)
                    .padding(CdsSpace.md),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = CdsIcons.CheckCircle,
                        contentDescription = null,
                        tint = HwColor.success,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "我的答案",
                        color = HwColor.muted,
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (plainValue.isNotBlank()) {
                    Text(
                        plainValue,
                        color = HwColor.ink,
                        fontSize = CdsType.body,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = CdsSpace.sm),
                    )
                }
                if (question.myAnswerImages.isNotEmpty()) {
                    Row(
                        Modifier.padding(top = CdsSpace.sm),
                        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    ) {
                        question.myAnswerImages.forEachIndexed { i, url ->
                            AnswerImage(
                                url = url,
                                loader = imageLoader,
                                onClick = { onOpenImage(question.myAnswerImages, i) },
                            )
                        }
                    }
                }
            }
        }

        if (!showMyAnswer) {
            when (question.kind) {
                QuestionKind.SINGLE, QuestionKind.MULTI, QuestionKind.JUDGE ->
                    OptionList(question, value, editable, onChange)
                QuestionKind.FILL -> Column {
                    FillArea(question, value, editable, onChange)
                    if (editable) {
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(HwColor.hairline))
                        AnswerToolBar(
                            uploadEnabled = canUpload,
                            hasContent = value.isNotBlank(),
                            onPickImage = onPickImage,
                            onPickFile = onPickFile,
                            onRestore = { onChange(question.existingAnswer) },
                            onClear = onRequestClear,
                        )
                    }
                }
                else -> EssayAnswerBlock(
                    hasLastAnswer = question.existingAnswer.isNotBlank(),
                    plainValue = plainValue,
                    images = answerImgs,
                    editable = editable,
                    canUpload = canUpload,
                    hasContent = value.isNotBlank(),
                    imageLoader = imageLoader,
                    onChange = { onChange(HomeworkAnswerHtml.rebuild(value, it)) },
                    onRemoveImage = { url -> onChange(HomeworkAnswerHtml.removeImage(value, url)) },
                    onOpenImage = { i -> onOpenImage(answerImgs, i) },
                    onPickImage = onPickImage,
                    onPickFile = onPickFile,
                    onRestore = { onChange(question.existingAnswer) },
                    onClear = onRequestClear,
                )
            }
        }
    }
}

@Composable
private fun HwAsyncImageBox(
    url: String,
    loader: suspend (String) -> ByteArray,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    var bytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) bytes = runCatching { loader(url) }.getOrNull()
    }
    val bmp = remember(bytes) {
        bytes?.takeIf { it.isNotEmpty() }?.let {
            runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }
                .getOrNull()?.asImageBitmap()
        }
    }
    Box(
        modifier
            .clip(shape)
            .background(HwColor.fillSubtle)
            .border(0.5.dp, HwColor.hairline, shape)
            .emilTap(onTap = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "答案图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            HwShimmerBox(Modifier.fillMaxSize(), shape = shape)
            Icon(
                imageVector = CdsIcons.PhotoLibrary,
                contentDescription = null,
                tint = HwColor.faint,
                modifier = Modifier.size(20.dp),
            )
        }
        overlay()
    }
}

@Composable
private fun AnswerImage(
    url: String,
    loader: suspend (String) -> ByteArray,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    HwAsyncImageBox(
        url = url,
        loader = loader,
        shape = CdsRadius.shapeLg,
        modifier = modifier.width(96.dp).aspectRatio(0.75f),
        onClick = onClick,
    )
}

@Composable
private fun EssayAnswerBlock(
    hasLastAnswer: Boolean,
    plainValue: String,
    images: List<String>,
    editable: Boolean,
    canUpload: Boolean,
    hasContent: Boolean,
    imageLoader: suspend (String) -> ByteArray,
    onChange: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onOpenImage: (Int) -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onRestore: () -> Unit,
    onClear: () -> Unit,
) {
    if (hasLastAnswer) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HwIconPill(
                text = "上次答案",
                icon = CdsIcons.History,
                fg = HwColor.warning,
                bg = HwColor.warningSoft,
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                "已自动带入，可直接编辑",
                color = HwColor.muted,
                fontSize = CdsType.caption,
            )
        }
    }

    val boxShape = CdsRadius.shapeXl
    Column(
        Modifier
            .fillMaxWidth()
            .clip(boxShape)
            .background(HwColor.surfaceSubtle)
            .border(0.5.dp, HwColor.hairline, boxShape),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .padding(horizontal = CdsSpace.md, vertical = 12.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            if (plainValue.isEmpty()) {
                Text(
                    if (hasLastAnswer) "上次写的文字已带入，可直接编辑…" else "请输入作答内容…",
                    color = HwColor.faint,
                    fontSize = CdsType.body,
                )
            }
            BasicTextField(
                value = plainValue,
                onValueChange = { if (editable) onChange(it) },
                enabled = editable,
                textStyle = TextStyle(
                    color = HwColor.ink,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                ),
                cursorBrush = SolidColor(HwColor.brandInk),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (images.isNotEmpty()) {
            Row(
                Modifier.padding(start = CdsSpace.md, end = CdsSpace.md, bottom = CdsSpace.md),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                images.forEachIndexed { i, url ->
                    AnswerThumb(
                        url = url,
                        loader = imageLoader,
                        onOpen = { onOpenImage(i) },
                        onRemove = { onRemoveImage(url) },
                        removable = editable,
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(0.5.dp).background(HwColor.hairline))
        AnswerToolBar(
            uploadEnabled = editable && canUpload,
            hasContent = editable && hasContent,
            onPickImage = onPickImage,
            onPickFile = onPickFile,
            onRestore = onRestore,
            onClear = onClear,
        )
    }
}

/** 作答框底部四格工具条：全部配置矢量图标（上传图片 / 上传附件 / 还原 / 清空）。 */
@Composable
private fun AnswerToolBar(
    uploadEnabled: Boolean,
    hasContent: Boolean,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onRestore: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolCell(
            icon = CdsIcons.AddPhotoAlternate,
            label = "图片",
            tint = HwColor.brandInk,
            enabled = uploadEnabled,
            modifier = Modifier.weight(1f),
            onClick = onPickImage,
        )
        ToolDivider()
        ToolCell(
            icon = CdsIcons.AttachFile,
            label = "附件",
            tint = HwColor.info,
            enabled = uploadEnabled,
            modifier = Modifier.weight(1f),
            onClick = onPickFile,
        )
        ToolDivider()
        ToolCell(
            icon = CdsIcons.Restore,
            label = "还原",
            tint = HwColor.sub,
            enabled = true,
            modifier = Modifier.weight(1f),
            onClick = onRestore,
        )
        ToolDivider()
        ToolCell(
            icon = CdsIcons.DeleteOutline,
            label = "清空",
            tint = HwColor.danger,
            enabled = hasContent,
            modifier = Modifier.weight(1f),
            onClick = onClear,
        )
    }
}

@Composable
private fun ToolCell(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val fg = if (enabled) tint else HwColor.faint
    Row(
        modifier
            .fillMaxHeight()
            .emilTap(enabled = enabled, onTap = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            color = fg,
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ToolDivider() {
    Box(Modifier.width(0.5.dp).height(20.dp).background(HwColor.hairline))
}

@Composable
private fun AnswerThumb(
    url: String,
    loader: suspend (String) -> ByteArray,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    removable: Boolean,
) {
    HwAsyncImageBox(
        url = url,
        loader = loader,
        shape = CdsRadius.shapeLg,
        modifier = Modifier.size(84.dp),
        onClick = onOpen,
    ) {
        if (removable) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .emilTap(onTap = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CdsIcons.Close,
                    contentDescription = "删除图片",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

private fun HomeworkQuestion.answeredBy(value: String): Boolean =
    value.isNotBlank() || myAnswerImages.isNotEmpty()

private fun remainText(deadline: String): String {
    if (deadline.isBlank()) return ""
    val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2})").find(deadline)
        ?: return ""
    return runCatching {
        val at = LocalDateTime.of(
            m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
            m.groupValues[4].toInt(), m.groupValues[5].toInt(),
        )
        val minutes = Duration.between(LocalDateTime.now(), at).toMinutes()
        when {
            minutes <= 0 -> "已过"
            minutes < 60 -> "$minutes 分钟"
            minutes < 24 * 60 -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
            else -> "${minutes / (24 * 60)} 天 ${(minutes % (24 * 60)) / 60} 小时"
        }
    }.getOrDefault("")
}

private fun HomeworkQuestion.typeLabel(): String = when (kind) {
    QuestionKind.SINGLE -> "单选题"
    QuestionKind.MULTI -> "多选题"
    QuestionKind.JUDGE -> "判断题"
    QuestionKind.FILL -> "填空题"
    QuestionKind.ESSAY -> "简答题"
    QuestionKind.GROUP -> "大题"
    else -> ""
}

@Composable
private fun OptionList(
    question: HomeworkQuestion,
    value: String,
    editable: Boolean,
    onChange: (String) -> Unit,
) {
    val options = if (question.kind == QuestionKind.JUDGE && question.options.isEmpty()) {
        listOf(QuestionOption("true", "对", "正确"), QuestionOption("false", "错", "错误"))
    } else {
        question.options
    }
    val selected = value.replace(Regex("[,\\s、，]"), "")
    val rowShape = CdsRadius.shapeLg

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            val checked = if (question.kind == QuestionKind.MULTI) {
                selected.contains(opt.key)
            } else {
                selected == opt.key
            }
            val optionBg by animateColorAsState(
                targetValue = if (checked) HwColor.brandSoft else HwColor.surfaceSubtle,
                animationSpec = CdsMotion.snap<Color>().orInstant(),
                label = "opt-bg",
            )
            val optionBorder by animateColorAsState(
                targetValue = if (checked) HwColor.brandBorder else HwColor.hairline,
                animationSpec = CdsMotion.snap<Color>().orInstant(),
                label = "opt-bd",
            )
            val badgeScale by animateFloatAsState(
                targetValue = if (checked) 1.05f else 1f,
                animationSpec = CdsMotion.pop<Float>().orInstant(),
                label = "opt-pop",
            )
            val badgeShape = if (question.kind == QuestionKind.MULTI) {
                RoundedCornerShape(6.dp)
            } else {
                CircleShape
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .background(optionBg)
                    .border(if (checked) 1.dp else 0.5.dp, optionBorder, rowShape)
                    .emilTap(
                        enabled = editable,
                        onTap = {
                            if (editable) {
                                if (question.kind == QuestionKind.MULTI) {
                                    val letter = opt.key.firstOrNull()
                                    if (letter != null) {
                                        val merged = if (checked) {
                                            selected.filterNot { it == letter }
                                        } else {
                                            selected + letter
                                        }
                                        onChange(merged.toSet().sorted().joinToString(""))
                                    }
                                } else {
                                    onChange(opt.key)
                                }
                            }
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .scale(badgeScale)
                        .size(22.dp)
                        .clip(badgeShape)
                        .background(if (checked) HwColor.brandFill else HwColor.card)
                        .then(
                            if (checked) Modifier else Modifier.border(
                                width = 1.dp,
                                color = HwColor.borderStrong,
                                shape = badgeShape,
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        opt.label.take(1),
                        color = if (checked) Color.White else HwColor.sub,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    opt.text.ifBlank { opt.label },
                    color = if (checked) HwColor.ink else HwColor.sub,
                    fontSize = 14.sp,
                    fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                    lineHeight = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                AnimatedVisibility(
                    visible = checked,
                    enter = fadeIn(CdsMotion.snap<Float>().orInstant()),
                    exit = fadeOut(CdsMotion.snap<Float>().orInstant()),
                ) {
                    Icon(
                        imageVector = CdsIcons.Check,
                        contentDescription = "已选",
                        tint = HwColor.brandInk,
                        modifier = Modifier.padding(start = 8.dp).size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FillArea(
    question: HomeworkQuestion,
    value: String,
    editable: Boolean,
    onChange: (String) -> Unit,
) {
    val blanks = question.blanks.coerceAtLeast(1)
    val parts = value.split("|")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0 until blanks) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(HwColor.fillSubtle),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        color = HwColor.muted,
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.width(CdsSpace.sm))
                InputBox(
                    value = parts.getOrNull(i).orEmpty(),
                    placeholder = "填写第 ${i + 1} 空答案",
                    singleLine = true,
                    editable = editable,
                    modifier = Modifier.weight(1f),
                ) { text ->
                    val next = MutableList(blanks) { parts.getOrNull(it).orEmpty() }
                    next[i] = text
                    onChange(next.joinToString("|"))
                }
            }
        }
    }
}

@Composable
private fun InputBox(
    value: String,
    placeholder: String,
    singleLine: Boolean,
    editable: Boolean,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val shape = CdsRadius.shapeLg
    Box(
        modifier
            .heightIn(min = if (singleLine) 40.dp else 112.dp)
            .clip(shape)
            .background(HwColor.surfaceSubtle)
            .border(0.5.dp, HwColor.borderStrong, shape)
            .padding(horizontal = CdsSpace.md, vertical = 10.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = HwColor.faint, fontSize = CdsType.body)
        }
        BasicTextField(
            value = value,
            onValueChange = { if (editable) onChange(it) },
            enabled = editable,
            singleLine = singleLine,
            textStyle = TextStyle(
                color = HwColor.ink,
                fontSize = 14.sp,
            ),
            cursorBrush = SolidColor(HwColor.brandInk),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 作答页加载骨架（105° CDS 斜向扫光）。 */
@Composable
fun HomeworkDetailSkeleton(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(HwColor.bg)) {
        HwTopBar(title = "作业详情", onBack = onBack)

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.sm),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CdsCard(
                modifier = Modifier.fillMaxWidth(),
                elevation = CdsElevation.S2,
                padding = CdsSpace.md,
            ) {
                HwShimmerBox(Modifier.fillMaxWidth(0.68f).height(20.dp), shape = CdsRadius.shapeMd)
                Spacer(Modifier.height(10.dp))
                HwShimmerBox(Modifier.fillMaxWidth().height(6.dp), shape = CdsRadius.shapePill)
                Spacer(Modifier.height(8.dp))
                HwShimmerBox(Modifier.width(160.dp).height(14.dp), shape = CdsRadius.shapeMd)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(5) {
                    HwShimmerBox(Modifier.size(32.dp), shape = CdsRadius.shapeLg)
                }
            }

            CdsCard(
                modifier = Modifier.fillMaxWidth(),
                elevation = CdsElevation.S2,
                padding = CdsLayout.cardPadding,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HwShimmerBox(Modifier.width(64.dp).height(22.dp), shape = CdsRadius.shapePill)
                    Spacer(Modifier.width(8.dp))
                    HwShimmerBox(Modifier.width(96.dp).height(14.dp), shape = CdsRadius.shapeMd)
                }
                Spacer(Modifier.height(12.dp))
                HwShimmerBox(Modifier.fillMaxWidth().height(16.dp), shape = CdsRadius.shapeMd)
                Spacer(Modifier.height(8.dp))
                HwShimmerBox(Modifier.fillMaxWidth(0.76f).height(16.dp), shape = CdsRadius.shapeMd)
                Spacer(Modifier.height(16.dp))
                repeat(4) {
                    HwShimmerBox(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp).height(44.dp),
                        shape = CdsRadius.shapeLg,
                    )
                }
            }
        }
    }
}
