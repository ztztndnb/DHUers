package com.schedule.rachelding.ui.welcome

import androidx.compose.animation.AnimatedContent
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.schedule.rachelding.SyncScheduler
import com.schedule.rachelding.R
import kotlinx.coroutines.delay
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.ui.MainUiState
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.common.ServiceMessage
import com.schedule.rachelding.ui.login.TeachingLoginForm
import com.schedule.rachelding.ui.navigation.LocalPredictiveBack
import com.schedule.rachelding.ui.navigation.PageStack
import com.schedule.rachelding.ui.navigation.PageMotion
import com.schedule.rachelding.ui.profile.*
import com.schedule.rachelding.ui.theme.*
import com.schedule.rachelding.ui.xuexitong.XuexitongLogin
import com.schedule.rachelding.ui.xuexitong.XuexitongNotificationPermissionEffect
import com.schedule.rachelding.ui.xuexitong.XuexitongViewModel

private enum class WelcomeStep(val label: String, val title: String, val subtitle: String) {
    INTRO("欢迎", "欢迎使用 DHUers", "课程、日程与提醒，一站搞定"),
    TEACHING("教务", "连接教务账户", "使用学校教务系统的学号和密码，导入本学期课表。"),
    SERVICES("服务", "连接校园服务", "学习通账户单独管理，登录后可汇总作业、签到与课程公告。"),
    PREFERENCES("偏好", "按你的习惯看课表", "调整常用设置，之后也能在“我的”里修改。"),
    READY("完成", "设置好了", "你的校园日常，准备就绪。"),
}

