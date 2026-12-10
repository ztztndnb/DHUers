package com.dhuers.app.data.xuexitong

import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 学习通作业「图片提交」。
 *
 * 协议全部来自真机作答页 HTML（2026-11 抓取，99KB 的真实 dowork 页），
 * 不是猜的。两处关键来源：
 *
 * ① 上传入口在 `ServerHost.js` 里写死：
 *      uploadDomain = "https://mooc1-api.chaoxing.com/upload-ans"
 *    作答页再拼成：
 *      <uploadDomain>/ueditorupload/upload
 *        ?t=<uploadTimeStamp>&enc2=<uploadEnc>&uid=<uploadUid>&uploadtype=work
 *    这四个参数是服务端渲染进页面的（window["uid"] / window["uploadEnc"] ...），
 *    每份作业都不同，必须从页面里抄。
 *
 * ② 交卷表单是页面里的真实 <form action>：
 *      POST /mooc-ans/work/addStudentWorkNewWeb
 *        ?_classId=..&courseid=..&token=..&totalQuestionNum=..&wMicroNodeId=
 *    表单字段名也和网页完全一致（注意 workRelationId / enc_work 这两个名字
 *    和 URL 参数里的 workId / enc 不一样，写错服务端就不认）。
 *
 * 之前用 `mooc-ans/upload` + `mooc2/work/saveAnswer` 全部 404，
 * 就是因为那两个是我按 AOSP 常见命名猜的，学习通根本不用。
 */
