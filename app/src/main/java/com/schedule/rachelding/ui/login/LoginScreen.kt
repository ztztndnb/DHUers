package com.schedule.rachelding.ui.login

import android.graphics.BitmapFactory
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.data.local.URP_BASE_URL
import com.schedule.rachelding.data.local.SCHOOL_PRESETS
import com.schedule.rachelding.data.local.SchoolPreset
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.TimetableApp
import com.schedule.rachelding.ui.common.EmilRoute
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.theme.cds.CdsMotion
import com.schedule.rachelding.ui.theme.cds.CdsReduceMotion
import kotlinx.coroutines.delay

@Composable
fun LoginScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appContainer = remember(context) {
        (context.applicationContext as TimetableApp).container
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(com.schedule.rachelding.ui.theme.SageBg)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                // ★ imePadding 必须在 verticalScroll **之前**。
                //
                // 原来这里只有 verticalScroll、没有 imePadding：
                // Manifest 里 MainActivity 虽然是 adjustResize，窗口会随键盘缩短，
                // 但 Compose 侧不知道要留出那块高度，内容仍按整屏排版，
                // 于是验证码那一行正好落在键盘背后（截图里就是这个现象）。
                //
                // 顺序不能反：先按键盘高度缩短可视区，再在矮容器里滚动。
                // 若写成 .verticalScroll(...).imePadding()，只是给滚动内容
                // 加了底部空白，滚到底仍然停在键盘后面。
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CdsSpace.xl)
        ) {
            Spacer(Modifier.height(40.dp))

            // 品牌区
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(BrandGreenSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.CalendarMonth,
                    contentDescription = null,
                    tint = BrandGreen,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(CdsSpace.md))
            Text("SchedR", fontSize = CdsType.numLg, fontWeight = FontWeight.Bold, color = InkDark)
            Text("登录教务系统，导入本学期课表", fontSize = CdsType.body, color = InkMid)
            Spacer(Modifier.height(CdsSpace.xl))

            TeachingLoginForm(viewModel)

            Spacer(Modifier.height(CdsSpace.md))
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.md),
            ) {
                TextButton(onClick = { viewModel.reopenWelcome() }, enabled = !state.loginBusy) {
                    Text("欢迎与初次设置", fontSize = CdsType.bodySm, color = InkMid)
                }
                TextButton(onClick = { viewModel.enterGuestMode() }, enabled = !state.loginBusy) {
                    Text("跳过登录", fontSize = CdsType.bodySm, color = InkGray)
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "账号密码仅保存在本机（系统级加密存储），\n课表数据直连学校教务系统获取",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (state.dhuLoginRequired) {
            EmilRoute("dhu_cas_login_screen") {
                DhuCasLoginSheet(
                    dhu = appContainer.dhu,
                    onSuccess = viewModel::completeDhuLogin,
                    onDismiss = viewModel::cancelDhuLogin,
                )
            }
        }
    }
}

