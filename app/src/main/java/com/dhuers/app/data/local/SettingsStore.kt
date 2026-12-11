package com.dhuers.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dhuers.app.data.model.BusyBlock
import com.dhuers.app.data.TermSpec
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.model.CourseMeta
import com.dhuers.app.data.model.PeriodTime
import com.dhuers.app.data.model.dhuDefaultPeriodTimes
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
const val DEFAULT_BASE_URL = DHU_BASE_URL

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

/** 归一化教务地址：旧版本残留的非东华地址自动回落到 [DHU_BASE_URL]。 */
fun normalizeDhuBaseUrl(url: String?): String =
    url?.trim()?.takeIf { isDhuBaseUrl(it) } ?: DHU_BASE_URL

/** 面向欢迎页与设置页的教务来源展示名称。 */
fun schoolSourceLabel(baseUrl: String = DHU_BASE_URL): String = "东华大学本科教务"

/** 学校预设信息，用于登录页与学习页展示。 */
data class SchoolPreset(
    val name: String,
    val baseUrl: String,
    val note: String,
    val short: String = "",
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
)

/**
 * 默认更新源：DHUers GitHub Releases API。
 *
 * 用户也可以在「高级设置 -> 更新源地址」中替换为自定义的 update.json 地址。
 */
const val DEFAULT_UPDATE_MANIFEST =
    "https://api.github.com/repos/ztztndnb/DHUers/releases/latest"

data class AppSettings(
    val account: String = "",
    val passwordEnc: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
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
    val customCourses: List<com.dhuers.app.data.model.CustomCourse> = emptyList(),
    /** 统计页「空闲时间块分析」：用户手动添加的每周重复事务占用 */
    val busyBlocks: List<BusyBlock> = emptyList(),
    /** 用户点了「不再提示这个版本」的版本号，同一个版本不再弹更新 */
    val skippedUpdateVersion: String = "",
    /** 上次检查更新的时间（毫秒），用于自动检查的频控 */
    val lastUpdateCheckAt: Long = 0L,
    /** 更新清单地址（空 = 未配置）。支持自定义 JSON 或 GitHub Releases API */
    val updateManifestUrl: String = DEFAULT_UPDATE_MANIFEST,
    /** 课程表样式配置 JSON（空串表示使用默认样式） */
    val scheduleStyleJson: String = "",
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

    fun periodTimes(): List<PeriodTime> {
        val fallback = dhuDefaultPeriodTimes()
        val raw = if (periodTimesJson.isBlank()) fallback
        else runCatching {
            json.decodeFromString(ListSerializer(PeriodTime.serializer()), periodTimesJson)
        }.getOrDefault(fallback)
        // 东华大学最多 13 节（含晚间 10-13 节），读取时裁掉超限旧节次
        return raw.filter { it.period <= 13 }.sortedBy { it.period }
    }

    fun scheduleStyle(): ScheduleStyleConfig = ScheduleStyleCodec.decode(scheduleStyleJson)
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
        val scheduleStyle = stringPreferencesKey("schedule_style_json")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            account = p[Keys.account].orEmpty(),
            passwordEnc = p[Keys.passwordEnc].orEmpty(),
            baseUrl = normalizeDhuBaseUrl(p[Keys.baseUrl]),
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
                        Json.decodeFromString(ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer()), raw)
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
            scheduleStyleJson = p[Keys.scheduleStyle].orEmpty(),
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

    suspend fun setBaseUrl(value: String) = context.dataStore.edit {
        it[Keys.baseUrl] = normalizeDhuBaseUrl(value)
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

    /** 保存课程表样式配置（若回到默认值则清除 key，保持存储精简） */
    suspend fun setScheduleStyle(config: ScheduleStyleConfig) = context.dataStore.edit {
        val safe = config.sanitized()
        if (safe.isDefault()) it.remove(Keys.scheduleStyle)
        else it[Keys.scheduleStyle] = ScheduleStyleCodec.encode(safe)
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
    suspend fun upsertCustomCourse(c: com.dhuers.app.data.model.CustomCourse) =
        context.dataStore.edit { p ->
            val ser = ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer())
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
    suspend fun addCustomCourse(c: com.dhuers.app.data.model.CustomCourse) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer()), p[Keys.customCourses] ?: "[]")
        }.getOrNull() ?: emptyList()
        p[Keys.customCourses] = json.encodeToString(
            ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer()),
            cur + c,
        )
    }

    suspend fun removeCustomCourse(c: com.dhuers.app.data.model.CustomCourse) = context.dataStore.edit { p ->
        val cur = runCatching {
            Json.decodeFromString(ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer()), p[Keys.customCourses] ?: "[]")
        }.getOrNull() ?: emptyList()
        val next = cur.filterNot { it == c }
        if (next.isEmpty()) p.remove(Keys.customCourses)
        else p[Keys.customCourses] = json.encodeToString(
            ListSerializer(com.dhuers.app.data.model.CustomCourse.serializer()),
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
