package com.dhuers.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 成绩轮询的运行日志。
 *
 * 为什么需要：轮询是纯后台行为，用户看不到任何过程。
 * 一旦「成绩没更新」「通知没来」，没有日志就只能靠猜——
 * 是会话过期？工作线程没跑？服务端不通？还是识别失败？
 *
 * 这里按行记录每一次轮询的结果，界面上给一个按钮直接看，
 * 不让用户去翻 logcat。
 *
 * 存储：filesDir/score_poll_log.txt，纯文本，按天滚动只保留最近 N 行。
 */
class ScorePollLog(context: Context) {

    private val file = File(context.applicationContext.filesDir, "score_poll_log.txt")
    private val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

    /** 追加一行。失败静默——日志写不进去不该影响轮询本身。 */
    @Synchronized
    fun write(level: String, message: String) {
        runCatching {
            val line = "${LocalDateTime.now().format(fmt)} [$level] $message\n"
            file.appendText(line)
            trimIfNeeded()
        }
    }

    fun info(message: String) = write("INFO", message)
    fun warn(message: String) = write("WARN", message)
    fun error(message: String) = write("ERROR", message)

    /** 只保留最近 [MAX_LINES] 行，防止文件无限增长。 */
    private fun trimIfNeeded() {
        runCatching {
            if (file.length() < 256 * 1024) return
            val lines = file.readLines()
            if (lines.size <= MAX_LINES) return
            file.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    /** 读全部日志，最新在最上面。 */
    fun read(): String = runCatching {
        if (!file.exists()) return@runCatching ""
        file.readLines().takeLast(MAX_LINES).asReversed().joinToString("\n")
    }.getOrDefault("")

    fun clear() = runCatching { file.writeText("") }.let { }

    fun sizeBytes(): Long = runCatching { if (file.exists()) file.length() else 0L }.getOrDefault(0L)

    companion object {
        private const val MAX_LINES = 500
    }
}

/**
 * 轮询状态快照，供「日志」按钮弹出的面板展示。
 */
@Serializable
data class ScorePollStatus(
    /** 开关是否开启 */
    val enabled: Boolean = false,
    /** 上次尝试轮询的时间（ms），0 表示从未跑过 */
    val lastRunAt: Long = 0L,
    /** 上次轮询结果：ok / need_login / network / error / skipped */
    val lastResult: String = "",
    /** 上次轮询的说明文字 */
    val lastMessage: String = "",
    /** 连续失败次数 */
    val failStreak: Int = 0,
    /** 已成功轮询次数 */
    val successCount: Int = 0,
    /** 上次发现新成绩的时间（ms） */
    val lastNotifyAt: Long = 0L,
    /** 累计发现的新成绩条数 */
    val notifyCount: Int = 0,
    /** 上次成功登录的时间（ms），0 表示从未 */
    val lastLoginAt: Long = 0L,
    /** 上次登录方式：auto（自动识别验证码）/ manual（手动输入）/ reuse（复用会话） */
    val lastLoginMode: String = "",
    /** 上次登录耗时（ms） */
    val lastLoginMs: Long = 0L,
    /** 上次登录试了几次验证码 */
    val lastLoginAttempts: Int = 0,
    /** 累计成功登录次数 */
    val loginCount: Int = 0,
    /** 会话当前是否有效 */
    val sessionAlive: Boolean = false,
    /** 教务服务器可达性（最近一次探测） */
    val serverReachable: Boolean = false,
    /** 服务端延迟（ms），-1 表示未测 */
    val serverMs: Long = -1L,
) {
    companion object {
        fun load(context: Context): ScorePollStatus = runCatching {
            val f = File(context.applicationContext.filesDir, "score_poll_status.json")
            if (!f.exists()) return@runCatching ScorePollStatus()
            Json { ignoreUnknownKeys = true }.decodeFromString<ScorePollStatus>(f.readText())
        }.getOrDefault(ScorePollStatus())

        fun save(context: Context, s: ScorePollStatus) = runCatching {
            val f = File(context.applicationContext.filesDir, "score_poll_status.json")
            f.writeText(Json.encodeToString(s))
        }.let { }

        /**
         * 原子更新：现读 → 改 → 写。
         *
         * ★ 所有调用方都应该用这个，而不是 `save(ctx, load(ctx).copy(...))`。
         *
         * 因为状态文件是多个地方共写的（Worker、ViewModel、成绩页），
         * 如果各自在开头读一次、末尾写一次，中间写入的字段会被末尾那次覆盖。
         * 之前「最近登录时间」显示不对就是这么来的：
         * Worker 先写 lastLoginAt，抓完成绩又用旧快照 save，把它擦回 0。
         *
         * @return 更新后的状态
         */
        fun update(context: Context, mutate: (ScorePollStatus) -> ScorePollStatus): ScorePollStatus {
            val fresh = load(context)
            val next = mutate(fresh)
            save(context, next)
            return next
        }
    }
}

/**
 * 成绩快照指纹：用来判断「有没有新成绩」。
 *
 * 只用 course+score+term 三个字段做键，不用整行：
 *   教务偶尔会补填教师名、课程性质，这些不是「新成绩」，
 *   拿整行比对会造成一堆无意义的通知。
 */
object ScoreFingerprint {

    @Serializable
    data class State(
        /** 已知成绩的指纹集合 */
        val keys: List<String> = emptyList(),
        /** 是否已经建立过基线（首次拉取只记基线，不通知） */
        val baselined: Boolean = false,
        val updatedAt: Long = 0L,
    )

    fun keyOf(course: String, score: String, term: String): String =
        "$term|$course|$score".trim().lowercase()

    fun load(context: Context): State = runCatching {
        val f = File(context.applicationContext.filesDir, "score_fingerprint.json")
        if (!f.exists()) return@runCatching State()
        Json { ignoreUnknownKeys = true }.decodeFromString<State>(f.readText())
    }.getOrDefault(State())

    fun save(context: Context, s: State) = runCatching {
        val f = File(context.applicationContext.filesDir, "score_fingerprint.json")
        f.writeText(Json.encodeToString(s))
    }.let { }
}
