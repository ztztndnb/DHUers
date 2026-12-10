package com.schedule.rachelding

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.schedule.rachelding.data.ScheduleRepository
import com.schedule.rachelding.data.ScoreCache
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.WzzyRepository
import com.schedule.rachelding.data.dhu.DhuRepository
import com.chaquo.python.Python
import com.schedule.rachelding.data.local.ScheduleCache
import com.schedule.rachelding.data.local.BottomBarStore
import com.schedule.rachelding.data.local.IconStyleManager
import com.schedule.rachelding.data.local.CourseChangeStore
import com.schedule.rachelding.data.local.CourseNoteStore
import com.schedule.rachelding.data.local.SettingsStore
import com.schedule.rachelding.data.local.StudyNoteStore
import com.schedule.rachelding.data.local.mergedCourses
import com.schedule.rachelding.data.xuexitong.XuexitongRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Duration

/** 手工依赖容器（规模小，不引入 Hilt） */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val settings = SettingsStore(appContext)
    /** 底栏顺序与显隐配置 */
    val bottomBar = BottomBarStore(appContext)
    /** 桌面图标样式 */
    val iconStyle = IconStyleManager(appContext)
    val cache = ScheduleCache(appContext)
    val changes = CourseChangeStore(appContext)
    /** 调课 / 停课的本地规则（只影响指定那一周） */
    val adjustments = com.schedule.rachelding.data.local.CourseAdjustmentStore(appContext)
    val notes = CourseNoteStore(appContext)
    /** 东华大学本科教务仓库（纯 OkHttp，复用加密 CAS 会话） */
    val dhu = DhuRepository(appContext, settings)
    val repository = ScheduleRepository(appContext, settings, cache, changes, dhu) { Python.getInstance() }
    val xuexitong = XuexitongRepository(appContext)
    /** 教务考试 / 成绩（复用落盘会话，不要求每次输验证码） */
    val urp = UrpRepository(appContext, settings)
    /** 梧州职业学院金智教务（无验证码，纯 Python 签名） */
    val wzzy = WzzyRepository(appContext, settings) { Python.getInstance() }
    /** 成绩 / 考试的本地缓存：页面秒开，只有用户点刷新才联网 */
    val scoreCache = ScoreCache(appContext)
    /** 学习页笔记（考试备忘 / 六级 / 考研） */
    val studyNotes = StudyNoteStore(appContext)
    /** 回家日历的手动覆盖（长按日期改状态） */
    val pickOverrides = com.schedule.rachelding.ui.study.PickOverrideStore(appContext)
    /** 考研择校数据（内置资产，离线） */
    val kaoyan = com.schedule.rachelding.data.kaoyan.KaoyanRepository(appContext)
    /** 考研备考规划（本地持久化） */
    val kaoyanPlan = com.schedule.rachelding.data.kaoyan.KaoyanPlanStore(appContext)
    /** 考研择校推荐（内置示例数据集 + 冲稳保算法） */
    val kaoyanScore = com.schedule.rachelding.data.kaoyan.SchoolScoreRepository(appContext)
    /** 择校画像（本科层次/专业/地区/倾向），持久化避免刷新丢失 */
    val kaoyanProfile = com.schedule.rachelding.data.kaoyan.KaoyanProfileStore(appContext)
    /** U净 共享设备账号（独立 DataStore，与教务/学习通凭据互不干扰） */
    val ujing = com.schedule.rachelding.data.ujing.UJingStore(appContext)
    // 展示本进程内最近的后台同步结果，不改变原任务或持久化结构。
    val backgroundSyncError = MutableStateFlow<String?>(null)
}

class TimetableApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        // 快递模块（码上取）的日志下沉 + 依赖容器
        com.aggapp.app.MsqBootstrap.install(this)
        super.onCreate()
        container = AppContainer(this)
        // 隐藏开关（开发者模式）要先读出来，界面才知道要不要显示「回家」
        com.schedule.rachelding.data.local.DevFlagsState.init(this)
        // 教务会话落盘：必须早于任何 urp_bridge 调用。
        // 不注入的话 urp_bridge 的 _COOKIE_DIR 还是 None，cookie 只活在内存里，
        // 进程一重启就退化成「每次都要重新输验证码」。
        Thread {
            runCatching {
                container.urp.configureStorage()
                // 冷启动补一次小组件刷新：重启手机后 launcher 会先拿保存的
                // RemoteViews 顶上，未必立刻向我们要新的，于是停在旧快照上
                // （表现就是「重启后课名又没了」）。这里主动推一次，谁打开 App 谁修好。
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        com.schedule.rachelding.widget.WidgetUpdater.updateAll(this@TimetableApp)
                    }
                }
                val s0 = kotlinx.coroutines.runBlocking { container.settings.first() }
                container.wzzy.configureStorage(s0.baseUrl)
                // 会话心跳：每 20 分钟碰一次教务，把 session 的有效期往后推。
                // 只在「磁盘里还有 cookie」时才排任务 —— 没登录过就别去打扰教务。
                // KEEP 策略保证重复调用不会重置已有任务的计时。

            }
        }.start()
        // 进程刚起来时把笔记提醒排上：闹钟被系统清掉（强停/重启）后也能恢复
        // 读的是几十条的小 JSON，仍放后台线程，避免拖慢冷启动首帧
        Thread { runCatching { com.schedule.rachelding.notify.NoteReminders.reschedule(this) } }.start()
        // 成绩轮询：开关开着就补排周期任务。
        // WorkManager 自己的排期通常能跨重启存活，但用户强停 App、
        // 清数据、或系统在省电模式下清掉队列后就会丢，这里兜一次底。
        Thread {
            runCatching {
                val s = kotlinx.coroutines.runBlocking { container.settings.first() }
                if (s.urpHeartbeatServiceEnabled) {
                    com.schedule.rachelding.data.ScorePollScheduler.ensure(this)
                    com.schedule.rachelding.data.ScorePollLog(this)
                        .info("冷启动：恢复成绩轮询排期")
                }
            }
        }.start()
        // 梧州课表自动刷新：打开 App 就拉一次，有调课立刻推通知。
        // 内部有 10 分钟间隔限制与并发保护，频繁切前后台不会反复打教务。
        Thread {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    com.schedule.rachelding.data.WzzyAutoRefresh.run(
                        this@TimetableApp, container.settings,
                        container.cache, container.changes,
                    )
                }
            }
        }.start()
        // 上课提醒同理：闹钟在强停/重启后会被系统清空，冷启动时整批重排
        Thread {
            runCatching {
                val s = kotlinx.coroutines.runBlocking { container.settings.first() }
                // ★ 冷启动整批重排也必须套停课 / 调课 / 永久隐藏。
                //   原来用 mergedCourses，于是停掉的课在每次冷启动时又被排上提醒。
                val courses = com.schedule.rachelding.data.local.EffectiveCourses
                    .forWeek(this, s)
                com.schedule.rachelding.notify.ClassReminders.reschedule(this, courses, s)
            }
        }.start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 深浅模式切换：玻璃底图按新配置重绘（进程存活时立即生效）
        com.schedule.rachelding.widget.WidgetUpdater.requestUpdateAll(this)
    }
}


object SyncScheduler {
    /**
     * 不再注册任何周期任务。
     *
     * URP 教务登录需要图形验证码，后台定时登录不可能成功，因此课表只由用户
     * 在登录页手动导入一次。保留该对象是为了不牵动既有调用点。
     */
    fun ensure(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("timetable_periodic_sync")
    }
}
