package com.schedule.rachelding.data

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.schedule.rachelding.data.local.Crypto
import com.schedule.rachelding.data.local.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 教务（URP）考试 / 成绩仓库。
 *
 * 与 [ScheduleRepository] 的分工：
 *   - 课表走「用户输验证码 → 登录 → 拉一次」，是**写**操作；
 *   - 考试与成绩是**读**操作，靠 [urp_bridge] 落在 filesDir/urp 里的 cookie 复用会话。
 *
 * 会话为什么必须落盘：Chaquopy 的解释器随进程生死，会话只存 `_SESSIONS` 字典的话，
 * 进程一重启就丢；而 URP 登录强制图形验证码，等于每次冷启动都要人盯屏幕输一次，
 * 后台轮询根本没戏。落盘之后登录一次可长期复用，直到服务端下发过期。
 *
 * 登录与抓取被拆成两步，这是「点重新读取什么都不发生」那个 bug 的根因修复：
 * 以前 needsLogin 时按钮原地重试抓取，Python 立刻抛 NEED_CAPTCHA 又原样返回，
 * 界面刷一圈回到同一屏。现在 [login] 会显式取图、带账号密码换会话、写回磁盘，
 * 成功后才轮到 [fetchExams] / [fetchScores]，失败原因全程可见。
 */
