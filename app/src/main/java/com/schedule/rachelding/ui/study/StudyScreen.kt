package com.schedule.rachelding.ui.study

import androidx.compose.animation.core.animateFloatAsState
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsRole
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.R
import com.schedule.rachelding.data.ScoreCache
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.dhu.DhuRepository
import com.schedule.rachelding.data.local.StudyNoteStore
import com.schedule.rachelding.data.local.StudySection
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.ui.theme.appBackground
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.data.local.SCHOOL_PRESETS
import com.schedule.rachelding.data.local.SchoolPreset
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.common.emilTap
import com.schedule.rachelding.ui.glass.liquidPress
import com.schedule.rachelding.ui.common.AppAlertDialog
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.cds.CdsMotion
import com.schedule.rachelding.ui.theme.cds.CdsReduceMotion

/**
 * 学习页：校内学业相关内容的聚合入口。
 *
 * 结构：
 *   ① 顶部校徽 + 校名
 *   ② 菜单栏（成绩 / 考试 / 六级 / 考研）
 *   ③ 选中项的内容区
 *
 * 四个菜单的内容形态：
 *   成绩、考试 → 教务系统实时抓取（会话失效时弹验证码框补齐登录）
 *   六级、考研 → 便签墙（本地存储，不挂教务）
 */