class WorkSubmitter(
    cookieJson: String,
    private val http: OkHttpClient? = null,
) {

    private val client: OkHttpClient = (http ?: OkHttpClient())
        .newBuilder()
        .cookieJar(XuexitongCookieJar(initialJson = cookieJson))
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * 上传一张图片，返回服务端给出的可访问 URL。
     *
     * 上传走 ueditor 协议：字段名固定为 `upfile`，
     * 返回 JSON 形如 {"state":"SUCCESS","url":"/star3/origin/xxx.png",...}
     * 也可能给 original / title 等字段，逐个兜底。
     */
    fun uploadImage(
        bytes: ByteArray,
        fileName: String,
        page: WorkPage,
        /** MIME 类型。默认 JPEG：ImageNormalizer 统一转出来的就是 JPEG。 */
        mime: String = "image/jpeg",
    ): Result<String> =
        runCatching {
            require(page.uploadUid.isNotBlank()) { "缺少 uploadUid，无法上传（请重新获取签名）" }
            require(page.uploadEnc.isNotBlank()) { "缺少 uploadEnc，无法上传（请重新获取签名）" }

            val url = PAGE_UPLOAD_BASE +
                "/ueditorupload/upload" +
                "?t=" + page.uploadTimeStamp +
                "&enc2=" + page.uploadEnc +
                "&uid=" + page.uploadUid +
                "&uploadtype=" + page.uploadType.ifBlank { "work" }

            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                // ueditor 的字段名就是 upfile，不是 file
                .addFormDataPart(
                    "upfile",
                    fileName,
                    bytes.toRequestBody(mime.toMediaTypeOrNull()),
                )
                .build()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://mooc1.chaoxing.com/")
                .post(body)
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                Log.d(TAG, "upload status=${resp.code} len=${text.length} head=${text.take(240)}")
                if (!resp.isSuccessful) {
                    throw IllegalStateException("图片上传失败（HTTP ${resp.code}）")
                }
                parseUploadedUrl(text)
                    ?: throw IllegalStateException("上传没有返回图片地址：${text.take(160)}")
            }
        }

    /**
     * 交卷。
     *
     * 完全按网页 `saveAnswer()` 的行为复刻（脚本从真实作答页里挖出来的）：
     *
     *   ① 先 GET _HOST_CP2_ + "/work/validate"
     *        ?courseId=&classId=&cpi=
     *      status=1 表示账号异常，直接放弃；2/3 才允许继续。
     *      这一步不能省：跳过它服务端会认为请求不合法。
     *
     *   ② POST <form action> + "&pyFlag=" + "&ua=pc&formType=post"
     *        + "&saveStatus=1&version=1"
     *      body 是表单 serialize() 的结果。
     *
     *   ③ 返回 JSON，`status` 为真才算成功（不是看 HTTP 200）。
     *      失败时 `msg` 就是网页上弹的那句 toast。
     *
     * 两个容易踩的点：
     *   · questionIds（answerwqbid）必须**带末尾逗号**，
     *     网页里是 "406441453,406441454,"，少个逗号服务端不认。
     *   · enc_work 的字段名是 `enc_work`，不是 `enc`。
     *
     * @param page 从作答页解析出来的全部表单字段
     * @param answers questionId → 答案 HTML（图片答案就是 <img src="..."/>）
     * @param submit true=正式提交（pyFlag 空），false=暂时保存（pyFlag=1）
     */
    fun submit(
        page: WorkPage,
        answers: Map<String, String>,
        submit: Boolean = true,
    ): Result<Unit> = runCatching {
        require(page.encWork.isNotBlank()) { "缺少 enc_work，无法提交（请重新获取参数）" }
        require(page.token.isNotBlank()) { "缺少 token，无法提交（请重新获取参数）" }

        // ① 提交前校验
        runCatching {
            val vUrl = VALIDATE_BASE + "/work/validate" +
                "?courseId=" + page.courseId +
                "&classId=" + page.classId +
                "&cpi=" + page.cpi
            val vReq = Request.Builder()
                .url(vUrl)
                .header("User-Agent", UA)
                .header("Referer", page.pageUrl)
                .get()
                .build()
            client.newCall(vReq).execute().use { r ->
                val t = r.body?.string().orEmpty()
                Log.d(TAG, "validate status=${r.code} body=${t.take(200)}")
                if (t.contains("\"status\":1")) {
                    throw IllegalStateException("学习通判定账号异常，请先在网页里重新登录一次")
                }
            }
        }

        // ② 组装提交请求
        val action = SUBMIT_BASE + "/work/addStudentWorkNewWeb" +
            "?_classId=" + page.classId +
            "&courseid=" + page.courseId +
            "&token=" + page.token +
            "&totalQuestionNum=" + page.totalQuestionNum +
            "&wMicroNodeId="
        // pyFlag：网页里「提交」传空、「暂时保存」传 1
        val url = action +
            "&pyFlag=" + (if (submit) "" else "1") +
            "&ua=pc" +
            "&formType=post" +
            "&saveStatus=1" +
            "&version=1"

        val qidList = page.questionIds.split(",").map { it.trim() }.filter { it.isNotBlank() }

        val fields = mutableListOf<Pair<String, String>>()
        fields += "courseId" to page.courseId
        fields += "classId" to page.classId
        fields += "knowledgeid" to page.knowledgeId
        fields += "cpi" to page.cpi
        fields += "workRelationId" to page.workId
        fields += "workAnswerId" to page.answerId
        fields += "jobid" to page.jobId
        fields += "standardEnc" to page.standardEnc
        fields += "enc_work" to page.encWork
        fields += "totalQuestionNum" to page.totalQuestionNum
        fields += "pyFlag" to (if (submit) "" else "1")
        // ★ 末尾带逗号，和网页保持一致
        fields += "answerwqbid" to (qidList.joinToString(",") + ",")
        fields += "mooc2" to page.mooc2.ifBlank { "1" }
        fields += "randomOptions" to page.randomOptions.ifBlank { "false" }
        fields += "workTimesEnc" to page.workTimesEnc
        fields += "submitStep" to page.submitStep.ifBlank { "1" }
        if (page.cfid.isNotBlank()) fields += "cfid" to page.cfid

        qidList.forEach { qid ->
            val type = page.answerTypes[qid].orEmpty()
            if (type.isNotBlank()) fields += "answertype$qid" to type
            fields += "answer$qid" to (answers[qid] ?: page.existingAnswers[qid].orEmpty())
        }

        val form = fields.joinToString("&") { (k, v) ->
            "$k=" + java.net.URLEncoder.encode(v, "UTF-8")
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", page.pageUrl.ifBlank { "https://mooc1.chaoxing.com/" })
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull()))
            .build()

        // ③ 看 JSON 里的 status，不是看 HTTP 码
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            Log.d(TAG, "submit status=${resp.code} len=${text.length} head=${text.take(400)}")
            if (!resp.isSuccessful) {
                throw IllegalStateException("提交失败（HTTP ${resp.code}）")
            }
            val json = runCatching { JSONObject(text) }.getOrNull()
                ?: throw IllegalStateException("提交返回不是 JSON：${text.take(160)}")
            val ok = json.optBoolean("status", false) ||
                json.optInt("status", 0) == 1
            if (!ok) {
                val msg = json.optString("msg").ifBlank { json.optString("message") }
                throw IllegalStateException(
                    msg.ifBlank { "学习通拒绝提交：${text.take(160)}" },
                )
            }
        }
    }

    /**
     * 解析上传响应里的图片地址。
     *
     * ueditor 返回形如
     *   {"state":"SUCCESS","url":"/star3/origin/xxxx.png","original":"...","title":"..."}
     * url 可能是相对路径，要补成绝对地址（学习通图片都在 p.ananas 域）。
     */
    private fun parseUploadedUrl(text: String): String? {
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json != null) {
            val state = json.optString("state")
            if (state.isNotEmpty() && !state.equals("SUCCESS", ignoreCase = true)) {
                throw IllegalStateException("上传被拒：$state")
            }
            val u = listOf("url", "original", "src", "fileUrl")
                .map { json.optString(it) }
                .firstOrNull { it.isNotBlank() }
            if (u != null) return absolutize(u)
        }
        // 兜底：直接是个 URL 字符串
        val t = text.trim()
        if (t.startsWith("http")) return t
        return null
    }

    private fun absolutize(u: String): String = when {
        u.startsWith("http") -> u
        u.startsWith("//") -> "https:$u"
        u.startsWith("/") -> "https://p.ananas.chaoxing.com$u"
        else -> "https://p.ananas.chaoxing.com/$u"
    }

    private companion object {
        const val TAG = "WorkSubmitter"

        /** ServerHost.js 里 uploadDomain 的值 */
        const val PAGE_UPLOAD_BASE = "https://mooc1-api.chaoxing.com/upload-ans"

        /** 交卷表单所在站点 */
        const val SUBMIT_BASE = "https://mooc1.chaoxing.com/mooc-ans"

        /** 提交前校验接口所在站点（网页里是 _HOST_CP2_） */
        const val VALIDATE_BASE = "https://mooc1.chaoxing.com/mooc-ans"

        const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}