@Composable
internal fun TeachingLoginForm(viewModel: MainViewModel, submitLabel: String = "登录") {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var account by rememberSaveable { mutableStateOf(state.settings.account) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var remember by rememberSaveable { mutableStateOf(true) }
    var baseUrl by rememberSaveable { mutableStateOf(state.settings.baseUrl) }
    /** 学校选择弹窗开关 */
    var showSchoolPicker by remember { mutableStateOf(false) }
    /** 当前选中的学校（按 baseUrl 反查，找不到则为 null） */
    val currentSchool: SchoolPreset? = SCHOOL_PRESETS.firstOrNull {
        it.baseUrl.trimEnd('/').equals(baseUrl.trimEnd('/'), ignoreCase = true)
    }
    val isDhu = isDhuBaseUrl(baseUrl)
    var captcha by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.composer))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
            .padding(20.dp)
    ) {
        FieldLabel("学校")
        SchoolField(
            title = currentSchool?.name ?: SCHOOL_PRESETS.first().name,
            tag = currentSchool?.short ?: SCHOOL_PRESETS.first().short,
            onClick = { showSchoolPicker = true },
        )

        if (isDhu) {
            // 东华采用学校官方 CAS 网页认证，不采集或本地保存学生密码
            Spacer(Modifier.height(CdsSpace.md))
            Text(
                "通过东华大学统一身份认证网页登录，支持学号密码与企业微信扫码，密码不保存在应用内。",
                fontSize = CdsType.bodySm,
                lineHeight = 19.sp,
                color = InkMid,
            )
            Spacer(Modifier.height(CdsSpace.lg))
            Button(
                onClick = { viewModel.beginDhuLogin(baseUrl.trim()) },
                enabled = !state.loginBusy && !state.syncing,
                shape = RoundedCornerShape(CdsRadius.composer),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text("前往东华统一身份认证登录", fontSize = CdsType.title, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Spacer(Modifier.height(CdsSpace.md))
            FieldLabel("学号")
            OutlinedTextField(
                value = account,
                onValueChange = { account = it },
                placeholder = { Text("请输入学号", color = InkGray) },
                singleLine = true,
                shape = RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xl),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
                colors = focusColors(),
            )

            Spacer(Modifier.height(CdsSpace.md))
            FieldLabel("密码")
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = { Text("请输入密码", color = InkGray) },
                singleLine = true,
                shape = RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xl),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Icon(
                        if (showPassword) CdsIcons.VisibilityOff else CdsIcons.Visibility,
                        contentDescription = "显示/隐藏密码",
                        tint = InkGray,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { showPassword = !showPassword },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = focusColors(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { remember = !remember }
                    .padding(top = CdsSpace.xs),
            ) {
                Checkbox(
                    checked = remember,
                    onCheckedChange = { remember = it },
                    colors = CheckboxDefaults.colors(checkedColor = BrandGreen),
                )
                Text("记住密码，下次导入免输入", fontSize = CdsType.body, color = InkMid)
            }


            if (state.captchaRequired) {
                Spacer(Modifier.height(CdsSpace.md))
                FieldLabel("验证码")
                // ★ 键盘弹出后主动把输入框推进视野。
                //
                // imePadding 解决的是「容器不知道要给键盘让位」，
                // 但内容变矮之后还要有人告诉滚动容器「把这一行滚上来」。
                // OutlinedTextField 自带的 bringIntoView 只在光标移动时触发，
                // 键盘刚弹起那一帧并不可靠，所以这里显式请求一次。
                // 用的是带 Rect 的重载语义（内部按元素位置计算），
                // 不会像裸 bringIntoView() 那样只保证边缘可见。
                val captchaBringIntoView = remember { BringIntoViewRequester() }
                val captchaScope = rememberCoroutineScope()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = captcha,
                        onValueChange = { captcha = it.filter(Char::isLetterOrDigit).take(6) },
                        placeholder = { Text("图中字符", color = InkGray) },
                        singleLine = true,
                        shape = RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xl),
                        modifier = Modifier
                            .weight(1f)
                            .bringIntoViewRequester(captchaBringIntoView)
                            .onFocusChanged { fs ->
                                if (fs.isFocused) {
                                    captchaScope.launch {
                                        // 等键盘高度稳定一帧，再请求滚动
                                        kotlinx.coroutines.delay(120)
                                        runCatching { captchaBringIntoView.bringIntoView() }
                                    }
                                }
                            },
                        colors = focusColors(),
                    )
                    Spacer(Modifier.width(CdsSpace.sm))
                    val bitmap = remember(state.captchaImage) {
                        state.captchaImage?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "验证码图片",
                            modifier = Modifier
                                .size(width = 120.dp, height = 44.dp)
                                .clip(RoundedCornerShape(CdsRadius.lg))
                                .clickable { viewModel.refreshCaptcha() },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { viewModel.refreshCaptcha() }) {
                        Text("换一张", fontSize = CdsType.bodySm, color = InkMid)
                    }
                    TextButton(onClick = { captcha = ""; viewModel.cancelCaptcha() }) {
                        Text("取消", fontSize = CdsType.bodySm, color = InkGray)
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            Button(
                onClick = {
                    if (state.captchaRequired) {
                        viewModel.submitCaptcha(captcha)
                    } else {
                        viewModel.login(account.trim(), password, baseUrl.trim(), remember)
                    }
                },
                enabled = !state.loginBusy,
                shape = RoundedCornerShape(CdsRadius.composer),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                if (state.loginBusy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(submitLabel, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        state.loginError?.let { message ->
            Spacer(Modifier.height(CdsSpace.sm))
            Text(
                message,
                fontSize = CdsType.bodySm,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // ── 学校选择弹窗（Emil 口径：modal 居中缩放、200ms ease-out、按压 0.985）
    //
    //  几条约束：
    //   · 不从 scale(0) 出现 —— 0.96 起步，保留「看得见的一团」的实体感
    //   · 入场 200ms ease-out（CdsMotion.base），关掉动效时直接落终态
    //   · 每行错峰 30ms，克制；不是 70ms 那种弹幕感
    //   · 整行可点 + 按压缩放，反馈 120ms
    if (showSchoolPicker) {
        Dialog(
            onDismissRequest = { showSchoolPicker = false },
            properties = DialogProperties(
                decorFitsSystemWindows = false,
                usePlatformDefaultWidth = false,
            ),
        ) {
            SyncSystemBarIcons()

            val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
            LaunchedEffect(Unit) {
                enter.animateTo(
                    1f,
                    tween(CdsMotion.durBase, easing = CdsMotion.EaseOut),
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
                    .graphicsLayer {
                        val p = enter.value
                        alpha = p
                        val s = 0.96f + 0.04f * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * 10.dp.toPx()
                    }
                    .clip(RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xxl))
                    .background(CardWhite).cdsTopHighlight()
                    .border(
                        0.5.dp,
                        com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline,
                        RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xxl),
                    )
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.lg),
            ) {
                Text(
                    "选择学校",
                    fontSize = CdsType.title,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                    modifier = Modifier.padding(start = CdsSpace.xs),
                )
                Text(
                    "选学校即选教务系统，地址会自动填好",
                    fontSize = CdsType.caption,
                    lineHeight = 16.sp,
                    color = InkGray,
                    modifier = Modifier.padding(start = CdsSpace.xs, top = CdsSpace.hairline, bottom = CdsSpace.sm),
                )

                SCHOOL_PRESETS.forEachIndexed { index, preset ->
                    val picked = currentSchool?.baseUrl == preset.baseUrl
                    SchoolOptionRow(
                        name = preset.name,
                        note = preset.note,
                        selected = picked,
                        index = index,
                        onClick = {
                            baseUrl = preset.baseUrl
                            captcha = ""
                            if (state.captchaRequired) viewModel.cancelCaptcha()
                            viewModel.setBaseUrl(preset.baseUrl)
                            showSchoolPicker = false
                        },
                    )
                }

                Spacer(Modifier.height(CdsSpace.xs))
                TextButton(
                    onClick = { showSchoolPicker = false },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("取消", fontSize = CdsType.body, color = InkMid)
                }
            }
        }
    }

}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        fontSize = CdsType.bodySm,
        fontWeight = FontWeight.SemiBold,
        color = InkMid,
        modifier = Modifier.padding(bottom = CdsSpace.xs),
    )
}

/**
 * 只读字段框样式的学校入口：单行、整块可点。
 *
 * 原来是两行（学校名 + 副标题），比学号/密码框高出 20dp，
 * 摆在最上面把整个表单压得很重。收成单行后与输入框同宽但更矮，
 * 副标题信息挪到弹窗里（选择时才需要看）。
 */
@Composable
private fun SchoolField(title: String, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xl)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    /* 按压反馈：0.985 缩放 + 120ms ease-out，与全站按钮同源 */
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(
            CdsReduceMotion.scale(CdsMotion.durSnap),
            easing = CdsMotion.EaseOut,
        ),
        label = "schoolFieldPress",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline, shape)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            fontSize = CdsType.title,
            color = InkDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (tag.isNotBlank()) {
            Text(tag, fontSize = CdsType.caption, color = InkGray)
            Spacer(Modifier.width(CdsSpace.sm))
        }
        Icon(
            CdsIcons.ExpandMore,
            contentDescription = "切换学校",
            tint = InkGray,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 一行学校选项。
 *
 * 动效取值（Emil 口径）：
 *   · 按压 0.985 / 120ms ease-out —— 只做「听到了」的确认，不做强调
 *   · 入场每行错峰 30ms、位移 6dp、140ms —— 克制，避免弹幕感
 *   · 动效关闭时全部瞬时落位
 */
@Composable
private fun SchoolOptionRow(
    name: String,
    note: String,
    selected: Boolean,
    index: Int,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(
            CdsReduceMotion.scale(CdsMotion.durSnap),
            easing = CdsMotion.EaseOut,
        ),
        label = "schoolRowPress",
    )
    val appear = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (CdsReduceMotion.enabled) delay(index * 30L)
        appear.animateTo(
            1f,
            tween(CdsReduceMotion.scale(140), easing = CdsMotion.EaseOut),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = appear.value
                translationY = (1f - appear.value) * 6.dp.toPx()
            }
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (selected) BrandGreenSoft else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                fontSize = CdsType.body,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = InkDark,
            )
            Text(
                note,
                fontSize = CdsType.caption,
                lineHeight = 15.sp,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = BrandGreen),
        )
    }
}

@Composable
private fun focusColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandGreen,
    cursorColor = BrandGreen,
    unfocusedContainerColor = CardWhite,
    focusedContainerColor = CardWhite,
)
