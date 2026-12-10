package com.schedule.rachelding.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.schedule.rachelding.data.model.BusyBlock
import com.schedule.rachelding.data.TermSpec
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.data.model.CourseMeta
import com.schedule.rachelding.data.model.PeriodTime
import com.schedule.rachelding.data.model.defaultPeriodTimes
import com.schedule.rachelding.data.model.dhuDefaultPeriodTimes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.net.URI
import java.time.LocalDate

/** 东华大学本科教务系统入口（CAS 统一身份认证与 /dhu 业务接口）。 */
const val DHU_BASE_URL = "https://jwgl.dhu.edu.cn/dhu"

/** URP 教务系统默认入口（登录页 /login，验证码 /img/captcha.jpg）。 */
const val URP_BASE_URL = "https://jwxs.tiangong.edu.cn"
const val DEFAULT_BASE_URL = DHU_BASE_URL

/** 梧州职业学院金智教务入口（无验证码，纯 Python 签名）。 */
const val WZZY_BASE_URL = "http://222.217.195.24:805/wzzyjw"

/** 判断教务地址是否属于东华大学教务系统，严格校对 URI 主机名以避免伪造域名或查询串误判。 */
fun isDhuBaseUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val host = try {
        URI(trimmed).host?.lowercase()
    } catch (_: Exception) {
        null
    } ?: return false
    return host == "dhu.edu.cn" || host.endsWith(".dhu.edu.cn")
}

/** 判断教务地址是否属于梧州职业学院（金智/青果）教务系统。 */
fun isWzzyBaseUrl(url: String): Boolean {
    val trimmed = url.trim()
    return trimmed.contains("wzzy", ignoreCase = true) || trimmed.contains("222.217.195.24")
}

/** 面向欢迎页与设置页的教务来源展示名称。 */
fun schoolSourceLabel(baseUrl: String): String = when {
    isDhuBaseUrl(baseUrl) -> "东华大学本科教务"
    isWzzyBaseUrl(baseUrl) -> "梧州职业学院教务（金智）"
    else -> "URP 教务系统"
}

/**
 * 登录页可选的学校预设。
 *
 * 每个学校对应一套完全不同的教务协议，所以这里把「地址 + 后端类型」绑在一起，
 * 用户选学校就等于选定后端，不需要自己理解 URL 与协议的关系。
 *
 * backend 由 Python 侧 detect_backend() 依据地址特征判定，
 * 这里的字段只用于 UI 展示与默认值填充。
 */
data class SchoolPreset(
    val name: String,
    val baseUrl: String,
    val note: String,
    /** 列表与字段里显示的短标记，例如 URP / 金智 */
    val short: String = "",
    /** 学习页校名下方那行英文 */
    val english: String = "",
)

val SCHOOL_PRESETS = listOf(
    SchoolPreset(
        name = "东华大学",
        baseUrl = DHU_BASE_URL,
        note = "统一身份认证登录，支持课表、成绩与考场查询",
        short = "DHU",
        english = "DONGHUA UNIVERSITY",
    ),
    SchoolPreset(
        name = "天津工业大学",
        baseUrl = URP_BASE_URL,
        note = "URP 教务 · 登录需图形验证码",
        short = "URP",
        english = "TIANGONG UNIVERSITY",
    ),
    SchoolPreset(
        name = "梧州职业学院",
        baseUrl = WZZY_BASE_URL,
        note = "金智教务 · 免验证码 · 支持调课提醒",
        short = "金智",
        english = "WUZHOU VOCATIONAL COLLEGE",
    ),
)

/**
 * 默认更新源：Gitee 仓库里的 update.json（每个 Release 更新一次）。
 *
 * 为什么不用 GitHub：国内直连 api.github.com 时好时坏，
 * 而 Gitee 的 raw 是稳定可达的；APK 也挂在 Gitee 发行版里。
 */
const val DEFAULT_UPDATE_MANIFEST =
    "https://gitee.com/A3238267611/SchedR/raw/main/update.json"

