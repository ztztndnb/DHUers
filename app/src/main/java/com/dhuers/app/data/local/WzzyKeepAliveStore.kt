package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 梧州「后台保持登录」的运行状态。
 *
 * 与开关本身分开存：开关在 DataStore（用户意图），这里只记「上次实际跑成什么样」。
 * 后台任务每次写一行，UI 直接读给用户看 —— 否则「开了但没生效」只能靠猜。
 */
@Serializable
data class WzzyKeepAliveState(
    /** 上次检查时间（epoch millis），0 表示还没跑过 */
    val checkedAt: Long = 0L,
    /** 那次检查的结论：alive / expired / no_account / no_network / error */
    val result: String = "",
    /** 给人看的一句话 */
    val note: String = "",
)

class WzzyKeepAliveStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "wzzy_keepalive.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(): WzzyKeepAliveState {
        if (!file.exists()) return WzzyKeepAliveState()
        return runCatching {
            json.decodeFromString<WzzyKeepAliveState>(file.readText())
        }.getOrElse { WzzyKeepAliveState() }
    }

    @Synchronized
    fun write(state: WzzyKeepAliveState) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(state))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(state))
                tmp.delete()
            }
        }
    }
}