@Composable
fun StudyScreen(
    urp: UrpRepository? = null,
    /** 梧州（青果）仓库；成绩页按 backend 分流时用 */
    wzzy: com.schedule.rachelding.data.WzzyRepository? = null,
    /** 东华大学本科教务仓库；成绩与考场查询按学校分流时用 */
    dhu: DhuRepository? = null,
    notes: StudyNoteStore? = null,
    cache: ScoreCache? = null,
    /** 是否已开启「后台保持登录」前台服务 */
    heartbeatServiceOn: Boolean = false,
    /** 切换「后台保持登录」 */
    onToggleHeartbeatService: (Boolean) -> Unit = {},
    /** 当前设置，供轮询面板读时段配置 */
    pollSettings: com.schedule.rachelding.data.local.AppSettings =
        com.schedule.rachelding.data.local.AppSettings(),
    /** 改轮询开始时间 */
    onPollStartChange: (String) -> Unit = {},
    /** 改轮询结束时间 */
    onPollEndChange: (String) -> Unit = {},
    /** 「回家」日历：默认隐藏，开发者模式里打开后才有这一栏 */
    showHome: Boolean = false,
    pickStore: PickOverrideStore? = null,
    kaoyanRepo: com.schedule.rachelding.data.kaoyan.KaoyanRepository? = null,
    kaoyanPlan: com.schedule.rachelding.data.kaoyan.KaoyanPlanStore? = null,
    kaoyanScore: com.schedule.rachelding.data.kaoyan.SchoolScoreRepository? = null,
    kaoyanProfile: com.schedule.rachelding.data.kaoyan.KaoyanProfileStore? = null,
    /** 当前设置：学习页校名/英文名都跟随它反查，和教务登录保持一致 */
    settings: com.schedule.rachelding.data.local.AppSettings =
        com.schedule.rachelding.data.local.AppSettings(),
    /** 点了校名里的学校：切换教务地址，与登录页同一个动作 */
    onPickSchool: (String) -> Unit = {},
    /**
     * 首页常用应用跳过来时指定的栏位（0 成绩 / 1 考试 / 2 六级 / 3 考研 / 4 回家）。
     * null 表示不是跳转进来的，保持用户上次停留的栏。
     */
    focusSection: Int? = null,
    /** 已经按请求切好栏，通知上层清掉标记 */
    onFocusConsumed: () -> Unit = {},

    /**
     * 学习页自己的学校地址与账号。
     *
     * ★ 与 [settings] 里的 baseUrl/account 不是一回事：
     *   那边是课表来源，这边是「查成绩/考试用哪所学校」。
     *   学习页切学校只改这一组，课表不会被搬走。
     */
    studyBaseUrl: String = "",
    studyAccount: String = "",
    studyPassword: String = "",
    /** 为当前学校记一次账号（切到梧州后可在这里填梧州学号） */
    onSaveStudyCreds: (String, String) -> Unit = { _, _ -> },
    /** 课表缓存记录的来源地址；用来发现「设置被切走、课表还是老学校」的脏状态 */
    scheduleSourceBaseUrl: String = "",
    /** 一键把教务设置改回课表来源（修脏状态） */
    onFixScheduleBaseUrl: (String) -> Unit = {},
    /** 梧州「后台保持登录」 */
    keepAliveOn: Boolean = false,
    onToggleKeepAlive: (Boolean) -> Unit = {},
    wzzyPollStart: String = "07:00",
    wzzyPollEnd: String = "23:00",
    onWzzyPollStartChange: (String) -> Unit = {},
    onWzzyPollEndChange: (String) -> Unit = {},
) {
    var selected by rememberSaveable { mutableStateOf(0) }

    // 跨 tab 跳转：只在带了明确栏位时生效，消费一次立刻清掉，
    // 否则用户下次自己滑到别的栏、切回来又会被拽回去。
    LaunchedEffect(focusSection) {
        val target = focusSection ?: return@LaunchedEffect
        selected = target.coerceIn(0, 4)
        onFocusConsumed()
    }
    val view = LocalView.current

    val ctx = LocalContext.current

    // ── 校徽：默认内置图，长按可从相册换一张（存 filesDir，覆盖默认）──────
    val badgeFile = remember { java.io.File(ctx.filesDir, "school_badge.png") }
    var badgeTick by remember { mutableIntStateOf(0) }
    val badgePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    badgeFile.outputStream().use { outs -> ins.copyTo(outs) }
                }
            }
            badgeTick++
        }
    }
    val badgeBitmap: ImageBitmap? = remember(badgeTick) {
        if (badgeFile.exists()) {
            android.graphics.BitmapFactory.decodeFile(badgeFile.absolutePath)
                ?.let { it.asImageBitmap() }
        } else null
    }

    // ── 学校：跟随教务地址反查，和登录页同一份数据 ────────────────────
    // 校名跟着「学习页学校」走：学习页对谁查成绩，头图就显示谁
    val effectiveStudyBase = studyBaseUrl.ifBlank { settings.baseUrl }
    val school: SchoolPreset? = remember(effectiveStudyBase) {
        SCHOOL_PRESETS.firstOrNull {
            it.baseUrl.trimEnd('/').equals(effectiveStudyBase.trimEnd('/'), ignoreCase = true)
        }
    }
    // 学习页学校与课表学校不一致时提示一句，免得用户以为课表也换了
    val studyDiffersFromSchedule = effectiveStudyBase.trimEnd('/')
        .equals(settings.baseUrl.trimEnd('/'), ignoreCase = true).not()
    var showStudyCredDialog by remember { mutableStateOf(false) }
    var showSchoolPicker by remember { mutableStateOf(false) }

    // 内置校徽按学校走：东华 / 梧州 / 天大各有一张，未识别学校回落到天津那张
    val defaultBadgeRes = when {
        school?.short == "DHU" || isDhuBaseUrl(effectiveStudyBase) -> R.drawable.dhu_badge
        school?.baseUrl?.contains("222.217.195.24") == true ||
            school?.baseUrl?.contains("wzzy", ignoreCase = true) == true -> R.drawable.wzzy_badge
        else -> R.mipmap.tgu_badge
    }

    if (showSchoolPicker) {
        SchoolPickerDialog(
            current = school,
            onPick = { picked ->
                onPickSchool(picked.baseUrl)
                showSchoolPicker = false
            },
            onDismiss = { showSchoolPicker = false },
        )
    }

    // 震动统一走 View.performHapticFeedback + KEYBOARD_TAP。
    // 不用 Compose 的 HapticFeedbackType.TextHandleMove：那档在荣耀/华为 ROM 上
    // 被归类成「文本光标移动」，会被系统静默忽略（项目里踩过一次，见 MainScaffold）。
    // FLAG_IGNORE_GLOBAL_SETTING 保证系统触感总开关关闭时也能响。
    val haptic: () -> Unit = {
        view.performHapticFeedback(
            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
    }

    val menus = buildList {
        add(StudyMenu("成绩", CdsIcons.EmojiEvents))
        add(StudyMenu("考试", CdsIcons.School))
        // 六级用自定义 CET 图标（试卷 + 折角），比通用「翻译」更贴题
        add(StudyMenu("六级", null, customIcon = R.drawable.ic_cet))
        add(StudyMenu("考研", CdsIcons.TrendingUp))
        // 回家：家长接送日历。默认隐藏，开发者模式里打开才追加到最后
        if (showHome) add(StudyMenu("回家", CdsIcons.Home))
    }

    // 结构：固定头部（校徽 + 菜单栏）+ 可滚动内容。
    //
    // 之前整页是一个 verticalScroll 的 Column，校徽和菜单栏跟着一起滚走，
    // 切 Tab 还得先滚回顶部。现在把头部拆出滚动区，只让内容滚，
    // 首帧观感不变（Spacer 复现原来的间距），下滑时头部稳稳钉住。
    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        Spacer(Modifier.height(CdsSpace.md))

        SchoolHeader(
            school = school,
            badge = badgeBitmap,
            defaultBadge = defaultBadgeRes,
            onPickBadge = {
                badgePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onResetBadge = {
                // 长按复原：删掉自定义图，回落到当前学校的内置校徽
                runCatching { badgeFile.delete() }
                badgeTick++
            },
            onPickSchool = { showSchoolPicker = true },
        )

        Spacer(Modifier.height(CdsSpace.lg))

        StudyMenuBar(
            menus = menus,
            selected = selected,
            onSelect = { selected = it },
            haptic = haptic,
        )

        Spacer(Modifier.height(CdsSpace.lg))

        // 脏状态提示：设置里的教务地址和课表来源不是同一所。
        // 这时候同步会按设置去抓，抓回来的课表会把现有课程覆盖掉 —— 必须说清楚。
        val dirtySchedule = scheduleSourceBaseUrl.isNotBlank() &&
            scheduleSourceBaseUrl.trimEnd('/')
                .equals(settings.baseUrl.trimEnd('/'), ignoreCase = true).not()
        if (dirtySchedule) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsSpace.lg)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(CdsRole.danger.copy(alpha = 0.12f))
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "课表来自 ${hostOf(scheduleSourceBaseUrl)}，但「我的 → 教务系统账户」里现在填的是 " +
                            "${hostOf(settings.baseUrl)}。同步会按后者抓取，可能覆盖现有课表 —— " +
                            "只想查另一所学校的话，留在学习页切换即可，别改教务设置。",
                        fontSize = CdsType.caption,
                        lineHeight = 16.sp,
                        color = CdsRole.danger,
                    )
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        "改回 ${hostOf(scheduleSourceBaseUrl)}",
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CdsRole.danger)
                            .emilTap(onTap = { onFixScheduleBaseUrl(scheduleSourceBaseUrl) })
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                    )
                }
            }
            Spacer(Modifier.height(CdsSpace.sm))
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            // 按学校分流成绩与考场：东华走 CAS 会话 + 5.0 绩点接口，天大走 URP，梧州走金智。
            val dhuSchool = school?.short == "DHU" || isDhuBaseUrl(effectiveStudyBase)
            val urpSchool = school?.short == "URP"
            val jzSchool = school?.short == "金智"

            // 在 IO 线程异步解析东华会话学号，避免在组合阶段触发文件读取与 Keystore 解密阻塞主线程
            val dhuAccount by produceState(
                initialValue = studyAccount,
                dhu,
                effectiveStudyBase,
                studyAccount,
            ) {
                value = withContext(Dispatchers.IO) {
                    dhu?.cachedSession()?.studentCode
                }?.takeIf { it.isNotBlank() } ?: studyAccount
            }

            // 学习页切学校时同步切换 ScoreCache 命名空间，防止东华成绩/考场与天大或梧州缓存串写
            val studyCacheScope = remember(
                dhuSchool,
                dhuAccount,
                effectiveStudyBase,
                studyAccount,
                settings.baseUrl,
                settings.account,
            ) {
                val accountKey = when {
                    dhuSchool -> dhuAccount
                    effectiveStudyBase.trimEnd('/').equals(settings.baseUrl.trimEnd('/'), ignoreCase = true) ->
                        studyAccount.ifBlank { settings.account }
                    else -> studyAccount
                }
                ScoreCache.scopeOf(effectiveStudyBase, accountKey)
            }
            // 在副作用中同步共享 ScoreCache.scope，遵守 Compose 组合阶段纯函数约束
            LaunchedEffect(cache, studyCacheScope) {
                cache?.scope = studyCacheScope
            }

            when (selected) {
                0 -> when {
                    dhuSchool -> DhuScoreSection(
                        dhu = dhu,
                        cache = cache,
                        haptic = haptic,
                        baseUrl = effectiveStudyBase,
                        cacheScope = studyCacheScope,
                    )
                    urpSchool -> ScoreSection(
                        urp = urp,
                        cache = cache,
                        haptic = haptic,
                        heartbeatServiceOn = heartbeatServiceOn,
                        onToggleHeartbeatService = onToggleHeartbeatService,
                        pollSettings = pollSettings,
                        onPollStartChange = onPollStartChange,
                        onPollEndChange = onPollEndChange,
                    )
                    jzSchool -> if (studyAccount.isBlank()) {
                        NeedStudyAccountCard(
                            schoolName = school?.name ?: "当前学校",
                            onSetup = { showStudyCredDialog = true },
                        )
                    } else {
                        WzzyScoreSection(
                            repo = wzzy,
                            baseUrl = effectiveStudyBase,
                            account = studyAccount,
                            password = studyPassword,
                            onChangeAccount = { showStudyCredDialog = true },
                            keepAliveEnabled = keepAliveOn,
                            onToggleKeepAlive = onToggleKeepAlive,
                            pollStart = wzzyPollStart,
                            pollEnd = wzzyPollEnd,
                            onPollStartChange = onWzzyPollStartChange,
                            onPollEndChange = onWzzyPollEndChange,
                            notes = notes,
                            haptic = haptic,
                        )
                    }
                    else -> UnsupportedSection("成绩查询", school?.name ?: "当前学校")
                }
                1 -> when {
                    dhuSchool -> DhuExamSection(
                        dhu = dhu,
                        cache = cache,
                        notes = notes,
                        haptic = haptic,
                        baseUrl = effectiveStudyBase,
                        cacheScope = studyCacheScope,
                    )
                    urpSchool -> ExamSection(urp = urp, cache = cache, notes = notes, haptic = haptic)
                    jzSchool -> if (studyAccount.isBlank()) {
                        NeedStudyAccountCard(
                            schoolName = school?.name ?: "当前学校",
                            onSetup = { showStudyCredDialog = true },
                        )
                    } else {
                        WzzyScoreSection(
                            repo = wzzy,
                            exam = true,
                            baseUrl = effectiveStudyBase,
                            account = studyAccount,
                            password = studyPassword,
                            onChangeAccount = { showStudyCredDialog = true },
                            keepAliveEnabled = keepAliveOn,
                            onToggleKeepAlive = onToggleKeepAlive,
                            pollStart = wzzyPollStart,
                            pollEnd = wzzyPollEnd,
                            onPollStartChange = onWzzyPollStartChange,
                            onPollEndChange = onWzzyPollEndChange,
                            notes = notes,
                            haptic = haptic,
                        )
                    }
                    else -> UnsupportedSection("考试安排", school?.name ?: "当前学校")
                }
                2 -> StickyNotePage(StudySection.SIX, notes = notes, haptic = haptic)
                3 -> KaoyanPage(
                    repo = kaoyanRepo,
                    scoreRepo = kaoyanScore,
                    profileStore = kaoyanProfile,
                    planStore = kaoyanPlan,
                    notes = notes,
                    haptic = haptic,
                )
                else -> if (showHome) HomeCalendarScreen(store = pickStore, haptic = haptic)
            }

            Spacer(Modifier.height(120.dp))
        }
    }

    if (showStudyCredDialog) {
        StudyCredDialog(
            schoolName = school?.name ?: "当前学校",
            initialAccount = studyAccount,
            onDismiss = { showStudyCredDialog = false },
            onSave = { a, pwd ->
                onSaveStudyCreds(a, pwd)
                showStudyCredDialog = false
            },
        )
    }
}