@Composable
fun WelcomeScreen(mainModel: MainViewModel) {
    val main by mainModel.state.collectAsStateWithLifecycle()
    // Same activity-scoped models as the bottom navigation and account settings.
    val xuexitongModel: XuexitongViewModel = viewModel()
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    XuexitongNotificationPermissionEffect(xuexitongModel)
    var step by rememberSaveable { mutableIntStateOf(main.settings.welcomeStep) }
    var service by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    val holder = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val busy = main.loginBusy || main.firstFetchActive || main.welcomeSaving ||
        xuexitong.busy

    fun go(next: Int) {
        keyboard?.hide()
        service = null
        step = next.coerceIn(0, WelcomeStep.entries.lastIndex)
        mainModel.setWelcomeStep(step)
    }
    fun back() {
        keyboard?.hide()
        if (!main.loginBusy && !main.firstFetchActive && !main.welcomeSaving) {
            if (service != null) service = null else go(step - 1)
        }
    }
    LaunchedEffect(xuexitong.loggedIn) {
        if (service == "xuexitong" && xuexitong.loggedIn) {
            service = null
        }
    }

    val pages = WelcomeStep.entries.take(step + 1).map { it.name } + listOfNotNull(service)
    WelcomeTheme {
        CompositionLocalProvider(LocalPredictiveBack provides main.settings.predictiveBack) {
            val isService = service != null
            val current = WelcomeStep.entries[step]
            val canContinue = !busy && (current != WelcomeStep.TEACHING ||
                (main.loggedIn && !main.firstFetchFailed))
            WelcomeLayout(
                step = current,
                onBack = if (current == WelcomeStep.INTRO) null else ::back,
                backEnabled = !main.loginBusy && !main.firstFetchActive && !main.welcomeSaving,
                nextLabel = when {
                    isService -> "返回账户列表"
                    current == WelcomeStep.INTRO -> "开始设置"
                    current == WelcomeStep.READY -> if (main.loggedIn) "开始使用" else "完成并去登录"
                    else -> "下一步"
                },
                nextEnabled = if (isService) !busy else canContinue,
                saving = main.welcomeSaving,
                onNext = {
                    if (isService) { keyboard?.hide(); service = null }
                    else if (current == WelcomeStep.READY) mainModel.finishWelcome()
                    else go(current.ordinal + 1)
                },
                // 跳过：任何一步都能一步到位直接进主界面。
                // 以前只在「教务登录」且没登录时才给，导致第一次装完必须
                // 一路点到底；现在偏好、教务、学习通都可以不填就跳过。
                skip = if (current != WelcomeStep.READY && !busy)
                    ({ mainModel.finishWelcome() }) else null,
                error = main.welcomeError,
                servicePage = isService,
            ) {
                PageStack(pages, ::back, motion = PageMotion.WELCOME) { page ->
                    holder.SaveableStateProvider(page) {
                        val current = if (page == "xuexitong") WelcomeStep.SERVICES else WelcomeStep.valueOf(page)
                        WelcomeBody(step = current,
                            title = when (page) {
                                "xuexitong" -> "登录学习通账户"
                                else -> current.title
                            },
                            subtitle = when (page) {
                                "xuexitong" -> "登录后自动汇总作业、签到与课程公告，课表页会显示通知卡片。"
                                else -> when {
                                    current == WelcomeStep.TEACHING &&
                                        com.schedule.rachelding.data.local.isDhuBaseUrl(main.settings.baseUrl) ->
                                        "通过东华大学统一身份认证（CAS）登录，导入本学期课表。"
                                    current == WelcomeStep.READY && !main.loggedIn ->
                                        "偏好已保存，接下来登录教务账户即可查看课程。"
                                    else -> current.subtitle
                                }
                            },
                            isService = page == "xuexitong",
                        ) {
                            when (page) {
                                "xuexitong" -> {
                                    XuexitongLogin(xuexitong, xuexitongModel, showHeading = false, submitLabel = "登录学习通")
                                    ServiceMessage(xuexitong.message, xuexitong.error)
                                }
                                else -> when (current) {
                                    WelcomeStep.INTRO -> WelcomeIntro()
                                    WelcomeStep.TEACHING -> TeachingSetup(main, mainModel)
                                    WelcomeStep.SERVICES -> {
                                        SettingsSection {
                                            SetupAccountItem("学习通账户", CdsIcons.Notifications,
                                                if (xuexitong.loggedIn) maskAccount(xuexitong.phone) else "自动汇总作业、签到与课程公告",
                                                xuexitong.loggedIn && !xuexitong.sessionExpired, xuexitong.busy) { service = "xuexitong" }
                                        }
                                    }
                                    WelcomeStep.PREFERENCES -> {
                                        SettingsSection {
                                            SettingsSwitchItem("显示周末", CdsIcons.DateRange,
                                                "显示周六、周日", main.settings.showWeekend,
                                                mainModel::setShowWeekend, divider = true, subtitleColor = InkMid)
                                        }
                                        SettingsSection("学期与作息") {
                                            val term = main.term ?: TermCalculator.autoTerm()
                                            SettingsItem("第一周第一天", CdsIcons.Event,
                                                value = mainModel.termStartOf(main.settings, term).toString(), divider = true, valueColor = InkMid) { editor = "date" }
                                            SettingsItem("学期周数", CdsIcons.CalendarMonth,
                                                value = "${main.settings.termWeeks} 周", divider = true, valueColor = InkMid) { editor = "weeks" }
                                            SettingsItem("上课时间", CdsIcons.Schedule,
                                                "查看并调整每一节课的时间") { editor = "periods" }
                                        }
                                        val isDhu = com.schedule.rachelding.data.local.isDhuBaseUrl(main.settings.baseUrl)
                                        if (isDhu) {
                                            SettingsHint("东华大学通过统一身份认证（CAS）登录，课表在登录后导入并保存在本机。")
                                        } else if (main.settings.passwordEnc.isBlank()) {
                                            SettingsHint("教务登录需要验证码，课表在登录时导入一次即可。")
                                        }
                                    }
                                    WelcomeStep.READY -> {
                                        val isDhu = com.schedule.rachelding.data.local.isDhuBaseUrl(main.settings.baseUrl)
                                        ReadyMark()
                                        SettingsSection("账户连接") {
                                            SetupStatus(
                                                "教务账户",
                                                if (main.loggedIn) (if (isDhu) "已登录" else "已保存") else "稍后登录",
                                                main.loggedIn,
                                            )
                                            SetupStatus("学习通账户", if (xuexitong.loggedIn) "已登录" else "稍后登录", xuexitong.loggedIn && !xuexitong.sessionExpired)
                                        }
                                        SettingsSection("课表偏好") {
                                            SettingsValue("显示周末", if (main.settings.showWeekend) "开启" else "关闭", InkMid)
                                            SettingsValue("课表来源", com.schedule.rachelding.data.local.schoolSourceLabel(main.settings.baseUrl), InkMid)
                                            SettingsValue("学期周数", "${main.settings.termWeeks} 周", InkMid)
                                        }
                                        SettingsHint("学习通通知可在课程页卡片中查看；教务课表在登录后导入一次。")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ProfileEditors(editor, main.settings,
            mainModel.termStartOf(main.settings, main.term ?: TermCalculator.autoTerm()), mainModel) { editor = null }
    }
}

@Composable
private fun WelcomeLayout(
    step: WelcomeStep, onBack: (() -> Unit)?, backEnabled: Boolean,
    nextLabel: String, nextEnabled: Boolean, saving: Boolean, onNext: () -> Unit,
    skip: (() -> Unit)?, error: String?, servicePage: Boolean, content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .98f else 1f, tween(if (pressed) 80 else 160), label = "welcome-button")
    Column(Modifier.fillMaxSize().background(appBackground())
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                if (onBack != null) IconButton(onClick = onBack, enabled = backEnabled) {
                    Icon(CdsIcons.AutoMirroredArrowBack, "上一步", tint = InkDark)
                }
            }
            Text("初次设置", color = InkMid, fontSize = CdsType.body, modifier = Modifier.weight(1f))
            Text("${step.ordinal + 1} / ${WelcomeStep.entries.size}", color = InkMid, fontSize = CdsType.bodySm)
        }
        WelcomeProgressBar(step)
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = CdsSpace.sm, bottom = CdsSpace.lg)) {
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, fontSize = CdsType.bodySm,
                modifier = Modifier.padding(bottom = CdsSpace.sm))
            Button(onClick = onNext, enabled = nextEnabled, interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().height(52.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                shape = RoundedCornerShape(CdsRadius.xxl), colors = ButtonDefaults.buttonColors(containerColor = BrandGreen)) {
                if (saving) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else {
                    AnimatedContent(nextLabel, transitionSpec = {
                        fadeIn(tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSnap)) togetherWith fadeOut(tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durFast))
                    }, label = "welcome-action-label") { label ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(CdsSpace.sm))
                            Icon(CdsIcons.AutoMirroredArrowForward, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                if (skip != null) TextButton(onClick = skip) { Text("暂时跳过", color = InkMid) }
                else {
                    val hint = when {
                        servicePage -> "可以稍后登录"
                        step == WelcomeStep.SERVICES -> "可跳过，之后也能添加"
                        step == WelcomeStep.READY -> "之后可在“我的”中修改设置"
                        else -> null
                    }
                    if (hint != null) Text(hint, color = InkMid, fontSize = CdsType.bodySm)
                }
            }
        }
    }
}

@Composable
private fun WelcomeProgressBar(step: WelcomeStep) {
    val position by animateFloatAsState(step.ordinal.toFloat(), tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSheet, easing = FastOutSlowInEasing), label = "welcome-step-marker")
    Column(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.xl, vertical = CdsSpace.sm)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = (maxWidth - 24.dp) / WelcomeStep.entries.size
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                WelcomeStep.entries.forEach { _ ->
                    Box(Modifier.width(width).height(3.dp).clip(CircleShape).background(Hairline))
                }
            }
            Box(Modifier.offset(x = (width + 6.dp) * position).width(width).height(3.dp)
                .clip(CircleShape).background(BrandGreen))
        }
        Row(Modifier.fillMaxWidth().padding(top = CdsSpace.sm), horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
            WelcomeStep.entries.forEach { item -> Text(item.label, Modifier.weight(1f),
                color = if (item == step) BrandGreen else InkMid, textAlign = TextAlign.Center,
                fontSize = CdsType.bodySm, fontWeight = if (item == step) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

@Composable
private fun WelcomeBody(step: WelcomeStep, title: String, subtitle: String, isService: Boolean,
    content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val centered = !isService && step == WelcomeStep.INTRO
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(horizontal = CdsSpace.xl, vertical = CdsSpace.xl),
            verticalArrangement = Arrangement.spacedBy(20.dp, if (centered) Alignment.CenterVertically else Alignment.Top)) {
            if (step != WelcomeStep.INTRO) Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
                    Text(title, color = InkDark, fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                    if (step == WelcomeStep.SERVICES && !isService) Text("可选", color = BrandGreen, fontSize = CdsType.bodySm,
                        modifier = Modifier.clip(RoundedCornerShape(CdsRadius.composer)).background(BrandGreenSoft).padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs))
                }
                Text(subtitle, color = InkMid, fontSize = CdsType.body, lineHeight = 22.sp)
            }
            content()
        }
    }
}

