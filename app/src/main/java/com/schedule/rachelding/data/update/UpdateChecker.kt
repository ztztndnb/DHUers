package com.schedule.rachelding.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一次更新检查的结果。 */
data class UpdateInfo(
    /** 去掉前缀 v 的版本号，如 2.1.17 */
    val version: String,
    /** 标题 */
    val title: String,
    /** 更新说明（Markdown / 纯文本） */
    val notes: String,
    /** 浏览器可打开的发布页 */
    val pageUrl: String,
    /** 直连 APK */
    val apkUrl: String?,
    /** 走国内加速的 APK 地址（GitHub 资源才有） */
    val mirrorApkUrl: String?,
    /** 是否比当前安装的版本新 */
    val newer: Boolean,
)

/**
 * 检查更新。
 *
 * 本项目的代码仓库是私有的，匿名读不到 Releases，所以「更新源」做成一个可配置的
 * JSON 地址（设置 → 高级设置 → 更新源）。两种格式都认：
 *
 *  A. 自定义清单（推荐，自己放 OSS / 对象存储 / 公开仓库 raw）：
 *     {"version":"2.1.17","url":"https://xxx/app.apk","notes":"修了什么","page":"https://xxx"}
 *
 *  B. GitHub Releases API 原样返回：
 *     {"tag_name":"v2.1.17","body":"...","html_url":"...","assets":[{"name":"x.apk","browser_download_url":"..."}]}
 *
 * 仓库将来转公开后，直接把更新源填成
 *   https://api.github.com/repos/<owner>/<repo>/releases/latest
 * 就能用 B 格式。
 */
class UpdateChecker(
    private val currentVersion: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
) {

    companion object {
        /** GitHub 资源在国内经常拉不动，这两个前缀是常用的反代 */
        private val MIRRORS = listOf("https://gh-proxy.com/", "https://ghproxy.net/")

        fun mirrorFor(url: String?): String? {
            if (url.isNullOrBlank()) return null
            if (!url.contains("github.com") && !url.contains("githubusercontent.com")) return null
            return MIRRORS.firstOrNull()?.plus(url)
        }

        /** 语义化比较：2.1.10 > 2.1.9（按数字段比，不是字符串比） */
        fun compare(a: String, b: String): Int {
            val pa = a.trim().removePrefix("v").split(".", "-").map { it.toIntOrNull() ?: 0 }
            val pb = b.trim().removePrefix("v").split(".", "-").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val x = pa.getOrElse(i) { 0 }
                val y = pb.getOrElse(i) { 0 }
                if (x != y) return x.compareTo(y)
            }
            return 0
        }
    }

    suspend fun check(manifestUrl: String): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (manifestUrl.isBlank()) throw IOException("还没有配置更新源")
            val request = Request.Builder()
                .url(manifestUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "DHUers-android/$currentVersion")
                .build()
            val body = http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException(
                        when (response.code) {
                            404 -> "更新源不存在（404）"
                            401, 403 -> "更新源不可匿名读取（${response.code}）"
                            else -> "更新源返回 HTTP ${response.code}"
                        },
                    )
                }
                response.body?.string().orEmpty()
            }
            parse(body, manifestUrl)
        }
    }

    private fun parse(body: String, manifestUrl: String): UpdateInfo {
        val o = JSONObject(body)
        // ── B. GitHub Releases
        if (o.has("tag_name")) {
            val version = o.optString("tag_name").removePrefix("v")
            val apk = o.optJSONArray("assets")?.let { arr ->
                (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                    ?.optString("browser_download_url")
            }?.takeIf { it.isNotBlank() }
            return UpdateInfo(
                version = version,
                title = o.optString("name").ifBlank { "新版本 $version" },
                notes = o.optString("body"),
                pageUrl = o.optString("html_url").ifBlank {
                    // Gitee API 不返回 html_url，从 API 地址推导出发布页
                    if (manifestUrl.contains("gitee.com/api/v5/repos/")) {
                        manifestUrl.replace("/api/v5/repos/", "/")
                            .removeSuffix("/releases/latest") + "/releases"
                    } else manifestUrl
                },
                apkUrl = apk,
                mirrorApkUrl = mirrorFor(apk),
                newer = compare(version, currentVersion) > 0,
            )
        }
        // ── A. 自定义清单
        val version = o.optString("version").removePrefix("v")
        if (version.isBlank()) throw IOException("更新源格式不对（缺 version）")
        val apk = o.optString("url").takeIf { it.isNotBlank() }
        return UpdateInfo(
            version = version,
            title = o.optString("title").ifBlank { "新版本 $version" },
            notes = o.optString("notes"),
            pageUrl = o.optString("page").ifBlank { apk ?: manifestUrl },
            apkUrl = apk,
            mirrorApkUrl = mirrorFor(apk),
            newer = compare(version, currentVersion) > 0,
        )
    }
}
