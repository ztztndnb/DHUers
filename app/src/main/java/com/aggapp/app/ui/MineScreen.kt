package com.aggapp.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aggapp.app.di.AppGraph
import com.aggapp.core.model.Platform
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsFill
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsSurface
import com.dhuers.app.ui.theme.cds.CdsText
import kotlinx.coroutines.launch

/**
 * 「快递 -> 我的」主页：
 * - 「平台登录」独立菜单入口（摘要展示已登录数量与各平台状态，点击进入 [PlatformLoginScreen]）；
 * - 快递设置（取件码提醒、从短信读取取件码）；
 * - 调试日志导出。
 */
@Composable
fun MineScreen(
    vm: MineViewModel = viewModel(factory = AppGraph.mineFactory()),
    onOpenPlatformLogin: (Platform?) -> Unit = {},
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val enabledPlatforms = remember { Platform.entries.filter { it.enabled } }
    val loggedInCount = enabledPlatforms.count { state.loginStates[it]?.loggedIn == true }
    val hasNeedRelogin = enabledPlatforms.any { state.loginStates[it]?.needRelogin == true }
    val panelShape = RoundedCornerShape(CdsRadius.panel)

    // 点「重新检查」给即时反馈，最多 4 秒自动复位
    var checkingLogin by remember { mutableStateOf(false) }
    LaunchedEffect(checkingLogin) {
        if (checkingLogin) {
            kotlinx.coroutines.delay(4000)
            checkingLogin = false
        }
    }

    AggPage(
        title = "我的",
        subtitle = "账号管理与快递设置",
    ) { pagePad ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = pagePad.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ===== 「平台登录」菜单入口卡片 =====
            Card(
                Modifier.fillMaxWidth(),
                shape = panelShape,
                colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                border = BorderStroke(1.dp, CdsBorder.hairline),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    // 顶部主入口行：点击进入「平台登录」独立菜单
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPlatformLogin(null) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "平台登录",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CdsText.primary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                when {
                                    hasNeedRelogin -> "部分服务商登录已过期，点击重新登录"
                                    loggedInCount == enabledPlatforms.size && enabledPlatforms.isNotEmpty() ->
                                        "全部 ${enabledPlatforms.size} 个服务商已登录"
                                    else -> "已登录 $loggedInCount / ${enabledPlatforms.size} 个服务商，点击管理"
                                },
                                fontSize = 12.sp,
                                color = if (hasNeedRelogin) CdsRole.danger else CdsText.muted,
                            )
                        }
                        Icon(
                            CdsIcons.AutoMirroredKeyboardArrowRight,
                            contentDescription = "进入平台登录",
                            tint = CdsText.muted,
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = CdsBorder.hairline,
                    )

                    // 快捷状态总览：点任一服务商直接进入并选中对应平台
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        enabledPlatforms.forEach { p ->
                            val ls = state.loginStates[p]
                            val accent = com.aggapp.app.ui.theme.Brand.PlatformColor[p]
                                ?: MaterialTheme.colorScheme.primary
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(CdsRadius.md))
                                    .clickable { onOpenPlatformLogin(p) }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .background(accent, CircleShape),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        p.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = CdsText.primary,
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    loginStatusLabel(ls),
                                    fontSize = 11.sp,
                                    color = loginStatusColor(ls),
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = CdsBorder.hairline,
                    )

                    Text(
                        if (checkingLogin) "正在检查…" else "重新检查所有登录态",
                        fontSize = 13.sp,
                        color = if (checkingLogin) CdsText.muted else CdsFill.accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !checkingLogin) {
                                checkingLogin = true
                                vm.refreshLoginStates(force = true)
                            }
                            .padding(vertical = 11.dp),
                    )
                }
            }

            // ===== 快递设置：两个开关（取件码提醒 / 短信取件） =====
            var notifyOn by remember { mutableStateOf(com.aggapp.app.ExpressSettings.notifyEnabled(context)) }
            var smsOn by remember { mutableStateOf(com.aggapp.app.ExpressSettings.smsEnabled(context)) }
            val scope = rememberCoroutineScope()
            val smsPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { granted ->
                smsOn = granted
                com.aggapp.app.ExpressSettings.setSmsEnabled(context, granted)
                if (granted) {
                    scope.launch {
                        com.aggapp.app.sms.SmsCodeExtractor.scanAndMerge(context)
                    }
                }
            }
            Card(
                Modifier.fillMaxWidth(),
                shape = panelShape,
                colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                border = BorderStroke(1.dp, CdsBorder.hairline),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("快递", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CdsText.primary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("取件码提醒", fontSize = 14.sp, color = CdsText.primary)
                            Text(
                                "每 60 分钟检查一次，只有出现新取件码才通知；夜间不打扰",
                                fontSize = 12.sp,
                                color = CdsText.muted,
                            )
                        }
                        Switch(
                            checked = notifyOn,
                            onCheckedChange = {
                                notifyOn = it
                                com.aggapp.app.ExpressSettings.setNotifyEnabled(context, it)
                            },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("从短信读取取件码", fontSize = 14.sp, color = CdsText.primary)
                            Text(
                                "读取近 3 天短信里的取件码与驿站，仅存本机",
                                fontSize = 12.sp,
                                color = CdsText.muted,
                            )
                        }
                        Switch(
                            checked = smsOn,
                            onCheckedChange = { want ->
                                if (want) {
                                    val ok = androidx.core.content.ContextCompat.checkSelfPermission(
                                        context,
                                        android.Manifest.permission.READ_SMS,
                                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                    if (ok) {
                                        smsOn = true
                                        com.aggapp.app.ExpressSettings.setSmsEnabled(context, true)
                                        scope.launch {
                                            com.aggapp.app.sms.SmsCodeExtractor.scanAndMerge(context)
                                        }
                                    } else {
                                        smsPermLauncher.launch(android.Manifest.permission.READ_SMS)
                                    }
                                } else {
                                    smsOn = false
                                    com.aggapp.app.ExpressSettings.setSmsEnabled(context, false)
                                }
                            },
                        )
                    }
                }
            }

            // ===== 调试日志导出 =====
            OutlinedButton(
                onClick = { vm.exportDebugLog() },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("导出日志", fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}
