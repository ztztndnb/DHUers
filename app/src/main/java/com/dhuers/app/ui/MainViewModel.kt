package com.dhuers.app.ui

import android.app.Application
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dhuers.app.TimetableApp
import com.dhuers.app.SyncScheduler
import com.dhuers.app.data.ScheduleRepository
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.TermSpec
import com.dhuers.app.data.dhu.DhuSession
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.local.DHU_BASE_URL
import com.dhuers.app.data.local.ScheduleStyleConfig
import com.dhuers.app.data.local.isDhuBaseUrl
import com.dhuers.app.data.local.mergedCourses
import com.dhuers.app.data.model.CachedSchedule
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.data.model.CourseChange
import com.dhuers.app.data.model.dhuDefaultPeriodTimes
import com.dhuers.app.ui.login.clearDhuWebViewCookies
import com.dhuers.app.widget.WidgetUpdater
import com.dhuers.app.notify.ClassAlarm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.dhuers.app.data.local.BottomBarConfig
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
    val courseNotes: List<com.dhuers.app.data.model.CourseNote> = emptyList(),
    /** 调课 / 停课规则：只影响指定那一周，教务同步不会覆盖 */
    val courseAdjustments: List<com.dhuers.app.data.model.CourseAdjustment> =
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
    val updateAvailable: com.dhuers.app.data.update.UpdateInfo? = null,
    /** 手动检查更新的一次性提示（已是最新 / 检查失败），显示在关于页 */
    val updateHint: String? = null,
    /** 一次性提示是否为错误色 */
    val updateHintError: Boolean = false,
    /** 需要打开东华大学统一身份认证 WebView 覆盖层 */
    val dhuLoginRequired: Boolean = false,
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
    val iconStyle: StateFlow<com.dhuers.app.data.local.AppIconStyle> = _iconStyle.asStateFlow()

    /** 切换桌面图标。返回 false 表示系统拒绝（极少数 ROM 会拦） */
    fun setIconStyle(style: com.dhuers.app.data.local.AppIconStyle): Boolean {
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
            ?: com.dhuers.app.data.local.TabId.COURSE
        return com.dhuers.app.data.local.TabId.ALL.indexOf(first).takeIf { it >= 0 } ?: 0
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
            com.dhuers.app.ui.theme.ThemePreference.mode =
                com.dhuers.app.ui.theme.ThemeMode.of(settings.themeMode)
            com.dhuers.app.ui.theme.StylePreference.mode =
                com.dhuers.app.ui.theme.StyleMode.of(settings.styleMode)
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
    fun saveCourseNote(note: com.dhuers.app.data.model.CourseNote) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.upsert(note)
            // 提醒落库后立刻重排闹钟，否则设了提醒也不会响
            com.dhuers.app.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun deleteCourseNote(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.delete(id)
            com.dhuers.app.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun setCourseNoteDone(id: String, done: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.setDone(id, done)
            // 已完成的提醒要撤掉，未完成的要重新排队
            com.dhuers.app.notify.NoteReminders.reschedule(getApplication())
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
        alignPeriodsWith(schedule)
        s = container.settings.first()
        com.dhuers.app.ui.theme.ThemePreference.mode =
            com.dhuers.app.ui.theme.ThemeMode.of(s.themeMode)
        com.dhuers.app.ui.theme.StylePreference.mode =
            com.dhuers.app.ui.theme.StyleMode.of(s.styleMode)
        applySettingsSideEffects(s)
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
            // 保留 welcomeCompleted 原状态：若当前处于「初次设置」引导中，
            // 同步进度与结果会留在 WelcomeScreen 的教务步骤内展示，让用户点击「下一步」
            // 继续连接学习通与配置偏好，不再提前结束欢迎引导直接跳进首页。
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
                                // CAS 认证已成功并保存会话，仅课表拉取失败；
                                // 置 loggedIn=true，使「稍后同步 / 跳过进入」可正常继续后续步骤
                                loggedIn = true,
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

    /** 首次获取失败后重试 */
    fun retryFirstFetch() {
        if (_state.value.firstFetchActive) return
        viewModelScope.launch {
            _state.update { it.copy(firstFetchActive = true, firstFetchFailed = false, fetchLogs = emptyList()) }
            logTo("连接东华大学教务系统，重新同步课表…")
            when (val outcome = doSync(null) { msg -> logTo(msg) }) {
                is ScheduleRepository.SyncOutcome.Failure -> {
                    logTo("获取失败：${outcome.message}")
                    _state.update { it.copy(firstFetchActive = false, firstFetchFailed = true, loginError = outcome.message) }
                }
                ScheduleRepository.SyncOutcome.NeedsWebLogin -> {
                    // 东华首次获取重试时若会话已失效，退回 CAS 登录覆盖层继续完成首同步
                    pendingDhuInitialLogin = !_state.value.loggedIn
                    _state.update {
                        it.copy(
                            firstFetchActive = false,
                            firstFetchFailed = false,
                            dhuLoginRequired = true,
                        )
                    }
                }
                is ScheduleRepository.SyncOutcome.Success -> {
                    reloadSettings()
                    jumpToday()
                    _state.update {
                        it.copy(
                            loggedIn = true,
                            guestMode = false,
                            firstFetchActive = false,
                            firstFetchFailed = false,
                        )
                    }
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
        _state.update {
            it.copy(
                firstFetchActive = false,
                firstFetchFailed = false,
                loggedIn = false,
            )
        }
    }

    private fun logTo(msg: String) =
        _state.update { s -> s.copy(fetchLogs = (s.fetchLogs + msg).takeLast(10)) }

    fun logout() {
        viewModelScope.launch {
            container.backgroundSyncError.value = null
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
        onLog: (String) -> Unit = {},
    ): ScheduleRepository.SyncOutcome {
        if (_state.value.syncing) {
            return ScheduleRepository.SyncOutcome.Failure("已有同步任务在进行")
        }
        _state.update { it.copy(syncing = true, syncMessage = null) }
        val outcome = container.repository.sync(term, onLog)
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
                _state.update {
                    it.copy(
                        syncing = false,
                        syncMessage = outcome.message,
                    )
                }
            }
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


    fun setStyleMode(mode: com.dhuers.app.ui.theme.StyleMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        com.dhuers.app.ui.theme.StylePreference.mode = mode
        viewModelScope.launch { container.settings.setStyleMode(mode.stored) }
    }

    fun setThemeMode(mode: com.dhuers.app.ui.theme.ThemeMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        com.dhuers.app.ui.theme.ThemePreference.mode = mode
        // 同步给系统：下次冷启动的系统 splash 才会用对深浅（Android 12+）
        com.dhuers.app.ui.theme.applyApplicationNightMode(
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
    fun setWidgetDarkMode(mode: com.dhuers.app.widget.WidgetDarkMode) {
        viewModelScope.launch {
            container.settings.setWidgetDarkMode(mode.stored)
            com.dhuers.app.widget.WidgetUpdater.requestUpdateAll(getApplication())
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
                com.dhuers.app.notify.ClassAlarm.hasRoot()
            }
            onResult(ok)
        }
    }

    fun setBaseUrl(value: String) {
        viewModelScope.launch {
            container.settings.setBaseUrl(value.trim())
            reloadSettings()
        }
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

    /** 更新课程表样式配置 */
    fun setScheduleStyle(config: ScheduleStyleConfig) {
        viewModelScope.launch {
            container.settings.setScheduleStyle(config)
            reloadSettings()
        }
    }

    /** 设置或清除单门课程的自定义颜色（hex 为 null 或非法时清除） */
    fun setCourseCustomColor(courseName: String, hex: String?) {
        viewModelScope.launch {
            val current = container.settings.first().scheduleStyle()
            container.settings.setScheduleStyle(current.withCourseColor(courseName, hex))
            reloadSettings()
        }
    }

    /** 恢复课程表默认样式（可选保留单门课程的自定义颜色） */
    fun resetScheduleStyle(keepCourseColors: Boolean) {
        viewModelScope.launch {
            val next = if (keepCourseColors) {
                val colors = container.settings.first().scheduleStyle().courseColors
                ScheduleStyleConfig(courseColors = colors)
            } else {
                ScheduleStyleConfig()
            }
            container.settings.setScheduleStyle(next)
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
            com.dhuers.app.widget.WidgetWeather.invalidate(getApplication())
            com.dhuers.app.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    fun clearWeatherPlace() = viewModelScope.launch {
        container.settings.clearWeatherPlace()
        reloadSettings()
        runCatching {
            com.dhuers.app.widget.WidgetWeather.invalidate(getApplication())
            com.dhuers.app.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    /** 整批重排上课提醒；课表导入完成或设置变化后调用。 */
    fun rescheduleClassReminders() = viewModelScope.launch(Dispatchers.IO) {
        val s = container.settings.first()
        // 与日程页/小组件/常驻通知保持同一套取课规则：
        // 手动添加的课程也必须有提醒，不能只取教务课；
        // ★ 还要套停课 / 调课 / 永久隐藏，否则停掉的课仍会排提醒。
        val courses = com.dhuers.app.data.local.EffectiveCourses
            .forWeek(getApplication(), s)
        com.dhuers.app.notify.ClassReminders.reschedule(getApplication(), courses, s)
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
                    com.dhuers.app.notify.ClassNoticeService.start(
                        getApplication<android.app.Application>()
                    )
                }
            }
        }
    }

    /** 统计页：设置课程标签（类型/学分/硬核） */
    fun setCourseMeta(fullName: String, meta: com.dhuers.app.data.model.CourseMeta) = viewModelScope.launch {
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
    fun saveCourseAdjustment(a: com.dhuers.app.data.model.CourseAdjustment) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.adjustments.upsert(a) }
            reloadAdjustments()
        }
    }

    /** 撤销一条规则。 */
    fun removeCourseAdjustment(a: com.dhuers.app.data.model.CourseAdjustment) {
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
                com.dhuers.app.notify.ClassNoticeService.start(app)
            }
        }

        // ③ 小组件：立即刷新，不等下一分钟的 tick
        runCatching {
            com.dhuers.app.widget.WidgetUpdater.requestUpdateAll(getApplication())
        }
    }

    fun saveCustomCourse(c: com.dhuers.app.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.upsertCustomCourse(c)
    }

    fun addCustomCourse(c: com.dhuers.app.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.addCustomCourse(c)
        reloadSettings()
    }

    /** 删除用户手动课程 */
    fun removeCustomCourse(c: com.dhuers.app.data.model.CustomCourse) = viewModelScope.launch {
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
            val block = com.dhuers.app.data.model.BusyBlock(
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
            com.dhuers.app.data.ScoreCache.scopeOf(s.baseUrl, s.account)
        // 冷启动对账：系统侧的应用夜间模式可能被清掉（清数据 / 换机恢复），这里补一次
        runCatching {
            com.dhuers.app.ui.theme.applyApplicationNightMode(
                getApplication<android.app.Application>(),
                com.dhuers.app.ui.theme.ThemeMode.of(s.themeMode),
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
            val checker = com.dhuers.app.data.update.UpdateChecker(
                com.dhuers.app.BuildConfig.VERSION_NAME,
            )
            // 优先使用用户在设置里填写的自定义更新源，默认回退到 DHUers GitHub Releases。
            val sources = listOf(
                primary,
                "https://api.github.com/repos/ztztndnb/DHUers/releases/latest",
            ).filter { it.isNotBlank() }.distinct()

            var best: com.dhuers.app.data.update.UpdateInfo? = null
            var lastErr: Throwable? = null
            for (src in sources) {
                val r = checker.check(src)
                r.onSuccess { info ->
                    val b = best
                    if (b == null ||
                        com.dhuers.app.data.update.UpdateChecker.compare(info.version, b.version) > 0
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
                            else -> "已是最新版本 ${com.dhuers.app.BuildConfig.VERSION_NAME}"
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
