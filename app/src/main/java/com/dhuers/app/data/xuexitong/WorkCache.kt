package com.dhuers.app.data.xuexitong

import android.content.Context
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 作业详情的本地缓存。
 *
 * 回答「发新作业时要不要重新抓 HTML」这个问题：
 *
 * **不需要为了"发新作业"而重新抓。** 作业详情是「按作业 ID 独立」的资源：
 * 20261117 的页面内容不会因为 20261119 被发布而改变。缓存键是
 * taskrefId（或 URL），所以新作业天然是新的 key，会单独抓一次；
 * 旧作业继续用缓存，不会因为别处有新作业而失效。
 *
 * 但仍需要重新抓的情形（这都是"内容本身变了"，不是"别处有新作业"）：
 *  1. 用户手动下拉刷新 / 点刷新按钮 —— 必须绕过缓存；
 *  2. 缓存超过 TTL（默认 6 小时）—— 防止老师在你看过之后才批改；
 *  3. 缓存里是「未批改」，而通知中心显示该任务已更新 —— 见 [isStale]。
 *
 * 缓存的是**解析后的 WorkDetail**，不是 HTML：
 *  - WorkDetail 只有几 KB，HTML 有 40+ KB；
 *  - 图片不缓存（按 URL 每次现取，交给系统/OkHttp 的磁盘缓存），
 *    所以补上批改图片后也能正常显示。
 */
class WorkCache(context: Context) {

    private val app = context.applicationContext

    private val dir: java.io.File by lazy {
        java.io.File(app.filesDir, "work_cache").apply { mkdirs() }
    }

