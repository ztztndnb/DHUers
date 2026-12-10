package com.dhuers.app.notify

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.local.ScheduleCache
import com.dhuers.app.data.local.EffectiveCourses
import com.dhuers.app.data.local.mergedCourses
import com.dhuers.app.data.model.CourseBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 常驻通知服务。
 *
 * 前台服务只是为了让进程在「今天有课」期间不被随手回收，从而保证每 30 秒
 * 能重算一次通知。所有提示都走通知，不写系统闹钟。
 *
 * 设计要点：
 *  - 只在今天或未来 7 天内有课时运行；完全没课时自己 stopSelf，不留常驻
 *  - 前台服务类型用 `specialUse`，Android 14+ 必须在 Manifest 声明类型与原因
 *  - 每次 tick 只在内容真的变化时才 notify，避免通知栏无意义闪烁
 */
class ClassNoticeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var lastSignature: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ClassNotice.ensureChannels(this)
        startAsForeground()

        if (loop?.isActive != true) {
            loop = scope.launch { tickLoop() }
        }
        return START_STICKY
    }

    /**
     * 先挂通知再启动循环 —— Android 要求 5 秒内必须 startForeground，否则直接崩。
     *
     * ★ 但这里不再用「正在读取课表…」占位。
     *
     * 原实现先挂一个 IDLE 占位通知，真实内容要等 tickLoop 里第一次 refreshOnce()
     * 才算出来。两者虽然只隔几十毫秒，但用户退出 App 后服务被重启时
     * （START_STICKY / 开机广播 / 提醒重排都会触发），这条占位通知会真实可见，
     * 表现为「打开一次 App 退出，通知栏就显示正在读取课表，过一会才正常」。
     *
     * 现在改成：在 startForeground 之前**同步算一次真实状态**。
     * ClassNotice.compute() 只读本地缓存（SettingsStore + ScheduleCache），
     * 是一次轻量计算，不会拖慢服务启动，也不需要网络。
     * 只有在确实算不出内容时（比如课表还没导入）才退回占位文案。
     */
    private fun startAsForeground() {
        val real = runCatching { computeNow() }.getOrNull()
        val initial = real ?: ClassNotice.State(
            kind = ClassNotice.Kind.IDLE,
            title = "课程通知",
            body = "正在读取课表…",
            bigText = "正在读取课表…",
            alert = false,
        )
        val notification = ClassNotice.buildNotification(this, initial, ongoing = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                ClassNotice.FOREGROUND_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(ClassNotice.FOREGROUND_ID, notification)
        }
    }

    private suspend fun tickLoop() {
        while (scope.isActive) {
            val ok = runCatching { refreshOnce() }
                .onFailure { Log.w(TAG, "刷新课程通知失败", it) }
                .getOrDefault(true)

            // 没有任何可展示内容时退出，别白占一条常驻通知
            if (!ok) {
                stopSelf()
                return
            }
            delay(TICK_MS)
        }
    }

    /**
     * 同步算一次当前状态，供 startAsForeground 使用。
     *
     * 与 refreshOnce 的区别：这里只「算」，不 notify、不改 lastSignature，
     * 也不做权限检查 —— 目的只是给 startForeground 一个真实内容，
     * 让用户看到的第一个画面就是正确的课程信息。
     *
     * 返回 null 表示当前没有可展示内容（课表未导入 / 开关关闭）。
     */
    private fun computeNow(): ClassNotice.State? {
        val app = applicationContext
        // ★ 必须用 runBlocking：
        //
        // SettingsStoreHolder.load() 是 suspend（它读 DataStore，DataStore 的 first() 是挂起函数），
        // 而 startAsForeground() 不是挂起函数——它必须在 onStartCommand 里同步调用，
        // 否则拿不到内容就无法 startForeground（5 秒内不调就 ANR）。
        //
        // 这里只读几十字节的本地配置，耗时在毫秒级，不会阻塞主线程。
        val settings: AppSettings = kotlinx.coroutines.runBlocking {
            SettingsStoreHolder.load(app)
        } ?: return null
        if (!settings.classReminderEnabled) return null
        // ★ 必须 mergedCourses：手动添加的课不在教务缓存里，
        // 只读 ScheduleCache 的话，手动课永远不会有上课提醒。
        // ★ 必须走 EffectiveCourses：它会在 mergedCourses 之上再套「停课 / 调课」规则。
        //
        //   原来只调 mergedCourses，于是出现了主人截图里的 bug：
        //   课已经在课表里停掉了，常驻通知照样提示「3 分钟后上课」。
        //   停课规则存在 CourseAdjustmentStore 里，UI 侧调 applyAdjustments 处理了，
        //   通知侧一直漏了这一步。
        val courses: List<CourseBlock> = EffectiveCourses.forWeek(app, settings)
        return ClassNotice.compute(
            now = java.time.LocalDateTime.now(),
            courses = courses,
            pts = settings.periodTimes(),
            settings = settings,
        )
    }

    /** @return false 表示彻底没有内容，服务应停止 */
    private suspend fun refreshOnce(): Boolean {
        val app = applicationContext
        val settings: AppSettings = SettingsStoreHolder.load(app) ?: return true
        // 同上：必须套停课 / 调课规则，否则停掉的课仍会推送
        val courses: List<CourseBlock> = EffectiveCourses.forWeek(app, settings)

        // 用户关掉开关 → 撤下通知并退出
        if (!settings.classReminderEnabled) {
            NotificationManagerCompat.from(app).cancel(ClassNotice.NOTIFICATION_ID)
            return false
        }

        val state = ClassNotice.compute(
            now = java.time.LocalDateTime.now(),
            courses = courses,
            pts = settings.periodTimes(),
            settings = settings,
        )

        if (state == null) {
            NotificationManagerCompat.from(app).cancel(ClassNotice.NOTIFICATION_ID)
            return false
        }

        // 通知权限被拒时不要反复尝试，安静退出
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            NotificationManagerCompat.from(app).cancel(ClassNotice.NOTIFICATION_ID)
            return false
        }

        // 内容没变就不重复 notify，避免闪烁与耗电
        val signature = listOf(
            state.kind, state.title, state.body, state.alert,
            state.progress?.let { (it * 100).toInt() }, state.remainingMinutes,
        ).joinToString("|")
        if (signature != lastSignature) {
            lastSignature = signature
            val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(
                ClassNotice.NOTIFICATION_ID,
                ClassNotice.buildNotification(app, state, ongoing = true),
            )
            Log.d(TAG, "notify kind=${state.kind} title=${state.title}")
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        NotificationManagerCompat.from(this).cancel(ClassNotice.NOTIFICATION_ID)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ClassNoticeService"
        private const val TICK_MS = 30_000L

        const val ACTION_START = "com.dhuers.app.START_CLASS_NOTICE"
        const val ACTION_STOP = "com.dhuers.app.STOP_CLASS_NOTICE"

        fun start(context: Context) {
            val i = Intent(context, ClassNoticeService::class.java).apply {
                action = ACTION_START
            }
            runCatching { ContextCompat.startForegroundService(context, i) }
        }

        fun stop(context: Context) {
            val i = Intent(context, ClassNoticeService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(i) }
        }
    }
}

/**
 * 读取设置的极薄封装。
 *
 * 放在这里而不是直接依赖 AppContainer，是为了让 Service 能在
 * 应用进程被重建时独立取到设置，不必感知 ViewModel 层。
 */
internal object SettingsStoreHolder {
    suspend fun load(context: Context): AppSettings? = runCatching {
        com.dhuers.app.data.local.SettingsStore(context.applicationContext)
            .first()
    }.getOrNull()
}
