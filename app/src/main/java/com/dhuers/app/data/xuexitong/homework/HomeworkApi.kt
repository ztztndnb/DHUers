package com.dhuers.app.data.xuexitong.homework

import org.json.JSONObject

/**
 * 作业四条请求。
 *
 * 接口形态 1:1 照抄口袋微工具箱（它踩过的参数坑都在这了）：
 *   ① interaction 取凭证  cpi / stuenc / t / workEnc
 *   ② work/list    拉清单
 *   ③ work/task    拉作答页（必须带 enc_task，否则给的是只读详情页）
 *   ④ addStudentWorkNewWeb 提交（pyFlag 空=交卷，1=暂存）
 *
 * 与它的区别只有一处：本类不做缓存、不做重试，那些在 repository 层。
 * 这里只负责「一次请求 + 一次判定」，好测也好替换。
 */
class HomeworkApi(private val session: HomeworkSession) {

    /**
     * 取课程凭证。
     *
     * 端点照口袋的原样：`{mooc1}/visit/stucoursemiddle`，**不是** mooc2-ans。
     * 之前写成 mooc2-ans 的路径会直接 404（506 字节的 404 页）。
     *
     *   GET https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=&clazzid=&ismooc2=1&v=2
     *   Referer: https://mooc2-ans.chaoxing.com/mooc2-ans/visit/interaction
     *
     * 凭证是这一跳页面里的 hidden input：cpi / workEnc / enc / t。
     * 有些学校的老版本落在 mooc2-ans 或 mooc1-1，所以三个域名按顺序试一遍。
     */
    fun credential(courseId: String, classId: String, cpiFromUrl: String = ""): HomeworkCredential {
        HomeworkGuard.ensure()
        val query = "?courseid=" + HomeworkSession.encode(courseId) +
            "&clazzid=" + HomeworkSession.encode(classId) + "&ismooc2=1&v=2"
        val candidates = listOf(
            "https://mooc1.chaoxing.com/visit/stucoursemiddle" + query,
            "$MOOC2ANS/visit/stucoursemiddle" + query,
            "https://mooc1-1.chaoxing.com/visit/stucoursemiddle" + query,
            INTERACTION + query,
        )

        val diag = StringBuilder()
        var best: String = ""
        for (url in candidates) {
            val host = url.substringAfter("://").substringBefore("/")
            val raw = try {
                session.get(url, referer = INTERACTION)
            } catch (e: Exception) {
                diag.append(host).append("=err ")
                continue
            }
            if (raw.code == 404 || raw.body.length < 800) {
                diag.append(host).append("=").append(raw.code).append("/")
                    .append(raw.body.length).append(" ")
                continue
            }

            // 被挡住时：能解析出验证码图才当验证码，否则按「访问被拒」处理，
            // 并把页面正文落盘，方便事后确认超星到底说了什么。
            val errKind = HomeworkGuard.classify(raw.code, raw.body)
            if (errKind == HomeworkError.CAPTCHA) {
                val challenge = parseCaptcha(raw.body, url)
                if (challenge == null) {
                    saveBlockedPage(raw.body)
                    HomeworkGuard.onFailure(HomeworkError.FORBIDDEN)
                    throw HomeworkException(
                        "超星拒绝了这次请求（页面里没有验证码，属于拒绝访问）。",
                        HomeworkError.FORBIDDEN,
                        detail = host + " len=" + raw.body.length + " 正文=「" +
                            HomeworkParser.htmlToText(raw.body).take(180) + "」",
                    )
                }
                HomeworkGuard.onFailure(HomeworkError.CAPTCHA)
                throw HomeworkException(
                    messageFor(HomeworkError.CAPTCHA),
                    HomeworkError.CAPTCHA,
                    detail = host + " len=" + raw.body.length,
                    captcha = challenge,
                )
            }

            // 人脸课：这一跳会直接给 startface
            if (FACE_RE.containsMatchIn(raw.body)) {
                throw HomeworkException(
                    "这门课要求先过人脸验证，请用学习通 App 或电脑网页打开一次这门课再回来。",
                    HomeworkError.FACE,
                    detail = host + " len=" + raw.body.length,
                )
            }

            val hidden = HomeworkParser.parseHiddenPairs(raw.body)
            fun h(name: String): String =
                hidden.firstOrNull { it.first == name }?.second.orEmpty()

            val cpi = h("cpi")
                .ifBlank { Regex("[?&]cpi=(\\d+)").find(raw.body)?.groupValues?.get(1).orEmpty() }
                .ifBlank { cpiFromUrl }
            val workEnc = h("workEnc")
                .ifBlank { jsVar(raw.body, "workEnc") }
                .ifBlank {
                    Regex("workEnc[\"'\\s:=]+([A-Za-z0-9%_\\-]{8,})")
                        .find(raw.body)?.groupValues?.get(1).orEmpty()
                }
            val stuenc = h("enc").ifBlank { jsVar(raw.body, "enc") }
            val t = h("t").ifBlank { jsVar(raw.body, "t") }

            diag.append(host).append("=").append(raw.code).append("/")
                .append(raw.body.length).append("/h").append(hidden.size).append(" ")

            val cred = HomeworkCredential(courseId, classId, cpi, stuenc, t, workEnc)
            if (cred.usable) {
                HomeworkGuard.onSuccess()
                return cred
            }
            if (raw.body.length > best.length) best = raw.body
        }

        val digest = if (best.isBlank()) "" else HomeworkParser.htmlToText(best).take(140)
        throw HomeworkException(
            "课程凭证不足：这几条入口都没拿到 cpi / workEnc。",
            HomeworkError.STRUCTURE,
            detail = "尝试=" + diag.toString().trim() +
                (if (digest.isBlank()) "" else " 正文=「" + digest + "」"),
        )
    }

