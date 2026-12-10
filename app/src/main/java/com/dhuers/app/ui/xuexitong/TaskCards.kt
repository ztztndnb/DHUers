package com.dhuers.app.ui.xuexitong

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.xuexitong.ChangeKind
import com.dhuers.app.data.xuexitong.NoticeFormat
import com.dhuers.app.data.xuexitong.ScheduleChange
import com.dhuers.app.data.xuexitong.TaskItem
import com.dhuers.app.data.xuexitong.TaskKind
import com.dhuers.app.data.xuexitong.TaskStatus
import com.dhuers.app.data.xuexitong.XuexitongNotice
import com.dhuers.app.ui.glass.liquidPress
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 待办卡：一张卡 = 同一份作业/考试的所有提醒（可能 1~3 条通知）。
 *
 * 对照稿的三行结构，一屏能塞下 2.5 张：
 *  ① 课程色圆点 + 课程名（左）｜ 倒计时高亮胶囊（右）
 *  ② 16sp 粗体标题
 *  ③ 截止时间（左）｜ 「标记完成」唯一操作（右）
 */
@Composable
fun TaskCard(
    task: TaskItem,
    courses: List<CourseBlock>,
    now: Long,
    onToggle: () -> Unit = {},
    done: Boolean = false,
    onToggleDone: () -> Unit = {},
    /** 长按：进作业页并直接打开这一份的作答页。 */
    onOpenWork: (TaskItem) -> Unit = {},
) {
    val visual = remember(task.courseName, courses) {
        courseVisual(NoticeFormat.shortCourse(task.courseName).ifBlank { task.title })
    }
    val closed = task.status == TaskStatus.CLOSED
    val urgent = task.status == TaskStatus.URGENT && !done && !closed
    val countdown = TaskFormat.countdownText(task, now)
    val hasCountdown = !done && !closed && countdown.isNotBlank()

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.composer))
            .background(if (done) NoticeCapsule else NoticeCard)
            .border(
                1.dp,
                if (done) Color.Transparent else if (IsDark) NoticeHairline else Color.White,
                RoundedCornerShape(CdsRadius.composer),
            )
            .liquidPress(
                pressedScale = 1f,
                onLongClick = { onOpenWork(task) },
                onClick = onToggle,
            )
    ) {
        Column(Modifier.fillMaxWidth().padding(CdsSpace.md)) {
            // ── ① 课程归属 ＋ 倒计时
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (done || closed) NoticeFaint else visual.base)
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    visual.courseName.ifBlank { "学习通" },
                    color = if (done) NoticeMeta else NoticeSub,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // 只留这一个权重：课程名吃掉所有余量，右侧状态胶囊才能钉在行尾。
                    // 之前这里 fill=false 再补一个 Spacer(weight(1f))，两段权重平分余量，
                    //「已完成」胶囊的位置就随课程名长短左右漂移。
                    modifier = Modifier.weight(1f),
                )
                // 「考试」这种类型才单独打标；「作业」是绝大多数，每张卡都打一遍就是噪音
                if (!done && !closed && task.kind == TaskKind.EXAM) {
                    Spacer(Modifier.width(CdsSpace.xs))
                    Text(
                        "考试",
                        color = NoticeBlue,
                        fontSize = CdsType.caption,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(CdsRadius.md))
                            .background(NoticeBlueSoft)
                            .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
                    )
                }
                Spacer(Modifier.width(CdsSpace.xs))
                when {
                    // 已完成状态只由标题行尾那颗按钮表达，这里不再重复一个「✓ 已完成」胶囊
                    done -> Unit
                    closed -> StatusTag("已结束", NoticeMeta, NoticeCapsule)
                    hasCountdown -> StatusTag(
                        if (urgent) "⏰ $countdown" else countdown,
                        if (urgent) CdsPalette.xuexitongTaskCardToneRed else NoticeSub,
                        if (urgent) com.dhuers.app.ui.theme.TintDangerSoft else NoticeCapsule,
                        borderColor = if (urgent) CdsPalette.xuexitongTaskCardToneRed.copy(alpha = 0.2f) else null,
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.xs))

            // ── ② 标题
            Text(
                task.title.ifBlank { "学习通任务" },
                color = if (done) NoticeFaint else NoticeInk,
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(CdsSpace.sm))

            // ── ③ 截止时间（左）｜ 标记完成（右）
            // 按钮必须待在这一行：它是这张卡唯一的操作，占满标题行右端会把
            // 两行正文都挤窄，长作业名更容易折行。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    TaskFormat.deadlineText(task),
                    color = NoticeFaint,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                DoneToggle(done, onToggleDone)
            }
        }
    }
}