data class AppSettings(
    val account: String = "",
    val passwordEnc: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,

    /**
     * 学习页自己的教务地址。
     *
     * ★ 为什么和 [baseUrl] 分开
     *
     *   [baseUrl] 决定「课表从哪来」，改了它课表就会跟着换学校。
     *   而查成绩/考试经常是临时去另一所学校看一眼（比如帮人查梧州的），
     *   不该把课表也一起改掉 —— 那会同时换掉课表缓存、作息时间、调课通知。
     *
     *   空串表示「跟课表同一所」，老用户升级后行为完全不变。
     */
    val studyBaseUrl: String = "",
    val rememberPassword: Boolean = true,
    val predictiveBack: Boolean = false,
    /** 外观：system / light / dark */
    val themeMode: String = "system",
    val styleMode: String = "lively",
    /**
     * 小组件外观：深浅。system / light / dark
     *
     * 独立于 App 的 themeMode：RemoteViews 只认系统夜间模式，
     * App 内强制深色对小组件无效，所以必须单独存一份。
     */
    val widgetDarkMode: String = "system",
    val welcomeInitialized: Boolean = false,
    val welcomeCompleted: Boolean = false,
    val welcomeStep: Int = 0,
    /** 0 表示自动推算学期起始日 */
    val termStartEpochDay: Long = 0L,
    val termStartXnm: Int = 0,
    val termStartTerm: Int = 0,
    val lastXnm: Int = 0,
    val lastTerm: Int = 0,
    val lastSyncAt: Long = 0L,
    val periodTimesJson: String = "",
    /** 节次是否跟随教务自动补齐（只补不删） */
    val periodsFollowSync: Boolean = true,
    /** 学期总周数（默认 16 周） */
    val termWeeks: Int = 16,
    /** 课表是否显示周六周日（默认开） */
    val showWeekend: Boolean = true,
    /** 课表上标注国家法定节假日（默认开） */
    val holidayMark: Boolean = true,
    /** 课表上标注调休补班日（默认开，可单独关） */
    val holidayRestMark: Boolean = true,
    /** 被单独取消标注的日期（yyyy-MM-dd） */
    val holidayHidden: List<String> = emptyList(),
    /**
     * 自动设置上课闹钟。
     *
     * 开启后每天按当天课程安排设一个闹钟：
     *   第一大节（第 1、2 小节）有课              → 用 [alarmFirstTime]（默认 07:45）
     *   第一大节没课但第二大节（第 3、4 小节）有课 → 用 [alarmSecondTime]（默认 09:40）
     *   都没课       → 不设
     */
    /**
     * 是否用前台服务保持教务会话。
     *
     * 默认关闭：会在状态栏留一条常驻通知，属于"要就开"的功能。
     * 关闭时仍有 WorkManager 心跳兜底，只是时效性差（深休眠会被推迟）。
     * 开启后每 15 分钟刷新一次，基本不会因超时掉登录。
     */
    val urpHeartbeatServiceEnabled: Boolean = false,
    /**
     * 梧州「后台保持登录」。
     *
     * 与 URP 那套同名但不同实现：梧州只做 60 分钟一次的会话探活，
     * 不轮询成绩、不自动重登（金智按失败次数锁号，后台替用户重登太危险）。
     */
    val wzzyKeepAliveEnabled: Boolean = false,
    /** 梧州轮询时段：到点自动开、过了自动关 */
    val wzzyPollStart: String = "07:00",
    val wzzyPollEnd: String = "23:00",
    /**
     * 轮询时段开始，HH:mm。
     *
     * ── 为什么没有「启用时段」的开关 ──────────────────────────────
     * 时段本身就是唯一的判断条件：
     *   · 在时段内 → 轮询
     *   · 在时段外 → 不轮询
     * 再套一层开关只会让用户困惑「我到底关的是哪个」。
     *
     * 想全天轮询就把起止设成一样（如 00:00–00:00），
     * 或者直接把起止都设成 00:00–24:00。
     *
     * 真正控制「开不开轮询」的是成绩页那个总开关
     * （[urpHeartbeatServiceEnabled]），时段只决定「此刻跑不跑」。
     */
    val pollWindowStart: String = "06:00",
    /** 轮询时段结束，HH:mm。24:00 表示到当天结束 */
    val pollWindowEnd: String = "24:00",
    val autoAlarmEnabled: Boolean = false,
    /** 第一大节（第 1、2 小节）有课时的闹钟时间，HH:mm */
    val alarmFirstTime: String = "07:45",
    /** 只有第二大节（第 3、4 小节）有课时的闹钟时间，HH:mm */
    val alarmSecondTime: String = "09:40",
    /** 当前已设置的闹钟描述，用于设置页回显（空串表示当前没设） */
    val alarmTodayNote: String = "",
    /**
     * 精确闹钟权限状态：true=已授权，false=被系统限制。
     *
     * Android 12+ 的 SCHEDULE_EXACT_ALARM 只能去系统设置手动开，
     * 没开时 setAlarmClock 会静默失败，所以要在设置页给引导按钮。
     */
    val alarmExactPermissionOk: Boolean = true,
    /** 用户自定义昵称（空则回落教务姓名） */
    val nickname: String = "",
    /** 天气查询坐标；0 表示不用手动位置，天气跟随设备定位 */
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    val weatherCity: String = "",
    /** 上课提醒总开关 */
    val classReminderEnabled: Boolean = true,
    /** 课前提醒（提前 N 分钟） */
    val classReminderBefore: Boolean = true,
    /** 上课时刻提醒 */
    val classReminderOnStart: Boolean = true,
    /** 下课提醒 */
    val classReminderOnEnd: Boolean = false,
    /** 课前提前分钟数 */
    val classReminderAdvanceMinutes: Int = 10,
    /** 本地隐藏的课程（stableKey 集合，仅影响显示，不影响同步数据） */
    val hiddenCourses: Set<String> = emptySet(),
    /** 桌面 Widget 课程显示简称（课名→简称） */
    val nameOverrides: Map<String, String> = emptyMap(),
    /** 每门课的本地标签：类型 / 学分 / 硬核标记（统计页画像用） */
    val courseMeta: Map<String, CourseMeta> = emptyMap(),
    /** 总学费（元），用于学费回本统计 */
    val tuitionFee: Int = 6000,
    /** 用户手动添加的课程（本地，与教务课表合并显示） */
    val customCourses: List<com.schedule.rachelding.data.model.CustomCourse> = emptyList(),
    /** 统计页「空闲时间块分析」：用户手动添加的每周重复事务占用 */
    val busyBlocks: List<BusyBlock> = emptyList(),
    /** 用户点了「不再提示这个版本」的版本号，同一个版本不再弹更新 */
    val skippedUpdateVersion: String = "",
    /** 上次检查更新的时间（毫秒），用于自动检查的频控 */
    val lastUpdateCheckAt: Long = 0L,
    /** 更新清单地址（空 = 未配置）。支持自定义 JSON 或 GitHub Releases API */
    val updateManifestUrl: String = DEFAULT_UPDATE_MANIFEST,
) {
    fun hasTermStartFor(term: TermSpec): Boolean {
        if (termStartEpochDay <= 0) return false
        val ownerXnm = termStartXnm.takeIf { it > 0 } ?: lastXnm
        val ownerTerm = termStartTerm.takeIf { it > 0 } ?: lastTerm
        return ownerXnm == term.xnm && ownerTerm == term.term
    }

    fun termStartFor(term: TermSpec): LocalDate =
        if (hasTermStartFor(term)) runCatching { LocalDate.ofEpochDay(termStartEpochDay) }
            .getOrElse { TermCalculator.defaultTermStart(term.xnm, term.term) }
        else TermCalculator.defaultTermStart(term.xnm, term.term)

    // ── 轮询时段自动开关 ────────────────────────────────────────────────

    /**
     * 把 "HH:mm" 解析成当天的分钟数，"24:00" 视为 1440。
     *
     * 为什么不用 LocalTime：LocalTime 最大 23:59，"24:00" 表示
     * 「到当天结束」，用分钟数表达最直观，比较也简单。
     */
    private fun parseMinuteOfDay(text: String, fallback: Int): Int {
        val t = text.trim()
        if (t == "24:00" || t == "24:0" || t == "24") return 24 * 60
        val parts = t.split(":")
        if (parts.size != 2) return fallback
        val h = parts[0].toIntOrNull() ?: return fallback
        val m = parts[1].toIntOrNull() ?: return fallback
        if (h !in 0..23 || m !in 0..59) return fallback
        return h * 60 + m
    }

    val pollStartMinute: Int get() = parseMinuteOfDay(pollWindowStart, 6 * 60)
    val pollEndMinute: Int get() = parseMinuteOfDay(pollWindowEnd, 24 * 60)

    /**
     * 现在是否应该轮询。
     *
     * 规则：
     *   · 用户手动关了开关 → 一律不轮询（时段设置不能覆盖手动关闭）
     *   · 时段开关关闭 → 只看手动开关
     *   · 时段开关开启 → 当前时刻落在 [start, end) 内才轮询
     *
     * 跨午夜也支持：start > end 时（比如 22:00–06:00）区间取反。
     * 默认 06:00–24:00 属于普通区间，end 正好是 1440 也能正确处理。
     */
    fun shouldPollAt(nowMinuteOfDay: Int): Boolean {
        // 总开关关着就一律不跑，时段设置不能覆盖手动关闭
        if (!urpHeartbeatServiceEnabled) return false

        val s = pollStartMinute
        val e = pollEndMinute
        if (s == e) return true          // 起止相同视为全天
        return if (s < e) {
            nowMinuteOfDay >= s && nowMinuteOfDay < e
        } else {
            // 跨午夜：如 22:00–06:00
            nowMinuteOfDay >= s || nowMinuteOfDay < e
        }
    }

    /** 便捷重载：用当前本地时间判断。 */
    fun shouldPollNow(): Boolean = shouldPollAt(java.time.LocalTime.now().let { it.hour * 60 + it.minute })

    /** 时段的可读描述，供界面展示。 */
    fun pollWindowText(): String = "$pollWindowStart – $pollWindowEnd"

    fun periodTimes(): List<PeriodTime> {
        val dhu = isDhuBaseUrl(baseUrl)
        val fallback = if (dhu) dhuDefaultPeriodTimes() else defaultPeriodTimes()
        val raw = if (periodTimesJson.isBlank()) fallback
        else runCatching {
            json.decodeFromString(ListSerializer(PeriodTime.serializer()), periodTimesJson)
        }.getOrDefault(fallback)
        // ★ 东华大学最多 13 节（含晚间 10-13 节），其余学校维持 10 节上限。
        //
        // 只改默认列表不够：手机里已经存了超限节次的时间表时，
        // 默认值只在「从未设置过」时生效。这里在读取时按学校上限统一裁掉超出的节次，
        // 旧数据也能立即生效，不需要用户去设置里手动删。
        // 只截断不重排，不影响用户自定义的时间。
        val maxPeriod = if (dhu) 13 else 10
        return raw.filter { it.period <= maxPeriod }.sortedBy { it.period }
    }
}