    /** 拉某门课的作业清单。 */
    fun list(cred: HomeworkCredential, page: Int = 1): List<HomeworkItem> {
        HomeworkGuard.ensure()
        val url = "$BASE/mooc2/work/list?courseId=${cred.courseId}" +
            "&classId=${cred.classId}" +
            "&cpi=${HomeworkSession.encode(cred.cpi)}" +
            "&ut=s" +
            "&t=${HomeworkSession.encode(cred.t)}" +
            "&stuenc=${HomeworkSession.encode(cred.stuenc)}" +
            "&enc=${HomeworkSession.encode(cred.workEnc)}" +
            (if (page > 1) "&pageNum=$page" else "")

        val raw = session.get(url, referer = "$BASE/mooc2/work/list")
        val looksLikeList = raw.body.contains("goTask") || raw.body.contains("enc_task")
        val err = HomeworkGuard.classify(raw.code, raw.body, looksLikeList)
        if (err != HomeworkError.NONE) {
            if (err == HomeworkError.CAPTCHA) {
                val challenge = parseCaptcha(raw.body, url)
                if (challenge == null) {
                    // 页面里没有验证码图 → 不是「要你输验证码」，而是拒绝访问
                    saveBlockedPage(raw.body)
                    HomeworkGuard.onFailure(HomeworkError.FORBIDDEN)
                    throw HomeworkException(
                        "超星拒绝了这次请求（页面里没有验证码，属于拒绝访问）。",
                        HomeworkError.FORBIDDEN,
                        detail = "len=${raw.body.length} 正文=「" +
                            HomeworkParser.htmlToText(raw.body).take(180) + "」",
                    )
                }
                HomeworkGuard.onFailure(HomeworkError.CAPTCHA)
                throw HomeworkException(
                    messageFor(HomeworkError.CAPTCHA),
                    HomeworkError.CAPTCHA,
                    detail = "list len=${raw.body.length}",
                    captcha = challenge,
                )
            }
            HomeworkGuard.onFailure(err)
            throw HomeworkException(
                messageFor(err), err,
                detail = "list code=${raw.code} len=${raw.body.length} " +
                    "goTask=${raw.body.contains("goTask")}",
            )
        }

        val items = HomeworkParser.parseList(
            html = raw.body,
            courseId = cred.courseId,
            classId = cred.classId,
        )

        if (items.isEmpty() && !looksLikeList) {
            throw HomeworkException(
                "拿到的不是作业列表页，可能结构变了或被跳转。",
                HomeworkError.STRUCTURE,
                detail = "len=${raw.body.length} digest=${digest(raw.body)}",
            )
        }
        if (items.isEmpty() && looksLikeList) {
            // 短页面 = 这门课确实没有作业（骨架在、条目空），不是错误。
            // 长页面还解析出 0 条才是结构变了。
            if (raw.body.length < 12000) return emptyList()
            throw HomeworkException(
                "找到列表骨架但解析出 0 条，可能是页面结构变了。",
                HomeworkError.STRUCTURE,
                detail = "len=${raw.body.length} digest=${digest(raw.body)}",
            )
        }
        HomeworkGuard.onSuccess()
        return items
    }

    /**
     * 学生「全部作业」聚合页 —— 和小程序同一个数据源。
     *
     * 地址 `mooc1-api.chaoxing.com/mooc-ans/work/stu-work`，Referer 是手机版学习通。
     * 它只列**进行中课程**的作业：已结课的课程（比如已经结课的高数）根本不会出现；
     * 而按课程拉 `mooc2/work/list` 会把结课课程的历史作业也翻出来，
     * 于是列表里多出一堆永远不显示在小程序里的条目。
     */
    fun listAll(): List<HomeworkItem> {
        HomeworkGuard.ensure()
        val raw = session.get(STU_WORK, referer = "https://mobilelearn.chaoxing.com/")
        listPageWriter?.invoke("stuwork", raw.body)
        val looksLikeList = raw.body.contains("goTask") || raw.body.contains("enc_task")
        val err = HomeworkGuard.classify(raw.code, raw.body, looksLikeList)
        if (err != HomeworkError.NONE) {
            if (err == HomeworkError.CAPTCHA) {
                parseCaptcha(raw.body, STU_WORK)?.let { challenge ->
                    HomeworkGuard.onFailure(HomeworkError.CAPTCHA)
                    throw HomeworkException(
                        messageFor(HomeworkError.CAPTCHA),
                        HomeworkError.CAPTCHA,
                        detail = "stu-work len=${raw.body.length}",
                        captcha = challenge,
                    )
                }
            }
            saveBlockedPage(raw.body)
            HomeworkGuard.onFailure(err)
            throw HomeworkException(
                messageFor(err), err,
                detail = "stu-work code=${raw.code} len=${raw.body.length} goTask=$looksLikeList",
            )
        }
        if (!looksLikeList &&
            Regex("passport\\d*\\.chaoxing\\.com|请先登录|请重新登录").containsMatchIn(raw.body)
        ) {
            throw HomeworkException(
                "学习通登录已失效（聚合页跳到了登录页），请重新登录。",
                HomeworkError.NEED_LOGIN,
                detail = "stu-work len=${raw.body.length}",
            )
        }
        val items = HomeworkParser.parseList(raw.body)
        if (items.isEmpty() && !looksLikeList) {
            throw HomeworkException(
                "拿到的不是作业聚合页，可能页面结构变了。",
                HomeworkError.STRUCTURE,
                detail = "stu-work len=${raw.body.length} digest=${digest(raw.body)}",
            )
        }
        HomeworkGuard.onSuccess()
        return items
    }