/**
 *「标记完成 / 已完成」胶囊：替代原来标题左侧的圆形勾选框。
 *
 * 勾选框会给每张卡的标题前面留 32dp 空白，作业名和时间就不在一条左边线上；
 * 改成底部行尾的胶囊后，左边缘干净，右边缘也稳定。
 */
@Composable
private fun DoneToggle(done: Boolean, onToggle: () -> Unit) {
    // 外观与「去提交 ↗」完全同一套（浅蓝底 + 蓝粗体），否则灰底灰字看起来像标签、
    // 不像按钮，用户不会去点它。
    Text(
        if (done) "✓ 已完成" else "标记完成",
        color = if (done) Color.White else CdsPalette.xuexitongDoneToggleFgBlue,
        fontSize = CdsType.bodySm,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (done) NoticeBlue else com.dhuers.app.ui.theme.TintInfo)
            .liquidPress(pressedScale = 0.92f, onClick = onToggle)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
    )
}

/** 右上角状态胶囊：11sp 粗体，浅底细边，和对照稿的 rounded-full 一致。 */
@Composable
private fun StatusTag(
    text: String,
    fg: Color,
    bg: Color,
    borderColor: Color? = null,
) {
    Text(
        text,
        color = fg,
        fontSize = CdsType.caption,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .then(
                if (borderColor != null) Modifier.border(1.dp, borderColor, RoundedCornerShape(50))
                else Modifier
            )
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
    )
}

/**
 * 课表异动卡。
 *
 * 左下「查看原文」就地弹出原文面板（不再把用户扔进浏览器），右下「改课表」
 * 固定为主操作。是否真的能改，仍由 `change.applicable` 决定：不能改时点「改课表」
 * 会走 onApply 里的原文回退，但按钮位置与外观不再随之漂移。
 *
 * 对照稿把变化本身画成一块「原定 → 新安排」的对比条，而不是让用户去读句子。
 */
