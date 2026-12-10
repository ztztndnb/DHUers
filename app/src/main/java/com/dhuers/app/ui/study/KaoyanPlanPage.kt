package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dhuers.app.data.kaoyan.KaoyanPlan
import com.dhuers.app.data.kaoyan.KaoyanPlanState
import com.dhuers.app.data.kaoyan.KaoyanPlanStore
import com.dhuers.app.data.kaoyan.KaoyanTarget
import com.dhuers.app.data.kaoyan.PlanTask
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 考研备考规划。
 *
 * 结构：目标卡（倒计时 + 目标院校/分数）→ 四阶段进度 → 各阶段可勾选任务。
 *
 * 任务不是空的：首次打开会把「基础/强化/冲刺/押题」四个阶段的默认任务播种进去，
 * 这样进来就有东西可勾，而不是自己面对一张白纸。
 * 用户也可以给任一阶段加自己的任务。
 */
@Composable
internal fun KaoyanPlanPage(
    store: KaoyanPlanStore?,
    haptic: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    var state by remember { mutableStateOf(KaoyanPlanState()) }
    var addingStage by remember { mutableStateOf<Int?>(null) }
    var editingTarget by remember { mutableStateOf(false) }

    LaunchedEffect(store) {
        state = store?.load() ?: KaoyanPlanState()
    }

    fun refresh() {
        state = store?.load() ?: KaoyanPlanState()
    }

    val examDate = remember(state.target.examDate) {
        runCatching { LocalDate.parse(state.target.examDate) }.getOrNull()
            ?: KaoyanPlan.defaultExamDate(today)
    }
    val daysLeft = ChronoUnit.DAYS.between(today, examDate)
    val curStage = KaoyanPlan.currentStage(today, examDate)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        // ── 目标卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xxl))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
                .padding(CdsSpace.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "距离考研初试",
                    fontSize = CdsType.bodySm,
                    color = InkMid,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "修改目标",
                    fontSize = CdsType.caption,
                    color = BrandGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .clickable {
                            haptic()
                            editingTarget = true
                        }
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
            }
            Spacer(Modifier.height(CdsSpace.xs))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (daysLeft >= 0) "$daysLeft" else "已过",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                )
                if (daysLeft >= 0) {
                    Spacer(Modifier.width(CdsSpace.xs))
                    Text(
                        "天",
                        fontSize = CdsType.body,
                        color = InkMid,
                        modifier = Modifier.padding(bottom = CdsSpace.xs),
                    )
                }
            }
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                "${examDate.monthValue} 月 ${examDate.dayOfMonth} 日 · " +
                    if (state.target.school.isNotBlank()) state.target.school else "未设置目标院校",
                fontSize = CdsType.caption,
                color = InkGray,
            )
            if (state.target.major.isNotBlank() || state.target.targetScore > 0) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(
                    buildList {
                        if (state.target.major.isNotBlank()) add(state.target.major)
                        if (state.target.targetScore > 0) add("目标 ${state.target.targetScore} 分")
                    }.joinToString(" · "),
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.lg))

        // ── 四阶段
        KaoyanPlan.stages.forEach { stage ->
            val (done, total) = store?.stageProgress(state, stage.index) ?: (0 to 0)
            val isCurrent = stage.index == curStage

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xxl))
                    .background(CardWhite).cdsTopHighlight()
                    .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
                    .padding(CdsSpace.lg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stage.name,
                        fontSize = CdsType.title,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                    )
                    Spacer(Modifier.width(CdsSpace.sm))
                    if (isCurrent) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(CdsRadius.lg))
                                .background(BrandGreen)
                                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                        ) {
                            Text("当前阶段", fontSize = CdsType.caption, color = Color.White)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("$done/$total", fontSize = CdsType.caption, color = InkGray)
                }

                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    "${stage.months} · ${stage.goal}",
                    fontSize = CdsType.caption,
                    lineHeight = 17.sp,
                    color = InkGray,
                )

                // 进度条
                Spacer(Modifier.height(CdsSpace.sm))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(InkDark.copy(alpha = 0.06f)),
                ) {
                    if (total > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth(done.toFloat() / total)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(BrandGreen)
                        )
                    }
                }

                Spacer(Modifier.height(CdsSpace.md))

                // 任务列表
                val tasks = state.tasks.filter { it.stage == stage.index }
                tasks.forEach { task ->
                    PlanTaskRow(
                        task = task,
                        onToggle = {
                            haptic()
                            store?.setDone(task.id, !task.done)
                            refresh()
                        },
                        onDelete = {
                            haptic()
                            store?.deleteTask(task.id)
                            refresh()
                        },
                    )
                }

                Spacer(Modifier.height(CdsSpace.xs))

                Row(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .clickable {
                            haptic()
                            addingStage = stage.index
                        }
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        CdsIcons.Add,
                        contentDescription = null,
                        tint = BrandGreen,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(CdsSpace.xs))
                    Text("加一条", fontSize = CdsType.bodySm, color = BrandGreen)
                }
            }

            Spacer(Modifier.height(CdsSpace.md))
        }

        Spacer(Modifier.height(120.dp))
    }

    // ── 加任务弹窗
    addingStage?.let { stageIdx ->
        SimpleInputDialog(
            title = "给「${KaoyanPlan.stages[stageIdx].name}」加一条",
            initial = "",
            placeholder = "例如：英语真题 2015-2020 精读",
            onDismiss = { addingStage = null },
            onConfirm = { text ->
                if (text.isNotBlank()) {
                    store?.addTask(stageIdx, text)
                    refresh()
                }
                addingStage = null
            },
        )
    }

    // ── 改目标弹窗
    if (editingTarget) {
        TargetDialog(
            initial = state.target,
            onDismiss = { editingTarget = false },
            onConfirm = { t ->
                store?.setTarget(t)
                refresh()
                editingTarget = false
            },
        )
    }
}