private val json = Json { ignoreUnknownKeys = true }

private val HIDDEN_SERIALIZER = ListSerializer(String.serializer())
private val strMapSerializer = MapSerializer(String.serializer(), String.serializer())
private val metaMapSerializer = MapSerializer(String.serializer(), CourseMeta.serializer())

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "timetable_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val account = stringPreferencesKey("account")
        val passwordEnc = stringPreferencesKey("password_enc")
        val baseUrl = stringPreferencesKey("base_url")
        val studyBaseUrl = stringPreferencesKey("study_base_url")
        val rememberPassword = booleanPreferencesKey("remember_password")
        val predictiveBack = booleanPreferencesKey("predictive_back")
    val themeMode = stringPreferencesKey("theme_mode")
        val styleMode = stringPreferencesKey("style_mode")
        val widgetDarkMode = stringPreferencesKey("widget_dark_mode")
        val welcomeInitialized = booleanPreferencesKey("welcome_initialized")
        val welcomeCompleted = booleanPreferencesKey("welcome_completed")
        val welcomeStep = intPreferencesKey("welcome_step")
        val termStart = longPreferencesKey("term_start_epoch_day")
        val termStartXnm = intPreferencesKey("term_start_xnm")
        val termStartTerm = intPreferencesKey("term_start_term")
        val lastXnm = intPreferencesKey("last_xnm")
        val lastTerm = intPreferencesKey("last_term")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val periodTimes = stringPreferencesKey("period_times_json")
        val periodsFollowSync = booleanPreferencesKey("periods_follow_sync")
        val termWeeks = intPreferencesKey("term_weeks")
        val showWeekend = booleanPreferencesKey("show_weekend")
        val holidayMark = booleanPreferencesKey("holiday_mark")
        val holidayRestMark = booleanPreferencesKey("holiday_rest_mark")
        val holidayHidden = stringPreferencesKey("holiday_hidden")
        // 自动上课闹钟
        val autoAlarmEnabled = booleanPreferencesKey("auto_alarm_enabled")
        val urpHeartbeatServiceEnabled = booleanPreferencesKey("urp_heartbeat_service")
        val wzzyKeepAliveEnabled = booleanPreferencesKey("wzzy_keep_alive")
        val wzzyPollStart = stringPreferencesKey("wzzy_poll_start")
        val wzzyPollEnd = stringPreferencesKey("wzzy_poll_end")
        // 轮询时段：到点自动开、过了自动关
        val pollWindowStart = stringPreferencesKey("poll_window_start")
        val pollWindowEnd = stringPreferencesKey("poll_window_end")
        val alarmFirstTime = stringPreferencesKey("alarm_first_time")
        val alarmSecondTime = stringPreferencesKey("alarm_second_time")
        val alarmTodayNote = stringPreferencesKey("alarm_today_note")
        val alarmExactOk = booleanPreferencesKey("alarm_exact_ok")
        val nickname = stringPreferencesKey("nickname")
        // DataStore 没有 doublePreferencesKey，坐标按字符串存，读取时解析
        val weatherLat = stringPreferencesKey("weather_lat")
        val weatherLon = stringPreferencesKey("weather_lon")
        val weatherCity = stringPreferencesKey("weather_city")
        val classReminderEnabled = booleanPreferencesKey("class_reminder_enabled")
        val classReminderBefore = booleanPreferencesKey("class_reminder_before")
        val classReminderOnStart = booleanPreferencesKey("class_reminder_on_start")
        val classReminderOnEnd = booleanPreferencesKey("class_reminder_on_end")
        val classReminderAdvance = intPreferencesKey("class_reminder_advance")
        val hiddenCourses = stringPreferencesKey("hidden_courses_json")
        val nameOverrides = stringPreferencesKey("name_overrides_json")
        val courseMeta = stringPreferencesKey("course_meta_json")
        val tuitionFee = intPreferencesKey("tuition_fee")
        val customCourses = stringPreferencesKey("custom_courses_json")
        val busyBlocks = stringPreferencesKey("busy_blocks_json")
        val skippedUpdateVersion = stringPreferencesKey("skipped_update_version")
        val lastUpdateCheckAt = longPreferencesKey("last_update_check_at")
        val updateManifestUrl = stringPreferencesKey("update_manifest_url")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            account = p[Keys.account].orEmpty(),
            passwordEnc = p[Keys.passwordEnc].orEmpty(),
            baseUrl = p[Keys.baseUrl]?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL,
            studyBaseUrl = p[Keys.studyBaseUrl].orEmpty(),
            rememberPassword = p[Keys.rememberPassword] ?: true,
            predictiveBack = p[Keys.predictiveBack] ?: false,
            themeMode = p[Keys.themeMode] ?: "system",
        styleMode = p[Keys.styleMode] ?: "lively",
            widgetDarkMode = p[Keys.widgetDarkMode] ?: "system",
            welcomeInitialized = p[Keys.welcomeInitialized] ?: false,
            welcomeCompleted = p[Keys.welcomeCompleted] ?: false,
            welcomeStep = (p[Keys.welcomeStep] ?: 0).coerceIn(0, WelcomeProgress.LAST_STEP),
            termStartEpochDay = p[Keys.termStart] ?: 0L,
            termStartXnm = p[Keys.termStartXnm] ?: 0,
            termStartTerm = p[Keys.termStartTerm] ?: 0,
            lastXnm = p[Keys.lastXnm] ?: 0,
            lastTerm = p[Keys.lastTerm] ?: 0,
            lastSyncAt = p[Keys.lastSyncAt] ?: 0L,
            periodTimesJson = p[Keys.periodTimes].orEmpty(),
            periodsFollowSync = p[Keys.periodsFollowSync] ?: true,
            termWeeks = (p[Keys.termWeeks] ?: 16).coerceIn(4, 30),
            showWeekend = p[Keys.showWeekend] ?: true,
            holidayMark = p[Keys.holidayMark] ?: true,
            holidayRestMark = p[Keys.holidayRestMark] ?: true,
            holidayHidden = (p[Keys.holidayHidden] ?: "")
                .split(",").map { it.trim() }.filter { it.isNotBlank() },
            urpHeartbeatServiceEnabled = p[Keys.urpHeartbeatServiceEnabled] ?: false,
            wzzyKeepAliveEnabled = p[Keys.wzzyKeepAliveEnabled] ?: false,
            wzzyPollStart = p[Keys.wzzyPollStart] ?: "07:00",
            wzzyPollEnd = p[Keys.wzzyPollEnd] ?: "23:00",
            pollWindowStart = p[Keys.pollWindowStart] ?: "06:00",
            pollWindowEnd = p[Keys.pollWindowEnd] ?: "24:00",
            autoAlarmEnabled = p[Keys.autoAlarmEnabled] ?: false,
            alarmFirstTime = p[Keys.alarmFirstTime] ?: "07:45",
            alarmSecondTime = p[Keys.alarmSecondTime] ?: "09:40",
            alarmTodayNote = p[Keys.alarmTodayNote].orEmpty(),
            alarmExactPermissionOk = p[Keys.alarmExactOk] ?: true,
            nickname = p[Keys.nickname].orEmpty(),
            weatherLat = p[Keys.weatherLat]?.toDoubleOrNull() ?: 0.0,
            weatherLon = p[Keys.weatherLon]?.toDoubleOrNull() ?: 0.0,
            weatherCity = p[Keys.weatherCity].orEmpty(),
            classReminderEnabled = p[Keys.classReminderEnabled] ?: true,
            classReminderBefore = p[Keys.classReminderBefore] ?: true,
            classReminderOnStart = p[Keys.classReminderOnStart] ?: true,
            classReminderOnEnd = p[Keys.classReminderOnEnd] ?: false,
            classReminderAdvanceMinutes = p[Keys.classReminderAdvance] ?: 10,
            hiddenCourses = p[Keys.hiddenCourses]
                ?.let { raw -> runCatching { json.decodeFromString(HIDDEN_SERIALIZER, raw) }.getOrNull() }
                ?.toSet()
                ?: emptySet(),
            courseMeta = p[Keys.courseMeta]
                ?.let { raw ->
                    runCatching {
                        Json.decodeFromString(metaMapSerializer, raw)
                    }.getOrNull()
                }
                ?: emptyMap(),
            tuitionFee = p[Keys.tuitionFee] ?: 6000,
            customCourses = p[Keys.customCourses]
                ?.let { raw ->
                    runCatching {
                        Json.decodeFromString(ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer()), raw)
                    }.getOrNull()
                }
                ?: emptyList(),
            nameOverrides = p[Keys.nameOverrides]
                ?.let { raw ->
                    runCatching {
                        Json.decodeFromString(strMapSerializer, raw)
                    }.getOrNull()
                }
                ?: emptyMap(),
            busyBlocks = p[Keys.busyBlocks]
                ?.let { raw ->
                    runCatching {
                        json.decodeFromString(ListSerializer(BusyBlock.serializer()), raw)
                    }.getOrNull()
                }
                ?: emptyList(),
            skippedUpdateVersion = p[Keys.skippedUpdateVersion].orEmpty(),
            lastUpdateCheckAt = p[Keys.lastUpdateCheckAt] ?: 0L,
            updateManifestUrl = p[Keys.updateManifestUrl] ?: DEFAULT_UPDATE_MANIFEST,
        )
    }

    suspend fun first(): AppSettings = flow.first()

    suspend fun initializeWelcome(hasExistingProfile: Boolean) = context.dataStore.edit { p ->
        if (p[Keys.welcomeInitialized] != true) {
            val progress = WelcomeProgress.resolve(false, false, 0, hasExistingProfile)
            p[Keys.welcomeInitialized] = true
            p[Keys.welcomeCompleted] = progress.completed
            p[Keys.welcomeStep] = progress.step
        }
    }

    suspend fun setWelcomeStep(step: Int) = context.dataStore.edit {
        it[Keys.welcomeStep] = step.coerceIn(0, WelcomeProgress.LAST_STEP)
    }

    suspend fun completeWelcome() = context.dataStore.edit {
        it[Keys.welcomeInitialized] = true
        it[Keys.welcomeCompleted] = true
        it[Keys.welcomeStep] = WelcomeProgress.LAST_STEP
    }

    suspend fun restartWelcome() = context.dataStore.edit {
        it[Keys.welcomeInitialized] = true
        it[Keys.welcomeCompleted] = false
        it[Keys.welcomeStep] = 0
    }

    suspend fun saveCredentials(account: String, password: String?, baseUrl: String, remember: Boolean) {
        context.dataStore.edit { p ->
            p[Keys.account] = account
            if (password != null && remember) {
                p[Keys.passwordEnc] = runCatching { Crypto.encrypt(password) }.getOrDefault("")
            } else {
                p.remove(Keys.passwordEnc)
            }
            p[Keys.baseUrl] = baseUrl
            p[Keys.rememberPassword] = remember
        }
    }

    suspend fun setBaseUrl(value: String) = context.dataStore.edit { it[Keys.baseUrl] = value }

    /** 学习页学校：空串 = 跟课表同一所 */
    suspend fun setStudyBaseUrl(value: String) = context.dataStore.edit {
        if (value.isBlank()) it.remove(Keys.studyBaseUrl) else it[Keys.studyBaseUrl] = value
    }

    /**
     * 登录失败时把凭据恢复到登录前的状态。
     *
     * 与 [saveCredentials] 的区别：这里直接写已加密的 passwordEnc，
     * 不再走一次加解密，避免回滚过程中密文被重新加密一次。
     * 目标只是「让 DataStore 回到调用 saveCredentials 之前的样子」。
     */
    suspend fun restoreCredentials(
        account: String,
        passwordEnc: String,
        baseUrl: String,
        remember: Boolean,
    ) {
        context.dataStore.edit { p ->
            if (account.isBlank()) p.remove(Keys.account) else p[Keys.account] = account
            if (passwordEnc.isBlank()) p.remove(Keys.passwordEnc) else p[Keys.passwordEnc] = passwordEnc
            p[Keys.baseUrl] = baseUrl
            p[Keys.rememberPassword] = remember
        }
    }
    suspend fun setPredictiveBack(value: Boolean) = context.dataStore.edit { it[Keys.predictiveBack] = value }
    suspend fun setThemeMode(value: String) = context.dataStore.edit { it[Keys.themeMode] = value }
    suspend fun setStyleMode(value: String) = context.dataStore.edit { it[Keys.styleMode] = value }

    suspend fun setWidgetDarkMode(value: String) =
        context.dataStore.edit { it[Keys.widgetDarkMode] = value }
    suspend fun setTermStartEpochDay(value: Long, term: TermSpec) = context.dataStore.edit {
        it[Keys.termStart] = value
        it[Keys.termStartXnm] = term.xnm
        it[Keys.termStartTerm] = term.term
    }

    suspend fun setLastSync(xnm: Int, term: Int, at: Long) = context.dataStore.edit {
        val previousRank = (it[Keys.lastXnm] ?: 0) * 3 + (it[Keys.lastTerm] ?: 0)
        val incomingRank = xnm * 3 + term
        if (incomingRank > previousRank || (incomingRank == previousRank && at >= (it[Keys.lastSyncAt] ?: 0L))) {
            if ((it[Keys.termStart] ?: 0L) > 0 && it[Keys.termStartXnm] == null && previousRank > 0) {
                it[Keys.termStartXnm] = it[Keys.lastXnm] ?: 0
                it[Keys.termStartTerm] = it[Keys.lastTerm] ?: 0
            }
            it[Keys.lastXnm] = xnm
            it[Keys.lastTerm] = term
            it[Keys.lastSyncAt] = at
        }
    }

    suspend fun setPeriodsFollowSync(follow: Boolean) = context.dataStore.edit {
        it[Keys.periodsFollowSync] = follow
    }

    suspend fun setPeriodTimes(list: List<PeriodTime>) = context.dataStore.edit {
        it[Keys.periodTimes] = json.encodeToString(ListSerializer(PeriodTime.serializer()), list)
    }

    suspend fun setTermWeeks(weeks: Int) = context.dataStore.edit {
        it[Keys.termWeeks] = weeks.coerceIn(4, 30)
    }

    suspend fun setShowWeekend(value: Boolean) = context.dataStore.edit {
        it[Keys.showWeekend] = value
    }

    /** 法定节假日标注开关 */
    suspend fun setHolidayMark(value: Boolean) = context.dataStore.edit {
        it[Keys.holidayMark] = value
    }

    /** 调休补班标注开关 */
    suspend fun setHolidayRestMark(value: Boolean) = context.dataStore.edit {
        it[Keys.holidayRestMark] = value
    }

    /** 单个日期的标注开关：传进来的是「新的隐藏集合」 */
    suspend fun setHolidayHidden(dates: List<String>) = context.dataStore.edit {
        it[Keys.holidayHidden] = dates.joinToString(",")
    }

    // ── 自动上课闹钟 ──────────────────────────────────────────────────────

    suspend fun setAutoAlarmEnabled(value: Boolean) = context.dataStore.edit {
        it[Keys.autoAlarmEnabled] = value
    }

    /** 开关「前台服务保持教务会话」。 */
    suspend fun setUrpHearbeatServiceEnabled(value: Boolean) = context.dataStore.edit {
        it[Keys.urpHeartbeatServiceEnabled] = value
    }

    /** 开关梧州「后台保持登录」（60 分钟一轮：探活 + 抓成绩 + 比对通知） */
    suspend fun setWzzyKeepAliveEnabled(value: Boolean) = context.dataStore.edit {
        it[Keys.wzzyKeepAliveEnabled] = value
    }

    suspend fun setWzzyPollStart(value: String) = context.dataStore.edit {
        it[Keys.wzzyPollStart] = value
    }

    suspend fun setWzzyPollEnd(value: String) = context.dataStore.edit {
        it[Keys.wzzyPollEnd] = value
    }

    suspend fun setPollWindowStart(value: String) = context.dataStore.edit {
        it[Keys.pollWindowStart] = value
    }

    suspend fun setPollWindowEnd(value: String) = context.dataStore.edit {
        it[Keys.pollWindowEnd] = value
    }

    suspend fun setAlarmFirstTime(value: String) = context.dataStore.edit {
        it[Keys.alarmFirstTime] = value
    }

    suspend fun setAlarmSecondTime(value: String) = context.dataStore.edit {
        it[Keys.alarmSecondTime] = value
    }

    suspend fun setAlarmTodayNote(value: String) = context.dataStore.edit {
        it[Keys.alarmTodayNote] = value
    }

    suspend fun setAlarmExactOk(value: Boolean) = context.dataStore.edit {
        it[Keys.alarmExactOk] = value
    }

    suspend fun setNickname(value: String) = context.dataStore.edit {
        it[Keys.nickname] = value.trim().take(20)
    }

    suspend fun setWeatherPlace(lat: Double, lon: Double, city: String) = context.dataStore.edit {
        it[Keys.weatherLat] = lat.toString()
        it[Keys.weatherLon] = lon.toString()
        it[Keys.weatherCity] = city.trim().take(30)
    }

    /** 清空手动位置，天气改为跟随设备定位 */
    suspend fun clearWeatherPlace() = context.dataStore.edit {
        it.remove(Keys.weatherLat)
        it.remove(Keys.weatherLon)
        it.remove(Keys.weatherCity)
    }

    suspend fun setClassReminderEnabled(value: Boolean) = context.dataStore.edit {
        it[Keys.classReminderEnabled] = value
    }

    suspend fun setClassReminderBefore(value: Boolean) = context.dataStore.edit {
        it[Keys.classReminderBefore] = value
    }

    suspend fun setClassReminderOnStart(value: Boolean) = context.dataStore.edit {
        it[Keys.classReminderOnStart] = value
    }

    suspend fun setClassReminderOnEnd(value: Boolean) = context.dataStore.edit {
        it[Keys.classReminderOnEnd] = value
    }

    suspend fun setClassReminderAdvance(minutes: Int) = context.dataStore.edit {
        it[Keys.classReminderAdvance] = minutes.coerceIn(0, 120)
    }

    suspend fun setHiddenCourses(hidden: Set<String>) = context.dataStore.edit {
        if (hidden.isEmpty()) it.remove(Keys.hiddenCourses)
        else it[Keys.hiddenCourses] = json.encodeToString(HIDDEN_SERIALIZER, hidden.toList())
    }

    /** 设置课程标签（类型/学分/硬核） */
    suspend fun setCourseMeta(fullName: String, meta: CourseMeta) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(metaMapSerializer, p[Keys.courseMeta] ?: "{}")
        }.getOrNull() ?: emptyMap()
        p[Keys.courseMeta] = json.encodeToString(metaMapSerializer, cur + (fullName to meta))
    }

    /**
     * 新增或覆盖一门自定义课程（按「课程名 + 星期 + 节次」判定同一门课）。
     *
     * 为什么需要覆盖版：详情页里编辑课程信息时，如果只是 addCustomCourse，
     * 课表会把自定义课**追加**到教务课表后面，结果是同名课程出现两次。
     * 这里先把旧记录摘掉再写入，编辑才是「改」而不是「复制一份」。
     */
    suspend fun upsertCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) =
        context.dataStore.edit { p ->
            val ser = ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer())
            val cur = runCatching {
                Json.decodeFromString(ser, p[Keys.customCourses] ?: "[]")
            }.getOrNull() ?: emptyList()

            // 同一个「时段位」上只留一条：改完地点/教师后不应新旧并存。
            //
            // ★ 周次不参与这里的判定。编辑课程时改的正是起止周，
            //   如果把 startWeek/endWeek 算进 key，「把结束周 16 改成 15」
            //   这一改反而匹配不到旧记录 —— 旧覆盖版留着、新的一条也写进去，
            //   两条都顶掉教务课，周视图里照样按旧周次出现。
            //   名称参与判定：同一格上不同名的手动课（体育单周/选修双周之类）
            //   仍然各留一条，不会被吞掉。
            val next = cur.filterNot {
                it.name == c.name &&
                    it.dayOfWeek == c.dayOfWeek &&
                    it.startPeriod == c.startPeriod &&
                    it.endPeriod == c.endPeriod
            } + c

            p[Keys.customCourses] = json.encodeToString(ser, next)
        }

    /** 添加/删除用户手动课程 */
    suspend fun addCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer()), p[Keys.customCourses] ?: "[]")
        }.getOrNull() ?: emptyList()
        p[Keys.customCourses] = json.encodeToString(
            ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer()),
            cur + c,
        )
    }

    suspend fun removeCustomCourse(c: com.schedule.rachelding.data.model.CustomCourse) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer()), p[Keys.customCourses] ?: "[]")
        }.getOrNull() ?: emptyList()
        val next = cur.filterNot { it == c }
        if (next.isEmpty()) p.remove(Keys.customCourses)
        else p[Keys.customCourses] = json.encodeToString(
            ListSerializer(com.schedule.rachelding.data.model.CustomCourse.serializer()),
            next,
        )
    }

    /** 设置总学费（元） */
    suspend fun setTuitionFee(fee: Int) = context.dataStore.edit {
        it[Keys.tuitionFee] = fee.coerceIn(0, 1_000_000)
    }

    /** 设置事务占用列表（空闲时间块分析用；空列表则清除 key） */
    suspend fun setBusyBlocks(list: List<BusyBlock>) = context.dataStore.edit {
        if (list.isEmpty()) it.remove(Keys.busyBlocks)
        else it[Keys.busyBlocks] = json.encodeToString(ListSerializer(BusyBlock.serializer()), list)
    }

    /** 设置某门课在桌面 Widget 上的显示简称（short 为空则恢复全称） */
    suspend fun setNameOverride(fullName: String, short: String) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(strMapSerializer, p[Keys.nameOverrides] ?: "{}")
        }.getOrNull() ?: emptyMap()
        val next = if (short.isBlank()) cur - fullName else cur + (fullName to short)
        if (next.isEmpty()) p.remove(Keys.nameOverrides)
        else p[Keys.nameOverrides] = json.encodeToString(strMapSerializer, next)
    }

    /** 更新清单地址（空 = 未配置） */
    suspend fun setUpdateManifestUrl(url: String) = context.dataStore.edit {
        it[Keys.updateManifestUrl] = url.trim()
    }

    /** 记住「这个版本不再提示」，下次同版本不再弹窗 */
    suspend fun skipUpdateVersion(version: String) = context.dataStore.edit {
        it[Keys.skippedUpdateVersion] = version
    }

    /** 记录一次检查更新的时间（自动检查的频控用） */
    suspend fun setLastUpdateCheckAt(at: Long) = context.dataStore.edit {
        it[Keys.lastUpdateCheckAt] = at
    }

    /**
     * 只清密码，保留账号。
     *
     * 用途：从别的设备导入备份后，密码密文解不开 —— 这时把密文删掉，
     * 让界面回到「需要重新登录」的状态，而不是每次同步都弹一句异常名。
     */
    suspend fun clearPassword() = context.dataStore.edit {
        it.remove(Keys.passwordEnc)
    }

    suspend fun logout() = context.dataStore.edit {
        it.remove(Keys.account)
        it.remove(Keys.passwordEnc)
        it.remove(Keys.lastXnm)
        it.remove(Keys.lastTerm)
        it.remove(Keys.lastSyncAt)
    }
}
