package com.schedule.rachelding.ui

import android.app.Application
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.schedule.rachelding.TimetableApp
import com.schedule.rachelding.SyncScheduler
import com.schedule.rachelding.data.ScheduleRepository
import com.schedule.rachelding.data.ScorePollLog
import com.schedule.rachelding.data.ScorePollScheduler
import com.schedule.rachelding.data.ScorePollStatus
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.data.TermSpec
import com.schedule.rachelding.data.dhu.DhuSession
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.data.local.DHU_BASE_URL
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.data.local.mergedCourses
import com.schedule.rachelding.data.model.CachedSchedule
import com.schedule.rachelding.data.model.PeriodTime
import com.schedule.rachelding.data.model.CourseChange
import com.schedule.rachelding.data.model.dhuDefaultPeriodTimes
import com.schedule.rachelding.ui.login.clearDhuWebViewCookies
import com.schedule.rachelding.widget.WidgetUpdater
import com.schedule.rachelding.notify.ClassAlarm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.schedule.rachelding.data.local.BottomBarConfig
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class MainUiState(
    val bootstrapped: Boolean = false,
    val loggedIn: Boolean = false,
    /** 登录页点了「跳过登录」：允许未登录进主界面看界面，课表等数据保持本地缓存 */
    val guestMode: Boolean = false,
    val selectedTab: Int = 0,
    /**
     * 常用应用的「外部改动」信号。
     *
     * 好友页把某人加进常用应用时，首页那一组格子已经组合过了，
     * remember 读到的是旧文件；加一个版本号，好友页写完就 +1，
     * 首页看到变化重新读一次文件。
     */
    val quickAppsEpoch: Int = 0,
    /**
     * 首页「常用应用」点了成绩/考试这类子入口时，跨 tab 带过去的分区序号。
     * 学习页消费一次就清空，避免下次切回学习还停在上次那一栏。
     */
    val studySectionRequested: Int? = null,
    /**
     * 学习页凭据的版本号。
     *
     * 保存学习页账号只写文件、不动 settings，而 UI 那边是按 settings 做 remember 的 ——
     * 结果就是「填完保存了，界面纹丝不动」。这里用一个自增号把变化显式广播出去。
     */
    val studyCredsEpoch: Int = 0,
    val settings: AppSettings = AppSettings(),
    /** 当前展示的学期 */
    val term: TermSpec? = null,
    /** 当前展示的周次 */
    val week: Int = 1,
    /** 当前学期的课表缓存 */
    val schedule: CachedSchedule? = null,
    val syncing: Boolean = false,
    val backgroundSyncing: Boolean = false,
    val backgroundSyncError: String? = null,
    val courseChanges: List<CourseChange> = emptyList(),
    val courseChangesLoaded: Boolean = false,
    /** 课程笔记（作业 / 笔记 / 考点），全量常驻：一门课几十条，没必要按需查盘 */
    val courseNotes: List<com.schedule.rachelding.data.model.CourseNote> = emptyList(),
    /** 调课 / 停课规则：只影响指定那一周，教务同步不会覆盖 */
    val courseAdjustments: List<com.schedule.rachelding.data.model.CourseAdjustment> =
        emptyList(),
    val courseNotesLoaded: Boolean = false,
    val syncMessage: String? = null,
    val loginBusy: Boolean = false,
    val loginError: String? = null,
    /** 登录后的首次课表获取：进行中（获取完才进入主界面） */
    val firstFetchActive: Boolean = false,
    /** 首次获取失败（停留进度页，可重试/跳过） */
    val firstFetchFailed: Boolean = false,
    /** 获取过程日志（进度页展示） */
    val fetchLogs: List<String> = emptyList(),
    /** 来自桌面 Widget 深链的课程 stableKey，打开详情后即消费置空 */
    val widgetCourseKey: String? = null,
    /** 点击学习通通知 → 首页自动打开通知中心抽屉 */
    val openNoticesRequested: Boolean = false,
    /** 点击笔记提醒 → 打开对应课程详情（值为课程名） */
    val noteCourseRequested: String? = null,
    val welcomeSaving: Boolean = false,
    val welcomeError: String? = null,
    /** 正在检查更新 */
    val updateChecking: Boolean = false,
    /** 查到新版本且用户没选「不再提示」时才非空：驱动首页弹窗 */
    val updateAvailable: com.schedule.rachelding.data.update.UpdateInfo? = null,
    /** 手动检查更新的一次性提示（已是最新 / 检查失败），显示在关于页 */
    val updateHint: String? = null,
    /** 一次性提示是否为错误色 */
    val updateHintError: Boolean = false,
    /** 需要用户输入验证码（URP 教务系统） */
    val captchaRequired: Boolean = false,
    /** 验证码图片字节（JPEG） */
    val captchaImage: ByteArray? = null,
    /** 待重放的登录参数，用户提交验证码后继续 */
    val pendingLogin: PendingLogin? = null,
    /** 需要打开东华大学统一身份认证 WebView 覆盖层 */
    val dhuLoginRequired: Boolean = false,
)