@Composable
fun ChangeCard(
    change: ScheduleChange,
    onApply: () -> Unit,
    applied: Boolean = false,
) {
    var showRaw by remember(change.noticeId) { mutableStateOf(false) }
    val visual = remember(change.courseName) {
        courseVisual(
            NoticeFormat.shortCourse(change.courseName).ifBlank {
                change.courseName.ifBlank { "课程" }
            }
        )
    }
    val (badgeText, accent) = when (change.kind) {
        ChangeKind.MOVE -> "调课" to NoticeBlue
        ChangeKind.SWAP -> "互调" to CdsRole.warning
        ChangeKind.CANCEL -> "停课" to NoticeDangerFg
        ChangeKind.SYNC_HINT -> "待确认" to NoticeMeta
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.composer))
            .background(NoticeCard)
            .border(1.dp, if (IsDark) NoticeHairline else Color.White, RoundedCornerShape(CdsRadius.composer))
    ) {
        Column(Modifier.fillMaxWidth().padding(CdsSpace.md)) {
            // ── ① 课程色圆点 + 课程名 + 异动类型（左）｜ 发布日期（右）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(visual.base)
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    visual.courseName,
                    color = NoticeSub,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(CdsSpace.xs))
                Text(
                    badgeText,
                    color = accent,
                    fontSize = CdsType.caption,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = 0.10f))
                        .border(1.dp, accent.copy(alpha = 0.20f), RoundedCornerShape(50))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    NoticeFormat.relativeTime(change.notice.timeMillis),
                    color = NoticeFaint,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Spacer(Modifier.height(CdsSpace.xs))

            // ── ② 大标题
            Text(
                changeHeadline(change),
                color = NoticeInk,
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // ── ③ 变更对比块 / 待确认横幅
            Spacer(Modifier.height(CdsSpace.sm))
            when (change.kind) {
                ChangeKind.MOVE -> CompareBlock(
                    oldLabel = "原定安排",
                    oldTime = change.oldTimeText(),
                    newLabel = "新时间与地点",
                    newTime = change.newTimeText(),
                    newPlace = change.place.ifBlank { "见原文" },
                )
                // 互调没有「原定 → 新时间」这一层：新时间还没定，只把受影响的原场次和结论说清
                ChangeKind.SWAP -> CompareBlock(
                    oldLabel = "本场次",
                    oldTime = change.oldTimeText(),
                    newLabel = "处理方式",
                    newTime = "与另一门课互调",
                    newPlace = "需手动确认",
                )
                ChangeKind.CANCEL -> CancelBlock(change)
                ChangeKind.SYNC_HINT -> Text(
                    "⚠︎ ${change.excerpt.ifBlank { "原文未给出具体时间，需到教务系统确认" }}",
                    color = CdsPalette.xuexitongChangeCardFgAmber,
                    fontSize = CdsType.bodySm,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(com.dhuers.app.ui.theme.TintWarning)
                        .border(1.dp, CdsRole.warning.copy(alpha = 0.2f), RoundedCornerShape(CdsRadius.xl))
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // ── ④ 查看原文（左）｜ 改课表（右，始终是主操作）
            // 「看原文」以前直接跳浏览器，把用户扔出 App；现在是就地弹一层面板，
            // 用户的上下文不丢，读完关掉还在这一页。右下的「改课表」固定不变，
            // 不给它随数据在两种文案/两种颜色间漂移。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "查看原文",
                    color = NoticeBlue,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NoticeBlueSoft)
                        .liquidPress(pressedScale = 0.94f, onClick = { showRaw = true })
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (applied) "✓ 已写入课表" else "改课表",
                    color = if (applied) CdsPalette.xuexitongChangeCardFgGreen else Color.White,
                    fontSize = CdsType.bodySm,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (applied) com.dhuers.app.ui.theme.TintSuccess else NoticeBlue)
                        .then(
                            if (applied) Modifier
                            else Modifier.liquidPress(pressedScale = 0.94f, onClick = onApply)
                        )
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                )
            }
        }
    }

    if (showRaw) {
        NoticeRawDialog(notice = change.notice, onDismiss = { showRaw = false })
    }
}

/**
 * 原文面板：把学习通抓到的通知正文原样摊在用户面前。
 *
 * 用 Dialog 而不是再叠一层 BottomSheet——异动页本身已经是 ModalBottomSheet，
 * 两层 sheet 叠在一起在部分机型上会抢 drag handle。
 */
@Composable
private fun NoticeRawDialog(notice: XuexitongNotice, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl)
                .clip(RoundedCornerShape(CdsRadius.composer))
                // ★ 深色适配：原来写死白底，深色下 NoticeInk 会是浅色文字，看不见
                .background(com.dhuers.app.ui.theme.cds.CdsSurface.s2)
                .padding(CdsSpace.lg),
        ) {
            Text(
                NoticeFormat.cleanTitle(notice.title, notice.category).ifBlank { "通知原文" },
                color = NoticeInk,
                fontSize = CdsType.title,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "${notice.sender} · ${NoticeFormat.relativeTime(notice.timeMillis)}",
                color = NoticeMeta,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(CdsSpace.md))
            // 原文可选中复制：用户常常要拿作业要求去别处粘贴
            SelectionContainer {
                Text(
                    NoticeFormat.cleanContent(notice.content, notice.title).ifBlank { "（原文为空）" },
                    color = NoticeSub,
                    fontSize = CdsType.body,
                    lineHeight = 20.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
            Spacer(Modifier.height(CdsSpace.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "关闭",
                    color = NoticeBlue,
                    fontSize = CdsType.body,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NoticeBlueSoft)
                        .liquidPress(pressedScale = 0.94f, onClick = onDismiss)
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                )
            }
        }
    }
}