    /** 打开作答页。`encTask` 为空时会退化成只读详情页，这里提前拦住。 */
    fun detail(item: HomeworkItem, cpiFallback: String = ""): HomeworkDetail {
        HomeworkGuard.ensure()
        if (item.workId.isBlank()) {
            throw HomeworkException("这条作业没有 workId，无法打开作答页。", HomeworkError.STRUCTURE)
        }
        val cpi = item.cpi.ifBlank { cpiFallback }
        val url = "$BASE/mooc-ans/mooc2/work/task" +
            "?courseId=${item.courseId}" +
            "&classId=${item.classId}" +
            "&cpi=${HomeworkSession.encode(cpi)}" +
            "&workId=${HomeworkSession.encode(item.workId)}" +
            "&answerId=${HomeworkSession.encode(item.answerId)}" +
            "&ut=s" +
            "&enc=${HomeworkSession.encode(item.encTask)}"

        var raw = session.get(url, referer = "$BASE/mooc2/work/list")
        if (raw.code == 403) {
            // 403 有时只是 Referer 校验比列表页严：换成带课程参数的具体列表页再试一次。
            // 只重试一次，避免连打触发风控冷却。
            val retry = runCatching {
                session.get(
                    url,
                    referer = "$BASE/mooc2/work/list?courseId=${item.courseId}" +
                        "&classId=${item.classId}&cpi=${HomeworkSession.encode(cpi)}",
                )
            }.getOrNull()
            if (retry != null && retry.code != 403) raw = retry
        }
        val err = HomeworkGuard.classify(raw.code, raw.body, raw.body.contains("question", true))
        if (err != HomeworkError.NONE) {
            if (err == HomeworkError.CAPTCHA) {
                val challenge = parseCaptcha(raw.body, url)
                if (challenge == null) {
                    saveBlockedPage(raw.body)
                    HomeworkGuard.onFailure(HomeworkError.FORBIDDEN)
                    throw HomeworkException(
                        "超星拒绝了这次请求（作答页被挡，且页面里没有验证码）。",
                        HomeworkError.FORBIDDEN,
                        detail = "task len=${raw.body.length}",
                    )
                }
                HomeworkGuard.onFailure(HomeworkError.CAPTCHA)
                throw HomeworkException(
                    messageFor(HomeworkError.CAPTCHA),
                    HomeworkError.CAPTCHA,
                    detail = "task len=${raw.body.length}",
                    captcha = challenge,
                )
            }
            HomeworkGuard.onFailure(err)
            throw HomeworkException(messageFor(err), err, detail = "task code=${raw.code}")
        }

        // 存一份作答页，页面结构一改就能对照（写到 App 私有目录 detail_last.html）
        runCatching { blockedPageWriter?.invoke(raw.body) }

        val detail = HomeworkParser.parseDetail(raw.body, url)

        // ★ 超星被挡时会返回一个「提示页面」，正文就是
        //   「【9010】操作异常，请输入图片中的验证码」。
        //   之前它被当成作业解析，界面上出现一个叫「提示页面」、0 道题的假作业。
        val blockedHint = Regex("【\\s*9010\\s*】|操作异常|请输入图片中的验证码")
            .containsMatchIn(raw.body) && !detail.hasStructure
        if (blockedHint) {
            val challenge = parseCaptcha(raw.body, url)
            if (challenge != null) {
                // 能在 App 里过验证 → 交回 UI，不要只报错
                throw HomeworkException(
                    "超星要求输入验证码，过掉这一次就能继续看作业。",
                    HomeworkError.CAPTCHA,
                    detail = "len=${raw.body.length}",
                    captcha = challenge,
                )
            }
            throw HomeworkException(
                "超星把这次请求挡下来了（9010 操作异常），等几分钟再试。",
                HomeworkError.FORBIDDEN,
                detail = "len=${raw.body.length} 正文=「" +
                    HomeworkParser.htmlToText(raw.body).take(120) + "」",
            )
        }
        if (!detail.hasStructure && raw.body.length < 3000) {
            throw HomeworkException(
                "作答页内容太短，可能没有权限或链接失效。",
                HomeworkError.STRUCTURE,
                detail = "len=${raw.body.length} enc=${item.encTask.take(10)} url=${url.take(160)}",
            )
        }
        if (detail.faceRequired) {
            throw HomeworkException(
                "这门课要求先过人脸验证。请用学习通 App 或电脑网页打开一次这门课、过一次脸，再回来重试。",
                HomeworkError.FACE,
                detail = "startface",
            )
        }
        if (!detail.hasStructure && detail.fallbackText.isBlank()) {
            throw HomeworkException(
                "作答页没有解析出题目（可能被跳到详情页）。",
                HomeworkError.STRUCTURE,
                detail = "len=${raw.body.length} enc=${item.encTask.take(12)}",
            )
        }
        HomeworkGuard.onSuccess()
        return detail
    }

