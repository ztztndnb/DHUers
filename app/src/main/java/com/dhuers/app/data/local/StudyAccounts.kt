package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 学习页按学校分别记的账号。
 *
 * ── 为什么要分学校记 ────────────────────────────────────────────
 * 两所学校是两套学号：天津工大是一串，梧州是另一串。
 * 共用一份 settings.account 的话，切到梧州会用天津的学号去登录，
 * CAS 直接把登录页又吐回来 —— 用户看到的就是「登录页未找到 _sessionid」。
 *
 * 所以按教务地址各存一份；密码依旧走 [Crypto]（AndroidKeystore AES-GCM），
 * 明文只在内存里过一手，不落任何文件。
 *
 * 键用 normalize 过的地址（去尾部斜杠），避免 `.../wzzyjw` 与 `.../wzzyjw/`
 * 被当成两所学校。
 */
@Serializable
data class StudyAccountsConfig(
    val byBaseUrl: Map<String, StudyAccount> = emptyMap(),
)

@Serializable
data class StudyAccount(
    val account: String = "",
    /** Crypto.encrypt 之后的密文；空表示只记了账号没记密码 */
    val passwordEnc: String = "",
)

class StudyAccountsStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "study_accounts.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun key(baseUrl: String): String = baseUrl.trim().trimEnd('/').lowercase()

    @Synchronized
    fun all(): StudyAccountsConfig {
        if (!file.exists()) return StudyAccountsConfig()
        return runCatching {
            json.decodeFromString<StudyAccountsConfig>(file.readText())
        }.getOrElse { StudyAccountsConfig() }
    }

    @Synchronized
    fun get(baseUrl: String): StudyAccount? = all().byBaseUrl[key(baseUrl)]

    /** 账号为空表示「忘掉这所学校」 */
    @Synchronized
    fun put(baseUrl: String, account: String, passwordEnc: String) {
        if (baseUrl.isBlank()) return
        val k = key(baseUrl)
        val cur = all().byBaseUrl
        val next = if (account.isBlank()) {
            cur - k
        } else {
            cur + (k to StudyAccount(account.trim(), passwordEnc))
        }
        write(StudyAccountsConfig(next))
    }

    private fun write(config: StudyAccountsConfig) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(config))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(config))
                tmp.delete()
            }
        }
    }
}