/**「原定 → 新安排」并排对比块：左半边划线置灰，右半边高亮。 */
@Composable
private fun CompareBlock(    oldLabel: String,
    oldTime: String,
    newLabel: String,
    newTime: String,
    newPlace: String,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (IsDark) NoticeCapsule else com.dhuers.app.ui.theme.FillSubtle)
            .padding(CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                oldLabel,
                color = NoticeFaint,
                fontSize = CdsType.caption,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                oldTime.ifBlank { "未给出" },
                color = NoticeFaint,
                fontSize = CdsType.bodySm,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = TextDecoration.LineThrough,
            )
        }
        Box(
            Modifier
                .padding(horizontal = CdsSpace.xs)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (IsDark) NoticeCard else Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Text("➔", color = NoticeFaint, fontSize = CdsType.caption, lineHeight = 13.sp)
        }
        Column(
            Modifier
                .weight(1.45f)
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(CdsPalette.xuexitongCompareBlockBgBlue)
                .border(1.dp, NoticeBlue.copy(alpha = 0.22f), RoundedCornerShape(CdsRadius.xl))
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.sm),
        ) {
            Text(
                newLabel,
                color = NoticeBlue,
                fontSize = CdsType.caption,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                newTime.ifBlank { "见原文" },
                color = NoticeInk,
                fontSize = CdsType.bodySm,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                newPlace,
                color = if (IsDark) NoticeBlueSoft else CdsPalette.xuexitongCompareBlockFgBlue,
                fontSize = CdsType.caption,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 停课：受影响场次划线 → 右侧「暂停/取消」胶囊。 */
@Composable
private fun CancelBlock(change: ScheduleChange) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (IsDark) NoticeCapsule else com.dhuers.app.ui.theme.FillSubtle)
            .padding(CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "受影响场次",
                color = NoticeFaint,
                fontSize = CdsType.caption,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                buildString {
                    append(change.oldTimeText().ifBlank { "本周" })
                    if (change.place.isNotBlank()) append(" · ${change.place}")
                },
                color = NoticeSub,
                fontSize = CdsType.bodySm,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = TextDecoration.LineThrough,
            )
        }
        Text("➔", color = NoticeFaint, fontSize = CdsType.bodySm, modifier = Modifier.padding(horizontal = CdsSpace.sm))
        Text(
            "暂停一次",
            color = NoticeDangerFg,
            fontSize = CdsType.bodySm,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(NoticeDangerBg)
                .border(1.dp, NoticeDangerFg.copy(alpha = 0.20f), RoundedCornerShape(CdsRadius.xl))
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        )
    }
}

/** 课程视觉：圆点用原始课程色，胶囊用同色降饱和底 + 加深文字。 */
private fun courseVisual(name: String): NoticeCourseVisual {
    val base = courseBaseColor(name)
    return NoticeCourseVisual(
        courseName = name,
        base = base,
        pillBg = lerp(base, if (IsDark) Color.Black else Color.White, 0.55f),
        pillText = lerp(base, if (IsDark) Color.White else Color.Black, 0.48f),
    )
}

/**「改到 3-5节 · 9月23日 周三」这类一句话标题，让用户一眼看出改成什么。 */
private fun changeHeadline(change: ScheduleChange): String = when (change.kind) {
    ChangeKind.MOVE -> {
        val date = TaskFormat.dateText(change.toDate)
        val period = TaskFormat.periodText(change.toStartPeriod, change.toEndPeriod)
        listOf("改到", date, period).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { "上课时间有调整" }
    }
    ChangeKind.SWAP -> "《${change.courseName.ifBlank { "课程" }}》与另一门课互调"
    ChangeKind.CANCEL -> "本次课程停课"
    ChangeKind.SYNC_HINT -> "课程时间有调整，需到教务系统查看"
}

/** 原定节次：只报「第 X-Y 节」，日期交给标题，避免同一行说两遍。 */
private fun ScheduleChange.oldTimeText(): String {
    val period = TaskFormat.periodText(fromStartPeriod, fromEndPeriod)
    if (period.isNotBlank()) return period
    // 原文没写原定节次时，退回「周三上午」这种粒度，别把「未给出」摆到对比块里当信息
    return excerpt.lineSequence()
        .firstOrNull { it.contains("周") || it.contains("上午") || it.contains("下午") }
        ?.take(14)?.trim().orEmpty()
}

private fun ScheduleChange.newTimeText(): String {
    val date = TaskFormat.dateText(toDate)
    val period = TaskFormat.periodText(toStartPeriod, toEndPeriod)
    return listOf(date, period).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "见原文" }
}
