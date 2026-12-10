package com.schedule.rachelding.data

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.schedule.rachelding.data.dhu.DhuRepository
import com.schedule.rachelding.data.dhu.DhuResult
import com.schedule.rachelding.data.local.CourseChangeStore
import com.schedule.rachelding.data.local.Crypto
import com.schedule.rachelding.data.local.ScheduleCache
import com.schedule.rachelding.data.local.SettingsStore
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.data.model.ChangeType
import com.schedule.rachelding.data.model.CourseChange
import com.schedule.rachelding.data.model.CachedSchedule
import com.schedule.rachelding.data.model.CourseBlock
import com.schedule.rachelding.data.model.StudentInfo
import com.schedule.rachelding.data.model.mergeContiguousCourses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课表仓库：通过 Chaquopy 调用 Python 桥完成「登录 → 拉取课表」，解析后写入本地缓存。
 *
 * 当前适配 URP 教务系统（urpSoft），登录需要图形验证码：
 * 首次调用会以 NEED_CAPTCHA 结束，由 UI 取图、用户输入后再带 captcha 重试。
 */
class ScheduleRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val cache: ScheduleCache,
    private val changes: CourseChangeStore,
    /** 东华大学教务仓库（纯 OkHttp，无需 Python 运行时） */
    private val dhu: DhuRepository? = null,
    /** 惰性取 Python 实例：容器构造时 Chaquopy 可能还没 start */
    private val pyProvider: () -> Python = { Python.getInstance() },
) {
    private val py: Python get() = pyProvider()
    private val fetchMutex = Mutex()

    /** 梧州金智仓库：只在 baseUrl 命中梧州时才真正用到 */
    private val wzzy = WzzyRepository(context, settings, pyProvider)

    sealed interface SyncOutcome {
        data class Success(val schedule: CachedSchedule) : SyncOutcome
        data class Failure(val message: String) : SyncOutcome
        /** 教务系统需要验证码：UI 取图并让用户输入后带 captcha 重试 */
        data object NeedsCaptcha : SyncOutcome
        /** 东华等 CAS 教务会话失效或尚未登录，需要拉起应用内 WebView 重新认证 */
        data object NeedsWebLogin : SyncOutcome
    }

    /**
     * 同步课表。onLog：阶段性进度日志（供登录后的获取进度页展示）。
     * 自动模式（requested == null）下会附带抓取教务系统校历，首次自动填入「第一周的第一天」。
     */
    suspend fun sync(
        requested: TermSpec? = null,
        captcha: String? = null,
        onLog: (String) -> Unit = {},
    ): SyncOutcome = withContext(Dispatchers.IO) {
        val s = settings.first()
        // 东华教务依赖 WebView CAS Cookie 且不存本地密码也不启动 Python，必须在账号/密码/Python 校验前分流
        if (isDhuBaseUrl(s.baseUrl)) {
            return@withContext syncDhu(requested, s.baseUrl, onLog)
        }
        if (s.account.isBlank()) return@withContext SyncOutcome.Failure("尚未绑定账号")
        val password = runCatching { Crypto.decrypt(s.passwordEnc) }.getOrNull()
            ?: return@withContext SyncOutcome.Failure("本地密码解密失败，请重新登录")

        onLog("启动获取引擎…")
        ensurePython()

        // 梧州金智：无验证码，且课表接口不走学期参数（固定 xnxq=2026,0）
        if (wzzy.backendOf(s.baseUrl) == "wzzy") {
            return@withContext syncWzzy(onLog)
        }

        val bridge = Python.getInstance().getModule("schedule_bridge")

        // Saved lastXnm is the last *successful* semester, not the current one. A stale
        // value must never redirect automatic sync to a previous semester.
        val calendarTerm = TermCalculator.autoTerm()
        val cachedTerm = cache.load()?.takeIf { it.courses.isNotEmpty() }?.let { TermSpec(it.xnm, it.term) }
        val automaticTerm = TermCalculator.automaticTarget(calendarTerm, cachedTerm)
        val target = requested ?: automaticTerm.also {
            onLog("当前目标为 ${it.xnm}-${it.xnm + 1} 学年第 ${it.term} 学期")
        }
        // An empty/unavailable current term is a failure. Falling back and committing an
        // older term used to replace the only cache and make the current semester blank.
        var lastError = ""
        for (candidate in listOf(target)) {
            val wantTermStart = requested == null && candidate == target
            onLog("获取 ${candidate.xnm}-${candidate.xnm + 1} 学年第 ${candidate.term} 学期课表…")
            try {
                val raw = fetchMutex.withLock {
                    bridge.callAttr(
                        "fetch_schedule", s.account, password, candidate.xnm, candidate.term,
                        wantTermStart, s.baseUrl, captcha ?: "",
                    ).toJava(String::class.java)
                }
                if (raw.isBlank()) throw IllegalStateException("教务系统返回了空课表")
                onLog("解析课程数据…")
                val schedule = parseBridgeJson(raw, s.account, candidate)
                    ?: throw IllegalStateException("课表解析失败")
                if (schedule.courses.isEmpty()) {
                    throw IllegalStateException("该学期暂无课表数据，已保留上次成功获取的课程")
                }

                // 校历开学日期：仅自动模式 + 尚未手动设置过时自动填入「第一周的第一天」
                if (wantTermStart) {
                    val termStartText = runCatching {
                        JSONObject(raw).optString("term_start")
                    }.getOrNull().orEmpty()
                    // 校历文本可能为单数字月/日（如 2026-9-7），分段解析
                    val parts = termStartText.split("-").mapNotNull { it.trim().toIntOrNull() }
                    if (parts.size == 3 && parts.all { it > 0 }) {
                        val day = runCatching {
                            java.time.LocalDate.of(parts[0], parts[1], parts[2]).toEpochDay()
                        }.getOrNull()
                        if (day != null && !s.hasTermStartFor(target)) {
                            settings.setTermStartEpochDay(day, target)
                            onLog("从校历自动填入开学日期 $termStartText")
                        }
                    }
                }

                onLog("检测课程异动并写入缓存…")
                val now = System.currentTimeMillis()
                // 课程异动检测：同一学期且有旧课表时，对比新旧课表记录变化
                val oldCached = cache.load(candidate)
                val detected = if (oldCached != null &&
                    oldCached.xnm == schedule.xnm && oldCached.term == schedule.term &&
                    oldCached.courses.isNotEmpty()
                ) {
                    diffSchedule(oldCached, schedule, now)
                } else {
                    emptyList()
                }
                val isLatest = cache.save(schedule.copy(baseUrl = s.baseUrl))
                if (isLatest) {
                    changes.save(detected)
                    settings.setLastSync(candidate.xnm, candidate.term, now)
                }
                onLog("完成：共 ${schedule.courses.size} 门课程")
                return@withContext SyncOutcome.Success(schedule)
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                // Chaquopy 把 Python 异常包成 PyException，原始文案在 message 里
                if (message.contains("NEED_CAPTCHA")) {
                    onLog("该教务系统需要图形验证码")
                    return@withContext SyncOutcome.NeedsCaptcha
                }
                lastError = message
                onLog("该学期获取失败：$lastError")
            }
        }
        SyncOutcome.Failure(lastError.ifBlank { "同步失败，请稍后重试" })
    }

    /**
     * 东华大学同步流程：纯 OkHttp 复用加密 CAS 会话，不依赖 Chaquopy Python。
     */
    private suspend fun syncDhu(
        requested: TermSpec?,
        baseUrl: String,
        onLog: (String) -> Unit,
    ): SyncOutcome {
        return try {
            val repo = dhu ?: DhuRepository(context, settings)
            when (val result = repo.fetchSchedule(requested, onLog)) {
                is DhuResult.NeedsLogin -> SyncOutcome.NeedsWebLogin
                is DhuResult.Error -> SyncOutcome.Failure(result.message)
                is DhuResult.Ok -> {
                    val schedule = result.data.schedule.copy(baseUrl = baseUrl)
                    if (schedule.courses.isEmpty()) {
                        return SyncOutcome.Failure("该学期暂无课表数据，已保留上次成功获取的课程")
                    }
                    onLog("检测课程异动并写入缓存…")
                    val now = System.currentTimeMillis()
                    val target = TermSpec(schedule.xnm, schedule.term)
                    val oldCached = cache.load(target)
                    val detected = if (oldCached != null &&
                        oldCached.xnm == schedule.xnm && oldCached.term == schedule.term &&
                        oldCached.courses.isNotEmpty()
                    ) {
                        diffSchedule(oldCached, schedule, now)
                    } else {
                        emptyList()
                    }
                    val isLatest = cache.save(schedule)
                    if (isLatest) {
                        changes.save(detected)
                        settings.setLastSync(schedule.xnm, schedule.term, now)
                    }
                    onLog("完成：共 ${schedule.courses.size} 门课程")
                    SyncOutcome.Success(schedule)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncOutcome.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 梧州金智的同步流程。
     *
     * 与 URP 的差异：
     *   · 没有图形验证码，登录一次到底；
     *   · 课表接口固定 xnxq=2026,0（2026-2027 学年第一学期），不按 year/term 请求；
     *   · 已调课的课在教务侧 skzs 就是单周值，解析阶段已标 is_one_off。
     */
    private suspend fun syncWzzy(onLog: (String) -> Unit): SyncOutcome {
        return try {
            onLog("连接梧州职业学院教务…")
            val s = settings.first()
            wzzy.configureStorage(s.baseUrl)
            val account = s.account
            val password = Crypto.decryptOrNull(s.passwordEnc)
                ?: throw IllegalStateException("密码无法解密（备份来自其他设备），请到「我的 → 教务系统账户」重新输入密码")

            onLog("登录教务系统…")
            val loginRaw = wzzy.loginRaw(account, password)
            if (!loginRaw.optBoolean("ok", false)) {
                return SyncOutcome.Failure(loginRaw.optString("message").ifBlank { "登录失败" })
            }
            onLog("已登录：${loginRaw.optString("userName")}（${loginRaw.optString("termDesc")}）")

            onLog("拉取全学期课表…")
            val raw = wzzy.fetchSchedule(0).getOrElse { e ->
                val msg = e.message ?: e.javaClass.simpleName
                return SyncOutcome.Failure(msg)
            }
            if (raw.isBlank()) return SyncOutcome.Failure("教务返回了空课表")

            onLog("解析课程数据…")
            val target = TermSpec(2026, 1)
            val schedule = parseBridgeJson(raw, account, target)
                ?: return SyncOutcome.Failure("课表解析失败")
            if (schedule.courses.isEmpty()) {
                return SyncOutcome.Failure("该学期暂无课表数据")
            }

            // 开学日期：梧州学期固定从 2026-08-31 开始（由喜鹊数据双点反推得到）
            val epochDay = runCatching {
                java.time.LocalDate.of(2026, 8, 31).toEpochDay()
            }.getOrNull()
            if (epochDay != null && !s.hasTermStartFor(target)) {
                settings.setTermStartEpochDay(epochDay, target)
                onLog("已写入开学日期 2026-08-31")
            }

            onLog("检测课程异动并写入缓存…")
            val now = System.currentTimeMillis()
            val oldCached = cache.load(target)
            val detected = if (oldCached != null &&
                oldCached.xnm == schedule.xnm && oldCached.term == schedule.term &&
                oldCached.courses.isNotEmpty()
            ) {
                diffSchedule(oldCached, schedule, now)
            } else {
                emptyList()
            }
            val isLatest = cache.save(schedule.copy(baseUrl = s.baseUrl))
            if (isLatest) {
                changes.save(detected)
                settings.setLastSync(schedule.xnm, schedule.term, now)
            }
            val oneOff = schedule.courses.count { it.isOneOff }
            onLog("完成：${schedule.courses.size} 门课程（其中单周调课 $oneOff 条）")
            SyncOutcome.Success(schedule)
        } catch (e: Exception) {
            SyncOutcome.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 会话校验：直接尝试一次课表同步即可（登录包含在同步流程内） */
    private val pyLock = Any()

    private fun ensurePython() {
        if (Python.isStarted()) return
        // Widget 刷新与 App 同步可能并发到达，Chaquopy 双重 start 会抛 IllegalStateException
        synchronized(pyLock) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(context))
        }
    }

    /**
     * SDK 归一化字段：course/place/teacher/campus/weeks_text/week_day/section/weeks_arr
     */
    private fun parseBridgeJson(raw: String, account: String, term: TermSpec): CachedSchedule? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val items = root.optJSONArray("courses") ?: JSONArray()
        val courses = buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val name = item.optString("course").ifBlank { continue }
                val day = item.optString("week_day").toIntOrNull() ?: item.optInt("week_day", -1)
                if (day !in 1..7) continue
                val weeksArr = item.optJSONArray("weeks_arr") ?: JSONArray()
                val weeks = buildList {
                    for (w in 0 until weeksArr.length()) add(weeksArr.optInt(w))
                }.filter { it > 0 }
                if (weeks.isEmpty()) continue
                val (start, end) = parseSection(item.optString("section").ifBlank { "1" })
                add(
                    CourseBlock(
                        name = name,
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
        }.let { blocks ->
            // 同课程同时段条目合并周次
            val merged = LinkedHashMap<String, CourseBlock>()
            for (b in blocks) {
                val key = "${b.name}|${b.dayOfWeek}|${b.startPeriod}|${b.endPeriod}|${b.place}|${b.teacher}"
                val prev = merged[key]
                merged[key] = if (prev == null) b else prev.copy(
                    weeks = (prev.weeks + b.weeks).distinct().sorted(),
                )
            }
            merged.values.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
        }

        val student = StudentInfo(
            name = root.optString("username"),
            studentId = account,
            className = root.optString("class_name"),
        )
        return CachedSchedule(
            xnm = term.xnm,
            term = term.term,
            fetchedAt = System.currentTimeMillis(),
            student = student,
            courses = courses.mergeContiguousCourses(),
        )
    }


    /** 课程异动对比：按课名匹配，检测 新增 / 取消 / 调整（上课时间或教室变化） */
    private fun diffSchedule(old: CachedSchedule, new: CachedSchedule, now: Long): List<CourseChange> {
        fun key(c: CourseBlock) = Triple(c.dayOfWeek, c.startPeriod, c.endPeriod)
        // 对比前先连堂合并，否则升级后第一次同步会把「1-1 + 2-2」判成「2-2 被取消」
        val oldByName = old.courses.mergeContiguousCourses().groupBy { it.name }
        val newByName = new.courses.mergeContiguousCourses().groupBy { it.name }
        val out = mutableListOf<CourseChange>()
        fun dowName(d: Int) = "周${"一二三四五六日"[d - 1]}"
        fun CourseBlock.slotDesc() = "${dowName(dayOfWeek)} $startPeriod-${endPeriod}节 · ${place.ifBlank { "待定" }}"

        for ((name, newList) in newByName) {
            val oldList = oldByName[name]
            when {
                oldList == null -> out += CourseChange(
                    type = ChangeType.ADDED, course = name,
                    detail = "新增 ${newList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
                oldList.map { key(it) to it.place }.toSet() !=
                    newList.map { key(it) to it.place }.toSet() -> {
                    val o = oldList.minByOrNull { it.startPeriod }!!
                    val n = newList.minByOrNull { it.startPeriod }!!
                    out += CourseChange(
                        type = ChangeType.CHANGED, course = name,
                        detail = "${o.slotDesc()} → ${n.slotDesc()}",
                        detectedAt = now,
                    )
                }
            }
        }
        for ((name, oldList) in oldByName) {
            if (name !in newByName) {
                out += CourseChange(
                    type = ChangeType.REMOVED, course = name,
                    detail = "取消 ${oldList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
            }
        }
        // 排序：调整 > 新增 > 取消，同类按课名
        val order = mapOf(ChangeType.CHANGED to 0, ChangeType.ADDED to 1, ChangeType.REMOVED to 2)
        return out.sortedWith(compareBy({ order[it.type] ?: 3 }, { it.course }))
    }

    /** 返回教务后端类型；当前固定 urp。UI 用它决定是否显示验证码输入。 */
    fun backendOf(baseUrl: String): String = runCatching {
        ensurePython()
        Python.getInstance().getModule("schedule_bridge")
            .callAttr("backend_of", baseUrl)
            .toJava(String::class.java)
    }.getOrDefault("urp")

    /** 取一张验证码图片（JPEG 字节）。失败返回 null。 */
    fun fetchCaptcha(baseUrl: String): ByteArray? = runCatching {
        ensurePython()
        Python.getInstance().getModule("schedule_bridge")
            .callAttr("urp_captcha", baseUrl)
            .toJava(ByteArray::class.java)
    }.getOrNull()

    /** 「换一张」：重置 Python 侧会话，避免验证码与会话错配。 */
    fun resetCaptcha(baseUrl: String) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("schedule_bridge").callAttr("urp_reset", baseUrl)
        }
    }

    /** 排障：返回原始课表 JSON 片段，用于核对字段名。 */
    fun diagnose(account: String, password: String, baseUrl: String, captcha: String): String =
        runCatching {
            ensurePython()
            Python.getInstance().getModule("schedule_bridge")
                .callAttr("urp_diagnose", account, password, baseUrl, captcha)
                .toJava(String::class.java)
        }.getOrDefault("")

    /** "1-2" → (1,2)；"3" → (3,3)；"1-2,5-6" 取第一段 */
    private fun parseSection(section: String): Pair<Int, Int> {
        val first = section.split(",", "，").firstOrNull { it.isNotBlank() } ?: "1"
        val nums = Regex("""\d+""").findAll(first).toList()
        return when {
            nums.isEmpty() -> 1 to 1
            nums.size == 1 -> {
                val v = nums[0].value.toIntOrNull() ?: 1
                v to v
            }
            else -> {
                val a = nums[0].value.toIntOrNull() ?: 1
                val b = nums[1].value.toIntOrNull() ?: a
                minOf(a, b) to maxOf(a, b)
            }
        }
    }
}
