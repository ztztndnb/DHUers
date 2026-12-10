package com.schedule.rachelding.data.dhu

import android.content.Context
import com.schedule.rachelding.data.TermCalculator
import com.schedule.rachelding.data.TermSpec
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.local.DHU_BASE_URL
import com.schedule.rachelding.data.local.SettingsStore
import com.schedule.rachelding.data.local.isDhuBaseUrl
import com.schedule.rachelding.data.model.CachedSchedule
import com.schedule.rachelding.data.model.StudentInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed interface DhuResult<out T> {
    data class Ok<T>(val data: T) : DhuResult<T>
    data object NeedsLogin : DhuResult<Nothing>
    data class Error(val message: String) : DhuResult<Nothing>
}

data class DhuFetchedSchedule(
    val schedule: CachedSchedule,
    val unscheduled: List<DhuUnscheduledCourse>,
)

/**
 * 东华大学本科教务仓库（纯 Kotlin + OkHttp，不依赖 Chaquopy Python）。
 *
 * 会话由 WebView 完成 CAS 认证后交由 verifyAndSaveSession() 验活并加密落盘，
 * 所有接口均禁用自动重定向以便第一时间识别跳往 CAS 的会话失效信号。
 */
class DhuRepository private constructor(
    private val baseUrlProvider: suspend () -> String,
    private val storage: DhuSessionStorage,
    private val client: OkHttpClient,
) {
    constructor(context: Context, settings: SettingsStore) : this(
        baseUrlProvider = {
            // 当用户将教务地址配置为东华域时复用该配置，否则回落至东华官方默认入口
            val configured = settings.first().baseUrl.trim()
            if (isDhuBaseUrl(configured)) configured else DHU_BASE_URL
        },
        storage = FileDhuSessionStore(context),
        client = defaultClient(),
    )

    fun hasSession(): Boolean = storage.load() != null

    fun cachedSession(): DhuSession? = storage.load()

    fun clearSession() = storage.clear()

    suspend fun verifyAndSaveSession(cookieHeader: String): DhuResult<DhuSession> = withContext(Dispatchers.IO) {
        // 去除控制换行符，避免 OkHttp 校验请求头时抛错并将 Cookie 片段带入异常信息
        val cleanCookie = cookieHeader.replace("\r", "").replace("\n", "").trim()
        if (cleanCookie.isEmpty()) return@withContext DhuResult.NeedsLogin
        try {
            val probe = getText("/micro/checkStudentTypes", cleanCookie, expectJson = true)
            when (probe) {
                is DhuResult.NeedsLogin -> return@withContext DhuResult.NeedsLogin
                is DhuResult.Error -> return@withContext probe
                is DhuResult.Ok -> {
                    val ok = try {
                        JSONObject(probe.data).optBoolean("success", false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (!ok) return@withContext DhuResult.NeedsLogin
                }
            }

            val page = getText("/StudentCourseTable/toPage", cleanCookie, expectJson = false)
            when (page) {
                is DhuResult.NeedsLogin -> DhuResult.NeedsLogin
                is DhuResult.Error -> page
                is DhuResult.Ok -> {
                    val identity = DhuScheduleParser.parseStudentIdentityFromHtml(page.data)
                    if (identity == null) {
                        if (looksLikeCasLoginHtml(page.data)) {
                            return@withContext DhuResult.NeedsLogin
                        }
                        return@withContext DhuResult.Error("已登录教务，但未解析到学号信息")
                    }
                    val session = DhuSession(
                        cookieHeader = cleanCookie,
                        studentCode = identity.studentCode,
                        studentName = identity.studentName,
                        savedAt = System.currentTimeMillis(),
                    )
                    storage.save(session)
                    DhuResult.Ok(session)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DhuResult.Error(e.message ?: "会话验证失败")
        }
    }

    suspend fun fetchSchedule(
        requested: TermSpec? = null,
        onLog: (String) -> Unit = {},
    ): DhuResult<DhuFetchedSchedule> = withContext(Dispatchers.IO) {
        val session = storage.load() ?: return@withContext DhuResult.NeedsLogin
        try {
            onLog("正在获取东华学期列表…")
            val semRes = postForm(
                path = "/common/semesterSS",
                cookie = session.cookieHeader,
                fields = mapOf("ordered" to "true", "sortType" to "desc"),
                expectJson = true,
            )
            val semesters = when (semRes) {
                is DhuResult.NeedsLogin -> return@withContext DhuResult.NeedsLogin
                is DhuResult.Error -> return@withContext semRes
                is DhuResult.Ok -> DhuScheduleParser.parseSemestersJson(semRes.data)
            }
            if (semesters.isEmpty()) return@withContext DhuResult.Error("教务系统未返回学期列表")

            val targetSemester = if (requested != null) {
                val expectedName = DhuScheduleParser.formatTermName(requested)
                semesters.firstOrNull { it.name.equals(expectedName, ignoreCase = true) }
                    ?: return@withContext DhuResult.Error("教务系统中未找到学期 $expectedName")
            } else {
                semesters.firstOrNull { it.current } ?: semesters.first()
            }

            val spec = requested
                ?: DhuScheduleParser.parseTermSpec(targetSemester.name)
                ?: TermCalculator.autoTerm()
            onLog("正在拉取 ${spec.xnm}-${spec.xnm + 1} 学年第 ${spec.term} 学期课表…")
            val dataRes = postForm(
                path = "/StudentCourseTable/getData",
                cookie = session.cookieHeader,
                fields = mapOf(
                    "studentCode" to session.studentCode,
                    "yearTermId" to targetSemester.id,
                    "yearTermName" to targetSemester.name,
                ),
                expectJson = true,
            )
            when (dataRes) {
                is DhuResult.NeedsLogin -> DhuResult.NeedsLogin
                is DhuResult.Error -> dataRes
                is DhuResult.Ok -> {
                    onLog("正在解析课表…")
                    val parsed = DhuScheduleParser.parseScheduleResponseJson(dataRes.data)
                    if (parsed.unscheduled.isNotEmpty()) {
                        val names = parsed.unscheduled.joinToString("、") { it.name }
                        onLog("另有 ${parsed.unscheduled.size} 门无固定时间实践课：$names")
                    }
                    val schedule = CachedSchedule(
                        xnm = spec.xnm,
                        term = spec.term,
                        fetchedAt = System.currentTimeMillis(),
                        student = StudentInfo(
                            name = session.studentName,
                            studentId = session.studentCode,
                        ),
                        courses = parsed.courses,
                        baseUrl = baseUrlProvider(),
                    )
                    DhuResult.Ok(DhuFetchedSchedule(schedule, parsed.unscheduled))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DhuResult.Error(e.message ?: "获取东华课表失败")
        }
    }

    suspend fun fetchScores(): DhuResult<List<UrpRepository.ScoreItem>> = withContext(Dispatchers.IO) {
        val session = storage.load() ?: return@withContext DhuResult.NeedsLogin
        try {
            val semRes = postForm(
                path = "/student/xstj/getXqAfterRxn",
                cookie = session.cookieHeader,
                fields = mapOf("xh" to session.studentCode),
                expectJson = true,
            )
            val semesters = when (semRes) {
                is DhuResult.NeedsLogin -> return@withContext DhuResult.NeedsLogin
                is DhuResult.Error -> return@withContext semRes
                is DhuResult.Ok -> DhuScoreParser.parseEnrolledSemestersJson(semRes.data)
            }
            if (semesters.isEmpty()) return@withContext DhuResult.Ok(emptyList())

            val allItems = mutableListOf<UrpRepository.ScoreItem>()
            for (sem in semesters) {
                val gradeRes = postForm(
                    path = "/grade/gradeAnalysis/showPsersonalGrades",
                    cookie = session.cookieHeader,
                    fields = mapOf("semester" to sem.id, "xh" to session.studentCode),
                    expectJson = true,
                )
                when (gradeRes) {
                    is DhuResult.NeedsLogin -> return@withContext DhuResult.NeedsLogin
                    is DhuResult.Error -> return@withContext gradeRes
                    is DhuResult.Ok -> allItems += DhuScoreParser.parsePersonalGradesJson(gradeRes.data)
                }
            }
            DhuResult.Ok(allItems)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DhuResult.Error(e.message ?: "获取东华成绩失败")
        }
    }

    suspend fun fetchExams(): DhuResult<List<UrpRepository.ExamItem>> = withContext(Dispatchers.IO) {
        val session = storage.load() ?: return@withContext DhuResult.NeedsLogin
        try {
            val semRes = postForm(
                path = "/common/semesterSS",
                cookie = session.cookieHeader,
                fields = mapOf("ordered" to "true", "sortType" to "desc"),
                expectJson = true,
            )
            val semesters = when (semRes) {
                is DhuResult.NeedsLogin -> return@withContext DhuResult.NeedsLogin
                is DhuResult.Error -> return@withContext semRes
                is DhuResult.Ok -> DhuScheduleParser.parseSemestersJson(semRes.data)
            }
            val currentTermName = semesters.firstOrNull { it.current }?.name
                ?: semesters.firstOrNull()?.name
                ?: DhuScheduleParser.formatTermName(TermCalculator.autoTerm())

            val examRes = postForm(
                path = "/StudentExamQuery/getStudentExam",
                cookie = session.cookieHeader,
                fields = mapOf(
                    "sEcho" to "1",
                    "iDisplayStart" to "0",
                    "iDisplayLength" to "100",
                    "studentCode" to session.studentCode,
                    // 教务后端真实参数名即为 currentYerm，不可擅自更正拼写
                    "currentYerm" to currentTermName,
                ),
                expectJson = true,
            )
            when (examRes) {
                is DhuResult.NeedsLogin -> DhuResult.NeedsLogin
                is DhuResult.Error -> examRes
                is DhuResult.Ok -> DhuResult.Ok(
                    DhuExamParser.parseExamResponseJson(examRes.data, currentTermName),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DhuResult.Error(e.message ?: "获取东华考场信息失败")
        }
    }

    private suspend fun getText(
        path: String,
        cookie: String,
        expectJson: Boolean,
    ): DhuResult<String> {
        val base = baseUrlProvider().trimEnd('/')
        val req = Request.Builder()
            .url("$base$path")
            .header("Cookie", cookie)
            .header("Referer", "$base/studenthome.jsp")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return execute(req, expectJson = expectJson)
    }

    private suspend fun postForm(
        path: String,
        cookie: String,
        fields: Map<String, String>,
        expectJson: Boolean,
    ): DhuResult<String> {
        val base = baseUrlProvider().trimEnd('/')
        val form = FormBody.Builder().apply {
            fields.forEach { (k, v) -> add(k, v) }
        }.build()
        val req = Request.Builder()
            .url("$base$path")
            .header("Cookie", cookie)
            .header("Referer", "$base/studenthome.jsp")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("User-Agent", USER_AGENT)
            .post(form)
            .build()
        return execute(req, expectJson = expectJson)
    }

    private fun execute(request: Request, expectJson: Boolean): DhuResult<String> {
        return client.newCall(request).execute().use { resp ->
            // 东华教务拦截器在 AJAX 会话超时时返回 HTTP 200 并附带 sessionstatus: timeout 响应头
            if (resp.header("sessionstatus").equals("timeout", ignoreCase = true)) {
                return DhuResult.NeedsLogin
            }
            if (resp.code in 300..399) {
                val loc = resp.header("Location").orEmpty()
                val redirectHost = loc.toHttpUrlOrNull()?.host
                val crossHost = redirectHost != null && !redirectHost.equals(request.url.host, ignoreCase = true)
                if (crossHost ||
                    loc.contains("cas", ignoreCase = true) ||
                    loc.contains("login", ignoreCase = true) ||
                    loc.contains("auth.dhu.edu.cn", ignoreCase = true)
                ) {
                    return DhuResult.NeedsLogin
                }
                return DhuResult.Error("教务系统重定向异常（HTTP ${resp.code}）")
            }
            if (!resp.isSuccessful) {
                return DhuResult.Error("教务请求失败（HTTP ${resp.code}）")
            }
            val body = resp.body?.string().orEmpty()
            val trimmed = body.trimStart()
            if (expectJson && !trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                if (looksLikeCasLoginHtml(trimmed)) {
                    return DhuResult.NeedsLogin
                }
                return DhuResult.Error("教务返回了非预期内容")
            }
            DhuResult.Ok(body)
        }
    }

    private fun looksLikeCasLoginHtml(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.contains("统一身份认证") ||
            trimmed.contains("auth.dhu.edu.cn", ignoreCase = true) ||
            trimmed.contains("cas/login", ignoreCase = true) ||
            trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true)
    }

    internal companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // 禁用自动跟随重定向，才能在 OkHttp 层拦截跳往 CAS 的 302 响应
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun forTesting(
            baseUrl: String,
            storage: DhuSessionStorage,
            client: OkHttpClient = defaultClient(),
        ): DhuRepository = DhuRepository(
            baseUrlProvider = { baseUrl },
            storage = storage,
            client = client,
        )
    }
}