class UrpRepository(
    context: Context,
    private val settings: SettingsStore,
) {

    private val appContext = context.applicationContext
    private val cookieDir = File(appContext.filesDir, "urp")
    private val pyLock = Any()

    /** 会话可用性：true 表示磁盘里的 cookie 真能拿到受保护页面，不必再弹验证码框。 */
    data class SessionState(
        val alive: Boolean,
        val restored: Boolean = false,
        val reason: String = "",
    )

    /** 登录结果：三种结局必须分开，UI 才知道该弹图、报错、还是刷新数据 */
    sealed interface LoginOutcome {
        data object Ok : LoginOutcome
        /** 服务端要求输入图形验证码，[image] 是 JPEG 字节 */
        data class NeedsCaptcha(val image: ByteArray?) : LoginOutcome
        data class Failed(val message: String) : LoginOutcome
    }

    /** 一条考试安排 */
    data class ExamItem(
        val course: String,
        /** 原始时间文本，如「2026-01-08 09:00-11:00」 */
        val timeText: String,
        val place: String,
        val seat: String,
        val name: String,
        val teacher: String,
        /** 毫秒时间戳；0 表示解析不出 */
        val startAt: Long,
    )

    /** 一条成绩 */
    data class ScoreItem(
        val course: String,
        val score: String,
        val credit: String,
        val gpa: String,
        val nature: String,
        val teacher: String,
        val term: String,
        val code: String,
    )

    /** 抓取结果统一封装：带 note 便于把「未登录 / 未发布 / 已解析到 N 条」区分开 */
    data class Result<T>(
        val items: List<T>,
        val note: String = "",
        val fetchedAt: Long = 0L,
        val needsLogin: Boolean = false,
    )

    /** 一间空闲教室 */
    data class FreeRoom(
        val classroom: String,
        val seats: String,
        val floor: String,
    )

    /** 一栋楼及其空闲教室 */
    data class FreeBuilding(
        val no: String,
        val name: String,
        val rooms: List<FreeRoom>,
    )

    /**
     * 教学楼坐标（只有编号与名字，不含教室）。
     *
     * ★ 懒加载的第一步：切校区时只拿这张表（约 70ms / 2KB），用户点开某栋再查教室。
     *   编号必须来自服务端（[fetchFreeClassroomBuildings]），不能自己拼：
     *   实测非法楼栋号与「该栋真的没有空闲教室」返回完全相同的 41B 空数组，事后无法区分。
     */
    data class FreeBuildingRef(val no: String, val name: String)

    // ── 会话 ─────────────────────────────────────────────────────────────

    private fun ensurePython() {
        if (Python.isStarted()) return
        synchronized(pyLock) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
        }
    }

    /**
     * 进程内是否已经把 cookie 目录注入过 Python 侧。
     *
     * 注入只需要一次：_COOKIE_DIR 是模块级全局量，重复 callAttr 只是白跑一次跨语言调用
     * （每次抓取都跑一遍，等于给骨架屏再叠一层固定开销）。
     */
    @Volatile
    private var storageConfigured = false

    /** 最近一次「探活成功」的时间戳（elapsedRealtime）；0 表示当前没有可用缓存。 */
    @Volatile
    private var probeOkAt = 0L

    private companion object {
        /**
         * 探活结果缓存有效期。
         *
         * ★ 只缓存 OK：NEED_LOGIN / ERROR 一律不缓存。否则用户输完验证码登录成功后，
         *   20 秒内探活仍返回旧的 NEED_LOGIN，会反复弹验证码形成死循环。
         * ★ 会话在 20 秒内过期也不怕：缓存说 OK 就继续抓，抓取自己会判出 needsLogin。
         */
        private const val PROBE_TTL_MS = 20_000L
    }

    /**
     * 启动时注入 cookie 目录。必须早于任何 Python 调用，
     * 否则 urp_bridge 里 `_COOKIE_DIR` 还是 None，会话不会落盘。
     * 进程内幂等；失败不置标记，下次调用会重试。
     */
    fun configureStorage() {
        if (storageConfigured) return
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("configure", cookieDir.absolutePath)
            storageConfigured = true
        }
    }

    /**
     * 磁盘上是否已有教务登录 cookie。
     *
     * 用来判断"要不要排心跳任务"：从没登录过就没必要定时去打教务，
     * 那样只会白耗流量、还可能触发风控。
     */
    /** 用当前会话直接抓某个教务页面 HTML（供 WebView 渲染）。 */
    suspend fun fetchHtml(url: String): String = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("fetch_url_html", url, "")
                .toJava(String::class.java)
        }.getOrDefault("")
    }

    /** 导出教务 cookie（JSON 数组），给 WebView 打开受保护页面用。 */
    suspend fun cookiesJson(): String = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("cookies_json", "")
                .toJava(String::class.java)
        }.getOrDefault("[]")
    }

    fun hasCookies(): Boolean = runCatching {
        val dir = cookieDir
        dir.isDirectory && (dir.listFiles()?.any { it.length() > 0 } == true)
    }.getOrDefault(false)

    /**
     * 给会话续命。
     *
     * Spring Security 的 session 按「最后访问时间 + 超时」算过期，
     * 所以在超时前访问一次受保护页面，就能把有效期往后推。
     * 这样定时轮询（比如查成绩）不需要重新登录，也就绕开了图形验证码。
     *
     * 与 [sessionState] 的区别：
     *   · sessionState：只是"问一句还活着吗"，失败时可能会清 cookie；
     *   · heartbeat：成功时会把 cookie 重新落盘，尽量延长寿命；
     *     失败时**保留** cookie，避免一次网络抖动就逼用户重新登录。
     */
    suspend fun heartbeat(): SessionState = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("heartbeat", "")
                .toJava(String::class.java)
            val obj = JSONObject(raw)
            SessionState(
                alive = obj.optBoolean("alive", false),
                restored = obj.optBoolean("refreshed", false),
                reason = obj.optString("reason"),
            )
        }.getOrElse { SessionState(false, false, it.message ?: "心跳失败") }
    }

    /** 探测会话是否仍有效。probe=true 会真的请求一次受保护页面。 */
    suspend fun sessionState(probe: Boolean = true): SessionState = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("restore_session", "", probe)
                .toJava(String::class.java)
            val obj = JSONObject(raw)
            SessionState(
                alive = obj.optBoolean("alive", false),
                restored = obj.optBoolean("restored", false),
                reason = obj.optString("reason"),
            )
        }.getOrElse { SessionState(false, false, it.message ?: "会话探测失败") }
    }

    /** 丢弃本地会话（成绩/考试页里的「重新登录」按钮用） */
    suspend fun discardSession() = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val mod = Python.getInstance().getModule("urp_bridge")
            mod.callAttr("discard_cookies", "")
            mod.callAttr("reset_session", "")
        }
        Unit
    }

    /**
     * 最近一次登录尝试的原始结果（JSON）。
     *
     * 登录失败时把这段写进日志，能直接看出是验证码错、密码错，
     * 还是服务端把登录页又返回了一遍。
     */
    suspend fun lastLoginLog(): String = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("last_login_log")
                .toJava(String::class.java)
        }.getOrDefault("")
    }

    /** 取一张验证码图（会新建会话，因此必须与随后的 [login] 成对使用） */
    suspend fun fetchCaptcha(): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("fetch_captcha", "")
                .toJava(ByteArray::class.java)
        }.getOrNull()
    }

    /** 「换一张」：作废旧会话再取新图，避免验证码与会话错配 */
    suspend fun refreshCaptcha(): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge").callAttr("reset_session", "")
        }
        fetchCaptcha()
    }

    /**
     * 用本地已存的账号密码登录。
     *
     * [captcha] 为空时先取图并返回 [LoginOutcome.NeedsCaptcha]，
     * 用户填完再带 captcha 调一次。密码由 Android Keystore 解密后仅在本进程内传给 Python，
     * 不落任何明文文件。账号没存过时返回 Failed，由 UI 引导去登录页。
     */
    suspend fun login(captcha: String? = null): LoginOutcome = withContext(Dispatchers.IO) {
        val s = settings.first()
        val account = s.account.trim()
        if (account.isBlank() || s.passwordEnc.isBlank()) {
            return@withContext LoginOutcome.Failed("尚未在 App 里登录过教务系统，请先到「我的」里登录")
        }
        val password = runCatching { Crypto.decrypt(s.passwordEnc) }.getOrNull()
            ?: return@withContext LoginOutcome.Failed("本地密码解密失败，请重新登录")

        if (captcha.isNullOrBlank()) {
            val image = fetchCaptcha()
            if (image == null || image.isEmpty()) {
                return@withContext LoginOutcome.Failed("验证码获取失败，请检查网络或教务系统地址")
            }
            return@withContext LoginOutcome.NeedsCaptcha(image)
        }

        runCatching {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr("login", "", account, password, captcha.trim())
                .toJava(String::class.java)
        }.map {
            // login() 成功后 cookie 已经在 Python 侧落盘（见 urp_bridge.login 里的 _save_cookies）
            invalidateProbeCache()      // 双保险：登录成功就清掉探活缓存，下次一定真的去探
            LoginOutcome.Ok
        }.getOrElse { e ->
            val msg = e.message.orEmpty()
            when {
                msg.contains("badCaptcha") || msg.contains("验证码错误") ->
                    LoginOutcome.Failed("验证码错误，请重新输入")
                msg.contains("badCredentials") || msg.contains("学号或密码错误") ->
                    LoginOutcome.Failed("学号或密码错误，请到「我的」里重新登录")
                msg.contains("NEED_CAPTCHA") -> LoginOutcome.NeedsCaptcha(fetchCaptcha())
                else -> LoginOutcome.Failed(msg.ifBlank { "登录失败" })
            }
        }
    }


    // ── 自动登录（供后台轮询使用）────────────────────────────────────────

    /** 自动登录的详细结果，供日志与状态面板展示。 */
    data class AutoLoginResult(
        val ok: Boolean,
        /** 耗时（ms） */
        val ms: Long = 0L,
        /** 试了几次验证码 */
        val attempts: Int = 0,
        /** 最后用的验证码（打码显示用） */
        val guess: String = "",
        val confidence: Double = 0.0,
        /** 失败原因 */
        val reason: String = "",
        /** 每次尝试的轨迹，形如 ["3cy4/0.90→ok"] */
        val trail: List<String> = emptyList(),
    )

    /**
     * 取出解密后的密码。**仅供后台自动登录在进程内使用**，不落盘、不记日志。
     * 没存过密码时返回 null。
     */
    suspend fun decryptPassword(): String? = withContext(Dispatchers.IO) {
        val s = settings.first()
        if (s.passwordEnc.isBlank()) return@withContext null
        runCatching { Crypto.decrypt(s.passwordEnc) }.getOrNull()
    }

    /**
     * 全自动登录：验证码交给 captcha_ocr 识别，失败自动换图重试。
     *
     * 与 [login] 的区别：
     *   [login]     需要调用方提供 captcha，界面弹图让人填。
     *   [loginAuto] 自己取图、自己识别、自己提交，全程无人值守。
     *
     * 实现放在 Python 侧（urp_bridge.login_auto）：因为取图 → 识别 → 提交
     * 三步必须共用同一个 session，跨 Chaquopy 边界来回传 session 对象不可行。
     *
     * 返回 [AutoLoginResult]，带上耗时、尝试次数、每次用的验证码，
     * 这样日志里能看出「什么时候登录成功的、试了几次、认码准不准」。
     */
    suspend fun loginAuto(maxTry: Int = 5): AutoLoginResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val s = settings.first()
        val account = s.account.trim()
        if (account.isBlank() || s.passwordEnc.isBlank()) {
            return@withContext AutoLoginResult(
                ok = false, reason = "未保存账号密码",
                ms = System.currentTimeMillis() - t0,
            )
        }
        val password = runCatching { Crypto.decrypt(s.passwordEnc) }.getOrNull()
            ?: return@withContext AutoLoginResult(
                ok = false, reason = "密码解密失败",
                ms = System.currentTimeMillis() - t0,
            )

        runCatching {
            ensurePython()
            // Python 侧返回 JSON 字符串，Kotlin 用 JSONObject 解析。
            // 不走 PyObject→Map 的转换：那条路会得到 Map<PyObject, PyObject>，
            // 键不是 String，取不到值。
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("login_auto_json", "", account, password, maxTry, 0.0)
                .toJava(String::class.java)
            val o = JSONObject(raw)

            val ok = o.optBoolean("ok", false)
            val trail = mutableListOf<String>()
            var lastGuess = ""
            var lastConf = 0.0

            val guesses = o.optJSONArray("guesses")
            if (guesses != null) {
                for (i in 0 until guesses.length()) {
                    val g = guesses.optJSONObject(i) ?: continue
                    val guess = g.optString("guess")
                    val conf = g.optDouble("confidence", 0.0)
                    val result = g.optString("result")
                    if (guess.isNotBlank()) {
                        lastGuess = guess
                        lastConf = conf
                    }
                    val mark = when {
                        result == "trying" -> "提交中"
                        result.contains("验证码") -> "码错"
                        result.contains("密码") -> "密码错"
                        result == "ocr_fail" -> "认不出"
                        result == "ok" -> "成功"
                        else -> result.ifBlank { "失败" }
                    }
                    trail += "${guess.ifBlank { "\u2014" }}/${"%.2f".format(conf)}\u2192$mark"
                }
            }

            AutoLoginResult(
                ok = ok,
                ms = System.currentTimeMillis() - t0,
                attempts = o.optInt("attempts", trail.size),
                guess = lastGuess,
                confidence = lastConf,
                reason = o.optString("reason"),
                trail = trail,
            )
        }.getOrElse { e ->
            AutoLoginResult(
                ok = false,
                reason = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}",
                ms = System.currentTimeMillis() - t0,
            )
        }
    }

    /** 读取 OCR 服务的健康与性能状态（供「服务器」分类页）。 */
    suspend fun ocrStatus(): OcrStatus = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("ocr_status_json")
                .toJava(String::class.java)
            val o = JSONObject(raw)
            OcrStatus(
                ok = o.optBoolean("ok", false),
                reachable = o.optBoolean("reachable", false),
                healthOk = o.optBoolean("healthOk", false),
                pool = o.optString("pool"),
                sessions = o.optInt("sessions", -1),
                samples = o.optInt("samples", -1),
                healthMs = o.optLong("healthMs", -1L),
                healthErr = o.optString("healthErr"),

                ok4 = o.optInt("ok4", -1),
                ok4Rate = o.optDouble("ok4Rate", -1.0),
                totalSamples = o.optInt("totalSamples", -1),
                autoAccuracy = o.optDouble("autoAccuracy", -1.0),
                autoLabeled = o.optInt("autoLabeled", -1),
                manualAccuracy = o.optDouble("manualAccuracy", -1.0),
                manualLabeled = o.optInt("manualLabeled", -1),
                samplesToday = o.optInt("samplesToday", -1),
                statsMs = o.optLong("statsMs", -1L),
                statsErr = o.optString("statsErr"),

                cpuPercent = o.optDoubleOrNull("cpuPercent"),
                cpuLimitPercent = o.optDoubleOrNull("cpuLimitPercent"),
                memUsedMb = o.optDoubleOrNull("memUsedMb"),
                memLimitMb = o.optDoubleOrNull("memLimitMb"),
                diskUsedMb = o.optDoubleOrNull("diskUsedMb"),
                diskLimitMb = o.optDoubleOrNull("diskLimitMb"),
                netDownMb = o.optDoubleOrNull("netDownMb"),
                netUpMb = o.optDoubleOrNull("netUpMb"),
                uptimeSeconds = o.optDoubleOrNull("uptimeSeconds"),
                perfAvailable = o.optBoolean("perfAvailable", false),
                perfErr = o.optString("perfErr"),

                base = o.optString("base"),
                tokenMasked = o.optString("tokenMasked"),
                timeout = o.optInt("timeout", 0),
                minConf = o.optDouble("minConf", 0.0),
                enabled = o.optBoolean("enabled", false),
                serverTime = o.optString("serverTime"),
                version = o.optString("version"),
            )
        }.getOrElse { OcrStatus(error = it.shortMsg()) }
    }

    /**
     * OCR 服务状态。
     *
     * 性能字段（cpuPercent / memUsedMb / diskUsedMb / netDownMb / uptimeSeconds）
     * 为 null 表示服务端还没有 /metrics 接口，界面显示「待接入」。
     * 一旦服务端补上，这里不需要改，值会自动出现。
     */
    data class OcrStatus(
        val ok: Boolean = false,
        val reachable: Boolean = false,
        val healthOk: Boolean = false,
        val pool: String = "",
        val sessions: Int = -1,
        val samples: Int = -1,
        val healthMs: Long = -1L,
        val healthErr: String = "",

        val ok4: Int = -1,
        val ok4Rate: Double = -1.0,
        val totalSamples: Int = -1,
        val autoAccuracy: Double = -1.0,
        val autoLabeled: Int = -1,
        val manualAccuracy: Double = -1.0,
        val manualLabeled: Int = -1,
        val samplesToday: Int = -1,
        val statsMs: Long = -1L,
        val statsErr: String = "",

        val cpuPercent: Double? = null,
        val cpuLimitPercent: Double? = null,
        val memUsedMb: Double? = null,
        val memLimitMb: Double? = null,
        val diskUsedMb: Double? = null,
        val diskLimitMb: Double? = null,
        val netDownMb: Double? = null,
        val netUpMb: Double? = null,
        val uptimeSeconds: Double? = null,
        val perfAvailable: Boolean = false,
        val perfErr: String = "",

        val base: String = "",
        val tokenMasked: String = "",
        val timeout: Int = 0,
        val minConf: Double = 0.0,
        val enabled: Boolean = false,
        val serverTime: String = "",
        /** 服务端版本号，来自 /metrics 的 version 字段 */
        val version: String = "",
        val error: String = "",
    )

    /**
     * 探测教务服务器，返回**实测**的分段延迟。
     *
     * 只打一个取图请求，不消耗验证码、不碰账号。
     */
    suspend fun probeServerDetail(): ServerProbe = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("probe_server_json", "")
                .toJava(String::class.java)
            val o = JSONObject(raw)
            ServerProbe(
                ok = o.optBoolean("ok", false),
                totalMs = o.optLong("ms", -1L),
                dnsMs = o.optLong("dnsMs", -1L),
                tcpMs = o.optLong("tcpMs", -1L),
                tlsMs = o.optLong("tlsMs", -1L),
                ttfbMs = o.optLong("ttfbMs", -1L),
                status = o.optInt("status", 0),
                bytes = o.optLong("bytes", 0L),
                server = o.optString("server"),
                contentType = o.optString("ctype"),
                hops = o.optInt("hops", 0),
                base = o.optString("base"),
                error = o.optString("error"),
            )
        }.getOrElse { ServerProbe(error = it.shortMsg()) }
    }

    /** 读取当前生效的服务器与 OCR 配置（供「服务器配置」页展示）。 */
    suspend fun serverConfig(): ServerConfig = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("server_config_json", "")
                .toJava(String::class.java)
            val o = JSONObject(raw)
            ServerConfig(
                urpBase = o.optString("urpBase"),
                urpCaptcha = o.optString("urpCaptcha"),
                urpLogin = o.optString("urpLogin"),
                urpScore = o.optString("urpScore"),
                urpSchedule = o.optString("urpSchedule"),
                ocrBase = o.optString("ocrBase"),
                ocrTokenMasked = o.optString("ocrTokenMasked"),
                ocrEnabled = o.optBoolean("ocrEnabled", false),
                ocrAvailable = o.optBoolean("ocrAvailable", false),
                ocrTimeout = o.optInt("ocrTimeout", 0),
                ocrMinConf = o.optDouble("ocrMinConf", 0.0),
                ocrLastError = o.optString("ocrLastError"),
                pythonVersion = o.optString("python"),
                cookieDir = o.optString("cookieDir"),
                hasCookies = o.optBoolean("hasCookies", false),
                ttlMinutes = o.optInt("ttlMinutes", 60),
                timezone = o.optString("timezone"),
                utcOffset = o.optString("utcOffset"),
                nowLocal = o.optString("nowLocal"),
                nowUtc = o.optString("nowUtc"),
                error = o.optString("error"),
            )
        }.getOrElse { ServerConfig(error = it.shortMsg()) }
    }

    /** 教务服务器实测数据。 */
    data class ServerProbe(
        val ok: Boolean = false,
        val totalMs: Long = -1L,
        val dnsMs: Long = -1L,
        val tcpMs: Long = -1L,
        val tlsMs: Long = -1L,
        val ttfbMs: Long = -1L,
        val status: Int = 0,
        val bytes: Long = 0L,
        val server: String = "",
        val contentType: String = "",
        val hops: Int = 0,
        val base: String = "",
        val error: String = "",
    )

    /** 当前生效的服务器 / OCR 配置。 */
    data class ServerConfig(
        val urpBase: String = "",
        val urpCaptcha: String = "",
        val urpLogin: String = "",
        val urpScore: String = "",
        val urpSchedule: String = "",
        val ocrBase: String = "",
        val ocrTokenMasked: String = "",
        val ocrEnabled: Boolean = false,
        val ocrAvailable: Boolean = false,
        val ocrTimeout: Int = 0,
        val ocrMinConf: Double = 0.0,
        val ocrLastError: String = "",
        val pythonVersion: String = "",
        val cookieDir: String = "",
        val hasCookies: Boolean = false,
        val ttlMinutes: Int = 60,
        val timezone: String = "",
        val utcOffset: String = "",
        val nowLocal: String = "",
        val nowUtc: String = "",
        val error: String = "",
    )

    /**
     * 探测教务服务器可达性与延迟，供「服务器状态」面板展示。
     *
     * 返回 (可达, 毫秒)；不可达时毫秒为 -1。
     */
    suspend fun probeServer(): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("probe_server_json", "")
                .toJava(String::class.java)
            val o = JSONObject(raw)
            o.optBoolean("ok", false) to o.optLong("ms", -1L)
        }.getOrElse { false to -1L }
    }

    // ── 考试 ─────────────────────────────────────────────────────────────
    suspend fun fetchExams(): Result<ExamItem> = withContext(Dispatchers.IO) {
        val raw = callPage("fetch_exams")
            ?: return@withContext Result(emptyList(), note = "需要登录教务系统", needsLogin = true)
        runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val course = o.optString("course").trim()
                    if (course.isBlank()) continue
                    add(
                        ExamItem(
                            course = course,
                            timeText = o.optString("time_text").trim(),
                            place = o.optString("place").trim(),
                            seat = o.optString("seat").trim(),
                            name = o.optString("name").trim(),
                            teacher = o.optString("teacher").trim(),
                            startAt = o.optLong("start_at", 0L),
                        )
                    )
                }
            }
            Result(
                items = list,
                note = obj.optString("note"),
                fetchedAt = obj.optLong("fetched_at", 0L),
            )
        }.getOrElse { Result(emptyList(), note = it.message ?: "考试数据解析失败") }
    }

    // ── 成绩 ─────────────────────────────────────────────────────────────

    suspend fun fetchScores(): Result<ScoreItem> = withContext(Dispatchers.IO) {
        val raw = callPage("fetch_scores")
            ?: return@withContext Result(emptyList(), note = "需要登录教务系统", needsLogin = true)
        runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val course = o.optString("course").trim()
                    if (course.isBlank()) continue
                    add(
                        ScoreItem(
                            course = course,
                            score = o.optString("score").trim(),
                            credit = o.optString("credit").trim(),
                            gpa = o.optString("gpa").trim(),
                            nature = o.optString("nature").trim(),
                            teacher = o.optString("teacher").trim(),
                            term = o.optString("term").trim(),
                            code = o.optString("code").trim(),
                        )
                    )
                }
            }
            Result(
                items = list,
                note = obj.optString("note"),
                fetchedAt = obj.optLong("fetched_at", 0L),
            )
        }.getOrElse { Result(emptyList(), note = it.message ?: "成绩数据解析失败") }
    }

    // ── 空闲教室 ─────────────────────────────────────────────────────────

    /**
     * 轻量探活的三种结论。
     *
     * ★ 为什么要分三种而不是 Boolean：旧版 `Boolean` 把「网络错误/超时」也算成
     *   `false`，调用方一律当「会话失效」去弹验证码框 —— 明明是教务连不上，
     *   用户却被要求输验证码，输完还是失败。现在只有明确被重定向到登录页
     *   才算 [NEED_LOGIN]，其余错误一律 [ERROR]：让抓取自己失败、走重试卡。
     */
    enum class ProbeState {
        /** 会话可用，可以放心去抓 */
        OK,

        /** 被重定向到登录页 / 返回登录页 HTML：会话真的失效了，该弹验证码 */
        NEED_LOGIN,

        /** 探活本身出错（网络、超时、Python 异常、返回不是 JSON）：结论未知 */
        ERROR,
    }

    /**
     * 轻量探活：3 秒内判断会话是否可用，避免为了弹验证码白等十几秒。
     *
     * Python 侧 [urp_bridge.free_classroom_probe] 只 GET 一次空闲教室首页
     * （timeout=3），靠「有没有被打回登录页」判断会话死活：不取数据、不切校区、
     * 不解析 JSON，所以它比 [fetchFreeClassroom] 便宜一个数量级。
     *
     * ★ 探活自身异常（Python 没起来、返回不是 JSON、调用超时）返回 [ProbeState.ERROR]，
     *   调用方按「结论未知，继续抓」处理：探活只是优化项，绝不能因为探活失败就误弹验证码框。
     *
     * ★ 20 秒内复用上一次的 OK：连点筛选会每次都来一发 3 秒探活，纯属白等。
     *   只缓存 OK —— NEED_LOGIN / ERROR 绝不缓存（见 [PROBE_TTL_MS] 的说明）。
     *   [force] = true 时跳过缓存，强制真的去探。
     */
    suspend fun probeFreeClassroom(force: Boolean = false): ProbeState = withContext(Dispatchers.IO) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && probeOkAt > 0L && now - probeOkAt < PROBE_TTL_MS) {
            return@withContext ProbeState.OK          // 20 秒内复用上次的成功结论
        }
        runCatching { configureStorage() }
        val state = try {
            ensurePython()
            val raw = Python.getInstance().getModule("urp_bridge")
                .callAttr("free_classroom_probe", "")
                .toJava(String::class.java)
            when (JSONObject(raw.orEmpty()).optString("state").lowercase()) {
                "ok" -> ProbeState.OK
                "need_login" -> ProbeState.NEED_LOGIN
                else -> ProbeState.ERROR
            }
        } catch (e: Exception) {
            ProbeState.ERROR
        }
        // 只缓存 OK；失败一律清空，绝不缓存（否则会拿旧的 NEED_LOGIN 反复弹验证码）
        probeOkAt = if (state == ProbeState.OK) now else 0L
        state
    }

    /** 登录成功后清空探活缓存，确保下一次一定真的去探（与「只缓存 OK」互为双保险）。 */
    fun invalidateProbeCache() {
        probeOkAt = 0L
    }

    /**
     * 查某校区、某节次、某天的空闲教室。
     *
     * 校区必须由 Python 侧先 POST 进会话再 GET（GET 的 xqh 参数实测无效，
     * 页面前端只传 dayplus）。[sections] 形如 "1,2" 或 "1,2,3,4"；
     * [dayplus] 0=今天 1=明天 2=后天。会话失效时返回 needsLogin，由 UI 弹验证码。
     *
     * [buildingNo] 非空时只查这一栋：Python 侧把 POST 的 position 改成
     * 「校区号_楼栋号」，实测 188~246ms / 1.9~5KB（全量是 966ms 起）。
     * 该栋没有空闲教室时返回空列表而不是失败 —— UI 显示「该楼栋当前没有空闲教室」。
     */
    suspend fun fetchFreeClassroom(
        campusNo: String,
        campusName: String,
        sections: String,
        dayplus: Int,
        needSwitch: Boolean = true,
        buildingNo: String = "",
    ): Result<FreeBuilding> = withContext(Dispatchers.IO) {
        // 确保 cookie 落盘目录已注入（启动时那次注入在后台线程，可能未就绪）；
        // 取到数据后会把登录会话写回磁盘，供成绩/考试/重启复用。
        runCatching { configureStorage() }
        val raw = try {
            ensurePython()
            Python.getInstance().getModule("urp_bridge")
                .callAttr(
                    "free_classroom_fetch", "", campusNo, campusName, sections, dayplus,
                    needSwitch, buildingNo,
                )
                .toJava(String::class.java)
        } catch (e: Exception) {
            // Chaquopy 把 Python 的 RuntimeError 包成 PyException，message 就是
            // "NEED_CAPTCHA"（有时会带上 traceback 前缀），所以只能 contains、不能判等；
            // 这里也不能再降级成「普通失败」，否则会话失效会被吞成网络错误。
            val msg = e.message.orEmpty()
            if (msg.contains("NEED_CAPTCHA", ignoreCase = true)) null else throw e
        }
        if (raw.isNullOrBlank()) {
            return@withContext Result(emptyList(), note = "需要登录教务系统", needsLogin = true)
        }
        runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("spareroomObjList") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val b = arr.optJSONObject(i) ?: continue
                    val rArr = b.optJSONArray("claroom") ?: JSONArray()
                    val rooms = buildList {
                        for (j in 0 until rArr.length()) {
                            val r = rArr.optJSONObject(j) ?: continue
                            add(
                                FreeRoom(
                                    classroom = r.optString("classroom").trim(),
                                    seats = r.optString("classNumberOfSeats").trim(),
                                    floor = r.optString("szlc").trim(),
                                )
                            )
                        }
                    }
                    if (rooms.isNotEmpty()) {
                        add(
                            FreeBuilding(
                                no = b.optString("acmcBuilding").trim(),
                                name = b.optString("acmcBuildingName").trim(),
                                rooms = rooms,
                            )
                        )
                    }
                }
            }
            Result(
                items = list,
                note = obj.optString("curxqm"),
                fetchedAt = System.currentTimeMillis(),
            )
        }.getOrElse { Result(emptyList(), note = it.message ?: "空闲教室数据解析失败") }
    }

    /**
     * 取某校区的教学楼列表（不含教室，约 70ms / 2KB）。
     *
     * Python 侧 [urp_bridge.free_classroom_buildings] 走
     * `GET .../queryCodeTeaBuildingList?xqh=<校区号>`，**不需要先 POST 切校区**
     * （xqh 在这个接口上直接生效），所以切校区先调它、点开某栋再调
     * [fetchFreeClassroom] 只查那一栋。
     *
     * 失败（会话失效、网络、返回不是 JSON）一律返回空表：调用方据此回落
     * 「直接拉全量」的老路径，而不是把用户丢在一个空列表上。
     */
    suspend fun fetchFreeClassroomBuildings(campusNo: String): List<FreeBuildingRef> =
        withContext(Dispatchers.IO) {
            runCatching { configureStorage() }
            try {
                ensurePython()
                val raw = Python.getInstance().getModule("urp_bridge")
                    .callAttr("free_classroom_buildings", "", campusNo)
                    .toJava(String::class.java)
                val obj = JSONObject(raw.orEmpty())
                if (!obj.optBoolean("ok")) return@withContext emptyList()
                val arr = obj.optJSONArray("buildings") ?: return@withContext emptyList()
                buildList<FreeBuildingRef> {
                    for (i in 0 until arr.length()) {
                        val b = arr.optJSONObject(i) ?: continue
                        val no = b.optString("no").trim()
                        if (no.isBlank()) continue
                        add(FreeBuildingRef(no = no, name = b.optString("name").trim()))
                    }
                }
            } catch (e: Exception) {
                emptyList()
            }
        }

    /**
     * 统一调 Python 页面抓取。
     *
     * 返回 null 表示「会话不可用，需要用户重新过验证码」，由 UI 决定弹登录还是提示。
     * 其它异常原样抛出，让上层能把真实原因（HTTP 码、菜单没找到）显示出来。
     */
    private fun callPage(func: String): String? {
        ensurePython()
        return try {
            Python.getInstance().getModule("urp_bridge")
                .callAttr(func, "")
                .toJava(String::class.java)
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            // Python 侧在「会话被重定向回登录页」时会抛 NEED_CAPTCHA。
            // 返回 null 让 UI 走「需要登录」分支弹验证码，而不是把
            // 「没登录」显示成「没成绩」。
            if (msg.contains("NEED_CAPTCHA")) null else throw e
        }
    }

    /**
     * 从 Chaquopy 返回的 Map 里安全取布尔值。
     *
     * ── 为什么需要这个 ────────────────────────────────────────────────
     * `callAttr` 返回的是 `PyObject`，转成 Map 后每个 value 的静态类型
     * 仍是 `PyObject?`（或 `Any?`），直接写 `r["ok"] == true` 编译不过：
     *
     *     Operator '==' cannot be applied to 'PyObject?' and 'Boolean'
     *
     * 这里统一做三种情况的兼容：
     *   · 真正的 Kotlin Boolean（Chaquopy 已经转好的）
     *   · PyObject 包着 True/False
     *   · 字符串 "true"/"True"
     * 其它一律当 false，不抛异常。
     */
    private fun asBool(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        is Number -> v.toInt() != 0
        else -> {
            // PyObject：先试 toBoolean，再退化到字符串比较
            val s = v.toString()
            s.equals("True", ignoreCase = true) || s.equals("true", ignoreCase = true)
        }
    }

    /**
     * 从转换好的 Map 里按 String 键取值。
     *
     * 直接写 `r["ok"]` 在 Kotlin 里会报
     *   "type parameter K must be mentioned in input types"
     * —— 因为 asBool 的形参是 Any?，编译器推不出下标表达式的键类型。
     * 包一层显式声明 `Map<String, Any?>.pick(...)` 就稳了。
     */
    private fun Map<String, Any?>.pick(key: String): Any? = this[key]

    private fun Map<String, Any?>.str(key: String): String =
        (this[key] as? String).orEmpty()

    private fun Map<String, Any?>.int(key: String, def: Int = -1): Int =
        (this[key] as? Number)?.toInt() ?: def

    private fun Map<String, Any?>.long(key: String, def: Long = -1L): Long =
        (this[key] as? Number)?.toLong() ?: def

    private fun Map<String, Any?>.dbl(key: String): Double? =
        (this[key] as? Number)?.toDouble()

    private fun Map<String, Any?>.boolOf(key: String): Boolean = asBool(this[key])

    /**
     * 取可空 Double。
     *
     * JSONObject.optDouble 在字段缺失时返回 NaN（而不是 null），
     * 但界面要用 null 区分「服务端没提供」和「值是 0」。
     */
    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    /** 异常压成一行，够定位又不撑爆界面。 */
    private fun Throwable.shortMsg(): String {
        val msg = (message ?: "").lineSequence().firstOrNull()?.trim().orEmpty()
        return if (msg.isBlank()) javaClass.simpleName
               else "${javaClass.simpleName}: ${msg.take(140)}"
    }
}
