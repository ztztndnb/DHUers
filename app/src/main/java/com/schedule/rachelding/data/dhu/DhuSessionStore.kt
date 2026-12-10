package com.schedule.rachelding.data.dhu

import android.content.Context
import com.schedule.rachelding.data.local.Crypto
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DhuSession(
    val cookieHeader: String,
    val studentCode: String,
    val studentName: String = "",
    val savedAt: Long = 0L,
)

interface DhuSessionStorage {
    fun load(): DhuSession?
    fun save(session: DhuSession)
    fun clear()
}

/**
 * 东华教务会话持久化：Cookie 与学号必须经 Android Keystore AES-GCM 加密后写入 files/dhu/session.enc，
 * 避免会话凭据以明文落盘。
 */
class FileDhuSessionStore(context: Context) : DhuSessionStorage {

    private val file = File(File(context.applicationContext.filesDir, "dhu"), "session.enc")
    private val json = Json { ignoreUnknownKeys = true }

    // 内存缓存避免频繁触发磁盘读取与 Android Keystore AES-GCM 解密
    @Volatile
    private var cached: DhuSession? = null

    @Volatile
    private var loadedFromDisk: Boolean = false

    @Synchronized
    override fun load(): DhuSession? {
        if (loadedFromDisk) return cached
        val loaded = try {
            if (!file.exists()) {
                null
            } else {
                val plain = Crypto.decryptOrNull(file.readText())
                if (plain == null) {
                    null
                } else {
                    json.decodeFromString(DhuSession.serializer(), plain)
                        .takeIf { it.cookieHeader.isNotBlank() && it.studentCode.isNotBlank() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 密文损坏或跨设备 Keystore 无法解密时视作无有效会话，由上层引导重新登录
            null
        }
        cached = loaded
        loadedFromDisk = true
        return loaded
    }

    @Synchronized
    override fun save(session: DhuSession) {
        try {
            file.parentFile?.mkdirs()
            val plain = json.encodeToString(DhuSession.serializer(), session)
            val cipher = Crypto.encrypt(plain)
            // 先写临时文件再原子替换，避免写盘中途异常破坏已有加密会话
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(cipher)
            if (!tmp.renameTo(file)) {
                file.writeText(cipher)
                tmp.delete()
            }
            // 仅在密文成功落盘后更新内存快照，防止写盘失败污染运行态缓存
            cached = session
            loadedFromDisk = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 加密或写盘失败时抛出脱敏异常通知上层，绝不携带明文会话或原始敏感上下文
            throw IllegalStateException("东华会话加密保存失败")
        }
    }

    @Synchronized
    override fun clear() {
        cached = null
        loadedFromDisk = true
        try {
            if (file.exists()) file.delete()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 清理阶段忽略文件系统瞬时错误，避免阻断登出流程
        }
    }
}