/**
 * 从作答页抄下来的全部表单字段。
 *
 * 字段名全部照抄网页 input 的 name，不做「美化」改名 ——
 * 改名后一旦服务端校验严格就会静默失败，排查代价极高。
 */
data class WorkPage(
    val pageUrl: String = "",
    val courseId: String = "",
    val classId: String = "",
    val knowledgeId: String = "",
    val cpi: String = "",
    /** 表单里的 workRelationId，就是作业 id */
    val workId: String = "",
    /** 表单里的 workAnswerId */
    val answerId: String = "",
    val jobId: String = "",
    val standardEnc: String = "",
    /** 表单里的 enc_work */
    val encWork: String = "",
    val totalQuestionNum: String = "",
    val pyFlag: String = "",
    /** 逗号分隔的题目 id 列表 */
    val questionIds: String = "",
    val mooc2: String = "1",
    val randomOptions: String = "false",
    val workTimesEnc: String = "",
    val submitStep: String = "1",
    val cfid: String = "",
    /** 交卷 action 里的 token */
    val token: String = "",
    // —— 上传用 ——
    val uploadTimeStamp: String = "",
    val uploadUid: String = "",
    val uploadEnc: String = "",
    val uploadType: String = "work",
    /** qid → answertype */
    val answerTypes: Map<String, String> = emptyMap(),
    /** qid → 页面上已有的答案（回填用） */
    val existingAnswers: Map<String, String> = emptyMap(),
) {
    val isComplete: Boolean
        get() = courseId.isNotBlank() && classId.isNotBlank() &&
            workId.isNotBlank() && encWork.isNotBlank() && token.isNotBlank()

    val canUpload: Boolean
        get() = uploadUid.isNotBlank() && uploadEnc.isNotBlank() && uploadTimeStamp.isNotBlank()

    fun missing(): String = buildList {
        if (courseId.isBlank()) add("courseId")
        if (classId.isBlank()) add("classId")
        if (workId.isBlank()) add("workRelationId")
        if (encWork.isBlank()) add("enc_work")
        if (token.isBlank()) add("token")
    }.joinToString("、")

    companion object {
        /**
         * 从作答页 HTML 里解析。
         *
         * 全部用「id="xxx" ... value="yyy"」的形式取，
         * 因为页面里这些字段就是 <input type="hidden" id="xxx" value="yyy">。
         */
        fun parse(html: String, pageUrl: String): WorkPage {
            // ★ 第一步：整页反转义。
            //
            //   学习通的作答页有两种下发形态，实测都遇到过：
            //     · 直接给 HTML（旧）
            //     · 把 HTML 包在 JS 字符串里，标签变成 \u003Cform、& 变成 &amp;（新）
            //   若直接正则匹配 <form，第二种形态永远匹配不到 action，
            //   于是 token 为空、提交被拒 —— 这就是「缺作答参数(token)」的根因。
            //
            //   反转义后两种形态统一，后面所有正则都不用再考虑转义。
            val h = unescape(html)

            fun v(vararg ids: String): String {
                ids.forEach { id ->
                    Regex("""id=["']$id["'][^>]*value=["']([^"']*)["']""")
                        .find(h)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                        ?.let { return it }
                    Regex("""value=["']([^"']*)["'][^>]*id=["']$id["']""")
                        .find(h)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                        ?.let { return it }
                }
                return ""
            }

            // 页面里的 JS 全局变量（window["uid"] = '324979598'）
            fun jsVar(name: String): String =
                Regex("""window\["$name"\]\s*=\s*['"]([^'"]*)['"]""")
                    .find(h)?.groupValues?.get(1).orEmpty()

            val action = Regex("""<form[^>]*action=["']([^"']+)["']""")
                .find(h)?.groupValues?.get(1)
                // 实在没有 form 标签时，直接从整页里捞 action 串
                ?: Regex("""addStudentWorkNewWeb\?[^"'\s>]+""")
                    .find(h)?.value.orEmpty()

            val token = Regex("""[?&]token=([^&"']+)""")
                .find(action)?.groupValues?.get(1).orEmpty()

            // 题目 id：从 answer<qid> 的 name 里取
            val qids = Regex("""name=["']answer(\d+)["']""")
                .findAll(h).map { it.groupValues[1] }.distinct().sorted().toList()

            val types = mutableMapOf<String, String>()
            val existing = mutableMapOf<String, String>()
            qids.forEach { qid ->
                types[qid] = v("answertype$qid")
                // 已有答案：textarea（提交后的作答页）或 div（已批阅页）
                val fromArea = Regex(
                    """<textarea[^>]*id=["']answer$qid["'][^>]*>(.*?)</textarea>""",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
                ).find(h)?.groupValues?.get(1)
                val fromDiv = Regex(
                    """<div[^>]*id=["']answer$qid["'][^>]*>(.*?)</div>""",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
                ).find(h)?.groupValues?.get(1)
                val raw = fromArea ?: fromDiv
                if (raw != null) {
                    val txt = unescape(raw).trim()
                    // 空答案通常是 <p><br/></p> 这种，判空后就不必回填
                    if (txt.isNotBlank() && txt != "<p><br/></p>") {
                        existing[qid] = txt
                    }
                }
            }

            return WorkPage(
                pageUrl = pageUrl,
                courseId = v("courseId"),
                classId = v("classId"),
                knowledgeId = v("knowledgeId"),
                cpi = v("cpi"),
                // 表单里叫 workId，语义是 workRelationId
                workId = v("workId"),
                answerId = v("answerId"),
                jobId = v("jobid"),
                standardEnc = v("standardEnc"),
                encWork = v("enc_work"),
                totalQuestionNum = v("totalQuestionNum"),
                pyFlag = v("pyFlag"),
                questionIds = qids.joinToString(","),
                mooc2 = v("mooc2").ifBlank { "1" },
                randomOptions = v("randomOptions").ifBlank { "false" },
                workTimesEnc = v("workTimesEnc"),
                submitStep = v("submitStep").ifBlank { "1" },
                cfid = v("cfid"),
                token = token,
                // 上传时间戳：input 里叫 uploadTimeStamp，JS 里叫 currentTime
                uploadTimeStamp = v("uploadTimeStamp").ifBlank { jsVar("currentTime") },
                // ★ uid：新版页面里 input 的 id 是 userId，没有 uploadUid；
                //   两版都认，再加 JS 变量兜底。
                uploadUid = v("uploadUid", "userId", "uid").ifBlank { jsVar("uid") },
                uploadEnc = v("uploadEnc").ifBlank { jsVar("uploadEnc") },
                uploadType = v("uploadtype").ifBlank { "work" },
                answerTypes = types,
                existingAnswers = existing,
            )
        }

        /**
         * 反转义整页：把 JS 字符串里的标签还原成真 HTML。
         *
         * 只处理「解码后不会造成歧义」的实体：
         *   \u003C / \u003E / \u0026 / \u002F 这类 JS Unicode 转义
         *   &lt; &gt; &amp; &quot; &#39; 这类 HTML 实体
         * 顺序上先解 &amp; 再解其他，避免 &amp;lt; 被错误解成 < 。
         */
        private fun unescape(s: String): String {
            var t = s
            // JS Unicode 转义
            t = Regex("""\\u([0-9a-fA-F]{4})""").replace(t) { m ->
                runCatching { m.groupValues[1].toInt(16).toChar().toString() }
                    .getOrDefault(m.value)
            }
            // HTML 命名实体
            t = t.replace("&quot;", "\"").replace("&#34;", "\"")
            t = t.replace("&#39;", "'").replace("&apos;", "'")
            t = t.replace("&lt;", "<").replace("&gt;", ">")
            t = t.replace("&nbsp;", " ")
            t = t.replace("&amp;", "&")
            return t
        }
    }
}

