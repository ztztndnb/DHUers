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
 * 「后台保持登录」的授权门禁。
 *
 * 设备编码与 OCR 侧共用同一个 device（files/urp/ocr_token.json 的 device 字段），
 * 这样一个人只有一份设备身份，不会出现「OCR 发号一个、保活授权又一个」的混乱。
 *
 * 流程：
 *   1. [status]  查本机是否已被批准
 *   2. [apply]   提交申请，服务端返回给用户展示的编码（XXXX-XXXX）
 *   3. 用户拿编码去备注赞赏，管理员在网页审核
 *   4. 再次 [status] 即 granted
 */
object KeepAliveGate {

    const val FEATURE = "urp_keepalive"

    /** 授权服务地址，与 OCR 网关同一个服务。 */
    const val BASE = "http://de2.nodaroo.fun:26020"

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    data class State(
        val granted: Boolean = false,
        val code: String = "",
        val status: String = "unknown",
        val error: String = "",
    ) {
        val pending: Boolean get() = status == "pending"
        val revoked: Boolean get() = status == "revoked"
    }

    /** 设备号：优先复用 Python 侧已生成的 device，没有才新建并写回。 */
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

    /** 给用户看的编码：前 8 位大写，XXXX-XXXX。 */
    fun code(device: String): String {
        val d = device.filter { it.isLetterOrDigit() }.uppercase().take(8)
        return if (d.length == 8) d.substring(0, 4) + "-" + d.substring(4) else "----"
    }

    suspend fun status(ctx: Context): State = withContext(Dispatchers.IO) {
        val dev = deviceId(ctx)
        runCatching {
            val url = "$BASE/grant/status?device=$dev&feature=$FEATURE"
            client.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
                val o = JSONObject(r.body?.string().orEmpty())
                State(
                    granted = o.optBoolean("granted", false),
                    code = o.optString("code", code(dev)),
                    status = o.optString("status", "unknown"),
                )
            }
        }.getOrElse { State(code = code(dev), error = it.message ?: "网络错误") }
    }

    suspend fun apply(ctx: Context): State = withContext(Dispatchers.IO) {
        val dev = deviceId(ctx)
        runCatching {
            val payload = JSONObject().put("device", dev).put("feature", FEATURE).toString()
            client.newCall(
                Request.Builder()
                    .url("$BASE/grant/apply")
                    .post(payload.toRequestBody(JSON))
                    .build(),
            ).execute().use { r ->
                val o = JSONObject(r.body?.string().orEmpty())
                State(
                    granted = o.optBoolean("granted", false),
                    code = o.optString("code", code(dev)),
                    status = o.optString("status", "unknown"),
                )
            }
        }.getOrElse { State(code = code(dev), error = it.message ?: "网络错误") }
    }
}
