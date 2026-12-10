package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dhuers.app.data.WzzyPollLog
import com.dhuers.app.data.WzzyRepository
import com.dhuers.app.data.WzzyScoreFingerprint
import com.dhuers.app.data.local.WzzyKeepAliveState
import com.dhuers.app.data.local.WzzyKeepAliveStore
import com.dhuers.app.ui.common.AppAlertDialog
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 梧州「后台保持登录」设置页。
 *
 * 版式照 URP 那张 ScorePollPage：开关 / 轮询时段 / 运行状态 / 立即检查 / 运行日志。
 * 去掉的只有「服务器」那一栏（服务器探活、OCR、密钥状态都只对 URP 有意义）。
 *
 * 与 URP 的区别只有一个：这里的每一轮先探活，会话不通就跳过，不自动重登。
 */
@Composable
fun WzzyPollPage(
    repo: WzzyRepository?,
    baseUrl: String,
    account: String,
    password: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    pollStart: String,
    pollEnd: String,
    onStartChange: (String) -> Unit,
    onEndChange: (String) -> Unit,
    onBack: () -> Unit,
    /** 会话过期时唯一的出路：回成绩页立刻查询一次（会真正登录并建立会话） */
    onGoLogin: () -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val stateStore = remember { WzzyKeepAliveStore(ctx) }
    val logStore = remember { WzzyPollLog(ctx) }
    var state by remember { mutableStateOf(stateStore.read()) }
    var logText by remember { mutableStateOf(logStore.read()) }
    var checking by remember { mutableStateOf(false) }
    var editStart by remember { mutableStateOf(false) }
    var editEnd by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun fmt(ms: Long): String =
        if (ms <= 0) "还没有检查过"
        else SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(ms))

    /** 立即跑一轮：探活 → 抓成绩 → 比对（与后台同一套逻辑，只是手动触发） */
    fun runOnce() {
        if (checking || repo == null) return
        checking = true
        scope.launch {
            // 会话不在就替用户登录一次（与后台同一套）
            val ensured = withContext(Dispatchers.IO) {
                repo.ensureSession(baseUrl, account, password)
            }
            if (ensured.isFailure) {
                val msg = ensured.exceptionOrNull()?.message ?: "登录失败"
                logStore.append("手动检查：登录失败 — $msg")
                state = WzzyKeepAliveState(
                    System.currentTimeMillis(),
                    if (msg.contains("锁定")) "expired" else "error",
                    msg,
                )
                stateStore.write(state)
                logText = logStore.read()
                checking = false
                return@launch
            }
            logStore.append("手动检查：会话已就绪")
            val result = withContext(Dispatchers.IO) {
                repo.fetchScores(mode = "sjxz1", baseUrl = baseUrl, account = account, password = password)
            }
            result.onSuccess { (headers, rows) ->
                val current = fingerprintOf(headers, rows)
                val store = WzzyScoreFingerprint(ctx, account)
                val previous = store.load()
                val added = current.filterKeys { it !in previous }
                val changed = current.filter { (k, v) -> previous[k] != null && previous[k] != v }
                store.save(current)
                logStore.append(
                    "手动检查：${current.size} 门，新增 ${added.size}，更新 ${changed.size}",
                )
                state = WzzyKeepAliveState(
                    System.currentTimeMillis(), "alive",
                    "会话正常 · 共 ${current.size} 门 · 新增 ${added.size}、更新 ${changed.size}",
                )
            }.onFailure { e ->
                val msg = e.message ?: e.javaClass.simpleName
                logStore.append("手动检查失败：$msg")
                state = WzzyKeepAliveState(System.currentTimeMillis(), "error", msg)
            }
            stateStore.write(state)
            logText = logStore.read()
            checking = false
        }
    }

    Column(Modifier.fillMaxWidth().background(appBackground())) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(CdsRadius.xl)).clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(CdsIcons.ArrowBack, "返回", tint = InkDark, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Text("后台保持登录", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg)) {
            Spacer(Modifier.height(CdsSpace.xs))

            // ① 总开关
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("开启后台保持登录", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                        Spacer(Modifier.height(CdsSpace.hairline))
                        Text(
                            "每小时检查一次新成绩，发布时通知你；会话过期会自动替你登录一次",
                            fontSize = CdsType.caption, lineHeight = 14.sp, color = InkGray,
                        )
                    }
                    Spacer(Modifier.width(CdsSpace.sm))
                    Switch(
                        checked = enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.size(width = 44.dp, height = 26.dp),
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // ② 轮询时段
            Card {
                Column {
                    Text("轮询时段", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                    Spacer(Modifier.height(CdsSpace.hairline))
                    Text("只在时段内跑，过了自动停；跨零点也可以（如 22:00–06:00）", fontSize = CdsType.caption, color = InkGray)
                    Spacer(Modifier.height(CdsSpace.sm))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                        TimeRow("开始", pollStart, Modifier.weight(1f)) { editStart = true }
                        TimeRow("结束", pollEnd, Modifier.weight(1f)) { editEnd = true }
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // ③ 运行状态
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("上次检查", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                        Spacer(Modifier.height(CdsSpace.hairline))
                        Text(fmt(state.checkedAt), fontSize = CdsType.caption, color = InkMid)
                        if (state.note.isNotBlank()) {
                            Spacer(Modifier.height(CdsSpace.hairline))
                            Text(state.note, fontSize = CdsType.caption, lineHeight = 15.sp, color = InkGray)
                        }
                    }
                    // 会话过期时，光"检查"没有意义 —— 必须真正登录一次。
                    if (state.result == "expired" || state.result == "no_account") {
                        Text(
                            if (state.result == "no_account") "去填账号" else "去登录一次",
                            fontSize = CdsType.caption,
                            fontWeight = FontWeight.Medium,
                            color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(BrandGreen)
                                .emilTap(onTap = onGoLogin)
                                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                        )
                        Spacer(Modifier.width(CdsSpace.sm))
                    }
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(50))
                            .emilTap(enabled = !checking, onTap = { runOnce() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            CdsIcons.Refresh,
                            "立即检查",
                            tint = if (checking) InkGray.copy(alpha = 0.5f) else BrandGreen,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // ④ 运行日志
            Card {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("运行日志", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "清空",
                            fontSize = CdsType.caption,
                            color = InkMid,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    runCatching { java.io.File(ctx.filesDir, "wzzy_poll_log.txt").delete() }
                                    logText = ""
                                }
                                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                        )
                    }
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        logText.ifBlank {
                            "暂无日志。\n开启开关后每小时写一条，能看到每轮是否在时段内、会话是否还在、抓到几门。"
                        },
                        fontSize = CdsType.caption,
                        lineHeight = 16.sp,
                        color = InkGray,
                        modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.md))
            Text(
                "说明：每一轮先探活再抓取，会话过期会用你保存的账号自动登录一次。" +
                    "只有「账号被锁」或「密码错误」时才会自动暂停并通知你 —— " +
                    "这两种情况下继续重试只会把锁定时间拖长。",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
            )
            Spacer(Modifier.height(40.dp))
        }
    }

    if (editStart) TimeDialog("开始时间", pollStart, { editStart = false }) {
        onStartChange(it); editStart = false
    }
    if (editEnd) TimeDialog("结束时间", pollEnd, { editEnd = false }) {
        onEndChange(it); editEnd = false
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite).cdsTopHighlight()
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
    ) { content() }
}