/** 一条任务：圆圈勾选 + 文本 + 删除 */
@Composable
private fun PlanTaskRow(
    task: PlanTask,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(19.dp)
                .clip(CircleShape)
                .background(if (task.done) BrandGreen else InkGray.copy(alpha = 0.25f))
                .clickable { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            if (task.done) {
                Icon(
                    CdsIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        Spacer(Modifier.width(CdsSpace.sm))

        Text(
            task.title,
            fontSize = CdsType.body,
            lineHeight = 20.sp,
            color = if (task.done) InkGray else InkDark,
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )

        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                CdsIcons.DeleteOutline,
                contentDescription = "删除",
                tint = InkGray.copy(alpha = 0.6f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 通用单行输入弹窗 */
@Composable
private fun SimpleInputDialog(
    title: String,
    initial: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp),
        ) {
            Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.md))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(InkDark.copy(alpha = 0.04f))
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
            ) {
                StudyTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = placeholder,
                    fontSize = CdsType.body,
                )
            }
            Spacer(Modifier.height(CdsSpace.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "取消", fontSize = CdsType.body, color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { onDismiss() }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(if (text.isNotBlank()) BrandGreen else BrandGreen.copy(alpha = 0.35f))
                        .clickable(enabled = text.isNotBlank()) { onConfirm(text.trim()) }
                        .padding(horizontal = 20.dp, vertical = CdsSpace.sm),
                ) {
                    Text("确定", fontSize = CdsType.body, color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** 目标院校 / 专业 / 分数 / 考试日 */
@Composable
private fun TargetDialog(
    initial: KaoyanTarget,
    onDismiss: () -> Unit,
    onConfirm: (KaoyanTarget) -> Unit,
) {
    var school by remember { mutableStateOf(initial.school) }
    var major by remember { mutableStateOf(initial.major) }
    var score by remember { mutableStateOf(if (initial.targetScore > 0) "${initial.targetScore}" else "") }
    var dateText by remember {
        mutableStateOf(
            initial.examDate.ifBlank {
                KaoyanPlan.defaultExamDate().toString()
            }
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp)
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("备考目标", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.md))

            FieldBox("目标院校", school) { school = it }
            Spacer(Modifier.height(CdsSpace.sm))
            FieldBox("报考专业", major) { major = it }
            Spacer(Modifier.height(CdsSpace.sm))
            FieldBox("目标分数", score) { v -> score = v.filter(Char::isDigit).take(3) }
            Spacer(Modifier.height(CdsSpace.sm))
            FieldBox("初试日期（YYYY-MM-DD）", dateText) { dateText = it }

            Spacer(Modifier.height(CdsSpace.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "取消", fontSize = CdsType.body, color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { onDismiss() }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(BrandGreen)
                        .clickable {
                            onConfirm(
                                KaoyanTarget(
                                    school = school.trim(),
                                    major = major.trim(),
                                    targetScore = score.toIntOrNull() ?: 0,
                                    // 只接受能解析的日期，否则回落到默认
                                    examDate = runCatching { LocalDate.parse(dateText.trim()) }
                                        .getOrNull()?.toString()
                                        ?: KaoyanPlan.defaultExamDate().toString(),
                                )
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = CdsSpace.sm),
                ) {
                    Text("保存", fontSize = CdsType.body, color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun FieldBox(label: String, value: String, onChange: (String) -> Unit) {
    Column {
        Text(label, fontSize = CdsType.caption, color = InkGray)
        Spacer(Modifier.height(CdsSpace.xs))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(InkDark.copy(alpha = 0.04f))
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        ) {
            StudyTextField(
                value = value,
                onValueChange = onChange,
                placeholder = "",
                fontSize = CdsType.body,
            )
        }
    }
}
