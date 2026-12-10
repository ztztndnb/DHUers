package com.dhuers.app.data.xuexitong.homework

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 学习通课程（与教务课表无关，是超星自己的课）。 */
data class HomeworkCourse(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val name: String = "",
    val teacher: String = "",
)

/**
 * 作业仓库：把「课程 → 凭证 → 清单」串起来，并做聚合与缓存。
 *
 * 设计上的两个刻意选择：
 *   1. **串行拉课程**，每门课之间延迟 400ms。并发拉 10 门课会立刻触发风控，
 *      而作业本来就是低频操作，多等两秒没有任何损失。
 *   2. **部分成功也算成功**：某门课失败不抛弃已有结果，把第一处错误带回去，
 *      UI 显示旧列表 + 顶部一条提示，而不是整页白掉。
 */
class HomeworkRepository(
    private val api: HomeworkApi,
    private val store: HomeworkStore,
) {

    private var courseCache: List<HomeworkCourse> = emptyList()
    private var courseCacheAt = 0L

    /** 拉学习通课程列表。课程自带 cpi，省掉一次 interaction 请求。 */
    fun courses(): List<HomeworkCourse> {
        val now = System.currentTimeMillis()
        if (courseCache.isNotEmpty() && now - courseCacheAt < COURSE_TTL_MS) return courseCache
        HomeworkGuard.ensure()
        val raw = session().get(COURSE_URL, referer = "$BASE/")
        val err = HomeworkGuard.classify(raw.code, raw.body)
        if (err != HomeworkError.NONE) {
            HomeworkGuard.onFailure(err)
            throw HomeworkException(
                "课程列表拉取失败", err,
                detail = "code=${raw.code} len=${raw.body.length}",
            )
        }
        val root = runCatching { JSONObject(raw.body) }.getOrNull()
            ?: throw HomeworkException(
                "课程接口返回的不是 JSON。",
                HomeworkError.STRUCTURE,
                detail = raw.body.take(140),
            )
        if (root.optInt("result", 0) != 1) {
            val locked = root.optString("locked_ip")
            if (locked.isNotBlank()) {
                throw HomeworkException(
                    "超星要求在这个网络下输入验证码（IP 风控）。请用浏览器打开一次超星过掉验证再回来。",
                    HomeworkError.CAPTCHA,
                    detail = "locked_ip=$locked",
                )
            }
            throw HomeworkException(
                "课程接口没有正常应答（result=${root.optInt("result", -1)}）。",
                HomeworkError.STRUCTURE,
                detail = root.optString("msg").take(120),
            )
        }

        val out = ArrayList<HomeworkCourse>()
        val channels = root.optJSONArray("channelList") ?: return emptyList()
        for (i in 0 until channels.length()) {
            val ch = channels.optJSONObject(i) ?: continue
            val content = ch.optJSONObject("content") ?: continue
            if (content.optInt("state", 1) != 0) continue
            val courseArr = content.optJSONObject("course")?.optJSONArray("data")
                ?: continue
            val course = courseArr.optJSONObject(0) ?: continue
            val courseId = course.optString("id")
            val classId = content.optString("id")
            if (courseId.isBlank() || classId.isBlank()) continue
            out += HomeworkCourse(
                courseId = courseId,
                classId = classId,
                cpi = content.optString("cpi"),
                name = course.optString("name").ifBlank { "未命名课程" },
                teacher = course.optString("teacherfactor"),
            )
        }
        HomeworkGuard.onSuccess()
        courseCache = out
        courseCacheAt = System.currentTimeMillis()
        return out
    }

    /**
     * 全量刷新。
     *
     * @param force 忽略缓存直接拉
     */
    suspend fun refresh(force: Boolean = false): HomeworkSnapshot = withContext(Dispatchers.IO) {
        if (!force) {
            store.loadSnapshot()?.let { if (it.hasItems) return@withContext it }
        }

        val started = System.currentTimeMillis()
        var firstError = HomeworkError.NONE
        var firstMessage = ""
        var firstDetail = ""
        var firstCaptcha: CaptchaChallenge? = null
        val collected = ArrayList<HomeworkItem>()

        // ① 先走「全部作业」聚合页：和小程序同一个数据源，只含**进行中课程**的作业，
        //    已结课课程（高数这种）不会混进来。
        var aggregateOk = false
        try {
            val items = api.listAll()
            aggregateOk = true
            if (items.isNotEmpty()) collected += items
        } catch (e: HomeworkException) {
            if (firstError == HomeworkError.NONE) {
                firstError = e.kind
                firstMessage = e.message.orEmpty()
                firstDetail = e.detail
                firstCaptcha = e.captcha
            }
        } catch (e: Exception) {
            if (firstError == HomeworkError.NONE) {
                firstError = HomeworkError.OFFLINE
                firstMessage = e.message.orEmpty()
            }
        }

        // ② 聚合页没拿到（被挡 / 结构变了）才退回按课程翻页
        if (aggregateOk || firstError == HomeworkError.NEED_LOGIN) {
            val snapshot = HomeworkSnapshot(
                // 保持接口原始顺序（小程序也是这样）；分组内的排序交给界面
                items = collected,
                summary = summarize(collected),
                error = firstError,
                message = firstMessage,
                detail = firstDetail,
                captcha = firstCaptcha,
                fetchedAt = System.currentTimeMillis(),
            )
            if (collected.isNotEmpty()) store.saveSnapshot(snapshot)
            return@withContext snapshot
        }

        val courseList = try {
            courses()
        } catch (e: HomeworkException) {
            // 课程都拉不到：有缓存就给缓存，没有就把错误抛上去
            val cached = store.loadSnapshot(HomeworkStore.TTL_MS * 4)
            if (cached != null && cached.hasItems) {
                return@withContext cached.copy(
                    error = e.kind,
                    message = e.message.orEmpty(),
                    detail = e.detail,
                    fromCache = true,
                )
            }
            return@withContext HomeworkSnapshot(
                error = e.kind,
                message = e.message.orEmpty(),
                detail = e.detail,
                fetchedAt = started,
            )
        }

        for (course in courseList) {
            // 串行 + 间隔：并发是风控的头号触发器
            delay(400)
            try {
                val cred = api.credential(course.courseId, course.classId, course.cpi)
                val items = listAllPages(cred)
                collected += items.map { it.copy(courseName = it.courseName.ifBlank { course.name }) }
            } catch (e: HomeworkException) {
                if (firstError == HomeworkError.NONE) {
                    firstError = e.kind
                    firstMessage = e.message.orEmpty()
                    firstDetail = "${course.name}：${e.detail}"
                    firstCaptcha = e.captcha
                }
                // 验证码/登录失效属于全局问题，继续打其他课没意义，直接停
                if (e.kind == HomeworkError.CAPTCHA || e.kind == HomeworkError.NEED_LOGIN) break
            } catch (e: Exception) {
                if (firstError == HomeworkError.NONE) {
                    firstError = HomeworkError.OFFLINE
                    firstMessage = e.message.orEmpty()
                    firstDetail = course.name
                }
            }
        }

        val snapshot = HomeworkSnapshot(
            items = collected,
            summary = summarize(collected),
            error = firstError,
            message = firstMessage,
            detail = firstDetail,
            captcha = firstCaptcha,
            fetchedAt = System.currentTimeMillis(),
        )

        // 只有拿到东西才覆盖缓存，避免一次失败的刷新把可用数据冲掉
        if (collected.isNotEmpty()) store.saveSnapshot(snapshot)
        snapshot
    }

    /**
     * 打开作答页。
     *
     * 聚合页（stu-work）给的链接里没有 cpi，而作答页必须带它才不是 9010，
     * 所以这里按 courseId + classId 从课程列表里补一次（课程列表有 10 分钟缓存）。
     */
    suspend fun detail(item: HomeworkItem, cpiFallback: String = ""): HomeworkDetail =
        withContext(Dispatchers.IO) {
            var cpi = item.cpi.ifBlank { cpiFallback }
            if (cpi.isBlank()) {
                cpi = runCatching {
                    courses().firstOrNull {
                        it.courseId == item.courseId && it.classId == item.classId
                    }?.cpi.orEmpty()
                }.getOrDefault("")
            }
            // 先按聚合页给的信息直接开；被 9010 / 结构问题挡住时，
            // 退回「课程凭证 → 该课作业清单 → 取那条真正的 enc」再开一次。
            try {
                return@withContext api.detail(item.copy(cpi = cpi), cpi)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (first: Exception) {
                val cred = runCatching {
                    api.credential(item.courseId, item.classId, cpi)
                }.getOrNull() ?: throw first
                val hit = runCatching {
                    val list = api.list(cred)
                    // 聚合页给的 workId 有时是空的或和课程列表对不上：
                    // 先按 workId 精确找，找不到再按同课同名找，别直接放弃。
                    list.firstOrNull {
                        it.workId.isNotBlank() && it.workId == item.workId && it.encTask.isNotBlank()
                    } ?: list.firstOrNull {
                        it.encTask.isNotBlank() && it.name.trim() == item.name.trim()
                    }
                }.getOrNull() ?: throw first
                api.detail(
                    item.copy(
                        cpi = cpi.ifBlank { hit.cpi },
                        encTask = hit.encTask,
                        answerId = item.answerId.ifBlank { hit.answerId },
                        classId = item.classId.ifBlank { hit.classId },
                    ),
                    cpi.ifBlank { hit.cpi },
                )
            }
        }

    /** 提交/暂存。默认暂存，正式交卷必须显式传 true。 */
    suspend fun submit(
        detail: HomeworkDetail,
        answers: Map<String, String>,
        submit: Boolean = false,
    ): HomeworkSubmitResult = withContext(Dispatchers.IO) {
        val result = api.submit(detail, answers, submit)
        // 正式交卷才回读：暂存本来就允许后续修改，比对没有意义
        if (result.ok && submit) {
            val readback = runCatching { api.readback(detail, answers) }.getOrNull()
            result.copy(readback = readback)
        } else {
            result
        }
    }

    /** 上传图片，返回可直接嵌进答案的 URL。 */
    suspend fun uploadImage(
        ticket: HomeworkUploadTicket,
        bytes: ByteArray,
        fileName: String = "answer.jpg",
        contentType: String = "image/jpeg",
    ): HomeworkUploadResult = withContext(Dispatchers.IO) {
        api.uploadImage(ticket, bytes, fileName, contentType)
    }

    /** 上传附件。 */
    suspend fun uploadFile(
        ticket: HomeworkUploadTicket,
        bytes: ByteArray,
        fileName: String,
        contentType: String = "application/octet-stream",
    ): HomeworkUploadResult = withContext(Dispatchers.IO) {
        api.uploadFile(ticket, bytes, fileName, contentType)
    }

    /** 取一张作业图片（答案图/题干图），带会话与 Referer。 */
    suspend fun image(url: String): ByteArray = withContext(Dispatchers.IO) {
        runCatching { session().getBytes(url, referer = "$BASE/mooc2/work/list") }
            .getOrDefault(ByteArray(0))
    }

    /** 下载验证码图片。 */
    suspend fun captchaImage(challenge: CaptchaChallenge): ByteArray =
        withContext(Dispatchers.IO) { api.loadCaptchaImage(challenge) }

    /** 提交验证码。 */
    suspend fun submitCaptcha(challenge: CaptchaChallenge, code: String): Boolean =
        withContext(Dispatchers.IO) { api.submitCaptcha(challenge, code) }

    /** 重做（老师允许时）。 */
    suspend fun redo(item: HomeworkItem): Boolean = withContext(Dispatchers.IO) {
        api.redo(item)
    }

    fun cached(): HomeworkSnapshot? = store.loadSnapshot()

    fun clearCache() = store.clear()

    // ── 内部 ──────────────────────────────────────────────────────

    /**
     * 把一门课的作业翻页拉完。
     *
     * 一页通常 15 条左右；少于这个数说明到底了。最多翻 5 页 ——
     * 再多属于异常情况，继续翻只会加重风控。
     */
    private suspend fun listAllPages(cred: HomeworkCredential): List<HomeworkItem> {
        val first = api.list(cred, page = 1)
        if (first.size < PAGE_FULL) return first
        val all = ArrayList<HomeworkItem>(first)
        for (page in 2..MAX_PAGES) {
            delay(300)
            val next = api.list(cred, page = page)
            if (next.isEmpty()) break
            all += next
            if (next.size < PAGE_FULL) break
        }
        return all
    }

    private lateinit var sessionRef: () -> HomeworkSession

    /** 会话由调用方注入，避免仓库自己去摸 Context 或单例。 */
    fun attachSession(provider: () -> HomeworkSession) {
        sessionRef = provider
    }

    private fun session(): HomeworkSession = sessionRef.invoke()

    /**
     * 顶部汇总，口径对齐小程序：
     *   todo    = 未交且**未截止**（已截止的不算没交，只是过期了）
     *   today   = 未交且 24 小时内到期
     *   done    = 已交
     *   expired = 未交但已截止
     */
    private fun summarize(items: List<HomeworkItem>): HomeworkSummary {
        val expired = items.filter { !it.isDone && (it.isClosed || it.leftMinutes == 0) }
        val todo = items.filter {
            !it.isDone && !it.isClosed && it.leftMinutes > 0
        }
        val today = todo.filter { it.leftMinutes in 1..(24 * 60) }
        val nearest = todo.minOfOrNull { it.leftMinutes } ?: Int.MAX_VALUE
        return HomeworkSummary(
            courseCount = items.map { it.courseName }.filter { it.isNotBlank() }.distinct().size,
            todoCount = todo.size,
            todayCount = today.size,
            doneCount = items.count { it.isDone },
            expiredCount = expired.size,
            nearestMinutes = nearest,
        )
    }

    companion object {
        /** 一页满这么多条就认为可能还有下一页 */
        /** 课程列表 10 分钟内复用：它变化极慢，重复拉只会白送风控计数 */
        private const val COURSE_TTL_MS = 10L * 60 * 1000
        private const val PAGE_FULL = 15
        private const val MAX_PAGES = 5

        const val BASE = HomeworkApi.BASE
        const val COURSE_URL =
            "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&getTchClazzType=1&mcode="
    }
}
