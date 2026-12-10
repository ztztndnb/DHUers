package com.schedule.rachelding.ui.profile

import androidx.compose.foundation.Image
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.schedule.rachelding.BuildConfig
import com.schedule.rachelding.R
import com.schedule.rachelding.ui.MainUiState
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.schedule.rachelding.ui.common.AppAlertDialog

@Composable
internal fun LoadingHint(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandGreen)
        Text(text, color = InkGray, fontSize = CdsType.bodySm)
    }
}

@Composable
internal fun SyncSummary(state: MainUiState, onSync: () -> Unit) {
    val busy = state.syncing || state.backgroundSyncing
    val error = state.syncMessage ?: state.backgroundSyncError
    val status = when {
        busy -> "同步中"
        error != null -> "同步失败"
        state.settings.lastSyncAt > 0 -> "已同步"
        else -> "未同步"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(CdsRadius.xxl)).background(BrandGreenSoft).padding(CdsSpace.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
        Icon(CdsIcons.Sync, null, tint = BrandGreen, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text("当前状态：$status", color = InkDark, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold)
            val at = state.settings.lastSyncAt
            val time = if (at > 0) Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)) else "从未同步"
            Text("上次同步：$time", color = InkGray, fontSize = CdsType.caption, modifier = Modifier.padding(top = CdsSpace.hairline))
        }
        TextButton(onClick = onSync, enabled = !busy) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandGreen)
            else Text("立即同步", fontSize = CdsType.bodySm)
        }
    }
    error?.takeUnless { busy }?.let { SettingsHint(it, error = true) }
}

@Composable
internal fun AboutPage(
    openLicenses: () -> Unit,
    state: MainUiState,
    onCheckUpdate: () -> Unit,
    onOpenUpdate: (com.schedule.rachelding.data.update.UpdateInfo) -> Unit,
) {
    // 隐藏入口：长按版本区 → 输口令进开发者模式（「回家」日历由此解锁）
    var pwdDialog by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().padding(vertical = CdsSpace.sm)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { pwdDialog = true }) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), "课程表图标", Modifier.size(72.dp).clip(RoundedCornerShape(CdsRadius.xxl)).background(BrandGreenSoft))
        Text("DHUers", fontSize = CdsType.display, fontWeight = FontWeight.Bold, color = InkDark)
        Text("版本 ${BuildConfig.VERSION_NAME}", color = InkGray, fontSize = CdsType.body)
        // 原作者与上游来源署名：放在版本号下面，遵循 LICENSE 与 USE-POLICY.md。
        Text(
            "基于 SchedR (RachelDing) 修改",
            color = InkGray,
            fontSize = CdsType.body,
        )
    }
    com.schedule.rachelding.ui.update.UpdateRow(
        checking = state.updateChecking,
        latest = state.updateAvailable,
        hint = state.updateHint,
        hintError = state.updateHintError,
        onCheck = {
            // 已经查到新版本时再点一次，是「去看更新内容」而不是重新检查
            val found = state.updateAvailable
            if (found != null) onOpenUpdate(found) else onCheckUpdate()
        },
    )
    SettingsSection {
        SettingsItem(
            "开源许可",
            CdsIcons.Description,
            onClick = openLicenses,
            // 右侧感谢小字：两行，不占正文位置，
            // 小字 + 弱化颜色，不会和标题抢视线。
            value = "GitHub @f3ngka0-youwu\n提供开源帮助",
        )
    }
    SettingsHint("课表与成绩数据直连学校教务系统（支持东华大学 jwgl.dhu.edu.cn、天津工业大学 jwxs.tiangong.edu.cn 等）。教务凭据与会话仅加密保存在本机；学习通登录单独连接超星服务。")

    if (pwdDialog) DevUnlockDialog { pwdDialog = false }
}

@Composable
internal fun LicensesPage(model: ProfileInfoViewModel) {
    val state by model.licenses.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.loadLicenses() }
    if (state.loading) LoadingHint("正在读取开源许可…")
    state.error?.let {
        SettingsHint(it, error = true)
        TextButton(onClick = model::loadLicenses) { Text("重试") }
    }
    if (state.text.isNotBlank()) Text(state.text, fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid)
    if (!state.loading && state.error == null && state.text.isBlank()) SettingsHint("暂无许可信息")
}

@Composable
internal fun CourseManagement(state: MainUiState, model: MainViewModel) {
    val courses = state.schedule?.courses.orEmpty().sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
    val custom = state.settings.customCourses
    val hidden = state.settings.hiddenCourses
    var pendingDelete by remember { mutableStateOf<com.schedule.rachelding.data.model.CustomCourse?>(null) }
    SettingsHint("教务课程隐藏仅影响本地显示，不影响同步数据")
    if (hidden.isNotEmpty()) TextButton(onClick = model::restoreAllCourses) { Text("恢复全部隐藏课程") }
    if (courses.isEmpty() && custom.isEmpty()) SettingsHint(if (state.syncing || state.backgroundSyncing) "正在同步课程…" else "暂无课程数据，可先同步或在首页添加课程")
    if (courses.isNotEmpty()) SettingsSection("教务课程 · ${courses.size} 项") {
        courses.forEach { course ->
            val isHidden = course.stableKey in hidden
            Row(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(course.name, color = if (isHidden) InkGray else InkDark, fontSize = CdsType.body,
                        textDecoration = if (isHidden) TextDecoration.LineThrough else null)
                    val day = listOf("一", "二", "三", "四", "五", "六", "日").getOrElse(course.dayOfWeek - 1) { "?" }
                    Text("周$day 第${course.startPeriod}-${course.endPeriod}节 · ${course.place.ifBlank { "待定" }} · ${course.teacher.ifBlank { "—" }} · ${course.weeksText}",
                        color = InkGray, fontSize = CdsType.caption, lineHeight = 16.sp)
                }
                TextButton(onClick = { model.toggleCourseHidden(course.stableKey) }) { Text(if (isHidden) "显示" else "隐藏") }
            }
        }
    }
    if (custom.isNotEmpty()) SettingsSection("手动添加 · ${custom.size} 项") {
        custom.forEach { course ->
            Row(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(course.name, color = InkDark, fontSize = CdsType.body)
                    Text("第${course.startPeriod}-${course.endPeriod}节 · ${course.startWeek}-${course.endWeek}周", color = InkGray, fontSize = CdsType.caption)
                }
                TextButton(onClick = { pendingDelete = course }) { Text("删除", color = DangerFg) }
            }
        }
    }
    pendingDelete?.let { course ->
        AppAlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("删除手动课程？") },
            text = { Text(course.name) }, confirmButton = { TextButton(onClick = { model.removeCustomCourse(course); pendingDelete = null }) { Text("删除", color = DangerFg) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }, containerColor = CardWhite)
    }
}