    /**
     * 提交 / 暂存。
     *
     * @param submit true = 正式交卷（pyFlag 空）；false = 暂存（pyFlag=1）。
     *        **默认交 false**：暂存是幂等的，先用它验证链路，再让人点正式交卷。
     */
    fun submit(
        detail: HomeworkDetail,
        answers: Map<String, String>,
        submit: Boolean = false,
    ): HomeworkSubmitResult {
        HomeworkGuard.ensure()
        if (!detail.canSubmit) {
            throw HomeworkException(
                if (detail.readOnly) "这是只读详情页，没有提交表单，无法在这里交卷。"
                else "缺少 enc_work，无法提交（请重新打开作答页）。",
                HomeworkError.STRUCTURE,
            )
        }

        val fields = buildSubmitFields(detail, answers, submit)
        val url = buildSubmitUrl(detail, submit)

        val raw = session.postForm(url, fields, referer = detail.pageUrl.ifBlank { "$BASE/" })
        val json = runCatching { JSONObject(raw.body) }.getOrNull()

        val ok = json != null && (
            json.optBoolean("status", false) ||
                json.optInt("status", 0) == 1 ||
                json.optString("status") == "true"
            )
        val rejected = json != null && (
            json.optString("status") == "false" || json.optInt("status", 1) == 0
            )

        if (!ok) {
            val err = HomeworkGuard.classify(raw.code, raw.body)
            if (err != HomeworkError.NONE) HomeworkGuard.onFailure(err)
            return HomeworkSubmitResult(
                ok = false,
                rejected = rejected,
                statusCode = raw.code,
                message = json?.optString("msg").orEmpty()
                    .ifBlank { json?.optString("message").orEmpty() }
                    .ifBlank { "学习通没有返回成功（HTTP ${raw.code}）" },
                savedQuestionCount = countAnswered(fields),
            )
        }
        HomeworkGuard.onSuccess()
        return HomeworkSubmitResult(
            ok = true,
            statusCode = raw.code,
            message = json?.optString("msg").orEmpty().ifBlank { if (submit) "已提交" else "已暂存" },
            savedQuestionCount = countAnswered(fields),
        )
    }


    // ── 9010 图片验证码 ──────────────────────────────────────────

    /**
     * 从被挡住的页面里解析验证码挑战。
     *
     * 口袋的做法：找图（优先 src 含 code/captcha/verify 的那张）、
     * 找 form 的 action/method、收集 hidden 字段、认出输入框的 name。
     */
    fun parseCaptcha(html: String, pageUrl: String): CaptchaChallenge? {
        if (html.isBlank()) return null

        var imgSrc = Regex("(?is)<img\\b([^>]*)>").findAll(html).mapNotNull { m ->
            Regex("\\bsrc=[\"']?([^\"'\\s>]+)").find(m.groupValues[1])
                ?.groupValues?.get(1)
        }.firstOrNull { Regex("code|captcha|verify|valid|yzm|imgcode|check", RegexOption.IGNORE_CASE)
            .containsMatchIn(it) } ?: ""

        // ★ 超星的 IP 解锁验证码：图片是 JS 动态设的
        //   <img id="ccc" onclick="this.src='/processVerifyPng.ac?t=...'">，
        //   静态 HTML 里 src 是空的，按 src 找永远找不到。
        //   这里直接按特征构造图片地址。
        val dynamicVerify = Regex("processVerifyPng|id=[\"']ccc[\"']|name=[\"']ucode[\"']")
            .containsMatchIn(html)
        if (imgSrc.isBlank() && dynamicVerify) {
            val base = when {
                pageUrl.startsWith("http") -> pageUrl.substringBefore("/").let {
                    val m = Regex("^(https?://[^/]+)").find(pageUrl)
                    m?.groupValues?.get(1).orEmpty()
                }
                else -> "https://mooc1.chaoxing.com"
            }
            imgSrc = (base.ifBlank { "https://mooc1.chaoxing.com" }) +
                "/processVerifyPng.ac?t=" + System.currentTimeMillis()
        }
        if (imgSrc.isBlank()) return null

        val formMatch = Regex("(?is)<form\\b([^>]*)>").find(html)
        val formAttrs = formMatch?.groupValues?.get(1).orEmpty()
        val action = Regex("\\baction=[\"']?([^\"'\\s>]+)").find(formAttrs)
            ?.groupValues?.get(1).orEmpty()
        val method = Regex("\\bmethod=[\"']?(\\w+)").find(formAttrs)
            ?.groupValues?.get(1).orEmpty().ifBlank { "POST" }

        // form 体（到 </form> 为止），字段只收 hidden
        val formStart = formMatch?.range?.last ?: 0
        val formEnd = html.indexOf("</form>", formStart).takeIf { it > 0 } ?: html.length
        val formBody = html.substring(formStart.coerceAtMost(html.length), formEnd.coerceAtMost(html.length))
        val fields = HomeworkParser.parseHiddenPairs(formBody)

        val ucodeName = Regex("name=[\"'](ucode)[\"']").find(html)?.groupValues?.get(1)
        val codeName = ucodeName ?: Regex("(?is)<input\\b([^>]*)>").findAll(formBody).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val name = Regex("\\bname=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1).orEmpty()
            if (name.isNotBlank() &&
                Regex("code|captcha|verify|valid|yzm", RegexOption.IGNORE_CASE).containsMatchIn(name)
            ) name else null
        }.firstOrNull()
            ?: fields.firstOrNull {
                Regex("code|captcha|verify|valid|yzm", RegexOption.IGNORE_CASE).containsMatchIn(it.first)
            }?.first
            ?: "code"

        return CaptchaChallenge(
            imgUrl = HomeworkParser.absolutize(imgSrc),
            formAction = if (action.isBlank()) pageUrl else HomeworkParser.absolutize(action),
            fields = fields,
            codeName = codeName,
            method = method.uppercase(),
            pageUrl = pageUrl,
        )
    }

