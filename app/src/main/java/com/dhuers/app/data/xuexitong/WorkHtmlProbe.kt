package com.dhuers.app.data.xuexitong

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 一次性的作业页抓取器（调试用）。
 *
 * 目的：看清 mooc1-api 的作答页到底返回什么 HTML 结构，
 * 才能把 [com.dhuers.app.ui.xuexitong.XuexitongWorkActivity] 的原生解析写对。
 * 抓到后把关键片段打到 logcat（单个 chunk 不超过 3000 字，避免被截断）。
 */
object WorkHtmlProbe {

    private const val TAG = "WorkHtmlProbe"
    private const val CHUNK = 3000

    fun probe(context: android.content.Context, url: String, cookiesJson: String) {
        val jar = XuexitongCookieJar(initialJson = cookiesJson)

        val http = OkHttpClient.Builder()
            .cookieJar(jar)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()

        val req = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .header("Referer", "https://mooc1.chaoxing.com/")
            .build()

        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                Log.d(TAG, "=== status=${resp.code} finalUrl=${resp.request.url} len=${body.length}")
                // 分块打印，方便在 logcat 里完整看到
                var i = 0
                while (i < body.length) {
                    val end = (i + CHUNK).coerceAtMost(body.length)
                    Log.d(TAG, "CHUNK[$i]=" + body.substring(i, end))
                    i = end
                }
                // 落盘一份，方便解析器按真实结构写准
                runCatching {
                    val f = java.io.File(
                        context.getExternalFilesDir(null) ?: context.filesDir,
                        "work_probe.html",
                    )
                    f.writeText(body)
                    Log.d(TAG, "saved to ${f.absolutePath} (${f.length()} bytes)")
                }
                Log.d(TAG, "=== end of body")
            }
        }.onFailure { Log.e(TAG, "probe failed", it) }
    }
}