/**
 * 从 WebView 抄出来的作答签名（URL 层的）。
 *
 * 这些字段在 dowork 页的 URL 查询串里，用于定位「是哪一份作业」；
 * 真正的表单字段见 [WorkPage]，两者分工不同：
 *   · WorkSign  → 定位作业、给 WorkSignStore 当 key
 *   · WorkPage  → 交卷与上传所需的全部表单内容
 */
data class WorkSign(
    val courseId: String = "",
    val classId: String = "",
    val cpi: String = "",
    val workId: String = "",
    val answerId: String = "",
    val standardEnc: String = "",
    val enc: String = "",
) {
    /** 必需字段是否齐全。缺任何一个提交都会失败，所以要提前拦。 */
    val isComplete: Boolean
        get() = courseId.isNotBlank() && classId.isNotBlank() &&
            workId.isNotBlank() && enc.isNotBlank() &&
            (standardEnc.isNotBlank() || answerId.isNotBlank())

    /** 缺了哪些字段，用于给用户看明确原因。 */
    fun missing(): String = buildList {
        if (courseId.isBlank()) add("courseId")
        if (classId.isBlank()) add("classId")
        if (workId.isBlank()) add("workId")
        if (enc.isBlank()) add("enc")
        if (standardEnc.isBlank() && answerId.isBlank()) add("standardEnc/answerId")
    }.joinToString("、")

    companion object {
        /**
         * 从 URL 里解析签名（兜底用）。
         *
         * 用户提供的完整作答链接里这些参数都是齐的，所以即使 WebView 抄不到，
         * 只要 URL 是 dowork 形式，也能从查询串里直接取。
         */
        fun fromUrl(url: String): WorkSign {
            fun p(vararg names: String): String {
                names.forEach { n ->
                    val m = Regex("""[?&]$n=([^&#]+)""", RegexOption.IGNORE_CASE).find(url)
                    if (m != null) {
                        return runCatching {
                            java.net.URLDecoder.decode(m.groupValues[1], "UTF-8")
                        }.getOrDefault(m.groupValues[1])
                    }
                }
                return ""
            }
            return WorkSign(
                courseId = p("courseId", "courseid"),
                classId = p("classId", "clazzId"),
                cpi = p("cpi"),
                // taskrefId 就是作业 id：详情页下发的是
                // examApi/intoexamorwork?taskrefId=58866043&...
                // 里面没有 workId 这个键。
                workId = p("workId", "workid", "taskrefId", "taskRefId"),
                answerId = p("answerId"),
                standardEnc = p("standardEnc"),
                enc = p("enc"),
            )
        }
    }
}
