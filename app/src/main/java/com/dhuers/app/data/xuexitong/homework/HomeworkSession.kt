package com.dhuers.app.data.xuexitong.homework

import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 作业链路的 HTTP 底座。
 *
 * 与旧 `WorkRepository` 的关键区别只有一个：**cookieJar 由外部传入且长期复用**。
 * 旧实现每次 `XuexitongCookieJar(initialJson = cookieJson)` 新建一个快照 jar，
 * 服务端回的 Set-Cookie 落进临时对象就丢了，会话续期接不上。
 *
 * 这里同时把 UA / 超时 / 重定向策略收在一处，避免每个调用点各写一遍。
 */
class HomeworkSession(jar: CookieJar) {

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** 一次请求的原始结果。判据永远看 [code] 与 [body]，不要只看其一。 */
    data class Raw(val code: Int, val body: String, val url: String = "") {
        val blank: Boolean get() = body.isBlank()
    }

    /**
     * GET。
     *
     * @param referer 学习通对不同页面有 Referer 要求：列表页要 `mooc2/work/list`，
     *                作答页要课程页或列表页。传根路径容易被判异常。
     */
    fun get(
        url: String,
        referer: String = "https://mooc1.chaoxing.com/",
        accept: String = "text/html,application/xhtml+xml,*/*",
        extraHeaders: Map<String, String> = emptyMap(),
    ): Raw = execute(
        Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", accept)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", referer)
            .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
            .get()
            .build(),
    )

    /** 取二进制（验证码图片）。 */
    fun getBytes(url: String, referer: String = "https://mooc1.chaoxing.com/"): ByteArray = try {
        client.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .header("Referer", referer)
                .get()
                .build(),
        ).execute().use { resp ->
            resp.body?.bytes() ?: ByteArray(0)
        }
    } catch (e: IOException) {
        throw HomeworkNetworkException("验证码图片下载失败：${e.message}", e)
    }

    /** POST 表单（`x-www-form-urlencoded`）。提交作业与上传都走这个。 */
    fun postForm(
        url: String,
        fields: List<Pair<String, String>>,
        referer: String = "https://mooc1.chaoxing.com/",
        extraHeaders: Map<String, String> = emptyMap(),
    ): Raw {
        val form = fields.joinToString("&") { (k, v) ->
            encode(k) + "=" + encode(v)
        }
        return execute(
            Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Referer", referer)
                .header("Origin", "https://mooc1.chaoxing.com")
                .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
                .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull()))
                .build(),
        )
    }

    /**
     * multipart 上传。
     *
     * 超星的 ueditor 端点认标准 multipart/form-data，字段名先试 `upfile`，
     * 失败再试 `file`（口袋也是这个顺序，两种部署都遇到过）。
     */
    fun postMultipart(
        url: String,
        bytes: ByteArray,
        fileName: String,
        contentType: String,
        fieldName: String = "upfile",
        extraFields: Map<String, String> = emptyMap(),
        referer: String = "https://mooc1.chaoxing.com/",
    ): Raw {
        val part = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                fieldName,
                fileName,
                bytes.toRequestBody(contentType.toMediaTypeOrNull()),
            )
        extraFields.forEach { (k, v) -> part.addFormDataPart(k, v) }
        return execute(
            Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Referer", referer)
                .header("Origin", "https://mooc1.chaoxing.com")
                .post(part.build())
                .build(),
        )
    }

    /** POST 原始字节（图片上传）。 */
    fun postBytes(
        url: String,
        bytes: ByteArray,
        contentType: String,
        referer: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Raw = execute(
        Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Content-Type", contentType)
            .header("Referer", referer)
            .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
            .post(bytes.toRequestBody(contentType.toMediaTypeOrNull()))
            .build(),
    )

    private fun execute(request: Request): Raw = try {
        client.newCall(request).execute().use { resp ->
            Raw(
                code = resp.code,
                body = resp.body?.string().orEmpty(),
                url = resp.request.url.toString(),
            )
        }
    } catch (e: IOException) {
        throw HomeworkNetworkException(
            message = "网络不通：${e.message ?: e.javaClass.simpleName}",
            cause = e,
        )
    }

    companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}

/** 网络层失败。单独一类，UI 可以据此给出「离线」状态而不是「解析失败」。 */
class HomeworkNetworkException(
    message: String,
    override val cause: Throwable? = null,
) : IOException(message)

/** 业务层失败：页面结构变了、凭证缺了、冷却中。message 直接给用户看。 */
class HomeworkException(
    message: String,
    val kind: HomeworkError = HomeworkError.STRUCTURE,
    val detail: String = "",
    /** 命中 9010 时带上挑战信息，UI 可以在原地弹验证码。 */
    val captcha: CaptchaChallenge? = null,
) : IllegalStateException(message)
