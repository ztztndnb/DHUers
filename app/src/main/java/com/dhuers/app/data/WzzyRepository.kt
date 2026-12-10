package com.dhuers.app.data

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.dhuers.app.data.local.Crypto
import com.dhuers.app.data.local.SettingsStore
import com.dhuers.app.data.model.CachedSchedule
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.data.model.CourseChange
import com.dhuers.app.data.model.StudentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 梧州职业学院（KINGOSOFT 教务）仓库。
 *
 * 与 [UrpRepository] 的分工：
 *   URP 登录要图形验证码，梧州这套**不需要**——账号密码直接换 CAS 会话，
 *   所以这里没有验证码相关流程，登录和抓课表可以一次做完。
 *
 * 加密特点（为什么必须走 Python）：
 *   金智的 strEnc 是魔改 DES（自定义 PC1 + 4 字符分块），标准 DES 库算不出来。
 *   已用纯 Python 逐位对齐 JS 原版（见 kingo_des.py，无 node 依赖）。
 *
 * 会话：
 *   登录后 cookie 落在 filesDir/wzzy/session.json，冷启动可直接复活。
 *   但梧州这套每次抓课表都会新建 CAS 会话，落盘主要为了「判断是否还需要重登」。
 */
class WzzyRepository(
    context: Context,
    private val settings: SettingsStore,
    /** 惰性取 Python 实例：容器构造时 Chaquopy 可能还没 start */
    private val pyProvider: () -> Python = { Python.getInstance() },
) {
    private val py: Python get() = pyProvider()

    private val appContext = context.applicationContext
    private val cookieDir = File(appContext.filesDir, "wzzy")
    private val pyLock = Any()

    /** 课表同步结果 */
    sealed interface SyncOutcome {
        data class Success(val schedule: CachedSchedule, val changes: List<CourseChange>) : SyncOutcome
        data class Failure(val message: String) : SyncOutcome
    }

    /** 刷新结果：除了课表，还带回「有没有变化」和变化摘要 */
    data class RefreshResult(
        val schedule: CachedSchedule,
        val changes: List<CourseChange>,
        val summary: String,
        val hasChange: Boolean,
    )

    private fun ensurePython() {
        if (Python.isStarted()) return
        synchronized(pyLock) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
        }
    }

    /** 后端判定：梧州教务特征命中则返回 "wzzy" */
    fun backendOf(baseUrl: String): String = runCatching {
        ensurePython()
        py.getModule("schedule_bridge").callAttr("backend_of", baseUrl)
            .toJava(String::class.java)
    }.getOrDefault("urp")

    /**
     * 登录并返回详细信息（含 ok / message / userName / termDesc）。
     * 与 [login] 的区别：不抛异常，把失败原因也放进 JSON，方便 UI 展示。
     */
    suspend fun loginRaw(
        account: String,
        password: String,
        baseUrl: String? = null,
    ): JSONObject =
        withContext(Dispatchers.IO) {
            runCatching {
                ensurePython()
                baseUrl?.takeIf { it.isNotBlank() }?.let { configureStorage(it) }
                val raw = py.getModule("wzzy_bridge")
                    .callAttr("login", account, password, baseUrl.orEmpty())
                    .toJava(String::class.java)
                JSONObject(raw)
            }.getOrElse { e ->
                JSONObject()
                    .put("ok", false)
                    .put("message", e.message ?: e.javaClass.simpleName)
            }
        }

    /**
     * 启动时注入会话目录与服务器地址，必须早于任何 Python 调用。
     *
     * baseUrl 允许用户覆盖默认梧州服务器，同一套金智系统的其他学校也能用。
     */
    fun configureStorage(baseUrl: String = "") {
        runCatching {
            ensurePython()
            py.getModule("wzzy_bridge")
                .callAttr("configure", cookieDir.absolutePath, baseUrl)
        }
    }

    /**
     * 确保有一个可用会话：能用就用，不能用就**替用户登录一次**。
     *
     * 后台每小时一轮不可能永远不登录（会话总会过期），
     * 所以这里恢复「自动登录」，但只有两种结果会中断：
     *   · 账号被锁 → 必须停，继续撞只会延长锁定
     *   · 密码错   → 也必须停，否则等于替用户反复试错
     * 其余（超时、断流）当作偶发，下一轮再试。
     */
    suspend fun ensureSession(
        baseUrl: String,
        account: String,
        password: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (account.isBlank() || password.isBlank()) {
            return@withContext Result.failure(IllegalStateException("没有可用的账号密码"))
        }
        configureStorage(baseUrl)
        if (runCatching { sessionAlive(baseUrl) }.getOrDefault(false)) {
            return@withContext Result.success(Unit)
        }
        val raw = loginRaw(account, password, baseUrl)
        if (raw.optBoolean("ok", false)) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(raw.optString("message").ifBlank { "登录失败" }),
            )
        }
    }

    /** 本地会话是否还活着（不重新登录） */
    suspend fun sessionAlive(baseUrl: String? = null): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            py.getModule("wzzy_bridge")
                .callAttr("session_alive", baseUrl.orEmpty())
                .toJava(Boolean::class.java)
        }.getOrDefault(false)
    }

    /**
     * 登录（成功返回学生信息 JSON，失败抛异常）。
     * 与 URP 不同：无验证码，所以这里能一次做成。
     */
    suspend fun login(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val s = settings.first()
            val password = Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
            ensurePython()
            py.getModule("wzzy_bridge")
                .callAttr("login", s.account, password)
                .toJava(String::class.java)
        }
    }

    /**
     * 拉课表。week=0 表示全学期。
     * 返回原始 JSON（归一化格式：course/place/teacher/week_day/section/weeks_arr/weeks_text）
     */
    suspend fun fetchSchedule(week: Int = 0): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val s = settings.first()
            val password = Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
            ensurePython()
            py.getModule("wzzy_bridge")
                .callAttr(
                    "fetch_schedule", s.account, password, week,
                    cookieDir.absolutePath,
                )
                .toJava(String::class.java)
        }
    }

    /**
     * 一次完整刷新：抓课表 + 与旧快照比对 + 返回变化。
     *
     * 这就是「打开 App 就刷新，有调课就提醒」的入口。
     * oldJson 传上次缓存的原始 JSON；传空串则视为首次同步，不产生变化。
     */
    suspend fun refreshAndDiff(oldJson: String): Result<RefreshResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val s = settings.first()
                val password = Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
                ensurePython()
                val raw = py.getModule("wzzy_bridge")
                    .callAttr(
                        "refresh_and_diff", s.account, password,
                        oldJson, cookieDir.absolutePath,
                    )
                    .toJava(String::class.java)
                val root = JSONObject(raw)
                val sch = parseSchedule(root.getJSONObject("schedule"), s.account)
                val changes = parseChanges(root.optJSONArray("changes"))
                RefreshResult(
                    schedule = sch,
                    changes = changes,
                    summary = root.optString("summary"),
                    hasChange = root.optBoolean("hasChange"),
                )
            }
        }

    /** 只比对两份 JSON，不联网（用于离线校验 / 单元测试） */
    suspend fun diffOnly(oldJson: String, newJson: String): List<CourseChange> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensurePython()
                val raw = py.getModule("wzzy_bridge")
                    .callAttr("diff_schedules", oldJson, newJson)
                    .toJava(String::class.java)
                val chJson = py.getModule("wzzy_bridge")
                    .callAttr("to_course_changes", raw)
                    .toJava(String::class.java)
                parseChanges(JSONArray(chJson))
            }.getOrDefault(emptyList())
        }

    /**
     * 查成绩。
     *
     * 成绩页是青果的报表：/student/xscj.stuckcj.jsp 只是壳，
     * 「检索」时表单 POST 到 /student/xscj.stuckcj_data.jsp，结果进 iframe。
     * 各校列名不一样，所以这里不硬编码字段，把表头和二维表原样交出去，
     * 由 UI 按列名去找「课程名 / 学分 / 成绩 / 绩点」。
     */
    suspend fun fetchScores(
        xn: String = "",
        xq: String = "",
        mode: String = "sjxz1",
        /**
         * 学习页可显式指定「另一所学校 + 那一套账号」。
         * 都不传时行为与原来完全一致（用课表那套），课表侧调用点一行都不用改。
         */
        baseUrl: String? = null,
        account: String? = null,
        password: String? = null,
    ): Result<Pair<List<String>, List<List<String>>>> = withContext(Dispatchers.IO) {
        runCatching {
            val s = settings.first()
            // 学习页换了学校：先把 wzzy_bridge 的模块级 BASE 拨过去，
            // 否则它会拿着上一所学校的地址去 /cas/login.action 找 _sessionid。
            baseUrl?.takeIf { it.isNotBlank() }?.let { configureStorage(it) }
            val acct = account?.takeIf { it.isNotBlank() } ?: s.account
            val pwd = password?.takeIf { it.isNotBlank() } ?: Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
            ensurePython()
            val raw = py.getModule("wzzy_bridge")
                .callAttr("fetch_scores", acct, pwd, xn, xq, mode, baseUrl.orEmpty())
                .toJava(String::class.java)
            val root = JSONObject(raw)
            if (!root.optBoolean("ok", false)) {
                throw IllegalStateException(root.optString("message").ifBlank { "查成绩失败" })
            }
            val headers = root.optJSONArray("headers") ?: org.json.JSONArray()
            val rows = root.optJSONArray("rows") ?: org.json.JSONArray()
            val head = (0 until headers.length()).map { headers.optString(it) }
            val body = (0 until rows.length()).map { i ->
                val r = rows.optJSONArray(i) ?: org.json.JSONArray()
                (0 until r.length()).map { r.optString(it) }
            }
            head to body
        }
    }

    /**
     * 查考试安排。
     *
     * 比成绩多一步：必须先 POST /STU_DynamicInitDataAction.do?classPath=examArrangeInfo
     * 初始化，否则 ksap.ksapb_date.jsp 直接返回空响应体。
     * 参数 xnxq 是「学年,学期」，kslc 是考试场次（1 = 全部）。
     */
    suspend fun fetchExams(
        xnxq: String = "",
        /** 同 [fetchScores]：学习页可以指定另一所学校与另一套账号 */
        baseUrl: String? = null,
        account: String? = null,
        password: String? = null,
    ): Result<Pair<List<String>, List<List<String>>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val s = settings.first()
                baseUrl?.takeIf { it.isNotBlank() }?.let { configureStorage(it) }
                val acct = account?.takeIf { it.isNotBlank() } ?: s.account
                val pwd = password?.takeIf { it.isNotBlank() } ?: Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
                ensurePython()
                val raw = py.getModule("wzzy_bridge")
                    .callAttr("fetch_exams", acct, pwd, xnxq, "1", baseUrl.orEmpty())
                    .toJava(String::class.java)
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    throw IllegalStateException(root.optString("message").ifBlank { "查考试失败" })
                }
                val headers = root.optJSONArray("headers") ?: org.json.JSONArray()
                val rows = root.optJSONArray("rows") ?: org.json.JSONArray()
                val head = (0 until headers.length()).map { headers.optString(it) }
                val body = (0 until rows.length()).map { i ->
                    val r = rows.optJSONArray(i) ?: org.json.JSONArray()
                    (0 until r.length()).map { r.optString(it) }
                }
                head to body
            }
        }

    /** 一条调课通知（青果「调课信息」报表）。 */
    data class LessonChange(
        val kind: String,
        val course: String,
        val classNo: String,
        val weekBefore: String,
        val weekAfter: String,
        val periodBefore: String,
        val periodAfter: String,
        val roomBefore: String,
        val roomAfter: String,
        val teacher: String,
        val classes: String,
        val reason: String,
        val noticeAt: String,
    ) {
        /** 归属周次：调课看调后，补课/停课看当前 */
        val week: Int get() = (weekAfter.ifBlank { weekBefore }).toIntOrNull() ?: 0
        /** 已读状态用的稳定 key：通知时间 + 课程 + 原周次，基本不会撞 */
        val key: String get() = "$noticeAt|$course|$weekBefore"
        val moved: Boolean get() = weekAfter.isNotBlank()
    }

    /**
     * 拉整学期调课通知。
     *
     * 青果的「调课信息」一次返回全学期（实测 62 条），不是按周增量，
     * 所以结果写进 files/wzzy_lesson_changes.json，课表页直接读缓存，不每次联网。
     */
    suspend fun fetchLessonChanges(): Result<List<LessonChange>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val s = settings.first()
                val password = Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")
                ensurePython()
                val raw = py.getModule("wzzy_bridge")
                    .callAttr("fetch_lesson_changes", s.account, password)
                    .toJava(String::class.java)
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    throw IllegalStateException(root.optString("message").ifBlank { "查调课失败" })
                }
                val arr = root.optJSONArray("items") ?: org.json.JSONArray()
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    LessonChange(
                        kind = o.optString("kind"),
                        course = o.optString("course"),
                        classNo = o.optString("classNo"),
                        weekBefore = o.optString("weekBefore"),
                        weekAfter = o.optString("weekAfter"),
                        periodBefore = o.optString("periodBefore"),
                        periodAfter = o.optString("periodAfter"),
                        roomBefore = o.optString("roomBefore"),
                        roomAfter = o.optString("roomAfter"),
                        teacher = o.optString("teacher"),
                        classes = o.optString("classes"),
                        reason = o.optString("reason"),
                        noticeAt = o.optString("noticeAt"),
                    )
                }
                writeLessonChanges(list)
                list
            }
        }

    private fun readFile() = File(appContext.filesDir, "wzzy_change_read.json")

    /** 已读的调课通知 key 集合。 */
    fun readChangeIds(): Set<String> = runCatching {
        val f = readFile()
        if (!f.exists()) return emptySet()
        val arr = JSONObject(f.readText()).optJSONArray("ids") ?: return emptySet()
        (0 until arr.length()).map { arr.optString(it) }.toSet()
    }.getOrDefault(emptySet())

    fun markChangeRead(key: String): Set<String> {
        val next = readChangeIds() + key
        runCatching {
            val arr = org.json.JSONArray()
            next.forEach { arr.put(it) }
            readFile().writeText(JSONObject().put("ids", arr).toString())
        }
        return next
    }

    fun markChangesRead(keys: List<String>): Set<String> {
        val next = readChangeIds() + keys
        runCatching {
            val arr = org.json.JSONArray()
            next.forEach { arr.put(it) }
            readFile().writeText(JSONObject().put("ids", arr).toString())
        }
        return next
    }

    private fun changeFile() = File(appContext.filesDir, "wzzy_lesson_changes.json")

    private fun writeLessonChanges(list: List<LessonChange>) {
        runCatching {
            val arr = org.json.JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject()
                        .put("kind", c.kind).put("course", c.course).put("classNo", c.classNo)
                        .put("weekBefore", c.weekBefore).put("weekAfter", c.weekAfter)
                        .put("periodBefore", c.periodBefore).put("periodAfter", c.periodAfter)
                        .put("roomBefore", c.roomBefore).put("roomAfter", c.roomAfter)
                        .put("teacher", c.teacher).put("classes", c.classes)
                        .put("reason", c.reason).put("noticeAt", c.noticeAt)
                )
            }
            changeFile().writeText(
                JSONObject().put("at", System.currentTimeMillis()).put("items", arr).toString()
            )
        }
    }

    /** 读缓存的调课通知；没拉过就是空。 */
    fun cachedLessonChanges(): List<LessonChange> = runCatching {
        val f = changeFile()
        if (!f.exists()) return emptyList()
        val arr = JSONObject(f.readText()).optJSONArray("items") ?: return emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            LessonChange(
                kind = o.optString("kind"), course = o.optString("course"),
                classNo = o.optString("classNo"), weekBefore = o.optString("weekBefore"),
                weekAfter = o.optString("weekAfter"), periodBefore = o.optString("periodBefore"),
                periodAfter = o.optString("periodAfter"), roomBefore = o.optString("roomBefore"),
                roomAfter = o.optString("roomAfter"), teacher = o.optString("teacher"),
                classes = o.optString("classes"), reason = o.optString("reason"),
                noticeAt = o.optString("noticeAt"),
            )
        }
    }.getOrDefault(emptyList())

    // ── 解析 ────────────────────────────────────────────────────────────

    /**
     * 与 ScheduleRepository.parseBridgeJson 同一套字段契约。
     *
     * @param account 学号（由调用方传入，避免在非 suspend 处调 settings.first()）
     */
    private fun parseSchedule(root: JSONObject, account: String): CachedSchedule {
        val items = root.optJSONArray("courses") ?: JSONArray()
        val blocks = buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val course = item.optString("course")
                if (course.isBlank()) continue
                val day = item.optInt("week_day", -1)
                if (day !in 1..7) continue
                val weeksArr = item.optJSONArray("weeks_arr") ?: JSONArray()
                val weeks = buildList {
                    for (w in 0 until weeksArr.length()) add(weeksArr.optInt(w))
                }.filter { it > 0 }
                if (weeks.isEmpty()) continue
                val secText = item.optString("section").ifBlank { "1" }
                val start = secText.substringBefore("-").toIntOrNull() ?: 1
                val end = secText.substringAfter("-", secText).toIntOrNull() ?: start
                add(
                    CourseBlock(
                        name = course,
                        place = item.optString("place"),
                        teacher = item.optString("teacher"),
                        campus = item.optString("campus"),
                        dayOfWeek = day,
                        startPeriod = start,
                        endPeriod = end,
                        weeks = weeks,
                        weeksText = item.optString("weeks_text"),
                        isOneOff = item.optBoolean("is_one_off", false),
                    )
                )
            }
        }
        // 同课程同时段合并周次
        val merged = LinkedHashMap<String, CourseBlock>()
        for (b in blocks) {
            val key = "${b.name}|${b.dayOfWeek}|${b.startPeriod}|${b.endPeriod}|${b.place}|${b.teacher}"
            val prev = merged[key]
            merged[key] = if (prev == null) b else prev.copy(
                weeks = (prev.weeks + b.weeks).distinct().sorted(),
            )
        }
        val courses = merged.values.sortedWith(
            compareBy({ it.dayOfWeek }, { it.startPeriod })
        )

        // 梧州学期固定为 2026-2027 学年第一学期（xnxq=2026,0）
        // 开学日期由调用方（ScheduleRepository.syncWzzy）写入 SettingsStore，
        // 因为 setTermStartEpochDay 是 suspend 函数，这里不能直接调。
        val xnm = 2026
        val termNo = 1
        return CachedSchedule(
            xnm = xnm,
            term = termNo,
            fetchedAt = System.currentTimeMillis(),
            student = StudentInfo(
                name = root.optString("username"),
                studentId = account,
                className = root.optString("class_name"),
            ),
            courses = courses,
        )
    }

    private fun parseChanges(arr: JSONArray?): List<CourseChange> {
        if (arr == null) return emptyList()
        val out = ArrayList<CourseChange>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += CourseChange(
                type = o.optString("type"),
                course = o.optString("course"),
                detail = o.optString("detail"),
                detectedAt = o.optLong("detectedAt"),
            )
        }
        return out
    }
}
