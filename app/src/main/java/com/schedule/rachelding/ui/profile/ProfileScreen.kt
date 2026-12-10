package com.schedule.rachelding.ui.profile

import androidx.compose.foundation.background
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import com.schedule.rachelding.SyncScheduler
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.discover.DiscoverScreen
import com.schedule.rachelding.ui.xuexitong.XuexitongAccountPage
import com.schedule.rachelding.ui.xuexitong.XuexitongViewModel
import com.schedule.rachelding.ui.theme.*
import com.schedule.rachelding.ui.navigation.PageStack
import com.schedule.rachelding.ui.common.AppAlertDialog

@Composable
fun ProfileScreen(
    viewModel: MainViewModel,
    xuexitongModel: XuexitongViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    val infoModel: ProfileInfoViewModel = composeViewModel()
    val context = LocalContext.current
    val pageStateHolder = rememberSaveableStateHolder()
    var stack by rememberSaveable { mutableStateOf(listOf(ProfilePage.HOME.name)) }
    fun go(next: ProfilePage) { stack = pushProfilePage(stack, next) }
    fun back() { stack = popProfilePage(stack) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    /** 桌面图标当前样式（ViewModel 的独立 StateFlow，不在 state 里） */
    val currentIconStyle by viewModel.iconStyle.collectAsStateWithLifecycle()
    /** 减少动效开关的本地重组触发器 */
    var reduceMotionTick by remember { mutableIntStateOf(0) }
    // ── 闹钟列表弹窗
    //
    // ★ 列表数据只从本地 AlarmListStore 读，**不查系统时钟**。
    //   查系统要 su，单次 0.5–2 秒，点一下等好几秒 —— 主人反馈的
    //   「刷新好多次才有反应」就是这么来的。
    //   本地改完立刻重渲染（同一帧），系统那边异步去建/删。
    var alarmDialog by remember { mutableStateOf(false) }
    /** 打开自动闹钟时没探到 root 的说明弹窗 */
    var showRootTip by remember { mutableStateOf(false) }
    var alarmRows by remember { mutableStateOf<List<com.schedule.rachelding.notify.ClassAlarm.Upcoming>>(emptyList()) }
    var alarmState by remember { mutableStateOf(com.schedule.rachelding.data.local.AlarmListStore.State()) }
    val alarmCtx = androidx.compose.ui.platform.LocalContext.current
    val alarmScope = androidx.compose.runtime.rememberCoroutineScope()

    // 只算「未来 7 天应该有哪些」——纯内存计算，毫秒级，不碰 su
    val rebuildRows: () -> Unit = {
        val st = state.settings
        val week = com.schedule.rachelding.data.local.EffectiveCourses.currentWeek(st)
        alarmRows = com.schedule.rachelding.notify.ClassAlarm.upcoming(
            settings = st,
            courses = com.schedule.rachelding.data.local.EffectiveCourses
                .forWeek(alarmCtx, st, week),
            week = week,
            days = 7,
        )
    }

    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    val s = state.settings
    val student = state.schedule?.student
    // 昵称优先：用户可在「个人信息」里自己改，改完首页问候语也跟着变
    val name = s.nickname.trim().takeIf { it.isNotBlank() }
        ?: student?.name?.takeIf { it.isNotBlank() }
        ?: s.account.ifBlank { "当前用户" }
    val studentId = student?.studentId?.takeIf { it.isNotBlank() } ?: s.account
    val term = state.term ?: TermCalculator.autoTerm()
    val start = viewModel.termStartOf(s, term)
    val today = TermCalculator.today()
    val week = TermCalculator.weekOf(start, today)
    val weekText = when {
        today.isBefore(start) -> "尚未开学 · 共 ${s.termWeeks} 周"
        week > s.termWeeks -> "学期已结束 · 共 ${s.termWeeks} 周"
        else -> "当前第 $week 周 · 共 ${s.termWeeks} 周"
    }
    var devUnlock by remember { mutableStateOf(false) }
    if (devUnlock) DevUnlockDialog { devUnlock = false }

    SettingsTheme {
        PageStack(stack, ::back) { key ->
        val page = ProfilePage.valueOf(key)
        if (page == ProfilePage.INSIGHTS) DiscoverScreen(viewModel, onBack = ::back)
        else pageStateHolder.SaveableStateProvider(page.name) {
        SettingsPage(page.title, if (page == ProfilePage.HOME) null else ::back) {
            when (page) {
                ProfilePage.HOME -> {
                    Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xxl))
                        .background(CardWhite).cdsTopHighlight()
                        .border(
                            0.5.dp,
                            com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline,
                            RoundedCornerShape(com.schedule.rachelding.ui.theme.cds.CdsRadius.xxl),
                        )
                        .clickable { go(ProfilePage.ACCOUNT) }.padding(CdsSpace.lg), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
                        StudentAvatar(name)
                        Column(Modifier.weight(1f)) {
                            Text(name, color = InkDark, fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold)
                            Text("学号 ${studentId.ifBlank { "暂无信息" }}", color = InkGray, fontSize = CdsType.bodySm, modifier = Modifier.padding(top = CdsSpace.xs))
                        }
                        Icon(CdsIcons.AutoMirroredKeyboardArrowRight, null, tint = InkGray)
                    }
                    SettingsSection("课程与同步") {
                        SettingsItem("课程表设置", CdsIcons.CalendarMonth, "学期、上课时间、显示设置", divider = true) { go(ProfilePage.SCHEDULE) }
                        SettingsItem("同步与数据", CdsIcons.Sync, "导入课表、课表数据") { go(ProfilePage.SYNC) }
                    }
                    SettingsSection("校园服务") { SettingsItem("学习通账户", CdsIcons.Notifications, "作业、签到与课程公告") { go(ProfilePage.SERVICES) } }
                    SettingsSection("其他") {
                        SettingsItem("应用设置", CdsIcons.Settings, divider = true) { go(ProfilePage.APP) }
                        SettingsItem(
                            "关于",
                            CdsIcons.Info,
                            onLongClick = { devUnlock = true },
                        ) { go(ProfilePage.ABOUT) }
                    }
                }
                ProfilePage.ACCOUNT -> {
                    Column(Modifier.fillMaxWidth().padding(vertical = CdsSpace.sm), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                        StudentAvatar(name, large = true)
                        Text(name, fontSize = CdsType.display, fontWeight = FontWeight.Bold, color = InkDark)
                        Text("学号 ${studentId.ifBlank { "暂无信息" }}", color = InkGray, fontSize = CdsType.body)
                    }
                    SettingsSection {
                        SettingsItem("个人信息", CdsIcons.Person, divider = true) { go(ProfilePage.PERSONAL_INFO) }
                        SettingsItem("教务系统账户", CdsIcons.School) { go(ProfilePage.TEACHING_ACCOUNT) }
                    }
                    SettingsSection(danger = true) {
                        SettingsItem("退出当前用户", CdsIcons.AutoMirroredLogout, danger = true,
                            enabled = !state.syncing && !state.backgroundSyncing) { confirm = "user" }
                    }
                    if (state.syncing || state.backgroundSyncing) SettingsHint("正在同步，完成后可退出当前用户")
                }
                ProfilePage.PERSONAL_INFO -> {
                    SettingsSection("显示") {
                        SettingsItem(
                            "昵称",
                            CdsIcons.Badge,
                            s.nickname.ifBlank { "未设置 · 默认用教务姓名" },
                        ) { editor = "nickname" }
                        SettingsItem(
                            "天气位置",
                            CdsIcons.LocationOn,
                            if (s.weatherCity.isNotBlank()) s.weatherCity else "跟随设备定位",
                        ) { editor = "weather" }
                    }
                    SettingsSection {
                        SettingsValue("姓名", student?.name.orEmpty()); SettingsValue("学号", studentId)
                        SettingsValue("专业", student?.major.orEmpty()); SettingsValue("年级", student?.grade.orEmpty())
                        SettingsValue("学院", student?.department.orEmpty()); SettingsValue("班级", student?.className.orEmpty())
                    }
                    SettingsHint(if (student == null) "暂无学生信息，完成教务同步后会自动显示" else "个人信息来自教务系统，本页仅展示当前学生身份")
                }
                ProfilePage.TEACHING_ACCOUNT -> {
                    val isDhu = com.schedule.rachelding.data.local.isDhuBaseUrl(s.baseUrl)
                    SettingsSection {
                        SettingsValue("账号", maskAccount(s.account))
                        SettingsValue("账户状态", if (state.loggedIn) "已绑定" else "未绑定")
                        if (isDhu) {
                            SettingsValue("登录方式", "统一身份认证（CAS）")
                            SettingsValue("会话凭据", if (state.loggedIn) "已加密保存" else "未登录")
                        } else {
                            SettingsValue("同步凭据", if (s.passwordEnc.isNotBlank()) "已加密保存" else "未保存")
                        }
                    }
                    SettingsHint("更换当前用户请返回个人账户退出后重新登录；学习通账户独立保存。")
                }
                ProfilePage.SCHEDULE -> {
                    SettingsSection {
                        SettingsItem("学期设置", CdsIcons.CalendarMonth, weekText, divider = true) { go(ProfilePage.TERM) }
                        SettingsItem(
                            "节假日设置",
                            CdsIcons.Event,
                            subtitle = "法定节假日与调休 · 自动识别",
                            divider = true,
                        ) { go(ProfilePage.HOLIDAY) }
                        SettingsItem("上课时间", CdsIcons.Schedule, divider = true) { go(ProfilePage.PERIODS) }
                        SettingsSwitchItem("显示周末", CdsIcons.DateRange, "在课程表中显示周六 / 周日", s.showWeekend, viewModel::setShowWeekend)
                    }
                    // 上课提醒从首页搬到这里：开关、三档提醒、提前分钟全都跟着过来，
                    // 首页那一整段由此空出来放常用应用。
                    ClassReminderSettings(viewModel)
                    SettingsSection("闹钟列表") {
                        SettingsItem(
                            "查看未来 7 天",
                            CdsIcons.Alarm,
                            subtitle = "逐条查看、删除，或临时加一条",
                            value = "打开",
                        ) {
                            // 打开前先读本地状态 + 算一次预测（都不碰 su，毫秒级）
                            val st0 = com.schedule.rachelding.data.local.AlarmListStore(alarmCtx)
                                .prune()
                            alarmState = st0
                            rebuildRows()
                            alarmDialog = true
                        }
                    }
                    // ── 自动上课闹钟 ──
                    SettingsSection("自动闹钟") {
                        SettingsSwitchItem(
                            "早上按课表设闹钟",
                            CdsIcons.Alarm,
                            "自动找最近一个有早课的日子，提前设好闹钟",
                            s.autoAlarmEnabled,
                            { want ->
                                if (!want) {
                                    viewModel.setAutoAlarmEnabled(false)
                                } else {
                                    // 建闹钟必须走 su（时钟 provider 只对 shell 放行），
                                    // 没有 root 时开关亮着也不会响 —— 先探一次
                                    viewModel.checkRootThen { ok ->
                                        if (ok) viewModel.setAutoAlarmEnabled(true)
                                        else showRootTip = true
                                    }
                                }
                            },
                            divider = true,
                        )
                        if (s.autoAlarmEnabled) {
                            SettingsItem(
                                "第一大节有课时",
                                CdsIcons.Alarm,
                                subtitle = "当天第 1、2 小节有课就设这个时间",
                                value = s.alarmFirstTime,
                                divider = true,
                            ) { editor = "alarmFirst" }
                            SettingsItem(
                                "只有第二大节有课时",
                                CdsIcons.Alarm,
                                subtitle = "第一大节没课、第 3、4 小节有课才设",
                                value = s.alarmSecondTime,
                            ) { editor = "alarmSecond" }
                        }
                    }
                    if (s.autoAlarmEnabled) {
                        if (!s.alarmExactPermissionOk) {
                            SettingsItem(
                                "开启精确闹钟权限",
                                CdsIcons.Warning,
                                subtitle = "未开启时闹钟可能延迟几分钟才响",
                                value = "去开启",
                                danger = false,
                            ) { viewModel.openExactAlarmSettings() }
                        }
                        SettingsHint(
                            if (s.alarmTodayNote.isBlank()) "正在计算下一个早课的闹钟…"
                            else s.alarmTodayNote
                        )
                        SettingsHint("闹钟会自动写进系统时钟的闹钟列表，可在那里查看或关闭。")
                    }
                    SettingsSection { SettingsItem("管理已添加课程", CdsIcons.AutoMirroredList) { go(ProfilePage.COURSES) } }
                }
                ProfilePage.TERM -> {
                    SettingsSection {
                        SettingsValue("当前学期", term.label)
                        SettingsItem("第一周第一天", CdsIcons.Event, value = start.toString(), divider = true) { editor = "date" }
                        SettingsItem("学期周数", CdsIcons.DateRange, value = "${s.termWeeks} 周") { editor = "weeks" }
                    }
                    SettingsHint(weekText)
                }
                ProfilePage.HOLIDAY -> HolidaySettingsPage(s, viewModel)
                ProfilePage.PERIODS -> {
                    SettingsSection {
                        s.periodTimes().forEach { SettingsValue("第 ${it.period} 节", "${it.startText()} – ${it.endText()}") }
                        SettingsItem("编辑上课时间", CdsIcons.Edit, divider = true) { editor = "periods" }
                        SettingsSwitchItem(
                            "节次跟随教务",
                            CdsIcons.Sync,
                            "同步后按课表里用到的节次自动补齐（只补不删）",
                            s.periodsFollowSync,
                            viewModel::setPeriodsFollowSync,
                        )
                    }
                }
                ProfilePage.COURSES -> CourseManagement(state, viewModel)
                ProfilePage.SYNC -> {
                    SyncSummary(state, viewModel::refresh)
                    SettingsSection {
                        SettingsItem("教务同步设置", CdsIcons.School, divider = true) { go(ProfilePage.TEACHING_SYNC) }
                        SettingsItem("课程表洞察", CdsIcons.Insights, "课程异动 · 课表统计") { go(ProfilePage.INSIGHTS) }
                    }
                }
                ProfilePage.TEACHING_SYNC -> {
                    val isDhu = com.schedule.rachelding.data.local.isDhuBaseUrl(s.baseUrl)
                    val isWzzy = com.schedule.rachelding.data.local.isWzzyBaseUrl(s.baseUrl)
                    SettingsSection {
                        SettingsValue("同步账号", maskAccount(s.account))
                        SettingsValue("数据来源", com.schedule.rachelding.data.local.schoolSourceLabel(s.baseUrl))
                        SettingsItem("教务系统地址", CdsIcons.Language, value = hostOf(s.baseUrl)) { editor = "url" }
                    }
                    SettingsHint("课表通过教务账户手动导入，导入后保存在本机。")
                    SettingsHint(
                        when {
                            isDhu -> "当前使用东华大学统一身份认证（CAS）会话同步，会话过期后可一键重新认证，导入后课表保存在本机。"
                            isWzzy -> "当前适配梧州职业学院教务（金智），支持手动同步课表与调课提醒。"
                            else -> "当前适配 URP 教务系统。登录需要输入验证码，因此不提供后台自动同步，请在需要更新时手动导入。"
                        },
                    )
                }
                ProfilePage.SERVICES -> {
                    SettingsSection {
                        AccountItem("学习通账户", CdsIcons.Notifications, maskAccount(xuexitong.phone), xuexitong.loggedIn && !xuexitong.sessionExpired, xuexitong.busy, { go(ProfilePage.XUEXITONG) })
                    }
                    SettingsHint("学习通通知与教务账户相互独立")
                }
                ProfilePage.XUEXITONG -> XuexitongAccountPage(xuexitong, xuexitongModel)
                ProfilePage.BACKUP -> BackupPage()
                ProfilePage.APP -> {
                    SettingsSection {
                        SettingsItem("外观", CdsIcons.DarkMode, value = ThemeMode.of(s.themeMode).label + " · " +
        com.schedule.rachelding.ui.theme.StyleMode.of(s.styleMode).label,
                            divider = true) { editor = "theme" }
                        // 小组件外观：独立一行。它不受上面「外观」影响，
                        // 因为桌面卡片走 RemoteViews，只认自己的设置。
                        SettingsItem(
                            "小组件外观",
                            CdsIcons.Widgets,
                            value = com.schedule.rachelding.widget.WidgetDarkMode
                                .of(s.widgetDarkMode).label,
                            divider = true,
                        ) { editor = "widget" }
                        SettingsItem("底栏排序与显示", CdsIcons.Tune,
                            "调整顺序、隐藏不用的入口", divider = true) { editor = "bottombar" }
                        SettingsItem(
                            "桌面图标",
                            CdsIcons.Apps,
                            currentIconStyle.label,
                            divider = true,
                        ) { editor = "iconstyle" }
                        // 图标候选直接铺在下方，不弹窗：
                        // 选图标是"看两张图挑一张"，弹窗反而多一步、也看不到上下文
                        IconStylePicker(
                            current = currentIconStyle,
                            onPick = { picked -> viewModel.setIconStyle(picked) },
                            modifier = Modifier.padding(horizontal = CdsSpace.lg, vertical = CdsSpace.xs),
                        )
                        SettingsItem("欢迎与初次设置", CdsIcons.WavingHand,
                            "账户连接、课表偏好", divider = true, onClick = viewModel::reopenWelcome)
                        SettingsItem(
                            "备份与恢复",
                            CdsIcons.Archive,
                            "课表、设置、收藏整包导出 / 还原，换机不怕",
                            divider = true,
                        ) { go(ProfilePage.BACKUP) }
                        SettingsItem("高级设置", CdsIcons.Settings) { go(ProfilePage.ADVANCED) }
                    }
                }
                ProfilePage.ADVANCED -> {
                    SettingsSection {
                        SettingsItem("教务连接设置", CdsIcons.Language, "地址与数据来源", divider = true) { go(ProfilePage.TEACHING_SYNC) }
                        // 更新检测：清单地址可配（私有仓库匿名读不到 Releases，所以做成可填）
                        SettingsItem(
                            "检查更新",
                            CdsIcons.SystemUpdate,
                            subtitle = when {
                                state.updateChecking -> "检查中…"
                                state.updateHint != null -> state.updateHint
                                else -> "当前 ${com.schedule.rachelding.BuildConfig.VERSION_NAME}"
                            },
                            divider = true,
                        ) { viewModel.checkUpdate(manual = true) }
                        SettingsItem(
                            "更新源",
                            CdsIcons.Cloud,
                            subtitle = s.updateManifestUrl.ifBlank { "未配置（点这里填 JSON 清单地址）" },
                        ) { editor = "updateUrl" }
                        SettingsSwitchItem("预测性返回手势", CdsIcons.Swipe, "返回时随手势预览上一页，可取消返回", s.predictiveBack, viewModel::setPredictiveBack)
                        // reduce-motion 第 2 轨：应用内开关。
                        // 系统级由 Theme 读 ANIMATOR_DURATION_SCALE，两轨任一命中即降级。
                        SettingsSwitchItem(
                            "减少动效",
                            CdsIcons.Animation,
                            "关闭过渡动画；系统已关闭动画时自动生效",
                            // 读一次 tick，让开关变化能触发整页重组
                            com.schedule.rachelding.ui.theme.cds.CdsReduceMotion.appLevelDisabled
                                .also { reduceMotionTick },
                            { on ->
                                com.schedule.rachelding.ui.theme.cds.CdsReduceMotion.appLevelDisabled = on
                                reduceMotionTick++
                            },
                        )
                        // 开发者模式（关于页长按解锁）才出现的隐藏项
                        if (com.schedule.rachelding.data.local.DevFlagsState.devMode) {
                            SettingsSwitchItem(
                                "显示「回家」日历",
                                CdsIcons.Home,
                                "隐藏功能：学习页第 5 栏（家长接送日历）",
                                com.schedule.rachelding.data.local.DevFlagsState.showHome,
                                { com.schedule.rachelding.data.local.DevFlagsState.updateShowHome(it) },
                            )
                        }
                    }
                    SettingsHint("连接设置与同步与数据使用同一份配置")
                }
                ProfilePage.ABOUT -> AboutPage(
                    openLicenses = { go(ProfilePage.LICENSES) },
                    state = state,
                    onCheckUpdate = { viewModel.checkUpdate(manual = true) },
                    onOpenUpdate = { com.schedule.rachelding.ui.update.openUpdatePage(context, it) },
                )
                ProfilePage.LICENSES -> LicensesPage(infoModel)
                ProfilePage.INSIGHTS -> Unit
            }
        }
        }
        }
        ProfileEditors(editor, s, start, viewModel) { editor = null }
        if (showRootTip) {
            AppAlertDialog(
                onDismissRequest = { showRootTip = false },
                title = {
                    Text("没有拿到 root 权限", fontSize = CdsType.title, fontWeight = FontWeight.Bold)
                },
                text = {
                    Text(
                        "自动上课闹钟要把闹钟写进系统时钟，而时钟的数据接口只对 root " +
                            "身份放行。没有 root 时开关虽然能打开，但闹钟一条也建不出来，" +
                            "第二天不会响。\n\n" +
                            "- 在 KernelSU / Magisk 管理器里给 DHUers 授权\n" +
                            "- 授权后回来重新打开这个开关\n\n" +
                            "如果你确定已经授权、只是这次没探测到，可以点「仍然开启」。",
                        fontSize = CdsType.body,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(onClick = { showRootTip = false }) { Text("知道了") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showRootTip = false
                        viewModel.setAutoAlarmEnabled(true)
                    }) { Text("仍然开启", color = BrandGreen) }
                },
            )
        }
        if (alarmDialog) {
            val store = remember { com.schedule.rachelding.data.local.AlarmListStore(alarmCtx) }
            AlarmListDialog(
                rows = alarmRows,
                state = alarmState,
                onSkip = { date ->
                    // ★ 立刻改本地并重渲染，不等系统
                    alarmState = store.skip(date)
                    // 系统那边异步去删（失败也不影响列表）
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm
                                .removeAutoForDate(alarmCtx, date)
                        }
                    }
                },
                onUnskip = { date ->
                    alarmState = store.unskip(date)
                    // 异步把这条自动闹钟建回来
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm
                                .reschedule(alarmCtx, com.schedule.rachelding.data.local
                                    .SettingsStore(alarmCtx))
                        }
                    }
                },
                onSkipDow = { dow ->
                    // 「以后每周X都不设」：本地立刻记下，弹窗里那列全部变灰
                    alarmState = store.skipDow(dow)
                    // 系统里可能还留着这一天的闹钟，重排一次把它撤掉，
                    // 顺带把下一个有课的早上补上
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm
                                .reschedule(alarmCtx, com.schedule.rachelding.data.local
                                    .SettingsStore(alarmCtx))
                        }
                    }
                },
                onUnskipDow = { dow ->
                    alarmState = store.unskipDow(dow)
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm
                                .reschedule(alarmCtx, com.schedule.rachelding.data.local
                                    .SettingsStore(alarmCtx))
                        }
                    }
                },
                onAddManual = { at ->
                    // 立刻上屏
                    alarmState = store.addManual(at)
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm.addManual(alarmCtx, at)
                        }
                    }
                },
                onRemoveManual = { at ->
                    alarmState = store.removeManual(at)
                    alarmScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.schedule.rachelding.notify.ClassAlarm.removeManualAt(alarmCtx, at)
                        }
                    }
                },
                onDismiss = { alarmDialog = false },
            )
        }
        confirm?.let { action ->
            val user = action == "user"
            val busy = state.syncing || state.backgroundSyncing
            AppAlertDialog(onDismissRequest = { confirm = null },
                title = { Text("确认退出当前用户？") },
                text = { Text("将清除本机保存的教务账号密码与课表缓存，之后需要重新登录。") },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirm = null
                        if (user) viewModel.logout()
                    }) { Text("退出", color = DangerFg) }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
                containerColor = CardWhite)
        }
    }
}

private fun hostOf(url: String) = runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)