    /** 拉验证码图片（要带会话，所以走同一个 client）。 */
    fun loadCaptchaImage(challenge: CaptchaChallenge): ByteArray {
        if (challenge.imgUrl.isBlank()) return ByteArray(0)
        return session.getBytes(challenge.imgUrl, referer = challenge.pageUrl.ifBlank { "$BASE/" })
    }

    /**
     * 提交验证码。
     *
     * 成功判据：页面不再出现 9010 / 验证码字样。成功后清掉本地冷却，
     * 否则调用方还得等一小时才能重试。
     */
    fun submitCaptcha(challenge: CaptchaChallenge, code: String): Boolean {
        val fields = ArrayList(challenge.fields)
        // 覆盖同名输入
        val idx = fields.indexOfFirst { it.first == challenge.codeName }
        if (idx >= 0) fields[idx] = challenge.codeName to code else fields += challenge.codeName to code

        val raw = if (challenge.method.equals("GET", true)) {
            val q = fields.joinToString("&") { (k, v) ->
                HomeworkSession.encode(k) + "=" + HomeworkSession.encode(v)
            }
            session.get(
                challenge.formAction + (if (challenge.formAction.contains("?")) "&" else "?") + q,
                referer = challenge.pageUrl,
            )
        } else {
            session.postForm(challenge.formAction, fields, referer = challenge.pageUrl)
        }

        // 存一份响应，便于确认是「验证码错」还是「过了但仍被拦」
        saveBlockedPage("<!-- captcha submit -->\n" + raw.body)
        // ★ 判据：返回里还有没有验证输入框本身。
        //   之前用「正文含 9010/验证码」判断，验证成功后跳转页里照样带这些字样，
        //   于是明明过了也报「验证码不对」，用户重进才发现已经能看了。
        val stillBlocked = raw.body.contains("name=\"ucode\"") ||
            raw.body.contains("processVerifyPng")
        if (!stillBlocked) HomeworkGuard.reset()
        return !stillBlocked
    }

    // ── 上传 / 回读 / 重做 ────────────────────────────────────────

    /**
     * 上传一张图。
     *
     * 字段名先 `upfile` 再 `file`：超星不同版本 ueditor 部署两种都见过，
     * 一次失败换另一个比让用户重试便宜。
     */
    fun uploadImage(
        ticket: HomeworkUploadTicket,
        bytes: ByteArray,
        fileName: String = "answer.jpg",
        contentType: String = "image/jpeg",
    ): HomeworkUploadResult = upload(ticket, bytes, fileName, contentType, isImage = true)

    /** 上传一个附件（非图片）。 */
    fun uploadFile(
        ticket: HomeworkUploadTicket,
        bytes: ByteArray,
        fileName: String,
        contentType: String = "application/octet-stream",
    ): HomeworkUploadResult = upload(ticket, bytes, fileName, contentType, isImage = false)

