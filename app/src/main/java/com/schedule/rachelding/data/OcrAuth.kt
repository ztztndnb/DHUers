package com.schedule.rachelding.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * OCR 设备授权状态。
 *
 * 与 Python 侧共用同一个 device（files/urp/ocr_token.json 的 device 字段），
 * 所以这里看到的编码，就是服务端审批列表里的那一条。
 *
 * 状态含义：
 *   pending  已登记，等管理员批准 —— 此时自动识别不可用，只能手输验证码
 *   active   已批准，自动识别可用
 *   unknown  服务端没有记录（还没申请过）
 */
object OcrAuth {

    const val BASE = "http://de2.nodaroo.fun:26020"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    data class State(
        val code: String = "----",
        val status: String = "unknown",
        val note: String = "",
        val error: String = "",
    ) {
        val active: Boolean get() = status == "active"
        val pending: Boolean get() = status == "pending"
        val title: String
            get() = when {
                active -> "已授权"
                pending -> "待管理员批准"
                error.isNotBlank() -> "查询失败"
                else -> "未申请"
            }
    }

    fun deviceId(ctx: Context): String {
        val f = File(File(ctx.filesDir, "urp"), "ocr_token.json")
        runCatching {
            if (f.exists()) {
                val d = JSONObject(f.readText()).optString("device")
                if (d.length >= 16) return d
            }
        }
        val d = UUID.randomUUID().toString().replace("-", "")
        runCatching {
            f.parentFile?.mkdirs()
            val o = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
            o.put("device", d)
            f.writeText(o.toString())
        }
        return d
    }

    fun code(device: String): String {
        val d = device.filter { it.isLetterOrDigit() }.uppercase().take(8)
        return if (d.length == 8) d.substring(0, 4) + "-" + d.substring(4) else "----"
    }

    /** 查询/申请二合一：服务端幂等，已有记录直接回状态，没有就登记为 pending。 */
    suspend fun query(ctx: Context): State = withContext(Dispatchers.IO) {
        val dev = deviceId(ctx)
        val fallback = code(dev)
        runCatching {
            val payload = JSONObject().put("device", dev).toString()
            client.newCall(
                Request.Builder()
                    .url("$BASE/token/issue")
                    .post(payload.toRequestBody(JSON))
                    .build(),
            ).execute().use { r ->
                val o = JSONObject(r.body?.string().orEmpty())
                State(
                    code = fallback,
                    status = o.optString("status", "unknown"),
                    note = o.optString("note", ""),
                    error = if (r.code >= 400) "HTTP ${r.code}" else "",
                )
            }
        }.getOrElse { State(code = fallback, error = it.message ?: "网络错误") }
    }
}