/**
 * 「这所学校还没有账号」。
 *
 * 切到另一所学校时，学习页拿不到能用的学号。这里不装作能查，
 * 直接把「填一次」的入口摆在原地 —— 账号按学校分开记，填过就不用再填。
 */
/** 只取主机名，提示条里不出现完整 http 路径 */
private fun hostOf(url: String): String =
    runCatching { java.net.URI(url).host ?: url }.getOrDefault(url).ifBlank { url }

@Composable
private fun NeedStudyAccountCard(schoolName: String, onSetup: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsSpace.lg, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$schoolName 还没有登录账号",
            fontSize = CdsType.body,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
        )
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "学习页的账号按学校分开记，填一次以后切回来还能用。课表不受影响。",
            fontSize = CdsType.bodySm,
            lineHeight = 18.sp,
            color = InkGray,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(CdsSpace.md))
        Text(
            "填写账号",
            fontSize = CdsType.body,
            color = Color.White,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(CdsBrand.fill)
                .liquidPress(pressedScale = 0.985f) { onSetup() }
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
        )
    }
}

/** 学习页账号输入框：账号 + 密码，密码走 Crypto 加密后落盘 */
@Composable
private fun StudyCredDialog(
    schoolName: String,
    initialAccount: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var account by remember { mutableStateOf(initialAccount) }
    var password by remember { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$schoolName 账号", fontSize = CdsType.title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = { Text("学号") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(CdsSpace.sm))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    "只保存在本机，用于这台设备上的成绩 / 考试查询。" +
                        "密码连续输错 5 次会被学校锁定 24 小时，填之前先确认。",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = account.isNotBlank() && password.isNotBlank(),
                onClick = { onSave(account.trim(), password) },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 当前学校还没接入的板块占位。
 *
 * 保留页壳（菜单、tab 都在），只是不抓数据、不显示只属于 URP 的开关 ——
 * 否则用户点进来会看到一个必然失败的刷新按钮和一份空列表。
 */
@Composable
private fun UnsupportedSection(title: String, schoolName: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = CdsSpace.huge),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            CdsIcons.Info,
            contentDescription = null,
            tint = InkGray,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "$schoolName 暂未接入$title",
            fontSize = CdsType.body,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
        )
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "课表、上课提醒、回家日历不受影响。\n成绩与考试要等适配金智教务后再开放。",
            fontSize = CdsType.bodySm,
            lineHeight = 18.sp,
            color = InkGray,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** 一条菜单项。
 *
 * icon 为 null 时改用 [customIcon]（drawable 资源），
 * 用于 CET 这种没有合适 Material 图标的场景。
 */
private data class StudyMenu(
    val label: String,
    val icon: ImageVector?,
    val customIcon: Int? = null,
)

/**
 * 顶部校徽 + 校名。
 *
 * 校徽来自学校官网 https://www.tiangong.edu.cn/_upload/site/00/0c/12/logo.png
 * 原图 265×66 横版（徽标 + 校名），已裁出左侧 62×62 独立徽标，
 * 生成 mipmap-* 五档 tgu_badge.png。
 */
@Composable
private fun SchoolHeader(
    school: SchoolPreset?,
    badge: ImageBitmap?,
    defaultBadge: Int,
    onPickBadge: () -> Unit,
    onResetBadge: () -> Unit,
    onPickSchool: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 校徽：点一下换图（相册），长按复原成当前学校的内置校徽
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .combinedClickable(onClick = onPickBadge, onLongClick = onResetBadge),
        ) {
            if (badge != null) {
                Image(
                    bitmap = badge,
                    contentDescription = "校徽（自定义，长按复原）",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Image(
                    painter = painterResource(id = defaultBadge),
                    contentDescription = "校徽（点击可更换）",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }

        Spacer(Modifier.width(CdsSpace.md))

        // 校名：点一下切学校（= 切教务地址），名称与英文名都跟着变
        Column(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.lg))
                .clickable { onPickSchool() }
                .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
        ) {
            Text(
                school?.name ?: "自定义学校",
                fontSize = CdsType.display,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                school?.english.orEmpty().ifBlank { "CUSTOM SERVER" },
                fontSize = CdsType.caption,
                fontWeight = FontWeight.Medium,
                color = InkGray,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 横向菜单栏。选中项实心胶囊 + 白字，未选中透明底 + 次级文字，
 * 与 App 其它分段控件保持同一套语言。
 */
@Composable
private fun StudyMenuBar(
    menus: List<StudyMenu>,
    selected: Int,
    onSelect: (Int) -> Unit,
    haptic: () -> Unit,
) {
    // 横向可滑动：菜单加到第 5 项（回家）后，若继续用 weight 均分，
    // 每项宽度会被压到 ~70dp，图标+文字挤成两行。
    // 改成固定宽度横滑，每项大小与原来一致，左滑即可看到「回家」。
    // ≤4 项时四等分铺满，不再出现「最后一项被屏幕切掉」的观感；
    // 加到第 5 项（回家）才退回固定宽度横滑。
    val scrollable = menus.size > 4
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        menus.forEachIndexed { i, menu ->
            val on = i == selected
            val scale by animateFloatAsState(
                targetValue = if (on) 1f else 0.97f,
                animationSpec = tween(com.schedule.rachelding.ui.theme.cds.CdsMotion.durSnap),
                label = "menuScale",
            )
            Row(
                Modifier
                    .then(if (scrollable) Modifier.width(88.dp) else Modifier.weight(1f))
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    // ★ 深色模式修正：原来选中态 InkDark（深色下是近白）+ 白字，
                    //   等于白底白字读不出来。改用品牌色，明暗都成立。
                    .background(if (on) BrandGreen else CardWhite)
                    .then(
                        if (on) Modifier
                        else Modifier.border(
                            0.5.dp,
                            com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline,
                            RoundedCornerShape(CdsRadius.xl),
                        )
                    )
                    .clickable {
                        haptic()
                        onSelect(i)
                    }
                    .padding(vertical = CdsSpace.sm),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (menu.customIcon != null) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(menu.customIcon),
                        contentDescription = null,
                        tint = if (on) Color.White else InkMid,
                        modifier = Modifier.size(15.dp),
                    )
                } else if (menu.icon != null) {
                    Icon(
                        menu.icon,
                        contentDescription = null,
                        tint = if (on) Color.White else InkMid,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(CdsSpace.xs))
                Text(
                    menu.label,
                    fontSize = CdsType.body,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) Color.White else InkMid,
                )
            }
        }
    }
}

/** 通用白卡外壳：所有内容区都用它，保证圆角与内边距一致 */
@Composable
internal fun StudyCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
            .padding(CdsSpace.lg),
    ) {
        content()
    }
}