@Composable
private fun TimeRow(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(Color0F)
            .emilTap(onTap = onClick)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(label, fontSize = CdsType.caption, color = InkGray)
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(value, fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = InkDark)
    }
}

private val Color0F = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.06f)

/** 时/分两个输入框，够用且不引入新的选择器依赖 */
@Composable
private fun TimeDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var h by remember { mutableStateOf(initial.substringBefore(":").ifBlank { "7" }) }
    var m by remember { mutableStateOf(initial.substringAfter(":", "0").ifBlank { "0" }) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Bold) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                OutlinedTextField(
                    value = h, onValueChange = { h = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("时") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = m, onValueChange = { m = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("分") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val hh = (h.toIntOrNull() ?: 7).coerceIn(0, 23)
                val mm = (m.toIntOrNull() ?: 0).coerceIn(0, 59)
                onConfirm("%02d:%02d".format(hh, mm))
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 课名 → 成绩（与后台 Worker 同一套解析） */
private fun fingerprintOf(headers: List<String>, rows: List<List<String>>): Map<String, String> {
    fun col(vararg keys: String) = headers.indexOfFirst { h -> keys.any { h.contains(it) } }
    val ci = col("课程名", "课程", "科目").takeIf { it >= 0 } ?: 0
    val si = col("成绩", "分数").takeIf { it >= 0 } ?: (headers.size - 1).coerceAtLeast(0)
    val out = LinkedHashMap<String, String>()
    for (r in rows) {
        val name = r.getOrNull(ci)?.trim().orEmpty()
        if (name.isBlank()) continue
        out[name] = r.getOrNull(si)?.trim().orEmpty()
    }
    return out
}
