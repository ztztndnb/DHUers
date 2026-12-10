package com.schedule.rachelding

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.schedule.rachelding.ui.MainScaffold
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.common.EmilRoute
import com.schedule.rachelding.ui.login.DhuCasLoginSheet
import com.schedule.rachelding.ui.login.FetchProgressScreen
import com.schedule.rachelding.ui.login.LoginScreen
import com.schedule.rachelding.ui.theme.SageBg
import com.schedule.rachelding.ui.theme.TimetableTheme
import com.schedule.rachelding.ui.welcome.WelcomeScreen
import com.schedule.rachelding.widget.WidgetClicks
import com.schedule.rachelding.widget.WidgetUpdater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // ── 窗口背景对齐 App 内主题偏好 ─────────────────────────────
        // 为什么需要这一步：
        //   Manifest 主题的 values/ 与 values-night/ 跟随的是**系统**深色开关，
        //   而 App 内的「外观」是用户自己选的（可能系统深色、App 选浅色）。
        //   两者不一致时，启动那一瞬会按系统走 —— 于是 App 是浅色，启动画面却是黑的。
        //
        //   在 super.onCreate 之前读偏好并设置窗口背景，就能让启动窗口与
        //   首帧之后的界面一致。
        //
        // 注意：ThemePreference.mode 是同步的静态状态，由 TimetableTheme 在
        // 上一帧写入；冷启动时它可能是默认值 System，所以这里同时参考
        // AppSettings 的持久化值（settings 在 Application 里已就绪）。
        val dark = resolveDarkForWindow()
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                if (dark) 0xFF0B0B0B.toInt() else 0xFFEDEDF1.toInt()
            )
        )

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleWidgetIntent(intent)
        // 取件码通知被点开：让主界面直接落到快递页
        if (intent?.getBooleanExtra("open_express", false) == true) {
            com.aggapp.app.notify.ExpressOpenRequest.pending = true
        }
        // 自动备份：一天最多一次（只留最近 8 份）；失败静默，绝不挡主流程
        lifecycleScope.launch {
            runCatching {
                com.schedule.rachelding.data.backup.BackupManager(this@MainActivity).autoBackupIfNeeded()
            }
        }
        setContent {
            TimetableTheme {
                AppRoot(viewModel)
            }
        }
    }

    /**
     * 判断启动窗口该用深色还是浅色底。
     *
     * ★ 必须同步读持久化设置，不能用 ThemePreference.mode：
     *   后者只由 MainViewModel 在启动后写入，冷启动那一刻还是默认值 System，
     *   于是「App 内选浅色、系统是深色」时会错误地走深色分支 ——
     *   表现就是 App 是浅色，启动画面却是黑的。
     *
     * 读 DataStore 的 preferences 文件（同步 IO，几十字节，可接受）。
     * 读失败一律回退到系统设置。
     */
    private fun resolveDarkForWindow(): Boolean {
        val appMode = runCatching { readThemeModeFromDisk() }.getOrNull()
        return when (appMode) {
            "light" -> false
            "dark" -> true
            else -> (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * 同步读取 DataStore 里的 theme_mode。
     *
     * DataStore 的 preferences 是 protobuf 格式，这里不做完整解析，
     * 只在字节里找 "theme_mode" 后面紧跟的取值 —— 对我们足够，
     * 且不需要引入额外的同步 API 或阻塞协程。
     */
    private fun readThemeModeFromDisk(): String? {
        val f = java.io.File(filesDir, "datastore/timetable_settings.preferences_pb")
        if (!f.exists()) return null
        val bytes = f.readBytes()
        val key = "theme_mode".toByteArray()
        val idx = indexOfBytes(bytes, key) ?: return null
        // key 之后是长度前缀 + 值，直接在后面 32 字节里匹配已知枚举
        val tail = String(bytes, idx, minOf(64, bytes.size - idx), Charsets.ISO_8859_1)
        return when {
            tail.contains("dark") -> "dark"
            tail.contains("light") -> "light"
            tail.contains("system") -> "system"
            else -> null
        }
    }

    private fun indexOfBytes(hay: ByteArray, needle: ByteArray): Int? {
        if (needle.isEmpty() || hay.size < needle.size) return null
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) {
                if (hay[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 打开 App 即回写桌面 Widget（数据可能因同步/设置变化而过期）
        WidgetUpdater.requestUpdateAll(this)
    }

    /** 桌面 Widget / 学习通通知深链 */
    private fun handleWidgetIntent(intent: Intent?) {
        when (intent?.action) {
            WidgetClicks.ACTION_OPEN_COURSE -> {
                val key = intent.getStringExtra(WidgetClicks.EXTRA_COURSE_KEY)
                if (!key.isNullOrBlank()) viewModel.openCourseFromWidget(key)
            }
            com.schedule.rachelding.data.xuexitong.XuexitongNotifier.ACTION_OPEN_NOTICES ->
                viewModel.requestOpenNotices()
            com.schedule.rachelding.notify.NoteReminders.ACTION_OPEN_NOTES ->
                intent.getStringExtra(com.schedule.rachelding.notify.NoteReminders.EXTRA_COURSE)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { viewModel.openNotesForCourse(it) }
        }
    }
}

@Composable
private fun AppRoot(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appContainer = remember(context) {
        (context.applicationContext as TimetableApp).container
    }
    Box(Modifier.fillMaxSize()) {
        when {
            !state.bootstrapped -> Box(
                Modifier.fillMaxSize().background(SageBg),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = com.schedule.rachelding.ui.theme.BrandGreen) }

            !state.settings.welcomeCompleted -> WelcomeScreen(viewModel)

            // ★ 顺序很重要：进度页要排在登录页判定**之前**。
            //
            // doLogin 一开始就把 firstFetchActive 设为 true 来显示这个页面，
            // 但那时 loggedIn 还是 false（要等同步成功才置 true）。
            // 如果把 !loggedIn 放在前面，进度页永远轮不到显示，
            // 主人喜欢的那段「连接教务系统 → 解析课程数据」的加载过程就没了。
            //
            // 只有在「没有在同步、也不在失败待重试」时才回登录页。
            state.firstFetchActive || state.firstFetchFailed -> FetchProgressScreen(
                logs = state.fetchLogs,
                failed = state.firstFetchFailed,
                onRetry = viewModel::retryFirstFetch,
                // 登录成功但课表没取到 → 可以带缓存进入；
                // 登录本身失败（loggedIn=false）→ 只能回登录页改密码
                onSkip = if (state.loggedIn) viewModel::skipFirstFetch
                         else viewModel::backToLoginFromProgress,
                skipLabel = if (state.loggedIn) "跳过进入" else "返回登录",
            )

            !state.loggedIn && !state.guestMode -> LoginScreen(viewModel)

            else -> MainScaffold(viewModel)
        }

        // 全局东华 CAS 登录覆盖层：统一覆盖欢迎引导、登录页与主界面，避免各入口重复挂载
        if (state.dhuLoginRequired) {
            EmilRoute("dhu_cas_login_global") {
                DhuCasLoginSheet(
                    dhu = appContainer.dhu,
                    onSuccess = viewModel::completeDhuLogin,
                    onDismiss = viewModel::cancelDhuLogin,
                )
            }
        }
    }
}