/** 卡片内的分区标题 */
@Composable
internal fun CardSectionTitle(icon: ImageVector, title: String, trailing: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(CdsRadius.panel))
                .background(InkDark.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = InkMid, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
        if (trailing.isNotBlank()) {
            Spacer(Modifier.width(CdsSpace.sm))
            Text(trailing, fontSize = CdsType.caption, color = InkGray)
        }
    }
}


/**
 * 切换学校弹窗（学习页右上角那个「点校名」的入口）。
 *
 * 与登录页同一份 SCHOOL_PRESETS：选哪所学校，教务地址就切成哪个，
 * 校名和英文名都从这份数据反查，所以三处永远一致。
 *
 * 动效按 Emil 口径：0.96→1 + 上浮 10dp + 淡入 200ms ease-out，
 * 每行错峰 30ms；关掉「减少动效」后全部瞬时落位。
 */
@Composable
private fun SchoolPickerDialog(
    current: SchoolPreset?,
    onPick: (SchoolPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            decorFitsSystemWindows = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        SyncSystemBarIcons()
        val enter = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .graphicsLayer {
                    val p = enter.value
                    alpha = p
                    val sc = 0.96f + 0.04f * p
                    scaleX = sc
                    scaleY = sc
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
                "切换学校",
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.padding(start = CdsSpace.xs),
            )
            Text(
                "校名、英文名和教务地址会一起变",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
                modifier = Modifier.padding(start = CdsSpace.xs, top = CdsSpace.hairline, bottom = CdsSpace.sm),
            )
            SCHOOL_PRESETS.forEachIndexed { index, preset ->
                val picked = current?.baseUrl?.trimEnd('/')
                    ?.equals(preset.baseUrl.trimEnd('/'), ignoreCase = true) == true
                val appear = remember { Animatable(if (CdsReduceMotion.enabled) 0f else 1f) }
                LaunchedEffect(preset.baseUrl) {
                    if (CdsReduceMotion.enabled) kotlinx.coroutines.delay(index * 30L)
                    appear.animateTo(
                        1f,
                        tween(CdsReduceMotion.scale(140), easing = CdsMotion.EaseOut),
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = appear.value
                            translationY = (1f - appear.value) * 6.dp.toPx()
                        }
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(if (picked) BrandGreenSoft else Color.Transparent)
                        .clickable { onPick(preset) }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            preset.name,
                            fontSize = CdsType.body,
                            fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                            color = InkDark,
                        )
                        Text(
                            preset.english.ifBlank { preset.note },
                            fontSize = CdsType.caption,
                            color = InkGray,
                            letterSpacing = 0.4.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    if (picked) {
                        Icon(
                            CdsIcons.Check,
                            contentDescription = "当前学校",
                            tint = BrandGreen,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("取消", fontSize = CdsType.body, color = InkMid)
            }
        }
    }
}
