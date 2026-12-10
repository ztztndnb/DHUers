package com.dhuers.app.ui.schedule

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsBrand
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.model.CourseAdjustment
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.SheetColor
import com.dhuers.app.ui.common.AppAlertDialog

/**
 * 调课 / 停课弹窗。
 *
 * 解决的问题：教务系统只下发「常规课表」，临时调课、老师请假停课都不会同步。
 * 之前只能靠自己记住，或者去排课页把整门课删掉重排（会影响所有周）。
 *
 * 这里做的是一次性调整：只影响选定的那一周。
 */
@Composable
fun CourseAdjustDialog(
    course: CourseBlock,
    /** 当前周次，作为默认值 */
    currentWeek: Int,
    /** 这门课已存在的调整，用于展示并可撤销 */
    existing: List<CourseAdjustment>,
    onDismiss: () -> Unit,
    onSave: (CourseAdjustment) -> Unit,
    onRemove: (CourseAdjustment) -> Unit,
) {
    var week by remember { mutableStateOf(currentWeek.toString()) }
    var isMove by remember { mutableStateOf(false) }
    var targetDay by remember { mutableStateOf(course.dayOfWeek.toString()) }
    var targetStart by remember { mutableStateOf(course.startPeriod.toString()) }
    var targetEnd by remember { mutableStateOf(course.endPeriod.toString()) }
    var targetPlace by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    /**
     * 本次弹窗里被撤销的规则（草稿）。
     *
     * ★ 为什么不立刻落盘
     *
     *   原来「撤销」直接调 onRemove 写文件，于是出现两种反直觉：
     *     · 点撤销 → 列表那边已经改了，弹窗里却要等重绘才见少；
     *     · 再点「确认停课」→ 又按表单新建一条回来，
     *       用户看到的就是「删掉的又还原了」。
     *
     *   现在撤销只改这份草稿：点「确认」一并提交，点「取消」整屏丢弃，
     *   两个按钮各管一件事，语义不再打架。
     */
    var removed by remember { mutableStateOf(setOf<CourseAdjustment>()) }
    /** 草稿里仍然有效的规则（列表展示 + 「有没有改过」判定都用它） */
    val pendingExisting = existing.filterNot { it in removed }

    /** 校验表单，通过就返回要写入的那条规则；不通过返回 null 并留下 error */
    fun build(): CourseAdjustment? {
        val w = week.trim().toIntOrNull()
        if (w == null || w < 1 || w > 30) {
            error = "周次要在 1–30 之间"
            return null
        }
        if (isMove) {
            val d = targetDay.trim().toIntOrNull()
            val s = targetStart.trim().toIntOrNull()
            val e = targetEnd.trim().toIntOrNull()
            if (d == null || d !in 1..7) {
                error = "星期要在 1–7 之间"
                return null
            }
            if (s == null || e == null || s < 1 || e > 14 || s > e) {
                error = "节次要合理（1–14，起始不大于结束）"
                return null
            }
            // 调到和原位完全一样且没改地点，等于没调
            if (d == course.dayOfWeek && s == course.startPeriod &&
                e == course.endPeriod && targetPlace.isBlank()
            ) {
                error = "调课后的时间和原时间一样，换个时间或地点"
                return null
            }
            error = null
            return CourseAdjustment(
                courseKey = course.stableKey,
                courseName = course.name,
                week = w,
                kind = CourseAdjustment.KIND_MOVE,
                targetDayOfWeek = d,
                targetStartPeriod = s,
                targetEndPeriod = e,
                targetPlace = targetPlace.trim(),
                note = note.trim(),
                createdAt = System.currentTimeMillis(),
            )
        }
        error = null
        return CourseAdjustment(
            courseKey = course.stableKey,
            courseName = course.name,
            week = w,
            kind = CourseAdjustment.KIND_SUSPEND,
            note = note.trim(),
            createdAt = System.currentTimeMillis(),
        )
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetColor,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("调课 / 停课", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
                Spacer(Modifier.width(CdsSpace.sm))
                // 把「正在改哪一周」直接写在标题上。
                // 周次是数字输入框，容易被忽略，标题给一眼可见的确认点。
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .background(CdsBrand.fill.copy(alpha = 0.12f))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(
                        "第 $week 周",
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = com.dhuers.app.ui.theme.cds.CdsBrand.ink,
                    )
                }
            }
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 470.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
            ) {
                Text(
                    course.name,
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Text(
                    "原时间：${DAY_NAMES[course.dayOfWeek - 1]} " +
                        "第 ${course.startPeriod}–${course.endPeriod} 节",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    ToggleChip("停课", selected = !isMove) { isMove = false }
                    ToggleChip("调到别的时间", selected = isMove) { isMove = true }
                }

                Field("周次", week, KeyboardType.Number) { week = it }

                if (isMove) {
                    Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                        Column(Modifier.weight(1f)) {
                            Field("星期", targetDay, KeyboardType.Number) { targetDay = it }
                        }
                        Column(Modifier.weight(1f)) {
                            Field("起始节", targetStart, KeyboardType.Number) { targetStart = it }
                        }
                        Column(Modifier.weight(1f)) {
                            Field("结束节", targetEnd, KeyboardType.Number) { targetEnd = it }
                        }
                    }
                    Field("新地点", targetPlace) { targetPlace = it }
                    Text(
                        "新地点留空表示仍用原地点（${course.place.ifBlank { "未填" }}）",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }

                Field("备注", note) { note = it }

                if (error != null) {
                    Text(error.orEmpty(), fontSize = CdsType.caption, color = com.dhuers.app.ui.theme.cds.CdsRole.danger)
                }

                // 已有规则：列出来并允许撤销
                if (existing.isNotEmpty()) {
                    Spacer(Modifier.height(CdsSpace.hairline))
                    Text(
                        "已设的调整",
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = InkMid,
                    )
                    existing.sortedBy { it.week }.forEach { a ->
                        val isRemoved = a in removed
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(CdsRadius.panel))
                                .background(Color.Black.copy(alpha = 0.07f))
                                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "第 ${a.week} 周 · " + if (a.isSuspend) "停课" else "调课" +
                                        if (isRemoved) "（待撤销）" else "",
                                    fontSize = CdsType.bodySm,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isRemoved) InkGray else InkDark,
                                    textDecoration = if (isRemoved) TextDecoration.LineThrough else null,
                                )
                                if (a.isMove) {
                                    Text(
                                        "→ ${DAY_NAMES[a.targetDayOfWeek - 1]} " +
                                            "第 ${a.targetStartPeriod}–${a.targetEndPeriod} 节" +
                                            a.targetPlace.takeIf { it.isNotBlank() }
                                                ?.let { " · $it" }.orEmpty(),
                                        fontSize = CdsType.caption,
                                        color = InkGray,
                                    )
                                }
                                if (a.note.isNotBlank()) {
                                    Text(a.note, fontSize = CdsType.caption, color = InkGray)
                                }
                            }
                            // 撤销只改草稿：点「确认」才真正删；点「取消」整屏不动。
                            // 已经撤销的还能再点回来，避免手滑删掉规则。
                            Text(
                                if (isRemoved) "恢复" else "撤销",
                                fontSize = CdsType.caption,
                                color = if (isRemoved) com.dhuers.app.ui.theme.cds.CdsBrand.ink else com.dhuers.app.ui.theme.cds.CdsRole.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(CdsRadius.md))
                                    .clickable {
                                        removed = if (isRemoved) removed - a else removed + a
                                    }
                                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                            )
                        }
                    }
                }

                Text(
                    "周次默认是课表当前显示的那一周；只影响这一周，其它周照常。" +
                        "教务重新同步也不会覆盖。上方的撤销与新增，都在点「确认」后才生效。",
                    fontSize = CdsType.caption,
                    lineHeight = 15.sp,
                    color = InkGray,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // 先校验表单：校验不过就停在这里，什么都不提交
                val candidate = build() ?: return@TextButton
                // ① 提交撤销（先删，避免同一周「删了又新建」顺序错乱）
                removed.forEach(onRemove)
                // ② 只有表单真的产生了新内容才写：
                //    值本来就等于列表里那条时再写一次毫无意义，
                //    而且会让「只撤销、不改课」的用户被莫名加回一条。
                val unchanged = pendingExisting.any { it.sameContent(candidate) }
                if (unchanged) onDismiss() else onSave(candidate)
            }) {
                Text(
                    // 停课、调课都叫「确认」：这一屏统一是「提交本次改动」
                    "确认",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = CdsType.body, color = InkMid)
            }
        },
    )
}

@Composable
private fun ToggleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(if (selected) CdsBrand.fill.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.07f))
            .clickable(onClick = onClick)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            text,
            fontSize = CdsType.bodySm,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) CdsBrand.ink else InkMid,
        )
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = CdsType.bodySm, color = InkGray, modifier = Modifier.width(56.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = CdsType.body),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = InkDark,
                unfocusedTextColor = InkDark,
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        )
    }
}

private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
