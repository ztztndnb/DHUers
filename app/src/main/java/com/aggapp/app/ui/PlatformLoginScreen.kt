package com.aggapp.app.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aggapp.core.model.Platform
import com.aggapp.core.model.PlatformLoginState
import com.aggapp.platform.api.AppLog
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsBrand
import com.dhuers.app.ui.theme.cds.CdsFill
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsSurface
import com.dhuers.app.ui.theme.cds.CdsText

/**
 * 独立的「平台登录」二级菜单页。
 *
 * 从「快递 -> 我的」剥离出来作为全屏覆盖子页：
 * - 返回仅回到「我的」，不退出快递模块；
 * - 隐藏底部悬浮导航栏并适配 imePadding，输入验证码时视野完整无遮挡；
 * - 各服务商表单状态在 MineViewModel 按平台严格隔离，并用 key(expanded) 隔离输入法节点。
 */
@Composable
fun PlatformLoginScreen(
    vm: MineViewModel,
    initialPlatform: Platform = Platform.TAOBAO,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val focusManager = LocalFocusManager.current

    var expandedName by rememberSaveable(initialPlatform) { mutableStateOf(initialPlatform.name) }
    val expanded = Platform.entries.firstOrNull { it.name == expandedName && it.enabled }
        ?: Platform.entries.firstOrNull { it.enabled }
        ?: Platform.TAOBAO

    var jdPtKey by remember { mutableStateOf("") }
    var jdPin by remember { mutableStateOf("") }
    var sfToken by remember { mutableStateOf("") }

    // 点「刷新状态」给即时反馈，最多 4 秒自动复位
    var checkingLogin by remember { mutableStateOf(false) }
    LaunchedEffect(checkingLogin) {
        if (checkingLogin) {
            kotlinx.coroutines.delay(4000)
            checkingLogin = false
        }
    }

    val panelShape = RoundedCornerShape(CdsRadius.panel)

    Column(
        Modifier
            .fillMaxSize()
            .background(CdsSurface.s0)
            // 拦截底层点击穿透，避免误触下方底栏或主页内容
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // ===== 顶部导航栏 =====
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = CdsSpace.sm, end = CdsSpace.lg, top = CdsSpace.sm, bottom = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                focusManager.clearFocus()
                onBack()
            }) {
                Icon(
                    CdsIcons.AutoMirroredArrowBack,
                    contentDescription = "返回",
                    tint = CdsText.primary,
                )
            }
            Text(
                "平台登录",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = CdsText.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (checkingLogin) "检查中…" else "刷新状态",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (checkingLogin) CdsText.muted else CdsFill.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(CdsRadius.md))
                    .clickable(enabled = !checkingLogin) {
                        checkingLogin = true
                        vm.refreshLoginStates(force = true)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        // ===== 主内容区 =====
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 平台切换卡片行
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Platform.entries.filter { it.enabled }.forEach { p ->
                    val ls = state.loginStates[p]
                    val selected = expanded == p
                    val accent = com.aggapp.app.ui.theme.Brand.PlatformColor[p]
                        ?: MaterialTheme.colorScheme.primary
                    Card(
                        onClick = {
                            if (expanded != p) {
                                // 切换服务商时清除输入框焦点，避免输入法缓冲与焦点串到新平台表单
                                focusManager.clearFocus()
                                expandedName = p.name
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = panelShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) CdsBrand.soft else CdsSurface.s2,
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (selected) CdsBrand.border else CdsBorder.hairline,
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .background(accent, CircleShape),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    p.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = CdsText.primary,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                loginStatusLabel(ls),
                                fontSize = 11.sp,
                                color = loginStatusColor(ls),
                            )
                        }
                    }
                }
            }

            // 展开的平台区域（按平台 key 隔离组合树与 IME 会话，杜绝跨平台串行）
            // 已登录的服务商直接隐藏登录表单，只保留「退出登录」按钮
            key(expanded) {
                if (state.loginStates[expanded]?.loggedIn == true) {
                    OutlinedButton(
                        onClick = { vm.logout(expanded) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("退出登录", color = CdsRole.danger, fontWeight = FontWeight.Medium)
                    }
                } else {
                when (expanded) {
                    Platform.TAOBAO -> {
                        val tbForm = state.forms.of(Platform.TAOBAO)
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = panelShape,
                            colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                            border = BorderStroke(1.dp, CdsBorder.hairline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("淘宝（菜鸟驿站）短信登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = tbForm.phone,
                                    onValueChange = { vm.updatePhone(Platform.TAOBAO, it) },
                                    label = { Text("手机号") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Phone,
                                        imeAction = ImeAction.Next,
                                    ),
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = tbForm.smsCode,
                                        onValueChange = { vm.updateSmsCode(Platform.TAOBAO, it) },
                                        label = { Text("验证码") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Done,
                                        ),
                                    )
                                    Button(
                                        onClick = { vm.sendTaobaoSms(tbForm.phone) },
                                        modifier = Modifier.padding(top = 8.dp).height(56.dp),
                                        enabled = !state.busy,
                                    ) { Text("获取验证码", maxLines = 1, softWrap = false) }
                                }
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = { vm.loginTaobao(tbForm.smsCode) },
                                    enabled = !state.busy && state.smsSent && tbForm.smsCode.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("登录") }
                                LogoutRow(state.loginStates[Platform.TAOBAO]) { vm.logout(Platform.TAOBAO) }
                            }
                        }
                    }

                    Platform.JD -> {
                        val jdForm = state.forms.of(Platform.JD)
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = panelShape,
                            colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                            border = BorderStroke(1.dp, CdsBorder.hairline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                var showJdPaste by rememberSaveable { mutableStateOf(false) }
                                Text(
                                    if (showJdPaste) "京东 pt_key / pin 登录" else "京东 短信验证码登录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "pt_key 有效期约为 1 年",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                key(showJdPaste) {
                                    if (!showJdPaste) {
                                        OutlinedTextField(
                                            value = jdForm.phone,
                                            onValueChange = { vm.updatePhone(Platform.JD, it) },
                                            label = { Text("手机号") },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Phone,
                                                imeAction = ImeAction.Next,
                                            ),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = { vm.jdPrepareSms(jdForm.phone) },
                                            enabled = !state.busy && jdForm.phone.length == 11,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("获取验证码") }
                                        if (state.jdSmsSent) {
                                            Spacer(Modifier.height(8.dp))
                                            OutlinedTextField(
                                                value = jdForm.smsCode,
                                                onValueChange = { vm.updateSmsCode(Platform.JD, it) },
                                                label = { Text("短信验证码") },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Number,
                                                    imeAction = ImeAction.Done,
                                                ),
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Button(
                                                onClick = { vm.jdVerifySms(jdForm.smsCode) },
                                                enabled = !state.busy && jdForm.smsCode.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登录") }
                                        }
                                    } else {
                                        OutlinedTextField(
                                            value = jdPtKey,
                                            onValueChange = { jdPtKey = it },
                                            label = { Text("pt_key") },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedTextField(
                                            value = jdPin,
                                            onValueChange = { jdPin = it },
                                            label = { Text("pin") },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = { vm.loginJd(jdPtKey, jdPin) },
                                            enabled = !state.busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("保存") }
                                    }
                                }
                                state.jdCaptchaUrl?.let { url ->
                                    // 2026-10-21：本设备 Compose 容器内 WebView 不出帧，改用
                                    // 纯 View 原生 Activity 承载滑块，结果经静态回调回传 VM
                                    val ctx = LocalContext.current
                                    LaunchedEffect(url) {
                                        CaptchaActivity.onResult = { json ->
                                            if (json == null) vm.jdDismissCaptcha() else vm.jdOnCaptchaResult(json)
                                        }
                                        ctx.startActivity(
                                            android.content.Intent(ctx, CaptchaActivity::class.java)
                                                .putExtra(CaptchaActivity.EXTRA_URL, url),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = {
                                        focusManager.clearFocus()
                                        showJdPaste = !showJdPaste
                                    }) {
                                        Text(if (showJdPaste) "使用验证码登录" else "使用 pt_key / pin 登录")
                                    }
                                }
                                LogoutRow(state.loginStates[Platform.JD]) { vm.logout(Platform.JD) }
                            }
                        }
                    }

                    Platform.SF -> {
                        val sfForm = state.forms.of(Platform.SF)
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = panelShape,
                            colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                            border = BorderStroke(1.dp, CdsBorder.hairline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                var showSfPaste by rememberSaveable { mutableStateOf(false) }
                                Text(
                                    if (showSfPaste) "顺丰 YJY-Auth 登录" else "顺丰 短信验证码登录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(8.dp))
                                key(showSfPaste) {
                                    if (!showSfPaste) {
                                        OutlinedTextField(
                                            value = sfForm.phone,
                                            onValueChange = { vm.updatePhone(Platform.SF, it) },
                                            label = { Text("手机号") },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Phone,
                                                imeAction = ImeAction.Next,
                                            ),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            OutlinedTextField(
                                                value = sfForm.smsCode,
                                                onValueChange = { vm.updateSmsCode(Platform.SF, it) },
                                                label = { Text("验证码") },
                                                modifier = Modifier.weight(1f),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Number,
                                                    imeAction = ImeAction.Done,
                                                ),
                                            )
                                            Button(
                                                onClick = { vm.sfStartCaptcha(sfForm.phone) },
                                                enabled = !state.busy,
                                                modifier = Modifier.padding(top = 8.dp).height(56.dp),
                                            ) { Text("获取验证码", maxLines = 1, softWrap = false) }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = { vm.loginSfSms(sfForm.smsCode) },
                                            enabled = !state.busy && state.sfSmsSent && sfForm.smsCode.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("登录") }
                                    } else {
                                        OutlinedTextField(
                                            value = sfToken,
                                            onValueChange = { sfToken = it },
                                            label = { Text("YJY-Auth") },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = { vm.loginSf(sfToken) },
                                            enabled = !state.busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("保存") }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = {
                                        focusManager.clearFocus()
                                        showSfPaste = !showSfPaste
                                    }) {
                                        Text(if (showSfPaste) "使用验证码登录" else "使用 YJY-Auth 登录")
                                    }
                                }
                                LogoutRow(state.loginStates[Platform.SF]) { vm.logout(Platform.SF) }
                            }
                        }
                        // 顺丰极验滑块：改用原生 Activity（Compose 容器内 WebView 不出帧），成功后自动发码
                        val sfCtx = LocalContext.current
                        LaunchedEffect(state.sfGeetestOpen) {
                            if (state.sfGeetestOpen) {
                                CaptchaActivity.onResult = { json ->
                                    if (json == null) vm.sfDismissCaptcha() else vm.sfOnCaptchaResult(json)
                                }
                                sfCtx.startActivity(
                                    android.content.Intent(sfCtx, CaptchaActivity::class.java)
                                        .putExtra(CaptchaActivity.EXTRA_URL, "")
                                        .putExtra(CaptchaActivity.EXTRA_ASSET, true),
                                )
                            }
                        }
                    }

                    Platform.PDD -> {
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = panelShape,
                            colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                            border = BorderStroke(1.dp, CdsBorder.hairline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("拼多多（多多驿站）扫码登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "生成二维码后在拼多多 App 扫码登录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = { vm.startPddQrLogin() },
                                    enabled = !state.busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("生成二维码") }
                                LogoutRow(state.loginStates[Platform.PDD]) { vm.logout(Platform.PDD) }
                            }
                        }
                    }

                    Platform.RYLL -> {
                        val ryllForm = state.forms.of(Platform.RYLL)
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = panelShape,
                            colors = CardDefaults.cardColors(containerColor = CdsSurface.s2),
                            border = BorderStroke(1.dp, CdsBorder.hairline),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("如意邻里（圆通）短信验证码登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "发短信需先输图形验证码；身份码为静态码，登录一次后永久本地生成",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = ryllForm.phone,
                                    onValueChange = { vm.updatePhone(Platform.RYLL, it) },
                                    label = { Text("手机号") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Phone,
                                        imeAction = ImeAction.Next,
                                    ),
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    state.ryllVcodeBase64?.let { dataUrl ->
                                        val bmp = remember(dataUrl) { decodeDataUrlBitmap(dataUrl) }
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "图形验证码",
                                                modifier = Modifier
                                                    .width(132.dp)
                                                    .height(44.dp)
                                                    .clickable { vm.ryllFetchVcode() },
                                            )
                                        } else {
                                            Text("图形码解码失败", style = MaterialTheme.typography.bodySmall)
                                        }
                                    } ?: run {
                                        OutlinedButton(
                                            onClick = { vm.ryllFetchVcode() },
                                            enabled = !state.busy,
                                        ) { Text("获取图形码", maxLines = 1, softWrap = false) }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    OutlinedTextField(
                                        value = ryllForm.captcha,
                                        onValueChange = { vm.updateCaptcha(Platform.RYLL, it) },
                                        label = { Text("图形验证码") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Ascii,
                                            imeAction = ImeAction.Done,
                                        ),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = { vm.ryllSendSms(ryllForm.phone, ryllForm.captcha) },
                                    enabled = !state.busy && ryllForm.phone.length == 11 && ryllForm.captcha.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("发送短信验证码") }
                                if (state.ryllSmsSent) {
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = ryllForm.smsCode,
                                        onValueChange = { vm.updateSmsCode(Platform.RYLL, it) },
                                        label = { Text("短信验证码") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Done,
                                        ),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        onClick = { vm.ryllLogin(ryllForm.smsCode) },
                                        enabled = !state.busy && ryllForm.smsCode.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("登录") }
                                }
                                LogoutRow(state.loginStates[Platform.RYLL]) { vm.logout(Platform.RYLL) }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    // ===== 登录辅助弹窗（淘宝多账号 / 淘宝风控 / 拼多多扫码与二次验证）=====
    if (state.tbAccounts.isNotEmpty()) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.tbDismissAccountSelect() },
            confirmButton = {
                TextButton(onClick = { vm.tbDismissAccountSelect() }) { Text("取消") }
            },
            title = { Text("选择淘宝账号", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "该手机号绑定了多个账号，请选择要登录的账号",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.tbAccounts.forEach { acc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.tbSelectAccount(acc.uniqId) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                acc.nick.ifEmpty { "淘宝账号" },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            if (acc.mostFrequent) {
                                Text(
                                    "登录次数最多",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else if (acc.lastActiveTime.isNotEmpty()) {
                                Text(
                                    "最近活跃 ${acc.lastActiveTime}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
        )
    }

    if (state.tbRiskUrl != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.tbDismissRiskCheck() },
            confirmButton = {
                TextButton(onClick = { vm.tbDismissRiskCheck() }) { Text("关闭") }
            },
            title = { Text("安全验证", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            text = {
                androidx.compose.ui.viewinterop.AndroidView(
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    factory = { ctx ->
                        android.webkit.WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString =
                                "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                            val cm = android.webkit.CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            state.tbWebviewCookies.forEach { (u, c) -> cm.setCookie(u, c) }
                            cm.flush()
                            fun unbOf(ck: String): String? =
                                Regex("(?:^|; )unb=([^;]*)").find(ck)?.groupValues?.get(1)
                            val baseline = cm.getCookie("https://www.taobao.com/") ?: ""
                            val baselineUnb = unbOf(baseline)
                            AppLog.d("TB", "riskcheck webview open: riskUrl=${state.tbRiskUrl}")
                            AppLog.d("TB", "riskcheck baseline cookie: unb=${baselineUnb ?: "-"} present=${baselineUnb != null}")
                            val handler = android.os.Handler(android.os.Looper.getMainLooper())
                            var checkRuns = 0
                            var pageLeftRisk = false
                            fun pass(why: String) {
                                val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                                AppLog.d("TB", "riskcheck PASSED ($why) after $checkRuns polls: unb=${unbOf(ck) ?: "-"}")
                                vm.tbRiskCheckPassed(ck)
                            }
                            val check = object : Runnable {
                                override fun run() {
                                    checkRuns++
                                    val ck = cm.getCookie("https://www.taobao.com/") ?: ""
                                    val unb = unbOf(ck)
                                    val hasCookie2 = Regex("(?:^|; )cookie2=").containsMatchIn(ck)
                                    if (hasCookie2 && !unb.isNullOrBlank() && unb != baselineUnb) {
                                        pass("unb changed ${baselineUnb ?: "-"} -> $unb")
                                        return
                                    }
                                    if (pageLeftRisk) {
                                        pass("page left risk domain")
                                        return
                                    }
                                    if (checkRuns % 10 == 1) {
                                        AppLog.d("TB", "riskcheck waiting: poll#$checkRuns hasCookie2=$hasCookie2 unb=${unb ?: "-"} (baseline=${baselineUnb ?: "-"})")
                                    }
                                    handler.postDelayed(this, 1500)
                                }
                            }
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun onPageFinished(view: android.webkit.WebView, url: String) {
                                    AppLog.d("TB", "riskcheck page finished: $url")
                                    if (url.contains("login.m.taobao.com") || url.contains("/iv/")) {
                                        handler.postDelayed(check, 1500)
                                    } else {
                                        pageLeftRisk = true
                                        handler.postDelayed(check, 500)
                                    }
                                }
                            }
                            loadUrl(state.tbRiskUrl!!)
                            handler.postDelayed(check, 3000)
                        }
                    },
                )
            },
        )
    }

    if (state.pddQrOpen) {
        PddQrLoginDialog(
            state = state,
            onVerifySms = vm::pddVerifySms,
            onAnswerQuiz = vm::pddAnswerQuiz,
            onDismiss = vm::dismissPddQr,
        )
    }

    state.pddVerifyUrl?.let { url ->
        WebViewLoginDialog(
            title = "拼多多 安全验证",
            loginUrl = url,
            checkSuccess = vm::pddDetectLogin,
            onCredential = vm::onPddWebViewCredential,
            onDismiss = vm::pddDismissVerifyUrl,
            tip = null,
            desktopUa = true,
            clearCookies = true,
            actionLabel = "页面已提示通过？点此收尾登录",
            onAction = vm::pddManualFinishVerify,
        )
    }
}

internal fun loginStatusLabel(ls: PlatformLoginState?): String = when {
    ls == null -> "未检查"
    ls.loggedIn -> "已登录"
    ls.needRelogin -> "需重登"
    else -> "未登录"
}

internal fun loginStatusColor(ls: PlatformLoginState?) = when {
    ls?.loggedIn == true -> CdsRole.success
    ls?.needRelogin == true -> CdsRole.danger
    else -> CdsText.muted
}

@Composable
private fun LogoutRow(ls: PlatformLoginState?, onLogout: () -> Unit) {
    if (ls != null && (ls.loggedIn || ls.needRelogin)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onLogout) { Text("退出登录", color = CdsRole.danger) }
        }
    }
}

private fun decodeDataUrlBitmap(dataUrl: String): android.graphics.Bitmap? = try {
    val bytes = Base64.decode(dataUrl.substringAfter("base64,", ""), Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
} catch (_: Exception) {
    null
}