@Composable
private fun WelcomeIntro() {
    IntroReveal(0, scale = true) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_app_logo), "DHUers App 图标", modifier = Modifier.size(128.dp))
        }
    }
    IntroReveal(70) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
            Text(WelcomeStep.INTRO.title, color = InkDark, fontSize = CdsType.numLg, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text(WelcomeStep.INTRO.subtitle, color = InkMid, fontSize = CdsType.body, lineHeight = 22.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
    IntroReveal(140) {
        SettingsSection {
            WelcomeFeature("课程", "教务同步与课表", CdsIcons.CalendarMonth)
        }
    }
}

@Composable
private fun IntroReveal(delayMillis: Long, scale: Boolean = false, content: @Composable () -> Unit) {
    var appeared by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { Animatable(if (appeared) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!appeared) {
            appeared = true
            delay(delayMillis)
            reveal.animateTo(1f, tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSheet, easing = FastOutSlowInEasing))
        }
    }
    Box(Modifier.fillMaxWidth().graphicsLayer {
        alpha = reveal.value
        translationY = (1f - reveal.value) * 16.dp.toPx()
        scaleX = if (scale) .96f + .04f * reveal.value else 1f
        scaleY = scaleX
    }) { content() }
}

@Composable
private fun WelcomeFeature(title: String, detail: String, icon: ImageVector) {
    Row(Modifier.fillMaxWidth().padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
        Icon(icon, null, tint = BrandGreen, modifier = Modifier.size(22.dp))
        Text(title, color = InkDark, fontSize = CdsType.title, fontWeight = FontWeight.Medium)
        Text(detail, color = InkMid, fontSize = CdsType.body, lineHeight = 20.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TeachingSetup(state: MainUiState, model: MainViewModel) {
    when {
        state.firstFetchActive -> WelcomeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = BrandGreen, strokeWidth = 2.dp)
                Text("正在登录并同步课程", color = InkDark, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(CdsSpace.md))
            Text(state.fetchLogs.lastOrNull() ?: "正在连接教务系统…", color = InkMid, fontSize = CdsType.body, lineHeight = 20.sp)
        }
        state.loggedIn && !state.firstFetchFailed -> {
            WelcomeCard {
                Icon(CdsIcons.CheckCircle, null, tint = BrandGreen, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(CdsSpace.md))
                Text(if (state.schedule != null) "教务账户已连接" else "教务账户已保存",
                    color = InkDark, fontSize = CdsType.display, fontWeight = FontWeight.Bold)
                Text(state.schedule?.student?.name?.takeIf { it.isNotBlank() } ?: maskAccount(state.settings.account),
                    color = InkMid, modifier = Modifier.padding(top = CdsSpace.xs))
                Text(if (state.schedule != null) "课表已同步，点击下一步继续设置。" else "稍后可在“我的 → 同步与数据”中获取课程。",
                    color = InkGray, fontSize = CdsType.bodySm, lineHeight = 18.sp, modifier = Modifier.padding(top = CdsSpace.sm))
            }
        }
        else -> {
            if (state.firstFetchFailed) WelcomeCard {
                Text("课表暂未获取成功", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                Text(state.fetchLogs.lastOrNull() ?: "请检查网络和教务账户后重试", color = InkMid, fontSize = CdsType.bodySm,
                    lineHeight = 18.sp, modifier = Modifier.padding(top = CdsSpace.sm))
                Row {
                    TextButton(onClick = model::retryFirstFetch) { Text("重试同步") }
                    TextButton(onClick = model::skipFirstFetch) { Text("稍后同步") }
                }
            }
            TeachingLoginForm(model, if (state.firstFetchFailed) "重新登录并同步" else "登录并同步课表")
            SettingsHint("账户信息加密保存在本机，课表直连学校教务系统。")
        }
    }
}

@Composable
private fun SetupAccountItem(title: String, icon: ImageVector, subtitle: String,
    connected: Boolean, busy: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !connected && !busy, onClick = onClick).padding(CdsSpace.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
        Icon(icon, null, tint = BrandGreen, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
            Text(title, color = InkDark, fontSize = CdsType.title, fontWeight = FontWeight.Medium)
            Text(subtitle, color = InkMid, fontSize = CdsType.body, lineHeight = 20.sp)
        }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else if (connected) Icon(CdsIcons.CheckCircle, "已登录", tint = BrandGreen, modifier = Modifier.size(22.dp))
        else Text("登录", color = BrandGreen, fontSize = CdsType.body, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ReadyMark() {
    Box(Modifier.fillMaxWidth().padding(vertical = CdsSpace.sm), contentAlignment = Alignment.Center) {
        Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_app_logo), null, modifier = Modifier.size(64.dp))
            Icon(CdsIcons.CheckCircle, "设置完成", tint = BrandGreen,
                modifier = Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape).background(CardWhite).cdsTopHighlight())
        }
    }
}

@Composable
private fun SetupStatus(title: String, status: String, connected: Boolean) {
    Row(Modifier.fillMaxWidth().padding(CdsSpace.lg), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = InkDark, fontSize = CdsType.body, modifier = Modifier.weight(1f))
        Text(status, color = if (connected) BrandGreen else InkMid, fontSize = CdsType.body)
    }
}