/** 验证码阶段的待办登录参数 */
data class PendingLogin(
    val account: String,
    val password: String,
    val baseUrl: String,
    val remember: Boolean,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container get() = (getApplication() as TimetableApp).container

    /** 底栏配置：顺序 + 显隐。改完立刻推给 UI，无需重启 */
    private val _bottomBar = MutableStateFlow(container.bottomBar.load())
    val bottomBar: StateFlow<BottomBarConfig> = _bottomBar.asStateFlow()

    /** 常用应用在外面被改过（比如好友页加星标），踢一下首页重新读 */
    fun bumpQuickApps() = _state.update { it.copy(quickAppsEpoch = it.quickAppsEpoch + 1) }

    /** 更新底栏配置（拖动排序 / 隐藏 / 恢复都走这里） */
    fun updateBottomBar(config: BottomBarConfig) {
        _bottomBar.value = container.bottomBar.save(config)
    }

    /** 桌面图标样式 */
    private val _iconStyle = MutableStateFlow(container.iconStyle.currentEnabled())
    val iconStyle: StateFlow<com.schedule.rachelding.data.local.AppIconStyle> = _iconStyle.asStateFlow()

    /** 切换桌面图标。返回 false 表示系统拒绝（极少数 ROM 会拦） */
    fun setIconStyle(style: com.schedule.rachelding.data.local.AppIconStyle): Boolean {
        val ok = container.iconStyle.switchTo(style)
        if (ok) _iconStyle.value = style
        return ok
    }

    /**
     * 打开 App 落在哪一屏：底栏第一项。
     *
     * 默认顺序把「首页」排第一，所以就是首页；用户把别的拖到第一也认，
     * 不写死成课程页 —— 之前写死 0（课程），改完顺序也不会跟着走，看起来像没生效。
     */
    private fun homeTab(): Int {
        val first = _bottomBar.value.visible.firstOrNull()
            ?: com.schedule.rachelding.data.local.TabId.COURSE
        return com.schedule.rachelding.data.local.TabId.ALL.indexOf(first).takeIf { it >= 0 } ?: 0
    }

    private val _state = MutableStateFlow(MainUiState(selectedTab = homeTab()))
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private val today: LocalDate = TermCalculator.today()
    private var manualTermSelection = false
    private var pendingDhuSyncTerm: TermSpec? = null
    private var pendingDhuBaseUrl: String = DHU_BASE_URL
    private var pendingDhuInitialLogin: Boolean = false

    init {
        bootstrap()
        observeStoredSettings()
        // 停课 / 调课规则必须首屏就有：
        // 原来只有打开课表页（ScheduleScreen 里 !courseNotesLoaded 时）才加载，
        // 冷启动停在首页时 state.courseAdjustments 是空的，于是已经停掉的课
        // 照样出现在「今天」和「下一节」里，切一次标签页才消失。
        loadCourseAdjustments()
        // 冷启动时按今天的课表重排一次闹钟（用户可能换天、改课、重启过手机）
        ClassAlarm.rescheduleAsync(getApplication(), container.settings)
        viewModelScope.launch {
            container.backgroundSyncError.collect { error ->
                _state.update { it.copy(backgroundSyncError = error) }
            }
        }
    }

    /** 观察原有设置与后台同步结果，不创建新的同步任务。 */
    private fun observeStoredSettings() = viewModelScope.launch {
        state.filter { it.bootstrapped }.first()
        container.settings.flow.collect { settings ->
            com.schedule.rachelding.ui.theme.ThemePreference.mode =
                com.schedule.rachelding.ui.theme.ThemeMode.of(settings.themeMode)
            com.schedule.rachelding.ui.theme.StylePreference.mode =
                com.schedule.rachelding.ui.theme.StyleMode.of(settings.styleMode)
            val previous = _state.value.settings
            val fresh = if (settings.lastSyncAt > 0 && settings.lastSyncAt != previous.lastSyncAt && settings.account == previous.account) {
                withContext(Dispatchers.IO) { container.cache.load() }
            } else null
            _state.update {
                val selectedTerm = it.term
                val freshTerm = fresh?.let { schedule -> TermSpec(schedule.xnm, schedule.term) }
                val adopt = freshTerm != null && (selectedTerm == freshTerm ||
                    (!manualTermSelection && (selectedTerm == null || freshTerm.rank > selectedTerm.rank)))
                val shownTerm = if (adopt) freshTerm else selectedTerm
                it.copy(settings = settings, term = shownTerm,
                    week = freshTerm?.takeIf { adopt }?.let { term ->
                        TermCalculator.weekOf(termStartOf(settings, term), today).coerceIn(1, settings.termWeeks)
                    } ?: it.week,
                    schedule = if (adopt) fresh else it.schedule,
                    syncMessage = if (adopt) null else it.syncMessage)
            }
        }
    }

    fun loadCourseChanges() = viewModelScope.launch {
        val changes = withContext(Dispatchers.IO) { container.changes.load() }
        _state.update { it.copy(courseChanges = changes, courseChangesLoaded = true) }
    }

    /** 只读停课 / 调课规则，给首屏用（不牵动笔记）。 */
    fun loadCourseAdjustments() = viewModelScope.launch {
        val adjustments = withContext(Dispatchers.IO) { container.adjustments.load() }
        _state.update { it.copy(courseAdjustments = adjustments) }
    }

    fun loadCourseNotes() = viewModelScope.launch {
        val notes = withContext(Dispatchers.IO) { container.notes.all() }
        val adjustments = withContext(Dispatchers.IO) { container.adjustments.load() }
        _state.update {
            it.copy(
                courseNotes = notes,
                courseNotesLoaded = true,
                courseAdjustments = adjustments,
            )
        }
    }

    /** 新增或覆盖一条课程笔记。 */
    fun saveCourseNote(note: com.schedule.rachelding.data.model.CourseNote) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.upsert(note)
            // 提醒落库后立刻重排闹钟，否则设了提醒也不会响
            com.schedule.rachelding.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun deleteCourseNote(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.delete(id)
            com.schedule.rachelding.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun setCourseNoteDone(id: String, done: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.setDone(id, done)
            // 已完成的提醒要撤掉，未完成的要重新排队
            com.schedule.rachelding.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    /** 把相册选中的图片复制进私有目录，返回落盘后的绝对路径。 */
    suspend fun importNoteImage(bytes: ByteArray): String? =
        withContext(Dispatchers.IO) { container.notes.addImageBytes(bytes) }

    private fun bootstrap() = viewModelScope.launch {
        var s = container.settings.first()
        val cached = withContext(Dispatchers.IO) { container.cache.load() }
        if (!s.welcomeInitialized) {
            container.settings.initializeWelcome(s.account.isNotBlank() || cached != null)
            s = container.settings.first()
        }
        val calendarTerm = TermCalculator.autoTerm(today)
        val currentCache = container.cache.load(calendarTerm)
        // Keep showing the last good semester until the new one has actual courses.
        val schedule = listOfNotNull(currentCache?.takeIf { it.courses.isNotEmpty() }, cached)
            .maxWithOrNull(compareBy { schedule: CachedSchedule -> TermSpec(schedule.xnm, schedule.term).rank })
        val term = schedule?.let { TermSpec(it.xnm, it.term) } ?: calendarTerm
        _state.update {
            it.copy(
                bootstrapped = true,
                loggedIn = s.account.isNotBlank(),
                settings = s,
                term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks),
                schedule = schedule,
            )
        }
        if (s.account.isNotBlank()) {
            SyncScheduler.ensure(getApplication())
        }
        alignPeriodsWith(schedule)
        reloadSettings()
        refreshWidgets()
    }

    /** 课表/设置变化后同步桌面 Widget 显示 */
    private fun refreshWidgets() {
        WidgetUpdater.requestUpdateAll(getApplication())
        // 课表变化后同步重排上课提醒（Widget 与提醒共用同一份课程数据）
        rescheduleClassReminders()
    }

    fun setWelcomeStep(step: Int) = viewModelScope.launch {
        try {
            container.settings.setWelcomeStep(step)
            _state.update { it.copy(welcomeError = null) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { _state.update { it.copy(welcomeError = "引导进度保存失败，请重试") } }
    }

    fun finishWelcome() {
        if (_state.value.welcomeSaving) return
        _state.update { it.copy(welcomeSaving = true, welcomeError = null) }
        viewModelScope.launch {
            try {
                container.settings.completeWelcome()
                val settings = container.settings.first()
                _state.update { it.copy(settings = settings, selectedTab = homeTab()) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { _state.update { it.copy(welcomeError = "设置完成状态保存失败，请重试") } }
            finally { _state.update { it.copy(welcomeSaving = false) } }
        }
    }

    fun reopenWelcome() = viewModelScope.launch {
        container.settings.restartWelcome()
        val settings = container.settings.first()
        _state.update { it.copy(settings = settings, welcomeError = null) }
    }

    fun termStartOf(s: AppSettings, term: TermSpec): LocalDate =
        s.termStartFor(term)

    // ------------------------------------------------------------ 登录/登出

    /** 登录第一步：URP 需要验证码，先取图；其他后端直接进入登录。 */
    fun login(account: String, password: String, baseUrl: String, remember: Boolean) {
        // 注意：这里不能拦 firstFetchActive。
        // doLogin 内部会先把 firstFetchActive 打开来显示进度页，
        // 若把它作为入口条件，登录失败回到登录页后就再也点不动「登录」。
        // 真正需要防重入的是 loginBusy 与 syncing。
        if (_state.value.loginBusy || _state.value.syncing) return
        if (account.isBlank() || password.isBlank()) {
            _state.update { it.copy(loginError = "请输入学号和密码") }
            return
        }
        _state.update { it.copy(loginBusy = true, loginError = null) }
        viewModelScope.launch {
            val trimmedAccount = account.trim()
            val trimmedUrl = baseUrl.trim()
            val backend = withContext(Dispatchers.IO) { container.repository.backendOf(trimmedUrl) }
            if (backend == "urp") {
                val image = withContext(Dispatchers.IO) { container.repository.fetchCaptcha(trimmedUrl) }
                if (image == null || image.isEmpty()) {
                    _state.update {
                        it.copy(loginBusy = false, loginError = "验证码获取失败，请检查教务系统地址")
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        loginBusy = false,
                        captchaRequired = true,
                        captchaImage = image,
                        loginError = null,
                        pendingLogin = PendingLogin(trimmedAccount, password, trimmedUrl, remember),
                    )
                }
                return@launch
            }
            doLogin(trimmedAccount, password, trimmedUrl, remember, captcha = null)
        }
    }

    /** 登录第二步：用户填完验证码后继续。 */
    fun submitCaptcha(code: String) {
        val pending = _state.value.pendingLogin ?: return
        val trimmed = code.trim()
        if (trimmed.length < 4) {
            _state.update { it.copy(loginError = "请输入 4 位验证码") }
            return
        }
        if (_state.value.loginBusy) return
        _state.update { it.copy(loginBusy = true, loginError = null) }
        viewModelScope.launch {
            doLogin(pending.account, pending.password, pending.baseUrl, pending.remember, captcha = trimmed)
        }
    }

    /** 换一张验证码。 */
    fun refreshCaptcha() {
        val pending = _state.value.pendingLogin ?: return
        viewModelScope.launch {
            val image = withContext(Dispatchers.IO) {
                container.repository.resetCaptcha(pending.baseUrl)
                container.repository.fetchCaptcha(pending.baseUrl)
            }
            _state.update {
                it.copy(
                    captchaImage = image,
                    loginError = if (image == null || image.isEmpty()) "验证码获取失败" else null,
                )
            }
        }
    }

    /** 取消验证码输入，回到学号密码态。 */
    fun cancelCaptcha() {
        val pending = _state.value.pendingLogin
        pending?.let { runCatching { container.repository.resetCaptcha(it.baseUrl) } }
        _state.update {
            it.copy(
                captchaRequired = false, captchaImage = null, pendingLogin = null,
                loginBusy = false, loginError = null,
            )
        }
    }

    /** 打开东华统一身份认证 WebView 覆盖层，记录目标地址与是否为首次登录。 */
    fun beginDhuLogin(baseUrl: String = DHU_BASE_URL) {
        pendingDhuBaseUrl = baseUrl.trim().ifBlank { DHU_BASE_URL }
        pendingDhuInitialLogin = !_state.value.loggedIn
        _state.update { it.copy(dhuLoginRequired = true, loginError = null) }
    }

    /** 关闭东华认证覆盖层并清空待办上下文，防止下次重入误用旧状态。 */
    fun cancelDhuLogin() {
        pendingDhuSyncTerm = null
        pendingDhuBaseUrl = DHU_BASE_URL
        pendingDhuInitialLogin = false
        _state.update { it.copy(dhuLoginRequired = false) }
    }

    /** 东华 WebView 验活成功后保存学号与地址，并触发首次课表同步或主界面续传同步。 */
    fun completeDhuLogin(session: DhuSession) {
        val targetBaseUrl = pendingDhuBaseUrl.trim().ifBlank { DHU_BASE_URL }
        val isInitialLogin = pendingDhuInitialLogin
        val targetTerm = pendingDhuSyncTerm
        pendingDhuSyncTerm = null
        pendingDhuInitialLogin = false
        viewModelScope.launch {
            // 密码完全由 CAS 网页认证，应用仅保存学号与教务地址，不落盘密码
            container.settings.saveCredentials(session.studentCode, null, targetBaseUrl, false)
            val saved = container.settings.first()
            // 从 10 节制学校切到东华时主动升级作息表，确保 11 至 13 节晚课可正常显示
            if (saved.periodTimesJson.isNotBlank() && saved.periodTimes().size == 10) {
                container.settings.setPeriodTimes(dhuDefaultPeriodTimes())
            }
            // 若在初次欢迎引导中完成东华认证，需在更新 UI 状态前先落盘完成欢迎引导，
            // 再通过单次原子更新同时提交最新设置与首同步状态，避免 AppRoot 经由 LoginScreen 闪烁
            if (isInitialLogin && !_state.value.settings.welcomeCompleted) {
                container.settings.completeWelcome()
            }
            val freshSettings = container.settings.first()
            applySettingsSideEffects(freshSettings)

            if (isInitialLogin) {
                _state.update {
                    it.copy(
                        settings = freshSettings,
                        dhuLoginRequired = false,
                        loginError = null,
                        firstFetchActive = true,
                        firstFetchFailed = false,
                        fetchLogs = listOf("东华统一身份认证成功（${session.studentCode}），开始同步课表…"),
                    )
                }
                refreshWidgets()
                when (val outcome = doSync(null, onLog = { logTo(it) })) {
                    is ScheduleRepository.SyncOutcome.Success -> {
                        _state.update {
                            it.copy(
                                loggedIn = true,
                                guestMode = false,
                                firstFetchActive = false,
                                firstFetchFailed = false,
                            )
                        }
                        SyncScheduler.ensure(getApplication())
                        refreshWidgets()
                    }
                    is ScheduleRepository.SyncOutcome.Failure -> {
                        logTo("获取失败：${outcome.message}")
                        _state.update {
                            it.copy(
                                firstFetchActive = false,
                                firstFetchFailed = true,
                                loginError = outcome.message,
                            )
                        }
                    }
                    ScheduleRepository.SyncOutcome.NeedsWebLogin -> {
                        // 首次同步期间若会话立刻失效，恢复首次登录标记以便重登后继续走首同步流程
                        pendingDhuInitialLogin = true
                        _state.update {
                            it.copy(
                                firstFetchActive = false,
                                firstFetchFailed = false,
                                dhuLoginRequired = true,
                            )
                        }
                    }
                    ScheduleRepository.SyncOutcome.NeedsCaptcha -> Unit
                }
            } else {
                _state.update {
                    it.copy(
                        settings = freshSettings,
                        loggedIn = true,
                        guestMode = false,
                        dhuLoginRequired = false,
                        loginError = null,
                    )
                }
                refreshWidgets()
                sync(targetTerm)
            }
        }
    }

    private suspend fun doLogin(
        account: String, password: String, baseUrl: String,
        remember: Boolean, captcha: String?,
    ) {
        // ★ 关键顺序：先验证，再落盘。
        //
        // 原实现是「先 saveCredentials + loggedIn=true，再去同步」，等于
        // 把「还没登录成功」当成「已登录」。后果：
        //   1. 密码错了，账号照样写进 DataStore；
        //   2. loggedIn 已是 true，App 认为登录完成，直接放行到课程页；
        //   3. 进度页点「重试」走 retryFirstFetch → doSync → repository.sync()，
        //      这条路**不再校验密码**，只要课表接口返回 200 就当成功，
        //      于是密码错误也能进课程页。
        //
        // 现在改成：先用临时凭据真正同步一次，成功才保存账号、才置 loggedIn。
        // 失败则把账号密码原样留在 pendingLogin 里，供验证码/密码重试使用，
        // 不污染持久化状态，也不会误判为已登录。
        logTo("连接教务系统，登录账号…")

        // 进度页由 firstFetchActive || firstFetchFailed 控制（见 MainActivity:86）。
        // 这里立刻打开，主人喜欢「登录 → 进度加载课表」这个过渡，
        // 不要跳掉它：登录页按下去就直接看到连接日志在滚。
        _state.update {
            it.copy(firstFetchActive = true, firstFetchFailed = false, fetchLogs = emptyList())
        }

        // 用临时凭据同步：不写 DataStore，靠参数直接传给 Python 侧。
        // repository.sync 读的是 settings.first()，所以这里必须先落一次
        // 「临时」凭据才能让下游拿到账号密码；因此下面失败时会立刻回滚。
        val previous = container.settings.first()
        container.settings.saveCredentials(account, password.takeIf { remember }, baseUrl, remember)

        val outcome = doSync(null, captcha) { msg -> logTo(msg) }

        when (outcome) {
            is ScheduleRepository.SyncOutcome.Failure -> {
                // 登录/同步失败：回滚账号密码，保持「未登录」，
                // 让用户能看到错误并修正，而不是被放进课程页。
                rollbackCredentials(previous, baseUrl)
                // 把 Python 侧最近一次登录尝试的真实结果打进日志，
                // 以后遇到「登录失败」可以直接看出是验证码错、密码错，
                // 还是服务端返回了登录页。
                runCatching {
                    val detail = container.urp.lastLoginLog()
                    if (detail.isNotBlank() && detail != "[]") {
                        logTo("登录诊断：$detail")
                    }
                }
                logTo("获取失败：${outcome.message}")
                // ★ 失败时保留进度页（firstFetchFailed=true），不要直接跳回登录页。
                //
                // 主人喜欢这个页面，而且失败时它有用：FetchProgressScreen
                // 会把 fetchLogs 里的「登录诊断」和失败原因显示出来，
                // 用户能看到到底错在哪，再点「重试」或回登录页改密码。
                // 若这里把两个标志都关掉，页面会直接跳走，日志白记了。
                _state.update {
                    it.copy(
                        loggedIn = false,
                        loginBusy = false,
                        firstFetchActive = false,
                        firstFetchFailed = true,   // 停在进度页显示失败原因
                        loginError = outcome.message,
                        settings = previous,
                        // ★ 保留原始凭据，供进度页「重试」使用。
                        // 不保留的话，重试时既没有密码（已被 rollback 清掉），
                        // 也没有验证码，必然再次失败。
                        pendingLogin = PendingLogin(account, password, baseUrl, remember),
                    )
                }
                return
            }
            ScheduleRepository.SyncOutcome.NeedsCaptcha -> {
                // 验证码失效或过期：退回登录页重新取图
                val image = withContext(Dispatchers.IO) { container.repository.fetchCaptcha(baseUrl) }
                logTo("验证码已失效，请重新输入")
                _state.update {
                    it.copy(
                        loggedIn = false, loginBusy = false,
                        firstFetchActive = false, firstFetchFailed = false,
                        captchaRequired = true, captchaImage = image,
                        loginError = "验证码已失效，请重新输入",
                        pendingLogin = PendingLogin(account, password, baseUrl, remember),
                    )
                }
                return
            }
            else -> Unit
        }

        // ── 到这里才是真正登录成功，可以提交持久化状态 ──
        val s = container.settings.first()
        val term = TermCalculator.autoTerm(today)
        _state.update {
            it.copy(
                loggedIn = true, loginBusy = false,
                captchaRequired = false, captchaImage = null, pendingLogin = null,
                settings = s, term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today),
                firstFetchActive = false, firstFetchFailed = false,
            )
        }
        SyncScheduler.ensure(getApplication())
        reloadSettings()
        jumpToday()
    }

    /**
     * 登录失败时回滚账号密码：把 DataStore 恢复到登录前的样子。
     *
     * 不能简单调 logout()，那会把用户之前已存好的账号也清掉
     * （比如他只是改错验证码，不该丢掉本来能用的会话）。
     */
    private suspend fun rollbackCredentials(
        previous: com.schedule.rachelding.data.local.AppSettings,
        baseUrl: String,
    ) {
        runCatching {
            container.settings.restoreCredentials(
                account = previous.account,
                passwordEnc = previous.passwordEnc,
                baseUrl = previous.baseUrl,
                remember = previous.rememberPassword,
            )
            // 失败时 Python 侧可能已建立半登录会话，一并丢掉，
            // 否则下次同步会命中这个坏会话。
            container.urp.discardSession()
        }
    }

    /** 首次获取失败后重试 */
    fun retryFirstFetch() {
        if (_state.value.firstFetchActive) return
        viewModelScope.launch {
            _state.update { it.copy(firstFetchActive = true, firstFetchFailed = false, fetchLogs = emptyList()) }

            // ★ 重试必须用「用户刚才在登录页输入的凭据」，而不是 settings 里的。
            //
            // 上一版漏了这点：失败时 rollbackCredentials 会把 passwordEnc 回滚成
            // 登录**之前**的值。若主人是首次登录（之前没存过密码），
            // previous.passwordEnc 就是空串，于是重试时
            // repository.sync() 里的 Crypto.decrypt("") 失败，
            // 直接返回「本地密码解密失败」——密码其实是对的，却永远登不上。
            //
            // 所以这里从 pendingLogin 取回原始账号密码，重新落一次临时凭据再同步。
            val pending = _state.value.pendingLogin
            if (pending != null) {
                container.settings.saveCredentials(
                    pending.account,
                    pending.password.takeIf { pending.remember },
                    pending.baseUrl,
                    pending.remember,
                )
            }

            logTo("连接教务系统，登录账号…")
            // captcha 传空：让 Python 侧抛 NEED_CAPTCHA，
            // sync() 会返回 NeedsCaptcha，UI 就会弹出验证码框让用户重填。
            // 这样「重试」= 重新走一遍完整登录（含验证码），而不是拿旧图硬试。
            val outcome = doSync(null, "") { msg -> logTo(msg) }
            if (outcome is ScheduleRepository.SyncOutcome.Failure) {
                logTo("获取失败：${outcome.message}")
                // ★ 凭据类错误必须退回登录页，不能停在进度页反复重试。
                //
                // 「重试」只重跑 doSync，而 doSync 不校验密码；如果因为
                // 学号密码错误失败，留在这里重试一万次也不会成功，
                // 更糟的是旧逻辑会把它当成普通同步失败，让用户「跳过进入」
                // 后看到一个空的课程页，误以为登录成功了。
                if (isCredentialError(outcome.message)) {
                    runCatching { container.settings.logout() }
                    runCatching { container.urp.discardSession() }
                    _state.update {
                        it.copy(
                            loggedIn = false, firstFetchActive = false, firstFetchFailed = false,
                            loginError = outcome.message, settings = it.settings.copy(
                                account = "", passwordEnc = "",
                            ),
                        )
                    }
                } else {
                    _state.update { it.copy(firstFetchActive = false, firstFetchFailed = true) }
                }
            } else if (outcome is ScheduleRepository.SyncOutcome.NeedsWebLogin) {
                // 东华首次获取重试时若会话已失效，退回 CAS 登录覆盖层继续完成首同步
                pendingDhuInitialLogin = !_state.value.loggedIn
                _state.update {
                    it.copy(
                        firstFetchActive = false,
                        firstFetchFailed = false,
                        dhuLoginRequired = true,
                    )
                }
            } else {
                // 校历开学日期可能在本次同步中自动填入，重算当前周
                reloadSettings()
                jumpToday()
                _state.update {
                    it.copy(
                        loggedIn = if (outcome is ScheduleRepository.SyncOutcome.Success) true else it.loggedIn,
                        guestMode = if (outcome is ScheduleRepository.SyncOutcome.Success) false else it.guestMode,
                        firstFetchActive = false,
                        firstFetchFailed = false,
                    )
                }
                if (outcome is ScheduleRepository.SyncOutcome.Success) {
                    SyncScheduler.ensure(getApplication())
                }
            }
            refreshWidgets()
        }
    }

    /** 首次获取失败后跳过（使用本地缓存/空数据进入应用） */
    fun skipFirstFetch() = _state.update { it.copy(firstFetchActive = false, firstFetchFailed = false) }

    /** 登录页「跳过登录」：先看界面，之后随时可以回来登录 */
    fun enterGuestMode() = _state.update { it.copy(guestMode = true) }

    /** 从主界面回到登录页（例如在设置里点「登录教务」） */
    fun leaveGuestMode() = _state.update { it.copy(guestMode = false) }

    /**
     * 进度页失败后「返回登录页」。
     *
     * 与 [skipFirstFetch] 的区别：
     *   - skip：已经登录成功、只是课表没取到 → 允许带着缓存进入主界面
     *   - back：登录本身失败了 → 必须回登录页改账号密码，
     *           否则会进到一个空白课程页，让人误以为登录成功
     */
    fun backToLoginFromProgress() {
        viewModelScope.launch {
            // 回到登录页时，把刚才填过的账号带回去（密码由 pendingLogin 保留），
            // 让用户只改密码或验证码，不用重敲一遍学号。
            val pending = _state.value.pendingLogin
            _state.update {
                it.copy(
                    firstFetchActive = false,
                    firstFetchFailed = false,
                    loggedIn = false,
                    captchaRequired = false,
                    captchaImage = null,
                    settings = if (pending != null && pending.account.isNotBlank())
                        it.settings.copy(account = pending.account, baseUrl = pending.baseUrl)
                    else it.settings,
                )
            }
        }
    }

    /**
     * 判断失败原因是否属于「凭据问题」——这类错误重试无意义，必须回登录页改账号密码。
     *
     * 关键词来自 urp_bridge.py 里 login() 抛出的实际文案：
     *   「学号或密码错误」「验证码错误，请重新输入」「NEED_CAPTCHA」
     * 以及 UrpRepository 转发时的同义串。
     */
    private fun isCredentialError(message: String): Boolean {
        val m = message.lowercase()
        return listOf(
            "学号或密码", "密码错误", "badcredentials", "bad_credentials",
            "验证码错误", "badcaptcha", "bad_captcha", "need_captcha",
            "登录失败", "未绑定账号", "解密失败",
        ).any { m.contains(it) }
    }

    private fun logTo(msg: String) =
        _state.update { s -> s.copy(fetchLogs = (s.fetchLogs + msg).takeLast(10)) }

    fun logout() {
        viewModelScope.launch {
            container.backgroundSyncError.value = null

            // ★ 退出必须把 Python 侧的教务会话一起丢掉。
            //
            // 原来只清了 DataStore 和课表缓存，没动 urp_bridge 里的
            // _SESSIONS（进程内）与 filesDir/urp/*.lwp（磁盘 cookie）。
            // 后果：换账号登录后，课表/考试/成绩仍可能命中上一个账号的会话，
            // 表现为「用 A 的账号看到 B 的课表」，或者明明改了账号还是旧数据。
            //
            // discardSession 内部会 discard_cookies + reset_session，
            // 两个都清掉才算是真正退出。
            runCatching { container.urp.discardSession() }
            // 退出时同步清理东华加密会话与 WebView Cookie，防止换号登录时复用到旧会话
            container.dhu.clearSession()
            clearDhuWebViewCookies()
            pendingDhuSyncTerm = null
            pendingDhuBaseUrl = DHU_BASE_URL
            pendingDhuInitialLogin = false

            container.settings.logout()
            container.cache.clear()
            _state.update {
                MainUiState(
                    bootstrapped = true,
                    loggedIn = false,
                    settings = it.settings.copy(account = "", passwordEnc = ""),
                )
            }
            refreshWidgets()
        }
    }

    // ------------------------------------------------------------ 同步

    /** 刷新当前展示的学期课表 */
    fun refresh() {
        sync(_state.value.term)
    }

    fun selectTerm(term: TermSpec) {
        if (term == _state.value.term) return
        manualTermSelection = true
        val s = _state.value.settings
        val cached = container.cache.load(term)
        if (cached == null) {
            // Do not blank a working timetable while an uncached term is loading.
            sync(term)
            return
        }
        _state.update {
            it.copy(
                term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today),
                schedule = cached,
                syncMessage = null,
            )
        }
        sync(term)
    }

    /** 后台静默同步（定期/手动刷新），无进度页 */
    fun sync(term: TermSpec? = null) = viewModelScope.launch { doSync(term) }

    /** 可等待的同步：供登录后的首次获取 await 使用；onLog 输出阶段日志 */
    private suspend fun doSync(
        term: TermSpec? = null,
        captcha: String? = null,
        onLog: (String) -> Unit = {},
    ): ScheduleRepository.SyncOutcome {
        if (_state.value.syncing) {
            return ScheduleRepository.SyncOutcome.Failure("已有同步任务在进行")
        }
        _state.update { it.copy(syncing = true, syncMessage = null) }
        val outcome = container.repository.sync(term, captcha, onLog)
        when (outcome) {
            is ScheduleRepository.SyncOutcome.Success -> {
                container.backgroundSyncError.value = null
                val s = container.settings.first()
                val fresh = outcome.schedule
                _state.update {
                    val freshTerm = TermSpec(fresh.xnm, fresh.term)
                    val adopt = term != null || (!manualTermSelection && (it.term == null || freshTerm.rank >= it.term.rank))
                    val show = if (adopt) fresh else it.schedule
                    val shownTerm = if (adopt) freshTerm else it.term
                    it.copy(syncing = false, settings = s, term = shownTerm,
                        week = if (adopt) TermCalculator.weekOf(termStartOf(s, freshTerm), today).coerceIn(1, s.termWeeks) else it.week,
                        schedule = show, syncMessage = null)
                }
                alignPeriodsWith(fresh)
                reloadSettings()
                refreshWidgets()
            }
            is ScheduleRepository.SyncOutcome.Failure -> {
                val needRelogin = outcome.message.contains("无法解密")
                if (needRelogin) {
                    // 备份来自其他设备：密文解不开，清掉密码让用户重新输一次
                    runCatching { container.settings.clearPassword() }
                }
                _state.update {
                    it.copy(
                        syncing = false,
                        syncMessage = outcome.message,
                        loggedIn = if (needRelogin) false else it.loggedIn,
                    )
                }
            }
            // 手动同步遇到验证码：清掉 busy 标记，由登录页处理输入
            ScheduleRepository.SyncOutcome.NeedsCaptcha ->
                _state.update { it.copy(syncing = false, syncMessage = "教务系统要求验证码，请重新登录") }
            // 东华 CAS 会话失效时记录待同步学期与当前东华地址，并弹出统一身份认证覆盖层
            ScheduleRepository.SyncOutcome.NeedsWebLogin -> {
                pendingDhuSyncTerm = term
                pendingDhuBaseUrl = _state.value.settings.baseUrl.trim()
                    .takeIf { isDhuBaseUrl(it) } ?: DHU_BASE_URL
                pendingDhuInitialLogin = false
                _state.update {
                    it.copy(
                        syncing = false,
                        dhuLoginRequired = true,
                        syncMessage = "东华教务会话已过期，请重新认证",
                    )
                }
            }
        }
        return outcome
    }

    // ------------------------------------------------------------ UI 状态操作

    /**
     * 切换底栏 tab。
     *
     * 上限必须与 MainScaffold 的 TabsCount 一致。
     * 之前在「课程/日程/我的」三项时写死过 coerceIn(0, 2)，
     * 新增「学习」后点「我的」（索引 3）会被夹回 2，
     * 结果点「我的」跳到了「学习」页 —— 就是这个常数没跟着改。
     */
    // 底栏共 5 项（课程/日程/U净/学习/我的），上限从 3 改为 4
    fun setTab(index: Int) = _state.update { it.copy(selectedTab = index.coerceIn(0, 4)) }

    /**
     * 首页常用应用 → 学习页的第 [section] 栏（0 成绩 / 1 考试 / 2 六级 / 3 考研 / 4 回家）。
     *
     * 走一次性的 studySectionRequested，而不是把 selected 提升成全局状态：
     * 学习页自己还是 rememberSaveable 持有选中项，这里只负责「这一次跳过去要落在哪」。
     */
    fun openStudy(section: Int) = _state.update {
        it.copy(selectedTab = 3, studySectionRequested = section.coerceIn(0, 4))
    }

    /** 学习页已按请求切好栏，清掉标记 */
    fun consumeStudySection() = _state.update { it.copy(studySectionRequested = null) }

    /** 桌面 Widget 点击课程 → 打开详情 */
    fun openCourseFromWidget(key: String) =
        _state.update { it.copy(widgetCourseKey = key) }

    fun consumeWidgetCourseKey() =
        _state.update { it.copy(widgetCourseKey = null) }

    /** 系统通知点击 → 首页打开学习通通知中心 */
    fun requestOpenNotices() = _state.update { it.copy(selectedTab = 0, openNoticesRequested = true) }

    fun consumeOpenNotices() = _state.update { it.copy(openNoticesRequested = false) }

    /** 笔记提醒通知点击 → 首页打开该课程详情 */
    fun openNotesForCourse(course: String) =
        _state.update { it.copy(selectedTab = 0, noteCourseRequested = course) }

    fun consumeNoteCourseRequest() =
        _state.update { it.copy(noteCourseRequested = null) }

    fun selectWeek(week: Int) =
        _state.update { it.copy(week = week.coerceIn(1, it.settings.termWeeks), syncMessage = null) }

    fun changeWeek(delta: Int) = selectWeek(_state.value.week + delta)

    fun jumpToday() {
        val s = _state.value.settings
        val term = _state.value.term ?: return
        _state.update {
            it.copy(week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks))
        }
    }

    fun setPredictiveBack(value: Boolean) = viewModelScope.launch {
        container.settings.setPredictiveBack(value)
    }


    fun setStyleMode(mode: com.schedule.rachelding.ui.theme.StyleMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        com.schedule.rachelding.ui.theme.StylePreference.mode = mode
        viewModelScope.launch { container.settings.setStyleMode(mode.stored) }
    }

    fun setThemeMode(mode: com.schedule.rachelding.ui.theme.ThemeMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        com.schedule.rachelding.ui.theme.ThemePreference.mode = mode
        // 同步给系统：下次冷启动的系统 splash 才会用对深浅（Android 12+）
        com.schedule.rachelding.ui.theme.applyApplicationNightMode(
            getApplication<android.app.Application>(), mode,
        )
        viewModelScope.launch { container.settings.setThemeMode(mode.stored) }
    }

    /**
     * 小组件外观：深浅。
     *
     * 写盘后立刻 requestUpdateAll —— 否则要等下一次分钟级刷新
     * 才能在桌面上看到变化，用户会以为设置没生效。
     */
    fun setWidgetDarkMode(mode: com.schedule.rachelding.widget.WidgetDarkMode) {
        viewModelScope.launch {
            container.settings.setWidgetDarkMode(mode.stored)
            com.schedule.rachelding.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }


    /**
     * 探测 root 后回调（主线程）。
     *
     * 自动闹钟要靠 su 才能写进系统时钟，没 root 就是「开关亮着但不响」，
     * 所以打开开关前先问一次，由 UI 决定是放行还是弹说明。
     */
    fun checkRootThen(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.schedule.rachelding.notify.ClassAlarm.hasRoot()
            }
            onResult(ok)
        }
    }

    fun setBaseUrl(value: String) {
        viewModelScope.launch {
            val next = value.trim()
            val prev = state.value.settings.baseUrl.trim()
            container.settings.setBaseUrl(next)
            if (!isDhuBaseUrl(prev) && isDhuBaseUrl(next)) {
                // 从 10 节制学校切到东华时同步升级为 13 节标准作息，避免晚间课程被裁切
                val s = container.settings.first()
                if (s.periodTimesJson.isNotBlank() && s.periodTimes().size == 10) {
                    container.settings.setPeriodTimes(dhuDefaultPeriodTimes())
                }
            }
            if (prev.trimEnd('/') != next.trimEnd('/')) {
                // 缓存本身按学校分文件保留（见 ScoreCache.scope），
                // 只有「成绩变动基线」是全局的，换学校要废掉，否则新学校第一次抓取会误报变动。
                runCatching {
                    java.io.File(
                        getApplication<android.app.Application>().filesDir,
                        "score_fingerprint.json",
                    ).delete()
                }
            }
            reloadSettings()
        }
    }

    /**
     * 学习页切换学校（只换「查成绩/考试」的那一侧）。
     *
     * ★ 与 [setBaseUrl] 的分工
     *
     *   [setBaseUrl] 换的是课表来源，会连带换掉课表缓存、作息、调课通知。
     *   学习页只是「看一眼另一所学校的成绩」，不该把课表也搬走 ——
     *   原来它直接调 setBaseUrl，结果天津的课表配上了梧州的地址，
     *   课程页就冒出一条本不存在的调课通知，WzzyRepository 还会拿天津的学号
     *   去梧州 CAS 登录，报「登录页未找到 _sessionid」。
     *
     *   这里只写 settings.studyBaseUrl，并把当前这所学校的账号先存进
     *   StudyAccountsStore —— 切回来时账号还是原来那套。
     */
    fun setStudySchool(url: String) {
        viewModelScope.launch {
            // ★ 这里以前会顺手 store.put(当前学校, settings.account, settings.passwordEnc)，
            //   想把「当前学校的账号」留住 —— 但它拿的是**课表账号**，不是学习页账号。
            //   于是从梧州切走时，梧州那条记录被改写成天津学号，
            //   再切回梧州就成了「不是这所学校的账号」，被 borrowed 判定清掉，表现就是"又要重新登录"。
            //
            //   账号在「填写账号」那一刻已经落盘了，这里不需要再写任何东西。
            container.settings.setStudyBaseUrl(url.trim())
            reloadSettings()
        }
    }

    /** 学习页实际生效的教务地址：没单独设就是课表那所 */
    fun studyBaseUrlOf(): String {
        val s = state.value.settings
        return s.studyBaseUrl.ifBlank { s.baseUrl }
    }

    /**
     * 学习页当前学校该用的账号密码。
     *
     * 优先用 StudyAccountsStore 里按学校存的那份；这所学校没存过、
     * 且它就是课表学校时，回落到 settings 的账号。两者都没有就返回空串，
     * 由学习页提示「在这页填一次这所学校的账号」。
     */
    fun studyCredsOf(): Pair<String, String> {
        val s = state.value.settings
        val base = studyBaseUrlOf()
        // 课表来源：只认缓存里明确记下来的地址，不回退到 settings.baseUrl。
        // 老缓存没有这个字段时无从判断，宁可要求重填，也不能拿旧账号去别的学校登录。
        val scheduleOrigin = state.value.schedule?.baseUrl?.takeIf { it.isNotBlank() }
        val baseIsOrigin = scheduleOrigin != null &&
            base.trimEnd('/').equals(scheduleOrigin.trimEnd('/'), ignoreCase = true)

        val store = com.schedule.rachelding.data.local.StudyAccountsStore(
            getApplication<android.app.Application>(),
        )
        val saved = runCatching { store.get(base) }.getOrNull()
        if (saved != null && saved.account.isNotBlank()) {
            // ★ 剔掉「借来的账号」。
            //
            //   早期版本在学习页切学校时，会把「当时那所学校」的账号写进新学校名下，
            //   于是梧州这条记录里躺着天津学号（实测两份 account 完全相同）。
            //   判据：账号与课表账号一字不差、但这所学校不是课表来源 ——
            //   两所学校不可能共用一个学号，只能是脏数据。清掉，让用户重填。
            val borrowed = saved.account.trim() == s.account.trim() && !baseIsOrigin
            if (borrowed) {
                runCatching { store.put(base, "", "") }
            } else {
                val pwd = runCatching {
                    com.schedule.rachelding.data.local.Crypto.decrypt(saved.passwordEnc)
                }.getOrNull().orEmpty()
                return saved.account to pwd
            }
        }

        // 回落到课表账号：只有「学习页学校 == 课表来源 == 设置里的地址」三者一致才允许
        val sameAsSchedule = scheduleOrigin != null && baseIsOrigin &&
            s.baseUrl.trimEnd('/').equals(scheduleOrigin.trimEnd('/'), ignoreCase = true)
        if (sameAsSchedule) {
            val pwd = runCatching {
                com.schedule.rachelding.data.local.Crypto.decrypt(s.passwordEnc)
            }.getOrNull().orEmpty()
            return s.account to pwd
        }
        return "" to ""
    }

    /** 学习页里为当前学校记一次账号（例如切到梧州后填梧州学号） */
    fun saveStudyCreds(account: String, password: String) {
        val base = studyBaseUrlOf()
        if (base.isBlank() || account.isBlank()) return
        val enc = runCatching {
            com.schedule.rachelding.data.local.Crypto.encrypt(password)
        }.getOrDefault("")
        com.schedule.rachelding.data.local.StudyAccountsStore(getApplication<android.app.Application>())
            .put(base, account.trim(), enc)
        // 凭据是文件级状态，必须显式通知 UI 重算（reloadSettings 不会让 settings 变值）
        _state.update { it.copy(studyCredsEpoch = it.studyCredsEpoch + 1) }
        viewModelScope.launch { reloadSettings() }
    }

    fun setTermStartEpochDay(value: Long) {
        viewModelScope.launch {
            val term = _state.value.term ?: TermCalculator.autoTerm()
            container.settings.setTermStartEpochDay(value, term)
            reloadSettings()
            jumpToday()
        }
    }


    /**
     * 节次默认跟随教务。
     *
     * 课表里出现过的最大节次如果比当前作息表多，就按「上一节结束 +5 分钟、
     * 每节 40 分钟」把缺的补齐；只补不删 —— 用户手动加的节不会被抹掉。
     * 想完全手动控制，在「上课时间」里关掉「跟随教务」开关。
     */
    private suspend fun alignPeriodsWith(schedule: CachedSchedule?) {
        if (!container.settings.first().periodsFollowSync) return
        val maxSection = schedule?.courses?.maxOfOrNull { it.endPeriod } ?: return
        val current = container.settings.first().periodTimes()
        if (current.isEmpty() || current.size >= maxSection) return
        val list = current.toMutableList()
        var last = list.last()
        while (list.size < maxSection) {
            val startMin = last.endHour * 60 + last.endMinute + 5
            val endMin = startMin + 40
            last = PeriodTime(
                period = list.size + 1,
                startHour = (startMin / 60) % 24, startMinute = startMin % 60,
                endHour = (endMin / 60) % 24, endMinute = endMin % 60,
            )
            list += last
        }
        container.settings.setPeriodTimes(list)
    }

    fun setPeriodsFollowSync(follow: Boolean) {
        viewModelScope.launch {
            container.settings.setPeriodsFollowSync(follow)
            reloadSettings()
            if (follow) {
                alignPeriodsWith(_state.value.schedule)
                reloadSettings()
            }
        }
    }

    fun setPeriodTimes(list: List<PeriodTime>) {
        viewModelScope.launch {
            container.settings.setPeriodTimes(list)
            reloadSettings()
        }
    }

    /** 学期周数（4..30），调整后回到“当前周” */
    fun setTermWeeks(weeks: Int) {
        viewModelScope.launch {
            container.settings.setTermWeeks(weeks)
            reloadSettings()
            jumpToday()
        }
    }

    /** 是否在课表中显示周六周日 */
    fun setShowWeekend(value: Boolean) {
        viewModelScope.launch {
            container.settings.setShowWeekend(value)
            reloadSettings()
        }
    }

    /** 节假日标注总开关 */
    fun setHolidayMark(value: Boolean) {
        viewModelScope.launch {
            container.settings.setHolidayMark(value)
            reloadSettings()
        }
    }

    /** 调休补班标注开关 */
    fun setHolidayRestMark(value: Boolean) {
        viewModelScope.launch {
            container.settings.setHolidayRestMark(value)
            reloadSettings()
        }
    }

    /** 取消 / 恢复某一天的标注 */
    fun toggleHolidayHidden(date: String) {
        viewModelScope.launch {
            val cur = _state.value.settings.holidayHidden
            val next = if (date in cur) cur - date else cur + date
            container.settings.setHolidayHidden(next)
            reloadSettings()
        }
    }

    // ── 自动上课闹钟 ──────────────────────────────────────────────────────

    /**
     * 开关 / 改时间后重建闹钟。
     *
     * ★ 必须切到 IO 线程。
     *
     *   `ClassAlarm.reschedule` 内部会走 `su -c am start` 建系统闹钟，
     *   过程中有 `waitFor(8s)`、`Thread.sleep(1200)`、以及最多 3 次
     *   带 500ms 间隔的 provider 查询 —— 全是**阻塞调用**。
     *   viewModelScope.launch 默认跑在主线程，所以之前一开这个开关，
     *   界面就卡住好几秒（用户反馈的「再打开会卡住一段时间」就是这个）。
     *
     *   现在把整段 runBlocking 的编排放到 Dispatchers.IO，
     *   主线程只负责最后更新 UI 状态。
     */
    /**
     * 开关「后台保持登录 / 每小时检查新成绩」。
     *
     * 现在这个开关是真的会跑的：
     *   开启 → 排一个每 60 分钟的 WorkManager 周期任务，
     *          任务里探活 → 必要时自动登录 → 抓成绩 → 指纹比对 → 有新增就通知。
     *   关闭 → 取消任务，并清掉失败连击计数。
     *
     * 之所以现在才敢接上：以前没有自动识别验证码，每次轮询都要人盯着输图，
     * 定时任务等于每次必然失败。现在 captcha_ocr 补上了这一环。
     */
    /**
     * 梧州「后台保持登录」。
     *
     * 与 URP 那套不同：这里只排一个 60 分钟一次的周期任务做会话探活，
     * 不启动前台服务（没有成绩轮询，不需要常驻通知），也不自动重登。
     */
    fun setWzzyKeepAliveEnabled(value: Boolean) {
        viewModelScope.launch {
            container.settings.setWzzyKeepAliveEnabled(value)
            val app = getApplication<android.app.Application>()
            if (value) com.schedule.rachelding.data.WzzyKeepAliveWorker.enable(app)
            else com.schedule.rachelding.data.WzzyKeepAliveWorker.disable(app)
            reloadSettings()
        }
    }

    fun setWzzyPollStart(value: String) {
        viewModelScope.launch { container.settings.setWzzyPollStart(value); reloadSettings() }
    }

    fun setWzzyPollEnd(value: String) {
        viewModelScope.launch { container.settings.setWzzyPollEnd(value); reloadSettings() }
    }

    /** 确保教务会话可用：探活失败就用保存的账号密码自动重登。 */
    suspend fun ensureUrpSession(): Boolean = runCatching {
        val repo = container.urp
        if (repo.sessionState(probe = true).alive) true
        else repo.loginAuto().ok
    }.getOrDefault(false)

    /** 用教务会话抓页面 HTML。 */
    suspend fun urpFetchHtml(url: String): String = runCatching { container.urp.fetchHtml(url) }.getOrDefault("")

    /** 给 WebView 打开教务受保护页面用的 cookie。 */
    suspend fun urpCookieJson(): String = runCatching { container.urp.cookiesJson() }.getOrDefault("[]")

    fun setUrpHeartbeatServiceEnabled(value: Boolean) {
        viewModelScope.launch {
            // ① 先落盘。Worker 开头就查这个值，
            //    关开关时即使有任务正在跑，也会立刻自行退出。
            container.settings.setUrpHearbeatServiceEnabled(value)

            withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                val log = ScorePollLog(ctx)
                if (value) {
                    // 统一走 applyWindow：它会按当前时段决定
                    // 「立刻排周期任务」还是「排到下次开始时刻自动恢复」。
                    val s = container.settings.first()
                    ScorePollScheduler.applyWindow(ctx, s, log)
                    // 在时段内才立刻跑一次；时段外跑了也是白跑
                    if (s.shouldPollNow()) {
                        ScorePollScheduler.runNow(ctx)
                        log.info("轮询已开启 · ${s.pollWindowText()} 内每小时检查，有更新会通知")
                    } else {
                        log.info("轮询已开启 · 当前不在时段（${s.pollWindowText()}），到点自动开始")
                    }
                    ScorePollStatus.update(ctx) { st -> st.copy(
                        enabled = true,
                        failStreak = 0,
                        lastResult = "pending",
                        lastMessage = if (s.shouldPollNow()) {
                            "已开启，正在执行第一次检查…"
                        } else {
                            "已开启，当前不在时段（${s.pollWindowText()}），到点自动开始"
                        },
                    ) }
                } else {
                    // 关：周期任务 + 一次性唤醒任务一起取消
                    ScorePollScheduler.cancel(ctx)
                    log.info("轮询已关闭")
                    ScorePollStatus.update(ctx) { st -> st.copy(
                        enabled = false,
                        lastResult = "skipped",
                        lastMessage = "轮询已关闭",
                        failStreak = 0,
                    ) }
                }
            }

            // ⑤ 最后刷新 UI 状态，让开关立刻反映最终结果
            reloadSettings()
        }
    }

    /** 改轮询开始时间。 */
    fun setPollWindowStart(value: String) {
        viewModelScope.launch {
            container.settings.setPollWindowStart(value)
            reloadSettings()
            withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                ScorePollLog(ctx).info("轮询时段改为 $value 开始")
                applyPollWindowNow(ctx)
            }
        }
    }

    /** 改轮询结束时间。 */
    fun setPollWindowEnd(value: String) {
        viewModelScope.launch {
            container.settings.setPollWindowEnd(value)
            reloadSettings()
            withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                ScorePollLog(ctx).info("轮询时段改为 $value 结束")
                applyPollWindowNow(ctx)
            }
        }
    }

    /**
     * 按当前时段规则重排轮询。
     *
     * 在时段内 → 确保任务在排期；
     * 在时段外 → 取消任务（但保留开关值，明天到点还能自己恢复）。
     *
     * 注意：这里刻意不动 [AppSettings.urpHeartbeatServiceEnabled]。
     * 开关代表「用户想开」，时段只决定「此刻跑不跑」，
     * 两者混在一起的话，用户在半夜关掉再打开就分不清是谁关的了。
     */
    private fun applyPollWindowNow(ctx: android.content.Context) = viewModelScope.launch(Dispatchers.IO) {
        val s = container.settings.first()
        val log = ScorePollLog(ctx)
        // 统一交给 Scheduler.applyWindow：它内部会判断时段内外，
        // 时段外会排一个「到点自动恢复」的一次性任务，不会留下永久空洞。
        ScorePollScheduler.applyWindow(ctx, s, log)
        if (s.urpHeartbeatServiceEnabled) {
            ScorePollStatus.update(ctx) { st -> st.copy(
                enabled = true,
                lastMessage = if (s.shouldPollNow()) {
                    "运行中（${s.pollWindowText()}）"
                } else {
                    "当前不在轮询时段（${s.pollWindowText()}），已排定到点自动恢复"
                },
            ) }
        }
    }

    /**
     * 检查并应用时段规则。冷启动、每小时 tick 都会调。
     *
     * 为什么需要这个而不是只靠 WorkManager：
     *   WorkManager 的周期任务在时段外我们会主动取消，
     *   取消之后它自己不会回来。必须有人在「到达开始时间」时重新排上。
     *   这里由 [PollWindowTicker] 在时段边界附近兜一次。
     */
    fun refreshPollWindow() {
        viewModelScope.launch(Dispatchers.IO) {
            applyPollWindowNow(getApplication())
        }
    }

    fun setAutoAlarmEnabled(value: Boolean) {
        viewModelScope.launch {
            container.settings.setAutoAlarmEnabled(value)
            withContext(Dispatchers.IO) {
                if (value) {
                    runCatching { ClassAlarm.reschedule(getApplication(), container.settings) }
                } else {
                    runCatching { ClassAlarm.cancel(getApplication()) }
                    container.settings.setAlarmTodayNote("")
                }
            }
            reloadSettings()
        }
    }

    fun setAlarmFirstTime(value: String) {
        viewModelScope.launch {
            container.settings.setAlarmFirstTime(value)
            withContext(Dispatchers.IO) {
                runCatching { ClassAlarm.reschedule(getApplication(), container.settings) }
            }
            reloadSettings()
        }
    }

    fun setAlarmSecondTime(value: String) {
        viewModelScope.launch {
            container.settings.setAlarmSecondTime(value)
            withContext(Dispatchers.IO) {
                runCatching { ClassAlarm.reschedule(getApplication(), container.settings) }
            }
            reloadSettings()
        }
    }

    /** 跳到系统「闹钟和提醒」权限页，让用户手动开精确闹钟权限。 */
    fun openExactAlarmSettings() {
        ClassAlarm.openExactAlarmSettings(getApplication())
    }

    // ---------------------------------------------------------- 上课提醒

    fun setClassReminderEnabled(value: Boolean) = viewModelScope.launch {
        container.settings.setClassReminderEnabled(value)
        reloadSettings()
        rescheduleClassReminders()
    }

    fun setClassReminderBefore(value: Boolean) = viewModelScope.launch {
        container.settings.setClassReminderBefore(value)
        reloadSettings()
        rescheduleClassReminders()
    }

    fun setClassReminderOnStart(value: Boolean) = viewModelScope.launch {
        container.settings.setClassReminderOnStart(value)
        reloadSettings()
        rescheduleClassReminders()
    }

    fun setClassReminderOnEnd(value: Boolean) = viewModelScope.launch {
        container.settings.setClassReminderOnEnd(value)
        reloadSettings()
        rescheduleClassReminders()
    }

    fun setClassReminderAdvance(minutes: Int) = viewModelScope.launch {
        container.settings.setClassReminderAdvance(minutes)
        reloadSettings()
        rescheduleClassReminders()
    }

    fun setNickname(value: String) = viewModelScope.launch {
        container.settings.setNickname(value)
        reloadSettings()
    }

    fun setWeatherPlace(lat: Double, lon: Double, city: String) = viewModelScope.launch {
        container.settings.setWeatherPlace(lat, lon, city)
        reloadSettings()
        // ★ 地址变了，小组件的天气缓存必须作废。
        //
        // WidgetWeather 有 15 分钟缓存（FRESH_MS），
        // 不清的话用户改完位置后，小组件仍会显示旧城市的天气最长 15 分钟。
        // 清完再立即刷新一次，让新位置立刻生效。
        runCatching {
            com.schedule.rachelding.widget.WidgetWeather.invalidate(getApplication())
            com.schedule.rachelding.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    fun clearWeatherPlace() = viewModelScope.launch {
        container.settings.clearWeatherPlace()
        reloadSettings()
        runCatching {
            com.schedule.rachelding.widget.WidgetWeather.invalidate(getApplication())
            com.schedule.rachelding.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    /** 整批重排上课提醒；课表导入完成或设置变化后调用。 */
    fun rescheduleClassReminders() = viewModelScope.launch(Dispatchers.IO) {
        val s = container.settings.first()
        // 与日程页/小组件/常驻通知保持同一套取课规则：
        // 手动添加的课程也必须有提醒，不能只取教务课；
        // ★ 还要套停课 / 调课 / 永久隐藏，否则停掉的课仍会排提醒。
        val courses = com.schedule.rachelding.data.local.EffectiveCourses
            .forWeek(getApplication(), s)
        com.schedule.rachelding.notify.ClassReminders.reschedule(getApplication(), courses, s)
    }

    /** 隐藏/恢复一门课（仅本地显示，不影响同步） */
    fun toggleCourseHidden(key: String) {
        viewModelScope.launch {
            val s = container.settings.first()
            val next = if (key in s.hiddenCourses) s.hiddenCourses - key else s.hiddenCourses + key
            container.settings.setHiddenCourses(next)
            reloadSettings()
            // 隐藏 / 恢复会影响「哪些课要提醒」，必须重排。
            // 原来只刷了设置，隐藏掉的课照样会排上课提醒。
            withContext(Dispatchers.IO) {
                runCatching { ClassAlarm.reschedule(getApplication(), container.settings) }
                runCatching {
                    com.schedule.rachelding.notify.ClassNoticeService.start(
                        getApplication<android.app.Application>()
                    )
                }
            }
        }
    }

    /** 统计页：设置课程标签（类型/学分/硬核） */
    fun setCourseMeta(fullName: String, meta: com.schedule.rachelding.data.model.CourseMeta) = viewModelScope.launch {
        container.settings.setCourseMeta(fullName, meta)
        reloadSettings()
    }

    /** 统计页：设置总学费（元） */
    fun setTuitionFee(fee: Int) = viewModelScope.launch {
        container.settings.setTuitionFee(fee)
        reloadSettings()
    }

    /** 添加用户手动课程（本地存储，与教务课表合并显示） */
    /**
     * 编辑课程信息：覆盖同一时段的旧自定义记录。
     *
     * 与 addCustomCourse 的区别：这个是「改」，同名同时段的旧记录会被替换，
     * 不会在课表里留下两门一模一样的课。
     */
    // ── 调课 / 停课 ─────────────────────────────────────────────────────

    /**
     * 保存一条调课 / 停课规则，并立刻刷新课表。
     *
     * 刷新是必须的：课表数据在 state 里是快照，不重新读的话
     * 用户保存完看不到任何变化，会以为没生效。
     */
    fun saveCourseAdjustment(a: com.schedule.rachelding.data.model.CourseAdjustment) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.adjustments.upsert(a) }
            reloadAdjustments()
        }
    }

    /** 撤销一条规则。 */
    fun removeCourseAdjustment(a: com.schedule.rachelding.data.model.CourseAdjustment) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.adjustments.remove(a) }
            reloadAdjustments()
        }
    }

    /**
     * 把存储里的规则读进 state，供课表与详情页使用。
     *
     * ── 为什么光刷 state 不够 ────────────────────────────────────────
     * 停课 / 调课影响的不只是课表这一屏，还有三个「已经按旧课表算好」的东西：
     *
     *   ① 上课闹钟 —— AlarmManager 里已经排好的那条不会自己消失。
     *      停了课但闹钟照响，是主人实际遇到的 bug 之一。
     *   ② 常驻通知 —— ClassNoticeService 前台服务里的「即将上课」文案
     *      是上次 refreshOnce 的结果，课停了它不会自己改。
     *   ③ 桌面小组件 —— WidgetData 每次拉取时读规则（已修），
     *      但刷新是定时触发的，不主动踢一下要等最多一分钟。
     *
     * 所以这里三件一起做：重排闹钟、重启通知服务、刷新小组件。
     */
    private suspend fun reloadAdjustments() {
        val list = withContext(Dispatchers.IO) { container.adjustments.load() }
        _state.update { it.copy(courseAdjustments = list) }

        // ① 重排闹钟：内部按「本周真正要上的课」重新算，
        //    停掉的课不会再有闹钟；调课后的新位置会排上。
        withContext(Dispatchers.IO) {
            runCatching { ClassAlarm.reschedule(getApplication(), container.settings) }
        }

        // ② 常驻通知：重启前台服务让它按新课表重新计算文案。
        //    服务内部已改用 EffectiveCourses，重启即生效。
        withContext(Dispatchers.IO) {
            runCatching {
                val app = getApplication<android.app.Application>()
                com.schedule.rachelding.notify.ClassNoticeService.start(app)
            }
        }

        // ③ 小组件：立即刷新，不等下一分钟的 tick
        runCatching {
            com.schedule.rachelding.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    fun saveCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.upsertCustomCourse(c)
    }

    fun addCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.addCustomCourse(c)
        reloadSettings()
    }

    /** 删除用户手动课程 */
    fun removeCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.removeCustomCourse(c)
        reloadSettings()
    }

    /** 恢复全部被隐藏的课程 */
    fun restoreAllCourses() {
        viewModelScope.launch {
            container.settings.setHiddenCourses(emptySet())
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：添加每周重复的事务占用 */
    fun addBusyBlock(title: String, dayOfWeek: Int, startMin: Int, endMin: Int) {
        if (title.isBlank() || endMin <= startMin) return
        viewModelScope.launch {
            val s = container.settings.first()
            val nextId = (s.busyBlocks.maxOfOrNull { it.id } ?: 0L) + 1
            val block = com.schedule.rachelding.data.model.BusyBlock(
                id = nextId,
                title = title.trim(),
                dayOfWeek = dayOfWeek.coerceIn(1, 7),
                startMin = startMin.coerceIn(0, 24 * 60),
                endMin = endMin.coerceIn(0, 24 * 60),
            )
            container.settings.setBusyBlocks(s.busyBlocks + block)
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：删除事务占用 */
    fun removeBusyBlock(id: Long) {
        viewModelScope.launch {
            val s = container.settings.first()
            container.settings.setBusyBlocks(s.busyBlocks.filterNot { it.id == id })
            reloadSettings()
        }
    }

    /** 同步设置派生的运行时副作用（成绩缓存分区与系统夜间模式），便于上层与状态更新合并执行。 */
    private fun applySettingsSideEffects(s: AppSettings) {
        // 成绩 / 考试缓存按学校分开存，切学校时各留一份，不再互相覆盖
        container.scoreCache.scope =
            com.schedule.rachelding.data.ScoreCache.scopeOf(s.baseUrl, s.account)
        // 冷启动对账：系统侧的应用夜间模式可能被清掉（清数据 / 换机恢复），这里补一次
        runCatching {
            com.schedule.rachelding.ui.theme.applyApplicationNightMode(
                getApplication<android.app.Application>(),
                com.schedule.rachelding.ui.theme.ThemeMode.of(s.themeMode),
            )
        }
    }

    private suspend fun reloadSettings() {
        val s = container.settings.first()
        applySettingsSideEffects(s)
        _state.update { it.copy(settings = s) }
        refreshWidgets()
    }

    // ---------------- 检查更新 ----------------

    /**
     * 检查 GitHub 上是否有更新的 Release。
     *
     * @param manual 手动点「检查更新」：结果要回显（已是最新 / 失败）；
     * 自动检查只在后台默默失败（断网、被墙、GitHub 抽风时弹错误框只会吓人）。
     */
    fun checkUpdate(manual: Boolean = false) {
        if (_state.value.updateChecking) return
        val primary = _state.value.settings.updateManifestUrl.trim()
        _state.update { it.copy(updateChecking = true, updateHint = null, updateHintError = false) }
        viewModelScope.launch {
            val checker = com.schedule.rachelding.data.update.UpdateChecker(
                com.schedule.rachelding.BuildConfig.VERSION_NAME,
            )
            // 多源并查、取版本最高的那个：
            //   GitHub Release / Gitee Release 任一发布都能被发现，
            //   静态 update.json 只作兜底，不再是唯一决定因素。
            val sources = listOf(
                // Gitee 优先（国内可达性好），GitHub 次之，静态清单兜底
                "https://gitee.com/api/v5/repos/A3238267611/SchedR/releases/latest",
                "https://api.github.com/repos/Alansmaolt/SchedR/releases/latest",
                "https://gitee.com/A3238267611/SchedR/raw/main/update.json",
                primary,
            ).filter { it.isNotBlank() }.distinct()

            var best: com.schedule.rachelding.data.update.UpdateInfo? = null
            var lastErr: Throwable? = null
            for (src in sources) {
                val r = checker.check(src)
                r.onSuccess { info ->
                    val b = best
                    if (b == null ||
                        com.schedule.rachelding.data.update.UpdateChecker.compare(info.version, b.version) > 0
                    ) {
                        best = info
                    }
                }
                r.onFailure { lastErr = it }
            }
            val now = System.currentTimeMillis()
            runCatching { container.settings.setLastUpdateCheckAt(now) }
            val info = best
            if (info != null) {
                val skipped = _state.value.settings.skippedUpdateVersion == info.version
                _state.update {
                    it.copy(
                        updateChecking = false,
                        updateAvailable = if (info.newer && !skipped) info else null,
                        updateHint = when {
                            info.newer && skipped -> "新版本 ${info.version} 已跳过提示"
                            info.newer -> null
                            else -> "已是最新版本 ${com.schedule.rachelding.BuildConfig.VERSION_NAME}"
                        },
                        updateHintError = false,
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        updateChecking = false,
                        // 自动检查失败就安静，手动才报
                        updateHint = if (manual) (lastErr?.message ?: "检查更新失败") else null,
                        updateHintError = manual,
                    )
                }
            }
        }
    }

    /** 关掉更新弹窗（「以后再说」），不记住任何东西，下次仍会提示 */
    fun dismissUpdatePrompt() = _state.update { it.copy(updateAvailable = null) }

    /** 用户选择「这个版本不再提示」 */
    /** 更新源地址：空 = 未配置 */
    fun setUpdateManifestUrl(url: String) {
        viewModelScope.launch {
            container.settings.setUpdateManifestUrl(url)
            reloadSettings()
        }
    }

    fun skipUpdateVersion(version: String) {
        _state.update { it.copy(updateAvailable = null) }
        viewModelScope.launch { runCatching { container.settings.skipUpdateVersion(version) } }
    }

    /** 冷启动自动检查：距上次检查超过 12 小时才查，避免每次杀进程回来都打 GitHub */
    fun autoCheckUpdate() {
        viewModelScope.launch {
            val s = container.settings.first()
            val now = System.currentTimeMillis()
            if (now - s.lastUpdateCheckAt < 12 * 60 * 60 * 1000L) return@launch
            checkUpdate(manual = false)
        }
    }
}