    private fun upload(
        ticket: HomeworkUploadTicket,
        bytes: ByteArray,
        fileName: String,
        contentType: String,
        isImage: Boolean,
    ): HomeworkUploadResult {
        HomeworkGuard.ensure()
        if (!ticket.ready) {
            throw HomeworkException(
                "页面没提供上传凭证（enc2 缺失），请重新打开作业再试。",
                HomeworkError.STRUCTURE,
            )
        }
        if (bytes.isEmpty()) {
            throw HomeworkException("文件内容为空。", HomeworkError.STRUCTURE)
        }
        val url = if (isImage) ticket.imageUrl else ticket.fileUrl
        if (url.isBlank()) throw HomeworkException("上传地址缺失。", HomeworkError.STRUCTURE)

        val errors = ArrayList<String>()
        for (field in listOf("upfile", "file")) {
            val raw = session.postMultipart(
                url = url,
                bytes = bytes,
                fileName = fileName,
                contentType = contentType,
                fieldName = field,
                referer = "$BASE/mooc-ans/mooc2/work/dowork",
            )
            val parsed = parseUploadResponse(raw.body)
            if (parsed.ok) {
                HomeworkGuard.onSuccess()
                return parsed
            }
            errors += "[" + field + "] " + (parsed.message.ifBlank { "HTTP " + raw.code })
        }
        HomeworkGuard.onFailure(HomeworkGuard.classify(200, errors.joinToString(" ")))
        return HomeworkUploadResult(ok = false, message = errors.joinToString(" / "))
    }

    private fun parseUploadResponse(body: String): HomeworkUploadResult {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: runCatching {
                val m = Regex("\\{[\\s\\S]*\\}").find(body) ?: return@runCatching null
                JSONObject(m.value)
            }.getOrNull()
            ?: return HomeworkUploadResult(ok = false, message = "上传返回不是 JSON：" + body.take(120))

        val state = json.optString("state").ifBlank { json.optString("STATE") }
        val url = json.optString("url").ifBlank { json.optString("URL") }.trim()
        val ok = state.contains("success", true) && url.isNotBlank()
        return HomeworkUploadResult(
            ok = ok,
            url = url,
            objectId = json.optString("objectId")
                .ifBlank { json.optString("objectid") }
                .ifBlank { json.optString("objectID") },
            name = json.optString("original").ifBlank { json.optString("title") },
            message = if (ok) "" else "state=" + state,
        )
    }

    /**
     * 回读校验：重新拉一次作答页，把已提交的答案逐题比一遍。
     *
     * 提交接口只回 `{"status":true}` 不能证明内容真的写进去了，
     * 所以这里再拉一次页面自己核对。比对失败不报错，只报告差在哪。
     */
    fun readback(detail: HomeworkDetail, answers: Map<String, String>): HomeworkReadback {
        if (detail.pageUrl.isBlank()) return HomeworkReadback()
        val raw = session.get(detail.pageUrl, referer = "$BASE/mooc2/work/list")
        if (raw.blank) return HomeworkReadback()
        val fresh = HomeworkParser.parseDetail(raw.body, detail.pageUrl)
        if (fresh.questions.isEmpty()) return HomeworkReadback()

        var checked = 0
        var matched = 0
        val missing = ArrayList<String>()
        val samples = ArrayList<String>()

        detail.questions.forEach { q ->
            val rawWant = (answers[q.questionId] ?: q.existingAnswer).trim()
            if (rawWant.isBlank()) return@forEach
            // 草稿是富文本时按纯文本比对，否则 HTML 形式差异会被当成「没存上」
            val want = HomeworkAnswerHtml.plainText(rawWant).ifBlank { rawWant }
            val got = fresh.questions.firstOrNull { it.questionId == q.questionId }
            checked++
            val rawGot = got?.existingAnswer.orEmpty().trim()
            val gotText = HomeworkAnswerHtml.plainText(rawGot).ifBlank { rawGot }
            val hit = gotText.isNotEmpty() && (
                gotText.contains(want) || want.contains(gotText) ||
                    normalize(q, gotText, detail.randomOptions) ==
                    normalize(q, want, detail.randomOptions)
                )
            if (hit) matched++ else {
                missing += q.questionId
                if (samples.size < 3) {
                    samples += "第${q.index}题 期望「" + want.take(24) + "」回读「" +
                        gotText.take(24) + "」"
                }
            }
        }
        return HomeworkReadback(
            checked = checked,
            matched = matched,
            missing = missing,
            samples = samples,
        )
    }

    /**
     * 重做（老师允许时才有）。
     *
     * 端点：`/work/phone/redo?workId&classId&courseId&workAnswerId`，
     * 判据是 JSON `status == 1`。
     */
    fun redo(item: HomeworkItem): Boolean {
        HomeworkGuard.ensure()
        if (item.workId.isBlank()) {
            throw HomeworkException("这条作业没有 workId，无法重做。", HomeworkError.STRUCTURE)
        }
        val url = "$BASE/work/phone/redo?workId=" + HomeworkSession.encode(item.workId) +
            "&classId=" + HomeworkSession.encode(item.classId) +
            "&courseId=" + HomeworkSession.encode(item.courseId) +
            "&workAnswerId=" + HomeworkSession.encode(item.answerId)
        val raw = session.get(
            url,
            referer = "$BASE/mooc-ans/work/phone/doHomeWork",
            extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest"),
        )
        val json = runCatching { JSONObject(raw.body) }.getOrNull()
            ?: throw HomeworkException(
                "重做端点返回的不是 JSON。", HomeworkError.STRUCTURE, detail = raw.body.take(120),
            )
        val ok = json.optInt("status", 0) == 1
        if (!ok) {
            throw HomeworkException(
                json.optString("msg").ifBlank { "老师没有开启重做，或次数已用完。" },
                HomeworkError.READ_ONLY,
            )
        }
        return true
    }

