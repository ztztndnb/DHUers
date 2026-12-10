package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 「某所学校 + 某个账号」的登录锁定记录。
 *
 * ── 为什么必须落盘 ────────────────────────────────────────────────
 * 金智是按连续密码错误次数锁号的（24 小时）。锁定态如果只存在内存里，
 * 用户每重开一次 App、每进一次学习页都会再登录一次 —— 次次都撞在锁上，
 * 而且服务端会把这算成新的失败，解锁时间往后滚。
 *
 * 所以记下「锁到什么时候」，到期前一个请求都不发。
 */
@Serializable
data class StudyLockConfig(
    /** key = "baseUrl|account"，value = 解锁时间（epoch millis） */
    val until: Map<String, Long> = emptyMap(),
)

class StudyLockStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "study_lock.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun key(baseUrl: String, account: String): String =
        baseUrl.trim().trimEnd('/').lowercase() + "|" + account.trim()

    @Synchronized
    private fun load(): StudyLockConfig {
        if (!file.exists()) return StudyLockConfig()
        return runCatching {
            json.decodeFromString<StudyLockConfig>(file.readText())
        }.getOrElse { StudyLockConfig() }
    }

    @Synchronized
    private fun write(config: StudyLockConfig) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(config))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(config))
                tmp.delete()
            }
        }
    }

    /** 解锁时间；已过期或没记录返回 0 */
    fun until(baseUrl: String, account: String): Long {
        if (baseUrl.isBlank() || account.isBlank()) return 0L
        val v = load().until[key(baseUrl, account)] ?: 0L
        return if (v > System.currentTimeMillis()) v else 0L
    }

    /** 记一次锁定，默认 24 小时 */
    fun lock(baseUrl: String, account: String, hours: Long = 24L) {
        if (baseUrl.isBlank() || account.isBlank()) return
        val cfg = load()
        write(
            cfg.copy(
                until = cfg.until + (key(baseUrl, account) to
                    System.currentTimeMillis() + hours * 3600_000L),
            ),
        )
    }

    /** 手动解除（换账号、或用户说已经解锁了想再试一次） */
    fun clear(baseUrl: String, account: String) {
        if (baseUrl.isBlank() || account.isBlank()) return
        val cfg = load()
        val k = key(baseUrl, account)
        if (k !in cfg.until) return
        write(cfg.copy(until = cfg.until - k))
    }
}
