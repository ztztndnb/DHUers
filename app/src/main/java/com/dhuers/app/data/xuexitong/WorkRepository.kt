package com.dhuers.app.data.xuexitong

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 抓取并解析学习通作业页，产出**原生**的 [WorkDetail]。
 *
 * 为什么要有这一层：用户明确表示不想看到学习通的网页版。
 * 作答页虽然是服务端渲染的 HTML，但所有需要展示的信息都能抽出来，
 * 抽完用 Compose 重新画，用户就完全看不到网页了。
 *
 * 复用 App 已保存的学习通 Cookie，因此不需要用户再登录一次。
 */
class WorkRepository(
    cookieJson: String,
    private val context: android.content.Context? = null,
) {

    init {
        // 给诊断日志一个上下文，实例化时注入一次即可
        if (context != null) diagCtx = context.applicationContext
    }

    /**
     * 详情缓存。
     *
     * 作业详情按 taskrefId 独立：发新作业不会让旧作业失效。
     * 所以这里缓存"解析结果"，新作业天然走新 key、单独抓一次；
     * 旧作业命中缓存直接返回，不再重复下载 40+KB HTML。
     */
    private val cache = context?.let { WorkCache(it) }

    private val http = OkHttpClient.Builder()
        .cookieJar(XuexitongCookieJar(initialJson = cookieJson))
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        // ★ 给作业图片加磁盘缓存。
        //
        //   原来 OkHttpClient 没配 cache，repo.image(url) 每次都是全新下载：
        //   1124 那条作业有 4 张答案图，每次打开都要重新拉一遍，
        //   在校园网里就是「点进去要等好几秒」。
        //   而图片 URL 带签名，老师批改后 URL 会变 —— 天然能拿到新图，
        //   所以按 URL 缓存是安全的。
        .cache(
            context?.let { ctx ->
                okhttp3.Cache(
                    java.io.File(ctx.cacheDir, "xxt_img"),
                    64L * 1024 * 1024,   // 64MB 上限
                )
            }
        )
        .build()

    /**
     * 拉取作业详情。
     *
     * @return [Result.success] 里是解析好的 [WorkDetail]；
     *         [Result.failure] 表示网络/解析彻底失败（UI 应给出重试入口）。
     */
    fun load(url: String, force: Boolean = false): Result<WorkDetail> = runCatching {
        // ★ 缓存能否用来**显示**，和 HTML 在不在是两件事。
        //
        //   原来的写法：
        //     val htmlMissing = ...
        //     val useCache = !force && !htmlMissing
        //   只要 work_pages/<wid>.html 不在，就把缓存整个跳过、强制重抓。
        //   后果是：明明有解析好的缓存，每次打开作业还是走网络；
        //   而 HTML 只在「当初抓取成功且页面结构完整」时才存，
        //   于是已经批阅完、页面变形的作业永远补不上 HTML，
        //   也就永远命不中缓存 —— 表现就是「这个作业好像没缓存」。
        //
        //   现在改成：
        //     · 先把缓存拿出来用（显示题目足够）
        //     · HTML 缺失只影响「能不能交卷」，不影响「能不能看」
        //     · 后台再补抓一次 HTML（不阻塞显示）
        val wid = workIdOf(url)
        val htmlMissing = wid.isNotBlank() && context != null &&
            !WorkPageStore(context).exists(wid)

        // ① 命中缓存就直接返回，不再因为 HTML 缺失而放弃缓存
        if (!force) {
            val t0 = System.currentTimeMillis()
            val hit = cache?.read(url, force = false, maxAgeMs = TTL_MS)
            val cost = System.currentTimeMillis() - t0
            if (hit != null) {
                logDiag("cache HIT wid=$wid key=${cache.keyOfPublic(url)} " +
                    "readCost=${cost}ms htmlMissing=$htmlMissing " +
                    "q=${hit.questions.size} review=${hit.reviewState}")
                // HTML 缺失时，顺手在后台补抓一次，供之后交卷用。
                // 失败也无所谓——显示已经有了，不能因为补抓失败让用户看不到题。
                if (htmlMissing) {
                    runCatching { refetchHtmlOnly(url, wid) }
                }
                return Result.success(hit)
            }
            // 没命中就把原因写清楚，下次排查不用猜是 TTL 过期还是 key 不对
            logDiag("cache MISS wid=$wid key=${cache?.keyOfPublic(url)} " +
                "readCost=${cost}ms force=$force htmlMissing=$htmlMissing")

            // 兜底：按 workId 直接找文件。
            // URL 参数组合经常变，精确匹配容易 miss；文件在、TTL 没过就该能看。
            if (wid.isNotBlank()) {
                cache?.readByWorkId(wid)?.let { byId ->
                    logDiag("cache HIT(fallback) wid=$wid q=${byId.questions.size}")
                    if (htmlMissing) runCatching { refetchHtmlOnly(url, wid) }
                    return Result.success(byId)
                }
            }
        } else {
            logDiag("cache BYPASS wid=$wid force=true")
        }

        // 下面就是走网络了。记一笔，能看出是不是每次都落到这里。
        val netStart = System.currentTimeMillis()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .header("Referer", "https://mooc1.chaoxing.com/")
            .build()

        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            Log.d(TAG, "load url=$url status=${resp.code} len=${body.length}")

            if (body.isBlank()) {
                throw IllegalStateException("作业页返回空内容（HTTP ${resp.code}）")
            }
            // 被踢回登录页时给出可读提示，而不是把登录页当作业解析
            if (body.contains("passport2.chaoxing.com/login") ||
                body.contains("fanyalogin") ||
                body.contains("请先登录")
            ) {
                throw IllegalStateException("学习通登录已失效，请在「我的」里重新登录")
            }
            // 留一份最近抓到的快照：解析异常时能离线复现，不必重新登录抓包
            context?.let { ctx ->
                runCatching {
                    java.io.File(
                        ctx.getExternalFilesDir(null) ?: ctx.filesDir,
                        "work_last.html",
                    ).writeText(body)
                }
            }
            val detail = WorkHtmlParser.parse(body, url)

            // ★ 只要求「拿到的是作答页」就存 HTML，不再要求解析出题目结构。
            //
            //   原来条件是 `hasStructure && !locked`，问题是：
            //   已经批阅完的作业，页面结构会变（题目区被替换成成绩表），
            //   解析不出 questions，于是 HTML 从来没被存过；
            //   而 WorkPageStore 的字段（token / uploadUid / answerwqbid）
            //   在很多情况下页面里仍然有，存下来对「重做/补交」有用。
            //   现在放宽成「不是登录页、不是 403 空壳、长度够」就存。
            val wid = workIdOf(url)
            if (wid.isNotBlank() && body.length > 500) {
                context?.let { ctx ->
                    WorkPageStore(ctx).saveHtml(wid, body)
                    Log.d(TAG, "saved answer page work=$wid len=${body.length} " +
                        "structure=${detail.hasStructure} locked=${detail.locked}")
                }
            }

            // ② 解析成功才写缓存；解析失败/受限页不缓存，避免把错误固化
            if (!detail.locked && detail.hasStructure) {
                cache?.write(url, detail)
            }
            detail
        }
    }

    /**
     * 只补抓作答页 HTML，不解析、不写详情缓存。
     *
     * 用于「缓存能显示题目，但 work_pages 里没有 HTML」的情况：
     * 交卷需要 HTML 里的 token / uploadUid，而显示只需要解析结果。
     * 两件事分开后，用户既能秒开缓存，又能在需要时补齐提交字段。
     */
    private fun refetchHtmlOnly(url: String, wid: String) {
        if (wid.isBlank()) return
        val ctx = context ?: return
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .header("Referer", "https://mooc1.chaoxing.com/")
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (body.length > 500 &&
                    !body.contains("passport2.chaoxing.com/login") &&
                    !body.contains("请先登录")
                ) {
                    WorkPageStore(ctx).saveHtml(wid, body)
                    Log.d(TAG, "refetchHtmlOnly work=$wid len=${body.length} ok")
                }
            }
        }.onFailure { Log.d(TAG, "refetchHtmlOnly work=$wid failed: ${it.javaClass.simpleName}") }
    }

    /**
     * 单独抓一张题目图片（转成 ByteArray 交给 Compose 渲染）。
     *
     * 图片不进前面的「详情缓存」：详情缓存存的是解析后的结构化数据，
     * 图片走 OkHttp 自己的磁盘缓存即可 —— 同一个 URL 第二次打开不会重复下载，
     * 老师批改后图片 URL 会变，天然能拿到新图。
     */
    /**
     * 单独抓一张题目图片（转成 ByteArray 交给 Compose 渲染）。
     *
     * 图片靠 OkHttp 的磁盘缓存复用：
     *   · 同一个 URL 第二次打开直接命中缓存，不再走网络；
     *   · 老师批改后图片 URL 会变（带签名），天然拿到新图。
     *
     * 这里**强制**加一条 Cache-Control，是因为学习通返回的
     * 图片响应头不带明确的缓存指令，OkHttp 默认不敢缓存。
     */
    fun image(url: String): ByteArray? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://mooc1.chaoxing.com/")
            .cacheControl(
                okhttp3.CacheControl.Builder()
                    .maxStale(30, TimeUnit.DAYS)   // 允许用 30 天内的旧图
                    .build()
            )
            .build()
        http.newCall(req).execute().use { it.body?.bytes() }
    }.getOrNull()

    /**
     * 从请求 URL 里取作业 id。
     *
     * 兼容 workId / taskrefId 两种写法：
     *   详情页下发的是 examApi/intoexamorwork?taskrefId=58866043&...
     *   用户手动拼的链接里常写 workId=58866043。
     * 不用 WorkDetail.answerUrl：它只在真抽到 dowork 时才有值。
     */
    /**
     * 从 URL 里取作业标识。
     *
     * ★ 必须和 [WorkCache.keyOf] 用同一套优先级，否则会出现
     *   「HTML 存在 A 名下、缓存却按 B 去查」的错位：
     *
     *   keyOf 原来优先 taskrefId，而这里优先 workId，
     *   URL 同时带两个参数时就永远对不上 ——
     *   表现是每次打开都判定 htmlMissing=true，缓存彻底失效。
     *
     * 现在的优先级：taskrefId 优先（详情页 URL 的主键），
     * 其次 workId，最后才是其它。两边完全一致。
     */
    private fun workIdOf(url: String): String =
        Regex("""[?&]taskrefId=(\d+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1)
            ?: Regex("""[?&](?:workId|workid)=(\d+)""", RegexOption.IGNORE_CASE)
                .find(url)?.groupValues?.get(1)
            ?: ""

    private companion object {
        const val TAG = "WorkRepository"

        /** 诊断日志用的 Context（由实例 init 注入） */
        var diagCtx: android.content.Context? = null

        /**
         * 诊断日志。
         *
         * ★ 为什么不用 Log.d：release 包经过 R8 处理后，
         *   实测 logcat 里抓不到这些输出（缓冲被冲掉或被系统过滤），
         *   排查「为什么慢」时完全没有线索。
         *   改成同时写一份到 files/work_diag.log，用户不用连电脑就能看。
         */
        fun logDiag(msg: String) {
            Log.d(TAG, msg)
            runCatching {
                val ctx = diagCtx ?: return@runCatching
                val f = java.io.File(ctx.filesDir, "work_diag.log")
                // 超过 200KB 就截断，防止无限增长
                if (f.exists() && f.length() > 200 * 1024) f.writeText("")
                f.appendText(
                    "%s %s\n".format(
                        java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                            .format(java.util.Date()),
                        msg,
                    )
                )
            }
        }

        /** 缓存有效期：6 小时。老师批改后最多 6 小时内一定看得到 */
        const val TTL_MS = 6L * 60 * 60 * 1000
        const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