    // ── 提交体构造 ────────────────────────────────────────────────

    /**
     * 提交字段。
     *
     * 三条硬规则：
     *   1. 页面 hidden 全量回传（少一个都可能被判参数错误，包括没听说过的字段）；
     *   2. `answerwqbid` 末尾**必须带逗号**，网页就是这么发的；
     *   3. 多空填空逐字段发 `answerEditor{qid}{n}`，单空才发 `answer{qid}`。
     */
    fun buildSubmitFields(
        detail: HomeworkDetail,
        answers: Map<String, String>,
        submit: Boolean,
    ): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(detail.hiddenPairs.size + detail.questions.size * 3 + 8)

        // ① hidden 原样回传，但把我们要重写的字段先剔掉
        val skip = HashSet<String>()
        detail.questions.forEach {
            skip += "answer${it.questionId}"
            skip += "answertype${it.questionId}"
            skip += "answers${it.questionId}"
        }
        detail.hiddenPairs.forEach { (k, v) ->
            if (k in skip) return@forEach
            if (k.startsWith("answerEditor")) return@forEach
            out += k to v
        }

        // ② 一些页面不一定带、但服务端要的字段
        if (out.none { it.first == "pyFlag" }) out += "pyFlag" to (if (submit) "" else "1")
        if (out.none { it.first == "randomOptions" }) {
            out += "randomOptions" to (if (detail.randomOptions) "true" else "false")
        }
        if (out.none { it.first == "totalQuestionNum" }) {
            out += "totalQuestionNum" to detail.totalQuestionNum
        }
        if (out.none { it.first == "answerwqbid" }) {
            out += "answerwqbid" to (detail.questions.joinToString(",") { it.questionId } + ",")
        }

        // ③ 逐题写入
        val grouped = LinkedHashMap<String, MutableList<HomeworkQuestion>>()
        detail.questions.forEach { q ->
            if (q.groupId.isNotBlank() && q.kind != QuestionKind.GROUP) {
                grouped.getOrPut(q.groupId) { ArrayList() } += q
            } else {
                writeOne(out, q, answers[q.questionId] ?: q.existingAnswer, detail.randomOptions)
            }
        }

        // ④ 分组大题：answer{groupId} = [ { itemId: {type, answer} } ]
        grouped.forEach { (groupId, children) ->
            val array = org.json.JSONArray()
            val row = JSONObject()
            children.forEach { q ->
                val value = answers[q.questionId] ?: q.existingAnswer
                row.put(
                    q.questionId,
                    JSONObject().apply {
                        put("type", q.typeValue.toIntOrNull() ?: 0)
                        put("answer", normalize(q, value, detail.randomOptions))
                    },
                )
            }
            array.put(row)
            out += "answertype$groupId" to (children.firstOrNull()?.typeValue ?: "15")
            out += "answer$groupId" to array.toString()
        }