    private val prefs = app.getSharedPreferences("work_cache_index", Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * 按作业 id 直接读缓存，不看 URL。
     *
     * 兜底用途：详情页 URL 的参数组合经常变（有时 taskrefId、有时 workId、
     * 有时还带 clazzId/courseId），按 URL 精确匹配容易 miss。
     * 只要文件还在、TTL 没过，就应该能显示出来。
     */
    fun readByWorkId(workId: String, maxAgeMs: Long = TTL_MS): WorkDetail? {
        if (workId.isBlank()) return null
        val key = "t$workId"
        val alt = "w$workId"
        val actualKey = when {
            java.io.File(dir, "$key.json").exists() -> key
            java.io.File(dir, "$alt.json").exists() -> alt
            else -> return null
        }
        val file = java.io.File(dir, "$actualKey.json")
        val savedAt = prefs.getLong(actualKey, 0L)
        if (savedAt <= 0L) return null
        val age = System.currentTimeMillis() - savedAt
        if (age < 0 || age > maxAgeMs) return null

        return runCatching {
            val dto = json.decodeFromString(WorkDetailDto.serializer(), file.readText())
            val detail = dto.toDetail()
            val limit = when (detail.reviewState) {
                ReviewState.REVIEWED -> maxAgeMs
                else -> PENDING_TTL_MS.coerceAtMost(maxAgeMs)
            }
            if (age > limit) null else detail
        }.onFailure { file.delete() }.getOrNull()
    }

    /**
     * 读缓存。
     *
     * @param force 为 true 时忽略缓存（用户主动刷新）
     * @param maxAgeMs 允许的最大年龄；默认 6 小时
     * @return 命中且未过期时返回解析结果，否则 null
     */
    fun read(url: String, force: Boolean = false, maxAgeMs: Long = TTL_MS): WorkDetail? {
        if (force) return null
        val key = keyOf(url)
        val file = java.io.File(dir, "$key.json")
        if (!file.exists()) return null

        val savedAt = prefs.getLong(key, 0L)
        val age = System.currentTimeMillis() - savedAt
        if (savedAt <= 0L || age < 0) {
            Log.d(TAG, "cache expired key=$key (no timestamp)")
            return null
        }

        return runCatching {
            val dto = json.decodeFromString(WorkDetailDto.serializer(), file.readText())
            val detail = dto.toDetail()

            // ★ 分级 TTL：待批阅的作业短缓存，已批阅的长缓存。
            //
            // 原来一律 6 小时，导致老师刚批完的作业在 App 里还是「待批阅」，
            // 而网页版已经出分——就是主人碰到的那个现象。
            //
            // 选择「待批阅 30 分钟 / 其他 6 小时」的理由：
            //   待批阅→已批阅是会发生的变化，必须较快重查；
            //   已批阅的分数几乎不会再改，长缓存省流量；
            //   无法判定（UNKNOWN）的当作待批阅处理，宁可多查。
            val effectiveMaxAge = when (detail.reviewState) {
                ReviewState.REVIEWED -> maxAgeMs
                else -> PENDING_TTL_MS.coerceAtMost(maxAgeMs)
            }
            if (age > effectiveMaxAge) {
                Log.d(TAG, "cache expired key=$key age=${age / 1000}s " +
                    "state=${detail.reviewState} limit=${effectiveMaxAge / 1000}s")
                return null
            }

            Log.d(TAG, "cache hit key=$key age=${age / 1000}s " +
                "state=${detail.reviewState} questions=${dto.questions.size}")
            detail
        }.onFailure {
            Log.w(TAG, "cache decode failed key=$key", it)
            file.delete()
        }.getOrNull()
    }

    /** 写入缓存（解析成功后调用） */
    fun write(url: String, detail: WorkDetail) {
        val key = keyOf(url)
        runCatching {
            java.io.File(dir, "$key.json").writeText(
                json.encodeToString(WorkDetailDto.serializer(), WorkDetailDto.of(detail)),
            )
            prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            Log.d(TAG, "cache write key=$key")
        }.onFailure { Log.w(TAG, "cache write failed key=$key", it) }
    }

    /**
     * 判断某条缓存是否"应该重抓"。
     *
     * 场景：用户上次看时还没批改，现在通知中心提示这条作业有更新
     * （例如来了「作业已批阅」通知），此时即使没超 TTL 也该重抓。
     */
    fun isStale(url: String, knownUpdated: Boolean): Boolean {
        if (knownUpdated) return true
        val key = keyOf(url)
        val savedAt = prefs.getLong(key, 0L)
        if (savedAt <= 0L) return true
        val age = System.currentTimeMillis() - savedAt
        return age > TTL_MS || age < 0
    }

    /** 清空（调试用；也可在退出登录时调用） */
    fun clear() {
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        prefs.edit().clear().apply()
    }

    /**
     * 缓存键：优先取 URL 里的 taskrefId（同一份作业可能有多种 URL 写法），
     * 取不到时退回 URL 的哈希。
     */
    /** 暴露给诊断日志用：当前 URL 会被映射成哪个缓存文件名 */
    fun keyOfPublic(url: String): String = keyOf(url)

    private fun keyOf(url: String): String {
        val taskRef = Regex("""[?&]taskrefId=(\d+)""").find(url)?.groupValues?.get(1)
        if (!taskRef.isNullOrBlank()) return "t$taskRef"
        val workId = Regex("""[?&](?:workId|workid)=(\d+)""").find(url)?.groupValues?.get(1)
        if (!workId.isNullOrBlank()) return "w$workId"
        return "h" + url.hashCode().toUInt().toString(16)
    }

    // ---------------------------------------------------------------- DTO

    /**
     * 持久化用的 DTO。
     *
     * 为什么不让 WorkDetail 直接 @Serializable：
     *  它是纯数据类、被 UI 与解析器共用，加注解会把它绑到 kotlinx 序列化；
     *  用独立 DTO 还能在字段增删时保持向后兼容（ignoreUnknownKeys + 默认值）。
     */
    @Serializable
    private data class WorkDetailDto(
        val title: String,
        val courseName: String = "",
        val questionCount: Int? = null,
        val fullScore: Double? = null,
        val myScore: Double? = null,
        val startText: String = "",
        val endText: String = "",
        val teacher: String = "",
        val publisher: String = "",
        val submitStateText: String = "",
        val timeHint: String = "",
        val submitted: Boolean? = null,
        val reviewState: String = "UNKNOWN",
        val instructions: String = "",
        val notice: String = "",
        val locked: Boolean = false,
        val fallbackText: String = "",
        /** 去作答用的带签名链接；空串表示详情页没抽到 */
        val answerUrl: String = "",
        val questions: List<QuestionDto> = emptyList(),
    ) {
        fun toDetail(): WorkDetail = WorkDetail(
            title = title,
            courseName = courseName,
            questionCount = questionCount,
            fullScore = fullScore,
            myScore = myScore,
            startText = startText,
            endText = endText,
            teacher = teacher,
            publisher = publisher,
            submitStateText = submitStateText,
            timeHint = timeHint,
            submitted = submitted,
            reviewState = runCatching { ReviewState.valueOf(reviewState) }
                .getOrDefault(ReviewState.UNKNOWN),
            instructions = instructions,
            notice = notice,
            locked = locked,
            fallbackText = fallbackText,
            answerUrl = answerUrl,
            questions = questions.map { it.toQuestion() },
        )

        companion object {
            fun of(d: WorkDetail): WorkDetailDto = WorkDetailDto(
                title = d.title,
                courseName = d.courseName,
                questionCount = d.questionCount,
                fullScore = d.fullScore,
                myScore = d.myScore,
                startText = d.startText,
                endText = d.endText,
                teacher = d.teacher,
                publisher = d.publisher,
                submitStateText = d.submitStateText,
                timeHint = d.timeHint,
                submitted = d.submitted,
                reviewState = d.reviewState.name,
                instructions = d.instructions,
                notice = d.notice,
                locked = d.locked,
                fallbackText = d.fallbackText,
                answerUrl = d.answerUrl,
                questions = d.questions.map { QuestionDto.of(it) },
            )
        }
    }

    @Serializable
    private data class QuestionDto(
        val index: Int,
        val type: String = "",
        val score: Double? = null,
        val stem: String = "",
        val stemImages: List<String> = emptyList(),
        val myAnswer: String = "",
        val myAnswerImages: List<String> = emptyList(),
        val standardAnswer: String = "",
        val standardAnswerImages: List<String> = emptyList(),
        val gotScore: Double? = null,
        val comment: String = "",
        val commentImages: List<String> = emptyList(),
        val options: List<String> = emptyList(),
        val attachments: List<String> = emptyList(),
        val answered: Boolean = false,
        val reviewed: Boolean = false,
    ) {
        fun toQuestion(): Question = Question(
            index = index,
            type = type,
            score = score,
            stem = stem,
            stemImages = stemImages,
            myAnswer = myAnswer,
            myAnswerImages = myAnswerImages,
            standardAnswer = standardAnswer,
            standardAnswerImages = standardAnswerImages,
            gotScore = gotScore,
            comment = comment,
            commentImages = commentImages,
            options = options,
            attachments = attachments,
            answered = answered,
            reviewed = reviewed,
        )

        companion object {
            fun of(q: Question): QuestionDto = QuestionDto(
                index = q.index,
                type = q.type,
                score = q.score,
                stem = q.stem,
                stemImages = q.stemImages,
                myAnswer = q.myAnswer,
                myAnswerImages = q.myAnswerImages,
                standardAnswer = q.standardAnswer,
                standardAnswerImages = q.standardAnswerImages,
                gotScore = q.gotScore,
                comment = q.comment,
                commentImages = q.commentImages,
                options = q.options,
                attachments = q.attachments,
                answered = q.answered,
                reviewed = q.reviewed,
            )
        }
    }

    private companion object {
        const val TAG = "WorkCache"

        /** 已批阅作业的缓存时长：6 小时。分数基本不会再变，长缓存省流量。 */
        const val TTL_MS = 6L * 60 * 60 * 1000

        /**
         * 待批阅作业的缓存时长：30 分钟。
         *
         * 「待批阅 → 已批阅」是随时会发生的变化。若也按 6 小时缓存，
         * 老师刚批完的作业在 App 里会长时间显示为「待批阅」，
         * 而网页版已经是新分数——这正是用户反馈过的现象。
         *
         * 30 分钟是个折中：比手动刷新频率低，比 6 小时灵敏得多。
         */
        const val PENDING_TTL_MS = 30L * 60 * 1000
    }
}
