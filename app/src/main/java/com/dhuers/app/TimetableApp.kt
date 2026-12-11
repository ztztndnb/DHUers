package com.dhuers.app

import android.app.Application
import android.content.Context
import androidx.work.WorkManager
import com.dhuers.app.data.ScheduleRepository
import com.dhuers.app.data.ScoreCache
import com.dhuers.app.data.dhu.DhuRepository
import com.dhuers.app.data.local.BottomBarStore
import com.dhuers.app.data.local.CourseChangeStore
import com.dhuers.app.data.local.CourseNoteStore
import com.dhuers.app.data.local.IconStyleManager
import com.dhuers.app.data.local.ScheduleCache
import com.dhuers.app.data.local.SettingsStore
import com.dhuers.app.data.local.StudyNoteStore
import com.dhuers.app.data.xuexitong.XuexitongRepository
import kotlinx.coroutines.flow.MutableStateFlow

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
    val adjustments = com.dhuers.app.data.local.CourseAdjustmentStore(appContext)
    val notes = CourseNoteStore(appContext)
    /** 东华大学本科教务仓库（纯 OkHttp，复用加密 CAS 会话） */
    val dhu = DhuRepository(appContext, settings)
    val repository = ScheduleRepository(appContext, settings, cache, changes, dhu)
    val xuexitong = XuexitongRepository(appContext)
    /** 成绩 / 考试的本地缓存：页面秒开，只有用户点刷新才联网 */
    val scoreCache = ScoreCache(appContext)
    /** 学习页笔记（考试备忘 / 六级 / 考研） */
    val studyNotes = StudyNoteStore(appContext)
    /** 回家日历的手动覆盖（长按日期改状态） */
    val pickOverrides = com.dhuers.app.ui.study.PickOverrideStore(appContext)
    /** 考研择校数据（内置资产，离线） */
    val kaoyan = com.dhuers.app.data.kaoyan.KaoyanRepository(appContext)
    /** 考研备考规划（本地持久化） */
    val kaoyanPlan = com.dhuers.app.data.kaoyan.KaoyanPlanStore(appContext)
    /** 考研择校推荐（内置示例数据集 + 冲稳保算法） */
    val kaoyanScore = com.dhuers.app.data.kaoyan.SchoolScoreRepository(appContext)
    /** 择校画像（本科层次/专业/地区/倾向），持久化避免刷新丢失 */
    val kaoyanProfile = com.dhuers.app.data.kaoyan.KaoyanProfileStore(appContext)
    /** U净 共享设备账号（独立 DataStore，与教务/学习通凭据互不干扰） */
    val ujing = com.dhuers.app.data.ujing.UJingStore(appContext)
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
        com.dhuers.app.data.local.DevFlagsState.init(this)
        // 冷启动补一次小组件刷新：重启手机后 launcher 会先拿保存的 RemoteViews 顶上，
        // 这里主动推一次确保桌面显示最新课表。
        Thread {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    com.dhuers.app.widget.WidgetUpdater.updateAll(this@TimetableApp)
                }
            }
        }.start()
        // 进程刚起来时把笔记提醒排上：闹钟被系统清掉（强停/重启）后也能恢复
        Thread { runCatching { com.dhuers.app.notify.NoteReminders.reschedule(this) } }.start()
        // 上课提醒同理：闹钟在强停/重启后会被系统清空，冷启动时整批重排
        Thread {
            runCatching {
                val s = kotlinx.coroutines.runBlocking { container.settings.first() }
                val courses = com.dhuers.app.data.local.EffectiveCourses.forWeek(this, s)
                com.dhuers.app.notify.ClassReminders.reschedule(this, courses, s)
            }
        }.start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 深浅模式切换：玻璃底图按新配置重绘（进程存活时立即生效）
        com.dhuers.app.widget.WidgetUpdater.requestUpdateAll(this)
    }
}

object SyncScheduler {
    /** 清理历史上注册过的周期课表同步任务，保留该对象以兼容既有调用点。 */
    fun ensure(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("timetable_periodic_sync")
    }
}