        return out
    }

    private fun writeOne(
        out: MutableList<Pair<String, String>>,
        q: HomeworkQuestion,
        rawAnswer: String,
        randomOptions: Boolean,
    ) {
        if (q.typeValue.isNotBlank()) out += "answertype${q.questionId}" to q.typeValue
        val value = rawAnswer.trim()

        // 多空填空：逐编辑器字段发
        if (q.kind == QuestionKind.FILL && q.editorFields.size > 1) {
            val parts = value.split("|")
            q.editorFields.forEachIndexed { i, field ->
                out += field to (parts.getOrNull(i)?.trim() ?: "")
            }
            return
        }

        // 单空填空 / 简答：网页端发的是富文本。
        // 草稿本身就是 HTML（含 <img>）时原样发；纯文本才套 <p> 并转义，
        // 否则图片标签会被转成 &lt;img&gt; 一段字，答案里的图就丢了。
        val payload = when (q.kind) {
            QuestionKind.SINGLE, QuestionKind.MULTI, QuestionKind.JUDGE ->
                normalize(q, value, randomOptions)
            QuestionKind.ESSAY, QuestionKind.FILL -> richAnswerPayload(value)
            else -> value
        }
        out += "answer${q.questionId}" to payload
    }

    /** 客观题规范化：去分隔符、多选排序、判断转 true/false。 */
    /**
     * 简答 / 填空的提交体。
     *
     * 页面草稿、上传插图都是 UEditor 富文本，直接发 HTML；纯文本才转义后套 `<p>`。
     * 「文本在前、标签在后」这种（上传图片后追加形成的 `abc<p><img/></p>`）把文本段
     * 单独包起来，避免服务端把文字和图片混成一段。
     */
    private fun richAnswerPayload(value: String): String {
        val text = value.trim()
        if (!HomeworkAnswerHtml.looksLikeHtml(text)) {
            return "<p>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</p>"
        }
        val head = text.substringBefore("<").trim()
        val tail = text.substring(head.length.coerceAtMost(text.length))
        return if (head.isBlank()) tail else "<p>" + head.replace("&", "&amp;") + "</p>" + tail
    }

    private fun normalize(q: HomeworkQuestion, value: String, randomOptions: Boolean): String {
        val compact = value.replace(Regex("[,\\s、，]"), "")
        return when (q.kind) {
            QuestionKind.SINGLE -> compact.take(4)
            QuestionKind.MULTI -> {
                val letters = compact.takeIf { it.isNotEmpty() }?.split("")
                    ?.filter { it.isNotBlank() }?.distinct()?.sorted() ?: emptyList()
                if (randomOptions) letters.joinToString("") else letters.joinToString("")
            }
            QuestionKind.JUDGE -> when {
                compact.equals("true", true) || compact == "对" || compact == "正确" || compact == "T" -> "true"
                compact.equals("false", true) || compact == "错" || compact == "错误" || compact == "F" -> "false"
                compact == "A" -> "true"
                compact == "B" -> "false"
                else -> ""
            }
            else -> value
        }
    }

    private fun buildSubmitUrl(detail: HomeworkDetail, submit: Boolean): String {
        val tail = "&pyFlag=" + (if (submit) "" else "1") +
            "&ua=pc&formType=post&saveStatus=1&version=1"
        // 页面上给了完整 action 就用它（含 totalQuestionNum 等页面级参数）
        if (detail.formAction.isNotBlank()) {
            val action = if (detail.formAction.startsWith("http")) detail.formAction
            else "$BASE" + detail.formAction.let { if (it.startsWith("/")) it else "/$it" }
            return action + tail
        }
        return "$BASE/work/addStudentWorkNewWeb" +
            "?_classId=${detail.classId}" +
            "&courseid=${detail.courseId}" +
            "&token=${HomeworkSession.encode(detail.encWork)}" +
            "&totalQuestionNum=${HomeworkSession.encode(detail.totalQuestionNum)}" +
            "&wMicroNodeId=" + tail
    }

    private fun countAnswered(fields: List<Pair<String, String>>): Int =
        fields.count { (k, v) -> Regex("^answer\\d+$").matches(k) && v.isNotBlank() }

    // ── 辅助 ──────────────────────────────────────────────────────

    /** 从 HTML/JS 里取 `var name = "value"` 或 `"name":"value"`。 */
    private fun jsVar(html: String, name: String): String {
        val patterns = listOf(
            Regex("(?:var|let|const)?\\s*$name\\s*[:=]\\s*[\"']([^\"']{1,200})[\"']"),
            Regex("\"$name\"\\s*:\\s*\"([^\"]{1,200})\""),
        )
        for (p in patterns) {
            p.find(html)?.groupValues?.get(1)?.let { return it }
        }
        return ""
    }

    /** 页面摘要：解析失败时写进日志/错误里，改版时一眼能看出是哪一版。 */
    private fun digest(html: String): String {
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.let { HomeworkParser.htmlToText(it) } ?: ""
        val body = HomeworkParser.htmlToText(html).take(140)
        return "title=${title.take(40)} body=${body}"
    }

    /** 存一份被挡页面，方便事后确认超星到底返回了什么。 */
    private fun saveBlockedPage(html: String) {
        if (html.isBlank()) return
        runCatching { blockedPageWriter?.invoke(html) }
    }

    private fun messageFor(err: HomeworkError): String = when (err) {
        HomeworkError.NEED_LOGIN -> "学习通登录已失效，请到「我的 → 学习通账号」重新登录。"
        HomeworkError.FORBIDDEN -> "超星拒绝了访问（403）：可能需要先在网页端打开一次作业页面。"
        HomeworkError.CAPTCHA -> "超星要求输入图片验证码（9010），请用浏览器打开一次作业页面完成验证。"
        HomeworkError.FREQ -> "访问过于频繁，已触发风控，稍后再试。"
        HomeworkError.OFFLINE -> "网络不通，检查连接后重试。"
        HomeworkError.COOLING -> "刚刚被超星挡住，已暂停自动请求，稍后再试。"
        else -> "请求失败，请重试。"
    }

    companion object {
        /**
         * 被挡住时把页面正文写出去（由 Factory 注入，用 App 私有目录）。
         * 超星说不清自己为什么不给，留个原件比猜便宜。
         */
        var blockedPageWriter: ((String) -> Unit)? = null

        /** 作业列表页原件的落盘钩子（tag → html），用来核对解析口径，不影响功能。 */
        var listPageWriter: ((String, String) -> Unit)? = null

        private val FACE_RE = Regex(
            "knowledge/startface|人脸信息采集|请使用手机\\s*APP\\s*采集人脸",
            RegexOption.IGNORE_CASE,
        )

        const val BASE = "https://mooc1.chaoxing.com"
        /** 学生全部作业聚合页（小程序用的就是它，只含进行中课程）。 */
        const val STU_WORK = "https://mooc1-api.chaoxing.com/mooc-ans/work/stu-work"
        const val MOOC2ANS = "https://mooc2-ans.chaoxing.com/mooc2-ans"
        const val INTERACTION = "$MOOC2ANS/visit/interaction"
    }
}
