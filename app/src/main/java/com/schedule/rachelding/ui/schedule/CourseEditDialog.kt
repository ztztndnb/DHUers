package com.schedule.rachelding.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.schedule.rachelding.data.model.CourseBlock
import com.schedule.rachelding.data.model.CustomCourse
import com.schedule.rachelding.ui.common.GlassDialogButton
import com.schedule.rachelding.ui.common.GlassDialogPanel
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsRole
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsSurface
import com.schedule.rachelding.ui.theme.cds.CdsText
import com.schedule.rachelding.ui.theme.cds.CdsType

/**
 * 课程信息编辑弹窗。
 *
 * 用途：教务系统抓下来的课程经常缺字段（教师待定、教室待定），
 * 或者老师临时换教室。之前只能去「排课」页手动重建一门课，
 * 现在在详情页直接改。
 *
 * 设计取舍：
 *  · 只改「能被覆盖的展示字段」——课程名、教师、教室；
 *  · 时间保持只读，周次可调整；
 *  · 保存后写成一条 [CustomCourse] 覆盖同名课程，而不是去改
 *    教务缓存的原始数据 —— 缓存下次同步会全量覆盖，
 *    改缓存等于白改；覆盖层才是能长期生效的做法。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditDialog(
    course: CourseBlock,
    onDismiss: () -> Unit,
    onSave: (CustomCourse) -> Unit,
) {
    var name by remember { mutableStateOf(course.name) }
    var teacher by remember { mutableStateOf(course.teacher) }
    var place by remember { mutableStateOf(course.place) }
    var campus by remember { mutableStateOf(course.campus) }
    var startWeek by remember {
        mutableStateOf((course.weeks.minOrNull() ?: 1).toString())
    }
    var endWeek by remember {
        mutableStateOf((course.weeks.maxOrNull() ?: 16).toString())
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        val n = name.trim()
        if (n.isBlank()) {
            error = "课程名不能为空"
            return
        }
        val sw = startWeek.trim().toIntOrNull()
        val ew = endWeek.trim().toIntOrNull()
        if (sw == null || ew == null || sw < 1 || ew > 30 || sw > ew) {
            error = "周次范围不对（1–30，且起始不大于结束）"
            return
        }
        // ★ 单双周必须保住。教务课有的是「单周上」，weeks 里只有奇数周；
        //   这里只给出「起始周／结束周」两个输入框，如果按 sw..ew 全周次生成，
        //   保存后这门课会悄悄变成每周都上 —— 改个结束周顺手把单双周弄丢，
        //   比原来「改了不生效」更难发现。
        //   判据：原有 weeks 全奇数 → 单周；全偶数 → 双周；否则就是普通每周课。
        val oddOnly = course.weeks.isNotEmpty() && course.weeks.all { it % 2 == 1 }
        val evenOnly = !oddOnly && course.weeks.isNotEmpty() && course.weeks.all { it % 2 == 0 }
        onSave(
            CustomCourse(
                name = n,
                place = place.trim(),
                teacher = teacher.trim(),
                dayOfWeek = course.dayOfWeek,
                startPeriod = course.startPeriod,
                endPeriod = course.endPeriod,
                startWeek = sw,
                endWeek = ew,
                oddOnly = oddOnly,
                evenOnly = evenOnly,
            ),
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val shape = RoundedCornerShape(topStart = CdsRadius.composer, topEnd = CdsRadius.composer)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = shape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        SyncSystemBarIcons()
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding()) {
            GlassDialogPanel(
                title = "编辑课程",
                description = "保存后会覆盖这门课的显示信息，不影响教务原始数据；下次从教务重新同步也不会丢。",
                modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.94f),
                shape = shape,
                handle = { BottomSheetDefaults.DragHandle() },
                actions = {
                    GlassDialogButton("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                    GlassDialogButton("保存", onClick = { save() }, modifier = Modifier.weight(1f), primary = true)
                },
            ) {
                Field("课程名", name) { name = it }

                // 时间保持只读。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("时间", fontSize = CdsType.bodySm, color = CdsText.secondary, modifier = Modifier.width(56.dp))
                    Text(
                        "${DAY_NAMES[course.dayOfWeek - 1]} " +
                            "第 ${course.startPeriod}–${course.endPeriod} 节",
                        fontSize = CdsType.body,
                        color = CdsText.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    Column(Modifier.weight(1f)) {
                        Field("起始周", startWeek, KeyboardType.Number) { startWeek = it }
                    }
                    Column(Modifier.weight(1f)) {
                        Field("结束周", endWeek, KeyboardType.Number) { endWeek = it }
                    }
                }
                Field("教师", teacher) { teacher = it }
                Field("地点", place) { place = it }
                Field("校区", campus) { campus = it }
                if (error != null) {
                    Text(error.orEmpty(), fontSize = CdsType.bodySm, color = CdsRole.danger)
                }
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
        Text(
            label,
            fontSize = CdsType.bodySm,
            color = CdsText.secondary,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = CdsType.body),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            shape = CdsRadius.shapeXl,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = CdsText.primary,
                unfocusedTextColor = CdsText.primary,
                focusedBorderColor = CdsBrand.ink,
                cursorColor = CdsBrand.ink,
                focusedContainerColor = CdsSurface.s1,
                unfocusedContainerColor = CdsSurface.s1,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        )
    }
}

/** 与课表页保持一致的星期名称 */
private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
